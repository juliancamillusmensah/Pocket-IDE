package com.pockide.environment;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Interactive Jetpack Compose UI preview and property inspector.
 * Parses @Composable functions from Kotlin source into a visual tree, renders interactive
 * Material 3 preview widgets with Light/Dark and Phone/Tablet toggles, and writes property
 * edits back into the Kotlin source file.
 */
final class ComposePreviewUi {

	static final class CompNode {
		String kind;
		int line1;
		int callStart;
		int callEnd;
		String argsText = "";
		String text = "";
		int paddingDp = -1;
		int fontSp = -1;
		int bgColor = 0;
		int textColor = 0;
		int heightDp = -1;
		int widthDp = -1;
		boolean fillWidth;
		boolean fillSize;
		boolean bold;
		float weight;
		final ArrayList<CompNode> children = new ArrayList<CompNode>();
	}

	static final class CompFunc {
		String name;
		int line1;
		CompNode root;
	}

	private static final String[] WIDGETS = {
			"Scaffold", "Column", "Row", "Box", "Surface", "Card", "ElevatedCard", "LazyColumn",
			"TopAppBar", "CenterAlignedTopAppBar", "FloatingActionButton",
			"Text", "Button", "OutlinedButton", "TextButton",
			"TextField", "OutlinedTextField", "Switch", "Checkbox", "Slider",
			"Spacer", "HorizontalDivider", "Divider", "Icon", "Image"
	};

	private static final Pattern COMPOSABLE_FUN = Pattern.compile(
			"@Composable\\s+(?:private\\s+|internal\\s+|public\\s+)?fun\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\(");

	private ComposePreviewUi() {}

	static boolean hasComposable(String ktSrc) {
		return ktSrc != null && ktSrc.contains("@Composable");
	}

	static ArrayList<CompFunc> parseFunctions(String src) {
		ArrayList<CompFunc> out = new ArrayList<CompFunc>();
		if (src == null || src.length() == 0) return out;
		Matcher m = COMPOSABLE_FUN.matcher(src);
		while (m.find()) {
			CompFunc f = new CompFunc();
			f.name = m.group(1);
			f.line1 = lineOf(src, m.start());
			int parenOpen = m.end() - 1;
			int parenClose = matchBalanced(src, parenOpen, '(', ')');
			if (parenClose < 0) continue;
			int braceOpen = skipWs(src, parenClose + 1);
			if (braceOpen < src.length() && src.charAt(braceOpen) == ':') {
				while (braceOpen < src.length() && src.charAt(braceOpen) != '{') braceOpen++;
			}
			if (braceOpen >= src.length() || src.charAt(braceOpen) != '{') continue;
			int braceClose = matchBalanced(src, braceOpen, '{', '}');
			if (braceClose < 0) continue;
			CompNode container = new CompNode();
			container.kind = "Column";
			container.line1 = f.line1;
			container.fillWidth = true;
			parseBlock(src, braceOpen + 1, braceClose, container.children);
			f.root = container.children.size() == 1 ? container.children.get(0) : container;
			out.add(f);
		}
		return out;
	}

	private static void parseBlock(String src, int start, int end, List<CompNode> out) {
		int i = start;
		while (i < end) {
			char c = src.charAt(i);
			if (c == '/' && i + 1 < end && src.charAt(i + 1) == '/') {
				int nl = src.indexOf('\n', i + 2);
				i = nl < 0 ? end : nl + 1;
				continue;
			}
			if (c == '/' && i + 1 < end && src.charAt(i + 1) == '*') {
				int cl = src.indexOf("*/", i + 2);
				i = cl < 0 ? end : cl + 2;
				continue;
			}
			if (c == '"') {
				i = skipString(src, i, end);
				continue;
			}
			if (Character.isUpperCase(c) && (i == 0 || !isIdentChar(src.charAt(i - 1)))) {
				int j = i;
				while (j < end && isIdentChar(src.charAt(j))) j++;
				String ident = src.substring(i, j);
				if (isWidget(ident)) {
					int k = skipWs(src, j);
					int argsStart = -1, argsEnd = -1;
					if (k < end && src.charAt(k) == '(') {
						argsStart = k;
						argsEnd = matchBalanced(src, k, '(', ')');
						if (argsEnd < 0) {
							i = j;
							continue;
						}
						k = skipWs(src, argsEnd + 1);
					}
					int bodyStart = -1, bodyEnd = -1;
					if (k < end && src.charAt(k) == '{') {
						bodyStart = k;
						bodyEnd = matchBalanced(src, k, '{', '}');
						if (bodyEnd < 0) bodyEnd = end;
					}
					CompNode node = new CompNode();
					node.kind = ident;
					node.line1 = lineOf(src, i);
					node.callStart = i;
					node.callEnd = bodyEnd >= 0 ? bodyEnd + 1 : (argsEnd >= 0 ? argsEnd + 1 : j);
					if (argsStart >= 0 && argsEnd > argsStart) {
						node.argsText = src.substring(argsStart + 1, argsEnd);
						extractProps(node);
					}
					if (bodyStart >= 0 && bodyEnd > bodyStart) {
						parseBlock(src, bodyStart + 1, bodyEnd, node.children);
					}
					if ("Scaffold".equals(ident) && node.argsText.contains("topBar")) {
						extractNamedLambda(src, argsStart + 1, argsEnd, node.children);
					}
					out.add(node);
					i = node.callEnd;
					continue;
				}
				i = j;
				continue;
			}
			i++;
		}
	}

	private static void extractNamedLambda(String src, int from, int to, List<CompNode> kids) {
		int idx = src.indexOf("topBar", from);
		if (idx < 0 || idx >= to) return;
		int b = src.indexOf('{', idx);
		if (b < 0 || b >= to) return;
		int be = matchBalanced(src, b, '{', '}');
		if (be > b && be <= to) {
			ArrayList<CompNode> top = new ArrayList<CompNode>();
			parseBlock(src, b + 1, be, top);
			for (int k = top.size() - 1; k >= 0; k--) kids.add(0, top.get(k));
		}
	}

	private static void extractProps(CompNode n) {
		String a = n.argsText;
		if (a == null || a.length() == 0) return;
		Matcher mt = Pattern.compile("(?:text|title|label|placeholder)\\s*=\\s*\"([^\"]*)\"").matcher(a);
		if (mt.find()) {
			n.text = mt.group(1);
		} else {
			Matcher pos = Pattern.compile("^\\s*\"([^\"]*)\"").matcher(a);
			if (pos.find()) n.text = pos.group(1);
		}
		Matcher pad = Pattern.compile("\\.padding\\s*\\(\\s*(?:all\\s*=\\s*)?(\\d+)\\.dp").matcher(a);
		if (pad.find()) n.paddingDp = parseIntSafe(pad.group(1), -1);
		Matcher fs = Pattern.compile("fontSize\\s*=\\s*(\\d+)\\.sp").matcher(a);
		if (fs.find()) n.fontSp = parseIntSafe(fs.group(1), -1);
		Matcher ht = Pattern.compile("\\.height\\s*\\(\\s*(\\d+)\\.dp").matcher(a);
		if (ht.find()) n.heightDp = parseIntSafe(ht.group(1), -1);
		Matcher wd = Pattern.compile("\\.width\\s*\\(\\s*(\\d+)\\.dp").matcher(a);
		if (wd.find()) n.widthDp = parseIntSafe(wd.group(1), -1);
		Matcher bg = Pattern.compile("\\.background\\s*\\(\\s*Color\\s*\\(\\s*0x([0-9A-Fa-f]{6,8})").matcher(a);
		if (bg.find()) n.bgColor = parseColorHex(bg.group(1));
		Matcher tc = Pattern.compile("color\\s*=\\s*Color\\s*\\(\\s*0x([0-9A-Fa-f]{6,8})").matcher(a);
		if (tc.find()) n.textColor = parseColorHex(tc.group(1));
		Matcher wt = Pattern.compile("\\.weight\\s*\\(\\s*([0-9.]+)f?").matcher(a);
		if (wt.find()) {
			try {
				n.weight = Float.parseFloat(wt.group(1));
			} catch (NumberFormatException ignored) {}
		}
		n.fillWidth = a.contains("fillMaxWidth");
		n.fillSize = a.contains("fillMaxSize");
		n.bold = a.contains("FontWeight.Bold") || a.contains("FontWeight.SemiBold")
				|| a.contains("headline") || a.contains("titleLarge") || a.contains("titleMedium");
		if (n.fontSp < 0) {
			if (a.contains("headlineLarge")) n.fontSp = 28;
			else if (a.contains("headlineMedium")) n.fontSp = 24;
			else if (a.contains("titleLarge")) n.fontSp = 20;
			else if (a.contains("titleMedium")) n.fontSp = 16;
			else if (a.contains("bodySmall") || a.contains("labelSmall")) n.fontSp = 12;
		}
	}

	/** Applies edits from the property inspector back to the Kotlin source and returns updated source. */
	static String applyEdit(String src, CompNode node, String newText, int padDp, int fontSp, boolean fillWidth) {
		if (src == null || node == null || node.callStart < 0 || node.callEnd > src.length()) return src;
		String call = src.substring(node.callStart, node.callEnd);
		int pOpen = call.indexOf('(');
		if (pOpen < 0) {
			StringBuilder ins = new StringBuilder(node.kind).append("(");
			if (newText != null && newText.length() > 0) ins.append("text = \"").append(escapeKt(newText)).append("\", ");
			if (padDp >= 0 || fillWidth) {
				ins.append("modifier = Modifier");
				if (fillWidth) ins.append(".fillMaxWidth()");
				if (padDp >= 0) ins.append(".padding(").append(padDp).append(".dp)");
			}
			ins.append(")");
			String updatedCall = ins + call.substring(node.kind.length());
			return src.substring(0, node.callStart) + updatedCall + src.substring(node.callEnd);
		}
		int pClose = matchBalanced(call, pOpen, '(', ')');
		if (pClose < 0) return src;
		String args = call.substring(pOpen + 1, pClose);
		if (newText != null && !newText.equals(node.text)) {
			String esc = escapeKt(newText);
			if (args.matches("(?s).*\\b(text|title|label)\\s*=\\s*\"[^\"]*\".*")) {
				args = args.replaceFirst("(\\b(?:text|title|label)\\s*=\\s*\")([^\"]*)(\")", "$1" + Matcher.quoteReplacement(esc) + "$3");
			} else if (args.matches("(?s)^\\s*\"[^\"]*\".*")) {
				args = args.replaceFirst("^(\\s*\")([^\"]*)(\")", "$1" + Matcher.quoteReplacement(esc) + "$3");
			} else if (args.trim().isEmpty()) {
				args = "\"" + esc + "\"";
			} else {
				args = "text = \"" + esc + "\", " + args;
			}
		}
		if (padDp >= 0) {
			if (args.matches("(?s).*\\.padding\\s*\\([^)]*\\).*")) {
				args = args.replaceFirst("\\.padding\\s*\\([^)]*\\)", ".padding(" + padDp + ".dp)");
			} else if (args.contains("Modifier")) {
				args = args.replaceFirst("Modifier", "Modifier.padding(" + padDp + ".dp)");
			} else {
				args = appendArg(args, "modifier = Modifier.padding(" + padDp + ".dp)");
			}
		}
		if (fillWidth && !args.contains("fillMaxWidth")) {
			if (args.contains("Modifier")) {
				args = args.replaceFirst("Modifier", "Modifier.fillMaxWidth()");
			} else {
				args = appendArg(args, "modifier = Modifier.fillMaxWidth()");
			}
		} else if (!fillWidth && args.contains(".fillMaxWidth()")) {
			args = args.replace(".fillMaxWidth()", "");
		}
		if (fontSp > 0 && ("Text".equals(node.kind) || node.fontSp > 0)) {
			if (args.matches("(?s).*fontSize\\s*=\\s*\\d+\\.sp.*")) {
				args = args.replaceFirst("fontSize\\s*=\\s*\\d+\\.sp", "fontSize = " + fontSp + ".sp");
			} else {
				args = appendArg(args, "fontSize = " + fontSp + ".sp");
			}
		}
		String updatedCall = call.substring(0, pOpen + 1) + args + call.substring(pClose);
		return src.substring(0, node.callStart) + updatedCall + src.substring(node.callEnd);
	}

	private static String appendArg(String args, String extra) {
		String t = args.trim();
		if (t.isEmpty()) return extra;
		return t.endsWith(",") ? t + " " + extra : t + ", " + extra;
	}

	private static String escapeKt(String s) {
		return s.replace("\\", "\\\\").replace("\"", "\\\"");
	}

	interface SourceUpdateListener {
		void onApply(String updatedKt);
	}

	static void show(final Activity act, final VTheme th, final String fileName,
					 final String initialKt, final SourceUpdateListener listener) {
		final float d = act.getResources().getDisplayMetrics().density;
		final Sheet sh = new Sheet(act, th).title("Compose UI Preview",
				fileName + "  ·  Tap elements to inspect & edit");

		final String[] currentSrc = {initialKt != null ? initialKt : ""};
		final boolean[] darkPreview = {!th.light};
		final int[] viewportDp = {390};
		final int[] selectedFunc = {0};
		final CompNode[] selectedNode = {null};

		final HorizontalScrollView funcStrip = new HorizontalScrollView(act);
		funcStrip.setHorizontalScrollBarEnabled(false);
		final LinearLayout funcRow = new LinearLayout(act);
		funcStrip.addView(funcRow);
		sh.add(funcStrip, 4);

		// Controls row: viewport & theme
		HorizontalScrollView ctrlScroll = new HorizontalScrollView(act);
		ctrlScroll.setHorizontalScrollBarEnabled(false);
		final LinearLayout ctrlRow = new LinearLayout(act);
		ctrlRow.setGravity(Gravity.CENTER_VERTICAL);
		ctrlScroll.addView(ctrlRow);
		sh.add(ctrlScroll, 4);

		// Preview stage
		final FrameLayout stage = new FrameLayout(act);
		stage.setPadding((int) (10 * d), (int) (10 * d), (int) (10 * d), (int) (10 * d));
		GradientDrawable stageBg = new GradientDrawable();
		stageBg.setColor(VTheme.blend(th.bg, th.surface, 0.5f));
		stageBg.setCornerRadius(16 * d);
		stageBg.setStroke(Math.max(1, (int) d), th.border);
		stage.setBackground(stageBg);
		sh.add(stage, 6);

		// Inspector card
		final LinearLayout inspector = new LinearLayout(act);
		inspector.setOrientation(LinearLayout.VERTICAL);
		inspector.setPadding((int) (12 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));
		GradientDrawable inspBg = new GradientDrawable();
		inspBg.setColor(th.surface);
		inspBg.setCornerRadius(14 * d);
		inspBg.setStroke(Math.max(1, (int) d), th.border);
		inspector.setBackground(inspBg);
		sh.add(inspector, 6);

		final Runnable[] renderAll = {null};
		final Runnable[] rebuildControls = {null};

		final java.util.function.Consumer<CompNode> showInspector = node -> {
			inspector.removeAllViews();
			selectedNode[0] = node;
			if (node == null) {
				TextView hint = label(act, "Tap any element inside the preview frame to inspect or edit its properties.", 12, th.muted, false);
				inspector.addView(hint);
				return;
			}
			LinearLayout hdr = new LinearLayout(act);
			hdr.setGravity(Gravity.CENTER_VERTICAL);
			hdr.addView(label(act, node.kind + "  (line " + node.line1 + ")", 13, th.accent, true),
					new LinearLayout.LayoutParams(0, -2, 1f));
			if (node.weight > 0) hdr.addView(label(act, "weight " + node.weight, 11, th.muted, false));
			inspector.addView(hdr);

			final EditText textIn = sh.input("Text / Label", node.text);
			if ("Text".equals(node.kind) || "Button".equals(node.kind) || "OutlinedButton".equals(node.kind)
					|| "TextButton".equals(node.kind) || "TopAppBar".equals(node.kind)
					|| "CenterAlignedTopAppBar".equals(node.kind) || "TextField".equals(node.kind)
					|| "OutlinedTextField".equals(node.kind) || !node.text.isEmpty()) {
				inspector.addView(label(act, "Text", 11, th.muted, true));
				inspector.addView(textIn);
			}

			LinearLayout numRow = new LinearLayout(act);
			numRow.setGravity(Gravity.CENTER_VERTICAL);
			LinearLayout pCol = new LinearLayout(act);
			pCol.setOrientation(LinearLayout.VERTICAL);
			pCol.addView(label(act, "Padding (dp)", 11, th.muted, true));
			final EditText padIn = sh.input("e.g. 16", node.paddingDp >= 0 ? String.valueOf(node.paddingDp) : "");
			pCol.addView(padIn);
			numRow.addView(pCol, new LinearLayout.LayoutParams(0, -2, 1f));

			LinearLayout fCol = new LinearLayout(act);
			fCol.setOrientation(LinearLayout.VERTICAL);
			fCol.addView(label(act, "Font size (sp)", 11, th.muted, true));
			final EditText fontIn = sh.input("e.g. 16", node.fontSp > 0 ? String.valueOf(node.fontSp) : "");
			fCol.addView(fontIn);
			LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, -2, 1f);
			flp.leftMargin = (int) (8 * d);
			numRow.addView(fCol, flp);
			LinearLayout.LayoutParams nrlp = new LinearLayout.LayoutParams(-1, -2);
			nrlp.topMargin = (int) (6 * d);
			inspector.addView(numRow, nrlp);

			final CheckBox fillCb = new CheckBox(act);
			fillCb.setText("Modifier.fillMaxWidth()");
			fillCb.setTextColor(th.fg);
			fillCb.setChecked(node.fillWidth);
			fillCb.setMinimumHeight((int) (48 * d));
			inspector.addView(fillCb);

			TextView applyBtn = chip(act, th, d, "Apply edit to Kotlin", true);
			applyBtn.setOnClickListener(v -> {
				int pVal = parseIntSafe(padIn.getText().toString().trim(), -1);
				int fVal = parseIntSafe(fontIn.getText().toString().trim(), -1);
				String newTxt = textIn.getParent() != null ? textIn.getText().toString() : node.text;
				String updated = applyEdit(currentSrc[0], node, newTxt, pVal, fVal, fillCb.isChecked());
				if (!updated.equals(currentSrc[0])) {
					currentSrc[0] = updated;
					if (listener != null) listener.onApply(updated);
					Toast.makeText(act, "Updated " + node.kind + " in source", Toast.LENGTH_SHORT).show();
					renderAll[0].run();
				} else {
					Toast.makeText(act, "No change to apply", Toast.LENGTH_SHORT).show();
				}
			});
			LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
			alp.topMargin = (int) (8 * d);
			inspector.addView(applyBtn, alp);
		};

		renderAll[0] = () -> {
			funcRow.removeAllViews();
			stage.removeAllViews();
			ArrayList<CompFunc> funcs = parseFunctions(currentSrc[0]);
			if (funcs.isEmpty()) {
				TextView empty = label(act,
						"No @Composable functions detected yet. Add `@Composable fun MyScreen() { Column { Text(\"Hello\") } }` to preview.",
						13, th.muted, false);
				empty.setPadding((int) (12 * d), (int) (24 * d), (int) (12 * d), (int) (24 * d));
				stage.addView(empty);
				showInspector.accept(null);
				return;
			}
			if (selectedFunc[0] >= funcs.size()) selectedFunc[0] = 0;
			for (int idx = 0; idx < funcs.size(); idx++) {
				final int fi = idx;
				TextView c = chip(act, th, d, "@" + funcs.get(idx).name, idx == selectedFunc[0]);
				c.setOnClickListener(v -> {
					selectedFunc[0] = fi;
					selectedNode[0] = null;
					renderAll[0].run();
				});
				LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
				clp.rightMargin = (int) (6 * d);
				funcRow.addView(c, clp);
			}

			CompFunc active = funcs.get(selectedFunc[0]);
			int screenBg = darkPreview[0] ? 0xFF14171F : 0xFFFAF9FD;
			int screenFg = darkPreview[0] ? 0xFFF3F4F6 : 0xFF111827;
			int cardBg = darkPreview[0] ? 0xFF1E2432 : 0xFFFFFFFF;
			int pri = darkPreview[0] ? 0xFF818CF8 : 0xFF4F46E5;

			LinearLayout phone = new LinearLayout(act);
			phone.setOrientation(LinearLayout.VERTICAL);
			GradientDrawable phBg = new GradientDrawable();
			phBg.setColor(screenBg);
			phBg.setCornerRadius(14 * d);
			phBg.setStroke(Math.max(2, (int) (1.5f * d)), th.border);
			phone.setBackground(phBg);
			phone.setPadding((int) (2 * d), (int) (2 * d), (int) (2 * d), (int) (2 * d));

			View rendered = renderNode(act, active.root, d, screenFg, cardBg, pri, th.accent, selectedNode[0], n -> {
				selectedNode[0] = n;
				renderAll[0].run();
				showInspector.accept(n);
			});
			ScrollView phoneScroll = new ScrollView(act);
			phoneScroll.addView(rendered, new FrameLayout.LayoutParams(-1, -2));
			phone.addView(phoneScroll, new LinearLayout.LayoutParams(-1, (int) (320 * d)));

			int targetW = (int) (viewportDp[0] * d);
			int maxW = Math.max((int) (260 * d), act.getResources().getDisplayMetrics().widthPixels - (int) (64 * d));
			FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(Math.min(targetW, maxW), -2, Gravity.CENTER_HORIZONTAL);
			stage.addView(phone, flp);
			showInspector.accept(selectedNode[0]);
		};

		rebuildControls[0] = () -> {
			ctrlRow.removeAllViews();
			int[] widths = {320, 390, 680};
			String[] wLabels = {"Compact 320", "Phone 390", "Tablet 680"};
			for (int i = 0; i < widths.length; i++) {
				final int w = widths[i];
				TextView b = chip(act, th, d, wLabels[i], viewportDp[0] == w);
				b.setOnClickListener(v -> {
					viewportDp[0] = w;
					rebuildControls[0].run();
					renderAll[0].run();
				});
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
				lp.rightMargin = (int) (6 * d);
				ctrlRow.addView(b, lp);
			}
			TextView themeBtn = chip(act, th, d, darkPreview[0] ? "Dark UI" : "Light UI", false);
			themeBtn.setOnClickListener(v -> {
				darkPreview[0] = !darkPreview[0];
				rebuildControls[0].run();
				renderAll[0].run();
			});
			ctrlRow.addView(themeBtn);
		};

		rebuildControls[0].run();
		renderAll[0].run();
		sh.done("Close").show();
	}

	static View renderNode(final Context ctx, final CompNode n, float d,
						   int fg, int cardBg, int primary, int selColor,
						   CompNode selected, final java.util.function.Consumer<CompNode> onSelect) {
		View v;
		String k = n.kind;
		if ("Row".equals(k)) {
			LinearLayout row = new LinearLayout(ctx);
			row.setOrientation(LinearLayout.HORIZONTAL);
			row.setGravity(Gravity.CENTER_VERTICAL);
			for (CompNode kid : n.children) {
				View kv = renderNode(ctx, kid, d, fg, cardBg, primary, selColor, selected, onSelect);
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
						kid.weight > 0 ? 0 : (kid.widthDp > 0 ? (int) (kid.widthDp * d) : -2),
						kid.heightDp > 0 ? (int) (kid.heightDp * d) : -2,
						kid.weight);
				lp.rightMargin = (int) (6 * d);
				row.addView(kv, lp);
			}
			v = row;
		} else if ("Column".equals(k) || "LazyColumn".equals(k) || "Scaffold".equals(k)
				|| "Card".equals(k) || "ElevatedCard".equals(k) || "Surface".equals(k) || "Box".equals(k)) {
			LinearLayout col = new LinearLayout(ctx);
			col.setOrientation(LinearLayout.VERTICAL);
			for (CompNode kid : n.children) {
				View kv = renderNode(ctx, kid, d, fg, cardBg, primary, selColor, selected, onSelect);
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
						kid.fillWidth || kid.fillSize ? -1 : (kid.widthDp > 0 ? (int) (kid.widthDp * d) : -2),
						kid.heightDp > 0 ? (int) (kid.heightDp * d) : -2);
				lp.bottomMargin = (int) (6 * d);
				col.addView(kv, lp);
			}
			if ("Card".equals(k) || "ElevatedCard".equals(k) || "Surface".equals(k)) {
				GradientDrawable bg = new GradientDrawable();
				bg.setColor(n.bgColor != 0 ? n.bgColor : cardBg);
				bg.setCornerRadius(14 * d);
				bg.setStroke(Math.max(1, (int) d), 0x33888899);
				col.setBackground(bg);
				if (n.paddingDp < 0) col.setPadding((int) (12 * d), (int) (12 * d), (int) (12 * d), (int) (12 * d));
			}
			v = col;
		} else if ("TopAppBar".equals(k) || "CenterAlignedTopAppBar".equals(k)) {
			LinearLayout bar = new LinearLayout(ctx);
			bar.setOrientation(LinearLayout.HORIZONTAL);
			bar.setGravity("CenterAlignedTopAppBar".equals(k) ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
			bar.setBackgroundColor(n.bgColor != 0 ? n.bgColor : primary);
			bar.setPadding((int) (14 * d), (int) (12 * d), (int) (14 * d), (int) (12 * d));
			TextView t = new TextView(ctx);
			t.setText(n.text.isEmpty() ? "App Bar" : n.text);
			t.setTextColor(Color.WHITE);
			t.setTextSize(17);
			t.setTypeface(Typeface.DEFAULT_BOLD);
			bar.addView(t);
			v = bar;
		} else if ("Button".equals(k) || "OutlinedButton".equals(k) || "TextButton".equals(k) || "FloatingActionButton".equals(k)) {
			final TextView btn = new TextView(ctx);
			String labelTxt = n.text;
			if (labelTxt.isEmpty() && !n.children.isEmpty()) labelTxt = n.children.get(0).text;
			if (labelTxt.isEmpty()) labelTxt = "FloatingActionButton".equals(k) ? "+" : k;
			btn.setText(labelTxt);
			btn.setGravity(Gravity.CENTER);
			btn.setTypeface(Typeface.DEFAULT_BOLD);
			btn.setTextSize(n.fontSp > 0 ? n.fontSp : 14);
			btn.setPadding((int) (16 * d), (int) (10 * d), (int) (16 * d), (int) (10 * d));
			btn.setMinimumHeight((int) (44 * d));
			GradientDrawable bg = new GradientDrawable();
			bg.setCornerRadius("FloatingActionButton".equals(k) ? 16 * d : 20 * d);
			if ("OutlinedButton".equals(k)) {
				bg.setColor(Color.TRANSPARENT);
				bg.setStroke(Math.max(1, (int) d), primary);
				btn.setTextColor(primary);
			} else if ("TextButton".equals(k)) {
				bg.setColor(Color.TRANSPARENT);
				btn.setTextColor(primary);
			} else {
				bg.setColor(primary);
				btn.setTextColor(Color.WHITE);
			}
			btn.setBackground(bg);
			v = btn;
		} else if ("TextField".equals(k) || "OutlinedTextField".equals(k)) {
			EditText ed = new EditText(ctx);
			ed.setHint(n.text.isEmpty() ? "Enter text" : n.text);
			ed.setTextColor(fg);
			ed.setHintTextColor(0xFF8892A0);
			ed.setTextSize(14);
			ed.setPadding((int) (12 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));
			GradientDrawable bg = new GradientDrawable();
			bg.setColor("OutlinedTextField".equals(k) ? Color.TRANSPARENT : (0x188892A0));
			bg.setCornerRadius(10 * d);
			bg.setStroke(Math.max(1, (int) d), primary);
			ed.setBackground(bg);
			v = ed;
		} else if ("Switch".equals(k)) {
			Switch sw = new Switch(ctx);
			sw.setChecked(n.argsText.contains("true"));
			v = sw;
		} else if ("Checkbox".equals(k)) {
			CheckBox cb = new CheckBox(ctx);
			cb.setChecked(n.argsText.contains("true"));
			v = cb;
		} else if ("Slider".equals(k)) {
			SeekBar sb = new SeekBar(ctx);
			sb.setMax(100);
			sb.setProgress(50);
			v = sb;
		} else if ("HorizontalDivider".equals(k) || "Divider".equals(k)) {
			View dv = new View(ctx);
			dv.setBackgroundColor(0x338892A0);
			dv.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, (int) d)));
			v = dv;
		} else if ("Spacer".equals(k)) {
			View sp = new View(ctx);
			sp.setMinimumHeight((int) ((n.heightDp > 0 ? n.heightDp : 12) * d));
			sp.setMinimumWidth((int) ((n.widthDp > 0 ? n.widthDp : 12) * d));
			v = sp;
		} else if ("Icon".equals(k) || "Image".equals(k)) {
			TextView iv = new TextView(ctx);
			iv.setText("Image".equals(k) ? "🖼 Image" : "★");
			iv.setTextSize(18);
			iv.setTextColor(primary);
			iv.setGravity(Gravity.CENTER);
			iv.setPadding((int) (8 * d), (int) (8 * d), (int) (8 * d), (int) (8 * d));
			GradientDrawable bg = new GradientDrawable();
			bg.setColor(0x1F818CF8);
			bg.setCornerRadius(10 * d);
			iv.setBackground(bg);
			v = iv;
		} else {
			TextView tv = new TextView(ctx);
			tv.setText(n.text.isEmpty() ? "Text" : n.text);
			tv.setTextColor(n.textColor != 0 ? n.textColor : fg);
			tv.setTextSize(n.fontSp > 0 ? n.fontSp : 15);
			if (n.bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
			v = tv;
		}

		if (n.paddingDp >= 0) {
			int p = (int) (n.paddingDp * d);
			v.setPadding(p, p, p, p);
		}
		if (n.bgColor != 0 && !("Card".equals(k) || "ElevatedCard".equals(k) || "Surface".equals(k) || "TopAppBar".equals(k))) {
			v.setBackgroundColor(n.bgColor);
		}
		if (n == selected) {
			FrameLayout wrap = new FrameLayout(ctx);
			GradientDrawable selRing = new GradientDrawable();
			selRing.setColor(0x146366F1);
			selRing.setCornerRadius(8 * d);
			selRing.setStroke((int) (2 * d), selColor);
			wrap.setForeground(selRing);
			wrap.addView(v, new FrameLayout.LayoutParams(-1, -2));
			v = wrap;
		}
		if (onSelect != null && !(v instanceof EditText)) {
			v.setOnClickListener(view -> onSelect.accept(n));
		}
		return v;
	}

	private static boolean isWidget(String ident) {
		for (String w : WIDGETS) if (w.equals(ident)) return true;
		return false;
	}

	private static int matchBalanced(String s, int openIdx, char open, char close) {
		int depth = 0;
		for (int i = openIdx; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '"') {
				i = skipString(s, i, s.length()) - 1;
				continue;
			}
			if (c == open) depth++;
			else if (c == close) {
				depth--;
				if (depth == 0) return i;
			}
		}
		return -1;
	}

	private static int skipString(String s, int quoteIdx, int end) {
		int i = quoteIdx + 1;
		while (i < end) {
			char c = s.charAt(i);
			if (c == '\\') {
				i += 2;
				continue;
			}
			if (c == '"') return i + 1;
			i++;
		}
		return end;
	}

	private static int skipWs(String s, int i) {
		while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
		return i;
	}

	private static boolean isIdentChar(char c) {
		return Character.isLetterOrDigit(c) || c == '_';
	}

	private static int lineOf(String s, int pos) {
		int l = 1;
		for (int i = 0; i < pos && i < s.length(); i++) if (s.charAt(i) == '\n') l++;
		return l;
	}

	private static int parseIntSafe(String s, int fb) {
		try {
			return Integer.parseInt(s);
		} catch (Exception e) {
			return fb;
		}
	}

	private static int parseColorHex(String hex) {
		try {
			String h = hex.length() == 6 ? "FF" + hex : hex;
			return (int) Long.parseLong(h, 16);
		} catch (Exception e) {
			return 0;
		}
	}

	private static TextView label(Context c, String txt, int sp, int color, boolean bold) {
		TextView tv = new TextView(c);
		tv.setText(txt);
		tv.setTextSize(sp);
		tv.setTextColor(color);
		if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
		return tv;
	}

	private static TextView chip(Context c, VTheme th, float d, String txt, boolean active) {
		TextView b = label(c, txt, 12, active ? th.accent : th.fg, true);
		b.setGravity(Gravity.CENTER);
		b.setMinimumHeight((int) (48 * d));
		b.setPadding((int) (12 * d), (int) (8 * d), (int) (12 * d), (int) (8 * d));
		GradientDrawable g = new GradientDrawable();
		g.setColor(active ? ((0x22 << 24) | (th.accent & 0x00FFFFFF)) : th.surface);
		g.setCornerRadius(14 * d);
		g.setStroke(Math.max(1, (int) d), active ? th.accent : th.border);
		b.setBackground(g);
		return b;
	}
}
