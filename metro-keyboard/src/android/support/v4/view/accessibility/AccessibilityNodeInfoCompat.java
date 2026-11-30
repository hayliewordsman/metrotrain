package android.support.v4.view.accessibility;

import android.graphics.Rect;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

public class AccessibilityNodeInfoCompat {
    public static final int ACTION_ACCESSIBILITY_FOCUS = AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS;
    public static final int ACTION_CLEAR_ACCESSIBILITY_FOCUS = AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS;

    private final AccessibilityNodeInfo mInfo;

    public AccessibilityNodeInfoCompat(AccessibilityNodeInfo info) {
        mInfo = info;
    }

    public AccessibilityNodeInfo getInfo() {
        return mInfo;
    }

    public static AccessibilityNodeInfoCompat obtain() {
        return new AccessibilityNodeInfoCompat(AccessibilityNodeInfo.obtain());
    }

    public static AccessibilityNodeInfoCompat obtain(View source) {
        return new AccessibilityNodeInfoCompat(AccessibilityNodeInfo.obtain(source));
    }

    public void addChild(View root, int virtualDescendantId) {
        mInfo.addChild(root, virtualDescendantId);
    }

    public void setPackageName(CharSequence packageName) {
        mInfo.setPackageName(packageName);
    }

    public void setClassName(CharSequence className) {
        mInfo.setClassName(className);
    }

    public void setContentDescription(CharSequence contentDescription) {
        mInfo.setContentDescription(contentDescription);
    }

    public void setBoundsInParent(Rect bounds) {
        mInfo.setBoundsInParent(bounds);
    }

    public void setBoundsInScreen(Rect bounds) {
        mInfo.setBoundsInScreen(bounds);
    }

    public void setParent(View parent) {
        mInfo.setParent(parent);
    }

    public void setSource(View root, int virtualDescendantId) {
        mInfo.setSource(root, virtualDescendantId);
    }

    public void setEnabled(boolean enabled) {
        mInfo.setEnabled(enabled);
    }

    public void setVisibleToUser(boolean visibleToUser) {
        mInfo.setVisibleToUser(visibleToUser);
    }

    public void addAction(int action) {
        mInfo.addAction(action);
    }
}
