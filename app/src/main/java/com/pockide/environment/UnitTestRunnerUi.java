package com.pockide.environment;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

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
 * On-device Kotlin & Java Unit Test Runner.
 * Discovers @Test classes in src/test, app/src/test, or open *Test.{java,kt} files,
 * injects an ephemeral JUnit 4 shim (@Test, @Before, @After, @Ignore, Assert), compiles via
 * ECJ / Kotlinc -> D8 -> DexClassLoader, executes each test method, and displays rich results.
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
		final Sheet sh = new Sheet(act, th).title("Unit Test Runner",
				"On-device @Test runner for Java & Kotlin");

		final TextView summaryTv = txt(act, "Scanning project tests…", 13, th.accent, true);
		sh.add(summaryTv, 4);

		final LinearLayout resultsBox = new LinearLayout(act);
		resultsBox.setOrientation(LinearLayout.VERTICAL);
		sh.add(resultsBox, 6);

		final String[] reportClipboard = {""};
		final Handler ui = new Handler(Looper.getMainLooper());

		final Runnable runTests = () -> {
			summaryTv.setText("Compiling & executing @Test suite…");
			summaryTv.setTextColor(th.accent);
			resultsBox.removeAllViews();

			EXEC.execute(() -> {
				final SuiteReport rep = executeSuite(act, projectRoot, activeFile);
				ui.post(() -> {
					resultsBox.removeAllViews();
					if (!rep.compiled) {
						summaryTv.setText("Compilation Failed · " + rep.totalMs + " ms");
						summaryTv.setTextColor(th.error);
						TextView errTv = txt(act, rep.compileError, 11.5f, 0xFFFF8080, false);
						errTv.setTypeface(Typeface.MONOSPACE);
						errTv.setTextIsSelectable(true);
						resultsBox.addView(errTv);
						reportClipboard[0] = rep.compileError;
						return;
					}
					int p = rep.passedCount(), f = rep.failedCount(), sk = rep.skippedCount();
					summaryTv.setText(p + " passed  ·  " + f + " failed" + (sk > 0 ? "  ·  " + sk + " skipped" : "")
							+ "  ·  " + rep.totalMs + " ms");
					summaryTv.setTextColor(f == 0 ? 0xFF4ADE80 : th.error);

					StringBuilder clip = new StringBuilder(summaryTv.getText().toString()).append('\n');
					if (rep.cases.isEmpty()) {
						resultsBox.addView(txt(act, "No @Test methods found. Add a *Test.java or *Test.kt file under app/src/test/.",
								12.5f, th.muted, false));
					}
					for (TestCaseResult r : rep.cases) {
						String icon = r.skipped ? "○" : (r.passed ? "✓" : "✕");
						int col = r.skipped ? th.muted : (r.passed ? 0xFF4ADE80 : th.error);
						LinearLayout card = new LinearLayout(act);
						card.setOrientation(LinearLayout.VERTICAL);
						card.setPadding((int) (12 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));
						GradientDrawable g = new GradientDrawable();
						g.setColor(th.surface);
						g.setCornerRadius(12 * d);
						g.setStroke(Math.max(1, (int) d), r.passed || r.skipped ? th.border : th.error);
						card.setBackground(g);

						LinearLayout top = new LinearLayout(act);
						top.setGravity(Gravity.CENTER_VERTICAL);
						TextView name = txt(act, icon + "  " + simpleName(r.className) + "." + r.methodName, 13, col, true);
						top.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
						top.addView(txt(act, r.durationMs + " ms", 11, th.muted, false));
						card.addView(top);
						clip.append(icon).append(' ').append(r.className).append('.').append(r.methodName)
								.append(" (").append(r.durationMs).append("ms)\n");

						if (!r.error.isEmpty()) {
							TextView err = txt(act, r.error, 11, 0xFFFF9B9B, false);
							err.setTypeface(Typeface.MONOSPACE);
							err.setPadding(0, (int) (6 * d), 0, 0);
							err.setTextIsSelectable(true);
							card.addView(err);
							clip.append("  ").append(r.error).append('\n');
						}
						LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
						clp.topMargin = (int) (8 * d);
						resultsBox.addView(card, clp);
					}
					reportClipboard[0] = clip.toString();
				});
			});
		};

		sh.action(Ic.REFRESH, "Re-run Tests", "Compile and execute all discovered @Test methods", false, runTests);
		sh.action(Ic.COPY, "Copy Report", "Copy test summary & stacktraces", false, () -> {
			ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
			if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Test Report", reportClipboard[0]));
			Toast.makeText(act, "Test report copied", Toast.LENGTH_SHORT).show();
		});
		sh.done("Close").show();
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
			boolean hasJava = true; // junit shim is Java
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

			// Compile JUnit shim + Java sources first so Kotlin tests can reference @Test and Assert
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
