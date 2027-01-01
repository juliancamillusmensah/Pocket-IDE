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

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Material 3 XML Interactive Pocket IDE Learn Hub studio:
 * - Animated XP, Level, Streak & tappable Achievement Badges header
 * - Per-track progress bars & visual Quiz / Challenge completion chips
 * - 4-tab interactive Lesson Studio (Learn, Play, Quiz, Build)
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
	private final Context m3Ctx;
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
		this.m3Ctx = M3Ui.themedContext(act);
		this.th = th;
		this.host = host;
	}

	private int dp(int v) {
		return M3Ui.dp(act, v);
	}

	private float rad(int dp) {
		return dp(th.r(dp));
	}

	private static int alpha(int color, int a) {
		return M3Ui.alpha(color, a);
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
		TextView v = new TextView(m3Ctx);
		v.setText(t);
		v.setTextSize(sp);
		v.setTextColor(color);
		if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
		return v;
	}

	private LinearLayout col() {
		LinearLayout l = new LinearLayout(m3Ctx);
		l.setOrientation(LinearLayout.VERTICAL);
		return l;
	}

	private LinearLayout row() {
		LinearLayout l = new LinearLayout(m3Ctx);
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
		View root = M3Ui.inflate(act, R.layout.sheet_learn_m3, null, false);
		LinearLayout topSlot = root.findViewById(R.id.learn_top_slot);
		if (topRowView != null) topSlot.addView(topRowView);

		TextView title = root.findViewById(R.id.learn_title);
		TextView sub = root.findViewById(R.id.learn_subtitle);
		levelBadge = root.findViewById(R.id.learn_level_badge);
		MaterialCardView heroCard = root.findViewById(R.id.learn_hero_card);
		LinearLayout heroInner = root.findViewById(R.id.learn_hero_inner);
		TextView journeyLbl = root.findViewById(R.id.learn_journey_lbl);
		progressSummary = root.findViewById(R.id.learn_progress_summary);
		overallBar = root.findViewById(R.id.learn_overall_bar);
		statsLine = root.findViewById(R.id.learn_stats_line);
		badgeRow = root.findViewById(R.id.learn_badge_row);
		LinearLayout chipRow = root.findViewById(R.id.learn_track_chips);
		contentBox = root.findViewById(R.id.learn_content_box);
		TextView walkTitle = root.findViewById(R.id.learn_walk_title);
		TextView walkSub = root.findViewById(R.id.learn_walk_sub);
		walkthroughBox = root.findViewById(R.id.learn_walkthrough_box);

		title.setTextColor(th.fg);
		sub.setTextColor(th.muted);
		levelBadge.setTextColor(th.onAccent);
		levelBadge.setBackground(accentGrad(rad(14)));

		M3Ui.styleCard(m3Ctx, heroCard, th, 22, false);
		heroCard.setStrokeColor(alpha(th.accent, 0x55));
		GradientDrawable hBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
				new int[]{VTheme.blend(th.surface, th.accent, 0.20f), VTheme.blend(th.surface, th.accent2 != 0 ? th.accent2 : th.accent, 0.12f), th.surface});
		heroInner.setBackground(hBg);

		journeyLbl.setTextColor(th.accent);
		progressSummary.setTextColor(th.fg);
		overallBar.setMax(Math.max(1, LearnCatalog.totalLessons()));
		overallBar.setProgressTintList(ColorStateList.valueOf(th.accent));
		overallBar.setProgressBackgroundTintList(ColorStateList.valueOf(alpha(th.fg, 0x1E)));
		statsLine.setTextColor(th.muted);
		walkTitle.setTextColor(th.fg);
		walkSub.setTextColor(th.muted);

		final Chip[] chips = new Chip[LearnCatalog.TRACKS.length];
		for (int i = 0; i < LearnCatalog.TRACKS.length; i++) {
			final LearnCatalog.Track tr = LearnCatalog.TRACKS[i];
			final int idx = i;
			boolean on = tr.id.equals(activeTrackId);
			int tDone = LearnCatalog.completedCount(act, tr);
			Chip chip = M3Ui.makeChip(act, th, tr.name + " · " + tDone + "/" + tr.lessons.length, on, v -> {
				activeTrackId = tr.id;
				for (int k = 0; k < chips.length; k++) {
					LearnCatalog.Track tk = LearnCatalog.TRACKS[k];
					boolean sel = tk.id.equals(activeTrackId);
					chips[k].setText(tk.name + " · " + LearnCatalog.completedCount(act, tk) + "/" + tk.lessons.length);
					styleTrackChip(chips[k], tk, sel);
				}
				renderTrack();
			});
			styleTrackChip(chip, tr, on);
			LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, dp(48));
			clp.rightMargin = dp(8);
			chips[idx] = chip;
			chipRow.addView(chip, clp);
		}

		refreshProgress();
		renderTrack();
		renderWalkthroughs();
		return root;
	}

	private void styleTrackChip(Chip chip, LearnCatalog.Track tr, boolean sel) {
		chip.setChecked(sel);
		chip.setChipBackgroundColor(ColorStateList.valueOf(sel ? alpha(tr.accentColor, 0x26) : th.surface));
		chip.setTextColor(sel ? tr.accentColor : th.muted);
		chip.setChipStrokeWidth(Math.max(1f, dp(1)));
		chip.setChipStrokeColor(ColorStateList.valueOf(sel ? tr.accentColor : th.border));
		chip.setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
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
				pill.setMinHeight(dp(48));
				pill.setGravity(Gravity.CENTER);
				pill.setPadding(dp(12), dp(6), dp(12), dp(6));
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
			MaterialCardView cardView = new MaterialCardView(m3Ctx);
			M3Ui.styleCard(m3Ctx, cardView, th, 16, false);
			if (complete) cardView.setStrokeColor(alpha(GREEN, 0x99));

			LinearLayout wc = col();
			wc.setPadding(dp(14), dp(12), dp(14), dp(12));

			LinearLayout top = row();
			FrameLayout ic = new FrameLayout(m3Ctx);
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

			ProgressBar pb = new ProgressBar(m3Ctx, null, android.R.attr.progressBarStyleHorizontal);
			pb.setMax(Math.max(1, wt.steps.length));
			pb.setProgress(wtDone);
			pb.setProgressTintList(ColorStateList.valueOf(complete ? GREEN : th.accent));
			pb.setProgressBackgroundTintList(ColorStateList.valueOf(alpha(th.fg, 0x1A)));
			wc.addView(pb, lp(-1, dp(5), dp(10)));

			cardView.addView(wc);
			cardView.setOnClickListener(v -> openWalkthroughSheet(wt));
			walkthroughBox.addView(cardView, lp(-1, -2, dp(8)));
		}
	}

	private void renderTrack() {
		if (contentBox == null) return;
		contentBox.removeAllViews();
		final LearnCatalog.Track tr = LearnCatalog.findTrack(activeTrackId);
		int doneCount = LearnCatalog.completedCount(act, tr);

		MaterialCardView hdrCard = new MaterialCardView(m3Ctx);
		M3Ui.styleCard(m3Ctx, hdrCard, th, 18, false);
		hdrCard.setCardBackgroundColor(alpha(tr.accentColor, 0x16));
		hdrCard.setStrokeColor(alpha(tr.accentColor, 0x55));

		LinearLayout hdr = col();
		hdr.setPadding(dp(14), dp(12), dp(14), dp(12));
		LinearLayout hTop = row();
		FrameLayout badge = new FrameLayout(m3Ctx);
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

		ProgressBar tb = new ProgressBar(m3Ctx, null, android.R.attr.progressBarStyleHorizontal);
		tb.setMax(Math.max(1, tr.lessons.length));
		tb.setProgress(doneCount);
		tb.setProgressTintList(ColorStateList.valueOf(tr.accentColor));
		tb.setProgressBackgroundTintList(ColorStateList.valueOf(alpha(th.fg, 0x1A)));
		hdr.addView(tb, lp(-1, dp(6), dp(10)));
		hdrCard.addView(hdr);
		contentBox.addView(hdrCard, lp(-1, -2, dp(6)));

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

		MaterialCardView cardView = new MaterialCardView(m3Ctx);
		M3Ui.styleCard(m3Ctx, cardView, th, 18, false);
		if (done) cardView.setStrokeColor(alpha(GREEN, 0x99));

		LinearLayout card = col();
		card.setPadding(dp(14), dp(14), dp(14), dp(12));

		LinearLayout main = row();
		FrameLayout circle = new FrameLayout(m3Ctx);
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

		cardView.addView(card);
		cardView.setOnClickListener(v -> openLessonSheet(tr, l));
		return cardView;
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
		final ProgressBar bar = new ProgressBar(m3Ctx, null, android.R.attr.progressBarStyleHorizontal);
		bar.setMax(Math.max(1, wt.steps.length));
		bar.setProgressTintList(ColorStateList.valueOf(GREEN));
		bar.setProgressBackgroundTintList(ColorStateList.valueOf(alpha(th.fg, 0x1A)));

		MaterialCardView progCard = new MaterialCardView(m3Ctx);
		M3Ui.styleCard(m3Ctx, progCard, th, 14, false);
		LinearLayout prog = col();
		prog.setPadding(dp(14), dp(12), dp(14), dp(12));
		prog.addView(countTv);
		prog.addView(bar, lp(-1, dp(7), dp(8)));
		progCard.addView(prog);
		s.add(progCard, 4);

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
			final MaterialCardView rowCard = new MaterialCardView(m3Ctx);
			M3Ui.styleCard(m3Ctx, rowCard, th, 14, false);
			final LinearLayout r = row();
			r.setMinimumHeight(dp(48));
			r.setPadding(dp(12), dp(10), dp(12), dp(10));
			final FrameLayout n = new FrameLayout(m3Ctx);
			final TextView nt = text("", 12, th.accent, true);
			n.addView(nt, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
			r.addView(n, new LinearLayout.LayoutParams(dp(30), dp(30)));
			final TextView t = text(wt.steps[i], 13, th.fg, false);
			t.setPadding(dp(10), 0, 0, 0);
			r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
			rowCard.addView(r);

			final Runnable paint = () -> {
				boolean ok = LearnProgress.isWalkthroughStepDone(act, wt.id, idx);
				rowCard.setCardBackgroundColor(ok ? alpha(GREEN, 0x16) : th.surface);
				rowCard.setStrokeColor(ok ? alpha(GREEN, 0x88) : th.border);
				n.setBackground(shape(ok ? GREEN : alpha(th.accent, 0x24), dp(15), 0));
				nt.setText(ok ? "✓" : String.valueOf(idx + 1));
				nt.setTextColor(ok ? 0xFF071019 : th.accent);
				t.setTextColor(ok ? th.muted : th.fg);
				if (ok) t.setPaintFlags(t.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
				else t.setPaintFlags(t.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
			};
			paint.run();
			rowCard.setOnClickListener(v -> {
				boolean next = !LearnProgress.isWalkthroughStepDone(act, wt.id, idx);
				LearnProgress.setWalkthroughStepDone(act, wt.id, idx, next);
				paint.run();
				syncBar.run();
			});
			s.add(rowCard, 6);
		}
		s.action(Ic.PLUS, "Start This Template", "Create project & follow the steps live", false,
				() -> host.openTemplate(wt.templateIndex));
		s.done("Close").show();
	}

	private void openLessonSheet(final LearnCatalog.Track tr, final LearnCatalog.Lesson l) {
		final Sheet s = new Sheet(act, th).title(l.title, tr.name + " · " + l.level + " · Interactive Studio");
		final LearnExtras.Quiz quiz = LearnExtras.quizFor(l);
		final LearnExtras.Challenge ch = LearnExtras.challengeFor(l);

		final String[] tabLabels = {"Learn", "Play", "Quiz", "Build"};
		final TextView[] tabBtns = new TextView[tabLabels.length];
		final LinearLayout tabBar = row();
		tabBar.setPadding(dp(4), dp(4), dp(4), dp(4));
		tabBar.setBackground(shape(th.bg, rad(16), th.border));

		final FrameLayout stage = new FrameLayout(m3Ctx);
		final Runnable[] renderers = new Runnable[4];
		final int[] activeColor = {tr.accentColor};

		final java.util.function.IntConsumer selectTab = idx -> {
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
			MaterialCardView stepCardView = new MaterialCardView(m3Ctx);
			M3Ui.styleCard(m3Ctx, stepCardView, th, 16, false);
			stepCardView.setStrokeColor(alpha(tr.accentColor, 0x55));

			LinearLayout stepCard = col();
			stepCard.setPadding(dp(14), dp(14), dp(14), dp(14));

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
					View dot = new View(m3Ctx);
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
				MaterialButton prev = new MaterialButton(m3Ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
				prev.setText("← Prev");
				prev.setMinimumHeight(dp(48));
				prev.setMinHeight(dp(48));
				M3Ui.styleOutlinedButton(prev, th);
				prev.setOnClickListener(v -> {
					if (stepIdx[0] > 0) {
						stepIdx[0]--;
						syncStep.run();
					}
				});

				MaterialButton next = new MaterialButton(m3Ctx);
				next.setText("Next →");
				next.setMinimumHeight(dp(48));
				next.setMinHeight(dp(48));
				M3Ui.styleFilledButton(next, th);
				next.setOnClickListener(v -> {
					if (stepIdx[0] < steps.length - 1) {
						stepIdx[0]++;
						syncStep.run();
					} else {
						selectTab.accept(1);
					}
				});
				nav.addView(prev, new LinearLayout.LayoutParams(0, -2, 1f));
				LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, -2, 1f);
				nlp.leftMargin = dp(8);
				nav.addView(next, nlp);
				stepCard.addView(nav, lp(-1, -2, dp(12)));
			}
			stepCardView.addView(stepCard);
			box.addView(stepCardView);

			MaterialCardView codeCardView = new MaterialCardView(m3Ctx);
			M3Ui.styleCard(m3Ctx, codeCardView, th, 16, false);
			codeCardView.setCardBackgroundColor(0xFF0A0F1A);
			codeCardView.setStrokeColor(alpha(tr.accentColor, 0x55));

			LinearLayout codeCard = col();
			codeCard.setPadding(dp(14), dp(12), dp(14), dp(12));
			LinearLayout codeHdr = row();
			codeHdr.addView(text(l.filename, 11, tr.accentColor, true), new LinearLayout.LayoutParams(0, -2, 1f));
			final MaterialButton copyBtn = new MaterialButton(m3Ctx);
			copyBtn.setText("Copy");
			copyBtn.setTextSize(11);
			copyBtn.setMinimumHeight(dp(48));
			copyBtn.setMinHeight(dp(48));
			M3Ui.styleTonalButton(copyBtn, th);
			copyBtn.setOnClickListener(v -> {
				ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
				if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(l.title, l.code));
				copyBtn.setText("Copied!");
				copyBtn.postDelayed(() -> copyBtn.setText("Copy"), 1200);
			});
			codeHdr.addView(copyBtn);
			codeCard.addView(codeHdr);

			HorizontalScrollView codeScroll = new HorizontalScrollView(m3Ctx);
			TextView codeTv = new TextView(m3Ctx);
			codeTv.setText(highlightCode(l.filename, l.code.trim()));
			codeTv.setTypeface(Typeface.MONOSPACE);
			codeTv.setTextSize(12f);
			codeTv.setLineSpacing(0, 1.3f);
			codeTv.setTextIsSelectable(true);
			codeTv.setPadding(0, dp(8), 0, 0);
			codeScroll.addView(codeTv);
			codeCard.addView(codeScroll);
			codeCardView.addView(codeCard);
			box.addView(codeCardView, lp(-1, -2, dp(10)));

			LinearLayout cta = row();
			final boolean isDone = LearnCatalog.isCompleted(act, l.id);
			final MaterialButton markBtn = new MaterialButton(m3Ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
			markBtn.setText(isDone ? "✓ Completed" : "Mark Complete");
			markBtn.setMinimumHeight(dp(48));
			markBtn.setMinHeight(dp(48));
			M3Ui.styleOutlinedButton(markBtn, th);
			if (isDone) markBtn.setTextColor(GREEN);
			markBtn.setOnClickListener(v -> {
				boolean nowDone = !LearnCatalog.isCompleted(act, l.id);
				LearnCatalog.setCompleted(act, l.id, nowDone);
				if (nowDone) LearnProgress.addXp(act, 15);
				markBtn.setText(nowDone ? "✓ Completed" : "Mark Complete");
				markBtn.setTextColor(nowDone ? GREEN : th.fg);
				refreshProgress();
				renderTrack();
			});

			MaterialButton playJump = new MaterialButton(m3Ctx);
			playJump.setText("Try Live ▶");
			playJump.setMinimumHeight(dp(48));
			playJump.setMinHeight(dp(48));
			M3Ui.styleFilledButton(playJump, th);
			playJump.setOnClickListener(v -> selectTab.accept(1));
			cta.addView(markBtn, new LinearLayout.LayoutParams(0, -2, 1f));
			LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, -2, 1f);
			plp.leftMargin = dp(8);
			cta.addView(playJump, plp);
			box.addView(cta, lp(-1, -2, dp(12)));

			stage.addView(box);
			animateIn(box);
		};

		// Tab 1: Interactive Live Playground
		renderers[1] = () -> {
			LinearLayout box = col();
			box.addView(text("Edit the snippet below and tap Run Live to see instant output.", 12, th.muted, false));

			final EditText editor = new EditText(m3Ctx);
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
			MaterialButton resetBtn = new MaterialButton(m3Ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
			resetBtn.setText("Reset");
			resetBtn.setMinimumHeight(dp(48));
			resetBtn.setMinHeight(dp(48));
			M3Ui.styleOutlinedButton(resetBtn, th);
			resetBtn.setOnClickListener(v -> editor.setText(l.code.trim()));
			controls.addView(resetBtn, new LinearLayout.LayoutParams(-2, -2));

			MaterialButton runBtn = new MaterialButton(m3Ctx);
			runBtn.setText("▶  Run Live");
			runBtn.setMinimumHeight(dp(48));
			runBtn.setMinHeight(dp(48));
			M3Ui.styleFilledButton(runBtn, th);
			LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, -2, 1f);
			rlp.leftMargin = dp(8);
			controls.addView(runBtn, rlp);
			box.addView(controls, lp(-1, -2, dp(10)));

			MaterialCardView outputCard = new MaterialCardView(m3Ctx);
			M3Ui.styleCard(m3Ctx, outputCard, th, 14, false);
			final LinearLayout outputWrap = col();
			outputWrap.setPadding(dp(12), dp(12), dp(12), dp(12));
			outputCard.addView(outputWrap);
			box.addView(outputCard, lp(-1, -2, dp(10)));

			final Runnable executeLive = () -> {
				String src = editor.getText().toString();
				outputWrap.removeAllViews();
				renderPlaygroundOutput(outputWrap, l.filename, tr.id, src, activeColor[0]);
			};
			runBtn.setOnClickListener(v -> executeLive.run());
			executeLive.run();

			MaterialButton nextQuiz = new MaterialButton(m3Ctx);
			nextQuiz.setText("Next: Take Quiz →");
			nextQuiz.setMinimumHeight(dp(48));
			nextQuiz.setMinHeight(dp(48));
			M3Ui.styleTonalButton(nextQuiz, th);
			nextQuiz.setOnClickListener(v -> selectTab.accept(2));
			box.addView(nextQuiz, lp(-1, -2, dp(10)));

			stage.addView(box);
			animateIn(box);
		};

		// Tab 2: Interactive Color-Coded Quiz
		renderers[2] = () -> {
			LinearLayout box = col();
			MaterialCardView qCardView = new MaterialCardView(m3Ctx);
			M3Ui.styleCard(m3Ctx, qCardView, th, 16, false);
			LinearLayout qCard = col();
			qCard.setPadding(dp(14), dp(14), dp(14), dp(14));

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
			qCardView.addView(qCard);
			box.addView(qCardView);

			MaterialButton nextBuild = new MaterialButton(m3Ctx);
			nextBuild.setText("Next: Coding Challenge →");
			nextBuild.setMinimumHeight(dp(48));
			nextBuild.setMinHeight(dp(48));
			M3Ui.styleFilledButton(nextBuild, th);
			nextBuild.setOnClickListener(v -> selectTab.accept(3));
			box.addView(nextBuild, lp(-1, -2, dp(12)));

			stage.addView(box);
			animateIn(box);
		};

		// Tab 3: Interactive Challenge with Live Token Checklist
		renderers[3] = () -> {
			LinearLayout box = col();
			MaterialCardView chCardView = new MaterialCardView(m3Ctx);
			M3Ui.styleCard(m3Ctx, chCardView, th, 16, false);
			LinearLayout chCard = col();
			chCard.setPadding(dp(14), dp(14), dp(14), dp(14));
			boolean solved = LearnProgress.isChallengePassed(act, l.id);
			final TextView chHdr = text(solved ? "CODING CHALLENGE · ✓ SOLVED (+40 XP)" : "CODING CHALLENGE (+40 XP)",
					10, solved ? GREEN : th.accent, true);
			chCard.addView(chHdr);
			chCard.addView(text(ch.prompt, 14, th.fg, true), lp(-1, -2, dp(6)));

			HorizontalScrollView chkScroll = new HorizontalScrollView(m3Ctx);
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

			final EditText chInput = new EditText(m3Ctx);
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
				@Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
				@Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
				@Override public void afterTextChanged(Editable s) { updateChecklist.run(); }
			});

			final TextView hintBox = text("Hint: " + ch.starterHint, 12, th.accent, false);
			hintBox.setPadding(dp(12), dp(8), dp(12), dp(8));
			hintBox.setBackground(shape(alpha(th.accent, 0x16), rad(10), alpha(th.accent, 0x55)));
			hintBox.setVisibility(View.GONE);

			LinearLayout helpers = row();
			MaterialButton hintBtn = new MaterialButton(m3Ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
			hintBtn.setText("Show Hint");
			hintBtn.setMinimumHeight(dp(48));
			hintBtn.setMinHeight(dp(48));
			M3Ui.styleOutlinedButton(hintBtn, th);
			hintBtn.setOnClickListener(v -> hintBox.setVisibility(hintBox.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));

			MaterialButton insertBtn = new MaterialButton(m3Ctx);
			insertBtn.setText("Insert Example");
			insertBtn.setMinimumHeight(dp(48));
			insertBtn.setMinHeight(dp(48));
			M3Ui.styleTonalButton(insertBtn, th);
			insertBtn.setOnClickListener(v -> {
				String clean = ch.starterHint.replaceFirst("(?i)^Example:\\s*", "");
				chInput.setText(clean);
				chInput.setSelection(chInput.getText().length());
			});
			helpers.addView(hintBtn, new LinearLayout.LayoutParams(0, -2, 1f));
			LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, -2, 1f);
			ilp.leftMargin = dp(8);
			helpers.addView(insertBtn, ilp);
			chCard.addView(helpers, lp(-1, -2, dp(8)));
			chCard.addView(hintBox, lp(-1, -2, dp(6)));

			final TextView chFeedback = text("", 13, th.muted, false);
			chFeedback.setPadding(dp(12), dp(10), dp(12), dp(10));
			chFeedback.setVisibility(View.GONE);

			MaterialButton checkBtn = new MaterialButton(m3Ctx);
			checkBtn.setText("Check Solution");
			checkBtn.setMinimumHeight(dp(48));
			checkBtn.setMinHeight(dp(48));
			M3Ui.styleFilledButton(checkBtn, th);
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
			chCard.addView(checkBtn, lp(-1, -2, dp(10)));
			chCard.addView(chFeedback, lp(-1, -2, dp(8)));
			chCardView.addView(chCard);
			box.addView(chCardView);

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

			WebView wv = new WebView(m3Ctx);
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
				FrameLayout canvas = new FrameLayout(m3Ctx);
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
				FrameLayout canvas = new FrameLayout(m3Ctx);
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
		}
		return sb;
	}
}
