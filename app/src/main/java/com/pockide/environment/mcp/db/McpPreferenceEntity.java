package com.pockide.environment.mcp.db;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * Simple key/value table for non-secret MCP user preferences (e.g. timeouts,
 * auto health check toggle, built-in tool enable flags, legacy migration marker).
 */
@Entity(tableName = "mcp_preferences")
public class McpPreferenceEntity {
    @PrimaryKey
    @NonNull
    public String key = "";

    @NonNull
    public String value = "";

    public McpPreferenceEntity() {}

    @androidx.room.Ignore
    public McpPreferenceEntity(@NonNull String key, @NonNull String value) {
        this.key = key;
        this.value = value;
    }
}
