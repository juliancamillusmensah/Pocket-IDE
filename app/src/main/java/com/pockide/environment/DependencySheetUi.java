package com.pockide.environment;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;

/**
 * Liquid Glass Dependency Manager sheet: inspect declared Gradle / TOML libraries,
 * add curated Android/Compose presets, or search Maven Central & Google Maven live.
 */
final class DependencySheetUi {

	interface Callback {
		void onGradleModified(File gradleFile, String message);
	}

	private DependencySheetUi() {}

	static void show(final Activity act, final VTheme th, final ExecutorService io,
					 final File projectDir, final Callback cb) {
		if (projectDir == null) return;
		final File gradle = MavenLibs.gradleFile(projectDir);
		if (gradle == null) {
			Toast.makeText(act, "No build.gradle with a dependencies block found", Toast.LENGTH_SHORT).show();
			return;
		}
		final Handler main = new Handler(Looper.getMainLooper());
		final float d = act.getResources().getDisplayMetrics().density;
		final Sheet sh = new Sheet(act, th).title("Dependency Manager",
				Fs.rel(projectDir, gradle) + "  ·  BOM & Version Catalog aware");

		final LinearLayout resultsBox = col(act);
		final LinearLayout declaredBox = col(act);
		final LinearLayout presetsBox = col(act);

		// Search bar row
		LinearLayout searchRow = new LinearLayout(act);
		searchRow.setGravity(Gravity.CENTER_VERTICAL);
		final EditText queryInput = sh.input("Search library or group:artifact", "");
		searchRow.addView(queryInput, new LinearLayout.LayoutParams(0, -2, 1f));
		final TextView searchBtn = pillBtn(act, th, d, "Search", true);
		searchBtn.setMinimumHeight((int) (48 * d));
		LinearLayout.LayoutParams sbl = new LinearLayout.LayoutParams(-2, -2);
		sbl.leftMargin = (int) (8 * d);
		searchRow.addView(searchBtn, sbl);
		sh.add(searchRow, 4);

		sh.add(resultsBox, 6);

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
			Toast.makeText(act, "Added " + label, Toast.LENGTH_SHORT).show();
			if (refreshUi[0] != null) refreshUi[0].run();
		};

		refreshUi[0] = () -> {
			declaredBox.removeAllViews();
			presetsBox.removeAllViews();
			ArrayList<MavenLibs.DeclaredDep> deps = MavenLibs.parseDeclared(projectDir);
			HashSet<String> present = new HashSet<String>();
			for (MavenLibs.DeclaredDep dep : deps) {
				present.add(dep.group + ":" + dep.artifact);
				LinearLayout row = card(act, th, d, false);
				LinearLayout mid = col(act);
				LinearLayout top = new LinearLayout(act);
				top.setGravity(Gravity.CENTER_VERTICAL);
				TextView title = tv(act, dep.artifact, 14, th.fg, true);
				title.setSingleLine(true);
				title.setEllipsize(TextUtils.TruncateAt.END);
				top.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

				String badgeText = dep.isPlatform ? "BOM · " + dep.version
						: (dep.alias.length() > 0 ? dep.alias + " · " + dep.version : dep.version);
				TextView badge = badge(act, th, d, badgeText);
				top.addView(badge);
				mid.addView(top);

				TextView sub = tv(act, dep.group + "  (" + dep.config + ")", 11, th.muted, false);
				sub.setSingleLine(true);
				sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
				sub.setPadding(0, (int) (3 * d), 0, 0);
				mid.addView(sub);
				row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

				TextView rm = pillBtn(act, th, d, "Remove", false);
				rm.setTextColor(th.error);
				rm.setMinimumHeight((int) (48 * d));
				rm.setOnClickListener(v -> {
					String updated = MavenLibs.remove(Fs.read(gradle), dep.group, dep.artifact, dep.alias);
					if (updated != null) {
						Fs.write(gradle, updated);
						if (cb != null) cb.onGradleModified(gradle, "Removed " + dep.artifact);
						Toast.makeText(act, "Removed " + dep.artifact, Toast.LENGTH_SHORT).show();
						refreshUi[0].run();
					} else {
						Toast.makeText(act, "Edit " + gradle.getName() + " directly to remove this line", Toast.LENGTH_SHORT).show();
					}
				});
				LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
				rlp.leftMargin = (int) (8 * d);
				row.addView(rm, rlp);

				LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
				clp.topMargin = (int) (8 * d);
				declaredBox.addView(row, clp);
			}
			if (deps.isEmpty()) {
				declaredBox.addView(tv(act, "No dependencies declared yet.", 13, th.muted, false));
			}

			// Popular curated Android & Compose presets horizontal strip + list
			HorizontalScrollView phs = new HorizontalScrollView(act);
			phs.setHorizontalScrollBarEnabled(false);
			LinearLayout pRow = new LinearLayout(act);
			for (final MavenLibs.Preset p : MavenLibs.PRESETS) {
				boolean already = present.contains(p.group + ":" + p.artifact);
				LinearLayout pc = col(act);
				pc.setPadding((int) (12 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));
				pc.setMinimumHeight((int) (80 * d));
				GradientDrawable pbg = shape(already ? alpha(th.accent, 0x1E) : th.surface, 14 * d,
						already ? th.accent : th.border, d);
				pc.setBackground(pbg);

				LinearLayout pt = new LinearLayout(act);
				pt.setGravity(Gravity.CENTER_VERTICAL);
				TextView cat = tv(act, p.category, 10, th.accent, true);
				pt.addView(cat, new LinearLayout.LayoutParams(0, -2, 1f));
				if (already) pt.addView(tv(act, "Added", 10, th.accent, true));
				pc.addView(pt);

				TextView pn = tv(act, p.name, 13, th.fg, true);
				pn.setSingleLine(true);
				pn.setPadding(0, (int) (3 * d), 0, 0);
				pc.addView(pn);

				TextView ps = tv(act, p.summary, 11, th.muted, false);
				ps.setMaxLines(2);
				ps.setEllipsize(TextUtils.TruncateAt.END);
				ps.setPadding(0, (int) (2 * d), 0, 0);
				pc.addView(ps);

				if (!already) {
					pc.setOnClickListener(v -> addHit.accept(p.toHit()));
				}
				LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams((int) (156 * d), -2);
				plp.rightMargin = (int) (8 * d);
				pRow.addView(pc, plp);
			}
			phs.addView(pRow);
			presetsBox.addView(phs);
		};

		searchBtn.setOnClickListener(v -> {
			final String q = queryInput.getText().toString().trim();
			if (q.length() == 0) return;
			resultsBox.removeAllViews();
			resultsBox.addView(tv(act, "Searching Maven Central & Google Maven…", 13, th.muted, false));
			io.execute(() -> {
				try {
					final ArrayList<MavenLibs.Hit> hits = MavenLibs.search(q);
					main.post(() -> {
						resultsBox.removeAllViews();
						if (hits.isEmpty()) {
							resultsBox.addView(tv(act, "No libraries found for \"" + q + "\".", 13, th.muted, false));
							return;
						}
						resultsBox.addView(sectionTitle(act, th, d, "Search results (" + hits.size() + ")"));
						for (final MavenLibs.Hit hit : hits) {
							LinearLayout row = card(act, th, d, false);
							LinearLayout mid = col(act);
							TextView t = tv(act, hit.artifact + "  " + hit.version, 14, th.fg, true);
							t.setSingleLine(true);
							t.setEllipsize(TextUtils.TruncateAt.END);
							mid.addView(t);
							TextView sub = tv(act, hit.group, 11, th.muted, false);
							sub.setSingleLine(true);
							sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
							mid.addView(sub);
							row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

							TextView addBtn = pillBtn(act, th, d, "Add", true);
							addBtn.setMinimumHeight((int) (48 * d));
							addBtn.setOnClickListener(x -> addHit.accept(hit));
							LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-2, -2);
							alp.leftMargin = (int) (8 * d);
							row.addView(addBtn, alp);

							LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
							clp.topMargin = (int) (6 * d);
							resultsBox.addView(row, clp);
						}
					});
				} catch (final Exception ex) {
					main.post(() -> {
						resultsBox.removeAllViews();
						resultsBox.addView(tv(act, "Search failed: " + ex.getMessage(), 13, th.error, false));
					});
				}
			});
		});

		refreshUi[0].run();
		sh.label("Quick-add libraries");
		sh.add(presetsBox, 2);
		sh.label("Declared in " + gradle.getName());
		sh.add(declaredBox, 2);
		sh.done("Close").show();
	}

	private static LinearLayout col(Activity act) {
		LinearLayout l = new LinearLayout(act);
		l.setOrientation(LinearLayout.VERTICAL);
		return l;
	}

	private static LinearLayout card(Activity act, VTheme th, float d, boolean accent) {
		LinearLayout r = new LinearLayout(act);
		r.setGravity(Gravity.CENTER_VERTICAL);
		r.setPadding((int) (12 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));
		r.setBackground(shape(accent ? alpha(th.accent, 0x22) : th.surface, 14 * d, accent ? th.accent : th.border, d));
		return r;
	}

	private static TextView sectionTitle(Activity act, VTheme th, float d, String title) {
		TextView v = tv(act, title.toUpperCase(java.util.Locale.ROOT), 11, th.muted, true);
		v.setLetterSpacing(0.08f);
		v.setPadding((int) (2 * d), (int) (6 * d), 0, (int) (2 * d));
		return v;
	}

	private static TextView pillBtn(Activity act, VTheme th, float d, String label, boolean primary) {
		TextView b = tv(act, label, 13, primary ? th.accent : th.fg, true);
		b.setGravity(Gravity.CENTER);
		b.setPadding((int) (14 * d), (int) (8 * d), (int) (14 * d), (int) (8 * d));
		b.setBackground(shape(primary ? alpha(th.accent, 0x26) : th.surface, 14 * d, primary ? th.accent : th.border, d));
		return b;
	}

	private static TextView badge(Activity act, VTheme th, float d, String label) {
		TextView b = tv(act, label, 10, th.accent, true);
		b.setPadding((int) (7 * d), (int) (2 * d), (int) (7 * d), (int) (2 * d));
		b.setBackground(shape(alpha(th.accent, 0x22), 8 * d, 0, d));
		return b;
	}

	private static TextView tv(Activity act, String t, int sp, int color, boolean bold) {
		TextView v = new TextView(act);
		v.setText(t);
		v.setTextSize(sp);
		v.setTextColor(color);
		if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
		return v;
	}

	private static int alpha(int c, int a) {
		return (a << 24) | (c & 0x00FFFFFF);
	}

	private static GradientDrawable shape(int fill, float rad, int stroke, float d) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(rad);
		if (stroke != 0) g.setStroke(Math.max(1, (int) d), stroke);
		return g;
	}
}
