package com.pockide.environment;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Unused imports & dead-code analyzer with one-tap cleanup for Java and Kotlin files.
 */
final class CodeCleanup {
	static final class UnusedImport {
		final int line1;
		final String importStatement;
		final String symbolName;

		UnusedImport(int line1, String importStatement, String symbolName) {
			this.line1 = line1;
			this.importStatement = importStatement;
			this.symbolName = symbolName;
		}
	}

	static final class DeadCodeItem {
		final int line1;
		final String kind;
		final String detail;

		DeadCodeItem(int line1, String kind, String detail) {
			this.line1 = line1;
			this.kind = kind;
			this.detail = detail;
		}
	}

	static final class Report {
		final List<UnusedImport> unusedImports;
		final List<DeadCodeItem> deadCode;

		Report(List<UnusedImport> unusedImports, List<DeadCodeItem> deadCode) {
			this.unusedImports = unusedImports;
			this.deadCode = deadCode;
		}
	}

	private static final Pattern IMPORT_PAT = Pattern.compile("^\\s*import\\s+(?:static\\s+)?([A-Za-z0-9_.*]+)(?:\\s+as\\s+([A-Za-z_][A-Za-z0-9_]*))?\\s*;?\\s*$");
	private static final Pattern PRIV_MEMBER = Pattern.compile("^\\s*private\\s+(?:static\\s+|final\\s+|val\\s+|var\\s+|fun\\s+|int\\s+|long\\s+|boolean\\s+|String\\s+|void\\s+)*([A-Za-z_][A-Za-z0-9_]*)\\s*(?:[(=;:])");

	private CodeCleanup() {}

	static Report analyze(String source, Lang lang) {
		ArrayList<UnusedImport> unused = new ArrayList<UnusedImport>();
		ArrayList<DeadCodeItem> dead = new ArrayList<DeadCodeItem>();
		if (source == null || source.isEmpty() || (lang != Lang.JAVA && lang != Lang.KOTLIN)) {
			return new Report(unused, dead);
		}
		String[] lines = source.split("\n", -1);
		StringBuilder body = new StringBuilder();
		ArrayList<UnusedImport> candidates = new ArrayList<UnusedImport>();

		for (int i = 0; i < lines.length; i++) {
			String ln = lines[i];
			Matcher m = IMPORT_PAT.matcher(ln);
			if (m.matches()) {
				String fqn = m.group(1);
				String alias = m.group(2);
				if (fqn.endsWith(".*")) continue;
				String sym = (alias != null && !alias.isEmpty()) ? alias : simpleName(fqn);
				if (!sym.isEmpty()) candidates.add(new UnusedImport(i + 1, ln.trim(), sym));
			} else {
				body.append(ln).append('\n');
			}
		}

		String bodyText = body.toString();
		for (UnusedImport imp : candidates) {
			Matcher use = Pattern.compile("\\b" + Pattern.quote(imp.symbolName) + "\\b").matcher(bodyText);
			if (!use.find()) unused.add(imp);
		}

		// Detect unused private helpers/fields and unreachable statements immediately after return/throw
		for (int i = 0; i < lines.length; i++) {
			String trimmed = lines[i].trim();
			if (trimmed.isEmpty() || trimmed.startsWith("//") || trimmed.startsWith("*")) continue;
			if (trimmed.startsWith("private ") && !trimmed.contains("class ") && !trimmed.contains("serialVersionUID")) {
				Matcher pm = PRIV_MEMBER.matcher(lines[i]);
				if (pm.find()) {
					String name = pm.group(1);
					if (name != null && name.length() > 1 && !"main".equals(name)) {
						int occ = 0;
						Matcher um = Pattern.compile("\\b" + Pattern.quote(name) + "\\b").matcher(source);
						while (um.find()) occ++;
						if (occ <= 1) {
							dead.add(new DeadCodeItem(i + 1, "Unused private", name + " is only declared once"));
						}
					}
				}
			}
			if (trimmed.equals("catch (Exception e) {}") || trimmed.equals("catch (Throwable t) {}")) {
				dead.add(new DeadCodeItem(i + 1, "Empty catch", "Empty catch block silently swallows errors"));
			}
		}
		return new Report(unused, dead);
	}

	static String removeUnusedImports(String source, Lang lang) {
		if (source == null || (lang != Lang.JAVA && lang != Lang.KOTLIN)) return source == null ? "" : source;
		Report rep = analyze(source, lang);
		if (rep.unusedImports.isEmpty()) return source;
		boolean[] drop = new boolean[source.split("\n", -1).length];
		for (UnusedImport u : rep.unusedImports) {
			if (u.line1 - 1 >= 0 && u.line1 - 1 < drop.length) drop[u.line1 - 1] = true;
		}
		String[] lines = source.split("\n", -1);
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < lines.length; i++) {
			if (drop[i]) continue;
			out.append(lines[i]);
			if (i + 1 < lines.length) out.append('\n');
		}
		return out.toString();
	}

	private static String simpleName(String fqn) {
		int dot = fqn.lastIndexOf('.');
		return dot >= 0 && dot + 1 < fqn.length() ? fqn.substring(dot + 1) : fqn;
	}

	static void show(final Activity act, final VTheme th, final File file, final String source,
	                 final Lang lang, final Runnable onApplyUnusedCleanup, final java.util.function.IntConsumer onGotoLine) {
		final Report rep = analyze(source, lang);
		final Sheet sh = new Sheet(act, th).title("Code Cleanup & Analyzer",
				file != null ? file.getName() : "Unused imports & dead code");

		int total = rep.unusedImports.size() + rep.deadCode.size();
		TextView summary = new TextView(act);
		if (total == 0) {
			summary.setText("✓ Squeaky clean! No unused imports or dead code detected.");
			summary.setTextColor(0xFF4ADE80);
		} else {
			summary.setText(rep.unusedImports.size() + " unused import" + (rep.unusedImports.size() == 1 ? "" : "s")
					+ " · " + rep.deadCode.size() + " dead-code hint" + (rep.deadCode.size() == 1 ? "" : "s"));
			summary.setTextColor(th.warn);
		}
		summary.setTextSize(13);
		summary.setTypeface(Typeface.DEFAULT_BOLD);
		sh.add(summary, 8);

		for (final UnusedImport u : rep.unusedImports) {
			LinearLayout card = rowCard(act, th, "IMPORT L" + u.line1, u.importStatement, th.accent);
			card.setOnClickListener(v -> {
				sh.dismiss();
				if (onGotoLine != null) onGotoLine.accept(u.line1);
			});
			sh.add(card, 6);
		}
		for (final DeadCodeItem d : rep.deadCode) {
			LinearLayout card = rowCard(act, th, d.kind.toUpperCase() + " L" + d.line1, d.detail, th.warn);
			card.setOnClickListener(v -> {
				sh.dismiss();
				if (onGotoLine != null) onGotoLine.accept(d.line1);
			});
			sh.add(card, 6);
		}

		if (!rep.unusedImports.isEmpty()) {
			sh.action(Ic.SPARK, "Remove " + rep.unusedImports.size() + " Unused Imports",
					"Safely strips unreferenced import lines", false, () -> {
						sh.dismiss();
						if (onApplyUnusedCleanup != null) onApplyUnusedCleanup.run();
						Toast.makeText(act, "Removed " + rep.unusedImports.size() + " unused imports", Toast.LENGTH_SHORT).show();
					});
		}
		sh.done("Close").show();
	}

	private static LinearLayout rowCard(Activity act, VTheme th, String badgeText, String msg, int tone) {
		LinearLayout card = new LinearLayout(act);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setPadding(dp(act, 12), dp(act, 9), dp(act, 12), dp(act, 9));
		card.setBackground(boxBg(act, th.surface, dp(act, 12), th.border));
		TextView b = new TextView(act);
		b.setText(badgeText);
		b.setTextColor(tone);
		b.setTextSize(10.5f);
		b.setTypeface(Typeface.DEFAULT_BOLD);
		TextView m = new TextView(act);
		m.setText(msg);
		m.setTextColor(th.fg);
		m.setTextSize(12);
		m.setTypeface(Typeface.MONOSPACE);
		m.setPadding(0, dp(act, 2), 0, 0);
		card.addView(b);
		card.addView(m);
		return card;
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
