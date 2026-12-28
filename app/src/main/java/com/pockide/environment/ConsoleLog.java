package com.pockide.environment;

import android.os.Process;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Shared IDE console buffer + live process logcat reader (no READ_LOGS permission required for own PID). */
final class ConsoleLog {
	static final class Entry {
		final String time;
		final char level; // V, D, I, W, E, F
		final String tag;
		final String msg;

		Entry(String time, char level, String tag, String msg) {
			this.time = time;
			this.level = level;
			this.tag = tag;
			this.msg = msg;
		}

		String formatted() {
			return time + " " + level + "/" + tag + ": " + msg;
		}
	}

	private static final int MAX_ENTRIES = 500;
	private static final ArrayList<Entry> console = new ArrayList<Entry>();
	private static final SimpleDateFormat TIME = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
	private static final Pattern LOGCAT_TIME = Pattern.compile("^\\d{2}-\\d{2}\\s+(\\d{2}:\\d{2}:\\d{2}\\.\\d{3})\\s+([VDIWEFA])/([^(:]+?)\\s*\\(\\s*\\d+\\):\\s?(.*)$");

	private ConsoleLog() {}

	static void add(char level, String tag, String msg) {
		if (msg == null || msg.length() == 0) return;
		char lv = Character.toUpperCase(level);
		if (lv != 'V' && lv != 'D' && lv != 'I' && lv != 'W' && lv != 'E' && lv != 'F') lv = 'I';
		synchronized (console) {
			console.add(new Entry(TIME.format(new Date()), lv, tag == null ? "IDE" : tag, msg));
			while (console.size() > MAX_ENTRIES) console.remove(0);
		}
	}

	static void info(String tag, String msg) {
		add('I', tag, msg);
	}

	static void warn(String tag, String msg) {
		add('W', tag, msg);
	}

	static void error(String tag, String msg) {
		add('E', tag, msg);
	}

	static void clearConsole() {
		synchronized (console) {
			console.clear();
		}
	}

	static ArrayList<Entry> snapshotConsole() {
		synchronized (console) {
			return new ArrayList<Entry>(console);
		}
	}

	/** Reads the latest logcat lines for this app's own PID. Safe to call off the UI thread. */
	static ArrayList<Entry> readLogcat(int maxLines) {
		ArrayList<Entry> out = new ArrayList<Entry>();
		java.lang.Process p = null;
		try {
			int pid = Process.myPid();
			String[] cmd = {"logcat", "-d", "-v", "time", "-t", String.valueOf(Math.max(50, Math.min(maxLines, 1000))), "--pid=" + pid};
			p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
			BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
			String line;
			while ((line = br.readLine()) != null) {
				if (line.startsWith("---------")) continue;
				Matcher m = LOGCAT_TIME.matcher(line);
				if (m.matches()) {
					out.add(new Entry(m.group(1), m.group(2).charAt(0), m.group(3).trim(), m.group(4)));
				} else if (!out.isEmpty()) {
					// Append continuation lines (stack traces) to the previous entry
					Entry prev = out.remove(out.size() - 1);
					out.add(new Entry(prev.time, prev.level, prev.tag, prev.msg + "\n" + line));
				} else {
					out.add(new Entry("", 'I', "logcat", line));
				}
			}
			br.close();
			p.waitFor();
		} catch (Throwable t) {
			out.add(new Entry(TIME.format(new Date()), 'W', "Logcat", "Could not read logcat: " + t.getMessage()));
		} finally {
			if (p != null) p.destroy();
		}
		return out;
	}

	static void clearLogcat() {
		java.lang.Process p = null;
		try {
			p = new ProcessBuilder("logcat", "-c").start();
			p.waitFor();
		} catch (Throwable ignored) {
		} finally {
			if (p != null) p.destroy();
		}
	}

	static boolean matchesLevel(char entryLevel, char minLevel) {
		if (minLevel == 'A') return true; // All
		return rank(entryLevel) >= rank(minLevel);
	}

	private static int rank(char lv) {
		switch (lv) {
			case 'V': return 0;
			case 'D': return 1;
			case 'I': return 2;
			case 'W': return 3;
			case 'E': return 4;
			case 'F': return 5;
			default: return 2;
		}
	}
}
