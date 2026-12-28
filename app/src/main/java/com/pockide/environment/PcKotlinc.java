package com.pockide.environment;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import dalvik.system.DexClassLoader;

/**
 * Real on-device Kotlin compilation step invoking K2JVMCompiler.
 *
 * Because Android ART executes DEX rather than raw JVM .class JARs, the installed
 * Kotlin compiler JARs are converted once with the bundled D8 compiler into a read-only
 * cached DEX archive under AndroidBuildTools/cache/extracted/, then loaded via DexClassLoader.
 */
final class PcKotlinc implements PcStep {
	private final Context ctx;
	private final BuildToolsManager manager;

	PcKotlinc(Context ctx, BuildToolsManager manager) {
		this.ctx = ctx == null ? null : ctx.getApplicationContext();
		this.manager = manager;
	}

	@Override
	public String name() {
		return "Compile Kotlin";
	}

	@Override
	public void run(PcCtx c) throws PcException {
		PcProject p = c.project;
		List<File> ktFiles = collectSources(p, ".kt");
		if (ktFiles.isEmpty()) return; // Java-only project: skip silently

		if (manager == null || !manager.isKotlinReady()) {
			StringBuilder missing = new StringBuilder();
			if (manager != null) {
				for (BuildToolComponent mc : manager.missingKotlinComponents()) {
					missing.append("\n- ").append(mc.name).append(" (").append(BuildToolsPaths.formatBytes(mc.approxBytes)).append(")");
				}
			}
			throw new PcException("Found " + ktFiles.size() + " Kotlin file(s), but the Kotlin Compiler is not installed yet."
					+ missing
					+ "\n\nOpen Build Tools Manager → Kotlin Compiler to download or import it.");
		}

		PcFs.reset(c.kotlinClassesDir);
		File composePlugin = null;
		if (p.composeEnabled) {
			composePlugin = manager.installedFile("kotlin-compose-compiler");
			if (composePlugin == null) {
				BuildToolComponent compMeta = BuildToolsManager.find("kotlin-compose-compiler");
				String sizeHint = compMeta != null ? " (" + BuildToolsPaths.formatBytes(compMeta.approxBytes) + ")" : "";
				throw new PcException("This project uses Jetpack Compose, but the Jetpack Compose Compiler Plugin" + sizeHint
						+ " is not installed yet.\n\nOpen Build Tools Manager → Kotlin Compiler → Jetpack Compose Compiler Plugin to download or import it, or use GitHub Actions build.");
			}
		}

		List<File> compilerJars = new ArrayList<File>(manager.kotlinCompilerJars(composePlugin != null));
		if (manager.installedFile("kotlin-stdlib") == null) {
			File bStd = findBundledJar(c.toolchain.androidxDir(), "kotlin-stdlib-");
			if (bStd != null) compilerJars.add(bStd);
		}
		if (manager.installedFile("jetbrains-annotations") == null) {
			File bAnn = findBundledJar(c.toolchain.androidxDir(), "annotations-");
			if (bAnn != null) compilerJars.add(bAnn);
		}
		File dexArchive = prepareCompilerDex(c, compilerJars, composePlugin != null);

		// Build classpath: android.jar + project libraries + kotlin-stdlib (+ optional reflect)
		StringBuilder cp = new StringBuilder(c.toolchain.androidJar().getAbsolutePath());
		for (PcLib lib : p.libraries) {
			for (File jar : lib.allJars()) cp.append(File.pathSeparator).append(jar.getAbsolutePath());
		}
		File stdlib = manager.installedFile("kotlin-stdlib");
		if (stdlib == null) stdlib = findBundledJar(c.toolchain.androidxDir(), "kotlin-stdlib-");
		if (stdlib != null) cp.append(File.pathSeparator).append(stdlib.getAbsolutePath());
		File reflect = manager.installedFile("kotlin-reflect");
		if (reflect != null) cp.append(File.pathSeparator).append(reflect.getAbsolutePath());

		// Pass .java files as well so Kotlin resolves Java and R.java cross-references natively.
		List<File> javaFiles = collectSources(p, ".java");
		if (c.genDir.isDirectory()) PcFs.collect(c.genDir, ".java", javaFiles);
		if (c.aidlGenDir.isDirectory()) PcFs.collect(c.aidlGenDir, ".java", javaFiles);

		List<String> args = buildArgs(p, c.kotlinClassesDir, cp.toString(), ktFiles, javaFiles, composePlugin);

		c.log.progress("kotlinc > Compiling " + ktFiles.size() + " Kotlin file(s)"
				+ (composePlugin != null ? " with Compose compiler" : ""));
		ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
		PrintStream errStream = new PrintStream(errBuf);
		int exitCode;
		try {
			File optDir = new File(c.binDir, "kotlinc-opt");
			optDir.mkdirs();
			// Ensure Android 14+ read-only dex requirement is satisfied
			dexArchive.setReadOnly();
			ClassLoader cl = new DexClassLoader(
					dexArchive.getAbsolutePath(),
					optDir.getAbsolutePath(),
					null,
					PcKotlinc.class.getClassLoader());
			Class<?> compilerCls = cl.loadClass("org.jetbrains.kotlin.cli.jvm.K2JVMCompiler");
			Object compiler = compilerCls.getDeclaredConstructor().newInstance();
			Method exec = compilerCls.getMethod("exec", PrintStream.class, String[].class);
			Object res = exec.invoke(compiler, errStream, args.toArray(new String[0]));
			exitCode = parseExitCode(res);
		} catch (OutOfMemoryError oom) {
			throw new PcException("Kotlin compiler ran out of memory on this device. Close background apps, reduce source size, or use GitHub Actions build.");
		} catch (Throwable t) {
			errStream.flush();
			String detail = new String(errBuf.toByteArray(), StandardCharsets.UTF_8).trim();
			throw new PcException("Kotlin compiler failed: " + PcRef.describe(PcRef.root(t))
					+ (detail.length() > 0 ? "\n" + detail : ""), t);
		}
		errStream.flush();
		String output = new String(errBuf.toByteArray(), StandardCharsets.UTF_8).trim();
		if (exitCode != 0) {
			throw new PcException("Kotlin compilation failed (exit " + exitCode + ")\n" + output);
		}
		if (output.length() > 0) c.log.w("kotlinc", output);

		if (PcFs.collect(c.kotlinClassesDir, ".class").isEmpty()) {
			throw new PcException("kotlinc finished but produced no .class files.\n" + output);
		}
		c.log.d("kotlinc", "Compiled " + PcFs.collect(c.kotlinClassesDir, ".class").size() + " class file(s)");
	}

	static List<String> buildArgs(PcProject p, File classesDir, String classpath, List<File> ktFiles, List<File> javaFiles, File composePlugin) {
		String jvmTarget = mapJvmTarget(p.javaVersion);
		String modName = p.packageName.replaceAll("[^A-Za-z0-9_]", "_");
		List<String> args = new ArrayList<String>();
		args.add("-no-stdlib");
		args.add("-no-reflect");
		args.add("-jvm-target");
		args.add(jvmTarget);
		args.add("-module-name");
		args.add(modName);
		if (composePlugin != null) {
			args.add("-Xplugin=" + composePlugin.getAbsolutePath());
		}
		args.add("-classpath");
		args.add(classpath);
		args.add("-d");
		args.add(classesDir.getAbsolutePath());
		if (ktFiles != null) for (File kt : ktFiles) args.add(kt.getAbsolutePath());
		if (javaFiles != null) for (File jf : javaFiles) args.add(jf.getAbsolutePath());
		return args;
	}

	/** Dexes installed kotlinc JARs (plus Compose compiler plugin when active) once using bundled D8 and caches as a read-only ZIP. */
	private File prepareCompilerDex(PcCtx c, List<File> jars, boolean withCompose) throws PcException {
		File cacheDir = manager.paths.kotlincDexCacheDir(BuildToolsManager.KOTLIN_VERSION, withCompose);
		File cachedZip = new File(cacheDir, withCompose ? "kotlinc-runtime-compose.zip" : "kotlinc-runtime.zip");
		if (cachedZip.isFile() && cachedZip.length() > 1024) {
			cachedZip.setReadOnly();
			return cachedZip;
		}
		File tmpDexOut = new File(cacheDir, "dex-out");
		PcFs.reset(tmpDexOut);
		c.log.progress("Preparing Kotlin compiler for ART (first run, takes ~1 min)…");
		try {
			List<Path> inputs = new ArrayList<Path>();
			for (File j : jars) inputs.add(j.toPath());
			List<Path> libs = new ArrayList<Path>();
			libs.add(c.toolchain.androidJar().toPath());

			Class<?> cmdC = PcRef.cls("com.android.tools.r8.D8Command", "R8/D8 jar");
			Class<?> d8C = PcRef.cls("com.android.tools.r8.D8", "R8/D8 jar");
			Class<?> modeC = PcRef.cls("com.android.tools.r8.CompilationMode", "R8/D8 jar");
			Class<?> outC = PcRef.cls("com.android.tools.r8.OutputMode", "R8/D8 jar");

			Object b = PcRef.callStatic(cmdC, "builder", new Class<?>[0]);
			@SuppressWarnings({"unchecked", "rawtypes"})
			Object relMode = Enum.valueOf((Class) modeC, "RELEASE");
			@SuppressWarnings({"unchecked", "rawtypes"})
			Object dexMode = Enum.valueOf((Class) outC, "DexIndexed");
			PcRef.call(b, "setMode", new Class<?>[]{modeC}, relMode);
			PcRef.call(b, "setMinApiLevel", new Class<?>[]{int.class}, 24);
			PcRef.call(b, "setOutput", new Class<?>[]{Path.class, outC}, tmpDexOut.toPath(), dexMode);
			addPaths(b, "addLibraryFiles", libs);
			addPaths(b, "addProgramFiles", inputs);
			Object cmd = PcRef.call(b, "build", new Class<?>[0]);
			PcRef.callStatic(d8C, "run", new Class<?>[]{cmdC}, cmd);

			File[] dexes = tmpDexOut.listFiles();
			if (dexes == null || dexes.length == 0) {
				throw new PcException("D8 produced no DEX files for Kotlin compiler.");
			}
			// Package classes*.dex into a single archive for DexClassLoader
			File tmpZip = new File(cacheDir, "kotlinc-runtime.tmp");
			try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(tmpZip))) {
				for (File d : dexes) {
					if (!d.getName().endsWith(".dex")) continue;
					zos.putNextEntry(new ZipEntry(d.getName()));
					try (FileInputStream in = new FileInputStream(d)) {
						byte[] buf = new byte[16 * 1024];
						int n;
						while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
					}
					zos.closeEntry();
				}
			}
			PcFs.deleteRecursive(tmpDexOut);
			if (cachedZip.exists()) cachedZip.delete();
			if (!tmpZip.renameTo(cachedZip)) throw new PcException("Cannot finalize Kotlin compiler DEX cache.");
			cachedZip.setReadOnly();
			return cachedZip;
		} catch (OutOfMemoryError oom) {
			PcFs.deleteRecursive(tmpDexOut);
			throw new PcException("Device ran out of memory while preparing the Kotlin compiler DEX cache. Use GitHub Actions cloud build for Kotlin on low-RAM devices.");
		} catch (PcException e) {
			PcFs.deleteRecursive(tmpDexOut);
			throw e;
		} catch (Throwable t) {
			PcFs.deleteRecursive(tmpDexOut);
			throw new PcException("Failed to prepare Kotlin compiler for Android: " + PcRef.describe(PcRef.root(t)), t);
		}
	}

	private static List<File> collectSources(PcProject p, String ext) {
		ArrayList<File> out = new ArrayList<File>();
		for (File d : p.javaDirs) if (d != null && d.isDirectory()) PcFs.collect(d, ext, out);
		for (File d : p.kotlinDirs) if (d != null && d.isDirectory()) PcFs.collect(d, ext, out);
		return out;
	}

	private static String mapJvmTarget(String javaVer) {
		if (javaVer == null) return "1.8";
		String v = javaVer.trim();
		if (v.equals("17") || v.equals("11") || v.equals("1.8")) return v;
		return "1.8";
	}

	private static int parseExitCode(Object exitCodeEnum) {
		if (exitCodeEnum == null) return 1;
		try {
			return (Integer) exitCodeEnum.getClass().getMethod("getCode").invoke(exitCodeEnum);
		} catch (Throwable t) {
			String s = String.valueOf(exitCodeEnum);
			return "OK".equals(s) ? 0 : 1;
		}
	}

	/** Locates a bundled classes.jar (handling both flat and nested dir layouts inside androidx-core.zip). */
	static File findBundledJar(File androidxDir, String prefix) {
		if (androidxDir == null || !androidxDir.isDirectory()) return null;
		File[] kids = androidxDir.listFiles();
		if (kids == null) return null;
		for (File k : kids) {
			if (!k.isDirectory() || !k.getName().startsWith(prefix)) continue;
			File flat = new File(k, "classes.jar");
			if (flat.isFile()) return flat;
			File nested = new File(new File(k, k.getName()), "classes.jar");
			if (nested.isFile()) return nested;
		}
		return null;
	}

	private static void addPaths(Object b, String method, List<Path> paths) throws PcException {
		try {
			b.getClass().getMethod(method, Collection.class);
			PcRef.call(b, method, new Class<?>[]{Collection.class}, paths);
			return;
		} catch (NoSuchMethodException ignored) {
		}
		PcRef.call(b, method, new Class<?>[]{Path[].class}, (Object) paths.toArray(new Path[0]));
	}
}
