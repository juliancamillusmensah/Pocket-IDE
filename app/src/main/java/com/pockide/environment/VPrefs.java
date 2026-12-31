package com.pockide.environment;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

/** User settings and per-project session (open tabs, recent files), persisted in SharedPreferences. */
final class VPrefs {
	static final String[] FONTS = {"Monospace", "Serif mono", "Sans mono", "Mono bold"};
	static final String[] DENSITIES = {"Compact", "Normal", "Roomy"};
	static final float[] LINE_SPACINGS = {1.0f, 1.15f, 1.3f, 1.45f};
	static final String[] JVM_TARGETS = {"auto", "1.8", "11", "17"};
	static final int[] AUTOSAVE_DELAYS = {1000, 1500, 3000, 5000};

	private final SharedPreferences sp;

	int theme, fontSize = 13, fontFamily, tabSize = 4;
	int uiDensity = 1; // 0 compact, 1 normal, 2 roomy
	int lineSpacingIdx = 1; // maps to LINE_SPACINGS
	int autoSaveDelayMs = 1500;
	boolean wrap, lineNumbers = true, autoSave = true, autoClose = true, brackets = true, activeLine = true;
	boolean rainbowBrackets = true, stickyHeader = true, errorMarks = true, codeFolding = true, trimTrailing = false;
	boolean autoSuggest = true, floatingSuggest = true, autoImport = true, paramHints = true, quickFixBulb = true, liveDiagnostics = true;
	boolean showKeys = true, restoreSession = true, keepScreenOn = false, showMinimap = true;
	boolean kotlinSafeMode = true;
	String kotlinJvmTarget = "auto";
	/** AI assistant: any OpenAI-compatible endpoint (OpenRouter, Gemini, Groq, DeepSeek...). The key stays in this app's private storage. */
	String aiBase = "https://openrouter.ai/api/v1", aiKey = "", aiModel = "";

	VPrefs(Context c) {
		sp = c.getSharedPreferences("pockide_prefs", Context.MODE_PRIVATE);
		loadFromPrefs();
	}

	private void loadFromPrefs() {
		theme = sp.getInt("theme", VTheme.POCKET_STUDIO);
		if (!sp.getBoolean("rebrand228", false)) {
			// Switch once to the sleek Obsidian Precision palette; users can change anytime in Settings.
			theme = VTheme.POCKET_STUDIO;
			sp.edit().putInt("theme", theme).putBoolean("rebrand225", true).putBoolean("rebrand227", true).putBoolean("rebrand228", true).putBoolean("emberIntro", true).apply();
		}
		fontSize = sp.getInt("fontSize", 13);
		fontFamily = sp.getInt("fontFamily", 0);
		tabSize = sp.getInt("tabSize", 4);
		uiDensity = Math.max(0, Math.min(2, sp.getInt("uiDensity", 1)));
		lineSpacingIdx = Math.max(0, Math.min(LINE_SPACINGS.length - 1, sp.getInt("lineSpacingIdx", 1)));
		autoSaveDelayMs = sp.getInt("autoSaveDelayMs", 1500);
		wrap = sp.getBoolean("wrap", false);
		lineNumbers = sp.getBoolean("lineNumbers", true);
		autoSave = sp.getBoolean("autoSave", true);
		autoClose = sp.getBoolean("autoClose", true);
		brackets = sp.getBoolean("brackets", true);
		activeLine = sp.getBoolean("activeLine", true);
		rainbowBrackets = sp.getBoolean("rainbowBrackets", true);
		stickyHeader = sp.getBoolean("stickyHeader", true);
		errorMarks = sp.getBoolean("errorMarks", true);
		codeFolding = sp.getBoolean("codeFolding", true);
		trimTrailing = sp.getBoolean("trimTrailing", false);
		autoSuggest = sp.getBoolean("autoSuggest", true);
		floatingSuggest = sp.getBoolean("floatingSuggest", true);
		autoImport = sp.getBoolean("autoImport", true);
		paramHints = sp.getBoolean("paramHints", true);
		quickFixBulb = sp.getBoolean("quickFixBulb", true);
		liveDiagnostics = sp.getBoolean("liveDiagnostics", true);
		showKeys = sp.getBoolean("showKeys", true);
		restoreSession = sp.getBoolean("restoreSession", true);
		keepScreenOn = sp.getBoolean("keepScreenOn", false);
		showMinimap = sp.getBoolean("showMinimap", true);
		kotlinSafeMode = sp.getBoolean("kotlinSafeMode", true);
		kotlinJvmTarget = sp.getString("kotlinJvmTarget", "auto");
		aiBase = sp.getString("aiBase", aiBase);
		aiKey = sp.getString("aiKey", "");
		aiModel = sp.getString("aiModel", "");
	}

	float lineSpacingMult() {
		return LINE_SPACINGS[Math.max(0, Math.min(LINE_SPACINGS.length - 1, lineSpacingIdx))];
	}

	int densityPadDelta() {
		return uiDensity == 0 ? -2 : uiDensity == 2 ? 3 : 0;
	}

	static boolean isKotlinSafeMode(Context ctx) {
		if (ctx == null) return true;
		return ctx.getSharedPreferences("pockide_prefs", Context.MODE_PRIVATE).getBoolean("kotlinSafeMode", true);
	}

	static String getKotlinJvmTarget(Context ctx) {
		if (ctx == null) return "auto";
		return ctx.getSharedPreferences("pockide_prefs", Context.MODE_PRIVATE).getString("kotlinJvmTarget", "auto");
	}

	void resetDefaults() {
		theme = VTheme.POCKET_STUDIO;
		fontSize = 13;
		fontFamily = 0;
		tabSize = 4;
		uiDensity = 1;
		lineSpacingIdx = 1;
		autoSaveDelayMs = 1500;
		wrap = false;
		lineNumbers = true;
		autoSave = true;
		autoClose = true;
		brackets = true;
		activeLine = true;
		rainbowBrackets = true;
		stickyHeader = true;
		errorMarks = true;
		codeFolding = true;
		trimTrailing = false;
		autoSuggest = true;
		floatingSuggest = true;
		autoImport = true;
		paramHints = true;
		quickFixBulb = true;
		liveDiagnostics = true;
		showKeys = true;
		restoreSession = true;
		keepScreenOn = false;
		showMinimap = true;
		kotlinSafeMode = true;
		kotlinJvmTarget = "auto";
		save();
	}

	/** Host part of a base URL ("https://api.deepseek.com/v1" -> "api.deepseek.com"); a bare host returns itself. */
	static String hostOf(String base) {
		if (base == null) return "";
		String b = base.trim().toLowerCase(java.util.Locale.ROOT);
		int i = b.indexOf("://");
		if (i >= 0) b = b.substring(i + 3);
		int j = b.indexOf('/');
		return j >= 0 ? b.substring(0, j) : b;
	}

	// ---------------------------------------------------------------- backup providers and daily request counter

	/** Backup providers, each {base, key, model}. The agent tries them in this order when the main one fails. */
	ArrayList<String[]> aiBackups() {
		ArrayList<String[]> out = new ArrayList<String[]>();
		try {
			JSONArray a = new JSONArray(sp.getString("aiBackups", "[]"));
			for (int i = 0; i < a.length(); i++) {
				JSONObject o = a.optJSONObject(i);
				if (o == null) continue;
				out.add(new String[]{o.optString("base"), o.optString("key"), o.optString("model")});
			}
		} catch (Exception ignored) {
		}
		return out;
	}

	void setAiBackups(java.util.List<String[]> list) {
		try {
			JSONArray a = new JSONArray();
			for (String[] b : list) a.put(new JSONObject().put("base", b[0]).put("key", b[1]).put("model", b[2]));
			sp.edit().putString("aiBackups", a.toString()).apply();
		} catch (Exception ignored) {
		}
	}

	/** Main provider first, then the backups that are filled in. */
	ArrayList<AiChain.Profile> aiProfiles() {
		ArrayList<AiChain.Profile> out = new ArrayList<AiChain.Profile>();
		out.add(new AiChain.Profile(aiBase, aiKey, aiModel));
		for (String[] b : aiBackups()) {
			if (b[0].trim().length() > 0 && b[2].trim().length() > 0) out.add(new AiChain.Profile(b[0], Agent.cleanKey(b[1]), b[2]));
		}
		return out;
	}

	private static String today() {
		java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US);
		f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
		return f.format(new java.util.Date());
	}

	private static String useKey(String base, String model) {
		return "aiUse@" + hostOf(base) + "|" + (model == null ? "" : model.trim());
	}

	/** Requests sent today (UTC day, failed ones included) to this provider and model. */
	int usedToday(String base, String model) {
		String v = sp.getString(useKey(base, model), "");
		String t = today();
		if (!v.startsWith(t + ":")) return 0;
		try {
			return Integer.parseInt(v.substring(t.length() + 1));
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	int countRequest(String base, String model) {
		int n = usedToday(base, model) + 1;
		sp.edit().putString(useKey(base, model), today() + ":" + n).apply();
		return n;
	}

	String keyFor(String base) {
		String k = sp.getString("aiKey@" + hostOf(base), "");
		return k.length() == 0 && hostOf(base).equals(hostOf(aiBase)) ? aiKey : k;
	}

	void rememberKey(String baseOrHost, String key) {
		sp.edit().putString("aiKey@" + hostOf(baseOrHost), key).apply();
	}

	void save() {
		sp.edit().putInt("theme", theme).putInt("fontSize", fontSize).putInt("fontFamily", fontFamily).putInt("tabSize", tabSize)
				.putInt("uiDensity", uiDensity).putInt("lineSpacingIdx", lineSpacingIdx).putInt("autoSaveDelayMs", autoSaveDelayMs)
				.putBoolean("wrap", wrap).putBoolean("lineNumbers", lineNumbers).putBoolean("autoSave", autoSave)
				.putBoolean("autoClose", autoClose).putBoolean("brackets", brackets).putBoolean("activeLine", activeLine)
				.putBoolean("rainbowBrackets", rainbowBrackets).putBoolean("stickyHeader", stickyHeader)
				.putBoolean("errorMarks", errorMarks).putBoolean("codeFolding", codeFolding).putBoolean("trimTrailing", trimTrailing)
				.putBoolean("autoSuggest", autoSuggest).putBoolean("floatingSuggest", floatingSuggest)
				.putBoolean("autoImport", autoImport).putBoolean("paramHints", paramHints)
				.putBoolean("quickFixBulb", quickFixBulb).putBoolean("liveDiagnostics", liveDiagnostics)
				.putBoolean("showKeys", showKeys).putBoolean("restoreSession", restoreSession)
				.putBoolean("keepScreenOn", keepScreenOn)
				.putBoolean("showMinimap", showMinimap)
				.putBoolean("kotlinSafeMode", kotlinSafeMode)
				.putString("kotlinJvmTarget", kotlinJvmTarget == null ? "auto" : kotlinJvmTarget)
				.putString("aiBase", aiBase).putString("aiKey", aiKey).putString("aiModel", aiModel).apply();
	}

	VTheme vtheme() {
		return VTheme.get(theme);
	}

	Typeface typeface() {
		switch (fontFamily) {
			case 1: return Typeface.create("serif-monospace", Typeface.NORMAL);
			case 2: return Typeface.create("sans-serif-monospace", Typeface.NORMAL);
			case 3: return Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);
			default: return Typeface.MONOSPACE;
		}
	}

	/** Name of the project that was open when the app was last left; empty when on the home screen. */
	String getLast() {
		return sp.getString("lastProject", "");
	}

	void setLast(String s) {
		sp.edit().putString("lastProject", s).apply();
	}

	// ---- session: open files (relative paths, '|' separated) + active index + recent files ----

	void saveSession(String project, ArrayList<String> openRel, int activeIndex, int splitMode) {
		StringBuilder sb = new StringBuilder();
		for (String s : openRel) {
			if (sb.length() > 0) sb.append('|');
			sb.append(s);
		}
		sp.edit().putString("open:" + project, sb.toString()).putInt("act:" + project, activeIndex).putInt("split:" + project, splitMode).apply();
	}

	ArrayList<String> openFiles(String project) {
		return split(sp.getString("open:" + project, ""));
	}

	int activeIndex(String project) {
		return sp.getInt("act:" + project, 0);
	}

	int splitMode(String project) {
		return sp.getInt("split:" + project, 0);
	}

	ArrayList<String> recents(String project) {
		return split(sp.getString("recent:" + project, ""));
	}

	/** Most-recently-used first, capped at 12. */
	void touchRecent(String project, String rel) {
		ArrayList<String> r = recents(project);
		r.remove(rel);
		r.add(0, rel);
		while (r.size() > 12) r.remove(r.size() - 1);
		StringBuilder sb = new StringBuilder();
		for (String s : r) {
			if (sb.length() > 0) sb.append('|');
			sb.append(s);
		}
		sp.edit().putString("recent:" + project, sb.toString()).apply();
	}

	void forgetProject(String project) {
		sp.edit().remove("open:" + project).remove("act:" + project).remove("split:" + project).remove("recent:" + project).apply();
	}

	private static ArrayList<String> split(String s) {
		ArrayList<String> r = new ArrayList<String>();
		if (s == null || s.length() == 0) return r;
		for (String x : s.split("\\|")) if (x.length() > 0) r.add(x);
		return r;
	}
}
