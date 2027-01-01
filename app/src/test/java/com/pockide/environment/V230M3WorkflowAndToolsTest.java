package com.pockide.environment;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class V230M3WorkflowAndToolsTest {

	@Test
	public void projectSearch_replacesAcrossFilesWithUndoSnapshots() throws Exception {
		File tmp = Files.createTempDirectory("pide-v230-search").toFile();
		try {
			File a = new File(tmp, "Alpha.java");
			File b = new File(tmp, "Beta.kt");
			Fs.write(a, "class Alpha { String oldName = \"oldName\"; }\n");
			Fs.write(b, "class Beta { val ref = oldName_ext + oldName }\n");

			Pattern pat = Fs.pattern("oldName", false, true, true);
			ProjectSearchUi.ReplaceResult res = ProjectSearchUi.replaceAcrossFiles(
					Arrays.asList(a, b), pat, "newName", false);

			assertEquals(2, res.filesChanged);
			assertTrue(res.replacements >= 3);
			assertEquals("class Alpha { String newName = \"newName\"; }\n", Fs.read(a));
			assertEquals("class Beta { val ref = oldName_ext + newName }\n", Fs.read(b));
			assertTrue(res.undoSnapshot.containsKey(a));
			assertTrue(res.undoSnapshot.get(a).contains("oldName"));
		} finally {
			deleteTree(tmp);
		}
	}

	@Test
	public void codeGenerator_extractsFieldsAndBuildsJavaAndKotlinMembers() {
		String javaSrc = "public class User {\n"
				+ "    private final String id;\n"
				+ "    private int score;\n"
				+ "}\n";
		assertEquals("User", CodeGenerator.extractPrimaryClassName(javaSrc));
		List<CodeGenerator.FieldInfo> javaFields = CodeGenerator.extractFields(javaSrc, Lang.JAVA);
		assertEquals(2, javaFields.size());
		assertEquals("id", javaFields.get(0).name);
		assertFalse(javaFields.get(0).isMutable);
		assertTrue(javaFields.get(1).isMutable);

		String ctor = CodeGenerator.generateConstructor("User", javaFields, Lang.JAVA);
		assertTrue(ctor.contains("public User(String id, int score)"));
		assertTrue(ctor.contains("this.id = id;"));

		String gettersSetters = CodeGenerator.generateGettersAndSetters(javaFields, Lang.JAVA, true);
		assertTrue(gettersSetters.contains("public String getId()"));
		assertFalse(gettersSetters.contains("setId"));
		assertTrue(gettersSetters.contains("public void setScore(int score)"));

		String eqHash = CodeGenerator.generateEqualsAndHashCode("User", javaFields, Lang.JAVA);
		assertTrue(eqHash.contains("Objects.equals(id, that.id)"));
		assertTrue(eqHash.contains("Objects.hash(id, score)"));

		String ktSrc = "class Account {\n    val token: String = \"\"\n    var active: Boolean = false\n}\n";
		List<CodeGenerator.FieldInfo> ktFields = CodeGenerator.extractFields(ktSrc, Lang.KOTLIN);
		assertEquals(2, ktFields.size());
		String ktToString = CodeGenerator.generateToString("Account", ktFields, Lang.KOTLIN);
		assertTrue(ktToString.contains("override fun toString(): String"));
		assertTrue(ktToString.contains("token=$token"));
	}

	@Test
	public void complete_paramHintTracksActiveArgumentAndProjectSymbols() {
		String call = "Toast.makeText(this, \"msg, still arg 1\", ";
		Complete.ParamHint hint = Complete.hintFor(Lang.JAVA, call, call.length(), null);
		assertNotNull(hint);
		assertEquals(2, hint.activeParamIndex);

		List<Complete.Item> customSyms = Collections.singletonList(
				new Complete.Item("syncProject(String branch, boolean force)", "syncProject(", Complete.SYMBOL, "GitRepo", ""));
		String customCall = "repo.syncProject(\"main\", true";
		Complete.ParamHint symHint = Complete.hintFor(Lang.JAVA, customCall, customCall.length(), customSyms);
		assertNotNull(symHint);
		assertEquals("syncProject", symHint.name);
		assertEquals(1, symHint.activeParamIndex);
	}

	@Test
	public void agent_checkpointRollbackRestoresModifiedAndDeletesCreatedFiles() throws Exception {
		File proj = Files.createTempDirectory("pide-v230-agent").toFile();
		try {
			final File existing = new File(proj, "Main.java");
			Fs.write(existing, "class Main { int v = 1; }\n");
			final File created = new File(proj, "Extra.java");

			final List<File> editedEvents = new ArrayList<File>();
			Agent agent = new Agent(new VPrefs(RuntimeEnvironment.getApplication()), new Agent.Host() {
				@Override public File project() { return proj; }
				@Override public void log(String role, String text) {}
				@Override public void status(String s) {}
				@Override public void done() {}
				@Override public boolean confirm(String path, String oldText, String newText, boolean isNew) { return true; }
				@Override public void edited(File f) { editedEvents.add(f); }
				@Override public String context() { return ""; }
			});

			Agent.Checkpoint cp = agent.beginCheckpointForTest("Multi-file refactor");
			assertEquals(1, agent.checkpointCount());

			agent.recordMutation(existing, "class Main { int v = 1; }\n", false);
			Fs.write(existing, "class Main { int v = 99; }\n");

			agent.recordMutation(created, null, true);
			Fs.write(created, "class Extra {}\n");
			assertEquals(2, cp.changes.size());

			String summary = agent.rollbackLastCheckpoint();
			assertTrue(summary.contains("2 files"));
			assertEquals("class Main { int v = 1; }\n", Fs.read(existing));
			assertFalse(created.exists());
			assertEquals(0, agent.checkpointCount());
			assertEquals(2, editedEvents.size());
		} finally {
			deleteTree(proj);
		}
	}

	@Test
	public void gitSheet_scansAndResolvesMarkerConflicts() throws Exception {
		File proj = Files.createTempDirectory("pide-v230-git").toFile();
		try {
			File file = new File(proj, "Config.java");
			String conflicted = "class Config {\n"
					+ "<<<<<<< HEAD\n"
					+ "    String mode = \"local\";\n"
					+ "=======\n"
					+ "    String mode = \"remote\";\n"
					+ ">>>>>>> origin/main\n"
					+ "}\n";
			Fs.write(file, conflicted);

			List<GitSheetUi.ConflictFile> found = GitSheetUi.scanMarkerConflicts(proj);
			assertEquals(1, found.size());
			assertEquals(1, found.get(0).blocks.size());

			String keepCurrent = GitSheetUi.resolveMarkerConflict(conflicted, 0, GitSheetUi.CHOICE_CURRENT);
			assertTrue(keepCurrent.contains("local"));
			assertFalse(keepCurrent.contains("remote"));
			assertFalse(keepCurrent.contains("<<<<<<<"));

			String keepBoth = GitSheetUi.resolveMarkerConflict(conflicted, 0, GitSheetUi.CHOICE_BOTH);
			assertTrue(keepBoth.contains("local"));
			assertTrue(keepBoth.contains("remote"));
		} finally {
			deleteTree(proj);
		}
	}

	@Test
	public void dependencySheet_detectsVersionConflictsAndOutdatedPresets() {
		List<MavenLibs.DeclaredDep> deps = Arrays.asList(
				new MavenLibs.DeclaredDep("implementation", "com.google.code.gson", "gson", "2.10.1", false, "", ""),
				new MavenLibs.DeclaredDep("testImplementation", "com.google.code.gson", "gson", "2.11.0", false, "", "")
		);
		List<DependencySheetUi.DepAlert> alerts = DependencySheetUi.detectHealthAlerts(deps);
		boolean foundConflict = false;
		for (DependencySheetUi.DepAlert a : alerts) {
			if (a.kind == DependencySheetUi.DepAlert.KIND_CONFLICT && a.artifact.equals("gson")) {
				foundConflict = true;
			}
		}
		assertTrue(foundConflict);
	}

	@Test
	public void apiTester_parsesCurlAndPersistsSavedCollections() {
		Context ctx = RuntimeEnvironment.getApplication();
		String cmd = "curl -X PUT 'https://api.example.com/v1/users/7' \\\n"
				+ "  -H 'Authorization: Bearer secret-tok' \\\n"
				+ "  -H \"Content-Type: application/json\" \\\n"
				+ "  --data-raw '{\"role\":\"admin\"}'";

		ApiTesterUi.ParsedCurl parsed = ApiTesterUi.parseCurl(cmd);
		assertEquals("PUT", parsed.method);
		assertEquals("https://api.example.com/v1/users/7", parsed.url);
		assertTrue(parsed.headers.contains("Authorization: Bearer secret-tok"));
		assertTrue(parsed.headers.contains("Content-Type: application/json"));
		assertTrue(parsed.body.contains("\"role\""));

		ApiTesterUi.SavedRequest req = new ApiTesterUi.SavedRequest(
				"req_v230_1", "Update User Role", parsed.method, parsed.url, parsed.headers, parsed.body, 123456L);
		ApiTesterUi.saveToCollection(ctx, req);
		List<ApiTesterUi.SavedRequest> loaded = ApiTesterUi.loadCollection(ctx);
		assertFalse(loaded.isEmpty());
		assertEquals("Update User Role", loaded.get(0).name);

		ApiTesterUi.deleteFromCollection(ctx, "req_v230_1");
		for (ApiTesterUi.SavedRequest r : ApiTesterUi.loadCollection(ctx)) {
			assertFalse("req_v230_1".equals(r.id));
		}
	}

	@Test
	public void dataViewer_runsSqlQueriesAndEditsSqliteRows() throws Exception {
		File tmp = Files.createTempDirectory("pide-v230-db").toFile();
		try {
			File dbFile = new File(tmp, "sample.db");
			SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(dbFile, null);
			db.execSQL("CREATE TABLE tasks (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT, done INTEGER)");
			db.execSQL("INSERT INTO tasks (title, done) VALUES ('Write tests', 0)");
			db.close();

			ContentValues ins = new ContentValues();
			ins.put("title", "Build M3 UI");
			ins.put("done", 1);
			assertTrue(DataViewerUi.insertRow(dbFile, "tasks", ins));

			List<DataViewerUi.RowRecord> rows = DataViewerUi.fetchRowsWithIds(dbFile, "tasks", 20);
			assertEquals(2, rows.size());
			long firstId = rows.get(0).rowId;

			ContentValues upd = new ContentValues();
			upd.put("title", "Write thorough tests");
			upd.put("done", 1);
			assertTrue(DataViewerUi.updateRowByRowId(dbFile, "tasks", firstId, upd));

			DataViewerUi.SqlResult sel = DataViewerUi.runSqlQuery(dbFile, "SELECT title, done FROM tasks WHERE done = 1 ORDER BY id");
			assertTrue(sel.ok);
			assertEquals(2, sel.rows.size());
			assertEquals("Write thorough tests", sel.rows.get(0)[0]);

			assertTrue(DataViewerUi.deleteRowByRowId(dbFile, "tasks", firstId));
			List<DataViewerUi.TableInfo> after = DataViewerUi.inspectSqlite(dbFile, 10);
			assertEquals(1, after.size());
			assertEquals(1, after.get(0).rowCount);
		} finally {
			deleteTree(tmp);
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
