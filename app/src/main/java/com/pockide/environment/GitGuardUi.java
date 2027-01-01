package com.pockide.environment;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;

/**
 * Material 3 XML pre-commit Secret Scan Warning & 1-tap .gitignore Template Manager.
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
		final Context m3Ctx = M3Ui.themedContext(act);
		final Sheet sh = new Sheet(act, th).title("Git Safety & .gitignore", "Pre-commit secret scan & ignore templates");

		View root = M3Ui.inflate(act, R.layout.sheet_git_guard_m3, null, false);
		final MaterialCardView statusCard = root.findViewById(R.id.git_guard_status_card);
		final TextView statusTv = root.findViewById(R.id.git_guard_status);
		final LinearLayout findingsBox = root.findViewById(R.id.git_guard_findings);
		TextView tmplLbl = root.findViewById(R.id.git_guard_templates_label);
		LinearLayout tmplBox = root.findViewById(R.id.git_guard_templates_box);
		MaterialButton continueBtn = root.findViewById(R.id.git_guard_continue_btn);

		M3Ui.styleCard(m3Ctx, statusCard, th, 14, false);
		statusTv.setTextColor(th.accent);
		tmplLbl.setTextColor(th.accent);

		final Handler ui = new Handler(Looper.getMainLooper());
		io.execute(() -> {
			final ArrayList<SecretScan.Finding> hits = SecretScan.scan(project);
			ui.post(() -> {
				findingsBox.removeAllViews();
				if (hits.isEmpty()) {
					statusTv.setTextColor(0xFF4ADE80);
					statusTv.setText("✓ Clean! No secrets, API keys, or private files detected.");
					statusCard.setStrokeColor(0xFF4ADE80);
				} else {
					statusTv.setTextColor(th.error);
					statusTv.setText("⚠ Found " + hits.size() + " potential secret" + (hits.size() == 1 ? "" : "s") + " — review before committing!");
					statusCard.setStrokeColor(th.error);
					int showMax = Math.min(hits.size(), 15);
					int dp6 = M3Ui.dp(act, 6);
					for (int i = 0; i < showMax; i++) {
						SecretScan.Finding f = hits.get(i);
						MaterialCardView fc = new MaterialCardView(m3Ctx);
						M3Ui.styleCard(m3Ctx, fc, th, 10, false);
						fc.setCardBackgroundColor(M3Ui.alpha(th.error, 0x1A));
						fc.setStrokeColor(th.error);
						TextView row = new TextView(m3Ctx);
						row.setText("• " + f.file + (f.line > 0 ? ":" + f.line : "") + "  —  " + f.kind);
						row.setTextColor(th.fg);
						row.setTextSize(12);
						row.setTypeface(Typeface.MONOSPACE);
						row.setPadding(M3Ui.dp(act, 10), M3Ui.dp(act, 8), M3Ui.dp(act, 10), M3Ui.dp(act, 8));
						fc.addView(row);
						LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
						lp.bottomMargin = dp6;
						findingsBox.addView(fc, lp);
					}
					if (hits.size() > showMax) {
						TextView more = new TextView(m3Ctx);
						more.setText("…and " + (hits.size() - showMax) + " more");
						more.setTextColor(th.muted);
						more.setTextSize(11.5f);
						findingsBox.addView(more);
					}
				}
			});
		});

		int dp6 = M3Ui.dp(act, 6);
		int dp10 = M3Ui.dp(act, 10);
		int dp12 = M3Ui.dp(act, 12);
		for (final String[] tmpl : GITIGNORE_TEMPLATES) {
			MaterialCardView card = new MaterialCardView(m3Ctx);
			M3Ui.styleCard(m3Ctx, card, th, 12, false);
			LinearLayout row = new LinearLayout(m3Ctx);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setMinimumHeight(M3Ui.dp(act, 56));
			row.setPadding(dp12, dp10, dp10, dp10);

			LinearLayout txtCol = new LinearLayout(m3Ctx);
			txtCol.setOrientation(LinearLayout.VERTICAL);
			TextView t = new TextView(m3Ctx);
			t.setText(tmpl[0]);
			t.setTextColor(th.fg);
			t.setTextSize(13.5f);
			t.setTypeface(Typeface.DEFAULT_BOLD);
			TextView s = new TextView(m3Ctx);
			s.setText("Merges missing rules into .gitignore safely");
			s.setTextColor(th.muted);
			s.setTextSize(11.5f);
			txtCol.addView(t);
			txtCol.addView(s);
			row.addView(txtCol, new LinearLayout.LayoutParams(0, -2, 1f));

			MaterialButton apply = new MaterialButton(m3Ctx);
			apply.setText("Apply");
			apply.setMinimumHeight(M3Ui.dp(act, 48));
			apply.setMinHeight(M3Ui.dp(act, 48));
			M3Ui.styleTonalButton(apply, th);
			apply.setOnClickListener(v -> {
				File gi = new File(project, ".gitignore");
				String prev = gi.isFile() ? Fs.read(gi) : "";
				Fs.write(gi, mergeGitignore(prev, tmpl[1]));
				Toast.makeText(act, "Updated .gitignore with " + tmpl[0] + " rules", Toast.LENGTH_SHORT).show();
			});
			row.addView(apply);

			card.addView(row);
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
			lp.bottomMargin = dp6;
			tmplBox.addView(card, lp);
		}

		if (onContinue != null) {
			continueBtn.setVisibility(View.VISIBLE);
			M3Ui.styleFilledButton(continueBtn, th);
			continueBtn.setOnClickListener(v -> {
				sh.dismiss();
				onContinue.run();
			});
		}

		sh.add(root, 4).done("Close").show();
	}
}
