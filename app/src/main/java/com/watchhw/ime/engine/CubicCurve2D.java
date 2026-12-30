package com.watchhw.ime.engine;

/**
 * Pure-Java 2D cubic Bezier curve solver used by HanziLookup stroke scoring tables
 * and looseness range curves.
 */
public final class CubicCurve2D {

    private final double x1, y1, ctrlX1, ctrlY1, ctrlX2, ctrlY2, x2, y2;

    public CubicCurve2D(double x1, double y1,
                        double ctrlX1, double ctrlY1,
                        double ctrlX2, double ctrlY2,
                        double x2, double y2) {
        this.x1 = x1;
        this.y1 = y1;
        this.ctrlX1 = ctrlX1;
        this.ctrlY1 = ctrlY1;
        this.ctrlX2 = ctrlX2;
        this.ctrlY2 = ctrlY2;
        this.x2 = x2;
        this.y2 = y2;
    }

    public double x1() { return x1; }
    public double x2() { return x2; }

    private double getCx() { return 3.0 * (ctrlX1 - x1); }
    private double getCy() { return 3.0 * (ctrlY1 - y1); }
    private double getBx() { return 3.0 * (ctrlX2 - ctrlX1) - getCx(); }
    private double getBy() { return 3.0 * (ctrlY2 - ctrlY1) - getCy(); }
    private double getAx() { return x2 - x1 - getBx() - getCx(); }
    private double getAy() { return y2 - y1 - getBy() - getCy(); }

    public double getYOnCurve(double t) {
        double ay = getAy();
        double by = getBy();
        double cy = getCy();
        double t2 = t * t;
        double t3 = t * t2;
        return ay * t3 + by * t2 + cy * t + y1;
    }

    public double getFirstSolutionForX(double x) {
        double a = getAx();
        double b = getBx();
        double c = getCx();
        double d = x1 - x;

        if (Math.abs(a) < 1e-12) {
            // Degenerate quadratic/linear fallback
            if (Math.abs(b) > 1e-12) {
                double disc = c * c - 4.0 * b * d;
                if (disc >= 0) {
                    double r1 = (-c + Math.sqrt(disc)) / (2.0 * b);
                    if (r1 >= -1e-7 && r1 <= 1.0 + 1e-7) return clamp01(r1);
                    double r2 = (-c - Math.sqrt(disc)) / (2.0 * b);
                    if (r2 >= -1e-7 && r2 <= 1.0 + 1e-7) return clamp01(r2);
                }
            } else if (Math.abs(c) > 1e-12) {
                return clamp01(-d / c);
            }
            return 0.0;
        }

        double f = ((3.0 * c / a) - (b * b / (a * a))) / 3.0;
        double g = ((2.0 * b * b * b / (a * a * a)) - (9.0 * b * c / (a * a)) + (27.0 * d / a)) / 27.0;
        double h = (g * g / 4.0) + (f * f * f / 27.0);

        if (h > 0.0) {
            double u = -g;
            double r = (u / 2.0) + Math.sqrt(h);
            double s = Math.cbrt(r);
            double t = (u / 2.0) - Math.sqrt(h);
            double v = Math.cbrt(t);
            double root = (s + v) - (b / (3.0 * a));
            if (root >= -1e-7 && root <= 1.0 + 1e-7) return clamp01(root);
        } else if (Math.abs(f) < 1e-15 && Math.abs(g) < 1e-15 && Math.abs(h) < 1e-15) {
            double root = -Math.cbrt(d / a);
            if (root >= -1e-7 && root <= 1.0 + 1e-7) return clamp01(root);
        } else {
            double i = Math.sqrt(Math.max(0.0, (g * g / 4.0) - h));
            double j = Math.cbrt(i);
            double cosArg = (i > 1e-15) ? Math.max(-1.0, Math.min(1.0, -g / (2.0 * i))) : 0.0;
            double k = Math.acos(cosArg);
            double l = -j;
            double m = Math.cos(k / 3.0);
            double n = Math.sqrt(3.0) * Math.sin(k / 3.0);
            double p = -(b / (3.0 * a));
            double[] roots = new double[]{
                    2.0 * j * Math.cos(k / 3.0) + p,
                    l * (m + n) + p,
                    l * (m - n) + p
            };
            for (double root : roots) {
                if (root >= -1e-7 && root <= 1.0 + 1e-7) {
                    return clamp01(root);
                }
            }
        }
        return clamp01((x - x1) / Math.max(1e-9, (x2 - x1)));
    }

    private static double clamp01(double v) {
        if (v < 0.0) return 0.0;
        if (v > 1.0) return 1.0;
        return v;
    }
}
