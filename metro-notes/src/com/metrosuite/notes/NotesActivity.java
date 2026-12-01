package com.metrosuite.notes;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Paint;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Metro Notes for Android 4.2.2 tablets.
 * Portrait: Windows Phone 8 note list + full-screen note/checklist editor.
 * Landscape: Windows 8 two-pane list + live editor.
 */
public class NotesActivity extends Activity {

    private List<NoteStore.Note> notes = new ArrayList<NoteStore.Note>();
    private String selectedNoteId = null;
    private boolean portraitEditing = false;
    private String searchQuery = "";
    private boolean suppressWatcher = false;

    private LinearLayout listContainer;
    private LinearLayout editorHost;
    private EditText titleEdit;
    private EditText bodyEdit;

    private final SimpleDateFormat dateFmt = new SimpleDateFormat("MMM d, HH:mm", Locale.getDefault());

    private final BroadcastReceiver themeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            rebuildUi();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        notes = NoteStore.loadAll(this);
        handleIncomingShare(getIntent());
        if (selectedNoteId == null && !notes.isEmpty()) {
            selectedNoteId = notes.get(0).id;
        }
        registerReceiver(themeReceiver, new IntentFilter(NotesThemeReceiver.ACTION_NOTES_REFRESH));
        rebuildUi();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIncomingShare(intent);
        rebuildUi();
    }

    private void handleIncomingShare(Intent intent) {
        if (intent != null && Intent.ACTION_SEND.equals(intent.getAction())) {
            String text = intent.getStringExtra(Intent.EXTRA_TEXT);
            String subj = intent.getStringExtra(Intent.EXTRA_SUBJECT);
            if (text != null && text.trim().length() > 0) {
                NoteStore.Note n = NoteStore.createNew(this,
                        subj != null ? subj : "Shared Note", text, false);
                notes = NoteStore.loadAll(this);
                selectedNoteId = n.id;
                portraitEditing = true;
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        notes = NoteStore.loadAll(this);
        rebuildUi();
    }

    @Override
    protected void onPause() {
        super.onPause();
        persistCurrentEditor();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(themeReceiver); } catch (Throwable ignored) {}
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        persistCurrentEditor();
        rebuildUi();
    }

    @Override
    public void onBackPressed() {
        if (!isLandscape() && portraitEditing) {
            persistCurrentEditor();
            portraitEditing = false;
            rebuildUi();
            return;
        }
        super.onBackPressed();
    }

    private boolean isLandscape() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private NoteStore.Note findSelected() {
        if (selectedNoteId != null) {
            for (NoteStore.Note n : notes) {
                if (n.id.equals(selectedNoteId)) return n;
            }
        }
        return notes.isEmpty() ? null : notes.get(0);
    }

    private void persistCurrentEditor() {
        NoteStore.Note cur = findSelected();
        if (cur == null) return;
        boolean changed = false;
        if (titleEdit != null) {
            String t = titleEdit.getText().toString();
            if (!t.equals(cur.title)) {
                cur.title = t;
                changed = true;
            }
        }
        if (bodyEdit != null && !cur.checklist) {
            String b = bodyEdit.getText().toString();
            if (!b.equals(cur.body)) {
                cur.body = b;
                changed = true;
            }
        }
        if (changed) {
            cur.updatedAt = System.currentTimeMillis();
            NoteStore.upsert(this, cur);
            notes = NoteStore.loadAll(this);
        }
    }

    private void rebuildUi() {
        int bg = MetroTheme.getBackgroundColor(this);
        int surface = MetroTheme.getSurfaceColor(this);
        int elevated = MetroTheme.getElevatedSurfaceColor(this);
        int divider = MetroTheme.getDividerColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);

        titleEdit = null;
        bodyEdit = null;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);

        // Top Metro header bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(20), dp(14), dp(20), dp(8));

        TextView kicker = makeText("METRO NOTES", 13, accent);
        kicker.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(kicker);

        TextView newBtn = makeActionChip("+ note", accent, onAccent);
        newBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { createNote(false); }
        });
        top.addView(newBtn);

        TextView listBtn = makeActionChip("+ list", surface, fg);
        LinearLayout.LayoutParams lbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lbLp.leftMargin = dp(8);
        listBtn.setLayoutParams(lbLp);
        listBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { createNote(true); }
        });
        top.addView(listBtn);

        TextView themeBtn = makeActionChip("theme", surface, fgSub);
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tbLp.leftMargin = dp(8);
        themeBtn.setLayoutParams(tbLp);
        themeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                persistCurrentEditor();
                startActivity(new Intent(NotesActivity.this, NotesSettingsActivity.class));
            }
        });
        top.addView(themeBtn);
        root.addView(top);

        if (isLandscape()) {
            // Windows 8 two-pane tablet view
            LinearLayout split = new LinearLayout(this);
            split.setOrientation(LinearLayout.HORIZONTAL);
            split.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            LinearLayout leftPane = buildListPane(bg, surface, elevated, fg, fgSub, accent);
            leftPane.setLayoutParams(new LinearLayout.LayoutParams(dp(320), ViewGroup.LayoutParams.MATCH_PARENT));
            split.addView(leftPane);

            View vDiv = new View(this);
            vDiv.setBackgroundColor(divider);
            vDiv.setLayoutParams(new LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT));
            split.addView(vDiv);

            editorHost = new LinearLayout(this);
            editorHost.setOrientation(LinearLayout.VERTICAL);
            editorHost.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            populateEditor(editorHost, bg, surface, elevated, divider, fg, fgSub, accent, onAccent, false);
            split.addView(editorHost);

            root.addView(split);
        } else {
            // Windows Phone 8 portrait flow
            if (portraitEditing && findSelected() != null) {
                editorHost = new LinearLayout(this);
                editorHost.setOrientation(LinearLayout.VERTICAL);
                editorHost.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
                populateEditor(editorHost, bg, surface, elevated, divider, fg, fgSub, accent, onAccent, true);
                root.addView(editorHost);
            } else {
                LinearLayout listPane = buildListPane(bg, surface, elevated, fg, fgSub, accent);
                listPane.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
                root.addView(listPane);
            }
        }

        setContentView(root);
    }

    private LinearLayout buildListPane(int bg, int surface, int elevated, int fg, int fgSub, int accent) {
        LinearLayout pane = new LinearLayout(this);
        pane.setOrientation(LinearLayout.VERTICAL);
        pane.setBackgroundColor(bg);
        pane.setPadding(dp(16), dp(4), dp(16), dp(12));

        TextView heading = makeText("notes", isLandscape() ? 30 : 38, fg);
        heading.setPadding(dp(4), 0, 0, dp(8));
        pane.addView(heading);

        EditText search = new EditText(this);
        search.setHint("search notes...");
        search.setText(searchQuery);
        search.setSingleLine(true);
        search.setTextColor(fg);
        search.setHintTextColor(fgSub);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        search.setTypeface(MetroFonts.light(this));
        search.setBackgroundColor(surface);
        search.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.bottomMargin = dp(10);
        search.setLayoutParams(sLp);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s != null ? s.toString() : "";
                populateNoteList();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        pane.addView(search);

        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        sv.addView(listContainer);
        pane.addView(sv);

        populateNoteList();
        return pane;
    }

    private void populateNoteList() {
        if (listContainer == null) return;
        listContainer.removeAllViews();
        int surface = MetroTheme.getSurfaceColor(this);
        int elevated = MetroTheme.getElevatedSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        String q = searchQuery.trim().toLowerCase(Locale.US);

        int shown = 0;
        for (final NoteStore.Note n : notes) {
            if (q.length() > 0) {
                String hay = (n.title + " " + n.body).toLowerCase(Locale.US);
                if (!hay.contains(q)) continue;
            }
            shown++;
            boolean active = isLandscape() && n.id.equals(selectedNoteId);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBackgroundColor(active ? elevated : surface);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = dp(8);
            row.setLayoutParams(rLp);

            View stripe = new View(this);
            stripe.setBackgroundColor(n.resolveColor(this));
            stripe.setLayoutParams(new LinearLayout.LayoutParams(dp(6), ViewGroup.LayoutParams.MATCH_PARENT));
            row.addView(stripe);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(12), dp(10), dp(12), dp(10));
            col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout meta = new LinearLayout(this);
            meta.setOrientation(LinearLayout.HORIZONTAL);
            String badge = (n.pinned ? "PINNED  " : "") + (n.checklist ? "LIST  " : "") + dateFmt.format(new Date(n.updatedAt));
            TextView metaTv = makeText(badge, 11, n.pinned ? n.resolveColor(this) : fgSub);
            meta.addView(metaTv);
            col.addView(meta);

            TextView titleTv = makeText(n.displayTitle(), 18, fg);
            titleTv.setSingleLine(true);
            col.addView(titleTv);

            String snippet = n.body != null ? n.body.replace('\n', ' ').trim() : "";
            if (snippet.length() > 80) snippet = snippet.substring(0, 80) + "...";
            if (snippet.length() > 0) {
                TextView snipTv = makeText(snippet, 13, fgSub);
                snipTv.setSingleLine(true);
                col.addView(snipTv);
            }

            row.addView(col);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    persistCurrentEditor();
                    selectedNoteId = n.id;
                    portraitEditing = true;
                    rebuildUi();
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    showNoteContextDialog(n);
                    return true;
                }
            });
            listContainer.addView(row);
        }

        if (shown == 0) {
            TextView empty = makeText(q.length() > 0 ? "no matching notes" : "tap + note to create your first note",
                    16, fgSub);
            empty.setPadding(dp(6), dp(20), dp(6), dp(20));
            listContainer.addView(empty);
        }
    }

    private void populateEditor(LinearLayout host, int bg, int surface, int elevated, int divider,
                                int fg, int fgSub, int accent, int onAccent, boolean showBack) {
        host.removeAllViews();
        final NoteStore.Note note = findSelected();
        if (note == null) {
            TextView empty = makeText("select or create a note", 20, fgSub);
            empty.setPadding(dp(24), dp(32), dp(24), dp(24));
            host.addView(empty);
            return;
        }
        final int noteColor = note.resolveColor(this);
        final int onNote = MetroTheme.contrastTextColor(noteColor);

        // Editor toolbar
        HorizontalScrollView barScroll = new HorizontalScrollView(this);
        barScroll.setHorizontalScrollBarEnabled(false);
        barScroll.setBackgroundColor(surface);
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(dp(12), dp(8), dp(12), dp(8));
        barScroll.addView(bar);

        if (showBack) {
            TextView back = makeToolbarBtn("back", elevated, fg);
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    persistCurrentEditor();
                    portraitEditing = false;
                    rebuildUi();
                }
            });
            bar.addView(back);
        }

        TextView modeBtn = makeToolbarBtn(note.checklist ? "text mode" : "checklist",
                note.checklist ? noteColor : elevated, note.checklist ? onNote : fg);
        modeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                persistCurrentEditor();
                note.checklist = !note.checklist;
                if (note.checklist) {
                    note.body = convertToChecklist(note.body);
                }
                note.updatedAt = System.currentTimeMillis();
                NoteStore.upsert(NotesActivity.this, note);
                notes = NoteStore.loadAll(NotesActivity.this);
                rebuildUi();
            }
        });
        bar.addView(modeBtn);

        TextView pinBtn = makeToolbarBtn(note.pinned ? "unpin" : "pin",
                note.pinned ? noteColor : elevated, note.pinned ? onNote : fg);
        pinBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                persistCurrentEditor();
                note.pinned = !note.pinned;
                NoteStore.upsert(NotesActivity.this, note);
                notes = NoteStore.loadAll(NotesActivity.this);
                rebuildUi();
            }
        });
        bar.addView(pinBtn);

        TextView tagBtn = makeToolbarBtn("colour", noteColor, onNote);
        tagBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showColorTagDialog(note); }
        });
        bar.addView(tagBtn);

        TextView exportBtn = makeToolbarBtn("export .txt", elevated, fg);
        exportBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                persistCurrentEditor();
                try {
                    File f = NoteStore.exportToText(note);
                    Toast.makeText(NotesActivity.this, "Saved: " + f.getAbsolutePath(), Toast.LENGTH_LONG).show();
                } catch (Exception e) {
                    Toast.makeText(NotesActivity.this, "Export failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            }
        });
        bar.addView(exportBtn);

        TextView shareBtn = makeToolbarBtn("share", elevated, fg);
        shareBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                persistCurrentEditor();
                Intent si = new Intent(Intent.ACTION_SEND);
                si.setType("text/plain");
                si.putExtra(Intent.EXTRA_SUBJECT, note.displayTitle());
                si.putExtra(Intent.EXTRA_TEXT, (note.title.length() > 0 ? note.title + "\n\n" : "") + note.body);
                startActivity(Intent.createChooser(si, "Share note"));
            }
        });
        bar.addView(shareBtn);

        TextView delBtn = makeToolbarBtn("delete", 0xFFA20025, 0xFFFFFFFF);
        delBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmDelete(note); }
        });
        bar.addView(delBtn);

        host.addView(barScroll);

        // Colour accent underline
        View barAccent = new View(this);
        barAccent.setBackgroundColor(noteColor);
        barAccent.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));
        host.addView(barAccent);

        // Title EditText
        suppressWatcher = true;
        titleEdit = new EditText(this);
        titleEdit.setHint("note title");
        titleEdit.setText(note.title);
        titleEdit.setSingleLine(true);
        titleEdit.setTextColor(fg);
        titleEdit.setHintTextColor(fgSub);
        titleEdit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        titleEdit.setTypeface(MetroFonts.light(this));
        titleEdit.setBackgroundColor(bg);
        titleEdit.setPadding(dp(20), dp(14), dp(20), dp(8));
        titleEdit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (suppressWatcher) return;
                note.title = s.toString();
                note.updatedAt = System.currentTimeMillis();
                NoteStore.upsert(NotesActivity.this, note);
                notes = NoteStore.loadAll(NotesActivity.this);
                if (isLandscape()) populateNoteList();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        host.addView(titleEdit);

        View titleDiv = new View(this);
        titleDiv.setBackgroundColor(divider);
        titleDiv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        host.addView(titleDiv);

        if (note.checklist) {
            host.addView(buildChecklistEditor(note, bg, surface, elevated, fg, fgSub, noteColor, onNote));
        } else {
            bodyEdit = new EditText(this);
            bodyEdit.setHint("start typing...");
            bodyEdit.setText(note.body);
            bodyEdit.setGravity(Gravity.TOP | Gravity.LEFT);
            bodyEdit.setTextColor(fg);
            bodyEdit.setHintTextColor(fgSub);
            bodyEdit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            bodyEdit.setTypeface(MetroFonts.light(this));
            bodyEdit.setBackgroundColor(bg);
            bodyEdit.setPadding(dp(20), dp(14), dp(20), dp(24));
            bodyEdit.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            bodyEdit.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    if (suppressWatcher) return;
                    note.body = s.toString();
                    note.updatedAt = System.currentTimeMillis();
                    NoteStore.upsert(NotesActivity.this, note);
                    notes = NoteStore.loadAll(NotesActivity.this);
                    if (isLandscape()) populateNoteList();
                }
                @Override public void afterTextChanged(Editable s) {}
            });
            host.addView(bodyEdit);
        }
        suppressWatcher = false;
    }

    private View buildChecklistEditor(final NoteStore.Note note, int bg, int surface, int elevated,
                                      int fg, int fgSub, final int noteColor, int onNote) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Add new item row
        LinearLayout addRow = new LinearLayout(this);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        addRow.setPadding(dp(20), dp(12), dp(20), dp(8));

        final EditText newItem = new EditText(this);
        newItem.setHint("add checklist item...");
        newItem.setSingleLine(true);
        newItem.setTextColor(fg);
        newItem.setHintTextColor(fgSub);
        newItem.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        newItem.setTypeface(MetroFonts.light(this));
        newItem.setBackgroundColor(surface);
        newItem.setPadding(dp(12), dp(10), dp(12), dp(10));
        newItem.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        addRow.addView(newItem);

        TextView addBtn = makeActionChip("add", noteColor, onNote);
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        aLp.leftMargin = dp(8);
        addBtn.setLayoutParams(aLp);
        addBtn.setGravity(Gravity.CENTER);
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String txt = newItem.getText().toString().trim();
                if (txt.length() == 0) return;
                String b = note.body != null ? note.body.trim() : "";
                note.body = b.length() == 0 ? ("[ ] " + txt) : (b + "\n[ ] " + txt);
                note.updatedAt = System.currentTimeMillis();
                NoteStore.upsert(NotesActivity.this, note);
                notes = NoteStore.loadAll(NotesActivity.this);
                rebuildUi();
            }
        });
        addRow.addView(addBtn);
        wrap.addView(addRow);

        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout itemsBox = new LinearLayout(this);
        itemsBox.setOrientation(LinearLayout.VERTICAL);
        itemsBox.setPadding(dp(20), dp(6), dp(20), dp(24));
        sv.addView(itemsBox);
        wrap.addView(sv);

        final String[] lines = (note.body == null || note.body.trim().length() == 0)
                ? new String[0] : note.body.split("\n");
        for (int i = 0; i < lines.length; i++) {
            final int idx = i;
            String raw = lines[i].trim();
            if (raw.length() == 0) continue;
            final boolean checked = raw.startsWith("[x] ") || raw.startsWith("[X] ");
            String label = raw;
            if (raw.startsWith("[ ] ") || raw.startsWith("[x] ") || raw.startsWith("[X] ")) {
                label = raw.substring(4);
            }

            LinearLayout itemRow = new LinearLayout(this);
            itemRow.setOrientation(LinearLayout.HORIZONTAL);
            itemRow.setGravity(Gravity.CENTER_VERTICAL);
            itemRow.setBackgroundColor(surface);
            itemRow.setPadding(dp(12), dp(12), dp(12), dp(12));
            LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            iLp.bottomMargin = dp(8);
            itemRow.setLayoutParams(iLp);

            // Flat Metro checkbox square
            TextView box = makeText(checked ? "X" : "", 14, onNote);
            box.setGravity(Gravity.CENTER);
            box.setBackgroundColor(checked ? noteColor : elevated);
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(dp(26), dp(26));
            bLp.rightMargin = dp(12);
            box.setLayoutParams(bLp);
            itemRow.addView(box);

            TextView tv = makeText(label, 17, checked ? fgSub : fg);
            if (checked) {
                tv.setPaintFlags(tv.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            }
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            itemRow.addView(tv);

            TextView rm = makeText("remove", 12, fgSub);
            rm.setPadding(dp(8), dp(4), dp(4), dp(4));
            rm.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    StringBuilder sb = new StringBuilder();
                    for (int j = 0; j < lines.length; j++) {
                        if (j == idx) continue;
                        if (sb.length() > 0) sb.append('\n');
                        sb.append(lines[j]);
                    }
                    note.body = sb.toString();
                    note.updatedAt = System.currentTimeMillis();
                    NoteStore.upsert(NotesActivity.this, note);
                    notes = NoteStore.loadAll(NotesActivity.this);
                    rebuildUi();
                }
            });
            itemRow.addView(rm);

            itemRow.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    String curLine = lines[idx].trim();
                    String content = curLine;
                    if (curLine.startsWith("[ ] ") || curLine.startsWith("[x] ") || curLine.startsWith("[X] ")) {
                        content = curLine.substring(4);
                    }
                    lines[idx] = (checked ? "[ ] " : "[x] ") + content;
                    StringBuilder sb = new StringBuilder();
                    for (int j = 0; j < lines.length; j++) {
                        if (j > 0) sb.append('\n');
                        sb.append(lines[j]);
                    }
                    note.body = sb.toString();
                    note.updatedAt = System.currentTimeMillis();
                    NoteStore.upsert(NotesActivity.this, note);
                    notes = NoteStore.loadAll(NotesActivity.this);
                    rebuildUi();
                }
            });
            itemsBox.addView(itemRow);
        }

        return wrap;
    }

    private String convertToChecklist(String body) {
        if (body == null || body.trim().length() == 0) return "";
        String[] lines = body.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.length() == 0) continue;
            if (sb.length() > 0) sb.append('\n');
            if (t.startsWith("[ ] ") || t.startsWith("[x] ") || t.startsWith("[X] ")) {
                sb.append(t);
            } else {
                sb.append("[ ] ").append(t);
            }
        }
        return sb.toString();
    }

    private void createNote(boolean checklist) {
        persistCurrentEditor();
        NoteStore.Note n = NoteStore.createNew(this, "", "", checklist);
        notes = NoteStore.loadAll(this);
        selectedNoteId = n.id;
        portraitEditing = true;
        rebuildUi();
    }

    private void showColorTagDialog(final NoteStore.Note note) {
        String[] labels = new String[MetroTheme.ACCENTS.length];
        for (int i = 0; i < MetroTheme.ACCENTS.length; i++) {
            labels[i] = MetroTheme.ACCENTS[i].label;
        }
        new AlertDialog.Builder(this)
                .setTitle("Note Colour Tag")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        note.accentKey = MetroTheme.ACCENTS[which].key;
                        NoteStore.upsert(NotesActivity.this, note);
                        notes = NoteStore.loadAll(NotesActivity.this);
                        rebuildUi();
                    }
                }).show();
    }

    private void showNoteContextDialog(final NoteStore.Note note) {
        String[] opts = new String[] {
                note.pinned ? "Unpin note" : "Pin to top",
                "Change colour tag",
                "Delete note"
        };
        new AlertDialog.Builder(this)
                .setTitle(note.displayTitle())
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            note.pinned = !note.pinned;
                            NoteStore.upsert(NotesActivity.this, note);
                            notes = NoteStore.loadAll(NotesActivity.this);
                            rebuildUi();
                        } else if (which == 1) {
                            showColorTagDialog(note);
                        } else {
                            confirmDelete(note);
                        }
                    }
                }).show();
    }

    private void confirmDelete(final NoteStore.Note note) {
        new AlertDialog.Builder(this)
                .setTitle("Delete Note")
                .setMessage("Delete \"" + note.displayTitle() + "\"?")
                .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        NoteStore.delete(NotesActivity.this, note.id);
                        notes = NoteStore.loadAll(NotesActivity.this);
                        selectedNoteId = notes.isEmpty() ? null : notes.get(0).id;
                        portraitEditing = false;
                        rebuildUi();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private TextView makeActionChip(String label, int bgColor, int textColor) {
        TextView tv = makeText(label, 14, textColor);
        tv.setBackgroundColor(bgColor);
        tv.setPadding(dp(12), dp(7), dp(12), dp(7));
        return tv;
    }

    private TextView makeToolbarBtn(String label, int bgColor, int textColor) {
        TextView tv = makeText(label, 13, textColor);
        tv.setBackgroundColor(bgColor);
        tv.setPadding(dp(11), dp(7), dp(11), dp(7));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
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
