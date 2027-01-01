package com.pockide.environment;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.divider.MaterialDivider;

/**
 * Shared Material 3 XML bottom sheet for Pocket IDE: rounded top container, drag handle,
 * MaterialDivider, header, scrolling body, option/action XML rows with 48dp touch targets,
 * and MaterialButton footer bar.
 */
final class Sheet {
	/** Button handler: return true to close the sheet, false to keep it open (for example when a field is empty). */
	interface Go {
		boolean run();
	}

	private final Activity act;
	private final VTheme th;
	private final Dialog dialog;
	private final SheetPanel panel;
	private final LayoutInflater inflater;
	private final FrameLayout grab;
	private final LinearLayout head, body, foot;
	private final ScrollView scroll;
	private final MaterialButton negBtn, posBtn;
	private EditText focus;
	private View positive;
	private LinearLayout tileRow;
	private int tileCount;
	private Runnable onClose;
	private boolean hasFoot;

	Sheet(Activity act, VTheme th) {
		this.act = act;
		this.th = th;
		this.inflater = M3Ui.inflater(act);
		dialog = new Dialog(act, th.light ? android.R.style.Theme_DeviceDefault_Light_Dialog_NoActionBar : android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);

		float r = dp(24);
		GradientDrawable bg = new GradientDrawable();
		bg.setColor(th.bar);
		bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
		bg.setStroke(Math.max(1, dp(1)), th.border);

		panel = new SheetPanel(act);
		panel.setOrientation(LinearLayout.VERTICAL);
		panel.setBackground(bg);

		inflater.inflate(R.layout.sheet_bottom_m3, panel, true);
		grab = panel.findViewById(R.id.sheet_grab);
		View handle = panel.findViewById(R.id.sheet_handle);
		handle.setBackground(shape(VTheme.blend(th.bar, th.fg, 0.24f), dp(3), 0));
		grab.setOnTouchListener(new DragClose());

		MaterialDivider topDiv = panel.findViewById(R.id.sheet_top_divider);
		M3Ui.styleDivider(topDiv, th);

		head = panel.findViewById(R.id.sheet_head);
		scroll = panel.findViewById(R.id.sheet_scroll);
		body = panel.findViewById(R.id.sheet_body);
		foot = panel.findViewById(R.id.sheet_foot);
		negBtn = panel.findViewById(R.id.sheet_btn_negative);
		posBtn = panel.findViewById(R.id.sheet_btn_positive);

		dialog.setContentView(panel);
		dialog.setCanceledOnTouchOutside(true);
		Window w = dialog.getWindow();
		if (w != null) {
			w.setBackgroundDrawable(new ColorDrawable(0));
			int maxW = Math.min(act.getResources().getDisplayMetrics().widthPixels, dp(580));
			w.setLayout(maxW, WindowManager.LayoutParams.WRAP_CONTENT);
			w.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
			w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
			w.setDimAmount(0.62f);
			w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
			w.getAttributes().windowAnimations = android.R.style.Animation_InputMethod;
		}
		dialog.setOnDismissListener(d -> {
			if (onClose != null) onClose.run();
		});
	}

	// ------------------------------------------------------------------ helpers

	private int dp(int v) {
		return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f);
	}

	private static int alpha(int color, int a) {
		return (a << 24) | (color & 0x00FFFFFF);
	}

	private GradientDrawable shape(int fill, float radiusPx, int stroke) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(radiusPx);
		if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
		return g;
	}

	private RippleDrawable ripple(int fill, float radiusPx, int stroke) {
		GradientDrawable mask = new GradientDrawable();
		mask.setColor(0xFFFFFFFF);
		mask.setCornerRadius(radiusPx);
		return new RippleDrawable(ColorStateList.valueOf(th.ripple), fill == 0 && stroke == 0 ? null : shape(fill, radiusPx, stroke), mask);
	}

	private TextView text(String t, int sp, int color, boolean bold) {
		TextView v = new TextView(act);
		v.setText(t);
		v.setTextSize(sp);
		v.setTextColor(color);
		if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
		return v;
	}

	private ImageView icon(int kind, int sizeDp, int color) {
		ImageView v = new ImageView(act);
		v.setImageDrawable(new Ic(kind, color));
		v.setScaleType(ImageView.ScaleType.FIT_CENTER);
		v.setLayoutParams(new FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp), Gravity.CENTER));
		return v;
	}

	// ------------------------------------------------------------------ building

	Sheet title(String title, String sub) {
		TextView t = text(title, 20, th.fg, true);
		t.setSingleLine(true);
		t.setEllipsize(TextUtils.TruncateAt.END);
		head.addView(t);
		if (sub != null && sub.length() > 0) {
			TextView s = text(sub, 13, th.muted, false);
			s.setPadding(0, dp(3), 0, 0);
			head.addView(s);
		}
		return this;
	}

	/** The scrolling column; add your own views to it. */
	LinearLayout body() {
		return body;
	}

	Sheet add(View v) {
		endTiles();
		body.addView(v);
		return this;
	}

	Sheet add(View v, int topMarginDp) {
		endTiles();
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
		lp.topMargin = dp(topMarginDp);
		body.addView(v, lp);
		return this;
	}

	Sheet message(String msg) {
		TextView t = text(msg, 15, th.fg, false);
		t.setLineSpacing(0, 1.15f);
		t.setPadding(dp(6), dp(2), dp(6), dp(6));
		return add(t);
	}

	Sheet label(String t) {
		TextView v = text(t.toUpperCase(java.util.Locale.ROOT), 11, th.muted, true);
		v.setLetterSpacing(0.08f);
		v.setPadding(dp(6), dp(14), 0, dp(6));
		return add(v);
	}

	/** Styled one-line text field, not added anywhere yet (use it inside your own layout). */
	EditText input(String hint, String initial) {
		final EditText e = new EditText(act);
		e.setHint(hint);
		e.setHintTextColor(th.muted);
		e.setTextColor(th.fg);
		e.setTextSize(16);
		e.setSingleLine(true);
		e.setMinHeight(dp(48));
		e.setImeOptions(EditorInfo.IME_ACTION_NEXT);
		e.setBackground(shape(th.surface, dp(16), th.border));
		e.setPadding(dp(16), dp(12), dp(16), dp(12));
		if (initial != null) {
			e.setText(initial);
			e.setSelection(initial.length());
		}
		return e;
	}

	/** Styled one-line text field that gets focus and the keyboard when the sheet opens; Done presses the main button. */
	EditText field(String hint, String initial) {
		final EditText e = input(hint, initial);
		e.setImeOptions(EditorInfo.IME_ACTION_DONE);
		e.setOnEditorActionListener((v, id, ev) -> {
			if (positive != null) positive.performClick();
			return true;
		});
		focus = e;
		add(e, 4);
		return e;
	}

	/** Single-choice row (label, check mark when selected). Closes the sheet, then runs the action. */
	Sheet option(String label, boolean selected, final Runnable run) {
		endTiles();
		View r = inflater.inflate(R.layout.sheet_item_option_m3, body, false);
		r.setBackground(ripple(selected ? alpha(th.accent, 0x22) : 0, dp(16), 0));
		TextView t = r.findViewById(R.id.sheet_option_label);
		t.setText(label);
		t.setTextColor(selected ? th.accent : th.fg);
		t.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
		ImageView ck = r.findViewById(R.id.sheet_option_check);
		if (selected) {
			ck.setVisibility(View.VISIBLE);
			ck.setImageDrawable(new Ic(Ic.CHECK, th.accent));
		} else {
			ck.setVisibility(View.GONE);
		}
		r.setOnClickListener(v -> {
			dismiss();
			if (run != null) run.run();
		});
		body.addView(r);
		return this;
	}

	/** A tappable row: round icon, title, optional second line. The sheet closes first, then the action runs. */
	Sheet action(int iconKind, String label, String sub, boolean danger, final Runnable run) {
		endTiles();
		int col = danger ? th.error : th.accent;
		View r = inflater.inflate(R.layout.sheet_item_action_m3, body, false);
		r.setBackground(ripple(0, dp(18), 0));
		FrameLayout iconWrap = r.findViewById(R.id.sheet_action_icon_wrap);
		iconWrap.setBackground(shape(alpha(col, 0x22), dp(14), 0));
		ImageView iv = r.findViewById(R.id.sheet_action_icon);
		iv.setImageDrawable(new Ic(iconKind, col));
		iv.setContentDescription(label);
		TextView tvTitle = r.findViewById(R.id.sheet_action_title);
		tvTitle.setText(label);
		tvTitle.setTextColor(danger ? th.error : th.fg);
		TextView tvSub = r.findViewById(R.id.sheet_action_sub);
		if (sub != null && sub.length() > 0) {
			tvSub.setVisibility(View.VISIBLE);
			tvSub.setText(sub);
			tvSub.setTextColor(th.muted);
		} else {
			tvSub.setVisibility(View.GONE);
		}
		r.setOnClickListener(v -> {
			dismiss();
			if (run != null) run.run();
		});
		body.addView(r);
		return this;
	}

	/** Square-ish tile in a 3-column grid (icon on top, label below). {@code on} paints it as active. */
	Sheet tile(int iconKind, String label, boolean on, final Runnable run) {
		if (tileRow == null || tileCount % 3 == 0) {
			tileRow = new LinearLayout(act);
			LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
			rl.topMargin = dp(tileCount == 0 ? 2 : 8);
			body.addView(tileRow, rl);
		}
		LinearLayout t = new LinearLayout(act);
		t.setOrientation(LinearLayout.VERTICAL);
		t.setGravity(Gravity.CENTER);
		t.setMinimumHeight(dp(48));
		t.setPadding(dp(4), dp(14), dp(4), dp(12));
		int col = on ? th.accent : th.fg;
		t.setBackground(ripple(on ? alpha(th.accent, 0x26) : th.surface, dp(18), on ? alpha(th.accent, 0x66) : th.border));
		t.addView(icon(iconKind, 24, col));
		TextView l = text(label, 12, col, on);
		l.setGravity(Gravity.CENTER);
		l.setSingleLine(true);
		l.setEllipsize(TextUtils.TruncateAt.END);
		l.setPadding(0, dp(8), 0, 0);
		t.addView(l, new LinearLayout.LayoutParams(-1, -2));
		t.setOnClickListener(v -> {
			dismiss();
			if (run != null) run.run();
		});
		LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1f);
		if (tileCount % 3 != 0) tl.leftMargin = dp(8);
		tileRow.addView(t, tl);
		tileCount++;
		return this;
	}

	private void endTiles() {
		if (tileRow != null) {
			// pad the last row so the tiles keep their size
			while (tileCount % 3 != 0) {
				View sp = new View(act);
				LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, 1, 1f);
				tl.leftMargin = dp(8);
				tileRow.addView(sp, tl);
				tileCount++;
			}
			tileRow = null;
			tileCount = 0;
		}
	}

	Sheet divider() {
		endTiles();
		MaterialDivider div = new MaterialDivider(M3Ui.themedContext(act));
		M3Ui.styleDivider(div, th);
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(1));
		lp.setMargins(dp(8), dp(8), dp(8), dp(8));
		body.addView(div, lp);
		return this;
	}

	/** Cancel / confirm Material 3 button bar under the body. */
	Sheet buttons(String negative, String positiveLabel, boolean danger, final Go go) {
		hasFoot = true;
		foot.setVisibility(View.VISIBLE);
		if (negative != null) {
			negBtn.setVisibility(View.VISIBLE);
			negBtn.setText(negative);
			M3Ui.styleOutlinedButton(negBtn, th);
			negBtn.setOnClickListener(v -> dismiss());
		} else {
			negBtn.setVisibility(View.GONE);
		}
		posBtn.setText(positiveLabel);
		M3Ui.styleFilledButton(posBtn, th, danger);
		posBtn.setOnClickListener(v -> {
			if (go == null || go.run()) dismiss();
		});
		positive = posBtn;
		return this;
	}

	Sheet buttons(String negative, String positiveLabel, Go go) {
		return buttons(negative, positiveLabel, false, go);
	}

	/** Single "Close" style button. */
	Sheet done(String label) {
		return buttons(null, label, false, null);
	}

	Sheet onClose(Runnable r) {
		onClose = r;
		return this;
	}

	void show() {
		endTiles();
		if (!hasFoot) panel.setPadding(0, 0, 0, dp(14));
		try {
			dialog.show();
		} catch (Throwable t) {
			return;
		}
		if (focus != null) {
			final EditText f = focus;
			f.requestFocus();
			f.postDelayed(() -> {
				InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
				if (imm != null) imm.showSoftInput(f, 0);
			}, 150);
		}
	}

	void dismiss() {
		try {
			dialog.dismiss();
		} catch (Throwable ignored) {
		}
	}

	// ------------------------------------------------------------------ behaviour

	/** Measures header + footer first so the scroll body never pushes action buttons off small or landscape screens. */
	private final class SheetPanel extends LinearLayout {
		SheetPanel(Context c) {
			super(c);
		}

		@Override
		protected void onMeasure(int wSpec, int hSpec) {
			android.graphics.Rect vis = new android.graphics.Rect();
			getWindowVisibleDisplayFrame(vis);
			int dmH = getResources().getDisplayMetrics().heightPixels;
			int availH = vis.height() > dp(120) ? Math.min(vis.height(), dmH) : dmH;
			int maxPanelH = (int) (availH * 0.90f);
			if (MeasureSpec.getMode(hSpec) != MeasureSpec.UNSPECIFIED) {
				maxPanelH = Math.min(maxPanelH, MeasureSpec.getSize(hSpec));
			}

			int wMax = MeasureSpec.getMode(wSpec) == MeasureSpec.UNSPECIFIED
					? Math.min(getResources().getDisplayMetrics().widthPixels, dp(580))
					: MeasureSpec.getSize(wSpec);
			int childW = MeasureSpec.makeMeasureSpec(wMax, MeasureSpec.EXACTLY);
			int looseH = MeasureSpec.makeMeasureSpec(maxPanelH, MeasureSpec.AT_MOST);

			measureChildWithMargins(grab, childW, 0, looseH, 0);
			measureChildWithMargins(head, childW, 0, looseH, 0);
			int footH = 0;
			if (foot.getVisibility() != View.GONE) {
				measureChildWithMargins(foot, childW, 0, looseH, 0);
				footH = foot.getMeasuredHeight();
			}

			int chrome = grab.getMeasuredHeight() + head.getMeasuredHeight() + footH + getPaddingTop() + getPaddingBottom();
			int scrollMax = Math.max(dp(96), maxPanelH - chrome);
			measureChildWithMargins(scroll, childW, 0, MeasureSpec.makeMeasureSpec(scrollMax, MeasureSpec.AT_MOST), 0);

			int totalH = Math.min(maxPanelH, chrome + scroll.getMeasuredHeight());
			setMeasuredDimension(wMax, totalH);
		}
	}

	/** Drag the handle down to close the sheet. */
	private final class DragClose implements View.OnTouchListener {
		private float downY;

		@Override
		public boolean onTouch(View v, MotionEvent ev) {
			switch (ev.getActionMasked()) {
				case MotionEvent.ACTION_DOWN:
					downY = ev.getRawY();
					return true;
				case MotionEvent.ACTION_MOVE:
					panel.setTranslationY(Math.max(0, ev.getRawY() - downY));
					return true;
				case MotionEvent.ACTION_UP:
				case MotionEvent.ACTION_CANCEL:
					float dy = Math.max(0, ev.getRawY() - downY);
					if (dy > panel.getHeight() / 3f) {
						panel.animate().translationY(panel.getHeight()).setDuration(140).withEndAction(() -> dismiss()).start();
					} else {
						panel.animate().translationY(0).setDuration(140).start();
					}
					return true;
				default:
					return false;
			}
		}
	}
}
