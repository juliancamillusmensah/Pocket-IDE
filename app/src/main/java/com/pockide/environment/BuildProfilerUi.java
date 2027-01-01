package com.pockide.environment;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Material 3 XML Build Performance Profiler & step timing breakdown.
 * Computes proportional per-step durations from GitHubBuild.Task timestamps,
 * diagnoses the slowest bottleneck step with actionable tips, and persists the
 * last 10 build profiles locally.
 */
final class BuildProfilerUi {

	private static final String PREFS = "pockide_build_profiler";
	private static final String KEY_HISTORY = "history_json";

	static final class StepTiming {
		final String name;
		final long ms;
		final int pct;
		final boolean ok;

		StepTiming(String name, long ms, int pct, boolean ok) {
			this.name = name;
			this.ms = ms;
			this.pct = pct;
			this.ok = ok;
		}
	}

	static final class BuildProfile {
		final long timestamp;
		final long totalMs;
		final boolean ok;
		final String label;
		final ArrayList<StepTiming> steps = new ArrayList<StepTiming>();

		BuildProfile(long timestamp, long totalMs, boolean ok, String label) {
			this.timestamp = timestamp;
			this.totalMs = totalMs;
			this.ok = ok;
			this.label = label;
		}

		StepTiming slowestStep() {
			StepTiming best = null;
			for (StepTiming s : steps) {
				if (best == null || s.ms > best.ms) best = s;
			}
			return best;
		}
	}

	private BuildProfilerUi() {}

	static BuildProfile analyze(List<GitHubBuild.Task> tasks, long fallbackNowMs, boolean overallOk, String label) {
		long sumMs = 0;
		ArrayList<Long> raw = new ArrayList<Long>();
		ArrayList<Boolean> oks = new ArrayList<Boolean>();
		ArrayList<String> names = new ArrayList<String>();
		if (tasks != null) {
			for (GitHubBuild.Task t : tasks) {
				if (t.t0 <= 0) continue;
				long end = t.t1 > 0 ? t.t1 : fallbackNowMs;
				long dur = Math.max(0L, end - t.t0);
				sumMs += dur;
				raw.add(dur);
				oks.add(t.status != GitHubBuild.BAD);
				names.add(t.name);
			}
		}
		BuildProfile bp = new BuildProfile(fallbackNowMs, sumMs, overallOk, label == null ? "Build" : label);
		for (int i = 0; i < raw.size(); i++) {
			long dur = raw.get(i);
			int pct = sumMs <= 0 ? 0 : Math.round((dur * 100f) / sumMs);
			bp.steps.add(new StepTiming(names.get(i), dur, pct, oks.get(i)));
		}
		return bp;
	}

	static String bottleneckHint(StepTiming s) {
		if (s == null) return "Run a build to collect step timing telemetry.";
		String l = s.name.toLowerCase(Locale.ROOT);
		if (l.contains("kotlin")) {
			return "Kotlin compiler took " + s.pct + "% (" + fmtMs(s.ms) + "). Enable Kotlin Safe Mode in Settings to cap thread memory overhead.";
		}
		if (l.contains("r8") || l.contains("shrink") || l.contains("dex")) {
			return "DEX/R8 took " + s.pct + "% (" + fmtMs(s.ms) + "). Disable R8 minify during rapid debug iteration for faster builds.";
		}
		if (l.contains("depend") || l.contains("maven") || l.contains("upload")) {
			return "Network/Dependency step took " + s.pct + "% (" + fmtMs(s.ms) + "). Cached artifacts speed up subsequent builds.";
		}
		if (l.contains("aapt") || l.contains("resource")) {
			return "Resource packaging took " + s.pct + "% (" + fmtMs(s.ms) + "). Trim unused large drawables to optimize aapt2.";
		}
		return s.name + " accounted for " + s.pct + "% (" + fmtMs(s.ms) + ") of total build time.";
	}

	static void record(Context ctx, BuildProfile bp) {
		if (ctx == null || bp == null || bp.steps.isEmpty()) return;
		try {
			SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, 0);
			JSONArray arr = new JSONArray(sp.getString(KEY_HISTORY, "[]"));
			JSONObject obj = new JSONObject();
			obj.put("ts", bp.timestamp);
			obj.put("total", bp.totalMs);
			obj.put("ok", bp.ok);
			obj.put("label", bp.label);
			JSONArray stepsArr = new JSONArray();
			for (StepTiming st : bp.steps) {
				JSONObject so = new JSONObject();
				so.put("name", st.name);
				so.put("ms", st.ms);
				so.put("pct", st.pct);
				so.put("ok", st.ok);
				stepsArr.put(so);
			}
			obj.put("steps", stepsArr);
			JSONArray out = new JSONArray();
			out.put(obj);
			for (int i = 0; i < Math.min(9, arr.length()); i++) out.put(arr.get(i));
			sp.edit().putString(KEY_HISTORY, out.toString()).apply();
		} catch (Exception ignored) {}
	}

	static ArrayList<BuildProfile> loadHistory(Context ctx) {
		ArrayList<BuildProfile> list = new ArrayList<BuildProfile>();
		if (ctx == null) return list;
		try {
			SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, 0);
			JSONArray arr = new JSONArray(sp.getString(KEY_HISTORY, "[]"));
			for (int i = 0; i < arr.length(); i++) {
				JSONObject o = arr.optJSONObject(i);
				if (o == null) continue;
				BuildProfile bp = new BuildProfile(o.optLong("ts"), o.optLong("total"),
						o.optBoolean("ok", true), o.optString("label", "Build"));
				JSONArray sa = o.optJSONArray("steps");
				if (sa != null) {
					for (int j = 0; j < sa.length(); j++) {
						JSONObject so = sa.optJSONObject(j);
						if (so == null) continue;
						bp.steps.add(new StepTiming(so.optString("name"), so.optLong("ms"),
								so.optInt("pct"), so.optBoolean("ok", true)));
					}
				}
				list.add(bp);
			}
		} catch (Exception ignored) {}
		return list;
	}

	/** Compact Material 3 inline card for VCodeApp.renderBuildRun. */
	static View renderInlineSummary(Activity act, VTheme th, List<GitHubBuild.Task> tasks, Runnable onOpenFull) {
		Context m3 = M3Ui.themedContext(act);
		float d = act.getResources().getDisplayMetrics().density;
		BuildProfile bp = analyze(tasks, System.currentTimeMillis(), true, "Current Build");

		MaterialCardView cardView = new MaterialCardView(m3);
		M3Ui.styleCard(m3, cardView, th, 12, false);

		LinearLayout card = new LinearLayout(m3);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setPadding((int) (12 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));

		LinearLayout hdr = new LinearLayout(m3);
		hdr.setGravity(Gravity.CENTER_VERTICAL);
		hdr.addView(txt(m3, "Build Profiler  ·  " + fmtMs(bp.totalMs), 12.5f, th.accent, true),
				new LinearLayout.LayoutParams(0, -2, 1f));
		MaterialButton openBtn = new MaterialButton(m3);
		openBtn.setText("Details ›");
		openBtn.setTextSize(11.5f);
		openBtn.setMinimumHeight((int) (48 * d));
		openBtn.setMinHeight((int) (48 * d));
		M3Ui.styleTonalButton(openBtn, th);
		if (onOpenFull != null) openBtn.setOnClickListener(v -> onOpenFull.run());
		hdr.addView(openBtn);
		card.addView(hdr);

		for (StepTiming st : bp.steps) {
			card.addView(stepBarRow(m3, th, d, st));
		}
		TextView tip = txt(m3, bottleneckHint(bp.slowestStep()), 11, th.muted, false);
		tip.setPadding(0, (int) (6 * d), 0, 0);
		card.addView(tip);
		cardView.addView(card);
		return cardView;
	}

	/** Compact Material 3 incremental cache hit summary card with HIT/REBUILT step pills and 1-tap Clear Cache. */
	static View renderCacheSummaryCard(Activity act, VTheme th, String summary,
									   List<BuildCache.StepCacheEvent> events,
									   final File binDir, final Runnable onCleared) {
		Context m3 = M3Ui.themedContext(act);
		float d = act.getResources().getDisplayMetrics().density;

		MaterialCardView cardView = new MaterialCardView(m3);
		M3Ui.styleCard(m3, cardView, th, 12, false);

		LinearLayout card = new LinearLayout(m3);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setPadding((int) (12 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));

		LinearLayout hdr = new LinearLayout(m3);
		hdr.setGravity(Gravity.CENTER_VERTICAL);
		String label = (summary == null || summary.isEmpty())
				? BuildCache.formatSummary(events, binDir)
				: summary;
		final TextView summaryTv = txt(m3, label, 12.5f, th.fg, true);
		hdr.addView(summaryTv, new LinearLayout.LayoutParams(0, -2, 1f));

		MaterialButton clearBtn = new MaterialButton(m3, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
		clearBtn.setText("Clear Cache");
		clearBtn.setTextSize(11.5f);
		clearBtn.setMinimumHeight((int) (48 * d));
		clearBtn.setMinHeight((int) (48 * d));
		M3Ui.styleOutlinedButton(clearBtn, th);
		clearBtn.setOnClickListener(v -> {
			if (binDir != null) {
				BuildCache.clearAll(binDir);
				summaryTv.setText("Cache cleared · 0 B");
			}
			if (onCleared != null) onCleared.run();
		});
		hdr.addView(clearBtn);
		card.addView(hdr);

		if (events != null && !events.isEmpty()) {
			HorizontalScrollView hsv = new HorizontalScrollView(m3);
			hsv.setHorizontalScrollBarEnabled(false);
			LinearLayout row = new LinearLayout(m3);
			row.setOrientation(LinearLayout.HORIZONTAL);
			row.setPadding(0, (int) (4 * d), 0, 0);
			for (BuildCache.StepCacheEvent ev : events) {
				TextView pill = txt(m3, (ev.hit ? "HIT · " : "REBUILT · ") + ev.stepName, 10.5f,
						ev.hit ? 0xFF34D399 : 0xFFF59E0B, true);
				pill.setPadding((int) (8 * d), (int) (4 * d), (int) (8 * d), (int) (4 * d));
				GradientDrawable pg = new GradientDrawable();
				int col = ev.hit ? 0xFF34D399 : 0xFFF59E0B;
				pg.setColor((col & 0x00FFFFFF) | 0x22000000);
				pg.setCornerRadius(10 * d);
				pg.setStroke(Math.max(1, (int) d), (col & 0x00FFFFFF) | 0x66000000);
				pill.setBackground(pg);
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
				lp.rightMargin = (int) (6 * d);
				row.addView(pill, lp);
			}
			hsv.addView(row);
			card.addView(hsv);
		}
		cardView.addView(card);
		return cardView;
	}

	static void show(Activity act, VTheme th, List<GitHubBuild.Task> liveTasks, boolean ok, String label) {
		Context m3 = M3Ui.themedContext(act);
		float d = act.getResources().getDisplayMetrics().density;
		Sheet sh = new Sheet(act, th).title("Build Performance Profiler",
				"Step timing breakdown & recent build history");

		View root = M3Ui.inflate(act, R.layout.sheet_build_profiler_m3, null, false);
		MaterialCardView currentCard = root.findViewById(R.id.profiler_current_card);
		TextView currentTitle = root.findViewById(R.id.profiler_current_title);
		LinearLayout currentSteps = root.findViewById(R.id.profiler_current_steps);
		TextView currentTip = root.findViewById(R.id.profiler_current_tip);
		TextView historyLabel = root.findViewById(R.id.profiler_history_label);
		LinearLayout historyBox = root.findViewById(R.id.profiler_history_box);

		BuildProfile current = analyze(liveTasks, System.currentTimeMillis(), ok, label);
		if (!current.steps.isEmpty()) {
			currentCard.setVisibility(View.VISIBLE);
			M3Ui.styleElevatedCard(m3, currentCard, th, 14);
			currentTitle.setText("Active / Latest Build  (" + fmtMs(current.totalMs) + ")");
			currentTitle.setTextColor(th.accent);
			for (StepTiming st : current.steps) currentSteps.addView(stepBarRow(m3, th, d, st));
			currentTip.setText(bottleneckHint(current.slowestStep()));
			currentTip.setTextColor(th.accent);
		}

		ArrayList<BuildProfile> history = loadHistory(act);
		historyLabel.setText("Recent Builds (" + history.size() + ")");
		historyLabel.setTextColor(th.fg);
		if (history.isEmpty()) {
			historyBox.addView(txt(m3, "No recorded builds yet. Local or Cloud APK builds automatically log timings here.",
					12.5f, th.muted, false));
		} else {
			for (BuildProfile hp : history) {
				MaterialCardView rowCard = new MaterialCardView(m3);
				M3Ui.styleCard(m3, rowCard, th, 12, false);
				LinearLayout row = new LinearLayout(m3);
				row.setOrientation(LinearLayout.VERTICAL);
				row.setPadding((int) (12 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));

				LinearLayout top = new LinearLayout(m3);
				top.addView(txt(m3, (hp.ok ? "✓ " : "✕ ") + hp.label, 13, hp.ok ? 0xFF4ADE80 : th.error, true),
						new LinearLayout.LayoutParams(0, -2, 1f));
				top.addView(txt(m3, fmtMs(hp.totalMs), 12, th.fg, true));
				row.addView(top);
				for (StepTiming st : hp.steps) row.addView(stepBarRow(m3, th, d, st));

				rowCard.addView(row);
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
				lp.bottomMargin = (int) (8 * d);
				historyBox.addView(rowCard, lp);
			}
		}

		sh.add(root, 4).done("Close").show();
	}

	private static LinearLayout stepBarRow(Context c, VTheme th, float d, StepTiming st) {
		LinearLayout wrap = new LinearLayout(c);
		wrap.setOrientation(LinearLayout.VERTICAL);
		wrap.setPadding(0, (int) (5 * d), 0, 0);

		LinearLayout top = new LinearLayout(c);
		top.addView(txt(c, st.name, 11.5f, th.fg, false), new LinearLayout.LayoutParams(0, -2, 1f));
		top.addView(txt(c, fmtMs(st.ms) + " (" + st.pct + "%)", 11, th.muted, true));
		wrap.addView(top);

		LinearLayout track = new LinearLayout(c);
		GradientDrawable tBg = new GradientDrawable();
		tBg.setColor((th.border & 0x00FFFFFF) | 0x55000000);
		tBg.setCornerRadius(4 * d);
		track.setBackground(tBg);

		View bar = new View(c);
		GradientDrawable bBg = new GradientDrawable();
		bBg.setColor(st.ok ? (st.pct >= 45 ? 0xFFF59E0B : th.accent) : th.error);
		bBg.setCornerRadius(4 * d);
		bar.setBackground(bBg);

		int fillWeight = Math.max(2, st.pct);
		track.addView(bar, new LinearLayout.LayoutParams(0, (int) (5 * d), fillWeight));
		if (fillWeight < 100) {
			track.addView(new View(c), new LinearLayout.LayoutParams(0, (int) (5 * d), 100 - fillWeight));
		}
		LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
		tlp.topMargin = (int) (3 * d);
		wrap.addView(track, tlp);
		return wrap;
	}

	static String fmtMs(long ms) {
		if (ms < 1000) return ms + " ms";
		return String.format(Locale.US, "%.2fs", ms / 1000.0);
	}

	private static TextView txt(Context c, String t, float sp, int col, boolean bold) {
		TextView tv = new TextView(c);
		tv.setText(t);
		tv.setTextSize(sp);
		tv.setTextColor(col);
		if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
		return tv;
	}
}
