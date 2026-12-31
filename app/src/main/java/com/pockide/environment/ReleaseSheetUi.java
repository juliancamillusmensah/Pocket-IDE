package com.pockide.environment;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** Liquid Glass bottom sheet for configuring Debug vs Release signing, custom keystores, and R8 shrinking. */
final class ReleaseSheetUi {
	interface Host {
		void pickKeystore();
		void onUpdated();
	}

	private static final int GREEN = 0xFF2EBD59;

	private final Activity act;
	private final VTheme th;
	private final Host host;
	private final ReleaseConfig cfg;
	private Sheet sheet;

	private ReleaseSheetUi(Activity act, VTheme th, Host host) {
		this.act = act;
		this.th = th;
		this.host = host;
		this.cfg = ReleaseConfig.load(act);
	}

	static void show(Activity act, VTheme th, Host host) {
		new ReleaseSheetUi(act, th, host).open();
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
		t.setPadding(dp(12), dp(7), dp(12), dp(7));
		t.setBackground(box(on ? th.accent : th.surface, 10, on ? 0 : th.border));
		t.setOnClickListener(l);
		return t;
	}

	private EditText input(String hint, String val, boolean password) {
		EditText e = new EditText(act);
		e.setHint(hint);
		e.setHintTextColor(th.muted);
		e.setTextColor(th.fg);
		e.setTextSize(13);
		e.setSingleLine(true);
		e.setBackground(box(th.bg, 10, th.border));
		e.setPadding(dp(12), dp(9), dp(12), dp(9));
		if (password) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
		if (val != null && val.length() > 0) e.setText(val);
		return e;
	}

	private void toast(String m) {
		Toast.makeText(act, m, Toast.LENGTH_SHORT).show();
	}

	private void open() {
		sheet = new Sheet(act, th).title("Release Signing & R8", "Configure custom keystore signing and code shrinking");

		// Build mode switch
		LinearLayout modeCard = card();
		modeCard.addView(toggleRow("Release signing mode",
				"Sign APK with your custom keystore instead of the built-in debug key",
				cfg.releaseMode, checked -> cfg.releaseMode = checked));
		View div = new View(act);
		div.setBackgroundColor(th.border);
		LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, 1);
		dlp.setMargins(0, dp(10), 0, dp(10));
		modeCard.addView(div, dlp);
		modeCard.addView(toggleRow("R8 shrink & optimize",
				"Runs R8 on compiled classes using proguard-rules.pro (slower, smaller APK)",
				cfg.minifyEnabled, checked -> cfg.minifyEnabled = checked));
		sheet.add(modeCard, 2);

		// Keystore card
		LinearLayout ksCard = card();
		LinearLayout ksHead = new LinearLayout(act);
		ksHead.setGravity(Gravity.CENTER_VERTICAL);
		ksHead.addView(tv("Custom Keystore", 14, th.fg, true), new LinearLayout.LayoutParams(0, -2, 1f));
		TextView status = tv(cfg.hasKeystoreFile() ? "Imported" : "Not set", 10, cfg.hasKeystoreFile() ? GREEN : th.muted, true);
		status.setPadding(dp(7), dp(2), dp(7), dp(2));
		status.setBackground(box(alpha(cfg.hasKeystoreFile() ? GREEN : th.muted, 0x24), 6, 0));
		ksHead.addView(status);
		ksCard.addView(ksHead);

		TextView ksInfo = tv(cfg.hasKeystoreFile()
				? cfg.keystoreName() + " · " + (ReleaseConfig.hasSessionPassword() ? "password unlocked for this session" : "enter password below")
				: "Import a PKCS12 (.p12 / .pfx) or BKS keystore file. Passwords stay in memory only and are never saved to disk.", 12, th.muted, false);
		ksInfo.setPadding(0, dp(4), 0, dp(8));
		ksCard.addView(ksInfo);

		HorizontalScrollView ksScroll = new HorizontalScrollView(act);
		ksScroll.setHorizontalScrollBarEnabled(false);
		LinearLayout ksBtns = new LinearLayout(act);
		ksBtns.addView(chip(cfg.hasKeystoreFile() ? "Replace Keystore" : "Import Keystore", !cfg.hasKeystoreFile(), v -> {
			sheet.dismiss();
			if (host != null) host.pickKeystore();
		}));
		TextView genBtn = chip("Generate Keystore", true, v -> openGeneratorSheet());
		LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-2, -2);
		glp.leftMargin = dp(8);
		ksBtns.addView(genBtn, glp);
		if (cfg.hasKeystoreFile()) {
			TextView rem = chip("Remove", false, v -> {
				ReleaseConfig.removeKeystore(act);
				toast("Keystore removed");
				if (host != null) host.onUpdated();
				sheet.dismiss();
			});
			ksBtns.addView(rem, glp);
		}
		ksScroll.addView(ksBtns);
		ksCard.addView(ksScroll);

		String fp = cfg.certificateFingerprints();
		if (!fp.isEmpty()) {
			TextView fpTv = tv(fp, 10, th.accent, false);
			fpTv.setTypeface(Typeface.MONOSPACE);
			fpTv.setTextIsSelectable(true);
			fpTv.setPadding(0, dp(8), 0, dp(2));
			ksCard.addView(fpTv);
		}

		final EditText aliasIn = input("Key alias (optional — uses first key if blank)", cfg.alias, false);
		final EditText storePassIn = input("Keystore password (session only)", "", true);
		final EditText keyPassIn = input("Key password (optional — defaults to keystore password)", "", true);

		LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
		ilp.topMargin = dp(8);
		ksCard.addView(aliasIn, ilp);
		LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
		plp.topMargin = dp(6);
		ksCard.addView(storePassIn, plp);
		ksCard.addView(keyPassIn, plp);

		sheet.add(ksCard, 10);

		sheet.buttons("Cancel", "Save", () -> {
			cfg.alias = aliasIn.getText().toString().trim();
			String sp = storePassIn.getText().toString();
			String kp = keyPassIn.getText().toString();
			if (sp.length() > 0) ReleaseConfig.setSessionPasswords(sp, kp);
			if (cfg.releaseMode && !cfg.hasKeystoreFile()) {
				toast("Import or generate a keystore first to enable release signing");
				cfg.releaseMode = false;
			}
			cfg.save(act);
			if (host != null) host.onUpdated();
			toast(cfg.releaseMode ? "Release mode active" : cfg.minifyEnabled ? "Debug signing + R8 active" : "Debug build active");
			return true;
		}).show();
	}

	private void openGeneratorSheet() {
		final Sheet g = new Sheet(act, th).title("Generate PKCS12 Keystore", "2048-bit RSA · SHA256withRSA · On-device");
		final EditText nameIn = input("Keystore file (e.g. release.p12)", "release.p12", false);
		final EditText aliasIn = input("Key alias", "release", false);
		final EditText passIn = input("Password (min 6 chars)", "", true);
		final EditText cnIn = input("Common Name (CN)", "Developer", false);
		final EditText orgIn = input("Organization (O)", "Pocket IDE", false);
		final EditText countryIn = input("Country (2-letter code)", "US", false);
		final EditText yearsIn = input("Validity (years)", "25", false);
		g.add(nameIn, 4);
		g.add(aliasIn, 4);
		g.add(passIn, 4);
		g.add(cnIn, 4);
		g.add(orgIn, 4);
		g.add(countryIn, 4);
		g.add(yearsIn, 4);
		g.buttons("Cancel", "Create Keystore", () -> {
			try {
				char[] pass = passIn.getText().toString().toCharArray();
				int yrs = 25;
				try { yrs = Integer.parseInt(yearsIn.getText().toString().trim()); } catch (Exception ignored) {}
				String al = aliasIn.getText().toString().trim();
				if (al.isEmpty()) al = "release";
				java.io.File out = ReleaseConfig.generatePkcs12Keystore(
						act, nameIn.getText().toString(), al, pass, pass,
						cnIn.getText().toString(), orgIn.getText().toString(), countryIn.getText().toString(), yrs);
				cfg.keystorePath = out.getAbsolutePath();
				cfg.alias = al;
				cfg.releaseMode = true;
				ReleaseConfig.setSessionPasswords(new String(pass), new String(pass));
				java.util.Arrays.fill(pass, '\0');
				cfg.save(act);
				if (host != null) host.onUpdated();
				toast("Generated " + out.getName() + " (SHA-256 RSA)");
				sheet.dismiss();
				open();
				return true;
			} catch (Exception ex) {
				toast(ex.getMessage() != null ? ex.getMessage() : "Keystore generation failed");
				return false;
			}
		}).show();
	}

	private LinearLayout card() {
		LinearLayout c = new LinearLayout(act);
		c.setOrientation(LinearLayout.VERTICAL);
		c.setPadding(dp(14), dp(12), dp(14), dp(12));
		c.setBackground(box(th.surface, 14, th.border));
		return c;
	}

	private interface BoolCb { void onChange(boolean v); }

	private View toggleRow(String title, String desc, boolean initial, BoolCb cb) {
		LinearLayout row = new LinearLayout(act);
		row.setGravity(Gravity.CENTER_VERTICAL);
		LinearLayout col = new LinearLayout(act);
		col.setOrientation(LinearLayout.VERTICAL);
		col.addView(tv(title, 14, th.fg, true));
		col.addView(tv(desc, 12, th.muted, false));
		row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
		Switch sw = new Switch(act);
		sw.setChecked(initial);
		sw.setOnCheckedChangeListener((b, c) -> cb.onChange(c));
		row.addView(sw);
		return row;
	}
}
