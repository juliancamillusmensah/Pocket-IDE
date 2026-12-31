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

	/** Computes SHA-1 and SHA-256 certificate fingerprints for display in Signing Manager. */
	String certificateFingerprints() {
		if (!hasKeystoreFile() || sessionStorePass == null || sessionStorePass.length == 0) return "";
		try {
			KeyStore ks = openKeyStore(new File(keystorePath), sessionStorePass);
			String target = alias;
			if (target == null || target.isEmpty()) {
				Enumeration<String> en = ks.aliases();
				while (en.hasMoreElements()) {
					String a = en.nextElement();
					if (ks.isKeyEntry(a)) { target = a; break; }
				}
			}
			Certificate cert = target == null ? null : ks.getCertificate(target);
			if (cert == null) return "";
			byte[] der = cert.getEncoded();
			return "SHA-1:   " + digestHex(der, "SHA-1") + "\nSHA-256: " + digestHex(der, "SHA-256");
		} catch (Exception e) {
			return "";
		}
	}

	private static String digestHex(byte[] data, String alg) throws Exception {
		byte[] d = java.security.MessageDigest.getInstance(alg).digest(data);
		StringBuilder sb = new StringBuilder(d.length * 3);
		for (int i = 0; i < d.length; i++) {
			if (i > 0) sb.append(':');
			sb.append(String.format(java.util.Locale.US, "%02X", d[i] & 0xFF));
		}
		return sb.toString();
	}

	/**
	 * Generates a 2048-bit RSA self-signed X.509 v3 certificate and saves it into a PKCS12 keystore
	 * using pure Java DER encoding (zero sun.security dependencies; Android ART compatible).
	 */
	static File generatePkcs12Keystore(Context ctx, String fileName, String alias, char[] storePass, char[] keyPass,
									  String cn, String org, String country, int validityYears) throws Exception {
		String safeName = (fileName == null || fileName.trim().isEmpty()) ? "release.p12"
				: fileName.trim().replaceAll("[^A-Za-z0-9._-]", "_");
		if (!safeName.endsWith(".p12") && !safeName.endsWith(".pfx")) safeName += ".p12";
		String keyAlias = (alias == null || alias.trim().isEmpty()) ? "release" : alias.trim();
		if (storePass == null || storePass.length < 6) {
			throw new PcException("Keystore password must be at least 6 characters.");
		}
		char[] kp = (keyPass != null && keyPass.length > 0) ? keyPass : storePass;

		java.security.KeyPairGenerator kpg = java.security.KeyPairGenerator.getInstance("RSA");
		kpg.initialize(2048, new java.security.SecureRandom());
		java.security.KeyPair pair = kpg.generateKeyPair();

		long now = System.currentTimeMillis();
		long years = Math.max(1, Math.min(50, validityYears));
		java.util.Date notBefore = new java.util.Date(now - 60_000L);
		java.util.Date notAfter = new java.util.Date(now + years * 365L * 86_400_000L);

		byte[] nameDer = derName(
				cn == null || cn.trim().isEmpty() ? "Pocket IDE User" : cn.trim(),
				org == null || org.trim().isEmpty() ? "Pocket IDE" : org.trim(),
				country == null || country.trim().isEmpty() ? "US" : country.trim().toUpperCase(java.util.Locale.US));
		byte[] algId = derSeq(derConcat(derOid(new int[]{1, 2, 840, 113549, 1, 1, 11}), new byte[]{0x05, 0x00}));
		byte[] ver = derExplicit(0, derInt(new byte[]{2}));
		byte[] serBytes = new byte[8];
		new java.security.SecureRandom().nextBytes(serBytes);
		serBytes[0] = (byte) ((serBytes[0] & 0x7F) | 0x01);
		byte[] serial = derInt(serBytes);
		byte[] validity = derSeq(derConcat(derUtcTime(notBefore), derUtcTime(notAfter)));
		byte[] spki = pair.getPublic().getEncoded();
		byte[] tbs = derSeq(derConcat(ver, serial, algId, nameDer, validity, nameDer, spki));

		java.security.Signature sig = java.security.Signature.getInstance("SHA256withRSA");
		sig.initSign(pair.getPrivate());
		sig.update(tbs);
		byte[] sigBytes = sig.sign();
		byte[] bitString = new byte[sigBytes.length + 1];
		bitString[0] = 0;
		System.arraycopy(sigBytes, 0, bitString, 1, sigBytes.length);
		byte[] certDer = derSeq(derConcat(tbs, algId, derTlv(0x03, bitString)));

		java.security.cert.CertificateFactory cf = java.security.cert.CertificateFactory.getInstance("X.509");
		X509Certificate cert = (X509Certificate) cf.generateCertificate(new java.io.ByteArrayInputStream(certDer));

		KeyStore ks = KeyStore.getInstance("PKCS12");
		ks.load(null, null);
		ks.setKeyEntry(keyAlias, pair.getPrivate(), kp, new Certificate[]{cert});
		File out = new File(keystoreDir(ctx), safeName);
		try (java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
			ks.store(fos, storePass);
		}
		return out;
	}

	private static byte[] derName(String cn, String org, String c) throws Exception {
		byte[] rdnC = derSet(derSeq(derConcat(derOid(new int[]{2, 5, 4, 6}), derTlv(0x13, c.getBytes(java.nio.charset.StandardCharsets.US_ASCII)))));
		byte[] rdnO = derSet(derSeq(derConcat(derOid(new int[]{2, 5, 4, 10}), derTlv(0x0C, org.getBytes(java.nio.charset.StandardCharsets.UTF_8)))));
		byte[] rdnCn = derSet(derSeq(derConcat(derOid(new int[]{2, 5, 4, 3}), derTlv(0x0C, cn.getBytes(java.nio.charset.StandardCharsets.UTF_8)))));
		return derSeq(derConcat(rdnCn, rdnO, rdnC));
	}

	private static byte[] derUtcTime(java.util.Date date) {
		java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyMMddHHmmss'Z'", java.util.Locale.US);
		fmt.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
		return derTlv(0x17, fmt.format(date).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
	}

	private static byte[] derOid(int[] arcs) {
		java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
		bo.write(arcs[0] * 40 + arcs[1]);
		for (int i = 2; i < arcs.length; i++) {
			int v = arcs[i];
			byte[] tmp = new byte[5];
			int pos = 4;
			tmp[pos--] = (byte) (v & 0x7F);
			while ((v >>>= 7) != 0) tmp[pos--] = (byte) ((v & 0x7F) | 0x80);
			bo.write(tmp, pos + 1, 4 - pos);
		}
		return derTlv(0x06, bo.toByteArray());
	}

	private static byte[] derInt(byte[] b) { return derTlv(0x02, b); }
	private static byte[] derSeq(byte[] b) { return derTlv(0x30, b); }
	private static byte[] derSet(byte[] b) { return derTlv(0x31, b); }
	private static byte[] derExplicit(int tag, byte[] b) { return derTlv(0xA0 | tag, b); }

	private static byte[] derConcat(byte[]... parts) {
		int total = 0;
		for (byte[] p : parts) total += p.length;
		byte[] out = new byte[total];
		int off = 0;
		for (byte[] p : parts) { System.arraycopy(p, 0, out, off, p.length); off += p.length; }
		return out;
	}

	private static byte[] derTlv(int tag, byte[] val) {
		int len = val.length;
		byte[] lenBytes;
		if (len < 128) {
			lenBytes = new byte[]{(byte) len};
		} else {
			int n = 0;
			int t = len;
			while (t > 0) { n++; t >>>= 8; }
			lenBytes = new byte[n + 1];
			lenBytes[0] = (byte) (0x80 | n);
			for (int i = 0; i < n; i++) lenBytes[n - i] = (byte) ((len >>> (i * 8)) & 0xFF);
		}
		byte[] out = new byte[1 + lenBytes.length + len];
		out[0] = (byte) tag;
		System.arraycopy(lenBytes, 0, out, 1, lenBytes.length);
		System.arraycopy(val, 0, out, 1 + lenBytes.length, len);
		return out;
	}
}
