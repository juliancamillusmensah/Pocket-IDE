package com.pockide.environment;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;

/**
 * Liquid Glass bottom sheet for the Build Tools & Dependencies Manager.
 * Supports Option A (resumable Maven Central / Google Maven downloads),
 * Option B (manual single-package import via SAF), and Option C (offline bundle ZIP import).
 */
final class BuildToolsSheetUi {
	interface Host {
		void importSingle(BuildToolComponent component);
		void importBundle();
	}

	private static final int GREEN = 0xFF34C759;
	private static final int INFO = 0xFF38BDF8;
	private static final String CAT_ALL = "All";

	private final Activity act;
	private final VTheme th;
	private final BuildToolsManager manager;
	private final ExecutorService io;
	private final Host host;
	private final Handler main = new Handler(Looper.getMainLooper());

	private Sheet sheet;
	private LinearLayout listBox;
	private TextView kotlinSummary;
	private TextView cacheBtn;
	private String selectedCat = CAT_ALL;
	private final ArrayList<TextView> catChips = new ArrayList<TextView>();
	private final ArrayList<String> catKeys = new ArrayList<String>();
	private final Map<String, ProgressBar> bars = new HashMap<String, ProgressBar>();
	private final Map<String, TextView> states = new HashMap<String, TextView>();
	private final Map<String, String> lastError = new HashMap<String, String>();
	private boolean closed;

	private BuildToolsSheetUi(Activity act, VTheme th, ExecutorService io, Host host) {
		this.act = act;
		this.th = th;
		this.manager = new BuildToolsManager(act);
		this.io = io;
		this.host = host;
	}

	static void show(Activity act, VTheme th, ExecutorService io, Host host) {
		new BuildToolsSheetUi(act, th, io, host).open();
	}

	private int dp(int v) {
		return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f);
	}

	private static int alpha(int c, int a) {
		return (a << 24) | (c & 0x00FFFFFF);
	}

	private GradientDrawable box(int fill, int radDp, int stroke) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(dp(th.r(radDp)));
		if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
		return g;
	}

	private TextView tv(String t, int sp, int color, boolean bold) {
		TextView v = new TextView(act);
		v.setText(t);
		v.setTextSize(sp);
		v.setTextColor(color);
		if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
		return v;
	}

	private TextView chip(String label, boolean on, View.OnClickListener l) {
		TextView t = tv(label, 12, on ? th.onAccent : th.fg, on);
		t.setPadding(dp(11), dp(6), dp(11), dp(6));
		t.setBackground(box(on ? th.accent : th.surface, 10, on ? 0 : th.border));
		t.setOnClickListener(l);
		return t;
	}

	private TextView badge(String text, int color) {
		TextView t = tv(text, 10, color, true);
		t.setPadding(dp(7), dp(2), dp(7), dp(2));
		t.setBackground(box(alpha(color, 0x24), 6, 0));
		return t;
	}

	private void toast(String m) {
		Toast.makeText(act, m, Toast.LENGTH_SHORT).show();
	}

	private void open() {
		sheet = new Sheet(act, th).title("Build Tools Manager", "On-device Java + Kotlin toolchain & libraries");
		sheet.onClose(() -> closed = true);

		sheet.add(deviceCard(), 2);

		// Top action bar: Install Kotlin (Option A), Offline Bundle (Option C), Clean Cache
		HorizontalScrollView actScroll = new HorizontalScrollView(act);
		actScroll.setHorizontalScrollBarEnabled(false);
		LinearLayout actRow = new LinearLayout(act);
		actRow.setGravity(Gravity.CENTER_VERTICAL);

		TextView installKt = chip("Install Kotlin", true, v -> confirmInstallKotlin());
		actRow.addView(installKt);

		TextView offline = chip("Offline Bundle", false, v -> {
			if (host != null) {
				sheet.dismiss();
				host.importBundle();
			}
		});
		LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-2, -2);
		olp.leftMargin = dp(8);
		actRow.addView(offline, olp);

		cacheBtn = chip("Clean Cache (" + BuildToolsPaths.formatBytes(manager.cacheSizeBytes()) + ")", false, v -> {
			long bytes = manager.cacheSizeBytes();
			if (bytes == 0) {
				toast("Cache is already empty");
				return;
			}
			new AlertDialog.Builder(act)
					.setTitle("Clean download cache?")
					.setMessage("Removes " + BuildToolsPaths.formatBytes(bytes) + " of temporary downloads and extracted DEX caches. Installed compilers stay intact.")
					.setNegativeButton("Cancel", null)
					.setPositiveButton("Clean", (d, w) -> io.execute(() -> {
						manager.clearCache();
						main.post(() -> {
							if (closed) return;
							cacheBtn.setText("Clean Cache (0 B)");
							toast("Cache cleared");
						});
					})).show();
		});
		LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
		clp.leftMargin = dp(8);
		actRow.addView(cacheBtn, clp);

		actScroll.addView(actRow);
		sheet.add(actScroll, 10);

		// Category filter chips
		HorizontalScrollView catScroll = new HorizontalScrollView(act);
		catScroll.setHorizontalScrollBarEnabled(false);
		LinearLayout catRow = new LinearLayout(act);
		catRow.setGravity(Gravity.CENTER_VERTICAL);
		addCatChip(catRow, CAT_ALL);
		for (String cat : BuildToolComponent.CATEGORIES) addCatChip(catRow, cat);
		catScroll.addView(catRow);
		sheet.add(catScroll, 8);

		listBox = new LinearLayout(act);
		listBox.setOrientation(LinearLayout.VERTICAL);
		sheet.add(listBox, 8);

		renderList();
		sheet.done("Close").show();
	}

	private void addCatChip(LinearLayout row, String cat) {
		TextView c = chip(shortCat(cat), cat.equals(selectedCat), v -> {
			selectedCat = cat;
			styleCatChips();
			renderList();
		});
		catChips.add(c);
		catKeys.add(cat);
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
		lp.rightMargin = dp(6);
		row.addView(c, lp);
	}

	private static String shortCat(String cat) {
		if (BuildToolComponent.CAT_SDK.equals(cat)) return "SDK Tools";
		if (BuildToolComponent.CAT_JAVA.equals(cat)) return "Java";
		if (BuildToolComponent.CAT_KOTLIN.equals(cat)) return "Kotlin";
		if (BuildToolComponent.CAT_LIBS.equals(cat)) return "Libraries";
		if (BuildToolComponent.CAT_PACKAGING.equals(cat)) return "Packaging";
		if (BuildToolComponent.CAT_DOWNLOADED.equals(cat)) return "Downloaded";
		return cat;
	}

	private void styleCatChips() {
		for (int i = 0; i < catChips.size(); i++) {
			boolean on = catKeys.get(i).equals(selectedCat);
			TextView c = catChips.get(i);
			c.setTextColor(on ? th.onAccent : th.fg);
			c.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
			c.setBackground(box(on ? th.accent : th.surface, 10, on ? 0 : th.border));
		}
	}

	private View deviceCard() {
		DeviceCompat.Report r = DeviceCompat.inspect(act);
		LinearLayout card = new LinearLayout(act);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setPadding(dp(14), dp(12), dp(14), dp(12));
		card.setBackground(box(th.surface, 14, th.border));

		LinearLayout head = new LinearLayout(act);
		head.setGravity(Gravity.CENTER_VERTICAL);
		head.addView(tv("Device Compatibility", 14, th.fg, true), new LinearLayout.LayoutParams(0, -2, 1f));
		head.addView(badge(r.arm64 ? "ARM64" : r.primaryAbi, r.bit64 ? GREEN : th.warn));
		card.addView(head);

		TextView summary = tv(r.summaryLine() + " · " + BuildToolsPaths.formatBytes(r.totalRamBytes) + " RAM", 12, th.muted, false);
		summary.setPadding(0, dp(4), 0, 0);
		card.addView(summary);

		String nativeStatus = "AAPT2: " + (r.aapt2Executable ? "ready" : r.aapt2Present ? "no-exec" : "missing")
				+ " · ECJ: " + (r.ecjPresent ? "ready" : "missing")
				+ " · D8/R8: " + (r.r8Present ? "ready" : "missing")
				+ " · apksig: " + (r.apksigPresent ? "ready" : "missing");
		TextView nat = tv(nativeStatus, 11, th.muted, false);
		nat.setTypeface(Typeface.MONOSPACE);
		nat.setPadding(0, dp(4), 0, 0);
		card.addView(nat);

		kotlinSummary = tv("", 12, th.accent, true);
		kotlinSummary.setPadding(0, dp(6), 0, 0);
		card.addView(kotlinSummary);
		updateKotlinSummary();

		if (!r.kotlinMemoryRecommended()) {
			TextView warn = tv("Note: On-device Kotlin compilation works best on 64-bit devices with at least 2.5 GB RAM. Java builds stay fast on all devices.", 11, th.warn, false);
			warn.setPadding(0, dp(4), 0, 0);
			card.addView(warn);
		}
		return card;
	}

	private void updateKotlinSummary() {
		if (kotlinSummary == null) return;
		boolean ktReady = manager.isKotlinReady();
		if (ktReady) {
			kotlinSummary.setText("Java + Kotlin ready (kotlinc " + BuildToolsManager.KOTLIN_VERSION + ")");
			kotlinSummary.setTextColor(GREEN);
		} else {
			List<BuildToolComponent> miss = manager.missingKotlinComponents();
			long bytes = manager.totalDownloadBytes(miss);
			kotlinSummary.setText("Java ready · Kotlin compiler missing (" + miss.size() + " pkg, " + BuildToolsPaths.formatBytes(bytes) + ")");
			kotlinSummary.setTextColor(th.warn);
		}
	}

	private void confirmInstallKotlin() {
		List<BuildToolComponent> miss = manager.missingKotlinComponents();
		if (miss.isEmpty()) {
			toast("Kotlin compiler packages are already installed");
			return;
		}
		long bytes = manager.totalDownloadBytes(miss);
		StringBuilder sb = new StringBuilder("Downloads from official Maven Central (SHA-1/SHA-256 verified):\n\n");
		for (BuildToolComponent c : miss) {
			sb.append("• ").append(c.name).append(" (").append(BuildToolsPaths.formatBytes(c.approxBytes)).append(")\n");
		}
		sb.append("\nTotal download: ").append(BuildToolsPaths.formatBytes(bytes));
		sb.append("\nKeep at least ").append(BuildToolsPaths.formatBytes(bytes + 50L * 1024L * 1024L)).append(" free.");

		new AlertDialog.Builder(act)
				.setTitle("Install Kotlin Compiler?")
				.setMessage(sb.toString())
				.setNegativeButton("Cancel", null)
				.setPositiveButton("Download All", (d, w) -> downloadBatch(miss))
				.show();
	}

	private void downloadBatch(List<BuildToolComponent> list) {
		io.execute(() -> {
			int ok = 0;
			for (BuildToolComponent c : list) {
				if (manager.activeDownload(c.id) != null) continue;
				try {
					boolean done = manager.downloadAndInstall(c, progressListener());
					if (done) ok++;
				} catch (Exception e) {
					lastError.put(c.id, e.getMessage());
					ConsoleLog.error("BuildTools", c.name + ": " + e.getMessage());
					main.post(() -> {
						if (closed) return;
						toast(c.name + " failed: " + e.getMessage());
						renderList();
					});
				}
			}
			final int finished = ok;
			main.post(() -> {
				if (closed) return;
				updateKotlinSummary();
				if (cacheBtn != null) cacheBtn.setText("Clean Cache (" + BuildToolsPaths.formatBytes(manager.cacheSizeBytes()) + ")");
				renderList();
				if (finished > 0) toast("Installed " + finished + " package(s)");
			});
		});
	}

	private void startDownload(BuildToolComponent c) {
		if (manager.activeDownload(c.id) != null) return;
		lastError.remove(c.id);
		io.execute(() -> {
			try {
				manager.downloadAndInstall(c, progressListener());
			} catch (Exception e) {
				lastError.put(c.id, e.getMessage());
				ConsoleLog.error("BuildTools", c.name + ": " + e.getMessage());
				main.post(() -> {
					if (closed) return;
					toast("Download failed: " + e.getMessage());
				});
			}
			main.post(() -> {
				if (closed) return;
				updateKotlinSummary();
				if (cacheBtn != null) cacheBtn.setText("Clean Cache (" + BuildToolsPaths.formatBytes(manager.cacheSizeBytes()) + ")");
				renderList();
			});
		});
		main.postDelayed(this::renderList, 120);
	}

	private BuildToolsManager.ProgressListener progressListener() {
		return new BuildToolsManager.ProgressListener() {
			@Override
			public void onProgress(String componentId, long downloaded, long total, String message) {
				main.post(() -> {
					if (closed) return;
					ProgressBar pb = bars.get(componentId);
					if (pb != null && total > 0) {
						pb.setIndeterminate(false);
						pb.setProgress((int) Math.min(100, (downloaded * 100L) / total));
					}
					TextView st = states.get(componentId);
					if (st != null) {
						st.setText("Downloading " + BuildToolsPaths.formatBytes(downloaded) + " / " + BuildToolsPaths.formatBytes(total));
					}
				});
			}

			@Override
			public void onStateChanged(String componentId, String state, String detail) {
				main.post(() -> {
					if (closed) return;
					TextView st = states.get(componentId);
					if (st != null) st.setText(detail != null ? state + " · " + detail : state);
					if ("Paused".equals(state) || "Cancelled".equals(state) || "Installed".equals(state)) {
						updateKotlinSummary();
						renderList();
					}
				});
			}
		};
	}

	private void renderList() {
		if (closed || listBox == null) return;
		listBox.removeAllViews();
		bars.clear();
		states.clear();

		List<BuildToolComponent> items = new ArrayList<BuildToolComponent>();
		for (BuildToolComponent c : BuildToolsManager.catalog()) {
			int st = manager.statusOf(c);
			if (CAT_ALL.equals(selectedCat)) {
				items.add(c);
			} else if (BuildToolComponent.CAT_DOWNLOADED.equals(selectedCat)) {
				if (st == BuildToolComponent.STATUS_INSTALLED || st == BuildToolComponent.STATUS_UPDATE) items.add(c);
			} else if (c.category.equals(selectedCat)) {
				items.add(c);
			}
		}

		if (items.isEmpty()) {
			TextView empty = tv(BuildToolComponent.CAT_DOWNLOADED.equals(selectedCat)
					? "No downloaded or manually imported packages yet. Bundled tools are already active."
					: "No components in this category.", 13, th.muted, false);
			empty.setPadding(dp(8), dp(14), dp(8), dp(14));
			listBox.addView(empty);
			return;
		}

		for (BuildToolComponent c : items) {
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
			lp.bottomMargin = dp(8);
			listBox.addView(componentCard(c), lp);
		}
	}

	private View componentCard(final BuildToolComponent c) {
		final int status = manager.statusOf(c);
		final BuildToolsManager.ActiveDownload active = manager.activeDownload(c.id);
		final String instVer = manager.installedVersion(c.id);
		final String sha = manager.installedSha256(c.id);

		LinearLayout card = new LinearLayout(act);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setPadding(dp(14), dp(12), dp(14), dp(12));
		card.setBackground(box(th.surface, 14, active != null ? th.accent : th.border));

		// Header row: Name + status badge
		LinearLayout head = new LinearLayout(act);
		head.setGravity(Gravity.CENTER_VERTICAL);
		TextView title = tv(c.name, 14, th.fg, true);
		head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
		int bColor = status == BuildToolComponent.STATUS_INSTALLED ? GREEN
				: status == BuildToolComponent.STATUS_BUNDLED ? INFO
				: status == BuildToolComponent.STATUS_UPDATE ? th.accent
				: status == BuildToolComponent.STATUS_IMPORT_ONLY ? th.muted
				: th.warn;
		head.addView(badge(active != null ? active.state : BuildToolComponent.statusLabel(status), active != null ? th.accent : bColor));
		card.addView(head);

		// Version + size line
		String verLine = "v" + (instVer != null ? instVer : (c.isBundled() ? c.bundledVersion : c.latestVersion));
		if (instVer != null && !instVer.equals(c.latestVersion) && c.canDownload()) verLine += " → v" + c.latestVersion;
		if (c.approxBytes > 0) verLine += " · " + BuildToolsPaths.formatBytes(c.approxBytes);
		if (c.requiredForKotlin) verLine += " · Kotlin";
		TextView meta = tv(verLine, 11, th.muted, false);
		meta.setTypeface(Typeface.MONOSPACE);
		meta.setPadding(0, dp(3), 0, 0);
		card.addView(meta);

		if (c.note.length() > 0) {
			TextView note = tv(c.note, 12, th.muted, false);
			note.setPadding(0, dp(4), 0, 0);
			card.addView(note);
		}

		if (sha != null && sha.length() >= 12) {
			TextView ver = tv("SHA-256: " + sha.substring(0, 12) + "…", 10, GREEN, false);
			ver.setTypeface(Typeface.MONOSPACE);
			ver.setPadding(0, dp(3), 0, 0);
			card.addView(ver);
		}

		String err = lastError.get(c.id);
		if (err != null && active == null) {
			TextView ev = tv("Error: " + err, 11, th.error, false);
			ev.setPadding(0, dp(4), 0, 0);
			card.addView(ev);
		}

		// Active progress bar
		if (active != null) {
			ProgressBar pb = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
			pb.setMax(100);
			if (active.total > 0) {
				pb.setIndeterminate(false);
				pb.setProgress((int) Math.min(100, (active.downloaded * 100L) / active.total));
			} else {
				pb.setIndeterminate(true);
			}
			LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
			plp.topMargin = dp(8);
			card.addView(pb, plp);
			bars.put(c.id, pb);

			TextView st = tv(active.state + " " + BuildToolsPaths.formatBytes(active.downloaded) + (active.total > 0 ? " / " + BuildToolsPaths.formatBytes(active.total) : ""), 11, th.accent, false);
			st.setPadding(0, dp(2), 0, 0);
			card.addView(st);
			states.put(c.id, st);
		}

		// Action row
		LinearLayout actions = new LinearLayout(act);
		actions.setGravity(Gravity.CENTER_VERTICAL);
		LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
		alp.topMargin = dp(8);

		if (active != null) {
			actions.addView(chip(active.paused.get() ? "Paused" : "Pause", false, v -> {
				manager.pause(c.id);
				renderList();
			}));
			TextView cancelBtn = chip("Cancel", false, v -> {
				manager.cancel(c.id);
				renderList();
			});
			LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
			clp.leftMargin = dp(6);
			actions.addView(cancelBtn, clp);
			card.addView(actions, alp);
			return card;
		}

		if (c.canDownload() && (status == BuildToolComponent.STATUS_MISSING || status == BuildToolComponent.STATUS_UPDATE || status == BuildToolComponent.STATUS_BUNDLED)) {
			boolean partial = manager.hasPartial(c);
			String label = partial ? "Resume" : err != null ? "Retry" : status == BuildToolComponent.STATUS_UPDATE ? "Update" : status == BuildToolComponent.STATUS_BUNDLED ? "Get Standalone" : "Install";
			actions.addView(chip(label, partial || status == BuildToolComponent.STATUS_MISSING || status == BuildToolComponent.STATUS_UPDATE, v -> startDownload(c)));
		}

		if (status == BuildToolComponent.STATUS_IMPORT_ONLY || c.canDownload()) {
			TextView imp = chip("Import", status == BuildToolComponent.STATUS_IMPORT_ONLY, v -> {
				if (host != null) {
					sheet.dismiss();
					host.importSingle(c);
				}
			});
			LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-2, -2);
			if (actions.getChildCount() > 0) ilp.leftMargin = dp(6);
			actions.addView(imp, ilp);
		}

		if (status == BuildToolComponent.STATUS_INSTALLED || status == BuildToolComponent.STATUS_UPDATE) {
			TextView rem = chip("Remove", false, v -> new AlertDialog.Builder(act)
					.setTitle("Remove " + c.name + "?")
					.setMessage("Deletes the installed file from AndroidBuildTools/. Bundled fallbacks remain unaffected.")
					.setNegativeButton("Cancel", null)
					.setPositiveButton("Remove", (d, w) -> {
						manager.removeComponent(c.id);
						updateKotlinSummary();
						renderList();
						toast("Removed " + c.name);
					}).show());
			LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
			if (actions.getChildCount() > 0) rlp.leftMargin = dp(6);
			actions.addView(rem, rlp);
		}

		if (actions.getChildCount() > 0) card.addView(actions, alp);
		return card;
	}
}
