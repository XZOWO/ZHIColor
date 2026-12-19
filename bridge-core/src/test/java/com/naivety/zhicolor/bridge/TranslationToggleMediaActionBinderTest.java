package com.naivety.zhicolor.bridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

/**
 * Stub-based tests for the media-card model operations. The binder reaches the stubs through the
 * same name-based reflection it uses against SystemUI, so the fake classes intentionally mirror
 * OplusMediaButtonEx / MediaAction method names.
 *
 * <p>The PlaybackState.CustomAction-mapped branch needs a real CustomAction instance and is
 * covered by device validation; the fallback locator added for QQ Music / KuGou (original) is
 * fully covered here.</p>
 */
public class TranslationToggleMediaActionBinderTest {
    @Test public void repeatedMediaRebindReusesCanonicalIconWithoutPackageContextRecreation() throws Exception {
        int[] loads={0}; Object icon=new Object();
        TranslationToggleMediaActionBinder binder=new TranslationToggleMediaActionBinder(new FakeHost(),
                (context,pkg)->{loads[0]++; return new TranslationToggleMediaActionBinder.TranslationIcon(icon,null);});
        java.lang.reflect.Method find=TranslationToggleMediaActionBinder.class.getDeclaredMethod(
                "findTranslationIcon",Context.class,String.class);
        find.setAccessible(true);
        for(int i=0;i<40;i++) assertSame(icon,
                ((TranslationToggleMediaActionBinder.TranslationIcon)find.invoke(binder,null,"com.apple.android.music")).icon);
        assertEquals(1,loads[0]);
    }

    public static final class FakeMediaAction {
        Runnable action;
        CharSequence contentDescription;
        final FakeMediaActionEx ex = new FakeMediaActionEx();

        public Runnable getAction() {
            return action;
        }

        public void setAction(Runnable action) {
            this.action = action;
        }

        public CharSequence getContentDescription() { return contentDescription; }

        public void setContentDescription(CharSequence value) {
            this.contentDescription = value;
        }

        public Object getIcon() {
            return null;
        }

        public FakeMediaActionEx getMediaActionEx() {
            return ex;
        }
    }

    public static final class FakeMediaActionEx {
        Object icon;
        Object iconForAod;
    }

    public static final class FakeMediaButtonEx {
        final List<Object> rule0CustomActions = new ArrayList<>();
        Object heartAction;
        boolean hasCustomAction;

        public List<Object> getRule0CustomActions() {
            return rule0CustomActions;
        }

        public void setRule0CustomActions(List<?> actions) {
            rule0CustomActions.clear();
            rule0CustomActions.addAll(actions);
        }

        public Object getHeartAction() {
            return heartAction;
        }

        public boolean getHasCustomAction() { return hasCustomAction; }

        public void setHasCustomAction(boolean value) { hasCustomAction = value; }
    }

    public static final class FakeMediaButton {
        final FakeMediaButtonEx ex = new FakeMediaButtonEx();

        public FakeMediaButtonEx getMediaButtonEx() {
            return ex;
        }
    }

    private static final class FakeHost implements TranslationToggleMediaActionBinder.Host {
        final Map<String, Boolean> translationEnabled = new HashMap<>();
        int toggleClicks;

        @Override
        public Context currentApplicationContext() {
            return null;
        }

        @Override
        public String logProcessName() {
            return "test";
        }

        @Override
        public boolean isLyricInfoTranslationEnabled(String packageName) {
            return translationEnabled.getOrDefault(packageName, Boolean.TRUE);
        }

        @Override
        public String actionDescription(String packageName) {
            return TranslationActionPresentationPolicy.contentDescription(isLyricInfoTranslationEnabled(packageName));
        }

        @Override
        public void rememberTranslationIconFingerprint(Drawable drawable) {
        }

        @Override
        public void onTranslationToggleClicked(String packageName) {
            toggleClicks++;
        }
    }

    // ColorOS 17's main mapper returns an immutable container and may discard semantic custom0.
    public static final class FakeMainActions {
        final Object action0, previous, play, next, cast;

        FakeMainActions(Object action0, Object previous, Object play, Object next, Object cast) {
            this.action0 = action0;
            this.previous = previous;
            this.play = play;
            this.next = next;
            this.cast = cast;
        }

        public Object getAction0() { return action0; }
        public Object getPreOrCustom() { return previous; }
        public Object getPlayPauseOrCustom() { return play; }
        public Object getNextOrCustom() { return next; }
        public Object getAction1() { return cast; }
        public FakeMainActions copy(Object first, Object previous, Object play, Object next, Object cast) {
            return new FakeMainActions(first, previous, play, next, cast);
        }
    }

    @Test
    public void mainMapperRestoresDroppedTranslationWithoutChangingNativeSlotsOrCachedContainer() {
        FakeHost host = new FakeHost();
        TranslationToggleMediaActionBinder binder = binder(host);
        FakeMediaButton semantic = new FakeMediaButton();
        FakeMediaAction translation = new FakeMediaAction();
        semantic.ex.rule0CustomActions.add(translation);
        String pkg = PlayerSystemUiPolicy.APPLE_MUSIC;
        binder.applyTranslationToggle(pkg, semantic, true, true, pkg, 68, -1);
        FakeMainActions original = new FakeMainActions(null, new Object(), new Object(), new Object(), new Object());

        FakeMainActions result = (FakeMainActions) binder.applyToMainActions(pkg, semantic, original, true);

        assertNull(original.action0);
        assertSame(translation, result.action0);
        assertSame(original.previous, result.previous);
        assertSame(original.play, result.play);
        assertSame(original.next, result.next);
        assertSame(original.cast, result.cast);
        ((FakeMediaAction) result.action0).action.run();
        assertEquals(1, host.toggleClicks);
    }

    @Test
    public void mainMapperLeavesOccupiedNativeSlotUntouched() {
        FakeMediaButton semantic = new FakeMediaButton();
        FakeMediaAction translation = new FakeMediaAction();
        translation.contentDescription = "翻译：关闭";
        translation.action = () -> { };
        semantic.ex.rule0CustomActions.add(translation);
        FakeMainActions original = new FakeMainActions(new Object(), null, null, null, null);
        assertSame(original, binder(new FakeHost()).applyToMainActions("player", semantic, original, true));
    }

    @Test
    public void mainMapperDoesNotDuplicateTranslationAlreadyInRightSlot() {
        FakeMediaButton semantic = new FakeMediaButton();
        FakeMediaAction translation = new FakeMediaAction();
        translation.contentDescription = "翻译：关闭";
        translation.action = () -> { };
        semantic.ex.rule0CustomActions.add(translation);
        FakeMainActions original = new FakeMainActions(null, null, null, null, translation);
        assertSame(original, binder(new FakeHost()).applyToMainActions("player", semantic, original, true));
    }

    @Test
    public void mainMapperHonorsDisabledOrUnlockedEligibility() {
        FakeMediaButton semantic = new FakeMediaButton();
        FakeMediaAction translation = new FakeMediaAction();
        translation.contentDescription = "翻译：开启";
        translation.action = () -> { };
        semantic.ex.rule0CustomActions.add(translation);
        FakeMainActions original = new FakeMainActions(null, null, null, null, null);
        assertSame(original, binder(new FakeHost()).applyToMainActions("player", semantic, original, false));
    }

    @Test
    public void mainMapperDoesNotPromoteUnconfiguredPlayerAction() {
        FakeMediaButton semantic = new FakeMediaButton();
        FakeMediaAction favorite = nativeAction("favorite");
        semantic.ex.rule0CustomActions.add(favorite);
        FakeMainActions original = new FakeMainActions(null, null, null, null, null);
        assertSame(original, binder(new FakeHost()).applyToMainActions("player", semantic, original, true));
        favorite.contentDescription = "翻译：关闭";
        favorite.action = null;
        assertSame(original, binder(new FakeHost()).applyToMainActions("player", semantic, original, true));
    }

    @Test
    public void mainMapperPreservesOriginalWhenOutputShapeIsUnavailable() {
        FakeMediaButton semantic = new FakeMediaButton();
        FakeMediaAction translation = new FakeMediaAction();
        translation.contentDescription = "翻译：关闭";
        translation.action = () -> { };
        semantic.ex.rule0CustomActions.add(translation);
        Object original = new Object();
        assertSame(original, binder(new FakeHost()).applyToMainActions("player", semantic, original, true));
    }

    private static TranslationToggleMediaActionBinder binder(FakeHost host) {
        return new TranslationToggleMediaActionBinder(
                host,
                (context, packageName) ->
                        new TranslationToggleMediaActionBinder.TranslationIcon(
                                new Object(), null));
    }

    @Test
    public void singleActionFallbackBindsTranslationToggleClick() {
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction action = new FakeMediaAction();
        button.ex.rule0CustomActions.add(action);
        FakeHost host = new FakeHost();

        binder(host).applyTranslationToggle(
                "com.example.player", button, true, true, "com.example.player", 5, 120);

        assertNotNull(action.action);
        action.action.run();
        assertEquals(1, host.toggleClicks);
        assertEquals(TranslationActionPresentationPolicy.contentDescription(true),
                action.contentDescription.toString());
    }

    @Test
    public void heartMarkerFallbackPromotesFavoriteAction() {
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction other = new FakeMediaAction();
        FakeMediaAction heart = new FakeMediaAction();
        button.ex.heartAction = heart;
        button.ex.rule0CustomActions.add(other);
        button.ex.rule0CustomActions.add(heart);
        FakeHost host = new FakeHost();

        binder(host).applyTranslationToggle(
                "com.example.player", button, true, true, "com.example.player", 5, 120);

        assertSame(heart, button.ex.rule0CustomActions.get(0));
        assertNotNull(heart.action);
        assertNull(other.action);
    }

    @Test
    public void overrideSkippedWhenNotAllowedLeavesPlayerActionUntouched() {
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction action = new FakeMediaAction();
        button.ex.rule0CustomActions.add(action);
        FakeHost host = new FakeHost();

        binder(host).applyTranslationToggle(
                "com.example.player", button, false, true, "com.example.player", 5, 120);

        assertNull(action.action);
        assertEquals(0, host.toggleClicks);
    }

    @Test
    public void emptyActionListLeavesEverythingUntouched() {
        FakeMediaButton button = new FakeMediaButton();
        FakeHost host = new FakeHost();

        binder(host).applyTranslationToggle(
                "com.example.player", button, true, true, "com.example.player", 5, 120);

        assertEquals(0, host.toggleClicks);
    }

    @Test
    public void missingRule0ActionsAreSkippedQuietly() {
        FakeHost host = new FakeHost();
        Object mediaButton = new Object();

        binder(host).applyTranslationToggle(
                "com.example.player", mediaButton, true, true, "com.example.player", 5, 120);

        assertEquals(0, host.toggleClicks);
    }

    @Test
    public void powerampHeartOverlayBindsVisibleFavoriteWithoutPromotingIntoRule0() {
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction shuffle = new FakeMediaAction();
        FakeMediaAction heart = new FakeMediaAction();
        button.ex.rule0CustomActions.add(shuffle);
        button.ex.heartAction = heart;
        FakeHost host = new FakeHost();

        binder(host).bindOplusHeartAlongsidePublicAction(
                button.ex,
                shuffle,
                PlayerSystemUiPolicy.POWERAMP);

        assertEquals(1, button.ex.rule0CustomActions.size());
        assertSame(shuffle, button.ex.rule0CustomActions.get(0));
        assertNull(shuffle.action);
        assertNotNull(heart.action);
        assertEquals(TranslationActionPresentationPolicy.contentDescription(true),
                heart.contentDescription.toString());
        heart.action.run();
        assertEquals(1, host.toggleClicks);
    }

    @Test
    public void powerampHeartOverlaySkipsWhenHeartIsAbsent() {
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction publicAction = new FakeMediaAction();
        button.ex.rule0CustomActions.add(publicAction);
        FakeHost host = new FakeHost();

        binder(host).bindOplusHeartAlongsidePublicAction(
                button.ex,
                publicAction,
                PlayerSystemUiPolicy.POWERAMP);

        assertNull(publicAction.action);
        assertEquals(0, host.toggleClicks);
        assertEquals(1, button.ex.rule0CustomActions.size());
    }

    @Test
    public void powerampHeartOverlaySkipsWhenHeartIsThePublicAction() {
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction both = new FakeMediaAction();
        button.ex.heartAction = both;
        button.ex.rule0CustomActions.add(both);
        FakeHost host = new FakeHost();

        binder(host).bindOplusHeartAlongsidePublicAction(
                button.ex,
                both,
                PlayerSystemUiPolicy.POWERAMP);

        assertNull(both.action);
        assertEquals(0, host.toggleClicks);
    }

    @Test
    public void onlyResourceBackedIconsAreSafeForOplusSemanticButtons() {
        assertTrue(TranslationToggleMediaActionBinder.isSystemUiSafeSemanticIconType(
                Icon.TYPE_RESOURCE));
        assertFalse(TranslationToggleMediaActionBinder.isSystemUiSafeSemanticIconType(
                Icon.TYPE_BITMAP));
        assertFalse(TranslationToggleMediaActionBinder.isSystemUiSafeSemanticIconType(
                Icon.TYPE_ADAPTIVE_BITMAP));
        assertFalse(TranslationToggleMediaActionBinder.isSystemUiSafeSemanticIconType(
                Icon.TYPE_DATA));
        assertFalse(TranslationToggleMediaActionBinder.isSystemUiSafeSemanticIconType(
                Icon.TYPE_URI));
    }

    @Test
    public void failedSemanticIconWriteDoesNotPromoteOrReplaceAction() {
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction first = new FakeMediaAction();
        Object missingSemanticField = new Object() {
            public Runnable getAction() { return null; }
            public Object getIcon() { return null; }
            public Object getMediaActionEx() { return new Object(); }
        };
        button.ex.heartAction = missingSemanticField;
        button.ex.rule0CustomActions.add(first);
        button.ex.rule0CustomActions.add(missingSemanticField);
        FakeHost host = new FakeHost();

        binder(host).applyTranslationToggle(
                "com.example.player", button, true, true, "com.example.player", 5, 120);

        assertSame(first, button.ex.rule0CustomActions.get(0));
        assertEquals(2, button.ex.rule0CustomActions.size());
    }
    private static final class NativeAction implements Runnable {
        final String id;
        int clicks;
        NativeAction(String id) { this.id = id; }
        @Override public void run() { clicks++; }
    }

    private static TranslationToggleMediaActionBinder nativeBinder(FakeHost host) {
        return new TranslationToggleMediaActionBinder(host,
                (context, pkg) -> new TranslationToggleMediaActionBinder.TranslationIcon(new Object(), null),
                action -> {
                    Runnable runnable = ((FakeMediaAction) action).action;
                    return runnable instanceof NativeAction ? ((NativeAction) runnable).id : "";
                });
    }

    private static FakeMediaAction nativeAction(String id) {
        FakeMediaAction action = new FakeMediaAction();
        action.action = new NativeAction(id);
        action.contentDescription = id;
        action.ex.icon = new Object();
        return action;
    }

    @Test
    public void publicActionCanBeDisabledAndReenabledOnSameModel() {
        FakeHost host = new FakeHost();
        TranslationToggleMediaActionBinder binder = nativeBinder(host);
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction desktop = nativeAction("desktop");
        FakeMediaAction translation = nativeAction(LyricInfoContract.ACTION_TOGGLE_TRANSLATION);
        FakeMediaAction favorite = nativeAction("favorite");
        button.ex.rule0CustomActions.addAll(List.of(desktop, translation, favorite));
        for (int i = 0; i < 3; i++) {
            binder.applyTranslationToggle("example", button, false, true, "example", 5, 20);
            assertSame(translation, button.ex.rule0CustomActions.get(0));
            translation.action.run();
            binder.applyTranslationToggle("example", button, false, false, "example", 5, 20);
            assertEquals(List.of(desktop, favorite), button.ex.rule0CustomActions);
        }
        assertEquals(3, host.toggleClicks);
    }

    @Test
    public void disablingOverrideRestoresOriginalClickIconDescriptionAndOrder() {
        FakeHost host = new FakeHost();
        TranslationToggleMediaActionBinder binder = nativeBinder(host);
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction desktop = nativeAction("com.md3music.toggle_desktop_lyric");
        FakeMediaAction favorite = nativeAction("com.md3music.toggle_favorite");
        NativeAction original = (NativeAction) desktop.action;
        Object icon = desktop.ex.icon;
        button.ex.rule0CustomActions.addAll(List.of(desktop, favorite));
        String pkg = PlayerSystemUiPolicy.MD3_MUSIC;
        binder.applyTranslationToggle(pkg, button, true, true, pkg, 5, 20);
        desktop.action.run();
        assertEquals(1, host.toggleClicks);
        binder.applyTranslationToggle(pkg, button, true, false, pkg, 5, 20);
        assertSame(original, desktop.action);
        assertSame(icon, desktop.ex.icon);
        assertEquals(original.id, desktop.contentDescription);
        assertEquals(List.of(desktop, favorite), button.ex.rule0CustomActions);
        desktop.action.run();
        assertEquals(1, original.clicks);
        binder.applyTranslationToggle(pkg, button, true, true, pkg, 5, 20);
        binder.applyTranslationToggle(pkg, button, false, true, pkg, 0, 0);
        assertSame(original, desktop.action);
    }

    @Test
    public void disabledButtonNeverTakesOverAnUntouchedFavorite() {
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction favorite = nativeAction("favorite");
        Runnable original = favorite.action;
        button.ex.rule0CustomActions.add(favorite);
        nativeBinder(new FakeHost()).applyTranslationToggle("example", button, true, false, "example", 5, 20);
        assertSame(original, favorite.action);
    }

    @Test
    public void md3NeverFallsBackToFavoriteWhenDesktopActionIsMissing() {
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction favorite = nativeAction("com.md3music.toggle_favorite");
        Runnable original = favorite.action;
        button.ex.rule0CustomActions.add(favorite);
        button.ex.heartAction = favorite;
        String pkg = PlayerSystemUiPolicy.MD3_MUSIC;
        nativeBinder(new FakeHost()).applyTranslationToggle(pkg, button, true, true, pkg, 5, 20);
        assertSame(original, favorite.action);
    }

    @Test
    public void knownEmptyModelRemovesPublicActionButUnknownModelKeepsIt() {
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction desktop = nativeAction("desktop");
        FakeMediaAction translation = nativeAction(LyricInfoContract.ACTION_TOGGLE_TRANSLATION);
        button.ex.rule0CustomActions.addAll(List.of(desktop, translation));
        TranslationToggleMediaActionBinder binder = nativeBinder(new FakeHost());
        binder.applyTranslationToggle("example", button, false, true, "example", 0, 0);
        assertEquals(List.of(desktop), button.ex.rule0CustomActions);
        binder.applyTranslationToggle("example", button, false, true, "example", -1, -1);
        assertSame(translation, button.ex.rule0CustomActions.get(0));
    }

    @Test
    public void appleMusicTimedProviderTranslationBindsAndRestoresItsFavoriteAction() {
        String pkg = PlayerSystemUiPolicy.APPLE_MUSIC;
        boolean canOverride = PlayerTranslationTogglePolicy.canOverrideFavoriteActionWithTranslation(
                pkg, java.util.Collections.emptySet());
        boolean replace = PlayerTranslationTogglePolicy.shouldReplaceFavoriteActionWithTranslation(
                canOverride, true, 0, "[00:01.00]翻译");
        assertTrue(replace);
        FakeHost host = new FakeHost();
        host.translationEnabled.put(pkg, false);
        TranslationToggleMediaActionBinder binder = nativeBinder(host);
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction favorite = nativeAction("favorite");
        Runnable original = favorite.action;
        button.ex.rule0CustomActions.add(favorite);
        binder.applyTranslationToggle(pkg, button, replace, true, pkg, -1, 16);
        assertEquals(TranslationActionPresentationPolicy.contentDescription(false),
                favorite.contentDescription.toString());
        favorite.action.run();
        assertEquals(1, host.toggleClicks);
        binder.applyTranslationToggle(pkg, button, replace, false, pkg, -1, 16);
        assertSame(original, favorite.action);
        assertEquals("favorite", favorite.contentDescription);
    }

    @Test
    public void appleMusicHeartWithoutCustomActionsBecomesVisibleAndRestoresOnDisable() {
        String pkg = PlayerSystemUiPolicy.APPLE_MUSIC;
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction heart = nativeAction("favorite");
        Runnable originalClick = heart.action;
        Object originalIcon = heart.ex.icon;
        button.ex.heartAction = heart;
        FakeHost host = new FakeHost();
        host.translationEnabled.put(pkg, false);
        TranslationToggleMediaActionBinder binder = nativeBinder(host);

        for (int i = 0; i < 3; i++) {
            binder.applyTranslationToggle(pkg, button, true, true, pkg, 12, 120);
            assertEquals(List.of(heart), button.ex.rule0CustomActions);
            assertTrue(button.ex.hasCustomAction);
            assertEquals(TranslationActionPresentationPolicy.contentDescription(false),
                heart.contentDescription.toString());
            heart.action.run();

            binder.applyTranslationToggle(pkg, button, true, false, pkg, 12, 120);
            assertTrue(button.ex.rule0CustomActions.isEmpty());
            assertFalse(button.ex.hasCustomAction);
            assertSame(originalClick, heart.action);
            assertSame(originalIcon, heart.ex.icon);
            assertEquals("favorite", heart.contentDescription);
            assertSame(heart, button.ex.heartAction);
        }
        assertEquals(3, host.toggleClicks);
        assertEquals(0, ((NativeAction) originalClick).clicks);
    }

    @Test
    public void populatedRule0ListDoesNotGainAnExtraHeartSlot() {
        String pkg = PlayerSystemUiPolicy.APPLE_MUSIC;
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction other = new FakeMediaAction();
        FakeMediaAction heart = nativeAction("favorite");
        button.ex.rule0CustomActions.add(other);
        button.ex.heartAction = heart;

        binder(new FakeHost()).applyTranslationToggle(pkg, button, true, true, pkg, 3, 20);

        assertEquals(List.of(other), button.ex.rule0CustomActions);
        assertNotNull(heart.action);
    }

    @Test
    public void providerTranslationKeepsPublicActionWhenCurrentModelHasNoMappedTranslations() {
        String pkg = PlayerSystemUiPolicy.APPLE_MUSIC;
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction translation = nativeAction(LyricInfoContract.ACTION_TOGGLE_TRANSLATION);
        button.ex.rule0CustomActions.add(translation);

        nativeBinder(new FakeHost()).applyTranslationToggle(pkg, button, true, true, pkg, 0, 24);

        assertEquals(List.of(translation), button.ex.rule0CustomActions);
        assertEquals(TranslationActionPresentationPolicy.contentDescription(true),
                translation.contentDescription.toString());
    }

    @Test
    public void md3PublicTranslationReplacesDesktopSlotAndKeepsFavoriteSecond() {
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction desktop = nativeAction("com.md3music.toggle_desktop_lyric");
        FakeMediaAction translation = nativeAction(LyricInfoContract.ACTION_TOGGLE_TRANSLATION);
        FakeMediaAction favorite = nativeAction("com.md3music.toggle_favorite");
        button.ex.rule0CustomActions.addAll(List.of(desktop, translation, favorite));
        TranslationToggleMediaActionBinder binder = nativeBinder(new FakeHost());
        String pkg = PlayerSystemUiPolicy.MD3_MUSIC;
        binder.applyTranslationToggle(pkg, button, true, true, pkg, 5, 20);
        assertEquals(List.of(translation, favorite), button.ex.rule0CustomActions);
        binder.applyTranslationToggle(pkg, button, false, true, pkg, 0, 0);
        assertEquals(List.of(desktop, favorite), button.ex.rule0CustomActions);
    }

    @Test
    public void restoreAllReturnsEveryLivePlayerActionAndReleasesOldSnapshots() {
        FakeHost host = new FakeHost();
        TranslationToggleMediaActionBinder binder = nativeBinder(host);
        List<FakeMediaButton> buttons = new ArrayList<>();
        List<FakeMediaAction> hearts = new ArrayList<>();
        List<Runnable> clicks = new ArrayList<>();
        List<Object> icons = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            FakeMediaButton button = new FakeMediaButton();
            FakeMediaAction heart = nativeAction("favorite" + i);
            button.ex.heartAction = heart;
            buttons.add(button); hearts.add(heart); clicks.add(heart.action); icons.add(heart.ex.icon);
            binder.applyTranslationToggle(PlayerSystemUiPolicy.APPLE_MUSIC, button, true, true,
                    PlayerSystemUiPolicy.APPLE_MUSIC, 5, 120);
            assertEquals(List.of(heart), button.ex.rule0CustomActions);
            assertTrue(button.ex.hasCustomAction);
            assertEquals(TranslationActionPresentationPolicy.contentDescription(true),
                heart.contentDescription);
        }
        binder.restoreAll();
        for (int i = 0; i < 2; i++) {
            assertTrue(buttons.get(i).ex.rule0CustomActions.isEmpty());
            assertFalse(buttons.get(i).ex.hasCustomAction);
            assertSame(clicks.get(i), hearts.get(i).action);
            assertSame(icons.get(i), hearts.get(i).ex.icon);
            assertEquals("favorite" + i, hearts.get(i).contentDescription);
        }
        FakeMediaAction first = hearts.get(0);
        first.contentDescription = "native update";
        Runnable newerClick = () -> { };
        first.action = newerClick;
        binder.applyTranslationToggle(PlayerSystemUiPolicy.APPLE_MUSIC, buttons.get(0), true, true,
                PlayerSystemUiPolicy.APPLE_MUSIC, 5, 120);
        binder.restoreAll();
        binder.restoreAll();
        assertEquals("native update", first.contentDescription);
        assertSame(newerClick, first.action);
    }

    public static final class FakeOplusMediaActionEx7 {
        final boolean enabled;
        final Icon icon;
        final android.net.Uri uri;
        final boolean activityAction;
        final Boolean hasHeartFromRating;
        final boolean standardAction;
        final String intentUriKey;

        public FakeOplusMediaActionEx7(
                boolean enabled,
                Icon icon,
                android.net.Uri uri,
                boolean activityAction,
                Boolean hasHeartFromRating,
                boolean standardAction,
                String intentUriKey) {
            this.enabled = enabled;
            this.icon = icon;
            this.uri = uri;
            this.activityAction = activityAction;
            this.hasHeartFromRating = hasHeartFromRating;
            this.standardAction = standardAction;
            this.intentUriKey = intentUriKey;
        }
    }

    public static final class FakeOplusMediaActionEx8 {
        final boolean enabled;
        final Icon icon;
        final Drawable iconForAod;
        final android.net.Uri uri;
        final boolean activityAction;
        final Boolean hasHeartFromRating;
        final boolean standardAction;
        final String intentUriKey;

        public FakeOplusMediaActionEx8(
                boolean enabled,
                Icon icon,
                Drawable iconForAod,
                android.net.Uri uri,
                boolean activityAction,
                Boolean hasHeartFromRating,
                boolean standardAction,
                String intentUriKey) {
            this.enabled = enabled;
            this.icon = icon;
            this.iconForAod = iconForAod;
            this.uri = uri;
            this.activityAction = activityAction;
            this.hasHeartFromRating = hasHeartFromRating;
            this.standardAction = standardAction;
            this.intentUriKey = intentUriKey;
        }
    }

    @Test
    public void instantiatesBothSevenAndEightArgumentOplusMediaActionExConstructors() throws Exception {
        FakeOplusMediaActionEx7 legacy = (FakeOplusMediaActionEx7)
                TranslationToggleMediaActionBinder.instantiateOplusMediaActionEx(
                        FakeOplusMediaActionEx7.class, null);
        assertTrue(legacy.enabled);
        assertNull(legacy.icon);
        assertNull(legacy.uri);
        assertFalse(legacy.activityAction);
        assertNull(legacy.hasHeartFromRating);
        assertFalse(legacy.standardAction);
        assertNull(legacy.intentUriKey);

        FakeOplusMediaActionEx8 updated = (FakeOplusMediaActionEx8)
                TranslationToggleMediaActionBinder.instantiateOplusMediaActionEx(
                        FakeOplusMediaActionEx8.class, null);
        assertTrue(updated.enabled);
        assertNull(updated.icon);
        assertNull(updated.iconForAod);
        assertNull(updated.uri);
        assertFalse(updated.activityAction);
        assertNull(updated.hasHeartFromRating);
        assertFalse(updated.standardAction);
        assertNull(updated.intentUriKey);
    }

    @Test
    public void actionExConstructorPrefersC17EightArgumentLayout() throws Exception {
        assertEquals(8, TranslationToggleMediaActionBinder
                .resolveActionExConstructor(FakeOplusMediaActionEx8.class)
                .getParameterCount());
        assertEquals(7, TranslationToggleMediaActionBinder
                .resolveActionExConstructor(FakeOplusMediaActionEx7.class)
                .getParameterCount());
    }

    @Test
    public void unknownActionExLayoutFailsClosed() {
        try {
            TranslationToggleMediaActionBinder.resolveActionExConstructor(Object.class);
            throw new AssertionError("expected NoSuchMethodException");
        } catch (NoSuchMethodException expected) {
            // No constructor means the synthetic action stays unavailable; the card is untouched.
        }
    }

    @Test
    public void syntheticActionIsEnabledAndLeavesAodFallbackNull() throws Exception {
        Object c17 = TranslationToggleMediaActionBinder.createSyntheticActionEx(
                FakeOplusMediaActionEx8.class, null);
        assertTrue(((FakeOplusMediaActionEx8) c17).enabled);
        assertNull(((FakeOplusMediaActionEx8) c17).iconForAod);

        Object c16 = TranslationToggleMediaActionBinder.createSyntheticActionEx(
                FakeOplusMediaActionEx7.class, null);
        assertTrue(((FakeOplusMediaActionEx7) c16).enabled);
    }

    @Test
    public void replacingFavoriteClearsAodArtAndRestoresItOnDisable() {
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction action = new FakeMediaAction();
        Object originalIcon = new Object();
        Object originalAod = new Object();
        action.ex.icon = originalIcon;
        action.ex.iconForAod = originalAod;
        button.ex.rule0CustomActions.add(action);
        TranslationToggleMediaActionBinder binder = binder(new FakeHost());

        binder.applyTranslationToggle("example", button, true, true, "example", 5, 120);
        assertNull(action.ex.iconForAod);
        Object appliedIcon = action.ex.icon;
        assertNotNull(appliedIcon);

        binder.applyTranslationToggle("example", button, false, false, "example", 5, 120);
        assertSame(originalIcon, action.ex.icon);
        assertSame(originalAod, action.ex.iconForAod);

        binder.applyTranslationToggle("example", button, true, true, "example", 5, 120);
        assertNull(action.ex.iconForAod);
        binder.restoreAll();
        assertSame(originalIcon, action.ex.icon);
        assertSame(originalAod, action.ex.iconForAod);
    }

    @Test
    public void removePublicTranslationActionIfPresentPreservesNativeFavoriteAndHeart() {
        TranslationToggleMediaActionBinder binder = nativeBinder(new FakeHost());
        FakeMediaButton button = new FakeMediaButton();
        FakeMediaAction favorite = nativeAction("favorite");
        FakeMediaAction translation = nativeAction(LyricInfoContract.ACTION_TOGGLE_TRANSLATION);
        FakeMediaAction desktop = nativeAction("desktop_lyrics");
        FakeMediaAction heart = nativeAction("heart");
        button.ex.heartAction = heart;
        button.ex.rule0CustomActions.addAll(List.of(favorite, translation, desktop));

        assertTrue(binder.removePublicTranslationActionIfPresent(button));
        assertEquals(List.of(favorite, desktop), button.ex.rule0CustomActions);
        assertSame(heart, button.ex.heartAction);
        assertEquals("favorite", favorite.contentDescription.toString());
        assertEquals("heart", heart.contentDescription.toString());

        assertFalse(binder.removePublicTranslationActionIfPresent(button));
        assertEquals(List.of(favorite, desktop), button.ex.rule0CustomActions);
        assertFalse(binder.removePublicTranslationActionIfPresent(null));
    }

}
