package com.pockide.environment;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;

/**
 * Rebranded Pocket Studio command-deck home screen:
 * - Obsidian + cyan/mint dual-accent Studio command bar with live MCP Hub pill
 * - Ambient telemetry Hero Launchpad with quick Resume & + New Studio App CTAs
 * - Horizontal Quick-Launch Bento Dock & stack-filtered Project cards
 * - Floating capsule bottom navigation bar & refreshed Studio drawer
 */
final class HomeUi {
	/** What the home screen needs from the app. */
	interface Host {
		void openProject(File f);

		void projectMenu(File f);

		/** Opens the new-project sheet. With locked = true the template is fixed (picked from the Templates tab). */
		void newProject(int template, boolean locked);

		void importZip();

		void cloneGitHub();

		void settings();

		void buildTools();

		void mcpHub();

		/** File count of a project, or null while it is still being counted (the host calls countReady later). */
		Integer count(File f);

		void info(String title, String message);

		void openLesson(LearnCatalog.Track track, LearnCatalog.Lesson lesson);

		void openTemplate(int templateIndex);
	}

	/** Sidebar links. Leave the address empty to hide a link. */
	static final String[][] LINKS = {{"Discord", ""}, {"Telegram", ""}, {"GitHub", "https://github.com/hasan-sakib-builds/PocketSyntax"}};

	/** Newest first: {version, notes}. */
	static final String[][] CHANGELOG = {
			{"2.27", "- MCP (Model Context Protocol) Hub: add any MCP server via Streamable HTTP/SSE URL links, standard mcpServers / servers JSON configs, single objects, arrays, or npx/curl commands; sync live tools, inspect parameter schemas, execute tools/call tests, and wire enabled MCP tools straight into the AI Coding Agent\n"
					+ "- Pocket IDE UI/UX Redesign: Obsidian & Cyan-Mint Command Deck with floating capsule bottom navigation, ambient circuit hero launchpad with Import ZIP, quick-launch horizontal dock, stack-filtered project cards with color-coded spines, and interactive Learn Hub studio\n"
					+ "- Realistic App Logo & Branding: new generated 3D Pocket-with-Phone logo across launcher & in-app brand marks with unified Pocket IDE naming"},
			{"2.26", "- Visual UI Builders & Preview: Interactive Compose UI preview & property inspector (@Composable AST renderer + Phone/Compact/Tablet + Light/Dark + tap-to-edit back to Kotlin), Strings & Translations multi-language XML editor, Live HTML/CSS/JS DOM Picker & Storage Inspector, and Category-filtered Gradle Dependency Browser with auto-sync cache\n"
					+ "- Editor Upgrades: Multi-cursor shortcuts (+↓, +↑, Next, 1×) & Dup/Comment in symbol bar, right-edge Code Minimap strip, enclosing-symbol Breadcrumb quick jump, Project-wide Regex Replace Preview & Undo snapshot, and Split-Pane Diff & File Compare viewer\n"
					+ "- Build, Test & Release: On-device PKCS12 Release Keystore Generator & SHA-256 fingerprints, Java & Kotlin Unit Test Runner (@Test with JUnit 4 shim), Build Performance Profiler with step timing bars & history, and Export Clean ZIP / Push to GitHub sheet"},
			{"2.25", "- Kotlin Compiler Stability Fix: added largeHeap, 8 MB compiler stack, single-thread low-memory safe mode for D8/R8, Android 14+ read-only DEX enforcement in Console Runner, and automatic DEX cache recovery so Kotlin compilation never closes the app\n"
					+ "- Pocket IDE Icon & Theme: new Pocket-with-Phone adaptive launcher icon, midnight indigo & cyan theme, and refreshed Home & Editor emblems\n"
					+ "- Responsive Across All Devices: unlocked portrait/landscape rotation, guaranteed Cancel/Apply footer buttons in all sheets, tablet centered layouts, scrollable action/chip bars, and 48dp touch targets\n"
					+ "- Expanded Settings: live theme & font preview, UI density, line spacing, rainbow brackets, sticky header, code folding, autocomplete & diagnostics toggles, Kotlin JVM target, safe mode, DEX cache cleaner & reset\n"
					+ "- Smarter Autocomplete: local variable type inference for dot-member completions, Compose UI & Kotlin coroutine snippets, and fuzzy CamelCase subsequence matching"},
			{"2.24", "- HTML / CSS / JS \u2192 APK Converter: package any web project into an offline Android WebView APK with custom App Name, Package ID, Entry HTML, Fullscreen & Pinch-Zoom options, and compile on-device in seconds\n"
					+ "- Upgraded XML Layout Designer: added ConstraintLayout, GridLayout, TableLayout, RadioGroup, ChipGroup, TabLayout, SearchView, ExtendedFAB, Slider, M3 Progress Indicators, RatingBar, Spinner, Calendar/Date/Time pickers & ready-made Blocks (LoginBox, ProfileCard, HeaderRow, ActionBar)\n"
					+ "- Flexible Drag & Drop: empty container drop cues ('Drop inside ...'), category filter pills, drag-grip handles, canvas drop fallback, Move Into Container menu & 1-tap H/V orientation swap"},
			{"2.23", "- Adaptive Tablet & Landscape Workspace: persistent docked File Explorer sidebar, clickable breadcrumb path bar, draggable split-pane resize handles (double-tap resets 50/50), tab pinning & Close-Others protection\n"
					+ "- Code Navigation & Cleanup: grouped Find All References sheet, Unused Imports & Dead-Code analyzer with 1-tap cleanup, per-file Git commit history & diff restore, and inline Find bar with live highlights & match counter\n"
					+ "- Hardware Keyboard Shortcuts: categorized Keyboard Shortcuts & Quick Actions overlay with 1-tap command execution\n"
					+ "- New Developer Utilities: Drawable & SVG Asset Browser with image/Vector XML creator, Build Cache & Storage Cleaner, JSON & SQLite File Viewer, and instant JavaScript Console Runner alongside Java & Kotlin"},
			{"2.22", "- AI Studio & Smart Build Fixing: inline AI actions (Explain, Refactor, Fix Bugs, Write Tests, Docs, Convert Java↔Kotlin), multi-file task planner, live Regex tester & snippet creator, plus structured ECJ/Kotlinc/aapt2/D8 auto-fix prompts\n"
					+ "- Android Builder Studios: Adaptive App Icon & Splash Generator (XML + PNG mipmaps), Visual AndroidManifest & Permissions Editor, and Live Material 3 Theme Studio with WCAG contrast & XML/Compose export\n"
					+ "- Developer Tools: Interactive REST API Tester (with Copy as Kotlin code) and APK Inspector (DEX, ABIs, resources, signature & searchable entries)\n"
					+ "- Editor, Runner & Git Polish: interactive stdin & run history for Console Runner, rainbow brackets, floating sticky scope header, error scrollbar markers, project-wide TODO/FIXME tracker, pre-commit secret scan & 1-tap .gitignore templates"},
			{"2.21", "- Floating Editor Experience: inline autocomplete popup anchored near cursor, parameter hints & quick docs, and quick-fix lightbulb button on error lines\n"
					+ "- Custom Snippets Manager: save reusable per-language snippets with $0 cursor placeholders shown at the top of autocomplete\n"
					+ "- Docked Live Web Preview: side-by-side / stacked auto-reloading HTML, CSS & JS preview with error badge and console toggle\n"
					+ "- Instant Console Runner: run Java & Kotlin files on-device with live stdout/stderr, timing, Re-run, and Copy Output\n"
					+ "- Learn Hub Pro: added Jetpack Compose & Android UI tracks (8 tracks / 32 lessons), end-of-lesson quizzes, auto-checked coding challenges, guided mini-app walkthroughs, XP, daily streaks & achievement badges"},
			{"2.20", "- Rebranded to Pocket IDE (package com.pocketide.julian) with refreshed Liquid Glass Home & Learn cards\n"
					+ "- Smart Live Autocomplete: dot-access member suggestions (console., document., list., Log., R.), 1-char typing triggers, XML snippets & fuzzy class matching\n"
					+ "- Rich App & Compiler Templates: added Music Player, Calendar App, Notes App, Expression Compiler (Lexer + AST + Stack VM), and Calculator App\n"
					+ "- Built-in Learn Hub: 24 interactive lessons across Kotlin, Java, HTML, CSS, JavaScript & Python with progress tracking and Try in Editor"},
			{"2.19", "- Kotlin On-Device Fix: added -no-jdk for ART, deduplicated shaded compiler JARs, preserved META-INF/services, added cache fingerprinting & Gradle jvmTarget detection\n"
					+ "- Simple New Project UI: animated live template preview card, quick-start name suggestions & collapsible advanced Android options\n"
					+ "- Reliable ZIP Import & Export: background ZIP import/export defaulting to standard .zip archives while skipping build caches"},
			{"2.18", "- Maven BOM & Version Catalog: on-device builds now resolve platform(...) BOMs, parent POM inheritance, Gradle variables, and gradle/libs.versions.toml\n"
					+ "- Compose Compiler Plugin: install kotlin-compose-compiler from Build Tools Manager to compile @Composable Kotlin code locally\n"
					+ "- Visual Dependency Manager: inspect declared libs, add 1-tap Compose/Android presets, or search Maven Central & Google Maven\n"
					+ "- New File Wizard: generate Kotlin classes, Data classes, Interfaces, Compose screens, Java classes, XML layouts & drawables with package inference\n"
					+ "- Jump to Definition & Rename Symbol: navigate across classes, functions, XML IDs & layouts and refactor identifiers project-wide"},
			{"2.17", "- Project Template Selector: browse and pick pre-built starters right inside New Project or the Templates tab\n"
					+ "- Jetpack Compose Starter: Material 3 Compose template with ComponentActivity, AppTheme, and @Preview\n"
					+ "- Basic Views (Kotlin) & Category Filters: added Kotlin Views starter plus All / Android / Web / Code filters"},
			{"2.16", "- GitHub Sync: clone any public or private repository, pull updates, and push commits directly without triggering Actions builds\n"
					+ "- Interactive Diff & Conflict Review: inspect 3-way remote diffs and choose Keep Local, Take Remote, or Skip per file before syncing\n"
					+ "- AI Coding Agent: upgraded Liquid Glass chat & contextual unified diff approval sheet with Apply All and Undo\n"
					+ "- Error to AI: send Problems diagnostics and Logcat errors straight to the AI Coding Agent\n"
					+ "- Smart Completion: project-wide symbol index and automatic import insertion for Android, Java & Kotlin"},
			{"2.15", "- Visual XML Designer: aligned every toolbar, panel, and sheet with the Liquid Glass dark theme\n"
					+ "- Material 3 & RecyclerView: added MaterialButton, FAB, MaterialCardView, TextInputLayout, MaterialToolbar, BottomNavigationView, Chip, MaterialSwitch, and RecyclerView\n"
					+ "- Kotlin & Java CodeGen: generate findViewById bindings, imports, and click listeners directly from your layout\n"
					+ "- Responsive Previews: added foldable and tablet portrait/landscape viewports alongside clearer undo/redo feedback"},
			{"2.14", "- Kotlin Diagnostics: trailing semicolons, Java 'new', System.out.println, val reassignment, static & '!!' hints with quick fixes\n"
					+ "- Code Outline: jump straight to classes, interfaces, objects, functions, fields & XML IDs\n"
					+ "- Smart Formatter: one-tap indentation & cleanup for Java, Kotlin, XML & JSON\n"
					+ "- Release Signing & R8: custom PKCS12/BKS keystore import (session-only passwords) and R8 shrinking toggle"},
			{"2.13", "- Kotlin Compiler: added on-device K2JVMCompiler pipeline with D8 ART caching and Java/Kotlin interop\n"
					+ "- Build Tools Manager: resumable Maven downloads, SHA-256 checks, manual & offline bundle import\n"
					+ "- Verification: added AIDL hook and apksig APK verification step after signing\n"
					+ "- Templates: added Android Kotlin and Android Java + Kotlin starters"},
			{"2.12", "- Diagnostics: new Liquid Glass Problems sheet with severity badges and one-tap quick fixes\n"
					+ "- Search: file filter, highlighted previews, and single-match replace across the project\n"
					+ "- Version Control: local commits, unified diffs, branches, and file restore\n"
					+ "- Console & Logcat: live process logcat, preview console capture, filters, and auto-refresh\n"
					+ "- Templates: added Android Navigation, RecyclerView, and REST API starters"},
			{"2.4", "- GitHub build: fixed the APK downloading as 0 KB after a successful build (the artifact zip is now read from its central directory)\n"
					+ "- An empty APK is now reported as an error instead of being offered for saving"},
			{"2.3", "- AI agent: 40 steps instead of 16, and it is told to batch tool calls and start editing sooner\n"
					+ "- AI agent: a short follow-up like \"continue\" now carries the original task, so it stays on topic\n"
					+ "- AI agent: slow replies are retried instead of ending the run; read timeout is 3 minutes\n"
					+ "- AI agent: old tool output is trimmed so requests stay small; folder search no longer misses matches"},
			{"2.2", "- Editor: removed the big empty space under the last line, so far less scrolling\n"
					+ "- Editor: suggestions now share the symbol key row instead of adding a second bar that moved the code"},
			{"2.1", "- New Android project sheet: app icon with roundness slider, app name, package, version name/code, compile/min/target SDK, application class\n"
					+ "- Package name follows the project name until you edit it"},
			{"2.0", "- Bottom bar fixed: docked, no overlap, labels stay inside\n- Removed the floating New Project button (it only repeated Templates)\n"
					+ "- New Project and Restore are now two cards on Home; Templates open straight to a name sheet\n"
					+ "- Every dialog is now a bottom sheet: project menu, new project, settings, changelog, app info, rename, delete\n"
					+ "- New tools sheet for the three-dot menu inside a project\n- Cleaner project cards and home layout"},
			{"1.9", "- New home screen: sidebar, project cards, Home / Projects / Templates bar\n- Ember theme (orange on black)\n"
					+ "- GitHub builds send a big project as one zip, retry when the connection drops and only re-send changed files"},
	};

	private static final int TAB_HOME = 0, TAB_PROJECTS = 1, TAB_TEMPLATES = 2, TAB_LEARN = 3;
	private static int lastTab;

	private final Activity act;
	private final VTheme th;
	private final File base;
	private final Host host;
	private final HashMap<String, TextView> subs = new HashMap<String, TextView>();
	private final ArrayList<File> all = new ArrayList<File>();

	private FrameLayout root, tabHolder;
	private LinearLayout contentLayer;
	private View shield, drawer;
	private ImageView[] navIcons;
	private TextView[] navLabels;
	private LinearLayout[] navItems;
	private LinearLayout listBox, recentListBox;
	private LinearLayout templateListBox;
	private EditText searchBox;
	private boolean drawerOpen, focusSearch;
	private int drawerW;
	private int templateCat = Templates.CAT_ALL;
	private String homeFilter = "All";
	private String query = "";
	private LearnSheetUi learnUi;

	HomeUi(Activity act, VTheme th, File base, Host host) {
		this.act = act;
		this.th = th;
		this.base = base;
		this.host = host;
	}

	// ------------------------------------------------------------------ helpers

	private int dp(int v) {
		return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f);
	}

	private float rad(int dp) {
		return dp(th.r(dp));
	}

	private static int alpha(int color, int a) {
		return (a << 24) | (color & 0x00FFFFFF);
	}

	private GradientDrawable shape(int fill, float radiusPx, int stroke) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(radiusPx);
		if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
		return g;
	}

	private RippleDrawable ripple(int fill, float radiusPx, int stroke) {
		GradientDrawable mask = new GradientDrawable();
		mask.setColor(0xFFFFFFFF);
		mask.setCornerRadius(radiusPx);
		return new RippleDrawable(ColorStateList.valueOf(th.ripple), fill == 0 && stroke == 0 ? null : shape(fill, radiusPx, stroke), mask);
	}

	private GradientDrawable studioGrad(float radiusPx) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(th.accent);
		g.setCornerRadius(radiusPx);
		return g;
	}

	private TextView text(String t, int sp, int color, boolean bold) {
		TextView v = new TextView(act);
		v.setText(t);
		v.setTextSize(sp);
		v.setTextColor(color);
		if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
		return v;
	}

	private ImageView icon(int kind, int sizeDp, int color) {
		ImageView v = new ImageView(act);
		v.setImageDrawable(new Ic(kind, color));
		v.setScaleType(ImageView.ScaleType.FIT_CENTER);
		v.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
		return v;
	}

	private LinearLayout column() {
		LinearLayout l = new LinearLayout(act);
		l.setOrientation(LinearLayout.VERTICAL);
		return l;
	}

	private LinearLayout row() {
		LinearLayout l = new LinearLayout(act);
		l.setGravity(Gravity.CENTER_VERTICAL);
		return l;
	}

	private LinearLayout.LayoutParams lp(int w, int h, int top) {
		LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
		p.topMargin = top;
		return p;
	}

	private static String ago(long t) {
		long s = (System.currentTimeMillis() - t) / 1000;
		if (s < 60) return "just now";
		if (s < 3600) return (s / 60) + " min ago";
		if (s < 86400) return (s / 3600) + " h ago";
		if (s < 7 * 86400) return (s / 86400) + " d ago";
		return new SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(new Date(t));
	}

	private String versionName() {
		try {
			String v = act.getPackageManager().getPackageInfo(act.getPackageName(), 0).versionName;
			if (v != null && v.length() > 0) return v;
		} catch (Exception ignored) {
		}
		return CHANGELOG[0][0];
	}

	private void loadProjects() {
		all.clear();
		File[] fs = base.listFiles();
		if (fs != null) for (File f : fs) if (f.isDirectory()) all.add(f);
		Collections.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
	}

	static String kind(File f) {
		if (AndroidProject.isProject(f)) return "Android";
		if (GitHubBuild.isGradleProject(f)) return "Gradle";
		if (new File(f, "index.html").exists()) return "Web";
		return "Code";
	}

	private int stackColor(String k) {
		if ("Android".equals(k) || "Gradle".equals(k)) return th.accent2;
		if ("Web".equals(k)) return th.accent;
		return th.muted;
	}

	// ------------------------------------------------------------------ the screen

	View build() {
		loadProjects();
		root = new FrameLayout(act);
		root.setBackground(th.glass()
				? new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{th.bgTop, th.bgBottom})
				: shape(th.bg, 0, 0));
		int sw = act.getResources().getDisplayMetrics().widthPixels;
		drawerW = Math.min(dp(304), (int) (sw * 0.80f));

		contentLayer = new LinearLayout(act);
		contentLayer.setOrientation(LinearLayout.VERTICAL);
		tabHolder = new FrameLayout(act);
		contentLayer.addView(tabHolder, new LinearLayout.LayoutParams(-1, 0, 1f));
		contentLayer.addView(buildNav(), new LinearLayout.LayoutParams(-1, -2));
		root.addView(contentLayer, new FrameLayout.LayoutParams(-1, -1));

		shield = new View(act);
		shield.setVisibility(View.GONE);
		shield.setOnClickListener(v -> closeDrawer());
		root.addView(shield, new FrameLayout.LayoutParams(-1, -1));

		drawer = buildDrawer();
		drawer.setVisibility(View.GONE);
		drawer.setTranslationX(-drawerW - dp(20));
		FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(drawerW, -1);
		dlp.setMargins(0, dp(10), 0, dp(10));
		root.addView(drawer, dlp);

		showTab(lastTab);
		return root;
	}

	boolean back() {
		if (drawerOpen) {
			closeDrawer();
			return true;
		}
		if (lastTab != TAB_HOME) {
			showTab(TAB_HOME);
			return true;
		}
		return false;
	}

	void countReady(String path) {
		TextView t = subs.get(path);
		if (t != null) t.setText(subText(new File(path)));
	}

	private void showTab(int tab) {
		lastTab = tab;
		subs.clear();
		listBox = null;
		recentListBox = null;
		searchBox = null;
		tabHolder.removeAllViews();
		View page = tab == TAB_HOME ? homeTab()
				: tab == TAB_PROJECTS ? projectsTab()
				: tab == TAB_TEMPLATES ? templatesTab()
				: learnTab();
		tabHolder.addView(page, new FrameLayout.LayoutParams(-1, -1));
		styleNav();
		if (focusSearch && searchBox != null) {
			focusSearch = false;
			final EditText q = searchBox;
			q.requestFocus();
			q.postDelayed(() -> {
				InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
				if (imm != null) imm.showSoftInput(q, 0);
			}, 200);
		}
	}

	private ScrollView scroller(LinearLayout col) {
		ScrollView sv = new ScrollView(act);
		sv.setVerticalScrollBarEnabled(false);
		sv.setFillViewport(true);
		int sw = act.getResources().getDisplayMetrics().widthPixels;
		int maxW = Math.min(sw, dp(820));
		FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(sw > dp(820) ? maxW : -1, -2, Gravity.CENTER_HORIZONTAL);
		sv.addView(col, lp);
		return sv;
	}

	private LinearLayout pageColumn() {
		LinearLayout col = column();
		col.setPadding(dp(16), dp(10), dp(16), dp(18));
		return col;
	}

	private View roundButton(int kind, String description, View.OnClickListener l) {
		FrameLayout f = new FrameLayout(act);
		f.setBackground(ripple(th.surface, dp(16), th.border));
		f.setContentDescription(description);
		ImageView ic = icon(kind, 20, th.fg);
		f.addView(ic, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
		f.setOnClickListener(l);
		f.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
		return f;
	}

	private View accentButton(int kind, String description, View.OnClickListener l) {
		FrameLayout f = new FrameLayout(act);
		f.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), studioGrad(dp(16)), null));
		f.setContentDescription(description);
		f.addView(icon(kind, 20, th.onAccent), new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
		f.setOnClickListener(l);
		f.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
		return f;
	}

	/** Sleek Minimal Top Bar: Menu + Brand + MCP Status Dot Pill + Search/New. */
	private View topRow(int mode) {
		LinearLayout r = row();
		r.addView(roundButton(Ic.MENU, "Menu", v -> openDrawer()));

		LinearLayout brand = row();
		brand.setPadding(dp(10), 0, dp(6), 0);
		brand.addView(brandLogo(32, 9), new LinearLayout.LayoutParams(dp(32), dp(32)));

		LinearLayout wordCol = row();
		wordCol.setPadding(dp(10), 0, 0, 0);
		TextView bt = text("Pocket IDE", 16, th.fg, true);
		bt.setSingleLine(true);
		wordCol.addView(bt);
		TextView vt = text("  " + versionName(), 11, th.muted, false);
		vt.setSingleLine(true);
		wordCol.addView(vt);
		brand.addView(wordCol, new LinearLayout.LayoutParams(0, -2, 1f));
		r.addView(brand, new LinearLayout.LayoutParams(0, -2, 1f));

		if (mode == 0) {
			int mcpActive = McpManager.enabledCount(act);
			LinearLayout mcpPill = row();
			mcpPill.setGravity(Gravity.CENTER);
			mcpPill.setMinimumHeight(dp(48));
			mcpPill.setPadding(dp(12), dp(6), dp(12), dp(6));
			mcpPill.setBackground(ripple(th.surface, dp(14), th.border));
			View dot = new View(act);
			dot.setBackground(shape(mcpActive > 0 ? th.accent2 : th.muted, dp(4), 0));
			mcpPill.addView(dot, new LinearLayout.LayoutParams(dp(7), dp(7)));
			TextView ml = text(mcpActive > 0 ? "MCP " + mcpActive : "MCP", 11, th.fg, true);
			ml.setPadding(dp(6), 0, 0, 0);
			mcpPill.addView(ml);
			mcpPill.setOnClickListener(v -> host.mcpHub());
			LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, dp(48));
			mlp.rightMargin = dp(8);
			r.addView(mcpPill, mlp);

			r.addView(roundButton(Ic.SEARCH, "Command palette", v -> openHomePalette()));
		} else if (mode == 1) {
			r.addView(accentButton(Ic.PLUS, "New project", v -> host.newProject(Templates.DEFAULT_ANDROID, false)));
		}
		return r;
	}

	// ---- Home tab (Linear / Zed Obsidian Precision layout)

	private View homeTab() {
		LinearLayout col = pageColumn();
		col.addView(topRow(0));

		// Clean elevated Hero Card with hairline border and quiet hierarchy
		LinearLayout hero = column();
		hero.setPadding(dp(20), dp(20), dp(20), dp(20));
		GradientDrawable heroBg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
				new int[]{VTheme.blend(th.surface, th.fg, 0.03f), th.surface});
		heroBg.setCornerRadius(rad(20));
		heroBg.setStroke(Math.max(1, dp(1)), th.border);
		hero.setBackground(heroBg);

		LinearLayout heroTop = row();
		LinearLayout heroText = column();
		TextView tag = text("MOBILE WORKSPACE", 10, th.muted, true);
		tag.setLetterSpacing(0.12f);
		heroText.addView(tag);
		TextView hTitle = text(all.isEmpty() ? "Build your first app" : "Ready to build", 24, th.fg, true);
		hTitle.setLetterSpacing(-0.02f);
		heroText.addView(hTitle, lp(-2, -2, dp(6)));

		int mcpOn = McpManager.enabledCount(act);
		int xp = LearnProgress.xp(act);
		String metaLine = all.size() + (all.size() == 1 ? " project" : " projects")
				+ "  ·  " + (mcpOn > 0 ? mcpOn + " MCP active" : "MCP ready")
				+ "  ·  " + (xp > 0 ? xp + " XP" : LearnCatalog.totalLessons() + " lessons");
		TextView hSub = text(metaLine, 12, th.muted, false);
		heroText.addView(hSub, lp(-2, -2, dp(5)));
		heroTop.addView(heroText, new LinearLayout.LayoutParams(0, -2, 1f));

		LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(dp(52), dp(52));
		elp.leftMargin = dp(12);
		heroTop.addView(brandLogo(52, 14), elp);
		hero.addView(heroTop);

		// Primary & Secondary CTA row: solid Indigo New Project + subtle Graphite Import ZIP
		LinearLayout ctaRow = row();
		TextView newBtn = text("+  New Project", 14, th.onAccent, true);
		newBtn.setGravity(Gravity.CENTER);
		newBtn.setMinimumHeight(dp(48));
		newBtn.setPadding(dp(16), dp(10), dp(16), dp(10));
		newBtn.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape(th.accent, dp(12), 0), null));
		newBtn.setOnClickListener(v -> host.newProject(Templates.DEFAULT_ANDROID, false));
		ctaRow.addView(newBtn, new LinearLayout.LayoutParams(0, dp(48), 1f));

		LinearLayout.LayoutParams secLp = new LinearLayout.LayoutParams(0, dp(48), 0.92f);
		secLp.leftMargin = dp(10);
		LinearLayout importBtn = row();
		importBtn.setGravity(Gravity.CENTER);
		importBtn.setMinimumHeight(dp(48));
		importBtn.setPadding(dp(14), dp(10), dp(14), dp(10));
		importBtn.setBackground(ripple(VTheme.blend(th.surface, th.fg, 0.05f), dp(12), th.border));
		importBtn.addView(icon(Ic.ZIP, 16, th.fg));
		TextView importLabel = text("Import ZIP", 13, th.fg, true);
		importLabel.setSingleLine(true);
		importLabel.setPadding(dp(7), 0, 0, 0);
		importBtn.addView(importLabel);
		importBtn.setContentDescription("Import ZIP project");
		importBtn.setOnClickListener(v -> host.importZip());
		ctaRow.addView(importBtn, secLp);

		hero.addView(ctaRow, lp(-1, -2, dp(18)));
		col.addView(hero, lp(-1, -2, dp(16)));

		// Clean 2x2 Quick Actions Bento Grid (fits cleanly without horizontal clipping)
		TextView dockLabel = text("QUICK ACTIONS", 10, th.muted, true);
		dockLabel.setLetterSpacing(0.12f);
		col.addView(dockLabel, lp(-2, -2, dp(22)));

		LinearLayout row1 = row();
		row1.addView(gridAction(Ic.PLUG, "MCP Hub", mcpOn > 0 ? mcpOn + " connected" : "Links & JSON", mcpOn > 0 ? th.accent2 : th.accent, v -> host.mcpHub()),
				new LinearLayout.LayoutParams(0, -2, 1f));
		LinearLayout.LayoutParams ggap = new LinearLayout.LayoutParams(0, -2, 1f);
		ggap.leftMargin = dp(10);
		row1.addView(gridAction(Ic.BRANCH, "Clone Git", "GitHub sync", th.fg, v -> host.cloneGitHub()), ggap);
		col.addView(row1, lp(-1, -2, dp(10)));

		LinearLayout row2 = row();
		row2.addView(gridAction(Ic.BOX, "Build Tools", "Kotlin & DEX", th.fg, v -> host.buildTools()),
				new LinearLayout.LayoutParams(0, -2, 1f));
		LinearLayout.LayoutParams ggap2 = new LinearLayout.LayoutParams(0, -2, 1f);
		ggap2.leftMargin = dp(10);
		row2.addView(gridAction(Ic.SPARK, "Learn Studio", LearnCatalog.totalCompleted(act) + "/" + LearnCatalog.totalLessons() + " done", th.accent, v -> showTab(TAB_LEARN)), ggap2);
		col.addView(row2, lp(-1, -2, dp(10)));

		// Recent projects header + calm segmented filter chips
		LinearLayout head = row();
		TextView wTitle = text("Projects", 18, th.fg, true);
		wTitle.setLetterSpacing(-0.01f);
		head.addView(wTitle, new LinearLayout.LayoutParams(0, -2, 1f));
		if (!all.isEmpty()) {
			LinearLayout see = row();
			see.setMinimumHeight(dp(48));
			see.setPadding(dp(12), dp(6), dp(8), dp(6));
			see.addView(text("View all", 13, th.muted, true));
			ImageView ar = icon(Ic.ARROW, 14, th.muted);
			LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(14), dp(14));
			alp.leftMargin = dp(4);
			see.addView(ar, alp);
			see.setBackground(ripple(0, rad(10), 0));
			see.setOnClickListener(v -> showTab(TAB_PROJECTS));
			head.addView(see);
		}
		col.addView(head, lp(-1, -2, dp(18)));

		if (!all.isEmpty()) {
			HorizontalScrollView filterScroll = new HorizontalScrollView(act);
			filterScroll.setHorizontalScrollBarEnabled(false);
			LinearLayout filterRow = row();
			final String[] filters = {"All", "Android", "Web", "Code"};
			final TextView[] fBtns = new TextView[filters.length];
			for (int i = 0; i < filters.length; i++) {
				final String fName = filters[i];
				boolean on = fName.equals(homeFilter);
				TextView chip = text(fName, 12, on ? th.fg : th.muted, on);
				chip.setMinimumHeight(dp(48));
				chip.setGravity(Gravity.CENTER);
				chip.setPadding(dp(14), dp(6), dp(14), dp(6));
				chip.setBackground(ripple(on ? VTheme.blend(th.surface, th.fg, 0.08f) : 0, dp(10), on ? th.border : 0));
				chip.setOnClickListener(v -> {
					homeFilter = fName;
					for (int k = 0; k < fBtns.length; k++) {
						boolean actv = filters[k].equals(homeFilter);
						fBtns[k].setTextColor(actv ? th.fg : th.muted);
						fBtns[k].setTypeface(actv ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
						fBtns[k].setBackground(ripple(actv ? VTheme.blend(th.surface, th.fg, 0.08f) : 0, dp(10), actv ? th.border : 0));
					}
					fillHomeProjects();
				});
				LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-2, -2);
				flp.rightMargin = dp(4);
				fBtns[i] = chip;
				filterRow.addView(chip, flp);
			}
			filterScroll.addView(filterRow);
			col.addView(filterScroll, lp(-1, -2, dp(4)));
		}

		recentListBox = column();
		col.addView(recentListBox, lp(-1, -2, dp(4)));
		fillHomeProjects();
		return scroller(col);
	}

	private void fillHomeProjects() {
		if (recentListBox == null) return;
		recentListBox.removeAllViews();
		if (all.isEmpty()) {
			recentListBox.addView(emptyState("No projects yet", "Tap New Project above, import a ZIP, or connect an MCP server."), lp(-1, -2, dp(8)));
			return;
		}
		ArrayList<File> filtered = new ArrayList<File>();
		for (File f : all) {
			String k = kind(f);
			if ("All".equals(homeFilter)
					|| ("Android".equals(homeFilter) && ("Android".equals(k) || "Gradle".equals(k)))
					|| homeFilter.equals(k)) {
				filtered.add(f);
			}
		}
		if (filtered.isEmpty()) {
			recentListBox.addView(emptyState("No " + homeFilter + " projects", "Switch filter above or create one from Templates."), lp(-1, -2, dp(6)));
			return;
		}
		boolean twoCol = act.getResources().getDisplayMetrics().widthPixels >= dp(640);
		int limit = Math.min(filtered.size(), twoCol ? 6 : 5);
		if (twoCol) {
			for (int i = 0; i < limit; i += 2) {
				LinearLayout r = row();
				r.addView(projectCard(filtered.get(i)), new LinearLayout.LayoutParams(0, -2, 1f));
				LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, -2, 1f);
				rlp.leftMargin = dp(10);
				if (i + 1 < limit) r.addView(projectCard(filtered.get(i + 1)), rlp);
				else r.addView(new View(act), rlp);
				recentListBox.addView(r, lp(-1, -2, dp(8)));
			}
		} else {
			for (int i = 0; i < limit; i++) {
				recentListBox.addView(projectCard(filtered.get(i)), lp(-1, -2, dp(8)));
			}
		}
	}

	private View gridAction(int iconKind, String title, String sub, int iconColor, View.OnClickListener l) {
		LinearLayout c = row();
		c.setMinimumHeight(dp(64));
		c.setPadding(dp(12), dp(12), dp(12), dp(12));
		c.setBackground(ripple(th.surface, rad(14), th.border));

		FrameLayout badge = new FrameLayout(act);
		badge.setBackground(shape(VTheme.blend(th.surface, th.fg, 0.06f), dp(10), th.border));
		badge.addView(icon(iconKind, 18, iconColor), new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
		c.addView(badge, new LinearLayout.LayoutParams(dp(36), dp(36)));

		LinearLayout txt = column();
		txt.setPadding(dp(10), 0, 0, 0);
		TextView t = text(title, 13, th.fg, true);
		t.setSingleLine(true);
		txt.addView(t);
		TextView s = text(sub, 11, th.muted, false);
		s.setSingleLine(true);
		s.setEllipsize(TextUtils.TruncateAt.END);
		txt.addView(s, lp(-2, -2, dp(1)));
		c.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));

		c.setOnClickListener(l);
		return c;
	}

	// ---- Projects tab

	private View projectsTab() {
		LinearLayout col = pageColumn();
		col.addView(topRow(1));
		LinearLayout head = row();
		head.addView(text("Projects", 26, th.fg, true));
		TextView count = text(String.valueOf(all.size()), 13, th.accent, true);
		count.setPadding(dp(10), dp(3), dp(10), dp(3));
		count.setBackground(shape(alpha(th.accent, 0x2A), rad(12), 0));
		LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
		clp.leftMargin = dp(10);
		head.addView(count, clp);
		col.addView(head, lp(-1, -2, dp(16)));

		LinearLayout box = row();
		box.setPadding(dp(14), 0, dp(14), 0);
		box.setBackground(shape(th.surface, rad(16), th.border));
		box.addView(icon(Ic.SEARCH, 18, th.muted));
		searchBox = new EditText(act);
		searchBox.setHint("Search projects");
		searchBox.setHintTextColor(th.muted);
		searchBox.setTextColor(th.fg);
		searchBox.setTextSize(15);
		searchBox.setSingleLine(true);
		searchBox.setBackground(null);
		searchBox.setPadding(dp(10), dp(13), dp(4), dp(13));
		searchBox.setText(query);
		searchBox.addTextChangedListener(new TextWatcher() {
			public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

			public void onTextChanged(CharSequence s, int a, int b, int c) {
				query = s.toString().trim().toLowerCase(Locale.ROOT);
				fillList();
			}

			public void afterTextChanged(Editable e) {}
		});
		box.addView(searchBox, new LinearLayout.LayoutParams(0, -2, 1f));
		col.addView(box, lp(-1, -2, dp(14)));

		listBox = column();
		col.addView(listBox, lp(-1, -2, dp(4)));
		fillList();
		return scroller(col);
	}

	private void fillList() {
		if (listBox == null) return;
		listBox.removeAllViews();
		subs.clear();
		int shown = 0;
		for (File f : all) {
			if (query.length() > 0 && !f.getName().toLowerCase(Locale.ROOT).contains(query)) continue;
			listBox.addView(projectCard(f), lp(-1, -2, dp(12)));
			shown++;
		}
		if (shown == 0) {
			listBox.addView(emptyState(all.isEmpty() ? "No projects yet" : "No match",
					all.isEmpty() ? "Tap + to start a new project." : "No project is called \"" + query + "\"."), lp(-1, -2, dp(12)));
		}
	}

	// ---- Templates tab

	private View templatesTab() {
		LinearLayout col = pageColumn();
		col.addView(topRow(2));
		col.addView(text("Templates", 26, th.fg, true), lp(-2, -2, dp(16)));
		col.addView(text("Choose a starter stack — Basic Views, Jetpack Compose, Web, or Console.", 14, th.muted, false), lp(-2, -2, dp(4)));

		HorizontalScrollView hsv = new HorizontalScrollView(act);
		hsv.setHorizontalScrollBarEnabled(false);
		LinearLayout catRow = row();
		final TextView[] catBtns = new TextView[Templates.CAT_NAMES.length];
		for (int c = 0; c < Templates.CAT_NAMES.length; c++) {
			final int cat = c;
			TextView chip = text(Templates.CAT_NAMES[c], 13, c == templateCat ? th.onAccent : th.muted, c == templateCat);
			chip.setMinHeight(dp(48));
			chip.setGravity(Gravity.CENTER);
			chip.setPadding(dp(16), dp(8), dp(16), dp(8));
			chip.setBackground(ripple(c == templateCat ? th.accent : th.surface, rad(18), c == templateCat ? 0 : th.border));
			chip.setOnClickListener(v -> {
				templateCat = cat;
				for (int k = 0; k < catBtns.length; k++) {
					boolean on = k == templateCat;
					catBtns[k].setTextColor(on ? th.onAccent : th.muted);
					catBtns[k].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
					catBtns[k].setBackground(ripple(on ? th.accent : th.surface, rad(18), on ? 0 : th.border));
				}
				fillTemplates();
			});
			LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
			clp.rightMargin = dp(8);
			catBtns[c] = chip;
			catRow.addView(chip, clp);
		}
		hsv.addView(catRow);
		col.addView(hsv, lp(-1, -2, dp(14)));

		templateListBox = column();
		col.addView(templateListBox, lp(-1, -2, dp(4)));
		fillTemplates();
		return scroller(col);
	}

	private void fillTemplates() {
		if (templateListBox == null) return;
		templateListBox.removeAllViews();
		for (int idx : Templates.displayOrder()) {
			if (templateCat != Templates.CAT_ALL && Templates.categoryOf(idx) != templateCat) continue;
			templateListBox.addView(templateCard(idx), lp(-1, -2, dp(12)));
		}
	}

	private View learnTab() {
		if (learnUi == null) {
			learnUi = new LearnSheetUi(act, th, new LearnSheetUi.Host() {
				@Override
				public void openLessonInEditor(LearnCatalog.Track track, LearnCatalog.Lesson lesson) {
					host.openLesson(track, lesson);
				}

				@Override
				public void openTemplate(int templateIndex) {
					host.openTemplate(templateIndex);
				}
			});
		}
		return learnUi.build(topRow(2));
	}

	private int templateIcon(int idx) {
		if (idx == 12 || idx == 14) return Ic.SPARK;
		if (idx == 17) return Ic.TERMINAL;
		if (idx == 15 || idx == 16) return Ic.HISTORY;
		if (idx == 18) return Ic.GRID;
		if (Templates.isAndroid(idx)) return Ic.CODE;
		int cat = Templates.categoryOf(idx);
		if (cat == Templates.CAT_WEB) return Ic.EXTERNAL;
		if (idx == 5) return Ic.FILE_PLUS;
		return Ic.TERMINAL;
	}

	private View templateCard(final int idx) {
		LinearLayout card = row();
		card.setPadding(dp(14), dp(14), dp(14), dp(14));
		card.setBackground(ripple(th.surface, rad(20), th.border));
		card.addView(tile(templateIcon(idx), 24, 52), new LinearLayout.LayoutParams(dp(52), dp(52)));

		LinearLayout mid = column();
		mid.setPadding(dp(14), 0, dp(8), 0);
		LinearLayout titleRow = row();
		TextView title = text(Templates.NAMES[idx], 16, th.fg, true);
		title.setSingleLine(true);
		title.setEllipsize(TextUtils.TruncateAt.END);
		titleRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

		TextView pill = text(Templates.badgeOf(idx), 10, th.accent, true);
		pill.setPadding(dp(8), dp(3), dp(8), dp(3));
		pill.setBackground(shape(alpha(th.accent, 0x24), rad(8), 0));
		LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
		tp.leftMargin = dp(8);
		titleRow.addView(pill, tp);
		mid.addView(titleRow);

		TextView d = text(idx < Templates.DESC.length ? Templates.DESC[idx] : "", 13, th.muted, false);
		d.setPadding(0, dp(4), 0, 0);
		mid.addView(d);

		String hl = Templates.highlightsOf(idx);
		if (hl.length() > 0) {
			TextView htv = text(hl, 11, alpha(th.fg, 0x99), false);
			htv.setPadding(0, dp(4), 0, 0);
			htv.setSingleLine(true);
			htv.setEllipsize(TextUtils.TruncateAt.END);
			mid.addView(htv);
		}
		card.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
		card.addView(icon(Ic.PLUS, 20, th.accent));
		card.setOnClickListener(v -> host.newProject(idx, true));
		return card;
	}

	// ---- cards

	private View tile(int kind, int iconDp, int sizeDp) {
		FrameLayout f = new FrameLayout(act);
		f.setBackground(shape(VTheme.blend(th.bg, 0xFF000000, 0.55f), rad(15), alpha(th.accent, 0x44)));
		f.addView(icon(kind, iconDp, th.accent), new FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER));
		return f;
	}

	private View emptyState(String title, String sub) {
		LinearLayout c = column();
		c.setGravity(Gravity.CENTER_HORIZONTAL);
		c.setPadding(dp(20), dp(28), dp(20), dp(20));
		c.setBackground(shape(th.surface, rad(20), th.border));
		c.addView(icon(Ic.FOLDER_PLUS, 46, th.muted));
		TextView t = text(title, 16, th.fg, true);
		t.setPadding(0, dp(10), 0, dp(4));
		c.addView(t);
		TextView s = text(sub, 13, th.muted, false);
		s.setGravity(Gravity.CENTER);
		c.addView(s);
		return c;
	}

	private String subText(File f) {
		Integer n = host.count(f);
		return (n == null ? "…" : n + (n == 1 ? " file" : " files")) + "  ·  " + ago(f.lastModified());
	}

	private View projectCard(final File f) {
		String k = kind(f);
		int dotCol = stackColor(k);

		LinearLayout card = row();
		card.setPadding(dp(14), dp(13), dp(8), dp(13));
		card.setBackground(ripple(th.surface, rad(14), th.border));

		FrameLayout iconBox = new FrameLayout(act);
		iconBox.setBackground(shape(VTheme.blend(th.surface, th.fg, 0.05f), dp(10), th.border));
		iconBox.addView(icon("Web".equals(k) ? Ic.EXTERNAL : Ic.CODE, 18, th.fg),
				new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
		card.addView(iconBox, new LinearLayout.LayoutParams(dp(40), dp(40)));

		LinearLayout mid = column();
		mid.setPadding(dp(12), 0, dp(6), 0);
		TextView name = text(f.getName(), 15, th.fg, true);
		name.setSingleLine(true);
		name.setEllipsize(TextUtils.TruncateAt.END);
		mid.addView(name);

		LinearLayout meta = row();
		View dot = new View(act);
		dot.setBackground(shape(dotCol, dp(3), 0));
		meta.addView(dot, new LinearLayout.LayoutParams(dp(6), dp(6)));
		TextView sub = text(k + "  ·  " + subText(f), 12, th.muted, false);
		sub.setSingleLine(true);
		sub.setEllipsize(TextUtils.TruncateAt.END);
		sub.setPadding(dp(6), 0, 0, 0);
		subs.put(f.getPath(), sub);
		meta.addView(sub, new LinearLayout.LayoutParams(0, -2, 1f));
		mid.addView(meta, lp(-1, -2, dp(3)));

		card.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

		FrameLayout more = new FrameLayout(act);
		more.setBackground(ripple(0, dp(24), 0));
		more.setContentDescription("Project menu");
		more.addView(icon(Ic.MORE, 18, th.muted), new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
		more.setOnClickListener(v -> host.projectMenu(f));
		card.addView(more, new LinearLayout.LayoutParams(dp(48), dp(48)));

		card.setOnClickListener(v -> host.openProject(f));
		card.setOnLongClickListener(v -> {
			host.projectMenu(f);
			return true;
		});
		return card;
	}

	// ---- floating capsule bottom bar

	private View buildNav() {
		FrameLayout dockOuter = new FrameLayout(act);
		dockOuter.setPadding(dp(12), dp(4), dp(12), dp(10));

		LinearLayout capsule = new LinearLayout(act);
		capsule.setPadding(dp(6), dp(6), dp(6), dp(6));
		capsule.setBackground(shape(th.bar, dp(26), th.border));
		if (Build.VERSION.SDK_INT >= 21) capsule.setElevation(dp(8));

		String[] names = {"Home", "Projects", "Templates", "Learn"};
		int[] kinds = {Ic.HOME, Ic.GRID, Ic.BOX, Ic.SPARK};
		navIcons = new ImageView[4];
		navLabels = new TextView[4];
		navItems = new LinearLayout[4];
		for (int i = 0; i < 4; i++) {
			final int tab = i;
			LinearLayout item = row();
			item.setGravity(Gravity.CENTER);
			item.setMinimumHeight(dp(48));
			item.setPadding(dp(6), dp(6), dp(6), dp(6));

			navIcons[i] = icon(kinds[i], 19, th.muted);
			item.addView(navIcons[i], new LinearLayout.LayoutParams(dp(19), dp(19)));

			TextView lab = text(names[i], 11, th.muted, false);
			lab.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f);
			lab.setSingleLine(true);
			lab.setIncludeFontPadding(false);
			LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-2, -2);
			llp.leftMargin = dp(5);
			navLabels[i] = lab;
			item.addView(lab, llp);

			navItems[i] = item;
			item.setOnClickListener(v -> {
				if (tab != lastTab) showTab(tab);
			});
			capsule.addView(item, new LinearLayout.LayoutParams(0, dp(48), 1f));
		}
		dockOuter.addView(capsule, new FrameLayout.LayoutParams(-1, -2));
		return dockOuter;
	}

	private void styleNav() {
		if (navIcons == null) return;
		int[] kinds = {Ic.HOME, Ic.GRID, Ic.BOX, Ic.SPARK};
		int activeFill = VTheme.blend(th.surface, th.accent, 0.16f);
		int activeTint = th.light ? th.accent : VTheme.blend(th.accent, 0xFFFFFFFF, 0.30f);
		for (int i = 0; i < 4; i++) {
			boolean on = i == lastTab;
			navIcons[i].setImageDrawable(new Ic(kinds[i], on ? activeTint : th.muted));
			navItems[i].setBackground(on ? shape(activeFill, dp(18), alpha(th.accent, 0x44)) : ripple(0, dp(18), 0));
			navLabels[i].setTextColor(on ? activeTint : th.muted);
			navLabels[i].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
			navLabels[i].setVisibility(on || act.getResources().getDisplayMetrics().widthPixels >= dp(360) ? View.VISIBLE : View.GONE);
		}
	}

	// ------------------------------------------------------------------ sidebar

	private void openDrawer() {
		if (drawerOpen) return;
		drawerOpen = true;
		drawer.setVisibility(View.VISIBLE);
		shield.setVisibility(View.VISIBLE);
		drawer.animate().translationX(0).setDuration(240).setInterpolator(new DecelerateInterpolator()).start();
		contentLayer.animate().translationX(drawerW).setDuration(240).setInterpolator(new DecelerateInterpolator()).start();
	}

	private void closeDrawer() {
		if (!drawerOpen) return;
		drawerOpen = false;
		shield.setVisibility(View.GONE);
		drawer.animate().translationX(-drawerW - dp(20)).setDuration(200).withEndAction(() -> {
			if (!drawerOpen) drawer.setVisibility(View.GONE);
		}).start();
		contentLayer.animate().translationX(0).setDuration(200).start();
	}

	private View drawerRow(int kind, String label, boolean selected, View.OnClickListener l) {
		LinearLayout r = row();
		r.setPadding(dp(14), 0, dp(14), 0);
		int activeTint = th.light ? th.accent : VTheme.blend(th.accent, 0xFFFFFFFF, 0.30f);
		if (selected) {
			r.setBackground(shape(VTheme.blend(th.surface, th.accent, 0.16f), dp(12), alpha(th.accent, 0x44)));
		} else {
			r.setBackground(ripple(0, dp(12), 0));
		}
		r.addView(icon(kind, 19, selected ? activeTint : th.muted));
		TextView t = text(label, 14, selected ? th.fg : th.fg, selected);
		t.setPadding(dp(14), 0, 0, 0);
		r.addView(t);
		r.setOnClickListener(l);
		return r;
	}

	private View buildDrawer() {
		LinearLayout panel = column();
		float rr = dp(30);
		GradientDrawable bg = new GradientDrawable();
		bg.setColor(VTheme.blend(th.bg, th.fg, 0.04f));
		bg.setCornerRadii(new float[]{0, 0, rr, rr, rr, rr, 0, 0});
		bg.setStroke(Math.max(1, dp(1)), th.border);
		panel.setBackground(bg);
		if (Build.VERSION.SDK_INT >= 21) panel.setElevation(dp(14));

		LinearLayout top = column();
		top.setPadding(dp(16), dp(22), dp(16), dp(8));
		top.setGravity(Gravity.CENTER_HORIZONTAL);
		top.addView(brandLogo(84, 22), new LinearLayout.LayoutParams(dp(84), dp(84)));
		TextView title = text("Pocket IDE", 22, th.fg, true);
		top.addView(title, lp(-2, -2, dp(12)));
		top.addView(text("Mobile Workspace · Kotlin, Android & MCP", 11, th.muted, false), lp(-2, -2, dp(2)));

		top.addView(drawerRow(Ic.HOME, "Home", lastTab == TAB_HOME, v -> {
			closeDrawer();
			showTab(TAB_HOME);
		}), lp(-1, dp(48), dp(18)));
		top.addView(drawerRow(Ic.PLUG, "MCP Studio (" + McpManager.enabledCount(act) + " active)", false, v -> {
			closeDrawer();
			host.mcpHub();
		}), lp(-1, dp(48), dp(6)));
		top.addView(drawerRow(Ic.BRANCH, "Clone GitHub Repo", false, v -> {
			closeDrawer();
			host.cloneGitHub();
		}), lp(-1, dp(48), dp(6)));
		top.addView(drawerRow(Ic.BOX, "Build Tools", false, v -> {
			closeDrawer();
			host.buildTools();
		}), lp(-1, dp(48), dp(6)));
		int apkCount = ApkVault.listApks(act).size();
		top.addView(drawerRow(Ic.ZIP, apkCount > 0 ? "Built APKs (" + apkCount + ")" : "Built APKs", false, v -> {
			closeDrawer();
			apksSheet();
		}), lp(-1, dp(48), dp(6)));
		top.addView(drawerRow(Ic.HISTORY, "Changelog", false, v -> {
			closeDrawer();
			changelogSheet();
		}), lp(-1, dp(48), dp(6)));
		top.addView(drawerRow(Ic.INFO, "App Info", false, v -> {
			closeDrawer();
			infoSheet();
		}), lp(-1, dp(48), dp(6)));
		top.addView(drawerRow(Ic.GEAR, "Settings", false, v -> {
			closeDrawer();
			host.settings();
		}), lp(-1, dp(48), dp(6)));

		boolean anyLink = false;
		for (String[] l : LINKS) if (l[1].length() > 0) anyLink = true;
		if (anyLink) {
			View line = new View(act);
			line.setBackgroundColor(th.border);
			top.addView(line, lp(-1, 1, dp(14)));
			TextView rl = text("Community", 12, th.muted, true);
			rl.setPadding(dp(14), 0, 0, 0);
			top.addView(rl, lp(-2, -2, dp(12)));
			for (final String[] l : LINKS) {
				if (l[1].length() == 0) continue;
				int kind = l[0].equals("Telegram") ? Ic.PLANE : Ic.EXTERNAL;
				top.addView(drawerRow(kind, l[0], false, v -> openLink(l[1])), lp(-1, dp(48), dp(4)));
			}
		}

		LinearLayout promo = column();
		promo.setGravity(Gravity.CENTER_HORIZONTAL);
		promo.setPadding(dp(14), dp(14), dp(14), dp(14));
		promo.setBackground(shape(th.surface, dp(22), th.border));
		promo.addView(illustration(), new LinearLayout.LayoutParams(dp(120), dp(52)));
		TextView pt = text("Turn ideas into apps anywhere", 13, th.fg, true);
		pt.setGravity(Gravity.CENTER);
		promo.addView(pt, lp(-2, -2, dp(8)));
		LinearLayout btn = row();
		btn.setGravity(Gravity.CENTER);
		btn.setBackground(studioGrad(dp(24)));
		btn.addView(text("New Project", 13, th.onAccent, true));
		ImageView arrow = icon(Ic.ARROW, 17, th.onAccent);
		LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(17), dp(17));
		blp.leftMargin = dp(6);
		btn.addView(arrow, blp);
		btn.setOnClickListener(v -> {
			closeDrawer();
			host.newProject(Templates.DEFAULT_ANDROID, false);
		});
		promo.addView(btn, lp(-1, dp(48), dp(10)));
		top.addView(promo, lp(-1, -2, dp(14)));

		ScrollView sv = new ScrollView(act);
		sv.setVerticalScrollBarEnabled(false);
		sv.addView(top);
		panel.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

		LinearLayout foot = row();
		foot.setGravity(Gravity.CENTER);
		foot.setPadding(0, dp(10), 0, dp(12));
		foot.addView(text("Pocket IDE v" + versionName(), 12, th.muted, false));
		LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(14), dp(14));
		hlp.leftMargin = dp(8);
		foot.addView(icon(Ic.HEART, 14, th.accent2), hlp);
		panel.addView(foot, new LinearLayout.LayoutParams(-1, -2));
		return panel;
	}

	// ---- sheets (changelog, app info)

	private View bulletRow(String line) {
		LinearLayout r = new LinearLayout(act);
		View dot = new View(act);
		dot.setBackground(shape(th.accent, dp(3), 0));
		LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(6), dp(6));
		dl.topMargin = dp(8);
		dl.rightMargin = dp(10);
		r.addView(dot, dl);
		TextView t = text(line, 14, th.fg, false);
		t.setLineSpacing(0, 1.12f);
		r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
		r.setPadding(0, dp(3), 0, dp(3));
		return r;
	}

	private void changelogSheet() {
		Sheet s = new Sheet(act, th).title("Changelog", "What's new in Pocket IDE");
		for (String[] c : CHANGELOG) {
			LinearLayout card = column();
			card.setPadding(dp(16), dp(14), dp(16), dp(12));
			card.setBackground(shape(th.surface, rad(18), th.border));
			TextView ver = text("v" + c[0], 13, th.accent, true);
			ver.setPadding(dp(10), dp(3), dp(10), dp(3));
			ver.setBackground(shape(alpha(th.accent, 0x26), rad(10), 0));
			card.addView(ver, new LinearLayout.LayoutParams(-2, -2));
			LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, -2);
			ll.topMargin = dp(8);
			for (String line : c[1].split("\n")) {
				String t = line.trim();
				if (t.startsWith("- ")) t = t.substring(2);
				if (t.length() == 0) continue;
				card.addView(bulletRow(t), ll);
			}
			s.add(card, 6);
		}
		s.done("Close").show();
	}

	private View kvRow(String k, String v, boolean last) {
		LinearLayout r = column();
		r.setPadding(dp(16), dp(12), dp(16), dp(12));
		TextView kk = text(k.toUpperCase(Locale.ROOT), 11, th.muted, true);
		kk.setLetterSpacing(0.08f);
		r.addView(kk);
		TextView vv = text(v, 15, th.fg, false);
		vv.setPadding(0, dp(2), 0, 0);
		vv.setTextIsSelectable(true);
		r.addView(vv);
		if (!last) {
			LinearLayout w = column();
			w.addView(r);
			View line = new View(act);
			line.setBackgroundColor(th.border);
			LinearLayout.LayoutParams ln = new LinearLayout.LayoutParams(-1, 1);
			ln.setMargins(dp(16), 0, dp(16), 0);
			w.addView(line, ln);
			return w;
		}
		return r;
	}

	private void infoSheet() {
		Sheet s = new Sheet(act, th).title("App Info", "Pocket IDE");
		LinearLayout card = column();
		card.setBackground(shape(th.surface, rad(18), th.border));
		card.addView(kvRow("Version", versionName(), false));
		card.addView(kvRow("Package", act.getPackageName(), false));
		card.addView(kvRow("Projects", String.valueOf(all.size()), false));
		card.addView(kvRow("MCP Servers", McpManager.enabledCount(act) + " active (" + McpManager.totalToolCount(act) + " tools)", false));
		card.addView(kvRow("Folder", base.getPath(), true));
		s.add(card, 6).done("Close").show();
	}

	private void openHomePalette() {
		final Sheet s = new Sheet(act, th).title("Command Palette", "Jump to any project or action");
		final EditText q = s.input("Search commands or projects…", "");
		s.add(q, 2);
		final LinearLayout results = column();
		s.add(results, 8);

		final Runnable[] renderRef = new Runnable[1];
		renderRef[0] = () -> {
			results.removeAllViews();
			String term = q.getText().toString().trim().toLowerCase(Locale.ROOT);
			String[][] actions = {
					{"New Project", "Create Kotlin, Java, Compose, or Web app"},
					{"Import ZIP", "Restore a project archive"},
					{"Clone Git Repo", "Open a GitHub repository"},
					{"MCP Studio", "Manage HTTP/SSE/JSON MCP servers"},
					{"Built APKs Vault", "Install, share, inspect & compare APKs"},
					{"Build Tools", "Kotlin compiler, Compose plugin & cache"},
					{"Learn Studio", "Interactive lessons, quizzes & sandbox"},
					{"Settings", "Theme, editor, autocomplete & memory"}
			};
			int[] icons = {Ic.PLUS, Ic.ZIP, Ic.BRANCH, Ic.PLUG, Ic.BOX, Ic.TERMINAL, Ic.CODE, Ic.GEAR};
			Runnable[] runs = {
					() -> host.newProject(Templates.DEFAULT_ANDROID, false),
					() -> host.importZip(),
					() -> host.cloneGitHub(),
					() -> host.mcpHub(),
					this::apksSheet,
					() -> host.buildTools(),
					() -> showTab(TAB_LEARN),
					() -> host.settings()
			};
			for (int i = 0; i < actions.length; i++) {
				if (!term.isEmpty() && !actions[i][0].toLowerCase(Locale.ROOT).contains(term)
						&& !actions[i][1].toLowerCase(Locale.ROOT).contains(term)) continue;
				final Runnable r = runs[i];
				results.addView(paletteRow(icons[i], actions[i][0], actions[i][1], () -> {
					s.dismiss();
					r.run();
				}), lp(-1, -2, dp(2)));
			}
			int projShown = 0;
			for (final File f : all) {
				if (projShown >= 8) break;
				String nm = f.getName();
				if (!term.isEmpty() && !nm.toLowerCase(Locale.ROOT).contains(term)) continue;
				projShown++;
				results.addView(paletteRow(Ic.FOLDER, nm, kind(f) + " project · " + ago(f.lastModified()), () -> {
					s.dismiss();
					host.openProject(f);
				}), lp(-1, -2, dp(2)));
			}
		};
		q.addTextChangedListener(new TextWatcher() {
			public void beforeTextChanged(CharSequence s1, int a, int b, int c) {}
			public void onTextChanged(CharSequence s1, int a, int b, int c) { renderRef[0].run(); }
			public void afterTextChanged(Editable e) {}
		});
		renderRef[0].run();
		s.done("Close").show();
	}

	private View paletteRow(int iconKind, String title, String sub, Runnable run) {
		LinearLayout r = row();
		r.setMinimumHeight(dp(48));
		r.setPadding(dp(10), dp(8), dp(10), dp(8));
		r.setBackground(ripple(0, dp(10), 0));
		r.addView(icon(iconKind, 18, th.accent), new LinearLayout.LayoutParams(dp(22), dp(22)));
		LinearLayout mid = column();
		mid.setPadding(dp(12), 0, 0, 0);
		mid.addView(text(title, 14, th.fg, true));
		mid.addView(text(sub, 11, th.muted, false));
		r.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
		r.setOnClickListener(v -> run.run());
		return r;
	}

	private void apksSheet() {
		Sheet s = new Sheet(act, th).title("Built APKs", "Saved visibly in " + ApkVault.VISIBLE_FOLDER_LABEL);
		final java.util.List<File> apks = ApkVault.listApks(act);
		if (apks.isEmpty()) {
			s.add(emptyState("No built APKs yet", "Any APK built on-device is automatically saved in " + ApkVault.VISIBLE_FOLDER_LABEL + " so it shows up in your Files app."), 6);
		} else {
			if (apks.size() >= 2) {
				TextView cmpBtn = text("Compare latest 2 APKs", 12, th.accent, true);
				cmpBtn.setGravity(Gravity.CENTER);
				cmpBtn.setMinimumHeight(dp(48));
				cmpBtn.setBackground(ripple(VTheme.blend(th.surface, th.accent, 0.14f), dp(10), alpha(th.accent, 0x44)));
				cmpBtn.setOnClickListener(v -> showApkCompare(apks.get(1), apks.get(0)));
				s.add(cmpBtn, 4);
			}
			for (final File apk : apks) {
				LinearLayout card = column();
				card.setPadding(dp(14), dp(12), dp(14), dp(10));
				card.setBackground(shape(th.surface, rad(14), th.border));
				card.addView(text(apk.getName(), 14, th.fg, true));
				card.addView(text(BuildToolsPaths.formatBytes(apk.length()) + "  ·  " + ago(apk.lastModified()), 12, th.muted, false), lp(-2, -2, dp(2)));

				LinearLayout actions = row();
				actions.setPadding(0, dp(8), 0, 0);
				TextView install = vaultChip("Install", true, v -> ApkVault.installApk(act, apk));
				TextView save = vaultChip("Save", false, v -> ApkVault.saveToDownloadsWithFeedback(act, apk));
				TextView share = vaultChip("Share", false, v -> ApkVault.shareApk(act, apk));
				TextView inspect = vaultChip("Size", false, v -> showApkBreakdown(apk));
				LinearLayout.LayoutParams a1 = new LinearLayout.LayoutParams(0, dp(48), 1f);
				a1.rightMargin = dp(5);
				LinearLayout.LayoutParams a2 = new LinearLayout.LayoutParams(0, dp(48), 1f);
				a2.rightMargin = dp(5);
				LinearLayout.LayoutParams a3 = new LinearLayout.LayoutParams(0, dp(48), 1f);
				a3.rightMargin = dp(5);
				LinearLayout.LayoutParams a4 = new LinearLayout.LayoutParams(0, dp(48), 1f);
				actions.addView(install, a1);
				actions.addView(save, a2);
				actions.addView(share, a3);
				actions.addView(inspect, a4);
				card.addView(actions);
				s.add(card, 6);
			}
		}
		final String lastLog = ApkVault.readLastBuildLog(act);
		if (lastLog != null && !lastLog.trim().isEmpty()) {
			s.action(Ic.HISTORY, "View Last Build Diagnostics", "Inspect saved Kotlin/build crash log", false,
					() -> host.info("Last Build Diagnostics", lastLog));
		}
		s.done("Close").show();
	}

	private TextView vaultChip(String label, boolean primary, View.OnClickListener l) {
		TextView t = text(label, 12, primary ? th.onAccent : th.fg, true);
		t.setGravity(Gravity.CENTER);
		t.setBackground(ripple(primary ? th.accent : th.bg, dp(10), primary ? 0 : th.border));
		t.setOnClickListener(l);
		return t;
	}

	private void showApkBreakdown(File apk) {
		ApkVault.SizeBreakdown b = ApkVault.inspectBreakdown(apk);
		StringBuilder sb = new StringBuilder();
		sb.append("Total size: ").append(BuildToolsPaths.formatBytes(b.totalBytes)).append(" (").append(b.entryCount).append(" entries)\n\n");
		sb.append("DEX code: ").append(BuildToolsPaths.formatBytes(b.dexBytes)).append(" (").append(b.formatPercent(b.dexBytes)).append(")\n");
		sb.append("Resources: ").append(BuildToolsPaths.formatBytes(b.resBytes)).append(" (").append(b.formatPercent(b.resBytes)).append(")\n");
		sb.append("Native libs: ").append(BuildToolsPaths.formatBytes(b.nativeBytes)).append(" (").append(b.formatPercent(b.nativeBytes)).append(")\n");
		sb.append("Assets: ").append(BuildToolsPaths.formatBytes(b.assetsBytes)).append(" (").append(b.formatPercent(b.assetsBytes)).append(")\n");
		sb.append("Other / META-INF: ").append(BuildToolsPaths.formatBytes(b.otherBytes)).append(" (").append(b.formatPercent(b.otherBytes)).append(")");
		host.info(apk.getName(), sb.toString());
	}

	private void showApkCompare(File older, File newer) {
		ApkVault.ApkDiff d = ApkVault.compare(older, newer);
		String msg = "Older: " + d.olderName + "\nNewer: " + d.newerName + "\n\n"
				+ "Total delta: " + ApkVault.ApkDiff.formatDelta(d.totalDelta) + "\n"
				+ "DEX code: " + ApkVault.ApkDiff.formatDelta(d.dexDelta) + "\n"
				+ "Resources: " + ApkVault.ApkDiff.formatDelta(d.resDelta) + "\n"
				+ "Native libs: " + ApkVault.ApkDiff.formatDelta(d.nativeDelta) + "\n"
				+ "Assets: " + ApkVault.ApkDiff.formatDelta(d.assetsDelta);
		host.info("APK Comparison", msg);
	}

	private View illustration() {
		LinearLayout w = column();
		w.setPadding(dp(10), dp(8), dp(10), dp(8));
		w.setBackground(shape(th.bg, dp(10), th.border));
		LinearLayout dots = row();
		for (int i = 0; i < 3; i++) {
			View d = new View(act);
			d.setBackground(shape(i == 0 ? th.accent : i == 1 ? th.accent2 : th.border, dp(3), 0));
			LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(6), dp(6));
			p.rightMargin = dp(4);
			dots.addView(d, p);
		}
		w.addView(dots);
		int[] widths = {70, 48, 60};
		for (int i = 0; i < 3; i++) {
			View bar = new View(act);
			bar.setBackground(shape(i == 0 ? th.accent : i == 1 ? th.accent2 : th.border, dp(2), 0));
			w.addView(bar, lp(dp(widths[i]), dp(4), dp(5)));
		}
		return w;
	}

	private void openLink(String url) {
		try {
			act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
		} catch (Exception e) {
			Toast.makeText(act, "Can't open the link", Toast.LENGTH_SHORT).show();
		}
	}

	/** Rounded-clipped realistic Pocket IDE generated brand logo. */
	private View brandLogo(int sizeDp, int radiusDp) {
		FrameLayout frame = new FrameLayout(act);
		final float radPx = dp(radiusDp);
		ImageView img = new ImageView(act);
		img.setImageResource(R.drawable.img_pocket_logo);
		img.setScaleType(ImageView.ScaleType.CENTER_CROP);
		img.setContentDescription("Pocket IDE logo");
		frame.addView(img, new FrameLayout.LayoutParams(-1, -1));
		if (Build.VERSION.SDK_INT >= 21) {
			frame.setOutlineProvider(new ViewOutlineProvider() {
				@Override
				public void getOutline(View view, Outline outline) {
					outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radPx);
				}
			});
			frame.setClipToOutline(true);
		}
		View ring = new View(act);
		GradientDrawable rg = new GradientDrawable();
		rg.setColor(0);
		rg.setCornerRadius(radPx);
		rg.setStroke(Math.max(1, dp(1)), alpha(th.accent, 0x70));
		ring.setBackground(rg);
		frame.addView(ring, new FrameLayout.LayoutParams(-1, -1));
		frame.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
		return frame;
	}

	/** Subtle geometric blueprint grid behind the Hero card. */
	private static final class StudioGridBackdrop extends View {
		private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

		StudioGridBackdrop(Context c, int c1, int c2) {
			super(c);
			dotPaint.setColor((c1 & 0x00FFFFFF) | 0x22000000);
			ringPaint.setStyle(Paint.Style.STROKE);
			ringPaint.setStrokeWidth(2f);
			ringPaint.setColor((c2 & 0x00FFFFFF) | 0x26000000);
		}

		@Override
		protected void onDraw(Canvas c) {
			int w = getWidth(), h = getHeight();
			int step = Math.max(24, w / 14);
			for (int x = step / 2; x < w; x += step) {
				for (int y = step / 2; y < h; y += step) {
					c.drawCircle(x, y, 2f, dotPaint);
				}
			}
			c.drawCircle(w * 0.88f, h * 0.25f, Math.min(w, h) * 0.36f, ringPaint);
			c.drawCircle(w * 0.88f, h * 0.25f, Math.min(w, h) * 0.22f, ringPaint);
		}
	}
}
