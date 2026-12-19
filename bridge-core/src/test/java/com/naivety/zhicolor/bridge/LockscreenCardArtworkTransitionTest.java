package com.naivety.zhicolor.bridge;

import android.view.View;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class LockscreenCardArtworkTransitionTest {
    private interface Callback {}
    private static final class Listener {}
    private record Action(int b, Listener c) implements Callback {}

    private static final class Cover extends View {
        Cover() { super(null); }
    }

    private static final class Transition {
        final List<View> excluded = new ArrayList<>();
        void m(View target) { excluded.add(target); }
    }

    private static final class Builder {
        final Cover g = new Cover();
        Transition d(boolean entering, Callback start, Callback end) { return new Transition(); }
    }

    private static final class UnknownBuilder {
        final Cover g = new Cover();
        Object d(boolean entering, Callback start, Callback end) { return new Object(); }
    }

    private static LockscreenCardArtworkTransition binding() throws ReflectiveOperationException {
        return new LockscreenCardArtworkTransition(Builder.class, Cover.class, Transition.class,
                Callback.class, Action.class, Listener.class);
    }

    @Test public void exitingExcludesOnlyTheCoverAndItsOptionalButton() throws Exception {
        LockscreenCardArtworkTransition binding = binding();
        Builder builder = new Builder();
        Listener listener = new Listener();
        Action start = new Action(2, listener);
        Action end = new Action(3, listener);
        Transition transition = builder.d(false, start, end);
        View cover = binding.returningArtwork(builder, transition, false, start, end);
        assertSame(builder.g, cover);
        binding.excludeFromLayout(transition, cover, null);
        assertEquals(List.of(builder.g), transition.excluded);

        Transition next = builder.d(false, start, end);
        View button = new View(null);
        binding.excludeFromLayout(next, cover, button);
        assertEquals(List.of(builder.g, button), next.excluded);
        assertEquals(1, transition.excluded.size());
    }

    @Test public void enteringAndNonAnimatedSnapsKeepNativeTransitions() throws Exception {
        LockscreenCardArtworkTransition binding = binding();
        Builder builder = new Builder();
        Transition transition = new Transition();
        Listener listener = new Listener();
        assertNull(binding.returningArtwork(builder, transition, true,
                new Action(0, listener), new Action(1, listener)));
        assertNull(binding.returningArtwork(builder, transition, true,
                new Action(2, listener), new Action(3, listener)));
        assertNull(binding.returningArtwork(builder, transition, false,
                new Action(4, listener), new Action(5, listener)));
        assertNull(binding.returningArtwork(builder, transition, false, null, null));
        assertTrue(transition.excluded.isEmpty());
    }

    @Test public void unrelatedReceiverOrMismatchedCallbacksAreIgnored() throws Exception {
        LockscreenCardArtworkTransition binding = binding();
        Builder builder = new Builder();
        Transition transition = new Transition();
        Listener listener = new Listener();
        Action start = new Action(2, listener);
        Action end = new Action(3, listener);
        assertNull(binding.returningArtwork(new Object(), transition, false, start, end));
        assertNull(binding.returningArtwork(builder, new Object(), false, start, end));
        assertNull(binding.returningArtwork(builder, transition, false, start, new Action(3, new Listener())));
        assertNull(binding.returningArtwork(builder, transition, false, end, start));
        assertNull(binding.returningArtwork(builder, transition, false, start, new Object()));
        assertTrue(transition.excluded.isEmpty());
    }

    @Test public void enteringExcludesOnlyTranslationButtonWithoutTouchingCover() throws Exception {
        LockscreenCardArtworkTransition binding = binding();
        Builder builder = new Builder();
        Listener listener = new Listener();
        Action enterStart = new Action(0, listener);
        Action enterEnd = new Action(1, listener);
        Transition enterTransition = builder.d(true, enterStart, enterEnd);

        View cover = binding.enteringArtwork(builder, enterTransition, true, enterStart, enterEnd);
        assertSame(builder.g, cover);

        View button = new View(null);
        binding.excludeViewFromLayout(enterTransition, button);
        binding.excludeViewFromLayout(enterTransition, null);
        assertEquals(List.of(button), enterTransition.excluded);

        // Exiting, snap, or mismatched arguments must never match enteringArtwork.
        assertNull(binding.enteringArtwork(builder, enterTransition, false, enterStart, enterEnd));
        assertNull(binding.enteringArtwork(builder, enterTransition, true,
                new Action(2, listener), new Action(3, listener)));
        assertNull(binding.enteringArtwork(builder, enterTransition, true,
                enterStart, new Action(1, new Listener())));
        assertNull(binding.enteringArtwork(builder, enterTransition, true, null, enterEnd));
    }

    @Test public void incompatiblePluginTypesDoNotBind() {
        assertThrows(NoSuchMethodException.class, () -> new LockscreenCardArtworkTransition(
                UnknownBuilder.class, Cover.class, Transition.class, Callback.class,
                Action.class, Listener.class));
        assertThrows(NoSuchMethodException.class, () -> new LockscreenCardArtworkTransition(
                Builder.class, Cover.class, Object.class, Callback.class,
                Action.class, Listener.class));
        assertThrows(NoSuchFieldException.class, () -> new LockscreenCardArtworkTransition(
                Builder.class, View.class, Transition.class, Callback.class,
                Action.class, Listener.class));
    }
}
