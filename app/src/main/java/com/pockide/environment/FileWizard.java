package com.pockide.environment;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.Locale;

/**
 * Liquid Glass New File Wizard for Android & general source files:
 * generates Kotlin classes, Data classes, Interfaces, Jetpack Compose screens,
 * Java classes, XML layouts, Shape drawables, or empty files with package inference.
 */
final class FileWizard {

	static final int KIND_EMPTY = 0;
	static final int KIND_KT_CLASS = 1;
	static final int KIND_KT_DATA = 2;
	static final int KIND_KT_INTERFACE = 3;
	static final int KIND_KT_COMPOSE = 4;
	static final int KIND_JAVA_CLASS = 5;
	static final int KIND_XML_LAYOUT = 6;
	static final int KIND_XML_DRAWABLE = 7;

	static final String[] LABELS = {
			"Empty File",
			"Kotlin Class",
			"Kotlin Data Class",
			"Kotlin Interface",
			"Compose Screen",
			"Java Class",
			"XML Layout",
			"Shape Drawable"
	};

	static final String[] EXTS = {
			"", ".kt", ".kt", ".kt", ".kt", ".java", ".xml", ".xml"
	};

	static final String[] HINTS = {
			"notes.txt or utils/helper.kt",
			"UserRepository",
			"UserProfile",
			"AuthRepository",
			"ProfileScreen",
			"NetworkHelper",
			"fragment_settings",
			"bg_glass_card"
	};

	interface OnCreated {
		void run(File file);
	}

	private FileWizard() {}

	static void show(final Activity act, final VTheme th, final File projectDir, final File targetDir, final OnCreated cb) {
		final File dir = targetDir != null ? targetDir : projectDir;
		final float d = act.getResources().getDisplayMetrics().density;
		final String relDir = projectDir != null ? Fs.rel(projectDir, dir) : "";
		final int[] selKind = {defaultKindForDir(relDir, projectDir)};
		final String inferredPkg = inferPackage(projectDir, dir);

		final Sheet sh = new Sheet(act, th).title("New File",
				(relDir.length() == 0 ? "/ (project root)" : "/" + relDir)
						+ (inferredPkg.length() > 0 ? "  ·  " + inferredPkg : ""));

		final EditText nameInput = sh.field(HINTS[selKind[0]], "");
		sh.label("Template");

		HorizontalScrollView hs = new HorizontalScrollView(act);
		hs.setHorizontalScrollBarEnabled(false);
		LinearLayout chipRow = new LinearLayout(act);
		final TextView[] chips = new TextView[LABELS.length];

		final TextView previewPath = new TextView(act);
		previewPath.setTextSize(12);
		previewPath.setTextColor(th.muted);
		previewPath.setSingleLine(true);
		previewPath.setEllipsize(TextUtils.TruncateAt.MIDDLE);
		previewPath.setPadding((int) (4 * d), (int) (8 * d), (int) (4 * d), 0);

		final Runnable updatePreview = () -> {
			String resolved = resolveFileName(nameInput.getText().toString(), selKind[0]);
			if (resolved.length() == 0) {
				previewPath.setText("Enter a file name to create " + LABELS[selKind[0]]);
			} else {
				String baseRel = relDir.length() == 0 ? "" : relDir + "/";
				previewPath.setText("Creates: " + baseRel + resolved);
			}
		};

		for (int i = 0; i < LABELS.length; i++) {
			final int k = i;
			TextView ch = new TextView(act);
			ch.setText(LABELS[i]);
			ch.setTextSize(12);
			ch.setGravity(Gravity.CENTER);
			ch.setMinimumHeight((int) (48 * d));
			ch.setPadding((int) (14 * d), (int) (8 * d), (int) (14 * d), (int) (8 * d));
			styleChip(ch, k == selKind[0], th, d);
			ch.setOnClickListener(v -> {
				selKind[0] = k;
				for (int m = 0; m < chips.length; m++) styleChip(chips[m], m == k, th, d);
				nameInput.setHint(HINTS[k]);
				updatePreview.run();
			});
			LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
			clp.rightMargin = (int) (6 * d);
			chips[i] = ch;
			chipRow.addView(ch, clp);
		}
		hs.addView(chipRow);
		sh.add(hs, 2);
		sh.add(previewPath, 2);

		nameInput.addTextChangedListener(new TextWatcher() {
			public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
			public void onTextChanged(CharSequence s, int a, int b, int c) { updatePreview.run(); }
			public void afterTextChanged(Editable e) {}
		});
		updatePreview.run();

		sh.buttons("Cancel", "Create", () -> {
			String resolved = resolveFileName(nameInput.getText().toString(), selKind[0]);
			if (resolved.length() == 0) {
				Toast.makeText(act, "Enter a file name", Toast.LENGTH_SHORT).show();
				return false;
			}
			File target = new File(dir, resolved);
			if (target.exists()) {
				Toast.makeText(act, "File already exists", Toast.LENGTH_SHORT).show();
				return false;
			}
			File subParent = target.getParentFile();
			String pkg = inferPackage(projectDir, subParent != null ? subParent : dir);
			String content = generateContent(selKind[0], target.getName(), pkg);
			Fs.write(target, content);
			if (cb != null) cb.run(target);
			return true;
		}).show();
	}

	static int defaultKindForDir(String relDir, File projectDir) {
		String low = relDir == null ? "" : relDir.toLowerCase(Locale.ROOT);
		if (low.contains("res/layout")) return KIND_XML_LAYOUT;
		if (low.contains("res/drawable")) return KIND_XML_DRAWABLE;
		if (projectDir != null && AndroidProject.isProject(projectDir)) {
			File gradle = new File(projectDir, "app/build.gradle");
			if (!gradle.isFile()) gradle = new File(projectDir, "app/build.gradle.kts");
			String g = Fs.read(gradle);
			if (PcLocalBuild.isComposeGradle(g)) return KIND_KT_COMPOSE;
			if (g.contains("org.jetbrains.kotlin.android")) return KIND_KT_CLASS;
			return KIND_JAVA_CLASS;
		}
		return KIND_EMPTY;
	}

	static String inferPackage(File projectDir, File dir) {
		if (projectDir != null && dir != null) {
			String rel = Fs.rel(projectDir, dir).replace('\\', '/');
			String[] markers = {"src/main/java/", "src/main/kotlin/", "app/src/main/java/", "app/src/main/kotlin/"};
			for (String mk : markers) {
				int idx = rel.indexOf(mk);
				if (idx >= 0) {
					String tail = rel.substring(idx + mk.length()).replaceAll("^/+|/+$", "");
					if (tail.length() > 0) return tail.replace('/', '.');
				}
			}
			String pkg = AndroidProject.packageOf(projectDir);
			if (pkg != null && pkg.length() > 0) return pkg;
		}
		return "";
	}

	static String resolveFileName(String rawName, int kind) {
		String clean = Fs.safeName(rawName);
		if (clean.length() == 0) return "";
		String ext = kind >= 0 && kind < EXTS.length ? EXTS[kind] : "";
		if (ext.length() == 0) return clean;
		if (kind == KIND_XML_LAYOUT || kind == KIND_XML_DRAWABLE) {
			// normalize base XML resource file name to lowercase snake_case if user typed CamelCase
			int slash = clean.lastIndexOf('/');
			String prefix = slash >= 0 ? clean.substring(0, slash + 1) : "";
			String leaf = slash >= 0 ? clean.substring(slash + 1) : clean;
			if (!leaf.toLowerCase(Locale.ROOT).endsWith(".xml")) leaf += ".xml";
			leaf = leaf.toLowerCase(Locale.ROOT).replace('-', '_');
			return prefix + leaf;
		}
		if (!clean.contains(".")) return clean + ext;
		return clean;
	}

	static String generateContent(int kind, String fileName, String pkg) {
		String baseName = fileName;
		int dot = baseName.indexOf('.');
		if (dot > 0) baseName = baseName.substring(0, dot);
		String symbol = sanitizeClassName(baseName);
		String ktPkg = pkg != null && pkg.length() > 0 ? "package " + pkg + "\n\n" : "";
		String javaPkg = pkg != null && pkg.length() > 0 ? "package " + pkg + ";\n\n" : "";

		switch (kind) {
			case KIND_KT_CLASS:
				return ktPkg + "class " + symbol + " {\n    \n}\n";
			case KIND_KT_DATA:
				return ktPkg + "data class " + symbol + "(\n    val id: String,\n    val title: String\n)\n";
			case KIND_KT_INTERFACE:
				return ktPkg + "interface " + symbol + " {\n    \n}\n";
			case KIND_KT_COMPOSE:
				return ktPkg
						+ "import androidx.compose.foundation.layout.Arrangement\n"
						+ "import androidx.compose.foundation.layout.Column\n"
						+ "import androidx.compose.foundation.layout.fillMaxSize\n"
						+ "import androidx.compose.foundation.layout.padding\n"
						+ "import androidx.compose.material3.MaterialTheme\n"
						+ "import androidx.compose.material3.Text\n"
						+ "import androidx.compose.runtime.Composable\n"
						+ "import androidx.compose.ui.Alignment\n"
						+ "import androidx.compose.ui.Modifier\n"
						+ "import androidx.compose.ui.tooling.preview.Preview\n"
						+ "import androidx.compose.ui.unit.dp\n\n"
						+ "@Composable\n"
						+ "fun " + symbol + "(modifier: Modifier = Modifier) {\n"
						+ "    Column(\n"
						+ "        modifier = modifier.fillMaxSize().padding(24.dp),\n"
						+ "        verticalArrangement = Arrangement.Center,\n"
						+ "        horizontalAlignment = Alignment.CenterHorizontally\n"
						+ "    ) {\n"
						+ "        Text(\n"
						+ "            text = \"" + symbol + "\",\n"
						+ "            style = MaterialTheme.typography.headlineSmall\n"
						+ "        )\n"
						+ "    }\n"
						+ "}\n\n"
						+ "@Preview(showBackground = true)\n"
						+ "@Composable\n"
						+ "private fun " + symbol + "Preview() {\n"
						+ "    " + symbol + "()\n"
						+ "}\n";
			case KIND_JAVA_CLASS:
				return javaPkg + "public class " + symbol + " {\n    \n}\n";
			case KIND_XML_LAYOUT:
				return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
						+ "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
						+ "    xmlns:app=\"http://schemas.android.com/apk/res-auto\"\n"
						+ "    android:layout_width=\"match_parent\"\n"
						+ "    android:layout_height=\"match_parent\"\n"
						+ "    android:orientation=\"vertical\"\n"
						+ "    android:padding=\"16dp\">\n\n"
						+ "    <TextView\n"
						+ "        android:id=\"@+id/title_text\"\n"
						+ "        android:layout_width=\"wrap_content\"\n"
						+ "        android:layout_height=\"wrap_content\"\n"
						+ "        android:text=\"" + symbol + "\"\n"
						+ "        android:textSize=\"18sp\"\n"
						+ "        android:textStyle=\"bold\" />\n\n"
						+ "</LinearLayout>\n";
			case KIND_XML_DRAWABLE:
				return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
						+ "<shape xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
						+ "    android:shape=\"rectangle\">\n"
						+ "    <solid android:color=\"#1E242E\" />\n"
						+ "    <corners android:radius=\"16dp\" />\n"
						+ "    <stroke\n"
						+ "        android:width=\"1dp\"\n"
						+ "        android:color=\"#33FFFFFF\" />\n"
						+ "</shape>\n";
			default:
				return "";
		}
	}

	private static String sanitizeClassName(String raw) {
		if (raw == null || raw.length() == 0) return "NewItem";
		String cleaned = raw.replaceAll("[^A-Za-z0-9_]", "");
		if (cleaned.length() == 0 || Character.isDigit(cleaned.charAt(0))) cleaned = "N" + cleaned;
		return Character.toUpperCase(cleaned.charAt(0)) + cleaned.substring(1);
	}

	private static void styleChip(TextView ch, boolean on, VTheme th, float d) {
		ch.setTextColor(on ? th.accent : th.muted);
		ch.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
		GradientDrawable g = new GradientDrawable();
		g.setColor(on ? ((th.accent & 0x00FFFFFF) | 0x28000000) : th.surface);
		g.setCornerRadius(14 * d);
		g.setStroke(Math.max(1, (int) d), on ? th.accent : th.border);
		ch.setBackground(g);
	}
}
