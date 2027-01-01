package com.pockide.environment.mcp.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

@Dao
public interface McpToolPermissionDao {
    @Query("SELECT * FROM mcp_tool_permissions WHERE serverId = :serverId ORDER BY toolName ASC")
    List<McpToolPermissionEntity> getForServer(String serverId);

    @Query("SELECT * FROM mcp_tool_permissions ORDER BY serverId ASC, toolName ASC")
    List<McpToolPermissionEntity> getAll();

    @Query("SELECT * FROM mcp_tool_permissions WHERE enabled = 1 ORDER BY serverId ASC, toolName ASC")
    List<McpToolPermissionEntity> getAllEnabled();

    @Query("SELECT * FROM mcp_tool_permissions WHERE serverId = :serverId AND toolName = :toolName LIMIT 1")
    McpToolPermissionEntity get(String serverId, String toolName);

    @Query("SELECT COUNT(*) FROM mcp_tool_permissions WHERE enabled = 1")
    int countEnabled();

    @Query("SELECT COUNT(*) FROM mcp_tool_permissions WHERE serverId = :serverId")
    int countForServer(String serverId);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(McpToolPermissionEntity tool);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertAll(List<McpToolPermissionEntity> tools);

    @Query("UPDATE mcp_tool_permissions SET enabled = :enabled WHERE serverId = :serverId AND toolName = :toolName")
    void setEnabled(String serverId, String toolName, boolean enabled);

    @Query("UPDATE mcp_tool_permissions SET enabled = :enabled WHERE serverId = :serverId")
    void setAllEnabledForServer(String serverId, boolean enabled);

    @Query("UPDATE mcp_tool_permissions SET requireConfirmation = :required WHERE serverId = :serverId AND toolName = :toolName")
    void setRequireConfirmation(String serverId, String toolName, boolean required);

    @Query("UPDATE mcp_tool_permissions SET lastInvokedMs = :ts, invokeCount = invokeCount + 1 WHERE serverId = :serverId AND toolName = :toolName")
    void recordInvocation(String serverId, String toolName, long ts);

    @Query("DELETE FROM mcp_tool_permissions WHERE serverId = :serverId")
    void deleteForServer(String serverId);
}
