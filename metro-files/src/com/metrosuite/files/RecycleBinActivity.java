package com.metrosuite.files;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroGlyphView;
import com.metrosuite.theme.MetroTheme;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** ES-style recycle bin: restore or permanently delete trashed files, or empty the bin. */
public class RecycleBinActivity extends Activity {

    private final Handler main = new Handler(Looper.getMainLooper());
    private List<RecycleBin.Entry> entries = new ArrayList<RecycleBin.Entry>();
    private BaseAdapter adapter;
    private TextView summary;
    private final SimpleDateFormat fmt = new SimpleDateFormat("MMM d, HH:mm", Locale.getDefault());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        reload();
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void reload() {
        new Thread(new Runnable() {
            @Override public void run() {
                final List<RecycleBin.Entry> list = RecycleBin.list();
                long total = 0;
                for (RecycleBin.Entry e : list) total += FileOps.sizeOf(e.trashFile);
                final long t = total;
                main.post(new Runnable() { @Override public void run() {
                    entries = list;
                    adapter.notifyDataSetChanged();
                    summary.setText(list.isEmpty() ? "The recycle bin is empty."
                            : list.size() + " item(s), " + FileOps.formatSize(t) + ". Tap an item to restore it.");
                } });
            }
        }).start();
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
        TextView hdr = makeText("METRO FILES", 13, accent);
        hdr.setPadding(dp(8), 0, 0, 0);
        top.addView(hdr);
        root.addView(top);
        root.addView(makeText("recycle bin", 40, fg));
        summary = makeText("loading...", 14, fgSub);
        summary.setPadding(0, 0, 0, dp(10));
        root.addView(summary);

        ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setCacheColorHint(0);
        lv.setSelector(new ColorDrawable(MetroTheme.withAlpha(accent, 60)));
        adapter = new BaseAdapter() {
            @Override public int getCount() { return entries.size(); }
            @Override public Object getItem(int i) { return entries.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View convert, ViewGroup parent) {
                LinearLayout row = new LinearLayout(RecycleBinActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(4), dp(8), dp(4), dp(8));
                RecycleBin.Entry e = entries.get(i);
                TextView n = makeText(e.name(), 18, fg);
                n.setSingleLine(true);
                n.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                row.addView(n);
                TextView m = makeText("deleted " + fmt.format(new Date(e.deletedAt)) + "  •  from " + e.originalPath, 12, fgSub);
                m.setSingleLine(true);
                m.setEllipsize(TextUtils.TruncateAt.START);
                row.addView(m);
                return row;
            }
        };
        lv.setAdapter(adapter);
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                final RecycleBin.Entry e = entries.get(pos);
                new AlertDialog.Builder(RecycleBinActivity.this).setTitle(e.name())
                        .setItems(new String[] { "restore to " + e.originalPath, "delete permanently" },
                                new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                boolean ok = w == 0 ? RecycleBin.restore(e) : RecycleBin.purge(e);
                                Toast.makeText(RecycleBinActivity.this, ok ? (w == 0 ? "Restored" : "Deleted") : "Failed",
                                        Toast.LENGTH_SHORT).show();
                                reload();
                            }
                        }).show();
            }
        });
        root.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bar = new LinearLayout(this);
        bar.setPadding(0, dp(8), 0, 0);
        TextView restoreAll = makeText("restore all", 15, fg);
        restoreAll.setBackgroundColor(MetroTheme.getElevatedSurfaceColor(this));
        restoreAll.setGravity(Gravity.CENTER);
        restoreAll.setPadding(dp(10), dp(10), dp(10), dp(10));
        restoreAll.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                for (RecycleBin.Entry e : new ArrayList<RecycleBin.Entry>(entries)) RecycleBin.restore(e);
                reload();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = dp(8);
        bar.addView(restoreAll, lp);
        TextView empty = makeText("empty recycle bin", 15, 0xFFFFFFFF);
        empty.setBackgroundColor(0xFFA20025);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(10), dp(10), dp(10), dp(10));
        empty.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (entries.isEmpty()) return;
                new AlertDialog.Builder(RecycleBinActivity.this).setTitle("Permanently delete " + entries.size() + " item(s)?")
                        .setPositiveButton("Empty", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                summary.setText("emptying...");
                                new Thread(new Runnable() { @Override public void run() {
                                    RecycleBin.empty();
                                    main.post(new Runnable() { @Override public void run() { reload(); } });
                                } }).start();
                            }
                        }).setNegativeButton("Cancel", null).show();
            }
        });
        bar.addView(empty, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar);
        setContentView(root);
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
