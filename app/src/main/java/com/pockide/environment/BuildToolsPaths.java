package com.pockide.environment;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.security.MessageDigest;

/**
 * Structured, versioned directory layout for downloaded and imported build tools:
 *
 * AndroidBuildTools/
 *   tools/{aidl,aapt2,d8,r8,apksigner,zipalign}/<version>/
 *   sdk/{platforms,build-tools}/<version>/
 *   java/{compiler,libraries}/<version>/
 *   kotlin/{compiler,stdlib,dependencies,plugins}/<version>/
 *   libraries/{annotations,androidx,gson,okhttp,zip4j,apksig,logging}/<version>/
 *   cache/{downloads,extracted}/
 *   manifests/{components.json,checksums.json}
 */
final class BuildToolsPaths {
	static final String ROOT_NAME = "AndroidBuildTools";

	final File root;
	final File toolsDir;
	final File sdkDir;
	final File javaDir;
	final File kotlinDir;
	final File librariesDir;
	final File cacheDir;
	final File downloadsDir;
	final File extractedDir;
	final File manifestsDir;
	final File componentsManifest;
	final File checksumsManifest;

	BuildToolsPaths(File root) {
		this.root = root;
		this.toolsDir = new File(root, "tools");
		this.sdkDir = new File(root, "sdk");
		this.javaDir = new File(root, "java");
		this.kotlinDir = new File(root, "kotlin");
		this.librariesDir = new File(root, "libraries");
		this.cacheDir = new File(root, "cache");
		this.downloadsDir = new File(cacheDir, "downloads");
		this.extractedDir = new File(cacheDir, "extracted");
		this.manifestsDir = new File(root, "manifests");
		this.componentsManifest = new File(manifestsDir, "components.json");
		this.checksumsManifest = new File(manifestsDir, "checksums.json");
	}

	static BuildToolsPaths from(Context ctx) {
		return new BuildToolsPaths(new File(ctx.getApplicationContext().getFilesDir(), ROOT_NAME));
	}

	/** Ensures the full versioned skeleton exists on disk. */
	void ensureLayout() {
		String[] dirs = {
				"tools/aidl", "tools/aapt2", "tools/d8", "tools/r8", "tools/apksigner", "tools/zipalign",
				"sdk/platforms", "sdk/build-tools",
				"java/compiler", "java/libraries",
				"kotlin/compiler", "kotlin/stdlib", "kotlin/dependencies", "kotlin/plugins",
				"libraries/annotations", "libraries/androidx", "libraries/gson", "libraries/okhttp",
				"libraries/zip4j", "libraries/apksig", "libraries/logging",
				"cache/downloads", "cache/extracted", "manifests"
		};
		for (String d : dirs) {
			new File(root, d).mkdirs();
		}
	}

	File versionedDir(String relCategory, String version) {
		String safeVer = (version == null || version.trim().length() == 0) ? "default" : version.replaceAll("[^A-Za-z0-9._-]", "_");
		File dir = new File(new File(root, relCategory), safeVer);
		dir.mkdirs();
		return dir;
	}

	File kotlincDexCacheDir(String kotlinVersion) {
		return kotlincDexCacheDir(kotlinVersion, false);
	}

	File kotlincDexCacheDir(String kotlinVersion, boolean withCompose) {
		String safeVer = (kotlinVersion == null || kotlinVersion.length() == 0) ? "default" : kotlinVersion.replaceAll("[^A-Za-z0-9._-]", "_");
		File dir = new File(extractedDir, "kotlinc-dex-" + safeVer + (withCompose ? "-compose" : ""));
		dir.mkdirs();
		return dir;
	}

	static long dirSize(File f) {
		if (f == null || !f.exists()) return 0;
		if (f.isFile()) return f.length();
		long total = 0;
		File[] children = f.listFiles();
		if (children != null) {
			for (File c : children) total += dirSize(c);
		}
		return total;
	}

	static String sha256(File f) throws Exception {
		MessageDigest md = MessageDigest.getInstance("SHA-256");
		try (FileInputStream in = new FileInputStream(f)) {
			byte[] buf = new byte[16 * 1024];
			int n;
			while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
		}
		return hex(md.digest());
	}

	static String sha1(File f) throws Exception {
		MessageDigest md = MessageDigest.getInstance("SHA-1");
		try (FileInputStream in = new FileInputStream(f)) {
			byte[] buf = new byte[16 * 1024];
			int n;
			while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
		}
		return hex(md.digest());
	}

	static String formatBytes(long bytes) {
		if (bytes <= 0) return "0 B";
		if (bytes < 1024) return bytes + " B";
		if (bytes < 1024 * 1024) return String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0);
		return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
	}

	private static String hex(byte[] d) {
		StringBuilder sb = new StringBuilder(d.length * 2);
		for (byte b : d) sb.append(String.format(java.util.Locale.US, "%02x", b));
		return sb.toString();
	}
}
