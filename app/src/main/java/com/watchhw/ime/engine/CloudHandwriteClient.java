package com.watchhw.ime.engine;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Online neural Chinese handwriting recognition client using Google Input Tools
 * (direct China endpoint www.google.cn primary + inputtools.google.com fallback).
 * Supports cursive / connected strokes, wrong stroke order, multi-char phrases, and pre_context!
 * Zero external JSON/HTTP dependencies; pure Java & unit-testable in JVM.
 */
public final class CloudHandwriteClient {

    private static final String[] ENDPOINTS = new String[]{
            "https://www.google.cn/inputtools/request?itc=zh-t-i0-handwrit&app=mobilesearch&cs=1&oe=UTF-8",
            "https://inputtools.google.com/request?itc=zh-t-i0-handwrit&app=mobilesearch&cs=1&oe=UTF-8"
    };

    private static final int CONNECT_TIMEOUT_MS = 1800;
    private static final int READ_TIMEOUT_MS = 2400;

    private static volatile int preferredEndpointIdx = 0;

    public static void setPreferredEndpointIndex(int idx) {
        if (idx >= 0 && idx < ENDPOINTS.length) {
            preferredEndpointIdx = idx;
        }
    }

    public static int getPreferredEndpointIndex() {
        return preferredEndpointIdx;
    }

    public static final class CloudResult {
        public final boolean ok;
        public final List<String> candidates;
        public final long latencyMs;
        public final String error;

        public CloudResult(boolean ok, List<String> candidates, long latencyMs, String error) {
            this.ok = ok;
            this.candidates = candidates;
            this.latencyMs = latencyMs;
            this.error = error;
        }
    }

    private CloudHandwriteClient() {}

    public static CloudResult recognize(List<TimedStroke> strokes, int areaW, int areaH,
                                        String preContext, int maxResults) {
        if (strokes == null || strokes.isEmpty()) {
            return new CloudResult(false, new ArrayList<String>(), 0L, "空笔画");
        }
        String payload = buildRequestJson(strokes, areaW, areaH, preContext, maxResults);
        byte[] bodyBytes = payload.getBytes(StandardCharsets.UTF_8);

        long t0 = System.currentTimeMillis();
        String lastErr = "网络不可达";
        int startIdx = preferredEndpointIdx;
        for (int attempt = 0; attempt < ENDPOINTS.length; attempt++) {
            int idx = (startIdx + attempt) % ENDPOINTS.length;
            try {
                String resp = postJson(ENDPOINTS[idx], bodyBytes);
                List<String> parsed = parseCandidatesFromResponse(resp, maxResults);
                if (!parsed.isEmpty()) {
                    preferredEndpointIdx = idx;
                    return new CloudResult(true, parsed, System.currentTimeMillis() - t0, null);
                }
                lastErr = "未返回候选字";
            } catch (Exception e) {
                lastErr = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
        }
        return new CloudResult(false, new ArrayList<String>(), System.currentTimeMillis() - t0, lastErr);
    }

    /**
     * Quick connectivity self-test drawing "十" to verify watch cloud recognition reachability.
     */
    public static CloudResult testConnection() {
        List<TimedStroke> ten = new ArrayList<>(2);
        TimedStroke s1 = new TimedStroke();
        s1.addPoint(60, 120, 0);
        s1.addPoint(128, 120, 60);
        s1.addPoint(196, 120, 120);
        TimedStroke s2 = new TimedStroke();
        s2.addPoint(128, 45, 220);
        s2.addPoint(128, 120, 290);
        s2.addPoint(128, 210, 360);
        ten.add(s1);
        ten.add(s2);
        return recognize(ten, 256, 256, "", 6);
    }

    public static String buildRequestJson(List<TimedStroke> strokes, int areaW, int areaH,
                                          String preContext, int maxResults) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("{\"options\":\"enable_pre_space\",\"requests\":[{");
        sb.append("\"writing_guide\":{\"writing_area_width\":").append(Math.max(100, areaW))
                .append(",\"writing_area_height\":").append(Math.max(100, areaH)).append("},");
        if (preContext != null && !preContext.isEmpty()) {
            String ctx = preContext.length() > 6 ? preContext.substring(preContext.length() - 6) : preContext;
            sb.append("\"pre_context\":\"").append(escapeJson(ctx)).append("\",");
        }
        sb.append("\"max_num_results\":").append(Math.max(1, Math.min(16, maxResults))).append(',');
        sb.append("\"max_completions\":0,");
        sb.append("\"language\":\"zh_CN\",");
        sb.append("\"ink\":[");

        for (int s = 0; s < strokes.size(); s++) {
            TimedStroke st = strokes.get(s);
            if (st == null || st.size() == 0) continue;
            if (s > 0) sb.append(',');

            // Downsample extremely dense strokes (keep <= 48 pts/stroke) for minimal watch upload size
            int n = st.size();
            int step = Math.max(1, n / 48);

            sb.append("[[");
            boolean first = true;
            for (int i = 0; i < n; i += step) {
                if (!first) sb.append(',');
                sb.append(Math.round(st.x(i)));
                first = false;
            }
            if ((n - 1) % step != 0) sb.append(',').append(Math.round(st.x(n - 1)));
            sb.append("],[");
            first = true;
            for (int i = 0; i < n; i += step) {
                if (!first) sb.append(',');
                sb.append(Math.round(st.y(i)));
                first = false;
            }
            if ((n - 1) % step != 0) sb.append(',').append(Math.round(st.y(n - 1)));
            sb.append("],[");
            first = true;
            for (int i = 0; i < n; i += step) {
                if (!first) sb.append(',');
                sb.append(st.t(i));
                first = false;
            }
            if ((n - 1) % step != 0) sb.append(',').append(st.t(n - 1));
            sb.append("]]");
        }

        sb.append("]}]}");
        return sb.toString();
    }

    /**
     * Parses response format:
     * ["SUCCESS",[["id",["候1","候2",...],[],{...}]]]
     */
    public static List<String> parseCandidatesFromResponse(String json, int maxResults) {
        List<String> out = new ArrayList<>();
        if (json == null || !json.contains("\"SUCCESS\"")) return out;

        // Find the 3rd '[' after "SUCCESS" which starts the candidate string array
        int pos = json.indexOf("\"SUCCESS\"");
        int bracketCount = 0;
        int arrStart = -1;
        for (int i = pos; i < json.length(); i++) {
            if (json.charAt(i) == '[') {
                bracketCount++;
                if (bracketCount == 3) {
                    arrStart = i + 1;
                    break;
                }
            }
        }
        if (arrStart < 0) return out;

        int i = arrStart;
        int len = json.length();
        while (i < len && out.size() < maxResults) {
            char ch = json.charAt(i);
            if (ch == ']') break;
            if (ch == '"') {
                StringBuilder item = new StringBuilder();
                i++;
                while (i < len) {
                    char c = json.charAt(i++);
                    if (c == '"') break;
                    if (c == '\\' && i < len) {
                        char esc = json.charAt(i++);
                        if (esc == 'u' && i + 4 <= len) {
                            try {
                                int cp = Integer.parseInt(json.substring(i, i + 4), 16);
                                item.append((char) cp);
                                i += 4;
                            } catch (NumberFormatException ignored) {}
                        } else if (esc == 'n') item.append('\n');
                        else if (esc == 't') item.append('\t');
                        else item.append(esc);
                    } else {
                        item.append(c);
                    }
                }
                String cand = item.toString().trim();
                if (!cand.isEmpty() && !out.contains(cand)) {
                    out.add(cand);
                }
            } else {
                i++;
            }
        }
        return out;
    }

    private static String postJson(String urlStr, byte[] bodyBytes) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 11) WatchHandwriteIME/1.1");
            conn.setFixedLengthStreamingMode(bodyBytes.length);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(bodyBytes);
            }

            int code = conn.getResponseCode();
            if (code != 200) {
                throw new IOException("HTTP " + code);
            }
            try (InputStream is = conn.getInputStream()) {
                ByteArrayOutputStream baos = new ByteArrayOutputStream(1024);
                byte[] buf = new byte[2048];
                int r;
                while ((r = is.read(buf)) != -1) {
                    baos.write(buf, 0, r);
                }
                return new String(baos.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String escapeJson(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 4);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c >= 0x20) {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
