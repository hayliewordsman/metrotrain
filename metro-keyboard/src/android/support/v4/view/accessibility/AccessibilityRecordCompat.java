package android.support.v4.view.accessibility;

import android.view.View;
import android.view.accessibility.AccessibilityRecord;

public class AccessibilityRecordCompat {
    private final AccessibilityRecord mRecord;

    public AccessibilityRecordCompat(Object record) {
        mRecord = (AccessibilityRecord) record;
    }

    public void setSource(View root, int virtualDescendantId) {
        if (mRecord != null) {
            mRecord.setSource(root, virtualDescendantId);
        }
    }
}
