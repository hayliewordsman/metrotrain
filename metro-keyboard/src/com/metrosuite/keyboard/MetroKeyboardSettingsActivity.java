package com.metrosuite.keyboard;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.android.inputmethod.latin.SettingsActivity;
import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;
import com.metrosuite.theme.MetroThemePickerView;

/**
 * Metro Keyboard Settings & Theme Configuration Activity:
 * - Enables and selects Metro Keyboard on Android 4.2.2
 * - All 20 WP8 accent colour schemes + Dark/Light theme (matching MetroLauncher & MetroLockScreen)
 * - Live test input box to try the Metro Keyboard right away
 * - Link to full AOSP 4.2.2 LatinIME preferences (languages, dictionaries, gesture typing, sound/vibrate)
 */
public class MetroKeyboardSettingsActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        rebuildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        rebuildUi();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void rebuildUi() {
        int bg = MetroTheme.getBackgroundColor(this);
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(16), dp(20), dp(36));
        scroll.addView(root);

        root.addView(makeText("METRO KEYBOARD (AOSP 4.2.2 FORK)", 13, accent));
        TextView title = makeText("theme + setup", 34, fg);
        title.setPadding(0, dp(2), 0, dp(14));
        root.addView(title);

        // Quick Setup Buttons
        LinearLayout setupRow = new LinearLayout(this);
        setupRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = dp(12);
        setupRow.setLayoutParams(slp);

        TextView enableBtn = makeFlatBtn("1. enable keyboard", accent, onAccent);
        enableBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        enableBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
                } catch (Throwable ignored) {}
            }
        });
        setupRow.addView(enableBtn);

        View gap = new View(this);
        gap.setLayoutParams(new LinearLayout.LayoutParams(dp(10), 1));
        setupRow.addView(gap);

        TextView chooseBtn = makeFlatBtn("2. select input", surface, fg);
        chooseBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        chooseBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showInputMethodPicker();
            }
        });
        setupRow.addView(chooseBtn);
        root.addView(setupRow);

        // Live Test Box
        TextView testLbl = makeText("TEST METRO KEYBOARD", 12, fgSub);
        testLbl.setPadding(0, dp(4), 0, dp(6));
        root.addView(testLbl);

        EditText testBox = new EditText(this);
        testBox.setHint("Tap here to type with Metro Keyboard (Zanfardino Sans Light)...");
        testBox.setTextColor(fg);
        testBox.setHintTextColor(fgSub);
        testBox.setTypeface(MetroFonts.light(this));
        testBox.setBackgroundColor(surface);
        testBox.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.bottomMargin = dp(18);
        testBox.setLayoutParams(tlp);
        root.addView(testBox);

        // Shared 20-colour WP8 Accent + Dark/Light Theme Picker
        MetroThemePickerView picker = new MetroThemePickerView(this, new MetroThemePickerView.OnThemeChangedListener() {
            @Override
            public void onThemeChanged(String accentKey, boolean darkTheme) {
                sendBroadcast(new Intent(KeyboardThemeReceiver.ACTION_KEYBOARD_THEME_REFRESH));
                rebuildUi();
            }
        });
        root.addView(picker);

        // Sync Toggle
        final boolean sync = MetroTheme.isSyncEnabled(this);
        TextView syncBtn = makeRowBtn(
                "Sync colour scheme with Metro Launcher & Lock Screen: " + (sync ? "ON" : "OFF"),
                sync ? accent : surface,
                sync ? onAccent : fg);
        syncBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MetroTheme.setSyncEnabled(MetroKeyboardSettingsActivity.this, !sync);
                rebuildUi();
            }
        });
        root.addView(syncBtn);

        // Full AOSP 4.2.2 LatinIME Settings
        TextView aospBtn = makeRowBtn("AOSP Keyboard Preferences (Languages, Autocorrect, Sound)", surface, fg);
        aospBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MetroKeyboardSettingsActivity.this, SettingsActivity.class));
            }
        });
        root.addView(aospBtn);

        setContentView(scroll);
    }

    private TextView makeFlatBtn(String text, int bg, int fg) {
        TextView tv = makeText(text, 16, fg);
        tv.setBackgroundColor(bg);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(12), dp(12), dp(12), dp(12));
        return tv;
    }

    private TextView makeRowBtn(String text, int bg, int fg) {
        TextView tv = makeText(text, 16, fg);
        tv.setBackgroundColor(bg);
        tv.setPadding(dp(14), dp(13), dp(14), dp(13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        tv.setLayoutParams(lp);
        return tv;
    }

    private TextView makeText(String text, int sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(MetroFonts.light(this));
        return tv;
    }
}
