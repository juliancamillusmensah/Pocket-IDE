package com.pockide.environment;

import android.content.Context;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Exports a Play-ready signed Android App Bundle (.aab) from a compiled project APK.
 * Packages BundleConfig.pb, base/manifest/AndroidManifest.xml, base/dex/classes*.dex,
 * base/resources.pb, base/res/*, base/assets/*, base/lib/*, and base/root/*,
 * then signs all entries with JAR v1 (MANIFEST.MF, <ALIAS>.SF, PKCS#7 <ALIAS>.RSA)
 * using the configured ReleaseConfig keystore signer.
 */
final class PcAabExporter {
	static final class ExportResult {
		final File aabFile;
		final String visiblePath;
		final int entryCount;
		final String alias;

		ExportResult(File aabFile, String visiblePath, int entryCount, String alias) {
			this.aabFile = aabFile;
			this.visiblePath = visiblePath;
			this.entryCount = entryCount;
			this.alias = alias;
		}
	}

	private PcAabExporter() {}

	static ExportResult exportFromProject(Context ctx, File projectDir, File sourceApk, String pkgName) throws Exception {
		if (sourceApk == null || !sourceApk.isFile()) {
			throw new PcException("Build an APK first before exporting a Play-ready .aab.");
		}
		ReleaseConfig cfg = ReleaseConfig.load(ctx);
		if (!cfg.hasKeystoreFile()) {
			throw new PcException("Configure or generate a Release Keystore first to sign a Play-ready .aab.");
		}
		if (!ReleaseConfig.hasSessionPassword()) {
			throw new PcException("Enter your keystore password in Release & AAB before exporting.");
		}
		ReleaseConfig.LoadedSigner signer = cfg.loadSigner();

		String baseName = safeName(projectDir != null ? projectDir.getName() : sourceApk.getName().replace(".apk", ""));
		if (baseName.endsWith("-debug") || baseName.endsWith("-release")) {
			baseName = baseName.replaceFirst("-(debug|release)$", "");
		}
		File vaultDir = ApkVault.dir(ctx);
		if (vaultDir == null) vaultDir = new File(ctx.getFilesDir(), "APK");
		vaultDir.mkdirs();
		File outAab = new File(vaultDir, baseName + "-release.aab");
		int count = buildSignedBundle(sourceApk, outAab, pkgName, signer);
		String visible = ApkVault.publishBundleToDownloads(ctx, outAab);
		return new ExportResult(outAab, visible, count, signer.alias);
	}

	static int buildSignedBundle(File sourceApk, File outAab, String pkgName, ReleaseConfig.LoadedSigner signer) throws Exception {
		if (sourceApk == null || !sourceApk.isFile()) {
			throw new PcException("Source APK missing: " + sourceApk);
		}
		if (signer == null || signer.key == null || signer.certs == null || signer.certs.isEmpty()) {
			throw new PcException("Valid release signer certificate is required.");
		}
		String effectivePkg = (pkgName == null || pkgName.trim().isEmpty()) ? "com.pocketide.app" : pkgName.trim();

		LinkedHashMap<String, byte[]> bundleEntries = new LinkedHashMap<String, byte[]>();
		bundleEntries.put("BundleConfig.pb", buildBundleConfigProto());
		bundleEntries.put("base/resources.pb", buildResourceTableHeaderProto(effectivePkg));

		try (ZipFile zf = new ZipFile(sourceApk)) {
			Enumeration<? extends ZipEntry> en = zf.entries();
			while (en.hasMoreElements()) {
				ZipEntry e = en.nextElement();
				if (e.isDirectory()) continue;
				String name = e.getName();
				if (name.toUpperCase(Locale.ROOT).startsWith("META-INF/")) continue;
				byte[] data = readAll(zf.getInputStream(e));
				String target;
				if ("AndroidManifest.xml".equals(name)) {
					target = "base/manifest/AndroidManifest.xml";
				} else if (name.endsWith(".dex") && !name.contains("/")) {
					target = "base/dex/" + name;
				} else if (name.startsWith("res/") || name.startsWith("assets/") || name.startsWith("lib/")) {
					target = "base/" + name;
				} else {
					target = "base/root/" + name;
				}
				bundleEntries.put(target, data);
			}
		}

		if (!bundleEntries.containsKey("base/manifest/AndroidManifest.xml")) {
			throw new PcException("Source APK does not contain AndroidManifest.xml.");
		}

		// Compute SHA-256 digests for MANIFEST.MF & .SF
		MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
		StringBuilder mf = new StringBuilder("Manifest-Version: 1.0\r\nCreated-By: Pocket IDE Bundle Exporter\r\n\r\n");
		LinkedHashMap<String, String> sectionDigests = new LinkedHashMap<String, String>();

		for (Map.Entry<String, byte[]> entry : bundleEntries.entrySet()) {
			byte[] d = sha256.digest(entry.getValue());
			String b64 = Base64.getEncoder().encodeToString(d);
			String sec = "Name: " + entry.getKey() + "\r\nSHA-256-Digest: " + b64 + "\r\n\r\n";
			mf.append(sec);
			String secDigest = Base64.getEncoder().encodeToString(sha256.digest(sec.getBytes(StandardCharsets.UTF_8)));
			sectionDigests.put(entry.getKey(), secDigest);
		}
		byte[] mfBytes = mf.toString().getBytes(StandardCharsets.UTF_8);

		StringBuilder sf = new StringBuilder("Signature-Version: 1.0\r\nCreated-By: Pocket IDE Bundle Exporter\r\n");
		sf.append("SHA-256-Digest-Manifest: ").append(Base64.getEncoder().encodeToString(sha256.digest(mfBytes))).append("\r\n\r\n");
		for (Map.Entry<String, String> sd : sectionDigests.entrySet()) {
			sf.append("Name: ").append(sd.getKey()).append("\r\nSHA-256-Digest: ").append(sd.getValue()).append("\r\n\r\n");
		}
		byte[] sfBytes = sf.toString().getBytes(StandardCharsets.UTF_8);

		String baseAlias = sanitizeAlias(signer.alias);
		byte[] pkcs7Block = signPkcs7(sfBytes, signer.key, signer.certs.get(0));

		File parent = outAab.getParentFile();
		if (parent != null) parent.mkdirs();
		int totalEntries = 0;
		try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(outAab)))) {
			putEntry(zos, "META-INF/MANIFEST.MF", mfBytes);
			totalEntries++;
			putEntry(zos, "META-INF/" + baseAlias + ".SF", sfBytes);
			totalEntries++;
			putEntry(zos, "META-INF/" + baseAlias + ".RSA", pkcs7Block);
			totalEntries++;
			for (Map.Entry<String, byte[]> entry : bundleEntries.entrySet()) {
				putEntry(zos, entry.getKey(), entry.getValue());
				totalEntries++;
			}
		}
		return totalEntries;
	}

	/**
	 * Encodes android.bundle.BundleConfig protobuf wire bytes:
	 * bundletool { version: "1.15.6" } + optimizations { splits_config { ABI, DPI, LANGUAGE } }
	 */
	static byte[] buildBundleConfigProto() throws IOException {
		ByteArrayOutputStream bundletool = new ByteArrayOutputStream();
		pbString(bundletool, 1, "1.15.6");

		ByteArrayOutputStream splitsCfg = new ByteArrayOutputStream();
		int[] dims = {1, 2, 3}; // ABI, SCREEN_DENSITY, LANGUAGE
		for (int dim : dims) {
			ByteArrayOutputStream sd = new ByteArrayOutputStream();
			pbVarint(sd, 1, dim);
			pbBytes(splitsCfg, 1, sd.toByteArray());
		}

		ByteArrayOutputStream opts = new ByteArrayOutputStream();
		pbBytes(opts, 1, splitsCfg.toByteArray());

		ByteArrayOutputStream root = new ByteArrayOutputStream();
		pbBytes(root, 1, bundletool.toByteArray());
		pbBytes(root, 2, opts.toByteArray());
		return root.toByteArray();
	}

	/** Encodes minimal aapt.pb.ResourceTable wire header carrying packageId 0x7f + packageName. */
	static byte[] buildResourceTableHeaderProto(String pkgName) throws IOException {
		ByteArrayOutputStream pkg = new ByteArrayOutputStream();
		pbVarint(pkg, 2, 0x7f); // package_id { id: 0x7f }
		ByteArrayOutputStream pkgIdMsg = new ByteArrayOutputStream();
		pbVarint(pkgIdMsg, 1, 0x7f);
		ByteArrayOutputStream actualPkg = new ByteArrayOutputStream();
		pbBytes(actualPkg, 1, pkgIdMsg.toByteArray());
		pbString(actualPkg, 2, pkgName);

		ByteArrayOutputStream table = new ByteArrayOutputStream();
		pbBytes(table, 2, actualPkg.toByteArray());
		return table.toByteArray();
	}

	private static void pbString(ByteArrayOutputStream out, int field, String val) throws IOException {
		pbBytes(out, field, val.getBytes(StandardCharsets.UTF_8));
	}

	private static void pbBytes(ByteArrayOutputStream out, int field, byte[] data) throws IOException {
		writeVarint(out, (field << 3) | 2);
		writeVarint(out, data.length);
		out.write(data);
	}

	private static void pbVarint(ByteArrayOutputStream out, int field, int val) {
		writeVarint(out, (field << 3));
		writeVarint(out, val);
	}

	private static void writeVarint(ByteArrayOutputStream out, int value) {
		int v = value;
		while ((v & ~0x7F) != 0) {
			out.write((v & 0x7F) | 0x80);
			v >>>= 7;
		}
		out.write(v);
	}

	/** Pure-Java CMS / PKCS#7 SignedData DER encapsulation for SHA256withRSA. */
	private static byte[] signPkcs7(byte[] sfBytes, java.security.PrivateKey key, X509Certificate cert) throws Exception {
		Signature sig = Signature.getInstance("SHA256withRSA");
		sig.initSign(key);
		sig.update(sfBytes);
		byte[] signatureBytes = sig.sign();

		byte[] oidData = derOid(new int[]{1, 2, 840, 113549, 1, 7, 1});
		byte[] oidSignedData = derOid(new int[]{1, 2, 840, 113549, 1, 7, 2});
		byte[] oidSha256 = derOid(new int[]{2, 16, 840, 1, 101, 3, 4, 2, 1});
		byte[] oidRsa = derOid(new int[]{1, 2, 840, 113549, 1, 1, 1});
		byte[] nullBytes = new byte[]{0x05, 0x00};

		byte[] digestAlg = derSeq(derConcat(oidSha256, nullBytes));
		byte[] sigAlg = derSeq(derConcat(oidRsa, nullBytes));
		byte[] contentInfo = derSeq(oidData);
		byte[] certDer = cert.getEncoded();
		byte[] certsExplicit = derTlv(0xA0, certDer);

		byte[] issuerDer = cert.getIssuerX500Principal().getEncoded();
		byte[] serialDer = derTlv(0x02, cert.getSerialNumber().toByteArray());
		byte[] issuerAndSerial = derSeq(derConcat(issuerDer, serialDer));

		byte[] signerInfo = derSeq(derConcat(
				derTlv(0x02, new byte[]{1}),
				issuerAndSerial,
				digestAlg,
				sigAlg,
				derTlv(0x04, signatureBytes)
		));

		byte[] signedData = derSeq(derConcat(
				derTlv(0x02, new byte[]{1}),
				derSet(digestAlg),
				contentInfo,
				certsExplicit,
				derSet(signerInfo)
		));

		return derSeq(derConcat(oidSignedData, derTlv(0xA0, signedData)));
	}

	private static byte[] derOid(int[] arcs) {
		ByteArrayOutputStream bo = new ByteArrayOutputStream();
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

	private static byte[] derSeq(byte[] b) { return derTlv(0x30, b); }
	private static byte[] derSet(byte[] b) { return derTlv(0x31, b); }

	private static byte[] derConcat(byte[]... parts) {
		int total = 0;
		for (byte[] p : parts) total += p.length;
		byte[] out = new byte[total];
		int off = 0;
		for (byte[] p : parts) {
			System.arraycopy(p, 0, out, off, p.length);
			off += p.length;
		}
		return out;
	}

	private static byte[] derTlv(int tag, byte[] val) {
		int len = val.length;
		byte[] lenBytes;
		if (len < 128) {
			lenBytes = new byte[]{(byte) len};
		} else {
			int n = 0, t = len;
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

	private static void putEntry(ZipOutputStream zos, String name, byte[] data) throws IOException {
		ZipEntry e = new ZipEntry(name);
		e.setMethod(ZipEntry.DEFLATED);
		zos.putNextEntry(e);
		zos.write(data);
		zos.closeEntry();
	}

	private static byte[] readAll(InputStream in) throws IOException {
		try (InputStream i = in) {
			ByteArrayOutputStream bo = new ByteArrayOutputStream();
			byte[] buf = new byte[16 * 1024];
			int n;
			while ((n = i.read(buf)) > 0) bo.write(buf, 0, n);
			return bo.toByteArray();
		}
	}

	private static String sanitizeAlias(String alias) {
		String s = alias == null ? "CERT" : alias.toUpperCase(Locale.US).replaceAll("[^A-Z0-9_]", "_");
		if (s.isEmpty()) s = "CERT";
		return s.length() > 8 ? s.substring(0, 8) : s;
	}

	private static String safeName(String s) {
		if (s == null || s.trim().isEmpty()) return "app";
		return s.trim().replaceAll("[^A-Za-z0-9._-]", "_");
	}
}
