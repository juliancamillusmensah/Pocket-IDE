package com.pockide.environment;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Animated miniature visual preview card for the New Project sheet.
 * Renders a smooth live mockup (phone, browser, or terminal) tailored to the selected template,
 * updating immediately as the user switches templates, enters a name, or picks an app icon.
 */
final class ProjectPreviewView extends View {
	private final VTheme th;
	private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final RectF rf = new RectF();
	private final Path clipPath = new Path();
	private ValueAnimator anim;
	private float phase = 0f;
	private int templateIdx = Templates.DEFAULT_ANDROID;
	private String projectName = "MyApp";
	private Bitmap iconBmp;
	private int iconRound = 22;

	ProjectPreviewView(Context ctx, VTheme th) {
		super(ctx);
		this.th = th;
		setContentDescription("Animated template preview");
	}

	void setTemplate(int index) {
		this.templateIdx = Math.max(0, Math.min(index, Templates.NAMES.length - 1));
		invalidate();
	}

	void setProjectName(String raw) {
		String clean = raw == null ? "" : raw.trim();
		this.projectName = clean.length() == 0 ? defaultNameFor(templateIdx) : clean;
		if (this.projectName.length() > 18) this.projectName = this.projectName.substring(0, 17) + "…";
		invalidate();
	}

	void setIcon(Bitmap bmp, int rounding) {
		this.iconBmp = bmp;
		this.iconRound = rounding;
		invalidate();
	}

	private static String defaultNameFor(int idx) {
		if (idx == 12) return "ComposeApp";
		if (idx == 14) return "MusicPlayer";
		if (idx == 15) return "CalendarApp";
		if (idx == 16) return "NotesApp";
		if (idx == 17) return "MiniCompiler";
		if (idx == 18) return "Calculator";
		if (idx == 7) return "NavApp";
		if (idx == 8) return "ListApp";
		if (idx == 9) return "ApiClient";
		if (idx == 0 || idx == 1) return "MyWebsite";
		if (idx == 4) return "script.py";
		if (idx == 3) return "Main.kt";
		if (idx == 2) return "Main.java";
		return "MyApp";
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		startLoop();
	}

	@Override
	protected void onDetachedFromWindow() {
		stopLoop();
		super.onDetachedFromWindow();
	}

	@Override
	protected void onVisibilityChanged(View changedView, int visibility) {
		super.onVisibilityChanged(changedView, visibility);
		if (visibility == VISIBLE && isAttachedToWindow()) startLoop();
		else stopLoop();
	}

	private void startLoop() {
		if (anim != null) return;
		anim = ValueAnimator.ofFloat(0f, 1f);
		anim.setDuration(4200L);
		anim.setRepeatCount(ValueAnimator.INFINITE);
		anim.setInterpolator(new LinearInterpolator());
		anim.addUpdateListener(a -> {
			phase = (float) a.getAnimatedValue();
			invalidate();
		});
		anim.start();
	}

	private void stopLoop() {
		if (anim != null) {
			anim.cancel();
			anim = null;
		}
	}

	private float dp(float v) {
		return v * getResources().getDisplayMetrics().density;
	}

	private int alpha(int color, int a) {
		return (color & 0x00FFFFFF) | ((a & 0xFF) << 24);
	}

	@Override
	protected void onDraw(Canvas c) {
		super.onDraw(c);
		float w = getWidth();
		float h = getHeight();
		if (w <= 0 || h <= 0) return;

		float rad = dp(18);
		clipPath.reset();
		rf.set(0, 0, w, h);
		clipPath.addRoundRect(rf, rad, rad, Path.Direction.CW);
		c.save();
		c.clipPath(clipPath);

		// Ambient Liquid Glass background gradient
		int topCol = VTheme.blend(th.surface, th.accent, 0.14f);
		int botCol = VTheme.blend(th.bg, th.surface, 0.55f);
		p.setStyle(Paint.Style.FILL);
		p.setShader(new LinearGradient(0, 0, w, h, topCol, botCol, Shader.TileMode.CLAMP));
		c.drawRect(0, 0, w, h, p);
		p.setShader(null);

		// Subtle drifting glow orb
		float orbX = w * (0.25f + 0.5f * (0.5f + 0.5f * (float) Math.sin(phase * Math.PI * 2)));
		float orbY = h * (0.35f + 0.18f * (float) Math.cos(phase * Math.PI * 2));
		p.setColor(alpha(th.accent, 28));
		c.drawCircle(orbX, orbY, h * 0.65f, p);

		// Left side info text & live preview badge
		float leftX = dp(16);
		float badgeW = dp(92);
		float badgeH = dp(22);
		rf.set(leftX, dp(14), leftX + badgeW, dp(14) + badgeH);
		p.setColor(alpha(th.accent, 42));
		c.drawRoundRect(rf, dp(11), dp(11), p);

		float pulse = 0.5f + 0.5f * (float) Math.sin(phase * Math.PI * 4);
		p.setColor(alpha(th.accent, (int) (140 + 115 * pulse)));
		c.drawCircle(leftX + dp(12), dp(14) + badgeH / 2f, dp(3.5f + 0.9f * pulse), p);

		p.setColor(th.accent);
		p.setTextSize(dp(10.5f));
		p.setTypeface(Typeface.DEFAULT_BOLD);
		c.drawText("LIVE PREVIEW", leftX + dp(21), dp(14) + badgeH / 2f + dp(3.6f), p);

		// Template title & tagline
		String title = Templates.NAMES[templateIdx];
		p.setColor(th.fg);
		p.setTextSize(dp(16f));
		p.setTypeface(Typeface.DEFAULT_BOLD);
		float maxTextW = Math.max(dp(100), w * 0.54f - leftX);
		c.drawText(ellipsize(title, maxTextW, p), leftX, dp(62), p);

		String badge = Templates.badgeOf(templateIdx);
		p.setColor(th.muted);
		p.setTextSize(dp(11.5f));
		p.setTypeface(Typeface.DEFAULT);
		c.drawText(ellipsize(badge, maxTextW, p), leftX, dp(81), p);

		// App icon preview pill if Android template
		if (Templates.isAndroid(templateIdx)) {
			float iy = dp(94);
			float isz = dp(26);
			rf.set(leftX, iy, leftX + isz, iy + isz);
			if (iconBmp != null) {
				Bitmap rendered = AndroidProject.renderIcon(iconBmp, 96, iconRound);
				c.drawBitmap(rendered, null, rf, p);
			} else {
				p.setColor(alpha(th.accent, 52));
				c.drawRoundRect(rf, dp(8), dp(8), p);
				p.setColor(th.accent);
				p.setTextSize(dp(12));
				p.setTypeface(Typeface.DEFAULT_BOLD);
				String ch = projectName.length() > 0 ? projectName.substring(0, 1).toUpperCase() : "A";
				float cw = p.measureText(ch);
				c.drawText(ch, leftX + (isz - cw) / 2f, iy + isz / 2f + dp(4.2f), p);
			}
			p.setColor(alpha(th.fg, 200));
			p.setTextSize(dp(11));
			p.setTypeface(Typeface.DEFAULT_BOLD);
			c.drawText(ellipsize(projectName, maxTextW - isz - dp(8), p), leftX + isz + dp(8), iy + isz / 2f + dp(3.8f), p);
		} else {
			String fileHint = templateIdx == 0 ? "index.html · style.css" : templateIdx == 1 ? "todo.html · storage" : defaultNameFor(templateIdx);
			p.setColor(alpha(th.fg, 185));
			p.setTextSize(dp(11));
			p.setTypeface(Typeface.MONOSPACE);
			c.drawText(ellipsize(fileHint, maxTextW, p), leftX, dp(109), p);
		}

		// Right side animated mockup
		float mockRight = w - dp(14);
		float mockW = Math.min(dp(128), w * 0.39f);
		float mockLeft = mockRight - mockW;
		if (Templates.isAndroid(templateIdx)) {
			drawPhoneMock(c, mockLeft, dp(12), mockRight, h - dp(10));
		} else if (Templates.categoryOf(templateIdx) == Templates.CAT_WEB) {
			drawBrowserMock(c, mockLeft - dp(12), dp(18), mockRight, h - dp(16));
		} else {
			drawTerminalMock(c, mockLeft - dp(12), dp(18), mockRight, h - dp(16));
		}

		// Subtle glass shimmer sweep across card
		float sweepX = -w * 0.3f + phase * (w * 1.6f);
		p.setShader(new LinearGradient(sweepX, 0, sweepX + dp(60), h,
				new int[]{0x00FFFFFF, 0x12FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
		c.drawRect(0, 0, w, h, p);
		p.setShader(null);

		c.restore();

		// Outer border stroke
		p.setStyle(Paint.Style.STROKE);
		p.setStrokeWidth(Math.max(1f, dp(1)));
		p.setColor(alpha(th.accent, 90));
		rf.set(0.5f, 0.5f, w - 0.5f, h - 0.5f);
		c.drawRoundRect(rf, rad, rad, p);
	}

	private void drawPhoneMock(Canvas c, float l, float t, float r, float b) {
		float floatOff = dp(2.2f) * (float) Math.sin(phase * Math.PI * 2);
		t += floatOff;
		b += floatOff;
		float rad = dp(16);

		// Phone shadow & frame
		p.setStyle(Paint.Style.FILL);
		p.setColor(0x55000000);
		rf.set(l + dp(2), t + dp(4), r + dp(2), b + dp(2));
		c.drawRoundRect(rf, rad, rad, p);

		p.setColor(VTheme.blend(th.bg, 0xFF000000, 0.45f));
		rf.set(l, t, r, b);
		c.drawRoundRect(rf, rad, rad, p);

		p.setStyle(Paint.Style.STROKE);
		p.setStrokeWidth(dp(1.2f));
		p.setColor(alpha(th.fg, 60));
		c.drawRoundRect(rf, rad, rad, p);

		// Screen inset
		float sl = l + dp(5), st = t + dp(6), sr = r - dp(5), sb = b - dp(6);
		float sRad = dp(11);
		Path sp = new Path();
		rf.set(sl, st, sr, sb);
		sp.addRoundRect(rf, sRad, sRad, Path.Direction.CW);
		c.save();
		c.clipPath(sp);

		p.setStyle(Paint.Style.FILL);
		p.setColor(VTheme.blend(th.bg, th.surface, 0.35f));
		c.drawRect(sl, st, sr, sb, p);

		// Status notch dot
		p.setColor(0xAA000000);
		c.drawCircle((sl + sr) / 2f, st + dp(6), dp(2.2f), p);

		float cw = sr - sl;
		float pad = dp(7);
		// App bar
		p.setColor(alpha(th.accent, 34));
		rf.set(sl + pad, st + dp(13), sr - pad, st + dp(27));
		c.drawRoundRect(rf, dp(5), dp(5), p);
		p.setColor(th.fg);
		p.setTextSize(dp(6.5f));
		p.setTypeface(Typeface.DEFAULT_BOLD);
		c.drawText(ellipsize(projectName, cw - pad * 2 - dp(8), p), sl + pad + dp(4), st + dp(22.2f), p);

		if (templateIdx == 12) {
			// Jetpack Compose animated hero card + pills + FAB
			p.setColor(alpha(th.accent, 70));
			rf.set(sl + pad, st + dp(32), sr - pad, st + dp(62));
			c.drawRoundRect(rf, dp(8), dp(8), p);

			p.setColor(0xCCFFFFFF);
			rf.set(sl + pad + dp(6), st + dp(40), sl + cw * 0.56f, st + dp(45));
			c.drawRoundRect(rf, dp(2.5f), dp(2.5f), p);
			p.setColor(0x77FFFFFF);
			rf.set(sl + pad + dp(6), st + dp(49), sl + cw * 0.72f, st + dp(53));
			c.drawRoundRect(rf, dp(2f), dp(2f), p);

			// Animated Compose pills
			float pillShift = 0.5f + 0.5f * (float) Math.sin(phase * Math.PI * 2);
			p.setColor(alpha(th.accent, (int) (130 + 90 * pillShift)));
			rf.set(sl + pad, st + dp(68), sl + cw * 0.46f, st + dp(80));
			c.drawRoundRect(rf, dp(6), dp(6), p);
			p.setColor(alpha(th.fg, 36));
			rf.set(sl + cw * 0.50f, st + dp(68), sr - pad, st + dp(80));
			c.drawRoundRect(rf, dp(6), dp(6), p);

			// Floating Action Button pulse
			float fabPulse = 0.5f + 0.5f * (float) Math.sin(phase * Math.PI * 4);
			p.setColor(th.accent);
			c.drawCircle(sr - dp(14), sb - dp(14), dp(8 + 1.0f * fabPulse), p);
			p.setColor(th.onAccent);
			p.setStrokeWidth(dp(1.5f));
			float cx = sr - dp(14), cy = sb - dp(14);
			c.drawLine(cx - dp(3), cy, cx + dp(3), cy, p);
			c.drawLine(cx, cy - dp(3), cx, cy + dp(3), p);
		} else if (templateIdx == 7) {
			// Bottom Navigation moving active tab
			float bodyTop = st + dp(32);
			float bodyBot = sb - dp(20);
			int activeTab = (int) (phase * 3f) % 3;
			p.setColor(alpha(th.accent, 38 + activeTab * 14));
			rf.set(sl + pad, bodyTop, sr - pad, bodyBot - dp(4));
			c.drawRoundRect(rf, dp(7), dp(7), p);

			p.setColor(VTheme.blend(th.surface, th.bg, 0.35f));
			c.drawRect(sl, sb - dp(18), sr, sb, p);
			float tw = cw / 3f;
			for (int i = 0; i < 3; i++) {
				float tx = sl + tw * i + tw / 2f;
				p.setColor(i == activeTab ? th.accent : alpha(th.muted, 130));
				c.drawCircle(tx, sb - dp(9), dp(i == activeTab ? 3.8f : 2.6f), p);
			}
		} else if (templateIdx == 8) {
			// Scrolling RecyclerView rows
			float scroll = (phase * dp(28));
			for (int i = 0; i < 5; i++) {
				float ry = st + dp(32) + i * dp(18) - scroll;
				if (ry < st + dp(20) || ry > sb) continue;
				p.setColor(alpha(th.fg, 28));
				rf.set(sl + pad, ry, sr - pad, ry + dp(14));
				c.drawRoundRect(rf, dp(4), dp(4), p);
				p.setColor(alpha(th.accent, 140));
				c.drawCircle(sl + pad + dp(6), ry + dp(7), dp(3f), p);
			}
		} else if (templateIdx == 14) {
			// Music Player: album art + pulsing equalizer bars + moving seek bar
			p.setColor(alpha(th.accent, 80));
			rf.set(sl + pad, st + dp(32), sr - pad, st + dp(68));
			c.drawRoundRect(rf, dp(8), dp(8), p);
			for (int i = 0; i < 6; i++) {
				float barH = dp(6 + 14 * (0.5f + 0.5f * (float) Math.sin(phase * Math.PI * 4 + i * 0.9f)));
				float bx = sl + pad + dp(10) + i * dp(9);
				p.setColor(0xDDFFFFFF);
				rf.set(bx, st + dp(62) - barH, bx + dp(5), st + dp(62));
				c.drawRoundRect(rf, dp(2), dp(2), p);
			}
			// Progress bar
			p.setColor(alpha(th.fg, 40));
			rf.set(sl + pad, st + dp(78), sr - pad, st + dp(82));
			c.drawRoundRect(rf, dp(2), dp(2), p);
			float prog = sl + pad + (cw - pad * 2) * (0.2f + 0.7f * phase);
			p.setColor(th.accent);
			rf.set(sl + pad, st + dp(78), prog, st + dp(82));
			c.drawRoundRect(rf, dp(2), dp(2), p);
			c.drawCircle(prog, st + dp(80), dp(4), p);
			// Play button circle
			c.drawCircle((sl + sr) / 2f, sb - dp(16), dp(9), p);
		} else if (templateIdx == 15) {
			// Calendar: mini month grid with animated active day
			int active = (int) (phase * 12) % 12;
			float gw = (cw - pad * 2) / 4f;
			for (int i = 0; i < 12; i++) {
				int col = i % 4, row = i / 4;
				float dx = sl + pad + col * gw + dp(2);
				float dy = st + dp(34) + row * dp(16);
				p.setColor(i == active ? th.accent : alpha(th.fg, 32));
				rf.set(dx, dy, dx + gw - dp(4), dy + dp(12));
				c.drawRoundRect(rf, dp(3), dp(3), p);
			}
			p.setColor(alpha(th.accent, 65));
			rf.set(sl + pad, sb - dp(22), sr - pad, sb - dp(10));
			c.drawRoundRect(rf, dp(4), dp(4), p);
		} else if (templateIdx == 16) {
			// Notes: stacked note cards with pinned accent dot
			for (int i = 0; i < 3; i++) {
				float ny = st + dp(33) + i * dp(24);
				p.setColor(alpha(i == 0 ? th.accent : th.fg, i == 0 ? 48 : 26));
				rf.set(sl + pad, ny, sr - pad, ny + dp(19));
				c.drawRoundRect(rf, dp(5), dp(5), p);
				p.setColor(i == 0 ? th.accent : alpha(th.fg, 140));
				rf.set(sl + pad + dp(5), ny + dp(5), sl + cw * (i == 0 ? 0.62f : 0.52f), ny + dp(9));
				c.drawRoundRect(rf, dp(2), dp(2), p);
				p.setColor(alpha(th.muted, 110));
				rf.set(sl + pad + dp(5), ny + dp(12), sl + cw * 0.72f, ny + dp(15));
				c.drawRoundRect(rf, dp(1.5f), dp(1.5f), p);
			}
		} else if (templateIdx == 17) {
			// Expression Compiler: token -> AST -> bytecode pulse
			String[] steps = {"TOK: (3+5)*2", "AST: (* + 2)", "VM: PUSH 3", "OUT: 16.0"};
			int hl = (int) (phase * 4) % 4;
			p.setTypeface(Typeface.MONOSPACE);
			p.setTextSize(dp(6f));
			for (int i = 0; i < steps.length; i++) {
				float sy = st + dp(38) + i * dp(16);
				p.setColor(i == hl ? alpha(th.accent, 65) : alpha(th.fg, 18));
				rf.set(sl + pad, sy - dp(7), sr - pad, sy + dp(5));
				c.drawRoundRect(rf, dp(3), dp(3), p);
				p.setColor(i == hl ? th.accent : 0xFF7EE787);
				c.drawText(steps[i], sl + pad + dp(3), sy + dp(1), p);
			}
		} else if (templateIdx == 18) {
			// Calculator: readout + keypad grid
			p.setColor(alpha(th.fg, 24));
			rf.set(sl + pad, st + dp(32), sr - pad, st + dp(48));
			c.drawRoundRect(rf, dp(4), dp(4), p);
			p.setColor(th.fg);
			p.setTextSize(dp(8));
			p.setTypeface(Typeface.MONOSPACE);
			c.drawText("42.0", sr - pad - dp(24), st + dp(43), p);
			float gw = (cw - pad * 2) / 3f;
			for (int i = 0; i < 9; i++) {
				int col = i % 3, row = i / 3;
				float dx = sl + pad + col * gw + dp(2);
				float dy = st + dp(54) + row * dp(15);
				p.setColor(i == 8 ? th.accent : alpha(th.fg, 32));
				rf.set(dx, dy, dx + gw - dp(4), dy + dp(11));
				c.drawRoundRect(rf, dp(3), dp(3), p);
			}
		} else {
			// Standard Views card + button ripple pulse
			p.setColor(alpha(th.fg, 28));
			rf.set(sl + pad, st + dp(33), sr - pad, st + dp(58));
			c.drawRoundRect(rf, dp(6), dp(6), p);
			p.setColor(alpha(th.fg, 160));
			rf.set(sl + pad + dp(5), st + dp(40), sl + cw * 0.65f, st + dp(44));
			c.drawRoundRect(rf, dp(2), dp(2), p);
			p.setColor(alpha(th.muted, 130));
			rf.set(sl + pad + dp(5), st + dp(48), sl + cw * 0.48f, st + dp(51));
			c.drawRoundRect(rf, dp(1.5f), dp(1.5f), p);

			float bPulse = 0.5f + 0.5f * (float) Math.sin(phase * Math.PI * 2);
			p.setColor(th.accent);
			rf.set(sl + pad, sb - dp(26), sr - pad, sb - dp(12));
			c.drawRoundRect(rf, dp(7), dp(7), p);
			p.setColor(alpha(0xFFFFFFFF, (int) (40 + 60 * bPulse)));
			c.drawCircle((sl + sr) / 2f, sb - dp(19), dp(8 + 10 * bPulse), p);
		}
		c.restore();
	}

	private void drawBrowserMock(Canvas c, float l, float t, float r, float b) {
		float floatOff = dp(2f) * (float) Math.sin(phase * Math.PI * 2);
		t += floatOff;
		b += floatOff;
		p.setStyle(Paint.Style.FILL);
		p.setColor(VTheme.blend(th.bg, 0xFF000000, 0.35f));
		rf.set(l, t, r, b);
		c.drawRoundRect(rf, dp(10), dp(10), p);
		p.setStyle(Paint.Style.STROKE);
		p.setStrokeWidth(dp(1));
		p.setColor(alpha(th.fg, 55));
		c.drawRoundRect(rf, dp(10), dp(10), p);

		p.setStyle(Paint.Style.FILL);
		p.setColor(0xFFFF5F56);
		c.drawCircle(l + dp(10), t + dp(9), dp(2.4f), p);
		p.setColor(0xFFFFBD2E);
		c.drawCircle(l + dp(18), t + dp(9), dp(2.4f), p);
		p.setColor(0xFF27C93F);
		c.drawCircle(l + dp(26), t + dp(9), dp(2.4f), p);

		p.setColor(alpha(th.accent, 50));
		rf.set(l + dp(8), t + dp(20), r - dp(8), t + dp(44));
		c.drawRoundRect(rf, dp(5), dp(5), p);
		for (int i = 0; i < 3; i++) {
			float y = t + dp(52) + i * dp(12);
			float wFrac = i == 0 ? 0.72f : i == 1 ? 0.56f : 0.64f;
			p.setColor(alpha(th.fg, 44));
			rf.set(l + dp(8), y, l + (r - l - dp(16)) * wFrac + dp(8), y + dp(6));
			c.drawRoundRect(rf, dp(3), dp(3), p);
		}
	}

	private void drawTerminalMock(Canvas c, float l, float t, float r, float b) {
		float floatOff = dp(2f) * (float) Math.sin(phase * Math.PI * 2);
		t += floatOff;
		b += floatOff;
		p.setStyle(Paint.Style.FILL);
		p.setColor(0xFF0E1117);
		rf.set(l, t, r, b);
		c.drawRoundRect(rf, dp(10), dp(10), p);
		p.setStyle(Paint.Style.STROKE);
		p.setStrokeWidth(dp(1));
		p.setColor(alpha(th.accent, 90));
		c.drawRoundRect(rf, dp(10), dp(10), p);

		p.setStyle(Paint.Style.FILL);
		p.setTextSize(dp(8.5f));
		p.setTypeface(Typeface.MONOSPACE);
		p.setColor(th.accent);
		c.drawText("$ run " + ellipsize(defaultNameFor(templateIdx), r - l - dp(42), p), l + dp(10), t + dp(24), p);
		p.setColor(0xFF7EE787);
		c.drawText("Hello, world!", l + dp(10), t + dp(42), p);
		p.setColor(0xFF8B949E);
		c.drawText("exit code 0", l + dp(10), t + dp(58), p);
		boolean blink = ((int) (phase * 6)) % 2 == 0;
		if (blink) {
			p.setColor(th.accent);
			c.drawRect(l + dp(10), t + dp(66), l + dp(16), t + dp(76), p);
		}
	}

	private static String ellipsize(String s, float maxW, Paint paint) {
		if (s == null || s.length() == 0) return "";
		if (paint.measureText(s) <= maxW) return s;
		int len = s.length();
		while (len > 1 && paint.measureText(s.substring(0, len) + "…") > maxW) len--;
		return s.substring(0, len) + "…";
	}
}
