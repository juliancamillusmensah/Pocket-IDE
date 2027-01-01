package com.pockide.environment;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.divider.MaterialDivider;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;

/**
 * Material 3 XML bottom sheet for the Build Tools & Dependencies Manager.
 * Supports Option A (resumable Maven Central / Google Maven downloads),
 * Option B (manual single-package import via SAF), and Option C (offline bundle ZIP import).
 */
final class BuildToolsSheetUi {
	interface Host {
		void importSingle(BuildToolComponent component);
		void importBundle();
	}

	private static final int GREEN = 0xFF2EBD59;
	private static final int INFO = 0xFF60A5FA;
	private static final String CAT_ALL = "All";

	private final Activity act;
	private final Context m3Ctx;
	private final VTheme th;
	private final BuildToolsManager manager;
	private final ExecutorService io;
	private final Host host;
	private final Handler main = new Handler(Looper.getMainLooper());

	private Sheet sheet;
	private LinearLayout listBox;
	private TextView kotlinSummary;
	private MaterialButton cacheBtn;
	private String selectedCat = CAT_ALL;
	private final ArrayList<Chip> catChips = new ArrayList<Chip>();
	private final ArrayList<String> catKeys = new ArrayList<String>();
	private final Map<String, ProgressBar> bars = new HashMap<String, ProgressBar>();
	private final Map<String, TextView> states = new HashMap<String, TextView>();
	private final Map<String, String> lastError = new HashMap<String, String>();
	private boolean closed;

	private BuildToolsSheetUi(Activity act, VTheme th, ExecutorService io, Host host) {
		this.act = act;
		this.m3Ctx = M3Ui.themedContext(act);
		this.th = th;
		this.manager = new BuildToolsManager(act);
		this.io = io;
		this.host = host;
	}

	static void show(Activity act, VTheme th, ExecutorService io, Host host) {
		new BuildToolsSheetUi(act, th, io, host).open();
	}

	private int dp(int v) {
		return M3Ui.dp(act, v);
	}

	private static int alpha(int c, int a) {
		return M3Ui.alpha(c, a);
	}

	private GradientDrawable box(int fill, int radDp, int stroke) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(dp(th.r(radDp)));
		if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
		return g;
	}

	private TextView tv(String t, int sp, int color, boolean bold) {
		TextView v = new TextView(m3Ctx);
		v.setText(t);
		v.setTextSize(sp);
		v.setTextColor(color);
		if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
		return v;
	}

	private TextView badge(String text, int color) {
		TextView t = tv(text, 10, color, true);
		t.setPadding(dp(7), dp(3), dp(7), dp(3));
		t.setBackground(box(alpha(color, 0x24), 6, 0));
		return t;
	}

	private MaterialButton actionBtn(String label, boolean filled, boolean danger, View.OnClickListener l) {
		MaterialButton b = filled
				? new MaterialButton(m3Ctx)
				: new MaterialButton(m3Ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
		b.setText(label);
		b.setTextSize(12);
		b.setMinimumHeight(dp(48));
		b.setMinHeight(dp(48));
		if (filled) M3Ui.styleFilledButton(b, th, danger);
		else {
			M3Ui.styleOutlinedButton(b, th);
			if (danger) b.setTextColor(th.error);
		}
		b.setOnClickListener(l);
		return b;
	}

	private void toast(String m) {
		Toast.makeText(act, m, Toast.LENGTH_SHORT).show();
	}

	private void open() {
		sheet = new Sheet(act, th).title("Build Tools Manager", "On-device Java + Kotlin toolchain & libraries");
		sheet.onClose(() -> closed = true);

		View root = M3Ui.inflate(act, R.layout.sheet_build_tools_m3, null, false);
		bindDeviceCard(root);

		MaterialButton installKt = root.findViewById(R.id.bt_install_kotlin_btn);
		MaterialButton offlineBtn = root.findViewById(R.id.bt_offline_bundle_btn);
		cacheBtn = root.findViewById(R.id.bt_clean_cache_btn);
		LinearLayout catRow = root.findViewById(R.id.bt_cat_row);
		MaterialDivider div = root.findViewById(R.id.bt_divider);
		listBox = root.findViewById(R.id.bt_list_box);

		M3Ui.styleFilledButton(installKt, th);
		installKt.setOnClickListener(v -> confirmInstallKotlin());

		M3Ui.styleOutlinedButton(offlineBtn, th);
		offlineBtn.setOnClickListener(v -> {
			if (host != null) {
				sheet.dismiss();
				host.importBundle();
			}
		});

		M3Ui.styleOutlinedButton(cacheBtn, th);
		cacheBtn.setText("Clean Cache (" + BuildToolsPaths.formatBytes(manager.cacheSizeBytes()) + ")");
		cacheBtn.setOnClickListener(v -> {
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

		M3Ui.styleDivider(div, th);
		addCatChip(catRow, CAT_ALL);
		for (String cat : BuildToolComponent.CATEGORIES) addCatChip(catRow, cat);

		renderList();
		sheet.add(root, 2).done("Close").show();
	}

	private void bindDeviceCard(View root) {
		DeviceCompat.Report r = DeviceCompat.inspect(act);
		MaterialCardView card = root.findViewById(R.id.bt_device_card);
		M3Ui.styleElevatedCard(m3Ctx, card, th, 14);

		TextView title = root.findViewById(R.id.bt_device_title);
		TextView abi = root.findViewById(R.id.bt_device_abi);
		TextView summary = root.findViewById(R.id.bt_device_summary);
		TextView nat = root.findViewById(R.id.bt_device_native);
		kotlinSummary = root.findViewById(R.id.bt_kotlin_summary);
		TextView warn = root.findViewById(R.id.bt_kotlin_warn);

		title.setTextColor(th.fg);
		int abiCol = r.bit64 ? GREEN : th.warn;
		abi.setText(r.arm64 ? "ARM64" : r.primaryAbi);
		abi.setTextColor(abiCol);
		abi.setBackground(box(alpha(abiCol, 0x24), 6, 0));

		summary.setText(r.summaryLine() + " · " + BuildToolsPaths.formatBytes(r.totalRamBytes) + " RAM");
		summary.setTextColor(th.muted);

		String nativeStatus = "AAPT2: " + (r.aapt2Executable ? "ready" : r.aapt2Present ? "no-exec" : "missing")
				+ " · ECJ: " + (r.ecjPresent ? "ready" : "missing")
				+ " · D8/R8: " + (r.r8Present ? "ready" : "missing")
				+ " · apksig: " + (r.apksigPresent ? "ready" : "missing");
		nat.setText(nativeStatus);
		nat.setTextColor(th.muted);

		updateKotlinSummary();
		if (!r.kotlinMemoryRecommended()) {
			warn.setVisibility(View.VISIBLE);
			warn.setTextColor(th.warn);
		}
	}

	private void addCatChip(LinearLayout row, String cat) {
		Chip c = M3Ui.makeChip(act, th, shortCat(cat), cat.equals(selectedCat), v -> {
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
			M3Ui.styleChip(act, catChips.get(i), th, catKeys.get(i).equals(selectedCat));
		}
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

		MaterialCardView cardView = new MaterialCardView(m3Ctx);
		M3Ui.styleCard(m3Ctx, cardView, th, 14, active != null);

		LinearLayout card = new LinearLayout(m3Ctx);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setPadding(dp(14), dp(12), dp(14), dp(12));

		LinearLayout head = new LinearLayout(m3Ctx);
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

		if (active != null) {
			ProgressBar pb = new ProgressBar(m3Ctx, null, android.R.attr.progressBarStyleHorizontal);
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

		LinearLayout actions = new LinearLayout(m3Ctx);
		actions.setGravity(Gravity.CENTER_VERTICAL);
		LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
		alp.topMargin = dp(8);

		if (active != null) {
			actions.addView(actionBtn(active.paused.get() ? "Paused" : "Pause", false, false, v -> {
				manager.pause(c.id);
				renderList();
			}));
			MaterialButton cancelBtn = actionBtn("Cancel", false, true, v -> {
				manager.cancel(c.id);
				renderList();
			});
			LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
			clp.leftMargin = dp(6);
			actions.addView(cancelBtn, clp);
			card.addView(actions, alp);
			cardView.addView(card);
			return cardView;
		}

		if (c.canDownload() && (status == BuildToolComponent.STATUS_MISSING || status == BuildToolComponent.STATUS_UPDATE || status == BuildToolComponent.STATUS_BUNDLED)) {
			boolean partial = manager.hasPartial(c);
			String label = partial ? "Resume" : err != null ? "Retry" : status == BuildToolComponent.STATUS_UPDATE ? "Update" : status == BuildToolComponent.STATUS_BUNDLED ? "Get Standalone" : "Install";
			boolean primary = partial || status == BuildToolComponent.STATUS_MISSING || status == BuildToolComponent.STATUS_UPDATE;
			actions.addView(actionBtn(label, primary, false, v -> startDownload(c)));
		}

		if (status == BuildToolComponent.STATUS_IMPORT_ONLY || c.canDownload()) {
			MaterialButton imp = actionBtn("Import", status == BuildToolComponent.STATUS_IMPORT_ONLY, false, v -> {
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
			MaterialButton rem = actionBtn("Remove", false, true, v -> new AlertDialog.Builder(act)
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
		cardView.addView(card);
		return cardView;
	}
}
