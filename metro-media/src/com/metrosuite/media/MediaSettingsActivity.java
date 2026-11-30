package com.metrosuite.media;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;
import com.metrosuite.theme.MetroThemePickerView;

public class MediaSettingsActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        rebuild();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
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
        TextView k = makeText("METRO MUSIC & VIDEO", 13, accent);
        k.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(k);
        TextView done = makeText("done", 16, fgSub);
        done.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        top.addView(done);
        root.addView(top);

        TextView title = makeText("colour scheme", 34, fg);
        title.setPadding(0, dp(2), 0, dp(16));
        root.addView(title);

        root.addView(new MetroThemePickerView(this, new MetroThemePickerView.OnThemeChangedListener() {
            @Override
            public void onThemeChanged(String accentKey, boolean darkTheme) {
                sendBroadcast(new Intent(MediaThemeReceiver.ACTION_MEDIA_REFRESH));
                rebuild();
            }
        }));

        final boolean sync = MetroTheme.isSyncEnabled(this);
        TextView syncBtn = makeText("Sync theme with MetroSuite: " + (sync ? "ON" : "OFF"),
                16, sync ? onAccent : fg);
        syncBtn.setBackgroundColor(sync ? accent : surface);
        syncBtn.setPadding(dp(14), dp(13), dp(14), dp(13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        syncBtn.setLayoutParams(lp);
        syncBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MetroTheme.setSyncEnabled(MediaSettingsActivity.this, !sync);
                rebuild();
            }
        });
        root.addView(syncBtn);

        TextView ffInfo = makeText(
                "Engine: " + (FfmpegBridge.isAvailable() ? FfmpegBridge.nativeVersion() : "Hardware MediaPlayer"),
                13, fgSub);
        ffInfo.setPadding(0, dp(16), 0, 0);
        root.addView(ffInfo);

        setContentView(scroll);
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
