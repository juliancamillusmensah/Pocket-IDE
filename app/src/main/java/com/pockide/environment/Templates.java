package com.pockide.environment;

import java.io.File;

/** Starter projects. Each template is a flat list of {relativePath, content} pairs. */
final class Templates {
	private Templates() {}

	static final int ANDROID_BASE = 6;
	static final int DEFAULT_ANDROID = 6;

	static final int CAT_ALL = 0;
	static final int CAT_ANDROID = 1;
	static final int CAT_WEB = 2;
	static final int CAT_CODE = 3;
	static final String[] CAT_NAMES = {"All", "Android", "Web", "Code"};

	static final String[] NAMES = {
			"HTML + CSS + JS",
			"Interactive app (todo)",
			"Java console",
			"Kotlin console",
			"Python script",
			"Blank",
			"Basic Views (Java)",
			"Android Navigation",
			"Android RecyclerView",
			"Android REST API",
			"Android Kotlin",
			"Android Java + Kotlin",
			"Jetpack Compose",
			"Basic Views (Kotlin)",
			"Music Player",
			"Calendar App",
			"Notes App",
			"Expression Compiler",
			"Calculator App"
	};

	static final String[] DESC = {
			"Three files: page, stylesheet, script",
			"Todo app with localStorage and a dark card UI",
			"Single Main.java with main()",
			"Single Main.kt with main()",
			"main.py with an entry-point guard",
			"Just a README",
			"Empty Views Activity in Java with XML layout & Material 3 (API 36)",
			"BottomNavigationView with Home, Explore, and Profile fragments",
			"RecyclerView list with custom Adapter, ViewHolder, and add/remove",
			"HttpURLConnection JSON client with background thread and loading UI",
			"Pure Kotlin AppCompatActivity starter with interactive counter UI",
			"Mixed MainActivity.kt calling Java GreetingHelper for interop",
			"Material 3 Compose UI with ComponentActivity, AppTheme & @Preview",
			"Empty Views Activity in Kotlin with XML layout & MaterialButton",
			"Playlist, seek bar, play/pause timer, shuffle & repeat controls",
			"Month grid, date selector & persistent events stored locally",
			"Searchable notes with category tags, pinning & JSON persistence",
			"Real lexer, AST parser, stack bytecode emitter & VM evaluator",
			"Dark-mode calculator with expression parser and instant results"
	};

	private static final String[] BADGES = {
			"Web · HTML/JS",
			"Web · App",
			"Java · CLI",
			"Kotlin · CLI",
			"Python · CLI",
			"Blank",
			"Java · Views",
			"Java · Navigation",
			"Java · List UI",
			"Java · Network",
			"Kotlin · Views",
			"Java + Kotlin",
			"Kotlin · Compose",
			"Kotlin · Views",
			"Java · Media App",
			"Java · Planner",
			"Java · Productivity",
			"Java · Compiler",
			"Java · Utility"
	};

	private static final String[] HIGHLIGHTS = {
			"index.html · style.css · script.js",
			"localStorage persistence · Dark card UI",
			"Main.java · Console stdout",
			"Main.kt · Console stdout",
			"main.py · __main__ guard",
			"README.md · Clean workspace",
			"AppCompatActivity · activity_main.xml · Material 3",
			"BottomNavigationView · 3 Fragments · Menu XML",
			"RecyclerView · ItemAdapter · ViewHolder · Add/Remove",
			"ExecutorService · HttpURLConnection · JSON parser",
			"AppCompatActivity · Tap counter · Kotlin 2.0",
			"MainActivity.kt + GreetingHelper.java interop",
			"Compose BOM · Material 3 · AppTheme · No XML",
			"AppCompatActivity · MaterialButton · activity_main.xml",
			"Track queue · SeekBar · Handler playback · Shuffle/Repeat",
			"Interactive month grid · Event dialog · SharedPreferences",
			"Search · Tags · Pin to top · SharedPreferences JSON",
			"Lexer.java · Recursive-descent AST · Stack VM bytecode",
			"Expression parser · Keypad grid · Dark Material UI"
	};

	/** Curated display order placing featured apps & core starters first without altering canonical indices. */
	private static final int[] DISPLAY_ORDER = {
			6, 13, 12, 14, 15, 16, 17, 18, 7, 8, 9, 10, 11, 0, 1, 2, 3, 4, 5
	};

	static int[] displayOrder() {
		return DISPLAY_ORDER.clone();
	}

	static int categoryOf(int index) {
		if (isAndroid(index)) return CAT_ANDROID;
		if (index == 0 || index == 1) return CAT_WEB;
		return CAT_CODE;
	}

	static String badgeOf(int index) {
		return index >= 0 && index < BADGES.length ? BADGES[index] : "Template";
	}

	static String highlightsOf(int index) {
		return index >= 0 && index < HIGHLIGHTS.length ? HIGHLIGHTS[index] : "";
	}

	static boolean isAndroid(int index) {
		return index >= ANDROID_BASE;
	}

	static int androidVariant(int index) {
		return Math.max(0, index - ANDROID_BASE);
	}

	static void create(int index, File dir) {
		if (isAndroid(index)) {
			AndroidProject.create(dir, null, androidVariant(index));
			return;
		}
		dir.mkdirs();
		String[][] files = files(index);
		for (String[] f : files) Fs.write(new File(dir, f[0]), f[1]);
	}

	static String entry(int index, File dir) {
		return isAndroid(index) ? AndroidProject.entry(dir) : entry(index);
	}

	static String entry(int index) {
		return index <= 1 ? "index.html" : index == 2 ? "src/Main.java" : index == 3 ? "src/Main.kt" : index == 4 ? "main.py" : "README.md";
	}

	private static String[][] files(int i) {
		switch (i) {
			case 0:
				return new String[][]{
					{"index.html", "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n  <meta charset=\"UTF-8\">\n  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n  <title>My Site</title>\n  <link rel=\"stylesheet\" href=\"style.css\">\n</head>\n<body>\n  <h1 id=\"title\">Hello, Pocket IDE!</h1>\n  <button id=\"btn\">Tap me</button>\n  <script src=\"script.js\"></script>\n</body>\n</html>\n"},
					{"style.css", "body {\n  font-family: sans-serif;\n  text-align: center;\n  padding: 2rem;\n}\n\nbutton {\n  padding: 0.6rem 1.2rem;\n  font-size: 1rem;\n}\n"},
					{"script.js", "document.getElementById('btn').addEventListener('click', function () {\n  console.log('button clicked');\n  document.getElementById('title').textContent = 'It works!';\n});\n"}};
			case 1:
				return new String[][]{
					{"index.html", "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n  <meta charset=\"UTF-8\">\n  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n  <title>Todo</title>\n  <link rel=\"stylesheet\" href=\"css/app.css\">\n</head>\n<body>\n  <main class=\"card\">\n    <h1>Todo</h1>\n    <form id=\"form\">\n      <input id=\"input\" placeholder=\"Add a task\" autocomplete=\"off\">\n      <button>Add</button>\n    </form>\n    <ul id=\"list\"></ul>\n  </main>\n  <script src=\"js/app.js\"></script>\n</body>\n</html>\n"},
					{"css/app.css", ":root {\n  --bg: #101418;\n  --card: #1b2128;\n  --fg: #e6e6e6;\n  --accent: #3ddc84;\n}\n\nbody {\n  margin: 0;\n  min-height: 100vh;\n  display: flex;\n  align-items: center;\n  justify-content: center;\n  background: var(--bg);\n  color: var(--fg);\n  font-family: system-ui, sans-serif;\n}\n\n.card {\n  width: min(92vw, 420px);\n  background: var(--card);\n  padding: 1.2rem;\n  border-radius: 14px;\n}\n\nform { display: flex; gap: 8px; }\ninput { flex: 1; padding: 10px; border-radius: 8px; border: 0; }\nbutton { background: var(--accent); border: 0; border-radius: 8px; padding: 10px 14px; }\nli { padding: 8px 0; border-bottom: 1px solid #2a323b; cursor: pointer; }\nli.done { text-decoration: line-through; opacity: 0.5; }\n"},
					{"js/app.js", "const form = document.getElementById('form');\nconst input = document.getElementById('input');\nconst list = document.getElementById('list');\nlet tasks = JSON.parse(localStorage.getItem('tasks') || '[]');\n\nfunction render() {\n  list.innerHTML = '';\n  tasks.forEach((t, i) => {\n    const li = document.createElement('li');\n    li.textContent = t.text;\n    if (t.done) li.classList.add('done');\n    li.onclick = () => { t.done = !t.done; save(); };\n    list.appendChild(li);\n  });\n}\n\nfunction save() {\n  localStorage.setItem('tasks', JSON.stringify(tasks));\n  render();\n}\n\nform.addEventListener('submit', (e) => {\n  e.preventDefault();\n  if (!input.value.trim()) return;\n  tasks.push({ text: input.value.trim(), done: false });\n  input.value = '';\n  save();\n  console.log('tasks:', tasks.length);\n});\n\nrender();\n"}};
			case 2:
				return new String[][]{
					{"src/Main.java", "public class Main {\n    public static void main(String[] args) {\n        System.out.println(\"Hello, Java!\");\n    }\n}\n"}};
			case 3:
				return new String[][]{
					{"src/Main.kt", "fun main() {\n    println(\"Hello, Kotlin!\")\n}\n"}};
			case 4:
				return new String[][]{
					{"main.py", "def main():\n    print(\"Hello, Python!\")\n\n\nif __name__ == \"__main__\":\n    main()\n"}};
			default:
				return new String[][]{{"README.md", "# New project\n"}};
		}
	}
}
