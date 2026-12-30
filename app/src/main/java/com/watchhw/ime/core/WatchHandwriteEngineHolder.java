package com.watchhw.ime.core;

import android.content.Context;
import android.content.res.AssetManager;

import com.watchhw.ime.engine.HanziAnalyzer;
import com.watchhw.ime.engine.HanziDataset;
import com.watchhw.ime.engine.HanziMatcher;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shared singleton async loader & recognizer for WatchHandwriteIME.
 * Keeps a single compact copy of MakeMeAHanzi (9,507 chars) + Original HanziLookup
 * (15,652 variants) in memory across the IME service and test/settings screen.
 */
public final class WatchHandwriteEngineHolder {

    public interface LoadCallback {
        void onReady(boolean ok, String statusText);
    }

    public interface RecognizeCallback {
        void onResult(List<HanziMatcher.Candidate> candidates);
    }

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    private static volatile HanziDataset mmahData;
    private static volatile HanziDataset origData;
    private static volatile HanziMatcher matcher;
    private static volatile double activeLooseness = -1.0;
    private static volatile boolean loaded = false;
    private static volatile boolean loading = false;

    private WatchHandwriteEngineHolder() {}

    public static boolean isReady() {
        return loaded && matcher != null;
    }

    public static void ensureLoaded(final Context context, final double looseness, final LoadCallback cb) {
        if (loaded && matcher != null) {
            updateLoosenessIfNeeded(looseness);
            if (cb != null) cb.onReady(true, "已加载 9500+ 离线汉字库");
            return;
        }
        final Context appCtx = context.getApplicationContext();
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                if (!loaded) {
                    loading = true;
                    try {
                        AssetManager am = appCtx.getAssets();
                        try (InputStream is1 = am.open("hw/mmah.json")) {
                            mmahData = HanziDataset.load(is1);
                        }
                        try (InputStream is2 = am.open("hw/orig.json")) {
                            origData = HanziDataset.load(is2);
                        }
                        activeLooseness = looseness;
                        matcher = new HanziMatcher(mmahData, origData, looseness);
                        loaded = true;
                    } catch (Exception e) {
                        loading = false;
                        if (cb != null) cb.onReady(false, "字库加载失败：" + e.getMessage());
                        return;
                    }
                    loading = false;
                } else {
                    updateLoosenessIfNeeded(looseness);
                }
                if (cb != null) {
                    cb.onReady(true, "已加载 " + (mmahData != null ? mmahData.count : 0) + " 离线汉字");
                }
            }
        });
    }

    public static void updateLoosenessIfNeeded(double looseness) {
        if (loaded && Math.abs(looseness - activeLooseness) > 0.001) {
            activeLooseness = looseness;
            matcher = new HanziMatcher(mmahData, origData, looseness);
        }
    }

    public static void recognizeAsync(final Context context, final double looseness,
                                      final List<List<float[]>> strokes, final int limit,
                                      final RecognizeCallback cb) {
        final Context appCtx = context.getApplicationContext();
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                if (!loaded) {
                    try {
                        AssetManager am = appCtx.getAssets();
                        try (InputStream is1 = am.open("hw/mmah.json")) {
                            mmahData = HanziDataset.load(is1);
                        }
                        try (InputStream is2 = am.open("hw/orig.json")) {
                            origData = HanziDataset.load(is2);
                        }
                        activeLooseness = looseness;
                        matcher = new HanziMatcher(mmahData, origData, looseness);
                        loaded = true;
                    } catch (Exception e) {
                        if (cb != null) cb.onResult(new ArrayList<HanziMatcher.Candidate>());
                        return;
                    }
                } else {
                    updateLoosenessIfNeeded(looseness);
                }

                HanziMatcher m = matcher;
                if (m == null || strokes == null || strokes.isEmpty()) {
                    if (cb != null) cb.onResult(new ArrayList<HanziMatcher.Candidate>());
                    return;
                }
                HanziAnalyzer.AnalyzedChar analyzed = HanziAnalyzer.analyze(strokes);
                List<HanziMatcher.Candidate> hits = m.match(analyzed, limit);
                if (cb != null) cb.onResult(hits);
            }
        });
    }
}
