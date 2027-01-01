package com.pockide.environment.mcp.transport;

import com.pockide.environment.mcp.security.McpRedactor;
import com.pockide.environment.mcp.security.McpSecurityPolicy;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Legacy MCP HTTP+SSE transport (GET event stream + POST message endpoint)
 * with strict same-origin validation on server-supplied POST endpoint events.
 */
public final class SseMcpTransport implements McpTransport {
    private static final MediaType JSON_MEDIA = MediaType.get("application/json; charset=utf-8");
    private static final AtomicInteger RPC_SEQ = new AtomicInteger(3000);

    private final String endpoint;
    private final Map<String, String> headers;
    private final OkHttpClient client;
    private final boolean insecureHttpApproved;

    private volatile boolean closed;
    private volatile String postUrl;
    private volatile String protocolVersion = McpProtocol.PROTOCOL_LEGACY;
    private Call streamCall;
    private final CountDownLatch endpointReady = new CountDownLatch(1);
    private final AtomicReference<Exception> streamError = new AtomicReference<Exception>();
    private final ConcurrentHashMap<Integer, CountDownLatch> waiters = new ConcurrentHashMap<Integer, CountDownLatch>();
    private final ConcurrentHashMap<Integer, JSONObject> responses = new ConcurrentHashMap<Integer, JSONObject>();

    public SseMcpTransport(String endpoint, Map<String, String> headers,
                           int connectTimeoutSec, int readTimeoutSec,
                           boolean insecureHttpApproved) {
        this.endpoint = endpoint == null ? "" : endpoint.trim();
        this.headers = headers == null ? new LinkedHashMap<String, String>() : new LinkedHashMap<String, String>(headers);
        this.insecureHttpApproved = insecureHttpApproved;
        this.client = new OkHttpClient.Builder()
                .connectTimeout(Math.max(3, connectTimeoutSec), TimeUnit.SECONDS)
                .readTimeout(Math.max(15, readTimeoutSec), TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .build();
    }

    @Override
    public String transportId() {
        return McpProtocol.TRANSPORT_SSE;
    }

    public void open(McpCancellationToken token) throws Exception {
        McpSecurityPolicy.EndpointCheck check = McpSecurityPolicy.validateEndpoint(endpoint);
        if (!check.valid) throw new McpProtocol.McpException(check.message);
        if (check.requiresHttpApproval && !insecureHttpApproved) {
            throw new McpProtocol.McpException("Blocked insecure plaintext HTTP SSE endpoint.");
        }

        Request.Builder rb = new Request.Builder()
                .url(endpoint)
                .header("Accept", "text/event-stream");
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                rb.header(e.getKey(), e.getValue());
            }
        }
        streamCall = client.newCall(rb.build());
        if (token != null) token.onCancel(this::close);

        final Response resp = streamCall.execute();
        if (resp.code() == 401 || resp.code() == 403) {
            String err = resp.body() == null ? "" : resp.body().string();
            resp.close();
            throw new McpProtocol.McpException("Authentication failed (HTTP " + resp.code() + "): "
                    + McpRedactor.redact(err, headers.values()), resp.code(), true, false, false, false);
        }
        if (!resp.isSuccessful() || resp.body() == null) {
            int code = resp.code();
            resp.close();
            throw new McpProtocol.McpException("SSE GET HTTP " + code, code, false, false, false, false);
        }

        Thread reader = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(resp.body().byteStream(), StandardCharsets.UTF_8))) {
                String event = "";
                StringBuilder data = new StringBuilder();
                String line;
                while (!closed && (line = br.readLine()) != null) {
                    if (line.isEmpty()) {
                        dispatch(event, data.toString().trim());
                        event = "";
                        data.setLength(0);
                    } else if (line.startsWith("event:")) {
                        event = line.substring(6).trim();
                    } else if (line.startsWith("data:")) {
                        if (data.length() > 0) data.append('\n');
                        data.append(line.substring(5).trim());
                    }
                }
            } catch (Exception e) {
                if (!closed) {
                    streamError.compareAndSet(null, e);
                    endpointReady.countDown();
                }
            } finally {
                resp.close();
            }
        }, "mcp-sse-ok-reader");
        reader.setDaemon(true);
        reader.start();

        if (!endpointReady.await(12, TimeUnit.SECONDS)) {
            throw new McpProtocol.McpException("Timed out waiting for SSE endpoint event.", 0, false, true, false, false);
        }
        if (streamError.get() != null && postUrl == null) {
            throw streamError.get();
        }
        if (postUrl == null || postUrl.isEmpty()) {
            throw new McpProtocol.McpException("SSE server did not return a valid POST message endpoint.");
        }
    }

    private void dispatch(String event, String data) {
        if (data.isEmpty()) return;
        if ("endpoint".equalsIgnoreCase(event) || (postUrl == null && !data.startsWith("{"))) {
            try {
                String resolved = URI.create(endpoint).resolve(data).toString();
                if (!McpSecurityPolicy.isSameOrigin(endpoint, resolved)) {
                    streamError.compareAndSet(null, new McpProtocol.McpException(
                            "Blocked cross-origin SSE message endpoint for security."));
                } else {
                    postUrl = resolved;
                }
            } catch (Exception e) {
                streamError.compareAndSet(null, e);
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
            } catch (Exception ignored) {}
        }
    }

    private JSONObject rpc(String method, JSONObject params, McpCancellationToken token) throws Exception {
        if (postUrl == null) open(token);
        int id = RPC_SEQ.incrementAndGet();
        CountDownLatch latch = new CountDownLatch(1);
        waiters.put(id, latch);
        Request.Builder rb = new Request.Builder()
                .url(postUrl)
                .header("Content-Type", "application/json")
                .post(RequestBody.create(McpProtocol.buildRequest(id, method, params).toString(), JSON_MEDIA));
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                rb.header(e.getKey(), e.getValue());
            }
        }
        Call postCall = client.newCall(rb.build());
        if (token != null) token.onCancel(postCall::cancel);
        try (Response resp = postCall.execute()) {
            String body = resp.body() == null ? "" : resp.body().string();
            if (resp.code() == 401 || resp.code() == 403) {
                throw new McpProtocol.McpException("Authentication failed (HTTP " + resp.code() + ")", resp.code(), true, false, false, false);
            }
            if (resp.code() >= 400) {
                throw new McpProtocol.McpException("SSE POST HTTP " + resp.code() + ": "
                        + McpRedactor.redact(body, headers.values()), resp.code(), false, false, false, false);
            }
            if (body.trim().startsWith("{")) {
                JSONObject direct = new JSONObject(body);
                if (direct.has("result") || direct.has("error")) {
                    responses.put(id, direct);
                    latch.countDown();
                }
            }
        }
        if (!latch.await(25, TimeUnit.SECONDS)) {
            waiters.remove(id);
            throw new McpProtocol.McpException("Timed out waiting for SSE reply to " + method, 0, false, true, false, false);
        }
        waiters.remove(id);
        JSONObject parsed = responses.remove(id);
        if (parsed == null) throw new McpProtocol.McpException("Missing SSE response for " + method);
        if (parsed.has("error") && !parsed.isNull("error")) {
            JSONObject er = parsed.optJSONObject("error");
            throw new McpProtocol.McpException(er != null ? er.optString("message", er.toString()) : String.valueOf(parsed.opt("error")));
        }
        JSONObject res = parsed.optJSONObject("result");
        return res != null ? res : parsed;
    }

    @Override
    public McpProtocol.InitializeResult initialize(McpCancellationToken token) throws Exception {
        if (postUrl == null) open(token);
        McpProtocol.InitializeResult init = McpProtocol.InitializeResult.parse(rpc("initialize", McpProtocol.buildInitializeParams(), token));
        if (init.protocolVersion != null && !init.protocolVersion.isEmpty()) protocolVersion = init.protocolVersion;
        return init;
    }

    @Override
    public void notifyInitialized(McpCancellationToken token) {
        if (postUrl == null) return;
        try {
            Request.Builder rb = new Request.Builder()
                    .url(postUrl)
                    .header("Content-Type", "application/json")
                    .post(RequestBody.create(McpProtocol.buildNotification("notifications/initialized", new JSONObject()).toString(), JSON_MEDIA));
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                    rb.header(e.getKey(), e.getValue());
                }
            }
            try (Response ignored = client.newCall(rb.build()).execute()) {}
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
        closed = true;
        if (streamCall != null) streamCall.cancel();
        endpointReady.countDown();
        for (CountDownLatch l : waiters.values()) l.countDown();
    }
}
