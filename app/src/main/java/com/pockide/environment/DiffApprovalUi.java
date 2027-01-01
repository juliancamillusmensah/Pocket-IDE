package com.pockide.environment;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

/**
 * Inline Material 3 Diff Approval modal used before AI agent or confirmable MCP tool edits
 * touch files or execute write/mutating tool actions. Supports Unified and Split Pane previews.
 */
final class DiffApprovalUi {
	interface Callback {
		void onResult(boolean approved, boolean applyAllRemaining);
	}

	private DiffApprovalUi() {}

	static void show(final Activity act, final VTheme th, final String path, final String oldText,
					 final String newText, final boolean isNewOrTool, final Callback cb) {
		View root = M3Ui.inflate(act, R.layout.dialog_diff_approval_m3, null, false);
		MaterialCardView sumCard = root.findViewById(R.id.diff_summary_card);
		MaterialCardView codeCard = root.findViewById(R.id.diff_code_card);
		M3Ui.styleCard(act, sumCard, th, 14, false);
		M3Ui.styleCard(act, codeCard, th, 14, false);
		codeCard.setCardBackgroundColor(th.bg);

		final DiffViewerUi.DiffSummary sum = DiffViewerUi.diff(oldText == null ? "" : oldText, newText == null ? "" : newText);
		final boolean isMcp = path != null && path.startsWith("MCP Tool:");

		TextView statsTv = root.findViewById(R.id.diff_stats_text);
		statsTv.setTextColor(th.fg);
		statsTv.setText((isMcp ? "MCP Tool Action" : (isNewOrTool ? "Create File" : "Proposed File Edit"))
				+ "  ·  +" + sum.added + " / -" + sum.removed + " lines");

		final TextView modeSub = root.findViewById(R.id.diff_mode_sub);
		modeSub.setTextColor(th.muted);

		final LinearLayout container = root.findViewById(R.id.diff_code_container);
		final boolean[] splitMode = {false};

		final TextView modeChip = root.findViewById(R.id.diff_mode_chip);
		final Runnable render = () -> {
			container.removeAllViews();
			M3Ui.stylePillChip(act, modeChip, th, splitMode[0]);
			modeChip.setText(splitMode[0] ? "Split Pane" : "Unified Diff");
			modeSub.setText(sum.hunkStarts.size() + " changed section" + (sum.hunkStarts.size() == 1 ? "" : "s")
					+ "  ·  Review before applying");
			renderDiffRows(act, th, container, sum, splitMode[0]);
		};
		modeChip.setMinimumHeight(M3Ui.dp(act, 48));
		modeChip.setGravity(Gravity.CENTER);
		modeChip.setPadding(M3Ui.dp(act, 14), M3Ui.dp(act, 8), M3Ui.dp(act, 14), M3Ui.dp(act, 8));
		modeChip.setTextSize(12);
		modeChip.setOnClickListener(v -> {
			splitMode[0] = !splitMode[0];
			render.run();
		});
		render.run();

		final String subtitle = isMcp
				? "Confirm MCP tool execution parameters"
				: (isNewOrTool ? "Review new file before writing" : "Approve diff before modifying workspace");
		final Sheet sh = new Sheet(act, th).title(path == null ? "Review Change" : path, subtitle);

		final boolean[] decided = {false};
		final boolean[] approved = {false};
		final boolean[] applyAll = {false};

		MaterialButton rejectBtn = root.findViewById(R.id.diff_btn_reject);
		MaterialButton allBtn = root.findViewById(R.id.diff_btn_apply_all);
		MaterialButton approveBtn = root.findViewById(R.id.diff_btn_apply);

		M3Ui.styleOutlinedButton(rejectBtn, th);
		rejectBtn.setTextColor(th.error);
		rejectBtn.setStrokeColor(ColorStateList.valueOf(M3Ui.alpha(th.error, 0x88)));
		M3Ui.styleOutlinedButton(allBtn, th);
		M3Ui.styleFilledButton(approveBtn, th);
		if (isMcp) {
			approveBtn.setText("Run Tool");
			allBtn.setText("Auto-Run");
		}

		rejectBtn.setOnClickListener(v -> {
			decided[0] = true;
			approved[0] = false;
			sh.dismiss();
		});
		allBtn.setOnClickListener(v -> {
			decided[0] = true;
			approved[0] = true;
			applyAll[0] = true;
			sh.dismiss();
		});
		approveBtn.setOnClickListener(v -> {
			decided[0] = true;
			approved[0] = true;
			sh.dismiss();
		});

		sh.add(root, 4);
		sh.onClose(() -> {
			if (cb != null) cb.onResult(decided[0] && approved[0], decided[0] && applyAll[0]);
		});
		sh.show();
	}

	private static void renderDiffRows(Activity act, VTheme th, LinearLayout container,
									   DiffViewerUi.DiffSummary sum, boolean splitMode) {
		int maxRows = Math.min(sum.rows.size(), 260);
		int addBg = 0x2422C55E;
		int delBg = 0x24EF4444;
		int modBg = 0x24EAB308;
		int addFg = 0xFF2EBD59;
		for (int i = 0; i < maxRows; i++) {
			DiffViewerUi.DiffRow r = sum.rows.get(i);
			if (splitMode) {
				LinearLayout row = new LinearLayout(act);
				row.setOrientation(LinearLayout.HORIZONTAL);
				row.addView(codeCell(act, th, r.leftLine, r.leftText,
						r.type == DiffViewerUi.DEL ? th.error : th.fg,
						r.type == DiffViewerUi.DEL ? delBg : (r.type == DiffViewerUi.MOD ? modBg : 0)),
						new LinearLayout.LayoutParams(M3Ui.dp(act, 220), -2));
				View mid = new View(act);
				mid.setBackgroundColor(th.border);
				row.addView(mid, new LinearLayout.LayoutParams(Math.max(1, M3Ui.dp(act, 1)), -1));
				row.addView(codeCell(act, th, r.rightLine, r.rightText,
						r.type == DiffViewerUi.ADD ? addFg : th.fg,
						r.type == DiffViewerUi.ADD ? addBg : (r.type == DiffViewerUi.MOD ? modBg : 0)),
						new LinearLayout.LayoutParams(M3Ui.dp(act, 220), -2));
				container.addView(row);
			} else {
				if (r.type == DiffViewerUi.SAME) {
					container.addView(codeCell(act, th, r.leftLine, "  " + r.leftText, th.muted, 0));
				} else {
					if (r.type == DiffViewerUi.DEL || r.type == DiffViewerUi.MOD) {
						container.addView(codeCell(act, th, r.leftLine, "- " + r.leftText, th.error, delBg));
					}
					if (r.type == DiffViewerUi.ADD || r.type == DiffViewerUi.MOD) {
						container.addView(codeCell(act, th, r.rightLine, "+ " + r.rightText, addFg, addBg));
					}
				}
			}
		}
		if (sum.rows.size() > maxRows) {
			TextView more = new TextView(act);
			more.setText("… " + (sum.rows.size() - maxRows) + " more lines");
			more.setTextColor(th.muted);
			more.setTextSize(11);
			more.setPadding(M3Ui.dp(act, 6), M3Ui.dp(act, 6), M3Ui.dp(act, 6), M3Ui.dp(act, 4));
			container.addView(more);
		}
	}

	private static LinearLayout codeCell(Activity act, VTheme th, int lineNo, String text, int fgCol, int bgCol) {
		LinearLayout row = new LinearLayout(act);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setPadding(M3Ui.dp(act, 4), M3Ui.dp(act, 2), M3Ui.dp(act, 6), M3Ui.dp(act, 2));
		if (bgCol != 0) row.setBackgroundColor(bgCol);

		TextView ln = new TextView(act);
		ln.setText(lineNo > 0 ? String.valueOf(lineNo) : "");
		ln.setTextColor(th.muted);
		ln.setTypeface(Typeface.MONOSPACE);
		ln.setTextSize(10.5f);
		ln.setGravity(Gravity.END);
		ln.setPadding(0, 0, M3Ui.dp(act, 8), 0);
		row.addView(ln, new LinearLayout.LayoutParams(M3Ui.dp(act, 30), -2));

		TextView code = new TextView(act);
		code.setText(text);
		code.setTextColor(fgCol);
		code.setTypeface(Typeface.MONOSPACE);
		code.setTextSize(11.5f);
		row.addView(code);
		return row;
	}
}
