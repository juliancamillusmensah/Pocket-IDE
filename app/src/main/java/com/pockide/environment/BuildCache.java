package com.pockide.environment;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Lightweight incremental build cache storing SHA-256 input fingerprints per pipeline step
 * inside {@code binDir/.buildcache/}. Unchanged steps (resources, Kotlin, Java, DEX) are
 * safely skipped on repeat builds while any file, flag, or library edit triggers a clean rebuild.
 */
final class BuildCache {
	private static final String CACHE_DIR = ".buildcache";

	private BuildCache() {}

	static File stampFile(PcCtx c, String stepKey) {
		File dir = new File(c.binDir, CACHE_DIR);
		if (!dir.exists()) dir.mkdirs();
		return new File(dir, stepKey + ".sha256");
	}

	static boolean isFresh(PcCtx c, String stepKey, String fingerprint, File... requiredOutputs) {
		if (c == null || fingerprint == null || fingerprint.isEmpty()) return false;
		if (requiredOutputs == null || requiredOutputs.length == 0) return false;
		for (File f : requiredOutputs) {
			if (f == null || !f.exists()) return false;
			if (f.isFile() && f.length() == 0) return false;
		}
		File sf = stampFile(c, stepKey);
		if (!sf.isFile()) return false;
		String saved = readText(sf).trim();
		return fingerprint.equals(saved);
	}

	static void markFresh(PcCtx c, String stepKey, String fingerprint) {
		if (c == null || fingerprint == null || fingerprint.isEmpty()) return;
		File sf = stampFile(c, stepKey);
		try (FileOutputStream out = new FileOutputStream(sf)) {
			out.write(fingerprint.getBytes(StandardCharsets.UTF_8));
		} catch (Throwable ignored) {}
	}

	static void invalidate(PcCtx c, String stepKey) {
		if (c == null) return;
		try {
			stampFile(c, stepKey).delete();
		} catch (Throwable ignored) {}
	}

	static final class StepCacheEvent {
		final String stepName;
		final boolean hit;
		final long durationMs;
		final String reason;

		StepCacheEvent(String stepName, boolean hit, long durationMs, String reason) {
			this.stepName = stepName == null ? "" : stepName;
			this.hit = hit;
			this.durationMs = Math.max(0L, durationMs);
			this.reason = reason == null ? "" : reason;
		}
	}

	static void clearAll(File binDir) {
		if (binDir == null) return;
		PcFs.deleteRecursive(new File(binDir, CACHE_DIR));
	}

	static long cacheSizeBytes(File binDir) {
		if (binDir == null) return 0L;
		File dir = new File(binDir, CACHE_DIR);
		if (!dir.exists()) return 0L;
		return dirSize(dir);
	}

	private static long dirSize(File f) {
		if (f == null || !f.exists()) return 0L;
		if (f.isFile()) return f.length();
		long sum = 0L;
		File[] children = f.listFiles();
		if (children != null) {
			for (File c : children) sum += dirSize(c);
		}
		return sum;
	}

	static String formatBytes(long bytes) {
		if (bytes <= 0L) return "0 B";
		if (bytes < 1024L) return bytes + " B";
		if (bytes < 1024L * 1024L) return String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0);
		return String.format(java.util.Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
	}

	static String formatSummary(List<StepCacheEvent> events, File binDir) {
		int total = events == null ? 0 : events.size();
		int hits = 0;
		if (events != null) {
			for (StepCacheEvent e : events) {
				if (e != null && e.hit) hits++;
			}
		}
		long size = cacheSizeBytes(binDir);
		if (total == 0) {
			return "Cache " + formatBytes(size);
		}
		return hits + " of " + total + " steps cached · Cache " + formatBytes(size);
	}

	static String fingerprint(String salt, List<File> files) {
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			if (salt != null) md.update(salt.getBytes(StandardCharsets.UTF_8));
			md.update((byte) '\n');
			ArrayList<String> entries = new ArrayList<String>();
			if (files != null) {
				for (File f : files) {
					if (f == null || !f.isFile()) continue;
					entries.add(f.getAbsolutePath() + "|" + f.length() + "|" + f.lastModified());
				}
			}
			Collections.sort(entries);
			for (String e : entries) {
				md.update(e.getBytes(StandardCharsets.UTF_8));
				md.update((byte) '\n');
			}
			return toHex(md.digest());
		} catch (Throwable t) {
			return "";
		}
	}

	static List<File> collectDirFiles(File... dirs) {
		ArrayList<File> out = new ArrayList<File>();
		if (dirs == null) return out;
		for (File d : dirs) {
			if (d != null && d.isDirectory()) collectAll(d, out);
		}
		return out;
	}

	static List<File> collectFromList(List<File> dirs, String ext) {
		ArrayList<File> out = new ArrayList<File>();
		if (dirs == null) return out;
		for (File d : dirs) {
			if (d != null && d.isDirectory()) {
				if (ext == null || ext.isEmpty()) collectAll(d, out);
				else PcFs.collect(d, ext, out);
			}
		}
		return out;
	}

	static String libsSalt(PcProject p) {
		StringBuilder sb = new StringBuilder();
		for (PcLib lib : p.libraries) {
			sb.append(lib.name).append(':');
			for (File j : lib.allJars()) {
				sb.append(j.getName()).append('=').append(j.length()).append('@').append(j.lastModified()).append(',');
			}
			sb.append(';');
		}
		return sb.toString();
	}

	static String resourcesFingerprint(PcCtx c) {
		PcProject p = c.project;
		ArrayList<File> files = new ArrayList<File>();
		if (p.manifest != null && p.manifest.isFile()) files.add(p.manifest);
		for (File r : p.resDirs) if (r != null && r.isDirectory()) collectAll(r, files);
		if (p.assetsDir != null && p.assetsDir.isDirectory()) collectAll(p.assetsDir, files);
		for (PcLib lib : p.libraries) {
			if (lib.hasRes()) collectAll(lib.resDir(), files);
			if (lib.hasAssets()) collectAll(lib.assetsDir(), files);
		}
		String salt = "aapt2|" + p.packageName + "|" + p.minSdk + "|" + p.targetSdk + "|" + p.versionCode + "|" + p.versionName;
		return fingerprint(salt, files);
	}

	static String kotlinFingerprint(PcCtx c) {
		PcProject p = c.project;
		ArrayList<File> files = new ArrayList<File>();
		files.addAll(collectFromList(p.kotlinDirs, ".kt"));
		files.addAll(collectFromList(p.javaDirs, ".kt"));
		files.addAll(collectFromList(p.javaDirs, ".java"));
		files.addAll(collectDirFiles(c.genDir, c.aidlGenDir));
		String salt = "kotlinc|" + p.javaVersion + "|" + p.composeEnabled + "|" + libsSalt(p);
		return fingerprint(salt, files);
	}

	static String javaFingerprint(PcCtx c) {
		PcProject p = c.project;
		ArrayList<File> files = new ArrayList<File>();
		files.addAll(collectFromList(p.javaDirs, ".java"));
		files.addAll(collectDirFiles(c.genDir, c.aidlGenDir));
		if (c.kotlinClassesDir.isDirectory()) PcFs.collect(c.kotlinClassesDir, ".class", files);
		String salt = "ecj|" + p.javaVersion + "|" + libsSalt(p);
		return fingerprint(salt, files);
	}

	static String dexFingerprint(PcCtx c) {
		PcProject p = c.project;
		ArrayList<File> files = new ArrayList<File>();
		if (c.classesDir.isDirectory()) PcFs.collect(c.classesDir, ".class", files);
		if (c.kotlinClassesDir.isDirectory()) PcFs.collect(c.kotlinClassesDir, ".class", files);
		boolean release = p.releaseConfig != null && p.releaseConfig.releaseMode;
		String salt = "d8|" + p.minSdk + "|" + p.minifyEnabled + "|" + release + "|" + libsSalt(p);
		return fingerprint(salt, files);
	}

	private static void collectAll(File dir, List<File> out) {
		File[] fs = dir.listFiles();
		if (fs == null) return;
		for (File f : fs) {
			if (f.isDirectory()) collectAll(f, out);
			else if (f.isFile()) out.add(f);
		}
	}

	private static String readText(File f) {
		try (FileInputStream in = new FileInputStream(f)) {
			byte[] b = new byte[(int) Math.min(f.length(), 4096)];
			int n = in.read(b);
			return n > 0 ? new String(b, 0, n, StandardCharsets.UTF_8) : "";
		} catch (Throwable t) {
			return "";
		}
	}

	private static String toHex(byte[] bytes) {
		char[] hex = "0123456789abcdef".toCharArray();
		char[] out = new char[bytes.length * 2];
		for (int i = 0; i < bytes.length; i++) {
			int v = bytes[i] & 0xFF;
			out[i * 2] = hex[v >>> 4];
			out[i * 2 + 1] = hex[v & 0x0F];
		}
		return new String(out);
	}
}
