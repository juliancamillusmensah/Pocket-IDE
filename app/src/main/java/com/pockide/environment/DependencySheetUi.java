package com.pockide.environment;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.divider.MaterialDivider;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;

/**
 * Material 3 XML Dependency Manager sheet: inspect declared Gradle / TOML libraries,
 * detect duplicate/conflicting versions and preset updates, filter curated presets by category,
 * edit versions inline, search Maven Central & Google Maven live, and auto-sync resolved cache.
 */
final class DependencySheetUi {

	interface Callback {
		void onGradleModified(File gradleFile, String message);
	}

	static final class DepAlert {
		static final int KIND_CONFLICT = 0;
		static final int KIND_UPDATE = 1;

		final int kind;
		final String group;
		final String artifact;
		final String currentVersion;
		final String targetVersion;
		final String message;

		DepAlert(int kind, String group, String artifact, String currentVersion, String targetVersion, String message) {
			this.kind = kind;
			this.group = group;
			this.artifact = artifact;
			this.currentVersion = currentVersion;
			this.targetVersion = targetVersion;
			this.message = message;
		}
	}

	private static final String[] CATEGORIES = {"All", "Compose", "Network", "Data", "Async", "JSON", "Testing", "Utility"};

	private DependencySheetUi() {}

	static int compareVersions(String a, String b) {
		if (a == null) a = "";
		if (b == null) b = "";
		String[] pa = a.replaceAll("[^0-9.]", "").split("\\.");
		String[] pb = b.replaceAll("[^0-9.]", "").split("\\.");
		int max = Math.max(pa.length, pb.length);
		for (int i = 0; i < max; i++) {
			int va = i < pa.length && !pa[i].isEmpty() ? parseSafeInt(pa[i]) : 0;
			int vb = i < pb.length && !pb[i].isEmpty() ? parseSafeInt(pb[i]) : 0;
			if (va != vb) return Integer.compare(va, vb);
		}
		return a.compareTo(b);
	}

	private static int parseSafeInt(String s) {
		try {
			return Integer.parseInt(s);
		} catch (Exception e) {
			return 0;
		}
	}

	/** Detects duplicate group:artifact version conflicts and outdated preset library versions. */
	static List<DepAlert> detectHealthAlerts(List<MavenLibs.DeclaredDep> deps) {
		ArrayList<DepAlert> out = new ArrayList<DepAlert>();
		if (deps == null || deps.isEmpty()) return out;

		Map<String, List<MavenLibs.DeclaredDep>> byCoord = new LinkedHashMap<String, List<MavenLibs.DeclaredDep>>();
		for (MavenLibs.DeclaredDep d : deps) {
			String key = d.group + ":" + d.artifact;
			List<MavenLibs.DeclaredDep> list = byCoord.get(key);
			if (list == null) {
				list = new ArrayList<MavenLibs.DeclaredDep>();
				byCoord.put(key, list);
			}
			list.add(d);
		}

		for (Map.Entry<String, List<MavenLibs.DeclaredDep>> e : byCoord.entrySet()) {
			List<MavenLibs.DeclaredDep> groupDeps = e.getValue();
			if (groupDeps.size() > 1) {
				HashSet<String> vers = new HashSet<String>();
				String highest = "";
				for (MavenLibs.DeclaredDep d : groupDeps) {
					vers.add(d.version);
					if (highest.isEmpty() || compareVersions(d.version, highest) > 0) highest = d.version;
				}
				MavenLibs.DeclaredDep first = groupDeps.get(0);
				String msg = vers.size() > 1
						? "Conflicting versions declared for " + e.getKey() + ": " + String.join(" vs ", vers)
						: "Duplicate declaration for " + e.getKey() + " (" + groupDeps.size() + "x)";
				out.add(new DepAlert(DepAlert.KIND_CONFLICT, first.group, first.artifact, first.version, highest, msg));
			}
		}

		for (MavenLibs.DeclaredDep d : deps) {
			if (d.isPlatform || d.version == null || d.version.isEmpty() || "BOM".equals(d.version) || "catalog".equals(d.version)) continue;
			for (MavenLibs.Preset p : MavenLibs.PRESETS) {
				if (p.group.equals(d.group) && p.artifact.equals(d.artifact) && !p.version.isEmpty()) {
					if (compareVersions(p.version, d.version) > 0) {
						out.add(new DepAlert(
								DepAlert.KIND_UPDATE,
								d.group,
								d.artifact,
								d.version,
								p.version,
								d.artifact + " update available: " + d.version + " → " + p.version));
					}
				}
			}
		}
		return out;
	}

	static void show(final Activity act, final VTheme th, final ExecutorService io,
					 final File projectDir, final Callback cb) {
		if (projectDir == null) return;
		final File gradle = MavenLibs.gradleFile(projectDir);
		if (gradle == null) {
			Toast.makeText(act, "No build.gradle with a dependencies block found", Toast.LENGTH_SHORT).show();
			return;
		}
		final Context m3Ctx = M3Ui.themedContext(act);
		final Handler main = new Handler(Looper.getMainLooper());
		final Sheet sh = new Sheet(act, th).title("Dependency Manager",
				Fs.rel(projectDir, gradle) + "  ·  Auto-Sync Cache & Conflict Checker");

		View root = M3Ui.inflate(act, R.layout.sheet_dependencies_m3, null, false);
		MaterialCardView syncCard = root.findViewById(R.id.deps_sync_card);
		final TextView syncStatusTv = root.findViewById(R.id.deps_sync_status);
		MaterialButton syncNowBtn = root.findViewById(R.id.deps_sync_btn);
		final MaterialCardView healthCard = root.findViewById(R.id.deps_health_card);
		final LinearLayout healthBox = root.findViewById(R.id.deps_health_box);
		final EditText queryInput = root.findViewById(R.id.deps_query_input);
		MaterialButton searchBtn = root.findViewById(R.id.deps_search_btn);
		final LinearLayout resultsBox = root.findViewById(R.id.deps_results_box);
		TextView presetsLabel = root.findViewById(R.id.deps_presets_label);
		final LinearLayout catRow = root.findViewById(R.id.deps_cat_row);
		final LinearLayout presetsRow = root.findViewById(R.id.deps_presets_row);
		MaterialDivider div = root.findViewById(R.id.deps_divider);
		TextView declaredLabel = root.findViewById(R.id.deps_declared_label);
		final LinearLayout declaredBox = root.findViewById(R.id.deps_declared_box);

		M3Ui.styleElevatedCard(m3Ctx, syncCard, th, 14);
		syncStatusTv.setTextColor(th.fg);
		M3Ui.styleTonalButton(syncNowBtn, th);
		M3Ui.styleCard(m3Ctx, healthCard, th, 14, false);
		M3Ui.styleInput(m3Ctx, queryInput, th, 12);
		M3Ui.styleFilledButton(searchBtn, th);
		presetsLabel.setTextColor(th.muted);
		M3Ui.styleDivider(div, th);
		declaredLabel.setText("DECLARED IN " + gradle.getName().toUpperCase(java.util.Locale.ROOT) + " (TAP VERSION TO EDIT)");
		declaredLabel.setTextColor(th.muted);

		final String[] selectedCategory = {"All"};

		final Runnable runAutoSync = () -> {
			syncStatusTv.setText("Syncing Maven cache…");
			syncStatusTv.setTextColor(th.accent);
			io.execute(() -> {
				try {
					File work = new File(act.getCacheDir(), "localbuild/" + projectDir.getName().replaceAll("[^A-Za-z0-9._-]", "_"));
					work.mkdirs();
					PcProject p = new PcProject();
					p.workDir = work;
					if (!PcMavenResolver.hasDependencies(projectDir)) {
						main.post(() -> {
							syncStatusTv.setText("No external Maven dependencies to resolve.");
							syncStatusTv.setTextColor(th.muted);
						});
						return;
					}
					final int resolved = PcMavenResolver.resolve(projectDir, work, p, new PcLog() {
						@Override public void d(String tag, String m) {}
						@Override public void w(String tag, String m) {}
						@Override public void e(String tag, String m) {}
						@Override public void progress(final String m) {
							main.post(() -> syncStatusTv.setText(m));
						}
					});
					main.post(() -> {
						syncStatusTv.setText("Synced " + resolved + " artifact(s) ready for build.");
						syncStatusTv.setTextColor(th.accent);
					});
				} catch (final Throwable ex) {
					main.post(() -> {
						syncStatusTv.setText("Sync warning: " + ex.getMessage());
						syncStatusTv.setTextColor(th.error);
					});
				}
			});
		};
		syncNowBtn.setOnClickListener(v -> runAutoSync.run());

		final Runnable[] refreshUi = {null};

		final java.util.function.Consumer<MavenLibs.Hit> addHit = hit -> {
			String text = Fs.read(gradle);
			String coordLine = MavenLibs.line(gradle, hit.coord(), false);
			String out = MavenLibs.insert(text, coordLine, hit.group, hit.artifact);
			if (out == null) {
				Toast.makeText(act, "Already in " + gradle.getName(), Toast.LENGTH_SHORT).show();
				return;
			}
			Fs.write(gradle, out);
			String label = hit.version != null && hit.version.length() > 0 ? hit.artifact + " " + hit.version : hit.artifact;
			if (cb != null) cb.onGradleModified(gradle, "Added " + label);
			Toast.makeText(act, "Added " + label + " · auto-syncing", Toast.LENGTH_SHORT).show();
			if (refreshUi[0] != null) refreshUi[0].run();
			runAutoSync.run();
		};

		refreshUi[0] = () -> {
			declaredBox.removeAllViews();
			presetsRow.removeAllViews();
			catRow.removeAllViews();
			healthBox.removeAllViews();

			for (final String cat : CATEGORIES) {
				boolean on = cat.equals(selectedCategory[0]);
				Chip chip = M3Ui.makeChip(act, th, cat, on, v -> {
					selectedCategory[0] = cat;
					refreshUi[0].run();
				});
				LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
				clp.rightMargin = M3Ui.dp(act, 6);
				catRow.addView(chip, clp);
			}

			ArrayList<MavenLibs.DeclaredDep> deps = MavenLibs.parseDeclared(projectDir);
			List<DepAlert> alerts = detectHealthAlerts(deps);
			if (alerts.isEmpty()) {
				healthCard.setVisibility(View.GONE);
			} else {
				healthCard.setVisibility(View.VISIBLE);
				boolean hasConflict = false;
				for (DepAlert a : alerts) if (a.kind == DepAlert.KIND_CONFLICT) { hasConflict = true; break; }
				healthCard.setStrokeColor(hasConflict ? th.warn : th.accent);

				TextView hdr = tv(m3Ctx, hasConflict ? "Dependency Warnings & Updates (" + alerts.size() + ")" : "Available Updates (" + alerts.size() + ")",
						12.5f, hasConflict ? th.warn : th.accent, true);
				healthBox.addView(hdr);

				for (final DepAlert alert : alerts) {
					LinearLayout aRow = new LinearLayout(m3Ctx);
					aRow.setGravity(Gravity.CENTER_VERTICAL);
					aRow.setPadding(0, M3Ui.dp(act, 6), 0, 0);
					TextView msg = tv(m3Ctx, "• " + alert.message, 12, th.fg, false);
					aRow.addView(msg, new LinearLayout.LayoutParams(0, -2, 1f));
					if (alert.kind == DepAlert.KIND_UPDATE) {
						MaterialButton upBtn = new MaterialButton(m3Ctx);
						upBtn.setText("Update");
						upBtn.setMinimumHeight(M3Ui.dp(act, 48));
						upBtn.setMinHeight(M3Ui.dp(act, 48));
						M3Ui.styleTonalButton(upBtn, th);
						upBtn.setOnClickListener(v -> {
							String out = MavenLibs.replaceVersion(Fs.read(gradle), alert.group, alert.artifact, alert.targetVersion);
							if (out != null) {
								Fs.write(gradle, out);
								if (cb != null) cb.onGradleModified(gradle, "Updated " + alert.artifact + " -> " + alert.targetVersion);
								Toast.makeText(act, "Updated " + alert.artifact + " to " + alert.targetVersion, Toast.LENGTH_SHORT).show();
								refreshUi[0].run();
								runAutoSync.run();
							} else {
								Toast.makeText(act, "Edit " + gradle.getName() + " or libs.versions.toml to update", Toast.LENGTH_SHORT).show();
							}
						});
						aRow.addView(upBtn);
					}
					healthBox.addView(aRow);
				}
			}

			HashSet<String> present = new HashSet<String>();
			for (final MavenLibs.DeclaredDep dep : deps) {
				present.add(dep.group + ":" + dep.artifact);
				MaterialCardView rowCard = new MaterialCardView(m3Ctx);
				M3Ui.styleCard(m3Ctx, rowCard, th, 14, false);
				LinearLayout row = new LinearLayout(m3Ctx);
				row.setGravity(Gravity.CENTER_VERTICAL);
				row.setPadding(M3Ui.dp(act, 12), M3Ui.dp(act, 10), M3Ui.dp(act, 8), M3Ui.dp(act, 10));

				LinearLayout mid = new LinearLayout(m3Ctx);
				mid.setOrientation(LinearLayout.VERTICAL);
				LinearLayout top = new LinearLayout(m3Ctx);
				top.setGravity(Gravity.CENTER_VERTICAL);
				TextView title = tv(m3Ctx, dep.artifact, 14, th.fg, true);
				title.setSingleLine(true);
				title.setEllipsize(TextUtils.TruncateAt.END);
				top.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

				String badgeText = dep.isPlatform ? "BOM · " + dep.version
						: (dep.alias.length() > 0 ? dep.alias + " · " + dep.version : dep.version);
				TextView badge = M3Ui.makePillChip(act, th, badgeText, false, null);
				badge.setTextSize(10.5f);
				if (!dep.isPlatform && dep.alias.isEmpty() && !"BOM".equals(dep.version)) {
					badge.setOnClickListener(v -> promptEditVersion(act, th, gradle, dep, cb, refreshUi[0], runAutoSync));
				}
				top.addView(badge);
				mid.addView(top);

				TextView sub = tv(m3Ctx, dep.group + "  (" + dep.config + ")", 11, th.muted, false);
				sub.setSingleLine(true);
				sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
				sub.setPadding(0, M3Ui.dp(act, 3), 0, 0);
				mid.addView(sub);
				row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

				MaterialButton rm = new MaterialButton(m3Ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
				rm.setText("Remove");
				rm.setMinimumHeight(M3Ui.dp(act, 48));
				rm.setMinHeight(M3Ui.dp(act, 48));
				M3Ui.styleOutlinedButton(rm, th);
				rm.setTextColor(th.error);
				rm.setOnClickListener(v -> {
					String updated = MavenLibs.remove(Fs.read(gradle), dep.group, dep.artifact, dep.alias);
					if (updated != null) {
						Fs.write(gradle, updated);
						if (cb != null) cb.onGradleModified(gradle, "Removed " + dep.artifact);
						Toast.makeText(act, "Removed " + dep.artifact, Toast.LENGTH_SHORT).show();
						refreshUi[0].run();
						runAutoSync.run();
					} else {
						Toast.makeText(act, "Edit " + gradle.getName() + " directly to remove this line", Toast.LENGTH_SHORT).show();
					}
				});
				LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
				rlp.leftMargin = M3Ui.dp(act, 8);
				row.addView(rm, rlp);

				rowCard.addView(row);
				LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
				clp.topMargin = M3Ui.dp(act, 8);
				declaredBox.addView(rowCard, clp);
			}
			if (deps.isEmpty()) {
				declaredBox.addView(tv(m3Ctx, "No dependencies declared yet.", 13, th.muted, false));
			}

			for (final MavenLibs.Preset p : MavenLibs.PRESETS) {
				if (!"All".equals(selectedCategory[0]) && !selectedCategory[0].equalsIgnoreCase(p.category)) continue;
				boolean already = present.contains(p.group + ":" + p.artifact);
				MaterialCardView pCard = new MaterialCardView(m3Ctx);
				M3Ui.styleCard(m3Ctx, pCard, th, 14, already);
				if (already) pCard.setCardBackgroundColor(M3Ui.alpha(th.accent, 0x1E));

				LinearLayout pc = new LinearLayout(m3Ctx);
				pc.setOrientation(LinearLayout.VERTICAL);
				pc.setPadding(M3Ui.dp(act, 12), M3Ui.dp(act, 10), M3Ui.dp(act, 12), M3Ui.dp(act, 10));
				pc.setMinimumHeight(M3Ui.dp(act, 84));

				LinearLayout pt = new LinearLayout(m3Ctx);
				pt.setGravity(Gravity.CENTER_VERTICAL);
				TextView cat = tv(m3Ctx, p.category, 10, th.accent, true);
				pt.addView(cat, new LinearLayout.LayoutParams(0, -2, 1f));
				if (already) pt.addView(tv(m3Ctx, "Added", 10, th.accent, true));
				pc.addView(pt);

				TextView pn = tv(m3Ctx, p.name, 13, th.fg, true);
				pn.setSingleLine(true);
				pn.setPadding(0, M3Ui.dp(act, 3), 0, 0);
				pc.addView(pn);

				TextView ps = tv(m3Ctx, p.summary, 11, th.muted, false);
				ps.setMaxLines(2);
				ps.setEllipsize(TextUtils.TruncateAt.END);
				ps.setPadding(0, M3Ui.dp(act, 2), 0, 0);
				pc.addView(ps);

				pCard.addView(pc);
				if (!already) {
					pCard.setOnClickListener(v -> addHit.accept(p.toHit()));
				}
				LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(M3Ui.dp(act, 165), -2);
				plp.rightMargin = M3Ui.dp(act, 8);
				presetsRow.addView(pCard, plp);
			}
		};

		searchBtn.setOnClickListener(v -> {
			final String q = queryInput.getText().toString().trim();
			if (q.length() == 0) return;
			resultsBox.removeAllViews();
			resultsBox.addView(tv(m3Ctx, "Searching Maven Central & Google Maven…", 13, th.muted, false));
			io.execute(() -> {
				try {
					final ArrayList<MavenLibs.Hit> hits = MavenLibs.search(q);
					main.post(() -> {
						resultsBox.removeAllViews();
						if (hits.isEmpty()) {
							resultsBox.addView(tv(m3Ctx, "No libraries found for \"" + q + "\".", 13, th.muted, false));
							return;
						}
						resultsBox.addView(tv(m3Ctx, ("Search results (" + hits.size() + ")").toUpperCase(java.util.Locale.ROOT), 11, th.muted, true));
						for (final MavenLibs.Hit hit : hits) {
							MaterialCardView rowCard = new MaterialCardView(m3Ctx);
							M3Ui.styleCard(m3Ctx, rowCard, th, 14, false);
							LinearLayout row = new LinearLayout(m3Ctx);
							row.setGravity(Gravity.CENTER_VERTICAL);
							row.setPadding(M3Ui.dp(act, 12), M3Ui.dp(act, 10), M3Ui.dp(act, 8), M3Ui.dp(act, 10));

							LinearLayout mid = new LinearLayout(m3Ctx);
							mid.setOrientation(LinearLayout.VERTICAL);
							TextView t = tv(m3Ctx, hit.artifact + "  " + hit.version, 14, th.fg, true);
							t.setSingleLine(true);
							t.setEllipsize(TextUtils.TruncateAt.END);
							mid.addView(t);
							TextView sub = tv(m3Ctx, hit.group, 11, th.muted, false);
							sub.setSingleLine(true);
							sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
							mid.addView(sub);
							row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

							MaterialButton addBtn = new MaterialButton(m3Ctx);
							addBtn.setText("Add");
							addBtn.setMinimumHeight(M3Ui.dp(act, 48));
							addBtn.setMinHeight(M3Ui.dp(act, 48));
							M3Ui.styleTonalButton(addBtn, th);
							addBtn.setOnClickListener(x -> addHit.accept(hit));
							LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-2, -2);
							alp.leftMargin = M3Ui.dp(act, 8);
							row.addView(addBtn, alp);

							rowCard.addView(row);
							LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
							clp.topMargin = M3Ui.dp(act, 6);
							resultsBox.addView(rowCard, clp);
						}
					});
				} catch (final Exception ex) {
					main.post(() -> {
						resultsBox.removeAllViews();
						resultsBox.addView(tv(m3Ctx, "Search failed: " + ex.getMessage(), 13, th.error, false));
					});
				}
			});
		});

		refreshUi[0].run();
		sh.add(root, 4).done("Close").show();
	}

	private static void promptEditVersion(Activity act, VTheme th, File gradle, MavenLibs.DeclaredDep dep,
										  Callback cb, Runnable refresh, Runnable sync) {
		final Sheet s = new Sheet(act, th).title("Update Dependency Version", dep.group + ":" + dep.artifact);
		final EditText verIn = s.input("Version", dep.version);
		s.add(verIn, 6);
		s.buttons("Cancel", "Save & Sync", () -> {
			String nv = verIn.getText().toString().trim();
			String out = MavenLibs.replaceVersion(Fs.read(gradle), dep.group, dep.artifact, nv);
			if (out != null) {
				Fs.write(gradle, out);
				if (cb != null) cb.onGradleModified(gradle, "Updated " + dep.artifact + " -> " + nv);
				Toast.makeText(act, "Updated " + dep.artifact + " to " + nv, Toast.LENGTH_SHORT).show();
				refresh.run();
				sync.run();
				return true;
			}
			Toast.makeText(act, "Could not update version inline", Toast.LENGTH_SHORT).show();
			return false;
		}).show();
	}

	private static TextView tv(Context c, String t, float sp, int color, boolean bold) {
		TextView v = new TextView(c);
		v.setText(t);
		v.setTextSize(sp);
		v.setTextColor(color);
		if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
		return v;
	}
}
