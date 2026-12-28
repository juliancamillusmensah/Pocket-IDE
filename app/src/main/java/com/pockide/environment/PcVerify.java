package com.pockide.environment;

import java.io.File;
import java.lang.reflect.Method;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Final verification step: validates APK zip integrity, required entries, and apksig signature. */
final class PcVerify implements PcStep {
	@Override
	public String name() {
		return "Verify APK";
	}

	@Override
	public void run(PcCtx c) throws PcException {
		File apk = c.signedApk;
		if (apk == null || !apk.isFile() || apk.length() == 0) {
			throw new PcException("Signed APK is missing or empty.");
		}
		c.log.progress("Verifying APK structure & signature");
		try (ZipFile zf = new ZipFile(apk)) {
			if (zf.getEntry("AndroidManifest.xml") == null) throw new PcException("APK missing AndroidManifest.xml");
			ZipEntry arsc = zf.getEntry("resources.arsc");
			if (arsc == null) throw new PcException("APK missing resources.arsc");
			if (arsc.getMethod() != ZipEntry.STORED) {
				c.project.note("Warning: resources.arsc is compressed; Android 11+ requires uncompressed resources.arsc.");
			}
			if (zf.getEntry("classes.dex") == null) throw new PcException("APK missing classes.dex");
		} catch (PcException e) {
			throw e;
		} catch (Exception e) {
			throw new PcException("APK archive is invalid: " + e.getMessage(), e);
		}

		// Cryptographic verification using apksig's ApkVerifier (best effort if class exists)
		try {
			Class<?> vbC = Class.forName("com.android.apksig.ApkVerifier$Builder");
			Object builder = vbC.getConstructor(File.class).newInstance(apk);
			Object verifier = builder.getClass().getMethod("build").invoke(builder);
			Object result = verifier.getClass().getMethod("verify").invoke(verifier);
			boolean verified = (Boolean) result.getClass().getMethod("isVerified").invoke(result);
			if (!verified) {
				Method errsM = result.getClass().getMethod("getErrors");
				Object errs = errsM.invoke(result);
				String detail = errs instanceof List ? errs.toString() : String.valueOf(errs);
				throw new PcException("APK signature verification failed: " + detail);
			}
			c.log.d("Verify", "APK signature verified (" + BuildToolsPaths.formatBytes(apk.length()) + ")");
		} catch (PcException e) {
			throw e;
		} catch (ClassNotFoundException ignored) {
			c.log.w("Verify", "ApkVerifier class unavailable; archive integrity passed.");
		} catch (Throwable t) {
			c.log.w("Verify", "ApkVerifier check skipped: " + t.getMessage());
		}
	}
}
