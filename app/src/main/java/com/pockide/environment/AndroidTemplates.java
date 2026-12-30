package com.pockide.environment;

import java.io.File;

/** Additional real Android Gradle (Java) project templates: Navigation, RecyclerView, and REST API. */
final class AndroidTemplates {
	static final int VARIANT_BASIC = 0;
	static final int VARIANT_NAVIGATION = 1;
	static final int VARIANT_RECYCLERVIEW = 2;
	static final int VARIANT_API = 3;
	static final int VARIANT_KOTLIN = 4;
	static final int VARIANT_MIXED = 5;
	static final int VARIANT_COMPOSE = 6;
	static final int VARIANT_EMPTY_VIEWS_KT = 7;

	private AndroidTemplates() {}

	private static String q(String s) {
		return s.replace('`', '"');
	}

	/** Overwrites template-specific Java/XML/Manifest/Gradle files after base AndroidProject scaffolding is written. */
	static void apply(File dir, String pkg, int variant, AndroidProject.Options o, String appClassRel) {
		if (variant == VARIANT_BASIC) return;
		String pp = "app/src/main/java/" + pkg.replace('.', '/') + "/";
		String res = "app/src/main/res/";

		if (variant == VARIANT_NAVIGATION) {
			Fs.write(new File(dir, pp + "MainActivity.java"), navMainActivity(pkg));
			Fs.write(new File(dir, pp + "SectionFragment.java"), navSectionFragment(pkg));
			Fs.write(new File(dir, res + "layout/activity_main.xml"), navMainLayout());
			Fs.write(new File(dir, res + "layout/fragment_section.xml"), navFragmentLayout());
			Fs.write(new File(dir, res + "menu/bottom_nav_menu.xml"), navBottomMenu());
		} else if (variant == VARIANT_RECYCLERVIEW) {
			Fs.write(new File(dir, "app/build.gradle"), recyclerGradle(pkg, o.compileSdk, o.minSdk, o.targetSdk, Math.max(1, o.versionCode), o.versionName));
			Fs.write(new File(dir, pp + "MainActivity.java"), rvMainActivity(pkg));
			Fs.write(new File(dir, pp + "ItemAdapter.java"), rvAdapter(pkg));
			Fs.write(new File(dir, res + "layout/activity_main.xml"), rvMainLayout());
			Fs.write(new File(dir, res + "layout/item_note.xml"), rvItemLayout());
		} else if (variant == VARIANT_API) {
			Fs.write(new File(dir, "app/src/main/AndroidManifest.xml"), apiManifest(appClassRel));
			Fs.write(new File(dir, pp + "MainActivity.java"), apiMainActivity(pkg));
			Fs.write(new File(dir, res + "layout/activity_main.xml"), apiMainLayout());
		} else if (variant == VARIANT_KOTLIN) {
			new File(dir, pp + "MainActivity.java").delete();
			Fs.write(new File(dir, "build.gradle"), kotlinRootGradle());
			Fs.write(new File(dir, "app/build.gradle"), kotlinAppGradle(pkg, o.compileSdk, o.minSdk, o.targetSdk, Math.max(1, o.versionCode), o.versionName));
			Fs.write(new File(dir, pp + "MainActivity.kt"), ktMainActivity(pkg));
			Fs.write(new File(dir, res + "layout/activity_main.xml"), ktMainLayout());
		} else if (variant == VARIANT_MIXED) {
			new File(dir, pp + "MainActivity.java").delete();
			Fs.write(new File(dir, "build.gradle"), kotlinRootGradle());
			Fs.write(new File(dir, "app/build.gradle"), kotlinAppGradle(pkg, o.compileSdk, o.minSdk, o.targetSdk, Math.max(1, o.versionCode), o.versionName));
			Fs.write(new File(dir, pp + "MainActivity.kt"), mixedMainActivity(pkg));
			Fs.write(new File(dir, pp + "GreetingHelper.java"), mixedJavaHelper(pkg));
			Fs.write(new File(dir, res + "layout/activity_main.xml"), ktMainLayout());
		} else if (variant == VARIANT_COMPOSE) {
			new File(dir, pp + "MainActivity.java").delete();
			new File(dir, res + "layout/activity_main.xml").delete();
			Fs.write(new File(dir, "build.gradle"), composeRootGradle());
			Fs.write(new File(dir, "app/build.gradle"), composeAppGradle(pkg, Math.max(21, o.minSdk), o.compileSdk, o.targetSdk, Math.max(1, o.versionCode), o.versionName));
			Fs.write(new File(dir, res + "values/themes.xml"), "<resources>\n    <style name=\"Theme.App\" parent=\"android:Theme.Material.Light.NoActionBar\" />\n</resources>\n");
			Fs.write(new File(dir, pp + "ui/theme/Theme.kt"), composeThemeKt(pkg));
			Fs.write(new File(dir, pp + "MainActivity.kt"), composeMainActivity(pkg));
		} else if (variant == VARIANT_EMPTY_VIEWS_KT) {
			new File(dir, pp + "MainActivity.java").delete();
			Fs.write(new File(dir, "build.gradle"), kotlinRootGradle());
			Fs.write(new File(dir, "app/build.gradle"), kotlinAppGradle(pkg, o.compileSdk, o.minSdk, o.targetSdk, Math.max(1, o.versionCode), o.versionName));
			Fs.write(new File(dir, pp + "MainActivity.kt"), emptyViewsKtMainActivity(pkg));
			Fs.write(new File(dir, res + "layout/activity_main.xml"), emptyViewsLayout());
		} else {
			MoreTemplates.apply(dir, pkg, variant, o, appClassRel);
		}
	}

	// ------------------------------------------------------------------ 1. Bottom Navigation + Fragments

	private static String navMainActivity(String pkg) {
		return "package " + pkg + ";\n\n"
				+ "import android.os.Bundle;\n\n"
				+ "import androidx.appcompat.app.AppCompatActivity;\n"
				+ "import androidx.fragment.app.Fragment;\n\n"
				+ "import com.google.android.material.bottomnavigation.BottomNavigationView;\n\n"
				+ "public class MainActivity extends AppCompatActivity {\n\n"
				+ "    @Override\n"
				+ "    protected void onCreate(Bundle savedInstanceState) {\n"
				+ "        super.onCreate(savedInstanceState);\n"
				+ "        setContentView(R.layout.activity_main);\n\n"
				+ "        BottomNavigationView nav = findViewById(R.id.bottom_nav);\n"
				+ "        nav.setOnItemSelectedListener(item -> {\n"
				+ "            int id = item.getItemId();\n"
				+ "            if (id == R.id.nav_home) {\n"
				+ "                show(SectionFragment.newInstance(\"Home\", \"Welcome to your multi-screen app.\"));\n"
				+ "            } else if (id == R.id.nav_explore) {\n"
				+ "                show(SectionFragment.newInstance(\"Explore\", \"Browse items, guides, or updates here.\"));\n"
				+ "            } else {\n"
				+ "                show(SectionFragment.newInstance(\"Profile\", \"Manage your preferences and settings.\"));\n"
				+ "            }\n"
				+ "            return true;\n"
				+ "        });\n"
				+ "        if (savedInstanceState == null) {\n"
				+ "            nav.setSelectedItemId(R.id.nav_home);\n"
				+ "        }\n"
				+ "    }\n\n"
				+ "    private void show(Fragment fragment) {\n"
				+ "        getSupportFragmentManager()\n"
				+ "                .beginTransaction()\n"
				+ "                .replace(R.id.fragment_container, fragment)\n"
				+ "                .commit();\n"
				+ "    }\n"
				+ "}\n";
	}

	private static String navSectionFragment(String pkg) {
		return "package " + pkg + ";\n\n"
				+ "import android.os.Bundle;\n"
				+ "import android.view.LayoutInflater;\n"
				+ "import android.view.View;\n"
				+ "import android.view.ViewGroup;\n"
				+ "import android.widget.TextView;\n\n"
				+ "import androidx.fragment.app.Fragment;\n\n"
				+ "public class SectionFragment extends Fragment {\n"
				+ "    private static final String ARG_TITLE = \"title\";\n"
				+ "    private static final String ARG_BODY = \"body\";\n\n"
				+ "    public static SectionFragment newInstance(String title, String body) {\n"
				+ "        SectionFragment f = new SectionFragment();\n"
				+ "        Bundle args = new Bundle();\n"
				+ "        args.putString(ARG_TITLE, title);\n"
				+ "        args.putString(ARG_BODY, body);\n"
				+ "        f.setArguments(args);\n"
				+ "        return f;\n"
				+ "    }\n\n"
				+ "    @Override\n"
				+ "    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {\n"
				+ "        View v = inflater.inflate(R.layout.fragment_section, container, false);\n"
				+ "        Bundle args = getArguments();\n"
				+ "        ((TextView) v.findViewById(R.id.section_title)).setText(args != null ? args.getString(ARG_TITLE, \"\") : \"\");\n"
				+ "        ((TextView) v.findViewById(R.id.section_body)).setText(args != null ? args.getString(ARG_BODY, \"\") : \"\");\n"
				+ "        return v;\n"
				+ "    }\n"
				+ "}\n";
	}

	private static String navMainLayout() {
		return q("<?xml version=`1.0` encoding=`utf-8`?>\n"
				+ "<LinearLayout xmlns:android=`http://schemas.android.com/apk/res/android`\n"
				+ "    xmlns:app=`http://schemas.android.com/apk/res-auto`\n"
				+ "    android:layout_width=`match_parent`\n"
				+ "    android:layout_height=`match_parent`\n"
				+ "    android:orientation=`vertical`>\n\n"
				+ "    <FrameLayout\n"
				+ "        android:id=`@+id/fragment_container`\n"
				+ "        android:layout_width=`match_parent`\n"
				+ "        android:layout_height=`0dp`\n"
				+ "        android:layout_weight=`1` />\n\n"
				+ "    <com.google.android.material.bottomnavigation.BottomNavigationView\n"
				+ "        android:id=`@+id/bottom_nav`\n"
				+ "        android:layout_width=`match_parent`\n"
				+ "        android:layout_height=`wrap_content`\n"
				+ "        app:menu=`@menu/bottom_nav_menu` />\n\n"
				+ "</LinearLayout>\n");
	}

	private static String navFragmentLayout() {
		return q("<?xml version=`1.0` encoding=`utf-8`?>\n"
				+ "<LinearLayout xmlns:android=`http://schemas.android.com/apk/res/android`\n"
				+ "    android:layout_width=`match_parent`\n"
				+ "    android:layout_height=`match_parent`\n"
				+ "    android:gravity=`center`\n"
				+ "    android:orientation=`vertical`\n"
				+ "    android:padding=`24dp`>\n\n"
				+ "    <TextView\n"
				+ "        android:id=`@+id/section_title`\n"
				+ "        android:layout_width=`wrap_content`\n"
				+ "        android:layout_height=`wrap_content`\n"
				+ "        android:textSize=`26sp`\n"
				+ "        android:textStyle=`bold` />\n\n"
				+ "    <TextView\n"
				+ "        android:id=`@+id/section_body`\n"
				+ "        android:layout_width=`wrap_content`\n"
				+ "        android:layout_height=`wrap_content`\n"
				+ "        android:layout_marginTop=`8dp`\n"
				+ "        android:gravity=`center`\n"
				+ "        android:textSize=`15sp` />\n\n"
				+ "</LinearLayout>\n");
	}

	private static String navBottomMenu() {
		return q("<?xml version=`1.0` encoding=`utf-8`?>\n"
				+ "<menu xmlns:android=`http://schemas.android.com/apk/res/android`>\n"
				+ "    <item\n"
				+ "        android:id=`@+id/nav_home`\n"
				+ "        android:icon=`@android:drawable/ic_menu_compass`\n"
				+ "        android:title=`Home` />\n"
				+ "    <item\n"
				+ "        android:id=`@+id/nav_explore`\n"
				+ "        android:icon=`@android:drawable/ic_menu_search`\n"
				+ "        android:title=`Explore` />\n"
				+ "    <item\n"
				+ "        android:id=`@+id/nav_profile`\n"
				+ "        android:icon=`@android:drawable/ic_menu_manage`\n"
				+ "        android:title=`Profile` />\n"
				+ "</menu>\n");
	}

	// ------------------------------------------------------------------ 2. RecyclerView List App

	private static String recyclerGradle(String pkg, int compileSdk, int minSdk, int targetSdk, int versionCode, String versionName) {
		String vn = (versionName == null || versionName.trim().length() == 0) ? "1.0" : versionName.trim().replace("'", "");
		return "plugins {\n    id 'com.android.application'\n}\n\n"
				+ "android {\n"
				+ "    namespace '" + pkg + "'\n"
				+ "    compileSdk " + compileSdk + "\n\n"
				+ "    defaultConfig {\n"
				+ "        applicationId '" + pkg + "'\n"
				+ "        minSdk " + minSdk + "\n"
				+ "        targetSdk " + targetSdk + "\n"
				+ "        versionCode " + versionCode + "\n"
				+ "        versionName '" + vn + "'\n"
				+ "    }\n\n"
				+ "    compileOptions {\n"
				+ "        sourceCompatibility JavaVersion.VERSION_17\n"
				+ "        targetCompatibility JavaVersion.VERSION_17\n"
				+ "    }\n"
				+ "}\n\n"
				+ "dependencies {\n"
				+ "    implementation 'androidx.appcompat:appcompat:1.7.1'\n"
				+ "    implementation 'com.google.android.material:material:1.13.0'\n"
				+ "    implementation 'androidx.recyclerview:recyclerview:1.3.2'\n"
				+ "}\n";
	}

	private static String rvMainActivity(String pkg) {
		return "package " + pkg + ";\n\n"
				+ "import android.os.Bundle;\n"
				+ "import android.widget.Button;\n"
				+ "import android.widget.EditText;\n\n"
				+ "import androidx.appcompat.app.AppCompatActivity;\n"
				+ "import androidx.recyclerview.widget.LinearLayoutManager;\n"
				+ "import androidx.recyclerview.widget.RecyclerView;\n\n"
				+ "import java.util.ArrayList;\n"
				+ "import java.util.List;\n\n"
				+ "public class MainActivity extends AppCompatActivity {\n"
				+ "    private final List<String> items = new ArrayList<>();\n"
				+ "    private ItemAdapter adapter;\n\n"
				+ "    @Override\n"
				+ "    protected void onCreate(Bundle savedInstanceState) {\n"
				+ "        super.onCreate(savedInstanceState);\n"
				+ "        setContentView(R.layout.activity_main);\n\n"
				+ "        items.add(\"Tap Add to append a note\");\n"
				+ "        items.add(\"Tap any row to remove it\");\n\n"
				+ "        RecyclerView list = findViewById(R.id.recycler);\n"
				+ "        list.setLayoutManager(new LinearLayoutManager(this));\n"
				+ "        adapter = new ItemAdapter(items, pos -> {\n"
				+ "            if (pos >= 0 && pos < items.size()) {\n"
				+ "                items.remove(pos);\n"
				+ "                adapter.notifyItemRemoved(pos);\n"
				+ "            }\n"
				+ "        });\n"
				+ "        list.setAdapter(adapter);\n\n"
				+ "        EditText input = findViewById(R.id.item_input);\n"
				+ "        Button add = findViewById(R.id.add_button);\n"
				+ "        add.setOnClickListener(v -> {\n"
				+ "            String text = input.getText().toString().trim();\n"
				+ "            if (!text.isEmpty()) {\n"
				+ "                items.add(0, text);\n"
				+ "                adapter.notifyItemInserted(0);\n"
				+ "                list.scrollToPosition(0);\n"
				+ "                input.setText(\"\");\n"
				+ "            }\n"
				+ "        });\n"
				+ "    }\n"
				+ "}\n";
	}

	private static String rvAdapter(String pkg) {
		return "package " + pkg + ";\n\n"
				+ "import android.view.LayoutInflater;\n"
				+ "import android.view.View;\n"
				+ "import android.view.ViewGroup;\n"
				+ "import android.widget.TextView;\n\n"
				+ "import androidx.recyclerview.widget.RecyclerView;\n\n"
				+ "import java.util.List;\n\n"
				+ "public class ItemAdapter extends RecyclerView.Adapter<ItemAdapter.Holder> {\n"
				+ "    public interface OnItemClick { void onClick(int position); }\n\n"
				+ "    private final List<String> data;\n"
				+ "    private final OnItemClick listener;\n\n"
				+ "    public ItemAdapter(List<String> data, OnItemClick listener) {\n"
				+ "        this.data = data;\n"
				+ "        this.listener = listener;\n"
				+ "    }\n\n"
				+ "    @Override\n"
				+ "    public Holder onCreateViewHolder(ViewGroup parent, int viewType) {\n"
				+ "        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_note, parent, false);\n"
				+ "        return new Holder(v);\n"
				+ "    }\n\n"
				+ "    @Override\n"
				+ "    public void onBindViewHolder(Holder holder, int position) {\n"
				+ "        holder.title.setText(data.get(position));\n"
				+ "        holder.itemView.setOnClickListener(v -> {\n"
				+ "            int pos = holder.getAdapterPosition();\n"
				+ "            if (pos != RecyclerView.NO_POSITION) listener.onClick(pos);\n"
				+ "        });\n"
				+ "    }\n\n"
				+ "    @Override\n"
				+ "    public int getItemCount() {\n"
				+ "        return data.size();\n"
				+ "    }\n\n"
				+ "    static class Holder extends RecyclerView.ViewHolder {\n"
				+ "        final TextView title;\n"
				+ "        Holder(View v) {\n"
				+ "            super(v);\n"
				+ "            title = v.findViewById(R.id.item_title);\n"
				+ "        }\n"
				+ "    }\n"
				+ "}\n";
	}

	private static String rvMainLayout() {
		return q("<?xml version=`1.0` encoding=`utf-8`?>\n"
				+ "<LinearLayout xmlns:android=`http://schemas.android.com/apk/res/android`\n"
				+ "    android:layout_width=`match_parent`\n"
				+ "    android:layout_height=`match_parent`\n"
				+ "    android:orientation=`vertical`\n"
				+ "    android:padding=`16dp`>\n\n"
				+ "    <LinearLayout\n"
				+ "        android:layout_width=`match_parent`\n"
				+ "        android:layout_height=`wrap_content`\n"
				+ "        android:orientation=`horizontal`>\n\n"
				+ "        <EditText\n"
				+ "            android:id=`@+id/item_input`\n"
				+ "            android:layout_width=`0dp`\n"
				+ "            android:layout_height=`wrap_content`\n"
				+ "            android:layout_weight=`1`\n"
				+ "            android:hint=`Add a note`\n"
				+ "            android:inputType=`text` />\n\n"
				+ "        <Button\n"
				+ "            android:id=`@+id/add_button`\n"
				+ "            android:layout_width=`wrap_content`\n"
				+ "            android:layout_height=`wrap_content`\n"
				+ "            android:layout_marginStart=`8dp`\n"
				+ "            android:text=`Add` />\n"
				+ "    </LinearLayout>\n\n"
				+ "    <androidx.recyclerview.widget.RecyclerView\n"
				+ "        android:id=`@+id/recycler`\n"
				+ "        android:layout_width=`match_parent`\n"
				+ "        android:layout_height=`0dp`\n"
				+ "        android:layout_marginTop=`12dp`\n"
				+ "        android:layout_weight=`1` />\n\n"
				+ "</LinearLayout>\n");
	}

	private static String rvItemLayout() {
		return q("<?xml version=`1.0` encoding=`utf-8`?>\n"
				+ "<com.google.android.material.card.MaterialCardView xmlns:android=`http://schemas.android.com/apk/res/android`\n"
				+ "    xmlns:app=`http://schemas.android.com/apk/res-auto`\n"
				+ "    android:layout_width=`match_parent`\n"
				+ "    android:layout_height=`wrap_content`\n"
				+ "    android:layout_marginBottom=`8dp`\n"
				+ "    app:cardCornerRadius=`12dp`\n"
				+ "    app:cardElevation=`1dp`>\n\n"
				+ "    <TextView\n"
				+ "        android:id=`@+id/item_title`\n"
				+ "        android:layout_width=`match_parent`\n"
				+ "        android:layout_height=`wrap_content`\n"
				+ "        android:padding=`16dp`\n"
				+ "        android:textSize=`16sp` />\n\n"
				+ "</com.google.android.material.card.MaterialCardView>\n");
	}

	// ------------------------------------------------------------------ 3. REST API Client (HTTP + JSON)

	private static String apiManifest(String appClassRel) {
		return q("<?xml version=`1.0` encoding=`utf-8`?>\n"
				+ "<manifest xmlns:android=`http://schemas.android.com/apk/res/android`>\n\n"
				+ "    <uses-permission android:name=`android.permission.INTERNET` />\n\n"
				+ "    <application\n"
				+ (appClassRel.length() > 0 ? "        android:name=`" + appClassRel + "`\n" : "")
				+ "        android:allowBackup=`true`\n"
				+ "        android:icon=`@mipmap/ic_launcher`\n"
				+ "        android:label=`@string/app_name`\n"
				+ "        android:roundIcon=`@mipmap/ic_launcher_round`\n"
				+ "        android:supportsRtl=`true`\n"
				+ "        android:theme=`@style/Theme.App`>\n"
				+ "        <activity\n"
				+ "            android:name=`.MainActivity`\n"
				+ "            android:exported=`true`>\n"
				+ "            <intent-filter>\n"
				+ "                <action android:name=`android.intent.action.MAIN` />\n"
				+ "                <category android:name=`android.intent.category.LAUNCHER` />\n"
				+ "            </intent-filter>\n"
				+ "        </activity>\n"
				+ "    </application>\n\n"
				+ "</manifest>\n");
	}

	private static String apiMainActivity(String pkg) {
		return "package " + pkg + ";\n\n"
				+ "import android.os.Bundle;\n"
				+ "import android.os.Handler;\n"
				+ "import android.os.Looper;\n"
				+ "import android.view.View;\n"
				+ "import android.widget.Button;\n"
				+ "import android.widget.ProgressBar;\n"
				+ "import android.widget.TextView;\n\n"
				+ "import androidx.appcompat.app.AppCompatActivity;\n\n"
				+ "import org.json.JSONObject;\n\n"
				+ "import java.io.BufferedReader;\n"
				+ "import java.io.InputStreamReader;\n"
				+ "import java.net.HttpURLConnection;\n"
				+ "import java.net.URL;\n"
				+ "import java.util.concurrent.ExecutorService;\n"
				+ "import java.util.concurrent.Executors;\n\n"
				+ "public class MainActivity extends AppCompatActivity {\n"
				+ "    private final ExecutorService io = Executors.newSingleThreadExecutor();\n"
				+ "    private final Handler main = new Handler(Looper.getMainLooper());\n"
				+ "    private ProgressBar progress;\n"
				+ "    private TextView result;\n"
				+ "    private Button fetchBtn;\n\n"
				+ "    @Override\n"
				+ "    protected void onCreate(Bundle savedInstanceState) {\n"
				+ "        super.onCreate(savedInstanceState);\n"
				+ "        setContentView(R.layout.activity_main);\n\n"
				+ "        progress = findViewById(R.id.progress);\n"
				+ "        result = findViewById(R.id.result);\n"
				+ "        fetchBtn = findViewById(R.id.fetch_btn);\n"
				+ "        fetchBtn.setOnClickListener(v -> fetchData(\"https://jsonplaceholder.typicode.com/todos/1\"));\n"
				+ "    }\n\n"
				+ "    private void fetchData(String endpoint) {\n"
				+ "        progress.setVisibility(View.VISIBLE);\n"
				+ "        fetchBtn.setEnabled(false);\n"
				+ "        result.setText(\"Loading...\");\n"
				+ "        io.execute(() -> {\n"
				+ "            HttpURLConnection conn = null;\n"
				+ "            try {\n"
				+ "                conn = (HttpURLConnection) new URL(endpoint).openConnection();\n"
				+ "                conn.setConnectTimeout(10000);\n"
				+ "                conn.setReadTimeout(10000);\n"
				+ "                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()));\n"
				+ "                StringBuilder sb = new StringBuilder();\n"
				+ "                String line;\n"
				+ "                while ((line = br.readLine()) != null) sb.append(line);\n"
				+ "                br.close();\n"
				+ "                JSONObject json = new JSONObject(sb.toString());\n"
				+ "                String out = json.toString(2);\n"
				+ "                main.post(() -> {\n"
				+ "                    progress.setVisibility(View.GONE);\n"
				+ "                    fetchBtn.setEnabled(true);\n"
				+ "                    result.setText(out);\n"
				+ "                });\n"
				+ "            } catch (Exception e) {\n"
				+ "                String err = \"Request failed: \" + e.getMessage();\n"
				+ "                main.post(() -> {\n"
				+ "                    progress.setVisibility(View.GONE);\n"
				+ "                    fetchBtn.setEnabled(true);\n"
				+ "                    result.setText(err);\n"
				+ "                });\n"
				+ "            } finally {\n"
				+ "                if (conn != null) conn.disconnect();\n"
				+ "            }\n"
				+ "        });\n"
				+ "    }\n\n"
				+ "    @Override\n"
				+ "    protected void onDestroy() {\n"
				+ "        super.onDestroy();\n"
				+ "        io.shutdownNow();\n"
				+ "    }\n"
				+ "}\n";
	}

	private static String apiMainLayout() {
		return q("<?xml version=`1.0` encoding=`utf-8`?>\n"
				+ "<LinearLayout xmlns:android=`http://schemas.android.com/apk/res/android`\n"
				+ "    android:layout_width=`match_parent`\n"
				+ "    android:layout_height=`match_parent`\n"
				+ "    android:orientation=`vertical`\n"
				+ "    android:padding=`20dp`>\n\n"
				+ "    <Button\n"
				+ "        android:id=`@+id/fetch_btn`\n"
				+ "        android:layout_width=`match_parent`\n"
				+ "        android:layout_height=`wrap_content`\n"
				+ "        android:text=`Fetch JSON` />\n\n"
				+ "    <ProgressBar\n"
				+ "        android:id=`@+id/progress`\n"
				+ "        android:layout_width=`wrap_content`\n"
				+ "        android:layout_height=`wrap_content`\n"
				+ "        android:layout_gravity=`center_horizontal`\n"
				+ "        android:layout_marginTop=`16dp`\n"
				+ "        android:visibility=`gone` />\n\n"
				+ "    <ScrollView\n"
				+ "        android:layout_width=`match_parent`\n"
				+ "        android:layout_height=`0dp`\n"
				+ "        android:layout_marginTop=`12dp`\n"
				+ "        android:layout_weight=`1`>\n\n"
				+ "        <TextView\n"
				+ "            android:id=`@+id/result`\n"
				+ "            android:layout_width=`match_parent`\n"
				+ "            android:layout_height=`wrap_content`\n"
				+ "            android:fontFamily=`monospace`\n"
				+ "            android:text=`Tap Fetch JSON to make a GET request.`\n"
				+ "            android:textSize=`14sp` />\n"
				+ "    </ScrollView>\n\n"
				+ "</LinearLayout>\n");
	}

	// ------------------------------------------------------------------ 4. Kotlin Android & 5. Mixed Java + Kotlin

	private static String kotlinRootGradle() {
		return "plugins {\n"
				+ "    id 'com.android.application' version '" + AndroidProject.AGP + "' apply false\n"
				+ "    id 'org.jetbrains.kotlin.android' version '" + BuildToolsManager.KOTLIN_VERSION + "' apply false\n"
				+ "}\n";
	}

	private static String kotlinAppGradle(String pkg, int compileSdk, int minSdk, int targetSdk, int versionCode, String versionName) {
		String vn = (versionName == null || versionName.trim().length() == 0) ? "1.0" : versionName.trim().replace("'", "");
		return "plugins {\n"
				+ "    id 'com.android.application'\n"
				+ "    id 'org.jetbrains.kotlin.android'\n"
				+ "}\n\n"
				+ "android {\n"
				+ "    namespace '" + pkg + "'\n"
				+ "    compileSdk " + compileSdk + "\n\n"
				+ "    defaultConfig {\n"
				+ "        applicationId '" + pkg + "'\n"
				+ "        minSdk " + minSdk + "\n"
				+ "        targetSdk " + targetSdk + "\n"
				+ "        versionCode " + versionCode + "\n"
				+ "        versionName '" + vn + "'\n"
				+ "    }\n\n"
				+ "    compileOptions {\n"
				+ "        sourceCompatibility JavaVersion.VERSION_17\n"
				+ "        targetCompatibility JavaVersion.VERSION_17\n"
				+ "    }\n"
				+ "    kotlinOptions {\n"
				+ "        jvmTarget = '17'\n"
				+ "    }\n"
				+ "}\n\n"
				+ "dependencies {\n"
				+ "    implementation 'androidx.appcompat:appcompat:1.7.1'\n"
				+ "    implementation 'com.google.android.material:material:1.13.0'\n"
				+ "}\n";
	}

	private static String ktMainActivity(String pkg) {
		return "package " + pkg + "\n\n"
				+ "import android.os.Bundle\n"
				+ "import android.widget.Button\n"
				+ "import android.widget.TextView\n"
				+ "import androidx.appcompat.app.AppCompatActivity\n\n"
				+ "class MainActivity : AppCompatActivity() {\n"
				+ "    private var count = 0\n\n"
				+ "    override fun onCreate(savedInstanceState: Bundle?) {\n"
				+ "        super.onCreate(savedInstanceState)\n"
				+ "        setContentView(R.layout.activity_main)\n\n"
				+ "        val title = findViewById<TextView>(R.id.title)\n"
				+ "        val button = findViewById<Button>(R.id.action_button)\n"
				+ "        title.text = \"Hello, Kotlin Android!\"\n"
				+ "        button.setOnClickListener {\n"
				+ "            count++\n"
				+ "            title.text = \"Tapped $count time\" + if (count == 1) \"\" else \"s\"\n"
				+ "        }\n"
				+ "    }\n"
				+ "}\n";
	}

	private static String mixedMainActivity(String pkg) {
		return "package " + pkg + "\n\n"
				+ "import android.os.Bundle\n"
				+ "import android.widget.Button\n"
				+ "import android.widget.TextView\n"
				+ "import androidx.appcompat.app.AppCompatActivity\n\n"
				+ "class MainActivity : AppCompatActivity() {\n"
				+ "    private var count = 0\n\n"
				+ "    override fun onCreate(savedInstanceState: Bundle?) {\n"
				+ "        super.onCreate(savedInstanceState)\n"
				+ "        setContentView(R.layout.activity_main)\n\n"
				+ "        val title = findViewById<TextView>(R.id.title)\n"
				+ "        val button = findViewById<Button>(R.id.action_button)\n"
				+ "        title.text = GreetingHelper.welcome(\"Android\")\n"
				+ "        button.setOnClickListener {\n"
				+ "            count++\n"
				+ "            title.text = GreetingHelper.formatCount(count)\n"
				+ "        }\n"
				+ "    }\n"
				+ "}\n";
	}

	private static String mixedJavaHelper(String pkg) {
		return "package " + pkg + ";\n\n"
				+ "/** Sample Java helper called directly from Kotlin MainActivity.kt. */\n"
				+ "public final class GreetingHelper {\n"
				+ "    private GreetingHelper() {}\n\n"
				+ "    public static String welcome(String target) {\n"
				+ "        return \"Java + Kotlin on \" + target + \"!\";\n"
				+ "    }\n\n"
				+ "    public static String formatCount(int n) {\n"
				+ "        return \"Counter from Java helper: \" + n;\n"
				+ "    }\n"
				+ "}\n";
	}

	private static String ktMainLayout() {
		return q("<?xml version=`1.0` encoding=`utf-8`?>\n"
				+ "<LinearLayout xmlns:android=`http://schemas.android.com/apk/res/android`\n"
				+ "    android:layout_width=`match_parent`\n"
				+ "    android:layout_height=`match_parent`\n"
				+ "    android:gravity=`center`\n"
				+ "    android:orientation=`vertical`\n"
				+ "    android:padding=`24dp`>\n\n"
				+ "    <TextView\n"
				+ "        android:id=`@+id/title`\n"
				+ "        android:layout_width=`wrap_content`\n"
				+ "        android:layout_height=`wrap_content`\n"
				+ "        android:gravity=`center`\n"
				+ "        android:textSize=`22sp`\n"
				+ "        android:textStyle=`bold` />\n\n"
				+ "    <Button\n"
				+ "        android:id=`@+id/action_button`\n"
				+ "        android:layout_width=`wrap_content`\n"
				+ "        android:layout_height=`wrap_content`\n"
				+ "        android:layout_marginTop=`16dp`\n"
				+ "        android:text=`Tap me` />\n\n"
				+ "</LinearLayout>\n");
	}

	// ------------------------------------------------------------------ 6. Jetpack Compose Starter

	private static String composeRootGradle() {
		return "plugins {\n"
				+ "    id 'com.android.application' version '" + AndroidProject.AGP + "' apply false\n"
				+ "    id 'org.jetbrains.kotlin.android' version '" + BuildToolsManager.KOTLIN_VERSION + "' apply false\n"
				+ "    id 'org.jetbrains.kotlin.plugin.compose' version '" + BuildToolsManager.KOTLIN_VERSION + "' apply false\n"
				+ "}\n";
	}

	private static String composeAppGradle(String pkg, int minSdk, int compileSdk, int targetSdk, int versionCode, String versionName) {
		String vn = (versionName == null || versionName.trim().length() == 0) ? "1.0" : versionName.trim().replace("'", "");
		return "plugins {\n"
				+ "    id 'com.android.application'\n"
				+ "    id 'org.jetbrains.kotlin.android'\n"
				+ "    id 'org.jetbrains.kotlin.plugin.compose'\n"
				+ "}\n\n"
				+ "android {\n"
				+ "    namespace '" + pkg + "'\n"
				+ "    compileSdk " + compileSdk + "\n\n"
				+ "    defaultConfig {\n"
				+ "        applicationId '" + pkg + "'\n"
				+ "        minSdk " + minSdk + "\n"
				+ "        targetSdk " + targetSdk + "\n"
				+ "        versionCode " + versionCode + "\n"
				+ "        versionName '" + vn + "'\n"
				+ "    }\n\n"
				+ "    buildFeatures {\n"
				+ "        compose true\n"
				+ "    }\n\n"
				+ "    compileOptions {\n"
				+ "        sourceCompatibility JavaVersion.VERSION_17\n"
				+ "        targetCompatibility JavaVersion.VERSION_17\n"
				+ "    }\n"
				+ "    kotlinOptions {\n"
				+ "        jvmTarget = '17'\n"
				+ "    }\n"
				+ "}\n\n"
				+ "dependencies {\n"
				+ "    implementation 'androidx.core:core-ktx:1.15.0'\n"
				+ "    implementation 'androidx.activity:activity-compose:1.9.3'\n"
				+ "    implementation platform('androidx.compose:compose-bom:2024.12.01')\n"
				+ "    implementation 'androidx.compose.ui:ui'\n"
				+ "    implementation 'androidx.compose.ui:ui-graphics'\n"
				+ "    implementation 'androidx.compose.ui:ui-tooling-preview'\n"
				+ "    implementation 'androidx.compose.material3:material3'\n"
				+ "}\n";
	}

	private static String composeThemeKt(String pkg) {
		return "package " + pkg + ".ui.theme\n\n"
				+ "import android.os.Build\n"
				+ "import androidx.compose.foundation.isSystemInDarkTheme\n"
				+ "import androidx.compose.material3.MaterialTheme\n"
				+ "import androidx.compose.material3.darkColorScheme\n"
				+ "import androidx.compose.material3.dynamicDarkColorScheme\n"
				+ "import androidx.compose.material3.dynamicLightColorScheme\n"
				+ "import androidx.compose.material3.lightColorScheme\n"
				+ "import androidx.compose.runtime.Composable\n"
				+ "import androidx.compose.ui.graphics.Color\n"
				+ "import androidx.compose.ui.platform.LocalContext\n\n"
				+ "private val DarkColors = darkColorScheme(\n"
				+ "    primary = Color(0xFFFF8A3D),\n"
				+ "    secondary = Color(0xFF81C784),\n"
				+ "    background = Color(0xFF0E1116)\n"
				+ ")\n\n"
				+ "private val LightColors = lightColorScheme(\n"
				+ "    primary = Color(0xFFE65100),\n"
				+ "    secondary = Color(0xFF2E7D32)\n"
				+ ")\n\n"
				+ "@Composable\n"
				+ "fun AppTheme(\n"
				+ "    darkTheme: Boolean = isSystemInDarkTheme(),\n"
				+ "    content: @Composable () -> Unit\n"
				+ ") {\n"
				+ "    val context = LocalContext.current\n"
				+ "    val colors = when {\n"
				+ "        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && darkTheme -> dynamicDarkColorScheme(context)\n"
				+ "        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)\n"
				+ "        darkTheme -> DarkColors\n"
				+ "        else -> LightColors\n"
				+ "    }\n"
				+ "    MaterialTheme(colorScheme = colors, content = content)\n"
				+ "}\n";
	}

	private static String composeMainActivity(String pkg) {
		return "package " + pkg + "\n\n"
				+ "import android.os.Bundle\n"
				+ "import androidx.activity.ComponentActivity\n"
				+ "import androidx.activity.compose.setContent\n"
				+ "import androidx.activity.enableEdgeToEdge\n"
				+ "import androidx.compose.foundation.layout.Arrangement\n"
				+ "import androidx.compose.foundation.layout.Column\n"
				+ "import androidx.compose.foundation.layout.Spacer\n"
				+ "import androidx.compose.foundation.layout.fillMaxSize\n"
				+ "import androidx.compose.foundation.layout.height\n"
				+ "import androidx.compose.foundation.layout.padding\n"
				+ "import androidx.compose.material3.Button\n"
				+ "import androidx.compose.material3.MaterialTheme\n"
				+ "import androidx.compose.material3.Scaffold\n"
				+ "import androidx.compose.material3.Text\n"
				+ "import androidx.compose.runtime.Composable\n"
				+ "import androidx.compose.runtime.getValue\n"
				+ "import androidx.compose.runtime.mutableIntStateOf\n"
				+ "import androidx.compose.runtime.remember\n"
				+ "import androidx.compose.runtime.setValue\n"
				+ "import androidx.compose.ui.Alignment\n"
				+ "import androidx.compose.ui.Modifier\n"
				+ "import androidx.compose.ui.tooling.preview.Preview\n"
				+ "import androidx.compose.ui.unit.dp\n"
				+ "import " + pkg + ".ui.theme.AppTheme\n\n"
				+ "class MainActivity : ComponentActivity() {\n"
				+ "    override fun onCreate(savedInstanceState: Bundle?) {\n"
				+ "        super.onCreate(savedInstanceState)\n"
				+ "        enableEdgeToEdge()\n"
				+ "        setContent {\n"
				+ "            AppTheme {\n"
				+ "                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->\n"
				+ "                    WelcomeScreen(modifier = Modifier.padding(innerPadding))\n"
				+ "                }\n"
				+ "            }\n"
				+ "        }\n"
				+ "    }\n"
				+ "}\n\n"
				+ "@Composable\n"
				+ "fun WelcomeScreen(modifier: Modifier = Modifier) {\n"
				+ "    var count by remember { mutableIntStateOf(0) }\n"
				+ "    Column(\n"
				+ "        modifier = modifier.fillMaxSize().padding(24.dp),\n"
				+ "        verticalArrangement = Arrangement.Center,\n"
				+ "        horizontalAlignment = Alignment.CenterHorizontally\n"
				+ "    ) {\n"
				+ "        Text(text = \"Hello, Jetpack Compose!\", style = MaterialTheme.typography.headlineSmall)\n"
				+ "        Spacer(modifier = Modifier.height(12.dp))\n"
				+ "        Text(text = \"Taps: $count\", style = MaterialTheme.typography.bodyLarge)\n"
				+ "        Spacer(modifier = Modifier.height(20.dp))\n"
				+ "        Button(onClick = { count++ }) {\n"
				+ "            Text(\"Tap me\")\n"
				+ "        }\n"
				+ "    }\n"
				+ "}\n\n"
				+ "@Preview(showBackground = true)\n"
				+ "@Composable\n"
				+ "private fun WelcomePreview() {\n"
				+ "    AppTheme {\n"
				+ "        WelcomeScreen()\n"
				+ "    }\n"
				+ "}\n";
	}

	// ------------------------------------------------------------------ 7. Basic Views (Kotlin)

	private static String emptyViewsKtMainActivity(String pkg) {
		return "package " + pkg + "\n\n"
				+ "import android.os.Bundle\n"
				+ "import android.widget.TextView\n"
				+ "import androidx.appcompat.app.AppCompatActivity\n"
				+ "import com.google.android.material.button.MaterialButton\n\n"
				+ "class MainActivity : AppCompatActivity() {\n"
				+ "    override fun onCreate(savedInstanceState: Bundle?) {\n"
				+ "        super.onCreate(savedInstanceState)\n"
				+ "        setContentView(R.layout.activity_main)\n\n"
				+ "        val status = findViewById<TextView>(R.id.status_text)\n"
				+ "        findViewById<MaterialButton>(R.id.primary_button).setOnClickListener {\n"
				+ "            status.text = \"Ready to build with Views & Material 3!\"\n"
				+ "        }\n"
				+ "    }\n"
				+ "}\n";
	}

	private static String emptyViewsLayout() {
		return q("<?xml version=`1.0` encoding=`utf-8`?>\n"
				+ "<LinearLayout xmlns:android=`http://schemas.android.com/apk/res/android`\n"
				+ "    xmlns:app=`http://schemas.android.com/apk/res-auto`\n"
				+ "    android:layout_width=`match_parent`\n"
				+ "    android:layout_height=`match_parent`\n"
				+ "    android:orientation=`vertical`\n"
				+ "    android:gravity=`center`\n"
				+ "    android:padding=`24dp`>\n\n"
				+ "    <TextView\n"
				+ "        android:id=`@+id/status_text`\n"
				+ "        android:layout_width=`wrap_content`\n"
				+ "        android:layout_height=`wrap_content`\n"
				+ "        android:gravity=`center`\n"
				+ "        android:text=`Basic Views Activity`\n"
				+ "        android:textSize=`22sp`\n"
				+ "        android:textStyle=`bold` />\n\n"
				+ "    <com.google.android.material.button.MaterialButton\n"
				+ "        android:id=`@+id/primary_button`\n"
				+ "        android:layout_width=`wrap_content`\n"
				+ "        android:layout_height=`wrap_content`\n"
				+ "        android:layout_marginTop=`16dp`\n"
				+ "        android:text=`Get Started` />\n\n"
				+ "</LinearLayout>\n");
	}
}
