package com.pockide.environment;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Suggestion engine: snippets, project-wide symbols, auto-importable Android/Java/Kotlin classes,
 * keywords, and words found in the open document.
 */
final class Complete {
	static final int SNIPPET = 0, KEYWORD = 1, WORD = 2, SYMBOL = 3, CLASS = 4;

	static final class Item {
		final String label, insert;
		final int kind;
		final String detail, importFqn;

		Item(String label, String insert, int kind) {
			this(label, insert, kind, "", "");
		}

		Item(String label, String insert, int kind, String detail, String importFqn) {
			this.label = label;
			this.insert = insert;
			this.kind = kind;
			this.detail = detail == null ? "" : detail;
			this.importFqn = importFqn == null ? "" : importFqn;
		}
	}

	static final class ImportResult {
		final String text;
		final int insertAt;
		final String lineText;
		final boolean added;

		ImportResult(String text, int insertAt, String lineText, boolean added) {
			this.text = text;
			this.insertAt = insertAt;
			this.lineText = lineText;
			this.added = added;
		}
	}

	private static final Pattern PKG_PAT = Pattern.compile("^\\s*package\\s+([A-Za-z0-9_.]+)\\s*;?", Pattern.MULTILINE);
	private static final HashMap<String, LinkedHashMap<String, String>> SNIPS = new HashMap<String, LinkedHashMap<String, String>>();
	private static final LinkedHashMap<String, String> STANDARD_IMPORTS = new LinkedHashMap<String, String>();

	private static void sn(String lang, String trigger, String body) {
		LinkedHashMap<String, String> m = SNIPS.get(lang);
		if (m == null) {
			m = new LinkedHashMap<String, String>();
			SNIPS.put(lang, m);
		}
		m.put(trigger, body);
	}

	private static void std(String fqn) {
		int dot = fqn.lastIndexOf('.');
		if (dot > 0 && dot + 1 < fqn.length()) {
			STANDARD_IMPORTS.put(fqn.substring(dot + 1), fqn);
		}
	}

	static {
		// \n = newline (auto indented), \t = one indent unit, $0 = caret position
		sn("java", "main", "public static void main(String[] args) {\n\t$0\n}");
		sn("java", "sout", "System.out.println($0);");
		sn("java", "fori", "for (int i = 0; i < $0; i++) {\n\t\n}");
		sn("java", "foreach", "for (String item : $0) {\n\t\n}");
		sn("java", "if", "if ($0) {\n\t\n}");
		sn("java", "ifelse", "if ($0) {\n\t\n} else {\n\t\n}");
		sn("java", "while", "while ($0) {\n\t\n}");
		sn("java", "try", "try {\n\t$0\n} catch (Exception e) {\n\te.printStackTrace();\n}");
		sn("java", "class", "public class $0 {\n\t\n}");
		sn("java", "method", "public void $0() {\n\t\n}");
		sn("java", "toast", "Toast.makeText(this, \"$0\", Toast.LENGTH_SHORT).show();");
		sn("java", "log", "Log.d(\"TAG\", \"$0\");");
		sn("java", "onclick", "view.setOnClickListener(new View.OnClickListener() {\n\t@Override\n\tpublic void onClick(View v) {\n\t\t$0\n\t}\n});");
		sn("java", "switch", "switch ($0) {\n\tcase 1:\n\t\tbreak;\n\tdefault:\n\t\tbreak;\n}");
		sn("kotlin", "main", "fun main() {\n\t$0\n}");
		sn("kotlin", "fun", "fun $0() {\n\t\n}");
		sn("kotlin", "println", "println($0)");
		sn("kotlin", "for", "for (i in 0 until $0) {\n\t\n}");
		sn("kotlin", "if", "if ($0) {\n\t\n}");
		sn("kotlin", "ifelse", "if ($0) {\n\t\n} else {\n\t\n}");
		sn("kotlin", "when", "when ($0) {\n\t1 -> {}\n\telse -> {}\n}");
		sn("kotlin", "class", "class $0 {\n\t\n}");
		sn("kotlin", "data", "data class $0(val name: String)");
		sn("kotlin", "try", "try {\n\t$0\n} catch (e: Exception) {\n\te.printStackTrace()\n}");
		sn("kotlin", "lateinit", "lateinit var $0: String");
		sn("kotlin", "toast", "Toast.makeText(this, \"$0\", Toast.LENGTH_SHORT).show()");
		sn("js", "log", "console.log($0);");
		sn("js", "fn", "function $0() {\n\t\n}");
		sn("js", "arrow", "const $0 = () => {\n\t\n};");
		sn("js", "for", "for (let i = 0; i < $0; i++) {\n\t\n}");
		sn("js", "foreach", "$0.forEach((item) => {\n\t\n});");
		sn("js", "if", "if ($0) {\n\t\n}");
		sn("js", "try", "try {\n\t$0\n} catch (err) {\n\tconsole.error(err);\n}");
		sn("js", "fetch", "fetch($0)\n\t.then((res) => res.json())\n\t.then((data) => console.log(data))\n\t.catch((err) => console.error(err));");
		sn("js", "qs", "document.querySelector('$0')");
		sn("js", "listener", "$0.addEventListener('click', (e) => {\n\t\n});");
		sn("js", "timeout", "setTimeout(() => {\n\t$0\n}, 1000);");
		sn("js", "async", "async function $0() {\n\t\n}");
		sn("python", "def", "def $0():\n\t");
		sn("python", "class", "class $0:\n\tdef __init__(self):\n\t\t");
		sn("python", "for", "for i in range($0):\n\t");
		sn("python", "if", "if $0:\n\t");
		sn("python", "ifmain", "if __name__ == \"__main__\":\n\t$0");
		sn("python", "try", "try:\n\t$0\nexcept Exception as e:\n\tprint(e)");
		sn("python", "print", "print($0)");
		sn("css", "flex", "display: flex;\nalign-items: center;\njustify-content: center;");
		sn("css", "grid", "display: grid;\ngrid-template-columns: repeat(3, 1fr);\ngap: 1rem;");
		sn("css", "center", "margin: 0 auto;\ntext-align: center;");
		sn("css", "media", "@media (max-width: 600px) {\n\t$0\n}");
		sn("css", "abs", "position: absolute;\ntop: 0;\nleft: 0;");
		sn("css", "transition", "transition: all 0.3s ease;");
		sn("html", "html5", "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n\t<meta charset=\"UTF-8\">\n\t<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n\t<title>$0</title>\n</head>\n<body>\n\t\n</body>\n</html>");
		sn("html", "div", "<div>$0</div>");
		sn("html", "span", "<span>$0</span>");
		sn("html", "p", "<p>$0</p>");
		sn("html", "a", "<a href=\"$0\"></a>");
		sn("html", "img", "<img src=\"$0\" alt=\"\">");
		sn("html", "ul", "<ul>\n\t<li>$0</li>\n</ul>");
		sn("html", "button", "<button id=\"$0\"></button>");
		sn("html", "input", "<input type=\"text\" name=\"$0\">");
		sn("html", "form", "<form action=\"$0\" method=\"post\">\n\t\n</form>");
		sn("html", "link", "<link rel=\"stylesheet\" href=\"$0\">");
		sn("html", "script", "<script src=\"$0\"></script>");
		sn("html", "style", "<style>\n\t$0\n</style>");
		sn("html", "table", "<table>\n\t<tr>\n\t\t<td>$0</td>\n\t</tr>\n</table>");
		sn("html", "h1", "<h1>$0</h1>");
		sn("html", "h2", "<h2>$0</h2>");
		sn("html", "section", "<section>\n\t$0\n</section>");
		sn("c", "main", "int main(void) {\n\t$0\n\treturn 0;\n}");
		sn("c", "for", "for (int i = 0; i < $0; i++) {\n\t\n}");
		sn("cpp", "main", "int main() {\n\t$0\n\treturn 0;\n}");
		sn("cpp", "for", "for (int i = 0; i < $0; i++) {\n\t\n}");
		sn("ts", "interface", "interface $0 {\n\t\n}");
		SNIPS.put("ts", merge(SNIPS.get("ts"), SNIPS.get("js")));
		sn("shell", "if", "if [ $0 ]; then\n\t\nfi");

		// Standard Android SDK, AndroidX, Material 3, Java & Kotlin imports for auto-import completion
		String[] fqns = {
				"android.app.Activity", "android.app.AlertDialog", "android.app.Dialog", "android.app.Service",
				"android.content.ClipData", "android.content.ClipboardManager", "android.content.Context",
				"android.content.Intent", "android.content.SharedPreferences",
				"android.graphics.Bitmap", "android.graphics.Canvas", "android.graphics.Color",
				"android.graphics.Paint", "android.graphics.Typeface", "android.graphics.drawable.Drawable",
				"android.graphics.drawable.GradientDrawable", "android.net.Uri", "android.os.Build",
				"android.os.Bundle", "android.os.Handler", "android.os.Looper", "android.text.Editable",
				"android.text.TextWatcher", "android.util.Log", "android.view.Gravity",
				"android.view.LayoutInflater", "android.view.View", "android.view.ViewGroup",
				"android.widget.Button", "android.widget.CheckBox", "android.widget.EditText",
				"android.widget.FrameLayout", "android.widget.ImageView", "android.widget.LinearLayout",
				"android.widget.ProgressBar", "android.widget.ScrollView", "android.widget.Switch",
				"android.widget.TextView", "android.widget.Toast",
				"androidx.activity.ComponentActivity", "androidx.appcompat.app.AppCompatActivity",
				"androidx.constraintlayout.widget.ConstraintLayout", "androidx.core.content.ContextCompat",
				"androidx.fragment.app.Fragment", "androidx.lifecycle.LiveData",
				"androidx.lifecycle.MutableLiveData", "androidx.lifecycle.ViewModel",
				"androidx.lifecycle.ViewModelProvider", "androidx.recyclerview.widget.GridLayoutManager",
				"androidx.recyclerview.widget.LinearLayoutManager", "androidx.recyclerview.widget.RecyclerView",
				"com.google.android.material.appbar.MaterialToolbar",
				"com.google.android.material.bottomnavigation.BottomNavigationView",
				"com.google.android.material.button.MaterialButton",
				"com.google.android.material.card.MaterialCardView",
				"com.google.android.material.chip.Chip",
				"com.google.android.material.dialog.MaterialAlertDialogBuilder",
				"com.google.android.material.floatingactionbutton.FloatingActionButton",
				"com.google.android.material.materialswitch.MaterialSwitch",
				"com.google.android.material.snackbar.Snackbar",
				"com.google.android.material.tabs.TabLayout",
				"com.google.android.material.textfield.TextInputEditText",
				"com.google.android.material.textfield.TextInputLayout",
				"java.io.File", "java.io.IOException", "java.text.SimpleDateFormat",
				"java.util.ArrayList", "java.util.Collections", "java.util.Date",
				"java.util.HashMap", "java.util.HashSet", "java.util.List",
				"java.util.Locale", "java.util.Map", "java.util.Set",
				"org.json.JSONArray", "org.json.JSONObject",
				"kotlinx.coroutines.CoroutineScope", "kotlinx.coroutines.Dispatchers",
				"kotlinx.coroutines.Job", "kotlinx.coroutines.flow.Flow",
				"kotlinx.coroutines.flow.MutableStateFlow", "kotlinx.coroutines.flow.StateFlow",
				"kotlinx.coroutines.launch", "kotlinx.coroutines.withContext"
		};
		for (String fqn : fqns) std(fqn);
	}

	private static LinkedHashMap<String, String> merge(LinkedHashMap<String, String> a, LinkedHashMap<String, String> b) {
		LinkedHashMap<String, String> m = new LinkedHashMap<String, String>();
		if (a != null) m.putAll(a);
		if (b != null) for (Map.Entry<String, String> e : b.entrySet()) if (!m.containsKey(e.getKey())) m.put(e.getKey(), e.getValue());
		return m;
	}

	static ArrayList<Item> suggest(Lang lang, String prefix, Collection<String> words, int max) {
		return suggest(lang, prefix, words, null, max);
	}

	static ArrayList<Item> suggest(Lang lang, String prefix, Collection<String> words, List<Item> projectSymbols, int max) {
		ArrayList<Item> out = new ArrayList<Item>();
		if (prefix == null || prefix.length() == 0) return out;
		String lp = prefix.toLowerCase(Locale.ROOT);
		HashMap<String, Boolean> seen = new HashMap<String, Boolean>();

		// 1. Language snippets
		LinkedHashMap<String, String> sm = SNIPS.get(lang.id);
		if (sm != null) {
			for (Map.Entry<String, String> e : sm.entrySet()) {
				if (e.getKey().toLowerCase(Locale.ROOT).startsWith(lp)) {
					out.add(new Item(e.getKey(), e.getValue(), SNIPPET));
					seen.put(e.getKey(), true);
				}
			}
		}

		// 2. Project-wide symbols & classes (auto-importable)
		if (projectSymbols != null && !projectSymbols.isEmpty()) {
			ArrayList<Item> matched = new ArrayList<Item>();
			for (Item it : projectSymbols) {
				if (it.label.toLowerCase(Locale.ROOT).startsWith(lp)) matched.add(it);
			}
			Collections.sort(matched, new Comparator<Item>() {
				@Override
				public int compare(Item a, Item b) {
					int k = (a.kind == CLASS ? 0 : 1) - (b.kind == CLASS ? 0 : 1);
					if (k != 0) return k;
					int d = a.label.length() - b.label.length();
					return d != 0 ? d : a.label.compareTo(b.label);
				}
			});
			for (Item it : matched) {
				String key = it.label + "|" + it.importFqn;
				if (!seen.containsKey(key) && !seen.containsKey(it.label)) {
					out.add(it);
					seen.put(it.label, true);
					seen.put(key, true);
				}
			}
		}

		// 3. Standard Android/Java/Kotlin auto-import classes
		if (lang == Lang.JAVA || lang == Lang.KOTLIN) {
			ArrayList<Item> stdMatches = new ArrayList<Item>();
			for (Map.Entry<String, String> e : STANDARD_IMPORTS.entrySet()) {
				String simple = e.getKey();
				String fqn = e.getValue();
				if (lang == Lang.JAVA && fqn.startsWith("kotlinx.")) continue;
				if (simple.toLowerCase(Locale.ROOT).startsWith(lp) && !seen.containsKey(simple)) {
					String pkg = fqn.substring(0, fqn.lastIndexOf('.'));
					stdMatches.add(new Item(simple, simple, CLASS, pkg, fqn));
				}
			}
			Collections.sort(stdMatches, new Comparator<Item>() {
				@Override
				public int compare(Item a, Item b) {
					int d = a.label.length() - b.label.length();
					return d != 0 ? d : a.label.compareTo(b.label);
				}
			});
			for (Item it : stdMatches) {
				out.add(it);
				seen.put(it.label, true);
			}
		}

		// 4. Language keywords
		ArrayList<String> kws = new ArrayList<String>();
		for (String k : lang.kw) if (k.toLowerCase(Locale.ROOT).startsWith(lp) && !seen.containsKey(k)) kws.add(k);
		Collections.sort(kws);
		for (String k : kws) {
			out.add(new Item(k, k, KEYWORD));
			seen.put(k, true);
		}

		// 5. Words from open document
		ArrayList<String> ws = new ArrayList<String>();
		if (words != null) {
			for (String w : words) {
				if (w.length() > prefix.length() && w.toLowerCase(Locale.ROOT).startsWith(lp) && !seen.containsKey(w)) ws.add(w);
			}
		}
		Collections.sort(ws, new Comparator<String>() {
			@Override
			public int compare(String a, String b) {
				int d = a.length() - b.length();
				return d != 0 ? d : a.compareTo(b);
			}
		});
		for (String w : ws) out.add(new Item(w, w, WORD));

		if (out.size() > max) return new ArrayList<Item>(out.subList(0, max));
		if (out.size() == 1 && out.get(0).kind != SNIPPET && out.get(0).kind != CLASS && out.get(0).label.equals(prefix)) out.clear();
		return out;
	}

	/**
	 * Scans Java and Kotlin source files inside projectRoot to collect project-wide classes,
	 * interfaces, objects, and functions for completion and auto-import.
	 */
	static ArrayList<Item> scanProjectSymbols(File projectRoot) {
		ArrayList<Item> out = new ArrayList<Item>();
		if (projectRoot == null || !projectRoot.isDirectory()) return out;
		ArrayList<File> sourceFiles = new ArrayList<File>();
		walkSources(projectRoot, sourceFiles, 250);
		HashSet<String> seen = new HashSet<String>();
		for (File f : sourceFiles) {
			String name = f.getName().toLowerCase(Locale.ROOT);
			Lang l = name.endsWith(".kt") || name.endsWith(".kts") ? Lang.KOTLIN : Lang.JAVA;
			String text = Fs.read(f);
			if (text == null || text.length() == 0) continue;
			String pkg = extractPackage(text);
			List<CodeOutline.Symbol> syms = CodeOutline.extract(text, l);
			for (CodeOutline.Symbol sym : syms) {
				if (sym.kind == CodeOutline.KIND_TYPE) {
					String simple = sym.name;
					if (simple.contains(" ") || simple.length() < 2) continue;
					String fqn = pkg.length() > 0 ? pkg + "." + simple : "";
					if (seen.add("T:" + simple + ":" + fqn)) {
						out.add(new Item(simple, simple, CLASS, pkg.length() > 0 ? pkg : f.getName(), fqn));
					}
				} else if (sym.kind == CodeOutline.KIND_FUNC && sym.depth <= 1) {
					String raw = sym.name;
					int paren = raw.indexOf('(');
					String simple = paren > 0 ? raw.substring(0, paren) : raw;
					if (simple.length() < 2 || simple.equals("onCreate") || simple.equals("toString") || simple.equals("hashCode") || simple.equals("equals")) continue;
					if (seen.add("F:" + simple)) {
						out.add(new Item(raw, simple, SYMBOL, f.getName(), ""));
					}
				}
			}
		}
		return out;
	}

	private static void walkSources(File dir, ArrayList<File> out, int limit) {
		if (out.size() >= limit) return;
		File[] fs = dir.listFiles();
		if (fs == null) return;
		Arrays.sort(fs, new Comparator<File>() {
			@Override
			public int compare(File a, File b) {
				return a.getName().compareToIgnoreCase(b.getName());
			}
		});
		for (File f : fs) {
			String n = f.getName();
			if (LocalGit.DIR.equals(n) || ".git".equals(n) || ".gradle".equals(n) || "build".equals(n) || "localbuild".equals(n)) continue;
			if (f.isDirectory()) {
				walkSources(f, out, limit);
			} else {
				String low = n.toLowerCase(Locale.ROOT);
				if ((low.endsWith(".java") || low.endsWith(".kt")) && f.length() <= 500_000) {
					out.add(f);
				}
			}
			if (out.size() >= limit) return;
		}
	}

	static String extractPackage(String source) {
		if (source == null) return "";
		Matcher m = PKG_PAT.matcher(source);
		return m.find() ? m.group(1) : "";
	}

	/** Inserts an import statement cleanly for Java or Kotlin if not already imported or in the same package. */
	static String insertImport(String source, Lang lang, String fqn) {
		return applyAutoImport(source, lang, fqn).text;
	}

	static ImportResult applyAutoImport(String source, Lang lang, String fqn) {
		if (source == null) source = "";
		if (fqn == null || fqn.trim().length() == 0 || (lang != Lang.JAVA && lang != Lang.KOTLIN)) {
			return new ImportResult(source, 0, "", false);
		}
		String cleanFqn = fqn.trim();
		int dot = cleanFqn.lastIndexOf('.');
		if (dot <= 0 || dot + 1 >= cleanFqn.length()) {
			return new ImportResult(source, 0, "", false);
		}
		String targetPkg = cleanFqn.substring(0, dot);
		String currentPkg = extractPackage(source);
		if (targetPkg.equals(currentPkg) || (lang == Lang.JAVA && "java.lang".equals(targetPkg))) {
			return new ImportResult(source, 0, "", false);
		}

		// Already imported directly or via wildcard
		Pattern exact = Pattern.compile("^\\s*import\\s+" + Pattern.quote(cleanFqn) + "\\s*;?\\s*$", Pattern.MULTILINE);
		Pattern wild = Pattern.compile("^\\s*import\\s+" + Pattern.quote(targetPkg) + "\\.\\*\\s*;?\\s*$", Pattern.MULTILINE);
		if (exact.matcher(source).find() || wild.matcher(source).find()) {
			return new ImportResult(source, 0, "", false);
		}

		String nl = source.contains("\r\n") ? "\r\n" : "\n";
		String stmt = "import " + cleanFqn + (lang == Lang.JAVA ? ";" : "");

		// Find last import line or package line
		int lastImportEnd = -1;
		int pkgEnd = -1;
		int offset = 0;
		String[] lines = source.split("\n", -1);
		for (int i = 0; i < lines.length; i++) {
			String raw = lines[i];
			String trim = raw.trim();
			int lineEnd = offset + raw.length();
			if (trim.startsWith("package ") && pkgEnd < 0) {
				pkgEnd = lineEnd;
			} else if (trim.startsWith("import ") && !trim.startsWith("import static ")) {
				lastImportEnd = lineEnd;
			} else if (trim.startsWith("public ") || trim.startsWith("class ") || trim.startsWith("interface ")
					|| trim.startsWith("object ") || trim.startsWith("fun ") || trim.startsWith("@")) {
				if (lastImportEnd >= 0 || pkgEnd >= 0) break;
			}
			offset = lineEnd + 1;
		}

		int insertAt;
		String lineText;
		if (lastImportEnd >= 0) {
			insertAt = lastImportEnd;
			lineText = nl + stmt;
		} else if (pkgEnd >= 0) {
			insertAt = pkgEnd;
			lineText = nl + nl + stmt;
		} else {
			insertAt = 0;
			lineText = stmt + nl + (source.length() > 0 && !source.startsWith("\n") && !source.startsWith("\r\n") ? nl : "");
		}
		String updated = source.substring(0, insertAt) + lineText + source.substring(insertAt);
		return new ImportResult(updated, insertAt, lineText, true);
	}

	/** Collect identifier-like words (length >= 3) from text. */
	static HashSet<String> words(String text) {
		HashSet<String> s = new HashSet<String>();
		int n = Math.min(text.length(), 600000);
		int i = 0;
		while (i < n && s.size() < 20000) {
			char c = text.charAt(i);
			if (Character.isJavaIdentifierStart(c)) {
				int j = i + 1;
				while (j < n && (Character.isJavaIdentifierPart(text.charAt(j)) || text.charAt(j) == '-')) j++;
				if (j - i >= 3 && j - i <= 40) s.add(text.substring(i, j));
				i = j;
			} else i++;
		}
		return s;
	}

	// ------------------------------------------------------------------ Jump to Definition & Rename Symbol

	static final class DefTarget {
		final File file;
		final int line1;
		final String kind;
		final String symbol;
		final String detail;

		DefTarget(File file, int line1, String kind, String symbol, String detail) {
			this.file = file;
			this.line1 = line1;
			this.kind = kind;
			this.symbol = symbol;
			this.detail = detail == null ? "" : detail;
		}
	}

	static final class RefHit {
		final File file;
		final int line1;
		final String preview;
		final int matchCount;

		RefHit(File file, int line1, String preview, int matchCount) {
			this.file = file;
			this.line1 = line1;
			this.preview = preview;
			this.matchCount = matchCount;
		}
	}

	static final class RenameSummary {
		final int filesChanged;
		final int occurrences;
		final LinkedHashMap<File, String> updatedContents;

		RenameSummary(int filesChanged, int occurrences, LinkedHashMap<File, String> updatedContents) {
			this.filesChanged = filesChanged;
			this.occurrences = occurrences;
			this.updatedContents = updatedContents;
		}
	}

	static boolean isValidIdentifier(String s) {
		return s != null && s.matches("[A-Za-z_][A-Za-z0-9_]*");
	}

	/** Finds class, function, field, or XML @+id / layout declarations matching symbol across the project. */
	static ArrayList<DefTarget> findDefinitions(File projectRoot, String symbol, Map<File, String> openOverrides) {
		ArrayList<DefTarget> out = new ArrayList<DefTarget>();
		if (projectRoot == null || !projectRoot.isDirectory() || symbol == null) return out;
		String clean = symbol.trim();
		if (clean.length() == 0) return out;

		ArrayList<File> files = new ArrayList<File>();
		walkProjectFiles(projectRoot, files, 400);
		for (File f : files) {
			String name = f.getName();
			String low = name.toLowerCase(Locale.ROOT);
			String text = textForFile(f, openOverrides);
			if (text == null) continue;

			if (low.endsWith(".xml")) {
				// Match layout filename (e.g. R.layout.activity_main)
				int dot = name.lastIndexOf('.');
				String stem = dot > 0 ? name.substring(0, dot) : name;
				if (stem.equals(clean) && f.getPath().replace('\\', '/').contains("/res/layout")) {
					out.add(new DefTarget(f, 1, "Layout XML", stem, Fs.rel(projectRoot, f)));
				}
				List<CodeOutline.Symbol> syms = CodeOutline.extract(text, Lang.XML);
				for (CodeOutline.Symbol sym : syms) {
					if (sym.name.equals(clean) || sym.name.equals("@id/" + clean) || sym.name.equals("@+id/" + clean)) {
						out.add(new DefTarget(f, sym.line, "XML ID", clean, Fs.rel(projectRoot, f)));
					}
				}
			} else if (low.endsWith(".kt") || low.endsWith(".java")) {
				Lang l = low.endsWith(".kt") ? Lang.KOTLIN : Lang.JAVA;
				List<CodeOutline.Symbol> syms = CodeOutline.extract(text, l);
				for (CodeOutline.Symbol sym : syms) {
					String raw = sym.name;
					int paren = raw.indexOf('(');
					String simple = paren > 0 ? raw.substring(0, paren) : raw;
					int sp = simple.lastIndexOf(' ');
					if (sp >= 0) simple = simple.substring(sp + 1);
					if (simple.equals(clean)) {
						String kind = sym.kind == CodeOutline.KIND_TYPE ? "Type"
								: sym.kind == CodeOutline.KIND_FUNC ? "Function"
								: "Member";
						out.add(new DefTarget(f, sym.line, kind, raw, Fs.rel(projectRoot, f)));
					}
				}
			}
		}
		return out;
	}

	/** Finds whole-word references to symbol across source & XML files in the project. */
	static ArrayList<RefHit> findReferences(File projectRoot, String symbol, Map<File, String> openOverrides) {
		ArrayList<RefHit> out = new ArrayList<RefHit>();
		if (projectRoot == null || !projectRoot.isDirectory() || !isValidIdentifier(symbol)) return out;
		Pattern pat = Pattern.compile("\\b" + Pattern.quote(symbol) + "\\b");
		ArrayList<File> files = new ArrayList<File>();
		walkProjectFiles(projectRoot, files, 400);
		for (File f : files) {
			String text = textForFile(f, openOverrides);
			if (text == null || !text.contains(symbol)) continue;
			String[] lines = text.split("\n", -1);
			for (int i = 0; i < lines.length; i++) {
				Matcher m = pat.matcher(lines[i]);
				int count = 0;
				while (m.find()) count++;
				if (count > 0) {
					out.add(new RefHit(f, i + 1, lines[i].trim(), count));
				}
			}
		}
		return out;
	}

	/** Renames whole-word occurrences of oldSymbol to newSymbol across project source/XML files. */
	static RenameSummary renameSymbol(File projectRoot, String oldSymbol, String newSymbol, Map<File, String> openOverrides) {
		LinkedHashMap<File, String> updated = new LinkedHashMap<File, String>();
		if (projectRoot == null || !projectRoot.isDirectory()
				|| !isValidIdentifier(oldSymbol) || !isValidIdentifier(newSymbol)
				|| oldSymbol.equals(newSymbol)) {
			return new RenameSummary(0, 0, updated);
		}
		Pattern pat = Pattern.compile("\\b" + Pattern.quote(oldSymbol) + "\\b");
		String repl = Matcher.quoteReplacement(newSymbol);
		ArrayList<File> files = new ArrayList<File>();
		walkProjectFiles(projectRoot, files, 400);
		int totalOcc = 0;
		for (File f : files) {
			String text = textForFile(f, openOverrides);
			if (text == null || !text.contains(oldSymbol)) continue;
			Matcher m = pat.matcher(text);
			int occ = 0;
			StringBuffer sb = new StringBuffer();
			while (m.find()) {
				occ++;
				m.appendReplacement(sb, repl);
			}
			if (occ == 0) continue;
			m.appendTail(sb);
			String nextText = sb.toString();
			updated.put(f, nextText);
			if (openOverrides == null || !openOverrides.containsKey(f)) {
				Fs.write(f, nextText);
			}
			totalOcc += occ;
		}
		return new RenameSummary(updated.size(), totalOcc, updated);
	}

	private static String textForFile(File f, Map<File, String> openOverrides) {
		if (openOverrides != null && openOverrides.containsKey(f)) return openOverrides.get(f);
		return Fs.read(f);
	}

	private static void walkProjectFiles(File dir, ArrayList<File> out, int limit) {
		if (out.size() >= limit) return;
		File[] fs = dir.listFiles();
		if (fs == null) return;
		Arrays.sort(fs, new Comparator<File>() {
			@Override
			public int compare(File a, File b) {
				return a.getName().compareToIgnoreCase(b.getName());
			}
		});
		for (File f : fs) {
			String n = f.getName();
			if (LocalGit.DIR.equals(n) || ".git".equals(n) || ".gradle".equals(n) || "build".equals(n) || "localbuild".equals(n)) continue;
			if (f.isDirectory()) {
				walkProjectFiles(f, out, limit);
			} else {
				String low = n.toLowerCase(Locale.ROOT);
				if ((low.endsWith(".java") || low.endsWith(".kt") || low.endsWith(".xml")
						|| low.endsWith(".gradle") || low.endsWith(".kts")) && f.length() <= 500_000) {
					out.add(f);
				}
			}
			if (out.size() >= limit) return;
		}
	}
}
