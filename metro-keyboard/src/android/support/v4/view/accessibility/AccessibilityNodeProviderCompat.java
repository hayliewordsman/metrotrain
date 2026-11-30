package android.support.v4.view.accessibility;

import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;

import java.util.List;

public class AccessibilityNodeProviderCompat {
    private final AccessibilityNodeProvider mProvider = new AccessibilityNodeProvider() {
        @Override
        public AccessibilityNodeInfo createAccessibilityNodeInfo(int virtualViewId) {
            AccessibilityNodeInfoCompat compat = AccessibilityNodeProviderCompat.this.createAccessibilityNodeInfo(virtualViewId);
            return compat != null ? compat.getInfo() : null;
        }

        @Override
        public boolean performAction(int virtualViewId, int action, Bundle arguments) {
            return AccessibilityNodeProviderCompat.this.performAction(virtualViewId, action, arguments);
        }
    };

    public AccessibilityNodeProvider getProvider() {
        return mProvider;
    }

    public AccessibilityNodeInfoCompat createAccessibilityNodeInfo(int virtualViewId) {
        return null;
    }

    public boolean performAction(int virtualViewId, int action, Bundle arguments) {
        return false;
    }

    public List<AccessibilityNodeInfoCompat> findAccessibilityNodeInfosByText(String text, int virtualViewId) {
        return null;
    }
}
