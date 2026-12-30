package com.pockide.environment;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Hardware Keyboard Shortcut Overlay & Quick Actions Sheet.
 * Lets tablet/Chromebook/Bluetooth-keyboard users discover every shortcut and trigger them in one tap.
 */
final class ShortcutHelpUi {
	interface Host {
		void runCommand(String action);
	}

	static final String[][][] GROUPS = {
			{
					{"Navigation & Files"},
					{"Go to file", "Ctrl + P", "omnibar_files"},
					{"Command palette", "Ctrl + Shift + P", "omnibar_cmd"},
					{"Toggle File Explorer", "Ctrl + B", "explorer"},
					{"Go to line", "Ctrl + G", "goto"},
					{"Jump to definition", "Alt + Enter", "jumpdef"},
					{"Find all references", "Shift + F12", "refs"}
			},
			{
					{"Editing & Search"},
					{"Find in file / Inline Search", "Ctrl + F", "find_inline"},
					{"Find & Replace in project", "Ctrl + Shift + F", "find_project"},
					{"Save all files", "Ctrl + S", "save"},
					{"Toggle line comment", "Ctrl + /", "comment"},
					{"Duplicate line", "Ctrl + D", "dup"},
					{"Code cleanup (unused imports)", "Alt + O", "cleanup"}
			},
			{
					{"Build, Run & AI"},
					{"Run / Build APK / Console", "Ctrl + Enter", "run"},
					{"Close active tab", "Ctrl + W", "closetab"},
					{"AI Coding Agent", "Ctrl + K", "ai"},
					{"AI Studio & Regex helper", "Ctrl + I", "aiactions"},
					{"Settings", "Ctrl + ,", "settings"}
			}
	};

	private ShortcutHelpUi() {}

	static void show(final Activity act, final VTheme th, final Host host) {
		final Sheet sh = new Sheet(act, th).title("Keyboard Shortcuts & Quick Actions", "Tap any row to run the action immediately");

		for (String[][] grp : GROUPS) {
			TextView hdr = new TextView(act);
			hdr.setText(grp[0][0]);
			hdr.setTextSize(12);
			hdr.setTypeface(Typeface.DEFAULT_BOLD);
			hdr.setTextColor(th.accent);
			hdr.setPadding(dp(act, 2), dp(act, 6), 0, dp(act, 4));
			sh.add(hdr, 2);

			LinearLayout card = new LinearLayout(act);
			card.setOrientation(LinearLayout.VERTICAL);
			card.setPadding(dp(act, 10), dp(act, 6), dp(act, 10), dp(act, 6));
			card.setBackground(boxBg(act, th.surface, dp(act, 14), th.border));

			for (int i = 1; i < grp.length; i++) {
				final String[] item = grp[i];
				LinearLayout row = new LinearLayout(act);
				row.setGravity(Gravity.CENTER_VERTICAL);
				row.setMinimumHeight(dp(act, 44));
				row.setPadding(dp(act, 6), dp(act, 6), dp(act, 6), dp(act, 6));

				TextView name = new TextView(act);
				name.setText(item[0]);
				name.setTextColor(th.fg);
				name.setTextSize(13);
				row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));

				TextView keys = new TextView(act);
				keys.setText(item[1]);
				keys.setTextColor(th.accent);
				keys.setTextSize(11);
				keys.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
				keys.setPadding(dp(act, 8), dp(act, 4), dp(act, 8), dp(act, 4));
				keys.setBackground(boxBg(act, (th.accent & 0x00FFFFFF) | 0x20000000, dp(act, 8), 0));
				row.addView(keys);

				row.setOnClickListener(v -> {
					sh.dismiss();
					if (host != null) host.runCommand(item[2]);
				});
				card.addView(row);
			}
			sh.add(card, 8);
		}
		sh.done("Close").show();
	}

	private static GradientDrawable boxBg(Activity act, int fill, int radPx, int stroke) {
		GradientDrawable g = new GradientDrawable();
		g.setColor(fill);
		g.setCornerRadius(radPx);
		if (stroke != 0) g.setStroke(Math.max(1, dp(act, 1)), stroke);
		return g;
	}

	private static int dp(Activity act, int v) {
		return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f);
	}
}
