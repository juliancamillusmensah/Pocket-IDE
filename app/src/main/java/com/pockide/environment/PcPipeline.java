package com.pockide.environment;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Runs the full on-device Java + Kotlin Android build pipeline and reports each step to the build sheet. */
final class PcPipeline {
    private PcPipeline() {}

    /** The build sheet implements this (see GitHubBuild.startLocal). */
    interface Events {
        void onStepStart(String name);
        void onStepEnd(boolean ok, String detail);
        void onNote(String note);
        boolean isCancelled();
    }

    static PcResult run(PcProject project, PcToolchain tools, PcLog log, Events ev) {
        return run(null, null, project, tools, log, ev);
    }

    static PcResult run(Context ctx, BuildToolsManager manager, PcProject project, PcToolchain tools, PcLog log, Events ev) {
        long start = System.currentTimeMillis();
        boolean inStep = false;
        try {
            if (project.workDir == null) throw new PcException("Work folder not set");

            ev.onStepStart("Prepare tools");
            inStep = true;
            tools.prepare(log);
            if (project.useAndroidx) {
                File dir = tools.androidxDir();
                if (dir == null) {
                    throw new PcException("This project uses AndroidX but assets/toolchain/androidx-core.zip is missing.");
                }
                for (PcLib lib : PcLib.scan(dir)) {
                    if (project.excludedBuiltIns.contains(lib.name)) continue;
                    if (!has(project, lib)) project.libraries.add(lib);
                }
            }

            // Detect Kotlin sources and attach Kotlin runtime libraries without duplicate stdlib copies.
            boolean hasKotlin = hasSources(project, ".kt");
            if (hasKotlin) {
                File stdlib = manager != null ? manager.installedFile("kotlin-stdlib") : null;
                if (stdlib == null) stdlib = PcKotlinc.findBundledJar(tools.androidxDir(), "kotlin-stdlib-");
                if (stdlib != null) {
                    project.libraries.removeIf(x -> x.name.startsWith("kotlin-stdlib"));
                    project.libraries.add(PcLib.fromJar("kotlin-stdlib", stdlib));
                }
                File reflect = manager != null ? manager.installedFile("kotlin-reflect") : null;
                if (reflect != null && !hasPrefix(project, "kotlin-reflect")) {
                    project.libraries.add(PcLib.fromJar("kotlin-reflect", reflect));
                }
            }
            ev.onStepEnd(true, hasKotlin ? "Java + Kotlin ready" : "Java ready");
            inStep = false;

            PcCtx c = new PcCtx(project, tools, log);
            if (!c.binDir.exists()) c.binDir.mkdirs();

            File aidlBin = manager == null ? null : manager.installedFile("aidl");
            File fwAidl = manager == null ? null : manager.installedFile("framework-aidl");

            List<PcStep> steps = new ArrayList<PcStep>();
            steps.add(new PcAapt2());
            if (hasAidl(project)) steps.add(new PcAidl(aidlBin, fwAidl));
            if (hasKotlin) steps.add(new PcKotlinc(ctx, manager));
            steps.add(new PcEcj());
            steps.add(new PcD8());
            steps.add(new PcPackage());
            steps.add(new PcSign());
            steps.add(new PcVerify());

            for (PcStep s : steps) {
                if (ev.isCancelled()) throw new PcException("Stopped.");
                ev.onStepStart(s.name());
                inStep = true;
                long stepStart = System.currentTimeMillis();
                s.run(c);
                long stepMs = System.currentTimeMillis() - stepStart;
                boolean hit = c.cachedStepHit;
                boolean cacheable = isCacheableStep(s);
                if (cacheable) {
                    c.cacheEvents.add(new BuildCache.StepCacheEvent(
                            s.name(), hit, stepMs, hit ? "Cached (unchanged)" : "Rebuilt"));
                }
                ev.onStepEnd(true, hit ? "Cached (unchanged)" : null);
                c.cachedStepHit = false;
                inStep = false;
            }
            String cacheSummary = BuildCache.formatSummary(c.cacheEvents, c.binDir);
            return PcResult.ok(c.signedApk, System.currentTimeMillis() - start)
                    .withNotes(project.notes())
                    .withCacheStats(cacheSummary, c.binDir, c.cacheEvents);
        } catch (PcException e) {
            if (inStep) ev.onStepEnd(false, firstLine(e.getMessage()));
            return PcResult.fail(String.valueOf(e.getMessage()), System.currentTimeMillis() - start).withNotes(project.notes());
        } catch (Throwable t) {
            if (inStep) ev.onStepEnd(false, firstLine(String.valueOf(t)));
            return PcResult.fail("Unexpected error: " + t, System.currentTimeMillis() - start).withNotes(project.notes());
        }
    }

    private static boolean isCacheableStep(PcStep s) {
        return s instanceof PcAapt2 || s instanceof PcKotlinc || s instanceof PcEcj || s instanceof PcD8;
    }

    private static boolean hasSources(PcProject p, String ext) {
        for (File d : p.javaDirs) if (d != null && d.isDirectory() && !PcFs.collect(d, ext).isEmpty()) return true;
        for (File d : p.kotlinDirs) if (d != null && d.isDirectory() && !PcFs.collect(d, ext).isEmpty()) return true;
        return false;
    }

    private static boolean hasAidl(PcProject p) {
        for (File d : p.aidlDirs) if (d != null && d.isDirectory() && !PcFs.collect(d, ".aidl").isEmpty()) return true;
        return false;
    }

    private static boolean has(PcProject p, PcLib l) {
        for (PcLib x : p.libraries) if (x.name.equals(l.name)) return true;
        return false;
    }

    private static boolean hasPrefix(PcProject p, String prefix) {
        for (PcLib x : p.libraries) if (x.name.startsWith(prefix)) return true;
        return false;
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        int i = s.indexOf('\n');
        String f = i < 0 ? s : s.substring(0, i);
        return f.length() > 140 ? f.substring(0, 140) + "…" : f;
    }
}
