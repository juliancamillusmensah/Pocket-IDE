package com.pockide.environment;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.divider.MaterialDivider;
import com.google.android.material.materialswitch.MaterialSwitch;

/**
 * Shared Material 3 XML inflation and dynamic VTheme styling helper.
 * Wraps the active context in Theme_PocketIde_Mcp so Material 3 components
 * always inflate cleanly inside AppTheme activities and dialogs, while preserving
 * user-selected VTheme colors (Obsidian Precision, Midnight Indigo, Light, etc.).
 */
final class M3Ui {
	private M3Ui() {}

	static Context themedContext(Context ctx) {
		return new ContextThemeWrapper(ctx, R.style.Theme_PocketIde_Mcp);
	}

	static LayoutInflater inflater(Context ctx) {
		return LayoutInflater.from(themedContext(ctx));
	}

	static View inflate(Context ctx, int layoutRes, ViewGroup parent, boolean attach) {
		return inflater(ctx).inflate(layoutRes, parent, attach);
	}

	static int dp(Context ctx, int v) {
		return (int) (v * ctx.getResources().getDisplayMetrics().density + 0.5f);
	}

	static int alpha(int color, int a) {
		return (a << 24) | (color & 0x00FFFFFF);
	}

	static void styleCard(Context ctx, MaterialCardView card, VTheme th, int radiusDp, boolean accentStroke) {
		if (card == null || th == null) return;
		card.setCardBackgroundColor(th.surface);
		card.setRadius(dp(ctx, th.r(radiusDp)));
		card.setCardElevation(0f);
		card.setStrokeWidth(Math.max(1, dp(ctx, 1)));
		card.setStrokeColor(accentStroke ? th.accent : th.border);
	}

	static void styleElevatedCard(Context ctx, MaterialCardView card, VTheme th, int radiusDp) {
		if (card == null || th == null) return;
		card.setCardBackgroundColor(VTheme.blend(th.surface, th.fg, th.light ? 0.02f : 0.05f));
		card.setRadius(dp(ctx, th.r(radiusDp)));
		card.setCardElevation(0f);
		card.setStrokeWidth(Math.max(1, dp(ctx, 1)));
		card.setStrokeColor(th.border);
	}

	static void styleFilledButton(MaterialButton btn, VTheme th) {
		styleFilledButton(btn, th, false);
	}

	static void styleFilledButton(MaterialButton btn, VTheme th, boolean danger) {
		if (btn == null || th == null) return;
		int bg = danger ? th.error : th.accent;
		btn.setBackgroundTintList(ColorStateList.valueOf(bg));
		btn.setTextColor(danger ? 0xFFFFFFFF : th.onAccent);
		btn.setStrokeWidth(0);
	}

	static void styleTonalButton(MaterialButton btn, VTheme th) {
		if (btn == null || th == null) return;
		btn.setBackgroundTintList(ColorStateList.valueOf(alpha(th.accent, 0x24)));
		btn.setTextColor(th.accent);
		btn.setStrokeWidth(1);
		btn.setStrokeColor(ColorStateList.valueOf(alpha(th.accent, 0x55)));
	}

	static void styleOutlinedButton(MaterialButton btn, VTheme th) {
		if (btn == null || th == null) return;
		btn.setBackgroundTintList(ColorStateList.valueOf(0x00000000));
		btn.setTextColor(th.fg);
		btn.setStrokeColor(ColorStateList.valueOf(th.border));
		btn.setStrokeWidth(Math.max(1, dp(btn.getContext(), 1)));
	}

	static void styleDivider(MaterialDivider div, VTheme th) {
		if (div == null || th == null) return;
		div.setDividerColor(th.border);
	}

	static void styleSwitch(MaterialSwitch sw, VTheme th) {
		if (sw == null || th == null) return;
		int[][] states = new int[][]{
				new int[]{android.R.attr.state_checked},
				new int[]{-android.R.attr.state_checked}
		};
		sw.setThumbTintList(new ColorStateList(states, new int[]{th.onAccent, th.muted}));
		sw.setTrackTintList(new ColorStateList(states, new int[]{th.accent, VTheme.blend(th.surface, th.fg, 0.14f)}));
		sw.setTrackDecorationTintList(new ColorStateList(states, new int[]{th.accent, th.border}));
		sw.setTextColor(th.fg);
	}

	static void styleInput(Context ctx, TextView tv, VTheme th, int radiusDp) {
		if (tv == null || th == null) return;
		tv.setTextColor(th.fg);
		tv.setHintTextColor(th.muted);
		GradientDrawable g = new GradientDrawable();
		g.setColor(th.bg);
		g.setCornerRadius(dp(ctx, th.r(radiusDp)));
		g.setStroke(Math.max(1, dp(ctx, 1)), th.border);
		tv.setBackground(g);
		tv.setMinHeight(dp(ctx, 48));
	}

	static Chip makeChip(Context ctx, VTheme th, String text, boolean checked, View.OnClickListener onClick) {
		Chip chip = new Chip(themedContext(ctx));
		chip.setText(text);
		chip.setCheckable(true);
		chip.setChecked(checked);
		chip.setEnsureMinTouchTargetSize(true);
		chip.setMinHeight(dp(ctx, 48));
		styleChip(ctx, chip, th, checked);
		if (onClick != null) chip.setOnClickListener(onClick);
		return chip;
	}

	static void styleChip(Context ctx, Chip chip, VTheme th, boolean checked) {
		if (chip == null || th == null) return;
		chip.setChecked(checked);
		chip.setChipBackgroundColor(ColorStateList.valueOf(checked ? th.accent : th.surface));
		chip.setTextColor(checked ? th.onAccent : th.fg);
		chip.setChipStrokeWidth(checked ? 0f : Math.max(1f, dp(ctx, 1)));
		chip.setChipStrokeColor(ColorStateList.valueOf(th.border));
		chip.setChipCornerRadius(dp(ctx, th.r(12)));
		chip.setTypeface(null, checked ? Typeface.BOLD : Typeface.NORMAL);
	}

	static TextView makePillChip(Context ctx, VTheme th, String label, boolean on, View.OnClickListener onClick) {
		TextView t = new TextView(ctx);
		t.setText(label);
		t.setTextSize(12);
		t.setGravity(Gravity.CENTER);
		t.setSingleLine(true);
		t.setEllipsize(TextUtils.TruncateAt.END);
		t.setMinimumHeight(dp(ctx, 48));
		t.setPadding(dp(ctx, 14), dp(ctx, 8), dp(ctx, 14), dp(ctx, 8));
		stylePillChip(ctx, t, th, on);
		if (onClick != null) t.setOnClickListener(onClick);
		return t;
	}

	static void stylePillChip(Context ctx, TextView t, VTheme th, boolean on) {
		t.setTextColor(on ? th.onAccent : th.fg);
		t.setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
		GradientDrawable fill = new GradientDrawable();
		fill.setColor(on ? th.accent : th.surface);
		fill.setCornerRadius(dp(ctx, th.r(14)));
		if (!on) fill.setStroke(Math.max(1, dp(ctx, 1)), th.border);
		GradientDrawable mask = new GradientDrawable();
		mask.setColor(0xFFFFFFFF);
		mask.setCornerRadius(dp(ctx, th.r(14)));
		t.setBackground(new RippleDrawable(ColorStateList.valueOf(th.ripple), fill, mask));
	}
}
