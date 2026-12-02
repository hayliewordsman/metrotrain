package com.metrosuite.files;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.StatFs;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Pure Android 4.2.2 (API 17) file utilities: storage volume discovery, ES-style categories,
 * recursive search, progress-reporting copy / move / delete, ZIP compress / extract, MIME lookup.
 */
public final class FileOps {

    public static final class StorageLocation {
        public final String label;
        public final File dir;

        public StorageLocation(String label, File dir) {
            this.label = label;
            this.dir = dir;
        }
    }

    public static final int TYPE_FOLDER = 0, TYPE_IMAGE = 1, TYPE_VIDEO = 2, TYPE_AUDIO = 3,
            TYPE_APK = 4, TYPE_ARCHIVE = 5, TYPE_DOC = 6, TYPE_TEXT = 7, TYPE_OTHER = 8;

    /** Progress + cancellation for long operations. Called from the worker thread. */
    public interface Progress {
        void onProgress(String currentName, long doneBytes, long totalBytes);
        boolean isCancelled();
    }

    private FileOps() {}

    // ------------------------------------------------------------------ storage

    /** Mounted storage volumes (internal storage + removable SD / USB if present). */
    public static List<StorageLocation> getVolumes() {
        List<StorageLocation> list = new ArrayList<StorageLocation>();
        Set<String> seen = new HashSet<String>();
        File ext = Environment.getExternalStorageDirectory();
        if (ext != null && ext.exists()) {
            list.add(new StorageLocation("Internal storage", ext));
            seen.add(canonical(ext));
        }
        // Secondary volumes advertised by the ROM, then common 4.2.2 mount points.
        List<String> candidates = new ArrayList<String>();
        String secondary = System.getenv("SECONDARY_STORAGE");
        if (secondary != null) for (String s : secondary.split(":")) candidates.add(s);
        String[] known = {
            "/storage/sdcard1", "/storage/extSdCard", "/mnt/extSdCard", "/mnt/external_sd",
            "/storage/external_SD", "/mnt/sdcard/external_sd", "/storage/usbdisk", "/mnt/usbdisk",
            "/storage/usbotg", "/mnt/usb_storage", "/storage/UsbDriveA"
        };
        for (String s : known) candidates.add(s);
        for (String p : candidates) {
            File f = new File(p);
            if (!f.exists() || !f.isDirectory() || !f.canRead()) continue;
            String[] kids = f.list();
            if (kids == null || kids.length == 0) continue; // unmounted placeholder
            String c = canonical(f);
            if (!seen.add(c)) continue;
            boolean usb = p.toLowerCase(Locale.US).contains("usb");
            list.add(new StorageLocation(usb ? "USB storage" : "SD card", f));
        }
        return list;
    }

    public static List<StorageLocation> getQuickLocations() {
        List<StorageLocation> list = new ArrayList<StorageLocation>(getVolumes());
        File ext = Environment.getExternalStorageDirectory();
        if (ext != null && ext.exists()) {
            addIfExists(list, "Download", new File(ext, "Download"));
            addIfExists(list, "Camera (DCIM)", new File(ext, "DCIM"));
            addIfExists(list, "Pictures", new File(ext, "Pictures"));
            addIfExists(list, "Music", new File(ext, "Music"));
            addIfExists(list, "Movies", new File(ext, "Movies"));
            addIfExists(list, "Documents", new File(ext, "Documents"));
        }
        list.add(new StorageLocation("Device root /", new File("/")));
        return list;
    }

    private static void addIfExists(List<StorageLocation> list, String label, File f) {
        if (f.exists() && f.isDirectory()) list.add(new StorageLocation(label, f));
    }

    static String canonical(File f) {
        try { return f.getCanonicalPath(); } catch (Throwable t) { return f.getAbsolutePath(); }
    }

    /** The storage volume root that contains f, or null for system paths. */
    public static File volumeRootOf(File f) {
        String path = canonical(f);
        File best = null;
        int bestLen = -1;
        for (StorageLocation loc : getVolumes()) {
            String root = canonical(loc.dir);
            if ((path.equals(root) || path.startsWith(root + "/")) && root.length() > bestLen) {
                best = loc.dir;
                bestLen = root.length();
            }
        }
        return best;
    }

    public static boolean isVolumeRoot(File f) {
        String c = canonical(f);
        for (StorageLocation loc : getVolumes()) if (canonical(loc.dir).equals(c)) return true;
        return "/".equals(c);
    }

    /** {used, total} bytes. */
    @SuppressWarnings("deprecation")
    public static long[] usage(File path) {
        try {
            StatFs sf = new StatFs(path.getAbsolutePath());
            long bs = sf.getBlockSize();
            long total = (long) sf.getBlockCount() * bs;
            long avail = (long) sf.getAvailableBlocks() * bs;
            return new long[] { Math.max(0L, total - avail), total };
        } catch (Throwable t) {
            return new long[] { 0L, 0L };
        }
    }

    public static String getStorageSummary(File path) {
        long[] u = usage(path);
        if (u[1] <= 0) return "";
        return formatSize(u[0]) + " used of " + formatSize(u[1]) + "  (" + formatSize(u[1] - u[0]) + " free)";
    }

    // ------------------------------------------------------------------ types

    public static String extension(File f) {
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        return (dot >= 0 && dot < n.length() - 1) ? n.substring(dot + 1).toLowerCase(Locale.US) : "";
    }

    private static final Set<String> ARCHIVES = set("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "jar", "obb");
    private static final Set<String> DOCS = set("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods",
            "odp", "rtf", "epub", "mobi", "csv");
    private static final Set<String> TEXT = set("txt", "log", "xml", "json", "md", "ini", "cfg", "conf", "prop",
            "properties", "sh", "java", "c", "h", "cpp", "py", "js", "css", "html", "htm", "srt", "m3u", "m3u8", "nfo", "yml", "yaml");

    private static Set<String> set(String... s) {
        Set<String> out = new HashSet<String>();
        for (String x : s) out.add(x);
        return out;
    }

    public static int typeOf(File f) {
        if (f.isDirectory()) return TYPE_FOLDER;
        String ext = extension(f);
        if ("apk".equals(ext)) return TYPE_APK;
        if (ARCHIVES.contains(ext)) return TYPE_ARCHIVE;
        if (DOCS.contains(ext)) return TYPE_DOC;
        if (TEXT.contains(ext)) return TYPE_TEXT;
        String mime = getMimeType(f);
        if (mime.startsWith("image/")) return TYPE_IMAGE;
        if (mime.startsWith("video/")) return TYPE_VIDEO;
        if (mime.startsWith("audio/")) return TYPE_AUDIO;
        if (mime.startsWith("text/")) return TYPE_TEXT;
        return TYPE_OTHER;
    }

    public static String getMimeType(File f) {
        String ext = extension(f);
        if (ext.length() > 0) {
            if ("mkv".equals(ext)) return "video/x-matroska";
            if ("m3u".equals(ext) || "m3u8".equals(ext)) return "audio/x-mpegurl";
            if ("apk".equals(ext)) return "application/vnd.android.package-archive";
            if ("flac".equals(ext)) return "audio/flac";
            if ("opus".equals(ext)) return "audio/ogg";
            String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (mime != null) return mime;
            if (TEXT.contains(ext)) return "text/plain";
        }
        return "*/*";
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    // ------------------------------------------------------------------ categories

    public static final String CAT_IMAGES = "images", CAT_MUSIC = "music", CAT_VIDEOS = "videos",
            CAT_DOCS = "documents", CAT_APKS = "apps", CAT_ARCHIVES = "archives", CAT_RECENT = "recent";

    /** ES-style category listing from the MediaStore files table (fast, no disk walk). */
    public static List<File> queryCategory(Context ctx, String cat) {
        String sel;
        String order = MediaStore.Files.FileColumns.DATE_MODIFIED + " DESC";
        String data = MediaStore.Files.FileColumns.DATA;
        if (CAT_IMAGES.equals(cat)) {
            sel = MediaStore.Files.FileColumns.MEDIA_TYPE + "=" + MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE;
        } else if (CAT_MUSIC.equals(cat)) {
            sel = MediaStore.Files.FileColumns.MEDIA_TYPE + "=" + MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO;
        } else if (CAT_VIDEOS.equals(cat)) {
            sel = MediaStore.Files.FileColumns.MEDIA_TYPE + "=" + MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO;
        } else if (CAT_DOCS.equals(cat)) {
            sel = likeAny(data, DOCS) + " OR " + data + " LIKE '%.txt'";
        } else if (CAT_APKS.equals(cat)) {
            sel = data + " LIKE '%.apk'";
        } else if (CAT_ARCHIVES.equals(cat)) {
            sel = likeAny(data, ARCHIVES);
        } else {
            long weekAgo = System.currentTimeMillis() / 1000L - 7L * 24L * 3600L;
            sel = MediaStore.Files.FileColumns.DATE_MODIFIED + ">" + weekAgo
                    + " AND " + "format!=12289"; // MTP format 0x3001 = folder (column is hidden in the API 17 SDK)
        }
        List<File> out = new ArrayList<File>();
        Set<String> seen = new HashSet<String>();
        Cursor c = null;
        try {
            Uri uri = MediaStore.Files.getContentUri("external");
            c = ctx.getContentResolver().query(uri, new String[] { data }, "(" + sel + ")", null, order);
            if (c != null) {
                while (c.moveToNext() && out.size() < 5000) {
                    String p = c.getString(0);
                    if (p == null || !seen.add(p)) continue;
                    if (p.contains("/" + RecycleBin.DIR_NAME + "/")) continue;
                    File f = new File(p);
                    if (CAT_RECENT.equals(cat) && (f.isDirectory() || f.getName().startsWith("."))) continue;
                    out.add(f);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        // The 4.2.2 media scanner skips APKs / archives in some folders: add a quick Download scan.
        if (CAT_APKS.equals(cat) || CAT_ARCHIVES.equals(cat) || CAT_DOCS.equals(cat)) {
            File dl = new File(Environment.getExternalStorageDirectory(), "Download");
            File[] kids = dl.listFiles();
            if (kids != null) {
                for (File k : kids) {
                    if (!k.isFile() || seen.contains(k.getAbsolutePath())) continue;
                    int t = typeOf(k);
                    if ((CAT_APKS.equals(cat) && t == TYPE_APK) || (CAT_ARCHIVES.equals(cat) && t == TYPE_ARCHIVE)
                            || (CAT_DOCS.equals(cat) && (t == TYPE_DOC || "txt".equals(extension(k))))) {
                        out.add(k);
                    }
                }
            }
        }
        return out;
    }

    private static String likeAny(String col, Set<String> exts) {
        StringBuilder sb = new StringBuilder();
        for (String e : exts) {
            if (sb.length() > 0) sb.append(" OR ");
            sb.append(col).append(" LIKE '%.").append(e).append("'");
        }
        return sb.toString();
    }

    /** Category label -> {file count, total bytes}. */
    public static Map<String, long[]> categoryStats(Context ctx) {
        Map<String, long[]> out = new LinkedHashMap<String, long[]>();
        for (String cat : new String[] { CAT_IMAGES, CAT_MUSIC, CAT_VIDEOS, CAT_DOCS, CAT_APKS, CAT_ARCHIVES }) {
            long n = 0, bytes = 0;
            for (File f : queryCategory(ctx, cat)) {
                n++;
                bytes += f.length();
            }
            out.put(cat, new long[] { n, bytes });
        }
        return out;
    }

    // ------------------------------------------------------------------ search

    /** Recursive name search under root (skips the recycle bin), stops at maxResults. */
    public static List<File> search(File root, String query, boolean includeHidden, int maxResults, Progress p) {
        List<File> out = new ArrayList<File>();
        String q = query.toLowerCase(Locale.getDefault());
        searchInto(root, q, includeHidden, maxResults, out, p, 0);
        return out;
    }

    private static void searchInto(File dir, String q, boolean hidden, int max, List<File> out, Progress p, int depth) {
        if (out.size() >= max || depth > 40 || (p != null && p.isCancelled())) return;
        File[] kids = dir.listFiles();
        if (kids == null) return;
        if (p != null) p.onProgress(dir.getAbsolutePath(), out.size(), 0);
        for (File k : kids) {
            if (out.size() >= max) return;
            String n = k.getName();
            if (!hidden && n.startsWith(".")) continue;
            if (n.toLowerCase(Locale.getDefault()).contains(q)) out.add(k);
            if (k.isDirectory() && !RecycleBin.DIR_NAME.equals(n)) searchInto(k, q, hidden, max, out, p, depth + 1);
        }
    }

    // ------------------------------------------------------------------ copy / move / delete

    public static long sizeOf(File f) {
        if (f == null) return 0;
        if (!f.isDirectory()) return f.length();
        long t = 0;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) t += sizeOf(k);
        return t;
    }

    public static int countOf(File f) {
        if (f == null || !f.isDirectory()) return 1;
        int n = 1;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) n += countOf(k);
        return n;
    }

    /** "name.ext" -> "name (2).ext" if the target already exists. */
    public static File uniqueTarget(File target) {
        if (!target.exists()) return target;
        String name = target.getName();
        String base = name, ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0 && !target.isDirectory()) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        for (int i = 2; i < 10000; i++) {
            File c = new File(target.getParentFile(), base + " (" + i + ")" + ext);
            if (!c.exists()) return c;
        }
        return target;
    }

    public static boolean copyRecursive(File src, File dst) {
        return copyRecursive(src, dst, null, new long[1], 0L);
    }

    public static boolean copyRecursive(File src, File dst, Progress p, long[] done, long total) {
        try {
            if (p != null && p.isCancelled()) return false;
            // Never copy a folder into itself.
            if (src.isDirectory() && (canonical(dst) + "/").startsWith(canonical(src) + "/")) return false;
            if (src.isDirectory()) {
                if (!dst.exists() && !dst.mkdirs()) return false;
                File[] children = src.listFiles();
                if (children != null) {
                    for (File c : children) {
                        if (!copyRecursive(c, new File(dst, c.getName()), p, done, total)) return false;
                    }
                }
                dst.setLastModified(src.lastModified());
                return true;
            }
            FileInputStream in = new FileInputStream(src);
            FileOutputStream out = new FileOutputStream(dst);
            try {
                byte[] buf = new byte[65536];
                int n;
                long lastReport = 0;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    done[0] += n;
                    if (p != null && done[0] - lastReport > 512 * 1024) {
                        lastReport = done[0];
                        if (p.isCancelled()) {
                            out.close();
                            dst.delete();
                            return false;
                        }
                        p.onProgress(src.getName(), done[0], total);
                    }
                }
                out.getFD().sync();
            } finally {
                try { out.close(); } catch (Throwable ignored) {}
                try { in.close(); } catch (Throwable ignored) {}
            }
            dst.setLastModified(src.lastModified());
            if (p != null) p.onProgress(src.getName(), done[0], total);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Move: rename when on the same volume, else copy + delete. */
    public static boolean move(File src, File dst, Progress p, long[] done, long total) {
        if (src.renameTo(dst)) {
            done[0] += src.isDirectory() ? 0 : dst.length();
            return true;
        }
        return copyRecursive(src, dst, p, done, total) && deleteRecursive(src);
    }

    public static boolean deleteRecursive(File target) {
        if (target == null || !target.exists()) return false;
        if (target.isDirectory()) {
            File[] children = target.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        return target.delete();
    }

    // ------------------------------------------------------------------ zip

    public static boolean zipTarget(File src, File zipOut) {
        List<File> one = new ArrayList<File>();
        one.add(src);
        return zipFiles(one, zipOut, null);
    }

    public static boolean zipFiles(List<File> sources, File zipOut, Progress p) {
        ZipOutputStream zos = null;
        try {
            zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(zipOut)));
            for (File src : sources) addToZip(src, src.getName(), zos, p);
            zos.finish();
            return true;
        } catch (Throwable t) {
            try { if (zos != null) zos.close(); } catch (Throwable ignored) {}
            zos = null;
            zipOut.delete();
            return false;
        } finally {
            try { if (zos != null) zos.close(); } catch (Throwable ignored) {}
        }
    }

    private static void addToZip(File file, String entryName, ZipOutputStream zos, Progress p) throws Exception {
        if (p != null && p.isCancelled()) throw new InterruptedException("cancelled");
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null || children.length == 0) {
                zos.putNextEntry(new ZipEntry(entryName + "/"));
                zos.closeEntry();
            } else {
                for (File c : children) addToZip(c, entryName + "/" + c.getName(), zos, p);
            }
        } else {
            if (p != null) p.onProgress(file.getName(), 0, 0);
            BufferedInputStream bis = new BufferedInputStream(new FileInputStream(file));
            ZipEntry e = new ZipEntry(entryName);
            e.setTime(file.lastModified());
            zos.putNextEntry(e);
            byte[] buf = new byte[65536];
            int n;
            while ((n = bis.read(buf)) > 0) zos.write(buf, 0, n);
            zos.closeEntry();
            bis.close();
        }
    }

    public static boolean unzipFile(File zipFile, File destDir) {
        return unzipFile(zipFile, destDir, null);
    }

    public static boolean unzipFile(File zipFile, File destDir, Progress p) {
        ZipInputStream zis = null;
        try {
            if (!destDir.exists()) destDir.mkdirs();
            String canonicalDest = destDir.getCanonicalPath() + File.separator;
            zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(zipFile)));
            ZipEntry entry;
            byte[] buf = new byte[65536];
            while ((entry = zis.getNextEntry()) != null) {
                if (p != null && p.isCancelled()) return false;
                File outFile = new File(destDir, entry.getName());
                if (!outFile.getCanonicalPath().startsWith(canonicalDest)) {
                    continue; // Protect against zip slip
                }
                if (entry.isDirectory()) {
                    outFile.mkdirs();
                } else {
                    if (p != null) p.onProgress(outFile.getName(), 0, 0);
                    File parent = outFile.getParentFile();
                    if (parent != null && !parent.exists()) parent.mkdirs();
                    FileOutputStream fos = new FileOutputStream(outFile);
                    int n;
                    while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                    fos.close();
                    if (entry.getTime() > 0) outFile.setLastModified(entry.getTime());
                }
                zis.closeEntry();
            }
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try { if (zis != null) zis.close(); } catch (Throwable ignored) {}
        }
    }

    /** Lists entry names of a zip (for "view archive"). */
    public static List<String> listZip(File zipFile, int max) {
        List<String> out = new ArrayList<String>();
        ZipInputStream zis = null;
        try {
            zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(zipFile)));
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null && out.size() < max) {
                out.add(e.getName() + (e.isDirectory() ? "" : "  (" + formatSize(Math.max(0, e.getSize())) + ")"));
            }
        } catch (Throwable ignored) {
        } finally {
            try { if (zis != null) zis.close(); } catch (Throwable ignored) {}
        }
        return out;
    }

    /** Reads small text files (for the built-in editor / preview). */
    public static String readText(File f, int maxBytes) throws Exception {
        if (f.length() > maxBytes) throw new Exception("File too large for the editor");
        StringBuilder sb = new StringBuilder();
        BufferedReader br = new BufferedReader(new java.io.InputStreamReader(new FileInputStream(f), "UTF-8"));
        try {
            char[] buf = new char[8192];
            int n;
            while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
        } finally {
            br.close();
        }
        return sb.toString();
    }
}
