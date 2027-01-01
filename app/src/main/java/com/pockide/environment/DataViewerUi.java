package com.pockide.environment;

import android.app.Activity;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Material Design 3 JSON & SQLite Inspector, Interactive Row Editor, and Live SQL Query Runner.
 */
final class DataViewerUi {
	interface FilePick {
		void onPick(File file);
	}

	static final class JsonEntry {
		final String path;
		final String type;
		final String valuePreview;

		JsonEntry(String path, String type, String valuePreview) {
			this.path = path;
			this.type = type;
			this.valuePreview = valuePreview;
		}
	}

	static final class TableInfo {
		final String name;
		final int rowCount;
		final List<String> columns;
		final List<String[]> rows;

		TableInfo(String name, int rowCount, List<String> columns, List<String[]> rows) {
			this.name = name;
			this.rowCount = rowCount;
			this.columns = columns;
			this.rows = rows;
		}
	}

	static final class RowRecord {
		final Long rowId;
		final String[] values;

		RowRecord(Long rowId, String[] values) {
			this.rowId = rowId;
			this.values = values;
		}
	}

	static final class SqlResult {
		final boolean ok;
		final String message;
		final int affectedRows;
		final List<String> columns;
		final List<String[]> rows;

		SqlResult(boolean ok, String message, int affectedRows, List<String> columns, List<String[]> rows) {
			this.ok = ok;
			this.message = message;
			this.affectedRows = affectedRows;
			this.columns = columns;
			this.rows = rows;
		}
	}

	private DataViewerUi() {}

	static boolean isJsonFile(File f) {
		return f != null && f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".json");
	}

	static boolean isSqliteFile(File f) {
		if (f == null || !f.isFile()) return false;
		String n = f.getName().toLowerCase(Locale.ROOT);
		return n.endsWith(".db") || n.endsWith(".sqlite") || n.endsWith(".sqlite3");
	}

	static List<File> findDataFiles(File project) {
		ArrayList<File> out = new ArrayList<File>();
		if (project == null || !project.isDirectory()) return out;
		walkData(project, out);
		Collections.sort(out, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
		return out;
	}

	private static void walkData(File dir, List<File> out) {
		if (out.size() >= 150) return;
		File[] kids = dir.listFiles();
		if (kids == null) return;
		for (File f : kids) {
			String n = f.getName();
			if (f.isDirectory()) {
				if (n.equals("build") || n.equals("localbuild") || n.equals(".gradle") || n.equals(".git")) continue;
				walkData(f, out);
			} else if (isJsonFile(f) || isSqliteFile(f)) {
				out.add(f);
			}
		}
	}

	static List<JsonEntry> parseJsonEntries(String raw) {
		ArrayList<JsonEntry> entries = new ArrayList<JsonEntry>();
		if (raw == null || raw.trim().isEmpty()) return entries;
		try {
			Object parsed = new JSONTokener(raw).nextValue();
			flattenJson("$", parsed, entries, 0);
		} catch (Exception e) {
			entries.add(new JsonEntry("error", "ParseError", String.valueOf(e.getMessage())));
		}
		return entries;
	}

	private static void flattenJson(String path, Object val, List<JsonEntry> out, int depth) {
		if (out.size() >= 300 || depth > 8) return;
		if (val instanceof JSONObject) {
			JSONObject obj = (JSONObject) val;
			out.add(new JsonEntry(path, "Object", "{" + obj.length() + " keys}"));
			Iterator<String> keys = obj.keys();
			while (keys.hasNext()) {
				String k = keys.next();
				flattenJson(path + "." + k, obj.opt(k), out, depth + 1);
			}
		} else if (val instanceof JSONArray) {
			JSONArray arr = (JSONArray) val;
			out.add(new JsonEntry(path, "Array", "[" + arr.length() + " items]"));
			int lim = Math.min(arr.length(), 40);
			for (int i = 0; i < lim; i++) {
				flattenJson(path + "[" + i + "]", arr.opt(i), out, depth + 1);
			}
		} else if (val == null || val == JSONObject.NULL) {
			out.add(new JsonEntry(path, "Null", "null"));
		} else {
			String type = val instanceof Boolean ? "Boolean" : val instanceof Number ? "Number" : "String";
			out.add(new JsonEntry(path, type, String.valueOf(val)));
		}
	}

	static List<TableInfo> inspectSqlite(File dbFile, int maxRowsPerTable) {
		ArrayList<TableInfo> tables = new ArrayList<TableInfo>();
		if (dbFile == null || !dbFile.isFile()) return tables;
		SQLiteDatabase db = null;
		try {
			db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
			ArrayList<String> names = new ArrayList<String>();
			try (Cursor tc = db.rawQuery(
					"SELECT name FROM sqlite_master WHERE type='table' AND name NOT IN ('android_metadata','sqlite_sequence') ORDER BY name", null)) {
				while (tc.moveToNext()) names.add(tc.getString(0));
			}
			for (String tName : names) {
				String escaped = escapeId(tName);
				int count = 0;
				try (Cursor cc = db.rawQuery("SELECT COUNT(*) FROM " + escaped, null)) {
					if (cc.moveToFirst()) count = cc.getInt(0);
				}
				ArrayList<String> cols = new ArrayList<String>();
				ArrayList<String[]> rows = new ArrayList<String[]>();
				try (Cursor rc = db.rawQuery("SELECT * FROM " + escaped + " LIMIT " + Math.max(1, maxRowsPerTable), null)) {
					String[] colNames = rc.getColumnNames();
					Collections.addAll(cols, colNames);
					while (rc.moveToNext()) {
						rows.add(readCursorRow(rc, 0, colNames.length));
					}
				}
				tables.add(new TableInfo(tName, count, cols, rows));
			}
		} catch (Exception ignored) {
		} finally {
			if (db != null) {
				try {
					db.close();
				} catch (Exception ignored) {}
			}
		}
		return tables;
	}

	static List<RowRecord> fetchRowsWithIds(File dbFile, String tableName, int limit) {
		ArrayList<RowRecord> records = new ArrayList<RowRecord>();
		if (dbFile == null || !dbFile.isFile() || tableName == null) return records;
		SQLiteDatabase db = null;
		try {
			db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
			String escaped = escapeId(tableName);
			try (Cursor rc = db.rawQuery("SELECT rowid AS __pockide_rowid__, * FROM " + escaped + " LIMIT " + Math.max(1, limit), null)) {
				int totalCols = rc.getColumnCount();
				while (rc.moveToNext()) {
					Long rowId = rc.isNull(0) ? null : rc.getLong(0);
					String[] vals = readCursorRow(rc, 1, totalCols - 1);
					records.add(new RowRecord(rowId, vals));
				}
				return records;
			} catch (Exception withoutRowId) {
				try (Cursor rc = db.rawQuery("SELECT * FROM " + escaped + " LIMIT " + Math.max(1, limit), null)) {
					int totalCols = rc.getColumnCount();
					while (rc.moveToNext()) {
						records.add(new RowRecord(null, readCursorRow(rc, 0, totalCols)));
					}
				}
			}
		} catch (Exception ignored) {
		} finally {
			if (db != null) {
				try {
					db.close();
				} catch (Exception ignored) {}
			}
		}
		return records;
	}

	static boolean insertRow(File dbFile, String tableName, ContentValues values) {
		if (dbFile == null || !dbFile.isFile() || tableName == null || values == null) return false;
		SQLiteDatabase db = null;
		try {
			db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE);
			return db.insertOrThrow(escapeId(tableName), null, values) != -1L;
		} catch (Exception e) {
			return false;
		} finally {
			if (db != null) {
				try {
					db.close();
				} catch (Exception ignored) {}
			}
		}
	}

	static boolean updateRowByRowId(File dbFile, String tableName, long rowId, ContentValues values) {
		if (dbFile == null || !dbFile.isFile() || tableName == null || values == null) return false;
		SQLiteDatabase db = null;
		try {
			db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE);
			return db.update(escapeId(tableName), values, "rowid = ?", new String[]{String.valueOf(rowId)}) > 0;
		} catch (Exception e) {
			return false;
		} finally {
			if (db != null) {
				try {
					db.close();
				} catch (Exception ignored) {}
			}
		}
	}

	static boolean deleteRowByRowId(File dbFile, String tableName, long rowId) {
		if (dbFile == null || !dbFile.isFile() || tableName == null) return false;
		SQLiteDatabase db = null;
		try {
			db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE);
			return db.delete(escapeId(tableName), "rowid = ?", new String[]{String.valueOf(rowId)}) > 0;
		} catch (Exception e) {
			return false;
		} finally {
			if (db != null) {
				try {
					db.close();
				} catch (Exception ignored) {}
			}
		}
	}

	static SqlResult runSqlQuery(File dbFile, String sql) {
		ArrayList<String> cols = new ArrayList<String>();
		ArrayList<String[]> rows = new ArrayList<String[]>();
		if (dbFile == null || !dbFile.isFile()) {
			return new SqlResult(false, "Database file not found", 0, cols, rows);
		}
		String trimmed = sql == null ? "" : sql.trim();
		if (trimmed.isEmpty()) {
			return new SqlResult(false, "Enter a SQL statement to run", 0, cols, rows);
		}
		SQLiteDatabase db = null;
		try {
			db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE);
			String upper = trimmed.toUpperCase(Locale.ROOT);
			if (upper.startsWith("SELECT") || upper.startsWith("PRAGMA") || upper.startsWith("EXPLAIN") || upper.startsWith("WITH")) {
				try (Cursor c = db.rawQuery(trimmed, null)) {
					Collections.addAll(cols, c.getColumnNames());
					int cap = 150;
					while (c.moveToNext() && rows.size() < cap) {
						rows.add(readCursorRow(c, 0, cols.size()));
					}
				}
				return new SqlResult(true, rows.size() + " row" + (rows.size() == 1 ? "" : "s") + " returned", rows.size(), cols, rows);
			}
			if (upper.startsWith("UPDATE") || upper.startsWith("DELETE")) {
				SQLiteStatement stmt = db.compileStatement(trimmed);
				int affected = stmt.executeUpdateDelete();
				stmt.close();
				return new SqlResult(true, affected + " row" + (affected == 1 ? "" : "s") + " affected", affected, cols, rows);
			}
			db.execSQL(trimmed);
			return new SqlResult(true, "SQL executed successfully", 0, cols, rows);
		} catch (Exception e) {
			return new SqlResult(false, "SQL error: " + e.getMessage(), 0, cols, rows);
		} finally {
			if (db != null) {
				try {
					db.close();
				} catch (Exception ignored) {}
			}
		}
	}

	private static String escapeId(String name) {
		return "\"" + name.replace("\"", "\"\"") + "\"";
	}

	private static String[] readCursorRow(Cursor rc, int startIdx, int count) {
		String[] row = new String[count];
		for (int i = 0; i < count; i++) {
			int col = startIdx + i;
			int t = rc.getType(col);
			if (t == Cursor.FIELD_TYPE_NULL) row[i] = "NULL";
			else if (t == Cursor.FIELD_TYPE_BLOB) row[i] = "<BLOB " + rc.getBlob(col).length + "B>";
			else row[i] = rc.getString(col);
		}
		return row;
	}

	static void showProjectPicker(final Activity act, final VTheme th, final File project, final FilePick onOpenInEditor) {
		if (project == null) return;
		List<File> files = findDataFiles(project);
		Sheet sh = new Sheet(act, th).title("JSON & SQLite Viewer",
				files.isEmpty() ? "No .json or .db files found in project" : files.size() + " data file" + (files.size() == 1 ? "" : "s") + " found");

		View root = M3Ui.inflate(act, R.layout.sheet_data_viewer_m3, null, false);
		sh.add(root, 4);

		MaterialCardView summaryCard = root.findViewById(R.id.dv_summary_card);
		M3Ui.styleCard(act, summaryCard, th, 14, false);
		TextView titleTv = root.findViewById(R.id.dv_summary_title);
		TextView subTv = root.findViewById(R.id.dv_summary_sub);
		titleTv.setTextColor(th.fg);
		subTv.setTextColor(th.muted);
		LinearLayout box = root.findViewById(R.id.dv_content_box);

		if (files.isEmpty()) {
			titleTv.setText("No data files found");
			subTv.setText("Add a .json config or .db / .sqlite database inside your project to inspect keys, edit rows, and run SQL.");
			sh.done("Close").show();
			return;
		}
		titleTv.setText("Project Data Files");
		subTv.setText("Tap any JSON or SQLite file to inspect or edit");

		for (final File f : files) {
			boolean sql = isSqliteFile(f);
			MaterialCardView card = new MaterialCardView(M3Ui.themedContext(act));
			M3Ui.styleCard(act, card, th, 12, false);
			card.setMinimumHeight(M3Ui.dp(act, 56));
			LinearLayout row = new LinearLayout(act);
			row.setOrientation(LinearLayout.VERTICAL);
			row.setPadding(M3Ui.dp(act, 14), M3Ui.dp(act, 10), M3Ui.dp(act, 14), M3Ui.dp(act, 10));

			TextView nm = new TextView(act);
			nm.setText((sql ? "SQLite · " : "JSON · ") + f.getName());
			nm.setTextColor(th.fg);
			nm.setTextSize(13.5f);
			nm.setTypeface(null, Typeface.BOLD);
			row.addView(nm);

			TextView sub = new TextView(act);
			sub.setText(Fs.rel(project, f) + " · " + StorageCleanerUi.formatBytes(f.length()));
			sub.setTextColor(th.muted);
			sub.setTextSize(11.5f);
			row.addView(sub);

			card.addView(row);
			card.setOnClickListener(v -> {
				if (sql) showSqlite(act, th, f);
				else showJson(act, th, f, () -> {
					if (onOpenInEditor != null) onOpenInEditor.onPick(f);
				});
			});
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
			lp.bottomMargin = M3Ui.dp(act, 8);
			box.addView(card, lp);
		}
		sh.done("Close").show();
	}

	static void showJson(final Activity act, final VTheme th, final File file, final Runnable onOpenInEditor) {
		String raw = Fs.read(file);
		final List<JsonEntry> all = parseJsonEntries(raw);
		final Sheet sh = new Sheet(act, th).title("JSON Viewer", file.getName() + " · " + all.size() + " nodes");

		View root = M3Ui.inflate(act, R.layout.sheet_data_viewer_m3, null, false);
		sh.add(root, 4);

		MaterialCardView summaryCard = root.findViewById(R.id.dv_summary_card);
		MaterialCardView queryCard = root.findViewById(R.id.dv_query_card);
		M3Ui.styleCard(act, summaryCard, th, 14, false);
		M3Ui.styleCard(act, queryCard, th, 14, false);
		queryCard.setVisibility(View.VISIBLE);

		TextView sTitle = root.findViewById(R.id.dv_summary_title);
		TextView sSub = root.findViewById(R.id.dv_summary_sub);
		sTitle.setText(file.getName());
		sTitle.setTextColor(th.fg);
		sSub.setText(all.size() + " parsed JSON nodes");
		sSub.setTextColor(th.muted);

		TextView qLbl = root.findViewById(R.id.dv_query_lbl);
		qLbl.setText("Filter Keys or Values");
		qLbl.setTextColor(th.accent);
		EditText search = root.findViewById(R.id.dv_query_input);
		search.setHint("Filter keys or values…");
		M3Ui.styleInput(act, search, th, 10);

		final LinearLayout box = root.findViewById(R.id.dv_content_box);
		final String[] q = {""};
		final Runnable[] render = new Runnable[1];
		render[0] = () -> {
			box.removeAllViews();
			int shown = 0;
			for (JsonEntry e : all) {
				if (q[0].length() > 0 && !(e.path.toLowerCase(Locale.ROOT).contains(q[0]) || e.valuePreview.toLowerCase(Locale.ROOT).contains(q[0]))) {
					continue;
				}
				if (shown++ >= 120) break;
				MaterialCardView row = new MaterialCardView(M3Ui.themedContext(act));
				M3Ui.styleCard(act, row, th, 12, false);
				LinearLayout inner = new LinearLayout(act);
				inner.setOrientation(LinearLayout.VERTICAL);
				inner.setPadding(M3Ui.dp(act, 12), M3Ui.dp(act, 8), M3Ui.dp(act, 12), M3Ui.dp(act, 8));

				TextView top = new TextView(act);
				top.setText(e.path + "  [" + e.type + "]");
				top.setTextColor(th.accent);
				top.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
				top.setTextSize(11);
				inner.addView(top);

				TextView val = new TextView(act);
				val.setText(e.valuePreview);
				val.setTextColor(th.fg);
				val.setTypeface(Typeface.MONOSPACE);
				val.setTextSize(12);
				inner.addView(val);

				row.addView(inner);
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
				lp.bottomMargin = M3Ui.dp(act, 6);
				box.addView(row, lp);
			}
			if (shown == 0) {
				TextView none = new TextView(act);
				none.setText("No matching JSON entries.");
				none.setTextColor(th.muted);
				none.setPadding(M3Ui.dp(act, 6), M3Ui.dp(act, 10), M3Ui.dp(act, 6), M3Ui.dp(act, 10));
				box.addView(none);
			}
		};

		search.addTextChangedListener(new TextWatcher() {
			public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
			public void onTextChanged(CharSequence s, int a, int b, int c) {
				q[0] = s.toString().trim().toLowerCase(Locale.ROOT);
				render[0].run();
			}
			public void afterTextChanged(Editable s) {}
		});
		render[0].run();

		if (onOpenInEditor != null) {
			MaterialButton rawBtn = root.findViewById(R.id.dv_open_raw_btn);
			rawBtn.setVisibility(View.VISIBLE);
			M3Ui.styleTonalButton(rawBtn, th);
			rawBtn.setOnClickListener(v -> {
				sh.dismiss();
				onOpenInEditor.run();
			});
		}
		sh.done("Close").show();
	}

	static void showSqlite(final Activity act, final VTheme th, final File file) {
		final Sheet sh = new Sheet(act, th).title("SQLite Inspector & Editor", file.getName());
		View root = M3Ui.inflate(act, R.layout.sheet_data_viewer_m3, null, false);
		sh.add(root, 4);

		MaterialCardView summaryCard = root.findViewById(R.id.dv_summary_card);
		MaterialCardView queryCard = root.findViewById(R.id.dv_query_card);
		M3Ui.styleCard(act, summaryCard, th, 14, false);
		M3Ui.styleCard(act, queryCard, th, 14, false);
		queryCard.setVisibility(View.VISIBLE);

		final TextView summaryTitle = root.findViewById(R.id.dv_summary_title);
		final TextView summarySub = root.findViewById(R.id.dv_summary_sub);
		summaryTitle.setTextColor(th.fg);
		summarySub.setTextColor(th.muted);

		TextView qLbl = root.findViewById(R.id.dv_query_lbl);
		qLbl.setText("Live SQL Query Runner");
		qLbl.setTextColor(th.accent);
		final EditText sqlInput = root.findViewById(R.id.dv_query_input);
		sqlInput.setHint("SELECT * FROM table LIMIT 20;");
		sqlInput.setMinLines(2);
		M3Ui.styleInput(act, sqlInput, th, 10);

		root.findViewById(R.id.dv_sql_actions).setVisibility(View.VISIBLE);
		MaterialButton runSqlBtn = root.findViewById(R.id.dv_run_sql_btn);
		MaterialButton addRowBtn = root.findViewById(R.id.dv_add_row_btn);
		M3Ui.styleFilledButton(runSqlBtn, th);
		M3Ui.styleTonalButton(addRowBtn, th);

		final TextView sqlResultTv = root.findViewById(R.id.dv_sql_result_tv);
		sqlResultTv.setTextColor(th.fg);
		sqlResultTv.setBackgroundColor(th.bg);

		HorizontalScrollView chipScroll = root.findViewById(R.id.dv_chip_scroll);
		final LinearLayout chipRow = root.findViewById(R.id.dv_chip_row);
		final LinearLayout rowsBox = root.findViewById(R.id.dv_content_box);

		final List<TableInfo> tables = new ArrayList<TableInfo>();
		final String[] activeName = {null};
		final Runnable[] reloadAll = new Runnable[1];

		final Runnable renderActiveTable = () -> {
			rowsBox.removeAllViews();
			TableInfo active = null;
			for (TableInfo t : tables) {
				if (t.name.equals(activeName[0])) {
					active = t;
					break;
				}
			}
			if (active == null && !tables.isEmpty()) {
				active = tables.get(0);
				activeName[0] = active.name;
			}
			if (active == null) {
				summaryTitle.setText("No user tables found");
				summarySub.setText("Use the SQL Query Runner above to CREATE TABLE and insert data.");
				return;
			}

			summaryTitle.setText("TABLE " + active.name + " (" + active.rowCount + " rows)");
			summarySub.setText("Columns: " + joinCols(active.columns) + " · Tap any row to edit or delete");

			List<RowRecord> records = fetchRowsWithIds(file, active.name, 80);
			if (records.isEmpty()) {
				MaterialCardView emCard = new MaterialCardView(M3Ui.themedContext(act));
				M3Ui.styleCard(act, emCard, th, 12, false);
				TextView em = new TextView(act);
				em.setText("(table has 0 rows — tap + Add Row above)");
				em.setTextColor(th.muted);
				em.setPadding(M3Ui.dp(act, 14), M3Ui.dp(act, 12), M3Ui.dp(act, 14), M3Ui.dp(act, 12));
				emCard.addView(em);
				rowsBox.addView(emCard);
				return;
			}

			final TableInfo fTable = active;
			for (int r = 0; r < records.size(); r++) {
				final RowRecord rec = records.get(r);
				StringBuilder sb = new StringBuilder();
				if (rec.rowId != null) sb.append("#").append(rec.rowId).append("  ·  ");
				for (int c = 0; c < fTable.columns.size() && c < rec.values.length; c++) {
					if (c > 0) sb.append("  |  ");
					sb.append(fTable.columns.get(c)).append(": ").append(rec.values[c]);
				}
				MaterialCardView rowCard = new MaterialCardView(M3Ui.themedContext(act));
				M3Ui.styleCard(act, rowCard, th, 12, false);
				rowCard.setMinimumHeight(M3Ui.dp(act, 48));

				TextView rv = new TextView(act);
				rv.setText(sb.toString());
				rv.setTextColor(th.fg);
				rv.setTypeface(Typeface.MONOSPACE);
				rv.setTextSize(11.5f);
				rv.setPadding(M3Ui.dp(act, 12), M3Ui.dp(act, 10), M3Ui.dp(act, 12), M3Ui.dp(act, 10));
				rowCard.addView(rv);

				rowCard.setOnClickListener(v -> showRowEditorSheet(act, th, file, fTable, rec, reloadAll[0]));
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
				lp.bottomMargin = M3Ui.dp(act, 6);
				rowsBox.addView(rowCard, lp);
			}
		};

		reloadAll[0] = () -> {
			tables.clear();
			tables.addAll(inspectSqlite(file, 80));
			chipRow.removeAllViews();
			if (tables.isEmpty()) {
				chipScroll.setVisibility(View.GONE);
				activeName[0] = null;
			} else {
				chipScroll.setVisibility(View.VISIBLE);
				boolean found = false;
				for (TableInfo t : tables) {
					if (t.name.equals(activeName[0])) {
						found = true;
						break;
					}
				}
				if (!found) activeName[0] = tables.get(0).name;
				if (sqlInput.getText().toString().trim().isEmpty()) {
					sqlInput.setText("SELECT * FROM \"" + activeName[0].replace("\"", "\"\"") + "\" LIMIT 25;");
				}
				for (final TableInfo t : tables) {
					Chip chip = M3Ui.makeChip(act, th, t.name + " (" + t.rowCount + ")", t.name.equals(activeName[0]), v -> {
						activeName[0] = t.name;
						sqlInput.setText("SELECT * FROM \"" + t.name.replace("\"", "\"\"") + "\" LIMIT 25;");
						reloadAll[0].run();
					});
					LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
					lp.rightMargin = M3Ui.dp(act, 6);
					chipRow.addView(chip, lp);
				}
			}
			renderActiveTable.run();
		};

		runSqlBtn.setOnClickListener(v -> {
			SqlResult res = runSqlQuery(file, sqlInput.getText().toString());
			sqlResultTv.setVisibility(View.VISIBLE);
			sqlResultTv.setTextColor(res.ok ? th.fg : th.error);
			StringBuilder out = new StringBuilder(res.message);
			if (res.ok && !res.columns.isEmpty()) {
				out.append("\n\n").append(joinCols(res.columns));
				for (int i = 0; i < Math.min(res.rows.size(), 25); i++) {
					out.append('\n');
					String[] row = res.rows.get(i);
					for (int c = 0; c < row.length; c++) {
						if (c > 0) out.append(" | ");
						out.append(row[c]);
					}
				}
				if (res.rows.size() > 25) out.append("\n… +").append(res.rows.size() - 25).append(" more rows");
			}
			sqlResultTv.setText(out.toString());
			reloadAll[0].run();
		});

		addRowBtn.setOnClickListener(v -> {
			TableInfo active = null;
			for (TableInfo t : tables) {
				if (t.name.equals(activeName[0])) {
					active = t;
					break;
				}
			}
			if (active == null) {
				Toast.makeText(act, "Select or create a table first", Toast.LENGTH_SHORT).show();
				return;
			}
			showRowEditorSheet(act, th, file, active, null, reloadAll[0]);
		});

		reloadAll[0].run();
		sh.done("Close").show();
	}

	private static void showRowEditorSheet(Activity act, VTheme th, File dbFile, TableInfo table, RowRecord existing, Runnable onChanged) {
		boolean isNew = existing == null;
		Sheet sh = new Sheet(act, th).title(
				isNew ? "Add Row to " + table.name : "Edit Row #" + (existing.rowId == null ? "?" : existing.rowId),
				table.name + " · Leave empty for NULL when blank (or enter value)");

		final Map<String, EditText> fieldMap = new LinkedHashMap<String, EditText>();
		for (int i = 0; i < table.columns.size(); i++) {
			String col = table.columns.get(i);
			String cur = (!isNew && i < existing.values.length) ? existing.values[i] : "";
			if ("NULL".equals(cur)) cur = "";

			TextView lbl = new TextView(act);
			lbl.setText(col);
			lbl.setTextColor(th.accent);
			lbl.setTextSize(12);
			lbl.setTypeface(null, Typeface.BOLD);
			sh.add(lbl, 2);

			EditText ed = sh.input(col + " (leave empty to skip/NULL)", cur);
			fieldMap.put(col, ed);
			sh.add(ed, 8);
		}

		if (!isNew && existing.rowId == null) {
			sh.message("This table uses WITHOUT ROWID; row-level edits require running an UPDATE/DELETE SQL query.");
			sh.done("Close").show();
			return;
		}

		MaterialButton saveBtn = new MaterialButton(M3Ui.themedContext(act));
		saveBtn.setText(isNew ? "Insert Row" : "Save Changes");
		saveBtn.setMinHeight(M3Ui.dp(act, 48));
		M3Ui.styleFilledButton(saveBtn, th);
		saveBtn.setOnClickListener(v -> {
			ContentValues cv = new ContentValues();
			for (Map.Entry<String, EditText> e : fieldMap.entrySet()) {
				String val = e.getValue().getText().toString();
				if (isNew && val.isEmpty()) continue;
				if (!isNew && val.equals("NULL")) cv.putNull(e.getKey());
				else cv.put(e.getKey(), val);
			}
			boolean ok = isNew
					? insertRow(dbFile, table.name, cv)
					: updateRowByRowId(dbFile, table.name, existing.rowId, cv);
			if (ok) {
				Toast.makeText(act, isNew ? "Row inserted" : "Row updated", Toast.LENGTH_SHORT).show();
				if (onChanged != null) onChanged.run();
				sh.dismiss();
			} else {
				Toast.makeText(act, "Failed to save row (check column constraints/types)", Toast.LENGTH_SHORT).show();
			}
		});
		sh.add(saveBtn, 8);

		if (!isNew) {
			MaterialButton delBtn = new MaterialButton(M3Ui.themedContext(act));
			delBtn.setText("Delete Row");
			delBtn.setMinHeight(M3Ui.dp(act, 48));
			M3Ui.styleFilledButton(delBtn, th, true);
			delBtn.setOnClickListener(v -> {
				if (deleteRowByRowId(dbFile, table.name, existing.rowId)) {
					Toast.makeText(act, "Row deleted", Toast.LENGTH_SHORT).show();
					if (onChanged != null) onChanged.run();
					sh.dismiss();
				} else {
					Toast.makeText(act, "Could not delete row", Toast.LENGTH_SHORT).show();
				}
			});
			sh.add(delBtn, 8);
		}
		sh.done("Cancel").show();
	}

	private static String joinCols(List<String> cols) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < cols.size(); i++) {
			if (i > 0) sb.append(", ");
			sb.append(cols.get(i));
		}
		return sb.toString();
	}
}
