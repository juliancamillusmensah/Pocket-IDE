package com.pockide.environment;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * Pre-commit Secret Scan Warning & 1-tap .gitignore Template Manager.
 * Wraps SecretScan to flag leaked keys/tokens/private files before committing or pushing.
 */
final class GitGuardUi {
	static final String[][] GITIGNORE_TEMPLATES = {
			{"Android & Gradle",
					"*.iml\n.gradle/\nlocal.properties\n.idea/\nbuild/\napp/build/\nlocalbuild/\n*.apk\n*.aab\n*.jks\n*.keystore\n.env\n"},
			{"Web / Node.js",
					"node_modules/\ndist/\n.env\n.env.local\n*.log\n.DS_Store\n"},
			{"Python",
					"__pycache__/\n*.py[cod]\n.venv/\nvenv/\n.env\n*.egg-info/\n"},
			{"Pocket IDE General",
					".env\n*.jks\n*.keystore\n*.pem\n*.key\nlocal.properties\nbuild/\nlocalbuild/\n.gradle/\n"}
	};

	private GitGuardUi() {}

	static String mergeGitignore(String existing, String template) {
		String base = existing == null ? "" : existing;
		StringBuilder sb = new StringBuilder(base);
		if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') sb.append('\n');
		for (String line : template.split("\n")) {
			String t = line.trim();
			if (t.isEmpty()) continue;
			boolean present = false;
			for (String el : base.split("\n")) {
				if (el.trim().equals(t)) { present = true; break; }
			}
			if (!present) sb.append(t).append('\n');
		}
		return sb.toString();
	}

	static void show(final Activity act, final VTheme th, final File project, final ExecutorService io, final Runnable onContinue) {
		if (project == null) return;
		final Sheet sh = new Sheet(act, th).title("Git Safety & .gitignore", "Pre-commit secret scan & ignore templates");

		final TextView statusTv = new TextView(act);
		statusTv.setText("Scanning project for exposed API keys, tokens & keystores…");
		statusTv.setTextColor(th.accent);
		statusTv.setTextSize(12.5f);
		statusTv.setTypeface(Typeface.DEFAULT_BOLD);
		sh.add(statusTv, 6);

		final LinearLayout findingsBox = new LinearLayout(act);
		findingsBox.setOrientation(LinearLayout.VERTICAL);
		sh.add(findingsBox, 8);

		final Handler ui = new Handler(Looper.getMainLooper());
		io.execute(() -> {
			final ArrayList<SecretScan.Finding> hits = SecretScan.scan(project);
			ui.post(() -> {
				findingsBox.removeAllViews();
				if (hits.isEmpty()) {
					statusTv.setTextColor(0xFF4ADE80);
					statusTv.setText("✓ Clean! No secrets, API keys, or private files detected.");
				} else {
					statusTv.setTextColor(th.error);
					statusTv.setText("⚠ Found " + hits.size() + " potential secret" + (hits.size() == 1 ? "" : "s") + " — review before committing!");
					int showMax = Math.min(hits.size(), 15);
					for (int i = 0; i < showMax; i++) {
						SecretScan.Finding f = hits.get(i);
						TextView row = new TextView(act);
						row.setText("• " + f.file + (f.line > 0 ? ":" + f.line : "") + "  —  " + f.kind);
						row.setTextColor(th.fg);
						row.setTextSize(12);
						row.setTypeface(Typeface.MONOSPACE);
						row.setPadding(dp(act, 10), dp(act, 7), dp(act, 10), dp(act, 7));
						row.setBackground(boxBg(act, (th.error & 0x00FFFFFF) | 0x20000000, dp(act, 10), th.error));
						LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
						lp.bottomMargin = dp(act, 6);
						findingsBox.addView(row, lp);
					}
					if (hits.size() > showMax) {
						TextView more = new TextView(act);
						more.setText("…and " + (hits.size() - showMax) + " more");
						more.setTextColor(th.muted);
						more.setTextSize(11.5f);
						findingsBox.addView(more);
					}
				}
			});
		});

		TextView lbl = new TextView(act);
		lbl.setText("1-Tap .gitignore Templates");
		lbl.setTextSize(12);
		lbl.setTypeface(Typeface.DEFAULT_BOLD);
		lbl.setTextColor(th.accent);
		sh.add(lbl, 6);

		for (final String[] tmpl : GITIGNORE_TEMPLATES) {
			sh.action(Ic.FILE_PLUS, "Apply " + tmpl[0] + " .gitignore", "Merges missing rules into .gitignore safely", false, () -> {
				File gi = new File(project, ".gitignore");
				String prev = gi.isFile() ? Fs.read(gi) : "";
				Fs.write(gi, mergeGitignore(prev, tmpl[1]));
				Toast.makeText(act, "Updated .gitignore with " + tmpl[0] + " rules", Toast.LENGTH_SHORT).show();
			});
		}

		if (onContinue != null) {
			sh.action(Ic.BRANCH, "Open Version Control", "Proceed to commit, diff & sync", false, onContinue);
		}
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
