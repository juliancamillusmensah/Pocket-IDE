package com.pockide.environment;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

final class PcCtx {
    public final PcProject project;
    public final PcToolchain toolchain;
    public final PcLog log;

    public final File binDir;
    public final File genDir;
    public final File aidlGenDir;
    public final File classesDir;
    public final File kotlinClassesDir;
    public final File dexDir;
    public final File compiledResDir;
    public final File resApk;        // aapt2 link output
    public final File unsignedApk;
    public final File signedApk;
    boolean cachedStepHit;
    final List<BuildCache.StepCacheEvent> cacheEvents = new ArrayList<BuildCache.StepCacheEvent>();

    public PcCtx(PcProject p, PcToolchain t, PcLog log) {
        this.project = p; this.toolchain = t; this.log = log;
        binDir = new File(p.workDir, "bin");
        genDir = new File(p.workDir, "gen");
        aidlGenDir = new File(p.workDir, "aidl-gen");
        classesDir = new File(binDir, "classes");
        kotlinClassesDir = new File(binDir, "kotlin-classes");
        dexDir = new File(binDir, "dex");
        compiledResDir = new File(binDir, "compiled");
        resApk = new File(binDir, "generated.apk.res");
        unsignedApk = new File(binDir, "unsigned.apk");
        signedApk = new File(binDir, "app-signed.apk");
    }
}
