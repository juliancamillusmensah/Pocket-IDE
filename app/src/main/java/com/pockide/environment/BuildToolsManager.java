package com.pockide.environment;

import android.content.Context;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Built-in Build Tools & Dependencies Manager.
 * Uses only official Maven Central and Google Maven URLs, verifies checksums,
 * supports HTTP Range pause/resume, manual package import, and offline bundle import.
 */
final class BuildToolsManager {
	static final String KOTLIN_VERSION = "2.0.21";
	private static final String MAVEN = "https://repo1.maven.org/maven2/";
	private static final String GOOGLE = "https://dl.google.com/dl/android/maven2/";

	interface ProgressListener {
		void onProgress(String componentId, long downloaded, long total, String message);
		void onStateChanged(String componentId, String state, String detail);
	}

	static final class ActiveDownload {
		final AtomicBoolean paused = new AtomicBoolean(false);
		final AtomicBoolean cancelled = new AtomicBoolean(false);
		volatile long downloaded;
		volatile long total;
		volatile String state = "Downloading";
	}

	private static final List<BuildToolComponent> CATALOG = buildCatalog();
	private static final Map<String, ActiveDownload> ACTIVE = new ConcurrentHashMap<String, ActiveDownload>();

	private final Context ctx;
	final BuildToolsPaths paths;

	BuildToolsManager(Context ctx) {
		this.ctx = ctx.getApplicationContext();
		this.paths = BuildToolsPaths.from(this.ctx);
		this.paths.ensureLayout();
	}

	static List<BuildToolComponent> catalog() {
		return CATALOG;
	}

	static BuildToolComponent find(String id) {
		for (BuildToolComponent c : CATALOG) if (c.id.equals(id)) return c;
		return null;
	}

	private static List<BuildToolComponent> buildCatalog() {
		ArrayList<BuildToolComponent> l = new ArrayList<BuildToolComponent>();

		// Android SDK Tools
		l.add(new BuildToolComponent("aapt2", "AAPT2 (Native ARM64/x86_64)", BuildToolComponent.CAT_SDK,
				"tools/aapt2", "libaapt2.so", "bundled-34", "bundled-34", "", "", 5_700_000L, false, true,
				"Replaces legacy aapt. Runs natively from nativeLibraryDir."));
		l.add(new BuildToolComponent("android-jar", "Android SDK Platform (android.jar)", BuildToolComponent.CAT_SDK,
				"sdk/platforms", "android.jar", "34", "34", "", "", 24_000_000L, false, false,
				"Bundled platform stubs for resource linking and compilation."));
		l.add(new BuildToolComponent("aidl", "AIDL Compiler (Android Binary)", BuildToolComponent.CAT_SDK,
				"tools/aidl", "aidl", "35.0.0", null, "", "", 0L, false, true,
				"Optional. Import an ARM64 Android aidl binary manually (desktop Linux binaries do not run on Android)."));
		l.add(new BuildToolComponent("framework-aidl", "Android framework.aidl", BuildToolComponent.CAT_SDK,
				"sdk/build-tools", "framework.aidl", "35.0.0", null, "", "", 0L, false, false,
				"Optional. Import framework.aidl when compiling AIDL interfaces referencing Parcelables."));

		// Java Compiler
		l.add(new BuildToolComponent("ecj", "ECJ Java Compiler", BuildToolComponent.CAT_JAVA,
				"java/compiler", "ecj.jar", "bundled", "bundled", "", "", 2_400_000L, false, false,
				"Pure-Java Eclipse batch compiler running directly inside the app process."));
		l.add(new BuildToolComponent("lambda-stubs", "Core Lambda Stubs", BuildToolComponent.CAT_JAVA,
				"java/libraries", "core-lambda-stubs.jar", "bundled", "bundled", "", "", 18_000L, false, false,
				"Enables Java 8 lambdas and method references."));

		// Kotlin Compiler (Official Maven Central)
		String kComp = MAVEN + "org/jetbrains/kotlin/kotlin-compiler-embeddable/" + KOTLIN_VERSION + "/kotlin-compiler-embeddable-" + KOTLIN_VERSION + ".jar";
		l.add(new BuildToolComponent("kotlin-compiler", "Kotlin Compiler (K2JVMCompiler)", BuildToolComponent.CAT_KOTLIN,
				"kotlin/compiler", "kotlin-compiler-embeddable.jar", KOTLIN_VERSION, null, kComp, kComp + ".sha1",
				60_000_000L, true, false,
				"Real Kotlin compiler JAR from Maven Central. Dexed on-device via D8 for ART execution."));

		String kStd = MAVEN + "org/jetbrains/kotlin/kotlin-stdlib/" + KOTLIN_VERSION + "/kotlin-stdlib-" + KOTLIN_VERSION + ".jar";
		l.add(new BuildToolComponent("kotlin-stdlib", "Kotlin Standard Library", BuildToolComponent.CAT_KOTLIN,
				"kotlin/stdlib", "kotlin-stdlib.jar", KOTLIN_VERSION, "2.0.21-core", kStd, kStd + ".sha1",
				1_750_000L, true, false,
				"Required Kotlin runtime packaged into compiled APKs."));

		String kRef = MAVEN + "org/jetbrains/kotlin/kotlin-reflect/" + KOTLIN_VERSION + "/kotlin-reflect-" + KOTLIN_VERSION + ".jar";
		l.add(new BuildToolComponent("kotlin-reflect", "Kotlin Reflection (Optional)", BuildToolComponent.CAT_KOTLIN,
				"kotlin/dependencies", "kotlin-reflect.jar", KOTLIN_VERSION, null, kRef, kRef + ".sha1",
				3_200_000L, false, false,
				"Optional runtime reflection support for Kotlin projects."));

		String kScript = MAVEN + "org/jetbrains/kotlin/kotlin-script-runtime/" + KOTLIN_VERSION + "/kotlin-script-runtime-" + KOTLIN_VERSION + ".jar";
		l.add(new BuildToolComponent("kotlin-script-runtime", "Kotlin Script Runtime", BuildToolComponent.CAT_KOTLIN,
				"kotlin/dependencies", "kotlin-script-runtime.jar", KOTLIN_VERSION, null, kScript, kScript + ".sha1",
				42_000L, true, false,
				"Runtime dependency required by K2JVMCompiler."));

		String kTrove = MAVEN + "org/jetbrains/intellij/deps/trove4j/1.0.20200330/trove4j-1.0.20200330.jar";
		l.add(new BuildToolComponent("trove4j", "IntelliJ Trove4j (Compiler Dep)", BuildToolComponent.CAT_KOTLIN,
				"kotlin/dependencies", "trove4j.jar", "1.0.20200330", null, kTrove, kTrove + ".sha1",
				680_000L, true, false,
				"Collections library required by the Kotlin compiler."));

		String kMeta = MAVEN + "org/jetbrains/kotlin/kotlin-metadata-jvm/" + KOTLIN_VERSION + "/kotlin-metadata-jvm-" + KOTLIN_VERSION + ".jar";
		l.add(new BuildToolComponent("kotlin-metadata", "Kotlin Metadata JVM", BuildToolComponent.CAT_KOTLIN,
				"kotlin/dependencies", "kotlin-metadata-jvm.jar", KOTLIN_VERSION, null, kMeta, kMeta + ".sha1",
				1_100_000L, false, false,
				"Reads and inspects @Metadata annotations in Kotlin classes."));

		String jAnn = MAVEN + "org/jetbrains/annotations/23.0.0/annotations-23.0.0.jar";
		l.add(new BuildToolComponent("jetbrains-annotations", "JetBrains Annotations", BuildToolComponent.CAT_KOTLIN,
				"kotlin/dependencies", "annotations.jar", "23.0.0", "23.0.0", jAnn, jAnn + ".sha1",
				30_000L, true, false,
				"Nullability annotations required by kotlinc."));

		String kCompose = MAVEN + "org/jetbrains/kotlin/kotlin-compose-compiler-plugin-embeddable/" + KOTLIN_VERSION + "/kotlin-compose-compiler-plugin-embeddable-" + KOTLIN_VERSION + ".jar";
		l.add(new BuildToolComponent("kotlin-compose-compiler", "Jetpack Compose Compiler Plugin", BuildToolComponent.CAT_KOTLIN,
				"kotlin/plugins", "kotlin-compose-compiler-plugin-embeddable.jar", KOTLIN_VERSION, null, kCompose, kCompose + ".sha1",
				3_600_000L, false, false,
				"Required for on-device @Composable compilation with Kotlin " + KOTLIN_VERSION + "."));

		// Android Libraries (replaces legacy Support v4, json_simple, httpcore/httpmime, zip4j 1.3.1, zipio-lib)
		l.add(new BuildToolComponent("androidx-core", "AndroidX Core + AppCompat + Material", BuildToolComponent.CAT_LIBS,
				"libraries/androidx", "androidx-core.zip", "1.16.0/1.7.0/1.14.0", "1.16.0/1.7.0/1.14.0", "", "",
				13_000_000L, false, false,
				"Replaces legacy Support Library v4. Includes RecyclerView 1.3.2 & Fragment 1.8.5."));

		String axAnn = GOOGLE + "androidx/annotation/annotation-jvm/1.9.1/annotation-jvm-1.9.1.jar";
		l.add(new BuildToolComponent("androidx-annotation", "AndroidX Annotations", BuildToolComponent.CAT_LIBS,
				"libraries/annotations", "annotation-jvm.jar", "1.9.1", "1.9.1", axAnn, axAnn + ".sha1",
				38_000L, false, false,
				"Latest AndroidX @NonNull/@Nullable/resource annotations."));

		String gson = MAVEN + "com/google/code/gson/gson/2.11.0/gson-2.11.0.jar";
		l.add(new BuildToolComponent("gson", "Gson (replaces json_simple)", BuildToolComponent.CAT_LIBS,
				"libraries/gson", "gson.jar", "2.11.0", null, gson, gson + ".sha1",
				298_000L, false, false,
				"Modern JSON serialization library replacing json_simple."));

		String okhttp = MAVEN + "com/squareup/okhttp3/okhttp/4.12.0/okhttp-4.12.0.jar";
		l.add(new BuildToolComponent("okhttp", "OkHttp 4 (replaces httpcore/httpmime)", BuildToolComponent.CAT_LIBS,
				"libraries/okhttp", "okhttp.jar", "4.12.0", null, okhttp, okhttp + ".sha1",
				790_000L, false, false,
				"Modern HTTP/2 & multipart client replacing legacy Apache httpcore/httpmime."));

		String okio = MAVEN + "com/squareup/okio/okio-jvm/3.9.1/okio-jvm-3.9.1.jar";
		l.add(new BuildToolComponent("okio", "Okio (OkHttp Dep)", BuildToolComponent.CAT_LIBS,
				"libraries/okhttp", "okio-jvm.jar", "3.9.1", null, okio, okio + ".sha1",
				360_000L, false, false,
				"I/O buffer library required by OkHttp 4."));

		String zip4j = MAVEN + "net/lingala/zip4j/zip4j/2.11.5/zip4j-2.11.5.jar";
		l.add(new BuildToolComponent("zip4j", "Zip4j 2.x (replaces Zip4j 1.3.1 & zipio)", BuildToolComponent.CAT_LIBS,
				"libraries/zip4j", "zip4j.jar", "2.11.5", null, zip4j, zip4j + ".sha1",
				240_000L, false, false,
				"Upgraded ZIP archive engine replacing Zip4j 1.3.1 and zipio-lib."));

		String slf4j = MAVEN + "org/slf4j/slf4j-api/2.0.16/slf4j-api-2.0.16.jar";
		l.add(new BuildToolComponent("slf4j", "SLF4J Logging API", BuildToolComponent.CAT_LIBS,
				"libraries/logging", "slf4j-api.jar", "2.0.16", null, slf4j, slf4j + ".sha1",
				69_000L, false, false,
				"Standard structured logging API for Java & Kotlin projects."));

		// APK Packaging & Signing
		l.add(new BuildToolComponent("r8-d8", "R8 / D8 Compiler (replaces dx)", BuildToolComponent.CAT_PACKAGING,
				"tools/d8", "r8.jar", "8.5.35", "8.5.35", "", "", 16_000_000L, false, false,
				"Bundled DEX compiler and code shrinker replacing legacy dx."));
		String apksig = GOOGLE + "com/android/tools/build/apksig/8.5.2/apksig-8.5.2.jar";
		l.add(new BuildToolComponent("apksig", "apksig (replaces zipsigner-lib)", BuildToolComponent.CAT_PACKAGING,
				"libraries/apksig", "apksig.jar", "8.5.2", "bundled", apksig, apksig + ".sha1",
				480_000L, false, false,
				"v1/v2/v3 APK signer and verifier replacing legacy zipsigner-lib."));
		l.add(new BuildToolComponent("zipalign", "ZIP Alignment (4B / 16KB)", BuildToolComponent.CAT_PACKAGING,
				"tools/zipalign", "built-in", "built-in", "built-in", "", "", 0L, false, false,
				"Built into PcPackage: aligns resources.arsc to 4 bytes and 64-bit .so libs to 16 KB."));

		return Collections.unmodifiableList(l);
	}

	// ------------------------------------------------------------------ state inspection

	int statusOf(BuildToolComponent c) {
		String ver = installedVersion(c.id);
		File f = installedFile(c.id);
		if (ver != null && f != null && f.isFile()) {
			if (c.canDownload() && !ver.equals(c.latestVersion) && !c.isBundled()) {
				return BuildToolComponent.STATUS_UPDATE;
			}
			return BuildToolComponent.STATUS_INSTALLED;
		}
		if (c.isBundled()) return BuildToolComponent.STATUS_BUNDLED;
		if (!c.canDownload()) return BuildToolComponent.STATUS_IMPORT_ONLY;
		return BuildToolComponent.STATUS_MISSING;
	}

	String installedVersion(String id) {
		JSONObject m = readJson(paths.componentsManifest);
		JSONObject o = m.optJSONObject(id);
		return o == null ? null : o.optString("version", null);
	}

	String installedSha256(String id) {
		JSONObject m = readJson(paths.checksumsManifest);
		JSONObject o = m.optJSONObject(id);
		return o == null ? null : o.optString("sha256", null);
	}

	File installedFile(String id) {
		JSONObject m = readJson(paths.componentsManifest);
		JSONObject o = m.optJSONObject(id);
		if (o == null) return null;
		String p = o.optString("path", "");
		if (p.length() == 0) return null;
		File f = new File(p);
		return f.isFile() ? f : null;
	}

	/** Returns all installed Kotlin compiler classpath JARs, or an empty list if missing. */
	List<File> kotlinCompilerJars() {
		return kotlinCompilerJars(false);
	}

	List<File> kotlinCompilerJars(boolean includeCompose) {
		ArrayList<File> jars = new ArrayList<File>();
		String[] ids = {"kotlin-compiler", "kotlin-stdlib", "kotlin-script-runtime", "trove4j", "jetbrains-annotations", "kotlin-reflect"};
		for (String id : ids) {
			File f = installedFile(id);
			if (f != null) jars.add(f);
		}
		if (includeCompose) {
			File cmp = installedFile("kotlin-compose-compiler");
			if (cmp != null) jars.add(cmp);
		}
		return jars;
	}

	boolean isKotlinReady() {
		for (BuildToolComponent c : CATALOG) {
			if (!c.requiredForKotlin) continue;
			int st = statusOf(c);
			if (st == BuildToolComponent.STATUS_MISSING || st == BuildToolComponent.STATUS_IMPORT_ONLY) return false;
		}
		return installedFile("kotlin-compiler") != null;
	}

	boolean isComposeReady() {
		return isKotlinReady() && installedFile("kotlin-compose-compiler") != null;
	}

	List<BuildToolComponent> missingKotlinComponents() {
		ArrayList<BuildToolComponent> out = new ArrayList<BuildToolComponent>();
		for (BuildToolComponent c : CATALOG) {
			if (c.requiredForKotlin && c.canDownload() && installedFile(c.id) == null) out.add(c);
		}
		return out;
	}

	/** Returns extra library JARs installed in AndroidBuildTools/libraries/ for user convenience. */
	List<File> downloadedLibraryJars() {
		ArrayList<File> out = new ArrayList<File>();
		JSONObject m = readJson(paths.componentsManifest);
		Iterator<String> it = m.keys();
		while (it.hasNext()) {
			String id = it.next();
			BuildToolComponent c = find(id);
			if (c == null || !BuildToolComponent.CAT_LIBS.equals(c.category)) continue;
			File f = installedFile(id);
			if (f != null && f.getName().endsWith(".jar")) out.add(f);
		}
		return out;
	}

	long totalDownloadBytes(List<BuildToolComponent> list) {
		long sum = 0;
		for (BuildToolComponent c : list) if (c.canDownload()) sum += c.approxBytes;
		return sum;
	}

	long cacheSizeBytes() {
		return BuildToolsPaths.dirSize(paths.cacheDir);
	}

	void clearCache() {
		PcFs.deleteRecursive(paths.downloadsDir);
		paths.downloadsDir.mkdirs();
		PcFs.deleteRecursive(paths.extractedDir);
		paths.extractedDir.mkdirs();
	}

	boolean removeComponent(String id) {
		File f = installedFile(id);
		if (f != null) {
			File parent = f.getParentFile();
			f.delete();
			if (parent != null && parent.isDirectory()) {
				String[] left = parent.list();
				if (left == null || left.length == 0) parent.delete();
			}
		}
		JSONObject m = readJson(paths.componentsManifest);
		m.remove(id);
		writeJson(paths.componentsManifest, m);
		JSONObject cs = readJson(paths.checksumsManifest);
		cs.remove(id);
		writeJson(paths.checksumsManifest, cs);
		// Clear both standard and Compose kotlinc dex caches if a Kotlin compiler component changed
		BuildToolComponent c = find(id);
		if (c != null && BuildToolComponent.CAT_KOTLIN.equals(c.category)) {
			clearKotlinDexCaches();
		}
		return true;
	}

	private void clearKotlinDexCaches() {
		PcFs.deleteRecursive(paths.kotlincDexCacheDir(KOTLIN_VERSION, false));
		PcFs.deleteRecursive(paths.kotlincDexCacheDir(KOTLIN_VERSION, true));
	}

	// ------------------------------------------------------------------ Option A: Resumable Download

	ActiveDownload activeDownload(String id) {
		return ACTIVE.get(id);
	}

	boolean hasPartial(BuildToolComponent c) {
		File part = new File(paths.downloadsDir, c.id + "-" + c.latestVersion + ".part");
		return part.isFile() && part.length() > 0;
	}

	void pause(String id) {
		ActiveDownload d = ACTIVE.get(id);
		if (d != null) {
			d.paused.set(true);
			d.state = "Paused";
		}
	}

	void cancel(String id) {
		ActiveDownload d = ACTIVE.get(id);
		if (d != null) {
			d.cancelled.set(true);
			d.state = "Cancelled";
		}
	}

	/** Blocking download + checksum verification + install. Call on a background thread. */
	boolean downloadAndInstall(BuildToolComponent c, ProgressListener listener) throws Exception {
		if (!c.canDownload()) throw new IllegalStateException(c.name + " requires manual import.");
		if (!DeviceCompat.hasStorageFor(ctx, c.approxBytes)) {
			throw new IllegalStateException("Not enough storage space for " + c.name + " (" + BuildToolsPaths.formatBytes(c.approxBytes) + ").");
		}
		ActiveDownload state = new ActiveDownload();
		ACTIVE.put(c.id, state);
		File part = new File(paths.downloadsDir, c.id + "-" + c.latestVersion + ".part");
		try {
			long existing = part.isFile() ? part.length() : 0;
			HttpURLConnection conn = (HttpURLConnection) new URL(c.downloadUrl).openConnection();
			conn.setConnectTimeout(15000);
			conn.setReadTimeout(30000);
			conn.setRequestProperty("User-Agent", "PocketIDE-Android");
			if (existing > 0) conn.setRequestProperty("Range", "bytes=" + existing + "-");
			int code = conn.getResponseCode();
			if (code == 416) {
				// Already fully downloaded
				conn.disconnect();
			} else {
				if (code == HttpURLConnection.HTTP_OK) {
					existing = 0; // server ignored Range, start fresh
				} else if (code != HttpURLConnection.HTTP_PARTIAL) {
					conn.disconnect();
					throw new IllegalStateException("HTTP " + code + " downloading " + c.name);
				}
				long contentLen = conn.getContentLengthLong();
				long total = contentLen > 0 ? existing + contentLen : c.approxBytes;
				state.downloaded = existing;
				state.total = total;
				if (listener != null) listener.onStateChanged(c.id, "Downloading", BuildToolsPaths.formatBytes(existing) + " / " + BuildToolsPaths.formatBytes(total));

				try (InputStream in = new BufferedInputStream(conn.getInputStream());
					 RandomAccessFile raf = new RandomAccessFile(part, "rw")) {
					raf.seek(existing);
					byte[] buf = new byte[16 * 1024];
					int n;
					long lastReport = 0;
					while ((n = in.read(buf)) > 0) {
						if (state.cancelled.get()) {
							part.delete();
							if (listener != null) listener.onStateChanged(c.id, "Cancelled", null);
							return false;
						}
						if (state.paused.get()) {
							if (listener != null) listener.onStateChanged(c.id, "Paused", BuildToolsPaths.formatBytes(state.downloaded) + " saved");
							return false;
						}
						raf.write(buf, 0, n);
						state.downloaded += n;
						long now = System.currentTimeMillis();
						if (listener != null && now - lastReport >= 150) {
							lastReport = now;
							listener.onProgress(c.id, state.downloaded, Math.max(state.total, state.downloaded), null);
						}
					}
				} finally {
					conn.disconnect();
				}
			}

			// Verify integrity: check remote .sha1 if available, then compute and store local SHA-256
			if (listener != null) listener.onStateChanged(c.id, "Verifying", "Checking integrity…");
			if (c.sha256Url.length() > 0 && c.sha256Url.endsWith(".sha1")) {
				String remote = fetchText(c.sha256Url);
				if (remote != null && remote.length() >= 40) {
					String expected = remote.trim().split("\\s+")[0].toLowerCase(java.util.Locale.US);
					String actual = BuildToolsPaths.sha1(part);
					if (!expected.equals(actual)) {
						part.delete();
						throw new IllegalStateException("Checksum mismatch for " + c.name + ". File deleted for safety.");
					}
				}
			}
			String sha256 = BuildToolsPaths.sha256(part);

			// Install into versioned directory
			File destDir = paths.versionedDir(c.relDir, c.latestVersion);
			File destFile = new File(destDir, c.fileName);
			if (destFile.exists()) destFile.delete();
			try (InputStream in = new java.io.FileInputStream(part)) {
				PcFs.copy(in, destFile);
			}
			part.delete();
			if (c.executable) destFile.setExecutable(true, false);

			recordInstall(c.id, c.latestVersion, destFile, sha256, "download");
			if (BuildToolComponent.CAT_KOTLIN.equals(c.category)) {
				clearKotlinDexCaches();
			}
			ConsoleLog.info("BuildTools", "Installed " + c.name + " v" + c.latestVersion + " (SHA-256: " + sha256.substring(0, 12) + "…)");
			if (listener != null) listener.onStateChanged(c.id, "Installed", "Verified");
			return true;
		} finally {
			ACTIVE.remove(c.id);
		}
	}

	// ------------------------------------------------------------------ Option B: Manual Import

	/** Imports a single user-selected JAR, binary, or file for a specific component. */
	String importManual(BuildToolComponent c, InputStream in) throws Exception {
		File destDir = paths.versionedDir(c.relDir, c.latestVersion);
		File destFile = new File(destDir, c.fileName);
		PcFs.copy(in, destFile);
		if (destFile.length() == 0) {
			destFile.delete();
			throw new IllegalStateException("Imported file is empty.");
		}
		if (c.executable) destFile.setExecutable(true, false);
		String sha256 = BuildToolsPaths.sha256(destFile);
		recordInstall(c.id, c.latestVersion, destFile, sha256, "manual-import");
		if (BuildToolComponent.CAT_KOTLIN.equals(c.category)) {
			clearKotlinDexCaches();
		}
		ConsoleLog.info("BuildTools", "Imported " + c.name + " (" + BuildToolsPaths.formatBytes(destFile.length()) + ")");
		return sha256;
	}

	// ------------------------------------------------------------------ Option C: Offline Bundle Import

	/** Imports a ZIP containing JARs named after components (e.g. kotlin-compiler-embeddable-2.0.21.jar). */
	int importOfflineBundle(InputStream zipIn) throws Exception {
		int count = 0;
		File tempDir = new File(paths.extractedDir, "import-tmp");
		PcFs.reset(tempDir);
		try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(zipIn))) {
			ZipEntry ze;
			while ((ze = zis.getNextEntry()) != null) {
				if (ze.isDirectory()) continue;
				String baseName = new File(ze.getName()).getName();
				BuildToolComponent match = matchByFileName(baseName);
				if (match == null) continue;
				File destDir = paths.versionedDir(match.relDir, match.latestVersion);
				File destFile = new File(destDir, match.fileName);
				try (FileOutputStream os = new FileOutputStream(destFile)) {
					byte[] buf = new byte[16 * 1024];
					int n;
					while ((n = zis.read(buf)) > 0) os.write(buf, 0, n);
				}
				if (match.executable) destFile.setExecutable(true, false);
				String sha256 = BuildToolsPaths.sha256(destFile);
				recordInstall(match.id, match.latestVersion, destFile, sha256, "offline-bundle");
				count++;
			}
		} finally {
			PcFs.deleteRecursive(tempDir);
		}
		if (count > 0) {
			clearKotlinDexCaches();
			ConsoleLog.info("BuildTools", "Imported " + count + " components from offline bundle");
		}
		return count;
	}

	private static BuildToolComponent matchByFileName(String name) {
		String low = name.toLowerCase(java.util.Locale.US);
		for (BuildToolComponent c : CATALOG) {
			if (low.equals(c.fileName.toLowerCase(java.util.Locale.US))) return c;
			if (low.startsWith(c.id.toLowerCase(java.util.Locale.US) + "-") && (low.endsWith(".jar") || low.endsWith(".zip"))) return c;
		}
		if (low.startsWith("kotlin-compiler-embeddable")) return find("kotlin-compiler");
		if (low.startsWith("kotlin-compose-compiler")) return find("kotlin-compose-compiler");
		if (low.startsWith("kotlin-metadata-jvm")) return find("kotlin-metadata");
		if (low.startsWith("annotation-jvm")) return find("androidx-annotation");
		if (low.startsWith("annotations-")) return find("jetbrains-annotations");
		if (low.startsWith("slf4j-api")) return find("slf4j");
		if (low.startsWith("okio-jvm")) return find("okio");
		return null;
	}

	// ------------------------------------------------------------------ JSON manifests

	private void recordInstall(String id, String version, File file, String sha256, String source) {
		try {
			JSONObject m = readJson(paths.componentsManifest);
			JSONObject entry = new JSONObject();
			entry.put("version", version);
			entry.put("path", file.getAbsolutePath());
			entry.put("size", file.length());
			entry.put("source", source);
			entry.put("installedAt", System.currentTimeMillis());
			m.put(id, entry);
			writeJson(paths.componentsManifest, m);

			JSONObject cs = readJson(paths.checksumsManifest);
			JSONObject cEntry = new JSONObject();
			cEntry.put("sha256", sha256);
			cEntry.put("file", file.getName());
			cEntry.put("verifiedAt", System.currentTimeMillis());
			cs.put(id, cEntry);
			writeJson(paths.checksumsManifest, cs);
		} catch (Exception ignored) {
		}
	}

	private static JSONObject readJson(File f) {
		try {
			if (f != null && f.isFile()) return new JSONObject(Fs.read(f));
		} catch (Exception ignored) {
		}
		return new JSONObject();
	}

	private static void writeJson(File f, JSONObject o) {
		try {
			File p = f.getParentFile();
			if (p != null) p.mkdirs();
			Fs.write(f, o.toString(2));
		} catch (Exception ignored) {
		}
	}

	private static String fetchText(String url) {
		HttpURLConnection conn = null;
		try {
			conn = (HttpURLConnection) new URL(url).openConnection();
			conn.setConnectTimeout(10000);
			conn.setReadTimeout(10000);
			if (conn.getResponseCode() != 200) return null;
			try (InputStream in = conn.getInputStream()) {
				byte[] buf = new byte[256];
				int n = in.read(buf);
				return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : null;
			}
		} catch (Exception e) {
			return null;
		} finally {
			if (conn != null) conn.disconnect();
		}
	}
}
