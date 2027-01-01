package com.pockide.environment.mcp.transport;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Local STDIO MCP adapter with explicit runtime availability verification.
 * Never assumes Android ships with Node.js, npm, npx, or arbitrary CLI runtimes,
 * and never reports false connection success when a required runtime is missing.
 */
public final class StdioMcpTransport implements McpTransport {
    public interface RuntimeAdapter {
        /** Returns null if the command can be executed safely, otherwise a clear user-facing requirement message. */
        String checkAvailability(String command);
        /** Optional factory for launching an explicitly user-managed local runtime process. */
        Process launch(String command, List<String> args) throws Exception;
    }

    private static final AtomicInteger RPC_SEQ = new AtomicInteger(7000);

    private final String command;
    private final List<String> args;
    private final RuntimeAdapter adapter;
    private Process process;
    private BufferedWriter stdin;
    private BufferedReader stdout;
    private String protocolVersion = McpProtocol.PROTOCOL_LATEST;

    public StdioMcpTransport(String command, List<String> args, RuntimeAdapter adapter) {
        this.command = command == null ? "" : command.trim();
        this.args = args;
        this.adapter = adapter;
    }

    @Override
    public String transportId() {
        return McpProtocol.TRANSPORT_STDIO;
    }

    private void ensureStarted() throws Exception {
        if (process != null) return;
        if (command.isEmpty()) {
            throw new McpProtocol.McpException(
                    "No STDIO command configured.", 0, false, false, false, true);
        }
        String missing = adapter == null
                ? "STDIO execution requires an installed local runtime (e.g. Node.js/Termux) or an HTTP/SSE bridge URL. Android does not include npm/npx by default."
                : adapter.checkAvailability(command);
        if (missing != null && !missing.isEmpty()) {
            throw new McpProtocol.McpException(missing, 0, false, false, false, true);
        }
        process = adapter.launch(command, args);
        stdin = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
        stdout = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
    }

    private JSONObject rpc(String method, JSONObject params, McpCancellationToken token) throws Exception {
        ensureStarted();
        if (token != null) token.onCancel(this::close);
        int id = RPC_SEQ.incrementAndGet();
        stdin.write(McpProtocol.buildRequest(id, method, params).toString());
        stdin.newLine();
        stdin.flush();

        String line;
        while ((line = stdout.readLine()) != null) {
            if (token != null && token.isCancelled()) {
                throw new McpProtocol.McpException("Cancelled");
            }
            String t = line.trim();
            if (!t.startsWith("{")) continue;
            JSONObject obj = new JSONObject(t);
            if (obj.optInt("id", -1) == id) {
                if (obj.has("error") && !obj.isNull("error")) {
                    JSONObject er = obj.optJSONObject("error");
                    throw new McpProtocol.McpException(er != null ? er.optString("message", er.toString()) : String.valueOf(obj.opt("error")));
                }
                JSONObject res = obj.optJSONObject("result");
                return res != null ? res : obj;
            }
        }
        throw new McpProtocol.McpException("STDIO process exited before replying to " + method, 0, false, false, false, true);
    }

    @Override
    public McpProtocol.InitializeResult initialize(McpCancellationToken token) throws Exception {
        McpProtocol.InitializeResult ir = McpProtocol.InitializeResult.parse(rpc("initialize", McpProtocol.buildInitializeParams(), token));
        if (ir.protocolVersion != null && !ir.protocolVersion.isEmpty()) protocolVersion = ir.protocolVersion;
        return ir;
    }

    @Override
    public void notifyInitialized(McpCancellationToken token) {
        if (stdin == null) return;
        try {
            stdin.write(McpProtocol.buildNotification("notifications/initialized", new JSONObject()).toString());
            stdin.newLine();
            stdin.flush();
        } catch (Exception ignored) {}
    }

    @Override
    public List<McpProtocol.ToolInfo> listTools(McpCancellationToken token) throws Exception {
        return McpProtocol.ToolInfo.parseList(rpc("tools/list", new JSONObject(), token));
    }

    @Override
    public int listResourcesCount(McpCancellationToken token) {
        return 0;
    }

    @Override
    public int listPromptsCount(McpCancellationToken token) {
        return 0;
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
        if (process != null) {
            try {
                process.destroy();
                process.waitFor(2, TimeUnit.SECONDS);
            } catch (Exception ignored) {}
            process = null;
        }
        stdin = null;
        stdout = null;
    }
}
