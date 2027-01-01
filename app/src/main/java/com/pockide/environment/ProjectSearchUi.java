package com.pockide.environment;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.divider.MaterialDivider;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Material 3 XML Project-wide Search and Replace dialog.
 * Supports Regex, Case Sensitive, Whole Word, Path Filter, live replacement preview,
 * single-hit replace, bulk Replace All with one-tap Undo Snapshot, and click-to-jump navigation.
 */
final class ProjectSearchUi {
	interface Host {
		void saveAll();
		File activeFile();
		String activeFullText();
		String activeSelection();
		void openAt(File file, int line0, int col);
		void reloadFiles(List<File> files);
	}

	static final class ReplaceResult {
		final int filesChanged;
		final int replacements;
		final Map<File, String> undoSnapshot;

		ReplaceResult(int filesChanged, int replacements, Map<File, String> undoSnapshot) {
			this.filesChanged = filesChanged;
			this.replacements = replacements;
			this.undoSnapshot = undoSnapshot;
		}
	}

	private ProjectSearchUi() {}

	/** Pure-Java bulk replacement helper across target files with pre-edit undo snapshots. */
	static ReplaceResult replaceAcrossFiles(List<File> files, Pattern pattern, String replacement, boolean regex) {
		HashMap<File, String> snapshots = new HashMap<File, String>();
		if (files == null || pattern == null) return new ReplaceResult(0, 0, snapshots);
		String repl = replacement == null ? "" : replacement;
		int changed = 0;
		int count = 0;
		for (File f : files) {
			if (f == null || !f.isFile() || Fs.isBinary(f)) continue;
			String before = Fs.read(f);
			int n = Fs.replaceInFile(f, pattern, repl, regex);
			if (n > 0) {
				snapshots.put(f, before);
				changed++;
				count += n;
			}
		}
		return new ReplaceResult(changed, count, snapshots);
	}

	static void show(final Activity act, final VTheme th, final File project,
					 final ExecutorService io, boolean thisFileOnly, final Host host) {
		if (act == null || project == null || host == null) return;
		final Handler main = new Handler(Looper.getMainLooper());
		final Dialog d = new Dialog(act, th.light
				? android.R.style.Theme_DeviceDefault_Light_Dialog_NoActionBar
				: android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);

		View root = M3Ui.inflate(act, R.layout.sheet_project_search_m3, null, false);
		root.setBackgroundColor(th.bg);

		LinearLayout topBar = root.findViewById(R.id.proj_search_top);
		topBar.setBackgroundColor(th.bar);
		TextView titleTv = root.findViewById(R.id.proj_search_title);
		titleTv.setTextColor(th.fg);
		final TextView infoTv = root.findViewById(R.id.proj_search_info);
		infoTv.setTextColor(th.muted);
		ImageButton closeBtn = root.findViewById(R.id.proj_search_close);
		closeBtn.setImageDrawable(new Ic(Ic.CLOSE, th.fg));
		closeBtn.setOnClickListener(v -> d.dismiss());

		M3Ui.styleDivider((MaterialDivider) root.findViewById(R.id.proj_search_div_top), th);
		M3Ui.styleDivider((MaterialDivider) root.findViewById(R.id.proj_search_div_bottom), th);

		MaterialCardView formCard = root.findViewById(R.id.proj_search_form_card);
		M3Ui.styleCard(act, formCard, th, 16, false);

		final EditText findIn = root.findViewById(R.id.proj_search_find);
		final EditText replIn = root.findViewById(R.id.proj_search_replace);
		final EditText filterIn = root.findViewById(R.id.proj_search_filter);
		M3Ui.styleInput(act, findIn, th, 12);
		M3Ui.styleInput(act, replIn, th, 12);
		M3Ui.styleInput(act, filterIn, th, 12);

		String sel = host.activeSelection();
		if (sel != null && sel.length() > 0 && sel.indexOf('\n') < 0) {
			findIn.setText(sel);
			findIn.setSelection(sel.length());
		}

		final boolean[] flags = {false, false, false, thisFileOnly}; // regex, case, word, thisFile
		final String[] chipLabels = {".* Regex", "Aa Case", "Word", "This File"};
		final TextView[] chipViews = new TextView[4];
		LinearLayout chipsRow = root.findViewById(R.id.proj_search_chips);
		final Runnable[] runSearch = new Runnable[1];

		for (int i = 0; i < 4; i++) {
			final int idx = i;
			TextView c = M3Ui.makePillChip(act, th, chipLabels[i], flags[i], v -> {
				flags[idx] = !flags[idx];
				M3Ui.stylePillChip(act, chipViews[idx], th, flags[idx]);
				if (runSearch[0] != null) runSearch[0].run();
			});
			chipViews[i] = c;
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = M3Ui.dp(act, 6);
			chipsRow.addView(c, lp);
		}

		ListView lv = root.findViewById(R.id.proj_search_list);
		final ArrayList<Fs.Hit> hits = new ArrayList<Fs.Hit>();
		final MaterialButton undoBtn = root.findViewById(R.id.proj_search_undo_btn);
		final MaterialButton replaceAllBtn = root.findViewById(R.id.proj_search_replace_all_btn);
		M3Ui.styleOutlinedButton(undoBtn, th);
		M3Ui.styleFilledButton(replaceAllBtn, th);

		final HashMap<File, String> undoSnapshot = new HashMap<File, String>();

		final BaseAdapter adapter = new BaseAdapter() {
			@Override public int getCount() { return hits.size(); }
			@Override public Object getItem(int p) { return hits.get(p); }
			@Override public long getItemId(int p) { return p; }

			@Override
			public View getView(int p, View cv, ViewGroup parent) {
				final Fs.Hit h = hits.get(p);
				MaterialCardView card = new MaterialCardView(M3Ui.themedContext(act));
				M3Ui.styleCard(act, card, th, 14, false);
				LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
				clp.bottomMargin = M3Ui.dp(act, 6);
				card.setLayoutParams(clp);

				LinearLayout row = new LinearLayout(act);
				row.setGravity(Gravity.CENTER_VERTICAL);
				row.setPadding(M3Ui.dp(act, 12), M3Ui.dp(act, 10), M3Ui.dp(act, 10), M3Ui.dp(act, 10));

				LinearLayout col = new LinearLayout(act);
				col.setOrientation(LinearLayout.VERTICAL);

				SpannableStringBuilder sb = new SpannableStringBuilder(h.preview == null ? "" : h.preview);
				String qTxt = findIn.getText().toString();
				if (qTxt.length() > 0 && sb.length() > 0) {
					try {
						Pattern hp = Fs.pattern(qTxt, flags[0], flags[1], flags[2]);
						Matcher hm = hp.matcher(sb.toString());
						if (hm.find() && hm.end() > hm.start()) {
							sb.setSpan(new ForegroundColorSpan(th.accent), hm.start(), hm.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
							sb.setSpan(new StyleSpan(Typeface.BOLD), hm.start(), hm.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
						}
					} catch (Exception ignored) {}
				}

				TextView pv = new TextView(act);
				pv.setText(sb);
				pv.setTextColor(th.fg);
				pv.setTextSize(13);
				pv.setTypeface(Typeface.MONOSPACE);
				pv.setSingleLine(true);
				pv.setEllipsize(TextUtils.TruncateAt.END);
				col.addView(pv);

				String rTxt = replIn.getText().toString();
				if (rTxt.length() > 0 && qTxt.length() > 0) {
					try {
						Pattern rp = Fs.pattern(qTxt, flags[0], flags[1], flags[2]);
						String afterLine = Fs.previewReplacement(h.preview == null ? "" : h.preview, rp, rTxt, flags[0]);
						TextView rpView = new TextView(act);
						rpView.setText("→ " + afterLine);
						rpView.setTextColor(th.accent);
						rpView.setTextSize(12);
						rpView.setTypeface(Typeface.MONOSPACE);
						rpView.setSingleLine(true);
						rpView.setEllipsize(TextUtils.TruncateAt.END);
						col.addView(rpView);
					} catch (Exception ignored) {}
				}

				TextView sub = new TextView(act);
				sub.setText(Fs.rel(project, h.file) + ":" + (h.line + 1) + ":" + (h.col + 1));
				sub.setTextColor(th.muted);
				sub.setTextSize(11);
				sub.setSingleLine(true);
				sub.setEllipsize(TextUtils.TruncateAt.START);
				col.addView(sub);

				row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));

				TextView repChip = M3Ui.makePillChip(act, th, "Replace", false, v -> {
					try {
						Pattern pat = Fs.pattern(findIn.getText().toString(), flags[0], flags[1], flags[2]);
						host.saveAll();
						String before = Fs.read(h.file);
						if (Fs.replaceSingleHit(h, pat, replIn.getText().toString(), flags[0])) {
							undoSnapshot.put(h.file, before);
							undoBtn.setVisibility(View.VISIBLE);
							host.reloadFiles(java.util.Collections.singletonList(h.file));
							Toast.makeText(act, "Replaced 1 match", Toast.LENGTH_SHORT).show();
							if (runSearch[0] != null) runSearch[0].run();
						} else {
							Toast.makeText(act, "Could not replace match", Toast.LENGTH_SHORT).show();
						}
					} catch (Exception ex) {
						Toast.makeText(act, "Invalid pattern", Toast.LENGTH_SHORT).show();
					}
				});
				LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
				rlp.leftMargin = M3Ui.dp(act, 8);
				row.addView(repChip, rlp);

				card.addView(row);
				card.setOnClickListener(v -> {
					d.dismiss();
					host.openAt(h.file, h.line, h.col);
				});
				return card;
			}
		};
		lv.setAdapter(adapter);

		final int[] gen = {0};
		runSearch[0] = () -> {
			final int my = ++gen[0];
			String q = findIn.getText().toString();
			final String ff = filterIn.getText().toString();
			hits.clear();
			if (q.length() == 0) {
				infoTv.setText("Enter a search query");
				adapter.notifyDataSetChanged();
				return;
			}
			final Pattern p;
			try {
				p = Fs.pattern(q, flags[0], flags[1], flags[2]);
			} catch (Exception ex) {
				infoTv.setText("Invalid pattern: " + ex.getMessage());
				adapter.notifyDataSetChanged();
				return;
			}
			host.saveAll();
			if (flags[3]) {
				File af = host.activeFile();
				String txt = host.activeFullText();
				if (af != null && txt != null) {
					Fs.searchText(af, txt, p, hits, 1000);
				}
				infoTv.setText(hits.size() + " matches in " + (af != null ? af.getName() : "active file"));
				adapter.notifyDataSetChanged();
				return;
			}
			infoTv.setText("Searching across " + project.getName() + "…");
			adapter.notifyDataSetChanged();
			io.execute(() -> {
				final ArrayList<Fs.Hit> res = Fs.searchFiltered(project, p, ff, 1000);
				main.post(() -> {
					if (my != gen[0] || !d.isShowing()) return;
					hits.clear();
					hits.addAll(res);
					infoTv.setText(hits.size() + (hits.size() >= 1000 ? "+" : "")
							+ " matches in " + Fs.filesWithHits(hits).size() + " file(s)"
							+ (ff.trim().length() > 0 ? " (filtered)" : ""));
					adapter.notifyDataSetChanged();
				});
			});
		};

		final Runnable debounced = () -> runSearch[0].run();
		TextWatcher tw = new TextWatcher() {
			public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
			public void onTextChanged(CharSequence s, int a, int b, int c) {
				main.removeCallbacks(debounced);
				main.postDelayed(debounced, 260);
			}
			public void afterTextChanged(Editable s) {}
		};
		findIn.addTextChangedListener(tw);
		filterIn.addTextChangedListener(tw);
		replIn.addTextChangedListener(new TextWatcher() {
			public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
			public void onTextChanged(CharSequence s, int a, int b, int c) { adapter.notifyDataSetChanged(); }
			public void afterTextChanged(Editable s) {}
		});

		undoBtn.setOnClickListener(v -> {
			if (undoSnapshot.isEmpty()) return;
			ArrayList<File> restored = new ArrayList<File>(undoSnapshot.keySet());
			for (Map.Entry<File, String> en : undoSnapshot.entrySet()) {
				Fs.write(en.getKey(), en.getValue());
			}
			undoSnapshot.clear();
			undoBtn.setVisibility(View.GONE);
			host.reloadFiles(restored);
			Toast.makeText(act, "Restored " + restored.size() + " file(s)", Toast.LENGTH_SHORT).show();
			runSearch[0].run();
		});

		replaceAllBtn.setOnClickListener(v -> {
			if (hits.isEmpty()) {
				Toast.makeText(act, "Nothing to replace", Toast.LENGTH_SHORT).show();
				return;
			}
			final Pattern p;
			try {
				p = Fs.pattern(findIn.getText().toString(), flags[0], flags[1], flags[2]);
			} catch (Exception ex) {
				Toast.makeText(act, "Invalid pattern", Toast.LENGTH_SHORT).show();
				return;
			}
			final ArrayList<File> files = Fs.filesWithHits(hits);
			new Sheet(act, th).title("Replace All Matches?",
					hits.size() + " matches across " + files.size() + " file(s)")
					.message("Pre-edit snapshots will remain available under Undo Replace until you close this dialog.")
					.buttons("Cancel", "Replace All", () -> {
						host.saveAll();
						ReplaceResult rr = replaceAcrossFiles(files, p, replIn.getText().toString(), flags[0]);
						undoSnapshot.clear();
						undoSnapshot.putAll(rr.undoSnapshot);
						undoBtn.setVisibility(undoSnapshot.isEmpty() ? View.GONE : View.VISIBLE);
						host.reloadFiles(files);
						Toast.makeText(act, "Replaced " + rr.replacements + " match(es) in " + rr.filesChanged + " file(s)", Toast.LENGTH_SHORT).show();
						runSearch[0].run();
						return true;
					}).show();
		});

		d.setContentView(root);
		if (d.getWindow() != null) {
			d.getWindow().setLayout(-1, -1);
			d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
		}
		d.show();
		if (findIn.getText().length() > 0) runSearch[0].run();
		else findIn.requestFocus();
	}
}
