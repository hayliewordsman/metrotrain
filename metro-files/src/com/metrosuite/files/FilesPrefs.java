package com.metrosuite.files;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** Persistent Metro Files settings: view mode, sort, hidden files, bookmarks, FTP server. */
public final class FilesPrefs {

    public static final int SORT_NAME = 0;
    public static final int SORT_DATE = 1;
    public static final int SORT_SIZE = 2;
    public static final int SORT_TYPE = 3;

    private static final String PREFS = "metro_files_prefs";

    private FilesPrefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean showHidden(Context c) { return sp(c).getBoolean("show_hidden", false); }
    public static void setShowHidden(Context c, boolean v) { sp(c).edit().putBoolean("show_hidden", v).apply(); }

    public static boolean gridView(Context c) { return sp(c).getBoolean("grid_view", false); }
    public static void setGridView(Context c, boolean v) { sp(c).edit().putBoolean("grid_view", v).apply(); }

    public static int sortMode(Context c) { return sp(c).getInt("sort_mode", SORT_NAME); }
    public static boolean sortDescending(Context c) { return sp(c).getBoolean("sort_desc", false); }
    public static void setSort(Context c, int mode, boolean desc) {
        sp(c).edit().putInt("sort_mode", mode).putBoolean("sort_desc", desc).apply();
    }

    public static boolean useRecycleBin(Context c) { return sp(c).getBoolean("recycle_bin", true); }
    public static void setUseRecycleBin(Context c, boolean v) { sp(c).edit().putBoolean("recycle_bin", v).apply(); }

    public static List<String> bookmarks(Context c) {
        String raw = sp(c).getString("bookmarks", "");
        List<String> out = new ArrayList<String>();
        for (String s : raw.split("\n")) if (s.trim().length() > 0) out.add(s.trim());
        return out;
    }

    public static void setBookmarks(Context c, List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String s : list) sb.append(s).append('\n');
        sp(c).edit().putString("bookmarks", sb.toString()).apply();
    }

    public static boolean toggleBookmark(Context c, String path) {
        List<String> b = bookmarks(c);
        boolean added;
        if (b.contains(path)) {
            b.remove(path);
            added = false;
        } else {
            b.add(path);
            added = true;
        }
        setBookmarks(c, b);
        return added;
    }

    // FTP remote access
    public static int ftpPort(Context c) { return sp(c).getInt("ftp_port", 2121); }
    public static String ftpUser(Context c) { return sp(c).getString("ftp_user", ""); }
    public static String ftpPassword(Context c) { return sp(c).getString("ftp_pass", ""); }
    public static boolean ftpReadOnly(Context c) { return sp(c).getBoolean("ftp_read_only", false); }
    public static void setFtp(Context c, int port, String user, String pass, boolean readOnly) {
        sp(c).edit().putInt("ftp_port", port).putString("ftp_user", user).putString("ftp_pass", pass)
                .putBoolean("ftp_read_only", readOnly).apply();
    }
}
