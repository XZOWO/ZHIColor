package com.naivety.zhicolor.bridge;

import android.content.Context;
import android.content.SharedPreferences;

import com.naivety.zhicolor.bridge.render.DrawFrame;
import com.naivety.zhicolor.bridge.render.LyricTimingMode;
import com.naivety.zhicolor.bridge.render.WordLine;
import com.naivety.zhicolor.bridge.render.WordLyricModel;
import com.naivety.zhicolor.bridge.render.WordRange;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Public read-only adapter exposing the lockscreen lyric configuration, cleanup,
 * alignment, waiting-dots assembly, and {@link DrawFrame} resolution to the
 * in-app music card lyric viewport.
 */
public final class HomeCardLyricBridge {
    public static final int ALIGN_START = LyricUiConfig.ALIGN_START;
    public static final int ALIGN_CENTER = LyricUiConfig.ALIGN_CENTER;
    public static final int ALIGN_END = LyricUiConfig.ALIGN_END;
    public static final int ALIGN_DEFAULT = LyricUiConfig.ALIGN_DEFAULT;

    public static final int MOTION_STANDARD = LyricUiConfig.MOTION_STANDARD;
    public static final int MOTION_REDUCED = LyricUiConfig.MOTION_REDUCED;
    public static final int MOTION_OFF = LyricUiConfig.MOTION_OFF;
    public static final int MOTION_APPLE = LyricUiConfig.MOTION_APPLE;

    public static final int SECONDARY_MOTION_STANDARD = LyricUiConfig.SECONDARY_MOTION_STANDARD;
    public static final int SECONDARY_MOTION_APPLE = LyricUiConfig.SECONDARY_MOTION_APPLE;

    public static final int WEIGHT_SYSTEM = LyricUiConfig.WEIGHT_SYSTEM;
    public static final int WEIGHT_REGULAR = LyricUiConfig.WEIGHT_REGULAR;
    public static final int WEIGHT_MEDIUM = LyricUiConfig.WEIGHT_MEDIUM;
    public static final int WEIGHT_BOLD = LyricUiConfig.WEIGHT_BOLD;

    public static final int TRANSLATION_CURRENT_ONLY = LyricUiConfig.TRANSLATION_CURRENT_ONLY;
    public static final int TRANSLATION_ALL_LINES = LyricUiConfig.TRANSLATION_ALL_LINES;

    private HomeCardLyricBridge() {
    }

    public static final class CardConfig {
        public final boolean appleFont;
        public final boolean applePosition;
        public final boolean romanizationEnabled;
        public final boolean translationEnabled;

        public final int mainFontTenthsSp;
        public final int translationFontRatioPercent;
        public final int secondaryFontRatioPercent;
        public final int fontWeight;
        public final int alignment;
        public final int lineSpacingTenthsDp;
        public final int wrappedLineSpacingTenthsDp;

        public final String primaryColorHex;
        public final boolean glowEnabled;
        public final String glowColorHex;
        public final int glowIntensityPercent;
        public final int glowRadiusPercent;

        public final int activeOpacityPercent;
        public final int currentUnrevealedOpacityPercent;
        public final int inactiveOpacityPercent;
        public final int activeTranslationOpacityPercent;
        public final int activeTranslationProgressOpacityPercent;
        public final boolean inactiveTranslationFollowsMain;
        public final int inactiveTranslationOpacityPercent;
        public final boolean verticalFadeEnabled;
        public final int verticalFadeLengthTenthsDp;
        public final boolean inactiveRowFadeEnabled;
        public final int inactiveRowFadePercent;
        public final int translationDisplayMode;

        public final int motionMode;
        public final int secondaryMotionMode;
        public final boolean lyricEnterSpringEnabled;
        public final boolean blurEnabled;
        public final int blurRadiusTenthsPx;
        public final boolean scaleEnabled;
        public final int inactiveScalePercent;
        public final boolean charLiftEnabled;
        public final int charLiftStrengthPercent;
        public final boolean wordEmphasisEnabled;
        public final boolean chineseTailEmphasisEnabled;
        public final boolean wrappedWindowMotionEnabled;

        public final boolean lineTimedProgressEnabled;
        public final boolean translationProgressEnabled;
        public final boolean secondaryProgressEnabled;
        public final boolean translationMarqueeEnabled;
        public final boolean translationMarqueeReturnEnabled;
        public final boolean scrubSyncEnabled;
        public final boolean waitingDotsEnabled;
        public final int maxRefreshRateHz;
        public final String cleanupEncoded;

        final LyricUiConfig uiConfig;

        private CardConfig(
                boolean appleFont,
                boolean applePosition,
                boolean romanizationEnabled,
                boolean translationEnabled,
                LyricUiConfig ui,
                String cleanupEncoded) {
            this.uiConfig = ui == null ? LyricUiConfig.defaults() : ui;
            this.appleFont = appleFont;
            this.applePosition = applePosition;
            this.romanizationEnabled = romanizationEnabled;
            this.translationEnabled = translationEnabled;
            this.mainFontTenthsSp = this.uiConfig.mainFontTenthsSp;
            this.translationFontRatioPercent = this.uiConfig.translationFontRatioPercent;
            this.secondaryFontRatioPercent = this.uiConfig.secondaryFontRatioPercent;
            this.fontWeight = this.uiConfig.fontWeight;
            this.alignment = this.uiConfig.alignment;
            this.lineSpacingTenthsDp = this.uiConfig.lineSpacingTenthsDp;
            this.wrappedLineSpacingTenthsDp = this.uiConfig.wrappedLineSpacingTenthsDp;
            this.primaryColorHex = this.uiConfig.primaryColor;
            this.glowEnabled = this.uiConfig.glowEnabled;
            this.glowColorHex = this.uiConfig.glowColor;
            this.glowIntensityPercent = this.uiConfig.glowIntensityPercent;
            this.glowRadiusPercent = this.uiConfig.glowRadiusPercent;
            this.activeOpacityPercent = this.uiConfig.activeOpacityPercent;
            this.currentUnrevealedOpacityPercent = this.uiConfig.currentUnrevealedOpacityPercent;
            this.inactiveOpacityPercent = this.uiConfig.inactiveOpacityPercent;
            this.activeTranslationOpacityPercent = this.uiConfig.activeTranslationOpacityPercent;
            this.activeTranslationProgressOpacityPercent =
                    this.uiConfig.activeTranslationProgressOpacityPercent;
            this.inactiveTranslationFollowsMain = this.uiConfig.inactiveTranslationFollowsMain;
            this.inactiveTranslationOpacityPercent =
                    this.uiConfig.inactiveTranslationOpacityPercent;
            this.verticalFadeEnabled = this.uiConfig.verticalFadeEnabled;
            this.verticalFadeLengthTenthsDp = this.uiConfig.verticalFadeLengthTenthsDp;
            this.inactiveRowFadeEnabled = this.uiConfig.inactiveRowFadeEnabled;
            this.inactiveRowFadePercent = this.uiConfig.inactiveRowFadePercent;
            this.translationDisplayMode = this.uiConfig.translationDisplayMode;
            this.motionMode = this.uiConfig.motionMode;
            this.secondaryMotionMode = this.uiConfig.secondaryMotionMode;
            this.lyricEnterSpringEnabled = this.uiConfig.lyricEnterSpringEnabled;
            this.blurEnabled = this.uiConfig.blurEnabled;
            this.blurRadiusTenthsPx = this.uiConfig.blurRadiusTenthsPx;
            this.scaleEnabled = this.uiConfig.scaleEnabled;
            this.inactiveScalePercent = this.uiConfig.inactiveScalePercent;
            this.charLiftEnabled = this.uiConfig.charLiftEnabled;
            this.charLiftStrengthPercent = this.uiConfig.charLiftStrengthPercent;
            this.wordEmphasisEnabled = this.uiConfig.wordEmphasisEnabled;
            this.chineseTailEmphasisEnabled = this.uiConfig.chineseTailEmphasisEnabled;
            this.wrappedWindowMotionEnabled = this.uiConfig.wrappedWindowMotionEnabled;
            this.lineTimedProgressEnabled = this.uiConfig.lineTimedProgressEnabled;
            this.translationProgressEnabled = this.uiConfig.translationProgressEnabled;
            this.secondaryProgressEnabled = this.uiConfig.secondaryProgressEnabled;
            this.translationMarqueeEnabled = this.uiConfig.translationMarqueeEnabled;
            this.translationMarqueeReturnEnabled = this.uiConfig.translationMarqueeReturnEnabled;
            this.scrubSyncEnabled = this.uiConfig.scrubSyncEnabled;
            this.waitingDotsEnabled = this.uiConfig.waitingDotsEnabled;
            this.maxRefreshRateHz = this.uiConfig.maxRefreshRateHz;
            this.cleanupEncoded = cleanupEncoded == null ? "" : cleanupEncoded;
        }

        public static CardConfig defaults() {
            LyricAppearanceSettings app = LyricAppearanceSettings.defaults();
            LyricUiConfig ui = LyricUiConfig.defaults();
            return new CardConfig(
                    app.font == LyricAppearanceSettings.APPLE,
                    app.position == LyricAppearanceSettings.APPLE,
                    app.romanization,
                    ui.defaultTranslationEnabled,
                    ui,
                    LyricContentCleanupConfig.defaults().encode());
        }

        public CardConfig withAlignment(int nextAlignment) {
            int safeAlign = nextAlignment >= ALIGN_START && nextAlignment <= ALIGN_DEFAULT
                    ? nextAlignment : ALIGN_DEFAULT;
            LyricUiConfig rebuilt = uiConfig.buildUpon()
                    .alignment(safeAlign)
                    .build();
            return new CardConfig(
                    appleFont,
                    applePosition,
                    romanizationEnabled,
                    translationEnabled,
                    rebuilt,
                    cleanupEncoded);
        }

        public CardConfig withMotionAndFade(
                int nextMotionMode,
                boolean nextVerticalFadeEnabled,
                int nextVerticalFadeLengthTenthsDp,
                boolean nextInactiveRowFadeEnabled,
                int nextInactiveRowFadePercent,
                int nextTranslationDisplayMode) {
            LyricUiConfig rebuilt = uiConfig.buildUpon()
                    .motionMode(nextMotionMode)
                    .verticalFadeEnabled(nextVerticalFadeEnabled)
                    .verticalFadeLengthTenthsDp(nextVerticalFadeLengthTenthsDp)
                    .inactiveRowFadeEnabled(nextInactiveRowFadeEnabled)
                    .inactiveRowFadePercent(nextInactiveRowFadePercent)
                    .translationDisplayMode(nextTranslationDisplayMode)
                    .build();
            return new CardConfig(
                    appleFont,
                    applePosition,
                    romanizationEnabled,
                    translationEnabled,
                    rebuilt,
                    cleanupEncoded);
        }

        LyricUiConfig resolveEffectiveUiConfig(
                int primaryArgb,
                int glowArgb,
                boolean glowAllowed,
                int effectiveMainFontTenthsSp) {
            return uiConfig.buildUpon()
                    .primaryColor(formatOpaqueRgbHex(primaryArgb))
                    .glowColor(formatOpaqueRgbHex(glowArgb))
                    .glowEnabled(uiConfig.glowEnabled && glowAllowed)
                    .mainFontTenthsSp(effectiveMainFontTenthsSp)
                    .build();
        }

        int appearanceFontChoice() {
            return appleFont ? LyricAppearanceSettings.APPLE : LyricAppearanceSettings.SYSTEM;
        }

        private static String formatOpaqueRgbHex(int argb) {
            return String.format(Locale.ROOT, "#%06X", argb & 0x00FFFFFF);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof CardConfig)) return false;
            CardConfig that = (CardConfig) o;
            return appleFont == that.appleFont
                    && applePosition == that.applePosition
                    && romanizationEnabled == that.romanizationEnabled
                    && translationEnabled == that.translationEnabled
                    && uiConfig.equals(that.uiConfig)
                    && cleanupEncoded.equals(that.cleanupEncoded);
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                    appleFont,
                    applePosition,
                    romanizationEnabled,
                    translationEnabled,
                    uiConfig,
                    cleanupEncoded);
        }
    }

    public static CardConfig loadConfig(Context context, String playerPackage) {
        if (context == null) {
            return CardConfig.defaults();
        }
        SharedPreferences prefs = BridgeSettings.prefs(context);
        LyricUiConfig ui = LyricUiConfigRepository.load(prefs);
        LyricAppearanceSettings appearance = LyricAppearanceSettings.load(context);
        LyricContentCleanupConfig cleanup = LyricContentCleanupRepository.load(prefs);
        boolean translationEnabled = ui.defaultTranslationEnabled;
        if (playerPackage != null && !playerPackage.isEmpty()
                && !"com.android.systemui".equals(playerPackage)
                && !BuildConfig.APPLICATION_ID.equals(playerPackage)) {
            translationEnabled = BridgeSettings.translation(context, playerPackage);
            int effectiveAlignment = BridgeSettings.alignment(context, playerPackage);
            if (effectiveAlignment != ui.alignment) {
                ui = ui.buildUpon().alignment(effectiveAlignment).build();
            }
        }
        // In-app card honors the user's font and position choices on LyricsScreen directly,
        // independent of whether the Xposed lockscreen hook switch is enabled.
        return new CardConfig(
                appearance.font == LyricAppearanceSettings.APPLE,
                appearance.position == LyricAppearanceSettings.APPLE,
                appearance.romanization,
                translationEnabled,
                ui,
                cleanup.encode());
    }

    public static int resolveAlignment(int configuredAlignment, int sourceAlignment) {
        return LyricSecondaryLayoutPolicy.alignment(configuredAlignment, sourceAlignment);
    }

    public static boolean doesSongMatchTrack(
            String songTitle,
            String songArtist,
            String trackTitle,
            String trackArtist) {
        String cleanSongTitle = songTitle == null ? "" : songTitle.trim();
        if (cleanSongTitle.isEmpty()) {
            return true;
        }
        String songKey = TrackIdentity.buildKey(cleanSongTitle, songArtist);
        if (TrackIdentity.isBlankDisplayText(trackTitle)) {
            if (TrackIdentity.isBlankDisplayText(trackArtist)) {
                return true;
            }
            if (TrackIdentity.compositeArtistMatchesHint(trackArtist, songKey)) {
                return true;
            }
            if (TrackIdentity.artistCarriesTrackTitle(trackArtist, cleanSongTitle)) {
                return true;
            }
            return TrackIdentity.matchesHintKey(
                    songKey,
                    TrackIdentity.buildKey(cleanSongTitle, trackArtist));
        }
        String cleanTrackTitle = trackTitle.trim();
        String trackKey = TrackIdentity.buildKey(cleanTrackTitle, trackArtist);
        if (TrackIdentity.matchesHintKey(songKey, trackKey)) {
            return true;
        }
        if (TrackIdentity.compositeArtistMatchesHint(trackArtist, songKey)) {
            return true;
        }
        TrackIdentity.SaltRelayIdentity relayIdentity = TrackIdentity.parseSaltRelayArtist(trackArtist);
        if (TrackIdentity.relayIdentityMatchesHint(relayIdentity, songKey)) {
            return true;
        }
        return TrackIdentity.isLiveLyricInTitleIdentity(
                cleanSongTitle,
                songArtist,
                cleanTrackTitle,
                trackArtist);
    }

    public static boolean isLiveLyricInTitleForSong(
            String songTitle,
            String songArtist,
            String trackTitle,
            String trackArtist) {
        return TrackIdentity.isLiveLyricInTitleIdentity(
                songTitle,
                songArtist,
                trackTitle,
                trackArtist);
    }

    public static boolean isWeakLiveLyricInTitleForSong(
            String songTitle,
            String songArtist,
            String trackTitle,
            String trackArtist) {
        return TrackIdentity.isWeakLiveLyricInTitleIdentity(
                songTitle,
                songArtist,
                trackTitle,
                trackArtist);
    }

    public static boolean isLiveLyricInTitleCandidateNeedingTextCheck(
            String songTitle,
            String songArtist,
            String trackTitle,
            String trackArtist) {
        return TrackIdentity.isLiveLyricInTitleCandidateNeedingTextCheck(
                songTitle,
                songArtist,
                trackTitle,
                trackArtist);
    }

    public static boolean isSameArtist(String expectedArtist, String incomingArtist) {
        return TrackIdentity.isSameArtist(expectedArtist, incomingArtist);
    }

    public static boolean artistCarriesTrackTitle(String incomingArtist, String expectedTitle) {
        return TrackIdentity.artistCarriesTrackTitle(incomingArtist, expectedTitle);
    }

    public static boolean isBlankTitleSameTrackMutation(
            String songTitle,
            String songArtist,
            String trackTitle,
            String trackArtist) {
        return TrackIdentity.isBlankTitleSameTrackMutation(
                songTitle,
                songArtist,
                trackTitle,
                trackArtist);
    }

    public static boolean isCompositeArtistMatchingTrack(
            String compositeArtist,
            String trackTitle,
            String trackArtist) {
        if (TrackIdentity.isBlankDisplayText(compositeArtist)
                || TrackIdentity.isBlankDisplayText(trackTitle)) {
            return false;
        }
        return TrackIdentity.compositeArtistMatchesHint(
                compositeArtist,
                TrackIdentity.buildKey(trackTitle, trackArtist));
    }

    public static String extractFallbackTitleFromComposite(
            String compositeArtist,
            String knownTitle,
            String knownArtist) {
        return TrackIdentity.extractFallbackTitleFromComposite(
                compositeArtist,
                knownTitle,
                knownArtist);
    }

    public static boolean isBlankDisplayTitle(CharSequence title) {
        return TrackIdentity.isBlankDisplayText(title);
    }

    public static String buildCanonicalTrackKey(
            String playerPackage,
            String title,
            String artist,
            String songId,
            String songName) {
        String cleanPkg = playerPackage == null ? "" : playerPackage.trim();
        String cleanId = songId == null ? "" : songId.trim();
        String rawTitle = (title != null && !title.trim().isEmpty()) ? title : songName;
        String cleanTitle = rawTitle == null ? "" : rawTitle.trim();
        String cleanArtist = artist == null ? "" : artist.trim();
        if (cleanPkg.isEmpty() && cleanId.isEmpty() && cleanTitle.isEmpty() && cleanArtist.isEmpty()) {
            return "";
        }
        if (!cleanTitle.isEmpty()) {
            return cleanPkg + "|" + TrackIdentity.buildKey(cleanTitle, cleanArtist);
        }
        return cleanPkg + "|id:" + cleanId + "|" + TrackIdentity.buildKey("", cleanArtist);
    }

    public static float horizontalScalePivot(
            int resolvedAlignment,
            boolean rtl,
            float contentLeft,
            float contentWidth) {
        return LyricUiLayoutPolicy.horizontalScalePivot(
                resolvedAlignment, rtl, contentLeft, contentWidth);
    }

    public static String resolveTranslation(WordLine line) {
        return LyricAuxiliaryTextPolicy.translation(line);
    }

    public static String resolveRomanization(WordLine line, boolean enabled) {
        return LyricAuxiliaryTextPolicy.romanization(line, enabled);
    }

    public static float secondaryScale(
            boolean appleStyle,
            boolean reducedMotion,
            float appearance) {
        return LyricSecondaryLayoutPolicy.secondaryScale(appleStyle, reducedMotion, appearance);
    }

    public static boolean isVocalReady(WordLine main, long positionMs, boolean appleStyle) {
        return LyricSecondaryLayoutPolicy.isVocalReady(main, positionMs, appleStyle);
    }

    public static int resolveFocusAnchorIndex(WordLyricModel model, long positionMs) {
        return OfficialLyricViewportSupport.resolveInAppFocusAnchorIndex(model, positionMs);
    }

    public static DrawFrame previewDrawFrame(
            WordLyricModel model,
            int lineIndex,
            long positionMs) {
        if (model == null) {
            return null;
        }
        WordLine line = model.lineAt(lineIndex);
        return OfficialLyricViewportSupport.createInAppDrawFrame(
                model, line, lineIndex, positionMs, false);
    }

    public static CardModel createPlainModel(String text) {
        WordLine line = createPlainLine(text);
        WordLyricModel model = new WordLyricModel();
        model.lines.add(line);
        model.officialLines.add(line);
        ArrayList<WordLine> rows = new ArrayList<>(1);
        rows.add(line);
        return new CardModel(model, rows);
    }

    public static WordLine createPlainLine(String text) {
        String safe = text == null ? "" : text.trim();
        ArrayList<WordRange> empty = new ArrayList<>();
        WordLine line = new WordLine(0L, safe, empty, Long.MAX_VALUE / 4L, LyricTimingMode.LINE_TIMED);
        line.sourceAlignment = ALIGN_CENTER;
        line.sourceAlignmentProvided = false;
        return line;
    }

    public static final class CardModel {
        public final WordLyricModel model;
        public final List<WordLine> rows;

        CardModel(WordLyricModel model, List<WordLine> rows) {
            this.model = model;
            this.rows = rows == null ? Collections.emptyList() : Collections.unmodifiableList(rows);
        }

        public static CardModel empty() {
            return new CardModel(null, Collections.emptyList());
        }
    }

    public static List<WordLine> assembleCardRows(Context context, String encodedPayloadJson) {
        return assembleCardModel(context, encodedPayloadJson).rows;
    }

    public static CardModel assembleCardModel(Context context, String encodedPayloadJson) {
        LyricContentCleanupConfig cleanup = context == null
                ? LyricContentCleanupConfig.defaults()
                : LyricContentCleanupRepository.load(BridgeSettings.prefs(context));
        boolean waitingDotsEnabled = context == null
                || LyricUiConfigRepository.load(BridgeSettings.prefs(context)).waitingDotsEnabled;
        return assembleCardModel(encodedPayloadJson, cleanup, waitingDotsEnabled);
    }

    public static CardModel assembleCardModel(
            String encodedPayloadJson,
            boolean copyrightNotices,
            boolean productionCredits,
            boolean titleArtistLead) {
        return assembleCardModel(
                encodedPayloadJson, copyrightNotices, productionCredits, titleArtistLead, true);
    }

    public static CardModel assembleCardModel(
            String encodedPayloadJson,
            boolean copyrightNotices,
            boolean productionCredits,
            boolean titleArtistLead,
            boolean waitingDotsEnabled) {
        LyricContentCleanupConfig cleanup = LyricContentCleanupConfig.defaults()
                .buildUpon()
                .copyrightNoticesEnabled(copyrightNotices)
                .productionCreditsEnabled(productionCredits)
                .titleArtistLeadEnabled(titleArtistLead)
                .build();
        return assembleCardModel(encodedPayloadJson, cleanup, waitingDotsEnabled);
    }

    private static CardModel assembleCardModel(
            String encodedPayloadJson,
            LyricContentCleanupConfig cleanup,
            boolean waitingDotsEnabled) {
        LyricInfoContract.Payload parsed = LyricInfoContract.parse(encodedPayloadJson);
        if (parsed == null) {
            return CardModel.empty();
        }
        String trackKey = parsed.trackKey == null ? "" : parsed.trackKey;
        String originalDisplay = parsed.lyric;
        String originalRaw = parsed.rawLyric;
        String cleanedDisplay = LyricOpeningCleanup.clean(
                originalDisplay, originalRaw, trackKey, cleanup).timedText;
        String cleanedRaw = LyricInfoContract.containsTimedLrc(originalRaw)
                ? LyricOpeningCleanup.clean(originalRaw, trackKey, cleanup).timedText
                : originalRaw;
        String cleanedTranslation = LyricOpeningCleanup.clean(
                parsed.translationLyric, originalRaw, trackKey, cleanup).timedText;
        String assembleRaw = LyricInfoContract.containsTimedLrc(cleanedRaw)
                ? cleanedRaw
                : cleanedDisplay;
        if (!LyricInfoContract.containsTimedLrc(assembleRaw)) {
            return CardModel.empty();
        }
        WordLyricModel model = new NativeLyricModelAssembler(null).assemble(
                assembleRaw,
                true,
                cleanedDisplay,
                LyricInfoContract.containsTimedLrc(cleanedDisplay),
                cleanedTranslation,
                parsed.lineMetadata).model;
        if (model == null || model.lines.isEmpty()) {
            return CardModel.empty();
        }
        if (waitingDotsEnabled) {
            List<LyricWaitingDotsPolicy.BreakWindow> breaks = LyricWaitingDotsPolicy.breaks(model);
            for (int i = 0; i < breaks.size(); i++) {
                LyricWaitingDotsPolicy.BreakWindow win = breaks.get(i);
                if (hasOverlappingWaitingDots(model.lines, win.startMillis, win.endMillis)) {
                    continue;
                }
                WordLine dots = WordLine.waitingDots(win.startMillis, win.endMillis);
                if (win.hostLine != null) {
                    dots.sourceAlignment = win.hostLine.sourceAlignment;
                    dots.sourceAlignmentProvided = win.hostLine.sourceAlignmentProvided;
                }
                model.insertLineChronologically(dots);
            }
        }
        model.officialLines.clear();
        model.officialLines.addAll(model.lines);
        model.renderableTextIndexBuilt = false;
        return new CardModel(model, new ArrayList<>(model.lines));
    }

    private static boolean hasOverlappingWaitingDots(
            List<WordLine> lines,
            long startMillis,
            long endMillis) {
        for (int i = 0; i < lines.size(); i++) {
            WordLine existing = lines.get(i);
            if (existing != null
                    && existing.isWaitingDots
                    && existing.timeMillis < endMillis
                    && existing.endTimeMillis > startMillis) {
                return true;
            }
        }
        return false;
    }
}
