package com.naivety.zhicolor.bridge;

import java.util.Locale;

/** Shared model/view presentation for the media-card translation action. */
final class TranslationActionPresentationPolicy {
    static final String CANONICAL_ICON_PACKAGE = "com.naivety.zhicolor";
    static final int ENABLED_IMAGE_ALPHA = 255;
    static final int DISABLED_IMAGE_ALPHA = 135;
    static final float ACTION_ICON_INSET_FRACTION = 0.175f;
    private static final String DESCRIPTION_PREFIX_ZH = "翻译：";
    private static final String ROMANIZATION_ON_ZH = "注音：开启";
    private static final String ROMANIZATION_OFF_ZH = "注音：关闭";
    private static final String SHOW_TRANSLATION_ZH = "显示翻译";
    private static final String SHOW_ROMANIZATION_ZH = "显示注音";
    private static final String SHOW_BOTH_ZH = "同时显示翻译和注音";
    private static final String DESCRIPTION_PREFIX_EN = "Translation: ";
    private static final String ROMANIZATION_ON_EN = "Romanization: On";
    private static final String ROMANIZATION_OFF_EN = "Romanization: Off";
    private static final String SHOW_TRANSLATION_EN = "Show translation";
    private static final String SHOW_ROMANIZATION_EN = "Show romanization";
    private static final String SHOW_BOTH_EN = "Show translation and romanization";

    private TranslationActionPresentationPolicy() {
    }

    static boolean isZhLocale() {
        Locale locale = Locale.getDefault();
        return locale != null && "zh".equalsIgnoreCase(locale.getLanguage());
    }

    static int imageAlpha(boolean enabled) {
        return enabled ? ENABLED_IMAGE_ALPHA : DISABLED_IMAGE_ALPHA;
    }

    static String description(LyricAuxiliaryMode available, LyricAuxiliaryMode selected) {
        return description(available, selected, isZhLocale());
    }

    static String description(
            LyricAuxiliaryMode available, LyricAuxiliaryMode selected, boolean zhLocale) {
        if (available == LyricAuxiliaryMode.ROMANIZATION) {
            if (zhLocale) {
                return selected.romanization ? ROMANIZATION_ON_ZH : ROMANIZATION_OFF_ZH;
            }
            return selected.romanization ? ROMANIZATION_ON_EN : ROMANIZATION_OFF_EN;
        }
        if (available == LyricAuxiliaryMode.BOTH) {
            if (selected == LyricAuxiliaryMode.TRANSLATION) {
                return zhLocale ? SHOW_TRANSLATION_ZH : SHOW_TRANSLATION_EN;
            }
            if (selected == LyricAuxiliaryMode.ROMANIZATION) {
                return zhLocale ? SHOW_ROMANIZATION_ZH : SHOW_ROMANIZATION_EN;
            }
            if (selected == LyricAuxiliaryMode.BOTH) {
                return zhLocale ? SHOW_BOTH_ZH : SHOW_BOTH_EN;
            }
        }
        return contentDescription(selected.translation, zhLocale);
    }

    static boolean isDescription(CharSequence description) {
        if (description == null) return false;
        String value = description.toString();
        return value.startsWith(DESCRIPTION_PREFIX_ZH)
                || value.equals(ROMANIZATION_ON_ZH)
                || value.equals(ROMANIZATION_OFF_ZH)
                || value.equals(SHOW_TRANSLATION_ZH)
                || value.equals(SHOW_ROMANIZATION_ZH)
                || value.equals(SHOW_BOTH_ZH)
                || value.startsWith(DESCRIPTION_PREFIX_EN)
                || value.equals(ROMANIZATION_ON_EN)
                || value.equals(ROMANIZATION_OFF_EN)
                || value.equals(SHOW_TRANSLATION_EN)
                || value.equals(SHOW_ROMANIZATION_EN)
                || value.equals(SHOW_BOTH_EN);
    }

    static String contentDescription(boolean enabled) {
        return contentDescription(enabled, isZhLocale());
    }

    static String contentDescription(boolean enabled, boolean zhLocale) {
        if (zhLocale) {
            return DESCRIPTION_PREFIX_ZH + (enabled ? "开启" : "关闭");
        }
        return DESCRIPTION_PREFIX_EN + (enabled ? "On" : "Off");
    }
}
