package com.pockide.environment;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Supplemental Learn Hub content:
 * 1. New Jetpack Compose and Android UI lesson tracks.
 * 2. End-of-lesson multiple-choice quizzes & auto-checked coding challenges.
 * 3. Step-by-step guided mini-app walkthroughs linked to real Pocket IDE templates.
 */
final class LearnExtras {
	static final class Quiz {
		final String question;
		final String[] options;
		final int correctIdx;
		final String explanation;

		Quiz(String question, String[] options, int correctIdx, String explanation) {
			this.question = question;
			this.options = options;
			this.correctIdx = correctIdx;
			this.explanation = explanation;
		}
	}

	static final class Challenge {
		final String prompt;
		final String starterHint;
		final String[] requiredTokens;

		Challenge(String prompt, String starterHint, String[] requiredTokens) {
			this.prompt = prompt;
			this.starterHint = starterHint;
			this.requiredTokens = requiredTokens;
		}

		boolean validate(String code) {
			if (code == null || code.trim().length() == 0) return false;
			String low = code.toLowerCase(Locale.ROOT);
			for (String tok : requiredTokens) {
				if (!low.contains(tok.toLowerCase(Locale.ROOT))) return false;
			}
			return true;
		}
	}

	static final class Walkthrough {
		final String id;
		final String title;
		final String subtitle;
		final int templateIndex;
		final String[] steps;

		Walkthrough(String id, String title, String subtitle, int templateIndex, String[] steps) {
			this.id = id;
			this.title = title;
			this.subtitle = subtitle;
			this.templateIndex = templateIndex;
			this.steps = steps;
		}
	}

	static final Walkthrough[] WALKTHROUGHS = {
			new Walkthrough(
					"wt_music",
					"Build a Music Player",
					"Track queue, SeekBar & playback timer",
					14,
					new String[]{
							"Create the Music Player template and open Track.java to review the model.",
							"Inspect activity_main.xml to see how SeekBar connects to elapsed/total labels.",
							"Trace Handler.postDelayed(ticker, 1000L) inside MainActivity.java to drive progress.",
							"Add a new Track entry to the queue array and build your APK!"
					}
			),
			new Walkthrough(
					"wt_calendar",
					"Build a Calendar App",
					"Month grid & SharedPreferences events",
					15,
					new String[]{
							"Open the Calendar App template and check activity_main.xml.",
							"Find render() in MainActivity.java to see how 7-column weekday rows are generated.",
							"Inspect addEventDialog() where events are saved as JSONArray per yyyy-MM-dd key.",
							"Long-press any event card to delete it cleanly and persist changes."
					}
			),
			new Walkthrough(
					"wt_notes",
					"Build a Notes App",
					"Search, tags, pinning & JSON store",
					16,
					new String[]{
							"Create the Notes App template and open NoteStore.java.",
							"Study how pinned notes sort above unpinned notes by updated timestamp.",
							"Check the live TextWatcher on search_input in MainActivity.java.",
							"Add a new tag like \"Study\" to the tags array and test filtering."
					}
			),
			new Walkthrough(
					"wt_compiler",
					"Build an Expression Compiler",
					"Lexer → AST → Stack VM bytecode",
					17,
					new String[]{
							"Open the Expression Compiler template and read Lexer.java (tokenizer).",
							"Trace precedence in MiniCompiler.java: parseExpr → parseTerm → parsePower → parsePrimary.",
							"Watch how each AST node emits stack instructions (PUSH, ADD, MUL, CALL).",
							"Add a new function like log() or max() inside executeVm() and recompile!"
					}
			)
	};

	private LearnExtras() {}

	static LearnCatalog.Track[] extraTracks() {
		return new LearnCatalog.Track[]{
				new LearnCatalog.Track(
						"compose",
						"Compose",
						"Declarative UI with Material 3",
						"JC",
						0xFF38BDF8,
						new LearnCatalog.Lesson[]{
								new LearnCatalog.Lesson(
										"cp_1",
										"Your First @Composable",
										"Beginner",
										"Build UI functions directly in Kotlin without XML",
										"In Jetpack Compose, UI is built by calling @Composable functions. Annotate with @Preview to inspect screens quickly and apply Modifier for padding and sizing.",
										"src/Greeting.kt",
										"@Composable\nfun Greeting(name: String) {\n"
												+ "    Column(modifier = Modifier.padding(16.dp)) {\n"
												+ "        Text(text = \"Hello, $name!\")\n"
												+ "        Text(text = \"Built with Pocket IDE\")\n"
												+ "    }\n"
												+ "}\n"
								),
								new LearnCatalog.Lesson(
										"cp_2",
										"State with remember",
										"Beginner",
										"Automatically recompose UI when data changes",
										"Use remember { mutableStateOf(...) } to keep state across recompositions. Whenever the state value changes, Compose redraws only the affected widgets.",
										"src/Counter.kt",
										"@Composable\nfun Counter() {\n"
												+ "    var count by remember { mutableStateOf(0) }\n"
												+ "    Button(onClick = { count++ }) {\n"
												+ "        Text(\"Taps: $count\")\n"
												+ "    }\n"
												+ "}\n"
								),
								new LearnCatalog.Lesson(
										"cp_3",
										"Rows, Columns & Spacing",
										"Intermediate",
										"Arrange cards cleanly with Arrangement.spacedBy",
										"Use Arrangement.spacedBy(8.dp) to space children evenly without manual spacer boilerplate, and Alignment.CenterVertically inside Rows.",
										"src/CardRow.kt",
										"@Composable\nfun ActionRow() {\n"
												+ "    Row(\n"
												+ "        horizontalArrangement = Arrangement.spacedBy(8.dp),\n"
												+ "        verticalAlignment = Alignment.CenterVertically\n"
												+ "    ) {\n"
												+ "        Text(\"Status\")\n"
												+ "        Button(onClick = {}) { Text(\"Run\") }\n"
												+ "    }\n"
												+ "}\n"
								),
								new LearnCatalog.Lesson(
										"cp_4",
										"Scrollable LazyColumn",
										"Intermediate",
										"Render large lists efficiently like RecyclerView",
										"LazyColumn only composes items currently visible on screen. Use items(list) inside its lambda to bind data models cleanly.",
										"src/SongList.kt",
										"@Composable\nfun SongList(songs: List<String>) {\n"
												+ "    LazyColumn {\n"
												+ "        items(songs) { title ->\n"
												+ "            Text(text = title, modifier = Modifier.padding(12.dp))\n"
												+ "        }\n"
												+ "    }\n"
												+ "}\n"
								)
						}
				),
				new LearnCatalog.Track(
						"android",
						"Android UI",
						"XML Layouts, Activities & Intents",
						"AX",
						0xFF22C55E,
						new LearnCatalog.Lesson[]{
								new LearnCatalog.Lesson(
										"ax_1",
										"Activity Lifecycle Basics",
										"Beginner",
										"Understand onCreate, onResume, and onDestroy",
										"onCreate() inflates your layout and initializes views. Always clean up timers, handlers, or listeners inside onDestroy() to avoid memory leaks.",
										"src/MainActivity.java",
										"public class MainActivity extends AppCompatActivity {\n"
												+ "    @Override\n"
												+ "    protected void onCreate(Bundle savedInstanceState) {\n"
												+ "        super.onCreate(savedInstanceState);\n"
												+ "        setContentView(R.layout.activity_main);\n"
												+ "    }\n"
												+ "}\n"
								),
								new LearnCatalog.Lesson(
										"ax_2",
										"Click Listeners & Toasts",
										"Beginner",
										"Connect XML buttons to interactive Java actions",
										"Call findViewById(R.id.my_btn) after setContentView(), attach a lambda click listener, and provide instant feedback with Toast or Snackbar.",
										"src/ClickDemo.java",
										"Button btn = findViewById(R.id.btn_action);\n"
												+ "btn.setOnClickListener(v -> {\n"
												+ "    Toast.makeText(this, \"Clicked!\", Toast.LENGTH_SHORT).show();\n"
												+ "});\n"
								),
								new LearnCatalog.Lesson(
										"ax_3",
										"Saving Data with SharedPreferences",
										"Intermediate",
										"Persist user settings, notes, or scores locally",
										"SharedPreferences stores lightweight key-value pairs on disk. Always finish writes with .apply() so they persist asynchronously without blocking the UI thread.",
										"src/PrefsDemo.java",
										"SharedPreferences prefs = getSharedPreferences(\"app\", MODE_PRIVATE);\n"
												+ "prefs.edit().putString(\"username\", \"Julian\").apply();\n"
												+ "String name = prefs.getString(\"username\", \"Guest\");\n"
								),
								new LearnCatalog.Lesson(
										"ax_4",
										"Switching Screens with Intent",
										"Intermediate",
										"Pass extras between Activities safely",
										"Use an explicit Intent to launch another Activity and attach typed extras via putExtra(key, value).",
										"src/IntentDemo.java",
										"Intent intent = new Intent(this, DetailActivity.class);\n"
												+ "intent.putExtra(\"item_id\", 42);\n"
												+ "startActivity(intent);\n"
								)
						}
				)
		};
	}

	static Quiz quizFor(LearnCatalog.Lesson l) {
		String id = l.id;
		if (id.startsWith("kt_1")) {
			return new Quiz("Which keyword declares an immutable (read-only) variable in Kotlin?",
					new String[]{"val", "var", "const", "let"}, 0, "Use val for read-only references and var when reassignment is needed.");
		}
		if (id.startsWith("kt_2")) {
			return new Quiz("What makes Kotlin's when expression cleaner than Java switch?",
					new String[]{"It only works with strings", "It supports ranges and returns a value", "It skips default branches", "It requires break statements"}, 1,
					"when expressions support ranges (in 90..100), type checks, and return a value directly.");
		}
		if (id.startsWith("kt_3")) {
			return new Quiz("Which method is auto-generated by a Kotlin data class?",
					new String[]{"onCreate()", "copy()", "parseJson()", "main()"}, 1, "data class generates equals(), hashCode(), toString(), and copy().");
		}
		if (id.startsWith("kt_4")) {
			return new Quiz("When can a Kotlin lambda be written outside the parentheses?",
					new String[]{"Only in Java files", "When it is the last parameter", "Never", "Only with return"}, 1,
					"Trailing lambda syntax applies when a function's final parameter is a lambda.");
		}
		if (id.startsWith("jv_1")) {
			return new Quiz("Which method signature starts a standard Java console program?",
					new String[]{"fun main()", "public static void main(String[] args)", "void start()", "static run()"}, 1,
					"The JVM looks for public static void main(String[] args) as the entry point.");
		}
		if (id.startsWith("jv_2")) {
			return new Quiz("Why keep class fields private or final?",
					new String[]{"To prevent compilation", "To encapsulate state and avoid accidental mutation", "To make files larger", "To disable constructors"}, 1,
					"Encapsulation keeps objects predictable and easier to debug.");
		}
		if (id.startsWith("jv_3")) {
			return new Quiz("Which Java collection provides fast key-value lookups?",
					new String[]{"ArrayList", "HashMap", "StringBuilder", "Thread"}, 1, "HashMap maps unique keys to values in O(1) average time.");
		}
		if (id.startsWith("jv_4")) {
			return new Quiz("What is the first stage of most compilers?",
					new String[]{"Lexer / Tokenizer", "Linker", "Optimizer", "APK Signer"}, 0, "The lexer scans raw source text into typed tokens.");
		}
		if (id.startsWith("cp_1")) {
			return new Quiz("Which annotation marks a Jetpack Compose UI function?",
					new String[]{"@Override", "@Composable", "@ViewGroup", "@Layout"}, 1, "@Composable tells the Compose compiler plugin to transform the function.");
		}
		if (id.startsWith("cp_2")) {
			return new Quiz("How do you preserve mutable UI state across recompositions?",
					new String[]{"remember { mutableStateOf(...) }", "static int x = 0;", "Intent.putExtra()", "findViewById()"}, 0,
					"remember caches state across recompositions while mutableStateOf triggers redraws.");
		}
		if (id.startsWith("cp_3")) {
			return new Quiz("Which parameter adds uniform spacing between Compose Column/Row children?",
					new String[]{"Arrangement.spacedBy(8.dp)", "android:margin", "textAlign", "clipToBounds"}, 0,
					"Arrangement.spacedBy inserts clean, uniform gaps between siblings.");
		}
		if (id.startsWith("cp_4")) {
			return new Quiz("Which composable efficiently renders very long scrolling lists?",
					new String[]{"Column", "LazyColumn", "Box", "Surface"}, 1, "LazyColumn only composes items currently visible on screen.");
		}
		if (id.startsWith("ax_1")) {
			return new Quiz("Where should you stop repeating Handlers or timers to prevent leaks?",
					new String[]{"onDestroy()", "setContentView()", "AndroidManifest.xml", "build.gradle"}, 0,
					"Cleaning up callbacks inside onDestroy() prevents leaking the Activity.");
		}
		if (id.startsWith("ax_2")) {
			return new Quiz("Which method looks up an XML View by ID inside an Activity?",
					new String[]{"querySelector()", "findViewById()", "getElementById()", "remember()"}, 1,
					"findViewById(R.id.your_id) retrieves Views from the inflated layout.");
		}
		if (id.startsWith("ax_3")) {
			return new Quiz("Which call saves SharedPreferences edits asynchronously without blocking UI?",
					new String[]{".apply()", ".delete()", ".toString()", ".run()"}, 0, ".apply() writes to memory immediately and persists asynchronously.");
		}
		if (id.startsWith("ax_4")) {
			return new Quiz("What object launches another Activity in Android?",
					new String[]{"Intent", "Bundle", "Toast", "Lexer"}, 0, "An explicit Intent specifies the target Activity class and optional extras.");
		}
		if (id.startsWith("ht_")) {
			return new Quiz("Which HTML element declares the visible content of a web page?",
					new String[]{"<head>", "<body>", "<meta>", "<style>"}, 1, "All visible headings, cards, buttons, and text live inside <body>.");
		}
		if (id.startsWith("cs_")) {
			return new Quiz("Which CSS property enables flexible row/column alignment?",
					new String[]{"display: flex", "font-style: italic", "z-index: 1", "opacity: 0.5"}, 0,
					"display: flex activates Flexbox alignment with justify-content and align-items.");
		}
		if (id.startsWith("js_")) {
			return new Quiz("Which JavaScript keyword declares a binding that cannot be reassigned?",
					new String[]{"var", "const", "def", "val"}, 1, "Use const by default and let only when you need reassignment.");
		}
		return new Quiz("How does Python group code blocks inside functions and loops?",
				new String[]{"Curly braces { }", "Indentation", "begin / end", "Semicolons"}, 1,
				"Python uses consistent indentation (typically 4 spaces) to define blocks.");
	}

	static Challenge challengeFor(LearnCatalog.Lesson l) {
		String id = l.id;
		if (id.startsWith("kt_")) {
			return new Challenge("Write a Kotlin snippet declaring a variable or function and printing a result.",
					"Example: val msg = \"Hi\"\nprintln(msg)", new String[]{"println"});
		}
		if (id.startsWith("jv_")) {
			return new Challenge("Write a Java line that prints something using System.out.println.",
					"Example: System.out.println(\"Ready!\");", new String[]{"system.out.println"});
		}
		if (id.startsWith("cp_")) {
			return new Challenge("Write a small @Composable function that renders a Text widget.",
					"Example: @Composable fun Demo() { Text(\"Hi\") }", new String[]{"@composable", "text("});
		}
		if (id.startsWith("ax_")) {
			return new Challenge("Write an Android Java call that references findViewById, SharedPreferences, or Intent.",
					"Example: Button b = findViewById(R.id.ok);", new String[]{"("});
		}
		if (id.startsWith("ht_")) {
			return new Challenge("Write an HTML snippet with a heading (<h1> or <h2>) and a closing tag.",
					"Example: <h1>Pocket IDE</h1>", new String[]{"<h", "</h"});
		}
		if (id.startsWith("cs_")) {
			return new Challenge("Write a CSS rule using display, color, or background.",
					"Example: .box { display: flex; color: white; }", new String[]{"{", ":", "}"});
		}
		if (id.startsWith("js_")) {
			return new Challenge("Write a JS snippet declaring a const/let variable and logging with console.log.",
					"Example: const x = 5; console.log(x);", new String[]{"console.log"});
		}
		return new Challenge("Write a Python line using print() to display your message.",
				"Example: print(\"Hello Python!\")", new String[]{"print("});
	}
}
