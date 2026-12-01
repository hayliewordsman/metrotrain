package com.metrosuite.maps;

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
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;
import com.metrosuite.theme.MetroThemePickerView;

public class MapsSettingsActivity extends Activity {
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
        TextView k = makeText("METRO MAPS", 13, accent);
        k.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(k);
        TextView done = makeText("done", 16, fgSub);
        done.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        top.addView(done);
        root.addView(top);

        TextView title = makeText("maps settings", 34, fg);
        title.setPadding(0, dp(2), 0, dp(16));
        root.addView(title);

        final boolean offline = TileCacheManager.isOfflineOnly(this);
        TextView offBtn = makeButton("Offline-Only Mode (use cached tiles only): " + (offline ? "ON" : "OFF"),
                offline ? accent : surface, offline ? onAccent : fg);
        offBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                TileCacheManager.setOfflineOnly(MapsSettingsActivity.this, !offline);
                sendBroadcast(new Intent(MapsThemeReceiver.ACTION_MAPS_REFRESH));
                rebuild();
            }
        });
        root.addView(offBtn);

        final String style = TileCacheManager.getTileStyle(this);
        String styleLabel = TileCacheManager.STYLE_OSM.equals(style) ? "OpenStreetMap Standard"
                : (TileCacheManager.STYLE_CARTO_DARK.equals(style) ? "Metro Dark (Carto)" : "Auto (Matches Metro Theme)");
        TextView styleBtn = makeButton("Map Style: " + styleLabel, surface, fg);
        styleBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String next = TileCacheManager.STYLE_AUTO.equals(style) ? TileCacheManager.STYLE_OSM
                        : (TileCacheManager.STYLE_OSM.equals(style) ? TileCacheManager.STYLE_CARTO_DARK
                        : TileCacheManager.STYLE_AUTO);
                TileCacheManager.setTileStyle(MapsSettingsActivity.this, next);
                sendBroadcast(new Intent(MapsThemeReceiver.ACTION_MAPS_REFRESH));
                rebuild();
            }
        });
        root.addView(styleBtn);

        final boolean metric = TileCacheManager.isMetric(this);
        TextView unitBtn = makeButton("Navigation Units: " + (metric ? "Metric (km / m)" : "Imperial (mi / ft)"),
                surface, fg);
        unitBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                TileCacheManager.setMetric(MapsSettingsActivity.this, !metric);
                sendBroadcast(new Intent(MapsThemeReceiver.ACTION_MAPS_REFRESH));
                rebuild();
            }
        });
        root.addView(unitBtn);

        long bytes = TileCacheManager.computeCacheSizeBytes(this);
        TextView cacheBtn = makeButton("Clear Offline Tile Cache (" + TileCacheManager.formatSize(bytes) + ")",
                surface, fg);
        cacheBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                TileCacheManager.clearCache(MapsSettingsActivity.this);
                Toast.makeText(MapsSettingsActivity.this, "Offline tile cache cleared", Toast.LENGTH_SHORT).show();
                sendBroadcast(new Intent(MapsThemeReceiver.ACTION_MAPS_REFRESH));
                rebuild();
            }
        });
        root.addView(cacheBtn);

        TextView themeHdr = makeText("colour scheme", 24, fg);
        themeHdr.setPadding(0, dp(20), 0, dp(10));
        root.addView(themeHdr);

        root.addView(new MetroThemePickerView(this, new MetroThemePickerView.OnThemeChangedListener() {
            @Override
            public void onThemeChanged(String accentKey, boolean darkTheme) {
                sendBroadcast(new Intent(MapsThemeReceiver.ACTION_MAPS_REFRESH));
                rebuild();
            }
        }));

        final boolean sync = MetroTheme.isSyncEnabled(this);
        TextView syncBtn = makeButton("Sync theme with MetroSuite: " + (sync ? "ON" : "OFF"),
                sync ? accent : surface, sync ? onAccent : fg);
        syncBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                MetroTheme.setSyncEnabled(MapsSettingsActivity.this, !sync);
                rebuild();
            }
        });
        root.addView(syncBtn);

        TextView attr = makeText("Map data © OpenStreetMap contributors (ODbL). Routing via OSRM. Search via Nominatim.", 12, fgSub);
        attr.setPadding(0, dp(18), 0, 0);
        root.addView(attr);

        setContentView(scroll);
    }

    private TextView makeButton(String text, int bg, int fg) {
        TextView tv = makeText(text, 15, fg);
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
