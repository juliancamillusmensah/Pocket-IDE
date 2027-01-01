package com.pockide.environment.mcp.ui;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure Java pretty-printer and syntax highlighter for MCP JSON tool outputs.
 */
public final class McpJsonViewer {
    private static final Pattern JSON_KEY = Pattern.compile("\"(\\\\.|[^\"\\\\])*\"\\s*:");
    private static final Pattern JSON_STRING = Pattern.compile(":\\s*\"(\\\\.|[^\"\\\\])*\"");
    private static final Pattern JSON_NUMBER = Pattern.compile("(?<=[:\\[,\\s])-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?");
    private static final Pattern JSON_BOOL_NULL = Pattern.compile("\\b(true|false|null)\\b");

    private McpJsonViewer() {}

    /** Attempts to pretty-print a JSON string; returns original text if not JSON. */
    public static String prettyPrint(String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        if (t.isEmpty()) return "";
        try {
            if (t.startsWith("{")) return new JSONObject(t).toString(2);
            if (t.startsWith("[")) return new JSONArray(t).toString(2);
        } catch (Exception ignored) {}
        return raw;
    }

    /** Returns true if the text appears to be valid JSON object or array. */
    public static boolean isJson(String raw) {
        if (raw == null) return false;
        String t = raw.trim();
        if (!(t.startsWith("{") || t.startsWith("["))) return false;
        try {
            if (t.startsWith("{")) new JSONObject(t);
            else new JSONArray(t);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    /** Highlights JSON tokens or returns plain CharSequence if not JSON. */
    public static CharSequence highlight(String text, int keyColor, int stringColor,
                                         int numberColor, int boolColor, int matchBgHighlightColor,
                                         String searchQuery) {
        String safe = text == null ? "" : text;
        SpannableStringBuilder sb = new SpannableStringBuilder(safe);
        if (isJson(safe)) {
            Matcher mk = JSON_KEY.matcher(safe);
            while (mk.find()) {
                int end = Math.max(mk.start(), mk.end() - 1);
                sb.setSpan(new ForegroundColorSpan(keyColor), mk.start(), end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            Matcher ms = JSON_STRING.matcher(safe);
            while (ms.find()) {
                int q = safe.indexOf('"', ms.start());
                if (q >= 0 && q < ms.end()) {
                    sb.setSpan(new ForegroundColorSpan(stringColor), q, ms.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            Matcher mn = JSON_NUMBER.matcher(safe);
            while (mn.find()) {
                sb.setSpan(new ForegroundColorSpan(numberColor), mn.start(), mn.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            Matcher mb = JSON_BOOL_NULL.matcher(safe);
            while (mb.find()) {
                sb.setSpan(new ForegroundColorSpan(boolColor), mb.start(), mb.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        if (searchQuery != null && !searchQuery.trim().isEmpty()) {
            String lower = safe.toLowerCase(java.util.Locale.ROOT);
            String needle = searchQuery.trim().toLowerCase(java.util.Locale.ROOT);
            int idx = 0;
            while ((idx = lower.indexOf(needle, idx)) >= 0) {
                sb.setSpan(new android.text.style.BackgroundColorSpan(matchBgHighlightColor),
                        idx, idx + needle.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                idx += needle.length();
            }
        }
        return sb;
    }
}
