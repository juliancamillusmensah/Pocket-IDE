package com.pockide.environment;

import android.app.Activity;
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

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/**
 * Liquid Glass bottom sheet for local Git-style commits, unified diffs, branches, file restore,
 * and remote GitHub pull/push sync with interactive diff & conflict review (without triggering Actions).
 */
final class GitSheetUi {
	interface Host {
		void saveAll();
		void reloadProjectFiles();
		void openFile(File f);
		void openGitHubBuild();
	}

	private static final int GREEN = 0xFF34C759;
	private static final int TAB_CHANGES = 0, TAB_HISTORY = 1, TAB_BRANCHES = 2, TAB_REMOTE = 3;

	private final Activity act;
	private final VTheme th;
	private final File project;
	private final ExecutorService io;
	private final Host host;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final SimpleDateFormat fmt = new SimpleDateFormat("MMM d, HH:mm", Locale.getDefault());

	private Sheet sheet;
	private LinearLayout content;
	private int tab = TAB_CHANGES;
	private TextView[] tabChips;
	private GitHubSync.SyncPlan lastPlan;
	private String syncStatus = "";
	private boolean syncBusy;

	private GitSheetUi(Activity act, VTheme th, File project, ExecutorService io, Host host) {
		this.act = act;
		this.th = th;
		this.project = project;
		this.io = io;
		this.host = host;
	}

	static void show(Activity act, VTheme th, File project, ExecutorService io, Host host) {
		if (project == null) return;
		new GitSheetUi(act, th, project, io, host).open();
	}

	private int dp(int v) {
		return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f);
	}

	private static int alpha(int c, int a) {
		return (a << 24) | (c & 0x00FFFFFF);
	}

	private GradientDrawable box(int fill, int radDp, int stroke) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(dp(th.r(radDp)));
		if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
		return g;
	}

	private TextView tv(String t, int sp, int color, boolean bold) {
		TextView v = new TextView(act);
		v.setText(t);
		v.setTextSize(sp);
		v.setTextColor(color);
		if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
		return v;
	}

	private TextView chip(String label, boolean on, View.OnClickListener l) {
		TextView t = tv(label, 12, on ? th.onAccent : th.fg, on);
		t.setPadding(dp(12), dp(7), dp(12), dp(7));
		t.setBackground(box(on ? th.accent : th.surface, 12, on ? 0 : th.border));
		t.setOnClickListener(l);
		return t;
	}

	private EditText field(String hint, String val, boolean password) {
		EditText e = new EditText(act);
		e.setHint(hint);
		e.setHintTextColor(th.muted);
		e.setTextColor(th.fg);
		e.setTextSize(14);
		e.setSingleLine(true);
		e.setText(val == null ? "" : val);
		if (password) {
			e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
		}
		e.setBackground(box(th.bg, 10, th.border));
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

	private void open() {
		host.saveAll();
		sheet = new Sheet(act, th).title("Version Control", "Local commits, branches & direct GitHub sync");
		content = new LinearLayout(act);
		content.setOrientation(LinearLayout.VERTICAL);

		if (!LocalGit.isRepo(project)) {
			renderInit();
		} else {
			HorizontalScrollView hsv = new HorizontalScrollView(act);
			hsv.setHorizontalScrollBarEnabled(false);
			LinearLayout nav = new LinearLayout(act);
			nav.setPadding(0, dp(4), 0, dp(10));
			nav.setGravity(Gravity.CENTER_VERTICAL);
			String[] names = {"Changes", "History", "Branches", "Remote"};
			tabChips = new TextView[names.length];
			for (int i = 0; i < names.length; i++) {
				final int idx = i;
				TextView c = chip(names[i], tab == i, v -> {
					tab = idx;
					styleTabs();
					refresh();
				});
				tabChips[i] = c;
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
				lp.rightMargin = dp(6);
				nav.addView(c, lp);
			}
			TextView bld = chip("Actions Build", false, v -> {
				sheet.dismiss();
				host.openGitHubBuild();
			});
			nav.addView(bld);
			hsv.addView(nav);
			sheet.add(hsv, 0);
			sheet.add(content, 0);
			refresh();
		}
		sheet.done("Close").show();
	}

	private void styleTabs() {
		if (tabChips == null) return;
		for (int i = 0; i < tabChips.length; i++) {
			boolean on = i == tab;
			tabChips[i].setTextColor(on ? th.onAccent : th.fg);
			tabChips[i].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
			tabChips[i].setBackground(box(on ? th.accent : th.surface, 12, on ? 0 : th.border));
		}
	}

	private void renderInit() {
		LinearLayout card = new LinearLayout(act);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setPadding(dp(16), dp(16), dp(16), dp(16));
		card.setBackground(box(th.surface, 16, th.border));
		card.addView(tv("Track changes in " + project.getName(), 16, th.fg, true));
		TextView d = tv("Initialize version control to inspect diffs, commit checkpoints, switch branches offline, and pull or push commits to GitHub.", 13, th.muted, false);
		d.setPadding(0, dp(6), 0, dp(12));
		card.addView(d);
		TextView initBtn = chip("Initialize Repository", true, v -> {
			io.execute(() -> {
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
			});
		});
		initBtn.setGravity(Gravity.CENTER);
		card.addView(initBtn, new LinearLayout.LayoutParams(-1, -2));
		sheet.add(card, 6);
	}

	private void refresh() {
		content.removeAllViews();
		content.addView(tv("Loading…", 13, th.muted, false));
		final int curTab = tab;
		io.execute(() -> {
			String branch = LocalGit.currentBranch(project);
			if (curTab == TAB_CHANGES) {
				List<LocalGit.Change> changes = LocalGit.status(project);
				main.post(() -> renderChanges(branch, changes));
			} else if (curTab == TAB_HISTORY) {
				List<LocalGit.Commit> commits = LocalGit.history(project);
				main.post(() -> renderHistory(branch, commits));
			} else if (curTab == TAB_BRANCHES) {
				List<String> branches = LocalGit.branches(project);
				List<LocalGit.Change> changes = LocalGit.status(project);
				main.post(() -> renderBranches(branch, branches, !changes.isEmpty()));
			} else {
				GitHubSync.RemoteInfo remote = GitHubSync.readRemote(project);
				main.post(() -> renderRemote(branch, remote));
			}
		});
	}

	private void renderChanges(String branch, List<LocalGit.Change> changes) {
		content.removeAllViews();
		content.addView(branchBanner(branch, changes.size() == 0 ? "Clean working tree" : changes.size() + " changed file" + (changes.size() == 1 ? "" : "s")));

		if (!changes.isEmpty()) {
			LinearLayout form = new LinearLayout(act);
			form.setOrientation(LinearLayout.VERTICAL);
			form.setPadding(dp(12), dp(10), dp(12), dp(12));
			form.setBackground(box(th.surface, 14, th.border));
			final EditText msg = field("Commit message (e.g. Fix button layout)", "", false);
			form.addView(msg, new LinearLayout.LayoutParams(-1, -2));

			TextView commitBtn = chip("Commit " + changes.size() + " change" + (changes.size() == 1 ? "" : "s"), true, v -> {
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
			commitBtn.setGravity(Gravity.CENTER);
			LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
			clp.topMargin = dp(8);
			form.addView(commitBtn, clp);
			LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
			flp.topMargin = dp(10);
			content.addView(form, flp);
		}

		for (LocalGit.Change ch : changes) {
			LinearLayout row = new LinearLayout(act);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setPadding(dp(12), dp(10), dp(12), dp(10));
			row.setBackground(box(th.surface, 12, th.border));
			int badgeColor = LocalGit.Change.ADDED.equals(ch.kind) ? GREEN : LocalGit.Change.DELETED.equals(ch.kind) ? th.error : th.accent;
			TextView badge = tv(ch.kind, 11, badgeColor, true);
			badge.setPadding(dp(7), dp(3), dp(7), dp(3));
			badge.setBackground(box(alpha(badgeColor, 0x26), 6, 0));
			row.addView(badge);

			TextView name = tv(ch.rel, 13, th.fg, false);
			name.setSingleLine(true);
			name.setEllipsize(TextUtils.TruncateAt.START);
			name.setPadding(dp(10), 0, dp(8), 0);
			row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));

			row.addView(chip("Diff", false, v -> showWorkingDiff(ch.rel)));
			TextView revert = chip("Revert", false, v -> confirmSheet(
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
			row.addView(revert, rlp);

			row.setOnClickListener(v -> showWorkingDiff(ch.rel));
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
			lp.topMargin = dp(8);
			content.addView(row, lp);
		}
	}

	private void renderHistory(String branch, List<LocalGit.Commit> commits) {
		content.removeAllViews();
		content.addView(branchBanner(branch, commits.size() + " commit" + (commits.size() == 1 ? "" : "s")));
		if (commits.isEmpty()) {
			content.addView(tv("No commits yet on " + branch, 13, th.muted, false));
			return;
		}
		for (LocalGit.Commit c : commits) {
			LinearLayout card = new LinearLayout(act);
			card.setOrientation(LinearLayout.VERTICAL);
			card.setPadding(dp(14), dp(12), dp(14), dp(12));
			card.setBackground(box(th.surface, 14, th.border));
			card.addView(tv(c.message, 14, th.fg, true));
			LinearLayout meta = new LinearLayout(act);
			meta.setGravity(Gravity.CENTER_VERTICAL);
			TextView hash = tv(c.shortId(), 11, th.accent, true);
			hash.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
			hash.setPadding(dp(6), dp(2), dp(6), dp(2));
			hash.setBackground(box(alpha(th.accent, 0x22), 6, 0));
			meta.addView(hash);
			TextView info = tv("  " + fmt.format(new Date(c.time)) + " · " + c.changedCount + " file" + (c.changedCount == 1 ? "" : "s"), 12, th.muted, false);
			meta.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));
			meta.addView(chip("Diff", false, v -> showCommitDiff(c)));
			LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
			mlp.topMargin = dp(6);
			card.addView(meta, mlp);
			card.setOnClickListener(v -> showCommitDiff(c));
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
			lp.topMargin = dp(8);
			content.addView(card, lp);
		}
	}

	private void renderBranches(String current, List<String> branches, boolean dirty) {
		content.removeAllViews();
		content.addView(branchBanner(current, dirty ? "Commit changes before switching" : "Ready to switch"));

		LinearLayout create = new LinearLayout(act);
		create.setGravity(Gravity.CENTER_VERTICAL);
		final EditText in = field("New branch name (e.g. feature/ui)", "", false);
		create.addView(in, new LinearLayout.LayoutParams(0, -2, 1f));
		TextView add = chip("Create", true, v -> {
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
		LinearLayout.LayoutParams crp = new LinearLayout.LayoutParams(-1, -2);
		crp.topMargin = dp(10);
		content.addView(create, crp);

		for (final String b : branches) {
			boolean active = b.equals(current);
			LinearLayout row = new LinearLayout(act);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setPadding(dp(14), dp(12), dp(14), dp(12));
			row.setBackground(box(th.surface, 14, active ? th.accent : th.border));
			row.addView(tv(b, 14, active ? th.accent : th.fg, active), new LinearLayout.LayoutParams(0, -2, 1f));
			if (active) {
				TextView tag = tv("Active", 11, th.accent, true);
				tag.setPadding(dp(8), dp(3), dp(8), dp(3));
				tag.setBackground(box(alpha(th.accent, 0x24), 8, 0));
				row.addView(tag);
			} else {
				row.addView(chip("Switch", false, v -> {
					Runnable doSwitch = () -> io.execute(() -> {
						try {
							LocalGit.switchBranch(project, b);
							ConsoleLog.info("VCS", "Switched branch to " + b);
							main.post(() -> {
								host.reloadProjectFiles();
								toast("On branch " + b);
								refresh();
							});
						} catch (Exception e) {
							main.post(() -> toast(e.getMessage()));
						}
					});
					if (dirty) {
						confirmSheet("Uncommitted changes", "Switching to '" + b + "' will overwrite uncommitted changes in your working tree. Continue?", "Switch", true, doSwitch);
					} else {
						doSwitch.run();
					}
				}));
				TextView del = chip("Del", false, v -> confirmSheet(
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
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
			lp.topMargin = dp(8);
			content.addView(row, lp);
		}
	}

	// ------------------------------------------------------------------ Remote GitHub Sync + Interactive Review

	private void renderRemote(String localBranch, GitHubSync.RemoteInfo remote) {
		content.removeAllViews();
		String sub = remote.repo.length() > 0
				? remote.repo + " · " + remote.branch + (remote.commitSha.length() > 7 ? " (" + remote.commitSha.substring(0, 7) + ")" : "")
				: "Link a GitHub repository to pull & push commits directly";
		content.addView(branchBanner(localBranch, sub));

		LinearLayout card = new LinearLayout(act);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setPadding(dp(14), dp(12), dp(14), dp(14));
		card.setBackground(box(th.surface, 14, th.border));
		card.addView(tv("GitHub Repository Sync", 14, th.fg, true));
		TextView note = tv("Pull updates and push commits directly to a branch without creating or triggering GitHub Actions workflows.", 12, th.muted, false);
		note.setPadding(0, dp(3), 0, dp(10));
		card.addView(note);

		final EditText repoIn = field("owner/repo or https://github.com/owner/repo", remote.repo, false);
		card.addView(repoIn, new LinearLayout.LayoutParams(-1, -2));

		LinearLayout brTok = new LinearLayout(act);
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

		TextView inspectBtn = chip(syncBusy ? "Inspecting…" : "Review Diffs & Sync", true, v -> {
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
		inspectBtn.setGravity(Gravity.CENTER);
		LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
		ilp.topMargin = dp(10);
		card.addView(inspectBtn, ilp);

		LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
		clp.topMargin = dp(10);
		content.addView(card, clp);

		if (lastPlan != null && remote.repo.equals(lastPlan.repo)) {
			TextView prevBtn = chip("Re-open Last Review (" + lastPlan.items.size() + " changes)", false,
					v -> showSyncReviewSheet(lastPlan, tokenIn.getText().toString().trim()));
			prevBtn.setGravity(Gravity.CENTER);
			LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
			plp.topMargin = dp(10);
			content.addView(prevBtn, plp);
		}
	}

	private void showSyncReviewSheet(final GitHubSync.SyncPlan plan, final String token) {
		final Sheet rs = new Sheet(act, th).title("Review Sync Changes", plan.repo + " · " + plan.branch);
		final LinearLayout body = new LinearLayout(act);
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
			body.addView(branchBanner(plan.branch, summary));

			if (plan.items.isEmpty()) {
				TextView clean = tv("No differences found between your workspace and " + plan.repo + "@" + plan.branch + ".", 13, th.muted, false);
				clean.setPadding(dp(4), dp(14), dp(4), dp(6));
				body.addView(clean);
				return;
			}

			// Sort: conflicts first, then incoming, then outgoing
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
				LinearLayout row = new LinearLayout(act);
				row.setOrientation(LinearLayout.VERTICAL);
				row.setPadding(dp(12), dp(10), dp(12), dp(10));
				int stroke = it.isConflict() ? th.warn : th.border;
				row.setBackground(box(th.surface, 14, stroke));

				LinearLayout top = new LinearLayout(act);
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

				top.addView(chip("Diff", false, v -> showSyncItemDiff(it)));
				row.addView(top);

				// Resolution selector row
				LinearLayout resRow = new LinearLayout(act);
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

				LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
				rlp.topMargin = dp(8);
				body.addView(row, rlp);
			}

			if (unresolved > 0) {
				TextView warn = tv("Choose Keep Local, Take Remote, or Skip for all " + unresolved + " conflict(s) before pushing.", 12, th.warn, true);
				warn.setPadding(dp(4), dp(10), dp(4), 0);
				body.addView(warn);
			}

			// Action bar: Pull & Push
			if (incoming > 0 || hasTakeRemote(plan)) {
				TextView pullBtn = chip("Pull Remote Changes", true, v -> {
					io.execute(() -> {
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
					});
				});
				pullBtn.setGravity(Gravity.CENTER);
				LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
				plp.topMargin = dp(12);
				body.addView(pullBtn, plp);
			}

			if (outgoing > 0) {
				LinearLayout pushCard = new LinearLayout(act);
				pushCard.setOrientation(LinearLayout.VERTICAL);
				pushCard.setPadding(dp(12), dp(12), dp(12), dp(12));
				pushCard.setBackground(box(th.surface, 14, th.border));
				pushCard.addView(tv("Push " + outgoing + " change(s) to " + plan.branch, 13, th.fg, true));
				TextView pNote = tv("Creates a direct commit via GitHub Git Data API — does not trigger Actions builds.", 11, th.muted, false);
				pNote.setPadding(0, dp(2), 0, dp(8));
				pushCard.addView(pNote);
				final EditText msgIn = field("Commit message", "Update from PocketSyntax", false);
				pushCard.addView(msgIn, new LinearLayout.LayoutParams(-1, -2));

				TextView pushBtn = chip("Push Commit Now", unresolved == 0, v -> {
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
				pushBtn.setGravity(Gravity.CENTER);
				LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(-1, -2);
				pblp.topMargin = dp(8);
				pushCard.addView(pushBtn, pblp);

				LinearLayout.LayoutParams pclp = new LinearLayout.LayoutParams(-1, -2);
				pclp.topMargin = dp(10);
				body.addView(pushCard, pclp);
			}
		};

		rebuild[0].run();
		rs.add(body, 4).done("Close").show();
	}

	private View choiceChip(String label, boolean on, View.OnClickListener l) {
		TextView c = chip(label, on, l);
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

	private View branchBanner(String branch, String sub) {
		LinearLayout b = new LinearLayout(act);
		b.setGravity(Gravity.CENTER_VERTICAL);
		b.setPadding(dp(14), dp(10), dp(14), dp(10));
		b.setBackground(box(alpha(th.accent, 0x16), 14, alpha(th.accent, 0x44)));
		b.addView(tv("⎇  " + branch, 14, th.accent, true));
		TextView s = tv("  ·  " + sub, 12, th.muted, false);
		s.setSingleLine(true);
		s.setEllipsize(TextUtils.TruncateAt.END);
		b.addView(s, new LinearLayout.LayoutParams(0, -2, 1f));
		return b;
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
		HorizontalScrollView hsv = new HorizontalScrollView(act);
		LinearLayout col = new LinearLayout(act);
		col.setOrientation(LinearLayout.VERTICAL);
		col.setPadding(dp(10), dp(10), dp(10), dp(10));
		col.setBackground(box(th.bg, 14, th.border));

		for (LocalGit.DiffLine dl : lines) {
			TextView line = new TextView(act);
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
		ds.add(hsv, 4);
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
