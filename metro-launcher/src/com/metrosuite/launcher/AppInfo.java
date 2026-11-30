package com.metrosuite.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Represents a launchable application installed on the Android 4.2.2 tablet.
 */
public final class AppInfo {
    public final String label;
    public final String packageName;
    public final String className;
    public final Drawable icon;
    public final char sectionLetter;

    public AppInfo(String label, String packageName, String className, Drawable icon) {
        this.label = label != null ? label : packageName;
        this.packageName = packageName;
        this.className = className;
        this.icon = icon;
        this.sectionLetter = computeSection(this.label);
    }

    public String componentKey() {
        return packageName + "/" + className;
    }

    public Intent buildLaunchIntent() {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);
        intent.setComponent(new ComponentName(packageName, className));
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        return intent;
    }

    public static char computeSection(String label) {
        if (label == null || label.length() == 0) return '#';
        char c = Character.toLowerCase(label.trim().charAt(0));
        if (c >= 'a' && c <= 'z') return c;
        return '#';
    }

    public static List<AppInfo> loadInstalledApps(Context context) {
        PackageManager pm = context.getPackageManager();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(mainIntent, 0);
        List<AppInfo> apps = new ArrayList<AppInfo>();
        String selfPkg = context.getPackageName();

        if (resolved != null) {
            for (ResolveInfo ri : resolved) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                String cls = ri.activityInfo.name;
                // Exclude LauncherActivity itself from the app list; keep Settings/Hub accessible as built-ins
                if (selfPkg.equals(pkg) && cls.endsWith("LauncherActivity")) {
                    continue;
                }
                CharSequence lbl = ri.loadLabel(pm);
                Drawable ic = null;
                try {
                    ic = ri.loadIcon(pm);
                } catch (Throwable ignored) {}
                apps.add(new AppInfo(lbl != null ? lbl.toString() : pkg, pkg, cls, ic));
            }
        }

        final Collator collator = Collator.getInstance(Locale.getDefault());
        Collections.sort(apps, new Comparator<AppInfo>() {
            @Override
            public int compare(AppInfo a, AppInfo b) {
                return collator.compare(a.label.toLowerCase(Locale.getDefault()),
                        b.label.toLowerCase(Locale.getDefault()));
            }
        });
        return apps;
    }

    public static Map<String, AppInfo> indexByComponent(List<AppInfo> apps) {
        Map<String, AppInfo> map = new HashMap<String, AppInfo>();
        for (AppInfo a : apps) {
            map.put(a.componentKey(), a);
            if (!map.containsKey(a.packageName)) {
                map.put(a.packageName, a);
            }
        }
        return map;
    }
}
