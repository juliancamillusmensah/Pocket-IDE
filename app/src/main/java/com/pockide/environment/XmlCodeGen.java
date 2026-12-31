package com.pockide.environment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Generates clean Kotlin or Java {@code findViewById} bindings, Material/AndroidX imports,
 * and click-listener boilerplate from a designer {@link XmlDesigner.Node} tree.
 */
final class XmlCodeGen {
	private static final HashSet<String> KEYWORDS = new HashSet<String>(Arrays.asList(
			"abstract", "as", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
			"const", "continue", "default", "do", "double", "else", "enum", "extends", "false", "final",
			"finally", "float", "for", "fun", "goto", "if", "implements", "import", "in", "instanceof",
			"int", "interface", "is", "long", "native", "new", "null", "object", "package", "private",
			"protected", "public", "return", "short", "static", "strictfp", "super", "switch",
			"synchronized", "this", "throw", "throws", "transient", "true", "try", "val", "var",
			"void", "volatile", "when", "while"
	));

	static final class Binding {
		final XmlDesigner.Node node;
		final String xmlId;
		final String varName;
		final String fullTag;
		final String simpleType;

		Binding(XmlDesigner.Node node, String xmlId, String varName, String fullTag, String simpleType) {
			this.node = node;
			this.xmlId = xmlId;
			this.varName = varName;
			this.fullTag = fullTag;
			this.simpleType = simpleType;
		}
	}

	private XmlCodeGen() {}

	static String simpleType(String tag) {
		if (tag == null || tag.length() == 0) return "View";
		int dot = tag.lastIndexOf('.');
		String s = dot >= 0 ? tag.substring(dot + 1) : tag;
		return s.length() == 0 ? "View" : s;
	}

	static String extractXmlId(XmlDesigner.Node n) {
		if (n == null) return "";
		String raw = n.get("id", "").trim();
		int slash = raw.indexOf('/');
		if (slash >= 0) raw = raw.substring(slash + 1);
		return raw.trim();
	}

	static String toVarName(String xmlId, HashSet<String> used) {
		StringBuilder sb = new StringBuilder();
		boolean upperNext = false;
		for (int i = 0; i < xmlId.length(); i++) {
			char c = xmlId.charAt(i);
			if (c == '_' || c == '-' || c == '.') {
				if (sb.length() > 0) upperNext = true;
				continue;
			}
			if (sb.length() == 0) {
				if (!Character.isJavaIdentifierStart(c)) sb.append('v');
				sb.append(Character.toLowerCase(c));
			} else if (Character.isJavaIdentifierPart(c)) {
				sb.append(upperNext ? Character.toUpperCase(c) : c);
			}
			upperNext = false;
		}
		if (sb.length() == 0) sb.append("view");
		String base = sb.toString();
		if (KEYWORDS.contains(base)) base = base + "View";
		String candidate = base;
		int suffix = 2;
		while (used.contains(candidate)) {
			candidate = base + suffix++;
		}
		used.add(candidate);
		return candidate;
	}

	static List<Binding> collectBindings(XmlDesigner.Node root) {
		ArrayList<Binding> out = new ArrayList<Binding>();
		if (root == null) return out;
		HashSet<String> seenIds = new HashSet<String>();
		HashSet<String> usedVars = new HashSet<String>();
		walkBindings(root, out, seenIds, usedVars);
		return out;
	}

	private static void walkBindings(XmlDesigner.Node n, ArrayList<Binding> out, HashSet<String> seenIds, HashSet<String> usedVars) {
		String id = extractXmlId(n);
		if (id.length() > 0 && seenIds.add(id)) {
			out.add(new Binding(n, id, toVarName(id, usedVars), n.tag, simpleType(n.tag)));
		}
		for (XmlDesigner.Node k : n.kids) walkBindings(k, out, seenIds, usedVars);
	}

	static List<String> collectImports(List<Binding> bindings, boolean hasToast, boolean hasViewVis, boolean hasColor) {
		LinkedHashSet<String> imports = new LinkedHashSet<String>();
		if (hasViewVis) imports.add("android.view.View");
		if (hasToast) imports.add("android.widget.Toast");
		if (hasColor) imports.add("android.graphics.Color");
		for (Binding b : bindings) {
			if (b.fullTag.indexOf('.') >= 0) {
				imports.add(b.fullTag);
			} else if (isViewPackage(b.simpleType)) {
				imports.add("android.view." + b.simpleType);
			} else {
				imports.add("android.widget." + b.simpleType);
			}
		}
		return new ArrayList<String>(imports);
	}

	private static boolean isViewPackage(String simple) {
		return "View".equals(simple) || "ViewStub".equals(simple) || "SurfaceView".equals(simple) || "TextureView".equals(simple);
	}

	static String generate(XmlDesigner.Node root, boolean kotlin, String layoutName, boolean includeImports) {
		List<Binding> bindings = collectBindings(root);
		if (bindings.isEmpty()) return "";

		HashMap<String, Binding> byId = new HashMap<String, Binding>();
		for (Binding b : bindings) byId.put(b.xmlId, b);

		boolean hasToast = false, hasViewVis = false, hasColor = false;
		ArrayList<Binding> logicNodes = new ArrayList<Binding>();
		ArrayList<Binding> clickStubNodes = new ArrayList<Binding>();

		for (Binding b : bindings) {
			ArrayList<String[]> logic = readLogic(b.node);
			if (!logic.isEmpty()) {
				logicNodes.add(b);
				for (String[] row : logic) {
					int k = Integer.parseInt(row[0]);
					if (k == 0) hasToast = true;
					if (k == 3 || k == 4) hasViewVis = true;
					if (k == 5) hasColor = true;
				}
			} else if (isDefaultClickable(b.simpleType)) {
				clickStubNodes.add(b);
			}
		}
		if (!kotlin && (!logicNodes.isEmpty() || !clickStubNodes.isEmpty())) {
			hasViewVis = true; // View.OnClickListener uses View
		}

		StringBuilder sb = new StringBuilder();
		String title = (layoutName == null || layoutName.trim().length() == 0) ? "layout.xml" : layoutName.trim();
		sb.append("// ").append(title).append(kotlin ? " (Kotlin)" : " (Java)").append('\n');

		if (includeImports) {
			List<String> imps = collectImports(bindings, hasToast, hasViewVis, hasColor);
			if (!imps.isEmpty()) {
				for (String imp : imps) {
					sb.append("import ").append(imp).append(kotlin ? "\n" : ";\n");
				}
				sb.append('\n');
			}
		}

		for (Binding b : bindings) {
			if (kotlin) {
				sb.append("val ").append(b.varName).append(" = findViewById<").append(b.simpleType).append(">(R.id.").append(b.xmlId).append(")\n");
			} else {
				sb.append("final ").append(b.simpleType).append(' ').append(b.varName).append(" = findViewById(R.id.").append(b.xmlId).append(");\n");
			}
		}

		for (Binding b : logicNodes) {
			sb.append('\n');
			ArrayList<String[]> logic = readLogic(b.node);
			if (kotlin) {
				sb.append(b.varName).append(".setOnClickListener {\n");
			} else {
				sb.append(b.varName).append(".setOnClickListener(new View.OnClickListener() {\n");
				sb.append("    @Override\n    public void onClick(View v) {\n");
			}
			for (String[] row : logic) {
				String stmt = formatLogicLine(row, byId, kotlin);
				if (stmt != null) sb.append(kotlin ? "    " : "        ").append(stmt).append('\n');
			}
			sb.append(kotlin ? "}\n" : "    }\n});\n");
		}

		for (Binding b : clickStubNodes) {
			sb.append('\n');
			if (kotlin) {
				sb.append(b.varName).append(".setOnClickListener {\n    // TODO: Handle ").append(b.xmlId).append(" click\n}\n");
			} else {
				sb.append(b.varName).append(".setOnClickListener(new View.OnClickListener() {\n");
				sb.append("    @Override\n    public void onClick(View v) {\n");
				sb.append("        // TODO: Handle ").append(b.xmlId).append(" click\n");
				sb.append("    }\n});\n");
			}
		}

		return sb.toString().trim();
	}

	private static boolean isDefaultClickable(String simpleType) {
		return "Button".equals(simpleType)
				|| "MaterialButton".equals(simpleType)
				|| "FloatingActionButton".equals(simpleType)
				|| "ExtendedFloatingActionButton".equals(simpleType)
				|| "ImageButton".equals(simpleType)
				|| "ToggleButton".equals(simpleType)
				|| "Chip".equals(simpleType);
	}

	private static boolean isTextType(String simpleType) {
		String l = simpleType.toLowerCase(Locale.US);
		return l.contains("text") || l.contains("button") || l.contains("chip")
				|| l.contains("checkbox") || l.contains("radiobutton") || l.contains("switch")
				|| l.contains("toggle");
	}

	private static String formatLogicLine(String[] b, HashMap<String, Binding> byId, boolean kotlin) {
		int k = Integer.parseInt(b[0]);
		String targetId = b[1];
		Binding targetB = byId.get(targetId);
		String targetVar = targetB != null ? targetB.varName : targetId;
		String arg = b[2];
		String semi = kotlin ? "" : ";";

		switch (k) {
			case 0:
				return "Toast.makeText(this, " + quote(arg) + ", Toast.LENGTH_SHORT).show()" + semi;
			case 1:
				if (targetVar.length() == 0) return null;
				if (kotlin) {
					if (targetB != null && isTextType(targetB.simpleType)) return targetVar + ".text = " + quote(arg);
					return "(" + targetVar + " as? TextView)?.text = " + quote(arg);
				} else {
					if (targetB != null && isTextType(targetB.simpleType)) return targetVar + ".setText(" + quote(arg) + ");";
					return "((TextView) " + targetVar + ").setText(" + quote(arg) + ");";
				}
			case 2:
				if (targetVar.length() == 0 || arg.length() == 0) return null;
				Binding srcB = byId.get(arg);
				String srcVar = srcB != null ? srcB.varName : arg;
				if (kotlin) {
					String rhs = (srcB != null && isTextType(srcB.simpleType)) ? srcVar + ".text" : "(" + srcVar + " as? TextView)?.text";
					if (targetB != null && isTextType(targetB.simpleType)) return targetVar + ".text = " + rhs;
					return "(" + targetVar + " as? TextView)?.text = " + rhs;
				} else {
					String rhs = (srcB != null && isTextType(srcB.simpleType)) ? srcVar + ".getText()" : "((TextView) " + srcVar + ").getText()";
					if (targetB != null && isTextType(targetB.simpleType)) return targetVar + ".setText(" + rhs + ");";
					return "((TextView) " + targetVar + ").setText(" + rhs + ");";
				}
			case 3:
				if (targetVar.length() == 0) return null;
				return kotlin ? targetVar + ".visibility = View.VISIBLE" : targetVar + ".setVisibility(View.VISIBLE);";
			case 4:
				if (targetVar.length() == 0) return null;
				return kotlin ? targetVar + ".visibility = View.GONE" : targetVar + ".setVisibility(View.GONE);";
			case 5:
				if (targetVar.length() == 0) return null;
				return targetVar + ".setBackgroundColor(Color.parseColor(" + quote(arg) + "))" + semi;
			case 6:
				if (targetVar.length() == 0) return null;
				if (kotlin) {
					if (targetB != null && isTextType(targetB.simpleType)) return targetVar + ".text = \"\"";
					return "(" + targetVar + " as? TextView)?.text = \"\"";
				} else {
					if (targetB != null && isTextType(targetB.simpleType)) return targetVar + ".setText(\"\");";
					return "((TextView) " + targetVar + ").setText(\"\");";
				}
			case 7:
				return "finish()" + semi;
			default:
				return null;
		}
	}

	private static ArrayList<String[]> readLogic(XmlDesigner.Node n) {
		ArrayList<String[]> out = new ArrayList<String[]>();
		String raw = n.a.get("tools:logic");
		if (raw == null) return out;
		for (String one : raw.split("\u00A6")) {
			String[] b = one.split("\u00A7", -1);
			if (b.length == 3 && b[0].matches("[0-7]")) out.add(b);
		}
		return out;
	}

	private static String quote(String s) {
		return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
	}
}
