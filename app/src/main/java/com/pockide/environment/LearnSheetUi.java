package com.pockide.environment;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Liquid Glass Learn Hub with:
 * - 8 language/framework tracks (Kotlin, Java, HTML, CSS, JS, Python, Compose, Android UI)
 * - Daily coding streak, XP counter & unlockable achievement badges
 * - End-of-lesson multiple-choice quizzes & auto-checked coding challenges
 * - Step-by-step guided mini-app walkthroughs linked directly to Pocket IDE templates
 */
final class LearnSheetUi {
	interface Host {
		void openLessonInEditor(LearnCatalog.Track track, LearnCatalog.Lesson lesson);

		void openTemplate(int templateIndex);
	}

	private final Activity act;
	private final VTheme th;
	private final Host host;
	private String activeTrackId = LearnCatalog.TRACKS[0].id;
	private LinearLayout contentBox;
	private LinearLayout badgeRow;
	private TextView progressSummary;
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

	View build(View topRowView) {
		LinearLayout page = col();
		page.setPadding(dp(16), dp(10), dp(16), dp(28));
		if (topRowView != null) page.addView(topRowView);

		page.addView(text("Learn to Code", 26, th.fg, true), lp(-2, -2, dp(18)));
		page.addView(text("Tracks, quizzes, challenges & guided mini-app walkthroughs.", 14, th.muted, false), lp(-2, -2, dp(4)));

		// Hero progress + Streak + XP card
		LinearLayout hero = col();
		hero.setPadding(dp(16), dp(14), dp(16), dp(14));
		hero.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
				new int[]{VTheme.blend(th.surface, th.accent, 0.18f), th.surface}));
		LinearLayout hTop = row();
		hTop.addView(text("YOUR PROGRESS", 11, th.accent, true), new LinearLayout.LayoutParams(0, -2, 1f));
		progressSummary = text("", 12, th.fg, true);
		hTop.addView(progressSummary);
		hero.addView(hTop);

		overallBar = new ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
		overallBar.setMax(LearnCatalog.totalLessons());
		overallBar.setProgressTintList(ColorStateList.valueOf(th.accent));
		overallBar.setProgressBackgroundTintList(ColorStateList.valueOf(alpha(th.fg, 0x22)));
		hero.addView(overallBar, lp(-1, dp(8), dp(8)));

		statsLine = text("", 12, th.muted, false);
		hero.addView(statsLine, lp(-1, -2, dp(8)));

		HorizontalScrollView bhsv = new HorizontalScrollView(act);
		bhsv.setHorizontalScrollBarEnabled(false);
		badgeRow = row();
		bhsv.addView(badgeRow);
		hero.addView(bhsv, lp(-1, -2, dp(8)));
		page.addView(hero, lp(-1, -2, dp(16)));

		// Horizontal language selector chips
		HorizontalScrollView hsv = new HorizontalScrollView(act);
		hsv.setHorizontalScrollBarEnabled(false);
		final LinearLayout chipRow = row();
		final TextView[] chips = new TextView[LearnCatalog.TRACKS.length];
		for (int i = 0; i < LearnCatalog.TRACKS.length; i++) {
			final LearnCatalog.Track tr = LearnCatalog.TRACKS[i];
			final int idx = i;
			boolean on = tr.id.equals(activeTrackId);
			TextView chip = text(tr.name, 13, on ? tr.accentColor : th.muted, on);
			chip.setMinHeight(dp(48));
			chip.setGravity(Gravity.CENTER);
			chip.setPadding(dp(16), dp(8), dp(16), dp(8));
			chip.setBackground(ripple(on ? alpha(tr.accentColor, 0x28) : th.surface, rad(18),
					on ? tr.accentColor : th.border));
			chip.setOnClickListener(v -> {
				activeTrackId = tr.id;
				for (int k = 0; k < chips.length; k++) {
					LearnCatalog.Track tk = LearnCatalog.TRACKS[k];
					boolean sel = tk.id.equals(activeTrackId);
					chips[k].setTextColor(sel ? tk.accentColor : th.muted);
					chips[k].setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
					chips[k].setBackground(ripple(sel ? alpha(tk.accentColor, 0x28) : th.surface, rad(18),
							sel ? tk.accentColor : th.border));
				}
				renderTrack();
			});
			LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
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
		page.addView(text("Step-by-step builds connected straight to Pocket IDE templates.", 12, th.muted, false), lp(-2, -2, dp(2)));
		for (final LearnExtras.Walkthrough wt : LearnExtras.WALKTHROUGHS) {
			LinearLayout wc = row();
			wc.setPadding(dp(14), dp(12), dp(14), dp(12));
			wc.setBackground(ripple(th.surface, rad(16), th.border));
			FrameLayout ic = new FrameLayout(act);
			ic.setBackground(shape(alpha(th.accent, 0x22), rad(12), 0));
			ic.addView(text("▶", 13, th.accent, true), new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
			wc.addView(ic, new LinearLayout.LayoutParams(dp(40), dp(40)));
			LinearLayout mid = col();
			mid.setPadding(dp(12), 0, dp(8), 0);
			mid.addView(text(wt.title, 14, th.fg, true));
			mid.addView(text(wt.subtitle + " · " + wt.steps.length + " steps", 12, th.muted, false));
			wc.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
			wc.setOnClickListener(v -> openWalkthroughSheet(wt));
			page.addView(wc, lp(-1, -2, dp(10)));
		}

		refreshProgress();
		renderTrack();

		ScrollView sv = new ScrollView(act);
		sv.setVerticalScrollBarEnabled(false);
		sv.addView(page);
		return sv;
	}

	private void refreshProgress() {
		if (progressSummary == null || overallBar == null) return;
		int done = LearnCatalog.totalCompleted(act);
		int total = LearnCatalog.totalLessons();
		progressSummary.setText(done + " / " + total + " done");
		overallBar.setProgress(done);
		if (statsLine != null) {
			int st = LearnProgress.streak(act);
			int xp = LearnProgress.xp(act);
			int q = LearnProgress.quizPassedCount(act);
			statsLine.setText("🔥 " + st + "-day streak  ·  ⚡ " + xp + " XP  ·  ✓ " + q + " quizzes passed");
		}
		if (badgeRow != null) {
			badgeRow.removeAllViews();
			for (LearnProgress.Badge b : LearnProgress.badges(act)) {
				TextView pill = text(b.icon + " " + b.title, 10, b.unlocked ? th.accent : th.muted, b.unlocked);
				pill.setPadding(dp(9), dp(4), dp(9), dp(4));
				pill.setBackground(shape(b.unlocked ? alpha(th.accent, 0x26) : alpha(th.fg, 0x0C), rad(10),
						b.unlocked ? alpha(th.accent, 0x88) : 0));
				LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
				p.rightMargin = dp(6);
				badgeRow.addView(pill, p);
			}
		}
	}

	private void renderTrack() {
		if (contentBox == null) return;
		contentBox.removeAllViews();
		final LearnCatalog.Track tr = LearnCatalog.findTrack(activeTrackId);

		LinearLayout hdr = row();
		hdr.setPadding(dp(14), dp(12), dp(14), dp(12));
		hdr.setBackground(shape(alpha(tr.accentColor, 0x1A), rad(16), alpha(tr.accentColor, 0x55)));
		FrameLayout badge = new FrameLayout(act);
		badge.setBackground(shape(alpha(tr.accentColor, 0x33), rad(12), 0));
		badge.addView(text(tr.badge, 14, tr.accentColor, true), new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
		hdr.addView(badge, new LinearLayout.LayoutParams(dp(44), dp(44)));
		LinearLayout mid = col();
		mid.setPadding(dp(12), 0, dp(8), 0);
		mid.addView(text(tr.name + " Track", 16, th.fg, true));
		mid.addView(text(tr.tagline, 12, th.muted, false));
		hdr.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
		hdr.addView(text(LearnCatalog.completedCount(act, tr) + "/" + tr.lessons.length, 13, tr.accentColor, true));
		contentBox.addView(hdr, lp(-1, -2, dp(8)));

		for (int i = 0; i < tr.lessons.length; i++) {
			contentBox.addView(lessonCard(tr, tr.lessons[i], i + 1), lp(-1, -2, dp(10)));
		}
	}

	private View lessonCard(final LearnCatalog.Track tr, final LearnCatalog.Lesson l, int num) {
		final boolean done = LearnCatalog.isCompleted(act, l.id);
		final boolean qDone = LearnProgress.isQuizPassed(act, l.id);
		final boolean cDone = LearnProgress.isChallengePassed(act, l.id);

		LinearLayout card = row();
		card.setPadding(dp(14), dp(14), dp(14), dp(14));
		card.setBackground(ripple(th.surface, rad(18), done ? alpha(tr.accentColor, 0x88) : th.border));

		FrameLayout circle = new FrameLayout(act);
		circle.setBackground(shape(done ? tr.accentColor : alpha(tr.accentColor, 0x22), dp(18), 0));
		circle.addView(text(done ? "✓" : String.valueOf(num), 14, done ? 0xFF0E1014 : tr.accentColor, true),
				new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
		card.addView(circle, new LinearLayout.LayoutParams(dp(36), dp(36)));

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

		String meta = (qDone ? "✓ Quiz  " : "○ Quiz  ") + (cDone ? "✓ Challenge" : "○ Challenge");
		TextView mv = text(meta, 10, (qDone && cDone) ? tr.accentColor : th.muted, qDone && cDone);
		mv.setPadding(0, dp(4), 0, 0);
		mid.addView(mv);
		card.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

		card.setOnClickListener(v -> openLessonSheet(tr, l));
		return card;
	}

	private void openWalkthroughSheet(final LearnExtras.Walkthrough wt) {
		Sheet s = new Sheet(act, th).title(wt.title, wt.subtitle);
		for (int i = 0; i < wt.steps.length; i++) {
			LinearLayout r = row();
			r.setPadding(dp(12), dp(10), dp(12), dp(10));
			r.setBackground(shape(th.surface, rad(14), th.border));
			FrameLayout n = new FrameLayout(act);
			n.setBackground(shape(alpha(th.accent, 0x26), dp(14), 0));
			n.addView(text(String.valueOf(i + 1), 12, th.accent, true), new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
			r.addView(n, new LinearLayout.LayoutParams(dp(28), dp(28)));
			TextView t = text(wt.steps[i], 13, th.fg, false);
			t.setPadding(dp(10), 0, 0, 0);
			r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
			s.add(r, 6);
		}
		s.action(Ic.PLUS, "Start This Template", "Create project & follow the steps live", false,
				() -> host.openTemplate(wt.templateIndex));
		s.done("Close").show();
	}

	private void openLessonSheet(final LearnCatalog.Track tr, final LearnCatalog.Lesson l) {
		final Sheet s = new Sheet(act, th).title(l.title, tr.name + " · " + l.level);

		TextView body = text(l.body, 14, th.fg, false);
		body.setLineSpacing(0, 1.25f);
		s.add(body, 6);

		// Code snippet card
		LinearLayout codeCard = col();
		codeCard.setPadding(dp(14), dp(12), dp(14), dp(12));
		codeCard.setBackground(shape(0xFF0E1117, rad(14), alpha(tr.accentColor, 0x55)));
		LinearLayout codeHdr = row();
		codeHdr.addView(text(l.filename, 11, tr.accentColor, true), new LinearLayout.LayoutParams(0, -2, 1f));
		TextView copyBtn = text("Copy", 11, th.fg, true);
		copyBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
		copyBtn.setBackground(ripple(alpha(th.fg, 0x18), rad(8), 0));
		copyBtn.setOnClickListener(v -> {
			ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
			if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(l.title, l.code));
			Toast.makeText(act, "Code copied", Toast.LENGTH_SHORT).show();
		});
		codeHdr.addView(copyBtn);
		codeCard.addView(codeHdr);

		TextView codeTv = new TextView(act);
		codeTv.setText(l.code.trim());
		codeTv.setTypeface(Typeface.MONOSPACE);
		codeTv.setTextSize(12f);
		codeTv.setTextColor(0xFFE6EDF3);
		codeTv.setLineSpacing(0, 1.25f);
		codeTv.setTextIsSelectable(true);
		codeTv.setPadding(0, dp(8), 0, 0);
		codeCard.addView(codeTv);
		s.add(codeCard, 8);

		// Interactive Quiz Card
		final LearnExtras.Quiz quiz = LearnExtras.quizFor(l);
		LinearLayout qCard = col();
		qCard.setPadding(dp(14), dp(12), dp(14), dp(12));
		qCard.setBackground(shape(th.surface, rad(14), th.border));
		qCard.addView(text(LearnProgress.isQuizPassed(act, l.id) ? "QUICK QUIZ · ✓ PASSED (+25 XP)" : "QUICK QUIZ (+25 XP)", 10, th.accent, true));
		qCard.addView(text(quiz.question, 13, th.fg, true), lp(-1, -2, dp(4)));
		final TextView qFeedback = text("", 12, th.muted, false);
		qFeedback.setVisibility(View.GONE);
		for (int i = 0; i < quiz.options.length; i++) {
			final int pick = i;
			TextView opt = text(quiz.options[i], 13, th.fg, false);
			opt.setMinHeight(dp(44));
			opt.setGravity(Gravity.CENTER_VERTICAL);
			opt.setPadding(dp(12), dp(8), dp(12), dp(8));
			opt.setBackground(ripple(th.bg, rad(10), th.border));
			opt.setOnClickListener(v -> {
				qFeedback.setVisibility(View.VISIBLE);
				if (pick == quiz.correctIdx) {
					qFeedback.setText("✓ Correct! " + quiz.explanation);
					qFeedback.setTextColor(0xFF4ADE80);
					LearnProgress.markQuizPassed(act, l.id);
					refreshProgress();
					renderTrack();
				} else {
					qFeedback.setText("✕ Not quite — try again.");
					qFeedback.setTextColor(th.error);
				}
			});
			qCard.addView(opt, lp(-1, -2, dp(6)));
		}
		qCard.addView(qFeedback, lp(-1, -2, dp(6)));
		s.add(qCard, 8);

		// Coding Challenge Card
		final LearnExtras.Challenge ch = LearnExtras.challengeFor(l);
		LinearLayout chCard = col();
		chCard.setPadding(dp(14), dp(12), dp(14), dp(12));
		chCard.setBackground(shape(th.surface, rad(14), th.border));
		chCard.addView(text(LearnProgress.isChallengePassed(act, l.id) ? "CHALLENGE · ✓ SOLVED (+40 XP)" : "CODING CHALLENGE (+40 XP)", 10, th.accent, true));
		chCard.addView(text(ch.prompt, 13, th.fg, false), lp(-1, -2, dp(4)));
		final EditText chInput = s.input(ch.starterHint, "");
		chInput.setSingleLine(false);
		chInput.setMinLines(2);
		chInput.setTypeface(Typeface.MONOSPACE);
		chInput.setTextSize(12);
		chCard.addView(chInput, lp(-1, -2, dp(6)));
		final TextView chFeedback = text("", 12, th.muted, false);
		chFeedback.setVisibility(View.GONE);
		TextView checkBtn = text("Check Solution", 13, th.onAccent, true);
		checkBtn.setGravity(Gravity.CENTER);
		checkBtn.setMinHeight(dp(44));
		checkBtn.setBackground(ripple(th.accent, rad(12), 0));
		checkBtn.setOnClickListener(v -> {
			chFeedback.setVisibility(View.VISIBLE);
			if (ch.validate(chInput.getText().toString())) {
				chFeedback.setText("✓ Nice work! Challenge solved (+40 XP).");
				chFeedback.setTextColor(0xFF4ADE80);
				LearnProgress.markChallengePassed(act, l.id);
				LearnCatalog.setCompleted(act, l.id, true);
				refreshProgress();
				renderTrack();
			} else {
				chFeedback.setText("✕ Keep going! Hint: " + ch.starterHint);
				chFeedback.setTextColor(th.error);
			}
		});
		chCard.addView(checkBtn, lp(-1, -2, dp(8)));
		chCard.addView(chFeedback, lp(-1, -2, dp(6)));
		s.add(chCard, 8);

		s.action(Ic.CODE, "Try in Editor", "Open runnable snippet in a sandbox project", false, () -> {
			LearnCatalog.setCompleted(act, l.id, true);
			refreshProgress();
			renderTrack();
			host.openLessonInEditor(tr, l);
		});
		s.done("Close").show();
	}
}
