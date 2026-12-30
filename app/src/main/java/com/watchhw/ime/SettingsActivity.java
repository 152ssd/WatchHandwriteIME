package com.watchhw.ime;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.watchhw.ime.core.ImePrefs;
import com.watchhw.ime.core.WatchHandwriteEngineHolder;
import com.watchhw.ime.engine.CloudHandwriteClient;

import java.util.List;

/**
 * Round-watch adapted settings & live handwriting test screen for WatchHandwriteIME (腕上手写).
 */
public class SettingsActivity extends Activity {

    private ImePrefs prefs;
    private ScrollView scrollView;
    private TextView tvStatus;
    private TextView tvDictStatus;
    private TextView btnOnlineMode;
    private TextView btnTestCloud;
    private TextView btnAutoCommit;
    private TextView btnLooseness;
    private EditText etTestInput;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new ImePrefs(this);

        buildUi();
        refreshStatus();

        WatchHandwriteEngineHolder.ensureLoaded(this, prefs.getLoosenessValue(),
                new WatchHandwriteEngineHolder.LoadCallback() {
                    @Override
                    public void onReady(final boolean ok, final String statusText) {
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (tvDictStatus != null) {
                                    tvDictStatus.setText(statusText);
                                    tvDictStatus.setTextColor(ok ? 0xFF34D399 : 0xFFF87171);
                                }
                            }
                        });
                    }
                });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent ev) {
        if (ev != null && ev.getAction() == MotionEvent.ACTION_SCROLL && scrollView != null) {
            float d = ev.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)
                    ? -ev.getAxisValue(MotionEvent.AXIS_SCROLL) : 0f;
            if (d == 0f) d = -ev.getAxisValue(MotionEvent.AXIS_VSCROLL);
            if (d == 0f) d = -ev.getAxisValue(MotionEvent.AXIS_SCROLL);
            if (d != 0f) {
                float capped = Math.max(-1.2f, Math.min(1.2f, d));
                scrollView.smoothScrollBy(0, Math.round(capped * dp(24)));
                return true;
            }
        }
        return super.dispatchGenericMotionEvent(ev);
    }

    private void buildUi() {
        Context ctx = this;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        boolean round = WatchHandwriteService.isRoundScreen(ctx);

        scrollView = new ScrollView(ctx);
        scrollView.setBackgroundColor(0xFF000000);
        scrollView.setClipToPadding(false);
        scrollView.setVerticalScrollBarEnabled(false);
        scrollView.setOverScrollMode(View.OVER_SCROLL_NEVER);

        int hPad = round ? Math.max(dp(26), Math.round(dm.widthPixels * 0.145f)) : dp(10);
        int topPad = round ? Math.max(dp(34), Math.round(dm.heightPixels * 0.165f)) : dp(10);
        int botPad = round ? Math.max(dp(46), Math.round(dm.heightPixels * 0.23f)) : dp(16);
        scrollView.setPadding(hPad, topPad, hPad, botPad);

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText("腕上手写 · 智能手表中文输入法");
        tvTitle.setTextColor(0xFFF1F5F9);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setGravity(Gravity.CENTER);
        col.addView(tvTitle);

        tvStatus = new TextView(ctx);
        tvStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tvStatus.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(4);
        col.addView(tvStatus, stLp);

        tvDictStatus = new TextView(ctx);
        tvDictStatus.setText("正在加载离线汉字库…");
        tvDictStatus.setTextColor(0xFF94A3B8);
        tvDictStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        tvDictStatus.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dsLp.topMargin = dp(2);
        col.addView(tvDictStatus, dsLp);

        // Live Handwriting Test Box
        etTestInput = new EditText(ctx);
        etTestInput.setBackgroundResource(R.drawable.bg_key);
        etTestInput.setHint("点此试写中文…");
        etTestInput.setHintTextColor(0xFF64748B);
        etTestInput.setTextColor(0xFFF8FAFC);
        etTestInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        etTestInput.setSingleLine(true);
        etTestInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        int ep = dp(9);
        etTestInput.setPadding(ep, dp(7), ep, dp(7));
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        etLp.topMargin = dp(8);
        col.addView(etTestInput, etLp);

        // Online cloud recognition toggle
        btnOnlineMode = makePill("", R.drawable.bg_key, 0xFF34D399, 11f, true);
        btnOnlineMode.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !prefs.isOnlineEnabled();
                prefs.setOnlineEnabled(next);
                refreshStatus();
                toast(next ? "已开启联网云端手写识别" : "已切为纯离线手写识别");
            }
        });
        col.addView(btnOnlineMode, pillLp(dp(7), dp(34)));

        // Cloud connectivity quick test
        btnTestCloud = makePill("测试联网手写连通性", R.drawable.bg_key, 0xFF38BDF8, 10.5f, false);
        btnTestCloud.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { runCloudTest(); }
        });
        col.addView(btnTestCloud, pillLp(dp(6), dp(32)));

        // Auto-commit delay toggle
        btnAutoCommit = makePill("", R.drawable.bg_key, 0xFFF1F5F9, 11f, false);
        btnAutoCommit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.cycleAutoCommitMs();
                refreshStatus();
                toast("自动上屏：" + prefs.getAutoCommitLabel());
            }
        });
        col.addView(btnAutoCommit, pillLp(dp(7), dp(34)));

        // Looseness toggle
        btnLooseness = makePill("", R.drawable.bg_key, 0xFF93C5FD, 11f, false);
        btnLooseness.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.cycleLoosenessLevel();
                WatchHandwriteEngineHolder.updateLoosenessIfNeeded(prefs.getLoosenessValue());
                refreshStatus();
                toast("识别宽容度：" + prefs.getLoosenessLabel());
            }
        });
        col.addView(btnLooseness, pillLp(dp(6), dp(34)));

        // Switch IME picker
        TextView btnSwitch = makePill("切换当前输入法", R.drawable.bg_key_primary, 0xFFFFFFFF, 11.5f, true);
        btnSwitch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showInputMethodPicker();
                }
            }
        });
        col.addView(btnSwitch, pillLp(dp(8), dp(34)));

        // Open System Input Method Settings
        TextView btnSysSet = makePill("系统输入法管理", R.drawable.bg_key, 0xFFCBD5E1, 11f, false);
        btnSysSet.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
                } catch (Exception e) {
                    toast("手表隐藏了系统输入法页，请使用 ADB 一键切换");
                }
            }
        });
        col.addView(btnSysSet, pillLp(dp(6), dp(32)));

        TextView tvTips = new TextView(ctx);
        tvTips.setText("使用小贴士：\n• 每写一笔顶部实时出字，停顿自动上屏或点选\n• 写错一笔点 ⌫ 可单笔撤回\n• 旋转表冠可左右浏览全部候选字\n• 点「英数」切数字/符号/英文，长按可切换输入法");
        tvTips.setTextColor(0xFF64748B);
        tvTips.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        tvTips.setLineSpacing(0f, 1.3f);
        LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tipLp.topMargin = dp(10);
        col.addView(tvTips, tipLp);

        scrollView.addView(col);
        setContentView(scrollView);
    }

    private void runCloudTest() {
        btnTestCloud.setEnabled(false);
        btnTestCloud.setText("正在测试联网手写…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final CloudHandwriteClient.CloudResult res = CloudHandwriteClient.testConnection();
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        btnTestCloud.setEnabled(true);
                        btnTestCloud.setText("测试联网手写连通性");
                        if (res.ok && !res.candidates.isEmpty()) {
                            toast("✓ 联网识别正常 (" + res.latencyMs + "ms) → " + res.candidates.get(0));
                        } else {
                            toast("联网测试失败（将自动用离线库）：" + res.error);
                        }
                    }
                });
            }
        }).start();
    }

    private void refreshStatus() {
        boolean online = prefs.isOnlineEnabled();
        btnOnlineMode.setText(online ? "联网手写识别：开（推荐·连笔强）" : "联网手写识别：关（纯离线）");
        btnOnlineMode.setTextColor(online ? 0xFF34D399 : 0xFF94A3B8);
        btnAutoCommit.setText("自动上屏：" + prefs.getAutoCommitLabel());
        btnLooseness.setText("笔画识别：" + prefs.getLoosenessLabel());

        String curIme = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        boolean isDefault = curIme != null && curIme.contains(getPackageName());
        boolean isEnabled = false;
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            List<InputMethodInfo> list = imm.getEnabledInputMethodList();
            if (list != null) {
                for (InputMethodInfo info : list) {
                    if (getPackageName().equals(info.getPackageName())) {
                        isEnabled = true;
                        break;
                    }
                }
            }
        }

        if (isDefault) {
            tvStatus.setText("● 已启用并设为默认输入法");
            tvStatus.setTextColor(0xFF34D399);
        } else if (isEnabled) {
            tvStatus.setText("● 已启用（点下方切换为默认）");
            tvStatus.setTextColor(0xFF38BDF8);
        } else {
            tvStatus.setText("○ 尚未启用（请在系统设置或 ADB 启用）");
            tvStatus.setTextColor(0xFFFBBF24);
        }
    }

    private TextView makePill(String text, int bgRes, int fg, float sp, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setBackgroundResource(bgRes);
        tv.setTextColor(fg);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTypeface(null, bold ? Typeface.BOLD : Typeface.NORMAL);
        tv.setGravity(Gravity.CENTER);
        return tv;
    }

    private LinearLayout.LayoutParams pillLp(int topMargin, int height) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, height);
        lp.topMargin = topMargin;
        return lp;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
