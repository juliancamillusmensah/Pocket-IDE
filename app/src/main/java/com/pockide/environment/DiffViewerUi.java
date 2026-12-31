package com.pockide.environment;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Split-pane Diff Viewer & File Compare tool.
 * Computes line-level LCS diffs between the active buffer and another project file,
 * saved disk state, or Git HEAD, supports Split / Unified views, hunk navigation,
 * unified diff copy, and applying changes back to the active editor.
 */
final class DiffViewerUi {

	static final int SAME = 0, ADD = 1, DEL = 2, MOD = 3;

	static final class DiffRow {
		final int leftLine;   // 1-based or 0
		final int rightLine;  // 1-based or 0
		final String leftText;
		final String rightText;
		final int type;

		DiffRow(int leftLine, int rightLine, String leftText, String rightText, int type) {
			this.leftLine = leftLine;
			this.rightLine = rightLine;
			this.leftText = leftText;
			this.rightText = rightText;
			this.type = type;
		}
	}

	static final class DiffSummary {
		final ArrayList<DiffRow> rows = new ArrayList<DiffRow>();
		final ArrayList<Integer> hunkStarts = new ArrayList<Integer>();
		int added;
		int removed;
	}

	private DiffViewerUi() {}

	/** Computes aligned diff rows + hunk indices via line-level LCS. */
	static DiffSummary diff(String leftSrc, String rightSrc) {
		String[] a = (leftSrc == null ? "" : leftSrc).split("\n", -1);
		String[] b = (rightSrc == null ? "" : rightSrc).split("\n", -1);
		int n = a.length;
		int m = b.length;
		DiffSummary sum = new DiffSummary();

		// Guard extreme files by collapsing identical prefix/suffix before DP
		int pref = 0;
		while (pref < n && pref < m && a[pref].equals(b[pref])) pref++;
		int suf = 0;
		while (suf < (n - pref) && suf < (m - pref) && a[n - 1 - suf].equals(b[m - 1 - suf])) suf++;

		for (int i = 0; i < pref; i++) {
			sum.rows.add(new DiffRow(i + 1, i + 1, a[i], b[i], SAME));
		}

		int midA = n - pref - suf;
		int midB = m - pref - suf;
		if (midA * midB <= 160000) {
			int[][] dp = new int[midA + 1][midB + 1];
			for (int i = midA - 1; i >= 0; i--) {
				for (int j = midB - 1; j >= 0; j--) {
					if (a[pref + i].equals(b[pref + j])) dp[i][j] = dp[i + 1][j + 1] + 1;
					else dp[i][j] = Math.max(dp[i + 1][j], dp[i][j + 1]);
				}
			}
			int i = 0, j = 0;
			while (i < midA || j < midB) {
				if (i < midA && j < midB && a[pref + i].equals(b[pref + j])) {
					sum.rows.add(new DiffRow(pref + i + 1, pref + j + 1, a[pref + i], b[pref + j], SAME));
					i++;
					j++;
				} else if (i < midA && j < midB && dp[i + 1][j] == dp[i][j + 1]) {
					sum.rows.add(new DiffRow(pref + i + 1, pref + j + 1, a[pref + i], b[pref + j], MOD));
					sum.added++;
					sum.removed++;
					i++;
					j++;
				} else if (j < midB && (i == midA || dp[i][j + 1] >= dp[i + 1][j])) {
					sum.rows.add(new DiffRow(0, pref + j + 1, "", b[pref + j], ADD));
					sum.added++;
					j++;
				} else {
					sum.rows.add(new DiffRow(pref + i + 1, 0, a[pref + i], "", DEL));
					sum.removed++;
					i++;
				}
			}
		} else {
			int k = 0;
			while (k < midA && k < midB) {
				sum.rows.add(new DiffRow(pref + k + 1, pref + k + 1, a[pref + k], b[pref + k], MOD));
				sum.added++;
				sum.removed++;
				k++;
			}
			for (; k < midA; k++) {
				sum.rows.add(new DiffRow(pref + k + 1, 0, a[pref + k], "", DEL));
				sum.removed++;
			}
			for (; k < midB; k++) {
				sum.rows.add(new DiffRow(0, pref + k + 1, "", b[pref + k], ADD));
				sum.added++;
			}
		}

		for (int s = 0; s < suf; s++) {
			int ia = n - suf + s;
			int ib = m - suf + s;
			sum.rows.add(new DiffRow(ia + 1, ib + 1, a[ia], b[ib], SAME));
		}

		boolean inHunk = false;
		for (int r = 0; r < sum.rows.size(); r++) {
			boolean changed = sum.rows.get(r).type != SAME;
			if (changed && !inHunk) {
				sum.hunkStarts.add(r);
				inHunk = true;
			} else if (!changed) {
				inHunk = false;
			}
		}
		return sum;
	}

	static String toUnifiedText(String leftLabel, String rightLabel, DiffSummary sum) {
		StringBuilder sb = new StringBuilder();
		sb.append("--- ").append(leftLabel).append('\n');
		sb.append("+++ ").append(rightLabel).append('\n');
		for (DiffRow r : sum.rows) {
			if (r.type == SAME) sb.append("  ").append(r.leftText).append('\n');
			else if (r.type == DEL) sb.append("- ").append(r.leftText).append('\n');
			else if (r.type == ADD) sb.append("+ ").append(r.rightText).append('\n');
			else {
				sb.append("- ").append(r.leftText).append('\n');
				sb.append("+ ").append(r.rightText).append('\n');
			}
		}
		return sb.toString();
	}

	interface ApplyLeft {
		void onApply(String text);
	}

	static void show(final Activity act, final VTheme th, final File projectDir,
					 final File activeFile, final String activeText, final ApplyLeft onApplyToActive) {
		final float d = act.getResources().getDisplayMetrics().density;
		final String activeName = activeFile != null ? Fs.rel(projectDir, activeFile) : "Active Buffer";

		// Initial right target: Git HEAD if different, else disk saved version, else prompt to pick file
		String headText = null;
		if (projectDir != null && activeFile != null && LocalGit.isRepo(projectDir)) {
			try {
				List<LocalGit.Commit> hist = LocalGit.history(projectDir);
				if (!hist.isEmpty()) {
					headText = LocalGit.commitFileText(projectDir, hist.get(0), Fs.rel(projectDir, activeFile));
				}
			} catch (Throwable ignored) {}
		}
		final String[] leftTitle = {activeName + " (Editor)"};
		final String[] leftSrc = {activeText != null ? activeText : ""};
		final String[] rightTitle = {headText != null ? activeName + " (Git HEAD)" : (activeFile != null ? activeName + " (Saved)" : "Empty")};
		final String[] rightSrc = {headText != null ? headText : (activeFile != null && activeFile.isFile() ? Fs.read(activeFile) : "")};
		final boolean[] splitMode = {true};
		final int[] hunkCursor = {0};

		final Sheet sh = new Sheet(act, th).title("Diff & File Compare",
				"Split or unified comparison across files, saved disk, and Git HEAD");

		final TextView statsTv = label(act, "", 12, th.accent, true);
		sh.add(statsTv, 4);

		HorizontalScrollView ctrlScroll = new HorizontalScrollView(act);
		ctrlScroll.setHorizontalScrollBarEnabled(false);
		final LinearLayout ctrlRow = new LinearLayout(act);
		ctrlScroll.addView(ctrlRow);
		sh.add(ctrlScroll, 4);

		final LinearLayout diffContainer = new LinearLayout(act);
		diffContainer.setOrientation(LinearLayout.VERTICAL);
		sh.add(diffContainer, 6);

		final DiffSummary[] currentSum = {null};
		final Runnable[] renderDiff = {null};

		renderDiff[0] = () -> {
			ctrlRow.removeAllViews();
			diffContainer.removeAllViews();
			DiffSummary sum = diff(leftSrc[0], rightSrc[0]);
			currentSum[0] = sum;
			statsTv.setText(leftTitle[0] + "  ⇄  " + rightTitle[0] + "   ·   +" + sum.added + " / -" + sum.removed
					+ " (" + sum.hunkStarts.size() + " hunk" + (sum.hunkStarts.size() == 1 ? "" : "s") + ")");

			TextView modeBtn = chip(act, th, d, splitMode[0] ? "Split Pane" : "Unified", true);
			modeBtn.setOnClickListener(v -> {
				splitMode[0] = !splitMode[0];
				renderDiff[0].run();
			});
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = (int) (6 * d);
			ctrlRow.addView(modeBtn, lp);

			TextView pickBtn = chip(act, th, d, "Compare File…", false);
			pickBtn.setOnClickListener(v -> pickProjectFile(act, th, projectDir, chosen -> {
				rightTitle[0] = Fs.rel(projectDir, chosen);
				rightSrc[0] = Fs.read(chosen);
				hunkCursor[0] = 0;
				renderDiff[0].run();
			}));
			ctrlRow.addView(pickBtn, lp);

			if (projectDir != null && activeFile != null) {
				TextView diskBtn = chip(act, th, d, "vs Disk", false);
				diskBtn.setOnClickListener(v -> {
					rightTitle[0] = activeName + " (Saved)";
					rightSrc[0] = activeFile.isFile() ? Fs.read(activeFile) : "";
					hunkCursor[0] = 0;
					renderDiff[0].run();
				});
				ctrlRow.addView(diskBtn, lp);
			}

			TextView swapBtn = chip(act, th, d, "Swap ⇄", false);
			swapBtn.setOnClickListener(v -> {
				String tt = leftTitle[0];
				leftTitle[0] = rightTitle[0];
				rightTitle[0] = tt;
				String ts = leftSrc[0];
				leftSrc[0] = rightSrc[0];
				rightSrc[0] = ts;
				renderDiff[0].run();
			});
			ctrlRow.addView(swapBtn, lp);

			TextView copyBtn = chip(act, th, d, "Copy Patch", false);
			copyBtn.setOnClickListener(v -> {
				ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
				if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("diff", toUnifiedText(leftTitle[0], rightTitle[0], sum)));
				Toast.makeText(act, "Unified diff copied", Toast.LENGTH_SHORT).show();
			});
			ctrlRow.addView(copyBtn);

			if (sum.hunkStarts.isEmpty()) {
				TextView identical = label(act, "Files are identical — 0 differences.", 13, th.muted, false);
				identical.setPadding((int) (8 * d), (int) (18 * d), (int) (8 * d), (int) (18 * d));
				diffContainer.addView(identical);
				return;
			}

			int maxRows = Math.min(sum.rows.size(), 400);
			int addBg = 0x2622C55E;
			int delBg = 0x26EF4444;
			int modBg = 0x26EAB308;

			for (int r = 0; r < maxRows; r++) {
				DiffRow row = sum.rows.get(r);
				if (splitMode[0]) {
					LinearLayout splitRow = new LinearLayout(act);
					splitRow.setOrientation(LinearLayout.HORIZONTAL);
					int lBg = row.type == DEL ? delBg : (row.type == MOD ? modBg : 0);
					int rBg = row.type == ADD ? addBg : (row.type == MOD ? modBg : 0);
					splitRow.addView(cell(act, th, d, row.leftLine, row.leftText, lBg),
							new LinearLayout.LayoutParams(0, -2, 1f));
					View mid = new View(act);
					mid.setBackgroundColor(th.border);
					splitRow.addView(mid, new LinearLayout.LayoutParams(Math.max(1, (int) d), -1));
					splitRow.addView(cell(act, th, d, row.rightLine, row.rightText, rBg),
							new LinearLayout.LayoutParams(0, -2, 1f));
					diffContainer.addView(splitRow);
				} else {
					if (row.type == SAME) {
						diffContainer.addView(cell(act, th, d, row.leftLine, "  " + row.leftText, 0));
					} else {
						if (row.type == DEL || row.type == MOD) {
							diffContainer.addView(cell(act, th, d, row.leftLine, "- " + row.leftText, delBg));
						}
						if (row.type == ADD || row.type == MOD) {
							diffContainer.addView(cell(act, th, d, row.rightLine, "+ " + row.rightText, addBg));
						}
					}
				}
			}
		};

		renderDiff[0].run();
		if (onApplyToActive != null) {
			sh.buttons("Close", "Take Right -> Editor", () -> {
				onApplyToActive.onApply(rightSrc[0]);
				Toast.makeText(act, "Applied comparison target into active editor", Toast.LENGTH_SHORT).show();
				return true;
			}).show();
		} else {
			sh.done("Close").show();
		}
	}

	private static void pickProjectFile(Activity act, VTheme th, File projectDir, java.util.function.Consumer<File> onPick) {
		if (projectDir == null) return;
		final Sheet s = new Sheet(act, th).title("Choose File to Compare", projectDir.getName());
		ArrayList<File> files = new ArrayList<File>();
		Fs.walk(projectDir, files, false, 400);
		int shown = 0;
		for (final File f : files) {
			String rel = Fs.rel(projectDir, f);
			if (Fs.shouldSkipForZip(rel) || Fs.isBinary(f)) continue;
			s.action(Ic.CODE, rel, f.length() + " B", false, () -> onPick.accept(f));
			shown++;
			if (shown >= 80) break;
		}
		s.done("Cancel").show();
	}

	private static LinearLayout cell(Context c, VTheme th, float d, int lineNo, String txt, int bg) {
		LinearLayout row = new LinearLayout(c);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setPadding((int) (4 * d), (int) (2 * d), (int) (4 * d), (int) (2 * d));
		if (bg != 0) row.setBackgroundColor(bg);

		TextView ln = new TextView(c);
		ln.setText(lineNo > 0 ? String.valueOf(lineNo) : "");
		ln.setTextColor(th.muted);
		ln.setTypeface(Typeface.MONOSPACE);
		ln.setTextSize(10.5f);
		ln.setGravity(Gravity.END);
		ln.setPadding(0, 0, (int) (6 * d), 0);
		row.addView(ln, new LinearLayout.LayoutParams((int) (28 * d), -2));

		TextView code = new TextView(c);
		code.setText(txt);
		code.setTextColor(th.fg);
		code.setTypeface(Typeface.MONOSPACE);
		code.setTextSize(11);
		row.addView(code, new LinearLayout.LayoutParams(0, -2, 1f));
		return row;
	}

	private static TextView label(Context c, String txt, int sp, int color, boolean bold) {
		TextView tv = new TextView(c);
		tv.setText(txt);
		tv.setTextSize(sp);
		tv.setTextColor(color);
		if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
		return tv;
	}

	private static TextView chip(Context c, VTheme th, float d, String txt, boolean active) {
		TextView b = label(c, txt, 12, active ? th.accent : th.fg, true);
		b.setGravity(Gravity.CENTER);
		b.setMinimumHeight((int) (48 * d));
		b.setPadding((int) (12 * d), (int) (8 * d), (int) (12 * d), (int) (8 * d));
		GradientDrawable g = new GradientDrawable();
		g.setColor(active ? ((0x22 << 24) | (th.accent & 0x00FFFFFF)) : th.surface);
		g.setCornerRadius(14 * d);
		g.setStroke(Math.max(1, (int) d), active ? th.accent : th.border);
		b.setBackground(g);
		return b;
	}
}
