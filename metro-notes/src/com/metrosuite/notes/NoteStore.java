package com.metrosuite.notes;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;

import com.metrosuite.theme.MetroTheme;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Persistent JSON note store for Metro Notes.
 * Supports plain text notes, interactive checklists, pinning, colour tags, and .txt export.
 */
public final class NoteStore {

    private static final String PREFS = "metro_notes_store";
    private static final String KEY_NOTES = "notes_json";

    public static final class Note {
        public String id;
        public String title;
        public String body;
        public boolean checklist;
        public boolean pinned;
        public String accentKey;
        public long updatedAt;

        public Note(String id, String title, String body, boolean checklist,
                    boolean pinned, String accentKey, long updatedAt) {
            this.id = id;
            this.title = title != null ? title : "";
            this.body = body != null ? body : "";
            this.checklist = checklist;
            this.pinned = pinned;
            this.accentKey = accentKey != null ? accentKey : "";
            this.updatedAt = updatedAt;
        }

        public int resolveColor(Context ctx) {
            if (accentKey != null && accentKey.length() > 0) {
                return MetroTheme.findAccent(accentKey).color;
            }
            return MetroTheme.getAccentColor(ctx);
        }

        public String displayTitle() {
            String t = title != null ? title.trim() : "";
            if (t.length() > 0) return t;
            String b = body != null ? body.trim() : "";
            if (b.length() > 0) {
                int nl = b.indexOf('\n');
                String line = nl > 0 ? b.substring(0, nl).trim() : b;
                if (line.startsWith("[ ] ") || line.startsWith("[x] ") || line.startsWith("[X] ")) {
                    line = line.substring(4).trim();
                }
                if (line.length() > 0) return line.length() > 48 ? line.substring(0, 48) + "..." : line;
            }
            return "untitled note";
        }
    }

    private NoteStore() {}

    public static List<Note> loadAll(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = sp.getString(KEY_NOTES, null);
        List<Note> list = new ArrayList<Note>();
        if (raw == null) {
            // Seed a helpful welcome note on first launch
            Note welcome = new Note(
                    "welcome-1",
                    "Welcome to Metro Notes",
                    "[ ] Tap any note to edit\n[ ] Switch to checklist mode for to-do lists\n[ ] Pin important notes to the top\n[ ] Colour tag notes with the 20 Metro accents",
                    true,
                    true,
                    MetroTheme.getAccentKey(ctx),
                    System.currentTimeMillis());
            list.add(welcome);
            saveAll(ctx, list);
            return list;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                list.add(new Note(
                        o.optString("id", "n-" + i),
                        o.optString("title", ""),
                        o.optString("body", ""),
                        o.optBoolean("checklist", false),
                        o.optBoolean("pinned", false),
                        o.optString("accentKey", ""),
                        o.optLong("updatedAt", System.currentTimeMillis())));
            }
        } catch (Throwable ignored) {}
        sort(list);
        return list;
    }

    public static void saveAll(Context ctx, List<Note> notes) {
        sort(notes);
        JSONArray arr = new JSONArray();
        for (Note n : notes) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", n.id);
                o.put("title", n.title);
                o.put("body", n.body);
                o.put("checklist", n.checklist);
                o.put("pinned", n.pinned);
                o.put("accentKey", n.accentKey);
                o.put("updatedAt", n.updatedAt);
                arr.put(o);
            } catch (Throwable ignored) {}
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_NOTES, arr.toString()).commit();
    }

    public static Note createNew(Context ctx, String title, String body, boolean checklist) {
        List<Note> list = loadAll(ctx);
        Note n = new Note(
                "note-" + System.currentTimeMillis() + "-" + (int) (Math.random() * 1000),
                title,
                body,
                checklist,
                false,
                MetroTheme.getAccentKey(ctx),
                System.currentTimeMillis());
        list.add(0, n);
        saveAll(ctx, list);
        return n;
    }

    public static void upsert(Context ctx, Note note) {
        List<Note> list = loadAll(ctx);
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(note.id)) {
                list.set(i, note);
                found = true;
                break;
            }
        }
        if (!found) list.add(0, note);
        saveAll(ctx, list);
    }

    public static void delete(Context ctx, String id) {
        List<Note> list = loadAll(ctx);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).id.equals(id)) {
                list.remove(i);
            }
        }
        saveAll(ctx, list);
    }

    public static File exportToText(Note note) throws Exception {
        File dir = new File(Environment.getExternalStorageDirectory(), "MetroNotes");
        if (!dir.exists()) dir.mkdirs();
        String safe = note.displayTitle().replaceAll("[^a-zA-Z0-9._-]+", "_");
        if (safe.length() > 32) safe = safe.substring(0, 32);
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
        File out = new File(dir, safe + "_" + stamp + ".txt");
        StringBuilder sb = new StringBuilder();
        if (note.title != null && note.title.trim().length() > 0) {
            sb.append(note.title.trim()).append("\n");
            sb.append("========================================\n\n");
        }
        sb.append(note.body != null ? note.body : "");
        FileOutputStream fos = new FileOutputStream(out);
        try {
            fos.write(sb.toString().getBytes("UTF-8"));
            fos.flush();
        } finally {
            fos.close();
        }
        return out;
    }

    private static void sort(List<Note> notes) {
        Collections.sort(notes, new Comparator<Note>() {
            @Override
            public int compare(Note a, Note b) {
                if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
                if (b.updatedAt > a.updatedAt) return 1;
                if (b.updatedAt < a.updatedAt) return -1;
                return 0;
            }
        });
    }
}
