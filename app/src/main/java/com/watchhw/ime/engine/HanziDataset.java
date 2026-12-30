package com.watchhw.ime.engine;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Compact zero-overhead loader for HanziLookupJS mmah.json / orig.json models.
 * Parses directly into primitive parallel arrays (zero JSONObject GC churn, <60ms load on watch!).
 */
public final class HanziDataset {

    public final char[] characters;
    public final byte[] strokeCounts;
    public final byte[] subStrokeCounts;
    public final int[] subStrokeOffsets;
    public final byte[] subStrokeBytes; // unsigned triplets: [direction, length, centerByte]
    public final int count;

    private HanziDataset(char[] characters, byte[] strokeCounts, byte[] subStrokeCounts,
                         int[] subStrokeOffsets, byte[] subStrokeBytes, int count) {
        this.characters = characters;
        this.strokeCounts = strokeCounts;
        this.subStrokeCounts = subStrokeCounts;
        this.subStrokeOffsets = subStrokeOffsets;
        this.subStrokeBytes = subStrokeBytes;
        this.count = count;
    }

    public static HanziDataset load(InputStream is) throws IOException {
        byte[] raw = readAllBytes(is);
        String json = new String(raw, StandardCharsets.UTF_8);
        return parseJson(json);
    }

    public static HanziDataset parseJson(String json) {
        int charsStart = json.indexOf("\"chars\"");
        int subStart = json.indexOf("\"substrokes\"");
        if (charsStart < 0 || subStart < 0) {
            throw new IllegalArgumentException("Invalid HanziLookup dataset JSON");
        }

        // Fast streaming parse of ["字",strokeCount,subStrokeCount,offset] tuples
        int capacity = 12000;
        char[] chars = new char[capacity];
        byte[] sCounts = new byte[capacity];
        byte[] ssCounts = new byte[capacity];
        int[] offsets = new int[capacity];
        int count = 0;

        int i = json.indexOf('[', charsStart);
        if (i >= 0) i++; // step inside outer chars array
        while (i >= 0 && i < subStart) {
            int open = json.indexOf('[', i);
            if (open < 0 || open >= subStart) break;
            int q1 = json.indexOf('"', open + 1);
            if (q1 < 0 || q1 >= subStart) break;
            int q2 = json.indexOf('"', q1 + 1);
            if (q2 < 0 || q2 >= subStart) break;
            int close = json.indexOf(']', q2 + 1);
            if (close < 0 || close >= subStart) break;

            String chStr = decodeJsonChar(json, q1 + 1, q2);
            if (chStr.length() == 1) {
                int p = q2 + 1;
                int c1 = json.indexOf(',', p);
                int c2 = (c1 >= 0) ? json.indexOf(',', c1 + 1) : -1;
                int c3 = (c2 >= 0) ? json.indexOf(',', c2 + 1) : -1;
                if (c1 >= 0 && c2 >= 0 && c3 >= 0 && c3 < close) {
                    int strokes = parseNextInt(json, c1 + 1, c2);
                    int subStrokes = parseNextInt(json, c2 + 1, c3);
                    int off = parseNextInt(json, c3 + 1, close);
                    if (count >= capacity) {
                        capacity *= 2;
                        chars = growChar(chars, capacity);
                        sCounts = growByte(sCounts, capacity);
                        ssCounts = growByte(ssCounts, capacity);
                        offsets = growInt(offsets, capacity);
                    }
                    chars[count] = chStr.charAt(0);
                    sCounts[count] = (byte) Math.min(127, Math.max(0, strokes));
                    ssCounts[count] = (byte) Math.min(127, Math.max(0, subStrokes));
                    offsets[count] = off;
                    count++;
                }
            }
            i = close + 1;
        }

        // Parse base64 substrokes string
        int colon = json.indexOf(':', subStart);
        int bq1 = json.indexOf('"', colon + 1);
        int bq2 = json.indexOf('"', bq1 + 1);
        if (bq1 < 0 || bq2 < 0) {
            throw new IllegalArgumentException("Missing substrokes base64");
        }
        byte[] sbin = decodeBase64(json, bq1 + 1, bq2);

        return new HanziDataset(chars, sCounts, ssCounts, offsets, sbin, count);
    }

    private static String decodeJsonChar(String s, int start, int end) {
        if (end - start == 1) {
            return s.substring(start, end);
        }
        if (end - start == 6 && s.charAt(start) == '\\' && s.charAt(start + 1) == 'u') {
            try {
                int cp = Integer.parseInt(s.substring(start + 2, end), 16);
                return String.valueOf((char) cp);
            } catch (NumberFormatException ignored) {}
        }
        return s.substring(start, end);
    }

    private static int parseNextInt(String s, int start, int end) {
        int val = 0;
        int i = start;
        while (i < end && (s.charAt(i) < '0' || s.charAt(i) > '9')) i++;
        while (i < end) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') break;
            val = val * 10 + (c - '0');
            i++;
        }
        return val;
    }

    private static byte[] decodeBase64(String s, int start, int end) {
        int[] lookup = new int[128];
        for (int i = 0; i < 128; i++) lookup[i] = -1;
        for (int i = 'A'; i <= 'Z'; i++) lookup[i] = i - 'A';
        for (int i = 'a'; i <= 'z'; i++) lookup[i] = i - 'a' + 26;
        for (int i = '0'; i <= '9'; i++) lookup[i] = i - '0' + 52;
        lookup['+'] = 62;
        lookup['/'] = 63;

        int len = end - start;
        int pad = 0;
        if (len >= 1 && s.charAt(end - 1) == '=') pad++;
        if (len >= 2 && s.charAt(end - 2) == '=') pad++;
        int outLen = (len / 4) * 3 - pad;
        if (outLen < 0) outLen = 0;
        byte[] out = new byte[outLen];

        int p = 0;
        int i = start;
        while (i + 3 < end) {
            int c1 = s.charAt(i);
            int c2 = s.charAt(i + 1);
            int c3 = s.charAt(i + 2);
            int c4 = s.charAt(i + 3);
            int e1 = (c1 < 128 && lookup[c1] >= 0) ? lookup[c1] : 0;
            int e2 = (c2 < 128 && lookup[c2] >= 0) ? lookup[c2] : 0;
            int e3 = (c3 < 128 && lookup[c3] >= 0) ? lookup[c3] : 0;
            int e4 = (c4 < 128 && lookup[c4] >= 0) ? lookup[c4] : 0;

            if (p < outLen) out[p++] = (byte) ((e1 << 2) | (e2 >> 4));
            if (p < outLen) out[p++] = (byte) (((e2 & 15) << 4) | (e3 >> 2));
            if (p < outLen) out[p++] = (byte) (((e3 & 3) << 6) | e4);
            i += 4;
        }
        return out;
    }

    private static byte[] readAllBytes(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(65536);
        byte[] buf = new byte[16384];
        int r;
        while ((r = is.read(buf)) != -1) {
            baos.write(buf, 0, r);
        }
        return baos.toByteArray();
    }

    private static char[] growChar(char[] a, int cap) {
        char[] n = new char[cap];
        System.arraycopy(a, 0, n, 0, a.length);
        return n;
    }

    private static byte[] growByte(byte[] a, int cap) {
        byte[] n = new byte[cap];
        System.arraycopy(a, 0, n, 0, a.length);
        return n;
    }

    private static int[] growInt(int[] a, int cap) {
        int[] n = new int[cap];
        System.arraycopy(a, 0, n, 0, a.length);
        return n;
    }
}
