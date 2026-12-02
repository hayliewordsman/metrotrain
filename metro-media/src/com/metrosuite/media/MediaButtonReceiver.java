package com.metrosuite.media;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

/**
 * Receives hardware / headset / Bluetooth / lock screen media keys routed by the system's
 * AudioService (registerMediaButtonEventReceiver) plus the legacy Metro
 * "com.metrosuite.media.CONTROL" broadcast, and forwards them to {@link MusicService}.
 */
public class MediaButtonReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = null;
        if (Intent.ACTION_MEDIA_BUTTON.equals(intent.getAction())) {
            KeyEvent ev = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            if (ev == null || ev.getAction() != KeyEvent.ACTION_DOWN || ev.getRepeatCount() > 0) return;
            switch (ev.getKeyCode()) {
                case KeyEvent.KEYCODE_HEADSETHOOK:
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                    action = MusicService.ACTION_TOGGLE; break;
                case KeyEvent.KEYCODE_MEDIA_PLAY:
                    action = MusicService.ACTION_PLAY; break;
                case KeyEvent.KEYCODE_MEDIA_PAUSE:
                    action = MusicService.ACTION_PAUSE; break;
                case KeyEvent.KEYCODE_MEDIA_NEXT:
                    action = MusicService.ACTION_NEXT; break;
                case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                    action = MusicService.ACTION_PREV; break;
                case KeyEvent.KEYCODE_MEDIA_STOP:
                    action = MusicService.ACTION_PAUSE; break;
                default:
                    return;
            }
            if (isOrderedBroadcast()) abortBroadcast();
        } else if ("com.metrosuite.media.CONTROL".equals(intent.getAction())) {
            String cmd = intent.getStringExtra("cmd");
            if ("play_pause".equals(cmd)) action = MusicService.ACTION_TOGGLE;
            else if ("next".equals(cmd)) action = MusicService.ACTION_NEXT;
            else if ("prev".equals(cmd)) action = MusicService.ACTION_PREV;
        }
        // Only forward to a running player; never cold-start music from a stray key press.
        if (action != null && MusicService.get() != null) {
            MusicService.command(context, action);
        }
    }
}
