package com.naivety.zhicolor.bridge;

import com.naivety.zhicolor.bridge.render.ZhiToolLyricMotion;

/** A single frame sample for the two auxiliary rows, including their occupied space. */
final class LyricAuxiliaryMotion {
    private LyricAuxiliaryMode target = LyricAuxiliaryMode.BOTH;
    private long startedAt = -1L;
    private long duration;
    private float fromTranslation, fromRomanization, fromStack;
    private float fromTranslationBlur, fromRomanizationBlur;
    private boolean blurTransition;

    float translation = 1f;
    float romanization = 1f;
    float translationBlur, romanizationBlur;
    // Fraction of the full phonetic row above the translation. A swap shares one origin.
    private float stack = 1f;

    boolean settledAt(LyricAuxiliaryMode mode) {
        return !running() && target == mode;
    }

    boolean running() {
        return startedAt >= 0L;
    }

    boolean select(LyricAuxiliaryMode mode, long now, long millis, boolean blur) {
        boolean changed = target != mode;
        if (millis <= 0L) {
            boolean settling = running();
            target = mode;
            finish();
            return changed || settling;
        }
        if (!changed) return false;
        advance(now);
        blurTransition = blur && mode != LyricAuxiliaryMode.OFF && target != LyricAuxiliaryMode.OFF;
        fromTranslation = translation;
        fromRomanization = romanization;
        fromTranslationBlur = translationBlur;
        fromRomanizationBlur = romanizationBlur;
        // A newly added translation belongs below an already visible phonetic row.
        if (translation == 0f && mode == LyricAuxiliaryMode.BOTH) stack = romanization;
        fromStack = stack;
        target = mode;
        startedAt = now;
        duration = millis;
        if (translation == endTranslation() && romanization == endRomanization()) finish();
        return true;
    }

    boolean advance(long now) {
        if (!running()) return false;
        if (now - startedAt >= duration) {
            finish();
            return false;
        }
        float t = ZhiToolLyricMotion.easeOutCubic((now - startedAt) / (float) duration);
        translation = fromTranslation + (endTranslation() - fromTranslation) * t;
        romanization = fromRomanization + (endRomanization() - fromRomanization) * t;
        stack = fromStack + (endStack() - fromStack) * t;
        translationBlur = blur(fromTranslationBlur, fromTranslation, endTranslation(), t);
        romanizationBlur = blur(fromRomanizationBlur, fromRomanization, endRomanization(), t);
        return true;
    }

    private float blur(float initial, float from, float to, float t) {
        // Fade out any interrupted blur without blurring the lane that stays visible.
        float pulse = blurTransition ? 4f * t * (1f - t) * Math.abs(to - from) : 0f;
        return Math.max(initial * (1f - t), pulse);
    }

    float translationOffset(float occupiedRomanizationHeight) {
        return romanization > 0f ? occupiedRomanizationHeight * (stack / romanization) : 0f;
    }

    void finish() {
        startedAt = -1L;
        translation = endTranslation();
        romanization = endRomanization();
        stack = endStack();
        translationBlur = romanizationBlur = 0f;
    }

    private float endTranslation() { return target.translation ? 1f : 0f; }
    private float endRomanization() { return target.romanization ? 1f : 0f; }
    private float endStack() { return target == LyricAuxiliaryMode.BOTH ? 1f : 0f; }
}
