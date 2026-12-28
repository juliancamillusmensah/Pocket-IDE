package com.pockide.environment;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.LinkedHashMap;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class XmlDesignerUpgradeTest {

	private static final String SAMPLE_M3_XML = ""
			+ "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
			+ "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
			+ "    xmlns:app=\"http://schemas.android.com/apk/res-auto\"\n"
			+ "    xmlns:tools=\"http://schemas.android.com/tools\"\n"
			+ "    android:layout_width=\"match_parent\"\n"
			+ "    android:layout_height=\"match_parent\"\n"
			+ "    android:orientation=\"vertical\">\n"
			+ "    <com.google.android.material.appbar.MaterialToolbar\n"
			+ "        android:id=\"@+id/top_bar\"\n"
			+ "        android:layout_width=\"match_parent\"\n"
			+ "        android:layout_height=\"wrap_content\"\n"
			+ "        app:title=\"Notes\" />\n"
			+ "    <com.google.android.material.textfield.TextInputLayout\n"
			+ "        android:id=\"@+id/til_note\"\n"
			+ "        android:layout_width=\"match_parent\"\n"
			+ "        android:layout_height=\"wrap_content\"\n"
			+ "        android:hint=\"Title\">\n"
			+ "        <com.google.android.material.textfield.TextInputEditText\n"
			+ "            android:id=\"@+id/et_note\"\n"
			+ "            android:layout_width=\"match_parent\"\n"
			+ "            android:layout_height=\"wrap_content\" />\n"
			+ "    </com.google.android.material.textfield.TextInputLayout>\n"
			+ "    <com.google.android.material.chip.Chip\n"
			+ "        android:id=\"@+id/chip_pinned\"\n"
			+ "        android:layout_width=\"wrap_content\"\n"
			+ "        android:layout_height=\"wrap_content\"\n"
			+ "        android:text=\"Pinned\" />\n"
			+ "    <com.google.android.material.materialswitch.MaterialSwitch\n"
			+ "        android:id=\"@+id/switch_sync\"\n"
			+ "        android:layout_width=\"wrap_content\"\n"
			+ "        android:layout_height=\"wrap_content\"\n"
			+ "        android:text=\"Sync\" />\n"
			+ "    <com.google.android.material.card.MaterialCardView\n"
			+ "        android:id=\"@+id/card_summary\"\n"
			+ "        android:layout_width=\"match_parent\"\n"
			+ "        android:layout_height=\"wrap_content\"\n"
			+ "        app:cardCornerRadius=\"16dp\">\n"
			+ "        <TextView\n"
			+ "            android:id=\"@+id/tv_status\"\n"
			+ "            android:layout_width=\"wrap_content\"\n"
			+ "            android:layout_height=\"wrap_content\"\n"
			+ "            android:text=\"Ready\" />\n"
			+ "    </com.google.android.material.card.MaterialCardView>\n"
			+ "    <androidx.recyclerview.widget.RecyclerView\n"
			+ "        android:id=\"@+id/rv_notes\"\n"
			+ "        android:layout_width=\"match_parent\"\n"
			+ "        android:layout_height=\"220dp\"\n"
			+ "        app:layoutManager=\"androidx.recyclerview.widget.LinearLayoutManager\" />\n"
			+ "    <com.google.android.material.button.MaterialButton\n"
			+ "        android:id=\"@+id/btn_save\"\n"
			+ "        android:layout_width=\"wrap_content\"\n"
			+ "        android:layout_height=\"wrap_content\"\n"
			+ "        android:text=\"Save\"\n"
			+ "        app:cornerRadius=\"12dp\"\n"
			+ "        tools:logic=\"0\u00A7\u00A7Saved!\u00A61\u00A7tv_status\u00A7Done\" />\n"
			+ "    <com.google.android.material.floatingactionbutton.FloatingActionButton\n"
			+ "        android:id=\"@+id/fab_add\"\n"
			+ "        android:layout_width=\"wrap_content\"\n"
			+ "        android:layout_height=\"wrap_content\"\n"
			+ "        android:contentDescription=\"Add\" />\n"
			+ "    <com.google.android.material.bottomnavigation.BottomNavigationView\n"
			+ "        android:id=\"@+id/bottom_nav\"\n"
			+ "        android:layout_width=\"match_parent\"\n"
			+ "        android:layout_height=\"wrap_content\" />\n"
			+ "</LinearLayout>\n";

	@Test
	public void xmlCodeGen_generatesKotlinAndJavaBindingsAndListeners() throws Exception {
		XmlDesigner.Node root = XmlDesigner.parseXml(SAMPLE_M3_XML, new LinkedHashMap<String, String>());

		String kotlin = XmlCodeGen.generate(root, true, "activity_notes.xml", true);
		assertTrue(kotlin.contains("import com.google.android.material.button.MaterialButton"));
		assertTrue(kotlin.contains("import androidx.recyclerview.widget.RecyclerView"));
		assertTrue(kotlin.contains("val topBar = findViewById<MaterialToolbar>(R.id.top_bar)"));
		assertTrue(kotlin.contains("val rvNotes = findViewById<RecyclerView>(R.id.rv_notes)"));
		assertTrue(kotlin.contains("val btnSave = findViewById<MaterialButton>(R.id.btn_save)"));
		assertTrue(kotlin.contains("btnSave.setOnClickListener {"));
		assertTrue(kotlin.contains("Toast.makeText(this, \"Saved!\", Toast.LENGTH_SHORT).show()"));
		assertTrue(kotlin.contains("tvStatus.text = \"Done\""));
		assertTrue(kotlin.contains("fabAdd.setOnClickListener {"));

		String java = XmlCodeGen.generate(root, false, "activity_notes.xml", true);
		assertTrue(java.contains("import com.google.android.material.appbar.MaterialToolbar;"));
		assertTrue(java.contains("final MaterialToolbar topBar = findViewById(R.id.top_bar);"));
		assertTrue(java.contains("final RecyclerView rvNotes = findViewById(R.id.rv_notes);"));
		assertTrue(java.contains("btnSave.setOnClickListener(new View.OnClickListener() {"));
		assertTrue(java.contains("Toast.makeText(this, \"Saved!\", Toast.LENGTH_SHORT).show();"));
		assertTrue(java.contains("tvStatus.setText(\"Done\");"));
	}

	@Test
	public void xmlDesigner_roundTripsMaterial3AndRecyclerViewXml() throws Exception {
		LinkedHashMap<String, String> ns = new LinkedHashMap<String, String>();
		XmlDesigner.Node root = XmlDesigner.parseXml(SAMPLE_M3_XML, ns);
		String out = XmlDesigner.serializeXml(root, true, ns);

		assertTrue(out.contains("xmlns:app=\"http://schemas.android.com/apk/res-auto\""));
		assertTrue(out.contains("xmlns:tools=\"http://schemas.android.com/tools\""));
		assertTrue(out.contains("com.google.android.material.button.MaterialButton"));
		assertTrue(out.contains("androidx.recyclerview.widget.RecyclerView"));
		assertTrue(out.contains("app:cardCornerRadius=\"16dp\""));

		XmlDesigner.Node reparsed = XmlDesigner.parseXml(out, null);
		assertTrue(reparsed.kids.size() == root.kids.size());
	}

	@Test
	public void xmlPreview_rendersMaterial3AndRecyclerViewWithoutCrashing() throws Exception {
		Context ctx = ApplicationProvider.getApplicationContext();
		View rendered = XmlPreview.render(ctx, SAMPLE_M3_XML, null);
		assertNotNull(rendered);
		assertTrue(rendered instanceof ViewGroup);
		assertTrue(((ViewGroup) rendered).getChildCount() >= 9);
	}

	@Test
	public void xmlDesigner_includesTabletViewportsAndMaterial3Palette() {
		boolean hasTabletPortrait = false;
		boolean hasTabletLandscape = false;
		for (int[] size : XmlDesigner.DEVICE_SIZES) {
			if (size[0] >= 800 && size[1] >= 1200) hasTabletPortrait = true;
			if (size[0] >= 1200 && size[1] >= 800) hasTabletLandscape = true;
		}
		assertTrue("Expected tablet portrait preset", hasTabletPortrait);
		assertTrue("Expected tablet landscape preset", hasTabletLandscape);

		boolean hasMaterialSection = false;
		boolean hasRecycler = false;
		for (String[] item : XmlDesigner.ITEMS) {
			if ("Material 3".equals(item[0])) hasMaterialSection = true;
			if (item[2].contains("RecyclerView")) hasRecycler = true;
			assertFalse("Unexpected non-ASCII token", item[1].trim().isEmpty());
		}
		assertTrue(hasMaterialSection);
		assertTrue(hasRecycler);
	}
}
