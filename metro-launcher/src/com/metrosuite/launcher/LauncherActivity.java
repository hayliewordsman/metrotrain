package com.metrosuite.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Metro Launcher for Android 4.2.2 (API 17) Tablets:
 * - Portrait mode: Windows Phone 8 Start Screen (4-col Live Tiles) + swipeable WP8 App List & A-Z Jump Grid
 * - Landscape mode: Windows 8 Desktop (wallpaper, desktop shortcuts, taskbar, tray, Charms bar, Windows 8 Start overlay)
 * Uses Zanfardino Sans Light and shares the 20 WP8 accent colour schemes + Dark/Light themes.
 */
public class LauncherActivity extends Activity {

    private List<AppInfo> installedApps = new ArrayList<AppInfo>();
    private Map<String, AppInfo> appMap = new HashMap<String, AppInfo>();
    private List<TileModel.Tile> startTiles = new ArrayList<TileModel.Tile>();
    private List<TileModel.Tile> desktopShortcuts = new ArrayList<TileModel.Tile>();
    private List<TileModel.Tile> taskbarPins = new ArrayList<TileModel.Tile>();
    private final List<MetroTileView> activeLiveTileViews = new ArrayList<MetroTileView>();

    private int batteryPercent = -1;
    private boolean wifiConnected = false;

    // Portrait state
    private HorizontalScrollView wp8Pager;
    private boolean onAppListPage = false;
    private FrameLayout jumpGridOverlay;
    private ScrollView appListScroll;
    private final Map<Character, View> sectionHeaderViews = new HashMap<Character, View>();
    private String appSearchQuery = "";
    private LinearLayout appListContainer;

    // Landscape state
    private boolean win8StartOpen = false;
    private boolean win8AllAppsMode = false;
    private boolean charmsOpen = false;
    private FrameLayout win8StartOverlay;
    private LinearLayout charmsOverlay;
    private TextView trayClockTv;
    private TextView trayDateTv;
    private TextView trayStatusTv;
    private TextView taskbarMsgBadge;
    private MetroWallpaperView wallpaperView;

    private final SimpleDateFormat trayTimeFmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat trayDateFmt = new SimpleDateFormat("MM/dd/yyyy", Locale.getDefault());

    private final BroadcastReceiver systemReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
                int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (level >= 0 && scale > 0) {
                    batteryPercent = Math.round(level * 100f / scale);
                }
                refreshLiveWidgets();
            } else if (Intent.ACTION_TIME_TICK.equals(action)
                    || Intent.ACTION_TIME_CHANGED.equals(action)
                    || Intent.ACTION_DATE_CHANGED.equals(action)
                    || NotificationStore.ACTION_NOTIFICATIONS_UPDATED.equals(action)) {
                refreshLiveWidgets();
            } else if (LauncherThemeReceiver.ACTION_LOCAL_REFRESH.equals(action)) {
                reloadDataAndRebuild();
            } else if (Intent.ACTION_PACKAGE_ADDED.equals(action)
                    || Intent.ACTION_PACKAGE_REMOVED.equals(action)
                    || Intent.ACTION_PACKAGE_REPLACED.equals(action)) {
                reloadDataAndRebuild();
            }
        }
    };

    private boolean receiversRegistered = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        reloadData();
        buildForCurrentOrientation();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerReceivers();
        // Always re-query PackageManager on resume so newly installed/removed apps appear immediately
        reloadData();
        buildForCurrentOrientation();
        refreshLiveWidgets();
    }

    @Override
    protected void onPause() {
        super.onPause();
        unregisterReceivers();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        buildForCurrentOrientation();
        refreshLiveWidgets();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Pressing Home returns cleanly to Start (portrait) or Desktop (landscape)
        if (isLandscape()) {
            win8StartOpen = false;
            win8AllAppsMode = false;
            charmsOpen = false;
            updateLandscapeOverlays();
        } else {
            if (jumpGridOverlay != null) jumpGridOverlay.setVisibility(View.GONE);
            scrollWp8ToPage(0);
        }
    }

    @Override
    public void onBackPressed() {
        if (isLandscape()) {
            if (charmsOpen) {
                charmsOpen = false;
                updateLandscapeOverlays();
                return;
            }
            if (win8StartOpen) {
                if (win8AllAppsMode) {
                    win8AllAppsMode = false;
                    rebuildWin8StartOverlayContent();
                } else {
                    win8StartOpen = false;
                    updateLandscapeOverlays();
                }
                return;
            }
            return; // Launcher stays on Desktop
        } else {
            if (jumpGridOverlay != null && jumpGridOverlay.getVisibility() == View.VISIBLE) {
                jumpGridOverlay.setVisibility(View.GONE);
                return;
            }
            if (onAppListPage) {
                scrollWp8ToPage(0);
                return;
            }
        }
    }

    private void registerReceivers() {
        if (receiversRegistered) return;
        IntentFilter sysFilter = new IntentFilter();
        sysFilter.addAction(Intent.ACTION_TIME_TICK);
        sysFilter.addAction(Intent.ACTION_TIME_CHANGED);
        sysFilter.addAction(Intent.ACTION_DATE_CHANGED);
        sysFilter.addAction(Intent.ACTION_BATTERY_CHANGED);
        sysFilter.addAction(NotificationStore.ACTION_NOTIFICATIONS_UPDATED);
        sysFilter.addAction(LauncherThemeReceiver.ACTION_LOCAL_REFRESH);
        registerReceiver(systemReceiver, sysFilter);

        IntentFilter pkgFilter = new IntentFilter();
        pkgFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_REPLACED);
        pkgFilter.addDataScheme("package");
        registerReceiver(systemReceiver, pkgFilter);

        receiversRegistered = true;
    }

    private void unregisterReceivers() {
        if (!receiversRegistered) return;
        try {
            unregisterReceiver(systemReceiver);
        } catch (Throwable ignored) {}
        receiversRegistered = false;
    }

    private void reloadData() {
        installedApps = AppInfo.loadInstalledApps(this);
        appMap = AppInfo.indexByComponent(installedApps);
        startTiles = TileModel.loadStartTiles(this, installedApps);
        desktopShortcuts = TileModel.loadDesktopShortcuts(this, installedApps);
        taskbarPins = TileModel.loadTaskbarPins(this, installedApps);
    }

    private void reloadDataAndRebuild() {
        reloadData();
        buildForCurrentOrientation();
        refreshLiveWidgets();
    }

    private boolean isLandscape() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
                || dm.widthPixels > dm.heightPixels;
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void buildForCurrentOrientation() {
        activeLiveTileViews.clear();
        if (isLandscape()) {
            buildLandscapeWindows8Desktop();
        } else {
            buildPortraitWindowsPhone8();
        }
    }

    // =========================================================================
    // PORTRAIT MODE: WINDOWS PHONE 8 START SCREEN + APP LIST + A-Z JUMP GRID
    // =========================================================================

    private void buildPortraitWindowsPhone8() {
        final int bg = MetroTheme.getBackgroundColor(this);
        final int fg = MetroTheme.getPrimaryTextColor(this);
        final int fgSub = MetroTheme.getSecondaryTextColor(this);
        final int accent = MetroTheme.getAccentColor(this);
        final DisplayMetrics dm = getResources().getDisplayMetrics();
        final int screenW = dm.widthPixels;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(bg);

        wp8Pager = new HorizontalScrollView(this) {
            private float downX;
            @Override
            public boolean onTouchEvent(MotionEvent ev) {
                if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                    downX = ev.getX();
                } else if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                    boolean handled = super.onTouchEvent(ev);
                    int sx = getScrollX();
                    float dx = ev.getX() - downX;
                    int target;
                    if (Math.abs(dx) > screenW * 0.14f) {
                        target = (dx < 0) ? 1 : 0;
                    } else {
                        target = (sx > screenW / 2) ? 1 : 0;
                    }
                    scrollWp8ToPage(target);
                    return handled;
                }
                return super.onTouchEvent(ev);
            }
        };
        wp8Pager.setHorizontalScrollBarEnabled(false);
        wp8Pager.setFillViewport(true);

        LinearLayout pagesRow = new LinearLayout(this);
        pagesRow.setOrientation(LinearLayout.HORIZONTAL);
        wp8Pager.addView(pagesRow);

        // --- PAGE 0: WP8 START SCREEN ---
        ScrollView startScroll = new ScrollView(this);
        startScroll.setLayoutParams(new LinearLayout.LayoutParams(screenW, ViewGroup.LayoutParams.MATCH_PARENT));
        startScroll.setVerticalScrollBarEnabled(false);

        LinearLayout startBody = new LinearLayout(this);
        startBody.setOrientation(LinearLayout.VERTICAL);
        int sidePad = dp(14);
        startBody.setPadding(sidePad, dp(16), sidePad, dp(28));
        startScroll.addView(startBody);

        // 4-column WP8 Start tile grid
        int gridWidth = screenW - sidePad * 2 - dp(26); // subtle WP8 right gutter peek!
        int gap = dp(8);
        int unit = Math.max(dp(44), (gridWidth - gap * 3) / 4);
        FrameLayout tileCanvas = buildPackedTileGrid(startTiles, 4, unit, gap);
        startBody.addView(tileCanvas);

        // Bottom WP8 circular All Apps arrow button
        LinearLayout bottomRow = new LinearLayout(this);
        bottomRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomRow.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        bottomRow.setPadding(0, dp(18), dp(6), dp(8));

        TextView hint = makeText("all apps", 16, fgSub);
        hint.setPadding(0, 0, dp(10), 0);
        hint.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scrollWp8ToPage(1);
            }
        });
        bottomRow.addView(hint);

        CircularArrowView arrow = new CircularArrowView(this, fg, true);
        arrow.setLayoutParams(new LinearLayout.LayoutParams(dp(42), dp(42)));
        arrow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scrollWp8ToPage(1);
            }
        });
        bottomRow.addView(arrow);
        startBody.addView(bottomRow);

        pagesRow.addView(startScroll);

        // --- PAGE 1: WP8 APP LIST ---
        LinearLayout appListPage = new LinearLayout(this);
        appListPage.setOrientation(LinearLayout.VERTICAL);
        appListPage.setLayoutParams(new LinearLayout.LayoutParams(screenW, ViewGroup.LayoutParams.MATCH_PARENT));
        appListPage.setPadding(dp(16), dp(14), dp(16), dp(12));

        // Top controls: Back arrow + Search input + Settings button
        LinearLayout appTopBar = new LinearLayout(this);
        appTopBar.setOrientation(LinearLayout.HORIZONTAL);
        appTopBar.setGravity(Gravity.CENTER_VERTICAL);
        appTopBar.setPadding(0, 0, 0, dp(12));

        CircularArrowView backArrow = new CircularArrowView(this, fg, false);
        LinearLayout.LayoutParams baLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        baLp.rightMargin = dp(12);
        backArrow.setLayoutParams(baLp);
        backArrow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scrollWp8ToPage(0);
            }
        });
        appTopBar.addView(backArrow);

        final EditText searchBox = new EditText(this);
        searchBox.setHint("search apps");
        searchBox.setText(appSearchQuery);
        searchBox.setSingleLine(true);
        searchBox.setTextColor(fg);
        searchBox.setHintTextColor(fgSub);
        searchBox.setTypeface(MetroFonts.light(this));
        searchBox.setBackgroundColor(MetroTheme.getSurfaceColor(this));
        searchBox.setPadding(dp(12), dp(8), dp(12), dp(8));
        searchBox.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                appSearchQuery = s != null ? s.toString().trim() : "";
                populateWp8AppList();
            }
        });
        appTopBar.addView(searchBox);

        TextView settingsBtn = makeText("theme", 15, accent);
        settingsBtn.setPadding(dp(12), dp(8), dp(4), dp(8));
        settingsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(LauncherActivity.this, SettingsActivity.class));
            }
        });
        appTopBar.addView(settingsBtn);
        appListPage.addView(appTopBar);

        appListScroll = new ScrollView(this);
        appListScroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        appListContainer = new LinearLayout(this);
        appListContainer.setOrientation(LinearLayout.VERTICAL);
        appListScroll.addView(appListContainer);
        appListPage.addView(appListScroll);
        populateWp8AppList();

        pagesRow.addView(appListPage);
        root.addView(wp8Pager, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // --- WP8 A-Z JUMP GRID OVERLAY ---
        jumpGridOverlay = buildWp8JumpGridOverlay();
        jumpGridOverlay.setVisibility(View.GONE);
        root.addView(jumpGridOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
        wp8Pager.post(new Runnable() {
            @Override
            public void run() {
                wp8Pager.scrollTo(onAppListPage ? screenW : 0, 0);
            }
        });
    }

    private void scrollWp8ToPage(final int page) {
        onAppListPage = (page == 1);
        if (wp8Pager != null) {
            final int targetX = page * getResources().getDisplayMetrics().widthPixels;
            wp8Pager.post(new Runnable() {
                @Override
                public void run() {
                    wp8Pager.smoothScrollTo(targetX, 0);
                }
            });
        }
    }

    private void populateWp8AppList() {
        if (appListContainer == null) return;
        appListContainer.removeAllViews();
        sectionHeaderViews.clear();

        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        int fg = MetroTheme.getPrimaryTextColor(this);
        String q = appSearchQuery.toLowerCase(Locale.getDefault());

        // Quick built-in row for Message Hub & Settings at top when not searching
        if (q.length() == 0) {
            appListContainer.addView(makeWp8BuiltInRow("Message Hub", accent, onAccent, fg, new Runnable() {
                @Override public void run() { openMessageHub(); }
            }));
            appListContainer.addView(makeWp8BuiltInRow("Metro Settings", accent, onAccent, fg, new Runnable() {
                @Override public void run() { startActivity(new Intent(LauncherActivity.this, SettingsActivity.class)); }
            }));
        }

        char lastSection = 0;
        for (final AppInfo app : installedApps) {
            if (q.length() > 0 && !app.label.toLowerCase(Locale.getDefault()).contains(q)) {
                continue;
            }
            if (q.length() == 0 && app.sectionLetter != lastSection) {
                lastSection = app.sectionLetter;
                // WP8 Accent Letter Square Header
                TextView sq = makeText(String.valueOf(lastSection), 22, onAccent);
                sq.setBackgroundColor(accent);
                sq.setGravity(Gravity.LEFT | Gravity.BOTTOM);
                sq.setPadding(dp(8), dp(2), dp(6), dp(4));
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(44), dp(44));
                slp.topMargin = dp(14);
                slp.bottomMargin = dp(8);
                sq.setLayoutParams(slp);
                sq.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (jumpGridOverlay != null) jumpGridOverlay.setVisibility(View.VISIBLE);
                    }
                });
                sectionHeaderViews.put(lastSection, sq);
                appListContainer.addView(sq);
            }

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(7), 0, dp(7));

            // Flat accent square behind app icon (authentic WP8 look, unclipped)
            FrameLayout iconBox = new FrameLayout(this);
            iconBox.setBackgroundColor(accent);
            LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(dp(44), dp(44));
            ibLp.rightMargin = dp(14);
            iconBox.setLayoutParams(ibLp);

            ImageView iv = new ImageView(this);
            if (app.hasIcon()) iv.setImageDrawable(app.newIcon(getResources()));
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setAdjustViewBounds(true);
            FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER);
            iconBox.addView(iv, ivLp);
            row.addView(iconBox);

            TextView labelTv = makeText(app.label, 21, fg);
            labelTv.setSingleLine(true);
            labelTv.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(labelTv);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    launchApp(app);
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    showAppContextDialog(app);
                    return true;
                }
            });
            appListContainer.addView(row);
        }
    }

    private View makeWp8BuiltInRow(String title, int accent, int onAccent, int fg, final Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(7), 0, dp(7));

        TextView badge = makeText(title.substring(0, 1).toLowerCase(Locale.getDefault()), 20, onAccent);
        badge.setBackgroundColor(accent);
        badge.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(44), dp(44));
        lp.rightMargin = dp(14);
        badge.setLayoutParams(lp);
        row.addView(badge);

        row.addView(makeText(title, 21, fg));
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClick.run(); }
        });
        return row;
    }

    private FrameLayout buildWp8JumpGridOverlay() {
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(MetroTheme.withAlpha(MetroTheme.getBackgroundColor(this), 244));
        overlay.setClickable(true);
        overlay.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { v.setVisibility(View.GONE); }
        });

        Set<Character> present = new HashSet<Character>();
        for (AppInfo a : installedApps) present.add(a.sectionLetter);

        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        int emptyBg = MetroTheme.getSurfaceColor(this);
        int emptyFg = MetroTheme.withAlpha(MetroTheme.getPrimaryTextColor(this), 70);

        ScrollView scroll = new ScrollView(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(dp(22), dp(28), dp(22), dp(28));
        scroll.addView(grid);

        char[] alphabet = "#abcdefghijklmnopqrstuvwxyz".toCharArray();
        int cols = 4;
        for (int i = 0; i < alphabet.length; i += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(64));
            rlp.bottomMargin = dp(10);
            row.setLayoutParams(rlp);

            for (int c = 0; c < cols; c++) {
                int idx = i + c;
                if (idx < alphabet.length) {
                    final char ch = alphabet[idx];
                    boolean has = present.contains(ch);
                    TextView cell = makeText(String.valueOf(ch), 26, has ? onAccent : emptyFg);
                    cell.setBackgroundColor(has ? accent : emptyBg);
                    cell.setGravity(Gravity.LEFT | Gravity.BOTTOM);
                    cell.setPadding(dp(10), dp(4), dp(6), dp(6));
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                    if (c < cols - 1) clp.rightMargin = dp(10);
                    cell.setLayoutParams(clp);
                    if (has) {
                        cell.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                jumpGridOverlay.setVisibility(View.GONE);
                                final View header = sectionHeaderViews.get(ch);
                                if (header != null && appListScroll != null) {
                                    appListScroll.post(new Runnable() {
                                        @Override
                                        public void run() {
                                            appListScroll.smoothScrollTo(0, header.getTop());
                                        }
                                    });
                                }
                            }
                        });
                    }
                    row.addView(cell);
                } else {
                    View sp = new View(this);
                    sp.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
                    row.addView(sp);
                }
            }
            grid.addView(row);
        }

        overlay.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return overlay;
    }

    // =========================================================================
    // LANDSCAPE MODE: WINDOWS 8 DESKTOP + TASKBAR + CHARMS + START SCREEN
    // =========================================================================

    private void buildLandscapeWindows8Desktop() {
        final int accent = MetroTheme.getAccentColor(this);
        final int onAccent = MetroTheme.contrastTextColor(accent);
        final int taskbarBg = MetroTheme.getTaskbarColor(this);
        final int taskbarFg = MetroTheme.getPrimaryTextColor(this);
        final int taskbarH = dp(48);

        FrameLayout root = new FrameLayout(this);

        // 1. Windows 8 Desktop Wallpaper
        wallpaperView = new MetroWallpaperView(this);
        wallpaperView.reloadWallpaper();
        root.addView(wallpaperView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2. Desktop Shortcut Columns (top-to-bottom, left-to-right like Windows 8 Desktop)
        HorizontalScrollView desktopScroll = new HorizontalScrollView(this);
        desktopScroll.setHorizontalScrollBarEnabled(false);
        FrameLayout.LayoutParams dslp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        dslp.bottomMargin = taskbarH;
        desktopScroll.setLayoutParams(dslp);

        LinearLayout colsRow = new LinearLayout(this);
        colsRow.setOrientation(LinearLayout.HORIZONTAL);
        colsRow.setPadding(dp(18), dp(16), dp(18), dp(14));
        desktopScroll.addView(colsRow);

        int availH = Math.max(dp(240), getResources().getDisplayMetrics().heightPixels - taskbarH - dp(40));
        int itemH = dp(92);
        int perCol = Math.max(2, availH / itemH);

        LinearLayout currentCol = null;
        for (int i = 0; i < desktopShortcuts.size(); i++) {
            if (i % perCol == 0) {
                currentCol = new LinearLayout(this);
                currentCol.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.rightMargin = dp(10);
                currentCol.setLayoutParams(clp);
                colsRow.addView(currentCol);
            }
            currentCol.addView(buildDesktopShortcutView(desktopShortcuts.get(i)));
        }
        root.addView(desktopScroll);

        // 3. Windows 8 Start Screen Fullscreen Overlay (hidden until Start button clicked)
        win8StartOverlay = new FrameLayout(this);
        win8StartOverlay.setClickable(true);
        FrameLayout.LayoutParams wslp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        wslp.bottomMargin = taskbarH;
        win8StartOverlay.setLayoutParams(wslp);
        rebuildWin8StartOverlayContent();
        root.addView(win8StartOverlay);

        // 4. Windows 8 Charms Bar (right-edge Metro panel)
        charmsOverlay = buildWin8CharmsBar();
        FrameLayout.LayoutParams chLp = new FrameLayout.LayoutParams(
                dp(92), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.RIGHT);
        chLp.bottomMargin = taskbarH;
        root.addView(charmsOverlay, chLp);

        // 5. Windows 8 Docked Taskbar (bottom 48dp)
        LinearLayout taskbar = new LinearLayout(this);
        taskbar.setOrientation(LinearLayout.HORIZONTAL);
        taskbar.setGravity(Gravity.CENTER_VERTICAL);
        taskbar.setBackgroundColor(taskbarBg);
        FrameLayout.LayoutParams tblp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, taskbarH, Gravity.BOTTOM);
        taskbar.setLayoutParams(tblp);

        // Start Button (4-pane Metro square)
        StartFlagView startBtn = new StartFlagView(this, accent, taskbarFg);
        startBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(54), taskbarH));
        startBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                win8StartOpen = !win8StartOpen;
                charmsOpen = false;
                updateLandscapeOverlays();
            }
        });
        taskbar.addView(startBtn);

        // Taskbar divider
        View div = new View(this);
        div.setBackgroundColor(MetroTheme.withAlpha(taskbarFg, 40));
        div.setLayoutParams(new LinearLayout.LayoutParams(1, dp(28)));
        taskbar.addView(div);

        // Pinned Quick-Launch Apps on Taskbar
        HorizontalScrollView pinnedScroll = new HorizontalScrollView(this);
        pinnedScroll.setHorizontalScrollBarEnabled(false);
        pinnedScroll.setLayoutParams(new LinearLayout.LayoutParams(0, taskbarH, 1f));
        LinearLayout pinnedRow = new LinearLayout(this);
        pinnedRow.setOrientation(LinearLayout.HORIZONTAL);
        pinnedRow.setGravity(Gravity.CENTER_VERTICAL);
        pinnedRow.setPadding(dp(8), 0, dp(8), 0);
        pinnedScroll.addView(pinnedRow);

        // Message Hub Taskbar Button with live unread badge (crisp Canvas speech bubble glyph)
        FrameLayout msgTaskBtn = new FrameLayout(this);
        msgTaskBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(48), taskbarH));
        FrameLayout msgPlate = new FrameLayout(this);
        msgPlate.setBackgroundColor(accent);
        com.metrosuite.theme.MetroGlyphView msgIcon = new com.metrosuite.theme.MetroGlyphView(
                this, com.metrosuite.theme.MetroGlyphView.GLYPH_MESSAGES, onAccent);
        msgPlate.addView(msgIcon, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        msgTaskBtn.addView(msgPlate, new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER));

        taskbarMsgBadge = makeText("", 10, 0xFFFFFFFF);
        taskbarMsgBadge.setBackgroundColor(0xFFE51400);
        taskbarMsgBadge.setGravity(Gravity.CENTER);
        taskbarMsgBadge.setPadding(dp(4), 0, dp(4), 0);
        taskbarMsgBadge.setVisibility(View.GONE);
        msgTaskBtn.addView(taskbarMsgBadge, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(16), Gravity.TOP | Gravity.RIGHT));
        msgTaskBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openMessageHub(); }
        });
        pinnedRow.addView(msgTaskBtn);

        // Customizable Pinned Taskbar Icons (uniform 34dp centered icons, long-press to customize)
        for (int i = 0; i < taskbarPins.size(); i++) {
            final TileModel.Tile pin = taskbarPins.get(i);
            final AppInfo info = resolveApp(pin);
            if (info == null) continue;
            FrameLayout slot = new FrameLayout(this);
            slot.setLayoutParams(new LinearLayout.LayoutParams(dp(48), taskbarH));
            ImageView iv = new ImageView(this);
            if (info.hasIcon()) iv.setImageDrawable(info.newIcon(getResources()));
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setAdjustViewBounds(true);
            slot.addView(iv, new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER));
            slot.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { launchApp(info); }
            });
            slot.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    showTaskbarPinOptions(pin);
                    return true;
                }
            });
            pinnedRow.addView(slot);
        }

        // "+" Button on Taskbar to pin any app directly
        FrameLayout addTaskBtn = new FrameLayout(this);
        addTaskBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(42), taskbarH));
        com.metrosuite.theme.MetroGlyphView plusGlyph = new com.metrosuite.theme.MetroGlyphView(
                this, com.metrosuite.theme.MetroGlyphView.GLYPH_PLUS, MetroTheme.withAlpha(taskbarFg, 190));
        addTaskBtn.addView(plusGlyph, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        addTaskBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showPinToTaskbarPicker(); }
        });
        pinnedRow.addView(addTaskBtn);

        taskbar.addView(pinnedScroll);

        // System Tray: Wi-Fi/Battery + 2-line Windows 8 Clock & Date + Charms button
        LinearLayout tray = new LinearLayout(this);
        tray.setOrientation(LinearLayout.HORIZONTAL);
        tray.setGravity(Gravity.CENTER_VERTICAL);
        tray.setPadding(dp(10), 0, dp(6), 0);

        trayStatusTv = makeText("", 12, MetroTheme.withAlpha(taskbarFg, 200));
        trayStatusTv.setPadding(0, 0, dp(12), 0);
        tray.addView(trayStatusTv);

        LinearLayout clockCol = new LinearLayout(this);
        clockCol.setOrientation(LinearLayout.VERTICAL);
        clockCol.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        trayClockTv = makeText("", 14, taskbarFg);
        trayDateTv = makeText("", 11, MetroTheme.withAlpha(taskbarFg, 195));
        clockCol.addView(trayClockTv);
        clockCol.addView(trayDateTv);
        tray.addView(clockCol);

        // Charms toggle trigger at far bottom-right corner (crisp Canvas menu bars)
        FrameLayout charmsBtn = new FrameLayout(this);
        charmsBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(42), taskbarH));
        com.metrosuite.theme.MetroGlyphView menuGlyph = new com.metrosuite.theme.MetroGlyphView(
                this, com.metrosuite.theme.MetroGlyphView.GLYPH_MENU, accent);
        charmsBtn.addView(menuGlyph, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        charmsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                charmsOpen = !charmsOpen;
                updateLandscapeOverlays();
            }
        });
        tray.addView(charmsBtn);

        taskbar.addView(tray);
        root.addView(taskbar);

        setContentView(root);
        updateLandscapeOverlays();
    }

    private View buildDesktopShortcutView(final TileModel.Tile item) {
        final int accent = MetroTheme.getAccentColor(this);
        final int onAccent = MetroTheme.contrastTextColor(accent);
        final AppInfo app = resolveApp(item);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(6), dp(8), dp(6), dp(6));
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(92), dp(90)));

        FrameLayout iconPlate = new FrameLayout(this);
        iconPlate.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        if (TileModel.TYPE_APP.equals(item.type) && app != null && app.hasIcon()) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(app.newIcon(getResources()));
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setAdjustViewBounds(true);
            iconPlate.addView(iv, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER));
        } else {
            iconPlate.setBackgroundColor(accent);
            int glyphType = TileModel.TYPE_MESSAGES.equals(item.type)
                    ? com.metrosuite.theme.MetroGlyphView.GLYPH_MESSAGES
                    : (TileModel.TYPE_SETTINGS.equals(item.type)
                            ? com.metrosuite.theme.MetroGlyphView.GLYPH_SETTINGS
                            : com.metrosuite.theme.MetroGlyphView.GLYPH_GRID);
            com.metrosuite.theme.MetroGlyphView gv = new com.metrosuite.theme.MetroGlyphView(
                    this, glyphType, onAccent);
            iconPlate.addView(gv, new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER));
        }
        box.addView(iconPlate);

        TextView label = makeText(item.title, 12, 0xFFFFFFFF);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.setMaxLines(2);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setShadowLayer(3f, 0f, 1f, 0xCC000000);
        label.setPadding(0, dp(4), 0, 0);
        box.addView(label);

        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                handleTileClick(item, app);
            }
        });
        box.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                new AlertDialog.Builder(LauncherActivity.this)
                        .setTitle(item.title)
                        .setItems(new String[] { "Open", "Remove from Desktop" }, new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                if (which == 0) {
                                    handleTileClick(item, app);
                                } else {
                                    desktopShortcuts.remove(item);
                                    TileModel.saveDesktopShortcuts(LauncherActivity.this, desktopShortcuts);
                                    buildForCurrentOrientation();
                                    refreshLiveWidgets();
                                }
                            }
                        }).show();
                return true;
            }
        });
        return box;
    }

    private void rebuildWin8StartOverlayContent() {
        if (win8StartOverlay == null) return;
        win8StartOverlay.removeAllViews();

        int bg = MetroTheme.isDarkTheme(this)
                ? MetroTheme.darken(MetroTheme.getAccentColor(this), 0.22f)
                : 0xFFF4F4F4;
        int fg = MetroTheme.isDarkTheme(this) ? 0xFFFFFFFF : 0xFF000000;
        int accent = MetroTheme.getAccentColor(this);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setBackgroundColor(bg);
        container.setPadding(dp(34), dp(22), dp(34), dp(16));

        // Top Header: "Start" (or "Apps") + toggle + Desktop + Settings
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(0, 0, 0, dp(16));

        TextView heading = makeText(win8AllAppsMode ? "Apps" : "Start", 38, fg);
        heading.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topBar.addView(heading);

        TextView switchBtn = makeText(win8AllAppsMode ? "start tiles" : "all apps", 16, accent);
        switchBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        switchBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                win8AllAppsMode = !win8AllAppsMode;
                rebuildWin8StartOverlayContent();
            }
        });
        topBar.addView(switchBtn);

        TextView desktopBtn = makeText("desktop", 16, MetroTheme.withAlpha(fg, 200));
        desktopBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        desktopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                win8StartOpen = false;
                win8AllAppsMode = false;
                updateLandscapeOverlays();
            }
        });
        topBar.addView(desktopBtn);

        TextView themeBtn = makeText("settings", 16, MetroTheme.withAlpha(fg, 200));
        themeBtn.setPadding(dp(14), dp(8), 0, dp(8));
        themeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(LauncherActivity.this, SettingsActivity.class));
            }
        });
        topBar.addView(themeBtn);
        container.addView(topBar);

        HorizontalScrollView hScroll = new HorizontalScrollView(this);
        hScroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        if (!win8AllAppsMode) {
            // Horizontal Windows 8 Tile Groups (2-row groups scrolling right!)
            LinearLayout groupsRow = new LinearLayout(this);
            groupsRow.setOrientation(LinearLayout.HORIZONTAL);
            int unit = dp(56);
            int gap = dp(8);
            int groupCols = 4;

            int idx = 0;
            while (idx < startTiles.size()) {
                int end = Math.min(startTiles.size(), idx + 6);
                List<TileModel.Tile> slice = startTiles.subList(idx, end);
                FrameLayout groupGrid = buildPackedTileGrid(slice, groupCols, unit, gap);
                LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                glp.rightMargin = dp(28);
                groupGrid.setLayoutParams(glp);
                groupsRow.addView(groupGrid);
                idx = end;
            }
            hScroll.addView(groupsRow);
        } else {
            // Windows 8 All Apps Horizontal Multi-Column Grid
            LinearLayout colsRow = new LinearLayout(this);
            colsRow.setOrientation(LinearLayout.HORIZONTAL);
            int rowsPerCol = 5;
            LinearLayout col = null;
            for (int i = 0; i < installedApps.size(); i++) {
                if (i % rowsPerCol == 0) {
                    col = new LinearLayout(this);
                    col.setOrientation(LinearLayout.VERTICAL);
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(210), ViewGroup.LayoutParams.WRAP_CONTENT);
                    clp.rightMargin = dp(18);
                    col.setLayoutParams(clp);
                    colsRow.addView(col);
                }
                final AppInfo app = installedApps.get(i);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(4), dp(6), dp(4), dp(6));

                FrameLayout ib = new FrameLayout(this);
                ib.setBackgroundColor(accent);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(40), dp(40));
                ilp.rightMargin = dp(10);
                ib.setLayoutParams(ilp);
                ImageView iv = new ImageView(this);
                if (app.hasIcon()) iv.setImageDrawable(app.newIcon(getResources()));
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setAdjustViewBounds(true);
                ib.addView(iv, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
                row.addView(ib);

                TextView lbl = makeText(app.label, 15, fg);
                lbl.setSingleLine(true);
                lbl.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(lbl);

                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { launchApp(app); }
                });
                row.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        showAppContextDialog(app);
                        return true;
                    }
                });
                col.addView(row);
            }
            hScroll.addView(colsRow);
        }

        container.addView(hScroll);
        win8StartOverlay.addView(container, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        refreshLiveWidgets();
    }

    private LinearLayout buildWin8CharmsBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xEE111111);
        bar.setPadding(dp(6), dp(12), dp(6), dp(12));

        bar.addView(makeCharmItem(com.metrosuite.theme.MetroGlyphView.GLYPH_SEARCH, "Search", new Runnable() {
            @Override
            public void run() {
                charmsOpen = false;
                win8StartOpen = true;
                win8AllAppsMode = true;
                rebuildWin8StartOverlayContent();
                updateLandscapeOverlays();
            }
        }));
        bar.addView(makeCharmItem(com.metrosuite.theme.MetroGlyphView.GLYPH_MESSAGES, "Messages", new Runnable() {
            @Override
            public void run() {
                charmsOpen = false;
                updateLandscapeOverlays();
                openMessageHub();
            }
        }));
        bar.addView(makeCharmItem(com.metrosuite.theme.MetroGlyphView.GLYPH_GRID, "Start", new Runnable() {
            @Override
            public void run() {
                charmsOpen = false;
                win8StartOpen = !win8StartOpen;
                win8AllAppsMode = false;
                rebuildWin8StartOverlayContent();
                updateLandscapeOverlays();
            }
        }));
        bar.addView(makeCharmItem(com.metrosuite.theme.MetroGlyphView.GLYPH_THEME, "Theme", new Runnable() {
            @Override
            public void run() {
                charmsOpen = false;
                updateLandscapeOverlays();
                startActivity(new Intent(LauncherActivity.this, SettingsActivity.class));
            }
        }));
        bar.addView(makeCharmItem(com.metrosuite.theme.MetroGlyphView.GLYPH_SETTINGS, "Settings", new Runnable() {
            @Override
            public void run() {
                charmsOpen = false;
                updateLandscapeOverlays();
                try {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                } catch (Throwable ignored) {}
            }
        }));
        return bar;
    }

    private View makeCharmItem(int glyphType, String label, final Runnable action) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setPadding(dp(4), dp(10), dp(4), dp(10));
        com.metrosuite.theme.MetroGlyphView gv = new com.metrosuite.theme.MetroGlyphView(
                this, glyphType, 0xFFFFFFFF);
        gv.setLayoutParams(new LinearLayout.LayoutParams(dp(30), dp(30)));
        item.addView(gv);
        TextView lbl = makeText(label, 11, 0xDDFFFFFF);
        lbl.setGravity(Gravity.CENTER);
        lbl.setPadding(0, dp(4), 0, 0);
        item.addView(lbl);
        item.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
        return item;
    }

    private void updateLandscapeOverlays() {
        if (win8StartOverlay != null) {
            win8StartOverlay.setVisibility(win8StartOpen ? View.VISIBLE : View.GONE);
        }
        if (charmsOverlay != null) {
            charmsOverlay.setVisibility(charmsOpen ? View.VISIBLE : View.GONE);
        }
    }

    // =========================================================================
    // SHARED TILE PACKING ENGINE & INTERACTIONS
    // =========================================================================

    private FrameLayout buildPackedTileGrid(List<TileModel.Tile> tiles, int cols, int unit, int gap) {
        FrameLayout canvas = new FrameLayout(this);
        List<boolean[]> occupied = new ArrayList<boolean[]>();
        int maxRow = 0;

        for (final TileModel.Tile tile : tiles) {
            int spanW = (tile.size == TileModel.SIZE_WIDE) ? Math.min(4, cols)
                    : (tile.size == TileModel.SIZE_MEDIUM ? Math.min(2, cols) : 1);
            int spanH = (tile.size == TileModel.SIZE_SMALL) ? 1 : 2;

            int[] pos = findFirstFit(occupied, cols, spanW, spanH);
            int r = pos[0];
            int c = pos[1];
            markOccupied(occupied, cols, r, c, spanW, spanH);
            maxRow = Math.max(maxRow, r + spanH);

            final AppInfo info = resolveApp(tile);
            MetroTileView tv = new MetroTileView(this, tile, info);
            int wPx = spanW * unit + (spanW - 1) * gap;
            int hPx = spanH * unit + (spanH - 1) * gap;
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(wPx, hPx);
            lp.leftMargin = c * (unit + gap);
            lp.topMargin = r * (unit + gap);
            tv.setLayoutParams(lp);

            tv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { handleTileClick(tile, info); }
            });
            tv.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    showTileOptionsDialog(tile);
                    return true;
                }
            });

            canvas.addView(tv);
            activeLiveTileViews.add(tv);
        }

        int totalW = cols * unit + (cols - 1) * gap;
        int totalH = Math.max(1, maxRow) * unit + Math.max(0, maxRow - 1) * gap;
        canvas.setLayoutParams(new LinearLayout.LayoutParams(totalW, totalH));
        return canvas;
    }

    private int[] findFirstFit(List<boolean[]> occ, int cols, int w, int h) {
        for (int r = 0; ; r++) {
            ensureRows(occ, cols, r + h);
            for (int c = 0; c <= cols - w; c++) {
                boolean fits = true;
                for (int dr = 0; dr < h && fits; dr++) {
                    for (int dc = 0; dc < w; dc++) {
                        if (occ.get(r + dr)[c + dc]) {
                            fits = false;
                            break;
                        }
                    }
                }
                if (fits) return new int[] { r, c };
            }
        }
    }

    private void markOccupied(List<boolean[]> occ, int cols, int r, int c, int w, int h) {
        ensureRows(occ, cols, r + h);
        for (int dr = 0; dr < h; dr++) {
            for (int dc = 0; dc < w; dc++) {
                occ.get(r + dr)[c + dc] = true;
            }
        }
    }

    private void ensureRows(List<boolean[]> occ, int cols, int needed) {
        while (occ.size() < needed) {
            occ.add(new boolean[cols]);
        }
    }

    private AppInfo resolveApp(TileModel.Tile tile) {
        if (!TileModel.TYPE_APP.equals(tile.type)) return null;
        AppInfo info = appMap.get(tile.componentKey());
        if (info == null && tile.packageName != null) {
            info = appMap.get(tile.packageName);
        }
        return info;
    }

    private void handleTileClick(TileModel.Tile tile, AppInfo info) {
        if (TileModel.TYPE_MESSAGES.equals(tile.type)) {
            openMessageHub();
        } else if (TileModel.TYPE_SETTINGS.equals(tile.type)) {
            startActivity(new Intent(this, SettingsActivity.class));
        } else if (TileModel.TYPE_ALL_APPS.equals(tile.type)) {
            if (isLandscape()) {
                win8StartOpen = true;
                win8AllAppsMode = true;
                rebuildWin8StartOverlayContent();
                updateLandscapeOverlays();
            } else {
                scrollWp8ToPage(1);
            }
        } else if (TileModel.TYPE_CLOCK.equals(tile.type)) {
            try {
                startActivity(new Intent(Settings.ACTION_DATE_SETTINGS));
            } catch (Throwable ignored) {}
        } else if (info != null) {
            launchApp(info);
        } else if (tile.packageName != null && tile.packageName.length() > 0) {
            Intent launch = getPackageManager().getLaunchIntentForPackage(tile.packageName);
            if (launch != null) {
                try { startActivity(launch); } catch (Throwable ignored) {}
            } else {
                Toast.makeText(this, "App not installed", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void launchApp(AppInfo app) {
        try {
            Intent intent = app.buildLaunchIntent();
            if (isLandscape() && TileModel.isFloatingWindowMode(this)) {
                // Standard XHaloFloatingWindow / ParanoidAndroid flag for rooted/Xposed Android 4.2.2
                intent.addFlags(0x00002000);
            }
            startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(this, "Could not open " + app.label, Toast.LENGTH_SHORT).show();
        }
    }

    private void showTaskbarPinOptions(final TileModel.Tile pin) {
        new AlertDialog.Builder(this)
                .setTitle("Taskbar: " + pin.title)
                .setItems(new String[] { "Move Left", "Move Right", "Unpin from Taskbar", "Add App to Taskbar..." },
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                int idx = taskbarPins.indexOf(pin);
                                if (which == 0 && idx > 0) {
                                    taskbarPins.remove(idx);
                                    taskbarPins.add(idx - 1, pin);
                                } else if (which == 1 && idx >= 0 && idx < taskbarPins.size() - 1) {
                                    taskbarPins.remove(idx);
                                    taskbarPins.add(idx + 1, pin);
                                } else if (which == 2 && idx >= 0) {
                                    taskbarPins.remove(idx);
                                } else if (which == 3) {
                                    showPinToTaskbarPicker();
                                    return;
                                }
                                TileModel.saveTaskbarPins(LauncherActivity.this, taskbarPins);
                                buildForCurrentOrientation();
                                refreshLiveWidgets();
                            }
                        }).show();
    }

    private void showPinToTaskbarPicker() {
        if (installedApps.isEmpty()) return;
        final String[] names = new String[installedApps.size()];
        for (int i = 0; i < installedApps.size(); i++) {
            names[i] = installedApps.get(i).label;
        }
        new AlertDialog.Builder(this)
                .setTitle("Pin App to Taskbar")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        AppInfo app = installedApps.get(which);
                        taskbarPins.add(new TileModel.Tile(
                                "tb_" + System.currentTimeMillis(), TileModel.TYPE_APP,
                                app.label, app.packageName, app.className, TileModel.SIZE_SMALL, null));
                        TileModel.saveTaskbarPins(LauncherActivity.this, taskbarPins);
                        buildForCurrentOrientation();
                        refreshLiveWidgets();
                    }
                }).show();
    }

    private void openMessageHub() {
        startActivity(new Intent(this, MessageHubActivity.class));
    }

    private void showTileOptionsDialog(final TileModel.Tile tile) {
        String[] opts = new String[] {
            "Size: Small (1x1)",
            "Size: Medium (2x2)",
            "Size: Wide (4x2)",
            "Move Up",
            "Move Down",
            "Tile Colour",
            "Unpin from Start"
        };
        new AlertDialog.Builder(this)
                .setTitle(tile.title)
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        int idx = startTiles.indexOf(tile);
                        if (idx < 0) return;
                        if (which == 0) tile.size = TileModel.SIZE_SMALL;
                        else if (which == 1) tile.size = TileModel.SIZE_MEDIUM;
                        else if (which == 2) tile.size = TileModel.SIZE_WIDE;
                        else if (which == 3 && idx > 0) {
                            startTiles.remove(idx);
                            startTiles.add(idx - 1, tile);
                        } else if (which == 4 && idx < startTiles.size() - 1) {
                            startTiles.remove(idx);
                            startTiles.add(idx + 1, tile);
                        } else if (which == 5) {
                            showTileColorPicker(tile);
                            return;
                        } else if (which == 6) {
                            startTiles.remove(idx);
                        }
                        TileModel.saveStartTiles(LauncherActivity.this, startTiles);
                        buildForCurrentOrientation();
                        refreshLiveWidgets();
                    }
                }).show();
    }

    private void showTileColorPicker(final TileModel.Tile tile) {
        final String[] names = new String[MetroTheme.ACCENTS.length + 1];
        names[0] = "Follow Metro Accent";
        for (int i = 0; i < MetroTheme.ACCENTS.length; i++) {
            names[i + 1] = MetroTheme.ACCENTS[i].label;
        }
        new AlertDialog.Builder(this)
                .setTitle("Tile Colour")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        tile.customAccentKey = (which == 0) ? null : MetroTheme.ACCENTS[which - 1].key;
                        TileModel.saveStartTiles(LauncherActivity.this, startTiles);
                        buildForCurrentOrientation();
                        refreshLiveWidgets();
                    }
                }).show();
    }

    private void showAppContextDialog(final AppInfo app) {
        String[] opts = new String[] {
            "Pin to Start Screen",
            "Pin to Landscape Desktop",
            "Pin to Landscape Taskbar",
            "App Info",
            "Uninstall"
        };
        new AlertDialog.Builder(this)
                .setTitle(app.label)
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            startTiles.add(new TileModel.Tile(
                                    "pin_" + System.currentTimeMillis(), TileModel.TYPE_APP,
                                    app.label, app.packageName, app.className, TileModel.SIZE_MEDIUM, null));
                            TileModel.saveStartTiles(LauncherActivity.this, startTiles);
                            Toast.makeText(LauncherActivity.this, "Pinned to Start", Toast.LENGTH_SHORT).show();
                            buildForCurrentOrientation();
                            refreshLiveWidgets();
                        } else if (which == 1) {
                            desktopShortcuts.add(new TileModel.Tile(
                                    "desk_" + System.currentTimeMillis(), TileModel.TYPE_APP,
                                    app.label, app.packageName, app.className, TileModel.SIZE_MEDIUM, null));
                            TileModel.saveDesktopShortcuts(LauncherActivity.this, desktopShortcuts);
                            Toast.makeText(LauncherActivity.this, "Pinned to Desktop", Toast.LENGTH_SHORT).show();
                            if (isLandscape()) buildForCurrentOrientation();
                        } else if (which == 2) {
                            taskbarPins.add(new TileModel.Tile(
                                    "tb_" + System.currentTimeMillis(), TileModel.TYPE_APP,
                                    app.label, app.packageName, app.className, TileModel.SIZE_SMALL, null));
                            TileModel.saveTaskbarPins(LauncherActivity.this, taskbarPins);
                            Toast.makeText(LauncherActivity.this, "Pinned to Taskbar", Toast.LENGTH_SHORT).show();
                            if (isLandscape()) buildForCurrentOrientation();
                        } else if (which == 3) {
                            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + app.packageName));
                            try { startActivity(i); } catch (Throwable ignored) {}
                        } else if (which == 4) {
                            Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.packageName));
                            try { startActivity(i); } catch (Throwable ignored) {}
                        }
                    }
                }).show();
    }

    private void refreshLiveWidgets() {
        int unread = NotificationStore.getTotalUnreadCount(this);
        NotificationStore.CapturedNotification latest = NotificationStore.getLatestNotification(this);
        String latestTitle = latest != null ? latest.title : null;
        String latestBody = latest != null ? latest.text : null;

        for (MetroTileView tv : activeLiveTileViews) {
            tv.updateLiveState(unread, latestTitle, latestBody, batteryPercent);
        }

        // Update Landscape Windows 8 Taskbar System Tray
        Date now = new Date();
        if (trayClockTv != null) trayClockTv.setText(trayTimeFmt.format(now));
        if (trayDateTv != null) trayDateTv.setText(trayDateFmt.format(now));
        if (trayStatusTv != null) {
            wifiConnected = checkWifi();
            StringBuilder sb = new StringBuilder();
            if (wifiConnected) sb.append("Wi-Fi  ");
            if (batteryPercent >= 0) sb.append(batteryPercent).append("%");
            trayStatusTv.setText(sb.toString());
        }
        if (taskbarMsgBadge != null) {
            if (unread > 0) {
                taskbarMsgBadge.setText(unread > 99 ? "99+" : String.valueOf(unread));
                taskbarMsgBadge.setVisibility(View.VISIBLE);
            } else {
                taskbarMsgBadge.setVisibility(View.GONE);
            }
        }
    }

    private boolean checkWifi() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm != null) {
                NetworkInfo ni = cm.getNetworkInfo(ConnectivityManager.TYPE_WIFI);
                return ni != null && ni.isConnected();
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private TextView makeText(String text, int sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(MetroFonts.light(this));
        return tv;
    }

    // --- Custom crisp Metro glyphs (no VectorDrawable needed on Android 4.2.2) ---

    private static final class CircularArrowView extends View {
        private final int color;
        private final boolean right;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        CircularArrowView(Context ctx, int color, boolean right) {
            super(ctx);
            this.color = color;
            this.right = right;
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float r = Math.min(w, h) * 0.44f;
            float cx = w / 2f, cy = h / 2f;
            float stroke = Math.max(2f, r * 0.11f);
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(stroke);
            c.drawCircle(cx, cy, r, p);
            float dir = right ? 1f : -1f;
            float a = r * 0.42f;
            c.drawLine(cx - a * dir, cy, cx + a * dir, cy, p);
            c.drawLine(cx + a * dir, cy, cx + a * 0.15f * dir, cy - a * 0.72f, p);
            c.drawLine(cx + a * dir, cy, cx + a * 0.15f * dir, cy + a * 0.72f, p);
        }
    }

    private static final class StartFlagView extends View {
        private final int accent;
        private final int fg;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        StartFlagView(Context ctx, int accent, int fg) {
            super(ctx);
            this.accent = accent;
            this.fg = fg;
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            p.setStyle(Paint.Style.FILL);
            p.setColor(accent);
            c.drawRect(0, 0, w, h, p);

            // Crisp 4-tile Windows 8 Start flag
            int onAccent = MetroTheme.contrastTextColor(accent);
            p.setColor(onAccent);
            float s = Math.min(w, h) * 0.22f;
            float g = Math.max(2f, s * 0.22f);
            float cx = w / 2f, cy = h / 2f;
            c.drawRect(cx - s - g / 2f, cy - s - g / 2f, cx - g / 2f, cy - g / 2f, p);
            c.drawRect(cx + g / 2f, cy - s - g / 2f, cx + s + g / 2f, cy - g / 2f, p);
            c.drawRect(cx - s - g / 2f, cy + g / 2f, cx - g / 2f, cy + s + g / 2f, p);
            c.drawRect(cx + g / 2f, cy + g / 2f, cx + s + g / 2f, cy + s + g / 2f, p);
        }
    }
}
