package com.naivety.zhicolor.bridge;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class OfficialLyricViewportSupportCascadeDirtyTest {

    private static final class FakeRow {
        float translationY;
        float alpha = 1f;
    }

    @Test
    public void tracksDirtyPropertiesAndClearsOnReturnToRest() {
        OfficialLyricViewportSupport.CascadeDirtyPropertyTracker<FakeRow> tracker =
                new OfficialLyricViewportSupport.CascadeDirtyPropertyTracker<>();
        FakeRow row = new FakeRow();

        assertFalse(tracker.hasAnyDirty());
        tracker.recordTranslation(row, 240f);
        assertTrue(tracker.hasAnyDirty());
        assertTrue(tracker.isDirtyTranslation(row));

        tracker.recordAlpha(row, 0.35f);
        tracker.recordTranslation(row, 0f);
        assertFalse(tracker.isDirtyTranslation(row));
        assertTrue("still dirty until alpha returns to 1f", tracker.hasAnyDirty());

        tracker.recordAlpha(row, 1f);
        assertFalse(tracker.hasAnyDirty());
    }

    @Test
    public void clearIfDirtyResetsRecycledRowAndPreservesUntouchedOemRow() {
        OfficialLyricViewportSupport.CascadeDirtyPropertyTracker<FakeRow> tracker =
                new OfficialLyricViewportSupport.CascadeDirtyPropertyTracker<>();

        FakeRow zhiRow = new FakeRow();
        zhiRow.translationY = 560f;
        zhiRow.alpha = 0.25f;
        tracker.recordTranslation(zhiRow, zhiRow.translationY);
        tracker.recordAlpha(zhiRow, zhiRow.alpha);

        FakeRow oemRow = new FakeRow();
        oemRow.translationY = 48f;
        oemRow.alpha = 0.6f;

        assertFalse("untouched OEM row must never be altered",
                tracker.clearIfDirty(
                        oemRow,
                        r -> r.translationY = 0f,
                        r -> r.alpha = 1f));
        assertEquals(48f, oemRow.translationY, 0.0001f);
        assertEquals(0.6f, oemRow.alpha, 0.0001f);

        assertTrue("ZHIColor-mutated row must be reset on recycle/detach",
                tracker.clearIfDirty(
                        zhiRow,
                        r -> r.translationY = 0f,
                        r -> r.alpha = 1f));
        assertEquals(0f, zhiRow.translationY, 0.0001f);
        assertEquals(1f, zhiRow.alpha, 0.0001f);
        assertFalse(tracker.hasAnyDirty());
    }
}
