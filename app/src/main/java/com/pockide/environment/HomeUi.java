package com.pockide.environment;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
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
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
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
 * The home screen: sliding sidebar, welcome header, restore card, project cards, floating New Project button
 * and a Home / Projects / Templates bar. It only draws; everything it does to the app goes through Host.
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
	/** Tab that stays selected while the screen is rebuilt (theme change, closing a project). */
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
	private View[] navPills;
	private LinearLayout listBox;
	private LinearLayout templateListBox;
	private EditText searchBox;
	private boolean drawerOpen, focusSearch;
	private int drawerW;
	private int templateCat = Templates.CAT_ALL;
	private String query = "";
	private LearnSheetUi learnUi;

	HomeUi(Activity act, VTheme th, File base, Host host) {
		this.act = act;
		this.th = th;
		this.base = base;
		this.host = host;
	}

	// ------------------------------------------------------------------ small helpers

	private int dp(int v) {
		return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f);
	}

	/** Corner radius in px, scaled by the theme like everywhere else in the app. */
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

	/** The orange gradient used by the selected sidebar row and the New Project buttons. */
	private GradientDrawable orange(float radiusPx) {
		GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
				new int[]{VTheme.blend(th.accent, 0xFFFFFFFF, 0.22f), th.accent});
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
			// fall back to the changelog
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

	// ------------------------------------------------------------------ the screen

	View build() {
		loadProjects();
		root = new FrameLayout(act);
		root.setBackground(th.glass()
				? new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{th.bgTop, th.bgBottom})
				: shape(th.bg, 0, 0));
		int sw = act.getResources().getDisplayMetrics().widthPixels;
		drawerW = Math.min(dp(280), (int) (sw * 0.66f));

		// page on top, bottom bar docked underneath it: nothing floats over the project list any more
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

	/** Handles the back button: closes the sidebar, then returns to the Home tab. */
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

	/** A project's file count arrived: update its card without rebuilding the list. */
	void countReady(String path) {
		TextView t = subs.get(path);
		if (t != null) t.setText(subText(new File(path)));
	}

	private void showTab(int tab) {
		lastTab = tab;
		subs.clear();
		listBox = null;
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
		sv.addView(col);
		return sv;
	}

	private LinearLayout pageColumn() {
		LinearLayout col = column();
		col.setPadding(dp(16), dp(10), dp(16), dp(28));
		return col;
	}

	/** Round 44dp button with a hairline edge (menu, search). */
	private View roundButton(int kind, String description, View.OnClickListener l) {
		FrameLayout f = new FrameLayout(act);
		f.setBackground(ripple(th.surface, dp(22), th.border));
		f.setContentDescription(description);
		ImageView ic = icon(kind, 20, th.fg);
		FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER);
		f.addView(ic, p);
		f.setOnClickListener(l);
		f.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
		return f;
	}

	/** Round 44dp orange button (new project). */
	private View accentButton(int kind, String description, View.OnClickListener l) {
		FrameLayout f = new FrameLayout(act);
		f.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), orange(dp(22)), null));
		f.setContentDescription(description);
		f.addView(icon(kind, 20, th.onAccent), new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
		f.setOnClickListener(l);
		f.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
		return f;
	}

	/** mode 0: menu + search, 1: menu + new project, 2: menu only. */
	private View topRow(int mode) {
		LinearLayout r = row();
		r.addView(roundButton(Ic.MENU, "Menu", v -> openDrawer()));
		View gap = new View(act);
		r.addView(gap, new LinearLayout.LayoutParams(0, 1, 1f));
		if (mode == 0) {
			r.addView(roundButton(Ic.SEARCH, "Search projects", v -> {
				focusSearch = true;
				showTab(TAB_PROJECTS);
			}));
		} else if (mode == 1) {
			r.addView(accentButton(Ic.PLUS, "New project", v -> host.newProject(Templates.DEFAULT_ANDROID, false)));
		}
		return r;
	}

	/** Big square action card on the Home tab. */
	private View actionCard(int kind, String title, String sub, boolean primary, View.OnClickListener l) {
		LinearLayout c = column();
		c.setPadding(dp(16), dp(14), dp(16), dp(14));
		if (primary) {
			GradientDrawable mask = new GradientDrawable();
			mask.setColor(0xFFFFFFFF);
			mask.setCornerRadius(rad(22));
			c.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), orange(rad(22)), mask));
		} else {
			c.setBackground(ripple(th.surface, rad(22), th.border));
		}
		FrameLayout badge = new FrameLayout(act);
		badge.setBackground(shape(primary ? 0x26000000 : alpha(th.accent, 0x22), dp(12), 0));
		badge.addView(icon(kind, 20, primary ? th.onAccent : th.accent), new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
		c.addView(badge, new LinearLayout.LayoutParams(dp(40), dp(40)));
		c.addView(new View(act), new LinearLayout.LayoutParams(1, 0, 1f));
		TextView t = text(title, 16, primary ? th.onAccent : th.fg, true);
		t.setSingleLine(true);
		c.addView(t);
		TextView sd = text(sub, 12, primary ? alpha(th.onAccent, 0xB8) : th.muted, false);
		sd.setSingleLine(true);
		sd.setEllipsize(TextUtils.TruncateAt.END);
		c.addView(sd, lp(-2, -2, dp(1)));
		c.setOnClickListener(l);
		return c;
	}

	// ---- Home tab

	private View homeTab() {
		LinearLayout col = pageColumn();
		col.addView(topRow(0));

		col.addView(text("Welcome back! 👋", 26, th.fg, true), lp(-2, -2, dp(18)));
		col.addView(text("Let's build something amazing together.", 15, th.muted, false), lp(-2, -2, dp(4)));

		// two quick actions side by side + Clone GitHub card below
		LinearLayout actions = new LinearLayout(act);
		actions.addView(actionCard(Ic.PLUS, "New Project", "Pick a template & start", true, v -> host.newProject(Templates.DEFAULT_ANDROID, false)), new LinearLayout.LayoutParams(0, dp(116), 1f));
		LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, dp(116), 1f);
		rl.leftMargin = dp(12);
		actions.addView(actionCard(Ic.HISTORY, "Import ZIP", "Open .zip or .poc project", false, v -> host.importZip()), rl);
		col.addView(actions, lp(-1, -2, dp(22)));

		LinearLayout cloneCard = row();
		cloneCard.setPadding(dp(14), dp(12), dp(14), dp(12));
		cloneCard.setBackground(ripple(th.surface, rad(18), th.border));
		cloneCard.addView(tile(Ic.BRANCH, 20, 40), new LinearLayout.LayoutParams(dp(40), dp(40)));
		LinearLayout cloneMid = column();
		cloneMid.setPadding(dp(12), 0, dp(8), 0);
		cloneMid.addView(text("Clone GitHub Repository", 15, th.fg, true));
		cloneMid.addView(text("Public or private repo · pull & push commits cleanly", 12, th.muted, false));
		cloneCard.addView(cloneMid, new LinearLayout.LayoutParams(0, -2, 1f));
		cloneCard.addView(icon(Ic.ARROW, 18, th.accent));
		cloneCard.setOnClickListener(v -> host.cloneGitHub());
		col.addView(cloneCard, lp(-1, -2, dp(10)));

		// Learn Coding banner card with live progress
		LinearLayout learnCard = row();
		learnCard.setPadding(dp(14), dp(12), dp(14), dp(12));
		learnCard.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
				new int[]{VTheme.blend(th.surface, th.accent, 0.16f), th.surface}));
		learnCard.addView(tile(Ic.SPARK, 20, 40), new LinearLayout.LayoutParams(dp(40), dp(40)));
		LinearLayout learnMid = column();
		learnMid.setPadding(dp(12), 0, dp(8), 0);
		learnMid.addView(text("Learn Kotlin, Java, HTML & more", 15, th.fg, true));
		int lDone = LearnCatalog.totalCompleted(act);
		int lTotal = LearnCatalog.totalLessons();
		int lXp = LearnProgress.xp(act);
		int lStreak = LearnProgress.streak(act);
		String lSub = lDone + "/" + lTotal + " lessons";
		if (lXp > 0) lSub += " · ⚡ " + lXp + " XP";
		if (lStreak > 0) lSub += " · 🔥 " + lStreak + "d";
		else lSub += " · Quizzes & live practice";
		learnMid.addView(text(lSub, 12, th.muted, false));
		learnCard.addView(learnMid, new LinearLayout.LayoutParams(0, -2, 1f));
		TextView goBadge = text("LEARN", 10, th.onAccent, true);
		goBadge.setPadding(dp(9), dp(4), dp(9), dp(4));
		goBadge.setBackground(orange(rad(10)));
		learnCard.addView(goBadge);
		learnCard.setOnClickListener(v -> showTab(TAB_LEARN));
		col.addView(learnCard, lp(-1, -2, dp(10)));

		// recent projects
		LinearLayout head = row();
		head.addView(text("Recent projects", 20, th.fg, true), new LinearLayout.LayoutParams(0, -2, 1f));
		if (!all.isEmpty()) {
			LinearLayout see = row();
			see.setPadding(dp(10), dp(6), dp(6), dp(6));
			see.addView(text("See all", 14, th.accent, true));
			ImageView ar = icon(Ic.ARROW, 16, th.accent);
			LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(16), dp(16));
			alp.leftMargin = dp(6);
			see.addView(ar, alp);
			see.setBackground(ripple(0, rad(14), 0));
			see.setOnClickListener(v -> showTab(TAB_PROJECTS));
			head.addView(see);
		}
		col.addView(head, lp(-1, -2, dp(26)));

		if (all.isEmpty()) {
			col.addView(emptyState("No projects yet", "Tap New Project to start, or restore a backup."), lp(-1, -2, dp(12)));
		}
		for (int i = 0; i < all.size() && i < 4; i++) col.addView(projectCard(all.get(i)), lp(-1, -2, dp(10)));
		return scroller(col);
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
		col.addView(head, lp(-1, -2, dp(18)));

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
			public void beforeTextChanged(CharSequence s, int a, int b, int c) {
			}

			public void onTextChanged(CharSequence s, int a, int b, int c) {
				query = s.toString().trim().toLowerCase(Locale.ROOT);
				fillList();
			}

			public void afterTextChanged(Editable e) {
			}
		});
		box.addView(searchBox, new LinearLayout.LayoutParams(0, -2, 1f));
		col.addView(box, lp(-1, -2, dp(16)));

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
					all.isEmpty() ? "Tap New Project to start one." : "No project is called \"" + query + "\"."), lp(-1, -2, dp(12)));
		}
	}

	// ---- Templates tab

	private View templatesTab() {
		LinearLayout col = pageColumn();
		col.addView(topRow(2));
		col.addView(text("Templates", 26, th.fg, true), lp(-2, -2, dp(18)));
		col.addView(text("Choose a starter stack — Basic Views, Jetpack Compose, Web, or Console.", 15, th.muted, false), lp(-2, -2, dp(4)));

		android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(act);
		hsv.setHorizontalScrollBarEnabled(false);
		LinearLayout catRow = row();
		final TextView[] catBtns = new TextView[Templates.CAT_NAMES.length];
		for (int c = 0; c < Templates.CAT_NAMES.length; c++) {
			final int cat = c;
			TextView chip = text(Templates.CAT_NAMES[c], 13, c == templateCat ? th.accent : th.muted, c == templateCat);
			chip.setMinHeight(dp(48));
			chip.setGravity(Gravity.CENTER);
			chip.setPadding(dp(16), dp(8), dp(16), dp(8));
			chip.setBackground(ripple(c == templateCat ? alpha(th.accent, 0x26) : th.surface, rad(18),
					c == templateCat ? th.accent : th.border));
			chip.setOnClickListener(v -> {
				templateCat = cat;
				for (int k = 0; k < catBtns.length; k++) {
					boolean on = k == templateCat;
					catBtns[k].setTextColor(on ? th.accent : th.muted);
					catBtns[k].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
					catBtns[k].setBackground(ripple(on ? alpha(th.accent, 0x26) : th.surface, rad(18),
							on ? th.accent : th.border));
				}
				fillTemplates();
			});
			LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
			clp.rightMargin = dp(8);
			catBtns[c] = chip;
			catRow.addView(chip, clp);
		}
		hsv.addView(catRow);
		col.addView(hsv, lp(-1, -2, dp(16)));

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
		card.addView(tile(templateIcon(idx), 24, 54), new LinearLayout.LayoutParams(dp(54), dp(54)));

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

	/** Dark rounded square with an orange icon (project and template avatar). */
	private View tile(int kind, int iconDp, int sizeDp) {
		FrameLayout f = new FrameLayout(act);
		f.setBackground(shape(VTheme.blend(th.bg, 0xFF000000, 0.6f), rad(16), alpha(th.accent, 0x33)));
		f.addView(icon(kind, iconDp, th.accent), new FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER));
		return f;
	}

	private View emptyState(String title, String sub) {
		LinearLayout c = column();
		c.setGravity(Gravity.CENTER_HORIZONTAL);
		c.setPadding(dp(20), dp(36), dp(20), dp(20));
		c.addView(icon(Ic.FOLDER_PLUS, 52, th.muted));
		TextView t = text(title, 17, th.fg, true);
		t.setPadding(0, dp(12), 0, dp(4));
		c.addView(t);
		TextView s = text(sub, 14, th.muted, false);
		s.setGravity(Gravity.CENTER);
		c.addView(s);
		return c;
	}

	private String subText(File f) {
		Integer n = host.count(f);
		return (n == null ? "…" : n + (n == 1 ? " file" : " files")) + "  ·  " + ago(f.lastModified());
	}

	private View projectCard(final File f) {
		LinearLayout card = row();
		card.setPadding(dp(12), dp(12), dp(12), dp(12));
		card.setBackground(ripple(th.surface, rad(20), th.border));
		card.addView(tile(Ic.CODE, 24, 52), new LinearLayout.LayoutParams(dp(52), dp(52)));

		LinearLayout mid = column();
		mid.setPadding(dp(14), 0, dp(8), 0);
		TextView name = text(f.getName(), 16, th.fg, true);
		name.setSingleLine(true);
		name.setEllipsize(TextUtils.TruncateAt.END);
		mid.addView(name);

		LinearLayout meta = row();
		TextView pill = text(kind(f), 11, th.accent, true);
		pill.setPadding(dp(8), dp(2), dp(8), dp(2));
		pill.setBackground(shape(alpha(th.accent, 0x26), rad(8), 0));
		meta.addView(pill);
		TextView sub = text(subText(f), 12, th.muted, false);
		sub.setSingleLine(true);
		sub.setEllipsize(TextUtils.TruncateAt.END);
		sub.setPadding(dp(8), 0, 0, 0);
		subs.put(f.getPath(), sub);
		meta.addView(sub, new LinearLayout.LayoutParams(0, -2, 1f));
		mid.addView(meta, lp(-1, -2, dp(5)));

		String pkg = AndroidProject.packageOf(f);
		TextView third = text(pkg != null ? pkg : "Local project", 12, th.muted, false);
		third.setSingleLine(true);
		third.setEllipsize(TextUtils.TruncateAt.END);
		mid.addView(third, lp(-2, -2, dp(4)));
		card.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

		FrameLayout more = new FrameLayout(act);
		more.setBackground(ripple(alpha(th.fg, 0x12), dp(18), 0));
		more.setContentDescription("Project menu");
		more.addView(icon(Ic.MORE, 18, th.fg), new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
		more.setOnClickListener(v -> host.projectMenu(f));
		card.addView(more, new LinearLayout.LayoutParams(dp(36), dp(36)));

		card.setOnClickListener(v -> host.openProject(f));
		card.setOnLongClickListener(v -> {
			host.projectMenu(f);
			return true;
		});
		return card;
	}

	// ---- bottom bar

	private View buildNav() {
		LinearLayout wrap = column();
		wrap.setBackgroundColor(th.bar);
		View line = new View(act);
		line.setBackgroundColor(th.border);
		wrap.addView(line, new LinearLayout.LayoutParams(-1, 1));

		LinearLayout n = new LinearLayout(act);
		n.setPadding(dp(8), dp(8), dp(8), dp(8));
		String[] names = {"Home", "Projects", "Templates", "Learn"};
		int[] kinds = {Ic.HOME, Ic.GRID, Ic.BOX, Ic.SPARK};
		navIcons = new ImageView[4];
		navLabels = new TextView[4];
		navPills = new View[4];
		for (int i = 0; i < 4; i++) {
			final int tab = i;
			LinearLayout item = column();
			item.setGravity(Gravity.CENTER_HORIZONTAL);
			item.setMinimumHeight(dp(48));
			item.setBackground(ripple(0, dp(16), 0));

			FrameLayout pill = new FrameLayout(act);
			navIcons[i] = icon(kinds[i], 21, th.muted);
			pill.addView(navIcons[i], new FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER));
			navPills[i] = pill;
			item.addView(pill, new LinearLayout.LayoutParams(dp(54), dp(30)));

			TextView lab = text(names[i], 11, th.muted, false);
			lab.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f); // dp, so a big system font cannot break the bar
			lab.setSingleLine(true);
			lab.setGravity(Gravity.CENTER);
			lab.setIncludeFontPadding(false);
			navLabels[i] = lab;
			item.addView(lab, lp(-2, -2, dp(3)));

			item.setOnClickListener(v -> {
				if (tab != lastTab) showTab(tab);
			});
			n.addView(item, new LinearLayout.LayoutParams(0, -2, 1f));
		}
		wrap.addView(n, new LinearLayout.LayoutParams(-1, -2));
		return wrap;
	}

	private void styleNav() {
		if (navIcons == null) return;
		int[] kinds = {Ic.HOME, Ic.GRID, Ic.BOX, Ic.SPARK};
		for (int i = 0; i < 4; i++) {
			boolean on = i == lastTab;
			navIcons[i].setImageDrawable(new Ic(kinds[i], on ? th.accent : th.muted));
			navPills[i].setBackground(on ? shape(alpha(th.accent, 0x2E), dp(16), 0) : null);
			navLabels[i].setTextColor(on ? th.accent : th.muted);
			navLabels[i].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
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
		if (selected) {
			GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{alpha(th.accent, 0xE0), alpha(th.accent, 0x55)});
			g.setCornerRadius(dp(24));
			r.setBackground(g);
		} else {
			r.setBackground(ripple(0, dp(24), 0));
		}
		r.addView(icon(kind, 22, th.fg));
		TextView t = text(label, 15, th.fg, selected);
		t.setPadding(dp(14), 0, 0, 0);
		r.addView(t);
		r.setOnClickListener(l);
		return r;
	}

	private View buildDrawer() {
		LinearLayout panel = column();
		float rr = dp(32);
		GradientDrawable bg = new GradientDrawable();
		bg.setColor(VTheme.blend(th.bg, th.fg, 0.04f));
		bg.setCornerRadii(new float[]{0, 0, rr, rr, rr, rr, 0, 0});
		bg.setStroke(Math.max(1, dp(1)), th.border);
		panel.setBackground(bg);
		if (Build.VERSION.SDK_INT >= 21) panel.setElevation(dp(12));

		LinearLayout top = column();
		top.setPadding(dp(16), dp(22), dp(16), dp(8));
		top.setGravity(Gravity.CENTER_HORIZONTAL);
		FrameLayout logo = new FrameLayout(act);
		logo.setBackground(shape(0xFF000000, dp(26), alpha(th.accent, 0x44)));
		logo.addView(icon(Ic.CODE, 44, th.accent), new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER));
		top.addView(logo, new LinearLayout.LayoutParams(dp(86), dp(86)));
		TextView title = text("Pocket IDE", 22, th.fg, true);
		top.addView(title, lp(-2, -2, dp(12)));
		top.addView(text("Build • Code • Learn", 13, th.muted, false), lp(-2, -2, dp(2)));

		top.addView(drawerRow(Ic.HOME, "Home", lastTab == TAB_HOME, v -> {
			closeDrawer();
			showTab(TAB_HOME);
		}), lp(-1, dp(48), dp(22)));
		top.addView(drawerRow(Ic.HISTORY, "Changelog", false, v -> {
			closeDrawer();
			changelogSheet();
		}), lp(-1, dp(48), dp(6)));
		top.addView(drawerRow(Ic.INFO, "App Info", false, v -> {
			closeDrawer();
			infoSheet();
		}), lp(-1, dp(48), dp(6)));
		top.addView(drawerRow(Ic.BRANCH, "Clone GitHub Repo", false, v -> {
			closeDrawer();
			host.cloneGitHub();
		}), lp(-1, dp(48), dp(6)));
		top.addView(drawerRow(Ic.BOX, "Build Tools", false, v -> {
			closeDrawer();
			host.buildTools();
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
			top.addView(line, lp(-1, 1, dp(16)));
			TextView rl = text("Related Links", 15, th.muted, false);
			rl.setPadding(dp(14), 0, 0, 0);
			top.addView(rl, lp(-2, -2, dp(14)));
			for (final String[] l : LINKS) {
				if (l[1].length() == 0) continue;
				int kind = l[0].equals("Telegram") ? Ic.PLANE : Ic.EXTERNAL;
				top.addView(drawerRow(kind, l[0], false, v -> openLink(l[1])), lp(-1, dp(46), dp(4)));
			}
		}
		ScrollView sv = new ScrollView(act);
		sv.setVerticalScrollBarEnabled(false);
		sv.addView(top);
		panel.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

		// promo card
		LinearLayout promo = column();
		promo.setGravity(Gravity.CENTER_HORIZONTAL);
		promo.setPadding(dp(14), dp(14), dp(14), dp(14));
		promo.setBackground(shape(th.surface, dp(24), th.border));
		promo.addView(illustration(), new LinearLayout.LayoutParams(dp(120), dp(56)));
		TextView pt = text("Turn your ideas into apps!", 14, th.fg, false);
		pt.setGravity(Gravity.CENTER);
		promo.addView(pt, lp(-2, -2, dp(8)));
		LinearLayout btn = row();
		btn.setGravity(Gravity.CENTER);
		btn.setBackground(orange(dp(24)));
		btn.addView(text("New Project", 14, th.onAccent, true));
		ImageView arrow = icon(Ic.ARROW, 18, th.onAccent);
		LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(18), dp(18));
		blp.leftMargin = dp(8);
		btn.addView(arrow, blp);
		btn.setOnClickListener(v -> {
			closeDrawer();
			host.newProject(Templates.DEFAULT_ANDROID, false);
		});
		promo.addView(btn, lp(-1, dp(44), dp(10)));
		LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
		plp.setMargins(dp(14), dp(6), dp(14), 0);
		panel.addView(promo, plp);

		LinearLayout foot = row();
		foot.setGravity(Gravity.CENTER);
		foot.setPadding(0, dp(12), 0, dp(14));
		foot.addView(text("Pocket IDE v" + versionName(), 12, th.muted, false));
		LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(14), dp(14));
		hlp.leftMargin = dp(8);
		foot.addView(icon(Ic.HEART, 14, th.muted), hlp);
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
		card.addView(kvRow("Folder", base.getPath(), true));
		s.add(card, 6).done("Close").show();
	}

	/** Tiny code-window picture for the promo card. */
	private View illustration() {
		LinearLayout w = column();
		w.setPadding(dp(10), dp(8), dp(10), dp(8));
		w.setBackground(shape(th.bg, dp(10), th.border));
		LinearLayout dots = row();
		for (int i = 0; i < 3; i++) {
			View d = new View(act);
			d.setBackground(shape(i == 0 ? th.accent : th.border, dp(3), 0));
			LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(6), dp(6));
			p.rightMargin = dp(4);
			dots.addView(d, p);
		}
		w.addView(dots);
		int[] widths = {70, 48, 60};
		for (int i = 0; i < 3; i++) {
			View bar = new View(act);
			bar.setBackground(shape(i == 0 ? th.accent : th.border, dp(2), 0));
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
}
