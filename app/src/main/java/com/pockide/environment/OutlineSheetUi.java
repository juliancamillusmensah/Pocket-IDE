package com.pockide.environment;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.divider.MaterialDivider;

import java.util.List;
import java.util.Locale;

/** Material 3 XML bottom sheet displaying the active file's Code Outline with live search, filters, and jump-to-line. */
final class OutlineSheetUi {
	interface JumpListener {
		void onJump(int line1Based);
	}

	private static final int KIND_ALL = -1;
	private static final int GREEN = 0xFF2EBD59;
	private static final int INFO = 0xFF60A5FA;

	private final Activity act;
	private final Context m3Ctx;
	private final VTheme th;
	private final String fileName;
	private final List<CodeOutline.Symbol> symbols;
	private final JumpListener listener;

	private Sheet sheet;
	private LinearLayout listBox;
	private TextView countTxt;
	private Chip[] filterChips;
	private int kindFilter = KIND_ALL;
	private String query = "";

	private OutlineSheetUi(Activity act, VTheme th, String fileName, List<CodeOutline.Symbol> symbols, JumpListener listener) {
		this.act = act;
		this.m3Ctx = M3Ui.themedContext(act);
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
		return M3Ui.dp(act, v);
	}

	private TextView tv(String t, int sp, int color, boolean bold) {
		TextView v = new TextView(m3Ctx);
		v.setText(t);
		v.setTextSize(sp);
		v.setTextColor(color);
		if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
		return v;
	}

	private void open() {
		sheet = new Sheet(act, th).title("Code Outline", fileName + " · tap any symbol to jump");
		View root = M3Ui.inflate(act, R.layout.sheet_outline_m3, null, false);

		EditText search = root.findViewById(R.id.outline_search_in);
		LinearLayout chipsRow = root.findViewById(R.id.outline_chips_row);
		MaterialDivider div = root.findViewById(R.id.outline_divider);
		countTxt = root.findViewById(R.id.outline_count_tv);
		listBox = root.findViewById(R.id.outline_list_box);

		M3Ui.styleInput(m3Ctx, search, th, 12);
		M3Ui.styleDivider(div, th);
		countTxt.setTextColor(th.muted);

		search.addTextChangedListener(new TextWatcher() {
			public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
			public void onTextChanged(CharSequence s, int a, int b, int c) {
				query = s.toString().trim().toLowerCase(Locale.ROOT);
				render();
			}
			public void afterTextChanged(Editable e) {}
		});

		int[] kinds = {KIND_ALL, CodeOutline.KIND_TYPE, CodeOutline.KIND_FUNC, CodeOutline.KIND_FIELD};
		String[] labels = {"All", "Types", "Functions", "Fields / IDs"};
		filterChips = new Chip[kinds.length];
		for (int i = 0; i < kinds.length; i++) {
			final int k = kinds[i];
			Chip c = M3Ui.makeChip(act, th, labels[i], kindFilter == k, v -> {
				kindFilter = k;
				styleChips(kinds);
				render();
			});
			filterChips[i] = c;
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(6);
			chipsRow.addView(c, lp);
		}

		render();
		sheet.add(root, 4).done("Close").show();
	}

	private void styleChips(int[] kinds) {
		for (int i = 0; i < filterChips.length; i++) {
			M3Ui.styleChip(act, filterChips[i], th, kindFilter == kinds[i]);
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
			MaterialCardView cardView = new MaterialCardView(m3Ctx);
			M3Ui.styleCard(m3Ctx, cardView, th, 12, false);

			LinearLayout row = new LinearLayout(m3Ctx);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setMinimumHeight(dp(48));
			row.setPadding(dp(10 + Math.min(3, s.depth) * 12), dp(10), dp(12), dp(10));

			int color = s.kind == CodeOutline.KIND_TYPE ? th.accent : s.kind == CodeOutline.KIND_FUNC ? GREEN : INFO;
			TextView b = tv(s.badge(), 11, color, true);
			b.setGravity(Gravity.CENTER);
			android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
			bg.setColor(M3Ui.alpha(color, 0x24));
			bg.setCornerRadius(dp(6));
			b.setBackground(bg);
			row.addView(b, new LinearLayout.LayoutParams(dp(24), dp(24)));

			LinearLayout mid = new LinearLayout(m3Ctx);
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

			cardView.addView(row);
			cardView.setOnClickListener(v -> {
				sheet.dismiss();
				if (listener != null) listener.onJump(s.line);
			});

			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
			lp.bottomMargin = dp(6);
			listBox.addView(cardView, lp);
		}
		countTxt.setText(shown + " symbol" + (shown == 1 ? "" : "s"));
		if (shown == 0) {
			TextView empty = tv("No matching symbols found in this file.", 13, th.muted, false);
			empty.setPadding(dp(8), dp(14), dp(8), dp(14));
			listBox.addView(empty);
		}
	}
}
