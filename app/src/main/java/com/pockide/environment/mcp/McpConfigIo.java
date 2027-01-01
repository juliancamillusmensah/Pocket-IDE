package com.pockide.environment.mcp;

import com.pockide.environment.mcp.builtin.BuiltinUiUxTools;
import com.pockide.environment.mcp.catalog.McpCatalogEntry;
import com.pockide.environment.mcp.catalog.McpMarketplaceCatalog;
import com.pockide.environment.mcp.db.McpServerEntity;
import com.pockide.environment.mcp.security.McpCredentialVault;
import com.pockide.environment.mcp.security.McpSecurityPolicy;
import com.pockide.environment.mcp.transport.McpProtocol;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Standard {@code mcp.json} importer and secret-safe exporter for Pocket IDE.
 * Supports {@code mcpServers}, {@code servers}, single server objects, and JSON arrays.
 * Export never leaks plaintext tokens from Android Keystore.
 * Imported servers always start disabled until the user explicitly connects/approves them.
 */
public final class McpConfigIo {
    public static final class ImportedServer {
        public final McpServerEntity entity;
        public final McpCredentialVault.StoredSecret secret;
        public final String authType;
        public final String authHeaderName;

        ImportedServer(McpServerEntity entity, McpCredentialVault.StoredSecret secret, String authType, String authHeaderName) {
            this.entity = entity;
            this.secret = secret;
            this.authType = authType;
            this.authHeaderName = authHeaderName;
        }
    }

    public static final class ImportResult {
        public final List<ImportedServer> servers = new ArrayList<ImportedServer>();
        public final List<String> warnings = new ArrayList<String>();
        public String error = "";
    }

    private McpConfigIo() {}

    /**
     * Exports configured external MCP servers in standard {@code {"mcpServers": {...}}} JSON format.
     * Credentials are never emitted in plaintext; placeholder headers are written so the file is safe to share.
     */
    public static String exportJson(List<McpServerEntity> servers) {
        try {
            JSONObject mcpServers = new JSONObject();
            if (servers != null) {
                for (McpServerEntity s : servers) {
                    if (s == null || McpCatalogEntry.KIND_NATIVE_BUILTIN.equals(s.entryKind)
                            || BuiltinUiUxTools.SERVER_ID.equals(s.id)) {
                        continue;
                    }
                    JSONObject obj = new JSONObject();
                    if (McpProtocol.TRANSPORT_STDIO.equals(s.transportType)) {
                        obj.put("type", "stdio");
                        obj.put("command", s.command);
                        try {
                            obj.put("args", new JSONArray(s.argsJson == null || s.argsJson.isEmpty() ? "[]" : s.argsJson));
                        } catch (Exception ignored) {
                            obj.put("args", new JSONArray());
                        }
                    } else {
                        obj.put("type", s.transportType == null || s.transportType.isEmpty() ? "http" : s.transportType);
                        obj.put("url", s.endpoint);
                    }
                    JSONObject hdrs = new JSONObject();
                    if ("bearer".equals(s.authType) || "oauth".equals(s.authType)) {
                        hdrs.put("Authorization", "Bearer ${" + envKey(s.displayName) + "_TOKEN}");
                    } else if ("api_key".equals(s.authType)) {
                        String hn = s.authHeaderName == null || s.authHeaderName.trim().isEmpty()
                                ? "X-API-Key" : s.authHeaderName.trim();
                        hdrs.put(hn, "${" + envKey(s.displayName) + "_API_KEY}");
                    }
                    try {
                        JSONArray extraNames = new JSONArray(s.headerNamesJson == null || s.headerNamesJson.isEmpty() ? "[]" : s.headerNamesJson);
                        for (int i = 0; i < extraNames.length(); i++) {
                            String hn = extraNames.optString(i, "").trim();
                            if (!hn.isEmpty() && !hdrs.has(hn)) {
                                hdrs.put(hn, "${" + envKey(hn) + "}");
                            }
                        }
                    } catch (Exception ignored) {}
                    if (hdrs.length() > 0) obj.put("headers", hdrs);
                    if (!s.category.isEmpty()) obj.put("x-pocketide-category", s.category);
                    if (!s.oauthAuthEndpoint.isEmpty()) obj.put("x-pocketide-oauth-auth", s.oauthAuthEndpoint);
                    if (!s.oauthTokenEndpoint.isEmpty()) obj.put("x-pocketide-oauth-token", s.oauthTokenEndpoint);
                    if (!s.oauthClientId.isEmpty()) obj.put("x-pocketide-oauth-client-id", s.oauthClientId);

                    String key = uniqueKey(mcpServers, s.displayName);
                    mcpServers.put(key, obj);
                }
            }
            JSONObject root = new JSONObject();
            root.put("mcpServers", mcpServers);
            root.put("_meta", new JSONObject()
                    .put("exportedBy", "Pocket IDE")
                    .put("note", "Secrets are replaced with ${ENV_VAR} placeholders for safety. Re-enter tokens in Authentication."));
            return root.toString(2);
        } catch (JSONException e) {
            return "{\"mcpServers\":{}}";
        }
    }

    /**
     * Parses standard MCP JSON formats into validated entities + Keystore secret payloads.
     */
    public static ImportResult parseImportJson(String raw, boolean allowInsecureHttp) {
        ImportResult result = new ImportResult();
        if (raw == null || raw.trim().isEmpty()) {
            result.error = "JSON input is empty.";
            return result;
        }
        String trimmed = raw.trim();
        try {
            if (trimmed.startsWith("[")) {
                JSONArray arr = new JSONArray(trimmed);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.optJSONObject(i);
                    if (obj == null) continue;
                    String name = obj.optString("name", "Imported MCP " + (i + 1));
                    addParsed(name, obj, allowInsecureHttp, result);
                }
            } else if (trimmed.startsWith("{")) {
                JSONObject root = new JSONObject(trimmed);
                JSONObject map = root.optJSONObject("mcpServers");
                if (map == null) map = root.optJSONObject("servers");
                if (map != null) {
                    Iterator<String> it = map.keys();
                    while (it.hasNext()) {
                        String key = it.next();
                        JSONObject o = map.optJSONObject(key);
                        if (o != null) addParsed(key, o, allowInsecureHttp, result);
                    }
                } else if (root.has("url") || root.has("serverUrl") || root.has("command")) {
                    addParsed(root.optString("name", "Imported MCP"), root, allowInsecureHttp, result);
                } else {
                    result.error = "Expected mcpServers, servers, a server object with url/command, or a JSON array.";
                    return result;
                }
            } else {
                result.error = "Input does not look like valid JSON.";
                return result;
            }
        } catch (Exception e) {
            result.error = "Invalid JSON: " + e.getMessage();
            return result;
        }
        if (result.servers.isEmpty() && result.error.isEmpty()) {
            result.error = "No valid MCP servers found in JSON.";
        }
        return result;
    }

    private static void addParsed(String name, JSONObject o, boolean allowInsecureHttp, ImportResult out) {
        String cleanName = (name == null || name.trim().isEmpty()) ? "Imported MCP" : name.trim();
        String url = o.optString("url", o.optString("serverUrl", "")).trim();
        String command = o.optString("command", "").trim();
        String explicitType = o.optString("type", o.optString("transport", "")).trim().toLowerCase(Locale.ROOT);

        McpServerEntity e = new McpServerEntity();
        e.displayName = cleanName;
        e.category = o.optString("x-pocketide-category", McpMarketplaceCatalog.CAT_CUSTOM);
        // Imported servers always require explicit user enablement & handshake.
        e.enabled = false;
        e.installed = true;
        e.insecureHttpApproved = allowInsecureHttp;
        e.oauthAuthEndpoint = o.optString("x-pocketide-oauth-auth", "").trim();
        e.oauthTokenEndpoint = o.optString("x-pocketide-oauth-token", "").trim();
        e.oauthClientId = o.optString("x-pocketide-oauth-client-id", "").trim();

        if (!url.isEmpty()) {
            McpSecurityPolicy.EndpointCheck check = McpSecurityPolicy.validateEndpoint(url);
            if (!check.valid) {
                out.warnings.add(cleanName + ": skipped invalid endpoint (" + check.message + ").");
                return;
            }
            if (check.requiresHttpApproval && !allowInsecureHttp) {
                out.warnings.add(cleanName + ": plaintext HTTP/WS blocked by default; enable insecure HTTP approval to connect.");
            }
            e.endpoint = url;
            if (explicitType.contains("sse")) e.transportType = McpProtocol.TRANSPORT_SSE;
            else if (explicitType.contains("ws") || url.startsWith("ws://") || url.startsWith("wss://"))
                e.transportType = McpProtocol.TRANSPORT_WEBSOCKET;
            else e.transportType = McpProtocol.TRANSPORT_HTTP;

            e.entryKind = McpProtocol.TRANSPORT_WEBSOCKET.equals(e.transportType)
                    ? McpCatalogEntry.KIND_WEBSOCKET_MCP
                    : (check.isLoopback ? McpCatalogEntry.KIND_LOCAL_HTTP_MCP : McpCatalogEntry.KIND_REMOTE_HTTP_MCP);
            e.installState = "installed";
            e.lastStatus = "disconnected";
        } else if (!command.isEmpty()) {
            e.command = command;
            JSONArray args = o.optJSONArray("args");
            e.argsJson = args == null ? "[]" : args.toString();
            e.transportType = McpProtocol.TRANSPORT_STDIO;
            e.entryKind = McpCatalogEntry.KIND_STDIO_MCP;
            e.installState = "pending_runtime";
            e.lastStatus = "runtime_unavailable";
        } else {
            out.warnings.add(cleanName + ": missing both url and command.");
            return;
        }

        McpCredentialVault.StoredSecret sec = null;
        String authType = "none";
        String authHeaderName = "";
        JSONObject hdrs = o.optJSONObject("headers");
        if (hdrs != null && hdrs.length() > 0) {
            sec = new McpCredentialVault.StoredSecret();
            Iterator<String> hk = hdrs.keys();
            while (hk.hasNext()) {
                String hn = hk.next();
                String hv = hdrs.optString(hn, "").trim();
                // Skip placeholder tokens so users don't accidentally send "${FOO_TOKEN}".
                if (hv.isEmpty() || (hv.contains("${") && hv.contains("}"))) {
                    if (!hv.isEmpty()) {
                        out.warnings.add(cleanName + ": placeholder header '" + hn + "' skipped — enter your token in Authentication.");
                    }
                    continue;
                }
                if ("authorization".equalsIgnoreCase(hn) && hv.toLowerCase(Locale.ROOT).startsWith("bearer ")) {
                    sec.token = hv.substring(7).trim();
                    authType = "bearer";
                } else {
                    sec.extraHeaders.put(hn, hv);
                    if ("none".equals(authType)) authType = "custom_headers";
                }
            }
            if (sec.isEmpty()) {
                sec = null;
                authType = "none";
            }
        }
        e.authType = authType;
        out.servers.add(new ImportedServer(e, sec, authType, authHeaderName));
    }

    private static String envKey(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "MCP_SERVER";
        return raw.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_").replaceAll("^_+|_+$", "");
    }

    private static String uniqueKey(JSONObject obj, String base) {
        String k = (base == null || base.trim().isEmpty()) ? "mcp-server" : base.trim();
        if (!obj.has(k)) return k;
        int i = 2;
        while (obj.has(k + "-" + i)) i++;
        return k + "-" + i;
    }
}
