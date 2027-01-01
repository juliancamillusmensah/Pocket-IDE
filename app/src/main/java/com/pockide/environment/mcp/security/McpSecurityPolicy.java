package com.pockide.environment.mcp.security;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Security policy checks for MCP endpoints, origins, redirects, tool risk,
 * and untrusted response truncation.
 */
public final class McpSecurityPolicy {
    public static final int MAX_DISPLAY_RESPONSE_BYTES = 256 * 1024;
    public static final int MAX_AI_RESPONSE_CHARS = 16000;

    private static final Pattern DESTRUCTIVE_TOOL_PATTERN = Pattern.compile(
            "(?i)(^|[\\s_\\-.])(delete|remove|drop|destroy|wipe|purge|reset|format|truncate|write|modify|update|patch|create|execute|exec|eval|run_command|shell|bash|install|uninstall|publish|deploy|send|post_message|commit|push)([\\s_\\-.]|$)");

    public static final class EndpointCheck {
        public final boolean valid;
        public final boolean isSecure;
        public final boolean isLoopback;
        public final boolean requiresHttpApproval;
        public final String normalizedOrigin;
        public final String message;

        EndpointCheck(boolean valid, boolean isSecure, boolean isLoopback,
                      boolean requiresHttpApproval, String normalizedOrigin, String message) {
            this.valid = valid;
            this.isSecure = isSecure;
            this.isLoopback = isLoopback;
            this.requiresHttpApproval = requiresHttpApproval;
            this.normalizedOrigin = normalizedOrigin;
            this.message = message;
        }
    }

    private McpSecurityPolicy() {}

    public static EndpointCheck validateEndpoint(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) {
            return new EndpointCheck(false, false, false, false, "", "Endpoint URL is required.");
        }
        String trimmed = rawUrl.trim();
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (Exception e) {
            return new EndpointCheck(false, false, false, false, "", "Invalid URL syntax: " + e.getMessage());
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!("https".equals(scheme) || "http".equals(scheme) || "wss".equals(scheme) || "ws".equals(scheme))) {
            return new EndpointCheck(false, false, false, false, "",
                    "Unsupported scheme '" + scheme + "'. Only https://, wss://, or approved http:// / ws:// are allowed.");
        }
        String host = uri.getHost();
        if (host == null || host.trim().isEmpty()) {
            return new EndpointCheck(false, false, false, false, "", "Endpoint URL must include a valid host name.");
        }
        boolean loopback = isLoopbackHost(host);
        boolean secure = "https".equals(scheme) || "wss".equals(scheme);
        int port = uri.getPort();
        String origin = scheme + "://" + host.toLowerCase(Locale.ROOT) + (port > 0 ? ":" + port : "");
        if (!secure && !loopback) {
            return new EndpointCheck(true, false, false, true, origin,
                    "Warning: Plaintext " + scheme.toUpperCase(Locale.ROOT)
                            + " sends MCP traffic and credentials unencrypted. Prefer HTTPS/WSS or explicitly approve insecure HTTP for this server.");
        }
        if (!secure) {
            return new EndpointCheck(true, false, true, false, origin,
                    "Local loopback endpoint detected (" + host + "). Use only with a trusted local MCP bridge.");
        }
        return new EndpointCheck(true, true, loopback, false, origin, "Encrypted " + scheme.toUpperCase(Locale.ROOT) + " endpoint verified.");
    }

    public static boolean isSameOrigin(String baseUrl, String targetUrl) {
        try {
            URI a = URI.create(baseUrl.trim());
            URI b = URI.create(targetUrl.trim());
            String sa = lower(a.getScheme()), sb = lower(b.getScheme());
            String ha = lower(a.getHost()), hb = lower(b.getHost());
            int pa = effectivePort(sa, a.getPort());
            int pb = effectivePort(sb, b.getPort());
            return !sa.isEmpty() && sa.equals(sb) && !ha.isEmpty() && ha.equals(hb) && pa == pb;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isLoopbackHost(String host) {
        if (host == null) return false;
        String h = host.trim().toLowerCase(Locale.ROOT);
        if (h.startsWith("[") && h.endsWith("]")) h = h.substring(1, h.length() - 1);
        return "localhost".equals(h)
                || "127.0.0.1".equals(h)
                || "::1".equals(h)
                || "10.0.2.2".equals(h)
                || h.endsWith(".localhost");
    }

    public static boolean isLikelyDestructiveTool(String toolName, String description) {
        if (toolName != null && DESTRUCTIVE_TOOL_PATTERN.matcher(toolName).find()) return true;
        if (description != null && DESTRUCTIVE_TOOL_PATTERN.matcher(description).find()) {
            String dl = description.toLowerCase(Locale.ROOT);
            if (dl.contains("read-only") || dl.contains("read only")) return false;
            return dl.contains("delete") || dl.contains("modify") || dl.contains("write file")
                    || dl.contains("execute") || dl.contains("overwrite") || dl.contains("remove ");
        }
        return false;
    }

    public static String sanitizeDisplayOutput(String raw) {
        if (raw == null) return "";
        if (raw.length() > MAX_DISPLAY_RESPONSE_BYTES) {
            return raw.substring(0, MAX_DISPLAY_RESPONSE_BYTES)
                    + "\n\n[Output truncated at 256 KB for safety]";
        }
        return raw;
    }

    public static String sanitizeAiOutput(String raw) {
        if (raw == null) return "";
        if (raw.length() > MAX_AI_RESPONSE_CHARS) {
            return raw.substring(0, MAX_AI_RESPONSE_CHARS)
                    + "\n...[MCP response truncated for context safety]";
        }
        return raw;
    }

    private static int effectivePort(String scheme, int port) {
        if (port > 0) return port;
        if ("https".equals(scheme) || "wss".equals(scheme)) return 443;
        if ("http".equals(scheme) || "ws".equals(scheme)) return 80;
        return -1;
    }

    private static String lower(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }
}
