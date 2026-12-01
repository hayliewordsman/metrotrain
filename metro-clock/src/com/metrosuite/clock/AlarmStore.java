package com.metrosuite.clock;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** Persists and schedules Metro Alarms via Android 4.2.2 AlarmManager. */
public final class AlarmStore {

    public static final class AlarmItem {
        public int id;
        public int hour;
        public int minute;
        public String label;
        public boolean enabled;

        public AlarmItem(int id, int hour, int minute, String label, boolean enabled) {
            this.id = id;
            this.hour = hour;
            this.minute = minute;
            this.label = label != null ? label : "Alarm";
            this.enabled = enabled;
        }
    }

    private static final String PREFS = "metro_clock_alarms";
    private static final String KEY_ALARMS = "alarms_json";

    private AlarmStore() {}

    public static List<AlarmItem> load(Context ctx) {
        List<AlarmItem> list = new ArrayList<AlarmItem>();
        String raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ALARMS, null);
        if (raw == null) {
            list.add(new AlarmItem(1001, 7, 30, "Morning Alarm", false));
            save(ctx, list);
            return list;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                list.add(new AlarmItem(
                        o.optInt("id", 1000 + i),
                        o.optInt("h", 7),
                        o.optInt("m", 0),
                        o.optString("label", "Alarm"),
                        o.optBoolean("en", false)));
            }
        } catch (Throwable ignored) {}
        return list;
    }

    public static void save(Context ctx, List<AlarmItem> list) {
        JSONArray arr = new JSONArray();
        for (AlarmItem a : list) {
            JSONObject o = new JSONObject();
            try {
                o.put("id", a.id);
                o.put("h", a.hour);
                o.put("m", a.minute);
                o.put("label", a.label);
                o.put("en", a.enabled);
            } catch (Throwable ignored) {}
            arr.put(o);
        }
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        sp.edit().putString(KEY_ALARMS, arr.toString()).commit();
    }

    public static void rescheduleAll(Context ctx) {
        for (AlarmItem a : load(ctx)) {
            if (a.enabled) schedule(ctx, a);
            else cancel(ctx, a.id);
        }
    }

    public static void schedule(Context ctx, AlarmItem a) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, a.hour);
        cal.set(Calendar.MINUTE, a.minute);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis()) {
            cal.add(Calendar.DAY_OF_YEAR, 1);
        }
        Intent i = new Intent(ctx, AlarmReceiver.class);
        i.putExtra("alarm_id", a.id);
        i.putExtra("alarm_label", a.label);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, a.id, i, PendingIntent.FLAG_UPDATE_CURRENT);
        am.set(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), pi);
    }

    public static void scheduleSnooze(Context ctx, int id, String label, int minutes) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        Intent i = new Intent(ctx, AlarmReceiver.class);
        i.putExtra("alarm_id", id);
        i.putExtra("alarm_label", label + " (Snooze)");
        PendingIntent pi = PendingIntent.getBroadcast(ctx, id + 50000, i, PendingIntent.FLAG_UPDATE_CURRENT);
        am.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + minutes * 60000L, pi);
    }

    public static void cancel(Context ctx, int id) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        Intent i = new Intent(ctx, AlarmReceiver.class);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, id, i, PendingIntent.FLAG_UPDATE_CURRENT);
        am.cancel(pi);
    }
}
