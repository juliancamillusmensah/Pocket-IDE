package com.pockide.environment;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Interactive REST API Tester sheet inside Pocket IDE.
 * Supports GET/POST/PUT/PATCH/DELETE, headers, JSON body, pretty response viewer,
 * saved request history, and Copy as Kotlin/Java code snippet.
 */
final class ApiTesterUi {
	private static final String PREFS = "pocketide_api_tester";
	private static final String KEY_HIST = "history";
	private static final String[] METHODS = {"GET", "POST", "PUT", "PATCH", "DELETE"};
	private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();

	private ApiTesterUi() {}

	static String prettyJson(String raw) {
		if (raw == null) return "";
		String t = raw.trim();
		try {
			if (t.startsWith("{")) return new JSONObject(t).toString(2);
			if (t.startsWith("[")) return new JSONArray(t).toString(2);
		} catch (Exception ignored) {}
		return raw;
	}

	static String toKotlinSnippet(String method, String url, String headers, String body) {
		StringBuilder sb = new StringBuilder();
		sb.append("val url = URL(\"").append(url.trim()).append("\")\n");
		sb.append("val conn = (url.openConnection() as HttpURLConnection).apply {\n");
		sb.append("    requestMethod = \"").append(method).append("\"\n");
		sb.append("    connectTimeout = 10000\n    readTimeout = 10000\n");
		if (headers != null && !headers.trim().isEmpty()) {
			for (String line : headers.split("\n")) {
				int col = line.indexOf(':');
				if (col > 0) {
					sb.append("    setRequestProperty(\"")
							.append(line.substring(0, col).trim()).append("\", \"")
							.append(line.substring(col + 1).trim()).append("\")\n");
				}
			}
		}
		if (body != null && !body.trim().isEmpty() && !"GET".equals(method) && !"DELETE".equals(method)) {
			sb.append("    doOutput = true\n");
			sb.append("    outputStream.use { it.write(\"\"\"").append(body.trim()).append("\"\"\".toByteArray()) }\n");
		}
		sb.append("}\n");
		sb.append("val code = conn.responseCode\n");
		sb.append("val response = (if (code in 200..299) conn.inputStream else conn.errorStream).bufferedReader().use { it.readText() }\n");
		return sb.toString();
	}

	static void show(final Activity act, final VTheme th) {
		final Sheet sh = new Sheet(act, th).title("REST API Tester", "Send HTTP requests & copy Kotlin code");
		final String[] method = {"GET"};

		HorizontalScrollView mhsv = new HorizontalScrollView(act);
		mhsv.setHorizontalScrollBarEnabled(false);
		LinearLayout mrow = new LinearLayout(act);
		final TextView[] mChips = new TextView[METHODS.length];
		for (int i = 0; i < METHODS.length; i++) {
			final String m = METHODS[i];
			TextView c = chip(act, th, m, m.equals(method[0]));
			c.setOnClickListener(v -> {
				method[0] = m;
				for (int k = 0; k < mChips.length; k++) styleChip(act, th, mChips[k], METHODS[k].equals(method[0]));
			});
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(act, 6);
			mChips[i] = c;
			mrow.addView(c, lp);
		}
		mhsv.addView(mrow);
		sh.add(mhsv, 8);

		final EditText urlIn = input(act, th, "https://jsonplaceholder.typicode.com/todos/1", "https://jsonplaceholder.typicode.com/todos/1");
		final EditText headersIn = input(act, th, "Headers (one per line: Key: Value)", "Accept: application/json");
		headersIn.setMinLines(2);
		final EditText bodyIn = input(act, th, "JSON body (for POST/PUT/PATCH)", "");
		bodyIn.setMinLines(2);

		sh.add(label(act, th, "Endpoint URL"), 2);
		sh.add(urlIn, 6);
		sh.add(label(act, th, "Headers"), 2);
		sh.add(headersIn, 6);
		sh.add(label(act, th, "Request Body"), 2);
		sh.add(bodyIn, 8);

		final TextView statusTv = new TextView(act);
		statusTv.setText("Ready to send request");
		statusTv.setTextSize(12);
		statusTv.setTypeface(Typeface.DEFAULT_BOLD);
		statusTv.setTextColor(th.muted);
		sh.add(statusTv, 4);

		ScrollView rScroll = new ScrollView(act);
		final TextView respTv = new TextView(act);
		respTv.setText("Response will appear here…");
		respTv.setTextColor(0xFF7EE787);
		respTv.setTypeface(Typeface.MONOSPACE);
		respTv.setTextSize(11.5f);
		respTv.setTextIsSelectable(true);
		respTv.setPadding(dp(act, 12), dp(act, 10), dp(act, 12), dp(act, 10));
		rScroll.setBackground(boxBg(act, 0xFF0E1117, dp(act, 12), 0x44888888));
		rScroll.addView(respTv);
		sh.add(rScroll, 8);
		rScroll.getLayoutParams().height = dp(act, 175);

		final Handler ui = new Handler(Looper.getMainLooper());
		sh.action(Ic.PLAY, "Send Request", "Executes live HTTP call on background thread", false, () -> {
			final String u = urlIn.getText().toString().trim();
			if (!u.startsWith("http://") && !u.startsWith("https://")) {
				Toast.makeText(act, "URL must start with http:// or https://", Toast.LENGTH_SHORT).show();
				return;
			}
			final String m = method[0];
			final String hdr = headersIn.getText().toString();
			final String bdy = bodyIn.getText().toString();
			statusTv.setTextColor(th.accent);
			statusTv.setText("Sending " + m + "…");
			respTv.setText("Waiting for response…");
			saveHistory(act, m, u);

			EXEC.execute(() -> {
				long t0 = System.currentTimeMillis();
				HttpURLConnection conn = null;
				try {
					conn = (HttpURLConnection) new URL(u).openConnection();
					conn.setRequestMethod(m);
					conn.setConnectTimeout(10000);
					conn.setReadTimeout(12000);
					for (String line : hdr.split("\n")) {
						int col = line.indexOf(':');
						if (col > 0) conn.setRequestProperty(line.substring(0, col).trim(), line.substring(col + 1).trim());
					}
					if (!"GET".equals(m) && !"DELETE".equals(m) && !bdy.trim().isEmpty()) {
						conn.setDoOutput(true);
						if (conn.getRequestProperty("Content-Type") == null) {
							conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
						}
						OutputStream os = conn.getOutputStream();
						try {
							os.write(bdy.getBytes(StandardCharsets.UTF_8));
						} finally {
							os.close();
						}
					}
					int code = conn.getResponseCode();
					InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
					StringBuilder sb = new StringBuilder();
					if (is != null) {
						BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
						try {
							String ln;
							while ((ln = br.readLine()) != null && sb.length() < 60000) sb.append(ln).append('\n');
						} finally {
							br.close();
						}
					}
					final long dt = System.currentTimeMillis() - t0;
					final int fCode = code;
					final String pretty = prettyJson(sb.toString());
					ui.post(() -> {
						statusTv.setTextColor(fCode >= 200 && fCode < 300 ? 0xFF4ADE80 : th.error);
						statusTv.setText("HTTP " + fCode + " · " + dt + " ms · " + pretty.length() + " chars");
						respTv.setTextColor(fCode >= 200 && fCode < 300 ? 0xFF7EE787 : 0xFFFF8080);
						respTv.setText(pretty.isEmpty() ? "(empty body)" : pretty);
					});
				} catch (final Exception e) {
					final long dt = System.currentTimeMillis() - t0;
					ui.post(() -> {
						statusTv.setTextColor(th.error);
						statusTv.setText("Request failed · " + dt + " ms");
						respTv.setTextColor(0xFFFF8080);
						respTv.setText(e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()));
					});
				} finally {
					if (conn != null) conn.disconnect();
				}
			});
		});

		sh.action(Ic.COPY, "Copy as Kotlin Code", "Ready-to-paste HttpURLConnection snippet", false, () -> {
			String code = toKotlinSnippet(method[0], urlIn.getText().toString(), headersIn.getText().toString(), bodyIn.getText().toString());
			ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
			if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Kotlin HTTP Request", code));
			Toast.makeText(act, "Copied Kotlin request code", Toast.LENGTH_SHORT).show();
		});

		sh.done("Close").show();
	}

	private static void saveHistory(Context ctx, String method, String url) {
		try {
			SharedPreferences sp = ctx.getSharedPreferences(PREFS, 0);
			JSONArray arr = new JSONArray(sp.getString(KEY_HIST, "[]"));
			JSONArray next = new JSONArray();
			JSONObject o = new JSONObject();
			o.put("method", method);
			o.put("url", url);
			next.put(o);
			for (int i = 0; i < arr.length() && next.length() < 12; i++) {
				JSONObject prev = arr.getJSONObject(i);
				if (!(method.equals(prev.optString("method")) && url.equals(prev.optString("url")))) {
					next.put(prev);
				}
			}
			sp.edit().putString(KEY_HIST, next.toString()).apply();
		} catch (Exception ignored) {}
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
		e.setTextColor(th.fg);
		e.setHintTextColor(th.muted);
		e.setTextSize(12.5f);
		e.setTypeface(Typeface.MONOSPACE);
		e.setPadding(dp(act, 10), dp(act, 8), dp(act, 10), dp(act, 8));
		e.setBackground(boxBg(act, th.surface, dp(act, 12), th.border));
		return e;
	}

	private static TextView chip(Activity act, VTheme th, String text, boolean on) {
		TextView t = new TextView(act);
		t.setText(text);
		t.setTextSize(11.5f);
		t.setGravity(Gravity.CENTER);
		t.setMinHeight(dp(act, 38));
		t.setPadding(dp(act, 12), dp(act, 6), dp(act, 12), dp(act, 6));
		styleChip(act, th, t, on);
		return t;
	}

	private static void styleChip(Activity act, VTheme th, TextView t, boolean on) {
		t.setTextColor(on ? th.onAccent : th.fg);
		t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
		t.setBackground(boxBg(act, on ? th.accent : th.surface, dp(act, 14), on ? 0 : th.border));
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
