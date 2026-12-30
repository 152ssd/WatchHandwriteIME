package com.watchhw.ime.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;

import com.watchhw.ime.engine.TimedStroke;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Watch-tuned low-latency handwriting canvas:
 * - Excludes Android 10/11 system edge swipe-back gestures so horizontal strokes never drop
 * - Calls requestDisallowInterceptTouchEvent(true) & locks primary pointer against bezel palm touches
 * - Consumes full hardware MotionEvent history for silky curves & sharp stroke corners
 * - Exports BOTH bounding-box-normalized 256x256 strokes (for accurate offline recognition)
 *   AND raw timed (x, y, tMs) traces (for Google cloud deep-learning handwriting recognition)
 */
public class HandwriteCanvasView extends View {

    public interface StrokeListener {
        void onStrokesUpdated(List<List<float[]>> offlineNormalizedStrokes,
                              List<TimedStroke> rawTimedStrokes,
                              int canvasWidth, int canvasHeight);
        void onAutoCommitTriggered();
    }

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint guidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint inkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF cardRect = new RectF();
    private final List<TimedStroke> timedStrokes = new ArrayList<>();
    private final List<Path> strokePaths = new ArrayList<>();

    private TimedStroke activeStroke = null;
    private Path activePath = null;
    private int activePointerId = MotionEvent.INVALID_POINTER_ID;
    private float lastX, lastY;
    private long firstStrokeTimeMs = 0L;

    private StrokeListener listener;
    private int autoCommitDelayMs = 850;
    private long autoCommitStartMs = 0L;
    private boolean autoCommitPending = false;
    private String emptyHintText = "在此手写汉字";
    private float density = 2f;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable autoCommitTicker = new Runnable() {
        @Override
        public void run() {
            if (!autoCommitPending || autoCommitDelayMs <= 0) return;
            long elapsed = System.currentTimeMillis() - autoCommitStartMs;
            if (elapsed >= autoCommitDelayMs) {
                autoCommitPending = false;
                invalidate();
                if (listener != null && !timedStrokes.isEmpty()) {
                    listener.onAutoCommitTriggered();
                }
            } else {
                invalidate();
                handler.postDelayed(this, 30L);
            }
        }
    };

    public HandwriteCanvasView(Context context) {
        super(context);
        init(context);
    }

    public HandwriteCanvasView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context ctx) {
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        density = dm.density;

        bgPaint.setColor(0xFF0A101D);
        bgPaint.setStyle(Paint.Style.FILL);

        borderPaint.setColor(0xFF233352);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(1.2f * density);

        guidePaint.setColor(0xFF1A253B);
        guidePaint.setStyle(Paint.Style.STROKE);
        guidePaint.setStrokeWidth(1f * density);
        guidePaint.setPathEffect(new DashPathEffect(new float[]{4f * density, 4f * density}, 0f));

        hintPaint.setColor(0xFF475569);
        hintPaint.setTextAlign(Paint.Align.CENTER);
        hintPaint.setTextSize(11.5f * density);

        glowPaint.setColor(0x6638BDF8);
        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStrokeJoin(Paint.Join.ROUND);
        glowPaint.setStrokeWidth(7.0f * density);

        inkPaint.setColor(0xFFF8FAFC);
        inkPaint.setStyle(Paint.Style.STROKE);
        inkPaint.setStrokeCap(Paint.Cap.ROUND);
        inkPaint.setStrokeJoin(Paint.Join.ROUND);
        inkPaint.setStrokeWidth(3.4f * density);

        progressPaint.setColor(0xFF38BDF8);
        progressPaint.setStyle(Paint.Style.FILL);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        // Prevent Wear OS / OPPO Watch Android 11 edge-swipe back gesture from stealing left-to-right strokes!
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            int w = right - left;
            int h = bottom - top;
            if (w > 0 && h > 0) {
                setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, w, h)));
            }
        }
    }

    public void setStrokeListener(StrokeListener listener) {
        this.listener = listener;
    }

    public void setAutoCommitDelayMs(int delayMs) {
        this.autoCommitDelayMs = Math.max(0, delayMs);
    }

    public void setEmptyHintText(String hint) {
        this.emptyHintText = hint == null ? "" : hint;
        invalidate();
    }

    public boolean hasStrokes() {
        return !timedStrokes.isEmpty();
    }

    public void clear() {
        cancelAutoCommit();
        timedStrokes.clear();
        strokePaths.clear();
        activeStroke = null;
        activePath = null;
        activePointerId = MotionEvent.INVALID_POINTER_ID;
        firstStrokeTimeMs = 0L;
        invalidate();
    }

    public boolean undoLastStroke() {
        cancelAutoCommit();
        if (timedStrokes.isEmpty()) return false;
        timedStrokes.remove(timedStrokes.size() - 1);
        strokePaths.remove(strokePaths.size() - 1);
        if (timedStrokes.isEmpty()) {
            firstStrokeTimeMs = 0L;
        }
        invalidate();
        notifyListener();
        if (!timedStrokes.isEmpty() && autoCommitDelayMs > 0) {
            scheduleAutoCommit();
        }
        return true;
    }

    private void cancelAutoCommit() {
        autoCommitPending = false;
        handler.removeCallbacks(autoCommitTicker);
    }

    public void pauseAutoCommitBriefly(int extraMs) {
        if (autoCommitDelayMs <= 0 || timedStrokes.isEmpty()) return;
        cancelAutoCommit();
        autoCommitStartMs = System.currentTimeMillis() - Math.max(0, autoCommitDelayMs - extraMs);
        autoCommitPending = true;
        handler.postDelayed(autoCommitTicker, 30L);
    }

    private void scheduleAutoCommit() {
        if (autoCommitDelayMs <= 0 || timedStrokes.isEmpty()) return;
        cancelAutoCommit();
        autoCommitStartMs = System.currentTimeMillis();
        autoCommitPending = true;
        handler.postDelayed(autoCommitTicker, 30L);
    }

    /**
     * Normalizes the DRAWN CHARACTER'S OWN bounding box into [18..238] inside 256x256
     * (preserving aspect ratio) so HanziAnalyzer's MIN_SEGMENT_LENGTH=12.5 accurately preserves
     * all corners and hooks even on wide rectangular watch pads!
     */
    public List<List<float[]>> exportOfflineNormalizedStrokes() {
        if (timedStrokes.isEmpty()) return new ArrayList<>();

        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (TimedStroke s : timedStrokes) {
            for (int i = 0; i < s.size(); i++) {
                float px = s.x(i);
                float py = s.y(i);
                if (px < minX) minX = px;
                if (px > maxX) maxX = px;
                if (py < minY) minY = py;
                if (py > maxY) maxY = py;
            }
        }
        float bw = maxX - minX;
        float bh = maxY - minY;
        float side = Math.max(bw, bh);

        float targetBox = 216f;
        float scale = (side > 4f) ? (targetBox / side) : 1f;
        float offX = 128f - (minX + bw * 0.5f) * scale;
        float offY = 128f - (minY + bh * 0.5f) * scale;

        List<List<float[]>> out = new ArrayList<>(timedStrokes.size());
        for (TimedStroke s : timedStrokes) {
            List<float[]> pts = new ArrayList<>(s.size());
            for (int i = 0; i < s.size(); i++) {
                float nx = Math.max(0f, Math.min(256f, s.x(i) * scale + offX));
                float ny = Math.max(0f, Math.min(256f, s.y(i) * scale + offY));
                pts.add(new float[]{nx, ny});
            }
            out.add(pts);
        }
        return out;
    }

    /**
     * Snapshots raw timed strokes (x, y, tMs) for cloud neural handwriting recognition.
     */
    public List<TimedStroke> exportTimedStrokesCopy() {
        List<TimedStroke> out = new ArrayList<>(timedStrokes.size());
        for (TimedStroke s : timedStrokes) {
            out.add(s.copy());
        }
        return out;
    }

    private void notifyListener() {
        if (listener != null) {
            listener.onStrokesUpdated(
                    exportOfflineNormalizedStrokes(),
                    exportTimedStrokesCopy(),
                    Math.max(1, getWidth()),
                    Math.max(1, getHeight()));
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float inset = 1f * density;
        float radius = 14f * density;
        cardRect.set(inset, inset, w - inset, h - inset);
        canvas.drawRoundRect(cardRect, radius, radius, bgPaint);
        canvas.drawRoundRect(cardRect, radius, radius, borderPaint);

        // Subtle 田字格 center crosshairs
        float midX = w * 0.5f;
        float midY = h * 0.5f;
        canvas.drawLine(12f * density, midY, w - 12f * density, midY, guidePaint);
        canvas.drawLine(midX, 8f * density, midX, h - 8f * density, guidePaint);

        if (timedStrokes.isEmpty()) {
            if (!emptyHintText.isEmpty()) {
                Paint.FontMetrics fm = hintPaint.getFontMetrics();
                float textY = midY - (fm.ascent + fm.descent) * 0.5f;
                canvas.drawText(emptyHintText, midX, textY, hintPaint);
            }
            return;
        }

        for (int i = 0; i < strokePaths.size(); i++) {
            Path p = strokePaths.get(i);
            canvas.drawPath(p, glowPaint);
            canvas.drawPath(p, inkPaint);
        }

        if (autoCommitPending && autoCommitDelayMs > 0) {
            float elapsed = Math.min(autoCommitDelayMs, System.currentTimeMillis() - autoCommitStartMs);
            float frac = 1f - (elapsed / (float) autoCommitDelayMs);
            float barPad = 14f * density;
            float barMaxW = Math.max(0f, w - barPad * 2f);
            float barH = 2.2f * density;
            float barY = h - 4.5f * density;
            canvas.drawRoundRect(barPad, barY, barPad + barMaxW * frac, barY + barH,
                    barH, barH, progressPaint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                ViewParent parent = getParent();
                if (parent != null) {
                    parent.requestDisallowInterceptTouchEvent(true);
                }
                cancelAutoCommit();
                activePointerId = event.getPointerId(0);
                float x = clampX(event.getX(0));
                float y = clampY(event.getY(0));
                long evTime = event.getEventTime();
                if (timedStrokes.isEmpty() || firstStrokeTimeMs == 0L) {
                    firstStrokeTimeMs = evTime;
                }
                int relT = (int) Math.max(0L, evTime - firstStrokeTimeMs);

                activeStroke = new TimedStroke();
                activeStroke.addPoint(x, y, relT);
                activePath = new Path();
                activePath.moveTo(x, y);
                activePath.lineTo(x + 0.25f, y + 0.25f);

                timedStrokes.add(activeStroke);
                strokePaths.add(activePath);
                lastX = x;
                lastY = y;
                invalidate();
                return true;
            }

            case MotionEvent.ACTION_MOVE: {
                if (activeStroke == null || activePath == null || activePointerId == MotionEvent.INVALID_POINTER_ID) {
                    return true;
                }
                int pIdx = event.findPointerIndex(activePointerId);
                if (pIdx < 0) return true;

                // Replay ALL batched hardware touch points so curves & corners are never dropped!
                int histSize = event.getHistorySize();
                for (int h = 0; h < histSize; h++) {
                    appendMovePoint(
                            clampX(event.getHistoricalX(pIdx, h)),
                            clampY(event.getHistoricalY(pIdx, h)),
                            event.getHistoricalEventTime(h));
                }
                appendMovePoint(
                        clampX(event.getX(pIdx)),
                        clampY(event.getY(pIdx)),
                        event.getEventTime());
                invalidate();
                return true;
            }

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                if (activePointerId == MotionEvent.INVALID_POINTER_ID) return true;
                int upIdx = event.getActionIndex();
                if (action == MotionEvent.ACTION_POINTER_UP
                        && event.getPointerId(upIdx) != activePointerId) {
                    return true; // Ignore secondary bezel finger lift
                }
                int pIdx = event.findPointerIndex(activePointerId);
                if (activeStroke != null && activePath != null && pIdx >= 0) {
                    float x = clampX(event.getX(pIdx));
                    float y = clampY(event.getY(pIdx));
                    int relT = (int) Math.max(0L, event.getEventTime() - firstStrokeTimeMs);
                    activePath.lineTo(x, y);
                    activeStroke.addPoint(x, y, relT);
                }
                activeStroke = null;
                activePath = null;
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                invalidate();
                notifyListener();
                scheduleAutoCommit();
                return true;
            }

            case MotionEvent.ACTION_CANCEL: {
                // Cleanly discard an interrupted/system-cancelled stroke instead of corrupting recognition
                if (activeStroke != null && !timedStrokes.isEmpty()
                        && timedStrokes.get(timedStrokes.size() - 1) == activeStroke) {
                    timedStrokes.remove(timedStrokes.size() - 1);
                    strokePaths.remove(strokePaths.size() - 1);
                }
                activeStroke = null;
                activePath = null;
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                invalidate();
                if (!timedStrokes.isEmpty()) {
                    scheduleAutoCommit();
                }
                return true;
            }

            default:
                return super.onTouchEvent(event);
        }
    }

    private void appendMovePoint(float x, float y, long evTime) {
        float dx = Math.abs(x - lastX);
        float dy = Math.abs(y - lastY);
        if (dx >= 1.2f || dy >= 1.2f) {
            activePath.quadTo(lastX, lastY, (x + lastX) * 0.5f, (y + lastY) * 0.5f);
            int relT = (int) Math.max(0L, evTime - firstStrokeTimeMs);
            activeStroke.addPoint(x, y, relT);
            lastX = x;
            lastY = y;
        }
    }

    private float clampX(float x) {
        return Math.max(0f, Math.min(Math.max(1, getWidth()), x));
    }

    private float clampY(float y) {
        return Math.max(0f, Math.min(Math.max(1, getHeight()), y));
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        cancelAutoCommit();
    }
}
