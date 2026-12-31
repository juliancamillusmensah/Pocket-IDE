package com.pockide.environment;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

/** Liquid Glass bottom sheet displaying the active file's Code Outline with live search, filters, and jump-to-line. */
final class OutlineSheetUi {
	interface JumpListener {
		void onJump(int line1Based);
	}

	private static final int KIND_ALL = -1;
	private static final int GREEN = 0xFF2EBD59;
	private static final int INFO = 0xFF60A5FA;

	private final Activity act;
	private final VTheme th;
	private final String fileName;
	private final List<CodeOutline.Symbol> symbols;
	private final JumpListener listener;

	private Sheet sheet;
	private LinearLayout listBox;
	private TextView countTxt;
	private TextView[] filterChips;
	private int kindFilter = KIND_ALL;
	private String query = "";

	private OutlineSheetUi(Activity act, VTheme th, String fileName, List<CodeOutline.Symbol> symbols, JumpListener listener) {
		this.act = act;
		this.th = th;
		this.fileName = fileName;
		this.symbols = symbols;
		this.listener = listener;
	}

	static void show(Activity act, VTheme th, String fileName, String text, Lang lang, JumpListener listener) {
		List<CodeOutline.Symbol> syms = CodeOutline.extract(text, lang);
		new OutlineSheetUi(act, th, fileName, syms, listener).open();
	}

	private int dp(int v) {
		return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f);
	}

	private static int alpha(int c, int a) {
		return (a << 24) | (c & 0x00FFFFFF);
	}

	private GradientDrawable box(int fill, int radDp, int stroke) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(dp(th.r(radDp)));
		if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
		return g;
	}

	private TextView tv(String t, int sp, int color, boolean bold) {
		TextView v = new TextView(act);
		v.setText(t);
		v.setTextSize(sp);
		v.setTextColor(color);
		if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
		return v;
	}

	private TextView chip(String label, boolean on, View.OnClickListener l) {
		TextView t = tv(label, 12, on ? th.onAccent : th.fg, on);
		t.setPadding(dp(11), dp(6), dp(11), dp(6));
		t.setBackground(box(on ? th.accent : th.surface, 10, on ? 0 : th.border));
		t.setOnClickListener(l);
		return t;
	}

	private void open() {
		sheet = new Sheet(act, th).title("Code Outline", fileName + " · tap any symbol to jump");

		EditText search = new EditText(act);
		search.setHint("Filter classes, functions, fields…");
		search.setHintTextColor(th.muted);
		search.setTextColor(th.fg);
		search.setTextSize(13);
		search.setSingleLine(true);
		search.setBackground(box(th.surface, 12, th.border));
		search.setPadding(dp(12), dp(9), dp(12), dp(9));
		search.addTextChangedListener(new TextWatcher() {
			public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
			public void onTextChanged(CharSequence s, int a, int b, int c) {
				query = s.toString().trim().toLowerCase(Locale.ROOT);
				render();
			}
			public void afterTextChanged(Editable e) {}
		});
		sheet.add(search, 2);

		HorizontalScrollView hsv = new HorizontalScrollView(act);
		hsv.setHorizontalScrollBarEnabled(false);
		LinearLayout row = new LinearLayout(act);
		row.setGravity(Gravity.CENTER_VERTICAL);
		int[] kinds = {KIND_ALL, CodeOutline.KIND_TYPE, CodeOutline.KIND_FUNC, CodeOutline.KIND_FIELD};
		String[] labels = {"All", "Types", "Functions", "Fields / IDs"};
		filterChips = new TextView[kinds.length];
		for (int i = 0; i < kinds.length; i++) {
			final int k = kinds[i];
			TextView c = chip(labels[i], kindFilter == k, v -> {
				kindFilter = k;
				styleChips(kinds);
				render();
			});
			filterChips[i] = c;
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(6);
			row.addView(c, lp);
		}
		hsv.addView(row);
		sheet.add(hsv, 8);

		countTxt = tv("", 11, th.muted, false);
		countTxt.setPadding(dp(2), dp(8), dp(2), dp(4));
		sheet.add(countTxt, 0);

		listBox = new LinearLayout(act);
		listBox.setOrientation(LinearLayout.VERTICAL);
		sheet.add(listBox, 2);

		render();
		sheet.done("Close").show();
	}

	private void styleChips(int[] kinds) {
		for (int i = 0; i < filterChips.length; i++) {
			boolean on = kindFilter == kinds[i];
			filterChips[i].setTextColor(on ? th.onAccent : th.fg);
			filterChips[i].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
			filterChips[i].setBackground(box(on ? th.accent : th.surface, 10, on ? 0 : th.border));
		}
	}

	private void render() {
		listBox.removeAllViews();
		int shown = 0;
		for (final CodeOutline.Symbol s : symbols) {
			if (kindFilter != KIND_ALL && s.kind != kindFilter) continue;
			if (query.length() > 0) {
				String hay = (s.name + " " + s.detail).toLowerCase(Locale.ROOT);
				if (!hay.contains(query)) continue;
			}
			shown++;
			LinearLayout row = new LinearLayout(act);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setPadding(dp(10 + Math.min(3, s.depth) * 12), dp(9), dp(12), dp(9));
			row.setBackground(box(th.surface, 12, th.border));

			int color = s.kind == CodeOutline.KIND_TYPE ? th.accent : s.kind == CodeOutline.KIND_FUNC ? GREEN : INFO;
			TextView b = tv(s.badge(), 11, color, true);
			b.setGravity(Gravity.CENTER);
			b.setBackground(box(alpha(color, 0x24), 6, 0));
			row.addView(b, new LinearLayout.LayoutParams(dp(22), dp(22)));

			LinearLayout mid = new LinearLayout(act);
			mid.setOrientation(LinearLayout.VERTICAL);
			mid.setPadding(dp(10), 0, dp(8), 0);
			TextView name = tv(s.name, 13, th.fg, s.kind == CodeOutline.KIND_TYPE);
			name.setTypeface(Typeface.MONOSPACE, s.kind == CodeOutline.KIND_TYPE ? Typeface.BOLD : Typeface.NORMAL);
			name.setSingleLine(true);
			name.setEllipsize(TextUtils.TruncateAt.END);
			mid.addView(name);
			if (s.detail.length() > 0) {
				mid.addView(tv(s.detail, 11, th.muted, false));
			}
			row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

			TextView ln = tv("L" + s.line, 11, th.muted, false);
			ln.setTypeface(Typeface.MONOSPACE);
			row.addView(ln);

			row.setOnClickListener(v -> {
				sheet.dismiss();
				if (listener != null) listener.onJump(s.line);
			});

			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
			lp.bottomMargin = dp(6);
			listBox.addView(row, lp);
		}
		countTxt.setText(shown + " symbol" + (shown == 1 ? "" : "s"));
		if (shown == 0) {
			TextView empty = tv("No matching symbols found in this file.", 13, th.muted, false);
			empty.setPadding(dp(8), dp(14), dp(8), dp(14));
			listBox.addView(empty);
		}
	}
}
