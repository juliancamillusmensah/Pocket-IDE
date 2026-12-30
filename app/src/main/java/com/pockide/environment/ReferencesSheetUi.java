package com.pockide.environment;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Project-wide Find All References sheet with file grouping and highlighted context previews.
 */
final class ReferencesSheetUi {
	interface Host {
		void openAtLine(File file, int line1);
	}

	private ReferencesSheetUi() {}

	static Map<File, List<Complete.RefHit>> groupByFile(List<Complete.RefHit> hits) {
		LinkedHashMap<File, List<Complete.RefHit>> grouped = new LinkedHashMap<File, List<Complete.RefHit>>();
		if (hits == null) return grouped;
		for (Complete.RefHit h : hits) {
			List<Complete.RefHit> list = grouped.get(h.file);
			if (list == null) {
				list = new ArrayList<Complete.RefHit>();
				grouped.put(h.file, list);
			}
			list.add(h);
		}
		return grouped;
	}

	static void show(final Activity act, final VTheme th, final File project, final String symbol,
	                 final Map<File, String> openOverrides, final ExecutorService io, final Host host) {
		if (project == null || symbol == null || symbol.trim().isEmpty()) return;
		final Sheet sh = new Sheet(act, th).title("Find References", symbol);

		final TextView summaryTv = new TextView(act);
		summaryTv.setText("Searching for '" + symbol + "' across project…");
		summaryTv.setTextColor(th.accent);
		summaryTv.setTextSize(12.5f);
		summaryTv.setTypeface(Typeface.DEFAULT_BOLD);
		sh.add(summaryTv, 6);

		final LinearLayout body = new LinearLayout(act);
		body.setOrientation(LinearLayout.VERTICAL);
		sh.add(body, 8);

		final Handler ui = new Handler(Looper.getMainLooper());
		io.execute(() -> {
			final ArrayList<Complete.RefHit> hits = Complete.findReferences(project, symbol, openOverrides);
			final Map<File, List<Complete.RefHit>> grouped = groupByFile(hits);
			ui.post(() -> {
				body.removeAllViews();
				if (hits.isEmpty()) {
					summaryTv.setTextColor(th.muted);
					summaryTv.setText("No references found for '" + symbol + "'.");
					return;
				}
				int totalOcc = 0;
				for (Complete.RefHit h : hits) totalOcc += h.matchCount;
				summaryTv.setTextColor(0xFF4ADE80);
				summaryTv.setText(totalOcc + " occurrences in " + grouped.size() + " file" + (grouped.size() == 1 ? "" : "s"));

				Pattern pat = Pattern.compile("\\b" + Pattern.quote(symbol) + "\\b");
				for (Map.Entry<File, List<Complete.RefHit>> entry : grouped.entrySet()) {
					File f = entry.getKey();
					List<Complete.RefHit> fHits = entry.getValue();

					LinearLayout fileHdr = new LinearLayout(act);
					fileHdr.setGravity(Gravity.CENTER_VERTICAL);
					fileHdr.setPadding(dp(act, 4), dp(act, 8), dp(act, 4), dp(act, 4));
					TextView fname = new TextView(act);
					fname.setText(Fs.rel(project, f));
					fname.setTextColor(th.accent);
					fname.setTextSize(12);
					fname.setTypeface(Typeface.DEFAULT_BOLD);
					fileHdr.addView(fname, new LinearLayout.LayoutParams(0, -2, 1f));

					TextView cnt = new TextView(act);
					cnt.setText(String.valueOf(fHits.size()));
					cnt.setTextColor(th.muted);
					cnt.setTextSize(11);
					fileHdr.addView(cnt);
					body.addView(fileHdr);

					for (final Complete.RefHit h : fHits) {
						LinearLayout card = new LinearLayout(act);
						card.setGravity(Gravity.CENTER_VERTICAL);
						card.setPadding(dp(act, 10), dp(act, 8), dp(act, 10), dp(act, 8));
						card.setBackground(boxBg(act, th.surface, dp(act, 10), th.border));

						TextView ln = new TextView(act);
						ln.setText("L" + h.line1);
						ln.setTextColor(th.accent);
						ln.setTextSize(11);
						ln.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
						ln.setPadding(0, 0, dp(act, 10), 0);
						card.addView(ln);

						SpannableStringBuilder sb = new SpannableStringBuilder(h.preview);
						Matcher m = pat.matcher(h.preview);
						while (m.find()) {
							sb.setSpan(new ForegroundColorSpan(th.accent), m.start(), m.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
							sb.setSpan(new StyleSpan(Typeface.BOLD), m.start(), m.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
						}
						TextView prev = new TextView(act);
						prev.setText(sb);
						prev.setTextColor(th.fg);
						prev.setTextSize(12);
						prev.setTypeface(Typeface.MONOSPACE);
						card.addView(prev, new LinearLayout.LayoutParams(0, -2, 1f));

						card.setOnClickListener(v -> {
							sh.dismiss();
							if (host != null) host.openAtLine(h.file, h.line1);
						});
						LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
						lp.bottomMargin = dp(act, 5);
						body.addView(card, lp);
					}
				}
			});
		});
		sh.done("Close").show();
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
