package com.pockide.environment;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Project-wide TODO / FIXME / HACK / NOTE / BUG tracker sheet.
 * Scans source files asynchronously, supports tag filter chips, and jumps straight to file & line.
 */
final class TodoTrackerUi {
	interface Host {
		void openAtLine(File file, int line1);
	}

	static final class Item {
		final File file;
		final String relPath;
		final int line1;
		final String tag;
		final String text;

		Item(File file, String relPath, int line1, String tag, String text) {
			this.file = file;
			this.relPath = relPath;
			this.line1 = line1;
			this.tag = tag;
			this.text = text;
		}
	}

	private static final String[] TAGS = {"ALL", "TODO", "FIXME", "BUG", "HACK", "NOTE"};
	private static final Pattern TAG_PAT = Pattern.compile("\\b(TODO|FIXME|BUG|HACK|NOTE|XXX)\\b\\s*[:\\-]?\\s*(.*)", Pattern.CASE_INSENSITIVE);
	private static final Set<String> SKIP_DIRS = new HashSet<String>(Arrays.asList(
			".git", "build", ".gradle", "node_modules", ".idea", "localbuild", "__MACOSX"));
	private static final Set<String> TEXT_EXT = new HashSet<String>(Arrays.asList(
			".java", ".kt", ".kts", ".xml", ".html", ".htm", ".css", ".js", ".mjs", ".py", ".md", ".gradle", ".json", ".txt"));

	private TodoTrackerUi() {}

	static List<Item> scan(File project) {
		ArrayList<Item> out = new ArrayList<Item>();
		if (project == null || !project.isDirectory()) return out;
		walk(project, "", out, new int[]{0});
		return out;
	}

	private static void walk(File dir, String rel, List<Item> out, int[] filesSeen) {
		if (filesSeen[0] >= 500 || out.size() >= 250) return;
		File[] list = dir.listFiles();
		if (list == null) return;
		Arrays.sort(list);
		for (File f : list) {
			if (filesSeen[0] >= 500 || out.size() >= 250) return;
			String name = f.getName();
			String r = rel.isEmpty() ? name : rel + "/" + name;
			if (f.isDirectory()) {
				if (!SKIP_DIRS.contains(name)) walk(f, r, out, filesSeen);
				continue;
			}
			String low = name.toLowerCase(Locale.ROOT);
			int dot = low.lastIndexOf('.');
			if (dot < 0 || !TEXT_EXT.contains(low.substring(dot))) continue;
			if (f.length() == 0 || f.length() > 512 * 1024) continue;
			filesSeen[0]++;
			String content = Fs.read(f);
			if (content == null) continue;
			String[] lines = content.split("\n", -1);
			for (int i = 0; i < lines.length && out.size() < 250; i++) {
				String ln = lines[i];
				if (ln.length() > 500) continue;
				// Match comment-like contexts to avoid random prose hits
				if (!(ln.contains("//") || ln.contains("/*") || ln.contains("<!--") || ln.contains("#") || ln.contains("*"))) {
					continue;
				}
				Matcher m = TAG_PAT.matcher(ln);
				if (m.find()) {
					String tag = m.group(1).toUpperCase(Locale.ROOT);
					if ("XXX".equals(tag)) tag = "FIXME";
					String body = m.group(2).replace("-->", "").replace("*/", "").trim();
					out.add(new Item(f, r, i + 1, tag, body.isEmpty() ? "(no description)" : body));
				}
			}
		}
	}

	static void show(final Activity act, final VTheme th, final File project, final ExecutorService io, final Host host) {
		if (project == null) return;
		final Sheet sh = new Sheet(act, th).title("TODO & FIXME Tracker", "Scanning " + project.getName() + "…");
		final String[] filter = {"ALL"};
		final List<Item>[] allRef = new List[]{new ArrayList<Item>()};

		HorizontalScrollView hsv = new HorizontalScrollView(act);
		hsv.setHorizontalScrollBarEnabled(false);
		LinearLayout chipRow = new LinearLayout(act);
		final TextView[] chips = new TextView[TAGS.length];
		final Runnable[] renderRef = new Runnable[1];
		for (int i = 0; i < TAGS.length; i++) {
			final String t = TAGS[i];
			TextView c = chip(act, th, t, i == 0);
			c.setOnClickListener(v -> {
				filter[0] = t;
				for (int k = 0; k < chips.length; k++) styleChip(act, th, chips[k], TAGS[k].equals(filter[0]));
				if (renderRef[0] != null) renderRef[0].run();
			});
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(act, 6);
			chips[i] = c;
			chipRow.addView(c, lp);
		}
		hsv.addView(chipRow);
		sh.add(hsv, 8);

		final TextView summaryTv = new TextView(act);
		summaryTv.setText("Scanning source files…");
		summaryTv.setTextColor(th.muted);
		summaryTv.setTextSize(12);
		sh.add(summaryTv, 6);

		final LinearLayout listBox = new LinearLayout(act);
		listBox.setOrientation(LinearLayout.VERTICAL);
		sh.add(listBox, 8);

		renderRef[0] = () -> {
			listBox.removeAllViews();
			int shown = 0;
			for (final Item it : allRef[0]) {
				if (!"ALL".equals(filter[0]) && !filter[0].equals(it.tag)) continue;
				shown++;
				LinearLayout card = new LinearLayout(act);
				card.setOrientation(LinearLayout.VERTICAL);
				card.setPadding(dp(act, 12), dp(act, 10), dp(act, 12), dp(act, 10));
				card.setBackground(boxBg(act, th.surface, dp(act, 12), th.border));

				LinearLayout top = new LinearLayout(act);
				TextView badge = new TextView(act);
				badge.setText(it.tag);
				badge.setTextSize(10);
				badge.setTypeface(Typeface.DEFAULT_BOLD);
				int col = "BUG".equals(it.tag) || "FIXME".equals(it.tag) ? th.error
						: "HACK".equals(it.tag) ? th.warn : th.accent;
				badge.setTextColor(col);
				badge.setPadding(dp(act, 7), dp(act, 2), dp(act, 7), dp(act, 2));
				badge.setBackground(boxBg(act, (col & 0x00FFFFFF) | 0x22000000, dp(act, 6), 0));
				top.addView(badge);

				TextView loc = new TextView(act);
				loc.setText("  " + it.relPath + ":" + it.line1);
				loc.setTextSize(11);
				loc.setTypeface(Typeface.MONOSPACE);
				loc.setTextColor(th.muted);
				top.addView(loc);
				card.addView(top);

				TextView body = new TextView(act);
				body.setText(it.text);
				body.setTextColor(th.fg);
				body.setTextSize(12.5f);
				body.setPadding(0, dp(act, 4), 0, 0);
				card.addView(body);

				card.setOnClickListener(v -> {
					sh.dismiss();
					if (host != null) host.openAtLine(it.file, it.line1);
				});
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
				lp.bottomMargin = dp(act, 8);
				listBox.addView(card, lp);
			}
			summaryTv.setText(shown == 0 ? "No matching markers found." : "Showing " + shown + " of " + allRef[0].size() + " markers");
		};

		final Handler ui = new Handler(Looper.getMainLooper());
		io.execute(() -> {
			final List<Item> found = scan(project);
			ui.post(() -> {
				allRef[0] = found;
				renderRef[0].run();
			});
		});

		sh.done("Close").show();
	}

	private static TextView chip(Activity act, VTheme th, String text, boolean on) {
		TextView t = new TextView(act);
		t.setText(text);
		t.setTextSize(11.5f);
		t.setGravity(Gravity.CENTER);
		t.setMinHeight(dp(act, 36));
		t.setPadding(dp(act, 12), dp(act, 6), dp(act, 12), dp(act, 6));
		styleChip(act, th, t, on);
		return t;
	}

	private static void styleChip(Activity act, VTheme th, TextView t, boolean on) {
		t.setTextColor(on ? th.onAccent : th.fg);
		t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
		t.setBackground(boxBg(act, on ? th.accent : th.surface, dp(act, 14), on ? 0 : th.border));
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
