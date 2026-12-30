package com.watchhw.ime;

import com.watchhw.ime.engine.ChineseLexicon;
import com.watchhw.ime.engine.CloudHandwriteClient;
import com.watchhw.ime.engine.HanziAnalyzer;
import com.watchhw.ime.engine.HanziDataset;
import com.watchhw.ime.engine.HanziMatcher;
import com.watchhw.ime.engine.TimedStroke;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure-JVM verification suite for WatchHandwriteIME offline Chinese handwriting engine.
 */
public class WatchHandwriteTest {

    private static int passed = 0;

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAILED: " + msg);
        passed++;
    }

    private static List<float[]> line(float x1, float y1, float x2, float y2) {
        List<float[]> pts = new ArrayList<>();
        int steps = 10;
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            pts.add(new float[]{x1 + (x2 - x1) * t, y1 + (y2 - y1) * t});
        }
        return pts;
    }

    private static List<float[]> poly(float... coords) {
        List<float[]> pts = new ArrayList<>();
        for (int i = 0; i + 3 < coords.length; i += 2) {
            List<float[]> seg = line(coords[i], coords[i + 1], coords[i + 2], coords[i + 3]);
            for (int k = (i == 0 ? 0 : 1); k < seg.size(); k++) {
                pts.add(seg.get(k));
            }
        }
        return pts;
    }

    @SafeVarargs
    private static List<List<float[]>> strokes(List<float[]>... ss) {
        List<List<float[]>> out = new ArrayList<>();
        for (List<float[]> s : ss) out.add(s);
        return out;
    }

    private static boolean inTopK(List<HanziMatcher.Candidate> list, char target, int k) {
        int lim = Math.min(k, list.size());
        for (int i = 0; i < lim; i++) {
            if (list.get(i).character == target) return true;
        }
        return false;
    }

    private static String formatTop(List<HanziMatcher.Candidate> list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(8, list.size()); i++) {
            if (i > 0) sb.append(' ');
            sb.append(list.get(i).character);
        }
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        File assetsDir = new File(args.length > 0 ? args[0] : "app/src/main/assets/hw");
        File mmahFile = new File(assetsDir, "mmah.json");
        File origFile = new File(assetsDir, "orig.json");

        long t0 = System.currentTimeMillis();
        HanziDataset mmah = HanziDataset.load(new FileInputStream(mmahFile));
        HanziDataset orig = HanziDataset.load(new FileInputStream(origFile));
        long loadMs = System.currentTimeMillis() - t0;

        System.out.println("Loaded mmah=" + mmah.count + " chars, orig=" + orig.count + " chars in " + loadMs + " ms");
        assertTrue(mmah.count > 9000, "mmah.json should contain >9000 characters");
        assertTrue(orig.count > 10000, "orig.json should contain >10000 character variants");

        HanziMatcher matcher = new HanziMatcher(mmah, orig);

        // 1. 一 (1 horizontal stroke)
        List<HanziMatcher.Candidate> r1 = matcher.match(HanziAnalyzer.analyze(strokes(
                line(40, 128, 220, 128))), 8);
        System.out.println("一 -> " + formatTop(r1));
        assertTrue(inTopK(r1, '一', 1), "一 must be #1");

        // 2. 二 (2 horizontal strokes)
        List<HanziMatcher.Candidate> r2 = matcher.match(HanziAnalyzer.analyze(strokes(
                line(60, 90, 196, 90),
                line(40, 170, 216, 170))), 8);
        System.out.println("二 -> " + formatTop(r2));
        assertTrue(inTopK(r2, '二', 2), "二 in top 2");

        // 3. 十 (horizontal + vertical)
        List<HanziMatcher.Candidate> r3 = matcher.match(HanziAnalyzer.analyze(strokes(
                line(40, 120, 216, 120),
                line(128, 40, 128, 220))), 8);
        System.out.println("十 -> " + formatTop(r3));
        assertTrue(inTopK(r3, '十', 2), "十 in top 2");

        // 4. 人 (pie + na)
        List<HanziMatcher.Candidate> r4 = matcher.match(HanziAnalyzer.analyze(strokes(
                line(130, 40, 60, 210),
                line(115, 110, 200, 210))), 8);
        System.out.println("人 -> " + formatTop(r4));
        assertTrue(inTopK(r4, '人', 2), "人 in top 2");

        // 5. 大 (heng + pie + na)
        List<HanziMatcher.Candidate> r5 = matcher.match(HanziAnalyzer.analyze(strokes(
                line(50, 100, 206, 100),
                line(128, 40, 60, 216),
                line(128, 110, 205, 216))), 8);
        System.out.println("大 -> " + formatTop(r5));
        assertTrue(inTopK(r5, '大', 2), "大 in top 2");

        // 6. 口 (shu + hengzhe + heng)
        List<HanziMatcher.Candidate> r6 = matcher.match(HanziAnalyzer.analyze(strokes(
                line(65, 65, 70, 195),
                poly(65, 65, 195, 65, 190, 195),
                line(70, 190, 190, 190))), 8);
        System.out.println("口 -> " + formatTop(r6));
        assertTrue(inTopK(r6, '口', 2), "口 in top 2");

        // 7. 中 (口 + center shu)
        long tRec0 = System.currentTimeMillis();
        List<HanziMatcher.Candidate> r7 = matcher.match(HanziAnalyzer.analyze(strokes(
                line(60, 85, 68, 165),
                poly(60, 85, 196, 85, 188, 165),
                line(68, 162, 188, 162),
                line(128, 35, 128, 225))), 8);
        long recMs = System.currentTimeMillis() - tRec0;
        System.out.println("中 -> " + formatTop(r7) + " (" + recMs + " ms)");
        assertTrue(inTopK(r7, '中', 2), "中 in top 2");

        // 8. 日 (shu + hengzhe + heng + heng)
        List<HanziMatcher.Candidate> r8 = matcher.match(HanziAnalyzer.analyze(strokes(
                line(70, 50, 70, 210),
                poly(70, 50, 186, 50, 186, 210),
                line(70, 130, 186, 130),
                line(70, 208, 186, 208))), 8);
        System.out.println("日 -> " + formatTop(r8));
        assertTrue(inTopK(r8, '日', 2), "日 in top 2");

        // 9. 王 (heng + heng + shu + heng)
        List<HanziMatcher.Candidate> r9 = matcher.match(HanziAnalyzer.analyze(strokes(
                line(65, 60, 190, 60),
                line(75, 130, 180, 130),
                line(128, 60, 128, 205),
                line(45, 205, 210, 205))), 8);
        System.out.println("王 -> " + formatTop(r9));
        assertTrue(inTopK(r9, '王', 2), "王 in top 2");

        // 10. 木 (heng + shu + pie + na)
        List<HanziMatcher.Candidate> r10 = matcher.match(HanziAnalyzer.analyze(strokes(
                line(55, 95, 200, 95),
                line(128, 40, 128, 220),
                line(128, 95, 55, 195),
                line(128, 95, 200, 195))), 8);
        System.out.println("木 -> " + formatTop(r10));
        assertTrue(inTopK(r10, '木', 2), "木 in top 2");

        // 11. Single-point dot edge case never crashes
        List<List<float[]>> dotOnly = new ArrayList<>();
        List<float[]> dot = new ArrayList<>();
        dot.add(new float[]{128f, 128f});
        dotOnly.add(dot);
        List<HanziMatcher.Candidate> rDot = matcher.match(HanziAnalyzer.analyze(dotOnly), 8);
        assertTrue(!rDot.isEmpty(), "Single dot tap safely returns candidates without NaN/crash");

        // 12. Phrase associations
        assertTrue(ChineseLexicon.getAssociations('概').length > 0 && ChineseLexicon.getAssociations('概')[0] == '率',
                "Association 概 -> 率");
        assertTrue(ChineseLexicon.getAssociations('数').length > 0 && ChineseLexicon.getAssociations('数')[0] == '学',
                "Association 数 -> 学");

        // 13. Cloud handwriting JSON builder & response parser
        List<TimedStroke> sample = new ArrayList<>();
        TimedStroke ts = new TimedStroke();
        ts.addPoint(10, 20, 0);
        ts.addPoint(90, 20, 80);
        sample.add(ts);
        String reqJson = CloudHandwriteClient.buildRequestJson(sample, 400, 220, "概", 8);
        assertTrue(reqJson.contains("\"pre_context\":\"概\""), "Cloud JSON includes pre_context");
        assertTrue(reqJson.contains("\"ink\":[[[10,90],[20,20],[0,80]]]"), "Cloud JSON encodes timed ink array");

        List<String> parsed = CloudHandwriteClient.parseCandidatesFromResponse(
                "[\"SUCCESS\",[[\"id\",[\"率\",\"概率\",\"大\"],[],{\"is_html_escaped\":false}]]]", 8);
        assertTrue(parsed.size() == 3 && "率".equals(parsed.get(0)) && "概率".equals(parsed.get(1)),
                "Cloud JSON response parsed cleanly");

        // 14. Live cloud endpoint connectivity check (google.cn)
        CloudHandwriteClient.CloudResult live = CloudHandwriteClient.testConnection();
        System.out.println("Live cloud test: ok=" + live.ok + ", ms=" + live.latencyMs + ", top=" + live.candidates);
        assertTrue(live.ok && !live.candidates.isEmpty() && "十".equals(live.candidates.get(0)),
                "Live cloud handwriting recognizes 十 as #1");

        System.out.println("ALL WATCH HANDWRITE ENGINE TESTS PASSED! Total assertions: " + passed);
    }
}
