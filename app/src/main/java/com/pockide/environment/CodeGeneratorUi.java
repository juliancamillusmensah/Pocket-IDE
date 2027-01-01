package com.pockide.environment;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import java.util.ArrayList;
import java.util.List;

/**
 * Interactive Material 3 XML Code Generator sheet for Java & Kotlin files:
 * Constructor, Getters & Setters, equals/hashCode, toString, and @Override method stubs.
 */
final class CodeGeneratorUi {
	interface Host {
		void insertCode(String snippet, String description);
	}

	private CodeGeneratorUi() {}

	static void show(final Activity act, final VTheme th, final String source,
					 final Lang lang, final Host host) {
		if (act == null || host == null) return;
		if (lang != Lang.JAVA && lang != Lang.KOTLIN) {
			Toast.makeText(act, "Code Generator supports Java and Kotlin files", Toast.LENGTH_SHORT).show();
			return;
		}
		final String className = CodeGenerator.extractPrimaryClassName(source);
		final List<CodeGenerator.FieldInfo> fields = CodeGenerator.extractFields(source, lang);

		final Sheet sheet = new Sheet(act, th).title("Generate Code", className + " (" + lang.name + ")");
		View root = M3Ui.inflate(act, R.layout.sheet_code_generator_m3, null, false);

		TextView classLbl = root.findViewById(R.id.codegen_class_label);
		classLbl.setTextColor(th.muted);
		classLbl.setText(fields.size() + " field(s) detected in " + className);

		MaterialCardView fieldsCard = root.findViewById(R.id.codegen_fields_card);
		M3Ui.styleCard(act, fieldsCard, th, 14, false);
		MaterialCardView prevCard = root.findViewById(R.id.codegen_preview_card);
		M3Ui.styleElevatedCard(act, prevCard, th, 14);

		final LinearLayout fieldsList = root.findViewById(R.id.codegen_fields_list);
		final TextView previewTv = root.findViewById(R.id.codegen_preview);
		previewTv.setTextColor(th.fg);
		MaterialButton insertBtn = root.findViewById(R.id.codegen_insert_btn);
		M3Ui.styleFilledButton(insertBtn, th);

		final String[] modes = {"Constructor", "Getters/Setters", "equals/hashCode", "toString", "@Override"};
		final int[] activeMode = {fields.isEmpty() ? 4 : 0};
		final int[] overrideIdx = {0};
		final TextView[] modeChips = new TextView[modes.length];
		final ArrayList<CheckBox> checks = new ArrayList<CheckBox>();

		final Runnable[] refreshPreview = new Runnable[1];
		refreshPreview[0] = () -> {
			List<CodeGenerator.FieldInfo> sel = new ArrayList<CodeGenerator.FieldInfo>();
			for (int i = 0; i < checks.size() && i < fields.size(); i++) {
				if (checks.get(i).isChecked()) sel.add(fields.get(i));
			}
			fieldsList.removeAllViews();
			if (activeMode[0] == 4) {
				for (int i = 0; i < CodeGenerator.OVERRIDES.length; i++) {
					final int oi = i;
					CodeGenerator.OverrideTemplate ot = CodeGenerator.OVERRIDES[i];
					TextView item = M3Ui.makePillChip(act, th, ot.title, overrideIdx[0] == i, v -> {
						overrideIdx[0] = oi;
						refreshPreview[0].run();
					});
					item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
					LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
					lp.bottomMargin = M3Ui.dp(act, 4);
					fieldsList.addView(item, lp);
				}
			} else if (fields.isEmpty()) {
				TextView empty = new TextView(act);
				empty.setText("No class fields detected at class scope — try @Override or add fields first.");
				empty.setTextColor(th.muted);
				empty.setTextSize(12);
				fieldsList.addView(empty);
			} else {
				for (CheckBox cb : checks) {
					fieldsList.addView(cb);
				}
			}

			String code;
			switch (activeMode[0]) {
				case 0: code = CodeGenerator.generateConstructor(className, sel, lang); break;
				case 1: code = CodeGenerator.generateGettersAndSetters(sel, lang, true); break;
				case 2: code = CodeGenerator.generateEqualsAndHashCode(className, sel, lang); break;
				case 3: code = CodeGenerator.generateToString(className, sel, lang); break;
				default: {
					CodeGenerator.OverrideTemplate ot = CodeGenerator.OVERRIDES[overrideIdx[0]];
					code = (lang == Lang.KOTLIN) ? ot.kotlinCode : ot.javaCode;
					break;
				}
			}
			previewTv.setText(code.isEmpty() ? "// Select one or more fields above" : code);
			insertBtn.setEnabled(!code.isEmpty());
		};

		for (CodeGenerator.FieldInfo f : fields) {
			CheckBox cb = new CheckBox(M3Ui.themedContext(act));
			cb.setChecked(true);
			cb.setText(f.name + " : " + f.type);
			cb.setTextColor(th.fg);
			cb.setMinHeight(M3Ui.dp(act, 48));
			cb.setOnCheckedChangeListener((buttonView, isChecked) -> refreshPreview[0].run());
			checks.add(cb);
		}

		LinearLayout modeRow = root.findViewById(R.id.codegen_mode_chips);
		for (int i = 0; i < modes.length; i++) {
			final int idx = i;
			TextView c = M3Ui.makePillChip(act, th, modes[i], activeMode[0] == i, v -> {
				activeMode[0] = idx;
				for (int j = 0; j < modeChips.length; j++) {
					M3Ui.stylePillChip(act, modeChips[j], th, j == idx);
				}
				refreshPreview[0].run();
			});
			modeChips[i] = c;
			LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
			lp.rightMargin = M3Ui.dp(act, 6);
			modeRow.addView(c, lp);
		}

		insertBtn.setOnClickListener(v -> {
			String snippet = previewTv.getText().toString();
			if (snippet.trim().isEmpty() || snippet.startsWith("// Select")) return;
			sheet.dismiss();
			host.insertCode("\n" + snippet + "\n", "Generated " + modes[activeMode[0]]);
		});

		refreshPreview[0].run();
		sheet.add(root, 4).done("Close").show();
	}
}
