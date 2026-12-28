package com.pockide.environment;

import org.json.JSONException;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lightweight diagnostics with severity levels and one-tap quick fixes. */
final class Diag {
	static final int SEV_ERROR = 0;
	static final int SEV_WARN = 1;

	static final class Issue {
		final int line, col, severity;
		final String msg;
		/** Optional quick-fix edit in character offsets [fixStart, fixEnd) -> fixText. */
		final String fixLabel;
		final int fixStart, fixEnd;
		final String fixText;

		Issue(int line, int col, String msg) {
			this(line, col, SEV_ERROR, msg, null, -1, -1, null);
		}

		Issue(int line, int col, int severity, String msg, String fixLabel, int fixStart, int fixEnd, String fixText) {
			this.line = line;
			this.col = col;
			this.severity = severity;
			this.msg = msg;
			this.fixLabel = fixLabel;
			this.fixStart = fixStart;
			this.fixEnd = fixEnd;
			this.fixText = fixText;
		}

		boolean hasFix() {
			return fixLabel != null && fixStart >= 0 && fixEnd >= fixStart && fixText != null;
		}

		boolean isWarning() {
			return severity == SEV_WARN;
		}
	}

	private static final Set<String> VOID = new HashSet<String>(Arrays.asList(
			"area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr", "!doctype", "?xml"));
	private static final Set<String> OPTIONAL_CLOSE = new HashSet<String>(Arrays.asList(
			"p", "li", "dt", "dd", "tr", "td", "th", "option", "thead", "tbody", "tfoot", "body", "head", "html"));

	private static final Pattern TRAILING_COMMA = Pattern.compile(",(\\s*[}\\]])");
	private static final Pattern JAVA_STR_EQ = Pattern.compile("([A-Za-z_][A-Za-z0-9_.]*)\\s*(==|!=)\\s*(\"[^\"\\\\]*(?:\\\\.[^\"\\\\]*)*\")");
	private static final Pattern JAVA_SIMPLE_STMT = Pattern.compile("^\\s*(package\\s+[\\w.]+|import\\s+(?:static\\s+)?[\\w.*]+|return(?:\\s+[^;{}]+)?|break|continue|throw\\s+[^;{}]+)\\s*$");

	private static final Pattern KT_NEW = Pattern.compile("\\bnew\\s+([A-Z][A-Za-z0-9_<>]*)\\s*\\(");
	private static final Pattern KT_SYS_OUT = Pattern.compile("\\bSystem\\.out\\.println\\s*\\(");
	private static final Pattern KT_STATIC = Pattern.compile("^\\s*(?:public\\s+|private\\s+|protected\\s+|internal\\s+)?static\\s+");
	private static final Pattern KT_VAL_DECL = Pattern.compile("^\\s*(?:private\\s+|protected\\s+|public\\s+|internal\\s+)?val\\s+([a-z_][A-Za-z0-9_]*)\\b\\s*(?::[^=]+)?=");
	private static final Pattern KT_ASSIGN = Pattern.compile("^\\s*([a-z_][A-Za-z0-9_]*)\\s*=(?!=)");
	private static final Pattern KT_EMPTY_CATCH = Pattern.compile("\\bcatch\\s*\\([^)]*\\)\\s*\\{\\s*\\}");
	private static final Pattern KT_NON_NULL = Pattern.compile("[A-Za-z0-9_\\)\\]]!!");

	private Diag() {}

	static ArrayList<Issue> check(final String text, Lang lang) {
		final ArrayList<Issue> out = new ArrayList<Issue>();
		if (text.length() == 0 || text.length() > 1500000) return out;
		if (lang == Lang.JSON) {
			jsonCheck(text, out);
			return out;
		}
		if (lang.markup) {
			tagCheck(text, lang, out);
			return out;
		}
		if (lang.quotes.length() == 0 && lang.line == null && lang.bs == null) return out;
		if (lang.indent) return out;

		final char[] oc = new char[2048];
		final int[] op = new int[2048];
		final int[] sp = {0};
		Highlighter h = new Highlighter(lang);
		h.highlight(text, 0, text.length(), new Highlighter.Sink() {
			@Override
			public void token(int s, int e, int type) {
				if (type < Tok.BR0) return;
				char c = text.charAt(s);
				if (c == '(' || c == '[' || c == '{') {
					if (sp[0] < oc.length) {
						oc[sp[0]] = c;
						op[sp[0]] = s;
						sp[0]++;
					}
				} else if (sp[0] == 0) {
					add(out, text, s, SEV_ERROR, "Unexpected '" + c + "'",
							"Remove '" + c + "'", s, s + 1, "");
				} else {
					char o = oc[sp[0] - 1];
					char want = o == '(' ? ')' : o == '[' ? ']' : '}';
					if (c != want) {
						add(out, text, s, SEV_ERROR, "Expected '" + want + "' but found '" + c + "'",
								"Replace with '" + want + "'", s, s + 1, String.valueOf(want));
					} else {
						sp[0]--;
					}
				}
			}
		});
		for (int i = 0; i < sp[0]; i++) {
			char o = oc[i];
			char want = o == '(' ? ')' : o == '[' ? ']' : '}';
			int insertAt = o == '{' ? text.length() : lineEnd(text, op[i]);
			String ins = o == '{' ? (text.endsWith("\n") ? "}\n" : "\n}\n") : String.valueOf(want);
			add(out, text, op[i], SEV_ERROR, "Unclosed '" + o + "'",
					"Insert '" + want + "'", insertAt, insertAt, ins);
		}

		if (lang == Lang.JAVA && out.size() < 50) {
			javaHints(text, out);
		} else if (lang == Lang.KOTLIN && out.size() < 50) {
			kotlinHints(text, out);
		}
		return out;
	}

	/** Applies one issue's quick fix to the source text. Returns null if the fix is invalid or out of bounds. */
	static String applyFix(String text, Issue is) {
		if (is == null || !is.hasFix()) return null;
		if (is.fixStart > text.length() || is.fixEnd > text.length()) return null;
		return text.substring(0, is.fixStart) + is.fixText + text.substring(is.fixEnd);
	}

	/** Applies all non-overlapping quick fixes from bottom to top so offsets stay valid. */
	static String applyAllFixes(String text, ArrayList<Issue> issues) {
		ArrayList<Issue> fixable = new ArrayList<Issue>();
		for (Issue is : issues) if (is.hasFix() && is.fixStart <= text.length() && is.fixEnd <= text.length()) fixable.add(is);
		if (fixable.isEmpty()) return null;
		// sort descending by start offset, then descending by end offset
		fixable.sort((a, b) -> {
			int d = Integer.compare(b.fixStart, a.fixStart);
			return d != 0 ? d : Integer.compare(b.fixEnd, a.fixEnd);
		});
		StringBuilder sb = new StringBuilder(text);
		int lastStart = Integer.MAX_VALUE;
		int applied = 0;
		for (Issue is : fixable) {
			if (is.fixEnd > lastStart) continue; // skip overlapping edits
			sb.replace(is.fixStart, is.fixEnd, is.fixText);
			lastStart = is.fixStart;
			applied++;
		}
		return applied > 0 ? sb.toString() : null;
	}

	private static int lineEnd(String text, int off) {
		int nl = text.indexOf('\n', off);
		return nl < 0 ? text.length() : nl;
	}

	private static void add(ArrayList<Issue> out, String text, int off, int sev, String msg,
							String fixLabel, int fixStart, int fixEnd, String fixText) {
		if (out.size() >= 50) return;
		int line = 0, ls = 0;
		for (int i = 0; i < off && i < text.length(); i++) {
			if (text.charAt(i) == '\n') {
				line++;
				ls = i + 1;
			}
		}
		out.add(new Issue(line, Math.max(0, off - ls), sev, msg, fixLabel, fixStart, fixEnd, fixText));
	}

	private static void javaHints(String text, ArrayList<Issue> out) {
		int pos = 0;
		boolean inBlock = false;
		while (pos < text.length() && out.size() < 50) {
			int nl = text.indexOf('\n', pos);
			int end = nl < 0 ? text.length() : nl;
			String line = text.substring(pos, end);
			String trim = line.trim();

			if (inBlock) {
				int cl = line.indexOf("*/");
				if (cl >= 0) inBlock = false;
				pos = end + 1;
				continue;
			}
			if (trim.startsWith("/*")) {
				if (!trim.contains("*/")) inBlock = true;
				pos = end + 1;
				continue;
			}
			if (trim.startsWith("//") || trim.startsWith("*") || trim.startsWith("@") || trim.length() == 0) {
				pos = end + 1;
				continue;
			}

			// Strip trailing inline comment for heuristic checks
			String code = stripInlineComment(line);
			String cTrim = code.trim();

			// Missing semicolon on unambiguous Java statements
			if (cTrim.length() > 0 && JAVA_SIMPLE_STMT.matcher(code).matches()) {
				int insertAt = pos + code.replaceAll("\\s+$", "").length();
				add(out, text, Math.max(pos, insertAt - 1), SEV_WARN, "Missing semicolon ';'",
						"Add ';'", insertAt, insertAt, ";");
			}

			// String literal comparison with == or !=
			Matcher eq = JAVA_STR_EQ.matcher(code);
			while (eq.find() && out.size() < 50) {
				String lhs = eq.group(1);
				String op = eq.group(2);
				String lit = eq.group(3);
				if ("null".equals(lhs) || "this".equals(lhs)) continue;
				int mStart = pos + eq.start();
				int mEnd = pos + eq.end();
				String repl = ("!=".equals(op) ? "!" : "") + lit + ".equals(" + lhs + ")";
				add(out, text, mStart, SEV_WARN, "Use .equals() to compare Strings instead of '" + op + "'",
						"Use .equals()", mStart, mEnd, repl);
			}

			pos = end + 1;
		}
	}

	private static void kotlinHints(String text, ArrayList<Issue> out) {
		int pos = 0;
		boolean inBlock = false;
		// Track local val declarations for lightweight reassignment warnings.
		java.util.HashMap<String, Integer> valOffsets = new java.util.HashMap<String, Integer>();
		java.util.HashSet<String> reportedVals = new java.util.HashSet<String>();
		while (pos < text.length() && out.size() < 50) {
			int nl = text.indexOf('\n', pos);
			int end = nl < 0 ? text.length() : nl;
			String line = text.substring(pos, end);
			String trim = line.trim();

			if (inBlock) {
				if (line.contains("*/")) inBlock = false;
				pos = end + 1;
				continue;
			}
			if (trim.startsWith("/*")) {
				if (!trim.contains("*/")) inBlock = true;
				pos = end + 1;
				continue;
			}
			if (trim.startsWith("//") || trim.startsWith("*") || trim.startsWith("@") || trim.length() == 0) {
				pos = end + 1;
				continue;
			}

			String code = stripInlineComment(line);
			String masked = maskStrings(code);
			String cTrim = code.trim();

			// 1. Unnecessary trailing semicolon (when line only has one statement)
			int trimmedEnd = code.replaceAll("\\s+$", "").length();
			if (trimmedEnd > 1 && code.charAt(trimmedEnd - 1) == ';' && masked.indexOf(';') == trimmedEnd - 1) {
				int semiOff = pos + trimmedEnd - 1;
				add(out, text, semiOff, SEV_WARN, "Unnecessary semicolon ';' in Kotlin",
						"Remove ';'", semiOff, semiOff + 1, "");
			}

			// 2. Java-style 'new ClassName('
			Matcher nm = KT_NEW.matcher(masked);
			while (nm.find() && out.size() < 50) {
				int mStart = pos + nm.start();
				int newEnd = mStart + 4;
				add(out, text, mStart, SEV_ERROR, "Kotlin does not use 'new' to construct objects",
						"Remove 'new '", mStart, newEnd, "");
			}

			// 3. System.out.println( -> println(
			Matcher sm = KT_SYS_OUT.matcher(masked);
			while (sm.find() && out.size() < 50) {
				int mStart = pos + sm.start();
				add(out, text, mStart, SEV_WARN, "Use Kotlin's println() instead of System.out.println()",
						"Use println(", mStart, mStart + "System.out.".length(), "");
			}

			// 4. 'static' keyword (not valid in Kotlin)
			Matcher stm = KT_STATIC.matcher(masked);
			if (stm.find()) {
				add(out, text, pos + stm.start(), SEV_ERROR,
						"Kotlin does not have 'static'; use a companion object or const val", null, -1, -1, null);
			}

			// 5. Empty catch block
			Matcher cm = KT_EMPTY_CATCH.matcher(masked);
			if (cm.find()) {
				add(out, text, pos + cm.start(), SEV_WARN,
						"Empty catch block hides errors; log or handle the exception", null, -1, -1, null);
			}

			// 6. Non-null assertion '!!'
			Matcher nn = KT_NON_NULL.matcher(masked);
			while (nn.find() && out.size() < 50) {
				int bangOff = pos + nn.end() - 2;
				add(out, text, bangOff, SEV_WARN,
						"Avoid '!!' (can throw NullPointerException); prefer safe call '?.' or Elvis '?:'",
						null, -1, -1, null);
			}

			// 7. Reassigned 'val' quick fix (change val -> var on declaration)
			Matcher vd = KT_VAL_DECL.matcher(masked);
			if (vd.find()) {
				String varName = vd.group(1);
				int valIdx = code.indexOf("val ");
				if (valIdx >= 0 && !cTrim.startsWith("const ")) {
					valOffsets.put(varName, pos + valIdx);
				}
			} else {
				Matcher asg = KT_ASSIGN.matcher(masked);
				if (asg.find()) {
					String varName = asg.group(1);
					Integer declOff = valOffsets.get(varName);
					if (declOff != null && reportedVals.add(varName)) {
						add(out, text, pos + asg.start(1), SEV_ERROR,
								"Val '" + varName + "' cannot be reassigned; declare it as 'var'",
								"Change 'val' to 'var'", declOff, declOff + 3, "var");
					}
				}
			}

			pos = end + 1;
		}
	}

	/** Replaces contents inside string/char literals with spaces so regex checks never fire inside quotes. */
	private static String maskStrings(String line) {
		char[] ch = line.toCharArray();
		char q = 0;
		for (int i = 0; i < ch.length; i++) {
			char c = ch[i];
			if (q != 0) {
				if (c == '\\' && i + 1 < ch.length) {
					ch[i] = ' ';
					ch[++i] = ' ';
				} else if (c == q) {
					q = 0;
				} else {
					ch[i] = ' ';
				}
			} else if (c == '"' || c == '\'') {
				q = c;
			}
		}
		return new String(ch);
	}

	private static String stripInlineComment(String line) {
		char q = 0;
		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if (q != 0) {
				if (c == '\\') {
					i++;
				} else if (c == q) {
					q = 0;
				}
			} else if (c == '"' || c == '\'') {
				q = c;
			} else if (c == '/' && i + 1 < line.length() && line.charAt(i + 1) == '/') {
				return line.substring(0, i);
			}
		}
		return line;
	}

	private static void jsonCheck(String text, ArrayList<Issue> out) {
		// Detect trailing commas first for a super helpful quick fix
		Matcher tc = TRAILING_COMMA.matcher(text);
		while (tc.find() && out.size() < 20) {
			add(out, text, tc.start(), SEV_ERROR, "Trailing comma is not allowed in JSON",
					"Remove comma", tc.start(), tc.start() + 1, "");
		}
		try {
			JSONTokener tk = new JSONTokener(text);
			tk.nextValue();
			char c = tk.nextClean();
			if (c != 0) {
				add(out, text, Math.max(0, text.length() - 1), SEV_ERROR, "Unexpected data after JSON value",
						null, -1, -1, null);
			}
		} catch (JSONException e) {
			String m = String.valueOf(e.getMessage());
			int off = 0;
			int at = m.indexOf("at character ");
			if (at >= 0) {
				int j = at + 13, k = j;
				while (k < m.length() && Character.isDigit(m.charAt(k))) k++;
				try {
					off = Integer.parseInt(m.substring(j, k));
				} catch (Exception ignored) {
				}
			}
			int of = m.indexOf(" of ");
			if (of > 0) m = m.substring(0, of);
			add(out, text, Math.min(off, Math.max(0, text.length() - 1)), SEV_ERROR, m, null, -1, -1, null);
		} catch (Exception ignored) {
		}
	}

	private static void tagCheck(final String text, Lang lang, final ArrayList<Issue> out) {
		final boolean html = lang.html;
		final ArrayList<String> names = new ArrayList<String>();
		final ArrayList<Integer> offs = new ArrayList<Integer>();
		Highlighter h = new Highlighter(lang);
		h.emitBrackets = false;
		h.highlight(text, 0, text.length(), new Highlighter.Sink() {
			@Override
			public void token(int s, int e, int type) {
				if (type != Tok.TAG) return;
				boolean closing = text.charAt(s + 1) == '/';
				int ns = s + (closing ? 2 : 1);
				String name = text.substring(ns, e).toLowerCase();
				if (name.length() == 0) return;
				char f = text.charAt(ns);
				if (f == '!' || f == '?') return;
				if (html && VOID.contains(name)) return;
				if (!closing) {
					int k = e;
					char q = 0;
					while (k < text.length()) {
						char c = text.charAt(k);
						if (q != 0) {
							if (c == q) q = 0;
						} else if (c == '"' || c == '\'') q = c;
						else if (c == '>') break;
						k++;
					}
					if (k < text.length() && k > 0 && text.charAt(k - 1) == '/') return;
					names.add(name);
					offs.add(s);
					return;
				}
				int closeEnd = text.indexOf('>', e);
				int remEnd = closeEnd >= 0 ? closeEnd + 1 : e;
				int idx = names.size() - 1;
				while (idx >= 0 && !names.get(idx).equals(name)) idx--;
				if (idx < 0) {
					add(out, text, s, SEV_ERROR, "Unexpected closing tag </" + name + ">",
							"Remove </" + name + ">", s, remEnd, "");
					return;
				}
				for (int j = names.size() - 1; j > idx; j--) {
					String unclosed = names.get(j);
					if (!(html && OPTIONAL_CLOSE.contains(unclosed))) {
						add(out, text, offs.get(j), SEV_ERROR, "Unclosed <" + unclosed + ">",
								"Insert </" + unclosed + ">", s, s, "</" + unclosed + ">");
					}
					names.remove(j);
					offs.remove(j);
				}
				names.remove(idx);
				offs.remove(idx);
			}
		});
		for (int i = names.size() - 1; i >= 0; i--) {
			String unclosed = names.get(i);
			if (!(html && OPTIONAL_CLOSE.contains(unclosed))) {
				int at = text.length();
				String ins = (text.endsWith("\n") ? "" : "\n") + "</" + unclosed + ">\n";
				add(out, text, offs.get(i), SEV_ERROR, "Unclosed <" + unclosed + ">",
						"Close </" + unclosed + ">", at, at, ins);
			}
		}
	}
}
