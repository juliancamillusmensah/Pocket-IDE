package com.pockide.environment;

import android.app.Activity;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * JSON & SQLite File Viewer for inspecting local structured data right inside Pocket IDE.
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
				String escaped = tName.replace("\"", "\"\"");
				int count = 0;
				try (Cursor cc = db.rawQuery("SELECT COUNT(*) FROM \"" + escaped + "\"", null)) {
					if (cc.moveToFirst()) count = cc.getInt(0);
				}
				ArrayList<String> cols = new ArrayList<String>();
				ArrayList<String[]> rows = new ArrayList<String[]>();
				try (Cursor rc = db.rawQuery("SELECT * FROM \"" + escaped + "\" LIMIT " + Math.max(1, maxRowsPerTable), null)) {
					String[] colNames = rc.getColumnNames();
					Collections.addAll(cols, colNames);
					while (rc.moveToNext()) {
						String[] row = new String[colNames.length];
						for (int i = 0; i < colNames.length; i++) {
							int t = rc.getType(i);
							if (t == Cursor.FIELD_TYPE_NULL) row[i] = "NULL";
							else if (t == Cursor.FIELD_TYPE_BLOB) row[i] = "<BLOB " + rc.getBlob(i).length + "B>";
							else row[i] = rc.getString(i);
						}
						rows.add(row);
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

	static void showProjectPicker(final Activity act, final VTheme th, final File project, final FilePick onOpenInEditor) {
		if (project == null) return;
		List<File> files = findDataFiles(project);
		Sheet sh = new Sheet(act, th).title("JSON & SQLite Viewer",
				files.isEmpty() ? "No .json or .db files found in project" : files.size() + " data file" + (files.size() == 1 ? "" : "s") + " found");
		if (files.isEmpty()) {
			sh.message("Add a .json config or .db / .sqlite database inside your project to inspect its keys, tables, and rows.");
			sh.done("Close").show();
			return;
		}
		for (final File f : files) {
			boolean sql = isSqliteFile(f);
			sh.action(sql ? Ic.BOX : Ic.CODE, f.getName(), Fs.rel(project, f) + " · " + StorageCleanerUi.formatBytes(f.length()), false, () -> {
				if (sql) showSqlite(act, th, f);
				else showJson(act, th, f, () -> {
					if (onOpenInEditor != null) onOpenInEditor.onPick(f);
				});
			});
		}
		sh.done("Close").show();
	}

	static void showJson(final Activity act, final VTheme th, final File file, final Runnable onOpenInEditor) {
		String raw = Fs.read(file);
		final List<JsonEntry> all = parseJsonEntries(raw);
		final Sheet sh = new Sheet(act, th).title("JSON Viewer", file.getName() + " · " + all.size() + " nodes");

		EditText search = sh.input("Filter keys or values…", "");
		sh.add(search, 6);

		final LinearLayout box = new LinearLayout(act);
		box.setOrientation(LinearLayout.VERTICAL);
		sh.add(box, 8);

		final Runnable[] render = new Runnable[1];
		final String[] q = {""};
		render[0] = () -> {
			box.removeAllViews();
			int shown = 0;
			for (JsonEntry e : all) {
				if (q[0].length() > 0 && !(e.path.toLowerCase(Locale.ROOT).contains(q[0]) || e.valuePreview.toLowerCase(Locale.ROOT).contains(q[0]))) {
					continue;
				}
				if (shown++ >= 120) break;
				LinearLayout row = new LinearLayout(act);
				row.setOrientation(LinearLayout.VERTICAL);
				row.setPadding(dp(act, 10), dp(act, 7), dp(act, 10), dp(act, 7));
				row.setBackground(boxBg(act, th.surface, dp(act, 10), th.border));

				TextView top = new TextView(act);
				top.setText(e.path + "  [" + e.type + "]");
				top.setTextColor(th.accent);
				top.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
				top.setTextSize(11);
				row.addView(top);

				TextView val = new TextView(act);
				val.setText(e.valuePreview);
				val.setTextColor(th.fg);
				val.setTypeface(Typeface.MONOSPACE);
				val.setTextSize(12);
				row.addView(val);

				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
				lp.bottomMargin = dp(act, 5);
				box.addView(row, lp);
			}
			if (shown == 0) {
				TextView none = new TextView(act);
				none.setText("No matching JSON entries.");
				none.setTextColor(th.muted);
				none.setPadding(dp(act, 6), dp(act, 10), dp(act, 6), dp(act, 10));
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
			sh.action(Ic.EDIT, "Open Raw JSON in Editor", "Edit source text directly", false, onOpenInEditor);
		}
		sh.done("Close").show();
	}

	static void showSqlite(final Activity act, final VTheme th, final File file) {
		final List<TableInfo> tables = inspectSqlite(file, 80);
		final Sheet sh = new Sheet(act, th).title("SQLite Inspector", file.getName() + " · " + tables.size() + " table" + (tables.size() == 1 ? "" : "s"));

		if (tables.isEmpty()) {
			sh.message("No readable user tables found in this database.");
			sh.done("Close").show();
			return;
		}

		final LinearLayout rowsBox = new LinearLayout(act);
		rowsBox.setOrientation(LinearLayout.VERTICAL);
		final TableInfo[] active = {tables.get(0)};

		final Runnable renderTable = () -> {
			rowsBox.removeAllViews();
			TableInfo t = active[0];
			TextView hdr = new TextView(act);
			hdr.setText(t.name + " · " + t.rowCount + " total rows · Columns: " + joinCols(t.columns));
			hdr.setTextColor(th.accent);
			hdr.setTextSize(12);
			hdr.setTypeface(Typeface.DEFAULT_BOLD);
			hdr.setPadding(dp(act, 2), dp(act, 4), dp(act, 2), dp(act, 6));
			rowsBox.addView(hdr);

			if (t.rows.isEmpty()) {
				TextView em = new TextView(act);
				em.setText("(table has 0 rows)");
				em.setTextColor(th.muted);
				em.setPadding(dp(act, 6), dp(act, 8), dp(act, 6), dp(act, 8));
				rowsBox.addView(em);
				return;
			}
			for (int r = 0; r < t.rows.size(); r++) {
				String[] vals = t.rows.get(r);
				StringBuilder sb = new StringBuilder();
				for (int c = 0; c < t.columns.size() && c < vals.length; c++) {
					if (c > 0) sb.append("  |  ");
					sb.append(t.columns.get(c)).append(": ").append(vals[c]);
				}
				TextView rv = new TextView(act);
				rv.setText(sb.toString());
				rv.setTextColor(th.fg);
				rv.setTypeface(Typeface.MONOSPACE);
				rv.setTextSize(11.5f);
				rv.setPadding(dp(act, 10), dp(act, 8), dp(act, 10), dp(act, 8));
				rv.setBackground(boxBg(act, th.surface, dp(act, 10), th.border));
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
				lp.bottomMargin = dp(act, 5);
				rowsBox.addView(rv, lp);
			}
		};

		for (final TableInfo t : tables) {
			LinearLayout card = new LinearLayout(act);
			card.setGravity(Gravity.CENTER_VERTICAL);
			card.setPadding(dp(act, 12), dp(act, 9), dp(act, 12), dp(act, 9));
			card.setBackground(boxBg(act, th.surface, dp(act, 10), th.border));

			TextView nm = new TextView(act);
			nm.setText("TABLE " + t.name);
			nm.setTextColor(th.fg);
			nm.setTextSize(13);
			nm.setTypeface(Typeface.DEFAULT_BOLD);
			card.addView(nm, new LinearLayout.LayoutParams(0, -2, 1f));

			TextView cnt = new TextView(act);
			cnt.setText(t.rowCount + " rows");
			cnt.setTextColor(th.accent);
			cnt.setTextSize(11.5f);
			card.addView(cnt);

			card.setOnClickListener(v -> {
				active[0] = t;
				renderTable.run();
				Toast.makeText(act, "Viewing " + t.name, Toast.LENGTH_SHORT).show();
			});
			sh.add(card, 5);
		}

		sh.add(rowsBox, 10);
		renderTable.run();
		sh.done("Close").show();
	}

	private static String joinCols(List<String> cols) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < cols.size(); i++) {
			if (i > 0) sb.append(", ");
			sb.append(cols.get(i));
		}
		return sb.toString();
	}

	private static GradientDrawable boxBg(Activity act, int fill, int radPx, int stroke) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(radPx);
		if (stroke != 0) g.setStroke(Math.max(1, dp(act, 1)), stroke);
		return g;
	}

	private static int dp(Activity act, int v) {
		return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f);
	}
}
