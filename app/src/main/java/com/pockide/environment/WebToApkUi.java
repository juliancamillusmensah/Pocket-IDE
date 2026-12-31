package com.pockide.environment;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/**
 * Converts an HTML / CSS / JS web project into a standalone Android WebView project
 * using pure Android SDK APIs so it compiles 100% offline with PcLocalBuild and GitHub Actions.
 */
final class WebToApkUi {

	interface Host {
		void openProject(File androidDir);
		void buildLocalApk(File androidDir);
	}

	private static final HashSet<String> SKIP_DIRS = new HashSet<String>(Arrays.asList(
			"app", "build", "localbuild", ".gradle", ".git", ".ps", "node_modules", ".idea", "apk"
	));

	private static final HashSet<String> WEB_EXTS = new HashSet<String>(Arrays.asList(
			"html", "htm", "css", "js", "mjs", "json", "svg", "png", "jpg", "jpeg", "webp",
			"gif", "ico", "bmp", "woff", "woff2", "ttf", "otf", "eot", "mp3", "wav", "ogg",
			"mp4", "webm", "txt", "md", "xml", "csv"
	));

	static final class Result {
		final File outDir;
		final File mainActivity;
		final int assetCount;

		Result(File outDir, File mainActivity, int assetCount) {
			this.outDir = outDir;
			this.mainActivity = mainActivity;
			this.assetCount = assetCount;
		}
	}

	private WebToApkUi() {}

	static boolean isWebProject(File dir) {
		if (dir == null || !dir.isDirectory()) return false;
		if (new File(dir, "index.html").isFile() || new File(dir, "index.htm").isFile()) return true;
		return !listHtmlEntries(dir).isEmpty();
	}

	static List<String> listHtmlEntries(File dir) {
		ArrayList<String> out = new ArrayList<String>();
		if (dir == null || !dir.isDirectory()) return out;
		collectHtml(dir, dir, out, 0);
		Collections.sort(out, (a, b) -> {
			boolean ia = a.equalsIgnoreCase("index.html") || a.equalsIgnoreCase("index.htm");
			boolean ib = b.equalsIgnoreCase("index.html") || b.equalsIgnoreCase("index.htm");
			if (ia != ib) return ia ? -1 : 1;
			return a.compareToIgnoreCase(b);
		});
		return out;
	}

	private static void collectHtml(File root, File cur, List<String> out, int depth) {
		if (depth > 4 || out.size() >= 30) return;
		File[] fs = cur.listFiles();
		if (fs == null) return;
		for (File f : fs) {
			String name = f.getName();
			if (f.isDirectory()) {
				if (!name.startsWith(".") && !SKIP_DIRS.contains(name.toLowerCase(Locale.ROOT))) {
					collectHtml(root, f, out, depth + 1);
				}
			} else if (f.isFile()) {
				String low = name.toLowerCase(Locale.ROOT);
				if (low.endsWith(".html") || low.endsWith(".htm")) {
					String rel = f.getAbsolutePath().substring(root.getAbsolutePath().length() + 1).replace('\\', '/');
					out.add(rel);
				}
			}
		}
	}

	static List<File> collectWebAssets(File webDir) {
		ArrayList<File> out = new ArrayList<File>();
		if (webDir == null || !webDir.isDirectory()) return out;
		collectAssetsRec(webDir, out, 0);
		return out;
	}

	private static void collectAssetsRec(File cur, List<File> out, int depth) {
		if (depth > 8 || out.size() >= 400) return;
		File[] fs = cur.listFiles();
		if (fs == null) return;
		for (File f : fs) {
			String name = f.getName();
			if (f.isDirectory()) {
				if (!name.startsWith(".") && !SKIP_DIRS.contains(name.toLowerCase(Locale.ROOT))) {
					collectAssetsRec(f, out, depth + 1);
				}
			} else if (f.isFile()) {
				int dot = name.lastIndexOf('.');
				String ext = dot >= 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
				if (WEB_EXTS.contains(ext) && f.length() <= 20L * 1024 * 1024) {
					out.add(f);
				}
			}
		}
	}

	static String sanitizeAppName(String raw) {
		String s = raw == null ? "" : raw.trim();
		return s.length() == 0 ? "WebApp" : s;
	}

	static String sanitizePackage(String rawNameOrPkg) {
		String s = rawNameOrPkg == null ? "" : rawNameOrPkg.trim().toLowerCase(Locale.US);
		if (s.contains(".")) {
			String[] parts = s.split("\\.");
			StringBuilder pkg = new StringBuilder();
			for (String part : parts) {
				String clean = part.replaceAll("[^a-z0-9_]", "");
				if (clean.length() == 0) continue;
				if (!Character.isLetter(clean.charAt(0))) clean = "a" + clean;
				if (pkg.length() > 0) pkg.append('.');
				pkg.append(clean);
			}
			String out = pkg.toString();
			if (out.contains(".")) return out;
		}
		String slug = s.replaceAll("[^a-z0-9]", "");
		if (slug.length() == 0) slug = "webapp";
		if (!Character.isLetter(slug.charAt(0))) slug = "w" + slug;
		return "com.web." + slug + ".app";
	}

	static String sanitizeProjectFolderName(String raw) {
		String s = raw == null ? "" : raw.replaceAll("[^A-Za-z0-9._-]", "_").trim();
		return s.length() == 0 ? "WebApp_APK" : s;
	}

	static Result generateAndroidWrapper(
			File webDir,
			File outDir,
			String appName,
			String pkgName,
			String entryHtml,
			boolean fullscreen,
			boolean allowZoom,
			boolean allowInternet
	) throws IOException {
		if (webDir == null || !webDir.isDirectory()) throw new IOException("Source web folder does not exist");
		String safeName = sanitizeAppName(appName);
		String pkg = sanitizePackage(pkgName);
		String entry = (entryHtml == null || entryHtml.trim().length() == 0) ? "index.html" : entryHtml.trim().replace('\\', '/');
		while (entry.startsWith("/")) entry = entry.substring(1);

		if (!outDir.exists() && !outDir.mkdirs()) {
			throw new IOException("Could not create output folder: " + outDir.getName());
		}

		File wwwDir = new File(outDir, "app/src/main/assets/www");
		deleteRec(wwwDir);
		wwwDir.mkdirs();

		List<File> assets = collectWebAssets(webDir);
		String rootPrefix = webDir.getAbsolutePath();
		int copied = 0;
		for (File src : assets) {
			String rel = src.getAbsolutePath().substring(rootPrefix.length() + 1);
			File dst = new File(wwwDir, rel);
			if (dst.getParentFile() != null) dst.getParentFile().mkdirs();
			copyFile(src, dst);
			copied++;
		}
		// Guarantee at least a placeholder entry HTML if user converts an empty/CSS-only folder
		File entryFile = new File(wwwDir, entry);
		if (!entryFile.isFile()) {
			if (entryFile.getParentFile() != null) entryFile.getParentFile().mkdirs();
			Fs.write(entryFile, "<!doctype html><html><body><h1>" + escHtml(safeName) + "</h1></body></html>");
			copied++;
		}

		Fs.write(new File(outDir, "settings.gradle"),
				"pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\n"
						+ "dependencyResolutionManagement {\n"
						+ "    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)\n"
						+ "    repositories { google(); mavenCentral() }\n"
						+ "}\n"
						+ "rootProject.name = \"" + escJava(safeName) + "\"\n"
						+ "include ':app'\n");

		Fs.write(new File(outDir, "gradle.properties"),
				"org.gradle.jvmargs=-Xmx2048m\n"
						+ "android.useAndroidX=false\n"
						+ "android.nonTransitiveRClass=true\n");

		Fs.write(new File(outDir, "build.gradle"),
				"plugins { id 'com.android.application' version '8.2.2' apply false }\n");

		Fs.write(new File(outDir, "app/build.gradle"),
				"plugins { id 'com.android.application' }\n\n"
						+ "android {\n"
						+ "    namespace '" + pkg + "'\n"
						+ "    compileSdk 35\n\n"
						+ "    defaultConfig {\n"
						+ "        applicationId '" + pkg + "'\n"
						+ "        minSdk 24\n"
						+ "        targetSdk 35\n"
						+ "        versionCode 1\n"
						+ "        versionName '1.0'\n"
						+ "    }\n\n"
						+ "    buildTypes {\n"
						+ "        release { minifyEnabled false }\n"
						+ "    }\n\n"
						+ "    compileOptions {\n"
						+ "        sourceCompatibility JavaVersion.VERSION_1_8\n"
						+ "        targetCompatibility JavaVersion.VERSION_1_8\n"
						+ "    }\n"
						+ "}\n\n"
						+ "dependencies {\n"
						+ "    // Zero external dependencies required: uses native Android WebView SDK\n"
						+ "}\n");

		String manifestTheme = fullscreen
				? "@android:style/Theme.DeviceDefault.NoActionBar.Fullscreen"
				: "@android:style/Theme.DeviceDefault.NoActionBar";
		StringBuilder mf = new StringBuilder();
		mf.append("<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">\n");
		if (allowInternet) {
			mf.append("    <uses-permission android:name=\"android.permission.INTERNET\" />\n");
			mf.append("    <uses-permission android:name=\"android.permission.ACCESS_NETWORK_STATE\" />\n");
		}
		mf.append("    <application\n")
				.append("        android:label=\"@string/app_name\"\n")
				.append("        android:usesCleartextTraffic=\"true\"\n")
				.append("        android:theme=\"").append(manifestTheme).append("\">\n")
				.append("        <activity\n")
				.append("            android:name=\".MainActivity\"\n")
				.append("            android:configChanges=\"orientation|screenSize|keyboardHidden\"\n")
				.append("            android:exported=\"true\">\n")
				.append("            <intent-filter>\n")
				.append("                <action android:name=\"android.intent.action.MAIN\" />\n")
				.append("                <category android:name=\"android.intent.category.LAUNCHER\" />\n")
				.append("            </intent-filter>\n")
				.append("        </activity>\n")
				.append("    </application>\n")
				.append("</manifest>\n");
		Fs.write(new File(outDir, "app/src/main/AndroidManifest.xml"), mf.toString());

		Fs.write(new File(outDir, "app/src/main/res/values/strings.xml"),
				"<resources>\n"
						+ "    <string name=\"app_name\">" + escXml(safeName) + "</string>\n"
						+ "</resources>\n");

		File javaDir = new File(outDir, "app/src/main/java/" + pkg.replace('.', '/'));
		javaDir.mkdirs();
		File mainAct = new File(javaDir, "MainActivity.java");
		Fs.write(mainAct, buildMainActivityJava(pkg, entry, fullscreen, allowZoom));

		return new Result(outDir, mainAct, copied);
	}

	private static String buildMainActivityJava(String pkg, String entryHtml, boolean fullscreen, boolean allowZoom) {
		String url = "file:///android_asset/www/" + escJava(entryHtml);
		return "package " + pkg + ";\n\n"
				+ "import android.annotation.SuppressLint;\n"
				+ "import android.app.Activity;\n"
				+ "import android.graphics.Color;\n"
				+ "import android.os.Bundle;\n"
				+ "import android.view.View;\n"
				+ "import android.view.Window;\n"
				+ "import android.view.WindowManager;\n"
				+ "import android.webkit.WebChromeClient;\n"
				+ "import android.webkit.WebSettings;\n"
				+ "import android.webkit.WebView;\n"
				+ "import android.webkit.WebViewClient;\n\n"
				+ "public class MainActivity extends Activity {\n"
				+ "    private WebView webView;\n\n"
				+ "    @SuppressLint(\"SetJavaScriptEnabled\")\n"
				+ "    @Override\n"
				+ "    protected void onCreate(Bundle savedInstanceState) {\n"
				+ "        super.onCreate(savedInstanceState);\n"
				+ "        requestWindowFeature(Window.FEATURE_NO_TITLE);\n"
				+ (fullscreen
					? "        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);\n"
					: "")
				+ "        webView = new WebView(this);\n"
				+ "        webView.setBackgroundColor(Color.WHITE);\n"
				+ "        WebSettings ws = webView.getSettings();\n"
				+ "        ws.setJavaScriptEnabled(true);\n"
				+ "        ws.setDomStorageEnabled(true);\n"
				+ "        ws.setDatabaseEnabled(true);\n"
				+ "        ws.setAllowFileAccess(true);\n"
				+ "        ws.setAllowFileAccessFromFileURLs(true);\n"
				+ "        ws.setAllowUniversalAccessFromFileURLs(true);\n"
				+ "        ws.setUseWideViewPort(true);\n"
				+ "        ws.setLoadWithOverviewMode(true);\n"
				+ "        ws.setBuiltInZoomControls(" + allowZoom + ");\n"
				+ "        ws.setSupportZoom(" + allowZoom + ");\n"
				+ "        ws.setDisplayZoomControls(false);\n"
				+ "        webView.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);\n"
				+ "        webView.setWebViewClient(new WebViewClient());\n"
				+ "        webView.setWebChromeClient(new WebChromeClient());\n"
				+ "        setContentView(webView);\n"
				+ "        webView.loadUrl(\"" + url + "\");\n"
				+ "    }\n\n"
				+ "    @Override\n"
				+ "    public void onBackPressed() {\n"
				+ "        if (webView != null && webView.canGoBack()) {\n"
				+ "            webView.goBack();\n"
				+ "        } else {\n"
				+ "            super.onBackPressed();\n"
				+ "        }\n"
				+ "    }\n\n"
				+ "    @Override\n"
				+ "    protected void onDestroy() {\n"
				+ "        if (webView != null) {\n"
				+ "            webView.destroy();\n"
				+ "            webView = null;\n"
				+ "        }\n"
				+ "        super.onDestroy();\n"
				+ "    }\n"
				+ "}\n";
	}

	static void show(
			final Activity act,
			final VTheme th,
			final File baseDir,
			final File webDir,
			final File activeFile,
			final ExecutorService io,
			final Host host
	) {
		if (webDir == null || !webDir.isDirectory()) {
			Toast.makeText(act, "Open a web project first", Toast.LENGTH_SHORT).show();
			return;
		}
		final float d = act.getResources().getDisplayMetrics().density;
		final List<String> entries = listHtmlEntries(webDir);
		final List<File> assets = collectWebAssets(webDir);

		String defaultEntry = "index.html";
		if (activeFile != null && activeFile.getName().toLowerCase(Locale.ROOT).endsWith(".html")) {
			String pRoot = webDir.getAbsolutePath();
			String pFile = activeFile.getAbsolutePath();
			if (pFile.startsWith(pRoot + "/")) defaultEntry = pFile.substring(pRoot.length() + 1).replace('\\', '/');
		} else if (!entries.isEmpty()) {
			defaultEntry = entries.get(0);
		}

		final Sheet sh = new Sheet(act, th).title(
				"HTML / CSS / JS \u2192 APK",
				assets.size() + " web assets found \u2022 Offline Android WebView wrapper"
		);

		final EditText nameEd = sh.input("App name (e.g. My Game)", webDir.getName());
		final EditText pkgEd = sh.input("Package ID (e.g. com.web.myapp.app)", sanitizePackage(webDir.getName()));
		final EditText folderEd = sh.input("Output project folder", sanitizeProjectFolderName(webDir.getName() + "_APK"));
		final EditText entryEd = sh.input("Entry HTML file", defaultEntry);

		LinearLayout infoCard = new LinearLayout(act);
		infoCard.setOrientation(LinearLayout.VERTICAL);
		GradientDrawable icBg = new GradientDrawable();
		icBg.setColor(th.surface);
		icBg.setCornerRadius(12 * d);
		icBg.setStroke(Math.max(1, (int) (d * 0.7f)), th.border);
		infoCard.setBackground(icBg);
		int pad = (int) (12 * d);
		infoCard.setPadding(pad, pad, pad, pad);

		TextView infoHead = new TextView(act);
		infoHead.setText("Standalone Native WebView Build");
		infoHead.setTextSize(13);
		infoHead.setTypeface(Typeface.DEFAULT_BOLD);
		infoHead.setTextColor(th.fg);
		infoCard.addView(infoHead);

		TextView infoBody = new TextView(act);
		infoBody.setText("Bundles HTML, CSS, JS, JSON, SVG, fonts & images into assets/www/ with zero external libraries so Pocket IDE compiles an installable APK directly on this phone.");
		infoBody.setTextSize(11.5f);
		infoBody.setTextColor(th.muted);
		infoBody.setPadding(0, (int) (4 * d), 0, 0);
		infoCard.addView(infoBody);

		sh.add(infoCard, 6);
		sh.add(label(act, th, "App name"), 2).add(nameEd, 4);
		sh.add(label(act, th, "Package ID"), 2).add(pkgEd, 4);
		sh.add(label(act, th, "Android project folder"), 2).add(folderEd, 4);
		sh.add(label(act, th, "Entry HTML"), 2).add(entryEd, 4);

		if (entries.size() > 1) {
			LinearLayout chips = new LinearLayout(act);
			chips.setOrientation(LinearLayout.HORIZONTAL);
			for (int i = 0; i < Math.min(4, entries.size()); i++) {
				final String rel = entries.get(i);
				TextView c = new TextView(act);
				c.setText(rel);
				c.setTextSize(11);
				c.setTextColor(th.accent);
				c.setSingleLine();
				c.setEllipsize(TextUtils.TruncateAt.MIDDLE);
				int cp = (int) (8 * d);
				c.setPadding(cp, (int) (6 * d), cp, (int) (6 * d));
				GradientDrawable cb = new GradientDrawable();
				cb.setColor((th.accent & 0x00FFFFFF) | 0x22000000);
				cb.setCornerRadius(10 * d);
				c.setBackground(cb);
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
				lp.rightMargin = (int) (6 * d);
				chips.addView(c, lp);
				c.setOnClickListener(v -> entryEd.setText(rel));
			}
			sh.add(chips, 4);
		}

		final CheckBox fsBox = checkbox(act, th, "Fullscreen (hide status bar)", false);
		final CheckBox zoomBox = checkbox(act, th, "Allow pinch-to-zoom", false);
		final CheckBox netBox = checkbox(act, th, "Enable INTERNET permission (CDNs / fetch)", true);
		sh.add(fsBox, 2).add(zoomBox, 0).add(netBox, 6);

		final LinearLayout actions = new LinearLayout(act);
		actions.setOrientation(LinearLayout.HORIZONTAL);

		final TextView openOnly = actionBtn(act, th, "Convert & Open", false);
		final TextView buildNow = actionBtn(act, th, "Convert & Build APK", true);
		LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, -2, 1f);
		l1.rightMargin = (int) (8 * d);
		actions.addView(openOnly, l1);
		actions.addView(buildNow, new LinearLayout.LayoutParams(0, -2, 1.15f));
		sh.add(actions, 4);
		sh.done("Cancel").show();

		final Runnable[] runConvert = new Runnable[2];
		openOnly.setOnClickListener(v -> runConvert[0].run());
		buildNow.setOnClickListener(v -> runConvert[1].run());

		for (int mode = 0; mode < 2; mode++) {
			final boolean autoBuild = (mode == 1);
			runConvert[mode] = () -> {
				final String appName = sanitizeAppName(nameEd.getText().toString());
				final String pkg = sanitizePackage(pkgEd.getText().toString());
				final String outName = sanitizeProjectFolderName(folderEd.getText().toString());
				final String entry = entryEd.getText().toString().trim();
				final boolean fs = fsBox.isChecked();
				final boolean zm = zoomBox.isChecked();
				final boolean net = netBox.isChecked();
				final File outDir = new File(baseDir != null ? baseDir : webDir.getParentFile(), outName);

				openOnly.setEnabled(false);
				buildNow.setEnabled(false);
				buildNow.setText("Generating\u2026");

				io.execute(() -> {
					try {
						final Result res = generateAndroidWrapper(webDir, outDir, appName, pkg, entry, fs, zm, net);
						act.runOnUiThread(() -> {
							sh.dismiss();
							Toast.makeText(act, "Converted " + res.assetCount + " web files \u2192 " + res.outDir.getName(), Toast.LENGTH_SHORT).show();
							if (autoBuild) host.buildLocalApk(res.outDir);
							else host.openProject(res.outDir);
						});
					} catch (final Exception ex) {
						act.runOnUiThread(() -> {
							openOnly.setEnabled(true);
							buildNow.setEnabled(true);
							buildNow.setText("Convert & Build APK");
							Toast.makeText(act, "Conversion failed: " + ex.getMessage(), Toast.LENGTH_LONG).show();
						});
					}
				});
			};
		}
	}

	private static TextView label(Activity act, VTheme th, String text) {
		TextView t = new TextView(act);
		t.setText(text);
		t.setTextSize(11.5f);
		t.setTypeface(Typeface.DEFAULT_BOLD);
		t.setTextColor(th.muted);
		return t;
	}

	private static CheckBox checkbox(Activity act, VTheme th, String label, boolean checked) {
		CheckBox b = new CheckBox(act);
		b.setText(label);
		b.setChecked(checked);
		b.setTextSize(12.5f);
		b.setTextColor(th.fg);
		b.setButtonTintList(ColorStateList.valueOf(th.accent));
		int m = (int) (48 * act.getResources().getDisplayMetrics().density);
		b.setMinHeight(m);
		return b;
	}

	private static TextView actionBtn(Activity act, VTheme th, String text, boolean primary) {
		float d = act.getResources().getDisplayMetrics().density;
		TextView t = new TextView(act);
		t.setText(text);
		t.setTextSize(13);
		t.setTypeface(Typeface.DEFAULT_BOLD);
		t.setGravity(Gravity.CENTER);
		t.setTextColor(primary ? th.onAccent : th.fg);
		t.setMinHeight((int) (48 * d));
		t.setPadding((int) (10 * d), (int) (10 * d), (int) (10 * d), (int) (10 * d));
		GradientDrawable g = new GradientDrawable();
		g.setColor(primary ? th.accent : th.surface);
		g.setCornerRadius(12 * d);
		if (!primary) g.setStroke(Math.max(1, (int) d), th.border);
		t.setBackground(g);
		return t;
	}

	private static void copyFile(File src, File dst) throws IOException {
		byte[] buf = new byte[8192];
		try (FileInputStream in = new FileInputStream(src); FileOutputStream out = new FileOutputStream(dst)) {
			int n;
			while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
		}
	}

	private static void deleteRec(File f) {
		if (f == null || !f.exists()) return;
		File[] cs = f.listFiles();
		if (cs != null) for (File c : cs) deleteRec(c);
		f.delete();
	}

	private static String escXml(String s) {
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
				.replace("\"", "&quot;").replace("'", "\\'");
	}

	private static String escHtml(String s) {
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	private static String escJava(String s) {
		return s.replace("\\", "\\\\").replace("\"", "\\\"");
	}
}
