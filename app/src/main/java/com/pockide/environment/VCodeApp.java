package com.pockide.environment;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.regex.Pattern;

/**
 * Whole app UI: project home, workspace (explorer, tabs, split editors, key row), omnibar / command palette,
 * project search, settings and preview. Heavy work (file indexing, searching, counting) runs on a small
 * background pool so the UI thread stays free.
 */
final class VCodeApp {
	private static final int REQ_EXPORT = 7101, REQ_IMPORT = 7102, REQ_ICON = 7103, REQ_TOOL_MANUAL = 7104, REQ_TOOL_BUNDLE = 7105, REQ_KEYSTORE = 7106, REQ_ASSET_IMPORT = 7107;
	private static final int T_FILE = 0, T_CMD = 1, T_HIT = 2, T_HEAD = 3, T_INFO = 4;

	private final Activity act;
	private final VPrefs prefs;
	private final FrameLayout holder;
	private final File base;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final ExecutorService io = Executors.newFixedThreadPool(2);
	private VTheme th;
	private boolean destroyed;

	private int screen; // 0 home, 1 workspace, 2 preview
	private File project;
	private final ArrayList<Doc> docs = new ArrayList<Doc>();
	private final Pane[] panes = new Pane[2];
	private int active;
	private boolean split, explorerOpen, dockedExplorer, livePreview;
	private float splitRatio = 0.5f;
	private PreviewView live, full;
	private WebSplitPreview splitPreview;
	private View splitPreviewHandle;
	private LinearLayout splitWrap;
	private EditorOverlays overlays;
	private boolean xmlSplit;
	private final Runnable webSplitReload = new Runnable() {
		@Override
		public void run() {
			if (splitPreview == null || !splitPreview.isShowing()) return;
			Pane cp = pane();
			if (cp != null && cp.doc != null && WebSplitPreview.isWebFile(cp.doc.file)) {
				cp.ed.capture(cp.doc);
				if (cp.doc.dirty && cp.doc.file != null) {
					Fs.write(cp.doc.file, cp.doc.text);
					cp.doc.dirty = false;
					refreshTabs();
					updateStatus();
				}
			}
			File target = WebSplitPreview.resolveHtmlTarget(project, cp != null && cp.doc != null ? cp.doc.file : null);
			if (target != null) splitPreview.scheduleReload(target);
		}
	};
	private Agent agent;
	private Thread aiThread;
	private final ArrayList<String[]> aiLog = new ArrayList<String[]>();
	private Dialog aiDlg;
	private LinearLayout aiList;
	private ScrollView aiScroll;
	private TextView aiStatus;
	private EditText aiInputBox;
	private ImageView aiSend;
	private boolean aiBusy, aiAuto;
	private List<Complete.Item> projectSymbols = Collections.emptyList();
	private ScrollView xmlHost;
	private final Runnable xmlRender = new Runnable() {
		@Override
		public void run() {
			renderXml();
		}
	};
	private File pendingExport;
	private String pendingToolImportId;
	private Bitmap iconBitmap;
	private Runnable iconPicked;

	// project file index (built in the background, used by the explorer filter and the omnibar)
	private ArrayList<File> fileCache;
	private ArrayList<String> fileRel;
	private boolean cacheBuilding;
	private final ArrayList<Runnable> waiters = new ArrayList<Runnable>();

	// home
	private final HashMap<String, Integer> counts = new HashMap<String, Integer>();
	private final HashSet<String> countPending = new HashSet<String>();
	private HomeUi home;

	// workspace views
	private LinearLayout tabsRow, keyRow, editorsBox, breadcrumbRow, inlineFindBar;
	private HorizontalScrollView tabsScroll, keyScroll, breadcrumbBar;
	private EditText inlineFindInput;
	private TextView inlineFindCount;
	private LinearLayout suggestRow;
	private TextView titleView, subView;
	private TextView stPos, stLang, stIndent, stInfo, stWarn;
	private View explorerPanel, explorerDivider, scrim, tabCurrent;
	private ListView explorerList;
	private EditText explorerFilter;
	private ExpAdapter expAdapter;
	private final HashSet<String> expanded = new HashSet<String>();
	private ArrayList<Complete.Item> curSug = new ArrayList<Complete.Item>();
	private int curPrefix;
	private int diagCount;
	private long lastProfiledEndMs;
	private int lastBreadcrumbLine = -1;
	private final Runnable autosave = new Runnable() {
		@Override
		public void run() {
			if (prefs.autoSave) saveAll(false, false);
		}
	};

	private static final class Pane {
		CodeEditor ed;
		CodeMinimapView minimap;
		Doc doc;
		FrameLayout frame;
		View hint;
	}

	interface Cb {
		void run(String s);
	}

	private interface IntCb {
		void run(int i);
	}

	private interface EdCb {
		void run(CodeEditor e);
	}

	private interface Tx {
		String apply(String s);
	}

	VCodeApp(Activity a) {
		act = a;
		SnippetStore.init(a);
		prefs = new VPrefs(a);
		th = prefs.vtheme();
		holder = new FrameLayout(a);
		File root = a.getExternalFilesDir(null);
		if (root == null) root = a.getFilesDir();
		base = new File(root, "projects");
		base.mkdirs();
	}

	// ------------------------------------------------------------------ ui kit

	private int dp(int v) {
		return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f);
	}

	private void toast(String m) {
		Toast.makeText(act, m, Toast.LENGTH_SHORT).show();
	}

	private TextView tv(String t, int sp, int color) {
		TextView v = new TextView(act);
		v.setText(t);
		v.setTextSize(sp);
		v.setTextColor(color);
		return v;
	}

	private GradientDrawable rounded(int color, int radiusDp) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(color);
		g.setCornerRadius(dp(th.r(radiusDp)));
		// Liquid Glass: bright hairline edge on every visible surface (skip tiny bars and invisible masks).
		if (th.glass() && radiusDp >= 8 && (color >>> 24) != 0 && color != 0xFFFFFFFF) g.setStroke(Math.max(1, dp(1) / 2), th.border);
		return g;
	}

	/** Mask for ripples: plain, no stroke. */
	private GradientDrawable maskShape(int radiusDp) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(0xFFFFFFFF);
		g.setCornerRadius(dp(th.r(radiusDp)));
		return g;
	}

	/** Page backdrop: a solid colour, or the soft two-tone gradient the glass themes float their surfaces on. */
	private void paintBackdrop(View v, int solid) {
		if (th.glass()) v.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{th.bgTop, th.bgBottom}));
		else v.setBackgroundColor(solid);
	}

	/** Mini page preview used by the theme picker. */
	private Drawable previewBg(VTheme t) {
		GradientDrawable g = t.glass() ? new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{t.bgTop, t.bgBottom}) : new GradientDrawable();
		if (!t.glass()) g.setColor(t.bg);
		g.setCornerRadius(dp(Math.round(8 * Math.max(1f, t.radius * 0.7f))));
		return g;
	}

	/** Rounded fill (0 = none) with a touch ripple. */
	private Drawable ripple(int fill, int radiusDp) {
		GradientDrawable content = fill == 0 ? null : rounded(fill, radiusDp);
		GradientDrawable mask = maskShape(radiusDp);
		return new RippleDrawable(ColorStateList.valueOf(th.ripple), content, mask);
	}

	private View divider() {
		View v = new View(act);
		v.setBackgroundColor(th.border);
		v.setLayoutParams(new LinearLayout.LayoutParams(-1, 1));
		return v;
	}

	private ImageView iconView(int kind, int sizeDp, int color) {
		ImageView v = new ImageView(act);
		v.setImageDrawable(new Ic(kind, color));
		v.setScaleType(ImageView.ScaleType.FIT_CENTER);
		v.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
		return v;
	}

	private ImageView iconBtn(int kind, View.OnClickListener l) {
		ImageView v = new ImageView(act);
		v.setImageDrawable(new Ic(kind, th.fg));
		v.setScaleType(ImageView.ScaleType.FIT_CENTER);
		v.setPadding(dp(12), dp(12), dp(12), dp(12));
		v.setBackground(ripple(0, 24));
		v.setOnClickListener(l);
		v.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
		return v;
	}

	private TextView textBtn(String t, boolean primary, View.OnClickListener l) {
		TextView b = tv(t, 14, primary ? th.onAccent : th.accent);
		b.setTypeface(Typeface.DEFAULT_BOLD);
		b.setGravity(Gravity.CENTER);
		b.setMinimumHeight(dp(48));
		b.setSingleLine(true);
		b.setEllipsize(TextUtils.TruncateAt.END);
		b.setPadding(dp(14), dp(10), dp(14), dp(10));
		b.setBackground(ripple(primary ? th.accent : 0, 10));
		b.setOnClickListener(l);
		return b;
	}

	private TextView key(String t, View.OnClickListener l) {
		TextView b = tv(t, 14, th.fg);
		b.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
		b.setGravity(Gravity.CENTER);
		b.setMinWidth(dp(42));
		b.setMinimumHeight(dp(42));
		b.setPadding(dp(9), dp(8), dp(9), dp(8));
		GradientDrawable g = new GradientDrawable();
		g.setColor(th.surface);
		g.setCornerRadius(dp(8));
		g.setStroke(Math.max(1, dp(1)), th.border);
		b.setBackground(new RippleDrawable(ColorStateList.valueOf(th.ripple), g, maskShape(8)));
		b.setOnClickListener(l);
		return b;
	}

	private ImageView iconKey(int kind, View.OnClickListener l) {
		ImageView v = new ImageView(act);
		v.setImageDrawable(new Ic(kind, th.fg));
		v.setScaleType(ImageView.ScaleType.FIT_CENTER);
		v.setPadding(dp(10), dp(10), dp(10), dp(10));
		v.setBackground(ripple(VTheme.blend(th.bar, th.fg, 0.1f), 8));
		v.setOnClickListener(l);
		v.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(42)));
		return v;
	}

	private void styleChip(TextView c, boolean on) {
		c.setTextColor(on ? th.accent : th.muted);
		c.setBackground(rounded(on ? ((th.accent & 0x00FFFFFF) | 0x33000000) : th.surface, 16));
	}

	private TextView chip(String t, boolean on, View.OnClickListener l) {
		TextView c = tv(t, 13, th.fg);
		c.setGravity(Gravity.CENTER);
		c.setSingleLine(true);
		c.setMinimumHeight(dp(40));
		c.setPadding(dp(14), dp(8), dp(14), dp(8));
		styleChip(c, on);
		c.setOnClickListener(l);
		return c;
	}

	private TextView sectionLabel(String t) {
		TextView v = tv(t.toUpperCase(Locale.ROOT), 11, th.muted);
		v.setTypeface(Typeface.DEFAULT_BOLD);
		v.setLetterSpacing(0.08f);
		v.setPadding(dp(2), dp(14), 0, dp(6));
		return v;
	}

	private EditText input(String hint) {
		EditText e = new EditText(act);
		e.setHint(hint);
		e.setHintTextColor(th.muted);
		e.setTextColor(th.fg);
		e.setTextSize(15);
		e.setSingleLine(true);
		e.setBackground(rounded(th.bg, 10));
		e.setPadding(dp(12), dp(10), dp(12), dp(10));
		return e;
	}

	private LinearLayout topBar(String title, String sub, View... actions) {
		LinearLayout b = new LinearLayout(act);
		b.setGravity(Gravity.CENTER_VERTICAL);
		b.setBackgroundColor(th.bar);
		int vPad = Math.max(2, (th.oneUi() ? 8 : 4) + prefs.densityPadDelta());
		b.setPadding(dp(4), dp(vPad), dp(4), dp(vPad));
		LinearLayout col = new LinearLayout(act);
		col.setOrientation(LinearLayout.VERTICAL);
		col.setMinimumWidth(dp(84));
		col.setPadding(dp(th.oneUi() ? 14 : 10), 0, dp(8), 0);
		titleView = tv(title, th.oneUi() ? 20 : 17, th.fg);
		titleView.setTypeface(Typeface.DEFAULT_BOLD);
		titleView.setSingleLine(true);
		titleView.setEllipsize(TextUtils.TruncateAt.END);
		col.addView(titleView);
		subView = tv(sub == null ? "" : sub, 11, th.muted);
		subView.setSingleLine(true);
		subView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
		subView.setVisibility(sub == null || sub.length() == 0 ? View.GONE : View.VISIBLE);
		col.addView(subView);
		b.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
		if (actions.length <= 3) {
			for (View a : actions) b.addView(a);
		} else {
			// Keep index 1 directly attached so showWorkspace() can place col right after actions[0] (menu),
			// while remaining actions scroll safely on ultra-narrow or split-screen widths.
			b.addView(actions[0]);
			HorizontalScrollView ah = new HorizontalScrollView(act) {
				@Override
				protected void onMeasure(int ws, int hs) {
					int cap = Math.max(dp(128), act.getResources().getDisplayMetrics().widthPixels - dp(156));
					int wMode = MeasureSpec.getMode(ws);
					int wSize = MeasureSpec.getSize(ws);
					int bounded = wMode == MeasureSpec.UNSPECIFIED ? MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST)
							: MeasureSpec.makeMeasureSpec(Math.min(wSize, cap), wMode);
					super.onMeasure(bounded, hs);
				}
			};
			ah.setHorizontalScrollBarEnabled(false);
			LinearLayout ar = new LinearLayout(act);
			ar.setGravity(Gravity.CENTER_VERTICAL);
			for (int i = 1; i < actions.length; i++) ar.addView(actions[i]);
			ah.addView(ar);
			b.addView(ah, new LinearLayout.LayoutParams(-2, -2));
		}
		return b;
	}

	private void setPage(View v) {
		holder.removeAllViews();
		paintBackdrop(holder, th.bar);
		holder.addView(v, new FrameLayout.LayoutParams(-1, -1));
	}

	private View pad(View v) {
		FrameLayout f = new FrameLayout(act);
		f.setPadding(dp(18), dp(8), dp(18), 0);
		f.addView(v);
		return f;
	}

	/** Themed alert builder: rounded surface, accent buttons, light/dark base chosen from the palette. */
	private final class TB extends AlertDialog.Builder {
		TB(String title) {
			super(act, th.light ? android.R.style.Theme_DeviceDefault_Light_Dialog_Alert : android.R.style.Theme_DeviceDefault_Dialog_Alert);
			setTitle(title);
		}

		@Override
		public AlertDialog show() {
			AlertDialog d = create();
			try {
				d.getWindow().setBackgroundDrawable(rounded(th.glass() ? ((th.bar & 0x00FFFFFF) | 0xEE000000) : th.bar, 16));
			} catch (Throwable ignored) {
			}
			d.show();
			int[] ids = {AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL};
			for (int id : ids) {
				TextView b = d.getButton(id);
				if (b != null) b.setTextColor(th.accent);
			}
			return d;
		}
	}

	private AlertDialog.Builder dlg(String title) {
		return new TB(title);
	}

	/** One-line text prompt as a bottom sheet. */
	private void ask(String title, String hint, String initial, final Cb ok) {
		final Sheet sh = new Sheet(act, th).title(title, null);
		final EditText in = sh.field(hint, initial);
		sh.buttons("Cancel", "OK", () -> {
			String t = in.getText().toString().trim();
			if (t.length() == 0) return false;
			ok.run(t);
			return true;
		}).show();
	}

	private void confirm(String title, String action, final Runnable go) {
		new Sheet(act, th).title(title, null).buttons("Cancel", action, action.startsWith("Delete"), () -> {
			go.run();
			return true;
		}).show();
	}

	/** List of actions as a bottom sheet (labels[danger] is drawn red; pass -1 for none). */
	private void menuSheet(String title, String sub, String[] labels, int[] icons, int danger, final IntCb cb) {
		Sheet sh = new Sheet(act, th).title(title, sub);
		for (int i = 0; i < labels.length; i++) {
			final int idx = i;
			if (i == danger) sh.divider();
			sh.action(icons[i], labels[i], null, i == danger, () -> cb.run(idx));
		}
		sh.show();
	}

	private void copyText(String label, String text) {
		ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
		if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, text));
		toast("Copied");
	}

	private static String ago(long t) {
		long s = (System.currentTimeMillis() - t) / 1000;
		if (s < 60) return "just now";
		if (s < 3600) return (s / 60) + " min ago";
		if (s < 86400) return (s / 3600) + " h ago";
		if (s < 7 * 86400) return (s / 86400) + " d ago";
		return new SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(new Date(t));
	}

	private static int lineAt(String t, int off) {
		int line = 1;
		int n = Math.min(off, t.length());
		for (int i = 0; i < n; i++) if (t.charAt(i) == '\n') line++;
		return line;
	}

	// ------------------------------------------------------------------ lifecycle

	void start() {
		act.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
		if (Build.VERSION.SDK_INT >= 35 && act.getApplicationInfo().targetSdkVersion >= 35) {
			holder.setOnApplyWindowInsetsListener((v, ins) -> {
				android.graphics.Insets i = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
				v.setPadding(i.left, i.top, i.right, i.bottom);
				return ins;
			});
		}
		act.setContentView(holder);
		applyBars();
		String last = prefs.getLast();
		File lf = last.length() > 0 ? new File(base, last) : null;
		if (lf != null && lf.isDirectory() && prefs.restoreSession) openProject(lf);
		else showHome();
	}

	private void applyBars() {
		try {
			if (prefs.keepScreenOn) act.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
			else act.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
			act.getWindow().setStatusBarColor(th.glass() ? th.bgTop | 0xFF000000 : th.bar);
			act.getWindow().setNavigationBarColor(th.glass() ? th.bgBottom | 0xFF000000 : th.bar);
			if (Build.VERSION.SDK_INT >= 23) {
				int f = act.getWindow().getDecorView().getSystemUiVisibility();
				if (th.light) f |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
				else f &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
				act.getWindow().getDecorView().setSystemUiVisibility(f);
			}
		} catch (Throwable ignored) {
		}
	}

	void onPause() {
		saveAll(false);
		saveSession();
	}

	void onDestroy() {
		destroyed = true;
		io.shutdownNow();
		if (aiThread != null) aiThread.interrupt();
		if (live != null) live.destroy();
		if (full != null) full.destroy();
	}

	boolean back() {
		if (screen == 0 && home != null && home.back()) return true;
		if (screen == 2) {
			closePreview();
			return true;
		}
		if (screen == 1) {
			if (explorerOpen) {
				toggleExplorer();
				return true;
			}
			closeProject();
			return true;
		}
		return false;
	}

	private void refreshScreen() {
		if (screen == 1) showWorkspace();
		else if (screen == 0) showHome();
	}

	private void setTheme(int i) {
		prefs.theme = i;
		prefs.save();
		th = prefs.vtheme();
		applyBars();
		refreshScreen();
	}

	// ------------------------------------------------------------------ background file index

	private void invalidateCache() {
		fileCache = null;
		fileRel = null;
	}

	private void withFiles(final Runnable r) {
		if (project == null) return;
		if (fileCache != null) {
			r.run();
			return;
		}
		waiters.add(r);
		if (!cacheBuilding) startIndex();
	}

	private void startIndex() {
		cacheBuilding = true;
		final File root = project;
		io.execute(() -> {
			final ArrayList<File> l = new ArrayList<File>();
			Fs.walk(root, l, false, 20000);
			final ArrayList<String> rel = new ArrayList<String>(l.size());
			for (File f : l) rel.add(Fs.rel(root, f));
			main.post(() -> {
				cacheBuilding = false;
				if (destroyed) return;
				if (root != project) {
					if (!waiters.isEmpty()) startIndex();
					return;
				}
				fileCache = l;
				fileRel = rel;
				ArrayList<Runnable> w = new ArrayList<Runnable>(waiters);
				waiters.clear();
				for (Runnable x : w) x.run();
			});
		});
	}

	// ------------------------------------------------------------------ home

	private void showHome() {
		screen = 0;
		countPending.clear();
		home = new HomeUi(act, th, base, new HomeUi.Host() {
			@Override
			public void openProject(File f) {
				VCodeApp.this.openProject(f);
			}

			@Override
			public void projectMenu(File f) {
				VCodeApp.this.projectMenu(f);
			}

			@Override
			public void newProject(int template, boolean locked) {
				newProjectSheet(template, locked);
			}

			@Override
			public void importZip() {
				pickZip();
			}

			@Override
			public void cloneGitHub() {
				cloneGitHubSheet();
			}

			@Override
			public void settings() {
				settingsDialog();
			}

			@Override
			public void buildTools() {
				openBuildTools();
			}

			@Override
			public void mcpHub() {
				openMcpHub();
			}

			@Override
			public Integer count(File f) {
				Integer c = counts.get(f.getPath());
				if (c == null) requestCount(f);
				return c;
			}

			@Override
			public void info(String title, String message) {
				new Sheet(act, th).title(title, null).message(message).done("OK").show();
			}

			@Override
			public void openLesson(LearnCatalog.Track track, LearnCatalog.Lesson lesson) {
				String dirName = "Learn_" + track.name;
				File dir = new File(base, dirName);
				dir.mkdirs();
				File target = new File(dir, lesson.filename);
				File parent = target.getParentFile();
				if (parent != null) parent.mkdirs();
				Fs.write(target, lesson.code);
				toast("Opened " + lesson.title + " in " + dirName);
				openProject(dir);
				openFile(target);
			}

			@Override
			public void openTemplate(int templateIndex) {
				newProjectSheet(templateIndex, true);
			}
		});
		setPage(home.build());
		maybePromptBuildTools();
	}

	private void cloneGitHubSheet() {
		final Sheet sh = new Sheet(act, th).title("Clone GitHub Repository", "Clone any public or private repo into your workspace");
		final EditText repoIn = sh.input("owner/repo or https://github.com/owner/repo", "");
		final EditText branchIn = sh.input("Branch (leave blank for default branch)", "");
		final EditText tokenIn = sh.input("GitHub Personal Access Token (optional for public repos)", GitHubBuild.token(act));
		tokenIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
		final TextView status = tv("", 12, th.accent);
		status.setPadding(dp(2), dp(8), dp(2), dp(2));
		status.setVisibility(View.GONE);

		sh.add(fieldLabel("Repository"));
		sh.add(repoIn, 4);
		sh.add(fieldLabel("Branch"));
		sh.add(branchIn, 4);
		sh.add(fieldLabel("Access Token (private repos & push)"));
		sh.add(tokenIn, 4);
		sh.add(status, 4);

		final boolean[] busy = {false};
		sh.buttons("Cancel", "Clone", () -> {
			if (busy[0]) return false;
			String repo = repoIn.getText().toString().trim();
			String branch = branchIn.getText().toString().trim();
			String tok = tokenIn.getText().toString().trim();
			if (repo.length() == 0) {
				toast("Enter owner/repo or a GitHub URL");
				return false;
			}
			if (tok.length() > 0) GitHubBuild.saveToken(act, tok);
			busy[0] = true;
			status.setVisibility(View.VISIBLE);
			status.setTextColor(th.accent);
			status.setText("Starting clone…");
			io.execute(() -> {
				try {
					File cloned = GitHubSync.cloneRepo(act, repo, branch, tok, base,
							msg -> main.post(() -> status.setText(msg)));
					ConsoleLog.info("VCS", "Cloned " + repo + " into " + cloned.getName());
					main.post(() -> {
						busy[0] = false;
						sh.dismiss();
						toast("Cloned " + cloned.getName());
						openProject(cloned);
					});
				} catch (Exception e) {
					ConsoleLog.error("VCS", "Clone failed: " + e.getMessage());
					main.post(() -> {
						busy[0] = false;
						status.setTextColor(th.error);
						status.setText("Failed: " + e.getMessage());
					});
				}
			});
			return false;
		}).show();
	}

	private void maybePromptBuildTools() {
		android.content.SharedPreferences sp = act.getSharedPreferences("pocketsyntax_tools", 0);
		if (sp.getBoolean("seen_tools_hint", false)) return;
		sp.edit().putBoolean("seen_tools_hint", true).apply();
		io.execute(() -> {
			BuildToolsManager mgr = new BuildToolsManager(act);
			if (mgr.isKotlinReady()) return;
			final int count = mgr.missingKotlinComponents().size();
			final String sz = BuildToolsPaths.formatBytes(mgr.totalDownloadBytes(mgr.missingKotlinComponents()));
			main.post(() -> {
				if (destroyed || screen != 0) return;
				new Sheet(act, th)
						.title("Optional Kotlin Tools", "Java builds are ready right now")
						.message("Java compilation works offline immediately. To compile Kotlin (.kt) Android apps on this device, install the " + count + " Kotlin compiler package(s) (" + sz + ") from Maven Central or import an offline bundle.")
						.buttons("Later", "Open Manager", () -> {
							openBuildTools();
							return true;
						}).show();
			});
		});
	}

	private void openBuildTools() {
		BuildToolsSheetUi.show(act, th, io, new BuildToolsSheetUi.Host() {
			@Override
			public void importSingle(BuildToolComponent c) {
				pendingToolImportId = c.id;
				Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
				i.addCategory(Intent.CATEGORY_OPENABLE);
				i.setType("*/*");
				act.startActivityForResult(i, REQ_TOOL_MANUAL);
			}

			@Override
			public void importBundle() {
				Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
				i.addCategory(Intent.CATEGORY_OPENABLE);
				i.setType("*/*");
				i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
				act.startActivityForResult(i, REQ_TOOL_BUNDLE);
			}
		});
	}

	private void requestCount(final File f) {
		final String key = f.getPath();
		if (!countPending.add(key) || destroyed) return;
		try {
			io.execute(() -> {
				final int n = Fs.count(f);
				main.post(() -> {
					counts.put(key, n);
					if (screen == 0 && home != null) home.countReady(key);
				});
			});
		} catch (Exception ignored) {
		}
	}

	private void projectMenu(final File f) {
		menuSheet(f.getName(), HomeUi.kind(f) + "  ·  " + ago(f.lastModified()), new String[]{"Open", "Export as ZIP", "Rename", "Delete"},
				new int[]{Ic.FOLDER_OPEN, Ic.ZIP, Ic.EDIT, Ic.TRASH}, 3, w -> {
			if (w == 0) openProject(f);
			else if (w == 1) exportZip(f);
			else if (w == 2) ask("Rename project", "name", f.getName(), s -> {
				File t = new File(base, Fs.safeName(s));
				if (t.exists()) toast("Already exists");
				else {
					prefs.forgetProject(f.getName());
					f.renameTo(t);
					showHome();
				}
			});
			else confirm("Delete " + f.getName() + "?", "Delete", () -> {
				prefs.forgetProject(f.getName());
				Fs.delete(f);
				showHome();
			});
		});
	}

	private Bitmap decodeIcon(Uri uri) {
		try {
			BitmapFactory.Options o = new BitmapFactory.Options();
			o.inJustDecodeBounds = true;
			InputStream is = act.getContentResolver().openInputStream(uri);
			BitmapFactory.decodeStream(is, null, o);
			is.close();
			int k = 1;
			while (o.outWidth / k > 1024 || o.outHeight / k > 1024) k *= 2;
			BitmapFactory.Options o2 = new BitmapFactory.Options();
			o2.inSampleSize = k;
			is = act.getContentResolver().openInputStream(uri);
			Bitmap b = BitmapFactory.decodeStream(is, null, o2);
			is.close();
			return b;
		} catch (Exception e) {
			return null;
		}
	}

	private TextView fieldLabel(String t) {
		TextView l = tv(t, 12, th.muted);
		l.setPadding(dp(6), dp(12), 0, dp(4));
		return l;
	}

	/** Tap-to-choose field (like a spinner): opens a sheet with the options, newest first. */
	private View sdkField(final String label, final int lo, final int hi, final int[] cur) {
		LinearLayout c = new LinearLayout(act);
		c.setOrientation(LinearLayout.VERTICAL);
		c.addView(fieldLabel(label));
		LinearLayout f = new LinearLayout(act);
		f.setGravity(Gravity.CENTER_VERTICAL);
		f.setPadding(dp(16), dp(14), dp(14), dp(14));
		f.setBackground(rounded(th.surface, 16));
		final TextView val = tv(AndroidProject.sdkName(cur[0]), 16, th.fg);
		f.addView(val, new LinearLayout.LayoutParams(0, -2, 1f));
		f.addView(iconView(Ic.CHEVRON_DOWN, 18, th.muted));
		f.setOnClickListener(v -> {
			Sheet sh = new Sheet(act, th).title(label, null);
			for (int api = hi; api >= lo; api--) {
				final int a = api;
				sh.option(AndroidProject.sdkName(a), a == cur[0], () -> {
					cur[0] = a;
					val.setText(AndroidProject.sdkName(a));
				});
			}
			sh.show();
		});
		c.addView(f);
		return c;
	}

	/** Name + starting point with live animated preview and collapsible advanced Android options. */
	private void newProjectSheet(final int pre, final boolean locked) {
		final int[] sel = {Math.max(0, Math.min(pre, Templates.NAMES.length - 1))};
		iconBitmap = null;
		final Sheet sh = new Sheet(act, th);
		if (locked) sh.title(Templates.NAMES[sel[0]], sel[0] < Templates.DESC.length ? Templates.DESC[sel[0]] : null);
		else sh.title("New project", "Pick a template and give it a name");

		// Animated visual preview card (live phone / browser / terminal mockup)
		final ProjectPreviewView preview = new ProjectPreviewView(act, th);
		preview.setTemplate(sel[0]);
		LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(-1, dp(138));
		pvLp.topMargin = dp(6);
		pvLp.bottomMargin = dp(8);
		sh.add(preview, 2);
		preview.setLayoutParams(pvLp);

		final EditText name = sh.field("e.g. MyApp", "");

		// Quick-start name suggestions for effortless one-tap creation
		HorizontalScrollView nameSugScroll = new HorizontalScrollView(act);
		nameSugScroll.setHorizontalScrollBarEnabled(false);
		LinearLayout nameSugRow = new LinearLayout(act);
		final String[] sugNames = {"MyApp", "NotesApp", "WeatherUI", "TodoCompose"};
		for (final String sn : sugNames) {
			TextView sc = chip(sn, false, v -> {
				name.setText(sn);
				name.setSelection(sn.length());
			});
			sc.setMinimumHeight(dp(48));
			LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
			slp.rightMargin = dp(6);
			nameSugRow.addView(sc, slp);
		}
		nameSugScroll.addView(nameSugRow);
		sh.add(nameSugScroll, 4);

		// ---- Collapsible Android app options (keeps simple creation 2 taps!)
		final LinearLayout advWrap = new LinearLayout(act);
		advWrap.setOrientation(LinearLayout.VERTICAL);
		advWrap.setVisibility(Templates.isAndroid(sel[0]) ? View.VISIBLE : View.GONE);

		final LinearLayout advToggle = new LinearLayout(act);
		advToggle.setGravity(Gravity.CENTER_VERTICAL);
		advToggle.setMinimumHeight(dp(48));
		advToggle.setPadding(dp(14), dp(10), dp(12), dp(10));
		advToggle.setBackground(rounded(th.surface, 14));
		LinearLayout advTextCol = new LinearLayout(act);
		advTextCol.setOrientation(LinearLayout.VERTICAL);
		TextView advTitle = tv("Customize Android options", 13, th.fg);
		advTitle.setTypeface(Typeface.DEFAULT_BOLD);
		advTextCol.addView(advTitle);
		final TextView advSummary = tv(AndroidProject.packageFor("") + "  ·  API 21–" + AndroidProject.TARGET_SDK, 11, th.muted);
		advTextCol.addView(advSummary);
		advToggle.addView(advTextCol, new LinearLayout.LayoutParams(0, -2, 1f));
		final TextView advArrow = tv("Show ▾", 12, th.accent);
		advArrow.setTypeface(Typeface.DEFAULT_BOLD);
		advToggle.addView(advArrow);
		advWrap.addView(advToggle, lpTop(10));

		final LinearLayout box = new LinearLayout(act);
		box.setOrientation(LinearLayout.VERTICAL);
		box.setVisibility(View.GONE);
		advWrap.addView(box);

		advToggle.setOnClickListener(v -> {
			boolean show = box.getVisibility() != View.VISIBLE;
			box.setVisibility(show ? View.VISIBLE : View.GONE);
			advArrow.setText(show ? "Hide ▴" : "Show ▾");
		});

		// icon + roundness
		LinearLayout iconRow = new LinearLayout(act);
		iconRow.setGravity(Gravity.CENTER_VERTICAL);
		final FrameLayout prev = new FrameLayout(act);
		prev.setBackground(rounded(th.surface, 20));
		final ImageView prevImg = new ImageView(act);
		prevImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
		prev.addView(prevImg, new FrameLayout.LayoutParams(-1, -1));
		iconRow.addView(prev, new LinearLayout.LayoutParams(dp(84), dp(84)));
		LinearLayout rc = new LinearLayout(act);
		rc.setOrientation(LinearLayout.VERTICAL);
		rc.setPadding(dp(16), 0, 0, 0);
		rc.addView(tv("App icon", 14, th.muted));
		LinearLayout btns = new LinearLayout(act);
		final TextView pick = chip("Choose icon", true, null);
		final TextView clear = chip("Remove", false, null);
		LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
		bl.topMargin = dp(6);
		bl.rightMargin = dp(8);
		btns.addView(pick, bl);
		btns.addView(clear, new LinearLayout.LayoutParams(-2, -2));
		clear.setVisibility(View.GONE);
		LinearLayout.LayoutParams bl2 = new LinearLayout.LayoutParams(-2, -2);
		bl2.topMargin = dp(6);
		btns.setLayoutParams(bl2);
		rc.addView(btns);
		iconRow.addView(rc, new LinearLayout.LayoutParams(0, -2, 1f));
		box.addView(iconRow, lpTop(14));

		final int[] round = {22};
		final TextView roundL = tv("Roundness: 22%", 14, th.fg);
		roundL.setPadding(dp(6), dp(14), 0, 0);
		box.addView(roundL);
		final SeekBar bar = new SeekBar(act);
		bar.setMax(50);
		bar.setProgress(22);
		if (Build.VERSION.SDK_INT >= 21) {
			bar.setProgressTintList(ColorStateList.valueOf(th.accent));
			bar.setThumbTintList(ColorStateList.valueOf(th.accent));
		}
		box.addView(bar);
		final TextView roundHint = tv("Choose an icon first to set the corner radius.", 12, th.muted);
		roundHint.setPadding(dp(6), 0, 0, dp(2));
		box.addView(roundHint);

		final Runnable refreshIcon = () -> {
			boolean has = iconBitmap != null;
			if (has) {
				prevImg.setPadding(0, 0, 0, 0);
				prevImg.setImageBitmap(AndroidProject.renderIcon(iconBitmap, 192, round[0]));
			} else {
				prevImg.setPadding(dp(28), dp(28), dp(28), dp(28));
				prevImg.setImageDrawable(new Ic(Ic.PLUS, th.muted));
			}
			preview.setIcon(iconBitmap, round[0]);
			bar.setEnabled(has);
			bar.setAlpha(has ? 1f : 0.4f);
			roundHint.setVisibility(has ? View.GONE : View.VISIBLE);
			clear.setVisibility(has ? View.VISIBLE : View.GONE);
			pick.setText(has ? "Change icon" : "Choose icon");
		};
		bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
			public void onProgressChanged(SeekBar sb, int p, boolean u) {
				round[0] = p;
				roundL.setText("Roundness: " + p + "%");
				if (iconBitmap != null) prevImg.setImageBitmap(AndroidProject.renderIcon(iconBitmap, 192, p));
				preview.setIcon(iconBitmap, p);
			}

			public void onStartTrackingTouch(SeekBar sb) {
			}

			public void onStopTrackingTouch(SeekBar sb) {
			}
		});
		pick.setOnClickListener(v -> {
			iconPicked = refreshIcon;
			Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
			i.addCategory(Intent.CATEGORY_OPENABLE);
			i.setType("image/*");
			act.startActivityForResult(i, REQ_ICON);
		});
		clear.setOnClickListener(v -> {
			iconBitmap = null;
			refreshIcon.run();
		});
		refreshIcon.run();

		// text fields
		final EditText appName = sh.input("App name (defaults to the project name)", "");
		box.addView(fieldLabel("App name"));
		box.addView(appName);
		final EditText pkg = sh.input("com.example.app", AndroidProject.packageFor(""));
		box.addView(fieldLabel("Package name"));
		box.addView(pkg);
		final boolean[] syncing = {false}, touched = {false};
		final int[] compile = {AndroidProject.TARGET_SDK}, min = {21}, target = {AndroidProject.TARGET_SDK};
		final Runnable updateAdvSummary = () -> {
			String pTxt = pkg.getText().toString().trim();
			if (pTxt.length() == 0) pTxt = AndroidProject.packageFor("");
			advSummary.setText(pTxt + "  ·  API " + min[0] + "–" + target[0]);
		};
		pkg.addTextChangedListener(new TextWatcher() {
			public void beforeTextChanged(CharSequence c, int a, int b, int d) {
			}

			public void onTextChanged(CharSequence c, int a, int b, int d) {
				if (!syncing[0]) touched[0] = true;
				updateAdvSummary.run();
			}

			public void afterTextChanged(Editable e) {
			}
		});
		name.addTextChangedListener(new TextWatcher() {
			public void beforeTextChanged(CharSequence c, int a, int b, int d) {
			}

			public void onTextChanged(CharSequence c, int a, int b, int d) {
				String cur = c.toString().trim();
				preview.setProjectName(cur);
				if (touched[0]) return;
				syncing[0] = true;
				pkg.setText(AndroidProject.packageFor(cur));
				syncing[0] = false;
				updateAdvSummary.run();
			}

			public void afterTextChanged(Editable e) {
			}
		});

		LinearLayout vr = new LinearLayout(act);
		LinearLayout v1 = new LinearLayout(act);
		v1.setOrientation(LinearLayout.VERTICAL);
		final EditText vName = sh.input("1.0", "1.0");
		v1.addView(fieldLabel("Version name"));
		v1.addView(vName);
		LinearLayout v2 = new LinearLayout(act);
		v2.setOrientation(LinearLayout.VERTICAL);
		final EditText vCode = sh.input("1", "1");
		vCode.setInputType(InputType.TYPE_CLASS_NUMBER);
		v2.addView(fieldLabel("Version code"));
		v2.addView(vCode);
		vr.addView(v1, new LinearLayout.LayoutParams(0, -2, 1f));
		LinearLayout.LayoutParams v2l = new LinearLayout.LayoutParams(0, -2, 1f);
		v2l.leftMargin = dp(10);
		vr.addView(v2, v2l);
		box.addView(vr);

		box.addView(sdkField("Compile SDK version", 28, 36, compile));
		box.addView(sdkField("Minimum SDK version", 21, 36, min));
		box.addView(sdkField("Target SDK version", 28, 36, target));
		final EditText appCls = sh.input("Application class name (optional)", "");
		box.addView(fieldLabel("Application class"));
		box.addView(appCls);

		if (!locked) {
			sh.label("Project template");
			final int[] activeCat = {Templates.CAT_ALL};

			// Selected template summary card with "Browse all" button
			final LinearLayout selCard = new LinearLayout(act);
			selCard.setOrientation(LinearLayout.VERTICAL);
			selCard.setPadding(dp(14), dp(12), dp(14), dp(12));
			GradientDrawable selBg = rounded(th.surface, 16);
			selBg.setStroke(Math.max(1, dp(1)), (th.accent & 0x00FFFFFF) | 0x66000000);
			selCard.setBackground(selBg);

			LinearLayout selTop = new LinearLayout(act);
			selTop.setGravity(Gravity.CENTER_VERTICAL);
			final FrameLayout selTile = new FrameLayout(act);
			selTile.setBackground(rounded((th.accent & 0x00FFFFFF) | 0x24000000, 12));
			final ImageView selIcon = iconView(templateIconFor(sel[0]), 18, th.accent);
			selTile.addView(selIcon, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
			selTop.addView(selTile, new LinearLayout.LayoutParams(dp(36), dp(36)));

			LinearLayout selInfo = new LinearLayout(act);
			selInfo.setOrientation(LinearLayout.VERTICAL);
			selInfo.setPadding(dp(10), 0, dp(8), 0);
			final TextView selName = tv(Templates.NAMES[sel[0]], 15, th.fg);
			selName.setTypeface(Typeface.DEFAULT_BOLD);
			selName.setSingleLine(true);
			selName.setEllipsize(TextUtils.TruncateAt.END);
			selInfo.addView(selName);
			final TextView selBadge = tv(Templates.badgeOf(sel[0]), 11, th.accent);
			selBadge.setTypeface(Typeface.DEFAULT_BOLD);
			selInfo.addView(selBadge);
			selTop.addView(selInfo, new LinearLayout.LayoutParams(0, -2, 1f));

			final TextView browseBtn = chip("Browse all", true, null);
			browseBtn.setMinimumHeight(dp(48));
			selTop.addView(browseBtn);
			selCard.addView(selTop);

			final TextView selDesc = tv(sel[0] < Templates.DESC.length ? Templates.DESC[sel[0]] : "", 12, th.muted);
			selDesc.setPadding(0, dp(8), 0, 0);
			selCard.addView(selDesc);

			final TextView selHigh = tv(Templates.highlightsOf(sel[0]), 11, (th.fg & 0x00FFFFFF) | 0x99000000);
			selHigh.setPadding(0, dp(4), 0, 0);
			selHigh.setSingleLine(true);
			selHigh.setEllipsize(TextUtils.TruncateAt.END);
			selCard.addView(selHigh);
			sh.add(selCard, 4);

			// Category filter pills
			HorizontalScrollView catScroll = new HorizontalScrollView(act);
			catScroll.setHorizontalScrollBarEnabled(false);
			LinearLayout catRow = new LinearLayout(act);
			final TextView[] catBtns = new TextView[Templates.CAT_NAMES.length];

			// Quick-pick template cards strip
			HorizontalScrollView hs = new HorizontalScrollView(act);
			hs.setHorizontalScrollBarEnabled(false);
			final LinearLayout cardStrip = new LinearLayout(act);
			hs.addView(cardStrip);

			final Runnable[] rebuildCards = {null};
			final IntCb selectTemplate = i -> {
				sel[0] = i;
				selIcon.setImageDrawable(new Ic(templateIconFor(i), th.accent));
				selName.setText(Templates.NAMES[i]);
				selBadge.setText(Templates.badgeOf(i));
				selDesc.setText(i < Templates.DESC.length ? Templates.DESC[i] : "");
				selHigh.setText(Templates.highlightsOf(i));
				advWrap.setVisibility(Templates.isAndroid(i) ? View.VISIBLE : View.GONE);
				preview.setTemplate(i);
				preview.setProjectName(name.getText().toString().trim());
				if (rebuildCards[0] != null) rebuildCards[0].run();
			};

			rebuildCards[0] = () -> {
				cardStrip.removeAllViews();
				for (final int idx : Templates.displayOrder()) {
					if (activeCat[0] != Templates.CAT_ALL && Templates.categoryOf(idx) != activeCat[0]) continue;
					boolean on = idx == sel[0];
					LinearLayout tc = new LinearLayout(act);
					tc.setOrientation(LinearLayout.VERTICAL);
					tc.setMinimumHeight(dp(84));
					tc.setPadding(dp(12), dp(10), dp(12), dp(10));
					GradientDrawable bg = rounded(on ? ((th.accent & 0x00FFFFFF) | 0x26000000) : th.surface, 14);
					bg.setStroke(Math.max(1, dp(1)), on ? th.accent : th.border);
					tc.setBackground(bg);

					LinearLayout top = new LinearLayout(act);
					top.setGravity(Gravity.CENTER_VERTICAL);
					TextView badge = tv(Templates.badgeOf(idx), 10, on ? th.accent : th.muted);
					badge.setTypeface(Typeface.DEFAULT_BOLD);
					badge.setSingleLine(true);
					badge.setEllipsize(TextUtils.TruncateAt.END);
					top.addView(badge, new LinearLayout.LayoutParams(0, -2, 1f));
					if (on) {
						top.addView(iconView(Ic.CHECK, 14, th.accent));
					}
					tc.addView(top);

					TextView tName = tv(Templates.NAMES[idx], 13, th.fg);
					tName.setTypeface(Typeface.DEFAULT_BOLD);
					tName.setSingleLine(true);
					tName.setEllipsize(TextUtils.TruncateAt.END);
					tName.setPadding(0, dp(4), 0, 0);
					tc.addView(tName);

					TextView tSub = tv(Templates.highlightsOf(idx), 11, th.muted);
					tSub.setMaxLines(2);
					tSub.setEllipsize(TextUtils.TruncateAt.END);
					tSub.setPadding(0, dp(3), 0, 0);
					tc.addView(tSub);

					tc.setOnClickListener(v -> selectTemplate.run(idx));
					LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(166), -2);
					clp.rightMargin = dp(8);
					cardStrip.addView(tc, clp);
				}
			};

			for (int c = 0; c < Templates.CAT_NAMES.length; c++) {
				final int cat = c;
				TextView ch = chip(Templates.CAT_NAMES[c], c == activeCat[0], v -> {
					activeCat[0] = cat;
					for (int k = 0; k < catBtns.length; k++) styleChip(catBtns[k], k == activeCat[0]);
					rebuildCards[0].run();
				});
				ch.setMinimumHeight(dp(48));
				LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
				clp.rightMargin = dp(6);
				catBtns[c] = ch;
				catRow.addView(ch, clp);
			}
			catScroll.addView(catRow);
			sh.add(catScroll, 10);
			rebuildCards[0].run();
			sh.add(hs, 8);

			browseBtn.setOnClickListener(v -> templatePickerSheet(sel[0], picked -> {
				int pickedCat = Templates.categoryOf(picked);
				if (activeCat[0] != Templates.CAT_ALL && activeCat[0] != pickedCat) {
					activeCat[0] = Templates.CAT_ALL;
					for (int k = 0; k < catBtns.length; k++) styleChip(catBtns[k], k == Templates.CAT_ALL);
				}
				selectTemplate.run(picked);
			}));
		} else {
			LinearLayout lockedBanner = new LinearLayout(act);
			lockedBanner.setGravity(Gravity.CENTER_VERTICAL);
			lockedBanner.setPadding(dp(12), dp(10), dp(12), dp(10));
			lockedBanner.setBackground(rounded((th.accent & 0x00FFFFFF) | 0x1E000000, 14));
			lockedBanner.addView(iconView(templateIconFor(sel[0]), 18, th.accent));
			TextView info = tv(Templates.badgeOf(sel[0]) + "  ·  " + Templates.highlightsOf(sel[0]), 12, th.fg);
			info.setPadding(dp(10), 0, 0, 0);
			info.setSingleLine(true);
			info.setEllipsize(TextUtils.TruncateAt.END);
			lockedBanner.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));
			sh.add(lockedBanner, 10);
		}
		sh.add(advWrap);
		sh.onClose(() -> iconPicked = null);

		sh.buttons("Cancel", "Create", () -> {
			String n = Fs.safeName(name.getText().toString());
			if (n.length() == 0) {
				toast("Enter a name");
				return false;
			}
			File dir = new File(base, n);
			if (dir.exists()) {
				toast("Already exists");
				return false;
			}
			int t = sel[0];
			AndroidProject.Options o = null;
			if (Templates.isAndroid(t)) {
				o = new AndroidProject.Options();
				o.appName = appName.getText().toString().trim();
				o.pkg = pkg.getText().toString().trim();
				if (!AndroidProject.validPackage(o.pkg)) {
					toast("Invalid package name (example: com.example.app)");
					return false;
				}
				o.versionName = vName.getText().toString().trim();
				try {
					o.versionCode = Integer.parseInt(vCode.getText().toString().trim());
				} catch (Exception e) {
					o.versionCode = 0;
				}
				if (o.versionCode < 1) {
					toast("Version code must be a number from 1");
					return false;
				}
				o.compileSdk = compile[0];
				o.minSdk = min[0];
				o.targetSdk = target[0];
				if (o.minSdk > o.targetSdk || o.targetSdk > o.compileSdk) {
					toast("SDK versions must satisfy: minimum <= target <= compile");
					return false;
				}
				o.appClass = appCls.getText().toString().trim();
				if (o.appClass.length() > 0 && !AndroidProject.validClass(o.appClass)) {
					toast("Invalid application class name");
					return false;
				}
				o.icon = iconBitmap;
				o.rounding = round[0];
				AndroidProject.create(dir, o, Templates.androidVariant(t));
			} else {
				Templates.create(t, dir);
			}
			openProject(dir);
			File entry = new File(dir, Templates.entry(t, dir));
			if (entry.exists()) openFile(entry);
			return true;
		}).show();
	}

	private int templateIconFor(int idx) {
		if (idx == 12) return Ic.SPARK;
		if (Templates.isAndroid(idx)) return Ic.CODE;
		int cat = Templates.categoryOf(idx);
		if (cat == Templates.CAT_WEB) return Ic.EXTERNAL;
		if (idx == 5) return Ic.FILE_PLUS;
		return Ic.TERMINAL;
	}

	private void templatePickerSheet(final int current, final IntCb onPick) {
		final Sheet picker = new Sheet(act, th).title("Choose project template", "Pick a pre-built Android, Web, or Console starter");
		final int[] activeCat = {Templates.CAT_ALL};

		HorizontalScrollView catScroll = new HorizontalScrollView(act);
		catScroll.setHorizontalScrollBarEnabled(false);
		LinearLayout catRow = new LinearLayout(act);
		final TextView[] catBtns = new TextView[Templates.CAT_NAMES.length];
		final LinearLayout list = new LinearLayout(act);
		list.setOrientation(LinearLayout.VERTICAL);

		final Runnable fill = () -> {
			list.removeAllViews();
			for (final int idx : Templates.displayOrder()) {
				if (activeCat[0] != Templates.CAT_ALL && Templates.categoryOf(idx) != activeCat[0]) continue;
				boolean on = idx == current;
				LinearLayout card = new LinearLayout(act);
				card.setGravity(Gravity.CENTER_VERTICAL);
				card.setPadding(dp(12), dp(12), dp(12), dp(12));
				GradientDrawable bg = rounded(on ? ((th.accent & 0x00FFFFFF) | 0x24000000) : th.surface, 16);
				bg.setStroke(Math.max(1, dp(1)), on ? th.accent : th.border);
				card.setBackground(bg);

				FrameLayout avatar = new FrameLayout(act);
				avatar.setBackground(rounded((th.accent & 0x00FFFFFF) | 0x22000000, 12));
				avatar.addView(iconView(templateIconFor(idx), 20, th.accent), new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
				card.addView(avatar, new LinearLayout.LayoutParams(dp(42), dp(42)));

				LinearLayout mid = new LinearLayout(act);
				mid.setOrientation(LinearLayout.VERTICAL);
				mid.setPadding(dp(12), 0, dp(8), 0);
				LinearLayout titleRow = new LinearLayout(act);
				titleRow.setGravity(Gravity.CENTER_VERTICAL);
				TextView nameTv = tv(Templates.NAMES[idx], 15, th.fg);
				nameTv.setTypeface(Typeface.DEFAULT_BOLD);
				nameTv.setSingleLine(true);
				nameTv.setEllipsize(TextUtils.TruncateAt.END);
				titleRow.addView(nameTv, new LinearLayout.LayoutParams(0, -2, 1f));

				TextView badge = tv(Templates.badgeOf(idx), 10, th.accent);
				badge.setTypeface(Typeface.DEFAULT_BOLD);
				badge.setPadding(dp(8), dp(2), dp(8), dp(2));
				badge.setBackground(rounded((th.accent & 0x00FFFFFF) | 0x22000000, 8));
				LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
				blp.leftMargin = dp(8);
				titleRow.addView(badge, blp);
				mid.addView(titleRow);

				TextView descTv = tv(idx < Templates.DESC.length ? Templates.DESC[idx] : "", 12, th.muted);
				descTv.setPadding(0, dp(4), 0, 0);
				mid.addView(descTv);

				TextView hiTv = tv(Templates.highlightsOf(idx), 11, (th.fg & 0x00FFFFFF) | 0x99000000);
				hiTv.setPadding(0, dp(3), 0, 0);
				hiTv.setSingleLine(true);
				hiTv.setEllipsize(TextUtils.TruncateAt.END);
				mid.addView(hiTv);

				card.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
				if (on) {
					card.addView(iconView(Ic.CHECK, 18, th.accent));
				}
				card.setOnClickListener(v -> {
					picker.dismiss();
					onPick.run(idx);
				});
				list.addView(card, lpTop(8));
			}
		};

		for (int c = 0; c < Templates.CAT_NAMES.length; c++) {
			final int cat = c;
			TextView ch = chip(Templates.CAT_NAMES[c], c == activeCat[0], v -> {
				activeCat[0] = cat;
				for (int k = 0; k < catBtns.length; k++) styleChip(catBtns[k], k == activeCat[0]);
				fill.run();
			});
			ch.setMinimumHeight(dp(48));
			LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
			clp.rightMargin = dp(6);
			catBtns[c] = ch;
			catRow.addView(ch, clp);
		}
		catScroll.addView(catRow);
		picker.add(catScroll, 4);
		fill.run();
		picker.add(list, 6);
		picker.done("Close").show();
	}

	private LinearLayout.LayoutParams lpTop(int topDp) {
		LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2);
		l.topMargin = dp(topDp);
		return l;
	}

	// ------------------------------------------------------------------ zip via Storage Access Framework

	private void exportZip(final File dir) {
		if (dir == null || !dir.isDirectory()) {
			toast("Nothing to export");
			return;
		}
		final Fs.ZipSummary sum = Fs.zipSummary(dir);
		String zipInfo = "Clean ZIP ready: " + sum.includedFiles + " source files (" + BuildToolsPaths.formatBytes(sum.includedBytes) + ")";
		if (sum.skippedFiles > 0) {
			zipInfo += "\nExcludes " + sum.skippedFiles + " cache/.git/APK files (" + BuildToolsPaths.formatBytes(sum.skippedBytes) + " saved)";
		}
		new Sheet(act, th).title("Export & Publish", dir.getName() + "  ·  Clean source archive or Git remote push")
				.message(zipInfo)
				.action(Ic.ZIP, "Export Clean ZIP (.zip)", "Save clean project archive via Android file picker", false, () -> launchZipSaf(dir))
				.action(Ic.HISTORY, "Push Directly to GitHub / Remote", "Open Version Control to commit & push to GitHub", false, this::openGitSheet)
				.action(Ic.WARN, "Pre-Commit Secret Scan & .gitignore", "Scan for tokens/keys before publishing", false, this::openGitGuard)
				.done("Close").show();
	}

	private void launchZipSaf(File dir) {
		if (dir == null || !dir.isDirectory()) return;
		pendingExport = dir;
		Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
		i.addCategory(Intent.CATEGORY_OPENABLE);
		i.setType("application/zip");
		i.putExtra(Intent.EXTRA_TITLE, dir.getName() + ".zip");
		act.startActivityForResult(i, REQ_EXPORT);
	}

	private void pickZip() {
		Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
		i.addCategory(Intent.CATEGORY_OPENABLE);
		i.setType("*/*");
		i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
		act.startActivityForResult(i, REQ_IMPORT);
	}

	boolean onResult(int req, int res, Intent data) {
		if (GitHubBuild.onResult(act, req, res, data)) return true;
		if (req == REQ_ICON) {
			if (res == Activity.RESULT_OK && data != null && data.getData() != null) {
				Bitmap b = decodeIcon(data.getData());
				if (b == null) toast("Could not read that image");
				else {
					iconBitmap = b;
					if (iconPicked != null) iconPicked.run();
				}
			}
			return true;
		}
		if (req == REQ_TOOL_MANUAL || req == REQ_TOOL_BUNDLE) {
			if (res == Activity.RESULT_OK && data != null && data.getData() != null) {
				final Uri toolUri = data.getData();
				final String targetId = pendingToolImportId;
				pendingToolImportId = null;
				io.execute(() -> {
					try {
						BuildToolsManager mgr = new BuildToolsManager(act);
						try (InputStream is = act.getContentResolver().openInputStream(toolUri)) {
							if (is == null) throw new IllegalStateException("Could not open selected file.");
							if (req == REQ_TOOL_MANUAL) {
								BuildToolComponent comp = BuildToolsManager.find(targetId);
								if (comp == null) throw new IllegalStateException("Unknown component.");
								String sha = mgr.importManual(comp, is);
								main.post(() -> {
									toast("Imported " + comp.name + " (" + sha.substring(0, 8) + "…)");
									openBuildTools();
								});
							} else {
								int n = mgr.importOfflineBundle(is);
								main.post(() -> {
									toast(n > 0 ? "Imported " + n + " tool package(s)" : "No matching tool files found in ZIP");
									openBuildTools();
								});
							}
						}
					} catch (Exception e) {
						ConsoleLog.error("BuildTools", "Import failed: " + e.getMessage());
						main.post(() -> toast("Import failed: " + e.getMessage()));
					}
				});
			}
			return true;
		}
		if (req == REQ_KEYSTORE) {
			if (res == Activity.RESULT_OK && data != null && data.getData() != null) {
				final Uri ksUri = data.getData();
				io.execute(() -> {
					try {
						String name = "release.p12";
						Cursor c = act.getContentResolver().query(ksUri, null, null, null, null);
						if (c != null) {
							if (c.moveToFirst()) {
								int ix = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
								if (ix >= 0) name = c.getString(ix);
							}
							c.close();
						}
						try (InputStream is = act.getContentResolver().openInputStream(ksUri)) {
							if (is == null) throw new IllegalStateException("Could not open selected keystore.");
							File saved = ReleaseConfig.importKeystore(act, name, is);
							ReleaseConfig cfg = ReleaseConfig.load(act);
							cfg.keystorePath = saved.getAbsolutePath();
							cfg.releaseMode = true;
							cfg.save(act);
						}
						main.post(() -> {
							toast("Keystore imported — enter password to unlock");
							if (buildDlg != null && buildDlg.isShowing()) renderBuild();
							openReleaseConfig();
						});
					} catch (Exception e) {
						main.post(() -> toast("Keystore import failed: " + e.getMessage()));
					}
				});
			}
			return true;
		}
		if (req == REQ_ASSET_IMPORT) {
			if (res == Activity.RESULT_OK && data != null && data.getData() != null && project != null) {
				final Uri assetUri = data.getData();
				io.execute(() -> {
					try {
						String name = "asset_image.png";
						Cursor c = act.getContentResolver().query(assetUri, null, null, null, null);
						if (c != null) {
							try {
								if (c.moveToFirst()) {
									int ix = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
									if (ix >= 0) name = c.getString(ix);
								}
							} finally {
								c.close();
							}
						}
						final File imported;
						try (InputStream is = act.getContentResolver().openInputStream(assetUri)) {
							if (is == null) throw new IllegalStateException("Could not open selected asset.");
							imported = AssetBrowserUi.importStream(project, name, is);
						}
						main.post(() -> {
							invalidateCache();
							refreshExplorer();
							toast("Imported asset " + imported.getName());
							openAssetBrowser();
						});
					} catch (Exception e) {
						main.post(() -> toast("Asset import failed: " + e.getMessage()));
					}
				});
			}
			return true;
		}
		if (req != REQ_EXPORT && req != REQ_IMPORT) return false;
		if (res != Activity.RESULT_OK || data == null || data.getData() == null) return true;
		final Uri uri = data.getData();
		if (req == REQ_EXPORT && pendingExport != null) {
			final File target = pendingExport;
			pendingExport = null;
			saveAll(false);
			toast("Exporting " + target.getName() + ".zip…");
			io.execute(() -> {
				try (OutputStream os = act.getContentResolver().openOutputStream(uri)) {
					if (os == null) throw new IllegalStateException("Could not open destination file.");
					Fs.zipProject(target, os);
					main.post(() -> toast("Exported " + target.getName() + ".zip"));
				} catch (Exception e) {
					ConsoleLog.error("ZIP", "Export failed: " + e.getMessage());
					main.post(() -> toast("Export failed: " + e.getMessage()));
				}
			});
		} else if (req == REQ_IMPORT) {
			toast("Importing archive…");
			io.execute(() -> {
				File dir = null;
				try {
					String nm = "imported";
					Cursor c = act.getContentResolver().query(uri, null, null, null, null);
					if (c != null) {
						try {
							if (c.moveToFirst()) {
								int ix = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
								if (ix >= 0) nm = c.getString(ix);
							}
						} finally {
							c.close();
						}
					}
					String low = nm == null ? "" : nm.toLowerCase(Locale.ROOT);
					if (low.endsWith(".zip") || low.endsWith(".poc")) nm = nm.substring(0, nm.length() - 4);
					nm = Fs.safeName(nm);
					if (nm.length() == 0) nm = "imported";
					dir = new File(base, nm);
					int k = 2;
					while (dir.exists()) dir = new File(base, nm + "-" + k++);
					int n;
					try (InputStream is = act.getContentResolver().openInputStream(uri)) {
						if (is == null) throw new IllegalStateException("Could not open selected archive.");
						n = Fs.unzip(is, dir);
					}
					if (n == 0) {
						Fs.delete(dir);
						throw new IllegalStateException("The selected ZIP file contains no files.");
					}
					Fs.flattenSingleRoot(dir);
					final File importedDir = dir;
					final int fileCount = n;
					final String pkgName = AndroidProject.packageOf(importedDir);
					main.post(() -> {
						toast("Imported " + fileCount + " files" + (pkgName == null ? "" : " (" + pkgName + ")"));
						if (screen == 0) showHome();
						else openProject(importedDir);
					});
				} catch (Exception e) {
					if (dir != null && dir.exists()) Fs.delete(dir);
					ConsoleLog.error("ZIP", "Import failed: " + e.getMessage());
					main.post(() -> toast("Import failed: " + e.getMessage()));
				}
			});
		}
		return true;
	}

	// ------------------------------------------------------------------ workspace

	private void openProject(File dir) {
		project = dir;
		docs.clear();
		panes[0] = panes[1] = null;
		active = 0;
		split = false;
		livePreview = false;
		xmlSplit = false;
		dockedExplorer = isWideWorkspace();
		explorerOpen = dockedExplorer;
		expanded.clear();
		invalidateCache();
		waiters.clear();
		prefs.setLast(dir.getName());
		agent = null;
		aiLog.clear();
		String key = dir.getName();
		int activeIdx = 0, activeLine = 1;
		if (prefs.restoreSession) {
			ArrayList<String> open = prefs.openFiles(key);
			int want = prefs.activeIndex(key);
			for (String ent : open) {
				String rel = ent;
				int line = 1;
				int at = ent.indexOf("@@");
				if (at > 0) {
					rel = ent.substring(0, at);
					try {
						line = Integer.parseInt(ent.substring(at + 2));
					} catch (NumberFormatException ignored) {
					}
				}
				File f = new File(dir, rel);
				if (!f.isFile() || f.length() > 2L * 1024 * 1024 || Fs.isBinary(f)) continue;
				Doc d = new Doc(f);
				d.text = Fs.read(f);
				int off = 0, ln = 1;
				while (ln < line && off < d.text.length()) {
					int nl = d.text.indexOf('\n', off);
					if (nl < 0) break;
					off = nl + 1;
					ln++;
				}
				d.selS = d.selE = off;
				d.scrollY = Math.max(0, (int) ((ln - 6) * prefs.fontSize * 1.2f * act.getResources().getDisplayMetrics().scaledDensity));
				docs.add(d);
				if (open.indexOf(ent) == want) {
					activeIdx = docs.size() - 1;
					activeLine = ln;
				}
			}
			if (prefs.splitMode(key) == 1 && docs.size() > 1) split = true;
		}
		showWorkspace();
		refreshProjectSymbols();
		if (!docs.isEmpty()) {
			showDoc(docs.get(Math.min(activeIdx, docs.size() - 1)));
			final int gl = activeLine;
			main.postDelayed(() -> {
				if (screen == 1 && pane() != null && pane().doc != null && pane().ed.getVisibility() == View.VISIBLE) pane().ed.gotoLine(gl);
			}, 120);
		}
	}

	private void refreshProjectSymbols() {
		final File root = project;
		if (root == null) return;
		io.execute(() -> {
			final ArrayList<Complete.Item> syms = Complete.scanProjectSymbols(root);
			main.post(() -> {
				if (destroyed || root != project) return;
				projectSymbols = syms;
				for (Pane p : panes) {
					if (p != null && p.ed != null) p.ed.setProjectSymbols(syms);
				}
			});
		});
	}

	private void saveSession() {
		if (project == null) return;
		ArrayList<String> ents = new ArrayList<String>();
		Pane ap = pane();
		Doc ad = ap != null ? ap.doc : null;
		int ai = 0;
		for (int i = 0; i < docs.size(); i++) {
			Doc d = docs.get(i);
			int line = -1;
			for (Pane p : panes) if (p != null && p.doc == d) line = p.ed.curLine();
			if (line < 0) line = lineAt(d.text, d.selS);
			ents.add(Fs.rel(project, d.file) + "@@" + line);
			if (d == ad) ai = i;
		}
		prefs.saveSession(project.getName(), ents, ai, split ? 1 : 0);
	}

	private void closeProject() {
		saveAll(false);
		saveSession();
		prefs.setLast("");
		xmlSplit = false;
		project = null;
		invalidateCache();
		waiters.clear();
		if (live != null) {
			live.destroy();
			live = null;
		}
		main.removeCallbacks(webSplitReload);
		if (splitPreview != null) {
			splitPreview.destroy();
			splitPreview = null;
		}
		overlays = null;
		docs.clear();
		panes[0] = panes[1] = null;
		explorerOpen = false;
		showHome();
	}

	private void showWorkspace() {
		screen = 1;
		for (Pane p : panes) if (p != null && p.doc != null) p.ed.capture(p.doc);
		LinearLayout root = new LinearLayout(act);
		root.setOrientation(LinearLayout.VERTICAL);
		paintBackdrop(root, th.bg);
		final boolean gradle = GitHubBuild.isGradleProject(project);
		TextView runPill = tv(gradle ? (GitHubBuild.running() ? "Building…" : "Build") : "Run", 12, th.onAccent);
		runPill.setTypeface(Typeface.DEFAULT_BOLD);
		runPill.setGravity(Gravity.CENTER);
		runPill.setMinimumHeight(dp(34));
		runPill.setPadding(dp(12), dp(6), dp(12), dp(6));
		GradientDrawable runGrad = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{th.accent, th.accent2});
		runGrad.setCornerRadius(dp(14));
		runPill.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), runGrad, null));
		runPill.setContentDescription(gradle ? "Build APK" : "Run preview");
		runPill.setOnClickListener(v -> {
			if (gradle) {
				saveAll(false);
				buildSheet();
			} else {
				runPreview();
			}
		});
		LinearLayout.LayoutParams rpl = new LinearLayout.LayoutParams(-2, dp(34));
		rpl.setMargins(dp(4), 0, dp(4), 0);
		runPill.setLayoutParams(rpl);

		ImageView mcpBtn = iconBtn(Ic.PLUG, v -> openMcpHub());
		mcpBtn.setContentDescription("MCP Studio");

		root.addView(topBar(project.getName(), "", iconBtn(Ic.MENU, v -> toggleExplorer()), iconBtn(Ic.SPARK, v -> aiPanel()),
				mcpBtn, iconBtn(Ic.COMMAND, v -> omnibar("")), runPill, iconBtn(Ic.MORE, this::quickMenu)));
		// the menu icon sits first so move the title column after it
		LinearLayout bar0 = (LinearLayout) root.getChildAt(0);
		View titleCol = bar0.getChildAt(0);
		bar0.removeViewAt(0);
		bar0.addView(titleCol, 1);
		titleCol.setOnClickListener(v -> toggleExplorer());
		root.addView(divider());

		tabsScroll = new HorizontalScrollView(act);
		tabsScroll.setBackgroundColor(th.bar);
		tabsScroll.setHorizontalScrollBarEnabled(false);
		tabsRow = new LinearLayout(act);
		tabsRow.setPadding(dp(8), dp(5), dp(8), dp(5));
		tabsScroll.addView(tabsRow);
		root.addView(tabsScroll, new LinearLayout.LayoutParams(-1, -2));

		breadcrumbBar = new HorizontalScrollView(act);
		breadcrumbBar.setBackgroundColor(VTheme.blend(th.bar, th.bg, 0.45f));
		breadcrumbBar.setHorizontalScrollBarEnabled(false);
		breadcrumbRow = new LinearLayout(act);
		breadcrumbRow.setGravity(Gravity.CENTER_VERTICAL);
		breadcrumbRow.setPadding(dp(10), dp(4), dp(10), dp(4));
		breadcrumbBar.addView(breadcrumbRow);
		root.addView(breadcrumbBar, new LinearLayout.LayoutParams(-1, -2));

		inlineFindBar = buildInlineFindBar();
		root.addView(inlineFindBar, new LinearLayout.LayoutParams(-1, -2));

		dockedExplorer = isWideWorkspace();
		FrameLayout body = new FrameLayout(act);
		boolean portrait = act.getResources().getDisplayMetrics().heightPixels > act.getResources().getDisplayMetrics().widthPixels;
		splitWrap = new LinearLayout(act);
		splitWrap.setOrientation(portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
		editorsBox = new LinearLayout(act);
		splitWrap.addView(editorsBox, new LinearLayout.LayoutParams(portrait ? -1 : 0, portrait ? 0 : -1, splitRatio));
		splitPreviewHandle = makeSplitHandle(portrait, () -> applySplitPreviewLayout());
		splitPreviewHandle.setVisibility(View.GONE);
		splitWrap.addView(splitPreviewHandle);
		if (splitPreview != null) splitPreview.destroy();
		splitPreview = new WebSplitPreview(act, th, () -> applySplitPreviewLayout());
		splitWrap.addView(splitPreview.build(), new LinearLayout.LayoutParams(portrait ? -1 : 0, portrait ? 0 : -1, 1f - splitRatio));
		body.addView(splitWrap, new FrameLayout.LayoutParams(-1, -1));
		overlays = new EditorOverlays(act, th, body, new EditorOverlays.Host() {
			@Override
			public void onAccept(Complete.Item item, int prefixLen) {
				Pane cp = pane();
				if (cp != null && cp.doc != null) cp.ed.acceptSuggestion(item, prefixLen);
			}

			@Override
			public void onQuickFix(Diag.Issue issue) {
				Pane cp = pane();
				if (cp != null && cp.doc != null && cp.ed.applyQuickFix(issue)) {
					refreshOverlays(cp);
				}
			}

			@Override
			public void onShowProblems() {
				diagnosticsDialog();
			}

			@Override
			public void onQuickFixMenu(final Diag.Issue issue) {
				final Pane cp = pane();
				Sheet sh = new Sheet(act, th).title(issue.isWarning() ? "Warning Actions" : "Error Actions",
						"Line " + issue.line + " · " + issue.msg);
				if (issue.hasFix()) {
					sh.action(Ic.SPARK, issue.fixLabel, "Apply automatic quick fix on this line", false, () -> {
						if (cp != null && cp.doc != null && cp.ed.applyQuickFix(issue)) {
							refreshOverlays(cp);
						}
					});
				}
				sh.action(Ic.COMMAND, "Fix with AI & MCP", "Ask the coding agent to repair this line", false, () -> {
					String path = (cp != null && cp.doc != null && project != null) ? Fs.rel(project, cp.doc.file) : "current file";
					openAiWithPrompt("Fix this issue in " + path + " at line " + issue.line + ": " + issue.msg, true);
				});
				sh.action(Ic.INFO, "Explain this issue", "Inspect root cause and recommended fix", false, () -> {
					openAiWithPrompt("Briefly explain this error on line " + issue.line + " and how to fix it: " + issue.msg, true);
				});
				sh.action(Ic.WARN, "Show all Problems", "Open project diagnostics panel", false, () -> diagnosticsDialog());
				sh.done("Close").show();
			}
		});
		scrim = new View(act);
		scrim.setBackgroundColor(0x88000000);
		scrim.setVisibility(View.GONE);
		scrim.setOnClickListener(v -> toggleExplorer());
		body.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
		explorerPanel = buildExplorer();
		explorerDivider = null;

		if (dockedExplorer) {
			LinearLayout workspaceRow = new LinearLayout(act);
			workspaceRow.setOrientation(LinearLayout.HORIZONTAL);
			explorerPanel.setVisibility(explorerOpen ? View.VISIBLE : View.GONE);
			workspaceRow.addView(explorerPanel, new LinearLayout.LayoutParams(dp(264), -1));
			explorerDivider = new View(act);
			explorerDivider.setBackgroundColor(th.border);
			explorerDivider.setVisibility(explorerOpen ? View.VISIBLE : View.GONE);
			workspaceRow.addView(explorerDivider, new LinearLayout.LayoutParams(Math.max(1, dp(1)), -1));
			workspaceRow.addView(body, new LinearLayout.LayoutParams(0, -1, 1f));
			root.addView(workspaceRow, new LinearLayout.LayoutParams(-1, 0, 1f));
		} else {
			explorerPanel.setVisibility(explorerOpen ? View.VISIBLE : View.GONE);
			scrim.setVisibility(explorerOpen ? View.VISIBLE : View.GONE);
			body.addView(explorerPanel, new FrameLayout.LayoutParams(Math.min(dp(310), act.getResources().getDisplayMetrics().widthPixels * 85 / 100), -1));
			root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
		}

		// suggestions share one row with the symbol keys (they used to be a second bar that popped in and out
		// and pushed the code up and down)
		suggestRow = new LinearLayout(act);
		suggestRow.setGravity(Gravity.CENTER_VERTICAL);
		suggestRow.setPadding(dp(4), dp(4), 0, dp(4));
		suggestRow.setVisibility(View.GONE);

		keyScroll = new HorizontalScrollView(act);
		keyScroll.setBackgroundColor(th.bar);
		keyScroll.setHorizontalScrollBarEnabled(false);
		keyRow = new LinearLayout(act);
		keyRow.setPadding(dp(4), dp(4), dp(4), dp(4));
		buildKeys();
		LinearLayout barRow = new LinearLayout(act);
		barRow.addView(suggestRow, new LinearLayout.LayoutParams(-2, -2));
		barRow.addView(keyRow, new LinearLayout.LayoutParams(-2, -2));
		keyScroll.addView(barRow);
		updateKeyBar();
		root.addView(keyScroll, new LinearLayout.LayoutParams(-1, -2));

		root.addView(divider());
		root.addView(buildStatusBar());
		setPage(root);
		buildPanes();
		refreshTabs();
		updateStatus();
	}

	private View buildStatusBar() {
		HorizontalScrollView hs = new HorizontalScrollView(act);
		hs.setHorizontalScrollBarEnabled(false);
		hs.setFillViewport(true);
		hs.setBackgroundColor(th.bar);
		LinearLayout sb = new LinearLayout(act);
		sb.setGravity(Gravity.CENTER_VERTICAL);
		sb.setBackgroundColor(th.bar);
		sb.setPadding(dp(4), 0, dp(4), 0);
		stPos = seg("Ln 1, Col 1", v -> {
			Pane p = pane();
			if (p != null && p.doc != null) gotoDialog();
		});
		stLang = seg("", null);
		stIndent = seg("", v -> {
			prefs.tabSize = prefs.tabSize == 2 ? 4 : prefs.tabSize == 4 ? 8 : 2;
			prefs.save();
			updateStatus();
			toast("Indent: " + prefs.tabSize + " spaces");
		});
		stWarn = seg("", v -> diagnosticsDialog());
		Ic wi = new Ic(Ic.WARN, th.warn);
		wi.setBounds(0, 0, dp(13), dp(13));
		stWarn.setCompoundDrawables(wi, null, null, null);
		stWarn.setCompoundDrawablePadding(dp(4));
		stWarn.setTextColor(th.warn);
		stWarn.setVisibility(View.GONE);
		TextView stLog = seg("Log", v -> openConsoleLogcat());
		Ic li = new Ic(Ic.TERMINAL, th.muted);
		li.setBounds(0, 0, dp(12), dp(12));
		stLog.setCompoundDrawables(li, null, null, null);
		stLog.setCompoundDrawablePadding(dp(4));
		stInfo = tv("", 11, th.muted);
		stInfo.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
		stInfo.setSingleLine(true);
		stInfo.setPadding(dp(10), dp(6), dp(8), dp(6));
		TextView stMcp = seg("MCP " + McpManager.enabledCount(act), v -> openMcpHub());
		stMcp.setTextColor(McpManager.enabledCount(act) > 0 ? th.accent2 : th.muted);
		sb.addView(stPos);
		sb.addView(stLang);
		sb.addView(stIndent);
		sb.addView(stWarn);
		sb.addView(stLog);
		sb.addView(stMcp);
		sb.addView(stInfo, new LinearLayout.LayoutParams(0, -2, 1f));
		hs.addView(sb, new ViewGroup.LayoutParams(-2, -2));
		return hs;
	}

	private TextView seg(String t, View.OnClickListener l) {
		TextView s = tv(t, 11, th.muted);
		s.setSingleLine(true);
		s.setGravity(Gravity.CENTER_VERTICAL);
		s.setMinimumHeight(dp(34));
		s.setPadding(dp(9), dp(7), dp(9), dp(7));
		if (l != null) {
			s.setBackground(ripple(0, 6));
			s.setOnClickListener(l);
		}
		return s;
	}

	private void buildPanes() {
		editorsBox.removeAllViews();
		boolean portrait = act.getResources().getDisplayMetrics().heightPixels > act.getResources().getDisplayMetrics().widthPixels;
		editorsBox.setOrientation(portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
		int n = (split || livePreview || xmlSplit) ? 2 : 1;
		for (int i = 0; i < n; i++) {
			if (i == 1) {
				editorsBox.addView(makeSplitHandle(portrait, () -> applyPaneWeights()));
			}
			float weight = (n == 1) ? 1f : (i == 0 ? splitRatio : (1f - splitRatio));
			if (i == 1 && xmlSplit) {
				panes[1] = null;
				xmlHost = new ScrollView(act);
				xmlHost.setFillViewport(true);
				xmlHost.setBackgroundColor(th.bar);
				editorsBox.addView(xmlHost, new LinearLayout.LayoutParams(portrait ? -1 : 0, portrait ? 0 : -1, weight));
				main.post(xmlRender);
				continue;
			}
			if (i == 1 && livePreview) {
				panes[1] = null;
				if (live == null) live = new PreviewView(act, th);
				if (live.getParent() != null) ((ViewGroup) live.getParent()).removeView(live);
				editorsBox.addView(live, new LinearLayout.LayoutParams(portrait ? -1 : 0, portrait ? 0 : -1, weight));
				reloadLive();
				continue;
			}
			final int idx = i;
			final Pane p = new Pane();
			p.ed = new CodeEditor(act);
			p.ed.apply(prefs);
			p.ed.setProjectSymbols(projectSymbols);
			p.ed.setListener(listener(p));
			p.ed.setOnFocusChangeListener((v, f) -> {
				if (f) setActive(idx);
			});
			p.minimap = new CodeMinimapView(act, p.ed, th);
			p.minimap.setVisibility(prefs.showMinimap ? View.VISIBLE : View.GONE);
			p.ed.setOnScrollListener(() -> {
				if (p.minimap != null) p.minimap.invalidate();
			});
			LinearLayout edRow = new LinearLayout(act);
			edRow.setOrientation(LinearLayout.HORIZONTAL);
			edRow.addView(p.ed, new LinearLayout.LayoutParams(0, -1, 1f));
			edRow.addView(p.minimap, new LinearLayout.LayoutParams(dp(24), -1));
			p.frame = new FrameLayout(act);
			p.frame.setBackgroundColor(th.bg);
			p.frame.addView(edRow, new FrameLayout.LayoutParams(-1, -1));
			p.hint = buildWelcome();
			p.frame.addView(p.hint, new FrameLayout.LayoutParams(-1, -1));
			editorsBox.addView(p.frame, new LinearLayout.LayoutParams(portrait ? -1 : 0, portrait ? 0 : -1, weight));
			Doc d = panes[i] != null ? panes[i].doc : (i == 0 && !docs.isEmpty() ? docs.get(0) : null);
			if (i == 1 && d == null && docs.size() > 1) d = docs.get(1);
			panes[i] = p;
			bind(p, d);
		}
		if (n == 1) panes[1] = null;
		if (active >= n || panes[active] == null) active = 0;
		markActive();
	}

	/** Empty-editor screen: the few actions that matter, each with its shortcut. */
	private View buildWelcome() {
		ScrollView sv = new ScrollView(act);
		sv.setFillViewport(true);
		LinearLayout c = new LinearLayout(act);
		c.setOrientation(LinearLayout.VERTICAL);
		c.setGravity(Gravity.CENTER);
		c.setPadding(dp(20), dp(24), dp(20), dp(24));
		FrameLayout emblem = new FrameLayout(act);
		final float embRad = dp(16);
		ImageView logoImg = new ImageView(act);
		logoImg.setImageResource(R.drawable.img_pocket_logo);
		logoImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
		logoImg.setContentDescription("Pocket IDE logo");
		emblem.addView(logoImg, new FrameLayout.LayoutParams(-1, -1));
		if (Build.VERSION.SDK_INT >= 21) {
			emblem.setOutlineProvider(new android.view.ViewOutlineProvider() {
				@Override
				public void getOutline(View view, android.graphics.Outline outline) {
					outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), embRad);
				}
			});
			emblem.setClipToOutline(true);
		}
		c.addView(emblem, new LinearLayout.LayoutParams(dp(64), dp(64)));
		TextView t = tv("Pocket IDE · Open a file", 16, th.muted);
		t.setTypeface(Typeface.DEFAULT_BOLD);
		t.setPadding(0, dp(12), 0, dp(14));
		c.addView(t);
		int cardW = Math.min(dp(340), Math.max(dp(220), act.getResources().getDisplayMetrics().widthPixels - dp(40)));
		String[][] items = {{"Go to file", "Ctrl+P", "0"}, {"Command palette", "Ctrl+Shift+P", "1"}, {"New file", "", "2"}, {"Find in project", "Ctrl+F", "3"},
				{"File explorer", "Ctrl+B", "4"}, {"AI assistant", "", "5"}};
		for (final String[] it : items) {
			LinearLayout r = new LinearLayout(act);
			r.setGravity(Gravity.CENTER_VERTICAL);
			r.setMinimumHeight(dp(48));
			r.setPadding(dp(14), dp(11), dp(14), dp(11));
			r.setBackground(ripple(th.surface, 12));
			TextView a = tv(it[0], 14, th.fg);
			r.addView(a, new LinearLayout.LayoutParams(0, -2, 1f));
			TextView b = tv(it[1], 11, th.muted);
			b.setTypeface(Typeface.MONOSPACE);
			r.addView(b);
			final int which = Integer.parseInt(it[2]);
			r.setOnClickListener(v -> {
				if (which == 0) omnibar("");
				else if (which == 1) omnibar(">");
				else if (which == 2) createIn(project, false);
				else if (which == 3) searchDialog(false);
				else if (which == 5) aiPanel();
				else toggleExplorer();
			});
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cardW, -2);
			lp.bottomMargin = dp(8);
			c.addView(r, lp);
		}
		sv.addView(c, new FrameLayout.LayoutParams(-1, -2));
		return sv;
	}

	private void markActive() {
		for (int i = 0; i < 2; i++) {
			if (panes[i] == null) continue;
			panes[i].frame.setPadding(0, split ? dp(2) : 0, 0, 0);
			panes[i].frame.setBackgroundColor(split && i == active ? th.accent : th.bg);
			panes[i].ed.setBackgroundColor(th.bg);
		}
	}

	private void setActive(int i) {
		if (i == active || panes[i] == null) return;
		active = i;
		markActive();
		refreshTabs();
		updateStatus();
	}

	private Pane pane() {
		return panes[active] != null ? panes[active] : panes[0];
	}

	private void bind(Pane p, Doc d) {
		if (p.doc != null && p.doc != d) p.ed.capture(p.doc);
		p.doc = d;
		if (d == null) {
			p.hint.setVisibility(View.VISIBLE);
			p.ed.setVisibility(View.INVISIBLE);
			if (p.minimap != null) p.minimap.setVisibility(View.GONE);
			return;
		}
		p.hint.setVisibility(View.GONE);
		p.ed.setVisibility(View.VISIBLE);
		p.ed.load(d);
		if (p.minimap != null) {
			p.minimap.setVisibility(prefs.showMinimap ? View.VISIBLE : View.GONE);
			p.minimap.refresh(Lang.forFile(d.name()));
		}
	}

	private CodeEditor.Listener listener(final Pane p) {
		return new CodeEditor.Listener() {
			@Override
			public void onModified() {
				if (p.doc != null && !p.doc.dirty) {
					p.doc.dirty = true;
					refreshTabs();
					updateStatus();
				}
				main.removeCallbacks(autosave);
				main.postDelayed(autosave, Math.max(400, prefs.autoSaveDelayMs));
				scheduleXml();
				if (splitPreview != null && splitPreview.isShowing() && p.doc != null && WebSplitPreview.isWebFile(p.doc.file)) {
					main.removeCallbacks(webSplitReload);
					main.postDelayed(webSplitReload, 380);
				}
				if (p.minimap != null && p.doc != null) p.minimap.refresh(Lang.forFile(p.doc.name()));
				if (pane() == p) refreshOverlays(p);
			}

			@Override
			public void onCaret() {
				if (pane() == p) {
					updateStatus();
					refreshOverlays(p);
					int curLn = p.ed.curLine();
					if (curLn != lastBreadcrumbLine) {
						lastBreadcrumbLine = curLn;
						refreshBreadcrumb();
					}
				}
			}

			@Override
			public void onSuggest(ArrayList<Complete.Item> items, int prefixLen) {
				if (pane() == p) showSuggestions(items, prefixLen);
			}

			@Override
			public void onDiag(ArrayList<Diag.Issue> issues) {
				if (pane() == p) {
					diagCount = issues.size();
					updateStatus();
					refreshOverlays(p);
				}
				if (p.minimap != null) p.minimap.invalidate();
			}

			@Override
			public void onAction(String a) {
				if (a.equals("save")) saveAll(true);
				else if (a.equals("quick")) omnibar("");
				else if (a.equals("palette")) omnibar(">");
				else if (a.equals("find")) openInlineFind();
				else if (a.equals("findproject")) searchDialog(false);
				else if (a.equals("goto")) gotoDialog();
				else if (a.equals("explorer")) toggleExplorer();
				else if (a.equals("closetab")) closeCurrent();
				else if (a.equals("settings")) settingsDialog();
				else if (a.equals("run")) runPreview();
				else if (a.equals("jumpdef")) jumpToDefinitionAtCaret();
				else if (a.equals("rename")) renameSymbolSheet();
				else if (a.equals("ai")) aiPanel();
				else if (a.equals("aiactions")) openAiActions();
				else if (a.equals("refs")) openReferencesAtCaret();
				else if (a.equals("cleanup")) openCodeCleanup();
				else if (a.equals("shortcuts")) openShortcutsOverlay();
				else if (a.startsWith("toast:")) toast(a.substring(6));
			}
		};
	}

	private void refreshOverlays(Pane p) {
		if (overlays == null) return;
		if ((explorerOpen && !dockedExplorer) || p == null || p.doc == null) {
			overlays.hideAll();
			return;
		}
		int[] rect = p.ed.caretRectIn(splitWrap != null && splitWrap.getParent() instanceof View ? (View) splitWrap.getParent() : null);
		Lang docLang = Lang.forFile(p.doc.file.getName());
		Complete.ParamHint hint = prefs.paramHints ? Complete.hintFor(docLang, p.ed.getText(), p.ed.getSelectionStart()) : null;
		overlays.updateHint(hint, rect);
		overlays.updateQuickFix(prefs.quickFixBulb ? p.ed.issueOnCaretLine() : null, rect);
	}

	private void showSuggestions(ArrayList<Complete.Item> items, final int prefixLen) {
		curSug = items;
		curPrefix = prefixLen;
		suggestRow.removeAllViews();
		if (overlays != null) {
			Pane p = pane();
			int[] rect = (prefs.floatingSuggest && !(explorerOpen && !dockedExplorer) && p != null && p.doc != null
					&& splitWrap != null && splitWrap.getParent() instanceof View)
					? p.ed.caretRectIn((View) splitWrap.getParent()) : null;
			overlays.updateAutocomplete(prefs.floatingSuggest ? items : new ArrayList<Complete.Item>(), prefixLen, rect);
		}
		if (items.isEmpty()) {
			updateKeyBar();
			return;
		}
		for (final Complete.Item it : items) {
			String icon = it.kind == Complete.SNIPPET ? "▣ "
					: it.kind == Complete.CLASS ? "◈ "
					: it.kind == Complete.MEMBER ? "• "
					: it.kind == Complete.SYMBOL ? "✦ "
					: it.kind == Complete.KEYWORD ? "◆ "
					: "";
			String txt;
			if (it.kind == Complete.CLASS && it.importFqn.length() > 0 && it.detail.length() > 0) {
				txt = icon + it.label + " · " + shortPkg(it.detail);
			} else if (it.kind == Complete.MEMBER && it.detail.length() > 0) {
				txt = icon + it.label + " · " + it.detail;
			} else {
				txt = icon + it.label;
			}
			int col = (it.kind == Complete.SNIPPET || it.kind == Complete.CLASS || it.kind == Complete.MEMBER) ? th.accent : th.fg;
			TextView t = tv(txt, 14, col);
			if (it.kind == Complete.SNIPPET || it.kind == Complete.CLASS || it.kind == Complete.MEMBER) {
				t.setTypeface(Typeface.DEFAULT_BOLD);
			}
			t.setPadding(dp(12), dp(8), dp(12), dp(8));
			t.setMinHeight(dp(40));
			t.setGravity(Gravity.CENTER_VERTICAL);
			t.setBackground(ripple(it.kind == Complete.MEMBER ? VTheme.blend(th.surface, th.accent, 0.14f) : th.surface, 14));
			t.setOnClickListener(v -> pane().ed.acceptSuggestion(it, curPrefix));
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(6);
			suggestRow.addView(t, lp);
		}
		if (prefs.showKeys) {
			View sep = new View(act);
			sep.setBackgroundColor(th.border);
			LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(1, dp(22));
			sl.leftMargin = dp(2);
			sl.rightMargin = dp(2);
			suggestRow.addView(sep, sl);
		}
		updateKeyBar();
		keyScroll.scrollTo(0, 0);
	}

	/** One bar under the editor: suggestions first (when there are any), then the symbol keys. */
	private void updateKeyBar() {
		if (keyScroll == null || suggestRow == null) return;
		boolean sug = suggestRow.getChildCount() > 0;
		suggestRow.setVisibility(sug ? View.VISIBLE : View.GONE);
		keyRow.setVisibility(prefs.showKeys ? View.VISIBLE : View.GONE);
		keyScroll.setVisibility(prefs.showKeys || sug ? View.VISIBLE : View.GONE);
	}

	private void updateStatus() {
		if (stPos == null) return;
		Pane p = pane();
		if (subView != null) {
			Doc cd = p != null ? p.doc : null;
			subView.setText(cd == null ? "" : Fs.rel(project, cd.file) + (cd.dirty ? "  ●" : ""));
			subView.setVisibility(cd == null ? View.GONE : View.VISIBLE);
		}
		if (p == null || p.doc == null) {
			stPos.setText("");
			stLang.setText("");
			stIndent.setText("");
			stWarn.setVisibility(View.GONE);
			stInfo.setText(project == null ? "" : project.getName());
			return;
		}
		CodeEditor e = p.ed;
		String pos = "Ln " + e.curLine() + ", Col " + e.curCol();
		if (e.cursorCount() > 1) pos += "  (" + e.cursorCount() + " cursors)";
		stPos.setText(pos);
		stLang.setText(e.lang().name);
		stIndent.setText("Spaces: " + prefs.tabSize);
		stWarn.setText(String.valueOf(diagCount));
		stWarn.setVisibility(diagCount > 0 ? View.VISIBLE : View.GONE);
		stInfo.setText(p.doc.dirty ? "● Unsaved" : "Saved");
		stInfo.setTextColor(p.doc.dirty ? th.accent : th.muted);
	}

	// ------------------------------------------------------------------ key row

	private void buildKeys() {
		keyRow.removeAllViews();
		String[] ks = {"{", "}", "[", "]", "(", ")", ";", "<", ">", "\"", "'", "=", "/", ".", ":", ",", "!", "$", "#", "_", "-", "+", "*", "&", "|", "\\", "?", "%", "~", "`", "@", "^"};
		addKey(key("Tab", v -> pane().ed.insert("\t")));
		TextView sugBtn = key("✦", v -> {
			Pane cp = pane();
			if (cp != null && cp.ed != null) cp.ed.triggerSuggestNow();
		});
		sugBtn.setTextColor(th.accent);
		sugBtn.setContentDescription("Trigger autocomplete suggestions");
		addKey(sugBtn);
		addKey(iconKey(Ic.UNDO, v -> pane().ed.undo()));
		addKey(iconKey(Ic.REDO, v -> pane().ed.redo()));
		addKey(iconKey(Ic.SAVE, v -> saveAll(true)));
		TextView mcDown = key("+↓", v -> ed(e -> e.addCursor(1)));
		mcDown.setContentDescription("Add cursor below");
		addKey(mcDown);
		TextView mcUp = key("+↑", v -> ed(e -> e.addCursor(-1)));
		mcUp.setContentDescription("Add cursor above");
		addKey(mcUp);
		TextView mcNext = key("Next", v -> ed(e -> e.selectNextOccurrence()));
		mcNext.setContentDescription("Select next occurrence");
		addKey(mcNext);
		TextView mcClear = key("1×", v -> ed(e -> e.clearCursors()));
		mcClear.setContentDescription("Clear extra cursors");
		addKey(mcClear);
		TextView dupKey = key("Dup", v -> ed(e -> e.duplicateLine()));
		dupKey.setContentDescription("Duplicate line");
		addKey(dupKey);
		TextView cmtKey = key("//", v -> ed(e -> e.toggleComment()));
		cmtKey.setContentDescription("Toggle comment");
		addKey(cmtKey);
		for (final String k : ks) addKey(key(k, v -> pane().ed.insert(k)));
		addKey(repeatKey("←", -1, 0));
		addKey(repeatKey("→", 1, 0));
		addKey(repeatKey("↑", 0, -1));
		addKey(repeatKey("↓", 0, 1));
	}

	private void addKey(View v) {
		LinearLayout.LayoutParams lp = v.getLayoutParams() instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) v.getLayoutParams()
				: new LinearLayout.LayoutParams(-2, -2);
		lp.rightMargin = dp(4);
		keyRow.addView(v, lp);
	}

	private TextView repeatKey(String label, final int dx, final int dy) {
		final TextView k = key(label, null);
		final Runnable[] rep = new Runnable[1];
		rep[0] = () -> {
			pane().ed.moveCaret(dx, dy);
			main.postDelayed(rep[0], 60);
		};
		k.setOnTouchListener((v, ev) -> {
			int a = ev.getActionMasked();
			if (a == MotionEvent.ACTION_DOWN) {
				v.setPressed(true);
				pane().ed.moveCaret(dx, dy);
				main.postDelayed(rep[0], 350);
			} else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
				v.setPressed(false);
				main.removeCallbacks(rep[0]);
			}
			return true;
		});
		return k;
	}

	// ------------------------------------------------------------------ tabs / files

	private void sortPinnedTabs() {
		ArrayList<Doc> pinned = new ArrayList<Doc>();
		ArrayList<Doc> normal = new ArrayList<Doc>();
		for (Doc d : docs) {
			if (d.pinned) pinned.add(d);
			else normal.add(d);
		}
		docs.clear();
		docs.addAll(pinned);
		docs.addAll(normal);
	}

	private void refreshTabs() {
		if (tabsRow == null) return;
		scheduleXml();
		sortPinnedTabs();
		tabsRow.removeAllViews();
		tabCurrent = null;
		tabsScroll.setVisibility(docs.isEmpty() ? View.GONE : View.VISIBLE);
		Pane cp = pane();
		for (final Doc d : docs) {
			boolean cur = cp != null && cp.doc == d;
			boolean other = !cur && panes[0] != null && panes[1] != null && (panes[0].doc == d || panes[1].doc == d);
			LinearLayout outer = new LinearLayout(act);
			outer.setOrientation(LinearLayout.VERTICAL);
			GradientDrawable pillBg = new GradientDrawable();
			pillBg.setColor(cur ? th.surface : VTheme.blend(th.bg, th.bar, 0.55f));
			pillBg.setCornerRadius(dp(9));
			pillBg.setStroke(Math.max(1, dp(1)), cur ? th.accent : th.border);
			outer.setBackground(pillBg);
			LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-2, -2);
			olp.rightMargin = dp(6);
			outer.setLayoutParams(olp);

			LinearLayout t = new LinearLayout(act);
			t.setGravity(Gravity.CENTER_VERTICAL);
			t.setMinimumWidth(dp(84));
			TextView bd = tv((d.pinned ? "📌 " : "") + Fs.badge(d.name()), 10, d.pinned ? th.accent : Fs.kindColor(d.name()));
			bd.setTypeface(Typeface.DEFAULT_BOLD);
			bd.setPadding(dp(10), 0, dp(5), 0);
			t.addView(bd);
			TextView n = tv(d.name(), 12, cur ? th.fg : (other ? th.fg : th.muted));
			if (cur) n.setTypeface(Typeface.DEFAULT_BOLD);
			n.setSingleLine(true);
			n.setPadding(0, dp(7), dp(4), dp(7));
			t.addView(n);
			FrameLayout xbox = new FrameLayout(act);
			if (d.dirty) {
				TextView dot = tv("●", 11, th.accent2);
				dot.setGravity(Gravity.CENTER);
				xbox.addView(dot, new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER));
			} else {
				ImageView x = iconView(Ic.CLOSE, 13, th.muted);
				x.setLayoutParams(new FrameLayout.LayoutParams(dp(13), dp(13), Gravity.CENTER));
				xbox.addView(x);
			}
			xbox.setOnClickListener(v -> closeDoc(d));
			t.addView(xbox, new LinearLayout.LayoutParams(dp(28), dp(28)));
			t.setOnClickListener(v -> showDoc(d));
			t.setOnLongClickListener(v -> {
				tabMenu(d);
				return true;
			});
			outer.addView(t);
			tabsRow.addView(outer);
			if (cur) tabCurrent = outer;
		}
		if (tabCurrent != null) {
			final View tc = tabCurrent;
			tabsScroll.post(() -> {
				int l = tc.getLeft(), r = tc.getRight(), sx = tabsScroll.getScrollX(), w = tabsScroll.getWidth();
				if (l < sx) tabsScroll.smoothScrollTo(l, 0);
				else if (r > sx + w) tabsScroll.smoothScrollTo(r - w, 0);
			});
		}
		refreshBreadcrumb();
	}

	private void tabMenu(final Doc d) {
		String[] items = {d.pinned ? "Unpin tab" : "Pin tab", "Close", "Close others (keep pinned)", "Close all (keep pinned)", "Copy path", "File commit history", "Reload from disk"};
		menuSheet(d.name(), Fs.rel(project, d.file), items, new int[]{Ic.SPARK, Ic.CLOSE, Ic.CLOSE, Ic.CLOSE, Ic.COPY, Ic.HISTORY, Ic.REFRESH}, -1, w -> {
			if (w == 0) {
				d.pinned = !d.pinned;
				refreshTabs();
			} else if (w == 1) closeDoc(d);
			else if (w == 2) closeOthers(d);
			else if (w == 3) closeAll();
			else if (w == 4) copyText("path", Fs.rel(project, d.file));
			else if (w == 5) openFileHistory(d.file);
			else reloadFromDisk(d);
		});
	}

	private void showDoc(Doc d) {
		for (int i = 0; i < 2; i++) {
			if (panes[i] != null && panes[i].doc == d) {
				setActive(i);
				panes[i].ed.requestFocus();
				refreshTabs();
				updateStatus();
				return;
			}
		}
		bind(pane(), d);
		refreshTabs();
		updateStatus();
	}

	private void openFile(File f) {
		if (f.isDirectory()) return;
		if (DataViewerUi.isSqliteFile(f)) {
			DataViewerUi.showSqlite(act, th, f);
			return;
		}
		for (Doc d : docs) {
			if (d.file.equals(f)) {
				showDoc(d);
				if (explorerOpen && !dockedExplorer) toggleExplorer();
				return;
			}
		}
		if (Fs.isBinary(f)) {
			toast("Binary file — can't edit");
			return;
		}
		if (f.length() > 12L * 1024 * 1024) {
			toast("File too large");
			return;
		}
		Doc d = new Doc(f);
		d.text = Fs.read(f);
		docs.add(d);
		prefs.touchRecent(project.getName(), Fs.rel(project, f));
		bind(pane(), d);
		refreshTabs();
		updateStatus();
		if (explorerOpen && !dockedExplorer) toggleExplorer();
		if (pane().ed.getVisibility() == View.VISIBLE) pane().ed.requestFocus();
	}

	private void closeCurrent() {
		Pane p = pane();
		if (p != null && p.doc != null) closeDoc(p.doc);
	}

	private void closeOthers(Doc keep) {
		for (Doc d : new ArrayList<Doc>(docs)) if (d != keep && !d.pinned) closeDoc(d);
		showDoc(keep);
	}

	private void closeAll() {
		for (Doc d : new ArrayList<Doc>(docs)) if (!d.pinned) closeDoc(d);
	}

	private void closeDoc(final Doc d) {
		if (d.dirty) saveDoc(d);
		for (int i = 0; i < 2; i++) {
			if (panes[i] != null && panes[i].doc == d) {
				Doc other = null;
				for (Doc x : docs) if (x != d && (panes[1 - i] == null || panes[1 - i].doc != x)) other = x;
				panes[i].doc = null;
				bind(panes[i], other);
			}
		}
		docs.remove(d);
		refreshTabs();
		updateStatus();
	}

	private void reloadFromDisk(final Doc d) {
		Runnable go = () -> {
			d.text = Fs.read(d.file);
			d.dirty = false;
			d.undo.clear();
			for (Pane p : panes) if (p != null && p.doc == d) p.ed.load(d);
			refreshTabs();
			updateStatus();
		};
		if (d.dirty) confirm("Discard unsaved changes in " + d.name() + "?", "Reload", go);
		else go.run();
	}

	private static String trimTrailingSpaces(String s) {
		if (s == null || s.length() == 0) return "";
		String[] lines = s.split("\n", -1);
		StringBuilder sb = new StringBuilder(s.length());
		for (int i = 0; i < lines.length; i++) {
			String line = lines[i];
			int end = line.length();
			while (end > 0) {
				char c = line.charAt(end - 1);
				if (c == ' ' || c == '\t') end--;
				else break;
			}
			sb.append(line, 0, end);
			if (i < lines.length - 1) sb.append('\n');
		}
		return sb.toString();
	}

	private void saveDoc(Doc d) {
		saveDoc(d, true);
	}

	private void saveDoc(Doc d, boolean allowTrim) {
		for (Pane p : panes) if (p != null && p.doc == d) d.text = p.ed.fullText();
		if (allowTrim && prefs.trimTrailing) {
			String trimmed = trimTrailingSpaces(d.text);
			if (!trimmed.equals(d.text)) {
				d.text = trimmed;
				d.selS = Math.min(d.selS, trimmed.length());
				d.selE = Math.min(d.selE, trimmed.length());
				for (Pane p : panes) if (p != null && p.doc == d) p.ed.load(d);
			}
		}
		if (Fs.write(d.file, d.text)) d.dirty = false;
		else toast("Save failed: " + d.name());
	}

	private void saveAll(boolean msg) {
		saveAll(msg, true);
	}

	private void saveAll(boolean msg, boolean allowTrim) {
		boolean any = false;
		for (Doc d : docs) if (d.dirty) {
			saveDoc(d, allowTrim);
			any = true;
		}
		if (screen == 1) {
			refreshTabs();
			updateStatus();
		}
		if (any) {
			reloadLive();
			refreshProjectSymbols();
		}
		if (msg) toast(any ? "Saved" : "Nothing to save");
	}

	private static String shortPkg(String pkg) {
		int dot = pkg.lastIndexOf('.');
		return dot >= 0 && dot + 1 < pkg.length() ? pkg.substring(dot + 1) : pkg;
	}

	private void reloadLive() {
		if (live == null || !livePreview) return;
		File f = previewTarget();
		if (f != null) live.load(f);
	}

	private File previewTarget() {
		Pane p = panes[0] != null ? panes[0] : null;
		Doc d = p != null ? p.doc : null;
		if (d != null && d.name().toLowerCase(Locale.ROOT).endsWith(".html")) return d.file;
		File idx = new File(project, "index.html");
		return idx.exists() ? idx : null;
	}

	// ------------------------------------------------------------------ explorer

	private static final class Row {
		File f;
		int depth;
	}

	private final class ExpAdapter extends BaseAdapter {
		final ArrayList<Row> rows = new ArrayList<Row>();
		boolean flat;

		@Override
		public int getCount() {
			return rows.size();
		}

		@Override
		public Object getItem(int p) {
			return rows.get(p);
		}

		@Override
		public long getItemId(int p) {
			return p;
		}

		@Override
		public View getView(int p, View cv, ViewGroup parent) {
			LinearLayout v;
			if (cv instanceof LinearLayout) v = (LinearLayout) cv;
			else {
				v = new LinearLayout(act);
				v.setGravity(Gravity.CENTER_VERTICAL);
				v.addView(iconView(Ic.CHEVRON_RIGHT, 14, th.muted));
				TextView bd = tv("", 10, th.fg);
				bd.setTypeface(Typeface.DEFAULT_BOLD);
				bd.setGravity(Gravity.CENTER);
				v.addView(bd, new LinearLayout.LayoutParams(dp(24), -2));
				v.addView(iconView(Ic.FOLDER, 17, th.muted));
				TextView nm = tv("", 14, th.fg);
				nm.setSingleLine(true);
				nm.setEllipsize(TextUtils.TruncateAt.MIDDLE);
				nm.setPadding(dp(6), 0, dp(8), 0);
				v.addView(nm, new LinearLayout.LayoutParams(0, -2, 1f));
			}
			Row r = rows.get(p);
			boolean dir = r.f.isDirectory();
			ImageView chev = (ImageView) v.getChildAt(0);
			TextView bd = (TextView) v.getChildAt(1);
			ImageView fold = (ImageView) v.getChildAt(2);
			TextView nm = (TextView) v.getChildAt(3);
			boolean open = expanded.contains(r.f.getPath());
			chev.setVisibility(dir && !flat ? View.VISIBLE : View.INVISIBLE);
			chev.setImageDrawable(new Ic(open ? Ic.CHEVRON_DOWN : Ic.CHEVRON_RIGHT, th.muted));
			bd.setVisibility(dir ? View.GONE : View.VISIBLE);
			fold.setVisibility(dir ? View.VISIBLE : View.GONE);
			if (dir) fold.setImageDrawable(new Ic(open ? Ic.FOLDER_OPEN : Ic.FOLDER, th.accent));
			else {
				bd.setText(Fs.badge(r.f.getName()));
				bd.setTextColor(Fs.kindColor(r.f.getName()));
			}
			nm.setText(flat ? Fs.rel(project, r.f) : r.f.getName());
			nm.setTextColor(dir ? th.fg : VTheme.blend(th.fg, th.bg, 0.12f));
			Pane cp = pane();
			boolean isCur = !dir && cp != null && cp.doc != null && cp.doc.file.equals(r.f);
			v.setBackgroundColor(isCur ? ((th.accent & 0x00FFFFFF) | 0x26000000) : Color.TRANSPARENT);
			v.setPadding(dp(6 + (flat ? 0 : r.depth * 14)), dp(8), dp(4), dp(8));
			return v;
		}
	}

	private View buildExplorer() {
		LinearLayout c = new LinearLayout(act);
		c.setOrientation(LinearLayout.VERTICAL);
		paintBackdrop(c, th.bar);
		LinearLayout head = new LinearLayout(act);
		head.setGravity(Gravity.CENTER_VERTICAL);
		TextView t = tv("EXPLORER", 11, th.muted);
		t.setTypeface(Typeface.DEFAULT_BOLD);
		t.setLetterSpacing(0.1f);
		t.setPadding(dp(14), dp(8), dp(8), dp(8));
		head.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
		head.addView(iconBtn(Ic.FILE_PLUS, v -> createIn(project, false)));
		head.addView(iconBtn(Ic.FOLDER_PLUS, v -> createIn(project, true)));
		head.addView(iconBtn(Ic.REFRESH, v -> {
			invalidateCache();
			refreshExplorer();
		}));
		c.addView(head);
		explorerFilter = new EditText(act);
		explorerFilter.setHint("Filter files");
		explorerFilter.setHintTextColor(th.muted);
		explorerFilter.setTextColor(th.fg);
		explorerFilter.setTextSize(13);
		explorerFilter.setSingleLine(true);
		explorerFilter.setBackground(rounded(th.bg, 10));
		explorerFilter.setPadding(dp(12), dp(8), dp(12), dp(8));
		explorerFilter.addTextChangedListener(new TextWatcher() {
			public void beforeTextChanged(CharSequence s, int a, int b, int d) {
			}

			public void onTextChanged(CharSequence s, int a, int b, int d) {
				refreshExplorer();
			}

			public void afterTextChanged(Editable e) {
			}
		});
		LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
		flp.setMargins(dp(10), 0, dp(10), dp(6));
		c.addView(explorerFilter, flp);
		explorerList = new ListView(act);
		explorerList.setDivider(null);
		expAdapter = new ExpAdapter();
		explorerList.setAdapter(expAdapter);
		c.addView(explorerList, new LinearLayout.LayoutParams(-1, 0, 1f));
		explorerList.setOnItemClickListener((p, v, pos, id) -> {
			Row r = expAdapter.rows.get(pos);
			if (r.f.isDirectory()) {
				String k = r.f.getPath();
				if (!expanded.remove(k)) expanded.add(k);
				refreshExplorer();
			} else openFile(r.f);
		});
		explorerList.setOnItemLongClickListener((p, v, pos, id) -> {
			fileMenu(expAdapter.rows.get(pos).f);
			return true;
		});
		refreshExplorer();
		return c;
	}

	private void refreshExplorer() {
		if (explorerList == null || expAdapter == null || project == null) return;
		final String q = explorerFilter == null ? "" : explorerFilter.getText().toString().trim();
		if (q.length() > 0) {
			if (fileCache == null) {
				withFiles(() -> refreshExplorer());
				return;
			}
			final int n = fileCache.size();
			final int[] sc = new int[n];
			ArrayList<Integer> idx = new ArrayList<Integer>();
			for (int i = 0; i < n; i++) {
				int s = Fs.fuzzy(q, fileRel.get(i));
				if (s >= 0) {
					sc[i] = s;
					idx.add(i);
				}
			}
			Collections.sort(idx, (a, b) -> sc[b] - sc[a]);
			expAdapter.rows.clear();
			for (int i = 0; i < Math.min(idx.size(), 100); i++) {
				Row r = new Row();
				r.f = fileCache.get(idx.get(i));
				expAdapter.rows.add(r);
			}
			expAdapter.flat = true;
		} else {
			expAdapter.rows.clear();
			addRows(project, 0, expAdapter.rows);
			expAdapter.flat = false;
		}
		expAdapter.notifyDataSetChanged();
	}

	private void addRows(File dir, int depth, ArrayList<Row> out) {
		for (File f : Fs.children(dir)) {
			Row r = new Row();
			r.f = f;
			r.depth = depth;
			out.add(r);
			if (f.isDirectory() && expanded.contains(f.getPath())) addRows(f, depth + 1, out);
		}
	}

	private void toggleExplorer() {
		explorerOpen = !explorerOpen;
		if (explorerPanel != null) explorerPanel.setVisibility(explorerOpen ? View.VISIBLE : View.GONE);
		if (explorerDivider != null) explorerDivider.setVisibility(dockedExplorer && explorerOpen ? View.VISIBLE : View.GONE);
		if (scrim != null) scrim.setVisibility(!dockedExplorer && explorerOpen ? View.VISIBLE : View.GONE);
		if (explorerOpen) {
			if (!dockedExplorer && overlays != null) overlays.hideAll();
			refreshExplorer();
			withFiles(() -> {
			});
		}
	}

	private void fileMenu(final File f) {
		final File parent = f.isDirectory() ? f : f.getParentFile();
		final boolean isJson = DataViewerUi.isJsonFile(f);
		final boolean isSql = DataViewerUi.isSqliteFile(f);
		ArrayList<String> itemList = new ArrayList<String>();
		ArrayList<Integer> iconList = new ArrayList<Integer>();
		itemList.add("New file here"); iconList.add(Ic.FILE_PLUS);
		itemList.add("New folder here"); iconList.add(Ic.FOLDER_PLUS);
		itemList.add("Rename"); iconList.add(Ic.EDIT);
		itemList.add("Move to…"); iconList.add(Ic.FOLDER_OPEN);
		itemList.add("Duplicate"); iconList.add(Ic.COPY);
		itemList.add("Copy path"); iconList.add(Ic.FILE);
		if (!f.isDirectory()) {
			itemList.add("Git history & diff"); iconList.add(Ic.HISTORY);
		}
		if (isJson || isSql) {
			itemList.add(isSql ? "Inspect SQLite tables" : "Inspect JSON tree"); iconList.add(Ic.BOX);
		}
		final int delIdx = itemList.size();
		itemList.add("Delete"); iconList.add(Ic.TRASH);
		int[] icons = new int[iconList.size()];
		for (int i = 0; i < icons.length; i++) icons[i] = iconList.get(i);
		menuSheet(f.getName(), Fs.rel(project, f), itemList.toArray(new String[0]), icons, delIdx, w -> {
			if (w == 0) createIn(parent, false);
			else if (w == 1) createIn(parent, true);
			else if (w == 2) ask("Rename", "name", f.getName(), s -> {
				File t = new File(f.getParentFile(), Fs.safeName(s));
				if (t.exists()) toast("Already exists");
				else if (f.renameTo(t)) fileMoved(f, t);
				else toast("Rename failed");
			});
			else if (w == 3) moveDialog(f);
			else if (w == 4) {
				File t = new File(f.getParentFile(), "copy_" + f.getName());
				int k = 2;
				while (t.exists()) t = new File(f.getParentFile(), "copy" + k++ + "_" + f.getName());
				if (!Fs.copy(f, t)) toast("Copy failed");
				invalidateCache();
				refreshExplorer();
			} else if (w == 5) copyText("path", Fs.rel(project, f));
			else if (w == delIdx) confirm("Delete " + f.getName() + "?", "Delete", () -> {
				fileGone(f);
				Fs.delete(f);
				invalidateCache();
				refreshExplorer();
			});
			else {
				String chosen = itemList.get(w);
				if (chosen.startsWith("Git history")) openFileHistory(f);
				else if (isSql) DataViewerUi.showSqlite(act, th, f);
				else if (isJson) DataViewerUi.showJson(act, th, f, () -> openFile(f));
			}
		});
	}

	private void createIn(final File dir, final boolean folder) {
		if (!folder) {
			FileWizard.show(act, th, project, dir, t -> {
				for (File x = t.getParentFile(); x != null && !x.equals(project) && Fs.isInside(project, x); x = x.getParentFile()) {
					expanded.add(x.getPath());
				}
				expanded.add(dir.getPath());
				invalidateCache();
				refreshExplorer();
				refreshProjectSymbols();
				openFile(t);
			});
			return;
		}
		ask("New folder", "folder", "", s -> {
			File t = new File(dir, Fs.safeName(s));
			if (t.exists()) {
				toast("Already exists");
				return;
			}
			t.mkdirs();
			for (File x = t.getParentFile(); x != null && !x.equals(project) && Fs.isInside(project, x); x = x.getParentFile()) expanded.add(x.getPath());
			expanded.add(dir.getPath());
			invalidateCache();
			refreshExplorer();
		});
	}

	private void moveDialog(final File f) {
		final ArrayList<File> dirs = new ArrayList<File>();
		dirs.add(project);
		Fs.walk(project, dirs, true, 2000);
		ArrayList<String> names = new ArrayList<String>();
		for (int i = dirs.size() - 1; i >= 0; i--) if (Fs.isInside(f, dirs.get(i)) && f.isDirectory() || dirs.get(i).equals(f.getParentFile())) dirs.remove(i);
		for (File d : dirs) names.add(d.equals(project) ? "/ (project root)" : "/" + Fs.rel(project, d));
		dlg("Move " + f.getName() + " to").setItems(names.toArray(new String[0]), (d, w) -> {
			File t = Fs.move(f, dirs.get(w));
			if (t == null) toast("Move failed");
			else fileMoved(f, t);
		}).show();
	}

	private void fileMoved(File from, File to) {
		for (Doc d : docs) {
			if (d.file.equals(from)) d.file = to;
			else if (Fs.isInside(from, d.file) || d.file.getPath().startsWith(from.getPath() + File.separator)) {
				d.file = new File(to, Fs.rel(from, d.file));
			}
		}
		invalidateCache();
		refreshTabs();
		refreshExplorer();
	}

	private void fileGone(File f) {
		for (int i = docs.size() - 1; i >= 0; i--) {
			Doc d = docs.get(i);
			if (d.file.equals(f) || d.file.getPath().startsWith(f.getPath() + File.separator)) {
				d.dirty = false;
				closeDoc(d);
			}
		}
	}

	// ------------------------------------------------------------------ quick menu & editor actions

	private void quickMenu(View anchor) {
		new Sheet(act, th).title(project == null ? "Project" : project.getName(), "Tools and project actions")
				.tile(Ic.SAVE, "Save all", false, () -> saveAll(true))
				.tile(Ic.SEARCH, "Find", false, this::openInlineFind)
				.tile(Ic.WARN, "Problems", false, () -> diagnosticsDialog())
				.tile(Ic.SPLIT, split ? "Close split" : "Split view", split, () -> toggleSplit())
				.tile(Ic.DESKTOP, livePreview ? "Close live" : "Live preview", livePreview, () -> toggleLive())
				.tile(Ic.SPARK, "AI assistant", false, () -> aiPanel())
				.divider()
				.action(Ic.TERMINAL, "Build APK", "On this phone, or in the cloud with GitHub Actions", false, () -> {
					saveAll(false);
					buildSheet();
				})
				.action(Ic.TERMINAL, "HTML / CSS \u2192 APK", "Convert web project into a standalone Android WebView APK", false, this::openWebToApk)
				.action(Ic.HISTORY, "Version control", "Local commits, diffs, branches, and restore", false, this::openGitSheet)
				.action(Ic.HISTORY, "File history & diff", "Commit snapshots & restore for active file", false, () -> {
					Pane p = pane();
					if (p == null || p.doc == null) toast("Open a file first");
					else openFileHistory(p.doc.file);
				})
				.action(Ic.COMMAND, "Code outline", "Jump to classes, functions, fields & XML IDs", false, this::openOutline)
				.action(Ic.SEARCH, "Jump to definition", "Go to symbol or XML ID declaration across project", false, this::jumpToDefinitionAtCaret)
				.action(Ic.SEARCH, "Find all references", "Grouped project-wide symbol references with previews", false, this::openReferencesAtCaret)
				.action(Ic.EDIT, "Rename symbol", "Safely rename symbol across all project files", false, this::renameSymbolSheet)
				.action(Ic.SPARK, "Code cleanup & imports", "Analyze unused imports and dead code with 1-tap cleanup", false, this::openCodeCleanup)
				.action(Ic.COMMAND, "Format document", "Smart indentation for Java, Kotlin, XML & JSON", false, this::formatDocument)
				.action(Ic.SPARK, "AI Studio & Helpers", "Inline actions, task planner, regex tester & snippet creator", false, this::openAiActions)
				.action(Ic.PLUG, "MCP Studio (" + McpManager.enabledCount(act) + " active)", "Add HTTP/SSE links, mcpServers JSON, sync & run MCP tools", false, this::openMcpHub)
				.action(Ic.PLAY, "Run Console (Java/Kotlin/JS)", "Instant on-device compile/runtime, stdin & stdout history", false, this::runConsoleActive)
				.action(Ic.PLAY, "Unit Test Runner (@Test)", "Run Java & Kotlin unit tests on device with live report", false, this::openUnitTestRunner)
				.action(Ic.DESKTOP, "Compose UI Preview", "Interactive @Composable preview & property inspector", false, this::openComposePreview)
				.action(Ic.DESKTOP, (splitPreview != null && splitPreview.isShowing()) ? "Close split web preview" : "Split web preview", "Side-by-side auto-reloading HTML/CSS/JS preview & Inspect", false, this::toggleSplitPreview)
				.action(Ic.SPLIT, "Diff & Compare Files", "Split-pane comparison across files, saved disk & Git HEAD", false, this::openDiffViewer)
				.action(Ic.GRID, "Strings & Translations", "Multi-language values/strings.xml matrix & missing key finder", false, this::openStringsEditor)
				.action(Ic.GRID, "Asset & Drawable Browser", "Preview drawables/SVGs, create Vector XML & import images", false, this::openAssetBrowser)
				.action(Ic.BOX, "JSON & SQLite Viewer", "Inspect JSON key trees and SQLite tables/rows", false, this::openDataViewer)
				.action(Ic.TRASH, "Build Cache & Storage Cleaner", "Free device space from build & DEX caches safely", false, this::openStorageCleaner)
				.action(Ic.CODE, "Custom snippets", "Create & manage personal autocomplete snippets", false, this::openSnippetsManager)
				.action(Ic.SEARCH, "TODO & FIXME tracker", "Scan and jump to task comments across the project", false, this::openTodoTracker)
				.action(Ic.SPARK, "App Icon & Splash Studio", "Generate adaptive XML icons, PNG mipmaps & splash", false, this::openAppIconStudio)
				.action(Ic.EDIT, "Manifest & Permissions", "Visual AndroidManifest.xml & permissions editor", false, this::openManifestEditor)
				.action(Ic.GRID, "Material 3 Theme Studio", "Live palette preview, WCAG contrast & XML/Compose export", false, this::openThemeStudio)
				.action(Ic.EXTERNAL, "REST API Tester", "Send HTTP requests & copy Kotlin code", false, this::openApiTester)
				.action(Ic.BOX, "APK Inspector", "Analyze APK size, DEX files, ABIs, resources & entries", false, this::openApkInspector)
				.action(Ic.HISTORY, "Build Performance Profiler", "Step timing breakdown, bottleneck hints & build history", false, this::openBuildProfiler)
				.action(Ic.WARN, "Git Safety & .gitignore", "Pre-commit secret scan & 1-tap ignore templates", false, this::openGitGuard)
				.action(Ic.COMMAND, "Keyboard Shortcuts", "Hardware keyboard shortcut overlay & 1-tap actions", false, this::openShortcutsOverlay)
				.action(Ic.COMMAND, "Console & Logcat", "Live logcat, crash decoder & jump-to-line", false, this::openConsoleLogcat)
				.action(Ic.DESKTOP, "Design layout", "Drag-and-drop editor for the open .xml layout", false, () -> openDesigner())
				.action(Ic.BOX, "Dependencies", "Inspect libraries, add presets & search Maven", false, () -> libraryPicker())
				.action(Ic.BOX, "Release signing & R8", "Keystore generator, SHA-256 fingerprints & R8 shrinking", false, this::openReleaseConfig)
				.action(Ic.BOX, "Build Tools Manager", "Kotlin compiler, Compose plugin, libraries & imports", false, this::openBuildTools)
				.action(Ic.ZIP, "Import ZIP project", "Open a .zip or .poc project archive", false, this::pickZip)
				.action(Ic.ZIP, "Export ZIP / Push to GitHub", "Clean source ZIP export or direct GitHub push", false, () -> exportZip(project))
				.action(Ic.GEAR, "Settings", "Theme, font and editor options", false, () -> settingsDialog())
				.divider()
				.action(Ic.CLOSE, "Close project", "Back to the home screen", true, () -> closeProject())
				.show();
	}

	private void openOutline() {
		Pane p = pane();
		if (p == null || p.doc == null) {
			toast("Open a file first");
			return;
		}
		String text = p.ed.getText().toString();
		Lang lang = Lang.forFile(p.doc.file.getName());
		OutlineSheetUi.show(act, th, p.doc.file.getName(), text, lang, line -> {
			Pane cur = pane();
			if (cur != null && cur.doc != null) cur.ed.gotoLine(line);
		});
	}

	private void formatDocument() {
		Pane p = pane();
		if (p == null || p.doc == null) {
			toast("Open a file first");
			return;
		}
		Lang lang = Lang.forFile(p.doc.file.getName());
		if (lang == Lang.JSON) {
			formatJson();
			return;
		}
		if (!CodeFormatter.supports(lang)) {
			toast("Smart formatter supports Java, Kotlin, XML, HTML & JSON");
			return;
		}
		String raw = p.ed.getText().toString();
		String out = CodeFormatter.format(raw, lang, prefs.tabSize);
		if (out.equals(raw)) {
			toast("Already formatted");
		} else {
			p.ed.unfoldAll();
			replaceDoc(out, "Formatted " + lang.name);
		}
	}

	private void openReleaseConfig() {
		ReleaseSheetUi.show(act, th, new ReleaseSheetUi.Host() {
			@Override
			public void pickKeystore() {
				Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
				i.addCategory(Intent.CATEGORY_OPENABLE);
				i.setType("*/*");
				act.startActivityForResult(i, REQ_KEYSTORE);
			}

			@Override
			public void onUpdated() {
				if (buildDlg != null && buildDlg.isShowing()) renderBuild();
			}
		});
	}

	private void toggleSplit() {
		livePreview = false;
		xmlSplit = false;
		split = !split;
		buildPanes();
		refreshTabs();
		updateStatus();
	}

	private void toggleLive() {
		split = false;
		xmlSplit = false;
		livePreview = !livePreview;
		if (!livePreview && live != null) {
			live.destroy();
			live = null;
		}
		saveAll(false);
		buildPanes();
		refreshTabs();
		updateStatus();
	}

	private void applySplitPreviewLayout() {
		if (splitWrap == null || editorsBox == null) return;
		boolean portrait = act.getResources().getDisplayMetrics().heightPixels > act.getResources().getDisplayMetrics().widthPixels;
		splitWrap.setOrientation(portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
		boolean on = splitPreview != null && splitPreview.isShowing();
		if (splitPreviewHandle != null) splitPreviewHandle.setVisibility(on ? View.VISIBLE : View.GONE);
		editorsBox.setLayoutParams(new LinearLayout.LayoutParams(portrait ? -1 : 0, portrait ? 0 : -1, on ? splitRatio : 1f));
		if (splitPreview != null) {
			splitPreview.build().setLayoutParams(new LinearLayout.LayoutParams(portrait ? -1 : 0, portrait ? 0 : -1, 1f - splitRatio));
		}
	}

	private void applyPaneWeights() {
		if (editorsBox == null || editorsBox.getChildCount() < 3) return;
		boolean portrait = act.getResources().getDisplayMetrics().heightPixels > act.getResources().getDisplayMetrics().widthPixels;
		View first = editorsBox.getChildAt(0);
		View second = editorsBox.getChildAt(2);
		first.setLayoutParams(new LinearLayout.LayoutParams(portrait ? -1 : 0, portrait ? 0 : -1, splitRatio));
		second.setLayoutParams(new LinearLayout.LayoutParams(portrait ? -1 : 0, portrait ? 0 : -1, 1f - splitRatio));
	}

	private void toggleSplitPreview() {
		if (splitPreview == null || project == null) return;
		if (splitPreview.isShowing()) {
			splitPreview.hide();
			applySplitPreviewLayout();
			return;
		}
		Pane p = pane();
		File target = WebSplitPreview.resolveHtmlTarget(project, p != null && p.doc != null ? p.doc.file : null);
		if (target == null) {
			toast("Open an .html file or add index.html to preview");
			return;
		}
		if (livePreview || xmlSplit) {
			livePreview = false;
			xmlSplit = false;
			if (live != null) {
				live.destroy();
				live = null;
			}
			xmlHost = null;
			buildPanes();
		}
		saveAll(false);
		splitPreview.show(target);
		applySplitPreviewLayout();
	}

	private void openSnippetsManager() {
		Pane p = pane();
		String langId = (p != null && p.doc != null && p.doc.file != null) ? Lang.forFile(p.doc.file.getName()).id : "all";
		SnippetStore.openManager(act, th, langId, () -> toast("Snippets updated"));
	}

	private void openAiActions() {
		if (project == null) return;
		Pane p = pane();
		String fileName = (p != null && p.doc != null && p.doc.file != null) ? p.doc.file.getName() : "";
		String langId = (p != null && p.doc != null && p.doc.file != null) ? Lang.forFile(p.doc.file.getName()).id : "code";
		String snippet = "";
		boolean hasSel = false;
		if (p != null && p.doc != null) {
			int s = Math.max(0, p.ed.getSelectionStart());
			int e = Math.max(0, p.ed.getSelectionEnd());
			CharSequence txt = p.ed.getText();
			if (e > s && e <= txt.length()) {
				snippet = txt.subSequence(s, e).toString();
				hasSel = true;
			} else {
				snippet = txt.toString();
			}
		}
		AiActionsUi.show(act, th, project, fileName, langId, snippet, hasSel, new AiActionsUi.Host() {
			@Override
			public void sendToAi(String prompt, boolean autoSend) {
				openAiWithPrompt(prompt, autoSend);
			}

			@Override
			public void openSnippetsManager(String id) {
				SnippetStore.openManager(act, th, id, () -> toast("Snippets updated"));
			}
		});
	}

	private void openAppIconStudio() {
		if (project == null) return;
		AppIconStudioUi.show(act, th, project, () -> {
			invalidateCache();
			refreshExplorer();
		});
	}

	private void openManifestEditor() {
		if (project == null) return;
		ManifestEditorUi.show(act, th, project, () -> {
			File mf = ManifestEditorUi.findManifest(project);
			if (mf != null) reloadDocsFromDisk(new ArrayList<File>(Collections.singletonList(mf)));
		});
	}

	private void openThemeStudio() {
		if (project == null) return;
		ThemeStudioUi.show(act, th, project, () -> {
			invalidateCache();
			refreshExplorer();
		});
	}

	private void openApiTester() {
		ApiTesterUi.show(act, th);
	}

	private void openApkInspector() {
		if (project == null) return;
		ApkInspectorUi.show(act, th, project);
	}

	private void openTodoTracker() {
		if (project == null) return;
		TodoTrackerUi.show(act, th, project, io, (file, line1) -> {
			openFile(file);
			Pane cur = pane();
			if (cur != null && cur.doc != null) cur.ed.gotoLine(line1);
		});
	}

	private void openGitGuard() {
		if (project == null) return;
		GitGuardUi.show(act, th, project, io, this::openGitSheet);
	}

	private void runConsoleActive() {
		if (project == null) return;
		Pane p = pane();
		if (p == null || p.doc == null || !ConsoleRunner.isRunnableConsoleFile(p.doc.file)) {
			toast("Open a .java, .kt, or .js file to run");
			return;
		}
		saveAll(false);
		ConsoleRunner.runInSheet(act, th, project, p.doc.file, this::openBuildTools);
	}

	private void openComposePreview() {
		if (project == null) return;
		Pane p = pane();
		if (p == null || p.doc == null || !p.doc.name().toLowerCase(Locale.ROOT).endsWith(".kt")) {
			toast("Open a Kotlin (.kt) file with @Composable functions");
			return;
		}
		final Pane targetPane = p;
		ComposePreviewUi.show(act, th, targetPane.doc.name(), targetPane.ed.getText().toString(), updatedKt -> {
			targetPane.ed.setText(updatedKt);
			saveAll(false);
		});
	}

	private void openStringsEditor() {
		if (project == null) return;
		StringsEditorUi.show(act, th, project, () -> {
			invalidateCache();
			refreshExplorer();
		});
	}

	private void openDiffViewer() {
		if (project == null) return;
		final Pane p = pane();
		File activeF = p != null && p.doc != null ? p.doc.file : null;
		String activeTxt = p != null && p.ed != null ? p.ed.getText().toString() : "";
		DiffViewerUi.show(act, th, project, activeF, activeTxt, newText -> {
			if (p != null && p.ed != null) {
				p.ed.setText(newText);
				saveAll(false);
			}
		});
	}

	private void openUnitTestRunner() {
		if (project == null) return;
		saveAll(false);
		Pane p = pane();
		UnitTestRunnerUi.show(act, th, project, p != null && p.doc != null ? p.doc.file : null);
	}

	private void openBuildProfiler() {
		GitHubBuild.State st = GitHubBuild.snapshot();
		BuildProfilerUi.show(act, th, st.tasks, st.phase == GitHubBuild.DONE,
				project != null ? project.getName() : "Build");
	}

	private boolean isWideWorkspace() {
		android.util.DisplayMetrics dm = act.getResources().getDisplayMetrics();
		float widthDp = dm.widthPixels / Math.max(1f, dm.density);
		return widthDp >= 720f || (dm.widthPixels > dm.heightPixels && widthDp >= 600f);
	}

	private View makeSplitHandle(final boolean portrait, final Runnable onApply) {
		final FrameLayout handle = new FrameLayout(act);
		handle.setBackgroundColor(th.bar);
		View pill = new View(act);
		pill.setBackground(rounded(th.muted, 4));
		handle.addView(pill, new FrameLayout.LayoutParams(portrait ? dp(36) : dp(3), portrait ? dp(3) : dp(36), Gravity.CENTER));
		handle.setLayoutParams(new LinearLayout.LayoutParams(portrait ? -1 : dp(10), portrait ? dp(10) : -1));
		final long[] lastTap = {0};
		handle.setOnTouchListener((v, ev) -> {
			View parent = (View) handle.getParent();
			if (parent == null) return false;
			int span = portrait ? parent.getHeight() : parent.getWidth();
			if (span <= 0) return false;
			switch (ev.getActionMasked()) {
				case MotionEvent.ACTION_DOWN:
					long now = System.currentTimeMillis();
					if (now - lastTap[0] < 280) {
						splitRatio = 0.5f;
						onApply.run();
					}
					lastTap[0] = now;
					return true;
				case MotionEvent.ACTION_MOVE:
					int[] loc = new int[2];
					parent.getLocationOnScreen(loc);
					float pos = portrait ? (ev.getRawY() - loc[1]) : (ev.getRawX() - loc[0]);
					splitRatio = Math.max(0.2f, Math.min(0.8f, pos / span));
					onApply.run();
					return true;
				default:
					return false;
			}
		});
		return handle;
	}

	private void refreshBreadcrumb() {
		if (breadcrumbBar == null || breadcrumbRow == null) return;
		breadcrumbRow.removeAllViews();
		Pane cp = pane();
		if (project == null || cp == null || cp.doc == null || cp.doc.file == null) {
			breadcrumbBar.setVisibility(View.GONE);
			return;
		}
		breadcrumbBar.setVisibility(View.VISIBLE);
		String rel = Fs.rel(project, cp.doc.file);
		String[] parts = rel.split("/");
		TextView rootChip = tv(project.getName(), 12, th.accent);
		rootChip.setTypeface(Typeface.DEFAULT_BOLD);
		rootChip.setPadding(dp(6), dp(4), dp(6), dp(4));
		rootChip.setOnClickListener(v -> {
			if (!explorerOpen) toggleExplorer();
		});
		breadcrumbRow.addView(rootChip);

		File walk = project;
		for (int i = 0; i < parts.length; i++) {
			String segName = parts[i];
			if (segName.isEmpty()) continue;
			TextView sep = tv(" › ", 12, th.muted);
			breadcrumbRow.addView(sep);
			walk = new File(walk, segName);
			final File target = walk;
			final boolean isLast = (i == parts.length - 1);
			TextView segTv = tv(segName, 12, isLast ? th.fg : th.muted);
			if (isLast) segTv.setTypeface(Typeface.DEFAULT_BOLD);
			segTv.setPadding(dp(5), dp(4), dp(5), dp(4));
			segTv.setOnClickListener(v -> {
				if (isLast) {
					openOutline();
				} else {
					for (File cur = target; cur != null && !cur.equals(project) && Fs.isInside(project, cur); cur = cur.getParentFile()) {
						expanded.add(cur.getPath());
					}
					if (!explorerOpen) toggleExplorer();
					else refreshExplorer();
				}
			});
			breadcrumbRow.addView(segTv);
		}
		String enclosing = enclosingSymbolLabel(cp.ed.getText().toString(), Lang.forFile(cp.doc.name()), cp.ed.curLine());
		if (!enclosing.isEmpty()) {
			breadcrumbRow.addView(tv(" › ", 12, th.muted));
			TextView symTv = tv("◈ " + enclosing, 12, th.accent);
			symTv.setTypeface(Typeface.DEFAULT_BOLD);
			symTv.setPadding(dp(8), dp(4), dp(8), dp(4));
			symTv.setBackground(rounded((th.accent & 0x00FFFFFF) | 0x1E000000, 8));
			symTv.setOnClickListener(v -> openOutline());
			breadcrumbRow.addView(symTv);
		}
		breadcrumbBar.post(() -> breadcrumbBar.fullScroll(View.FOCUS_RIGHT));
	}

	private String enclosingSymbolLabel(String text, Lang lang, int curLine1) {
		if (text == null || text.isEmpty()) return "";
		List<CodeOutline.Symbol> syms = CodeOutline.extract(text, lang);
		String typeName = "";
		String memberName = "";
		for (CodeOutline.Symbol s : syms) {
			if (s.line > curLine1) break;
			if (s.kind == CodeOutline.KIND_TYPE) {
				typeName = s.name;
				memberName = "";
			} else if (s.kind == CodeOutline.KIND_FUNC) {
				memberName = s.name;
			}
		}
		if (!typeName.isEmpty() && !memberName.isEmpty()) return typeName + " · " + memberName;
		return !memberName.isEmpty() ? memberName : typeName;
	}

	private LinearLayout buildInlineFindBar() {
		LinearLayout bar = new LinearLayout(act);
		bar.setOrientation(LinearLayout.HORIZONTAL);
		bar.setGravity(Gravity.CENTER_VERTICAL);
		bar.setBackgroundColor(th.bar);
		bar.setPadding(dp(8), dp(4), dp(4), dp(4));
		bar.setVisibility(View.GONE);

		inlineFindInput = new EditText(act);
		inlineFindInput.setHint("Find in file…");
		inlineFindInput.setHintTextColor(th.muted);
		inlineFindInput.setTextColor(th.fg);
		inlineFindInput.setTextSize(13);
		inlineFindInput.setSingleLine(true);
		inlineFindInput.setBackground(rounded(th.bg, 10));
		inlineFindInput.setPadding(dp(10), dp(7), dp(10), dp(7));
		inlineFindInput.addTextChangedListener(new TextWatcher() {
			public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
			public void onTextChanged(CharSequence s, int a, int b, int c) { applyInlineFind(s.toString()); }
			public void afterTextChanged(Editable s) {}
		});
		bar.addView(inlineFindInput, new LinearLayout.LayoutParams(0, -2, 1f));

		inlineFindCount = tv("0/0", 11, th.muted);
		inlineFindCount.setTypeface(Typeface.MONOSPACE);
		inlineFindCount.setPadding(dp(8), 0, dp(4), 0);
		bar.addView(inlineFindCount);

		TextView prevBtn = iconTextBtn("▲", v -> stepInlineFind(-1));
		TextView nextBtn = iconTextBtn("▼", v -> stepInlineFind(1));
		TextView projBtn = iconTextBtn("All", v -> { closeInlineFind(); searchDialog(false); });
		ImageView closeBtn = iconBtn(Ic.CLOSE, v -> closeInlineFind());
		bar.addView(prevBtn);
		bar.addView(nextBtn);
		bar.addView(projBtn);
		bar.addView(closeBtn);
		return bar;
	}

	private TextView iconTextBtn(String label, View.OnClickListener l) {
		TextView tv = tv(label, 12, th.fg);
		tv.setTypeface(Typeface.DEFAULT_BOLD);
		tv.setGravity(Gravity.CENTER);
		tv.setMinimumWidth(dp(40));
		tv.setMinimumHeight(dp(48));
		tv.setPadding(dp(8), dp(6), dp(8), dp(6));
		tv.setBackground(ripple(0, 8));
		tv.setOnClickListener(l);
		return tv;
	}

	private void openInlineFind() {
		Pane p = pane();
		if (p == null || p.doc == null) {
			searchDialog(false);
			return;
		}
		if (inlineFindBar != null) {
			inlineFindBar.setVisibility(View.VISIBLE);
			String sel = p.ed.wordAtCaret();
			if (inlineFindInput.getText().length() == 0 && !sel.isEmpty()) {
				inlineFindInput.setText(sel);
				inlineFindInput.setSelection(sel.length());
			} else {
				applyInlineFind(inlineFindInput.getText().toString());
			}
			inlineFindInput.requestFocus();
		}
	}

	private void closeInlineFind() {
		if (inlineFindBar != null) inlineFindBar.setVisibility(View.GONE);
		Pane p = pane();
		if (p != null && p.ed != null) p.ed.clearSearchHighlight();
	}

	private void applyInlineFind(String q) {
		Pane p = pane();
		if (p == null || p.ed == null) return;
		p.ed.setSearchHighlight(q, false, false, false);
		updateInlineFindCounter(p.ed);
	}

	private void stepInlineFind(int delta) {
		Pane p = pane();
		if (p == null || p.ed == null) return;
		p.ed.jumpSearchMatch(delta);
		updateInlineFindCounter(p.ed);
	}

	private void updateInlineFindCounter(CodeEditor ed) {
		if (inlineFindCount == null || ed == null) return;
		int tot = ed.searchMatchCount();
		int idx = ed.searchCurrentIndex();
		inlineFindCount.setText(tot == 0 ? "0/0" : idx + "/" + tot);
		inlineFindCount.setTextColor(tot > 0 ? th.accent : th.muted);
	}

	private void openReferencesAtCaret() {
		if (project == null) return;
		Pane p = pane();
		if (p == null || p.ed == null) {
			toast("Open a file first");
			return;
		}
		String sym = p.ed.wordAtCaret();
		if (sym.length() == 0) {
			toast("Place cursor on an identifier first");
			return;
		}
		HashMap<File, String> openMap = new HashMap<File, String>();
		for (Doc d : docs) {
			if (d.dirty) openMap.put(d.file, d.text);
		}
		ReferencesSheetUi.show(act, th, project, sym, openMap, io, (file, line1) -> {
			openFile(file);
			main.postDelayed(() -> {
				Pane cur = pane();
				if (cur != null && cur.ed != null) cur.ed.gotoLine(line1);
			}, 120);
		});
	}

	private void openCodeCleanup() {
		Pane p = pane();
		if (p == null || p.doc == null) {
			toast("Open a Java or Kotlin file first");
			return;
		}
		String raw = p.ed.getText().toString();
		Lang lang = Lang.forFile(p.doc.file.getName());
		CodeCleanup.show(act, th, p.doc.file, raw, lang, () -> {
			String cleaned = CodeCleanup.removeUnusedImports(raw, lang);
			if (!cleaned.equals(raw)) {
				p.ed.unfoldAll();
				replaceDoc(cleaned, "Removed unused imports");
			}
		}, line1 -> {
			Pane cur = pane();
			if (cur != null && cur.doc != null) cur.ed.gotoLine(line1);
		});
	}

	private void openFileHistory(File file) {
		if (project == null || file == null) return;
		FileHistoryUi.show(act, th, project, file, () -> {
			ArrayList<File> one = new ArrayList<File>();
			one.add(file);
			reloadDocsFromDisk(one);
		});
	}

	private void openAssetBrowser() {
		if (project == null) return;
		AssetBrowserUi.show(act, th, project, io, this::importAssetDocument, this::openFile);
	}

	private void importAssetDocument() {
		Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
		i.addCategory(Intent.CATEGORY_OPENABLE);
		i.setType("*/*");
		i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "image/svg+xml", "text/xml"});
		act.startActivityForResult(i, REQ_ASSET_IMPORT);
	}

	private void openStorageCleaner() {
		StorageCleanerUi.show(act, th, project, io, () -> {
			invalidateCache();
			refreshExplorer();
		});
	}

	private void openDataViewer() {
		if (project == null) return;
		Pane p = pane();
		if (p != null && p.doc != null && DataViewerUi.isJsonFile(p.doc.file)) {
			saveAll(false);
			DataViewerUi.showJson(act, th, p.doc.file, null);
			return;
		}
		DataViewerUi.showProjectPicker(act, th, project, this::openFile);
	}

	private void openShortcutsOverlay() {
		ShortcutHelpUi.show(act, th, action -> {
			if (action.equals("omnibar_files")) omnibar("");
			else if (action.equals("omnibar_cmd")) omnibar(">");
			else if (action.equals("find_inline")) openInlineFind();
			else if (action.equals("find_project")) searchDialog(false);
			else if (action.equals("comment")) ed(e -> e.toggleComment());
			else if (action.equals("dup")) ed(e -> e.duplicateLine());
			else listener(pane()).onAction(action);
		});
	}

	private void toggleXml() {
		Pane p = pane();
		if (!xmlSplit && (p == null || p.doc == null || !XmlPreview.isXml(p.doc.name()))) {
			toast("Open an .xml layout first");
			return;
		}
		split = false;
		livePreview = false;
		xmlSplit = !xmlSplit;
		if (!xmlSplit) xmlHost = null;
		saveAll(false);
		buildPanes();
		refreshTabs();
		updateStatus();
	}

	private void scheduleXml() {
		if (!xmlSplit) return;
		main.removeCallbacks(xmlRender);
		main.postDelayed(xmlRender, 400);
	}

	/** Re-renders the Android layout shown in the right pane from the left editor's current text. */
	private void renderXml() {
		if (!xmlSplit || xmlHost == null || panes[0] == null) return;
		xmlHost.removeAllViews();
		Doc d = panes[0].doc;
		if (d == null || !XmlPreview.isXml(d.name())) {
			TextView n = tv("Open an .xml layout in the left editor", 13, th.muted);
			n.setPadding(dp(16), dp(16), dp(16), dp(16));
			xmlHost.addView(n);
			return;
		}
		try {
			View v = XmlPreview.render(act, panes[0].ed.fullText(), d.file);
			FrameLayout frame = new FrameLayout(act);
			frame.setBackgroundColor(Color.WHITE);
			frame.addView(v);
			if (designAvailable(panes[0].ed.fullText(), d.file)) {
				TextView db = textBtn("Design", true, vv -> openDesigner());
				FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
				dlp.setMargins(0, dp(6), dp(6), 0);
				frame.addView(db, dlp);
			}
			xmlHost.addView(frame, new FrameLayout.LayoutParams(-1, -1));
		} catch (Throwable ex) {
			String m = ex.getMessage() == null ? ex.toString() : ex.getMessage();
			TextView e = tv("XML error\n" + m, 13, th.error);
			e.setTypeface(Typeface.MONOSPACE);
			e.setPadding(dp(16), dp(16), dp(16), dp(16));
			xmlHost.addView(e);
		}
	}

	private boolean designAvailable(String text, File f) {
		try {
			XmlDoc x = XmlDoc.parse(text);
			return XmlDoc.looksLikeLayout(x.root.tag, f == null ? "" : f.getPath());
		} catch (Throwable t) {
			return false;
		}
	}

	/** Opens the full-screen visual designer for the layout that is open in the editor. */
	private void openDesigner() {
		final Pane p = pane();
		if (p == null || p.doc == null || !XmlPreview.isXml(p.doc.name())) {
			toast("Open an .xml layout file first");
			return;
		}
		final String text = p.ed.fullText();
		if (!designAvailable(text, p.doc.file)) {
			toast("This XML is not a layout, or it has an error");
			return;
		}
		final android.app.Dialog dialog = new android.app.Dialog(act, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
		final XmlDesigner designer = new XmlDesigner(act, th, new XmlDesigner.Host() {
			@Override
			public String text() {
				return text;
			}

			@Override
			public File file() {
				return p.doc == null ? null : p.doc.file;
			}

			@Override
			public void apply(String xml) {
				if (p.ed == null) return;
				android.text.Editable e = p.ed.getText();
				e.replace(0, e.length(), xml);
			}

			@Override
			public void close() {
				dialog.dismiss();
			}
		});
		dialog.setContentView(designer.view());
		dialog.setOnKeyListener((d, key, ev) -> {
			if (key != android.view.KeyEvent.KEYCODE_BACK) return false;
			if (ev.getAction() == android.view.KeyEvent.ACTION_UP) designer.back();
			return true;
		});
		dialog.setOnDismissListener(d -> {
			saveAll(false);
			scheduleXml();
		});
		dialog.show();
		if (dialog.getWindow() != null) dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
	}

	/** Runs an action on the active editor, or says why it can't. */
	private void ed(EdCb cb) {
		Pane p = pane();
		if (p == null || p.doc == null || p.ed.getVisibility() != View.VISIBLE) {
			toast("Open a file first");
			return;
		}
		cb.run(p.ed);
	}

	private void gotoDialog() {
		final Pane p = pane();
		if (p == null || p.doc == null) {
			toast("Open a file first");
			return;
		}
		final CodeEditor e = p.ed;
		ask("Go to line (1–" + e.totalLines() + ")", "line", "", s -> {
			try {
				e.gotoLine(Integer.parseInt(s.trim()));
			} catch (NumberFormatException ex) {
				toast("Not a number");
			}
		});
	}

	private void openGitSheet() {
		GitSheetUi.show(act, th, project, io, new GitSheetUi.Host() {
			@Override
			public void saveAll() {
				VCodeApp.this.saveAll(false);
			}

			@Override
			public void reloadProjectFiles() {
				invalidateCache();
				ArrayList<File> open = new ArrayList<File>();
				for (Doc d : docs) open.add(d.file);
				reloadDocsFromDisk(open);
				refreshExplorer();
				refreshTabs();
			}

			@Override
			public void openFile(File f) {
				if (f != null && f.isFile()) VCodeApp.this.openFile(f);
			}

			@Override
			public void openGitHubBuild() {
				VCodeApp.this.saveAll(false);
				buildLocal = false;
				buildSheet();
			}
		});
	}

	private void diagnosticsDialog() {
		final Pane p = pane();
		if (p == null || p.doc == null) return;
		final ArrayList<Diag.Issue> is = p.ed.issues();
		if (is.isEmpty()) {
			toast("No problems found");
			return;
		}
		int errors = 0, warns = 0, fixable = 0;
		for (Diag.Issue item : is) {
			if (item.isWarning()) warns++;
			else errors++;
			if (item.hasFix()) fixable++;
		}
		String sub = errors + " error" + (errors == 1 ? "" : "s") + " · " + warns + " warning" + (warns == 1 ? "" : "s");
		final Sheet sh = new Sheet(act, th).title("Problems", p.doc.name() + "  ·  " + sub);
		for (final Diag.Issue item : is) {
			LinearLayout card = new LinearLayout(act);
			card.setOrientation(LinearLayout.VERTICAL);
			card.setPadding(dp(14), dp(12), dp(14), dp(12));
			GradientDrawable cardBg = rounded(th.surface, 14);
			cardBg.setStroke(Math.max(1, dp(1)), th.border);
			card.setBackground(cardBg);

			LinearLayout head = new LinearLayout(act);
			head.setGravity(Gravity.CENTER_VERTICAL);
			int sevColor = item.isWarning() ? th.warn : th.error;
			TextView badge = tv(item.isWarning() ? "WARN" : "ERR", 10, sevColor);
			badge.setTypeface(Typeface.DEFAULT_BOLD);
			badge.setPadding(dp(7), dp(2), dp(7), dp(2));
			badge.setBackground(rounded((0x24 << 24) | (sevColor & 0x00FFFFFF), 6));
			head.addView(badge);
			TextView loc = tv("  Line " + (item.line + 1) + ":" + (item.col + 1), 12, th.muted);
			loc.setTypeface(Typeface.MONOSPACE);
			head.addView(loc, new LinearLayout.LayoutParams(0, -2, 1f));
			if (item.hasFix()) {
				TextView fixBtn = chip(item.fixLabel, true, v -> {
					String fixed = Diag.applyFix(p.ed.fullText(), item);
					if (fixed != null) {
						replaceDoc(fixed, "Applied: " + item.fixLabel);
						sh.dismiss();
					}
				});
				head.addView(fixBtn);
			}
			card.addView(head);

			TextView msg = tv(item.msg, 13, th.fg);
			msg.setPadding(0, dp(6), 0, 0);
			card.addView(msg);

			card.setOnClickListener(v -> {
				sh.dismiss();
				p.ed.jumpTo(item.line, item.col, 1);
			});
			sh.add(card, 6);
		}
		final String aiPrompt = formatDiagPrompt(p.doc, is);
		TextView askAiRow = chip("Ask AI Agent to fix (" + is.size() + ")", true, v -> {
			sh.dismiss();
			openAiWithPrompt(aiPrompt, true);
		});
		askAiRow.setGravity(Gravity.CENTER);
		sh.add(askAiRow, 6);

		if (fixable > 0) {
			final int fc = fixable;
			sh.buttons("Close", "Fix all (" + fc + ")", () -> {
				String fixed = Diag.applyAllFixes(p.ed.fullText(), is);
				if (fixed != null) replaceDoc(fixed, "Applied quick fixes");
				return true;
			});
		} else {
			sh.done("Close");
		}
		sh.show();
	}

	private String formatDiagPrompt(Doc doc, List<Diag.Issue> issues) {
		String rel = project != null && doc != null ? Fs.rel(project, doc.file) : (doc != null ? doc.name() : "file");
		StringBuilder sb = new StringBuilder();
		sb.append("Fix the following diagnostics in `").append(rel).append("` using minimal targeted edits:\n\n");
		int max = Math.min(issues.size(), 25);
		for (int i = 0; i < max; i++) {
			Diag.Issue item = issues.get(i);
			sb.append("- [").append(item.isWarning() ? "WARN" : "ERR").append("] Line ")
					.append(item.line + 1).append(":").append(item.col + 1)
					.append(" — ").append(item.msg).append('\n');
		}
		if (issues.size() > max) sb.append("...and ").append(issues.size() - max).append(" more.\n");
		return sb.toString();
	}

	/** Replaces the whole document as a single undoable edit. */
	private void replaceDoc(String nt, String okMsg) {
		Pane p = pane();
		if (p == null || p.doc == null) return;
		CodeEditor e = p.ed;
		e.unfoldAll();
		Editable t = e.getText();
		String old = t.toString();
		if (old.equals(nt)) {
			toast("Nothing to change");
			return;
		}
		int s = Math.min(e.getSelectionStart(), nt.length());
		t.replace(0, t.length(), nt);
		e.setSelection(Math.max(0, Math.min(s, e.getText().length())));
		toast(okMsg);
	}

	/** Applies a transform to the selection, or to the whole document when nothing is selected. */
	private void transform(Tx f, String okMsg) {
		Pane p = pane();
		if (p == null || p.doc == null) {
			toast("Open a file first");
			return;
		}
		CodeEditor e = p.ed;
		int a = Math.min(e.getSelectionStart(), e.getSelectionEnd()), b = Math.max(e.getSelectionStart(), e.getSelectionEnd());
		if (a == b) {
			e.unfoldAll();
			replaceDoc(f.apply(e.getText().toString()), okMsg);
			return;
		}
		String s = e.getText().subSequence(a, b).toString();
		String r = f.apply(s);
		if (r.equals(s)) {
			toast("Nothing to change");
			return;
		}
		e.getText().replace(a, b, r);
		e.setSelection(a, a + r.length());
		toast(okMsg);
	}

	private static String sortLines(String s) {
		boolean nl = s.endsWith("\n");
		String[] ls = (nl ? s.substring(0, s.length() - 1) : s).split("\n", -1);
		Arrays.sort(ls, String.CASE_INSENSITIVE_ORDER);
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < ls.length; i++) {
			if (i > 0) sb.append('\n');
			sb.append(ls[i]);
		}
		return sb.append(nl ? "\n" : "").toString();
	}

	private static String trimTrailing(String s) {
		String[] ls = s.split("\n", -1);
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < ls.length; i++) {
			if (i > 0) sb.append('\n');
			String l = ls[i];
			int e = l.length();
			while (e > 0 && (l.charAt(e - 1) == ' ' || l.charAt(e - 1) == '\t' || l.charAt(e - 1) == '\r')) e--;
			sb.append(l, 0, e);
		}
		return sb.toString();
	}

	/** Re-indents JSON text without touching any value (no parse/serialize round trip). Returns null when brackets don't balance. */
	private static String prettyJson(String s, String unit) {
		StringBuilder o = new StringBuilder(s.length() + s.length() / 3);
		int depth = 0;
		boolean str = false, esc = false;
		int n = s.length();
		for (int i = 0; i < n; i++) {
			char c = s.charAt(i);
			if (str) {
				o.append(c);
				if (esc) esc = false;
				else if (c == '\\') esc = true;
				else if (c == '"') str = false;
				continue;
			}
			if (c == '"') {
				str = true;
				o.append(c);
			} else if (c == '{' || c == '[') {
				int j = i + 1;
				while (j < n && Character.isWhitespace(s.charAt(j))) j++;
				char close = c == '{' ? '}' : ']';
				o.append(c);
				if (j < n && s.charAt(j) == close) {
					o.append(close);
					i = j;
				} else {
					depth++;
					nl(o, depth, unit);
				}
			} else if (c == '}' || c == ']') {
				depth--;
				if (depth < 0) return null;
				nl(o, depth, unit);
				o.append(c);
			} else if (c == ',') {
				o.append(c);
				nl(o, depth, unit);
			} else if (c == ':') {
				o.append(": ");
			} else if (!Character.isWhitespace(c)) {
				o.append(c);
			}
		}
		if (depth != 0 || str) return null;
		return o.toString();
	}

	private static void nl(StringBuilder o, int depth, String unit) {
		o.append('\n');
		for (int i = 0; i < depth; i++) o.append(unit);
	}

	private void formatJson() {
		Pane p = pane();
		if (p == null || p.doc == null) {
			toast("Open a file first");
			return;
		}
		String unit = prefs.tabSize == 2 ? "  " : prefs.tabSize == 8 ? "        " : "    ";
		p.ed.unfoldAll();
		String out = prettyJson(p.ed.getText().toString(), unit);
		if (out == null) toast("Not valid JSON structure");
		else replaceDoc(out.endsWith("\n") ? out : out + "\n", "Formatted JSON");
	}

	private void applyPrefsToEditors() {
		prefs.save();
		for (Pane p : panes) {
			if (p != null) {
				p.ed.apply(prefs);
				if (p.minimap != null) {
					p.minimap.setTheme(th);
					p.minimap.setVisibility(prefs.showMinimap && p.doc != null ? View.VISIBLE : View.GONE);
				}
			}
		}
		updateStatus();
	}

	// ------------------------------------------------------------------ omnibar / command palette

	private static final class Cmd {
		final String cat, title, keys;
		final Runnable run;

		Cmd(String cat, String title, String keys, Runnable run) {
			this.cat = cat;
			this.title = title;
			this.keys = keys;
			this.run = run;
		}
	}

	private static final class OItem {
		int type;
		String title = "", sub = "", right = "";
		File file;
		Cmd cmd;
		Fs.Hit hit;

		static OItem head(String t) {
			OItem i = new OItem();
			i.type = T_HEAD;
			i.title = t;
			return i;
		}

		static OItem info(String t) {
			OItem i = new OItem();
			i.type = T_INFO;
			i.title = t;
			return i;
		}
	}

	private ArrayList<Cmd> buildCommands() {
		ArrayList<Cmd> c = new ArrayList<Cmd>();
		c.add(new Cmd("File", "Save all", "Ctrl+S", () -> saveAll(true)));
		c.add(new Cmd("File", "New file…", "", () -> createIn(project, false)));
		c.add(new Cmd("File", "New folder…", "", () -> createIn(project, true)));
		c.add(new Cmd("File", "Go to file…", "Ctrl+P", () -> omnibar("")));
		c.add(new Cmd("File", "Close tab", "Ctrl+W", () -> closeCurrent()));
		c.add(new Cmd("File", "Close other tabs", "", () -> {
			Pane p = pane();
			if (p != null && p.doc != null) closeOthers(p.doc);
		}));
		c.add(new Cmd("File", "Close all tabs", "", () -> closeAll()));
		c.add(new Cmd("File", "Copy file path", "", () -> {
			Pane p = pane();
			if (p != null && p.doc != null) copyText("path", Fs.rel(project, p.doc.file));
			else toast("Open a file first");
		}));
		c.add(new Cmd("File", "Reload file from disk", "", () -> {
			Pane p = pane();
			if (p != null && p.doc != null) reloadFromDisk(p.doc);
			else toast("Open a file first");
		}));
		c.add(new Cmd("File", "Import project (.zip / .poc)", "", this::pickZip));
		c.add(new Cmd("File", "Export project as ZIP", "", () -> exportZip(project)));
		c.add(new Cmd("File", "Close project", "", () -> closeProject()));

		c.add(new Cmd("Edit", "Undo", "Ctrl+Z", () -> ed(e -> e.undo())));
		c.add(new Cmd("Edit", "Redo", "Ctrl+Y", () -> ed(e -> e.redo())));
		c.add(new Cmd("Edit", "Toggle comment", "Ctrl+/", () -> ed(e -> e.toggleComment())));
		c.add(new Cmd("Edit", "Duplicate line", "", () -> ed(e -> e.duplicateLine())));
		c.add(new Cmd("Edit", "Delete line", "Ctrl+Shift+K", () -> ed(e -> e.deleteLine())));
		c.add(new Cmd("Edit", "Move line up", "Alt+↑", () -> ed(e -> e.moveLine(-1))));
		c.add(new Cmd("Edit", "Move line down", "Alt+↓", () -> ed(e -> e.moveLine(1))));
		c.add(new Cmd("Edit", "Expand selection", "", () -> ed(e -> e.expandSelection())));
		c.add(new Cmd("Edit", "Select next occurrence", "Ctrl+D", () -> ed(e -> e.selectNextOccurrence())));
		c.add(new Cmd("Edit", "Add cursor below", "", () -> ed(e -> e.addCursor(1))));
		c.add(new Cmd("Edit", "Add cursor above", "", () -> ed(e -> e.addCursor(-1))));
		c.add(new Cmd("Edit", "Clear extra cursors", "", () -> ed(e -> e.clearCursors())));
		c.add(new Cmd("Edit", "Fold all", "", () -> ed(e -> e.foldAll())));
		c.add(new Cmd("Edit", "Unfold all", "", () -> ed(e -> e.unfoldAll())));
		c.add(new Cmd("Edit", "Go to line…", "Ctrl+G", () -> gotoDialog()));
		c.add(new Cmd("Edit", "Insert date and time", "", () -> ed(e -> e.insert(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date())))));

		c.add(new Cmd("Format", "Format document (Java / Kotlin / XML / JSON)", "Ctrl+Shift+F", this::formatDocument));
		c.add(new Cmd("Format", "Format JSON", "", () -> formatJson()));
		c.add(new Cmd("Format", "Sort lines (selection or file)", "", () -> transform(s -> sortLines(s), "Sorted lines")));
		c.add(new Cmd("Format", "Trim trailing whitespace", "", () -> transform(s -> trimTrailing(s), "Trimmed whitespace")));
		c.add(new Cmd("Format", "UPPERCASE selection", "", () -> transform(s -> s.toUpperCase(Locale.ROOT), "Uppercased")));
		c.add(new Cmd("Format", "lowercase selection", "", () -> transform(s -> s.toLowerCase(Locale.ROOT), "Lowercased")));

		c.add(new Cmd("Search", "Code outline / Jump to symbol", "Ctrl+O", this::openOutline));
		c.add(new Cmd("Search", "Jump to definition", "Alt+Enter", this::jumpToDefinitionAtCaret));
		c.add(new Cmd("Search", "Find all references", "Shift+F12", this::openReferencesAtCaret));
		c.add(new Cmd("Edit", "Rename symbol across project", "", this::renameSymbolSheet));
		c.add(new Cmd("Format", "Code cleanup (remove unused imports)", "Alt+O", this::openCodeCleanup));
		c.add(new Cmd("Search", "Find in this file (inline highlights)", "Ctrl+F", this::openInlineFind));
		c.add(new Cmd("Search", "Find & replace in project", "Ctrl+Shift+F", () -> searchDialog(false)));
		c.add(new Cmd("Search", "Problems", "", () -> diagnosticsDialog()));
		c.add(new Cmd("Git", "Version control (commits, diffs, branches)", "", this::openGitSheet));
		c.add(new Cmd("Git", "File commit history & diff", "", () -> {
			Pane p = pane();
			if (p != null && p.doc != null) openFileHistory(p.doc.file);
			else toast("Open a file first");
		}));
		c.add(new Cmd("View", "Console, Logcat & Crash Decoder", "", this::openConsoleLogcat));

		c.add(new Cmd("View", "Toggle explorer", "Ctrl+B", () -> toggleExplorer()));
		c.add(new Cmd("View", "Toggle split editor", "", () -> toggleSplit()));
		c.add(new Cmd("View", "Toggle live preview", "", () -> toggleLive()));
		c.add(new Cmd("View", "Toggle split web preview", "", this::toggleSplitPreview));
		c.add(new Cmd("View", "Keyboard Shortcuts & Quick Actions", "", this::openShortcutsOverlay));
		c.add(new Cmd("Edit", "Custom snippets manager", "", this::openSnippetsManager));
		c.add(new Cmd("AI", "AI Studio (Explain, Refactor, Plan, Regex)", "", this::openAiActions));
		c.add(new Cmd("Tools", "Asset & Drawable Browser", "", this::openAssetBrowser));
		c.add(new Cmd("Tools", "JSON & SQLite File Viewer", "", this::openDataViewer));
		c.add(new Cmd("Tools", "Build Cache & Storage Cleaner", "", this::openStorageCleaner));
		c.add(new Cmd("Tools", "App Icon & Splash Studio", "", this::openAppIconStudio));
		c.add(new Cmd("Tools", "Manifest & Permissions Editor", "", this::openManifestEditor));
		c.add(new Cmd("Tools", "Material 3 Theme Studio", "", this::openThemeStudio));
		c.add(new Cmd("Tools", "REST API Tester", "", this::openApiTester));
		c.add(new Cmd("Tools", "APK Inspector", "", this::openApkInspector));
		c.add(new Cmd("Search", "TODO & FIXME Tracker", "", this::openTodoTracker));
		c.add(new Cmd("Git", "Pre-commit Secret Scan & .gitignore", "", this::openGitGuard));
		c.add(new Cmd("Build", "Run Java / Kotlin / JS console snippet", "Ctrl+Enter", this::runConsoleActive));
		c.add(new Cmd("Build", "Run unit tests (@Test)", "", this::openUnitTestRunner));
		c.add(new Cmd("View", "Compose UI Preview & Property Inspector", "", this::openComposePreview));
		c.add(new Cmd("View", "Preview Android XML layout (split)", "Ctrl+Enter", () -> toggleXml()));
		c.add(new Cmd("Tools", "Strings & Translations Editor", "", this::openStringsEditor));
		c.add(new Cmd("Tools", "Diff & Compare Files", "", this::openDiffViewer));
		c.add(new Cmd("Build", "Build Performance Profiler", "", this::openBuildProfiler));
		c.add(new Cmd("Build", "Build APK", "", () -> { saveAll(false); buildSheet(); }));
		c.add(new Cmd("Build", "Convert HTML / CSS project to Android APK", "", this::openWebToApk));
		c.add(new Cmd("Build", "Dependency Manager", "", this::libraryPicker));
		c.add(new Cmd("Build", "Release signing & R8", "", this::openReleaseConfig));
		c.add(new Cmd("Build", "Build Tools Manager", "", this::openBuildTools));
		c.add(new Cmd("View", "Run preview (fullscreen)", "Ctrl+Enter", () -> runPreview()));
		c.add(new Cmd("View", "Toggle word wrap", "", () -> {
			prefs.wrap = !prefs.wrap;
			applyPrefsToEditors();
			toast(prefs.wrap ? "Word wrap on" : "Word wrap off");
		}));
		c.add(new Cmd("View", "Toggle line numbers", "", () -> {
			prefs.lineNumbers = !prefs.lineNumbers;
			applyPrefsToEditors();
		}));
		c.add(new Cmd("View", "Toggle key row", "", () -> {
			prefs.showKeys = !prefs.showKeys;
			prefs.save();
			updateKeyBar();
		}));
		c.add(new Cmd("View", "Increase font size", "", () -> {
			prefs.fontSize = Math.min(24, prefs.fontSize + 1);
			applyPrefsToEditors();
			toast("Font " + prefs.fontSize + "sp");
		}));
		c.add(new Cmd("View", "Decrease font size", "", () -> {
			prefs.fontSize = Math.max(8, prefs.fontSize - 1);
			applyPrefsToEditors();
			toast("Font " + prefs.fontSize + "sp");
		}));
		c.add(new Cmd("View", "Toggle auto-save", "", () -> {
			prefs.autoSave = !prefs.autoSave;
			prefs.save();
			toast(prefs.autoSave ? "Auto-save on" : "Auto-save off");
		}));
		for (int i = 0; i < VTheme.ALL.length; i++) {
			final int idx = i;
			c.add(new Cmd("Theme", VTheme.ALL[i].name, "", () -> setTheme(idx)));
		}
		c.add(new Cmd("AI", "Open assistant", "", () -> aiPanel()));
		c.add(new Cmd("AI", "MCP Studio (add HTTP/SSE links & JSON configs)", "", this::openMcpHub));
		c.add(new Cmd("AI", "Assistant settings (provider, key, model)", "", () -> aiSettings()));
		c.add(new Cmd("AI", "New chat", "", () -> {
			agent = null;
			aiLog.clear();
			toast("New AI chat");
		}));
		c.add(new Cmd("AI", "Undo last AI edit", "", () -> toast(agent().undoLast())));
		c.add(new Cmd("AI", "Toggle auto-accept AI edits", "", () -> {
			aiAuto = !aiAuto;
			toast(aiAuto ? "AI edits apply without asking" : "AI edits need approval");
		}));
		c.add(new Cmd("App", "Settings", "Ctrl+,", () -> settingsDialog()));
		return c;
	}

	private void omnibar(String initial) {
		if (project == null || screen != 1) return;
		new Omni(initial);
	}

	/** One box for everything: files, > commands, : line, ? text search. */
	private final class Omni {
		Dialog d;
		EditText in;
		ListView lv;
		BaseAdapter ad;
		final ArrayList<OItem> items = new ArrayList<OItem>();
		final ArrayList<Cmd> cmds = buildCommands();
		int gen;
		Runnable pendingRun;
		boolean waitingIndex;

		Omni(String initial) {
			d = new Dialog(act, th.light ? android.R.style.Theme_DeviceDefault_Light_Dialog_NoActionBar : android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
			LinearLayout c = new LinearLayout(act);
			c.setOrientation(LinearLayout.VERTICAL);
			GradientDrawable cardBg = new GradientDrawable();
			cardBg.setColor(th.bar);
			cardBg.setCornerRadius(dp(16));
			cardBg.setStroke(Math.max(1, dp(1)), th.border);
			c.setBackground(cardBg);

			LinearLayout top = new LinearLayout(act);
			top.setGravity(Gravity.CENTER_VERTICAL);
			top.setPadding(dp(14), dp(6), dp(6), dp(2));
			top.addView(iconView(Ic.SEARCH, 20, th.accent));
			in = new EditText(act);
			in.setHint("Files…  > cmd  @ mcp  : line  ? text");
			in.setHintTextColor(th.muted);
			in.setTextColor(th.fg);
			in.setTextSize(15);
			in.setSingleLine(true);
			in.setBackground(null);
			in.setPadding(dp(10), dp(12), dp(6), dp(12));
			in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
			in.setImeOptions(EditorInfo.IME_ACTION_GO);
			top.addView(in, new LinearLayout.LayoutParams(0, -2, 1f));
			top.addView(iconBtn(Ic.CLOSE, v -> d.dismiss()));
			c.addView(top);

			HorizontalScrollView hs = new HorizontalScrollView(act);
			hs.setHorizontalScrollBarEnabled(false);
			LinearLayout chips = new LinearLayout(act);
			chips.setPadding(dp(12), 0, dp(12), dp(8));
			String[][] cs = {{"Files", ""}, {"> Commands", ">"}, {"@ MCP", "@"}, {": Line", ":"}, {"? Text", "?"}};
			for (final String[] x : cs) {
				TextView ch = chip(x[0], false, v -> {
					in.setText(x[1]);
					in.setSelection(in.getText().length());
					in.requestFocus();
				});
				LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
				lp.rightMargin = dp(6);
				chips.addView(ch, lp);
			}
			hs.addView(chips);
			c.addView(hs);
			c.addView(divider());

			lv = new ListView(act);
			lv.setDivider(null);
			ad = new BaseAdapter() {
				@Override
				public int getCount() {
					return items.size();
				}

				@Override
				public Object getItem(int p) {
					return items.get(p);
				}

				@Override
				public long getItemId(int p) {
					return p;
				}

				@Override
				public int getViewTypeCount() {
					return 2;
				}

				@Override
				public int getItemViewType(int p) {
					int t = items.get(p).type;
					return t == T_HEAD || t == T_INFO ? 1 : 0;
				}

				@Override
				public boolean isEnabled(int p) {
					int t = items.get(p).type;
					return t != T_HEAD && t != T_INFO;
				}

				@Override
				public View getView(int p, View cv, ViewGroup parent) {
					return omniRow(items.get(p), cv, p == firstSelectable());
				}
			};
			lv.setAdapter(ad);
			lv.setOnItemClickListener((pp, v, pos, id) -> choose(items.get(pos)));
			c.addView(lv, new LinearLayout.LayoutParams(-1, 0, 1f));

			in.addTextChangedListener(new TextWatcher() {
				public void beforeTextChanged(CharSequence s, int a, int b, int e) {
				}

				public void onTextChanged(CharSequence s, int a, int b, int e) {
					refresh();
				}

				public void afterTextChanged(Editable e) {
				}
			});
			in.setOnEditorActionListener((v, a, ev) -> {
				int f = firstSelectable();
				if (f >= 0) choose(items.get(f));
				return true;
			});

			d.setContentView(c);
			d.setCanceledOnTouchOutside(true);
			if (d.getWindow() != null) {
				d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
				d.getWindow().setLayout(-1, (int) (act.getResources().getDisplayMetrics().heightPixels * 0.82f));
				d.getWindow().setGravity(Gravity.TOP);
				d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
			}
			in.setText(initial);
			in.setSelection(initial.length());
			refresh();
			d.show();
		}

		int firstSelectable() {
			for (int i = 0; i < items.size(); i++) if (items.get(i).type != T_HEAD && items.get(i).type != T_INFO) return i;
			return -1;
		}

		void choose(final OItem it) {
			d.dismiss();
			if (it.type == T_FILE) openFile(it.file);
			else if (it.type == T_CMD) main.post(it.cmd.run);
			else if (it.type == T_HIT) {
				openFile(it.hit.file);
				final Fs.Hit h = it.hit;
				main.post(() -> {
					if (pane() != null && pane().doc != null) pane().ed.jumpTo(h.line, h.col, h.len);
				});
			}
		}

		void refresh() {
			gen++;
			if (pendingRun != null) {
				main.removeCallbacks(pendingRun);
				pendingRun = null;
			}
			String raw = in.getText().toString();
			items.clear();
			if (raw.startsWith(">") || raw.startsWith("/")) modeCommands(raw.substring(1).trim());
			else if (raw.startsWith("@")) modeMcp(raw.substring(1).trim());
			else if (raw.startsWith(":")) modeLine(raw.substring(1).trim());
			else if (raw.startsWith("?") || raw.startsWith("%")) modeText(raw.substring(1));
			else modeFiles(raw.trim());
			ad.notifyDataSetChanged();
			lv.setSelection(0);
		}

		void modeMcp(String q) {
			List<McpManager.AgentToolBinding> tools = McpManager.activeAgentTools(act);
			if (tools.isEmpty()) {
				items.add(OItem.info("No live MCP tools connected yet. Open MCP Studio to add servers."));
				addCmd(new Cmd("MCP", "Open MCP Studio", "", () -> openMcpHub()));
				return;
			}
			String ql = q.toLowerCase(Locale.ROOT);
			int shown = 0;
			for (final McpManager.AgentToolBinding b : tools) {
				String title = b.server.name + " · " + b.tool.name;
				String desc = b.tool.description == null ? "" : b.tool.description;
				if (!ql.isEmpty() && !title.toLowerCase(Locale.ROOT).contains(ql) && !desc.toLowerCase(Locale.ROOT).contains(ql)) continue;
				if (shown == 0) items.add(OItem.head("Live MCP Tools"));
				addCmd(new Cmd(b.server.name, b.tool.name, "Run", () -> runMcpToolSheet(b)));
				shown++;
			}
			if (shown == 0) items.add(OItem.info("No MCP tools match \"" + q + "\""));
		}

		void addCmd(Cmd c) {
			OItem i = new OItem();
			i.type = T_CMD;
			i.cmd = c;
			i.title = c.title;
			i.sub = c.cat;
			i.right = c.keys;
			items.add(i);
		}

		void addFile(File f, String rel) {
			OItem i = new OItem();
			i.type = T_FILE;
			i.file = f;
			i.title = f.getName();
			int sl = rel.lastIndexOf('/');
			i.sub = sl > 0 ? rel.substring(0, sl) : "";
			items.add(i);
		}

		void modeCommands(String q) {
			if (q.length() == 0) {
				String last = "";
				for (Cmd c : cmds) {
					if (!c.cat.equals(last)) {
						items.add(OItem.head(c.cat));
						last = c.cat;
					}
					addCmd(c);
				}
				return;
			}
			final HashMap<Cmd, Integer> sc = new HashMap<Cmd, Integer>();
			ArrayList<Cmd> hit = new ArrayList<Cmd>();
			for (Cmd c : cmds) {
				int s = Fs.fuzzy(q, c.cat + " " + c.title);
				if (s >= 0) {
					sc.put(c, s);
					hit.add(c);
				}
			}
			Collections.sort(hit, (a, b) -> sc.get(b) - sc.get(a));
			if (hit.isEmpty()) items.add(OItem.info("No matching command"));
			for (Cmd c : hit) addCmd(c);
		}

		void modeLine(String q) {
			Pane p = pane();
			if (p == null || p.doc == null) {
				items.add(OItem.info("Open a file first"));
				return;
			}
			final int max = p.ed.totalLines();
			int n = -1;
			try {
				n = Integer.parseInt(q);
			} catch (NumberFormatException ignored) {
			}
			if (n < 1) {
				items.add(OItem.info("Type a line number (1–" + max + ")"));
				return;
			}
			final int line = Math.min(n, max);
			addCmd(new Cmd("Line", "Go to line " + line, "", () -> {
				Pane pp = pane();
				if (pp != null && pp.doc != null) pp.ed.gotoLine(line);
			}));
		}

		void modeText(final String q) {
			if (q.trim().length() == 0) {
				items.add(OItem.info("Type to search text in every project file"));
				return;
			}
			items.add(OItem.info("Searching…"));
			final int my = gen;
			pendingRun = () -> {
				pendingRun = null;
				saveAll(false);
				final Pattern pat;
				try {
					pat = Fs.pattern(q.trim(), false, false, false);
				} catch (Exception ex) {
					return;
				}
				final File root = project;
				try {
					io.execute(() -> {
						final ArrayList<Fs.Hit> hs = Fs.search(root, pat, 200);
						main.post(() -> {
							if (my != gen || !d.isShowing() || destroyed) return;
							items.clear();
							if (hs.isEmpty()) items.add(OItem.info("No matches"));
							else {
								items.add(OItem.head(hs.size() + (hs.size() >= 200 ? "+" : "") + " matches"));
								for (Fs.Hit h : hs) {
									OItem i = new OItem();
									i.type = T_HIT;
									i.hit = h;
									i.title = h.preview;
									i.sub = Fs.rel(root, h.file) + ":" + (h.line + 1);
									items.add(i);
								}
							}
							ad.notifyDataSetChanged();
						});
					});
				} catch (Exception ignored) {
				}
			};
			main.postDelayed(pendingRun, 250);
		}

		void modeFiles(final String q) {
			if (fileCache == null) {
				items.add(OItem.info("Indexing files…"));
				if (!waitingIndex) {
					waitingIndex = true;
					withFiles(() -> {
						waitingIndex = false;
						if (d.isShowing()) refresh();
					});
				}
				return;
			}
			if (q.length() == 0) {
				ArrayList<String> rc = prefs.recents(project.getName());
				boolean head = false;
				int shown = 0;
				for (String rel : rc) {
					File f = new File(project, rel);
					if (!f.isFile()) continue;
					if (!head) {
						items.add(OItem.head("Recent"));
						head = true;
					}
					addFile(f, rel);
					if (++shown >= 8) break;
				}
				items.add(OItem.head("Suggested commands"));
				int k = 0;
				for (Cmd c : cmds) {
					if (c.title.equals("New file…") || c.title.equals("Find & replace in project") || c.title.equals("Toggle split editor")
							|| c.title.equals("Run preview (fullscreen)") || c.title.equals("Settings") || c.title.equals("Format JSON") || c.title.equals("Build APK on GitHub")) {
						addCmd(c);
					}
				}
				return;
			}
			final int n = fileCache.size();
			final int[] sc = new int[n];
			ArrayList<Integer> idx = new ArrayList<Integer>();
			for (int i = 0; i < n; i++) {
				int s = Fs.fuzzy(q, fileRel.get(i));
				if (s >= 0) {
					sc[i] = s;
					idx.add(i);
				}
			}
			Collections.sort(idx, (a, b) -> sc[b] - sc[a]);
			if (!idx.isEmpty()) items.add(OItem.head("Files"));
			for (int i = 0; i < Math.min(idx.size(), 40); i++) addFile(fileCache.get(idx.get(i)), fileRel.get(idx.get(i)));
			final HashMap<Cmd, Integer> cs = new HashMap<Cmd, Integer>();
			ArrayList<Cmd> hit = new ArrayList<Cmd>();
			for (Cmd c : cmds) {
				int s = Fs.fuzzy(q, c.title);
				if (s >= 0) {
					cs.put(c, s);
					hit.add(c);
				}
			}
			Collections.sort(hit, (a, b) -> cs.get(b) - cs.get(a));
			if (!hit.isEmpty()) items.add(OItem.head("Commands"));
			for (int i = 0; i < Math.min(hit.size(), 5); i++) addCmd(hit.get(i));
			if (items.isEmpty()) items.add(OItem.info("Nothing found"));
		}
	}

	private static final class ORow {
		LinearLayout root;
		TextView badge, title, sub, right;
	}

	private View omniRow(OItem it, View cv, boolean first) {
		if (it.type == T_HEAD || it.type == T_INFO) {
			TextView t = cv instanceof TextView ? (TextView) cv : new TextView(act);
			t.setText(it.type == T_HEAD ? it.title.toUpperCase(Locale.ROOT) : it.title);
			t.setTextSize(it.type == T_HEAD ? 11 : 14);
			t.setTextColor(th.muted);
			t.setTypeface(it.type == T_HEAD ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
			t.setLetterSpacing(it.type == T_HEAD ? 0.08f : 0f);
			t.setPadding(dp(16), dp(it.type == T_HEAD ? 12 : 14), dp(16), dp(it.type == T_HEAD ? 4 : 8));
			return t;
		}
		ORow r;
		if (cv != null && cv.getTag() instanceof ORow) r = (ORow) cv.getTag();
		else {
			r = new ORow();
			r.root = new LinearLayout(act);
			r.root.setGravity(Gravity.CENTER_VERTICAL);
			r.root.setPadding(dp(12), dp(8), dp(12), dp(8));
			r.badge = tv("", 11, th.fg);
			r.badge.setTypeface(Typeface.DEFAULT_BOLD);
			r.badge.setGravity(Gravity.CENTER);
			r.root.addView(r.badge, new LinearLayout.LayoutParams(dp(32), -2));
			LinearLayout mid = new LinearLayout(act);
			mid.setOrientation(LinearLayout.VERTICAL);
			mid.setPadding(dp(6), 0, dp(6), 0);
			r.title = tv("", 14, th.fg);
			r.title.setSingleLine(true);
			r.title.setEllipsize(TextUtils.TruncateAt.END);
			r.sub = tv("", 11, th.muted);
			r.sub.setSingleLine(true);
			r.sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
			mid.addView(r.title);
			mid.addView(r.sub);
			r.root.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
			r.right = tv("", 11, th.muted);
			r.right.setTypeface(Typeface.MONOSPACE);
			r.root.addView(r.right);
			r.root.setTag(r);
		}
		if (it.type == T_FILE) {
			r.badge.setText(Fs.badge(it.title));
			r.badge.setTextColor(Fs.kindColor(it.title));
			r.title.setTypeface(Typeface.DEFAULT);
		} else if (it.type == T_HIT) {
			r.badge.setText(Fs.badge(it.hit.file.getName()));
			r.badge.setTextColor(Fs.kindColor(it.hit.file.getName()));
			r.title.setTypeface(Typeface.MONOSPACE);
		} else {
			r.badge.setText(">");
			r.badge.setTextColor(th.accent);
			r.title.setTypeface(Typeface.DEFAULT);
		}
		r.title.setText(it.title);
		r.sub.setText(it.sub);
		r.sub.setVisibility(it.sub.length() == 0 ? View.GONE : View.VISIBLE);
		r.right.setText(it.right);
		r.root.setBackgroundColor(first ? ((th.accent & 0x00FFFFFF) | 0x22000000) : Color.TRANSPARENT);
		return r.root;
	}

	// ------------------------------------------------------------------ project search / replace

	private TextView toggle(String label, boolean on) {
		final TextView t = chip(label, on, null);
		t.setOnClickListener(v -> {
			t.setSelected(!t.isSelected());
			styleChip(t, t.isSelected());
			Object o = t.getTag();
			if (o instanceof Runnable) ((Runnable) o).run();
		});
		t.setSelected(on);
		return t;
	}

	private void searchDialog(boolean thisFile) {
		if (project == null) return;
		final Dialog d = new Dialog(act, th.light ? android.R.style.Theme_DeviceDefault_Light_Dialog_NoActionBar : android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
		LinearLayout c = new LinearLayout(act);
		c.setOrientation(LinearLayout.VERTICAL);
		paintBackdrop(c, th.bar);
		LinearLayout top = new LinearLayout(act);
		top.setGravity(Gravity.CENTER_VERTICAL);
		top.setPadding(dp(14), dp(4), dp(4), dp(4));
		TextView ttl = tv("Find & replace", 17, th.fg);
		ttl.setTypeface(Typeface.DEFAULT_BOLD);
		top.addView(ttl, new LinearLayout.LayoutParams(0, -2, 1f));
		top.addView(iconBtn(Ic.CLOSE, v -> d.dismiss()));
		c.addView(top);
		LinearLayout form = new LinearLayout(act);
		form.setOrientation(LinearLayout.VERTICAL);
		form.setPadding(dp(12), 0, dp(12), dp(6));
		final EditText find = input("Find");
		final EditText repl = input("Replace with");
		final EditText fileFilter = input("Files filter (e.g. *.java, *.xml, res/)");
		find.setTypeface(Typeface.MONOSPACE);
		repl.setTypeface(Typeface.MONOSPACE);
		fileFilter.setTypeface(Typeface.MONOSPACE);
		Pane cp = pane();
		String sel = cp != null && cp.doc != null ? cp.ed.selectedText() : "";
		if (sel.length() > 0 && sel.indexOf('\n') < 0) find.setText(sel);
		LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-1, -2);
		fl.bottomMargin = dp(8);
		form.addView(find, fl);
		form.addView(repl, fl);
		form.addView(fileFilter, fl);
		LinearLayout opts = new LinearLayout(act);
		final TextView rx = toggle(".*", false), cs = toggle("Aa", false), wd = toggle("Word", false), cur = toggle("This file", thisFile);
		for (TextView t : new TextView[]{rx, cs, wd, cur}) {
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(6);
			opts.addView(t, lp);
		}
		HorizontalScrollView hs = new HorizontalScrollView(act);
		hs.setHorizontalScrollBarEnabled(false);
		hs.addView(opts);
		form.addView(hs);
		c.addView(form);

		final TextView info = tv("", 12, th.muted);
		info.setPadding(dp(16), dp(4), dp(16), dp(6));
		final ListView lv = new ListView(act);
		lv.setDivider(null);
		final ArrayList<Fs.Hit> hits = new ArrayList<Fs.Hit>();
		final Runnable[] run = new Runnable[1];
		final BaseAdapter ad = new BaseAdapter() {
			@Override
			public int getCount() {
				return hits.size();
			}

			@Override
			public Object getItem(int p) {
				return hits.get(p);
			}

			@Override
			public long getItemId(int p) {
				return p;
			}

			@Override
			public View getView(int p, View cv, ViewGroup parent) {
				final Fs.Hit h = hits.get(p);
				LinearLayout row = new LinearLayout(act);
				row.setGravity(Gravity.CENTER_VERTICAL);
				row.setPadding(dp(12), dp(10), dp(10), dp(10));
				LinearLayout col = new LinearLayout(act);
				col.setOrientation(LinearLayout.VERTICAL);

				// Highlight match inside preview
				SpannableStringBuilder sb = new SpannableStringBuilder(h.preview == null ? "" : h.preview);
				String qTxt = find.getText().toString();
				if (qTxt.length() > 0 && sb.length() > 0) {
					try {
						Pattern hp = Fs.pattern(qTxt, rx.isSelected(), cs.isSelected(), wd.isSelected());
						java.util.regex.Matcher hm = hp.matcher(sb.toString());
						if (hm.find() && hm.end() > hm.start()) {
							sb.setSpan(new ForegroundColorSpan(th.accent), hm.start(), hm.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
							sb.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), hm.start(), hm.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
						}
					} catch (Exception ignored) {
					}
				}
				TextView pv = tv("", 13, th.fg);
				pv.setText(sb);
				pv.setTypeface(Typeface.MONOSPACE);
				pv.setSingleLine(true);
				pv.setEllipsize(TextUtils.TruncateAt.END);
				col.addView(pv);

				String rTxt = repl.getText().toString();
				if (rTxt.length() > 0 && qTxt.length() > 0) {
					try {
						Pattern rp = Fs.pattern(qTxt, rx.isSelected(), cs.isSelected(), wd.isSelected());
						String afterLine = Fs.previewReplacement(h.preview == null ? "" : h.preview, rp, rTxt, rx.isSelected());
						TextView rpView = tv("→ " + afterLine, 12, th.accent);
						rpView.setTypeface(Typeface.MONOSPACE);
						rpView.setSingleLine(true);
						rpView.setEllipsize(TextUtils.TruncateAt.END);
						col.addView(rpView);
					} catch (Exception ignored) {
					}
				}

				TextView sub = tv(Fs.rel(project, h.file) + ":" + (h.line + 1) + ":" + (h.col + 1), 11, th.muted);
				sub.setSingleLine(true);
				sub.setEllipsize(TextUtils.TruncateAt.START);
				col.addView(sub);
				row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));

				TextView one = chip("Replace", false, v -> {
					try {
						Pattern pat = Fs.pattern(find.getText().toString(), rx.isSelected(), cs.isSelected(), wd.isSelected());
						saveAll(false);
						boolean ok = Fs.replaceSingleHit(h, pat, repl.getText().toString(), rx.isSelected());
						if (ok) {
							ArrayList<File> oneFile = new ArrayList<File>();
							oneFile.add(h.file);
							reloadDocsFromDisk(oneFile);
							toast("Replaced 1 match");
							run[0].run();
						} else {
							toast("Could not replace match");
						}
					} catch (Exception ex) {
						toast("Invalid pattern");
					}
				});
				LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-2, -2);
				olp.leftMargin = dp(8);
				row.addView(one, olp);
				return row;
			}
		};
		lv.setAdapter(ad);
		final int[] gen = {0};
		run[0] = () -> {
			final int my = ++gen[0];
			String q = find.getText().toString();
			final String ff = fileFilter.getText().toString();
			hits.clear();
			if (q.length() == 0) {
				info.setText("");
				ad.notifyDataSetChanged();
				return;
			}
			final Pattern p;
			try {
				p = Fs.pattern(q, rx.isSelected(), cs.isSelected(), wd.isSelected());
			} catch (Exception ex) {
				info.setText("Invalid pattern: " + ex.getMessage());
				ad.notifyDataSetChanged();
				return;
			}
			saveAll(false);
			Pane ap = pane();
			if (cur.isSelected()) {
				if (ap != null && ap.doc != null) Fs.searchText(ap.doc.file, ap.ed.fullText(), p, hits, 1000);
				info.setText(hits.size() + " matches in this file");
				ad.notifyDataSetChanged();
				return;
			}
			info.setText("Searching…");
			ad.notifyDataSetChanged();
			final File root = project;
			try {
				io.execute(() -> {
					final ArrayList<Fs.Hit> res = Fs.searchFiltered(root, p, ff, 1000);
					main.post(() -> {
						if (my != gen[0] || destroyed || !d.isShowing()) return;
						hits.clear();
						hits.addAll(res);
						info.setText(hits.size() + (hits.size() >= 1000 ? "+" : "") + " matches in " + Fs.filesWithHits(hits).size() + " files"
								+ (ff.trim().length() > 0 ? " (filtered)" : ""));
						ad.notifyDataSetChanged();
					});
				});
			} catch (Exception ignored) {
			}
		};
		// re-run when an option flips, and as you type (debounced)
		for (TextView t : new TextView[]{rx, cs, wd, cur}) t.setTag(run[0]);
		final Runnable debounced = () -> run[0].run();
		TextWatcher tw = new TextWatcher() {
			public void beforeTextChanged(CharSequence s, int a, int b, int e) {
			}

			public void onTextChanged(CharSequence s, int a, int b, int e) {
				main.removeCallbacks(debounced);
				main.postDelayed(debounced, 300);
			}

			public void afterTextChanged(Editable e) {
			}
		};
		find.addTextChangedListener(tw);
		fileFilter.addTextChangedListener(tw);
		repl.addTextChangedListener(new TextWatcher() {
			public void beforeTextChanged(CharSequence s, int a, int b, int e) {}
			public void onTextChanged(CharSequence s, int a, int b, int e) { ad.notifyDataSetChanged(); }
			public void afterTextChanged(Editable e) {}
		});
		final java.util.HashMap<File, String> undoSnapshot = new java.util.HashMap<File, String>();
		LinearLayout btns = new LinearLayout(act);
		btns.setGravity(Gravity.END);
		btns.setPadding(dp(8), 0, dp(8), dp(4));
		final TextView undoReplBtn = textBtn("Undo replace", false, v -> {
			if (undoSnapshot.isEmpty()) return;
			ArrayList<File> restored = new ArrayList<File>(undoSnapshot.keySet());
			for (java.util.Map.Entry<File, String> en : undoSnapshot.entrySet()) {
				Fs.write(en.getKey(), en.getValue());
			}
			undoSnapshot.clear();
			v.setVisibility(View.GONE);
			reloadDocsFromDisk(restored);
			toast("Restored " + restored.size() + " file(s)");
			run[0].run();
		});
		undoReplBtn.setVisibility(View.GONE);
		btns.addView(undoReplBtn);
		btns.addView(textBtn("Replace all", true, v -> {
			if (hits.isEmpty()) {
				toast("Nothing to replace");
				return;
			}
			final Pattern p;
			try {
				p = Fs.pattern(find.getText().toString(), rx.isSelected(), cs.isSelected(), wd.isSelected());
			} catch (Exception ex) {
				toast("Invalid pattern");
				return;
			}
			final ArrayList<File> files = Fs.filesWithHits(hits);
			final String rep = repl.getText().toString();
			final boolean isRx = rx.isSelected();
			confirm("Replace " + hits.size() + " matches in " + files.size() + " files?", "Replace", () -> {
				saveAll(false);
				undoSnapshot.clear();
				for (File f : files) undoSnapshot.put(f, Fs.read(f));
				io.execute(() -> {
					int n = 0;
					for (File f : files) n += Fs.replaceInFile(f, p, rep, isRx);
					final int total = n;
					main.post(() -> {
						if (destroyed) return;
						reloadDocsFromDisk(files);
						undoReplBtn.setVisibility(total > 0 ? View.VISIBLE : View.GONE);
						toast("Replaced " + total);
						run[0].run();
					});
				});
			});
		}));
		c.addView(btns);
		c.addView(info);
		c.addView(lv, new LinearLayout.LayoutParams(-1, 0, 1f));
		lv.setOnItemClickListener((p, v, pos, id) -> {
			Fs.Hit h = hits.get(pos);
			d.dismiss();
			openFile(h.file);
			if (pane() != null && pane().doc != null) pane().ed.jumpTo(h.line, h.col, h.len);
		});
		find.setOnEditorActionListener((v, a, e) -> {
			run[0].run();
			return true;
		});
		fileFilter.setOnEditorActionListener((v, a, e) -> {
			run[0].run();
			return true;
		});
		d.setContentView(c);
		if (d.getWindow() != null) {
			d.getWindow().setLayout(-1, -1);
			d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
		}
		d.show();
		if (find.getText().length() > 0) run[0].run();
	}

	private void reloadDocsFromDisk(ArrayList<File> files) {
		for (Doc d : docs) {
			if (!files.contains(d.file)) continue;
			d.text = Fs.read(d.file);
			d.dirty = false;
			d.undo.clear();
			for (Pane p : panes) if (p != null && p.doc == d) p.ed.load(d);
		}
		refreshTabs();
		updateStatus();
	}

	// ------------------------------------------------------------------ preview (fullscreen)

	private void runPreview() {
		if (project == null) return;
		Pane xp = pane();
		if (xp != null && xp.doc != null && XmlPreview.isXml(xp.doc.name())) {
			toggleXml();
			return;
		}
		if (xp != null && xp.doc != null && xp.doc.name().toLowerCase(Locale.ROOT).endsWith(".kt")
				&& ComposePreviewUi.hasComposable(xp.ed.getText().toString())) {
			openComposePreview();
			return;
		}
		if (!GitHubBuild.isGradleProject(project) && xp != null && xp.doc != null && ConsoleRunner.isRunnableConsoleFile(xp.doc.file)) {
			saveAll(false);
			ConsoleRunner.runInSheet(act, th, project, xp.doc.file, this::openBuildTools);
			return;
		}
		saveAll(false);
		File f = null;
		Pane cp = pane();
		Doc d = cp == null ? null : cp.doc;
		if (d != null && d.name().toLowerCase(Locale.ROOT).endsWith(".html")) f = d.file;
		else if (new File(project, "index.html").exists()) f = new File(project, "index.html");
		if (f == null) {
			toast("No index.html or open .html file to preview");
			return;
		}
		screen = 2;
		final File target = f;
		full = new PreviewView(act, th);
		LinearLayout c = new LinearLayout(act);
		c.setOrientation(LinearLayout.VERTICAL);
		final TextView con = chip("Console", false, null), vp = chip("Mobile", false, null), insp = chip("Inspect", false, null);
		con.setOnClickListener(v -> full.toggleConsole());
		vp.setOnClickListener(v -> vp.setText(full.toggleDesktop() ? "Desktop" : "Mobile"));
		insp.setOnClickListener(v -> full.toggleInspector(PreviewView.TAB_DOM));
		LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
		cl.rightMargin = dp(6);
		con.setLayoutParams(cl);
		vp.setLayoutParams(cl);
		insp.setLayoutParams(cl);
		c.addView(topBar(f.getName(), "Preview", iconBtn(Ic.REFRESH, v -> full.reload()), vp, insp, con, iconBtn(Ic.CLOSE, v -> closePreview())));
		c.addView(divider());
		full.setOnErrors(() -> {
			con.setText(full.errorCount() > 0 ? "Console · " + full.errorCount() : "Console");
			if (full.errorCount() > 0) con.setTextColor(th.error);
		});
		c.addView(full, new LinearLayout.LayoutParams(-1, 0, 1f));
		setPage(c);
		full.load(target);
	}

	private void closePreview() {
		if (full != null) {
			full.destroy();
			full = null;
		}
		showWorkspace();
	}

	// ------------------------------------------------------------------ settings

	private HorizontalScrollView hseg(final String[] opts, int sel, final IntCb cb) {
		HorizontalScrollView hs = new HorizontalScrollView(act);
		hs.setHorizontalScrollBarEnabled(false);
		hs.addView(segmented(opts, sel, cb));
		return hs;
	}

	private LinearLayout segmented(final String[] opts, int sel, final IntCb cb) {
		final LinearLayout row = new LinearLayout(act);
		final ArrayList<TextView> chips = new ArrayList<TextView>();
		for (int i = 0; i < opts.length; i++) {
			final int idx = i;
			TextView ch = chip(opts[i], i == sel, v -> {
				for (int k = 0; k < chips.size(); k++) styleChip(chips.get(k), k == idx);
				cb.run(idx);
			});
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(6);
			chips.add(ch);
			row.addView(ch, lp);
		}
		return row;
	}

	private CheckBox sw(String label, boolean on) {
		CheckBox b = new CheckBox(act);
		b.setText(label);
		b.setTextColor(th.fg);
		b.setTextSize(14);
		b.setMinimumHeight(dp(44));
		b.setChecked(on);
		if (Build.VERSION.SDK_INT >= 21) b.setButtonTintList(ColorStateList.valueOf(th.accent));
		b.setPadding(dp(8), dp(6), dp(4), dp(6));
		return b;
	}

	private static long clearKotlinDexCacheDirs(Context ctx) {
		BuildToolsPaths paths = BuildToolsPaths.from(ctx);
		if (paths.extractedDir == null || !paths.extractedDir.isDirectory()) return 0;
		File[] children = paths.extractedDir.listFiles();
		if (children == null) return 0;
		long freed = 0;
		for (File child : children) {
			if (child.getName().startsWith("kotlinc-dex-")) {
				freed += BuildToolsPaths.dirSize(child);
				deleteDirTree(child);
			}
		}
		return freed;
	}

	private static long kotlinDexCacheBytes(Context ctx) {
		BuildToolsPaths paths = BuildToolsPaths.from(ctx);
		if (paths.extractedDir == null || !paths.extractedDir.isDirectory()) return 0;
		File[] children = paths.extractedDir.listFiles();
		if (children == null) return 0;
		long bytes = 0;
		for (File child : children) {
			if (child.getName().startsWith("kotlinc-dex-")) bytes += BuildToolsPaths.dirSize(child);
		}
		return bytes;
	}

	private static void deleteDirTree(File f) {
		if (f == null || !f.exists()) return;
		File[] cs = f.listFiles();
		if (cs != null) for (File c : cs) deleteDirTree(c);
		f.delete();
	}

	private static int indexOfString(String[] arr, String val, int defIdx) {
		if (val == null) return defIdx;
		for (int i = 0; i < arr.length; i++) if (arr[i].equals(val)) return i;
		return defIdx;
	}

	private static int indexOfInt(int[] arr, int val, int defIdx) {
		for (int i = 0; i < arr.length; i++) if (arr[i] == val) return i;
		return defIdx;
	}

	private void settingsDialog() {
		LinearLayout c = new LinearLayout(act);
		c.setOrientation(LinearLayout.VERTICAL);

		final int[] themeSel = {prefs.theme};
		final int[] fam = {prefs.fontFamily};
		final int[] densitySel = {prefs.uiDensity};
		final int[] lsSel = {prefs.lineSpacingIdx};
		final int[] tab = {prefs.tabSize == 2 ? 0 : prefs.tabSize == 8 ? 2 : 1};
		final int[] jvmSel = {indexOfString(VPrefs.JVM_TARGETS, prefs.kotlinJvmTarget, 0)};
		final int[] delaySel = {indexOfInt(VPrefs.AUTOSAVE_DELAYS, prefs.autoSaveDelayMs, 1)};

		// Live theme & typography preview card
		c.addView(sectionLabel("Live theme & font preview"));
		final LinearLayout previewCard = new LinearLayout(act);
		previewCard.setOrientation(LinearLayout.VERTICAL);
		previewCard.setPadding(dp(12), dp(10), dp(12), dp(10));
		final TextView previewBadge = tv("", 11, th.muted);
		previewBadge.setTypeface(Typeface.DEFAULT_BOLD);
		previewBadge.setPadding(0, 0, 0, dp(6));
		final TextView previewCode = tv("", Math.max(10, prefs.fontSize), th.fg);
		previewCard.addView(previewBadge);
		previewCard.addView(previewCode);
		LinearLayout.LayoutParams pvp = new LinearLayout.LayoutParams(-1, -2);
		pvp.bottomMargin = dp(6);
		c.addView(previewCard, pvp);

		final CheckBox rb = sw("Rainbow bracket colors", prefs.rainbowBrackets);

		final Runnable refreshPreview = () -> {
			VTheme pt = VTheme.get(themeSel[0]);
			previewCard.setBackground(previewBg(pt));
			previewBadge.setText(pt.name + "  ·  " + VPrefs.FONTS[fam[0]] + "  ·  " + VPrefs.LINE_SPACINGS[lsSel[0]] + "x");
			previewBadge.setTextColor(pt.muted);
			SpannableStringBuilder sb = new SpannableStringBuilder();
			String[] tokens = {
					"@Composable ", "fun ", "PocketCard", "(", "name", ": String", ") {\n",
					"    val ", "ok ", "= ", "name.trim()\n",
					"    // Pocket IDE preview\n",
					"}"
			};
			int[] tokCols = {
					pt.syn[Tok.ANN], pt.syn[Tok.KW], pt.syn[Tok.FUNC],
					rb.isChecked() ? pt.accent : pt.fg, pt.fg, pt.syn[Tok.TYPE],
					rb.isChecked() ? pt.warn : pt.fg,
					pt.syn[Tok.KW], pt.fg, pt.fg, pt.syn[Tok.STR],
					pt.syn[Tok.COM],
					rb.isChecked() ? pt.warn : pt.fg
			};
			for (int i = 0; i < tokens.length; i++) {
				int st = sb.length();
				sb.append(tokens[i]);
				sb.setSpan(new ForegroundColorSpan(tokCols[i]), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
			}
			previewCode.setText(sb);
			Typeface tf;
			switch (fam[0]) {
				case 1: tf = Typeface.create("serif-monospace", Typeface.NORMAL); break;
				case 2: tf = Typeface.create("sans-serif-monospace", Typeface.NORMAL); break;
				case 3: tf = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); break;
				default: tf = Typeface.MONOSPACE;
			}
			previewCode.setTypeface(tf);
			previewCode.setLineSpacing(0f, VPrefs.LINE_SPACINGS[lsSel[0]]);
		};

		c.addView(sectionLabel("Theme & interface"));
		final ArrayList<LinearLayout> cards = new ArrayList<LinearLayout>();
		HorizontalScrollView ths = new HorizontalScrollView(act);
		ths.setHorizontalScrollBarEnabled(false);
		LinearLayout trow = new LinearLayout(act);
		for (int i = 0; i < VTheme.ALL.length; i++) {
			final int idx = i;
			VTheme t = VTheme.ALL[i];
			LinearLayout card = new LinearLayout(act);
			card.setOrientation(LinearLayout.VERTICAL);
			card.setMinimumHeight(dp(48));
			card.setPadding(dp(8), dp(8), dp(8), dp(6));
			LinearLayout prev = new LinearLayout(act);
			prev.setOrientation(LinearLayout.VERTICAL);
			prev.setBackground(previewBg(t));
			prev.setPadding(dp(8), dp(8), dp(8), dp(8));
			int[] cols = {t.syn[Tok.KW], t.syn[Tok.STR], t.syn[Tok.FUNC], t.syn[Tok.COM]};
			int[] ws = {38, 54, 30, 46};
			for (int k = 0; k < cols.length; k++) {
				View bar = new View(act);
				bar.setBackground(rounded(cols[k], 2));
				LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(ws[k]), dp(4));
				bp.bottomMargin = dp(5);
				prev.addView(bar, bp);
			}
			card.addView(prev, new LinearLayout.LayoutParams(dp(88), -2));
			TextView nm = tv(t.name, 11, th.fg);
			nm.setSingleLine(true);
			nm.setGravity(Gravity.CENTER);
			nm.setPadding(0, dp(5), 0, 0);
			card.addView(nm, new LinearLayout.LayoutParams(dp(88), -2));
			card.setOnClickListener(v -> {
				themeSel[0] = idx;
				for (int k = 0; k < cards.size(); k++) cards.get(k).setBackground(rounded(k == idx ? ((th.accent & 0x00FFFFFF) | 0x44000000) : Color.TRANSPARENT, 12));
				refreshPreview.run();
			});
			cards.add(card);
			trow.addView(card);
		}
		for (int k = 0; k < cards.size(); k++) cards.get(k).setBackground(rounded(k == themeSel[0] ? ((th.accent & 0x00FFFFFF) | 0x44000000) : Color.TRANSPARENT, 12));
		ths.addView(trow);
		c.addView(ths);

		TextView densLabel = tv("UI density", 13, th.muted);
		densLabel.setPadding(0, dp(10), 0, dp(4));
		c.addView(densLabel);
		c.addView(hseg(VPrefs.DENSITIES, densitySel[0], i -> densitySel[0] = i));

		c.addView(sectionLabel("Typography & indent"));
		c.addView(hseg(VPrefs.FONTS, prefs.fontFamily, i -> {
			fam[0] = i;
			refreshPreview.run();
		}));
		final TextView sizeL = tv("Font size: " + prefs.fontSize + "sp", 13, th.muted);
		sizeL.setPadding(0, dp(10), 0, dp(2));
		c.addView(sizeL);
		final SeekBar size = new SeekBar(act);
		size.setMax(16);
		size.setProgress(prefs.fontSize - 8);
		if (Build.VERSION.SDK_INT >= 21) {
			size.setProgressTintList(ColorStateList.valueOf(th.accent));
			size.setThumbTintList(ColorStateList.valueOf(th.accent));
		}
		size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
			public void onProgressChanged(SeekBar s, int p, boolean u) {
				int spVal = p + 8;
				sizeL.setText("Font size: " + spVal + "sp");
				previewCode.setTextSize(Math.max(10, Math.min(18, spVal)));
			}

			public void onStartTrackingTouch(SeekBar s) {
			}

			public void onStopTrackingTouch(SeekBar s) {
			}
		});
		c.addView(size);

		TextView lsLabel = tv("Line spacing", 13, th.muted);
		lsLabel.setPadding(0, dp(8), 0, dp(4));
		c.addView(lsLabel);
		c.addView(hseg(new String[]{"1.0x Tight", "1.15x Default", "1.3x Relaxed", "1.45x Airy"}, lsSel[0], i -> {
			lsSel[0] = i;
			refreshPreview.run();
		}));

		TextView tabLabel = tv("Indent width", 13, th.muted);
		tabLabel.setPadding(0, dp(10), 0, dp(4));
		c.addView(tabLabel);
		c.addView(hseg(new String[]{"2 spaces", "4 spaces", "8 spaces"}, tab[0], i -> tab[0] = i));

		c.addView(sectionLabel("Editor behavior"));
		final CheckBox wrap = sw("Word wrap", prefs.wrap),
				ln = sw("Line numbers", prefs.lineNumbers),
				al = sw("Highlight active line", prefs.activeLine),
				br = sw("Bracket pair matching", prefs.brackets),
				shdr = sw("Sticky scope header while scrolling", prefs.stickyHeader),
				em = sw("Error scrollbar & gutter marks", prefs.errorMarks),
				cf = sw("Code folding gutter", prefs.codeFolding),
				ac = sw("Auto-close brackets & quotes", prefs.autoClose),
				tt = sw("Trim trailing whitespace on save", prefs.trimTrailing);
		rb.setOnCheckedChangeListener((v, checked) -> refreshPreview.run());
		for (CheckBox b : new CheckBox[]{wrap, ln, al, br, rb, shdr, em, cf, ac, tt}) c.addView(b);

		c.addView(sectionLabel("Autocomplete & diagnostics"));
		final CheckBox asug = sw("Live code autocomplete suggestions", prefs.autoSuggest),
				fsug = sw("Floating autocomplete popup near cursor", prefs.floatingSuggest),
				aimp = sw("Auto-import Java & Kotlin classes", prefs.autoImport),
				phint = sw("Parameter hints & quick docs", prefs.paramHints),
				qfix = sw("Quick-fix lightbulb on error lines", prefs.quickFixBulb),
				ldiag = sw("Real-time syntax diagnostics", prefs.liveDiagnostics);
		for (CheckBox b : new CheckBox[]{asug, fsug, aimp, phint, qfix, ldiag}) c.addView(b);

		c.addView(sectionLabel("Kotlin & compiler engine"));
		TextView jvmLabel = tv("Kotlin JVM target", 13, th.muted);
		jvmLabel.setPadding(0, dp(4), 0, dp(4));
		c.addView(jvmLabel);
		c.addView(hseg(new String[]{"Auto (Gradle)", "Java 1.8", "Java 11", "Java 17"}, jvmSel[0], i -> jvmSel[0] = i));
		final CheckBox ksafe = sw("Low-memory safe mode for Kotlin & D8/R8 (recommended)", prefs.kotlinSafeMode);
		c.addView(ksafe);

		long dexBytes = kotlinDexCacheBytes(act);
		final LinearLayout cacheCard = new LinearLayout(act);
		cacheCard.setOrientation(LinearLayout.VERTICAL);
		cacheCard.setMinimumHeight(dp(48));
		cacheCard.setBackground(ripple(th.surface, 12));
		cacheCard.setPadding(dp(12), dp(10), dp(12), dp(10));
		TextView cacheTitle = tv("Clear Kotlin DEX cache", 14, th.fg);
		cacheTitle.setTypeface(Typeface.DEFAULT_BOLD);
		final TextView cacheSub = tv(dexBytes > 0
				? "Cached ART compiler DEX: " + BuildToolsPaths.formatBytes(dexBytes) + " (tap to rebuild fresh)"
				: "No cached Kotlin DEX files right now", 12, th.muted);
		cacheCard.addView(cacheTitle);
		cacheCard.addView(cacheSub);
		cacheCard.setOnClickListener(v -> {
			long freed = clearKotlinDexCacheDirs(act);
			cacheSub.setText("Cache cleared (" + BuildToolsPaths.formatBytes(freed) + " freed)");
			toast(freed > 0 ? "Cleared Kotlin DEX cache (" + BuildToolsPaths.formatBytes(freed) + ")" : "Kotlin DEX cache is already empty");
		});
		LinearLayout.LayoutParams ccp = new LinearLayout.LayoutParams(-1, -2);
		ccp.topMargin = dp(6);
		c.addView(cacheCard, ccp);

		c.addView(sectionLabel("Workspace & session"));
		final CheckBox as = sw("Auto-save modified files", prefs.autoSave),
				rs = sw("Reopen last project and tabs", prefs.restoreSession),
				kr = sw("Show symbol key row", prefs.showKeys),
				mm = sw("Code outline minimap strip", prefs.showMinimap),
				kso = sw("Keep screen on while coding", prefs.keepScreenOn);
		c.addView(as);
		TextView delayLabel = tv("Auto-save delay", 13, th.muted);
		delayLabel.setPadding(0, dp(6), 0, dp(4));
		c.addView(delayLabel);
		c.addView(hseg(new String[]{"1.0s", "1.5s", "3.0s", "5.0s"}, delaySel[0], i -> delaySel[0] = i));
		for (CheckBox b : new CheckBox[]{rs, kr, mm, kso}) c.addView(b);

		refreshPreview.run();
		previewCode.setTextSize(Math.max(10, Math.min(18, prefs.fontSize)));

		final Sheet settingsSheet = new Sheet(act, th).title("Settings", "Theme, editor, autocomplete & compiler");

		TextView resetBtn = chip("Reset all settings to defaults", false, v -> {
			prefs.resetDefaults();
			th = prefs.vtheme();
			applyBars();
			refreshScreen();
			settingsSheet.dismiss();
			toast("Settings reset to Pocket IDE defaults");
		});
		resetBtn.setTextColor(th.error);
		LinearLayout.LayoutParams rbp = new LinearLayout.LayoutParams(-1, -2);
		rbp.topMargin = dp(12);
		c.addView(resetBtn, rbp);

		settingsSheet.add(c).buttons("Cancel", "Apply", () -> {
			prefs.theme = themeSel[0];
			prefs.uiDensity = densitySel[0];
			prefs.fontFamily = fam[0];
			prefs.fontSize = size.getProgress() + 8;
			prefs.lineSpacingIdx = lsSel[0];
			prefs.tabSize = tab[0] == 0 ? 2 : tab[0] == 2 ? 8 : 4;
			prefs.wrap = wrap.isChecked();
			prefs.lineNumbers = ln.isChecked();
			prefs.activeLine = al.isChecked();
			prefs.brackets = br.isChecked();
			prefs.rainbowBrackets = rb.isChecked();
			prefs.stickyHeader = shdr.isChecked();
			prefs.errorMarks = em.isChecked();
			prefs.codeFolding = cf.isChecked();
			prefs.autoClose = ac.isChecked();
			prefs.trimTrailing = tt.isChecked();
			prefs.autoSuggest = asug.isChecked();
			prefs.floatingSuggest = fsug.isChecked();
			prefs.autoImport = aimp.isChecked();
			prefs.paramHints = phint.isChecked();
			prefs.quickFixBulb = qfix.isChecked();
			prefs.liveDiagnostics = ldiag.isChecked();
			prefs.kotlinJvmTarget = VPrefs.JVM_TARGETS[jvmSel[0]];
			prefs.kotlinSafeMode = ksafe.isChecked();
			prefs.autoSave = as.isChecked();
			prefs.autoSaveDelayMs = VPrefs.AUTOSAVE_DELAYS[delaySel[0]];
			prefs.restoreSession = rs.isChecked();
			prefs.showKeys = kr.isChecked();
			prefs.showMinimap = mm.isChecked();
			prefs.keepScreenOn = kso.isChecked();
			prefs.save();
			th = prefs.vtheme();
			applyBars();
			refreshScreen();
			return true;
		}).show();
	}

	// ------------------------------------------------------------------ AI assistant

	private <T> T callMain(Callable<T> c) throws Exception {
		if (Looper.myLooper() == Looper.getMainLooper()) return c.call();
		FutureTask<T> f = new FutureTask<T>(c);
		main.post(f);
		return f.get();
	}

	private String aiContext() {
		Pane p = pane();
		if (p == null || p.doc == null) return "No file is open in the editor.";
		String s = "Active file: " + Fs.rel(project, p.doc.file);
		String sel = p.ed.selectedText();
		if (sel.length() > 0) s += "\nSelected text:\n" + (sel.length() > 3000 ? sel.substring(0, 3000) : sel);
		return s;
	}

	private SpannableStringBuilder diffText(String oldT, String newT) {
		SpannableStringBuilder sb = new SpannableStringBuilder();
		addDiff(sb, oldT, "- ", 0xFFE06C75);
		addDiff(sb, newT, "+ ", 0xFF7FC27F);
		return sb;
	}

	private void addDiff(SpannableStringBuilder sb, String t, String pre, int col) {
		if (t == null || t.length() == 0) return;
		String[] ls = t.split("\n", -1);
		int max = 40;
		for (int i = 0; i < Math.min(ls.length, max); i++) {
			int st = sb.length();
			sb.append(pre).append(ls[i]).append('\n');
			sb.setSpan(new ForegroundColorSpan(col), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		}
		if (ls.length > max) sb.append("… " + (ls.length - max) + " more lines\n");
	}

	private Agent agent() {
		if (agent == null) {
			agent = new Agent(prefs, new Agent.Host() {
				public File project() {
					return project;
				}

				public void log(final String role, final String text) {
					main.post(() -> aiAdd(role, text));
				}

				public void status(final String s) {
					main.post(() -> {
						if (aiStatus != null) aiStatus.setText(s);
					});
				}

				public void done() {
					main.post(() -> {
						aiBusy = false;
						aiSendIcon();
					});
				}

				public boolean confirm(final String path, final String oldT, final String newT, final boolean isNew) {
					if (aiAuto) return true;
					final CountDownLatch latch = new CountDownLatch(1);
					final boolean[] ok = {false};
					main.post(() -> {
						List<LocalGit.DiffLine> diffs = LocalGit.unifiedDiff(path, oldT == null ? "" : oldT, newT == null ? "" : newT);
						int adds = 0, dels = 0;
						for (LocalGit.DiffLine dl : diffs) {
							if (dl.kind == '+') adds++;
							else if (dl.kind == '-') dels++;
						}
						String sub = (isNew ? "Create new file" : "Proposed edit") + "  ·  +" + adds + " / -" + dels + " lines";
						final Sheet sh = new Sheet(act, th).title(path, sub);

						HorizontalScrollView hsv = new HorizontalScrollView(act);
						LinearLayout diffBox = new LinearLayout(act);
						diffBox.setOrientation(LinearLayout.VERTICAL);
						diffBox.setPadding(dp(10), dp(10), dp(10), dp(10));
						diffBox.setBackground(rounded(th.bg, 14));
						int green = 0xFF2EBD59;
						for (LocalGit.DiffLine dl : diffs) {
							TextView line = tv("", 12, th.fg);
							line.setTextSize(11.5f);
							line.setTypeface(Typeface.MONOSPACE);
							line.setPadding(dp(8), dp(2), dp(8), dp(2));
							if (dl.kind == '+') {
								line.setText("+ " + dl.text);
								line.setTextColor(green);
								line.setBackgroundColor((0x1A << 24) | (green & 0x00FFFFFF));
							} else if (dl.kind == '-') {
								line.setText("- " + dl.text);
								line.setTextColor(th.error);
								line.setBackgroundColor((0x1A << 24) | (th.error & 0x00FFFFFF));
							} else if (dl.kind == '@') {
								line.setText(dl.text);
								line.setTextColor(th.accent);
								line.setPadding(dp(8), dp(6), dp(8), dp(3));
							} else {
								line.setText("  " + dl.text);
								line.setTextColor(th.muted);
							}
							diffBox.addView(line, new LinearLayout.LayoutParams(-1, -2));
						}
						hsv.addView(diffBox);
						sh.add(hsv, 6);

						LinearLayout actRow = new LinearLayout(act);
						actRow.setGravity(Gravity.CENTER_VERTICAL);
						TextView rejectBtn = textBtn("Reject", false, v -> {
							ok[0] = false;
							sh.dismiss();
						});
						TextView allBtn = textBtn("Apply all", false, v -> {
							ok[0] = true;
							aiAuto = true;
							sh.dismiss();
						});
						TextView applyBtn = textBtn("Apply", true, v -> {
							ok[0] = true;
							sh.dismiss();
						});
						LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, -2, 1f);
						b1.rightMargin = dp(6);
						LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, -2, 1f);
						b2.rightMargin = dp(6);
						LinearLayout.LayoutParams b3 = new LinearLayout.LayoutParams(0, -2, 1f);
						actRow.addView(rejectBtn, b1);
						actRow.addView(allBtn, b2);
						actRow.addView(applyBtn, b3);
						sh.add(actRow, 10);
						sh.onClose(latch::countDown);
						sh.show();
					});
					try {
						latch.await();
					} catch (InterruptedException e) {
						return false;
					}
					return ok[0];
				}

				public void edited(final File f) {
					main.post(() -> {
						invalidateCache();
						ArrayList<File> l = new ArrayList<File>();
						l.add(f);
						reloadDocsFromDisk(l);
						refreshExplorer();
						refreshProjectSymbols();
					});
				}

				public String context() {
					try {
						return callMain(() -> aiContext());
					} catch (Exception e) {
						return "";
					}
				}
			}, act);
		}
		return agent;
	}

	private void openMcpHub() {
		McpSheetUi.show(act, th, project, () -> {
			if (screen == 0) showHome();
		});
	}

	private void openConsoleLogcat() {
		ConsoleSheetUi.show(act, th, io,
				prompt -> openAiWithPrompt(prompt, true),
				(fileName, line1Based) -> {
					if (project == null) return;
					File f = CrashDecoder.findProjectFile(project, fileName);
					if (f == null) {
						toast("File not found in project: " + fileName);
						return;
					}
					openFile(f);
					main.post(() -> {
						Pane cp = pane();
						if (cp != null && cp.doc != null) cp.ed.jumpTo(Math.max(1, line1Based), 0, 0);
					});
				});
	}

	private void runMcpToolSheet(final McpManager.AgentToolBinding b) {
		final Sheet sh = new Sheet(act, th).title(b.tool.name, b.server.name + " · Live MCP tool call");
		if (b.tool.description != null && !b.tool.description.trim().isEmpty()) {
			sh.message(b.tool.description.trim());
		}
		final EditText argsIn = sh.input("JSON arguments (e.g. {\"query\":\"kotlin\"})", "{}");
		argsIn.setTypeface(Typeface.MONOSPACE);
		argsIn.setSingleLine(false);
		argsIn.setMinLines(3);
		sh.add(argsIn, 6);
		sh.buttons("Cancel", "Run Tool", () -> {
			final String raw = argsIn.getText().toString().trim();
			toast("Calling " + b.tool.name + "…");
			io.execute(() -> {
				try {
					org.json.JSONObject args = raw.isEmpty() ? new org.json.JSONObject() : new org.json.JSONObject(raw);
					final String result = McpManager.callTool(b.server, b.tool.name, args);
					main.post(() -> showMcpResultSheet(b.tool.name, result));
				} catch (Exception e) {
					final String err = e.getMessage() == null ? e.toString() : e.getMessage();
					main.post(() -> showMcpResultSheet(b.tool.name + " (Error)", err));
				}
			});
			return true;
		}).show();
	}

	private void showMcpResultSheet(String title, final String text) {
		final Sheet rs = new Sheet(act, th).title(title, "MCP tool output");
		TextView out = tv(text == null ? "" : text, 12, th.fg);
		out.setTypeface(Typeface.MONOSPACE);
		out.setTextIsSelectable(true);
		out.setPadding(dp(12), dp(10), dp(12), dp(10));
		out.setBackground(rounded(th.bg, 12));
		rs.add(out, 4);
		Pane cp = pane();
		if (cp != null && cp.doc != null) {
			rs.action(Ic.CODE, "Insert in active file", "Paste tool output at current cursor", false,
					() -> cp.ed.insert(text == null ? "" : text));
		}
		rs.buttons("Close", "Copy", () -> {
			copyText("MCP Output", text == null ? "" : text);
			return true;
		}).show();
	}

	private void aiSendIcon() {
		if (aiSend != null) aiSend.setImageDrawable(new Ic(aiBusy ? Ic.CLOSE : Ic.PLAY, th.onAccent));
	}

	private View aiBubble(String role, final String text) {
		LinearLayout wrap = new LinearLayout(act);
		wrap.setOrientation(LinearLayout.VERTICAL);
		TextView t = tv(text, role.equals("tool") ? 12 : 14, th.fg);
		t.setTextIsSelectable(true);
		t.setLineSpacing(0, 1.15f);
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
		lp.setMargins(0, dp(4), 0, dp(4));
		if (role.equals("user")) {
			GradientDrawable bg = rounded((th.accent & 0x00FFFFFF) | 0x33000000, 16);
			bg.setStroke(Math.max(1, dp(1)), (th.accent & 0x00FFFFFF) | 0x66000000);
			t.setBackground(bg);
			t.setPadding(dp(13), dp(10), dp(13), dp(10));
			lp.gravity = Gravity.END;
			lp.leftMargin = dp(38);
		} else if (role.equals("tool")) {
			t.setText("› " + text);
			t.setTypeface(Typeface.MONOSPACE);
			t.setTextColor(th.muted);
			t.setPadding(dp(10), dp(3), dp(10), dp(3));
		} else if (role.equals("err")) {
			GradientDrawable bg = rounded(th.surface, 14);
			bg.setStroke(Math.max(1, dp(1)), th.error);
			t.setTextColor(th.error);
			t.setBackground(bg);
			t.setPadding(dp(13), dp(10), dp(13), dp(10));
			t.setOnLongClickListener(v -> {
				copyText("AI error", text);
				return true;
			});
		} else if (role.equals("info")) {
			t.setTextColor(th.muted);
			t.setBackground(rounded(th.surface, 14));
			t.setPadding(dp(12), dp(9), dp(12), dp(9));
		} else {
			t.setBackground(rounded(th.surface, 16));
			t.setPadding(dp(13), dp(10), dp(13), dp(10));
			lp.rightMargin = dp(20);
			t.setOnLongClickListener(v -> {
				copyText("AI response", text);
				return true;
			});
		}
		wrap.addView(t);
		wrap.setLayoutParams(lp);
		return wrap;
	}

	private void aiAdd(String role, String text) {
		aiLog.add(new String[]{role, text});
		if (aiList == null) return;
		aiList.addView(aiBubble(role, text));
		if (aiScroll != null) aiScroll.post(() -> aiScroll.fullScroll(View.FOCUS_DOWN));
	}

	private void openAiWithPrompt(String prompt, boolean autoSend) {
		if (project == null || prompt == null || prompt.trim().length() == 0) return;
		if (aiDlg == null || !aiDlg.isShowing()) aiPanel();
		if (autoSend) {
			aiSubmit(prompt);
		} else if (aiInputBox != null) {
			aiInputBox.setText(prompt);
			aiInputBox.setSelection(aiInputBox.getText().length());
			aiInputBox.requestFocus();
		}
	}

	private void aiSubmit(String text) {
		if (aiBusy) {
			if (agent != null) agent.cancel();
			if (aiStatus != null) {
				aiStatus.setVisibility(View.VISIBLE);
				aiStatus.setText("Stopping…");
			}
			return;
		}
		if (text.trim().length() == 0) return;
		if (prefs.aiKey.trim().length() == 0 || prefs.aiModel.trim().length() == 0) {
			toast("Set API key and model first");
			aiSettings();
			return;
		}
		saveAll(false);
		aiAdd("user", text.trim());
		aiBusy = true;
		if (aiStatus != null) aiStatus.setVisibility(View.VISIBLE);
		aiSendIcon();
		final Agent a = agent();
		a.cancelled = false;
		final String t = text.trim();
		aiThread = new Thread(() -> a.run(t));
		aiThread.start();
	}

	private void aiPanel() {
		if (project == null) return;
		if (aiDlg != null && aiDlg.isShowing()) return;
		final Dialog d = new Dialog(act, th.light ? android.R.style.Theme_DeviceDefault_Light_Dialog_NoActionBar : android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
		aiDlg = d;
		LinearLayout c = new LinearLayout(act);
		c.setOrientation(LinearLayout.VERTICAL);
		paintBackdrop(c, th.bg);
		TextView keepT = titleView, keepS = subView;
		c.addView(topBar("Pocket IDE Agent", prefs.aiModel.length() == 0 ? "No model selected — tap gear to configure"
						: prefs.aiModel + "  ·  MCP " + McpManager.enabledCount(act) + " (" + McpManager.totalToolCount(act) + " tools)",
				iconBtn(Ic.PLUS, v -> {
					if (aiBusy) {
						toast("Wait for the current task or stop it");
						return;
					}
					agent = null;
					aiLog.clear();
					if (aiList != null) aiList.removeAllViews();
					aiList.addView(aiBubble("info", "New session started. Ask me to read, search, edit files, or invoke connected MCP tools."));
				}), iconBtn(Ic.PLUG, v -> openMcpHub()), iconBtn(Ic.GEAR, v -> aiSettings()), iconBtn(Ic.CLOSE, v -> d.dismiss())));
		titleView = keepT;
		subView = keepS;
		c.addView(divider());

		aiScroll = new ScrollView(act);
		aiList = new LinearLayout(act);
		aiList.setOrientation(LinearLayout.VERTICAL);
		aiList.setPadding(dp(12), dp(10), dp(12), dp(10));
		aiScroll.addView(aiList);
		c.addView(aiScroll, new LinearLayout.LayoutParams(-1, 0, 1f));
		if (aiLog.isEmpty()) {
			aiList.addView(aiBubble("info", "I can inspect files, diagnose Problems or Logcat errors, call connected MCP servers (" + McpManager.totalToolCount(act) + " tools), and propose unified diffs before editing."));
		}
		for (String[] m : aiLog) aiList.addView(aiBubble(m[0], m[1]));

		aiStatus = tv("", 12, th.accent);
		aiStatus.setPadding(dp(14), dp(6), dp(14), dp(6));
		aiStatus.setBackground(rounded((th.accent & 0x00FFFFFF) | 0x1A000000, 12));
		LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(-1, -2);
		stLp.setMargins(dp(12), dp(4), dp(12), dp(2));
		aiStatus.setLayoutParams(stLp);
		aiStatus.setVisibility(aiBusy ? View.VISIBLE : View.GONE);
		c.addView(aiStatus);

		final EditText in = new EditText(act);
		aiInputBox = in;
		HorizontalScrollView hs = new HorizontalScrollView(act);
		hs.setHorizontalScrollBarEnabled(false);
		LinearLayout chips = new LinearLayout(act);
		chips.setPadding(dp(12), dp(6), dp(12), dp(6));

		Pane activePane = pane();
		if (activePane != null && activePane.doc != null && !activePane.ed.issues().isEmpty()) {
			final ArrayList<Diag.Issue> curIssues = new ArrayList<Diag.Issue>(activePane.ed.issues());
			final Doc curDoc = activePane.doc;
			TextView fixDiag = chip("Fix Problems (" + curIssues.size() + ")", true, v -> aiSubmit(formatDiagPrompt(curDoc, curIssues)));
			LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-2, -2);
			flp.rightMargin = dp(6);
			chips.addView(fixDiag, flp);
		}
		TextView attachLog = chip("Attach Logcat", false, v -> io.execute(() -> {
			ArrayList<ConsoleLog.Entry> logs = ConsoleLog.readLogcat(120);
			String prompt = ConsoleSheetUi.formatAiPrompt(logs, "Logcat", 'W', "");
			if (prompt == null) prompt = ConsoleSheetUi.formatAiPrompt(ConsoleLog.snapshotConsole(), "IDE Console", 'A', "");
			final String finalPrompt = prompt;
			main.post(() -> {
				if (finalPrompt == null) toast("No recent Logcat warnings or errors");
				else {
					in.setText(finalPrompt);
					in.setSelection(in.getText().length());
				}
			});
		}));
		LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-2, -2);
		llp.rightMargin = dp(6);
		chips.addView(attachLog, llp);

		String[][] qs = {{"Explain file", "Explain the active file briefly."}, {"Find bugs", "Review the active file for bugs and fix them."},
				{"Add comments", "Add short helpful comments to the active file."}};
		for (final String[] q : qs) {
			TextView ch = chip(q[0], false, v -> {
				in.setText(q[1]);
				in.setSelection(in.getText().length());
			});
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(6);
			chips.addView(ch, lp);
		}
		final TextView auto = toggle("Auto-accept edits", aiAuto);
		auto.setOnClickListener(v -> {
			aiAuto = !aiAuto;
			styleChip(auto, aiAuto);
		});
		TextView mcpChip = chip("MCP (" + McpManager.enabledCount(act) + ")", McpManager.enabledCount(act) > 0, v -> openMcpHub());
		TextView undo = chip("Undo last edit", false, v -> toast(agent().undoLast()));
		LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(-2, -2);
		l2.rightMargin = dp(6);
		chips.addView(mcpChip, l2);
		chips.addView(auto, l2);
		chips.addView(undo, l2);
		hs.addView(chips);
		c.addView(hs);

		LinearLayout row = new LinearLayout(act);
		row.setGravity(Gravity.BOTTOM);
		row.setPadding(dp(12), dp(4), dp(12), dp(10));
		in.setHint("Ask the assistant…");
		in.setHintTextColor(th.muted);
		in.setTextColor(th.fg);
		in.setTextSize(15);
		in.setMaxLines(5);
		in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
		in.setBackground(rounded(th.surface, 20));
		in.setPadding(dp(14), dp(10), dp(14), dp(10));
		row.addView(in, new LinearLayout.LayoutParams(0, -2, 1f));
		aiSend = new ImageView(act);
		aiSend.setScaleType(ImageView.ScaleType.FIT_CENTER);
		aiSend.setPadding(dp(11), dp(11), dp(11), dp(11));
		aiSend.setBackground(ripple(th.accent, 22));
		LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(dp(44), dp(44));
		sl.leftMargin = dp(8);
		row.addView(aiSend, sl);
		aiSendIcon();
		aiSend.setOnClickListener(v -> {
			String t = in.getText().toString();
			if (aiBusy || t.trim().length() > 0) {
				in.setText("");
				aiSubmit(t);
			}
		});
		c.addView(row);

		d.setContentView(c);
		d.setOnDismissListener(x -> {
			aiDlg = null;
			aiList = null;
			aiScroll = null;
			aiStatus = null;
			aiInputBox = null;
			aiSend = null;
		});
		if (d.getWindow() != null) {
			d.getWindow().setLayout(-1, -1);
			d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
		}
		d.show();
		aiScroll.post(() -> aiScroll.fullScroll(View.FOCUS_DOWN));
	}

	private void aiSettings() {
		LinearLayout c = new LinearLayout(act);
		c.setOrientation(LinearLayout.VERTICAL);
		final EditText base = input("Base URL");
		base.setText(prefs.aiBase);
		final EditText key = input("API key");
		key.setText(prefs.aiKey);
		key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
		final EditText model = input("Model id");
		model.setText(prefs.aiModel);
		final java.util.HashMap<String, String> keys = new java.util.HashMap<String, String>();
		c.addView(sectionLabel("Provider"));
		HorizontalScrollView hs = new HorizontalScrollView(act);
		hs.setHorizontalScrollBarEnabled(false);
		LinearLayout pr = new LinearLayout(act);
		String[][] presets = {{"OpenRouter", "https://openrouter.ai/api/v1"}, {"Gemini", "https://generativelanguage.googleapis.com/v1beta"},
				{"Groq", "https://api.groq.com/openai/v1"}, {"DeepSeek", "https://api.deepseek.com"}};
		for (final String[] ps : presets) {
			TextView ch = chip(ps[0], false, v -> {
				keys.put(VPrefs.hostOf(base.getText().toString()), Agent.cleanKey(key.getText().toString()));
				base.setText(ps[1]);
				String nk = keys.get(VPrefs.hostOf(ps[1]));
				key.setText(nk != null ? nk : prefs.keyFor(ps[1]));
				if (ps[0].equals("Gemini")) model.setText("gemini-flash-latest");
				else if (ps[0].equals("DeepSeek")) model.setText("deepseek-chat");
			});
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(6);
			pr.addView(ch, lp);
		}
		hs.addView(pr);
		c.addView(hs);
		LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-1, -2);
		fl.topMargin = dp(8);
		c.addView(base, fl);
		c.addView(sectionLabel("API key (stays on this phone)"));
		c.addView(key);
		c.addView(sectionLabel("Model"));
		c.addView(model);
		TextView pick = textBtn("Pick from list (OpenRouter: free + tool-capable only)", false, v -> {
			toast("Loading models…");
			final String b = base.getText().toString().trim(), k = key.getText().toString().trim();
			new Thread(() -> {
				try {
					final ArrayList<String> ids = Agent.listModels(b, k);
					main.post(() -> {
						if (ids.isEmpty()) {
							toast("No models returned");
							return;
						}
						dlg("Pick model (" + ids.size() + ")").setItems(ids.toArray(new String[0]), (x, w) -> model.setText(ids.get(w))).show();
					});
				} catch (final Exception ex) {
					main.post(() -> toast("Failed: " + ex.getMessage()));
				}
			}).start();
		});
		c.addView(pick);
		final TextView verdict = tv("", 11, th.muted);
		verdict.setTypeface(Typeface.MONOSPACE);
		verdict.setTextIsSelectable(true);
		verdict.setPadding(dp(14), dp(4), dp(14), 0);
		TextView test = textBtn("Network check (tests key, DNS and connection)", false, v -> {
			verdict.setTextColor(th.muted);
			verdict.setText("Checking…");
			final String b = base.getText().toString().trim(), k = key.getText().toString(), m = model.getText().toString().trim();
			new Thread(() -> {
				final String res = Agent.diagnose(act, b, k, m);
				main.post(() -> {
					verdict.setTextColor(res.contains("RESULT: ready") ? 0xFF3DDC84 : th.fg);
					verdict.setText(res);
				});
			}).start();
		});
		c.addView(test);
		c.addView(verdict);
		c.addView(sectionLabel("MCP Servers & Tools"));
		TextView mcpRow = textBtn("MCP Studio (" + McpManager.enabledCount(act) + " active · " + McpManager.totalToolCount(act) + " tools): add URLs or JSON configs", false, v -> openMcpHub());
		c.addView(mcpRow);
		c.addView(sectionLabel("Backup providers"));
		TextView bk = textBtn("Backup providers (" + prefs.aiBackups().size() + "): used automatically when this one fails", false, v -> aiBackups());
		c.addView(bk);
		TextView usage = tv(aiUsageText(), 11, th.muted);
		usage.setPadding(dp(14), dp(2), dp(14), 0);
		c.addView(usage);
		TextView note = tv("If chat fails, tap Network check: it shows whether permission, DNS, the connection or the key is the problem. Pick a model that supports tool calling. Gemini keys: aistudio.google.com/apikey", 12, th.muted);
		note.setPadding(0, dp(10), 0, 0);
		c.addView(note);
		ScrollView sv = new ScrollView(act);
		sv.addView(c);
		dlg("AI settings").setView(pad(sv)).setPositiveButton("Save", (d, w) -> {
			prefs.aiBase = base.getText().toString().trim();
			prefs.aiKey = Agent.cleanKey(key.getText().toString());
			prefs.aiModel = model.getText().toString().trim();
			keys.put(VPrefs.hostOf(prefs.aiBase), prefs.aiKey);
			for (java.util.Map.Entry<String, String> e : keys.entrySet()) prefs.rememberKey(e.getKey(), e.getValue());
			prefs.save();
			toast("Saved");
		}).setNegativeButton("Cancel", null).show();
	}

	/** "Requests today" per provider, so a free limit does not come as a surprise. */
	private String aiUsageText() {
		StringBuilder sb = new StringBuilder("Requests today (UTC):");
		for (AiChain.Profile p : prefs.aiProfiles()) {
			if (p.base.length() == 0) continue;
			sb.append("\n").append(p.label()).append(": ").append(prefs.usedToday(p.base, p.model));
			if (p.isFreeModel()) sb.append(" (free models: about 50 a day)");
		}
		return sb.toString();
	}

	private void aiBackups() {
		final ArrayList<String[]> list = prefs.aiBackups();
		ArrayList<String> items = new ArrayList<String>();
		for (String[] b : list) {
			AiChain.Profile p = new AiChain.Profile(b[0], b[1], b[2]);
			items.add(p.label() + "  (" + prefs.usedToday(p.base, p.model) + " today)");
		}
		if (list.size() < 3) items.add("+ Add a backup provider");
		dlg("Backup providers").setItems(items.toArray(new String[0]), (x, w) -> aiBackupEditor(w < list.size() ? w : -1))
				.setNegativeButton("Close", null).show();
	}

	private void aiBackupEditor(final int index) {
		final ArrayList<String[]> list = prefs.aiBackups();
		String[] cur = index >= 0 && index < list.size() ? list.get(index) : new String[]{"", "", ""};
		LinearLayout c = new LinearLayout(act);
		c.setOrientation(LinearLayout.VERTICAL);
		final EditText base = input("Base URL");
		base.setText(cur[0]);
		final EditText key = input("API key");
		key.setText(cur[1]);
		key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
		final EditText model = input("Model id");
		model.setText(cur[2]);
		c.addView(sectionLabel("Provider"));
		HorizontalScrollView hs = new HorizontalScrollView(act);
		hs.setHorizontalScrollBarEnabled(false);
		LinearLayout pr = new LinearLayout(act);
		String[][] presets = {{"Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"}, {"Gemini", "https://generativelanguage.googleapis.com/v1beta", "gemini-flash-latest"},
				{"DeepSeek", "https://api.deepseek.com", "deepseek-chat"}, {"OpenRouter", "https://openrouter.ai/api/v1", ""}};
		for (final String[] ps : presets) {
			TextView ch = chip(ps[0], false, v -> {
				base.setText(ps[1]);
				key.setText(prefs.keyFor(ps[1]));
				model.setText(ps[2]);
			});
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = dp(6);
			pr.addView(ch, lp);
		}
		hs.addView(pr);
		c.addView(hs);
		LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-1, -2);
		fl.topMargin = dp(8);
		c.addView(base, fl);
		c.addView(sectionLabel("API key (stays on this phone)"));
		c.addView(key);
		c.addView(sectionLabel("Model"));
		c.addView(model);
		c.addView(textBtn("Pick from list", false, v -> {
			toast("Loading models…");
			final String b = base.getText().toString().trim(), k = key.getText().toString().trim();
			new Thread(() -> {
				try {
					final ArrayList<String> ids = Agent.listModels(b, k);
					main.post(() -> {
						if (ids.isEmpty()) {
							toast("No models returned");
							return;
						}
						dlg("Pick model (" + ids.size() + ")").setItems(ids.toArray(new String[0]), (x, w) -> model.setText(ids.get(w))).show();
					});
				} catch (final Exception ex) {
					main.post(() -> toast("Failed: " + ex.getMessage()));
				}
			}).start();
		}));
		TextView note = tv("The agent switches to a backup when the main provider hits a limit, runs out of quota or goes down. Pick a model that supports tool calling. Free keys: Groq console.groq.com, Gemini aistudio.google.com/apikey.", 12, th.muted);
		note.setPadding(0, dp(10), 0, 0);
		c.addView(note);
		ScrollView sv = new ScrollView(act);
		sv.addView(c);
		AlertDialog.Builder b = dlg(index >= 0 ? "Edit backup" : "Add backup").setView(pad(sv)).setPositiveButton("Save", (d, w) -> {
			String bs = base.getText().toString().trim(), md = model.getText().toString().trim();
			String ky = Agent.cleanKey(key.getText().toString());
			if (bs.length() == 0 || md.length() == 0) {
				toast("Base URL and model are needed");
				return;
			}
			String[] nb = new String[]{bs, ky, md};
			if (index >= 0 && index < list.size()) list.set(index, nb);
			else list.add(nb);
			prefs.setAiBackups(list);
			if (ky.length() > 0) prefs.rememberKey(bs, ky);
			toast("Backup saved");
		}).setNegativeButton("Cancel", null);
		if (index >= 0 && index < list.size()) {
			b.setNeutralButton("Remove", (d, w) -> {
				list.remove(index);
				prefs.setAiBackups(list);
				toast("Removed");
			});
		}
		b.show();
	}

	// ------------------------------------------------------------------ build sheet

	private Dialog buildDlg;
	private LinearLayout buildHeader, buildBody, buildFooter;
	private TextView buildTimer;
	private long buildTimerStart, buildTimerEnd;
	private boolean buildEditToken, buildShowLog, buildLocal;
	private PcProjectType buildProjectType = PcProjectType.AUTO;
	private int buildLastPhase;
	private final Runnable buildRender = new Runnable() {
		@Override
		public void run() {
			renderBuild();
		}
	};
	private final Runnable buildTick = new Runnable() {
		@Override
		public void run() {
			if (buildDlg == null || !buildDlg.isShowing() || buildTimer == null || buildTimerStart == 0) return;
			long end = buildTimerEnd > 0 ? buildTimerEnd : System.currentTimeMillis();
			buildTimer.setText(buildDur(end - buildTimerStart));
			if (buildTimerEnd == 0) main.postDelayed(this, 1000);
		}
	};
	private final Runnable buildListener = new Runnable() {
		@Override
		public void run() {
			buildChanged();
		}
	};

	private static final int BUILD_GREEN = 0xFF2EBD59;

	private static String buildDur(long ms) {
		long s = Math.max(0, ms) / 1000;
		return s < 60 ? s + "s" : (s / 60) + "m " + String.format(Locale.US, "%02d", s % 60) + "s";
	}

	/** Called by the build engine on the main thread whenever its state changes. */
	private void buildChanged() {
		GitHubBuild.State s = GitHubBuild.snapshot();
		if (s.phase != buildLastPhase) {
			if (s.phase == GitHubBuild.RUNNING) ConsoleLog.info("Build", s.headline);
			else if (s.phase == GitHubBuild.DONE) ConsoleLog.info("Build", "APK ready: " + s.headline);
			else if (s.phase == GitHubBuild.FAILED) ConsoleLog.error("Build", "Build failed: " + s.headline);
		}
		if (buildDlg != null && buildDlg.isShowing()) {
			main.removeCallbacks(buildRender);
			main.postDelayed(buildRender, 120);
		} else if (s.phase != buildLastPhase && (s.phase == GitHubBuild.DONE || s.phase == GitHubBuild.FAILED)) {
			toast(s.phase == GitHubBuild.DONE ? "APK ready. Open Build to save it." : "Build failed. Open Build to see the errors.");
		}
		buildLastPhase = s.phase;
	}

	private void buildSheet() {
		if (project == null) return;
		if (buildDlg != null && buildDlg.isShowing()) return;
		GitHubBuild.setListener(buildListener);
		final Dialog d = new Dialog(act, th.light ? android.R.style.Theme_DeviceDefault_Light_Dialog_NoActionBar : android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
		buildDlg = d;
		buildShowLog = false;
		buildEditToken = false;
		buildLocal = PcLocalBuild.available(act);

		float r = dp(th.r(24));
		GradientDrawable bg = th.glass() ? new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{th.bgTop, th.bgBottom}) : new GradientDrawable();
		if (!th.glass()) bg.setColor(th.bar);
		bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
		bg.setStroke(Math.max(1, dp(1) / 2), th.border);

		LinearLayout sheet = new LinearLayout(act);
		sheet.setOrientation(LinearLayout.VERTICAL);
		sheet.setBackground(bg);

		View handle = new View(act);
		handle.setBackground(rounded(VTheme.blend(th.bar, th.fg, 0.28f), 3));
		LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(dp(40), dp(4));
		hl.gravity = Gravity.CENTER_HORIZONTAL;
		hl.topMargin = dp(8);
		sheet.addView(handle, hl);

		buildHeader = new LinearLayout(act);
		buildHeader.setOrientation(LinearLayout.VERTICAL);
		sheet.addView(buildHeader);

		ScrollView sv = new ScrollView(act);
		buildBody = new LinearLayout(act);
		buildBody.setOrientation(LinearLayout.VERTICAL);
		buildBody.setPadding(dp(16), dp(6), dp(16), dp(12));
		sv.addView(buildBody);
		sheet.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

		buildFooter = new LinearLayout(act);
		buildFooter.setOrientation(LinearLayout.VERTICAL);
		sheet.addView(buildFooter);

		d.setContentView(sheet);
		d.setOnDismissListener(x -> {
			main.removeCallbacks(buildRender);
			main.removeCallbacks(buildTick);
			buildDlg = null;
			buildTimer = null;
		});
		android.view.Window w = d.getWindow();
		if (w != null) {
			w.setBackgroundDrawable(new ColorDrawable(0));
			w.setGravity(Gravity.BOTTOM);
			w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
			w.getAttributes().windowAnimations = android.R.style.Animation_InputMethod;
		}
		d.show();
		renderBuild();
	}

	private void renderBuild() {
		if (buildDlg == null || !buildDlg.isShowing() || buildBody == null) return;
		final GitHubBuild.State s = GitHubBuild.snapshot();
		buildLastPhase = s.phase;
		android.view.Window w = buildDlg.getWindow();
		if (w != null) {
			int full = (int) (act.getResources().getDisplayMetrics().heightPixels * 0.84f);
			w.setLayout(-1, s.phase == GitHubBuild.IDLE ? -2 : full);
		}
		buildHeader.removeAllViews();
		buildBody.removeAllViews();
		buildFooter.removeAllViews();
		buildTimerStart = s.startMs;
		buildTimerEnd = s.endMs;

		// header: status orb, headline, repository, timer, close
		int tone = s.phase == GitHubBuild.DONE ? BUILD_GREEN : s.phase == GitHubBuild.FAILED ? th.error : th.accent;
		int glyph = s.phase == GitHubBuild.DONE ? Ic.CHECK : s.phase == GitHubBuild.FAILED ? Ic.WARN : Ic.TERMINAL;
		LinearLayout head = new LinearLayout(act);
		head.setGravity(Gravity.CENTER_VERTICAL);
		head.setPadding(dp(16), dp(10), dp(8), dp(10));
		FrameLayout orb = new FrameLayout(act);
		orb.setBackground(rounded((tone & 0x00FFFFFF) | 0x33000000, 20));
		ImageView gi = iconView(glyph, 22, tone);
		FrameLayout.LayoutParams gp = new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER);
		orb.addView(gi, gp);
		head.addView(orb, new LinearLayout.LayoutParams(dp(42), dp(42)));
		LinearLayout col = new LinearLayout(act);
		col.setOrientation(LinearLayout.VERTICAL);
		col.setPadding(dp(12), 0, dp(8), 0);
		String title = s.phase == GitHubBuild.IDLE ? "Build APK" : s.headline;
		TextView t1 = tv(title, 17, th.fg);
		t1.setTypeface(Typeface.DEFAULT_BOLD);
		col.addView(t1);
		String sub = s.repo.length() > 0 ? s.repo : project.getName() + (buildLocal ? " · On this phone" : " · GitHub Actions");
		TextView t2 = tv(sub, 12, th.muted);
		t2.setSingleLine(true);
		t2.setEllipsize(TextUtils.TruncateAt.MIDDLE);
		col.addView(t2);
		head.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
		buildTimer = tv(s.startMs == 0 ? "" : buildDur((s.endMs > 0 ? s.endMs : System.currentTimeMillis()) - s.startMs), 13, th.muted);
		buildTimer.setTypeface(Typeface.MONOSPACE);
		head.addView(buildTimer);
		head.addView(iconBtn(Ic.CLOSE, v -> buildDlg.dismiss()));
		buildHeader.addView(head);
		if (s.phase == GitHubBuild.RUNNING) {
			android.widget.ProgressBar pb = new android.widget.ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal);
			pb.setIndeterminate(true);
			pb.setIndeterminateTintList(ColorStateList.valueOf(th.accent));
			buildHeader.addView(pb, new LinearLayout.LayoutParams(-1, dp(3)));
			main.removeCallbacks(buildTick);
			main.postDelayed(buildTick, 1000);
		} else {
			View line = new View(act);
			line.setBackgroundColor(s.phase == GitHubBuild.IDLE ? th.border : tone);
			buildHeader.addView(line, new LinearLayout.LayoutParams(-1, s.phase == GitHubBuild.IDLE ? 1 : dp(2)));
		}

		if (s.phase == GitHubBuild.IDLE) renderBuildIdle();
		else renderBuildRun(s, tone);
	}

	private View buildProjectTypeCard(final PcProjectType detected, final PcProjectType effective) {
		LinearLayout card = new LinearLayout(act);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setBackground(rounded(th.surface, 16));
		card.setPadding(dp(14), dp(12), dp(14), dp(12));
		LinearLayout row = new LinearLayout(act);
		row.setGravity(Gravity.CENTER_VERTICAL);
		TextView title = tv("Project structure", 15, th.fg);
		title.setTypeface(Typeface.DEFAULT_BOLD);
		row.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
		row.addView(chip(PcProjectDetector.label(effective), true, v -> chooseBuildProjectType()));
		card.addView(row);
		TextView detail = tv("Detected: " + PcProjectDetector.label(detected) + " · Tap to change", 12, th.muted);
		detail.setPadding(0, dp(6), 0, 0);
		card.addView(detail);
		card.setOnClickListener(v -> chooseBuildProjectType());
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
		lp.bottomMargin = dp(12);
		card.setLayoutParams(lp);
		return card;
	}

	private void chooseBuildProjectType() {
		final String[] labels = {"Auto Detect", "Android Studio (Gradle)", "AIDE (Gradle)", "AIDE (Legacy)", "Sketchware / SWB"};
		final PcProjectType[] types = {PcProjectType.AUTO, PcProjectType.ANDROID_STUDIO, PcProjectType.AIDE_GRADLE, PcProjectType.AIDE_LEGACY, PcProjectType.SKETCHWARE};
		int checked = 0;
		for (int i = 0; i < types.length; i++) if (types[i] == buildProjectType) checked = i;
		new AlertDialog.Builder(act).setTitle("Select project structure")
			.setSingleChoiceItems(labels, checked, (dialog, which) -> {
				buildProjectType = types[which];
				dialog.dismiss();
				renderBuild();
			}).setNegativeButton("Cancel", null).show();
	}

	private void renderBuildIdle() {
		PcProjectType detected = PcProjectDetector.detect(project);
		PcProjectType effective = buildProjectType == PcProjectType.AUTO ? detected : buildProjectType;
		buildBody.addView(buildProjectTypeCard(detected, effective));
		if (!PcProjectDetector.usesCurrentGradleEngine(effective)) {
			buildBody.addView(sectionLabel("Build adapter status"));
			buildBody.addView(messageCard(PcProjectDetector.limitation(effective), th.error));
			return;
		}
		if (!GitHubBuild.isGradleProject(project)) {
			if (WebToApkUi.isWebProject(project)) {
				LinearLayout webCard = new LinearLayout(act);
				webCard.setOrientation(LinearLayout.VERTICAL);
				webCard.setBackground(rounded(th.surface, 16));
				webCard.setPadding(dp(14), dp(14), dp(14), dp(14));
				TextView wt = tv("HTML / CSS / JS Project Detected", 15, th.fg);
				wt.setTypeface(Typeface.DEFAULT_BOLD);
				webCard.addView(wt);
				TextView wd = tv("Wrap your HTML, CSS, JS, and assets into an offline Android WebView project and build an installable APK directly on this phone.", 12, th.muted);
				wd.setPadding(0, dp(4), 0, dp(10));
				webCard.addView(wd);
				webCard.addView(textBtn("Convert HTML / CSS \u2192 APK", true, v -> {
					if (buildDlg != null) buildDlg.dismiss();
					openWebToApk();
				}));
				buildBody.addView(webCard);
			} else {
				buildBody.addView(messageCard("A Gradle project was selected, but this folder does not contain a supported Gradle build file.", th.error));
			}
			return;
		}
		LinearLayout modes = new LinearLayout(act);
		modes.setOrientation(LinearLayout.HORIZONTAL);
		LinearLayout.LayoutParams mp1 = new LinearLayout.LayoutParams(-2, -2);
		mp1.setMargins(0, 0, dp(8), dp(10));
		LinearLayout.LayoutParams mp2 = new LinearLayout.LayoutParams(-2, -2);
		mp2.setMargins(0, 0, dp(8), dp(10));
		modes.addView(chip("On this phone", buildLocal, v -> {
			buildLocal = true;
			renderBuild();
		}), mp1);
		modes.addView(chip("GitHub", !buildLocal, v -> {
			buildLocal = false;
			renderBuild();
		}), mp2);
		buildBody.addView(modes);
		if (buildLocal) {
			renderBuildLocalIdle();
			return;
		}

		LinearLayout card = new LinearLayout(act);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setBackground(rounded(th.surface, 16));
		card.setPadding(dp(14), dp(12), dp(14), dp(12));
		TextView a = tv("Build a debug APK on GitHub", 15, th.fg);
		a.setTypeface(Typeface.DEFAULT_BOLD);
		card.addView(a);
		TextView b = tv("Your project is uploaded to a private repository and built with Gradle. Nothing is installed on your phone. A build usually takes 2 to 4 minutes.", 13, th.muted);
		b.setPadding(0, dp(4), 0, 0);
		card.addView(b);
		buildBody.addView(card);

		buildBody.addView(sectionLabel("GitHub token"));
		final String saved = GitHubBuild.token(act);
		final EditText in = input("ghp_… (repo + workflow access)");
		in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
		if (saved.length() > 0 && !buildEditToken) {
			LinearLayout row = new LinearLayout(act);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setBackground(rounded(th.surface, 12));
			row.setPadding(dp(12), dp(10), dp(8), dp(10));
			row.addView(iconView(Ic.CHECK, 16, BUILD_GREEN));
			TextView t = tv("  Token saved on this device", 14, th.fg);
			row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
			row.addView(chip("Change", false, v -> {
				buildEditToken = true;
				renderBuild();
			}));
			buildBody.addView(row);
		} else {
			buildBody.addView(in);
			TextView h = tv("Create one at github.com/settings/tokens (classic) with the repo and workflow boxes ticked. It stays in this app's private storage.", 12, th.muted);
			h.setPadding(dp(2), dp(6), 0, 0);
			buildBody.addView(h);
		}

		LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
		bp.setMargins(dp(16), dp(4), dp(16), dp(14));
		buildFooter.addView(textBtn("Start build", true, v -> {
			String tk = (saved.length() > 0 && !buildEditToken) ? saved : in.getText().toString().trim();
			if (tk.length() == 0) {
				toast("Paste your GitHub token first");
				return;
			}
			GitHubBuild.saveToken(act, tk);
			buildEditToken = false;
			saveAll(false);
			startBuildChecked(tk);
		}), bp);
	}

	private void openWebToApk() {
		if (project == null) {
			toast("Open a project first");
			return;
		}
		saveAll(false);
		Pane p = pane();
		File activeFile = (p != null && p.doc != null) ? p.doc.file : null;
		WebToApkUi.show(act, th, base, project, activeFile, io, new WebToApkUi.Host() {
			@Override
			public void openProject(File androidDir) {
				VCodeApp.this.openProject(androidDir);
			}

			@Override
			public void buildLocalApk(File androidDir) {
				VCodeApp.this.openProject(androidDir);
				main.postDelayed(() -> {
					if (PcLocalBuild.available(act) && PcLocalBuild.missing(act).length() == 0) {
						GitHubBuild.startLocal(act, androidDir);
						buildSheet();
					} else {
						buildSheet();
					}
				}, 160);
			}
		});
	}

	private void libraryPicker() {
		if (project == null) return;
		saveAll(false);
		DependencySheetUi.show(act, th, io, project, (gradle, msg) -> {
			invalidateCache();
			ArrayList<File> l = new ArrayList<File>();
			l.add(gradle);
			reloadDocsFromDisk(l);
			refreshExplorer();
		});
	}

	private void jumpToDefinitionAtCaret() {
		if (project == null) return;
		Pane p = pane();
		if (p == null || p.ed == null) {
			toast("Open a file first");
			return;
		}
		String sym = p.ed.wordAtCaret();
		if (sym.length() == 0) {
			toast("Place the cursor on a class, function, or ID first");
			return;
		}
		HashMap<File, String> openMap = new HashMap<File, String>();
		for (Doc d : docs) {
			if (d.dirty) openMap.put(d.file, d.text);
		}
		final ArrayList<Complete.DefTarget> defs = Complete.findDefinitions(project, sym, openMap);
		if (defs.isEmpty()) {
			toast("No declaration found in project for \"" + sym + "\"");
			return;
		}
		if (defs.size() == 1) {
			Complete.DefTarget hit = defs.get(0);
			openFile(hit.file);
			main.postDelayed(() -> {
				Pane cur = pane();
				if (cur != null && cur.ed != null) cur.ed.gotoLine(hit.line1);
			}, 120);
			return;
		}
		Sheet sh = new Sheet(act, th).title("Definitions of " + sym, defs.size() + " declarations found");
		for (final Complete.DefTarget hit : defs) {
			sh.action(Ic.CODE, hit.kind + " · " + hit.symbol, hit.detail + "  (line " + hit.line1 + ")", false, () -> {
				openFile(hit.file);
				main.postDelayed(() -> {
					Pane cur = pane();
					if (cur != null && cur.ed != null) cur.ed.gotoLine(hit.line1);
				}, 120);
			});
		}
		sh.done("Close").show();
	}

	private void renameSymbolSheet() {
		if (project == null) return;
		Pane p = pane();
		if (p == null || p.ed == null) {
			toast("Open a file first");
			return;
		}
		final String oldSym = p.ed.wordAtCaret();
		if (!Complete.isValidIdentifier(oldSym)) {
			toast("Place the cursor on an identifier to rename");
			return;
		}
		saveAll(false);
		final ArrayList<Complete.RefHit> refs = Complete.findReferences(project, oldSym, null);
		int totalHits = 0;
		HashSet<File> touched = new HashSet<File>();
		for (Complete.RefHit r : refs) {
			totalHits += r.matchCount;
			touched.add(r.file);
		}

		final Sheet sh = new Sheet(act, th).title("Rename symbol",
				oldSym + "  ·  " + totalHits + " occurrence" + (totalHits == 1 ? "" : "s")
						+ " in " + touched.size() + " file" + (touched.size() == 1 ? "" : "s"));
		final EditText nextInput = sh.field("New identifier name", oldSym);
		if (refs.isEmpty()) {
			sh.message("No references found in project source or XML files.");
		} else {
			sh.label("Matching references");
			int shown = 0;
			for (final Complete.RefHit hit : refs) {
				if (shown++ >= 25) {
					sh.message("…and " + (refs.size() - 25) + " more lines");
					break;
				}
				LinearLayout row = new LinearLayout(act);
				row.setOrientation(LinearLayout.VERTICAL);
				row.setPadding(dp(12), dp(8), dp(12), dp(8));
				row.setBackground(rounded(th.surface, 12));
				TextView loc = tv(Fs.rel(project, hit.file) + ":" + hit.line1
						+ (hit.matchCount > 1 ? "  (" + hit.matchCount + "x)" : ""), 11, th.accent);
				loc.setTypeface(Typeface.DEFAULT_BOLD);
				row.addView(loc);
				TextView pv = tv(hit.preview, 12, th.fg);
				pv.setTypeface(Typeface.MONOSPACE);
				pv.setSingleLine(true);
				pv.setEllipsize(TextUtils.TruncateAt.END);
				row.addView(pv);
				sh.add(row, 6);
			}
		}
		sh.buttons("Cancel", "Rename all", () -> {
			String next = nextInput.getText().toString().trim();
			if (!Complete.isValidIdentifier(next)) {
				toast("Enter a valid identifier");
				return false;
			}
			if (next.equals(oldSym)) return true;
			Complete.RenameSummary res = Complete.renameSymbol(project, oldSym, next, null);
			if (res.filesChanged == 0) {
				toast("Nothing changed");
				return true;
			}
			reloadDocsFromDisk(new ArrayList<File>(res.updatedContents.keySet()));
			refreshProjectSymbols();
			invalidateCache();
			refreshExplorer();
			toast("Renamed " + res.occurrences + " occurrence" + (res.occurrences == 1 ? "" : "s")
					+ " in " + res.filesChanged + " file" + (res.filesChanged == 1 ? "" : "s"));
			return true;
		}).show();
	}

	/** The project is uploaded to GitHub for the build, so look for keys and private files first. */
	private void startBuildChecked(final String token) {
		final File proj = project;
		toast("Checking the project…");
		new Thread(() -> {
			final ArrayList<SecretScan.Finding> found = SecretScan.scan(proj);
			main.post(() -> {
				if (found.isEmpty()) {
					GitHubBuild.start(act, proj, token);
					return;
				}
				dlg("Possible secrets in this project")
						.setMessage(SecretScan.describe(found, 8) + "\n\nThe project is uploaded to GitHub for the build. Anyone can read a public repository. Remove or rotate these first, or upload anyway.")
						.setPositiveButton("Upload anyway", (d, w) -> GitHubBuild.start(act, proj, token))
						.setNegativeButton("Cancel", null).show();
			});
		}).start();
	}

	private void renderBuildLocalIdle() {
		final String missing = PcLocalBuild.missing(act);
		final BuildToolsManager mgr = new BuildToolsManager(act);
		final boolean ktReady = mgr.isKotlinReady();
		final ReleaseConfig rel = ReleaseConfig.load(act);
		LinearLayout card = new LinearLayout(act);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setBackground(rounded(th.surface, 16));
		card.setPadding(dp(14), dp(12), dp(14), dp(12));
		String modeLabel = (rel.releaseMode ? "release" : "debug") + (rel.minifyEnabled ? " + R8" : "");
		TextView a = tv("Build a " + modeLabel + " APK on this phone", 15, th.fg);
		a.setTypeface(Typeface.DEFAULT_BOLD);
		card.addView(a);
		TextView b = tv(missing.length() == 0
				? (ktReady
				? "Compiles Java & Kotlin right here with AAPT2, kotlinc, ECJ, " + (rel.minifyEnabled ? "R8" : "D8") + ", and apksig."
				: "Java builds are ready right here with AAPT2, ECJ, " + (rel.minifyEnabled ? "R8" : "D8") + ", and apksig. Install Kotlin compiler in Build Tools Manager for .kt projects.")
				: "Some core bundled tools are missing. GitHub Actions works in the meantime.", 13, th.muted);
		b.setPadding(0, dp(4), 0, 0);
		card.addView(b);

		final boolean composeReady = mgr.isComposeReady();
		TextView badge = tv(composeReady ? "Java + Kotlin + Compose"
				: (ktReady ? "Java + Kotlin Ready" : "Java Ready · Kotlin Missing"), 11, ktReady ? BUILD_GREEN : th.warn);
		badge.setTypeface(Typeface.DEFAULT_BOLD);
		badge.setPadding(0, dp(10), 0, dp(6));
		card.addView(badge);

		HorizontalScrollView chipHs = new HorizontalScrollView(act);
		chipHs.setHorizontalScrollBarEnabled(false);
		LinearLayout row = new LinearLayout(act);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.CENTER_VERTICAL);
		TextView depsBtn = chip("Deps", false, v -> libraryPicker());
		LinearLayout.LayoutParams dblp = new LinearLayout.LayoutParams(-2, -2);
		dblp.rightMargin = dp(6);
		row.addView(depsBtn, dblp);
		TextView relBtn = chip("Release & R8", rel.releaseMode || rel.minifyEnabled, v -> openReleaseConfig());
		LinearLayout.LayoutParams rblp = new LinearLayout.LayoutParams(-2, -2);
		rblp.rightMargin = dp(6);
		row.addView(relBtn, rblp);
		row.addView(chip("Tools", false, v -> openBuildTools()));
		chipHs.addView(row);
		card.addView(chipHs, new LinearLayout.LayoutParams(-1, -2));

		buildBody.addView(card);
		if (ApkVault.isLowRam(act, 320L)) {
			long freeMb = ApkVault.freeRamMb(act);
			LinearLayout ramCard = new LinearLayout(act);
			ramCard.setOrientation(LinearLayout.VERTICAL);
			ramCard.setPadding(dp(14), dp(12), dp(14), dp(12));
			GradientDrawable rcBg = rounded((th.warn & 0x00FFFFFF) | 0x1A000000, 14);
			rcBg.setStroke(Math.max(1, dp(1)), (th.warn & 0x00FFFFFF) | 0x66000000);
			ramCard.setBackground(rcBg);
			TextView rt = tv(freeMb > 0 ? "Low free RAM (" + freeMb + " MB)" : "Low device memory detected", 13, th.warn);
			rt.setTypeface(Typeface.DEFAULT_BOLD);
			ramCard.addView(rt);
			TextView rs = tv("On-device Kotlin/D8 builds may close on low memory. Cloud Build on GitHub Actions is recommended.", 12, th.muted);
			rs.setPadding(0, dp(3), 0, dp(8));
			ramCard.addView(rs);
			ramCard.addView(chip("Switch to Cloud Build", true, v -> {
				buildLocal = false;
				renderBuild();
			}));
			LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
			rlp.topMargin = dp(10);
			buildBody.addView(ramCard, rlp);
		}
		if (missing.length() > 0) {
			buildBody.addView(sectionLabel("Not set up yet"));
			buildBody.addView(messageCard(missing, th.error));
		}
		LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
		bp.setMargins(dp(16), dp(4), dp(16), dp(14));
		buildFooter.addView(textBtn(rel.releaseMode ? "Start release build" : "Start build", true, v -> {
			if (missing.length() > 0) {
				toast("On-device tools are not set up yet. Use GitHub for now.");
				return;
			}
			saveAll(false);
			GitHubBuild.startLocal(act, project);
		}), bp);
	}

	private void renderBuildRun(final GitHubBuild.State s, int tone) {
		final BuildLog.Result log = s.log;
		boolean failed = s.phase == GitHubBuild.FAILED;

		if (s.phase == GitHubBuild.DONE) {
			LinearLayout ok = new LinearLayout(act);
			ok.setOrientation(LinearLayout.VERTICAL);
			ok.setBackground(rounded((BUILD_GREEN & 0x00FFFFFF) | 0x1E000000, 14));
			ok.setPadding(dp(14), dp(12), dp(14), dp(12));
			TextView a = tv(s.apk == null ? "APK ready" : s.apk.getName(), 15, th.fg);
			a.setTypeface(Typeface.DEFAULT_BOLD);
			ok.addView(a);
			String sz = s.apk == null ? "" : (s.apk.length() / 1024) + " KB · ";
			TextView b = tv(sz + "built in " + buildDur(s.endMs - s.startMs) + " · kept in APK vault" + (s.saved ? " · exported" : ""), 12, th.muted);
			ok.addView(b);
			if (s.apk != null && s.apk.isFile()) {
				LinearLayout acts = new LinearLayout(act);
				acts.setOrientation(LinearLayout.HORIZONTAL);
				acts.setPadding(0, dp(10), 0, 0);
				TextView shareBtn = chip("Share APK", true, v -> ApkVault.shareApk(act, s.apk));
				acts.addView(shareBtn);
				ok.addView(acts);
			}
			buildBody.addView(ok);
		}

		if (failed) {
			boolean any = log != null && log.hasErrors();
			if (any && !log.issues.isEmpty()) {
				buildBody.addView(sectionLabel("Errors (" + log.issues.size() + ")"));
				for (final BuildLog.Issue is : log.issues) buildBody.addView(issueCard(is));
			}
			if (any && log.gradle.length() > 0 && log.issues.isEmpty()) {
				buildBody.addView(sectionLabel("What went wrong"));
				buildBody.addView(messageCard(log.gradle, th.fg));
			} else if (!any) {
				buildBody.addView(sectionLabel("What went wrong"));
				buildBody.addView(messageCard(s.error.length() == 0 ? "The build failed." : s.error, th.error));
			}
			if (any && log.failedTask.length() > 0) {
				TextView ft = tv("Failed task  " + log.failedTask, 12, th.muted);
				ft.setTypeface(Typeface.MONOSPACE);
				ft.setPadding(dp(2), dp(8), 0, 0);
				buildBody.addView(ft);
			}
		}

		if (s.notes.length() > 0 && s.phase != GitHubBuild.RUNNING) {
			buildBody.addView(sectionLabel("Dependency notes"));
			buildBody.addView(messageCard(s.notes, th.fg));
		}
		if (s.phase != GitHubBuild.RUNNING && !s.tasks.isEmpty()) {
			if (s.endMs > 0 && s.endMs != lastProfiledEndMs) {
				lastProfiledEndMs = s.endMs;
				BuildProfilerUi.BuildProfile prof = BuildProfilerUi.analyze(
						s.tasks, s.endMs, s.phase == GitHubBuild.DONE,
						project != null ? project.getName() : "Build");
				BuildProfilerUi.record(act, prof);
			}
			buildBody.addView(BuildProfilerUi.renderInlineSummary(act, th, s.tasks, () -> {
				if (buildDlg != null) buildDlg.dismiss();
				openBuildProfiler();
			}));
		}
		buildBody.addView(sectionLabel(s.phase == GitHubBuild.RUNNING ? "Progress" : "Steps"));
		int n = s.tasks.size();
		for (int i = 0; i < n; i++) buildBody.addView(taskRow(s.tasks.get(i), i == n - 1));
		if (s.phase == GitHubBuild.RUNNING) {
			TextView hint = tv("You can hide this sheet. The build keeps running. Reopen it from Build.", 12, th.muted);
			hint.setPadding(dp(2), dp(10), 0, 0);
			buildBody.addView(hint);
		}

		if (failed && log != null && log.text.length() > 0) {
			buildBody.addView(sectionLabel("Full log"));
			LinearLayout chips = new LinearLayout(act);
			chips.addView(chip(buildShowLog ? "Hide log" : "Show log", buildShowLog, v -> {
				buildShowLog = !buildShowLog;
				renderBuild();
			}));
			TextView cp = chip("Copy log", false, v -> copyText("build log", log.text));
			LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
			cl.leftMargin = dp(8);
			chips.addView(cp, cl);
			buildBody.addView(chips);
			if (buildShowLog) {
				String[] lines = log.text.split("\n");
				StringBuilder sb = new StringBuilder();
				for (int i = Math.max(0, lines.length - 400); i < lines.length; i++) sb.append(lines[i]).append('\n');
				TextView lt = tv(sb.toString(), 11, th.fg);
				lt.setTypeface(Typeface.MONOSPACE);
				lt.setTextIsSelectable(true);
				lt.setBackground(rounded(th.bg, 12));
				lt.setPadding(dp(10), dp(8), dp(10), dp(8));
				LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, -2);
				ll.topMargin = dp(8);
				buildBody.addView(lt, ll);
			}
		}

		LinearLayout bar = new LinearLayout(act);
		bar.setPadding(dp(16), dp(6), dp(16), dp(14));
		LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, -2, 1f);
		half.leftMargin = dp(4);
		half.rightMargin = dp(4);
		if (s.phase == GitHubBuild.RUNNING) {
			bar.addView(textBtn("Stop", false, v -> GitHubBuild.stop()), half);
			bar.addView(textBtn("Hide", true, v -> buildDlg.dismiss()), half);
		} else if (s.phase == GitHubBuild.DONE) {
			bar.addView(textBtn("Build again", false, v -> GitHubBuild.reset()), half);
			bar.addView(textBtn(s.saved ? "Save again" : "Save APK", true, v -> GitHubBuild.saveApk(act)), half);
		} else {
			bar.addView(textBtn("Retry", false, v -> GitHubBuild.reset()), half);
			boolean needsTools = s.error != null && (s.error.contains("Build Tools Manager")
					|| s.error.contains("Kotlin Compiler") || s.error.contains("Compose Compiler"));
			boolean memoryFail = s.error != null && (s.error.toLowerCase(Locale.ROOT).contains("memory")
					|| s.error.toLowerCase(Locale.ROOT).contains("oom")
					|| s.error.toLowerCase(Locale.ROOT).contains("low ram"));
			if (memoryFail) {
				bar.addView(textBtn("Cloud Build", true, v -> {
					GitHubBuild.reset();
					buildLocal = false;
					renderBuild();
				}), half);
			} else if (needsTools) {
				bar.addView(textBtn("Build Tools", true, v -> {
					buildDlg.dismiss();
					openBuildTools();
				}), half);
			} else if (log != null && log.hasErrors()) {
				bar.addView(textBtn("Fix with AI", true, v -> {
					buildDlg.dismiss();
					aiPanel();
					java.util.List<BuildErrorFixer.ParsedError> parsed = BuildErrorFixer.parse(log.text);
					aiSubmit(BuildErrorFixer.buildAutoFixPrompt(log.summary(), log.text, parsed, 1));
				}), half);
			} else if (s.error != null && s.error.length() > 0) {
				bar.addView(textBtn("Copy error", true, v -> copyText("build error", s.error)), half);
			} else if (s.webUrl.length() > 0) {
				bar.addView(textBtn("Open on GitHub", true, v -> act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(s.webUrl)))), half);
			}
		}
		buildFooter.addView(bar);
	}

	private View taskRow(GitHubBuild.Task t, boolean last) {
		LinearLayout row = new LinearLayout(act);
		row.setMinimumHeight(dp(40));
		FrameLayout rail = new FrameLayout(act);
		if (!last) {
			View line = new View(act);
			line.setBackgroundColor(th.border);
			FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(2), -1, Gravity.CENTER_HORIZONTAL);
			lp.topMargin = dp(22);
			rail.addView(line, lp);
		}
		FrameLayout node = new FrameLayout(act);
		if (t.status == GitHubBuild.ACTIVE) {
			android.widget.ProgressBar sp = new android.widget.ProgressBar(act);
			sp.setIndeterminate(true);
			sp.setIndeterminateTintList(ColorStateList.valueOf(th.accent));
			node.addView(sp, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
		} else if (t.status == GitHubBuild.OK || t.status == GitHubBuild.BAD) {
			int c = t.status == GitHubBuild.OK ? BUILD_GREEN : th.error;
			node.setBackground(rounded(c, 9));
			node.addView(iconView(t.status == GitHubBuild.OK ? Ic.CHECK : Ic.CLOSE, 12, 0xFFFFFFFF), new FrameLayout.LayoutParams(dp(12), dp(12), Gravity.CENTER));
		} else {
			GradientDrawable ring = new GradientDrawable();
			ring.setShape(GradientDrawable.OVAL);
			ring.setStroke(dp(2), th.border);
			node.setBackground(ring);
		}
		FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER_HORIZONTAL | Gravity.TOP);
		np.topMargin = dp(11);
		rail.addView(node, np);
		row.addView(rail, new LinearLayout.LayoutParams(dp(28), -1));

		LinearLayout mid = new LinearLayout(act);
		mid.setOrientation(LinearLayout.VERTICAL);
		mid.setPadding(dp(8), dp(10), dp(8), dp(8));
		TextView name = tv(t.name, 14, t.status == GitHubBuild.PENDING ? th.muted : th.fg);
		if (t.status == GitHubBuild.ACTIVE) name.setTypeface(Typeface.DEFAULT_BOLD);
		mid.addView(name);
		if (t.detail.length() > 0 && t.status != GitHubBuild.PENDING) {
			TextView dt = tv(t.detail, 12, t.status == GitHubBuild.BAD ? th.error : th.muted);
			dt.setSingleLine(true);
			dt.setEllipsize(TextUtils.TruncateAt.MIDDLE);
			mid.addView(dt);
		}
		row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

		if (t.t0 > 0 && t.status != GitHubBuild.PENDING) {
			long end = t.t1 > 0 ? t.t1 : System.currentTimeMillis();
			TextView du = tv(buildDur(end - t.t0), 12, th.muted);
			du.setTypeface(Typeface.MONOSPACE);
			du.setPadding(0, dp(11), 0, 0);
			row.addView(du);
		}
		return row;
	}

	private View issueCard(final BuildLog.Issue is) {
		LinearLayout c = new LinearLayout(act);
		c.setOrientation(LinearLayout.VERTICAL);
		c.setBackground(ripple(th.surface, 12));
		c.setPadding(dp(12), dp(9), dp(12), dp(9));
		if (is.where().length() > 0) {
			TextView w = tv(is.where(), 12, th.accent);
			w.setTypeface(Typeface.MONOSPACE);
			w.setSingleLine(true);
			w.setEllipsize(TextUtils.TruncateAt.START);
			c.addView(w);
		}
		TextView m = tv(is.msg, 13, th.fg);
		m.setPadding(0, dp(2), 0, 0);
		c.addView(m);
		c.setOnClickListener(v -> openIssue(is));
		LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
		lp.bottomMargin = dp(6);
		c.setLayoutParams(lp);
		return c;
	}

	private View messageCard(String text, int color) {
		TextView m = tv(text, 13, color);
		m.setBackground(rounded(th.surface, 12));
		m.setPadding(dp(12), dp(10), dp(12), dp(10));
		m.setTextIsSelectable(true);
		return m;
	}

	private void openIssue(BuildLog.Issue is) {
		final File f = new File(project, is.file);
		if (is.file.length() == 0 || !f.isFile()) {
			toast("That file is not in this project");
			return;
		}
		final int line = Math.max(0, is.line - 1), col = Math.max(0, is.col - 1);
		if (buildDlg != null) buildDlg.dismiss();
		openFile(f);
		main.postDelayed(() -> {
			Pane p = pane();
			if (p != null && p.ed != null) p.ed.jumpTo(line, col, 1);
		}, 150);
	}
}
