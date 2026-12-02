package com.metrosuite.files;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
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

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Metro File Explorer for Android 4.2.2 (API 17):
 * - Portrait: WP8 Files (storage summary bar, breadcrumb path, search, sort, file actions)
 * - Landscape: Windows 8 Explorer (left Quick Access / Drives sidebar + right file browser + command bar)
 * - Supports Open, Copy/Cut/Paste, New Folder, Rename, Delete, ZIP/Unzip, Share, Properties
 */
public class FileExplorerActivity extends Activity {

    private static final int SORT_NAME = 0;
    private static final int SORT_DATE = 1;
    private static final int SORT_SIZE = 2;

    private File currentDir;
    private int sortMode = SORT_NAME;
    private String searchQuery = "";
    private File clipboardFile = null;
    private boolean clipboardCut = false;

    private LinearLayout fileListContainer;
    private TextView pathTv;
    private TextView storageTv;
    private TextView pasteBtn;
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());

    private final BroadcastReceiver themeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            buildUi();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        File ext = Environment.getExternalStorageDirectory();
        currentDir = (ext != null && ext.exists()) ? ext : new File("/");
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerReceiver(themeReceiver, new IntentFilter(FilesThemeReceiver.ACTION_FILES_REFRESH));
        buildUi();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(themeReceiver); } catch (Throwable ignored) {}
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        buildUi();
    }

    @Override
    public void onBackPressed() {
        File parent = currentDir != null ? currentDir.getParentFile() : null;
        if (parent != null && parent.canRead()) {
            navigateTo(parent);
            return;
        }
        super.onBackPressed();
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

    private void navigateTo(File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) return;
        currentDir = dir;
        searchQuery = "";
        buildUi();
    }

    private void buildUi() {
        final boolean landscape = isLandscape();
        final int bg = MetroTheme.getBackgroundColor(this);
        final int surface = MetroTheme.getSurfaceColor(this);
        final int elevated = MetroTheme.getElevatedSurfaceColor(this);
        final int fg = MetroTheme.getPrimaryTextColor(this);
        final int fgSub = MetroTheme.getSecondaryTextColor(this);
        final int accent = MetroTheme.getAccentColor(this);
        final int onAccent = MetroTheme.contrastTextColor(accent);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setPadding(dp(14), dp(12), dp(14), dp(10));

        // Top Bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView hdr = makeText("METRO FILE EXPLORER", 13, accent);
        hdr.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(hdr);

        TextView sortBtn = makeText("sort: " + sortLabel(), 14, fgSub);
        sortBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        sortBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sortMode = (sortMode + 1) % 3;
                buildUi();
            }
        });
        top.addView(sortBtn);

        TextView themeBtn = makeText("theme", 14, fgSub);
        themeBtn.setPadding(dp(10), dp(4), dp(4), dp(4));
        themeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(FileExplorerActivity.this, FilesSettingsActivity.class));
            }
        });
        top.addView(themeBtn);
        root.addView(top);

        // Storage Summary + Path Bar
        storageTv = makeText(FileOps.getStorageSummary(currentDir), 12, fgSub);
        storageTv.setPadding(0, dp(2), 0, dp(4));
        root.addView(storageTv);

        LinearLayout pathBar = new LinearLayout(this);
        pathBar.setOrientation(LinearLayout.HORIZONTAL);
        pathBar.setGravity(Gravity.CENTER_VERTICAL);
        pathBar.setBackgroundColor(surface);
        pathBar.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.bottomMargin = dp(8);
        pathBar.setLayoutParams(plp);

        TextView upBtn = makeText("up one level", 15, accent);
        upBtn.setPadding(0, 0, dp(14), 0);
        upBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                File p = currentDir.getParentFile();
                if (p != null && p.canRead()) navigateTo(p);
            }
        });
        pathBar.addView(upBtn);

        pathTv = makeText(currentDir.getAbsolutePath(), 15, fg);
        pathTv.setSingleLine(true);
        pathTv.setEllipsize(TextUtils.TruncateAt.START);
        pathTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pathBar.addView(pathTv);
        root.addView(pathBar);

        // Main Split Area (Sidebar in Landscape, full list in Portrait)
        LinearLayout main = new LinearLayout(this);
        main.setOrientation(landscape ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        main.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        if (landscape) {
            ScrollView sideScroll = new ScrollView(this);
            sideScroll.setBackgroundColor(surface);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(210), ViewGroup.LayoutParams.MATCH_PARENT);
            slp.rightMargin = dp(12);
            sideScroll.setLayoutParams(slp);

            LinearLayout side = new LinearLayout(this);
            side.setOrientation(LinearLayout.VERTICAL);
            side.setPadding(dp(10), dp(10), dp(10), dp(10));
            side.addView(makeText("QUICK ACCESS", 12, fgSub));
            for (final FileOps.StorageLocation loc : FileOps.getQuickLocations()) {
                boolean active = currentDir.getAbsolutePath().equals(loc.dir.getAbsolutePath());
                TextView row = makeText(loc.label, 16, active ? onAccent : fg);
                row.setBackgroundColor(active ? accent : 0x00000000);
                row.setPadding(dp(10), dp(9), dp(10), dp(9));
                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { navigateTo(loc.dir); }
                });
                side.addView(row);
            }
            sideScroll.addView(side);
            main.addView(sideScroll);
        }

        // Right/Main Pane: Search + File List
        LinearLayout rightPane = new LinearLayout(this);
        rightPane.setOrientation(LinearLayout.VERTICAL);
        rightPane.setLayoutParams(new LinearLayout.LayoutParams(
                landscape ? 0 : ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, landscape ? 1f : 0f));

        EditText search = new EditText(this);
        search.setHint("filter files in this folder");
        search.setText(searchQuery);
        search.setSingleLine(true);
        search.setTextColor(fg);
        search.setHintTextColor(fgSub);
        search.setTypeface(MetroFonts.light(this));
        search.setBackgroundColor(surface);
        search.setPadding(dp(10), dp(7), dp(10), dp(7));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.bottomMargin = dp(8);
        search.setLayoutParams(flp);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override
            public void afterTextChanged(Editable s) {
                searchQuery = s != null ? s.toString().trim() : "";
                populateFiles();
            }
        });
        rightPane.addView(search);

        ScrollView listScroll = new ScrollView(this);
        listScroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        fileListContainer = new LinearLayout(this);
        fileListContainer.setOrientation(LinearLayout.VERTICAL);
        listScroll.addView(fileListContainer);
        rightPane.addView(listScroll);

        main.addView(rightPane);
        root.addView(main);

        // Bottom Metro Command Bar
        LinearLayout cmdBar = new LinearLayout(this);
        cmdBar.setOrientation(LinearLayout.HORIZONTAL);
        cmdBar.setPadding(0, dp(8), 0, 0);

        if (!landscape) {
            TextView placesBtn = makeCmdBtn("places", elevated, fg);
            placesBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showQuickPlacesDialog(); }
            });
            cmdBar.addView(placesBtn);
            cmdBar.addView(makeGap(8));
        }

        TextView newFolderBtn = makeCmdBtn("+ folder", accent, onAccent);
        newFolderBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showNewFolderDialog(); }
        });
        cmdBar.addView(newFolderBtn);

        if (clipboardFile != null) {
            cmdBar.addView(makeGap(8));
            pasteBtn = makeCmdBtn((clipboardCut ? "move here: " : "paste: ") + clipboardFile.getName(),
                    accent, onAccent);
            pasteBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { performPaste(); }
            });
            cmdBar.addView(pasteBtn);
        }

        root.addView(cmdBar);
        setContentView(root);
        populateFiles();
    }

    private void populateFiles() {
        if (fileListContainer == null) return;
        fileListContainer.removeAllViews();

        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);

        File[] raw = currentDir.listFiles();
        if (raw == null || raw.length == 0) {
            fileListContainer.addView(makeText("Empty folder (or unreadable).", 16, fgSub));
            return;
        }

        String q = searchQuery.toLowerCase(Locale.getDefault());
        List<File> files = new ArrayList<File>();
        for (File f : raw) {
            if (q.length() > 0 && !f.getName().toLowerCase(Locale.getDefault()).contains(q)) continue;
            files.add(f);
        }

        Collections.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                if (sortMode == SORT_DATE) {
                    long d1 = b.lastModified(), d2 = a.lastModified();
                    return d1 < d2 ? -1 : (d1 > d2 ? 1 : 0);
                } else if (sortMode == SORT_SIZE) {
                    long s1 = b.length(), s2 = a.length();
                    return s1 < s2 ? -1 : (s1 > s2 ? 1 : 0);
                }
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });

        for (final File f : files) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundColor(surface);
            row.setPadding(dp(10), dp(8), dp(10), dp(8));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(4);
            row.setLayoutParams(rlp);

            // Flat Metro type badge square
            TextView badge = makeText(typeBadge(f), 12, f.isDirectory() ? onAccent : fg);
            badge.setBackgroundColor(f.isDirectory() ? accent : MetroTheme.getElevatedSurfaceColor(this));
            badge.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(42), dp(38));
            blp.rightMargin = dp(12);
            badge.setLayoutParams(blp);
            row.addView(badge);

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView nameTv = makeText(f.getName(), 17, fg);
            nameTv.setSingleLine(true);
            nameTv.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(nameTv);

            String meta = (f.isDirectory() ? "Folder" : FileOps.formatSize(f.length()))
                    + "   •   " + dateFmt.format(new Date(f.lastModified()));
            info.addView(makeText(meta, 12, fgSub));
            row.addView(info);

            TextView more = makeText("•••", 16, fgSub);
            more.setPadding(dp(10), dp(6), dp(6), dp(6));
            more.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showFileActionsDialog(f); }
            });
            row.addView(more);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (f.isDirectory()) {
                        navigateTo(f);
                    } else {
                        openFile(f);
                    }
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    showFileActionsDialog(f);
                    return true;
                }
            });
            fileListContainer.addView(row);
        }
    }

    private String typeBadge(File f) {
        if (f.isDirectory()) return "DIR";
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        if (dot >= 0 && dot < n.length() - 1) {
            String ext = n.substring(dot + 1).toUpperCase(Locale.US);
            return ext.length() > 4 ? ext.substring(0, 4) : ext;
        }
        return "FILE";
    }

    private void openFile(File f) {
        String mime = FileOps.getMimeType(f);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(Uri.fromFile(f), mime);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(this, "No app found to open " + f.getName(), Toast.LENGTH_SHORT).show();
        }
    }

    private void showFileActionsDialog(final File f) {
        final boolean isZip = !f.isDirectory() && f.getName().toLowerCase(Locale.US).endsWith(".zip");
        List<String> opts = new ArrayList<String>(Arrays.asList(
                "Open", "Copy", "Cut (Move)", "Rename", "Compress to .zip",
                isZip ? "Extract .zip here" : "Share", "Properties", "Delete"));
        new AlertDialog.Builder(this)
                .setTitle(f.getName())
                .setItems(opts.toArray(new String[opts.size()]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            if (f.isDirectory()) navigateTo(f); else openFile(f);
                        } else if (which == 1) {
                            clipboardFile = f; clipboardCut = false; buildUi();
                            Toast.makeText(FileExplorerActivity.this, "Copied " + f.getName(), Toast.LENGTH_SHORT).show();
                        } else if (which == 2) {
                            clipboardFile = f; clipboardCut = true; buildUi();
                            Toast.makeText(FileExplorerActivity.this, "Ready to move " + f.getName(), Toast.LENGTH_SHORT).show();
                        } else if (which == 3) {
                            showRenameDialog(f);
                        } else if (which == 4) {
                            File zipOut = new File(currentDir, f.getName() + ".zip");
                            boolean ok = FileOps.zipTarget(f, zipOut);
                            Toast.makeText(FileExplorerActivity.this, ok ? "Created " + zipOut.getName() : "Zip failed", Toast.LENGTH_SHORT).show();
                            buildUi();
                        } else if (which == 5) {
                            if (isZip) {
                                File dest = new File(currentDir, f.getName().replaceAll("(?i)\\.zip$", ""));
                                boolean ok = FileOps.unzipFile(f, dest);
                                Toast.makeText(FileExplorerActivity.this, ok ? "Extracted to " + dest.getName() : "Unzip failed", Toast.LENGTH_SHORT).show();
                                buildUi();
                            } else {
                                Intent share = new Intent(Intent.ACTION_SEND);
                                share.setType(FileOps.getMimeType(f));
                                share.putExtra(Intent.EXTRA_STREAM, Uri.fromFile(f));
                                try { startActivity(Intent.createChooser(share, "Share")); } catch (Throwable ignored) {}
                            }
                        } else if (which == 6) {
                            showPropertiesDialog(f);
                        } else if (which == 7) {
                            confirmDelete(f);
                        }
                    }
                }).show();
    }

    private void showQuickPlacesDialog() {
        final List<FileOps.StorageLocation> locs = FileOps.getQuickLocations();
        String[] labels = new String[locs.size()];
        for (int i = 0; i < locs.size(); i++) labels[i] = locs.get(i).label;
        new AlertDialog.Builder(this)
                .setTitle("Quick Access")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { navigateTo(locs.get(w).dir); }
                }).show();
    }

    private void showNewFolderDialog() {
        final EditText input = new EditText(this);
        input.setHint("Folder name");
        input.setTypeface(MetroFonts.light(this));
        new AlertDialog.Builder(this)
                .setTitle("New Folder")
                .setView(input)
                .setPositiveButton("Create", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String name = input.getText().toString().trim();
                        if (name.length() == 0) return;
                        boolean ok = new File(currentDir, name).mkdirs();
                        Toast.makeText(FileExplorerActivity.this, ok ? "Folder created" : "Could not create folder", Toast.LENGTH_SHORT).show();
                        buildUi();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showRenameDialog(final File f) {
        final EditText input = new EditText(this);
        input.setText(f.getName());
        input.setTypeface(MetroFonts.light(this));
        new AlertDialog.Builder(this)
                .setTitle("Rename")
                .setView(input)
                .setPositiveButton("Rename", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String n = input.getText().toString().trim();
                        if (n.length() == 0) return;
                        boolean ok = f.renameTo(new File(f.getParentFile(), n));
                        Toast.makeText(FileExplorerActivity.this, ok ? "Renamed" : "Rename failed", Toast.LENGTH_SHORT).show();
                        buildUi();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void performPaste() {
        if (clipboardFile == null || !clipboardFile.exists()) {
            clipboardFile = null;
            buildUi();
            return;
        }
        File dst = new File(currentDir, clipboardFile.getName());
        boolean ok;
        if (clipboardCut) {
            ok = clipboardFile.renameTo(dst);
            if (!ok) {
                ok = FileOps.copyRecursive(clipboardFile, dst) && FileOps.deleteRecursive(clipboardFile);
            }
        } else {
            ok = FileOps.copyRecursive(clipboardFile, dst);
        }
        Toast.makeText(this, ok ? "Done" : "Paste failed", Toast.LENGTH_SHORT).show();
        clipboardFile = null;
        clipboardCut = false;
        buildUi();
    }

    private void showPropertiesDialog(File f) {
        String msg = "Name: " + f.getName()
                + "\nPath: " + f.getAbsolutePath()
                + "\nType: " + (f.isDirectory() ? "Directory" : FileOps.getMimeType(f))
                + "\nSize: " + FileOps.formatSize(f.length())
                + "\nModified: " + dateFmt.format(new Date(f.lastModified()))
                + "\nReadable: " + f.canRead() + "  Writable: " + f.canWrite();
        new AlertDialog.Builder(this).setTitle("Properties").setMessage(msg).setPositiveButton("OK", null).show();
    }

    private void confirmDelete(final File f) {
        new AlertDialog.Builder(this)
                .setTitle("Delete " + f.getName() + "?")
                .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        boolean ok = FileOps.deleteRecursive(f);
                        Toast.makeText(FileExplorerActivity.this, ok ? "Deleted" : "Delete failed", Toast.LENGTH_SHORT).show();
                        buildUi();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private String sortLabel() {
        if (sortMode == SORT_DATE) return "date";
        if (sortMode == SORT_SIZE) return "size";
        return "name";
    }

    private View makeGap(int dpVal) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(dpVal), 1));
        return v;
    }

    private TextView makeCmdBtn(String text, int bg, int fg) {
        TextView tv = makeText(text, 15, fg);
        tv.setBackgroundColor(bg);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(14), dp(10), dp(14), dp(10));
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
