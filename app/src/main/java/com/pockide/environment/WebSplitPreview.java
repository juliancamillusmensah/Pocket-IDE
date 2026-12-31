package com.pockide.environment;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;

/**
 * Side-by-side (or stacked on narrow portrait phones) live Web preview panel docked inside the
 * editor workspace. Uses PreviewView under the hood with debounced auto-reload on edits.
 */
final class WebSplitPreview {
	private final Context ctx;
	private final VTheme th;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Runnable onClose;

	private LinearLayout root;
	private PreviewView preview;
	private TextView titleTv;
	private TextView errBadge;
	private File activeHtml;
	private boolean visible;

	private final Runnable reloadTask = new Runnable() {
		@Override
		public void run() {
			if (visible && activeHtml != null && preview != null) {
				preview.load(activeHtml);
			}
		}
	};

	WebSplitPreview(Context ctx, VTheme th, Runnable onClose) {
		this.ctx = ctx;
		this.th = th;
		this.onClose = onClose;
	}

	View build() {
		root = new LinearLayout(ctx);
		root.setOrientation(LinearLayout.VERTICAL);
		root.setBackgroundColor(th.bar);
		root.setVisibility(View.GONE);

		View sep = new View(ctx);
		sep.setBackgroundColor(th.border);
		root.addView(sep, new LinearLayout.LayoutParams(-1, 1));

		LinearLayout hdr = new LinearLayout(ctx);
		hdr.setGravity(Gravity.CENTER_VERTICAL);
		hdr.setPadding(dp(12), dp(4), dp(8), dp(4));
		hdr.setBackgroundColor(VTheme.blend(th.bar, th.surface, 0.45f));

		TextView dot = new TextView(ctx);
		dot.setText("● ");
		dot.setTextColor(th.accent);
		dot.setTextSize(11);
		hdr.addView(dot);

		titleTv = new TextView(ctx);
		titleTv.setText("Live Preview");
		titleTv.setTextColor(th.fg);
		titleTv.setTextSize(12.5f);
		titleTv.setTypeface(Typeface.DEFAULT_BOLD);
		hdr.addView(titleTv, new LinearLayout.LayoutParams(0, -2, 1f));

		errBadge = miniBtn("0 errors", th.muted, v -> {
			if (preview != null) preview.toggleConsole();
		});
		errBadge.setVisibility(View.GONE);
		hdr.addView(errBadge);

		TextView inspect = miniBtn("Inspect", th.accent, v -> {
			if (preview != null) preview.toggleInspector(PreviewView.TAB_DOM);
		});
		inspect.setContentDescription("Inspect HTML CSS JS");
		hdr.addView(inspect);

		TextView reload = miniBtn("↻", th.fg, v -> reloadNow());
		reload.setContentDescription("Reload preview");
		hdr.addView(reload);

		TextView close = miniBtn("✕", th.muted, v -> {
			hide();
			if (onClose != null) onClose.run();
		});
		close.setContentDescription("Close split preview");
		hdr.addView(close);

		root.addView(hdr, new LinearLayout.LayoutParams(-1, dp(42)));

		preview = new PreviewView(ctx, th);
		preview.setOnErrors(() -> {
			int n = preview.errorCount();
			errBadge.setText(n + (n == 1 ? " err" : " errs"));
			errBadge.setTextColor(n > 0 ? th.error : th.muted);
			errBadge.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
		});
		root.addView(preview, new LinearLayout.LayoutParams(-1, 0, 1f));
		return root;
	}

	boolean isShowing() {
		return visible;
	}

	void show(File htmlFile) {
		if (root == null || htmlFile == null) return;
		activeHtml = htmlFile;
		visible = true;
		titleTv.setText("Live · " + htmlFile.getName());
		root.setVisibility(View.VISIBLE);
		preview.load(htmlFile);
	}

	void hide() {
		handler.removeCallbacks(reloadTask);
		visible = false;
		if (root != null) root.setVisibility(View.GONE);
	}

	void scheduleReload(File htmlFile) {
		if (!visible) return;
		if (htmlFile != null) activeHtml = htmlFile;
		handler.removeCallbacks(reloadTask);
		handler.postDelayed(reloadTask, 450L);
	}

	void reloadNow() {
		if (!visible || activeHtml == null || preview == null) return;
		handler.removeCallbacks(reloadTask);
		preview.load(activeHtml);
	}

	void destroy() {
		handler.removeCallbacks(reloadTask);
		visible = false;
		if (preview != null) {
			preview.destroy();
			preview = null;
		}
	}

	static File resolveHtmlTarget(File project, File currentFile) {
		if (currentFile != null && currentFile.isFile()) {
			String n = currentFile.getName().toLowerCase(java.util.Locale.ROOT);
			if (n.endsWith(".html") || n.endsWith(".htm")) return currentFile;
		}
		if (project != null) {
			File idx = new File(project, "index.html");
			if (idx.isFile()) return idx;
		}
		return null;
	}

	static boolean isWebFile(File f) {
		if (f == null) return false;
		String n = f.getName().toLowerCase(java.util.Locale.ROOT);
		return n.endsWith(".html") || n.endsWith(".htm") || n.endsWith(".css") || n.endsWith(".js") || n.endsWith(".mjs");
	}

	private TextView miniBtn(String text, int color, View.OnClickListener l) {
		TextView t = new TextView(ctx);
		t.setText(text);
		t.setTextColor(color);
		t.setTextSize(13);
		t.setTypeface(Typeface.DEFAULT_BOLD);
		t.setGravity(Gravity.CENTER);
		t.setMinWidth(dp(38));
		t.setMinHeight(dp(36));
		t.setPadding(dp(8), dp(4), dp(8), dp(4));
		GradientDrawable mask = new GradientDrawable();
		mask.setColor(0xFFFFFFFF);
		mask.setCornerRadius(dp(10));
		t.setBackground(new RippleDrawable(ColorStateList.valueOf(th.ripple), null, mask));
		t.setOnClickListener(l);
		return t;
	}

	private int dp(int v) {
		return (int) (v * ctx.getResources().getDisplayMetrics().density + 0.5f);
	}
}
