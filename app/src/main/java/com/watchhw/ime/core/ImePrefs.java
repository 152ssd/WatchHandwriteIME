package com.watchhw.ime.core;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persisted settings for WatchHandwriteIME (auto-commit delay & stroke looseness).
 */
public final class ImePrefs {

    private static final String PREF_NAME = "watch_hw_ime_prefs";
    private static final String KEY_AUTO_COMMIT_MS = "auto_commit_ms";
    private static final String KEY_LOOSENESS_LEVEL = "looseness_level";
    private static final String KEY_ONLINE_ENABLED = "online_recognition_enabled";
    private static final String KEY_CLOUD_ENDPOINT_IDX = "cloud_endpoint_idx";

    public static final int DELAY_FAST = 600;
    public static final int DELAY_NORMAL = 850;
    public static final int DELAY_SLOW = 1250;
    public static final int DELAY_MANUAL = 0; // Do not auto-commit; tap candidate or Confirm

    public static final int LOOSE_STRICT = 0;   // 0.12
    public static final int LOOSE_NORMAL = 1;   // 0.17 (default)
    public static final int LOOSE_RELAXED = 2;  // 0.25 (cursive tolerant)

    private final SharedPreferences prefs;

    public ImePrefs(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public int getAutoCommitMs() {
        return prefs.getInt(KEY_AUTO_COMMIT_MS, DELAY_NORMAL);
    }

    public void cycleAutoCommitMs() {
        int cur = getAutoCommitMs();
        int next;
        if (cur == DELAY_NORMAL) next = DELAY_FAST;
        else if (cur == DELAY_FAST) next = DELAY_SLOW;
        else if (cur == DELAY_SLOW) next = DELAY_MANUAL;
        else next = DELAY_NORMAL;
        prefs.edit().putInt(KEY_AUTO_COMMIT_MS, next).apply();
    }

    public String getAutoCommitLabel() {
        int ms = getAutoCommitMs();
        if (ms == DELAY_FAST) return "0.6秒（快）";
        if (ms == DELAY_SLOW) return "1.25秒（慢）";
        if (ms == DELAY_MANUAL) return "手动点选";
        return "0.85秒（推荐）";
    }

    public int getLoosenessLevel() {
        return prefs.getInt(KEY_LOOSENESS_LEVEL, LOOSE_NORMAL);
    }

    public void cycleLoosenessLevel() {
        int next = (getLoosenessLevel() + 1) % 3;
        prefs.edit().putInt(KEY_LOOSENESS_LEVEL, next).apply();
    }

    public double getLoosenessValue() {
        switch (getLoosenessLevel()) {
            case LOOSE_STRICT: return 0.12;
            case LOOSE_RELAXED: return 0.25;
            case LOOSE_NORMAL:
            default: return 0.17;
        }
    }

    public String getLoosenessLabel() {
        switch (getLoosenessLevel()) {
            case LOOSE_STRICT: return "精准（规范笔画）";
            case LOOSE_RELAXED: return "宽松（容忍连笔）";
            case LOOSE_NORMAL:
            default: return "标准（推荐）";
        }
    }

    public boolean isOnlineEnabled() {
        return prefs.getBoolean(KEY_ONLINE_ENABLED, true);
    }

    public void setOnlineEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_ONLINE_ENABLED, enabled).apply();
    }

    public int getCloudEndpointIndex() {
        return prefs.getInt(KEY_CLOUD_ENDPOINT_IDX, 0);
    }

    public void setCloudEndpointIndex(int idx) {
        prefs.edit().putInt(KEY_CLOUD_ENDPOINT_IDX, Math.max(0, idx)).apply();
    }
}
