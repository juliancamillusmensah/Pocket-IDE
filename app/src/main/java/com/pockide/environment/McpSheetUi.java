package com.pockide.environment;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Interactive MCP (Model Context Protocol) Hub:
 * - Manage connected MCP servers (enable/disable, test & sync tools, edit, remove)
 * - Add ANY type: HTTP/SSE link, mcpServers/servers JSON, single object/array, or npx/curl command
 * - Inspect discovered tools & run tools/call live, or export/save standard mcp.json
 */
final class McpSheetUi {
	private static final int TAB_SERVERS = 0, TAB_ADD = 1, TAB_EXPORT = 2;

	private McpSheetUi() {}

	static void show(final Activity act, final VTheme th, final File project, final Runnable onChanged) {
		try {
			android.content.Intent intent = new android.content.Intent(act, com.pockide.environment.mcp.ui.McpManagerActivity.class);
			intent.putExtra(com.pockide.environment.mcp.ui.McpManagerActivity.EXTRA_LIGHT_THEME, th != null && th.light);
			if (project != null) {
				intent.putExtra(com.pockide.environment.mcp.ui.McpManagerActivity.EXTRA_PROJECT_DIR, project.getAbsolutePath());
			}
			act.startActivity(intent);
			if (onChanged != null) onChanged.run();
			return;
		} catch (Throwable ignored) {}
		final Handler main = new Handler(Looper.getMainLooper());
		final Sheet sh = new Sheet(act, th).title("MCP Studio", "Connect HTTP, SSE, JSON & Bridge MCP tool servers");
		final int[] activeTab = {McpManager.load(act).isEmpty() ? TAB_ADD : TAB_SERVERS};

		HorizontalScrollView tabScroll = new HorizontalScrollView(act);
		tabScroll.setHorizontalScrollBarEnabled(false);
		LinearLayout tabRow = new LinearLayout(act);
		final TextView[] tabChips = new TextView[3];
		String[] labels = {"Servers", "Add Link / JSON", "Export JSON"};
		final LinearLayout content = new LinearLayout(act);
		content.setOrientation(LinearLayout.VERTICAL);
		final Runnable[] renderRef = new Runnable[1];

		for (int i = 0; i < labels.length; i++) {
			final int idx = i;
			TextView ch = chip(act, th, labels[i], idx == activeTab[0]);
			ch.setOnClickListener(v -> {
				activeTab[0] = idx;
				for (int k = 0; k < tabChips.length; k++) styleChip(act, th, tabChips[k], k == idx);
				if (renderRef[0] != null) renderRef[0].run();
			});
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(act, 8);
			tabChips[i] = ch;
			tabRow.addView(ch, lp);
		}
		tabScroll.addView(tabRow);
		sh.add(tabScroll, 4);
		sh.add(content, 8);

		renderRef[0] = () -> {
			content.removeAllViews();
			List<McpManager.McpServer> list = McpManager.load(act);
			tabChips[0].setText("Servers (" + list.size() + ")");
			if (activeTab[0] == TAB_SERVERS) {
				renderServersTab(act, th, main, content, list, renderRef[0], () -> {
					activeTab[0] = TAB_ADD;
					for (int k = 0; k < tabChips.length; k++) styleChip(act, th, tabChips[k], k == TAB_ADD);
					renderRef[0].run();
				}, onChanged);
			} else if (activeTab[0] == TAB_ADD) {
				renderAddTab(act, th, main, project, content, () -> {
					activeTab[0] = TAB_SERVERS;
					for (int k = 0; k < tabChips.length; k++) styleChip(act, th, tabChips[k], k == TAB_SERVERS);
					renderRef[0].run();
					if (onChanged != null) onChanged.run();
				});
			} else {
				renderExportTab(act, th, project, content, list);
			}
		};
		renderRef[0].run();
		sh.done("Close").show();
	}

	static void openUiUxAudit(final Activity act, final VTheme th, final File project, final String fileName, final String content) {
		try {
			android.content.Intent intent = new android.content.Intent(act, com.pockide.environment.mcp.ui.McpManagerActivity.class);
			intent.putExtra(com.pockide.environment.mcp.ui.McpManagerActivity.EXTRA_START_SCREEN,
					com.pockide.environment.mcp.ui.McpManagerActivity.SCREEN_AUDIT);
			intent.putExtra(com.pockide.environment.mcp.ui.McpManagerActivity.EXTRA_LIGHT_THEME, th != null && th.light);
			if (project != null) {
				intent.putExtra(com.pockide.environment.mcp.ui.McpManagerActivity.EXTRA_PROJECT_DIR, project.getAbsolutePath());
			}
			if (fileName != null && !fileName.isEmpty() && content != null && !content.isEmpty()) {
				intent.putExtra(com.pockide.environment.mcp.ui.McpManagerActivity.EXTRA_AUDIT_FILE_NAME, fileName);
				intent.putExtra(com.pockide.environment.mcp.ui.McpManagerActivity.EXTRA_AUDIT_FILE_CONTENT, content);
			}
			act.startActivity(intent);
		} catch (Throwable t) {
			Toast.makeText(act, "Could not open UI/UX Audit: " + t.getMessage(), Toast.LENGTH_SHORT).show();
		}
	}

	// ------------------------------------------------------------------ Tab 0: Servers

	private static void renderServersTab(Activity act, VTheme th, Handler main, LinearLayout box,
	                                     List<McpManager.McpServer> list, Runnable refresh, Runnable goAdd, Runnable onChanged) {
		if (list.isEmpty()) {
			LinearLayout empty = card(act, th.surface, th.border);
			empty.setGravity(Gravity.CENTER_HORIZONTAL);
			empty.setPadding(dp(act, 16), dp(act, 22), dp(act, 16), dp(act, 22));
			empty.addView(tv(act, "No MCP servers connected yet", 15, th.fg, true));
			TextView sub = tv(act, "Add any Streamable HTTP URL, SSE endpoint, or paste a standard mcpServers JSON block to extend the AI Agent.",
					12, th.muted, false);
			sub.setGravity(Gravity.CENTER);
			sub.setPadding(0, dp(act, 6), 0, dp(act, 12));
			empty.addView(sub);
			TextView addBtn = primaryBtn(act, th, "+ Add MCP Link or JSON");
			addBtn.setOnClickListener(v -> goAdd.run());
			empty.addView(addBtn, new LinearLayout.LayoutParams(-1, -2));
			box.addView(empty);
			return;
		}

		LinearLayout topRow = new LinearLayout(act);
		topRow.setGravity(Gravity.CENTER_VERTICAL);
		TextView summary = tv(act, McpManager.enabledCount(act) + " active · " + McpManager.totalToolCount(act) + " tools ready",
				12, th.accent, true);
		topRow.addView(summary, new LinearLayout.LayoutParams(0, -2, 1f));
		TextView syncAll = miniBtn(act, th, "Sync All", true, () -> {
			Toast.makeText(act, "Syncing enabled MCP servers…", Toast.LENGTH_SHORT).show();
			new Thread(() -> {
				int ok = 0;
				for (McpManager.McpServer s : McpManager.load(act)) {
					if (s.enabled && s.hasRemoteEndpoint()) {
						if (McpManager.connectAndDiscover(act, s).ok) ok++;
					}
				}
				final int doneOk = ok;
				main.post(() -> {
					Toast.makeText(act, "Synced " + doneOk + " MCP server(s)", Toast.LENGTH_SHORT).show();
					refresh.run();
					if (onChanged != null) onChanged.run();
				});
			}).start();
		});
		topRow.addView(syncAll);
		LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
		tlp.bottomMargin = dp(act, 8);
		box.addView(topRow, tlp);

		for (final McpManager.McpServer s : list) {
			LinearLayout c = card(act, th.surface, s.enabled ? alpha(th.accent, 0x55) : th.border);
			LinearLayout head = new LinearLayout(act);
			head.setGravity(Gravity.CENTER_VERTICAL);

			LinearLayout titleCol = new LinearLayout(act);
			titleCol.setOrientation(LinearLayout.VERTICAL);
			LinearLayout nameLine = new LinearLayout(act);
			nameLine.setGravity(Gravity.CENTER_VERTICAL);
			TextView nameTv = tv(act, s.name, 15, th.fg, true);
			nameTv.setSingleLine(true);
			nameTv.setEllipsize(TextUtils.TruncateAt.END);
			nameLine.addView(nameTv, new LinearLayout.LayoutParams(0, -2, 1f));

			TextView trBadge = badge(act, s.transport.toUpperCase(java.util.Locale.ROOT), th.accent);
			LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
			blp.leftMargin = dp(act, 6);
			nameLine.addView(trBadge, blp);
			titleCol.addView(nameLine);

			TextView epTv = tv(act, s.endpointSummary(), 11, th.muted, false);
			epTv.setSingleLine(true);
			epTv.setEllipsize(TextUtils.TruncateAt.END);
			epTv.setPadding(0, dp(act, 2), 0, 0);
			titleCol.addView(epTv);

			int stCol = "connected".equals(s.lastStatus) ? 0xFF34D399
					: "error".equals(s.lastStatus) ? th.error
					: "stdio_unbridged".equals(s.lastStatus) ? th.warn : th.muted;
			String stText = "connected".equals(s.lastStatus)
					? "Connected · " + s.tools.size() + " tools exposed to AI"
					: "error".equals(s.lastStatus)
					? "Error: " + s.lastError
					: "stdio_unbridged".equals(s.lastStatus)
					? "Stdio config · add Bridge URL to invoke on phone"
					: "Saved · tap Sync to discover tools";
			TextView stTv = tv(act, stText, 11, stCol, true);
			stTv.setPadding(0, dp(act, 4), 0, 0);
			titleCol.addView(stTv);
			head.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));

			Switch sw = new Switch(act);
			sw.setChecked(s.enabled);
			sw.setMinimumWidth(dp(act, 48));
			sw.setMinimumHeight(dp(act, 48));
			sw.setOnCheckedChangeListener((b, isChecked) -> {
				s.enabled = isChecked;
				McpManager.upsert(act, s);
				refresh.run();
				if (onChanged != null) onChanged.run();
			});
			head.addView(sw);
			c.addView(head);

			HorizontalScrollView actsScroll = new HorizontalScrollView(act);
			actsScroll.setHorizontalScrollBarEnabled(false);
			LinearLayout acts = new LinearLayout(act);
			acts.setPadding(0, dp(act, 8), 0, 0);

			acts.addView(miniBtn(act, th, "Sync Tools", true, () -> {
				Toast.makeText(act, "Connecting to " + s.name + "…", Toast.LENGTH_SHORT).show();
				new Thread(() -> {
					McpManager.ConnectResult r = McpManager.connectAndDiscover(act, s);
					main.post(() -> {
						Toast.makeText(act, s.name + ": " + r.message, Toast.LENGTH_LONG).show();
						refresh.run();
						if (onChanged != null) onChanged.run();
					});
				}).start();
			}));
			addSpacer(act, acts, 6);
			if (!s.tools.isEmpty()) {
				acts.addView(miniBtn(act, th, "Tools (" + s.tools.size() + ")", false, () ->
						showToolsInspector(act, th, main, s)));
				addSpacer(act, acts, 6);
			}
			acts.addView(miniBtn(act, th, "Edit", false, () ->
					showEditDialog(act, th, s, () -> {
						refresh.run();
						if (onChanged != null) onChanged.run();
					})));
			addSpacer(act, acts, 6);
			acts.addView(miniBtn(act, th, "Delete", false, () -> {
				McpManager.remove(act, s.id);
				Toast.makeText(act, "Removed " + s.name, Toast.LENGTH_SHORT).show();
				refresh.run();
				if (onChanged != null) onChanged.run();
			}));
			actsScroll.addView(acts);
			c.addView(actsScroll);

			LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
			clp.bottomMargin = dp(act, 10);
			box.addView(c, clp);
		}
	}

	// ------------------------------------------------------------------ Tab 1: Add Link / Any JSON

	private static void renderAddTab(Activity act, VTheme th, Handler main, File project, LinearLayout box, Runnable onImported) {
		box.addView(tv(act, "Paste ANY MCP Link, JSON Config, or Command", 13, th.accent, true));
		TextView hint = tv(act, "Supports HTTP/SSE URLs, Claude/Cursor {\"mcpServers\":{...}}, VS Code {\"servers\":{...}}, arrays, single objects, or curl/npx commands.",
				11, th.muted, false);
		hint.setPadding(0, dp(act, 2), 0, dp(act, 8));
		box.addView(hint);

		final EditText nameIn = input(act, th, "Optional label (auto-detected if blank)", "");
		final EditText rawIn = input(act, th, "https://mcp.context7.com/mcp  OR  { \"mcpServers\": { ... } }", "");
		rawIn.setSingleLine(false);
		rawIn.setMinLines(4);
		rawIn.setMaxLines(8);
		rawIn.setTypeface(Typeface.MONOSPACE);
		rawIn.setTextSize(12);
		rawIn.setGravity(Gravity.TOP | Gravity.START);

		final EditText headersIn = input(act, th, "Optional headers (JSON or Key: Value per line)", "");
		headersIn.setSingleLine(false);
		headersIn.setMinLines(2);
		headersIn.setTypeface(Typeface.MONOSPACE);
		headersIn.setTextSize(12);

		LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
		flp.bottomMargin = dp(act, 8);
		box.addView(nameIn, flp);
		box.addView(rawIn, flp);
		box.addView(headersIn, flp);

		HorizontalScrollView utilScroll = new HorizontalScrollView(act);
		utilScroll.setHorizontalScrollBarEnabled(false);
		LinearLayout utilRow = new LinearLayout(act);
		utilRow.addView(miniBtn(act, th, "Paste Clipboard", false, () -> {
			ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
			if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
				CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(act);
				if (cs != null) rawIn.setText(cs.toString());
			} else {
				Toast.makeText(act, "Clipboard is empty", Toast.LENGTH_SHORT).show();
			}
		}));
		if (project != null) {
			addSpacer(act, utilRow, 6);
			utilRow.addView(miniBtn(act, th, "Import project .json", false, () -> {
				ArrayList<File> all = new ArrayList<File>();
				Fs.walk(project, all, false, 1500);
				ArrayList<File> jsons = new ArrayList<File>();
				for (File f : all) {
					if (f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".json")) jsons.add(f);
				}
				if (jsons.isEmpty()) {
					Toast.makeText(act, "No .json files found in project", Toast.LENGTH_SHORT).show();
					return;
				}
				Sheet pick = new Sheet(act, th).title("Import MCP JSON", "Select a JSON file in " + project.getName());
				for (final File jf : jsons) {
					String rel = Fs.rel(project, jf);
					pick.action(Ic.CODE, jf.getName(), rel, false, () -> rawIn.setText(Fs.read(jf)));
				}
				pick.done("Cancel").show();
			}));
		}
		utilScroll.addView(utilRow);
		box.addView(utilScroll, flp);

		TextView addBtn = primaryBtn(act, th, "Import & Connect MCP");
		addBtn.setOnClickListener(v -> {
			McpManager.ParseResult pr = McpManager.parseFlexible(rawIn.getText().toString(), nameIn.getText().toString());
			if (!pr.error.isEmpty() || pr.servers.isEmpty()) {
				Toast.makeText(act, pr.error.isEmpty() ? "Nothing to import" : pr.error, Toast.LENGTH_LONG).show();
				return;
			}
			Map<String, String> extraHeaders = McpManager.parseHeadersText(headersIn.getText().toString());
			for (McpManager.McpServer s : pr.servers) {
				if (!extraHeaders.isEmpty()) s.headers.putAll(extraHeaders);
				McpManager.upsert(act, s);
			}
			Toast.makeText(act, "Added " + pr.servers.size() + " MCP server(s) · discovering tools…", Toast.LENGTH_SHORT).show();
			final ArrayList<McpManager.McpServer> imported = new ArrayList<McpManager.McpServer>(pr.servers);
			new Thread(() -> {
				for (McpManager.McpServer s : imported) {
					if (s.hasRemoteEndpoint()) McpManager.connectAndDiscover(act, s);
				}
				main.post(onImported);
			}).start();
		});
		box.addView(addBtn, flp);

		TextView pl = tv(act, "QUICK MCP PRESETS", 11, th.muted, true);
		pl.setLetterSpacing(0.08f);
		pl.setPadding(0, dp(act, 8), 0, dp(act, 6));
		box.addView(pl);

		for (final McpManager.Preset p : McpManager.PRESETS) {
			LinearLayout pc = card(act, th.surface, th.border);
			pc.addView(tv(act, p.title, 14, th.fg, true));
			TextView ps = tv(act, p.subtitle + "\n" + p.url, 11, th.muted, false);
			ps.setPadding(0, dp(act, 2), 0, 0);
			pc.addView(ps);
			pc.setOnClickListener(v -> {
				nameIn.setText(p.title);
				rawIn.setText(p.url);
				headersIn.setText(p.headersHint);
				Toast.makeText(act, "Loaded preset '" + p.title + "' — tap Import & Connect", Toast.LENGTH_SHORT).show();
			});
			LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
			plp.bottomMargin = dp(act, 8);
			box.addView(pc, plp);
		}
	}

	// ------------------------------------------------------------------ Tab 2: Export JSON

	private static void renderExportTab(Activity act, VTheme th, File project, LinearLayout box, List<McpManager.McpServer> list) {
		final String json = McpManager.exportConfigJson(list);
		box.addView(tv(act, "Standard mcpServers JSON (portable with Claude, Cursor, VS Code)", 12, th.muted, false));
		TextView codeTv = new TextView(act);
		codeTv.setText(json);
		codeTv.setTypeface(Typeface.MONOSPACE);
		codeTv.setTextSize(11.5f);
		codeTv.setTextColor(th.fg);
		codeTv.setTextIsSelectable(true);
		codeTv.setPadding(dp(act, 12), dp(act, 10), dp(act, 12), dp(act, 10));
		codeTv.setBackground(boxBg(act, th.bg, 12, th.border));
		LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
		clp.topMargin = dp(act, 8);
		clp.bottomMargin = dp(act, 10);
		box.addView(codeTv, clp);

		LinearLayout row = new LinearLayout(act);
		TextView copy = primaryBtn(act, th, "Copy mcp.json");
		copy.setOnClickListener(v -> {
			ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
			if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("mcp.json", json));
			Toast.makeText(act, "Copied MCP JSON", Toast.LENGTH_SHORT).show();
		});
		row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
		if (project != null) {
			addSpacer(act, row, 8);
			TextView saveProj = miniBtn(act, th, "Save mcp.json", false, () -> {
				Fs.write(new File(project, "mcp.json"), json);
				Toast.makeText(act, "Saved mcp.json in " + project.getName(), Toast.LENGTH_SHORT).show();
			});
			saveProj.setMinimumHeight(dp(act, 48));
			row.addView(saveProj);
		}
		box.addView(row);
	}

	// ------------------------------------------------------------------ Inspect / Run & Edit

	private static void showToolsInspector(Activity act, VTheme th, Handler main, final McpManager.McpServer s) {
		Sheet ts = new Sheet(act, th).title(s.name + " Tools", s.tools.size() + " discovered MCP tools");
		for (final McpManager.McpTool t : s.tools) {
			ts.action(Ic.CODE, t.name,
					t.description.isEmpty() ? t.inputSchemaJson : t.description,
					false, () -> showToolRunner(act, th, main, s, t));
		}
		ts.done("Close").show();
	}

	private static void showToolRunner(Activity act, VTheme th, Handler main, final McpManager.McpServer s, final McpManager.McpTool t) {
		Sheet rs = new Sheet(act, th).title("Run " + t.name, "MCP Server: " + s.name);
		if (!t.description.isEmpty()) rs.message(t.description);
		rs.label("Input Schema");
		TextView sc = tv(act, t.inputSchemaJson, 11, th.muted, false);
		sc.setTypeface(Typeface.MONOSPACE);
		sc.setPadding(dp(act, 10), dp(act, 8), dp(act, 10), dp(act, 8));
		sc.setBackground(boxBg(act, th.bg, 10, th.border));
		rs.add(sc, 4);

		rs.label("Arguments JSON");
		final EditText argsIn = rs.input("{\"query\":\"...\"}", "{}");
		argsIn.setSingleLine(false);
		argsIn.setMinLines(3);
		argsIn.setTypeface(Typeface.MONOSPACE);
		argsIn.setTextSize(12);
		rs.add(argsIn, 4);

		final TextView outTv = tv(act, "", 12, th.fg, false);
		outTv.setTypeface(Typeface.MONOSPACE);
		outTv.setTextIsSelectable(true);
		outTv.setPadding(dp(act, 10), dp(act, 8), dp(act, 10), dp(act, 8));
		outTv.setBackground(boxBg(act, th.bg, 10, th.border));
		outTv.setVisibility(View.GONE);
		rs.add(outTv, 8);

		rs.buttons("Close", "Execute Tool", () -> {
			JSONObject args;
			try {
				String raw = argsIn.getText().toString().trim();
				args = new JSONObject(raw.isEmpty() ? "{}" : raw);
			} catch (Exception e) {
				Toast.makeText(act, "Invalid JSON arguments", Toast.LENGTH_SHORT).show();
				return false;
			}
			outTv.setVisibility(View.VISIBLE);
			outTv.setTextColor(th.accent);
			outTv.setText("Calling " + t.name + "…");
			new Thread(() -> {
				try {
					String out = McpManager.callTool(s, t.name, args);
					main.post(() -> {
						outTv.setTextColor(th.fg);
						outTv.setText(out);
					});
				} catch (Exception e) {
					main.post(() -> {
						outTv.setTextColor(th.error);
						outTv.setText("Error: " + e.getMessage());
					});
				}
			}).start();
			return false;
		}).show();
	}

	private static void showEditDialog(Activity act, VTheme th, final McpManager.McpServer s, final Runnable onSaved) {
		Sheet es = new Sheet(act, th).title("Edit MCP Server", s.name);
		es.label("Display Name");
		final EditText nameIn = es.input("Name", s.name);
		es.add(nameIn, 4);
		es.label("Endpoint URL (HTTP / SSE, or Bridge URL for Stdio)");
		final EditText urlIn = es.input("https://...", s.url);
		es.add(urlIn, 4);
		es.label("Transport (http | sse | stdio)");
		final EditText trIn = es.input("http", s.transport);
		es.add(trIn, 4);
		es.label("Headers (JSON or Key: Value)");
		final EditText hdIn = es.input("{\"Authorization\":\"Bearer ...\"}", s.headersAsJsonText());
		hdIn.setSingleLine(false);
		hdIn.setMinLines(2);
		hdIn.setTypeface(Typeface.MONOSPACE);
		hdIn.setTextSize(12);
		es.add(hdIn, 4);

		es.buttons("Cancel", "Save", () -> {
			String nm = nameIn.getText().toString().trim();
			if (!nm.isEmpty()) s.name = nm;
			s.url = urlIn.getText().toString().trim();
			String tr = trIn.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
			if (McpManager.TRANSPORT_SSE.equals(tr) || McpManager.TRANSPORT_STDIO.equals(tr) || McpManager.TRANSPORT_HTTP.equals(tr)) {
				s.transport = tr;
			}
			s.headers.clear();
			s.headers.putAll(McpManager.parseHeadersText(hdIn.getText().toString()));
			McpManager.upsert(act, s);
			onSaved.run();
			return true;
		}).show();
	}

	// ------------------------------------------------------------------ styling helpers

	private static LinearLayout card(Activity act, int fill, int stroke) {
		LinearLayout l = new LinearLayout(act);
		l.setOrientation(LinearLayout.VERTICAL);
		l.setPadding(dp(act, 14), dp(act, 12), dp(act, 14), dp(act, 12));
		l.setBackground(boxBg(act, fill, 16, stroke));
		return l;
	}

	private static TextView tv(Activity act, String t, int sp, int col, boolean bold) {
		TextView v = new TextView(act);
		v.setText(t);
		v.setTextSize(sp);
		v.setTextColor(col);
		if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
		return v;
	}

	private static TextView badge(Activity act, String t, int col) {
		TextView v = tv(act, t, 10, col, true);
		v.setPadding(dp(act, 7), dp(act, 2), dp(act, 7), dp(act, 2));
		v.setBackground(boxBg(act, alpha(col, 0x26), 8, alpha(col, 0x55)));
		return v;
	}

	private static EditText input(Activity act, VTheme th, String hint, String value) {
		EditText e = new EditText(act);
		e.setHint(hint);
		e.setText(value);
		e.setTextColor(th.fg);
		e.setHintTextColor(th.muted);
		e.setTextSize(13);
		e.setSingleLine(true);
		e.setPadding(dp(act, 12), dp(act, 10), dp(act, 12), dp(act, 10));
		e.setBackground(boxBg(act, th.surface, 12, th.border));
		return e;
	}

	private static TextView primaryBtn(Activity act, VTheme th, String label) {
		TextView v = new TextView(act);
		v.setText(label);
		v.setTextColor(th.onAccent);
		v.setTextSize(13.5f);
		v.setTypeface(Typeface.DEFAULT_BOLD);
		v.setGravity(Gravity.CENTER);
		v.setMinHeight(dp(act, 48));
		v.setPadding(dp(act, 16), dp(act, 10), dp(act, 16), dp(act, 10));
		GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
				new int[]{VTheme.blend(th.accent, 0xFFFFFFFF, 0.22f), th.accent});
		g.setCornerRadius(dp(act, 16));
		v.setBackground(g);
		return v;
	}

	private static TextView miniBtn(Activity act, VTheme th, String label, boolean accent, final Runnable onClick) {
		TextView t = new TextView(act);
		t.setText(label);
		t.setTextSize(12);
		t.setTypeface(Typeface.DEFAULT_BOLD);
		t.setGravity(Gravity.CENTER);
		t.setMinHeight(dp(act, 48));
		t.setPadding(dp(act, 14), dp(act, 6), dp(act, 14), dp(act, 6));
		t.setTextColor(accent ? th.onAccent : th.fg);
		GradientDrawable mask = boxBg(act, 0xFFFFFFFF, 14, 0);
		GradientDrawable bg = boxBg(act, accent ? th.accent : th.bg, 14, accent ? 0 : th.border);
		t.setBackground(new RippleDrawable(ColorStateList.valueOf(th.ripple), bg, mask));
		t.setOnClickListener(v -> onClick.run());
		return t;
	}

	private static TextView chip(Activity act, VTheme th, String label, boolean on) {
		TextView t = new TextView(act);
		t.setText(label);
		t.setTextSize(12);
		t.setGravity(Gravity.CENTER);
		t.setMinHeight(dp(act, 48));
		t.setPadding(dp(act, 14), dp(act, 8), dp(act, 14), dp(act, 8));
		styleChip(act, th, t, on);
		return t;
	}

	private static void styleChip(Activity act, VTheme th, TextView t, boolean on) {
		t.setTextColor(on ? th.onAccent : th.fg);
		t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
		t.setBackground(boxBg(act, on ? th.accent : th.surface, 18, on ? 0 : th.border));
	}

	private static GradientDrawable boxBg(Activity act, int fill, int radDp, int stroke) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(dp(act, radDp));
		if (stroke != 0) g.setStroke(Math.max(1, dp(act, 1)), stroke);
		return g;
	}

	private static void addSpacer(Activity act, LinearLayout row, int dpWidth) {
		View sp = new View(act);
		row.addView(sp, new LinearLayout.LayoutParams(dp(act, dpWidth), 1));
	}

	private static int alpha(int color, int a) {
		return (a << 24) | (color & 0x00FFFFFF);
	}

	private static int dp(Activity act, int v) {
		return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f);
	}
}
