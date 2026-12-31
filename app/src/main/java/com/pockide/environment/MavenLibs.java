package com.pockide.environment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds libraries on Maven Central / Google Maven and adds them to a Gradle file. */
final class MavenLibs {

	static final class Hit {
		final String group, artifact, version;

		Hit(String group, String artifact, String version) {
			this.group = group;
			this.artifact = artifact;
			this.version = version;
		}

		String coord() {
			return version != null && version.length() > 0 ? group + ":" + artifact + ":" + version : group + ":" + artifact;
		}
	}

	static final class DeclaredDep {
		final String config;
		final String group;
		final String artifact;
		final String version;
		final boolean isPlatform;
		final String alias;
		final String rawLine;

		DeclaredDep(String config, String group, String artifact, String version, boolean isPlatform, String alias, String rawLine) {
			this.config = config;
			this.group = group;
			this.artifact = artifact;
			this.version = version;
			this.isPlatform = isPlatform;
			this.alias = alias == null ? "" : alias;
			this.rawLine = rawLine;
		}
	}

	static final class Preset {
		final String name, group, artifact, version, category, summary;
		final boolean isPlatform;

		Preset(String name, String group, String artifact, String version, String category, String summary, boolean isPlatform) {
			this.name = name;
			this.group = group;
			this.artifact = artifact;
			this.version = version;
			this.category = category;
			this.summary = summary;
			this.isPlatform = isPlatform;
		}

		Hit toHit() {
			return new Hit(group, artifact, version);
		}
	}

	static final Preset[] PRESETS = {
			new Preset("Retrofit 2", "com.squareup.retrofit2", "retrofit", "2.11.0", "Network", "Type-safe REST HTTP client", false),
			new Preset("Gson Converter", "com.squareup.retrofit2", "converter-gson", "2.11.0", "Network", "JSON converter for Retrofit", false),
			new Preset("OkHttp 4", "com.squareup.okhttp3", "okhttp", "4.12.0", "Network", "Modern HTTP/2 & WebSocket client", false),
			new Preset("Gson", "com.google.code.gson", "gson", "2.11.0", "JSON", "Fast JSON serialization", false),
			new Preset("Coroutines Android", "org.jetbrains.kotlinx", "kotlinx-coroutines-android", "1.9.0", "Async", "Structured Kotlin concurrency", false),
			new Preset("Coil Compose", "io.coil-kt", "coil-compose", "2.7.0", "Compose", "Async image loading for Compose", false),
			new Preset("Navigation Compose", "androidx.navigation", "navigation-compose", "2.8.5", "Compose", "Type-safe Compose screen navigation", false),
			new Preset("Material Icons Ext", "androidx.compose.material", "material-icons-extended", "", "Compose", "Full Material icon pack (BOM-managed)", false),
			new Preset("Room Runtime", "androidx.room", "room-runtime", "2.6.1", "Data", "Local SQLite persistence", false),
			new Preset("DataStore Prefs", "androidx.datastore", "datastore-preferences", "1.1.1", "Data", "Async typed key-value storage", false),
			new Preset("Material 3 Compose", "androidx.compose.material3", "material3", "", "Compose", "Material Design 3 Compose kit (BOM)", false),
			new Preset("Lifecycle VM Compose", "androidx.lifecycle", "lifecycle-viewmodel-compose", "2.8.7", "Compose", "ViewModel integration for Compose", false),
			new Preset("JUnit 4", "junit", "junit", "4.13.2", "Testing", "Standard JVM & Android unit testing", false),
			new Preset("Timber", "com.jakewharton.timber", "timber", "5.0.1", "Utility", "Clean extensible Android logger", false)
	};

	private static final Pattern DEPS = Pattern.compile("(?m)^[ \\t]*dependencies[ \\t]*\\{[ \\t]*\\r?$");
	private static final Pattern DECL_LINE = Pattern.compile("^\\s*(implementation|api|runtimeOnly|compileOnly|debugImplementation|kapt|ksp|annotationProcessor)\\b(.*)$");
	private static final Pattern QUOTED = Pattern.compile("['\"]([^'\"]+)['\"]");
	private static final Pattern LIB_ALIAS = Pattern.compile("\\blibs\\.([A-Za-z0-9_.]+)");

	private MavenLibs() {
	}

	/** Blocks on the network: call it from a background thread. "group:artifact" or "group:artifact:version" skips the search. */
	static ArrayList<Hit> search(String query) throws Exception {
		String q = query.trim();
		ArrayList<Hit> out = new ArrayList<Hit>();
		if (q.matches("[A-Za-z0-9_.\\-]+:[A-Za-z0-9_.\\-]+(:[A-Za-z0-9_.\\-+]+)?")) {
			String[] p = q.split(":");
			String v = p.length > 2 ? p[2] : latest(p[0], p[1]);
			out.add(new Hit(p[0], p[1], v));
			return out;
		}
		String url = "https://search.maven.org/solrsearch/select?q=" + URLEncoder.encode(q, "UTF-8") + "&rows=15&wt=json";
		AiNet.Resp r = new AiNet().send("GET", url, null, null, 20000);
		if (r.code != 200) throw new Exception("Maven search answered HTTP " + r.code);
		JSONArray docs = new JSONObject(r.body).getJSONObject("response").getJSONArray("docs");
		for (int i = 0; i < docs.length(); i++) {
			JSONObject d = docs.getJSONObject(i);
			String v = d.optString("latestVersion", d.optString("v", ""));
			if (v.length() > 0) out.add(new Hit(d.optString("g"), d.optString("a"), v));
		}
		return out;
	}

	/** Newest release of group:artifact, from Maven Central or Google Maven. */
	static String latest(String group, String artifact) throws Exception {
		String path = group.replace('.', '/') + "/" + artifact + "/maven-metadata.xml";
		String[] bases = {"https://repo1.maven.org/maven2/", "https://dl.google.com/dl/android/maven2/"};
		for (String b : bases) {
			AiNet.Resp r = new AiNet().send("GET", b + path, null, null, 20000);
			if (r.code != 200) continue;
			String v = tag(r.body, "release");
			if (v.length() == 0) v = tag(r.body, "latest");
			if (v.length() == 0) {
				Matcher m = Pattern.compile("<version>([^<]+)</version>").matcher(r.body);
				while (m.find()) v = m.group(1);
			}
			if (v.length() > 0) return v;
		}
		throw new Exception("No " + group + ":" + artifact + " on Maven Central or Google Maven");
	}

	private static String tag(String xml, String name) {
		Matcher m = Pattern.compile("<" + name + ">([^<]+)</" + name + ">").matcher(xml);
		return m.find() ? m.group(1).trim() : "";
	}

	/** app/build.gradle(.kts) when it has a dependencies block, else the root one; null when there is none. */
	static File gradleFile(File project) {
		String[] names = {"app/build.gradle", "app/build.gradle.kts", "build.gradle", "build.gradle.kts"};
		for (String n : names) {
			File f = new File(project, n);
			if (f.isFile() && DEPS.matcher(Fs.read(f)).find()) return f;
		}
		return null;
	}

	/** Parses declared dependencies in app/build.gradle(.kts), expanding libs.* aliases from gradle/libs.versions.toml. */
	static ArrayList<DeclaredDep> parseDeclared(File projectDir) {
		ArrayList<DeclaredDep> out = new ArrayList<DeclaredDep>();
		File gradle = gradleFile(projectDir);
		if (gradle == null || !gradle.isFile()) return out;
		String text = Fs.read(gradle);
		PcMavenResolver.VersionCatalog vc = PcMavenResolver.parseVersionCatalog(projectDir);
		String cleaned = text.replaceAll("(?s)/\\*.*?\\*/", "");
		for (String raw : cleaned.split("\n")) {
			String line = raw.replaceAll("//.*$", "").trim();
			if (line.length() == 0) continue;
			Matcher dm = DECL_LINE.matcher(line);
			if (!dm.find()) continue;
			String cfg = dm.group(1);
			String rest = dm.group(2);
			boolean isPlat = rest.contains("platform(") || rest.contains("enforcedPlatform(");
			Matcher lm = LIB_ALIAS.matcher(rest);
			if (lm.find()) {
				String alias = lm.group(1);
				String norm = alias.replace('-', '.').replace('_', '.');
				String coord = vc.libraries.get(norm);
				if (coord != null) {
					String[] p = coord.split(":");
					if (p.length >= 2) {
						out.add(new DeclaredDep(cfg, p[0], p[1], p.length >= 3 ? p[2] : "BOM", isPlat, "libs." + alias, raw.trim()));
					}
				} else {
					out.add(new DeclaredDep(cfg, "libs", alias, "catalog", isPlat, "libs." + alias, raw.trim()));
				}
				continue;
			}
			Matcher q = QUOTED.matcher(rest);
			if (q.find()) {
				String lit = q.group(1).trim();
				String[] p = lit.split(":");
				if (p.length >= 2) {
					out.add(new DeclaredDep(cfg, p[0], p[1], p.length >= 3 ? p[2] : "BOM", isPlat, "", raw.trim()));
				}
			}
		}
		return out;
	}

	/** The line to add, in the file's own syntax. */
	static String line(File gradle, String coord) {
		return line(gradle, coord, false);
	}

	static String line(File gradle, String coord, boolean isPlatform) {
		boolean kts = gradle != null && gradle.getName().endsWith(".kts");
		if (isPlatform) {
			return kts ? "implementation(platform(\"" + coord + "\"))" : "implementation platform('" + coord + "')";
		}
		return kts ? "implementation(\"" + coord + "\")" : "implementation '" + coord + "'";
	}

	/** Adds the dependency. Returns the new file text, or null when group:artifact is already there. */
	static String insert(String text, String coordLine, String group, String artifact) {
		if (text.contains(group + ":" + artifact + ":") || text.contains(group + ":" + artifact + "'") || text.contains(group + ":" + artifact + "\"")) return null;
		Matcher m = DEPS.matcher(text);
		int at = -1, endOfLine = -1;
		while (m.find()) {
			at = m.start();
			endOfLine = m.end();
		}
		if (at < 0) return null;
		String nl = text.indexOf("\r\n") >= 0 ? "\r\n" : "\n";
		String head = text.substring(0, endOfLine);
		if (!head.endsWith("\n")) head += nl;
		String tail = text.substring(endOfLine);
		if (tail.startsWith("\n")) tail = tail.substring(1);
		else if (tail.startsWith("\r\n")) tail = tail.substring(2);
		return head + "    " + coordLine + nl + tail;
	}

	/** Removes the matching group:artifact declaration line (or alias line) from build.gradle(.kts). */
	static String remove(String text, String group, String artifact, String alias) {
		if (text == null) return null;
		String nl = text.indexOf("\r\n") >= 0 ? "\r\n" : "\n";
		String[] lines = text.split("\n", -1);
		StringBuilder sb = new StringBuilder();
		boolean removed = false;
		String gaNeedle1 = group + ":" + artifact + ":";
		String gaNeedle2 = group + ":" + artifact + "'";
		String gaNeedle3 = group + ":" + artifact + "\"";
		for (int i = 0; i < lines.length; i++) {
			String raw = lines[i];
			String clean = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
			boolean match = false;
			if (!removed) {
				if (alias != null && alias.length() > 0 && clean.contains(alias) && DECL_LINE.matcher(clean).find()) {
					match = true;
				} else if (group != null && artifact != null && DECL_LINE.matcher(clean).find()
						&& (clean.contains(gaNeedle1) || clean.contains(gaNeedle2) || clean.contains(gaNeedle3))) {
					match = true;
				}
			}
			if (match) {
				removed = true;
				continue;
			}
			if (sb.length() > 0) sb.append(nl);
			sb.append(clean);
		}
		return removed ? sb.toString() : null;
	}

	/** Updates the version of an existing group:artifact coordinate line inside build.gradle(.kts). */
	static String replaceVersion(String text, String group, String artifact, String newVersion) {
		if (text == null || group == null || artifact == null || newVersion == null || newVersion.trim().isEmpty()) return null;
		String v = newVersion.trim();
		Pattern p = Pattern.compile("((['\"])" + Pattern.quote(group + ":" + artifact) + ":)([^'\"]+)(\\2)");
		Matcher m = p.matcher(text);
		if (!m.find()) return null;
		return m.replaceFirst("$1" + Matcher.quoteReplacement(v) + "$4");
	}
}
