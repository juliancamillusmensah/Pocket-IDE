package com.pockide.environment.mcp.transport;

import com.pockide.environment.mcp.security.McpRedactor;
import com.pockide.environment.mcp.security.McpSecurityPolicy;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * MCP Streamable HTTP transport built on OkHttp 4.10.0 (Java 11 / Android API 24+ compatible).
 * Supports initialize handshake, capability negotiation, Mcp-Session-Id management,
 * SSE and JSON response bodies, cancellation notifications, timeouts, auth headers,
 * origin-safe redirects, and clean DELETE session termination.
 */
public final class StreamableHttpMcpTransport implements McpTransport {
    private static final MediaType JSON_MEDIA = MediaType.get("application/json; charset=utf-8");
    private static final AtomicInteger RPC_SEQ = new AtomicInteger(1000);

    private final String endpoint;
    private final Map<String, String> headers;
    private final OkHttpClient client;
    private final boolean insecureHttpApproved;
    private volatile String sessionId = "";
    private volatile String protocolVersion = McpProtocol.PROTOCOL_LATEST;
    private volatile int lastRpcId = 0;

    public StreamableHttpMcpTransport(String endpoint, Map<String, String> headers,
                                      int connectTimeoutSec, int readTimeoutSec,
                                      boolean insecureHttpApproved) {
        this.endpoint = endpoint == null ? "" : endpoint.trim();
        this.headers = headers == null ? new LinkedHashMap<String, String>() : new LinkedHashMap<String, String>(headers);
        this.insecureHttpApproved = insecureHttpApproved;
        // Disable automatic redirects so auth headers are never leaked cross-origin or downgraded HTTPS->HTTP.
        this.client = new OkHttpClient.Builder()
                .connectTimeout(Math.max(3, connectTimeoutSec), TimeUnit.SECONDS)
                .readTimeout(Math.max(5, readTimeoutSec), TimeUnit.SECONDS)
                .writeTimeout(Math.max(5, connectTimeoutSec), TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .build();
    }

    @Override
    public String transportId() {
        return McpProtocol.TRANSPORT_HTTP;
    }

    private void enforceEndpointPolicy() throws McpProtocol.McpException {
        McpSecurityPolicy.EndpointCheck check = McpSecurityPolicy.validateEndpoint(endpoint);
        if (!check.valid) throw new McpProtocol.McpException(check.message);
        if (check.requiresHttpApproval && !insecureHttpApproved) {
            throw new McpProtocol.McpException(
                    "Blocked insecure plaintext HTTP endpoint. Enable HTTPS or explicitly approve insecure HTTP in Server Permissions.");
        }
    }

    @Override
    public McpProtocol.InitializeResult initialize(McpCancellationToken token) throws Exception {
        enforceEndpointPolicy();
        JSONObject result = rpc("initialize", McpProtocol.buildInitializeParams(), token);
        McpProtocol.InitializeResult init = McpProtocol.InitializeResult.parse(result);
        if (init.protocolVersion != null && !init.protocolVersion.isEmpty()) {
            this.protocolVersion = init.protocolVersion;
        }
        return init;
    }

    @Override
    public void notifyInitialized(McpCancellationToken token) {
        try {
            sendNotification("notifications/initialized", new JSONObject(), token);
        } catch (Exception ignored) {}
    }

    @Override
    public List<McpProtocol.ToolInfo> listTools(McpCancellationToken token) throws Exception {
        JSONObject result = rpc("tools/list", new JSONObject(), token);
        return McpProtocol.ToolInfo.parseList(result);
    }

    @Override
    public int listResourcesCount(McpCancellationToken token) {
        try {
            JSONObject r = rpc("resources/list", new JSONObject(), token);
            JSONArray a = r.optJSONArray("resources");
            return a == null ? 0 : a.length();
        } catch (Exception ignored) {
            return 0;
        }
    }

    @Override
    public int listPromptsCount(McpCancellationToken token) {
        try {
            JSONObject r = rpc("prompts/list", new JSONObject(), token);
            JSONArray a = r.optJSONArray("prompts");
            return a == null ? 0 : a.length();
        } catch (Exception ignored) {
            return 0;
        }
    }

    @Override
    public List<McpProtocol.ResourceInfo> listResources(McpCancellationToken token) throws Exception {
        JSONObject r = rpc("resources/list", new JSONObject(), token);
        return McpProtocol.ResourceInfo.parseList(r);
    }

    @Override
    public String readResource(String uri, McpCancellationToken token) throws Exception {
        JSONObject r = rpc("resources/read", new JSONObject().put("uri", uri), token);
        return McpProtocol.formatResourceReadResult(r);
    }

    @Override
    public List<McpProtocol.PromptInfo> listPrompts(McpCancellationToken token) throws Exception {
        JSONObject r = rpc("prompts/list", new JSONObject(), token);
        return McpProtocol.PromptInfo.parseList(r);
    }

    @Override
    public String getPrompt(String name, JSONObject arguments, McpCancellationToken token) throws Exception {
        JSONObject params = new JSONObject()
                .put("name", name)
                .put("arguments", arguments == null ? new JSONObject() : arguments);
        JSONObject r = rpc("prompts/get", params, token);
        return McpProtocol.formatPromptGetResult(r);
    }

    @Override
    public String callTool(String toolName, JSONObject arguments, McpCancellationToken token) throws Exception {
        JSONObject params = new JSONObject()
                .put("name", toolName)
                .put("arguments", arguments == null ? new JSONObject() : arguments);
        JSONObject result = rpc("tools/call", params, token);
        return McpProtocol.formatCallResult(result);
    }

    @Override
    public boolean ping(McpCancellationToken token) {
        try {
            rpc("ping", new JSONObject(), token);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public String getSessionId() {
        return sessionId;
    }

    @Override
    public String getProtocolVersion() {
        return protocolVersion;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId == null ? "" : sessionId.trim();
    }

    @Override
    public void close() {
        if (!sessionId.isEmpty()) {
            try {
                Request req = baseBuilder(endpoint).delete().build();
                try (Response resp = client.newCall(req).execute()) {
                    // Best-effort session teardown per Streamable HTTP spec
                }
            } catch (Exception ignored) {}
            sessionId = "";
        }
    }

    public JSONObject rpc(String method, JSONObject params, McpCancellationToken token) throws Exception {
        if (token != null && token.isCancelled()) {
            throw new McpProtocol.McpException("Operation cancelled");
        }
        enforceEndpointPolicy();
        final int id = RPC_SEQ.incrementAndGet();
        this.lastRpcId = id;
        JSONObject payloadObj = McpProtocol.buildRequest(id, method, params);
        Request req = baseBuilder(endpoint)
                .post(RequestBody.create(payloadObj.toString(), JSON_MEDIA))
                .build();

        final Call call = client.newCall(req);
        if (token != null) {
            token.onCancel(() -> {
                call.cancel();
                sendCancelledQuietly(id);
            });
        }

        try (Response resp = call.execute()) {
            int code = resp.code();
            if (code >= 300 && code < 400) {
                String loc = resp.header("Location", "");
                if (!loc.isEmpty() && !McpSecurityPolicy.isSameOrigin(endpoint, loc)) {
                    throw new McpProtocol.McpException(
                            "Blocked cross-origin/downgrade redirect (HTTP " + code + ") to prevent credential leak.",
                            code, false, false, false, false);
                }
                throw new McpProtocol.McpException(
                        "Server redirected (HTTP " + code + "). Update the endpoint URL directly.",
                        code, false, false, false, false);
            }
            String sid = resp.header("Mcp-Session-Id");
            if (sid != null && !sid.trim().isEmpty()) {
                this.sessionId = sid.trim();
            }
            ResponseBody rb = resp.body();
            String body = rb == null ? "" : rb.string();

            if (code == 401 || code == 403) {
                throw new McpProtocol.McpException(
                        "Authentication failed (HTTP " + code + "): " + safeSnippet(body),
                        code, true, false, false, false);
            }
            if (code == 404 || code == 405 || code == 406) {
                throw new McpProtocol.McpException(
                        "HTTP " + code + " from endpoint (trying SSE fallback if supported).",
                        code, false, false, true, false);
            }
            if (code < 200 || code >= 300) {
                throw new McpProtocol.McpException(
                        "HTTP " + code + ": " + safeSnippet(body),
                        code, false, false, false, false);
            }

            if (body.trim().isEmpty()) {
                return new JSONObject();
            }
            String ct = String.valueOf(resp.header("Content-Type", "")).toLowerCase(Locale.ROOT);
            JSONObject parsed = (ct.contains("text/event-stream")
                    || body.trim().startsWith("event:")
                    || body.trim().startsWith("data:"))
                    ? McpProtocol.extractJsonRpcFromSse(body, id)
                    : new JSONObject(body);

            if (parsed == null) {
                throw new McpProtocol.McpException("Empty MCP response for " + method);
            }
            if (parsed.has("error") && !parsed.isNull("error")) {
                JSONObject er = parsed.optJSONObject("error");
                String msg = er != null ? er.optString("message", er.toString()) : String.valueOf(parsed.opt("error"));
                int rpcCode = er != null ? er.optInt("code", 0) : 0;
                boolean authErr = rpcCode == -32001 || msg.toLowerCase(Locale.ROOT).contains("unauthorized");
                throw new McpProtocol.McpException(safeSnippet(msg), code, authErr, false, false, false);
            }
            JSONObject res = parsed.optJSONObject("result");
            return res != null ? res : parsed;
        } catch (SocketTimeoutException te) {
            throw new McpProtocol.McpException("Connection timed out while calling " + method, 0, false, true, false, false);
        } catch (InterruptedIOException ie) {
            if (token != null && token.isCancelled()) {
                throw new McpProtocol.McpException("Cancelled");
            }
            throw new McpProtocol.McpException("Request interrupted or timed out (" + method + ")", 0, false, true, false, false);
        } catch (IOException ioe) {
            if (token != null && token.isCancelled()) {
                throw new McpProtocol.McpException("Cancelled");
            }
            throw new McpProtocol.McpException("Network error: " + McpRedactor.redact(ioe.getMessage(), headers.values()));
        }
    }

    private void sendNotification(String method, JSONObject params, McpCancellationToken token) throws Exception {
        if (token != null && token.isCancelled()) return;
        JSONObject payload = McpProtocol.buildNotification(method, params);
        Request req = baseBuilder(endpoint)
                .post(RequestBody.create(payload.toString(), JSON_MEDIA))
                .build();
        try (Response resp = client.newCall(req).execute()) {
            String sid = resp.header("Mcp-Session-Id");
            if (sid != null && !sid.trim().isEmpty()) {
                this.sessionId = sid.trim();
            }
        }
    }

    private void sendCancelledQuietly(int requestId) {
        if (requestId <= 0) return;
        new Thread(() -> {
            try {
                JSONObject params = new JSONObject()
                        .put("requestId", requestId)
                        .put("reason", "User cancelled in Pocket IDE");
                sendNotification("notifications/cancelled", params, null);
            } catch (Exception ignored) {}
        }, "mcp-cancel-notify").start();
    }

    private Request.Builder baseBuilder(String url) {
        Request.Builder b = new Request.Builder()
                .url(url)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("MCP-Protocol-Version", protocolVersion);
        if (!sessionId.isEmpty()) {
            b.header("Mcp-Session-Id", sessionId);
        }
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() != null && !e.getKey().trim().isEmpty() && e.getValue() != null && !e.getValue().isEmpty()) {
                b.header(e.getKey().trim(), e.getValue());
            }
        }
        return b;
    }

    private String safeSnippet(String raw) {
        String clean = McpRedactor.redact(raw == null ? "" : raw.trim(), headers.values());
        return clean.length() > 180 ? clean.substring(0, 180) + "…" : clean;
    }

    public int getLastRpcId() {
        return lastRpcId;
    }
}
