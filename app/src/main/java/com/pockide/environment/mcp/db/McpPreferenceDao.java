package com.pockide.environment.mcp.db;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

@Dao
public interface McpPreferenceDao {
    @Query("SELECT value FROM mcp_preferences WHERE `key` = :key LIMIT 1")
    String get(String key);

    @Query("SELECT * FROM mcp_preferences")
    List<McpPreferenceEntity> getAll();

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void put(McpPreferenceEntity pref);

    @Query("DELETE FROM mcp_preferences WHERE `key` = :key")
    void delete(String key);
}
