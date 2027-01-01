package com.pockide.environment;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.card.MaterialCardView;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Material 3 XML Project-wide Find All References sheet with file grouping and highlighted context previews.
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
		final Context m3 = M3Ui.themedContext(act);
		final Sheet sh = new Sheet(act, th).title("Find References", symbol);

		View root = M3Ui.inflate(act, R.layout.sheet_references_m3, null, false);
		final MaterialCardView sumCard = root.findViewById(R.id.refs_summary_card);
		final TextView summaryTv = root.findViewById(R.id.refs_summary_tv);
		final LinearLayout body = root.findViewById(R.id.refs_body);

		M3Ui.styleElevatedCard(m3, sumCard, th, 12);
		summaryTv.setText("Searching for '" + symbol + "' across project…");
		summaryTv.setTextColor(th.accent);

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

					LinearLayout fileHdr = new LinearLayout(m3);
					fileHdr.setGravity(Gravity.CENTER_VERTICAL);
					fileHdr.setPadding(M3Ui.dp(act, 4), M3Ui.dp(act, 8), M3Ui.dp(act, 4), M3Ui.dp(act, 4));
					TextView fname = new TextView(m3);
					fname.setText(Fs.rel(project, f));
					fname.setTextColor(th.accent);
					fname.setTextSize(12);
					fname.setTypeface(Typeface.DEFAULT_BOLD);
					fileHdr.addView(fname, new LinearLayout.LayoutParams(0, -2, 1f));

					TextView cnt = new TextView(m3);
					cnt.setText(String.valueOf(fHits.size()));
					cnt.setTextColor(th.muted);
					cnt.setTextSize(11);
					fileHdr.addView(cnt);
					body.addView(fileHdr);

					for (final Complete.RefHit h : fHits) {
						MaterialCardView cardView = new MaterialCardView(m3);
						M3Ui.styleCard(m3, cardView, th, 10, false);

						LinearLayout card = new LinearLayout(m3);
						card.setGravity(Gravity.CENTER_VERTICAL);
						card.setMinimumHeight(M3Ui.dp(act, 48));
						card.setPadding(M3Ui.dp(act, 10), M3Ui.dp(act, 8), M3Ui.dp(act, 10), M3Ui.dp(act, 8));

						TextView ln = new TextView(m3);
						ln.setText("L" + h.line1);
						ln.setTextColor(th.accent);
						ln.setTextSize(11);
						ln.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
						ln.setPadding(0, 0, M3Ui.dp(act, 10), 0);
						card.addView(ln);

						SpannableStringBuilder sb = new SpannableStringBuilder(h.preview);
						Matcher m = pat.matcher(h.preview);
						while (m.find()) {
							sb.setSpan(new ForegroundColorSpan(th.accent), m.start(), m.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
							sb.setSpan(new StyleSpan(Typeface.BOLD), m.start(), m.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
						}
						TextView prev = new TextView(m3);
						prev.setText(sb);
						prev.setTextColor(th.fg);
						prev.setTextSize(12);
						prev.setTypeface(Typeface.MONOSPACE);
						card.addView(prev, new LinearLayout.LayoutParams(0, -2, 1f));

						cardView.addView(card);
						cardView.setOnClickListener(v -> {
							sh.dismiss();
							if (host != null) host.openAtLine(h.file, h.line1);
						});
						LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
						lp.bottomMargin = M3Ui.dp(act, 5);
						body.addView(cardView, lp);
					}
				}
			});
		});

		sh.add(root, 4).done("Close").show();
	}
}
