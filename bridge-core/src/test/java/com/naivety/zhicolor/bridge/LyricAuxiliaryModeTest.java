package com.naivety.zhicolor.bridge;

import static com.naivety.zhicolor.bridge.LyricAuxiliaryMode.*;
import static org.junit.Assert.*;

import android.content.SharedPreferences;

import com.naivety.zhicolor.bridge.render.WordLine;
import com.naivety.zhicolor.bridge.render.WordLyricModel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import org.junit.Test;

public final class LyricAuxiliaryModeTest {
    private static final String APPLE = "com.apple.android.music";
    private static final String OTHER = "com.example.player";
    private final SharedPreferences prefs = BridgeSettings.prefs(new PreferenceTestContext());

    @Test public void twoLanesOnlyCycleBetweenThreeVisibleChoices() {
        assertEquals(TRANSLATION, BOTH.next(OFF));
        assertEquals(ROMANIZATION, BOTH.next(TRANSLATION));
        assertEquals(BOTH, BOTH.next(ROMANIZATION));
        assertEquals(TRANSLATION, BOTH.next(BOTH));
    }

    @Test public void singleLaneTogglesItselfAndEmptyModelStaysHidden() {
        assertEquals(OFF, available(null));
        assertEquals(OFF, OFF.next(OFF));
        for (LyricAuxiliaryMode lane : new LyricAuxiliaryMode[]{TRANSLATION, ROMANIZATION}) {
            assertEquals(OFF, lane.next(lane));
            assertEquals(lane, lane.next(OFF));
        }
    }

    @Test public void mainAndBackingVocalsDetermineAvailableChoicesWithoutCountingAliases() {
        WordLyricModel model = new WordLyricModel();
        WordLine main = new WordLine(0L, "朝", new ArrayList<>());
        model.lines.add(main);
        assertEquals(OFF, available(model));
        main.translation = main.romanization = "asa";
        assertEquals(ROMANIZATION, available(model));
        main.secondaryLine = new WordLine(0L, "夜", new ArrayList<>());
        main.secondaryLine.translation = "夜晚";
        assertEquals(BOTH, available(model));
        main.translation = main.romanization = "";
        assertEquals(TRANSLATION, available(model));
        main.secondaryLine.romanization = "yoru";
        assertEquals(BOTH, available(model));
    }

    @Test public void playerAndLaneChoicesAreIndependentAndSurviveSettingsRefresh() {
        save(prefs, APPLE, BOTH, TRANSLATION);
        save(prefs, APPLE, ROMANIZATION, OFF);
        save(prefs, APPLE, TRANSLATION, OFF);
        save(prefs, OTHER, BOTH, ROMANIZATION);
        BridgeSettings.applyMainSnapshot(prefs, Collections.emptyMap(), false, Collections.emptySet());
        Choices apple = new Choices(prefs, APPLE, true, true);
        assertEquals(TRANSLATION, apple.selected(BOTH));
        assertEquals(OFF, apple.selected(ROMANIZATION));
        assertEquals(OFF, apple.selected(TRANSLATION));
        assertEquals(ROMANIZATION, new Choices(prefs, OTHER, true, true).selected(BOTH));
        BridgeSettings.applyMainSnapshot(prefs, Collections.emptyMap(), false, Collections.singleton(APPLE));
        apple = new Choices(prefs, APPLE, true, true);
        assertEquals(BOTH, apple.selected(BOTH));
        assertEquals(ROMANIZATION, apple.selected(ROMANIZATION));
        assertEquals(TRANSLATION, apple.selected(TRANSLATION));
        assertEquals(ROMANIZATION, new Choices(prefs, OTHER, true, true).selected(BOTH));
        BridgeSettings.applyMainSnapshot(prefs, Collections.emptyMap(), true, Collections.emptySet());
        assertEquals(BOTH, new Choices(prefs, OTHER, true, true).selected(BOTH));
    }

    @Test public void legacyBooleanNeverBecomesAnIntegerOrOverridesRomanization() {
        String key = LyricUiSettings.TRANSLATION_PREFERENCE_KEY + "." + APPLE;
        prefs.edit().putBoolean(key, false).apply();
        Choices choice = new Choices(prefs, APPLE, true, true);
        assertEquals(OFF, choice.selected(TRANSLATION));
        assertEquals(ROMANIZATION, choice.selected(ROMANIZATION));
        save(prefs, APPLE, BOTH, BOTH);
        assertFalse(prefs.getBoolean(key, true));
        assertEquals(BOTH, new Choices(prefs, APPLE, false, false).selected(BOTH));
        SharedPreferences.Editor editor = prefs.edit();
        clear(editor, APPLE);
        editor.apply();
        assertTrue(prefs.getAll().isEmpty());
    }

    @Test public void accessibilityTracksAllChoicesOnBothButtons() {
        HashSet<String> descriptions = new HashSet<>();
        for (LyricAuxiliaryMode selected : new LyricAuxiliaryMode[]{TRANSLATION, ROMANIZATION, BOTH}) {
            String description = TranslationActionPresentationPolicy.description(BOTH, selected);
            assertTrue(TranslationActionPresentationPolicy.isDescription(description));
            descriptions.add(description);
        }
        assertEquals(3, descriptions.size());
        assertEquals("注音：关闭", TranslationActionPresentationPolicy.description(ROMANIZATION, OFF, true));
        assertEquals("注音：开启", TranslationActionPresentationPolicy.description(ROMANIZATION, ROMANIZATION, true));
        assertEquals("Romanization: Off", TranslationActionPresentationPolicy.description(ROMANIZATION, OFF, false));
        assertEquals("Romanization: On", TranslationActionPresentationPolicy.description(ROMANIZATION, ROMANIZATION, false));
        assertTrue(TranslationActionPresentationPolicy.isDescription(
                TranslationActionPresentationPolicy.description(ROMANIZATION, OFF)));
        assertTrue(TranslationActionPresentationPolicy.isDescription(
                TranslationActionPresentationPolicy.description(ROMANIZATION, ROMANIZATION)));
        assertFalse(TranslationActionPresentationPolicy.isDescription("收藏"));
    }
}
