package com.pockide.environment.mcp;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.pockide.environment.mcp.builtin.BuiltinUiUxTools;
import com.pockide.environment.mcp.catalog.McpCatalogEntry;
import com.pockide.environment.mcp.db.McpDatabase;
import com.pockide.environment.mcp.db.McpDiagnosticEntity;
import com.pockide.environment.mcp.db.McpPreferenceEntity;
import com.pockide.environment.mcp.db.McpServerEntity;
import com.pockide.environment.mcp.db.McpToolPermissionEntity;
import com.pockide.environment.mcp.runtime.McpRuntimeManager;
import com.pockide.environment.mcp.security.McpCredentialVault;
import com.pockide.environment.mcp.security.McpRedactor;
import com.pockide.environment.mcp.security.McpSecurityPolicy;
import com.pockide.environment.mcp.transport.McpCancellationToken;
import com.pockide.environment.mcp.transport.McpProtocol;
import com.pockide.environment.mcp.transport.McpTransport;
import com.pockide.environment.mcp.transport.SseMcpTransport;
import com.pockide.environment.mcp.transport.StdioMcpTransport;
import com.pockide.environment.mcp.transport.StreamableHttpMcpTransport;
import com.pockide.environment.mcp.transport.WebSocketMcpTransport;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Central Java repository for Pocket IDE's permanent MCP integration.
 * Enforces off-main-thread Room and network operations, Keystore-backed credentials,
 * honest handshake state transitions, explicit tool permissions, and redacted diagnostics.
 */
public final class McpRepository {
    private static final String PREF_LEGACY = "pockide_mcp";
    private static final String KEY_LEGACY_SERVERS = "servers_v1";
    private static final String KEY_MIGRATED = "legacy_migrated_v2";
    private static final String KEY_BUILTIN_SEEDED = "builtin_seeded_v1";
    private static final String KEY_TIMEOUT_SEC = "timeout_sec";
    private static final int DEFAULT_CONNECT_TIMEOUT = 15;
    private static final int DEFAULT_READ_TIMEOUT = 35;

    private static volatile McpRepository INSTANCE;

    public interface Callback<T> {
        void onResult(T value);
    }

    public static final class ConnectOutcome {
        public boolean ok;
        public boolean authFailure;
        public boolean timeout;
        public boolean runtimeUnavailable;
        public int toolCount;
        public int resourceCount;
        public int promptCount;
        public long latencyMs;
        public String protocolVersion = "";
        public String status = "error";
        public String message = "";
    }

    public static final class OverviewSnapshot {
        public int totalServers;
        public int enabledServers;
        public int connectedServers;
        public int approvedRemoteTools;
        public int discoveredRemoteTools;
        public int builtinToolsTotal;
        public int builtinToolsApproved;
        public int recentErrors;
    }

    private final Context appContext;
    private final McpDatabase db;
    private final McpCredentialVault vault;
    private final ExecutorService executor;
    private final Handler mainHandler;

    private McpRepository(Context context) {
        this.appContext = context.getApplicationContext();
        this.db = McpDatabase.get(this.appContext);
        this.vault = new McpCredentialVault(this.appContext);
        this.executor = Executors.newFixedThreadPool(3);
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    public static McpRepository get(Context context) {
        if (INSTANCE == null) {
            synchronized (McpRepository.class) {
                if (INSTANCE == null) {
                    INSTANCE = new McpRepository(context);
                }
            }
        }
        return INSTANCE;
    }

    public static void resetForTesting() {
        synchronized (McpRepository.class) {
            if (INSTANCE != null) {
                INSTANCE.executor.shutdownNow();
                INSTANCE = null;
            }
        }
    }

    public static int cachedActiveCount(Context ctx) {
        if (ctx == null) return 0;
        return ctx.getSharedPreferences("pockide_mcp_cache", Context.MODE_PRIVATE).getInt("active_count", 0);
    }

    private void refreshCachedActiveCountSync() {
        try {
            int count = 0;
            for (McpServerEntity s : db.serverDao().getAll()) {
                if (McpCatalogEntry.KIND_NATIVE_BUILTIN.equals(s.entryKind)) continue;
                if (s.enabled || "connected".equals(s.lastStatus)) count++;
            }
            appContext.getSharedPreferences("pockide_mcp_cache", Context.MODE_PRIVATE)
                    .edit().putInt("active_count", count).apply();
        } catch (Exception ignored) {}
    }

    public ExecutorService executor() {
        return executor;
    }

    public McpCredentialVault vault() {
        return vault;
    }

    public McpDatabase database() {
        return db;
    }

    public void postMain(Runnable r) {
        mainHandler.post(r);
    }

    /** Ensures built-in UI/UX toolkit entry and any legacy SharedPreferences configs exist in Room. */
    public void ensureInitializedSync() {
        if (!"1".equals(db.preferenceDao().get(KEY_BUILTIN_SEEDED))) {
            seedBuiltinToolkitSync();
            db.preferenceDao().put(new McpPreferenceEntity(KEY_BUILTIN_SEEDED, "1"));
        }
        if (!"1".equals(db.preferenceDao().get(KEY_MIGRATED))) {
            migrateLegacyPrefsSync();
            db.preferenceDao().put(new McpPreferenceEntity(KEY_MIGRATED, "1"));
        }
        refreshCachedActiveCountSync();
    }

    public void ensureInitialized(Runnable onDone) {
        executor.execute(() -> {
            ensureInitializedSync();
            if (onDone != null) mainHandler.post(onDone);
        });
    }

    private void seedBuiltinToolkitSync() {
        long now = System.currentTimeMillis();
        McpServerEntity builtin = db.serverDao().getById(BuiltinUiUxTools.SERVER_ID);
        if (builtin == null) {
            builtin = new McpServerEntity();
            builtin.id = BuiltinUiUxTools.SERVER_ID;
            builtin.catalogId = "pocketide-uiux-builtin";
            builtin.displayName = BuiltinUiUxTools.SERVER_NAME;
            builtin.category = "UI/UX Design";
            builtin.entryKind = McpCatalogEntry.KIND_NATIVE_BUILTIN;
            builtin.transportType = "builtin";
            builtin.endpoint = "local://builtin";
            builtin.authType = "none";
            builtin.enabled = true;
            builtin.installed = true;
            builtin.installState = "installed";
            builtin.lastStatus = "connected";
            builtin.lastError = "";
            builtin.lastProtocolVersion = "native";
            builtin.serverVersion = "2.27";
            builtin.lastCheckedMs = now;
            builtin.createdAtMs = now;
            builtin.updatedAtMs = now;
            db.serverDao().upsert(builtin);
        }
        for (BuiltinUiUxTools.Spec spec : BuiltinUiUxTools.allSpecs()) {
            McpToolPermissionEntity existing = db.toolPermissionDao().get(BuiltinUiUxTools.SERVER_ID, spec.name);
            if (existing == null) {
                McpToolPermissionEntity perm = new McpToolPermissionEntity();
                perm.serverId = BuiltinUiUxTools.SERVER_ID;
                perm.toolName = spec.name;
                perm.description = spec.description;
                perm.inputSchemaJson = spec.inputSchemaJson;
                // Safe offline read-only tools start unapproved until the user enables them,
                // enforcing explicit user consent across all tools.
                perm.enabled = false;
                perm.destructiveHint = false;
                perm.requireConfirmation = false;
                db.toolPermissionDao().upsert(perm);
            }
        }
    }

    private void migrateLegacyPrefsSync() {
        try {
            SharedPreferences sp = appContext.getSharedPreferences(PREF_LEGACY, Context.MODE_PRIVATE);
            String raw = sp.getString(KEY_LEGACY_SERVERS, "[]");
            JSONArray arr = new JSONArray(raw);
            long now = System.currentTimeMillis();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id", "").trim();
                if (id.isEmpty() || db.serverDao().getById(id) != null) continue;

                McpServerEntity e = new McpServerEntity();
                e.id = id;
                e.displayName = o.optString("name", "MCP Server");
                e.transportType = o.optString("transport", McpProtocol.TRANSPORT_HTTP);
                e.endpoint = o.optString("url", "");
                e.entryKind = McpProtocol.TRANSPORT_STDIO.equals(e.transportType)
                        ? McpCatalogEntry.KIND_STDIO_MCP
                        : (McpSecurityPolicy.validateEndpoint(e.endpoint).isLoopback
                        ? McpCatalogEntry.KIND_LOCAL_HTTP_MCP : McpCatalogEntry.KIND_REMOTE_HTTP_MCP);
                e.command = o.optString("command", "");
                JSONArray args = o.optJSONArray("args");
                e.argsJson = args == null ? "[]" : args.toString();
                e.enabled = o.optBoolean("enabled", false);
                e.installed = true;
                e.installState = McpProtocol.TRANSPORT_STDIO.equals(e.transportType) ? "pending_runtime" : "installed";
                // Never trust legacy "connected" without a real handshake.
                e.lastStatus = "disconnected";
                e.lastError = "";
                e.createdAtMs = now;
                e.updatedAtMs = now;

                JSONObject hdrs = o.optJSONObject("headers");
                if (hdrs != null && hdrs.length() > 0) {
                    McpCredentialVault.StoredSecret sec = new McpCredentialVault.StoredSecret();
                    JSONArray names = new JSONArray();
                    Iterator<String> it = hdrs.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        String v = hdrs.optString(k, "");
                        if (!v.isEmpty()) {
                            names.put(k);
                            sec.extraHeaders.put(k, v);
                        }
                    }
                    e.headerNamesJson = names.toString();
                    if (!sec.isEmpty()) {
                        String ref = McpCredentialVault.newRefId(e.id);
                        try {
                            vault.saveSecret(ref, sec);
                            e.authRefId = ref;
                            e.authType = "custom_headers";
                        } catch (Exception ignored) {
                            // Never write plaintext fallback
                        }
                    }
                }
                db.serverDao().upsert(e);

                JSONArray tools = o.optJSONArray("tools");
                if (tools != null) {
                    for (int t = 0; t < tools.length(); t++) {
                        JSONObject to = tools.optJSONObject(t);
                        if (to == null) continue;
                        String tn = to.optString("name", "").trim();
                        if (tn.isEmpty()) continue;
                        McpToolPermissionEntity tp = new McpToolPermissionEntity();
                        tp.serverId = e.id;
                        tp.toolName = tn;
                        tp.description = to.optString("description", "");
                        JSONObject sc = to.optJSONObject("inputSchema");
                        tp.inputSchemaJson = McpProtocol.sanitizeSchema(sc).toString();
                        tp.enabled = false; // Require explicit approval
                        tp.destructiveHint = McpSecurityPolicy.isLikelyDestructiveTool(tn, tp.description);
                        tp.requireConfirmation = tp.destructiveHint;
                        db.toolPermissionDao().upsert(tp);
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ Queries

    public OverviewSnapshot loadOverviewSync() {
        ensureInitializedSync();
        OverviewSnapshot snap = new OverviewSnapshot();
        List<McpServerEntity> all = db.serverDao().getAll();
        for (McpServerEntity s : all) {
            if (McpCatalogEntry.KIND_NATIVE_BUILTIN.equals(s.entryKind)) continue;
            snap.totalServers++;
            if (s.enabled) snap.enabledServers++;
            if ("connected".equals(s.lastStatus)) snap.connectedServers++;
        }
        List<McpToolPermissionEntity> perms = db.toolPermissionDao().getAll();
        for (McpToolPermissionEntity p : perms) {
            if (BuiltinUiUxTools.SERVER_ID.equals(p.serverId)) {
                snap.builtinToolsTotal++;
                if (p.enabled) snap.builtinToolsApproved++;
            } else {
                snap.discoveredRemoteTools++;
                if (p.enabled) snap.approvedRemoteTools++;
            }
        }
        for (McpDiagnosticEntity d : db.diagnosticDao().getRecent(20)) {
            if (!d.success) snap.recentErrors++;
        }
        return snap;
    }

    public void loadOverview(Callback<OverviewSnapshot> cb) {
        executor.execute(() -> {
            OverviewSnapshot s = loadOverviewSync();
            mainHandler.post(() -> cb.onResult(s));
        });
    }

    public List<McpServerEntity> listServersSync() {
        ensureInitializedSync();
        return db.serverDao().getAll();
    }

    public void listServers(Callback<List<McpServerEntity>> cb) {
        executor.execute(() -> {
            List<McpServerEntity> list = listServersSync();
            mainHandler.post(() -> cb.onResult(list));
        });
    }

    public void getServer(String id, Callback<McpServerEntity> cb) {
        executor.execute(() -> {
            ensureInitializedSync();
            McpServerEntity e = db.serverDao().getById(id);
            mainHandler.post(() -> cb.onResult(e));
        });
    }

    public void listToolsForServer(String serverId, Callback<List<McpToolPermissionEntity>> cb) {
        executor.execute(() -> {
            ensureInitializedSync();
            List<McpToolPermissionEntity> list = db.toolPermissionDao().getForServer(serverId);
            mainHandler.post(() -> cb.onResult(list));
        });
    }

    public void listAllTools(Callback<List<McpToolPermissionEntity>> cb) {
        executor.execute(() -> {
            ensureInitializedSync();
            List<McpToolPermissionEntity> list = db.toolPermissionDao().getAll();
            mainHandler.post(() -> cb.onResult(list));
        });
    }

    public void listRecentDiagnostics(int limit, Callback<List<McpDiagnosticEntity>> cb) {
        executor.execute(() -> {
            ensureInitializedSync();
            List<McpDiagnosticEntity> list = db.diagnosticDao().getRecent(limit);
            mainHandler.post(() -> cb.onResult(list));
        });
    }

    // ------------------------------------------------------------------ Mutations

    public McpServerEntity installFromCatalogSync(McpCatalogEntry entry, String selectedEndpoint) {
        ensureInitializedSync();
        McpServerEntity existing = db.serverDao().getByCatalogId(entry.id);
        long now = System.currentTimeMillis();
        McpServerEntity e = existing != null ? existing : new McpServerEntity();
        if (e.id.isEmpty()) e.id = "cat_" + entry.id;
        e.catalogId = entry.id;
        e.displayName = entry.name;
        e.category = entry.category;
        e.entryKind = entry.entryKind;
        e.transportType = entry.transportType;
        e.endpoint = (selectedEndpoint != null && !selectedEndpoint.trim().isEmpty())
                ? selectedEndpoint.trim() : entry.preferredEndpoint();
        e.command = entry.defaultCommand;
        JSONArray args = new JSONArray();
        for (String a : entry.defaultArgs) args.put(a);
        e.argsJson = args.toString();
        if (existing == null) {
            e.authType = entry.authType;
            e.enabled = false; // User enables after configuring / connecting
            e.createdAtMs = now;
        }
        e.installed = true;
        if (McpCatalogEntry.KIND_STDIO_MCP.equals(entry.entryKind)) {
            boolean runtimeOk = McpRuntimeManager.createDefaultStdioAdapter(appContext).checkAvailability(e.command) == null;
            e.installState = runtimeOk ? "installed" : "pending_runtime";
            e.lastStatus = runtimeOk ? "disconnected" : "runtime_unavailable";
            e.lastError = runtimeOk ? "" : "Required local runtime (" + e.command + ") is not installed on this Android device.";
        } else if (McpCatalogEntry.KIND_NATIVE_BUILTIN.equals(entry.entryKind)) {
            e.installState = "installed";
            e.lastStatus = "connected";
        } else {
            e.installState = "none".equals(entry.authType) ? "installed" : "awaiting_auth";
            e.lastStatus = "disconnected";
        }
        e.updatedAtMs = now;
        db.serverDao().upsert(e);
        return e;
    }

    public void upsertServer(McpServerEntity entity, Callback<McpServerEntity> cb) {
        executor.execute(() -> {
            ensureInitializedSync();
            long now = System.currentTimeMillis();
            if (entity.id == null || entity.id.trim().isEmpty()) {
                entity.id = "mcp_" + Long.toHexString(now) + "_" + (int) (Math.random() * 9999);
                entity.createdAtMs = now;
            }
            entity.updatedAtMs = now;
            db.serverDao().upsert(entity);
            mainHandler.post(() -> {
                if (cb != null) cb.onResult(entity);
            });
        });
    }

    public void setServerEnabled(String serverId, boolean enabled, Runnable onDone) {
        executor.execute(() -> {
            db.serverDao().setEnabled(serverId, enabled, System.currentTimeMillis());
            if (!enabled) {
                db.serverDao().updateSession(serverId, "", System.currentTimeMillis());
            }
            refreshCachedActiveCountSync();
            if (onDone != null) mainHandler.post(onDone);
        });
    }

    public void saveOAuthMetadata(String serverId, String authEndpoint, String tokenEndpoint,
                                  String clientId, Runnable onDone) {
        executor.execute(() -> {
            ensureInitializedSync();
            McpServerEntity s = db.serverDao().getById(serverId);
            if (s != null) {
                s.oauthAuthEndpoint = authEndpoint == null ? "" : authEndpoint.trim();
                s.oauthTokenEndpoint = tokenEndpoint == null ? "" : tokenEndpoint.trim();
                s.oauthClientId = clientId == null ? "" : clientId.trim();
                s.updatedAtMs = System.currentTimeMillis();
                db.serverDao().upsert(s);
            }
            if (onDone != null) mainHandler.post(onDone);
        });
    }

    public void setToolEnabled(String serverId, String toolName, boolean enabled, Runnable onDone) {
        executor.execute(() -> {
            db.toolPermissionDao().setEnabled(serverId, toolName, enabled);
            if (onDone != null) mainHandler.post(onDone);
        });
    }

    public void setAllToolsEnabled(String serverId, boolean enabled, Runnable onDone) {
        executor.execute(() -> {
            db.toolPermissionDao().setAllEnabledForServer(serverId, enabled);
            if (onDone != null) mainHandler.post(onDone);
        });
    }

    public void setToolConfirmationRequired(String serverId, String toolName, boolean required, Runnable onDone) {
        executor.execute(() -> {
            db.toolPermissionDao().setRequireConfirmation(serverId, toolName, required);
            if (onDone != null) mainHandler.post(onDone);
        });
    }

    public void saveCredentials(String serverId, String authType, String headerName,
                                McpCredentialVault.StoredSecret secret, Callback<String> cb) {
        executor.execute(() -> {
            ensureInitializedSync();
            McpServerEntity s = db.serverDao().getById(serverId);
            if (s == null) {
                mainHandler.post(() -> cb.onResult("Server not found"));
                return;
            }
            try {
                s.authType = authType == null ? "none" : authType;
                s.authHeaderName = headerName == null ? "" : headerName.trim();
                if ("none".equals(s.authType) || secret == null || secret.isEmpty()) {
                    if (!s.authRefId.isEmpty()) vault.deleteSecret(s.authRefId);
                    s.authRefId = "";
                    s.headerNamesJson = "[]";
                } else {
                    String ref = s.authRefId.isEmpty() ? McpCredentialVault.newRefId(s.id) : s.authRefId;
                    vault.saveSecret(ref, secret);
                    s.authRefId = ref;
                    JSONArray hNames = new JSONArray();
                    for (String k : secret.extraHeaders.keySet()) hNames.put(k);
                    s.headerNamesJson = hNames.toString();
                    if ("awaiting_auth".equals(s.installState)) s.installState = "installed";
                }
                s.updatedAtMs = System.currentTimeMillis();
                db.serverDao().upsert(s);
                mainHandler.post(() -> cb.onResult(""));
            } catch (Exception e) {
                String msg = "Keystore save failed: " + e.getMessage();
                mainHandler.post(() -> cb.onResult(msg));
            }
        });
    }

    public void disconnectAndRevoke(String serverId, boolean wipeCredentials, Runnable onDone) {
        executor.execute(() -> {
            ensureInitializedSync();
            McpServerEntity s = db.serverDao().getById(serverId);
            if (s != null) {
                if (wipeCredentials && !s.authRefId.isEmpty()) {
                    vault.deleteSecret(s.authRefId);
                    s.authRefId = "";
                    s.headerNamesJson = "[]";
                    s.authType = "none";
                }
                s.sessionId = "";
                s.enabled = false;
                s.lastStatus = "disconnected";
                s.lastError = "";
                s.updatedAtMs = System.currentTimeMillis();
                db.serverDao().upsert(s);
                refreshCachedActiveCountSync();
                recordDiagnosticSync(s.id, s.displayName, "disconnect", true, 0, 0,
                        wipeCredentials ? "Disconnected and revoked stored credentials." : "Disconnected session.");
            }
            if (onDone != null) mainHandler.post(onDone);
        });
    }

    public void removeServer(String serverId, Runnable onDone) {
        executor.execute(() -> {
            ensureInitializedSync();
            McpServerEntity s = db.serverDao().getById(serverId);
            if (s != null) {
                if (BuiltinUiUxTools.SERVER_ID.equals(s.id)) {
                    // Never delete the built-in native UI/UX suite; just disable its tools.
                    db.toolPermissionDao().setAllEnabledForServer(s.id, false);
                } else {
                    if (!s.authRefId.isEmpty()) vault.deleteSecret(s.authRefId);
                    db.serverDao().deleteById(serverId);
                }
                refreshCachedActiveCountSync();
            }
            if (onDone != null) mainHandler.post(onDone);
        });
    }

    public void clearDiagnostics(Runnable onDone) {
        executor.execute(() -> {
            db.diagnosticDao().clearAll();
            if (onDone != null) mainHandler.post(onDone);
        });
    }

    // ------------------------------------------------------------------ Handshake & Tool Execution

    public ConnectOutcome connectAndDiscoverSync(String serverId, McpCancellationToken token) {
        ensureInitializedSync();
        ConnectOutcome out = new ConnectOutcome();
        McpServerEntity s = db.serverDao().getById(serverId);
        if (s == null) {
            out.message = "Server not found.";
            return out;
        }
        if (McpCatalogEntry.KIND_NATIVE_BUILTIN.equals(s.entryKind)) {
            out.ok = true;
            out.status = "connected";
            out.toolCount = BuiltinUiUxTools.allSpecs().size();
            out.protocolVersion = "native";
            out.message = "Built-in offline UI/UX toolkit ready (" + out.toolCount + " tools).";
            return out;
        }
        if (!McpCatalogEntry.KIND_REMOTE_HTTP_MCP.equals(s.entryKind)
                && !McpCatalogEntry.KIND_LOCAL_HTTP_MCP.equals(s.entryKind)
                && !McpCatalogEntry.KIND_STDIO_MCP.equals(s.entryKind)
                && !McpCatalogEntry.KIND_WEBSOCKET_MCP.equals(s.entryKind)) {
            out.status = "error";
            out.message = "This catalogue item is not an executable MCP server.";
            return out;
        }

        long t0 = System.currentTimeMillis();
        db.serverDao().updateStatus(s.id, "connecting", "", 0, t0);
        McpCredentialVault.StoredSecret secret = vault.loadSecret(s.authRefId);
        Map<String, String> headers = buildAuthHeaders(s, secret);
        String effectiveEndpoint = buildEffectiveEndpoint(s, secret);

        McpTransport transport = null;
        try {
            if (McpProtocol.TRANSPORT_STDIO.equals(s.transportType)) {
                transport = new StdioMcpTransport(s.command, parseArgsJson(s.argsJson),
                        McpRuntimeManager.createDefaultStdioAdapter(appContext));
            } else if (McpProtocol.TRANSPORT_WEBSOCKET.equals(s.transportType)) {
                transport = new WebSocketMcpTransport(effectiveEndpoint, headers, DEFAULT_CONNECT_TIMEOUT, s.insecureHttpApproved);
            } else if (McpProtocol.TRANSPORT_SSE.equals(s.transportType)) {
                transport = new SseMcpTransport(effectiveEndpoint, headers, DEFAULT_CONNECT_TIMEOUT, DEFAULT_READ_TIMEOUT, s.insecureHttpApproved);
            } else {
                transport = new StreamableHttpMcpTransport(effectiveEndpoint, headers, DEFAULT_CONNECT_TIMEOUT, DEFAULT_READ_TIMEOUT, s.insecureHttpApproved);
            }

            McpProtocol.InitializeResult init;
            List<McpProtocol.ToolInfo> tools;
            int resCount;
            int promptCount;

            try {
                init = transport.initialize(token);
                transport.notifyInitialized(token);
                tools = transport.listTools(token);
                resCount = transport.listResourcesCount(token);
                promptCount = transport.listPromptsCount(token);
            } catch (McpProtocol.McpException me) {
                if (me.isSseFallbackHint && McpProtocol.TRANSPORT_HTTP.equals(s.transportType)) {
                    transport.close();
                    SseMcpTransport sse = new SseMcpTransport(effectiveEndpoint, headers, DEFAULT_CONNECT_TIMEOUT, DEFAULT_READ_TIMEOUT, s.insecureHttpApproved);
                    transport = sse;
                    init = sse.initialize(token);
                    sse.notifyInitialized(token);
                    tools = sse.listTools(token);
                    resCount = sse.listResourcesCount(token);
                    promptCount = sse.listPromptsCount(token);
                    s.transportType = McpProtocol.TRANSPORT_SSE;
                } else {
                    throw me;
                }
            }

            long latency = System.currentTimeMillis() - t0;
            // Preserve existing per-tool user approvals; default newly discovered tools to OFF.
            for (McpProtocol.ToolInfo ti : tools) {
                McpToolPermissionEntity existing = db.toolPermissionDao().get(s.id, ti.name);
                if (existing == null) {
                    McpToolPermissionEntity perm = new McpToolPermissionEntity();
                    perm.serverId = s.id;
                    perm.toolName = ti.name;
                    perm.description = ti.description;
                    perm.inputSchemaJson = ti.inputSchemaJson;
                    perm.enabled = false;
                    perm.destructiveHint = McpSecurityPolicy.isLikelyDestructiveTool(ti.name, ti.description);
                    perm.requireConfirmation = perm.destructiveHint;
                    db.toolPermissionDao().upsert(perm);
                } else {
                    existing.description = ti.description;
                    existing.inputSchemaJson = ti.inputSchemaJson;
                    existing.destructiveHint = McpSecurityPolicy.isLikelyDestructiveTool(ti.name, ti.description);
                    db.toolPermissionDao().upsert(existing);
                }
            }

            s.lastStatus = "connected";
            s.lastError = "";
            s.lastLatencyMs = latency;
            s.lastCheckedMs = System.currentTimeMillis();
            s.lastProtocolVersion = init.protocolVersion;
            s.serverVersion = init.serverVersion;
            s.capabilitiesJson = init.capabilitiesJson;
            s.sessionId = transport.getSessionId();
            s.resourceCount = resCount;
            s.promptCount = promptCount;
            s.installState = "installed";
            s.updatedAtMs = s.lastCheckedMs;
            db.serverDao().upsert(s);
            refreshCachedActiveCountSync();

            String summary = "Handshake OK (" + init.protocolVersion + ") · " + tools.size() + " tool(s) · " + latency + " ms";
            recordDiagnosticSync(s.id, s.displayName, "handshake", true, latency, 200, summary);

            out.ok = true;
            out.status = "connected";
            out.toolCount = tools.size();
            out.resourceCount = resCount;
            out.promptCount = promptCount;
            out.latencyMs = latency;
            out.protocolVersion = init.protocolVersion;
            out.message = summary;
            return out;
        } catch (McpProtocol.McpException me) {
            long latency = System.currentTimeMillis() - t0;
            String status = me.isAuthFailure ? "auth_failed"
                    : me.isTimeout ? "timeout"
                    : me.isRuntimeUnavailable ? "runtime_unavailable"
                    : "error";
            String safeMsg = McpRedactor.redact(me.getMessage(), collectSecrets(secret));
            db.serverDao().updateStatus(s.id, status, safeMsg, latency, System.currentTimeMillis());
            String ev = me.isAuthFailure ? "auth_error" : me.isTimeout ? "timeout" : me.isRuntimeUnavailable ? "runtime_check" : "handshake";
            recordDiagnosticSync(s.id, s.displayName, ev, false, latency, me.httpStatus, safeMsg);
            out.ok = false;
            out.authFailure = me.isAuthFailure;
            out.timeout = me.isTimeout;
            out.runtimeUnavailable = me.isRuntimeUnavailable;
            out.latencyMs = latency;
            out.status = status;
            out.message = safeMsg;
            return out;
        } catch (Exception e) {
            long latency = System.currentTimeMillis() - t0;
            String safeMsg = McpRedactor.redact(e.getMessage() == null ? e.toString() : e.getMessage(), collectSecrets(secret));
            db.serverDao().updateStatus(s.id, "error", safeMsg, latency, System.currentTimeMillis());
            recordDiagnosticSync(s.id, s.displayName, "handshake", false, latency, 0, safeMsg);
            out.ok = false;
            out.latencyMs = latency;
            out.status = "error";
            out.message = safeMsg;
            return out;
        } finally {
            if (transport != null) {
                try {
                    transport.close();
                } catch (Exception ignored) {}
            }
        }
    }

    public void connectAndDiscover(String serverId, McpCancellationToken token, Callback<ConnectOutcome> cb) {
        executor.execute(() -> {
            ConnectOutcome r = connectAndDiscoverSync(serverId, token);
            mainHandler.post(() -> cb.onResult(r));
        });
    }

    public String callToolSync(String serverId, String toolName, JSONObject arguments, McpCancellationToken token) throws Exception {
        ensureInitializedSync();
        if (BuiltinUiUxTools.SERVER_ID.equals(serverId)) {
            long t0 = System.currentTimeMillis();
            String res = BuiltinUiUxTools.execute(toolName, arguments);
            db.toolPermissionDao().recordInvocation(serverId, toolName, System.currentTimeMillis());
            recordDiagnosticSync(serverId, BuiltinUiUxTools.SERVER_NAME, "tool_call", true, System.currentTimeMillis() - t0, 0,
                    "Executed built-in tool: " + toolName);
            return McpSecurityPolicy.sanitizeDisplayOutput(res);
        }

        McpServerEntity s = db.serverDao().getById(serverId);
        if (s == null) throw new McpProtocol.McpException("MCP server not found.");
        McpCredentialVault.StoredSecret secret = vault.loadSecret(s.authRefId);
        Map<String, String> headers = buildAuthHeaders(s, secret);
        String effectiveEndpoint = buildEffectiveEndpoint(s, secret);
        long t0 = System.currentTimeMillis();

        McpTransport transport = null;
        try {
            if (McpProtocol.TRANSPORT_STDIO.equals(s.transportType)) {
                transport = new StdioMcpTransport(s.command, parseArgsJson(s.argsJson),
                        McpRuntimeManager.createDefaultStdioAdapter(appContext));
            } else if (McpProtocol.TRANSPORT_WEBSOCKET.equals(s.transportType)) {
                transport = new WebSocketMcpTransport(effectiveEndpoint, headers, DEFAULT_CONNECT_TIMEOUT, s.insecureHttpApproved);
            } else if (McpProtocol.TRANSPORT_SSE.equals(s.transportType)) {
                transport = new SseMcpTransport(effectiveEndpoint, headers, DEFAULT_CONNECT_TIMEOUT, DEFAULT_READ_TIMEOUT, s.insecureHttpApproved);
            } else {
                transport = new StreamableHttpMcpTransport(effectiveEndpoint, headers, DEFAULT_CONNECT_TIMEOUT, DEFAULT_READ_TIMEOUT, s.insecureHttpApproved);
            }
            transport.initialize(token);
            transport.notifyInitialized(token);
            String result = transport.callTool(toolName, arguments, token);
            long latency = System.currentTimeMillis() - t0;
            db.toolPermissionDao().recordInvocation(serverId, toolName, System.currentTimeMillis());
            recordDiagnosticSync(s.id, s.displayName, "tool_call", true, latency, 200, "Called " + toolName + " (" + latency + " ms)");
            return McpSecurityPolicy.sanitizeDisplayOutput(result);
        } catch (Exception e) {
            long latency = System.currentTimeMillis() - t0;
            String safe = McpRedactor.redact(e.getMessage() == null ? e.toString() : e.getMessage(), collectSecrets(secret));
            recordDiagnosticSync(s.id, s.displayName, "tool_call", false, latency, 0, toolName + " failed: " + safe);
            throw new McpProtocol.McpException(safe);
        } finally {
            if (transport != null) {
                try {
                    transport.close();
                } catch (Exception ignored) {}
            }
        }
    }

    public static final class BrowserSnapshot {
        public final List<McpProtocol.ResourceInfo> resources = new ArrayList<McpProtocol.ResourceInfo>();
        public final List<McpProtocol.PromptInfo> prompts = new ArrayList<McpProtocol.PromptInfo>();
        public String error = "";
        public long latencyMs = 0L;
    }

    private McpTransport buildTransport(McpServerEntity s, Map<String, String> headers, String effectiveEndpoint) {
        if (McpProtocol.TRANSPORT_STDIO.equals(s.transportType)) {
            return new StdioMcpTransport(s.command, parseArgsJson(s.argsJson),
                    McpRuntimeManager.createDefaultStdioAdapter(appContext));
        } else if (McpProtocol.TRANSPORT_WEBSOCKET.equals(s.transportType)) {
            return new WebSocketMcpTransport(effectiveEndpoint, headers, DEFAULT_CONNECT_TIMEOUT, s.insecureHttpApproved);
        } else if (McpProtocol.TRANSPORT_SSE.equals(s.transportType)) {
            return new SseMcpTransport(effectiveEndpoint, headers, DEFAULT_CONNECT_TIMEOUT, DEFAULT_READ_TIMEOUT, s.insecureHttpApproved);
        } else {
            return new StreamableHttpMcpTransport(effectiveEndpoint, headers, DEFAULT_CONNECT_TIMEOUT, DEFAULT_READ_TIMEOUT, s.insecureHttpApproved);
        }
    }

    public void loadResourcesAndPrompts(String serverId, McpCancellationToken token, Callback<BrowserSnapshot> cb) {
        executor.execute(() -> {
            ensureInitializedSync();
            BrowserSnapshot snap = new BrowserSnapshot();
            long t0 = System.currentTimeMillis();
            McpServerEntity s = db.serverDao().getById(serverId);
            if (s == null) {
                snap.error = "Server not found.";
                mainHandler.post(() -> cb.onResult(snap));
                return;
            }
            if (McpCatalogEntry.KIND_NATIVE_BUILTIN.equals(s.entryKind)) {
                McpProtocol.ResourceInfo ri = new McpProtocol.ResourceInfo();
                ri.uri = "pocketide://uiux/design-tokens-template";
                ri.name = "Default Design Tokens (JSON)";
                ri.description = "Offline Material 3 Obsidian Precision spacing, radii, and color token schema.";
                ri.mimeType = "application/json";
                snap.resources.add(ri);

                McpProtocol.PromptInfo pi = new McpProtocol.PromptInfo();
                pi.name = "ui_ux_review";
                pi.description = "Guided checklist prompt for auditing Android XML or web layouts.";
                McpProtocol.PromptArgument pa = new McpProtocol.PromptArgument();
                pa.name = "screen";
                pa.description = "Target screen or component name";
                pa.required = false;
                pi.arguments.add(pa);
                snap.prompts.add(pi);

                snap.latencyMs = System.currentTimeMillis() - t0;
                mainHandler.post(() -> cb.onResult(snap));
                return;
            }
            McpCredentialVault.StoredSecret secret = vault.loadSecret(s.authRefId);
            McpTransport tr = buildTransport(s, buildAuthHeaders(s, secret), buildEffectiveEndpoint(s, secret));
            try {
                tr.initialize(token);
                tr.notifyInitialized(token);
                try {
                    snap.resources.addAll(tr.listResources(token));
                } catch (Exception ignored) {}
                try {
                    snap.prompts.addAll(tr.listPrompts(token));
                } catch (Exception ignored) {}
                s.resourceCount = snap.resources.size();
                s.promptCount = snap.prompts.size();
                s.updatedAtMs = System.currentTimeMillis();
                db.serverDao().upsert(s);
                snap.latencyMs = System.currentTimeMillis() - t0;
                recordDiagnosticSync(s.id, s.displayName, "browse", true, snap.latencyMs, 200,
                        "Loaded " + snap.resources.size() + " resource(s) and " + snap.prompts.size() + " prompt(s).");
            } catch (Exception e) {
                snap.latencyMs = System.currentTimeMillis() - t0;
                snap.error = McpRedactor.redact(e.getMessage() == null ? e.toString() : e.getMessage(), collectSecrets(secret));
                recordDiagnosticSync(s.id, s.displayName, "browse", false, snap.latencyMs, 0, snap.error);
            } finally {
                try { tr.close(); } catch (Exception ignored) {}
            }
            mainHandler.post(() -> cb.onResult(snap));
        });
    }

    public void readResource(String serverId, String uri, McpCancellationToken token, Callback<String> cb) {
        executor.execute(() -> {
            ensureInitializedSync();
            McpServerEntity s = db.serverDao().getById(serverId);
            if (s == null) { mainHandler.post(() -> cb.onResult("Error: Server not found.")); return; }
            if (McpCatalogEntry.KIND_NATIVE_BUILTIN.equals(s.entryKind)) {
                String res;
                try {
                    res = BuiltinUiUxTools.execute("manage_design_tokens", new JSONObject());
                } catch (Exception e) {
                    res = "Error: " + e.getMessage();
                }
                final String finalRes = McpSecurityPolicy.sanitizeDisplayOutput(res);
                mainHandler.post(() -> cb.onResult(finalRes));
                return;
            }
            McpCredentialVault.StoredSecret secret = vault.loadSecret(s.authRefId);
            McpTransport tr = buildTransport(s, buildAuthHeaders(s, secret), buildEffectiveEndpoint(s, secret));
            try {
                tr.initialize(token);
                tr.notifyInitialized(token);
                String out = tr.readResource(uri, token);
                String safe = McpSecurityPolicy.sanitizeDisplayOutput(out);
                mainHandler.post(() -> cb.onResult(safe));
            } catch (Exception e) {
                String safe = "Error: " + McpRedactor.redact(e.getMessage() == null ? e.toString() : e.getMessage(), collectSecrets(secret));
                mainHandler.post(() -> cb.onResult(safe));
            } finally {
                try { tr.close(); } catch (Exception ignored) {}
            }
        });
    }

    public void getPrompt(String serverId, String promptName, JSONObject args, McpCancellationToken token, Callback<String> cb) {
        executor.execute(() -> {
            ensureInitializedSync();
            McpServerEntity s = db.serverDao().getById(serverId);
            if (s == null) { mainHandler.post(() -> cb.onResult("Error: Server not found.")); return; }
            if (McpCatalogEntry.KIND_NATIVE_BUILTIN.equals(s.entryKind)) {
                String target = args != null ? args.optString("screen", "current screen") : "current screen";
                String rendered = "[SYSTEM]\nYou are reviewing " + target + " for Material 3 compliance, WCAG 2.1 contrast (4.5:1+), 48dp touch targets, and responsive tablet layout.\n\n[USER]\nAudit " + target + " and list prioritized fixes with exact XML/CSS snippets.";
                mainHandler.post(() -> cb.onResult(rendered));
                return;
            }
            McpCredentialVault.StoredSecret secret = vault.loadSecret(s.authRefId);
            McpTransport tr = buildTransport(s, buildAuthHeaders(s, secret), buildEffectiveEndpoint(s, secret));
            try {
                tr.initialize(token);
                tr.notifyInitialized(token);
                String out = tr.getPrompt(promptName, args, token);
                String safe = McpSecurityPolicy.sanitizeDisplayOutput(out);
                mainHandler.post(() -> cb.onResult(safe));
            } catch (Exception e) {
                String safe = "Error: " + McpRedactor.redact(e.getMessage() == null ? e.toString() : e.getMessage(), collectSecrets(secret));
                mainHandler.post(() -> cb.onResult(safe));
            } finally {
                try { tr.close(); } catch (Exception ignored) {}
            }
        });
    }

    public void recordDiagnosticSync(String serverId, String serverName, String eventType,
                                     boolean success, long latencyMs, int httpStatus, String message) {
        McpDiagnosticEntity d = new McpDiagnosticEntity();
        d.serverId = serverId == null ? "" : serverId;
        d.serverName = serverName == null ? "" : serverName;
        d.timestampMs = System.currentTimeMillis();
        d.eventType = eventType == null ? "info" : eventType;
        d.success = success;
        d.latencyMs = latencyMs;
        d.httpStatus = httpStatus;
        d.message = McpRedactor.redact(message == null ? "" : message);
        db.diagnosticDao().insert(d);
        db.diagnosticDao().trimTo(200);
    }

    private static Map<String, String> buildAuthHeaders(McpServerEntity s, McpCredentialVault.StoredSecret sec) {
        LinkedHashMap<String, String> out = new LinkedHashMap<String, String>();
        if (sec == null) return out;
        out.putAll(sec.extraHeaders);
        String token = sec.token == null ? "" : sec.token.trim();
        if (!token.isEmpty()) {
            if ("bearer".equals(s.authType) || "oauth".equals(s.authType)) {
                out.put("Authorization", token.toLowerCase(Locale.ROOT).startsWith("bearer ") ? token : "Bearer " + token);
            } else if ("api_key".equals(s.authType)) {
                String hdr = (s.authHeaderName == null || s.authHeaderName.trim().isEmpty())
                        ? (sec.headerName.isEmpty() ? "X-API-Key" : sec.headerName)
                        : s.authHeaderName.trim();
                out.put(hdr, token);
            }
        }
        return out;
    }

    private static String buildEffectiveEndpoint(McpServerEntity s, McpCredentialVault.StoredSecret sec) {
        String url = s.endpoint == null ? "" : s.endpoint.trim();
        if ("query_token".equals(s.authType) && sec != null && sec.token != null && !sec.token.trim().isEmpty()) {
            String param = (s.authHeaderName == null || s.authHeaderName.trim().isEmpty()) ? "userToken" : s.authHeaderName.trim();
            if (!url.contains(param + "=")) {
                url += (url.contains("?") ? "&" : "?") + param + "=" + android.net.Uri.encode(sec.token.trim());
            }
        }
        return url;
    }

    private static List<String> collectSecrets(McpCredentialVault.StoredSecret sec) {
        ArrayList<String> list = new ArrayList<String>();
        if (sec == null) return list;
        if (sec.token != null && !sec.token.isEmpty()) list.add(sec.token);
        if (sec.oauthRefreshToken != null && !sec.oauthRefreshToken.isEmpty()) list.add(sec.oauthRefreshToken);
        list.addAll(sec.extraHeaders.values());
        return list;
    }

    private static List<String> parseArgsJson(String raw) {
        ArrayList<String> out = new ArrayList<String>();
        try {
            JSONArray a = new JSONArray(raw == null || raw.isEmpty() ? "[]" : raw);
            for (int i = 0; i < a.length(); i++) {
                String s = a.optString(i, "").trim();
                if (!s.isEmpty()) out.add(s);
            }
        } catch (Exception ignored) {}
        return out;
    }
}
