package com.metrosuite.files;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroGlyphView;
import com.metrosuite.theme.MetroTheme;

import java.io.File;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * ES-style App Manager: list installed apps (user / system / backed up), back up APKs to
 * /sdcard/MetroBackups/Apps, uninstall, open, share the APK, or jump to the system app info page.
 */
public class AppManagerActivity extends Activity {

    private static final int VIEW_USER = 0, VIEW_SYSTEM = 1, VIEW_BACKUPS = 2;
    private static final String[] VIEW_LABELS = { "user", "system", "backups" };

    private static final class AppRow {
        String label, pkg, version;
        long size;
        File apk;
        ApplicationInfo info;
    }

    private int view = VIEW_USER;
    private final Handler main = new Handler(Looper.getMainLooper());
    private List<AppRow> rows = new ArrayList<AppRow>();
    private BaseAdapter adapter;
    private TextView summary;
    private LinearLayout pivot;
    private int loadGen = 0;
    private final LruCache<String, Drawable> icons = new LruCache<String, Drawable>(200);

    public static File backupDir() {
        return new File(Environment.getExternalStorageDirectory(), "MetroBackups/Apps");
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload(); // refresh after uninstall / install
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void reload() {
        final int gen = ++loadGen;
        summary.setText("loading...");
        final int v = view;
        new Thread(new Runnable() {
            @Override public void run() {
                final List<AppRow> list = v == VIEW_BACKUPS ? loadBackups() : loadInstalled(v == VIEW_SYSTEM);
                main.post(new Runnable() { @Override public void run() {
                    if (gen != loadGen) return;
                    rows = list;
                    adapter.notifyDataSetChanged();
                    long total = 0;
                    for (AppRow r : list) total += r.size;
                    summary.setText(list.size() + " apps  •  " + FileOps.formatSize(total)
                            + (v == VIEW_BACKUPS ? "  •  " + backupDir().getAbsolutePath() : ""));
                } });
            }
        }).start();
    }

    private List<AppRow> loadInstalled(boolean system) {
        PackageManager pm = getPackageManager();
        List<AppRow> out = new ArrayList<AppRow>();
        for (PackageInfo pi : pm.getInstalledPackages(0)) {
            ApplicationInfo ai = pi.applicationInfo;
            if (ai == null) continue;
            boolean isSystem = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            if (isSystem != system) continue;
            AppRow r = new AppRow();
            r.info = ai;
            r.pkg = pi.packageName;
            r.label = String.valueOf(ai.loadLabel(pm));
            r.version = pi.versionName != null ? pi.versionName : String.valueOf(pi.versionCode);
            r.apk = new File(ai.publicSourceDir != null ? ai.publicSourceDir : ai.sourceDir);
            r.size = r.apk.length();
            out.add(r);
        }
        sortByLabel(out);
        return out;
    }

    private List<AppRow> loadBackups() {
        PackageManager pm = getPackageManager();
        List<AppRow> out = new ArrayList<AppRow>();
        File[] files = backupDir().listFiles();
        if (files == null) return out;
        for (File f : files) {
            if (!f.getName().toLowerCase(Locale.US).endsWith(".apk")) continue;
            AppRow r = new AppRow();
            r.apk = f;
            r.size = f.length();
            r.label = f.getName();
            r.version = "";
            PackageInfo pi = pm.getPackageArchiveInfo(f.getAbsolutePath(), 0);
            if (pi != null && pi.applicationInfo != null) {
                pi.applicationInfo.sourceDir = f.getAbsolutePath();
                pi.applicationInfo.publicSourceDir = f.getAbsolutePath();
                r.info = pi.applicationInfo;
                r.pkg = pi.packageName;
                r.label = String.valueOf(pi.applicationInfo.loadLabel(pm));
                r.version = pi.versionName != null ? pi.versionName : "";
            }
            out.add(r);
        }
        sortByLabel(out);
        return out;
    }

    private static void sortByLabel(List<AppRow> list) {
        final Collator c = Collator.getInstance(Locale.getDefault());
        Collections.sort(list, new Comparator<AppRow>() {
            @Override public int compare(AppRow a, AppRow b) { return c.compare(a.label, b.label); }
        });
    }

    private void buildUi() {
        final int fg = MetroTheme.getPrimaryTextColor(this);
        final int fgSub = MetroTheme.getSecondaryTextColor(this);
        final int accent = MetroTheme.getAccentColor(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(MetroTheme.getBackgroundColor(this));
        root.setPadding(dp(16), dp(10), dp(16), dp(10));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        MetroGlyphView back = new MetroGlyphView(this, MetroGlyphView.GLYPH_BACK, fg);
        back.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        top.addView(back);
        TextView hdr = makeText("APP MANAGER", 13, accent);
        hdr.setPadding(dp(8), 0, 0, 0);
        top.addView(hdr);
        root.addView(top);

        pivot = new LinearLayout(this);
        pivot.setPadding(0, dp(4), 0, dp(2));
        root.addView(pivot);
        renderPivot();
        summary = makeText("", 13, fgSub);
        summary.setSingleLine(true);
        summary.setEllipsize(TextUtils.TruncateAt.END);
        summary.setPadding(0, 0, 0, dp(8));
        root.addView(summary);

        ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setCacheColorHint(0);
        lv.setFastScrollEnabled(true);
        lv.setSelector(new ColorDrawable(MetroTheme.withAlpha(accent, 60)));
        adapter = new BaseAdapter() {
            @Override public int getCount() { return rows.size(); }
            @Override public Object getItem(int i) { return rows.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View convert, ViewGroup parent) {
                LinearLayout row;
                ImageView icon;
                TextView name, meta;
                if (convert instanceof LinearLayout) {
                    row = (LinearLayout) convert;
                    icon = (ImageView) ((FrameLayout) row.getChildAt(0)).getChildAt(0);
                    LinearLayout col = (LinearLayout) row.getChildAt(1);
                    name = (TextView) col.getChildAt(0);
                    meta = (TextView) col.getChildAt(1);
                } else {
                    row = new LinearLayout(AppManagerActivity.this);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(4), dp(6), dp(4), dp(6));
                    FrameLayout tile = new FrameLayout(AppManagerActivity.this);
                    tile.setBackgroundColor(accent);
                    icon = new ImageView(AppManagerActivity.this);
                    icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    tile.addView(icon, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(46), dp(46));
                    tlp.rightMargin = dp(12);
                    row.addView(tile, tlp);
                    LinearLayout col = new LinearLayout(AppManagerActivity.this);
                    col.setOrientation(LinearLayout.VERTICAL);
                    name = makeText("", 18, fg);
                    name.setSingleLine(true);
                    name.setEllipsize(TextUtils.TruncateAt.END);
                    meta = makeText("", 12, fgSub);
                    meta.setSingleLine(true);
                    meta.setEllipsize(TextUtils.TruncateAt.END);
                    col.addView(name);
                    col.addView(meta);
                    row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                }
                AppRow r = rows.get(i);
                name.setText(r.label);
                meta.setText((r.version.length() > 0 ? "v" + r.version + "  •  " : "") + FileOps.formatSize(r.size)
                        + (r.pkg != null ? "  •  " + r.pkg : ""));
                loadIcon(r, icon);
                return row;
            }
        };
        lv.setAdapter(adapter);
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { showActions(rows.get(pos)); }
        });
        root.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView backupAll = makeText("back up all user apps", 15, MetroTheme.contrastTextColor(accent));
        backupAll.setBackgroundColor(accent);
        backupAll.setGravity(Gravity.CENTER);
        backupAll.setPadding(dp(10), dp(11), dp(10), dp(11));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(8);
        backupAll.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                List<AppRow> all = view == VIEW_USER ? rows : loadInstalled(false);
                backup(new ArrayList<AppRow>(all));
            }
        });
        root.addView(backupAll, blp);
        setContentView(root);
    }

    private void renderPivot() {
        pivot.removeAllViews();
        int fg = MetroTheme.getPrimaryTextColor(this);
        for (int i = 0; i < VIEW_LABELS.length; i++) {
            final int idx = i;
            TextView t = makeText(VIEW_LABELS[i], 30, i == view ? fg : MetroTheme.withAlpha(fg, 100));
            t.setPadding(0, 0, dp(22), 0);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    view = idx;
                    rows = new ArrayList<AppRow>();
                    adapter.notifyDataSetChanged();
                    renderPivot();
                    reload();
                }
            });
            pivot.addView(t);
        }
    }

    private void loadIcon(final AppRow r, final ImageView iv) {
        final String key = r.apk.getAbsolutePath();
        iv.setTag(key);
        Drawable cached = icons.get(key);
        if (cached != null) {
            iv.setImageDrawable(cached.getConstantState() != null ? cached.getConstantState().newDrawable() : cached);
            return;
        }
        iv.setImageDrawable(null);
        if (r.info == null) return;
        new Thread(new Runnable() {
            @Override public void run() {
                final Drawable d;
                try { d = r.info.loadIcon(getPackageManager()); } catch (Throwable t) { return; }
                if (d == null) return;
                icons.put(key, d);
                main.post(new Runnable() { @Override public void run() {
                    if (key.equals(iv.getTag())) {
                        iv.setImageDrawable(d.getConstantState() != null ? d.getConstantState().newDrawable() : d);
                    }
                } });
            }
        }).start();
    }

    private void showActions(final AppRow r) {
        final List<String> labels = new ArrayList<String>();
        final List<Runnable> runs = new ArrayList<Runnable>();
        if (view == VIEW_BACKUPS) {
            labels.add("install");
            runs.add(new Runnable() { @Override public void run() { install(r.apk); } });
            labels.add("share APK");
            runs.add(new Runnable() { @Override public void run() { shareApk(r); } });
            labels.add("delete backup");
            runs.add(new Runnable() { @Override public void run() {
                Toast.makeText(AppManagerActivity.this, r.apk.delete() ? "Deleted" : "Delete failed", Toast.LENGTH_SHORT).show();
                reload();
            } });
        } else {
            final Intent launch = getPackageManager().getLaunchIntentForPackage(r.pkg);
            if (launch != null) {
                labels.add("open");
                runs.add(new Runnable() { @Override public void run() { startActivity(launch); } });
            }
            labels.add("back up APK");
            runs.add(new Runnable() { @Override public void run() {
                List<AppRow> one = new ArrayList<AppRow>();
                one.add(r);
                backup(one);
            } });
            labels.add("share APK");
            runs.add(new Runnable() { @Override public void run() { shareApk(r); } });
            labels.add("uninstall");
            runs.add(new Runnable() { @Override public void run() {
                startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + r.pkg)));
            } });
            labels.add("app info");
            runs.add(new Runnable() { @Override public void run() {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + r.pkg)));
            } });
            labels.add("show APK in files");
            runs.add(new Runnable() { @Override public void run() {
                startActivity(new Intent(AppManagerActivity.this, FileExplorerActivity.class)
                        .setData(Uri.fromFile(r.apk.getParentFile())));
            } });
        }
        new AlertDialog.Builder(this).setTitle(r.label)
                .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { runs.get(w).run(); }
                }).show();
    }

    private void install(File apk) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(Uri.fromFile(apk), "application/vnd.android.package-archive");
        try { startActivity(i); } catch (Throwable t) {
            Toast.makeText(this, "No installer available", Toast.LENGTH_SHORT).show();
        }
    }

    private void shareApk(AppRow r) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("application/vnd.android.package-archive");
        i.putExtra(Intent.EXTRA_STREAM, Uri.fromFile(r.apk));
        try { startActivity(Intent.createChooser(i, "Share " + r.label)); } catch (Throwable ignored) {}
    }

    @SuppressWarnings("deprecation")
    private void backup(final List<AppRow> apps) {
        final ProgressDialog pd = new ProgressDialog(this);
        pd.setTitle("Backing up");
        pd.setMax(apps.size());
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setCancelable(false);
        pd.show();
        new Thread(new Runnable() {
            @Override public void run() {
                File dir = backupDir();
                dir.mkdirs();
                int ok = 0;
                for (int i = 0; i < apps.size(); i++) {
                    AppRow r = apps.get(i);
                    final int n = i;
                    final String label = r.label;
                    main.post(new Runnable() { @Override public void run() { pd.setMessage(label); pd.setProgress(n); } });
                    String safe = (r.label + "_" + r.version).replaceAll("[^A-Za-z0-9._ -]", "_");
                    File dst = new File(dir, safe + ".apk");
                    if (dst.exists() && dst.length() == r.apk.length()) { ok++; continue; }
                    if (FileOps.copyRecursive(r.apk, dst)) ok++;
                }
                final int done = ok;
                main.post(new Runnable() { @Override public void run() {
                    try { pd.dismiss(); } catch (Throwable ignored) {}
                    Toast.makeText(AppManagerActivity.this, "Backed up " + done + " of " + apps.size() + " to "
                            + backupDir().getAbsolutePath(), Toast.LENGTH_LONG).show();
                    if (view == VIEW_BACKUPS) reload();
                } });
            }
        }).start();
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
