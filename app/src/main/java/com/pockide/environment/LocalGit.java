package com.pockide.environment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Local snapshot-backed version control stored under <project>/.pocketsyntax_vcs/.
 * Supports init, working tree status, unified line diffs, commits, branches, switching, and file restore.
 */
final class LocalGit {
	static final String DIR = ".pocketsyntax_vcs";

	static final class Change {
		static final String ADDED = "A", MODIFIED = "M", DELETED = "D";
		final String kind;
		final String rel;

		Change(String kind, String rel) {
			this.kind = kind;
			this.rel = rel;
		}
	}

	static final class Commit {
		final String id;
		final String branch;
		final String parent;
		final String message;
		final long time;
		final int changedCount;
		final Map<String, String> files; // relPath -> blob hash

		Commit(String id, String branch, String parent, String message, long time, int changedCount, Map<String, String> files) {
			this.id = id;
			this.branch = branch;
			this.parent = parent;
			this.message = message;
			this.time = time;
			this.changedCount = changedCount;
			this.files = files;
		}

		String shortId() {
			return id.length() > 7 ? id.substring(0, 7) : id;
		}
	}

	static final class DiffLine {
		final char kind; // ' ', '+', '-', '@'
		final String text;

		DiffLine(char kind, String text) {
			this.kind = kind;
			this.text = text;
		}
	}

	private LocalGit() {}

	private static File vcsDir(File project) {
		return new File(project, DIR);
	}

	private static File blobsDir(File project) {
		return new File(vcsDir(project), "blobs");
	}

	private static File metaFile(File project) {
		return new File(vcsDir(project), "repo.json");
	}

	static boolean isRepo(File project) {
		return project != null && metaFile(project).isFile();
	}

	static String currentBranch(File project) {
		JSONObject m = readMeta(project);
		return m == null ? "main" : m.optString("head", "main");
	}

	static List<String> branches(File project) {
		ArrayList<String> out = new ArrayList<String>();
		JSONObject m = readMeta(project);
		if (m == null) return out;
		JSONObject br = m.optJSONObject("branches");
		if (br == null) return out;
		Iterator<String> it = br.keys();
		while (it.hasNext()) out.add(it.next());
		Collections.sort(out);
		return out;
	}

	static String init(File project, String initialMessage) throws Exception {
		File vd = vcsDir(project);
		if (!vd.isDirectory() && !vd.mkdirs()) throw new IllegalStateException("Cannot create VCS folder");
		blobsDir(project).mkdirs();
		JSONObject m = new JSONObject();
		m.put("head", "main");
		m.put("branches", new JSONObject().put("main", ""));
		m.put("commits", new JSONArray());
		writeMeta(project, m);
		return commit(project, initialMessage == null || initialMessage.trim().length() == 0 ? "Initial commit" : initialMessage.trim());
	}

	static List<Change> status(File project) {
		ArrayList<Change> out = new ArrayList<Change>();
		if (!isRepo(project)) return out;
		Map<String, String> head = headFiles(project);
		Map<String, String> work = scanWorkingHashes(project);
		TreeSet<String> all = new TreeSet<String>();
		all.addAll(head.keySet());
		all.addAll(work.keySet());
		for (String rel : all) {
			String h = head.get(rel);
			String w = work.get(rel);
			if (h == null && w != null) out.add(new Change(Change.ADDED, rel));
			else if (h != null && w == null) out.add(new Change(Change.DELETED, rel));
			else if (h != null && !h.equals(w)) out.add(new Change(Change.MODIFIED, rel));
		}
		return out;
	}

	static String commit(File project, String message) throws Exception {
		if (!isRepo(project)) throw new IllegalStateException("Not initialized");
		String msg = message == null ? "" : message.trim();
		if (msg.length() == 0) throw new IllegalArgumentException("Enter a commit message");
		JSONObject m = readMeta(project);
		String branch = m.optString("head", "main");
		JSONObject br = m.optJSONObject("branches");
		if (br == null) {
			br = new JSONObject();
			m.put("branches", br);
		}
		String parent = br.optString(branch, "");
		Map<String, String> prev = headFiles(project);
		Map<String, String> snap = new HashMap<String, String>();
		ArrayList<File> files = listTrackable(project);
		for (File f : files) {
			String rel = Fs.rel(project, f);
			byte[] data = readBytes(f);
			String hash = sha256(data);
			writeBlob(project, hash, data);
			snap.put(rel, hash);
		}
		int changed = diffCount(prev, snap);
		if (parent.length() > 0 && changed == 0) throw new IllegalStateException("Working tree clean — nothing to commit");

		long now = System.currentTimeMillis();
		String id = sha256((branch + "|" + parent + "|" + now + "|" + msg + "|" + snap.size()).getBytes("UTF-8")).substring(0, 16);

		JSONObject c = new JSONObject();
		c.put("id", id);
		c.put("branch", branch);
		c.put("parent", parent);
		c.put("message", msg);
		c.put("time", now);
		c.put("changed", changed);
		JSONObject fm = new JSONObject();
		for (Map.Entry<String, String> e : snap.entrySet()) fm.put(e.getKey(), e.getValue());
		c.put("files", fm);

		JSONArray commits = m.optJSONArray("commits");
		if (commits == null) {
			commits = new JSONArray();
			m.put("commits", commits);
		}
		commits.put(c);
		br.put(branch, id);
		writeMeta(project, m);
		return id;
	}

	/** Commits reachable from the active branch head, newest first. */
	static List<Commit> history(File project) {
		ArrayList<Commit> out = new ArrayList<Commit>();
		JSONObject m = readMeta(project);
		if (m == null) return out;
		String branch = m.optString("head", "main");
		JSONObject br = m.optJSONObject("branches");
		String tip = br == null ? "" : br.optString(branch, "");
		if (tip.length() == 0) return out;
		Map<String, Commit> all = parseCommits(m);
		String cur = tip;
		HashSet<String> seen = new HashSet<String>();
		while (cur != null && cur.length() > 0 && seen.add(cur)) {
			Commit c = all.get(cur);
			if (c == null) break;
			out.add(c);
			cur = c.parent;
		}
		return out;
	}

	/** Commits on the active branch where relPath was created or changed, newest first. */
	static List<Commit> fileHistory(File project, String relPath) {
		ArrayList<Commit> out = new ArrayList<Commit>();
		if (project == null || relPath == null || relPath.isEmpty()) return out;
		List<Commit> all = history(project);
		if (all.isEmpty()) return out;
		JSONObject m = readMeta(project);
		Map<String, Commit> byId = m == null ? Collections.<String, Commit>emptyMap() : parseCommits(m);
		for (Commit c : all) {
			String curH = c.files.get(relPath);
			Commit parent = c.parent != null && !c.parent.isEmpty() ? byId.get(c.parent) : null;
			String prevH = parent == null ? null : parent.files.get(relPath);
			if (curH == null && prevH == null) continue;
			if (curH != null && curH.equals(prevH)) continue;
			out.add(c);
		}
		return out;
	}

	/** Reads a commit's version of relPath as UTF-8 text (empty if not present). */
	static String commitFileText(File project, Commit commit, String relPath) {
		if (project == null || commit == null || relPath == null) return "";
		String h = commit.files.get(relPath);
		return h == null ? "" : readBlobText(project, h);
	}

	static void createBranch(File project, String name, boolean switchTo) throws Exception {
		String clean = safeBranch(name);
		if (clean.length() == 0) throw new IllegalArgumentException("Enter a valid branch name");
		JSONObject m = readMeta(project);
		if (m == null) throw new IllegalStateException("Not initialized");
		JSONObject br = m.getJSONObject("branches");
		if (br.has(clean)) throw new IllegalStateException("Branch '" + clean + "' already exists");
		String head = m.getString("head");
		br.put(clean, br.optString(head, ""));
		if (switchTo) m.put("head", clean);
		writeMeta(project, m);
	}

	static void switchBranch(File project, String target) throws Exception {
		JSONObject m = readMeta(project);
		if (m == null) throw new IllegalStateException("Not initialized");
		JSONObject br = m.getJSONObject("branches");
		if (!br.has(target)) throw new IllegalArgumentException("Unknown branch: " + target);
		String tip = br.optString(target, "");
		Map<String, Commit> all = parseCommits(m);
		Commit tc = tip.length() > 0 ? all.get(tip) : null;
		Map<String, String> targetFiles = tc == null ? Collections.emptyMap() : tc.files;

		// Remove tracked files that don't exist in target branch
		Map<String, String> currentWork = scanWorkingHashes(project);
		for (String rel : currentWork.keySet()) {
			if (!targetFiles.containsKey(rel)) {
				File f = new File(project, rel);
				if (f.isFile()) f.delete();
			}
		}
		// Write target branch files
		for (Map.Entry<String, String> e : targetFiles.entrySet()) {
			byte[] data = readBlob(project, e.getValue());
			if (data != null) {
				File dst = new File(project, e.getKey());
				File p = dst.getParentFile();
				if (p != null) p.mkdirs();
				writeBytes(dst, data);
			}
		}
		m.put("head", target);
		writeMeta(project, m);
	}

	static void deleteBranch(File project, String target) throws Exception {
		JSONObject m = readMeta(project);
		if (m == null) throw new IllegalStateException("Not initialized");
		String head = m.getString("head");
		if (head.equals(target)) throw new IllegalStateException("Cannot delete the active branch");
		JSONObject br = m.getJSONObject("branches");
		br.remove(target);
		writeMeta(project, m);
	}

	static boolean restoreFile(File project, String rel) {
		Map<String, String> head = headFiles(project);
		String hash = head.get(rel);
		if (hash == null) {
			// File was newly added (untracked in HEAD) — remove it
			File f = new File(project, rel);
			return f.isFile() && f.delete();
		}
		byte[] data = readBlob(project, hash);
		if (data == null) return false;
		try {
			File dst = new File(project, rel);
			File p = dst.getParentFile();
			if (p != null) p.mkdirs();
			writeBytes(dst, data);
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	static boolean restoreFileFromCommit(File project, Commit commit, String rel) {
		String hash = commit.files.get(rel);
		if (hash == null) return false;
		byte[] data = readBlob(project, hash);
		if (data == null) return false;
		try {
			File dst = new File(project, rel);
			File p = dst.getParentFile();
			if (p != null) p.mkdirs();
			writeBytes(dst, data);
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	/** Computes a compact unified diff between HEAD and the current working copy of rel. */
	static List<DiffLine> diffWorking(File project, String rel) {
		Map<String, String> head = headFiles(project);
		String oldText = "";
		String hh = head.get(rel);
		if (hh != null) {
			byte[] b = readBlob(project, hh);
			if (b != null) oldText = new String(b, java.nio.charset.StandardCharsets.UTF_8);
		}
		File wf = new File(project, rel);
		String newText = wf.isFile() ? Fs.read(wf) : "";
		return unifiedDiff(rel, oldText, newText);
	}

	/** Computes a compact unified diff between a commit and its parent for all changed files. */
	static List<DiffLine> diffCommit(File project, Commit commit) {
		ArrayList<DiffLine> out = new ArrayList<DiffLine>();
		JSONObject m = readMeta(project);
		Map<String, Commit> all = m == null ? Collections.emptyMap() : parseCommits(m);
		Commit parent = commit.parent.length() > 0 ? all.get(commit.parent) : null;
		Map<String, String> pf = parent == null ? Collections.emptyMap() : parent.files;
		TreeSet<String> keys = new TreeSet<String>();
		keys.addAll(pf.keySet());
		keys.addAll(commit.files.keySet());
		int filesShown = 0;
		for (String rel : keys) {
			String a = pf.get(rel);
			String b = commit.files.get(rel);
			if (a != null && a.equals(b)) continue;
			if (++filesShown > 15) {
				out.add(new DiffLine('@', "... more files omitted"));
				break;
			}
			String oldT = a == null ? "" : readBlobText(project, a);
			String newT = b == null ? "" : readBlobText(project, b);
			out.addAll(unifiedDiff(rel, oldT, newT));
		}
		return out;
	}

	static List<DiffLine> unifiedDiff(String rel, String oldText, String newText) {
		ArrayList<DiffLine> out = new ArrayList<DiffLine>();
		out.add(new DiffLine('@', "@@ " + rel + " @@"));
		String[] a = oldText.length() == 0 ? new String[0] : oldText.split("\n", -1);
		String[] b = newText.length() == 0 ? new String[0] : newText.split("\n", -1);
		if (a.length > 600 || b.length > 600) {
			out.add(new DiffLine('@', "(File large: showing summary — " + a.length + " -> " + b.length + " lines)"));
			return out;
		}
		// Simple LCS diff matrix
		int n = a.length, m = b.length;
		int[][] dp = new int[n + 1][m + 1];
		for (int i = n - 1; i >= 0; i--) {
			for (int j = m - 1; j >= 0; j--) {
				if (a[i].equals(b[j])) dp[i][j] = dp[i + 1][j + 1] + 1;
				else dp[i][j] = Math.max(dp[i + 1][j], dp[i][j + 1]);
			}
		}
		ArrayList<DiffLine> raw = new ArrayList<DiffLine>();
		int i = 0, j = 0;
		while (i < n && j < m) {
			if (a[i].equals(b[j])) {
				raw.add(new DiffLine(' ', a[i]));
				i++;
				j++;
			} else if (dp[i + 1][j] >= dp[i][j + 1]) {
				raw.add(new DiffLine('-', a[i]));
				i++;
			} else {
				raw.add(new DiffLine('+', b[j]));
				j++;
			}
		}
		while (i < n) raw.add(new DiffLine('-', a[i++]));
		while (j < m) raw.add(new DiffLine('+', b[j++]));

		// Keep 2 lines of context around every change
		boolean[] keep = new boolean[raw.size()];
		for (int k = 0; k < raw.size(); k++) {
			if (raw.get(k).kind != ' ') {
				for (int c = Math.max(0, k - 2); c <= Math.min(raw.size() - 1, k + 2); c++) keep[c] = true;
			}
		}
		boolean skipped = false;
		for (int k = 0; k < raw.size(); k++) {
			if (keep[k]) {
				out.add(raw.get(k));
				skipped = false;
			} else if (!skipped) {
				out.add(new DiffLine('@', "..."));
				skipped = true;
			}
		}
		if (out.size() == 1) out.add(new DiffLine(' ', "(No line changes)"));
		return out;
	}

	private static String safeBranch(String name) {
		if (name == null) return "";
		return name.trim().replaceAll("[^A-Za-z0-9._/-]", "-").replaceAll("^/+|/+$", "");
	}

	private static int diffCount(Map<String, String> a, Map<String, String> b) {
		Set<String> all = new HashSet<String>();
		all.addAll(a.keySet());
		all.addAll(b.keySet());
		int c = 0;
		for (String k : all) {
			String x = a.get(k), y = b.get(k);
			if (x == null || !x.equals(y)) c++;
		}
		return c;
	}

	private static Map<String, String> headFiles(File project) {
		JSONObject m = readMeta(project);
		if (m == null) return Collections.emptyMap();
		String head = m.optString("head", "main");
		JSONObject br = m.optJSONObject("branches");
		String tip = br == null ? "" : br.optString(head, "");
		if (tip.length() == 0) return Collections.emptyMap();
		Commit c = parseCommits(m).get(tip);
		return c == null ? Collections.emptyMap() : c.files;
	}

	private static Map<String, Commit> parseCommits(JSONObject m) {
		HashMap<String, Commit> map = new HashMap<String, Commit>();
		JSONArray arr = m.optJSONArray("commits");
		if (arr == null) return map;
		for (int i = 0; i < arr.length(); i++) {
			JSONObject o = arr.optJSONObject(i);
			if (o == null) continue;
			HashMap<String, String> files = new HashMap<String, String>();
			JSONObject fm = o.optJSONObject("files");
			if (fm != null) {
				Iterator<String> it = fm.keys();
				while (it.hasNext()) {
					String k = it.next();
					files.put(k, fm.optString(k, ""));
				}
			}
			Commit c = new Commit(
					o.optString("id", ""),
					o.optString("branch", "main"),
					o.optString("parent", ""),
					o.optString("message", ""),
					o.optLong("time", 0),
					o.optInt("changed", 0),
					files);
			map.put(c.id, c);
		}
		return map;
	}

	private static Map<String, String> scanWorkingHashes(File project) {
		HashMap<String, String> out = new HashMap<String, String>();
		for (File f : listTrackable(project)) {
			try {
				out.put(Fs.rel(project, f), sha256(readBytes(f)));
			} catch (Exception ignored) {
			}
		}
		return out;
	}

	private static ArrayList<File> listTrackable(File project) {
		ArrayList<File> out = new ArrayList<File>();
		walkTrackable(project, out, 800);
		return out;
	}

	private static void walkTrackable(File dir, ArrayList<File> out, int limit) {
		if (out.size() >= limit) return;
		File[] fs = dir.listFiles();
		if (fs == null) return;
		Arrays.sort(fs, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
		for (File f : fs) {
			String n = f.getName();
			if (DIR.equals(n) || ".git".equals(n) || ".gradle".equals(n) || "build".equals(n) || "localbuild".equals(n)) continue;
			if (f.isDirectory()) walkTrackable(f, out, limit);
			else if (f.length() <= 2_000_000) out.add(f);
			if (out.size() >= limit) return;
		}
	}

	private static JSONObject readMeta(File project) {
		try {
			File mf = metaFile(project);
			if (!mf.isFile()) return null;
			return new JSONObject(Fs.read(mf));
		} catch (Exception e) {
			return null;
		}
	}

	private static void writeMeta(File project, JSONObject m) throws Exception {
		Fs.write(metaFile(project), m.toString(2));
	}

	private static void writeBlob(File project, String hash, byte[] data) throws Exception {
		File bf = new File(blobsDir(project), hash);
		if (!bf.isFile()) writeBytes(bf, data);
	}

	private static byte[] readBlob(File project, String hash) {
		File bf = new File(blobsDir(project), hash);
		if (!bf.isFile()) return null;
		try {
			return readBytes(bf);
		} catch (Exception e) {
			return null;
		}
	}

	private static String readBlobText(File project, String hash) {
		byte[] b = readBlob(project, hash);
		return b == null ? "" : new String(b, java.nio.charset.StandardCharsets.UTF_8);
	}

	private static byte[] readBytes(File f) throws Exception {
		FileInputStream in = new FileInputStream(f);
		try {
			byte[] buf = new byte[(int) f.length()];
			int off = 0, n;
			while (off < buf.length && (n = in.read(buf, off, buf.length - off)) > 0) off += n;
			return buf;
		} finally {
			in.close();
		}
	}

	private static void writeBytes(File f, byte[] data) throws Exception {
		FileOutputStream os = new FileOutputStream(f);
		try {
			os.write(data);
		} finally {
			os.close();
		}
	}

	private static String sha256(byte[] data) throws Exception {
		MessageDigest md = MessageDigest.getInstance("SHA-256");
		byte[] d = md.digest(data);
		StringBuilder sb = new StringBuilder(d.length * 2);
		for (byte b : d) sb.append(String.format("%02x", b));
		return sb.toString();
	}
}
