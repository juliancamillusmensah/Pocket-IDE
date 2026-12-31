package com.pockide.environment;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decodes Android, Java, and Kotlin stack traces and compiler locations into clickable frames
 * so users can jump straight to the failing project file and line from Logcat or pasted crashes.
 */
final class CrashDecoder {
	static final class Frame {
		final String symbol;
		final String fileName;
		final int line;
		final String raw;

		Frame(String symbol, String fileName, int line, String raw) {
			this.symbol = symbol == null ? "" : symbol;
			this.fileName = fileName == null ? "" : fileName;
			this.line = line;
			this.raw = raw == null ? "" : raw;
		}

		boolean hasLocation() {
			return !fileName.isEmpty() && line > 0;
		}

		String label() {
			return fileName + ":" + line;
		}
	}

	static final class Decoded {
		final String exception;
		final String summary;
		final List<Frame> frames = new ArrayList<Frame>();
		final String plainHint;

		Decoded(String exception, String summary, String plainHint) {
			this.exception = exception == null ? "" : exception;
			this.summary = summary == null ? "" : summary;
			this.plainHint = plainHint == null ? "" : plainHint;
		}
	}

	private static final Pattern STACK_FRAME = Pattern.compile(
			"at\\s+([A-Za-z0-9_.$<>]+)\\(([A-Za-z0-9_.\\-]+\\.(?:kt|java)):(\\d+)\\)");
	private static final Pattern DIRECT_LOC = Pattern.compile(
			"(?:^|[\\s(\\[/])([A-Za-z0-9_.\\-]+\\.(?:kt|java|xml)):(\\d+)");
	private static final Pattern CAUSED_BY = Pattern.compile(
			"^(?:Caused by:\\s*|FATAL EXCEPTION:\\s*)?([A-Za-z0-9_.$]+(?:Exception|Error|Throwable))(?::\\s*(.*))?$");

	private CrashDecoder() {}

	static Decoded decode(String rawText) {
		if (rawText == null || rawText.trim().isEmpty()) {
			return new Decoded("", "", "");
		}
		String exc = "";
		String sum = "";
		ArrayList<Frame> frames = new ArrayList<Frame>();

		String[] lines = rawText.split("\\r?\\n");
		for (String line : lines) {
			String t = line.trim();
			if (t.isEmpty()) continue;

			Matcher sm = STACK_FRAME.matcher(t);
			if (sm.find()) {
				frames.add(new Frame(sm.group(1), sm.group(2), safeInt(sm.group(3)), t));
				continue;
			}

			Matcher cm = CAUSED_BY.matcher(t);
			if (cm.find()) {
				exc = simpleName(cm.group(1));
				sum = cm.group(2) == null ? "" : cm.group(2).trim();
				continue;
			}

			Matcher dm = DIRECT_LOC.matcher(t);
			if (dm.find() && frames.size() < 24) {
				frames.add(new Frame("", dm.group(1), safeInt(dm.group(2)), t));
			}
		}

		// Prefer the most specific "Caused by" exception, or fall back to first line on fatal traces
		if (exc.isEmpty() && !frames.isEmpty()) {
			for (String line : lines) {
				String t = line.trim();
				if (t.contains("Exception") || t.contains("Error")) {
					exc = trim(t, 64);
					break;
				}
			}
		}

		Decoded d = new Decoded(exc, sum, hintFor(exc, sum, rawText));
		d.frames.addAll(frames);
		return d;
	}

	/** Finds the best matching Frame inside a single log message (or null if none). */
	static Frame firstFrame(String text) {
		Decoded d = decode(text);
		for (Frame f : d.frames) {
			if (f.hasLocation() && !isFrameworkSymbol(f.symbol)) return f;
		}
		return d.frames.isEmpty() ? null : d.frames.get(0);
	}

	static boolean isFrameworkSymbol(String symbol) {
		if (symbol == null || symbol.isEmpty()) return false;
		return symbol.startsWith("android.")
				|| symbol.startsWith("androidx.")
				|| symbol.startsWith("java.")
				|| symbol.startsWith("javax.")
				|| symbol.startsWith("kotlin.")
				|| symbol.startsWith("kotlinx.")
				|| symbol.startsWith("com.android.internal.")
				|| symbol.startsWith("dalvik.");
	}

	/** Searches a project folder recursively for a file whose name matches {@code fileName}. */
	static File findProjectFile(File projectDir, String fileName) {
		if (projectDir == null || !projectDir.isDirectory() || fileName == null || fileName.isEmpty()) return null;
		String want = fileName.trim();
		int slash = Math.max(want.lastIndexOf('/'), want.lastIndexOf('\\'));
		if (slash >= 0 && slash + 1 < want.length()) want = want.substring(slash + 1);
		return searchFile(projectDir, want, 0);
	}

	private static File searchFile(File dir, String wantName, int depth) {
		if (depth > 8 || dir == null || !dir.isDirectory()) return null;
		String n = dir.getName();
		if (".git".equals(n) || "build".equals(n) || ".gradle".equals(n) || "node_modules".equals(n)) return null;
		File[] fs = dir.listFiles();
		if (fs == null) return null;
		for (File f : fs) {
			if (f.isFile() && f.getName().equalsIgnoreCase(wantName)) return f;
		}
		for (File f : fs) {
			if (f.isDirectory()) {
				File found = searchFile(f, wantName, depth + 1);
				if (found != null) return found;
			}
		}
		return null;
	}

	static String hintFor(String exc, String msg, String raw) {
		String s = (exc + " " + msg + " " + (raw == null ? "" : raw)).toLowerCase(Locale.ROOT);
		if (s.contains("nullpointerexception") || s.contains("kotlinnullpointerexception")) {
			return "A variable or view reference was null. Check safe calls (?.), null checks, or view IDs.";
		}
		if (s.contains("classcastexception")) {
			return "Incompatible type cast. Verify the view/object class before casting.";
		}
		if (s.contains("indexoutofboundsexception") || s.contains("arrayindexoutofbounds")) {
			return "List or array index is out of range. Guard with indices check or getOrNull().";
		}
		if (s.contains("activitynotfoundexception")) {
			return "Target Activity is missing from AndroidManifest.xml or misspelled in the Intent.";
		}
		if (s.contains("outofmemoryerror")) {
			return "App or compiler exceeded available heap memory. Close background apps or switch to Cloud Build.";
		}
		if (s.contains("securityexception")) {
			return "Missing Android permission in AndroidManifest.xml or runtime permission request.";
		}
		if (s.contains("networkonmainthread")) {
			return "Network request ran on the UI thread. Move it to a background thread or coroutine.";
		}
		if (s.contains("resources$notfoundexception")) {
			return "Referenced drawable, layout, or string resource ID does not exist.";
		}
		if (s.contains("illegalstateexception")) {
			return "Component was accessed in an invalid lifecycle state (e.g. detached Fragment or closed view).";
		}
		if (s.contains("noclassdeffounderror") || s.contains("classnotfoundexception")) {
			return "Required library class was not packaged. Check dependencies and rebuild cleanly.";
		}
		return "";
	}

	private static String simpleName(String cls) {
		if (cls == null) return "";
		int dot = cls.lastIndexOf('.');
		return dot >= 0 && dot + 1 < cls.length() ? cls.substring(dot + 1) : cls;
	}

	private static String trim(String s, int max) {
		return s.length() > max ? s.substring(0, max - 1) + "…" : s;
	}

	private static int safeInt(String s) {
		try {
			return Integer.parseInt(s);
		} catch (Exception e) {
			return 0;
		}
	}
}
