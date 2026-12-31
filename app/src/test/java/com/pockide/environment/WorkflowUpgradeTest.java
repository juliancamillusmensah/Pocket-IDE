package com.pockide.environment;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class WorkflowUpgradeTest {

	@Test
	public void normalizeRepo_parsesSlugsUrlsAndRejectsInvalid() {
		assertEquals("octocat/hello-world", GitHubSync.normalizeRepo("octocat/hello-world"));
		assertEquals("octocat/hello-world", GitHubSync.normalizeRepo("https://github.com/octocat/hello-world"));
		assertEquals("octocat/hello-world", GitHubSync.normalizeRepo("https://github.com/octocat/hello-world.git"));
		assertEquals("octocat/hello-world", GitHubSync.normalizeRepo("https://github.com/octocat/hello-world/tree/main"));
		assertEquals("octocat/hello-world", GitHubSync.normalizeRepo("git@github.com:octocat/hello-world.git"));

		try {
			GitHubSync.normalizeRepo("https://gitlab.com/user/repo");
			fail("Expected non-github URL to throw");
		} catch (IllegalArgumentException expected) {
			assertTrue(expected.getMessage().contains("github.com"));
		}
	}

	@Test
	public void gitBlobSha1_matchesStandardGitHashObject() throws Exception {
		// Standard `printf 'hello\n' | git hash-object --stdin` == ce013625030ba8dba906f756967f9e9ca394464a
		assertEquals("ce013625030ba8dba906f756967f9e9ca394464a",
				GitHubSync.gitBlobSha1("hello\n".getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	public void unpackGitHubZip_stripsPrefixAndBlocksZipSlip() throws Exception {
		File tmp = Files.createTempDirectory("ps-zip-test").toFile();
		try {
			File zip = new File(tmp, "repo.zip");
			ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip));
			zos.putNextEntry(new ZipEntry("owner-app-abc1234/README.md"));
			zos.write("# Hello\n".getBytes(StandardCharsets.UTF_8));
			zos.closeEntry();
			zos.putNextEntry(new ZipEntry("owner-app-abc1234/src/Main.kt"));
			zos.write("fun main() {}\n".getBytes(StandardCharsets.UTF_8));
			zos.closeEntry();
			zos.close();

			File dst = new File(tmp, "extracted");
			GitHubSync.unpackGitHubZip(zip, dst);
			assertTrue(new File(dst, "README.md").isFile());
			assertTrue(new File(dst, "src/Main.kt").isFile());
			assertEquals("# Hello\n", Fs.read(new File(dst, "README.md")));

			File badZip = new File(tmp, "evil.zip");
			ZipOutputStream bzos = new ZipOutputStream(new FileOutputStream(badZip));
			bzos.putNextEntry(new ZipEntry("owner-app-abc1234/../../evil.txt"));
			bzos.write("bad".getBytes(StandardCharsets.UTF_8));
			bzos.closeEntry();
			bzos.close();
			try {
				GitHubSync.unpackGitHubZip(badZip, new File(tmp, "evil-out"));
				fail("Expected ZipSlip guard to reject traversal");
			} catch (IOException expected) {
				assertTrue(expected.getMessage().contains("Blocked unsafe"));
			}
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void syncPlan_detectsIncomingOutgoingAndConflictsAndAppliesPullResolution() throws Exception {
		File proj = Files.createTempDirectory("ps-sync-test").toFile();
		try {
			Fs.write(new File(proj, "same.txt"), "same");
			Fs.write(new File(proj, "outgoing.txt"), "local-edit");
			Fs.write(new File(proj, "incoming.txt"), "base-v1");
			Fs.write(new File(proj, "conflict_keep.txt"), "local-mine");
			Fs.write(new File(proj, "conflict_take.txt"), "local-old");

			Map<String, String> base = new HashMap<String, String>();
			base.put("same.txt", "h_same");
			base.put("outgoing.txt", "h_out_base");
			base.put("incoming.txt", "h_in_base");
			base.put("conflict_keep.txt", "h_ck_base");
			base.put("conflict_take.txt", "h_ct_base");

			Map<String, String> local = new HashMap<String, String>();
			local.put("same.txt", "h_same");
			local.put("outgoing.txt", "h_out_local");
			local.put("incoming.txt", "h_in_base");
			local.put("conflict_keep.txt", "h_ck_local");
			local.put("conflict_take.txt", "h_ct_local");
			local.put("local_new.txt", "h_new_local");

			Map<String, String> remote = new HashMap<String, String>();
			remote.put("same.txt", "h_same");
			remote.put("outgoing.txt", "h_out_base");
			remote.put("incoming.txt", "h_in_remote");
			remote.put("conflict_keep.txt", "h_ck_remote");
			remote.put("conflict_take.txt", "h_ct_remote");
			remote.put("remote_new.txt", "h_new_remote");

			GitHubSync.SyncPlan plan = GitHubSync.computePlan(
					"user/app", "main", "commit123456", "tree123456", base, local, remote);

			assertEquals(2, plan.conflictCount());
			assertEquals(2, plan.unresolvedConflictCount());
			assertEquals(2, plan.incomingCount()); // incoming.txt + remote_new.txt
			assertEquals(2, plan.outgoingCount()); // outgoing.txt + local_new.txt

			Map<String, GitHubSync.SyncItem> byPath = new HashMap<String, GitHubSync.SyncItem>();
			for (GitHubSync.SyncItem it : plan.items) byPath.put(it.relPath, it);

			assertEquals(GitHubSync.Kind.INCOMING_MOD, byPath.get("incoming.txt").kind);
			assertEquals(GitHubSync.Kind.INCOMING_ADD, byPath.get("remote_new.txt").kind);
			assertEquals(GitHubSync.Kind.OUTGOING_MOD, byPath.get("outgoing.txt").kind);
			assertEquals(GitHubSync.Kind.OUTGOING_ADD, byPath.get("local_new.txt").kind);
			assertEquals(GitHubSync.Kind.CONFLICT, byPath.get("conflict_keep.txt").kind);
			assertEquals(GitHubSync.Kind.CONFLICT, byPath.get("conflict_take.txt").kind);

			// Provide remote text previews and resolve conflicts
			byPath.get("incoming.txt").remoteText = "remote-v2";
			byPath.get("remote_new.txt").remoteText = "hello-remote";
			byPath.get("conflict_keep.txt").remoteText = "remote-theirs";
			byPath.get("conflict_keep.txt").resolution = GitHubSync.Resolution.KEEP_LOCAL;
			byPath.get("conflict_take.txt").remoteText = "remote-winner";
			byPath.get("conflict_take.txt").resolution = GitHubSync.Resolution.TAKE_REMOTE;

			assertEquals(0, plan.unresolvedConflictCount());
			assertEquals(3, plan.outgoingCount()); // outgoing.txt + local_new.txt + conflict_keep.txt (KEEP_LOCAL)

			int pulled = GitHubSync.applyPull(proj, "", plan, null);
			assertEquals(3, pulled); // incoming.txt, remote_new.txt, conflict_take.txt
			assertEquals("remote-v2", Fs.read(new File(proj, "incoming.txt")));
			assertEquals("hello-remote", Fs.read(new File(proj, "remote_new.txt")));
			assertEquals("remote-winner", Fs.read(new File(proj, "conflict_take.txt")));
			assertEquals("local-mine", Fs.read(new File(proj, "conflict_keep.txt")));
		} finally {
			deleteTree(proj);
		}
	}

	@Test
	public void complete_scansProjectSymbolsAndAutoImportsJavaAndKotlin() throws Exception {
		File proj = Files.createTempDirectory("ps-sym-test").toFile();
		try {
			File pkgDir = new File(proj, "app/src/main/java/com/demo/app");
			pkgDir.mkdirs();
			Fs.write(new File(pkgDir, "NoteRepository.kt"),
					"package com.demo.app\n\nclass NoteRepository {\n    fun fetchNotes(): List<String> = emptyList()\n}\n");

			ArrayList<Complete.Item> syms = Complete.scanProjectSymbols(proj);
			boolean foundClass = false, foundFun = false;
			for (Complete.Item it : syms) {
				if ("NoteRepository".equals(it.label) && it.kind == Complete.CLASS) {
					assertEquals("com.demo.app.NoteRepository", it.importFqn);
					foundClass = true;
				}
				if (it.label.startsWith("fetchNotes") && it.kind == Complete.SYMBOL) {
					foundFun = true;
				}
			}
			assertTrue(foundClass);
			assertTrue(foundFun);

			// Suggest both project symbols & standard Material 3 auto-import classes
			ArrayList<Complete.Item> matSug = Complete.suggest(Lang.KOTLIN, "Recycler", Collections.<String>emptyList(), syms, 10);
			boolean hasRv = false;
			for (Complete.Item it : matSug) {
				if ("RecyclerView".equals(it.label) && "androidx.recyclerview.widget.RecyclerView".equals(it.importFqn)) {
					hasRv = true;
				}
			}
			assertTrue(hasRv);

			// Java auto-import adds semicolon after last import
			String javaSrc = "package com.demo.ui;\n\nimport android.os.Bundle;\n\npublic class MainActivity {}\n";
			Complete.ImportResult jr = Complete.applyAutoImport(javaSrc, Lang.JAVA, "androidx.recyclerview.widget.RecyclerView");
			assertTrue(jr.added);
			assertTrue(jr.text.contains("import android.os.Bundle;\nimport androidx.recyclerview.widget.RecyclerView;"));

			// Duplicate import is skipped
			Complete.ImportResult jrDup = Complete.applyAutoImport(jr.text, Lang.JAVA, "androidx.recyclerview.widget.RecyclerView");
			assertFalse(jrDup.added);

			// Kotlin auto-import has no semicolon and inserts after package when no imports exist
			String ktSrc = "package com.demo.ui\n\nclass HomeFragment {\n}\n";
			Complete.ImportResult kr = Complete.applyAutoImport(ktSrc, Lang.KOTLIN, "com.demo.app.NoteRepository");
			assertTrue(kr.added);
			assertTrue(kr.text.contains("package com.demo.ui\n\nimport com.demo.app.NoteRepository\n\nclass HomeFragment"));
			assertFalse(kr.text.contains("NoteRepository;"));

			// Same-package import is skipped
			Complete.ImportResult samePkg = Complete.applyAutoImport("package com.demo.app\n\nclass Other {}\n",
					Lang.KOTLIN, "com.demo.app.NoteRepository");
			assertFalse(samePkg.added);
		} finally {
			deleteTree(proj);
		}
	}

	@Test
	public void agentEditPreviewAndLogcatAiPromptFormattingWorkCleanly() {
		String full = "line1\nline2\nline3\nint x = 1;\nline5\nline6\nline7\n";
		int idx = full.indexOf("int x = 1;");
		String[] pair = Agent.editPreviewPair(full, idx, "int x = 1;", "int x = 42;");
		List<LocalGit.DiffLine> diff = LocalGit.unifiedDiff("Main.java", pair[0], pair[1]);
		boolean hasDel = false, hasAdd = false;
		for (LocalGit.DiffLine dl : diff) {
			if (dl.kind == '-' && dl.text.contains("int x = 1;")) hasDel = true;
			if (dl.kind == '+' && dl.text.contains("int x = 42;")) hasAdd = true;
		}
		assertTrue(hasDel && hasAdd);

		List<ConsoleLog.Entry> entries = Arrays.asList(
				new ConsoleLog.Entry("12:00:01", 'I', "System", "Booting"),
				new ConsoleLog.Entry("12:00:02", 'E', "AndroidRuntime", "NullPointerException in MainActivity.kt:42")
		);
		String prompt = ConsoleSheetUi.formatAiPrompt(entries, "Logcat", 'A', "");
		assertNotNull(prompt);
		assertTrue(prompt.contains("NullPointerException"));
		assertFalse(prompt.contains("Booting")); // prioritizes Error/Warn when errors exist
	}

	@Test
	public void projectTemplates_createComposeBasicViewsAndExposeConsistentMetadata() throws Exception {
		int[] order = Templates.displayOrder();
		assertEquals(Templates.NAMES.length, order.length);
		assertEquals(Templates.NAMES.length, Templates.DESC.length);
		boolean[] seen = new boolean[Templates.NAMES.length];
		for (int idx : order) {
			assertTrue(idx >= 0 && idx < Templates.NAMES.length);
			assertFalse("Duplicate index in displayOrder: " + idx, seen[idx]);
			seen[idx] = true;
			assertFalse(Templates.badgeOf(idx).isEmpty());
			assertFalse(Templates.highlightsOf(idx).isEmpty());
		}
		assertEquals("Basic Views (Java)", Templates.NAMES[Templates.DEFAULT_ANDROID]);
		assertEquals("Jetpack Compose", Templates.NAMES[12]);
		assertEquals("Basic Views (Kotlin)", Templates.NAMES[13]);
		assertEquals(Templates.CAT_ANDROID, Templates.categoryOf(12));
		assertEquals(Templates.CAT_ANDROID, Templates.categoryOf(13));
		assertEquals(Templates.CAT_WEB, Templates.categoryOf(0));
		assertEquals(Templates.CAT_CODE, Templates.categoryOf(2));

		File tmp = Files.createTempDirectory("ps-tmpl-test").toFile();
		try {
			File composeDir = new File(tmp, "ComposeStarter");
			Templates.create(12, composeDir);
			assertEquals("app/src/main/java/com/example/composestarter/MainActivity.kt",
					Templates.entry(12, composeDir));
			File composeMain = new File(composeDir, "app/src/main/java/com/example/composestarter/MainActivity.kt");
			File composeTheme = new File(composeDir, "app/src/main/java/com/example/composestarter/ui/theme/Theme.kt");
			assertTrue(composeMain.isFile());
			assertTrue(composeTheme.isFile());
			assertFalse(new File(composeDir, "app/src/main/java/com/example/composestarter/MainActivity.java").isFile());
			assertFalse(new File(composeDir, "app/src/main/res/layout/activity_main.xml").isFile());
			assertTrue(Fs.read(composeMain).contains("@Composable"));
			assertTrue(Fs.read(new File(composeDir, "app/build.gradle")).contains("compose true"));
			assertTrue(Fs.read(new File(composeDir, "build.gradle")).contains("org.jetbrains.kotlin.plugin.compose"));

			File viewsKtDir = new File(tmp, "BasicViewsKt");
			Templates.create(13, viewsKtDir);
			assertEquals("app/src/main/java/com/example/basicviewskt/MainActivity.kt",
					Templates.entry(13, viewsKtDir));
			File viewsMain = new File(viewsKtDir, "app/src/main/java/com/example/basicviewskt/MainActivity.kt");
			File viewsLayout = new File(viewsKtDir, "app/src/main/res/layout/activity_main.xml");
			assertTrue(viewsMain.isFile());
			assertTrue(viewsLayout.isFile());
			assertFalse(new File(viewsKtDir, "app/src/main/java/com/example/basicviewskt/MainActivity.java").isFile());
			assertTrue(Fs.read(viewsMain).contains("MaterialButton"));
			assertTrue(Fs.read(viewsLayout).contains("primary_button"));
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void mavenResolver_parsesVersionCatalogsBomsAndResolvesOfflineWithParentPom() throws Exception {
		File tmp = Files.createTempDirectory("ps-bom-test").toFile();
		try {
			File proj = new File(tmp, "proj");
			File work = new File(tmp, "work");
			Fs.write(new File(proj, "gradle/libs.versions.toml"),
					"[versions]\n"
							+ "demoBom = \"1.0.0\"\n"
							+ "extraVer = \"2.1.0\"\n\n"
							+ "[libraries]\n"
							+ "demo-bom = { group = \"com.demo\", name = \"demo-bom\", version.ref = \"demoBom\" }\n"
							+ "demo-ui = { module = \"com.demo:demo-ui\" }\n"
							+ "demo-extra = { group = \"com.demo\", name = \"demo-extra\", version.ref = \"extraVer\" }\n\n"
							+ "[bundles]\n"
							+ "demoStack = [\"demo-ui\", \"demo-extra\"]\n");
			Fs.write(new File(proj, "gradle.properties"), "myFlag=yes\n");
			Fs.write(new File(proj, "app/build.gradle.kts"),
					"val retrofitVer = \"2.11.0\"\n"
							+ "dependencies {\n"
							+ "    implementation(platform(libs.demo.bom))\n"
							+ "    implementation(libs.bundles.demoStack)\n"
							+ "    implementation(\"com.demo:demo-var:${retrofitVer}\")\n"
							+ "}\n");

			PcMavenResolver.VersionCatalog vc = PcMavenResolver.parseVersionCatalog(proj);
			assertEquals("1.0.0", vc.versions.get("demoBom"));
			assertEquals("com.demo:demo-bom:1.0.0", vc.libraries.get("demo.bom"));
			assertEquals("com.demo:demo-ui", vc.libraries.get("demo.ui"));
			assertNotNull(vc.bundles.get("demoStack"));

			PcMavenResolver.Roots roots = PcMavenResolver.findRoots(proj);
			assertTrue(roots.boms.contains("com.demo:demo-bom:1.0.0"));
			assertTrue(roots.versionlessGas.contains("com.demo:demo-ui"));
			assertTrue(roots.gavs.contains("com.demo:demo-extra:2.1.0"));
			assertTrue(roots.gavs.contains("com.demo:demo-var:2.11.0"));

			// Populate offline maven-cache for parent POM, BOM POM, managed versionless dep, and JARs
			File cache = new File(work, "maven-cache");
			writeCachedPom(cache, "com.demo", "demo-parent", "1.0.0",
					"<project><groupId>com.demo</groupId><artifactId>demo-parent</artifactId><version>1.0.0</version>"
							+ "<properties><managed.ver>3.4.5</managed.ver></properties></project>");
			writeCachedPom(cache, "com.demo", "demo-bom", "1.0.0",
					"<project><parent><groupId>com.demo</groupId><artifactId>demo-parent</artifactId><version>1.0.0</version></parent>"
							+ "<groupId>com.demo</groupId><artifactId>demo-bom</artifactId><version>1.0.0</version><packaging>pom</packaging>"
							+ "<dependencyManagement><dependencies>"
							+ "<dependency><groupId>com.demo</groupId><artifactId>demo-ui</artifactId><version>${managed.ver}</version></dependency>"
							+ "</dependencies></dependencyManagement></project>");
			writeCachedPomAndJar(cache, "com.demo", "demo-ui", "3.4.5");
			writeCachedPomAndJar(cache, "com.demo", "demo-extra", "2.1.0");
			writeCachedPomAndJar(cache, "com.demo", "demo-var", "2.11.0");

			PcProject p = new PcProject();
			p.workDir = work;
			int resolved = PcMavenResolver.resolve(proj, work, p, null);
			assertEquals(3, resolved);
			assertEquals(3, p.libraries.size());
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void composePipeline_detectsComposeGradleIncludesCompilerPluginArgAndComponent() throws Exception {
		assertTrue(PcLocalBuild.isComposeGradle("android { buildFeatures { compose true } }"));
		assertTrue(PcLocalBuild.isComposeGradle("plugins { id(\"org.jetbrains.kotlin.plugin.compose\") }"));
		assertFalse(PcLocalBuild.isComposeGradle("android { buildFeatures { viewBinding true } }"));

		BuildToolComponent comp = BuildToolsManager.find("kotlin-compose-compiler");
		assertNotNull(comp);
		assertTrue(comp.fileName.contains("compose-compiler"));
		assertFalse(comp.requiredForKotlin);

		PcProject p = new PcProject();
		p.packageName = "com.demo.compose";
		p.javaVersion = "17";
		File classes = new File("build/tmp-classes");
		File pluginJar = new File("/tmp/kotlin-compose-compiler-plugin-embeddable-2.0.21.jar");
		List<String> withPlugin = PcKotlinc.buildArgs(p, classes, "/android.jar",
				Collections.singletonList(new File("MainActivity.kt")), Collections.<File>emptyList(), pluginJar);
		assertTrue(withPlugin.contains("-Xplugin=" + pluginJar.getAbsolutePath()));
		assertTrue(withPlugin.contains("-no-stdlib"));

		List<String> withoutPlugin = PcKotlinc.buildArgs(p, classes, "/android.jar",
				Collections.singletonList(new File("MainActivity.kt")), Collections.<File>emptyList(), null);
		for (String a : withoutPlugin) {
			assertFalse(a.startsWith("-Xplugin="));
		}
	}

	@Test
	public void mavenLibs_parsesDeclaredInsertsPlatformAndRemovesCleanly() throws Exception {
		File tmp = Files.createTempDirectory("ps-deps-test").toFile();
		try {
			Fs.write(new File(tmp, "gradle/libs.versions.toml"),
					"[versions]\ncoil = \"2.7.0\"\n[libraries]\ncoil-compose = { module = \"io.coil-kt:coil-compose\", version.ref = \"coil\" }\n");
			File kts = new File(tmp, "app/build.gradle.kts");
			Fs.write(kts,
					"dependencies {\n"
							+ "    implementation(libs.coil.compose)\n"
							+ "    implementation(\"com.squareup.okhttp3:okhttp:4.12.0\")\n"
							+ "}\n");

			ArrayList<MavenLibs.DeclaredDep> declared = MavenLibs.parseDeclared(tmp);
			assertEquals(2, declared.size());
			assertEquals("io.coil-kt", declared.get(0).group);
			assertEquals("coil-compose", declared.get(0).artifact);
			assertEquals("2.7.0", declared.get(0).version);
			assertEquals("libs.coil.compose", declared.get(0).alias);
			assertEquals("com.squareup.okhttp3", declared.get(1).group);

			String bomLine = MavenLibs.line(kts, "androidx.compose:compose-bom:2024.12.01", true);
			assertEquals("implementation(platform(\"androidx.compose:compose-bom:2024.12.01\"))", bomLine);

			String inserted = MavenLibs.insert(Fs.read(kts),
					MavenLibs.line(kts, "com.google.code.gson:gson:2.11.0", false),
					"com.google.code.gson", "gson");
			assertNotNull(inserted);
			assertTrue(inserted.contains("implementation(\"com.google.code.gson:gson:2.11.0\")"));

			String removed = MavenLibs.remove(inserted, "io.coil-kt", "coil-compose", "libs.coil.compose");
			assertNotNull(removed);
			assertFalse(removed.contains("libs.coil.compose"));
			assertTrue(removed.contains("com.google.code.gson:gson:2.11.0"));
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void fileWizard_infersPackageResolvesNamesAndGeneratesComposeAndXmlContent() throws Exception {
		File tmp = Files.createTempDirectory("ps-wiz-test").toFile();
		try {
			File uiDir = new File(tmp, "app/src/main/java/com/example/shop/ui");
			uiDir.mkdirs();
			assertEquals("com.example.shop.ui", FileWizard.inferPackage(tmp, uiDir));
			assertEquals(FileWizard.KIND_XML_LAYOUT, FileWizard.defaultKindForDir("app/src/main/res/layout", tmp));
			assertEquals(FileWizard.KIND_XML_DRAWABLE, FileWizard.defaultKindForDir("app/src/main/res/drawable", tmp));

			assertEquals("ProfileScreen.kt", FileWizard.resolveFileName("ProfileScreen", FileWizard.KIND_KT_COMPOSE));
			assertEquals("fragment_home.xml", FileWizard.resolveFileName("Fragment_Home", FileWizard.KIND_XML_LAYOUT));

			String compose = FileWizard.generateContent(FileWizard.KIND_KT_COMPOSE, "ProfileScreen.kt", "com.example.shop.ui");
			assertTrue(compose.contains("package com.example.shop.ui"));
			assertTrue(compose.contains("@Composable"));
			assertTrue(compose.contains("fun ProfileScreen(modifier: Modifier = Modifier)"));
			assertTrue(compose.contains("@Preview(showBackground = true)"));

			String data = FileWizard.generateContent(FileWizard.KIND_KT_DATA, "CartItem.kt", "com.example.shop.ui");
			assertTrue(data.contains("data class CartItem("));

			String layout = FileWizard.generateContent(FileWizard.KIND_XML_LAYOUT, "fragment_home.xml", "");
			assertTrue(layout.contains("<LinearLayout"));
			assertTrue(layout.contains("android:id=\"@+id/title_text\""));

			String drawable = FileWizard.generateContent(FileWizard.KIND_XML_DRAWABLE, "bg_card.xml", "");
			assertTrue(drawable.contains("<shape"));
			assertTrue(drawable.contains("android:radius=\"16dp\""));
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void complete_findsDefinitionsAcrossKotlinXmlAndRenamesSymbolSafely() throws Exception {
		File tmp = Files.createTempDirectory("ps-nav-test").toFile();
		try {
			File pkg = new File(tmp, "app/src/main/java/com/example/nav");
			File resLayout = new File(tmp, "app/src/main/res/layout");
			pkg.mkdirs();
			resLayout.mkdirs();

			File repoFile = new File(pkg, "UserRepo.kt");
			Fs.write(repoFile,
					"package com.example.nav\n\nclass UserRepo {\n    fun loadProfile(): String = \"ok\"\n}\n");
			File actFile = new File(pkg, "MainActivity.kt");
			Fs.write(actFile,
					"package com.example.nav\n\nclass MainActivity {\n    val repo = UserRepo()\n    val userRepoHelper = 1\n    fun start() { val r = repo.loadProfile() }\n}\n");
			File xmlFile = new File(resLayout, "activity_main.xml");
			Fs.write(xmlFile,
					"<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\">\n"
							+ "    <TextView android:id=\"@+id/status_label\" android:layout_width=\"wrap_content\" android:layout_height=\"wrap_content\" />\n"
							+ "</LinearLayout>\n");

			ArrayList<Complete.DefTarget> classDefs = Complete.findDefinitions(tmp, "UserRepo", null);
			assertFalse(classDefs.isEmpty());
			assertEquals(repoFile.getAbsolutePath(), classDefs.get(0).file.getAbsolutePath());
			assertEquals(3, classDefs.get(0).line1);

			ArrayList<Complete.DefTarget> xmlIdDefs = Complete.findDefinitions(tmp, "status_label", null);
			assertFalse(xmlIdDefs.isEmpty());
			assertEquals("XML ID", xmlIdDefs.get(0).kind);
			assertEquals(2, xmlIdDefs.get(0).line1);

			ArrayList<Complete.DefTarget> layoutDefs = Complete.findDefinitions(tmp, "activity_main", null);
			assertFalse(layoutDefs.isEmpty());
			assertEquals("Layout XML", layoutDefs.get(0).kind);

			ArrayList<Complete.RefHit> refs = Complete.findReferences(tmp, "UserRepo", null);
			assertEquals(2, refs.size());

			assertFalse(Complete.isValidIdentifier("123bad"));
			assertTrue(Complete.isValidIdentifier("AccountRepo"));

			Complete.RenameSummary summary = Complete.renameSymbol(tmp, "UserRepo", "AccountRepo", null);
			assertEquals(2, summary.filesChanged);
			assertEquals(2, summary.occurrences);
			assertTrue(Fs.read(repoFile).contains("class AccountRepo"));
			String updatedAct = Fs.read(actFile);
			assertTrue(updatedAct.contains("val repo = AccountRepo()"));
			assertTrue(updatedAct.contains("val userRepoHelper = 1")); // word-boundary intact
		} finally {
			deleteTree(tmp);
		}
	}

	private static void writeCachedPom(File cache, String group, String artifact, String version, String xml) throws Exception {
		File dir = new File(cache, group + "/" + artifact + "/" + version);
		dir.mkdirs();
		Fs.write(new File(dir, artifact + "-" + version + ".pom"), xml);
	}

	private static void writeCachedPomAndJar(File cache, String group, String artifact, String version) throws Exception {
		writeCachedPom(cache, group, artifact, version,
				"<project><groupId>" + group + "</groupId><artifactId>" + artifact + "</artifactId><version>" + version + "</version></project>");
		File dir = new File(cache, group + "/" + artifact + "/" + version);
		File jar = new File(dir, artifact + "-" + version + ".jar");
		ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(jar));
		zos.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
		zos.write("Manifest-Version: 1.0\n".getBytes(StandardCharsets.UTF_8));
		zos.closeEntry();
		zos.close();
	}

	@Test
	public void kotlincFixes_addNoJdkDeduplicateShadedJarsMergeServicesAndParseJavaVersion() throws Exception {
		assertEquals("17", PcLocalBuild.parseJavaVersion("kotlinOptions { jvmTarget = \"17\" }"));
		assertEquals("11", PcLocalBuild.parseJavaVersion("compileOptions { sourceCompatibility = JavaVersion.VERSION_11 }"));
		assertEquals("1.8", PcLocalBuild.parseJavaVersion("android {}"));

		PcProject p = new PcProject();
		p.packageName = "";
		p.javaVersion = "17";
		List<String> args = PcKotlinc.buildArgs(p, new File("out"), "/android.jar",
				Collections.singletonList(new File("Main.kt")), Collections.<File>emptyList(), null);
		assertTrue(args.contains("-no-jdk"));
		assertTrue(args.contains("-no-stdlib"));
		assertTrue(args.contains("app_module"));
		assertTrue(args.contains("17"));

		File tmp = Files.createTempDirectory("ps-ktmerge-test").toFile();
		try {
			File jar1 = new File(tmp, "a.jar");
			ZipOutputStream z1 = new ZipOutputStream(new FileOutputStream(jar1));
			z1.putNextEntry(new ZipEntry("com/dup/Shared.class"));
			z1.write("ONE".getBytes(StandardCharsets.UTF_8));
			z1.closeEntry();
			z1.putNextEntry(new ZipEntry("META-INF/services/com.example.Plugin"));
			z1.write("com.example.AlphaPlugin\n".getBytes(StandardCharsets.UTF_8));
			z1.closeEntry();
			z1.putNextEntry(new ZipEntry("messages/Kotlinc.properties"));
			z1.write("ok=true\n".getBytes(StandardCharsets.UTF_8));
			z1.closeEntry();
			z1.close();

			File jar2 = new File(tmp, "b.jar");
			ZipOutputStream z2 = new ZipOutputStream(new FileOutputStream(jar2));
			z2.putNextEntry(new ZipEntry("com/dup/Shared.class"));
			z2.write("TWO".getBytes(StandardCharsets.UTF_8));
			z2.closeEntry();
			z2.putNextEntry(new ZipEntry("com/other/Unique.class"));
			z2.write("UNQ".getBytes(StandardCharsets.UTF_8));
			z2.closeEntry();
			z2.putNextEntry(new ZipEntry("META-INF/services/com.example.Plugin"));
			z2.write("com.example.BetaPlugin\n".getBytes(StandardCharsets.UTF_8));
			z2.closeEntry();
			z2.close();

			File merged = new File(tmp, "merged.jar");
			Map<String, byte[]> res = PcKotlinc.mergeCompilerJars(Arrays.asList(jar1, jar2), merged);
			assertTrue(merged.isFile() && merged.length() > 0);
			assertTrue(res.containsKey("messages/Kotlinc.properties"));
			String svc = new String(res.get("META-INF/services/com.example.Plugin"), StandardCharsets.UTF_8);
			assertTrue(svc.contains("com.example.AlphaPlugin"));
			assertTrue(svc.contains("com.example.BetaPlugin"));

			// Verify duplicate class entry only appears once in merged JAR
			int sharedCount = 0;
			int uniqueCount = 0;
			java.util.zip.ZipFile zf = new java.util.zip.ZipFile(merged);
			java.util.Enumeration<? extends ZipEntry> en = zf.entries();
			while (en.hasMoreElements()) {
				String n = en.nextElement().getName();
				if ("com/dup/Shared.class".equals(n)) sharedCount++;
				if ("com/other/Unique.class".equals(n)) uniqueCount++;
			}
			zf.close();
			assertEquals(1, sharedCount);
			assertEquals(1, uniqueCount);

			String s1 = PcKotlinc.computeCacheStamp(Arrays.asList(jar1, jar2), false);
			String s2 = PcKotlinc.computeCacheStamp(Arrays.asList(jar1, jar2), true);
			assertFalse(s1.equals(s2));
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void fsZipProject_skipsBuildCachesAndRoundTripsThroughUnzip() throws Exception {
		File tmp = Files.createTempDirectory("ps-zip-roundtrip").toFile();
		try {
			File src = new File(tmp, "MyDemo");
			Fs.write(new File(src, "app/build.gradle"), "plugins {}");
			Fs.write(new File(src, "app/src/main/java/Main.kt"), "fun main() {}");
			Fs.write(new File(src, "app/build/outputs/tmp.dex"), "cache");
			Fs.write(new File(src, ".gradle/lock"), "lock");
			Fs.write(new File(src, "localbuild/temp.jar"), "temp");

			File archive = new File(tmp, "MyDemo.zip");
			try (FileOutputStream fos = new FileOutputStream(archive)) {
				Fs.zipProject(src, fos);
			}
			assertTrue(archive.length() > 0);

			File dest = new File(tmp, "Imported");
			int count;
			try (java.io.FileInputStream fis = new java.io.FileInputStream(archive)) {
				count = Fs.unzip(fis, dest);
			}
			assertEquals(2, count);
			assertTrue(new File(dest, "app/build.gradle").isFile());
			assertTrue(new File(dest, "app/src/main/java/Main.kt").isFile());
			assertFalse(new File(dest, "app/build/outputs/tmp.dex").exists());
			assertFalse(new File(dest, ".gradle/lock").exists());
			assertFalse(new File(dest, "localbuild/temp.jar").exists());
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void pocketIde_newTemplatesCreateExpectedFilesAndMetadata() throws Exception {
		assertEquals("2.27", HomeUi.CHANGELOG[0][0]);
		assertEquals("Music Player", Templates.NAMES[14]);
		assertEquals("Calendar App", Templates.NAMES[15]);
		assertEquals("Notes App", Templates.NAMES[16]);
		assertEquals("Expression Compiler", Templates.NAMES[17]);
		assertEquals("Calculator App", Templates.NAMES[18]);

		File tmp = Files.createTempDirectory("pide-new-tmpl").toFile();
		try {
			File webDir = new File(tmp, "WebDemo");
			Templates.create(0, webDir);
			assertTrue(Fs.read(new File(webDir, "index.html")).contains("Hello, Pocket IDE!"));

			File musicDir = new File(tmp, "MusicApp");
			Templates.create(14, musicDir);
			assertTrue(new File(musicDir, "app/src/main/java/com/example/musicapp/Track.java").isFile());
			assertTrue(Fs.read(new File(musicDir, "app/src/main/res/layout/activity_main.xml")).contains("seek_bar"));

			File calDir = new File(tmp, "CalendarApp");
			Templates.create(15, calDir);
			assertTrue(Fs.read(new File(calDir, "app/src/main/java/com/example/calendarapp/MainActivity.java")).contains("addEventDialog"));

			File notesDir = new File(tmp, "NotesApp");
			Templates.create(16, notesDir);
			assertTrue(new File(notesDir, "app/src/main/java/com/example/notesapp/NoteStore.java").isFile());

			File compDir = new File(tmp, "ExprCompiler");
			Templates.create(17, compDir);
			assertTrue(new File(compDir, "app/src/main/java/com/example/exprcompiler/Lexer.java").isFile());
			assertTrue(new File(compDir, "app/src/main/java/com/example/exprcompiler/MiniCompiler.java").isFile());

			File calcDir = new File(tmp, "CalcApp");
			Templates.create(18, calcDir);
			assertTrue(Fs.read(new File(calcDir, "app/src/main/java/com/example/calcapp/MainActivity.java")).contains("parseExpr"));
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void learnCatalog_containsEightTracksWithCompleteLessons() {
		assertEquals(8, LearnCatalog.TRACKS.length);
		assertEquals(32, LearnCatalog.totalLessons());
		String[] expected = {"kotlin", "java", "html", "css", "js", "python", "compose", "android"};
		for (String id : expected) {
			LearnCatalog.Track tr = LearnCatalog.findTrack(id);
			assertEquals(id, tr.id);
			assertTrue(tr.lessons.length >= 4);
			for (LearnCatalog.Lesson l : tr.lessons) {
				assertFalse(l.id.isEmpty());
				assertFalse(l.title.isEmpty());
				assertFalse(l.filename.isEmpty());
				assertFalse(l.code.trim().isEmpty());
				LearnExtras.Quiz q = LearnExtras.quizFor(l);
				assertNotNull(q);
				assertTrue(q.correctIdx >= 0 && q.correctIdx < q.options.length);
				LearnExtras.Challenge ch = LearnExtras.challengeFor(l);
				assertNotNull(ch);
				assertTrue(ch.requiredTokens.length > 0);
			}
		}
		assertTrue(LearnExtras.WALKTHROUGHS.length >= 4);
		for (LearnExtras.Walkthrough wt : LearnExtras.WALKTHROUGHS) {
			assertTrue(wt.templateIndex >= 0 && wt.templateIndex < Templates.NAMES.length);
			assertTrue(wt.steps.length >= 3);
		}
	}

	@Test
	public void complete_supportsMemberAccessXmlSnippetsAndFuzzyClassMatching() {
		ArrayList<Complete.Item> consoleMems = Complete.suggestMembers(Lang.JS, "console", "l", 10);
		assertFalse(consoleMems.isEmpty());
		assertEquals("log()", consoleMems.get(0).label);
		assertEquals(Complete.MEMBER, consoleMems.get(0).kind);

		ArrayList<Complete.Item> docMems = Complete.suggestMembers(Lang.JS, "document", "get", 10);
		assertFalse(docMems.isEmpty());
		assertEquals("getElementById()", docMems.get(0).label);

		ArrayList<Complete.Item> logMems = Complete.suggestMembers(Lang.JAVA, "Log", "", 10);
		assertTrue(logMems.size() >= 4);

		ArrayList<Complete.Item> xmlSnips = Complete.suggest(Lang.XML, "Text", Collections.<String>emptyList(), 10);
		boolean hasTextView = false;
		for (Complete.Item it : xmlSnips) if ("TextView".equals(it.label) && it.kind == Complete.SNIPPET) hasTextView = true;
		assertTrue(hasTextView);

		// Fuzzy substring fallback finds RecyclerView when typing "cycler"
		ArrayList<Complete.Item> fuzzy = Complete.suggest(Lang.KOTLIN, "cycler", Collections.<String>emptyList(), 10);
		boolean hasRv = false;
		for (Complete.Item it : fuzzy) if ("RecyclerView".equals(it.label)) hasRv = true;
		assertTrue(hasRv);
	}

	@Test
	public void snippetStore_roundTripsJsonAndPrioritizesCustomSnippetsInAutocomplete() {
		List<SnippetStore.UserSnippet> list = Arrays.asList(
				new SnippetStore.UserSnippet("s1", "kotlin", "logi", "Quick info log", "Log.i(\"TAG\", \"$0\")"),
				new SnippetStore.UserSnippet("s2", "all", "hdr", "File banner", "// Pocket IDE")
		);
		String json = SnippetStore.toJson(list);
		List<SnippetStore.UserSnippet> parsed = SnippetStore.parseJson(json);
		assertEquals(2, parsed.size());
		assertEquals("logi", parsed.get(0).trigger);
		assertEquals("kotlin", parsed.get(0).lang);

		try {
			SnippetStore.setForTest(parsed);
			ArrayList<Complete.Item> ktSug = Complete.suggest(Lang.KOTLIN, "log", Collections.<String>emptyList(), 10);
			assertFalse(ktSug.isEmpty());
			assertEquals("logi", ktSug.get(0).label);
			assertEquals(Complete.SNIPPET, ktSug.get(0).kind);
		} finally {
			SnippetStore.setForTest(null);
		}
	}

	@Test
	public void complete_paramHintMatchesCommonApisAcrossLanguages() {
		Complete.ParamHint jHint = Complete.hintFor(Lang.JAVA, "Log.d(\"TAG\", ", 13);
		assertNotNull(jHint);
		assertTrue(jHint.signature.contains("Log.d"));

		Complete.ParamHint jsHint = Complete.hintFor(Lang.JS, "console.log(", 12);
		assertNotNull(jsHint);
		assertTrue(jsHint.signature.contains("console.log"));

		Complete.ParamHint ktHint = Complete.hintFor(Lang.KOTLIN, "Text(\"Hi\"", 9);
		assertNotNull(ktHint);
		assertTrue(ktHint.signature.contains("Text("));

		Complete.ParamHint pyHint = Complete.hintFor(Lang.PY, "for i in range(0, ", 18);
		assertNotNull(pyHint);
		assertTrue(pyHint.signature.contains("range("));
	}

	@Test
	public void consoleRunner_and_webSplitPreview_resolveEntriesCleanly() throws Exception {
		assertEquals("com.demo.Main",
				ConsoleRunner.resolveJavaEntryClass(new File("Main.java"), "package com.demo;\npublic class Main { public static void main(String[] a){} }"));
		assertEquals("HelloKt",
				ConsoleRunner.resolveKotlinEntryClass(new File("hello.kt"), "fun main() { println(\"hi\") }"));
		assertEquals("app.demo.AppKt",
				ConsoleRunner.resolveKotlinEntryClass(new File("app.kt"), "package app.demo\nfun main() {}"));

		File tmp = Files.createTempDirectory("pide-web-split").toFile();
		try {
			File idx = new File(tmp, "index.html");
			File css = new File(tmp, "style.css");
			Fs.write(idx, "<html></html>");
			Fs.write(css, "body {}");
			assertTrue(WebSplitPreview.isWebFile(idx));
			assertTrue(WebSplitPreview.isWebFile(css));
			assertFalse(WebSplitPreview.isWebFile(new File(tmp, "Main.kt")));
			assertEquals(idx.getAbsolutePath(), WebSplitPreview.resolveHtmlTarget(tmp, css).getAbsolutePath());
			assertTrue(ConsoleRunner.isRunnableConsoleFile(new File(tmp, "Main.java")) == false); // doesn't exist on disk
			File mainKt = new File(tmp, "Main.kt");
			Fs.write(mainKt, "fun main() {}");
			assertTrue(ConsoleRunner.isRunnableConsoleFile(mainKt));
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void buildErrorFixer_and_regexHelper_parseAndExplainAccurately() {
		String raw = "e: app/src/main/java/Main.kt:18:5: Unresolved reference: RecyclerView\n"
				+ "app/src/main/java/Helper.java:42: error: incompatible types: String cannot be converted to int\n"
				+ "res/layout/activity_main.xml:9: error: unbound prefix android\n";
		List<BuildErrorFixer.ParsedError> errs = BuildErrorFixer.parse(raw);
		assertEquals(3, errs.size());
		assertEquals("Kotlinc", errs.get(0).tool);
		assertEquals(18, errs.get(0).line);
		assertTrue(errs.get(0).hint.toLowerCase().contains("import"));
		assertEquals("ECJ", errs.get(1).tool);
		assertEquals("aapt2", errs.get(2).tool);

		String prompt = BuildErrorFixer.buildAutoFixPrompt("Build failed", raw, errs, 2);
		assertTrue(prompt.contains("attempt 2"));
		assertTrue(prompt.contains("Main.kt:18"));

		AiActionsUi.RegexReport ok = AiActionsUi.testRegex("\\b\\d+\\b", "item 12 and 345");
		assertTrue(ok.valid);
		assertEquals(2, ok.matchCount);
		AiActionsUi.RegexReport bad = AiActionsUi.testRegex("[unclosed", "abc");
		assertFalse(bad.valid);
	}

	@Test
	public void builderStudios_generateIconsEditManifestExportThemesAndInspectApk() throws Exception {
		File tmp = Files.createTempDirectory("pide-studios").toFile();
		try {
			// AppIconStudio
			int written = AppIconStudioUi.generateAssets(tmp, 0xFF6366F1, 0xFF8B5CF6, 0xFFFFFFFF, "PI", 28, "Pocket IDE");
			assertEquals(10, written); // 2 drawables + 2 anydpi + 1 splash + 5 png mipmaps
			assertTrue(new File(tmp, "app/src/main/res/drawable/ic_launcher_background.xml").isFile());
			assertTrue(new File(tmp, "app/src/main/res/drawable/splash_screen.xml").isFile());
			assertTrue(new File(tmp, "app/src/main/res/mipmap-xxxhdpi/ic_launcher.png").isFile());

			// ManifestEditor
			String baseXml = "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">\n"
					+ "    <application android:label=\"Old\">\n    </application>\n</manifest>\n";
			String withPerm = ManifestEditorUi.setPermission(baseXml, "android.permission.CAMERA", true);
			assertTrue(ManifestEditorUi.hasPermission(withPerm, "android.permission.CAMERA"));
			String updated = ManifestEditorUi.setAppAttr(withPerm, "label", "Pocket Demo");
			updated = ManifestEditorUi.setAppAttr(updated, "usesCleartextTraffic", "true");
			assertEquals("Pocket Demo", ManifestEditorUi.readAttr(updated, "label"));
			assertEquals("true", ManifestEditorUi.readAttr(updated, "usesCleartextTraffic"));
			assertFalse(ManifestEditorUi.hasPermission(
					ManifestEditorUi.setPermission(updated, "android.permission.CAMERA", false), "android.permission.CAMERA"));

			// ThemeStudio
			double ratio = ThemeStudioUi.contrastRatio(0xFFFFFFFF, 0xFF000000);
			assertTrue(ratio > 20.0);
			assertTrue(ThemeStudioUi.generateColorsXml("#6366F1", "#8B5CF6", "#06B6D4", true).contains("#0F1117"));
			assertTrue(ThemeStudioUi.generateComposeColorKt("com.demo", "#6366F1", "#8B5CF6", "#06B6D4").contains("Color(0xFF6366F1)"));

			// ApiTester helpers
			assertTrue(ApiTesterUi.prettyJson("{\"a\":1}").contains("\n"));
			assertTrue(ApiTesterUi.toKotlinSnippet("POST", "https://example.com/api", "Auth: Bearer x", "{\"ok\":true}")
					.contains("requestMethod = \"POST\""));

			// ApkInspector
			File fakeApk = new File(tmp, "demo-debug.apk");
			ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(fakeApk));
			zos.putNextEntry(new ZipEntry("classes.dex")); zos.write("dexdata".getBytes(StandardCharsets.UTF_8)); zos.closeEntry();
			zos.putNextEntry(new ZipEntry("res/layout/activity_main.xml")); zos.write("<xml/>".getBytes(StandardCharsets.UTF_8)); zos.closeEntry();
			zos.putNextEntry(new ZipEntry("lib/arm64-v8a/libnative.so")); zos.write("so".getBytes(StandardCharsets.UTF_8)); zos.closeEntry();
			zos.putNextEntry(new ZipEntry("META-INF/CERT.RSA")); zos.write("sig".getBytes(StandardCharsets.UTF_8)); zos.closeEntry();
			zos.close();

			ApkInspectorUi.ApkReport rep = ApkInspectorUi.inspect(fakeApk);
			assertEquals(1, rep.dexCount);
			assertTrue(rep.signed);
			assertTrue(rep.abis.contains("arm64-v8a"));
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void todoTracker_and_gitGuard_scanAndMergeCleanly() throws Exception {
		File tmp = Files.createTempDirectory("pide-todo-git").toFile();
		try {
			Fs.write(new File(tmp, "Main.kt"),
					"// TODO: implement caching\n"
							+ "fun main() {\n"
							+ "    /* FIXME: handle empty input */\n"
							+ "}\n");
			List<TodoTrackerUi.Item> items = TodoTrackerUi.scan(tmp);
			assertEquals(2, items.size());
			assertEquals("TODO", items.get(0).tag);
			assertEquals(1, items.get(0).line1);
			assertEquals("FIXME", items.get(1).tag);
			assertEquals(3, items.get(1).line1);

			String merged = GitGuardUi.mergeGitignore("*.log\n.env", ".env\nlocal.properties\n*.apk\n");
			assertTrue(merged.contains("*.log"));
			assertTrue(merged.contains("local.properties"));
			assertTrue(merged.contains("*.apk"));
			int envCount = merged.split("\\.env", -1).length - 1;
			assertEquals(1, envCount);
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void v223_codeCleanupReferencesGitHistoryAndShortcutsWorkCleanly() throws Exception {
		String ktSrc = "package com.demo\n"
				+ "import java.util.List\n"
				+ "import java.util.Map\n"
				+ "class Foo {\n"
				+ "    private fun unusedHelper() = 1\n"
				+ "    fun run(items: List<String>) {}\n"
				+ "}\n";
		CodeCleanup.Report rep = CodeCleanup.analyze(ktSrc, Lang.KOTLIN);
		assertEquals(1, rep.unusedImports.size());
		assertEquals("Map", rep.unusedImports.get(0).symbolName);
		assertFalse(rep.deadCode.isEmpty());
		String cleaned = CodeCleanup.removeUnusedImports(ktSrc, Lang.KOTLIN);
		assertFalse(cleaned.contains("java.util.Map"));
		assertTrue(cleaned.contains("java.util.List"));

		File f1 = new File("/tmp/A.kt");
		File f2 = new File("/tmp/B.kt");
		List<Complete.RefHit> hits = Arrays.asList(
				new Complete.RefHit(f1, 3, "val a = Target()", 1),
				new Complete.RefHit(f2, 8, "class Target", 1),
				new Complete.RefHit(f1, 10, "return Target()", 1)
		);
		Map<File, List<Complete.RefHit>> grouped = ReferencesSheetUi.groupByFile(hits);
		assertEquals(2, grouped.size());
		assertEquals(2, grouped.get(f1).size());
		assertEquals(1, grouped.get(f2).size());

		assertTrue(ShortcutHelpUi.GROUPS.length >= 3);
		assertTrue(ShortcutHelpUi.GROUPS[0].length >= 4);

		File tmp = Files.createTempDirectory("pide-fhist").toFile();
		try {
			File mainFile = new File(tmp, "Main.kt");
			File otherFile = new File(tmp, "Other.kt");
			Fs.write(mainFile, "fun main() { println(1) }\n");
			Fs.write(otherFile, "val x = 1\n");
			assertNotNull(LocalGit.init(tmp, "Initial"));

			Fs.write(otherFile, "val x = 2\n");
			assertNotNull(LocalGit.commit(tmp, "Update other only"));

			Fs.write(mainFile, "fun main() { println(2) }\n");
			assertNotNull(LocalGit.commit(tmp, "Update main"));

			List<LocalGit.Commit> mh = LocalGit.fileHistory(tmp, "Main.kt");
			assertEquals(2, mh.size());
			assertEquals("Update main", mh.get(0).message);
			assertEquals("Initial", mh.get(1).message);
			assertTrue(LocalGit.commitFileText(tmp, mh.get(1), "Main.kt").contains("println(1)"));
			assertTrue(LocalGit.commitFileText(tmp, mh.get(0), "Main.kt").contains("println(2)"));
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void v223_assetsStorageCleanerDataViewerAndJsConsoleWorkCleanly() throws Exception {
		assertEquals("ic_hero_banner.png", AssetBrowserUi.sanitizeResourceName("Ic Hero Banner!.PNG"));
		assertEquals("res_2icon.xml", AssetBrowserUi.sanitizeResourceName("2icon.xml"));

		File tmp = Files.createTempDirectory("pide-v223-tools").toFile();
		try {
			new File(tmp, "app/src/main").mkdirs();
			File imported = AssetBrowserUi.importStream(tmp, "My Icon!.PNG",
					new java.io.ByteArrayInputStream("PNGDATA".getBytes(StandardCharsets.UTF_8)));
			assertTrue(imported.isFile());
			assertEquals("my_icon.png", imported.getName());
			assertEquals("R.drawable.my_icon", AssetBrowserUi.resourceRef(imported, true));
			assertEquals("@drawable/my_icon", AssetBrowserUi.resourceRef(imported, false));

			File vec = AssetBrowserUi.createVectorDrawable(tmp, "Star Icon", "M12,2L15,9", "#FF6D00");
			assertTrue(vec.isFile());
			assertTrue(Fs.read(vec).contains("<vector"));

			List<AssetBrowserUi.AssetItem> assets = AssetBrowserUi.scanAssets(tmp);
			assertEquals(2, assets.size());

			// Storage cleaner
			Fs.write(new File(tmp, "localbuild/out.apk"), "1234567890");
			List<StorageCleanerUi.CacheBucket> buckets = StorageCleanerUi.scanBuckets(null, tmp);
			assertTrue(buckets.get(0).bytes >= 10);
			StorageCleanerUi.cleanDir(new File(tmp, "localbuild"));
			assertFalse(new File(tmp, "localbuild").exists());

			// JSON viewer
			List<DataViewerUi.JsonEntry> jsonEntries = DataViewerUi.parseJsonEntries("{\"app\":\"Pocket IDE\",\"tags\":[\"kotlin\",\"java\"]}");
			assertTrue(jsonEntries.size() >= 4);
			assertEquals("$.app", jsonEntries.get(1).path);
			assertEquals("Pocket IDE", jsonEntries.get(1).valuePreview);

			// SQLite viewer
			File dbFile = new File(tmp, "sample.db");
			android.database.sqlite.SQLiteDatabase db = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbFile, null);
			db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, title TEXT)");
			db.execSQL("INSERT INTO notes (id, title) VALUES (1, 'Hello SQLite')");
			db.close();

			List<DataViewerUi.TableInfo> tables = DataViewerUi.inspectSqlite(dbFile, 50);
			assertEquals(1, tables.size());
			assertEquals("notes", tables.get(0).name);
			assertEquals(1, tables.get(0).rowCount);
			assertEquals("Hello SQLite", tables.get(0).rows.get(0)[1]);

			// JS console runnable check
			File jsFile = new File(tmp, "script.js");
			Fs.write(jsFile, "console.log('hi');");
			assertTrue(ConsoleRunner.isRunnableConsoleFile(jsFile));
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void v224_webToApk_and_xmlDesignerUpgradeWorkCleanly() throws Exception {
		assertEquals("com.web.mycoolsite.app", WebToApkUi.sanitizePackage("My Cool Site!"));
		assertEquals("com.demo.customapp", WebToApkUi.sanitizePackage("com.demo.Custom App"));

		File tmp = Files.createTempDirectory("pide-v224").toFile();
		try {
			File webDir = new File(tmp, "LandingSite");
			Fs.write(new File(webDir, "index.html"), "<html><link rel='stylesheet' href='styles/main.css'><body><h1>Hi</h1><script src='app.js'></script></body></html>");
			Fs.write(new File(webDir, "about.html"), "<html><body>About</body></html>");
			Fs.write(new File(webDir, "styles/main.css"), "body { color: #111; }");
			Fs.write(new File(webDir, "app.js"), "console.log('ready');");
			Fs.write(new File(webDir, "build/ignored.html"), "should skip");

			assertTrue(WebToApkUi.isWebProject(webDir));
			List<String> htmlEntries = WebToApkUi.listHtmlEntries(webDir);
			assertEquals(2, htmlEntries.size());
			assertEquals("index.html", htmlEntries.get(0));

			File androidOut = new File(tmp, "LandingSite_APK");
			WebToApkUi.Result res = WebToApkUi.generateAndroidWrapper(
					webDir, androidOut, "Landing App", "com.web.landing.app", "index.html", true, true, true);
			assertTrue(GitHubBuild.isGradleProject(androidOut));
			assertEquals(4, res.assetCount);
			assertTrue(res.mainActivity.isFile());

			String javaSrc = Fs.read(res.mainActivity);
			assertTrue(javaSrc.contains("file:///android_asset/www/index.html"));
			assertTrue(javaSrc.contains("setJavaScriptEnabled(true)"));
			assertTrue(javaSrc.contains("FLAG_FULLSCREEN"));
			assertTrue(javaSrc.contains("setBuiltInZoomControls(true)"));
			assertTrue(new File(androidOut, "app/src/main/assets/www/styles/main.css").isFile());
			assertFalse(new File(androidOut, "app/src/main/assets/www/build/ignored.html").exists());
			assertTrue(Fs.read(new File(androidOut, "app/src/main/AndroidManifest.xml")).contains("android.permission.INTERNET"));
			assertTrue(Fs.read(new File(androidOut, "app/src/main/res/values/strings.xml")).contains("Landing App"));

			// XML container detection & flexible Node.group()
			assertTrue(XmlDoc.isContainer("com.google.android.material.chip.ChipGroup"));
			assertTrue(XmlDoc.isContainer("RadioGroup"));
			assertTrue(XmlDoc.isContainer("androidx.constraintlayout.widget.ConstraintLayout"));
			assertTrue(XmlDoc.isContainer("androidx.core.widget.NestedScrollView"));
			assertFalse(XmlDoc.isContainer("com.google.android.material.textfield.TextInputLayout"));

			assertTrue(new XmlDesigner.Node("com.google.android.material.chip.ChipGroup").group());
			assertTrue(new XmlDesigner.Node("RadioGroup").group());
			assertTrue(new XmlDesigner.Node("GridLayout").group());
			assertTrue(new XmlDesigner.Node("androidx.constraintlayout.widget.ConstraintLayout").group());

			HashMap<String, String> paletteKeys = new HashMap<String, String>();
			for (String[] row : XmlDesigner.ITEMS) paletteKeys.put(row[1], row[2]);
			assertTrue(paletteKeys.containsKey("ConstraintLayout"));
			assertTrue(paletteKeys.containsKey("ChipGroup"));
			assertTrue(paletteKeys.containsKey("TabLayout"));
			assertTrue(paletteKeys.containsKey("ExtendedFAB"));
			assertTrue(paletteKeys.containsKey("RatingBar"));
			assertTrue(paletteKeys.containsKey("Spinner"));
			assertTrue(paletteKeys.containsKey("CalendarView"));
			assertEquals("Preset:LoginBox", paletteKeys.get("LoginBox"));
			assertEquals("Preset:ProfileCard", paletteKeys.get("ProfileCard"));

			// Render upgraded widgets via XmlPreview under Robolectric
			android.content.Context ctx = org.robolectric.RuntimeEnvironment.getApplication();
			String sampleXml = "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
					+ "    android:layout_width=\"match_parent\"\n"
					+ "    android:layout_height=\"wrap_content\"\n"
					+ "    android:orientation=\"vertical\">\n"
					+ "    <com.google.android.material.tabs.TabLayout android:layout_width=\"match_parent\" android:layout_height=\"wrap_content\" />\n"
					+ "    <androidx.appcompat.widget.SearchView android:layout_width=\"match_parent\" android:layout_height=\"wrap_content\" />\n"
					+ "    <com.google.android.material.chip.ChipGroup android:layout_width=\"match_parent\" android:layout_height=\"wrap_content\" />\n"
					+ "    <RatingBar android:layout_width=\"wrap_content\" android:layout_height=\"wrap_content\" />\n"
					+ "    <Spinner android:layout_width=\"match_parent\" android:layout_height=\"wrap_content\" />\n"
					+ "    <com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton android:layout_width=\"wrap_content\" android:layout_height=\"wrap_content\" />\n"
					+ "</LinearLayout>\n";
			android.view.View rendered = XmlPreview.render(ctx, sampleXml, null);
			assertNotNull(rendered);
			assertEquals(6, ((android.view.ViewGroup) rendered).getChildCount());
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void v225_prefsThemeTypeAwareAutocompleteAndDexZipValidation() throws Exception {
		android.content.Context ctx = org.robolectric.RuntimeEnvironment.getApplication();
		assertEquals("Pocket IDE", VTheme.get(VTheme.POCKET_STUDIO).name);

		VPrefs prefs = new VPrefs(ctx);
		assertEquals(VTheme.POCKET_STUDIO, prefs.theme);
		assertTrue(prefs.kotlinSafeMode);
		assertTrue(prefs.rainbowBrackets);
		assertTrue(prefs.stickyHeader);
		assertTrue(prefs.floatingSuggest);
		assertTrue(prefs.autoImport);

		prefs.theme = 1;
		prefs.fontSize = 18;
		prefs.lineSpacingIdx = 3;
		prefs.uiDensity = 2;
		prefs.autoSaveDelayMs = 3000;
		prefs.trimTrailing = true;
		prefs.keepScreenOn = true;
		prefs.kotlinSafeMode = false;
		prefs.kotlinJvmTarget = "17";
		prefs.save();

		VPrefs reloaded = new VPrefs(ctx);
		assertEquals(1, reloaded.theme);
		assertEquals(18, reloaded.fontSize);
		assertEquals(3, reloaded.lineSpacingIdx);
		assertEquals(1.45f, reloaded.lineSpacingMult(), 0.01f);
		assertEquals(2, reloaded.uiDensity);
		assertEquals(3000, reloaded.autoSaveDelayMs);
		assertTrue(reloaded.trimTrailing);
		assertTrue(reloaded.keepScreenOn);
		assertFalse(VPrefs.isKotlinSafeMode(ctx));
		assertEquals("17", VPrefs.getKotlinJvmTarget(ctx));

		reloaded.resetDefaults();
		assertEquals(VTheme.POCKET_STUDIO, reloaded.theme);
		assertEquals(13, reloaded.fontSize);
		assertTrue(VPrefs.isKotlinSafeMode(ctx));
		assertEquals("auto", VPrefs.getKotlinJvmTarget(ctx));

		// Type inference + member completion
		String ktSrc = "val items = mutableListOf(\"a\")\nval title: String = \"hi\"\nval prefs = getSharedPreferences(\"cfg\", 0)\n";
		assertEquals("List", Complete.inferReceiverType(ktSrc, Lang.KOTLIN, "items"));
		assertEquals("String", Complete.inferReceiverType(ktSrc, Lang.KOTLIN, "title"));
		assertEquals("SharedPreferences", Complete.inferReceiverType(ktSrc, Lang.KOTLIN, "prefs"));

		ArrayList<Complete.Item> listMembers = Complete.suggestMembers(Lang.KOTLIN, "items", "for", "List", 10);
		boolean hasForEach = false;
		for (Complete.Item it : listMembers) if (it.label.startsWith("forEach")) hasForEach = true;
		assertTrue(hasForEach);

		ArrayList<Complete.Item> strMembers = Complete.suggestMembers(Lang.KOTLIN, "title", "sub", "String", 10);
		boolean hasSub = false;
		for (Complete.Item it : strMembers) if (it.label.startsWith("substring")) hasSub = true;
		assertTrue(hasSub);

		// Compose snippets & fuzzy CamelCase matching
		ArrayList<Complete.Item> compSnips = Complete.suggest(Lang.KOTLIN, "comp", Collections.<String>emptyList(), 10);
		boolean hasComposable = false;
		for (Complete.Item it : compSnips) if ("composable".equals(it.label) && it.kind == Complete.SNIPPET) hasComposable = true;
		assertTrue(hasComposable);

		assertTrue(Complete.isSubsequence("rv", "recyclerview"));
		assertFalse(Complete.isSubsequence("xyz", "recyclerview"));

		// DEX archive validation
		File tmp = Files.createTempDirectory("pide-v225-dex").toFile();
		try {
			File missing = new File(tmp, "missing.jar");
			assertFalse(PcKotlinc.isValidDexZip(missing));

			File noDexZip = new File(tmp, "nodex.jar");
			try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(noDexZip))) {
				zos.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
				zos.write("Manifest-Version: 1.0\n".getBytes(StandardCharsets.UTF_8));
				zos.closeEntry();
			}
			assertFalse(PcKotlinc.isValidDexZip(noDexZip));

			File validDexZip = new File(tmp, "valid.jar");
			try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(validDexZip))) {
				zos.putNextEntry(new ZipEntry("classes.dex"));
				byte[] payload = new byte[4096];
				new java.util.Random(42L).nextBytes(payload);
				zos.write(payload);
				zos.closeEntry();
			}
			assertTrue(PcKotlinc.isValidDexZip(validDexZip));
		} finally {
			deleteTree(tmp);
		}
	}

	private static void deleteTree(File f) {
		if (f == null || !f.exists()) return;
		File[] cs = f.listFiles();
		if (cs != null) for (File c : cs) deleteTree(c);
		f.delete();
	}
}
