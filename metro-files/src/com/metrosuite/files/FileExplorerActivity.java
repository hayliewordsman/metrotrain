package com.metrosuite.files;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroGlyphView;
import com.metrosuite.theme.MetroTheme;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Metro Files: an ES File Explorer-style file manager for Android 4.2.2 (API 17).
 *
 * <ul>
 * <li>home: storage volumes with usage bars, ES categories (images, music, videos, documents,
 *     apps, archives, downloads, recent), tools (app manager, recycle bin, remote access) and
 *     bookmarks</li>
 * <li>window tabs: several folders open at once, each with breadcrumb navigation</li>
 * <li>list / grid views with thumbnails (photos, video frames, APK icons, album art)</li>
 * <li>multi-select: copy, cut, paste, delete to recycle bin, share, zip, rename, properties</li>
 * <li>recursive search, show hidden files, sort by name / date / size / type</li>
 * <li>file picker for other apps (GET_CONTENT / PICK)</li>
 * </ul>
 * Landscape adds a Windows 8 Explorer navigation pane.
 */
public class FileExplorerActivity extends Activity {

    /** One explorer window: a folder, a category or a search result. */
    private static final class Tab {
        File dir;
        String category;
        String searchQuery;
        List<File> searchResults;
        int scrollPos;

        String title() {
            if (searchQuery != null) return "\"" + searchQuery + "\"";
            if (category != null) return category;
            if (dir == null) return "files";
            String n = dir.getName();
            return n.length() == 0 ? "root" : n.toLowerCase(Locale.getDefault());
        }
    }

    private final List<Tab> tabs = new ArrayList<Tab>();
    private int activeTab = -1; // -1 = home
    private final Set<File> selected = new LinkedHashSet<File>();
    private final List<File> clipboard = new ArrayList<File>();
    private boolean clipboardCut = false;
    private String filterQuery = "";
    private boolean pickMode = false;

    private final Handler main = new Handler(Looper.getMainLooper());
    private int loadGen = 0;
    private List<File> items = new ArrayList<File>();
    private boolean loading = false;
    private Map<String, long[]> categoryStats;
    private BaseAdapter adapter;
    private AbsListView listView;
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());

    private int bg, surface, elevated, fg, fgSub, accent, onAccent;

    private final BroadcastReceiver themeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            buildUi();
        }
    };

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent in = getIntent();
        String action = in != null ? in.getAction() : null;
        pickMode = Intent.ACTION_GET_CONTENT.equals(action) || Intent.ACTION_PICK.equals(action);
        if (pickMode || (in != null && in.getData() != null && "file".equals(in.getData().getScheme()))) {
            File start = (in.getData() != null && "file".equals(in.getData().getScheme()))
                    ? new File(in.getData().getPath()) : Environment.getExternalStorageDirectory();
            if (!start.isDirectory()) start = start.getParentFile();
            openTab(start, false);
        }
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerReceiver(themeReceiver, new IntentFilter(FilesThemeReceiver.ACTION_FILES_REFRESH));
        categoryStats = null;
        reload();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(themeReceiver); } catch (Throwable ignored) {}
        saveScroll();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        saveScroll();
        buildUi();
    }

    @Override
    public void onBackPressed() {
        if (!selected.isEmpty()) {
            selected.clear();
            buildUi();
            return;
        }
        if (filterQuery.length() > 0) {
            filterQuery = "";
            buildUi();
            return;
        }
        Tab t = tab();
        if (t != null) {
            if (t.searchQuery != null || t.category != null) {
                closeTab(activeTab);
                return;
            }
            if (t.dir != null && !FileOps.isVolumeRoot(t.dir)) {
                File p = t.dir.getParentFile();
                if (p != null && p.canRead()) {
                    navigate(p);
                    return;
                }
            }
            activeTab = -1;
            buildUi();
            return;
        }
        super.onBackPressed();
    }

    // ------------------------------------------------------------------ helpers

    private Tab tab() {
        return activeTab >= 0 && activeTab < tabs.size() ? tabs.get(activeTab) : null;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private boolean isLandscape() {
        return getResources().getDisplayMetrics().widthPixels > getResources().getDisplayMetrics().heightPixels;
    }

    private void loadColors() {
        bg = MetroTheme.getBackgroundColor(this);
        surface = MetroTheme.getSurfaceColor(this);
        elevated = MetroTheme.getElevatedSurfaceColor(this);
        fg = MetroTheme.getPrimaryTextColor(this);
        fgSub = MetroTheme.getSecondaryTextColor(this);
        accent = MetroTheme.getAccentColor(this);
        onAccent = MetroTheme.contrastTextColor(accent);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void openTab(File dir, boolean render) {
        Tab t = new Tab();
        t.dir = dir;
        tabs.add(t);
        activeTab = tabs.size() - 1;
        if (render) {
            selected.clear();
            filterQuery = "";
            buildUi();
            reload();
        }
    }

    private void openCategory(String cat) {
        for (int i = 0; i < tabs.size(); i++) {
            if (cat.equals(tabs.get(i).category)) {
                switchTab(i);
                return;
            }
        }
        Tab t = new Tab();
        t.category = cat;
        tabs.add(t);
        switchTab(tabs.size() - 1);
    }

    private void switchTab(int i) {
        saveScroll();
        activeTab = i;
        selected.clear();
        filterQuery = "";
        buildUi();
        reload();
    }

    private void closeTab(int i) {
        if (i < 0 || i >= tabs.size()) return;
        tabs.remove(i);
        if (activeTab >= tabs.size()) activeTab = tabs.size() - 1;
        if (activeTab == i && activeTab >= tabs.size()) activeTab = -1;
        selected.clear();
        filterQuery = "";
        buildUi();
        reload();
    }

    private void navigate(File dir) {
        Tab t = tab();
        if (dir == null || !dir.isDirectory()) return;
        if (!dir.canRead()) {
            toast("Can't open " + dir.getName() + " (permission denied)");
            return;
        }
        if (t == null) {
            openTab(dir, true);
            return;
        }
        t.dir = dir;
        t.category = null;
        t.searchQuery = null;
        t.searchResults = null;
        t.scrollPos = 0;
        selected.clear();
        filterQuery = "";
        buildUi();
        reload();
    }

    private void saveScroll() {
        Tab t = tab();
        if (t != null && listView != null) t.scrollPos = listView.getFirstVisiblePosition();
    }

    // ------------------------------------------------------------------ data loading

    private void reload() {
        final Tab t = tab();
        final int gen = ++loadGen;
        if (t == null) {
            if (categoryStats == null) {
                new Thread(new Runnable() {
                    @Override public void run() {
                        final Map<String, long[]> stats = FileOps.categoryStats(FileExplorerActivity.this);
                        main.post(new Runnable() { @Override public void run() {
                            categoryStats = stats;
                            if (activeTab == -1) buildUi();
                        } });
                    }
                }, "files-stats").start();
            }
            return;
        }
        loading = true;
        if (adapter != null) adapter.notifyDataSetChanged();
        final boolean hidden = FilesPrefs.showHidden(this);
        final int sort = FilesPrefs.sortMode(this);
        final boolean desc = FilesPrefs.sortDescending(this);
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<File> list = new ArrayList<File>();
                if (t.searchResults != null) {
                    list.addAll(t.searchResults);
                } else if (t.category != null) {
                    list.addAll(FileOps.queryCategory(FileExplorerActivity.this, t.category));
                } else if (t.dir != null) {
                    File[] raw = t.dir.listFiles();
                    if (raw != null) {
                        for (File f : raw) {
                            if (!hidden && f.getName().startsWith(".")) continue;
                            list.add(f);
                        }
                    }
                }
                if (t.category == null || sort != FilesPrefs.SORT_DATE) sortFiles(list, sort, desc, t.category == null);
                final List<File> result = list;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != loadGen) return;
                        loading = false;
                        items = result;
                        selected.retainAll(new java.util.HashSet<File>(result));
                        if (adapter != null) adapter.notifyDataSetChanged();
                        refreshEmptyState();
                        if (listView != null && t.scrollPos > 0) listView.setSelection(t.scrollPos);
                    }
                });
            }
        }, "files-list").start();
    }

    private static void sortFiles(List<File> list, final int sort, final boolean desc, final boolean foldersFirst) {
        final Map<File, Long> len = new HashMap<File, Long>();
        final Map<File, Long> mod = new HashMap<File, Long>();
        final Map<File, Boolean> dir = new HashMap<File, Boolean>();
        for (File f : list) {
            dir.put(f, f.isDirectory());
            if (sort == FilesPrefs.SORT_SIZE) len.put(f, f.length());
            if (sort == FilesPrefs.SORT_DATE) mod.put(f, f.lastModified());
        }
        Collections.sort(list, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                boolean da = dir.get(a), db = dir.get(b);
                if (foldersFirst && da != db) return da ? -1 : 1;
                int r;
                if (sort == FilesPrefs.SORT_DATE) r = cmp(mod.get(a), mod.get(b));
                else if (sort == FilesPrefs.SORT_SIZE) r = cmp(len.get(a), len.get(b));
                else if (sort == FilesPrefs.SORT_TYPE) {
                    r = FileOps.extension(a).compareTo(FileOps.extension(b));
                    if (r == 0) r = a.getName().compareToIgnoreCase(b.getName());
                } else r = a.getName().compareToIgnoreCase(b.getName());
                return desc ? -r : r;
            }
            private int cmp(long x, long y) { return x < y ? -1 : (x > y ? 1 : 0); }
        });
    }

    private List<File> visibleItems() {
        if (filterQuery.length() == 0) return items;
        String q = filterQuery.toLowerCase(Locale.getDefault());
        List<File> out = new ArrayList<File>();
        for (File f : items) if (f.getName().toLowerCase(Locale.getDefault()).contains(q)) out.add(f);
        return out;
    }

    // ------------------------------------------------------------------ UI

    private TextView emptyTv;

    private void buildUi() {
        loadColors();
        final boolean land = isLandscape();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setPadding(dp(14), dp(10), dp(14), dp(10));

        root.addView(buildTopBar());
        root.addView(buildTabStrip());

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        if (land) body.addView(buildSidebar());
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        if (tab() == null) {
            listView = null;
            adapter = null;
            content.addView(buildHome(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            buildBrowser(content);
        }
        body.addView(content);
        root.addView(body);
        if (tab() != null) root.addView(buildCommandBar());
        setContentView(root);
    }

    private View buildTopBar() {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, 0, 0, dp(4));
        if (!selected.isEmpty()) {
            top.addView(glyphButton(MetroGlyphView.GLYPH_CLOSE, fg, 36, new Runnable() {
                @Override public void run() { selected.clear(); buildUi(); }
            }));
            TextView n = makeText(selected.size() + " selected", 20, fg);
            n.setPadding(dp(8), 0, 0, 0);
            n.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            top.addView(n);
            TextView all = makeText("select all", 15, accent);
            all.setPadding(dp(10), dp(6), dp(4), dp(6));
            all.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selected.addAll(visibleItems()); buildUi(); }
            });
            top.addView(all);
            return top;
        }
        TextView hdr = makeText(pickMode ? "CHOOSE A FILE" : "METRO FILES", 13, accent);
        hdr.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(hdr);
        top.addView(glyphButton(MetroGlyphView.GLYPH_SEARCH, fg, 36, new Runnable() {
            @Override public void run() { promptSearch(); }
        }));
        if (tab() != null) {
            top.addView(glyphButton(FilesPrefs.gridView(this) ? MetroGlyphView.GLYPH_MENU : MetroGlyphView.GLYPH_GRID,
                    fg, 36, new Runnable() {
                @Override public void run() {
                    FilesPrefs.setGridView(FileExplorerActivity.this, !FilesPrefs.gridView(FileExplorerActivity.this));
                    saveScroll();
                    buildUi();
                }
            }));
        }
        TextView more = makeText("•••", 18, fg);
        more.setPadding(dp(12), dp(4), dp(4), dp(4));
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMainMenu(); }
        });
        top.addView(more);
        return top;
    }

    private View buildTabStrip() {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.BOTTOM);
        strip.setPadding(0, 0, 0, dp(6));
        strip.addView(tabLabel("home", activeTab == -1, new Runnable() {
            @Override public void run() { switchTab(-1); }
        }, null));
        for (int i = 0; i < tabs.size(); i++) {
            final int idx = i;
            strip.addView(tabLabel(tabs.get(i).title(), i == activeTab, new Runnable() {
                @Override public void run() { switchTab(idx); }
            }, new Runnable() {
                @Override public void run() { closeTab(idx); }
            }));
        }
        strip.addView(glyphButton(MetroGlyphView.GLYPH_PLUS, fgSub, 34, new Runnable() {
            @Override public void run() {
                Tab cur = tab();
                openTab(cur != null && cur.dir != null ? cur.dir : Environment.getExternalStorageDirectory(), true);
            }
        }));
        hsv.addView(strip);
        return hsv;
    }

    private View tabLabel(String text, boolean active, final Runnable onClick, final Runnable onClose) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(0, 0, dp(18), 0);
        TextView tv = makeText(text, active ? 26 : 22, active ? fg : MetroTheme.withAlpha(fg, 110));
        tv.setSingleLine(true);
        tv.setMaxWidth(dp(220));
        tv.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(tv);
        if (active && onClose != null) {
            MetroGlyphView x = new MetroGlyphView(this, MetroGlyphView.GLYPH_CLOSE, fgSub);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(22), dp(22));
            lp.leftMargin = dp(4);
            x.setLayoutParams(lp);
            x.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { onClose.run(); }
            });
            box.addView(x);
        }
        box.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClick.run(); }
        });
        if (onClose != null) {
            box.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) { onClose.run(); return true; }
            });
        }
        return box;
    }

    // ---------------- home

    private View buildHome() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(4), 0, dp(10));
        sv.addView(col);

        col.addView(sectionHeader("STORAGE"));
        for (final FileOps.StorageLocation loc : FileOps.getVolumes()) {
            col.addView(storageCard(loc));
        }

        col.addView(sectionHeader("LIBRARY"));
        String[][] cats = {
            { FileOps.CAT_IMAGES, "images" }, { FileOps.CAT_MUSIC, "music" }, { FileOps.CAT_VIDEOS, "videos" },
            { FileOps.CAT_DOCS, "documents" }, { FileOps.CAT_APKS, "apps" }, { FileOps.CAT_ARCHIVES, "archives" },
            { "download", "downloads" }, { FileOps.CAT_RECENT, "recent" }
        };
        int[] colors = { 0xFF00ABA9, 0xFFFA6800, 0xFFE51400, 0xFF0050EF, 0xFF60A917, 0xFFF0A30A, accent, 0xFF6A00FF };
        List<View> tiles = new ArrayList<View>();
        for (int i = 0; i < cats.length; i++) {
            final String key = cats[i][0];
            String sub = "";
            if (categoryStats != null && categoryStats.containsKey(key)) {
                long[] st = categoryStats.get(key);
                sub = st[0] + " • " + FileOps.formatSize(st[1]);
            } else if ("download".equals(key)) {
                File dl = new File(Environment.getExternalStorageDirectory(), "Download");
                String[] kids = dl.list();
                sub = (kids != null ? kids.length : 0) + " items";
            }
            tiles.add(metroTile(cats[i][1], sub, colors[i], new Runnable() {
                @Override public void run() {
                    if ("download".equals(key)) {
                        File dl = new File(Environment.getExternalStorageDirectory(), "Download");
                        dl.mkdirs();
                        openTab(dl, true);
                    } else {
                        openCategory(key);
                    }
                }
            }));
        }
        col.addView(tileGrid(tiles));

        if (!pickMode) {
            col.addView(sectionHeader("TOOLS"));
            List<View> tools = new ArrayList<View>();
            tools.add(metroTile("app manager", "backup / uninstall", 0xFF647687, new Runnable() {
                @Override public void run() { startActivity(new Intent(FileExplorerActivity.this, AppManagerActivity.class)); }
            }));
            tools.add(metroTile("recycle bin", RecycleBin.list().size() + " items", 0xFF825A2C, new Runnable() {
                @Override public void run() { startActivity(new Intent(FileExplorerActivity.this, RecycleBinActivity.class)); }
            }));
            tools.add(metroTile("remote access", FtpServerService.isRunning() ? "FTP on" : "FTP off",
                    FtpServerService.isRunning() ? accent : 0xFF76608A, new Runnable() {
                @Override public void run() { startActivity(new Intent(FileExplorerActivity.this, RemoteAccessActivity.class)); }
            }));
            tools.add(metroTile("device root", "/", 0xFF87794E, new Runnable() {
                @Override public void run() { openTab(new File("/"), true); }
            }));
            col.addView(tileGrid(tools));
        }

        List<String> bms = FilesPrefs.bookmarks(this);
        if (!bms.isEmpty()) {
            col.addView(sectionHeader("BOOKMARKS"));
            for (final String b : bms) {
                TextView row = makeText(b, 17, fg);
                row.setSingleLine(true);
                row.setEllipsize(TextUtils.TruncateAt.START);
                row.setPadding(dp(4), dp(10), dp(4), dp(10));
                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { openTab(new File(b), true); }
                });
                row.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override public boolean onLongClick(View v) {
                        FilesPrefs.toggleBookmark(FileExplorerActivity.this, b);
                        toast("Bookmark removed");
                        buildUi();
                        return true;
                    }
                });
                col.addView(row);
            }
        }
        return sv;
    }

    private View sectionHeader(String s) {
        TextView t = makeText(s, 12, fgSub);
        t.setPadding(0, dp(14), 0, dp(6));
        return t;
    }

    private View storageCard(final FileOps.StorageLocation loc) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(surface);
        card.setPadding(dp(14), dp(10), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        card.setLayoutParams(lp);
        long[] u = FileOps.usage(loc.dir);
        card.addView(makeText(loc.label.toLowerCase(Locale.getDefault()), 22, fg));
        FrameLayout bar = new FrameLayout(this);
        bar.setBackgroundColor(elevated);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        blp.topMargin = dp(8);
        blp.bottomMargin = dp(6);
        bar.setLayoutParams(blp);
        LinearLayout fillRow = new LinearLayout(this);
        View fill = new View(this);
        float frac = u[1] > 0 ? (float) u[0] / u[1] : 0f;
        fill.setBackgroundColor(frac > 0.9f ? 0xFFE51400 : accent);
        fillRow.addView(fill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, frac));
        fillRow.addView(new View(this), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - frac));
        bar.addView(fillRow, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.addView(bar);
        card.addView(makeText(FileOps.formatSize(u[1] - u[0]) + " free of " + FileOps.formatSize(u[1])
                + "   •   " + loc.dir.getAbsolutePath(), 13, fgSub));
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openTab(loc.dir, true); }
        });
        return card;
    }

    private View metroTile(String label, String sub, int color, final Runnable onClick) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.BOTTOM);
        t.setBackgroundColor(color);
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        int on = MetroTheme.contrastTextColor(color);
        TextView l = makeText(label, 17, on);
        l.setSingleLine(true);
        t.addView(l);
        TextView s = makeText(sub, 12, MetroTheme.withAlpha(on, 200));
        s.setSingleLine(true);
        t.addView(s);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClick.run(); }
        });
        return t;
    }

    private View tileGrid(List<View> tiles) {
        int cols = isLandscape() ? 4 : 3;
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        int avail = getResources().getDisplayMetrics().widthPixels - dp(28) - (isLandscape() ? dp(232) : 0);
        int gap = dp(8);
        int size = (avail - gap * (cols - 1)) / cols;
        int tileH = Math.min(size, dp(120));
        for (int i = 0; i < tiles.size(); i += cols) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, tileH);
            rlp.bottomMargin = gap;
            row.setLayoutParams(rlp);
            for (int c = 0; c < cols; c++) {
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (c < cols - 1) clp.rightMargin = gap;
                if (i + c < tiles.size()) row.addView(tiles.get(i + c), clp);
                else row.addView(new View(this), clp);
            }
            grid.addView(row);
        }
        return grid;
    }

    // ---------------- sidebar (landscape)

    private View buildSidebar() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(surface);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.MATCH_PARENT);
        lp.rightMargin = dp(12);
        sv.setLayoutParams(lp);
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setPadding(dp(8), dp(8), dp(8), dp(8));
        Tab t = tab();
        String cur = t != null && t.dir != null ? t.dir.getAbsolutePath() : "";
        side.addView(makeText("PLACES", 12, fgSub));
        for (final FileOps.StorageLocation loc : FileOps.getQuickLocations()) {
            side.addView(sideRow(loc.label, cur.equals(loc.dir.getAbsolutePath()), new Runnable() {
                @Override public void run() { navigate(loc.dir); }
            }));
        }
        List<String> bms = FilesPrefs.bookmarks(this);
        if (!bms.isEmpty()) {
            TextView h = makeText("BOOKMARKS", 12, fgSub);
            h.setPadding(0, dp(12), 0, 0);
            side.addView(h);
            for (final String b : bms) {
                side.addView(sideRow(new File(b).getName(), cur.equals(b), new Runnable() {
                    @Override public void run() { navigate(new File(b)); }
                }));
            }
        }
        sv.addView(side);
        return sv;
    }

    private View sideRow(String label, boolean active, final Runnable r) {
        TextView row = makeText(label, 16, active ? onAccent : fg);
        row.setSingleLine(true);
        row.setEllipsize(TextUtils.TruncateAt.END);
        row.setBackgroundColor(active ? accent : 0);
        row.setPadding(dp(10), dp(9), dp(10), dp(9));
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { r.run(); }
        });
        return row;
    }

    // ---------------- browser

    private void buildBrowser(LinearLayout content) {
        final Tab t = tab();
        // Breadcrumbs
        if (t.dir != null && t.category == null && t.searchQuery == null) {
            HorizontalScrollView hsv = new HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.setBackgroundColor(surface);
            LinearLayout crumbs = new LinearLayout(this);
            crumbs.setOrientation(LinearLayout.HORIZONTAL);
            crumbs.setGravity(Gravity.CENTER_VERTICAL);
            crumbs.setPadding(dp(4), dp(4), dp(10), dp(4));
            crumbs.addView(glyphButton(MetroGlyphView.GLYPH_ARROW_UP, accent, 34, new Runnable() {
                @Override public void run() {
                    File p = t.dir.getParentFile();
                    if (p != null && p.canRead()) navigate(p);
                }
            }));
            List<File> chain = new ArrayList<File>();
            for (File f = t.dir; f != null; f = f.getParentFile()) chain.add(0, f);
            for (int i = 0; i < chain.size(); i++) {
                final File f = chain.get(i);
                String name = f.getParent() == null ? "/" : f.getName();
                TextView c = makeText(name, 15, i == chain.size() - 1 ? fg : fgSub);
                c.setPadding(dp(6), dp(6), dp(6), dp(6));
                c.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { navigate(f); }
                });
                crumbs.addView(c);
                if (i < chain.size() - 1 && i > 0) {
                    // separator after every element except root (which is "/")
                }
                if (i < chain.size() - 1 && f.getParent() != null) crumbs.addView(makeText("›", 15, fgSub));
            }
            hsv.addView(crumbs);
            final HorizontalScrollView scroller = hsv;
            hsv.post(new Runnable() { @Override public void run() { scroller.fullScroll(View.FOCUS_RIGHT); } });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.bottomMargin = dp(6);
            content.addView(hsv, clp);
        } else {
            String label = t.searchQuery != null
                    ? "search results for \"" + t.searchQuery + "\" in " + (t.dir != null ? t.dir.getAbsolutePath() : "storage")
                    : "all " + t.category + " on this device";
            TextView info = makeText(label, 13, fgSub);
            info.setPadding(dp(2), 0, 0, dp(6));
            content.addView(info);
        }

        // Filter
        EditText filter = new EditText(this);
        filter.setHint("filter this list");
        filter.setText(filterQuery);
        filter.setSingleLine(true);
        filter.setTextColor(fg);
        filter.setHintTextColor(fgSub);
        filter.setTypeface(MetroFonts.light(this));
        filter.setBackgroundColor(surface);
        filter.setPadding(dp(10), dp(6), dp(10), dp(6));
        filter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.bottomMargin = dp(6);
        filter.setLayoutParams(flp);
        filter.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                filterQuery = s.toString().trim();
                if (adapter != null) adapter.notifyDataSetChanged();
                refreshEmptyState();
            }
        });
        content.addView(filter);

        FrameLayout listHost = new FrameLayout(this);
        listHost.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        final boolean grid = FilesPrefs.gridView(this);
        adapter = new FileAdapter(grid);
        if (grid) {
            GridView gv = new GridView(this);
            int cell = dp(108);
            gv.setColumnWidth(cell);
            gv.setNumColumns(GridView.AUTO_FIT);
            gv.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
            gv.setHorizontalSpacing(dp(6));
            gv.setVerticalSpacing(dp(10));
            listView = gv;
        } else {
            ListView lv = new ListView(this);
            lv.setDivider(null);
            listView = lv;
        }
        listView.setFastScrollEnabled(true);
        listView.setCacheColorHint(0);
        listView.setSelector(new ColorDrawable(MetroTheme.withAlpha(accent, 60)));
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                List<File> vis = visibleItems();
                if (position >= vis.size()) return;
                onItemTap(vis.get(position));
            }
        });
        listView.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                List<File> vis = visibleItems();
                if (position >= vis.size() || pickMode) return false;
                File f = vis.get(position);
                if (selected.contains(f)) selected.remove(f); else selected.add(f);
                saveScroll();
                buildUi();
                return true;
            }
        });
        listHost.addView(listView);
        emptyTv = makeText("", 16, fgSub);
        emptyTv.setPadding(dp(4), dp(16), dp(4), 0);
        listHost.addView(emptyTv);
        content.addView(listHost);
        refreshEmptyState();
        if (t.scrollPos > 0) listView.setSelection(t.scrollPos);
    }

    private void refreshEmptyState() {
        if (emptyTv == null) return;
        if (loading && items.isEmpty()) {
            emptyTv.setText("loading...");
            emptyTv.setVisibility(View.VISIBLE);
        } else if (visibleItems().isEmpty()) {
            Tab t = tab();
            emptyTv.setText(filterQuery.length() > 0 ? "Nothing matches \"" + filterQuery + "\"."
                    : (t != null && t.dir != null && !t.dir.canRead() ? "This folder can't be read." : "This folder is empty."));
            emptyTv.setVisibility(View.VISIBLE);
        } else {
            emptyTv.setVisibility(View.GONE);
        }
    }

    private int typeColor(int type) {
        switch (type) {
            case FileOps.TYPE_FOLDER: return accent;
            case FileOps.TYPE_IMAGE: return 0xFF00ABA9;
            case FileOps.TYPE_VIDEO: return 0xFFE51400;
            case FileOps.TYPE_AUDIO: return 0xFFFA6800;
            case FileOps.TYPE_APK: return 0xFF60A917;
            case FileOps.TYPE_ARCHIVE: return 0xFFF0A30A;
            case FileOps.TYPE_DOC: return 0xFF0050EF;
            case FileOps.TYPE_TEXT: return 0xFF647687;
            default: return 0xFF555555;
        }
    }

    /** Recycling row / cell: [tile(glyph|ext, thumbnail, check)] name + meta. */
    private final class FileAdapter extends BaseAdapter {
        private final boolean grid;
        FileAdapter(boolean grid) { this.grid = grid; }

        @Override public int getCount() { return visibleItems().size(); }
        @Override public Object getItem(int i) { return visibleItems().get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View convert, ViewGroup parent) {
            Holder h;
            if (convert != null && convert.getTag() instanceof Holder) {
                h = (Holder) convert.getTag();
            } else {
                h = new Holder(grid);
                convert = h.root;
            }
            File f = visibleItems().get(i);
            int type = FileOps.typeOf(f);
            boolean sel = selected.contains(f);
            h.tile.setBackgroundColor(typeColor(type));
            if (type == FileOps.TYPE_FOLDER) {
                h.glyph.setVisibility(View.VISIBLE);
                h.glyph.setGlyph(MetroGlyphView.GLYPH_FOLDER, onAccent);
                h.ext.setVisibility(View.GONE);
            } else {
                h.glyph.setVisibility(View.GONE);
                String e = FileOps.extension(f);
                h.ext.setText(e.length() == 0 ? "file" : (e.length() > 4 ? e.substring(0, 4) : e));
                h.ext.setTextColor(MetroTheme.contrastTextColor(typeColor(type)));
                h.ext.setVisibility(View.VISIBLE);
            }
            if (ThumbnailLoader.hasThumbnail(type)) {
                h.thumb.setVisibility(View.VISIBLE);
                ThumbnailLoader.load(FileExplorerActivity.this, f, type, grid ? dp(96) : dp(48), h.thumb);
            } else {
                h.thumb.setTag(null);
                h.thumb.setImageDrawable(null);
            }
            h.check.setVisibility(sel ? View.VISIBLE : View.GONE);
            h.root.setBackgroundColor(sel ? MetroTheme.withAlpha(accent, 70) : 0);
            h.name.setText(f.getName());
            Tab t = tab();
            boolean showParent = t != null && (t.category != null || t.searchQuery != null);
            if (f.isDirectory()) {
                h.meta.setText(showParent ? f.getParent() : dateFmt.format(new Date(f.lastModified())));
            } else {
                h.meta.setText(FileOps.formatSize(f.length()) + "  •  "
                        + (showParent ? f.getParent() : dateFmt.format(new Date(f.lastModified()))));
            }
            return convert;
        }
    }

    private final class Holder {
        final LinearLayout root;
        final FrameLayout tile;
        final MetroGlyphView glyph;
        final TextView ext, name, meta;
        final ImageView thumb;
        final MetroGlyphView check;

        Holder(boolean grid) {
            root = new LinearLayout(FileExplorerActivity.this);
            root.setOrientation(grid ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            root.setGravity(grid ? Gravity.CENTER_HORIZONTAL : Gravity.CENTER_VERTICAL);
            root.setPadding(dp(4), dp(5), dp(4), dp(5));
            int ts = grid ? dp(96) : dp(48);
            tile = new FrameLayout(FileExplorerActivity.this);
            glyph = new MetroGlyphView(FileExplorerActivity.this, MetroGlyphView.GLYPH_FOLDER, onAccent);
            tile.addView(glyph, new FrameLayout.LayoutParams(ts * 2 / 3, ts * 2 / 3, Gravity.CENTER));
            ext = makeText("", grid ? 18 : 12, 0xFFFFFFFF);
            ext.setGravity(Gravity.CENTER);
            tile.addView(ext, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            thumb = new ImageView(FileExplorerActivity.this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.addView(thumb, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            check = new MetroGlyphView(FileExplorerActivity.this, MetroGlyphView.GLYPH_CHECK, onAccent);
            check.setBackgroundColor(accent);
            tile.addView(check, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP | Gravity.RIGHT));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ts, ts);
            if (!grid) tlp.rightMargin = dp(12);
            root.addView(tile, tlp);
            LinearLayout text = new LinearLayout(FileExplorerActivity.this);
            text.setOrientation(LinearLayout.VERTICAL);
            name = makeText("", grid ? 13 : 17, fg);
            meta = makeText("", 12, fgSub);
            if (grid) {
                name.setMaxLines(2);
                name.setGravity(Gravity.CENTER_HORIZONTAL);
                name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                name.setPadding(0, dp(4), 0, 0);
                meta.setVisibility(View.GONE);
                text.addView(name, new LinearLayout.LayoutParams(ts + dp(8), ViewGroup.LayoutParams.WRAP_CONTENT));
            } else {
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                meta.setSingleLine(true);
                meta.setEllipsize(TextUtils.TruncateAt.START);
                text.addView(name);
                text.addView(meta);
            }
            root.addView(text, grid ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            root.setTag(this);
        }
    }

    private View buildCommandBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(0, dp(8), 0, 0);
        if (!selected.isEmpty()) {
            final List<File> sel = new ArrayList<File>(selected);
            bar.addView(cmd("copy", false, new Runnable() { @Override public void run() { setClipboard(sel, false); } }));
            bar.addView(cmd("cut", false, new Runnable() { @Override public void run() { setClipboard(sel, true); } }));
            bar.addView(cmd("delete", false, new Runnable() { @Override public void run() { confirmDelete(sel); } }));
            bar.addView(cmd("share", false, new Runnable() { @Override public void run() { share(sel); } }));
            bar.addView(cmd("more", true, new Runnable() { @Override public void run() { showSelectionMenu(sel); } }));
            return bar;
        }
        if (pickMode) {
            bar.addView(cmd("cancel", false, new Runnable() { @Override public void run() { setResult(RESULT_CANCELED); finish(); } }));
            return bar;
        }
        final Tab t = tab();
        boolean isFolder = t.dir != null && t.category == null && t.searchQuery == null;
        if (!isLandscape()) {
            bar.addView(cmd("places", false, new Runnable() { @Override public void run() { showPlaces(); } }));
        }
        if (isFolder) {
            bar.addView(cmd("new", false, new Runnable() { @Override public void run() { showNewMenu(); } }));
            if (!clipboard.isEmpty()) {
                bar.addView(cmd((clipboardCut ? "move " : "paste ") + clipboard.size(), true, new Runnable() {
                    @Override public void run() { paste(); }
                }));
            }
            boolean bm = FilesPrefs.bookmarks(this).contains(t.dir.getAbsolutePath());
            bar.addView(cmd(bm ? "unbookmark" : "bookmark", false, new Runnable() {
                @Override public void run() {
                    boolean added = FilesPrefs.toggleBookmark(FileExplorerActivity.this, t.dir.getAbsolutePath());
                    toast(added ? "Bookmarked" : "Bookmark removed");
                    buildUi();
                }
            }));
        }
        bar.addView(cmd("sort", false, new Runnable() { @Override public void run() { showSortMenu(); } }));
        return bar;
    }

    private View cmd(String label, boolean primary, final Runnable r) {
        TextView tv = makeText(label, 14, primary ? onAccent : fg);
        tv.setBackgroundColor(primary ? accent : elevated);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setPadding(dp(8), dp(10), dp(8), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = dp(6);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { r.run(); }
        });
        return tv;
    }

    private MetroGlyphView glyphButton(int glyph, int color, int sizeDp, final Runnable r) {
        MetroGlyphView g = new MetroGlyphView(this, glyph, color);
        g.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        g.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { r.run(); }
        });
        return g;
    }

    // ------------------------------------------------------------------ actions

    private void onItemTap(File f) {
        if (!selected.isEmpty()) {
            if (selected.contains(f)) selected.remove(f); else selected.add(f);
            saveScroll();
            buildUi();
            return;
        }
        if (f.isDirectory()) {
            if (tab() != null && (tab().category != null || tab().searchQuery != null)) openTab(f, true);
            else navigate(f);
            return;
        }
        if (pickMode) {
            Intent result = new Intent();
            result.setDataAndType(Uri.fromFile(f), FileOps.getMimeType(f));
            result.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            setResult(RESULT_OK, result);
            finish();
            return;
        }
        openFile(f);
    }

    private void openFile(final File f) {
        int type = FileOps.typeOf(f);
        if (type == FileOps.TYPE_ARCHIVE && "zip".equals(FileOps.extension(f))) {
            new AlertDialog.Builder(this).setTitle(f.getName())
                    .setItems(new String[] { "extract here", "extract to folder...", "view contents", "open with..." },
                            new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            if (w == 0) extract(f, f.getParentFile());
                            else if (w == 1) extract(f, FileOps.uniqueTarget(new File(f.getParentFile(), f.getName().replaceAll("(?i)\\.zip$", ""))));
                            else if (w == 2) viewZip(f);
                            else openWith(f, "*/*");
                        }
                    }).show();
            return;
        }
        if (type == FileOps.TYPE_TEXT) {
            startActivity(new Intent(this, TextEditorActivity.class).setData(Uri.fromFile(f)));
            return;
        }
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(Uri.fromFile(f), FileOps.getMimeType(f));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(intent);
        } catch (Throwable t) {
            openAs(f);
        }
    }

    private void openWith(File f, String mime) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(Uri.fromFile(f), mime);
        try {
            startActivity(Intent.createChooser(intent, "Open " + f.getName() + " with"));
        } catch (Throwable t) {
            toast("No app can open this file");
        }
    }

    private void openAs(final File f) {
        new AlertDialog.Builder(this).setTitle("Open " + f.getName() + " as")
                .setItems(new String[] { "text", "image", "audio", "video", "other" }, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (w == 0) startActivity(new Intent(FileExplorerActivity.this, TextEditorActivity.class).setData(Uri.fromFile(f)));
                        else openWith(f, new String[] { "", "image/*", "audio/*", "video/*", "*/*" }[w]);
                    }
                }).show();
    }

    private void viewZip(File f) {
        List<String> entries = FileOps.listZip(f, 500);
        StringBuilder sb = new StringBuilder();
        for (String e : entries) sb.append(e).append('\n');
        if (entries.size() >= 500) sb.append("...");
        new AlertDialog.Builder(this).setTitle(f.getName() + " (" + entries.size() + " entries)")
                .setMessage(sb.length() > 0 ? sb.toString() : "Empty or unreadable archive")
                .setPositiveButton("OK", null).show();
    }

    private void setClipboard(List<File> files, boolean cut) {
        clipboard.clear();
        clipboard.addAll(files);
        clipboardCut = cut;
        selected.clear();
        toast((cut ? "Cut " : "Copied ") + files.size() + " item" + (files.size() == 1 ? "" : "s") + ". Open a folder and tap paste.");
        buildUi();
    }

    private void paste() {
        final Tab t = tab();
        if (t == null || t.dir == null) return;
        final File dest = t.dir;
        final List<File> src = new ArrayList<File>(clipboard);
        final boolean cut = clipboardCut;
        for (File f : src) {
            if (f.isDirectory() && (FileOps.canonical(dest) + "/").startsWith(FileOps.canonical(f) + "/")) {
                toast("Can't paste a folder into itself");
                return;
            }
        }
        runOperation(cut ? "Moving" : "Copying", new Operation() {
            @Override
            public String run(FileOps.Progress p) {
                long total = 0;
                for (File f : src) total += FileOps.sizeOf(f);
                long[] done = new long[1];
                int ok = 0;
                for (File f : src) {
                    if (p.isCancelled()) break;
                    File target = new File(dest, f.getName());
                    if (cut && FileOps.canonical(target).equals(FileOps.canonical(f))) { ok++; continue; }
                    target = FileOps.uniqueTarget(target);
                    boolean r = cut ? FileOps.move(f, target, p, done, total) : FileOps.copyRecursive(f, target, p, done, total);
                    if (r) ok++;
                }
                if (cut) main.post(new Runnable() { @Override public void run() { clipboard.clear(); } });
                return ok == src.size() ? null : (src.size() - ok) + " item(s) could not be " + (cut ? "moved" : "copied");
            }
        });
    }

    private void confirmDelete(final List<File> files) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), 0);
        final boolean binAvailable = FilesPrefs.useRecycleBin(this);
        final CheckBox perm = new CheckBox(this);
        perm.setText("Delete permanently (skip recycle bin)");
        perm.setChecked(!binAvailable);
        box.addView(perm);
        String what = files.size() == 1 ? files.get(0).getName() : files.size() + " items";
        new AlertDialog.Builder(this)
                .setTitle("Delete " + what + "?")
                .setView(box)
                .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        final boolean permanent = perm.isChecked();
                        runOperation("Deleting", new Operation() {
                            @Override public String run(FileOps.Progress p) {
                                int failed = 0;
                                for (File f : files) {
                                    if (p.isCancelled()) break;
                                    p.onProgress(f.getName(), 0, 0);
                                    boolean ok = !permanent && RecycleBin.trash(f);
                                    if (!ok) ok = FileOps.deleteRecursive(f);
                                    if (!ok) failed++;
                                }
                                return failed == 0 ? null : failed + " item(s) could not be deleted";
                            }
                        });
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void share(List<File> files) {
        ArrayList<Uri> uris = new ArrayList<Uri>();
        String mime = null;
        for (File f : files) {
            if (f.isDirectory()) continue;
            uris.add(Uri.fromFile(f));
            String m = FileOps.getMimeType(f);
            if (mime == null) mime = m;
            else if (!mime.equals(m)) {
                String a = mime.split("/")[0], b = m.split("/")[0];
                mime = a.equals(b) ? a + "/*" : "*/*";
            }
        }
        if (uris.isEmpty()) {
            toast("Folders can't be shared. Zip them first.");
            return;
        }
        Intent i;
        if (uris.size() == 1) {
            i = new Intent(Intent.ACTION_SEND);
            i.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        } else {
            i = new Intent(Intent.ACTION_SEND_MULTIPLE);
            i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        i.setType(mime);
        try { startActivity(Intent.createChooser(i, "Share")); } catch (Throwable ignored) {}
    }

    private void showSelectionMenu(final List<File> sel) {
        final List<String> labels = new ArrayList<String>();
        final List<Runnable> runs = new ArrayList<Runnable>();
        if (sel.size() == 1) {
            final File f = sel.get(0);
            labels.add("rename");
            runs.add(new Runnable() { @Override public void run() { rename(f); } });
            if (!f.isDirectory()) {
                labels.add("open with...");
                runs.add(new Runnable() { @Override public void run() { openAs(f); } });
            } else {
                labels.add("open in new tab");
                runs.add(new Runnable() { @Override public void run() { openTab(f, true); } });
                labels.add("bookmark");
                runs.add(new Runnable() { @Override public void run() {
                    FilesPrefs.toggleBookmark(FileExplorerActivity.this, f.getAbsolutePath());
                    selected.clear();
                    buildUi();
                } });
            }
            if ("zip".equals(FileOps.extension(f))) {
                labels.add("extract here");
                runs.add(new Runnable() { @Override public void run() { extract(f, f.getParentFile()); } });
            }
        }
        labels.add("compress to .zip");
        runs.add(new Runnable() { @Override public void run() { compress(sel); } });
        labels.add("copy to...");
        runs.add(new Runnable() { @Override public void run() { chooseDestination(sel, false); } });
        labels.add("move to...");
        runs.add(new Runnable() { @Override public void run() { chooseDestination(sel, true); } });
        labels.add("properties");
        runs.add(new Runnable() { @Override public void run() { properties(sel); } });
        new AlertDialog.Builder(this)
                .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { runs.get(w).run(); }
                }).show();
    }

    private void chooseDestination(final List<File> sel, final boolean move) {
        final List<FileOps.StorageLocation> locs = FileOps.getQuickLocations();
        final List<String> names = new ArrayList<String>();
        final List<File> dirs = new ArrayList<File>();
        for (FileOps.StorageLocation l : locs) { names.add(l.label); dirs.add(l.dir); }
        for (String b : FilesPrefs.bookmarks(this)) { names.add(b); dirs.add(new File(b)); }
        for (Tab t : tabs) {
            if (t.dir != null && t.category == null && t.searchQuery == null && !dirs.contains(t.dir)) {
                names.add("tab: " + t.dir.getAbsolutePath());
                dirs.add(t.dir);
            }
        }
        new AlertDialog.Builder(this).setTitle((move ? "Move" : "Copy") + " to")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        clipboard.clear();
                        clipboard.addAll(sel);
                        clipboardCut = move;
                        selected.clear();
                        Tab t = tab();
                        if (t == null) return;
                        File prev = t.dir;
                        String prevCat = t.category, prevQ = t.searchQuery;
                        List<File> prevRes = t.searchResults;
                        t.dir = dirs.get(w);
                        t.category = null;
                        t.searchQuery = null;
                        t.searchResults = null;
                        paste();
                        if (prevCat != null || prevQ != null) {
                            t.category = prevCat;
                            t.searchQuery = prevQ;
                            t.searchResults = prevRes;
                            t.dir = prev;
                        }
                    }
                }).show();
    }

    private void rename(final File f) {
        final EditText in = new EditText(this);
        in.setSingleLine(true);
        in.setText(f.getName());
        int dot = f.getName().lastIndexOf('.');
        in.setSelection(0, dot > 0 && !f.isDirectory() ? dot : f.getName().length());
        new AlertDialog.Builder(this).setTitle("Rename").setView(wrap(in))
                .setPositiveButton("Rename", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String n = in.getText().toString().trim();
                        if (n.length() == 0 || n.contains("/")) return;
                        File dst = new File(f.getParentFile(), n);
                        if (dst.exists() && !dst.getName().equalsIgnoreCase(f.getName())) {
                            toast(n + " already exists");
                            return;
                        }
                        toast(f.renameTo(dst) ? "Renamed" : "Rename failed");
                        selected.clear();
                        buildUi();
                        reload();
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    private void compress(final List<File> sel) {
        final Tab t = tab();
        final File dir = t != null && t.dir != null && t.category == null && t.searchQuery == null
                ? t.dir : sel.get(0).getParentFile();
        final EditText in = new EditText(this);
        in.setSingleLine(true);
        in.setText(sel.size() == 1 ? sel.get(0).getName() + ".zip" : "archive.zip");
        new AlertDialog.Builder(this).setTitle("Compress to").setView(wrap(in))
                .setPositiveButton("Zip", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String n = in.getText().toString().trim();
                        if (n.length() == 0) return;
                        if (!n.toLowerCase(Locale.US).endsWith(".zip")) n += ".zip";
                        final File out = FileOps.uniqueTarget(new File(dir, n));
                        runOperation("Compressing", new Operation() {
                            @Override public String run(FileOps.Progress p) {
                                return FileOps.zipFiles(sel, out, p) ? null : "Could not create " + out.getName();
                            }
                        });
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    private void extract(final File zip, final File dest) {
        runOperation("Extracting", new Operation() {
            @Override public String run(FileOps.Progress p) {
                return FileOps.unzipFile(zip, dest, p) ? null : "Could not extract " + zip.getName();
            }
        });
    }

    private void properties(final List<File> sel) {
        final AlertDialog dlg = new AlertDialog.Builder(this).setTitle(sel.size() == 1 ? sel.get(0).getName() : sel.size() + " items")
                .setMessage(propertiesText(sel, -1, -1)).setPositiveButton("OK", null).show();
        new Thread(new Runnable() {
            @Override public void run() {
                long size = 0;
                int count = 0;
                for (File f : sel) {
                    size += FileOps.sizeOf(f);
                    count += f.isDirectory() ? FileOps.countOf(f) - 1 : 1;
                }
                final long s = size;
                final int c = count;
                main.post(new Runnable() { @Override public void run() {
                    if (dlg.isShowing()) dlg.setMessage(propertiesText(sel, s, c));
                } });
            }
        }).start();
        selected.clear();
    }

    private String propertiesText(List<File> sel, long size, int count) {
        StringBuilder sb = new StringBuilder();
        if (sel.size() == 1) {
            File f = sel.get(0);
            sb.append("Location: ").append(f.getParent()).append('\n');
            sb.append("Type: ").append(f.isDirectory() ? "Folder" : FileOps.getMimeType(f)).append('\n');
            sb.append("Modified: ").append(dateFmt.format(new Date(f.lastModified()))).append('\n');
            sb.append("Permissions: ").append(f.canRead() ? "r" : "-").append(f.canWrite() ? "w" : "-")
                    .append(f.isHidden() ? "  (hidden)" : "").append('\n');
        }
        sb.append("Size: ").append(size < 0 ? "calculating..." : FileOps.formatSize(size) + " (" + size + " bytes)").append('\n');
        if (count >= 0) sb.append("Contains: ").append(count).append(" file(s)");
        return sb.toString();
    }

    private void showNewMenu() {
        new AlertDialog.Builder(this)
                .setItems(new String[] { "new folder", "new text file" }, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { createNew(w == 0); }
                }).show();
    }

    private void createNew(final boolean folder) {
        final Tab t = tab();
        if (t == null || t.dir == null) return;
        final EditText in = new EditText(this);
        in.setSingleLine(true);
        in.setHint(folder ? "Folder name" : "notes.txt");
        new AlertDialog.Builder(this).setTitle(folder ? "New folder" : "New text file").setView(wrap(in))
                .setPositiveButton("Create", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String n = in.getText().toString().trim();
                        if (n.length() == 0 || n.contains("/")) return;
                        if (!folder && n.indexOf('.') < 0) n += ".txt";
                        File f = new File(t.dir, n);
                        if (f.exists()) {
                            toast(n + " already exists");
                            return;
                        }
                        boolean ok;
                        try { ok = folder ? f.mkdirs() : f.createNewFile(); } catch (Throwable e) { ok = false; }
                        toast(ok ? "Created " + n : "Could not create " + n);
                        reload();
                        if (ok && !folder) startActivity(new Intent(FileExplorerActivity.this, TextEditorActivity.class).setData(Uri.fromFile(f)));
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    private void showPlaces() {
        final List<FileOps.StorageLocation> locs = FileOps.getQuickLocations();
        final List<String> names = new ArrayList<String>();
        final List<File> dirs = new ArrayList<File>();
        for (FileOps.StorageLocation l : locs) { names.add(l.label); dirs.add(l.dir); }
        for (String b : FilesPrefs.bookmarks(this)) { names.add("★ " + new File(b).getName()); dirs.add(new File(b)); }
        new AlertDialog.Builder(this).setTitle("Places")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { navigate(dirs.get(w)); }
                }).show();
    }

    private void showSortMenu() {
        final int mode = FilesPrefs.sortMode(this);
        final boolean desc = FilesPrefs.sortDescending(this);
        String[] opts = { "name", "date modified", "size", "type" };
        new AlertDialog.Builder(this).setTitle("Sort by (tap again to reverse)")
                .setSingleChoiceItems(opts, mode, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        boolean newDesc = w == mode ? !desc : (w == FilesPrefs.SORT_DATE || w == FilesPrefs.SORT_SIZE);
                        FilesPrefs.setSort(FileExplorerActivity.this, w, newDesc);
                        d.dismiss();
                        reload();
                    }
                }).show();
    }

    private void showMainMenu() {
        final boolean hidden = FilesPrefs.showHidden(this);
        final boolean bin = FilesPrefs.useRecycleBin(this);
        final List<String> labels = new ArrayList<String>();
        final List<Runnable> runs = new ArrayList<Runnable>();
        labels.add((hidden ? "hide" : "show") + " hidden files");
        runs.add(new Runnable() { @Override public void run() {
            FilesPrefs.setShowHidden(FileExplorerActivity.this, !hidden);
            reload();
        } });
        labels.add("recycle bin: " + (bin ? "on" : "off"));
        runs.add(new Runnable() { @Override public void run() {
            FilesPrefs.setUseRecycleBin(FileExplorerActivity.this, !bin);
            toast("Recycle bin " + (!bin ? "on" : "off"));
        } });
        if (!pickMode) {
            labels.add("open recycle bin");
            runs.add(new Runnable() { @Override public void run() { startActivity(new Intent(FileExplorerActivity.this, RecycleBinActivity.class)); } });
            labels.add("app manager");
            runs.add(new Runnable() { @Override public void run() { startActivity(new Intent(FileExplorerActivity.this, AppManagerActivity.class)); } });
            labels.add("remote access (FTP)");
            runs.add(new Runnable() { @Override public void run() { startActivity(new Intent(FileExplorerActivity.this, RemoteAccessActivity.class)); } });
        }
        labels.add("theme");
        runs.add(new Runnable() { @Override public void run() { startActivity(new Intent(FileExplorerActivity.this, FilesSettingsActivity.class)); } });
        new AlertDialog.Builder(this)
                .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { runs.get(w).run(); }
                }).show();
    }

    private void promptSearch() {
        final Tab t = tab();
        final File root = t != null && t.dir != null && t.category == null && t.searchQuery == null
                ? t.dir : Environment.getExternalStorageDirectory();
        final EditText in = new EditText(this);
        in.setSingleLine(true);
        in.setHint("file name contains...");
        new AlertDialog.Builder(this).setTitle("Search in " + (root.getName().length() > 0 ? root.getName() : "/"))
                .setView(wrap(in))
                .setPositiveButton("Search", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        final String q = in.getText().toString().trim();
                        if (q.length() == 0) return;
                        final boolean hidden = FilesPrefs.showHidden(FileExplorerActivity.this);
                        final List<File> results = new ArrayList<File>();
                        runOperation("Searching", new Operation() {
                            @Override public String run(FileOps.Progress p) {
                                results.addAll(FileOps.search(root, q, hidden, 2000, p));
                                main.post(new Runnable() { @Override public void run() {
                                    Tab st = new Tab();
                                    st.dir = root;
                                    st.searchQuery = q;
                                    st.searchResults = results;
                                    tabs.add(st);
                                    switchTab(tabs.size() - 1);
                                    if (results.isEmpty()) toast("No files found");
                                } });
                                return null;
                            }
                        });
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    // ------------------------------------------------------------------ background operations

    interface Operation {
        /** @return null on success, otherwise an error message. */
        String run(FileOps.Progress p);
    }

    @SuppressWarnings("deprecation")
    private void runOperation(String title, final Operation op) {
        final ProgressDialog pd = new ProgressDialog(this);
        pd.setTitle(title);
        pd.setMessage("Starting...");
        pd.setIndeterminate(true);
        pd.setCancelable(false);
        final boolean[] cancelled = { false };
        pd.setButton(DialogInterface.BUTTON_NEGATIVE, "Cancel", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) { cancelled[0] = true; }
        });
        pd.show();
        final FileOps.Progress progress = new FileOps.Progress() {
            long lastUi = 0;
            @Override
            public void onProgress(final String name, final long done, final long total) {
                long now = System.currentTimeMillis();
                if (now - lastUi < 150) return;
                lastUi = now;
                main.post(new Runnable() { @Override public void run() {
                    String m = name;
                    if (total > 0) m += "\n" + FileOps.formatSize(done) + " of " + FileOps.formatSize(total)
                            + "  (" + (done * 100 / total) + "%)";
                    pd.setMessage(m);
                } });
            }
            @Override public boolean isCancelled() { return cancelled[0]; }
        };
        new Thread(new Runnable() {
            @Override
            public void run() {
                String err;
                try {
                    err = op.run(progress);
                } catch (Throwable t) {
                    err = t.getMessage() != null ? t.getMessage() : t.toString();
                }
                final String error = cancelled[0] ? "Cancelled" : err;
                main.post(new Runnable() { @Override public void run() {
                    try { pd.dismiss(); } catch (Throwable ignored) {}
                    if (error != null) toast(error);
                    selected.clear();
                    categoryStats = null;
                    if (!isFinishing()) {
                        buildUi();
                        reload();
                    }
                } });
            }
        }, "files-op").start();
    }

    // ------------------------------------------------------------------ view helpers

    private View wrap(View v) {
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(18), dp(8), dp(18), dp(4));
        f.addView(v);
        if (v instanceof EditText) {
            ((EditText) v).setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            ((EditText) v).setTypeface(MetroFonts.light(this));
        }
        return f;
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
