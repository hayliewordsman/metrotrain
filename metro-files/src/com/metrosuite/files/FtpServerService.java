package com.metrosuite.files;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Environment;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ES File Explorer-style "Remote manager": a small FTP server (RFC 959 subset with PASV / EPSV /
 * PORT, REST, SIZE, MDTM, UTF-8) that shares the device storage over Wi-Fi so a PC can browse it
 * from Windows Explorer, Finder or FileZilla. Paths are confined to the storage root.
 */
public class FtpServerService extends Service {

    public static final String ACTION_START = "com.metrosuite.files.FTP_START";
    public static final String ACTION_STOP = "com.metrosuite.files.FTP_STOP";
    public static final String ACTION_STATE = "com.metrosuite.files.FTP_STATE";
    private static final int NOTIF_ID = 2121;
    private static final int MAX_SESSIONS = 12;

    private static volatile boolean sRunning = false;
    private static volatile String sUrl = "";
    private static volatile String sError = null;

    public static boolean isRunning() { return sRunning; }
    public static String url() { return sUrl; }
    public static String lastError() { return sError; }

    private ServerSocket server;
    private Thread acceptThread;
    private final List<Socket> clients = Collections.synchronizedList(new ArrayList<Socket>());
    private final AtomicInteger sessions = new AtomicInteger();
    private WifiManager.WifiLock wifiLock;
    private PowerManager.WakeLock wakeLock;
    private File root;
    private String user, pass;
    private boolean readOnly;

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!sRunning) startServer();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        stopServer();
        super.onDestroy();
    }

    private void startServer() {
        sError = null;
        root = Environment.getExternalStorageDirectory();
        user = FilesPrefs.ftpUser(this);
        pass = FilesPrefs.ftpPassword(this);
        readOnly = FilesPrefs.ftpReadOnly(this);
        final int port = FilesPrefs.ftpPort(this);
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(port));
        } catch (Throwable t) {
            sError = "Can't listen on port " + port + ": " + t.getMessage();
            broadcastState();
            stopSelf();
            return;
        }
        String ip = localIp(this);
        sUrl = "ftp://" + (ip != null ? ip : "<tablet-ip>") + ":" + port + "/";
        sRunning = true;
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "MetroFilesFtp");
            wifiLock.acquire();
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MetroFilesFtp");
            wakeLock.acquire();
        } catch (Throwable ignored) {}
        startForeground(NOTIF_ID, buildNotification());
        acceptThread = new Thread(new Runnable() {
            @Override public void run() { acceptLoop(); }
        }, "metro-ftp-accept");
        acceptThread.start();
        broadcastState();
    }

    private void stopServer() {
        sRunning = false;
        try { if (server != null) server.close(); } catch (Throwable ignored) {}
        synchronized (clients) {
            for (Socket s : clients) try { s.close(); } catch (Throwable ignored) {}
            clients.clear();
        }
        try { if (wifiLock != null && wifiLock.isHeld()) wifiLock.release(); } catch (Throwable ignored) {}
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Throwable ignored) {}
        stopForeground(true);
        broadcastState();
    }

    private void broadcastState() {
        sendBroadcast(new Intent(ACTION_STATE).setPackage(getPackageName()));
    }

    @SuppressWarnings("deprecation")
    private Notification buildNotification() {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, RemoteAccessActivity.class), 0);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, FtpServerService.class).setAction(ACTION_STOP), 0);
        return new Notification.Builder(this)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("Remote access on")
                .setContentText(sUrl)
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stop)
                .build();
    }

    private void acceptLoop() {
        while (sRunning) {
            try {
                final Socket s = server.accept();
                if (sessions.get() >= MAX_SESSIONS) {
                    try { s.close(); } catch (Throwable ignored) {}
                    continue;
                }
                clients.add(s);
                sessions.incrementAndGet();
                new Thread(new Runnable() {
                    @Override public void run() {
                        try {
                            new Session(s).run();
                        } finally {
                            clients.remove(s);
                            sessions.decrementAndGet();
                            try { s.close(); } catch (Throwable ignored) {}
                        }
                    }
                }, "metro-ftp-session").start();
            } catch (Throwable t) {
                if (!sRunning) return;
            }
        }
    }

    /** Best-effort LAN IPv4 address (Wi-Fi first, then any site-local interface). */
    @SuppressWarnings("deprecation")
    public static String localIp(Context ctx) {
        try {
            WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            int ip = wm.getConnectionInfo() != null ? wm.getConnectionInfo().getIpAddress() : 0;
            if (ip != 0) {
                return (ip & 0xff) + "." + ((ip >> 8) & 0xff) + "." + ((ip >> 16) & 0xff) + "." + ((ip >> 24) & 0xff);
            }
        } catch (Throwable ignored) {}
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    // ------------------------------------------------------------------ FTP session

    private final class Session {
        private final Socket ctrl;
        private BufferedReader in;
        private Writer out;
        private boolean loggedIn = false;
        private String pendingUser = null;
        private String cwd = "/";
        private File renameFrom = null;
        private long restOffset = 0;
        private ServerSocket pasv = null;
        private InetSocketAddress activeAddr = null;
        private final String rootCanonical;

        Session(Socket s) {
            ctrl = s;
            rootCanonical = FileOps.canonical(root);
        }

        void run() {
            try {
                ctrl.setSoTimeout(10 * 60 * 1000);
                in = new BufferedReader(new InputStreamReader(ctrl.getInputStream(), "UTF-8"));
                out = new OutputStreamWriter(ctrl.getOutputStream(), "UTF-8");
                reply(220, "Metro Files FTP ready");
                String line;
                while (sRunning && (line = in.readLine()) != null) {
                    line = line.trim();
                    if (line.length() == 0) continue;
                    int sp = line.indexOf(' ');
                    String cmd = (sp < 0 ? line : line.substring(0, sp)).toUpperCase(Locale.US);
                    String arg = sp < 0 ? "" : line.substring(sp + 1);
                    if (!handle(cmd, arg)) break;
                }
            } catch (Throwable ignored) {
            } finally {
                closeData();
            }
        }

        private void reply(int code, String msg) throws Exception {
            out.write(code + " " + msg + "\r\n");
            out.flush();
        }

        private boolean handle(String cmd, String arg) throws Exception {
            if ("QUIT".equals(cmd)) { reply(221, "Goodbye"); return false; }
            if ("USER".equals(cmd)) {
                pendingUser = arg;
                if (user.length() == 0) { loggedIn = true; reply(230, "Logged in"); }
                else reply(331, "Password required");
                return true;
            }
            if ("PASS".equals(cmd)) {
                if (user.length() == 0 || (user.equals(pendingUser) && pass.equals(arg))) {
                    loggedIn = true;
                    reply(230, "Logged in");
                } else {
                    reply(530, "Login incorrect");
                }
                return true;
            }
            if ("SYST".equals(cmd)) { reply(215, "UNIX Type: L8"); return true; }
            if ("FEAT".equals(cmd)) {
                out.write("211-Features:\r\n UTF8\r\n SIZE\r\n MDTM\r\n REST STREAM\r\n EPSV\r\n PASV\r\n211 End\r\n");
                out.flush();
                return true;
            }
            if ("OPTS".equals(cmd)) { reply(200, "OK"); return true; }
            if ("NOOP".equals(cmd)) { reply(200, "OK"); return true; }
            if (!loggedIn) { reply(530, "Please log in with USER and PASS"); return true; }

            if ("PWD".equals(cmd) || "XPWD".equals(cmd)) { reply(257, "\"" + cwd + "\" is the current directory"); return true; }
            if ("TYPE".equals(cmd) || "MODE".equals(cmd) || "STRU".equals(cmd) || "ALLO".equals(cmd)) { reply(200, "OK"); return true; }
            if ("CWD".equals(cmd) || "XCWD".equals(cmd)) {
                String v = virtualPath(arg);
                File f = resolve(v);
                if (f != null && f.isDirectory()) { cwd = v; reply(250, "Directory changed to " + cwd); }
                else reply(550, "No such directory");
                return true;
            }
            if ("CDUP".equals(cmd) || "XCUP".equals(cmd)) {
                cwd = virtualPath("..");
                reply(250, "Directory changed to " + cwd);
                return true;
            }
            if ("PASV".equals(cmd)) {
                closeData();
                pasv = new ServerSocket(0);
                pasv.setSoTimeout(30000);
                byte[] a = ctrl.getLocalAddress().getAddress();
                int p = pasv.getLocalPort();
                reply(227, "Entering Passive Mode (" + (a[0] & 0xff) + "," + (a[1] & 0xff) + "," + (a[2] & 0xff) + ","
                        + (a[3] & 0xff) + "," + (p >> 8) + "," + (p & 0xff) + ")");
                return true;
            }
            if ("EPSV".equals(cmd)) {
                closeData();
                pasv = new ServerSocket(0);
                pasv.setSoTimeout(30000);
                reply(229, "Entering Extended Passive Mode (|||" + pasv.getLocalPort() + "|)");
                return true;
            }
            if ("PORT".equals(cmd)) {
                closeData();
                String[] p = arg.split(",");
                if (p.length != 6) { reply(501, "Bad PORT"); return true; }
                String host = p[0] + "." + p[1] + "." + p[2] + "." + p[3];
                int port = Integer.parseInt(p[4].trim()) * 256 + Integer.parseInt(p[5].trim());
                activeAddr = new InetSocketAddress(host, port);
                reply(200, "PORT OK");
                return true;
            }
            if ("LIST".equals(cmd) || "NLST".equals(cmd)) {
                String a = arg;
                while (a.startsWith("-")) { int s = a.indexOf(' '); a = s < 0 ? "" : a.substring(s + 1).trim(); }
                File dir = resolve(virtualPath(a));
                if (dir == null || !dir.exists()) { reply(550, "No such file or directory"); return true; }
                File[] kids = dir.isDirectory() ? dir.listFiles() : new File[] { dir };
                reply(150, "Opening data connection for listing");
                Socket data = openData();
                if (data == null) { reply(425, "Can't open data connection"); return true; }
                Writer w = new OutputStreamWriter(data.getOutputStream(), "UTF-8");
                if (kids != null) {
                    for (File k : kids) {
                        if (RecycleBin.DIR_NAME.equals(k.getName())) continue;
                        w.write("LIST".equals(cmd) ? listLine(k) : k.getName() + "\r\n");
                    }
                }
                w.flush();
                data.close();
                closeData();
                reply(226, "Transfer complete");
                return true;
            }
            if ("REST".equals(cmd)) {
                try { restOffset = Long.parseLong(arg.trim()); } catch (Throwable t) { restOffset = 0; }
                reply(350, "Restarting at " + restOffset);
                return true;
            }
            if ("RETR".equals(cmd)) {
                File f = resolve(virtualPath(arg));
                if (f == null || !f.isFile()) { reply(550, "No such file"); return true; }
                reply(150, "Opening data connection for " + f.getName() + " (" + f.length() + " bytes)");
                Socket data = openData();
                if (data == null) { reply(425, "Can't open data connection"); return true; }
                InputStream is = new BufferedInputStream(new FileInputStream(f));
                OutputStream os = new BufferedOutputStream(data.getOutputStream());
                try {
                    if (restOffset > 0) is.skip(restOffset);
                    copy(is, os);
                    os.flush();
                } finally {
                    restOffset = 0;
                    try { is.close(); } catch (Throwable ignored) {}
                    try { data.close(); } catch (Throwable ignored) {}
                    closeData();
                }
                reply(226, "Transfer complete");
                return true;
            }
            if ("STOR".equals(cmd) || "APPE".equals(cmd)) {
                if (readOnly) { reply(550, "Read-only server"); return true; }
                File f = resolve(virtualPath(arg));
                if (f == null || f.isDirectory()) { reply(553, "Bad file name"); return true; }
                reply(150, "Ready to receive " + f.getName());
                Socket data = openData();
                if (data == null) { reply(425, "Can't open data connection"); return true; }
                boolean append = "APPE".equals(cmd) || restOffset > 0;
                InputStream is = new BufferedInputStream(data.getInputStream());
                OutputStream os = new BufferedOutputStream(new FileOutputStream(f, append));
                try {
                    copy(is, os);
                    os.flush();
                } finally {
                    restOffset = 0;
                    try { os.close(); } catch (Throwable ignored) {}
                    try { data.close(); } catch (Throwable ignored) {}
                    closeData();
                }
                sendBroadcast(new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(f)));
                reply(226, "Transfer complete");
                return true;
            }
            if ("DELE".equals(cmd)) {
                if (readOnly) { reply(550, "Read-only server"); return true; }
                File f = resolve(virtualPath(arg));
                if (f != null && f.isFile() && f.delete()) reply(250, "Deleted");
                else reply(550, "Delete failed");
                return true;
            }
            if ("RMD".equals(cmd) || "XRMD".equals(cmd)) {
                if (readOnly) { reply(550, "Read-only server"); return true; }
                File f = resolve(virtualPath(arg));
                if (f != null && f.isDirectory() && !FileOps.canonical(f).equals(rootCanonical)
                        && (f.delete() || FileOps.deleteRecursive(f))) reply(250, "Removed");
                else reply(550, "Remove failed");
                return true;
            }
            if ("MKD".equals(cmd) || "XMKD".equals(cmd)) {
                if (readOnly) { reply(550, "Read-only server"); return true; }
                String v = virtualPath(arg);
                File f = resolve(v);
                if (f != null && (f.isDirectory() || f.mkdirs())) reply(257, "\"" + v + "\" created");
                else reply(550, "Create failed");
                return true;
            }
            if ("RNFR".equals(cmd)) {
                if (readOnly) { reply(550, "Read-only server"); return true; }
                renameFrom = resolve(virtualPath(arg));
                if (renameFrom != null && renameFrom.exists()) reply(350, "Ready for RNTO");
                else { renameFrom = null; reply(550, "No such file"); }
                return true;
            }
            if ("RNTO".equals(cmd)) {
                File to = resolve(virtualPath(arg));
                if (renameFrom != null && to != null && renameFrom.renameTo(to)) reply(250, "Renamed");
                else reply(553, "Rename failed");
                renameFrom = null;
                return true;
            }
            if ("SIZE".equals(cmd)) {
                File f = resolve(virtualPath(arg));
                if (f != null && f.isFile()) reply(213, String.valueOf(f.length()));
                else reply(550, "No such file");
                return true;
            }
            if ("MDTM".equals(cmd)) {
                File f = resolve(virtualPath(arg));
                if (f != null && f.exists()) {
                    SimpleDateFormat fmt = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US);
                    fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
                    reply(213, fmt.format(new Date(f.lastModified())));
                } else reply(550, "No such file");
                return true;
            }
            if ("ABOR".equals(cmd)) { closeData(); reply(226, "Aborted"); return true; }
            reply(502, "Command not implemented");
            return true;
        }

        private void copy(InputStream is, OutputStream os) throws Exception {
            byte[] buf = new byte[65536];
            int n;
            while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
        }

        private Socket openData() {
            try {
                if (pasv != null) return pasv.accept();
                if (activeAddr != null) {
                    Socket s = new Socket();
                    s.connect(activeAddr, 15000);
                    return s;
                }
            } catch (Throwable ignored) {}
            return null;
        }

        private void closeData() {
            try { if (pasv != null) pasv.close(); } catch (Throwable ignored) {}
            pasv = null;
            activeAddr = null;
        }

        /** Normalises a client path against the current directory ("/a/b/../c" -> "/a/c"). */
        private String virtualPath(String arg) {
            String p = arg == null ? "" : arg.trim();
            String full = p.startsWith("/") ? p : (cwd.endsWith("/") ? cwd : cwd + "/") + p;
            List<String> parts = new ArrayList<String>();
            for (String s : full.split("/")) {
                if (s.length() == 0 || ".".equals(s)) continue;
                if ("..".equals(s)) { if (!parts.isEmpty()) parts.remove(parts.size() - 1); }
                else parts.add(s);
            }
            StringBuilder sb = new StringBuilder();
            for (String s : parts) sb.append('/').append(s);
            return sb.length() == 0 ? "/" : sb.toString();
        }

        /** Maps a virtual path to a real file, refusing anything outside the storage root. */
        private File resolve(String virtual) {
            File f = "/".equals(virtual) ? root : new File(root, virtual.substring(1));
            String c = FileOps.canonical(f);
            if (!(c.equals(rootCanonical) || c.startsWith(rootCanonical + "/"))) return null;
            return f;
        }

        private String listLine(File f) {
            SimpleDateFormat recent = new SimpleDateFormat("MMM dd HH:mm", Locale.US);
            SimpleDateFormat old = new SimpleDateFormat("MMM dd  yyyy", Locale.US);
            long t = f.lastModified();
            boolean isRecent = Math.abs(System.currentTimeMillis() - t) < 180L * 24 * 3600 * 1000;
            String date = isRecent ? recent.format(new Date(t)) : old.format(new Date(t));
            String perms = (f.isDirectory() ? "d" : "-") + (f.canRead() ? "r" : "-")
                    + (f.canWrite() && !readOnly ? "w" : "-") + (f.isDirectory() ? "x" : "-") + "r--r--";
            return String.format(Locale.US, "%s 1 android android %13d %s %s\r\n",
                    perms, f.isDirectory() ? 4096 : f.length(), date, f.getName());
        }
    }
}
