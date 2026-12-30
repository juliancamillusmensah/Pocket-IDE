package com.pockide.environment;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Visual AndroidManifest.xml and Permissions Editor sheet.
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

		sh.add(label(act, th, "Application Settings"), 4);
		final EditText labelIn = input(act, th, "App Label (e.g. @string/app_name)", readAttr(initialXml, "label"));
		sh.add(labelIn, 8);

		LinearLayout clearRow = new LinearLayout(act);
		clearRow.setGravity(Gravity.CENTER_VERTICAL);
		clearRow.setPadding(dp(act, 12), dp(act, 8), dp(act, 12), dp(act, 8));
		clearRow.setBackground(boxBg(act, th.surface, dp(act, 12), th.border));
		TextView clearTv = new TextView(act);
		clearTv.setText("Allow HTTP Cleartext Traffic\n(For local/dev API testing)");
		clearTv.setTextColor(th.fg);
		clearTv.setTextSize(13);
		clearRow.addView(clearTv, new LinearLayout.LayoutParams(0, -2, 1f));
		final Switch clearSw = new Switch(act);
		clearSw.setChecked("true".equalsIgnoreCase(readAttr(initialXml, "usesCleartextTraffic")));
		clearRow.addView(clearSw);
		sh.add(clearRow, 12);

		sh.add(label(act, th, "Permissions"), 4);
		final Map<String, CheckBox> checks = new LinkedHashMap<String, CheckBox>();
		for (String[] p : PERMISSIONS) {
			LinearLayout row = new LinearLayout(act);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setPadding(dp(act, 10), dp(act, 6), dp(act, 10), dp(act, 6));
			row.setBackground(boxBg(act, th.surface, dp(act, 12), th.border));

			CheckBox cb = new CheckBox(act);
			cb.setChecked(hasPermission(initialXml, p[0]));
			cb.setText(p[1] + "\n" + p[2]);
			cb.setTextColor(th.fg);
			cb.setTextSize(12.5f);
			checks.put(p[0], cb);
			row.addView(cb, new LinearLayout.LayoutParams(-1, -2));

			LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
			rlp.bottomMargin = dp(act, 6);
			sh.add(row, 6);
		}

		sh.action(Ic.SAVE, "Save AndroidManifest.xml", "Updates permissions & app attributes cleanly", false, () -> {
			String updated = initialXml;
			String newLbl = labelIn.getText().toString().trim();
			if (!newLbl.isEmpty()) updated = setAppAttr(updated, "label", newLbl);
			updated = setAppAttr(updated, "usesCleartextTraffic", clearSw.isChecked() ? "true" : "false");
			for (Map.Entry<String, CheckBox> e : checks.entrySet()) {
				updated = setPermission(updated, e.getKey(), e.getValue().isChecked());
			}
			Fs.write(manifest, updated);
			Toast.makeText(act, "AndroidManifest.xml saved", Toast.LENGTH_SHORT).show();
			if (onSaved != null) onSaved.run();
		});
		sh.done("Close").show();
	}

	private static TextView label(Activity act, VTheme th, String text) {
		TextView v = new TextView(act);
		v.setText(text);
		v.setTextSize(12);
		v.setTypeface(Typeface.DEFAULT_BOLD);
		v.setTextColor(th.accent);
		return v;
	}

	private static EditText input(Activity act, VTheme th, String hint, String val) {
		EditText e = new EditText(act);
		e.setHint(hint);
		e.setText(val);
		e.setSingleLine(true);
		e.setTextColor(th.fg);
		e.setHintTextColor(th.muted);
		e.setTextSize(13);
		e.setPadding(dp(act, 12), dp(act, 10), dp(act, 12), dp(act, 10));
		e.setBackground(boxBg(act, th.surface, dp(act, 12), th.border));
		return e;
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
