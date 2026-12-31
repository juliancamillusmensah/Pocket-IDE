package com.pockide.environment;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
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
 * Live Material 3 Theme & Color Palette Studio.
 * Preview Light & Dark cards, verify WCAG contrast ratios, and export colors.xml or Compose Color.kt.
 */
final class ThemeStudioUi {
	private static final String[][] PALETTES = {
			{"Indigo", "#6366F1", "#8B5CF6", "#06B6D4"},
			{"Ember", "#FF6B35", "#F7931E", "#FACC15"},
			{"Ocean", "#0EA5E9", "#2563EB", "#14B8A6"},
			{"Emerald", "#10B981", "#059669", "#84CC16"},
			{"Rose", "#EC4899", "#E11D48", "#F97316"}
	};

	private ThemeStudioUi() {}

	static double luminance(int color) {
		double r = channel(Color.red(color) / 255.0);
		double g = channel(Color.green(color) / 255.0);
		double b = channel(Color.blue(color) / 255.0);
		return 0.2126 * r + 0.7152 * g + 0.0722 * b;
	}

	private static double channel(double v) {
		return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
	}

	static double contrastRatio(int fg, int bg) {
		double l1 = luminance(fg);
		double l2 = luminance(bg);
		double hi = Math.max(l1, l2);
		double lo = Math.min(l1, l2);
		return (hi + 0.05) / (lo + 0.05);
	}

	static int parseHex(String s, int fallback) {
		try {
			String clean = s == null ? "" : s.trim();
			if (!clean.startsWith("#")) clean = "#" + clean;
			return Color.parseColor(clean);
		} catch (Exception e) {
			return fallback;
		}
	}

	static String generateColorsXml(String primary, String secondary, String tertiary, boolean night) {
		String bg = night ? "#0F1117" : "#F8FAFC";
		String surface = night ? "#191C24" : "#FFFFFF";
		String onBg = night ? "#F1F5F9" : "#0F172A";
		return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
				+ "<resources>\n"
				+ "    <color name=\"md_primary\">" + primary + "</color>\n"
				+ "    <color name=\"md_secondary\">" + secondary + "</color>\n"
				+ "    <color name=\"md_tertiary\">" + tertiary + "</color>\n"
				+ "    <color name=\"md_background\">" + bg + "</color>\n"
				+ "    <color name=\"md_surface\">" + surface + "</color>\n"
				+ "    <color name=\"md_on_background\">" + onBg + "</color>\n"
				+ "</resources>\n";
	}

	static String generateComposeColorKt(String pkg, String primary, String secondary, String tertiary) {
		String pHex = primary.replace("#", "").toUpperCase(Locale.ROOT);
		String sHex = secondary.replace("#", "").toUpperCase(Locale.ROOT);
		String tHex = tertiary.replace("#", "").toUpperCase(Locale.ROOT);
		String pkgLine = (pkg == null || pkg.trim().isEmpty()) ? "" : "package " + pkg.trim() + "\n\n";
		return pkgLine
				+ "import androidx.compose.ui.graphics.Color\n\n"
				+ "val BrandPrimary = Color(0xFF" + pHex + ")\n"
				+ "val BrandSecondary = Color(0xFF" + sHex + ")\n"
				+ "val BrandTertiary = Color(0xFF" + tHex + ")\n"
				+ "val DarkBackground = Color(0xFF0F1117)\n"
				+ "val DarkSurface = Color(0xFF191C24)\n"
				+ "val LightBackground = Color(0xFFF8FAFC)\n"
				+ "val LightSurface = Color(0xFFFFFFFF)\n";
	}

	static void show(final Activity act, final VTheme th, final File project, final Runnable onExported) {
		final Sheet sh = new Sheet(act, th).title("Material 3 Theme Studio", "Live palette preview, WCAG contrast & XML/Compose export");

		final EditText pIn = input(act, th, "Primary (#6366F1)", "#6366F1");
		final EditText sIn = input(act, th, "Secondary (#8B5CF6)", "#8B5CF6");
		final EditText tIn = input(act, th, "Tertiary (#06B6D4)", "#06B6D4");

		// Live side-by-side Dark / Light preview cards
		LinearLayout prevRow = new LinearLayout(act);
		final LinearLayout darkCard = previewCard(act, "DARK", 0xFF0F1117, 0xFFF1F5F9);
		final LinearLayout lightCard = previewCard(act, "LIGHT", 0xFFF8FAFC, 0xFF0F172A);
		LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, -2, 1f);
		prevRow.addView(darkCard, half);
		LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, -2, 1f);
		half2.leftMargin = dp(act, 10);
		prevRow.addView(lightCard, half2);
		sh.add(prevRow, 8);

		final TextView contrastTv = new TextView(act);
		contrastTv.setTextSize(12);
		contrastTv.setTypeface(Typeface.DEFAULT_BOLD);
		sh.add(contrastTv, 8);

		final Runnable refresh = () -> {
			int p = parseHex(pIn.getText().toString(), 0xFF6366F1);
			int s = parseHex(sIn.getText().toString(), 0xFF8B5CF6);
			int t = parseHex(tIn.getText().toString(), 0xFF60A5FA);
			paintCardButtons(act, darkCard, p, s, t);
			paintCardButtons(act, lightCard, p, s, t);
			double rWhite = contrastRatio(Color.WHITE, p);
			String grade = rWhite >= 4.5 ? "AA PASS" : rWhite >= 3.0 ? "AA Large" : "Low contrast";
			contrastTv.setTextColor(rWhite >= 4.5 ? 0xFF4ADE80 : rWhite >= 3.0 ? th.warn : th.error);
			contrastTv.setText(String.format(Locale.US, "White text on Primary contrast: %.2f:1 · %s", rWhite, grade));
		};

		// Preset swatches
		HorizontalScrollView hsv = new HorizontalScrollView(act);
		hsv.setHorizontalScrollBarEnabled(false);
		LinearLayout palRow = new LinearLayout(act);
		for (final String[] pal : PALETTES) {
			TextView chip = new TextView(act);
			chip.setText(pal[0]);
			chip.setTextSize(12);
			chip.setTextColor(Color.WHITE);
			chip.setTypeface(Typeface.DEFAULT_BOLD);
			chip.setPadding(dp(act, 14), dp(act, 8), dp(act, 14), dp(act, 8));
			GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
					new int[]{Color.parseColor(pal[1]), Color.parseColor(pal[2])});
			gd.setCornerRadius(dp(act, 14));
			chip.setBackground(gd);
			chip.setOnClickListener(v -> {
				pIn.setText(pal[1]);
				sIn.setText(pal[2]);
				tIn.setText(pal[3]);
			});
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(act, 8);
			palRow.addView(chip, lp);
		}
		hsv.addView(palRow);
		sh.add(hsv, 10);

		sh.add(label(act, th, "Primary Seed"), 2);
		sh.add(pIn, 6);
		sh.add(label(act, th, "Secondary Seed"), 2);
		sh.add(sIn, 6);
		sh.add(label(act, th, "Tertiary Seed"), 2);
		sh.add(tIn, 10);

		TextWatcher tw = new TextWatcher() {
			@Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
			@Override public void onTextChanged(CharSequence s, int a, int b, int c) { refresh.run(); }
			@Override public void afterTextChanged(Editable e) {}
		};
		pIn.addTextChangedListener(tw);
		sIn.addTextChangedListener(tw);
		tIn.addTextChangedListener(tw);
		refresh.run();

		sh.action(Ic.CODE, "Export XML Colors", "Writes values/colors.xml & values-night/colors.xml", false, () -> {
			if (project == null) return;
			File res = new File(project, "app/src/main/res");
			if (!res.isDirectory()) res = new File(project, "res");
			File day = new File(res, "values");
			File night = new File(res, "values-night");
			day.mkdirs();
			night.mkdirs();
			String p = pIn.getText().toString().trim();
			String s = sIn.getText().toString().trim();
			String t = tIn.getText().toString().trim();
			Fs.write(new File(day, "colors.xml"), generateColorsXml(p, s, t, false));
			Fs.write(new File(night, "colors.xml"), generateColorsXml(p, s, t, true));
			Toast.makeText(act, "Exported day & night colors.xml", Toast.LENGTH_SHORT).show();
			if (onExported != null) onExported.run();
		});
		sh.action(Ic.SPARK, "Export Compose Color.kt", "Writes ui/theme/Color.kt tokens", false, () -> {
			if (project == null) return;
			File themeDir = new File(project, "app/src/main/java/ui/theme");
			themeDir.mkdirs();
			String p = pIn.getText().toString().trim();
			String s = sIn.getText().toString().trim();
			String t = tIn.getText().toString().trim();
			Fs.write(new File(themeDir, "Color.kt"), generateComposeColorKt("ui.theme", p, s, t));
			Toast.makeText(act, "Exported ui/theme/Color.kt", Toast.LENGTH_SHORT).show();
			if (onExported != null) onExported.run();
		});
		sh.done("Close").show();
	}

	private static LinearLayout previewCard(Activity act, String mode, int bg, int fg) {
		LinearLayout card = new LinearLayout(act);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setPadding(dp(act, 12), dp(act, 10), dp(act, 12), dp(act, 10));
		card.setBackground(boxBg(act, bg, dp(act, 14), 0x44888888));
		TextView title = new TextView(act);
		title.setText(mode + " · Card");
		title.setTextColor(fg);
		title.setTextSize(12);
		title.setTypeface(Typeface.DEFAULT_BOLD);
		card.addView(title);

		LinearLayout pills = new LinearLayout(act);
		pills.setTag("pills");
		pills.setPadding(0, dp(act, 8), 0, 0);
		TextView b1 = miniPill(act, "Primary");
		TextView b2 = miniPill(act, "Sec");
		TextView b3 = miniPill(act, "Ter");
		pills.addView(b1);
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
		lp.leftMargin = dp(act, 4);
		pills.addView(b2, lp);
		pills.addView(b3, lp);
		card.addView(pills);
		return card;
	}

	private static void paintCardButtons(Activity act, LinearLayout card, int p, int s, int t) {
		LinearLayout pills = card.findViewWithTag("pills");
		if (pills == null || pills.getChildCount() < 3) return;
		pills.getChildAt(0).setBackground(boxBg(act, p, dp(act, 8), 0));
		pills.getChildAt(1).setBackground(boxBg(act, s, dp(act, 8), 0));
		pills.getChildAt(2).setBackground(boxBg(act, t, dp(act, 8), 0));
	}

	private static TextView miniPill(Activity act, String txt) {
		TextView tv = new TextView(act);
		tv.setText(txt);
		tv.setTextColor(Color.WHITE);
		tv.setTextSize(9.5f);
		tv.setTypeface(Typeface.DEFAULT_BOLD);
		tv.setPadding(dp(act, 7), dp(act, 4), dp(act, 7), dp(act, 4));
		return tv;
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
		e.setTypeface(Typeface.MONOSPACE);
		e.setTextColor(th.fg);
		e.setHintTextColor(th.muted);
		e.setTextSize(13);
		e.setPadding(dp(act, 12), dp(act, 9), dp(act, 12), dp(act, 9));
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
