package com.metrosuite.clock;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Metro Clock for Android 4.2.2 (API 17):
 * - Pivot 0: Alarms (AlarmManager + fullscreen AlarmRingActivity + Snooze/Dismiss)
 * - Pivot 1: World Clock (live local clock + major world cities)
 * - Pivot 2: Timer (presets + custom minutes + live countdown + alert)
 * - Pivot 3: Stopwatch (millisecond precision + Lap times)
 */
public class ClockActivity extends Activity {

    private static final int TAB_ALARMS = 0;
    private static final int TAB_WORLD = 1;
    private static final int TAB_TIMER = 2;
    private static final int TAB_STOPWATCH = 3;

    private int currentTab = TAB_ALARMS;
    private List<AlarmStore.AlarmItem> alarms = new ArrayList<AlarmStore.AlarmItem>();

    // Timer state
    private long timerRemainingMs = 5 * 60 * 1000L;
    private boolean timerRunning = false;
    private long timerLastTick = 0L;
    private TextView timerDisplayTv;

    // Stopwatch state
    private long swElapsedMs = 0L;
    private boolean swRunning = false;
    private long swLastTick = 0L;
    private final List<String> laps = new ArrayList<String>();
    private TextView swDisplayTv;

    // World Clock live views
    private TextView localClockTv;
    private TextView localDateTv;
    private final List<TextView> worldClockTvs = new ArrayList<TextView>();
    private static final String[][] WORLD_CITIES = new String[][] {
        { "Toronto", "America/Toronto" },
        { "Vancouver", "America/Vancouver" },
        { "New York", "America/New_York" },
        { "Los Angeles", "America/Los_Angeles" },
        { "London", "Europe/London" },
        { "Tokyo", "Asia/Tokyo" },
        { "Sydney", "Australia/Sydney" }
    };

    private LinearLayout contentHost;
    private TextView tAlarms, tWorld, tTimer, tStopwatch;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            long now = SystemClock.elapsedRealtime();
            if (timerRunning) {
                long dt = now - timerLastTick;
                timerLastTick = now;
                timerRemainingMs -= dt;
                if (timerRemainingMs <= 0L) {
                    timerRemainingMs = 0L;
                    timerRunning = false;
                    Intent ring = new Intent(ClockActivity.this, AlarmRingActivity.class);
                    ring.putExtra("alarm_label", "Timer Finished");
                    startActivity(ring);
                }
                if (timerDisplayTv != null) timerDisplayTv.setText(formatTimer(timerRemainingMs));
            }
            if (swRunning) {
                long dt = now - swLastTick;
                swLastTick = now;
                swElapsedMs += dt;
                if (swDisplayTv != null) swDisplayTv.setText(formatStopwatch(swElapsedMs));
            }
            updateLiveClocks();
            handler.postDelayed(this, swRunning ? 50 : 500);
        }
    };

    private final BroadcastReceiver themeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            buildChrome();
            renderContent();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        alarms = AlarmStore.load(this);
        buildChrome();
        renderContent();
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerReceiver(themeReceiver, new IntentFilter(ClockThemeReceiver.ACTION_CLOCK_REFRESH));
        handler.post(ticker);
        buildChrome();
        renderContent();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
        try { unregisterReceiver(themeReceiver); } catch (Throwable ignored) {}
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        buildChrome();
        renderContent();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void buildChrome() {
        int bg = MetroTheme.getBackgroundColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        int accent = MetroTheme.getAccentColor(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView hdr = makeText("METRO CLOCK", 13, accent);
        hdr.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(hdr);

        TextView themeBtn = makeText("theme", 15, fgSub);
        themeBtn.setPadding(dp(10), dp(4), dp(4), dp(4));
        themeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(ClockActivity.this, ClockSettingsActivity.class)); }
        });
        top.addView(themeBtn);
        root.addView(top);

        LinearLayout pivot = new LinearLayout(this);
        pivot.setOrientation(LinearLayout.HORIZONTAL);
        pivot.setPadding(0, dp(2), 0, dp(10));
        tAlarms = makeTab("alarms", TAB_ALARMS);
        tWorld = makeTab("clock", TAB_WORLD);
        tTimer = makeTab("timer", TAB_TIMER);
        tStopwatch = makeTab("stopwatch", TAB_STOPWATCH);
        pivot.addView(tAlarms);
        pivot.addView(tWorld);
        pivot.addView(tTimer);
        pivot.addView(tStopwatch);
        root.addView(pivot);

        contentHost = new LinearLayout(this);
        contentHost.setOrientation(LinearLayout.VERTICAL);
        contentHost.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(contentHost);

        setContentView(root);
        updateTabColors();
    }

    private TextView makeTab(String label, final int idx) {
        TextView tv = makeText(label, 24, MetroTheme.getSecondaryTextColor(this));
        tv.setPadding(0, 0, dp(18), dp(2));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { currentTab = idx; updateTabColors(); renderContent(); }
        });
        return tv;
    }

    private void updateTabColors() {
        int active = MetroTheme.getPrimaryTextColor(this);
        int inactive = MetroTheme.withAlpha(active, 95);
        tAlarms.setTextColor(currentTab == TAB_ALARMS ? active : inactive);
        tWorld.setTextColor(currentTab == TAB_WORLD ? active : inactive);
        tTimer.setTextColor(currentTab == TAB_TIMER ? active : inactive);
        tStopwatch.setTextColor(currentTab == TAB_STOPWATCH ? active : inactive);
    }

    private void renderContent() {
        if (contentHost == null) return;
        contentHost.removeAllViews();
        localClockTv = null;
        localDateTv = null;
        worldClockTvs.clear();
        timerDisplayTv = null;
        swDisplayTv = null;

        if (currentTab == TAB_ALARMS) renderAlarmsTab();
        else if (currentTab == TAB_WORLD) renderWorldClockTab();
        else if (currentTab == TAB_TIMER) renderTimerTab();
        else renderStopwatchTab();
    }

    private void renderAlarmsTab() {
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);

        TextView addBtn = makeFlatBtn("+ add alarm", accent, onAccent);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.bottomMargin = dp(12);
        addBtn.setLayoutParams(alp);
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showAddAlarmDialog(); }
        });
        contentHost.addView(addBtn);

        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        contentHost.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        for (final AlarmStore.AlarmItem a : alarms) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackgroundColor(surface);
            card.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.bottomMargin = dp(8);
            card.setLayoutParams(clp);

            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            info.addView(makeText(String.format(Locale.US, "%02d:%02d", a.hour, a.minute), 34, a.enabled ? fg : fgSub));
            info.addView(makeText(a.label, 14, fgSub));
            card.addView(info);

            TextView toggle = makeFlatBtn(a.enabled ? "ON" : "OFF", a.enabled ? accent : MetroTheme.getElevatedSurfaceColor(this),
                    a.enabled ? onAccent : fg);
            toggle.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    a.enabled = !a.enabled;
                    AlarmStore.save(ClockActivity.this, alarms);
                    if (a.enabled) AlarmStore.schedule(ClockActivity.this, a);
                    else AlarmStore.cancel(ClockActivity.this, a.id);
                    renderContent();
                }
            });
            card.addView(toggle);

            card.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    new AlertDialog.Builder(ClockActivity.this)
                            .setTitle("Delete Alarm?")
                            .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface d, int w) {
                                    AlarmStore.cancel(ClockActivity.this, a.id);
                                    alarms.remove(a);
                                    AlarmStore.save(ClockActivity.this, alarms);
                                    renderContent();
                                }
                            }).setNegativeButton("Cancel", null).show();
                    return true;
                }
            });
            list.addView(card);
        }
    }

    private void showAddAlarmDialog() {
        Calendar c = Calendar.getInstance();
        new TimePickerDialog(this, new TimePickerDialog.OnTimeSetListener() {
            @Override
            public void onTimeSet(TimePicker view, final int hourOfDay, final int minute) {
                final EditText lbl = new EditText(ClockActivity.this);
                lbl.setHint("Alarm label");
                lbl.setText("Alarm");
                lbl.setTypeface(MetroFonts.light(ClockActivity.this));
                new AlertDialog.Builder(ClockActivity.this)
                        .setTitle(String.format(Locale.US, "Alarm %02d:%02d", hourOfDay, minute))
                        .setView(lbl)
                        .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                int id = (int) (System.currentTimeMillis() & 0xFFFF);
                                AlarmStore.AlarmItem item = new AlarmStore.AlarmItem(
                                        id, hourOfDay, minute, lbl.getText().toString().trim(), true);
                                alarms.add(item);
                                AlarmStore.save(ClockActivity.this, alarms);
                                AlarmStore.schedule(ClockActivity.this, item);
                                Toast.makeText(ClockActivity.this, "Alarm set", Toast.LENGTH_SHORT).show();
                                renderContent();
                            }
                        }).setNegativeButton("Cancel", null).show();
            }
        }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show();
    }

    private void renderWorldClockTab() {
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);
        int accent = MetroTheme.getAccentColor(this);

        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        sv.addView(box);
        contentHost.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        localClockTv = makeText("", 68, accent);
        box.addView(localClockTv);
        localDateTv = makeText("", 20, fgSub);
        localDateTv.setPadding(0, 0, 0, dp(18));
        box.addView(localDateTv);

        for (String[] city : WORLD_CITIES) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundColor(surface);
            row.setPadding(dp(14), dp(11), dp(14), dp(11));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(6);
            row.setLayoutParams(rlp);

            TextView name = makeText(city[0], 19, fg);
            name.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(name);

            TextView ct = makeText("", 22, accent);
            ct.setTag(city[1]);
            worldClockTvs.add(ct);
            row.addView(ct);
            box.addView(row);
        }
        updateLiveClocks();
    }

    private void updateLiveClocks() {
        Date now = new Date();
        if (localClockTv != null) {
            localClockTv.setText(new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(now));
        }
        if (localDateTv != null) {
            localDateTv.setText(new SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.getDefault()).format(now));
        }
        for (TextView tv : worldClockTvs) {
            String tzId = (String) tv.getTag();
            SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
            fmt.setTimeZone(TimeZone.getTimeZone(tzId));
            tv.setText(fmt.format(now));
        }
    }

    private void renderTimerTab() {
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(0, dp(16), 0, 0);

        timerDisplayTv = makeText(formatTimer(timerRemainingMs), 64, fg);
        timerDisplayTv.setPadding(0, dp(10), 0, dp(20));
        box.addView(timerDisplayTv);

        // Quick duration presets
        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        int[] mins = new int[] { 1, 5, 10, 15, 30 };
        for (final int m : mins) {
            TextView p = makeFlatBtn(m + "m", surface, fg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = dp(6);
            p.setLayoutParams(lp);
            p.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    timerRunning = false;
                    timerRemainingMs = m * 60 * 1000L;
                    renderContent();
                }
            });
            presets.addView(p);
        }
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.bottomMargin = dp(18);
        presets.setLayoutParams(plp);
        box.addView(presets);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        TextView startPause = makeFlatBtn(timerRunning ? "pause" : "start", accent, onAccent);
        startPause.setLayoutParams(new LinearLayout.LayoutParams(dp(130), dp(48)));
        startPause.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (timerRemainingMs <= 0L) timerRemainingMs = 60000L;
                timerRunning = !timerRunning;
                timerLastTick = SystemClock.elapsedRealtime();
                renderContent();
            }
        });
        btns.addView(startPause);

        View g = new View(this);
        g.setLayoutParams(new LinearLayout.LayoutParams(dp(12), 1));
        btns.addView(g);

        TextView reset = makeFlatBtn("reset", surface, fg);
        reset.setLayoutParams(new LinearLayout.LayoutParams(dp(110), dp(48)));
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                timerRunning = false;
                timerRemainingMs = 5 * 60 * 1000L;
                renderContent();
            }
        });
        btns.addView(reset);
        box.addView(btns);
        contentHost.addView(box);
    }

    private void renderStopwatchTab() {
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);
        int surface = MetroTheme.getSurfaceColor(this);
        int fg = MetroTheme.getPrimaryTextColor(this);
        int fgSub = MetroTheme.getSecondaryTextColor(this);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        swDisplayTv = makeText(formatStopwatch(swElapsedMs), 58, fg);
        swDisplayTv.setPadding(0, dp(14), 0, dp(18));
        box.addView(swDisplayTv);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        TextView startStop = makeFlatBtn(swRunning ? "pause" : "start", accent, onAccent);
        startStop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                swRunning = !swRunning;
                swLastTick = SystemClock.elapsedRealtime();
                renderContent();
            }
        });
        btns.addView(startStop);
        btns.addView(makeGap(10));

        TextView lap = makeFlatBtn("lap", surface, fg);
        lap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                laps.add(0, "Lap " + (laps.size() + 1) + "   —   " + formatStopwatch(swElapsedMs));
                renderContent();
            }
        });
        btns.addView(lap);
        btns.addView(makeGap(10));

        TextView reset = makeFlatBtn("reset", surface, fg);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                swRunning = false;
                swElapsedMs = 0L;
                laps.clear();
                renderContent();
            }
        });
        btns.addView(reset);
        box.addView(btns);

        ScrollView lapScroll = new ScrollView(this);
        LinearLayout.LayoutParams lslp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lslp.topMargin = dp(16);
        lapScroll.setLayoutParams(lslp);
        LinearLayout lapList = new LinearLayout(this);
        lapList.setOrientation(LinearLayout.VERTICAL);
        for (String l : laps) {
            TextView tv = makeText(l, 17, fgSub);
            tv.setPadding(dp(8), dp(6), dp(8), dp(6));
            lapList.addView(tv);
        }
        lapScroll.addView(lapList);
        box.addView(lapScroll);
        contentHost.addView(box);
    }

    private String formatTimer(long ms) {
        long s = Math.max(0L, (ms + 999) / 1000);
        long h = s / 3600;
        long m = (s % 3600) / 60;
        long sec = s % 60;
        return h > 0 ? String.format(Locale.US, "%02d:%02d:%02d", h, m, sec)
                     : String.format(Locale.US, "%02d:%02d", m, sec);
    }

    private String formatStopwatch(long ms) {
        long min = ms / 60000;
        long sec = (ms % 60000) / 1000;
        long cs = (ms % 1000) / 10;
        return String.format(Locale.US, "%02d:%02d.%02d", min, sec, cs);
    }

    private View makeGap(int dpVal) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(dpVal), 1));
        return v;
    }

    private TextView makeFlatBtn(String text, int bg, int fg) {
        TextView tv = makeText(text, 15, fg);
        tv.setBackgroundColor(bg);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(16), dp(11), dp(16), dp(11));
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
