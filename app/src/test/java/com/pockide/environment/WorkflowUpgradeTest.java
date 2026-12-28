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

	private static void deleteTree(File f) {
		if (f == null || !f.exists()) return;
		File[] cs = f.listFiles();
		if (cs != null) for (File c : cs) deleteTree(c);
		f.delete();
	}
}
