package com.pockide.environment.mcp.db;

import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.Upsert;

import java.util.List;

@Dao
public interface McpServerDao {
    @Query("SELECT * FROM mcp_servers ORDER BY updatedAtMs DESC, displayName ASC")
    List<McpServerEntity> getAll();

    @Query("SELECT * FROM mcp_servers WHERE id = :id LIMIT 1")
    McpServerEntity getById(String id);

    @Query("SELECT * FROM mcp_servers WHERE catalogId = :catalogId LIMIT 1")
    McpServerEntity getByCatalogId(String catalogId);

    @Query("SELECT * FROM mcp_servers WHERE enabled = 1")
    List<McpServerEntity> getEnabled();

    @Query("SELECT COUNT(*) FROM mcp_servers WHERE enabled = 1")
    int countEnabled();

    @Query("SELECT COUNT(*) FROM mcp_servers WHERE lastStatus = 'connected'")
    int countConnected();

    @Upsert
    void upsert(McpServerEntity server);

    @Query("UPDATE mcp_servers SET lastStatus = :status, lastError = :error, lastLatencyMs = :latencyMs, lastCheckedMs = :checkedMs, updatedAtMs = :checkedMs WHERE id = :id")
    void updateStatus(String id, String status, String error, long latencyMs, long checkedMs);

    @Query("UPDATE mcp_servers SET enabled = :enabled, updatedAtMs = :updatedMs WHERE id = :id")
    void setEnabled(String id, boolean enabled, long updatedMs);

    @Query("UPDATE mcp_servers SET sessionId = :sessionId, updatedAtMs = :updatedMs WHERE id = :id")
    void updateSession(String id, String sessionId, long updatedMs);

    @Query("DELETE FROM mcp_servers WHERE id = :id")
    void deleteById(String id);
}
