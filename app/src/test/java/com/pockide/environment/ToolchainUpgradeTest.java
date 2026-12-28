package com.pockide.environment;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class ToolchainUpgradeTest {

	@Rule
	public TemporaryFolder tmp = new TemporaryFolder();

	@Test
	public void buildToolsPaths_createsStructuredLayoutAndHashes() throws Exception {
		File root = tmp.newFolder("AndroidBuildTools");
		BuildToolsPaths p = new BuildToolsPaths(root);
		p.ensureLayout();

		assertTrue(new File(root, "tools/aidl").isDirectory());
		assertTrue(new File(root, "tools/aapt2").isDirectory());
		assertTrue(new File(root, "tools/d8").isDirectory());
		assertTrue(new File(root, "tools/r8").isDirectory());
		assertTrue(new File(root, "tools/apksigner").isDirectory());
		assertTrue(new File(root, "tools/zipalign").isDirectory());
		assertTrue(new File(root, "kotlin/compiler").isDirectory());
		assertTrue(new File(root, "kotlin/stdlib").isDirectory());
		assertTrue(new File(root, "kotlin/dependencies").isDirectory());
		assertTrue(new File(root, "libraries/gson").isDirectory());
		assertTrue(new File(root, "libraries/okhttp").isDirectory());
		assertTrue(new File(root, "libraries/zip4j").isDirectory());
		assertTrue(new File(root, "cache/downloads").isDirectory());
		assertTrue(new File(root, "manifests").isDirectory());

		File sample = new File(p.versionedDir("kotlin/stdlib", "2.0.21"), "test.txt");
		Fs.write(sample, "hello");
		assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", BuildToolsPaths.sha256(sample));
		assertEquals("aaf4c61ddcc5e8a2dabede0f3b482cd9aea9434d", BuildToolsPaths.sha1(sample));
		assertEquals("1.0 KB", BuildToolsPaths.formatBytes(1024));
	}

	@Test
	public void buildToolsManager_catalogUsesOfficialHttpsReposOnly() {
		for (BuildToolComponent c : BuildToolsManager.catalog()) {
			if (c.canDownload()) {
				assertTrue("Expected HTTPS official Maven URL for " + c.id + ": " + c.downloadUrl,
						c.downloadUrl.startsWith("https://repo1.maven.org/maven2/")
								|| c.downloadUrl.startsWith("https://dl.google.com/dl/android/maven2/"));
			}
		}
		BuildToolComponent aidl = BuildToolsManager.find("aidl");
		assertNotNull(aidl);
		assertFalse("AIDL should require manual import honestly", aidl.canDownload());
		assertNotNull(BuildToolsManager.find("kotlin-compiler"));
		assertNotNull(BuildToolsManager.find("gson"));
		assertNotNull(BuildToolsManager.find("okhttp"));
		assertNotNull(BuildToolsManager.find("zip4j"));
		assertNotNull(BuildToolsManager.find("apksig"));
	}

	@Test
	public void buildToolsManager_manualAndOfflineImportPersistChecksums() throws Exception {
		Context ctx = ApplicationProvider.getApplicationContext();
		BuildToolsManager mgr = new BuildToolsManager(ctx);
		BuildToolComponent gson = BuildToolsManager.find("gson");
		assertNotNull(gson);

		String sha = mgr.importManual(gson, new ByteArrayInputStream("fake-jar-bytes".getBytes(StandardCharsets.UTF_8)));
		assertEquals(64, sha.length());
		assertEquals(BuildToolComponent.STATUS_INSTALLED, mgr.statusOf(gson));
		assertEquals(sha, mgr.installedSha256("gson"));
		assertNotNull(mgr.installedFile("gson"));

		mgr.removeComponent("gson");
		assertNull(mgr.installedFile("gson"));
		assertEquals(BuildToolComponent.STATUS_MISSING, mgr.statusOf(gson));

		// Offline ZIP bundle import
		ByteArrayOutputStream bos = new ByteArrayOutputStream();
		try (ZipOutputStream zos = new ZipOutputStream(bos)) {
			zos.putNextEntry(new ZipEntry("bundle/zip4j-2.11.5.jar"));
			zos.write("zip4j-payload".getBytes(StandardCharsets.UTF_8));
			zos.closeEntry();
			zos.putNextEntry(new ZipEntry("bundle/unrelated.txt"));
			zos.write("ignore".getBytes(StandardCharsets.UTF_8));
			zos.closeEntry();
		}
		int imported = mgr.importOfflineBundle(new ByteArrayInputStream(bos.toByteArray()));
		assertEquals(1, imported);
		assertEquals(BuildToolComponent.STATUS_INSTALLED, mgr.statusOf(BuildToolsManager.find("zip4j")));
		mgr.removeComponent("zip4j");
	}

	@Test
	public void deviceCompat_reportsEnvironment() {
		Context ctx = ApplicationProvider.getApplicationContext();
		DeviceCompat.Report r = DeviceCompat.inspect(ctx);
		assertTrue(r.apiLevel >= 24);
		assertNotNull(r.primaryAbi);
		assertTrue(r.summaryLine().contains("API " + r.apiLevel));
	}

	@Test
	public void buildLog_parsesJavaKotlinCliAndAapt2Diagnostics() {
		String raw = ""
				+ "app/src/main/java/com/demo/MainActivity.java:14: error: ';' expected\n"
				+ "e: file:///tmp/proj/app/src/main/java/com/demo/Foo.kt:22:9 Unresolved reference: bar\n"
				+ "app/src/main/java/com/demo/MainActivity.kt:8:5: error: type mismatch: inferred type is Int but String was expected\n"
				+ "app/src/main/res/layout/activity_main.xml:5: AAPT: error: resource color/missing not found.\n";
		BuildLog.Result res = BuildLog.parse(raw);
		assertTrue(res.hasErrors());
		assertEquals(4, res.issues.size());
		assertEquals(14, res.issues.get(0).line);
		assertTrue(res.issues.get(1).file.endsWith("Foo.kt"));
		assertEquals(22, res.issues.get(1).line);
		assertTrue(res.issues.get(2).file.endsWith("MainActivity.kt"));
		assertEquals(8, res.issues.get(2).line);
		assertTrue(res.issues.get(3).file.endsWith("activity_main.xml"));
	}

	@Test
	public void templates_createKotlinAndMixedAndroidProjects() throws Exception {
		File ktDir = tmp.newFolder("MyKotlinApp");
		Templates.create(10, ktDir);
		assertEquals("app/src/main/java/com/example/mykotlinapp/MainActivity.kt", Templates.entry(10, ktDir));
		assertTrue(new File(ktDir, "app/src/main/java/com/example/mykotlinapp/MainActivity.kt").isFile());
		assertFalse(new File(ktDir, "app/src/main/java/com/example/mykotlinapp/MainActivity.java").isFile());
		assertTrue(Fs.read(new File(ktDir, "app/build.gradle")).contains("org.jetbrains.kotlin.android"));

		File mixDir = tmp.newFolder("MyMixedApp");
		Templates.create(11, mixDir);
		assertEquals("app/src/main/java/com/example/mymixedapp/MainActivity.kt", Templates.entry(11, mixDir));
		assertTrue(new File(mixDir, "app/src/main/java/com/example/mymixedapp/MainActivity.kt").isFile());
		assertTrue(new File(mixDir, "app/src/main/java/com/example/mymixedapp/GreetingHelper.java").isFile());
		assertTrue(Fs.read(new File(mixDir, "app/src/main/java/com/example/mymixedapp/MainActivity.kt")).contains("GreetingHelper.welcome"));
	}

	@Test
	public void pcPackage_detects16kAlignedElf64() {
		byte[] elf = new byte[128];
		elf[0] = 0x7f; elf[1] = 'E'; elf[2] = 'L'; elf[3] = 'F';
		elf[4] = 2; // ELF64
		elf[5] = 1; // little-endian
		// e_phoff = 64
		elf[32] = 64;
		// e_phentsize = 56
		elf[54] = 56;
		// e_phnum = 1
		elf[56] = 1;
		// Program header at 64: p_type = PT_LOAD (1)
		elf[64] = 1;
		// p_align at +48 = 16384 (0x4000)
		elf[64 + 49] = 0x40;
		assertTrue(PcPackage.is16kAligned(elf));

		// Drop alignment to 4096 (0x1000)
		elf[64 + 49] = 0x10;
		assertFalse(PcPackage.is16kAligned(elf));
	}

	@Test
	public void diag_suggestsAndAppliesJsonAndJavaQuickFixes() {
		String badJson = "{\n  \"a\": 1,\n}";
		ArrayList<Diag.Issue> jsonIssues = Diag.check(badJson, Lang.JSON);
		assertFalse(jsonIssues.isEmpty());
		Diag.Issue comma = jsonIssues.get(0);
		assertNotNull(comma.fixLabel);
		String fixedJson = Diag.applyFix(badJson, comma);
		assertFalse(fixedJson.contains(",\n}"));

		String badJava = "class A {\n  int f(String s) {\n    return 1\n  }\n}";
		ArrayList<Diag.Issue> javaIssues = Diag.check(badJava, Lang.JAVA);
		assertFalse(javaIssues.isEmpty());
		boolean sawSemicolonHint = false;
		for (Diag.Issue i : javaIssues) {
			if (i.msg.toLowerCase().contains("semicolon") && i.fixLabel != null) {
				String fixed = Diag.applyFix(badJava, i);
				assertTrue(fixed.contains("return 1;"));
				sawSemicolonHint = true;
			}
		}
		assertTrue("Expected missing semicolon quick fix", sawSemicolonHint);
	}

	@Test
	public void localGit_fullCommitDiffBranchAndRevertLifecycle() throws Exception {
		File proj = tmp.newFolder("GitSample");
		File mainFile = new File(proj, "Main.java");
		Fs.write(mainFile, "class Main { int a = 1; }\n");

		String initId = LocalGit.init(proj, "Initial");
		assertNotNull(initId);
		assertTrue(LocalGit.isRepo(proj));
		assertTrue(LocalGit.status(proj).isEmpty());

		Fs.write(mainFile, "class Main { int a = 2; }\n");
		List<LocalGit.Change> changes = LocalGit.status(proj);
		assertEquals(1, changes.size());
		assertFalse(LocalGit.diffWorking(proj, "Main.java").isEmpty());

		String c2 = LocalGit.commit(proj, "Bump a");
		assertNotNull(c2);
		assertTrue(LocalGit.status(proj).isEmpty());

		LocalGit.createBranch(proj, "feature", true);
		assertEquals("feature", LocalGit.currentBranch(proj));
		Fs.write(mainFile, "class Main { int a = 99; }\n");
		assertTrue(LocalGit.restoreFile(proj, "Main.java"));
		assertEquals("class Main { int a = 2; }\n", Fs.read(mainFile));

		LocalGit.switchBranch(proj, "main");
		assertEquals("main", LocalGit.currentBranch(proj));
	}
}
