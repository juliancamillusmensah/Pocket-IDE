package com.pockide.environment;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/** Liquid Glass bottom sheet for the shared IDE Console and live process Logcat viewer. */
final class ConsoleSheetUi {
	private static final int MODE_CONSOLE = 0, MODE_LOGCAT = 1;
	private static final int COLOR_INFO = 0xFF38BDF8;

	interface AiCallback {
		void askAi(String prompt);
	}

	private final Activity act;
	private final VTheme th;
	private final ExecutorService io;
	private final AiCallback ai;
	private final Handler main = new Handler(Looper.getMainLooper());

	private Sheet sheet;
	private LinearLayout listBox;
	private TextView statusTxt;
	private TextView[] modeChips, levelChips;
	private TextView autoChip;

	private int mode = MODE_LOGCAT;
	private char minLevel = 'A'; // A=All, D, I, W, E
	private String filter = "";
	private boolean autoRefresh = true;
	private boolean closed;
	private ArrayList<ConsoleLog.Entry> latest = new ArrayList<ConsoleLog.Entry>();

	private final Runnable tick = new Runnable() {
		@Override
		public void run() {
			if (closed || !autoRefresh) return;
			load();
			main.postDelayed(this, 2000);
		}
	};

	private ConsoleSheetUi(Activity act, VTheme th, ExecutorService io, AiCallback ai) {
		this.act = act;
		this.th = th;
		this.io = io;
		this.ai = ai;
	}

	static void show(Activity act, VTheme th, ExecutorService io) {
		show(act, th, io, null);
	}

	static void show(Activity act, VTheme th, ExecutorService io, AiCallback ai) {
		new ConsoleSheetUi(act, th, io, ai).open();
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
		t.setPadding(dp(11), dp(6), dp(11), dp(6));
		t.setBackground(box(on ? th.accent : th.surface, 10, on ? 0 : th.border));
		t.setOnClickListener(l);
		return t;
	}

	private void toast(String m) {
		Toast.makeText(act, m, Toast.LENGTH_SHORT).show();
	}

	private void open() {
		sheet = new Sheet(act, th).title("Console & Logcat", "IDE output, preview logs, and live app logcat");
		sheet.onClose(() -> {
			closed = true;
			main.removeCallbacks(tick);
		});

		// Mode + quick actions row
		LinearLayout top = new LinearLayout(act);
		top.setGravity(Gravity.CENTER_VERTICAL);
		modeChips = new TextView[2];
		String[] modes = {"Console", "Logcat"};
		for (int i = 0; i < 2; i++) {
			final int idx = i;
			TextView c = chip(modes[i], mode == i, v -> {
				mode = idx;
				styleChips();
				load();
			});
			modeChips[i] = c;
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(6);
			top.addView(c, lp);
		}
		top.addView(new View(act), new LinearLayout.LayoutParams(0, 1, 1f));
		autoChip = chip("Live", autoRefresh, v -> {
			autoRefresh = !autoRefresh;
			styleChips();
			main.removeCallbacks(tick);
			if (autoRefresh) main.postDelayed(tick, 2000);
		});
		top.addView(autoChip);
		TextView refreshBtn = chip("↻", false, v -> load());
		LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
		rlp.leftMargin = dp(6);
		top.addView(refreshBtn, rlp);
		TextView clearBtn = chip("Clear", false, v -> {
			if (mode == MODE_CONSOLE) {
				ConsoleLog.clearConsole();
				load();
			} else {
				io.execute(() -> {
					ConsoleLog.clearLogcat();
					main.post(this::load);
				});
			}
			toast("Cleared");
		});
		LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
		clp.leftMargin = dp(6);
		top.addView(clearBtn, clp);
		sheet.add(top, 2);

		// Search input
		EditText search = new EditText(act);
		search.setHint("Filter by tag or text…");
		search.setHintTextColor(th.muted);
		search.setTextColor(th.fg);
		search.setTextSize(13);
		search.setSingleLine(true);
		search.setBackground(box(th.surface, 12, th.border));
		search.setPadding(dp(12), dp(9), dp(12), dp(9));
		search.addTextChangedListener(new TextWatcher() {
			public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
			public void onTextChanged(CharSequence s, int a, int b, int c) {
				filter = s.toString().trim().toLowerCase(Locale.ROOT);
				render();
			}
			public void afterTextChanged(Editable e) {}
		});
		sheet.add(search, 8);

		// Level filter chips + Copy/Share
		HorizontalScrollView hsv = new HorizontalScrollView(act);
		hsv.setHorizontalScrollBarEnabled(false);
		LinearLayout lvlRow = new LinearLayout(act);
		lvlRow.setGravity(Gravity.CENTER_VERTICAL);
		char[] lvls = {'A', 'D', 'I', 'W', 'E'};
		String[] labels = {"All", "Debug", "Info", "Warn", "Error"};
		levelChips = new TextView[lvls.length];
		for (int i = 0; i < lvls.length; i++) {
			final char lv = lvls[i];
			TextView c = chip(labels[i], minLevel == lv, v -> {
				minLevel = lv;
				styleChips();
				render();
			});
			levelChips[i] = c;
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(6);
			lvlRow.addView(c, lp);
		}
		lvlRow.addView(chip("Copy", false, v -> copyAll()));
		TextView share = chip("Share", false, v -> shareAll());
		LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
		slp.leftMargin = dp(6);
		lvlRow.addView(share, slp);
		if (ai != null) {
			TextView askAi = chip("Ask AI", true, v -> sendToAi());
			LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-2, -2);
			alp.leftMargin = dp(6);
			lvlRow.addView(askAi, alp);
		}
		hsv.addView(lvlRow);
		sheet.add(hsv, 8);

		statusTxt = tv("", 11, th.muted, false);
		statusTxt.setPadding(dp(2), dp(8), dp(2), dp(4));
		sheet.add(statusTxt, 0);

		listBox = new LinearLayout(act);
		listBox.setOrientation(LinearLayout.VERTICAL);
		listBox.setPadding(dp(8), dp(8), dp(8), dp(8));
		listBox.setBackground(box(th.bg, 14, th.border));
		sheet.add(listBox, 4);

		sheet.done("Close");
		sheet.show();
		load();
		if (autoRefresh) main.postDelayed(tick, 2000);
	}

	private void styleChips() {
		for (int i = 0; i < modeChips.length; i++) {
			boolean on = i == mode;
			modeChips[i].setTextColor(on ? th.onAccent : th.fg);
			modeChips[i].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
			modeChips[i].setBackground(box(on ? th.accent : th.surface, 10, on ? 0 : th.border));
		}
		char[] lvls = {'A', 'D', 'I', 'W', 'E'};
		for (int i = 0; i < levelChips.length; i++) {
			boolean on = minLevel == lvls[i];
			levelChips[i].setTextColor(on ? th.onAccent : th.fg);
			levelChips[i].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
			levelChips[i].setBackground(box(on ? th.accent : th.surface, 10, on ? 0 : th.border));
		}
		autoChip.setTextColor(autoRefresh ? th.onAccent : th.fg);
		autoChip.setTypeface(autoRefresh ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
		autoChip.setBackground(box(autoRefresh ? th.accent : th.surface, 10, autoRefresh ? 0 : th.border));
	}

	private void load() {
		final int m = mode;
		io.execute(() -> {
			ArrayList<ConsoleLog.Entry> entries = m == MODE_CONSOLE ? ConsoleLog.snapshotConsole() : ConsoleLog.readLogcat(300);
			main.post(() -> {
				if (closed) return;
				latest = entries;
				render();
			});
		});
	}

	private void render() {
		if (closed || listBox == null) return;
		listBox.removeAllViews();
		int shown = 0;
		for (int i = latest.size() - 1; i >= 0 && shown < 160; i--) {
			ConsoleLog.Entry e = latest.get(i);
			if (!ConsoleLog.matchesLevel(e.level, minLevel)) continue;
			if (filter.length() > 0) {
				String hay = (e.tag + " " + e.msg).toLowerCase(Locale.ROOT);
				if (!hay.contains(filter)) continue;
			}
			shown++;
			listBox.addView(rowView(e));
		}
		statusTxt.setText(shown + " shown · " + (mode == MODE_CONSOLE ? "Console buffer" : "Process logcat") + (autoRefresh ? " · live" : ""));
		if (shown == 0) {
			TextView empty = tv(mode == MODE_CONSOLE
					? "No console output yet. Web preview logs, build events, and VCS messages appear here."
					: "No matching logcat lines.", 12, th.muted, false);
			empty.setPadding(dp(8), dp(14), dp(8), dp(14));
			listBox.addView(empty);
		}
	}

	private View rowView(ConsoleLog.Entry e) {
		LinearLayout row = new LinearLayout(act);
		row.setOrientation(LinearLayout.VERTICAL);
		row.setPadding(dp(8), dp(6), dp(8), dp(6));

		int color = levelColor(e.level);
		LinearLayout head = new LinearLayout(act);
		head.setGravity(Gravity.CENTER_VERTICAL);
		TextView badge = tv(String.valueOf(e.level), 10, color, true);
		badge.setPadding(dp(5), dp(1), dp(5), dp(1));
		badge.setBackground(box(alpha(color, 0x24), 4, 0));
		head.addView(badge);

		TextView meta = tv("  " + e.tag + (e.time.length() > 0 ? "  ·  " + e.time : ""), 11, th.muted, false);
		meta.setTypeface(Typeface.MONOSPACE);
		head.addView(meta);
		row.addView(head);

		TextView msg = tv(e.msg, 12, e.level == 'E' || e.level == 'F' ? th.error : e.level == 'W' ? th.warn : th.fg, false);
		msg.setTypeface(Typeface.MONOSPACE);
		msg.setMaxLines(4);
		msg.setPadding(0, dp(2), 0, 0);
		row.addView(msg);

		View div = new View(act);
		div.setBackgroundColor(th.border);
		LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, 1);
		dl.topMargin = dp(6);
		row.addView(div, dl);

		row.setOnClickListener(v -> {
			Sheet ds = new Sheet(act, th).title(e.tag, e.level + "  ·  " + e.time);
			TextView full = tv(e.msg, 12, th.fg, false);
			full.setTypeface(Typeface.MONOSPACE);
			full.setTextIsSelectable(true);
			full.setPadding(dp(12), dp(12), dp(12), dp(12));
			full.setBackground(box(th.bg, 12, th.border));
			ds.add(full, 4).buttons("Close", "Copy", () -> {
				copyText(e.formatted());
				return true;
			}).show();
		});
		return row;
	}

	private int levelColor(char lv) {
		if (lv == 'E' || lv == 'F') return th.error;
		if (lv == 'W') return th.warn;
		if (lv == 'I') return COLOR_INFO;
		return th.muted;
	}

	private String collectText() {
		StringBuilder sb = new StringBuilder();
		for (ConsoleLog.Entry e : latest) {
			if (!ConsoleLog.matchesLevel(e.level, minLevel)) continue;
			if (filter.length() > 0 && !(e.tag + " " + e.msg).toLowerCase(Locale.ROOT).contains(filter)) continue;
			sb.append(e.formatted()).append('\n');
		}
		return sb.toString();
	}

	private void copyText(String text) {
		ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
		if (cm != null) {
			cm.setPrimaryClip(ClipData.newPlainText("PocketSyntax Log", text));
			toast("Copied to clipboard");
		}
	}

	private void copyAll() {
		String t = collectText();
		if (t.length() == 0) {
			toast("Nothing to copy");
			return;
		}
		copyText(t);
	}

	private void shareAll() {
		String t = collectText();
		if (t.length() == 0) {
			toast("Nothing to share");
			return;
		}
		Intent i = new Intent(Intent.ACTION_SEND);
		i.setType("text/plain");
		i.putExtra(Intent.EXTRA_TEXT, t);
		act.startActivity(Intent.createChooser(i, "Share logs"));
	}

	private void sendToAi() {
		if (ai == null) return;
		String prompt = formatAiPrompt(latest, mode == MODE_CONSOLE ? "IDE Console" : "Logcat", minLevel, filter);
		if (prompt == null) {
			toast("No log lines to send");
			return;
		}
		sheet.dismiss();
		ai.askAi(prompt);
	}

	/** Formats matching errors/warnings (or recent lines) into a concise prompt for the AI Coding Agent. */
	static String formatAiPrompt(List<ConsoleLog.Entry> entries, String sourceLabel, char minLevel, String filter) {
		if (entries == null || entries.isEmpty()) return null;
		StringBuilder errs = new StringBuilder();
		StringBuilder fallback = new StringBuilder();
		int errCount = 0;
		for (int i = Math.max(0, entries.size() - 120); i < entries.size(); i++) {
			ConsoleLog.Entry e = entries.get(i);
			if (!ConsoleLog.matchesLevel(e.level, minLevel)) continue;
			if (filter != null && filter.length() > 0 && !(e.tag + " " + e.msg).toLowerCase(Locale.ROOT).contains(filter)) continue;
			String line = e.formatted();
			if (e.level == 'E' || e.level == 'F' || e.level == 'W') {
				if (errs.length() < 3200) {
					errs.append(line).append('\n');
					errCount++;
				}
			}
			if (fallback.length() < 2800) {
				fallback.append(line).append('\n');
			}
		}
		String body = errCount > 0 ? errs.toString() : fallback.toString();
		if (body.trim().length() == 0) return null;
		return "Investigate and fix these " + (errCount > 0 ? "errors/warnings" : "logs") + " from " + sourceLabel + ". Inspect the relevant files and apply minimal fixes.\n\n```\n" + body.trim() + "\n```";
	}
}
