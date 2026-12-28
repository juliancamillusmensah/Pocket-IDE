package com.pockide.environment;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * Release build & custom keystore configuration.
 * Stores non-secret metadata (mode, R8 toggle, keystore file path, alias) in private SharedPreferences.
 * Keystore passwords stay strictly in memory for the current session and are never persisted or hardcoded.
 */
final class ReleaseConfig {
	private static final String PREFS = "pocketsyntax_release";
	private static final String K_RELEASE = "release_mode";
	private static final String K_MINIFY = "minify_enabled";
	private static final String K_KS_PATH = "keystore_path";
	private static final String K_ALIAS = "key_alias";

	// Session-only secrets (cleared when app process terminates or user clears config)
	private static volatile char[] sessionStorePass;
	private static volatile char[] sessionKeyPass;

	boolean releaseMode;
	boolean minifyEnabled;
	String keystorePath;
	String alias;

	private ReleaseConfig(boolean releaseMode, boolean minifyEnabled, String keystorePath, String alias) {
		this.releaseMode = releaseMode;
		this.minifyEnabled = minifyEnabled;
		this.keystorePath = keystorePath == null ? "" : keystorePath;
		this.alias = alias == null ? "" : alias;
	}

	static ReleaseConfig load(Context ctx) {
		SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, 0);
		return new ReleaseConfig(
				sp.getBoolean(K_RELEASE, false),
				sp.getBoolean(K_MINIFY, false),
				sp.getString(K_KS_PATH, ""),
				sp.getString(K_ALIAS, "")
		);
	}

	void save(Context ctx) {
		ctx.getApplicationContext().getSharedPreferences(PREFS, 0).edit()
				.putBoolean(K_RELEASE, releaseMode)
				.putBoolean(K_MINIFY, minifyEnabled)
				.putString(K_KS_PATH, keystorePath == null ? "" : keystorePath)
				.putString(K_ALIAS, alias == null ? "" : alias)
				.apply();
	}

	static void setSessionPasswords(String storePass, String keyPass) {
		sessionStorePass = (storePass == null || storePass.length() == 0) ? null : storePass.toCharArray();
		sessionKeyPass = (keyPass == null || keyPass.length() == 0) ? null : keyPass.toCharArray();
	}

	static boolean hasSessionPassword() {
		return sessionStorePass != null && sessionStorePass.length > 0;
	}

	static void clearSessionPasswords() {
		if (sessionStorePass != null) java.util.Arrays.fill(sessionStorePass, '\0');
		if (sessionKeyPass != null) java.util.Arrays.fill(sessionKeyPass, '\0');
		sessionStorePass = null;
		sessionKeyPass = null;
	}

	static File keystoreDir(Context ctx) {
		File d = new File(ctx.getApplicationContext().getFilesDir(), "keystores");
		d.mkdirs();
		return d;
	}

	static File importKeystore(Context ctx, String displayName, InputStream in) throws Exception {
		String safe = (displayName == null || displayName.trim().length() == 0)
				? "release.p12"
				: displayName.replaceAll("[^A-Za-z0-9._-]", "_");
		File dest = new File(keystoreDir(ctx), safe);
		PcFs.copy(in, dest);
		if (dest.length() == 0) {
			dest.delete();
			throw new IllegalStateException("Imported keystore file is empty.");
		}
		return dest;
	}

	boolean hasKeystoreFile() {
		return keystorePath.length() > 0 && new File(keystorePath).isFile();
	}

	String keystoreName() {
		return hasKeystoreFile() ? new File(keystorePath).getName() : "None";
	}

	static final class LoadedSigner {
		final String alias;
		final PrivateKey key;
		final List<X509Certificate> certs;

		LoadedSigner(String alias, PrivateKey key, List<X509Certificate> certs) {
			this.alias = alias;
			this.key = key;
			this.certs = certs;
		}
	}

	LoadedSigner loadSigner() throws Exception {
		if (!hasKeystoreFile()) {
			throw new PcException("Release build selected, but no custom keystore is imported. Open Release & R8 to import one.");
		}
		if (sessionStorePass == null || sessionStorePass.length == 0) {
			throw new PcException("Enter your keystore password in Release & R8 before building a release APK.");
		}
		File f = new File(keystorePath);
		char[] kp = (sessionKeyPass != null && sessionKeyPass.length > 0) ? sessionKeyPass : sessionStorePass;
		KeyStore ks = openKeyStore(f, sessionStorePass);
		String targetAlias = alias;
		if (targetAlias == null || targetAlias.length() == 0) {
			Enumeration<String> en = ks.aliases();
			while (en.hasMoreElements()) {
				String a = en.nextElement();
				if (ks.isKeyEntry(a)) {
					targetAlias = a;
					break;
				}
			}
		}
		if (targetAlias == null || targetAlias.length() == 0 || !ks.isKeyEntry(targetAlias)) {
			throw new PcException("Key alias '" + targetAlias + "' not found in " + f.getName() + ".");
		}
		PrivateKey key = (PrivateKey) ks.getKey(targetAlias, kp);
		if (key == null) {
			throw new PcException("Could not unlock private key for alias '" + targetAlias + "'. Check your key password.");
		}
		Certificate cert = ks.getCertificate(targetAlias);
		if (!(cert instanceof X509Certificate)) {
			throw new PcException("Key alias '" + targetAlias + "' does not contain an X.509 certificate.");
		}
		return new LoadedSigner(targetAlias, key, Collections.singletonList((X509Certificate) cert));
	}

	private static KeyStore openKeyStore(File f, char[] pass) throws Exception {
		String[] types = {"PKCS12", "BKS", "JKS"};
		Exception last = null;
		for (String t : types) {
			try {
				KeyStore ks = KeyStore.getInstance(t);
				try (FileInputStream in = new FileInputStream(f)) {
					ks.load(in, pass);
				}
				return ks;
			} catch (Exception e) {
				last = e;
			}
		}
		throw new PcException("Could not open keystore " + f.getName() + " (Android supports PKCS12/.p12/.pfx and BKS natively). "
				+ (last != null ? last.getMessage() : ""));
	}

	static void removeKeystore(Context ctx) {
		ReleaseConfig cfg = load(ctx);
		if (cfg.hasKeystoreFile()) {
			new File(cfg.keystorePath).delete();
		}
		cfg.keystorePath = "";
		cfg.alias = "";
		cfg.releaseMode = false;
		cfg.save(ctx);
		clearSessionPasswords();
	}
}
