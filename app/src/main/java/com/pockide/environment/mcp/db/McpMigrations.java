package com.pockide.environment.mcp.db;

import androidx.annotation.NonNull;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

/**
 * Explicit Room schema migrations for Pocket IDE MCP database.
 */
public final class McpMigrations {
    private McpMigrations() {}

    /**
     * v1 -> v2: Adds protocol version, server version, capability snapshot,
     * insecure HTTP approval flag, and timestamp index on diagnostics.
     */
    public static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE mcp_servers ADD COLUMN lastProtocolVersion TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE mcp_servers ADD COLUMN serverVersion TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE mcp_servers ADD COLUMN capabilitiesJson TEXT NOT NULL DEFAULT '{}'");
            db.execSQL("ALTER TABLE mcp_servers ADD COLUMN insecureHttpApproved INTEGER NOT NULL DEFAULT 0");
            db.execSQL("CREATE INDEX IF NOT EXISTS index_mcp_diagnostics_timestampMs ON mcp_diagnostics(timestampMs)");
        }
    };

    /**
     * v2 -> v3: Adds non-secret OAuth 2.0 PKCE endpoint metadata columns.
     * Access/refresh tokens remain strictly in Android Keystore.
     */
    public static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE mcp_servers ADD COLUMN oauthAuthEndpoint TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE mcp_servers ADD COLUMN oauthTokenEndpoint TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE mcp_servers ADD COLUMN oauthClientId TEXT NOT NULL DEFAULT ''");
        }
    };
}
