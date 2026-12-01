package com.metrosuite.metrogram;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;
import com.metrosuite.theme.MetroThemePickerView;

public class MetroGramSettingsActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        rebuild();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void rebuild() {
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
        root.setPadding(dp(20), dp(16), dp(20), dp(32));
        scroll.addView(root);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView k = makeText("METROGRAM", 13, accent);
        k.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(k);
        TextView done = makeText("done", 16, fgSub);
        done.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        top.addView(done);
        root.addView(top);

        TextView title = makeText("settings", 34, fg);
        title.setPadding(0, dp(2), 0, dp(16));
        root.addView(title);

        final boolean keepAlive = MetroGramPrefs.isKeepAliveEnabled(this);
        TextView kaBtn = makeBtn("Background Keep-Alive (No Google Play Services): " + (keepAlive ? "ON" : "OFF"),
                keepAlive ? accent : surface, keepAlive ? onAccent : fg);
        kaBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                MetroGramPrefs.setKeepAliveEnabled(MetroGramSettingsActivity.this, !keepAlive);
                startService(new Intent(MetroGramSettingsActivity.this, MetroGramService.class));
                rebuild();
            }
        });
        root.addView(kaBtn);

        final boolean hubSync = MetroGramPrefs.isHubSyncEnabled(this);
        TextView hubBtn = makeBtn("Metro Launcher Message Hub Inline Reply: " + (hubSync ? "ON" : "OFF"),
                hubSync ? accent : surface, hubSync ? onAccent : fg);
        hubBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                MetroGramPrefs.setHubSyncEnabled(MetroGramSettingsActivity.this, !hubSync);
                rebuild();
            }
        });
        root.addView(hubBtn);

        TextView apiBtn = makeBtn("Telegram API ID / Hash (Current: "
                + (MetroGramPrefs.hasApiCredentials(this) ? String.valueOf(MetroGramPrefs.getApiId(this)) : "Not Set") + ")",
                surface, fg);
        apiBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showApiDialog(); }
        });
        root.addView(apiBtn);

        TextView logoutBtn = makeBtn("Log Out of Telegram", 0xFFA20025, 0xFFFFFFFF);
        logoutBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(MetroGramSettingsActivity.this)
                        .setTitle("Log Out")
                        .setMessage("Sign out of this Telegram session on MetroGram?")
                        .setPositiveButton("Log Out", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                TdBridge.getInstance(MetroGramSettingsActivity.this).logOut();
                                finish();
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }
        });
        root.addView(logoutBtn);

        TextView themeHdr = makeText("colour scheme", 24, fg);
        themeHdr.setPadding(0, dp(18), 0, dp(10));
        root.addView(themeHdr);

        root.addView(new MetroThemePickerView(this, new MetroThemePickerView.OnThemeChangedListener() {
            @Override
            public void onThemeChanged(String accentKey, boolean darkTheme) {
                sendBroadcast(new Intent(MetroGramThemeReceiver.ACTION_GRAM_REFRESH));
                rebuild();
            }
        }));

        final boolean sync = MetroTheme.isSyncEnabled(this);
        TextView syncBtn = makeBtn("Sync theme with MetroSuite: " + (sync ? "ON" : "OFF"),
                sync ? accent : surface, sync ? onAccent : fg);
        syncBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                MetroTheme.setSyncEnabled(MetroGramSettingsActivity.this, !sync);
                rebuild();
            }
        });
        root.addView(syncBtn);

        TextView info = makeText("Engine: TDLib 1.8.71 (MTProto 2.0 + statically linked OpenSSL) — Android 4.2.2 API 17", 12, fgSub);
        info.setPadding(0, dp(14), 0, 0);
        root.addView(info);

        setContentView(scroll);
    }

    private void showApiDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(12), dp(18), dp(8));

        final EditText idEt = new EditText(this);
        idEt.setHint("api_id (numbers from my.telegram.org)");
        idEt.setInputType(InputType.TYPE_CLASS_NUMBER);
        if (MetroGramPrefs.getApiId(this) > 0) idEt.setText(String.valueOf(MetroGramPrefs.getApiId(this)));
        box.addView(idEt);

        final EditText hashEt = new EditText(this);
        hashEt.setHint("api_hash (32-char hex from my.telegram.org)");
        hashEt.setSingleLine(true);
        hashEt.setText(MetroGramPrefs.getApiHash(this));
        box.addView(hashEt);

        new AlertDialog.Builder(this)
                .setTitle("Telegram API Credentials")
                .setView(box)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            int id = Integer.parseInt(idEt.getText().toString().trim());
                            String hash = hashEt.getText().toString().trim();
                            if (id > 0 && hash.length() >= 16) {
                                MetroGramPrefs.saveApiCredentials(MetroGramSettingsActivity.this, id, hash);
                                TdBridge.getInstance(MetroGramSettingsActivity.this).submitTdlibParametersIfReady();
                                Toast.makeText(MetroGramSettingsActivity.this, "Saved API credentials", Toast.LENGTH_SHORT).show();
                                rebuild();
                            }
                        } catch (Throwable t) {
                            Toast.makeText(MetroGramSettingsActivity.this, "Invalid api_id / api_hash", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private TextView makeBtn(String s, int bg, int fg) {
        TextView tv = makeText(s, 15, fg);
        tv.setBackgroundColor(bg);
        tv.setPadding(dp(14), dp(13), dp(14), dp(13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        tv.setLayoutParams(lp);
        return tv;
    }

    private TextView makeText(String s, int sp, int col) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(col);
        tv.setTypeface(MetroFonts.light(this));
        return tv;
    }
}
