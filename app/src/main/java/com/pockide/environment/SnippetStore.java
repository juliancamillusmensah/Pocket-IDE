package com.pockide.environment;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Persistent user-defined code snippets stored in SharedPreferences as JSON.
 * Custom snippets appear at the top of autocomplete suggestions for their language (or "all").
 */
final class SnippetStore {
	static final String PREFS = "pocketide_snippets";
	static final String KEY = "items";
	static final String[] LANGS = {"all", "java", "kotlin", "xml", "html", "css", "js", "python"};

	static final class UserSnippet {
		String id;
		String lang;
		String trigger;
		String description;
		String body;

		UserSnippet(String id, String lang, String trigger, String description, String body) {
			this.id = id == null ? "" : id;
			this.lang = lang == null ? "all" : lang.toLowerCase(Locale.ROOT);
			this.trigger = trigger == null ? "" : trigger.trim();
			this.description = description == null ? "" : description.trim();
			this.body = body == null ? "" : body;
		}
	}

	private static List<UserSnippet> cache = new ArrayList<UserSnippet>();

	private SnippetStore() {}

	static void init(Context ctx) {
		if (ctx == null) return;
		SharedPreferences sp = ctx.getSharedPreferences(PREFS, 0);
		cache = parseJson(sp.getString(KEY, "[]"));
	}

	static List<UserSnippet> all() {
		return new ArrayList<UserSnippet>(cache);
	}

	static List<UserSnippet> forLang(String langId) {
		ArrayList<UserSnippet> out = new ArrayList<UserSnippet>();
		String clean = langId == null ? "" : langId.toLowerCase(Locale.ROOT);
		for (UserSnippet s : cache) {
			if ("all".equals(s.lang) || s.lang.equals(clean)) out.add(s);
		}
		return out;
	}

	static void setForTest(List<UserSnippet> items) {
		cache = items == null ? new ArrayList<UserSnippet>() : new ArrayList<UserSnippet>(items);
	}

	static void save(Context ctx, List<UserSnippet> items) {
		cache = items == null ? new ArrayList<UserSnippet>() : new ArrayList<UserSnippet>(items);
		if (ctx == null) return;
		ctx.getSharedPreferences(PREFS, 0).edit().putString(KEY, toJson(cache)).apply();
	}

	static void upsert(Context ctx, UserSnippet s) {
		if (s == null || s.trigger.length() == 0) return;
		ArrayList<UserSnippet> next = new ArrayList<UserSnippet>(cache);
		boolean replaced = false;
		for (int i = 0; i < next.size(); i++) {
			if (next.get(i).id.equals(s.id)) {
				next.set(i, s);
				replaced = true;
				break;
			}
		}
		if (!replaced) next.add(0, s);
		save(ctx, next);
	}

	static void remove(Context ctx, String id) {
		ArrayList<UserSnippet> next = new ArrayList<UserSnippet>();
		for (UserSnippet s : cache) if (!s.id.equals(id)) next.add(s);
		save(ctx, next);
	}

	static List<UserSnippet> parseJson(String raw) {
		ArrayList<UserSnippet> out = new ArrayList<UserSnippet>();
		if (raw == null || raw.trim().length() == 0) return out;
		try {
			JSONArray arr = new JSONArray(raw);
			for (int i = 0; i < arr.length(); i++) {
				JSONObject o = arr.getJSONObject(i);
				String trig = o.optString("trigger", "").trim();
				if (trig.length() == 0) continue;
				out.add(new UserSnippet(
						o.optString("id", "snip_" + i),
						o.optString("lang", "all"),
						trig,
						o.optString("description", ""),
						o.optString("body", "")
				));
			}
		} catch (Exception ignored) {}
		return out;
	}

	static String toJson(List<UserSnippet> items) {
		JSONArray arr = new JSONArray();
		for (UserSnippet s : items) {
			try {
				JSONObject o = new JSONObject();
				o.put("id", s.id);
				o.put("lang", s.lang);
				o.put("trigger", s.trigger);
				o.put("description", s.description);
				o.put("body", s.body);
				arr.put(o);
			} catch (Exception ignored) {}
		}
		return arr.toString();
	}

	// ------------------------------------------------------------------ Liquid Glass Manager UI

	static void openManager(final Activity act, final VTheme th, final String defaultLang, final Runnable onInsertNotice) {
		init(act);
		final String[] filter = {"all"};
		final Sheet sh = new Sheet(act, th).title("Custom Snippets", "Use $0 inside a body to place the cursor after expanding");

		final LinearLayout listBox = new LinearLayout(act);
		listBox.setOrientation(LinearLayout.VERTICAL);

		final Runnable[] renderRef = new Runnable[1];

		HorizontalScrollView hsv = new HorizontalScrollView(act);
		hsv.setHorizontalScrollBarEnabled(false);
		LinearLayout chipRow = new LinearLayout(act);
		chipRow.setGravity(Gravity.CENTER_VERTICAL);
		final TextView[] chips = new TextView[LANGS.length];
		for (int i = 0; i < LANGS.length; i++) {
			final String l = LANGS[i];
			TextView c = new TextView(act);
			c.setText(l.toUpperCase(Locale.ROOT));
			c.setTextSize(11);
			c.setTypeface(Typeface.DEFAULT_BOLD);
			c.setGravity(Gravity.CENTER);
			c.setMinHeight(dp(act, 40));
			c.setPadding(dp(act, 12), dp(act, 6), dp(act, 12), dp(act, 6));
			styleChip(act, th, c, l.equals(filter[0]));
			c.setOnClickListener(v -> {
				filter[0] = l;
				for (int k = 0; k < chips.length; k++) styleChip(act, th, chips[k], LANGS[k].equals(filter[0]));
				if (renderRef[0] != null) renderRef[0].run();
			});
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(act, 6);
			chips[i] = c;
			chipRow.addView(c, lp);
		}
		hsv.addView(chipRow);
		sh.add(hsv, 8);
		sh.add(listBox, 8);

		renderRef[0] = () -> {
			listBox.removeAllViews();
			List<UserSnippet> items = "all".equals(filter[0]) ? all() : forLang(filter[0]);
			if (items.isEmpty()) {
				TextView empty = new TextView(act);
				empty.setText("No custom snippets yet.\nTap \"New Snippet\" below to create one.");
				empty.setTextColor(th.muted);
				empty.setTextSize(13);
				empty.setGravity(Gravity.CENTER);
				empty.setPadding(dp(act, 12), dp(act, 18), dp(act, 12), dp(act, 18));
				listBox.addView(empty);
				return;
			}
			for (final UserSnippet s : items) {
				LinearLayout card = new LinearLayout(act);
				card.setGravity(Gravity.CENTER_VERTICAL);
				card.setPadding(dp(act, 12), dp(act, 10), dp(act, 12), dp(act, 10));
				card.setBackground(ripple(act, th, th.surface, 14, th.border));

				LinearLayout mid = new LinearLayout(act);
				mid.setOrientation(LinearLayout.VERTICAL);
				LinearLayout top = new LinearLayout(act);
				top.setGravity(Gravity.CENTER_VERTICAL);
				TextView trig = new TextView(act);
				trig.setText(s.trigger);
				trig.setTextSize(14);
				trig.setTextColor(th.accent);
				trig.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
				top.addView(trig, new LinearLayout.LayoutParams(0, -2, 1f));
				TextView badge = new TextView(act);
				badge.setText(s.lang.toUpperCase(Locale.ROOT));
				badge.setTextSize(10);
				badge.setTextColor(th.muted);
				badge.setPadding(dp(act, 6), dp(act, 2), dp(act, 6), dp(act, 2));
				badge.setBackground(box(th.bg, dp(act, 6), th.border));
				top.addView(badge);
				mid.addView(top);

				TextView preview = new TextView(act);
				preview.setText(s.description.length() > 0 ? s.description : s.body.replace('\n', ' '));
				preview.setTextSize(12);
				preview.setTextColor(th.muted);
				preview.setSingleLine(true);
				preview.setEllipsize(TextUtils.TruncateAt.END);
				preview.setPadding(0, dp(act, 2), 0, 0);
				mid.addView(preview);

				card.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
				card.setOnClickListener(v -> editDialog(act, th, s, defaultLang, () -> {
					renderRef[0].run();
					if (onInsertNotice != null) onInsertNotice.run();
				}));
				LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
				clp.bottomMargin = dp(act, 8);
				listBox.addView(card, clp);
			}
		};
		renderRef[0].run();

		sh.action(Ic.PLUS, "New Snippet", "Add a trigger keyword that expands as you type", false,
				() -> editDialog(act, th, null, defaultLang, () -> {
					renderRef[0].run();
					if (onInsertNotice != null) onInsertNotice.run();
				}));
		sh.done("Close").show();
	}

	private static void editDialog(final Activity act, final VTheme th, final UserSnippet existing,
								   String defaultLang, final Runnable onSaved) {
		final Sheet ed = new Sheet(act, th).title(existing == null ? "New Snippet" : "Edit Snippet",
				"Type the trigger in the editor to expand it with one tap");
		final EditText trigIn = ed.input("Trigger (e.g. hdr, card, loge)", existing == null ? "" : existing.trigger);
		final EditText descIn = ed.input("Short description (optional)", existing == null ? "" : existing.description);
		final String[] langSel = {existing != null ? existing.lang : (defaultLang != null && defaultLang.length() > 0 ? defaultLang : "all")};

		HorizontalScrollView hsv = new HorizontalScrollView(act);
		hsv.setHorizontalScrollBarEnabled(false);
		LinearLayout lRow = new LinearLayout(act);
		final TextView[] lBtns = new TextView[LANGS.length];
		for (int i = 0; i < LANGS.length; i++) {
			final String l = LANGS[i];
			TextView c = new TextView(act);
			c.setText(l.toUpperCase(Locale.ROOT));
			c.setTextSize(11);
			c.setTypeface(Typeface.DEFAULT_BOLD);
			c.setMinHeight(dp(act, 40));
			c.setGravity(Gravity.CENTER);
			c.setPadding(dp(act, 10), dp(act, 6), dp(act, 10), dp(act, 6));
			styleChip(act, th, c, l.equals(langSel[0]));
			c.setOnClickListener(v -> {
				langSel[0] = l;
				for (int k = 0; k < lBtns.length; k++) styleChip(act, th, lBtns[k], LANGS[k].equals(langSel[0]));
			});
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(act, 6);
			lBtns[i] = c;
			lRow.addView(c, lp);
		}
		hsv.addView(lRow);
		ed.add(hsv, 8);

		final EditText bodyIn = ed.input("Snippet body (use \\n or newlines, $0 = cursor)", existing == null ? "" : existing.body);
		bodyIn.setSingleLine(false);
		bodyIn.setMinLines(4);
		bodyIn.setGravity(Gravity.TOP | Gravity.START);
		bodyIn.setTypeface(Typeface.MONOSPACE);
		bodyIn.setTextSize(13);

		ed.add(trigIn, 6);
		ed.add(descIn, 6);
		ed.add(bodyIn, 8);

		ed.action(Ic.SAVE, "Save Snippet", "Available immediately in autocomplete", false, () -> {
			String tr = trigIn.getText().toString().trim();
			String bd = bodyIn.getText().toString();
			if (tr.length() == 0 || bd.length() == 0) {
				Toast.makeText(act, "Trigger and body are required", Toast.LENGTH_SHORT).show();
				return;
			}
			String id = existing != null ? existing.id : ("u_" + System.currentTimeMillis());
			upsert(act, new UserSnippet(id, langSel[0], tr, descIn.getText().toString().trim(), bd));
			Toast.makeText(act, "Saved snippet '" + tr + "'", Toast.LENGTH_SHORT).show();
			if (onSaved != null) onSaved.run();
		});
		if (existing != null) {
			ed.action(Ic.TRASH, "Delete Snippet", "Remove permanently", true, () -> {
				remove(act, existing.id);
				Toast.makeText(act, "Deleted '" + existing.trigger + "'", Toast.LENGTH_SHORT).show();
				if (onSaved != null) onSaved.run();
			});
		}
		ed.done("Cancel").show();
	}

	private static int dp(Context ctx, int v) {
		return (int) (v * ctx.getResources().getDisplayMetrics().density + 0.5f);
	}

	private static GradientDrawable box(int fill, float rad, int stroke) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(rad);
		if (stroke != 0) g.setStroke(1, stroke);
		return g;
	}

	private static RippleDrawable ripple(Context ctx, VTheme th, int fill, int radDp, int stroke) {
		float r = dp(ctx, radDp);
		GradientDrawable mask = new GradientDrawable();
		mask.setColor(0xFFFFFFFF);
		mask.setCornerRadius(r);
		return new RippleDrawable(ColorStateList.valueOf(th.ripple), box(fill, r, stroke), mask);
	}

	private static void styleChip(Context ctx, VTheme th, TextView tv, boolean on) {
		tv.setTextColor(on ? th.accent : th.muted);
		int fill = on ? VTheme.blend(th.surface, th.accent, 0.22f) : th.surface;
		tv.setBackground(ripple(ctx, th, fill, 12, on ? th.accent : th.border));
	}
}
