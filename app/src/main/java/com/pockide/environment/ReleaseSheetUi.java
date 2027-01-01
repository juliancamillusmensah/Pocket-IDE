package com.pockide.environment;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.divider.MaterialDivider;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.io.File;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Material 3 XML bottom sheet for Release signing, R8 shrinking,
 * Keystore Preset Wizard (Play Upload / Standard / Enterprise), and Play-ready .aab export.
 */
final class ReleaseSheetUi {
	interface Host {
		void pickKeystore();
		void onUpdated();
	}

	private static final int GREEN = 0xFF2EBD59;

	private final Activity act;
	private final VTheme th;
	private final File projectDir;
	private final Host host;
	private final ReleaseConfig cfg;
	private Sheet sheet;
	private File lastExportedAab;

	private ReleaseSheetUi(Activity act, VTheme th, File projectDir, Host host) {
		this.act = act;
		this.th = th;
		this.projectDir = projectDir;
		this.host = host;
		this.cfg = ReleaseConfig.load(act);
	}

	static void show(Activity act, VTheme th, Host host) {
		new ReleaseSheetUi(act, th, null, host).open();
	}

	static void show(Activity act, VTheme th, File projectDir, Host host) {
		new ReleaseSheetUi(act, th, projectDir, host).open();
	}

	private int dp(int v) {
		return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f);
	}

	private void toast(String m) {
		Toast.makeText(act, m, Toast.LENGTH_SHORT).show();
	}

	private void open() {
		LayoutInflater inflater = M3Ui.inflater(act);
		View root = inflater.inflate(R.layout.sheet_release_m3, null, false);
		sheet = new Sheet(act, th).title("Release, Keystore & AAB", "Configure release signing, R8 shrinking & Play Bundle export");

		MaterialCardView modeCard = root.findViewById(R.id.rel_mode_card);
		M3Ui.styleCard(act, modeCard, th, 16, false);

		MaterialSwitch swRelease = root.findViewById(R.id.rel_sw_release);
		swRelease.setChecked(cfg.releaseMode);
		M3Ui.styleSwitch(swRelease, th);
		swRelease.setOnCheckedChangeListener((b, c) -> cfg.releaseMode = c);
		TextView swReleaseSub = root.findViewById(R.id.rel_sw_release_sub);
		swReleaseSub.setTextColor(th.muted);

		MaterialDivider divMode = root.findViewById(R.id.rel_div_mode);
		M3Ui.styleDivider(divMode, th);

		MaterialSwitch swMinify = root.findViewById(R.id.rel_sw_minify);
		swMinify.setChecked(cfg.minifyEnabled);
		M3Ui.styleSwitch(swMinify, th);
		swMinify.setOnCheckedChangeListener((b, c) -> cfg.minifyEnabled = c);
		TextView swMinifySub = root.findViewById(R.id.rel_sw_minify_sub);
		swMinifySub.setTextColor(th.muted);

		// Keystore card
		MaterialCardView ksCard = root.findViewById(R.id.rel_ks_card);
		M3Ui.styleCard(act, ksCard, th, 16, false);
		((TextView) root.findViewById(R.id.rel_ks_title)).setTextColor(th.fg);

		TextView ksBadge = root.findViewById(R.id.rel_ks_badge);
		ksBadge.setText(cfg.hasKeystoreFile() ? "IMPORTED" : "NOT SET");
		int badgeCol = cfg.hasKeystoreFile() ? GREEN : th.muted;
		ksBadge.setTextColor(badgeCol);
		GradientDrawable bg = new GradientDrawable();
		bg.setColor(M3Ui.alpha(badgeCol, 0x24));
		bg.setCornerRadius(dp(6));
		ksBadge.setBackground(bg);

		TextView ksInfo = root.findViewById(R.id.rel_ks_info);
		ksInfo.setTextColor(th.muted);
		ksInfo.setText(cfg.hasKeystoreFile()
				? cfg.keystoreName() + " · " + (ReleaseConfig.hasSessionPassword() ? "password unlocked for this session" : "enter password below")
				: "Create a keystore with one-tap Google Play presets or import an existing PKCS12 (.p12/.pfx) / BKS file.");

		MaterialButton btnWizard = root.findViewById(R.id.rel_btn_wizard);
		M3Ui.styleFilledButton(btnWizard, th, false);
		btnWizard.setOnClickListener(v -> openPresetWizardSheet());

		MaterialButton btnImport = root.findViewById(R.id.rel_btn_import);
		M3Ui.styleOutlinedButton(btnImport, th);
		btnImport.setOnClickListener(v -> {
			sheet.dismiss();
			if (host != null) host.pickKeystore();
		});

		MaterialButton btnRemove = root.findViewById(R.id.rel_btn_remove);
		if (cfg.hasKeystoreFile()) {
			btnRemove.setVisibility(View.VISIBLE);
			btnRemove.setTextColor(th.error);
			btnRemove.setOnClickListener(v -> {
				ReleaseConfig.removeKeystore(act);
				toast("Keystore removed");
				if (host != null) host.onUpdated();
				sheet.dismiss();
			});
		}

		TextView fpTv = root.findViewById(R.id.rel_ks_fingerprints);
		String fp = cfg.certificateFingerprints();
		if (!fp.isEmpty()) {
			fpTv.setVisibility(View.VISIBLE);
			fpTv.setText(fp);
			fpTv.setTypeface(Typeface.MONOSPACE);
			fpTv.setTextColor(th.accent);
		}

		final EditText aliasIn = root.findViewById(R.id.rel_input_alias);
		final EditText storePassIn = root.findViewById(R.id.rel_input_store_pass);
		final EditText keyPassIn = root.findViewById(R.id.rel_input_key_pass);
		M3Ui.styleInput(act, aliasIn, th, 12);
		M3Ui.styleInput(act, storePassIn, th, 12);
		M3Ui.styleInput(act, keyPassIn, th, 12);
		if (cfg.alias != null && !cfg.alias.isEmpty()) aliasIn.setText(cfg.alias);

		// Play-ready .aab card
		MaterialCardView aabCard = root.findViewById(R.id.rel_aab_card);
		M3Ui.styleElevatedCard(act, aabCard, th, 16);
		((TextView) root.findViewById(R.id.rel_aab_title)).setTextColor(th.fg);
		final TextView aabStatus = root.findViewById(R.id.rel_aab_status);
		aabStatus.setTextColor(th.muted);
		final File sourceApk = resolveSourceApk();
		if (sourceApk == null) {
			aabStatus.setText("Build an APK first, then export a signed Play-ready .aab containing BundleConfig.pb, base/dex, base/res & base/manifest.");
		} else {
			aabStatus.setText("Ready from " + sourceApk.getName() + " (" + BuildToolsPaths.formatBytes(sourceApk.length()) + ") → " + ApkVault.VISIBLE_AAB_FOLDER_LABEL);
		}

		final MaterialButton btnExportAab = root.findViewById(R.id.rel_btn_export_aab);
		final MaterialButton btnShareAab = root.findViewById(R.id.rel_btn_share_aab);
		M3Ui.styleTonalButton(btnExportAab, th);
		M3Ui.styleOutlinedButton(btnShareAab, th);

		btnShareAab.setOnClickListener(v -> {
			if (lastExportedAab != null && lastExportedAab.isFile()) {
				ApkVault.shareBundle(act, lastExportedAab);
			}
		});

		btnExportAab.setOnClickListener(v -> {
			// Apply current alias/password inputs immediately so user doesn't have to close & reopen first
			cfg.alias = aliasIn.getText().toString().trim();
			String sp = storePassIn.getText().toString();
			String kp = keyPassIn.getText().toString();
			if (sp.length() > 0) ReleaseConfig.setSessionPasswords(sp, kp);
			cfg.save(act);

			if (sourceApk == null || !sourceApk.isFile()) {
				toast("Build an APK first before exporting .aab");
				return;
			}
			btnExportAab.setEnabled(false);
			btnExportAab.setText("Packaging .aab…");
			final Handler main = new Handler(Looper.getMainLooper());
			final String pkgName = resolvePackageName(projectDir, sourceApk);
			new Thread(() -> {
				try {
					final PcAabExporter.ExportResult res = PcAabExporter.exportFromProject(act, projectDir, sourceApk, pkgName);
					main.post(() -> {
						lastExportedAab = res.aabFile;
						btnExportAab.setEnabled(true);
						btnExportAab.setText("Export .aab");
						btnShareAab.setVisibility(View.VISIBLE);
						aabStatus.setTextColor(0xFF4ADE80);
						aabStatus.setText("Exported " + res.aabFile.getName() + " (" + BuildToolsPaths.formatBytes(res.aabFile.length())
								+ ", " + res.entryCount + " entries, signed with '" + res.alias + "')"
								+ (res.visiblePath != null ? "\nSaved to " + res.visiblePath : ""));
						toast("Play-ready .aab exported");
					});
				} catch (Exception ex) {
					main.post(() -> {
						btnExportAab.setEnabled(true);
						btnExportAab.setText("Export .aab");
						aabStatus.setTextColor(th.error);
						String msg = ex.getMessage() != null ? ex.getMessage() : "AAB export failed";
						aabStatus.setText(msg);
						toast(msg);
					});
				}
			}, "pc-aab-export").start();
		});

		sheet.add(root, 2).buttons("Cancel", "Save", () -> {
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

	private void openPresetWizardSheet() {
		Sheet wizard = new Sheet(act, th).title("Release Keystore Wizard", "2048-bit RSA · SHA256withRSA · Play-compatible PKCS12");
		final EditText wName = wizard.input("Keystore file (e.g. play-upload.p12)", "play-upload.p12");
		final EditText wAlias = wizard.input("Key alias", "upload");
		final EditText wPass = wizard.input("Password (min 6 chars)", "");
		wPass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
		final EditText wCn = wizard.input("Common Name (CN)", "Developer");
		final EditText wOrg = wizard.input("Organization (O)", "Pocket IDE Studio");
		final EditText wCountry = wizard.input("Country (2-letter code)", "US");
		final EditText wYears = wizard.input("Validity (years)", "25");

		wizard.label("Keystore Presets");
		LinearLayout presets = new LinearLayout(act);
		presets.setOrientation(LinearLayout.VERTICAL);

		final String[][] defs = {
				{"Google Play Upload Key", "Recommended for Play App Signing (.p12, 25y)", "play-upload.p12", "upload", "Play App Signing", "25"},
				{"Standard Release Key", "General Android APK/AAB signing (.p12, 25y)", "release.p12", "release", "Mobile Studio", "25"},
				{"Internal Enterprise Key", "Short-lived QA / internal distribution (10y)", "enterprise.p12", "enterprise", "Enterprise QA", "10"}
		};
		final TextView[] presetChips = new TextView[defs.length];
		final int[] sel = {0};
		for (int i = 0; i < defs.length; i++) {
			final int idx = i;
			TextView pc = M3Ui.makePillChip(act, th, defs[i][0] + " — " + defs[i][1], i == 0, v -> {
				sel[0] = idx;
				for (int j = 0; j < presetChips.length; j++) {
					M3Ui.stylePillChip(act, presetChips[j], th, j == idx);
				}
				wName.setText(defs[idx][2]);
				wAlias.setText(defs[idx][3]);
				wOrg.setText(defs[idx][4]);
				wYears.setText(defs[idx][5]);
				wPass.requestFocus();
			});
			pc.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
			presetChips[i] = pc;
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
			lp.bottomMargin = dp(6);
			presets.addView(pc, lp);
		}
		wizard.add(presets, 2);
		wizard.label("Certificate & Credentials");
		wizard.add(wName, 4);
		wizard.add(wAlias, 6);
		wizard.add(wPass, 6);
		wizard.add(wCn, 6);
		wizard.add(wOrg, 6);
		wizard.add(wCountry, 6);
		wizard.add(wYears, 6);

		wizard.buttons("Cancel", "Create Keystore", () -> {
			try {
				char[] pass = wPass.getText().toString().toCharArray();
				int yrs = 25;
				try { yrs = Integer.parseInt(wYears.getText().toString().trim()); } catch (Exception ignored) {}
				String al = wAlias.getText().toString().trim();
				if (al.isEmpty()) al = "release";
				File out = ReleaseConfig.generatePkcs12Keystore(
						act, wName.getText().toString(), al, pass, pass,
						wCn.getText().toString(), wOrg.getText().toString(), wCountry.getText().toString(), yrs);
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

	private File resolveSourceApk() {
		List<File> projApks = ApkInspectorUi.findApks(projectDir);
		if (!projApks.isEmpty()) return projApks.get(0);
		List<File> vaultApks = ApkVault.listApks(act);
		return vaultApks.isEmpty() ? null : vaultApks.get(0);
	}

	private static String resolvePackageName(File projectDir, File sourceApk) {
		if (projectDir != null) {
			File gradle = new File(projectDir, "app/build.gradle");
			if (!gradle.isFile()) gradle = new File(projectDir, "app/build.gradle.kts");
			if (gradle.isFile()) {
				String s = Fs.read(gradle);
				Matcher m = Pattern.compile("(?:namespace|applicationId)\\s*=?\\s*['\"]([^'\"]+)['\"]").matcher(s);
				if (m.find()) return m.group(1);
			}
			File mf = new File(projectDir, "app/src/main/AndroidManifest.xml");
			if (mf.isFile()) {
				String s = Fs.read(mf);
				Matcher m = Pattern.compile("package\\s*=\\s*\"([^\"]+)\"").matcher(s);
				if (m.find()) return m.group(1);
			}
		}
		if (sourceApk != null) {
			return sourceApk.getName().replaceAll("-(debug|release)\\.apk$", "").replace(".apk", "");
		}
		return "com.pocketide.app";
	}
}
