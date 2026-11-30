package com.metrosuite.files;

import android.os.Environment;
import android.os.StatFs;
import android.webkit.MimeTypeMap;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Pure Android 4.2.2 (API 17) file utilities:
 * storage mount discovery, recursive copy/move/delete, ZIP compress/extract, and MIME lookup.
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

    private FileOps() {}

    public static List<StorageLocation> getQuickLocations() {
        List<StorageLocation> list = new ArrayList<StorageLocation>();
        File ext = Environment.getExternalStorageDirectory();
        if (ext != null && ext.exists()) {
            list.add(new StorageLocation("Internal Storage", ext));
            addIfExists(list, "Downloads", new File(ext, "Download"));
            addIfExists(list, "DCIM / Photos", new File(ext, "DCIM"));
            addIfExists(list, "Pictures", new File(ext, "Pictures"));
            addIfExists(list, "Music", new File(ext, "Music"));
            addIfExists(list, "Movies", new File(ext, "Movies"));
        }
        // Common Android 4.2.2 external SD card mount points
        String[] sdCandidates = new String[] {
            "/storage/sdcard1", "/storage/extSdCard", "/mnt/extSdCard", "/mnt/external_sd", "/storage/usbdisk"
        };
        for (String p : sdCandidates) {
            File f = new File(p);
            if (f.exists() && f.isDirectory() && f.canRead()) {
                list.add(new StorageLocation("SD / External (" + f.getName() + ")", f));
                break;
            }
        }
        list.add(new StorageLocation("Root /", new File("/")));
        return list;
    }

    private static void addIfExists(List<StorageLocation> list, String label, File f) {
        if (f.exists() && f.isDirectory()) {
            list.add(new StorageLocation(label, f));
        }
    }

    @SuppressWarnings("deprecation")
    public static String getStorageSummary(File path) {
        try {
            StatFs sf = new StatFs(path.getAbsolutePath());
            long blockSize = sf.getBlockSize();
            long total = sf.getBlockCount() * blockSize;
            long avail = sf.getAvailableBlocks() * blockSize;
            long used = Math.max(0L, total - avail);
            return formatSize(used) + " used  /  " + formatSize(total) + "  (" + formatSize(avail) + " free)";
        } catch (Throwable t) {
            return "";
        }
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    public static String getMimeType(File f) {
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && dot < name.length() - 1) {
            String ext = name.substring(dot + 1).toLowerCase(Locale.US);
            if ("mkv".equals(ext)) return "video/x-matroska";
            if ("m3u".equals(ext) || "m3u8".equals(ext)) return "audio/x-mpegurl";
            String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (mime != null) return mime;
        }
        return "*/*";
    }

    public static boolean copyRecursive(File src, File dst) {
        try {
            if (src.isDirectory()) {
                if (!dst.exists() && !dst.mkdirs()) return false;
                File[] children = src.listFiles();
                if (children != null) {
                    for (File c : children) {
                        if (!copyRecursive(c, new File(dst, c.getName()))) return false;
                    }
                }
                return true;
            } else {
                FileInputStream in = new FileInputStream(src);
                FileOutputStream out = new FileOutputStream(dst);
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                out.flush();
                out.close();
                in.close();
                return true;
            }
        } catch (Throwable t) {
            return false;
        }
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

    public static boolean zipTarget(File src, File zipOut) {
        ZipOutputStream zos = null;
        try {
            zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(zipOut)));
            addToZip(src, src.getName(), zos);
            zos.finish();
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try { if (zos != null) zos.close(); } catch (Throwable ignored) {}
        }
    }

    private static void addToZip(File file, String entryName, ZipOutputStream zos) throws Exception {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null || children.length == 0) {
                zos.putNextEntry(new ZipEntry(entryName + "/"));
                zos.closeEntry();
            } else {
                for (File c : children) {
                    addToZip(c, entryName + "/" + c.getName(), zos);
                }
            }
        } else {
            BufferedInputStream bis = new BufferedInputStream(new FileInputStream(file));
            zos.putNextEntry(new ZipEntry(entryName));
            byte[] buf = new byte[16384];
            int n;
            while ((n = bis.read(buf)) > 0) {
                zos.write(buf, 0, n);
            }
            zos.closeEntry();
            bis.close();
        }
    }

    public static boolean unzipFile(File zipFile, File destDir) {
        ZipInputStream zis = null;
        try {
            if (!destDir.exists()) destDir.mkdirs();
            String canonicalDest = destDir.getCanonicalPath() + File.separator;
            zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(zipFile)));
            ZipEntry entry;
            byte[] buf = new byte[16384];
            while ((entry = zis.getNextEntry()) != null) {
                File outFile = new File(destDir, entry.getName());
                if (!outFile.getCanonicalPath().startsWith(canonicalDest)) {
                    continue; // Protect against zip slip
                }
                if (entry.isDirectory()) {
                    outFile.mkdirs();
                } else {
                    File parent = outFile.getParentFile();
                    if (parent != null && !parent.exists()) parent.mkdirs();
                    FileOutputStream fos = new FileOutputStream(outFile);
                    int n;
                    while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                    fos.close();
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
}
