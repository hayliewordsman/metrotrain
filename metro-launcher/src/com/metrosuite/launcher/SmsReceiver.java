package com.metrosuite.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.telephony.SmsMessage;

/**
 * Receives incoming SMS broadcasts on Android 4.2.2 to update the Message Hub
 * and live Messaging tile immediately.
 */
public class SmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !"android.provider.Telephony.SMS_RECEIVED".equals(intent.getAction())) {
            return;
        }
        try {
            Bundle bundle = intent.getExtras();
            if (bundle != null) {
                Object[] pdus = (Object[]) bundle.get("pdus");
                if (pdus != null && pdus.length > 0) {
                    StringBuilder body = new StringBuilder();
                    String sender = "";
                    for (Object pdu : pdus) {
                        SmsMessage msg = SmsMessage.createFromPdu((byte[]) pdu);
                        if (msg != null) {
                            if (sender.length() == 0 && msg.getOriginatingAddress() != null) {
                                sender = msg.getOriginatingAddress();
                            }
                            if (msg.getMessageBody() != null) {
                                body.append(msg.getMessageBody());
                            }
                        }
                    }
                    if (sender.length() > 0 && body.length() > 0) {
                        String name = NotificationStore.lookupContactName(context, sender);
                        NotificationStore.CapturedNotification n = new NotificationStore.CapturedNotification(
                                "sms_" + System.currentTimeMillis() + "_" + sender.hashCode(),
                                "sms:" + sender,
                                "SMS",
                                name,
                                body.toString(),
                                System.currentTimeMillis(),
                                false
                        );
                        NotificationStore.addNotification(context.getApplicationContext(), n);
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {}
        context.sendBroadcast(new Intent(NotificationStore.ACTION_NOTIFICATIONS_UPDATED));
    }
}
