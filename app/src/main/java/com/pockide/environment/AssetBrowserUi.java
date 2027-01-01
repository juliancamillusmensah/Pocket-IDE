package com.pockide.environment;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.divider.MaterialDivider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/**
 * Material 3 XML Drawable & SVG Asset Browser with thumbnail previews, Vector XML creator, and Android-safe importer.
 */
final class AssetBrowserUi {
	interface FilePick {
		void openFile(File f);
	}

	static final class AssetItem {
		final File file;
		final String relPath;
		final String bucket;
		final String kind;
		final long bytes;

		AssetItem(File file, String relPath, String bucket, String kind, long bytes) {
			this.file = file;
			this.relPath = relPath;
			this.bucket = bucket;
			this.kind = kind;
			this.bytes = bytes;
		}
	}

	private static final String[][] PRESET_VECTORS = {
			{"ic_star", "M12,17.27L18.18,21l-1.64,-7.03L22,9.24l-7.19,-0.61L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21z"},
			{"ic_bolt", "M11,21h-1l1,-7H7.5c-0.88,0 -1.33,-1.08 -0.7,-1.7L14.5,3h1l-1,7h3.5c0.88,0 1.33,1.08 0.7,1.7L11,21z"},
			{"ic_bookmark", "M17,3H7c-1.1,0 -2,0.9 -2,2v16l7,-3 7,3V5c0,-1.1 -0.9,-2 -2,-2z"},
			{"ic_check_circle", "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zm-2,15l-5,-5 1.41,-1.41L10,14.17l7.59,-7.59L19,8l-9,9z"}
	};

	private AssetBrowserUi() {}

	static boolean isAssetFile(File f) {
		if (f == null || !f.isFile()) return false;
		String n = f.getName().toLowerCase(Locale.ROOT);
		if (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".webp") || n.endsWith(".svg")) {
			return true;
		}
		if (n.endsWith(".xml")) {
			File parent = f.getParentFile();
			String pn = parent != null ? parent.getName().toLowerCase(Locale.ROOT) : "";
			return pn.startsWith("drawable") || pn.startsWith("mipmap");
		}
		return false;
	}

	static String sanitizeResourceName(String rawName) {
		if (rawName == null || rawName.trim().isEmpty()) return "asset_item";
		String trimmed = rawName.trim();
		int dot = trimmed.lastIndexOf('.');
		String ext = dot > 0 ? trimmed.substring(dot).toLowerCase(Locale.ROOT) : "";
		String base = (dot > 0 ? trimmed.substring(0, dot) : trimmed).toLowerCase(Locale.ROOT);
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < base.length(); i++) {
			char c = base.charAt(i);
			if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_') sb.append(c);
			else sb.append('_');
		}
		String clean = sb.toString().replaceAll("_+", "_");
		while (clean.startsWith("_")) clean = clean.substring(1);
		while (clean.endsWith("_")) clean = clean.substring(0, clean.length() - 1);
		if (clean.isEmpty() || Character.isDigit(clean.charAt(0))) clean = "res_" + clean;
		if (!ext.isEmpty()) clean = clean + ext;
		return clean;
	}

	static String resourceStem(File f) {
		if (f == null) return "asset";
		String n = f.getName();
		int dot = n.lastIndexOf('.');
		return dot > 0 ? n.substring(0, dot) : n;
	}

	static String resourceRef(File f, boolean codeFormat) {
		String stem = resourceStem(f);
		String pName = (f != null && f.getParentFile() != null) ? f.getParentFile().getName().toLowerCase(Locale.ROOT) : "";
		String type = pName.startsWith("mipmap") ? "mipmap" : "drawable";
		return codeFormat ? ("R." + type + "." + stem) : ("@" + type + "/" + stem);
	}

	static File resolveDrawableDir(File project) {
		File appRes = new File(project, "app/src/main/res/drawable");
		if (new File(project, "app/src/main").isDirectory()) return appRes;
		File rootRes = new File(project, "res/drawable");
		if (new File(project, "res").isDirectory()) return rootRes;
		return appRes;
	}

	static File importStream(File project, String rawName, InputStream in) throws IOException {
		if (project == null || in == null) throw new IOException("Missing project or stream");
		String safe = sanitizeResourceName(rawName);
		File targetDir = safe.endsWith(".svg") ? new File(project, "assets/svg") : resolveDrawableDir(project);
		if (!targetDir.isDirectory()) targetDir.mkdirs();
		File out = new File(targetDir, safe);
		try (FileOutputStream fos = new FileOutputStream(out)) {
			byte[] buf = new byte[8192];
			int n;
			while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
		}
		return out;
	}

	static File createVectorDrawable(File project, String rawName, String pathData, String tintHex) throws IOException {
		String safe = sanitizeResourceName(rawName);
		if (!safe.endsWith(".xml")) safe = safe + ".xml";
		File dir = resolveDrawableDir(project);
		if (!dir.isDirectory()) dir.mkdirs();
		File out = new File(dir, safe);
		String color = (tintHex == null || !tintHex.startsWith("#")) ? "#FF6D00" : tintHex;
		String xml = "<vector xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
				+ "    android:width=\"24dp\"\n"
				+ "    android:height=\"24dp\"\n"
				+ "    android:viewportWidth=\"24\"\n"
				+ "    android:viewportHeight=\"24\">\n"
				+ "    <path\n"
				+ "        android:fillColor=\"" + color + "\"\n"
				+ "        android:pathData=\"" + pathData + "\" />\n"
				+ "</vector>\n";
		if (!Fs.write(out, xml)) throw new IOException("Could not write " + out.getName());
		return out;
	}

	static List<AssetItem> scanAssets(File project) {
		ArrayList<AssetItem> items = new ArrayList<AssetItem>();
		if (project == null || !project.isDirectory()) return items;
		walkAssets(project, project, items);
		Collections.sort(items, (a, b) -> a.relPath.compareToIgnoreCase(b.relPath));
		return items;
	}

	private static void walkAssets(File root, File dir, List<AssetItem> out) {
		if (out.size() >= 250) return;
		File[] kids = dir.listFiles();
		if (kids == null) return;
		for (File f : kids) {
			String nm = f.getName();
			if (f.isDirectory()) {
				if (nm.equals("build") || nm.equals("localbuild") || nm.equals(".gradle") || nm.equals(".git")) continue;
				walkAssets(root, f, out);
			} else if (isAssetFile(f)) {
				String rel = Fs.rel(root, f);
				String parent = f.getParentFile() != null ? f.getParentFile().getName() : "assets";
				String lower = nm.toLowerCase(Locale.ROOT);
				String kind = lower.endsWith(".xml") ? "Vector/XML" : lower.endsWith(".svg") ? "SVG" : "Image";
				out.add(new AssetItem(f, rel, parent, kind, f.length()));
			}
		}
	}

	static void show(final Activity act, final VTheme th, final File project, final ExecutorService io,
					 final Runnable onImportClick, final FilePick onOpenFile) {
		if (project == null) return;
		final Context m3 = M3Ui.themedContext(act);
		final Sheet sh = new Sheet(act, th).title("Asset & Drawable Browser", "Preview drawables, create Vector XML icons & import PNG/SVG");

		View root = M3Ui.inflate(act, R.layout.sheet_asset_browser_m3, null, false);
		MaterialButton importBtn = root.findViewById(R.id.ab_import_btn);
		MaterialButton vectorBtn = root.findViewById(R.id.ab_vector_btn);
		MaterialDivider div = root.findViewById(R.id.ab_divider);
		final TextView countTv = root.findViewById(R.id.ab_count_tv);
		final LinearLayout listBox = root.findViewById(R.id.ab_list_box);

		M3Ui.styleFilledButton(importBtn, th);
		M3Ui.styleTonalButton(vectorBtn, th);
		M3Ui.styleDivider(div, th);
		countTv.setTextColor(th.muted);

		importBtn.setOnClickListener(v -> {
			if (onImportClick != null) onImportClick.run();
		});
		vectorBtn.setOnClickListener(v -> showVectorCreator(act, th, project, onOpenFile));

		final Handler ui = new Handler(Looper.getMainLooper());
		io.execute(() -> {
			final List<AssetItem> assets = scanAssets(project);
			ui.post(() -> {
				listBox.removeAllViews();
				countTv.setText(assets.isEmpty() ? "No drawables, PNGs, or SVGs found yet." : assets.size() + " asset file" + (assets.size() == 1 ? "" : "s") + " in project");
				for (final AssetItem item : assets) {
					MaterialCardView cardView = new MaterialCardView(m3);
					M3Ui.styleCard(m3, cardView, th, 12, false);

					LinearLayout card = new LinearLayout(m3);
					card.setGravity(Gravity.CENTER_VERTICAL);
					card.setMinimumHeight(dp(act, 56));
					card.setPadding(dp(act, 10), dp(act, 8), dp(act, 10), dp(act, 8));

					ImageView thumb = new ImageView(m3);
					thumb.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
					thumb.setContentDescription(item.file.getName());
					thumb.setBackground(boxBg(act, th.bg, dp(act, 8), th.border));
					thumb.setPadding(dp(act, 4), dp(act, 4), dp(act, 4), dp(act, 4));
					Bitmap bm = decodeThumb(item.file, dp(act, 42));
					if (bm != null) {
						thumb.setImageBitmap(bm);
					} else {
						thumb.setImageDrawable(new Ic(item.kind.equals("Vector/XML") ? Ic.CODE : Ic.GRID, th.accent));
					}
					card.addView(thumb, new LinearLayout.LayoutParams(dp(act, 44), dp(act, 44)));

					LinearLayout mid = new LinearLayout(m3);
					mid.setOrientation(LinearLayout.VERTICAL);
					mid.setPadding(dp(act, 10), 0, dp(act, 8), 0);
					TextView nm = new TextView(m3);
					nm.setText(item.file.getName());
					nm.setTextColor(th.fg);
					nm.setTextSize(13.5f);
					nm.setTypeface(Typeface.DEFAULT_BOLD);
					nm.setSingleLine(true);
					nm.setEllipsize(TextUtils.TruncateAt.MIDDLE);
					mid.addView(nm);

					TextView sub = new TextView(m3);
					sub.setText(item.bucket + " · " + item.kind + " · " + StorageCleanerUi.formatBytes(item.bytes));
					sub.setTextColor(th.muted);
					sub.setTextSize(11);
					sub.setSingleLine(true);
					mid.addView(sub);
					card.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

					MaterialButton copyBtn = new MaterialButton(m3);
					copyBtn.setText("@ref");
					copyBtn.setTextSize(11);
					copyBtn.setMinimumHeight(dp(act, 48));
					copyBtn.setMinHeight(dp(act, 48));
					M3Ui.styleTonalButton(copyBtn, th);
					copyBtn.setOnClickListener(v -> {
						String ref = item.kind.equals("SVG") ? item.relPath : resourceRef(item.file, false);
						copyClip(act, "Asset Ref", ref);
					});
					card.addView(copyBtn);

					cardView.addView(card);
					cardView.setOnClickListener(v -> {
						String codeRef = resourceRef(item.file, true);
						copyClip(act, "Code Ref", codeRef);
						if (item.kind.equals("Vector/XML") && onOpenFile != null) {
							sh.dismiss();
							onOpenFile.openFile(item.file);
						}
					});

					LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
					lp.bottomMargin = dp(act, 6);
					listBox.addView(cardView, lp);
				}
			});
		});

		sh.add(root, 4).done("Close").show();
	}

	private static void showVectorCreator(final Activity act, final VTheme th, final File project, final FilePick onOpenFile) {
		Sheet vs = new Sheet(act, th).title("Create Vector Drawable", "Saved to res/drawable/ ready for R.drawable.*");
		for (final String[] p : PRESET_VECTORS) {
			vs.action(Ic.SPARK, p[0] + ".xml", "24dp Material Vector Asset", false, () -> {
				try {
					File f = createVectorDrawable(project, p[0], p[1], "#FF6D00");
					Toast.makeText(act, "Created " + f.getName(), Toast.LENGTH_SHORT).show();
					if (onOpenFile != null) onOpenFile.openFile(f);
				} catch (Exception e) {
					Toast.makeText(act, "Failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
				}
			});
		}
		vs.done("Cancel").show();
	}

	private static Bitmap decodeThumb(File f, int targetPx) {
		String n = f.getName().toLowerCase(Locale.ROOT);
		if (!(n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".webp"))) return null;
		try {
			BitmapFactory.Options o = new BitmapFactory.Options();
			o.inJustDecodeBounds = true;
			BitmapFactory.decodeFile(f.getAbsolutePath(), o);
			int s = 1;
			while (o.outWidth / s > targetPx * 2 || o.outHeight / s > targetPx * 2) s *= 2;
			BitmapFactory.Options o2 = new BitmapFactory.Options();
			o2.inSampleSize = s;
			return BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
		} catch (Throwable t) {
			return null;
		}
	}

	private static void copyClip(Context ctx, String label, String val) {
		ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
		if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, val));
		Toast.makeText(ctx, "Copied " + val, Toast.LENGTH_SHORT).show();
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
