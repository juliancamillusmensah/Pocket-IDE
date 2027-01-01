package com.pockide.environment;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class PcResult {
    public final boolean success;
    public final String message;
    public final File apk;          // signed APK, null on failure
    public final long millis;
    public final String notes;      // visible notices (substitutions, skipped items ...), may be empty
    public final String cacheSummary;
    public final File cacheBinDir;
    public final List<BuildCache.StepCacheEvent> cacheEvents;

    private PcResult(boolean success, String message, File apk, long millis, String notes,
                     String cacheSummary, File cacheBinDir, List<BuildCache.StepCacheEvent> cacheEvents) {
        this.success = success;
        this.message = message;
        this.apk = apk;
        this.millis = millis;
        this.notes = notes == null ? "" : notes;
        this.cacheSummary = cacheSummary == null ? "" : cacheSummary;
        this.cacheBinDir = cacheBinDir;
        this.cacheEvents = cacheEvents == null
                ? Collections.<BuildCache.StepCacheEvent>emptyList()
                : Collections.unmodifiableList(new ArrayList<BuildCache.StepCacheEvent>(cacheEvents));
    }

    public static PcResult ok(File apk, long millis) {
        return new PcResult(true, "Success", apk, millis, "", "", null, null);
    }

    public static PcResult fail(String message, long millis) {
        return new PcResult(false, message, null, millis, "", "", null, null);
    }

    public PcResult withNotes(String n) {
        return new PcResult(success, message, apk, millis, n, cacheSummary, cacheBinDir, cacheEvents);
    }

    public PcResult withCacheStats(String summary, File binDir, List<BuildCache.StepCacheEvent> events) {
        return new PcResult(success, message, apk, millis, notes, summary, binDir, events);
    }
}
