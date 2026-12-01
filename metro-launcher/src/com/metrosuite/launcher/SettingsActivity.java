package com.metrosuite.launcher;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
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

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.List;

/**
 * Metro Launcher Settings:
 * - 20 WP8 accent colour schemes + Dark/Light background + cross-app theme sync
 * - Windows 8 Landscape desktop wallpaper mode & custom photo picker
 * - Android 4.2.2 Message Hub Accessibility Notification Service setup
 * - Reset pinned Start tiles & Desktop shortcuts
 */
public class SettingsActivity extends Activity {

    private static final int REQ_PICK_WALLPAPER = 401;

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
        root.setPadding(dp(20), dp(16), dp(20), dp(32));
        scroll.addView(root);

        // Header
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView k = makeText("METRO LAUNCHER", 13, accent);
        k.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(k);
        TextView done = makeText("done", 16, fgSub);
        done.setPadding(dp(12), dp(4), dp(4), dp(4));
        done.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        top.addView(done);
        root.addView(top);

        TextView title = makeText("theme + settings", 34, fg);
        title.setPadding(0, dp(2), 0, dp(16));
        root.addView(title);

        // Shared 20-colour WP8 Metro theme picker
        MetroThemePickerView picker = new MetroThemePickerView(this, new MetroThemePickerView.OnThemeChangedListener() {
            @Override
            public void onThemeChanged(String accentKey, boolean darkTheme) {
                sendBroadcast(new Intent(LauncherThemeReceiver.ACTION_LOCAL_REFRESH));
                rebuildUi();
            }
        });
        root.addView(picker);

        // Sync across MetroSuite apps toggle
        final boolean sync = MetroTheme.isSyncEnabled(this);
        TextView syncBtn = makeRowButton(
                "Sync colour scheme with Metro Keyboard & Lock Screen: " + (sync ? "ON" : "OFF"),
                sync ? accent : surface,
                sync ? onAccent : fg);
        syncBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MetroTheme.setSyncEnabled(SettingsActivity.this, !sync);
                rebuildUi();
            }
        });
        root.addView(syncBtn);

        // Landscape Windows 8 Desktop Wallpaper
        TextView wpHeader = makeText("LANDSCAPE DESKTOP WALLPAPER", 13, fgSub);
        wpHeader.setPadding(0, dp(20), 0, dp(8));
        root.addView(wpHeader);

        String mode = TileModel.getWallpaperMode(this);
        LinearLayout wpRow = new LinearLayout(this);
        wpRow.setOrientation(LinearLayout.HORIZONTAL);
        wpRow.addView(makeModeChip("metro", TileModel.WALLPAPER_METRO_GEO, mode, accent, onAccent, surface, fg));
        wpRow.addView(makeGap(8));
        wpRow.addView(makeModeChip("solid", TileModel.WALLPAPER_SOLID, mode, accent, onAccent, surface, fg));
        wpRow.addView(makeGap(8));
        wpRow.addView(makeModeChip("photo", TileModel.WALLPAPER_PHOTO, mode, accent, onAccent, surface, fg));
        root.addView(wpRow);

        TextView pickPhoto = makeRowButton("Choose Desktop Wallpaper Photo from Gallery", surface, fg);
        pickPhoto.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
                try {
                    startActivityForResult(i, REQ_PICK_WALLPAPER);
                } catch (Throwable t) {
                    Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                    fallback.setType("image/*");
                    startActivityForResult(fallback, REQ_PICK_WALLPAPER);
                }
            }
        });
        root.addView(pickPhoto);

        // Message Hub Accessibility Service
        TextView mhHeader = makeText("MESSAGE HUB (ANDROID 4.2.2)", 13, fgSub);
        mhHeader.setPadding(0, dp(20), 0, dp(8));
        root.addView(mhHeader);

        boolean enabled = MetroNotificationService.isServiceEnabled(this);
        TextView notifBtn = makeRowButton(
                "Notification Capture Service: " + (enabled ? "ENABLED" : "TAP TO ENABLE"),
                enabled ? surface : accent,
                enabled ? fg : onAccent);
        notifBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                } catch (Throwable ignored) {}
            }
        });
        root.addView(notifBtn);

        // Layout actions
        TextView actHeader = makeText("LAUNCHER ACTIONS", 13, fgSub);
        actHeader.setPadding(0, dp(20), 0, dp(8));
        root.addView(actHeader);

        TextView resetTiles = makeRowButton("Reset Start Screen Tiles to Default", surface, fg);
        resetTiles.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<AppInfo> apps = AppInfo.loadInstalledApps(SettingsActivity.this);
                TileModel.resetStartTiles(SettingsActivity.this, apps);
                sendBroadcast(new Intent(LauncherThemeReceiver.ACTION_LOCAL_REFRESH));
                Toast.makeText(SettingsActivity.this, "Start tiles reset", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(resetTiles);

        final boolean xhalo = TileModel.isFloatingWindowMode(this);
        TextView floatBtn = makeRowButton(
                "Landscape Desktop Floating Windows (Xposed/XHalo): " + (xhalo ? "ON" : "OFF"),
                xhalo ? accent : surface,
                xhalo ? onAccent : fg);
        floatBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                TileModel.setFloatingWindowMode(SettingsActivity.this, !xhalo);
                rebuildUi();
            }
        });
        root.addView(floatBtn);

        TextView sysSettings = makeRowButton("Open Android System Settings", surface, fg);
        sysSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                } catch (Throwable ignored) {}
            }
        });
        root.addView(sysSettings);

        setContentView(scroll);
    }

    private View makeModeChip(String label, final String key, String activeKey,
            int accent, int onAccent, int surface, int fg) {
        boolean sel = key.equals(activeKey);
        TextView tv = makeText(label, 16, sel ? onAccent : fg);
        tv.setBackgroundColor(sel ? accent : surface);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(12), dp(11), dp(12), dp(11));
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                TileModel.setWallpaperMode(SettingsActivity.this, key);
                sendBroadcast(new Intent(LauncherThemeReceiver.ACTION_LOCAL_REFRESH));
                rebuildUi();
            }
        });
        return tv;
    }

    private View makeGap(int dpSize) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(dpSize), 1));
        return v;
    }

    private TextView makeRowButton(String label, int bg, int fg) {
        TextView tv = makeText(label, 16, fg);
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

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_WALLPAPER && resultCode == RESULT_OK && data != null && data.getData() != null) {
            String copied = copyUriToInternal(data.getData(), "desktop_wallpaper.jpg");
            if (copied != null) {
                TileModel.setWallpaperPath(this, copied);
                TileModel.setWallpaperMode(this, TileModel.WALLPAPER_PHOTO);
                sendBroadcast(new Intent(LauncherThemeReceiver.ACTION_LOCAL_REFRESH));
                Toast.makeText(this, "Desktop wallpaper updated", Toast.LENGTH_SHORT).show();
                rebuildUi();
            } else {
                Toast.makeText(this, "Could not load selected photo", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private String copyUriToInternal(Uri uri, String filename) {
        InputStream in = null;
        FileOutputStream out = null;
        try {
            in = getContentResolver().openInputStream(uri);
            if (in == null) {
                Cursor c = getContentResolver().query(uri, new String[] { MediaStore.Images.Media.DATA }, null, null, null);
                if (c != null && c.moveToFirst()) {
                    String path = c.getString(0);
                    c.close();
                    return path;
                }
                if (c != null) c.close();
                return null;
            }
            File dest = new File(getFilesDir(), filename);
            out = new FileOutputStream(dest);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.flush();
            return dest.getAbsolutePath();
        } catch (Throwable e) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
            try { if (out != null) out.close(); } catch (Throwable ignored) {}
        }
    }
}
