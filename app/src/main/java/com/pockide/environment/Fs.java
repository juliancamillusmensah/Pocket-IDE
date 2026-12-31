package com.pockide.environment;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** File helpers, ZIP import/export and project-wide search. No Android dependency. */
final class Fs {
	private Fs() {}

	static final class Hit {
		File file;
		int line, col, len;
		String preview;
	}

	static String read(File f) {
		try {
			FileInputStream in = new FileInputStream(f);
			try {
				ByteArrayOutputStream bo = new ByteArrayOutputStream((int) Math.max(16, f.length()));
				byte[] b = new byte[16384];
				int r;
				while ((r = in.read(b)) > 0) bo.write(b, 0, r);
				return new String(bo.toByteArray(), "UTF-8");
			} finally {
				in.close();
			}
		} catch (Exception e) {
			return "";
		}
	}

	static boolean write(File f, String s) {
		try {
			File p = f.getParentFile();
			if (p != null) p.mkdirs();
			File tmp = new File(f.getPath() + ".tmp");
			FileOutputStream o = new FileOutputStream(tmp);
			try {
				o.write(s.getBytes("UTF-8"));
			} finally {
				o.close();
			}
			// rename over the target first (atomic on Android); only delete as a fallback so a failed save never loses the old file
			if (tmp.renameTo(f)) return true;
			if (f.exists() && !f.delete()) {
				tmp.delete();
				return false;
			}
			return tmp.renameTo(f);
		} catch (Exception e) {
			return false;
		}
	}

	/** Short badge text and color for a file type, used by the explorer, tabs and palette. */
	static String badge(String name) {
		String e = ext(name);
		if (e.equals("js") || e.equals("mjs") || e.equals("cjs")) return "JS";
		if (e.equals("jsx")) return "JSX";
		if (e.equals("ts")) return "TS";
		if (e.equals("tsx")) return "TSX";
		if (e.equals("html") || e.equals("htm")) return "<>";
		if (e.equals("css") || e.equals("scss")) return "#";
		if (e.equals("json") || e.equals("poc")) return "{}";
		if (e.equals("java")) return "J";
		if (e.equals("kt") || e.equals("kts")) return "K";
		if (e.equals("py")) return "Py";
		if (e.equals("xml")) return "</>";
		if (e.equals("md")) return "M↓";
		if (e.equals("sh")) return "$";
		if (e.equals("yml") || e.equals("yaml")) return "Y";
		if (e.equals("c") || e.equals("h")) return "C";
		if (e.equals("cpp") || e.equals("hpp") || e.equals("cc")) return "C+";
		if (e.equals("png") || e.equals("jpg") || e.equals("jpeg") || e.equals("gif") || e.equals("webp") || e.equals("svg")) return "▣";
		return "≡";
	}

	static int kindColor(String name) {
		String e = ext(name);
		if (e.equals("js") || e.equals("mjs") || e.equals("cjs") || e.equals("jsx")) return 0xFFE5C07B;
		if (e.equals("ts") || e.equals("tsx")) return 0xFF4C9BE8;
		if (e.equals("html") || e.equals("htm")) return 0xFFE8734A;
		if (e.equals("css") || e.equals("scss")) return 0xFF5BA4E6;
		if (e.equals("json") || e.equals("poc")) return 0xFFD8B24A;
		if (e.equals("java")) return 0xFFE06C75;
		if (e.equals("kt") || e.equals("kts")) return 0xFFB07CE8;
		if (e.equals("py")) return 0xFF5FB3A1;
		if (e.equals("xml")) return 0xFF7FC27F;
		if (e.equals("md")) return 0xFF8AA1B8;
		if (e.equals("sh")) return 0xFF98C379;
		if (e.equals("yml") || e.equals("yaml")) return 0xFFD19A66;
		if (e.equals("c") || e.equals("h") || e.equals("cpp") || e.equals("hpp") || e.equals("cc")) return 0xFF6C9EF8;
		if (e.equals("png") || e.equals("jpg") || e.equals("jpeg") || e.equals("gif") || e.equals("webp") || e.equals("svg")) return 0xFFC678DD;
		return 0xFF8A94A0;
	}

	static String ext(String name) {
		int i = name.lastIndexOf('.');
		return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.ROOT);
	}

	/** Stable accent color for a project name (home screen avatars). */
	static int hashColor(String s) {
		int[] pal = {0xFF4C9BE8, 0xFFE8734A, 0xFF7FC27F, 0xFFB07CE8, 0xFFD8B24A, 0xFF5FB3A1, 0xFFE06C75, 0xFF6C9EF8};
		int h = 0;
		for (int i = 0; i < s.length(); i++) h = h * 31 + s.charAt(i);
		return pal[(h & 0x7fffffff) % pal.length];
	}

	/** Human readable size, e.g. "12 KB". */
	static String size(long b) {
		if (b < 1024) return b + " B";
		if (b < 1024 * 1024) return (b / 1024) + " KB";
		return String.format(Locale.US, "%.1f MB", b / 1048576.0);
	}

	static boolean isBinary(File f) {
		try {
			FileInputStream in = new FileInputStream(f);
			try {
				byte[] b = new byte[4096];
				int r = in.read(b);
				for (int i = 0; i < r; i++) if (b[i] == 0) return true;
			} finally {
				in.close();
			}
		} catch (Exception ignored) {
		}
		return false;
	}

	static void delete(File f) {
		if (f.isDirectory()) {
			File[] c = f.listFiles();
			if (c != null) for (File x : c) delete(x);
		}
		f.delete();
	}

	static String safeName(String n) {
		n = n.trim().replace('\\', '/');
		while (n.startsWith("/")) n = n.substring(1);
		StringBuilder sb = new StringBuilder();
		for (String part : n.split("/")) {
			part = part.replaceAll("[\\\\:*?\"<>|]", "_").trim();
			if (part.length() == 0 || part.equals(".") || part.equals("..")) continue;
			if (sb.length() > 0) sb.append('/');
			sb.append(part);
		}
		return sb.toString();
	}

	static boolean isInside(File dir, File f) {
		try {
			String d = dir.getCanonicalPath();
			String p = f.getCanonicalPath();
			return p.equals(d) || p.startsWith(d + File.separator);
		} catch (IOException e) {
			return false;
		}
	}

	static boolean copy(File src, File dst) {
		try {
			if (src.isDirectory()) {
				if (isInside(src, dst)) return false;
				dst.mkdirs();
				File[] c = src.listFiles();
				if (c != null) for (File x : c) if (!copy(x, new File(dst, x.getName()))) return false;
				return true;
			}
			File p = dst.getParentFile();
			if (p != null) p.mkdirs();
			InputStream in = new FileInputStream(src);
			OutputStream o = new FileOutputStream(dst);
			try {
				byte[] b = new byte[16384];
				int r;
				while ((r = in.read(b)) > 0) o.write(b, 0, r);
			} finally {
				in.close();
				o.close();
			}
			return true;
		} catch (IOException e) {
			return false;
		}
	}

	/** Move a file or directory into destDir. Returns the new location or null on failure. */
	static File move(File src, File destDir) {
		File dst = new File(destDir, src.getName());
		if (dst.exists() || (src.isDirectory() && isInside(src, destDir))) return null;
		if (src.renameTo(dst)) return dst;
		if (copy(src, dst)) {
			delete(src);
			return dst;
		}
		return null;
	}

	static boolean hidden(File f) {
		String n = f.getName();
		return n.equals(".git") || n.equals(LocalGit.DIR) || n.equals("node_modules") || n.equals(".DS_Store") || n.endsWith(".tmp");
	}

	static ArrayList<File> children(File dir) {
		ArrayList<File> r = new ArrayList<File>();
		File[] fs = dir.listFiles();
		if (fs != null) for (File f : fs) if (!hidden(f)) r.add(f);
		Collections.sort(r, new Comparator<File>() {
			@Override
			public int compare(File a, File b) {
				if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
				return a.getName().compareToIgnoreCase(b.getName());
			}
		});
		return r;
	}

	static void walk(File dir, ArrayList<File> out, boolean dirs, int limit) {
		for (File f : children(dir)) {
			if (out.size() >= limit) return;
			if (f.isDirectory()) {
				if (dirs) out.add(f);
				walk(f, out, dirs, limit);
			} else if (!dirs) out.add(f);
		}
	}

	static String rel(File root, File f) {
		String r = root.getPath();
		String p = f.getPath();
		if (p.startsWith(r)) p = p.substring(r.length());
		while (p.startsWith("/")) p = p.substring(1);
		return p;
	}

	static int count(File dir) {
		ArrayList<File> l = new ArrayList<File>();
		walk(dir, l, false, 100000);
		return l.size();
	}

	// ---- fuzzy matching for quick switcher & explorer search ----

	/** Subsequence score; <0 means no match, higher is better. */
	static int fuzzy(String query, String target) {
		if (query.length() == 0) return 0;
		String q = query.toLowerCase(Locale.ROOT), t = target.toLowerCase(Locale.ROOT);
		int score = 0, ti = 0, last = -2;
		for (int i = 0; i < q.length(); i++) {
			int f = t.indexOf(q.charAt(i), ti);
			if (f < 0) return -1;
			score += 10;
			if (f == last + 1) score += 15;
			if (f == 0 || t.charAt(f - 1) == '/' || t.charAt(f - 1) == '.' || t.charAt(f - 1) == '_' || t.charAt(f - 1) == '-') score += 10;
			last = f;
			ti = f + 1;
		}
		int slash = t.lastIndexOf('/');
		if (t.indexOf(q, slash + 1) >= 0) score += 40;
		return score - target.length() / 8;
	}

	// ---- zip ----

	static void zip(File dir, OutputStream os) throws IOException {
		zipInternal(dir, os, false);
	}

	/** Exports a project archive while skipping heavy transient build caches. */
	static void zipProject(File dir, OutputStream os) throws IOException {
		zipInternal(dir, os, true);
	}

	static boolean shouldSkipForZip(String relPath) {
		String norm = relPath.replace('\\', '/');
		String[] parts = norm.split("/");
		for (String p : parts) {
			if (p.equals("build") || p.equals(".gradle") || p.equals("localbuild")
					|| p.equals(".android-preview") || p.equals(".cxx")
					|| p.equals(".git") || p.equals(".ps") || p.equals("APK")) {
				return true;
			}
		}
		return false;
	}

	static final class ZipSummary {
		int includedFiles;
		long includedBytes;
		int skippedFiles;
		long skippedBytes;
	}

	static ZipSummary zipSummary(File dir) {
		ZipSummary s = new ZipSummary();
		if (dir == null || !dir.isDirectory()) return s;
		walkSummary(dir, dir, false, s);
		return s;
	}

	private static void walkSummary(File root, File dir, boolean underHidden, ZipSummary s) {
		File[] fs = dir.listFiles();
		if (fs == null) return;
		for (File f : fs) {
			boolean h = underHidden || hidden(f);
			if (f.isDirectory()) {
				walkSummary(root, f, h, s);
			} else {
				String relPath = rel(root, f).replace(File.separatorChar, '/');
				if (h || shouldSkipForZip(relPath)) {
					s.skippedFiles++;
					s.skippedBytes += f.length();
				} else {
					s.includedFiles++;
					s.includedBytes += f.length();
				}
			}
		}
	}

	private static void zipInternal(File dir, OutputStream os, boolean skipCaches) throws IOException {
		ZipOutputStream z = new ZipOutputStream(os);
		try {
			ArrayList<File> all = new ArrayList<File>();
			walk(dir, all, false, 100000);
			byte[] b = new byte[16384];
			for (File f : all) {
				String relPath = rel(dir, f).replace(File.separatorChar, '/');
				if (skipCaches && shouldSkipForZip(relPath)) continue;
				z.putNextEntry(new ZipEntry(relPath));
				InputStream in = new BufferedInputStream(new FileInputStream(f));
				try {
					int r;
					while ((r = in.read(b)) > 0) z.write(b, 0, r);
				} finally {
					in.close();
				}
				z.closeEntry();
			}
			// keep empty folders
			ArrayList<File> dirs = new ArrayList<File>();
			walk(dir, dirs, true, 100000);
			for (File d : dirs) {
				String relPath = rel(dir, d).replace(File.separatorChar, '/');
				if (skipCaches && shouldSkipForZip(relPath)) continue;
				File[] c = d.listFiles();
				if (c == null || c.length == 0) {
					z.putNextEntry(new ZipEntry(relPath + "/"));
					z.closeEntry();
				}
			}
		} finally {
			z.finish();
			z.flush();
		}
	}

	/** Extracts a zip stream into destDir. Rejects entries that would escape destDir. Returns file count. */
	static int unzip(InputStream is, File destDir) throws IOException {
		ZipInputStream z = new ZipInputStream(new BufferedInputStream(is));
		int n = 0;
		byte[] b = new byte[16384];
		ZipEntry e;
		destDir.mkdirs();
		long total = 0;
		while ((e = z.getNextEntry()) != null) {
			String name = e.getName().replace('\\', '/');
			if (name.startsWith("__MACOSX/") || name.endsWith(".DS_Store")) continue;
			File out = new File(destDir, name);
			if (!isInside(destDir, out)) continue;
			if (e.isDirectory() || name.endsWith("/")) {
				out.mkdirs();
				continue;
			}
			File p = out.getParentFile();
			if (p != null) p.mkdirs();
			FileOutputStream o = new FileOutputStream(out);
			try {
				int r;
				while ((r = z.read(b)) > 0) {
					total += r;
					if (total > 400L * 1024 * 1024) throw new IOException("Archive too large");
					o.write(b, 0, r);
				}
			} finally {
				o.close();
			}
			n++;
		}
		return n;
	}

	/** If the extracted dir contains exactly one folder and nothing else, move its content up. */
	static void flattenSingleRoot(File dir) {
		File[] c = dir.listFiles();
		if (c == null || c.length != 1 || !c[0].isDirectory()) return;
		File inner = c[0];
		File[] cc = inner.listFiles();
		if (cc == null) return;
		for (File f : cc) f.renameTo(new File(dir, f.getName()));
		inner.delete();
	}

	// ---- search / replace ----

	static Pattern pattern(String q, boolean regex, boolean matchCase, boolean word) {
		String p = regex ? q : Pattern.quote(q);
		if (word) p = "\\b" + p + "\\b";
		int flags = Pattern.MULTILINE;
		if (!matchCase) flags |= Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
		return Pattern.compile(p, flags);
	}

	static ArrayList<Hit> search(File root, Pattern p, int maxHits) {
		return searchFiltered(root, p, "", maxHits);
	}

	static ArrayList<Hit> searchFiltered(File root, Pattern p, String filter, int maxHits) {
		ArrayList<File> files = new ArrayList<File>();
		walk(root, files, false, 20000);
		ArrayList<Hit> hits = new ArrayList<Hit>();
		String fTrim = filter == null ? "" : filter.trim().toLowerCase(Locale.ROOT);
		for (File f : files) {
			if (hits.size() >= maxHits) break;
			if (fTrim.length() > 0 && !matchesFilter(rel(root, f), fTrim)) continue;
			searchFile(f, p, hits, maxHits);
		}
		return hits;
	}

	static boolean matchesFilter(String relPath, String filter) {
		String rl = relPath.toLowerCase(Locale.ROOT);
		for (String part : filter.split(",")) {
			String g = part.trim();
			if (g.length() == 0) continue;
			if (g.startsWith("*.")) {
				if (rl.endsWith(g.substring(1))) return true;
			} else if (rl.contains(g)) {
				return true;
			}
		}
		return false;
	}

	static void searchFile(File f, Pattern p, ArrayList<Hit> hits, int maxHits) {
		if (f.length() > 2 * 1024 * 1024 || isBinary(f)) return;
		String text = read(f);
		searchText(f, text, p, hits, maxHits);
	}

	static void searchText(File f, String text, Pattern p, ArrayList<Hit> hits, int maxHits) {
		Matcher m = p.matcher(text);
		int line = 0, lineStart = 0, scanned = 0;
		while (m.find() && hits.size() < maxHits) {
			if (m.end() == m.start()) continue;
			for (int i = scanned; i < m.start(); i++) {
				if (text.charAt(i) == '\n') {
					line++;
					lineStart = i + 1;
				}
			}
			scanned = m.start();
			int le = text.indexOf('\n', m.start());
			if (le < 0) le = text.length();
			Hit h = new Hit();
			h.file = f;
			h.line = line;
			h.col = m.start() - lineStart;
			h.len = m.end() - m.start();
			String pv = text.substring(lineStart, Math.min(le, lineStart + 200)).trim();
			h.preview = pv;
			hits.add(h);
		}
	}

	/** Replace in one file. Returns the number of replacements. */
	static int replaceInFile(File f, Pattern p, String repl, boolean regex) {
		if (f.length() > 2 * 1024 * 1024 || isBinary(f)) return 0;
		String text = read(f);
		Matcher m = p.matcher(text);
		int n = 0;
		StringBuffer sb = new StringBuffer();
		while (m.find()) {
			if (m.end() == m.start()) continue;
			m.appendReplacement(sb, regex ? repl : Matcher.quoteReplacement(repl));
			n++;
		}
		if (n == 0) return 0;
		m.appendTail(sb);
		write(f, sb.toString());
		return n;
	}

	/** Replaces a single Hit (line/col/len) in its file. Returns true on success. */
	static boolean replaceSingleHit(Hit h, Pattern p, String repl, boolean regex) {
		if (h == null || h.file == null || !h.file.isFile() || isBinary(h.file)) return false;
		String text = read(h.file);
		int line = 0, ls = 0;
		for (int i = 0; i < text.length() && line < h.line; i++) {
			if (text.charAt(i) == '\n') {
				line++;
				ls = i + 1;
			}
		}
		int start = ls + h.col;
		int end = start + h.len;
		if (start < 0 || end > text.length() || end < start) return false;
		String sub = text.substring(start, end);
		String out;
		if (regex && p != null) {
			Matcher m = p.matcher(sub);
			out = m.matches() ? m.replaceFirst(repl) : repl;
		} else {
			out = repl;
		}
		return write(h.file, text.substring(0, start) + out + text.substring(end));
	}

	/** Previews replacing matches in a single line (supporting regex groups like $1 safely). */
	static String previewReplacement(String line, Pattern p, String repl, boolean regex) {
		if (line == null || p == null || repl == null) return line;
		try {
			Matcher m = p.matcher(line);
			return m.replaceAll(regex ? repl : Matcher.quoteReplacement(repl));
		} catch (Exception e) {
			return line;
		}
	}

	static ArrayList<File> filesWithHits(ArrayList<Hit> hits) {
		ArrayList<File> r = new ArrayList<File>();
		for (Hit h : hits) if (!r.contains(h.file)) r.add(h.file);
		return r;
	}

	static String[] sortedNames(File dir, boolean dirsOnly) {
		ArrayList<String> r = new ArrayList<String>();
		for (File f : children(dir)) if (f.isDirectory() == dirsOnly) r.add(f.getName());
		String[] a = r.toArray(new String[0]);
		Arrays.sort(a, String.CASE_INSENSITIVE_ORDER);
		return a;
	}
}
