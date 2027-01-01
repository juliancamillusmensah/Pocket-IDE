package com.pockide.environment.mcp.transport;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Native Java 11 / Android-compatible MCP JSON-RPC 2.0 protocol definitions.
 *
 * Official Java SDK Verification Summary (modelcontextprotocol/java-sdk):
 * - Verified Maven Central artifact: io.modelcontextprotocol.sdk:mcp-bom:2.2.1 (and mcp-core:1.0.0)
 * - Minimum Java runtime required by official SDK: Java 17+
 * - Key incompatibilities on Pocket IDE Android (minSdk 24, Java 11):
 *   1) Java 17 bytecode/runtime features
 *   2) java.net.http.HttpClient (native on Android 13 / API 33+ only)
 *   3) Project Reactor & Jackson 3.x / Servlet / WebFlux enterprise stacks
 * Therefore Pocket IDE uses this native Java 11 + OkHttp 4.10.0 MCP protocol implementation
 * aligned with MCP Streamable HTTP (2025-03-26 & 2024-11-05) and JSON-RPC 2.0 specs.
 */
public final class McpProtocol {
    public static final String PROTOCOL_LATEST = "2025-03-26";
    public static final String PROTOCOL_LEGACY = "2024-11-05";

    public static final String OFFICIAL_SDK_REPO = "https://github.com/modelcontextprotocol/java-sdk";
    public static final String OFFICIAL_SDK_VERSION = "2.2.1";
    public static final String OFFICIAL_SDK_STATUS =
            "Official Java SDK v2.2.1 requires Java 17+, java.net.http.HttpClient (API 33+), and Project Reactor/Jackson 3. "
                    + "Pocket IDE targets Java 11 / minSdk 24, so it uses a native Android-compatible OkHttp JSON-RPC 2.0 MCP client implementing Streamable HTTP, SSE, and WebSocket.";

    public static final String TRANSPORT_HTTP = "http";
    public static final String TRANSPORT_SSE = "sse";
    public static final String TRANSPORT_WEBSOCKET = "websocket";
    public static final String TRANSPORT_STDIO = "stdio";

    private McpProtocol() {}

    public static JSONObject buildInitializeParams() throws JSONException {
        return new JSONObject()
                .put("protocolVersion", PROTOCOL_LATEST)
                .put("capabilities", new JSONObject()
                        .put("roots", new JSONObject().put("listChanged", false)))
                .put("clientInfo", new JSONObject()
                        .put("name", "Pocket IDE")
                        .put("version", "2.27"));
    }

    public static JSONObject buildRequest(int id, String method, JSONObject params) throws JSONException {
        return new JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", id)
                .put("method", method)
                .put("params", params == null ? new JSONObject() : params);
    }

    public static JSONObject buildNotification(String method, JSONObject params) throws JSONException {
        return new JSONObject()
                .put("jsonrpc", "2.0")
                .put("method", method)
                .put("params", params == null ? new JSONObject() : params);
    }

    public static final class InitializeResult {
        public String protocolVersion = "";
        public String serverName = "";
        public String serverVersion = "";
        public String capabilitiesJson = "{}";
        public boolean supportsTools;
        public boolean supportsResources;
        public boolean supportsPrompts;

        public static InitializeResult parse(JSONObject result) {
            InitializeResult ir = new InitializeResult();
            if (result == null) return ir;
            ir.protocolVersion = result.optString("protocolVersion", PROTOCOL_LEGACY);
            JSONObject info = result.optJSONObject("serverInfo");
            if (info != null) {
                ir.serverName = info.optString("name", "");
                ir.serverVersion = info.optString("version", "");
            }
            JSONObject caps = result.optJSONObject("capabilities");
            if (caps != null) {
                ir.capabilitiesJson = caps.toString();
                ir.supportsTools = caps.has("tools");
                ir.supportsResources = caps.has("resources");
                ir.supportsPrompts = caps.has("prompts");
            }
            return ir;
        }
    }

    public static final class ToolInfo {
        public String name = "";
        public String description = "";
        public String inputSchemaJson = "{\"type\":\"object\",\"properties\":{}}";

        public static List<ToolInfo> parseList(JSONObject result) {
            ArrayList<ToolInfo> list = new ArrayList<ToolInfo>();
            if (result == null) return list;
            JSONArray arr = result.optJSONArray("tools");
            if (arr == null) return list;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                ToolInfo t = new ToolInfo();
                t.name = o.optString("name", "").trim();
                t.description = o.optString("description", "").trim();
                JSONObject schema = o.optJSONObject("inputSchema");
                if (schema == null) schema = o.optJSONObject("parameters");
                t.inputSchemaJson = sanitizeSchema(schema).toString();
                if (!t.name.isEmpty()) list.add(t);
            }
            return list;
        }
    }

    public static final class ResourceInfo {
        public String uri = "";
        public String name = "";
        public String description = "";
        public String mimeType = "";

        public static List<ResourceInfo> parseList(JSONObject result) {
            ArrayList<ResourceInfo> list = new ArrayList<ResourceInfo>();
            if (result == null) return list;
            JSONArray arr = result.optJSONArray("resources");
            if (arr == null) return list;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                ResourceInfo r = new ResourceInfo();
                r.uri = o.optString("uri", "").trim();
                r.name = o.optString("name", r.uri).trim();
                r.description = o.optString("description", "").trim();
                r.mimeType = o.optString("mimeType", "").trim();
                if (!r.uri.isEmpty()) list.add(r);
            }
            return list;
        }
    }

    public static final class PromptArgument {
        public String name = "";
        public String description = "";
        public boolean required;
    }

    public static final class PromptInfo {
        public String name = "";
        public String description = "";
        public final List<PromptArgument> arguments = new ArrayList<PromptArgument>();

        public static List<PromptInfo> parseList(JSONObject result) {
            ArrayList<PromptInfo> list = new ArrayList<PromptInfo>();
            if (result == null) return list;
            JSONArray arr = result.optJSONArray("prompts");
            if (arr == null) return list;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                PromptInfo p = new PromptInfo();
                p.name = o.optString("name", "").trim();
                p.description = o.optString("description", "").trim();
                JSONArray args = o.optJSONArray("arguments");
                if (args != null) {
                    for (int j = 0; j < args.length(); j++) {
                        JSONObject a = args.optJSONObject(j);
                        if (a == null) continue;
                        PromptArgument pa = new PromptArgument();
                        pa.name = a.optString("name", "").trim();
                        pa.description = a.optString("description", "").trim();
                        pa.required = a.optBoolean("required", false);
                        if (!pa.name.isEmpty()) p.arguments.add(pa);
                    }
                }
                if (!p.name.isEmpty()) list.add(p);
            }
            return list;
        }
    }

    public static String formatResourceReadResult(JSONObject result) {
        if (result == null) return "(empty resource)";
        JSONArray contents = result.optJSONArray("contents");
        if (contents == null || contents.length() == 0) return result.toString();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < contents.length(); i++) {
            JSONObject c = contents.optJSONObject(i);
            if (c == null) continue;
            if (sb.length() > 0) sb.append("\n\n");
            String text = c.optString("text", "");
            if (!text.isEmpty()) sb.append(text);
            else if (c.has("blob")) sb.append("[Binary blob · mime=").append(c.optString("mimeType", "application/octet-stream")).append("]");
            else sb.append(c.toString());
        }
        return sb.toString();
    }

    public static String formatPromptGetResult(JSONObject result) {
        if (result == null) return "(empty prompt)";
        StringBuilder sb = new StringBuilder();
        String desc = result.optString("description", "").trim();
        if (!desc.isEmpty()) sb.append(desc).append("\n\n");
        JSONArray messages = result.optJSONArray("messages");
        if (messages == null || messages.length() == 0) return result.toString();
        for (int i = 0; i < messages.length(); i++) {
            JSONObject m = messages.optJSONObject(i);
            if (m == null) continue;
            String role = m.optString("role", "message").toUpperCase(java.util.Locale.ROOT);
            sb.append("[").append(role).append("]\n");
            JSONObject content = m.optJSONObject("content");
            if (content != null) {
                String type = content.optString("type", "text");
                if ("text".equals(type)) sb.append(content.optString("text", ""));
                else sb.append(content.toString());
            } else {
                sb.append(m.optString("content", m.toString()));
            }
            if (i + 1 < messages.length()) sb.append("\n\n");
        }
        return sb.toString();
    }

    public static JSONObject sanitizeSchema(JSONObject raw) {
        try {
            JSONObject out = raw == null ? new JSONObject() : new JSONObject(raw.toString());
            if (!out.has("type")) out.put("type", "object");
            if ("object".equalsIgnoreCase(out.optString("type")) && !out.has("properties")) {
                out.put("properties", new JSONObject());
            }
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

    public static String formatCallResult(JSONObject result) {
        if (result == null) return "(empty MCP result)";
        boolean isError = result.optBoolean("isError", false);
        JSONArray content = result.optJSONArray("content");
        StringBuilder sb = new StringBuilder();
        if (isError) sb.append("MCP Tool Error:\n");
        if (content != null && content.length() > 0) {
            for (int i = 0; i < content.length(); i++) {
                JSONObject item = content.optJSONObject(i);
                if (item == null) continue;
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') sb.append('\n');
                String type = item.optString("type", "text");
                if ("text".equals(type)) {
                    sb.append(item.optString("text", ""));
                } else if ("resource".equals(type)) {
                    JSONObject res = item.optJSONObject("resource");
                    sb.append(res != null ? res.optString("text", res.toString()) : item.toString());
                } else {
                    sb.append(item.toString());
                }
            }
        } else {
            sb.append(result.toString());
        }
        return sb.toString();
    }

    public static JSONObject extractJsonRpcFromSse(String sseBody, int expectedId) {
        if (sseBody == null) return null;
        JSONObject last = null;
        StringBuilder data = new StringBuilder();
        for (String line : sseBody.split("\\r?\\n")) {
            if (line.isEmpty()) {
                JSONObject obj = tryParse(data.toString().trim());
                if (obj != null) {
                    last = obj;
                    if (obj.optInt("id", Integer.MIN_VALUE) == expectedId) return obj;
                }
                data.setLength(0);
            } else if (line.startsWith("data:")) {
                if (data.length() > 0) data.append('\n');
                data.append(line.substring(5).trim());
            }
        }
        JSONObject tail = tryParse(data.toString().trim());
        if (tail != null) {
            if (tail.optInt("id", Integer.MIN_VALUE) == expectedId) return tail;
            last = tail;
        }
        return last;
    }

    private static JSONObject tryParse(String s) {
        if (s == null || !s.startsWith("{")) return null;
        try {
            return new JSONObject(s);
        } catch (Exception e) {
            return null;
        }
    }

    public static final class McpException extends Exception {
        public final int httpStatus;
        public final boolean isAuthFailure;
        public final boolean isTimeout;
        public final boolean isSseFallbackHint;
        public final boolean isRuntimeUnavailable;

        public McpException(String message) {
            this(message, 0, false, false, false, false);
        }

        public McpException(String message, int httpStatus, boolean isAuthFailure,
                            boolean isTimeout, boolean isSseFallbackHint, boolean isRuntimeUnavailable) {
            super(message);
            this.httpStatus = httpStatus;
            this.isAuthFailure = isAuthFailure;
            this.isTimeout = isTimeout;
            this.isSseFallbackHint = isSseFallbackHint;
            this.isRuntimeUnavailable = isRuntimeUnavailable;
        }
    }
}
