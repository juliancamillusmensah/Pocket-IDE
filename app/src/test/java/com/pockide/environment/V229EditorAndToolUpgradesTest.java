package com.pockide.environment;

import android.content.Context;

import com.pockide.environment.mcp.builtin.McpUiUxAuditEngine;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class V229EditorAndToolUpgradesTest {

	@Test
	public void complete_scanProjectSymbolsMergesUnsavedOpenBuffersAndXmlIds() throws Exception {
		File proj = Files.createTempDirectory("pide-v229-sym").toFile();
		try {
			File pkg = new File(proj, "app/src/main/java/com/demo/v229");
			File resLayout = new File(proj, "app/src/main/res/layout");
			pkg.mkdirs();
			resLayout.mkdirs();

			File serviceFile = new File(pkg, "LiveService.java");
			Fs.write(serviceFile, "package com.demo.v229;\npublic class LiveService { public void oldDiskMethod() {} }\n");

			File layoutFile = new File(resLayout, "screen_vault.xml");
			Fs.write(layoutFile,
					"<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\">\n"
							+ "    <Button android:id=\"@+id/vault_install_btn\" />\n"
							+ "</LinearLayout>\n");

			// Unsaved open buffer overrides disk content with new symbol name
			Map<File, String> dirty = new HashMap<File, String>();
			dirty.put(serviceFile,
					"package com.demo.v229;\n"
							+ "public class LiveService {\n"
							+ "    public static final int MAX_CACHE_MB = 64;\n"
							+ "    public void unsavedHotSymbol() {}\n"
							+ "}\n");

			ArrayList<Complete.Item> items = Complete.scanProjectSymbols(proj, dirty);
			boolean hasClass = false;
			boolean hasHotMethod = false;
			boolean hasConst = false;
			boolean hasXmlId = false;
			boolean hasLayout = false;
			for (Complete.Item it : items) {
				if ("LiveService".equals(it.label) && "com.demo.v229.LiveService".equals(it.importFqn)) hasClass = true;
				if (it.label.startsWith("unsavedHotSymbol")) hasHotMethod = true;
				if ("MAX_CACHE_MB".equals(it.label)) hasConst = true;
				if ("R.id.vault_install_btn".equals(it.label) || "vault_install_btn".equals(it.label)) hasXmlId = true;
				if ("R.layout.screen_vault".equals(it.label) || "screen_vault".equals(it.label)) hasLayout = true;
			}
			assertTrue(hasClass);
			assertTrue(hasHotMethod);
			assertTrue(hasConst);
			assertTrue(hasXmlId);
			assertTrue(hasLayout);
		} finally {
			deleteTree(proj);
		}
	}

	@Test
	public void auditEngine_formatsAiPromptAndConsumesPendingBridgeOnce() {
		String badXml = "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\">\n"
				+ "    <ImageButton android:layout_width=\"32dp\" android:layout_height=\"32dp\" />\n"
				+ "</LinearLayout>\n";
		McpUiUxAuditEngine.AuditReport report = McpUiUxAuditEngine.auditSingle("bad.xml", badXml);
		assertTrue(report.issueCount + report.warnCount > 0);

		String prompt = McpUiUxAuditEngine.formatAiPrompt(report);
		assertTrue(prompt.contains("48dp"));
		assertTrue(prompt.contains("bad.xml"));

		McpUiUxAuditEngine.setPendingAiPrompt(prompt);
		assertEquals(prompt, McpUiUxAuditEngine.consumePendingAiPrompt());
		assertNull(McpUiUxAuditEngine.consumePendingAiPrompt());
	}

	@Test
	public void diffViewer_tracksAddedRemovedAndModifiedLines() {
		String before = "alpha\nbeta\ngamma\n";
		String after = "alpha\nbeta_updated\ngamma\ndelta\n";
		DiffViewerUi.DiffSummary diff = DiffViewerUi.diff(before, after);
		assertTrue(diff.added >= 2);
		assertTrue(diff.removed >= 1);
		assertFalse(diff.hunkStarts.isEmpty());
	}

	@Test
	public void apkVault_inspectsBreakdownAndComparesTwoApks() throws Exception {
		File tmp = Files.createTempDirectory("pide-v229-apk").toFile();
		try {
			File older = new File(tmp, "app-v1.apk");
			writeSyntheticApk(older, 200, 100, 0, 50);

			File newer = new File(tmp, "app-v2.apk");
			writeSyntheticApk(newer, 500, 220, 300, 50);

			ApkVault.SizeBreakdown b = ApkVault.inspectBreakdown(newer);
			assertTrue(b.dexBytes > 0);
			assertTrue(b.resBytes > 0);
			assertTrue(b.nativeBytes > 0);
			assertTrue(b.assetsBytes > 0);
			assertTrue(b.entryCount >= 5);

			ApkVault.ApkDiff d = ApkVault.compare(older, newer);
			assertEquals("app-v1.apk", d.olderName);
			assertEquals("app-v2.apk", d.newerName);
			assertTrue(d.dexDelta > 0);
			assertTrue(d.nativeDelta > 0);
			assertTrue(ApkVault.ApkDiff.formatDelta(d.dexDelta).startsWith("+"));
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void unitTestRunner_discoversTestsAndCountsSuiteMetrics() throws Exception {
		File proj = Files.createTempDirectory("pide-v229-tests").toFile();
		try {
			File testDir = new File(proj, "app/src/test/java/com/demo/calc");
			testDir.mkdirs();
			File t1 = new File(testDir, "MathTest.java");
			Fs.write(t1, "package com.demo.calc;\nimport org.junit.Test;\npublic class MathTest { @Test public void adds() {} }\n");

			File active = new File(proj, "ScratchTest.kt");
			Fs.write(active, "package com.demo.scratch\nimport org.junit.Test\nclass ScratchTest { @Test fun ok() {} }\n");

			List<File> found = UnitTestRunnerUi.discoverTestFiles(proj, active);
			assertEquals(2, found.size());

			List<String> fqns = UnitTestRunnerUi.extractTestClassFqns(found);
			assertTrue(fqns.contains("com.demo.calc.MathTest"));
			assertTrue(fqns.contains("com.demo.scratch.ScratchTest"));

			UnitTestRunnerUi.SuiteReport rep = new UnitTestRunnerUi.SuiteReport();
			rep.compiled = true;
			rep.cases.add(new UnitTestRunnerUi.TestCaseResult("MathTest", "adds", true, false, 4, ""));
			rep.cases.add(new UnitTestRunnerUi.TestCaseResult("MathTest", "divZero", false, false, 7, "AssertionError"));
			rep.cases.add(new UnitTestRunnerUi.TestCaseResult("MathTest", "pending", false, true, 0, "Ignored"));
			assertEquals(1, rep.passedCount());
			assertEquals(1, rep.failedCount());
			assertEquals(1, rep.skippedCount());
		} finally {
			deleteTree(proj);
		}
	}

	@Test
	public void aabExporter_packagesProtobufConfigAndV1SignedPlayBundle() throws Exception {
		Context ctx = RuntimeEnvironment.getApplication();
		File tmp = Files.createTempDirectory("pide-v229-aab").toFile();
		try {
			char[] pass = "secret123".toCharArray();
			File ksFile = ReleaseConfig.generatePkcs12Keystore(
					ctx, "play-upload.p12", "upload", pass, pass,
					"Developer", "Pocket Studio", "US", 25);
			assertTrue(ksFile.isFile());

			ReleaseConfig cfg = ReleaseConfig.load(ctx);
			cfg.keystorePath = ksFile.getAbsolutePath();
			cfg.alias = "upload";
			cfg.releaseMode = true;
			ReleaseConfig.setSessionPasswords("secret123", "secret123");
			ReleaseConfig.LoadedSigner signer = cfg.loadSigner();
			assertNotNull(signer);

			File srcApk = new File(tmp, "demo-release.apk");
			writeSyntheticApk(srcApk, 256, 128, 64, 32);

			File outAab = new File(tmp, "demo-release.aab");
			int entries = PcAabExporter.buildSignedBundle(srcApk, outAab, "com.demo.aab", signer);
			assertTrue(outAab.isFile() && outAab.length() > 0);
			assertTrue(entries >= 8);

			try (ZipFile zf = new ZipFile(outAab)) {
				assertNotNull(zf.getEntry("BundleConfig.pb"));
				assertTrue(zf.getEntry("BundleConfig.pb").getSize() > 10);
				assertNotNull(zf.getEntry("base/resources.pb"));
				assertNotNull(zf.getEntry("base/manifest/AndroidManifest.xml"));
				assertNotNull(zf.getEntry("base/dex/classes.dex"));
				assertNotNull(zf.getEntry("base/res/layout/activity_main.xml"));
				assertNotNull(zf.getEntry("base/lib/arm64-v8a/libdemo.so"));
				assertNotNull(zf.getEntry("base/assets/data.txt"));
				assertNotNull(zf.getEntry("META-INF/MANIFEST.MF"));
				assertNotNull(zf.getEntry("META-INF/UPLOAD.SF"));
				assertNotNull(zf.getEntry("META-INF/UPLOAD.RSA"));
			}
		} finally {
			ReleaseConfig.clearSessionPasswords();
			deleteTree(tmp);
		}
	}

	private static void writeSyntheticApk(File target, int dexLen, int resLen, int soLen, int assetLen) throws Exception {
		try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(target))) {
			zos.putNextEntry(new ZipEntry("AndroidManifest.xml"));
			zos.write("AXML_MANIFEST".getBytes(StandardCharsets.UTF_8));
			zos.closeEntry();

			zos.putNextEntry(new ZipEntry("classes.dex"));
			zos.write(new byte[dexLen]);
			zos.closeEntry();

			zos.putNextEntry(new ZipEntry("res/layout/activity_main.xml"));
			zos.write(new byte[resLen]);
			zos.closeEntry();

			if (soLen > 0) {
				zos.putNextEntry(new ZipEntry("lib/arm64-v8a/libdemo.so"));
				zos.write(new byte[soLen]);
				zos.closeEntry();
			}
			if (assetLen > 0) {
				zos.putNextEntry(new ZipEntry("assets/data.txt"));
				zos.write(new byte[assetLen]);
				zos.closeEntry();
			}
		}
	}

	private static void deleteTree(File f) {
		if (f == null || !f.exists()) return;
		File[] kids = f.listFiles();
		if (kids != null) {
			for (File k : kids) deleteTree(k);
		}
		f.delete();
	}
}
