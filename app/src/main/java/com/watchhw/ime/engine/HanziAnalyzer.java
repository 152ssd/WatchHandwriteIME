package com.watchhw.ime.engine;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java stroke-to-substroke analyzer ported faithfully from HanziLookupJS.
 * Expects raw strokes normalized into a 256x256 virtual canvas.
 */
public final class HanziAnalyzer {

    private static final double MIN_SEGMENT_LENGTH = 12.5;
    private static final double MAX_LOCAL_LENGTH_RATIO = 1.1;
    private static final double MAX_RUNNING_LENGTH_RATIO = 1.09;

    public static final class SubStroke {
        public final int direction; // [0..255]
        public final int length;    // [0..255]
        public final int centerX;   // [0..15]
        public final int centerY;   // [0..15]

        public SubStroke(int direction, int length, int centerX, int centerY) {
            this.direction = direction;
            this.length = length;
            this.centerX = centerX;
            this.centerY = centerY;
        }
    }

    public static final class AnalyzedChar {
        public final int strokeCount;
        public final List<SubStroke> subStrokes;

        public AnalyzedChar(int strokeCount, List<SubStroke> subStrokes) {
            this.strokeCount = strokeCount;
            this.subStrokes = subStrokes;
        }
    }

    private HanziAnalyzer() {}

    /**
     * Analyzes raw user strokes (each stroke is a List of float[]{x, y} in [0..256]).
     */
    public static AnalyzedChar analyze(List<List<float[]>> rawStrokes) {
        if (rawStrokes == null || rawStrokes.isEmpty()) {
            return new AnalyzedChar(0, new ArrayList<SubStroke>());
        }

        double left = Double.MAX_VALUE;
        double right = -Double.MAX_VALUE;
        double top = Double.MAX_VALUE;
        double bottom = -Double.MAX_VALUE;

        int validStrokes = 0;
        for (List<float[]> stroke : rawStrokes) {
            if (stroke == null || stroke.isEmpty()) continue;
            validStrokes++;
            for (float[] pt : stroke) {
                if (pt[0] < left) left = pt[0];
                if (pt[0] > right) right = pt[0];
                if (pt[1] < top) top = pt[1];
                if (pt[1] > bottom) bottom = pt[1];
            }
        }
        if (validStrokes == 0) {
            return new AnalyzedChar(0, new ArrayList<SubStroke>());
        }

        double width = Math.max(0.0, right - left);
        double height = Math.max(0.0, bottom - top);
        double maxSide = Math.max(width, height);
        // Guard tiny dot-only strokes so normalizer never divides by 0
        double normalizer = (maxSide > 1e-3) ? Math.sqrt(2.0 * maxSide * maxSide) : 1.0;

        List<SubStroke> allSubs = new ArrayList<>();
        for (List<float[]> stroke : rawStrokes) {
            if (stroke == null || stroke.isEmpty()) continue;
            if (stroke.size() == 1) {
                // Single tap / tiny dot stroke ("丶")
                float[] p = stroke.get(0);
                int[] c = normCenter(p, p, left, right, top, bottom);
                allSubs.add(new SubStroke(32, 16, c[0], c[1]));
                continue;
            }
            List<Integer> pivots = findPivotIndexes(stroke);
            int prevIx = 0;
            for (int k = 0; k < pivots.size(); k++) {
                int ix = pivots.get(k);
                if (ix == prevIx) continue;
                float[] a = stroke.get(prevIx);
                float[] b = stroke.get(ix);

                double dRad = directionRad(a, b);
                int dirByte = (int) Math.round(dRad * 256.0 / (Math.PI * 2.0));
                dirByte = ((dirByte % 256) + 256) % 256;

                double normLen = Math.min(1.0, dist(a, b) / normalizer);
                int lenByte = (int) Math.round(normLen * 255.0);
                lenByte = Math.max(1, Math.min(255, lenByte));

                int[] c = normCenter(a, b, left, right, top, bottom);
                allSubs.add(new SubStroke(dirByte, lenByte, c[0], c[1]));
                prevIx = ix;
            }
        }

        return new AnalyzedChar(validStrokes, allSubs);
    }

    private static List<Integer> findPivotIndexes(List<float[]> pts) {
        int n = pts.size();
        boolean[] markers = new boolean[n];
        markers[0] = true;
        if (n == 2) {
            markers[1] = true;
            List<Integer> res = new ArrayList<>(2);
            res.add(0);
            res.add(1);
            return res;
        }

        int prevPtIx = 0;
        int firstPtIx = 0;
        int pivotPtIx = 1;

        double localLength = dist(pts.get(firstPtIx), pts.get(pivotPtIx));
        double runningLength = localLength;

        for (int i = 2; i < n; i++) {
            float[] nextPoint = pts.get(i);
            double pivotLength = dist(pts.get(pivotPtIx), nextPoint);
            localLength += pivotLength;
            runningLength += pivotLength;

            double distFromPrevious = dist(pts.get(prevPtIx), nextPoint);
            double distFromFirst = dist(pts.get(firstPtIx), nextPoint);

            if (localLength > MAX_LOCAL_LENGTH_RATIO * distFromPrevious
                    || runningLength > MAX_RUNNING_LENGTH_RATIO * distFromFirst) {
                if (markers[prevPtIx] && dist(pts.get(prevPtIx), pts.get(pivotPtIx)) < MIN_SEGMENT_LENGTH) {
                    markers[prevPtIx] = false;
                }
                markers[pivotPtIx] = true;
                runningLength = pivotLength;
                firstPtIx = pivotPtIx;
            }
            localLength = pivotLength;
            prevPtIx = pivotPtIx;
            pivotPtIx = i;
        }

        markers[pivotPtIx] = true;
        if (markers[prevPtIx] && dist(pts.get(prevPtIx), pts.get(pivotPtIx)) < MIN_SEGMENT_LENGTH && prevPtIx != 0) {
            markers[prevPtIx] = false;
        }

        List<Integer> res = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (markers[i]) res.add(i);
        }
        if (res.size() < 2) {
            res.clear();
            res.add(0);
            res.add(n - 1);
        }
        return res;
    }

    private static double dist(float[] a, float[] b) {
        double dx = a[0] - b[0];
        double dy = a[1] - b[1];
        return Math.sqrt(dx * dx + dy * dy);
    }

    private static double directionRad(float[] a, float[] b) {
        double dx = a[0] - b[0];
        double dy = a[1] - b[1];
        return Math.PI - Math.atan2(dy, dx);
    }

    private static int[] normCenter(float[] a, float[] b,
                                    double left, double right, double top, double bottom) {
        double x = (a[0] + b[0]) * 0.5;
        double y = (a[1] + b[1]) * 0.5;
        double w = right - left;
        double h = bottom - top;
        double side = Math.max(w, h);
        if (side <= 1e-3) {
            return new int[]{7, 7};
        }
        double nx, ny;
        if (w > h) {
            nx = (x - left) / side;
            ny = (y - top + (side - h) * 0.5) / side;
        } else {
            nx = (x - left + (side - w) * 0.5) / side;
            ny = (y - top) / side;
        }
        int cx = Math.max(0, Math.min(15, (int) Math.round(nx * 15.0)));
        int cy = Math.max(0, Math.min(15, (int) Math.round(ny * 15.0)));
        return new int[]{cx, cy};
    }
}
