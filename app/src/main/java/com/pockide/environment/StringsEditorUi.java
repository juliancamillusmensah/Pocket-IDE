package com.pockide.environment;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Xml;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.xmlpull.v1.XmlPullParser;

import java.io.File;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;

/**
 * Multi-language string translations & resource editor.
 * Scans app/src/main/res/values and values-<locale>/strings.xml, surfaces missing translations,
 * allows adding locales and keys, and writes cleanly escaped Android XML files.
 */
final class StringsEditorUi {

	static final class LocaleStore {
		final String qualifier; // "" for default values, or "es", "fr", etc.
		final File file;
		final LinkedHashMap<String, String> entries = new LinkedHashMap<String, String>();
		final LinkedHashSet<String> nonTranslatable = new LinkedHashSet<String>();

		LocaleStore(String qualifier, File file) {
			this.qualifier = qualifier;
			this.file = file;
		}

		String label() {
			return qualifier.isEmpty() ? "Default" : qualifier;
		}
	}

	private static final String[] QUICK_LOCALES = {"es", "fr", "de", "pt", "ar", "hi", "ja", "zh", "ko", "it"};

	private StringsEditorUi() {}

	static File findResDir(File projectDir) {
		if (projectDir == null) return null;
		File std = new File(projectDir, "app/src/main/res");
		if (std.isDirectory()) return std;
		File direct = new File(projectDir, "src/main/res");
		if (direct.isDirectory()) return direct;
		File rootRes = new File(projectDir, "res");
		if (rootRes.isDirectory()) return rootRes;
		return std;
	}

	static ArrayList<LocaleStore> loadAll(File resDir) {
		ArrayList<LocaleStore> list = new ArrayList<LocaleStore>();
		if (resDir == null) return list;
		File defFile = new File(resDir, "values/strings.xml");
		LocaleStore defStore = new LocaleStore("", defFile);
		if (defFile.isFile()) parseStringsXml(Fs.read(defFile), defStore);
		list.add(defStore);

		File[] sub = resDir.listFiles();
		if (sub != null) {
			ArrayList<File> dirs = new ArrayList<File>();
			for (File f : sub) {
				if (f.isDirectory() && f.getName().startsWith("values-")) {
					String q = f.getName().substring("values-".length());
					if (isLocaleQualifier(q) || new File(f, "strings.xml").isFile()) dirs.add(f);
				}
			}
			Collections.sort(dirs, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
			for (File d : dirs) {
				String q = d.getName().substring("values-".length());
				File sf = new File(d, "strings.xml");
				LocaleStore st = new LocaleStore(q, sf);
				if (sf.isFile()) parseStringsXml(Fs.read(sf), st);
				list.add(st);
			}
		}
		return list;
	}

	private static boolean isLocaleQualifier(String q) {
		return q.matches("[a-z]{2,3}(-r[A-Z]{2})?");
	}

	static void parseStringsXml(String xml, LocaleStore out) {
		if (xml == null || xml.trim().isEmpty()) return;
		try {
			XmlPullParser p = Xml.newPullParser();
			p.setInput(new StringReader(xml));
			int ev = p.getEventType();
			while (ev != XmlPullParser.END_DOCUMENT) {
				if (ev == XmlPullParser.START_TAG && "string".equals(p.getName())) {
					String name = p.getAttributeValue(null, "name");
					String tr = p.getAttributeValue(null, "translatable");
					String text = p.nextText();
					if (name != null && !name.isEmpty()) {
						out.entries.put(name, unescapeAndroidXml(text));
						if ("false".equalsIgnoreCase(tr)) out.nonTranslatable.add(name);
					}
				}
				ev = p.next();
			}
		} catch (Exception ignored) {
		}
	}

	static String serializeStringsXml(LocaleStore store) {
		StringBuilder sb = new StringBuilder();
		sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
		sb.append("<resources>\n");
		for (Map.Entry<String, String> e : store.entries.entrySet()) {
			String k = e.getKey();
			String v = e.getValue();
			if (k == null || k.isEmpty() || v == null) continue;
			sb.append("    <string name=\"").append(escapeAttr(k)).append("\"");
			if (store.nonTranslatable.contains(k)) sb.append(" translatable=\"false\"");
			sb.append(">").append(escapeAndroidXml(v)).append("</string>\n");
		}
		sb.append("</resources>\n");
		return sb.toString();
	}

	static int countMissing(LocaleStore base, LocaleStore target) {
		if (base == null || target == null || base == target) return 0;
		int miss = 0;
		for (String k : base.entries.keySet()) {
			if (base.nonTranslatable.contains(k)) continue;
			String v = target.entries.get(k);
			if (v == null || v.trim().isEmpty()) miss++;
		}
		return miss;
	}

	static String escapeAndroidXml(String s) {
		if (s == null) return "";
		StringBuilder sb = new StringBuilder(s.length() + 8);
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '&') sb.append("&amp;");
			else if (c == '<') sb.append("&lt;");
			else if (c == '>') sb.append("&gt;");
			else if (c == '\'' && (i == 0 || s.charAt(i - 1) != '\\')) sb.append("\\'");
			else if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) sb.append("\\\"");
			else if (c == '\n') sb.append("\\n");
			else sb.append(c);
		}
		return sb.toString();
	}

	static String unescapeAndroidXml(String s) {
		if (s == null) return "";
		return s.replace("\\'", "'").replace("\\\"", "\"").replace("\\n", "\n").trim();
	}

	private static String escapeAttr(String s) {
		return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
	}

	static void show(final Activity act, final VTheme th, final File projectDir, final Runnable onSaved) {
		if (projectDir == null) return;
		final File resDir = findResDir(projectDir);
		final float d = act.getResources().getDisplayMetrics().density;
		final ArrayList<LocaleStore> stores = loadAll(resDir);
		final LocaleStore base = stores.get(0);

		final Sheet sh = new Sheet(act, th).title("Translations & Strings",
				Fs.rel(projectDir, resDir) + "  ·  " + stores.size() + " locale(s)");

		final String[] query = {""};
		final boolean[] missingOnly = {false};
		final int[] activeLocaleIdx = {stores.size() > 1 ? 1 : 0};

		EditText search = sh.input("Filter string keys or values…", "");
		sh.add(search, 4);

		HorizontalScrollView locScroll = new HorizontalScrollView(act);
		locScroll.setHorizontalScrollBarEnabled(false);
		final LinearLayout locRow = new LinearLayout(act);
		locScroll.addView(locRow);
		sh.add(locScroll, 4);

		HorizontalScrollView actScroll = new HorizontalScrollView(act);
		actScroll.setHorizontalScrollBarEnabled(false);
		final LinearLayout actRow = new LinearLayout(act);
		actScroll.addView(actRow);
		sh.add(actScroll, 4);

		final LinearLayout listBox = new LinearLayout(act);
		listBox.setOrientation(LinearLayout.VERTICAL);
		sh.add(listBox, 6);

		final Runnable[] refresh = {null};

		refresh[0] = () -> {
			locRow.removeAllViews();
			actRow.removeAllViews();
			listBox.removeAllViews();

			for (int i = 0; i < stores.size(); i++) {
				final int idx = i;
				LocaleStore st = stores.get(i);
				int miss = i == 0 ? 0 : countMissing(base, st);
				String lbl = st.label() + (miss > 0 ? " (" + miss + " missing)" : "");
				TextView c = chip(act, th, d, lbl, activeLocaleIdx[0] == i);
				c.setOnClickListener(v -> {
					activeLocaleIdx[0] = idx;
					refresh[0].run();
				});
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
				lp.rightMargin = (int) (6 * d);
				locRow.addView(c, lp);
			}

			TextView missChip = chip(act, th, d, missingOnly[0] ? "Missing Only ✓" : "Missing Only", missingOnly[0]);
			missChip.setOnClickListener(v -> {
				missingOnly[0] = !missingOnly[0];
				refresh[0].run();
			});
			LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
			mlp.rightMargin = (int) (6 * d);
			actRow.addView(missChip, mlp);

			TextView addKeyChip = chip(act, th, d, "+ String Key", false);
			addKeyChip.setOnClickListener(v -> promptAddKey(act, th, base, refresh[0]));
			actRow.addView(addKeyChip, mlp);

			TextView addLocChip = chip(act, th, d, "+ Locale", false);
			addLocChip.setOnClickListener(v -> promptAddLocale(act, th, resDir, stores, activeLocaleIdx, refresh[0]));
			actRow.addView(addLocChip);

			LocaleStore target = stores.get(Math.min(activeLocaleIdx[0], stores.size() - 1));
			LinkedHashSet<String> allKeys = new LinkedHashSet<String>(base.entries.keySet());
			allKeys.addAll(target.entries.keySet());

			int shown = 0;
			String q = query[0].toLowerCase(Locale.ROOT);
			for (final String key : allKeys) {
				String baseVal = base.entries.get(key);
				String curVal = target.entries.get(key);
				boolean isMissing = target != base && !base.nonTranslatable.contains(key)
						&& (curVal == null || curVal.trim().isEmpty());
				if (missingOnly[0] && !isMissing) continue;
				if (!q.isEmpty()) {
					boolean hit = key.toLowerCase(Locale.ROOT).contains(q)
							|| (baseVal != null && baseVal.toLowerCase(Locale.ROOT).contains(q))
							|| (curVal != null && curVal.toLowerCase(Locale.ROOT).contains(q));
					if (!hit) continue;
				}
				shown++;
				LinearLayout card = new LinearLayout(act);
				card.setOrientation(LinearLayout.VERTICAL);
				card.setPadding((int) (12 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));
				GradientDrawable bg = new GradientDrawable();
				bg.setColor(th.surface);
				bg.setCornerRadius(12 * d);
				bg.setStroke(Math.max(1, (int) d), isMissing ? th.error : th.border);
				card.setBackground(bg);

				LinearLayout top = new LinearLayout(act);
				top.setGravity(Gravity.CENTER_VERTICAL);
				TextView kTv = txt(act, key, 13, th.accent, true);
				kTv.setSingleLine(true);
				kTv.setEllipsize(TextUtils.TruncateAt.END);
				top.addView(kTv, new LinearLayout.LayoutParams(0, -2, 1f));
				if (isMissing) {
					top.addView(txt(act, "MISSING", 10, th.error, true));
				} else if (base.nonTranslatable.contains(key)) {
					top.addView(txt(act, "FIXED", 10, th.muted, true));
				}
				card.addView(top);

				if (target != base && baseVal != null) {
					TextView ref = txt(act, "Default: " + baseVal, 11, th.muted, false);
					ref.setPadding(0, (int) (3 * d), 0, (int) (4 * d));
					card.addView(ref);
				}

				final EditText valEd = sh.input("Translation for " + target.label(), curVal != null ? curVal : "");
				valEd.addTextChangedListener(new TextWatcher() {
					@Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
					@Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
					@Override public void afterTextChanged(Editable s) {
						String v = s.toString();
						if (v.isEmpty() && target != base) target.entries.remove(key);
						else target.entries.put(key, v);
					}
				});
				card.addView(valEd);

				LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
				clp.topMargin = (int) (8 * d);
				listBox.addView(card, clp);
			}
			if (shown == 0) {
				TextView empty = txt(act, "No matching string entries.", 13, th.muted, false);
				empty.setPadding((int) (4 * d), (int) (14 * d), (int) (4 * d), (int) (14 * d));
				listBox.addView(empty);
			}
		};

		search.addTextChangedListener(new TextWatcher() {
			@Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
			@Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
			@Override public void afterTextChanged(Editable s) {
				query[0] = s.toString().trim();
				refresh[0].run();
			}
		});

		refresh[0].run();
		sh.buttons("Close", "Save All Locales", () -> {
			for (LocaleStore st : stores) {
				File parent = st.file.getParentFile();
				if (parent != null && !parent.exists()) parent.mkdirs();
				Fs.write(st.file, serializeStringsXml(st));
			}
			Toast.makeText(act, "Saved " + stores.size() + " strings.xml file(s)", Toast.LENGTH_SHORT).show();
			if (onSaved != null) onSaved.run();
			return true;
		}).show();
	}

	private static void promptAddKey(Activity act, VTheme th, LocaleStore base, Runnable onDone) {
		final Sheet s = new Sheet(act, th).title("Add String Resource", "Saved to values/strings.xml");
		final EditText kIn = s.input("Key name (snake_case)", "");
		final EditText vIn = s.input("Default text value", "");
		s.add(kIn, 6);
		s.add(vIn, 6);
		s.buttons("Cancel", "Add Key", () -> {
			String k = kIn.getText().toString().trim().replace(' ', '_');
			String val = vIn.getText().toString();
			if (k.isEmpty()) {
				Toast.makeText(act, "Enter a resource key name", Toast.LENGTH_SHORT).show();
				return false;
			}
			base.entries.put(k, val);
			onDone.run();
			return true;
		}).show();
	}

	private static void promptAddLocale(Activity act, VTheme th, File resDir, ArrayList<LocaleStore> stores,
										int[] activeIdx, Runnable onDone) {
		final float d = act.getResources().getDisplayMetrics().density;
		final Sheet s = new Sheet(act, th).title("Add Language Locale", "Creates res/values-<lang>/strings.xml");
		final EditText codeIn = s.input("Locale code (e.g. es, fr, pt-rBR)", "");
		s.add(codeIn, 6);
		HorizontalScrollView hs = new HorizontalScrollView(act);
		LinearLayout row = new LinearLayout(act);
		for (final String q : QUICK_LOCALES) {
			TextView c = chip(act, th, d, q, false);
			c.setOnClickListener(v -> codeIn.setText(q));
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = (int) (6 * d);
			row.addView(c, lp);
		}
		hs.addView(row);
		s.add(hs, 6);
		s.buttons("Cancel", "Create Locale", () -> {
			String q = codeIn.getText().toString().trim();
			if (q.isEmpty()) {
				Toast.makeText(act, "Enter a locale code", Toast.LENGTH_SHORT).show();
				return false;
			}
			for (int i = 0; i < stores.size(); i++) {
				if (q.equalsIgnoreCase(stores.get(i).qualifier)) {
					activeIdx[0] = i;
					onDone.run();
					return true;
				}
			}
			LocaleStore ns = new LocaleStore(q, new File(resDir, "values-" + q + "/strings.xml"));
			stores.add(ns);
			activeIdx[0] = stores.size() - 1;
			onDone.run();
			return true;
		}).show();
	}

	private static TextView txt(Activity c, String t, int sp, int col, boolean bold) {
		TextView tv = new TextView(c);
		tv.setText(t);
		tv.setTextSize(sp);
		tv.setTextColor(col);
		if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
		return tv;
	}

	private static TextView chip(Activity c, VTheme th, float d, String t, boolean active) {
		TextView b = txt(c, t, 12, active ? th.accent : th.fg, true);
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
