package com.metrosuite.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.app.ActivityManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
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
    /**
     * Icon pre-rendered into its own square bitmap. Never hand the PackageManager Drawable to
     * views directly: one Drawable instance has one set of bounds, so sharing it between the
     * Start tile, All Apps, taskbar and overlay made icons draw at another view's size and
     * spill outside their tiles.
     */
    public final Bitmap iconBitmap;
    public final char sectionLetter;

    public AppInfo(String label, String packageName, String className, Bitmap iconBitmap) {
        this.label = label != null ? label : packageName;
        this.packageName = packageName;
        this.className = className;
        this.iconBitmap = iconBitmap;
        this.sectionLetter = computeSection(this.label);
    }

    public boolean hasIcon() {
        return iconBitmap != null;
    }

    /** A fresh Drawable for one view (each view gets its own bounds). */
    public Drawable newIcon(Resources res) {
        if (iconBitmap == null) return null;
        BitmapDrawable d = new BitmapDrawable(res, iconBitmap);
        d.setFilterBitmap(true);
        return d;
    }

    /** Renders any icon (odd sizes, non-square, nine-patch, state lists) into a centred square. */
    static Bitmap normalizeIcon(Drawable d, int size) {
        if (d == null || size <= 0) return null;
        try {
            Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            int iw = d.getIntrinsicWidth();
            int ih = d.getIntrinsicHeight();
            if (iw <= 0 || ih <= 0) {
                iw = size;
                ih = size;
            }
            float scale = Math.min(size / (float) iw, size / (float) ih);
            int w = Math.max(1, Math.round(iw * scale));
            int h = Math.max(1, Math.round(ih * scale));
            int l = (size - w) / 2;
            int t = (size - h) / 2;
            Drawable copy = d.getConstantState() != null ? d.getConstantState().newDrawable().mutate() : d;
            copy.setBounds(l, t, l + w, t + h);
            copy.draw(c);
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Drawable loadHiResIcon(PackageManager pm, ResolveInfo ri, int density) {
        try {
            int res = ri.getIconResource();
            if (res != 0 && density > 0) {
                Resources r = pm.getResourcesForApplication(ri.activityInfo.applicationInfo);
                Drawable d = r.getDrawableForDensity(res, density);
                if (d != null) return d;
            }
        } catch (Throwable ignored) {}
        try {
            return ri.loadIcon(pm);
        } catch (Throwable t) {
            return null;
        }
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
        int density = 0;
        int size = 0;
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            density = am.getLauncherLargeIconDensity();
            size = am.getLauncherLargeIconSize();
        } catch (Throwable ignored) {}
        float dpi = context.getResources().getDisplayMetrics().density;
        // Big enough for medium/wide Start tiles, capped to keep memory low on 1 GB tablets.
        size = Math.min(Math.max(size, Math.round(72 * dpi)), 192);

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
                Bitmap ic = normalizeIcon(loadHiResIcon(pm, ri, density), size);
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
