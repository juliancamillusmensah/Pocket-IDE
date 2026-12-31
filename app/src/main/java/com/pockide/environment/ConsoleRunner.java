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
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dalvik.system.DexClassLoader;

/**
 * Instant on-device Java & Kotlin console runner.
 * Compiles console projects with the bundled ECJ (Java) or installed PcKotlinc (Kotlin),
 * dexes with D8, executes {@code main()} inside a DexClassLoader, and captures stdout/stderr live.
 */
final class ConsoleRunner {
	private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
	private static final Pattern PKG_PAT = Pattern.compile("^\\s*package\\s+([A-Za-z0-9_.]+)\\s*;?", Pattern.MULTILINE);
	private static final Pattern JAVA_CLS_PAT = Pattern.compile("\\bclass\\s+([A-Za-z_][A-Za-z0-9_]*)\\b");

	static final class RunResult {
		final boolean ok;
		final String output;
		final String error;
		final long elapsedMs;
		final String entryClass;

		RunResult(boolean ok, String output, String error, long elapsedMs, String entryClass) {
			this.ok = ok;
			this.output = output == null ? "" : output;
			this.error = error == null ? "" : error;
			this.elapsedMs = elapsedMs;
			this.entryClass = entryClass == null ? "" : entryClass;
		}
	}

	private ConsoleRunner() {}

	static boolean isRunnableConsoleFile(File f) {
		if (f == null || !f.isFile()) return false;
		String n = f.getName().toLowerCase(Locale.ROOT);
		return n.endsWith(".java") || n.endsWith(".kt") || n.endsWith(".js") || n.endsWith(".mjs");
	}

	static String resolveJavaEntryClass(File file, String source) {
		String pkg = extractPackage(source);
		String stem = stripExt(file.getName());
		Matcher m = JAVA_CLS_PAT.matcher(source == null ? "" : source);
		String cls = stem;
		while (m.find()) {
			String name = m.group(1);
			if (name.equals(stem)) { cls = name; break; }
			if (cls.equals(stem)) cls = name;
		}
		return pkg.length() > 0 ? pkg + "." + cls : cls;
	}

	static String resolveKotlinEntryClass(File file, String source) {
		String pkg = extractPackage(source);
		String stem = stripExt(file.getName());
		String ktFileCls = (stem.length() > 0 ? Character.toUpperCase(stem.charAt(0)) + stem.substring(1) : "Main") + "Kt";
		return pkg.length() > 0 ? pkg + "." + ktFileCls : ktFileCls;
	}

	static String extractPackage(String source) {
		if (source == null) return "";
		Matcher m = PKG_PAT.matcher(source);
		return m.find() ? m.group(1) : "";
	}

	private static String stripExt(String name) {
		int dot = name.lastIndexOf('.');
		return dot > 0 ? name.substring(0, dot) : name;
	}

	private static final String HIST_PREFS = "pocketide_console_history";
	private static final String HIST_KEY = "runs";

	static final class HistoryItem {
		final String fileName;
		final String stdin;
		final boolean ok;
		final long elapsedMs;
		final String preview;

		HistoryItem(String fileName, String stdin, boolean ok, long elapsedMs, String preview) {
			this.fileName = fileName;
			this.stdin = stdin == null ? "" : stdin;
			this.ok = ok;
			this.elapsedMs = elapsedMs;
			this.preview = preview == null ? "" : preview;
		}
	}

	static List<HistoryItem> loadHistory(Context ctx) {
		ArrayList<HistoryItem> out = new ArrayList<HistoryItem>();
		if (ctx == null) return out;
		try {
			org.json.JSONArray arr = new org.json.JSONArray(ctx.getSharedPreferences(HIST_PREFS, 0).getString(HIST_KEY, "[]"));
			for (int i = 0; i < arr.length(); i++) {
				org.json.JSONObject o = arr.getJSONObject(i);
				out.add(new HistoryItem(o.optString("file"), o.optString("stdin"), o.optBoolean("ok"), o.optLong("ms"), o.optString("out")));
			}
		} catch (Exception ignored) {}
		return out;
	}

	static void recordHistory(Context ctx, HistoryItem item) {
		if (ctx == null || item == null) return;
		try {
			List<HistoryItem> prev = loadHistory(ctx);
			org.json.JSONArray arr = new org.json.JSONArray();
			org.json.JSONObject cur = new org.json.JSONObject();
			cur.put("file", item.fileName);
			cur.put("stdin", item.stdin);
			cur.put("ok", item.ok);
			cur.put("ms", item.elapsedMs);
			cur.put("out", item.preview.length() > 140 ? item.preview.substring(0, 140) : item.preview);
			arr.put(cur);
			for (int i = 0; i < prev.size() && arr.length() < 8; i++) {
				HistoryItem h = prev.get(i);
				org.json.JSONObject o = new org.json.JSONObject();
				o.put("file", h.fileName);
				o.put("stdin", h.stdin);
				o.put("ok", h.ok);
				o.put("ms", h.elapsedMs);
				o.put("out", h.preview);
				arr.put(o);
			}
			ctx.getSharedPreferences(HIST_PREFS, 0).edit().putString(HIST_KEY, arr.toString()).apply();
		} catch (Exception ignored) {}
	}

	static void runInSheet(final Activity act, final VTheme th, final File projectRoot, final File activeFile, final Runnable onOpenBuildTools) {
		final Sheet sh = new Sheet(act, th).title("Console Runner", activeFile != null ? activeFile.getName() : "Java, Kotlin & JavaScript");

		final android.widget.EditText stdinIn = new android.widget.EditText(act);
		stdinIn.setHint("Optional stdin (lines fed to System.in / Scanner / JS prompt())");
		stdinIn.setTextColor(th.fg);
		stdinIn.setHintTextColor(th.muted);
		stdinIn.setTextSize(12);
		stdinIn.setTypeface(Typeface.MONOSPACE);
		stdinIn.setMinLines(1);
		stdinIn.setMaxLines(3);
		stdinIn.setPadding(dp(act, 10), dp(act, 8), dp(act, 10), dp(act, 8));
		GradientDrawable inBg = new GradientDrawable();
		inBg.setColor(th.surface);
		inBg.setCornerRadius(dp(act, 12));
		inBg.setStroke(1, th.border);
		stdinIn.setBackground(inBg);
		sh.add(stdinIn, 6);

		final TextView statusTv = new TextView(act);
		statusTv.setText("Compiling " + (activeFile != null ? activeFile.getName() : "source") + "…");
		statusTv.setTextColor(th.accent);
		statusTv.setTextSize(12.5f);
		statusTv.setTypeface(Typeface.DEFAULT_BOLD);
		sh.add(statusTv, 4);

		LinearLayout outCard = new LinearLayout(act);
		outCard.setOrientation(LinearLayout.VERTICAL);
		outCard.setPadding(dp(act, 14), dp(act, 12), dp(act, 14), dp(act, 12));
		GradientDrawable bg = new GradientDrawable();
		bg.setColor(0xFF0E1117);
		bg.setCornerRadius(dp(act, 14));
		bg.setStroke(1, alpha(th.accent, 0x44));
		outCard.setBackground(bg);

		ScrollView sv = new ScrollView(act);
		final TextView outTv = new TextView(act);
		outTv.setText("Running on-device compiler & DEX runtime…");
		outTv.setTextColor(0xFF7EE787);
		outTv.setTypeface(Typeface.MONOSPACE);
		outTv.setTextSize(12.5f);
		outTv.setLineSpacing(0, 1.25f);
		outTv.setTextIsSelectable(true);
		sv.addView(outTv);
		outCard.addView(sv, new LinearLayout.LayoutParams(-1, dp(act, 200)));
		sh.add(outCard, 8);

		final LinearLayout histBox = new LinearLayout(act);
		histBox.setOrientation(LinearLayout.HORIZONTAL);
		android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(act);
		hsv.setHorizontalScrollBarEnabled(false);
		hsv.addView(histBox);
		sh.add(hsv, 6);

		final String[] lastText = {""};
		final Handler ui = new Handler(Looper.getMainLooper());
		final Runnable[] renderHist = new Runnable[1];
		renderHist[0] = () -> {
			histBox.removeAllViews();
			List<HistoryItem> items = loadHistory(act);
			for (final HistoryItem h : items) {
				TextView chip = new TextView(act);
				chip.setText((h.ok ? "✓ " : "✕ ") + h.fileName + " · " + h.elapsedMs + "ms");
				chip.setTextSize(10.5f);
				chip.setTextColor(h.ok ? 0xFF4ADE80 : th.error);
				chip.setPadding(dp(act, 10), dp(act, 6), dp(act, 10), dp(act, 6));
				GradientDrawable cb = new GradientDrawable();
				cb.setColor(th.surface);
				cb.setCornerRadius(dp(act, 10));
				cb.setStroke(1, th.border);
				chip.setBackground(cb);
				chip.setOnClickListener(v -> {
					stdinIn.setText(h.stdin);
					Toast.makeText(act, "Loaded stdin from run history", Toast.LENGTH_SHORT).show();
				});
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
				lp.rightMargin = dp(act, 6);
				histBox.addView(chip, lp);
			}
		};

		final Runnable execute = () -> {
			final String stdinText = stdinIn.getText().toString();
			statusTv.setText("Compiling & executing…");
			statusTv.setTextColor(th.accent);
			outTv.setTextColor(0xFF8B949E);
			outTv.setText("Please wait…");
			EXEC.execute(() -> {
				final RunResult[] resHolder = new RunResult[1];
				final Throwable[] errHolder = new Throwable[1];
				ThreadGroup tg = new ThreadGroup("console-exec") {
					@Override
					public void uncaughtException(Thread t, Throwable e) {
						synchronized (errHolder) {
							if (errHolder[0] == null) errHolder[0] = e;
						}
					}
				};
				Thread runner = new Thread(tg, () -> {
					try {
						resHolder[0] = executeOnDevice(act, projectRoot, activeFile, stdinText);
					} catch (Throwable t) {
						synchronized (errHolder) {
							if (errHolder[0] == null) errHolder[0] = t;
						}
					}
				}, "console-runner-main", 8L * 1024L * 1024L);
				runner.setUncaughtExceptionHandler((t, e) -> {
					synchronized (errHolder) {
						if (errHolder[0] == null) errHolder[0] = e;
					}
				});
				runner.start();
				try {
					runner.join();
				} catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
				}
				final RunResult res;
				if (resHolder[0] != null) {
					res = resHolder[0];
				} else if (errHolder[0] != null) {
					Throwable root = PcRef.root(errHolder[0]);
					String msg = root instanceof OutOfMemoryError
							? "Device ran out of memory running Kotlin/Java snippet. Enable Safe Mode in Settings."
							: String.valueOf(root.getMessage() != null ? root.getMessage() : root);
					res = new RunResult(false, "", msg, 0, "");
				} else {
					res = new RunResult(false, "", "Execution interrupted.", 0, "");
				}
				String fname = activeFile != null ? activeFile.getName() : "snippet";
				recordHistory(act, new HistoryItem(fname, stdinText, res.ok, res.elapsedMs,
						res.ok ? res.output : res.error));
				ui.post(() -> {
					if (res.ok) {
						statusTv.setText("✓ Exited 0 · " + res.elapsedMs + " ms · " + res.entryClass);
						statusTv.setTextColor(0xFF4ADE80);
						String shown = res.output.length() > 0 ? res.output : "(no output printed)";
						outTv.setTextColor(0xFF7EE787);
						outTv.setText(shown);
						lastText[0] = shown;
					} else {
						statusTv.setText("✕ Failed · " + res.elapsedMs + " ms");
						statusTv.setTextColor(th.error);
						String shown = res.error.length() > 0 ? res.error : res.output;
						outTv.setTextColor(0xFFFF8080);
						outTv.setText(shown);
						lastText[0] = shown;
						if (shown.contains("Build Tools") && onOpenBuildTools != null) {
							Toast.makeText(act, "Install Kotlin Build Tools to run .kt files", Toast.LENGTH_LONG).show();
						}
					}
					if (renderHist[0] != null) renderHist[0].run();
				});
			});
		};

		renderHist[0].run();
		sh.action(Ic.REFRESH, "Run with Stdin", "Recompile & run with current stdin input", false, execute);
		sh.action(Ic.COPY, "Copy Output", "Copy console text to clipboard", false, () -> {
			ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
			if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Pocket IDE Output", lastText[0]));
			Toast.makeText(act, "Copied output", Toast.LENGTH_SHORT).show();
		});
		sh.done("Close").show();
		execute.run();
	}

	private static RunResult executeOnDevice(Context ctx, File projectRoot, File activeFile, String stdinText) {
		long start = System.currentTimeMillis();
		if (activeFile == null || !activeFile.isFile()) {
			return new RunResult(false, "", "Open a .java, .kt, or .js file first.", 0, "");
		}
		String lower = activeFile.getName().toLowerCase(Locale.ROOT);
		if (lower.endsWith(".js") || lower.endsWith(".mjs")) {
			return executeJsOnDevice(ctx, activeFile, stdinText, start);
		}
		boolean isKotlin = lower.endsWith(".kt");
		File work = new File(ctx.getCacheDir(), "console_runner");
		String source = Fs.read(activeFile);
		if (source == null) source = "";
		String entryClass = isKotlin ? resolveKotlinEntryClass(activeFile, source) : resolveJavaEntryClass(activeFile, source);

		try {
			PcFs.reset(work);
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
			p.packageName = extractPackage(source);
			p.workDir = work;
			File srcDir = activeFile.getParentFile() != null ? activeFile.getParentFile() : projectRoot;
			p.javaDirs.add(srcDir);
			p.kotlinDirs.add(srcDir);

			PcCtx c = new PcCtx(p, tc, log);
			c.binDir.mkdirs();
			c.classesDir.mkdirs();
			c.kotlinClassesDir.mkdirs();
			c.dexDir.mkdirs();

			if (isKotlin) {
				if (!manager.isKotlinReady()) {
					return new RunResult(false, "", "Kotlin compiler is not installed yet.\nOpen Menu → Build Tools to download Kotlin compiler & stdlib.",
							System.currentTimeMillis() - start, entryClass);
				}
				PcKotlinc kc = new PcKotlinc(ctx, manager);
				kc.run(c);
				File stdlib = manager.installedFile("kotlin-stdlib");
				if (stdlib != null && stdlib.isFile()) {
					p.libraries.add(PcLib.fromJar("kotlin-stdlib", stdlib));
				}
			} else {
				PcEcj ecj = new PcEcj();
				ecj.run(c);
			}

			PcD8 d8 = new PcD8();
			d8.run(c);

			File dexFile = new File(c.dexDir, "classes.dex");
			dexFile.setWritable(false, false);
			dexFile.setReadOnly();
			DexClassLoader loader = new DexClassLoader(
					dexFile.getAbsolutePath(),
					optDir.getAbsolutePath(),
					null,
					ConsoleRunner.class.getClassLoader()
			);

			Class<?> cls = loader.loadClass(entryClass);
			Method mainMethod = null;
			boolean noArgs = false;
			try {
				mainMethod = cls.getMethod("main", String[].class);
			} catch (NoSuchMethodException e) {
				mainMethod = cls.getMethod("main");
				noArgs = true;
			}

			ByteArrayOutputStream buf = new ByteArrayOutputStream();
			java.io.InputStream origIn = System.in;
			PrintStream origOut = System.out;
			PrintStream origErr = System.err;
			PrintStream cap = new PrintStream(buf, true, "UTF-8");
			byte[] inBytes = (stdinText == null ? "" : stdinText + "\n").getBytes("UTF-8");
			Throwable runErr = null;
			try {
				System.setIn(new java.io.ByteArrayInputStream(inBytes));
				System.setOut(cap);
				System.setErr(cap);
				if (noArgs) mainMethod.invoke(null);
				else mainMethod.invoke(null, (Object) new String[0]);
			} catch (Throwable t) {
				runErr = PcRef.root(t);
			} finally {
				cap.flush();
				System.setIn(origIn);
				System.setOut(origOut);
				System.setErr(origErr);
			}
			String out = buf.toString("UTF-8");
			if (runErr != null) {
				String err = runErr.getClass().getSimpleName() + ": " + String.valueOf(runErr.getMessage());
				if (out.length() > 0) err = out + "\n\nRuntime Error:\n" + err;
				return new RunResult(false, out, err, System.currentTimeMillis() - start, entryClass);
			}
			return new RunResult(true, out, "", System.currentTimeMillis() - start, entryClass);
		} catch (Throwable t) {
			Throwable root = PcRef.root(t);
			return new RunResult(false, "", String.valueOf(root.getMessage() != null ? root.getMessage() : root),
					System.currentTimeMillis() - start, entryClass);
		}
	}

	private static RunResult executeJsOnDevice(final Context ctx, File activeFile, String stdinText, long start) {
		final String rawSource = Fs.read(activeFile);
		final String source = rawSource == null ? "" : rawSource;
		final String[] outBuf = {""};
		final String[] errBuf = {""};
		final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
		final Handler main = new Handler(Looper.getMainLooper());
		final String stdinJson = JSONObject.quote(stdinText == null ? "" : stdinText);
		final String codeJson = JSONObject.quote(source);

		main.post(() -> {
			WebView wv = null;
			try {
				wv = new WebView(ctx);
				wv.getSettings().setJavaScriptEnabled(true);
				final WebView fWv = wv;
				final StringBuilder sb = new StringBuilder();
				Object bridge = new Object() {
					@JavascriptInterface
					public void log(String level, String msg) {
						if (sb.length() > 0) sb.append('\n');
						if (level != null && !level.isEmpty() && !"log".equals(level)) {
							sb.append('[').append(level).append("] ");
						}
						sb.append(msg == null ? "" : msg);
					}

					@JavascriptInterface
					public void done(String err) {
						outBuf[0] = sb.toString();
						errBuf[0] = err == null ? "" : err;
						try {
							fWv.destroy();
						} catch (Throwable ignored) {}
						latch.countDown();
					}
				};
				wv.addJavascriptInterface(bridge, "__pockide");
				String script = "(function(){"
						+ "var __lines=" + stdinJson + ".split(/\\r?\\n/), __idx=0;"
						+ "function __fmt(a){return Array.prototype.slice.call(a).map(function(x){"
						+ "  if(x===null)return 'null';if(x===undefined)return 'undefined';"
						+ "  if(typeof x==='object'){try{return JSON.stringify(x);}catch(e){return String(x);}}"
						+ "  return String(x);}).join(' ');}"
						+ "console={log:function(){__pockide.log('log',__fmt(arguments));},"
						+ "info:function(){__pockide.log('info',__fmt(arguments));},"
						+ "warn:function(){__pockide.log('warn',__fmt(arguments));},"
						+ "error:function(){__pockide.log('error',__fmt(arguments));}};"
						+ "window.prompt=function(){return __idx<__lines.length?__lines[__idx++]:'';};"
						+ "try{var __r=eval(" + codeJson + ");"
						+ "if(__r!==undefined){__pockide.log('log',typeof __r==='object'?JSON.stringify(__r):String(__r));}"
						+ "__pockide.done('');}"
						+ "catch(e){__pockide.done((e&&e.stack)?String(e.stack):String(e));}"
						+ "})();";
				wv.evaluateJavascript(script, null);
			} catch (Throwable t) {
				errBuf[0] = String.valueOf(t.getMessage());
				if (wv != null) {
					try { wv.destroy(); } catch (Throwable ignored) {}
				}
				latch.countDown();
			}
		});

		try {
			if (!latch.await(4500, java.util.concurrent.TimeUnit.MILLISECONDS)) {
				return new RunResult(false, outBuf[0], "JavaScript execution timed out after 4.5s",
						System.currentTimeMillis() - start, "JavaScript (WebView V8)");
			}
		} catch (InterruptedException e) {
			return new RunResult(false, outBuf[0], "Interrupted", System.currentTimeMillis() - start, "JavaScript");
		}
		long elapsed = System.currentTimeMillis() - start;
		if (!errBuf[0].isEmpty()) {
			String fullErr = outBuf[0].isEmpty() ? errBuf[0] : outBuf[0] + "\n\n" + errBuf[0];
			return new RunResult(false, outBuf[0], fullErr, elapsed, "JavaScript (WebView V8)");
		}
		return new RunResult(true, outBuf[0], "", elapsed, "JavaScript (WebView V8)");
	}

	private static int dp(Context ctx, int v) {
		return (int) (v * ctx.getResources().getDisplayMetrics().density + 0.5f);
	}

	private static int alpha(int c, int a) {
		return (a << 24) | (c & 0x00FFFFFF);
	}
}
