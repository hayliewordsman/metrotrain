package com.metrosuite.clock;

import android.app.Activity;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Vibrator;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.metrosuite.theme.MetroFonts;
import com.metrosuite.theme.MetroTheme;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class AlarmRingActivity extends Activity {

    private Ringtone ringtone;
    private Vibrator vibrator;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        final int id = getIntent().getIntExtra("alarm_id", 0);
        final String label = getIntent().getStringExtra("alarm_label");
        int accent = MetroTheme.getAccentColor(this);
        int onAccent = MetroTheme.contrastTextColor(accent);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(0xFF000000);
        root.setPadding(dp(28), dp(28), dp(28), dp(28));

        TextView timeTv = makeText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()), 82, 0xFFFFFFFF);
        root.addView(timeTv);
        TextView lblTv = makeText(label != null && label.length() > 0 ? label : "Metro Alarm", 28, accent);
        lblTv.setPadding(0, dp(8), 0, dp(36));
        root.addView(lblTv);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));

        TextView snooze = makeText("snooze 5m", 20, 0xFFFFFFFF);
        snooze.setBackgroundColor(0xFF333333);
        snooze.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        slp.rightMargin = dp(12);
        snooze.setLayoutParams(slp);
        snooze.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopAlert();
                AlarmStore.scheduleSnooze(AlarmRingActivity.this, id, label != null ? label : "Alarm", 5);
                Toast.makeText(AlarmRingActivity.this, "Snoozed for 5 minutes", Toast.LENGTH_SHORT).show();
                finish();
            }
        });
        btnRow.addView(snooze);

        TextView dismiss = makeText("dismiss", 20, onAccent);
        dismiss.setBackgroundColor(accent);
        dismiss.setGravity(Gravity.CENTER);
        dismiss.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        dismiss.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopAlert();
                finish();
            }
        });
        btnRow.addView(dismiss);
        root.addView(btnRow);
        setContentView(root);

        startAlert();
    }

    private void startAlert() {
        try {
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            ringtone = RingtoneManager.getRingtone(this, uri);
            if (ringtone != null) ringtone.play();
        } catch (Throwable ignored) {}
        try {
            vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (vibrator != null) vibrator.vibrate(new long[] { 0, 500, 400 }, 0);
        } catch (Throwable ignored) {}
    }

    private void stopAlert() {
        if (ringtone != null) {
            try { ringtone.stop(); } catch (Throwable ignored) {}
        }
        if (vibrator != null) {
            try { vibrator.cancel(); } catch (Throwable ignored) {}
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopAlert();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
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
