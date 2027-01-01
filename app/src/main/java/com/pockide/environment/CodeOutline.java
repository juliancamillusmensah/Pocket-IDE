package com.pockide.environment;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lightweight, zero-dependency code outline extractor for Java, Kotlin, XML, JS/TS, Python, and CSS.
 * Returns symbols with 1-based line numbers, kind badges, signatures, and approximate nesting depth.
 */
final class CodeOutline {
	static final int KIND_TYPE = 0;   // class, interface, object, enum
	static final int KIND_FUNC = 1;   // method, fun, function, def
	static final int KIND_FIELD = 2;  // val/var/field, xml @+id, css selector

	static final class Symbol {
		final String name;
		final String detail;
		final int kind;
		final int line;   // 1-based
		final int depth;

		Symbol(String name, String detail, int kind, int line, int depth) {
			this.name = name;
			this.detail = detail;
			this.kind = kind;
			this.line = line;
			this.depth = depth;
		}

		String badge() {
			switch (kind) {
				case KIND_TYPE: return "T";
				case KIND_FUNC: return "F";
				default: return "•";
			}
		}
	}

	private static final Pattern JAVA_TYPE = Pattern.compile(
			"^\\s*(?:@[\\w.]+(?:\\([^)]*\\))?\\s+)*(?:public|private|protected|static|final|abstract|sealed|non-sealed|\\s)*\\b(class|interface|enum|record)\\s+([A-Za-z_][A-Za-z0-9_]*)");
	private static final Pattern JAVA_METHOD = Pattern.compile(
			"^\\s*(?:public|private|protected|static|final|abstract|synchronized|native|default|\\s)+[A-Za-z0-9_<>\\[\\],.?]+\\s+([a-zA-Z_][A-Za-z0-9_]*)\\s*\\(([^)]*)\\)\\s*(?:throws\\s+[\\w.,\\s]+)?(?:\\{\\s*\\}?)?\\s*$");
	private static final Pattern JAVA_FIELD = Pattern.compile(
			"^\\s*(?:public|private|protected|static|final|volatile|transient|\\s)+(?:int|long|float|double|boolean|byte|short|char|String|[A-Z][A-Za-z0-9_<>]*)\\s+([a-zA-Z_][A-Za-z0-9_]*)\\s*(?:=|;)");

	private static final Pattern KT_TYPE = Pattern.compile(
			"^\\s*(?:public|private|protected|internal|abstract|open|final|data|sealed|enum|inner|annotation|value|\\s)*\\b(class|interface|object)\\s+([A-Za-z_][A-Za-z0-9_]*)");
	private static final Pattern KT_COMPANION = Pattern.compile("^\\s*companion\\s+object(?:\\s+([A-Za-z_][A-Za-z0-9_]*))?");
	private static final Pattern KT_FUN = Pattern.compile(
			"^\\s*(?:public|private|protected|internal|override|open|final|abstract|suspend|inline|operator|infix|tailrec|external|\\s)*\\bfun\\s+(?:<[^>]+>\\s*)?(?:[A-Za-z0-9_<>?]+\\.)?([A-Za-z_][A-Za-z0-9_]*)\\s*\\(([^)]*)\\)");
	private static final Pattern KT_PROP = Pattern.compile(
			"^\\s*(?:public|private|protected|internal|override|const|lateinit|open|final|\\s)*\\b(val|var)\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*(?::\\s*([^=]+?))?(?:=|$)");

	private static final Pattern JS_TYPE = Pattern.compile("^\\s*(?:export\\s+)?(?:default\\s+)?class\\s+([A-Za-z_$][A-Za-z0-9_$]*)");
	private static final Pattern JS_FUN = Pattern.compile("^\\s*(?:export\\s+)?(?:async\\s+)?function\\s+([A-Za-z_$][A-Za-z0-9_$]*)\\s*\\(([^)]*)\\)");
	private static final Pattern PY_TYPE = Pattern.compile("^\\s*class\\s+([A-Za-z_][A-Za-z0-9_]*)");
	private static final Pattern PY_FUN = Pattern.compile("^\\s*(?:async\\s+)?def\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\(([^)]*)\\)");
	private static final Pattern XML_ID = Pattern.compile("android:id\\s*=\\s*\"@\\+?id/([^\"]+)\"");
	private static final Pattern XML_TAG = Pattern.compile("^\\s*<([A-Za-z][A-Za-z0-9_.:-]*)\\b");
	private static final Pattern CSS_SEL = Pattern.compile("^\\s*([.#A-Za-z][^{},;]{0,60})\\s*\\{");

	private CodeOutline() {}

	static List<Symbol> extract(String text, Lang lang) {
		ArrayList<Symbol> out = new ArrayList<Symbol>();
		if (text == null || text.length() == 0) return out;
		if (lang == null) lang = Lang.PLAIN;

		String[] lines = text.split("\n", -1);
		if (lang.markup) {
			extractXml(lines, out);
			return out;
		}
		if (lang.css) {
			extractCss(lines, out);
			return out;
		}

		int braceDepth = 0;
		boolean inBlock = false;
		String lastTag = "";
		for (int i = 0; i < lines.length && out.size() < 400; i++) {
			String raw = lines[i];
			String trim = raw.trim();
			if (inBlock) {
				if (trim.contains("*/")) inBlock = false;
				continue;
			}
			if (trim.startsWith("/*")) {
				if (!trim.contains("*/")) inBlock = true;
				continue;
			}
			if (trim.startsWith("//") || trim.startsWith("#") || trim.startsWith("*") || trim.length() == 0) continue;

			int lineNo = i + 1;
			if (lang == Lang.KOTLIN) {
				Matcher ktComp = KT_COMPANION.matcher(raw);
				if (ktComp.find()) {
					String n = ktComp.group(1);
					out.add(new Symbol(n != null ? n : "companion object", "companion", KIND_TYPE, lineNo, braceDepth));
				} else {
					Matcher m;
					if ((m = KT_TYPE.matcher(raw)).find()) {
						out.add(new Symbol(m.group(2), m.group(1), KIND_TYPE, lineNo, braceDepth));
					} else if ((m = KT_FUN.matcher(raw)).find()) {
						out.add(new Symbol(m.group(1) + "(" + compact(m.group(2)) + ")", "fun", KIND_FUNC, lineNo, braceDepth));
					} else if ((m = KT_PROP.matcher(raw)).find()) {
						String type = m.group(3) != null ? m.group(3).trim() : m.group(1);
						out.add(new Symbol(m.group(2), type, KIND_FIELD, lineNo, braceDepth));
					}
				}
			} else if (lang == Lang.JAVA) {
				Matcher m;
				if ((m = JAVA_TYPE.matcher(raw)).find()) {
					out.add(new Symbol(m.group(2), m.group(1), KIND_TYPE, lineNo, braceDepth));
				} else if (!trim.startsWith("return ") && !trim.startsWith("if ") && !trim.startsWith("if(")
						&& !trim.startsWith("for ") && !trim.startsWith("for(")
						&& !trim.startsWith("while ") && !trim.startsWith("while(")
						&& !trim.startsWith("switch ") && !trim.startsWith("catch ")
						&& (m = JAVA_METHOD.matcher(raw)).find()) {
					out.add(new Symbol(m.group(1) + "(" + compact(m.group(2)) + ")", "method", KIND_FUNC, lineNo, braceDepth));
				} else if (braceDepth <= 2 && (m = JAVA_FIELD.matcher(raw)).find()) {
					out.add(new Symbol(m.group(1), "field", KIND_FIELD, lineNo, braceDepth));
				}
			} else if (lang == Lang.JS || lang == Lang.TS) {
				Matcher m;
				if ((m = JS_TYPE.matcher(raw)).find()) {
					out.add(new Symbol(m.group(1), "class", KIND_TYPE, lineNo, braceDepth));
				} else if ((m = JS_FUN.matcher(raw)).find()) {
					out.add(new Symbol(m.group(1) + "(" + compact(m.group(2)) + ")", "function", KIND_FUNC, lineNo, braceDepth));
				}
			} else if (lang == Lang.PY) {
				int indent = leadingSpaces(raw) / 4;
				Matcher m;
				if ((m = PY_TYPE.matcher(raw)).find()) {
					out.add(new Symbol(m.group(1), "class", KIND_TYPE, lineNo, indent));
				} else if ((m = PY_FUN.matcher(raw)).find()) {
					out.add(new Symbol(m.group(1) + "(" + compact(m.group(2)) + ")", "def", KIND_FUNC, lineNo, indent));
				}
			}
			braceDepth += countBraces(raw);
			if (braceDepth < 0) braceDepth = 0;
			lastTag = trim;
		}
		return out;
	}

	private static void extractXml(String[] lines, List<Symbol> out) {
		int depth = 0;
		String currentTag = "";
		for (int i = 0; i < lines.length && out.size() < 400; i++) {
			String raw = lines[i];
			String trim = raw.trim();
			if (trim.startsWith("<?") || trim.startsWith("<!--") || trim.length() == 0) continue;
			Matcher tm = XML_TAG.matcher(raw);
			if (tm.find()) {
				currentTag = tm.group(1);
				int dot = currentTag.lastIndexOf('.');
				String shortTag = dot >= 0 ? currentTag.substring(dot + 1) : currentTag;
				if (depth == 0 || trim.startsWith("<item") || trim.startsWith("<string ") || trim.startsWith("<color ") || trim.startsWith("<style ") || trim.startsWith("<activity") || trim.startsWith("<service")) {
					out.add(new Symbol(shortTag, depth == 0 ? "root" : "element", KIND_TYPE, i + 1, depth));
				}
			}
			Matcher idm = XML_ID.matcher(raw);
			if (idm.find()) {
				int dot = currentTag.lastIndexOf('.');
				String shortTag = dot >= 0 ? currentTag.substring(dot + 1) : currentTag;
				out.add(new Symbol("@id/" + idm.group(1), shortTag, KIND_FIELD, i + 1, Math.max(0, depth)));
			}
			if (trim.startsWith("</")) depth = Math.max(0, depth - 1);
			else if (tm.find() && !trim.endsWith("/>") && !trim.contains("</")) depth++;
		}
	}

	private static void extractCss(String[] lines, List<Symbol> out) {
		for (int i = 0; i < lines.length && out.size() < 400; i++) {
			Matcher m = CSS_SEL.matcher(lines[i]);
			if (m.find()) {
				String sel = m.group(1).trim();
				if (sel.length() > 0 && !sel.startsWith("/*")) {
					out.add(new Symbol(sel, "selector", KIND_FIELD, i + 1, 0));
				}
			}
		}
	}

	private static String compact(String params) {
		if (params == null) return "";
		String p = params.trim().replaceAll("\\s+", " ");
		return p.length() > 28 ? p.substring(0, 25) + "…" : p;
	}

	private static int countBraces(String line) {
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

	private static int leadingSpaces(String s) {
		int n = 0;
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == ' ') n++;
			else if (c == '\t') n += 4;
			else break;
		}
		return n;
	}
}
