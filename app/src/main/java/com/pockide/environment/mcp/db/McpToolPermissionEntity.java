package com.pockide.environment.mcp.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;

/**
 * Per-tool discovery record and explicit user permission state.
 * New tools default to {@code enabled = false} so the AI Assistant never exposes
 * untrusted or unapproved tools automatically.
 */
@Entity(
        tableName = "mcp_tool_permissions",
        primaryKeys = {"serverId", "toolName"},
        foreignKeys = @ForeignKey(
                entity = McpServerEntity.class,
                parentColumns = "id",
                childColumns = "serverId",
                onDelete = ForeignKey.CASCADE
        ),
        indices = {@Index("serverId")}
)
public class McpToolPermissionEntity {
    @NonNull
    public String serverId = "";

    @NonNull
    public String toolName = "";

    @NonNull
    public String description = "";

    @NonNull
    public String inputSchemaJson = "{\"type\":\"object\",\"properties\":{}}";

    /** Explicitly approved for AI Assistant invocation. Defaults to false. */
    public boolean enabled = false;

    /** True when tool name/description suggests write/delete/exec/modify side effects. */
    public boolean destructiveHint = false;

    /** Require explicit user confirmation dialog before invoking. */
    public boolean requireConfirmation = false;

    public long lastInvokedMs = 0L;

    public int invokeCount = 0;
}
