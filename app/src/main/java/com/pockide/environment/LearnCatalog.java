package com.pockide.environment;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * Built-in coding curriculum for Kotlin, Java, HTML, CSS, JavaScript, and Python.
 * Each lesson includes an explanation, a runnable snippet, and a target filename for "Try in Editor".
 */
final class LearnCatalog {
	static final String PREFS = "pocketide_learn";

	static final class Track {
		final String id;
		final String name;
		final String tagline;
		final int accentColor;
		final String badge;
		final Lesson[] lessons;

		Track(String id, String name, String tagline, String badge, int accentColor, Lesson[] lessons) {
			this.id = id;
			this.name = name;
			this.tagline = tagline;
			this.badge = badge;
			this.accentColor = accentColor;
			this.lessons = lessons;
		}
	}

	static final class Lesson {
		final String id;
		final String title;
		final String level;
		final String summary;
		final String body;
		final String filename;
		final String code;

		Lesson(String id, String title, String level, String summary, String body, String filename, String code) {
			this.id = id;
			this.title = title;
			this.level = level;
			this.summary = summary;
			this.body = body;
			this.filename = filename;
			this.code = code;
		}
	}

	static final Track[] TRACKS = mergeTracks(buildTracks(), LearnExtras.extraTracks());

	private static Track[] mergeTracks(Track[] a, Track[] b) {
		Track[] out = new Track[a.length + b.length];
		System.arraycopy(a, 0, out, 0, a.length);
		System.arraycopy(b, 0, out, a.length, b.length);
		return out;
	}

	private LearnCatalog() {}

	static boolean isCompleted(Context ctx, String lessonId) {
		if (ctx == null || lessonId == null) return false;
		return ctx.getSharedPreferences(PREFS, 0).getBoolean("done_" + lessonId, false);
	}

	static void setCompleted(Context ctx, String lessonId, boolean done) {
		if (ctx == null || lessonId == null) return;
		boolean was = isCompleted(ctx, lessonId);
		ctx.getSharedPreferences(PREFS, 0).edit().putBoolean("done_" + lessonId, done).apply();
		if (done && !was) LearnProgress.addXp(ctx, 20);
	}

	static int completedCount(Context ctx, Track track) {
		int count = 0;
		for (Lesson l : track.lessons) if (isCompleted(ctx, l.id)) count++;
		return count;
	}

	static int totalCompleted(Context ctx) {
		int count = 0;
		for (Track t : TRACKS) count += completedCount(ctx, t);
		return count;
	}

	static int totalLessons() {
		int count = 0;
		for (Track t : TRACKS) count += t.lessons.length;
		return count;
	}

	static Track findTrack(String id) {
		for (Track t : TRACKS) if (t.id.equals(id)) return t;
		return TRACKS[0];
	}

	static List<Lesson> allLessons() {
		ArrayList<Lesson> out = new ArrayList<Lesson>();
		for (Track t : TRACKS) for (Lesson l : t.lessons) out.add(l);
		return out;
	}

	private static Track[] buildTracks() {
		return new Track[]{
				new Track(
						"kotlin",
						"Kotlin",
						"Modern Android & Jetpack Compose",
						"KT",
						0xFFA97BFF,
						new Lesson[]{
								new Lesson(
										"kt_1",
										"Variables & Null Safety",
										"Beginner",
										"Immutable val, mutable var, and safe ?. calls",
										"Use val whenever a value should not change, and var when it must. Types ending in ? can hold null; use ?. or ?: to avoid NullPointerException.",
										"src/Main.kt",
										"fun main() {\n"
												+ "    val appName = \"Pocket IDE\"\n"
												+ "    var version = 2.2\n"
												+ "    version += 0.1\n\n"
												+ "    val nickname: String? = null\n"
												+ "    println(\"App: $appName v$version\")\n"
												+ "    println(\"User: ${nickname ?: \"Developer\"}\")\n"
												+ "}\n"
								),
								new Lesson(
										"kt_2",
										"Control Flow & when",
										"Beginner",
										"Replace long if/else chains with expressive when",
										"Kotlin's if and when are expressions that return values. Ranges like 90..100 make grading and state checks easy to read.",
										"src/Main.kt",
										"fun grade(score: Int): String = when (score) {\n"
												+ "    in 90..100 -> \"A\"\n"
												+ "    in 80..89 -> \"B\"\n"
												+ "    in 70..79 -> \"C\"\n"
												+ "    else -> \"Keep practicing\"\n"
												+ "}\n\n"
												+ "fun main() {\n"
												+ "    for (s in listOf(95, 82, 68)) {\n"
												+ "        println(\"Score $s -> ${grade(s)}\")\n"
												+ "    }\n"
												+ "}\n"
								),
								new Lesson(
										"kt_3",
										"Data Classes & Collections",
										"Intermediate",
										"Model records concisely and transform lists",
										"A data class automatically generates equals(), hashCode(), toString(), and copy(). Combine it with filter and map for expressive data pipelines.",
										"src/Main.kt",
										"data class Track(val title: String, val sec: Int)\n\n"
												+ "fun main() {\n"
												+ "    val tracks = listOf(\n"
												+ "        Track(\"Sunrise\", 185),\n"
												+ "        Track(\"Echo\", 242),\n"
												+ "        Track(\"Drift\", 160)\n"
												+ "    )\n"
												+ "    val longOnes = tracks.filter { it.sec >= 180 }.map { it.title }\n"
												+ "    println(\"Long tracks: $longOnes\")\n"
												+ "}\n"
								),
								new Lesson(
										"kt_4",
										"Functions & Lambdas",
										"Intermediate",
										"Pass behavior cleanly as trailing lambdas",
										"Kotlin lets you pass functions as parameters. When the last parameter is a lambda, place it outside the parentheses for clean DSL-style code used in Compose.",
										"src/Main.kt",
										"fun repeatAction(times: Int, action: (Int) -> Unit) {\n"
												+ "    for (i in 1..times) action(i)\n"
												+ "}\n\n"
												+ "fun main() {\n"
												+ "    repeatAction(3) { step ->\n"
												+ "        println(\"Compiling stage #$step...\")\n"
												+ "    }\n"
												+ "}\n"
								)
						}
				),
				new Track(
						"java",
						"Java",
						"Android SDK, OOP & Compilers",
						"JV",
						0xFFFF8C42,
						new Lesson[]{
								new Lesson(
										"jv_1",
										"Types & main() Entry Point",
										"Beginner",
										"Primitive types, Strings, and console output",
										"Every Java console app begins inside public static void main(String[] args). Primitives like int, double, and boolean are fast and strongly typed.",
										"src/Main.java",
										"public class Main {\n"
												+ "    public static void main(String[] args) {\n"
												+ "        String name = \"Pocket IDE\";\n"
												+ "        int lessons = 24;\n"
												+ "        boolean ready = true;\n"
												+ "        System.out.println(name + \" | lessons: \" + lessons + \" | ready: \" + ready);\n"
												+ "    }\n"
												+ "}\n"
								),
								new Lesson(
										"jv_2",
										"Classes & Encapsulation",
										"Beginner",
										"Build reusable blueprints with constructors & methods",
										"Fields store state and methods define behavior. Keep fields private or final when possible to make your objects predictable and easy to debug.",
										"src/Main.java",
										"public class Main {\n"
												+ "    static class Note {\n"
												+ "        private final String title;\n"
												+ "        private boolean pinned;\n"
												+ "        Note(String title) { this.title = title; }\n"
												+ "        void togglePin() { pinned = !pinned; }\n"
												+ "        @Override public String toString() {\n"
												+ "            return (pinned ? \"[PIN] \" : \"\") + title;\n"
												+ "        }\n"
												+ "    }\n\n"
												+ "    public static void main(String[] args) {\n"
												+ "        Note n = new Note(\"Learn Java\");\n"
												+ "        n.togglePin();\n"
												+ "        System.out.println(n);\n"
												+ "    }\n"
												+ "}\n"
								),
								new Lesson(
										"jv_3",
										"ArrayList, Loops & Maps",
										"Intermediate",
										"Store dynamic lists and key-value lookups",
										"Use ArrayList<T> for ordered dynamic data and HashMap<K, V> for instant key lookups—both power real Android adapters and caches.",
										"src/Main.java",
										"import java.util.*;\n\n"
												+ "public class Main {\n"
												+ "    public static void main(String[] args) {\n"
												+ "        Map<String, Integer> scores = new HashMap<>();\n"
												+ "        scores.put(\"Lexer\", 95);\n"
												+ "        scores.put(\"Parser\", 88);\n"
												+ "        for (Map.Entry<String, Integer> e : scores.entrySet()) {\n"
												+ "            System.out.println(e.getKey() + \" -> \" + e.getValue());\n"
												+ "        }\n"
												+ "    }\n"
												+ "}\n"
								),
								new Lesson(
										"jv_4",
										"Mini Tokenizer Pattern",
										"Intermediate",
										"How compilers split source text into tokens",
										"Every compiler starts with a lexer loop that scans characters and emits typed tokens. Try the Expression Compiler template to see the full AST + VM!",
										"src/Main.java",
										"public class Main {\n"
												+ "    public static void main(String[] args) {\n"
												+ "        String expr = \"12 + 34 * 2\";\n"
												+ "        for (String tok : expr.split(\" \")) {\n"
												+ "            String kind = tok.matches(\"\\\\d+\") ? \"NUMBER\" : \"OP\";\n"
												+ "            System.out.println(kind + \"(\" + tok + \")\");\n"
												+ "        }\n"
												+ "    }\n"
												+ "}\n"
								)
						}
				),
				new Track(
						"html",
						"HTML",
						"Structure the Web & Semantic UI",
						"H5",
						0xFFEF4444,
						new Lesson[]{
								new Lesson(
										"ht_1",
										"Document Boilerplate",
										"Beginner",
										"DOCTYPE, head metadata, and body content",
										"Every HTML5 page declares <!DOCTYPE html>, a responsive viewport meta tag for phones, and puts visible UI inside <body>.",
										"index.html",
										"<!DOCTYPE html>\n"
												+ "<html lang=\"en\">\n"
												+ "<head>\n"
												+ "  <meta charset=\"UTF-8\">\n"
												+ "  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n"
												+ "  <title>Hello Pocket IDE</title>\n"
												+ "</head>\n"
												+ "<body>\n"
												+ "  <h1>Hello, Web!</h1>\n"
												+ "  <p>Edit this page and tap Run to preview live.</p>\n"
												+ "</body>\n"
												+ "</html>\n"
								),
								new Lesson(
										"ht_2",
										"Semantic Layout Tags",
										"Beginner",
										"header, main, section, and footer elements",
										"Semantic tags describe the meaning of each area so browsers, search engines, and screen readers understand your page structure.",
										"index.html",
										"<!DOCTYPE html>\n<html><body style=\"font-family:sans-serif;padding:16px\">\n"
												+ "  <header><h2>Pocket IDE Blog</h2></header>\n"
												+ "  <main>\n"
												+ "    <section>\n"
												+ "      <h3>Building on Mobile</h3>\n"
												+ "      <p>Clean markup scales to every screen size.</p>\n"
												+ "    </section>\n"
												+ "  </main>\n"
												+ "  <footer><small>© 2026 Pocket IDE</small></footer>\n"
												+ "</body></html>\n"
								),
								new Lesson(
										"ht_3",
										"Forms & Accessible Inputs",
										"Intermediate",
										"Connect label elements with inputs and buttons",
										"Always pair inputs with a <label for=\"...\">. Use appropriate types like email, password, and number so mobile keyboards adapt automatically.",
										"index.html",
										"<!DOCTYPE html>\n<html><body style=\"font-family:sans-serif;padding:16px\">\n"
												+ "  <form onsubmit=\"event.preventDefault();alert('Saved!');\">\n"
												+ "    <label for=\"email\">Email</label><br>\n"
												+ "    <input id=\"email\" type=\"email\" placeholder=\"you@example.com\" required><br><br>\n"
												+ "    <button type=\"submit\">Join</button>\n"
												+ "  </form>\n"
												+ "</body></html>\n"
								),
								new Lesson(
										"ht_4",
										"Cards, Lists & Media",
										"Intermediate",
										"Combine lists and figures into a profile card",
										"Group related content inside <article> or <section> blocks with clean hierarchy using headings, paragraphs, and unordered lists.",
										"index.html",
										"<!DOCTYPE html>\n<html><body style=\"font-family:sans-serif;padding:16px;background:#0e1014;color:#f0f3f6\">\n"
												+ "  <article style=\"background:#181c24;padding:16px;border-radius:14px\">\n"
												+ "    <h2>Music Player</h2>\n"
												+ "    <ul>\n"
												+ "      <li>Midnight Echo — 3:15</li>\n"
												+ "      <li>Glass Horizon — 3:44</li>\n"
												+ "    </ul>\n"
												+ "  </article>\n"
												+ "</body></html>\n"
								)
						}
				),
				new Track(
						"css",
						"CSS",
						"Flexbox, Grid & Modern Glass UI",
						"CS",
						0xFF3B82F6,
						new Lesson[]{
								new Lesson(
										"cs_1",
										"Colors & Spacing Box Model",
										"Beginner",
										"Padding, border, margin, and rounded corners",
										"Every element is a box. Padding pushes content inward, border wraps it, and margin adds space outside between sibling cards.",
										"index.html",
										"<!DOCTYPE html>\n<html><head><style>\n"
												+ "body { background:#0e1014; color:#f0f3f6; font-family:sans-serif; padding:20px; }\n"
												+ ".card { background:#181c24; border:1px solid #2b3240; border-radius:16px; padding:18px; }\n"
												+ "</style></head><body>\n"
												+ "  <div class=\"card\"><h2>Glass Card</h2><p>Crisp spacing makes UI readable.</p></div>\n"
												+ "</body></html>\n"
								),
								new Lesson(
										"cs_2",
										"Flexbox Centering & Rows",
										"Beginner",
										"Align buttons and icons cleanly on one axis",
										"display: flex turns a container into a flexible row or column. justify-content spaces along the main axis; align-items aligns the cross axis.",
										"index.html",
										"<!DOCTYPE html>\n<html><head><style>\n"
												+ "body { margin:0; min-height:100vh; display:flex; align-items:center; justify-content:center; background:#0e1014; color:#fff; font-family:sans-serif; }\n"
												+ ".pill { padding:12px 24px; border-radius:999px; background:#ff6b35; font-weight:bold; }\n"
												+ "</style></head><body><div class=\"pill\">Centered with Flex</div></body></html>\n"
								),
								new Lesson(
										"cs_3",
										"Responsive CSS Grid",
										"Intermediate",
										"Build multi-column dashboards automatically",
										"Grid's repeat(auto-fit, minmax(120px, 1fr)) adapts columns smoothly across phones, foldables, and tablets with zero media queries.",
										"index.html",
										"<!DOCTYPE html>\n<html><head><style>\n"
												+ "body { background:#0e1014; font-family:sans-serif; padding:16px; }\n"
												+ ".grid { display:grid; grid-template-columns:repeat(2, 1fr); gap:12px; }\n"
												+ ".tile { background:#1b212b; color:#fff; padding:24px; border-radius:14px; text-align:center; }\n"
												+ "</style></head><body>\n"
												+ "  <div class=\"grid\"><div class=\"tile\">Kotlin</div><div class=\"tile\">Java</div><div class=\"tile\">HTML</div><div class=\"tile\">CSS</div></div>\n"
												+ "</body></html>\n"
								),
								new Lesson(
										"cs_4",
										"CSS Variables & Transitions",
										"Intermediate",
										"Theme colors once and animate hover/active states",
										"Custom properties (--accent) let you switch entire themes from :root. Smooth transitions elevate button taps and card states.",
										"index.html",
										"<!DOCTYPE html>\n<html><head><style>\n"
												+ ":root { --accent:#ff6b35; --bg:#0e1014; }\n"
												+ "body { background:var(--bg); display:flex; justify-content:center; padding:48px; }\n"
												+ "button { background:var(--accent); color:#fff; border:0; padding:14px 26px; border-radius:14px; font-size:16px; transition:transform .15s; }\n"
												+ "button:active { transform:scale(0.95); }\n"
												+ "</style></head><body><button>Tap Me</button></body></html>\n"
								)
						}
				),
				new Track(
						"js",
						"JavaScript",
						"DOM Interactivity & App Logic",
						"JS",
						0xFFFACC15,
						new Lesson[]{
								new Lesson(
										"js_1",
										"Variables & Arrow Functions",
										"Beginner",
										"const, let, template literals, and concise functions",
										"Prefer const by default and let when reassigning. Template literals use backticks (`) to interpolate variables directly inside strings.",
										"index.html",
										"<!DOCTYPE html>\n<html><body style=\"background:#0e1014;color:#f0f3f6;font-family:monospace;padding:16px\">\n"
												+ "<pre id=\"out\"></pre>\n<script>\n"
												+ "const greet = (name) => `Hello, ${name}!`;\n"
												+ "let count = 3;\n"
												+ "document.getElementById('out').textContent = `${greet('Developer')}\\nProjects: ${count}`;\n"
												+ "</script></body></html>\n"
								),
								new Lesson(
										"js_2",
										"DOM Events & State",
										"Beginner",
										"Update the UI dynamically when a user taps a button",
										"Grab elements with querySelector and respond to taps via addEventListener('click', ...). Keep your state in JS variables and re-render cleanly.",
										"index.html",
										"<!DOCTYPE html>\n<html><body style=\"background:#0e1014;color:#fff;font-family:sans-serif;text-align:center;padding:40px\">\n"
												+ "<h1 id=\"num\">0</h1>\n"
												+ "<button id=\"inc\" style=\"padding:12px 24px;border-radius:12px;border:0;background:#ff6b35;color:#fff\">+1</button>\n"
												+ "<script>\n"
												+ "let n = 0;\n"
												+ "document.querySelector('#inc').addEventListener('click', () => {\n"
												+ "  document.querySelector('#num').textContent = ++n;\n"
												+ "});\n</script></body></html>\n"
								),
								new Lesson(
										"js_3",
										"Arrays: map & filter",
										"Intermediate",
										"Transform lists without mutating the original",
										"filter() selects matching items and map() transforms each element into a new value—great for rendering dynamic search results.",
										"index.html",
										"<!DOCTYPE html>\n<html><body style=\"background:#0e1014;color:#7ee787;font-family:monospace;padding:16px\">\n"
												+ "<pre id=\"out\"></pre>\n<script>\n"
												+ "const langs = ['Kotlin', 'Java', 'HTML', 'CSS', 'Python'];\n"
												+ "const short = langs.filter(l => l.length <= 4).map(l => l.toUpperCase());\n"
												+ "document.getElementById('out').textContent = JSON.stringify(short, null, 2);\n"
												+ "</script></body></html>\n"
								),
								new Lesson(
										"js_4",
										"localStorage Persistence",
										"Intermediate",
										"Save user data locally between reloads",
										"Serialize objects with JSON.stringify() before storing in localStorage, and restore them with JSON.parse().",
										"index.html",
										"<!DOCTYPE html>\n<html><body style=\"background:#0e1014;color:#fff;font-family:sans-serif;padding:24px\">\n"
												+ "<input id=\"note\" placeholder=\"Type a note\">\n"
												+ "<button id=\"save\">Save</button><p id=\"shown\"></p>\n<script>\n"
												+ "const box = document.getElementById('note');\n"
												+ "const out = document.getElementById('shown');\n"
												+ "box.value = localStorage.getItem('demo_note') || '';\n"
												+ "out.textContent = 'Saved: ' + box.value;\n"
												+ "document.getElementById('save').onclick = () => {\n"
												+ "  localStorage.setItem('demo_note', box.value);\n"
												+ "  out.textContent = 'Saved: ' + box.value;\n"
												+ "};\n</script></body></html>\n"
								)
						}
				),
				new Track(
						"python",
						"Python",
						"Scripting, Data & Algorithms",
						"PY",
						0xFF10B981,
						new Lesson[]{
								new Lesson(
										"py_1",
										"Variables & f-Strings",
										"Beginner",
										"Clean readable syntax with zero boilerplate",
										"Python uses indentation instead of braces. Prefix strings with f to embed variables and expressions directly inside curly braces.",
										"main.py",
										"name = \"Pocket IDE\"\n"
												+ "lessons = 24\n"
												+ "print(f\"Welcome to {name}! You have {lessons} lessons ready.\")\n"
								),
								new Lesson(
										"py_2",
										"Lists & Comprehensions",
										"Beginner",
										"Build filtered lists in a single expressive line",
										"List comprehensions combine looping, mapping, and filtering into concise, readable Python code.",
										"main.py",
										"nums = [1, 2, 3, 4, 5, 6]\n"
												+ "squares = [n * n for n in nums if n % 2 == 0]\n"
												+ "print(\"Even squares:\", squares)\n"
								),
								new Lesson(
										"py_3",
										"Functions & Dictionaries",
										"Intermediate",
										"Organize reusable logic and key-value data",
										"Dictionaries map keys to values in O(1) average lookup time. Use .get(key, default) to avoid KeyError when a key is missing.",
										"main.py",
										"def summary(stats):\n"
												+ "    for lang, pct in stats.items():\n"
												+ "        print(f\"{lang:8s} -> {pct}%\")\n\n"
												+ "if __name__ == \"__main__\":\n"
												+ "    summary({\"Kotlin\": 100, \"Java\": 85, \"Python\": 70})\n"
								),
								new Lesson(
										"py_4",
										"Recursive Factorial & Stack",
										"Intermediate",
										"Understand base cases and recursive thinking",
										"Recursion breaks a problem into smaller versions of itself until hitting a base case—the same principle behind recursive-descent parsers.",
										"main.py",
										"def factorial(n):\n"
												+ "    if n <= 1:\n"
												+ "        return 1\n"
												+ "    return n * factorial(n - 1)\n\n"
												+ "print(\"5! =\", factorial(5))\n"
								)
						}
				)
		};
	}
}
