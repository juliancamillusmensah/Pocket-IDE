package com.pockide.environment;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.divider.MaterialDivider;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/**
 * Material 3 XML bottom sheet for local Git-style commits, unified diffs, visual branch switching,
 * interactive conflict resolution (Git marker blocks & GitHub sync conflicts), file restore,
 * and remote GitHub pull/push sync.
 */
final class GitSheetUi {
	interface Host {
		void saveAll();
		void reloadProjectFiles();
		void openFile(File f);
		void openGitHubBuild();
	}

	static final int CHOICE_CURRENT = 0;
	static final int CHOICE_INCOMING = 1;
	static final int CHOICE_BOTH = 2;

	static final class ConflictBlock {
		final int index;
		final int startLine; // 1-based
		final String currentLabel;
		final String incomingLabel;
		final String currentText;
		final String incomingText;

		ConflictBlock(int index, int startLine, String currentLabel, String incomingLabel, String currentText, String incomingText) {
			this.index = index;
			this.startLine = startLine;
			this.currentLabel = currentLabel;
			this.incomingLabel = incomingLabel;
			this.currentText = currentText;
			this.incomingText = incomingText;
		}
	}

	static final class ConflictFile {
		final String relPath;
		final List<ConflictBlock> blocks;

		ConflictFile(String relPath, List<ConflictBlock> blocks) {
			this.relPath = relPath;
			this.blocks = blocks;
		}
	}

	private static final int GREEN = 0xFF34C759;
	private static final int TAB_CHANGES = 0, TAB_HISTORY = 1, TAB_BRANCHES = 2, TAB_CONFLICTS = 3, TAB_REMOTE = 4;

	private final Activity act;
	private final Context m3Ctx;
	private final VTheme th;
	private final File project;
	private final ExecutorService io;
	private final Host host;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final SimpleDateFormat fmt = new SimpleDateFormat("MMM d, HH:mm", Locale.getDefault());

	private Sheet sheet;
	private MaterialCardView bannerCard, initCard;
	private TextView bannerBranch, bannerSub;
	private MaterialButton quickBranchBtn;
	private HorizontalScrollView tabsScroll;
	private LinearLayout tabsRow, content;
	private Chip[] tabChips;
	private int tab = TAB_CHANGES;
	private GitHubSync.SyncPlan lastPlan;
	private String syncStatus = "";
	private boolean syncBusy;

	private GitSheetUi(Activity act, VTheme th, File project, ExecutorService io, Host host) {
		this.act = act;
		this.m3Ctx = M3Ui.themedContext(act);
		this.th = th;
		this.project = project;
		this.io = io;
		this.host = host;
	}

	static void show(Activity act, VTheme th, File project, ExecutorService io, Host host) {
		if (project == null) return;
		new GitSheetUi(act, th, project, io, host).open();
	}

	// ------------------------------------------------------------------ Conflict marker engine

	static List<ConflictBlock> parseMarkerBlocks(String content) {
		ArrayList<ConflictBlock> out = new ArrayList<ConflictBlock>();
		if (content == null || !content.contains("<<<<<<<")) return out;
		String norm = content.replace("\r\n", "\n");
		String[] lines = norm.split("\n", -1);
		int i = 0;
		int idx = 0;
		while (i < lines.length) {
			String line = lines[i];
			if (line.startsWith("<<<<<<<")) {
				int startLine = i + 1;
				String curLbl = line.length() > 7 ? line.substring(7).trim() : "Current";
				StringBuilder cur = new StringBuilder();
				StringBuilder inc = new StringBuilder();
				String incLbl = "Incoming";
				int state = 0; // 0 current, 1 base (ignore), 2 incoming
				int j = i + 1;
				boolean closed = false;
				while (j < lines.length) {
					String l = lines[j];
					if (l.startsWith("|||||||") && state == 0) {
						state = 1;
					} else if (l.startsWith("=======") && (state == 0 || state == 1)) {
						state = 2;
					} else if (l.startsWith(">>>>>>>") && state == 2) {
						incLbl = l.length() > 7 ? l.substring(7).trim() : "Incoming";
						closed = true;
						break;
					} else if (state == 0) {
						if (cur.length() > 0) cur.append('\n');
						cur.append(l);
					} else if (state == 2) {
						if (inc.length() > 0) inc.append('\n');
						inc.append(l);
					}
					j++;
				}
				if (closed) {
					out.add(new ConflictBlock(idx++, startLine, curLbl, incLbl, cur.toString(), inc.toString()));
					i = j + 1;
					continue;
				}
			}
			i++;
		}
		return out;
	}

	static String resolveMarkerConflict(String content, int blockIndex, int choice) {
		if (content == null) return "";
		String lineSep = content.contains("\r\n") ? "\r\n" : "\n";
		String norm = content.replace("\r\n", "\n");
		String[] lines = norm.split("\n", -1);
		StringBuilder out = new StringBuilder();
		int i = 0;
		int curBlock = 0;
		boolean firstLineWritten = false;
		while (i < lines.length) {
			String line = lines[i];
			if (line.startsWith("<<<<<<<")) {
				StringBuilder cur = new StringBuilder();
				StringBuilder inc = new StringBuilder();
				int state = 0;
				int j = i + 1;
				boolean closed = false;
				while (j < lines.length) {
					String l = lines[j];
					if (l.startsWith("|||||||") && state == 0) {
						state = 1;
					} else if (l.startsWith("=======") && (state == 0 || state == 1)) {
						state = 2;
					} else if (l.startsWith(">>>>>>>") && state == 2) {
						closed = true;
						break;
					} else if (state == 0) {
						if (cur.length() > 0) cur.append('\n');
						cur.append(l);
					} else if (state == 2) {
						if (inc.length() > 0) inc.append('\n');
						inc.append(l);
					}
					j++;
				}
				if (closed && curBlock == blockIndex) {
					String picked;
					if (choice == CHOICE_CURRENT) picked = cur.toString();
					else if (choice == CHOICE_INCOMING) picked = inc.toString();
					else picked = cur.length() > 0 && inc.length() > 0 ? cur + "\n" + inc : cur.length() > 0 ? cur.toString() : inc.toString();
					if (picked.length() > 0) {
						if (firstLineWritten) out.append('\n');
						out.append(picked);
						firstLineWritten = true;
					}
					curBlock++;
					i = j + 1;
					continue;
				}
				if (closed) curBlock++;
			}
			if (firstLineWritten) out.append('\n');
			out.append(line);
			firstLineWritten = true;
			i++;
		}
		String res = out.toString();
		return "\r\n".equals(lineSep) ? res.replace("\n", "\r\n") : res;
	}

	static String resolveAllMarkerConflicts(String content, int choice) {
		String cur = content == null ? "" : content;
		int guard = 0;
		while (guard++ < 100) {
			List<ConflictBlock> blocks = parseMarkerBlocks(cur);
			if (blocks.isEmpty()) break;
			cur = resolveMarkerConflict(cur, 0, choice);
		}
		return cur;
	}

	static List<ConflictFile> scanMarkerConflicts(File projectRoot) {
		ArrayList<ConflictFile> out = new ArrayList<ConflictFile>();
		if (projectRoot == null || !projectRoot.isDirectory()) return out;
		walkConflicts(projectRoot, projectRoot, out, 600);
		return out;
	}

	private static void walkConflicts(File root, File dir, List<ConflictFile> out, int limit) {
		if (out.size() >= 40) return;
		File[] fs = dir.listFiles();
		if (fs == null) return;
		Arrays.sort(fs, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
		for (File f : fs) {
			String n = f.getName();
			if (LocalGit.DIR.equals(n) || ".git".equals(n) || ".gradle".equals(n) || "build".equals(n) || "localbuild".equals(n)) continue;
			if (f.isDirectory()) {
				walkConflicts(root, f, out, limit);
			} else if (f.length() > 0 && f.length() <= 1_000_000) {
				String txt = Fs.read(f);
				if (txt != null && txt.contains("<<<<<<<") && txt.contains("=======") && txt.contains(">>>>>>>")) {
					List<ConflictBlock> blocks = parseMarkerBlocks(txt);
					if (!blocks.isEmpty()) {
						out.add(new ConflictFile(Fs.rel(root, f), blocks));
					}
				}
			}
		}
	}

	// ------------------------------------------------------------------ UI Helpers

	private int dp(int v) {
		return M3Ui.dp(act, v);
	}

	private static int alpha(int c, int a) {
		return M3Ui.alpha(c, a);
	}

	private GradientDrawable box(int fill, int radDp, int stroke) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(dp(th.r(radDp)));
		if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
		return g;
	}

	private TextView tv(String t, float sp, int color, boolean bold) {
		TextView v = new TextView(m3Ctx);
		v.setText(t);
		v.setTextSize(sp);
		v.setTextColor(color);
		if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
		return v;
	}

	private MaterialCardView card(boolean accentStroke) {
		MaterialCardView c = new MaterialCardView(m3Ctx);
		M3Ui.styleCard(m3Ctx, c, th, 14, accentStroke);
		return c;
	}

	private MaterialButton tonalBtn(String label, View.OnClickListener l) {
		MaterialButton b = new MaterialButton(m3Ctx);
		b.setText(label);
		b.setMinimumHeight(dp(48));
		b.setMinHeight(dp(48));
		b.setTextSize(12);
		M3Ui.styleTonalButton(b, th);
		b.setOnClickListener(l);
		return b;
	}

	private MaterialButton filledBtn(String label, boolean danger, View.OnClickListener l) {
		MaterialButton b = new MaterialButton(m3Ctx);
		b.setText(label);
		b.setMinimumHeight(dp(48));
		b.setMinHeight(dp(48));
		b.setTextSize(12);
		M3Ui.styleFilledButton(b, th, danger);
		b.setOnClickListener(l);
		return b;
	}

	private MaterialButton outlinedBtn(String label, View.OnClickListener l) {
		MaterialButton b = new MaterialButton(m3Ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
		b.setText(label);
		b.setMinimumHeight(dp(48));
		b.setMinHeight(dp(48));
		b.setTextSize(12);
		M3Ui.styleOutlinedButton(b, th);
		b.setOnClickListener(l);
		return b;
	}

	private EditText field(String hint, String val, boolean password) {
		EditText e = new EditText(m3Ctx);
		e.setHint(hint);
		e.setTextSize(14);
		e.setSingleLine(true);
		e.setText(val == null ? "" : val);
		if (password) {
			e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
		}
		M3Ui.styleInput(m3Ctx, e, th, 12);
		e.setPadding(dp(12), dp(10), dp(12), dp(10));
		return e;
	}

	private void toast(String m) {
		Toast.makeText(act, m, Toast.LENGTH_SHORT).show();
	}

	private void confirmSheet(String title, String message, String actionLabel, boolean danger, Runnable onConfirm) {
		Sheet cs = new Sheet(act, th).title(title, null);
		cs.message(message);
		cs.buttons("Cancel", actionLabel, () -> {
			onConfirm.run();
			return true;
		}).show();
	}

	// ------------------------------------------------------------------ Open & Navigation

	private void open() {
		host.saveAll();
		sheet = new Sheet(act, th).title("Version Control", "Commits, branches, conflicts & direct GitHub sync");
		View root = M3Ui.inflate(act, R.layout.sheet_git_m3, null, false);

		bannerCard = root.findViewById(R.id.git_banner_card);
		bannerBranch = root.findViewById(R.id.git_banner_branch);
		bannerSub = root.findViewById(R.id.git_banner_sub);
		quickBranchBtn = root.findViewById(R.id.git_quick_branch_btn);
		initCard = root.findViewById(R.id.git_init_card);
		tabsScroll = root.findViewById(R.id.git_tabs_scroll);
		tabsRow = root.findViewById(R.id.git_tabs_row);
		MaterialDivider div = root.findViewById(R.id.git_tabs_divider);
		content = root.findViewById(R.id.git_content);

		M3Ui.styleElevatedCard(m3Ctx, bannerCard, th, 14);
		bannerBranch.setTextColor(th.accent);
		bannerSub.setTextColor(th.muted);
		M3Ui.styleOutlinedButton(quickBranchBtn, th);
		M3Ui.styleDivider(div, th);

		if (!LocalGit.isRepo(project)) {
			tabsScroll.setVisibility(View.GONE);
			div.setVisibility(View.GONE);
			quickBranchBtn.setVisibility(View.GONE);
			bannerBranch.setText(project.getName());
			bannerSub.setText("Repository not initialized");
			renderInit(root);
		} else {
			initCard.setVisibility(View.GONE);
			quickBranchBtn.setOnClickListener(v -> showQuickBranchSwitcher());
			buildTabs();
			refresh();
		}
		sheet.add(root, 0).done("Close").show();
	}

	private void buildTabs() {
		tabsRow.removeAllViews();
		String[] names = {"Changes", "History", "Branches", "Conflicts", "Remote"};
		tabChips = new Chip[names.length];
		for (int i = 0; i < names.length; i++) {
			final int idx = i;
			Chip c = M3Ui.makeChip(act, th, names[i], tab == i, v -> {
				tab = idx;
				styleTabs();
				refresh();
			});
			tabChips[i] = c;
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(6);
			tabsRow.addView(c, lp);
		}
		Chip bld = M3Ui.makeChip(act, th, "Actions Build", false, v -> {
			sheet.dismiss();
			host.openGitHubBuild();
		});
		tabsRow.addView(bld);
	}

	private void styleTabs() {
		if (tabChips == null) return;
		for (int i = 0; i < tabChips.length; i++) {
			M3Ui.styleChip(act, tabChips[i], th, i == tab);
		}
	}

	private void renderInit(View root) {
		initCard.setVisibility(View.VISIBLE);
		M3Ui.styleCard(m3Ctx, initCard, th, 16, false);
		TextView t = root.findViewById(R.id.git_init_title);
		TextView d = root.findViewById(R.id.git_init_desc);
		MaterialButton btn = root.findViewById(R.id.git_init_btn);
		t.setText("Track changes in " + project.getName());
		t.setTextColor(th.fg);
		d.setTextColor(th.muted);
		M3Ui.styleFilledButton(btn, th);
		btn.setOnClickListener(v -> io.execute(() -> {
			try {
				String id = LocalGit.init(project, "Initial commit");
				ConsoleLog.info("VCS", "Initialized repo on main (" + id.substring(0, 7) + ")");
				main.post(() -> {
					toast("Repository initialized");
					sheet.dismiss();
					show(act, th, project, io, host);
				});
			} catch (Exception e) {
				main.post(() -> toast("Init failed: " + e.getMessage()));
			}
		}));
	}

	private void updateBanner(String branch, String sub) {
		bannerBranch.setText("⎇ " + branch);
		bannerSub.setText(sub);
	}

	private void refresh() {
		content.removeAllViews();
		content.addView(tv("Loading…", 13, th.muted, false));
		final int curTab = tab;
		io.execute(() -> {
			String branch = LocalGit.currentBranch(project);
			List<ConflictFile> conflicts = scanMarkerConflicts(project);
			int totalBlocks = 0;
			for (ConflictFile cf : conflicts) totalBlocks += cf.blocks.size();
			if (lastPlan != null) totalBlocks += lastPlan.conflictCount();
			final int conflictBadgeCount = totalBlocks;

			if (curTab == TAB_CHANGES) {
				List<LocalGit.Change> changes = LocalGit.status(project);
				main.post(() -> {
					updateConflictTabBadge(conflictBadgeCount);
					renderChanges(branch, changes, conflicts);
				});
			} else if (curTab == TAB_HISTORY) {
				List<LocalGit.Commit> commits = LocalGit.history(project);
				main.post(() -> {
					updateConflictTabBadge(conflictBadgeCount);
					renderHistory(branch, commits);
				});
			} else if (curTab == TAB_BRANCHES) {
				List<String> branches = LocalGit.branches(project);
				List<LocalGit.Change> changes = LocalGit.status(project);
				main.post(() -> {
					updateConflictTabBadge(conflictBadgeCount);
					renderBranches(branch, branches, !changes.isEmpty());
				});
			} else if (curTab == TAB_CONFLICTS) {
				main.post(() -> {
					updateConflictTabBadge(conflictBadgeCount);
					renderConflicts(branch, conflicts);
				});
			} else {
				GitHubSync.RemoteInfo remote = GitHubSync.readRemote(project);
				main.post(() -> {
					updateConflictTabBadge(conflictBadgeCount);
					renderRemote(branch, remote);
				});
			}
		});
	}

	private void updateConflictTabBadge(int count) {
		if (tabChips != null && tabChips.length > TAB_CONFLICTS) {
			tabChips[TAB_CONFLICTS].setText(count > 0 ? "Conflicts (" + count + ")" : "Conflicts");
		}
	}

	// ------------------------------------------------------------------ Quick Visual Branch Switcher

	private void showQuickBranchSwitcher() {
		io.execute(() -> {
			String cur = LocalGit.currentBranch(project);
			List<String> branches = LocalGit.branches(project);
			boolean dirty = !LocalGit.status(project).isEmpty();
			main.post(() -> {
				Sheet bs = new Sheet(act, th).title("Switch Branch", "Active: " + cur + (dirty ? " · Uncommitted changes" : ""));
				for (final String b : branches) {
					boolean active = b.equals(cur);
					MaterialCardView c = card(active);
					LinearLayout row = new LinearLayout(m3Ctx);
					row.setGravity(Gravity.CENTER_VERTICAL);
					row.setPadding(dp(12), dp(10), dp(12), dp(10));
					LinearLayout txt = new LinearLayout(m3Ctx);
					txt.setOrientation(LinearLayout.VERTICAL);
					txt.addView(tv((active ? "● " : "⎇ ") + b, 14, active ? th.accent : th.fg, true));
					txt.addView(tv(active ? "Currently checked out" : "Tap switch to check out branch", 11.5f, th.muted, false));
					row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));
					if (active) {
						TextView tag = tv("ACTIVE", 11, th.accent, true);
						tag.setPadding(dp(8), dp(4), dp(8), dp(4));
						tag.setBackground(box(alpha(th.accent, 0x22), 8, 0));
						row.addView(tag);
					} else {
						row.addView(tonalBtn("Switch", v -> {
							bs.dismiss();
							performBranchSwitch(b, dirty);
						}));
					}
					c.addView(row);
					bs.add(c, 6);
				}
				bs.buttons("Close", "Manage Branches", () -> {
					tab = TAB_BRANCHES;
					styleTabs();
					refresh();
					return true;
				}).show();
			});
		});
	}

	private void performBranchSwitch(String targetBranch, boolean dirty) {
		Runnable doSwitch = () -> io.execute(() -> {
			try {
				LocalGit.switchBranch(project, targetBranch);
				ConsoleLog.info("VCS", "Switched branch to " + targetBranch);
				main.post(() -> {
					host.reloadProjectFiles();
					toast("Switched to " + targetBranch);
					refresh();
				});
			} catch (Exception e) {
				main.post(() -> toast(e.getMessage()));
			}
		});
		if (dirty) {
			confirmSheet("Uncommitted changes", "Switching to '" + targetBranch + "' will replace uncommitted changes in your working tree. Continue?", "Switch", true, doSwitch);
		} else {
			doSwitch.run();
		}
	}

	// ------------------------------------------------------------------ Tab: Changes

	private void renderChanges(String branch, List<LocalGit.Change> changes, List<ConflictFile> conflicts) {
		content.removeAllViews();
		updateBanner(branch, changes.isEmpty() ? "Clean working tree" : changes.size() + " changed file" + (changes.size() == 1 ? "" : "s"));

		if (!conflicts.isEmpty()) {
			MaterialCardView alert = card(false);
			alert.setStrokeColor(th.warn);
			LinearLayout boxCol = new LinearLayout(m3Ctx);
			boxCol.setOrientation(LinearLayout.VERTICAL);
			boxCol.setPadding(dp(12), dp(10), dp(12), dp(10));
			boxCol.addView(tv("Merge conflict markers detected in " + conflicts.size() + " file(s)", 13, th.warn, true));
			boxCol.addView(tv("Resolve conflicts cleanly before committing.", 12, th.muted, false));
			MaterialButton resolveBtn = tonalBtn("Open Conflict Resolver", v -> {
				tab = TAB_CONFLICTS;
				styleTabs();
				refresh();
			});
			LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
			rlp.topMargin = dp(8);
			boxCol.addView(resolveBtn, rlp);
			alert.addView(boxCol);
			LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
			alp.bottomMargin = dp(8);
			content.addView(alert, alp);
		}

		if (!changes.isEmpty()) {
			MaterialCardView formCard = card(false);
			LinearLayout form = new LinearLayout(m3Ctx);
			form.setOrientation(LinearLayout.VERTICAL);
			form.setPadding(dp(12), dp(12), dp(12), dp(12));
			final EditText msg = field("Commit message (e.g. Fix button layout)", "", false);
			form.addView(msg, new LinearLayout.LayoutParams(-1, -2));

			MaterialButton commitBtn = filledBtn("Commit " + changes.size() + " change" + (changes.size() == 1 ? "" : "s"), false, v -> {
				String m = msg.getText().toString().trim();
				if (m.length() == 0) {
					toast("Enter a commit message");
					return;
				}
				host.saveAll();
				io.execute(() -> {
					try {
						String id = LocalGit.commit(project, m);
						ConsoleLog.info("VCS", "Committed " + id.substring(0, 7) + " on " + branch + ": " + m);
						main.post(() -> {
							toast("Committed " + id.substring(0, 7));
							refresh();
						});
					} catch (Exception e) {
						main.post(() -> toast(e.getMessage()));
					}
				});
			});
			LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
			clp.topMargin = dp(8);
			form.addView(commitBtn, clp);
			formCard.addView(form);
			content.addView(formCard);
		}

		for (final LocalGit.Change ch : changes) {
			MaterialCardView c = card(false);
			LinearLayout row = new LinearLayout(m3Ctx);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setMinimumHeight(dp(56));
			row.setPadding(dp(12), dp(8), dp(8), dp(8));

			int badgeColor = LocalGit.Change.ADDED.equals(ch.kind) ? GREEN : LocalGit.Change.DELETED.equals(ch.kind) ? th.error : th.accent;
			TextView badge = tv(ch.kind, 11, badgeColor, true);
			badge.setPadding(dp(8), dp(4), dp(8), dp(4));
			badge.setBackground(box(alpha(badgeColor, 0x26), 6, 0));
			row.addView(badge);

			TextView name = tv(ch.rel, 13, th.fg, false);
			name.setSingleLine(true);
			name.setEllipsize(TextUtils.TruncateAt.START);
			name.setPadding(dp(10), 0, dp(8), 0);
			row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));

			MaterialButton diffBtn = outlinedBtn("Diff", v -> showWorkingDiff(ch.rel));
			row.addView(diffBtn);

			MaterialButton revBtn = tonalBtn("Revert", v -> confirmSheet(
					"Revert " + ch.rel + "?",
					"Uncommitted changes in this file will be discarded and restored to HEAD.",
					"Revert",
					true,
					() -> io.execute(() -> {
						boolean ok = LocalGit.restoreFile(project, ch.rel);
						ConsoleLog.warn("VCS", "Reverted " + ch.rel);
						main.post(() -> {
							toast(ok ? "Reverted" : "Could not revert");
							host.reloadProjectFiles();
							refresh();
						});
					})));
			LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
			rlp.leftMargin = dp(6);
			row.addView(revBtn, rlp);

			c.addView(row);
			c.setOnClickListener(v -> showWorkingDiff(ch.rel));
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
			lp.topMargin = dp(8);
			content.addView(c, lp);
		}
	}

	// ------------------------------------------------------------------ Tab: History

	private void renderHistory(String branch, List<LocalGit.Commit> commits) {
		content.removeAllViews();
		updateBanner(branch, commits.size() + " commit" + (commits.size() == 1 ? "" : "s"));
		if (commits.isEmpty()) {
			content.addView(tv("No commits yet on " + branch, 13, th.muted, false));
			return;
		}
		for (final LocalGit.Commit commit : commits) {
			MaterialCardView cardView = card(false);
			LinearLayout inner = new LinearLayout(m3Ctx);
			inner.setOrientation(LinearLayout.VERTICAL);
			inner.setPadding(dp(14), dp(12), dp(14), dp(10));
			inner.addView(tv(commit.message, 14, th.fg, true));

			LinearLayout meta = new LinearLayout(m3Ctx);
			meta.setGravity(Gravity.CENTER_VERTICAL);
			TextView hash = tv(commit.shortId(), 11, th.accent, true);
			hash.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
			hash.setPadding(dp(7), dp(3), dp(7), dp(3));
			hash.setBackground(box(alpha(th.accent, 0x22), 6, 0));
			meta.addView(hash);

			TextView info = tv("  " + fmt.format(new Date(commit.time)) + " · " + commit.changedCount + " file" + (commit.changedCount == 1 ? "" : "s"), 12, th.muted, false);
			meta.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));
			meta.addView(outlinedBtn("Diff", v -> showCommitDiff(commit)));

			LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
			mlp.topMargin = dp(8);
			inner.addView(meta, mlp);
			cardView.addView(inner);
			cardView.setOnClickListener(v -> showCommitDiff(commit));
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
			lp.topMargin = dp(8);
			content.addView(cardView, lp);
		}
	}

	// ------------------------------------------------------------------ Tab: Branches (Visual Branch Switcher)

	private void renderBranches(String current, List<String> branches, boolean dirty) {
		content.removeAllViews();
		updateBanner(current, dirty ? "Commit changes before switching" : branches.size() + " branch(es) · Ready to switch");

		MaterialCardView createCard = card(false);
		LinearLayout create = new LinearLayout(m3Ctx);
		create.setGravity(Gravity.CENTER_VERTICAL);
		create.setPadding(dp(12), dp(10), dp(12), dp(10));
		final EditText in = field("New branch (e.g. feature/m3-ui)", "", false);
		create.addView(in, new LinearLayout.LayoutParams(0, -2, 1f));
		MaterialButton add = filledBtn("Create", false, v -> {
			String name = in.getText().toString().trim();
			if (name.length() == 0) {
				toast("Enter a branch name");
				return;
			}
			io.execute(() -> {
				try {
					LocalGit.createBranch(project, name, !dirty);
					ConsoleLog.info("VCS", "Created branch " + name);
					main.post(() -> {
						toast(dirty ? "Created branch " + name : "Switched to " + name);
						refresh();
					});
				} catch (Exception e) {
					main.post(() -> toast(e.getMessage()));
				}
			});
		});
		LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-2, -2);
		alp.leftMargin = dp(8);
		create.addView(add, alp);
		createCard.addView(create);
		content.addView(createCard);

		for (final String b : branches) {
			boolean active = b.equals(current);
			MaterialCardView rowCard = card(active);
			LinearLayout row = new LinearLayout(m3Ctx);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setMinimumHeight(dp(58));
			row.setPadding(dp(14), dp(10), dp(10), dp(10));

			LinearLayout infoCol = new LinearLayout(m3Ctx);
			infoCol.setOrientation(LinearLayout.VERTICAL);
			infoCol.addView(tv((active ? "● " : "⎇ ") + b, 14, active ? th.accent : th.fg, true));
			infoCol.addView(tv(active ? "Current HEAD branch" : "Local branch", 11.5f, th.muted, false));
			row.addView(infoCol, new LinearLayout.LayoutParams(0, -2, 1f));

			if (active) {
				TextView tag = tv("ACTIVE", 11, th.accent, true);
				tag.setPadding(dp(10), dp(5), dp(10), dp(5));
				tag.setBackground(box(alpha(th.accent, 0x24), 8, 0));
				row.addView(tag);
			} else {
				row.addView(tonalBtn("Switch", v -> performBranchSwitch(b, dirty)));
				MaterialButton del = outlinedBtn("Del", v -> confirmSheet(
						"Delete branch " + b + "?",
						"Remove local branch reference '" + b + "'.",
						"Delete",
						true,
						() -> io.execute(() -> {
							try {
								LocalGit.deleteBranch(project, b);
								main.post(this::refresh);
							} catch (Exception e) {
								main.post(() -> toast(e.getMessage()));
							}
						})));
				LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, -2);
				dlp.leftMargin = dp(6);
				row.addView(del, dlp);
			}
			rowCard.addView(row);
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
			lp.topMargin = dp(8);
			content.addView(rowCard, lp);
		}
	}

	// ------------------------------------------------------------------ Tab: Interactive Conflict Resolver

	private void renderConflicts(String branch, List<ConflictFile> files) {
		content.removeAllViews();
		int remoteConflicts = lastPlan == null ? 0 : lastPlan.conflictCount();
		updateBanner(branch, files.size() + " marker file(s) · " + remoteConflicts + " sync conflict(s)");

		if (files.isEmpty() && remoteConflicts == 0) {
			MaterialCardView emptyCard = card(false);
			LinearLayout col = new LinearLayout(m3Ctx);
			col.setOrientation(LinearLayout.VERTICAL);
			col.setPadding(dp(16), dp(18), dp(16), dp(18));
			col.addView(tv("✓ No conflicts found", 14, GREEN, true));
			col.addView(tv("Neither your working tree (<<<<<<< markers) nor the last remote sync plan has unresolved conflicts.", 12.5f, th.muted, false));
			emptyCard.addView(col);
			content.addView(emptyCard);
			return;
		}

		for (final ConflictFile cf : files) {
			for (final ConflictBlock block : cf.blocks) {
				MaterialCardView cc = card(false);
				cc.setStrokeColor(th.warn);
				LinearLayout col = new LinearLayout(m3Ctx);
				col.setOrientation(LinearLayout.VERTICAL);
				col.setPadding(dp(12), dp(12), dp(12), dp(12));

				LinearLayout head = new LinearLayout(m3Ctx);
				head.setGravity(Gravity.CENTER_VERTICAL);
				TextView title = tv(cf.relPath + " : line " + block.startLine, 13, th.fg, true);
				title.setSingleLine(true);
				title.setEllipsize(TextUtils.TruncateAt.START);
				head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
				head.addView(outlinedBtn("Open", v -> {
					sheet.dismiss();
					host.openFile(new File(project, cf.relPath));
				}));
				col.addView(head);

				// Current side
				TextView curHdr = tv("Current (" + block.currentLabel + ")", 11, GREEN, true);
				curHdr.setPadding(0, dp(8), 0, dp(3));
				col.addView(curHdr);
				TextView curBox = tv(block.currentText.isEmpty() ? "(empty)" : block.currentText, 11.5f, th.fg, false);
				curBox.setTypeface(Typeface.MONOSPACE);
				curBox.setPadding(dp(8), dp(6), dp(8), dp(6));
				curBox.setBackground(box(alpha(GREEN, 0x16), 8, alpha(GREEN, 0x55)));
				col.addView(curBox, new LinearLayout.LayoutParams(-1, -2));

				// Incoming side
				TextView incHdr = tv("Incoming (" + block.incomingLabel + ")", 11, th.accent, true);
				incHdr.setPadding(0, dp(8), 0, dp(3));
				col.addView(incHdr);
				TextView incBox = tv(block.incomingText.isEmpty() ? "(empty)" : block.incomingText, 11.5f, th.fg, false);
				incBox.setTypeface(Typeface.MONOSPACE);
				incBox.setPadding(dp(8), dp(6), dp(8), dp(6));
				incBox.setBackground(box(alpha(th.accent, 0x16), 8, alpha(th.accent, 0x55)));
				col.addView(incBox, new LinearLayout.LayoutParams(-1, -2));

				// Resolution buttons (48dp minHeight)
				LinearLayout actions = new LinearLayout(m3Ctx);
				actions.setOrientation(LinearLayout.HORIZONTAL);
				LinearLayout.LayoutParams blp1 = new LinearLayout.LayoutParams(0, -2, 1f);
				blp1.rightMargin = dp(4);
				MaterialButton bCur = tonalBtn("Current", v -> applyConflictChoice(cf.relPath, block.index, CHOICE_CURRENT));
				MaterialButton bInc = tonalBtn("Incoming", v -> applyConflictChoice(cf.relPath, block.index, CHOICE_INCOMING));
				MaterialButton bBoth = filledBtn("Both", false, v -> applyConflictChoice(cf.relPath, block.index, CHOICE_BOTH));
				actions.addView(bCur, blp1);
				LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(0, -2, 1f);
				blp2.rightMargin = dp(4);
				actions.addView(bInc, blp2);
				actions.addView(bBoth, new LinearLayout.LayoutParams(0, -2, 1f));

				LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
				alp.topMargin = dp(10);
				col.addView(actions, alp);

				cc.addView(col);
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
				lp.topMargin = dp(8);
				content.addView(cc, lp);
			}
		}

		if (remoteConflicts > 0 && lastPlan != null) {
			MaterialCardView remoteCard = card(true);
			LinearLayout rc = new LinearLayout(m3Ctx);
			rc.setOrientation(LinearLayout.VERTICAL);
			rc.setPadding(dp(12), dp(12), dp(12), dp(12));
			rc.addView(tv("Remote Sync Conflicts (" + remoteConflicts + ")", 13, th.accent, true));
			rc.addView(tv("Review side-by-side local vs remote conflicts from your last GitHub sync inspection.", 12, th.muted, false));
			MaterialButton rev = filledBtn("Open Sync Conflict Review", false, v -> showSyncReviewSheet(lastPlan, GitHubBuild.token(act)));
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
			lp.topMargin = dp(8);
			rc.addView(rev, lp);
			remoteCard.addView(rc);
			LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
			clp.topMargin = dp(10);
			content.addView(remoteCard, clp);
		}
	}

	private void applyConflictChoice(String relPath, int blockIndex, int choice) {
		io.execute(() -> {
			File f = new File(project, relPath);
			String prev = f.isFile() ? Fs.read(f) : "";
			String updated = resolveMarkerConflict(prev, blockIndex, choice);
			Fs.write(f, updated);
			ConsoleLog.info("VCS", "Resolved conflict #" + (blockIndex + 1) + " in " + relPath);
			main.post(() -> {
				host.reloadProjectFiles();
				toast("Resolved conflict in " + relPath);
				refresh();
			});
		});
	}

	// ------------------------------------------------------------------ Tab: Remote GitHub Sync + Interactive Review

	private void renderRemote(String localBranch, GitHubSync.RemoteInfo remote) {
		content.removeAllViews();
		String sub = remote.repo.length() > 0
				? remote.repo + " · " + remote.branch + (remote.commitSha.length() > 7 ? " (" + remote.commitSha.substring(0, 7) + ")" : "")
				: "Link a GitHub repository to pull & push commits directly";
		updateBanner(localBranch, sub);

		MaterialCardView cardView = card(false);
		LinearLayout card = new LinearLayout(m3Ctx);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setPadding(dp(14), dp(12), dp(14), dp(14));
		card.addView(tv("GitHub Repository Sync", 14, th.fg, true));
		TextView note = tv("Pull updates and push commits directly to a branch without creating or triggering GitHub Actions workflows.", 12, th.muted, false);
		note.setPadding(0, dp(3), 0, dp(10));
		card.addView(note);

		final EditText repoIn = field("owner/repo or https://github.com/owner/repo", remote.repo, false);
		card.addView(repoIn, new LinearLayout.LayoutParams(-1, -2));

		LinearLayout brTok = new LinearLayout(m3Ctx);
		final EditText branchIn = field("Branch (e.g. main)", remote.branch.length() > 0 ? remote.branch : "main", false);
		final EditText tokenIn = field("Token (needed for private / push)", GitHubBuild.token(act), true);
		brTok.addView(branchIn, new LinearLayout.LayoutParams(0, -2, 1f));
		LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1.4f);
		tlp.leftMargin = dp(8);
		brTok.addView(tokenIn, tlp);
		LinearLayout.LayoutParams btlp = new LinearLayout.LayoutParams(-1, -2);
		btlp.topMargin = dp(8);
		card.addView(brTok, btlp);

		if (syncStatus.length() > 0) {
			TextView st = tv(syncStatus, 12, th.accent, false);
			st.setPadding(dp(2), dp(8), dp(2), dp(2));
			card.addView(st);
		}

		MaterialButton inspectBtn = filledBtn(syncBusy ? "Inspecting…" : "Review Diffs & Sync", false, v -> {
			if (syncBusy) return;
			String r = repoIn.getText().toString().trim();
			String b = branchIn.getText().toString().trim();
			String tok = tokenIn.getText().toString().trim();
			if (tok.length() > 0) GitHubBuild.saveToken(act, tok);
			if (r.length() == 0) {
				toast("Enter owner/repo or GitHub URL");
				return;
			}
			host.saveAll();
			syncBusy = true;
			syncStatus = "Checking " + r + "…";
			renderRemote(localBranch, remote);
			io.execute(() -> {
				try {
					GitHubSync.SyncPlan plan = GitHubSync.inspectSync(act, project, r, b, tok,
							msg -> main.post(() -> {
								syncStatus = msg;
								if (tab == TAB_REMOTE) renderRemote(localBranch, remote);
							}));
					lastPlan = plan;
					main.post(() -> {
						syncBusy = false;
						syncStatus = "";
						renderRemote(localBranch, GitHubSync.readRemote(project));
						showSyncReviewSheet(plan, tok);
					});
				} catch (Exception e) {
					ConsoleLog.error("VCS", "Sync inspect failed: " + e.getMessage());
					main.post(() -> {
						syncBusy = false;
						syncStatus = "Error: " + e.getMessage();
						renderRemote(localBranch, remote);
					});
				}
			});
		});
		LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
		ilp.topMargin = dp(10);
		card.addView(inspectBtn, ilp);
		cardView.addView(card);
		content.addView(cardView);

		if (lastPlan != null && remote.repo.equals(lastPlan.repo)) {
			MaterialButton prevBtn = tonalBtn("Re-open Last Review (" + lastPlan.items.size() + " changes)",
					v -> showSyncReviewSheet(lastPlan, tokenIn.getText().toString().trim()));
			LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
			plp.topMargin = dp(10);
			content.addView(prevBtn, plp);
		}
	}

	private void showSyncReviewSheet(final GitHubSync.SyncPlan plan, final String token) {
		final Sheet rs = new Sheet(act, th).title("Review Sync Changes", plan.repo + " · " + plan.branch);
		final LinearLayout body = new LinearLayout(m3Ctx);
		body.setOrientation(LinearLayout.VERTICAL);

		final Runnable[] rebuild = new Runnable[1];
		rebuild[0] = () -> {
			body.removeAllViews();
			int conflicts = plan.conflictCount();
			int unresolved = plan.unresolvedConflictCount();
			int incoming = plan.incomingCount();
			int outgoing = plan.outgoingCount();

			String summary = plan.items.isEmpty()
					? "In sync — local and remote match"
					: incoming + " incoming · " + outgoing + " outgoing" + (conflicts > 0 ? " · " + conflicts + " conflict(s)" : "");
			MaterialCardView sumCard = card(true);
			TextView sumTv = tv("⎇  " + plan.branch + "  ·  " + summary, 13, th.accent, true);
			sumTv.setPadding(dp(12), dp(10), dp(12), dp(10));
			sumCard.addView(sumTv);
			body.addView(sumCard);

			if (plan.items.isEmpty()) {
				TextView clean = tv("No differences found between your workspace and " + plan.repo + "@" + plan.branch + ".", 13, th.muted, false);
				clean.setPadding(dp(4), dp(14), dp(4), dp(6));
				body.addView(clean);
				return;
			}

			ArrayList<GitHubSync.SyncItem> sorted = new ArrayList<GitHubSync.SyncItem>(plan.items);
			Collections.sort(sorted, new Comparator<GitHubSync.SyncItem>() {
				@Override
				public int compare(GitHubSync.SyncItem a, GitHubSync.SyncItem b) {
					int ra = a.isConflict() ? 0 : a.isIncoming() ? 1 : 2;
					int rb = b.isConflict() ? 0 : b.isIncoming() ? 1 : 2;
					return ra != rb ? ra - rb : a.relPath.compareTo(b.relPath);
				}
			});

			for (final GitHubSync.SyncItem it : sorted) {
				MaterialCardView rowCard = card(false);
				if (it.isConflict()) rowCard.setStrokeColor(th.warn);
				LinearLayout row = new LinearLayout(m3Ctx);
				row.setOrientation(LinearLayout.VERTICAL);
				row.setPadding(dp(12), dp(10), dp(12), dp(10));

				LinearLayout top = new LinearLayout(m3Ctx);
				top.setGravity(Gravity.CENTER_VERTICAL);
				int bColor = it.isConflict() ? th.warn : it.isIncoming() ? GREEN : th.accent;
				TextView badge = tv(it.badge(), 10, bColor, true);
				badge.setPadding(dp(7), dp(3), dp(7), dp(3));
				badge.setBackground(box(alpha(bColor, 0x24), 6, 0));
				top.addView(badge);

				TextView path = tv(it.relPath, 13, th.fg, true);
				path.setSingleLine(true);
				path.setEllipsize(TextUtils.TruncateAt.START);
				path.setPadding(dp(8), 0, dp(8), 0);
				top.addView(path, new LinearLayout.LayoutParams(0, -2, 1f));

				top.addView(outlinedBtn("Diff", v -> showSyncItemDiff(it)));
				row.addView(top);

				LinearLayout resRow = new LinearLayout(m3Ctx);
				resRow.setGravity(Gravity.CENTER_VERTICAL);
				resRow.setPadding(0, dp(8), 0, 0);
				if (it.isConflict()) {
					resRow.addView(choiceChip("Keep Local", it.resolution == GitHubSync.Resolution.KEEP_LOCAL, v -> {
						it.resolution = GitHubSync.Resolution.KEEP_LOCAL;
						rebuild[0].run();
					}));
					resRow.addView(choiceChip("Take Remote", it.resolution == GitHubSync.Resolution.TAKE_REMOTE, v -> {
						it.resolution = GitHubSync.Resolution.TAKE_REMOTE;
						rebuild[0].run();
					}));
					resRow.addView(choiceChip("Skip", it.resolution == GitHubSync.Resolution.SKIP, v -> {
						it.resolution = GitHubSync.Resolution.SKIP;
						rebuild[0].run();
					}));
				} else {
					boolean inc = it.resolution != GitHubSync.Resolution.SKIP;
					resRow.addView(choiceChip(inc ? "Included" : "Skipped", inc, v -> {
						it.resolution = inc ? GitHubSync.Resolution.SKIP : GitHubSync.Resolution.AUTO;
						rebuild[0].run();
					}));
					TextView hint = tv(it.isIncoming() ? "Will apply on Pull" : "Will commit on Push", 11, th.muted, false);
					hint.setPadding(dp(8), 0, 0, 0);
					resRow.addView(hint);
				}
				row.addView(resRow);
				rowCard.addView(row);

				LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
				rlp.topMargin = dp(8);
				body.addView(rowCard, rlp);
			}

			if (unresolved > 0) {
				TextView warn = tv("Choose Keep Local, Take Remote, or Skip for all " + unresolved + " conflict(s) before pushing.", 12, th.warn, true);
				warn.setPadding(dp(4), dp(10), dp(4), 0);
				body.addView(warn);
			}

			if (incoming > 0 || hasTakeRemote(plan)) {
				MaterialButton pullBtn = filledBtn("Pull Remote Changes", false, v -> io.execute(() -> {
					try {
						int n = GitHubSync.applyPull(project, token, plan, null);
						ConsoleLog.info("VCS", "Pulled " + n + " file(s) from " + plan.repo + "@" + plan.branch);
						main.post(() -> {
							toast("Pulled " + n + " update(s)");
							rs.dismiss();
							host.reloadProjectFiles();
							refresh();
						});
					} catch (Exception e) {
						ConsoleLog.error("VCS", "Pull failed: " + e.getMessage());
						main.post(() -> toast("Pull failed: " + e.getMessage()));
					}
				}));
				LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
				plp.topMargin = dp(12);
				body.addView(pullBtn, plp);
			}

			if (outgoing > 0) {
				MaterialCardView pushCardView = card(false);
				LinearLayout pushCard = new LinearLayout(m3Ctx);
				pushCard.setOrientation(LinearLayout.VERTICAL);
				pushCard.setPadding(dp(12), dp(12), dp(12), dp(12));
				pushCard.addView(tv("Push " + outgoing + " change(s) to " + plan.branch, 13, th.fg, true));
				TextView pNote = tv("Creates a direct commit via GitHub Git Data API — does not trigger Actions builds.", 11, th.muted, false);
				pNote.setPadding(0, dp(2), 0, dp(8));
				pushCard.addView(pNote);
				final EditText msgIn = field("Commit message", "Update from Pocket IDE", false);
				pushCard.addView(msgIn, new LinearLayout.LayoutParams(-1, -2));

				MaterialButton pushBtn = filledBtn("Push Commit Now", false, v -> {
					if (plan.unresolvedConflictCount() > 0) {
						toast("Resolve conflicts first");
						return;
					}
					String cm = msgIn.getText().toString().trim();
					String tok = token.length() > 0 ? token : GitHubBuild.token(act);
					if (tok.length() == 0) {
						toast("Add a GitHub Personal Access Token first");
						return;
					}
					io.execute(() -> {
						try {
							String sha = GitHubSync.applyPush(project, tok, plan, cm, null);
							ConsoleLog.info("VCS", "Pushed commit " + sha + " to " + plan.repo + "@" + plan.branch);
							main.post(() -> {
								toast("Pushed commit " + sha);
								rs.dismiss();
								refresh();
							});
						} catch (Exception e) {
							ConsoleLog.error("VCS", "Push failed: " + e.getMessage());
							main.post(() -> toast("Push failed: " + e.getMessage()));
						}
					});
				});
				pushBtn.setEnabled(unresolved == 0);
				LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(-1, -2);
				pblp.topMargin = dp(8);
				pushCard.addView(pushBtn, pblp);
				pushCardView.addView(pushCard);

				LinearLayout.LayoutParams pclp = new LinearLayout.LayoutParams(-1, -2);
				pclp.topMargin = dp(10);
				body.addView(pushCardView, pclp);
			}
		};

		rebuild[0].run();
		rs.add(body, 4).done("Close").show();
	}

	private View choiceChip(String label, boolean on, View.OnClickListener l) {
		Chip c = M3Ui.makeChip(act, th, label, on, l);
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
		lp.rightMargin = dp(6);
		c.setLayoutParams(lp);
		return c;
	}

	private static boolean hasTakeRemote(GitHubSync.SyncPlan plan) {
		for (GitHubSync.SyncItem it : plan.items) {
			if (it.isConflict() && it.resolution == GitHubSync.Resolution.TAKE_REMOTE) return true;
		}
		return false;
	}

	private void showSyncItemDiff(GitHubSync.SyncItem it) {
		if (it.binary) {
			new Sheet(act, th).title(it.relPath, it.badge())
					.message("Local: " + it.localText + "\nRemote: " + it.remoteText)
					.done("Close").show();
			return;
		}
		String oldT;
		String newT;
		String sub;
		if (it.isIncoming()) {
			oldT = it.localText;
			newT = it.remoteText;
			sub = "Remote vs Local (Incoming)";
		} else if (it.isOutgoing()) {
			oldT = it.remoteText;
			newT = it.localText;
			sub = "Local vs Remote (Outgoing)";
		} else {
			oldT = it.remoteText;
			newT = it.localText;
			sub = "Conflict: - Remote  vs  + Local";
		}
		List<LocalGit.DiffLine> lines = LocalGit.unifiedDiff(it.relPath, oldT, newT);
		showDiffSheet(it.relPath, sub, lines, null);
	}

	private void showWorkingDiff(String rel) {
		io.execute(() -> {
			List<LocalGit.DiffLine> lines = LocalGit.diffWorking(project, rel);
			main.post(() -> showDiffSheet(rel, "Working copy vs HEAD", lines, () -> host.openFile(new File(project, rel))));
		});
	}

	private void showCommitDiff(LocalGit.Commit c) {
		io.execute(() -> {
			List<LocalGit.DiffLine> lines = LocalGit.diffCommit(project, c);
			main.post(() -> showDiffSheet(c.shortId() + " · " + c.message, fmt.format(new Date(c.time)), lines, null));
		});
	}

	private void showDiffSheet(String title, String sub, List<LocalGit.DiffLine> lines, Runnable openAction) {
		Sheet ds = new Sheet(act, th).title(title, sub);
		MaterialCardView cardView = card(false);
		cardView.setCardBackgroundColor(th.bg);
		HorizontalScrollView hsv = new HorizontalScrollView(m3Ctx);
		LinearLayout col = new LinearLayout(m3Ctx);
		col.setOrientation(LinearLayout.VERTICAL);
		col.setPadding(dp(10), dp(10), dp(10), dp(10));

		for (LocalGit.DiffLine dl : lines) {
			TextView line = new TextView(m3Ctx);
			line.setTypeface(Typeface.MONOSPACE);
			line.setTextSize(11.5f);
			line.setPadding(dp(8), dp(2), dp(8), dp(2));
			if (dl.kind == '+') {
				line.setText("+ " + dl.text);
				line.setTextColor(GREEN);
				line.setBackgroundColor(alpha(GREEN, 0x1A));
			} else if (dl.kind == '-') {
				line.setText("- " + dl.text);
				line.setTextColor(th.error);
				line.setBackgroundColor(alpha(th.error, 0x1A));
			} else if (dl.kind == '@') {
				line.setText(dl.text);
				line.setTextColor(th.accent);
				line.setPadding(dp(8), dp(6), dp(8), dp(3));
			} else {
				line.setText("  " + dl.text);
				line.setTextColor(th.muted);
			}
			col.addView(line, new LinearLayout.LayoutParams(-1, -2));
		}
		hsv.addView(col);
		cardView.addView(hsv);
		ds.add(cardView, 4);
		if (openAction != null) {
			ds.buttons("Close", "Open file", () -> {
				openAction.run();
				return true;
			});
		} else {
			ds.done("Close");
		}
		ds.show();
	}
}
