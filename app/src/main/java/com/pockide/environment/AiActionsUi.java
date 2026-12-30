package com.pockide.environment;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Liquid Glass sheet for:
 * 1. Inline AI Actions (Explain, Refactor, Fix, Write Tests, Docs, Convert Java/Kotlin)
 * 2. Multi-file AI Task Plan builder with checkable steps routed to the unified diff agent
 * 3. Live Regex Helper + AI Snippet Generator saved straight into SnippetStore
 */
final class AiActionsUi {
	interface Host {
		void sendToAi(String prompt, boolean autoSend);

		void openSnippetsManager(String langId);
	}

	private static final int TAB_ACTIONS = 0, TAB_PLAN = 1, TAB_TOOLS = 2;

	static final class RegexReport {
		final boolean valid;
		final int matchCount;
		final String error;
		final List<int[]> ranges;
		final String summary;

		RegexReport(boolean valid, int matchCount, String error, List<int[]> ranges, String summary) {
			this.valid = valid;
			this.matchCount = matchCount;
			this.error = error;
			this.ranges = ranges;
			this.summary = summary;
		}
	}

	private AiActionsUi() {}

	static void show(final Activity act, final VTheme th, final File project, final String fileName,
	                 final String langId, final String snippetOrSelection, final boolean hasSelection,
	                 final Host host) {
		final Sheet sh = new Sheet(act, th).title("AI Studio & Helpers",
				fileName != null && !fileName.isEmpty() ? fileName + (hasSelection ? " · selection" : " · active file") : "Smart coding actions");

		final int[] activeTab = {TAB_ACTIONS};
		final LinearLayout content = new LinearLayout(act);
		content.setOrientation(LinearLayout.VERTICAL);

		HorizontalScrollView tabScroll = new HorizontalScrollView(act);
		tabScroll.setHorizontalScrollBarEnabled(false);
		LinearLayout tabRow = new LinearLayout(act);
		final TextView[] tabs = new TextView[3];
		String[] names = {"Inline Actions", "Task Plan", "Regex & Snippets"};
		final Runnable[] renderRef = new Runnable[1];

		for (int i = 0; i < names.length; i++) {
			final int idx = i;
			TextView t = chip(act, th, names[i], i == 0);
			t.setOnClickListener(v -> {
				activeTab[0] = idx;
				for (int k = 0; k < tabs.length; k++) styleChip(act, th, tabs[k], k == idx);
				if (renderRef[0] != null) renderRef[0].run();
			});
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(act, 8);
			tabs[i] = t;
			tabRow.addView(t, lp);
		}
		tabScroll.addView(tabRow);
		sh.add(tabScroll, 8);
		sh.add(content, 4);

		renderRef[0] = () -> {
			content.removeAllViews();
			addDynamic(content, act, th, activeTab[0], sh, project, fileName, langId, snippetOrSelection, hasSelection, host);
		};
		renderRef[0].run();
		sh.done("Close").show();
	}

	private static void addDynamic(LinearLayout box, Activity act, VTheme th, int tab, Sheet sh,
	                               File project, String fileName, String langId,
	                               String code, boolean hasSel, Host host) {
		if (tab == TAB_ACTIONS) {
			String scope = hasSel ? "selected code" : (fileName == null || fileName.isEmpty() ? "this code" : fileName);
			String[][] actions = {
					{"Explain code", "Walk through how this works step by step",
							"Explain the following " + scope + " clearly in plain language:\n\n```" + safe(langId) + "\n" + trimCode(code) + "\n```"},
					{"Refactor cleanly", "Improve readability, naming, and modularity",
							"Refactor " + scope + " in " + safe(fileName) + " to be cleaner, more idiomatic, and easier to maintain without changing behavior. Show your diff."},
					{"Find & fix bugs", "Spot edge cases, nullability issues, or logic bugs",
							"Review " + scope + " in " + safe(fileName) + " for bugs, crashes, leaks, or edge cases. Fix any issues directly and explain what changed."},
					{"Write unit tests", "Generate JUnit / Robolectric tests for this code",
							"Write comprehensive JUnit unit tests covering normal and edge cases for " + scope + " in " + safe(fileName) + "."},
					{"Add KDoc / Javadoc", "Document public classes, methods, and parameters",
							"Add concise, helpful Javadoc/KDoc comments to " + scope + " in " + safe(fileName) + "."},
					{"Optimize performance", "Reduce allocations, lookups, or main-thread work",
							"Optimize " + scope + " in " + safe(fileName) + " for mobile performance and memory efficiency."}
			};
			if ("java".equalsIgnoreCase(langId) || "kotlin".equalsIgnoreCase(langId)) {
				String targetLang = "java".equalsIgnoreCase(langId) ? "Kotlin" : "Java";
				box.addView(actionCard(act, th, "Convert to " + targetLang, "Rewrite idiomatically in " + targetLang, () -> {
					sh.dismiss();
					host.sendToAi("Convert " + scope + " from " + langId + " to idiomatic " + targetLang + ":\n\n```" + langId + "\n" + trimCode(code) + "\n```", true);
				}), marginBottom(act, 8));
			}
			for (final String[] a : actions) {
				box.addView(actionCard(act, th, a[0], a[1], () -> {
					sh.dismiss();
					host.sendToAi(a[2], true);
				}), marginBottom(act, 8));
			}
		} else if (tab == TAB_PLAN) {
			final EditText goalIn = input(act, th, "Describe a multi-file feature (e.g. Add dark mode toggle + persist in prefs)", "");
			goalIn.setMinLines(2);
			box.addView(label(act, th, "Feature Goal"), marginBottom(act, 4));
			box.addView(goalIn, marginBottom(act, 10));

			final String[] defaultSteps = {
					"Inspect existing architecture and entry files",
					"Design data model / helper class cleanly",
					"Wire UI controls with Liquid Glass styling",
					"Add input validation & error handling",
					"Write unit tests for the new logic"
			};
			final ArrayList<CheckBox> checks = new ArrayList<CheckBox>();
			box.addView(label(act, th, "Execution Checklist (toggle steps to include)"), marginBottom(act, 4));
			for (String st : defaultSteps) {
				CheckBox cb = new CheckBox(act);
				cb.setText(st);
				cb.setChecked(true);
				cb.setTextColor(th.fg);
				cb.setTextSize(13);
				checks.add(cb);
				box.addView(cb);
			}

			TextView go = primaryBtn(act, th, "Run Multi-File Plan with Diff Review");
			go.setOnClickListener(v -> {
				String goal = goalIn.getText().toString().trim();
				if (goal.isEmpty()) {
					Toast.makeText(act, "Describe what you want to build first", Toast.LENGTH_SHORT).show();
					return;
				}
				StringBuilder p = new StringBuilder();
				p.append("Multi-file implementation plan for ").append(project != null ? project.getName() : "this project").append(":\n");
				p.append("Goal: ").append(goal).append("\n");
				if (fileName != null && !fileName.isEmpty()) p.append("Starting file: ").append(fileName).append("\n");
				p.append("\nSteps to execute carefully (use unified diffs for edits):\n");
				int num = 1;
				for (CheckBox cb : checks) {
					if (cb.isChecked()) p.append(num++).append(". ").append(cb.getText()).append("\n");
				}
				sh.dismiss();
				host.sendToAi(p.toString(), true);
			});
			box.addView(go, marginTop(act, 12));
		} else {
			// Live Regex Tester
			box.addView(label(act, th, "Live Regex Tester"), marginBottom(act, 4));
			final EditText patIn = input(act, th, "Regex pattern (e.g. \\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Z]{2,}\\b)", "\\b\\w+@\\w+\\.\\w+\\b");
			final EditText sampleIn = input(act, th, "Sample text to test against", "Contact julian@pocketide.dev or support@example.com");
			sampleIn.setMinLines(2);
			final TextView status = new TextView(act);
			status.setTextSize(12);
			status.setTypeface(Typeface.DEFAULT_BOLD);
			final TextView preview = new TextView(act);
			preview.setTextSize(12.5f);
			preview.setTypeface(Typeface.MONOSPACE);
			preview.setTextColor(th.fg);
			preview.setPadding(dp(act, 10), dp(act, 8), dp(act, 10), dp(act, 8));
			preview.setBackground(boxBg(act, th, th.bg, 10, th.border));

			Runnable eval = () -> {
				String pat = patIn.getText().toString();
				String txt = sampleIn.getText().toString();
				RegexReport rep = testRegex(pat, txt);
				if (!rep.valid) {
					status.setTextColor(th.error);
					status.setText("Invalid regex: " + rep.error);
					preview.setText(txt);
				} else {
					status.setTextColor(rep.matchCount > 0 ? 0xFF4ADE80 : th.muted);
					status.setText(rep.summary);
					SpannableString sp = new SpannableString(txt);
					for (int[] r : rep.ranges) {
						sp.setSpan(new BackgroundColorSpan(Color.argb(120, 255, 165, 0)), r[0], r[1], Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
					}
					preview.setText(sp);
				}
			};
			TextWatcher tw = new TextWatcher() {
				@Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
				@Override public void onTextChanged(CharSequence s, int a, int b, int c) { eval.run(); }
				@Override public void afterTextChanged(Editable e) {}
			};
			patIn.addTextChangedListener(tw);
			sampleIn.addTextChangedListener(tw);
			box.addView(patIn, marginBottom(act, 6));
			box.addView(sampleIn, marginBottom(act, 6));
			box.addView(status, marginBottom(act, 4));
			box.addView(preview, marginBottom(act, 8));
			eval.run();

			TextView askRegex = actionCard(act, th, "Ask AI to generate a regex", "Describe what you want to match and get a ready pattern", () -> {
				String sample = sampleIn.getText().toString().trim();
				sh.dismiss();
				host.sendToAi("Write a clean regex pattern for Java/Kotlin that matches this pattern (explain each token briefly):\nSample text: " + sample, false);
			});
			box.addView(askRegex, marginBottom(act, 14));

			// AI Snippet Generator
			box.addView(label(act, th, "Quick Snippet Creator"), marginBottom(act, 4));
			final EditText trigIn = input(act, th, "Trigger (e.g. logd, toast, btn)", "");
			final EditText descIn = input(act, th, "Description (e.g. Debug log statement)", "");
			final EditText bodyIn = input(act, th, "Snippet body (use $0 for cursor)", "");
			bodyIn.setMinLines(2);
			box.addView(trigIn, marginBottom(act, 6));
			box.addView(descIn, marginBottom(act, 6));
			box.addView(bodyIn, marginBottom(act, 8));

			LinearLayout row = new LinearLayout(act);
			TextView saveBtn = primaryBtn(act, th, "Save Snippet");
			saveBtn.setOnClickListener(v -> {
				String trig = trigIn.getText().toString().trim();
				String body = bodyIn.getText().toString();
				if (trig.isEmpty() || body.trim().isEmpty()) {
					Toast.makeText(act, "Enter trigger and snippet body", Toast.LENGTH_SHORT).show();
					return;
				}
				String lid = (langId == null || langId.isEmpty()) ? "all" : langId;
				SnippetStore.upsert(act, new SnippetStore.UserSnippet(
						"ai_" + System.currentTimeMillis(), lid, trig, descIn.getText().toString().trim(), body));
				Toast.makeText(act, "Saved snippet '" + trig + "' for " + lid, Toast.LENGTH_SHORT).show();
				trigIn.setText("");
				descIn.setText("");
				bodyIn.setText("");
			});
			TextView mgrBtn = chip(act, th, "Manage All", false);
			mgrBtn.setOnClickListener(v -> {
				sh.dismiss();
				host.openSnippetsManager(langId == null ? "all" : langId);
			});
			row.addView(saveBtn, new LinearLayout.LayoutParams(0, -2, 1f));
			LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
			mlp.leftMargin = dp(act, 8);
			row.addView(mgrBtn, mlp);
			box.addView(row, marginBottom(act, 8));

			box.addView(actionCard(act, th, "Ask AI to write a snippet", "Generate reusable boilerplate for " + safe(langId), () -> {
				String d = descIn.getText().toString().trim();
				sh.dismiss();
				host.sendToAi("Generate a reusable " + safe(langId) + " code snippet using $0 for the cursor position"
						+ (d.isEmpty() ? "." : " for: " + d), false);
			}), marginBottom(act, 6));
		}
	}

	private static void renderActions(Activity act, VTheme th, Sheet sh, String fileName, String langId, String code, boolean hasSel, Host host) {}
	private static void renderTaskPlan(Activity act, VTheme th, Sheet sh, File project, String fileName, Host host) {}
	private static void renderTools(Activity act, VTheme th, Sheet sh, String langId, Host host) {}

	static RegexReport testRegex(String pattern, String input) {
		if (pattern == null || pattern.isEmpty()) {
			return new RegexReport(true, 0, "", new ArrayList<int[]>(), "Enter a pattern above");
		}
		try {
			Pattern p = Pattern.compile(pattern, Pattern.CASE_INSENSITIVE);
			Matcher m = p.matcher(input == null ? "" : input);
			ArrayList<int[]> ranges = new ArrayList<int[]>();
			while (m.find() && ranges.size() < 100) {
				if (m.end() > m.start()) ranges.add(new int[]{m.start(), m.end()});
				else break;
			}
			int n = ranges.size();
			String sum = n == 0 ? "0 matches found" : n + (n == 1 ? " match found" : " matches found");
			return new RegexReport(true, n, "", ranges, sum);
		} catch (Exception e) {
			return new RegexReport(false, 0, e.getMessage() == null ? "Syntax error" : e.getMessage(), new ArrayList<int[]>(), "");
		}
	}

	private static String safe(String s) {
		return s == null || s.trim().isEmpty() ? "code" : s;
	}

	private static String trimCode(String s) {
		if (s == null) return "";
		return s.length() > 3200 ? s.substring(0, 3200) + "\n// ...truncated" : s;
	}

	private static TextView label(Activity act, VTheme th, String text) {
		TextView v = new TextView(act);
		v.setText(text);
		v.setTextSize(12);
		v.setTypeface(Typeface.DEFAULT_BOLD);
		v.setTextColor(th.accent);
		return v;
	}

	private static EditText input(Activity act, VTheme th, String hint, String value) {
		EditText e = new EditText(act);
		e.setHint(hint);
		e.setText(value);
		e.setTextColor(th.fg);
		e.setHintTextColor(th.muted);
		e.setTextSize(13);
		e.setPadding(dp(act, 12), dp(act, 10), dp(act, 12), dp(act, 10));
		e.setBackground(boxBg(act, th, th.surface, 12, th.border));
		return e;
	}

	private static TextView primaryBtn(Activity act, VTheme th, String text) {
		TextView v = new TextView(act);
		v.setText(text);
		v.setTextColor(th.onAccent);
		v.setTextSize(13.5f);
		v.setTypeface(Typeface.DEFAULT_BOLD);
		v.setGravity(Gravity.CENTER);
		v.setMinHeight(dp(act, 48));
		v.setPadding(dp(act, 14), dp(act, 10), dp(act, 14), dp(act, 10));
		GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
				new int[]{VTheme.blend(th.accent, 0xFFFFFFFF, 0.2f), th.accent});
		g.setCornerRadius(dp(act, 14));
		v.setBackground(g);
		return v;
	}

	private static TextView actionCard(Activity act, VTheme th, String title, String sub, Runnable onClick) {
		TextView v = new TextView(act);
		v.setText(title + "\n" + sub);
		v.setTextColor(th.fg);
		v.setTextSize(13);
		v.setPadding(dp(act, 14), dp(act, 12), dp(act, 14), dp(act, 12));
		v.setMinHeight(dp(act, 48));
		v.setBackground(boxBg(act, th, th.surface, 14, th.border));
		v.setOnClickListener(x -> onClick.run());
		return v;
	}

	private static TextView chip(Activity act, VTheme th, String text, boolean on) {
		TextView t = new TextView(act);
		t.setText(text);
		t.setTextSize(12);
		t.setGravity(Gravity.CENTER);
		t.setMinHeight(dp(act, 40));
		t.setPadding(dp(act, 14), dp(act, 8), dp(act, 14), dp(act, 8));
		styleChip(act, th, t, on);
		return t;
	}

	private static void styleChip(Activity act, VTheme th, TextView t, boolean on) {
		t.setTextColor(on ? th.onAccent : th.fg);
		t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
		t.setBackground(boxBg(act, th, on ? th.accent : th.surface, 16, on ? 0 : th.border));
	}

	private static GradientDrawable boxBg(Activity act, VTheme th, int fill, int radDp, int stroke) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(dp(act, radDp));
		if (stroke != 0) g.setStroke(Math.max(1, dp(act, 1)), stroke);
		return g;
	}

	private static LinearLayout.LayoutParams marginBottom(Activity act, int bDp) {
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
		lp.bottomMargin = dp(act, bDp);
		return lp;
	}

	private static LinearLayout.LayoutParams marginTop(Activity act, int tDp) {
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
		lp.topMargin = dp(act, tDp);
		return lp;
	}

	private static int dp(Activity act, int v) {
		return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f);
	}
}
