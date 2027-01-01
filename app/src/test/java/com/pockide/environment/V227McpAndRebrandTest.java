package com.pockide.environment;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class V227McpAndRebrandTest {

	@Test
	public void mcpParseFlexible_handlesLinksMcpServersJsonArraysAndCli() {
		// 1. Plain HTTP and SSE URLs
		McpManager.ParseResult httpRes = McpManager.parseFlexible("https://mcp.context7.com/mcp", "");
		assertEquals("", httpRes.error);
		assertEquals(1, httpRes.servers.size());
		assertEquals(McpManager.TRANSPORT_HTTP, httpRes.servers.get(0).transport);
		assertEquals("Context7", httpRes.servers.get(0).name);

		McpManager.ParseResult sseRes = McpManager.parseFlexible("https://api.example.com/sse", "DocsSSE");
		assertEquals(1, sseRes.servers.size());
		assertEquals(McpManager.TRANSPORT_SSE, sseRes.servers.get(0).transport);
		assertEquals("DocsSSE", sseRes.servers.get(0).name);

		// 2. Claude / Cursor standard mcpServers JSON
		String mcpServersJson = "```json\n{\n"
				+ "  \"mcpServers\": {\n"
				+ "    \"github\": {\n"
				+ "      \"type\": \"http\",\n"
				+ "      \"url\": \"https://api.githubcopilot.com/mcp/\",\n"
				+ "      \"headers\": {\"Authorization\": \"Bearer tok_123\"}\n"
				+ "    },\n"
				+ "    \"filesystem\": {\n"
				+ "      \"command\": \"npx\",\n"
				+ "      \"args\": [\"-y\", \"@modelcontextprotocol/server-filesystem\", \"/workspace\"]\n"
				+ "    }\n"
				+ "  }\n"
				+ "}\n```";
		McpManager.ParseResult claudeRes = McpManager.parseFlexible(mcpServersJson, "");
		assertEquals("", claudeRes.error);
		assertEquals(2, claudeRes.servers.size());
		assertEquals("github", claudeRes.servers.get(0).name);
		assertEquals("Bearer tok_123", claudeRes.servers.get(0).headers.get("Authorization"));
		assertEquals(McpManager.TRANSPORT_STDIO, claudeRes.servers.get(1).transport);
		assertEquals("npx", claudeRes.servers.get(1).command);
		assertEquals(3, claudeRes.servers.get(1).args.size());

		// 3. VS Code "servers" format + JSON array
		McpManager.ParseResult vsRes = McpManager.parseFlexible(
				"{\"servers\":{\"deepwiki\":{\"type\":\"sse\",\"url\":\"https://mcp.deepwiki.com/sse\"}}}", "");
		assertEquals(1, vsRes.servers.size());
		assertEquals("deepwiki", vsRes.servers.get(0).name);
		assertEquals(McpManager.TRANSPORT_SSE, vsRes.servers.get(0).transport);

		McpManager.ParseResult arrRes = McpManager.parseFlexible(
				"[\"https://a.example.com/mcp\", {\"name\":\"B\",\"url\":\"https://b.example.com/sse\"}]", "");
		assertEquals(2, arrRes.servers.size());

		// 4. curl command with header
		McpManager.ParseResult curlRes = McpManager.parseFlexible(
				"curl -H \"x-api-key: secret\" https://mcp.custom.dev/mcp", "CustomCurl");
		assertEquals(1, curlRes.servers.size());
		assertEquals("secret", curlRes.servers.get(0).headers.get("x-api-key"));
		assertEquals("https://mcp.custom.dev/mcp", curlRes.servers.get(0).url);
	}

	@Test
	public void mcpPersistenceAgentToolSchemasAndSseParsing() throws Exception {
		Context ctx = RuntimeEnvironment.getApplication();
		McpManager.save(ctx, new java.util.ArrayList<McpManager.McpServer>());

		McpManager.McpServer s = new McpManager.McpServer();
		s.id = "srv_docs";
		s.name = "Context7 Docs";
		s.transport = McpManager.TRANSPORT_HTTP;
		s.url = "https://mcp.context7.com/mcp";
		s.lastStatus = "connected";

		McpManager.McpTool t = new McpManager.McpTool();
		t.name = "resolve-library-id";
		t.description = "Resolves a library name to an ID";
		t.inputSchemaJson = "{\"type\":\"object\",\"properties\":{\"libraryName\":{\"type\":\"string\"}}}";
		s.tools.add(t);

		McpManager.upsert(ctx, s);
		assertEquals(1, McpManager.enabledCount(ctx));
		assertEquals(1, McpManager.totalToolCount(ctx));

		JSONArray agentTools = new JSONArray();
		McpManager.appendAgentTools(ctx, agentTools);
		assertEquals(1, agentTools.length());
		String exposedName = agentTools.getJSONObject(0).getJSONObject("function").getString("name");
		assertTrue(exposedName.startsWith("mcp__"));
		assertNotNull(McpManager.findBinding(ctx, exposedName));

		String exported = McpManager.exportConfigJson(McpManager.load(ctx));
		assertTrue(exported.contains("\"mcpServers\""));
		assertTrue(exported.contains("https://mcp.context7.com/mcp"));

		// Verify SSE JSON-RPC frame extraction
		String ssePayload = "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":42,\"result\":{\"tools\":[{\"name\":\"ping\"}]}}\n\n";
		JSONObject parsed = McpManager.extractJsonRpcFromSse(ssePayload, 42);
		assertNotNull(parsed);
		assertEquals(42, parsed.getInt("id"));

		Map<String, String> hdrs = McpManager.parseHeadersText("Authorization: Bearer abc\nX-Env=prod");
		assertEquals("Bearer abc", hdrs.get("Authorization"));
		assertEquals("prod", hdrs.get("X-Env"));
	}

	@Test
	public void pocketStudioRebrand_v227ThemeAndChangelog() {
		VTheme studio = VTheme.get(VTheme.POCKET_STUDIO);
		assertEquals("Pocket IDE", studio.name);
		assertNotEquals(0, studio.accent2);
		assertNotEquals(studio.accent, studio.accent2);
		assertEquals("2.27", HomeUi.CHANGELOG[0][0]);

		Context ctx = RuntimeEnvironment.getApplication();
		List<McpManager.McpServer> empty = McpManager.load(ctx);
		assertNotNull(empty);
	}

	@Test
	public void interactiveLearnHub_walkthroughsPlaygroundAndConcepts() {
		Context ctx = RuntimeEnvironment.getApplication();
		int baseXp = LearnProgress.xp(ctx);
		LearnExtras.Walkthrough wt = LearnExtras.WALKTHROUGHS[0];
		LearnProgress.setWalkthroughStepDone(ctx, wt.id, 0, true);
		assertTrue(LearnProgress.isWalkthroughStepDone(ctx, wt.id, 0));
		assertEquals(1, LearnProgress.walkthroughDoneCount(ctx, wt));
		assertEquals(baseXp + 10, LearnProgress.xp(ctx));
		assertEquals(1 + ((baseXp + 10) / 100), LearnProgress.level(ctx));

		String[] steps = LearnSheetUi.splitConcepts("First concept sentence.\n\nSecond concept sentence.");
		assertEquals(2, steps.length);

		String out = LearnSheetUi.simulateConsoleOutput("val name = \"Julian\"\nprintln(\"Hello $name!\")");
		assertTrue(out.contains("Hello Julian!"));

		String cssHtml = LearnSheetUi.wrapWebSnippet(".card { color: red; }", true, false);
		assertTrue(cssHtml.contains("<style>"));
		String jsHtml = LearnSheetUi.wrapWebSnippet("console.log('ok');", false, true);
		assertTrue(jsHtml.contains("<script>"));
	}

	@Test
	public void obsidianPalette_kotlinFixesAndApkVault() throws Exception {
		// Verify sleek Linear/Zed Obsidian Precision palette tokens
		VTheme th = VTheme.get(VTheme.POCKET_STUDIO);
		assertEquals(0xFF08090A, th.bg);
		assertEquals(0xFF121316, th.surface);
		assertEquals(0xFF23252A, th.border);
		assertEquals(0xFF5E6AD2, th.accent);
		assertEquals(0xFF2EBD59, th.accent2);

		// Verify Kotlin compiler isolation & low-memory safeguards
		ClassLoader isolated = PcKotlinc.isolatedBootParent();
		assertNotNull(isolated);
		assertNotEquals(PcKotlinc.class.getClassLoader(), isolated);
		String stamp = PcKotlinc.computeCacheStamp(null, false);
		assertTrue(stamp.startsWith("v3|"));

		PcProject p = new PcProject();
		p.packageName = "com.test.app";
		p.javaVersion = "1.8";
		List<String> args = PcKotlinc.buildArgs(p, new java.io.File("/tmp/cls"), "/tmp/a.jar", null, null, null);
		assertTrue(args.contains("-Xskip-prerelease-check"));
		assertTrue(args.contains("-language-version"));
		assertTrue(args.contains("1.9"));

		// Verify ApkVault persists built APKs and diagnostics outside cacheDir
		Context ctx = RuntimeEnvironment.getApplication();
		java.io.File tmp = java.io.File.createTempFile("vault_test", ".apk", ctx.getCacheDir());
		try (java.io.FileOutputStream fos = new java.io.FileOutputStream(tmp)) {
			fos.write(new byte[]{1, 2, 3, 4});
		}
		java.io.File saved = ApkVault.saveBuiltApk(ctx, tmp);
		assertTrue(saved.isFile());
		assertFalse(ApkVault.listApks(ctx).isEmpty());

		ApkVault.saveBuildLog(ctx, "Test diagnostic line");
		assertTrue(ApkVault.readLastBuildLog(ctx).contains("Test diagnostic line"));
		ApkVault.clearLastBuildLog(ctx);
		assertEquals("", ApkVault.readLastBuildLog(ctx));
	}

	@Test
	public void v229_crashDecoderBuildCacheAndApkCompare() throws Exception {
		// CrashDecoder parses stack traces, generates hints, and prioritizes app frames
		String trace = "FATAL EXCEPTION: main\n"
				+ "Caused by: java.lang.NullPointerException: Attempt to invoke virtual method\n"
				+ "\tat android.view.View.performClick(View.java:7448)\n"
				+ "\tat com.example.app.MainActivity.onCreate(MainActivity.kt:42)\n";
		CrashDecoder.Decoded d = CrashDecoder.decode(trace);
		assertEquals("NullPointerException", d.exception);
		assertTrue(d.plainHint.toLowerCase(java.util.Locale.ROOT).contains("null"));
		CrashDecoder.Frame best = CrashDecoder.firstFrame(trace);
		assertNotNull(best);
		assertEquals("MainActivity.kt", best.fileName);
		assertEquals(42, best.line);

		// BuildCache fingerprints detect edits cleanly
		Context ctx = RuntimeEnvironment.getApplication();
		java.io.File workDir = new java.io.File(ctx.getCacheDir(), "bcache_test");
		workDir.mkdirs();
		java.io.File src = new java.io.File(workDir, "Main.java");
		try (java.io.FileOutputStream fos = new java.io.FileOutputStream(src)) {
			fos.write("class Main {}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
		}
		String fp1 = BuildCache.fingerprint("salt", java.util.Collections.singletonList(src));
		assertFalse(fp1.isEmpty());
		String fp2 = BuildCache.fingerprint("salt", java.util.Collections.singletonList(src));
		assertEquals(fp1, fp2);
		String fp3 = BuildCache.fingerprint("salt2", java.util.Collections.singletonList(src));
		assertNotEquals(fp1, fp3);

		// ApkVault inspectBreakdown + compare
		java.io.File apk1 = new java.io.File(workDir, "v1.apk");
		java.io.File apk2 = new java.io.File(workDir, "v2.apk");
		writeMiniApk(apk1, 100, 50);
		writeMiniApk(apk2, 260, 50);
		ApkVault.SizeBreakdown sb = ApkVault.inspectBreakdown(apk2);
		assertEquals(2, sb.entryCount);
		assertTrue(sb.dexBytes > 0);
		assertTrue(sb.resBytes > 0);
		ApkVault.ApkDiff diff = ApkVault.compare(apk1, apk2);
		assertTrue(diff.dexDelta >= 0);
		assertEquals("0 B", ApkVault.ApkDiff.formatDelta(0));
		assertTrue(ApkVault.ApkDiff.formatDelta(1024).startsWith("+"));

		// BuildCache summary & size reporting
		java.io.File cacheSub = new java.io.File(workDir, ".buildcache");
		cacheSub.mkdirs();
		try (java.io.FileOutputStream cf = new java.io.FileOutputStream(new java.io.File(cacheSub, "ecj.sha256"))) {
			cf.write("0123456789abcdef".getBytes(java.nio.charset.StandardCharsets.UTF_8));
		}
		assertTrue(BuildCache.cacheSizeBytes(workDir) >= 16L);
		java.util.List<BuildCache.StepCacheEvent> events = java.util.Arrays.asList(
				new BuildCache.StepCacheEvent("Compile resources", true, 4, "Cached (unchanged)"),
				new BuildCache.StepCacheEvent("Compile Java", false, 310, "Rebuilt"));
		String cacheSummary = BuildCache.formatSummary(events, workDir);
		assertTrue(cacheSummary.contains("1 of 2 steps cached"));
		assertTrue(cacheSummary.contains("Cache "));
	}

	private static void writeMiniApk(java.io.File out, int dexSize, int resSize) throws Exception {
		java.util.Random rng = new java.util.Random(42L);
		byte[] dex = new byte[dexSize];
		byte[] res = new byte[resSize];
		rng.nextBytes(dex);
		rng.nextBytes(res);
		try (java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(out))) {
			zos.putNextEntry(new java.util.zip.ZipEntry("classes.dex"));
			zos.write(dex);
			zos.closeEntry();
			zos.putNextEntry(new java.util.zip.ZipEntry("res/layout/main.xml"));
			zos.write(res);
			zos.closeEntry();
		}
	}
}
