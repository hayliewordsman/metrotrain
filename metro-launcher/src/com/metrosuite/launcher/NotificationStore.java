package com.metrosuite.launcher;

import android.app.PendingIntent;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;
import android.telephony.SmsManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stores notifications captured by MetroNotificationService (Android 4.2.2 AccessibilityService)
 * and provides SMS inbox/thread reading and direct inline SMS reply support.
 */
public final class NotificationStore {

    public static final String ACTION_NOTIFICATIONS_UPDATED = "com.metrosuite.launcher.NOTIFICATIONS_UPDATED";

    private static final String PREFS = "metro_notification_store";
    private static final String KEY_ITEMS = "captured_items";
    private static final int MAX_ITEMS = 60;

    public static final class ActionItem {
        public final String title;
        public final PendingIntent intent;

        public ActionItem(String title, PendingIntent intent) {
            this.title = title;
            this.intent = intent;
        }
    }

    public static final class CapturedNotification {
        public final String id;
        public final String packageName;
        public final String appName;
        public final String title;
        public final String text;
        public final long timestamp;
        public boolean read;
        public transient PendingIntent contentIntent;
        public transient List<ActionItem> actions = new ArrayList<ActionItem>();

        public CapturedNotification(String id, String packageName, String appName,
                String title, String text, long timestamp, boolean read) {
            this.id = id;
            this.packageName = packageName;
            this.appName = appName;
            this.title = title;
            this.text = text;
            this.timestamp = timestamp;
            this.read = read;
        }
    }

    public static final class SmsMessageItem {
        public final long id;
        public final String address;
        public final String contactName;
        public final String body;
        public final long date;
        public final boolean incoming;
        public final boolean read;

        public SmsMessageItem(long id, String address, String contactName,
                String body, long date, boolean incoming, boolean read) {
            this.id = id;
            this.address = address;
            this.contactName = contactName;
            this.body = body;
            this.date = date;
            this.incoming = incoming;
            this.read = read;
        }
    }

    public static final class SmsThreadSummary {
        public final String address;
        public final String displayName;
        public final String snippet;
        public final long date;
        public final int unreadCount;

        public SmsThreadSummary(String address, String displayName, String snippet, long date, int unreadCount) {
            this.address = address;
            this.displayName = displayName;
            this.snippet = snippet;
            this.date = date;
            this.unreadCount = unreadCount;
        }
    }

    private static final List<CapturedNotification> sLiveList = new ArrayList<CapturedNotification>();
    private static boolean sLoaded = false;

    private NotificationStore() {}

    public static synchronized void ensureLoaded(Context ctx) {
        if (sLoaded) return;
        sLoaded = true;
        sLiveList.clear();
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = sp.getString(KEY_ITEMS, null);
        if (raw == null) return;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                sLiveList.add(new CapturedNotification(
                    o.optString("id", String.valueOf(i)),
                    o.optString("pkg", ""),
                    o.optString("app", "App"),
                    o.optString("title", ""),
                    o.optString("text", ""),
                    o.optLong("ts", System.currentTimeMillis()),
                    o.optBoolean("read", false)
                ));
            }
        } catch (Exception ignored) {}
    }

    private static void persist(Context ctx) {
        JSONArray arr = new JSONArray();
        for (CapturedNotification n : sLiveList) {
            JSONObject o = new JSONObject();
            try {
                o.put("id", n.id);
                o.put("pkg", n.packageName);
                o.put("app", n.appName);
                o.put("title", n.title);
                o.put("text", n.text);
                o.put("ts", n.timestamp);
                o.put("read", n.read);
            } catch (Exception ignored) {}
            arr.put(o);
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_ITEMS, arr.toString()).commit();
    }

    public static synchronized void addNotification(Context ctx, CapturedNotification item) {
        ensureLoaded(ctx);
        // Deduplicate immediate identical notification bursts from same app
        if (!sLiveList.isEmpty()) {
            CapturedNotification top = sLiveList.get(0);
            if (top.packageName.equals(item.packageName)
                    && top.title.equals(item.title)
                    && top.text.equals(item.text)
                    && Math.abs(item.timestamp - top.timestamp) < 3000L) {
                top.contentIntent = item.contentIntent;
                top.actions = item.actions;
                return;
            }
        }
        sLiveList.add(0, item);
        while (sLiveList.size() > MAX_ITEMS) {
            sLiveList.remove(sLiveList.size() - 1);
        }
        persist(ctx);
        ctx.sendBroadcast(new Intent(ACTION_NOTIFICATIONS_UPDATED));
    }

    public static synchronized List<CapturedNotification> getNotifications(Context ctx) {
        ensureLoaded(ctx);
        return new ArrayList<CapturedNotification>(sLiveList);
    }

    public static synchronized void markRead(Context ctx, String id) {
        ensureLoaded(ctx);
        for (CapturedNotification n : sLiveList) {
            if (n.id.equals(id)) {
                n.read = true;
                break;
            }
        }
        persist(ctx);
        ctx.sendBroadcast(new Intent(ACTION_NOTIFICATIONS_UPDATED));
    }

    public static synchronized void dismiss(Context ctx, String id) {
        ensureLoaded(ctx);
        for (int i = 0; i < sLiveList.size(); i++) {
            if (sLiveList.get(i).id.equals(id)) {
                sLiveList.remove(i);
                break;
            }
        }
        persist(ctx);
        ctx.sendBroadcast(new Intent(ACTION_NOTIFICATIONS_UPDATED));
    }

    public static synchronized void clearAll(Context ctx) {
        ensureLoaded(ctx);
        sLiveList.clear();
        persist(ctx);
        ctx.sendBroadcast(new Intent(ACTION_NOTIFICATIONS_UPDATED));
    }

    public static synchronized int getUnreadNotificationCount(Context ctx) {
        ensureLoaded(ctx);
        int count = 0;
        for (CapturedNotification n : sLiveList) {
            if (!n.read) count++;
        }
        return count;
    }

    public static synchronized CapturedNotification getLatestNotification(Context ctx) {
        ensureLoaded(ctx);
        return sLiveList.isEmpty() ? null : sLiveList.get(0);
    }

    public static int getUnreadSmsCount(Context ctx) {
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(
                    Uri.parse("content://sms/inbox"),
                    new String[] { "_id" },
                    "read = 0",
                    null,
                    null);
            return c != null ? c.getCount() : 0;
        } catch (Throwable ignored) {
            return 0;
        } finally {
            if (c != null) c.close();
        }
    }

    public static int getTotalUnreadCount(Context ctx) {
        return getUnreadNotificationCount(ctx) + getUnreadSmsCount(ctx);
    }

    public static List<SmsThreadSummary> loadSmsThreads(Context ctx) {
        List<SmsThreadSummary> result = new ArrayList<SmsThreadSummary>();
        Map<String, SmsThreadSummary> byAddress = new LinkedHashMap<String, SmsThreadSummary>();
        Map<String, Integer> unreadMap = new HashMap<String, Integer>();
        Map<String, String> nameCache = new HashMap<String, String>();

        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(
                    Uri.parse("content://sms/"),
                    new String[] { "_id", "address", "body", "date", "type", "read" },
                    null, null, "date DESC");
            if (c != null) {
                int idxAddr = c.getColumnIndex("address");
                int idxBody = c.getColumnIndex("body");
                int idxDate = c.getColumnIndex("date");
                int idxType = c.getColumnIndex("type");
                int idxRead = c.getColumnIndex("read");
                int scanned = 0;
                while (c.moveToNext() && scanned < 300) {
                    scanned++;
                    String addr = idxAddr >= 0 ? c.getString(idxAddr) : null;
                    if (addr == null || addr.trim().length() == 0) continue;
                    String norm = normalizeAddress(addr);
                    int type = idxType >= 0 ? c.getInt(idxType) : 1;
                    int read = idxRead >= 0 ? c.getInt(idxRead) : 1;
                    if (type == 1 && read == 0) {
                        Integer prev = unreadMap.get(norm);
                        unreadMap.put(norm, prev == null ? 1 : prev + 1);
                    }
                    if (!byAddress.containsKey(norm)) {
                        String body = idxBody >= 0 ? c.getString(idxBody) : "";
                        long date = idxDate >= 0 ? c.getLong(idxDate) : 0L;
                        String name = nameCache.get(norm);
                        if (name == null) {
                            name = lookupContactName(ctx, addr);
                            nameCache.put(norm, name);
                        }
                        byAddress.put(norm, new SmsThreadSummary(addr, name, body != null ? body : "", date, 0));
                    }
                }
            }
        } catch (Throwable ignored) {
            // Wi-Fi tablets without an SMS provider gracefully return an empty list.
        } finally {
            if (c != null) c.close();
        }

        for (Map.Entry<String, SmsThreadSummary> e : byAddress.entrySet()) {
            SmsThreadSummary s = e.getValue();
            Integer u = unreadMap.get(e.getKey());
            result.add(new SmsThreadSummary(s.address, s.displayName, s.snippet, s.date, u != null ? u : 0));
        }
        return result;
    }

    public static List<SmsMessageItem> loadSmsMessagesForAddress(Context ctx, String address) {
        List<SmsMessageItem> list = new ArrayList<SmsMessageItem>();
        if (address == null) return list;
        String targetNorm = normalizeAddress(address);
        String name = lookupContactName(ctx, address);
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(
                    Uri.parse("content://sms/"),
                    new String[] { "_id", "address", "body", "date", "type", "read" },
                    null, null, "date ASC");
            if (c != null) {
                int idxId = c.getColumnIndex("_id");
                int idxAddr = c.getColumnIndex("address");
                int idxBody = c.getColumnIndex("body");
                int idxDate = c.getColumnIndex("date");
                int idxType = c.getColumnIndex("type");
                int idxRead = c.getColumnIndex("read");
                while (c.moveToNext()) {
                    String addr = idxAddr >= 0 ? c.getString(idxAddr) : null;
                    if (addr == null || !normalizeAddress(addr).equals(targetNorm)) continue;
                    long id = idxId >= 0 ? c.getLong(idxId) : 0L;
                    String body = idxBody >= 0 ? c.getString(idxBody) : "";
                    long date = idxDate >= 0 ? c.getLong(idxDate) : 0L;
                    int type = idxType >= 0 ? c.getInt(idxType) : 1;
                    int read = idxRead >= 0 ? c.getInt(idxRead) : 1;
                    list.add(new SmsMessageItem(id, addr, name, body != null ? body : "", date, type == 1, read == 1));
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return list;
    }

    /** Sends an SMS directly on Android 4.2.2 and records it in content://sms/sent. */
    public static boolean sendSmsReply(Context ctx, String address, String body) {
        if (address == null || address.trim().length() == 0 || body == null || body.trim().length() == 0) {
            return false;
        }
        try {
            SmsManager sm = SmsManager.getDefault();
            ArrayList<String> parts = sm.divideMessage(body);
            if (parts.size() > 1) {
                sm.sendMultipartTextMessage(address, null, parts, null, null);
            } else {
                sm.sendTextMessage(address, null, body, null, null);
            }
            // Write to Android 4.2.2 SMS sent box
            try {
                ContentValues values = new ContentValues();
                values.put("address", address);
                values.put("body", body);
                values.put("date", System.currentTimeMillis());
                values.put("read", 1);
                values.put("type", 2);
                ctx.getContentResolver().insert(Uri.parse("content://sms/sent"), values);
            } catch (Throwable ignored) {}
            ctx.sendBroadcast(new Intent(ACTION_NOTIFICATIONS_UPDATED));
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    public static String lookupContactName(Context ctx, String phoneNumber) {
        if (phoneNumber == null || phoneNumber.trim().length() == 0) return "";
        Cursor c = null;
        try {
            Uri uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                    Uri.encode(phoneNumber));
            c = ctx.getContentResolver().query(uri,
                    new String[] { ContactsContract.PhoneLookup.DISPLAY_NAME },
                    null, null, null);
            if (c != null && c.moveToFirst()) {
                String name = c.getString(0);
                if (name != null && name.length() > 0) return name;
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return phoneNumber;
    }

    public static String normalizeAddress(String address) {
        if (address == null) return "";
        String digits = address.replaceAll("[^0-9+]", "");
        return digits.length() > 0 ? digits : address.trim().toLowerCase();
    }
}
