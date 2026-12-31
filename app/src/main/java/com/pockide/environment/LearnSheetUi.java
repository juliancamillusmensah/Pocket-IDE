package com.pockide.environment;

import android.animation.ObjectAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Interactive Pocket IDE Learn Hub studio:
 * - Animated XP, Level, Streak & tappable Achievement Badges header
 * - Per-track progress bars & visual Quiz / Challenge completion chips
 * - 4-tab interactive Lesson Studio:
 *   1. Learn: step-by-step concept walkthrough cards + syntax-highlighted code
 *   2. Play: editable live playground (WebView + console capture for HTML/CSS/JS,
 *      native Compose AST preview, Android XML preview, stdout preview for Kotlin/Java/Python)
 *   3. Quiz: color-coded A/B/C/D cards with green/red animations, explanation & retry
 *   4. Build: coding challenge with live token checklist chips, hint toggle & +40 XP banner
 * - Persisted interactive Guided Walkthrough step checklists
 */
final class LearnSheetUi {
	interface Host {
		void openLessonInEditor(LearnCatalog.Track track, LearnCatalog.Lesson lesson);

		void openTemplate(int templateIndex);
	}

	private static final int GREEN = 0xFF2EBD59;
	private static final Pattern PRINT_CALL = Pattern.compile(
			"(?:println|print|System\\.out\\.println|System\\.out\\.print|console\\.log)\\s*\\(([^\\n)]*)\\)");
	private static final Pattern VAR_DECL = Pattern.compile(
			"(?:val|var|let|const|String|int|double|boolean)\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*(?::\\s*[A-Za-z0-9_<>?]+)?\\s*=\\s*([^;\\n]+)");

	private final Activity act;
	private final VTheme th;
	private final Host host;
	private String activeTrackId = LearnCatalog.TRACKS[0].id;
	private LinearLayout contentBox;
	private LinearLayout badgeRow;
	private LinearLayout walkthroughBox;
	private TextView progressSummary;
	private TextView levelBadge;
	private TextView statsLine;
	private ProgressBar overallBar;

	LearnSheetUi(Activity act, VTheme th, Host host) {
		this.act = act;
		this.th = th;
		this.host = host;
	}

	private int dp(int v) {
		return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f);
	}

	private float rad(int dp) {
		return dp(th.r(dp));
	}

	private static int alpha(int color, int a) {
		return (a << 24) | (color & 0x00FFFFFF);
	}

	private GradientDrawable shape(int fill, float radiusPx, int stroke) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(radiusPx);
		if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
		return g;
	}

	private RippleDrawable ripple(int fill, float radiusPx, int stroke) {
		GradientDrawable mask = new GradientDrawable();
		mask.setColor(0xFFFFFFFF);
		mask.setCornerRadius(radiusPx);
		return new RippleDrawable(ColorStateList.valueOf(th.ripple), shape(fill, radiusPx, stroke), mask);
	}

	private GradientDrawable accentGrad(float radiusPx) {
		GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
				new int[]{th.accent, th.accent2 != 0 ? th.accent2 : th.accent});
		g.setCornerRadius(radiusPx);
		return g;
	}

	private TextView text(String t, int sp, int color, boolean bold) {
		TextView v = new TextView(act);
		v.setText(t);
		v.setTextSize(sp);
		v.setTextColor(color);
		if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
		return v;
	}

	private LinearLayout col() {
		LinearLayout l = new LinearLayout(act);
		l.setOrientation(LinearLayout.VERTICAL);
		return l;
	}

	private LinearLayout row() {
		LinearLayout l = new LinearLayout(act);
		l.setGravity(Gravity.CENTER_VERTICAL);
		return l;
	}

	private LinearLayout.LayoutParams lp(int w, int h, int top) {
		LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
		p.topMargin = top;
		return p;
	}

	private void animateIn(View v) {
		v.setAlpha(0f);
		v.setTranslationY(dp(8));
		v.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(new DecelerateInterpolator()).start();
	}

	View build(View topRowView) {
		LinearLayout page = col();
		page.setPadding(dp(16), dp(10), dp(16), dp(36));
		if (topRowView != null) page.addView(topRowView);

		LinearLayout titleRow = row();
		LinearLayout titleCol = col();
		titleCol.addView(text("Learn Studio", 26, th.fg, true));
		titleCol.addView(text("Interactive lessons, live playground, quizzes & challenges.", 13, th.muted, false), lp(-2, -2, dp(2)));
		titleRow.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));

		levelBadge = text("Lv 1", 12, th.onAccent, true);
		levelBadge.setPadding(dp(12), dp(6), dp(12), dp(6));
		levelBadge.setBackground(accentGrad(rad(14)));
		titleRow.addView(levelBadge);
		page.addView(titleRow, lp(-1, -2, dp(14)));

		// Hero progress + Streak + XP + Badges card
		LinearLayout hero = col();
		hero.setPadding(dp(16), dp(14), dp(16), dp(14));
		GradientDrawable hBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
				new int[]{VTheme.blend(th.surface, th.accent, 0.20f), VTheme.blend(th.surface, th.accent2 != 0 ? th.accent2 : th.accent, 0.12f), th.surface});
		hBg.setCornerRadius(rad(22));
		hBg.setStroke(Math.max(1, dp(1)), alpha(th.accent, 0x55));
		hero.setBackground(hBg);

		LinearLayout hTop = row();
		hTop.addView(text("YOUR JOURNEY", 11, th.accent, true), new LinearLayout.LayoutParams(0, -2, 1f));
		progressSummary = text("", 12, th.fg, true);
		hTop.addView(progressSummary);
		hero.addView(hTop);

		overallBar = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
		overallBar.setMax(Math.max(1, LearnCatalog.totalLessons()));
		overallBar.setProgressTintList(ColorStateList.valueOf(th.accent));
		overallBar.setProgressBackgroundTintList(ColorStateList.valueOf(alpha(th.fg, 0x1E)));
		hero.addView(overallBar, lp(-1, dp(8), dp(10)));

		statsLine = text("", 12, th.muted, false);
		hero.addView(statsLine, lp(-1, -2, dp(8)));

		HorizontalScrollView bhsv = new HorizontalScrollView(act);
		bhsv.setHorizontalScrollBarEnabled(false);
		badgeRow = row();
		bhsv.addView(badgeRow);
		hero.addView(bhsv, lp(-1, -2, dp(10)));
		page.addView(hero, lp(-1, -2, dp(14)));

		// Horizontal language selector chips
		HorizontalScrollView hsv = new HorizontalScrollView(act);
		hsv.setHorizontalScrollBarEnabled(false);
		final LinearLayout chipRow = row();
		final TextView[] chips = new TextView[LearnCatalog.TRACKS.length];
		for (int i = 0; i < LearnCatalog.TRACKS.length; i++) {
			final LearnCatalog.Track tr = LearnCatalog.TRACKS[i];
			final int idx = i;
			boolean on = tr.id.equals(activeTrackId);
			int tDone = LearnCatalog.completedCount(act, tr);
			TextView chip = text(tr.name + " · " + tDone + "/" + tr.lessons.length, 12, on ? tr.accentColor : th.muted, on);
			chip.setMinHeight(dp(48));
			chip.setGravity(Gravity.CENTER);
			chip.setPadding(dp(15), dp(8), dp(15), dp(8));
			chip.setBackground(ripple(on ? alpha(tr.accentColor, 0x26) : th.surface, rad(18),
					on ? tr.accentColor : th.border));
			chip.setOnClickListener(v -> {
				activeTrackId = tr.id;
				for (int k = 0; k < chips.length; k++) {
					LearnCatalog.Track tk = LearnCatalog.TRACKS[k];
					boolean sel = tk.id.equals(activeTrackId);
					chips[k].setText(tk.name + " · " + LearnCatalog.completedCount(act, tk) + "/" + tk.lessons.length);
					chips[k].setTextColor(sel ? tk.accentColor : th.muted);
					chips[k].setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
					chips[k].setBackground(ripple(sel ? alpha(tk.accentColor, 0x26) : th.surface, rad(18),
							sel ? tk.accentColor : th.border));
				}
				renderTrack();
			});
			LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, dp(48));
			clp.rightMargin = dp(8);
			chips[idx] = chip;
			chipRow.addView(chip, clp);
		}
		hsv.addView(chipRow);
		page.addView(hsv, lp(-1, -2, dp(14)));

		contentBox = col();
		page.addView(contentBox, lp(-1, -2, dp(6)));

		// Guided Mini-App Walkthroughs
		page.addView(text("Guided Walkthroughs", 19, th.fg, true), lp(-2, -2, dp(22)));
		page.addView(text("Check off each step as you build real Pocket IDE templates.", 12, th.muted, false), lp(-2, -2, dp(2)));
		walkthroughBox = col();
		page.addView(walkthroughBox, lp(-1, -2, dp(6)));

		refreshProgress();
		renderTrack();
		renderWalkthroughs();

		android.widget.ScrollView sv = new android.widget.ScrollView(act);
		sv.setVerticalScrollBarEnabled(false);
		sv.addView(page);
		return sv;
	}

	private void refreshProgress() {
		if (progressSummary == null || overallBar == null) return;
		int done = LearnCatalog.totalCompleted(act);
		int total = LearnCatalog.totalLessons();
		int xp = LearnProgress.xp(act);
		int lvl = LearnProgress.level(act);
		progressSummary.setText(done + " / " + total + " completed");
		if (levelBadge != null) levelBadge.setText("Lv " + lvl + " · " + xp + " XP");
		if (Build.VERSION.SDK_INT >= 11) {
			ObjectAnimator anim = ObjectAnimator.ofInt(overallBar, "progress", overallBar.getProgress(), done);
			anim.setDuration(420);
			anim.setInterpolator(new DecelerateInterpolator());
			anim.start();
		} else {
			overallBar.setProgress(done);
		}
		if (statsLine != null) {
			int st = LearnProgress.streak(act);
			int q = LearnProgress.quizPassedCount(act);
			int c = LearnProgress.challengePassedCount(act);
			statsLine.setText("🔥 " + st + "-day streak   ·   ✓ " + q + " quizzes   ·   ⌘ " + c + " challenges");
		}
		if (badgeRow != null) {
			badgeRow.removeAllViews();
			for (final LearnProgress.Badge b : LearnProgress.badges(act)) {
				TextView pill = text(b.icon + " " + b.title, 11, b.unlocked ? th.accent : th.muted, b.unlocked);
				pill.setMinHeight(dp(36));
				pill.setGravity(Gravity.CENTER);
				pill.setPadding(dp(10), dp(5), dp(10), dp(5));
				pill.setBackground(ripple(b.unlocked ? alpha(th.accent, 0x24) : alpha(th.fg, 0x0C), rad(12),
						b.unlocked ? alpha(th.accent, 0x88) : th.border));
				pill.setOnClickListener(v -> Toast.makeText(act,
						(b.unlocked ? "Unlocked! " : "Locked: ") + b.title + " — " + b.desc, Toast.LENGTH_SHORT).show());
				LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
				p.rightMargin = dp(6);
				badgeRow.addView(pill, p);
			}
		}
	}

	private void renderWalkthroughs() {
		if (walkthroughBox == null) return;
		walkthroughBox.removeAllViews();
		for (final LearnExtras.Walkthrough wt : LearnExtras.WALKTHROUGHS) {
			int wtDone = LearnProgress.walkthroughDoneCount(act, wt);
			boolean complete = wtDone >= wt.steps.length;
			LinearLayout wc = col();
			wc.setPadding(dp(14), dp(12), dp(14), dp(12));
			wc.setBackground(ripple(th.surface, rad(16), complete ? alpha(GREEN, 0x99) : th.border));

			LinearLayout top = row();
			FrameLayout ic = new FrameLayout(act);
			ic.setBackground(shape(complete ? alpha(GREEN, 0x28) : alpha(th.accent, 0x22), rad(12), 0));
			ic.addView(text(complete ? "✓" : "▶", 13, complete ? GREEN : th.accent, true),
					new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
			top.addView(ic, new LinearLayout.LayoutParams(dp(40), dp(40)));
			LinearLayout mid = col();
			mid.setPadding(dp(12), 0, dp(8), 0);
			mid.addView(text(wt.title, 14, th.fg, true));
			mid.addView(text(wt.subtitle, 12, th.muted, false));
			top.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
			top.addView(text(wtDone + "/" + wt.steps.length, 12, complete ? GREEN : th.accent, true));
			wc.addView(top);

			ProgressBar pb = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
			pb.setMax(Math.max(1, wt.steps.length));
			pb.setProgress(wtDone);
			pb.setProgressTintList(ColorStateList.valueOf(complete ? GREEN : th.accent));
			pb.setProgressBackgroundTintList(ColorStateList.valueOf(alpha(th.fg, 0x1A)));
			wc.addView(pb, lp(-1, dp(5), dp(10)));

			wc.setOnClickListener(v -> openWalkthroughSheet(wt));
			walkthroughBox.addView(wc, lp(-1, -2, dp(8)));
		}
	}

	private void renderTrack() {
		if (contentBox == null) return;
		contentBox.removeAllViews();
		final LearnCatalog.Track tr = LearnCatalog.findTrack(activeTrackId);
		int doneCount = LearnCatalog.completedCount(act, tr);

		LinearLayout hdr = col();
		hdr.setPadding(dp(14), dp(12), dp(14), dp(12));
		hdr.setBackground(shape(alpha(tr.accentColor, 0x16), rad(18), alpha(tr.accentColor, 0x55)));
		LinearLayout hTop = row();
		FrameLayout badge = new FrameLayout(act);
		badge.setBackground(shape(alpha(tr.accentColor, 0x33), rad(12), 0));
		badge.addView(text(tr.badge, 14, tr.accentColor, true), new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
		hTop.addView(badge, new LinearLayout.LayoutParams(dp(44), dp(44)));
		LinearLayout mid = col();
		mid.setPadding(dp(12), 0, dp(8), 0);
		mid.addView(text(tr.name + " Track", 16, th.fg, true));
		mid.addView(text(tr.tagline, 12, th.muted, false));
		hTop.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
		hTop.addView(text(doneCount + "/" + tr.lessons.length, 13, tr.accentColor, true));
		hdr.addView(hTop);

		ProgressBar tb = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
		tb.setMax(Math.max(1, tr.lessons.length));
		tb.setProgress(doneCount);
		tb.setProgressTintList(ColorStateList.valueOf(tr.accentColor));
		tb.setProgressBackgroundTintList(ColorStateList.valueOf(alpha(th.fg, 0x1A)));
		hdr.addView(tb, lp(-1, dp(6), dp(10)));
		contentBox.addView(hdr, lp(-1, -2, dp(6)));

		for (int i = 0; i < tr.lessons.length; i++) {
			View card = lessonCard(tr, tr.lessons[i], i + 1);
			contentBox.addView(card, lp(-1, -2, dp(10)));
			animateIn(card);
		}
	}

	private View lessonCard(final LearnCatalog.Track tr, final LearnCatalog.Lesson l, int num) {
		final boolean done = LearnCatalog.isCompleted(act, l.id);
		final boolean qDone = LearnProgress.isQuizPassed(act, l.id);
		final boolean cDone = LearnProgress.isChallengePassed(act, l.id);

		LinearLayout card = col();
		card.setPadding(dp(14), dp(14), dp(14), dp(12));
		card.setBackground(ripple(th.surface, rad(18), done ? alpha(GREEN, 0x99) : th.border));

		LinearLayout main = row();
		FrameLayout circle = new FrameLayout(act);
		circle.setBackground(shape(done ? GREEN : alpha(tr.accentColor, 0x22), dp(19), 0));
		circle.addView(text(done ? "✓" : String.valueOf(num), 14, done ? 0xFF071019 : tr.accentColor, true),
				new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
		main.addView(circle, new LinearLayout.LayoutParams(dp(38), dp(38)));

		LinearLayout mid = col();
		mid.setPadding(dp(12), 0, dp(8), 0);
		LinearLayout titleRow = row();
		TextView title = text(l.title, 15, th.fg, true);
		title.setSingleLine(true);
		title.setEllipsize(TextUtils.TruncateAt.END);
		titleRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
		TextView lvl = text(l.level, 10, tr.accentColor, true);
		lvl.setPadding(dp(8), dp(2), dp(8), dp(2));
		lvl.setBackground(shape(alpha(tr.accentColor, 0x24), rad(8), 0));
		titleRow.addView(lvl);
		mid.addView(titleRow);

		TextView sum = text(l.summary, 12, th.muted, false);
		sum.setPadding(0, dp(3), 0, 0);
		mid.addView(sum);
		main.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
		card.addView(main);

		LinearLayout pills = row();
		pills.setPadding(dp(50), dp(8), 0, 0);
		pills.addView(miniPill("Play Live", tr.accentColor, false));
		pills.addView(miniPill(qDone ? "✓ Quiz" : "○ Quiz", qDone ? GREEN : th.muted, qDone));
		pills.addView(miniPill(cDone ? "✓ Build" : "○ Build", cDone ? GREEN : th.muted, cDone));
		card.addView(pills);

		card.setOnClickListener(v -> openLessonSheet(tr, l));
		return card;
	}

	private TextView miniPill(String label, int color, boolean active) {
		TextView tv = text(label, 10, color, active);
		tv.setPadding(dp(8), dp(3), dp(8), dp(3));
		tv.setBackground(shape(alpha(color, active ? 0x28 : 0x16), rad(8), active ? alpha(color, 0x66) : 0));
		LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
		p.rightMargin = dp(6);
		tv.setLayoutParams(p);
		return tv;
	}

	private void openWalkthroughSheet(final LearnExtras.Walkthrough wt) {
		final Sheet s = new Sheet(act, th).title(wt.title, wt.subtitle);
		final TextView countTv = text("", 12, th.accent, true);
		final ProgressBar bar = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
		bar.setMax(Math.max(1, wt.steps.length));
		bar.setProgressTintList(ColorStateList.valueOf(GREEN));
		bar.setProgressBackgroundTintList(ColorStateList.valueOf(alpha(th.fg, 0x1A)));

		LinearLayout prog = col();
		prog.setPadding(dp(14), dp(12), dp(14), dp(12));
		prog.setBackground(shape(th.surface, rad(14), th.border));
		prog.addView(countTv);
		prog.addView(bar, lp(-1, dp(7), dp(8)));
		s.add(prog, 4);

		final Runnable syncBar = () -> {
			int d = LearnProgress.walkthroughDoneCount(act, wt);
			countTv.setText(d + " / " + wt.steps.length + " steps checked  (+10 XP each)");
			bar.setProgress(d);
			refreshProgress();
			renderWalkthroughs();
		};
		syncBar.run();

		for (int i = 0; i < wt.steps.length; i++) {
			final int idx = i;
			final LinearLayout r = row();
			r.setMinimumHeight(dp(48));
			r.setPadding(dp(12), dp(10), dp(12), dp(10));
			final FrameLayout n = new FrameLayout(act);
			final TextView nt = text("", 12, th.accent, true);
			n.addView(nt, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
			r.addView(n, new LinearLayout.LayoutParams(dp(30), dp(30)));
			final TextView t = text(wt.steps[i], 13, th.fg, false);
			t.setPadding(dp(10), 0, 0, 0);
			r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));

			final Runnable paint = () -> {
				boolean ok = LearnProgress.isWalkthroughStepDone(act, wt.id, idx);
				r.setBackground(ripple(ok ? alpha(GREEN, 0x16) : th.surface, rad(14), ok ? alpha(GREEN, 0x88) : th.border));
				n.setBackground(shape(ok ? GREEN : alpha(th.accent, 0x24), dp(15), 0));
				nt.setText(ok ? "✓" : String.valueOf(idx + 1));
				nt.setTextColor(ok ? 0xFF071019 : th.accent);
				t.setTextColor(ok ? th.muted : th.fg);
				if (ok) t.setPaintFlags(t.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
				else t.setPaintFlags(t.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
			};
			paint.run();
			r.setOnClickListener(v -> {
				boolean next = !LearnProgress.isWalkthroughStepDone(act, wt.id, idx);
				LearnProgress.setWalkthroughStepDone(act, wt.id, idx, next);
				paint.run();
				syncBar.run();
			});
			s.add(r, 6);
		}
		s.action(Ic.PLUS, "Start This Template", "Create project & follow the steps live", false,
				() -> host.openTemplate(wt.templateIndex));
		s.done("Close").show();
	}

	private void openLessonSheet(final LearnCatalog.Track tr, final LearnCatalog.Lesson l) {
		final Sheet s = new Sheet(act, th).title(l.title, tr.name + " · " + l.level + " · Interactive Studio");
		final LearnExtras.Quiz quiz = LearnExtras.quizFor(l);
		final LearnExtras.Challenge ch = LearnExtras.challengeFor(l);

		// Segmented interactive tabs
		final String[] tabLabels = {"Learn", "Play", "Quiz", "Build"};
		final TextView[] tabBtns = new TextView[tabLabels.length];
		final LinearLayout tabBar = row();
		tabBar.setPadding(dp(4), dp(4), dp(4), dp(4));
		tabBar.setBackground(shape(th.bg, rad(16), th.border));

		final FrameLayout stage = new FrameLayout(act);
		final int[] currentTab = {0};

		final Runnable[] renderers = new Runnable[4];
		final int[] activeColor = {tr.accentColor};

		final java.util.function.IntConsumer selectTab = idx -> {
			currentTab[0] = idx;
			for (int k = 0; k < tabBtns.length; k++) {
				boolean sel = k == idx;
				tabBtns[k].setTextColor(sel ? th.onAccent : th.muted);
				tabBtns[k].setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
				tabBtns[k].setBackground(sel ? accentGrad(rad(12)) : null);
			}
			stage.removeAllViews();
			renderers[idx].run();
		};

		for (int i = 0; i < tabLabels.length; i++) {
			final int idx = i;
			TextView tb = text(tabLabels[i], 12, th.muted, false);
			tb.setMinHeight(dp(48));
			tb.setGravity(Gravity.CENTER);
			tb.setOnClickListener(v -> selectTab.accept(idx));
			tabBtns[i] = tb;
			tabBar.addView(tb, new LinearLayout.LayoutParams(0, dp(48), 1f));
		}
		s.add(tabBar, 4);
		s.add(stage, 8);

		// Tab 0: Interactive Learn Walkthrough
		renderers[0] = () -> {
			LinearLayout box = col();
			String[] steps = splitConcepts(l.body);
			final int[] stepIdx = {0};
			LinearLayout stepCard = col();
			stepCard.setPadding(dp(14), dp(14), dp(14), dp(14));
			stepCard.setBackground(shape(th.surface, rad(16), alpha(tr.accentColor, 0x55)));

			LinearLayout stTop = row();
			final TextView stCount = text("STEP 1 / " + steps.length, 10, tr.accentColor, true);
			stTop.addView(stCount, new LinearLayout.LayoutParams(0, -2, 1f));
			final LinearLayout dotsRow = row();
			stTop.addView(dotsRow);
			stepCard.addView(stTop);

			final TextView stBody = text(steps[0], 14, th.fg, false);
			stBody.setLineSpacing(0, 1.3f);
			stepCard.addView(stBody, lp(-1, -2, dp(8)));

			final Runnable syncStep = () -> {
				stCount.setText("STEP " + (stepIdx[0] + 1) + " / " + steps.length);
				stBody.setText(steps[stepIdx[0]]);
				dotsRow.removeAllViews();
				for (int i = 0; i < steps.length; i++) {
					View dot = new View(act);
					dot.setBackground(shape(i == stepIdx[0] ? tr.accentColor : alpha(th.fg, 0x28), dp(4), 0));
					LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(i == stepIdx[0] ? 16 : 6), dp(6));
					dlp.leftMargin = dp(4);
					dotsRow.addView(dot, dlp);
				}
				animateIn(stBody);
			};
			syncStep.run();

			if (steps.length > 1) {
				LinearLayout nav = row();
				TextView prev = text("← Prev", 12, th.fg, true);
				prev.setMinHeight(dp(44));
				prev.setGravity(Gravity.CENTER);
				prev.setBackground(ripple(th.bg, rad(12), th.border));
				prev.setOnClickListener(v -> {
					if (stepIdx[0] > 0) {
						stepIdx[0]--;
						syncStep.run();
					}
				});
				TextView next = text("Next →", 12, th.onAccent, true);
				next.setMinHeight(dp(44));
				next.setGravity(Gravity.CENTER);
				next.setBackground(ripple(tr.accentColor, rad(12), 0));
				next.setOnClickListener(v -> {
					if (stepIdx[0] < steps.length - 1) {
						stepIdx[0]++;
						syncStep.run();
					} else {
						selectTab.accept(1);
					}
				});
				nav.addView(prev, new LinearLayout.LayoutParams(0, dp(44), 1f));
				LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, dp(44), 1f);
				nlp.leftMargin = dp(8);
				nav.addView(next, nlp);
				stepCard.addView(nav, lp(-1, -2, dp(12)));
			}
			box.addView(stepCard);

			// Syntax-highlighted code card
			LinearLayout codeCard = col();
			codeCard.setPadding(dp(14), dp(12), dp(14), dp(12));
			codeCard.setBackground(shape(0xFF0A0F1A, rad(16), alpha(tr.accentColor, 0x55)));
			LinearLayout codeHdr = row();
			codeHdr.addView(text(l.filename, 11, tr.accentColor, true), new LinearLayout.LayoutParams(0, -2, 1f));
			final TextView copyBtn = text("Copy", 11, th.fg, true);
			copyBtn.setMinHeight(dp(36));
			copyBtn.setGravity(Gravity.CENTER);
			copyBtn.setPadding(dp(12), dp(4), dp(12), dp(4));
			copyBtn.setBackground(ripple(alpha(th.fg, 0x1A), rad(8), 0));
			copyBtn.setOnClickListener(v -> {
				ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
				if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(l.title, l.code));
				copyBtn.setText("Copied!");
				copyBtn.postDelayed(() -> copyBtn.setText("Copy"), 1200);
			});
			codeHdr.addView(copyBtn);
			codeCard.addView(codeHdr);

			HorizontalScrollView codeScroll = new HorizontalScrollView(act);
			TextView codeTv = new TextView(act);
			codeTv.setText(highlightCode(l.filename, l.code.trim()));
			codeTv.setTypeface(Typeface.MONOSPACE);
			codeTv.setTextSize(12f);
			codeTv.setLineSpacing(0, 1.3f);
			codeTv.setTextIsSelectable(true);
			codeTv.setPadding(0, dp(8), 0, 0);
			codeScroll.addView(codeTv);
			codeCard.addView(codeScroll);
			box.addView(codeCard, lp(-1, -2, dp(10)));

			LinearLayout cta = row();
			final boolean isDone = LearnCatalog.isCompleted(act, l.id);
			final TextView markBtn = text(isDone ? "✓ Completed" : "Mark Complete", 12, isDone ? GREEN : th.fg, true);
			markBtn.setMinHeight(dp(48));
			markBtn.setGravity(Gravity.CENTER);
			markBtn.setBackground(ripple(isDone ? alpha(GREEN, 0x1E) : th.surface, rad(14), isDone ? GREEN : th.border));
			markBtn.setOnClickListener(v -> {
				boolean nowDone = !LearnCatalog.isCompleted(act, l.id);
				LearnCatalog.setCompleted(act, l.id, nowDone);
				if (nowDone) LearnProgress.addXp(act, 15);
				markBtn.setText(nowDone ? "✓ Completed" : "Mark Complete");
				markBtn.setTextColor(nowDone ? GREEN : th.fg);
				markBtn.setBackground(ripple(nowDone ? alpha(GREEN, 0x1E) : th.surface, rad(14), nowDone ? GREEN : th.border));
				refreshProgress();
				renderTrack();
			});
			TextView playJump = text("Try Live ▶", 13, th.onAccent, true);
			playJump.setMinHeight(dp(48));
			playJump.setGravity(Gravity.CENTER);
			playJump.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), accentGrad(rad(14)), null));
			playJump.setOnClickListener(v -> selectTab.accept(1));
			cta.addView(markBtn, new LinearLayout.LayoutParams(0, dp(48), 1f));
			LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, dp(48), 1f);
			plp.leftMargin = dp(8);
			cta.addView(playJump, plp);
			box.addView(cta, lp(-1, -2, dp(12)));

			stage.addView(box);
			animateIn(box);
		};

		// Tab 1: Interactive Live Playground
		renderers[1] = () -> {
			LinearLayout box = col();
			TextView hint = text("Edit the snippet below and tap Run Live to see instant output.", 12, th.muted, false);
			box.addView(hint);

			final EditText editor = new EditText(act);
			editor.setText(l.code.trim());
			editor.setTypeface(Typeface.MONOSPACE);
			editor.setTextSize(12f);
			editor.setTextColor(0xFFE6EDF3);
			editor.setBackground(shape(0xFF0A0F1A, rad(14), alpha(tr.accentColor, 0x55)));
			editor.setPadding(dp(12), dp(12), dp(12), dp(12));
			editor.setMinLines(6);
			editor.setMaxLines(12);
			editor.setGravity(Gravity.TOP | Gravity.START);
			box.addView(editor, lp(-1, -2, dp(8)));

			LinearLayout controls = row();
			TextView resetBtn = text("Reset", 12, th.fg, true);
			resetBtn.setMinHeight(dp(48));
			resetBtn.setGravity(Gravity.CENTER);
			resetBtn.setPadding(dp(16), 0, dp(16), 0);
			resetBtn.setBackground(ripple(th.surface, rad(14), th.border));
			resetBtn.setOnClickListener(v -> editor.setText(l.code.trim()));
			controls.addView(resetBtn, new LinearLayout.LayoutParams(-2, dp(48)));

			TextView runBtn = text("▶  Run Live", 13, th.onAccent, true);
			runBtn.setMinHeight(dp(48));
			runBtn.setGravity(Gravity.CENTER);
			runBtn.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), accentGrad(rad(14)), null));
			LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, dp(48), 1f);
			rlp.leftMargin = dp(8);
			controls.addView(runBtn, rlp);
			box.addView(controls, lp(-1, -2, dp(10)));

			final LinearLayout outputWrap = col();
			outputWrap.setPadding(dp(12), dp(12), dp(12), dp(12));
			outputWrap.setBackground(shape(th.surface, rad(14), th.border));
			box.addView(outputWrap, lp(-1, -2, dp(10)));

			final Runnable executeLive = () -> {
				String src = editor.getText().toString();
				outputWrap.removeAllViews();
				renderPlaygroundOutput(outputWrap, l.filename, tr.id, src, activeColor[0]);
			};
			runBtn.setOnClickListener(v -> executeLive.run());
			executeLive.run();

			TextView nextQuiz = text("Next: Take Quiz →", 12, th.accent, true);
			nextQuiz.setMinHeight(dp(48));
			nextQuiz.setGravity(Gravity.CENTER);
			nextQuiz.setBackground(ripple(alpha(th.accent, 0x1A), rad(14), alpha(th.accent, 0x55)));
			nextQuiz.setOnClickListener(v -> selectTab.accept(2));
			box.addView(nextQuiz, lp(-1, dp(48), dp(10)));

			stage.addView(box);
			animateIn(box);
		};

		// Tab 2: Interactive Color-Coded Quiz
		renderers[2] = () -> {
			LinearLayout box = col();
			LinearLayout qCard = col();
			qCard.setPadding(dp(14), dp(14), dp(14), dp(14));
			qCard.setBackground(shape(th.surface, rad(16), th.border));

			final boolean alreadyPassed = LearnProgress.isQuizPassed(act, l.id);
			final TextView qHdr = text(alreadyPassed ? "QUICK QUIZ · ✓ MASTERED (+25 XP)" : "QUICK QUIZ (+25 XP)", 10,
					alreadyPassed ? GREEN : th.accent, true);
			qCard.addView(qHdr);
			qCard.addView(text(quiz.question, 15, th.fg, true), lp(-1, -2, dp(6)));

			final TextView qFeedback = text("", 13, th.muted, false);
			qFeedback.setPadding(dp(12), dp(10), dp(12), dp(10));
			qFeedback.setVisibility(View.GONE);

			final TextView[] optViews = new TextView[quiz.options.length];
			final String[] letters = {"A", "B", "C", "D"};
			for (int i = 0; i < quiz.options.length; i++) {
				final int pick = i;
				final String label = (i < letters.length ? letters[i] + ".  " : "") + quiz.options[i];
				TextView opt = text(label, 13, th.fg, false);
				opt.setMinHeight(dp(48));
				opt.setGravity(Gravity.CENTER_VERTICAL);
				opt.setPadding(dp(14), dp(10), dp(14), dp(10));
				opt.setBackground(ripple(th.bg, rad(12), th.border));
				opt.setOnClickListener(v -> {
					qFeedback.setVisibility(View.VISIBLE);
					for (int k = 0; k < optViews.length; k++) {
						if (k == pick) continue;
						optViews[k].setBackground(ripple(th.bg, rad(12), th.border));
						optViews[k].setTextColor(th.fg);
					}
					if (pick == quiz.correctIdx) {
						opt.setBackground(ripple(alpha(GREEN, 0x26), rad(12), GREEN));
						opt.setTextColor(GREEN);
						opt.animate().scaleX(1.02f).scaleY(1.02f).setDuration(110).withEndAction(
								() -> opt.animate().scaleX(1f).scaleY(1f).setDuration(110).start()).start();
						qHdr.setText("QUICK QUIZ · ✓ MASTERED (+25 XP)");
						qHdr.setTextColor(GREEN);
						qFeedback.setText("✓ Spot on! " + quiz.explanation);
						qFeedback.setTextColor(GREEN);
						qFeedback.setBackground(shape(alpha(GREEN, 0x1A), rad(12), alpha(GREEN, 0x66)));
						LearnProgress.markQuizPassed(act, l.id);
						refreshProgress();
						renderTrack();
					} else {
						opt.setBackground(ripple(alpha(th.error, 0x22), rad(12), th.error));
						opt.setTextColor(th.error);
						opt.animate().translationX(dp(6)).setDuration(55).withEndAction(
								() -> opt.animate().translationX(-dp(6)).setDuration(55).withEndAction(
										() -> opt.animate().translationX(0).setDuration(55).start()).start()).start();
						qFeedback.setText("✕ Not quite — try another answer!");
						qFeedback.setTextColor(th.error);
						qFeedback.setBackground(shape(alpha(th.error, 0x18), rad(12), alpha(th.error, 0x66)));
					}
				});
				optViews[i] = opt;
				qCard.addView(opt, lp(-1, -2, dp(8)));
			}
			qCard.addView(qFeedback, lp(-1, -2, dp(10)));
			box.addView(qCard);

			TextView nextBuild = text("Next: Coding Challenge →", 13, th.onAccent, true);
			nextBuild.setMinHeight(dp(48));
			nextBuild.setGravity(Gravity.CENTER);
			nextBuild.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), accentGrad(rad(14)), null));
			nextBuild.setOnClickListener(v -> selectTab.accept(3));
			box.addView(nextBuild, lp(-1, dp(48), dp(12)));

			stage.addView(box);
			animateIn(box);
		};

		// Tab 3: Interactive Challenge with Live Token Checklist
		renderers[3] = () -> {
			LinearLayout box = col();
			LinearLayout chCard = col();
			chCard.setPadding(dp(14), dp(14), dp(14), dp(14));
			chCard.setBackground(shape(th.surface, rad(16), th.border));
			boolean solved = LearnProgress.isChallengePassed(act, l.id);
			final TextView chHdr = text(solved ? "CODING CHALLENGE · ✓ SOLVED (+40 XP)" : "CODING CHALLENGE (+40 XP)",
					10, solved ? GREEN : th.accent, true);
			chCard.addView(chHdr);
			chCard.addView(text(ch.prompt, 14, th.fg, true), lp(-1, -2, dp(6)));

			// Live token checklist pills
			HorizontalScrollView chkScroll = new HorizontalScrollView(act);
			chkScroll.setHorizontalScrollBarEnabled(false);
			LinearLayout chkRow = row();
			final TextView[] tokPills = new TextView[ch.requiredTokens.length];
			for (int i = 0; i < ch.requiredTokens.length; i++) {
				TextView p = text("○ " + ch.requiredTokens[i], 11, th.muted, false);
				p.setPadding(dp(10), dp(5), dp(10), dp(5));
				p.setBackground(shape(th.bg, rad(10), th.border));
				LinearLayout.LayoutParams lp0 = new LinearLayout.LayoutParams(-2, -2);
				lp0.rightMargin = dp(6);
				tokPills[i] = p;
				chkRow.addView(p, lp0);
			}
			chkScroll.addView(chkRow);
			chCard.addView(chkScroll, lp(-1, -2, dp(8)));

			final EditText chInput = new EditText(act);
			chInput.setHint(ch.starterHint);
			chInput.setHintTextColor(alpha(th.muted, 0xAA));
			chInput.setTextColor(0xFFE6EDF3);
			chInput.setTypeface(Typeface.MONOSPACE);
			chInput.setTextSize(12f);
			chInput.setMinLines(4);
			chInput.setGravity(Gravity.TOP | Gravity.START);
			chInput.setPadding(dp(12), dp(12), dp(12), dp(12));
			chInput.setBackground(shape(0xFF0A0F1A, rad(12), alpha(tr.accentColor, 0x55)));
			chCard.addView(chInput, lp(-1, -2, dp(10)));

			final Runnable updateChecklist = () -> {
				String low = chInput.getText().toString().toLowerCase(Locale.ROOT);
				for (int i = 0; i < ch.requiredTokens.length; i++) {
					boolean ok = low.contains(ch.requiredTokens[i].toLowerCase(Locale.ROOT));
					tokPills[i].setText((ok ? "✓ " : "○ ") + ch.requiredTokens[i]);
					tokPills[i].setTextColor(ok ? GREEN : th.muted);
					tokPills[i].setTypeface(ok ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
					tokPills[i].setBackground(shape(ok ? alpha(GREEN, 0x22) : th.bg, rad(10), ok ? GREEN : th.border));
				}
			};
			chInput.addTextChangedListener(new TextWatcher() {
				@Override
				public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

				@Override
				public void onTextChanged(CharSequence s, int start, int before, int count) {}

				@Override
				public void afterTextChanged(Editable s) {
					updateChecklist.run();
				}
			});

			final TextView hintBox = text("Hint: " + ch.starterHint, 12, th.accent, false);
			hintBox.setPadding(dp(12), dp(8), dp(12), dp(8));
			hintBox.setBackground(shape(alpha(th.accent, 0x16), rad(10), alpha(th.accent, 0x55)));
			hintBox.setVisibility(View.GONE);

			LinearLayout helpers = row();
			TextView hintBtn = text("Show Hint", 12, th.fg, true);
			hintBtn.setMinHeight(dp(44));
			hintBtn.setGravity(Gravity.CENTER);
			hintBtn.setBackground(ripple(th.bg, rad(12), th.border));
			hintBtn.setOnClickListener(v -> hintBox.setVisibility(hintBox.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
			TextView insertBtn = text("Insert Example", 12, th.accent, true);
			insertBtn.setMinHeight(dp(44));
			insertBtn.setGravity(Gravity.CENTER);
			insertBtn.setBackground(ripple(alpha(th.accent, 0x16), rad(12), alpha(th.accent, 0x55)));
			insertBtn.setOnClickListener(v -> {
				String clean = ch.starterHint.replaceFirst("(?i)^Example:\\s*", "");
				chInput.setText(clean);
				chInput.setSelection(chInput.getText().length());
			});
			helpers.addView(hintBtn, new LinearLayout.LayoutParams(0, dp(44), 1f));
			LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, dp(44), 1f);
			ilp.leftMargin = dp(8);
			helpers.addView(insertBtn, ilp);
			chCard.addView(helpers, lp(-1, -2, dp(8)));
			chCard.addView(hintBox, lp(-1, -2, dp(6)));

			final TextView chFeedback = text("", 13, th.muted, false);
			chFeedback.setPadding(dp(12), dp(10), dp(12), dp(10));
			chFeedback.setVisibility(View.GONE);

			TextView checkBtn = text("Check Solution", 13, th.onAccent, true);
			checkBtn.setGravity(Gravity.CENTER);
			checkBtn.setMinHeight(dp(48));
			checkBtn.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), accentGrad(rad(14)), null));
			checkBtn.setOnClickListener(v -> {
				chFeedback.setVisibility(View.VISIBLE);
				String val = chInput.getText().toString();
				if (ch.validate(val)) {
					chHdr.setText("CODING CHALLENGE · ✓ SOLVED (+40 XP)");
					chHdr.setTextColor(GREEN);
					chFeedback.setText("🎉 Awesome work! Challenge passed (+40 XP) & lesson marked done.");
					chFeedback.setTextColor(GREEN);
					chFeedback.setBackground(shape(alpha(GREEN, 0x1E), rad(12), GREEN));
					LearnProgress.markChallengePassed(act, l.id);
					LearnCatalog.setCompleted(act, l.id, true);
					refreshProgress();
					renderTrack();
				} else {
					chFeedback.setText("✕ Almost there! Turn all requirement chips green above.");
					chFeedback.setTextColor(th.error);
					chFeedback.setBackground(shape(alpha(th.error, 0x18), rad(12), alpha(th.error, 0x66)));
				}
			});
			chCard.addView(checkBtn, lp(-1, dp(48), dp(10)));
			chCard.addView(chFeedback, lp(-1, -2, dp(8)));
			box.addView(chCard);

			stage.addView(box);
			animateIn(box);
		};

		selectTab.accept(0);

		s.action(Ic.CODE, "Open in Editor", "Launch full sandbox project with compiler & build", false, () -> {
			LearnCatalog.setCompleted(act, l.id, true);
			refreshProgress();
			renderTrack();
			host.openLessonInEditor(tr, l);
		});
		s.done("Close").show();
	}

	@SuppressLint("SetJavaScriptEnabled")
	private void renderPlaygroundOutput(LinearLayout wrap, String filename, String trackId, String src, int accent) {
		String lowFile = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
		boolean isHtml = lowFile.endsWith(".html") || "html".equals(trackId);
		boolean isCss = lowFile.endsWith(".css") || "css".equals(trackId);
		boolean isJs = lowFile.endsWith(".js") || "js".equals(trackId);

		if (isHtml || isCss || isJs) {
			wrap.addView(text("LIVE WEB OUTPUT", 10, th.accent2 != 0 ? th.accent2 : th.accent, true));
			final TextView consoleTv = text("Console ready.", 11, th.muted, false);
			consoleTv.setTypeface(Typeface.MONOSPACE);
			consoleTv.setPadding(dp(10), dp(8), dp(10), dp(8));
			consoleTv.setBackground(shape(0xFF0A0F1A, rad(10), th.border));

			WebView wv = new WebView(act);
			WebSettings ws = wv.getSettings();
			ws.setJavaScriptEnabled(true);
			ws.setDomStorageEnabled(false);
			final StringBuilder logs = new StringBuilder();
			wv.setWebChromeClient(new WebChromeClient() {
				@Override
				public boolean onConsoleMessage(ConsoleMessage cm) {
					if (logs.length() > 0) logs.append('\n');
					logs.append("> ").append(cm.message());
					consoleTv.setText(logs.toString());
					consoleTv.setTextColor(cm.messageLevel() == ConsoleMessage.MessageLevel.ERROR ? th.error : GREEN);
					return true;
				}
			});
			String htmlDoc = wrapWebSnippet(src, isCss, isJs);
			wv.loadDataWithBaseURL("about:blank", htmlDoc, "text/html", "utf-8", null);
			wrap.addView(wv, lp(-1, dp(190), dp(8)));
			wrap.addView(consoleTv, lp(-1, -2, dp(8)));
			return;
		}

		if (ComposePreviewUi.hasComposable(src)) {
			wrap.addView(text("LIVE COMPOSE PREVIEW (tap widgets)", 10, accent, true));
			ArrayList<ComposePreviewUi.CompFunc> fns = ComposePreviewUi.parseFunctions(src);
			if (!fns.isEmpty() && fns.get(0).root != null) {
				final TextView inspectTv = text("Rendered @" + fns.get(0).name + "() — tap any element to inspect.", 11, th.muted, false);
				FrameLayout canvas = new FrameLayout(act);
				canvas.setPadding(dp(12), dp(12), dp(12), dp(12));
				canvas.setBackground(shape(0xFF0E1424, rad(12), alpha(accent, 0x55)));
				View rendered = ComposePreviewUi.renderNode(act, fns.get(0).root,
						act.getResources().getDisplayMetrics().density,
						th.fg, th.surface, accent, th.accent2 != 0 ? th.accent2 : accent,
						null, node -> inspectTv.setText("Selected: " + node.kind + " (line " + node.line1 + ")"
								+ (node.text != null && !node.text.isEmpty() ? "  ·  \"" + node.text + "\"" : "")));
				canvas.addView(rendered, new FrameLayout.LayoutParams(-1, -2));
				wrap.addView(canvas, lp(-1, -2, dp(8)));
				wrap.addView(inspectTv, lp(-1, -2, dp(6)));
				return;
			}
		}

		if (lowFile.endsWith(".xml") || src.trim().startsWith("<LinearLayout") || src.trim().startsWith("<FrameLayout")
				|| src.trim().startsWith("<RelativeLayout") || src.trim().startsWith("<ConstraintLayout")) {
			wrap.addView(text("LIVE XML PREVIEW", 10, accent, true));
			try {
				View v = XmlPreview.render(act, src, null);
				FrameLayout canvas = new FrameLayout(act);
				canvas.setPadding(dp(10), dp(10), dp(10), dp(10));
				canvas.setBackground(shape(th.bg, rad(12), th.border));
				canvas.addView(v, new FrameLayout.LayoutParams(-1, dp(180)));
				wrap.addView(canvas, lp(-1, -2, dp(8)));
				return;
			} catch (Exception e) {
				wrap.addView(text("XML error: " + e.getMessage(), 12, th.error, false), lp(-1, -2, dp(6)));
				return;
			}
		}

		// Kotlin / Java / Python instant stdout preview
		wrap.addView(text("QUICK OUTPUT PREVIEW", 10, GREEN, true));
		String out = simulateConsoleOutput(src);
		TextView term = text(out, 12, 0xFFD2F7E5, false);
		term.setTypeface(Typeface.MONOSPACE);
		term.setLineSpacing(0, 1.3f);
		term.setPadding(dp(12), dp(10), dp(12), dp(10));
		term.setBackground(shape(0xFF0A0F1A, rad(10), alpha(GREEN, 0x44)));
		wrap.addView(term, lp(-1, -2, dp(8)));
		wrap.addView(text("Tip: Tap \"Open in Editor\" below to run the real on-device compiler.", 11, th.muted, false), lp(-1, -2, dp(6)));
	}

	static String wrapWebSnippet(String src, boolean isCss, boolean isJs) {
		if (isCss && !src.contains("<style")) {
			return "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>"
					+ "<style>body{margin:0;padding:16px;background:#0d1428;color:#f1f5ff;font-family:sans-serif;}"
					+ src + "</style></head><body><div class='card box container'>"
					+ "<h3>CSS Preview</h3><p>Edit styles above and tap Run Live.</p>"
					+ "<button>Action</button></div></body></html>";
		}
		if (isJs && !src.contains("<script")) {
			return "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>"
					+ "<style>body{margin:0;padding:14px;background:#0d1428;color:#34d399;font-family:monospace;font-size:13px;}</style></head>"
					+ "<body><div id='out'>Running JS…</div><script>"
					+ "const _log=console.log;console.log=function(...a){_log(...a);document.getElementById('out').innerHTML+='<br>'+a.join(' ');};"
					+ "try{" + src + "}catch(e){console.log('Error: '+e.message);}"
					+ "</script></body></html>";
		}
		return src;
	}

	static String[] splitConcepts(String body) {
		if (body == null || body.trim().isEmpty()) return new String[]{"Tap Play Live to experiment with this lesson!"};
		String[] paras = body.trim().split("\\n\\s*\\n");
		ArrayList<String> out = new ArrayList<String>();
		for (String p : paras) {
			String t = p.trim();
			if (!t.isEmpty()) out.add(t);
		}
		if (out.size() == 1 && out.get(0).length() > 140) {
			String[] sents = out.get(0).split("(?<=[.!?])\\s+");
			if (sents.length >= 2) {
				out.clear();
				StringBuilder cur = new StringBuilder();
				for (String s : sents) {
					if (cur.length() + s.length() > 160 && cur.length() > 0) {
						out.add(cur.toString().trim());
						cur.setLength(0);
					}
					if (cur.length() > 0) cur.append(' ');
					cur.append(s);
				}
				if (cur.length() > 0) out.add(cur.toString().trim());
			}
		}
		return out.toArray(new String[0]);
	}

	static String simulateConsoleOutput(String src) {
		if (src == null || src.trim().isEmpty()) return "(no output)";
		Map<String, String> vars = new HashMap<String, String>();
		Matcher vm = VAR_DECL.matcher(src);
		while (vm.find()) {
			String k = vm.group(1);
			String v = vm.group(2).trim();
			if ((v.startsWith("\"") && v.endsWith("\"")) || (v.startsWith("'") && v.endsWith("'"))) {
				v = v.substring(1, v.length() - 1);
			}
			vars.put(k, v);
		}
		StringBuilder out = new StringBuilder();
		Matcher m = PRINT_CALL.matcher(src);
		while (m.find()) {
			String arg = m.group(1).trim();
			if (arg.startsWith("\"") && arg.endsWith("\"") && arg.length() >= 2) {
				arg = arg.substring(1, arg.length() - 1);
				for (Map.Entry<String, String> e : vars.entrySet()) {
					arg = arg.replace("${" + e.getKey() + "}", e.getValue());
					arg = arg.replace("$" + e.getKey(), e.getValue());
				}
			} else if (arg.startsWith("'") && arg.endsWith("'") && arg.length() >= 2) {
				arg = arg.substring(1, arg.length() - 1);
			} else if (vars.containsKey(arg)) {
				arg = vars.get(arg);
			}
			if (out.length() > 0) out.append('\n');
			out.append("> ").append(arg);
		}
		return out.length() > 0 ? out.toString() : "> Code parsed cleanly (" + src.split("\n").length + " lines)";
	}

	private CharSequence highlightCode(String filename, String code) {
		SpannableStringBuilder sb = new SpannableStringBuilder(code);
		try {
			Lang lang = Lang.forFile(filename == null ? "code.kt" : filename);
			sb.setSpan(new ForegroundColorSpan(0xFFE6EDF3), 0, code.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
			if (lang != null) {
				Highlighter h = new Highlighter(lang);
				h.highlight(code, 0, code.length(), (start, end, type) -> {
					if (start < 0 || end > code.length() || end <= start) return;
					if (type >= 0 && type < th.syn.length) {
						sb.setSpan(new ForegroundColorSpan(th.syn[type]), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
					}
				});
			}
		} catch (Exception ignored) {
			// Fallback plain light monospace text
		}
		return sb;
	}
}
