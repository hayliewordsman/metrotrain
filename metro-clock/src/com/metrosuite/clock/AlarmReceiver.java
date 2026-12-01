package com.metrosuite.clock;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Intent ring = new Intent(context, AlarmRingActivity.class);
        ring.putExtra("alarm_id", intent.getIntExtra("alarm_id", 0));
        ring.putExtra("alarm_label", intent.getStringExtra("alarm_label"));
        ring.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        context.startActivity(ring);
    }
}
