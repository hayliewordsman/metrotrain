package android.support.v4.view;

import android.support.v4.view.accessibility.AccessibilityNodeInfoCompat;
import android.support.v4.view.accessibility.AccessibilityNodeProviderCompat;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;

public class AccessibilityDelegateCompat {
    private final View.AccessibilityDelegate mDelegate = new View.AccessibilityDelegate() {
        @Override
        public AccessibilityNodeProvider getAccessibilityNodeProvider(View host) {
            AccessibilityNodeProviderCompat p = AccessibilityDelegateCompat.this.getAccessibilityNodeProvider(host);
            return p != null ? p.getProvider() : super.getAccessibilityNodeProvider(host);
        }
    };

    public View.AccessibilityDelegate getBridge() {
        return mDelegate;
    }

    public AccessibilityNodeProviderCompat getAccessibilityNodeProvider(View host) {
        return null;
    }

    public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfoCompat info) {
        if (host != null && info != null) {
            host.onInitializeAccessibilityNodeInfo(info.getInfo());
        }
    }
}
