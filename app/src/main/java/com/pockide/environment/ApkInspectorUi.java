package com.pockide.environment;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * APK Inspector sheet: analyzes any built .apk inside the project using ZipFile parsing.
 * Reports total size, DEX files & bytecode size, native ABIs, resources/assets breakdown,
 * signature files, and provides searchable entry browsing.
 */
final class ApkInspectorUi {
	static final class ApkReport {
		final File file;
		final long totalBytes;
		final int entryCount;
		final int dexCount;
		final long dexBytes;
		final long resBytes;
		final long libBytes;
		final long assetBytes;
		final boolean signed;
		final Set<String> abis;
		final List<String> entries;

		ApkReport(File file, long totalBytes, int entryCount, int dexCount, long dexBytes,
		          long resBytes, long libBytes, long assetBytes, boolean signed,
		          Set<String> abis, List<String> entries) {
			this.file = file;
			this.totalBytes = totalBytes;
			this.entryCount = entryCount;
			this.dexCount = dexCount;
			this.dexBytes = dexBytes;
			this.resBytes = resBytes;
			this.libBytes = libBytes;
			this.assetBytes = assetBytes;
			this.signed = signed;
			this.abis = abis;
			this.entries = entries;
		}
	}

	private ApkInspectorUi() {}

	static List<File> findApks(File project) {
		ArrayList<File> out = new ArrayList<File>();
		if (project == null || !project.isDirectory()) return out;
		walkApks(project, 0, out);
		Collections.sort(out, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
		return out;
	}

	private static void walkApks(File dir, int depth, List<File> out) {
		if (depth > 6 || out.size() >= 20) return;
		File[] list = dir.listFiles();
		if (list == null) return;
		for (File f : list) {
			if (f.isDirectory()) {
				String n = f.getName();
				if (!".git".equals(n) && !".gradle".equals(n)) walkApks(f, depth + 1, out);
			} else if (f.getName().toLowerCase(Locale.ROOT).endsWith(".apk")) {
				out.add(f);
			}
		}
	}

	static ApkReport inspect(File apkFile) throws Exception {
		int count = 0, dexCount = 0;
		long dexBytes = 0, resBytes = 0, libBytes = 0, assetBytes = 0;
		boolean signed = false;
		Set<String> abis = new HashSet<String>();
		ArrayList<String> entries = new ArrayList<String>();

		ZipFile zf = new ZipFile(apkFile);
		try {
			Enumeration<? extends ZipEntry> en = zf.entries();
			while (en.hasMoreElements()) {
				ZipEntry ze = en.nextElement();
				String name = ze.getName();
				long sz = Math.max(0, ze.getSize());
				count++;
				if (name.endsWith(".dex")) {
					dexCount++;
					dexBytes += sz;
				} else if (name.startsWith("res/") || "resources.arsc".equals(name)) {
					resBytes += sz;
				} else if (name.startsWith("lib/")) {
					libBytes += sz;
					String[] parts = name.split("/");
					if (parts.length >= 2) abis.add(parts[1]);
				} else if (name.startsWith("assets/")) {
					assetBytes += sz;
				} else if (name.startsWith("META-INF/") && (name.endsWith(".RSA") || name.endsWith(".DSA") || name.endsWith(".EC") || name.endsWith(".SF"))) {
					signed = true;
				}
				if (entries.size() < 250) {
					entries.add(name + "  (" + formatSize(sz) + ")");
				}
			}
		} finally {
			zf.close();
		}
		Collections.sort(entries);
		return new ApkReport(apkFile, apkFile.length(), count, dexCount, dexBytes, resBytes, libBytes, assetBytes, signed, abis, entries);
	}

	static void show(final Activity act, final VTheme th, final File project) {
		List<File> apks = findApks(project);
		if (apks.isEmpty()) {
			Toast.makeText(act, "No APK found yet — build the project first!", Toast.LENGTH_LONG).show();
			return;
		}
		final File target = apks.get(0);
		final ApkReport rep;
		try {
			rep = inspect(target);
		} catch (Exception e) {
			Toast.makeText(act, "Failed to inspect APK: " + e.getMessage(), Toast.LENGTH_LONG).show();
			return;
		}

		Sheet sh = new Sheet(act, th).title("APK Inspector", target.getName() + " · " + formatSize(rep.totalBytes));

		// Summary grid
		LinearLayout card = new LinearLayout(act);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setPadding(dp(act, 14), dp(act, 12), dp(act, 14), dp(act, 12));
		card.setBackground(boxBg(act, th.surface, dp(act, 14), th.border));
		card.addView(statRow(act, th, "Entries", String.valueOf(rep.entryCount)));
		card.addView(statRow(act, th, "DEX Files", rep.dexCount + " (" + formatSize(rep.dexBytes) + ")"));
		card.addView(statRow(act, th, "Resources", formatSize(rep.resBytes)));
		card.addView(statRow(act, th, "Assets", formatSize(rep.assetBytes)));
		card.addView(statRow(act, th, "Native Libs", formatSize(rep.libBytes) + (rep.abis.isEmpty() ? "" : " · " + rep.abis)));
		card.addView(statRow(act, th, "Signature", rep.signed ? "✓ Signed (META-INF)" : "⚠ Unsigned"));
		sh.add(card, 10);

		final EditText filterIn = new EditText(act);
		filterIn.setHint("Filter APK entries (e.g. .dex, layout, lib/)");
		filterIn.setSingleLine(true);
		filterIn.setTextColor(th.fg);
		filterIn.setHintTextColor(th.muted);
		filterIn.setTextSize(12.5f);
		filterIn.setPadding(dp(act, 12), dp(act, 9), dp(act, 12), dp(act, 9));
		filterIn.setBackground(boxBg(act, th.surface, dp(act, 12), th.border));
		sh.add(filterIn, 8);

		final LinearLayout listBox = new LinearLayout(act);
		listBox.setOrientation(LinearLayout.VERTICAL);
		sh.add(listBox, 8);

		final Runnable render = () -> {
			listBox.removeAllViews();
			String q = filterIn.getText().toString().trim().toLowerCase(Locale.ROOT);
			int shown = 0;
			for (String e : rep.entries) {
				if (!q.isEmpty() && !e.toLowerCase(Locale.ROOT).contains(q)) continue;
				if (shown++ >= 60) break;
				TextView tv = new TextView(act);
				tv.setText(e);
				tv.setTextSize(11);
				tv.setTypeface(Typeface.MONOSPACE);
				tv.setTextColor(e.contains(".dex") ? th.accent : th.fg);
				tv.setPadding(dp(act, 6), dp(act, 4), dp(act, 6), dp(act, 4));
				listBox.addView(tv);
			}
			if (shown == 0) {
				TextView empty = new TextView(act);
				empty.setText("No matching entries");
				empty.setTextColor(th.muted);
				empty.setTextSize(12);
				empty.setGravity(Gravity.CENTER);
				listBox.addView(empty);
			}
		};
		filterIn.addTextChangedListener(new TextWatcher() {
			@Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
			@Override public void onTextChanged(CharSequence s, int a, int b, int c) { render.run(); }
			@Override public void afterTextChanged(Editable e) {}
		});
		render.run();

		sh.done("Close").show();
	}

	private static LinearLayout statRow(Activity act, VTheme th, String k, String v) {
		LinearLayout r = new LinearLayout(act);
		r.setPadding(0, dp(act, 3), 0, dp(act, 3));
		TextView kt = new TextView(act);
		kt.setText(k);
		kt.setTextColor(th.muted);
		kt.setTextSize(12.5f);
		TextView vt = new TextView(act);
		vt.setText(v);
		vt.setTextColor(th.fg);
		vt.setTextSize(12.5f);
		vt.setTypeface(Typeface.DEFAULT_BOLD);
		r.addView(kt, new LinearLayout.LayoutParams(0, -2, 1f));
		r.addView(vt);
		return r;
	}

	static String formatSize(long b) {
		if (b < 1024) return b + " B";
		if (b < 1024 * 1024) return String.format(Locale.US, "%.1f KB", b / 1024.0);
		return String.format(Locale.US, "%.2f MB", b / (1024.0 * 1024.0));
	}

	private static GradientDrawable boxBg(Activity act, int fill, int radPx, int stroke) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(radPx);
		if (stroke != 0) g.setStroke(Math.max(1, dp(act, 1)), stroke);
		return g;
	}

	private static int dp(Activity act, int v) {
		return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f);
	}
}
