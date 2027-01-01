package com.pockide.environment;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/**
 * Material 3 XML APK Vault & Size Comparison sheet:
 * - Lists APKs from persistent vault + current project build outputs
 * - Visualizes DEX / Resources / Native / Assets size breakdown bar per APK
 * - Supports one-tap Compare (latest two or custom pair), Install, Save to Downloads/PocketIDE/APK, Share & Inspect
 */
final class ApkVaultUi {
	interface InfoHost {
		void showInfo(String title, String message);
	}

	private ApkVaultUi() {}

	static void show(final Activity act, final VTheme th, final File project) {
		show(act, th, project, null);
	}

	static void show(final Activity act, final VTheme th, final File project, final InfoHost infoHost) {
		final LayoutInflater inflater = M3Ui.inflater(act);
		final View root = inflater.inflate(R.layout.sheet_apk_vault_m3, null, false);
		final Sheet sheet = new Sheet(act, th).title("APK Vault", "Saved visibly in " + ApkVault.VISIBLE_FOLDER_LABEL);

		final List<File> apks = collectUniqueApks(act, project);

		MaterialCardView bannerCard = root.findViewById(R.id.vault_banner_card);
		M3Ui.styleElevatedCard(act, bannerCard, th, 16);
		TextView bannerTitle = root.findViewById(R.id.vault_banner_title);
		bannerTitle.setTextColor(th.fg);
		TextView bannerSub = root.findViewById(R.id.vault_banner_sub);
		bannerSub.setTextColor(th.muted);
		bannerSub.setText(apks.isEmpty()
				? "Build any Android or Web→APK project to populate the vault."
				: apks.size() + (apks.size() == 1 ? " APK" : " APKs") + " · " + ApkVault.VISIBLE_FOLDER_LABEL);

		final MaterialButton compareBtn = root.findViewById(R.id.vault_btn_compare);
		M3Ui.styleTonalButton(compareBtn, th);

		final MaterialCardView compareCard = root.findViewById(R.id.vault_compare_card);
		M3Ui.styleCard(act, compareCard, th, 16, true);
		final TextView compareTitle = root.findViewById(R.id.vault_compare_title);
		compareTitle.setTextColor(th.fg);
		final TextView compareSub = root.findViewById(R.id.vault_compare_sub);
		compareSub.setTextColor(th.muted);
		final LinearLayout compareRows = root.findViewById(R.id.vault_compare_rows);
		final MaterialButton pickPairBtn = root.findViewById(R.id.vault_btn_swap_compare);
		pickPairBtn.setTextColor(th.accent);

		final int[] cmpIndices = {Math.min(1, Math.max(0, apks.size() - 1)), 0};
		final Runnable renderCompare = () -> {
			if (apks.size() < 2) return;
			File older = apks.get(cmpIndices[0]);
			File newer = apks.get(cmpIndices[1]);
			ApkVault.ApkDiff d = ApkVault.compare(older, newer);
			compareCard.setVisibility(View.VISIBLE);
			compareSub.setText(d.olderName + "  →  " + d.newerName);
			compareRows.removeAllViews();
			addDiffRow(act, th, compareRows, "Total Size", d.totalDelta);
			addDiffRow(act, th, compareRows, "DEX Code", d.dexDelta);
			addDiffRow(act, th, compareRows, "Resources", d.resDelta);
			addDiffRow(act, th, compareRows, "Native Libs", d.nativeDelta);
			addDiffRow(act, th, compareRows, "Assets", d.assetsDelta);
		};

		if (apks.size() >= 2) {
			compareBtn.setVisibility(View.VISIBLE);
			compareBtn.setOnClickListener(v -> {
				if (compareCard.getVisibility() == View.VISIBLE) {
					compareCard.setVisibility(View.GONE);
					compareBtn.setText("Compare");
				} else {
					renderCompare.run();
					compareBtn.setText("Hide Diff");
				}
			});
			pickPairBtn.setOnClickListener(v -> openPairPicker(act, th, apks, cmpIndices, renderCompare));
		}

		LinearLayout listBox = root.findViewById(R.id.vault_list);
		if (apks.isEmpty()) {
			MaterialCardView emptyCard = new MaterialCardView(M3Ui.themedContext(act));
			M3Ui.styleCard(act, emptyCard, th, 16, false);
			LinearLayout col = new LinearLayout(act);
			col.setOrientation(LinearLayout.VERTICAL);
			col.setPadding(M3Ui.dp(act, 16), M3Ui.dp(act, 18), M3Ui.dp(act, 16), M3Ui.dp(act, 18));
			TextView et = new TextView(act);
			et.setText("No built APKs yet");
			et.setTextSize(15);
			et.setTypeface(Typeface.DEFAULT_BOLD);
			et.setTextColor(th.fg);
			col.addView(et);
			TextView es = new TextView(act);
			es.setText("Built APKs are stored safely here and copied to " + ApkVault.VISIBLE_FOLDER_LABEL + " so they show up in your Files app.");
			es.setTextSize(12.5f);
			es.setTextColor(th.muted);
			es.setPadding(0, M3Ui.dp(act, 4), 0, 0);
			col.addView(es);
			emptyCard.addView(col);
			listBox.addView(emptyCard);
		} else {
			for (final File apk : apks) {
				View cardView = inflater.inflate(R.layout.item_apk_vault_m3, listBox, false);
				bindApkCard(act, th, cardView, apk, sheet);
				listBox.addView(cardView);
			}
		}

		final String lastLog = ApkVault.readLastBuildLog(act);
		if (lastLog != null && !lastLog.trim().isEmpty()) {
			MaterialCardView logCard = root.findViewById(R.id.vault_log_card);
			logCard.setVisibility(View.VISIBLE);
			M3Ui.styleCard(act, logCard, th, 16, false);
			TextView logTitle = root.findViewById(R.id.vault_log_title);
			logTitle.setTextColor(th.fg);
			TextView logSub = root.findViewById(R.id.vault_log_sub);
			logSub.setTextColor(th.muted);
			MaterialButton viewLogBtn = root.findViewById(R.id.vault_btn_view_log);
			M3Ui.styleOutlinedButton(viewLogBtn, th);
			viewLogBtn.setOnClickListener(v -> {
				if (infoHost != null) {
					infoHost.showInfo("Last Build Diagnostics", lastLog);
				} else {
					Sheet ls = new Sheet(act, th).title("Last Build Diagnostics", "Saved Kotlin / build log");
					TextView tv = new TextView(act);
					tv.setText(lastLog);
					tv.setTypeface(Typeface.MONOSPACE);
					tv.setTextSize(11.5f);
					tv.setTextColor(th.fg);
					tv.setTextIsSelectable(true);
					ls.add(tv, 4).done("Close").show();
				}
			});
		}

		sheet.add(root, 2).done("Close").show();
	}

	private static void bindApkCard(final Activity act, final VTheme th, View cardView, final File apk, final Sheet parentSheet) {
		MaterialCardView card = cardView.findViewById(R.id.apk_card_root);
		M3Ui.styleCard(act, card, th, 16, false);

		ApkVault.SizeBreakdown bd = ApkVault.inspectBreakdown(apk);

		TextView nameTv = cardView.findViewById(R.id.apk_item_name);
		nameTv.setText(apk.getName());
		nameTv.setTextColor(th.fg);

		TextView metaTv = cardView.findViewById(R.id.apk_item_meta);
		metaTv.setText(BuildToolsPaths.formatBytes(apk.length()) + "  ·  " + bd.entryCount + " entries  ·  " + formatTime(apk.lastModified()));
		metaTv.setTextColor(th.muted);

		TextView badgeTv = cardView.findViewById(R.id.apk_item_badge);
		boolean releaseApk = apk.getName().toLowerCase(Locale.ROOT).contains("release");
		int badgeCol = releaseApk ? th.accent2 : th.accent;
		badgeTv.setText(releaseApk ? "RELEASE" : "DEBUG");
		badgeTv.setTextColor(badgeCol);
		GradientDrawable bg = new GradientDrawable();
		bg.setColor(M3Ui.alpha(badgeCol, 0x22));
		bg.setCornerRadius(M3Ui.dp(act, 8));
		badgeTv.setBackground(bg);

		LinearLayout bar = cardView.findViewById(R.id.apk_item_bar);
		renderBreakdownBar(act, th, bar, bd);

		TextView legend = cardView.findViewById(R.id.apk_item_legend);
		legend.setTextColor(th.muted);
		legend.setText("DEX " + bd.formatPercent(bd.dexBytes)
				+ "  ·  Res " + bd.formatPercent(bd.resBytes)
				+ (bd.nativeBytes > 0 ? "  ·  Native " + bd.formatPercent(bd.nativeBytes) : "")
				+ (bd.assetsBytes > 0 ? "  ·  Assets " + bd.formatPercent(bd.assetsBytes) : ""));

		MaterialButton btnInstall = cardView.findViewById(R.id.apk_btn_install);
		M3Ui.styleFilledButton(btnInstall, th, false);
		btnInstall.setOnClickListener(v -> ApkVault.installApk(act, apk));

		MaterialButton btnSave = cardView.findViewById(R.id.apk_btn_save);
		M3Ui.styleOutlinedButton(btnSave, th);
		btnSave.setOnClickListener(v -> ApkVault.saveToDownloadsWithFeedback(act, apk));

		MaterialButton btnShare = cardView.findViewById(R.id.apk_btn_share);
		M3Ui.styleOutlinedButton(btnShare, th);
		btnShare.setOnClickListener(v -> ApkVault.shareApk(act, apk));

		MaterialButton btnInspect = cardView.findViewById(R.id.apk_btn_inspect);
		M3Ui.styleTonalButton(btnInspect, th);
		btnInspect.setOnClickListener(v -> ApkInspectorUi.showFile(act, th, apk));
	}

	private static void renderBreakdownBar(Activity act, VTheme th, LinearLayout bar, ApkVault.SizeBreakdown bd) {
		bar.removeAllViews();
		long total = Math.max(1L, bd.totalBytes);
		long[] parts = {bd.dexBytes, bd.resBytes, bd.nativeBytes, bd.assetsBytes, bd.otherBytes};
		int[] colors = {th.accent, th.accent2, 0xFFF59E0B, 0xFFEC4899, th.muted};
		for (int i = 0; i < parts.length; i++) {
			if (parts[i] <= 0) continue;
			float w = Math.max(0.04f, parts[i] / (float) total);
			View seg = new View(act);
			GradientDrawable g = new GradientDrawable();
			g.setColor(colors[i]);
			g.setCornerRadius(M3Ui.dp(act, 3));
			seg.setBackground(g);
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, w);
			if (bar.getChildCount() > 0) lp.leftMargin = M3Ui.dp(act, 2);
			bar.addView(seg, lp);
		}
		if (bar.getChildCount() == 0) {
			View empty = new View(act);
			empty.setBackgroundColor(th.border);
			bar.addView(empty, new LinearLayout.LayoutParams(-1, -1));
		}
	}

	private static void addDiffRow(Activity act, VTheme th, LinearLayout box, String label, long delta) {
		LinearLayout row = new LinearLayout(act);
		row.setGravity(Gravity.CENTER_VERTICAL);
		row.setPadding(0, M3Ui.dp(act, 3), 0, M3Ui.dp(act, 3));

		TextView k = new TextView(act);
		k.setText(label);
		k.setTextColor(th.muted);
		k.setTextSize(12.5f);
		row.addView(k, new LinearLayout.LayoutParams(0, -2, 1f));

		TextView v = new TextView(act);
		v.setText(ApkVault.ApkDiff.formatDelta(delta));
		v.setTextSize(12.5f);
		v.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
		v.setTextColor(delta == 0 ? th.muted : delta < 0 ? 0xFF4ADE80 : th.warn);
		row.addView(v);
		box.addView(row);
	}

	private static void openPairPicker(Activity act, VTheme th, List<File> apks, int[] cmpIndices, Runnable onPick) {
		Sheet p1 = new Sheet(act, th).title("Pick Baseline (Older) APK", "Step 1 of 2");
		for (int i = 0; i < apks.size(); i++) {
			final int olderIdx = i;
			File f = apks.get(i);
			p1.option(f.getName() + " (" + BuildToolsPaths.formatBytes(f.length()) + ")", i == cmpIndices[0], () -> {
				Sheet p2 = new Sheet(act, th).title("Pick Target (Newer) APK", "Step 2 of 2");
				for (int j = 0; j < apks.size(); j++) {
					final int newerIdx = j;
					File f2 = apks.get(j);
					p2.option(f2.getName() + " (" + BuildToolsPaths.formatBytes(f2.length()) + ")", j == cmpIndices[1], () -> {
						cmpIndices[0] = olderIdx;
						cmpIndices[1] = newerIdx;
						onPick.run();
					});
				}
				p2.done("Cancel").show();
			});
		}
		p1.done("Cancel").show();
	}

	static List<File> collectUniqueApks(Activity act, File project) {
		LinkedHashMap<String, File> map = new LinkedHashMap<String, File>();
		for (File f : ApkVault.listApks(act)) {
			putUnique(map, f);
		}
		for (File f : ApkInspectorUi.findApks(project)) {
			putUnique(map, f);
		}
		ArrayList<File> out = new ArrayList<File>(map.values());
		Collections.sort(out, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
		return out;
	}

	private static void putUnique(LinkedHashMap<String, File> map, File f) {
		if (f == null || !f.isFile()) return;
		try {
			String key = f.getCanonicalPath();
			if (!map.containsKey(key)) map.put(key, f);
		} catch (Exception ignored) {
			String key = f.getAbsolutePath();
			if (!map.containsKey(key)) map.put(key, f);
		}
	}

	private static String formatTime(long ts) {
		long s = (System.currentTimeMillis() - ts) / 1000L;
		if (s < 60) return "just now";
		if (s < 3600) return (s / 60) + " min ago";
		if (s < 86400) return (s / 3600) + " h ago";
		return new SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(new Date(ts));
	}
}
