package com.watchhw.ime.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * High-speed pure-Java HanziLookup DP stroke matcher with dual-model fusion
 * (MakeMeAHanzi position-aware + Original HanziLookup tolerance) and Simplified Chinese
 * frequency boosting. Runs in <15ms on watch hardware with zero native library dependencies.
 */
public final class HanziMatcher {

    private static final int MAX_STROKE_COUNT = 48;
    private static final int MAX_SUBSTROKE_COUNT = 64;
    private static final double DEFAULT_LOOSENESS = 0.16;
    private static final double AVG_SUBSTROKE_LENGTH = 0.33;
    private static final double SKIP_PENALTY_MULTIPLIER = 1.75;
    private static final double CORRECT_NUM_STROKES_BONUS = 0.10;
    private static final int CORRECT_NUM_STROKES_CAP = 10;

    private static final double[] DIRECTION_SCORE_TABLE = new double[256];
    private static final double[] LENGTH_SCORE_TABLE = new double[129];
    private static final double[] POS_SCORE_TABLE = new double[451];

    static {
        CubicCurve2D dirCurve = new CubicCurve2D(0.0, 1.0, 0.5, 1.0, 0.25, -2.0, 1.0, 1.0);
        initCurveTable(dirCurve, DIRECTION_SCORE_TABLE);

        CubicCurve2D lenCurve = new CubicCurve2D(0.0, 0.0, 0.25, 1.0, 0.75, 1.0, 1.0, 1.0);
        initCurveTable(lenCurve, LENGTH_SCORE_TABLE);

        for (int i = 0; i <= 450; i++) {
            POS_SCORE_TABLE[i] = 1.0 - Math.sqrt(i) / 22.0;
        }
    }

    private static void initCurveTable(CubicCurve2D curve, double[] out) {
        double x1 = curve.x1();
        double x2 = curve.x2();
        double inc = (x2 - x1) / out.length;
        double x = x1;
        for (int i = 0; i < out.length; i++) {
            double t = curve.getFirstSolutionForX(Math.min(x, x2));
            out[i] = curve.getYOnCurve(t);
            x += inc;
        }
    }

    public static final class Candidate {
        public final char character;
        public final double score;

        public Candidate(char character, double score) {
            this.character = character;
            this.score = score;
        }
    }

    private final HanziDataset mmahData;
    private final HanziDataset origData;
    private final double looseness;
    private final double[][] scoreMatrix = new double[MAX_SUBSTROKE_COUNT + 1][MAX_SUBSTROKE_COUNT + 1];

    public HanziMatcher(HanziDataset mmahData, HanziDataset origData) {
        this(mmahData, origData, DEFAULT_LOOSENESS);
    }

    public HanziMatcher(HanziDataset mmahData, HanziDataset origData, double looseness) {
        this.mmahData = mmahData;
        this.origData = origData;
        this.looseness = looseness;
        for (int i = 0; i <= MAX_SUBSTROKE_COUNT; i++) {
            double penalty = -AVG_SUBSTROKE_LENGTH * SKIP_PENALTY_MULTIPLIER * i;
            scoreMatrix[i][0] = penalty;
            scoreMatrix[0][i] = penalty;
        }
    }

    /**
     * Thread-safe recognition call returning top-N ranked Simplified-prioritized Chinese characters.
     */
    public synchronized List<Candidate> match(HanziAnalyzer.AnalyzedChar analyzed, int limit) {
        if (analyzed == null || analyzed.strokeCount <= 0 || analyzed.subStrokes.isEmpty()) {
            return new ArrayList<>();
        }
        int inputSubsCount = Math.min(analyzed.subStrokes.size(), MAX_SUBSTROKE_COUNT);
        int[] inDir = new int[inputSubsCount];
        int[] inLen = new int[inputSubsCount];
        int[] inCx = new int[inputSubsCount];
        int[] inCy = new int[inputSubsCount];
        for (int i = 0; i < inputSubsCount; i++) {
            HanziAnalyzer.SubStroke ss = analyzed.subStrokes.get(i);
            inDir[i] = ss.direction;
            inLen[i] = ss.length;
            inCx[i] = ss.centerX;
            inCy[i] = ss.centerY;
        }

        int strokeCount = analyzed.strokeCount;
        int strokeRange = getStrokesRange(strokeCount);
        int minStrokes = Math.max(strokeCount - strokeRange, 1);
        int maxStrokes = Math.min(strokeCount + strokeRange, MAX_STROKE_COUNT);

        int subRange = getSubStrokesRange(inputSubsCount);
        int minSubs = Math.max(inputSubsCount - subRange, 1);
        int maxSubs = Math.min(inputSubsCount + subRange, MAX_SUBSTROKE_COUNT);

        Map<Character, Double> mergedScores = new HashMap<>(64);

        if (mmahData != null) {
            List<Candidate> mmahHits = scanDataset(mmahData, strokeCount, minStrokes, maxStrokes,
                    inputSubsCount, subRange, minSubs, maxSubs, inDir, inLen, inCx, inCy, limit * 2);
            for (Candidate c : mmahHits) {
                // Slight preference (+0.04) for position-aware MakeMeAHanzi matches
                double s = c.score + 0.04;
                Double prev = mergedScores.get(c.character);
                if (prev == null || s > prev) {
                    mergedScores.put(c.character, s);
                }
            }
        }

        if (origData != null) {
            List<Candidate> origHits = scanDataset(origData, strokeCount, minStrokes, maxStrokes,
                    inputSubsCount, subRange, minSubs, maxSubs, inDir, inLen, inCx, inCy, limit * 2);
            for (Candidate c : origHits) {
                Double prev = mergedScores.get(c.character);
                if (prev == null) {
                    mergedScores.put(c.character, c.score);
                } else {
                    // Agreement between BOTH datasets is a strong confidence signal!
                    mergedScores.put(c.character, Math.max(prev, c.score) + 0.06);
                }
            }
        }

        List<Candidate> ranked = new ArrayList<>(mergedScores.size());
        for (Map.Entry<Character, Double> entry : mergedScores.entrySet()) {
            char ch = entry.getKey();
            double adjusted = entry.getValue() + ChineseLexicon.frequencyBonus(ch);
            ranked.add(new Candidate(ch, adjusted));
        }

        Collections.sort(ranked, new Comparator<Candidate>() {
            @Override
            public int compare(Candidate a, Candidate b) {
                return Double.compare(b.score, a.score);
            }
        });

        if (ranked.size() > limit) {
            return new ArrayList<>(ranked.subList(0, limit));
        }
        return ranked;
    }

    private List<Candidate> scanDataset(HanziDataset data,
                                        int inputStrokeCount, int minStrokes, int maxStrokes,
                                        int inputSubsCount, int subRange, int minSubs, int maxSubs,
                                        int[] inDir, int[] inLen, int[] inCx, int[] inCy,
                                        int topK) {
        char[] topChars = new char[topK];
        double[] topScores = new double[topK];
        int topCount = 0;

        byte[] sbin = data.subStrokeBytes;
        int sbinLen = sbin.length;

        for (int cix = 0; cix < data.count; cix++) {
            int cmpStrokes = data.strokeCounts[cix] & 0xFF;
            if (cmpStrokes < minStrokes || cmpStrokes > maxStrokes) continue;

            int cmpSubs = data.subStrokeCounts[cix] & 0xFF;
            if (cmpSubs < minSubs || cmpSubs > maxSubs || cmpSubs > MAX_SUBSTROKE_COUNT) continue;

            int baseOff = data.subStrokeOffsets[cix];
            if (baseOff < 0 || baseOff + cmpSubs * 3 > sbinLen) continue;

            double score = computeDpScore(inputSubsCount, cmpSubs, subRange,
                    inDir, inLen, inCx, inCy, sbin, baseOff);

            if (inputStrokeCount == cmpStrokes && inputStrokeCount < CORRECT_NUM_STROKES_CAP) {
                double bonus = CORRECT_NUM_STROKES_BONUS
                        * (CORRECT_NUM_STROKES_CAP - inputStrokeCount) / CORRECT_NUM_STROKES_CAP;
                score += bonus * Math.abs(score);
            }

            if (topCount == topK && score <= topScores[topCount - 1]) continue;

            char ch = data.characters[cix];
            int existing = -1;
            for (int k = 0; k < topCount; k++) {
                if (topChars[k] == ch) {
                    existing = k;
                    break;
                }
            }
            if (existing >= 0) {
                if (score <= topScores[existing]) continue;
                for (int k = existing; k < topCount - 1; k++) {
                    topChars[k] = topChars[k + 1];
                    topScores[k] = topScores[k + 1];
                }
                topCount--;
            }

            int pos = topCount;
            while (pos > 0 && topScores[pos - 1] < score) {
                if (pos < topK) {
                    topChars[pos] = topChars[pos - 1];
                    topScores[pos] = topScores[pos - 1];
                }
                pos--;
            }
            if (pos < topK) {
                topChars[pos] = ch;
                topScores[pos] = score;
                if (topCount < topK) topCount++;
            }
        }

        List<Candidate> result = new ArrayList<>(topCount);
        for (int k = 0; k < topCount; k++) {
            result.add(new Candidate(topChars[k], topScores[k]));
        }
        return result;
    }

    private double computeDpScore(int inN, int cmpN, int subRange,
                                  int[] inDir, int[] inLen, int[] inCx, int[] inCy,
                                  byte[] sbin, int baseOff) {
        double[][] mat = scoreMatrix;
        for (int x = 0; x < inN; x++) {
            int iDir = inDir[x];
            int iLen = inLen[x];
            int iCx = inCx[x];
            int iCy = inCy[x];
            double skip1Penalty = (iLen / 256.0) * SKIP_PENALTY_MULTIPLIER;

            for (int y = 0; y < cmpN; y++) {
                double newScore = Double.NEGATIVE_INFINITY;
                if (Math.abs(x - y) <= subRange) {
                    int off = baseOff + y * 3;
                    int cDir = sbin[off] & 0xFF;
                    int cLen = sbin[off + 1] & 0xFF;
                    int cCenter = sbin[off + 2] & 0xFF;

                    double skip1 = mat[x][y + 1] - skip1Penalty;
                    double skip2 = mat[x + 1][y] - (cLen / 256.0) * SKIP_PENALTY_MULTIPLIER;
                    double skipScore = Math.max(skip1, skip2);

                    double matchScore = computeSubStrokeScore(iDir, iLen, iCx, iCy, cDir, cLen, cCenter);
                    double prevScore = mat[x][y];
                    newScore = Math.max(prevScore + matchScore, skipScore);
                }
                mat[x + 1][y + 1] = newScore;
            }
        }
        return mat[inN][cmpN];
    }

    private static double computeSubStrokeScore(int inputDir, int inputLen, int inputCx, int inputCy,
                                                int repoDir, int repoLen, int repoCenterByte) {
        int theta = Math.abs(inputDir - repoDir);
        if (theta > 255) theta = 255;
        double dirScore = DIRECTION_SCORE_TABLE[theta];
        if (inputLen < 64) {
            double shortMax = Math.min(1.0, 1.0 - dirScore);
            dirScore += shortMax * (1.0 - (inputLen / 64.0));
        }

        int ratio;
        if (inputLen <= 0 && repoLen <= 0) {
            ratio = 128;
        } else if (inputLen > repoLen) {
            ratio = (int) Math.round((repoLen << 7) / (double) inputLen);
        } else {
            ratio = (int) Math.round((inputLen << 7) / (double) repoLen);
        }
        if (ratio < 0) ratio = 0;
        if (ratio > 128) ratio = 128;
        double lenScore = LENGTH_SCORE_TABLE[ratio];

        double score = lenScore * dirScore;

        if (repoCenterByte > 0) {
            int rCx = (repoCenterByte & 0xF0) >>> 4;
            int rCy = repoCenterByte & 0x0F;
            int dx = inputCx - rCx;
            int dy = inputCy - rCy;
            int sq = dx * dx + dy * dy;
            if (sq > 450) sq = 450;
            double closeness = POS_SCORE_TABLE[sq];
            if (closeness > 1e-4) {
                if (score > 0.0) score *= closeness;
                else score /= closeness;
            }
        }
        return score;
    }

    private int getStrokesRange(int strokeCount) {
        if (looseness <= 0.0) return 0;
        if (looseness >= 1.0) return MAX_STROKE_COUNT;
        CubicCurve2D curve = new CubicCurve2D(
                0.0, 0.0,
                0.35, strokeCount * 0.4,
                0.60, strokeCount,
                1.0, MAX_STROKE_COUNT);
        double t = curve.getFirstSolutionForX(looseness);
        return Math.max(1, (int) Math.round(curve.getYOnCurve(t)));
    }

    private int getSubStrokesRange(int subStrokeCount) {
        if (looseness >= 1.0) return MAX_SUBSTROKE_COUNT;
        double y0 = subStrokeCount * 0.25;
        double ctrl1Y = 1.5 * y0;
        double ctrl2Y = 1.5 * ctrl1Y;
        CubicCurve2D curve = new CubicCurve2D(
                0.0, y0,
                0.40, ctrl1Y,
                0.75, ctrl2Y,
                1.0, MAX_SUBSTROKE_COUNT);
        double t = curve.getFirstSolutionForX(looseness);
        return Math.max(2, (int) Math.round(curve.getYOnCurve(t)));
    }
}
