package com.pockide.environment;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses ECJ, Kotlinc, aapt2, and D8 build logs into structured diagnostics with
 * plain-English explanations and builds focused prompts for Pocket IDE's AI auto-fix loop.
 */
final class BuildErrorFixer {
	static final class ParsedError {
		final String tool;
		final String file;
		final int line;
		final String message;
		final String hint;

		ParsedError(String tool, String file, int line, String message, String hint) {
			this.tool = tool;
			this.file = file == null ? "" : file;
			this.line = line;
			this.message = message == null ? "" : message;
			this.hint = hint == null ? "" : hint;
		}
	}

	private static final Pattern KOTLIN_ERR = Pattern.compile("(?:e:\\s*)?(?:file://)?([\\w./\\-]+\\.kt):(\\d+):(?:\\d+:)?\\s*(?:error:?\\s*)?(.+)", Pattern.CASE_INSENSITIVE);
	private static final Pattern JAVA_ERR = Pattern.compile("(?:ERROR\\s+in\\s+)?([\\w./\\-]+\\.java):(\\d+):\\s*(?:error:?\\s*)?(.+)", Pattern.CASE_INSENSITIVE);
	private static final Pattern AAPT_ERR = Pattern.compile("([\\w./\\-]+\\.xml):(\\d+):\\s*(?:error:?\\s*)?(.+)", Pattern.CASE_INSENSITIVE);
	private static final Pattern D8_ERR = Pattern.compile("(?:Error|ERROR)\\s*(?:in\\s+)?(.+?(?:D8|dex|desugar|Invoke-custom|MethodHandle|Static interface).+)", Pattern.CASE_INSENSITIVE);

	private BuildErrorFixer() {}

	static List<ParsedError> parse(String rawLog) {
		ArrayList<ParsedError> out = new ArrayList<ParsedError>();
		if (rawLog == null || rawLog.trim().isEmpty()) return out;
		String[] lines = rawLog.split("\n");
		for (String line : lines) {
			String trimmed = line.trim();
			if (trimmed.isEmpty() || out.size() >= 30) continue;

			Matcher mk = KOTLIN_ERR.matcher(trimmed);
			if (mk.find()) {
				String msg = mk.group(3).trim();
				out.add(new ParsedError("Kotlinc", mk.group(1), safeInt(mk.group(2)), msg, hintFor(msg)));
				continue;
			}
			Matcher mj = JAVA_ERR.matcher(trimmed);
			if (mj.find()) {
				String msg = mj.group(3).trim();
				out.add(new ParsedError("ECJ", mj.group(1), safeInt(mj.group(2)), msg, hintFor(msg)));
				continue;
			}
			Matcher ma = AAPT_ERR.matcher(trimmed);
			if (ma.find()) {
				String msg = ma.group(3).trim();
				out.add(new ParsedError("aapt2", ma.group(1), safeInt(ma.group(2)), msg, hintFor(msg)));
				continue;
			}
			Matcher md = D8_ERR.matcher(trimmed);
			if (md.find()) {
				String msg = md.group(1).trim();
				out.add(new ParsedError("D8", "", 0, msg, hintFor(msg)));
			}
		}
		return out;
	}

	static String hintFor(String message) {
		if (message == null) return "";
		String m = message.toLowerCase(Locale.ROOT);
		if (m.contains("unresolved reference") || m.contains("cannot find symbol") || m.contains("cannot be resolved")) {
			return "Missing import, typo in name, or dependency not added in build.gradle.";
		}
		if (m.contains("type mismatch") || m.contains("incompatible types")) {
			return "Check expected vs. actual variable/return type or add an explicit conversion.";
		}
		if (m.contains("not found") && m.contains("resource")) {
			return "Verify the XML resource name, spelling, and that the file is inside res/.";
		}
		if (m.contains("namespace") || m.contains("unbound prefix")) {
			return "Add xmlns:android=\"http://schemas.android.com/apk/res/android\" on the root XML tag.";
		}
		if (m.contains("duplicate class") || m.contains("multiple dex")) {
			return "Remove duplicate library dependencies or check for conflicting classes.";
		}
		if (m.contains("compose") && (m.contains("composable") || m.contains("plugin"))) {
			return "Enable kotlin-compose-compiler in Build Tools Manager and check @Composable annotations.";
		}
		if (m.contains("expected") && m.contains(";")) {
			return "Missing semicolon at the end of a Java statement.";
		}
		if (m.contains("minSdk") || m.contains("invoke-custom") || m.contains("desugar")) {
			return "Lower Java language level features or raise minSdkVersion in build.gradle.";
		}
		if (m.contains("non-null") || m.contains("nullable") || m.contains("nullability")) {
			return "Handle null safely using '?.', '?:', or a null check.";
		}
		return "Inspect the reported file and line for syntax, import, or API mismatch issues.";
	}

	static String buildAutoFixPrompt(String summary, String rawLog, List<ParsedError> parsed, int attempt) {
		StringBuilder sb = new StringBuilder();
		sb.append("Auto-fix loop (attempt ").append(Math.max(1, attempt)).append("): ");
		sb.append("The Android build failed. Follow these steps strictly:\n");
		sb.append("1. Read the failing file(s) around the reported line numbers.\n");
		sb.append("2. Apply minimal, accurate edits to fix every root cause (missing imports, types, XML attributes, Gradle deps).\n");
		sb.append("3. Summarize each file changed and why the error is resolved.\n\n");
		if (parsed != null && !parsed.isEmpty()) {
			sb.append("Parsed diagnostics:\n");
			int max = Math.min(parsed.size(), 12);
			for (int i = 0; i < max; i++) {
				ParsedError e = parsed.get(i);
				sb.append("- [").append(e.tool).append("] ");
				if (!e.file.isEmpty()) {
					sb.append(e.file);
					if (e.line > 0) sb.append(":").append(e.line);
					sb.append(" — ");
				}
				sb.append(e.message).append('\n');
				if (!e.hint.isEmpty()) sb.append("  Hint: ").append(e.hint).append('\n');
			}
		} else if (summary != null && !summary.trim().isEmpty()) {
			sb.append("Error summary:\n").append(summary.trim()).append('\n');
		}
		if (rawLog != null && !rawLog.trim().isEmpty()) {
			String[] ls = rawLog.split("\n");
			sb.append("\nRelevant log tail:\n");
			int start = Math.max(0, ls.length - 60);
			for (int i = start; i < ls.length; i++) sb.append(ls[i]).append('\n');
		}
		return sb.toString();
	}

	private static int safeInt(String s) {
		try {
			return Integer.parseInt(s);
		} catch (Exception e) {
			return 0;
		}
	}
}
