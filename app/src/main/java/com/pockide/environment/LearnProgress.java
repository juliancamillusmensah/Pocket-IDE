package com.pockide.environment;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * Tracks Learn Hub XP, daily coding streak, quiz completions, coding challenges,
 * and unlockable achievement badges inside SharedPreferences.
 */
final class LearnProgress {
	static final String PREFS = LearnCatalog.PREFS;

	static final class Badge {
		final String id;
		final String title;
		final String desc;
		final String icon;
		final boolean unlocked;

		Badge(String id, String title, String desc, String icon, boolean unlocked) {
			this.id = id;
			this.title = title;
			this.desc = desc;
			this.icon = icon;
			this.unlocked = unlocked;
		}
	}

	private LearnProgress() {}

	private static SharedPreferences sp(Context ctx) {
		return ctx.getSharedPreferences(PREFS, 0);
	}

	static int xp(Context ctx) {
		return ctx == null ? 0 : sp(ctx).getInt("xp", 0);
	}

	static void addXp(Context ctx, int delta) {
		if (ctx == null || delta <= 0) return;
		int next = xp(ctx) + delta;
		sp(ctx).edit().putInt("xp", next).apply();
		recordActivityToday(ctx);
	}

	static int streak(Context ctx) {
		if (ctx == null) return 0;
		String last = sp(ctx).getString("last_day", "");
		String today = dayKey(0);
		String yesterday = dayKey(-1);
		int s = sp(ctx).getInt("streak", 0);
		if (today.equals(last) || yesterday.equals(last)) return Math.max(0, s);
		return 0;
	}

	static void recordActivityToday(Context ctx) {
		if (ctx == null) return;
		String today = dayKey(0);
		String yesterday = dayKey(-1);
		String last = sp(ctx).getString("last_day", "");
		int cur = sp(ctx).getInt("streak", 0);
		if (today.equals(last)) return;
		int next = yesterday.equals(last) ? (cur + 1) : 1;
		sp(ctx).edit().putString("last_day", today).putInt("streak", next).apply();
	}

	static boolean isQuizPassed(Context ctx, String lessonId) {
		return ctx != null && sp(ctx).getBoolean("quiz_" + lessonId, false);
	}

	static void markQuizPassed(Context ctx, String lessonId) {
		if (ctx == null || isQuizPassed(ctx, lessonId)) return;
		sp(ctx).edit().putBoolean("quiz_" + lessonId, true).apply();
		addXp(ctx, 25);
	}

	static boolean isChallengePassed(Context ctx, String lessonId) {
		return ctx != null && sp(ctx).getBoolean("chal_" + lessonId, false);
	}

	static void markChallengePassed(Context ctx, String lessonId) {
		if (ctx == null || isChallengePassed(ctx, lessonId)) return;
		sp(ctx).edit().putBoolean("chal_" + lessonId, true).apply();
		addXp(ctx, 40);
	}

	static int quizPassedCount(Context ctx) {
		int c = 0;
		for (LearnCatalog.Lesson l : LearnCatalog.allLessons()) if (isQuizPassed(ctx, l.id)) c++;
		return c;
	}

	static int challengePassedCount(Context ctx) {
		int c = 0;
		for (LearnCatalog.Lesson l : LearnCatalog.allLessons()) if (isChallengePassed(ctx, l.id)) c++;
		return c;
	}

	static int tracksStartedCount(Context ctx) {
		HashSet<String> ids = new HashSet<String>();
		for (LearnCatalog.Track t : LearnCatalog.TRACKS) {
			if (LearnCatalog.completedCount(ctx, t) > 0) ids.add(t.id);
		}
		return ids.size();
	}

	static List<Badge> badges(Context ctx) {
		int done = LearnCatalog.totalCompleted(ctx);
		int q = quizPassedCount(ctx);
		int ch = challengePassedCount(ctx);
		int st = streak(ctx);
		int tracks = tracksStartedCount(ctx);
		ArrayList<Badge> out = new ArrayList<Badge>();
		out.add(new Badge("first", "First Step", "Complete 1 lesson", "★", done >= 1));
		out.add(new Badge("quiz5", "Quiz Whiz", "Pass 3 lesson quizzes", "✓", q >= 3));
		out.add(new Badge("chal3", "Coder", "Solve 2 coding challenges", "⌘", ch >= 2));
		out.add(new Badge("streak3", "On Fire", "3-day coding streak", "🔥", st >= 3));
		out.add(new Badge("poly", "Polyglot", "Try 3 language tracks", "◈", tracks >= 3));
		out.add(new Badge("master", "Pro Builder", "Complete 10 lessons", "♛", done >= 10));
		return out;
	}

	static int level(Context ctx) {
		return 1 + (xp(ctx) / 100);
	}

	static int xpIntoLevel(Context ctx) {
		return xp(ctx) % 100;
	}

	static boolean isWalkthroughStepDone(Context ctx, String wtId, int stepIdx) {
		return ctx != null && sp(ctx).getBoolean("wt_" + wtId + "_" + stepIdx, false);
	}

	static void setWalkthroughStepDone(Context ctx, String wtId, int stepIdx, boolean done) {
		if (ctx == null) return;
		boolean was = isWalkthroughStepDone(ctx, wtId, stepIdx);
		sp(ctx).edit().putBoolean("wt_" + wtId + "_" + stepIdx, done).apply();
		if (done && !was) addXp(ctx, 10);
	}

	static int walkthroughDoneCount(Context ctx, LearnExtras.Walkthrough wt) {
		if (ctx == null || wt == null) return 0;
		int c = 0;
		for (int i = 0; i < wt.steps.length; i++) {
			if (isWalkthroughStepDone(ctx, wt.id, i)) c++;
		}
		return c;
	}

	static String dayKey(int dayOffset) {
		long t = System.currentTimeMillis() + dayOffset * 86_400_000L;
		return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(t));
	}
}
