package com.pockide.environment;

/**
 * Deterministic, zero-dependency smart formatter for Java, Kotlin, and XML.
 * Preserves string literals, comments, CDATA, and attribute formatting while normalizing indentation
 * and collapsing excessive blank lines.
 */
final class CodeFormatter {
	private CodeFormatter() {}

	static boolean supports(Lang lang) {
		return lang == Lang.JAVA || lang == Lang.KOTLIN || lang == Lang.XML || lang == Lang.HTML;
	}

	static String format(String text, Lang lang, int indentSize) {
		if (text == null || text.length() == 0) return text;
		String unit = repeat(' ', Math.max(2, Math.min(8, indentSize)));
		if (lang == Lang.XML || lang == Lang.HTML) {
			return formatXml(text, unit);
		}
		if (lang == Lang.JAVA || lang == Lang.KOTLIN) {
			return formatBraceLang(text, unit);
		}
		return text;
	}

	private static String formatBraceLang(String text, String unit) {
		String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
		StringBuilder out = new StringBuilder(text.length() + 64);
		int depth = 0;
		int blankRun = 0;
		boolean inBlock = false;
		boolean parenCont = false;

		for (int i = 0; i < lines.length; i++) {
			String raw = lines[i];
			String trim = raw.trim();

			if (trim.length() == 0) {
				blankRun++;
				if (blankRun <= 1 && out.length() > 0 && i < lines.length - 1) {
					out.append('\n');
				}
				continue;
			}
			blankRun = 0;

			if (inBlock) {
				// Keep block comment alignment readable (indent '*' lines by +1 space)
				if (trim.startsWith("*")) {
					appendIndent(out, unit, depth);
					out.append(' ').append(trim).append('\n');
				} else {
					out.append(rtrim(raw)).append('\n');
				}
				if (trim.contains("*/")) inBlock = false;
				continue;
			}

			int leadingCloses = countLeadingCloses(trim);
			int lineDepth = Math.max(0, depth - leadingCloses);
			if (parenCont && !trim.startsWith("}") && !trim.startsWith(")")) {
				lineDepth++;
			}

			appendIndent(out, unit, lineDepth);
			out.append(trim).append('\n');

			if (trim.startsWith("/*") && !trim.contains("*/")) {
				inBlock = true;
				continue;
			}
			if (!trim.startsWith("//")) {
				int delta = braceDelta(trim);
				depth = Math.max(0, depth + delta);
				// Gentle continuation indent when line starts a chained call / open paren
				int pDelta = parenDelta(trim);
				if (pDelta > 0) parenCont = true;
				else if (pDelta < 0 || trim.endsWith(";") || trim.endsWith("{") || trim.endsWith("}")) parenCont = false;
			}
		}

		// Ensure single trailing newline if original had one (or clean trim)
		String res = out.toString();
		while (res.endsWith("\n\n")) res = res.substring(0, res.length() - 1);
		return res;
	}

	private static String formatXml(String text, String unit) {
		String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
		StringBuilder out = new StringBuilder(text.length() + 64);
		int depth = 0;
		int blankRun = 0;
		boolean inComment = false;
		boolean inOpenTag = false;

		for (int i = 0; i < lines.length; i++) {
			String trim = lines[i].trim();
			if (trim.length() == 0) {
				blankRun++;
				if (blankRun <= 1 && out.length() > 0 && i < lines.length - 1) out.append('\n');
				continue;
			}
			blankRun = 0;

			if (inComment) {
				appendIndent(out, unit, depth);
				out.append(trim).append('\n');
				if (trim.contains("-->")) inComment = false;
				continue;
			}

			if (trim.startsWith("<!--")) {
				appendIndent(out, unit, depth);
				out.append(trim).append('\n');
				if (!trim.contains("-->")) inComment = true;
				continue;
			}

			if (trim.startsWith("<?")) {
				out.append(trim).append('\n');
				continue;
			}

			if (inOpenTag) {
				// Attribute continuation lines inside multi-line XML tags
				appendIndent(out, unit, depth + 1);
				out.append(trim).append('\n');
				if (trim.endsWith("/>")) {
					inOpenTag = false;
				} else if (trim.endsWith(">")) {
					inOpenTag = false;
					if (!containsInlineClose(trim)) depth++;
				}
				continue;
			}

			boolean isClose = trim.startsWith("</");
			if (isClose) {
				depth = Math.max(0, depth - 1);
			}
			appendIndent(out, unit, depth);
			out.append(trim).append('\n');

			if (!isClose && trim.startsWith("<")) {
				if (trim.endsWith("/>")) {
					// self-closing on same line: depth unchanged
				} else if (trim.contains(">")) {
					if (!containsInlineClose(trim)) depth++;
				} else {
					inOpenTag = true;
				}
			}
		}

		String res = out.toString();
		while (res.endsWith("\n\n")) res = res.substring(0, res.length() - 1);
		return res;
	}

	private static boolean containsInlineClose(String line) {
		return line.contains("</") || line.endsWith("/>");
	}

	private static int countLeadingCloses(String trim) {
		int n = 0;
		for (int i = 0; i < trim.length(); i++) {
			char c = trim.charAt(i);
			if (c == '}' || c == ']') n++;
			else if (c != ' ' && c != '\t') break;
		}
		return n;
	}

	private static int braceDelta(String line) {
		int d = 0;
		char q = 0;
		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if (q != 0) {
				if (c == '\\') i++;
				else if (c == q) q = 0;
			} else if (c == '"' || c == '\'') {
				q = c;
			} else if (c == '/' && i + 1 < line.length() && line.charAt(i + 1) == '/') {
				break;
			} else if (c == '{') {
				d++;
			} else if (c == '}') {
				d--;
			}
		}
		return d;
	}

	private static int parenDelta(String line) {
		int d = 0;
		char q = 0;
		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if (q != 0) {
				if (c == '\\') i++;
				else if (c == q) q = 0;
			} else if (c == '"' || c == '\'') {
				q = c;
			} else if (c == '/' && i + 1 < line.length() && line.charAt(i + 1) == '/') {
				break;
			} else if (c == '(') {
				d++;
			} else if (c == ')') {
				d--;
			}
		}
		return d;
	}

	private static void appendIndent(StringBuilder sb, String unit, int depth) {
		for (int i = 0; i < depth; i++) sb.append(unit);
	}

	private static String rtrim(String s) {
		int end = s.length();
		while (end > 0 && Character.isWhitespace(s.charAt(end - 1))) end--;
		return s.substring(0, end);
	}

	private static String repeat(char c, int n) {
		char[] a = new char[n];
		java.util.Arrays.fill(a, c);
		return new String(a);
	}
}
