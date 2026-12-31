package com.pockide.environment;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Model Context Protocol (MCP) manager and JSON-RPC 2.0 client.
 * Supports HTTP / Streamable HTTP URLs, SSE endpoints, standard mcpServers / servers JSON configs,
 * raw JSON server objects/arrays, stdio configs (with optional HTTP bridge URL), and live tool discovery/execution.
 */
final class McpManager {
	static final String TRANSPORT_HTTP = "http";
	static final String TRANSPORT_SSE = "sse";
	static final String TRANSPORT_STDIO = "stdio";

	private static final String PREF = "pockide_mcp";
	private static final String KEY_SERVERS = "servers_v1";
	private static final AtomicInteger RPC_ID = new AtomicInteger(100);

	static final class McpTool {
		String name = "";
		String description = "";
		String inputSchemaJson = "{\"type\":\"object\",\"properties\":{}}";

		JSONObject toJson() throws JSONException {
			return new JSONObject()
					.put("name", name)
					.put("description", description)
					.put("inputSchema", new JSONObject(
							inputSchemaJson == null || inputSchemaJson.trim().isEmpty()
									? "{\"type\":\"object\",\"properties\":{}}"
									: inputSchemaJson));
		}

		static McpTool fromJson(JSONObject o) {
			McpTool t = new McpTool();
			t.name = o.optString("name", "");
			t.description = o.optString("description", "");
			JSONObject sc = o.optJSONObject("inputSchema");
			if (sc == null) sc = o.optJSONObject("parameters");
			t.inputSchemaJson = sanitizeSchema(sc).toString();
			return t;
		}
	}

	static final class McpServer {
		String id = "";
		String name = "";
		String transport = TRANSPORT_HTTP;
		String url = "";
		final LinkedHashMap<String, String> headers = new LinkedHashMap<String, String>();
		String command = "";
		final ArrayList<String> args = new ArrayList<String>();
		final LinkedHashMap<String, String> env = new LinkedHashMap<String, String>();
		boolean enabled = true;
		String lastStatus = "idle";
		String lastError = "";
		long lastCheckedMs;
		final ArrayList<McpTool> tools = new ArrayList<McpTool>();

		boolean hasRemoteEndpoint() {
			return url != null && (url.trim().startsWith("http://") || url.trim().startsWith("https://"));
		}

		String endpointSummary() {
			if (hasRemoteEndpoint()) return url.trim();
			if (command != null && !command.trim().isEmpty()) {
				StringBuilder sb = new StringBuilder(command.trim());
				for (String a : args) sb.append(' ').append(a);
				return sb.toString();
			}
			return "No endpoint configured";
		}

		String headersAsJsonText() {
			try {
				JSONObject o = new JSONObject();
				for (Map.Entry<String, String> e : headers.entrySet()) o.put(e.getKey(), e.getValue());
				return o.length() == 0 ? "" : o.toString(2);
			} catch (Exception e) {
				return "";
			}
		}

		JSONObject toJson() throws JSONException {
			JSONObject o = new JSONObject();
			o.put("id", id);
			o.put("name", name);
			o.put("transport", transport);
			o.put("url", url);
			JSONObject h = new JSONObject();
			for (Map.Entry<String, String> e : headers.entrySet()) h.put(e.getKey(), e.getValue());
			o.put("headers", h);
			o.put("command", command);
			JSONArray ar = new JSONArray();
			for (String a : args) ar.put(a);
			o.put("args", ar);
			JSONObject ev = new JSONObject();
			for (Map.Entry<String, String> e : env.entrySet()) ev.put(e.getKey(), e.getValue());
			o.put("env", ev);
			o.put("enabled", enabled);
			o.put("lastStatus", lastStatus);
			o.put("lastError", lastError);
			o.put("lastCheckedMs", lastCheckedMs);
			JSONArray tl = new JSONArray();
			for (McpTool t : tools) tl.put(t.toJson());
			o.put("tools", tl);
			return o;
		}

		static McpServer fromJson(JSONObject o) {
			McpServer s = new McpServer();
			s.id = o.optString("id", newId());
			s.name = o.optString("name", "MCP Server");
			s.transport = normalizeTransport(o.optString("transport", o.optString("type", "")),
					o.optString("url", ""), o.optString("command", ""));
			s.url = o.optString("url", "");
			JSONObject h = o.optJSONObject("headers");
			if (h != null) {
				Iterator<String> it = h.keys();
				while (it.hasNext()) {
					String k = it.next();
					s.headers.put(k, h.optString(k, ""));
				}
			}
			s.command = o.optString("command", "");
			JSONArray ar = o.optJSONArray("args");
			if (ar != null) {
				for (int i = 0; i < ar.length(); i++) s.args.add(ar.optString(i, ""));
			}
			JSONObject ev = o.optJSONObject("env");
			if (ev != null) {
				Iterator<String> it = ev.keys();
				while (it.hasNext()) {
					String k = it.next();
					s.env.put(k, ev.optString(k, ""));
				}
			}
			s.enabled = o.optBoolean("enabled", true);
			s.lastStatus = o.optString("lastStatus", "idle");
			s.lastError = o.optString("lastError", "");
			s.lastCheckedMs = o.optLong("lastCheckedMs", 0L);
			JSONArray tl = o.optJSONArray("tools");
			if (tl != null) {
				for (int i = 0; i < tl.length(); i++) {
					JSONObject to = tl.optJSONObject(i);
					if (to != null) s.tools.add(McpTool.fromJson(to));
				}
			}
			return s;
		}
	}

	static final class ParseResult {
		final ArrayList<McpServer> servers = new ArrayList<McpServer>();
		String error = "";
	}

	static final class ConnectResult {
		boolean ok;
		String message = "";
		int toolCount;
		int resourceCount;
	}

	static final class Preset {
		final String title, subtitle, transport, url, headersHint;

		Preset(String title, String subtitle, String transport, String url, String headersHint) {
			this.title = title;
			this.subtitle = subtitle;
			this.transport = transport;
			this.url = url;
			this.headersHint = headersHint;
		}
	}

	static final Preset[] PRESETS = {
			new Preset("Context7 Docs MCP", "Up-to-date Android, Kotlin & library docs over Streamable HTTP",
					TRANSPORT_HTTP, "https://mcp.context7.com/mcp", ""),
			new Preset("DeepWiki MCP", "Query public GitHub repository docs & architecture via SSE/HTTP",
					TRANSPORT_HTTP, "https://mcp.deepwiki.com/mcp", ""),
			new Preset("GitHub Copilot MCP", "Remote GitHub issues, PRs & code search (add Bearer PAT header)",
					TRANSPORT_HTTP, "https://api.githubcopilot.com/mcp/", "{\"Authorization\":\"Bearer YOUR_GITHUB_TOKEN\"}"),
			new Preset("Local Termux / Bridge MCP", "Connect a local stdio MCP server bridged via mcp-proxy",
					TRANSPORT_HTTP, "http://127.0.0.1:8080/mcp", "")
	};

	private McpManager() {}

	// ------------------------------------------------------------------ persistence

	static SharedPreferences prefs(Context ctx) {
		return ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
	}

	static List<McpServer> load(Context ctx) {
		ArrayList<McpServer> list = new ArrayList<McpServer>();
		if (ctx == null) return list;
		String raw = prefs(ctx).getString(KEY_SERVERS, "[]");
		try {
			JSONArray arr = new JSONArray(raw);
			for (int i = 0; i < arr.length(); i++) {
				JSONObject o = arr.optJSONObject(i);
				if (o != null) list.add(McpServer.fromJson(o));
			}
		} catch (Exception ignored) {
		}
		return list;
	}

	static void save(Context ctx, List<McpServer> servers) {
		if (ctx == null) return;
		JSONArray arr = new JSONArray();
		for (McpServer s : servers) {
			try {
				arr.put(s.toJson());
			} catch (Exception ignored) {
			}
		}
		prefs(ctx).edit().putString(KEY_SERVERS, arr.toString()).apply();
	}

	static void upsert(Context ctx, McpServer server) {
		if (server.id == null || server.id.trim().isEmpty()) server.id = newId();
		List<McpServer> list = load(ctx);
		boolean replaced = false;
		for (int i = 0; i < list.size(); i++) {
			if (list.get(i).id.equals(server.id)) {
				list.set(i, server);
				replaced = true;
				break;
			}
		}
		if (!replaced) list.add(server);
		save(ctx, list);
	}

	static void remove(Context ctx, String id) {
		List<McpServer> list = load(ctx);
		for (int i = list.size() - 1; i >= 0; i--) {
			if (list.get(i).id.equals(id)) list.remove(i);
		}
		save(ctx, list);
	}

	static int enabledCount(Context ctx) {
		int c = 0;
		for (McpServer s : load(ctx)) if (s.enabled) c++;
		return c;
	}

	static int totalToolCount(Context ctx) {
		int c = 0;
		for (McpServer s : load(ctx)) if (s.enabled) c += s.tools.size();
		return c;
	}

	// ------------------------------------------------------------------ flexible link & JSON parser

	/**
	 * Accepts ANY MCP input:
	 * 1) Direct HTTP/HTTPS/SSE URL link
	 * 2) Claude / Cursor / Windsurf {"mcpServers": {...}} JSON
	 * 3) VS Code {"servers": {...}} JSON
	 * 4) Single server JSON object {"url": ...} or {"command": ..., "args": [...]}
	 * 5) JSON array of server objects or URLs
	 * 6) CLI command snippet (npx / uvx / node / docker / curl)
	 */
	static ParseResult parseFlexible(String raw, String fallbackName) {
		ParseResult res = new ParseResult();
		String text = raw == null ? "" : raw.trim();
		if (text.isEmpty()) {
			res.error = "Paste an MCP URL link, mcpServers JSON, or command.";
			return res;
		}
		// Strip markdown code fences if the user copied JSON from docs or chat
		if (text.startsWith("```")) {
			int nl = text.indexOf('\n');
			if (nl > 0) text = text.substring(nl + 1);
			if (text.endsWith("```")) text = text.substring(0, text.length() - 3).trim();
		}

		if (text.startsWith("{")) {
			try {
				JSONObject root = new JSONObject(text);
				JSONObject map = root.optJSONObject("mcpServers");
				if (map == null) map = root.optJSONObject("servers");
				if (map != null) {
					Iterator<String> it = map.keys();
					while (it.hasNext()) {
						String name = it.next();
						JSONObject cfg = map.optJSONObject(name);
						if (cfg != null) res.servers.add(fromConfigObject(name, cfg));
					}
					if (res.servers.isEmpty()) res.error = "No server entries found inside mcpServers/servers.";
					return res;
				}
				if (root.has("url") || root.has("serverUrl") || root.has("uri") || root.has("command")) {
					res.servers.add(fromConfigObject(fallbackName, root));
					return res;
				}
				// Maybe the user pasted {"github": {"url": "..."}} without outer mcpServers wrapper
				Iterator<String> topKeys = root.keys();
				while (topKeys.hasNext()) {
					String k = topKeys.next();
					Object val = root.opt(k);
					if (val instanceof JSONObject) {
						JSONObject sub = (JSONObject) val;
						if (sub.has("url") || sub.has("serverUrl") || sub.has("uri") || sub.has("command")) {
							res.servers.add(fromConfigObject(k, sub));
						}
					}
				}
				if (!res.servers.isEmpty()) return res;
				res.error = "JSON object needs a url/serverUrl, command, or mcpServers map.";
				return res;
			} catch (JSONException e) {
				res.error = "Invalid JSON: " + e.getMessage();
				return res;
			}
		}

		if (text.startsWith("[")) {
			try {
				JSONArray arr = new JSONArray(text);
				for (int i = 0; i < arr.length(); i++) {
					Object item = arr.opt(i);
					if (item instanceof JSONObject) {
						res.servers.add(fromConfigObject(fallbackName, (JSONObject) item));
					} else if (item instanceof String) {
						ParseResult sub = parseFlexible((String) item, fallbackName);
						res.servers.addAll(sub.servers);
					}
				}
				if (res.servers.isEmpty()) res.error = "JSON array contained no valid MCP servers.";
				return res;
			} catch (JSONException e) {
				res.error = "Invalid JSON array: " + e.getMessage();
				return res;
			}
		}

		// Multi-line or single URL links
		String[] lines = text.split("\\r?\\n");
		if (lines.length > 1) {
			boolean allUrls = true;
			for (String line : lines) {
				String ln = line.trim();
				if (ln.isEmpty() || ln.startsWith("#")) continue;
				if (!(ln.startsWith("http://") || ln.startsWith("https://"))) {
					allUrls = false;
					break;
				}
			}
			if (allUrls) {
				for (String line : lines) {
					String ln = line.trim();
					if (ln.isEmpty() || ln.startsWith("#")) continue;
					res.servers.add(fromUrl(ln, fallbackName));
				}
				if (!res.servers.isEmpty()) return res;
			}
		}

		if (text.startsWith("http://") || text.startsWith("https://")) {
			res.servers.add(fromUrl(text, fallbackName));
			return res;
		}

		// CLI / curl / npx / uvx command snippet
		List<String> tokens = splitCommandLine(text);
		if (!tokens.isEmpty()) {
			// Check if it's a curl/URL command containing an http(s) URL
			String detectedUrl = null;
			for (String tk : tokens) {
				if (tk.startsWith("http://") || tk.startsWith("https://")) {
					detectedUrl = tk;
					break;
				}
			}
			if ("curl".equalsIgnoreCase(tokens.get(0)) && detectedUrl != null) {
				McpServer s = fromUrl(detectedUrl, fallbackName);
				for (int i = 0; i < tokens.size() - 1; i++) {
					String tk = tokens.get(i);
					if ("-H".equals(tk) || "--header".equals(tk)) {
						String hv = tokens.get(i + 1);
						int ci = hv.indexOf(':');
						if (ci > 0) s.headers.put(hv.substring(0, ci).trim(), hv.substring(ci + 1).trim());
					}
				}
				res.servers.add(s);
				return res;
			}
			McpServer s = new McpServer();
			s.id = newId();
			s.transport = TRANSPORT_STDIO;
			s.command = tokens.get(0);
			for (int i = 1; i < tokens.size(); i++) s.args.add(tokens.get(i));
			s.name = (fallbackName != null && !fallbackName.trim().isEmpty())
					? fallbackName.trim()
					: deriveStdioName(s.command, s.args);
			s.lastStatus = "stdio_unbridged";
			res.servers.add(s);
			return res;
		}

		res.error = "Unsupported MCP input format.";
		return res;
	}

	private static McpServer fromUrl(String url, String fallbackName) {
		McpServer s = new McpServer();
		s.id = newId();
		s.url = url.trim();
		s.transport = normalizeTransport("", s.url, "");
		s.name = (fallbackName != null && !fallbackName.trim().isEmpty()) ? fallbackName.trim() : deriveHostName(s.url);
		return s;
	}

	private static McpServer fromConfigObject(String keyName, JSONObject o) {
		McpServer s = new McpServer();
		s.id = o.optString("id", "").trim();
		if (s.id.isEmpty()) s.id = newId();
		String url = firstNonEmpty(o.optString("url", ""), o.optString("serverUrl", ""), o.optString("uri", ""));
		s.url = url.trim();
		s.command = o.optString("command", "").trim();
		JSONArray ar = o.optJSONArray("args");
		if (ar != null) {
			for (int i = 0; i < ar.length(); i++) {
				String a = ar.optString(i, "").trim();
				if (!a.isEmpty()) s.args.add(a);
			}
		}
		JSONObject hdrs = o.optJSONObject("headers");
		if (hdrs != null) {
			Iterator<String> it = hdrs.keys();
			while (it.hasNext()) {
				String k = it.next();
				s.headers.put(k, hdrs.optString(k, ""));
			}
		}
		JSONObject ev = o.optJSONObject("env");
		if (ev != null) {
			Iterator<String> it = ev.keys();
			while (it.hasNext()) {
				String k = it.next();
				s.env.put(k, ev.optString(k, ""));
			}
		}
		String rawType = firstNonEmpty(o.optString("type", ""), o.optString("transport", ""));
		s.transport = normalizeTransport(rawType, s.url, s.command);
		s.enabled = !o.optBoolean("disabled", false) && o.optBoolean("enabled", true);
		String explicitName = o.optString("name", "").trim();
		if (!explicitName.isEmpty()) s.name = explicitName;
		else if (keyName != null && !keyName.trim().isEmpty()) s.name = keyName.trim();
		else if (s.hasRemoteEndpoint()) s.name = deriveHostName(s.url);
		else s.name = deriveStdioName(s.command, s.args);
		if (TRANSPORT_STDIO.equals(s.transport) && !s.hasRemoteEndpoint()) {
			s.lastStatus = "stdio_unbridged";
		}
		return s;
	}

	static String exportConfigJson(List<McpServer> servers) {
		try {
			JSONObject root = new JSONObject();
			JSONObject map = new JSONObject();
			for (McpServer s : servers) {
				JSONObject entry = new JSONObject();
				entry.put("type", s.transport);
				if (s.hasRemoteEndpoint()) entry.put("url", s.url);
				if (!s.headers.isEmpty()) {
					JSONObject h = new JSONObject();
					for (Map.Entry<String, String> e : s.headers.entrySet()) h.put(e.getKey(), e.getValue());
					entry.put("headers", h);
				}
				if (s.command != null && !s.command.trim().isEmpty()) {
					entry.put("command", s.command);
					JSONArray a = new JSONArray();
					for (String arg : s.args) a.put(arg);
					entry.put("args", a);
				}
				if (!s.env.isEmpty()) {
					JSONObject ev = new JSONObject();
					for (Map.Entry<String, String> e : s.env.entrySet()) ev.put(e.getKey(), e.getValue());
					entry.put("env", ev);
				}
				if (!s.enabled) entry.put("disabled", true);
				String key = (s.name == null || s.name.trim().isEmpty()) ? s.id : s.name.trim();
				while (map.has(key)) key += "_2";
				map.put(key, entry);
			}
			root.put("mcpServers", map);
			return root.toString(2).replace("\\/", "/");
		} catch (Exception e) {
			return "{\n  \"mcpServers\": {}\n}";
		}
	}

	static Map<String, String> parseHeadersText(String raw) {
		LinkedHashMap<String, String> out = new LinkedHashMap<String, String>();
		if (raw == null || raw.trim().isEmpty()) return out;
		String t = raw.trim();
		if (t.startsWith("{")) {
			try {
				JSONObject o = new JSONObject(t);
				Iterator<String> it = o.keys();
				while (it.hasNext()) {
					String k = it.next();
					String v = o.optString(k, "").trim();
					if (!k.trim().isEmpty() && !v.isEmpty()) out.put(k.trim(), v);
				}
				return out;
			} catch (Exception ignored) {
			}
		}
		for (String line : t.split("\\r?\\n")) {
			int sep = line.indexOf(':');
			if (sep < 0) sep = line.indexOf('=');
			if (sep > 0) {
				String k = line.substring(0, sep).trim();
				String v = line.substring(sep + 1).trim();
				if (!k.isEmpty() && !v.isEmpty()) out.put(k, v);
			}
		}
		return out;
	}

	// ------------------------------------------------------------------ live MCP JSON-RPC 2.0 client

	static ConnectResult connectAndDiscover(Context ctx, McpServer server) {
		ConnectResult cr = new ConnectResult();
		if (server == null) {
			cr.message = "Missing server config";
			return cr;
		}
		if (!server.hasRemoteEndpoint()) {
			server.lastCheckedMs = System.currentTimeMillis();
			if (TRANSPORT_STDIO.equals(server.transport)) {
				server.lastStatus = "stdio_unbridged";
				server.lastError = "Stdio config saved. Add an HTTP/SSE bridge URL (e.g. mcp-proxy) to invoke from Android.";
				cr.ok = false;
				cr.message = server.lastError;
			} else {
				server.lastStatus = "error";
				server.lastError = "URL must start with http:// or https://";
				cr.ok = false;
				cr.message = server.lastError;
			}
			upsert(ctx, server);
			return cr;
		}

		try {
			List<McpTool> discovered = new ArrayList<McpTool>();
			int resCount = 0;
			boolean preferSse = TRANSPORT_SSE.equals(server.transport);
			if (preferSse) {
				SseClient sse = new SseClient(server);
				try {
					sse.open();
					sse.rpc("initialize", initParams());
					sse.notify("notifications/initialized", new JSONObject());
					discovered.addAll(parseToolsResult(sse.rpc("tools/list", new JSONObject())));
					resCount = safeResourcesCount(sse);
				} finally {
					sse.close();
				}
			} else {
				HttpClient http = new HttpClient(server);
				try {
					http.rpc("initialize", initParams());
					http.notify("notifications/initialized", new JSONObject());
					discovered.addAll(parseToolsResult(http.rpc("tools/list", new JSONObject())));
					resCount = safeResourcesCountHttp(http);
				} catch (SseFallbackException fallback) {
					// Endpoint expects GET SSE + POST messages handshake
					SseClient sse = new SseClient(server);
					try {
						sse.open();
						sse.rpc("initialize", initParams());
						sse.notify("notifications/initialized", new JSONObject());
						discovered.addAll(parseToolsResult(sse.rpc("tools/list", new JSONObject())));
						resCount = safeResourcesCount(sse);
						server.transport = TRANSPORT_SSE;
					} finally {
						sse.close();
					}
				}
			}

			server.tools.clear();
			server.tools.addAll(discovered);
			server.lastStatus = "connected";
			server.lastError = "";
			server.lastCheckedMs = System.currentTimeMillis();
			upsert(ctx, server);
			cr.ok = true;
			cr.toolCount = discovered.size();
			cr.resourceCount = resCount;
			cr.message = "Connected · " + discovered.size() + (discovered.size() == 1 ? " tool" : " tools")
					+ (resCount > 0 ? " · " + resCount + " resources" : "");
			return cr;
		} catch (Exception e) {
			server.lastStatus = "error";
			server.lastError = e.getMessage() == null ? e.toString() : e.getMessage();
			server.lastCheckedMs = System.currentTimeMillis();
			upsert(ctx, server);
			cr.ok = false;
			cr.message = server.lastError;
			return cr;
		}
	}

	static String callTool(McpServer server, String toolName, JSONObject arguments) throws Exception {
		if (server == null) throw new Exception("MCP server not found");
		if (!server.hasRemoteEndpoint()) {
			throw new Exception("Server '" + server.name + "' has no HTTP/SSE endpoint URL.");
		}
		JSONObject params = new JSONObject()
				.put("name", toolName)
				.put("arguments", arguments == null ? new JSONObject() : arguments);

		JSONObject result;
		if (TRANSPORT_SSE.equals(server.transport)) {
			SseClient sse = new SseClient(server);
			try {
				sse.open();
				sse.rpc("initialize", initParams());
				sse.notify("notifications/initialized", new JSONObject());
				result = sse.rpc("tools/call", params);
			} finally {
				sse.close();
			}
		} else {
			HttpClient http = new HttpClient(server);
			try {
				http.rpc("initialize", initParams());
				http.notify("notifications/initialized", new JSONObject());
				result = http.rpc("tools/call", params);
			} catch (SseFallbackException fallback) {
				SseClient sse = new SseClient(server);
				try {
					sse.open();
					sse.rpc("initialize", initParams());
					sse.notify("notifications/initialized", new JSONObject());
					result = sse.rpc("tools/call", params);
				} finally {
					sse.close();
				}
			}
		}
		return formatToolCallResult(result);
	}

	static String formatToolCallResult(JSONObject result) {
		if (result == null) return "(empty MCP result)";
		boolean isError = result.optBoolean("isError", false);
		JSONArray content = result.optJSONArray("content");
		StringBuilder sb = new StringBuilder();
		if (isError) sb.append("MCP Tool Error:\n");
		if (content != null && content.length() > 0) {
			for (int i = 0; i < content.length(); i++) {
				JSONObject item = content.optJSONObject(i);
				if (item == null) continue;
				if (sb.length() > 0 && !sb.toString().endsWith("\n")) sb.append('\n');
				String type = item.optString("type", "text");
				if ("text".equals(type)) {
					sb.append(item.optString("text", ""));
				} else if ("resource".equals(type)) {
					JSONObject r = item.optJSONObject("resource");
					sb.append(r != null ? r.optString("text", r.toString()) : item.toString());
				} else {
					sb.append(item.toString());
				}
			}
		} else {
			sb.append(result.toString());
		}
		return sb.toString();
	}

	// ------------------------------------------------------------------ AI Agent tool schema bridge

	static final class AgentToolBinding {
		final String agentName;
		final McpServer server;
		final McpTool tool;

		AgentToolBinding(String agentName, McpServer server, McpTool tool) {
			this.agentName = agentName;
			this.server = server;
			this.tool = tool;
		}
	}

	static List<AgentToolBinding> activeAgentTools(Context ctx) {
		ArrayList<AgentToolBinding> out = new ArrayList<AgentToolBinding>();
		if (ctx == null) return out;
		for (McpServer s : load(ctx)) {
			if (!s.enabled || !s.hasRemoteEndpoint()) continue;
			for (McpTool t : s.tools) {
				if (t.name == null || t.name.trim().isEmpty()) continue;
				out.add(new AgentToolBinding(agentToolName(s, t), s, t));
			}
		}
		return out;
	}

	static String agentToolName(McpServer s, McpTool t) {
		String sSlug = sanitizeSlug(s == null ? "srv" : s.name, 16);
		String tSlug = sanitizeSlug(t == null ? "tool" : t.name, 38);
		String full = "mcp__" + sSlug + "__" + tSlug;
		return full.length() > 64 ? full.substring(0, 64) : full;
	}

	static void appendAgentTools(Context ctx, JSONArray toolsArray) {
		for (AgentToolBinding b : activeAgentTools(ctx)) {
			try {
				JSONObject fn = new JSONObject();
				fn.put("name", b.agentName);
				String desc = b.tool.description == null ? "" : b.tool.description.trim();
				fn.put("description", "[MCP: " + b.server.name + "] " + (desc.isEmpty() ? b.tool.name : desc));
				fn.put("parameters", sanitizeSchema(new JSONObject(b.tool.inputSchemaJson)));
				toolsArray.put(new JSONObject().put("type", "function").put("function", fn));
			} catch (Exception ignored) {
			}
		}
	}

	static AgentToolBinding findBinding(Context ctx, String agentToolName) {
		for (AgentToolBinding b : activeAgentTools(ctx)) {
			if (b.agentName.equals(agentToolName)) return b;
		}
		return null;
	}

	// ------------------------------------------------------------------ Streamable HTTP & SSE transports

	private static final class SseFallbackException extends Exception {
		SseFallbackException(String msg) { super(msg); }
	}

	private static final class HttpClient {
		private final McpServer server;
		private String sessionId = "";

		HttpClient(McpServer server) {
			this.server = server;
		}

		JSONObject rpc(String method, JSONObject params) throws Exception {
			int id = RPC_ID.incrementAndGet();
			JSONObject req = new JSONObject()
					.put("jsonrpc", "2.0")
					.put("id", id)
					.put("method", method)
					.put("params", params == null ? new JSONObject() : params);
			HttpURLConnection c = null;
			try {
				c = (HttpURLConnection) new URL(server.url.trim()).openConnection();
				c.setConnectTimeout(15000);
				c.setReadTimeout(45000);
				c.setRequestMethod("POST");
				c.setDoOutput(true);
				c.setRequestProperty("Content-Type", "application/json");
				c.setRequestProperty("Accept", "application/json, text/event-stream");
				if (!sessionId.isEmpty()) c.setRequestProperty("Mcp-Session-Id", sessionId);
				for (Map.Entry<String, String> e : server.headers.entrySet()) {
					c.setRequestProperty(e.getKey(), e.getValue());
				}
				byte[] payload = req.toString().getBytes("UTF-8");
				c.setFixedLengthStreamingMode(payload.length);
				OutputStream os = c.getOutputStream();
				os.write(payload);
				os.close();

				int code = c.getResponseCode();
				String sid = c.getHeaderField("Mcp-Session-Id");
				if (sid != null && !sid.trim().isEmpty()) sessionId = sid.trim();
				if (code == 404 || code == 405 || code == 406) {
					throw new SseFallbackException("HTTP " + code);
				}
				String body = AiNet.readAll(code >= 400 ? c.getErrorStream() : c.getInputStream());
				if (code >= 400) {
					throw new Exception("HTTP " + code + ": " + trimMsg(body));
				}
				String ct = String.valueOf(c.getContentType()).toLowerCase(Locale.ROOT);
				JSONObject resp = (ct.contains("text/event-stream") || body.trim().startsWith("event:") || body.trim().startsWith("data:"))
						? extractJsonRpcFromSse(body, id)
						: new JSONObject(body);
				if (resp == null) throw new Exception("Empty MCP reply for " + method);
				if (resp.has("error")) {
					JSONObject er = resp.optJSONObject("error");
					throw new Exception(er != null ? er.optString("message", er.toString()) : String.valueOf(resp.opt("error")));
				}
				JSONObject r = resp.optJSONObject("result");
				return r != null ? r : resp;
			} finally {
				if (c != null) c.disconnect();
			}
		}

		void notify(String method, JSONObject params) {
			HttpURLConnection c = null;
			try {
				JSONObject req = new JSONObject()
						.put("jsonrpc", "2.0")
						.put("method", method)
						.put("params", params == null ? new JSONObject() : params);
				c = (HttpURLConnection) new URL(server.url.trim()).openConnection();
				c.setConnectTimeout(10000);
				c.setReadTimeout(10000);
				c.setRequestMethod("POST");
				c.setDoOutput(true);
				c.setRequestProperty("Content-Type", "application/json");
				c.setRequestProperty("Accept", "application/json, text/event-stream");
				if (!sessionId.isEmpty()) c.setRequestProperty("Mcp-Session-Id", sessionId);
				for (Map.Entry<String, String> e : server.headers.entrySet()) {
					c.setRequestProperty(e.getKey(), e.getValue());
				}
				byte[] payload = req.toString().getBytes("UTF-8");
				c.setFixedLengthStreamingMode(payload.length);
				OutputStream os = c.getOutputStream();
				os.write(payload);
				os.close();
				c.getResponseCode();
			} catch (Exception ignored) {
			} finally {
				if (c != null) c.disconnect();
			}
		}
	}

	private static final class SseClient {
		private final McpServer server;
		private HttpURLConnection sseConn;
		private Thread readerThread;
		private volatile boolean closed;
		private volatile String postUrl;
		private final CountDownLatch endpointReady = new CountDownLatch(1);
		private final AtomicReference<Exception> streamError = new AtomicReference<Exception>();
		private final ConcurrentHashMap<Integer, CountDownLatch> waiters = new ConcurrentHashMap<Integer, CountDownLatch>();
		private final ConcurrentHashMap<Integer, JSONObject> responses = new ConcurrentHashMap<Integer, JSONObject>();

		SseClient(McpServer server) {
			this.server = server;
		}

		void open() throws Exception {
			sseConn = (HttpURLConnection) new URL(server.url.trim()).openConnection();
			sseConn.setConnectTimeout(15000);
			sseConn.setReadTimeout(45000);
			sseConn.setRequestMethod("GET");
			sseConn.setRequestProperty("Accept", "text/event-stream");
			for (Map.Entry<String, String> e : server.headers.entrySet()) {
				sseConn.setRequestProperty(e.getKey(), e.getValue());
			}
			int code = sseConn.getResponseCode();
			if (code >= 400) {
				String err = AiNet.readAll(sseConn.getErrorStream());
				throw new Exception("SSE GET HTTP " + code + ": " + trimMsg(err));
			}
			final InputStream is = sseConn.getInputStream();
			readerThread = new Thread(() -> {
				try {
					BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
					String eventName = "";
					StringBuilder dataBuf = new StringBuilder();
					String line;
					while (!closed && (line = br.readLine()) != null) {
						if (line.isEmpty()) {
							dispatchEvent(eventName, dataBuf.toString().trim());
							eventName = "";
							dataBuf.setLength(0);
						} else if (line.startsWith("event:")) {
							eventName = line.substring(6).trim();
						} else if (line.startsWith("data:")) {
							if (dataBuf.length() > 0) dataBuf.append('\n');
							dataBuf.append(line.substring(5).trim());
						}
					}
				} catch (Exception e) {
					if (!closed) {
						streamError.compareAndSet(null, e);
						endpointReady.countDown();
					}
				}
			}, "mcp-sse-reader");
			readerThread.setDaemon(true);
			readerThread.start();

			if (!endpointReady.await(12, TimeUnit.SECONDS)) {
				throw new Exception("Timed out waiting for SSE endpoint event from " + server.url);
			}
			if (streamError.get() != null && postUrl == null) {
				throw streamError.get();
			}
			if (postUrl == null || postUrl.isEmpty()) {
				throw new Exception("SSE server did not provide a message POST endpoint.");
			}
		}

		private void dispatchEvent(String eventName, String data) {
			if (data.isEmpty()) return;
			if ("endpoint".equalsIgnoreCase(eventName) || (postUrl == null && !data.startsWith("{"))) {
				try {
					postUrl = URI.create(server.url.trim()).resolve(data).toString();
				} catch (Exception e) {
					postUrl = data;
				}
				endpointReady.countDown();
				return;
			}
			if (data.startsWith("{")) {
				try {
					JSONObject msg = new JSONObject(data);
					if (msg.has("id")) {
						int id = msg.optInt("id", -1);
						responses.put(id, msg);
						CountDownLatch l = waiters.get(id);
						if (l != null) l.countDown();
					}
				} catch (Exception ignored) {
				}
			}
		}

		JSONObject rpc(String method, JSONObject params) throws Exception {
			int id = RPC_ID.incrementAndGet();
			CountDownLatch latch = new CountDownLatch(1);
			waiters.put(id, latch);
			JSONObject req = new JSONObject()
					.put("jsonrpc", "2.0")
					.put("id", id)
					.put("method", method)
					.put("params", params == null ? new JSONObject() : params);
			HttpURLConnection c = null;
			try {
				c = (HttpURLConnection) new URL(postUrl).openConnection();
				c.setConnectTimeout(15000);
				c.setReadTimeout(30000);
				c.setRequestMethod("POST");
				c.setDoOutput(true);
				c.setRequestProperty("Content-Type", "application/json");
				for (Map.Entry<String, String> e : server.headers.entrySet()) {
					c.setRequestProperty(e.getKey(), e.getValue());
				}
				byte[] payload = req.toString().getBytes("UTF-8");
				c.setFixedLengthStreamingMode(payload.length);
				OutputStream os = c.getOutputStream();
				os.write(payload);
				os.close();
				int code = c.getResponseCode();
				String immediate = AiNet.readAll(code >= 400 ? c.getErrorStream() : c.getInputStream());
				if (code >= 400) throw new Exception("SSE POST HTTP " + code + ": " + trimMsg(immediate));
				if (immediate.trim().startsWith("{")) {
					JSONObject direct = new JSONObject(immediate);
					if (direct.has("result") || direct.has("error")) {
						responses.put(id, direct);
						latch.countDown();
					}
				}
			} finally {
				if (c != null) c.disconnect();
			}

			if (!latch.await(30, TimeUnit.SECONDS)) {
				waiters.remove(id);
				throw new Exception("Timed out waiting for SSE reply to " + method);
			}
			waiters.remove(id);
			JSONObject resp = responses.remove(id);
			if (resp == null) throw new Exception("Missing SSE response for " + method);
			if (resp.has("error")) {
				JSONObject er = resp.optJSONObject("error");
				throw new Exception(er != null ? er.optString("message", er.toString()) : String.valueOf(resp.opt("error")));
			}
			JSONObject r = resp.optJSONObject("result");
			return r != null ? r : resp;
		}

		void notify(String method, JSONObject params) {
			HttpURLConnection c = null;
			try {
				JSONObject req = new JSONObject()
						.put("jsonrpc", "2.0")
						.put("method", method)
						.put("params", params == null ? new JSONObject() : params);
				c = (HttpURLConnection) new URL(postUrl).openConnection();
				c.setConnectTimeout(10000);
				c.setReadTimeout(10000);
				c.setRequestMethod("POST");
				c.setDoOutput(true);
				c.setRequestProperty("Content-Type", "application/json");
				for (Map.Entry<String, String> e : server.headers.entrySet()) {
					c.setRequestProperty(e.getKey(), e.getValue());
				}
				byte[] payload = req.toString().getBytes("UTF-8");
				c.setFixedLengthStreamingMode(payload.length);
				OutputStream os = c.getOutputStream();
				os.write(payload);
				os.close();
				c.getResponseCode();
			} catch (Exception ignored) {
			} finally {
				if (c != null) c.disconnect();
			}
		}

		void close() {
			closed = true;
			if (sseConn != null) {
				try {
					sseConn.disconnect();
				} catch (Exception ignored) {
				}
			}
		}
	}

	// ------------------------------------------------------------------ helpers

	static JSONObject extractJsonRpcFromSse(String sseBody, int expectedId) {
		if (sseBody == null) return null;
		JSONObject last = null;
		StringBuilder cur = new StringBuilder();
		for (String line : sseBody.split("\\r?\\n")) {
			if (line.isEmpty()) {
				JSONObject parsed = tryParseJson(cur.toString().trim());
				if (parsed != null) {
					last = parsed;
					if (parsed.optInt("id", -999) == expectedId) return parsed;
				}
				cur.setLength(0);
			} else if (line.startsWith("data:")) {
				if (cur.length() > 0) cur.append('\n');
				cur.append(line.substring(5).trim());
			}
		}
		JSONObject tail = tryParseJson(cur.toString().trim());
		if (tail != null) {
			if (tail.optInt("id", -999) == expectedId) return tail;
			last = tail;
		}
		return last;
	}

	private static JSONObject tryParseJson(String s) {
		if (s == null || !s.startsWith("{")) return null;
		try {
			return new JSONObject(s);
		} catch (Exception e) {
			return null;
		}
	}

	private static JSONObject initParams() throws JSONException {
		return new JSONObject()
				.put("protocolVersion", "2024-11-05")
				.put("capabilities", new JSONObject())
				.put("clientInfo", new JSONObject()
						.put("name", "Pocket IDE")
						.put("version", "2.27"));
	}

	private static List<McpTool> parseToolsResult(JSONObject result) {
		ArrayList<McpTool> out = new ArrayList<McpTool>();
		if (result == null) return out;
		JSONArray arr = result.optJSONArray("tools");
		if (arr == null) return out;
		for (int i = 0; i < arr.length(); i++) {
			JSONObject t = arr.optJSONObject(i);
			if (t == null) continue;
			McpTool tool = McpTool.fromJson(t);
			if (!tool.name.isEmpty()) out.add(tool);
		}
		return out;
	}

	private static int safeResourcesCount(SseClient sse) {
		try {
			JSONObject r = sse.rpc("resources/list", new JSONObject());
			JSONArray a = r.optJSONArray("resources");
			return a == null ? 0 : a.length();
		} catch (Exception ignored) {
			return 0;
		}
	}

	private static int safeResourcesCountHttp(HttpClient http) {
		try {
			JSONObject r = http.rpc("resources/list", new JSONObject());
			JSONArray a = r.optJSONArray("resources");
			return a == null ? 0 : a.length();
		} catch (Exception ignored) {
			return 0;
		}
	}

	private static JSONObject sanitizeSchema(JSONObject raw) {
		try {
			JSONObject out = raw == null ? new JSONObject() : new JSONObject(raw.toString());
			if (!out.has("type")) out.put("type", "object");
			if ("object".equalsIgnoreCase(out.optString("type")) && !out.has("properties")) {
				out.put("properties", new JSONObject());
			}
			// Remove JSON Schema keywords that Gemini's schema validator rejects
			out.remove("$schema");
			out.remove("additionalProperties");
			return out;
		} catch (Exception e) {
			try {
				return new JSONObject("{\"type\":\"object\",\"properties\":{}}");
			} catch (Exception ignored) {
				return new JSONObject();
			}
		}
	}

	private static String normalizeTransport(String rawType, String url, String cmd) {
		String t = rawType == null ? "" : rawType.trim().toLowerCase(Locale.ROOT);
		if (t.contains("sse")) return TRANSPORT_SSE;
		if (t.contains("stdio")) return TRANSPORT_STDIO;
		if (t.contains("http") || t.contains("stream")) return TRANSPORT_HTTP;
		if (url != null && !url.trim().isEmpty()) {
			String u = url.trim().toLowerCase(Locale.ROOT);
			if (u.endsWith("/sse") || u.contains("/sse?") || u.contains("transport=sse")) return TRANSPORT_SSE;
			return TRANSPORT_HTTP;
		}
		if (cmd != null && !cmd.trim().isEmpty()) return TRANSPORT_STDIO;
		return TRANSPORT_HTTP;
	}

	private static String deriveHostName(String url) {
		try {
			URL u = new URL(url);
			String host = u.getHost();
			if (host != null && !host.isEmpty()) {
				if (host.startsWith("mcp.")) host = host.substring(4);
				int dot = host.indexOf('.');
				return dot > 0 ? capitalize(host.substring(0, dot)) : host;
			}
		} catch (Exception ignored) {
		}
		return "MCP Server";
	}

	private static String deriveStdioName(String cmd, List<String> args) {
		for (String a : args) {
			if (!a.startsWith("-") && (a.contains("mcp") || a.contains("server") || a.contains("/"))) {
				String clean = a;
				int sl = clean.lastIndexOf('/');
				if (sl >= 0 && sl < clean.length() - 1) clean = clean.substring(sl + 1);
				clean = clean.replace("server-", "").replace("@modelcontextprotocol/", "");
				if (!clean.isEmpty()) return clean;
			}
		}
		return cmd == null || cmd.isEmpty() ? "Stdio MCP" : cmd;
	}

	private static String sanitizeSlug(String s, int maxLen) {
		StringBuilder sb = new StringBuilder();
		String src = s == null ? "mcp" : s;
		for (int i = 0; i < src.length() && sb.length() < maxLen; i++) {
			char c = src.charAt(i);
			if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '-') {
				sb.append(c);
			} else {
				sb.append('_');
			}
		}
		return sb.length() == 0 ? "mcp" : sb.toString();
	}

	private static List<String> splitCommandLine(String cmd) {
		ArrayList<String> out = new ArrayList<String>();
		if (cmd == null) return out;
		StringBuilder cur = new StringBuilder();
		char quote = 0;
		for (int i = 0; i < cmd.length(); i++) {
			char c = cmd.charAt(i);
			if (quote != 0) {
				if (c == quote) quote = 0;
				else cur.append(c);
			} else if (c == '"' || c == '\'') {
				quote = c;
			} else if (Character.isWhitespace(c)) {
				if (cur.length() > 0) {
					out.add(cur.toString());
					cur.setLength(0);
				}
			} else {
				cur.append(c);
			}
		}
		if (cur.length() > 0) out.add(cur.toString());
		return out;
	}

	private static String firstNonEmpty(String... xs) {
		for (String x : xs) if (x != null && !x.trim().isEmpty()) return x;
		return "";
	}

	private static String capitalize(String s) {
		if (s == null || s.isEmpty()) return s;
		return Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	private static String trimMsg(String s) {
		if (s == null) return "";
		s = s.trim();
		return s.length() > 160 ? s.substring(0, 160) : s;
	}

	private static String newId() {
		return "mcp_" + Long.toHexString(System.currentTimeMillis()) + "_" + (int) (Math.random() * 9999);
	}
}
