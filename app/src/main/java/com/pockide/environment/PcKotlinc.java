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

		ktFiles = dedupeFiles(ktFiles);
		javaFiles = dedupeFiles(javaFiles);

		List<String> args = buildArgs(p, c.kotlinClassesDir, cp.toString(), ktFiles, javaFiles, composePlugin);

		c.log.progress("kotlinc > Compiling " + ktFiles.size() + " Kotlin file(s)"
				+ (composePlugin != null ? " with Compose compiler" : ""));
		ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
		PrintStream errStream = new PrintStream(errBuf);
		String prevTmp = System.getProperty("java.io.tmpdir");
		String prevColors = System.getProperty("kotlin.colors.enabled");
		String prevHeadless = System.getProperty("java.awt.headless");
		int exitCode;
		try {
			File optDir = new File(c.binDir, "kotlinc-opt");
			optDir.mkdirs();
			File tmpWork = new File(c.binDir, "kotlinc-tmp");
			tmpWork.mkdirs();
			System.setProperty("java.io.tmpdir", tmpWork.getAbsolutePath());
			System.setProperty("kotlin.colors.enabled", "false");
			System.setProperty("idea.use.native.fs.for.win", "false");
			System.setProperty("java.awt.headless", "true");
			// Ensure Android 14+ read-only dex requirement is satisfied
			dexArchive.setWritable(false, false);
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
		} catch (SecurityException se) {
			throw new PcException("Android blocked loading the cached Kotlin compiler DEX (" + se.getMessage()
					+ "). Clear Build Tools cache and retry, or use GitHub Actions build.", se);
		} catch (LinkageError le) {
			errStream.flush();
			String detail = new String(errBuf.toByteArray(), StandardCharsets.UTF_8).trim();
			throw new PcException("Kotlin compiler hit an incompatible JVM API on Android ART: " + PcRef.describe(PcRef.root(le))
					+ "\n\nTry clearing Build Tools cache or use GitHub Actions cloud build."
					+ (detail.length() > 0 ? "\n" + detail : ""), le);
		} catch (Throwable t) {
			errStream.flush();
			String detail = new String(errBuf.toByteArray(), StandardCharsets.UTF_8).trim();
			throw new PcException("Kotlin compiler failed: " + PcRef.describe(PcRef.root(t))
					+ (detail.length() > 0 ? "\n" + detail : ""), t);
		} finally {
			restoreProp("java.io.tmpdir", prevTmp);
			restoreProp("kotlin.colors.enabled", prevColors);
			restoreProp("java.awt.headless", prevHeadless);
		}
		errStream.flush();
		String output = new String(errBuf.toByteArray(), StandardCharsets.UTF_8).trim();
		if (exitCode != 0) {
			String hint = "";
			if (output.contains("plugin") || output.contains("URLClassLoader") || output.contains("ClassFormatError")) {
				hint = "\n\nHint: Compose/compiler plugins using JVM bytecode may need GitHub Actions cloud build on this Android version.";
			} else if (output.contains("java.home") || output.contains("No JDK")) {
				hint = "\n\nHint: On-device Kotlin uses android.jar without a desktop JDK.";
			}
			throw new PcException("Kotlin compilation failed (exit " + exitCode + ")\n" + output + hint);
		}
		if (output.length() > 0) c.log.w("kotlinc", output);

		List<File> produced = PcFs.collect(c.kotlinClassesDir, ".class");
		if (produced.isEmpty()) {
			throw new PcException("kotlinc finished but produced no .class files.\n" + output);
		}
		c.log.d("kotlinc", "Compiled " + produced.size() + " class file(s)");
	}

	static List<String> buildArgs(PcProject p, File classesDir, String classpath, List<File> ktFiles, List<File> javaFiles, File composePlugin) {
		String jvmTarget = mapJvmTarget(p.javaVersion);
		String modName = p.packageName.replaceAll("[^A-Za-z0-9_]", "_");
		if (modName.length() == 0) modName = "app_module";
		List<String> args = new ArrayList<String>();
		args.add("-no-stdlib");
		args.add("-no-reflect");
		args.add("-no-jdk");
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

	static String computeCacheStamp(List<File> jars, boolean withCompose) {
		StringBuilder sb = new StringBuilder();
		sb.append("v2|kotlin=").append(BuildToolsManager.KOTLIN_VERSION)
				.append("|compose=").append(withCompose);
		if (jars != null) {
			for (File j : jars) {
				if (j == null) continue;
				sb.append('|').append(j.getName()).append(':').append(j.length()).append(':').append(j.lastModified());
			}
		}
		return sb.toString();
	}

	/**
	 * Merges compiler JARs into a single deduplicated JAR so D8 never crashes on shaded duplicate classes
	 * (e.g., trove4j or annotations already embedded inside kotlin-compiler-embeddable.jar).
	 * Also preserves META-INF/services entries (merging duplicate service files line-by-line) and compiler resources.
	 */
	static java.util.Map<String, byte[]> mergeCompilerJars(List<File> jars, File outJar) throws java.io.IOException {
		java.util.HashSet<String> seenClasses = new java.util.HashSet<String>();
		java.util.LinkedHashMap<String, java.util.LinkedHashSet<String>> services = new java.util.LinkedHashMap<String, java.util.LinkedHashSet<String>>();
		java.util.LinkedHashMap<String, byte[]> resources = new java.util.LinkedHashMap<String, byte[]>();
		byte[] buf = new byte[16 * 1024];

		try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outJar))) {
			for (File jar : jars) {
				if (jar == null || !jar.isFile()) continue;
				try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(jar)) {
					java.util.Enumeration<? extends ZipEntry> en = zf.entries();
					while (en.hasMoreElements()) {
						ZipEntry ze = en.nextElement();
						if (ze.isDirectory()) continue;
						String name = ze.getName();
						if (name.startsWith("META-INF/MANIFEST.MF") || name.endsWith(".SF") || name.endsWith(".RSA") || name.endsWith(".DSA")) {
							continue;
						}
						if (name.endsWith(".class")) {
							if (!seenClasses.add(name)) continue;
							zos.putNextEntry(new ZipEntry(name));
							try (java.io.InputStream in = zf.getInputStream(ze)) {
								int n;
								while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
							}
							zos.closeEntry();
						} else if (name.startsWith("META-INF/services/")) {
							ByteArrayOutputStream baos = new ByteArrayOutputStream();
							try (java.io.InputStream in = zf.getInputStream(ze)) {
								int n;
								while ((n = in.read(buf)) > 0) baos.write(buf, 0, n);
							}
							java.util.LinkedHashSet<String> lines = services.get(name);
							if (lines == null) {
								lines = new java.util.LinkedHashSet<String>();
								services.put(name, lines);
							}
							for (String line : new String(baos.toByteArray(), StandardCharsets.UTF_8).split("\\r?\\n")) {
								String t = line.trim();
								if (t.length() > 0 && !t.startsWith("#")) lines.add(t);
							}
						} else if (shouldKeepResource(name) && !resources.containsKey(name)) {
							ByteArrayOutputStream baos = new ByteArrayOutputStream();
							try (java.io.InputStream in = zf.getInputStream(ze)) {
								int n;
								while ((n = in.read(buf)) > 0) baos.write(buf, 0, n);
							}
							resources.put(name, baos.toByteArray());
						}
					}
				}
			}
		}

		for (java.util.Map.Entry<String, java.util.LinkedHashSet<String>> e : services.entrySet()) {
			StringBuilder sb = new StringBuilder();
			for (String l : e.getValue()) sb.append(l).append('\n');
			resources.put(e.getKey(), sb.toString().getBytes(StandardCharsets.UTF_8));
		}
		return resources;
	}

	private static boolean shouldKeepResource(String name) {
		return name.endsWith(".properties")
				|| name.endsWith(".kotlin_module")
				|| name.endsWith(".kotlin_builtins")
				|| name.startsWith("messages/")
				|| name.startsWith("META-INF/extensions/")
				|| name.startsWith("META-INF/compiler.");
	}

	/** Dexes installed kotlinc JARs (plus Compose compiler plugin when active) once using bundled D8 and caches as a read-only ZIP. */
	private File prepareCompilerDex(PcCtx c, List<File> jars, boolean withCompose) throws PcException {
		File cacheDir = manager.paths.kotlincDexCacheDir(BuildToolsManager.KOTLIN_VERSION, withCompose);
		File cachedZip = new File(cacheDir, withCompose ? "kotlinc-runtime-compose.zip" : "kotlinc-runtime.zip");
		File stampFile = new File(cacheDir, "cache.stamp");
		String expectedStamp = computeCacheStamp(jars, withCompose);
		if (cachedZip.isFile() && cachedZip.length() > 1024 && stampFile.isFile()) {
			String existingStamp = Fs.read(stampFile).trim();
			if (expectedStamp.equals(existingStamp)) {
				cachedZip.setWritable(false, false);
				cachedZip.setReadOnly();
				return cachedZip;
			}
		}
		File tmpDexOut = new File(cacheDir, "dex-out");
		File mergedJar = new File(cacheDir, "kotlinc-merged.jar");
		PcFs.reset(tmpDexOut);
		if (mergedJar.exists()) mergedJar.delete();
		c.log.progress("Preparing Kotlin compiler for ART (first run, takes ~1 min)…");
		try {
			java.util.Map<String, byte[]> resources = mergeCompilerJars(jars, mergedJar);
			List<Path> inputs = new ArrayList<Path>();
			inputs.add(mergedJar.toPath());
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
			// Package classes*.dex + META-INF/services + compiler resources into a single archive for DexClassLoader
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
				for (java.util.Map.Entry<String, byte[]> res : resources.entrySet()) {
					zos.putNextEntry(new ZipEntry(res.getKey()));
					zos.write(res.getValue());
					zos.closeEntry();
				}
			}
			PcFs.deleteRecursive(tmpDexOut);
			mergedJar.delete();
			if (cachedZip.exists()) {
				cachedZip.setWritable(true, false);
				cachedZip.delete();
			}
			if (!tmpZip.renameTo(cachedZip)) throw new PcException("Cannot finalize Kotlin compiler DEX cache.");
			Fs.write(stampFile, expectedStamp);
			cachedZip.setWritable(false, false);
			cachedZip.setReadOnly();
			return cachedZip;
		} catch (OutOfMemoryError oom) {
			PcFs.deleteRecursive(tmpDexOut);
			mergedJar.delete();
			throw new PcException("Device ran out of memory while preparing the Kotlin compiler DEX cache. Use GitHub Actions cloud build for Kotlin on low-RAM devices.");
		} catch (PcException e) {
			PcFs.deleteRecursive(tmpDexOut);
			mergedJar.delete();
			throw e;
		} catch (Throwable t) {
			PcFs.deleteRecursive(tmpDexOut);
			mergedJar.delete();
			throw new PcException("Failed to prepare Kotlin compiler for Android: " + PcRef.describe(PcRef.root(t)), t);
		}
	}

	private static void restoreProp(String key, String prev) {
		if (prev == null) System.clearProperty(key);
		else System.setProperty(key, prev);
	}

	private static List<File> dedupeFiles(List<File> files) {
		java.util.LinkedHashMap<String, File> map = new java.util.LinkedHashMap<String, File>();
		for (File f : files) {
			if (f == null) continue;
			String key;
			try { key = f.getCanonicalPath(); } catch (Exception e) { key = f.getAbsolutePath(); }
			if (!map.containsKey(key)) map.put(key, f);
		}
		return new ArrayList<File>(map.values());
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
