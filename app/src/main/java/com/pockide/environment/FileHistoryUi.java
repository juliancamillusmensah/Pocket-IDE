package com.pockide.environment;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Per-file Git commit history & line diff viewer backed by LocalGit snapshots.
 * Shows every revision that modified the file, unified diff against current working copy,
 * and allows 1-tap restore of any historical version.
 */
final class FileHistoryUi {
	private FileHistoryUi() {}

	static void show(final Activity act, final VTheme th, final File project, final File file, final Runnable onRestored) {
		if (project == null || file == null) return;
		if (!LocalGit.isRepo(project)) {
			Toast.makeText(act, "Initialize Version Control first to track file history", Toast.LENGTH_LONG).show();
			return;
		}
		final String rel = Fs.rel(project, file);
		final List<LocalGit.Commit> history = LocalGit.fileHistory(project, rel);
		final Sheet sh = new Sheet(act, th).title("File History & Diff", rel);

		if (history.isEmpty()) {
			TextView empty = new TextView(act);
			empty.setText("No commits have modified " + file.getName() + " yet.\nMake a commit in Version Control to record snapshots.");
			empty.setTextColor(th.muted);
			empty.setTextSize(13);
			empty.setGravity(Gravity.CENTER);
			empty.setPadding(dp(act, 12), dp(act, 20), dp(act, 12), dp(act, 20));
			sh.add(empty, 8);
			sh.done("Close").show();
			return;
		}

		final TextView diffHeader = new TextView(act);
		diffHeader.setText("Diff vs. Working File");
		diffHeader.setTextSize(12);
		diffHeader.setTypeface(Typeface.DEFAULT_BOLD);
		diffHeader.setTextColor(th.accent);

		final LinearLayout diffBox = new LinearLayout(act);
		diffBox.setOrientation(LinearLayout.VERTICAL);
		diffBox.setPadding(dp(act, 10), dp(act, 8), dp(act, 10), dp(act, 8));
		diffBox.setBackground(boxBg(act, 0xFF0E1117, dp(act, 12), th.border));

		final SimpleDateFormat fmt = new SimpleDateFormat("MMM d, HH:mm", Locale.getDefault());
		final String currentWorking = file.isFile() ? Fs.read(file) : "";
		final LocalGit.Commit[] selected = {history.get(0)};

		final Runnable renderDiff = () -> {
			diffBox.removeAllViews();
			LocalGit.Commit c = selected[0];
			diffHeader.setText("Commit " + c.shortId() + " (" + fmt.format(new Date(c.time)) + ") → Working Copy");
			String revText = LocalGit.commitFileText(project, c, rel);
			List<LocalGit.DiffLine> lines = LocalGit.unifiedDiff(rel, revText, currentWorking == null ? "" : currentWorking);
			int max = Math.min(lines.size(), 90);
			for (int i = 0; i < max; i++) {
				LocalGit.DiffLine dl = lines.get(i);
				TextView tv = new TextView(act);
				tv.setText((dl.kind == '@' ? "" : dl.kind + " ") + dl.text);
				tv.setTypeface(Typeface.MONOSPACE);
				tv.setTextSize(11);
				tv.setTextColor(dl.kind == '+' ? 0xFF7EE787 : dl.kind == '-' ? 0xFFFF8080 : dl.kind == '@' ? th.accent : 0xFF9CA3AF);
				diffBox.addView(tv);
			}
		};

		for (final LocalGit.Commit c : history) {
			LinearLayout card = new LinearLayout(act);
			card.setOrientation(LinearLayout.VERTICAL);
			card.setPadding(dp(act, 12), dp(act, 9), dp(act, 12), dp(act, 9));
			card.setBackground(boxBg(act, th.surface, dp(act, 12), th.border));

			TextView top = new TextView(act);
			top.setText(c.shortId() + " · " + c.message);
			top.setTextColor(th.fg);
			top.setTextSize(13);
			top.setTypeface(Typeface.DEFAULT_BOLD);
			card.addView(top);

			TextView sub = new TextView(act);
			sub.setText(fmt.format(new Date(c.time)) + " · " + c.branch);
			sub.setTextColor(th.muted);
			sub.setTextSize(11);
			card.addView(sub);

			card.setOnClickListener(v -> {
				selected[0] = c;
				renderDiff.run();
			});
			sh.add(card, 6);
		}

		sh.add(diffHeader, 6);
		sh.add(diffBox, 10);
		renderDiff.run();

		sh.action(Ic.REFRESH, "Restore Selected Revision", "Writes the chosen commit snapshot back to disk", false, () -> {
			if (LocalGit.restoreFileFromCommit(project, selected[0], rel)) {
				Toast.makeText(act, "Restored " + file.getName() + " from " + selected[0].shortId(), Toast.LENGTH_SHORT).show();
				sh.dismiss();
				if (onRestored != null) onRestored.run();
			} else {
				Toast.makeText(act, "Could not restore file from commit", Toast.LENGTH_SHORT).show();
			}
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
