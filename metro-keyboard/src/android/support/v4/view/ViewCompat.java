package android.support.v4.view;

import android.support.v4.view.accessibility.AccessibilityNodeInfoCompat;
import android.view.View;

public class ViewCompat {
    public static void setAccessibilityDelegate(View v, AccessibilityDelegateCompat delegate) {
        if (v != null) {
            v.setAccessibilityDelegate(delegate != null ? delegate.getBridge() : null);
        }
    }

    public static void onInitializeAccessibilityNodeInfo(View v, AccessibilityNodeInfoCompat info) {
        if (v != null && info != null) {
            v.onInitializeAccessibilityNodeInfo(info.getInfo());
        }
    }
}
