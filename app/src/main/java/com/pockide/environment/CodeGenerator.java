package com.pockide.environment;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java & Kotlin structural code generator:
 * extracts class names and fields, then generates constructors, getters/setters,
 * equals/hashCode, toString, and common Android/Java/Kotlin @Override stubs.
 */
final class CodeGenerator {
	static final class FieldInfo {
		final String name;
		final String type;
		final boolean isMutable;

		FieldInfo(String name, String type, boolean isMutable) {
			this.name = name;
			this.type = type;
			this.isMutable = isMutable;
		}
	}

	static final class OverrideTemplate {
		final String title;
		final String javaCode;
		final String kotlinCode;

		OverrideTemplate(String title, String javaCode, String kotlinCode) {
			this.title = title;
			this.javaCode = javaCode;
			this.kotlinCode = kotlinCode;
		}
	}

	static final OverrideTemplate[] OVERRIDES = {
			new OverrideTemplate("onCreate(Bundle)",
					"@Override\nprotected void onCreate(android.os.Bundle savedInstanceState) {\n    super.onCreate(savedInstanceState);\n}",
					"override fun onCreate(savedInstanceState: android.os.Bundle?) {\n    super.onCreate(savedInstanceState)\n}"),
			new OverrideTemplate("onResume() / onPause()",
					"@Override\nprotected void onResume() {\n    super.onResume();\n}\n\n@Override\nprotected void onPause() {\n    super.onPause();\n}",
					"override fun onResume() {\n    super.onResume()\n}\n\noverride fun onPause() {\n    super.onPause()\n}"),
			new OverrideTemplate("onDestroy()",
					"@Override\nprotected void onDestroy() {\n    super.onDestroy();\n}",
					"override fun onDestroy() {\n    super.onDestroy()\n}"),
			new OverrideTemplate("onClick(View)",
					"@Override\npublic void onClick(android.view.View v) {\n    // TODO: handle click\n}",
					"override fun onClick(v: android.view.View) {\n    // TODO: handle click\n}"),
			new OverrideTemplate("RecyclerView Adapter Overrides",
					"@Override\npublic int getItemCount() {\n    return items == null ? 0 : items.size();\n}",
					"override fun getItemCount(): Int = items.size")
	};

	private static final Pattern CLASS_PAT = Pattern.compile("\\b(?:class|record|data\\s+class)\\s+([A-Za-z_][A-Za-z0-9_]*)");
	private static final Pattern JAVA_FIELD_PAT = Pattern.compile(
			"^\\s*(?:private|public|protected)?\\s*(?!static\\b)(?:final\\s+)?([A-Za-z_][A-Za-z0-9_<>.\\[\\], ?]*?)\\s+([a-zA-Z_][A-Za-z0-9_]*)\\s*(?:=[^;]*)?;\\s*$");
	private static final Pattern KT_FIELD_PAT = Pattern.compile(
			"^\\s*(?:private|protected|internal|public)?\\s*(var|val)\\s+([a-zA-Z_][A-Za-z0-9_]*)\\s*(?::\\s*([A-Za-z0-9_<>.? ,]+?))?\\s*(?:=.*)?$");

	private CodeGenerator() {}

	static String extractPrimaryClassName(String source) {
		if (source == null) return "MyClass";
		Matcher m = CLASS_PAT.matcher(source);
		return m.find() ? m.group(1) : "MyClass";
	}

	static List<FieldInfo> extractFields(String source, Lang lang) {
		ArrayList<FieldInfo> out = new ArrayList<FieldInfo>();
		if (source == null || source.isEmpty()) return out;
		String[] lines = source.split("\n", -1);
		int depth = 0;
		for (String raw : lines) {
			String t = raw.trim();
			if (t.isEmpty() || t.startsWith("//") || t.startsWith("*") || t.startsWith("package ") || t.startsWith("import ")) {
				depth += braceDelta(t);
				continue;
			}
			if (depth == 1) {
				if (lang == Lang.KOTLIN) {
					Matcher m = KT_FIELD_PAT.matcher(raw);
					if (m.matches()) {
						boolean mut = "var".equals(m.group(1));
						String nm = m.group(2);
						String tp = m.group(3) != null ? m.group(3).trim() : "Any";
						out.add(new FieldInfo(nm, tp, mut));
					}
				} else {
					Matcher m = JAVA_FIELD_PAT.matcher(raw);
					if (m.matches()) {
						String tp = m.group(1).trim();
						String nm = m.group(2).trim();
						if (!"return".equals(tp) && !"throw".equals(tp) && !"new".equals(tp)) {
							boolean isFinal = raw.contains("final ");
							out.add(new FieldInfo(nm, tp, !isFinal));
						}
					}
				}
			}
			depth = Math.max(0, depth + braceDelta(t));
		}
		return out;
	}

	private static int braceDelta(String s) {
		int d = 0;
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '{') d++;
			else if (c == '}') d--;
		}
		return d;
	}

	static String generateConstructor(String className, List<FieldInfo> fields, Lang lang) {
		if (className == null || className.trim().isEmpty()) className = "MyClass";
		StringBuilder sb = new StringBuilder();
		if (lang == Lang.KOTLIN) {
			sb.append("constructor(");
			for (int i = 0; i < fields.size(); i++) {
				FieldInfo f = fields.get(i);
				if (i > 0) sb.append(", ");
				sb.append(f.name).append(": ").append(f.type);
			}
			sb.append(") {\n");
			for (FieldInfo f : fields) {
				sb.append("    this.").append(f.name).append(" = ").append(f.name).append("\n");
			}
			sb.append("}");
			return sb.toString();
		}
		sb.append("public ").append(className).append("(");
		for (int i = 0; i < fields.size(); i++) {
			FieldInfo f = fields.get(i);
			if (i > 0) sb.append(", ");
			sb.append(f.type).append(" ").append(f.name);
		}
		sb.append(") {\n");
		for (FieldInfo f : fields) {
			sb.append("    this.").append(f.name).append(" = ").append(f.name).append(";\n");
		}
		sb.append("}");
		return sb.toString();
	}

	static String generateGettersAndSetters(List<FieldInfo> fields, Lang lang, boolean setters) {
		StringBuilder sb = new StringBuilder();
		for (FieldInfo f : fields) {
			String cap = cap(f.name);
			if (lang == Lang.KOTLIN) {
				sb.append("fun get").append(cap).append("(): ").append(f.type).append(" = ").append(f.name).append("\n");
				if (setters && f.isMutable) {
					sb.append("fun set").append(cap).append("(value: ").append(f.type).append(") { this.").append(f.name).append(" = value }\n");
				}
			} else {
				String prefix = ("boolean".equals(f.type) && !f.name.startsWith("is")) ? "is" : "get";
				sb.append("public ").append(f.type).append(" ").append(prefix).append(cap).append("() {\n")
						.append("    return ").append(f.name).append(";\n}\n\n");
				if (setters && f.isMutable) {
					sb.append("public void set").append(cap).append("(").append(f.type).append(" ").append(f.name).append(") {\n")
							.append("    this.").append(f.name).append(" = ").append(f.name).append(";\n}\n\n");
				}
			}
		}
		return sb.toString().trim();
	}

	static String generateToString(String className, List<FieldInfo> fields, Lang lang) {
		if (className == null || className.trim().isEmpty()) className = "MyClass";
		StringBuilder sb = new StringBuilder();
		if (lang == Lang.KOTLIN) {
			sb.append("override fun toString(): String = \"").append(className).append("(");
			for (int i = 0; i < fields.size(); i++) {
				if (i > 0) sb.append(", ");
				sb.append(fields.get(i).name).append("=$").append(fields.get(i).name);
			}
			sb.append(")\"");
			return sb.toString();
		}
		sb.append("@Override\npublic String toString() {\n    return \"").append(className).append("{\" +\n");
		for (int i = 0; i < fields.size(); i++) {
			FieldInfo f = fields.get(i);
			sb.append("            \"").append(i > 0 ? ", " : "").append(f.name).append("=\" + ").append(f.name).append(" +\n");
		}
		sb.append("            '}';\n}");
		return sb.toString();
	}

	static String generateEqualsAndHashCode(String className, List<FieldInfo> fields, Lang lang) {
		if (className == null || className.trim().isEmpty()) className = "MyClass";
		StringBuilder sb = new StringBuilder();
		if (lang == Lang.KOTLIN) {
			sb.append("override fun equals(other: Any?): Boolean {\n")
					.append("    if (this === other) return true\n")
					.append("    if (other !is ").append(className).append(") return false\n");
			for (FieldInfo f : fields) {
				sb.append("    if (").append(f.name).append(" != other.").append(f.name).append(") return false\n");
			}
			sb.append("    return true\n}\n\noverride fun hashCode(): Int {\n");
			if (fields.isEmpty()) {
				sb.append("    return javaClass.hashCode()\n}");
			} else {
				sb.append("    var result = ").append(fields.get(0).name).append(".hashCode()\n");
				for (int i = 1; i < fields.size(); i++) {
					sb.append("    result = 31 * result + ").append(fields.get(i).name).append(".hashCode()\n");
				}
				sb.append("    return result\n}");
			}
			return sb.toString();
		}
		sb.append("@Override\npublic boolean equals(Object o) {\n")
				.append("    if (this == o) return true;\n")
				.append("    if (!(o instanceof ").append(className).append(")) return false;\n")
				.append("    ").append(className).append(" that = (").append(className).append(") o;\n")
				.append("    return ");
		if (fields.isEmpty()) {
			sb.append("true");
		} else {
			for (int i = 0; i < fields.size(); i++) {
				FieldInfo f = fields.get(i);
				if (i > 0) sb.append("\n            && ");
				if (isPrimitive(f.type)) {
					sb.append(f.name).append(" == that.").append(f.name);
				} else {
					sb.append("java.util.Objects.equals(").append(f.name).append(", that.").append(f.name).append(")");
				}
			}
		}
		sb.append(";\n}\n\n@Override\npublic int hashCode() {\n    return java.util.Objects.hash(");
		for (int i = 0; i < fields.size(); i++) {
			if (i > 0) sb.append(", ");
			sb.append(fields.get(i).name);
		}
		sb.append(");\n}");
		return sb.toString();
	}

	private static boolean isPrimitive(String type) {
		String t = type == null ? "" : type.trim();
		return "int".equals(t) || "long".equals(t) || "float".equals(t) || "double".equals(t)
				|| "boolean".equals(t) || "byte".equals(t) || "short".equals(t) || "char".equals(t);
	}

	private static String cap(String s) {
		if (s == null || s.isEmpty()) return "";
		return Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}
}
