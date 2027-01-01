package com.pockide.environment;

import android.app.Activity;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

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
 * Material 3 XML APK Inspector sheet: analyzes any built .apk inside the project or APK Vault.
 * Reports total size, DEX files & bytecode size, native ABIs, resources/assets breakdown,
 * signature files, and provides category chips + searchable entry browsing.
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
			List<File> vaultApks = ApkVault.listApks(act);
			if (vaultApks.isEmpty()) {
				Toast.makeText(act, "No APK found yet — build the project first!", Toast.LENGTH_LONG).show();
				return;
			}
			showFile(act, th, vaultApks.get(0));
			return;
		}
		showFile(act, th, apks.get(0));
	}

	static void showFile(final Activity act, final VTheme th, final File target) {
		if (target == null || !target.isFile()) {
			Toast.makeText(act, "APK file not found", Toast.LENGTH_SHORT).show();
			return;
		}
		final ApkReport rep;
		try {
			rep = inspect(target);
		} catch (Exception e) {
			Toast.makeText(act, "Failed to inspect APK: " + e.getMessage(), Toast.LENGTH_LONG).show();
			return;
		}

		LayoutInflater inflater = M3Ui.inflater(act);
		View root = inflater.inflate(R.layout.sheet_apk_inspector_m3, null, false);
		Sheet sh = new Sheet(act, th).title("APK Inspector", target.getName() + " · " + formatSize(rep.totalBytes));

		MaterialCardView cardTotal = root.findViewById(R.id.insp_card_total);
		MaterialCardView cardDex = root.findViewById(R.id.insp_card_dex);
		MaterialCardView detailsCard = root.findViewById(R.id.insp_details_card);
		MaterialCardView entriesCard = root.findViewById(R.id.insp_entries_card);
		M3Ui.styleElevatedCard(act, cardTotal, th, 14);
		M3Ui.styleElevatedCard(act, cardDex, th, 14);
		M3Ui.styleCard(act, detailsCard, th, 16, false);
		M3Ui.styleCard(act, entriesCard, th, 14, false);

		TextView lblTotal = root.findViewById(R.id.insp_lbl_total);
		TextView valTotal = root.findViewById(R.id.insp_val_total);
		lblTotal.setTextColor(th.muted);
		valTotal.setTextColor(th.fg);
		valTotal.setText(formatSize(rep.totalBytes));

		TextView lblDex = root.findViewById(R.id.insp_lbl_dex);
		TextView valDex = root.findViewById(R.id.insp_val_dex);
		lblDex.setTextColor(th.muted);
		valDex.setTextColor(th.accent);
		valDex.setText(rep.dexCount + " · " + formatSize(rep.dexBytes));

		LinearLayout detailsBox = root.findViewById(R.id.insp_details_box);
		detailsBox.addView(statRow(act, th, "Entries", String.valueOf(rep.entryCount)));
		detailsBox.addView(statRow(act, th, "Resources", formatSize(rep.resBytes)));
		detailsBox.addView(statRow(act, th, "Assets", formatSize(rep.assetBytes)));
		detailsBox.addView(statRow(act, th, "Native Libs", formatSize(rep.libBytes) + (rep.abis.isEmpty() ? "" : " · " + rep.abis)));
		detailsBox.addView(statRow(act, th, "Signature", rep.signed ? "✓ Signed (META-INF)" : "⚠ Unsigned"));

		MaterialButton btnInstall = root.findViewById(R.id.insp_btn_install);
		M3Ui.styleFilledButton(btnInstall, th, false);
		btnInstall.setOnClickListener(v -> ApkVault.installApk(act, target));

		MaterialButton btnShare = root.findViewById(R.id.insp_btn_share);
		M3Ui.styleOutlinedButton(btnShare, th);
		btnShare.setOnClickListener(v -> ApkVault.shareApk(act, target));

		final EditText filterIn = root.findViewById(R.id.insp_filter_input);
		M3Ui.styleInput(act, filterIn, th, 12);

		final ChipGroup catGroup = root.findViewById(R.id.insp_category_chips);
		final String[] categories = {"All", "DEX", "Res", "Native", "Assets", "META-INF"};
		final String[] activeCat = {"All"};

		final LinearLayout listBox = root.findViewById(R.id.insp_entries_list);

		final Runnable render = () -> {
			listBox.removeAllViews();
			String q = filterIn.getText().toString().trim().toLowerCase(Locale.ROOT);
			String cat = activeCat[0];
			int shown = 0;
			for (String e : rep.entries) {
				String el = e.toLowerCase(Locale.ROOT);
				if ("DEX".equals(cat) && !el.contains(".dex")) continue;
				if ("Res".equals(cat) && !el.startsWith("res/") && !el.startsWith("resources.arsc")) continue;
				if ("Native".equals(cat) && !el.startsWith("lib/")) continue;
				if ("Assets".equals(cat) && !el.startsWith("assets/")) continue;
				if ("META-INF".equals(cat) && !el.startsWith("meta-inf/")) continue;
				if (!q.isEmpty() && !el.contains(q)) continue;
				if (shown++ >= 70) break;
				TextView tv = new TextView(act);
				tv.setText(e);
				tv.setTextSize(11);
				tv.setTypeface(Typeface.MONOSPACE);
				tv.setTextColor(el.contains(".dex") ? th.accent : th.fg);
				tv.setPadding(M3Ui.dp(act, 6), M3Ui.dp(act, 4), M3Ui.dp(act, 6), M3Ui.dp(act, 4));
				listBox.addView(tv);
			}
			if (shown == 0) {
				TextView empty = new TextView(act);
				empty.setText("No matching entries");
				empty.setTextColor(th.muted);
				empty.setTextSize(12);
				empty.setGravity(Gravity.CENTER);
				empty.setPadding(0, M3Ui.dp(act, 10), 0, M3Ui.dp(act, 10));
				listBox.addView(empty);
			}
		};

		for (final String cName : categories) {
			Chip chip = M3Ui.makeChip(act, th, cName, "All".equals(cName), v -> {
				activeCat[0] = cName;
				for (int i = 0; i < catGroup.getChildCount(); i++) {
					Chip c = (Chip) catGroup.getChildAt(i);
					M3Ui.styleChip(act, c, th, cName.equals(categories[i]));
				}
				render.run();
			});
			catGroup.addView(chip);
		}

		filterIn.addTextChangedListener(new TextWatcher() {
			@Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
			@Override public void onTextChanged(CharSequence s, int a, int b, int c) { render.run(); }
			@Override public void afterTextChanged(Editable e) {}
		});
		render.run();

		sh.add(root, 2).done("Close").show();
	}

	private static LinearLayout statRow(Activity act, VTheme th, String k, String v) {
		LinearLayout r = new LinearLayout(act);
		r.setPadding(0, M3Ui.dp(act, 4), 0, M3Ui.dp(act, 4));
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
}
