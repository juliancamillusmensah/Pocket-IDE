package com.pockide.environment;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import dalvik.system.DexClassLoader;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * On-device Kotlin & Java Unit Test Runner (Material 3 XML edition).
 * Discovers @Test classes in src/test, app/src/test, or open *Test.{java,kt} files,
 * injects an ephemeral JUnit 4 shim (@Test, @Before, @After, @Ignore, Assert), compiles via
 * ECJ / Kotlinc -> D8 -> DexClassLoader, executes each test method, and displays M3 metric & report cards.
 */
final class UnitTestRunnerUi {

	static final class TestCaseResult {
		final String className;
		final String methodName;
		final boolean passed;
		final boolean skipped;
		final long durationMs;
		final String error;

		TestCaseResult(String className, String methodName, boolean passed, boolean skipped, long durationMs, String error) {
			this.className = className;
			this.methodName = methodName;
			this.passed = passed;
			this.skipped = skipped;
			this.durationMs = durationMs;
			this.error = error == null ? "" : error;
		}
	}

	static final class SuiteReport {
		boolean compiled;
		String compileError = "";
		long totalMs;
		final ArrayList<TestCaseResult> cases = new ArrayList<TestCaseResult>();

		int passedCount() {
			int n = 0;
			for (TestCaseResult c : cases) if (c.passed && !c.skipped) n++;
			return n;
		}

		int failedCount() {
			int n = 0;
			for (TestCaseResult c : cases) if (!c.passed && !c.skipped) n++;
			return n;
		}

		int skippedCount() {
			int n = 0;
			for (TestCaseResult c : cases) if (c.skipped) n++;
			return n;
		}
	}

	private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
	private static final Pattern PKG_PAT = Pattern.compile("(?m)^\\s*package\\s+([A-Za-z0-9_.]+)");
	private static final Pattern CLASS_PAT = Pattern.compile("\\bclass\\s+([A-Za-z_][A-Za-z0-9_]*)");

	private UnitTestRunnerUi() {}

	/** Discovers test source files and class FQNs for a project + optional active file. */
	static List<File> discoverTestFiles(File projectRoot, File activeFile) {
		LinkedHashSet<File> out = new LinkedHashSet<File>();
		String[] testRoots = {"app/src/test/java", "app/src/test/kotlin", "src/test/java", "src/test/kotlin"};
		if (projectRoot != null) {
			for (String r : testRoots) {
				File dir = new File(projectRoot, r);
				if (dir.isDirectory()) collectSourceFiles(dir, out);
			}
			// Also scan root for *Test.java / *Test.kt in single-file / scratch projects
			File[] top = projectRoot.listFiles();
			if (top != null) {
				for (File f : top) {
					if (f.isFile() && isTestSourceName(f.getName())) out.add(f);
				}
			}
		}
		if (activeFile != null && activeFile.isFile() && isSourceName(activeFile.getName())) {
			String txt = Fs.read(activeFile);
			if (isTestSourceName(activeFile.getName()) || (txt != null && txt.contains("@Test"))) {
				out.add(activeFile);
			}
		}
		return new ArrayList<File>(out);
	}

	static List<String> extractTestClassFqns(List<File> testFiles) {
		ArrayList<String> fqns = new ArrayList<String>();
		for (File f : testFiles) {
			String txt = Fs.read(f);
			if (txt == null || !txt.contains("@Test")) continue;
			String pkg = "";
			Matcher pm = PKG_PAT.matcher(txt);
			if (pm.find()) pkg = pm.group(1).trim();
			Matcher cm = CLASS_PAT.matcher(txt);
			while (cm.find()) {
				String cls = cm.group(1);
				String fqn = pkg.isEmpty() ? cls : pkg + "." + cls;
				if (!fqns.contains(fqn)) fqns.add(fqn);
			}
		}
		return fqns;
	}

	/** Ephemeral pure-Java JUnit 4 shim written only to work/junit_shim during test compilation. */
	static void writeJunitShim(File shimRoot) {
		File pkgDir = new File(shimRoot, "org/junit");
		pkgDir.mkdirs();
		Fs.write(new File(pkgDir, "Test.java"),
				"package org.junit;\n"
						+ "import java.lang.annotation.*;\n"
						+ "@Retention(RetentionPolicy.RUNTIME)\n"
						+ "@Target(ElementType.METHOD)\n"
						+ "public @interface Test {\n"
						+ "    Class<? extends Throwable> expected() default None.class;\n"
						+ "    long timeout() default 0L;\n"
						+ "    class None extends Throwable {}\n"
						+ "}\n");
		Fs.write(new File(pkgDir, "Before.java"),
				"package org.junit;\nimport java.lang.annotation.*;\n@Retention(RetentionPolicy.RUNTIME)\n@Target(ElementType.METHOD)\npublic @interface Before {}\n");
		Fs.write(new File(pkgDir, "After.java"),
				"package org.junit;\nimport java.lang.annotation.*;\n@Retention(RetentionPolicy.RUNTIME)\n@Target(ElementType.METHOD)\npublic @interface After {}\n");
		Fs.write(new File(pkgDir, "Ignore.java"),
				"package org.junit;\nimport java.lang.annotation.*;\n@Retention(RetentionPolicy.RUNTIME)\n@Target({ElementType.METHOD, ElementType.TYPE})\npublic @interface Ignore { String value() default \"\"; }\n");
		Fs.write(new File(pkgDir, "Assert.java"),
				"package org.junit;\n"
						+ "import java.util.Objects;\n"
						+ "public class Assert {\n"
						+ "    public static void fail(String msg) { throw new AssertionError(msg == null ? \"Test failed\" : msg); }\n"
						+ "    public static void assertTrue(boolean cond) { assertTrue(\"Expected true\", cond); }\n"
						+ "    public static void assertTrue(String msg, boolean cond) { if (!cond) fail(msg); }\n"
						+ "    public static void assertFalse(boolean cond) { assertFalse(\"Expected false\", cond); }\n"
						+ "    public static void assertFalse(String msg, boolean cond) { if (cond) fail(msg); }\n"
						+ "    public static void assertNull(Object obj) { if (obj != null) fail(\"Expected null but was \" + obj); }\n"
						+ "    public static void assertNotNull(Object obj) { if (obj == null) fail(\"Expected non-null\"); }\n"
						+ "    public static void assertEquals(Object exp, Object act) { assertEquals(\"Mismatch\", exp, act); }\n"
						+ "    public static void assertEquals(String msg, Object exp, Object act) { if (!Objects.equals(exp, act)) fail(msg + \": expected <\" + exp + \"> but was <\" + act + \">\"); }\n"
						+ "    public static void assertEquals(long exp, long act) { if (exp != act) fail(\"Expected <\" + exp + \"> but was <\" + act + \">\"); }\n"
						+ "    public static void assertEquals(double exp, double act, double delta) { if (Math.abs(exp - act) > delta) fail(\"Expected <\" + exp + \"> but was <\" + act + \">\"); }\n"
						+ "    public static void assertNotEquals(Object a, Object b) { if (Objects.equals(a, b)) fail(\"Values should differ: \" + a); }\n"
						+ "    public static void assertSame(Object exp, Object act) { if (exp != act) fail(\"Not same instance\"); }\n"
						+ "    public static void assertNotSame(Object a, Object b) { if (a == b) fail(\"Expected distinct instances\"); }\n"
						+ "}\n");
	}

	static void show(final Activity act, final VTheme th, final File projectRoot, final File activeFile) {
		final float d = act.getResources().getDisplayMetrics().density;
		LayoutInflater inflater = M3Ui.inflater(act);
		View root = inflater.inflate(R.layout.sheet_unit_tests_m3, null, false);
		final Sheet sh = new Sheet(act, th).title("Unit Test Runner", "On-device @Test runner for Java & Kotlin");

		MaterialCardView statusCard = root.findViewById(R.id.test_status_card);
		M3Ui.styleElevatedCard(act, statusCard, th, 16);
		final ProgressBar progress = root.findViewById(R.id.test_progress);
		progress.setIndeterminateTintList(ColorStateList.valueOf(th.accent));
		final TextView summaryTv = root.findViewById(R.id.test_summary_text);
		summaryTv.setTextColor(th.accent);

		final LinearLayout metricsRow = root.findViewById(R.id.test_metrics_row);
		MaterialCardView cardPassed = root.findViewById(R.id.test_card_passed);
		MaterialCardView cardFailed = root.findViewById(R.id.test_card_failed);
		MaterialCardView cardSkipped = root.findViewById(R.id.test_card_skipped);
		MaterialCardView cardTime = root.findViewById(R.id.test_card_time);
		M3Ui.styleElevatedCard(act, cardPassed, th, 12);
		M3Ui.styleElevatedCard(act, cardFailed, th, 12);
		M3Ui.styleElevatedCard(act, cardSkipped, th, 12);
		M3Ui.styleElevatedCard(act, cardTime, th, 12);

		((TextView) root.findViewById(R.id.test_lbl_passed)).setTextColor(th.muted);
		((TextView) root.findViewById(R.id.test_lbl_failed)).setTextColor(th.muted);
		((TextView) root.findViewById(R.id.test_lbl_skipped)).setTextColor(th.muted);
		((TextView) root.findViewById(R.id.test_lbl_time)).setTextColor(th.muted);
		final TextView valPassed = root.findViewById(R.id.test_val_passed);
		final TextView valFailed = root.findViewById(R.id.test_val_failed);
		final TextView valSkipped = root.findViewById(R.id.test_val_skipped);
		final TextView valTime = root.findViewById(R.id.test_val_time);
		valPassed.setTextColor(0xFF4ADE80);
		valFailed.setTextColor(th.error);
		valSkipped.setTextColor(th.muted);
		valTime.setTextColor(th.fg);

		final ChipGroup filterGroup = root.findViewById(R.id.test_filter_chips);
		final String[] filters = {"All", "Failed", "Passed"};
		final String[] activeFilter = {"All"};
		final SuiteReport[] latestRep = {null};

		final LinearLayout resultsBox = root.findViewById(R.id.test_results_box);
		final String[] reportClipboard = {""};
		final Handler ui = new Handler(Looper.getMainLooper());

		final Runnable renderCases = () -> {
			resultsBox.removeAllViews();
			SuiteReport rep = latestRep[0];
			if (rep == null) return;
			if (!rep.compiled) {
				MaterialCardView errCard = new MaterialCardView(M3Ui.themedContext(act));
				M3Ui.styleCard(act, errCard, th, 14, false);
				errCard.setStrokeColor(th.error);
				TextView errTv = txt(act, rep.compileError, 11.5f, 0xFFFF8080, false);
				errTv.setTypeface(Typeface.MONOSPACE);
				errTv.setTextIsSelectable(true);
				errTv.setPadding((int) (12 * d), (int) (12 * d), (int) (12 * d), (int) (12 * d));
				errCard.addView(errTv);
				resultsBox.addView(errCard);
				return;
			}
			if (rep.cases.isEmpty()) {
				resultsBox.addView(txt(act, "No @Test methods found. Add a *Test.java or *Test.kt file under app/src/test/.",
						12.5f, th.muted, false));
				return;
			}
			int shown = 0;
			String fMode = activeFilter[0];
			for (TestCaseResult r : rep.cases) {
				if ("Failed".equals(fMode) && (r.passed || r.skipped)) continue;
				if ("Passed".equals(fMode) && (!r.passed || r.skipped)) continue;
				shown++;
				String icon = r.skipped ? "○" : (r.passed ? "✓" : "✕");
				int col = r.skipped ? th.muted : (r.passed ? 0xFF4ADE80 : th.error);
				MaterialCardView card = new MaterialCardView(M3Ui.themedContext(act));
				M3Ui.styleCard(act, card, th, 14, false);
				if (!r.passed && !r.skipped) card.setStrokeColor(th.error);

				LinearLayout inner = new LinearLayout(act);
				inner.setOrientation(LinearLayout.VERTICAL);
				inner.setPadding((int) (14 * d), (int) (11 * d), (int) (14 * d), (int) (11 * d));

				LinearLayout top = new LinearLayout(act);
				top.setGravity(Gravity.CENTER_VERTICAL);
				TextView name = txt(act, icon + "  " + simpleName(r.className) + "." + r.methodName, 13, col, true);
				top.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
				top.addView(txt(act, r.durationMs + " ms", 11, th.muted, false));
				inner.addView(top);

				if (!r.error.isEmpty()) {
					TextView err = txt(act, r.error, 11, 0xFFFF9B9B, false);
					err.setTypeface(Typeface.MONOSPACE);
					err.setPadding(0, (int) (6 * d), 0, 0);
					err.setTextIsSelectable(true);
					inner.addView(err);
				}
				card.addView(inner);
				LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
				clp.topMargin = (int) (8 * d);
				resultsBox.addView(card, clp);
			}
			if (shown == 0) {
				TextView none = txt(act, "No " + fMode.toLowerCase(Locale.ROOT) + " tests in this run.", 12.5f, th.muted, false);
				none.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
				resultsBox.addView(none);
			}
		};

		for (final String fn : filters) {
			Chip c = M3Ui.makeChip(act, th, fn, "All".equals(fn), v -> {
				activeFilter[0] = fn;
				for (int i = 0; i < filterGroup.getChildCount(); i++) {
					Chip ch = (Chip) filterGroup.getChildAt(i);
					M3Ui.styleChip(act, ch, th, fn.equals(filters[i]));
				}
				renderCases.run();
			});
			filterGroup.addView(c);
		}

		final Runnable runTests = () -> {
			progress.setVisibility(View.VISIBLE);
			metricsRow.setVisibility(View.GONE);
			summaryTv.setText("Compiling & executing @Test suite…");
			summaryTv.setTextColor(th.accent);
			resultsBox.removeAllViews();

			EXEC.execute(() -> {
				final SuiteReport rep = executeSuite(act, projectRoot, activeFile);
				ui.post(() -> {
					progress.setVisibility(View.GONE);
					latestRep[0] = rep;
					if (!rep.compiled) {
						summaryTv.setText("Compilation Failed · " + rep.totalMs + " ms");
						summaryTv.setTextColor(th.error);
						reportClipboard[0] = rep.compileError;
						renderCases.run();
						return;
					}
					int p = rep.passedCount(), f = rep.failedCount(), sk = rep.skippedCount();
					metricsRow.setVisibility(View.VISIBLE);
					valPassed.setText(String.valueOf(p));
					valFailed.setText(String.valueOf(f));
					valSkipped.setText(String.valueOf(sk));
					valTime.setText(rep.totalMs + " ms");

					summaryTv.setText(f == 0 ? "All tests passed (" + p + ")" : f + " failing · " + p + " passed");
					summaryTv.setTextColor(f == 0 ? 0xFF4ADE80 : th.error);

					StringBuilder clip = new StringBuilder(summaryTv.getText().toString()).append('\n');
					for (TestCaseResult r : rep.cases) {
						String icon = r.skipped ? "○" : (r.passed ? "✓" : "✕");
						clip.append(icon).append(' ').append(r.className).append('.').append(r.methodName)
								.append(" (").append(r.durationMs).append("ms)\n");
						if (!r.error.isEmpty()) clip.append("  ").append(r.error).append('\n');
					}
					reportClipboard[0] = clip.toString();
					renderCases.run();
				});
			});
		};

		MaterialButton btnRerun = root.findViewById(R.id.test_btn_rerun);
		M3Ui.styleFilledButton(btnRerun, th, false);
		btnRerun.setOnClickListener(v -> runTests.run());

		MaterialButton btnCopy = root.findViewById(R.id.test_btn_copy);
		M3Ui.styleOutlinedButton(btnCopy, th);
		btnCopy.setOnClickListener(v -> {
			ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
			if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Test Report", reportClipboard[0]));
			Toast.makeText(act, "Test report copied", Toast.LENGTH_SHORT).show();
		});

		sh.add(root, 2).done("Close").show();
		runTests.run();
	}

	private static SuiteReport executeSuite(Context ctx, File projectRoot, File activeFile) {
		long t0 = System.currentTimeMillis();
		SuiteReport rep = new SuiteReport();
		List<File> testFiles = discoverTestFiles(projectRoot, activeFile);
		if (testFiles.isEmpty()) {
			rep.compiled = true;
			rep.totalMs = System.currentTimeMillis() - t0;
			return rep;
		}
		List<String> testFqns = extractTestClassFqns(testFiles);
		if (testFqns.isEmpty()) {
			rep.compiled = true;
			rep.totalMs = System.currentTimeMillis() - t0;
			return rep;
		}

		File work = new File(ctx.getCacheDir(), "unit_test_runner");
		try {
			PcFs.reset(work);
			File shimRoot = new File(work, "junit_shim");
			writeJunitShim(shimRoot);
			File optDir = new File(work, "opt");
			optDir.mkdirs();

			PcToolchain tc = new PcBundledTools(ctx);
			BuildToolsManager manager = new BuildToolsManager(ctx);
			PcLog log = new PcLog() {
				@Override public void d(String tag, String m) {}
				@Override public void w(String tag, String m) {}
				@Override public void e(String tag, String m) {}
				@Override public void progress(String m) {}
			};
			PcProject p = new PcProject();
			p.javaVersion = VPrefs.getKotlinJvmTarget(ctx);
			p.minSdk = 24;
			p.workDir = work;
			p.javaDirs.add(shimRoot);

			boolean hasKt = false;
			for (File tf : testFiles) {
				if (tf.getName().toLowerCase(Locale.ROOT).endsWith(".kt")) hasKt = true;
				File parent = tf.getParentFile();
				if (parent != null) {
					if (!p.javaDirs.contains(parent)) p.javaDirs.add(parent);
					if (hasKt && !p.kotlinDirs.contains(parent)) p.kotlinDirs.add(parent);
				}
			}
			if (projectRoot != null) {
				String[] mainDirs = {"app/src/main/java", "app/src/main/kotlin", "src/main/java", "src/main/kotlin",
						"app/src/test/java", "app/src/test/kotlin", "src/test/java", "src/test/kotlin"};
				for (String md : mainDirs) {
					File dir = new File(projectRoot, md);
					if (dir.isDirectory()) {
						if (md.contains("kotlin")) {
							if (!p.kotlinDirs.contains(dir)) p.kotlinDirs.add(dir);
							hasKt = hasKt || containsExt(dir, ".kt");
						} else {
							if (!p.javaDirs.contains(dir)) p.javaDirs.add(dir);
						}
					}
				}
			}

			PcCtx c = new PcCtx(p, tc, log);
			c.binDir.mkdirs();
			c.classesDir.mkdirs();
			c.kotlinClassesDir.mkdirs();
			c.dexDir.mkdirs();

			new PcEcj().run(c);

			if (hasKt) {
				if (!manager.isKotlinReady()) {
					rep.compiled = false;
					rep.compileError = "Kotlin test detected, but Kotlin compiler is not installed.\nOpen Menu → Build Tools to download Kotlin.";
					rep.totalMs = System.currentTimeMillis() - t0;
					return rep;
				}
				new PcKotlinc(ctx, manager).run(c);
				File stdlib = manager.installedFile("kotlin-stdlib");
				if (stdlib != null && stdlib.isFile()) {
					p.libraries.add(PcLib.fromJar("kotlin-stdlib", stdlib));
				}
			}

			new PcD8().run(c);
			File dexFile = new File(c.dexDir, "classes.dex");
			dexFile.setWritable(false, false);
			dexFile.setReadOnly();
			DexClassLoader loader = new DexClassLoader(
					dexFile.getAbsolutePath(),
					optDir.getAbsolutePath(),
					null,
					UnitTestRunnerUi.class.getClassLoader()
			);
			rep.compiled = true;

			@SuppressWarnings("unchecked")
			Class<? extends Annotation> testAnn = (Class<? extends Annotation>) loader.loadClass("org.junit.Test");
			@SuppressWarnings("unchecked")
			Class<? extends Annotation> beforeAnn = (Class<? extends Annotation>) loader.loadClass("org.junit.Before");
			@SuppressWarnings("unchecked")
			Class<? extends Annotation> afterAnn = (Class<? extends Annotation>) loader.loadClass("org.junit.After");
			@SuppressWarnings("unchecked")
			Class<? extends Annotation> ignoreAnn = (Class<? extends Annotation>) loader.loadClass("org.junit.Ignore");

			for (String fqn : testFqns) {
				try {
					Class<?> cls = loader.loadClass(fqn);
					boolean classIgnored = cls.isAnnotationPresent(ignoreAnn);
					ArrayList<Method> befores = new ArrayList<Method>();
					ArrayList<Method> afters = new ArrayList<Method>();
					ArrayList<Method> tests = new ArrayList<Method>();
					for (Method m : cls.getDeclaredMethods()) {
						m.setAccessible(true);
						if (m.isAnnotationPresent(beforeAnn)) befores.add(m);
						if (m.isAnnotationPresent(afterAnn)) afters.add(m);
						if (m.isAnnotationPresent(testAnn)) tests.add(m);
					}
					for (Method tm : tests) {
						if (classIgnored || tm.isAnnotationPresent(ignoreAnn)) {
							rep.cases.add(new TestCaseResult(fqn, tm.getName(), true, true, 0, "Ignored"));
							continue;
						}
						long ms = System.currentTimeMillis();
						boolean pass = false;
						String err = "";
						Object instance = null;
						try {
							instance = cls.getDeclaredConstructor().newInstance();
							for (Method bm : befores) bm.invoke(instance);
							tm.invoke(instance);
							pass = true;
						} catch (Throwable ex) {
							Throwable root = PcRef.root(ex);
							StringWriter sw = new StringWriter();
							root.printStackTrace(new PrintWriter(sw));
							String stack = sw.toString();
							err = (root.getMessage() != null ? root.getClass().getSimpleName() + ": " + root.getMessage() : root.toString())
									+ "\n" + firstLines(stack, 6);
						} finally {
							if (instance != null) {
								for (Method am : afters) {
									try { am.invoke(instance); } catch (Throwable ignored) {}
								}
							}
						}
						rep.cases.add(new TestCaseResult(fqn, tm.getName(), pass, false,
								System.currentTimeMillis() - ms, err));
					}
				} catch (Throwable loadErr) {
					rep.cases.add(new TestCaseResult(fqn, "<load>", false, false, 0, String.valueOf(loadErr.getMessage())));
				}
			}
		} catch (Throwable t) {
			Throwable root = PcRef.root(t);
			rep.compiled = false;
			rep.compileError = String.valueOf(root.getMessage() != null ? root.getMessage() : root);
		}
		rep.totalMs = System.currentTimeMillis() - t0;
		return rep;
	}

	private static void collectSourceFiles(File dir, LinkedHashSet<File> out) {
		File[] kids = dir.listFiles();
		if (kids == null) return;
		for (File f : kids) {
			if (f.isDirectory()) collectSourceFiles(f, out);
			else if (isSourceName(f.getName())) out.add(f);
		}
	}

	private static boolean containsExt(File dir, String ext) {
		File[] kids = dir.listFiles();
		if (kids == null) return false;
		for (File f : kids) {
			if (f.isDirectory() && containsExt(f, ext)) return true;
			if (f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(ext)) return true;
		}
		return false;
	}

	private static boolean isSourceName(String name) {
		String l = name.toLowerCase(Locale.ROOT);
		return l.endsWith(".java") || l.endsWith(".kt");
	}

	private static boolean isTestSourceName(String name) {
		String l = name.toLowerCase(Locale.ROOT);
		return l.endsWith("test.java") || l.endsWith("test.kt");
	}

	private static String simpleName(String fqn) {
		int dot = fqn.lastIndexOf('.');
		return dot >= 0 ? fqn.substring(dot + 1) : fqn;
	}

	private static String firstLines(String s, int max) {
		String[] lines = s.split("\n");
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < Math.min(max, lines.length); i++) {
			if (i > 0) sb.append('\n');
			sb.append(lines[i]);
		}
		return sb.toString();
	}

	private static TextView txt(Context c, String t, float sp, int col, boolean bold) {
		TextView tv = new TextView(c);
		tv.setText(t);
		tv.setTextSize(sp);
		tv.setTextColor(col);
		if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
		return tv;
	}
}
