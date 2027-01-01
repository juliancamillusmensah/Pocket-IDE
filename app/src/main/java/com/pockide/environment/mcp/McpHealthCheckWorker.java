package com.pockide.environment.mcp;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.pockide.environment.mcp.catalog.McpCatalogEntry;
import com.pockide.environment.mcp.db.McpServerEntity;
import com.pockide.environment.mcp.transport.McpCancellationToken;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Pure Java WorkManager Worker that runs background MCP handshake health checks
 * for enabled remote servers and records redacted diagnostics in Room.
 */
public final class McpHealthCheckWorker extends Worker {
    public static final String UNIQUE_PERIODIC_NAME = "pocketide_mcp_health_periodic";
    public static final String KEY_CHECKED_COUNT = "checked_count";
    public static final String KEY_OK_COUNT = "ok_count";

    public McpHealthCheckWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        McpRepository repo = McpRepository.get(getApplicationContext());
        repo.ensureInitializedSync();
        List<McpServerEntity> servers = repo.database().serverDao().getEnabled();
        int checked = 0;
        int ok = 0;
        McpCancellationToken token = new McpCancellationToken();
        for (McpServerEntity s : servers) {
            if (isStopped()) {
                token.cancel();
                break;
            }
            if (McpCatalogEntry.KIND_NATIVE_BUILTIN.equals(s.entryKind)) continue;
            if (!McpCatalogEntry.KIND_REMOTE_HTTP_MCP.equals(s.entryKind)
                    && !McpCatalogEntry.KIND_LOCAL_HTTP_MCP.equals(s.entryKind)
                    && !McpCatalogEntry.KIND_WEBSOCKET_MCP.equals(s.entryKind)) {
                continue;
            }
            checked++;
            McpRepository.ConnectOutcome out = repo.connectAndDiscoverSync(s.id, token);
            if (out.ok) ok++;
        }
        Data output = new Data.Builder()
                .putInt(KEY_CHECKED_COUNT, checked)
                .putInt(KEY_OK_COUNT, ok)
                .build();
        return Result.success(output);
    }

    public static void enqueueImmediateCheck(Context ctx) {
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();
        OneTimeWorkRequest req = new OneTimeWorkRequest.Builder(McpHealthCheckWorker.class)
                .setConstraints(constraints)
                .build();
        WorkManager.getInstance(ctx).enqueue(req);
    }

    public static void schedulePeriodicHealthChecks(Context ctx, boolean enabled) {
        WorkManager wm = WorkManager.getInstance(ctx);
        if (!enabled) {
            wm.cancelUniqueWork(UNIQUE_PERIODIC_NAME);
            return;
        }
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build();
        PeriodicWorkRequest req = new PeriodicWorkRequest.Builder(McpHealthCheckWorker.class, 6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build();
        wm.enqueueUniquePeriodicWork(UNIQUE_PERIODIC_NAME, ExistingPeriodicWorkPolicy.KEEP, req);
    }
}
