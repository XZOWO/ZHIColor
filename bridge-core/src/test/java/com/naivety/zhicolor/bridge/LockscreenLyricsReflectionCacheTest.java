package com.naivety.zhicolor.bridge;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.Test;
import static org.junit.Assert.*;

public class LockscreenLyricsReflectionCacheTest {
    private static class BaseTarget {
        @SuppressWarnings("unused")
        private int q = 42;

        @SuppressWarnings("unused")
        private int getScrollState() {
            return 2;
        }

        @SuppressWarnings("unused")
        private void smoothScrollBy(int dx, int dy) {}
    }

    private static final class SubTarget extends BaseTarget {}

    @Test
    public void cachesInheritedPrivateMembersAndMissingLookupsWithoutThrowing() throws Exception {
        Method scrollMethodFirst = LockscreenLyricsModule.resolveCachedNoArgMethod(
                SubTarget.class, "getScrollState");
        Method scrollMethodSecond = LockscreenLyricsModule.resolveCachedNoArgMethod(
                SubTarget.class, "getScrollState");
        assertNotNull(scrollMethodFirst);
        assertSame(scrollMethodFirst, scrollMethodSecond);
        assertEquals(2, scrollMethodFirst.invoke(new SubTarget()));

        Method twoIntFirst = LockscreenLyricsModule.resolveCachedTwoIntMethod(
                SubTarget.class, "smoothScrollBy");
        Method twoIntSecond = LockscreenLyricsModule.resolveCachedTwoIntMethod(
                SubTarget.class, "smoothScrollBy");
        assertNotNull(twoIntFirst);
        assertSame(twoIntFirst, twoIntSecond);

        Field fieldFirst = LockscreenLyricsModule.resolveCachedField(SubTarget.class, "q");
        Field fieldSecond = LockscreenLyricsModule.resolveCachedField(SubTarget.class, "q");
        assertNotNull(fieldFirst);
        assertSame(fieldFirst, fieldSecond);
        assertEquals(42, fieldFirst.getInt(new SubTarget()));

        assertNull(LockscreenLyricsModule.resolveCachedNoArgMethod(SubTarget.class, "getCurrentList"));
        assertNull(LockscreenLyricsModule.resolveCachedNoArgMethod(SubTarget.class, "getCurrentList"));
        assertNull(LockscreenLyricsModule.resolveCachedTwoIntMethod(SubTarget.class, "missingTwoInt"));
        assertNull(LockscreenLyricsModule.resolveCachedField(SubTarget.class, "missingField"));
    }
}
