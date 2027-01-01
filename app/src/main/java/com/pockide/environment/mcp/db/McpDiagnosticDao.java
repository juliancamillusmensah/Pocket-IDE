package com.pockide.environment.mcp.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import java.util.List;

@Dao
public interface McpDiagnosticDao {
    @Query("SELECT * FROM mcp_diagnostics ORDER BY timestampMs DESC LIMIT :limit")
    List<McpDiagnosticEntity> getRecent(int limit);

    @Query("SELECT * FROM mcp_diagnostics WHERE serverId = :serverId ORDER BY timestampMs DESC LIMIT :limit")
    List<McpDiagnosticEntity> getForServer(String serverId, int limit);

    @Insert
    void insert(McpDiagnosticEntity entry);

    @Query("DELETE FROM mcp_diagnostics WHERE id NOT IN (SELECT id FROM mcp_diagnostics ORDER BY timestampMs DESC LIMIT :keep)")
    void trimTo(int keep);

    @Query("DELETE FROM mcp_diagnostics")
    void clearAll();
}
