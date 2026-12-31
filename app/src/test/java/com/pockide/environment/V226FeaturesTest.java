package com.pockide.environment;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class V226FeaturesTest {

	@Test
	public void composePreview_parsesTreeRendersViewAndAppliesEdit() {
		Context ctx = RuntimeEnvironment.getApplication();
		String kt = "package com.demo\n\n"
				+ "@Composable\n"
				+ "fun ProfileCard() {\n"
				+ "    Column(modifier = Modifier.padding(16.dp).fillMaxWidth()) {\n"
				+ "        Text(text = \"Pocket Studio\", fontSize = 20.sp)\n"
				+ "        Button(onClick = { }) {\n"
				+ "            Text(\"Save\")\n"
				+ "        }\n"
				+ "    }\n"
				+ "}\n";

		ArrayList<ComposePreviewUi.CompFunc> funcs = ComposePreviewUi.parseFunctions(kt);
		assertEquals(1, funcs.size());
		assertEquals("ProfileCard", funcs.get(0).name);
		ComposePreviewUi.CompNode col = funcs.get(0).root;
		assertNotNull(col);
		assertEquals("Column", col.kind);
		assertEquals(16, col.paddingDp);
		assertTrue(col.fillWidth);
		assertEquals(2, col.children.size());

		ComposePreviewUi.CompNode txt = col.children.get(0);
		assertEquals("Text", txt.kind);
		assertEquals("Pocket Studio", txt.text);
		assertEquals(20, txt.fontSp);

		View rendered = ComposePreviewUi.renderNode(ctx, col, 1f, 0xFF111827, 0xFFFFFFFF, 0xFF4F46E5, 0xFF6366F1, txt, null);
		assertTrue(rendered instanceof ViewGroup);

		String updated = ComposePreviewUi.applyEdit(kt, txt, "Updated Title", 12, 24, true);
		assertTrue(updated.contains("text = \"Updated Title\""));
		assertTrue(updated.contains("fontSize = 24.sp"));
		assertTrue(updated.contains(".padding(12.dp)"));
	}

	@Test
	public void stringsEditor_loadsLocalesCountsMissingAndEscapesXml() throws Exception {
		File tmp = Files.createTempDirectory("v226-strings").toFile();
		try {
			File res = new File(tmp, "app/src/main/res");
			new File(res, "values").mkdirs();
			new File(res, "values-es").mkdirs();

			Fs.write(new File(res, "values/strings.xml"),
					"<resources>\n"
							+ "    <string name=\"app_name\" translatable=\"false\">Pocket</string>\n"
							+ "    <string name=\"welcome\">Welcome &amp; Code</string>\n"
							+ "    <string name=\"save\">Save</string>\n"
							+ "</resources>");
			Fs.write(new File(res, "values-es/strings.xml"),
					"<resources>\n"
							+ "    <string name=\"welcome\">Bienvenido</string>\n"
							+ "</resources>");

			ArrayList<StringsEditorUi.LocaleStore> stores = StringsEditorUi.loadAll(res);
			assertEquals(2, stores.size());
			StringsEditorUi.LocaleStore def = stores.get(0);
			StringsEditorUi.LocaleStore es = stores.get(1);
			assertEquals("es", es.qualifier);
			assertEquals("Welcome & Code", def.entries.get("welcome"));
			// app_name is translatable=false, so only "save" is missing in Spanish
			assertEquals(1, StringsEditorUi.countMissing(def, es));

			es.entries.put("save", "Guardar 'Todo' & <Más>");
			String xml = StringsEditorUi.serializeStringsXml(es);
			assertTrue(xml.contains("&amp;"));
			assertTrue(xml.contains("&lt;Más&gt;"));
			assertTrue(xml.contains("\\'Todo\\'"));
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void gradleBrowser_replacesDependencyVersionAndFindsPresets() {
		String gradle = "dependencies {\n"
				+ "    implementation(\"com.squareup.okhttp3:okhttp:4.11.0\")\n"
				+ "}\n";
		String updated = MavenLibs.replaceVersion(gradle, "com.squareup.okhttp3", "okhttp", "4.12.0");
		assertNotNull(updated);
		assertTrue(updated.contains("com.squareup.okhttp3:okhttp:4.12.0"));
		boolean hasTestingPreset = false;
		for (MavenLibs.Preset p : MavenLibs.PRESETS) {
			if ("Testing".equals(p.category) && "junit".equals(p.group)) hasTestingPreset = true;
		}
		assertTrue(hasTestingPreset);
	}

	@Test
	public void diffViewer_computesSplitRowsHunksAndUnifiedText() {
		String left = "alpha\nbeta\ngamma\ndelta";
		String right = "alpha\nbeta_updated\ngamma\nepsilon\ndelta";
		DiffViewerUi.DiffSummary sum = DiffViewerUi.diff(left, right);
		assertEquals(2, sum.added);
		assertEquals(1, sum.removed);
		assertEquals(2, sum.hunkStarts.size());
		String patch = DiffViewerUi.toUnifiedText("a.kt", "b.kt", sum);
		assertTrue(patch.contains("--- a.kt"));
		assertTrue(patch.contains("+++ b.kt"));
		assertTrue(patch.contains("- beta"));
		assertTrue(patch.contains("+ beta_updated"));
		assertTrue(patch.contains("+ epsilon"));
	}

	@Test
	public void regexReplacePreviewAndCleanZipSkipGitAndApk() throws Exception {
		Pattern p = Fs.pattern("user_(\\w+)", true, true, false);
		String after = Fs.previewReplacement("val x = user_name", p, "member_$1", true);
		assertEquals("val x = member_name", after);

		assertTrue(Fs.shouldSkipForZip(".git/HEAD"));
		assertTrue(Fs.shouldSkipForZip("APK/app-debug.apk"));
		assertTrue(Fs.shouldSkipForZip("app/build/outputs/apk/app.apk"));
		assertFalse(Fs.shouldSkipForZip("app/src/main/MainActivity.kt"));

		File tmp = Files.createTempDirectory("v226-zipsum").toFile();
		try {
			new File(tmp, ".git").mkdirs();
			new File(tmp, "src").mkdirs();
			Fs.write(new File(tmp, ".git/config"), "git-bloat");
			Fs.write(new File(tmp, "src/Main.java"), "class Main {}");
			Fs.ZipSummary sum = Fs.zipSummary(tmp);
			assertEquals(1, sum.includedFiles);
			assertEquals(1, sum.skippedFiles);
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void releaseConfig_generatesValidPkcs12KeystoreAndFingerprints() throws Exception {
		Context ctx = RuntimeEnvironment.getApplication();
		ReleaseConfig.clearSessionPasswords();
		char[] pass = "secret123".toCharArray();
		File ks = ReleaseConfig.generatePkcs12Keystore(
				ctx, "test_gen.p12", "uploadkey", pass, pass, "Julian", "Pocket Studio", "US", 25);
		assertTrue(ks.isFile());
		assertTrue(ks.length() > 500);

		ReleaseConfig cfg = ReleaseConfig.load(ctx);
		cfg.keystorePath = ks.getAbsolutePath();
		cfg.alias = "uploadkey";
		cfg.releaseMode = true;
		ReleaseConfig.setSessionPasswords("secret123", "secret123");
		cfg.save(ctx);

		ReleaseConfig.LoadedSigner signer = cfg.loadSigner();
		assertEquals("uploadkey", signer.alias);
		assertNotNull(signer.key);
		assertEquals(1, signer.certs.size());
		assertTrue(signer.certs.get(0).getSubjectX500Principal().getName().contains("CN=Julian"));

		String fps = cfg.certificateFingerprints();
		assertTrue(fps.contains("SHA-1:"));
		assertTrue(fps.contains("SHA-256:"));

		ReleaseConfig.removeKeystore(ctx);
	}

	@Test
	public void unitTestRunner_discoversTestsAndWritesJunitShim() throws Exception {
		File tmp = Files.createTempDirectory("v226-utest").toFile();
		try {
			File testDir = new File(tmp, "app/src/test/java/com/demo");
			testDir.mkdirs();
			File tf = new File(testDir, "MathTest.java");
			Fs.write(tf, "package com.demo;\nimport org.junit.Test;\npublic class MathTest {\n  @Test public void adds() {}\n}\n");

			List<File> found = UnitTestRunnerUi.discoverTestFiles(tmp, null);
			assertEquals(1, found.size());
			List<String> fqns = UnitTestRunnerUi.extractTestClassFqns(found);
			assertEquals(1, fqns.size());
			assertEquals("com.demo.MathTest", fqns.get(0));

			File shim = new File(tmp, "shim");
			UnitTestRunnerUi.writeJunitShim(shim);
			assertTrue(new File(shim, "org/junit/Test.java").isFile());
			assertTrue(new File(shim, "org/junit/Assert.java").isFile());
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void buildProfiler_computesStepPercentagesHintAndPersistsHistory() {
		Context ctx = RuntimeEnvironment.getApplication();
		GitHubBuild.Task t1 = new GitHubBuild.Task("Compile Kotlin");
		t1.status = GitHubBuild.OK;
		t1.t0 = 1000L;
		t1.t1 = 2600L; // 1600ms (80%)
		GitHubBuild.Task t2 = new GitHubBuild.Task("Package APK");
		t2.status = GitHubBuild.OK;
		t2.t0 = 2600L;
		t2.t1 = 3000L; // 400ms (20%)

		BuildProfilerUi.BuildProfile bp = BuildProfilerUi.analyze(Arrays.asList(t1, t2), 3000L, true, "DemoApp");
		assertEquals(2000L, bp.totalMs);
		assertEquals(2, bp.steps.size());
		assertEquals(80, bp.steps.get(0).pct);
		assertEquals(20, bp.steps.get(1).pct);
		assertEquals("Compile Kotlin", bp.slowestStep().name);
		assertTrue(BuildProfilerUi.bottleneckHint(bp.slowestStep()).contains("Kotlin"));

		BuildProfilerUi.record(ctx, bp);
		ArrayList<BuildProfilerUi.BuildProfile> hist = BuildProfilerUi.loadHistory(ctx);
		assertFalse(hist.isEmpty());
		assertEquals("DemoApp", hist.get(0).label);
	}

	@Test
	public void prefs_persistsShowMinimapFlag() {
		Context ctx = RuntimeEnvironment.getApplication();
		VPrefs p = new VPrefs(ctx);
		assertTrue(p.showMinimap);
		p.showMinimap = false;
		p.save();
		assertFalse(new VPrefs(ctx).showMinimap);
		p.resetDefaults();
		assertTrue(new VPrefs(ctx).showMinimap);
	}

	private static void deleteTree(File f) {
		if (f == null || !f.exists()) return;
		File[] kids = f.listFiles();
		if (kids != null) for (File k : kids) deleteTree(k);
		f.delete();
	}
}
