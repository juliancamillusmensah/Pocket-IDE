package com.pockide.environment.mcp.security;

import java.util.Collection;
import java.util.regex.Pattern;

/**
 * Strips bearer tokens, API keys, query-string secrets, and custom secret values
 * before persisting diagnostic logs or displaying network error messages.
 */
public final class McpRedactor {
    private static final Pattern BEARER_PATTERN = Pattern.compile("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]{6,}");
    private static final Pattern QUERY_SECRET_PATTERN = Pattern.compile(
            "(?i)([?&](?:userToken|token|api[_-]?key|key|access_token|secret|auth)=)[^&#\\s\"']+");
    private static final Pattern HEADER_SECRET_PATTERN = Pattern.compile(
            "(?i)((?:authorization|x-api-key|api-key|proxy-authorization|cookie)\\s*[:=]\\s*)[^\\r\\n]+");

    private McpRedactor() {}

    public static String redact(String input) {
        return redact(input, null);
    }

    public static String redact(String input, Collection<String> knownSecrets) {
        if (input == null || input.isEmpty()) return "";
        String out = BEARER_PATTERN.matcher(input).replaceAll("$1[REDACTED]");
        out = QUERY_SECRET_PATTERN.matcher(out).replaceAll("$1[REDACTED]");
        out = HEADER_SECRET_PATTERN.matcher(out).replaceAll("$1[REDACTED]");
        if (knownSecrets != null) {
            for (String secret : knownSecrets) {
                if (secret != null && secret.length() >= 4) {
                    out = out.replace(secret, "[REDACTED]");
                }
            }
        }
        return out;
    }

    public static String maskTokenPreview(String value) {
        if (value == null || value.trim().isEmpty()) return "(not set)";
        String t = value.trim();
        if (t.length() <= 6) return "••••••";
        return "••••" + t.substring(t.length() - 4);
    }

    public static String maskUrlForDisplay(String url) {
        if (url == null) return "";
        return QUERY_SECRET_PATTERN.matcher(url).replaceAll("$1[REDACTED]");
    }
}
