package com.naivety.zhicolor.bridge;

import android.content.SharedPreferences;

import com.naivety.zhicolor.bridge.render.WordLyricModel;

/** The available lanes belong to a song. The selection for each combination belongs to a player. */
enum LyricAuxiliaryMode {
    OFF(false, false), TRANSLATION(true, false), ROMANIZATION(false, true), BOTH(true, true);

    final boolean translation;
    final boolean romanization;

    LyricAuxiliaryMode(boolean translation, boolean romanization) {
        this.translation = translation;
        this.romanization = romanization;
    }

    static LyricAuxiliaryMode available(WordLyricModel model) {
        return model == null ? OFF : of(model.translationCount() > 0, model.romanizationCount() > 0);
    }

    static LyricAuxiliaryMode of(boolean translation, boolean romanization) {
        return translation ? (romanization ? BOTH : TRANSLATION) : (romanization ? ROMANIZATION : OFF);
    }

    LyricAuxiliaryMode next(LyricAuxiliaryMode current) {
        if (this == BOTH) {
            if (current == TRANSLATION) return ROMANIZATION;
            if (current == ROMANIZATION) return BOTH;
            return TRANSLATION;
        }
        return current == this ? OFF : this;
    }

    private static String key(String pkg, LyricAuxiliaryMode available) {
        String base = LyricUiSettings.TRANSLATION_PREFERENCE_KEY;
        if (available == ROMANIZATION) return base + ".roma:" + pkg;
        if (available == BOTH) return base + ".both:" + pkg;
        return pkg.isEmpty() ? base : base + "." + pkg;
    }

    static boolean belongsTo(String key, String pkg) {
        return key.equals(key(pkg, TRANSLATION)) || key.equals(key(pkg, ROMANIZATION))
                || key.equals(key(pkg, BOTH));
    }

    static void clear(SharedPreferences.Editor editor, String pkg) {
        editor.remove(key(pkg, TRANSLATION)).remove(key(pkg, ROMANIZATION)).remove(key(pkg, BOTH));
    }

    static void save(SharedPreferences preferences, String pkg,
                     LyricAuxiliaryMode available, LyricAuxiliaryMode selected) {
        if (available == OFF) return;
        String key = key(pkg, available);
        if (available == BOTH) {
            preferences.edit().putString(key, selected.name()).apply();
        } else {
            preferences.edit().putBoolean(key, selected == available).apply();
        }
    }

    static final class Choices {
        final LyricAuxiliaryMode translationOnly;
        final LyricAuxiliaryMode romanizationOnly;
        final LyricAuxiliaryMode paired;

        Choices(SharedPreferences preferences, String pkg, boolean translationDefault, boolean romaDefault) {
            translationOnly = preferences.getBoolean(key(pkg, TRANSLATION), translationDefault)
                    ? TRANSLATION : OFF;
            romanizationOnly = preferences.getBoolean(key(pkg, ROMANIZATION), romaDefault)
                    ? ROMANIZATION : OFF;
            String saved = preferences.getString(key(pkg, BOTH), "");
            paired = TRANSLATION.name().equals(saved) ? TRANSLATION
                    : ROMANIZATION.name().equals(saved) ? ROMANIZATION
                    : BOTH.name().equals(saved) ? BOTH : of(translationDefault, romaDefault);
        }

        LyricAuxiliaryMode selected(LyricAuxiliaryMode available) {
            if (available == BOTH) return paired;
            if (available == ROMANIZATION) return romanizationOnly;
            return available == TRANSLATION ? translationOnly : OFF;
        }
    }
}
