package com.metrosuite.metrogram;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/**
 * Lightweight background TDLib keep-alive service (zero Google Play Services / FCM).
 * Posts native Android 4.2.2 notifications for incoming Telegram messages and bridges
 * direct inline replies with Metro Launcher's Message Hub.
 */
public class MetroGramService extends Service {

    public static final String ACTION_NEW_MESSAGE = "com.metrosuite.metrogram.NEW_MESSAGE";
    public static final String ACTION_SEND_REPLY  = "com.metrosuite.metrogram.SEND_REPLY";
    public static final String EXTRA_CHAT_ID      = "chat_id";
    public static final String EXTRA_TITLE        = "title";
    public static final String EXTRA_BODY         = "body";
    public static final String EXTRA_TEXT         = "text";

    private static final int FOREGROUND_ID = 4201;

    @Override
    public void onCreate() {
        super.onCreate();
        TdBridge td = TdBridge.getInstance(this);
        td.setIncomingCallback(new TdBridge.IncomingMessageCallback() {
            @Override
            public void onIncomingMessage(long chatId, String chatTitle, String senderName, String text) {
                postIncomingNotification(chatId, chatTitle, senderName, text);
            }
        });
        td.ensureStarted();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (MetroGramPrefs.isKeepAliveEnabled(this)) {
            Intent open = new Intent(this, MetroGramActivity.class);
            PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n = new Notification.Builder(this)
                    .setContentTitle("MetroGram")
                    .setContentText("Connected to Telegram (TDLib)")
                    .setSmallIcon(R.drawable.ic_launcher)
                    .setContentIntent(pi)
                    .setOngoing(true)
                    .getNotification();
            startForeground(FOREGROUND_ID, n);
        } else {
            stopForeground(true);
        }
        return START_STICKY;
    }

    private void postIncomingNotification(long chatId, String chatTitle, String senderName, String text) {
        String title = (chatTitle != null && chatTitle.length() > 0) ? chatTitle : senderName;
        String body = (senderName != null && !senderName.equals(title) && senderName.length() > 0)
                ? (senderName + ": " + text) : text;

        Intent open = new Intent(this, MetroGramActivity.class);
        open.putExtra(EXTRA_CHAT_ID, chatId);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                this, (int) (chatId & 0x7FFFFFFF), open, PendingIntent.FLAG_UPDATE_CURRENT);

        Notification n = new Notification.Builder(this)
                .setContentTitle(title)
                .setContentText(body)
                .setTicker(title + ": " + body)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE)
                .getNotification();

        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.notify(4300 + (int) (Math.abs(chatId) % 500), n);

        // Broadcast directly to Metro Launcher's Message Hub for inline Telegram replies
        if (MetroGramPrefs.isHubSyncEnabled(this)) {
            Intent hub = new Intent(ACTION_NEW_MESSAGE);
            hub.putExtra(EXTRA_CHAT_ID, chatId);
            hub.putExtra(EXTRA_TITLE, title);
            hub.putExtra(EXTRA_BODY, body);
            sendBroadcast(hub);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
