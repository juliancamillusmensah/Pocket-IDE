package com.pockide.environment.mcp.db;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * Persisted MCP server configuration and lifecycle metadata.
 * Sensitive credentials (tokens, API keys, secret header values) are NEVER stored here;
 * they live exclusively in Android Keystore-backed storage referenced by {@link #authRefId}.
 */
@Entity(tableName = "mcp_servers")
public class McpServerEntity {
    @PrimaryKey
    @NonNull
    public String id = "";

    @NonNull
    public String catalogId = "";

    @NonNull
    public String displayName = "";

    @NonNull
    public String category = "Custom Integrations";

    /** One of: REMOTE_HTTP_MCP, LOCAL_HTTP_MCP, STDIO_MCP, WEBSOCKET_MCP, NATIVE_BUILTIN, DOWNLOADABLE_SKILL, EMBEDDED_LIBRARY, PROJECT_INTEGRATION */
    @NonNull
    public String entryKind = "REMOTE_HTTP_MCP";

    /** One of: http, sse, websocket, stdio */
    @NonNull
    public String transportType = "http";

    @NonNull
    public String endpoint = "";

    @NonNull
    public String command = "";

    @NonNull
    public String argsJson = "[]";

    /** Non-secret list of custom header key names (values live in Keystore vault). */
    @NonNull
    public String headerNamesJson = "[]";

    /** One of: none, bearer, api_key, query_token, oauth, custom_headers */
    @NonNull
    public String authType = "none";

    /** Reference key into McpCredentialVault (never a plaintext secret). */
    @NonNull
    public String authRefId = "";

    /** Optional custom auth header name (e.g. X-API-Key). */
    @NonNull
    public String authHeaderName = "";

    public boolean enabled = false;

    public boolean installed = true;

    /** One of: installed, pending_runtime, downloaded_not_runnable, awaiting_auth, not_installed, error */
    @NonNull
    public String installState = "installed";

    /** One of: disconnected, connecting, connected, auth_failed, timeout, runtime_unavailable, error */
    @NonNull
    public String lastStatus = "disconnected";

    @NonNull
    public String lastError = "";

    @ColumnInfo(defaultValue = "")
    @NonNull
    public String lastProtocolVersion = "";

    @ColumnInfo(defaultValue = "")
    @NonNull
    public String serverVersion = "";

    @ColumnInfo(defaultValue = "{}")
    @NonNull
    public String capabilitiesJson = "{}";

    public long lastLatencyMs = 0L;

    public long lastCheckedMs = 0L;

    @NonNull
    public String sessionId = "";

    public int resourceCount = 0;

    public int promptCount = 0;

    @ColumnInfo(defaultValue = "0")
    public boolean insecureHttpApproved = false;

    @ColumnInfo(defaultValue = "")
    @NonNull
    public String oauthAuthEndpoint = "";

    @ColumnInfo(defaultValue = "")
    @NonNull
    public String oauthTokenEndpoint = "";

    @ColumnInfo(defaultValue = "")
    @NonNull
    public String oauthClientId = "";

    public long createdAtMs = 0L;

    public long updatedAtMs = 0L;
}
