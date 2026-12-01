package com.metrosuite.metrogram;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Handles direct inline Telegram replies sent from Metro Launcher's Message Hub,
 * and restarts the TDLib keep-alive service on boot if enabled.
 */
public class MetroGramReplyReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            if (MetroGramPrefs.isKeepAliveEnabled(context) && MetroGramPrefs.hasApiCredentials(context)) {
                context.startService(new Intent(context, MetroGramService.class));
            }
            return;
        }
        if (MetroGramService.ACTION_SEND_REPLY.equals(action)) {
            long chatId = intent.getLongExtra(MetroGramService.EXTRA_CHAT_ID, 0L);
            String text = intent.getStringExtra(MetroGramService.EXTRA_TEXT);
            if (chatId != 0L && text != null && text.trim().length() > 0) {
                TdBridge td = TdBridge.getInstance(context);
                td.ensureStarted();
                td.sendTextMessage(chatId, text.trim(), 0L);
            }
        }
    }
}
