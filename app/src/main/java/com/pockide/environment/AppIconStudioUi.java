package com.pockide.environment;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Adaptive App Icon & Splash Screen Generator for Android projects.
 * Writes adaptive XML drawables, mipmap-anydpi-v26 XMLs, PNG mipmaps (mdpi..xxxhdpi),
 * and a clean splash_screen.xml drawable into app/src/main/res/.
 */
final class AppIconStudioUi {
	private static final int[][] PRESETS = {
			{0xFF6366F1, 0xFF8B5CF6, 0xFFFFFFFF},
			{0xFFFF6B35, 0xFFF7931E, 0xFFFFFFFF},
			{0xFF0EA5E9, 0xFF2563EB, 0xFFFFFFFF},
			{0xFF10B981, 0xFF059669, 0xFFFFFFFF},
			{0xFFEC4899, 0xFFDB2777, 0xFFFFFFFF},
			{0xFF18181B, 0xFF3F3F46, 0xFFFACC15}
	};

	private AppIconStudioUi() {}

	static void show(final Activity act, final VTheme th, final File project, final Runnable onGenerated) {
		if (project == null) return;
		final Sheet sh = new Sheet(act, th).title("App Icon & Splash Studio", "Generate adaptive XML icons, PNG mipmaps & splash");

		final int[] presetIdx = {0};
		final int[] roundPct = {28};
		final String defaultGlyph = project.getName().isEmpty() ? "A" : project.getName().substring(0, 1).toUpperCase();

		// Live preview card
		LinearLayout prevRow = new LinearLayout(act);
		prevRow.setGravity(Gravity.CENTER);
		prevRow.setPadding(dp(act, 12), dp(act, 16), dp(act, 12), dp(act, 16));
		prevRow.setBackground(boxBg(act, th.surface, dp(act, 16), th.border));

		final FrameLayout iconPrev = new FrameLayout(act);
		final TextView glyphTv = new TextView(act);
		glyphTv.setText(defaultGlyph);
		glyphTv.setTextSize(38);
		glyphTv.setTypeface(Typeface.DEFAULT_BOLD);
		glyphTv.setGravity(Gravity.CENTER);
		iconPrev.addView(glyphTv, new FrameLayout.LayoutParams(dp(act, 88), dp(act, 88), Gravity.CENTER));
		prevRow.addView(iconPrev, new LinearLayout.LayoutParams(dp(act, 88), dp(act, 88)));

		LinearLayout splashMini = new LinearLayout(act);
		splashMini.setOrientation(LinearLayout.VERTICAL);
		splashMini.setGravity(Gravity.CENTER);
		final TextView splashTitle = new TextView(act);
		splashTitle.setText(project.getName());
		splashTitle.setTextSize(11);
		splashTitle.setTypeface(Typeface.DEFAULT_BOLD);
		splashTitle.setGravity(Gravity.CENTER);
		final TextView splashSub = new TextView(act);
		splashSub.setText("Splash Preview");
		splashSub.setTextSize(9.5f);
		splashSub.setGravity(Gravity.CENTER);
		splashMini.addView(splashTitle);
		splashMini.addView(splashSub);
		LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(act, 110), dp(act, 88));
		slp.leftMargin = dp(act, 20);
		prevRow.addView(splashMini, slp);
		sh.add(prevRow, 10);

		final EditText glyphIn = input(act, th, "Icon monogram / emoji (1–2 chars)", defaultGlyph);
		final EditText taglineIn = input(act, th, "Splash screen tagline", "Built with Pocket IDE");
		sh.add(label(act, th, "Icon Monogram"), 2);
		sh.add(glyphIn, 8);
		sh.add(label(act, th, "Splash Tagline"), 2);
		sh.add(taglineIn, 8);

		final Runnable refreshPreview = () -> {
			int[] p = PRESETS[presetIdx[0]];
			GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{p[0], p[1]});
			bg.setCornerRadius(dp(act, (int) (44 * (roundPct[0] / 50f))));
			iconPrev.setBackground(bg);
			String g = glyphIn.getText().toString().trim();
			glyphTv.setText(g.isEmpty() ? "A" : g.substring(0, Math.min(2, g.length())));
			glyphTv.setTextColor(p[2]);

			GradientDrawable sp = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{p[0], p[1]});
			sp.setCornerRadius(dp(act, 14));
			splashMini.setBackground(sp);
			splashTitle.setTextColor(p[2]);
			splashSub.setText(taglineIn.getText().toString().trim().isEmpty() ? "Splash Screen" : taglineIn.getText().toString().trim());
			splashSub.setTextColor((p[2] & 0x00FFFFFF) | 0xCC000000);
		};

		// Palette chips
		sh.add(label(act, th, "Color Gradient"), 4);
		HorizontalScrollView hsv = new HorizontalScrollView(act);
		hsv.setHorizontalScrollBarEnabled(false);
		LinearLayout palRow = new LinearLayout(act);
		for (int i = 0; i < PRESETS.length; i++) {
			final int idx = i;
			FrameLayout sw = new FrameLayout(act);
			GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{PRESETS[i][0], PRESETS[i][1]});
			gd.setCornerRadius(dp(act, 22));
			sw.setBackground(gd);
			sw.setOnClickListener(v -> {
				presetIdx[0] = idx;
				refreshPreview.run();
			});
			LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(dp(act, 44), dp(act, 44));
			swLp.rightMargin = dp(act, 10);
			palRow.addView(sw, swLp);
		}
		hsv.addView(palRow);
		sh.add(hsv, 8);

		sh.add(label(act, th, "Corner Roundness"), 2);
		SeekBar roundSeek = new SeekBar(act);
		roundSeek.setMax(50);
		roundSeek.setProgress(roundPct[0]);
		roundSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
			@Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
				roundPct[0] = progress;
				refreshPreview.run();
			}
			@Override public void onStartTrackingTouch(SeekBar sb) {}
			@Override public void onStopTrackingTouch(SeekBar sb) {}
		});
		sh.add(roundSeek, 10);

		TextWatcher tw = new TextWatcher() {
			@Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
			@Override public void onTextChanged(CharSequence s, int a, int b, int c) { refreshPreview.run(); }
			@Override public void afterTextChanged(Editable e) {}
		};
		glyphIn.addTextChangedListener(tw);
		taglineIn.addTextChangedListener(tw);
		refreshPreview.run();

		sh.action(Ic.SPARK, "Generate Icon & Splash Assets", "Creates adaptive XMLs, mipmaps & splash_screen.xml", false, () -> {
			try {
				int[] p = PRESETS[presetIdx[0]];
				String g = glyphIn.getText().toString().trim();
				if (g.isEmpty()) g = "A";
				if (g.length() > 2) g = g.substring(0, 2);
				int written = generateAssets(project, p[0], p[1], p[2], g, roundPct[0], taglineIn.getText().toString().trim());
				Toast.makeText(act, "Generated " + written + " icon & splash files!", Toast.LENGTH_LONG).show();
				if (onGenerated != null) onGenerated.run();
			} catch (Exception e) {
				Toast.makeText(act, "Generation failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
			}
		});
		sh.done("Close").show();
	}

	static int generateAssets(File project, int colorStart, int colorEnd, int fgColor,
	                          String glyph, int roundPct, String splashTagline) throws Exception {
		File resDir = new File(project, "app/src/main/res");
		File legacyRes = new File(project, "res");
		if (!resDir.isDirectory() && legacyRes.isDirectory()) resDir = legacyRes;
		File drawableDir = new File(resDir, "drawable");
		File anyDpiDir = new File(resDir, "mipmap-anydpi-v26");
		drawableDir.mkdirs();
		anyDpiDir.mkdirs();

		int count = 0;
		String c1 = hex(colorStart);
		String c2 = hex(colorEnd);
		String fgHex = hex(fgColor);

		// Adaptive background XML
		String bgXml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
				+ "<vector xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
				+ "    xmlns:aapt=\"http://schemas.android.com/aapt\"\n"
				+ "    android:width=\"108dp\"\n"
				+ "    android:height=\"108dp\"\n"
				+ "    android:viewportWidth=\"108\"\n"
				+ "    android:viewportHeight=\"108\">\n"
				+ "    <path android:pathData=\"M0,0h108v108h-108z\">\n"
				+ "        <aapt:attr name=\"android:fillColor\">\n"
				+ "            <gradient android:startX=\"0\" android:startY=\"0\" android:endX=\"108\" android:endY=\"108\" android:type=\"linear\">\n"
				+ "                <item android:color=\"" + c1 + "\" android:offset=\"0\" />\n"
				+ "                <item android:color=\"" + c2 + "\" android:offset=\"1\" />\n"
				+ "            </gradient>\n"
				+ "        </aapt:attr>\n"
				+ "    </path>\n"
				+ "</vector>\n";
		Fs.write(new File(drawableDir, "ic_launcher_background.xml"), bgXml);
		count++;

		// Adaptive foreground XML
		String fgXml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
				+ "<vector xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
				+ "    android:width=\"108dp\"\n"
				+ "    android:height=\"108dp\"\n"
				+ "    android:viewportWidth=\"108\"\n"
				+ "    android:viewportHeight=\"108\">\n"
				+ "    <path android:fillColor=\"" + fgHex + "\" android:fillAlpha=\"0.18\"\n"
				+ "        android:pathData=\"M54,22a32,32 0,1 0,0 64a32,32 0,1 0,0 -64z\" />\n"
				+ "    <path android:fillColor=\"" + fgHex + "\"\n"
				+ "        android:pathData=\"M54,34 L69,68 H61 L58,60 H50 L47,68 H39 L54,34 Z M54,43 L51.5,54 H56.5 L54,43 Z\" />\n"
				+ "</vector>\n";
		Fs.write(new File(drawableDir, "ic_launcher_foreground.xml"), fgXml);
		count++;

		// Adaptive mipmap XMLs
		String anyXml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
				+ "<adaptive-icon xmlns:android=\"http://schemas.android.com/apk/res/android\">\n"
				+ "    <background android:drawable=\"@drawable/ic_launcher_background\" />\n"
				+ "    <foreground android:drawable=\"@drawable/ic_launcher_foreground\" />\n"
				+ "</adaptive-icon>\n";
		Fs.write(new File(anyDpiDir, "ic_launcher.xml"), anyXml);
		Fs.write(new File(anyDpiDir, "ic_launcher_round.xml"), anyXml);
		count += 2;

		// Splash drawable XML
		String splashXml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
				+ "<!-- Splash Screen: " + (splashTagline == null ? "" : splashTagline.replace("--", "-")) + " -->\n"
				+ "<layer-list xmlns:android=\"http://schemas.android.com/apk/res/android\">\n"
				+ "    <item>\n"
				+ "        <shape android:shape=\"rectangle\">\n"
				+ "            <gradient android:startColor=\"" + c1 + "\" android:endColor=\"" + c2 + "\" android:angle=\"270\" />\n"
				+ "        </shape>\n"
				+ "    </item>\n"
				+ "    <item android:width=\"108dp\" android:height=\"108dp\" android:gravity=\"center\" android:drawable=\"@drawable/ic_launcher_foreground\" />\n"
				+ "</layer-list>\n";
		Fs.write(new File(drawableDir, "splash_screen.xml"), splashXml);
		count++;

		// Legacy PNG mipmaps across densities
		int[] sizes = {48, 72, 96, 144, 192};
		String[] buckets = {"mipmap-mdpi", "mipmap-hdpi", "mipmap-xhdpi", "mipmap-xxhdpi", "mipmap-xxxhdpi"};
		for (int i = 0; i < sizes.length; i++) {
			File dir = new File(resDir, buckets[i]);
			dir.mkdirs();
			Bitmap bmp = renderIconBitmap(sizes[i], colorStart, colorEnd, fgColor, glyph, roundPct);
			File out = new File(dir, "ic_launcher.png");
			FileOutputStream fos = new FileOutputStream(out);
			try {
				bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
			} finally {
				fos.close();
				bmp.recycle();
			}
			count++;
		}
		return count;
	}

	private static Bitmap renderIconBitmap(int size, int c1, int c2, int fg, String glyph, int roundPct) {
		Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
		Canvas c = new Canvas(bmp);
		Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
		bg.setShader(new LinearGradient(0, 0, size, size, c1, c2, Shader.TileMode.CLAMP));
		float r = size * (roundPct / 100f);
		c.drawRoundRect(new RectF(0, 0, size, size), r, r, bg);

		Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
		tp.setColor(fg);
		tp.setTypeface(Typeface.DEFAULT_BOLD);
		tp.setTextAlign(Paint.Align.CENTER);
		tp.setTextSize(size * (glyph.length() > 1 ? 0.42f : 0.54f));
		Paint.FontMetrics fm = tp.getFontMetrics();
		float cy = (size / 2f) - ((fm.ascent + fm.descent) / 2f);
		c.drawText(glyph, size / 2f, cy, tp);
		return bmp;
	}

	static String hex(int color) {
		return String.format("#%06X", (0xFFFFFF & color));
	}

	private static TextView label(Activity act, VTheme th, String text) {
		TextView v = new TextView(act);
		v.setText(text);
		v.setTextSize(12);
		v.setTypeface(Typeface.DEFAULT_BOLD);
		v.setTextColor(th.accent);
		return v;
	}

	private static EditText input(Activity act, VTheme th, String hint, String val) {
		EditText e = new EditText(act);
		e.setHint(hint);
		e.setText(val);
		e.setSingleLine(true);
		e.setTextColor(th.fg);
		e.setHintTextColor(th.muted);
		e.setTextSize(13);
		e.setPadding(dp(act, 12), dp(act, 10), dp(act, 12), dp(act, 10));
		e.setBackground(boxBg(act, th.surface, dp(act, 12), th.border));
		return e;
	}

	private static GradientDrawable boxBg(Activity act, int fill, int radPx, int stroke) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(radPx);
		if (stroke != 0) g.setStroke(Math.max(1, dp(act, 1)), stroke);
		return g;
	}

	private static int dp(Activity act, int v) {
		return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f);
	}
}
