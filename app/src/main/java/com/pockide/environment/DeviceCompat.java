package com.pockide.environment;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.os.StatFs;

import java.io.File;
import java.util.Arrays;

/** Detects Android device ABI, API level, RAM, storage, and native binary compatibility. */
final class DeviceCompat {
	static final class Report {
		final String primaryAbi;
		final String allAbis;
		final boolean arm64;
		final boolean bit64;
		final int apiLevel;
		final String androidRelease;
		final long totalRamBytes;
		final long availRamBytes;
		final long freeStorageBytes;
		final boolean aapt2Present;
		final boolean aapt2Executable;
		final boolean ecjPresent;
		final boolean r8Present;
		final boolean apksigPresent;

		Report(String primaryAbi, String allAbis, boolean arm64, boolean bit64, int apiLevel, String androidRelease,
			   long totalRamBytes, long availRamBytes, long freeStorageBytes,
			   boolean aapt2Present, boolean aapt2Executable, boolean ecjPresent, boolean r8Present, boolean apksigPresent) {
			this.primaryAbi = primaryAbi;
			this.allAbis = allAbis;
			this.arm64 = arm64;
			this.bit64 = bit64;
			this.apiLevel = apiLevel;
			this.androidRelease = androidRelease;
			this.totalRamBytes = totalRamBytes;
			this.availRamBytes = availRamBytes;
			this.freeStorageBytes = freeStorageBytes;
			this.aapt2Present = aapt2Present;
			this.aapt2Executable = aapt2Executable;
			this.ecjPresent = ecjPresent;
			this.r8Present = r8Present;
			this.apksigPresent = apksigPresent;
		}

		boolean kotlinMemoryRecommended() {
			// On-device K2JVMCompiler dexing + compilation works best on 64-bit devices with >= 2.5 GB total RAM.
			return bit64 && totalRamBytes >= 2_500_000_000L;
		}

		String summaryLine() {
			return primaryAbi + " · API " + apiLevel + " (" + androidRelease + ") · "
					+ BuildToolsPaths.formatBytes(freeStorageBytes) + " free";
		}
	}

	private DeviceCompat() {}

	static Report inspect(Context ctx) {
		String[] abis = Build.SUPPORTED_ABIS;
		String primary = (abis != null && abis.length > 0) ? abis[0] : "unknown";
		String all = abis == null ? primary : Arrays.toString(abis).replace("[", "").replace("]", "");
		boolean arm64 = false;
		boolean bit64 = false;
		if (abis != null) {
			for (String a : abis) {
				if ("arm64-v8a".equals(a) || "aarch64".equals(a)) {
					arm64 = true;
					bit64 = true;
				} else if ("x86_64".equals(a)) {
					bit64 = true;
				}
			}
		}

		long totalRam = 0, availRam = 0;
		try {
			ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
			if (am != null) {
				ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
				am.getMemoryInfo(mi);
				totalRam = mi.totalMem;
				availRam = mi.availMem;
			}
		} catch (Throwable ignored) {
		}

		long freeStorage = 0;
		try {
			StatFs st = new StatFs(ctx.getFilesDir().getAbsolutePath());
			freeStorage = st.getAvailableBytes();
		} catch (Throwable ignored) {
		}

		File aapt2 = new File(ctx.getApplicationInfo().nativeLibraryDir, "libaapt2.so");
		boolean aapt2Present = aapt2.isFile();
		boolean aapt2Exec = aapt2Present && aapt2.canExecute();

		return new Report(
				primary, all, arm64, bit64,
				Build.VERSION.SDK_INT, Build.VERSION.RELEASE,
				totalRam, availRam, freeStorage,
				aapt2Present, aapt2Exec,
				hasClass("org.eclipse.jdt.internal.compiler.batch.Main"),
				hasClass("com.android.tools.r8.D8"),
				hasClass("com.android.apksig.ApkSigner")
		);
	}

	static boolean hasStorageFor(Context ctx, long neededBytes) {
		try {
			StatFs st = new StatFs(ctx.getFilesDir().getAbsolutePath());
			// Keep a 50 MB safety cushion
			return st.getAvailableBytes() > neededBytes + 50L * 1024L * 1024L;
		} catch (Throwable t) {
			return true;
		}
	}

	private static boolean hasClass(String name) {
		try {
			Class.forName(name);
			return true;
		} catch (Throwable t) {
			return false;
		}
	}
}
