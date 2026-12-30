package com.watchhw.ime.engine;

import java.util.Arrays;

/**
 * Compact primitive storage for one timed handwriting stroke (x, y, tMs).
 */
public final class TimedStroke {
    private float[] xs = new float[32];
    private float[] ys = new float[32];
    private int[] ts = new int[32];
    private int count = 0;

    public void addPoint(float x, float y, int tMs) {
        if (count >= xs.length) {
            int next = xs.length * 2;
            xs = Arrays.copyOf(xs, next);
            ys = Arrays.copyOf(ys, next);
            ts = Arrays.copyOf(ts, next);
        }
        xs[count] = x;
        ys[count] = y;
        ts[count] = tMs;
        count++;
    }

    public int size() { return count; }
    public float x(int i) { return xs[i]; }
    public float y(int i) { return ys[i]; }
    public int t(int i) { return ts[i]; }

    public TimedStroke copy() {
        TimedStroke c = new TimedStroke();
        c.xs = Arrays.copyOf(xs, Math.max(1, count));
        c.ys = Arrays.copyOf(ys, Math.max(1, count));
        c.ts = Arrays.copyOf(ts, Math.max(1, count));
        c.count = count;
        return c;
    }
}
