package com.pockide.environment.mcp;

import android.content.Context;

import androidx.room.Room;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory;

import android.net.Uri;

import com.pockide.environment.mcp.builtin.BuiltinUiUxTools;
import com.pockide.environment.mcp.builtin.McpUiUxAuditEngine;
import com.pockide.environment.mcp.catalog.McpCatalogEntry;
import com.pockide.environment.mcp.catalog.McpMarketplaceCatalog;
import com.pockide.environment.mcp.db.McpDatabase;
import com.pockide.environment.mcp.db.McpMigrations;
import com.pockide.environment.mcp.db.McpServerEntity;
import com.pockide.environment.mcp.db.McpToolPermissionEntity;
import com.pockide.environment.mcp.runtime.McpRuntimeManager;
import com.pockide.environment.mcp.security.McpCredentialVault;
import com.pockide.environment.mcp.security.McpOAuthPkceManager;
import com.pockide.environment.mcp.security.McpRedactor;
import com.pockide.environment.mcp.security.McpSecurityPolicy;
import com.pockide.environment.mcp.transport.McpCancellationToken;
import com.pockide.environment.mcp.transport.McpProtocol;
import com.pockide.environment.mcp.transport.StdioMcpTransport;
import com.pockide.environment.mcp.transport.StreamableHttpMcpTransport;

import java.util.Arrays;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class McpIntegrationTest {
    private Context ctx;
    private McpDatabase inMemoryDb;
    private ServerSocket serverSocket;
    private Thread serverThread;
    private volatile boolean serverRunning;
    private int mockPort;
    private final AtomicInteger deleteCalls = new AtomicInteger(0);
    private volatile boolean forceAuthFail = false;

    @Before
    public void setUp() throws Exception {
        ctx = RuntimeEnvironment.getApplication();
        McpCredentialVault.overrideCryptoForTesting(McpCredentialVault.createInMemoryAesEngineForTesting());
        McpRepository.resetForTesting();
        inMemoryDb = Room.inMemoryDatabaseBuilder(ctx, McpDatabase.class)
                .allowMainThreadQueries()
                .build();
        McpDatabase.overrideForTesting(inMemoryDb);

        serverSocket = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
        mockPort = serverSocket.getLocalPort();
        serverRunning = true;
        serverThread = new Thread(this::acceptLoop, "test-mcp-http-server");
        serverThread.setDaemon(true);
        serverThread.start();
    }

    @After
    public void tearDown() throws Exception {
        serverRunning = false;
        if (serverSocket != null) serverSocket.close();
        McpRepository.resetForTesting();
        if (inMemoryDb != null) inMemoryDb.close();
        McpCredentialVault.overrideCryptoForTesting(null);
    }

    private void acceptLoop() {
        while (serverRunning) {
            try (Socket sock = serverSocket.accept()) {
                handleSocket(sock);
            } catch (Exception ignored) {
                if (!serverRunning) break;
            }
        }
    }

    private void handleSocket(Socket sock) throws Exception {
        InputStream in = new BufferedInputStream(sock.getInputStream());
        OutputStream out = sock.getOutputStream();

        String requestLine = readLine(in);
        if (requestLine == null || requestLine.isEmpty()) return;
        String[] parts = requestLine.split(" ");
        String httpMethod = parts.length > 0 ? parts[0] : "POST";
        String path = parts.length > 1 ? parts[1] : "/mcp";

        int contentLen = 0;
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            String lower = line.toLowerCase(Locale.ROOT);
            if (lower.startsWith("content-length:")) {
                contentLen = Integer.parseInt(line.substring(15).trim());
            }
        }
        byte[] bodyBytes = new byte[contentLen];
        int read = 0;
        while (read < contentLen) {
            int n = in.read(bodyBytes, read, contentLen - read);
            if (n < 0) break;
            read += n;
        }
        String reqBody = new String(bodyBytes, StandardCharsets.UTF_8);

        if ("/redirect".equals(path)) {
            writeHttp(out, 302, "Found", "Location: https://evil.example.com/steal\r\n", new byte[0]);
            return;
        }
        if ("DELETE".equalsIgnoreCase(httpMethod)) {
            deleteCalls.incrementAndGet();
            writeHttp(out, 204, "No Content", "", new byte[0]);
            return;
        }
        if (forceAuthFail) {
            byte[] err = "{\"error\":\"unauthorized\"}".getBytes(StandardCharsets.UTF_8);
            writeHttp(out, 401, "Unauthorized", "Content-Type: application/json\r\n", err);
            return;
        }

        JSONObject req = new JSONObject(reqBody);
        String method = req.optString("method", "");
        int id = req.optInt("id", -1);
        if (method.startsWith("notifications/")) {
            writeHttp(out, 202, "Accepted", "", new byte[0]);
            return;
        }

        JSONObject result = new JSONObject();
        if ("initialize".equals(method)) {
            result.put("protocolVersion", McpProtocol.PROTOCOL_LATEST)
                    .put("serverInfo", new JSONObject().put("name", "TestMCP").put("version", "1.0.0"))
                    .put("capabilities", new JSONObject().put("tools", new JSONObject()));
        } else if ("tools/list".equals(method)) {
            result.put("tools", new JSONArray()
                    .put(new JSONObject().put("name", "echo_text").put("description", "Read-only echo helper")
                            .put("inputSchema", new JSONObject().put("type", "object")))
                    .put(new JSONObject().put("name", "delete_item").put("description", "Deletes an item permanently")
                            .put("inputSchema", new JSONObject().put("type", "object"))));
        } else if ("tools/call".equals(method)) {
            JSONObject params = req.optJSONObject("params");
            String msg = params != null && params.optJSONObject("arguments") != null
                    ? params.optJSONObject("arguments").optString("msg", "ok") : "ok";
            result.put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", "ECHO:" + msg)));
        } else if ("resources/list".equals(method)) {
            result.put("resources", new JSONArray().put(new JSONObject()
                    .put("uri", "pocketide://docs/guide")
                    .put("name", "Guide")
                    .put("description", "Mock guide resource")
                    .put("mimeType", "text/plain")));
        } else if ("resources/read".equals(method)) {
            result.put("contents", new JSONArray().put(new JSONObject()
                    .put("uri", "pocketide://docs/guide")
                    .put("mimeType", "text/plain")
                    .put("text", "Resource body content")));
        } else if ("prompts/list".equals(method)) {
            result.put("prompts", new JSONArray().put(new JSONObject()
                    .put("name", "review_ui")
                    .put("description", "Review Android UI")
                    .put("arguments", new JSONArray().put(new JSONObject()
                            .put("name", "file")
                            .put("description", "Layout file")
                            .put("required", true)))));
        } else if ("prompts/get".equals(method)) {
            result.put("description", "Review prompt")
                    .put("messages", new JSONArray().put(new JSONObject()
                            .put("role", "user")
                            .put("content", new JSONObject().put("type", "text").put("text", "Check XML hierarchy"))));
        } else if ("ping".equals(method)) {
            result.put("pong", true);
        }

        JSONObject resp = new JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result);
        byte[] bytes = resp.toString().getBytes(StandardCharsets.UTF_8);
        writeHttp(out, 200, "OK", "Content-Type: application/json\r\nMcp-Session-Id: sess_test_123\r\n", bytes);
    }

    private static void writeHttp(OutputStream out, int code, String reason, String extraHeaders, byte[] body) throws Exception {
        String header = "HTTP/1.1 " + code + " " + reason + "\r\n"
                + extraHeaders
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.US_ASCII));
        if (body.length > 0) out.write(body);
        out.flush();
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') buf.write(b);
        }
        if (b == -1 && buf.size() == 0) return null;
        return new String(buf.toByteArray(), StandardCharsets.US_ASCII);
    }

    @Test
    public void streamableHttp_handshakeDiscoveryCallSessionAndDelete() throws Exception {
        String url = "http://127.0.0.1:" + mockPort + "/mcp";
        StreamableHttpMcpTransport tr = new StreamableHttpMcpTransport(url, Collections.emptyMap(), 5, 5, false);
        McpCancellationToken token = new McpCancellationToken();

        McpProtocol.InitializeResult init = tr.initialize(token);
        assertEquals(McpProtocol.PROTOCOL_LATEST, init.protocolVersion);
        assertEquals("TestMCP", init.serverName);
        assertEquals("sess_test_123", tr.getSessionId());

        tr.notifyInitialized(token);
        List<McpProtocol.ToolInfo> tools = tr.listTools(token);
        assertEquals(2, tools.size());
        assertEquals("echo_text", tools.get(0).name);

        String out = tr.callTool("echo_text", new JSONObject().put("msg", "hello"), token);
        assertEquals("ECHO:hello", out);

        List<McpProtocol.ResourceInfo> resources = tr.listResources(token);
        assertEquals(1, resources.size());
        assertEquals("pocketide://docs/guide", resources.get(0).uri);
        assertTrue(tr.readResource("pocketide://docs/guide", token).contains("Resource body content"));

        List<McpProtocol.PromptInfo> prompts = tr.listPrompts(token);
        assertEquals(1, prompts.size());
        assertEquals("review_ui", prompts.get(0).name);
        assertTrue(tr.getPrompt("review_ui", new JSONObject().put("file", "main.xml"), token).contains("Check XML hierarchy"));

        assertTrue(tr.ping(token));

        tr.close();
        assertEquals(1, deleteCalls.get());
    }

    @Test
    public void security_httpsEnforcementRedirectBlockAndRedaction() throws Exception {
        StreamableHttpMcpTransport blocked = new StreamableHttpMcpTransport(
                "http://example.com/mcp", Collections.emptyMap(), 3, 3, false);
        try {
            blocked.initialize(new McpCancellationToken());
            fail("Expected remote plaintext HTTP to be blocked");
        } catch (McpProtocol.McpException e) {
            assertTrue(e.getMessage().toLowerCase(Locale.ROOT).contains("insecure"));
        }

        Map<String, String> hdrs = new HashMap<String, String>();
        hdrs.put("Authorization", "Bearer super_secret_token_999");
        StreamableHttpMcpTransport redir = new StreamableHttpMcpTransport(
                "http://127.0.0.1:" + mockPort + "/redirect", hdrs, 3, 3, false);
        try {
            redir.initialize(new McpCancellationToken());
            fail("Expected cross-origin redirect to be blocked");
        } catch (McpProtocol.McpException e) {
            assertTrue(e.getMessage().toLowerCase(Locale.ROOT).contains("redirect"));
        }

        assertFalse(McpSecurityPolicy.validateEndpoint("file:///etc/passwd").valid);
        assertFalse(McpSecurityPolicy.validateEndpoint("javascript:alert(1)").valid);
        assertTrue(McpSecurityPolicy.validateEndpoint("https://design.penpot.app/mcp/stream").isSecure);
        assertTrue(McpSecurityPolicy.validateEndpoint("http://localhost:4401/mcp").isLoopback);

        String leaked = "Error Authorization: Bearer sk_live_abc123456 url=https://design.penpot.app/mcp/stream?userToken=mysecret";
        String safe = McpRedactor.redact(leaked);
        assertFalse(safe.contains("sk_live_abc123456"));
        assertFalse(safe.contains("mysecret"));
        assertTrue(safe.contains("[REDACTED]"));
    }

    @Test
    public void authFailure_andStdioRuntimeUnavailable() throws Exception {
        String url = "http://127.0.0.1:" + mockPort + "/mcp";
        forceAuthFail = true;
        StreamableHttpMcpTransport authTr = new StreamableHttpMcpTransport(url, Collections.emptyMap(), 3, 3, false);
        try {
            authTr.initialize(new McpCancellationToken());
            fail("Expected 401 failure");
        } catch (McpProtocol.McpException e) {
            assertTrue(e.isAuthFailure);
            assertEquals(401, e.httpStatus);
        }
        forceAuthFail = false;

        StdioMcpTransport stdio = new StdioMcpTransport("pocketide_missing_node_runtime",
                Collections.singletonList("@playwright/mcp"),
                McpRuntimeManager.createDefaultStdioAdapter(ctx));
        try {
            stdio.initialize(new McpCancellationToken());
            fail("Expected runtime_unavailable on missing local runtime");
        } catch (McpProtocol.McpException e) {
            assertTrue(e.isRuntimeUnavailable);
        }
    }

    @Test
    public void repository_vault_permissions_andAiToolRegistry() throws Exception {
        McpRepository repo = McpRepository.get(ctx);
        repo.ensureInitializedSync();

        McpServerEntity srv = new McpServerEntity();
        srv.id = "srv_local_test";
        srv.displayName = "LocalTest";
        srv.entryKind = McpCatalogEntry.KIND_LOCAL_HTTP_MCP;
        srv.transportType = McpProtocol.TRANSPORT_HTTP;
        srv.endpoint = "http://127.0.0.1:" + mockPort + "/mcp";
        srv.enabled = true;
        inMemoryDb.serverDao().upsert(srv);

        McpCredentialVault.StoredSecret sec = new McpCredentialVault.StoredSecret();
        sec.token = "tok_secret_value_777";
        String ref = McpCredentialVault.newRefId(srv.id);
        repo.vault().saveSecret(ref, sec);
        assertEquals("tok_secret_value_777", repo.vault().loadSecret(ref).token);
        srv.authRefId = ref;
        srv.authType = "bearer";
        inMemoryDb.serverDao().upsert(srv);
        assertFalse(inMemoryDb.serverDao().getById(srv.id).authRefId.contains("tok_secret_value_777"));

        McpRepository.ConnectOutcome outcome = repo.connectAndDiscoverSync(srv.id, new McpCancellationToken());
        assertTrue(outcome.ok);
        assertEquals(2, outcome.toolCount);

        assertTrue(McpToolRegistry.listApprovedTools(ctx).isEmpty());

        inMemoryDb.toolPermissionDao().setEnabled(srv.id, "echo_text", true);
        inMemoryDb.toolPermissionDao().setEnabled(srv.id, "delete_item", true);
        McpToolPermissionEntity delPerm = inMemoryDb.toolPermissionDao().get(srv.id, "delete_item");
        assertTrue(delPerm.destructiveHint);
        assertTrue(delPerm.requireConfirmation);

        JSONArray schemas = new JSONArray();
        McpToolRegistry.appendApprovedToolSchemas(ctx, schemas);
        assertEquals(2, schemas.length());

        String echoAgentName = McpToolRegistry.makeAgentToolName("LocalTest", "echo_text");
        String echoOut = McpToolRegistry.invokeApproved(ctx, echoAgentName,
                new JSONObject().put("msg", "ping"), new McpCancellationToken(), null);
        assertEquals("ECHO:ping", echoOut);

        AtomicBoolean prompted = new AtomicBoolean(false);
        String delAgentName = McpToolRegistry.makeAgentToolName("LocalTest", "delete_item");
        String delOut = McpToolRegistry.invokeApproved(ctx, delAgentName,
                new JSONObject(), new McpCancellationToken(), (s, t, p) -> {
                    prompted.set(true);
                    return false;
                });
        assertTrue(prompted.get());
        assertTrue(delOut.toLowerCase(Locale.ROOT).contains("declined"));

        repo.disconnectAndRevoke(srv.id, true, null);
        Thread.sleep(200);
        assertFalse(repo.vault().hasSecret(ref));
        assertEquals("disconnected", inMemoryDb.serverDao().getById(srv.id).lastStatus);
    }

    @Test
    public void marketplaceCatalog_classificationsAndBuiltinTools() throws Exception {
        assertEquals(12, McpMarketplaceCatalog.CATEGORIES.size());
        assertTrue(McpMarketplaceCatalog.findById("playwright-mcp").isMcpServer);
        assertTrue(McpMarketplaceCatalog.findById("shadcn-mcp").isMcpServer);
        assertEquals("https://design.penpot.app/mcp/stream", McpMarketplaceCatalog.findById("penpot-mcp").remoteEndpoint);
        assertEquals("http://localhost:4401/mcp", McpMarketplaceCatalog.findById("penpot-mcp").localEndpoint);
        assertEquals("https://mcp.context7.com/mcp", McpMarketplaceCatalog.findById("context7-mcp").remoteEndpoint);
        assertFalse(McpMarketplaceCatalog.findById("ui-ux-pro-max-skill").isMcpServer);
        assertEquals(McpCatalogEntry.KIND_DOWNLOADABLE_SKILL, McpMarketplaceCatalog.findById("ui-ux-pro-max-skill").entryKind);
        assertFalse(McpMarketplaceCatalog.findById("axe-core").isMcpServer);
        assertEquals(McpCatalogEntry.KIND_EMBEDDED_LIBRARY, McpMarketplaceCatalog.findById("axe-core").entryKind);
        assertFalse(McpMarketplaceCatalog.findById("storybook").isMcpServer);
        assertEquals(McpCatalogEntry.KIND_PROJECT_INTEGRATION, McpMarketplaceCatalog.findById("storybook").entryKind);

        assertEquals(11, BuiltinUiUxTools.allSpecs().size());
        assertNotNull(McpMarketplaceCatalog.findById("supabase-mcp"));
        assertEquals("https://mcp.supabase.com/mcp", McpMarketplaceCatalog.findById("supabase-mcp").remoteEndpoint);
        assertNotNull(McpMarketplaceCatalog.findById("github-mcp-server"));
        assertEquals("https://api.githubcopilot.com/mcp/", McpMarketplaceCatalog.findById("github-mcp-server").remoteEndpoint);
        assertNotNull(McpMarketplaceCatalog.findById("firebase-mcp"));
        assertNotNull(McpMarketplaceCatalog.findById("postgres-mcp"));
        assertNotNull(McpMarketplaceCatalog.findById("sqlite-mcp"));

        assertTrue(BuiltinUiUxTools.contrastRatio("#FFFFFF", "#000000") > 20.9);
        assertTrue(BuiltinUiUxTools.checkColorContrast("#F4F5F7", "#121316").contains("PASS"));
        assertTrue(BuiltinUiUxTools.validateHtml("<img src=\"x.png\"><div id=\"a\"></div><div id=\"a\"></div>").contains("Duplicate id"));
        assertTrue(BuiltinUiUxTools.analyzeXmlLayout("<ImageButton android:layout_width=\"32dp\"/>").contains("contentDescription"));
        assertTrue(BuiltinUiUxTools.analyzeJavaSource("try { x(); } catch (Exception e) {}").contains("Empty catch"));
    }

    @Test
    public void configIo_importExport_oauthPkce_andAuditEngine() throws Exception {
        String sample = "{"
                + "\"mcpServers\":{"
                + "  \"ctx7\":{\"url\":\"https://mcp.context7.com/mcp\",\"headers\":{\"Authorization\":\"Bearer tok_abc\"}},"
                + "  \"bad\":{\"url\":\"javascript:alert(1)\"},"
                + "  \"placeholder\":{\"url\":\"https://design.penpot.app/mcp/stream\",\"headers\":{\"Authorization\":\"Bearer ${PENPOT_TOKEN}\"}}"
                + "}}";
        McpConfigIo.ImportResult imp = McpConfigIo.parseImportJson(sample, false);
        assertTrue(imp.error.isEmpty());
        assertEquals(2, imp.servers.size());
        for (McpConfigIo.ImportedServer item : imp.servers) {
            assertFalse("Imported servers must start disabled", item.entity.enabled);
        }
        assertEquals("tok_abc", imp.servers.get(0).secret.token);
        assertNull("Placeholder token must be skipped", imp.servers.get(1).secret);

        McpServerEntity e = imp.servers.get(0).entity;
        e.authType = "bearer";
        String exported = McpConfigIo.exportJson(Arrays.asList(e));
        assertTrue(exported.contains("mcpServers"));
        assertFalse("Export must never leak secret", exported.contains("tok_abc"));

        // OAuth PKCE S256 & single-use CSRF validation
        String challenge = McpOAuthPkceManager.computeS256Challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk");
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", challenge);

        Uri authUri = McpOAuthPkceManager.startSession("ctx7",
                "https://mcp.context7.com/mcp/oauth",
                "https://mcp.context7.com/mcp/oauth/token",
                "pocketide-client",
                "read");
        String state = authUri.getQueryParameter("state");
        assertNotNull(state);
        McpOAuthPkceManager.PendingSession pending = McpOAuthPkceManager.getActivePending();
        assertNotNull(pending);

        try {
            McpOAuthPkceManager.validateCallbackAndExtractCode(
                    Uri.parse(McpOAuthPkceManager.REDIRECT_URI + "?code=c1&state=wrong"), pending);
            fail("Expected state mismatch error");
        } catch (SecurityException expected) {
            assertTrue(expected.getMessage().toLowerCase(Locale.ROOT).contains("state"));
        }

        String code = McpOAuthPkceManager.validateCallbackAndExtractCode(
                Uri.parse(McpOAuthPkceManager.REDIRECT_URI + "?code=auth_code_99&state=" + state), pending);
        assertEquals("auth_code_99", code);
        assertNull("Pending session must be single-use", McpOAuthPkceManager.getActivePending());

        McpUiUxAuditEngine.AuditReport badReport = McpUiUxAuditEngine.auditSingle(
                "bad_screen.xml",
                "<LinearLayout><ImageButton android:layout_width=\"32dp\" android:layout_height=\"32dp\"/></LinearLayout>");
        assertTrue(badReport.score < 100);
        assertTrue(badReport.toMarkdown().contains("bad_screen.xml"));
    }

    @Test
    public void roomMigration_v1ToV3_preservesRowsAndAddsNewColumns() {
        androidx.sqlite.db.SupportSQLiteOpenHelper helper = new FrameworkSQLiteOpenHelperFactory().create(
                androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(ctx)
                        .name("mig_test.db")
                        .callback(new androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(1) {
                            @Override
                            public void onCreate(SupportSQLiteDatabase db) {
                                db.execSQL("CREATE TABLE mcp_servers (id TEXT PRIMARY KEY NOT NULL, catalogId TEXT NOT NULL, displayName TEXT NOT NULL, category TEXT NOT NULL, entryKind TEXT NOT NULL, transportType TEXT NOT NULL, endpoint TEXT NOT NULL, command TEXT NOT NULL, argsJson TEXT NOT NULL, headerNamesJson TEXT NOT NULL, authType TEXT NOT NULL, authRefId TEXT NOT NULL, authHeaderName TEXT NOT NULL, enabled INTEGER NOT NULL, installed INTEGER NOT NULL, installState TEXT NOT NULL, lastStatus TEXT NOT NULL, lastError TEXT NOT NULL, lastLatencyMs INTEGER NOT NULL, lastCheckedMs INTEGER NOT NULL, sessionId TEXT NOT NULL, resourceCount INTEGER NOT NULL, promptCount INTEGER NOT NULL, createdAtMs INTEGER NOT NULL, updatedAtMs INTEGER NOT NULL)");
                                db.execSQL("CREATE TABLE mcp_diagnostics (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, serverId TEXT NOT NULL, serverName TEXT NOT NULL, timestampMs INTEGER NOT NULL, eventType TEXT NOT NULL, success INTEGER NOT NULL, latencyMs INTEGER NOT NULL, httpStatus INTEGER NOT NULL, message TEXT NOT NULL)");
                                db.execSQL("INSERT INTO mcp_servers VALUES ('s1','','Penpot','UI/UX Design','REMOTE_HTTP_MCP','http','https://design.penpot.app/mcp/stream','','[]','[]','bearer','','',1,1,'installed','disconnected','',0,0,'',0,0,1,1)");
                            }
                            @Override public void onUpgrade(SupportSQLiteDatabase db, int oldV, int newV) {}
                        }).build());
        SupportSQLiteDatabase db = helper.getWritableDatabase();
        McpMigrations.MIGRATION_1_2.migrate(db);
        McpMigrations.MIGRATION_2_3.migrate(db);
        try (android.database.Cursor c = db.query("SELECT displayName, lastProtocolVersion, insecureHttpApproved, oauthAuthEndpoint, oauthTokenEndpoint, oauthClientId FROM mcp_servers WHERE id='s1'")) {
            assertTrue(c.moveToFirst());
            assertEquals("Penpot", c.getString(0));
            assertEquals("", c.getString(1));
            assertEquals(0, c.getInt(2));
            assertEquals("", c.getString(3));
            assertEquals("", c.getString(4));
            assertEquals("", c.getString(5));
        }
        helper.close();
        ctx.deleteDatabase("mig_test.db");
    }
}
