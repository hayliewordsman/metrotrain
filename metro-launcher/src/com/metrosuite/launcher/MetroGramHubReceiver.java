package com.metrosuite.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Receives incoming Telegram messages broadcast by MetroGram so Metro Launcher's
 * Message Hub can display them and send direct inline Telegram replies.
 */
public class MetroGramHubReceiver extends BroadcastReceiver {
    public static final String ACTION_NEW_MESSAGE = "com.metrosuite.metrogram.NEW_MESSAGE";
    public static final String ACTION_SEND_REPLY  = "com.metrosuite.metrogram.SEND_REPLY";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_NEW_MESSAGE.equals(intent.getAction())) return;
        long chatId = intent.getLongExtra("chat_id", 0L);
        String title = intent.getStringExtra("title");
        String body = intent.getStringExtra("body");
        if (chatId == 0L || body == null || body.length() == 0) return;

        long now = System.currentTimeMillis();
        NotificationStore.CapturedNotification item = new NotificationStore.CapturedNotification(
                "mg_" + chatId + "_" + now,
                "metrogram:" + chatId,
                "MetroGram",
                title != null && title.length() > 0 ? title : "Telegram",
                body,
                now,
                false);
        NotificationStore.addNotification(context, item);
    }
}
