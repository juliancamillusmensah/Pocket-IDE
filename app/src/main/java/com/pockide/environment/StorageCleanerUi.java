package com.pockide.environment;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/**
 * Build Cache & Storage Cleaner: measures project build folders and IDE compiler caches,
 * letting developers reclaim storage in 1 tap without touching source files.
 */
final class StorageCleanerUi {
	static final class CacheBucket {
		final String title;
		final String subtitle;
		final File dir;
		final long bytes;
		final boolean cleanable;

		CacheBucket(String title, String subtitle, File dir, long bytes, boolean cleanable) {
			this.title = title;
			this.subtitle = subtitle;
			this.dir = dir;
			this.bytes = bytes;
			this.cleanable = cleanable;
		}
	}

	private StorageCleanerUi() {}

	static long dirBytes(File f) {
		if (f == null || !f.exists()) return 0L;
		if (f.isFile()) return f.length();
		long sum = 0L;
		File[] kids = f.listFiles();
		if (kids != null) {
			for (File k : kids) sum += dirBytes(k);
		}
		return sum;
	}

	static int cleanDir(File dir) {
		if (dir == null || !dir.exists()) return 0;
		int count = 0;
		if (dir.isDirectory()) {
			File[] kids = dir.listFiles();
			if (kids != null) {
				for (File k : kids) count += cleanDir(k);
			}
		}
		if (dir.delete()) count++;
		return count;
	}

	static String formatBytes(long b) {
		if (b < 1024) return b + " B";
		if (b < 1024 * 1024) return String.format(Locale.US, "%.1f KB", b / 1024f);
		if (b < 1024L * 1024 * 1024) return String.format(Locale.US, "%.2f MB", b / (1024f * 1024f));
		return String.format(Locale.US, "%.2f GB", b / (1024f * 1024f * 1024f));
	}

	static List<CacheBucket> scanBuckets(Context ctx, File project) {
		ArrayList<CacheBucket> list = new ArrayList<CacheBucket>();
		if (project != null && project.isDirectory()) {
			File appBuild = new File(project, "app/build");
			File localBuild = new File(project, "localbuild");
			File gradleCache = new File(project, ".gradle");
			list.add(new CacheBucket("On-device localbuild/", "Compiled DEX, APKs & packaged resources", localBuild, dirBytes(localBuild), true));
			list.add(new CacheBucket("Project app/build/", "Intermediate Gradle build outputs", appBuild, dirBytes(appBuild), true));
			list.add(new CacheBucket("Project .gradle/", "Local Gradle wrapper metadata", gradleCache, dirBytes(gradleCache), true));
		}
		if (ctx != null) {
			File runnerCache = new File(ctx.getCacheDir(), "console_runner");
			File pcCache = new File(ctx.getCacheDir(), "pc_cache");
			list.add(new CacheBucket("Console Runner DEX cache", "Temporary compiled snippets", runnerCache, dirBytes(runnerCache), true));
			list.add(new CacheBucket("IDE temp build cache", "Scratch files & compiler staging", pcCache, dirBytes(pcCache), true));
		}
		return list;
	}

	static void show(final Activity act, final VTheme th, final File project, final ExecutorService io, final Runnable onCleaned) {
		final Sheet sh = new Sheet(act, th).title("Build Cache & Storage Cleaner", "Free device space safely without deleting source code");

		final TextView summaryTv = new TextView(act);
		summaryTv.setText("Measuring cache sizes…");
		summaryTv.setTextColor(th.accent);
		summaryTv.setTextSize(13);
		summaryTv.setTypeface(Typeface.DEFAULT_BOLD);
		sh.add(summaryTv, 6);

		final LinearLayout listBox = new LinearLayout(act);
		listBox.setOrientation(LinearLayout.VERTICAL);
		sh.add(listBox, 8);

		final List<CacheBucket>[] curBuckets = new List[]{new ArrayList<CacheBucket>()};
		final Handler ui = new Handler(Looper.getMainLooper());

		final Runnable[] refresh = new Runnable[1];
		refresh[0] = () -> io.execute(() -> {
			final List<CacheBucket> buckets = scanBuckets(act, project);
			long total = 0;
			for (CacheBucket b : buckets) if (b.cleanable) total += b.bytes;
			final long fTotal = total;
			curBuckets[0] = buckets;
			ui.post(() -> {
				listBox.removeAllViews();
				summaryTv.setText("Reclaimable build cache: " + formatBytes(fTotal));
				summaryTv.setTextColor(fTotal > 0 ? th.accent : 0xFF4ADE80);
				for (final CacheBucket b : buckets) {
					LinearLayout card = new LinearLayout(act);
					card.setGravity(Gravity.CENTER_VERTICAL);
					card.setPadding(dp(act, 12), dp(act, 10), dp(act, 12), dp(act, 10));
					card.setBackground(boxBg(act, th.surface, dp(act, 12), th.border));

					LinearLayout mid = new LinearLayout(act);
					mid.setOrientation(LinearLayout.VERTICAL);
					TextView t = new TextView(act);
					t.setText(b.title);
					t.setTextColor(th.fg);
					t.setTextSize(13.5f);
					t.setTypeface(Typeface.DEFAULT_BOLD);
					mid.addView(t);

					TextView s = new TextView(act);
					s.setText(b.subtitle);
					s.setTextColor(th.muted);
					s.setTextSize(11);
					mid.addView(s);
					card.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

					TextView sz = new TextView(act);
					sz.setText(formatBytes(b.bytes));
					sz.setTextColor(b.bytes > 0 ? th.accent : th.muted);
					sz.setTextSize(12);
					sz.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
					sz.setPadding(dp(act, 8), 0, dp(act, 8), 0);
					card.addView(sz);

					if (b.cleanable && b.bytes > 0) {
						TextView clr = new TextView(act);
						clr.setText("Clean");
						clr.setTextColor(th.error);
						clr.setTextSize(11.5f);
						clr.setTypeface(Typeface.DEFAULT_BOLD);
						clr.setGravity(Gravity.CENTER);
						clr.setMinHeight(dp(act, 48));
						clr.setPadding(dp(act, 10), dp(act, 6), dp(act, 10), dp(act, 6));
						clr.setBackground(boxBg(act, (th.error & 0x00FFFFFF) | 0x20000000, dp(act, 8), 0));
						clr.setOnClickListener(v -> io.execute(() -> {
							cleanDir(b.dir);
							ui.post(() -> {
								Toast.makeText(act, "Cleaned " + b.title, Toast.LENGTH_SHORT).show();
								if (onCleaned != null) onCleaned.run();
								refresh[0].run();
							});
						}));
						card.addView(clr);
					}

					LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
					lp.bottomMargin = dp(act, 6);
					listBox.addView(card, lp);
				}
			});
		});

		refresh[0].run();
		sh.buttons("Close", "Clean All Caches", true, () -> {
			io.execute(() -> {
				long freed = 0;
				for (CacheBucket b : curBuckets[0]) {
					if (b.cleanable) {
						freed += b.bytes;
						cleanDir(b.dir);
					}
				}
				final long f = freed;
				ui.post(() -> {
					Toast.makeText(act, "Freed " + formatBytes(f) + " of cache", Toast.LENGTH_SHORT).show();
					if (onCleaned != null) onCleaned.run();
				});
			});
			return true;
		}).show();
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
