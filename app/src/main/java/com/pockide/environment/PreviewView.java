package com.pockide.environment;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;

/**
 * WebView preview with mobile/desktop viewport toggle, JS console, live DOM/CSS element picker
 * & computed-style/inline editor, and localStorage/sessionStorage inspector.
 */
final class PreviewView extends LinearLayout {
	static final int TAB_CONSOLE = 0;
	static final int TAB_DOM = 1;
	static final int TAB_STORAGE = 2;

	private final VTheme th;
	private final WebView web;
	private final ListView consoleList;
	private final ArrayList<CharSequence> lines = new ArrayList<CharSequence>();
	private ArrayAdapter<CharSequence> adapter;
	private final LinearLayout consolePanel;
	private final FrameLayout webHolder;
	private final TextView[] tabViews = new TextView[3];
	private final LinearLayout consoleBody;
	private final ScrollView domBody;
	private final ScrollView storageBody;
	private TextView domSummaryTv;
	private final TextView domStylesTv;
	private final EditText domPropIn;
	private final EditText domTextIn;
	private final EditText domQueryIn;
	private final TextView domPickBtn;
	private final LinearLayout storageList;

	private int activeTab = TAB_CONSOLE;
	private boolean pickerActive;
	private boolean desktop;
	private int errors;
	private File current;
	private Runnable onErrors;

	private static final String INJECT = "(function(){if(window.__vc)return;window.__vc=1;"
			+ "window.addEventListener('unhandledrejection',function(e){console.error('Unhandled promise rejection: '+(e.reason&&e.reason.stack||e.reason));});"
			+ "window.addEventListener('error',function(e){if(e.target&&e.target!==window&&(e.target.src||e.target.href)){console.error('Failed to load: '+(e.target.src||e.target.href));}},true);"
			+ "window.__pocketInspect={active:false,sel:null,hl:null,"
			+ "ensureHl:function(){if(this.hl)return this.hl;var d=document.createElement('div');d.id='__pk_hl';d.style.cssText='position:fixed;pointer-events:none;z-index:2147483647;border:2px solid #6366F1;background:rgba(99,102,241,0.16);display:none;box-sizing:border-box;';document.documentElement.appendChild(d);this.hl=d;return d;},"
			+ "togglePick:function(on){this.active=on;if(!on&&this.hl)this.hl.style.display='none';return on;},"
			+ "selectEl:function(el){if(!el||el.id==='__pk_hl')return;this.sel=el;var r=el.getBoundingClientRect(),h=this.ensureHl();h.style.display='block';h.style.left=r.left+'px';h.style.top=r.top+'px';h.style.width=r.width+'px';h.style.height=r.height+'px';"
			+ "var cs=getComputedStyle(el);var info={tag:el.tagName.toLowerCase(),id:el.id||'',cls:typeof el.className==='string'?el.className:'',text:(el.innerText||'').slice(0,120),rect:Math.round(r.width)+'x'+Math.round(r.height),"
			+ "styles:{display:cs.display,position:cs.position,color:cs.color,background:cs.backgroundColor,fontSize:cs.fontSize,padding:cs.padding,margin:cs.margin,borderRadius:cs.borderRadius}};"
			+ "if(window.__pkBridge)window.__pkBridge.onElementPicked(JSON.stringify(info));},"
			+ "setCss:function(decl){if(!this.sel)return 'No element selected';var p=decl.split(':');if(p.length<2)return 'Use prop: value';this.sel.style.setProperty(p[0].trim(),p.slice(1).join(':').trim());this.selectEl(this.sel);return 'Updated CSS';},"
			+ "setText:function(txt){if(!this.sel)return 'No element selected';this.sel.textContent=txt;this.selectEl(this.sel);return 'Updated text';},"
			+ "querySel:function(q){try{var n=document.querySelectorAll(q);if(n.length>0)this.selectEl(n[0]);return n.length+' match(es)';}catch(e){return 'Invalid selector';}},"
			+ "dumpStorage:function(){var out={local:[],session:[]};try{for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);out.local.push({k:k,v:String(localStorage.getItem(k)).slice(0,120)});}}catch(e){}"
			+ "try{for(var j=0;j<sessionStorage.length;j++){var sk=sessionStorage.key(j);out.session.push({k:sk,v:String(sessionStorage.getItem(sk)).slice(0,120)});}}catch(e){}return JSON.stringify(out);}};"
			+ "document.addEventListener('click',function(ev){if(!window.__pocketInspect.active)return;ev.preventDefault();ev.stopPropagation();window.__pocketInspect.selectEl(ev.target);},true);"
			+ "})();";

	@SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
	PreviewView(Context c, VTheme t) {
		super(c);
		th = t;
		setOrientation(VERTICAL);
		setBackgroundColor(t.bg);
		webHolder = new FrameLayout(c);
		webHolder.setBackgroundColor(0xFF444444);
		web = new WebView(c);
		WebSettings s = web.getSettings();
		s.setJavaScriptEnabled(true);
		s.setDomStorageEnabled(true);
		s.setAllowFileAccess(true);
		s.setBuiltInZoomControls(true);
		s.setDisplayZoomControls(false);
		s.setUseWideViewPort(true);
		try {
			s.setAllowFileAccessFromFileURLs(true);
		} catch (Throwable ignored) {
		}
		web.addJavascriptInterface(new Object() {
			@JavascriptInterface
			public void onElementPicked(final String json) {
				post(() -> renderPickedElement(json));
			}
		}, "__pkBridge");
		web.setBackgroundColor(0xFFFFFFFF);
		web.setWebViewClient(new WebViewClient() {
			@Override
			public void onPageStarted(WebView v, String url, android.graphics.Bitmap b) {
				v.evaluateJavascript(INJECT, null);
			}

			@Override
			public void onPageFinished(WebView v, String url) {
				v.evaluateJavascript(INJECT, null);
				if (pickerActive) {
					v.evaluateJavascript("window.__pocketInspect&&window.__pocketInspect.togglePick(true)", null);
				}
				if (desktop) {
					v.evaluateJavascript("(function(){var m=document.querySelector('meta[name=viewport]');if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}m.content='width=1280';})()", null);
				}
				if (consolePanel.getVisibility() == VISIBLE && activeTab == TAB_STORAGE) {
					refreshStorage();
				}
			}
		});
		web.setWebChromeClient(new WebChromeClient() {
			@Override
			public boolean onConsoleMessage(ConsoleMessage m) {
				String lvl = m.messageLevel().name();
				String src = m.sourceId() == null ? "" : m.sourceId();
				int sl = src.lastIndexOf('/');
				if (sl >= 0) src = src.substring(sl + 1);
				String formatted = m.message() + (src.length() > 0 ? "  (" + src + ":" + m.lineNumber() + ")" : "");
				log(lvl, formatted);
				char cl = "ERROR".equals(lvl) ? 'E' : "WARNING".equals(lvl) ? 'W' : "DEBUG".equals(lvl) ? 'D' : 'I';
				ConsoleLog.add(cl, "WebPreview", formatted);
				return true;
			}
		});
		webHolder.addView(web, new FrameLayout.LayoutParams(-1, -1));
		addView(webHolder, new LayoutParams(-1, 0, 1f));

		consolePanel = new LinearLayout(c);
		consolePanel.setOrientation(VERTICAL);
		consolePanel.setVisibility(GONE);
		consolePanel.setBackgroundColor(t.bar);

		// Inspector header tabs: Console | DOM & CSS | Storage | Clear/Close
		LinearLayout head = new LinearLayout(c);
		head.setGravity(Gravity.CENTER_VERTICAL);
		head.setPadding(dp(8), dp(4), dp(8), dp(4));
		HorizontalScrollView tabScroll = new HorizontalScrollView(c);
		tabScroll.setHorizontalScrollBarEnabled(false);
		LinearLayout tabRow = new LinearLayout(c);
		String[] tabTitles = {"Console", "DOM & CSS", "Storage"};
		for (int i = 0; i < 3; i++) {
			final int idx = i;
			TextView tb = miniChip(tabTitles[i], false, v -> switchTab(idx));
			tabViews[i] = tb;
			LayoutParams lp = new LayoutParams(-2, -2);
			lp.rightMargin = dp(6);
			tabRow.addView(tb, lp);
		}
		tabScroll.addView(tabRow);
		head.addView(tabScroll, new LayoutParams(0, -2, 1f));

		TextView clear = miniChip("Clear", false, v -> {
			lines.clear();
			errors = 0;
			adapter.notifyDataSetChanged();
			if (onErrors != null) onErrors.run();
		});
		head.addView(clear);
		consolePanel.addView(head);

		// Tab 0: Console
		consoleBody = new LinearLayout(c);
		consoleBody.setOrientation(VERTICAL);
		consoleList = new ListView(c);
		consoleList.setDivider(null);
		consoleList.setTranscriptMode(ListView.TRANSCRIPT_MODE_ALWAYS_SCROLL);
		adapter = new ArrayAdapter<CharSequence>(c, android.R.layout.simple_list_item_1, lines) {
			@Override
			public View getView(int p, View cv, ViewGroup parent) {
				TextView tv = (TextView) super.getView(p, cv, parent);
				tv.setTypeface(Typeface.MONOSPACE);
				tv.setTextSize(12);
				tv.setPadding(dp(10), dp(3), dp(10), dp(3));
				tv.setTextColor(th.fg);
				return tv;
			}
		};
		consoleList.setAdapter(adapter);
		consoleBody.addView(consoleList, new LayoutParams(-1, 0, 1f));
		final EditText eval = styleInput("> run JavaScript");
		eval.setImeOptions(EditorInfo.IME_ACTION_SEND);
		eval.setOnEditorActionListener((v, id, e) -> {
			final String code = v.getText().toString();
			if (code.trim().length() == 0) return true;
			log("LOG", "> " + code);
			web.evaluateJavascript("(function(){try{return String(eval(" + quote(code) + "))}catch(e){return 'Error: '+e}})()",
					r -> log(r != null && r.startsWith("\"Error") ? "ERROR" : "LOG", "< " + r));
			v.setText("");
			return true;
		});
		consoleBody.addView(eval, new LayoutParams(-1, -2));
		consolePanel.addView(consoleBody, new LayoutParams(-1, 0, 1f));

		// Tab 1: DOM & CSS Inspector
		domBody = new ScrollView(c);
		domBody.setVisibility(GONE);
		LinearLayout domCol = new LinearLayout(c);
		domCol.setOrientation(VERTICAL);
		domCol.setPadding(dp(10), dp(6), dp(10), dp(10));

		LinearLayout domActions = new LinearLayout(c);
		domActions.setGravity(Gravity.CENTER_VERTICAL);
		domPickBtn = miniChip("Pick Element", false, v -> togglePicker());
		domActions.addView(domPickBtn);
		domQueryIn = styleInput("querySelector (e.g. .btn, h1)");
		LayoutParams qlp = new LayoutParams(0, -2, 1f);
		qlp.leftMargin = dp(6);
		domActions.addView(domQueryIn, qlp);
		TextView qGo = miniChip("Find", true, v -> {
			String q = domQueryIn.getText().toString().trim();
			if (q.isEmpty()) return;
			web.evaluateJavascript("window.__pocketInspect&&window.__pocketInspect.querySel(" + quote(q) + ")",
					r -> domSummaryTv.setText("Selector '" + q + "' -> " + r));
		});
		LayoutParams glp = new LayoutParams(-2, -2);
		glp.leftMargin = dp(6);
		domActions.addView(qGo, glp);
		domCol.addView(domActions);

		domSummaryTv = new TextView(c);
		domSummaryTv.setText("Tap 'Pick Element' then tap any element on the page.");
		domSummaryTv.setTextColor(t.fg);
		domSummaryTv.setTextSize(12);
		domSummaryTv.setTypeface(Typeface.MONOSPACE);
		domSummaryTv.setPadding(0, dp(8), 0, dp(4));
		domCol.addView(domSummaryTv);

		domStylesTv = new TextView(c);
		domStylesTv.setTextColor(t.muted);
		domStylesTv.setTextSize(11);
		domStylesTv.setTypeface(Typeface.MONOSPACE);
		domStylesTv.setPadding(0, 0, 0, dp(6));
		domCol.addView(domStylesTv);

		LinearLayout cssRow = new LinearLayout(c);
		cssRow.setGravity(Gravity.CENTER_VERTICAL);
		domPropIn = styleInput("Live CSS (e.g. color: #ff4444)");
		cssRow.addView(domPropIn, new LayoutParams(0, -2, 1f));
		TextView applyCss = miniChip("Set CSS", true, v -> {
			String decl = domPropIn.getText().toString().trim();
			if (!decl.isEmpty()) {
				web.evaluateJavascript("window.__pocketInspect&&window.__pocketInspect.setCss(" + quote(decl) + ")", null);
			}
		});
		cssRow.addView(applyCss, glp);
		domCol.addView(cssRow);

		LinearLayout txtRow = new LinearLayout(c);
		txtRow.setGravity(Gravity.CENTER_VERTICAL);
		domTextIn = styleInput("Live textContent");
		txtRow.addView(domTextIn, new LayoutParams(0, -2, 1f));
		TextView applyTxt = miniChip("Set Text", false, v -> {
			String tx = domTextIn.getText().toString();
			web.evaluateJavascript("window.__pocketInspect&&window.__pocketInspect.setText(" + quote(tx) + ")", null);
		});
		txtRow.addView(applyTxt, glp);
		LayoutParams trlp = new LayoutParams(-1, -2);
		trlp.topMargin = dp(6);
		domCol.addView(txtRow, trlp);
		domBody.addView(domCol);
		consolePanel.addView(domBody, new LayoutParams(-1, 0, 1f));

		// Tab 2: Storage Inspector
		storageBody = new ScrollView(c);
		storageBody.setVisibility(GONE);
		LinearLayout stWrap = new LinearLayout(c);
		stWrap.setOrientation(VERTICAL);
		stWrap.setPadding(dp(10), dp(6), dp(10), dp(10));
		LinearLayout stTop = new LinearLayout(c);
		stTop.setGravity(Gravity.CENTER_VERTICAL);
		stTop.addView(miniChip("Refresh", false, v -> refreshStorage()));
		TextView clrSt = miniChip("Clear localStorage", false, v ->
				web.evaluateJavascript("localStorage.clear();sessionStorage.clear();'cleared'", r -> refreshStorage()));
		clrSt.setTextColor(t.error);
		stTop.addView(clrSt, glp);
		stWrap.addView(stTop);
		storageList = new LinearLayout(c);
		storageList.setOrientation(VERTICAL);
		stWrap.addView(storageList);
		storageBody.addView(stWrap);
		consolePanel.addView(storageBody, new LayoutParams(-1, 0, 1f));

		addView(consolePanel, new LayoutParams(-1, dp(245)));
		switchTab(TAB_CONSOLE);
	}

	private void switchTab(int tab) {
		activeTab = tab;
		consoleBody.setVisibility(tab == TAB_CONSOLE ? VISIBLE : GONE);
		domBody.setVisibility(tab == TAB_DOM ? VISIBLE : GONE);
		storageBody.setVisibility(tab == TAB_STORAGE ? VISIBLE : GONE);
		for (int i = 0; i < 3; i++) {
			boolean on = i == tab;
			tabViews[i].setTextColor(on ? th.accent : th.muted);
		}
		if (tab == TAB_STORAGE) refreshStorage();
	}

	private void togglePicker() {
		pickerActive = !pickerActive;
		domPickBtn.setText(pickerActive ? "Picking ✓" : "Pick Element");
		domPickBtn.setTextColor(pickerActive ? th.accent : th.fg);
		web.evaluateJavascript("window.__pocketInspect&&window.__pocketInspect.togglePick(" + pickerActive + ")", null);
	}

	private void renderPickedElement(String json) {
		try {
			JSONObject o = new JSONObject(json);
			String tag = o.optString("tag");
			String id = o.optString("id");
			String cls = o.optString("cls");
			String rect = o.optString("rect");
			String text = o.optString("text");
			StringBuilder head = new StringBuilder("<").append(tag);
			if (!id.isEmpty()) head.append("#").append(id);
			if (!cls.isEmpty()) head.append(".").append(cls.trim().replaceAll("\\s+", "."));
			head.append(">  ").append(rect);
			domSummaryTv.setText(head.toString());
			domTextIn.setText(text);
			JSONObject st = o.optJSONObject("styles");
			if (st != null) {
				domStylesTv.setText("display: " + st.optString("display")
						+ " | font: " + st.optString("fontSize")
						+ " | color: " + st.optString("color")
						+ "\nbg: " + st.optString("background")
						+ " | pad: " + st.optString("padding"));
			}
		} catch (Exception ignored) {
		}
	}

	private void refreshStorage() {
		web.evaluateJavascript("(function(){return window.__pocketInspect?window.__pocketInspect.dumpStorage():'{}';})()", raw -> {
			storageList.removeAllViews();
			try {
				String clean = decodeJsString(raw);
				JSONObject obj = new JSONObject(clean);
				addStorageSection("localStorage", obj.optJSONArray("local"));
				addStorageSection("sessionStorage", obj.optJSONArray("session"));
			} catch (Exception e) {
				TextView tv = new TextView(getContext());
				tv.setText("No storage entries.");
				tv.setTextColor(th.muted);
				tv.setPadding(0, dp(8), 0, 0);
				storageList.addView(tv);
			}
		});
	}

	private void addStorageSection(String name, JSONArray arr) {
		TextView h = new TextView(getContext());
		h.setText(name + " (" + (arr != null ? arr.length() : 0) + ")");
		h.setTextColor(th.accent);
		h.setTextSize(12);
		h.setTypeface(Typeface.DEFAULT_BOLD);
		h.setPadding(0, dp(8), 0, dp(4));
		storageList.addView(h);
		if (arr == null || arr.length() == 0) {
			TextView empty = new TextView(getContext());
			empty.setText("Empty");
			empty.setTextColor(th.muted);
			empty.setTextSize(11);
			storageList.addView(empty);
			return;
		}
		for (int i = 0; i < arr.length(); i++) {
			JSONObject it = arr.optJSONObject(i);
			if (it == null) continue;
			TextView row = new TextView(getContext());
			row.setText(it.optString("k") + " = " + it.optString("v"));
			row.setTextColor(th.fg);
			row.setTypeface(Typeface.MONOSPACE);
			row.setTextSize(11);
			row.setPadding(0, dp(2), 0, dp(2));
			storageList.addView(row);
		}
	}

	private static String decodeJsString(String raw) {
		if (raw == null || "null".equals(raw)) return "{}";
		if (raw.startsWith("\"") && raw.endsWith("\"") && raw.length() >= 2) {
			raw = raw.substring(1, raw.length() - 1)
					.replace("\\\"", "\"")
					.replace("\\\\", "\\");
		}
		return raw;
	}

	private EditText styleInput(String hint) {
		EditText ed = new EditText(getContext());
		ed.setHint(hint);
		ed.setHintTextColor(th.muted);
		ed.setTextColor(th.fg);
		ed.setTypeface(Typeface.MONOSPACE);
		ed.setTextSize(12);
		ed.setSingleLine(true);
		ed.setBackgroundColor(th.bg);
		ed.setPadding(dp(10), dp(8), dp(10), dp(8));
		ed.setMinimumHeight(dp(44));
		return ed;
	}

	private TextView miniChip(String text, boolean primary, OnClickListener l) {
		TextView t = new TextView(getContext());
		t.setText(text);
		t.setTextColor(primary ? th.accent : th.fg);
		t.setTextSize(12);
		t.setTypeface(Typeface.DEFAULT_BOLD);
		t.setGravity(Gravity.CENTER);
		t.setMinHeight(dp(40));
		t.setPadding(dp(10), dp(6), dp(10), dp(6));
		GradientDrawable g = new GradientDrawable();
		g.setColor(primary ? ((0x20 << 24) | (th.accent & 0x00FFFFFF)) : th.surface);
		g.setCornerRadius(dp(10));
		g.setStroke(Math.max(1, dp(1)), primary ? th.accent : th.border);
		t.setBackground(g);
		t.setOnClickListener(l);
		return t;
	}

	private int dp(int v) {
		return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
	}

	private static String quote(String s) {
		StringBuilder sb = new StringBuilder("\"");
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '"' || c == '\\') sb.append('\\').append(c);
			else if (c == '\n') sb.append("\\n");
			else if (c != '\r') sb.append(c);
		}
		return sb.append('"').toString();
	}

	void setOnErrors(Runnable r) {
		onErrors = r;
	}

	int errorCount() {
		return errors;
	}

	void log(String level, String msg) {
		int color = th.fg;
		if ("ERROR".equals(level)) {
			color = 0xFFF14C4C;
			errors++;
		} else if ("WARNING".equals(level)) color = 0xFFE5C07B;
		else if ("DEBUG".equals(level) || "TIP".equals(level)) color = th.muted;
		SpannableString sp = new SpannableString("[" + level.toLowerCase() + "] " + msg);
		sp.setSpan(new ForegroundColorSpan(color), 0, sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		lines.add(sp);
		if (lines.size() > 500) lines.remove(0);
		adapter.notifyDataSetChanged();
		if (onErrors != null) onErrors.run();
	}

	void load(File f) {
		current = f;
		lines.clear();
		errors = 0;
		adapter.notifyDataSetChanged();
		web.loadUrl("file://" + f.getAbsolutePath());
	}

	void reload() {
		if (current != null) load(current);
	}

	boolean toggleDesktop() {
		desktop = !desktop;
		WebSettings s = web.getSettings();
		s.setLoadWithOverviewMode(desktop);
		s.setUserAgentString(desktop
				? "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
				: null);
		reload();
		return desktop;
	}

	boolean toggleConsole() {
		boolean show = consolePanel.getVisibility() != VISIBLE || activeTab != TAB_CONSOLE;
		switchTab(TAB_CONSOLE);
		consolePanel.setVisibility(show ? VISIBLE : GONE);
		return show;
	}

	boolean toggleInspector(int tab) {
		boolean same = consolePanel.getVisibility() == VISIBLE && activeTab == tab;
		if (same) {
			consolePanel.setVisibility(GONE);
			return false;
		}
		switchTab(tab);
		consolePanel.setVisibility(VISIBLE);
		if (tab == TAB_DOM && !pickerActive) togglePicker();
		return true;
	}

	void destroy() {
		web.loadUrl("about:blank");
		web.destroy();
	}
}
