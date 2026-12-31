package com.pockide.environment;

import android.animation.LayoutTransition;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.Xml;
import android.view.DragEvent;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.xmlpull.v1.XmlPullParser;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class XmlDesigner extends ContextWrapper {
    /** What the designer needs from the app: the layout text, where to put the result, and a way to close. */
    interface Host {
        String text();
        java.io.File file();
        /** Puts the new XML into the code editor. */
        void apply(String xml);
        void close();
    }

    private static final int LIQUID_GLASS_DARK_INDEX = Math.max(0, VTheme.ALL.length - 2);
    private static final int GREEN = 0xFF2EBD59;

    final Activity act;
    final VTheme th;
    final Host host;

    String fileName = "layout.xml";
    boolean decl = true;
    String applied = "";
    View pageView;
    long blockedAt;
    LinkedHashMap<String, String> docNs = new LinkedHashMap<String, String>(), nsSeen = new LinkedHashMap<String, String>();

    XmlDesigner(Activity act, Host host) {
        this(act, null, host);
    }

    XmlDesigner(Activity act, VTheme th, Host host) {
        super(act);
        this.act = act;
        this.th = th != null ? th : VTheme.get(LIQUID_GLASS_DARK_INDEX);
        this.host = host;
        this.dark = !this.th.light;
    }

    /** The whole designer screen. Build it once and show it in a full-screen dialog. */
    View view() {
        if (pageView == null) pageView = build(host.text());
        return pageView;
    }

    android.content.SharedPreferences getPreferences(int mode) {
        return getSharedPreferences("xml_designer", 0);
    }

    void finish() {
        closing();
    }

    /** Back key: leaves full-screen first, then closes. Always handled. */
    void back() {
        if (full) {
            full = false;
            chrome();
        } else {
            closing();
        }
    }

    void closing() {
        if (mode.equals("Code") && !code.getText().toString().equals(xml(root))) {
            if (!leaveCode()) {
                if (System.currentTimeMillis() - blockedAt < 3000) {
                    host.close();
                    return;
                }
                blockedAt = System.currentTimeMillis();
                toast("XML contains errors. Fix them first, or press Back again to discard code edits.");
                return;
            }
            render();
        }
        host.close();
    }

    /** Writes the layout into the code editor, but only when it really changed. */
    void syncHost() {
        if (root == null) return;
        String x = xml(root);
        if (x.equals(applied)) return;
        applied = x;
        host.apply(x);
    }

    static class Node {
        String tag;
        Node parent;
        ArrayList<String> notes = new ArrayList<String>(), tail = new ArrayList<String>();
        LinkedHashMap<String, String> a = new LinkedHashMap<String, String>();
        ArrayList<Node> kids = new ArrayList<Node>();

        Node(String t) {
            tag = t;
        }

        String get(String k, String d) {
            String v = a.get("android:" + k);
            return v == null ? d : v;
        }

        String attr(String fullKey, String d) {
            String v = a.get(fullKey);
            return v == null ? d : v;
        }

        boolean group() {
            String s = XmlCodeGen.simpleType(tag);
            if (s.equals("TextInputLayout")) return false;
            return s.endsWith("Layout") || s.endsWith("ScrollView") || s.endsWith("CardView")
                || s.equals("RadioGroup") || s.equals("ChipGroup")
                || s.equals("TableRow") || s.equals("ViewGroup")
                || s.equals("TabLayout") || !kids.isEmpty();
        }

        boolean full() {
            return tag.endsWith("ScrollView") && !kids.isEmpty();
        }
    }

    static final String[] PROPS = {
        "#Identity", "ID", "Parent",
        "#Dimensions", "Width", "Height",
        "#Margin & padding", "Padding", "Margin",
        "#Gravity", "Gravity", "Layout Gravity",
        "#Content & Material", "Text", "Hint", "Title", "Text Size", "Text Style", "Text Color", "Corner Radius",
        "#Background", "Background", "Bg Color", "Alpha",
        "#Visibility & access", "Visibility", "Description",
        "#Transform", "Rotate", "Translation", "Scale",
        "#Advanced", "Inject", "Events", "Delete"
    };

    static final int[][] DEVICE_SIZES = {
        {320, 568},
        {360, 740},
        {412, 915},
        {673, 841},
        {800, 1280},
        {1024, 1366},
        {1280, 800}
    };
    static final String[] DEVICE_LABELS = {
        "Small Phone (320\u00D7568)",
        "Phone (360\u00D7740)",
        "Large Phone (412\u00D7915)",
        "Foldable (673\u00D7841)",
        "Tablet Portrait (800\u00D71280)",
        "Tablet Large (1024\u00D71366)",
        "Tablet Landscape (1280\u00D7800)"
    };

    Node root, selected, dragged;
    LinearLayout canvas, cards, drawer, quick, modes, catRow;
    FrameLayout stage, phone;
    ScrollView scroller, side;
    LinearLayout codeBox, suggest;
    EditText code;
    TextView tip, trash, check;
    float fit = 1f;
    String prop = "";
    TextView status, when, undoBtn, redoBtn, appBarView;
    LinearLayout blocks, stack;
    String event = "";
    int moving = -1;
    View hint;
    final ArrayList<String> undo = new ArrayList<String>(), redo = new ArrayList<String>();
    final HashMap<Node, View> views = new HashMap<Node, View>();
    boolean live;
    String mode = "Design", query = "", paletteCat = "All";
    float zoom = 1f;
    int hx, hy, ml, mt, rl, rt;
    View guideY;
    Runnable hold;
    Node dropTo, sizing;
    int dropAt, rw, rh, typed = -1;
    View ghost;
    float lx, ly, rx, ry;
    boolean fixing;
    boolean genKotlin = true, genImports = false;

    private static int alpha(int c, int a) {
        return (a << 24) | (c & 0x00FFFFFF);
    }

    private int glassBg() {
        return th.glass() && th.bar != 0 ? th.bar : VTheme.blend(th.bar, th.fg, th.light ? 0.02f : 0.05f);
    }

    private int surfaceFill() {
        return th.surface != 0 ? th.surface : VTheme.blend(th.bar, th.fg, 0.08f);
    }

    private int accentSoft() {
        return alpha(th.accent, th.light ? 0x24 : 0x33);
    }

    private Drawable pageBackdrop() {
        if (th.glass() && th.bgTop != 0 && th.bgBottom != 0) {
            return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{th.bgTop, th.bgBottom});
        }
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{th.bg, VTheme.blend(th.bg, th.bar, 0.5f)});
    }

    private GradientDrawable accentGradient(int radDp) {
        GradientDrawable g = new GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{VTheme.blend(th.accent, 0xFFFFFFFF, 0.20f), th.accent});
        g.setCornerRadius(dp(th.r(radDp)));
        return g;
    }

    View build(String initial) {
        fileName = host.file() == null ? "layout.xml" : host.file().getName();
        decl = initial.trim().startsWith("<?xml");

        LinearLayout page = box(1);
        page.setBackground(pageBackdrop());

        LinearLayout top = row();
        top.setBackgroundColor(glassBg());
        top.setPadding(dp(8), dp(8), dp(8), dp(6));

        final TextView back = label("\u2190", 22, th.fg);
        back.setPadding(dp(6), dp(4), dp(10), dp(4));
        back.setContentDescription("Back");
        top.addView(back);
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (full) {
                    full = false;
                    chrome();
                } else {
                    finish();
                }
            }
        });

        TextView logo = label("P", 20, th.onAccent);
        logo.setTypeface(null, Typeface.BOLD_ITALIC);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(accentGradient(9));
        LinearLayout.LayoutParams lpLogo = new LinearLayout.LayoutParams(dp(32), dp(32));
        lpLogo.rightMargin = dp(4);
        top.addView(logo, lpLogo);

        TextView title = label("Pocket IDE\nVisual Designer", 11, th.muted);
        SpannableString ts = new SpannableString(title.getText());
        ts.setSpan(new RelativeSizeSpan(1.25f), 0, 10, 0);
        ts.setSpan(new ForegroundColorSpan(th.fg), 0, 10, 0);
        ts.setSpan(new StyleSpan(Typeface.BOLD), 0, 10, 0);
        title.setText(ts);
        title.setPadding(dp(6), 0, 0, 0);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));

        undoBtn = chip(top, "\u21B6", false);
        redoBtn = chip(top, "\u21B7", false);
        chip(top, "CodeGen", false);
        chip(top, "Save", false);
        chip(top, "\u22EE", false);
        page.addView(top, new LinearLayout.LayoutParams(-1, -2));
        header = top;

        modes = row();
        add(page, modes, -2, 6);

        status = label("", 11, th.muted);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(8), dp(2), dp(8), dp(4));
        page.addView(status);

        stage = new FrameLayout(this);
        stage.setBackground(dots());
        LinearLayout body = row();
        body.setPadding(0, 0, 0, 0);
        LinearLayout column = box(1);
        canvasBar = row();
        canvasBar.setPadding(dp(6), dp(4), dp(6), dp(4));
        column.addView(canvasBar);
        column.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
        body.addView(column, new LinearLayout.LayoutParams(0, -1, 1));
        page.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        this.body = body;

        phone = new FrameLayout(this);
        phone.setElevation(dp(8));
        GradientDrawable phoneShell = new GradientDrawable();
        phoneShell.setColor(dark ? 0xFF0E131E : 0xFFFFFFFF);
        phoneShell.setCornerRadius(dp(12));
        phoneShell.setStroke(dp(2), th.border);
        phone.setBackground(phoneShell);
        phone.setPadding(dp(2), dp(2), dp(2), dp(2));

        LinearLayout inner = box(1);
        inner.setBackgroundColor(dark ? 0xFF12151C : Color.WHITE);
        appBarView = label("\u2630   " + fileName + "                      \u22EE", 15, th.onAccent);
        appBarView.setSingleLine();
        appBarView.setEllipsize(TextUtils.TruncateAt.END);
        appBarView.setPadding(dp(14), dp(14), dp(10), dp(14));
        appBarView.setBackgroundColor(th.accent);
        inner.addView(appBarView);
        scroller = new ScrollView(this);
        scroller.setFillViewport(true);
        canvas = box(1);
        View.OnDragListener canvasFallbackDrag = new View.OnDragListener() {
            public boolean onDrag(View v, DragEvent e) {
                if (dragged == null || root == null) return true;
                int actEv = e.getAction();
                if (actEv == DragEvent.ACTION_DRAG_LOCATION) {
                    View rootView = views.get(root);
                    if (rootView != null) aim(root, rootView, Math.max(0, Math.min(rootView.getWidth() - 1f, e.getX())), Math.max(0, Math.min(rootView.getHeight() - 1f, e.getY())));
                } else if (actEv == DragEvent.ACTION_DROP) {
                    if (dropTo == null) {
                        View rootView = views.get(root);
                        if (rootView != null) aim(root, rootView, e.getX(), e.getY());
                        if (dropTo == null && root.group() && !(root.full() && dragged.parent != root)) {
                            dropTo = root;
                            dropAt = root.kids.size();
                        }
                    }
                    removeGhost();
                    if (dropTo != null) moveAll(dropTo, dropAt);
                    dragged = null;
                    hideHint();
                }
                return true;
            }
        };
        canvas.setOnDragListener(canvasFallbackDrag);
        scroller.setOnDragListener(canvasFallbackDrag);
        scroller.addView(canvas);
        inner.addView(scroller, new LinearLayout.LayoutParams(-1, 0, 1));
        phone.addView(inner);
        stage.addView(phone, new FrameLayout.LayoutParams(dp(devW), dp(devH), Gravity.CENTER));
        stage.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                fit();
            }
        });

        buildEditor();
        buildBlocks();

        hint = new View(this);
        hint.setBackground(round(GREEN, 3, 0));
        hint.setElevation(dp(12));
        hideHint();
        stage.addView(hint, new FrameLayout.LayoutParams(1, 1));

        tip = label("", 12, th.fg);
        tip.setBackground(round(glassBg(), 14, th.border));
        tip.setPadding(dp(12), dp(7), dp(12), dp(7));
        tip.setElevation(dp(13));
        tip.setVisibility(View.GONE);
        stage.addView(tip, new FrameLayout.LayoutParams(-2, -2));

        trash = label("Drop here to delete", 13, Color.WHITE);
        trash.setGravity(Gravity.CENTER);
        trash.setBackground(round(0xEEDC2626, 18, 0));
        trash.setElevation(dp(13));
        trash.setVisibility(View.GONE);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, dp(52), Gravity.BOTTOM);
        tp.setMargins(dp(10), 0, dp(10), dp(8));
        stage.addView(trash, tp);
        trash.setOnDragListener(new View.OnDragListener() {
            public boolean onDrag(View v, DragEvent e) {
                if (e.getAction() == DragEvent.ACTION_DRAG_ENTERED) {
                    hideHint();
                    v.setScaleY(1.12f);
                } else {
                    v.setScaleY(1f);
                }
                if (e.getAction() == DragEvent.ACTION_DROP && dragged != null && dragged.parent != null) {
                    snapshot();
                    dragged.parent.kids.remove(dragged);
                    selected = null;
                    dragged = null;
                    render();
                }
                return true;
            }
        });

        stage.setOnDragListener(new View.OnDragListener() {
            public boolean onDrag(View v, DragEvent e) {
                if (e.getAction() == DragEvent.ACTION_DRAG_ENDED) {
                    stage.post(new Runnable() {
                        public void run() {
                            endDrag();
                        }
                    });
                }
                return e.getAction() != DragEvent.ACTION_DROP;
            }
        });

        quick = row();
        quick.setBackground(round(glassBg(), 18, th.border));
        quick.setElevation(dp(10));
        for (String k : new String[]{"Copy", "Props", "Up", "Down", "\u2715"}) chip(quick, k, false);
        stage.addView(quick, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        side = new ScrollView(this);
        GradientDrawable drawerBg = new GradientDrawable();
        drawerBg.setColor(VTheme.blend(th.bar, th.fg, th.light ? 0.03f : 0.06f));
        drawerBg.setCornerRadii(new float[]{dp(20), dp(20), dp(20), dp(20), 0, 0, 0, 0});
        drawerBg.setStroke(dp(1), th.border);
        side.setBackground(drawerBg);
        side.setElevation(dp(16));
        drawer = box(1);
        drawer.setPadding(dp(12), dp(8), dp(12), dp(12));
        side.addView(drawer);
        stage.addView(side, new FrameLayout.LayoutParams(-1, dp(260), Gravity.BOTTOM));

        library = box(1);
        GradientDrawable libBg = new GradientDrawable();
        libBg.setColor(glassBg());
        libBg.setStroke(dp(1), th.border);
        library.setBackground(libBg);
        library.setClickable(true);
        EditText search = new EditText(this);
        search.setHint("Search widgets");
        search.setSingleLine();
        search.setTextSize(12);
        search.setTextColor(th.fg);
        search.setHintTextColor(th.muted);
        search.setBackground(round(surfaceFill(), 10, th.border));
        search.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.setMargins(dp(8), dp(8), dp(8), dp(4));
        library.addView(search, slp);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence c, int a, int b, int d) {}
            public void onTextChanged(CharSequence c, int a, int b, int d) {
                query = c.toString().toLowerCase(Locale.US);
                palette();
            }
            public void afterTextChanged(Editable e) {}
        });
        catRow = row();
        catRow.setPadding(dp(6), dp(2), dp(6), dp(4));
        library.addView(scrollX(catRow));
        ScrollView ls = new ScrollView(this);
        cards = box(1);
        cards.setPadding(dp(8), 0, dp(8), dp(12));
        ls.addView(cards);
        library.addView(ls, new LinearLayout.LayoutParams(-1, 0, 1));
        body.addView(library, 0, new LinearLayout.LayoutParams(dp(152), -1));

        bottom = row();
        bottom.setBackgroundColor(glassBg());
        bottom.setPadding(dp(8), dp(8), dp(8), dp(8));
        page.addView(bottom);

        try {
            root = parse(initial);
            docNs = new LinkedHashMap<String, String>(nsSeen);
        } catch (Exception e) {
            root = create("LinearLayout (V)");
            root.a.put("android:layout_height", "match_parent");
        }
        applied = xml(root);
        palette();
        render();
        return page;
    }

    LinearLayout box(int o) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(o);
        return l;
    }

    LinearLayout row() {
        LinearLayout l = box(0);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(dp(6), dp(4), dp(6), dp(4));
        return l;
    }

    HorizontalScrollView scrollX(View v) {
        HorizontalScrollView h = new HorizontalScrollView(this);
        h.setHorizontalScrollBarEnabled(false);
        h.addView(v);
        return h;
    }

    void add(LinearLayout to, View v, int h, int m) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, h);
        p.setMargins(dp(m), dp(m), dp(m), 0);
        to.addView(v, p);
    }

    void full(FrameLayout to, View v, int m) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-1, -1);
        p.setMargins(dp(m), dp(m), dp(m), dp(m));
        to.addView(v, p);
    }

    TextView label(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    GradientDrawable round(int fill, int r, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(th != null ? th.r(Math.min(r, 16)) : Math.min(r, 12)));
        if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }

    TextView chip(LinearLayout to, final String k, boolean on) {
        boolean isCodeGen = k.equals("CodeGen");
        String display = isCodeGen ? "</>" : k;
        TextView t = label(display, 12, on ? th.onAccent : th.fg);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(10), dp(7), dp(10), dp(7));
        if (on) {
            t.setBackground(accentGradient(14));
        } else {
            t.setBackground(round(surfaceFill(), 14, th.border));
        }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.setMargins(dp(2), 0, dp(2), 0);
        to.addView(t, p);
        boolean bare = k.equals("Props") || k.equals("\u21B6") || k.equals("\u21B7") || k.equals("Save")
            || k.equals("\u22EE") || k.equals("Up") || k.equals("Down") || k.equals("Copy") || k.equals("\u2715");
        if (bare) {
            t.setText("");
            t.setContentDescription(k.equals("\u21B6") ? "Undo" : k.equals("\u21B7") ? "Redo" : k.equals("\u2715") ? "Delete" : k);
            icon(t, k, k.equals("\u2715") ? th.error : (on ? th.onAccent : th.fg), 0);
        } else if (isCodeGen) {
            t.setContentDescription("Generate Kotlin or Java code");
            t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            t.setTextColor(th.accent);
        }
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (k.contains("Run") || k.contains("Stop") || k.contains("Preview")) {
                    if (!leaveCode()) return;
                    mode = "Design";
                    live = !live;
                    ((TextView) v).setText(live ? "\u25A0 Stop" : "\u25B6 Preview");
                    render();
                } else {
                    action(k);
                }
            }
        });
        return t;
    }

    Drawable dots() {
        Bitmap b = Bitmap.createBitmap(dp(18), dp(18), Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(alpha(th.fg, th.light ? 0x22 : 0x24));
        new Canvas(b).drawCircle(dp(9), dp(9), dp(1), p);
        BitmapDrawable d = new BitmapDrawable(getResources(), b);
        d.setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        return d;
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    Node create(String label) {
        Node n = new Node(label.split(" ")[0]);
        String simple = XmlCodeGen.simpleType(n.tag);
        boolean group = n.group();
        n.a.put("android:layout_width", group || simple.equals("SeekBar")
            || simple.equals("Slider") || simple.equals("SearchView")
            || simple.equals("TabLayout") || simple.equals("LinearProgressIndicator")
            || simple.equals("RecyclerView") || simple.equals("MaterialToolbar")
            || simple.equals("BottomNavigationView") || simple.equals("TextInputLayout")
            || simple.equals("WebView") || simple.equals("CalendarView")
            ? "match_parent" : "wrap_content");
        n.a.put("android:layout_height", simple.equals("RecyclerView") ? "200dp"
            : (simple.equals("WebView") || simple.equals("CalendarView") ? "240dp" : "wrap_content"));
        if (simple.equals("LinearLayout")) n.a.put("android:orientation", label.endsWith("(H)") ? "horizontal" : "vertical");
        if (simple.equals("RadioGroup")) n.a.put("android:orientation", "vertical");
        if (simple.equals("GridLayout")) n.a.put("android:columnCount", "2");
        if (simple.matches("TextView|Button|CheckBox|RadioButton|Switch|ToggleButton")) n.a.put("android:text", simple);
        if (simple.equals("EditText")) n.a.put("android:hint", "Type here");
        if (simple.equals("View")) {
            n.a.put("android:layout_width", "48dp");
            n.a.put("android:layout_height", "48dp");
            n.a.put("android:background", "#CCCCCC");
        }
        return n;
    }

    static final String[][] ITEMS = {
        {"Layouts", "Linear(H)", "LinearLayout (H)", "row horizontal linear", "Row"},
        {"Layouts", "Linear(V)", "LinearLayout (V)", "column vertical linear", "Column"},
        {"Layouts", "ConstraintLayout", "androidx.constraintlayout.widget.ConstraintLayout", "constraint flexible container", "Frame"},
        {"Layouts", "RelativeLayout", "RelativeLayout", "relative anchor align", "Frame"},
        {"Layouts", "FrameLayout", "FrameLayout", "overlap stack box", "Frame"},
        {"Layouts", "GridLayout", "GridLayout", "grid columns rows", "Column"},
        {"Layouts", "TableLayout", "TableLayout", "table rows columns", "Column"},
        {"Layouts", "TableRow", "TableRow", "table row horizontal", "Row"},
        {"Layouts", "RadioGroup", "RadioGroup", "radio group single select", "Check"},
        {"Layouts", "ChipGroup", "com.google.android.material.chip.ChipGroup", "chip group tags filter", "Chip"},
        {"Layouts", "Scroll(V)", "ScrollView", "vertical scroll container", "Scroll"},
        {"Layouts", "Scroll(H)", "HorizontalScrollView", "sideways horizontal scroll", "Width"},
        {"Layouts", "NestedScroll", "androidx.core.widget.NestedScrollView", "nested scroll view", "Scroll"},
        {"Layouts", "SwipeRefresh", "androidx.swiperefreshlayout.widget.SwipeRefreshLayout", "pull refresh swipe", "Scroll"},
        {"Layouts", "RecyclerView", "androidx.recyclerview.widget.RecyclerView", "list recycler items", "Recycler"},

        {"Material 3", "MaterialButton", "com.google.android.material.button.MaterialButton", "m3 button tap pill", "Button"},
        {"Material 3", "FAB", "com.google.android.material.floatingactionbutton.FloatingActionButton", "floating action button", "New"},
        {"Material 3", "ExtendedFAB", "com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton", "extended fab button action", "Button"},
        {"Material 3", "MaterialCard", "com.google.android.material.card.MaterialCardView", "m3 card container", "Card"},
        {"Material 3", "TextInput", "com.google.android.material.textfield.TextInputLayout", "m3 outlined input field", "Input"},
        {"Material 3", "Toolbar", "com.google.android.material.appbar.MaterialToolbar", "m3 app bar toolbar", "Toolbar"},
        {"Material 3", "BottomNav", "com.google.android.material.bottomnavigation.BottomNavigationView", "m3 bottom navigation bar", "BottomNav"},
        {"Material 3", "TabLayout", "com.google.android.material.tabs.TabLayout", "m3 tabs navigation bar", "Toolbar"},
        {"Material 3", "Chip", "com.google.android.material.chip.Chip", "m3 filter chip pill", "Chip"},
        {"Material 3", "MaterialSwitch", "com.google.android.material.materialswitch.MaterialSwitch", "m3 toggle switch", "Switch"},
        {"Material 3", "Slider", "com.google.android.material.slider.Slider", "m3 range slider seek", "Seek"},
        {"Material 3", "LinearProgress", "com.google.android.material.progressindicator.LinearProgressIndicator", "m3 progress bar horizontal", "Seek"},
        {"Material 3", "CircularProgress", "com.google.android.material.progressindicator.CircularProgressIndicator", "m3 spinner loader progress", "Loader"},

        {"Widgets", "TextView", "TextView", "label text heading", "Text"},
        {"Widgets", "Button", "Button", "tap action button", "Button"},
        {"Widgets", "EditText", "EditText", "text input single line", "Input"},
        {"Widgets", "MultiLineText", "Preset:MultiLine", "notes textarea multiline edittext", "Input"},
        {"Widgets", "SearchView", "androidx.appcompat.widget.SearchView", "search query bar", "Input"},
        {"Widgets", "CheckBox", "CheckBox", "toggle check box", "Check"},
        {"Widgets", "RadioButton", "RadioButton", "single choice radio", "Check"},
        {"Widgets", "Switch", "Switch", "on off toggle switch", "Switch"},
        {"Widgets", "ToggleButton", "ToggleButton", "toggle pill button", "Switch"},
        {"Widgets", "Spinner", "Spinner", "dropdown select menu", "Text"},
        {"Widgets", "RatingBar", "RatingBar", "stars rating review", "Check"},
        {"Widgets", "SeekBar", "SeekBar", "slider seek bar", "Seek"},
        {"Widgets", "ProgressBar", "ProgressBar", "loading spinner", "Loader"},

        {"Media", "ImageView", "ImageView", "picture photo avatar image", "Image"},
        {"Media", "ImageButton", "ImageButton", "icon button image tap", "Image"},
        {"Media", "WebView", "WebView", "browser html webview", "Frame"},
        {"Media", "CalendarView", "CalendarView", "calendar date grid", "Card"},
        {"Media", "DatePicker", "DatePicker", "date picker calendar", "Card"},
        {"Media", "TimePicker", "TimePicker", "time clock picker", "Loader"},

        {"Blocks", "HeaderRow", "Preset:HeaderRow", "title button header row preset", "Row"},
        {"Blocks", "LoginBox", "Preset:LoginBox", "login form email password card preset", "Card"},
        {"Blocks", "ProfileCard", "Preset:ProfileCard", "avatar name bio card preset", "Card"},
        {"Blocks", "ActionBar", "Preset:ActionBar", "cancel confirm buttons row preset", "Row"},

        {"Other", "Space", "Space", "empty gap spacer", "Margin"},
        {"Other", "Divider", "Divider", "thin line separator", "Width"},
        {"Other", "View", "View", "plain block shape", "New"}
    };

    static final String[] CAT_FILTERS = {"All", "Layouts", "Material 3", "Widgets", "Media", "Blocks"};

    final HashSet<String> closed = new HashSet<String>();
    LinearLayout library;
    boolean props;

    void palette() {
        if (catRow != null) {
            catRow.removeAllViews();
            for (final String cat : CAT_FILTERS) {
                boolean on = cat.equals(paletteCat);
                String shortLbl = cat.equals("Material 3") ? "M3" : cat;
                TextView pill = label(shortLbl, 11, on ? th.onAccent : th.muted);
                pill.setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
                pill.setPadding(dp(8), dp(5), dp(8), dp(5));
                pill.setBackground(on ? accentGradient(8) : round(surfaceFill(), 8, th.border));
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
                cp.rightMargin = dp(4);
                catRow.addView(pill, cp);
                pill.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        paletteCat = cat;
                        palette();
                    }
                });
            }
        }

        cards.removeAllViews();
        String section = "";
        TextView make = label("+ Templates", 12, th.accent);
        make.setTypeface(null, Typeface.BOLD);
        make.setGravity(Gravity.CENTER);
        make.setPadding(0, dp(10), 0, dp(10));
        GradientDrawable dash = new GradientDrawable();
        dash.setColor(accentSoft());
        dash.setStroke(dp(1), th.accent, dp(5), dp(4));
        dash.setCornerRadius(dp(th.r(8)));
        make.setBackground(dash);
        add(cards, make, -2, 2);
        make.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (!ready()) return;
                if (selected == null || selected == root) {
                    templates();
                    return;
                }
                try {
                    edit(7);
                } catch (Exception e) {
                    toast("Could not save widget template");
                }
            }
        });

        for (final String[] c : ITEMS) {
            if (!"All".equals(paletteCat) && !c[0].equals(paletteCat)) continue;
            if (query.length() > 0 && !(c[0] + " " + c[1] + " " + c[2] + " " + c[3]).toLowerCase(Locale.US).contains(query)) continue;
            if (!c[0].equals(section)) {
                section = c[0];
                final String name = section;
                TextView h = label((closed.contains(name) && "All".equals(paletteCat) ? "\u25B8 " : "\u25BE ") + name, 11, th.accent);
                h.setTypeface(null, Typeface.BOLD);
                h.setPadding(dp(6), dp(12), 0, dp(6));
                cards.addView(h);
                h.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        if (!closed.remove(name)) closed.add(name);
                        palette();
                    }
                });
            }
            if (query.length() == 0 && "All".equals(paletteCat) && closed.contains(section)) continue;
            final LinearLayout itemRow = box(0);
            itemRow.setGravity(Gravity.CENTER_VERTICAL);
            itemRow.setBackground(round(surfaceFill(), 9, th.border));
            itemRow.setPadding(dp(8), dp(8), dp(6), dp(8));

            TextView t = label(c[1], 12, th.fg);
            t.setSingleLine();
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setGravity(Gravity.CENTER_VERTICAL);
            icon(t, c[4], th.muted, 0);
            t.setCompoundDrawablePadding(dp(6));
            itemRow.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView grip = label("\u22EE\u22EE", 11, th.muted);
            grip.setPadding(dp(4), dp(2), dp(2), dp(2));
            grip.setContentDescription("Drag " + c[1]);
            itemRow.addView(grip);

            add(cards, itemRow, -2, 3);
            itemRow.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (!ready()) return;
                    Node to = selected == null ? root : selected;
                    if (!to.group() || to.full()) to = to.parent == null ? root : to.parent;
                    insert(make(c[2]), to, to.kids.size());
                }
            });
            itemRow.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    if (!ready()) return true;
                    dragged = make(c[2]);
                    drag(itemRow);
                    return true;
                }
            });
            grip.setOnTouchListener(new View.OnTouchListener() {
                float sx, sy;
                boolean started;
                public boolean onTouch(View v, MotionEvent e) {
                    if (!ready()) return false;
                    if (e.getAction() == MotionEvent.ACTION_DOWN) {
                        sx = e.getRawX();
                        sy = e.getRawY();
                        started = false;
                        return true;
                    } else if (e.getAction() == MotionEvent.ACTION_MOVE && !started) {
                        if (Math.hypot(e.getRawX() - sx, e.getRawY() - sy) > dp(6)) {
                            started = true;
                            dragged = make(c[2]);
                            drag(itemRow);
                        }
                        return true;
                    }
                    return false;
                }
            });
        }
    }

    void showProps() {
        side.setVisibility(props && mode.equals("Design") && !live ? View.VISIBLE : View.GONE);
        fit();
    }

    View header;
    LinearLayout body, canvasBar, bottom;
    boolean full, grid, snapOn = true;

    TextView button(LinearLayout to, String text, int fg, int bg, int stroke, float weight, final Runnable run) {
        TextView t = label(text, 13, fg);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        if (bg != 0 || stroke != 0) t.setBackground(round(bg, 10, stroke));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(weight > 0 ? 0 : -2, -2, weight);
        p.setMargins(dp(2), 0, dp(2), 0);
        to.addView(t, p);
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                run.run();
            }
        });
        return t;
    }

    String deviceBadge() {
        for (int i = 0; i < DEVICE_SIZES.length; i++) {
            if (DEVICE_SIZES[i][0] == devW && DEVICE_SIZES[i][1] == devH) {
                if (devW >= 800) return "Tablet " + devW + "\u00D7" + devH;
                if (devW >= 600) return "Fold " + devW + "\u00D7" + devH;
                return devW + "\u00D7" + devH;
            }
        }
        return (devW >= 600 ? "Tablet " : "") + devW + "\u00D7" + devH;
    }

    void chrome() {
        boolean editing = mode.equals("Design") && !live;
        header.setVisibility(full ? View.GONE : View.VISIBLE);
        modes.setVisibility(full ? View.GONE : View.VISIBLE);
        bottom.setVisibility(full ? View.GONE : View.VISIBLE);
        library.setVisibility(editing && !full ? View.VISIBLE : View.GONE);

        if (undoBtn != null) {
            undoBtn.setAlpha(undo.isEmpty() ? 0.35f : 1f);
        }
        if (redoBtn != null) {
            redoBtn.setAlpha(redo.isEmpty() ? 0.35f : 1f);
        }

        modes.removeAllViews();
        modes.setBackground(round(surfaceFill(), 12, th.border));
        final String[][] tabs = {{"View", "Design"}, {"Event", "Blocks"}, {"XML", "Code"}};
        for (final String[] tab : tabs) {
            boolean on = tab[1].equals(mode);
            TextView tv = button(modes, tab[0], on ? th.onAccent : th.fg, on ? th.accent : 0, 0, 1, new Runnable() {
                public void run() {
                    live = false;
                    action(tab[1]);
                    render();
                }
            });
            if (on) {
                tv.setBackground(accentGradient(10));
                tv.setTypeface(null, Typeface.BOLD);
            }
        }

        canvasBar.removeAllViews();
        canvasBar.setVisibility(mode.equals("Design") ? View.VISIBLE : View.GONE);
        button(canvasBar, deviceBadge(), th.fg, surfaceFill(), th.border, 0, new Runnable() {
            public void run() {
                deviceMenu();
            }
        });
        canvasBar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        button(canvasBar, "#", grid ? th.accent : th.muted, grid ? accentSoft() : 0, grid ? alpha(th.accent, 0x66) : 0, 0, new Runnable() {
            public void run() {
                grid = !grid;
                render();
            }
        });
        button(canvasBar, "Snap", snapOn ? th.accent : th.muted, snapOn ? accentSoft() : 0, snapOn ? alpha(th.accent, 0x66) : 0, 0, new Runnable() {
            public void run() {
                snapOn = !snapOn;
                chrome();
            }
        });
        button(canvasBar, Math.round(zoom * 100) + "%", th.fg, surfaceFill(), th.border, 0, new Runnable() {
            public void run() {
                action("Zoom");
                chrome();
            }
        });
        button(canvasBar, "\u26F6", th.fg, surfaceFill(), th.border, 0, new Runnable() {
            public void run() {
                full = !full;
                chrome();
            }
        });

        bottom.removeAllViews();
        button(bottom, fileName + "  \u25BE", th.fg, surfaceFill(), th.border, 1, new Runnable() {
            public void run() {
                moreMenu();
            }
        });
        TextView runBtn = button(bottom, live ? "\u25A0 Stop" : "\u25B6 Run", th.onAccent, th.accent, 0, 0, new Runnable() {
            public void run() {
                if (leaveCode()) {
                    mode = "Design";
                    live = !live;
                    render();
                }
            }
        });
        if (!live) runBtn.setBackground(accentGradient(12));
        else runBtn.setBackground(round(th.error, 12, 0));
        runBtn.setTypeface(null, Typeface.BOLD);
        button(bottom, "Props", props ? th.accent : th.fg, props ? accentSoft() : surfaceFill(), props ? alpha(th.accent, 0x66) : th.border, 0, new Runnable() {
            public void run() {
                action("Props");
            }
        });
    }

    void moreMenu() {
        new Sheet(act, th)
            .title("Designer Tools", fileName + " \u2022 " + deviceBadge())
            .action(Ic.CODE, "Generate Kotlin / Java Code", "Create findViewById bindings and click listeners", false, new Runnable() {
                public void run() {
                    showCodeGen();
                }
            })
            .action(Ic.EDIT, "Properties Panel", props ? "Hide selected view properties" : "Show selected view properties", false, new Runnable() {
                public void run() {
                    action("Props");
                }
            })
            .action(Ic.DESKTOP, "Preview Size & Theme", "Phone, foldable, tablet viewports & light/dark", false, new Runnable() {
                public void run() {
                    deviceMenu();
                }
            })
            .action(Ic.GRID, "Component Tree", "Browse and select nested views", false, new Runnable() {
                public void run() {
                    action("Tree");
                }
            })
            .action(Ic.COPY, "Edit & Multi-Select", "Copy, paste, duplicate, wrap or save widget", false, new Runnable() {
                public void run() {
                    action("Edit");
                }
            })
            .action(Ic.WARN, "Check Layout Problems", "Inspect duplicate IDs, sizing, overflow & accessibility", false, new Runnable() {
                public void run() {
                    problems();
                }
            })
            .action(Ic.SAVE, "Layout & Export", "Apply to editor, copy XML, paste or reset", false, new Runnable() {
                public void run() {
                    if (leaveCode()) saveMenu();
                }
            })
            .action(Ic.BOX, "Saved Templates", "Insert a previously saved widget snippet", false, new Runnable() {
                public void run() {
                    if (ready()) templates();
                }
            })
            .done("Close")
            .show();
    }

    Node make(String kind) {
        if (kind.equals("Divider")) {
            Node n = create("View");
            n.a.put("android:layout_width", "match_parent");
            n.a.put("android:layout_height", "1dp");
            return n;
        }
        if (kind.equals("RadioButton")) {
            Node n = create(kind);
            n.a.put("android:text", kind);
            return n;
        }
        if (kind.equals("com.google.android.material.button.MaterialButton")) {
            Node n = create(kind);
            n.a.put("android:text", "Action");
            n.a.put("app:cornerRadius", "12dp");
            return n;
        }
        if (kind.equals("com.google.android.material.floatingactionbutton.FloatingActionButton")) {
            Node n = create(kind);
            n.a.put("android:contentDescription", "Add");
            n.a.put("android:src", "@android:drawable/ic_input_add");
            return n;
        }
        if (kind.equals("com.google.android.material.card.MaterialCardView")) {
            Node n = create(kind);
            n.a.put("android:layout_width", "match_parent");
            n.a.put("android:layout_height", "wrap_content");
            n.a.put("android:layout_margin", "8dp");
            n.a.put("app:cardCornerRadius", "16dp");
            n.a.put("app:cardElevation", "2dp");
            n.a.put("app:contentPadding", "16dp");
            Node inner = create("LinearLayout (V)");
            inner.a.put("android:layout_width", "match_parent");
            inner.a.put("android:layout_height", "wrap_content");
            Node title = create("TextView");
            title.a.put("android:text", "Card Title");
            title.a.put("android:textSize", "16sp");
            title.a.put("android:textStyle", "bold");
            title.parent = inner;
            inner.kids.add(title);
            inner.parent = n;
            n.kids.add(inner);
            return n;
        }
        if (kind.equals("com.google.android.material.textfield.TextInputLayout")) {
            Node n = create(kind);
            n.a.put("android:layout_width", "match_parent");
            n.a.put("android:layout_height", "wrap_content");
            n.a.put("android:hint", "Input label");
            Node edit = create("com.google.android.material.textfield.TextInputEditText");
            edit.a.put("android:layout_width", "match_parent");
            edit.a.put("android:layout_height", "wrap_content");
            edit.parent = n;
            n.kids.add(edit);
            return n;
        }
        if (kind.equals("com.google.android.material.appbar.MaterialToolbar")) {
            Node n = create(kind);
            n.a.put("android:layout_width", "match_parent");
            n.a.put("android:layout_height", "wrap_content");
            n.a.put("app:title", "Screen Title");
            return n;
        }
        if (kind.equals("com.google.android.material.bottomnavigation.BottomNavigationView")) {
            Node n = create(kind);
            n.a.put("android:layout_width", "match_parent");
            n.a.put("android:layout_height", "wrap_content");
            return n;
        }
        if (kind.equals("com.google.android.material.chip.Chip")) {
            Node n = create(kind);
            n.a.put("android:text", "Filter");
            return n;
        }
        if (kind.equals("com.google.android.material.materialswitch.MaterialSwitch")) {
            Node n = create(kind);
            n.a.put("android:text", "Enable option");
            return n;
        }
        if (kind.equals("androidx.recyclerview.widget.RecyclerView")) {
            Node n = create(kind);
            n.a.put("android:layout_width", "match_parent");
            n.a.put("android:layout_height", "220dp");
            n.a.put("app:layoutManager", "androidx.recyclerview.widget.LinearLayoutManager");
            n.a.put("tools:listitem", "@android:layout/simple_list_item_2");
            return n;
        }
        if (kind.equals("com.google.android.material.chip.ChipGroup")) {
            Node n = create(kind);
            n.a.put("android:layout_width", "match_parent");
            n.a.put("android:layout_height", "wrap_content");
            n.a.put("app:singleSelection", "true");
            String[] labels = {"All", "Featured", "Recent"};
            for (String lbl : labels) {
                Node ch = make("com.google.android.material.chip.Chip");
                ch.a.put("android:text", lbl);
                ch.parent = n;
                n.kids.add(ch);
            }
            return n;
        }
        if (kind.equals("RadioGroup")) {
            Node n = create(kind);
            for (int i = 1; i <= 2; i++) {
                Node rb = make("RadioButton");
                rb.a.put("android:text", "Option " + i);
                rb.parent = n;
                n.kids.add(rb);
            }
            return n;
        }
        if (kind.equals("TableRow")) {
            Node n = create(kind);
            n.a.put("android:layout_width", "match_parent");
            n.a.put("android:layout_height", "wrap_content");
            return n;
        }
        if (kind.equals("com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton")) {
            Node n = create(kind);
            n.a.put("android:text", "New Item");
            return n;
        }
        if (kind.equals("com.google.android.material.tabs.TabLayout")) {
            Node n = create(kind);
            n.a.put("android:layout_width", "match_parent");
            n.a.put("android:layout_height", "wrap_content");
            return n;
        }
        if (kind.equals("androidx.appcompat.widget.SearchView")) {
            Node n = create(kind);
            n.a.put("android:layout_width", "match_parent");
            n.a.put("android:layout_height", "wrap_content");
            n.a.put("app:queryHint", "Search...");
            return n;
        }
        if (kind.equals("com.google.android.material.slider.Slider")) {
            Node n = create(kind);
            n.a.put("android:layout_width", "match_parent");
            n.a.put("android:layout_height", "wrap_content");
            n.a.put("android:valueFrom", "0");
            n.a.put("android:valueTo", "100");
            return n;
        }
        if (kind.equals("com.google.android.material.progressindicator.LinearProgressIndicator")) {
            Node n = create(kind);
            n.a.put("android:layout_width", "match_parent");
            n.a.put("android:layout_height", "wrap_content");
            n.a.put("android:progress", "65");
            return n;
        }
        if (kind.equals("com.google.android.material.progressindicator.CircularProgressIndicator")) {
            Node n = create(kind);
            n.a.put("android:indeterminate", "true");
            return n;
        }
        if (kind.equals("ImageButton")) {
            Node n = create(kind);
            n.a.put("android:src", "@android:drawable/ic_menu_send");
            n.a.put("android:contentDescription", "Icon Button");
            return n;
        }
        if (kind.equals("ToggleButton")) {
            Node n = create(kind);
            n.a.put("android:textOn", "ON");
            n.a.put("android:textOff", "OFF");
            return n;
        }
        if (kind.equals("RatingBar")) {
            Node n = create(kind);
            n.a.put("android:numStars", "5");
            n.a.put("android:rating", "4");
            return n;
        }
        if (kind.equals("Preset:MultiLine")) {
            Node n = create("EditText");
            n.a.put("android:layout_width", "match_parent");
            n.a.put("android:layout_height", "wrap_content");
            n.a.put("android:hint", "Write detailed notes...");
            n.a.put("android:minLines", "4");
            n.a.put("android:gravity", "top|start");
            n.a.put("android:inputType", "textMultiLine");
            return n;
        }
        if (kind.equals("Preset:HeaderRow")) {
            Node row = create("LinearLayout (H)");
            row.a.put("android:padding", "12dp");
            row.a.put("android:gravity", "center_vertical");
            Node ttl = create("TextView");
            ttl.a.put("android:text", "Section Title");
            ttl.a.put("android:textSize", "18sp");
            ttl.a.put("android:textStyle", "bold");
            ttl.a.put("android:layout_width", "0dp");
            ttl.a.put("android:layout_weight", "1");
            Node btn = make("com.google.android.material.button.MaterialButton");
            btn.a.put("android:text", "See All");
            attach(row, ttl);
            attach(row, btn);
            return row;
        }
        if (kind.equals("Preset:LoginBox")) {
            Node card = create("com.google.android.material.card.MaterialCardView");
            card.a.put("android:layout_width", "match_parent");
            card.a.put("android:layout_height", "wrap_content");
            card.a.put("android:layout_margin", "12dp");
            card.a.put("app:cardCornerRadius", "16dp");
            card.a.put("app:contentPadding", "16dp");
            Node col = create("LinearLayout (V)");
            Node ttl = create("TextView");
            ttl.a.put("android:text", "Sign In");
            ttl.a.put("android:textSize", "20sp");
            ttl.a.put("android:textStyle", "bold");
            ttl.a.put("android:layout_marginBottom", "12dp");
            Node email = make("com.google.android.material.textfield.TextInputLayout");
            email.a.put("android:hint", "Email");
            email.a.put("android:layout_marginBottom", "8dp");
            Node pass = make("com.google.android.material.textfield.TextInputLayout");
            pass.a.put("android:hint", "Password");
            pass.a.put("android:layout_marginBottom", "14dp");
            Node submit = make("com.google.android.material.button.MaterialButton");
            submit.a.put("android:layout_width", "match_parent");
            submit.a.put("android:text", "Continue");
            attach(col, ttl);
            attach(col, email);
            attach(col, pass);
            attach(col, submit);
            attach(card, col);
            return card;
        }
        if (kind.equals("Preset:ProfileCard")) {
            Node card = create("com.google.android.material.card.MaterialCardView");
            card.a.put("android:layout_width", "match_parent");
            card.a.put("android:layout_height", "wrap_content");
            card.a.put("android:layout_margin", "8dp");
            card.a.put("app:cardCornerRadius", "16dp");
            card.a.put("app:contentPadding", "14dp");
            Node row = create("LinearLayout (H)");
            row.a.put("android:gravity", "center_vertical");
            Node avatar = create("ImageView");
            avatar.a.put("android:layout_width", "52dp");
            avatar.a.put("android:layout_height", "52dp");
            avatar.a.put("android:layout_marginRight", "12dp");
            avatar.a.put("android:contentDescription", "Avatar");
            Node meta = create("LinearLayout (V)");
            meta.a.put("android:layout_width", "0dp");
            meta.a.put("android:layout_weight", "1");
            Node name = create("TextView");
            name.a.put("android:text", "Alex Rivera");
            name.a.put("android:textSize", "16sp");
            name.a.put("android:textStyle", "bold");
            Node bio = create("TextView");
            bio.a.put("android:text", "Mobile Developer");
            bio.a.put("android:textSize", "13sp");
            attach(meta, name);
            attach(meta, bio);
            attach(row, avatar);
            attach(row, meta);
            attach(card, row);
            return card;
        }
        if (kind.equals("Preset:ActionBar")) {
            Node row = create("LinearLayout (H)");
            row.a.put("android:padding", "8dp");
            Node cancel = create("Button");
            cancel.a.put("android:text", "Cancel");
            cancel.a.put("android:layout_width", "0dp");
            cancel.a.put("android:layout_weight", "1");
            cancel.a.put("android:layout_marginRight", "8dp");
            Node ok = make("com.google.android.material.button.MaterialButton");
            ok.a.put("android:text", "Confirm");
            ok.a.put("android:layout_width", "0dp");
            ok.a.put("android:layout_weight", "1");
            attach(row, cancel);
            attach(row, ok);
            return row;
        }
        return create(kind);
    }

    static void attach(Node parent, Node child) {
        child.parent = parent;
        parent.kids.add(child);
    }

    boolean ready() {
        if (live || !mode.equals("Design")) {
            toast("Switch to Design mode first");
            return false;
        }
        return true;
    }

    boolean leaveCode() {
        if (!mode.equals("Code") || code.getText().toString().equals(xml(root))) return true;
        try {
            Node n = parse(code.getText().toString());
            snapshot();
            root = n;
            selected = null;
            return true;
        } catch (Exception e) {
            toast("Invalid XML: " + e.getMessage());
            return false;
        }
    }

    void saveMenu() {
        new Sheet(act, th)
            .title("Layout Actions", fileName)
            .action(Ic.SAVE, "Apply to Code Editor", "Write the current design back into the open XML tab", false, new Runnable() {
                public void run() {
                    syncHost();
                    toast("Applied to editor");
                }
            })
            .action(Ic.COPY, "Copy XML", "Copy formatted layout XML to clipboard", false, new Runnable() {
                public void run() {
                    ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("xml", xml(root)));
                    toast("XML copied");
                }
            })
            .action(Ic.CODE, "Paste XML (Replace Layout)", "Import XML layout from clipboard", false, new Runnable() {
                public void run() {
                    try {
                        ClipData c = ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).getPrimaryClip();
                        String t = c == null || c.getItemCount() == 0 ? "" : String.valueOf(c.getItemAt(0).coerceToText(XmlDesigner.this));
                        Node imported = parse(t);
                        snapshot();
                        root = imported;
                        docNs = new LinkedHashMap<String, String>(nsSeen);
                        selected = null;
                        mode = "Design";
                        live = false;
                        render();
                        toast("Layout pasted");
                    } catch (Exception e) {
                        toast("Clipboard does not contain valid XML: " + e.getMessage());
                    }
                }
            })
            .action(Ic.TRASH, "Reset Layout", "Replace current views with an empty vertical LinearLayout", true, new Runnable() {
                public void run() {
                    new Sheet(act, th)
                        .title("Reset layout?", "The current layout will be replaced with a clean vertical LinearLayout.")
                        .buttons("Cancel", "Reset", true, new Sheet.Go() {
                            public boolean run() {
                                snapshot();
                                root = create("LinearLayout (V)");
                                root.a.put("android:layout_width", "match_parent");
                                root.a.put("android:layout_height", "match_parent");
                                selected = null;
                                mode = "Design";
                                live = false;
                                render();
                                return true;
                            }
                        })
                        .show();
                }
            })
            .done("Close")
            .show();
    }

    void action(String k) {
        if (k.equals("Design") || k.equals("Blocks") || k.equals("Code")) {
            if (!leaveCode()) return;
            mode = k;
            if (k.equals("Blocks") && selected != null && selected != root) event = idOf(selected);
            if (k.equals("Code")) {
                code.setText(xml(root));
                jumpToSelected();
            }
            render();
        } else if (k.equals("Edit")) {
            if (ready()) editMenu();
        } else if (k.equals("Device")) {
            deviceMenu();
        } else if (k.equals("Check")) {
            problems();
        } else if (k.equals("Props")) {
            if (ready()) {
                props = !props;
                showProps();
                chrome();
            }
        } else if (k.equals("Tree")) {
            if (ready()) tree();
        } else if (k.equals("CodeGen") || k.equals("Java")) {
            if (leaveCode()) showCodeGen();
        } else if (k.equals("Zoom")) {
            zoom = zoom > 0.9f ? 0.85f : zoom > 0.75f ? 0.7f : 1f;
            fit();
            quick.setVisibility(View.GONE);
            toast(Math.round(zoom * 100) + "%");
        } else if (k.equals("Save")) {
            if (leaveCode()) saveMenu();
        } else if (k.equals("\u21B6")) {
            if (mode.equals("Code")) {
                toast("Switch to Design or Blocks to undo layout changes");
                return;
            }
            if (undo.isEmpty()) {
                toast("Nothing to undo");
                return;
            }
            history(undo, redo);
        } else if (k.equals("\u21B7")) {
            if (mode.equals("Code")) {
                toast("Switch to Design or Blocks to redo layout changes");
                return;
            }
            if (redo.isEmpty()) {
                toast("Nothing to redo");
                return;
            }
            history(redo, undo);
        } else if (k.equals("\u22EE")) {
            moreMenu();
        } else if (!ready()) {
            return;
        } else if (selected == null) {
            toast("Select a view first");
        } else if (!k.equals(prop) && Arrays.asList(PROPS).contains(k) && !k.equals("Delete") && !k.equals("Parent")) {
            prop = k;
            select(selected);
            action(k);
        } else if (k.equals("ID")) ask("android:id");
        else if (k.equals("Parent")) {
            if (selected.parent != null) select(selected.parent);
        } else if (k.equals("Width")) pick("android:layout_width", new String[]{"match_parent", "wrap_content", "Custom..."});
        else if (k.equals("Height")) pick("android:layout_height", new String[]{"match_parent", "wrap_content", "Custom..."});
        else if (k.equals("Gravity")) pick("android:gravity", new String[]{"center", "center_horizontal", "center_vertical", "start", "end", "bottom"});
        else if (k.equals("Layout Gravity")) pick("android:layout_gravity", new String[]{"center", "center_horizontal", "center_vertical", "start", "end", "bottom"});
        else if (k.equals("Text Style")) pick("android:textStyle", new String[]{"normal", "bold", "italic", "bold|italic"});
        else if (k.equals("Padding")) ask("android:padding");
        else if (k.equals("Margin")) ask("android:layout_margin");
        else if (k.equals("Text")) ask("android:text");
        else if (k.equals("Hint")) ask("android:hint");
        else if (k.equals("Title")) ask("app:title");
        else if (k.equals("Text Size")) ask("android:textSize");
        else if (k.equals("Text Color")) pick("android:textColor", SWATCHES);
        else if (k.equals("Corner Radius")) ask(selected.tag.endsWith("CardView") ? "app:cardCornerRadius" : "app:cornerRadius");
        else if (k.equals("Visibility")) pick("android:visibility", new String[]{"visible", "invisible", "gone"});
        else if (k.equals("Description")) ask("android:contentDescription");
        else if (k.equals("Background")) ask("android:background");
        else if (k.equals("Bg Color")) pick("android:background", SWATCHES);
        else if (k.equals("Alpha")) ask("android:alpha");
        else if (k.equals("Rotate")) ask("android:rotation");
        else if (k.equals("Translation")) pick("", new String[]{"android:translationX", "android:translationY"});
        else if (k.equals("Scale")) pick("", new String[]{"android:scaleX", "android:scaleY"});
        else if (k.equals("Events")) ask("android:onClick");
        else if (k.equals("Inject")) ask("");
        else if (selected == root) {
            toast("Cannot apply this action to the root layout");
        } else {
            Node p = selected.parent;
            int i = p.kids.indexOf(selected);
            if (k.equals("Delete") || k.equals("\u2715")) {
                snapshot();
                p.kids.remove(i);
                selected = null;
                render();
            } else if (k.equals("Copy")) {
                if (p.full()) {
                    toast("ScrollView can hold only one child");
                    return;
                }
                try {
                    Node c = parse(xml(selected));
                    clearIds(c);
                    insert(c, p, i + 1);
                } catch (Exception e) {
                    toast("Copy failed");
                }
            } else {
                int j = i + (k.equals("Up") ? -1 : 1);
                if (j >= 0 && j < p.kids.size()) {
                    snapshot();
                    Collections.swap(p.kids, i, j);
                    render();
                }
            }
        }
    }

    static final String[] SWATCHES = {"#FFFFFF", "#000000", "#0A84FF", "#34C759", "#E86A17", "#DC2626", "#7C3AED", "#9CA3AF", "Custom..."};

    void pick(final String key, final String[] items) {
        String current = key.length() > 0 ? selected.a.get(key) : null;
        Sheet sh = new Sheet(act, th).title(key.length() == 0 ? "Choose attribute" : key, null);
        for (final String item : items) {
            sh.option(item, item.equals(current), new Runnable() {
                public void run() {
                    if (key.length() == 0) ask(items[Arrays.asList(items).indexOf(item)]);
                    else if (item.equals("Custom...")) ask(key);
                    else {
                        snapshot();
                        for (Node q : targets()) q.a.put(key, item);
                        render();
                    }
                }
            });
        }
        sh.done("Cancel").show();
    }

    void ask(final String key) {
        final Sheet sh = new Sheet(act, th).title(key.length() == 0 ? "Inject Attribute" : key,
            key.length() == 0 ? "Format: android:name=value or app:name=value" : "Leave empty to remove this attribute");
        String old = key.length() == 0 ? "" : selected.a.get(key);
        final EditText e = sh.field(key.length() == 0 ? "app:cornerRadius=12dp" : "16dp / #0A84FF / text", old == null ? "" : old);
        sh.buttons("Cancel", "Apply", new Sheet.Go() {
            public boolean run() {
                String k = key, v = e.getText().toString();
                if (k.length() == 0) {
                    int at = v.indexOf('=');
                    if (at < 1 || !v.substring(0, at).trim().matches("(android|app|tools):[A-Za-z0-9_]+")) {
                        toast("Format: android:name=value");
                        return false;
                    }
                    k = v.substring(0, at).trim();
                    v = v.substring(at + 1).trim();
                }
                if (k.equals("android:id") && v.length() > 0 && !v.startsWith("@")) v = "@+id/" + v;
                snapshot();
                for (Node q : k.equals("android:id") ? Collections.singletonList(selected) : targets()) {
                    if (v.length() == 0) q.a.remove(k);
                    else q.a.put(k, v);
                }
                render();
                return true;
            }
        }).show();
    }

    void render() {
        chrome();
        boolean design = mode.equals("Design");
        phone.setVisibility(design ? View.VISIBLE : View.GONE);
        codeBox.setVisibility(mode.equals("Code") ? View.VISIBLE : View.GONE);
        stage.setPadding(0, 0, 0, 0);
        blocks.setVisibility(mode.equals("Blocks") ? View.VISIBLE : View.GONE);
        showProps();
        views.clear();
        canvas.removeAllViews();
        ViewGroup.LayoutParams p = params(root, canvas);
        if (p.height == -1) ((LinearLayout.LayoutParams) p).weight = 1;
        if (appBarView != null) {
            appBarView.setBackgroundColor(dark ? 0xFF1C2336 : th.accent);
            appBarView.setTextColor(dark ? 0xFFEAF0FF : th.onAccent);
        }
        canvas.setBackgroundColor(dark ? 0xFF12151C : Color.WHITE);
        canvas.addView(build(root), p);
        select(selected);
        if (Build.VERSION.SDK_INT >= 23) scroller.setForeground(grid && !live ? dots() : null);
        if (mode.equals("Blocks")) showBlocks();
        syncHost();
    }

    void select(Node n) {
        View old = views.get(selected);
        selected = n;
        outline(old, false);
        View v = views.get(n);
        outline(v, true);
        if (multi) for (Node q : all()) outline(views.get(q), picks.contains(q) || q == n && n == root);
        status.setText(n == null ? "Tap = select  \u2022  Long press = drag"
            : "Selected: " + XmlCodeGen.simpleType(n.tag) + " " + n.get("id", "").replace("@+id/", ""));
        drawer.removeAllViews();
        drawer.addView(label("PROPERTIES", 11, th.muted));
        for (String k : PROPS) {
            if (k.startsWith("#")) {
                TextView h = label(k.substring(1), 11, th.accent);
                h.setTypeface(null, Typeface.BOLD);
                h.setPadding(0, dp(10), 0, dp(2));
                drawer.addView(h);
                continue;
            }
            TextView t = chip(drawer, k, false);
            t.setGravity(Gravity.START);
            t.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
            boolean on = k.equals(prop);
            int col = k.equals("Delete") ? th.error : on ? th.accent : th.fg;
            t.setTextSize(12);
            t.setSingleLine();
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setTextColor(col);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setPadding(dp(10), dp(8), dp(8), dp(8));
            t.setBackground(round(on ? accentSoft() : surfaceFill(), 10, on ? th.accent : th.border));
            ((LinearLayout.LayoutParams) t.getLayoutParams()).topMargin = dp(4);
            icon(t, k, col, 0);
        }
        quick.setVisibility(View.GONE);
        if (v != null && n != root && !live && mode.equals("Design")) {
            stage.post(new Runnable() {
                public void run() {
                    View x = views.get(selected);
                    if (x == null) return;
                    int[] a = new int[2], b = new int[2];
                    x.getLocationInWindow(a);
                    stage.getLocationInWindow(b);
                    quick.setTranslationY(Math.max(dp(4), a[1] - b[1] - dp(46)));
                    quick.setVisibility(View.VISIBLE);
                }
            });
        }
    }

    void outline(View v, boolean on) {
        if (v == null || Build.VERSION.SDK_INT < 23) return;
        v.setForeground(live ? null : on ? new Frame(getResources().getDisplayMetrics().density, th.accent) : null);
    }

    void applyContainerCue(View v, Node n) {
        if (live || Build.VERSION.SDK_INT < 23) return;
        if (n.group() && n.kids.isEmpty()) {
            v.setForeground(new EmptyHint(getResources().getDisplayMetrics().density, th.accent, XmlCodeGen.simpleType(n.tag)));
        }
    }

    View build(final Node n) {
        final View v;
        String simple = XmlCodeGen.simpleType(n.tag);
        if (simple.equals("LinearLayout") || simple.equals("RadioGroup") || simple.equals("TableRow")) {
            boolean vert = simple.equals("RadioGroup") ? !n.get("orientation", "vertical").equals("horizontal") : n.get("orientation", "horizontal").equals("vertical");
            v = box(vert ? 1 : 0);
        } else if (simple.equals("TableLayout")) {
            v = box(1);
        } else if (simple.equals("ChipGroup")) {
            v = box(0);
        } else if (simple.equals("FrameLayout") || simple.equals("ConstraintLayout") || simple.equals("RelativeLayout")
            || simple.equals("GridLayout") || simple.equals("CoordinatorLayout") || simple.equals("SwipeRefreshLayout")
            || simple.equals("DrawerLayout")) {
            v = new FrameLayout(this);
        } else if (simple.equals("ScrollView") || simple.equals("NestedScrollView")) v = new ScrollView(this);
        else if (simple.equals("HorizontalScrollView")) v = new HorizontalScrollView(this);
        else if (simple.equals("MaterialCardView") || simple.equals("CardView")) {
            FrameLayout card = new FrameLayout(this);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(parseColorOr(n.attr("app:cardBackgroundColor", n.get("background", "")), dark ? 0xFF1D2434 : 0xFFFFFFFF));
            int cr = Math.max(dp(4), dimOr(n.attr("app:cardCornerRadius", ""), dp(14)));
            bg.setCornerRadius(cr);
            bg.setStroke(dp(1), dark ? 0x33FFFFFF : 0x1F000000);
            card.setBackground(bg);
            int cp = dimOr(n.attr("app:contentPadding", ""), dp(12));
            card.setPadding(cp, cp, cp, cp);
            card.setElevation(dimOr(n.attr("app:cardElevation", ""), dp(2)));
            v = card;
        } else if (simple.equals("TextInputLayout")) {
            LinearLayout wrap = box(1);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(dark ? 0x16FFFFFF : 0x08000000);
            bg.setCornerRadius(dp(10));
            bg.setStroke(dp(1), dark ? 0x55FFFFFF : 0x44000000);
            wrap.setBackground(bg);
            wrap.setPadding(dp(12), dp(8), dp(12), dp(8));
            String hintText = n.get("hint", n.attr("app:hint", "Input"));
            TextView cap = label(hintText, 10, th.accent);
            wrap.addView(cap);
            if (n.kids.isEmpty()) {
                EditText ed = new EditText(this);
                ed.setHint(hintText);
                ed.setTextSize(14);
                ed.setTextColor(dark ? 0xFFEAF0FF : 0xFF111827);
                ed.setHintTextColor(dark ? 0xFF94A3B8 : 0xFF64748B);
                ed.setBackgroundColor(0);
                ed.setPadding(0, dp(4), 0, dp(4));
                wrap.addView(ed);
            }
            v = wrap;
        } else if (simple.equals("MaterialToolbar") || simple.equals("Toolbar")) {
            LinearLayout bar = box(0);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setMinimumHeight(dp(56));
            bar.setPadding(dp(14), dp(10), dp(14), dp(10));
            bar.setBackgroundColor(parseColorOr(n.get("background", ""), dark ? 0xFF1A2233 : th.accent));
            TextView nav = label("\u2630", 16, dark ? 0xFFEAF0FF : th.onAccent);
            nav.setPadding(0, 0, dp(14), 0);
            bar.addView(nav);
            String titleStr = n.attr("app:title", n.get("title", "Toolbar"));
            TextView ttl = label(titleStr, 17, dark ? 0xFFEAF0FF : th.onAccent);
            ttl.setTypeface(null, Typeface.BOLD);
            bar.addView(ttl, new LinearLayout.LayoutParams(0, -2, 1));
            bar.addView(label("\u22EE", 18, dark ? 0xFFEAF0FF : th.onAccent));
            v = bar;
        } else if (simple.equals("BottomNavigationView")) {
            LinearLayout nav = box(0);
            nav.setGravity(Gravity.CENTER_VERTICAL);
            nav.setMinimumHeight(dp(60));
            nav.setPadding(dp(8), dp(6), dp(8), dp(6));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(parseColorOr(n.get("background", ""), dark ? 0xFF182032 : 0xFFF8FAFC));
            bg.setStroke(dp(1), dark ? 0x26FFFFFF : 0x1A000000);
            nav.setBackground(bg);
            String[] tabs = {"\u2302 Home", "\u2606 Explore", "\u25CB Profile"};
            for (int i = 0; i < tabs.length; i++) {
                TextView item = label(tabs[i], 11, i == 0 ? th.accent : (dark ? 0xFF94A3B8 : 0xFF64748B));
                item.setGravity(Gravity.CENTER);
                item.setPadding(dp(8), dp(8), dp(8), dp(8));
                if (i == 0) {
                    item.setBackground(round(accentSoft(), 14, 0));
                    item.setTypeface(null, Typeface.BOLD);
                }
                nav.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
            }
            v = nav;
        } else if (simple.equals("RecyclerView")) {
            LinearLayout rv = box(1);
            GradientDrawable boxBg = new GradientDrawable();
            boxBg.setColor(dark ? 0x12FFFFFF : 0x0A000000);
            boxBg.setCornerRadius(dp(10));
            boxBg.setStroke(dp(1), alpha(th.accent, 0x66), dp(5), dp(3));
            rv.setBackground(boxBg);
            rv.setPadding(dp(8), dp(6), dp(8), dp(8));
            TextView hdr = label("RecyclerView \u2022 LinearLayoutManager", 10, th.accent);
            hdr.setTypeface(null, Typeface.BOLD);
            hdr.setPadding(dp(4), dp(2), dp(4), dp(6));
            rv.addView(hdr);
            for (int i = 1; i <= 3; i++) {
                LinearLayout card = box(1);
                card.setBackground(round(dark ? 0xFF1D2434 : 0xFFFFFFFF, 8, dark ? 0x24FFFFFF : 0x1A000000));
                card.setPadding(dp(10), dp(8), dp(10), dp(8));
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
                cp.bottomMargin = dp(6);
                card.addView(label("List Item " + i, 12, dark ? 0xFFEAF0FF : 0xFF172033));
                card.addView(label("Sample subtitle row", 10, dark ? 0xFF94A3B8 : 0xFF64748B));
                rv.addView(card, cp);
            }
            v = rv;
        } else if (simple.equals("TabLayout")) {
            LinearLayout tabs = box(0);
            tabs.setGravity(Gravity.CENTER_VERTICAL);
            tabs.setMinimumHeight(dp(48));
            tabs.setBackground(round(dark ? 0xFF182032 : 0xFFF8FAFC, 0, dark ? 0x26FFFFFF : 0x1A000000));
            String[] names = {"Tab 1", "Tab 2", "Tab 3"};
            for (int i = 0; i < names.length; i++) {
                LinearLayout cell = box(1);
                cell.setGravity(Gravity.CENTER);
                TextView item = label(names[i], 12, i == 0 ? th.accent : (dark ? 0xFF94A3B8 : 0xFF64748B));
                item.setGravity(Gravity.CENTER);
                item.setPadding(dp(6), dp(10), dp(6), dp(8));
                if (i == 0) item.setTypeface(null, Typeface.BOLD);
                cell.addView(item, new LinearLayout.LayoutParams(-1, -2));
                View ind = new View(this);
                ind.setBackgroundColor(i == 0 ? th.accent : Color.TRANSPARENT);
                cell.addView(ind, new LinearLayout.LayoutParams(-1, dp(3)));
                tabs.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
            }
            v = tabs;
        } else if (simple.equals("SearchView")) {
            TextView sv = label("\uD83D\uDD0D  " + n.attr("app:queryHint", n.get("queryHint", "Search...")), 13, dark ? 0xFF94A3B8 : 0xFF64748B);
            sv.setGravity(Gravity.CENTER_VERTICAL);
            sv.setPadding(dp(14), dp(10), dp(14), dp(10));
            sv.setMinimumHeight(dp(44));
            sv.setBackground(round(dark ? 0x22FFFFFF : 0xFFF1F5F9, 22, dark ? 0x33FFFFFF : 0x22000000));
            v = sv;
        } else if (simple.equals("ExtendedFloatingActionButton")) {
            TextView efab = new TextView(this);
            efab.setGravity(Gravity.CENTER);
            efab.setTypeface(null, Typeface.BOLD);
            efab.setTextSize(14);
            efab.setPadding(dp(18), dp(12), dp(18), dp(12));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(parseColorOr(n.attr("app:backgroundTint", n.get("backgroundTint", "")), th.accent));
            bg.setCornerRadius(dp(16));
            efab.setBackground(bg);
            efab.setTextColor(th.onAccent);
            efab.setElevation(dp(5));
            v = efab;
        } else if (simple.equals("FloatingActionButton")) {
            TextView fab = label("+", 22, th.onAccent);
            fab.setGravity(Gravity.CENTER);
            fab.setTypeface(null, Typeface.BOLD);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(parseColorOr(n.attr("app:backgroundTint", n.get("backgroundTint", "")), th.accent));
            bg.setCornerRadius(dp(18));
            fab.setBackground(bg);
            fab.setMinimumWidth(dp(56));
            fab.setMinimumHeight(dp(56));
            fab.setElevation(dp(6));
            v = fab;
        } else if (simple.equals("MaterialButton")) {
            TextView mb = new TextView(this);
            mb.setGravity(Gravity.CENTER);
            mb.setTypeface(null, Typeface.BOLD);
            mb.setTextSize(14);
            mb.setPadding(dp(18), dp(10), dp(18), dp(10));
            mb.setMinimumHeight(dp(44));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(parseColorOr(n.attr("app:backgroundTint", n.get("backgroundTint", "")), th.accent));
            bg.setCornerRadius(dimOr(n.attr("app:cornerRadius", ""), dp(12)));
            mb.setBackground(bg);
            mb.setTextColor(th.onAccent);
            v = mb;
        } else if (simple.equals("Chip")) {
            TextView ch = new TextView(this);
            ch.setGravity(Gravity.CENTER_VERTICAL);
            ch.setTextSize(13);
            ch.setPadding(dp(14), dp(7), dp(14), dp(7));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(dark ? 0x22FFFFFF : 0x14000000);
            bg.setCornerRadius(dp(18));
            bg.setStroke(dp(1), dark ? 0x44FFFFFF : 0x33000000);
            ch.setBackground(bg);
            v = ch;
        } else if (simple.equals("MaterialSwitch") || simple.equals("SwitchMaterial") || simple.equals("SwitchCompat")) {
            v = new Switch(this);
        } else if (simple.equals("ToggleButton")) {
            TextView tb = new TextView(this);
            tb.setGravity(Gravity.CENTER);
            tb.setTypeface(null, Typeface.BOLD);
            tb.setTextSize(13);
            tb.setPadding(dp(14), dp(8), dp(14), dp(8));
            tb.setBackground(round(accentSoft(), 10, th.accent));
            v = tb;
        } else if (simple.equals("Spinner")) {
            TextView sp = label("Select item  \u25BE", 13, dark ? 0xFFEAF0FF : 0xFF334155);
            sp.setGravity(Gravity.CENTER_VERTICAL);
            sp.setPadding(dp(12), dp(10), dp(12), dp(10));
            sp.setMinimumHeight(dp(44));
            sp.setBackground(round(dark ? 0x20FFFFFF : 0xFFF8FAFC, 8, dark ? 0x33FFFFFF : 0x33000000));
            v = sp;
        } else if (simple.equals("RatingBar")) {
            TextView rb = label("\u2605 \u2605 \u2605 \u2605 \u2606", 20, 0xFFF59E0B);
            rb.setPadding(dp(6), dp(4), dp(6), dp(4));
            v = rb;
        } else if (simple.equals("Slider")) {
            v = new SeekBar(this);
        } else if (simple.equals("LinearProgressIndicator")) {
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setProgress(65);
            v = pb;
        } else if (simple.equals("CircularProgressIndicator")) {
            v = new ProgressBar(this);
        } else if (simple.equals("CalendarView") || simple.equals("DatePicker") || simple.equals("TimePicker") || simple.equals("WebView")) {
            TextView ph = label(simple.equals("TimePicker") ? "\u23F0  12 : 30 PM" : (simple.equals("WebView") ? "\uD83C\uDF10  WebView" : "\uD83D\uDCC5  " + simple), 13, dark ? 0xFF94A3B8 : 0xFF475569);
            ph.setTypeface(null, Typeface.BOLD);
            ph.setGravity(Gravity.CENTER);
            ph.setMinimumHeight(dp(simple.equals("TimePicker") ? 96 : 160));
            ph.setBackground(round(dark ? 0x16FFFFFF : 0x0A000000, 10, dark ? 0x33FFFFFF : 0x26000000));
            v = ph;
        } else if (simple.equals("TextInputEditText")) {
            v = new EditText(this);
        } else if (n.group()) {
            v = box(1);
        } else if (simple.equals("Button")) {
            Button b = new Button(this);
            b.setAllCaps(false);
            v = b;
        } else if (simple.equals("EditText")) v = new EditText(this);
        else if (simple.equals("ImageButton")) {
            ImageView ib = new ImageView(this);
            ib.setImageResource(android.R.drawable.ic_menu_send);
            ib.setPadding(dp(10), dp(10), dp(10), dp(10));
            ib.setBackground(round(accentSoft(), 12, alpha(th.accent, 0x55)));
            v = ib;
        } else if (simple.equals("ImageView")) {
            ImageView iv = new ImageView(this);
            iv.setImageResource(android.R.drawable.ic_menu_gallery);
            v = iv;
        } else if (simple.equals("RadioButton")) v = new RadioButton(this);
        else if (simple.equals("Space")) v = new View(this);
        else if (simple.equals("CheckBox")) v = new CheckBox(this);
        else if (simple.equals("Switch")) v = new Switch(this);
        else if (simple.equals("ProgressBar")) v = new ProgressBar(this);
        else if (simple.equals("SeekBar")) v = new SeekBar(this);
        else if (simple.equals("View")) v = new View(this);
        else v = new TextView(this);

        views.put(n, v);
        if (v instanceof TextView && !simple.equals("FloatingActionButton") && !simple.equals("SearchView")
                && !simple.equals("Spinner") && !simple.equals("RatingBar") && !simple.equals("CalendarView")
                && !simple.equals("DatePicker") && !simple.equals("TimePicker") && !simple.equals("WebView")) {
            TextView t = (TextView) v;
            boolean hasPreset = simple.equals("MaterialButton") || simple.equals("Chip") || simple.equals("ExtendedFloatingActionButton") || simple.equals("ToggleButton");
            String fallback = simple.matches("TextView|Button|EditText|CheckBox|RadioButton|Switch|MaterialButton|Chip|MaterialSwitch|TextInputEditText|ExtendedFloatingActionButton|ToggleButton")
                ? (simple.equals("TextInputEditText") ? "" : (simple.equals("ToggleButton") ? "Toggle" : simple)) : n.tag;
            String txt = n.get("text", null);
            t.setText(txt != null ? txt : (hasPreset ? (simple.equals("ExtendedFloatingActionButton") ? "+ Create" : fallback) : fallback));
            t.setHint(n.get("hint", ""));
            float size = number(n.get("textSize", ""));
            if (size > 0) t.setTextSize(size);
            String st = n.get("textStyle", "");
            if (st.length() > 0) t.setTypeface(null, (st.contains("bold") ? 1 : 0) | (st.contains("italic") ? 2 : 0));
            if (simple.equals("MaterialButton") || simple.equals("ExtendedFloatingActionButton")) {
                t.setTextColor(parseColorOr(n.get("textColor", ""), th.onAccent));
            } else {
                if (dark) t.setTextColor(0xFFEAF0FF);
                try {
                    String tc = n.get("textColor", "");
                    if (tc.length() > 0) t.setTextColor(Color.parseColor(tc));
                } catch (Exception ignored) {}
            }
        }
        try {
            String bg = n.get("background", "");
            if (bg.length() > 0) v.setBackgroundColor(Color.parseColor(bg));
        } catch (Exception ignored) {}
        String pad = n.get("padding", null);
        if (pad != null || n.a.containsKey("android:paddingLeft") || n.a.containsKey("android:paddingTop")
            || n.a.containsKey("android:paddingRight") || n.a.containsKey("android:paddingBottom")) {
            String all = pad == null ? "0" : pad;
            v.setPadding(dim(n.get("paddingLeft", all)), dim(n.get("paddingTop", all)),
                dim(n.get("paddingRight", all)), dim(n.get("paddingBottom", all)));
        }
        if (v instanceof LinearLayout) ((LinearLayout) v).setGravity(gravity(n.get("gravity", "")));
        else if (v instanceof TextView && n.a.containsKey("android:gravity")) ((TextView) v).setGravity(gravity(n.get("gravity", "")));
        v.setAlpha(n.a.containsKey("android:alpha") ? number(n.get("alpha", "1")) : 1);
        v.setRotation(number(n.get("rotation", "0")));
        if (n.a.containsKey("android:scaleX")) v.setScaleX(number(n.get("scaleX", "1")));
        if (n.a.containsKey("android:scaleY")) v.setScaleY(number(n.get("scaleY", "1")));
        v.setTranslationX(dim(n.get("translationX", "0")));
        v.setTranslationY(dim(n.get("translationY", "0")));
        if (n.a.containsKey("android:elevation")) v.setElevation(dim(n.get("elevation", "0")));

        if (v instanceof ViewGroup && (n.group() || simple.equals("TextInputLayout"))) {
            if (!live) {
                v.setMinimumHeight(n.kids.isEmpty() ? dp(72) : dp(48));
                v.setMinimumWidth(n.kids.isEmpty() ? dp(84) : dp(48));
            }
            for (Node k : n.kids) ((ViewGroup) v).addView(build(k), params(k, (ViewGroup) v));
        }
        String vis = n.get("visibility", "");
        if (vis.equals("gone") || vis.equals("invisible")) {
            if (live) v.setVisibility(vis.equals("gone") ? View.GONE : View.INVISIBLE);
            else v.setAlpha(0.3f);
        }
        if (live) {
            if (n.a.containsKey("tools:logic")) {
                v.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View x) {
                        execute(read(n));
                    }
                });
            }
            return v;
        }
        outline(v, false);
        applyContainerCue(v, n);
        final GestureDetector g = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                if (multi && n != root && !picks.remove(n)) picks.add(n);
                select(n);
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                if (n != root) {
                    dragged = n;
                    drag(v);
                }
            }
        });
        v.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View x, MotionEvent e) {
                if (n == selected && n != root && resize(n, x, e)) return true;
                g.onTouchEvent(e);
                return !(x instanceof ScrollView || x instanceof HorizontalScrollView);
            }
        });
        v.setOnDragListener(new View.OnDragListener() {
            public boolean onDrag(View x, DragEvent e) {
                int a = e.getAction();
                if (a == DragEvent.ACTION_DRAG_LOCATION) aim(n, x, e.getX(), e.getY());
                else if (a == DragEvent.ACTION_DROP) {
                    if (dropTo == null) aim(n, x, e.getX(), e.getY());
                    removeGhost();
                    if (dropTo != null) moveAll(dropTo, dropAt);
                    dragged = null;
                    hideHint();
                }
                return true;
            }
        });
        return v;
    }

    int parseColorOr(String raw, int fallback) {
        if (raw == null || raw.trim().length() == 0) return fallback;
        try {
            return Color.parseColor(raw.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    int dimOr(String raw, int fallback) {
        if (raw == null || raw.trim().length() == 0) return fallback;
        int val = dim(raw.trim());
        return val < 0 ? fallback : val;
    }

    void drag(View v) {
        dropTo = null;
        if (views.get(dragged) != null) views.get(dragged).setAlpha(0.3f);
        quick.setVisibility(View.GONE);
        mark(null);
        if (dragged.parent != null) trash.setVisibility(View.VISIBLE);
        ClipData cd = ClipData.newPlainText("view", "view");
        View.DragShadowBuilder sb = new View.DragShadowBuilder(v);
        if (Build.VERSION.SDK_INT >= 24) v.startDragAndDrop(cd, sb, null, 0);
        else v.startDrag(cd, sb, null, 0);
    }

    void aim(Node n, View v, float x, float y) {
        if (dragged == null) return;
        int[] w = new int[2];
        v.getLocationInWindow(w);
        float sx = w[0] + x * fit, sy = w[1] + y * fit;
        int[] sc = new int[2];
        scroller.getLocationInWindow(sc);
        if (sy < sc[1] + dp(48)) scroller.smoothScrollBy(0, -dp(20));
        else if (sy > sc[1] + scroller.getHeight() * fit - dp(48)) scroller.smoothScrollBy(0, dp(20));
        if (dropTo != null && Math.abs(sx - lx) + Math.abs(sy - ly) < dp(12)) return;
        Node to;
        int i = 0;
        boolean edge = false;
        if (n != root && n.parent != null && !n.parent.full() && !(n.group() && n.kids.isEmpty())) {
            boolean across = isRow(n.parent);
            float at = across ? x : y, len = across ? v.getWidth() : v.getHeight();
            float band = n.group() ? Math.min(dp(10), len / 6f) : Math.min(dp(16), len / 4f);
            edge = len > dp(12) && (at < band || at > len - band);
        }
        if (n.group() && !edge && !(n.full() && dragged.parent != n)) {
            to = n;
            ViewGroup g = (ViewGroup) v;
            boolean row = isRow(n);
            for (int j = 0; j < g.getChildCount(); j++) {
                View c = g.getChildAt(j);
                if (c == ghost) continue;
                if (row ? x < c.getLeft() + c.getWidth() / 2 : y < c.getTop() + c.getHeight() / 2) break;
                i++;
            }
        } else {
            to = n.parent;
            if (to == null) return;
            i = to.kids.indexOf(n) + ((isRow(to) ? x > v.getWidth() / 2 : y > v.getHeight() / 2) ? 1 : 0);
        }
        for (Node p = to; p != null; p = p.parent) if (p == dragged) return;
        if (to == dropTo && i == dropAt) return;
        dropTo = to;
        dropAt = i;
        lx = sx;
        ly = sy;
        removeGhost();
        ViewGroup g = (ViewGroup) views.get(to);
        if (!(g instanceof ScrollView && g.getChildCount() > 0)) {
            HashMap<Node, View> keep = new HashMap<Node, View>(views);
            boolean was = live;
            live = true;
            ghost = build(dragged);
            live = was;
            views.clear();
            views.putAll(keep);
            ghost.setOnDragListener(new View.OnDragListener() {
                public boolean onDrag(View x, DragEvent e) {
                    if (e.getAction() == DragEvent.ACTION_DROP && dropTo != null && dragged != null) {
                        removeGhost();
                        moveAll(dropTo, dropAt);
                        dragged = null;
                        hideHint();
                    }
                    return true;
                }
            });
            ghost.setAlpha(0.6f);
            if (Build.VERSION.SDK_INT >= 23) {
                GradientDrawable f = new GradientDrawable();
                f.setColor(0x3310B981);
                f.setStroke(dp(2), GREEN, dp(6), dp(3));
                ghost.setForeground(f);
            }
            if (g.getLayoutTransition() == null) {
                LayoutTransition move = new LayoutTransition();
                move.setDuration(140);
                move.disableTransitionType(LayoutTransition.DISAPPEARING);
                g.setLayoutTransition(move);
            }
            g.addView(ghost, Math.min(i, g.getChildCount()), params(dragged, g));
        }
        mark(to);
        stage.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        String trail = "";
        for (Node q = to; q != null; q = q.parent) {
            String nm = q.get("id", "").length() > 0 ? q.get("id", "").replace("@+id/", "") : XmlCodeGen.simpleType(q.tag).replace("Layout", "");
            trail = nm + (trail.length() > 0 ? " \u203A " + trail : "");
        }
        tip.setText("\u2193 " + trail + "  \u2022  position " + (i + 1));
        tip.setTranslationX(dp(8));
        tip.setTranslationY(dp(4));
        tip.setVisibility(View.VISIBLE);
    }

    void endDrag() {
        hideHint();
        dragged = null;
        trash.setVisibility(View.GONE);
        for (Map.Entry<Node, View> e : views.entrySet()) {
            outline(e.getValue(), false);
            applyContainerCue(e.getValue(), e.getKey());
        }
        if (selected != null) outline(views.get(selected), true);
    }

    void removeGhost() {
        if (ghost != null && ghost.getParent() != null) ((ViewGroup) ghost.getParent()).removeView(ghost);
        ghost = null;
    }

    boolean resize(Node n, View v, MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            int zx = Math.min(dp(24), v.getWidth() / 4), zy = Math.min(dp(24), v.getHeight() / 4);
            hx = e.getX() < zx ? -1 : e.getX() > v.getWidth() - zx ? 1 : 0;
            hy = e.getY() < zy ? -1 : e.getY() > v.getHeight() - zy ? 1 : 0;
            if (v.getWidth() < dp(72) || v.getHeight() < dp(56)) {
                boolean corner = e.getX() > v.getWidth() * 0.7f && e.getY() > v.getHeight() * 0.7f;
                hx = corner ? 1 : 0;
                hy = hx;
            }
            if (hx == 0 && hy == 0) return false;
            final Node held = n;
            final View source = v;
            hold = new Runnable() {
                public void run() {
                    if (sizing == held) {
                        sizing = null;
                        dragged = held;
                        drag(source);
                    }
                }
            };
            v.postDelayed(hold, ViewConfiguration.getLongPressTimeout());
            ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            sizing = n;
            rx = e.getRawX();
            ry = e.getRawY();
            rw = v.getWidth();
            rh = v.getHeight();
            ml = m.leftMargin;
            mt = m.topMargin;
            rl = v.getLeft();
            rt = v.getTop();
            v.getParent().requestDisallowInterceptTouchEvent(true);
            quick.setVisibility(View.GONE);
            return true;
        }
        if (sizing != n) return false;
        ViewGroup parent = (ViewGroup) v.getParent();
        float d = getResources().getDisplayMetrics().density;
        boolean moved = Math.abs(e.getRawX() - rx) + Math.abs(e.getRawY() - ry) > dp(6);
        int dx = Math.round((e.getRawX() - rx) / fit), dy = Math.round((e.getRawY() - ry) / fit), step = snapOn ? dp(4) : 1;
        dx = Math.round(dx / (float) step) * step;
        dy = Math.round(dy / (float) step) * step;
        if (hx != 0) {
            int edge = (hx > 0 ? rl + rw : rl) + dx, to = snap(parent, v, edge, true);
            guide(parent, to, true);
            if (to != Integer.MIN_VALUE) dx += to - edge;
        }
        if (hy != 0) {
            int edge = (hy > 0 ? rt + rh : rt) + dy, to = snap(parent, v, edge, false);
            guide(parent, to, false);
            if (to != Integer.MIN_VALUE) dy += to - edge;
        }
        int w = Math.max(dp(24), rw + hx * dx), h = Math.max(dp(24), rh + hy * dy);
        int left = hx < 0 ? ml + rw - w : ml, top = hy < 0 ? mt + rh - h : mt;
        if (moved || a != MotionEvent.ACTION_MOVE) v.removeCallbacks(hold);
        if (a == MotionEvent.ACTION_MOVE && moved) {
            ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            if (hx != 0) {
                m.width = w;
                m.leftMargin = left;
            }
            if (hy != 0) {
                m.height = h;
                m.topMargin = top;
            }
            v.setLayoutParams(m);
            status.setText(Math.round(w / d) + " \u00D7 " + Math.round(h / d) + " dp");
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            sizing = null;
            hideHint();
            if (a == MotionEvent.ACTION_UP && moved) {
                snapshot();
                if (hx != 0) {
                    boolean wide = w >= parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight() - dp(12);
                    n.a.put("android:layout_width", wide ? "match_parent" : Math.round(w / d) + "dp");
                    if (hx < 0) n.a.put("android:layout_marginLeft", Math.round(left / d) + "dp");
                }
                if (hy != 0) {
                    n.a.put("android:layout_height", Math.round(h / d) + "dp");
                    if (hy < 0) n.a.put("android:layout_marginTop", Math.round(top / d) + "dp");
                }
            }
            render();
        }
        return true;
    }

    int snap(ViewGroup p, View self, int edge, boolean x) {
        if (!snapOn) return Integer.MIN_VALUE;
        int size = x ? p.getWidth() : p.getHeight();
        ArrayList<Integer> marks = new ArrayList<Integer>();
        marks.add(x ? p.getPaddingLeft() : p.getPaddingTop());
        marks.add(size / 2);
        marks.add(size - (x ? p.getPaddingRight() : p.getPaddingBottom()));
        for (int i = 0; i < p.getChildCount(); i++) {
            View c = p.getChildAt(i);
            if (c != self) {
                marks.add(x ? c.getLeft() : c.getTop());
                marks.add(x ? c.getRight() : c.getBottom());
            }
        }
        for (int m : marks) if (Math.abs(m - edge) <= dp(6)) return m;
        return Integer.MIN_VALUE;
    }

    void guide(ViewGroup p, int at, boolean x) {
        if (guideY == null) {
            guideY = new View(this);
            guideY.setElevation(dp(12));
            stage.addView(guideY, new FrameLayout.LayoutParams(1, 1));
        }
        View line = x ? hint : guideY;
        if (at == Integer.MIN_VALUE) {
            line.setVisibility(View.GONE);
            return;
        }
        int[] a = new int[2], b = new int[2];
        p.getLocationInWindow(a);
        stage.getLocationInWindow(b);
        line.setBackgroundColor(0xFFEC4899);
        line.setLayoutParams(new FrameLayout.LayoutParams(x ? dp(2) : Math.round(p.getWidth() * fit), x ? Math.round(p.getHeight() * fit) : dp(2)));
        line.setTranslationX(a[0] - b[0] + (x ? at * fit : 0));
        line.setTranslationY(a[1] - b[1] + (x ? 0 : at * fit));
        line.setVisibility(View.VISIBLE);
    }

    void list(Node n, String in, ArrayList<Node> nodes, ArrayList<String> names) {
        nodes.add(n);
        String id = n.get("id", "").replace("@+id/", "");
        names.add(in + (n.kids.isEmpty() ? "\u2022 " : "\u25BE ") + XmlCodeGen.simpleType(n.tag)
            + (id.length() > 0 ? "  #" + id : "") + (n == selected ? "  \u2713" : ""));
        for (Node k : n.kids) list(k, in + "   ", nodes, names);
    }

    void tree() {
        final ArrayList<Node> nodes = new ArrayList<Node>();
        ArrayList<String> names = new ArrayList<String>();
        list(root, "", nodes, names);
        Sheet sh = new Sheet(act, th).title("Component Tree", nodes.size() + " views in layout");
        for (int i = 0; i < nodes.size(); i++) {
            final Node node = nodes.get(i);
            sh.option(names.get(i), node == selected, new Runnable() {
                public void run() {
                    select(node);
                }
            });
        }
        sh.done("Close").show();
    }

    void assist(Editable e) {
        int at = typed;
        typed = -1;
        if (fixing || at < 0 || at >= e.length()) return;
        char ch = e.charAt(at);
        String before = e.toString().substring(0, at);
        fixing = true;
        if (ch == '\n') {
            String line = before.substring(before.lastIndexOf('\n') + 1), pad = line.substring(0, line.length() - line.replaceAll("^ +", "").length()), t = line.trim();
            if (t.endsWith(">") && !t.endsWith("/>") && !t.contains("</")) pad += "    ";
            e.insert(at + 1, pad);
        } else if (ch == '>') {
            Matcher m = Pattern.compile("<([\\w.]*(?:Layout|ScrollView|CardView))(?:\\s[^<>]*)?$").matcher(before);
            if (m.find() && !before.endsWith("/")) {
                e.insert(at + 1, "</" + m.group(1) + ">");
                code.setSelection(at + 1);
            }
        }
        fixing = false;
    }

    String openTag(String s) {
        ArrayList<String> open = new ArrayList<String>();
        Matcher m = Pattern.compile("<(/?)([A-Za-z][\\w.]*)[^<>]*?(/?)>").matcher(s);
        while (m.find()) {
            if (m.group(1).length() > 0) {
                if (!open.isEmpty()) open.remove(open.size() - 1);
            } else if (m.group(3).length() == 0) {
                open.add(m.group(2));
            }
        }
        return open.isEmpty() ? null : open.get(open.size() - 1);
    }

    void fit() {
        if (stage.getWidth() == 0 || stage.getHeight() == 0) return;
        int panel = side.getVisibility() == View.VISIBLE ? side.getLayoutParams().height : 0;
        phone.setTranslationY(-panel / 2f);
        float availW = Math.max(dp(40), stage.getWidth() - dp(16));
        float availH = Math.max(dp(40), stage.getHeight() - panel - dp(16));
        fit = Math.max(0.15f, Math.min(availW / (float) dp(devW), availH / (float) dp(devH)) * zoom);
        phone.setScaleX(fit);
        phone.setScaleY(fit);
    }

    void hideHint() {
        if (guideY != null) guideY.setVisibility(View.GONE);
        removeGhost();
        dropTo = null;
        if (views.get(dragged) != null) views.get(dragged).setAlpha(1);
        hint.setVisibility(View.GONE);
        if (tip != null) tip.setVisibility(View.GONE);
    }

    void mark(Node target) {
        if (Build.VERSION.SDK_INT < 23) return;
        for (Map.Entry<Node, View> e : views.entrySet()) {
            if (!e.getKey().group()) continue;
            boolean on = e.getKey() == target;
            GradientDrawable g = new GradientDrawable();
            g.setColor(on ? 0x2610B981 : 0);
            g.setStroke(dp(on ? 3 : 1), on ? GREEN : alpha(th.accent, 0x88), dp(6), dp(4));
            e.getValue().setForeground(g);
        }
    }

    static class EmptyHint extends Drawable {
        final float d;
        final int accent;
        final String label;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        EmptyHint(float density, int accent, String tag) {
            this.d = density;
            this.accent = accent;
            this.label = "Drop inside " + tag;
        }

        public void draw(Canvas c) {
            android.graphics.Rect r = getBounds();
            if (r.width() < 24 * d || r.height() < 24 * d) return;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, d));
            p.setColor((0x55 << 24) | (accent & 0x00FFFFFF));
            p.setPathEffect(new DashPathEffect(new float[]{5 * d, 4 * d}, 0));
            c.drawRoundRect(r.left + d, r.top + d, r.right - d, r.bottom - d, 6 * d, 6 * d, p);
            p.setPathEffect(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor((0x88 << 24) | (accent & 0x00FFFFFF));
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(10.5f * d);
            c.drawText(label, r.exactCenterX(), r.exactCenterY() + 3.5f * d, p);
        }

        public void setAlpha(int a) {}
        public void setColorFilter(ColorFilter f) {}
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    static class Frame extends Drawable {
        final float d;
        final int accent;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Frame(float density, int accent) {
            this.d = density;
            this.accent = accent;
        }

        public void draw(Canvas c) {
            android.graphics.Rect r = getBounds();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2 * d);
            p.setColor(accent);
            c.drawRect(r.left + d, r.top + d, r.right - d, r.bottom - d, p);
            for (float x : new float[]{r.left + 5 * d, r.exactCenterX(), r.right - 5 * d}) {
                for (float y : new float[]{r.top + 5 * d, r.exactCenterY(), r.bottom - 5 * d}) {
                    if (x == r.exactCenterX() && y == r.exactCenterY()) continue;
                    if ((r.width() < 72 * d || r.height() < 56 * d) && (x != r.right - 5 * d || y != r.bottom - 5 * d)) continue;
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(Color.WHITE);
                    c.drawCircle(x, y, 4 * d, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setColor(accent);
                    c.drawCircle(x, y, 4 * d, p);
                }
            }
        }

        public void setAlpha(int a) {}
        public void setColorFilter(ColorFilter f) {}
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    // icons on a 24x24 grid: each group is a polyline
    static final String BOX = "4,4 20,4 20,20 4,20 4,4", T = "5,6 19,6;12,6 12,19";
    static final String[] ICONS = {
        "\u21B6", "9,5 4,10 9,15;4,10 15,10 20,14 20,19",
        "\u21B7", "15,5 20,10 15,15;20,10 9,10 4,14 4,19",
        "Save", "4,4 16,4 20,8 20,20 4,20 4,4;8,4 8,9 15,9;8,20 8,14 16,14 16,20",
        "\u22EE", "12,5 12,6;12,11.5 12,12.5;12,18 12,19",
        "Props", "5,19 8,13 17,4 20,7 11,16 5,19",
        "Copy", "9,9 20,9 20,20 9,20 9,9;5,15 4,15 4,4 15,4 15,5",
        "Up", "5,14 12,7 19,14",
        "Down", "5,10 12,17 19,10",
        "\u2715", "6,6 18,18;18,6 6,18",
        "Delete", "4,7 20,7;9,7 9,4 15,4 15,7;6,7 7,20 17,20 18,7",
        "ID", "5,7 5,17;10,7 10,17 14,17 18,14 18,10 14,7 10,7",
        "Parent", "9,4 15,4 15,9 9,9 9,4;12,9 12,13;6,18 6,13 18,13 18,18",
        "Width", "3,12 21,12;7,8 3,12 7,16;17,8 21,12 17,16",
        "Height", "12,3 12,21;8,7 12,3 16,7;8,17 12,21 16,17",
        "Padding", BOX + ";9,9 15,9 15,15 9,15 9,9",
        "Margin", "3,8 3,3 8,3;16,3 21,3 21,8;21,16 21,21 16,21;8,21 3,21 3,16;8,8 16,8 16,16 8,16 8,8",
        "Gravity", "4,6 20,6;4,12 14,12;4,18 18,18",
        "Layout Gravity", BOX + ";12,4 12,20;4,12 20,12",
        "Text", T,
        "Hint", T + ";4,20 20,20",
        "Title", T,
        "Text Size", T,
        "Text Style", "7,5 14,5 16,9 14,12 7,12;7,12 15,12 17,16 15,19 7,19 7,5",
        "Text Color", "6,17 12,4 18,17;8,13 16,13;4,21 20,21",
        "Corner Radius", "4,12 4,4 12,4;12,20 20,20 20,12",
        "Background", BOX + ";5,18 10,12 13,15 16,11 19,15",
        "Bg Color", "12,3 19,13 17,19 12,21 7,19 5,13 12,3",
        "Alpha", "4,7 20,7;4,17 20,17;9,4 9,10;15,14 15,20",
        "Visibility", "3,12 8,7 16,7 21,12 16,17 8,17 3,12;10,12 14,12",
        "Description", "4,5 20,5 20,16 9,16 5,20 5,16 4,16 4,5",
        "Rotate", "19,8 16,5 9,5 5,9 5,15 9,19 15,19 19,15;19,3 19,8 14,8",
        "Translation", "4,20 20,4;12,4 20,4 20,12",
        "Scale", "5,19 19,5;5,12 5,19 12,19;12,5 19,5 19,12",
        "Inject", "5,19 8,13 17,4 20,7 11,16 5,19",
        "Events", "13,3 5,14 11,14 10,21 19,10 13,10 13,3",
        "Button", "3,6 21,6 21,14 3,14 3,6;12,11 16,21 18,17 21,16 12,11",
        "Input", "3,7 21,7 21,17 3,17 3,7;7,9 7,15",
        "Image", BOX + ";5,18 10,12 13,15 16,11 19,15",
        "Card", "3,5 21,5 21,19 3,19 3,5;3,10 21,10;7,15 13,15",
        "New", "12,4 12,20;4,12 20,12",
        "Column", BOX + ";4,9 20,9;4,15 20,15",
        "Row", BOX + ";9,4 9,20;15,4 15,20",
        "Frame", BOX + ";8,8 20,8",
        "Scroll", "12,3 12,21;8,7 12,3 16,7;8,17 12,21 16,17",
        "Check", BOX + ";7,12 11,16 17,8",
        "Switch", "7,7 17,7 21,12 17,17 7,17 3,12 7,7;16,10 16,14",
        "Seek", "3,12 21,12;9,8 9,16",
        "Loader", "12,3 21,12 12,21 3,12",
        "Recycler", "4,5 20,5;4,10 20,10;4,15 20,15;4,20 20,20",
        "Toolbar", "3,5 21,5 21,10 3,10 3,5;6,7.5 14,7.5",
        "BottomNav", "3,14 21,14 21,20 3,20 3,14;7,17 7,17;12,17 12,17;17,17 17,17",
        "Chip", "5,8 19,8 21,12 19,16 5,16 3,12 5,8"
    };

    void icon(TextView t, String name, int color, int place) {
        for (int i = 0; i < ICONS.length; i += 2) {
            if (!ICONS[i].equals(name)) continue;
            int size = dp(place == 1 ? 26 : 16);
            Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            c.scale(size / 24f, size / 24f);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            for (String line : ICONS[i + 1].split(";")) {
                Path path = new Path();
                boolean first = true;
                for (String xy : line.split(" ")) {
                    String[] q = xy.split(",");
                    float x = Float.parseFloat(q[0]), y = Float.parseFloat(q[1]);
                    if (first) path.moveTo(x, y);
                    else path.lineTo(x, y);
                    first = false;
                }
                c.drawPath(path, p);
            }
            Drawable d = new BitmapDrawable(getResources(), b);
            t.setCompoundDrawablePadding(dp(place == 1 ? 4 : 6));
            t.setCompoundDrawablesWithIntrinsicBounds(place == 0 ? d : null, place == 1 ? d : null, null, null);
        }
    }

    static final String[] HINTS = {
        "<LinearLayout", "<FrameLayout", "<RelativeLayout", "<GridLayout", "<TableLayout", "<TableRow", "<RadioGroup", "<ScrollView",
        "<androidx.constraintlayout.widget.ConstraintLayout", "<androidx.core.widget.NestedScrollView",
        "<androidx.swiperefreshlayout.widget.SwipeRefreshLayout",
        "<TextView", "<Button", "<EditText", "<ImageView", "<ImageButton", "<Spinner", "<RatingBar", "<ToggleButton",
        "<CheckBox", "<RadioButton", "<Switch", "<ProgressBar", "<SeekBar", "<View", "<WebView", "<CalendarView",
        "<androidx.recyclerview.widget.RecyclerView",
        "<androidx.appcompat.widget.SearchView",
        "<com.google.android.material.button.MaterialButton",
        "<com.google.android.material.floatingactionbutton.FloatingActionButton",
        "<com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton",
        "<com.google.android.material.card.MaterialCardView",
        "<com.google.android.material.textfield.TextInputLayout",
        "<com.google.android.material.appbar.MaterialToolbar",
        "<com.google.android.material.bottomnavigation.BottomNavigationView",
        "<com.google.android.material.tabs.TabLayout",
        "<com.google.android.material.chip.ChipGroup",
        "<com.google.android.material.chip.Chip",
        "<com.google.android.material.materialswitch.MaterialSwitch",
        "<com.google.android.material.slider.Slider",
        "<com.google.android.material.progressindicator.LinearProgressIndicator",
        "<com.google.android.material.progressindicator.CircularProgressIndicator",
        "</", "/>",
        "android:id=\"@+id/\"", "android:layout_width=\"match_parent\"", "android:layout_width=\"wrap_content\"",
        "android:layout_height=\"match_parent\"", "android:layout_height=\"wrap_content\"", "android:layout_weight=\"1\"",
        "android:layout_gravity=\"center\"", "android:layout_margin=\"8dp\"", "android:padding=\"16dp\"",
        "android:orientation=\"vertical\"", "android:orientation=\"horizontal\"", "android:gravity=\"center\"",
        "android:text=\"\"", "android:hint=\"\"", "android:textSize=\"16sp\"", "android:textColor=\"#EAF0FF\"",
        "android:textStyle=\"bold\"", "android:background=\"#FFFFFF\"", "android:alpha=\"0.8\"",
        "android:elevation=\"4dp\"", "android:rotation=\"0\"", "android:onClick=\"\"",
        "app:cornerRadius=\"12dp\"", "app:cardCornerRadius=\"16dp\"", "app:title=\"\"",
        "app:layoutManager=\"androidx.recyclerview.widget.LinearLayoutManager\""
    };

    void buildEditor() {
        codeBox = box(1);
        codeBox.setBackground(round(th.bg, 16, th.border));
        codeBox.setPadding(dp(8), dp(6), dp(8), dp(6));
        check = label("", 12, GREEN);
        codeBox.addView(check);
        suggest = row();
        codeBox.addView(scrollX(suggest));
        code = new EditText(this) {
            final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas c) {
                super.onDraw(c);
                num.setColor(th.gutterFg);
                num.setTextSize(getTextSize() * 0.85f);
                for (int i = 0; i < getLineCount(); i++) c.drawText(String.valueOf(i + 1), dp(2), getLineBounds(i, null), num);
            }
        };
        code.setHorizontallyScrolling(true);
        code.setTypeface(Typeface.MONOSPACE);
        code.setTextSize(12);
        code.setTextColor(th.fg);
        code.setBackgroundColor(0);
        code.setPadding(dp(28), dp(4), dp(4), dp(4));
        code.setGravity(Gravity.TOP);
        code.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        codeBox.addView(code, new LinearLayout.LayoutParams(-1, 0, 1));
        full(stage, codeBox, 6);
        code.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence c, int a, int b, int d) {}
            public void onTextChanged(CharSequence c, int a, int b, int d) {
                if (!fixing) typed = b == 0 && d == 1 ? a : -1;
            }
            public void afterTextChanged(Editable e) {
                assist(e);
                paint(e);
                hints();
            }
        });
        code.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                hints();
            }
        });
    }

    int tokenStart() {
        int i = Math.max(0, code.getSelectionStart());
        String s = code.getText().toString();
        while (i > 0 && " \n\t>\"".indexOf(s.charAt(i - 1)) < 0) i--;
        return i;
    }

    void hints() {
        suggest.removeAllViews();
        if (code.getSelectionStart() < 0) return;
        String word = code.getText().toString().substring(tokenStart(), code.getSelectionStart()).toLowerCase(Locale.US);
        String before = code.getText().toString().substring(0, tokenStart());
        int lt = before.lastIndexOf('<');
        boolean inside = lt > before.lastIndexOf('>');
        TextView format = label("Format", 11, th.onAccent);
        format.setBackground(accentGradient(10));
        format.setPadding(dp(10), dp(6), dp(10), dp(6));
        suggest.addView(format);
        format.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    Node parsed = parse(code.getText().toString());
                    snapshot();
                    code.setText(xml(parsed));
                } catch (Exception e) {
                    toast("Fix the XML errors first");
                }
            }
        });
        tool("Find", new Runnable() {
            public void run() {
                findReplace();
            }
        });
        tool("Go to view", new Runnable() {
            public void run() {
                goToView();
            }
        });
        ArrayList<String> list = new ArrayList<String>();
        String close = openTag(before);
        if (word.startsWith("@")) {
            for (Node q : all()) {
                String id = q.get("id", "");
                if (id.length() > 0) list.add("@id/" + id.substring(id.indexOf('/') + 1));
            }
        }
        if (!inside && close != null) list.add("</" + close + ">");
        for (String h : HINTS) {
            boolean attr = h.startsWith("android:") || h.startsWith("app:");
            boolean slash = h.equals("/>");
            if (inside ? (!attr && !slash) || (attr && before.substring(lt).contains(h.substring(0, h.indexOf('=') + 1))) : attr || slash || h.equals("</")) continue;
            list.add(h);
        }
        for (final String h : list) {
            if (suggest.getChildCount() >= 12 || !h.toLowerCase(Locale.US).contains(word)) continue;
            TextView t = label(h.replace("android:", ""), 11, th.fg);
            t.setBackground(round(surfaceFill(), 10, th.border));
            t.setPadding(dp(8), dp(6), dp(8), dp(6));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.rightMargin = dp(4);
            suggest.addView(t, p);
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    int a = tokenStart(), b = code.getSelectionStart();
                    code.getText().replace(a, b, h);
                    if (h.endsWith("\"\"") || h.endsWith("/\"")) code.setSelection(a + h.length() - 1);
                }
            });
        }
    }

    void paint(Editable e) {
        for (ForegroundColorSpan x : e.getSpans(0, e.length(), ForegroundColorSpan.class)) e.removeSpan(x);
        String[] rx = {"</?[\\w.]+|/?>", "[\\w]+:[\\w]+(?==)", "\"[^\"]*\""};
        int[] col = {th.syn[Tok.TAG] != 0 ? th.syn[Tok.TAG] : 0xFF60A5FA,
            th.syn[Tok.ATTR] != 0 ? th.syn[Tok.ATTR] : 0xFFC4B5FD,
            th.syn[Tok.STR] != 0 ? th.syn[Tok.STR] : 0xFF6EE7B7};
        for (int i = 0; i < 3; i++) {
            Matcher m = Pattern.compile(rx[i]).matcher(e);
            while (m.find()) e.setSpan(new ForegroundColorSpan(col[i]), m.start(), m.end(), 33);
        }
        try {
            parse(e.toString());
            check.setText("\u2713 Valid XML");
            check.setTextColor(GREEN);
        } catch (Exception x) {
            check.setText("\u26A0 " + x.getMessage());
            check.setTextColor(th.error);
            check.setMaxLines(2);
        }
    }

    static final String[] KINDS = {"Toast", "Set text", "Copy text", "Show", "Hide", "Bg color", "Clear", "Close app"};
    static final int[] TINT = {0xFF7C3AED, 0xFF2563EB, 0xFF0891B2, 0xFF059669, 0xFF64748B, 0xFFDB2777, 0xFFD97706, 0xFFDC2626};

    interface Pick {
        void on(String value);
    }

    ArrayList<Node> all() {
        ArrayList<Node> n = new ArrayList<Node>();
        list(root, "", n, new ArrayList<String>());
        return n;
    }

    Node find(String id) {
        for (Node n : all()) if (id.length() > 0 && n.get("id", "").endsWith("/" + id)) return n;
        return null;
    }

    String idOf(Node n) {
        String id = n.get("id", "");
        if (id.length() > 0) return id.substring(id.indexOf('/') + 1);
        int i = 1;
        String name = XmlCodeGen.simpleType(n.tag).toLowerCase(Locale.US).replace("layout", "");
        if (name.length() == 0) name = "view";
        while (find(name + i) != null) i++;
        n.a.put("android:id", "@+id/" + name + i);
        return name + i;
    }

    ArrayList<String[]> read(Node n) {
        ArrayList<String[]> out = new ArrayList<String[]>();
        for (String one : n.a.containsKey("tools:logic") ? n.a.get("tools:logic").split("\u00A6") : new String[0]) {
            String[] b = one.split("\u00A7", -1);
            if (b.length == 3 && b[0].matches("[0-7]")) out.add(b);
        }
        return out;
    }

    void save(Node n, ArrayList<String[]> list) {
        snapshot();
        ArrayList<String> out = new ArrayList<String>();
        for (String[] b : list) out.add(b[0] + "\u00A7" + b[1] + "\u00A7" + b[2]);
        if (out.isEmpty()) n.a.remove("tools:logic");
        else n.a.put("tools:logic", TextUtils.join("\u00A6", out));
        showBlocks();
    }

    TextView block(String s, int color) {
        TextView t = label(s, 13, Color.WHITE);
        t.setTypeface(null, Typeface.BOLD);
        t.setBackground(round(color, 10, 0));
        t.setPadding(dp(14), dp(11), dp(14), dp(11));
        t.setElevation(dp(2));
        return t;
    }

    void buildBlocks() {
        blocks = box(1);
        blocks.setBackground(round(glassBg(), 16, th.border));
        blocks.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout head = row();
        when = block("", 0xFFE89B0C);
        head.addView(when, new LinearLayout.LayoutParams(0, -2, 1));
        TextView genBtn = chip(head, "CodeGen", true);
        genBtn.setText("Kotlin / Java");
        blocks.addView(head);
        when.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                pickView("Select view for event", new Pick() {
                    public void on(String id) {
                        event = id;
                        showBlocks();
                    }
                });
            }
        });
        ScrollView sv = new ScrollView(this);
        stack = box(1);
        sv.addView(stack);
        blocks.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout adds = row();
        for (int i = 0; i < KINDS.length; i++) {
            final int kind = i;
            TextView t = block("+ " + KINDS[i], TINT[i]);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.rightMargin = dp(6);
            adds.addView(t, p);
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    final Node n = find(event);
                    if (n == null) {
                        toast("Add a view first");
                        return;
                    }
                    final String[] b = {String.valueOf(kind), "", ""};
                    configure(b, new Runnable() {
                        public void run() {
                            ArrayList<String[]> l = read(n);
                            l.add(b);
                            save(n, l);
                        }
                    });
                }
            });
        }
        blocks.addView(scrollX(adds));
        full(stage, blocks, 8);
    }

    void showBlocks() {
        if (find(event) == null) {
            Node first = null;
            for (Node n : all()) {
                if (n != root && (first == null || (n.tag.endsWith("Button") && !first.tag.endsWith("Button")))) first = n;
            }
            event = first == null ? "" : idOf(first);
        }
        final Node n = find(event);
        stack.removeAllViews();
        when.setText(n == null ? "No views yet" : "When " + event + " clicked  \u25BE");
        if (n == null) return;
        final ArrayList<String[]> l = read(n);
        if (l.isEmpty()) stack.addView(label("\n  Tap a block below to add an action", 13, th.muted));
        for (int i = 0; i < l.size(); i++) {
            final int at = i;
            final String[] b = l.get(i);
            int k = Integer.parseInt(b[0]);
            TextView t = block(KINDS[k] + (b[1].length() > 0 ? "  [" + b[1] + "]" : "")
                + (b[2].length() > 0 ? (k == 2 ? "  from [" + b[2] + "]" : "  \"" + b[2] + "\"") : ""), TINT[k]);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.setMargins(dp(14), dp(4), 0, 0);
            stack.addView(t, p);
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    new Sheet(act, th)
                        .title("Event Action", KINDS[Integer.parseInt(b[0])])
                        .action(Ic.EDIT, "Edit Action", "Modify target view or value", false, new Runnable() {
                            public void run() {
                                configure(b, new Runnable() {
                                    public void run() {
                                        save(n, l);
                                    }
                                });
                            }
                        })
                        .action(Ic.COPY, "Duplicate Action", "Insert a copy below", false, new Runnable() {
                            public void run() {
                                l.add(at + 1, b.clone());
                                save(n, l);
                            }
                        })
                        .action(Ic.TRASH, "Delete Action", "Remove this event block", true, new Runnable() {
                            public void run() {
                                l.remove(at);
                                save(n, l);
                            }
                        })
                        .done("Cancel")
                        .show();
                }
            });
            t.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    moving = at;
                    v.startDrag(ClipData.newPlainText("b", "b"), new View.DragShadowBuilder(v), null, 0);
                    return true;
                }
            });
            t.setOnDragListener(new View.OnDragListener() {
                public boolean onDrag(View v, DragEvent e) {
                    int a = e.getAction();
                    v.setAlpha(a == DragEvent.ACTION_DRAG_ENTERED || a == DragEvent.ACTION_DRAG_LOCATION ? 0.5f : 1f);
                    if (a == DragEvent.ACTION_DROP && moving >= 0 && moving < l.size()) {
                        String[] x = l.remove(moving);
                        l.add(at, x);
                        moving = -1;
                        stack.post(new Runnable() {
                            public void run() {
                                save(n, l);
                            }
                        });
                    }
                    return true;
                }
            });
        }
    }

    void configure(final String[] b, final Runnable done) {
        final int k = Integer.parseInt(b[0]);
        if (k == 7) {
            done.run();
            return;
        }
        final Pick value = new Pick() {
            public void on(String v) {
                b[2] = v.replace('\u00A6', ' ').replace('\u00A7', ' ');
                done.run();
            }
        };
        if (k == 0) {
            input("Toast message", b[2], value);
            return;
        }
        pickView("Target view", new Pick() {
            public void on(String id) {
                b[1] = id;
                if (k == 1) input("New text", b[2], value);
                else if (k == 5) input("Background color", b[2].length() > 0 ? b[2] : "#0A84FF", value);
                else if (k == 2) pickView("Copy text from which view?", value);
                else done.run();
            }
        });
    }

    void pickView(String title, final Pick pick) {
        final ArrayList<Node> nodes = all();
        nodes.remove(root);
        if (nodes.isEmpty()) {
            toast("Add a view first");
            return;
        }
        Sheet sh = new Sheet(act, th).title(title, nodes.size() + " views available");
        for (final Node n : nodes) {
            String id = n.get("id", "").replace("@+id/", "");
            String txt = n.get("text", "");
            String lbl = XmlCodeGen.simpleType(n.tag)
                + (id.length() > 0 ? "  #" + id : "")
                + (txt.length() > 0 ? "  \"" + txt + "\"" : "");
            sh.option(lbl, false, new Runnable() {
                public void run() {
                    pick.on(idOf(n));
                }
            });
        }
        sh.done("Cancel").show();
    }

    void input(String title, String old, final Pick pick) {
        Sheet sh = new Sheet(act, th).title(title, null);
        final EditText e = sh.field(title, old);
        sh.buttons("Cancel", "Apply", new Sheet.Go() {
            public boolean run() {
                pick.on(e.getText().toString());
                return true;
            }
        }).show();
    }

    void execute(ArrayList<String[]> list) {
        for (String[] b : list) {
            int k = Integer.parseInt(b[0]);
            View t = views.get(find(b[1]));
            if (k == 0) toast(b[2]);
            else if (k == 7) toast("finish(): closes the Activity in the built app");
            else if (t == null) continue;
            else if (k == 3) t.setVisibility(View.VISIBLE);
            else if (k == 4) t.setVisibility(View.GONE);
            else if (k == 5) {
                try {
                    t.setBackgroundColor(Color.parseColor(b[2]));
                } catch (Exception e) {
                    toast("Invalid color: " + b[2]);
                }
            } else if (t instanceof TextView) {
                View from = views.get(find(b[2]));
                ((TextView) t).setText(k == 1 ? b[2] : k == 2 && from instanceof TextView ? ((TextView) from).getText().toString() : "");
            }
        }
    }

    void showCodeGen() {
        final Sheet sh = new Sheet(act, th).title("Generate View Code", "Kotlin or Java findViewById bindings & click listeners");

        LinearLayout toggleRow = box(0);
        toggleRow.setGravity(Gravity.CENTER_VERTICAL);
        toggleRow.setPadding(dp(4), dp(2), dp(4), dp(8));

        final TextView ktTab = label("Kotlin", 13, th.onAccent);
        final TextView javaTab = label("Java", 13, th.fg);
        final TextView impTab = label("+ Imports", 12, th.fg);

        final TextView codePreview = label("", 12, th.fg);
        codePreview.setTypeface(Typeface.MONOSPACE);
        codePreview.setTextIsSelectable(true);
        codePreview.setPadding(dp(12), dp(12), dp(12), dp(12));

        final Runnable refresh = new Runnable() {
            public void run() {
                ktTab.setTextColor(genKotlin ? th.onAccent : th.fg);
                ktTab.setTypeface(null, genKotlin ? Typeface.BOLD : Typeface.NORMAL);
                ktTab.setBackground(genKotlin ? accentGradient(10) : round(surfaceFill(), 10, th.border));
                ktTab.setPadding(dp(14), dp(8), dp(14), dp(8));

                javaTab.setTextColor(!genKotlin ? th.onAccent : th.fg);
                javaTab.setTypeface(null, !genKotlin ? Typeface.BOLD : Typeface.NORMAL);
                javaTab.setBackground(!genKotlin ? accentGradient(10) : round(surfaceFill(), 10, th.border));
                javaTab.setPadding(dp(14), dp(8), dp(14), dp(8));

                impTab.setTextColor(genImports ? th.accent : th.muted);
                impTab.setTypeface(null, genImports ? Typeface.BOLD : Typeface.NORMAL);
                impTab.setBackground(round(genImports ? accentSoft() : surfaceFill(), 10, genImports ? th.accent : th.border));
                impTab.setPadding(dp(12), dp(8), dp(12), dp(8));

                String out = XmlCodeGen.generate(root, genKotlin, fileName, genImports);
                codePreview.setText(out.length() == 0
                    ? "No views with android:id yet.\nSelect a view and set its ID in Properties (or add an event block) to generate findViewById code."
                    : out);
            }
        };

        LinearLayout.LayoutParams lpTab = new LinearLayout.LayoutParams(0, -2, 1f);
        lpTab.rightMargin = dp(6);
        toggleRow.addView(ktTab, lpTab);
        LinearLayout.LayoutParams lpJava = new LinearLayout.LayoutParams(0, -2, 1f);
        lpJava.rightMargin = dp(6);
        toggleRow.addView(javaTab, lpJava);
        toggleRow.addView(impTab, new LinearLayout.LayoutParams(-2, -2));

        ktTab.setGravity(Gravity.CENTER);
        javaTab.setGravity(Gravity.CENTER);
        impTab.setGravity(Gravity.CENTER);

        ktTab.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                genKotlin = true;
                refresh.run();
            }
        });
        javaTab.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                genKotlin = false;
                refresh.run();
            }
        });
        impTab.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                genImports = !genImports;
                refresh.run();
            }
        });

        HorizontalScrollView hsv = new HorizontalScrollView(act);
        hsv.setBackground(round(th.bg, 14, th.border));
        hsv.addView(codePreview);

        refresh.run();

        sh.add(toggleRow)
            .add(hsv, 4)
            .buttons("Close", "Copy Code", new Sheet.Go() {
                public boolean run() {
                    String out = XmlCodeGen.generate(root, genKotlin, fileName, genImports);
                    if (out.length() == 0) {
                        toast("Add an android:id to at least one view first");
                        return false;
                    }
                    ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("code", out));
                    toast(genKotlin ? "Kotlin code copied" : "Java code copied");
                    return true;
                }
            })
            .show();
    }

    boolean multi, dark;
    int devW = 360, devH = 740;
    final LinkedHashSet<Node> picks = new LinkedHashSet<Node>();
    final ArrayList<String> clip = new ArrayList<String>();

    boolean attached(Node n) {
        while (n.parent != null) {
            if (!n.parent.kids.contains(n)) return false;
            n = n.parent;
        }
        return n == root;
    }

    ArrayList<Node> targets() {
        ArrayList<Node> out = new ArrayList<Node>();
        if (multi) {
            for (Node n : all()) {
                if (n == root || !picks.contains(n)) continue;
                boolean nested = false;
                for (Node q = n.parent; q != null; q = q.parent) nested |= picks.contains(q);
                if (!nested) out.add(n);
            }
        }
        if (out.isEmpty() && selected != null && attached(selected)) out.add(selected);
        return out;
    }

    void moveAll(Node to, int at) {
        if (!multi || !picks.contains(dragged)) {
            insert(dragged, to, at);
            return;
        }
        ArrayList<Node> move = targets();
        for (Node q = to; q != null; q = q.parent) if (move.contains(q)) return;
        if (to.tag.endsWith("ScrollView") && move.size() > 1) {
            toast("ScrollView can hold only one child");
            return;
        }
        snapshot();
        for (Node n : move) {
            if (n.parent == to && to.kids.indexOf(n) < at) at--;
            n.parent.kids.remove(n);
        }
        for (Node n : move) {
            n.parent = to;
            to.kids.add(at++, n);
        }
        render();
    }

    void editMenu() {
        final String[] items = {
            multi ? "Multi-select off" : "Multi-select on",
            "Copy", "Paste", "Duplicate", "Delete",
            "Wrap in column", "Wrap in row",
            "Save as template", "Insert template",
            "Move into container...", "Swap H/V orientation"
        };
        Sheet sh = new Sheet(act, th).title("Edit View", selected == null ? "No selection" : XmlCodeGen.simpleType(selected.tag));
        for (int i = 0; i < items.length; i++) {
            final int w = i;
            sh.option(items[i], false, new Runnable() {
                public void run() {
                    try {
                        if (w == 9) moveIntoContainerMenu();
                        else if (w == 10) swapOrientation();
                        else edit(w);
                    } catch (Exception e) {
                        toast("Action failed: " + e.getMessage());
                    }
                }
            });
        }
        sh.done("Cancel").show();
    }

    void swapOrientation() {
        Node n = selected;
        if (n == null || (!XmlCodeGen.simpleType(n.tag).equals("LinearLayout") && !XmlCodeGen.simpleType(n.tag).equals("RadioGroup"))) {
            if (n != null && n.parent != null && (XmlCodeGen.simpleType(n.parent.tag).equals("LinearLayout") || XmlCodeGen.simpleType(n.parent.tag).equals("RadioGroup"))) {
                n = n.parent;
            } else {
                toast("Select a LinearLayout or RadioGroup first");
                return;
            }
        }
        snapshot();
        String cur = n.get("orientation", XmlCodeGen.simpleType(n.tag).equals("RadioGroup") ? "vertical" : "horizontal");
        n.a.put("android:orientation", cur.equals("vertical") ? "horizontal" : "vertical");
        render();
    }

    void moveIntoContainerMenu() {
        final ArrayList<Node> t = targets();
        t.remove(root);
        if (t.isEmpty()) {
            toast("Select a view (not root) first");
            return;
        }
        final ArrayList<Node> containers = new ArrayList<Node>();
        for (Node n : all()) {
            if (!n.group()) continue;
            boolean insideMoved = false;
            for (Node mv : t) {
                for (Node q = n; q != null; q = q.parent) {
                    if (q == mv) {
                        insideMoved = true;
                        break;
                    }
                }
            }
            if (!insideMoved && !(n.full() && !t.contains(n.kids.get(0)))) containers.add(n);
        }
        if (containers.isEmpty()) {
            toast("No target container available");
            return;
        }
        Sheet sh = new Sheet(act, th).title("Move Into Container", "Pick destination container");
        for (final Node dest : containers) {
            String id = dest.get("id", "").replace("@+id/", "");
            String lbl = XmlCodeGen.simpleType(dest.tag) + (id.length() > 0 ? "  #" + id : "") + (dest == root ? " (root)" : "");
            sh.option(lbl, false, new Runnable() {
                public void run() {
                    if (dest.tag.endsWith("ScrollView") && t.size() > 1) {
                        toast("ScrollView can hold only one child");
                        return;
                    }
                    snapshot();
                    for (Node mv : t) {
                        if (mv.parent != null) mv.parent.kids.remove(mv);
                        mv.parent = dest;
                        dest.kids.add(mv);
                    }
                    picks.clear();
                    selected = t.get(0);
                    render();
                }
            });
        }
        sh.done("Cancel").show();
    }

    void edit(int w) throws Exception {
        if (w == 0) {
            multi = !multi;
            picks.clear();
            if (multi && selected != null && selected != root) picks.add(selected);
            render();
            return;
        }
        if (w == 8) {
            templates();
            return;
        }
        ArrayList<Node> t = targets();
        if (w != 2) t.remove(root);
        if (w == 2) {
            Node to = selected == null ? root : selected.group() ? selected : selected.parent == null ? root : selected.parent;
            if (clip.isEmpty()) {
                toast("Copy something first");
                return;
            }
            if (to.tag.endsWith("ScrollView") && to.kids.size() + clip.size() > 1) {
                toast("ScrollView can hold only one child");
                return;
            }
            snapshot();
            for (String x : clip) paste(x, to);
            render();
            return;
        }
        if (t.isEmpty()) {
            toast("Select a view (not the root)");
            return;
        }
        if (w == 1) {
            clip.clear();
            for (Node n : t) clip.add(xml(n));
            toast("Copied " + t.size());
        } else if (w == 3) {
            for (Node n : t) {
                if (n.parent.tag.endsWith("ScrollView")) {
                    toast("ScrollView can hold only one child");
                    return;
                }
            }
            snapshot();
            for (Node n : t) paste(xml(n), n.parent);
            render();
        } else if (w == 4) {
            snapshot();
            for (Node n : t) n.parent.kids.remove(n);
            picks.clear();
            selected = null;
            render();
        } else if (w == 7) {
            final String body = xml(t.get(0));
            input("Template name", "", new Pick() {
                public void on(String name) {
                    if (name.trim().length() > 0) {
                        getPreferences(0).edit().putString("tpl:" + name.trim(), body).apply();
                        toast("Template saved");
                    }
                }
            });
        } else {
            Node p = t.get(0).parent;
            for (Node n : t) {
                if (n.parent != p) {
                    toast("Pick views with the same parent");
                    return;
                }
            }
            snapshot();
            Node box = create(w == 5 ? "LinearLayout (V)" : "LinearLayout (H)");
            int at = p.kids.indexOf(t.get(0));
            box.parent = p;
            p.kids.add(at, box);
            for (Node n : t) {
                p.kids.remove(n);
                n.parent = box;
                box.kids.add(n);
            }
            picks.clear();
            selected = box;
            render();
        }
    }

    void paste(String x, Node to) throws Exception {
        Node c = parse(x);
        clearIds(c);
        c.parent = to;
        to.kids.add(c);
    }

    void templates() {
        final ArrayList<String> keys = new ArrayList<String>();
        for (String k : getPreferences(0).getAll().keySet()) if (k.startsWith("tpl:")) keys.add(k);
        if (keys.isEmpty()) {
            toast("No saved templates yet");
            return;
        }
        Sheet sh = new Sheet(act, th).title("Insert Template", keys.size() + " saved");
        for (final String key : keys) {
            sh.option(key.substring(4), false, new Runnable() {
                public void run() {
                    try {
                        clip.clear();
                        clip.add(getPreferences(0).getString(key, ""));
                        edit(2);
                    } catch (Exception e) {
                        toast("Saved template is invalid");
                    }
                }
            });
        }
        sh.done("Cancel").show();
    }

    void deviceMenu() {
        Sheet sh = new Sheet(act, th).title("Preview Viewport", "Responsive phone, foldable, and tablet sizes");
        for (int i = 0; i < DEVICE_LABELS.length; i++) {
            final int idx = i;
            boolean active = devW == DEVICE_SIZES[i][0] && devH == DEVICE_SIZES[i][1];
            sh.option(DEVICE_LABELS[i], active, new Runnable() {
                public void run() {
                    devW = DEVICE_SIZES[idx][0];
                    devH = DEVICE_SIZES[idx][1];
                    applyViewport();
                }
            });
        }
        sh.divider()
            .action(Ic.REFRESH, "Rotate Orientation", "Swap width & height (" + devH + "\u00D7" + devW + ")", false, new Runnable() {
                public void run() {
                    int x = devW;
                    devW = devH;
                    devH = x;
                    applyViewport();
                }
            })
            .action(Ic.DESKTOP, dark ? "Switch to Light Canvas" : "Switch to Dark Canvas", "Toggle preview frame background polarity", false, new Runnable() {
                public void run() {
                    dark = !dark;
                    render();
                }
            })
            .done("Close")
            .show();
    }

    private void applyViewport() {
        ViewGroup.LayoutParams lp = phone.getLayoutParams();
        lp.width = dp(devW);
        lp.height = dp(devH);
        phone.setLayoutParams(lp);
        fit();
        render();
    }

    void problems() {
        final ArrayList<Node> where = new ArrayList<Node>();
        ArrayList<String> text = new ArrayList<String>();
        HashSet<String> ids = new HashSet<String>();
        for (Node n : all()) {
            String id = n.get("id", "").replace("@+id/", ""), name = id.length() > 0 ? id : XmlCodeGen.simpleType(n.tag);
            int depth = 0;
            for (Node q = n.parent; q != null; q = q.parent) depth++;
            View v = views.get(n);
            ArrayList<String> found = new ArrayList<String>();
            if (id.length() > 0 && !ids.add(id)) found.add("duplicate id");
            if (!n.a.containsKey("android:layout_width") || !n.a.containsKey("android:layout_height")) found.add("missing width/height");
            if ((n.tag.endsWith("ImageView") || n.tag.endsWith("FloatingActionButton")) && !n.a.containsKey("android:contentDescription")) {
                found.add("missing contentDescription");
            }
            if (depth >= 7) found.add("nested very deep");
            if (v != null && n.parent != null && !n.parent.tag.endsWith("ScrollView")) {
                View pv = (View) v.getParent();
                if (v.getRight() > pv.getWidth() || v.getBottom() > pv.getHeight()) found.add("overflows parent in preview");
            }
            for (String f : found) {
                where.add(n);
                text.add(name + ": " + f);
            }
        }
        if (text.isEmpty()) {
            toast("No layout problems found");
            return;
        }
        Sheet sh = new Sheet(act, th).title(text.size() + " Layout Issues", "Tap an issue to select that view");
        for (int i = 0; i < text.size(); i++) {
            final Node target = where.get(i);
            sh.action(Ic.WARN, text.get(i), null, false, new Runnable() {
                public void run() {
                    select(target);
                }
            });
        }
        sh.done("Close").show();
    }

    void tool(String name, final Runnable run) {
        TextView t = label(name, 11, th.fg);
        t.setBackground(round(surfaceFill(), 9, th.border));
        t.setPadding(dp(8), dp(6), dp(8), dp(6));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.leftMargin = dp(4);
        suggest.addView(t, p);
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                run.run();
            }
        });
    }

    void jumpToSelected() {
        int k = all().indexOf(selected);
        Matcher m = Pattern.compile("<[A-Za-z]").matcher(code.getText());
        for (int i = 0; m.find(); i++) {
            if (i == k) {
                code.requestFocus();
                code.setSelection(m.start());
                return;
            }
        }
    }

    void goToView() {
        int cursor = Math.max(0, code.getSelectionStart());
        String text = code.getText().toString();
        if (!leaveCode()) return;
        Matcher c = Pattern.compile("(?s)<!--.*?-->").matcher(text.substring(0, cursor));
        Matcher m = Pattern.compile("<[A-Za-z]").matcher(c.replaceAll(""));
        int count = 0;
        while (m.find()) count++;
        if (cursor < text.length() && text.charAt(cursor) == '<') count++;
        ArrayList<Node> nodes = all();
        mode = "Design";
        selected = nodes.get(Math.max(0, Math.min(count, nodes.size()) - 1));
        render();
    }

    void findReplace() {
        Sheet sh = new Sheet(act, th).title("Find & Replace in XML", null);
        final EditText a = sh.input("Find", "");
        final EditText b = sh.input("Replace with", "");
        sh.add(a, 4).add(b, 8);
        LinearLayout row = box(0);
        row.setPadding(0, dp(8), 0, 0);
        TextView rep = button(row, "Replace All", th.fg, surfaceFill(), th.border, 1f, new Runnable() {
            public void run() {
                String q = a.getText().toString();
                if (q.length() == 0) {
                    toast("Enter text to find");
                    return;
                }
                String txt = code.getText().toString();
                if (!txt.contains(q)) {
                    toast("Not found");
                    return;
                }
                code.setText(txt.replace(q, b.getText().toString()));
                toast("Replaced all occurrences");
            }
        });
        sh.add(row, 4);
        sh.buttons("Close", "Find Next", new Sheet.Go() {
            public boolean run() {
                String q = a.getText().toString(), all = code.getText().toString();
                int at = all.indexOf(q, Math.max(0, code.getSelectionEnd()));
                if (at < 0) at = all.indexOf(q);
                if (q.length() == 0 || at < 0) {
                    toast("Not found");
                    return false;
                }
                code.requestFocus();
                code.setSelection(at, at + q.length());
                return true;
            }
        }).show();
    }

    boolean isRow(Node n) {
        String s = XmlCodeGen.simpleType(n.tag);
        if (s.equals("TableRow")) return true;
        if (s.equals("ChipGroup")) return !n.get("orientation", "horizontal").equals("vertical");
        if (s.equals("RadioGroup")) return n.get("orientation", "vertical").equals("horizontal");
        return s.equals("LinearLayout") && !n.get("orientation", "").equals("vertical");
    }

    void clearIds(Node n) {
        n.a.remove("android:id");
        for (Node k : n.kids) clearIds(k);
    }

    void insert(Node n, Node to, int index) {
        for (Node p = to; p != null; p = p.parent) if (p == n) return;
        if (to.full() && n.parent != to) {
            toast("ScrollView can hold only one child");
            return;
        }
        snapshot();
        if (n.parent != null) {
            int old = n.parent.kids.indexOf(n);
            if (n.parent == to && old < index) index--;
            n.parent.kids.remove(old);
        }
        n.parent = to;
        to.kids.add(Math.min(index, to.kids.size()), n);
        selected = n;
        render();
    }

    void snapshot() {
        undo.add(xml(root));
        if (undo.size() > 50) undo.remove(0);
        redo.clear();
    }

    void history(ArrayList<String> from, ArrayList<String> to) {
        if (from.isEmpty()) return;
        try {
            to.add(xml(root));
            root = parse(from.remove(from.size() - 1));
            selected = null;
            render();
        } catch (Exception e) {
            toast("Could not restore history state");
        }
    }

    float number(String s) {
        try {
            return Float.parseFloat(s.replaceAll("[a-z]+$", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    int dim(String s) {
        if (s.startsWith("@") || s.startsWith("?")) return -2;
        if (s.equals("match_parent") || s.equals("fill_parent")) return -1;
        if (s.equals("wrap_content")) return -2;
        return s.endsWith("px") ? (int) number(s) : dp(number(s));
    }

    int gravity(String s) {
        int r = 0;
        for (String p : s.split("\\|")) {
            if (p.equals("center")) r |= Gravity.CENTER;
            if (p.equals("center_vertical")) r |= Gravity.CENTER_VERTICAL;
            if (p.equals("center_horizontal")) r |= Gravity.CENTER_HORIZONTAL;
            if (p.equals("top")) r |= Gravity.TOP;
            if (p.equals("bottom")) r |= Gravity.BOTTOM;
            if (p.equals("left") || p.equals("start")) r |= Gravity.START;
            if (p.equals("right") || p.equals("end")) r |= Gravity.END;
        }
        return r == 0 ? Gravity.TOP | Gravity.START : r;
    }

    ViewGroup.LayoutParams params(Node n, ViewGroup parent) {
        int w = dim(n.get("layout_width", "wrap_content")), h = dim(n.get("layout_height", "wrap_content"));
        int m = dim(n.get("layout_margin", "0")), g = n.a.containsKey("android:layout_gravity") ? gravity(n.get("layout_gravity", "")) : -1;
        ViewGroup.MarginLayoutParams p;
        if (parent instanceof LinearLayout) {
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(w, h, number(n.get("layout_weight", "0")));
            l.gravity = g;
            p = l;
        } else {
            FrameLayout.LayoutParams f = new FrameLayout.LayoutParams(w, h);
            f.gravity = g;
            p = f;
        }
        p.setMargins(side(n, "Left", m), side(n, "Top", m), side(n, "Right", m), side(n, "Bottom", m));
        return p;
    }

    int side(Node n, String s, int all) {
        String v = n.get("layout_margin" + s, null);
        return v == null ? all : dim(v);
    }

    String xml(Node n) {
        return serializeXml(n, n == root && decl, docNs);
    }

    static String serializeXml(Node n, boolean withDecl, Map<String, String> extraNs) {
        StringBuilder b = new StringBuilder();
        if (withDecl) b.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        write(b, n, "", extraNs);
        return b.toString();
    }

    static String esc(String v) {
        StringBuilder b = new StringBuilder(v.length() + 8);
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '&') b.append("&amp;");
            else if (c == '<') b.append("&lt;");
            else if (c == '"') b.append("&quot;");
            else if (c == '\n') b.append("&#10;");
            else if (c == '\r') b.append("&#13;");
            else if (c == '\t') b.append("&#9;");
            else b.append(c);
        }
        return b.toString();
    }

    static void write(StringBuilder b, Node n, String in, Map<String, String> docNs) {
        for (String c : n.notes) b.append(in).append("<!--").append(c).append("-->\n");
        b.append(in).append('<').append(n.tag);
        if (in.length() == 0) {
            b.append(" xmlns:android=\"http://schemas.android.com/apk/res/android\"");
            if (usesPrefix(n, "app:") || (docNs != null && docNs.containsKey("xmlns:app"))) {
                b.append(" xmlns:app=\"http://schemas.android.com/apk/res-auto\"");
            }
            if (usesPrefix(n, "tools:") || (docNs != null && docNs.containsKey("xmlns:tools"))) {
                b.append(" xmlns:tools=\"http://schemas.android.com/tools\"");
            }
            if (docNs != null) {
                for (Map.Entry<String, String> e : docNs.entrySet()) {
                    if (!e.getKey().equals("xmlns:android") && !e.getKey().equals("xmlns:app") && !e.getKey().equals("xmlns:tools")) {
                        b.append(' ').append(e.getKey()).append("=\"").append(esc(e.getValue())).append('"');
                    }
                }
            }
        }
        for (Map.Entry<String, String> e : n.a.entrySet()) {
            b.append('\n').append(in).append("    ").append(e.getKey()).append("=\"").append(esc(e.getValue())).append('"');
        }
        if (n.kids.isEmpty() && n.tail.isEmpty()) {
            b.append(" />\n");
            return;
        }
        b.append(">\n");
        for (Node k : n.kids) write(b, k, in + "    ", null);
        for (String c : n.tail) b.append(in).append("    <!--").append(c).append("-->\n");
        b.append(in).append("</").append(n.tag).append(">\n");
    }

    static boolean usesPrefix(Node n, String prefix) {
        for (String k : n.a.keySet()) if (k.startsWith(prefix)) return true;
        for (Node k : n.kids) if (usesPrefix(k, prefix)) return true;
        return false;
    }

    Node parse(String text) throws Exception {
        LinkedHashMap<String, String> ns = new LinkedHashMap<String, String>();
        Node parsed = parseXml(text, ns);
        nsSeen = ns;
        return parsed;
    }

    static Node parseXml(String text, Map<String, String> nsOut) throws Exception {
        XmlPullParser x = Xml.newPullParser();
        x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
        x.setInput(new StringReader(text.trim()));
        Node top = null, current = null;
        ArrayList<String> pending = new ArrayList<String>();
        for (int e = x.nextToken(); e != XmlPullParser.END_DOCUMENT; e = x.nextToken()) {
            if (e == XmlPullParser.START_TAG) {
                Node n = new Node(x.getName());
                for (int i = 0; i < x.getAttributeCount(); i++) {
                    String name = x.getAttributeName(i);
                    if (!name.startsWith("xmlns")) n.a.put(name, x.getAttributeValue(i));
                    else if (current == null && nsOut != null) nsOut.put(name, x.getAttributeValue(i));
                }
                n.notes.addAll(pending);
                pending.clear();
                if (current == null) top = n;
                else {
                    n.parent = current;
                    current.kids.add(n);
                }
                current = n;
            } else if (e == XmlPullParser.END_TAG) {
                if (current == null) throw new Exception("Unexpected closing tag");
                current.tail.addAll(pending);
                pending.clear();
                current = current.parent;
            } else if (e == XmlPullParser.COMMENT) {
                pending.add(x.getText());
            }
        }
        if (top == null || current != null) throw new Exception("Incomplete XML");
        return top;
    }
}
