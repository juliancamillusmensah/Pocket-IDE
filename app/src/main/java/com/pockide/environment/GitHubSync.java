package com.pockide.environment;

import android.content.Context;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Pure-Java GitHub repository sync client built on GitHub's REST & Git Data APIs:
 * - Clone any public or private repository into PocketSyntax projects
 * - Inspect 3-way local vs remote diffs & conflicts
 * - Pull remote changes with conflict resolution
 * - Push commits directly to a branch without creating or triggering GitHub Actions
 */
final class GitHubSync {
	private static final String API = "https://api.github.com";
	private static final String REMOTE_FILE = "remote.json";
	private static final int MAX_PREVIEW_BYTES = 512 * 1024;

	interface Progress {
		void onStatus(String message);
	}

	enum Kind {
		INCOMING_ADD,
		INCOMING_MOD,
		INCOMING_DEL,
		OUTGOING_ADD,
		OUTGOING_MOD,
		OUTGOING_DEL,
		CONFLICT
	}

	enum Resolution {
		AUTO,
		KEEP_LOCAL,
		TAKE_REMOTE,
		SKIP
	}

	static final class RemoteInfo {
		String repo = "";
		String branch = "main";
		String commitSha = "";
		String treeSha = "";
		final Map<String, String> baseShas = new HashMap<String, String>();
	}

	static final class SyncItem {
		final String relPath;
		final Kind kind;
		final String baseSha;
		final String localSha;
		final String remoteSha;
		String localText = "";
		String remoteText = "";
		boolean binary;
		Resolution resolution = Resolution.AUTO;

		SyncItem(String relPath, Kind kind, String baseSha, String localSha, String remoteSha) {
			this.relPath = relPath;
			this.kind = kind;
			this.baseSha = baseSha;
			this.localSha = localSha;
			this.remoteSha = remoteSha;
		}

		boolean isConflict() {
			return kind == Kind.CONFLICT;
		}

		boolean isIncoming() {
			return kind == Kind.INCOMING_ADD || kind == Kind.INCOMING_MOD || kind == Kind.INCOMING_DEL;
		}

		boolean isOutgoing() {
			return kind == Kind.OUTGOING_ADD || kind == Kind.OUTGOING_MOD || kind == Kind.OUTGOING_DEL;
		}

		String badge() {
			switch (kind) {
				case INCOMING_ADD: return "↓ ADD";
				case INCOMING_MOD: return "↓ MOD";
				case INCOMING_DEL: return "↓ DEL";
				case OUTGOING_ADD: return "↑ ADD";
				case OUTGOING_MOD: return "↑ MOD";
				case OUTGOING_DEL: return "↑ DEL";
				default: return "! CONFLICT";
			}
		}
	}

	static final class SyncPlan {
		final String repo;
		final String branch;
		final String remoteCommitSha;
		final String remoteTreeSha;
		final List<SyncItem> items;
		final Map<String, String> remoteShas;
		final Map<String, String> localShas;
		final Map<String, String> baseShas;

		SyncPlan(String repo, String branch, String remoteCommitSha, String remoteTreeSha,
				 List<SyncItem> items, Map<String, String> baseShas,
				 Map<String, String> localShas, Map<String, String> remoteShas) {
			this.repo = repo;
			this.branch = branch;
			this.remoteCommitSha = remoteCommitSha;
			this.remoteTreeSha = remoteTreeSha;
			this.items = items;
			this.baseShas = baseShas;
			this.localShas = localShas;
			this.remoteShas = remoteShas;
		}

		int conflictCount() {
			int c = 0;
			for (SyncItem it : items) if (it.isConflict()) c++;
			return c;
		}

		int incomingCount() {
			int c = 0;
			for (SyncItem it : items) if (it.isIncoming() && it.resolution != Resolution.SKIP) c++;
			return c;
		}

		int outgoingCount() {
			int c = 0;
			for (SyncItem it : items) {
				if (it.isOutgoing() && it.resolution != Resolution.SKIP) c++;
				else if (it.isConflict() && it.resolution == Resolution.KEEP_LOCAL) c++;
			}
			return c;
		}

		int unresolvedConflictCount() {
			int c = 0;
			for (SyncItem it : items) if (it.isConflict() && it.resolution == Resolution.AUTO) c++;
			return c;
		}
	}

	private GitHubSync() {}

	// ---------------------------------------------------------------- public helpers

	/**
	 * Parses "owner/repo", "https://github.com/owner/repo(.git)", or "git@github.com:owner/repo.git"
	 * into canonical "owner/repo".
	 */
	static String normalizeRepo(String raw) {
		if (raw == null) throw new IllegalArgumentException("Enter a GitHub repository or URL");
		String s = raw.trim();
		if (s.length() == 0) throw new IllegalArgumentException("Enter a GitHub repository or URL");
		if (s.startsWith("git@github.com:")) {
			s = s.substring("git@github.com:".length());
		} else if (s.startsWith("https://") || s.startsWith("http://")) {
			int idx = s.indexOf("://");
			String rest = s.substring(idx + 3);
			if (!rest.toLowerCase(Locale.ROOT).startsWith("github.com/")) {
				throw new IllegalArgumentException("Only github.com repositories are supported");
			}
			s = rest.substring("github.com/".length());
		} else if (s.toLowerCase(Locale.ROOT).startsWith("github.com/")) {
			s = s.substring("github.com/".length());
		}
		int q = s.indexOf('?');
		if (q >= 0) s = s.substring(0, q);
		int h = s.indexOf('#');
		if (h >= 0) s = s.substring(0, h);
		while (s.startsWith("/")) s = s.substring(1);
		while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
		if (s.endsWith(".git")) s = s.substring(0, s.length() - 4);
		String[] parts = s.split("/");
		if (parts.length < 2 || parts[0].length() == 0 || parts[1].length() == 0) {
			throw new IllegalArgumentException("Use owner/repo or https://github.com/owner/repo");
		}
		String owner = parts[0].trim();
		String repo = parts[1].trim();
		if (!owner.matches("[A-Za-z0-9._-]+") || !repo.matches("[A-Za-z0-9._-]+")) {
			throw new IllegalArgumentException("Invalid GitHub repository name: " + owner + "/" + repo);
		}
		return owner + "/" + repo;
	}

	/** Standard Git object blob SHA-1: sha1("blob " + length + "\0" + bytes). */
	static String gitBlobSha1(byte[] data) throws Exception {
		byte[] header = ("blob " + data.length + "\0").getBytes(StandardCharsets.UTF_8);
		MessageDigest md = MessageDigest.getInstance("SHA-1");
		md.update(header);
		md.update(data);
		byte[] d = md.digest();
		StringBuilder sb = new StringBuilder(d.length * 2);
		for (byte b : d) sb.append(String.format(Locale.US, "%02x", b));
		return sb.toString();
	}

	static RemoteInfo readRemote(File project) {
		RemoteInfo info = new RemoteInfo();
		if (project == null) return info;
		File rf = new File(new File(project, LocalGit.DIR), REMOTE_FILE);
		if (!rf.isFile()) return info;
		try {
			JSONObject o = new JSONObject(Fs.read(rf));
			info.repo = o.optString("repo", "");
			info.branch = o.optString("branch", "main");
			info.commitSha = o.optString("commitSha", "");
			info.treeSha = o.optString("treeSha", "");
			JSONObject base = o.optJSONObject("baseShas");
			if (base != null) {
				Iterator<String> it = base.keys();
				while (it.hasNext()) {
					String k = it.next();
					info.baseShas.put(k, base.optString(k, ""));
				}
			}
		} catch (Exception ignored) {
		}
		return info;
	}

	static void saveRemote(File project, RemoteInfo info) throws Exception {
		File vd = new File(project, LocalGit.DIR);
		if (!vd.isDirectory() && !vd.mkdirs()) throw new IOException("Cannot create VCS folder");
		JSONObject o = new JSONObject();
		o.put("repo", info.repo);
		o.put("branch", info.branch);
		o.put("commitSha", info.commitSha);
		o.put("treeSha", info.treeSha);
		JSONObject base = new JSONObject();
		for (Map.Entry<String, String> e : info.baseShas.entrySet()) {
			base.put(e.getKey(), e.getValue());
		}
		o.put("baseShas", base);
		Fs.write(new File(vd, REMOTE_FILE), o.toString(2));
	}

	// ---------------------------------------------------------------- clone

	static File cloneRepo(Context ctx, String repoInput, String branchOpt, String token, File projectsRoot, Progress cb) throws Exception {
		String repo = normalizeRepo(repoInput);
		String cleanToken = token == null ? "" : token.trim();
		notify(cb, "Connecting to " + repo + "…");

		JSONObject meta = api("GET", "/repos/" + repo, cleanToken, null);
		String defaultBranch = meta.optString("default_branch", "main");
		String branch = branchOpt == null || branchOpt.trim().length() == 0 ? defaultBranch : branchOpt.trim();
		String repoName = meta.optString("name", repo.substring(repo.indexOf('/') + 1));
		String safeName = Fs.safeName(repoName);
		if (safeName.length() == 0) safeName = "github-project";

		if (!projectsRoot.isDirectory() && !projectsRoot.mkdirs()) {
			throw new IOException("Cannot access projects folder");
		}
		File dst = new File(projectsRoot, safeName);
		int n = 2;
		while (dst.exists()) {
			dst = new File(projectsRoot, safeName + "-" + (n++));
		}

		File tmpZip = new File(ctx.getCacheDir(), "ps-clone-" + System.currentTimeMillis() + ".zip");
		try {
			notify(cb, "Downloading " + repo + " (" + branch + ")…");
			String encodedBranch = URLEncoder.encode(branch, "UTF-8").replace("+", "%20");
			downloadZip(API + "/repos/" + repo + "/zipball/" + encodedBranch, cleanToken, tmpZip);

			notify(cb, "Extracting repository files…");
			unpackGitHubZip(tmpZip, dst);
		} catch (Exception e) {
			deleteTree(dst);
			throw e;
		} finally {
			tmpZip.delete();
		}

		notify(cb, "Indexing baseline commit & local history…");
		try {
			LocalGit.init(dst, "Cloned " + repo + "@" + branch);
		} catch (Exception ignored) {
			// Repo might be empty
		}

		RemoteInfo ri = new RemoteInfo();
		ri.repo = repo;
		ri.branch = branch;
		try {
			JSONObject ref = api("GET", "/repos/" + repo + "/git/ref/heads/" + encodeBranch(branch), cleanToken, null);
			ri.commitSha = ref.getJSONObject("object").getString("sha");
			JSONObject commit = api("GET", "/repos/" + repo + "/git/commits/" + ri.commitSha, cleanToken, null);
			ri.treeSha = commit.getJSONObject("tree").getString("sha");
			Map<String, String> rShas = fetchTreeShas(repo, ri.treeSha, cleanToken);
			ri.baseShas.putAll(rShas);
		} catch (Exception e) {
			// Fall back to locally hashed files if remote is empty or rate-limited
			ri.baseShas.putAll(scanWorkingGitShas(dst));
		}
		saveRemote(dst, ri);
		return dst;
	}

	static void unpackGitHubZip(File zipFile, File dstDir) throws IOException {
		if (!dstDir.isDirectory() && !dstDir.mkdirs()) throw new IOException("Cannot create " + dstDir.getName());
		String canonicalRoot = dstDir.getCanonicalPath();
		ZipFile zf = new ZipFile(zipFile);
		try {
			// Find common top-level prefix created by GitHub zipballs (<owner>-<repo>-<sha>/)
			String stripPrefix = null;
			for (Enumeration<? extends ZipEntry> en = zf.entries(); en.hasMoreElements(); ) {
				ZipEntry e = en.nextElement();
				String name = e.getName();
				int slash = name.indexOf('/');
				if (slash > 0) {
					String top = name.substring(0, slash + 1);
					if (stripPrefix == null) stripPrefix = top;
					else if (!stripPrefix.equals(top)) {
						stripPrefix = "";
						break;
					}
				} else if (!e.isDirectory()) {
					stripPrefix = "";
					break;
				}
			}
			if (stripPrefix == null) stripPrefix = "";

			byte[] buf = new byte[16384];
			for (Enumeration<? extends ZipEntry> en = zf.entries(); en.hasMoreElements(); ) {
				ZipEntry e = en.nextElement();
				String name = e.getName();
				if (stripPrefix.length() > 0 && name.startsWith(stripPrefix)) {
					name = name.substring(stripPrefix.length());
				}
				if (name.length() == 0 || ".git/".equals(name) || name.startsWith(".git/")) continue;
				File out = new File(dstDir, name);
				String canonOut = out.getCanonicalPath();
				if (!canonOut.equals(canonicalRoot) && !canonOut.startsWith(canonicalRoot + File.separator)) {
					throw new IOException("Blocked unsafe zip entry: " + e.getName());
				}
				if (e.isDirectory()) {
					out.mkdirs();
					continue;
				}
				File parent = out.getParentFile();
				if (parent != null && !parent.isDirectory()) parent.mkdirs();
				InputStream in = zf.getInputStream(e);
				try {
					BufferedOutputStream os = new BufferedOutputStream(new FileOutputStream(out), 16384);
					try {
						int n;
						while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
					} finally {
						os.close();
					}
				} finally {
					in.close();
				}
			}
		} finally {
			zf.close();
		}
	}

	// ---------------------------------------------------------------- sync inspection & 3-way diff

	static SyncPlan inspectSync(Context ctx, File project, String repoInput, String branchOpt, String token, Progress cb) throws Exception {
		String repo = normalizeRepo(repoInput);
		String branch = branchOpt == null || branchOpt.trim().length() == 0 ? "main" : branchOpt.trim();
		String cleanToken = token == null ? "" : token.trim();

		RemoteInfo ri = readRemote(project);
		Map<String, String> baseShas = (repo.equals(ri.repo) && branch.equals(ri.branch)) ? ri.baseShas : Collections.<String, String>emptyMap();

		notify(cb, "Checking remote " + repo + " (" + branch + ")…");
		JSONObject ref = api("GET", "/repos/" + repo + "/git/ref/heads/" + encodeBranch(branch), cleanToken, null);
		String remoteCommitSha = ref.getJSONObject("object").getString("sha");
		JSONObject commit = api("GET", "/repos/" + repo + "/git/commits/" + remoteCommitSha, cleanToken, null);
		String remoteTreeSha = commit.getJSONObject("tree").getString("sha");

		notify(cb, "Comparing local files with remote tree…");
		Map<String, String> remoteShas = fetchTreeShas(repo, remoteTreeSha, cleanToken);
		Map<String, String> localShas = scanWorkingGitShas(project);

		SyncPlan plan = computePlan(repo, branch, remoteCommitSha, remoteTreeSha, baseShas, localShas, remoteShas);

		notify(cb, "Loading diffs for " + plan.items.size() + " changed file(s)…");
		int loaded = 0;
		for (SyncItem it : plan.items) {
			if (it.localSha != null) {
				File lf = new File(project, it.relPath);
				if (lf.isFile()) {
					if (Fs.isBinary(lf) || lf.length() > MAX_PREVIEW_BYTES) {
						it.binary = true;
						it.localText = "(binary or >512 KB file: " + lf.length() + " bytes)";
					} else {
						it.localText = Fs.read(lf);
					}
				}
			}
			if (it.remoteSha != null && loaded < 60) {
				loaded++;
				try {
					byte[] raw = fetchBlobBytes(repo, it.remoteSha, cleanToken);
					if (looksBinary(raw) || raw.length > MAX_PREVIEW_BYTES) {
						it.binary = true;
						it.remoteText = "(binary or >512 KB remote file: " + raw.length + " bytes)";
					} else {
						it.remoteText = new String(raw, StandardCharsets.UTF_8);
					}
				} catch (Exception e) {
					it.remoteText = "(Could not load remote content: " + e.getMessage() + ")";
				}
			}
		}
		return plan;
	}

	/** Pure 3-way diff classification between base, local, and remote Git blob SHA-1 maps. */
	static SyncPlan computePlan(String repo, String branch, String remoteCommitSha, String remoteTreeSha,
								Map<String, String> baseShas, Map<String, String> localShas, Map<String, String> remoteShas) {
		TreeSet<String> all = new TreeSet<String>();
		if (baseShas != null) all.addAll(baseShas.keySet());
		if (localShas != null) all.addAll(localShas.keySet());
		if (remoteShas != null) all.addAll(remoteShas.keySet());

		ArrayList<SyncItem> items = new ArrayList<SyncItem>();
		for (String rel : all) {
			if (shouldIgnore(rel)) continue;
			String b = baseShas == null ? null : baseShas.get(rel);
			String l = localShas == null ? null : localShas.get(rel);
			String r = remoteShas == null ? null : remoteShas.get(rel);
			if (eq(l, r)) continue;

			Kind k;
			if (b == null) {
				if (l != null && r == null) k = Kind.OUTGOING_ADD;
				else if (l == null && r != null) k = Kind.INCOMING_ADD;
				else k = Kind.CONFLICT;
			} else if (eq(l, b)) {
				k = (r == null) ? Kind.INCOMING_DEL : Kind.INCOMING_MOD;
			} else if (eq(r, b)) {
				k = (l == null) ? Kind.OUTGOING_DEL : Kind.OUTGOING_MOD;
			} else {
				k = Kind.CONFLICT;
			}
			items.add(new SyncItem(rel, k, b, l, r));
		}
		return new SyncPlan(repo, branch, remoteCommitSha, remoteTreeSha, items,
				baseShas == null ? Collections.<String, String>emptyMap() : new HashMap<String, String>(baseShas),
				localShas == null ? Collections.<String, String>emptyMap() : new HashMap<String, String>(localShas),
				remoteShas == null ? Collections.<String, String>emptyMap() : new HashMap<String, String>(remoteShas));
	}

	// ---------------------------------------------------------------- apply pull & push

	static int applyPull(File project, String token, SyncPlan plan, Progress cb) throws Exception {
		String cleanToken = token == null ? "" : token.trim();
		int applied = 0;
		RemoteInfo ri = readRemote(project);
		ri.repo = plan.repo;
		ri.branch = plan.branch;
		ri.commitSha = plan.remoteCommitSha;
		ri.treeSha = plan.remoteTreeSha;
		if (ri.baseShas.isEmpty()) ri.baseShas.putAll(plan.baseShas);

		for (SyncItem it : plan.items) {
			boolean pullThis = false;
			if (it.isIncoming() && it.resolution != Resolution.SKIP && it.resolution != Resolution.KEEP_LOCAL) {
				pullThis = true;
			} else if (it.isConflict() && it.resolution == Resolution.TAKE_REMOTE) {
				pullThis = true;
			}
			if (!pullThis) continue;

			notify(cb, "Pulling " + it.relPath + "…");
			File dst = safeTarget(project, it.relPath);
			if (it.remoteSha == null) {
				if (dst.isFile() && dst.delete()) {
					applied++;
				}
				ri.baseShas.remove(it.relPath);
			} else {
				byte[] data;
				if (!it.binary && it.remoteText.length() > 0 && it.remoteText.length() < MAX_PREVIEW_BYTES
						&& !it.remoteText.startsWith("(Could not load")) {
					data = it.remoteText.getBytes(StandardCharsets.UTF_8);
				} else {
					data = fetchBlobBytes(plan.repo, it.remoteSha, cleanToken);
				}
				File parent = dst.getParentFile();
				if (parent != null && !parent.isDirectory()) parent.mkdirs();
				writeBytes(dst, data);
				ri.baseShas.put(it.relPath, it.remoteSha);
				applied++;
			}
		}

		saveRemote(project, ri);
		if (applied > 0) {
			try {
				if (!LocalGit.isRepo(project)) LocalGit.init(project, "Initial commit");
				else LocalGit.commit(project, "Pull " + applied + " update(s) from " + plan.repo + "@" + plan.branch);
			} catch (Exception ignored) {
			}
		}
		return applied;
	}

	/**
	 * Pushes chosen outgoing and KEEP_LOCAL changes directly to the target branch via Git Data API.
	 * Does NOT touch .github/workflows/ or trigger GitHub Actions.
	 */
	static String applyPush(File project, String token, SyncPlan plan, String commitMessage, Progress cb) throws Exception {
		String cleanToken = token == null ? "" : token.trim();
		if (cleanToken.length() == 0) {
			throw new IllegalStateException("Add a GitHub Personal Access Token before pushing commits");
		}
		if (plan.unresolvedConflictCount() > 0) {
			throw new IllegalStateException("Resolve all conflicts (" + plan.unresolvedConflictCount() + ") before pushing");
		}
		String msg = commitMessage == null ? "" : commitMessage.trim();
		if (msg.length() == 0) msg = "PocketSyntax sync to " + plan.branch;

		ArrayList<SyncItem> toPush = new ArrayList<SyncItem>();
		for (SyncItem it : plan.items) {
			if (it.isOutgoing() && it.resolution != Resolution.SKIP && it.resolution != Resolution.TAKE_REMOTE) {
				toPush.add(it);
			} else if (it.isConflict() && it.resolution == Resolution.KEEP_LOCAL) {
				toPush.add(it);
			}
		}
		if (toPush.isEmpty()) {
			throw new IllegalStateException("No outgoing changes selected to push");
		}

		JSONArray treeEntries = new JSONArray();
		Map<String, String> pushedShas = new HashMap<String, String>();
		for (int i = 0; i < toPush.size(); i++) {
			SyncItem it = toPush.get(i);
			JSONObject entry = new JSONObject();
			entry.put("path", it.relPath);
			entry.put("mode", "100644");
			entry.put("type", "blob");
			if (it.localSha == null) {
				entry.put("sha", JSONObject.NULL);
			} else {
				notify(cb, "Uploading " + (i + 1) + "/" + toPush.size() + ": " + it.relPath);
				File f = safeTarget(project, it.relPath);
				byte[] data = readBytes(f);
				String blobSha = createBlob(plan.repo, cleanToken, data);
				entry.put("sha", blobSha);
				pushedShas.put(it.relPath, blobSha);
			}
			treeEntries.put(entry);
		}

		notify(cb, "Creating commit on " + plan.branch + "…");
		JSONObject treeReq = new JSONObject();
		if (plan.remoteTreeSha != null && plan.remoteTreeSha.length() > 0) {
			treeReq.put("base_tree", plan.remoteTreeSha);
		}
		treeReq.put("tree", treeEntries);
		JSONObject treeRes = api("POST", "/repos/" + plan.repo + "/git/trees", cleanToken, treeReq);
		String newTreeSha = treeRes.getString("sha");

		JSONObject commitReq = new JSONObject();
		commitReq.put("message", msg);
		commitReq.put("tree", newTreeSha);
		if (plan.remoteCommitSha != null && plan.remoteCommitSha.length() > 0) {
			commitReq.put("parents", new JSONArray().put(plan.remoteCommitSha));
		}
		JSONObject commitRes = api("POST", "/repos/" + plan.repo + "/git/commits", cleanToken, commitReq);
		String newCommitSha = commitRes.getString("sha");

		notify(cb, "Updating branch " + plan.branch + "…");
		JSONObject refReq = new JSONObject();
		refReq.put("sha", newCommitSha);
		refReq.put("force", false);
		api("PATCH", "/repos/" + plan.repo + "/git/refs/heads/" + encodeBranch(plan.branch), cleanToken, refReq);

		RemoteInfo ri = readRemote(project);
		ri.repo = plan.repo;
		ri.branch = plan.branch;
		ri.commitSha = newCommitSha;
		ri.treeSha = newTreeSha;
		if (ri.baseShas.isEmpty()) ri.baseShas.putAll(plan.remoteShas);
		for (SyncItem it : toPush) {
			if (it.localSha == null) ri.baseShas.remove(it.relPath);
			else ri.baseShas.put(it.relPath, pushedShas.get(it.relPath));
		}
		saveRemote(project, ri);

		try {
			if (!LocalGit.isRepo(project)) LocalGit.init(project, msg);
			else if (!LocalGit.status(project).isEmpty()) LocalGit.commit(project, msg);
		} catch (Exception ignored) {
		}
		return newCommitSha.length() > 7 ? newCommitSha.substring(0, 7) : newCommitSha;
	}

	// ---------------------------------------------------------------- internals & GitHub REST

	private static boolean shouldIgnore(String rel) {
		if (rel == null || rel.length() == 0) return true;
		return rel.equals(LocalGit.DIR) || rel.startsWith(LocalGit.DIR + "/")
				|| rel.equals(".git") || rel.startsWith(".git/")
				|| rel.equals(".gradle") || rel.startsWith(".gradle/")
				|| rel.equals("build") || rel.startsWith("build/")
				|| rel.equals("localbuild") || rel.startsWith("localbuild/");
	}

	private static boolean eq(String a, String b) {
		return a == null ? b == null : a.equals(b);
	}

	private static File safeTarget(File project, String relPath) throws IOException {
		File f = new File(project, relPath);
		String rc = project.getCanonicalPath();
		String fc = f.getCanonicalPath();
		if (!fc.equals(rc) && !fc.startsWith(rc + File.separator)) {
			throw new IOException("Path outside project: " + relPath);
		}
		return f;
	}

	static Map<String, String> scanWorkingGitShas(File project) {
		HashMap<String, String> out = new HashMap<String, String>();
		ArrayList<File> files = new ArrayList<File>();
		walkTrackable(project, files, 1200);
		for (File f : files) {
			try {
				out.put(Fs.rel(project, f), gitBlobSha1(readBytes(f)));
			} catch (Exception ignored) {
			}
		}
		return out;
	}

	private static void walkTrackable(File dir, ArrayList<File> out, int limit) {
		if (out.size() >= limit) return;
		File[] fs = dir.listFiles();
		if (fs == null) return;
		Arrays.sort(fs, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
		for (File f : fs) {
			String n = f.getName();
			if (LocalGit.DIR.equals(n) || ".git".equals(n) || ".gradle".equals(n) || "build".equals(n) || "localbuild".equals(n)) continue;
			if (f.isDirectory()) walkTrackable(f, out, limit);
			else if (f.length() <= 5_000_000) out.add(f);
			if (out.size() >= limit) return;
		}
	}

	private static Map<String, String> fetchTreeShas(String repo, String treeSha, String token) throws Exception {
		HashMap<String, String> out = new HashMap<String, String>();
		JSONObject res = api("GET", "/repos/" + repo + "/git/trees/" + treeSha + "?recursive=1", token, null);
		JSONArray arr = res.optJSONArray("tree");
		if (arr == null) return out;
		for (int i = 0; i < arr.length(); i++) {
			JSONObject o = arr.optJSONObject(i);
			if (o == null || !"blob".equals(o.optString("type"))) continue;
			String path = o.optString("path", "");
			String sha = o.optString("sha", "");
			if (path.length() > 0 && sha.length() > 0 && !shouldIgnore(path)) {
				out.put(path, sha);
			}
		}
		return out;
	}

	private static byte[] fetchBlobBytes(String repo, String blobSha, String token) throws Exception {
		JSONObject res = api("GET", "/repos/" + repo + "/git/blobs/" + blobSha, token, null);
		String enc = res.optString("encoding", "");
		String content = res.optString("content", "");
		if ("base64".equalsIgnoreCase(enc)) {
			return Base64.decode(content.replace("\n", "").replace("\r", ""), Base64.DEFAULT);
		}
		return content.getBytes(StandardCharsets.UTF_8);
	}

	private static String createBlob(String repo, String token, byte[] data) throws Exception {
		JSONObject body = new JSONObject();
		body.put("encoding", "base64");
		body.put("content", Base64.encodeToString(data, Base64.NO_WRAP));
		JSONObject res = api("POST", "/repos/" + repo + "/git/blobs", token, body);
		return res.getString("sha");
	}

	private static String encodeBranch(String branch) throws Exception {
		String[] segs = branch.split("/");
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < segs.length; i++) {
			if (i > 0) sb.append('/');
			sb.append(URLEncoder.encode(segs[i], "UTF-8").replace("+", "%20"));
		}
		return sb.toString();
	}

	private static JSONObject api(String method, String path, String token, JSONObject body) throws Exception {
		HttpURLConnection c = open(API + path, token);
		c.setRequestMethod(method);
		c.setRequestProperty("Accept", "application/vnd.github+json");
		if (body != null) {
			c.setDoOutput(true);
			c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
			OutputStream os = c.getOutputStream();
			try {
				os.write(body.toString().getBytes(StandardCharsets.UTF_8));
			} finally {
				os.close();
			}
		}
		int code = c.getResponseCode();
		if (code == 404) {
			throw new FileNotFoundException("Repository or branch not found (check name, branch, or token for private repos)");
		}
		if (code == 401 || code == 403) {
			InputStream err = c.getErrorStream();
			String txt = err == null ? "" : new String(readStream(err), StandardCharsets.UTF_8);
			if (txt.toLowerCase(Locale.ROOT).contains("rate limit")) {
				throw new IOException("GitHub API rate limit reached. Add a GitHub token to raise the limit.");
			}
			throw new IOException("GitHub denied access (HTTP " + code + "). Check your Personal Access Token.");
		}
		if (code >= 300) {
			InputStream err = c.getErrorStream();
			String txt = err == null ? "" : new String(readStream(err), StandardCharsets.UTF_8);
			throw new IOException("GitHub HTTP " + code + ": " + txt);
		}
		InputStream in = c.getInputStream();
		try {
			return new JSONObject(new String(readStream(in), StandardCharsets.UTF_8));
		} finally {
			in.close();
		}
	}

	private static void downloadZip(String url, String token, File dst) throws IOException {
		HttpURLConnection c = open(url, token);
		c.setInstanceFollowRedirects(false);
		int code = c.getResponseCode();
		if (code >= 300 && code < 400) {
			String next = c.getHeaderField("Location");
			if (next == null || next.length() == 0) throw new IOException("GitHub did not provide a download URL");
			c = open(next, null); // signed codeload link must NOT receive the Bearer header
			code = c.getResponseCode();
		}
		if (code == 404) throw new FileNotFoundException("Repository or branch not found");
		if (code == 401 || code == 403) throw new IOException("Access denied (HTTP " + code + "). Provide a GitHub token for private repositories.");
		if (code >= 300) throw new IOException("Download failed (HTTP " + code + ")");
		InputStream in = c.getInputStream();
		try {
			FileOutputStream os = new FileOutputStream(dst);
			try {
				byte[] buf = new byte[16384];
				int n;
				while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
			} finally {
				os.close();
			}
		} finally {
			in.close();
		}
	}

	private static HttpURLConnection open(String url, String token) throws IOException {
		HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
		c.setConnectTimeout(15000);
		c.setReadTimeout(45000);
		c.setRequestProperty("User-Agent", "PocketSyntax");
		if (token != null && token.length() > 0) {
			c.setRequestProperty("Authorization", "Bearer " + token);
		}
		return c;
	}

	private static boolean looksBinary(byte[] data) {
		int check = Math.min(data.length, 4096);
		for (int i = 0; i < check; i++) {
			if (data[i] == 0) return true;
		}
		return false;
	}

	private static byte[] readStream(InputStream in) throws IOException {
		ByteArrayOutputStream bo = new ByteArrayOutputStream();
		byte[] buf = new byte[8192];
		int n;
		while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
		return bo.toByteArray();
	}

	private static byte[] readBytes(File f) throws IOException {
		FileInputStream in = new FileInputStream(f);
		try {
			return readStream(in);
		} finally {
			in.close();
		}
	}

	private static void writeBytes(File f, byte[] data) throws IOException {
		FileOutputStream os = new FileOutputStream(f);
		try {
			os.write(data);
		} finally {
			os.close();
		}
	}

	private static void deleteTree(File f) {
		if (f == null || !f.exists()) return;
		File[] list = f.listFiles();
		if (list != null) for (File c : list) deleteTree(c);
		f.delete();
	}

	private static void notify(Progress cb, String msg) {
		if (cb != null) cb.onStatus(msg);
	}
}
