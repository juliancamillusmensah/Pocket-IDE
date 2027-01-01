package com.pockide.environment;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.ArrayList;

/**
 * Material 3 XML Settings sheet with live theme & typography preview, sectioned cards,
 * MaterialSwitch controls (48dp touch targets), compiler tuning, DEX cache clearer, and Reset.
 */
final class SettingsSheetUi {
	interface Host {
		void onApplied();
		void onReset();
		long dexCacheBytes();
		long clearDexCache();
	}

	private interface SegCb { void onPick(int index); }

	private SettingsSheetUi() {}

	static void show(final Activity act, final VTheme th, final VPrefs prefs, final Host host) {
		View root = M3Ui.inflate(act, R.layout.dialog_settings_m3, null, false);

		final int[] themeSel = {prefs.theme};
		final int[] fam = {prefs.fontFamily};
		final int[] densitySel = {prefs.uiDensity};
		final int[] lsSel = {prefs.lineSpacingIdx};
		final int[] tab = {prefs.tabSize == 2 ? 0 : prefs.tabSize == 8 ? 2 : 1};
		final int[] jvmSel = {indexOfString(VPrefs.JVM_TARGETS, prefs.kotlinJvmTarget, 0)};
		final int[] delaySel = {indexOfInt(VPrefs.AUTOSAVE_DELAYS, prefs.autoSaveDelayMs, 1)};

		for (int id : new int[]{R.id.settings_hdr_preview, R.id.settings_hdr_theme, R.id.settings_hdr_typo,
				R.id.settings_hdr_editor, R.id.settings_hdr_intel, R.id.settings_hdr_compiler, R.id.settings_hdr_workspace}) {
			TextView hdr = root.findViewById(id);
			if (hdr != null) hdr.setTextColor(th.muted);
		}
		for (int id : new int[]{R.id.settings_lbl_density, R.id.settings_font_size_label,
				R.id.settings_lbl_spacing, R.id.settings_lbl_indent, R.id.settings_lbl_jvm, R.id.settings_lbl_autosave}) {
			TextView lbl = root.findViewById(id);
			if (lbl != null) lbl.setTextColor(th.muted);
		}
		for (int id : new int[]{R.id.settings_preview_card, R.id.settings_typo_card, R.id.settings_editor_card,
				R.id.settings_intel_card, R.id.settings_compiler_card, R.id.settings_workspace_card}) {
			M3Ui.styleCard(act, root.findViewById(id), th, 16, false);
		}
		M3Ui.styleElevatedCard(act, root.findViewById(R.id.settings_dex_cache_card), th, 12);

		final MaterialCardView previewCard = root.findViewById(R.id.settings_preview_card);
		final TextView previewBadge = root.findViewById(R.id.settings_preview_badge);
		final TextView previewCode = root.findViewById(R.id.settings_preview_code);

		final MaterialSwitch rb = makeSwitch(act, th, "Rainbow bracket colors", prefs.rainbowBrackets);

		final Runnable refreshPreview = () -> {
			VTheme pt = VTheme.get(themeSel[0]);
			previewCard.setCardBackgroundColor(pt.bg);
			previewCard.setStrokeColor(pt.border);
			previewBadge.setText(pt.name + "  ·  " + VPrefs.FONTS[fam[0]] + "  ·  " + VPrefs.LINE_SPACINGS[lsSel[0]] + "x");
			previewBadge.setTextColor(pt.muted);
			SpannableStringBuilder sb = new SpannableStringBuilder();
			String[] tokens = {
					"@Composable ", "fun ", "PocketCard", "(", "name", ": String", ") {\n",
					"    val ", "ok ", "= ", "name.trim()\n",
					"    // Pocket IDE preview\n",
					"}"
			};
			int[] tokCols = {
					pt.syn[Tok.ANN], pt.syn[Tok.KW], pt.syn[Tok.FUNC],
					rb.isChecked() ? pt.accent : pt.fg, pt.fg, pt.syn[Tok.TYPE],
					rb.isChecked() ? pt.warn : pt.fg,
					pt.syn[Tok.KW], pt.fg, pt.fg, pt.syn[Tok.STR],
					pt.syn[Tok.COM],
					rb.isChecked() ? pt.warn : pt.fg
			};
			for (int i = 0; i < tokens.length; i++) {
				int st = sb.length();
				sb.append(tokens[i]);
				sb.setSpan(new ForegroundColorSpan(tokCols[i]), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
			}
			previewCode.setText(sb);
			Typeface tf;
			switch (fam[0]) {
				case 1: tf = Typeface.create("serif-monospace", Typeface.NORMAL); break;
				case 2: tf = Typeface.create("sans-serif-monospace", Typeface.NORMAL); break;
				case 3: tf = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); break;
				default: tf = Typeface.MONOSPACE;
			}
			previewCode.setTypeface(tf);
			previewCode.setLineSpacing(0f, VPrefs.LINE_SPACINGS[lsSel[0]]);
		};

		// Theme carousel
		LinearLayout themesRow = root.findViewById(R.id.settings_themes_row);
		final ArrayList<LinearLayout> cards = new ArrayList<LinearLayout>();
		for (int i = 0; i < VTheme.ALL.length; i++) {
			final int idx = i;
			VTheme t = VTheme.ALL[i];
			LinearLayout card = new LinearLayout(act);
			card.setOrientation(LinearLayout.VERTICAL);
			card.setMinimumHeight(M3Ui.dp(act, 48));
			card.setPadding(M3Ui.dp(act, 8), M3Ui.dp(act, 8), M3Ui.dp(act, 8), M3Ui.dp(act, 6));

			LinearLayout prev = new LinearLayout(act);
			prev.setOrientation(LinearLayout.VERTICAL);
			prev.setBackground(previewBg(act, t));
			prev.setPadding(M3Ui.dp(act, 8), M3Ui.dp(act, 8), M3Ui.dp(act, 8), M3Ui.dp(act, 8));
			int[] cols = {t.syn[Tok.KW], t.syn[Tok.STR], t.syn[Tok.FUNC], t.syn[Tok.COM]};
			int[] ws = {38, 54, 30, 46};
			for (int k = 0; k < cols.length; k++) {
				View bar = new View(act);
				GradientDrawable bgBar = new GradientDrawable();
				bgBar.setColor(cols[k]);
				bgBar.setCornerRadius(M3Ui.dp(act, 2));
				bar.setBackground(bgBar);
				LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(M3Ui.dp(act, ws[k]), M3Ui.dp(act, 4));
				bp.bottomMargin = M3Ui.dp(act, 5);
				prev.addView(bar, bp);
			}
			card.addView(prev, new LinearLayout.LayoutParams(M3Ui.dp(act, 88), -2));

			TextView nm = new TextView(act);
			nm.setText(t.name);
			nm.setTextSize(11);
			nm.setTextColor(th.fg);
			nm.setSingleLine(true);
			nm.setGravity(Gravity.CENTER);
			nm.setPadding(0, M3Ui.dp(act, 5), 0, 0);
			card.addView(nm, new LinearLayout.LayoutParams(M3Ui.dp(act, 88), -2));

			card.setOnClickListener(v -> {
				themeSel[0] = idx;
				for (int k = 0; k < cards.size(); k++) {
					cards.get(k).setBackground(roundRect(act, k == idx ? M3Ui.alpha(th.accent, 0x44) : Color.TRANSPARENT, 12,
							k == idx ? th.accent : 0));
				}
				refreshPreview.run();
			});
			cards.add(card);
			themesRow.addView(card);
		}
		for (int k = 0; k < cards.size(); k++) {
			cards.get(k).setBackground(roundRect(act, k == themeSel[0] ? M3Ui.alpha(th.accent, 0x44) : Color.TRANSPARENT, 12,
					k == themeSel[0] ? th.accent : 0));
		}

		// Segmented pills
		populateSeg(act, th, root.findViewById(R.id.settings_density_row), VPrefs.DENSITIES, densitySel[0], i -> densitySel[0] = i);
		populateSeg(act, th, root.findViewById(R.id.settings_fonts_row), VPrefs.FONTS, fam[0], i -> {
			fam[0] = i;
			refreshPreview.run();
		});
		populateSeg(act, th, root.findViewById(R.id.settings_spacing_row),
				new String[]{"1.0x Tight", "1.15x Default", "1.3x Relaxed", "1.45x Airy"}, lsSel[0], i -> {
					lsSel[0] = i;
					refreshPreview.run();
				});
		populateSeg(act, th, root.findViewById(R.id.settings_indent_row),
				new String[]{"2 spaces", "4 spaces", "8 spaces"}, tab[0], i -> tab[0] = i);
		populateSeg(act, th, root.findViewById(R.id.settings_jvm_row),
				new String[]{"Auto (Gradle)", "Java 1.8", "Java 11", "Java 17"}, jvmSel[0], i -> jvmSel[0] = i);
		populateSeg(act, th, root.findViewById(R.id.settings_autosave_row),
				new String[]{"1.0s", "1.5s", "3.0s", "5.0s"}, delaySel[0], i -> delaySel[0] = i);

		final TextView sizeL = root.findViewById(R.id.settings_font_size_label);
		sizeL.setText("Font size: " + prefs.fontSize + "sp");
		final SeekBar size = root.findViewById(R.id.settings_font_size_seek);
		size.setProgress(prefs.fontSize - 8);
		if (Build.VERSION.SDK_INT >= 21) {
			size.setProgressTintList(ColorStateList.valueOf(th.accent));
			size.setThumbTintList(ColorStateList.valueOf(th.accent));
		}
		size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
			public void onProgressChanged(SeekBar s, int p, boolean u) {
				int spVal = p + 8;
				sizeL.setText("Font size: " + spVal + "sp");
				previewCode.setTextSize(Math.max(10, Math.min(18, spVal)));
			}
			public void onStartTrackingTouch(SeekBar s) {}
			public void onStopTrackingTouch(SeekBar s) {}
		});

		// Editor behavior switches
		LinearLayout editorToggles = root.findViewById(R.id.settings_editor_toggles);
		final MaterialSwitch wrap = makeSwitch(act, th, "Word wrap", prefs.wrap);
		final MaterialSwitch ln = makeSwitch(act, th, "Line numbers", prefs.lineNumbers);
		final MaterialSwitch al = makeSwitch(act, th, "Highlight active line", prefs.activeLine);
		final MaterialSwitch br = makeSwitch(act, th, "Bracket pair matching", prefs.brackets);
		final MaterialSwitch shdr = makeSwitch(act, th, "Sticky scope header while scrolling", prefs.stickyHeader);
		final MaterialSwitch em = makeSwitch(act, th, "Error scrollbar & gutter marks", prefs.errorMarks);
		final MaterialSwitch cf = makeSwitch(act, th, "Code folding gutter", prefs.codeFolding);
		final MaterialSwitch ac = makeSwitch(act, th, "Auto-close brackets & quotes", prefs.autoClose);
		final MaterialSwitch tt = makeSwitch(act, th, "Trim trailing whitespace on save", prefs.trimTrailing);
		rb.setOnCheckedChangeListener((v, checked) -> refreshPreview.run());
		for (MaterialSwitch sw : new MaterialSwitch[]{wrap, ln, al, br, rb, shdr, em, cf, ac, tt}) {
			editorToggles.addView(sw);
		}

		// Autocomplete & diagnostics switches
		LinearLayout intelToggles = root.findViewById(R.id.settings_intel_toggles);
		final MaterialSwitch asug = makeSwitch(act, th, "Live code autocomplete suggestions", prefs.autoSuggest);
		final MaterialSwitch fsug = makeSwitch(act, th, "Floating autocomplete popup near cursor", prefs.floatingSuggest);
		final MaterialSwitch aimp = makeSwitch(act, th, "Auto-import Java & Kotlin classes", prefs.autoImport);
		final MaterialSwitch phint = makeSwitch(act, th, "Parameter hints & quick docs", prefs.paramHints);
		final MaterialSwitch qfix = makeSwitch(act, th, "Quick-fix lightbulb on error lines", prefs.quickFixBulb);
		final MaterialSwitch ldiag = makeSwitch(act, th, "Real-time syntax diagnostics", prefs.liveDiagnostics);
		for (MaterialSwitch sw : new MaterialSwitch[]{asug, fsug, aimp, phint, qfix, ldiag}) {
			intelToggles.addView(sw);
		}

		// Compiler switches & DEX cache card
		LinearLayout compToggles = root.findViewById(R.id.settings_compiler_toggles);
		final MaterialSwitch ksafe = makeSwitch(act, th, "Low-memory safe mode for Kotlin & D8/R8", prefs.kotlinSafeMode);
		compToggles.addView(ksafe);

		TextView cacheTitle = root.findViewById(R.id.settings_dex_cache_title);
		cacheTitle.setTextColor(th.fg);
		final TextView cacheSub = root.findViewById(R.id.settings_dex_cache_sub);
		cacheSub.setTextColor(th.muted);
		long dexBytes = host != null ? host.dexCacheBytes() : 0L;
		cacheSub.setText(dexBytes > 0
				? "Cached ART compiler DEX: " + BuildToolsPaths.formatBytes(dexBytes) + " (tap to rebuild fresh)"
				: "No cached Kotlin DEX files right now");
		root.findViewById(R.id.settings_dex_cache_card).setOnClickListener(v -> {
			long freed = host != null ? host.clearDexCache() : 0L;
			cacheSub.setText("Cache cleared (" + BuildToolsPaths.formatBytes(freed) + " freed)");
			Toast.makeText(act, freed > 0
					? "Cleared Kotlin DEX cache (" + BuildToolsPaths.formatBytes(freed) + ")"
					: "Kotlin DEX cache is already empty", Toast.LENGTH_SHORT).show();
		});

		// Workspace switches
		LinearLayout wsTop = root.findViewById(R.id.settings_workspace_toggles_top);
		LinearLayout wsBot = root.findViewById(R.id.settings_workspace_toggles_bottom);
		final MaterialSwitch as = makeSwitch(act, th, "Auto-save modified files", prefs.autoSave);
		final MaterialSwitch rs = makeSwitch(act, th, "Reopen last project and tabs", prefs.restoreSession);
		final MaterialSwitch kr = makeSwitch(act, th, "Show symbol key row", prefs.showKeys);
		final MaterialSwitch mm = makeSwitch(act, th, "Code outline minimap strip", prefs.showMinimap);
		final MaterialSwitch kso = makeSwitch(act, th, "Keep screen on while coding", prefs.keepScreenOn);
		wsTop.addView(as);
		for (MaterialSwitch sw : new MaterialSwitch[]{rs, kr, mm, kso}) wsBot.addView(sw);

		refreshPreview.run();
		previewCode.setTextSize(Math.max(10, Math.min(18, prefs.fontSize)));

		final Sheet settingsSheet = new Sheet(act, th).title("Settings", "Theme, editor, autocomplete & compiler");

		MaterialButton resetBtn = root.findViewById(R.id.settings_btn_reset);
		M3Ui.styleOutlinedButton(resetBtn, th);
		resetBtn.setTextColor(th.error);
		resetBtn.setStrokeColor(ColorStateList.valueOf(M3Ui.alpha(th.error, 0x66)));
		resetBtn.setOnClickListener(v -> {
			prefs.resetDefaults();
			if (host != null) host.onReset();
			settingsSheet.dismiss();
			Toast.makeText(act, "Settings reset to Pocket IDE defaults", Toast.LENGTH_SHORT).show();
		});

		settingsSheet.add(root).buttons("Cancel", "Apply", () -> {
			prefs.theme = themeSel[0];
			prefs.uiDensity = densitySel[0];
			prefs.fontFamily = fam[0];
			prefs.fontSize = size.getProgress() + 8;
			prefs.lineSpacingIdx = lsSel[0];
			prefs.tabSize = tab[0] == 0 ? 2 : tab[0] == 2 ? 8 : 4;
			prefs.wrap = wrap.isChecked();
			prefs.lineNumbers = ln.isChecked();
			prefs.activeLine = al.isChecked();
			prefs.brackets = br.isChecked();
			prefs.rainbowBrackets = rb.isChecked();
			prefs.stickyHeader = shdr.isChecked();
			prefs.errorMarks = em.isChecked();
			prefs.codeFolding = cf.isChecked();
			prefs.autoClose = ac.isChecked();
			prefs.trimTrailing = tt.isChecked();
			prefs.autoSuggest = asug.isChecked();
			prefs.floatingSuggest = fsug.isChecked();
			prefs.autoImport = aimp.isChecked();
			prefs.paramHints = phint.isChecked();
			prefs.quickFixBulb = qfix.isChecked();
			prefs.liveDiagnostics = ldiag.isChecked();
			prefs.kotlinJvmTarget = VPrefs.JVM_TARGETS[jvmSel[0]];
			prefs.kotlinSafeMode = ksafe.isChecked();
			prefs.autoSave = as.isChecked();
			prefs.autoSaveDelayMs = VPrefs.AUTOSAVE_DELAYS[delaySel[0]];
			prefs.restoreSession = rs.isChecked();
			prefs.showKeys = kr.isChecked();
			prefs.showMinimap = mm.isChecked();
			prefs.keepScreenOn = kso.isChecked();
			prefs.save();
			if (host != null) host.onApplied();
			return true;
		}).show();
	}

	private static MaterialSwitch makeSwitch(Activity act, VTheme th, String title, boolean checked) {
		MaterialSwitch sw = new MaterialSwitch(M3Ui.themedContext(act));
		sw.setText(title);
		sw.setTextSize(14.5f);
		sw.setChecked(checked);
		sw.setMinimumHeight(M3Ui.dp(act, 48));
		sw.setPadding(M3Ui.dp(act, 4), M3Ui.dp(act, 4), M3Ui.dp(act, 4), M3Ui.dp(act, 4));
		M3Ui.styleSwitch(sw, th);
		return sw;
	}

	private static void populateSeg(final Activity act, final VTheme th, LinearLayout row, String[] labels,
									int selected, final SegCb cb) {
		row.removeAllViews();
		final TextView[] pills = new TextView[labels.length];
		for (int i = 0; i < labels.length; i++) {
			final int idx = i;
			TextView pill = M3Ui.makePillChip(act, th, labels[i], i == selected, v -> {
				for (int k = 0; k < pills.length; k++) {
					M3Ui.stylePillChip(act, pills[k], th, k == idx);
				}
				cb.onPick(idx);
			});
			pills[i] = pill;
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = M3Ui.dp(act, 6);
			row.addView(pill, lp);
		}
	}

	private static GradientDrawable previewBg(Activity act, VTheme t) {
		GradientDrawable g = t.glass()
				? new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{t.bgTop, t.bgBottom})
				: new GradientDrawable();
		if (!t.glass()) g.setColor(t.bg);
		g.setCornerRadius(M3Ui.dp(act, t.r(12)));
		g.setStroke(Math.max(1, M3Ui.dp(act, 1)), t.border);
		return g;
	}

	private static GradientDrawable roundRect(Activity act, int fill, int radDp, int stroke) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(M3Ui.dp(act, radDp));
		if (stroke != 0) g.setStroke(Math.max(1, M3Ui.dp(act, 1)), stroke);
		return g;
	}

	private static int indexOfString(String[] arr, String val, int def) {
		if (val == null) return def;
		for (int i = 0; i < arr.length; i++) if (arr[i].equals(val)) return i;
		return def;
	}

	private static int indexOfInt(int[] arr, int val, int def) {
		for (int i = 0; i < arr.length; i++) if (arr[i] == val) return i;
		return def;
	}
}
