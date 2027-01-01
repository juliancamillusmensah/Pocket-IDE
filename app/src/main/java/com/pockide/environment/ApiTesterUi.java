package com.pockide.environment;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Interactive Material Design 3 REST API Tester sheet inside Pocket IDE.
 * Supports GET/POST/PUT/PATCH/DELETE, headers, JSON body, pretty response viewer,
 * saved request collections, cURL import, and Copy as Kotlin code snippet.
 */
final class ApiTesterUi {
	private static final String PREFS = "pocketide_api_tester";
	private static final String KEY_HIST = "history";
	private static final String KEY_COLLECTION = "collection_v1";
	private static final String[] METHODS = {"GET", "POST", "PUT", "PATCH", "DELETE"};
	private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();

	static final class SavedRequest {
		final String id;
		final String name;
		final String method;
		final String url;
		final String headers;
		final String body;
		final long updatedAt;

		SavedRequest(String id, String name, String method, String url, String headers, String body, long updatedAt) {
			this.id = id == null ? "" : id;
			this.name = name == null ? "Untitled Request" : name;
			this.method = method == null ? "GET" : method;
			this.url = url == null ? "" : url;
			this.headers = headers == null ? "" : headers;
			this.body = body == null ? "" : body;
			this.updatedAt = updatedAt;
		}
	}

	static final class ParsedCurl {
		final String method;
		final String url;
		final String headers;
		final String body;

		ParsedCurl(String method, String url, String headers, String body) {
			this.method = method;
			this.url = url;
			this.headers = headers;
			this.body = body;
		}
	}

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

	static ParsedCurl parseCurl(String rawCmd) {
		if (rawCmd == null || rawCmd.trim().isEmpty()) {
			return new ParsedCurl("GET", "", "", "");
		}
		String joined = rawCmd.replaceAll("\\\\\\r?\\n", " ");
		List<String> tokens = tokenizeShell(joined);
		String explicitMethod = null;
		String url = "";
		StringBuilder headers = new StringBuilder();
		StringBuilder body = new StringBuilder();

		for (int i = 0; i < tokens.size(); i++) {
			String tok = tokens.get(i);
			if (i == 0 && "curl".equalsIgnoreCase(tok)) continue;
			if ("-X".equals(tok) || "--request".equals(tok)) {
				if (i + 1 < tokens.size()) explicitMethod = tokens.get(++i).trim().toUpperCase(Locale.ROOT);
			} else if (tok.startsWith("--request=")) {
				explicitMethod = tok.substring("--request=".length()).trim().toUpperCase(Locale.ROOT);
			} else if (tok.startsWith("-X") && tok.length() > 2) {
				explicitMethod = tok.substring(2).trim().toUpperCase(Locale.ROOT);
			} else if ("-H".equals(tok) || "--header".equals(tok)) {
				if (i + 1 < tokens.size()) {
					if (headers.length() > 0) headers.append('\n');
					headers.append(tokens.get(++i).trim());
				}
			} else if (tok.startsWith("--header=")) {
				if (headers.length() > 0) headers.append('\n');
				headers.append(tok.substring("--header=".length()).trim());
			} else if ("-A".equals(tok) || "--user-agent".equals(tok)) {
				if (i + 1 < tokens.size()) {
					if (headers.length() > 0) headers.append('\n');
					headers.append("User-Agent: ").append(tokens.get(++i).trim());
				}
			} else if ("-d".equals(tok) || "--data".equals(tok) || "--data-raw".equals(tok)
					|| "--data-binary".equals(tok) || "--data-urlencode".equals(tok)) {
				if (i + 1 < tokens.size()) {
					if (body.length() > 0) body.append('&');
					body.append(tokens.get(++i));
				}
			} else if (tok.startsWith("--data=") || tok.startsWith("--data-raw=") || tok.startsWith("--data-binary=")) {
				int eq = tok.indexOf('=');
				if (eq > 0) {
					if (body.length() > 0) body.append('&');
					body.append(tok.substring(eq + 1));
				}
			} else if ("--url".equals(tok)) {
				if (i + 1 < tokens.size()) url = tokens.get(++i).trim();
			} else if (tok.startsWith("--url=")) {
				url = tok.substring("--url=".length()).trim();
			} else if ("-G".equals(tok) || "--get".equals(tok)) {
				explicitMethod = "GET";
			} else if ("-L".equals(tok) || "--location".equals(tok) || "-i".equals(tok) || "-s".equals(tok)
					|| "--silent".equals(tok) || "-v".equals(tok) || "--verbose".equals(tok) || "-k".equals(tok)
					|| "--insecure".equals(tok) || "--compressed".equals(tok)) {
				// standalone flags with no argument
			} else if (tok.startsWith("-")) {
				// skip single-arg unknown flags such as -u user:pass or --connect-timeout 5 if followed by non-url
				if (!tok.contains("=") && i + 1 < tokens.size()) {
					String next = tokens.get(i + 1);
					if (!next.startsWith("http://") && !next.startsWith("https://") && !next.startsWith("-")) {
						i++;
					}
				}
			} else {
				if (url.isEmpty() || tok.startsWith("http://") || tok.startsWith("https://")) {
					url = tok.trim();
				}
			}
		}

		String finalBody = prettyJson(body.toString());
		String method = explicitMethod;
		if (method == null || method.isEmpty()) {
			method = finalBody.trim().isEmpty() ? "GET" : "POST";
		}
		return new ParsedCurl(method, url, headers.toString(), finalBody);
	}

	private static List<String> tokenizeShell(String input) {
		ArrayList<String> out = new ArrayList<String>();
		StringBuilder cur = new StringBuilder();
		boolean inSingle = false;
		boolean inDouble = false;
		boolean hasToken = false;

		for (int i = 0; i < input.length(); i++) {
			char c = input.charAt(i);
			if (inSingle) {
				if (c == '\'') {
					inSingle = false;
				} else {
					cur.append(c);
				}
				hasToken = true;
			} else if (inDouble) {
				if (c == '\\' && i + 1 < input.length()) {
					char nx = input.charAt(++i);
					cur.append(nx);
				} else if (c == '"') {
					inDouble = false;
				} else {
					cur.append(c);
				}
				hasToken = true;
			} else {
				if (Character.isWhitespace(c)) {
					if (hasToken) {
						out.add(cur.toString());
						cur.setLength(0);
						hasToken = false;
					}
				} else if (c == '\'') {
					inSingle = true;
					hasToken = true;
				} else if (c == '"') {
					inDouble = true;
					hasToken = true;
				} else if (c == '\\' && i + 1 < input.length()) {
					cur.append(input.charAt(++i));
					hasToken = true;
				} else {
					cur.append(c);
					hasToken = true;
				}
			}
		}
		if (hasToken) out.add(cur.toString());
		return out;
	}

	static List<SavedRequest> loadCollection(Context ctx) {
		ArrayList<SavedRequest> list = new ArrayList<SavedRequest>();
		if (ctx == null) return list;
		try {
			SharedPreferences sp = ctx.getSharedPreferences(PREFS, 0);
			JSONArray arr = new JSONArray(sp.getString(KEY_COLLECTION, "[]"));
			for (int i = 0; i < arr.length(); i++) {
				JSONObject o = arr.optJSONObject(i);
				if (o == null) continue;
				list.add(new SavedRequest(
						o.optString("id", "req_" + i),
						o.optString("name", "Untitled"),
						o.optString("method", "GET"),
						o.optString("url", ""),
						o.optString("headers", ""),
						o.optString("body", ""),
						o.optLong("updatedAt", 0L)));
			}
		} catch (Exception ignored) {}
		return list;
	}

	static void saveToCollection(Context ctx, SavedRequest req) {
		if (ctx == null || req == null) return;
		try {
			List<SavedRequest> existing = loadCollection(ctx);
			JSONArray next = new JSONArray();
			next.put(toJson(req));
			for (SavedRequest item : existing) {
				if (!req.id.isEmpty() && req.id.equals(item.id)) continue;
				if (req.method.equals(item.method) && req.url.equals(item.url) && req.name.equals(item.name)) continue;
				next.put(toJson(item));
				if (next.length() >= 40) break;
			}
			ctx.getSharedPreferences(PREFS, 0).edit().putString(KEY_COLLECTION, next.toString()).apply();
		} catch (Exception ignored) {}
	}

	static void deleteFromCollection(Context ctx, String id) {
		if (ctx == null || id == null) return;
		try {
			List<SavedRequest> existing = loadCollection(ctx);
			JSONArray next = new JSONArray();
			for (SavedRequest item : existing) {
				if (!id.equals(item.id)) next.put(toJson(item));
			}
			ctx.getSharedPreferences(PREFS, 0).edit().putString(KEY_COLLECTION, next.toString()).apply();
		} catch (Exception ignored) {}
	}

	private static JSONObject toJson(SavedRequest r) throws Exception {
		JSONObject o = new JSONObject();
		o.put("id", r.id);
		o.put("name", r.name);
		o.put("method", r.method);
		o.put("url", r.url);
		o.put("headers", r.headers);
		o.put("body", r.body);
		o.put("updatedAt", r.updatedAt);
		return o;
	}

	static void show(final Activity act, final VTheme th) {
		final Sheet sh = new Sheet(act, th).title("REST API Tester", "Send HTTP requests, import cURL & manage collections");
		final View root = M3Ui.inflate(act, R.layout.sheet_api_tester_m3, null, false);
		sh.add(root, 4);

		MaterialCardView toolsCard = root.findViewById(R.id.api_tools_card);
		MaterialCardView reqCard = root.findViewById(R.id.api_request_card);
		MaterialCardView respCard = root.findViewById(R.id.api_response_card);
		M3Ui.styleCard(act, toolsCard, th, 14, false);
		M3Ui.styleCard(act, reqCard, th, 14, false);
		M3Ui.styleCard(act, respCard, th, 14, false);

		MaterialButton importCurlBtn = root.findViewById(R.id.api_import_curl_btn);
		final MaterialButton collectionBtn = root.findViewById(R.id.api_collection_btn);
		MaterialButton saveBtn = root.findViewById(R.id.api_save_btn);
		MaterialButton sendBtn = root.findViewById(R.id.api_send_btn);
		MaterialButton copyKotlinBtn = root.findViewById(R.id.api_copy_kotlin_btn);

		M3Ui.styleOutlinedButton(importCurlBtn, th);
		M3Ui.styleTonalButton(collectionBtn, th);
		M3Ui.styleTonalButton(saveBtn, th);
		M3Ui.styleFilledButton(sendBtn, th);
		M3Ui.styleOutlinedButton(copyKotlinBtn, th);

		TextView urlLbl = root.findViewById(R.id.api_url_lbl);
		TextView hdrLbl = root.findViewById(R.id.api_headers_lbl);
		TextView bdyLbl = root.findViewById(R.id.api_body_lbl);
		urlLbl.setTextColor(th.accent);
		hdrLbl.setTextColor(th.accent);
		bdyLbl.setTextColor(th.accent);

		final EditText urlIn = root.findViewById(R.id.api_url_input);
		final EditText headersIn = root.findViewById(R.id.api_headers_input);
		final EditText bodyIn = root.findViewById(R.id.api_body_input);
		M3Ui.styleInput(act, urlIn, th, 10);
		M3Ui.styleInput(act, headersIn, th, 10);
		M3Ui.styleInput(act, bodyIn, th, 10);
		urlIn.setText("https://jsonplaceholder.typicode.com/todos/1");
		headersIn.setText("Accept: application/json");

		final TextView statusTv = root.findViewById(R.id.api_status_tv);
		final TextView respTv = root.findViewById(R.id.api_response_tv);
		statusTv.setTextColor(th.muted);

		final String[] method = {"GET"};
		LinearLayout mRow = root.findViewById(R.id.api_method_row);
		final Chip[] mChips = new Chip[METHODS.length];
		final Runnable refreshMethodChips = () -> {
			for (int k = 0; k < METHODS.length; k++) {
				M3Ui.styleChip(act, mChips[k], th, METHODS[k].equals(method[0]));
			}
		};
		for (int i = 0; i < METHODS.length; i++) {
			final String m = METHODS[i];
			Chip chip = M3Ui.makeChip(act, th, m, m.equals(method[0]), v -> {
				method[0] = m;
				refreshMethodChips.run();
			});
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = M3Ui.dp(act, 6);
			mChips[i] = chip;
			mRow.addView(chip, lp);
		}

		final Runnable refreshSavedCount = () -> {
			int count = loadCollection(act).size();
			collectionBtn.setText("Saved (" + count + ")");
		};
		refreshSavedCount.run();

		importCurlBtn.setOnClickListener(v -> showCurlImportSheet(act, th, parsed -> {
			method[0] = isKnownMethod(parsed.method) ? parsed.method : "GET";
			refreshMethodChips.run();
			if (!parsed.url.isEmpty()) urlIn.setText(parsed.url);
			headersIn.setText(parsed.headers);
			bodyIn.setText(parsed.body);
			Toast.makeText(act, "Imported " + method[0] + " request from cURL", Toast.LENGTH_SHORT).show();
		}));

		saveBtn.setOnClickListener(v -> {
			String curUrl = urlIn.getText().toString().trim();
			if (curUrl.isEmpty()) {
				Toast.makeText(act, "Enter an endpoint URL first", Toast.LENGTH_SHORT).show();
				return;
			}
			showSaveRequestSheet(act, th, method[0], curUrl, headersIn.getText().toString(), bodyIn.getText().toString(), refreshSavedCount);
		});

		collectionBtn.setOnClickListener(v -> showCollectionSheet(act, th, saved -> {
			method[0] = isKnownMethod(saved.method) ? saved.method : "GET";
			refreshMethodChips.run();
			urlIn.setText(saved.url);
			headersIn.setText(saved.headers);
			bodyIn.setText(saved.body);
			Toast.makeText(act, "Loaded: " + saved.name, Toast.LENGTH_SHORT).show();
		}, refreshSavedCount));

		final Handler ui = new Handler(Looper.getMainLooper());
		sendBtn.setOnClickListener(v -> {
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

		copyKotlinBtn.setOnClickListener(v -> {
			String code = toKotlinSnippet(method[0], urlIn.getText().toString(), headersIn.getText().toString(), bodyIn.getText().toString());
			ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
			if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Kotlin HTTP Request", code));
			Toast.makeText(act, "Copied Kotlin request code", Toast.LENGTH_SHORT).show();
		});

		sh.done("Close").show();
	}

	private interface CurlCallback {
		void onParsed(ParsedCurl parsed);
	}

	private interface SavedPick {
		void onPick(SavedRequest req);
	}

	private static boolean isKnownMethod(String m) {
		for (String item : METHODS) {
			if (item.equalsIgnoreCase(m)) return true;
		}
		return false;
	}

	private static void showCurlImportSheet(Activity act, VTheme th, CurlCallback cb) {
		Sheet sh = new Sheet(act, th).title("Import cURL Command", "Paste a cURL command to populate request fields");
		EditText curlIn = sh.input("curl -X POST https://api.example.com/items -H \"Authorization: Bearer ...\" -d '{\"name\":\"test\"}'", "");
		curlIn.setMinLines(4);
		curlIn.setTypeface(Typeface.MONOSPACE);
		sh.add(curlIn, 10);

		MaterialButton applyBtn = new MaterialButton(M3Ui.themedContext(act));
		applyBtn.setText("Parse & Fill Request");
		applyBtn.setMinHeight(M3Ui.dp(act, 48));
		M3Ui.styleFilledButton(applyBtn, th);
		applyBtn.setOnClickListener(v -> {
			String raw = curlIn.getText().toString().trim();
			if (raw.isEmpty()) {
				Toast.makeText(act, "Paste a cURL command first", Toast.LENGTH_SHORT).show();
				return;
			}
			ParsedCurl parsed = parseCurl(raw);
			cb.onParsed(parsed);
			sh.dismiss();
		});
		sh.add(applyBtn, 8);
		sh.done("Cancel").show();
	}

	private static void showSaveRequestSheet(Activity act, VTheme th, String method, String url, String headers, String body, Runnable onSaved) {
		Sheet sh = new Sheet(act, th).title("Save Request", method + " " + url);
		String defaultName = deriveRequestName(method, url);
		EditText nameIn = sh.input("Request name (e.g. Create User)", defaultName);
		sh.add(nameIn, 10);

		MaterialButton saveBtn = new MaterialButton(M3Ui.themedContext(act));
		saveBtn.setText("Save to Collection");
		saveBtn.setMinHeight(M3Ui.dp(act, 48));
		M3Ui.styleFilledButton(saveBtn, th);
		saveBtn.setOnClickListener(v -> {
			String name = nameIn.getText().toString().trim();
			if (name.isEmpty()) name = defaultName;
			String id = "req_" + System.currentTimeMillis();
			saveToCollection(act, new SavedRequest(id, name, method, url, headers, body, System.currentTimeMillis()));
			Toast.makeText(act, "Saved to collection: " + name, Toast.LENGTH_SHORT).show();
			if (onSaved != null) onSaved.run();
			sh.dismiss();
		});
		sh.add(saveBtn, 8);
		sh.done("Cancel").show();
	}

	private static void showCollectionSheet(Activity act, VTheme th, SavedPick onPick, Runnable onChanged) {
		Sheet sh = new Sheet(act, th).title("Saved Request Collections", "Tap a saved request to load it");
		LinearLayout container = new LinearLayout(act);
		container.setOrientation(LinearLayout.VERTICAL);
		sh.add(container, 6);

		final Runnable[] render = new Runnable[1];
		render[0] = () -> {
			container.removeAllViews();
			List<SavedRequest> items = loadCollection(act);
			if (items.isEmpty()) {
				MaterialCardView empty = new MaterialCardView(M3Ui.themedContext(act));
				M3Ui.styleCard(act, empty, th, 12, false);
				TextView tv = new TextView(act);
				tv.setText("No saved requests yet. Build a request or import cURL, then tap Save.");
				tv.setTextColor(th.muted);
				tv.setTextSize(13);
				tv.setPadding(M3Ui.dp(act, 14), M3Ui.dp(act, 14), M3Ui.dp(act, 14), M3Ui.dp(act, 14));
				empty.addView(tv);
				container.addView(empty);
				return;
			}
			for (SavedRequest item : items) {
				MaterialCardView card = new MaterialCardView(M3Ui.themedContext(act));
				M3Ui.styleCard(act, card, th, 12, false);
				card.setMinimumHeight(M3Ui.dp(act, 56));
				LinearLayout row = new LinearLayout(act);
				row.setOrientation(LinearLayout.HORIZONTAL);
				row.setPadding(M3Ui.dp(act, 12), M3Ui.dp(act, 10), M3Ui.dp(act, 10), M3Ui.dp(act, 10));

				LinearLayout info = new LinearLayout(act);
				info.setOrientation(LinearLayout.VERTICAL);
				TextView title = new TextView(act);
				title.setText(item.method + " · " + item.name);
				title.setTextColor(th.fg);
				title.setTextSize(13.5f);
				title.setTypeface(null, Typeface.BOLD);
				info.addView(title);

				TextView sub = new TextView(act);
				sub.setText(item.url);
				sub.setTextColor(th.muted);
				sub.setTextSize(11.5f);
				sub.setTypeface(Typeface.MONOSPACE);
				info.addView(sub);
				row.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

				MaterialButton delBtn = new MaterialButton(M3Ui.themedContext(act), null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
				delBtn.setText("Delete");
				delBtn.setTextSize(11.5f);
				delBtn.setMinHeight(M3Ui.dp(act, 48));
				M3Ui.styleOutlinedButton(delBtn, th);
				delBtn.setTextColor(th.error);
				delBtn.setOnClickListener(v -> {
					deleteFromCollection(act, item.id);
					if (onChanged != null) onChanged.run();
					render[0].run();
				});
				row.addView(delBtn);

				card.addView(row);
				card.setOnClickListener(v -> {
					onPick.onPick(item);
					sh.dismiss();
				});
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
				lp.bottomMargin = M3Ui.dp(act, 8);
				container.addView(card, lp);
			}
		};
		render[0].run();
		sh.done("Close").show();
	}

	private static String deriveRequestName(String method, String url) {
		try {
			URL u = new URL(url);
			String path = u.getPath();
			if (path == null || path.isEmpty() || "/".equals(path)) return method + " " + u.getHost();
			return method + " " + path;
		} catch (Exception e) {
			return method + " Request";
		}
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
}
