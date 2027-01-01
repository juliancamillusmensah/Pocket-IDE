package com.pockide.environment;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * On-device build for the Gradle-layout projects PocketSyntax creates
 * (app/src/main/{AndroidManifest.xml,java,res,assets} + app/build.gradle).
 * The GitHub build stays as the second option; both draw in the same build sheet.
 */
final class PcLocalBuild {
    private PcLocalBuild() {}

    /** True when the tools this build needs are packed into the app. */
    static boolean available(Context c) {
        return missing(c).length() == 0;
    }

    /** Human readable list of what is not packed into the app yet; empty when everything is there. */
    static String missing(Context c) {
        StringBuilder sb = new StringBuilder();
        File so = new File(c.getApplicationInfo().nativeLibraryDir, "libaapt2.so");
        if (!so.isFile()) sb.append("libaapt2.so (jniLibs, with extractNativeLibs on)\n");
        if (!hasAsset(c, "toolchain/android.jar.zip")) sb.append("assets/toolchain/android.jar.zip\n");
        if (!hasAsset(c, "toolchain/signing.zip")) sb.append("assets/toolchain/signing.zip\n");
        if (!hasClass("org.eclipse.jdt.internal.compiler.batch.Main")) sb.append("ECJ jar\n");
        if (!hasClass("com.android.tools.r8.D8")) sb.append("R8/D8 jar\n");
        if (!hasClass("com.android.apksig.ApkSigner")) sb.append("apksigner jar\n");
        return sb.toString().trim();
    }

    static PcResult run(Context ctx, File projectDir, final PcPipeline.Events ev) {
        long t0 = System.currentTimeMillis();
        try {
            File app = new File(projectDir, "app");
            File main = new File(app, "src/main");
            File manifest = new File(main, "AndroidManifest.xml");
            if (!manifest.isFile()) return PcResult.fail("app/src/main/AndroidManifest.xml not found", 0);

            String gradle = read(new File(app, "build.gradle"));
            if (gradle.length() == 0) gradle = read(new File(app, "build.gradle.kts"));

            PcProject p = new PcProject();
            String pkg = find(gradle, "(?:namespace|applicationId)\\s*=?\\s*['\"]([^'\"]+)['\"]", null);
            if (pkg == null) pkg = find(read(manifest), "package\\s*=\\s*\"([^\"]+)\"", null);
            if (pkg == null) return PcResult.fail("Package name not found in app/build.gradle (namespace)", 0);
            p.packageName = pkg;
            p.minSdk = Math.max(21, num(gradle, "minSdk(?:Version)?\\s*=?\\s*(\\d+)", 21));
            p.targetSdk = num(gradle, "targetSdk(?:Version)?\\s*=?\\s*(\\d+)", 33);
            p.versionCode = num(gradle, "versionCode\\s*=?\\s*(\\d+)", 1);
            p.versionName = find(gradle, "versionName\\s*=?\\s*['\"]([^'\"]+)['\"]", "1.0");
            String jvmPref = VPrefs.getKotlinJvmTarget(ctx);
            p.javaVersion = ("1.8".equals(jvmPref) || "11".equals(jvmPref) || "17".equals(jvmPref))
                    ? jvmPref : parseJavaVersion(gradle);

            File work = new File(ctx.getCacheDir(), "localbuild/" + safe(projectDir.getName()));
            work.mkdirs();
            p.workDir = work;

            // aapt2 needs the package attribute; Gradle projects keep it in build.gradle instead.
            String mf = read(manifest);
            if (!mf.contains("package=")) mf = mf.replaceFirst("<manifest", "<manifest package=\"" + pkg + "\"");
            File patched = new File(work, "AndroidManifest.xml");
            writeText(patched, mf);
            p.manifest = patched;

            File javaDir = new File(main, "java");
            if (javaDir.isDirectory()) p.javaDirs.add(javaDir);
            File kotlinDir = new File(main, "kotlin");
            if (kotlinDir.isDirectory()) p.kotlinDirs.add(kotlinDir);
            File aidlDir = new File(main, "aidl");
            if (aidlDir.isDirectory()) p.aidlDirs.add(aidlDir);
            File res = new File(main, "res");
            if (res.isDirectory()) p.resDirs.add(res);
            File assets = new File(main, "assets");
            if (assets.isDirectory()) p.assetsDir = assets;
            p.useAndroidx = gradle.contains("androidx") || gradle.contains("com.google.android.material")
                    || usesSupportThemes(res);
            p.composeEnabled = isComposeGradle(gradle);
            ReleaseConfig relCfg = ReleaseConfig.load(ctx);
            p.releaseConfig = relCfg;
            p.minifyEnabled = relCfg.minifyEnabled;
            File pg = new File(app, "proguard-rules.pro");
            if (pg.isFile()) p.proguardFile = pg;

            // Resolve declared Maven dependencies before compilation (Maven Central, Google Maven, JitPack).
            boolean hasMaven = PcMavenResolver.hasDependencies(projectDir);
            if (hasMaven) {
                ev.onStepStart("Resolve dependencies");
                try {
                    int count = PcMavenResolver.resolve(projectDir, work, p, new PcLog() {
                        @Override public void d(String tag, String m) { Log.d("PcBuild", tag + ": " + m); }
                        @Override public void w(String tag, String m) { Log.w("PcBuild", tag + ": " + m); }
                        @Override public void e(String tag, String m) { Log.e("PcBuild", tag + ": " + m); }
                        @Override public void progress(String m) { ev.onNote(m); }
                    });
                    ev.onStepEnd(true, count + " downloaded or cached");
                } catch (Throwable dependencyError) {
                    String msg = String.valueOf(dependencyError.getMessage());
                    ev.onStepEnd(false, msg.length() > 140 ? msg.substring(0, 140) : msg);
                    return PcResult.fail("Dependency resolution failed: " + msg, System.currentTimeMillis() - t0).withNotes(p.notes());
                }
            } else {
                for (String n : PcMavenResolver.declarationNotices(projectDir)) p.note(n);
            }

            PcLog log = new PcLog() {
                @Override public void d(String tag, String m) { Log.d("PcBuild", tag + ": " + m); }
                @Override public void w(String tag, String m) { Log.w("PcBuild", tag + ": " + m); }
                @Override public void e(String tag, String m) { Log.e("PcBuild", tag + ": " + m); }
                @Override public void progress(String m) { ev.onNote(m); }
            };

            BuildToolsManager manager = new BuildToolsManager(ctx);
            PcResult r = PcPipeline.run(ctx, manager, p, new PcBundledTools(ctx), log, ev);
            if (!r.success) return r;

            String suffix = relCfg.releaseMode ? "-release.apk" : "-debug.apk";
            File out = new File(work, safe(pkg) + suffix);
            out.delete();
            try (InputStream in = new FileInputStream(r.apk)) { PcFs.copy(in, out); }
            File saved = ApkVault.saveBuiltApk(ctx, out);
            ApkVault.clearLastBuildLog(ctx);
            return PcResult.ok(saved, System.currentTimeMillis() - t0)
                    .withNotes(r.notes)
                    .withCacheStats(r.cacheSummary, r.cacheBinDir, r.cacheEvents);
        } catch (Throwable t) {
            String msg = "Unexpected error: " + t;
            ApkVault.saveBuildLog(ctx, msg);
            return PcResult.fail(msg, System.currentTimeMillis() - t0);
        }
    }

    // ---- small helpers ------------------------------------------------------

    static boolean isComposeGradle(String gradle) {
        if (gradle == null || gradle.isEmpty()) return false;
        return gradle.contains("org.jetbrains.kotlin.plugin.compose")
                || Pattern.compile("\\bcompose\\s*=?\\s*true\\b").matcher(gradle).find();
    }

    static String parseJavaVersion(String gradle) {
        if (gradle == null || gradle.isEmpty()) return "1.8";
        String jvm = find(gradle, "jvmTarget\\s*=?\\s*['\"]([^'\"]+)['\"]", null);
        if (jvm != null) {
            if (jvm.contains("17")) return "17";
            if (jvm.contains("11")) return "11";
            if (jvm.contains("1.8") || jvm.equals("8")) return "1.8";
        }
        String src = find(gradle, "sourceCompatibility\\s*=?\\s*(?:JavaVersion\\.VERSION_)?([0-9_]+)", null);
        if (src != null) {
            if (src.equals("17")) return "17";
            if (src.equals("11")) return "11";
            if (src.equals("1_8") || src.equals("8")) return "1.8";
        }
        return "1.8";
    }

    private static boolean usesSupportThemes(File res) {
        if (res == null || !res.isDirectory()) return false;
        for (File f : PcFs.collect(res, ".xml")) {
            String n = f.getParentFile().getName();
            if (!n.startsWith("values")) continue;
            String s = read(f);
            if (s.contains("Theme.AppCompat") || s.contains("Theme.MaterialComponents") || s.contains("Theme.Material3")) return true;
        }
        return false;
    }

    private static boolean hasAsset(Context c, String name) {
        try (InputStream in = c.getAssets().open(name)) { return true; } catch (Throwable t) { return false; }
    }

    private static boolean hasClass(String n) {
        try { Class.forName(n); return true; } catch (Throwable t) { return false; }
    }

    private static String read(File f) {
        if (f == null || !f.isFile()) return "";
        try (InputStream in = new FileInputStream(f)) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }

    private static void writeText(File f, String s) throws java.io.IOException {
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { o.write(s.getBytes(StandardCharsets.UTF_8)); }
    }

    private static String find(String s, String regex, String def) {
        Matcher m = Pattern.compile(regex).matcher(s);
        return m.find() ? m.group(1) : def;
    }

    private static int num(String s, String regex, int def) {
        String v = find(s, regex, null);
        try { return v == null ? def : Integer.parseInt(v); } catch (Exception e) { return def; }
    }

    private static String safe(String s) {
        return s.replaceAll("[^A-Za-z0-9._-]", "_");
    }
}
