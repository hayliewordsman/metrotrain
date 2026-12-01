package com.metrosuite.launcher;

import android.accessibilityservice.AccessibilityService;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Parcelable;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.widget.LinearLayout;
import android.widget.RemoteViews;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * Android 4.2.2 (API 17) Notification Capture Service.
 * Because NotificationListenerService was introduced in Android 4.3 (API 18),
 * this AccessibilityService captures TYPE_NOTIFICATION_STATE_CHANGED events,
 * inflates notification RemoteViews to extract titles & bodies, and retains
 * PendingIntents & API 16+ action buttons for the Metro Message Hub.
 */
public class MetroNotificationService extends AccessibilityService {

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            return;
        }
        CharSequence pkgCs = event.getPackageName();
        String pkg = pkgCs != null ? pkgCs.toString() : "";
        if (pkg.length() == 0 || pkg.equals(getPackageName())) {
            return;
        }

        // Reject Android Toast popups (e.g. "Saved" toasts from note apps):
        // Toasts emit TYPE_NOTIFICATION_STATE_CHANGED with className Toast$TN and null Notification data.
        CharSequence clsCs = event.getClassName();
        if (clsCs != null && clsCs.toString().toLowerCase().contains("toast")) {
            return;
        }
        Parcelable data = event.getParcelableData();
        if (!(data instanceof Notification)) {
            return;
        }

        String appName = resolveAppName(pkg);
        String title = "";
        String body = "";
        PendingIntent contentIntent = null;
        List<NotificationStore.ActionItem> actionItems = new ArrayList<NotificationStore.ActionItem>();
        long when = System.currentTimeMillis();

        Notification notif = (Notification) data;
            if ((notif.flags & Notification.FLAG_ONGOING_EVENT) != 0) {
                return; // Skip persistent ongoing system/service bars
            }
            contentIntent = notif.contentIntent;
            if (notif.when > 0) when = notif.when;

            // Extract full title & body from RemoteViews (bigContentView preferred, then contentView)
            List<String> extracted = new ArrayList<String>();
            if (notif.bigContentView != null) {
                extractRemoteViewsText(pkg, notif.bigContentView, extracted);
            }
            if (extracted.isEmpty() && notif.contentView != null) {
                extractRemoteViewsText(pkg, notif.contentView, extracted);
            }

            if (extracted.size() >= 1) {
                title = extracted.get(0);
            }
            if (extracted.size() >= 2) {
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i < extracted.size(); i++) {
                    if (sb.length() > 0) sb.append("\n");
                    sb.append(extracted.get(i));
                }
                body = sb.toString();
            }

            if (title.length() == 0 && notif.tickerText != null) {
                title = appName;
                body = notif.tickerText.toString();
            }

            // Extract Jelly Bean (API 16/17) Notification.Action buttons via reflection
            extractNotificationActions(notif, actionItems);

        // Fallback to AccessibilityEvent text list if RemoteViews was empty
        if (title.length() == 0 && body.length() == 0 && event.getText() != null) {
            StringBuilder sb = new StringBuilder();
            for (CharSequence cs : event.getText()) {
                if (cs != null && cs.length() > 0) {
                    if (sb.length() > 0) sb.append(" ");
                    sb.append(cs.toString());
                }
            }
            if (sb.length() > 0) {
                title = appName;
                body = sb.toString();
            }
        }

        if (title.length() == 0 && body.length() == 0) {
            return;
        }
        if (title.length() == 0) title = appName;

        String id = pkg + "_" + when + "_" + (title.hashCode() ^ body.hashCode());
        NotificationStore.CapturedNotification item = new NotificationStore.CapturedNotification(
                id, pkg, appName, title, body, when, false);
        item.contentIntent = contentIntent;
        item.actions = actionItems;
        NotificationStore.addNotification(getApplicationContext(), item);
    }

    @Override
    public void onInterrupt() {
        // Nothing to release
    }

    private String resolveAppName(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(ai);
            if (label != null && label.length() > 0) return label.toString();
        } catch (Throwable ignored) {}
        return pkg;
    }

    private void extractRemoteViewsText(String pkg, RemoteViews rv, List<String> out) {
        try {
            Context pkgCtx = createPackageContext(pkg, Context.CONTEXT_IGNORE_SECURITY);
            LinearLayout container = new LinearLayout(pkgCtx);
            View inflated = rv.apply(pkgCtx, container);
            collectTexts(inflated, out);
        } catch (Throwable ignored) {
            // Fall back cleanly if the source app uses custom remote views
        }
    }

    private void collectTexts(View view, List<String> out) {
        if (view == null) return;
        if (view instanceof TextView) {
            CharSequence cs = ((TextView) view).getText();
            if (cs != null) {
                String s = cs.toString().trim();
                if (s.length() > 0 && !out.contains(s)) {
                    out.add(s);
                }
            }
        } else if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                collectTexts(vg.getChildAt(i), out);
            }
        }
    }

    private void extractNotificationActions(Notification notif, List<NotificationStore.ActionItem> out) {
        try {
            Field actionsField = Notification.class.getDeclaredField("actions");
            actionsField.setAccessible(true);
            Object arr = actionsField.get(notif);
            if (arr instanceof Object[]) {
                Object[] actions = (Object[]) arr;
                for (Object a : actions) {
                    if (a == null) continue;
                    Field titleF = a.getClass().getField("title");
                    Field intentF = a.getClass().getField("actionIntent");
                    CharSequence t = (CharSequence) titleF.get(a);
                    PendingIntent pi = (PendingIntent) intentF.get(a);
                    if (t != null && pi != null) {
                        out.add(new NotificationStore.ActionItem(t.toString(), pi));
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    public static boolean isServiceEnabled(Context context) {
        try {
            int enabled = Settings.Secure.getInt(context.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED, 0);
            if (enabled == 0) return false;
            String services = Settings.Secure.getString(context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (TextUtils.isEmpty(services)) return false;
            String expected = context.getPackageName() + "/" + MetroNotificationService.class.getName();
            String shortExpected = context.getPackageName() + "/." + MetroNotificationService.class.getSimpleName();
            for (String s : services.split(":")) {
                if (s.equalsIgnoreCase(expected) || s.equalsIgnoreCase(shortExpected)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }
}
