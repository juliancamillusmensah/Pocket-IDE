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

/** Obsidian Precision bottom sheet for the shared IDE Console, live Logcat viewer, and Crash Decoder. */
final class ConsoleSheetUi {
	private static final int MODE_CONSOLE = 0, MODE_LOGCAT = 1;
	private static final int COLOR_INFO = 0xFF60A5FA;

	interface AiCallback {
		void askAi(String prompt);
	}

	interface JumpCallback {
		void onJump(String fileName, int line1Based);
	}

	private final Activity act;
	private final VTheme th;
	private final ExecutorService io;
	private final AiCallback ai;
	private final JumpCallback jump;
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

	private ConsoleSheetUi(Activity act, VTheme th, ExecutorService io, AiCallback ai, JumpCallback jump) {
		this.act = act;
		this.th = th;
		this.io = io;
		this.ai = ai;
		this.jump = jump;
	}

	static void show(Activity act, VTheme th, ExecutorService io) {
		show(act, th, io, null, null);
	}

	static void show(Activity act, VTheme th, ExecutorService io, AiCallback ai) {
		show(act, th, io, ai, null);
	}

	static void show(Activity act, VTheme th, ExecutorService io, AiCallback ai, JumpCallback jump) {
		new ConsoleSheetUi(act, th, io, ai, jump).open();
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
		TextView decodeBtn = chip("Decode", false, v -> openCrashDecoderSheet(""));
		LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, -2);
		dlp.leftMargin = dp(6);
		top.addView(decodeBtn, dlp);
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

		final CrashDecoder.Frame frame = (e.level == 'E' || e.level == 'F' || e.level == 'W')
				? CrashDecoder.firstFrame(e.msg) : null;
		if (frame != null && frame.hasLocation()) {
			LinearLayout jRow = new LinearLayout(act);
			jRow.setPadding(0, dp(5), 0, 0);
			TextView jChip = tv("Jump → " + frame.label(), 11, th.accent, true);
			jChip.setPadding(dp(9), dp(4), dp(9), dp(4));
			jChip.setBackground(box(alpha(th.accent, 0x22), 8, alpha(th.accent, 0x55)));
			jChip.setOnClickListener(v -> {
				if (jump != null) {
					sheet.dismiss();
					jump.onJump(frame.fileName, frame.line);
				} else {
					openCrashDecoderSheet(e.msg);
				}
			});
			jRow.addView(jChip);
			row.addView(jRow);
		}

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
			ds.add(full, 4);
			if (frame != null && frame.hasLocation()) {
				ds.action(Ic.CODE, "Decode stacktrace", "Inspect frames & jump to source line", false,
						() -> openCrashDecoderSheet(e.msg));
			}
			ds.buttons("Close", "Copy", () -> {
				copyText(e.formatted());
				return true;
			}).show();
		});
		return row;
	}

	private void openCrashDecoderSheet(String initial) {
		final Sheet ds = new Sheet(act, th).title("Crash Decoder", "Paste a stacktrace to decode & jump to line");
		final EditText input = new EditText(act);
		input.setHint("Paste FATAL EXCEPTION / stack trace here…");
		input.setHintTextColor(th.muted);
		input.setTextColor(th.fg);
		input.setTextSize(12);
		input.setTypeface(Typeface.MONOSPACE);
		input.setMinLines(4);
		input.setMaxLines(7);
		input.setGravity(Gravity.TOP | Gravity.START);
		input.setBackground(box(th.bg, 12, th.border));
		input.setPadding(dp(12), dp(10), dp(12), dp(10));
		if (initial != null && !initial.isEmpty()) input.setText(initial);
		ds.add(input, 4);

		final LinearLayout outBox = new LinearLayout(act);
		outBox.setOrientation(LinearLayout.VERTICAL);
		ds.add(outBox, 8);

		final Runnable decodeNow = () -> {
			outBox.removeAllViews();
			CrashDecoder.Decoded d = CrashDecoder.decode(input.getText().toString());
			if (d.exception.isEmpty() && d.frames.isEmpty()) {
				TextView e = tv("No stacktrace frames detected yet. Paste an Android/Kotlin/Java crash log above.", 12, th.muted, false);
				e.setPadding(dp(4), dp(6), dp(4), dp(6));
				outBox.addView(e);
				return;
			}
			LinearLayout summary = new LinearLayout(act);
			summary.setOrientation(LinearLayout.VERTICAL);
			summary.setPadding(dp(12), dp(10), dp(12), dp(10));
			summary.setBackground(box(th.surface, 12, th.border));
			if (!d.exception.isEmpty()) {
				summary.addView(tv(d.exception + (d.summary.isEmpty() ? "" : ": " + d.summary), 13, th.error, true));
			}
			if (!d.plainHint.isEmpty()) {
				TextView h = tv(d.plainHint, 12, th.fg, false);
				h.setPadding(0, dp(4), 0, 0);
				summary.addView(h);
			}
			outBox.addView(summary, new LinearLayout.LayoutParams(-1, -2));

			int maxFrames = Math.min(d.frames.size(), 12);
			for (int i = 0; i < maxFrames; i++) {
				final CrashDecoder.Frame f = d.frames.get(i);
				boolean appFrame = !CrashDecoder.isFrameworkSymbol(f.symbol);
				LinearLayout fr = new LinearLayout(act);
				fr.setGravity(Gravity.CENTER_VERTICAL);
				fr.setMinimumHeight(dp(48));
				fr.setPadding(dp(10), dp(8), dp(10), dp(8));
				fr.setBackground(box(appFrame ? alpha(th.accent, 0x16) : th.surface, 10, appFrame ? alpha(th.accent, 0x55) : th.border));
				LinearLayout mid = new LinearLayout(act);
				mid.setOrientation(LinearLayout.VERTICAL);
				mid.addView(tv(f.label(), 13, appFrame ? th.accent : th.fg, appFrame));
				if (!f.symbol.isEmpty()) {
					TextView sym = tv(f.symbol, 10, th.muted, false);
					sym.setTypeface(Typeface.MONOSPACE);
					mid.addView(sym);
				}
				fr.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
				if (jump != null && f.hasLocation()) {
					TextView go = tv("Open", 12, appFrame ? th.accent : th.muted, true);
					go.setPadding(dp(10), dp(6), dp(6), dp(6));
					fr.addView(go);
					fr.setOnClickListener(v -> {
						ds.dismiss();
						if (sheet != null) sheet.dismiss();
						jump.onJump(f.fileName, f.line);
					});
				}
				LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
				flp.topMargin = dp(6);
				outBox.addView(fr, flp);
			}
		};

		TextView btn = chip("Decode Stacktrace", true, v -> decodeNow.run());
		btn.setGravity(Gravity.CENTER);
		btn.setMinimumHeight(dp(48));
		ds.add(btn, 6);
		if (initial != null && !initial.isEmpty()) decodeNow.run();
		ds.done("Close").show();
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
			cm.setPrimaryClip(ClipData.newPlainText("Pocket IDE Log", text));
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
