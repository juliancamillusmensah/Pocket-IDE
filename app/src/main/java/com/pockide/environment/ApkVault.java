package com.pockide.environment;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Persistent on-device vault for compiled APKs and last build diagnostics.
 * Stores APKs under app-specific external files ("APK/") with fallback to filesDir ("APK/"),
 * so Android never auto-evicts them the way it clears cacheDir under storage pressure.
 */
final class ApkVault {
	private static final String DIR_NAME = "APK";
	private static final String PUBLIC_REL = "PocketIDE/APK";
	static final String VISIBLE_FOLDER_LABEL = "Downloads/PocketIDE/APK";
	private static final String LOG_NAME = "last_build_crash.log";

	private ApkVault() {}

	static File dir(Context ctx) {
		File root = null;
		if (ctx != null) {
			try {
				root = ctx.getExternalFilesDir(DIR_NAME);
			} catch (Throwable ignored) {}
			if (root == null) {
				root = new File(ctx.getFilesDir(), DIR_NAME);
			}
		}
		if (root != null && !root.exists()) root.mkdirs();
		return root;
	}

	static File saveBuiltApk(Context ctx, File srcApk) {
		if (ctx == null || srcApk == null || !srcApk.isFile()) return srcApk;
		File vault = dir(ctx);
		if (vault == null) return srcApk;
		File dst = new File(vault, srcApk.getName());
		try {
			if (srcApk.getCanonicalPath().equals(dst.getCanonicalPath())) return dst;
			File tmp = new File(vault, srcApk.getName() + ".tmp");
			try (InputStream in = new FileInputStream(srcApk);
				 FileOutputStream out = new FileOutputStream(tmp)) {
				byte[] buf = new byte[16 * 1024];
				int n;
				while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
			}
			if (dst.exists()) dst.delete();
			if (tmp.renameTo(dst)) {
				publishToDownloads(ctx, dst);
				return dst;
			}
			tmp.delete();
		} catch (Throwable ignored) {}
		publishToDownloads(ctx, srcApk);
		return srcApk;
	}

	/**
	 * Copies the APK into the user-visible public folder Downloads/PocketIDE/APK/
	 * using MediaStore.Downloads on Android 10+ (no storage permission needed).
	 */
	static String publishToDownloads(Context ctx, File apk) {
		if (ctx == null || apk == null || !apk.isFile()) return null;
		String fileName = apk.getName();
		try {
			if (Build.VERSION.SDK_INT >= 29) {
				ContentResolver cr = ctx.getContentResolver();
				String relPath = Environment.DIRECTORY_DOWNLOADS + "/" + PUBLIC_REL + "/";
				// Replace any prior entry with the same name in Downloads/PocketIDE/APK
				try (Cursor c = cr.query(
						MediaStore.Downloads.EXTERNAL_CONTENT_URI,
						new String[]{MediaStore.MediaColumns._ID},
						MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + "=?",
						new String[]{fileName, relPath},
						null)) {
					while (c != null && c.moveToNext()) {
						Uri old = Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, String.valueOf(c.getLong(0)));
						cr.delete(old, null, null);
					}
				} catch (Throwable ignored) {}

				ContentValues cv = new ContentValues();
				cv.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
				cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive");
				cv.put(MediaStore.MediaColumns.RELATIVE_PATH, relPath);
				cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
				Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
				if (uri != null) {
					try (InputStream in = new FileInputStream(apk);
						 java.io.OutputStream out = cr.openOutputStream(uri)) {
						if (out == null) return null;
						byte[] buf = new byte[16 * 1024];
						int n;
						while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
					}
					ContentValues done = new ContentValues();
					done.put(MediaStore.MediaColumns.IS_PENDING, 0);
					cr.update(uri, done, null, null);
					return VISIBLE_FOLDER_LABEL + "/" + fileName;
				}
			} else {
				File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
				File pubDir = new File(dl, PUBLIC_REL);
				if (!pubDir.exists()) pubDir.mkdirs();
				File outFile = new File(pubDir, fileName);
				try (InputStream in = new FileInputStream(apk);
					 FileOutputStream out = new FileOutputStream(outFile)) {
					byte[] buf = new byte[16 * 1024];
					int n;
					while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
				}
				return VISIBLE_FOLDER_LABEL + "/" + fileName;
			}
		} catch (Throwable ignored) {}
		return null;
	}

	static void saveToDownloadsWithFeedback(Activity act, File apk) {
		if (act == null || apk == null || !apk.isFile()) return;
		String path = publishToDownloads(act, apk);
		if (path != null) {
			Toast.makeText(act, "Saved visibly to " + path, Toast.LENGTH_LONG).show();
		} else {
			Toast.makeText(act, "Use Share to save " + apk.getName() + " to Files", Toast.LENGTH_SHORT).show();
		}
	}

	static final String VISIBLE_AAB_FOLDER_LABEL = "Downloads/PocketIDE/AAB";

	static String publishBundleToDownloads(Context ctx, File aab) {
		if (ctx == null || aab == null || !aab.isFile()) return null;
		String fileName = aab.getName();
		String subRel = "PocketIDE/AAB";
		try {
			if (Build.VERSION.SDK_INT >= 29) {
				ContentResolver cr = ctx.getContentResolver();
				String relPath = Environment.DIRECTORY_DOWNLOADS + "/" + subRel + "/";
				try (Cursor c = cr.query(
						MediaStore.Downloads.EXTERNAL_CONTENT_URI,
						new String[]{MediaStore.MediaColumns._ID},
						MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + "=?",
						new String[]{fileName, relPath},
						null)) {
					while (c != null && c.moveToNext()) {
						Uri old = Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, String.valueOf(c.getLong(0)));
						cr.delete(old, null, null);
					}
				} catch (Throwable ignored) {}

				ContentValues cv = new ContentValues();
				cv.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
				cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream");
				cv.put(MediaStore.MediaColumns.RELATIVE_PATH, relPath);
				cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
				Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
				if (uri != null) {
					try (InputStream in = new FileInputStream(aab);
						 java.io.OutputStream out = cr.openOutputStream(uri)) {
						if (out == null) return null;
						byte[] buf = new byte[16 * 1024];
						int n;
						while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
					}
					ContentValues done = new ContentValues();
					done.put(MediaStore.MediaColumns.IS_PENDING, 0);
					cr.update(uri, done, null, null);
					return VISIBLE_AAB_FOLDER_LABEL + "/" + fileName;
				}
			} else {
				File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
				File pubDir = new File(dl, subRel);
				if (!pubDir.exists()) pubDir.mkdirs();
				File outFile = new File(pubDir, fileName);
				try (InputStream in = new FileInputStream(aab);
					 FileOutputStream out = new FileOutputStream(outFile)) {
					byte[] buf = new byte[16 * 1024];
					int n;
					while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
				}
				return VISIBLE_AAB_FOLDER_LABEL + "/" + fileName;
			}
		} catch (Throwable ignored) {}
		return null;
	}

	static void shareBundle(Activity act, File aab) {
		if (act == null || aab == null || !aab.isFile()) return;
		try {
			Uri uri = apkUri(act, aab);
			Intent share = new Intent(Intent.ACTION_SEND);
			share.setType("application/octet-stream");
			share.putExtra(Intent.EXTRA_STREAM, uri);
			if (Build.VERSION.SDK_INT >= 24) {
				share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
			}
			act.startActivity(Intent.createChooser(share, "Share " + aab.getName()));
		} catch (Throwable t) {
			Toast.makeText(act, "Saved at " + aab.getAbsolutePath(), Toast.LENGTH_SHORT).show();
		}
	}

	static List<File> listApks(Context ctx) {
		ArrayList<File> out = new ArrayList<File>();
		File vault = dir(ctx);
		if (vault == null || !vault.isDirectory()) return out;
		File[] fs = vault.listFiles();
		if (fs != null) {
			for (File f : fs) {
				if (f.isFile() && f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".apk")) {
					out.add(f);
				}
			}
		}
		Collections.sort(out, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
		return out;
	}

	static void saveBuildLog(Context ctx, String text) {
		if (ctx == null || text == null || text.trim().isEmpty()) return;
		try {
			File f = new File(ctx.getFilesDir(), LOG_NAME);
			try (FileOutputStream out = new FileOutputStream(f)) {
				out.write(text.getBytes(StandardCharsets.UTF_8));
			}
		} catch (Throwable ignored) {}
	}

	static String readLastBuildLog(Context ctx) {
		if (ctx == null) return "";
		File f = new File(ctx.getFilesDir(), LOG_NAME);
		return f.isFile() ? Fs.read(f) : "";
	}

	static void clearLastBuildLog(Context ctx) {
		if (ctx == null) return;
		try {
			new File(ctx.getFilesDir(), LOG_NAME).delete();
		} catch (Throwable ignored) {}
	}

	static void exportViaDocumentPicker(Activity act, File apk, int reqCode) {
		if (act == null || apk == null || !apk.isFile()) return;
		Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
		i.addCategory(Intent.CATEGORY_OPENABLE);
		i.setType("application/vnd.android.package-archive");
		i.putExtra(Intent.EXTRA_TITLE, apk.getName());
		try {
			act.startActivityForResult(i, reqCode);
		} catch (Throwable t) {
			Toast.makeText(act, "Unable to open file picker: " + t.getMessage(), Toast.LENGTH_SHORT).show();
		}
	}

	static final class SizeBreakdown {
		long totalBytes;
		long dexBytes;
		long resBytes;
		long nativeBytes;
		long assetsBytes;
		long otherBytes;
		int entryCount;

		String formatPercent(long part) {
			if (totalBytes <= 0) return "0%";
			return Math.round((part * 100.0) / totalBytes) + "%";
		}
	}

	static final class ApkDiff {
		final String olderName, newerName;
		final long totalDelta, dexDelta, resDelta, nativeDelta, assetsDelta;

		ApkDiff(String olderName, String newerName, SizeBreakdown a, SizeBreakdown b) {
			this.olderName = olderName;
			this.newerName = newerName;
			this.totalDelta = b.totalBytes - a.totalBytes;
			this.dexDelta = b.dexBytes - a.dexBytes;
			this.resDelta = b.resBytes - a.resBytes;
			this.nativeDelta = b.nativeBytes - a.nativeBytes;
			this.assetsDelta = b.assetsBytes - a.assetsBytes;
		}

		static String formatDelta(long bytes) {
			if (bytes == 0) return "0 B";
			String sign = bytes > 0 ? "+" : "-";
			return sign + BuildToolsPaths.formatBytes(Math.abs(bytes));
		}
	}

	static SizeBreakdown inspectBreakdown(File apk) {
		SizeBreakdown sb = new SizeBreakdown();
		if (apk == null || !apk.isFile()) return sb;
		sb.totalBytes = apk.length();
		try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(apk)) {
			java.util.Enumeration<? extends java.util.zip.ZipEntry> en = zf.entries();
			while (en.hasMoreElements()) {
				java.util.zip.ZipEntry e = en.nextElement();
				if (e.isDirectory()) continue;
				sb.entryCount++;
				long sz = e.getCompressedSize() >= 0 ? e.getCompressedSize() : Math.max(0, e.getSize());
				String name = e.getName().toLowerCase(java.util.Locale.ROOT);
				if (name.endsWith(".dex")) sb.dexBytes += sz;
				else if (name.startsWith("lib/") && name.endsWith(".so")) sb.nativeBytes += sz;
				else if (name.startsWith("res/") || name.equals("resources.arsc") || name.equals("androidmanifest.xml")) sb.resBytes += sz;
				else if (name.startsWith("assets/")) sb.assetsBytes += sz;
				else sb.otherBytes += sz;
			}
		} catch (Throwable ignored) {}
		return sb;
	}

	static ApkDiff compare(File older, File newer) {
		SizeBreakdown a = inspectBreakdown(older);
		SizeBreakdown b = inspectBreakdown(newer);
		return new ApkDiff(older == null ? "Old" : older.getName(), newer == null ? "New" : newer.getName(), a, b);
	}

	static long freeRamMb(Context ctx) {
		if (ctx == null) return -1;
		try {
			android.app.ActivityManager am = (android.app.ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
			if (am != null) {
				android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
				am.getMemoryInfo(mi);
				return mi.availMem / (1024L * 1024L);
			}
		} catch (Throwable ignored) {}
		return -1;
	}

	static boolean isLowRam(Context ctx, long thresholdMb) {
		if (ctx == null) return false;
		try {
			android.app.ActivityManager am = (android.app.ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
			if (am != null) {
				android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
				am.getMemoryInfo(mi);
				long mb = mi.availMem / (1024L * 1024L);
				return mi.lowMemory || (mb > 0 && mb < thresholdMb);
			}
		} catch (Throwable ignored) {}
		return false;
	}

	private static Uri apkUri(Activity act, File apk) {
		try {
			Class<?> fp = Class.forName("androidx.core.content.FileProvider");
			java.lang.reflect.Method m = fp.getMethod("getUriForFile", Context.class, String.class, File.class);
			return (Uri) m.invoke(null, act, act.getPackageName() + ".fileprovider", apk);
		} catch (Throwable ignored) {
			return Uri.fromFile(apk);
		}
	}

	static void installApk(Activity act, File apk) {
		if (act == null || apk == null || !apk.isFile()) return;
		try {
			Uri uri = apkUri(act, apk);
			Intent i = new Intent(Intent.ACTION_VIEW);
			i.setDataAndType(uri, "application/vnd.android.package-archive");
			i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
			if (Build.VERSION.SDK_INT >= 24) {
				i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
			}
			act.startActivity(i);
		} catch (Throwable t) {
			Toast.makeText(act, "Use Share or Save APK to install " + apk.getName(), Toast.LENGTH_SHORT).show();
		}
	}

	static void shareApk(Activity act, File apk) {
		if (act == null || apk == null || !apk.isFile()) return;
		try {
			Uri uri = apkUri(act, apk);
			Intent share = new Intent(Intent.ACTION_SEND);
			share.setType("application/vnd.android.package-archive");
			share.putExtra(Intent.EXTRA_STREAM, uri);
			if (Build.VERSION.SDK_INT >= 24) {
				share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
			}
			act.startActivity(Intent.createChooser(share, "Share " + apk.getName()));
		} catch (Throwable t) {
			Toast.makeText(act, "Use Save APK to export " + apk.getName(), Toast.LENGTH_SHORT).show();
		}
	}
}
