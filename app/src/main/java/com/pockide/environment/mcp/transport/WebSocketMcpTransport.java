package com.pockide.environment.mcp.transport;

import com.pockide.environment.mcp.security.McpRedactor;
import com.pockide.environment.mcp.security.McpSecurityPolicy;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * Optional MCP JSON-RPC 2.0 WebSocket transport adapter using OkHttp WebSocket.
 * Enforces wss:// unless loopback or explicitly approved insecure ws://.
 */
public final class WebSocketMcpTransport implements McpTransport {
    private static final AtomicInteger RPC_SEQ = new AtomicInteger(5000);

    private final String endpoint;
    private final Map<String, String> headers;
    private final OkHttpClient client;
    private final boolean insecureWsApproved;

    private WebSocket ws;
    private volatile String protocolVersion = McpProtocol.PROTOCOL_LATEST;
    private final CountDownLatch openLatch = new CountDownLatch(1);
    private final AtomicReference<Exception> openError = new AtomicReference<Exception>();
    private final ConcurrentHashMap<Integer, CountDownLatch> waiters = new ConcurrentHashMap<Integer, CountDownLatch>();
    private final ConcurrentHashMap<Integer, JSONObject> responses = new ConcurrentHashMap<Integer, JSONObject>();

    public WebSocketMcpTransport(String endpoint, Map<String, String> headers,
                                 int connectTimeoutSec, boolean insecureWsApproved) {
        this.endpoint = endpoint == null ? "" : endpoint.trim();
        this.headers = headers == null ? new LinkedHashMap<String, String>() : new LinkedHashMap<String, String>(headers);
        this.insecureWsApproved = insecureWsApproved;
        this.client = new OkHttpClient.Builder()
                .connectTimeout(Math.max(3, connectTimeoutSec), TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .build();
    }

    @Override
    public String transportId() {
        return McpProtocol.TRANSPORT_WEBSOCKET;
    }

    private void ensureConnected(McpCancellationToken token) throws Exception {
        if (ws != null) return;
        McpSecurityPolicy.EndpointCheck check = McpSecurityPolicy.validateEndpoint(endpoint);
        if (!check.valid) throw new McpProtocol.McpException(check.message);
        if (check.requiresHttpApproval && !insecureWsApproved) {
            throw new McpProtocol.McpException("Blocked insecure plaintext ws:// endpoint. Prefer wss:// or explicitly approve.");
        }
        Request.Builder rb = new Request.Builder().url(endpoint);
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                rb.header(e.getKey(), e.getValue());
            }
        }
        ws = client.newWebSocket(rb.build(), new WebSocketListener() {
            @Override
            public void onOpen(WebSocket webSocket, Response response) {
                openLatch.countDown();
            }

            @Override
            public void onMessage(WebSocket webSocket, String text) {
                try {
                    JSONObject obj = new JSONObject(text);
                    if (obj.has("id")) {
                        int id = obj.optInt("id", -1);
                        responses.put(id, obj);
                        CountDownLatch l = waiters.get(id);
                        if (l != null) l.countDown();
                    }
                } catch (Exception ignored) {}
            }

            @Override
            public void onFailure(WebSocket webSocket, Throwable t, Response response) {
                int code = response == null ? 0 : response.code();
                boolean auth = code == 401 || code == 403;
                openError.compareAndSet(null, new McpProtocol.McpException(
                        McpRedactor.redact(t.getMessage() == null ? "WebSocket failure" : t.getMessage(), headers.values()),
                        code, auth, false, false, false));
                openLatch.countDown();
                for (CountDownLatch l : waiters.values()) l.countDown();
            }
        });
        if (token != null) token.onCancel(this::close);
        if (!openLatch.await(12, TimeUnit.SECONDS)) {
            throw new McpProtocol.McpException("WebSocket handshake timed out.", 0, false, true, false, false);
        }
        if (openError.get() != null) throw openError.get();
    }

    private JSONObject rpc(String method, JSONObject params, McpCancellationToken token) throws Exception {
        ensureConnected(token);
        int id = RPC_SEQ.incrementAndGet();
        CountDownLatch latch = new CountDownLatch(1);
        waiters.put(id, latch);
        ws.send(McpProtocol.buildRequest(id, method, params).toString());
        if (!latch.await(25, TimeUnit.SECONDS)) {
            waiters.remove(id);
            throw new McpProtocol.McpException("WebSocket RPC timed out: " + method, 0, false, true, false, false);
        }
        waiters.remove(id);
        JSONObject resp = responses.remove(id);
        if (resp == null) {
            if (openError.get() != null) throw openError.get();
            throw new McpProtocol.McpException("WebSocket closed before response to " + method);
        }
        if (resp.has("error") && !resp.isNull("error")) {
            JSONObject er = resp.optJSONObject("error");
            throw new McpProtocol.McpException(er != null ? er.optString("message", er.toString()) : String.valueOf(resp.opt("error")));
        }
        JSONObject res = resp.optJSONObject("result");
        return res != null ? res : resp;
    }

    @Override
    public McpProtocol.InitializeResult initialize(McpCancellationToken token) throws Exception {
        McpProtocol.InitializeResult ir = McpProtocol.InitializeResult.parse(rpc("initialize", McpProtocol.buildInitializeParams(), token));
        if (ir.protocolVersion != null && !ir.protocolVersion.isEmpty()) protocolVersion = ir.protocolVersion;
        return ir;
    }

    @Override
    public void notifyInitialized(McpCancellationToken token) {
        if (ws == null) return;
        try {
            ws.send(McpProtocol.buildNotification("notifications/initialized", new JSONObject()).toString());
        } catch (Exception ignored) {}
    }

    @Override
    public List<McpProtocol.ToolInfo> listTools(McpCancellationToken token) throws Exception {
        return McpProtocol.ToolInfo.parseList(rpc("tools/list", new JSONObject(), token));
    }

    @Override
    public int listResourcesCount(McpCancellationToken token) {
        try {
            JSONArray a = rpc("resources/list", new JSONObject(), token).optJSONArray("resources");
            return a == null ? 0 : a.length();
        } catch (Exception ignored) {
            return 0;
        }
    }

    @Override
    public int listPromptsCount(McpCancellationToken token) {
        try {
            JSONArray a = rpc("prompts/list", new JSONObject(), token).optJSONArray("prompts");
            return a == null ? 0 : a.length();
        } catch (Exception ignored) {
            return 0;
        }
    }

    @Override
    public String callTool(String toolName, JSONObject arguments, McpCancellationToken token) throws Exception {
        JSONObject params = new JSONObject()
                .put("name", toolName)
                .put("arguments", arguments == null ? new JSONObject() : arguments);
        return McpProtocol.formatCallResult(rpc("tools/call", params, token));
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
        return "";
    }

    @Override
    public String getProtocolVersion() {
        return protocolVersion;
    }

    @Override
    public void close() {
        if (ws != null) {
            ws.close(1000, "Pocket IDE disconnect");
            ws = null;
        }
        for (CountDownLatch l : waiters.values()) l.countDown();
    }
}
