package com.pockide.environment;

/** Metadata for a single build tool, compiler package, or library managed by BuildToolsManager. */
final class BuildToolComponent {
	static final String CAT_SDK = "Android SDK Tools";
	static final String CAT_JAVA = "Java Compiler";
	static final String CAT_KOTLIN = "Kotlin Compiler";
	static final String CAT_LIBS = "Android Libraries";
	static final String CAT_PACKAGING = "APK Packaging & Signing";
	static final String CAT_DOWNLOADED = "Downloaded Dependencies";

	static final String[] CATEGORIES = {
			CAT_SDK, CAT_JAVA, CAT_KOTLIN, CAT_LIBS, CAT_PACKAGING, CAT_DOWNLOADED
	};

	static final int STATUS_BUNDLED = 0;
	static final int STATUS_INSTALLED = 1;
	static final int STATUS_UPDATE = 2;
	static final int STATUS_MISSING = 3;
	static final int STATUS_IMPORT_ONLY = 4;

	final String id;
	final String name;
	final String category;
	final String relDir;           // under AndroidBuildTools/
	final String fileName;         // saved file name inside versioned dir
	final String latestVersion;
	final String bundledVersion;   // null if not shipped inside APK
	final String downloadUrl;      // official Maven Central / Google Maven URL, or "" if manual import only
	final String sha256Url;        // optional checksum URL (.sha1 or .sha256)
	final long approxBytes;
	final boolean requiredForKotlin;
	final boolean executable;      // chmod +x after install if native binary
	final String note;             // concise honesty/compatibility note

	BuildToolComponent(String id, String name, String category, String relDir, String fileName,
					   String latestVersion, String bundledVersion, String downloadUrl, String sha256Url,
					   long approxBytes, boolean requiredForKotlin, boolean executable, String note) {
		this.id = id;
		this.name = name;
		this.category = category;
		this.relDir = relDir;
		this.fileName = fileName;
		this.latestVersion = latestVersion;
		this.bundledVersion = bundledVersion;
		this.downloadUrl = downloadUrl == null ? "" : downloadUrl;
		this.sha256Url = sha256Url == null ? "" : sha256Url;
		this.approxBytes = approxBytes;
		this.requiredForKotlin = requiredForKotlin;
		this.executable = executable;
		this.note = note == null ? "" : note;
	}

	boolean isBundled() {
		return bundledVersion != null && bundledVersion.length() > 0;
	}

	boolean canDownload() {
		return downloadUrl.length() > 0;
	}

	static String statusLabel(int status) {
		switch (status) {
			case STATUS_BUNDLED: return "Bundled";
			case STATUS_INSTALLED: return "Installed";
			case STATUS_UPDATE: return "Update";
			case STATUS_IMPORT_ONLY: return "Import";
			default: return "Missing";
		}
	}
}
