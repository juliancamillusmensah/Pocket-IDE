package com.pockide.environment.mcp.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Redacted MCP connection and tool diagnostic log entry.
 * Credentials and sensitive headers must always be stripped by McpRedactor before inserting.
 */
@Entity(
        tableName = "mcp_diagnostics",
        indices = {@Index("serverId"), @Index("timestampMs")}
)
public class McpDiagnosticEntity {
    @PrimaryKey(autoGenerate = true)
    public long id = 0L;

    @NonNull
    public String serverId = "";

    @NonNull
    public String serverName = "";

    public long timestampMs = 0L;

    /** One of: handshake, tools_list, tool_call, disconnect, reconnect, auth_error, timeout, health_check, security_block, runtime_check */
    @NonNull
    public String eventType = "";

    public boolean success = false;

    public long latencyMs = 0L;

    public int httpStatus = 0;

    @NonNull
    public String message = "";
}
