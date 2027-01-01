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
	static final int SNIPPET = 0, KEYWORD = 1, WORD = 2, SYMBOL = 3, CLASS = 4, MEMBER = 5;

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
	private static final HashMap<String, HashMap<String, String>> SNIP_DESC = new HashMap<String, HashMap<String, String>>();
	private static final LinkedHashMap<String, String> STANDARD_IMPORTS = new LinkedHashMap<String, String>();

	private static void sn(String lang, String trigger, String body) {
		sn(lang, trigger, body, "");
	}

	private static void sn(String lang, String trigger, String body, String desc) {
		LinkedHashMap<String, String> m = SNIPS.get(lang);
		if (m == null) {
			m = new LinkedHashMap<String, String>();
			SNIPS.put(lang, m);
		}
		m.put(trigger, body);
		if (desc != null && desc.length() > 0) {
			HashMap<String, String> dm = SNIP_DESC.get(lang);
			if (dm == null) {
				dm = new HashMap<String, String>();
				SNIP_DESC.put(lang, dm);
			}
			dm.put(trigger, desc);
		}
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
		sn("java", "psvm", "public static void main(String[] args) {\n\t$0\n}");
		sn("java", "list", "List<String> $0 = new ArrayList<>();");
		sn("java", "map", "Map<String, String> $0 = new HashMap<>();");
		sn("java", "prefs", "SharedPreferences prefs = getSharedPreferences(\"$0\", MODE_PRIVATE);");
		sn("java", "intent", "Intent intent = new Intent(this, $0.class);\nstartActivity(intent);");
		sn("java", "runnable", "new Runnable() {\n\t@Override\n\tpublic void run() {\n\t\t$0\n\t}\n}");
		sn("java", "find", "findViewById(R.id.$0)", "Find View by ID");
		sn("java", "alertdialog", "new AlertDialog.Builder(this)\n\t.setTitle(\"$0\")\n\t.setMessage(\"\")\n\t.setPositiveButton(\"OK\", null)\n\t.show();", "AlertDialog builder");
		sn("java", "handler", "new Handler(Looper.getMainLooper()).post(() -> {\n\t$0\n});", "Post to main thread");
		sn("java", "thread", "new Thread(() -> {\n\t$0\n}).start();", "Background thread");
		sn("kotlin", "main", "fun main() {\n\t$0\n}", "Kotlin main entry");
		sn("kotlin", "fun", "fun $0() {\n\t\n}", "Function declaration");
		sn("kotlin", "suspend", "suspend fun $0() = withContext(Dispatchers.IO) {\n\t\n}", "Suspend IO function");
		sn("kotlin", "println", "println($0)", "Print line to stdout");
		sn("kotlin", "val", "val $0 = ", "Immutable value");
		sn("kotlin", "var", "var $0 = ", "Mutable variable");
		sn("kotlin", "for", "for (i in 0 until $0) {\n\t\n}", "Range loop");
		sn("kotlin", "foreach", "for (item in $0) {\n\t\n}", "Iterate items");
		sn("kotlin", "if", "if ($0) {\n\t\n}", "If block");
		sn("kotlin", "ifelse", "if ($0) {\n\t\n} else {\n\t\n}", "If / else block");
		sn("kotlin", "when", "when ($0) {\n\t1 -> {}\n\telse -> {}\n}", "When expression");
		sn("kotlin", "class", "class $0 {\n\t\n}", "Class declaration");
		sn("kotlin", "object", "object $0 {\n\t\n}", "Singleton object");
		sn("kotlin", "companion", "companion object {\n\t$0\n}", "Companion object");
		sn("kotlin", "data", "data class $0(val name: String)", "Data class");
		sn("kotlin", "sealed", "sealed interface $0 {\n\tdata object Loading : $0\n\tdata class Ready(val value: String) : $0\n}", "Sealed hierarchy");
		sn("kotlin", "enum", "enum class $0 {\n\tFIRST, SECOND\n}", "Enum class");
		sn("kotlin", "composable", "@Composable\nfun $0(modifier: Modifier = Modifier) {\n\t\n}", "Compose component");
		sn("kotlin", "column", "Column(modifier = Modifier.$0fillMaxWidth()) {\n\t\n}", "Compose Column");
		sn("kotlin", "row", "Row(\n\tmodifier = Modifier.fillMaxWidth(),\n\tverticalAlignment = Alignment.CenterVertically\n) {\n\t$0\n}", "Compose Row");
		sn("kotlin", "box", "Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {\n\t$0\n}", "Compose Box");
		sn("kotlin", "scaffold", "Scaffold(\n\ttopBar = { TopAppBar(title = { Text(\"$0\") }) }\n) { padding ->\n\tColumn(modifier = Modifier.padding(padding)) {\n\t\t\n\t}\n}", "Material 3 Scaffold");
		sn("kotlin", "lazycolumn", "LazyColumn(modifier = Modifier.fillMaxSize()) {\n\titems($0) { item ->\n\t\tText(text = item.toString())\n\t}\n}", "Compose LazyColumn");
		sn("kotlin", "text", "Text(text = \"$0\")", "Compose Text");
		sn("kotlin", "button", "Button(onClick = { $0 }) {\n\tText(\"Continue\")\n}", "Compose Button");
		sn("kotlin", "card", "Card(modifier = Modifier.fillMaxWidth()) {\n\tColumn(modifier = Modifier.padding(16.dp)) {\n\t\t$0\n\t}\n}", "Compose M3 Card");
		sn("kotlin", "state", "var $0 by remember { mutableStateOf(\"\") }", "Compose remember state");
		sn("kotlin", "remember", "var $0 by remember { mutableStateOf(\"\") }", "Compose remember state");
		sn("kotlin", "launched", "LaunchedEffect(Unit) {\n\t$0\n}", "Compose LaunchedEffect");
		sn("kotlin", "launch", "lifecycleScope.launch {\n\t$0\n}", "Launch coroutine");
		sn("kotlin", "flow", "private val _$0 = MutableStateFlow(\"\")\nval $0: StateFlow<String> = _$0.asStateFlow()", "StateFlow pair");
		sn("kotlin", "viewmodel", "class $0ViewModel : ViewModel() {\n\t\n}", "AndroidX ViewModel");
		sn("kotlin", "list", "val $0 = mutableListOf<String>()", "Mutable list");
		sn("kotlin", "map", "val $0 = mutableMapOf<String, Any>()", "Mutable map");
		sn("kotlin", "try", "try {\n\t$0\n} catch (e: Exception) {\n\te.printStackTrace()\n}", "Try / catch block");
		sn("kotlin", "lateinit", "lateinit var $0: String", "Lateinit var");
		sn("kotlin", "toast", "Toast.makeText(this, \"$0\", Toast.LENGTH_SHORT).show()", "Toast popup");
		sn("kotlin", "logd", "Log.d(\"TAG\", \"$0\")", "Logcat debug");
		sn("kotlin", "intent", "val intent = Intent(this, $0::class.java)\nstartActivity(intent)", "Start Activity");
		sn("kotlin", "prefs", "val prefs = getSharedPreferences(\"$0\", MODE_PRIVATE)", "SharedPreferences");
		sn("xml", "LinearLayout", "<LinearLayout\n\tandroid:layout_width=\"match_parent\"\n\tandroid:layout_height=\"wrap_content\"\n\tandroid:orientation=\"vertical\">\n\t$0\n</LinearLayout>");
		sn("xml", "TextView", "<TextView\n\tandroid:id=\"@+id/$0\"\n\tandroid:layout_width=\"wrap_content\"\n\tandroid:layout_height=\"wrap_content\"\n\tandroid:text=\"Hello\" />");
		sn("xml", "Button", "<Button\n\tandroid:id=\"@+id/$0\"\n\tandroid:layout_width=\"wrap_content\"\n\tandroid:layout_height=\"wrap_content\"\n\tandroid:text=\"Tap\" />");
		sn("xml", "MaterialButton", "<com.google.android.material.button.MaterialButton\n\tandroid:id=\"@+id/$0\"\n\tandroid:layout_width=\"wrap_content\"\n\tandroid:layout_height=\"wrap_content\"\n\tandroid:text=\"Action\" />");
		sn("xml", "MaterialCardView", "<com.google.android.material.card.MaterialCardView\n\tandroid:layout_width=\"match_parent\"\n\tandroid:layout_height=\"wrap_content\"\n\tapp:cardCornerRadius=\"16dp\">\n\t$0\n</com.google.android.material.card.MaterialCardView>");
		sn("xml", "EditText", "<EditText\n\tandroid:id=\"@+id/$0\"\n\tandroid:layout_width=\"match_parent\"\n\tandroid:layout_height=\"wrap_content\"\n\tandroid:hint=\"Enter text\" />");
		sn("xml", "ImageView", "<ImageView\n\tandroid:id=\"@+id/$0\"\n\tandroid:layout_width=\"48dp\"\n\tandroid:layout_height=\"48dp\"\n\tandroid:contentDescription=\"Image\" />");
		sn("xml", "RecyclerView", "<androidx.recyclerview.widget.RecyclerView\n\tandroid:id=\"@+id/$0\"\n\tandroid:layout_width=\"match_parent\"\n\tandroid:layout_height=\"match_parent\" />");
		sn("xml", "ScrollView", "<ScrollView\n\tandroid:layout_width=\"match_parent\"\n\tandroid:layout_height=\"match_parent\">\n\t$0\n</ScrollView>");
		sn("xml", "FrameLayout", "<FrameLayout\n\tandroid:layout_width=\"match_parent\"\n\tandroid:layout_height=\"match_parent\">\n\t$0\n</FrameLayout>");
		sn("xml", "SeekBar", "<SeekBar\n\tandroid:id=\"@+id/$0\"\n\tandroid:layout_width=\"match_parent\"\n\tandroid:layout_height=\"wrap_content\" />");
		sn("xml", "ProgressBar", "<ProgressBar\n\tandroid:id=\"@+id/$0\"\n\tandroid:layout_width=\"wrap_content\"\n\tandroid:layout_height=\"wrap_content\" />");
		sn("xml", "FloatingActionButton", "<com.google.android.material.floatingactionbutton.FloatingActionButton\n\tandroid:id=\"@+id/$0\"\n\tandroid:layout_width=\"wrap_content\"\n\tandroid:layout_height=\"wrap_content\" />");
		sn("xml", "match", "match_parent");
		sn("xml", "wrap", "wrap_content");
		sn("xml", "width", "android:layout_width=\"$0\"");
		sn("xml", "height", "android:layout_height=\"$0\"");
		sn("xml", "padding", "android:padding=\"$0dp\"");
		sn("xml", "margin", "android:layout_margin=\"$0dp\"");
		sn("xml", "id", "android:id=\"@+id/$0\"");
		sn("xml", "text", "android:text=\"$0\"");
		sn("js", "log", "console.log($0);");
		sn("js", "fn", "function $0() {\n\t\n}");
		sn("js", "arrow", "const $0 = () => {\n\t\n};");
		sn("js", "const", "const $0 = ;");
		sn("js", "let", "let $0 = ;");
		sn("js", "for", "for (let i = 0; i < $0; i++) {\n\t\n}");
		sn("js", "foreach", "$0.forEach((item) => {\n\t\n});");
		sn("js", "if", "if ($0) {\n\t\n}");
		sn("js", "try", "try {\n\t$0\n} catch (err) {\n\tconsole.error(err);\n}");
		sn("js", "fetch", "fetch($0)\n\t.then((res) => res.json())\n\t.then((data) => console.log(data))\n\t.catch((err) => console.error(err));");
		sn("js", "qs", "document.querySelector('$0')");
		sn("js", "id", "document.getElementById('$0')");
		sn("js", "listener", "$0.addEventListener('click', (e) => {\n\t\n});");
		sn("js", "timeout", "setTimeout(() => {\n\t$0\n}, 1000);");
		sn("js", "async", "async function $0() {\n\t\n}");
		sn("js", "promise", "new Promise((resolve, reject) => {\n\t$0\n});");
		sn("js", "class", "class $0 {\n\tconstructor() {\n\t\t\n\t}\n}");
		sn("python", "def", "def $0():\n\t");
		sn("python", "class", "class $0:\n\tdef __init__(self):\n\t\t");
		sn("python", "for", "for i in range($0):\n\t");
		sn("python", "while", "while $0:\n\t");
		sn("python", "if", "if $0:\n\t");
		sn("python", "elif", "elif $0:\n\t");
		sn("python", "with", "with open(\"$0\", \"r\") as f:\n\t");
		sn("python", "ifmain", "if __name__ == \"__main__\":\n\t$0");
		sn("python", "try", "try:\n\t$0\nexcept Exception as e:\n\tprint(e)");
		sn("python", "print", "print($0)");
		sn("python", "fstr", "f\"{$0}\"");
		sn("python", "lambda", "lambda $0: ");
		sn("css", "flex", "display: flex;\nalign-items: center;\njustify-content: center;");
		sn("css", "col", "display: flex;\nflex-direction: column;\ngap: $0;");
		sn("css", "grid", "display: grid;\ngrid-template-columns: repeat(3, 1fr);\ngap: 1rem;");
		sn("css", "center", "margin: 0 auto;\ntext-align: center;");
		sn("css", "media", "@media (max-width: 600px) {\n\t$0\n}");
		sn("css", "abs", "position: absolute;\ntop: 0;\nleft: 0;");
		sn("css", "transition", "transition: all 0.3s ease;");
		sn("css", "bg", "background: $0;");
		sn("css", "color", "color: $0;");
		sn("css", "padding", "padding: $0;");
		sn("css", "margin", "margin: $0;");
		sn("css", "radius", "border-radius: $0px;");
		sn("css", "shadow", "box-shadow: 0 8px 24px rgba(0, 0, 0, 0.25);");
		sn("css", "font", "font-size: $0px;");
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
		sn("html", "header", "<header>\n\t$0\n</header>");
		sn("html", "nav", "<nav>\n\t$0\n</nav>");
		sn("html", "main", "<main>\n\t$0\n</main>");
		sn("html", "footer", "<footer>\n\t$0\n</footer>");
		sn("html", "section", "<section>\n\t$0\n</section>");
		sn("html", "canvas", "<canvas id=\"$0\" width=\"320\" height=\"240\"></canvas>");
		sn("html", "audio", "<audio controls src=\"$0\"></audio>");
		sn("html", "video", "<video controls src=\"$0\"></video>");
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
				"kotlinx.coroutines.launch", "kotlinx.coroutines.withContext",
				"androidx.compose.runtime.Composable", "androidx.compose.runtime.LaunchedEffect",
				"androidx.compose.runtime.mutableStateOf", "androidx.compose.runtime.remember",
				"androidx.compose.foundation.layout.Box", "androidx.compose.foundation.layout.Column",
				"androidx.compose.foundation.layout.Row", "androidx.compose.foundation.layout.Spacer",
				"androidx.compose.foundation.layout.fillMaxSize", "androidx.compose.foundation.layout.fillMaxWidth",
				"androidx.compose.foundation.layout.padding", "androidx.compose.foundation.lazy.LazyColumn",
				"androidx.compose.material3.Button", "androidx.compose.material3.Card",
				"androidx.compose.material3.MaterialTheme", "androidx.compose.material3.Scaffold",
				"androidx.compose.material3.Surface", "androidx.compose.material3.Text",
				"androidx.compose.ui.Alignment", "androidx.compose.ui.Modifier"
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

		// 0. User-defined custom snippets (highest priority)
		List<SnippetStore.UserSnippet> userSnips = SnippetStore.forLang(lang.id);
		for (SnippetStore.UserSnippet us : userSnips) {
			if (us.trigger.toLowerCase(Locale.ROOT).startsWith(lp) && !seen.containsKey(us.trigger)) {
				String det = us.description.length() > 0 ? us.description : "custom";
				out.add(new Item(us.trigger, us.body, SNIPPET, det, ""));
				seen.put(us.trigger, true);
			}
		}

		// 1. Language snippets
		LinkedHashMap<String, String> sm = SNIPS.get(lang.id);
		HashMap<String, String> dm = SNIP_DESC.get(lang.id);
		if (sm != null) {
			for (Map.Entry<String, String> e : sm.entrySet()) {
				if (e.getKey().toLowerCase(Locale.ROOT).startsWith(lp) && !seen.containsKey(e.getKey())) {
					String desc = dm != null && dm.containsKey(e.getKey()) ? dm.get(e.getKey()) : "snippet";
					out.add(new Item(e.getKey(), e.getValue(), SNIPPET, desc, ""));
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
				if (lang == Lang.JAVA && (fqn.startsWith("kotlinx.") || fqn.startsWith("androidx.compose."))) continue;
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
		for (String w : ws) {
			out.add(new Item(w, w, WORD));
			seen.put(w, true);
		}

		// 6. Fuzzy substring + camelCase subsequence fallback when prefix hits leave room
		if (out.size() < max && lp.length() >= 2) {
			if (sm != null) {
				for (Map.Entry<String, String> e : sm.entrySet()) {
					if (out.size() >= max) break;
					String key = e.getKey();
					if (!seen.containsKey(key) && isSubsequence(lp, key.toLowerCase(Locale.ROOT))) {
						String desc = dm != null && dm.containsKey(key) ? dm.get(key) : "snippet";
						out.add(new Item(key, e.getValue(), SNIPPET, desc, ""));
						seen.put(key, true);
					}
				}
			}
			if (lang == Lang.JAVA || lang == Lang.KOTLIN) {
				for (Map.Entry<String, String> e : STANDARD_IMPORTS.entrySet()) {
					if (out.size() >= max) break;
					String simple = e.getKey();
					String fqn = e.getValue();
					if (lang == Lang.JAVA && (fqn.startsWith("kotlinx.") || fqn.startsWith("androidx.compose."))) continue;
					String lowS = simple.toLowerCase(Locale.ROOT);
					if (!seen.containsKey(simple) && (lowS.contains(lp) || isSubsequence(lp, lowS))) {
						String pkg = fqn.substring(0, fqn.lastIndexOf('.'));
						out.add(new Item(simple, simple, CLASS, pkg, fqn));
						seen.put(simple, true);
					}
				}
			}
		}

		if (out.size() > max) return new ArrayList<Item>(out.subList(0, max));
		if (out.size() == 1 && out.get(0).kind != SNIPPET && out.get(0).kind != CLASS && out.get(0).label.equals(prefix)) out.clear();
		return out;
	}

	static boolean isSubsequence(String patternLower, String candidateLower) {
		if (patternLower == null || candidateLower == null || patternLower.length() == 0) return false;
		if (patternLower.length() > candidateLower.length()) return false;
		int pi = 0;
		for (int ci = 0; ci < candidateLower.length() && pi < patternLower.length(); ci++) {
			if (candidateLower.charAt(ci) == patternLower.charAt(pi)) pi++;
		}
		return pi == patternLower.length();
	}

	/** Infers the simple type of a local variable, field, or parameter declared in {@code source}. */
	static String inferReceiverType(String source, Lang lang, String receiver) {
		if (source == null || receiver == null || receiver.trim().length() == 0 || lang == null) return "";
		String var = receiver.trim();
		String scan = source.length() > 250_000 ? source.substring(0, 250_000) : source;
		String qVar = Pattern.quote(var);

		if (lang == Lang.KOTLIN) {
			Matcher typed = Pattern.compile("(?:val|var)\\s+" + qVar + "\\s*:\\s*([A-Za-z_][A-Za-z0-9_]*)").matcher(scan);
			if (typed.find()) return normalizeType(typed.group(1));
			Matcher param = Pattern.compile("\\b" + qVar + "\\s*:\\s*([A-Za-z_][A-Za-z0-9_]*)").matcher(scan);
			if (param.find()) return normalizeType(param.group(1));
			Matcher assign = Pattern.compile("(?:val|var)\\s+" + qVar + "\\s*=\\s*([^\\n;]+)").matcher(scan);
			if (assign.find()) return inferRhsType(assign.group(1));
		} else if (lang == Lang.JAVA) {
			Matcher typed = Pattern.compile("\\b([A-Za-z_][A-Za-z0-9_]*)(?:<[^\\n>{};]+>)?\\s+" + qVar + "\\s*(?:=|;|,|\\))").matcher(scan);
			while (typed.find()) {
				String t = typed.group(1);
				if (!"return".equals(t) && !"new".equals(t) && !"throw".equals(t) && !"var".equals(t)) {
					return normalizeType(t);
				}
			}
			Matcher assign = Pattern.compile("\\b" + qVar + "\\s*=\\s*([^\\n;]+)").matcher(scan);
			if (assign.find()) return inferRhsType(assign.group(1));
		} else if (lang == Lang.JS || lang == Lang.TS) {
			Matcher assign = Pattern.compile("(?:const|let|var)\\s+" + qVar + "\\s*=\\s*([^\\n;]+)").matcher(scan);
			if (assign.find()) return inferJsRhsType(assign.group(1));
		}

		// Helpful name heuristics when type isn't explicitly declared nearby
		String low = var.toLowerCase(Locale.ROOT);
		if (low.equals("intent") || low.endsWith("intent")) return "Intent";
		if (low.equals("prefs") || low.contains("sharedpref")) return "SharedPreferences";
		if (low.equals("sb") || low.contains("builder")) return "StringBuilder";
		if (low.equals("list") || low.equals("items")) return "List";
		if (low.equals("map") || low.equals("dict")) return "Map";
		if (low.equals("json") || low.equals("obj")) return "JSONObject";
		if (low.equals("file") || low.equals("dir")) return "File";
		if (low.equals("ctx") || low.equals("context")) return "Context";
		if (low.contains("textview") || low.equals("tv")) return "TextView";
		if (low.contains("edittext") || low.equals("et") || low.contains("input")) return "EditText";
		if (low.contains("button") || low.equals("btn")) return "Button";
		if (low.equals("view") || low.endsWith("view")) return "View";
		return "";
	}

	private static String inferRhsType(String rhs) {
		if (rhs == null) return "";
		String r = rhs.trim();
		if (r.startsWith("\"")) return "String";
		if (r.contains("findViewById<")) {
			int a = r.indexOf("findViewById<") + 13;
			int b = r.indexOf('>', a);
			if (b > a) return normalizeType(r.substring(a, b));
		}
		if (r.contains("findViewById(")) return "View";
		if (r.contains("getSharedPreferences")) return "SharedPreferences";
		if (r.contains("mutableListOf") || r.contains("listOf") || r.contains("arrayListOf") || r.contains("ArrayList")) return "List";
		if (r.contains("mutableMapOf") || r.contains("hashMapOf") || r.contains("mapOf") || r.contains("HashMap")) return "Map";
		if (r.contains("StringBuilder")) return "StringBuilder";
		if (r.contains("JSONObject")) return "JSONObject";
		if (r.contains("JSONArray")) return "JSONArray";
		if (r.contains("Intent(") || r.contains("new Intent")) return "Intent";
		if (r.contains("File(") || r.contains("new File")) return "File";
		Matcher ctor = Pattern.compile("(?:new\\s+)?([A-Z][A-Za-z0-9_]*)\\s*[<(]").matcher(r);
		if (ctor.find()) return normalizeType(ctor.group(1));
		return "";
	}

	private static String inferJsRhsType(String rhs) {
		if (rhs == null) return "";
		String r = rhs.trim();
		if (r.startsWith("[") || r.contains("new Array") || r.contains(".split(")) return "Array";
		if (r.contains("getElementById") || r.contains("querySelector(") || r.contains("createElement")) return "Element";
		if (r.contains("fetch(")) return "Response";
		if (r.startsWith("\"") || r.startsWith("'") || r.startsWith("`")) return "String";
		return "";
	}

	private static String normalizeType(String raw) {
		if (raw == null) return "";
		String t = raw.trim();
		if (t.endsWith("?")) t = t.substring(0, t.length() - 1);
		if (t.equals("ArrayList") || t.equals("MutableList") || t.equals("List")) return "List";
		if (t.equals("HashMap") || t.equals("LinkedHashMap") || t.equals("MutableMap") || t.equals("Map")) return "Map";
		if (t.equals("MaterialButton") || t.equals("AppCompatButton") || t.equals("Button")) return "Button";
		if (t.equals("AppCompatTextView") || t.equals("TextView")) return "TextView";
		if (t.equals("AppCompatEditText") || t.equals("TextInputEditText") || t.equals("EditText")) return "EditText";
		if (t.equals("AppCompatActivity") || t.equals("ComponentActivity") || t.equals("Activity")) return "Context";
		return t;
	}

	/** Dot-access member suggestions triggered when the user types e.g. {@code console.}, {@code document.}, or {@code view.}. */
	static ArrayList<Item> suggestMembers(Lang lang, String receiver, String prefix, int max) {
		return suggestMembers(lang, receiver, prefix, "", max);
	}

	static ArrayList<Item> suggestMembers(Lang lang, String receiver, String prefix, String inferredType, int max) {
		ArrayList<Item> out = new ArrayList<Item>();
		if (lang == null) return out;
		String r = receiver == null ? "" : receiver.trim().toLowerCase(Locale.ROOT);
		String t = inferredType == null ? "" : inferredType.trim();
		String lp = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
		ArrayList<Item> pool = new ArrayList<Item>();

		if (lang == Lang.JS || lang == Lang.TS) {
			if (r.equals("console")) {
				addMem(pool, "log()", "log($0)", "Log message");
				addMem(pool, "warn()", "warn($0)", "Log warning");
				addMem(pool, "error()", "error($0)", "Log error");
				addMem(pool, "table()", "table($0)", "Print table");
			} else if (r.equals("document")) {
				addMem(pool, "getElementById()", "getElementById('$0')", "Element");
				addMem(pool, "querySelector()", "querySelector('$0')", "Element");
				addMem(pool, "querySelectorAll()", "querySelectorAll('$0')", "NodeList");
				addMem(pool, "createElement()", "createElement('$0')", "Element");
				addMem(pool, "addEventListener()", "addEventListener('$0', (e) => {\n\t\n})", "void");
			} else if (r.equals("localstorage") || r.equals("sessionstorage")) {
				addMem(pool, "getItem()", "getItem('$0')", "string?");
				addMem(pool, "setItem()", "setItem('$0', '')", "void");
				addMem(pool, "removeItem()", "removeItem('$0')", "void");
				addMem(pool, "clear()", "clear()", "void");
			} else if (r.equals("math")) {
				addMem(pool, "floor()", "floor($0)", "number");
				addMem(pool, "round()", "round($0)", "number");
				addMem(pool, "random()", "random()", "0..1");
				addMem(pool, "max()", "max($0)", "number");
				addMem(pool, "min()", "min($0)", "number");
			} else if (r.equals("json")) {
				addMem(pool, "parse()", "parse($0)", "any");
				addMem(pool, "stringify()", "stringify($0)", "string");
			} else if ("Array".equals(t)) {
				addMem(pool, "length", "length", "number");
				addMem(pool, "push()", "push($0)", "number");
				addMem(pool, "pop()", "pop()", "T?");
				addMem(pool, "map()", "map((item) => $0)", "Array");
				addMem(pool, "filter()", "filter((item) => $0)", "Array");
				addMem(pool, "find()", "find((item) => $0)", "T?");
				addMem(pool, "reduce()", "reduce((acc, cur) => $0, 0)", "any");
				addMem(pool, "forEach()", "forEach((item) => {\n\t$0\n})", "void");
				addMem(pool, "includes()", "includes($0)", "boolean");
				addMem(pool, "join()", "join('$0')", "string");
			} else if ("Element".equals(t)) {
				addMem(pool, "textContent", "textContent = '$0'", "string");
				addMem(pool, "innerHTML", "innerHTML = '$0'", "string");
				addMem(pool, "value", "value", "string");
				addMem(pool, "classList.add()", "classList.add('$0')", "DOMTokenList");
				addMem(pool, "classList.toggle()", "classList.toggle('$0')", "DOMTokenList");
				addMem(pool, "setAttribute()", "setAttribute('$0', '')", "void");
				addMem(pool, "addEventListener()", "addEventListener('$0', (e) => {\n\t\n})", "void");
				addMem(pool, "querySelector()", "querySelector('$0')", "Element");
			} else if ("Response".equals(t)) {
				addMem(pool, "ok", "ok", "boolean");
				addMem(pool, "status", "status", "number");
				addMem(pool, "json()", "json()", "Promise");
				addMem(pool, "text()", "text()", "Promise<string>");
			} else {
				addMem(pool, "length", "length", "number");
				addMem(pool, "forEach()", "forEach((item) => {\n\t$0\n})", "void");
				addMem(pool, "map()", "map((item) => $0)", "Array");
				addMem(pool, "filter()", "filter((item) => $0)", "Array");
				addMem(pool, "push()", "push($0)", "number");
				addMem(pool, "trim()", "trim()", "string");
				addMem(pool, "split()", "split('$0')", "Array");
				addMem(pool, "addEventListener()", "addEventListener('$0', (e) => {\n\t\n})", "void");
				addMem(pool, "textContent", "textContent = '$0'", "string");
				addMem(pool, "innerHTML", "innerHTML = '$0'", "string");
				addMem(pool, "classList", "classList.toggle('$0')", "DOMTokenList");
				addMem(pool, "value", "value", "string");
			}
		} else if (lang == Lang.PY) {
			addMem(pool, "append()", "append($0)", "list");
			addMem(pool, "extend()", "extend($0)", "list");
			addMem(pool, "pop()", "pop($0)", "item");
			addMem(pool, "strip()", "strip()", "str");
			addMem(pool, "split()", "split($0)", "list");
			addMem(pool, "join()", "join($0)", "str");
			addMem(pool, "lower()", "lower()", "str");
			addMem(pool, "upper()", "upper()", "str");
			addMem(pool, "replace()", "replace($0)", "str");
			addMem(pool, "get()", "get($0)", "dict");
			addMem(pool, "keys()", "keys()", "dict");
			addMem(pool, "values()", "values()", "dict");
			addMem(pool, "items()", "items()", "dict");
		} else if (lang == Lang.JAVA || lang == Lang.KOTLIN) {
			if (r.equals("log")) {
				addMem(pool, "d()", "d(\"TAG\", \"$0\")", "Debug");
				addMem(pool, "i()", "i(\"TAG\", \"$0\")", "Info");
				addMem(pool, "w()", "w(\"TAG\", \"$0\")", "Warn");
				addMem(pool, "e()", "e(\"TAG\", \"$0\")", "Error");
			} else if (r.equals("toast")) {
				addMem(pool, "makeText()", "makeText(this, \"$0\", Toast.LENGTH_SHORT).show()", "Toast");
			} else if (r.equals("system")) {
				addMem(pool, "out.println()", "out.println($0)", "void");
				addMem(pool, "currentTimeMillis()", "currentTimeMillis()", "long");
			} else if (r.equals("out")) {
				addMem(pool, "println()", "println($0)", "void");
				addMem(pool, "print()", "print($0)", "void");
			} else if (r.equals("r")) {
				addMem(pool, "id", "id.$0", "res");
				addMem(pool, "layout", "layout.$0", "res");
				addMem(pool, "drawable", "drawable.$0", "res");
				addMem(pool, "string", "string.$0", "res");
				addMem(pool, "color", "color.$0", "res");
			} else if (r.equals("color")) {
				addMem(pool, "parseColor()", "parseColor(\"#$0\")", "int");
				addMem(pool, "WHITE", "WHITE", "int");
				addMem(pool, "BLACK", "BLACK", "int");
				addMem(pool, "TRANSPARENT", "TRANSPARENT", "int");
			} else if (r.equals("collections")) {
				addMem(pool, "sort()", "sort($0)", "void");
				addMem(pool, "reverse()", "reverse($0)", "void");
				addMem(pool, "emptyList()", "emptyList()", "List");
			} else if ("String".equals(t)) {
				addMem(pool, lang == Lang.KOTLIN ? "length" : "length()", lang == Lang.KOTLIN ? "length" : "length()", "int");
				addMem(pool, "isEmpty()", "isEmpty()", "boolean");
				addMem(pool, "trim()", "trim()", "String");
				addMem(pool, "substring()", "substring($0)", "String");
				addMem(pool, "split()", "split(\"$0\")", lang == Lang.KOTLIN ? "List" : "String[]");
				addMem(pool, "replace()", "replace(\"$0\", \"\")", "String");
				addMem(pool, "contains()", "contains(\"$0\")", "boolean");
				addMem(pool, "startsWith()", "startsWith(\"$0\")", "boolean");
				if (lang == Lang.KOTLIN) {
					addMem(pool, "lowercase()", "lowercase()", "String");
					addMem(pool, "uppercase()", "uppercase()", "String");
					addMem(pool, "toIntOrNull()", "toIntOrNull()", "Int?");
				} else {
					addMem(pool, "toLowerCase()", "toLowerCase(Locale.ROOT)", "String");
					addMem(pool, "equals()", "equals($0)", "boolean");
				}
			} else if ("StringBuilder".equals(t)) {
				addMem(pool, "append()", "append($0)", "StringBuilder");
				addMem(pool, "insert()", "insert(0, $0)", "StringBuilder");
				addMem(pool, "toString()", "toString()", "String");
				addMem(pool, lang == Lang.KOTLIN ? "length" : "length()", lang == Lang.KOTLIN ? "length" : "length()", "int");
				if (lang == Lang.KOTLIN) addMem(pool, "clear()", "clear()", "StringBuilder");
			} else if ("List".equals(t)) {
				addMem(pool, lang == Lang.KOTLIN ? "size" : "size()", lang == Lang.KOTLIN ? "size" : "size()", "int");
				addMem(pool, "add()", "add($0)", "boolean");
				addMem(pool, "get()", "get($0)", "T");
				addMem(pool, "isEmpty()", "isEmpty()", "boolean");
				addMem(pool, "contains()", "contains($0)", "boolean");
				addMem(pool, "clear()", "clear()", "void");
				if (lang == Lang.KOTLIN) {
					addMem(pool, "forEach { }", "forEach { $0 }", "Unit");
					addMem(pool, "map { }", "map { $0 }", "List");
					addMem(pool, "filter { }", "filter { $0 }", "List");
					addMem(pool, "firstOrNull()", "firstOrNull()", "T?");
					addMem(pool, "joinToString()", "joinToString(\"$0\")", "String");
				}
			} else if ("Map".equals(t)) {
				addMem(pool, lang == Lang.KOTLIN ? "size" : "size()", lang == Lang.KOTLIN ? "size" : "size()", "int");
				addMem(pool, "put()", "put($0)", "V?");
				addMem(pool, "get()", "get($0)", "V?");
				addMem(pool, "containsKey()", "containsKey($0)", "boolean");
				addMem(pool, "remove()", "remove($0)", "V?");
				addMem(pool, lang == Lang.KOTLIN ? "keys" : "keySet()", lang == Lang.KOTLIN ? "keys" : "keySet()", "Set");
				addMem(pool, "isEmpty()", "isEmpty()", "boolean");
			} else if ("Intent".equals(t)) {
				addMem(pool, "putExtra()", "putExtra(\"$0\", \"\")", "Intent");
				addMem(pool, "getStringExtra()", "getStringExtra(\"$0\")", "String?");
				addMem(pool, "getIntExtra()", "getIntExtra(\"$0\", 0)", "int");
				addMem(pool, "getBooleanExtra()", "getBooleanExtra(\"$0\", false)", "boolean");
				addMem(pool, "addFlags()", "addFlags(Intent.$0)", "Intent");
			} else if ("SharedPreferences".equals(t)) {
				addMem(pool, "getString()", "getString(\"$0\", \"\")", "String?");
				addMem(pool, "getInt()", "getInt(\"$0\", 0)", "int");
				addMem(pool, "getBoolean()", "getBoolean(\"$0\", false)", "boolean");
				addMem(pool, "edit()", "edit().putString(\"$0\", \"\").apply()", "Editor");
				addMem(pool, "contains()", "contains(\"$0\")", "boolean");
			} else if ("JSONObject".equals(t)) {
				addMem(pool, "optString()", "optString(\"$0\")", "String");
				addMem(pool, "optInt()", "optInt(\"$0\", 0)", "int");
				addMem(pool, "optBoolean()", "optBoolean(\"$0\", false)", "boolean");
				addMem(pool, "put()", "put(\"$0\", \"\")", "JSONObject");
				addMem(pool, "has()", "has(\"$0\")", "boolean");
				addMem(pool, "getJSONArray()", "getJSONArray(\"$0\")", "JSONArray");
			} else if ("JSONArray".equals(t)) {
				addMem(pool, "length()", "length()", "int");
				addMem(pool, "getJSONObject()", "getJSONObject($0)", "JSONObject");
				addMem(pool, "optString()", "optString($0)", "String");
				addMem(pool, "put()", "put($0)", "JSONArray");
			} else if ("File".equals(t)) {
				addMem(pool, "exists()", "exists()", "boolean");
				addMem(pool, "isFile()", "isFile()", "boolean");
				addMem(pool, "mkdirs()", "mkdirs()", "boolean");
				if (lang == Lang.KOTLIN) {
					addMem(pool, "readText()", "readText()", "String");
					addMem(pool, "writeText()", "writeText($0)", "Unit");
				}
				addMem(pool, "listFiles()", "listFiles()", "File[]");
				addMem(pool, "delete()", "delete()", "boolean");
			} else if ("View".equals(t) || "TextView".equals(t) || "Button".equals(t) || "EditText".equals(t) || "RecyclerView".equals(t)) {
				if ("TextView".equals(t) || "Button".equals(t) || "EditText".equals(t)) {
					addMem(pool, lang == Lang.KOTLIN ? "text" : "setText()", lang == Lang.KOTLIN ? "text = \"$0\"" : "setText(\"$0\")", "CharSequence");
					if ("EditText".equals(t)) {
						addMem(pool, "getText().toString()", lang == Lang.KOTLIN ? "text.toString()" : "getText().toString()", "String");
					}
				}
				if ("RecyclerView".equals(t)) {
					addMem(pool, "layoutManager", "layoutManager = LinearLayoutManager($0)", "LayoutManager");
					addMem(pool, "adapter", "adapter = $0", "Adapter");
				}
				addMem(pool, "setOnClickListener()", lang == Lang.KOTLIN ? "setOnClickListener { $0 }" : "setOnClickListener(v -> $0)", "void");
				addMem(pool, "setVisibility()", lang == Lang.KOTLIN ? "visibility = View.$0" : "setVisibility(View.$0)", "void");
				addMem(pool, "post()", lang == Lang.KOTLIN ? "post { $0 }" : "post(() -> $0)", "boolean");
			} else if ("Context".equals(t)) {
				addMem(pool, "getString()", "getString(R.string.$0)", "String");
				addMem(pool, "getSharedPreferences()", "getSharedPreferences(\"$0\", Context.MODE_PRIVATE)", "SharedPreferences");
				addMem(pool, "startActivity()", "startActivity($0)", "void");
				addMem(pool, "findViewById()", "findViewById(R.id.$0)", "View");
				addMem(pool, lang == Lang.KOTLIN ? "filesDir" : "getFilesDir()", lang == Lang.KOTLIN ? "filesDir" : "getFilesDir()", "File");
			} else {
				addMem(pool, "length", lang == Lang.KOTLIN ? "length" : "length()", "int");
				addMem(pool, "size()", lang == Lang.KOTLIN ? "size" : "size()", "int");
				addMem(pool, "add()", "add($0)", "boolean");
				addMem(pool, "get()", "get($0)", "T");
				addMem(pool, "isEmpty()", "isEmpty()", "boolean");
				addMem(pool, "equals()", "equals($0)", "boolean");
				addMem(pool, "toString()", "toString()", "String");
				addMem(pool, "setText()", "setText($0)", "void");
				addMem(pool, "setVisibility()", "setVisibility(View.$0)", "void");
				addMem(pool, "setOnClickListener()", lang == Lang.KOTLIN ? "setOnClickListener { $0 }" : "setOnClickListener(v -> $0)", "void");
				addMem(pool, "substring()", "substring($0)", "String");
				addMem(pool, "trim()", "trim()", "String");
				addMem(pool, "contains()", "contains($0)", "boolean");
				if (lang == Lang.KOTLIN) {
					addMem(pool, "let { }", "let { $0 }", "scope");
					addMem(pool, "apply { }", "apply { $0 }", "scope");
					addMem(pool, "also { }", "also { $0 }", "scope");
					addMem(pool, "map { }", "map { $0 }", "List");
					addMem(pool, "filter { }", "filter { $0 }", "List");
					addMem(pool, "forEach { }", "forEach { $0 }", "Unit");
				}
			}
		}

		for (Item it : pool) {
			if (lp.length() == 0 || it.label.toLowerCase(Locale.ROOT).startsWith(lp) || it.insert.toLowerCase(Locale.ROOT).startsWith(lp)) {
				out.add(it);
				if (out.size() >= max) break;
			}
		}
		if (out.size() < max && lp.length() >= 2) {
			for (Item it : pool) {
				if (out.size() >= max) break;
				if (!out.contains(it) && (it.label.toLowerCase(Locale.ROOT).contains(lp) || isSubsequence(lp, it.label.toLowerCase(Locale.ROOT)))) {
					out.add(it);
				}
			}
		}
		return out;
	}

	private static void addMem(ArrayList<Item> pool, String label, String insert, String detail) {
		pool.add(new Item(label, insert, MEMBER, detail, ""));
	}

	// ------------------------------------------------------------------ Parameter Hints & Quick Docs

	static final class ParamHint {
		final String name;
		final String signature;
		final String doc;
		final int activeParamIndex;

		ParamHint(String name, String signature, String doc) {
			this(name, signature, doc, 0);
		}

		ParamHint(String name, String signature, String doc, int activeParamIndex) {
			this.name = name;
			this.signature = signature;
			this.doc = doc;
			this.activeParamIndex = Math.max(0, activeParamIndex);
		}

		ParamHint withParamIndex(int idx) {
			return new ParamHint(name, signature, doc, idx);
		}
	}

	private static final HashMap<String, ParamHint> PARAM_DOCS = buildParamDocs();

	private static HashMap<String, ParamHint> buildParamDocs() {
		HashMap<String, ParamHint> m = new HashMap<String, ParamHint>();
		putDoc(m, "println", "println(message: Any?)", "Prints message followed by a newline to stdout.");
		putDoc(m, "print", "print(message: Any?)", "Prints value to stdout without a newline.");
		putDoc(m, "Log.d", "Log.d(tag: String, msg: String)", "Writes a debug message to Logcat.");
		putDoc(m, "Log.e", "Log.e(tag: String, msg: String, tr?: Throwable)", "Writes an error message to Logcat.");
		putDoc(m, "Log.i", "Log.i(tag: String, msg: String)", "Writes an info message to Logcat.");
		putDoc(m, "Log.w", "Log.w(tag: String, msg: String)", "Writes a warning message to Logcat.");
		putDoc(m, "Toast.makeText", "Toast.makeText(context: Context, text: CharSequence, duration: Int)", "Shows a brief popup message (LENGTH_SHORT / LENGTH_LONG).");
		putDoc(m, "makeText", "Toast.makeText(context: Context, text: CharSequence, duration: Int)", "Creates a standard Android Toast popup.");
		putDoc(m, "findViewById", "findViewById<T>(@IdRes id: Int): T", "Looks up a View from the inflated layout by its R.id.");
		putDoc(m, "setContentView", "setContentView(@LayoutRes layoutResID: Int)", "Inflates an XML layout as the Activity root view.");
		putDoc(m, "startActivity", "startActivity(intent: Intent, options?: Bundle)", "Launches another Activity screen.");
		putDoc(m, "Intent", "Intent(packageContext: Context, cls: Class<?>)", "Creates an explicit Intent targeting an Android component.");
		putDoc(m, "putExtra", "putExtra(name: String, value: Any)", "Attaches a key-value payload to an Intent.");
		putDoc(m, "getSharedPreferences", "getSharedPreferences(name: String, mode: Int)", "Opens a private key-value store (MODE_PRIVATE).");
		putDoc(m, "putString", "putString(key: String, value: String?): Editor", "Stores a string entry inside SharedPreferences.Editor.");
		putDoc(m, "getString", "getString(key: String, defValue: String?): String?", "Reads a string value or resource string by id.");
		putDoc(m, "String.format", "String.format(locale: Locale, format: String, ...args)", "Formats values into a template string.");
		putDoc(m, "setOnClickListener", "setOnClickListener(l: (View) -> Unit)", "Registers a tap callback on this View.");
		putDoc(m, "Text", "Text(text: String, modifier: Modifier, color: Color, fontSize: TextUnit)", "Jetpack Compose label rendering Material text.");
		putDoc(m, "Button", "Button(onClick: () -> Unit, modifier: Modifier, enabled: Boolean, content)", "Jetpack Compose filled Material 3 button.");
		putDoc(m, "Card", "Card(modifier: Modifier, shape: Shape, colors: CardColors, content)", "Material 3 container card in Jetpack Compose.");
		putDoc(m, "Scaffold", "Scaffold(modifier: Modifier, topBar, bottomBar, floatingActionButton, content)", "Material 3 top-level layout scaffold in Compose.");
		putDoc(m, "TextField", "TextField(value: String, onValueChange: (String) -> Unit, label, modifier)", "Material 3 editable text input in Compose.");
		putDoc(m, "LaunchedEffect", "LaunchedEffect(key1: Any?, block: suspend CoroutineScope.() -> Unit)", "Runs a side-effect coroutine scoped to composition.");
		putDoc(m, "remember", "remember(key1: Any?, calculation: () -> T): T", "Caches computed state across recompositions.");
		putDoc(m, "Column", "Column(modifier: Modifier, verticalArrangement, horizontalAlignment, content)", "Lays out children vertically in Compose.");
		putDoc(m, "Row", "Row(modifier: Modifier, horizontalArrangement, verticalAlignment, content)", "Lays out children horizontally in Compose.");
		putDoc(m, "LazyColumn", "LazyColumn(modifier: Modifier, state: LazyListState, content)", "Vertically scrolling list that only composes visible items.");
		putDoc(m, "padding", "Modifier.padding(horizontal: Dp, vertical: Dp)", "Applies inner spacing around a Composable.");
		putDoc(m, "listOf", "listOf(vararg elements: T): List<T>", "Creates an immutable read-only Kotlin list.");
		putDoc(m, "mutableListOf", "mutableListOf(vararg elements: T): MutableList<T>", "Creates a modifiable Kotlin ArrayList.");
		putDoc(m, "console.log", "console.log(...data: any[]): void", "Logs values to the browser/preview console.");
		putDoc(m, "console.error", "console.error(...data: any[]): void", "Logs an error message to the console.");
		putDoc(m, "getElementById", "document.getElementById(id: string): Element | null", "Finds the first DOM element matching id.");
		putDoc(m, "querySelector", "document.querySelector(selector: string): Element | null", "Finds the first DOM element matching a CSS selector.");
		putDoc(m, "addEventListener", "target.addEventListener(type, listener, options?)", "Attaches an event handler (e.g. 'click', 'input').");
		putDoc(m, "fetch", "fetch(url: string, init?: RequestInit): Promise<Response>", "Performs an async HTTP request.");
		putDoc(m, "setTimeout", "setTimeout(handler, delayMs?: number): number", "Runs a callback once after delayMs milliseconds.");
		putDoc(m, "JSON.parse", "JSON.parse(text: string): any", "Parses a JSON string into a JavaScript value.");
		putDoc(m, "JSON.stringify", "JSON.stringify(value, replacer?, space?): string", "Serializes a JavaScript value to JSON text.");
		putDoc(m, "range", "range(start, stop, step)", "Generates a sequence of integers for loops.");
		putDoc(m, "len", "len(obj) -> int", "Returns the length/item count of a sequence or mapping.");
		putDoc(m, "open", "open(file, mode='r', encoding=None)", "Opens a file and returns a file object.");
		return m;
	}

	private static void putDoc(HashMap<String, ParamHint> m, String key, String sig, String doc) {
		m.put(key.toLowerCase(Locale.ROOT), new ParamHint(key, sig, doc, 0));
	}

	/** Detects if the caret is inside a known function/method call and returns its signature tooltip. */
	static ParamHint hintFor(Lang lang, CharSequence text, int caret) {
		return hintFor(lang, text, caret, null);
	}

	/** Detects active call signature + active parameter index from built-in docs or project symbols. */
	static ParamHint hintFor(Lang lang, CharSequence text, int caret, List<Item> projectSymbols) {
		if (text == null || caret <= 0 || lang == Lang.PLAIN || lang == Lang.MD || lang == Lang.JSON || lang == Lang.XML || lang == Lang.HTML || lang == Lang.CSS) {
			return null;
		}
		int pos = Math.min(caret, text.length());
		int depth = 0;
		int commas = 0;
		boolean inStr = false;
		char quote = 0;
		int limit = Math.max(0, pos - 220);
		for (int i = pos - 1; i >= limit; i--) {
			char c = text.charAt(i);
			if (inStr) {
				if (c == quote && (i == 0 || text.charAt(i - 1) != '\\')) inStr = false;
				continue;
			}
			if (c == '"' || c == '\'') {
				inStr = true;
				quote = c;
				continue;
			}
			if (c == ')' || c == ']' || c == '}') {
				depth++;
			} else if (c == ',' && depth == 0) {
				commas++;
			} else if (c == '(') {
				if (depth == 0) {
					int end = i;
					while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) end--;
					int start = end;
					while (start > 0 && (Character.isJavaIdentifierPart(text.charAt(start - 1)) || text.charAt(start - 1) == '.')) start--;
					if (end <= start) return null;
					String full = text.subSequence(start, end).toString();
					ParamHint hit = PARAM_DOCS.get(full.toLowerCase(Locale.ROOT));
					if (hit != null) return hit.withParamIndex(commas);
					int dot = full.lastIndexOf('.');
					String tail = (dot > 0 && dot + 1 < full.length()) ? full.substring(dot + 1) : full;
					hit = PARAM_DOCS.get(tail.toLowerCase(Locale.ROOT));
					if (hit != null) return hit.withParamIndex(commas);
					if (projectSymbols != null && !projectSymbols.isEmpty()) {
						String lowTail = tail.toLowerCase(Locale.ROOT) + "(";
						for (Item it : projectSymbols) {
							if (it != null && it.kind == SYMBOL && it.label != null
									&& it.label.toLowerCase(Locale.ROOT).startsWith(lowTail)) {
								return new ParamHint(tail, it.label, it.detail == null || it.detail.isEmpty() ? "Project method" : "Defined in " + it.detail, commas);
							}
						}
					}
					return null;
				}
				depth--;
			} else if (c == ';') {
				return null;
			}
		}
		return null;
	}

	/**
	 * Scans Java and Kotlin source files inside projectRoot to collect project-wide classes,
	 * interfaces, objects, and functions for completion and auto-import.
	 */
	static ArrayList<Item> scanProjectSymbols(File projectRoot) {
		return scanProjectSymbols(projectRoot, null);
	}

	/**
	 * Scans live open buffers + project Java/Kotlin/XML files to collect classes, functions,
	 * fields, XML IDs, and layout names for project-aware autocomplete and auto-import.
	 */
	static ArrayList<Item> scanProjectSymbols(File projectRoot, Map<File, String> openOverrides) {
		ArrayList<Item> out = new ArrayList<Item>();
		if (projectRoot == null || !projectRoot.isDirectory()) return out;
		ArrayList<File> files = new ArrayList<File>();
		walkProjectFiles(projectRoot, files, 300);
		if (openOverrides != null) {
			for (File extra : openOverrides.keySet()) {
				if (extra != null && !files.contains(extra)) files.add(0, extra);
			}
		}
		HashSet<String> seen = new HashSet<String>();
		for (File f : files) {
			String name = f.getName();
			String low = name.toLowerCase(Locale.ROOT);
			String text = textForFile(f, openOverrides);
			if (text == null || text.length() == 0) continue;
			if (low.endsWith(".xml")) {
				String normPath = f.getPath().replace('\\', '/');
				if (normPath.contains("/res/layout")) {
					int dot = name.lastIndexOf('.');
					String stem = dot > 0 ? name.substring(0, dot) : name;
					if (stem.length() >= 2 && seen.add("L:" + stem)) {
						out.add(new Item(stem, stem, SYMBOL, "layout XML", ""));
					}
				}
				List<CodeOutline.Symbol> syms = CodeOutline.extract(text, Lang.XML);
				for (CodeOutline.Symbol sym : syms) {
					String id = sym.name == null ? "" : sym.name.trim();
					if (id.startsWith("@+id/")) id = id.substring(5);
					else if (id.startsWith("@id/")) id = id.substring(4);
					if (id.length() >= 2 && isValidIdentifier(id) && seen.add("X:" + id)) {
						out.add(new Item(id, id, SYMBOL, "R.id · " + name, ""));
					}
				}
				continue;
			}
			if (!low.endsWith(".java") && !low.endsWith(".kt") && !low.endsWith(".kts")) continue;
			Lang l = low.endsWith(".kt") || low.endsWith(".kts") ? Lang.KOTLIN : Lang.JAVA;
			String pkg = extractPackage(text);
			List<CodeOutline.Symbol> syms = CodeOutline.extract(text, l);
			for (CodeOutline.Symbol sym : syms) {
				if (sym.kind == CodeOutline.KIND_TYPE) {
					String simple = sym.name;
					if (simple.contains(" ") || simple.length() < 2) continue;
					String fqn = pkg.length() > 0 ? pkg + "." + simple : "";
					if (seen.add("T:" + simple + ":" + fqn)) {
						out.add(new Item(simple, simple, CLASS, pkg.length() > 0 ? pkg : name, fqn));
					}
				} else if (sym.kind == CodeOutline.KIND_FUNC && sym.depth <= 1) {
					String raw = sym.name;
					int paren = raw.indexOf('(');
					String simple = paren > 0 ? raw.substring(0, paren) : raw;
					if (simple.length() < 2 || simple.equals("onCreate") || simple.equals("toString") || simple.equals("hashCode") || simple.equals("equals")) continue;
					String insert = paren > 0 ? simple + "()" : simple;
					if (seen.add("F:" + simple)) {
						out.add(new Item(raw, insert, SYMBOL, name, ""));
					}
				} else if (sym.kind == CodeOutline.KIND_FIELD && sym.depth <= 1) {
					String simple = sym.name;
					if (simple.length() >= 2 && isValidIdentifier(simple) && seen.add("V:" + simple)) {
						out.add(new Item(simple, simple, SYMBOL, name, ""));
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
