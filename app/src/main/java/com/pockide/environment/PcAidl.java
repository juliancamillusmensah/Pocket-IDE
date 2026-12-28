package com.pockide.environment;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * AIDL compilation step. Runs an imported ARM64/Android-compatible aidl binary when present.
 * Never attempts to run desktop Linux binaries on Android or silently skip failing .aidl files.
 */
final class PcAidl implements PcStep {
	private final File aidlBinary;
	private final File frameworkAidl;

	PcAidl(File aidlBinary, File frameworkAidl) {
		this.aidlBinary = aidlBinary;
		this.frameworkAidl = frameworkAidl;
	}

	@Override
	public String name() {
		return "Process AIDL";
	}

	@Override
	public void run(PcCtx c) throws PcException {
		List<File> aidls = new ArrayList<File>();
		for (File d : c.project.aidlDirs) {
			if (d != null && d.isDirectory()) PcFs.collect(d, ".aidl", aidls);
		}
		if (aidls.isEmpty()) return;

		if (aidlBinary == null || !aidlBinary.isFile() || !aidlBinary.canExecute()) {
			throw new PcException("Found " + aidls.size() + " .aidl file(s), but no Android-compatible aidl binary is installed.\n"
					+ "Open Build Tools Manager → Android SDK Tools → AIDL Compiler to import one.");
		}
		c.aidlGenDir.mkdirs();
		for (File f : aidls) {
			c.log.progress("AIDL > " + f.getName());
			List<String> cmd = new ArrayList<String>();
			cmd.add(aidlBinary.getAbsolutePath());
			if (frameworkAidl != null && frameworkAidl.isFile()) {
				cmd.add("-p" + frameworkAidl.getAbsolutePath());
			}
			for (File d : c.project.aidlDirs) {
				if (d != null && d.isDirectory()) cmd.add("-I" + d.getAbsolutePath());
			}
			cmd.add("-o" + c.aidlGenDir.getAbsolutePath());
			cmd.add(f.getAbsolutePath());
			PcProc.Result r = PcProc.run(cmd, null);
			if (!r.ok()) {
				throw new PcException("AIDL failed for " + f.getName() + " (exit " + r.exitCode + ")\n" + r.output);
			}
		}
	}
}
