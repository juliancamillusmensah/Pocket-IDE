package com.pockide.environment.mcp.db;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;

/**
 * Local Room database for MCP server configs, per-tool permissions,
 * redacted diagnostics, and non-secret preferences.
 * Never allows main-thread queries.
 */
@Database(
        entities = {
                McpServerEntity.class,
                McpToolPermissionEntity.class,
                McpDiagnosticEntity.class,
                McpPreferenceEntity.class
        },
        version = 3,
        exportSchema = false
)
public abstract class McpDatabase extends RoomDatabase {
    private static final String DB_NAME = "pocketide_mcp.db";
    private static volatile McpDatabase INSTANCE;

    public abstract McpServerDao serverDao();
    public abstract McpToolPermissionDao toolPermissionDao();
    public abstract McpDiagnosticDao diagnosticDao();
    public abstract McpPreferenceDao preferenceDao();

    public static McpDatabase get(Context context) {
        if (INSTANCE == null) {
            synchronized (McpDatabase.class) {
                if (INSTANCE == null) {
                    INSTANCE = Room.databaseBuilder(
                                    context.getApplicationContext(),
                                    McpDatabase.class,
                                    DB_NAME
                            )
                            .addMigrations(McpMigrations.MIGRATION_1_2, McpMigrations.MIGRATION_2_3)
                            .build();
                }
            }
        }
        return INSTANCE;
    }

    /** Testing hook to inject an in-memory Room database. */
    public static void overrideForTesting(McpDatabase testDb) {
        synchronized (McpDatabase.class) {
            INSTANCE = testDb;
        }
    }
}
