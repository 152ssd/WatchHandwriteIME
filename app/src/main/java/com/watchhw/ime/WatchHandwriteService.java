package com.watchhw.ime;

import android.content.Context;
import android.graphics.Typeface;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.watchhw.ime.core.ImePrefs;
import com.watchhw.ime.core.WatchHandwriteEngineHolder;
import com.watchhw.ime.engine.ChineseLexicon;
import com.watchhw.ime.engine.CloudHandwriteClient;
import com.watchhw.ime.engine.HanziMatcher;
import com.watchhw.ime.engine.TimedStroke;
import com.watchhw.ime.ui.HandwriteCanvasView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Dedicated 466x466 Circular-Dial Hybrid Online+Offline Chinese Handwriting IME (腕上手写 v1.1.0).
 * - Touch-optimized circular writing canvas (excludes system edge swipe-back, full touch history)
 * - Instant offline recognition (<2ms) + automatic cloud neural recognition (google.cn, cursive/multi-char)
 * - Rotary crown candidate scrolling, smart next-char associations, and compact 123/Math/ABC keypad
 */
public class WatchHandwriteService extends InputMethodService {

    private static final int MODE_HANDWRITE = 0;
    private static final int MODE_NUM_SYM = 1;
    private static final int MODE_ABC = 2;

    private ImePrefs prefs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService cloudExecutor = Executors.newFixedThreadPool(2);

    private TextView btnOnlineToggle;
    private TextView tvPreview;
    private HorizontalScrollView candidateScroll;
    private LinearLayout candidateRow;
    private HandwriteCanvasView canvasView;
    private LinearLayout keypadContainer;
    private LinearLayout keypadGrid;
    private TextView tabNumSym;
    private TextView tabAbc;
    private TextView btnModeSwitch;
    private TextView btnClearOrSpace;
    private TextView btnBackspace;
    private TextView btnConfirm;

    private int inputMode = MODE_HANDWRITE;
    private boolean abcUppercase = false;
    private int activeImeAction = EditorInfo.IME_ACTION_DONE;
    private char lastCommittedChar = 0;

    private final List<String> currentCandidates = new ArrayList<>();
    private boolean currentResultFromCloud = false;
    private int recognitionSeq = 0;
    private volatile boolean cloudInFlight = false;
    private boolean autoCommitWaitedOnce = false;
    private Runnable pendingCloudTask = null;

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = new ImePrefs(this);
        CloudHandwriteClient.setPreferredEndpointIndex(prefs.getCloudEndpointIndex());
        WatchHandwriteEngineHolder.ensureLoaded(this, prefs.getLoosenessValue(), null);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        cancelPendingCloud();
        cloudExecutor.shutdownNow();
    }

    @Override
    public boolean onEvaluateFullscreenMode() {
        return false;
    }

    @Override
    public boolean onEvaluateInputViewShown() {
        return true;
    }

    @Override
    public View onCreateInputView() {
        Context ctx = this;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        boolean round = isRoundScreen(ctx);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF000000);

        int rootH;
        if (round) {
            rootH = dm.heightPixels;
        } else if (dm.heightPixels <= dp(245)) {
            // Compact square watch (e.g. 240x280, 320x360): full height for generous handwriting pad
            rootH = dm.heightPixels;
        } else if (dm.heightPixels <= dp(340)) {
            // Tall rectangular watch (e.g. 368x448, 402x476): ~88% height
            rootH = Math.round(dm.heightPixels * 0.88f);
        } else {
            // Phone / tablet screen: classic lower-half IME dock
            rootH = Math.min(dp(290), Math.round(dm.heightPixels * 0.48f));
        }
        root.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rootH));

        root.setOnGenericMotionListener(new View.OnGenericMotionListener() {
            @Override
            public boolean onGenericMotion(View v, MotionEvent ev) {
                return handleRotaryCandidateScroll(ev);
            }
        });

        // ==================== BAND 1: [☁联网]  Live Preview  [收起] ====================
        LinearLayout topBar = new LinearLayout(ctx);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        int topHPad = round ? Math.max(dp(48), Math.round(dm.widthPixels * 0.21f)) : dp(6);
        int topTPad = round ? Math.max(dp(14), Math.round(dm.heightPixels * 0.060f)) : dp(4);
        topBar.setPadding(topHPad, topTPad, topHPad, dp(1));

        btnOnlineToggle = makeKeyPill("云", R.drawable.bg_cand_item, 0xFF34D399, 9f, true);
        btnOnlineToggle.setPadding(dp(6), 0, dp(6), 0);
        btnOnlineToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !prefs.isOnlineEnabled();
                prefs.setOnlineEnabled(next);
                updateOnlineBadge();
                Toast.makeText(WatchHandwriteService.this,
                        next ? "已开启联网手写识别" : "已切换为纯离线手写", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams onLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(19));
        onLp.rightMargin = dp(4);
        topBar.addView(btnOnlineToggle, onLp);

        tvPreview = new TextView(ctx);
        tvPreview.setText("腕上手写");
        tvPreview.setTextColor(0xFFCBD5E1);
        tvPreview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        tvPreview.setSingleLine(true);
        tvPreview.setEllipsize(TextUtils.TruncateAt.START);
        tvPreview.setGravity(Gravity.CENTER);
        topBar.addView(tvPreview, new LinearLayout.LayoutParams(0, dp(19), 1f));

        TextView btnHide = makeKeyPill("收起", R.drawable.bg_cand_item, 0xFF94A3B8, 9f, false);
        btnHide.setPadding(dp(6), 0, dp(6), 0);
        btnHide.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (canvasView != null && canvasView.hasStrokes()) {
                    commitTopCandidate();
                }
                requestHideSelf(0);
            }
        });
        LinearLayout.LayoutParams hideLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(19));
        hideLp.leftMargin = dp(4);
        topBar.addView(btnHide, hideLp);
        root.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ==================== BAND 2: Live Horizontal Candidate Strip ====================
        int candHPad = round ? Math.max(dp(26), Math.round(dm.widthPixels * 0.12f)) : dp(6);
        candidateScroll = new HorizontalScrollView(ctx);
        candidateScroll.setHorizontalScrollBarEnabled(false);
        candidateScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        candidateScroll.setClipToPadding(false);
        candidateScroll.setPadding(candHPad, dp(1), candHPad, dp(2));

        candidateRow = new LinearLayout(ctx);
        candidateRow.setOrientation(LinearLayout.HORIZONTAL);
        candidateRow.setGravity(Gravity.CENTER_VERTICAL);
        candidateScroll.addView(candidateRow, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(29)));
        root.addView(candidateScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(32)));

        // ==================== BAND 3: Huge Center Handwriting Canvas / Compact Keypad ====================
        FrameLayout centerArea = new FrameLayout(ctx);
        int centerHPad = round ? Math.max(dp(12), Math.round(dm.widthPixels * 0.055f)) : dp(6);
        centerArea.setPadding(centerHPad, dp(1), centerHPad, dp(2));

        canvasView = new HandwriteCanvasView(ctx);
        canvasView.setAutoCommitDelayMs(prefs.getAutoCommitMs());
        canvasView.setStrokeListener(new HandwriteCanvasView.StrokeListener() {
            @Override
            public void onStrokesUpdated(List<List<float[]>> offlineNormalized,
                                         List<TimedStroke> rawTimed,
                                         int canvasW, int canvasH) {
                autoCommitWaitedOnce = false;
                updateActionLabels();
                runHybridRecognition(offlineNormalized, rawTimed, canvasW, canvasH);
            }

            @Override
            public void onAutoCommitTriggered() {
                // If cloud neural recognition is still in flight, give it up to 380ms to finish!
                if (cloudInFlight && !autoCommitWaitedOnce && canvasView.hasStrokes()) {
                    autoCommitWaitedOnce = true;
                    canvasView.pauseAutoCommitBriefly(380);
                    return;
                }
                commitTopCandidate();
            }
        });
        centerArea.addView(canvasView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Built-in Compact Keypad (123/Math Symbols + ABC)
        keypadContainer = new LinearLayout(ctx);
        keypadContainer.setOrientation(LinearLayout.VERTICAL);
        keypadContainer.setVisibility(View.GONE);

        LinearLayout tabRow = new LinearLayout(ctx);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabNumSym = makeKeyPill("123 / 符号", R.drawable.bg_cand_top, 0xFFF1F5F9, 10f, true);
        tabAbc = makeKeyPill("abc 英文", R.drawable.bg_cand_item, 0xFF94A3B8, 10f, false);
        tabNumSym.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { setInputMode(MODE_NUM_SYM); }
        });
        tabAbc.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { setInputMode(MODE_ABC); }
        });
        tabRow.addView(tabNumSym, new LinearLayout.LayoutParams(0, dp(22), 1f));
        tabRow.addView(new View(ctx), new LinearLayout.LayoutParams(dp(5), 1));
        tabRow.addView(tabAbc, new LinearLayout.LayoutParams(0, dp(22), 1f));
        keypadContainer.addView(tabRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        keypadGrid = new LinearLayout(ctx);
        keypadGrid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams kgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        kgLp.topMargin = dp(3);
        keypadContainer.addView(keypadGrid, kgLp);

        centerArea.addView(keypadContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addView(centerArea, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ==================== BAND 4: Bottom Round-Safe Action Bar ====================
        LinearLayout bottomBar = new LinearLayout(ctx);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER_VERTICAL);
        int botHPad = round ? Math.max(dp(40), Math.round(dm.widthPixels * 0.172f)) : dp(6);
        int botBPad = round ? Math.max(dp(18), Math.round(dm.heightPixels * 0.077f)) : dp(6);
        bottomBar.setPadding(botHPad, dp(2), botHPad, botBPad);

        int bh = dp(27);
        int gap = dp(4);

        btnModeSwitch = makeKeyPill("英数", R.drawable.bg_key, 0xFF93C5FD, 10.5f, true);
        btnModeSwitch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (inputMode == MODE_HANDWRITE) {
                    if (canvasView.hasStrokes()) commitTopCandidate();
                    setInputMode(MODE_NUM_SYM);
                } else {
                    setInputMode(MODE_HANDWRITE);
                }
            }
        });
        btnModeSwitch.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showInputMethodPicker();
                }
                return true;
            }
        });

        btnClearOrSpace = makeKeyPill("空格", R.drawable.bg_key, 0xFFCBD5E1, 10.5f, false);
        btnClearOrSpace.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (inputMode == MODE_HANDWRITE && canvasView.hasStrokes()) {
                    clearCanvasAndResetCandidates();
                } else {
                    commitTextDirect(" ");
                }
            }
        });

        btnBackspace = makeKeyPill("⌫", R.drawable.bg_key, 0xFFFCA5A5, 12f, true);
        btnBackspace.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (inputMode == MODE_HANDWRITE && canvasView.hasStrokes()) {
                    canvasView.undoLastStroke();
                    if (!canvasView.hasStrokes()) {
                        clearCanvasAndResetCandidates();
                    }
                } else {
                    deleteOneChar();
                }
            }
        });
        btnBackspace.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (inputMode == MODE_HANDWRITE && canvasView.hasStrokes()) {
                    clearCanvasAndResetCandidates();
                } else {
                    deleteMultipleChars(6);
                }
                return true;
            }
        });

        btnConfirm = makeKeyPill("完成", R.drawable.bg_key_primary, 0xFFF8FAFC, 10.5f, true);
        btnConfirm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (inputMode == MODE_HANDWRITE && canvasView.hasStrokes()) {
                    commitTopCandidate();
                } else {
                    performEditorConfirmAction();
                }
            }
        });

        bottomBar.addView(btnModeSwitch, new LinearLayout.LayoutParams(0, bh, 1.05f));
        bottomBar.addView(new View(ctx), new LinearLayout.LayoutParams(gap, 1));
        bottomBar.addView(btnClearOrSpace, new LinearLayout.LayoutParams(0, bh, 1.0f));
        bottomBar.addView(new View(ctx), new LinearLayout.LayoutParams(gap, 1));
        bottomBar.addView(btnBackspace, new LinearLayout.LayoutParams(0, bh, 0.95f));
        bottomBar.addView(new View(ctx), new LinearLayout.LayoutParams(gap, 1));
        bottomBar.addView(btnConfirm, new LinearLayout.LayoutParams(0, bh, 1.15f));

        root.addView(bottomBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        updateOnlineBadge();
        showIdleCandidates();
        updateActionLabels();
        return root;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        cancelPendingCloud();
        if (canvasView != null) {
            canvasView.setAutoCommitDelayMs(prefs.getAutoCommitMs());
            canvasView.clear();
        }
        WatchHandwriteEngineHolder.ensureLoaded(this, prefs.getLoosenessValue(), null);

        currentCandidates.clear();
        currentResultFromCloud = false;
        lastCommittedChar = 0;

        activeImeAction = EditorInfo.IME_ACTION_DONE;
        boolean numericOnly = false;
        if (info != null) {
            int act = info.imeOptions & EditorInfo.IME_MASK_ACTION;
            if (act != EditorInfo.IME_ACTION_UNSPECIFIED && act != EditorInfo.IME_ACTION_NONE) {
                activeImeAction = act;
            }
            int cls = info.inputType & InputType.TYPE_MASK_CLASS;
            numericOnly = (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE);
        }

        updateOnlineBadge();
        setInputMode(numericOnly ? MODE_NUM_SYM : MODE_HANDWRITE);
        refreshPreview();
        showIdleCandidates();
        updateActionLabels();
    }

    @Override
    public void onFinishInputView(boolean finishingInput) {
        cancelPendingCloud();
        if (canvasView != null) {
            canvasView.clear();
        }
        super.onFinishInputView(finishingInput);
    }

    private void updateOnlineBadge() {
        if (btnOnlineToggle == null) return;
        boolean on = prefs.isOnlineEnabled();
        btnOnlineToggle.setText(on ? "云✓" : "离线");
        btnOnlineToggle.setTextColor(on ? 0xFF34D399 : 0xFF94A3B8);
    }

    // ==================== Hybrid Offline + Cloud Recognition ====================

    private void cancelPendingCloud() {
        if (pendingCloudTask != null) {
            mainHandler.removeCallbacks(pendingCloudTask);
            pendingCloudTask = null;
        }
        cloudInFlight = false;
    }

    private void runHybridRecognition(List<List<float[]>> offlineStrokes,
                                      final List<TimedStroke> rawTimedStrokes,
                                      final int canvasW, final int canvasH) {
        cancelPendingCloud();
        if (offlineStrokes == null || offlineStrokes.isEmpty()) {
            currentCandidates.clear();
            currentResultFromCloud = false;
            showIdleCandidates();
            return;
        }

        final int seq = ++recognitionSeq;
        currentResultFromCloud = false;

        // 1. Instant local offline recognition (< 2ms): always populates candidates right away!
        WatchHandwriteEngineHolder.recognizeAsync(this, prefs.getLoosenessValue(), offlineStrokes, 10,
                new WatchHandwriteEngineHolder.RecognizeCallback() {
                    @Override
                    public void onResult(final List<HanziMatcher.Candidate> offlineHits) {
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (seq != recognitionSeq) return;
                                // If cloud already answered faster for this seq, append unique offline backups
                                if (currentResultFromCloud) {
                                    if (offlineHits != null) {
                                        for (HanziMatcher.Candidate c : offlineHits) {
                                            String s = String.valueOf(c.character);
                                            if (!currentCandidates.contains(s) && currentCandidates.size() < 12) {
                                                currentCandidates.add(s);
                                            }
                                        }
                                        renderRecognitionCandidates();
                                    }
                                    return;
                                }
                                currentCandidates.clear();
                                if (offlineHits != null) {
                                    for (HanziMatcher.Candidate c : offlineHits) {
                                        currentCandidates.add(String.valueOf(c.character));
                                    }
                                }
                                renderRecognitionCandidates();
                            }
                        });
                    }
                });

        // 2. Cloud neural recognition (google.cn, ~120ms debounce to coalesce rapid strokes)
        if (prefs.isOnlineEnabled() && rawTimedStrokes != null && !rawTimedStrokes.isEmpty()) {
            final String preCtx = getPreContextForCloud();
            cloudInFlight = true;
            pendingCloudTask = new Runnable() {
                @Override
                public void run() {
                    pendingCloudTask = null;
                    if (seq != recognitionSeq) {
                        cloudInFlight = false;
                        return;
                    }
                    cloudExecutor.execute(new Runnable() {
                        @Override
                        public void run() {
                            final CloudHandwriteClient.CloudResult res = CloudHandwriteClient.recognize(
                                    rawTimedStrokes, canvasW, canvasH, preCtx, 10);
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (seq != recognitionSeq) return;
                                    cloudInFlight = false;
                                    if (res.ok && !res.candidates.isEmpty()) {
                                        prefs.setCloudEndpointIndex(CloudHandwriteClient.getPreferredEndpointIndex());
                                        List<String> merged = new ArrayList<>(12);
                                        for (String s : res.candidates) {
                                            if (!merged.contains(s)) merged.add(s);
                                        }
                                        // Keep top offline backups at the end just in case
                                        for (String off : currentCandidates) {
                                            if (!merged.contains(off) && merged.size() < 12) {
                                                merged.add(off);
                                            }
                                        }
                                        currentCandidates.clear();
                                        currentCandidates.addAll(merged);
                                        currentResultFromCloud = true;
                                        renderRecognitionCandidates();
                                        if (autoCommitWaitedOnce && canvasView != null && canvasView.hasStrokes()) {
                                            autoCommitWaitedOnce = false;
                                            commitTopCandidate();
                                        }
                                    }
                                }
                            });
                        }
                    });
                }
            };
            mainHandler.postDelayed(pendingCloudTask, 110L);
        }
    }

    private String getPreContextForCloud() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return "";
        CharSequence before = ic.getTextBeforeCursor(6, 0);
        return before == null ? "" : before.toString().replace('\n', ' ');
    }

    private void renderRecognitionCandidates() {
        if (candidateRow == null) return;
        candidateRow.removeAllViews();
        if (currentCandidates.isEmpty()) {
            showIdleCandidates();
            return;
        }
        for (int i = 0; i < currentCandidates.size(); i++) {
            final String text = currentCandidates.get(i);
            boolean isTop = (i == 0);
            float sp = text.length() > 1 ? 13.5f : (isTop ? 16f : 15f);
            TextView pill = makeKeyPill(
                    text,
                    isTop ? R.drawable.bg_cand_top : R.drawable.bg_cand_item,
                    isTop ? 0xFFFFFFFF : 0xFFE2E8F0,
                    sp,
                    isTop);
            int pad = dp(8);
            pill.setPadding(pad, 0, pad, 0);
            pill.setMinWidth(dp(29));
            pill.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    commitRecognizedText(text);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(27));
            if (i > 0) lp.leftMargin = dp(4);
            candidateRow.addView(pill, lp);
        }
        candidateScroll.scrollTo(0, 0);
    }

    private void showIdleCandidates() {
        if (candidateRow == null) return;
        candidateRow.removeAllViews();

        List<Character> items = new ArrayList<>();
        int assocCount = 0;
        if (lastCommittedChar != 0) {
            char[] assoc = ChineseLexicon.getAssociations(lastCommittedChar);
            for (char c : assoc) {
                items.add(c);
                assocCount++;
            }
        }
        for (char p : ChineseLexicon.QUICK_PUNCTUATION) {
            items.add(p);
        }

        for (int i = 0; i < items.size(); i++) {
            final String str = String.valueOf(items.get(i));
            boolean isAssoc = (i < assocCount);
            TextView pill = makeKeyPill(
                    str,
                    R.drawable.bg_cand_item,
                    isAssoc ? 0xFF38BDF8 : 0xFF94A3B8,
                    isAssoc ? 14.5f : 13.5f,
                    isAssoc);
            int pad = dp(8);
            pill.setPadding(pad, 0, pad, 0);
            pill.setMinWidth(dp(25));
            pill.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    commitRecognizedText(str);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(25));
            if (i > 0) lp.leftMargin = dp(4);
            candidateRow.addView(pill, lp);
        }
        candidateScroll.scrollTo(0, 0);
    }

    private void commitTopCandidate() {
        if (!currentCandidates.isEmpty()) {
            commitRecognizedText(currentCandidates.get(0));
        } else {
            clearCanvasAndResetCandidates();
        }
    }

    private void commitRecognizedText(String text) {
        if (text == null || text.isEmpty()) {
            clearCanvasAndResetCandidates();
            return;
        }
        commitTextDirect(text);
        lastCommittedChar = text.charAt(text.length() - 1);
        clearCanvasAndResetCandidates();
    }

    private void clearCanvasAndResetCandidates() {
        recognitionSeq++;
        cancelPendingCloud();
        autoCommitWaitedOnce = false;
        currentCandidates.clear();
        currentResultFromCloud = false;
        if (canvasView != null) canvasView.clear();
        showIdleCandidates();
        updateActionLabels();
    }

    // ==================== Compact 123/Symbols & ABC Keypad ====================

    private void setInputMode(int mode) {
        this.inputMode = mode;
        if (canvasView == null || keypadContainer == null) return;
        if (mode == MODE_HANDWRITE) {
            canvasView.setVisibility(View.VISIBLE);
            keypadContainer.setVisibility(View.GONE);
            btnModeSwitch.setText("英数");
            btnModeSwitch.setBackgroundResource(R.drawable.bg_key);
            btnModeSwitch.setTextColor(0xFF93C5FD);
        } else {
            canvasView.setVisibility(View.GONE);
            keypadContainer.setVisibility(View.VISIBLE);
            btnModeSwitch.setText("手写");
            btnModeSwitch.setBackgroundResource(R.drawable.bg_cand_top);
            btnModeSwitch.setTextColor(0xFFFFFFFF);
            updateKeypadTabs();
            rebuildKeypadGrid();
        }
        updateActionLabels();
    }

    private void updateKeypadTabs() {
        boolean isNum = (inputMode == MODE_NUM_SYM);
        tabNumSym.setBackgroundResource(isNum ? R.drawable.bg_cand_top : R.drawable.bg_cand_item);
        tabNumSym.setTextColor(isNum ? 0xFFFFFFFF : 0xFF94A3B8);
        tabAbc.setBackgroundResource(!isNum ? R.drawable.bg_cand_top : R.drawable.bg_cand_item);
        tabAbc.setTextColor(!isNum ? 0xFFFFFFFF : 0xFF94A3B8);
    }

    private void rebuildKeypadGrid() {
        keypadGrid.removeAllViews();
        if (inputMode == MODE_NUM_SYM) {
            String[][] rows = new String[][]{
                    {"1", "2", "3", "+", "-", "."},
                    {"4", "5", "6", "×", "÷", "/"},
                    {"7", "8", "9", "(", ")", "="},
                    {"0", ",", "?", "!", ":", "@"}
            };
            addKeyRows(rows, 11.5f);
        } else {
            String[][] rows = abcUppercase
                    ? new String[][]{
                            {"Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"},
                            {"A", "S", "D", "F", "G", "H", "J", "K", "L"},
                            {"⇧", "Z", "X", "C", "V", "B", "N", "M", "_"}
                    }
                    : new String[][]{
                            {"q", "w", "e", "r", "t", "y", "u", "i", "o", "p"},
                            {"a", "s", "d", "f", "g", "h", "j", "k", "l"},
                            {"⇧", "z", "x", "c", "v", "b", "n", "m", "_"}
                    };
            addKeyRows(rows, 11f);
        }
    }

    private void addKeyRows(String[][] rows, float sp) {
        Context ctx = this;
        for (int r = 0; r < rows.length; r++) {
            LinearLayout rowLayout = new LinearLayout(ctx);
            rowLayout.setOrientation(LinearLayout.HORIZONTAL);
            String[] keys = rows[r];
            for (int c = 0; c < keys.length; c++) {
                final String label = keys[c];
                boolean isShift = "⇧".equals(label);
                TextView btn = makeKeyPill(
                        label,
                        (isShift && abcUppercase) ? R.drawable.bg_cand_top : R.drawable.bg_key,
                        isShift ? 0xFF38BDF8 : 0xFFF1F5F9,
                        sp,
                        isShift);
                btn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if ("⇧".equals(label)) {
                            abcUppercase = !abcUppercase;
                            rebuildKeypadGrid();
                        } else {
                            commitTextDirect(label);
                            lastCommittedChar = 0;
                            showIdleCandidates();
                        }
                    }
                });
                LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, isShift ? 1.3f : 1f);
                if (c > 0) klp.leftMargin = dp(2);
                rowLayout.addView(btn, klp);
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            if (r > 0) rlp.topMargin = dp(3);
            keypadGrid.addView(rowLayout, rlp);
        }
    }

    // ==================== InputConnection Operations ====================

    private void commitTextDirect(String text) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null && text != null) {
            ic.commitText(text, 1);
        }
        refreshPreview();
    }

    private void deleteOneChar() {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            CharSequence sel = ic.getSelectedText(0);
            if (!TextUtils.isEmpty(sel)) {
                ic.commitText("", 1);
            } else {
                ic.deleteSurroundingText(1, 0);
            }
        }
        lastCommittedChar = 0;
        refreshPreview();
        showIdleCandidates();
    }

    private void deleteMultipleChars(int count) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            ic.deleteSurroundingText(count, 0);
        }
        lastCommittedChar = 0;
        refreshPreview();
        showIdleCandidates();
    }

    private void performEditorConfirmAction() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) {
            requestHideSelf(0);
            return;
        }
        EditorInfo info = getCurrentInputEditorInfo();
        boolean multiLine = info != null && ((info.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0);
        boolean noEnterAction = info != null && ((info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0);
        int rawAction = info != null ? (info.imeOptions & EditorInfo.IME_MASK_ACTION) : EditorInfo.IME_ACTION_UNSPECIFIED;

        // On a round smartwatch, tapping the primary confirm button ("完成/发送/搜索/前往")
        // should ALWAYS complete/submit and hide the full-screen IME—never insert a newline or space!
        if (rawAction == EditorInfo.IME_ACTION_SEARCH
                || rawAction == EditorInfo.IME_ACTION_SEND
                || rawAction == EditorInfo.IME_ACTION_GO
                || rawAction == EditorInfo.IME_ACTION_NEXT
                || rawAction == EditorInfo.IME_ACTION_DONE) {
            if (!noEnterAction || rawAction != EditorInfo.IME_ACTION_DONE) {
                boolean handled = ic.performEditorAction(rawAction);
                if (!handled && !multiLine
                        && rawAction != EditorInfo.IME_ACTION_DONE
                        && rawAction != EditorInfo.IME_ACTION_NEXT) {
                    ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
                    ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));
                }
            }
            if (rawAction != EditorInfo.IME_ACTION_NEXT) {
                requestHideSelf(0);
            }
            return;
        }

        // Plain fields without an explicit IME action (including multi-line fields with
        // IME_FLAG_NO_ENTER_ACTION): trigger DONE only if single-line, never inject "\n" or ENTER,
        // and cleanly hide the keyboard.
        if (!multiLine && !noEnterAction) {
            ic.performEditorAction(EditorInfo.IME_ACTION_DONE);
        }
        requestHideSelf(0);
    }

    private void refreshPreview() {
        if (tvPreview == null) return;
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) {
            tvPreview.setText("腕上手写");
            return;
        }
        CharSequence before = ic.getTextBeforeCursor(20, 0);
        if (before == null || before.length() == 0) {
            tvPreview.setText("腕上手写");
            tvPreview.setTextColor(0xFF64748B);
        } else {
            String s = before.toString().replace('\n', ' ');
            tvPreview.setText(s + "|");
            tvPreview.setTextColor(0xFFE2E8F0);
        }
    }

    private void updateActionLabels() {
        if (btnClearOrSpace == null || btnConfirm == null) return;
        boolean hasStrokes = (inputMode == MODE_HANDWRITE && canvasView != null && canvasView.hasStrokes());
        btnClearOrSpace.setText(hasStrokes ? "重写" : "空格");

        if (hasStrokes) {
            btnConfirm.setText("上屏");
        } else {
            switch (activeImeAction) {
                case EditorInfo.IME_ACTION_SEARCH: btnConfirm.setText("搜索"); break;
                case EditorInfo.IME_ACTION_SEND: btnConfirm.setText("发送"); break;
                case EditorInfo.IME_ACTION_GO: btnConfirm.setText("前往"); break;
                case EditorInfo.IME_ACTION_NEXT: btnConfirm.setText("下项"); break;
                default: btnConfirm.setText("完成"); break;
            }
        }
    }

    private boolean handleRotaryCandidateScroll(MotionEvent ev) {
        if (ev == null || ev.getAction() != MotionEvent.ACTION_SCROLL || candidateScroll == null) {
            return false;
        }
        float delta = 0f;
        if (ev.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
            delta = -ev.getAxisValue(MotionEvent.AXIS_SCROLL);
        }
        if (delta == 0f) {
            delta = -ev.getAxisValue(MotionEvent.AXIS_VSCROLL);
        }
        if (delta == 0f) {
            delta = -ev.getAxisValue(MotionEvent.AXIS_SCROLL);
        }
        if (delta == 0f) return false;
        float capped = Math.max(-1.5f, Math.min(1.5f, delta));
        candidateScroll.smoothScrollBy(Math.round(capped * dp(32)), 0);
        return true;
    }

    private TextView makeKeyPill(String text, int bgRes, int fg, float sp, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setBackgroundResource(bgRes);
        tv.setTextColor(fg);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTypeface(null, bold ? Typeface.BOLD : Typeface.NORMAL);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        return tv;
    }

    public static boolean isRoundScreen(Context ctx) {
        try {
            int mode = ctx.getResources().getInteger(R.integer.watch_screen_mode);
            if (mode == 1) return true;
            if (mode == 2) return false;
        } catch (Exception ignored) {
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return ctx.getResources().getConfiguration().isScreenRound();
        }
        return false;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
