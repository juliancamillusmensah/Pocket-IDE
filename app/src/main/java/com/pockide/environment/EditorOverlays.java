package com.pockide.environment;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * Floating inline editor overlays inside the Liquid Glass workspace:
 * 1. Inline autocomplete popup anchored right next to the cursor (auto-flips above when near the bottom).
 * 2. Parameter hint & quick documentation tooltip while typing inside a function call.
 * 3. Quick-fix lightbulb button on lines that contain a diagnostic issue.
 */
final class EditorOverlays {
	interface Host {
		void onAccept(Complete.Item item, int prefixLen);

		void onQuickFix(Diag.Issue issue);

		void onShowProblems();

		default void onQuickFixMenu(Diag.Issue issue) {
			if (issue != null && issue.hasFix()) onQuickFix(issue);
			else onShowProblems();
		}
	}

	private final Context ctx;
	private final VTheme th;
	private final FrameLayout parent;
	private final Host host;

	private final LinearLayout acPopup;
	private final ScrollView acScroll;
	private final LinearLayout acList;

	private final LinearLayout hintPill;
	private final TextView hintSig;
	private final TextView hintDoc;

	private final TextView bulbBtn;

	private int curPrefix;
	private Diag.Issue curIssue;

	EditorOverlays(Context ctx, VTheme th, FrameLayout parent, Host host) {
		this.ctx = ctx;
		this.th = th;
		this.parent = parent;
		this.host = host;

		// 1. Floating autocomplete popup (Obsidian Precision)
		acPopup = new LinearLayout(ctx);
		acPopup.setOrientation(LinearLayout.VERTICAL);
		GradientDrawable acBg = new GradientDrawable();
		acBg.setColor(th.surface);
		acBg.setCornerRadius(dp(12));
		acBg.setStroke(Math.max(1, dp(1)), th.border);
		acPopup.setBackground(acBg);
		if (Build.VERSION.SDK_INT >= 21) acPopup.setElevation(dp(12));
		acPopup.setVisibility(View.GONE);

		acScroll = new ScrollView(ctx);
		acScroll.setVerticalScrollBarEnabled(false);
		acList = new LinearLayout(ctx);
		acList.setOrientation(LinearLayout.VERTICAL);
		acList.setPadding(dp(4), dp(4), dp(4), dp(4));
		acScroll.addView(acList);
		acPopup.addView(acScroll, new LinearLayout.LayoutParams(-1, -2));

		FrameLayout.LayoutParams acLp = new FrameLayout.LayoutParams(dp(250), -2);
		parent.addView(acPopup, acLp);

		// 2. Parameter hint & quick doc pill
		hintPill = new LinearLayout(ctx);
		hintPill.setOrientation(LinearLayout.VERTICAL);
		hintPill.setPadding(dp(12), dp(7), dp(12), dp(7));
		GradientDrawable hpBg = new GradientDrawable();
		hpBg.setColor(VTheme.blend(th.surface, th.accent, 0.14f));
		hpBg.setCornerRadius(dp(10));
		hpBg.setStroke(Math.max(1, dp(1)), alpha(th.accent, 0x66));
		hintPill.setBackground(hpBg);
		if (Build.VERSION.SDK_INT >= 21) hintPill.setElevation(dp(9));
		hintPill.setVisibility(View.GONE);

		hintSig = new TextView(ctx);
		hintSig.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
		hintSig.setTextSize(11.5f);
		hintSig.setTextColor(th.fg);
		hintSig.setSingleLine(true);
		hintSig.setEllipsize(TextUtils.TruncateAt.END);
		hintPill.addView(hintSig);

		hintDoc = new TextView(ctx);
		hintDoc.setTextSize(10.5f);
		hintDoc.setTextColor(th.muted);
		hintDoc.setSingleLine(true);
		hintDoc.setEllipsize(TextUtils.TruncateAt.END);
		hintPill.addView(hintDoc);

		FrameLayout.LayoutParams hpLp = new FrameLayout.LayoutParams(-2, -2);
		hpLp.gravity = Gravity.TOP | Gravity.START;
		parent.addView(hintPill, hpLp);

		// 3. Quick-fix lightbulb button on diagnostic lines
		bulbBtn = new TextView(ctx);
		bulbBtn.setTextSize(12.5f);
		bulbBtn.setTypeface(Typeface.DEFAULT_BOLD);
		bulbBtn.setTextColor(0xFF0E1014);
		bulbBtn.setGravity(Gravity.CENTER);
		bulbBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
		bulbBtn.setMinWidth(dp(48));
		bulbBtn.setMinHeight(dp(48));
		bulbBtn.setContentDescription("Quick-fix actions");
		if (Build.VERSION.SDK_INT >= 21) bulbBtn.setElevation(dp(8));
		bulbBtn.setVisibility(View.GONE);
		bulbBtn.setOnClickListener(v -> {
			if (curIssue != null) {
				host.onQuickFixMenu(curIssue);
			} else {
				host.onShowProblems();
			}
		});
		FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(-2, -2);
		bLp.gravity = Gravity.TOP | Gravity.END;
		parent.addView(bulbBtn, bLp);
	}

	void hideAll() {
		acPopup.setVisibility(View.GONE);
		hintPill.setVisibility(View.GONE);
		bulbBtn.setVisibility(View.GONE);
	}

	void hideAutocomplete() {
		acPopup.setVisibility(View.GONE);
	}

	void updateAutocomplete(ArrayList<Complete.Item> items, int prefixLen, int[] caretRect) {
		curPrefix = prefixLen;
		acList.removeAllViews();
		if (items == null || items.isEmpty() || caretRect == null || parent.getWidth() <= 0 || parent.getHeight() <= 0) {
			acPopup.setVisibility(View.GONE);
			return;
		}
		int maxShow = Math.min(items.size(), 6);
		for (int i = 0; i < maxShow; i++) {
			final Complete.Item it = items.get(i);
			LinearLayout row = new LinearLayout(ctx);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setPadding(dp(10), dp(8), dp(10), dp(8));
			row.setMinimumHeight(dp(40));
			GradientDrawable mask = new GradientDrawable();
			mask.setColor(0xFFFFFFFF);
			mask.setCornerRadius(dp(10));
			row.setBackground(new RippleDrawable(ColorStateList.valueOf(th.ripple), null, mask));

			String icon = it.kind == Complete.SNIPPET ? "▣"
					: it.kind == Complete.CLASS ? "◈"
					: it.kind == Complete.MEMBER ? "•"
					: it.kind == Complete.SYMBOL ? "✦"
					: it.kind == Complete.KEYWORD ? "◆" : "·";
			TextView ic = new TextView(ctx);
			ic.setText(icon);
			ic.setTextColor((it.kind == Complete.SNIPPET || it.kind == Complete.CLASS || it.kind == Complete.MEMBER) ? th.accent : th.muted);
			ic.setTextSize(13);
			ic.setGravity(Gravity.CENTER);
			row.addView(ic, new LinearLayout.LayoutParams(dp(20), -2));

			TextView lab = new TextView(ctx);
			lab.setText(it.label);
			lab.setTypeface(Typeface.MONOSPACE, (it.kind == Complete.SNIPPET || it.kind == Complete.CLASS || it.kind == Complete.MEMBER) ? Typeface.BOLD : Typeface.NORMAL);
			lab.setTextSize(12.5f);
			lab.setTextColor(th.fg);
			lab.setSingleLine(true);
			lab.setEllipsize(TextUtils.TruncateAt.END);
			LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, -2, 1f);
			llp.leftMargin = dp(4);
			row.addView(lab, llp);

			String kindTag = it.detail.length() > 0 ? shortText(it.detail)
					: it.kind == Complete.SNIPPET ? "snip"
					: it.kind == Complete.MEMBER ? "mem"
					: it.kind == Complete.CLASS ? "cls"
					: it.kind == Complete.KEYWORD ? "kw" : "";
			if (kindTag.length() > 0) {
				TextView det = new TextView(ctx);
				det.setText(kindTag);
				det.setTextSize(10.5f);
				det.setTextColor(th.muted);
				det.setPadding(dp(8), 0, 0, 0);
				row.addView(det);
			}

			row.setOnClickListener(v -> host.onAccept(it, curPrefix));
			acList.addView(row, new LinearLayout.LayoutParams(-1, -2));
		}

		int popupW = Math.min(dp(260), parent.getWidth() - dp(16));
		int estH = Math.min(dp(220), maxShow * dp(41) + dp(10));
		int x = Math.max(dp(8), Math.min(caretRect[0], parent.getWidth() - popupW - dp(8)));
		int belowY = caretRect[2] + dp(4);
		int y = (belowY + estH <= parent.getHeight() - dp(8)) ? belowY : Math.max(dp(8), caretRect[1] - estH - dp(4));

		FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) acPopup.getLayoutParams();
		lp.width = popupW;
		lp.leftMargin = x;
		lp.topMargin = y;
		acPopup.setLayoutParams(lp);
		acPopup.setVisibility(View.VISIBLE);
		acScroll.scrollTo(0, 0);
	}

	void updateHint(Complete.ParamHint hint, int[] caretRect) {
		if (hint == null || caretRect == null || parent.getWidth() <= 0) {
			hintPill.setVisibility(View.GONE);
			return;
		}
		hintSig.setText(formatHighlightedSignature(hint.signature, hint.activeParamIndex));
		hintDoc.setText(hint.doc);
		hintDoc.setVisibility(hint.doc.length() > 0 ? View.VISIBLE : View.GONE);

		int maxW = Math.max(dp(140), parent.getWidth() - dp(24));
		int estH = dp(hint.doc.length() > 0 ? 46 : 30);
		int x = Math.max(dp(8), Math.min(caretRect[0], parent.getWidth() - Math.min(maxW, dp(290)) - dp(8)));
		int y = caretRect[1] - estH - dp(6);
		if (y < dp(6)) y = Math.min(parent.getHeight() - estH - dp(6), caretRect[2] + dp(6));

		FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) hintPill.getLayoutParams();
		lp.leftMargin = x;
		lp.topMargin = y;
		hintPill.setLayoutParams(lp);
		hintPill.setVisibility(View.VISIBLE);
	}

	private CharSequence formatHighlightedSignature(String sig, int activeParamIndex) {
		if (sig == null) return "";
		int open = sig.indexOf('(');
		int close = sig.lastIndexOf(')');
		if (open < 0 || close <= open + 1) return sig;
		android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(sig);
		int param = 0;
		int depth = 0;
		int segStart = open + 1;
		for (int i = open + 1; i <= close; i++) {
			char c = sig.charAt(i);
			if (i < close && (c == '<' || c == '(' || c == '[')) depth++;
			else if (i < close && (c == '>' || c == ')' || c == ']')) depth = Math.max(0, depth - 1);
			if (i == close || (c == ',' && depth == 0)) {
				if (param == activeParamIndex) {
					int s = segStart;
					while (s < i && Character.isWhitespace(sig.charAt(s))) s++;
					if (s < i) {
						sb.setSpan(new android.text.style.ForegroundColorSpan(th.accent), s, i, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
						sb.setSpan(new android.text.style.UnderlineSpan(), s, i, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
					}
					break;
				}
				param++;
				segStart = i + 1;
			}
		}
		return sb;
	}

	void updateQuickFix(Diag.Issue issue, int[] caretRect) {
		curIssue = issue;
		if (issue == null || caretRect == null || parent.getHeight() <= 0) {
			bulbBtn.setVisibility(View.GONE);
			return;
		}
		boolean fixable = issue.hasFix();
		bulbBtn.setText(fixable ? "✦ " + shortFix(issue.fixLabel) + " ▾" : (issue.isWarning() ? "▲ Warning ▾" : "● Error ▾"));
		GradientDrawable bg = new GradientDrawable();
		bg.setColor(th.surface);
		int edge = fixable ? th.warn : (issue.isWarning() ? th.warn : th.error);
		bg.setStroke(Math.max(1, dp(1)), alpha(edge, 0xAA));
		bg.setCornerRadius(dp(10));
		bulbBtn.setBackground(bg);
		bulbBtn.setTextColor(edge);

		int y = Math.max(dp(6), Math.min(caretRect[1] - dp(4), parent.getHeight() - dp(44)));
		FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) bulbBtn.getLayoutParams();
		lp.topMargin = y;
		lp.rightMargin = dp(10);
		bulbBtn.setLayoutParams(lp);
		bulbBtn.setVisibility(View.VISIBLE);
	}

	private static String shortText(String s) {
		int dot = s.lastIndexOf('.');
		if (dot >= 0 && dot + 1 < s.length()) s = s.substring(dot + 1);
		return s.length() > 14 ? s.substring(0, 13) + "…" : s;
	}

	private static String shortFix(String s) {
		if (s == null) return "Fix";
		return s.length() > 18 ? s.substring(0, 17) + "…" : s;
	}

	private int dp(int v) {
		return (int) (v * ctx.getResources().getDisplayMetrics().density + 0.5f);
	}

	private static int alpha(int c, int a) {
		return (a << 24) | (c & 0x00FFFFFF);
	}
}
