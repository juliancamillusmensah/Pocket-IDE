package com.pockide.environment;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.Gravity;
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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Material Design 3 Visual AndroidManifest.xml and Permissions Editor sheet.
 * Safely toggles common Android permissions and application attributes without breaking XML structure.
 */
final class ManifestEditorUi {
	static final String[][] PERMISSIONS = {
			{"android.permission.INTERNET", "Internet Access", "Network requests & WebViews"},
			{"android.permission.ACCESS_NETWORK_STATE", "Network State", "Check Wi-Fi / offline status"},
			{"android.permission.CAMERA", "Camera", "Capture photos or scan QR codes"},
			{"android.permission.RECORD_AUDIO", "Microphone", "Voice input & audio recording"},
			{"android.permission.ACCESS_FINE_LOCATION", "Precise Location", "GPS maps & nearby search"},
			{"android.permission.POST_NOTIFICATIONS", "Notifications", "Send alerts on Android 13+"},
			{"android.permission.VIBRATE", "Vibrate", "Haptic feedback"},
			{"android.permission.BLUETOOTH_CONNECT", "Bluetooth", "Connect to wireless devices"},
			{"android.permission.READ_CONTACTS", "Contacts", "Pick user contacts"}
	};

	private ManifestEditorUi() {}

	static File findManifest(File project) {
		if (project == null) return null;
		File std = new File(project, "app/src/main/AndroidManifest.xml");
		if (std.isFile()) return std;
		File alt = new File(project, "AndroidManifest.xml");
		if (alt.isFile()) return alt;
		return null;
	}

	static boolean hasPermission(String xml, String perm) {
		if (xml == null || perm == null) return false;
		return xml.contains("\"" + perm + "\"") || xml.contains("'" + perm + "'");
	}

	static String setPermission(String xml, String perm, boolean enabled) {
		if (xml == null) return "";
		String linePat = "\\s*<uses-permission\\s+android:name\\s*=\\s*[\"']" + Pattern.quote(perm) + "[\"']\\s*/?>";
		String cleaned = xml.replaceAll(linePat, "");
		if (!enabled) return cleaned;
		if (hasPermission(cleaned, perm)) return cleaned;
		int appIdx = cleaned.indexOf("<application");
		String tag = "    <uses-permission android:name=\"" + perm + "\" />\n";
		if (appIdx > 0) {
			return cleaned.substring(0, appIdx) + tag + cleaned.substring(appIdx);
		}
		int close = cleaned.lastIndexOf("</manifest>");
		if (close > 0) return cleaned.substring(0, close) + tag + cleaned.substring(close);
		return cleaned;
	}

	static String readAttr(String xml, String attr) {
		if (xml == null) return "";
		Matcher m = Pattern.compile("android:" + Pattern.quote(attr) + "\\s*=\\s*\"([^\"]*)\"").matcher(xml);
		return m.find() ? m.group(1) : "";
	}

	static String setAppAttr(String xml, String attr, String value) {
		if (xml == null) return "";
		Pattern p = Pattern.compile("(<application\\b[^>]*?\\bandroid:" + Pattern.quote(attr) + "\\s*=\\s*\")[^\"]*(\")", Pattern.DOTALL);
		Matcher m = p.matcher(xml);
		if (m.find()) {
			return m.replaceFirst("$1" + Matcher.quoteReplacement(value) + "$2");
		}
		Pattern appOpen = Pattern.compile("(<application\\b)", Pattern.DOTALL);
		Matcher am = appOpen.matcher(xml);
		if (am.find()) {
			return am.replaceFirst("$1\n        android:" + attr + "=\"" + Matcher.quoteReplacement(value) + "\"");
		}
		return xml;
	}

	static void show(final Activity act, final VTheme th, final File project, final Runnable onSaved) {
		final File manifest = findManifest(project);
		if (manifest == null) {
			Toast.makeText(act, "No AndroidManifest.xml found in this project", Toast.LENGTH_SHORT).show();
			return;
		}
		String raw = Fs.read(manifest);
		final String initialXml = raw == null ? "" : raw;

		final Sheet sh = new Sheet(act, th).title("Manifest & Permissions", manifest.getName());
		View root = M3Ui.inflate(act, R.layout.sheet_manifest_editor_m3, null, false);
		sh.add(root, 4);

		MaterialCardView appCard = root.findViewById(R.id.manifest_app_card);
		MaterialCardView permsCard = root.findViewById(R.id.manifest_perms_card);
		MaterialDivider appDivider = root.findViewById(R.id.manifest_app_divider);
		M3Ui.styleCard(act, appCard, th, 14, false);
		M3Ui.styleCard(act, permsCard, th, 14, false);
		M3Ui.styleDivider(appDivider, th);

		TextView appTitle = root.findViewById(R.id.manifest_app_title);
		TextView labelHint = root.findViewById(R.id.manifest_label_hint);
		TextView clearTitle = root.findViewById(R.id.manifest_cleartext_title);
		TextView clearSub = root.findViewById(R.id.manifest_cleartext_sub);
		TextView permsTitle = root.findViewById(R.id.manifest_perms_title);
		appTitle.setTextColor(th.accent);
		labelHint.setTextColor(th.muted);
		clearTitle.setTextColor(th.fg);
		clearSub.setTextColor(th.muted);
		permsTitle.setTextColor(th.accent);

		final EditText labelIn = root.findViewById(R.id.manifest_label_input);
		labelIn.setText(readAttr(initialXml, "label"));
		M3Ui.styleInput(act, labelIn, th, 10);

		final MaterialSwitch clearSw = root.findViewById(R.id.manifest_cleartext_switch);
		clearSw.setChecked("true".equalsIgnoreCase(readAttr(initialXml, "usesCleartextTraffic")));
		M3Ui.styleSwitch(clearSw, th);

		LinearLayout permsList = root.findViewById(R.id.manifest_perms_list);
		final Map<String, MaterialSwitch> switches = new LinkedHashMap<String, MaterialSwitch>();
		for (int i = 0; i < PERMISSIONS.length; i++) {
			final String[] p = PERMISSIONS[i];
			LinearLayout row = new LinearLayout(act);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setMinimumHeight(M3Ui.dp(act, 52));
			row.setPadding(0, M3Ui.dp(act, 6), 0, M3Ui.dp(act, 6));

			LinearLayout info = new LinearLayout(act);
			info.setOrientation(LinearLayout.VERTICAL);
			info.setPadding(0, 0, M3Ui.dp(act, 10), 0);

			TextView name = new TextView(act);
			name.setText(p[1]);
			name.setTextColor(th.fg);
			name.setTextSize(13.5f);
			name.setTypeface(null, Typeface.BOLD);
			info.addView(name);

			TextView desc = new TextView(act);
			desc.setText(p[2]);
			desc.setTextColor(th.muted);
			desc.setTextSize(11.5f);
			info.addView(desc);
			row.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

			final MaterialSwitch sw = new MaterialSwitch(M3Ui.themedContext(act));
			sw.setContentDescription(p[1]);
			sw.setMinHeight(M3Ui.dp(act, 48));
			sw.setChecked(hasPermission(initialXml, p[0]));
			M3Ui.styleSwitch(sw, th);
			switches.put(p[0], sw);
			row.addView(sw);

			row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
			permsList.addView(row);

			if (i < PERMISSIONS.length - 1) {
				MaterialDivider div = new MaterialDivider(M3Ui.themedContext(act));
				M3Ui.styleDivider(div, th);
				permsList.addView(div);
			}
		}

		MaterialButton saveBtn = root.findViewById(R.id.manifest_save_btn);
		M3Ui.styleFilledButton(saveBtn, th);
		saveBtn.setOnClickListener(v -> {
			String updated = initialXml;
			String newLbl = labelIn.getText().toString().trim();
			if (!newLbl.isEmpty()) updated = setAppAttr(updated, "label", newLbl);
			updated = setAppAttr(updated, "usesCleartextTraffic", clearSw.isChecked() ? "true" : "false");
			for (Map.Entry<String, MaterialSwitch> e : switches.entrySet()) {
				updated = setPermission(updated, e.getKey(), e.getValue().isChecked());
			}
			Fs.write(manifest, updated);
			Toast.makeText(act, "AndroidManifest.xml saved", Toast.LENGTH_SHORT).show();
			if (onSaved != null) onSaved.run();
			sh.dismiss();
		});

		sh.done("Close").show();
	}
}
