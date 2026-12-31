package com.pockide.environment;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Layout;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;

/**
 * Compact right-edge Canvas minimap strip synced with CodeEditor.
 * Displays miniature code density lines, outline symbol ticks, diagnostic error marks,
 * and the current scroll viewport window; tap or drag to jump smoothly through the file.
 */
final class CodeMinimapView extends View {
	private final CodeEditor ed;
	private VTheme th;
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final ArrayList<Integer> symbolLines = new ArrayList<Integer>();
	private float[] densityCols = new float[0];
	private float[] indentCols = new float[0];
	private int cachedLen = -1;

	CodeMinimapView(Context ctx, CodeEditor editor, VTheme theme) {
		super(ctx);
		this.ed = editor;
		this.th = theme;
		setContentDescription("Code outline minimap");
	}

	void setTheme(VTheme theme) {
		this.th = theme;
		invalidate();
	}

	void refresh(Lang lang) {
		CharSequence text = ed.getText();
		String s = text == null ? "" : text.toString();
		if (s.length() == cachedLen && densityCols.length > 0) {
			invalidate();
			return;
		}
		cachedLen = s.length();
		String[] lines = s.split("\n", -1);
		int sampleCount = Math.min(lines.length, 240);
		densityCols = new float[sampleCount];
		indentCols = new float[sampleCount];
		for (int i = 0; i < sampleCount; i++) {
			int idx = lines.length <= 240 ? i : (i * lines.length) / sampleCount;
			String line = lines[idx];
			int ind = 0;
			while (ind < line.length() && (line.charAt(ind) == ' ' || line.charAt(ind) == '\t')) ind++;
			int trimLen = Math.max(0, line.length() - ind);
			indentCols[i] = Math.min(0.45f, ind / 40f);
			densityCols[i] = Math.min(0.95f - indentCols[i], trimLen / 72f);
		}
		symbolLines.clear();
		try {
			java.util.List<CodeOutline.Symbol> syms = CodeOutline.extract(s, lang);
			for (CodeOutline.Symbol sym : syms) {
				if (sym.depth <= 1) symbolLines.add(sym.line);
			}
		} catch (Exception ignored) {
		}
		invalidate();
	}

	@Override
	protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		int w = getWidth();
		int h = getHeight();
		if (w <= 0 || h <= 0) return;

		canvas.drawColor(VTheme.blend(th.bg, th.bar, 0.35f));
		paint.setColor(th.border);
		canvas.drawLine(0, 0, 0, h, paint);

		int totalLines = Math.max(1, ed.totalLineCount());

		// Miniature code density bands
		int n = densityCols.length;
		if (n > 0) {
			float step = (float) h / n;
			float barH = Math.max(1.2f, Math.min(3f, step * 0.65f));
			paint.setColor((th.fg & 0x00FFFFFF) | 0x30000000);
			float usableW = Math.max(4f, w - 6f);
			for (int i = 0; i < n; i++) {
				if (densityCols[i] <= 0.02f) continue;
				float y = i * step;
				float x0 = 3f + indentCols[i] * usableW;
				float x1 = Math.min(w - 2f, x0 + Math.max(2f, densityCols[i] * usableW));
				canvas.drawRect(x0, y, x1, y + barH, paint);
			}
		}

		// Outline symbols as accent ticks
		paint.setColor((th.accent & 0x00FFFFFF) | 0xAA000000);
		for (int sl : symbolLines) {
			float y = ((sl - 1f) / totalLines) * h;
			canvas.drawRect(2f, y, w - 2f, y + Math.max(2f, h * 0.008f), paint);
		}

		// Error / warning ticks
		for (Diag.Issue is : ed.currentIssues()) {
			float y = ((is.line - 1f) / totalLines) * h;
			paint.setColor(is.isWarning() ? 0xFFE5C07B : th.error);
			canvas.drawRect(w * 0.55f, y, w - 1f, y + Math.max(3f, h * 0.012f), paint);
		}

		// Current viewport slider window
		Layout lay = ed.getLayout();
		if (lay != null) {
			int contentH = Math.max(1, lay.getHeight() + ed.getTotalPaddingTop() + ed.getTotalPaddingBottom());
			int viewH = Math.max(1, ed.getHeight());
			float topFrac = Math.max(0f, Math.min(1f, (float) ed.getScrollY() / contentH));
			float winFrac = Math.max(0.08f, Math.min(1f, (float) viewH / contentH));
			float vt = topFrac * h;
			float vb = Math.min(h, vt + winFrac * h);
			paint.setColor((th.accent & 0x00FFFFFF) | 0x26000000);
			canvas.drawRect(0, vt, w, vb, paint);
			paint.setColor(th.accent);
			canvas.drawRect(0, vt, 2.5f, vb, paint);
		}
	}

	@Override
	public boolean onTouchEvent(MotionEvent event) {
		int a = event.getActionMasked();
		if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
			float frac = getHeight() <= 0 ? 0f : event.getY() / getHeight();
			ed.scrollToFraction(frac);
			invalidate();
			return true;
		}
		return super.onTouchEvent(event);
	}
}
