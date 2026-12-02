package com.metrosuite.files;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * ES-style recycle bin. Deleted items are moved (a cheap rename) into a hidden
 * ".MetroRecycleBin" folder at the root of the same storage volume, with an index file that
 * remembers where each item came from so it can be restored.
 */
public final class RecycleBin {

    public static final String DIR_NAME = ".MetroRecycleBin";
    private static final String INDEX = ".index";

    public static final class Entry {
        public final File trashFile;
        public final String originalPath;
        public final long deletedAt;
        Entry(File trashFile, String originalPath, long deletedAt) {
            this.trashFile = trashFile; this.originalPath = originalPath; this.deletedAt = deletedAt;
        }
        public String name() { return new File(originalPath).getName(); }
    }

    private RecycleBin() {}

    /** The recycle bin folder for the volume that holds f (null if it cannot be used). */
    static File binFor(File f) {
        File root = FileOps.volumeRootOf(f);
        if (root == null) return null;
        return new File(root, DIR_NAME);
    }

    public static boolean isInsideBin(File f) {
        return f.getAbsolutePath().contains("/" + DIR_NAME);
    }

    /** Moves f into the bin. Returns false if it could not be moved (caller may delete instead). */
    public static synchronized boolean trash(File f) {
        File bin = binFor(f);
        if (bin == null || isInsideBin(f)) return false;
        if (!bin.exists() && !bin.mkdirs()) return false;
        try { new File(bin, ".nomedia").createNewFile(); } catch (Throwable ignored) {}
        long now = System.currentTimeMillis();
        File dst = new File(bin, now + "_" + f.getName());
        int n = 1;
        while (dst.exists()) dst = new File(bin, now + "_" + (n++) + "_" + f.getName());
        if (!f.renameTo(dst)) return false;
        appendIndex(bin, dst.getName() + "\t" + f.getAbsolutePath() + "\t" + now);
        return true;
    }

    public static synchronized List<Entry> list() {
        List<Entry> out = new ArrayList<Entry>();
        for (FileOps.StorageLocation loc : FileOps.getVolumes()) {
            File bin = new File(loc.dir, DIR_NAME);
            File idx = new File(bin, INDEX);
            if (!idx.exists()) continue;
            BufferedReader br = null;
            try {
                br = new BufferedReader(new FileReader(idx));
                String line;
                while ((line = br.readLine()) != null) {
                    String[] p = line.split("\t");
                    if (p.length < 3) continue;
                    File tf = new File(bin, p[0]);
                    if (!tf.exists()) continue;
                    long t = 0;
                    try { t = Long.parseLong(p[2]); } catch (Throwable ignored) {}
                    out.add(new Entry(tf, p[1], t));
                }
            } catch (Throwable ignored) {
            } finally {
                try { if (br != null) br.close(); } catch (Throwable ignored) {}
            }
        }
        Collections.sort(out, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) { return a.deletedAt > b.deletedAt ? -1 : (a.deletedAt < b.deletedAt ? 1 : 0); }
        });
        return out;
    }

    public static synchronized boolean restore(Entry e) {
        File dst = FileOps.uniqueTarget(new File(e.originalPath));
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        boolean ok = e.trashFile.renameTo(dst);
        if (ok) rewriteIndex(e.trashFile.getParentFile());
        return ok;
    }

    public static synchronized boolean purge(Entry e) {
        boolean ok = FileOps.deleteRecursive(e.trashFile);
        rewriteIndex(e.trashFile.getParentFile());
        return ok;
    }

    public static synchronized void empty() {
        for (Entry e : list()) FileOps.deleteRecursive(e.trashFile);
        for (FileOps.StorageLocation loc : FileOps.getVolumes()) {
            File bin = new File(loc.dir, DIR_NAME);
            if (bin.exists()) rewriteIndex(bin);
        }
    }

    public static long totalSize() {
        long t = 0;
        for (Entry e : list()) t += FileOps.sizeOf(e.trashFile);
        return t;
    }

    private static void appendIndex(File bin, String line) {
        Writer w = null;
        try {
            w = new OutputStreamWriter(new FileOutputStream(new File(bin, INDEX), true), "UTF-8");
            w.write(line + "\n");
        } catch (Throwable ignored) {
        } finally {
            try { if (w != null) w.close(); } catch (Throwable ignored) {}
        }
    }

    /** Drops index lines whose trash file no longer exists. */
    private static void rewriteIndex(File bin) {
        File idx = new File(bin, INDEX);
        List<String> keep = new ArrayList<String>();
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader(idx));
            String line;
            while ((line = br.readLine()) != null) {
                String[] p = line.split("\t");
                if (p.length >= 3 && new File(bin, p[0]).exists()) keep.add(line);
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (br != null) br.close(); } catch (Throwable ignored) {}
        }
        Writer w = null;
        try {
            w = new OutputStreamWriter(new FileOutputStream(idx, false), "UTF-8");
            for (String l : keep) w.write(l + "\n");
        } catch (Throwable ignored) {
        } finally {
            try { if (w != null) w.close(); } catch (Throwable ignored) {}
        }
    }
}
