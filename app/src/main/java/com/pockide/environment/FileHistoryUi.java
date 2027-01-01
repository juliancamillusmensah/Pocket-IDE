package com.pockide.environment;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Material 3 XML per-file Git commit history & line diff viewer backed by LocalGit snapshots.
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
		final Context m3Ctx = M3Ui.themedContext(act);
		final Sheet sh = new Sheet(act, th).title("File History & Diff", rel);

		View root = M3Ui.inflate(act, R.layout.sheet_file_history_m3, null, false);
		MaterialCardView emptyCard = root.findViewById(R.id.file_history_empty_card);
		TextView emptyText = root.findViewById(R.id.file_history_empty_text);
		LinearLayout body = root.findViewById(R.id.file_history_body);
		TextView revsLabel = root.findViewById(R.id.file_history_revs_label);
		LinearLayout commitsBox = root.findViewById(R.id.file_history_commits);
		final TextView diffHeader = root.findViewById(R.id.file_history_diff_header);
		MaterialCardView diffCard = root.findViewById(R.id.file_history_diff_card);
		final LinearLayout diffBox = root.findViewById(R.id.file_history_diff_box);
		MaterialButton restoreBtn = root.findViewById(R.id.file_history_restore_btn);

		M3Ui.styleCard(m3Ctx, emptyCard, th, 14, false);
		emptyText.setTextColor(th.muted);
		revsLabel.setTextColor(th.accent);
		diffHeader.setTextColor(th.accent);
		M3Ui.styleCard(m3Ctx, diffCard, th, 12, false);
		diffCard.setCardBackgroundColor(0xFF0E1117);
		M3Ui.styleFilledButton(restoreBtn, th);

		if (history.isEmpty()) {
			emptyCard.setVisibility(View.VISIBLE);
			body.setVisibility(View.GONE);
			emptyText.setText("No commits have modified " + file.getName() + " yet.\nMake a commit in Version Control to record snapshots.");
			sh.add(root, 4).done("Close").show();
			return;
		}

		final SimpleDateFormat fmt = new SimpleDateFormat("MMM d, HH:mm", Locale.getDefault());
		final String currentWorking = file.isFile() ? Fs.read(file) : "";
		final LocalGit.Commit[] selected = {history.get(0)};
		final List<MaterialCardView> commitCards = new ArrayList<MaterialCardView>();

		final Runnable renderDiff = () -> {
			diffBox.removeAllViews();
			LocalGit.Commit c = selected[0];
			diffHeader.setText("Commit " + c.shortId() + " (" + fmt.format(new Date(c.time)) + ") → Working Copy");
			String revText = LocalGit.commitFileText(project, c, rel);
			List<LocalGit.DiffLine> lines = LocalGit.unifiedDiff(rel, revText, currentWorking == null ? "" : currentWorking);
			int max = Math.min(lines.size(), 90);
			for (int i = 0; i < max; i++) {
				LocalGit.DiffLine dl = lines.get(i);
				TextView tv = new TextView(m3Ctx);
				tv.setText((dl.kind == '@' ? "" : dl.kind + " ") + dl.text);
				tv.setTypeface(Typeface.MONOSPACE);
				tv.setTextSize(11);
				tv.setTextColor(dl.kind == '+' ? 0xFF7EE787 : dl.kind == '-' ? 0xFFFF8080 : dl.kind == '@' ? th.accent : 0xFF9CA3AF);
				diffBox.addView(tv);
			}
			for (int i = 0; i < commitCards.size(); i++) {
				M3Ui.styleCard(m3Ctx, commitCards.get(i), th, 12, history.get(i) == selected[0]);
			}
		};

		int dp6 = M3Ui.dp(act, 6);
		int dp10 = M3Ui.dp(act, 10);
		int dp12 = M3Ui.dp(act, 12);
		for (final LocalGit.Commit c : history) {
			MaterialCardView card = new MaterialCardView(m3Ctx);
			M3Ui.styleCard(m3Ctx, card, th, 12, c == selected[0]);
			card.setMinimumHeight(M3Ui.dp(act, 48));

			LinearLayout col = new LinearLayout(m3Ctx);
			col.setOrientation(LinearLayout.VERTICAL);
			col.setPadding(dp12, dp10, dp12, dp10);

			TextView top = new TextView(m3Ctx);
			top.setText(c.shortId() + " · " + c.message);
			top.setTextColor(th.fg);
			top.setTextSize(13);
			top.setTypeface(Typeface.DEFAULT_BOLD);
			col.addView(top);

			TextView sub = new TextView(m3Ctx);
			sub.setText(fmt.format(new Date(c.time)) + " · " + c.branch);
			sub.setTextColor(th.muted);
			sub.setTextSize(11.5f);
			col.addView(sub);

			card.addView(col);
			card.setOnClickListener(v -> {
				selected[0] = c;
				renderDiff.run();
			});
			commitCards.add(card);
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
			lp.bottomMargin = dp6;
			commitsBox.addView(card, lp);
		}

		renderDiff.run();
		restoreBtn.setOnClickListener(v -> {
			if (LocalGit.restoreFileFromCommit(project, selected[0], rel)) {
				Toast.makeText(act, "Restored " + file.getName() + " from " + selected[0].shortId(), Toast.LENGTH_SHORT).show();
				sh.dismiss();
				if (onRestored != null) onRestored.run();
			} else {
				Toast.makeText(act, "Could not restore file from commit", Toast.LENGTH_SHORT).show();
			}
		});

		sh.add(root, 4).done("Close").show();
	}
}
