package com.pockide.environment;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class EditorIntelligenceTest {

	@Test
	public void diag_kotlinHintsAndQuickFixes() {
		String kt = ""
				+ "fun demo() {\n"
				+ "    val count = 1;\n"
				+ "    val obj = new StringBuilder()\n"
				+ "    System.out.println(\"hi\")\n"
				+ "    count = 2\n"
				+ "    val name = \"keep;semi\"\n"
				+ "    val s = obj!!.toString()\n"
				+ "}\n";
		ArrayList<Diag.Issue> issues = Diag.check(kt, Lang.KOTLIN);
		assertFalse(issues.isEmpty());

		boolean sawSemi = false, sawNew = false, sawPrintln = false, sawVal = false, sawBang = false;
		for (Diag.Issue is : issues) {
			if (is.msg.contains("semicolon")) {
				sawSemi = true;
				assertEquals("Remove ';'", is.fixLabel);
				String fixed = Diag.applyFix(kt, is);
				assertTrue(fixed.contains("val count = 1\n"));
				assertTrue(fixed.contains("\"keep;semi\"")); // never touch inside quotes
			} else if (is.msg.contains("'new'")) {
				sawNew = true;
				assertTrue(Diag.applyFix(kt, is).contains("val obj = StringBuilder()"));
			} else if (is.msg.contains("println()")) {
				sawPrintln = true;
				assertTrue(Diag.applyFix(kt, is).contains("println(\"hi\")"));
			} else if (is.msg.contains("cannot be reassigned")) {
				sawVal = true;
				assertTrue(Diag.applyFix(kt, is).contains("var count = 1"));
			} else if (is.msg.contains("'!!'")) {
				sawBang = true;
			}
		}
		assertTrue("Expected trailing semicolon hint", sawSemi);
		assertTrue("Expected 'new' hint", sawNew);
		assertTrue("Expected System.out.println hint", sawPrintln);
		assertTrue("Expected val reassignment quick fix", sawVal);
		assertTrue("Expected non-null assertion warning", sawBang);
	}

	@Test
	public void codeOutline_extractsJavaKotlinAndXmlSymbols() {
		String kt = ""
				+ "class MainActivity : AppCompatActivity() {\n"
				+ "    private val title: String = \"Hi\"\n"
				+ "    companion object {\n"
				+ "        const val TAG = \"Main\"\n"
				+ "    }\n"
				+ "    override fun onCreate(saved: Bundle?) {\n"
				+ "    }\n"
				+ "}\n";
		List<CodeOutline.Symbol> ktSyms = CodeOutline.extract(kt, Lang.KOTLIN);
		assertTrue(ktSyms.stream().anyMatch(s -> s.name.equals("MainActivity") && s.kind == CodeOutline.KIND_TYPE));
		assertTrue(ktSyms.stream().anyMatch(s -> s.name.equals("title") && s.kind == CodeOutline.KIND_FIELD));
		assertTrue(ktSyms.stream().anyMatch(s -> s.name.equals("companion object") && s.kind == CodeOutline.KIND_TYPE));
		assertTrue(ktSyms.stream().anyMatch(s -> s.name.startsWith("onCreate(") && s.kind == CodeOutline.KIND_FUNC));

		String xml = ""
				+ "<LinearLayout>\n"
				+ "    <TextView\n"
				+ "        android:id=\"@+id/greeting\" />\n"
				+ "</LinearLayout>\n";
		List<CodeOutline.Symbol> xmlSyms = CodeOutline.extract(xml, Lang.XML);
		assertTrue(xmlSyms.stream().anyMatch(s -> s.name.equals("@id/greeting") && s.line == 3));
	}

	@Test
	public void codeFormatter_formatsJavaKotlinAndXmlCleanly() {
		String rawJava = "class Demo {\nvoid hi(){\n\n\nSystem.out.println(\"a}b\");\n}\n}";
		String fmtJava = CodeFormatter.format(rawJava, Lang.JAVA, 4);
		assertTrue(fmtJava.contains("    void hi(){\n"));
		assertTrue(fmtJava.contains("        System.out.println(\"a}b\");\n"));
		assertFalse("Multiple blank lines should collapse", fmtJava.contains("\n\n\n"));

		String rawXml = "<?xml version=\"1.0\"?>\n<LinearLayout>\n<TextView\nandroid:id=\"@+id/t\"\nandroid:text=\"Hi\" />\n</LinearLayout>";
		String fmtXml = CodeFormatter.format(rawXml, Lang.XML, 2);
		assertTrue(fmtXml.contains("  <TextView\n"));
		assertTrue(fmtXml.contains("    android:id=\"@+id/t\"\n"));
		assertTrue(fmtXml.contains("</LinearLayout>"));
	}

	@Test
	public void releaseConfig_persistsNonSecretsAndClearsSessionPassword() throws Exception {
		Context ctx = ApplicationProvider.getApplicationContext();
		ReleaseConfig.clearSessionPasswords();
		assertFalse(ReleaseConfig.hasSessionPassword());

		File ks = ReleaseConfig.importKeystore(ctx, "test.p12", new ByteArrayInputStream("dummy".getBytes(StandardCharsets.UTF_8)));
		assertTrue(ks.isFile());

		ReleaseConfig cfg = ReleaseConfig.load(ctx);
		cfg.releaseMode = true;
		cfg.minifyEnabled = true;
		cfg.keystorePath = ks.getAbsolutePath();
		cfg.alias = "upload";
		cfg.save(ctx);

		ReleaseConfig reloaded = ReleaseConfig.load(ctx);
		assertTrue(reloaded.releaseMode);
		assertTrue(reloaded.minifyEnabled);
		assertEquals("upload", reloaded.alias);
		assertNotNull(reloaded.keystoreName());

		ReleaseConfig.setSessionPasswords("secret123", "");
		assertTrue(ReleaseConfig.hasSessionPassword());
		ReleaseConfig.removeKeystore(ctx);
		assertFalse(ReleaseConfig.hasSessionPassword());
		assertFalse(ks.exists());
	}
}
