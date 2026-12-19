package com.naivety.zhicolor.bridge;

import android.app.KeyguardManager;
import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.app.Notification;
import android.service.notification.StatusBarNotification;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.ResultReceiver;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.TextPaint;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONObject;

import com.naivety.zhicolor.bridge.render.AppleLyricCascadeTracker;
import com.naivety.zhicolor.bridge.render.AppleLyricMotionPolicy;
import com.naivety.zhicolor.bridge.render.CachedDrawFrame;
import com.naivety.zhicolor.bridge.render.CharLiftGeometry;
import com.naivety.zhicolor.bridge.render.SyllableLiftMotion;
import com.naivety.zhicolor.bridge.render.WordEmphasisMotion;
import com.naivety.zhicolor.bridge.render.WordEmphasisGeometry;
import com.naivety.zhicolor.bridge.render.DrawFrame;
import com.naivety.zhicolor.bridge.render.LineTimedProgress;
import com.naivety.zhicolor.bridge.render.LineProgressLiftMotion;
import com.naivety.zhicolor.bridge.render.LyricColorCrossfadeController;
import com.naivety.zhicolor.bridge.render.LyricDrawLine;
import com.naivety.zhicolor.bridge.render.LyricDrawLayoutEngine;
import com.naivety.zhicolor.bridge.render.LyricSecondaryWindowPolicy;
import com.naivety.zhicolor.bridge.render.LyricTimingMode;
import com.naivety.zhicolor.bridge.render.LyricTrackEntryTransition;
import com.naivety.zhicolor.bridge.render.LyricTranslationMarqueeMotion;
import com.naivety.zhicolor.bridge.render.LyricOverlapHandoffPolicy;
import com.naivety.zhicolor.bridge.render.LyricRevealFeatherPolicy;
import com.naivety.zhicolor.bridge.render.LyricViewportMotionPolicy;
import com.naivety.zhicolor.bridge.render.LyricWakeTransitionPolicy;
import com.naivety.zhicolor.bridge.render.LyricWakeRowPolicy;
import com.naivety.zhicolor.bridge.render.LyricWrappedWindowMotion;
import com.naivety.zhicolor.bridge.render.LyricsRecyclerGeometry;
import com.naivety.zhicolor.bridge.render.OfficialLyricFrameResolver;
import com.naivety.zhicolor.bridge.render.WordLine;
import com.naivety.zhicolor.bridge.render.WordLyricModel;
import com.naivety.zhicolor.bridge.render.WordLyricRenderConstants;
import com.naivety.zhicolor.bridge.render.WordLyricRenderSupport;
import com.naivety.zhicolor.bridge.render.WordRange;
import com.naivety.zhicolor.bridge.render.ZhiToolLyricMotion;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.ref.WeakReference;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import com.naivety.zhicolor.bridge.bootstrap.SystemUiRuntimeBootstrap;
import com.naivety.zhicolor.bridge.diagnostics.BridgeDebugApplyPolicy;
import com.naivety.zhicolor.bridge.diagnostics.BridgeDebugArea;
import com.naivety.zhicolor.bridge.diagnostics.BridgeDebugConfig;
import com.naivety.zhicolor.bridge.diagnostics.BridgeEvents;
import com.naivety.zhicolor.bridge.diagnostics.BridgePerformanceSampler;
import com.naivety.zhicolor.bridge.diagnostics.ArtworkDiagnostics;
import com.naivety.zhicolor.bridge.diagnostics.SensitiveFieldRedactor;
import com.naivety.zhicolor.bridge.diagnostics.StructuredBridgeLog;
import com.naivety.zhicolor.bridge.players.kuwo.KuWoCoverPolicy;
import com.naivety.zhicolor.bridge.players.kuwo.KuWoMediaIdentityPolicy;
import com.naivety.zhicolor.bridge.players.kuwo.KuWoPluginMediaModelReader;
import com.naivety.zhicolor.bridge.players.kuwo.KuWoSameTrackLyricRetention;
import com.naivety.zhicolor.bridge.players.kuwo.KuWoSystemUiRuntime;
import com.naivety.zhicolor.bridge.systemui.artwork.ArtworkTrace;
import com.naivety.zhicolor.bridge.systemui.artwork.DynamicArtworkRuntime;
import com.naivety.zhicolor.bridge.systemui.lyrics.LyricsRecyclerFieldAccessor;
import com.naivety.zhicolor.bridge.systemui.lyrics.LyricsRecyclerPolicy;
import com.naivety.zhicolor.bridge.systemui.lyrics.SystemUiLoadLyricPolicy;
import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

public final class LockscreenLyricsModule extends XposedModule {
    static volatile LockscreenLyricsModule zhiInstance;
    private static final String TAG = "LockscreenLyrics";
    private static final String LYRIC_PARSE_TRACE_TAG = "LockscreenLyricsParse";
    private static final String LYRIC_RENDER_PIPELINE_REVISION =
            "native-v15-continuous-lyric-handoff";
    // Runtime debug is off by default. Enable it from the settings Debug page, or with
    // log.tag.LockscreenLyrics=DEBUG. Release and debug APKs share the same default.
    private static final boolean LYRIC_VERBOSE_DIAGNOSTICS_ENABLED = false;
    private static final boolean LYRIC_PARSE_TRACE_ENABLED = false;
    private static final int LYRIC_PARSE_TRACE_CHUNK_SIZE = 3000;
    private static volatile String logProcessName = "unknown";
    private static volatile LyricUiConfig runtimeLyricUiConfig = LyricUiConfig.defaults();
    private static final String MODULE_PACKAGE = "com.naivety.zhicolor";
    private static final String SYSTEMUI_PACKAGE = "com.android.systemui";
    private static final String OPLUS_MEDIA_CONTROL_SERVICE_CLASS =
            "com.android.server.media.OplusMediaControlService";
    private static final String OPLUS_HISTORY_WHITELIST_METHOD =
            "isInHistoryPlayInfoWhiteList";
    private static final String OPLUS_MEDIA_BLACKLIST_METHOD = "isInMediaBlackList";
    private static final String OPLUS_PLUGIN_CLASS_LOADER_CLASS =
            "com.android.systemui.shared.plugins.OPlusPluginClassLoader";
    private static final String OPLUS_PLUGIN_FACTORY_CLASS =
            "com.android.systemui.shared.plugins.PluginInstance$PluginFactory";
    private static final String OPLUS_PLUGIN_FACTORY_CREATE_CLASS_LOADER_METHOD =
            "createClassLoader";
    private static final String LYRICS_RECYCLER_VIEW_CLASS =
            "com.oplus.systemui.plugins.shared.template.component.media.view.LyricsRecyclerView";
    private static final String LYRICS_SWITCHER_VIEW_CLASS =
            "com.oplus.systemui.plugins.shared.template.component.media.view.LyricsSwitcherView";
    private static final String DIRECTION_AWARE_SEEK_BAR_CLASS =
            "com.oplus.systemui.plugins.shared.template.component.media.view.DirectionAwareSeekBar";
    private static final String COUI_SEEK_BAR_BASE_CLASS =
            "com.coui.appcompat.seekbar.core.b";
    private static final String OPLUS_LYRIC_INFO_KEY = LyricInfoContract.METADATA_KEY;
    private static final String OPLUS_RAW_LYRIC_INFO_KEY = LyricInfoContract.JSON_RAW_LYRIC;
    private static final String HOOK_ID_SYSTEMUI_LOAD_LYRIC = "oplus-word-load-lyric";
    private static final String HOOK_ID_SYSTEMUI_ARTWORK_ICON =
            "oplus-word-artwork-icon";
    private static final String HOOK_ID_SYSTEMUI_SEEDLING_ARTWORK =
            "oplus-seedling-artwork-icon";
    private static final String HOOK_ID_SYSTEMUI_ARTWORK_LOADER_PROBE =
            "oplus-seedling-artwork-loader-probe";
    private static final String HOOK_ID_MEDIA_DATA_METADATA_CHANGED =
            "oplus-media-data-metadata-changed";
    private static final String HOOK_ID_MEDIA_DATA_LOAD_METADATA =
            "oplus-media-data-load-metadata";
    private static final String HOOK_ID_SEEDLING_MEDIA_BUNDLE = "oplus-word-seedling-media-bundle";
    private static final String HOOK_ID_TEXTVIEW_ON_DRAW = "oplus-word-textview-on-draw";
    private static final String HOOK_ID_TEXTVIEW_SET_TEXT = "oplus-word-textview-set-text";
    private static final String HOOK_ID_VIEW_ON_ATTACHED = "oplus-word-view-on-attached";
    private static final String HOOK_ID_VIEW_ON_DETACHED = "oplus-word-view-on-detached";
    private static final String HOOK_ID_VIEW_SET_CONTENT_DESCRIPTION =
            "oplus-translation-button-content-description";
    private static final String HOOK_ID_VIEW_SET_VISIBILITY =
            "oplus-translation-button-visibility";
    private static final String HOOK_ID_VIEW_WINDOW_VISIBILITY =
            "oplus-lyric-window-visibility";
    private static final String HOOK_ID_IMAGE_VIEW_SET_IMAGE_DRAWABLE =
            "oplus-translation-button-image-drawable";
    private static final String HOOK_ID_IMAGE_VIEW_SET_IMAGE_BITMAP =
            "oplus-translation-button-image-bitmap";
    private static final String HOOK_ID_PLUGIN_CLASS_LOADER_CONSTRUCTOR =
            "oplus-word-plugin-classloader-constructor";
    private static final String HOOK_ID_PLUGIN_CLASS_LOADER_FACTORY =
            "oplus-word-plugin-classloader-factory";
    private static final String HOOK_ID_LYRICS_RECYCLER = "oplus-word-lyrics-recycler";
    private static final String HOOK_ID_MEDIA_SEEK_BAR = "oplus-word-media-seekbar";
    private static final String HOOK_ID_LYRICS_RECYCLER_NOTIFY_GUARD =
            "oplus-word-lyrics-recycler-notify-guard";
    private static final String HOOK_ID_RECYCLER_ADAPTER_NOTIFY_CHANGED =
            "oplus-word-recycler-adapter-notify-changed";
    private static final String HOOK_ID_RUS_GET_WHITE_LIST = "oplus-media-rus-get-white-list";
    private static final String HOOK_ID_GET_LYRIC_ENTRANCE = "oplus-media-get-lyric-entrance";
    private static final String HOOK_ID_UPDATE_PKG_ACTIONS_RULE = "oplus-media-update-pkg-actions-rule";
    private static final String HOOK_ID_TRANSLATION_TOGGLE_ACTION =
            "oplus-media-translation-toggle-action";
    private static final String HOOK_ID_TRANSLATION_MAIN_ACTIONS =
            "oplus-media-translation-main-actions";
    private static final String HOOK_ID_OPLUS_HISTORY_WHITELIST =
            "oplus-media-history-whitelist-salt";
    private static final String HOOK_ID_OPLUS_MEDIA_BLACKLIST =
            "oplus-media-blacklist-bypass";
    private static final String HOOK_ID_AOD_MEDIA_SUPPORT =
            "oplus-aod-media-support";
    private static final String TRANSLATION_TOGGLE_ACTION =
            LyricInfoContract.ACTION_TOGGLE_TRANSLATION;
    private static final String TRANSLATION_PREFERENCES_NAME = LyricUiSettings.PREFERENCES_NAME;
    private static final int TRANSLATION_ICON_FINGERPRINT_SIZE = 48;
    private static final int OPLUS_LYRIC_ENTRANCE_ALL = 52;
    private static final long SCREEN_TIMEOUT_USER_ACTIVITY_INTERVAL_MS =
            LyricTimingTuningConstants.ScreenTimeout.USER_ACTIVITY_INTERVAL_MS;
    private static final long SCREEN_TIMEOUT_WAKE_LOCK_LEASE_MS =
            LyricTimingTuningConstants.ScreenTimeout.WAKE_LOCK_LEASE_MS;
    private static final long SCREEN_TIMEOUT_VISIBLE_LYRIC_VIEW_MAX_AGE_MS =
            LyricTimingTuningConstants.ScreenTimeout.VISIBLE_LYRIC_VIEW_MAX_AGE_MS;
    private static final long SCREEN_TIMEOUT_MODEL_EVIDENCE_GRACE_MS =
            LyricTimingTuningConstants.ScreenTimeout.MODEL_EVIDENCE_GRACE_MS;
    private static final long SCREEN_TIMEOUT_USER_PRESENT_RECHECK_DELAY_MS =
            LyricTimingTuningConstants.ScreenTimeout.USER_PRESENT_RECHECK_DELAY_MS;
    private static final long SCREEN_TIMEOUT_KEYGUARD_STATE_CACHE_MS =
            LyricTimingTuningConstants.ScreenTimeout.KEYGUARD_STATE_CACHE_MS;
    private static final long SCREEN_TIMEOUT_VISIBLE_LYRIC_NOTE_THROTTLE_MS =
            LyricTimingTuningConstants.ScreenTimeout.VISIBLE_LYRIC_NOTE_THROTTLE_MS;
    private static final long OFFICIAL_DRAW_FRAME_TRANSIENT_MISS_GRACE_MS =
            LyricTimingTuningConstants.OfficialLyric.DRAW_FRAME_TRANSIENT_MISS_GRACE_MS;
    private static final long SYSTEMUI_LYRIC_MODEL_HANDOFF_MAX_MS =
            LyricTimingTuningConstants.OfficialLyric.SYSTEMUI_LYRIC_MODEL_HANDOFF_MAX_MS;
    private static final long SYSTEMUI_LYRIC_HANDOFF_MIN_MASK_MS =
            LyricTimingTuningConstants.OfficialLyric.SYSTEMUI_LYRIC_HANDOFF_MIN_MASK_MS;
    private static final float SYSTEMUI_LYRIC_HANDOFF_HIDDEN_ALPHA =
            LyricTimingTuningConstants.OfficialLyric.SYSTEMUI_LYRIC_HANDOFF_HIDDEN_ALPHA;
    private static final float SYSTEMUI_LYRIC_VISIBLE_ALPHA =
            LyricTimingTuningConstants.OfficialLyric.SYSTEMUI_LYRIC_VISIBLE_ALPHA;
    private static final long SYSTEMUI_LYRIC_HANDOFF_FADE_IN_MS =
            LyricTimingTuningConstants.OfficialLyric.SYSTEMUI_LYRIC_HANDOFF_FADE_IN_MS;
    private static final long[] AOD_LYRIC_HANDOFF_REDRAW_DELAYS_MS =
            LyricTimingTuningConstants.Aod.HANDOFF_REDRAW_DELAYS_MS;
    private static final long SYSTEMUI_LYRIC_ROW_REBIND_WINDOW_MS =
            LyricTimingTuningConstants.OfficialLyric.SYSTEMUI_LYRIC_ROW_REBIND_WINDOW_MS;
    private static final long SYSTEMUI_TRACK_RESET_POSITION_GUARD_MS =
            LyricTimingTuningConstants.OfficialLyric.SYSTEMUI_TRACK_RESET_POSITION_GUARD_MS;
    private static final long SYSTEMUI_TRACK_RESET_STALE_POSITION_MS =
            LyricTimingTuningConstants.OfficialLyric.SYSTEMUI_TRACK_RESET_STALE_POSITION_MS;
    // Text-only line updates do not need a 60 Hz invalidation loop. Word-timed progress and
    // active row visual transitions still retain the display-rate path below.
    private static final long ACTIVE_LYRIC_FRAME_DELAY_MS =
            LyricTimingTuningConstants.LyricGeneral.ACTIVE_LYRIC_FRAME_DELAY_MS;
    private static final long ACTIVE_LYRIC_STATIC_FRAME_DELAY_MS =
            LyricTimingTuningConstants.LyricGeneral.ACTIVE_LYRIC_STATIC_FRAME_DELAY_MS;
    private static final long AOD_ACTIVE_LYRIC_REFRESH_DELAY_MS =
            LyricTimingTuningConstants.Aod.ACTIVE_LYRIC_REFRESH_DELAY_MS;
    private static final long ACTIVE_LYRIC_RETRY_DELAY_MS =
            LyricTimingTuningConstants.LyricGeneral.ACTIVE_LYRIC_RETRY_DELAY_MS;
    private static final long LYRIC_RECYCLER_SCREEN_STATE_SETTLE_MS =
            LyricTimingTuningConstants.LyricGeneral.LYRIC_RECYCLER_SCREEN_STATE_SETTLE_MS;
    private static final long LYRIC_RECYCLER_SET_CURRENT_SETTLE_MS =
            LyricTimingTuningConstants.LyricGeneral.LYRIC_RECYCLER_SET_CURRENT_SETTLE_MS;
    private static final long ADAPTIVE_LINE_TIMED_RECYCLER_MIN_LAG_MS = 650L;
    private static final long LYRIC_PLAYBACK_POSITION_JUMP_MS =
            LyricTimingTuningConstants.LyricGeneral.PLAYBACK_POSITION_JUMP_MS;
    private static final int LYRIC_BOUND_FRAME_RETRY_MAX =
            LyricTimingTuningConstants.LyricGeneral.BOUND_FRAME_RETRY_MAX;
    private static final int LYRIC_SURFACE_RENDER_PASS_MAX_FRAMES =
            LyricTimingTuningConstants.LyricGeneral.SURFACE_RENDER_PASS_MAX_FRAMES;
    private static final long LYRIC_SURFACE_RENDER_PASS_MAX_MS =
            LyricTimingTuningConstants.LyricGeneral.SURFACE_RENDER_PASS_MAX_MS;
    private static final long LYRIC_UI_STYLE_SETTINGS_RELOAD_MS =
            LyricTimingTuningConstants.LyricGeneral.UI_STYLE_SETTINGS_RELOAD_MS;
    private static final long LYRIC_VISIBILITY_RECOVERY_FIRST_DELAY_MS =
            LyricTimingTuningConstants.LyricGeneral.VISIBILITY_RECOVERY_FIRST_DELAY_MS;
    private static final long LYRIC_VISIBILITY_RECOVERY_SECOND_DELAY_MS =
            LyricTimingTuningConstants.LyricGeneral.VISIBILITY_RECOVERY_SECOND_DELAY_MS;
    private static final long LYRIC_VISIBILITY_RECOVERY_FINAL_DELAY_MS =
            LyricTimingTuningConstants.LyricGeneral.VISIBILITY_RECOVERY_FINAL_DELAY_MS;
    private static final long LYRIC_VISIBILITY_RECOVERY_LONG_DELAY_MS =
            LyricTimingTuningConstants.LyricGeneral.VISIBILITY_RECOVERY_LONG_DELAY_MS;
    private static final long LYRIC_VISIBILITY_RECOVERY_LAST_DELAY_MS =
            LyricTimingTuningConstants.LyricGeneral.VISIBILITY_RECOVERY_LAST_DELAY_MS;
    private static final long LYRIC_SURFACE_PROVISIONAL_DRAW_GRACE_MS =
            LyricTimingTuningConstants.LyricGeneral.SURFACE_PROVISIONAL_DRAW_GRACE_MS;
    private static final long[] LYRIC_VISIBILITY_RECOVERY_DELAYS_MS =
            LyricTimingTuningConstants.LyricGeneral.VISIBILITY_RECOVERY_DELAYS_MS;
    private static final long TRANSLATION_TOGGLE_LAYOUT_FRAME_MS =
            LyricTimingTuningConstants.Translation.TOGGLE_LAYOUT_FRAME_MS;
    private static final float OFFICIAL_LYRIC_INACTIVE_BLUR_RADIUS_PX =
            LyricTimingTuningConstants.OfficialLyric.INACTIVE_BLUR_RADIUS_PX;
    private static final float OFFICIAL_LYRIC_BLUR_ZERO_THRESHOLD_PX =
            LyricTimingTuningConstants.OfficialLyric.BLUR_ZERO_THRESHOLD_PX;
    private static final long OFFICIAL_LYRIC_ROW_SCALE_ATTACH_SUPPRESS_MS =
            LyricTimingTuningConstants.OfficialLyric.ROW_SCALE_ATTACH_SUPPRESS_MS;
    private static final long AOD_WORD_PROGRESS_TO_LINE_ANIMATION_MS =
            LyricTimingTuningConstants.Aod.WORD_PROGRESS_TO_LINE_ANIMATION_MS;
    private static final float ACTIVE_LYRIC_CENTER_OFFSET_DP =
            LyricTimingTuningConstants.LyricGeneral.ACTIVE_LYRIC_CENTER_OFFSET_DP;
    private static final float ACTIVE_LYRIC_POSITION_SHIFT_UP_DP =
            LyricTimingTuningConstants.LyricGeneral.ACTIVE_LYRIC_POSITION_SHIFT_UP_DP;
    // A bound lyric row is reused by more than one immersive RecyclerView during SystemUI
    // cross-fades. Reusing a frame by TextView identity can therefore carry the old surface's
    // adapter position into the new surface. Resolve every frame from the current binding.
    private static final boolean OFFICIAL_DRAW_FRAME_REUSE_ENABLED =
            LyricTimingTuningConstants.OfficialLyric.DRAW_FRAME_REUSE_ENABLED;
    private static final long OFFICIAL_FRAME_DECISION_LOG_INTERVAL_MS =
            LyricTimingTuningConstants.OfficialLyric.FRAME_DECISION_LOG_INTERVAL_MS;
    private static final long OFFICIAL_ADAPTER_SUPPRESSION_LOG_INTERVAL_MS =
            LyricTimingTuningConstants.OfficialLyric.ADAPTER_SUPPRESSION_LOG_INTERVAL_MS;
    private static final Pattern LRC_TIME_TAG = Pattern.compile("\\[[0-9]{1,3}:[0-9]{2}(?:[.:][0-9]{1,3})?\\]");
    private volatile WordLyricModel currentWordLyricModel;
    private volatile String currentWordLyricModelSignature = "";
    private final Object wordLyricModelCacheLock = new Object();
    private volatile String currentWordLyricModelTrackKey = "";
    private final LyricTrackRevealPolicy trackRevealPolicy = new LyricTrackRevealPolicy();
    private volatile long lastTextViewSpanLogAt;
    private volatile long lastTextViewDrawLogAt;
    private volatile long lastRecyclerLogAt;
    private volatile long lastRecyclerScrollStabilizeLogAt;
    private volatile long lastLyricsRecyclerForceAlignLogAt;
    private volatile long lastOfficialLyricPayloadLogAt;
    private volatile long lastLyricLayoutDiagnosticsLogAt;
    private volatile long lastOfficialFrameDecisionLogAt;
    private final Map<String, Long> officialRendererFallbackLogAt =
            new ConcurrentHashMap<>();
    private volatile String lastOfficialFrameDecisionLogKey = "";
    private static final Map<String, Long> officialAdapterSuppressionLogTimes =
            new ConcurrentHashMap<>();
    private volatile long lastActiveRefreshLogAt;
    private volatile long lastSeedlingPlaybackStateLogAt;
    private final Object playbackClockLock = new Object();
    private volatile long lastComputedPositionMs = -1L;
    private volatile long lastComputedPositionElapsedMs = -1L;
    /** Correction (signed ms) still being slewed into the playing clock from its anchor. */
    private volatile long clockSlewMs;
    /** The anchor was invented by a track reset, not read from the player. */
    private volatile boolean clockAnchorSynthetic;
    private volatile long currentTrackDurationMs = -1L;
    private final LyricScrubSyncPolicy lyricScrubSyncPolicy = new LyricScrubSyncPolicy();
    private final LyricScrubMotionController.TrackingBlurTransition scrubTrackingBlurTransition =
            new LyricScrubMotionController.TrackingBlurTransition();
    private final Object scrubScrollSessionsLock = new Object();
    private final WeakHashMap<View, ScrubRecyclerBinding> scrubScrollSessions =
            new WeakHashMap<>();
    private final int[] scrubRowOffsetScratch = new int[2];
    private volatile boolean scrubMotionFramePosted;
    private volatile boolean scrubSecondaryHandoffForceAnimate;
    private final Runnable scrubMotionFrameRunnable = this::runScrubMotionFrame;
    private volatile Method lyricsRecyclerModelUpdateMethod;
    private volatile Class<?> lyricsRecyclerModelClass;
    private final ThreadLocal<Boolean> drivingLyricsRecyclerFromScrub = new ThreadLocal<>();
    private final Object pluginSeekBarListenerHookLock = new Object();
    private final Set<Class<?>> hookedPluginSeekBarListenerClasses =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private volatile WeakReference<View> activeScrubSeekBar = new WeakReference<>(null);
    private volatile long lastSeedlingActiveLineTimeMs = -1L;
    private volatile long lastSeedlingActiveLineObservedAtMs = -1L;
    private volatile long lastLyricTrackPositionResetLogAt;
    private volatile long lyricTrackPositionResetGuardUntilElapsedMs;
    private volatile long lastSystemUiTrackIdentityChangedAtElapsedMs;
    private volatile long lastStalePlaybackPositionIgnoredLogAt;
    private volatile long lastTransientLyricInfoMissLogAt;
    private volatile boolean lastSystemUiPackageSupported;
    private volatile String currentLyricProviderPackage = "";
    private volatile LyricInfoContract.Payload currentLyricProviderPayload;
    private volatile LyricInfoContract.Payload currentLyricOriginalPayload;
    private volatile String currentLyricObservedTrackKey = "";
    private final SystemUiLyricPublicationGate systemUiLyricPublicationGate =
            new SystemUiLyricPublicationGate();
    private volatile String playbackClockTrackKey = "";
    private volatile boolean lastPlaybackIsPlaying = true;
    private volatile float lastPlaybackSpeed = 1f;
    private volatile int lastSystemUiPlaybackState = -1;
    private volatile int lastLoggedSystemUiPlaybackState = -100;
    private volatile String lastSystemUiSongName = "";
    private volatile String lastSystemUiArtistName = "";
    private volatile String lastSystemUiAlbumName = "";
    // Media id/duration of the last SystemUI metadata load and the live-lyric title rules.
    private final SystemUiLiveLyricIdentity systemUiMediaIdentity = new SystemUiLiveLyricIdentity();
    private volatile boolean systemUiHasOfficialLyric;
    private volatile SystemUiDexKitAdapter.Targets systemUiDexKitTargets;
    private final Object officialLyricsRecyclerCompatibilityLock = new Object();
    // Strong values are scoped to the active plugin generation and explicitly cleared when a
    // replacement ClassLoader arrives; this keeps the hot path fast without pinning old loaders.
    private final Map<Class<?>, OfficialLyricsRecyclerCompatibility.Binding>
            officialLyricsRecyclerBindings = new IdentityHashMap<>();
    private final Map<Class<?>, Boolean> unavailableOfficialLyricsRecyclerBindings =
            new IdentityHashMap<>();
    private volatile SystemUiLyricLoadContext latestSystemUiLyricLoadContext;
    private volatile Method systemUiMetadataRefreshMethod;
    private volatile boolean systemUiMetadataRefreshMethodUnavailableLogged;
    private volatile boolean oplusLyricEntranceOverrideLogged;
    private final KuWoSystemUiRuntime kuWoRuntime = new KuWoSystemUiRuntime();
    private volatile boolean oplusPluginMediaModelHookInstalled;
    private volatile OplusPluginDexKitAdapter.Targets oplusPluginKuWoTargets;
    /** Immersive controller entry resolved in the same DexKit pass as the media-model targets. */
    private volatile Method resolvedLyricPositionController;
    private volatile boolean lyricPositionControllerHooked;
    // Monotonic guard for the vendor timed-lyric method; touched only on the SystemUI main thread.
    private WeakReference<View> timedLyricGuardRecycler = new WeakReference<>(null);
    private WeakReference<WordLyricModel> timedLyricGuardModel = new WeakReference<>(null);
    private long timedLyricGuardPosition = -1L;
    private long timedLyricGuardElapsedMs = -1L;
    private volatile boolean oplusMediaPolicyHooksInstalled;
    private volatile boolean oplusHistoryWhitelistHookInstalled;
    private volatile boolean oplusMediaBlacklistHookInstalled;
    private volatile boolean aodMediaSupportHookInstalled;
    private final LockscreenImmersiveControlsController immersiveControlsController =
            new LockscreenImmersiveControlsController();
    private final LockscreenNotificationCapsuleController notificationCapsuleController =
            new LockscreenNotificationCapsuleController();
    private volatile boolean lockscreenImmersiveControlsHooksInstalled;
    private volatile boolean lockscreenNotificationCapsuleHooksInstalled;
    private Paint curtainBottomFadePaint;
    private LinearGradient curtainBottomFadeShader;
    private final Matrix curtainBottomFadeMatrix = new Matrix();
    private WeakReference<View> standaloneImmersiveRecyclerRef = new WeakReference<>(null);
    private volatile int backgroundFallbackPlaybackState;
    private static final long IMMERSIVE_TRACK_TRANSITION_GRACE_MS = 2_500L;
    private final Runnable immersiveTrackTransitionRecheckRunnable =
            this::notifyImmersivePlaybackStateChanged;
    private final Set<String> loggedOplusHistoryIntegrationPackages =
            ConcurrentHashMap.newKeySet();
    private final Set<String> loggedOplusHistoryManifestFailures =
            ConcurrentHashMap.newKeySet();
    private final Set<String> loggedOplusBlacklistBypassPackages =
            ConcurrentHashMap.newKeySet();
    private final Set<String> loggedAodMediaSupportPackages =
            ConcurrentHashMap.newKeySet();
    private volatile boolean translationToggleActionHookInstalled;
    private volatile boolean translationMainActionsHookInstalled;
    private volatile boolean injectedTranslationToggleActionHookInstalled;
    private volatile boolean injectedTranslationToggleActionLogged;
    private volatile boolean injectedTranslationToggleActionFailureLogged;
    private volatile Object oplusMediaActionPrioritySelector;
    private volatile Method oplusUpdatePkgActionsRuleMethod;
    private volatile Object[] lastOplusPkgActionsRuleArgs;
    private volatile Object[] rawOplusPkgActionsRuleArgs;
    private String lastTranslationModelRebindKey = "";
    private final Set<String> translationToggleRule0Packages =
            ConcurrentHashMap.newKeySet();
    private final Set<String> pendingTranslationToggleRule0Packages =
            ConcurrentHashMap.newKeySet();
    private final Set<String> refreshedTranslationToggleRule0Packages =
            ConcurrentHashMap.newKeySet();
    private final Set<String> providerDeclaredTranslationTogglePackages =
            ConcurrentHashMap.newKeySet();
    private final Map<String, Boolean> translationButtonEnabledByPackage =
            new ConcurrentHashMap<>();
    private final Map<String, WeakReference<Object>> latestTranslationMediaButtons =
            new ConcurrentHashMap<>();
    private final TranslationToggleMediaActionBinder translationToggleActionBinder =
            new TranslationToggleMediaActionBinder(new TranslationToggleMediaActionBinder.Host() {
                @Override
                public Context currentApplicationContext() {
                    return LockscreenLyricsModule.currentApplicationContext();
                }

                @Override
                public String logProcessName() {
                    return logProcessName;
                }

                @Override
                public boolean isLyricInfoTranslationEnabled(String packageName) {
                    return selectedAuxiliary(packageName) != LyricAuxiliaryMode.OFF;
                }

                @Override
                public String actionDescription(String packageName) {
                    return auxiliaryActionDescription(packageName);
                }

                @Override
                public void rememberTranslationIconFingerprint(Drawable drawable) {
                    LockscreenLyricsModule.this.rememberTranslationIconFingerprint(drawable);
                }

                @Override
                public void onTranslationToggleClicked(String packageName) {
                    LockscreenLyricsModule.this.toggleLyricInfoTranslation(packageName);
                }
            });
    private final LockscreenHeaderTranslationButtonController headerTranslationButtonController =
            new LockscreenHeaderTranslationButtonController(
                    new LockscreenHeaderTranslationButtonController.Host() {
                        @Override
                        public Context currentApplicationContext() {
                            return LockscreenLyricsModule.currentApplicationContext();
                        }

                        @Override
                        public boolean isFeatureEnabled() {
                            return ZhiBridgeRuntime.enabled();
                        }

                        @Override
                        public String currentPackageName() {
                            return currentTranslationPreferencePackage();
                        }

                        @Override
                        public boolean userWantsButton(String packageName) {
                            return userWantsTranslationButton(packageName);
                        }

                        @Override
                        public boolean hasTranslations() {
                            return currentTranslationCountForAction() > 0;
                        }

                        @Override
                        public boolean isTranslationEnabled(String packageName) {
                            return selectedAuxiliary(packageName) != LyricAuxiliaryMode.OFF;
                        }

                        @Override
                        public String actionDescription(String packageName) {
                            return auxiliaryActionDescription(packageName);
                        }

                        @Override
                        public Drawable createHeaderTranslationIconDrawable(String packageName) {
                            return translationToggleActionBinder
                                    .createHeaderTranslationIconDrawable(packageName);
                        }

                        @Override
                        public void onTranslationToggleClicked(String packageName) {
                            toggleLyricInfoTranslation(packageName);
                        }

                        @Override
                        public float currentCardDarkInkFraction() {
                            return backgroundHost.cardContrastSynchronizer().currentDarkInkFraction();
                        }

                        @Override
                        public void onHeaderButtonInteraction() {
                            immersiveControlsController.onUserInteraction();
                        }

                        @Override
                        public float currentCardRevealButtonAlpha() {
                            return 1f;
                        }

                        @Override
                        public boolean isCardHiddenByImmersiveControls(ViewGroup cardRoot) {
                            return immersiveControlsController.isCardHiddenByImmersiveControls(cardRoot);
                        }
                    });

    private boolean useHeaderTopLeftTranslationButton(Context context) {
        Context target = context != null ? context : currentApplicationContext();
        return headerTranslationButtonController.supportsHeaderTopLeftSlot(target);
    }
    private final Map<String, LyricAuxiliaryMode.Choices> auxiliaryChoices = new ConcurrentHashMap<>();
    private volatile LyricAuxiliaryMode availableAuxiliary = LyricAuxiliaryMode.OFF;
    private volatile boolean screenTimeoutReceiverRegistered;
    private volatile boolean statusBarDozing;
    private WeakReference<Object> statusBarStateControllerRef = new WeakReference<>(null);
    private volatile Method statusBarIsDozingMethod;
    private volatile boolean systemUiLyricModeKeepAwakeActive;
    private volatile boolean lyricUiScrollScaleEnabled = LyricUiConfig.defaults().scaleEnabled;
    private volatile boolean lyricUiInactiveBlurEnabled = LyricUiConfig.defaults().blurEnabled;
    private volatile boolean lyricUiLineTimedProgressEnabled =
            LyricUiSettings.DEFAULT_LINE_TIMED_PROGRESS_ENABLED;
    private volatile boolean lyricUiTranslationProgressEnabled =
            LyricUiSettings.DEFAULT_TRANSLATION_PROGRESS_ENABLED;
    private volatile boolean screenTimeoutSmartEnabled =
            LyricUiSettings.DEFAULT_SCREEN_TIMEOUT_ENABLED;
    private volatile int screenTimeoutCustomSeconds =
            LyricUiSettings.DEFAULT_SCREEN_TIMEOUT_SECONDS;
    private volatile LyricUiConfig lyricUiConfig = LyricUiConfig.defaults();
    private volatile boolean perAppAlignmentEnabled;
    private final Map<String, Integer> playerAlignmentByPackage = new ConcurrentHashMap<>();
    private volatile LyricContentCleanupConfig lyricContentCleanupConfig =
            LyricContentCleanupConfig.defaults();
    private volatile String currentCleanupSnapshotTrackKey = "";
    private volatile String currentCleanupSnapshotRawLyric = "";
    private volatile String currentCleanupSnapshotDisplayLyric = "";
    private volatile String currentCleanupSnapshotTitle = "";
    private volatile String currentCleanupSnapshotArtist = "";
    private volatile long lyricUiStyleSettingsLoadedAtElapsedMs = -1L;
    private long lastAppliedZhiConfigRevision = -1L;
    private Boolean lastRefreshZhiEnabled;
    private Boolean lastRefreshZhiActive;
    private boolean bridgeDebugConfigAnnounced;
    private volatile int lyricModeRebindGeneration;
    private Runnable lyricModeRebindRunnable;
    private volatile int translationLayoutGeneration;
    private boolean secondaryLayoutRefreshPosted;
    private WordLyricModel secondaryLayoutModel;
    private int secondaryLayoutFocusIndex = Integer.MIN_VALUE;
    private boolean secondaryLayoutVocalReady;
    private int secondaryLayoutOverlapIndex = -1;
    private boolean secondaryLayoutOverlapVocalReady;
    private boolean secondaryLayoutPlaybackAdvancing;
    private boolean secondaryLayoutMotionEnabled;
    private int secondaryLayoutWaitingMask;
    private int secondaryLayoutTargetHint = -1;
    private int secondaryLayoutSecondaryMotionMode = -1;
    private volatile boolean secondaryLayoutPumpPending;
    private volatile long lastWaitingDotsAnimationPumpElapsedMs;
    private final Map<View, long[]> waitingDotsSmoothOwnedRecyclers = new WeakHashMap<>();
    private final Map<View, PendingNativeOverlapHandoff> nativeOverlapHandoffs = new WeakHashMap<>();
    private volatile long officialLyricDrawSuppressedUntilElapsedMs;
    private volatile long officialLyricHandoffStartedAtElapsedMs;
    private volatile int officialLyricHandoffReleaseRetryGeneration = -1;
    private volatile int officialLyricHandoffGeneration;
    private final LockscreenTrackLoadingPolicy lockscreenTrackLoadingPolicy =
            new LockscreenTrackLoadingPolicy();
    private final LyricTrackEntryTransition lockscreenEntryTransition =
            new LyricTrackEntryTransition();
    private final LyricTrackEntryTransition.DotSnapshot lockscreenLoadingOriginScratch =
            new LyricTrackEntryTransition.DotSnapshot();
    private final LyricTrackEntryTransition.DotSnapshot lockscreenTargetDotsScratch =
            new LyricTrackEntryTransition.DotSnapshot();
    private final LyricTrackEntryTransition.DotSnapshot lockscreenHandoffOriginScratch =
            new LyricTrackEntryTransition.DotSnapshot();
    private final LyricTrackEntryTransition.DotSnapshot lastRenderedSlotDotsDrawScratch =
            new LyricTrackEntryTransition.DotSnapshot();
    private final Object lastRenderedSlotDotsLock = new Object();
    private final LyricTrackEntryTransition.DotSnapshot lastRenderedSlotDotsSnapshot =
            new LyricTrackEntryTransition.DotSnapshot();
    private WeakReference<WordLyricModel> lastRenderedSlotDotsModelRef =
            new WeakReference<>(null);
    private long lastRenderedSlotDotsAtElapsedMs = -1L;
    private final Object pendingTrackSwitchDotOriginLock = new Object();
    private final LyricTrackEntryTransition.DotSnapshot pendingTrackSwitchDotOrigin =
            new LyricTrackEntryTransition.DotSnapshot();
    private long pendingTrackSwitchDotOriginAtElapsedMs = -1L;
    private long lockscreenMorphTargetMissingSinceMs = -1L;
    private boolean lockscreenMorphHasCachedTarget;
    private final LyricTrackEntryTransition.DotSnapshot lockscreenMorphLastTarget =
            new LyricTrackEntryTransition.DotSnapshot();
    private boolean lockscreenMorphHasLastDrawnSample;
    private final LyricTrackEntryTransition.DotsSample lockscreenMorphLastDrawnSample =
            new LyricTrackEntryTransition.DotsSample();
    private boolean wasLockscreenDotsMorphing;
    private int lastSuppressedDotsRowIndex = -1;
    private int lockscreenEntryDotsHiddenRetryCount;
    private Runnable lockscreenEntryDotsHiddenRetryRunnable;
    private final WeakHashMap<View, WordLyricModel> lastTrackChangeEntryArmedModels =
            new WeakHashMap<>();
    private final WeakHashMap<View, Integer> scheduledSettledBlurFallbackGen =
            new WeakHashMap<>();
    private final LyricTrackEntryTransition.DotsSample lockscreenEntryDotsSampleScratch =
            new LyricTrackEntryTransition.DotsSample();
    private final float[] lockscreenTargetDotOpacitiesScratch =
            new float[LyricWaitingDotsPolicy.DOT_COUNT];
    private final Map<View, LockscreenEntryDotsDrawable> lockscreenEntryDotsOverlays =
            new WeakHashMap<>();
    private volatile LockscreenLyricCard lockscreenLyricCard;
    private volatile WordLyricModel pendingEntryDotsHandoffModel;
    private volatile boolean lockscreenEntryDotsTickPosted;
    private volatile Runnable lockscreenTrackLoadingTimeoutRunnable;
    private volatile Runnable lockscreenEntryDotsFallbackRunnable;
    private final Runnable lockscreenEntryDotsTickRunnable = this::tickLockscreenEntryDotsOverlays;
    private volatile int lyricRecyclerForceAlignGeneration;
    private volatile long lastTransientLyricSurfaceMissLogAt;
    private volatile boolean lyricModelReplacementInProgress;
    private volatile boolean systemUiLyricParseFailedForCurrentPayload;
    private final Object brightLyricGeometryCommitLock = new Object();
    private volatile WordLyricModel pendingBrightLyricGeometryModel;
    private String pendingBrightLyricGeometryPackage = "";
    private volatile int brightLyricGeometryCommitGeneration;
    private volatile boolean pendingCustomLyricTakeoverFade;
    private volatile boolean lyricUiSettingsReceiverRegistered;
    private BroadcastReceiver lyricUiSettingsReceiver;
    private volatile boolean universalBindingsReceiverRegistered;
    private BroadcastReceiver universalBindingsReceiver;
    private volatile long lyricTrackRowRebindEligibleUntilElapsedMs;
    private volatile long lyricRecyclerFadeInUntilElapsedMs;
    private volatile int lyricRecyclerFadeGeneration;
    private final Object suppressedLyricsRecyclerAlphasLock = new Object();
    private final WeakHashMap<View, Float> suppressedLyricsRecyclerAlphas =
            new WeakHashMap<>();
    private volatile long lastSystemUiLyricModeLogAt;
    private volatile long lastSystemUiLyricModeStateLogAt;
    private volatile long lastScreenTimeoutLogAt;
    private volatile long lastVisibleOfficialLyricTextViewAt;
    private volatile boolean screenTimeoutUserActivityPulsePosted;
    private volatile boolean screenTimeoutUserPresentRecheckPosted;
    private volatile boolean screenTimeoutUserActivityFailureLogged;
    private volatile boolean screenTimeoutPausedByScreenOff;
    private volatile boolean screenTimeoutPausedByUserPresent;
    private volatile long screenTimeoutLyricEvidenceGraceUntilElapsedMs;
    private volatile long screenTimeoutKeepAwakeUntilElapsedMs;
    private volatile boolean aodLowFrameRateLyricMode;
    private BroadcastReceiver screenTimeoutReceiver;
    private volatile boolean screenTurnedOffForLockState;
    private PowerManager.WakeLock screenTimeoutWakeLock;
    private PowerManager screenTimeoutPowerManager;
    private KeyguardManager screenTimeoutKeyguardManager;
    private volatile boolean screenTimeoutKeyguardLockedCached;
    private volatile long screenTimeoutKeyguardCacheUntilElapsedMs;
    private volatile int lastLyricsRecyclerIndex = -1;
    private volatile boolean adaptiveLineTimedRecyclerFollowActive;
    private volatile int lastAdaptiveLineTimedRecyclerAlignedIndex = -1;
    private volatile int adaptiveLineTimedLagCandidateIndex = -1;
    private volatile long adaptiveLineTimedLagObservedAtElapsedMs = -1L;
    private volatile int lyricRecyclerSettleOfficialIndex = -1;
    private volatile long lyricRecyclerSettleUntilElapsedMs;
    private volatile long lyricTrackPositionResetGuardStartedAtElapsedMs = -1L;
    private volatile long lastOfficialLyricIndexObservedAtElapsedMs = -1L;
    private volatile long officialRowScaleAnimationSuppressUntilElapsedMs;
    private volatile boolean lyricsRecyclerHookInstallAttempted;
    private volatile boolean pluginClassLoaderConstructorHookInstalled;
    private final Object pluginHookGenerationLock = new Object();
    private WeakReference<ClassLoader> activePluginClassLoader = new WeakReference<>(null);
    private final ArrayList<XposedInterface.HookHandle> activePluginHookHandles =
            new ArrayList<>();
    private volatile boolean lyricsRecyclerSetCurrentUnavailable;
    private volatile boolean recyclerAdapterNotifyHookInstalled;
    private volatile boolean recyclerAdapterNotifyGuardUnavailableLogged;
    private final Object lyricsRecyclerViewsLock = new Object();
    private final ArrayList<WeakReference<View>> lyricsRecyclerViews = new ArrayList<>();
    private final WeakHashMap<View, LyricWakeSurfaceObserver> lyricWakeSurfaceObservers =
            new WeakHashMap<>();
    private final Object lyricSurfaceRenderEpochsLock = new Object();
    private final WeakHashMap<View, Integer> lyricSurfaceRenderEpochs = new WeakHashMap<>();
    private final WeakHashMap<View, LyricSurfaceReadinessState> lyricSurfaceReadinessStates =
            new WeakHashMap<>();
    private final WeakHashMap<View, Integer> lyricSurfacePendingDrawGenerations =
            new WeakHashMap<>();
    private final WeakHashMap<View, Integer> lyricSurfaceVisibleSessionGenerations =
            new WeakHashMap<>();
    private final Object lyricsRecyclerAdaptersLock = new Object();
    private final ArrayList<WeakReference<Object>> lyricsRecyclerAdapters = new ArrayList<>();
    private WeakReference<View> lastPrimedLyricsRecyclerView = new WeakReference<>(null);
    private int lastPrimedLyricsRecyclerIndex = -1;
    private final Object activeLyricTextViewsLock = new Object();
    private final ArrayList<WeakReference<TextView>> activeLyricTextViews = new ArrayList<>();
    private final ArrayList<TextView> activeLyricRefreshCandidates = new ArrayList<>(8);
    private final WeakHashMap<TextView, NormalizedTextSnapshot> normalizedLyricTextCache =
            new WeakHashMap<>();
    private final WeakHashMap<TextView, CachedDrawFrame> recentOfficialDrawFrames =
            new WeakHashMap<>();
    private final Object lyricTextBindEpochsLock = new Object();
    private final WeakHashMap<TextView, Integer> lyricTextBindEpochs = new WeakHashMap<>();
    private final WeakHashMap<TextView, Integer> lyricTextBindRetryPostedEpochs =
            new WeakHashMap<>();
    private final WeakHashMap<TextView, Integer> lyricTextBindRetryCounts =
            new WeakHashMap<>();
    private final WeakHashMap<TextView, BoundLyricFrameStamp> boundLyricFrameStamps =
            new WeakHashMap<>();
    private int nextLyricTextBindEpoch;
    private WeakReference<TextView> activeRendererTextView = new WeakReference<>(null);
    private final Object activeRendererTargetsLock = new Object();
    private final WeakHashMap<View, WeakReference<TextView>> activeRendererTargetsByRecycler =
            new WeakHashMap<>();
    private WordLine activeRendererWordLine;
    private final Object lyricRootViewsLock = new Object();
    private final ArrayList<WeakReference<View>> lyricRootViews = new ArrayList<>();
    private final Object translationActionViewsLock = new Object();
    private final WeakHashMap<View, Boolean> translationActionViews = new WeakHashMap<>();
    private final WeakHashMap<View, NativeTranslationActionDefaults> nativeTranslationActionDefaults =
            new WeakHashMap<>();
    private final WeakHashMap<ImageView, String> translationActionPresentationStates =
            new WeakHashMap<>();
    private final WeakHashMap<ImageView, Boolean> translationActionPresentationInFlight =
            new WeakHashMap<>();
    private volatile boolean translationActionTrackingActive;
    private final WeakHashMap<Bitmap, Boolean> translationBitmapMatchCache = new WeakHashMap<>();
    private final WeakHashMap<Drawable, Boolean> translationDrawableMatchCache =
            new WeakHashMap<>();
    private final WeakHashMap<View, Long> translationRootLastScanAt = new WeakHashMap<>();
    private volatile boolean translationActionViewRecoveryPosted;
    private static final LyricsRecyclerFieldAccessor LYRICS_RECYCLER_FIELD_ACCESSOR =
            new LyricsRecyclerFieldAccessor();
    private volatile byte[] translationIconAlphaFingerprint;
    private volatile String activeLyricLine = "";
    private volatile long activeLyricLineTimeMs = -1L;
    private volatile boolean activeLyricUpdatePosted;

    private volatile boolean lyricSurfaceReactivationPending;
    private volatile int lyricSurfaceReactivationGeneration;
    private final Object lyricSurfaceReactivationCallbacksLock = new Object();
    private final ArrayList<Runnable> lyricSurfaceReactivationCallbacks =
            new ArrayList<>(LYRIC_VISIBILITY_RECOVERY_DELAYS_MS.length);
    private volatile long lyricSurfaceProvisionalDrawUntilElapsedMs;
    private WeakReference<View> lyricSurfaceProvisionalRecyclerView = new WeakReference<>(null);
    private View activeLyricRefreshAnchor;
    private volatile long lastRecyclerAdapterNotifyGuardLogAt;
    private final ThreadLocal<Boolean> suppressLyricsRecyclerHook = new ThreadLocal<>();
    private final OfficialLyricTextRenderer officialLyricTextRenderer =
            new OfficialLyricTextRenderer(createSystemUiRendererHost());
    private final OfficialLyricFrameResolver officialLyricFrameResolver =
            new OfficialLyricFrameResolver();
    private final OfficialLyricFrameResolver.Selection officialFrameSelection =
            new OfficialLyricFrameResolver.Selection();
    private final OfficialLyricFrameResolver.Selection lyricTextMatchSelection =
            new OfficialLyricFrameResolver.Selection();
    private final BridgePerformanceSampler performanceSampler = new BridgePerformanceSampler();
    private final NativeLyricModelAssembler nativeLyricModelAssembler =
            new NativeLyricModelAssembler(new LyricParseTraceSink() {
                @Override
                public boolean traceEnabled() {
                    return isLyricParseTraceEnabled();
                }

                @Override
                public void trace(String message) {
                    traceLyricParse(message);
                }

                @Override
                public void onCoreParseFailure(boolean primarySource, Throwable failure) {
                    if (primarySource) {
                        systemUiLyricParseFailedForCurrentPayload = true;
                    }
                    error(primarySource
                            ? "Lyrics Core parsing failed; using official SystemUI lyric renderer"
                            : "Lyrics Core parsing failed for supplemental lyric; ignoring supplemental translations",
                            failure);
                }
            });
    private final OfficialLyricDrawCoordinator officialLyricDrawCoordinator =
            new OfficialLyricDrawCoordinator(new OfficialLyricDrawCoordinator.Host() {
                @Override
                public boolean shouldInspectLyricTextViewHooks() {
                    return LockscreenLyricsModule.this.shouldInspectLyricTextViewHooks();
                }

                @Override
                public boolean lyricSurfaceReactivationPending() {
                    return lyricSurfaceReactivationPending;
                }

                @Override
                public long lyricRecyclerFadeInUntilElapsedMs() {
                    return lyricRecyclerFadeInUntilElapsedMs;
                }

                @Override
                public WordLyricModel currentWordLyricModel() {
                    return currentWordLyricModel;
                }

                @Override
                public WordLyricModel pendingBrightLyricGeometryModel() {
                    return pendingBrightLyricGeometryModel;
                }

                @Override
                public boolean lyricModelReplacementInProgress() {
                    return lyricModelReplacementInProgress;
                }

                @Override
                public boolean isAodLowFrameRateLyricMode() {
                    return LockscreenLyricsModule.this.isAodLowFrameRateLyricMode();
                }

                @Override
                public boolean isLyricRecyclerSettleWindowActive() {
                    return LockscreenLyricsModule.this.isLyricRecyclerSettleWindowActive();
                }

                @Override
                public boolean shouldSuppressOfficialLyricForTrackHandoff() {
                    return LockscreenLyricsModule.this.shouldSuppressOfficialLyricForTrackHandoff();
                }

                @Override
                public boolean shouldSuppressHiddenOrOwnedLyricsRecycler() {
                    return ZhiBridgeRuntime.enabled()
                            && ((ZhiBridgeRuntime.active()
                                    && !systemUiLyricParseFailedForCurrentPayload)
                            || hasPendingCustomLyricOwnership());
                }

                @Override
                public boolean hasActivePayloadAwaitingModel() {
                    return ZhiBridgeRuntime.enabled()
                            && ZhiBridgeRuntime.hasCurrentPayload()
                            && !systemUiLyricParseFailedForCurrentPayload;
                }

                @Override
                public View findContainingLyricsRecyclerView(TextView textView) {
                    return LockscreenLyricsModule.this.findContainingLyricsRecyclerView(textView);
                }

                @Override
                public boolean activateSystemUiLyricModeFromPendingDraw(
                        TextView textView, View lyricsRecycler, String reason) {
                    return LockscreenLyricsModule.this.activateSystemUiLyricModeFromPendingDraw(
                            textView, lyricsRecycler, reason);
                }

                @Override
                public void officialRendererFallback(
                        String reason, TextView textView, WordLyricModel model, String details) {
                    maybeLogOfficialRendererFallback(reason, textView, model, details);
                }

                @Override
                public void noteVisibleLockscreenLyricTextView(
                        TextView textView, View lyricsRecycler, long elapsedRealtime) {
                    LockscreenLyricsModule.this.noteVisibleLockscreenLyricTextView(
                            textView, lyricsRecycler, elapsedRealtime);
                }

                @Override
                public void refreshLyricUiStyleSettingsIfNeeded() {
                    LockscreenLyricsModule.this.refreshLyricUiStyleSettingsIfNeeded();
                }

                @Override
                public void setRendererAodLowFrameRateMode(boolean enabled) {
                    officialLyricTextRenderer.setAodLowFrameRateMode(enabled);
                }

                @Override
                public void setRendererForceOfficialSlotHeight(boolean force) {
                    officialLyricTextRenderer.setForceOfficialSlotHeight(force);
                }

                @Override
                public void drawWithOfficialRenderer(Canvas canvas, TextView textView, DrawFrame frame) {
                    long rendererStartedAt = performanceSampler.begin();
                    try {
                        sampleLockscreenColorCrossfadeIfRunning();
                        syncEffectiveAlignmentIfNeeded();
                        if (frame != null && pendingEntryDotsHandoffModel == frame.model) {
                            scheduleLockscreenEntryDotsTick();
                        }
                        WordLine suppressedLine = frame == null
                                ? null
                                : resolveSuppressedLockscreenWaitingDotsLine(frame.model);
                        officialLyricTextRenderer.setSuppressedWaitingDotsLine(suppressedLine);
                        applyAuxiliarySelection(false);
                        officialLyricTextRenderer.setPlaybackAdvancing(isSecondaryPlaybackAdvancing());
                        officialLyricTextRenderer.draw(canvas, textView, frame);
                        if (frame != null
                                && frame.line != null
                                && frame.line.isWaitingDots
                                && frame.line != suppressedLine
                                && !isAodLowFrameRateLyricMode()) {
                            View dotRecycler = findContainingLyricsRecyclerView(textView);
                            View dotItem = OfficialLyricViewportSupport.findLyricsRecyclerItemView(textView);
                            if (dotRecycler != null
                                    && dotItem != null
                                    && resolveLockscreenRowWaitingDotsGeometry(
                                            dotRecycler,
                                            dotItem,
                                            frame.line,
                                            frame.position,
                                            true,
                                            true,
                                            lastRenderedSlotDotsDrawScratch)) {
                                synchronized (lastRenderedSlotDotsLock) {
                                    copyDotSnapshot(
                                            lastRenderedSlotDotsDrawScratch,
                                            lastRenderedSlotDotsSnapshot);
                                    lastRenderedSlotDotsModelRef = new WeakReference<>(frame.model);
                                    lastRenderedSlotDotsAtElapsedMs = SystemClock.elapsedRealtime();
                                }
                            }
                        }
                    } finally {
                        officialLyricTextRenderer.setSuppressedWaitingDotsLine(null);
                        performanceSampler.end(
                                BridgePerformanceSampler.Metric.RENDERER_DRAW,
                                rendererStartedAt);
                    }
                }

                @Override
                public DrawFrame findOfficialLyricDrawFrame(TextView textView) {
                    return LockscreenLyricsModule.this.findOfficialLyricDrawFrame(textView);
                }

                @Override
                public DrawFrame findRecentOfficialDrawFrame(TextView textView) {
                    return LockscreenLyricsModule.this.findRecentOfficialDrawFrame(textView);
                }

                @Override
                public void rememberRecentOfficialDrawFrame(TextView textView, DrawFrame frame) {
                    LockscreenLyricsModule.this.rememberRecentOfficialDrawFrame(textView, frame);
                }

                @Override
                public void forgetRecentOfficialDrawFrame(TextView textView) {
                    recentOfficialDrawFrames.remove(textView);
                }

                @Override
                public void markBoundLyricFrameReady(TextView textView, DrawFrame frame) {
                    LockscreenLyricsModule.this.markBoundLyricFrameReady(textView, frame);
                }

                @Override
                public void scheduleBoundLyricFrameRetry(TextView textView, WordLyricModel model) {
                    LockscreenLyricsModule.this.scheduleBoundLyricFrameRetry(textView, model);
                }

                @Override
                public String normalizedTextOf(TextView textView) {
                    return LockscreenLyricsModule.this.normalizedTextOf(textView);
                }

                @Override
                public void followAdaptiveNativeLineTimedRecycler(
                        WordLyricModel model, WordLine line, TextView textView) {
                    LockscreenLyricsModule.this.followAdaptiveNativeLineTimedRecycler(
                            model, line, textView);
                }

                @Override
                public void logTextViewDraw(DrawFrame frame, TextView textView) {
                    maybeLogTextViewDraw(frame, textView);
                }

                @Override
                public void finishOfficialLyricTrackHandoffAfterStableCustomFrame(TextView textView) {
                    LockscreenLyricsModule.this
                            .finishOfficialLyricTrackHandoffAfterStableCustomFrame(textView);
                }

                @Override
                public void fadeInLateCustomLyricTakeover(TextView textView) {
                    LockscreenLyricsModule.this.fadeInLateCustomLyricTakeover(textView);
                }

                @Override
                public void onCustomDrawError(TextView textView, WordLyricModel model, Throwable failure) {
                    error("Failed to custom-draw official lyric TextView"
                            + " | alignment=" + lyricUiConfig.alignment
                            + ", view=" + describeViewForLog(textView), failure);
                }
            });
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final LyricCleanupRefreshDispatcher lyricCleanupRefreshDispatcher =
            new LyricCleanupRefreshDispatcher(task -> mainHandler.post(task));
    private final Object systemUiPlaybackControllerLock = new Object();
    private PlaybackControllerBinding systemUiPlaybackControllerBinding;
    private volatile MediaController backgroundFallbackController;
    private volatile boolean backgroundFallbackPlaying;
    private MediaController.Callback backgroundFallbackCallback;
    private MediaSessionManager.OnActiveSessionsChangedListener backgroundSessionsListener;
    private final LyricBackgroundHost backgroundHost = new LyricBackgroundHost(new LyricBackgroundHost.Runtime() {
        public boolean active() {
            return runtimeAppearanceSettings.appleBackground && controller() != null;
        }
        public boolean mediaPlaying() {
            synchronized (systemUiPlaybackControllerLock) {
                if (systemUiPlaybackControllerBinding != null) {
                    return lastPlaybackIsPlaying;
                }
            }
            return backgroundFallbackPlaying;
        }

        public MediaController controller() {
            synchronized (systemUiPlaybackControllerLock) {
                if (systemUiPlaybackControllerBinding != null) {
                    return systemUiPlaybackControllerBinding.controller;
                }
            }
            return backgroundFallbackController;
        }

        @Override
        public boolean bridgeEnabled() {
            return runtimeAppearanceSettings.anyBackgroundEnabled();
        }

        @Override
        public boolean packageActive(String packageName) {
            return runtimeAppearanceSettings.anyBackgroundEnabled();
        }

        @Override
        public Context context() {
            return LockscreenLyricsModule.this.currentApplicationContext();
        }

        @Override
        public boolean appleForegroundCoverNeeded(String packageName) {
            return LockscreenLyricsModule.this.needsAppleForegroundCover(packageName);
        }

        @Override
        public void onAppleBackdropLuminanceChanged(
                boolean active,
                float lyricsLuminance,
                float cardLuminance) {
            LockscreenLyricsModule.this.onAppleBackdropLuminanceChanged(
                    active, lyricsLuminance, cardLuminance);
        }
    });
    private final LyricColorCrossfadeController lockscreenColorCrossfade =
            new LyricColorCrossfadeController();
    private volatile boolean appleBackdropContrastActive;
    private volatile float appleBackdropLyricsLuminance = -1f;
    private volatile float appleBackdropCardLuminance = -1f;
    private Boolean appleBackdropLyricsLight;
    private boolean lockscreenColorCrossfadeFramePosted;
    private final Runnable lockscreenColorCrossfadeFrameRunnable =
            this::stepLockscreenColorCrossfadeFrame;

    private void onAppleBackdropLuminanceChanged(
            boolean active,
            float lyricsLuminance,
            float cardLuminance) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post(() -> onAppleBackdropLuminanceChanged(
                    active, lyricsLuminance, cardLuminance));
            return;
        }
        appleBackdropContrastActive = active;
        appleBackdropLyricsLuminance = active ? lyricsLuminance : -1f;
        appleBackdropCardLuminance = active ? cardLuminance : -1f;
        refreshLockscreenBackdropContrast(true);
    }

    private void refreshLockscreenBackdropContrast(boolean animate) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post(() -> refreshLockscreenBackdropContrast(animate));
            return;
        }
        boolean aod = isAodLowFrameRateLyricMode();
        LyricAppearanceSettings appearance = runtimeAppearanceSettings;
        boolean adaptiveEnabled = appearance.appleBackground && appearance.adaptiveTextColor;
        boolean active = appleBackdropContrastActive && adaptiveEnabled;
        backgroundHost.cardContrastSynchronizer().sync(
                active,
                active ? appleBackdropCardLuminance : -1f,
                aod);

        boolean lyricContrastActive = active && ZhiBridgeRuntime.enabled();
        boolean nextLyricsLight = LockscreenAppleContrastPolicy.resolveLyricsLightBackdrop(
                lyricContrastActive,
                aod,
                lyricContrastActive ? appleBackdropLyricsLuminance : -1f,
                appleBackdropLyricsLight);
        if (!lyricContrastActive || aod) {
            appleBackdropLyricsLight = null;
        } else {
            appleBackdropLyricsLight = nextLyricsLight;
        }
        notificationCapsuleController.onAdaptiveBackdropLightChanged(appleBackdropLyricsLight);

        LockscreenAppleContrastPolicy.ResolvedLyricColors resolved =
                LockscreenAppleContrastPolicy.resolveLockscreenLyricColors(
                        lyricUiConfig,
                        nextLyricsLight,
                        lyricContrastActive ? appleBackdropLyricsLuminance : -1f);
        long nowMs = SystemClock.uptimeMillis();
        boolean animatorsEnabled;
        try {
            animatorsEnabled = android.animation.ValueAnimator.areAnimatorsEnabled();
        } catch (Throwable ignored) {
            animatorsEnabled = false;
        }
        boolean shouldAnimate = animate
                && !aod
                && animatorsEnabled
                && lockscreenColorCrossfade.isInitialized();

        if (!lockscreenColorCrossfade.isInitialized() && !lyricContrastActive && !nextLyricsLight) {
            if (officialLyricTextRenderer.clearDynamicColorStyle()) {
                invalidateLockscreenLyricColorTargets();
            }
            return;
        }

        boolean changed = lockscreenColorCrossfade.setTarget(
                resolved.primaryArgb,
                resolved.baseArgb,
                resolved.glowArgb,
                resolved.glowScale,
                nowMs,
                shouldAnimate);
        if (changed || lockscreenColorCrossfade.isAnimating(nowMs) || !nextLyricsLight) {
            applyLockscreenCrossfadedLyricColors(nowMs, nextLyricsLight, true);
        }
    }

    private void sampleLockscreenColorCrossfadeIfRunning() {
        long nowMs = SystemClock.uptimeMillis();
        if (!lockscreenColorCrossfade.isAnimating(nowMs)) {
            return;
        }
        applyLockscreenCrossfadedLyricColors(
                nowMs,
                Boolean.TRUE.equals(appleBackdropLyricsLight),
                true);
    }

    private void applyLockscreenCrossfadedLyricColors(
            long nowMs,
            boolean targetLight,
            boolean scheduleNext) {
        lockscreenColorCrossfade.sample(nowMs);
        boolean animating = lockscreenColorCrossfade.isAnimating(nowMs);
        boolean changed;
        if (!animating && !targetLight) {
            changed = officialLyricTextRenderer.clearDynamicColorStyle();
        } else {
            changed = officialLyricTextRenderer.setDynamicColorStyle(
                    lockscreenColorCrossfade.currentPrimaryArgb(),
                    lockscreenColorCrossfade.currentBaseArgb(),
                    lockscreenColorCrossfade.currentGlowArgb(),
                    lockscreenColorCrossfade.currentGlowScale());
        }
        if (changed || animating) {
            invalidateLockscreenLyricColorTargets();
        }
        if (animating && scheduleNext) {
            scheduleLockscreenColorCrossfadeFrame();
        }
    }

    private void scheduleLockscreenColorCrossfadeFrame() {
        if (lockscreenColorCrossfadeFramePosted) {
            return;
        }
        lockscreenColorCrossfadeFramePosted = true;
        View anchor = null;
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler != null && recycler.isAttachedToWindow()) {
                anchor = recycler;
                break;
            }
        }
        if (anchor != null) {
            anchor.postOnAnimation(lockscreenColorCrossfadeFrameRunnable);
        } else {
            mainHandler.postDelayed(lockscreenColorCrossfadeFrameRunnable, 16L);
        }
    }

    private void stepLockscreenColorCrossfadeFrame() {
        lockscreenColorCrossfadeFramePosted = false;
        LyricAppearanceSettings appearance = runtimeAppearanceSettings;
        if (!ZhiBridgeRuntime.enabled()
                || !appearance.appleBackground
                || !appearance.adaptiveTextColor
                || isAodLowFrameRateLyricMode()) {
            if (officialLyricTextRenderer.clearDynamicColorStyle()) {
                invalidateLockscreenLyricColorTargets();
            }
            return;
        }
        long nowMs = SystemClock.uptimeMillis();
        applyLockscreenCrossfadedLyricColors(
                nowMs,
                Boolean.TRUE.equals(appleBackdropLyricsLight),
                true);
    }

    private void invalidateLockscreenLyricColorTargets() {
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler != null && recycler.isAttachedToWindow()) {
                invalidateLyricsRecyclerDescendants(recycler);
            }
        }
        for (TextView tv : snapshotActiveTextViews()) {
            if (tv != null && tv.isAttachedToWindow()) {
                tv.invalidate();
            }
        }
    }

    private void resetLockscreenBackdropContrast() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post(this::resetLockscreenBackdropContrast);
            return;
        }
        mainHandler.removeCallbacks(lockscreenColorCrossfadeFrameRunnable);
        lockscreenColorCrossfadeFramePosted = false;
        appleBackdropContrastActive = false;
        appleBackdropLyricsLuminance = -1f;
        appleBackdropCardLuminance = -1f;
        appleBackdropLyricsLight = null;
        notificationCapsuleController.onAdaptiveBackdropLightChanged(null);
        lockscreenColorCrossfade.reset();
        backgroundHost.cardContrastSynchronizer().reset();
        if (officialLyricTextRenderer.clearDynamicColorStyle()) {
            invalidateLockscreenLyricColorTargets();
        }
    }
    private long nextSystemUiPlaybackControllerEpoch;
    private final Map<View, NativeLyricContentDefaults> nativeLyricContentDefaults = new WeakHashMap<>();
    private volatile LyricAppearanceSettings runtimeAppearanceSettings = LyricAppearanceSettings.inactive();
    private volatile long lastPlaybackControllerDiscoveryElapsedMs = -1L;
    private volatile String lastPlaybackControllerDiscoveryPackage = "";
    private WeakReference<Object> oplusMediaDataManager = new WeakReference<>(null);
    private volatile Method oplusPlaybackStateRefreshMethod;
    private static final Object[] EMPTY_HOOK_ARGS = new Object[0];
    private final DynamicArtworkRuntime dynamicArtworkRuntime = new DynamicArtworkRuntime(
            (target, id, after) -> {
                final boolean noArgs = target.getParameterCount() == 0;
                XposedInterface.HookHandle handle = hook(target)
                        .setId(id)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object receiver = chain.getThisObject();
                            if (!after.accepts(receiver)) {
                                return chain.proceed();
                            }
                            Object[] arguments = noArgs ? EMPTY_HOOK_ARGS : chain.getArgs().toArray();
                            try { after.before(receiver, arguments); }
                            catch (Throwable ignored) { ArtworkTrace.observerFailure(id, ignored); }
                            Object result = chain.proceed();
                            try {
                                after.observe(receiver, arguments, result);
                            } catch (Throwable ignored) {
                                ArtworkTrace.observerFailure(id, ignored);
                            }
                            return result;
                        });
                if (handle == null) throw new IllegalStateException("artwork_hook_unavailable");
                return handle::unhook;
            },
            mainHandler,
            LockscreenLyricsModule::currentApplicationContext,
            LyricUiSettings.CHANGE_SETTINGS_PERMISSION,
            new DynamicArtworkRuntime.BackgroundCoordinator() {
                @Override
                public int backgroundChoice() {
                    return backgroundHost.backgroundChoice();
                }

                @Override
                public boolean isAppleBackdropActiveFor(String packageName) {
                    return backgroundHost.isAppleBackdropActiveFor(packageName);
                }

                @Override
                public boolean isSystemShapedActiveFor(String packageName) {
                    return backgroundHost.isSystemShapedActiveFor(packageName);
                }

                @Override
                public void onArtworkStateChanged() {
                    backgroundHost.stateChanged();
                }
            });

    private boolean needsAppleForegroundCover(String packageName) {
        return dynamicArtworkRuntime != null && dynamicArtworkRuntime.needsAppleForegroundCover(packageName);
    }
    private final SystemUiRuntimeBootstrap systemUiRuntimeBootstrap =
            new SystemUiRuntimeBootstrap(
                    new SystemUiRuntimeBootstrap.Host() {
                        @Override
                        public void installAodMediaSupportHooks(ClassLoader classLoader) {
                            LockscreenLyricsModule.this.installAodMediaSupportHooks(classLoader);
                        }

                        @Override
                        public SystemUiDexKitAdapter.Targets resolveSystemUiTargets(
                                ClassLoader classLoader) {
                            return LockscreenLyricsModule.this.resolveSystemUiTargets(classLoader);
                        }

                        @Override
                        public void installOplusMediaPolicyBypassHooks(
                                SystemUiDexKitAdapter.Targets targets) {
                            LockscreenLyricsModule.this.installOplusMediaPolicyBypassHooks(targets);
                        }

                        @Override
                        public void installSystemUiWordLyricHooks(
                                ClassLoader classLoader,
                                SystemUiDexKitAdapter.Targets targets) {
                            LockscreenLyricsModule.this.installSystemUiWordLyricHooks(
                                    classLoader,
                                    targets);
                        }

                        @Override
                        public void installSystemUiTranslationToggleActionHook(
                                SystemUiDexKitAdapter.Targets targets) {
                            LockscreenLyricsModule.this.installSystemUiTranslationToggleActionHook(
                                    targets);
                        }

                        @Override
                        public Context currentApplicationContext() {
                            return LockscreenLyricsModule.this.currentApplicationContext();
                        }

                        @Override
                        public void ensureLyricUiSettingsReceiver(Context context) {
                            LockscreenLyricsModule.this.ensureLyricUiSettingsReceiver(context);
                        }

                        @Override
                        public void loadLyricUiStyleSettings(Context context, boolean force) {
                            LockscreenLyricsModule.this.loadLyricUiStyleSettings(context, force);
                        }

                        @Override
                        public void post(Runnable runnable) {
                            mainHandler.post(runnable);
                        }

                        @Override
                        public void postDelayed(Runnable runnable, long delayMillis) {
                            mainHandler.postDelayed(runnable, delayMillis);
                        }

                        @Override
                        public void infoAlways(BridgeDebugArea area, String event, String message) {
                            LockscreenLyricsModule.this.infoAlways(area, event, message);
                        }
                    },
                    LYRIC_RENDER_PIPELINE_REVISION,
                    OFFICIAL_DRAW_FRAME_REUSE_ENABLED,
                    WordLyricRenderConstants.OFFICIAL_SLOT_ALIAS_REUSE_ENABLED);
    private OfficialLyricRendererHost createSystemUiRendererHost() {
        return new OfficialLyricRendererHost() {
            @Override
            public long sampleAnimationTimeMillis() {
                return lyricFrameScheduler == null
                        ? SystemClock.elapsedRealtime()
                        : lyricFrameScheduler.sampleTimeMillis();
            }

            @Override
            public long estimatePlaybackPositionMillis() {
                return LockscreenLyricsModule.this.estimatePlaybackPositionMillis();
            }

            @Override
            public boolean isScrubOrPostSeekActive() {
                return LockscreenLyricsModule.this.isLyricScrubOrCommitActive()
                        || LockscreenLyricsModule.this.isPostSeekPhaseLocking();
            }

            @Override
            public boolean isLyricScrubbingNow() {
                return LockscreenLyricsModule.this.isLyricScrubbingNow();
            }

            @Override
            public boolean isPostSeekPhaseLocking() {
                return LockscreenLyricsModule.this.isPostSeekPhaseLocking();
            }

            @Override
            public boolean isSecondaryPlaybackAdvancing(boolean fallbackPlaybackAdvancing) {
                return LockscreenLyricsModule.this.isSecondaryPlaybackAdvancing();
            }

            @Override
            public boolean isLyricScrubScaleNeutralized() {
                return LockscreenLyricsModule.this.isLyricScrubScaleNeutralized();
            }

            @Override
            public boolean moduleOwnsOfficialRowScale() {
                return LockscreenLyricsModule.this.moduleOwnsOfficialRowScale();
            }

            @Override
            public float sampleScrubTrackingBlurFactor(long nowMs) {
                return LockscreenLyricsModule.this.sampleScrubTrackingBlurFactor(nowMs);
            }

            @Override
            public boolean isScrubTrackingBlurAnimating(long nowMs) {
                return LockscreenLyricsModule.this.isScrubTrackingBlurAnimating(nowMs);
            }

            @Override
            public boolean hasEffectivelyVisibleLyricSurface(View excluding) {
                return LockscreenLyricsModule.this.hasEffectivelyVisibleLyricSurface(excluding);
            }

            @Override
            public void requestSecondaryLyricLayoutRefresh() {
                LockscreenLyricsModule.this.requestSecondaryLyricLayoutRefresh();
            }

            @Override
            public void requestAnimationFrame(View view) {
                requestLyricAnimationFrame(view);
            }

            @Override
            public int resolveScaleAlignment(TextView textView, int configuredAlignment) {
                return resolveOfficialLyricAlignment(textView);
            }

            @Override
            public boolean isViewEffectAllowed(View view) {
                return ZhiBridgeRuntime.enabled();
            }

            @Override
            public boolean isImmersiveLayoutAnimating(View view) {
                View recycler = view instanceof TextView
                        ? findContainingLyricsRecyclerView((TextView) view)
                        : view;
                return recycler != null
                        && immersiveControlsController.isLayoutAnimatingForRecycler(recycler);
            }

            @Override
            public int resolveCurtainBlurViewportHeightPx(View recycler) {
                return recycler != null
                        ? immersiveControlsController.resolveCurtainBlurViewportHeightPx(recycler)
                        : -1;
            }

            @Override
            public boolean isLayoutDiagnosticsEnabled() {
                return isLyricLayoutDiagnosticsEnabled();
            }

            @Override
            public boolean isVerboseDiagnosticsEnabled() {
                return isLyricVerboseDiagnosticsEnabled();
            }
        };
    }

    private final LyricAnimationFrameScheduler lyricFrameScheduler =
            new LyricAnimationFrameScheduler(() -> this.lyricUiConfig.maxRefreshRateHz);

    private static void requestLyricAnimationFrame(View view) {
        LockscreenLyricsModule module = zhiInstance;
        if (module != null) {
            module.lyricFrameScheduler.invalidate(view);
            return;
        }
        if (view instanceof LyricsViewportContainer) {
            ((LyricsViewportContainer) view).requestViewportAnimationFrame();
            return;
        }
        if (view instanceof TextView) {
            View container = findContainingLyricsRecyclerView((TextView) view);
            if (container instanceof LyricsViewportContainer) {
                ((LyricsViewportContainer) container).requestViewportAnimationFrame();
                return;
            }
        }
        if (view != null) {
            view.postInvalidateOnAnimation();
        }
    }

    private final Runnable activeLyricRefreshRunnable = () -> {
        activeLyricUpdatePosted = false;
        activeLyricRefreshAnchor = null;
        refreshActiveLyricTextView();
    };
    private final Runnable screenTimeoutUserActivityPulse = new Runnable() {
        @Override
        public void run() {
            screenTimeoutUserActivityPulsePosted = false;
            Context context = currentApplicationContext();
            if (!hasScreenTimeoutWakeLockBaseConditions(context)) {
                resetScreenTimeoutKeepAwakeWindow();
                releaseScreenTimeoutWakeLock("conditions changed");
                return;
            }
            if (!isScreenTimeoutKeepAwakeWindowActive()) {
                releaseScreenTimeoutWakeLock("custom timeout elapsed");
                maybeLogScreenTimeout("Stopped screen timeout keep-awake after custom timeout", true);
                return;
            }
            PowerManager powerManager = screenTimeoutPowerManager;
            if (powerManager != null) {
                renewScreenTimeoutWakeLockLease(powerManager);
                pulseScreenTimeoutUserActivity(powerManager, false);
            }
            scheduleScreenTimeoutUserActivityPulse();
        }
    };

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        zhiInstance = this;
        String processName = param.getProcessName();
        if (param.isSystemServer()) {
            logProcessName = "system_server";
            configureBridgeDiagnostics(BridgeDebugConfig.disabled());
            infoAlways(
                    BridgeDebugArea.BOOTSTRAP,
                    BridgeEvents.SYSTEMUI_BOOTSTRAP,
                    "Loaded in system_server, API "
                            + getApiVersion()
                            + " v"
                            + BuildConfig.VERSION_NAME
                            + "("
                            + BuildConfig.VERSION_CODE
                            + ") pid="
                            + android.os.Process.myPid()
                            + " uptimeMs="
                            + android.os.SystemClock.uptimeMillis());
            return;
        }
        logProcessName = nullToEmpty(processName);
        configureBridgeDiagnostics(BridgeDebugConfig.disabled());
        if (processName == null || !isSupportedProcess(processName)) {
            infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.SYSTEMUI_BOOTSTRAP, "Skip process " + processName);
            detach();
            return;
        }
        infoAlways(
                BridgeDebugArea.BOOTSTRAP,
                BridgeEvents.SYSTEMUI_BOOTSTRAP,
                "Loaded in "
                        + processName
                        + ", API "
                        + getApiVersion()
                        + " v"
                        + BuildConfig.VERSION_NAME
                        + "("
                        + BuildConfig.VERSION_CODE
                        + ") pid="
                        + android.os.Process.myPid()
                        + " uptimeMs="
                        + android.os.SystemClock.uptimeMillis());
    }

    @Override
    public void onSystemServerStarting(SystemServerStartingParam param) {
        try {Class<?> at=Class.forName("android.app.ActivityThread");Object thread=at.getMethod("currentActivityThread").invoke(null);Method get=at.getDeclaredMethod("getSystemContext");get.setAccessible(true);ZhiBridgeRuntime.attach((Context)get.invoke(thread));}catch(Throwable ignored){}
        installOplusHistoryWhitelistHook(param.getClassLoader());
        installOplusMediaBlacklistBypassHook(param.getClassLoader());
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        String packageName = param.getPackageName();
        if (SYSTEMUI_PACKAGE.equals(packageName)) {
            dynamicArtworkRuntime.initializeSystemUi(param.getClassLoader());
            tryInstallPluginClassLoaderConstructorHook(param.getClassLoader());
            systemUiRuntimeBootstrap.initialize(param.getClassLoader());
        }
    }

    public void refreshFromZhiRuntime(boolean enabled) {
        refreshFromZhiRuntimeInternal(enabled, true);
    }

    public void refreshLyricsFromZhiRuntime(boolean enabled) {
        refreshFromZhiRuntimeInternal(enabled, false);
    }

    private void refreshFromZhiRuntimeInternal(boolean enabled, boolean forceSettingsReload) {
        Context context=currentApplicationContext();
        long currentRev = ZhiBridgeRuntime.configRevision();
        boolean settingsChanged = forceSettingsReload
                || lyricUiStyleSettingsLoadedAtElapsedMs < 0L
                || currentRev != lastAppliedZhiConfigRevision;
        boolean enabledChanged = lastRefreshZhiEnabled == null
                || lastRefreshZhiEnabled.booleanValue() != enabled;
        boolean activeNow = enabled && ZhiBridgeRuntime.active();
        boolean activeChanged = lastRefreshZhiActive == null
                || lastRefreshZhiActive.booleanValue() != activeNow;
        lastRefreshZhiEnabled = enabled;
        lastRefreshZhiActive = activeNow;
        if(settingsChanged && context!=null) {
            lastAppliedZhiConfigRevision = currentRev;
            auxiliaryChoices.clear();
            translationButtonEnabledByPackage.clear();
            loadLyricUiStyleSettings(context,true);
            if (enabled) {
                reapplyCurrentTranslationButtonSetting();
            }
        }
        if (settingsChanged || enabledChanged || activeChanged) {
            if (!enabled) {
                mainHandler.post(() -> {
                    clearSystemUiPlaybackControllerBinding();
                    syncBackgroundFallbackController();
                });
            } else {
                syncBackgroundFallbackController();
            }
            backgroundHost.stateChanged();
        }
        if (settingsChanged || enabledChanged) {
            dynamicArtworkRuntime.onBackgroundModeChanged();
            immersiveControlsController.onSettingsChanged(runtimeAppearanceSettings, context);
            notificationCapsuleController.onSettingsChanged(runtimeAppearanceSettings, context);
            runOnMainThread(this::syncAllLyricsMarginsForImmersive);
        }
        if (activeNow || settingsChanged || enabledChanged) {
            activateImmersiveRecyclerIfAlreadyVisible();
        }
        if(!activeNow) {
            if (settingsChanged || enabledChanged || activeChanged
                    || currentWordLyricModel != null
                    || lockscreenTrackLoadingPolicy.isLoading()) {
                lockscreenTrackLoadingPolicy.reset();
                cancelLockscreenTrackLoadingCallbacksAndResetTransition();
                lyricRecyclerForceAlignGeneration++;
                systemUiLyricPublicationGate.invalidate();
                translationLayoutGeneration++;
                cancelLyricSurfaceReactivationCallbacks();
                cancelActiveLyricRefreshCallbacks(true);
                resetOfficialRowScaleState();
                currentWordLyricModel=null;
                clearCurrentLyricProvider();
                OfficialLyricMotionController.restoreAll();
                NativeLyricsAnchorPolicy.restoreAll();
                clearAppleLyricCascadeStates();
                OfficialLyricViewportSupport.clearTrackedViewGroupRenderEffects();
                restoreNativeLyricContentDefaults();
                restoreNativeTranslationActionDefaults();
                headerTranslationButtonController.removeAll();
                translationToggleActionBinder.restoreAll();
                latestTranslationMediaButtons.clear();
                lyricModelReplacementInProgress = false;
                systemUiLyricParseFailedForCurrentPayload = false;
                clearPendingTrackSwitchDotOrigin();
                lastTrackChangeEntryArmedModels.clear();
                officialLyricDrawSuppressedUntilElapsedMs = 0L;
                officialLyricHandoffStartedAtElapsedMs = 0L;
                officialLyricHandoffReleaseRetryGeneration = -1;
                pendingCustomLyricTakeoverFade = false;
                officialLyricHandoffGeneration++;
                restoreSuppressedLyricsRecyclerViews(false);
                restoreOriginalPkgActionsRules();
                releaseScreenTimeoutWakeLock("lyric takeover disabled");
                officialLyricTextRenderer.clearGlowCache();
                if (!runtimeAppearanceSettings.appleBackground || !runtimeAppearanceSettings.adaptiveTextColor) {
                    resetLockscreenBackdropContrast();
                } else {
                    refreshLockscreenBackdropContrast(false);
                }
                if (!enabled) rebindNativeLyricRows();
            }
        } else {
            adoptStandaloneLyricsRecyclerIfAttached();
            if ((ZhiBridgeRuntime.hasPendingLyricHandoff() && !ZhiBridgeRuntime.hasCurrentPayload())
                    || (currentWordLyricModel != null
                    && !ZhiBridgeRuntime.isCurrentPlayerPackage(currentLyricProviderPackage))) {
                clearPendingLyricRenderState();
            }
            if (useHeaderTopLeftTranslationButton(context)) {
                mainHandler.post(headerTranslationButtonController::refreshAll);
            }
            scheduleActiveLyricRefresh(ACTIVE_LYRIC_FRAME_DELAY_MS);
        }
        // Runtime source changes are published to live MediaController callbacks. Replaying
        // latestSystemUiLyricLoadContext here can be null on first enable or belong to an old song.
        if (settingsChanged || enabledChanged || activeChanged || activeNow) {
            invalidateRememberedLyricViews();
        }
    }

    private SystemUiDexKitAdapter.Targets resolveSystemUiTargets(ClassLoader classLoader) {
        SystemUiDexKitAdapter.Targets cached = systemUiDexKitTargets;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            cached = systemUiDexKitTargets;
            if (cached != null) {
                return cached;
            }
            try {
                cached = SystemUiDexKitAdapter.resolve(classLoader);
                systemUiDexKitTargets = cached;
                infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.SYSTEMUI_BOOTSTRAP, "Resolved SystemUI private hooks via DexKit (rusVariant=" + cached.rusVariant
                        + ", whitelistGetter=" + whitelistGetterLabel(cached) + ")");
                return cached;
            } catch (Throwable dexKitFailure) {
                error("Failed to resolve SystemUI private hooks via DexKit; trying legacy names",
                        dexKitFailure);
            }
            try {
                cached = SystemUiDexKitAdapter.resolveLegacy(classLoader);
                systemUiDexKitTargets = cached;
                infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.SYSTEMUI_BOOTSTRAP, "Resolved SystemUI private hooks via legacy-name fallback (rusVariant="
                        + cached.rusVariant + ", whitelistGetter=" + whitelistGetterLabel(cached)
                        + ")");
                return cached;
            } catch (Throwable fallbackFailure) {
                error("Failed to resolve SystemUI private hook targets", fallbackFailure);
                return null;
            }
        }
    }

    private static String whitelistGetterLabel(SystemUiDexKitAdapter.Targets targets) {
        if (targets.getRusWhiteList != null) {
            return "getRusWhiteList";
        }
        if (targets.mediaRusConfigWhiteListGetter != null) {
            return "MediaRusConfig.getWhiteList";
        }
        return "none";
    }

    private static boolean isSupportedProcess(String processName) {
        return LockscreenIntegrationPolicy.isSupportedSystemUiProcess(processName);
    }

    private static boolean isModuleManagedPlayerPackage(String packageName) {
        if (TextUtils.isEmpty(packageName)) {
            return false;
        }
        return ZhiBridgeRuntime.enabledFor(packageName) && PlayerSystemUiPolicy.isHistoryPackage(packageName);
    }

    private static boolean isSelectedHistoryPlayerPackage(String packageName) {
        if (TextUtils.isEmpty(packageName)) {
            return false;
        }
        return ZhiBridgeRuntime.isPlayerSelected(packageName) && PlayerSystemUiPolicy.isHistoryPackage(packageName);
    }

    private static String historyPlayerKind(boolean moduleManagedPackage) {
        return moduleManagedPackage ? "player" : "manifest";
    }

    private static String moduleManagedPlayerKind(String packageName) {
        return isModuleManagedPlayerPackage(packageName) ? "player" : "manifest";
    }

    @SuppressLint("PrivateApi") // LSPosed hook resolves the vendor SystemUI service by name.
    private void installOplusHistoryWhitelistHook(ClassLoader classLoader) {
        if (oplusHistoryWhitelistHookInstalled) {
            return;
        }
        synchronized (this) {
            if (oplusHistoryWhitelistHookInstalled) {
                return;
            }
            try {
                Class<?> serviceClass = classLoader.loadClass(
                        OPLUS_MEDIA_CONTROL_SERVICE_CLASS);
                Method whitelistMethod = serviceClass.getDeclaredMethod(
                        OPLUS_HISTORY_WHITELIST_METHOD,
                        String.class);
                whitelistMethod.setAccessible(true);
                hook(whitelistMethod)
                        .setId(HOOK_ID_OPLUS_HISTORY_WHITELIST)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(this::onOplusHistoryWhitelistLookup);
                oplusHistoryWhitelistHookInstalled = true;
                infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED, "Hooked OPlus media history integration");
            } catch (ClassNotFoundException | NoSuchMethodException e) {
                info(BridgeDebugArea.BOOTSTRAP, BridgeEvents.DETAIL, "OPlus media history whitelist hook is unavailable on this system");
            } catch (Throwable t) {
                error("Failed to hook OPlus media history whitelist", t);
            }
        }
    }

    private Object onOplusHistoryWhitelistLookup(
            XposedInterface.Chain chain) throws Throwable {
        if (!ZhiBridgeRuntime.systemMediaWhitelistEnabled()) {
            return chain.proceed();
        }
        Object originalResult = chain.proceed();
        boolean alreadyWhitelisted = Boolean.TRUE.equals(originalResult);
        if (alreadyWhitelisted) {
            return originalResult;
        }
        Object packageNameArg = chain.getArg(0);
        if (!(packageNameArg instanceof String)
                || TextUtils.isEmpty((String) packageNameArg)) {
            return originalResult;
        }

        String packageName = (String) packageNameArg;
        boolean moduleManagedPackage = isSelectedHistoryPlayerPackage(packageName);
        boolean manifestOptIn = !moduleManagedPackage
                && isOplusHistoryIntegrationDeclared(
                        chain.getThisObject(),
                        packageName);
        if (!LockscreenIntegrationPolicy.shouldEnableOplusHistoryIntegration(
                false,
                moduleManagedPackage,
                manifestOptIn)) {
            return originalResult;
        }
        if (loggedOplusHistoryIntegrationPackages.add(packageName)) {
            info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Accepted " + packageName + " into OPlus media history"
                    + (moduleManagedPackage
                    ? " via " + historyPlayerKind(true) + " integration"
                    : " via manifest opt-in"));
        }
        return true;
    }

    @SuppressLint("PrivateApi") // LSPosed hook resolves the OPlus media control service by name.
    private void installOplusMediaBlacklistBypassHook(ClassLoader classLoader) {
        if (oplusMediaBlacklistHookInstalled) {
            return;
        }
        synchronized (this) {
            if (oplusMediaBlacklistHookInstalled) {
                return;
            }
            try {
                Class<?> serviceClass = classLoader.loadClass(
                        OPLUS_MEDIA_CONTROL_SERVICE_CLASS);
                Method blacklistMethod = serviceClass.getDeclaredMethod(
                        OPLUS_MEDIA_BLACKLIST_METHOD,
                        String.class);
                blacklistMethod.setAccessible(true);
                hook(blacklistMethod)
                        .setId(HOOK_ID_OPLUS_MEDIA_BLACKLIST)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(this::onOplusMediaBlackListLookup);
                oplusMediaBlacklistHookInstalled = true;
                infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED, "Hooked OPlus media blacklist bypass");
            } catch (ClassNotFoundException | NoSuchMethodException e) {
                info(BridgeDebugArea.BOOTSTRAP, BridgeEvents.DETAIL, "OPlus media blacklist bypass hook is unavailable on this system");
            } catch (Throwable t) {
                error("Failed to hook OPlus media blacklist bypass", t);
            }
        }
    }

    private Object onOplusMediaBlackListLookup(
            XposedInterface.Chain chain) throws Throwable {
        if (!ZhiBridgeRuntime.systemMediaWhitelistEnabled()) {
            return chain.proceed();
        }
        Object originalResult = chain.proceed();
        boolean blacklisted = Boolean.TRUE.equals(originalResult);
        if (!blacklisted) {
            return originalResult;
        }
        Object packageNameArg = chain.getArg(0);
        if (!(packageNameArg instanceof String)
                || TextUtils.isEmpty((String) packageNameArg)) {
            return originalResult;
        }

        String packageName = (String) packageNameArg;
        boolean moduleManagedPackage = isSelectedHistoryPlayerPackage(packageName);
        boolean manifestOptIn = !moduleManagedPackage
                && isOplusHistoryIntegrationDeclared(
                        chain.getThisObject(),
                        packageName);
        if (!LockscreenIntegrationPolicy.shouldEnableOplusHistoryIntegration(
                false,
                moduleManagedPackage,
                manifestOptIn)) {
            return originalResult;
        }
        if (loggedOplusBlacklistBypassPackages.add(packageName)) {
            info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Bypassed OPlus media blacklist for " + packageName
                    + (moduleManagedPackage
                    ? " via " + historyPlayerKind(true) + " integration"
                    : " via manifest opt-in"));
        }
        return false;
    }

    private boolean isOplusHistoryIntegrationDeclared(
            Object service,
            String packageName) {
        Object contextValue = readFieldValue(service, "mContext");
        if (!(contextValue instanceof Context)) {
            return false;
        }

        Context context = (Context) contextValue;
        long identity = Binder.clearCallingIdentity();
        try {
            ApplicationInfo applicationInfo = context.getPackageManager()
                    .getApplicationInfo(packageName, PackageManager.GET_META_DATA);
            Bundle metadata = applicationInfo.metaData;
            return metadata != null
                    && metadata.getBoolean(
                            LyricInfoContract.MANIFEST_METADATA_OPLUS_MEDIA_HISTORY,
                            false);
        } catch (PackageManager.NameNotFoundException ignored) {
            return false;
        } catch (Throwable t) {
            if (loggedOplusHistoryManifestFailures.add(packageName)) {
                error("Failed to read OPlus media history opt-in for " + packageName, t);
            }
            return false;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    private void installAodMediaSupportHooks(ClassLoader classLoader) {
        if (aodMediaSupportHookInstalled) {
            return;
        }
        synchronized (this) {
            if (aodMediaSupportHookInstalled) {
                return;
            }
            try {
                Class<?> companionClass = classLoader.loadClass(
                        "com.oplusos.systemui.aod.mediapanel.AodMediaDataListener$Companion");
                int hooked = 0;
                hooked += hookAodMediaSupportMethod(companionClass, "isAodMediaSupport");
                hooked += hookAodMediaSupportMethod(
                        companionClass,
                        "isAodMediaSupportWithoutFeature");
                if (hooked > 0) {
                    aodMediaSupportHookInstalled = true;
                    infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED, "Hooked OPlus AOD media support whitelist, methods=" + hooked);
                }
            } catch (ClassNotFoundException e) {
                info(BridgeDebugArea.AOD, BridgeEvents.AOD_TRANSITION, "OPlus AOD media support whitelist hook is unavailable on this system");
            } catch (Throwable t) {
                error("Failed to hook OPlus AOD media support whitelist", t);
            }
        }
    }

    private int hookAodMediaSupportMethod(Class<?> companionClass, String methodName)
            throws NoSuchMethodException {
        Method method = companionClass.getDeclaredMethod(methodName, String.class);
        method.setAccessible(true);
        hook(method)
                .setId(HOOK_ID_AOD_MEDIA_SUPPORT + "-" + methodName)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(this::onAodMediaSupportLookup);
        return 1;
    }

    private Object onAodMediaSupportLookup(XposedInterface.Chain chain) throws Throwable {
        if (!ZhiBridgeRuntime.aodMediaSupportEnabled()) {
            return chain.proceed();
        }
        Object result = chain.proceed();
        if (Boolean.TRUE.equals(result)) {
            return result;
        }
        Object packageNameArg = chain.getArg(0);
        if (!(packageNameArg instanceof String)
                || TextUtils.isEmpty((String) packageNameArg)) {
            return result;
        }

        String packageName = (String) packageNameArg;
        if (!isSelectedHistoryPlayerPackage(packageName)) {
            return result;
        }
        if (loggedAodMediaSupportPackages.add(packageName)) {
            info(BridgeDebugArea.AOD, BridgeEvents.AOD_TRANSITION, "Accepted " + packageName + " into OPlus AOD media panel whitelist"
                    + " via " + historyPlayerKind(true) + " integration");
        }
        return true;
    }

    private boolean isCurrentLyricProviderPackage(String packageName) {
        if (TextUtils.isEmpty(packageName)) {
            return false;
        }
        if (!TextUtils.isEmpty(currentLyricProviderPackage)) {
            return packageName.equals(currentLyricProviderPackage);
        }
        return isModuleManagedPlayerPackage(packageName);
    }

    private void installOplusMediaPolicyBypassHooks(SystemUiDexKitAdapter.Targets targets) {
        if (oplusMediaPolicyHooksInstalled) {
            return;
        }
        synchronized (this) {
            if (oplusMediaPolicyHooksInstalled) {
                return;
            }
            try {
                Method getRusWhiteList = targets.getRusWhiteList;
                if (getRusWhiteList != null) {
                    getRusWhiteList.setAccessible(true);
                    hook(getRusWhiteList)
                            .setId(HOOK_ID_RUS_GET_WHITE_LIST)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(this::onOplusMediaRusGetWhiteList);
                } else {
                    Method mediaRusConfigWhiteListGetter = targets.mediaRusConfigWhiteListGetter;
                    if (mediaRusConfigWhiteListGetter != null) {
                        mediaRusConfigWhiteListGetter.setAccessible(true);
                        hook(mediaRusConfigWhiteListGetter)
                                .setId(HOOK_ID_RUS_GET_WHITE_LIST)
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept(this::onOplusMediaRusGetWhiteList);
                    } else {
                        warn(
                                LyricLogFormatter.Area.SYSTEM_UI,
                                "bypass",
                                "Skipped OPlus media whitelist bypass: no whitelist getter "
                                        + "available on this build");
                    }
                }

                Method getLyricEntrance = targets.getLyricEntrance;
                getLyricEntrance.setAccessible(true);
                hook(getLyricEntrance)
                        .setId(HOOK_ID_GET_LYRIC_ENTRANCE)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(this::onOplusMediaGetLyricEntrance);

                Method updatePkgActionsRule = targets.updatePkgActionsRule;
                updatePkgActionsRule.setAccessible(true);
                hook(updatePkgActionsRule)
                        .setId(HOOK_ID_UPDATE_PKG_ACTIONS_RULE)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(ZhiBridgeRuntime.guard(this::onOplusMediaUpdatePkgActionsRule, "onOplusMediaUpdatePkgActionsRule"));
                oplusUpdatePkgActionsRuleMethod = updatePkgActionsRule;

                oplusMediaPolicyHooksInstalled = true;
                infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED, "Hooked OPlus media policy bypass");
            } catch (Throwable t) {
                error("Failed to hook OPlus media policy bypass", t);
            }
        }
    }

    private Object onOplusMediaRusGetWhiteList(XposedInterface.Chain chain) throws Throwable {
        Object result = chain.proceed();
        if (result instanceof OplusMediaWhitelistBypassList) {
            return result;
        }
        if (result instanceof List) {
            return new OplusMediaWhitelistBypassList((List<?>) result);
        }
        return result;
    }

    private Object onOplusMediaGetLyricEntrance(XposedInterface.Chain chain) throws Throwable {
        if (!ZhiBridgeRuntime.lockscreenLyricEntranceEnabled()) {
            return chain.proceed();
        }
        Object packageNameArg = chain.getArg(0);
        String packageName = packageNameArg instanceof String ? (String) packageNameArg : "";
        Object result = chain.proceed();
        int original = result instanceof Number ? ((Number) result).intValue() : 0;
        if (original != 0) {
            return result;
        }
        if (isSelectedHistoryPlayerPackage(packageName)) {
            if (!oplusLyricEntranceOverrideLogged) {
                oplusLyricEntranceOverrideLogged = true;
                info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "OPlus lyric entrance normalized: package=" + packageName
                        + ", " + original + "->" + OPLUS_LYRIC_ENTRANCE_ALL);
            }
            return OPLUS_LYRIC_ENTRANCE_ALL;
        }
        return result;
    }

    private Object onOplusMediaUpdatePkgActionsRule(XposedInterface.Chain chain) throws Throwable {
        oplusMediaActionPrioritySelector = chain.getThisObject();
        List<Object> args = chain.getArgs();
        if (args.isEmpty() || !(args.get(0) instanceof Map)) {
            return chain.proceed();
        }

        Object[] rawArgs = args.toArray(new Object[0]);
        rawOplusPkgActionsRuleArgs = TranslationActionRulePolicy.snapshotRawArgs(rawArgs);

        Context lockContext = currentApplicationContext();
        if (useHeaderTopLeftTranslationButton(lockContext)) {
            lastOplusPkgActionsRuleArgs = rawArgs.clone();
            return chain.proceed();
        }
        boolean keyguardLocked = isDeviceKeyguardLocked(lockContext);
        if (!keyguardLocked) {
            lastOplusPkgActionsRuleArgs = rawArgs.clone();
            return chain.proceed();
        }

        ArrayList<String> knownTranslationPackages =
                new ArrayList<>(translationToggleRule0Packages);
        Object[] patchedArgs = TranslationActionRulePolicy.patch(
                rawArgs, knownTranslationPackages);
        lastOplusPkgActionsRuleArgs = patchedArgs.clone();
        Object result = chain.proceed(patchedArgs);
        markTranslationToggleRule0PackagesRefreshed(knownTranslationPackages);
        return result;
    }

    private void installSystemUiTranslationToggleActionHook(
            SystemUiDexKitAdapter.Targets targets) {
        installSystemUiMainTranslationActionsHook(targets);
        if (translationToggleActionHookInstalled) {
            return;
        }
        synchronized (this) {
            if (translationToggleActionHookInstalled) {
                return;
            }
            try {
                Method createActionsFromState = targets.createActionsFromState;
                createActionsFromState.setAccessible(true);
                hook(createActionsFromState)
                        .setId(HOOK_ID_TRANSLATION_TOGGLE_ACTION)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(ZhiBridgeRuntime.guard(this::onOplusMediaCreateActionsFromState, "onOplusMediaCreateActionsFromState"));
                translationToggleActionHookInstalled = true;
                infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED, "Hooked OPlus media translation toggle action");
            } catch (Throwable t) {
                error("Failed to hook OPlus media translation toggle action", t);
            }
        }
    }

    private void installSystemUiMainTranslationActionsHook(
            SystemUiDexKitAdapter.Targets targets) {
        if (translationMainActionsHookInstalled) return;
        synchronized (this) {
            if (translationMainActionsHookInstalled) return;
            try {
                ClassLoader loader = targets.createActionsFromState.getDeclaringClass().getClassLoader();
                Class<?> binderClass = Class.forName(
                        "com.oplus.systemui.media.controls.ui.MediaActionBinderKt", false, loader);
                Method createMainActions = null;
                for (Method method : binderClass.getDeclaredMethods()) {
                    Class<?>[] parameters = method.getParameterTypes();
                    if ("createOplusMediaActions".equals(method.getName())
                            && java.lang.reflect.Modifier.isStatic(method.getModifiers())
                            && parameters.length == 5
                            && parameters[0] == Context.class
                            && "MediaData".equals(parameters[1].getSimpleName())
                            && parameters[2] == boolean.class
                            && "ActivityStarter".equals(parameters[3].getSimpleName())
                            && "MediaOutputDialogManager".equals(parameters[4].getSimpleName())) {
                        createMainActions = method;
                        break;
                    }
                }
                if (createMainActions == null) {
                    throw new NoSuchMethodException("createOplusMediaActions(Context,MediaData,boolean,"
                            + "ActivityStarter,MediaOutputDialogManager)");
                }
                createMainActions.setAccessible(true);
                hook(createMainActions)
                        .setId(HOOK_ID_TRANSLATION_MAIN_ACTIONS)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(ZhiBridgeRuntime.guard(
                                this::onOplusMainMediaActions, "onOplusMainMediaActions"));
                translationMainActionsHookInstalled = true;
                infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED,
                        "Hooked OPlus main media translation action");
            } catch (Throwable error) {
                StructuredBridgeLog.warn(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_FAILED,
                        "OPlus main media translation action hook unavailable"
                                + " | error=" + error.getClass().getName()
                                + ", message=" + nullToEmpty(error.getMessage()));
            }
        }
    }

    private Object onOplusMainMediaActions(XposedInterface.Chain chain) throws Throwable {
        Object result = chain.proceed();
        if (useHeaderTopLeftTranslationButton(currentApplicationContext())) {
            return result;
        }
        try {
            Object mediaData = chain.getArg(1);
            Object packageValue = invokeNoArgByName(mediaData, "getPackageName");
            String packageName = packageValue instanceof String ? (String) packageValue : "";
            Object semanticButton = invokeNoArgByName(mediaData, "getSemanticActions");
            boolean eligible = isDeviceKeyguardLocked(currentApplicationContext())
                    && userWantsTranslationButton(packageName)
                    && isCurrentLyricProviderPackage(packageName)
                    && currentTranslationCountForAction() > 0;
            StructuredBridgeLog.debug(BridgeDebugArea.PLAYER_SPECIAL, "MAIN_ACTIONS_INPUT",
                    () -> "Main-card actions, package=" + packageName
                            + ", eligible=" + eligible
                            + ", priority=" + invokeNoArgByName(
                            invokeNoArgByName(mediaData, "getMediaDataEx"), "getMediaActionPriority")
                            + ", action0=" + invokeNoArgByName(result, "getAction0"));
            return translationToggleActionBinder.applyToMainActions(
                    packageName, semanticButton, result, eligible);
        } catch (Throwable error) {
            warn(LyricLogFormatter.Area.SYSTEM_UI, "main-translation-action-failed",
                    "Could not configure main media translation action"
                            + " | error=" + error.getClass().getName()
                            + ", message=" + nullToEmpty(error.getMessage()));
            return result;
        }
    }

    private Object onOplusMediaCreateActionsFromState(XposedInterface.Chain chain) throws Throwable {
        Object packageNameArg = chain.getArg(0);
        Object controllerArg = chain.getArg(2);
        String packageName = packageNameArg instanceof String ? (String) packageNameArg : "";
        Context lockContext = currentApplicationContext();
        if (useHeaderTopLeftTranslationButton(lockContext)) {
            dropTranslationToggleRule0(packageName);
            Object result = chain.proceed();
            try {
                if (!TextUtils.isEmpty(packageName)) {
                    rememberMediaControllerPlaybackState(
                            packageName,
                            controllerArg);
                    if (result != null) {
                        translationToggleActionBinder.removePublicTranslationActionIfPresent(
                                result);
                    }
                    if (ZhiBridgeRuntime.enabled()) {
                        mainHandler.post(headerTranslationButtonController::refreshAll);
                    }
                }
            } catch (Throwable t) {
                error("Failed to configure header lyric translation toggle", t);
            }
            return result;
        }
        boolean keyguardLocked = isDeviceKeyguardLocked(lockContext);
        boolean userWantsButton = keyguardLocked && userWantsTranslationButton(packageName);
        boolean isCurrentProvider = isCurrentLyricProviderPackage(packageName);
        boolean hasTranslationAction = keyguardLocked
                && isCurrentProvider
                && !TextUtils.isEmpty(packageName)
                && controllerHasTranslationAction(controllerArg);
        boolean canOverrideWithTranslation = keyguardLocked
                && isCurrentProvider
                && PlayerTranslationTogglePolicy.canOverrideFavoriteActionWithTranslation(
                        packageName,
                        providerDeclaredTranslationTogglePackages);
        translationButtonDebug("createActionsFromState package=" + nullToEmpty(packageName)
                + ", keyguardLocked=" + keyguardLocked
                + ", userWantsButton=" + userWantsButton
                + ", hasPublicAction=" + hasTranslationAction
                + ", canOverride=" + canOverrideWithTranslation
                + ", controller=" + (controllerArg == null
                ? "null"
                : controllerArg.getClass().getName()));
        if (userWantsButton && (hasTranslationAction || canOverrideWithTranslation)) {
            if (PlayerSystemUiPolicy.preservesNativeActionRow(packageName)) {
                dropTranslationToggleRule0(packageName);
                translationButtonDebug("Rule0 ensure skipped: player keeps its native action row"
                        + ", package=" + nullToEmpty(packageName));
            } else {
                ensureTranslationToggleRule0(packageName);
            }
        } else {
            dropTranslationToggleRule0(packageName);
        }

        Object result = chain.proceed();
        try {
            if (!TextUtils.isEmpty(packageName)) {
                rememberMediaControllerPlaybackState(
                        packageName,
                        controllerArg);
                if (result != null) {
                    latestTranslationMediaButtons.put(
                            packageName,
                            new WeakReference<>(result));
                    translationButtonDebug("createActionsFromState result for "
                            + packageName
                            + ", class=" + result.getClass().getName());
                    int translationCount = currentTranslationCountForAction();
                    translationToggleActionBinder.applyTranslationToggle(
                            packageName, result,
                            userWantsButton && PlayerTranslationTogglePolicy
                                    .shouldReplaceFavoriteActionWithTranslation(canOverrideWithTranslation,
                                            isCurrentLyricProviderPackage(packageName), translationCount, null),
                            userWantsButton, currentLyricProviderPackage, translationCount, -1);
                } else {
                    translationButtonDebug("createActionsFromState result null for "
                            + packageName);
                }
            }
        } catch (Throwable t) {
            error("Failed to configure lyric translation toggle action", t);
        }
        return result;
    }

    private static boolean controllerHasTranslationAction(Object controllerObject) {
        if (!(controllerObject instanceof MediaController)) {
            return false;
        }
        PlaybackState state = ((MediaController) controllerObject).getPlaybackState();
        return hasCustomAction(state, TRANSLATION_TOGGLE_ACTION);
    }

    private void ensureTranslationToggleRule0(String packageName) {
        if (TextUtils.isEmpty(packageName)
                ) {
            translationButtonDebug("skip Rule0 ensure, package=" + nullToEmpty(packageName)
                    + ", reason=empty");
            return;
        }
        boolean added = translationToggleRule0Packages.add(packageName);
        if (!refreshedTranslationToggleRule0Packages.contains(packageName)) {
            pendingTranslationToggleRule0Packages.add(packageName);
        }
        translationButtonDebug("ensure Rule0 package=" + packageName
                + ", added=" + added
                + ", pending=" + pendingTranslationToggleRule0Packages.contains(packageName)
                + ", refreshed=" + refreshedTranslationToggleRule0Packages.contains(packageName));
        refreshPendingTranslationToggleRule0Packages();
    }

    /**
     * Keeps a native-action-row player out of the forced Rule0 refresh so the cached, already
     * patched argument map cannot re-apply Rule0 to it on the next {@code updatePkgActionsRule}.
     */
    private void restoreOriginalPkgActionsRules() {
        Object selector = oplusMediaActionPrioritySelector;
        Method updateMethod = oplusUpdatePkgActionsRuleMethod;
        Object[] rawSnapshot = rawOplusPkgActionsRuleArgs;
        if (selector == null || updateMethod == null || rawSnapshot == null) {
            return;
        }
        try {
            synchronized (selector) {
                Object[] cleanArgs = TranslationActionRulePolicy.snapshotRawArgs(rawSnapshot);
                updateMethod.invoke(selector, cleanArgs);
                lastOplusPkgActionsRuleArgs = cleanArgs.clone();
            }
            translationButtonDebug("Restored native OPlus action rules from clean snapshot");
        } catch (Throwable t) {
            error("Failed to restore native OPlus action rules from snapshot", t);
        }
    }

    private void dropTranslationToggleRule0(String packageName) {
        if (TextUtils.isEmpty(packageName)) {
            return;
        }
        translationToggleRule0Packages.remove(packageName);
        pendingTranslationToggleRule0Packages.remove(packageName);
        refreshedTranslationToggleRule0Packages.remove(packageName);
    }

    private void refreshPendingTranslationToggleRule0Packages() {
        ArrayList<String> pendingPackages = new ArrayList<>();
        for (String packageName : pendingTranslationToggleRule0Packages) {
            if (refreshedTranslationToggleRule0Packages.contains(packageName)) {
                pendingTranslationToggleRule0Packages.remove(packageName);
            } else {
                pendingPackages.add(packageName);
            }
        }
        if (pendingPackages.isEmpty()) {
            translationButtonDebug("refresh Rule0 skipped: no pending packages");
            return;
        }

        Object selector = oplusMediaActionPrioritySelector;
        Method updateMethod = oplusUpdatePkgActionsRuleMethod;
        Object[] baseArgs = rawOplusPkgActionsRuleArgs != null ? rawOplusPkgActionsRuleArgs : lastOplusPkgActionsRuleArgs;
        if (selector == null
                || updateMethod == null
                || baseArgs == null) {
            translationButtonDebug("refresh Rule0 waiting, pending=" + pendingPackages
                    + ", selector=" + (selector != null)
                    + ", updateMethod=" + (updateMethod != null)
                    + ", baseArgs=" + (baseArgs != null));
            return;
        }

        try {
            ArrayList<String> knownTranslationPackages = new ArrayList<>();
            synchronized (selector) {
                Object[] refreshArgs = TranslationActionRulePolicy.snapshotRawArgs(baseArgs);
                if (!(refreshArgs[0] instanceof Map)) {
                    return;
                }
                for (String packageName : translationToggleRule0Packages) {
                    if (!PlayerSystemUiPolicy.preservesNativeActionRow(packageName)) {
                        knownTranslationPackages.add(packageName);
                    }
                }
                refreshArgs = TranslationActionRulePolicy.patch(
                        refreshArgs, knownTranslationPackages);
                updateMethod.invoke(selector, refreshArgs);
                lastOplusPkgActionsRuleArgs = refreshArgs.clone();
            }
            markTranslationToggleRule0PackagesRefreshed(knownTranslationPackages);
            info(BridgeDebugArea.PLAYER_SPECIAL, BridgeEvents.DETAIL, "Enabled OPlus Rule0 through updatePkgActionsRule for translation providers "
                    + pendingPackages);
        } catch (Throwable t) {
            error("Failed to enable OPlus Rule0 through updatePkgActionsRule for "
                    + pendingPackages, t);
        }
    }

    private void markTranslationToggleRule0PackagesRefreshed(List<String> packageNames) {
        for (String packageName : packageNames) {
            if (TextUtils.isEmpty(packageName)) {
                continue;
            }
            refreshedTranslationToggleRule0Packages.add(packageName);
            pendingTranslationToggleRule0Packages.remove(packageName);
        }
    }

    private LyricAuxiliaryMode currentAuxiliary() {
        return currentWordLyricModel == null ? LyricAuxiliaryMode.OFF : availableAuxiliary;
    }

    private LyricAuxiliaryMode selectedAuxiliary(String pkg) {
        LyricAuxiliaryMode available = currentAuxiliary();
        if (available == LyricAuxiliaryMode.OFF || TextUtils.isEmpty(pkg)
                || !pkg.equals(currentLyricProviderPackage)) return LyricAuxiliaryMode.OFF;
        LyricAuxiliaryMode.Choices cached = auxiliaryChoices.get(pkg);
        if (cached == null) {
            Context context = currentApplicationContext();
            if (context == null) return LyricAuxiliaryMode.OFF;
            SharedPreferences prefs = context.getSharedPreferences(
                    TRANSLATION_PREFERENCES_NAME, Context.MODE_PRIVATE);
            cached = new LyricAuxiliaryMode.Choices(prefs, pkg,
                    defaultTranslationPreferenceValue(prefs, pkg), runtimeAppearanceSettings.romanization);
            auxiliaryChoices.put(pkg, cached);
        }
        return cached.selected(available);
    }

    private String auxiliaryActionDescription(String pkg) {
        return TranslationActionPresentationPolicy.description(currentAuxiliary(), selectedAuxiliary(pkg));
    }

    // The renderer also measures these lanes. Apply the same selection before layout and draw.
    private boolean applyAuxiliarySelection(boolean immediate) {
        LyricAuxiliaryMode selected = selectedAuxiliary(currentLyricProviderPackage);
        boolean fontChanged = officialLyricTextRenderer.setAppearance(runtimeAppearanceSettings.font);
        boolean modeChanged = officialLyricTextRenderer.setAuxiliaryMode(selected, immediate);
        if (modeChanged && !immediate) {
            // Preference sync and paused playback need the same layout frames as a button tap.
            int generation = ++translationLayoutGeneration;
            mainHandler.post(() -> refreshLyricViewsAfterTranslationToggle(generation));
        }
        return modeChanged || fontChanged;
    }

    private void toggleLyricInfoTranslation(String packageName) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post(() -> toggleLyricInfoTranslation(packageName));
            return;
        }
        Context context = currentApplicationContext();
        if (context == null || !ZhiBridgeRuntime.isCurrentPlayerPackage(packageName)
                || !packageName.equals(currentLyricProviderPackage)) return;
        LyricAuxiliaryMode available = currentAuxiliary();
        if (available == LyricAuxiliaryMode.OFF) return;
        LyricAuxiliaryMode selected = available.next(selectedAuxiliary(packageName));
        SharedPreferences prefs = context.getSharedPreferences(TRANSLATION_PREFERENCES_NAME, Context.MODE_PRIVATE);
        LyricAuxiliaryMode.save(prefs, packageName, available, selected);
        auxiliaryChoices.remove(packageName);
        applyAuxiliarySelection(false);
        mainHandler.post(() -> {
            if (useHeaderTopLeftTranslationButton(currentApplicationContext())) {
                headerTranslationButtonController.refreshAll();
                return;
            }
            discoverTranslationActionViewsNearRememberedLyrics();
            infoAlways(
                    BridgeDebugArea.PLAYER_SPECIAL,
                    BridgeEvents.TRANSLATION_ACTION_REBIND,
                    "Scanned current translation action views"
                            + " | package=" + packageName
                            + ", mode=" + selected
                            + ", trackedViews=" + rememberedTranslationActionViewCount());
            requestOplusTranslationActionRebind(packageName);
            refreshTranslationActionViewVisibility();
        });
        info(BridgeDebugArea.PLAYER_SPECIAL, BridgeEvents.DETAIL, "lyric auxiliary mode " + selected
                + " for " + packageName);
    }

    private void resolveOplusPlaybackStateRefreshMethod(Class<?> managerClass) {
        if (managerClass == null || oplusPlaybackStateRefreshMethod != null) return;
        oplusPlaybackStateRefreshMethod = OplusMediaActionRefreshResolver.resolve(managerClass);
    }

    private void rememberOplusMediaDataManager(Object manager) {
        Method refreshMethod = oplusPlaybackStateRefreshMethod;
        if (manager == null || refreshMethod == null) return;
        Class<?>[] parameters = refreshMethod.getParameterTypes();
        if (parameters.length == 3 && parameters[0].isInstance(manager)) {
            oplusMediaDataManager = new WeakReference<>(manager);
        }
    }

    private String resolveMediaEntryKey(Object manager, String packageName) {
        if (manager == null || TextUtils.isEmpty(packageName)) {
            return packageName;
        }
        try {
            Method findEntryMethod = manager.getClass().getMethod("findExistingEntry", String.class);
            findEntryMethod.setAccessible(true);
            Object result = findEntryMethod.invoke(manager, packageName);
            if (result instanceof String && !((String) result).isEmpty()) {
                return (String) result;
            }
        } catch (Throwable ignored) {
        }
        return packageName;
    }

    /**
     * Re-runs SystemUI's full media rebuild for every live entry of {@code packageName} by calling
     * {@code LegacyMediaDataManagerImpl.updateState(key, state)} directly.
     *
     * <p>The synthetic {@code updateMediaDataFromPlayState} entry is guarded by
     * {@code mediaPlayerIndex != -1 || state == PLAYING}; notification-keyed entries fail the index
     * check and a stale controller state fails the PLAYING check, so a lock/unlock rebind silently
     * did nothing until the player itself changed state (PJZ110 2026-09-19). {@code updateState}
     * has no such guard: it re-runs {@code createActionsFromState} (our gate) and
     * {@code onMediaDataLoaded} (priority recompute) for the real entry key and session token.</p>
     */
    private boolean requestDirectMediaDataUpdateState(Object exManager, String packageName) {
        if (exManager == null || TextUtils.isEmpty(packageName)) {
            return false;
        }
        Object legacyManager = invokeNoArgByName(exManager, "getMediaDataManager");
        Object entries = legacyManager == null ? null : readFieldValue(legacyManager, "mediaEntries");
        if (!(entries instanceof Map)) {
            translationButtonDebug("direct updateState unavailable, package=" + packageName
                    + ", legacyManager=" + (legacyManager == null ? "null" : legacyManager.getClass().getName())
                    + ", entries=" + (entries == null ? "null" : entries.getClass().getName()));
            return false;
        }
        Method updateState = null;
        for (Class<?> current = legacyManager.getClass(); current != null && updateState == null;
                current = current.getSuperclass()) {
            try {
                updateState = current.getDeclaredMethod("updateState", String.class, PlaybackState.class);
                updateState.setAccessible(true);
            } catch (NoSuchMethodException ignored) {
                try {
                    updateState = current.getDeclaredMethod("onStateUpdate", String.class, PlaybackState.class);
                    updateState.setAccessible(true);
                } catch (NoSuchMethodException absent) {
                    // Keep walking for older implementations.
                }
            }
        }
        if (updateState == null) {
            translationButtonDebug("direct updateState unavailable: method missing on "
                    + legacyManager.getClass().getName());
            return false;
        }
        Context context = currentApplicationContext();
        if (context == null) {
            return false;
        }
        List<Map.Entry<?, ?>> snapshot;
        try {
            snapshot = new ArrayList<>(((Map<?, ?>) entries).entrySet());
        } catch (Throwable t) {
            return false;
        }
        int updated = 0;
        for (Map.Entry<?, ?> entry : snapshot) {
            Object key = entry.getKey();
            Object data = entry.getValue();
            if (!(key instanceof String) || data == null) continue;
            if (!packageName.equals(invokeNoArgByName(data, "getPackageName"))) continue;
            Object token = invokeNoArgByName(data, "getToken");
            if (!(token instanceof android.media.session.MediaSession.Token)) {
                translationButtonDebug("direct updateState skipped: token null, key=" + key);
                continue;
            }
            PlaybackState state;
            try {
                state = new MediaController(context, (android.media.session.MediaSession.Token) token)
                        .getPlaybackState();
            } catch (Throwable t) {
                state = null;
            }
            if (state == null) {
                translationButtonDebug("direct updateState skipped: state null, key=" + key);
                continue;
            }
            try {
                updateState.invoke(legacyManager, key, state);
                updated++;
                translationButtonDebug("direct updateState requested, key=" + key
                        + ", state=" + state.getState());
            } catch (Throwable t) {
                error("Failed direct MediaDataManager.updateState for " + key, t);
            }
        }
        return updated > 0;
    }

    private boolean requestOplusTranslationActionRebind(String packageName) {
        String safePackage = normalizeTranslationPreferencePackage(packageName);
        Method refreshMethod = oplusPlaybackStateRefreshMethod;
        Object manager = oplusMediaDataManager.get();
        if (requestDirectMediaDataUpdateState(manager, safePackage)) {
            infoAlways(
                    BridgeDebugArea.PLAYER_SPECIAL,
                    BridgeEvents.TRANSLATION_ACTION_REBIND,
                    "Requested translation action MediaData rebind via updateState"
                            + " | package=" + safePackage
                            + ", enabled=" + selectedAuxiliary(safePackage)
                            + ", keyguardLocked=" + isDeviceKeyguardLocked(currentApplicationContext()));
            return true;
        }
        MediaController controller;
        String controllerPackage;
        synchronized (systemUiPlaybackControllerLock) {
            PlaybackControllerBinding binding = systemUiPlaybackControllerBinding;
            controller = binding == null ? null : binding.controller;
            controllerPackage = binding == null ? "" : binding.packageName;
        }
        PlaybackState playbackState = null;
        if (controller != null) {
            try {
                playbackState = controller.getPlaybackState();
            } catch (Throwable ignored) {
                // A released session will be rejected by the missing-state gate below.
            }
        }
        if (refreshMethod == null
                || manager == null
                || controller == null
                || playbackState == null
                || !safePackage.equals(controllerPackage)) {
            infoAlways(
                    BridgeDebugArea.PLAYER_SPECIAL,
                    BridgeEvents.TRANSLATION_ACTION_REBIND,
                    "Skipped translation action MediaData rebind"
                            + " | package=" + safePackage
                            + ", manager=" + (manager != null)
                            + ", method=" + (refreshMethod != null)
                            + ", controller=" + (controller != null)
                            + ", state=" + (playbackState != null)
                            + ", controllerPackage=" + nullToEmpty(controllerPackage));
            return false;
        }
        String resolvedKey = resolveMediaEntryKey(manager, safePackage);
        try {
            refreshMethod.invoke(null, manager, resolvedKey, playbackState);
            infoAlways(
                    BridgeDebugArea.PLAYER_SPECIAL,
                    BridgeEvents.TRANSLATION_ACTION_REBIND,
                    "Requested translation action MediaData rebind"
                            + " | package=" + safePackage
                            + ", key=" + resolvedKey
                            + ", enabled="
                            + selectedAuxiliary(safePackage)
                            + ", playbackState=" + playbackState.getState());
            return true;
        } catch (Throwable throwable) {
            warn(
                    LyricLogFormatter.Area.SYSTEM_UI,
                    "translation-action-rebind-failed",
                    "Could not request translation action MediaData rebind"
                            + " | package=" + safePackage
                            + ", error=" + throwable.getClass().getSimpleName());
            return false;
        }
    }

    private void refreshLyricUiStyleSettingsIfNeeded() {
        long now = SystemClock.elapsedRealtime();
        if (lyricUiStyleSettingsLoadedAtElapsedMs >= 0L
                && now - lyricUiStyleSettingsLoadedAtElapsedMs
                < LYRIC_UI_STYLE_SETTINGS_RELOAD_MS) {
            return;
        }
        loadLyricUiStyleSettings(currentApplicationContext(), false);
    }

    private void loadLyricUiStyleSettings(Context context, boolean force) {
        if (context == null) {
            return;
        }
        ensureScreenTimeoutReceiver(context);
        long now = SystemClock.elapsedRealtime();
        if (!force
                && lyricUiStyleSettingsLoadedAtElapsedMs >= 0L
                && now - lyricUiStyleSettingsLoadedAtElapsedMs
                < LYRIC_UI_STYLE_SETTINGS_RELOAD_MS) {
            return;
        }
        SharedPreferences preferences = context.getSharedPreferences(
                LyricUiSettings.PREFERENCES_NAME,
                Context.MODE_PRIVATE);
        LyricUiConfig previousConfig = lyricUiConfig;
        int previousEffectiveAlignment = runtimeLyricUiConfig == null
                ? LyricUiConfig.ALIGN_DEFAULT
                : runtimeLyricUiConfig.alignment;
        LyricUiConfig config = LyricUiConfigRepository.load(preferences);
        lyricContentCleanupConfig = LyricContentCleanupRepository.load(preferences);
        loadPlayerAlignmentPreferences(preferences);
        lyricUiConfig = config;
        LyricUiConfig effectiveConfig = effectiveLyricUiConfig(config);
        runtimeLyricUiConfig = effectiveConfig;
        boolean effectiveAlignmentChanged = previousEffectiveAlignment != effectiveConfig.alignment;
        LyricAppearanceSettings previousAppearance = runtimeAppearanceSettings;
        LyricAppearanceSettings loadedAppearance = LyricAppearanceSettings.loadRuntime(context);
        boolean positionChanged = previousAppearance.applePosition != loadedAppearance.applePosition;
        boolean adaptiveContrastChanged = previousAppearance.adaptiveTextColor != loadedAppearance.adaptiveTextColor
                || previousAppearance.appleBackground != loadedAppearance.appleBackground;
        boolean waitingDotsChanged = previousConfig != null
                && config.waitingDotsEnabled != previousConfig.waitingDotsEnabled;
        boolean immersiveMarginSettingsChanged =
                previousAppearance.immersiveLyricControls != loadedAppearance.immersiveLyricControls
                        || previousAppearance.immersiveHideBottomShortcuts
                        != loadedAppearance.immersiveHideBottomShortcuts
                        || previousAppearance.immersiveHideNotificationCapsule
                        != loadedAppearance.immersiveHideNotificationCapsule;
        runtimeAppearanceSettings = loadedAppearance;
        backgroundHost.settings(context);
        dynamicArtworkRuntime.onBackgroundModeChanged();
        syncBackgroundFallbackController();
        immersiveControlsController.onSettingsChanged(loadedAppearance, context);
        notificationCapsuleController.onSettingsChanged(loadedAppearance, context);
        if (immersiveMarginSettingsChanged) {
            runOnMainThread(this::syncAllLyricsMarginsForImmersive);
        }
        activateImmersiveRecyclerIfAlreadyVisible();
        if (previousAppearance.romanization != loadedAppearance.romanization) auxiliaryChoices.clear();
        boolean appearanceChanged = applyAuxiliarySelection(false);
        applyLyricUiStyleSettings(
                config.scaleEnabled,
                config.blurEnabled,
                config.lineTimedProgressEnabled,
                config.translationProgressEnabled,
                config.screenTimeoutEnabled,
                config.screenTimeoutSeconds,
                false);
        lyricUiStyleSettingsLoadedAtElapsedMs = now;
        if (adaptiveContrastChanged) {
            refreshLockscreenBackdropContrast(false);
        }
        if (positionChanged) {
            reapplyLyricsRecyclerPosition(true);
        }
        if (effectiveAlignmentChanged) {
            resetOfficialRowScaleState();
        }
        if (appearanceChanged || positionChanged || effectiveAlignmentChanged) redrawLyricRenderTargets(true, true);
        if (waitingDotsChanged && ZhiBridgeRuntime.enabled()) {
            replayCurrentSystemUiLyricLoadForCleanup();
        }
        if (force) {
            loadBridgeDebugSettings(context);
        }
        if (force || previousConfig == null || !config.equals(previousConfig)) {
            settingsInfo("Loaded lyric UI settings"
                    + " | source=systemui-preferences"
                    + ", alignment=" + config.alignment
                    + ", fontSp10=" + config.mainFontTenthsSp
                    + ", lineSpacingDp10=" + config.lineSpacingTenthsDp
                    + ", wrappedLineSpacingDp10="
                    + config.wrappedLineSpacingTenthsDp
                    + ", force=" + force);
        }
    }

    private void handleLyricUiStyleSettingsChanged(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        long revision = intent.getLongExtra(LyricUiSettings.EXTRA_CONFIG_REVISION, -1L);
        String source = nullToEmpty(intent.getStringExtra(
                LyricUiSettings.EXTRA_SETTINGS_SOURCE));
        settingsInfo("Received lyric UI settings"
                + " | source=" + source
                + ", revision=" + revision
                + ", previousAlignment=" + lyricUiConfig.alignment);
        LyricUiConfig config = LyricUiConfigRepository.decodePartial(intent, lyricUiConfig);
        if (config == null) {
            warn(LyricLogFormatter.Area.SETTINGS, "schema-rejected",
                    "Rejected lyric UI settings with unknown schema");
            sendSettingsApplyResult(intent, false, lyricUiConfig, "unknown-schema");
            return;
        }
        Context appContext = context.getApplicationContext();
        if (appContext == null) {
            appContext = context;
        }
        LyricUiConfig previousConfig = lyricUiConfig;
        LyricUiConfigRepository.save(
                appContext.getSharedPreferences(
                        LyricUiSettings.PREFERENCES_NAME,
                        Context.MODE_PRIVATE),
                config);
        lyricUiConfig = config;
        runtimeLyricUiConfig = effectiveLyricUiConfig(config);
        if (intent.getBooleanExtra(
                LyricUiSettings.EXTRA_CLEAR_TRANSLATION_OVERRIDES,
                false)) {
            clearTranslationPreferenceOverrides(appContext, config.defaultTranslationEnabled);
        }
        applyLyricUiStyleSettings(
                config.scaleEnabled,
                config.blurEnabled,
                config.lineTimedProgressEnabled,
                config.translationProgressEnabled,
                config.screenTimeoutEnabled,
                config.screenTimeoutSeconds,
                true);
        if (!config.equals(previousConfig)) {
            resetOfficialRowScaleState();
            boolean lineSpacingChanged = previousConfig == null
                    || config.lineSpacingTenthsDp != previousConfig.lineSpacingTenthsDp;
            boolean wrappedLineSpacingChanged = previousConfig == null
                    || config.wrappedLineSpacingTenthsDp
                    != previousConfig.wrappedLineSpacingTenthsDp;
            boolean typographyChanged = previousConfig == null
                    || config.mainFontTenthsSp != previousConfig.mainFontTenthsSp
                    || config.translationFontRatioPercent != previousConfig.translationFontRatioPercent
                    || config.secondaryFontRatioPercent != previousConfig.secondaryFontRatioPercent
                    || config.fontWeight != previousConfig.fontWeight
                    || config.glowRadiusPercent != previousConfig.glowRadiusPercent
                    || config.glowEnabled != previousConfig.glowEnabled;
            boolean translationDisplayChanged = previousConfig == null
                    || config.translationDisplayMode != previousConfig.translationDisplayMode;
            boolean secondaryMotionChanged = previousConfig == null
                    || config.secondaryMotionMode != previousConfig.secondaryMotionMode;
            boolean defaultTranslationChanged = previousConfig == null
                    || config.defaultTranslationEnabled != previousConfig.defaultTranslationEnabled;
            boolean waitingDotsChanged = previousConfig != null
                    && config.waitingDotsEnabled != previousConfig.waitingDotsEnabled;
            if (!config.scrubSyncEnabled
                    && (previousConfig == null || previousConfig.scrubSyncEnabled)) {
                cancelActiveScrubAndResetMotion();
            }
            if (defaultTranslationChanged) {
                auxiliaryChoices.clear();
                applyAuxiliarySelection(false);
            }
            for (View recycler : snapshotLyricsRecyclerViews()) {
                configureOfficialLyricLineSpacing(recycler);
                if (lineSpacingChanged || wrappedLineSpacingChanged) {
                    recycler.requestLayout();
                }
            }
            redrawLyricRenderTargets(
                    wrappedLineSpacingChanged || translationDisplayChanged || typographyChanged || secondaryMotionChanged,
                    wrappedLineSpacingChanged || translationDisplayChanged || typographyChanged || secondaryMotionChanged);
            if (translationDisplayChanged || defaultTranslationChanged || secondaryMotionChanged) {
                int layoutGeneration = ++translationLayoutGeneration;
                mainHandler.post(() -> refreshLyricViewsAfterTranslationToggle(layoutGeneration));
            }
            if (waitingDotsChanged && ZhiBridgeRuntime.enabled()) {
                replayCurrentSystemUiLyricLoadForCleanup();
            }
        }
        lyricUiStyleSettingsLoadedAtElapsedMs = SystemClock.elapsedRealtime();
        settingsInfo("Applied lyric UI settings"
                + " | source=" + source
                + ", revision=" + revision
                + ", alignment=" + config.alignment
                + ", fontSp10=" + config.mainFontTenthsSp
                + ", lineSpacingDp10=" + config.lineSpacingTenthsDp
                + ", wrappedLineSpacingDp10=" + config.wrappedLineSpacingTenthsDp
                + ", changed=" + !config.equals(previousConfig));
        sendSettingsApplyResult(intent, true, config, "applied");
    }

    private void handleLyricContentCleanupChanged(Context context, Intent intent) {
        if (context == null || intent == null) return;
        LyricContentCleanupConfig config =
                LyricContentCleanupConfigTransfer.decodeFromIntent(context, intent);
        if (config == null) {
            warn(
                    LyricLogFormatter.Area.SETTINGS,
                    "content-cleanup-schema-rejected",
                    "Rejected lyric opening cleanup settings with unknown or invalid schema");
            return;
        }
        Context appContext = context.getApplicationContext();
        if (appContext == null) appContext = context;
        LyricContentCleanupRepository.save(
                appContext.getSharedPreferences(
                        LyricUiSettings.PREFERENCES_NAME,
                        Context.MODE_PRIVATE),
                config);
        lyricContentCleanupConfig = config;
        replayCurrentSystemUiLyricLoadForCleanup();
        info(BridgeDebugArea.BOOTSTRAP, BridgeEvents.DETAIL, "Applied lyric opening cleanup settings, learned="
                + config.learnedRules.size()
                + ", trackOverrides="
                + config.firstFormalLineByTrack.size());
    }

    private void replayCurrentSystemUiLyricLoadForCleanup() {
        final SystemUiLyricLoadContext context = latestSystemUiLyricLoadContext;
        final Object owner = context == null ? null : context.owner.get();
        final MediaMetadata metadata = context == null ? null : context.metadata.get();
        final String packageName = currentLyricProviderPackage;
        final String title = lastSystemUiSongName;
        final String artist = lastSystemUiArtistName;
        final String trackKey = buildTrackKey(title, artist);
        final LyricContentCleanupConfig config = lyricContentCleanupConfig;
        final long loadEpoch = systemUiLyricPublicationGate.currentEpoch();
        lyricCleanupRefreshDispatcher.request(
                () -> context == latestSystemUiLyricLoadContext
                        && loadEpoch == systemUiLyricPublicationGate.currentEpoch()
                        && config.equals(lyricContentCleanupConfig)
                        && TextUtils.equals(packageName, currentLyricProviderPackage)
                        && TextUtils.equals(title, lastSystemUiSongName)
                        && TextUtils.equals(artist, lastSystemUiArtistName)
                        && TextUtils.equals(trackKey,
                                buildTrackKey(lastSystemUiSongName, lastSystemUiArtistName)),
                () -> {
                    if (context == null
                            || owner == null
                            || metadata == null
                            || !"onMetaDataChanged".equals(context.refreshMethod.getName())
                            || !TextUtils.equals(context.title, title)
                            || !TextUtils.equals(context.artist, artist)) return false;
                    try {
                        context.refreshMethod.invoke(owner, context.key, metadata);
                        return true;
                    } catch (Throwable error) {
                        warn(
                                LyricLogFormatter.Area.SETTINGS,
                                "content-cleanup-reload-failed",
                                "Could not reload current SystemUI lyric after cleanup change");
                        return false;
                    }
                },
                this::rebuildCurrentWordLyricModelForCleanup);
    }

    private void rebuildCurrentWordLyricModelForCleanup() {
        LyricInfoContract.Payload current = currentLyricProviderPayload;
        if (current == null || current.snapshotPositionMillis >= 0L
                || TextUtils.isEmpty(currentCleanupSnapshotRawLyric)) return;
        try {
            JSONObject object = new JSONObject();
            object.put(LyricInfoContract.JSON_SONG_NAME, current.songName);
            object.put(LyricInfoContract.JSON_ARTIST, current.artist);
            object.put(LyricInfoContract.JSON_ALBUM, current.album);
            object.put(LyricInfoContract.JSON_SONG_ID, current.songId);
            object.put(LyricInfoContract.JSON_LYRIC, currentCleanupSnapshotDisplayLyric);
            object.put(LyricInfoContract.JSON_RAW_LYRIC, currentCleanupSnapshotRawLyric);
            object.put(LyricInfoContract.JSON_TRANSLATION_LYRIC, current.translationLyric);
            object.put(LyricInfoContract.JSON_PROVIDER, current.provider);
            object.put(LyricInfoContract.JSON_TRACK_KEY, currentCleanupSnapshotTrackKey);
            object.put(LyricInfoContract.JSON_SESSION_GENERATION, current.sessionGeneration);
            object.put(LyricInfoContract.JSON_SOURCE, current.source);
            if (!TextUtils.isEmpty(current.lineMetadata)) {
                object.put(LyricInfoContract.JSON_LINE_METADATA, new org.json.JSONArray(current.lineMetadata));
            }
            LyricInfoContract.NormalizedPayload source =
                    LyricInfoContract.parseLyricInfo(object.toString());
            LyricInfoContract.NormalizedPayload cleaned = applyModuleContentCleanup(
                    source,
                    lastSystemUiSongName,
                    lastSystemUiArtistName,
                    false);
            cleaned = LyricInfoContract.normalizeOfficialLyricInfo(cleaned.lyricInfo);
            if (cleaned == null || cleaned.payload == null) return;
            long rebuildEpoch = systemUiLyricPublicationGate.beginLoad();
            synchronized (wordLyricModelCacheLock) {
                currentWordLyricModelSignature = "";
                cacheSystemUiLyricModelLocked(
                        null,
                        cleaned.payload,
                        source.payload,
                        rebuildEpoch,
                        currentLyricProviderPackage,
                        lastSystemUiSongName,
                        lastSystemUiArtistName);
            }
            redrawLyricRenderTargets(false, false);
        } catch (Throwable error) {
            warn(
                    LyricLogFormatter.Area.SETTINGS,
                    "content-cleanup-model-rebuild-failed",
                    "Could not rebuild current word lyric model after cleanup change");
        }
    }

    private void applyLyricUiStyleSettings(
            boolean scrollScale,
            boolean inactiveBlur,
            boolean lineTimedProgress,
            boolean translationProgress,
            boolean screenTimeoutEnabled,
            int screenTimeoutSeconds,
            boolean refreshViews) {
        int sanitizedScreenTimeoutSeconds =
                LyricUiSettings.sanitizeScreenTimeoutSeconds(screenTimeoutSeconds);
        boolean layoutChanged = lyricUiScrollScaleEnabled != scrollScale;
        boolean styleChanged = layoutChanged
                || lyricUiInactiveBlurEnabled != inactiveBlur
                || lyricUiLineTimedProgressEnabled != lineTimedProgress
                || lyricUiTranslationProgressEnabled != translationProgress;
        boolean screenTimeoutChanged =
                screenTimeoutSmartEnabled != screenTimeoutEnabled
                        || screenTimeoutCustomSeconds != sanitizedScreenTimeoutSeconds;
        boolean changed = styleChanged || screenTimeoutChanged;
        lyricUiScrollScaleEnabled = scrollScale;
        lyricUiInactiveBlurEnabled = inactiveBlur;
        lyricUiLineTimedProgressEnabled = lineTimedProgress;
        lyricUiTranslationProgressEnabled = translationProgress;
        screenTimeoutSmartEnabled = screenTimeoutEnabled;
        screenTimeoutCustomSeconds = sanitizedScreenTimeoutSeconds;
        officialLyricTextRenderer.setStyleOptions(
                scrollScale,
                inactiveBlur,
                lineTimedProgress,
                translationProgress);
        LyricUiConfig effectiveConfig = effectiveLyricUiConfig(lyricUiConfig);
        runtimeLyricUiConfig = effectiveConfig;
        officialLyricTextRenderer.setConfig(effectiveConfig);
        if (appleBackdropContrastActive) {
            refreshLockscreenBackdropContrast(true);
        }
        if (!ZhiBridgeRuntime.enabled() || !changed) {
            return;
        }
        if (screenTimeoutChanged) {
            resetScreenTimeoutKeepAwakeWindow();
            if (screenTimeoutSmartEnabled) {
                updateScreenTimeoutWakeLock(currentApplicationContext());
            } else {
                releaseScreenTimeoutWakeLock("disabled by user");
            }
        }
        if (layoutChanged) {
            resetOfficialRowScaleState();
        }
        info(BridgeDebugArea.PLAYER_SPECIAL, BridgeEvents.DETAIL, "Updated lyric UI style settings, scrollScale=" + scrollScale
                + ", inactiveBlur=" + inactiveBlur
                + ", lineTimedProgress=" + lineTimedProgress
                + ", translationProgress=" + translationProgress
                + ", screenTimeoutEnabled=" + screenTimeoutEnabled
                + ", screenTimeoutSeconds=" + sanitizedScreenTimeoutSeconds
                + ", alignment=" + lyricUiConfig.alignment);
        if (refreshViews && styleChanged) {
            redrawLyricRenderTargets(layoutChanged, layoutChanged);
        }
    }

    private void resetOfficialRowScaleState() {
        WordLyricModel model = currentWordLyricModel;
        if (model == null) {
            return;
        }
        for (WordLine line : model.lines) {
            line.rowVisualScaleInitialized = false;
            line.rowVisualScaleActiveIndex = Integer.MIN_VALUE;
            line.highlightExit.reset();
            line.wrappedWindow.reset();
            line.translationMarquee.reset();
            if (line.secondaryLine != null) {
                line.secondaryLine.wrappedWindow.reset();
                line.secondaryLine.translationMarquee.reset();
            }
        }
    }

    private boolean currentTranslationDefault() {
        return lyricUiConfig.defaultTranslationEnabled;
    }

    private String currentTranslationPreferencePackage() {
        return nullToEmpty(currentLyricProviderPackage);
    }

    private static String normalizeTranslationPreferencePackage(String packageName) {
        return TextUtils.isEmpty(packageName) ? "" : packageName;
    }

    private boolean defaultTranslationPreferenceValue(
            SharedPreferences preferences,
            String packageName) {
        String key = LyricUiSettings.translationDefaultKeyForPackage(
                normalizeTranslationPreferencePackage(packageName));
        boolean defaultValue = currentTranslationDefault();
        Boolean playerDefault = TextUtils.isEmpty(packageName) || !preferences.contains(key)
                ? null : preferences.getBoolean(key, defaultValue);
        return LyricTranslationPreferencePolicy.resolve(
                null, playerDefault, defaultValue);
    }

    private boolean userWantsTranslationButton(String packageName) {
        if (TextUtils.isEmpty(packageName)) {
            return defaultTranslationButtonEnabled();
        }
        Boolean cached = translationButtonEnabledByPackage.get(packageName);
        if (cached != null) {
            return cached;
        }
        Context context = currentApplicationContext();
        if (context == null) {
            return defaultTranslationButtonEnabled();
        }
        boolean enabled = context.getSharedPreferences(
                        TRANSLATION_PREFERENCES_NAME,
                        Context.MODE_PRIVATE)
                .getBoolean(
                        LyricUiSettings.translationButtonKeyForPackage(packageName),
                        defaultTranslationButtonEnabled());
        translationButtonEnabledByPackage.put(packageName, enabled);
        return enabled;
    }

    private boolean defaultTranslationButtonEnabled() {
        Context context = currentApplicationContext();
        if (context == null) {
            return true;
        }
        return LyricUiSettings.defaultTranslationButtonEnabled(
                context.getSharedPreferences(
                        TRANSLATION_PREFERENCES_NAME,
                        Context.MODE_PRIVATE));
    }

    private void handlePlayerTranslationSettingsChanged(Context context, Intent intent) {
        if (context == null || intent == null) return;
        Context appContext = context.getApplicationContext();
        if (appContext == null) appContext = context;
        SharedPreferences preferences = appContext.getSharedPreferences(
                TRANSLATION_PREFERENCES_NAME,
                Context.MODE_PRIVATE);
        String currentPackage = currentTranslationPreferencePackage();
        LyricAuxiliaryMode previousSelection = selectedAuxiliary(currentPackage);
        long revision = intent.getLongExtra(LyricUiSettings.EXTRA_CONFIG_REVISION, -1L);
        String source = nullToEmpty(intent.getStringExtra(
                LyricUiSettings.EXTRA_SETTINGS_SOURCE));
        boolean globalDefaultEnabled = intent.hasExtra(
                LyricUiSettings.EXTRA_DEFAULT_TRANSLATION_ENABLED)
                ? intent.getBooleanExtra(
                        LyricUiSettings.EXTRA_DEFAULT_TRANSLATION_ENABLED,
                        lyricUiConfig.defaultTranslationEnabled)
                : intent.getBooleanExtra(
                        LyricUiConfigCodec.DEFAULT_TRANSLATION,
                        lyricUiConfig.defaultTranslationEnabled);
        if (intent.hasExtra(LyricUiSettings.EXTRA_DEFAULT_TRANSLATION_BUTTON_ENABLED)) {
            preferences.edit()
                    .putBoolean(
                            LyricUiSettings.KEY_DEFAULT_TRANSLATION_BUTTON,
                            intent.getBooleanExtra(
                                    LyricUiSettings.EXTRA_DEFAULT_TRANSLATION_BUTTON_ENABLED,
                                    true))
                    .apply();
            translationButtonEnabledByPackage.clear();
        }
        LyricUiConfig previousConfig = lyricUiConfig;
        LyricUiConfig updatedConfig = LyricUiSettings.withGlobalTranslationDefault(
                previousConfig,
                globalDefaultEnabled);
        boolean globalDefaultChanged = updatedConfig.defaultTranslationEnabled
                != previousConfig.defaultTranslationEnabled;
        LyricUiConfigRepository.save(
                appContext.getSharedPreferences(
                        LyricUiSettings.PREFERENCES_NAME,
                        Context.MODE_PRIVATE),
                updatedConfig);
        lyricUiConfig = updatedConfig;
        LyricUiConfig effectiveUpdated = effectiveLyricUiConfig(updatedConfig);
        runtimeLyricUiConfig = effectiveUpdated;
        officialLyricTextRenderer.setConfig(effectiveUpdated);
        lyricUiStyleSettingsLoadedAtElapsedMs = SystemClock.elapsedRealtime();
        settingsInfo("Received player translation settings"
                + " | source=" + source
                + ", revision=" + revision
                + ", alignment=" + updatedConfig.alignment
                + ", previousAlignment=" + previousConfig.alignment
                + ", globalDefault=" + globalDefaultEnabled);
        LinkedHashSet<String> affectedPackages = new LinkedHashSet<>();
        SharedPreferences.Editor editor = preferences.edit();
        if (intent.getBooleanExtra(LyricUiSettings.EXTRA_REPLACE_PLAYER_TRANSLATION_SETTINGS, false)) {
            for (String key : preferences.getAll().keySet()) {
                if (LyricUiSettings.isPlayerTranslationDefaultKey(key)) {
                    editor.remove(key);
                    affectedPackages.add(key.substring(key.lastIndexOf("lyric_info_translation_default.")
                            + "lyric_info_translation_default.".length()));
                } else if (LyricUiSettings.isPlayerTranslationButtonKey(key)) {
                    editor.remove(key);
                }
            }
            translationButtonEnabledByPackage.clear();
        }
        if (intent.getBooleanExtra(LyricUiSettings.EXTRA_CLEAR_TRANSLATION_OVERRIDES, false)) {
            for (String key : preferences.getAll().keySet()) {
                if (LyricUiSettings.isTranslationOverrideKey(key)) editor.remove(key);
            }
            affectedPackages.addAll(auxiliaryChoices.keySet());
            affectedPackages.add(currentPackage);
            auxiliaryChoices.clear();
        }

        String[] packages = intent.getStringArrayExtra(
                LyricUiSettings.EXTRA_PLAYER_TRANSLATION_PACKAGES);
        boolean[] defaults = intent.getBooleanArrayExtra(
                LyricUiSettings.EXTRA_PLAYER_TRANSLATION_DEFAULTS);
        if (packages != null && defaults != null && packages.length == defaults.length) {
            int count = Math.min(packages.length, LyricUiSettings.MAX_PLAYER_TRANSLATION_PACKAGES);
            for (int i = 0; i < count; i++) {
                String packageName = nullToEmpty(packages[i]);
                if (!PlayerTranslationSettings.isTranslationSettingsTarget(packageName)) continue;
                editor.putBoolean(
                        LyricUiSettings.translationDefaultKeyForPackage(packageName),
                        defaults[i]);
                affectedPackages.add(packageName);
            }
        }

        String[] buttonPackages = intent.getStringArrayExtra(
                LyricUiSettings.EXTRA_TRANSLATION_BUTTON_PACKAGES);
        boolean[] buttonValues = intent.getBooleanArrayExtra(
                LyricUiSettings.EXTRA_TRANSLATION_BUTTON_VALUES);
        if (buttonPackages != null && buttonValues != null
                && buttonPackages.length == buttonValues.length) {
            int count = Math.min(buttonPackages.length, LyricUiSettings.MAX_PLAYER_TRANSLATION_PACKAGES);
            for (int i = 0; i < count; i++) {
                String packageName = nullToEmpty(buttonPackages[i]);
                if (!PlayerTranslationSettings.isTranslationSettingsTarget(packageName)) continue;
                editor.putBoolean(
                        LyricUiSettings.translationButtonKeyForPackage(packageName),
                        buttonValues[i]);
                translationButtonEnabledByPackage.put(packageName, buttonValues[i]);
            }
        }

        String[] clearPackages = intent.getStringArrayExtra(
                LyricUiSettings.EXTRA_CLEAR_TRANSLATION_PACKAGES);
        if (clearPackages != null) {
            int count = Math.min(clearPackages.length, LyricUiSettings.MAX_PLAYER_TRANSLATION_PACKAGES);
            for (int i = 0; i < count; i++) {
                String packageName = nullToEmpty(clearPackages[i]);
                if (!PlayerTranslationSettings.isTranslationSettingsTarget(packageName)) continue;
                LyricAuxiliaryMode.clear(editor, packageName);
                affectedPackages.add(packageName);
            }
        }
        editor.apply();
        reapplyCurrentTranslationButtonSetting();
        if (globalDefaultChanged) {
            affectedPackages.add(currentPackage);
        }
        for (String packageName : affectedPackages) auxiliaryChoices.remove(packageName);
        if (affectedPackages.contains(currentPackage) && previousSelection != selectedAuxiliary(currentPackage)) {
            applyAuxiliarySelection(false);
        }
        if (useHeaderTopLeftTranslationButton(appContext)) {
            mainHandler.post(headerTranslationButtonController::refreshAll);
        } else {
            requestOplusTranslationActionRebind(currentTranslationPreferencePackage());
        }
        infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.SETTINGS_APPLIED, "Updated player translation settings, players=" + affectedPackages.size()
                + ", cleared=" + (clearPackages == null ? 0 : clearPackages.length)
                + " | source=" + source
                + ", revision=" + revision
                + ", alignment=" + updatedConfig.alignment);
        sendSettingsApplyResult(intent, true, updatedConfig, "applied");
    }

    private void reapplyCurrentTranslationButtonSetting() {
        if (!ZhiBridgeRuntime.enabled()) return;
        if (useHeaderTopLeftTranslationButton(currentApplicationContext())) {
            mainHandler.post(this::refreshTranslationActionViewVisibility);
            return;
        }
        String packageName = currentTranslationPreferencePackage();
        WeakReference<Object> reference = latestTranslationMediaButtons.get(packageName);
        Object mediaButton = reference == null ? null : reference.get();
        if (reference != null && mediaButton == null) {
            latestTranslationMediaButtons.remove(packageName, reference);
        }
        if (mediaButton != null) {
            boolean wantsButton = isDeviceKeyguardLocked(currentApplicationContext())
                    && userWantsTranslationButton(packageName);
            boolean canOverride = PlayerTranslationTogglePolicy
                    .canOverrideFavoriteActionWithTranslation(
                            packageName, providerDeclaredTranslationTogglePackages);
            int translationCount = currentTranslationCountForAction();
            translationToggleActionBinder.applyTranslationToggle(
                    packageName, mediaButton,
                    wantsButton && PlayerTranslationTogglePolicy.shouldReplaceFavoriteActionWithTranslation(
                            canOverride, isCurrentLyricProviderPackage(packageName), translationCount, null),
                    wantsButton, currentLyricProviderPackage, translationCount, -1);
        }
        mainHandler.post(() -> {
            refreshTranslationActionViewVisibility();
            scheduleTranslationActionViewRecovery();
        });
    }

    @SuppressWarnings("deprecation")
    private void sendSettingsApplyResult(
            Intent intent,
            boolean applied,
            LyricUiConfig config,
            String reason) {
        if (intent == null) return;
        ResultReceiver receiver = intent.getParcelableExtra(LyricUiSettings.EXTRA_RESULT_RECEIVER);
        if (receiver == null) return;
        Bundle result = new Bundle();
        result.putBoolean(LyricUiSettings.RESULT_APPLIED, applied);
        result.putLong(
                LyricUiSettings.RESULT_CONFIG_REVISION,
                intent.getLongExtra(LyricUiSettings.EXTRA_CONFIG_REVISION, -1L));
        result.putInt(
                LyricUiSettings.RESULT_ALIGNMENT,
                config == null ? -1 : config.alignment);
        result.putString(LyricUiSettings.RESULT_PROCESS, logProcessName);
        result.putString(LyricUiSettings.RESULT_REASON, nullToEmpty(reason));
        try {
            receiver.send(
                    applied
                            ? LyricUiSettings.RESULT_SETTINGS_APPLIED
                            : LyricUiSettings.RESULT_SETTINGS_REJECTED,
                    result);
        } catch (Throwable throwable) {
            warn(
                    LyricLogFormatter.Area.SETTINGS,
                    "settings-ack-failed",
                    "Could not return settings acknowledgement"
                            + " | revision=" + result.getLong(
                            LyricUiSettings.RESULT_CONFIG_REVISION,
                            -1L)
                            + ", applied=" + applied
                            + ", error=" + throwable.getClass().getSimpleName());
        }
    }

    private void clearTranslationPreferenceOverrides(Context context, boolean enabled) {
        SharedPreferences preferences = context.getSharedPreferences(
                TRANSLATION_PREFERENCES_NAME,
                Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = preferences.edit();
        for (String key : preferences.getAll().keySet()) {
            if (LyricUiSettings.isTranslationOverrideKey(key)) {
                editor.remove(key);
            }
        }
        editor.apply();
        auxiliaryChoices.clear();
        applyAuxiliarySelection(false);
        info(BridgeDebugArea.PLAYER_SPECIAL, BridgeEvents.DETAIL, "Cleared player-specific translation preferences, defaultEnabled=" + enabled);
    }

    private void refreshLyricViewsAfterTranslationToggle(int generation) {
        refreshLyricViewsAfterTranslationToggle(generation, true);
    }

    private void requestSecondaryLyricLayoutRefresh() {
        synchronized (this) {
            if (secondaryLayoutRefreshPosted) return;
            secondaryLayoutRefreshPosted = true;
        }
        mainHandler.post(() -> {
            synchronized (LockscreenLyricsModule.this) {
                secondaryLayoutRefreshPosted = false;
            }
            refreshPendingNativeOverlapHandoffs();
            WordLyricModel model = currentWordLyricModel;
            if (model == null) return;
            long position = estimatePlaybackPositionMillis();
            int targetHint = resolveSecondaryTargetHint();
            int focusedIndex = resolveSecondaryLayoutFocusIndex(model, position, targetHint);
            int overlapIndex = model.overlapIndexAt(position);
            boolean animatedDots = isAnimatedWaitingDotsLayout();
            int waitingMask = waitingDotsActiveSignature(
                    model, focusedIndex, position, targetHint, animatedDots,
                    shouldSuppressSecondaryAndDotsForScrub());
            int secondaryMotionMode = officialLyricTextRenderer.uiConfig.secondaryMotionMode;
            boolean appleSecondaryMotion = LyricMotionPolicy.appleSecondaryMotion(secondaryMotionMode);
            boolean suppressSecondaryForScrub = shouldSuppressSecondaryAndDotsForScrub();
            if (!secondaryLayoutPumpPending
                    && secondaryLayoutModel == model && secondaryLayoutFocusIndex == focusedIndex
                    && secondaryLayoutSecondaryMotionMode == secondaryMotionMode
                    && secondaryLayoutVocalReady == (!suppressSecondaryForScrub && isSecondaryVocalReady(
                            model, focusedIndex, position, appleSecondaryMotion))
                    && secondaryLayoutOverlapIndex == overlapIndex
                    && secondaryLayoutOverlapVocalReady == (!suppressSecondaryForScrub && isSecondaryVocalReady(
                            model, overlapIndex, position, appleSecondaryMotion))
                    && secondaryLayoutPlaybackAdvancing == isSecondaryPlaybackAdvancing()
                    && secondaryLayoutMotionEnabled == shouldAnimateSecondaryLyricLayout()
                    && secondaryLayoutWaitingMask == waitingMask
                    && secondaryLayoutTargetHint == targetHint
                    && !hasDynamicRowLayoutMismatch(model, position)) return;
            secondaryLayoutPumpPending = false;
            // Focus progression keeps native scroll ownership; only explicit translation toggles
            // preserve the current center while changing all row heights.
            refreshLyricViewsAfterTranslationToggle(++translationLayoutGeneration, false);
        });
    }

    private int resolveSecondaryTargetHint() {
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (isEffectivelyVisible(recycler)) {
                return readLyricsRecyclerCurrentIndex(recycler);
            }
        }
        return lastLyricsRecyclerIndex;
    }

    private boolean isAnimatedWaitingDotsLayout() {
        return !isAodLowFrameRateLyricMode()
                && LyricMotionPolicy.animate(
                        runtimeLyricUiConfig == null ? LyricUiConfig.MOTION_APPLE : runtimeLyricUiConfig.motionMode,
                        false,
                        android.animation.ValueAnimator.areAnimatorsEnabled());
    }

    private static boolean hasWaitingDotsInModel(WordLyricModel model) {
        if (model == null || model.lines.isEmpty()) {
            return false;
        }
        for (int i = 0; i < model.lines.size(); i++) {
            WordLine line = model.lines.get(i);
            if (line != null && line.isWaitingDots) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasSecondaryVocalsInModel(WordLyricModel model) {
        if (model == null || model.lines.isEmpty()) {
            return false;
        }
        for (int i = 0; i < model.lines.size(); i++) {
            WordLine line = model.lines.get(i);
            if (line != null
                    && !line.isWaitingDots
                    && line.secondaryLine != null
                    && !TextUtils.isEmpty(line.secondaryLine.text)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasDynamicRowLayoutMismatch(WordLyricModel model, long position) {
        if (model == null) {
            return false;
        }
        return secondaryLayoutPumpPending
                || hasWaitingDotsLayoutMismatch(model, position)
                || hasSecondaryVocalLayoutMismatch(model, position);
    }

    private boolean hasSecondaryVocalLayoutMismatch(WordLyricModel model, long position) {
        if (model == null || !hasSecondaryVocalsInModel(model)) {
            return false;
        }
        int targetHint = resolveSecondaryTargetHint();
        int focusedIndex = resolveSecondaryLayoutFocusIndex(model, position, targetHint);
        boolean appleSecondaryMotion = LyricMotionPolicy.appleSecondaryMotion(
                officialLyricTextRenderer.uiConfig.secondaryMotionMode);
        long now = officialLyricTextRenderer.lyricAnimationTimeMillis();
        boolean suppressSecondaryForScrub = shouldSuppressSecondaryAndDotsForScrub();
        boolean pumpStalled = SystemClock.elapsedRealtime() - lastWaitingDotsAnimationPumpElapsedMs > 80L;
        for (int i = 0; i < model.lines.size(); i++) {
            WordLine line = model.lines.get(i);
            if (line == null
                    || line.isWaitingDots
                    || line.secondaryLine == null
                    || TextUtils.isEmpty(line.secondaryLine.text)) {
                continue;
            }
            boolean singing = i == focusedIndex || model.isSingingLine(i, position);
            float expected = !suppressSecondaryForScrub
                    && LyricSecondaryLayoutPolicy.isVocalVisible(
                            line, singing, position, appleSecondaryMotion) ? 1f : 0f;
            if (LyricSecondaryLayoutPolicy.hasSecondaryLayoutMismatch(
                    line.secondaryLayoutInitialized,
                    line.vocalLayout.target(),
                    expected,
                    line.vocalLayout.isRunning(now),
                    pumpStalled)) {
                return true;
            }
        }
        return hasStaleSecondaryVocalRecyclerGeometry(model);
    }

    private boolean hasStaleSecondaryVocalRecyclerGeometry(WordLyricModel model) {
        if (model == null || !hasSecondaryVocalsInModel(model)) {
            return false;
        }
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (!(recycler instanceof ViewGroup)
                    || !recycler.isAttachedToWindow()
                    || recycler.getHeight() <= 0) {
                continue;
            }
            boolean checkMeasuredPixels = recycler.isLaidOut() && !recycler.isLayoutRequested();
            ViewGroup group = (ViewGroup) recycler;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                int childPos = readRecyclerChildPosition(recycler, child);
                if (childPos < 0) {
                    continue;
                }
                if (isSecondaryVocalChildGeometryMismatch(
                        child, model.lineAtAdapterIndex(childPos), checkMeasuredPixels)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean resolveWaitingDotsTargetActive(
            WordLine line,
            int lineIndex,
            int focusedIndex,
            long position,
            int targetHint,
            boolean animatedDots) {
        return OfficialLyricViewportSupport.resolveWaitingDotsTargetActive(
                line, lineIndex, focusedIndex, position, targetHint, animatedDots);
    }

    private static int waitingDotsActiveSignature(
            WordLyricModel model,
            int focusedIndex,
            long position,
            int targetHint,
            boolean animatedDots,
            boolean suppressForScrub) {
        if (model == null || model.lines.isEmpty()) {
            return 0;
        }
        int sig = 17;
        for (int i = 0; i < model.lines.size(); i++) {
            WordLine line = model.lines.get(i);
            if (line != null && line.isWaitingDots) {
                boolean active = !suppressForScrub && resolveWaitingDotsTargetActive(
                        line, i, focusedIndex, position, targetHint, animatedDots);
                sig = 31 * sig + (active ? (i + 1) : -(i + 1));
            }
        }
        return sig;
    }

    private boolean hasWaitingDotsLayoutMismatch(WordLyricModel model, long position) {
        if (model == null) {
            return false;
        }
        int focusedIndex = resolveSecondaryLayoutFocusIndex(model, position);
        int targetHint = resolveSecondaryTargetHint();
        boolean animatedDots = isAnimatedWaitingDotsLayout();
        boolean suppressForScrub = shouldSuppressSecondaryAndDotsForScrub();
        int waitingMask = waitingDotsActiveSignature(
                model, focusedIndex, position, targetHint, animatedDots, suppressForScrub);
        if (secondaryLayoutModel != model || secondaryLayoutWaitingMask != waitingMask) {
            return true;
        }
        long now = officialLyricTextRenderer.lyricAnimationTimeMillis();
        boolean pumpStalled = SystemClock.elapsedRealtime() - lastWaitingDotsAnimationPumpElapsedMs > 80L;
        for (int i = 0; i < model.lines.size(); i++) {
            WordLine line = model.lines.get(i);
            if (line == null || !line.isWaitingDots) {
                continue;
            }
            float expected = !suppressForScrub && resolveWaitingDotsTargetActive(
                    line, i, focusedIndex, position, targetHint, animatedDots) ? 1f : 0f;
            if (!line.waitingDotsLayoutInitialized
                    || Math.abs(line.waitingDotsLayout.target() - expected) > 0.01f
                    || (line.waitingDotsLayout.isRunning(now) && pumpStalled)) {
                return true;
            }
        }
        return hasStaleWaitingDotsRecyclerGeometry(model);
    }

    private boolean isWaitingDotsChildGeometryMismatch(
            View recycler,
            View child,
            int childPos,
            WordLyricModel model,
            int itemCount,
            int normalSpacing,
            boolean requireLaidOut) {
        if (child == null || model == null || childPos < 0) {
            return false;
        }
        if (requireLaidOut && (!child.isLaidOut() || child.isLayoutRequested())) {
            return false;
        }
        WordLine line = model.lineAtAdapterIndex(childPos);
        if (line == null || !line.isWaitingDots) {
            return false;
        }
        float amount = officialLyricTextRenderer.waitingDotsLayoutAmount(line);
        TextView tv = findFirstTextView(child, new int[]{0});
        int expectedHeight = tv == null
                ? 0
                : Math.max(0, Math.round(
                        officialLyricTextRenderer.estimateExpandedWaitingDotsHeight(tv) * amount));
        if (Math.abs(child.getHeight() - expectedHeight) > 1) {
            return true;
        }
        boolean isLast = itemCount > 0 && childPos == itemCount - 1;
        if (!isLast && child.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            int actualBottom = ((ViewGroup.MarginLayoutParams) child.getLayoutParams()).bottomMargin;
            int expectedBottom = Math.round(normalSpacing * amount);
            if (Math.abs(actualBottom - expectedBottom) > 1) {
                return true;
            }
        }
        return false;
    }

    private boolean hasStaleWaitingDotsRecyclerGeometry(WordLyricModel model) {
        if (model == null || !hasWaitingDotsInModel(model)) {
            return false;
        }
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (!(recycler instanceof ViewGroup)
                    || !recycler.isAttachedToWindow()
                    || !recycler.isLaidOut()
                    || recycler.getHeight() <= 0
                    || recycler.isLayoutRequested()) {
                continue;
            }
            int itemCount = readLyricsRecyclerAdapterItemCount(recycler);
            int normalSpacing = resolveConfiguredOrNativeLineSpacingPx(recycler);
            ViewGroup group = (ViewGroup) recycler;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                int childPos = readRecyclerChildPosition(recycler, child);
                if (isWaitingDotsChildGeometryMismatch(
                        recycler, child, childPos, model, itemCount, normalSpacing, true)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void recordWaitingDotsSmoothOwned(View recycler, int targetPos) {
        if (recycler == null || targetPos < 0) {
            return;
        }
        long expiresAt = SystemClock.elapsedRealtime() + AppleLyricMotionPolicy.SCROLL_MS + 180L;
        synchronized (waitingDotsSmoothOwnedRecyclers) {
            waitingDotsSmoothOwnedRecyclers.put(recycler, new long[]{targetPos, expiresAt});
        }
    }

    private void clearWaitingDotsSmoothOwned(View recycler) {
        if (recycler == null) {
            return;
        }
        synchronized (waitingDotsSmoothOwnedRecyclers) {
            waitingDotsSmoothOwnedRecyclers.remove(recycler);
        }
    }

    private void clearAllWaitingDotsSmoothOwned() {
        synchronized (waitingDotsSmoothOwnedRecyclers) {
            waitingDotsSmoothOwnedRecyclers.clear();
        }
    }

    private boolean isWaitingDotsSmoothOwned(View recycler, int targetIndex) {
        if (recycler == null || targetIndex < 0 || isAodLowFrameRateLyricMode()) {
            return false;
        }
        synchronized (waitingDotsSmoothOwnedRecyclers) {
            long[] state = waitingDotsSmoothOwnedRecyclers.get(recycler);
            return state != null
                    && state[0] == targetIndex
                    && SystemClock.elapsedRealtime() <= state[1];
        }
    }

    private static boolean isRecyclerActivelySmoothScrolling(View recycler) {
        Object lm = invokeNoArgByName(recycler, "getLayoutManager");
        Object smooth = lm == null ? null : invokeNoArgByName(lm, "isSmoothScrolling");
        return Boolean.TRUE.equals(smooth);
    }

    private static int readRecyclerScrollState(View recycler) {
        return OfficialLyricViewportSupport.readRecyclerScrollState(recycler);
    }

    private static View findChildForAdapterPos(View recycler, int targetPos) {
        if (!(recycler instanceof ViewGroup) || targetPos < 0) {
            return null;
        }
        ViewGroup group = (ViewGroup) recycler;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (readRecyclerChildPosition(recycler, child) == targetPos) {
                return child;
            }
        }
        return null;
    }

    private static int readChildTopForAdapterPos(View recycler, int targetPos) {
        View child = findChildForAdapterPos(recycler, targetPos);
        return child == null ? Integer.MIN_VALUE : child.getTop();
    }

    private int resolveAnchorIndexForDotsReconcile(
            View recycler,
            WordLyricModel model,
            long position) {
        int officialIndex = readLyricsRecyclerCurrentIndex(recycler);
        if (officialIndex >= 0 && model != null) {
            WordLine officialLine = model.lineAtAdapterIndex(officialIndex);
            if (officialLine == null
                    || !officialLine.isWaitingDots
                    || LyricWaitingDotsPolicy.isInBreakWindow(officialLine, position)) {
                return officialIndex;
            }
        }
        if (model != null) {
            WordLine playbackLine = resolvePlaybackActiveLyricLine(model, position);
            int playbackIdx = model.adapterIndexOfLine(playbackLine);
            if (playbackIdx >= 0) {
                return playbackIdx;
            }
            return model.adapterIndexAt(position);
        }
        return officialIndex;
    }

    private boolean hasChangedWaitingDotsRowStrictlyAbove(
            View recycler,
            WordLyricModel model,
            int anchorIndex) {
        if (!(recycler instanceof ViewGroup) || model == null || anchorIndex <= 0) {
            return false;
        }
        int itemCount = readLyricsRecyclerAdapterItemCount(recycler);
        int normalSpacing = resolveConfiguredOrNativeLineSpacingPx(recycler);
        ViewGroup group = (ViewGroup) recycler;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            int childPos = readRecyclerChildPosition(recycler, child);
            if (childPos < 0 || childPos >= anchorIndex) {
                continue;
            }
            if (isWaitingDotsChildGeometryMismatch(
                    recycler, child, childPos, model, itemCount, normalSpacing, false)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasChangedDotsRowStrictlyAbove(
            View recycler,
            WordLyricModel model,
            int anchorIndex) {
        if (hasChangedWaitingDotsRowStrictlyAbove(recycler, model, anchorIndex)) {
            return true;
        }
        if (!(recycler instanceof ViewGroup) || model == null || anchorIndex <= 0) {
            return false;
        }
        long now = officialLyricTextRenderer.lyricAnimationTimeMillis();
        ViewGroup group = (ViewGroup) recycler;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            int childPos = readRecyclerChildPosition(recycler, child);
            if (childPos < 0 || childPos >= anchorIndex) {
                continue;
            }
            WordLine childLine = model.lineAtAdapterIndex(childPos);
            if (isSecondaryVocalChildGeometryMismatch(child, childLine, false)
                    || (childLine != null
                            && !childLine.isWaitingDots
                            && childLine.secondaryLine != null
                            && !TextUtils.isEmpty(childLine.secondaryLine.text)
                            && childLine.vocalLayout.isRunning(now))) {
                return true;
            }
        }
        return false;
    }

    private int resolveSecondaryLayoutFocusIndex(WordLyricModel model, long position) {
        return resolveSecondaryLayoutFocusIndex(model, position, -1);
    }

    private int resolveSecondaryLayoutFocusIndex(
            WordLyricModel model,
            long position,
            int officialIndexHint) {
        int officialIndex = officialIndexHint;
        if (officialIndex < 0) {
            View focusRecycler = null;
            for (View recycler : snapshotLyricsRecyclerViews()) {
                if (focusRecycler == null) focusRecycler = recycler;
                if (isEffectivelyVisible(recycler)) {
                    focusRecycler = recycler;
                    break;
                }
            }
            officialIndex = focusRecycler == null
                    ? lastLyricsRecyclerIndex : readLyricsRecyclerCurrentIndex(focusRecycler);
        }
        WordLine activeLine = resolveRecyclerVisualActiveLyricLine(model, position, officialIndex);
        return resolveOfficialScaleActiveIndex(model, activeLine, position, officialIndex);
    }

    private boolean prepareCurrentSecondaryLyricLayout(WordLyricModel model, boolean animate) {
        return prepareCurrentSecondaryLyricLayout(model, animate, resolveSecondaryTargetHint());
    }

    private boolean hasUnappliedSecondaryVocalHeight(WordLyricModel model) {
        if (model == null || !hasSecondaryVocalsInModel(model)) {
            return false;
        }
        long now = officialLyricTextRenderer.lyricAnimationTimeMillis();
        for (int i = 0; i < model.lines.size(); i++) {
            WordLine line = model.lines.get(i);
            if (line == null
                    || line.isWaitingDots
                    || line.secondaryLine == null
                    || TextUtils.isEmpty(line.secondaryLine.text)) {
                continue;
            }
            float desired = Math.max(0f, Math.min(1f, line.vocalLayout.value(now)));
            if (line.appliedSecondaryAmount < 0f
                    || Math.abs(desired - line.appliedSecondaryAmount) > 0.005f) {
                return true;
            }
        }
        return false;
    }

    private boolean prepareCurrentSecondaryLyricLayoutAndSchedulePump(
            WordLyricModel model,
            boolean animate,
            int targetHint) {
        return prepareCurrentSecondaryLyricLayoutAndSchedulePump(model, animate, targetHint, false);
    }

    private boolean prepareCurrentSecondaryLyricLayoutAndSchedulePump(
            WordLyricModel model,
            boolean animate,
            int targetHint,
            boolean forceAnimateHandoff) {
        boolean running = prepareCurrentSecondaryLyricLayout(
                model, animate, targetHint, forceAnimateHandoff);
        if (running || hasUnappliedSecondaryVocalHeight(model)) {
            if (forceAnimateHandoff) {
                scrubSecondaryHandoffForceAnimate = true;
            }
            secondaryLayoutPumpPending = true;
            requestSecondaryLyricLayoutRefresh();
        }
        return running;
    }

    private boolean prepareCurrentSecondaryLyricLayout(
            WordLyricModel model,
            boolean animate,
            int targetHint) {
        return prepareCurrentSecondaryLyricLayout(model, animate, targetHint, false);
    }

    private boolean prepareCurrentSecondaryLyricLayout(
            WordLyricModel model,
            boolean animate,
            int targetHint,
            boolean forceAnimateHandoff) {
        if (model == null) return false;
        applyAuxiliarySelection(false);
        long position = estimatePlaybackPositionMillis();
        int focusedIndex = resolveSecondaryLayoutFocusIndex(model, position, targetHint);
        int secondaryMotionMode = officialLyricTextRenderer.uiConfig.secondaryMotionMode;
        boolean appleSecondaryMotion = LyricMotionPolicy.appleSecondaryMotion(secondaryMotionMode);
        boolean suppressSecondaryForScrub = shouldSuppressSecondaryAndDotsForScrub();
        secondaryLayoutModel = model;
        secondaryLayoutFocusIndex = focusedIndex;
        secondaryLayoutSecondaryMotionMode = secondaryMotionMode;
        secondaryLayoutVocalReady = !suppressSecondaryForScrub && isSecondaryVocalReady(
                model, focusedIndex, position, appleSecondaryMotion);
        secondaryLayoutOverlapIndex = model.overlapIndexAt(position);
        secondaryLayoutOverlapVocalReady = !suppressSecondaryForScrub && isSecondaryVocalReady(
                model, secondaryLayoutOverlapIndex, position, appleSecondaryMotion);
        secondaryLayoutPlaybackAdvancing = isSecondaryPlaybackAdvancing();
        secondaryLayoutMotionEnabled = animate;
        secondaryLayoutTargetHint = targetHint;
        secondaryLayoutWaitingMask = waitingDotsActiveSignature(
                model, focusedIndex, position, targetHint, isAnimatedWaitingDotsLayout(),
                suppressSecondaryForScrub);
        return officialLyricTextRenderer.prepareSecondaryLayout(
                model, focusedIndex, position, animate, secondaryLayoutPlaybackAdvancing,
                targetHint, suppressSecondaryForScrub, forceAnimateHandoff);
    }

    private boolean isSecondaryVocalChildGeometryMismatch(
            View child,
            WordLine line,
            boolean checkMeasuredPixels) {
        if (child == null
                || line == null
                || line.isWaitingDots
                || line.secondaryLine == null
                || TextUtils.isEmpty(line.secondaryLine.text)
                || child.getVisibility() != View.VISIBLE) {
            return false;
        }
        TextView tv = findFirstTextView(child, new int[]{0});
        if (tv == null || tv.getWidth() <= 0) {
            return false;
        }
        int expectedHeight = officialLyricTextRenderer.peekSlotHeight(tv, line);
        if (expectedHeight <= 0) {
            return false;
        }
        int expectedItemHeight = computeItemViewTargetHeight(tv, child, expectedHeight, false);
        ViewGroup.LayoutParams tvLp = tv.getLayoutParams();
        if (tvLp != null && tvLp.height != expectedHeight) {
            return true;
        }
        if (child != tv) {
            ViewGroup.LayoutParams childLp = child.getLayoutParams();
            if (childLp != null && childLp.height != expectedItemHeight) {
                return true;
            }
        }
        if (!checkMeasuredPixels || !child.isLaidOut() || child.isLayoutRequested()) {
            return false;
        }
        return Math.abs(tv.getHeight() - expectedHeight) > 1
                || Math.abs(child.getHeight() - expectedItemHeight) > 1;
    }

    private static boolean isSecondaryVocalReady(
            WordLyricModel model,
            int focusedIndex,
            long position,
            boolean appleStyle) {
        return LyricSecondaryLayoutPolicy.isVocalReady(
                model == null ? null : model.lineAt(focusedIndex),
                position,
                appleStyle);
    }

    private boolean isSecondaryPlaybackAdvancing() {
        LyricInfoContract.Payload payload = currentLyricProviderPayload;
        return isLyricScrubbingNow()
                || (lastPlaybackIsPlaying && (payload == null || payload.snapshotPositionMillis < 0L));
    }

    private boolean shouldAnimateSecondaryLyricLayout() {
        if (!useLyricMotion()
                || SystemClock.elapsedRealtime() <= officialLyricDrawSuppressedUntilElapsedMs) return false;
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (isEffectivelyVisible(recycler)) return true;
        }
        return false;
    }

    private void refreshLyricViewsAfterTranslationToggle(int generation, boolean preserveAnchor) {
        if (!ZhiBridgeRuntime.enabled()) return;
        if (generation != translationLayoutGeneration) {
            return;
        }
        secondaryLayoutPumpPending = false;
        backgroundHost.stateChanged();
        boolean aod = isAodLowFrameRateLyricMode();
        if (aod) {
            officialLyricTextRenderer.finishTranslationLayoutChange();
        }
        boolean running = officialLyricTextRenderer.advanceTranslationLayoutAnimation();
        boolean forceScrubAnimate = scrubSecondaryHandoffForceAnimate;
        scrubSecondaryHandoffForceAnimate = false;
        running |= prepareCurrentSecondaryLyricLayout(
                currentWordLyricModel,
                shouldAnimateSecondaryLyricLayout(),
                resolveSecondaryTargetHint(),
                forceScrubAnimate);
        if (running) {
            lastWaitingDotsAnimationPumpElapsedMs = SystemClock.elapsedRealtime();
        }
        long position = estimatePlaybackPositionMillis();
        WordLyricModel model = currentWordLyricModel;
        for (View recycler : snapshotLyricsRecyclerViews()) {
            int targetIndex = readLyricsRecyclerCurrentIndex(recycler);
            LyricsRecyclerGeometry before = preserveAnchor && targetIndex >= 0
                    ? captureLyricsRecyclerGeometry(recycler, targetIndex)
                    : null;
            int anchorIndex = preserveAnchor
                    ? targetIndex
                    : resolveAnchorIndexForDotsReconcile(recycler, model, position);
            int scrollState = readRecyclerScrollState(recycler);
            boolean smoothScrolling = isRecyclerActivelySmoothScrolling(recycler);
            boolean scrubMotionActive = isLyricScrubMotionActive(recycler);
            boolean restoreDotsTop = !preserveAnchor
                    && !scrubMotionActive
                    && anchorIndex >= 0
                    && !isWaitingDotsSmoothOwned(recycler, anchorIndex)
                    && !smoothScrolling
                    && scrollState == 0
                    && hasChangedWaitingDotsRowStrictlyAbove(recycler, model, anchorIndex);
            int beforeAnchorTop = restoreDotsTop
                    ? readChildTopForAdapterPos(recycler, anchorIndex)
                    : Integer.MIN_VALUE;
            int driftAnchorIndex = (smoothScrolling || scrollState == 2)
                    ? targetIndex
                    : anchorIndex;
            boolean trackSecondaryDrift = !preserveAnchor
                    && !scrubMotionActive
                    && !restoreDotsTop
                    && !aod
                    && driftAnchorIndex >= 0
                    && scrollState != 1
                    && !isWaitingDotsSmoothOwned(recycler, driftAnchorIndex)
                    && hasSecondaryVocalsInModel(model);
            View driftAnchorChild = trackSecondaryDrift
                    ? findChildForAdapterPos(recycler, driftAnchorIndex)
                    : null;
            if (driftAnchorChild != null
                    && (!driftAnchorChild.isLaidOut() || driftAnchorChild.getHeight() <= 0)) {
                driftAnchorChild = null;
            }
            WordLine driftAnchorLine = driftAnchorChild == null || model == null
                    ? null
                    : model.lineAtAdapterIndex(driftAnchorIndex);
            boolean trackIdleMainTop = driftAnchorChild != null
                    && !smoothScrolling
                    && scrollState == 0
                    && driftAnchorLine != null
                    && !driftAnchorLine.isWaitingDots
                    && LyricSecondaryLayoutPolicy.isSecondaryAboveMain(driftAnchorLine);
            float beforeMainTop = trackIdleMainTop
                    ? readMainTopInChild(driftAnchorChild)
                    : Float.NaN;
            final int[] layoutDrift = driftAnchorChild == null ? null : new int[]{0};
            final View.OnLayoutChangeListener driftListener = driftAnchorChild == null
                    ? null
                    : (v, l, t, r, b, ol, ot, or, ob) -> {
                        if (ob - ot > 0) {
                            layoutDrift[0] += (t - ot);
                        }
                    };
            if (driftAnchorChild != null) {
                driftAnchorChild.addOnLayoutChangeListener(driftListener);
            }
            ensureLyricsRecyclerPositionPadding(recycler);
            boolean heightsChanged = applyVisibleLyricBlockHeights(recycler);
            if (heightsChanged) {
                recycler.requestLayout();
            }
            int idleMainTopDeltaPx = 0;
            if (trackIdleMainTop) {
                float afterMainTop = readMainTopInChild(driftAnchorChild);
                idleMainTopDeltaPx = LyricSecondaryLayoutPolicy.idleMainTopCorrectionPx(
                        runtimeAppearanceSettings.applePosition,
                        true,
                        beforeMainTop,
                        afterMainTop);
            }
            invalidateLyricsRecyclerDescendants(recycler);
            if (preserveAnchor && !aod
                    && before != null
                    && before.targetCenter != Integer.MIN_VALUE) {
                if (driftAnchorChild != null) {
                    driftAnchorChild.removeOnLayoutChangeListener(driftListener);
                }
                scheduleTranslationToggleAnchorRestore(
                        generation,
                        recycler,
                        targetIndex,
                        before.targetCenter);
            } else if (restoreDotsTop && beforeAnchorTop != Integer.MIN_VALUE) {
                if (driftAnchorChild != null) {
                    driftAnchorChild.removeOnLayoutChangeListener(driftListener);
                }
                scheduleWaitingDotsAnchorRestore(
                        generation,
                        recycler,
                        anchorIndex,
                        beforeAnchorTop);
            } else if (driftAnchorChild != null) {
                if (heightsChanged || idleMainTopDeltaPx != 0) {
                    scheduleSecondaryLayoutDriftRestore(
                            generation,
                            recycler,
                            driftAnchorChild,
                            driftAnchorIndex,
                            driftListener,
                            layoutDrift,
                            idleMainTopDeltaPx);
                } else {
                    driftAnchorChild.removeOnLayoutChangeListener(driftListener);
                }
            }
        }
        if (running && !aod && generation == translationLayoutGeneration) {
            lyricFrameScheduler.post(
                    () -> refreshLyricViewsAfterTranslationToggle(generation, preserveAnchor));
        }
    }

    private static float readMainTopInChild(View child) {
        TextView textView = findFirstTextView(child, new int[]{0});
        OfficialLyricTextRenderer.MainRowGeometry geometry =
                OfficialLyricTextRenderer.mainGeometry(textView);
        return geometry == null ? Float.NaN : geometry.top;
    }

    private void scheduleSecondaryLayoutDriftRestore(
            int generation,
            View recycler,
            View anchorChild,
            int anchorIndex,
            View.OnLayoutChangeListener driftListener,
            int[] layoutDrift,
            int idleMainTopDeltaPx) {
        WordLyricModel expectedModel = currentWordLyricModel;
        ViewTreeObserver observer = recycler.getViewTreeObserver();
        if (!observer.isAlive()) {
            anchorChild.removeOnLayoutChangeListener(driftListener);
            return;
        }
        observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                ViewTreeObserver current = recycler.getViewTreeObserver();
                if (current.isAlive()) {
                    current.removeOnPreDrawListener(this);
                }
                anchorChild.removeOnLayoutChangeListener(driftListener);
                if (!ZhiBridgeRuntime.enabled()
                        || currentWordLyricModel != expectedModel
                        || generation != translationLayoutGeneration
                        || !recycler.isAttachedToWindow()
                        || anchorChild.getParent() != recycler
                        || readRecyclerChildPosition(recycler, anchorChild) != anchorIndex
                        || isWaitingDotsSmoothOwned(recycler, anchorIndex)
                        || isLyricScrubMotionActive(recycler)
                        || isLyricScrubbingNow()
                        || readRecyclerScrollState(recycler) == 1) {
                    return true;
                }
                int correction = layoutDrift[0] + idleMainTopDeltaPx;
                int maximumCorrection = dp(recycler.getContext(), 180f);
                if (correction == 0 || Math.abs(correction) > maximumCorrection) {
                    return true;
                }
                recycler.scrollBy(0, correction);
                refreshAppleLyricCascadeIfActive(recycler);
                return true;
            }
        });
    }

    private void scheduleWaitingDotsAnchorRestore(
            int generation,
            View recycler,
            int anchorIndex,
            int desiredTop) {
        WordLyricModel expectedModel = currentWordLyricModel;
        ViewTreeObserver observer = recycler.getViewTreeObserver();
        if (!observer.isAlive()) {
            return;
        }
        observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                ViewTreeObserver current = recycler.getViewTreeObserver();
                if (current.isAlive()) {
                    current.removeOnPreDrawListener(this);
                }
                if (currentWordLyricModel != expectedModel) return true;
                restoreWaitingDotsAnchor(generation, recycler, anchorIndex, desiredTop);
                return true;
            }
        });
    }

    private void restoreWaitingDotsAnchor(
            int generation,
            View recycler,
            int anchorIndex,
            int desiredTop) {
        if (!ZhiBridgeRuntime.enabled()
                || generation != translationLayoutGeneration
                || recycler == null
                || !recycler.isAttachedToWindow()
                || isWaitingDotsSmoothOwned(recycler, anchorIndex)
                || isRecyclerActivelySmoothScrolling(recycler)
                || isLyricScrubMotionActive(recycler)
                || isLyricScrubbingNow()
                || readRecyclerScrollState(recycler) != 0) {
            return;
        }
        int afterTop = readChildTopForAdapterPos(recycler, anchorIndex);
        if (afterTop == Integer.MIN_VALUE) {
            return;
        }
        int correction = afterTop - desiredTop;
        int tolerance = dp(recycler.getContext(), 1f);
        int maximumCorrection = dp(recycler.getContext(), 180f);
        if (Math.abs(correction) <= tolerance || Math.abs(correction) > maximumCorrection) {
            return;
        }
        recycler.scrollBy(0, correction);
        refreshAppleLyricCascadeIfActive(recycler);
    }

    private void scheduleTranslationToggleAnchorRestore(
            int generation,
            View recycler,
            int targetIndex,
            int desiredCenter) {
        WordLyricModel expectedModel = currentWordLyricModel;
        ViewTreeObserver observer = recycler.getViewTreeObserver();
        if (!observer.isAlive()) {
            return;
        }
        observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                ViewTreeObserver current = recycler.getViewTreeObserver();
                if (current.isAlive()) {
                    current.removeOnPreDrawListener(this);
                }
                if (currentWordLyricModel != expectedModel) return true;
                restoreTranslationToggleAnchor(
                        generation,
                        recycler,
                        targetIndex,
                        desiredCenter);
                return true;
            }
        });
    }

    private void restoreTranslationToggleAnchor(
            int generation,
            View recycler,
            int targetIndex,
            int desiredCenter) {
        if (!ZhiBridgeRuntime.enabled() || generation != translationLayoutGeneration
                || recycler == null
                || !recycler.isAttachedToWindow()
                || isLyricScrubMotionActive(recycler)
                || isLyricScrubbingNow()
                || isAodLowFrameRateLyricMode()) {
            return;
        }
        LyricsRecyclerGeometry after = captureLyricsRecyclerGeometry(recycler, targetIndex);
        if (after.targetCenter == Integer.MIN_VALUE) {
            return;
        }
        int correction = after.targetCenter - desiredCenter;
        int tolerance = dp(recycler.getContext(), 1f);
        int maximumCorrection = dp(recycler.getContext(), 48f);
        if (Math.abs(correction) <= tolerance || Math.abs(correction) > maximumCorrection) {
            return;
        }
        recycler.scrollBy(0, correction);
    }

    private void redrawLyricRenderTargets(boolean requestLayout, boolean syncRecyclerHeights) {
        if (!ZhiBridgeRuntime.enabled()) return;
        for (View recycler : snapshotLyricsRecyclerViews()) {
            configureOfficialLyricScaleOwnership(recycler);
            if (syncRecyclerHeights) {
                applyVisibleLyricBlockHeights(recycler);
            }
            if (requestLayout) {
                recycler.requestLayout();
            }
            invalidateLyricsRecyclerDescendants(recycler);
            requestLyricAnimationFrame(recycler);
        }
        for (TextView textView : snapshotActiveTextViews()) {
            if (requestLayout) {
                textView.requestLayout();
            }
            textView.invalidate();
            requestLyricAnimationFrame(textView);
        }
        for (View root : snapshotLyricRootViews()) {
            if (requestLayout) {
                root.requestLayout();
            }
            root.invalidate();
            requestLyricAnimationFrame(root);
        }
    }

    private void installSystemUiWordLyricHooks(
            ClassLoader classLoader,
            SystemUiDexKitAdapter.Targets targets) {
        try {
            Method loadLyricInBg = targets.loadLyricInBg;
            loadLyricInBg.setAccessible(true);
            resolveOplusPlaybackStateRefreshMethod(loadLyricInBg.getDeclaringClass());
            hook(loadLyricInBg)
                    .setId(HOOK_ID_SYSTEMUI_LOAD_LYRIC)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(this::onSystemUiLoadLyricInBg);
            installKuWoArtworkSnapshotHook(loadLyricInBg.getDeclaringClass());
            installKuWoSeedlingArtworkHook(classLoader);
            installSystemUiArtworkDiagnosticsHook(classLoader);
            installKuWoCarLyricMetadataHook(loadLyricInBg.getDeclaringClass());
            installKuWoCarLyricLoadMetadataHook(
                    classLoader,
                    "com.android.systemui.media.controls.domain.pipeline.LegacyMediaDataManagerImpl");

            Method mediaDataToBundle = targets.mediaDataToBundle;
            mediaDataToBundle.setAccessible(true);
            hook(mediaDataToBundle)
                    .setId(HOOK_ID_SEEDLING_MEDIA_BUNDLE)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(ZhiBridgeRuntime.guard(this::onSeedlingMediaBundle, "onSeedlingMediaBundle"));

            Method onDraw = TextView.class.getDeclaredMethod("onDraw", Canvas.class);
            onDraw.setAccessible(true);
            hook(onDraw)
                    .setId(HOOK_ID_TEXTVIEW_ON_DRAW)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(this::onTextViewOnDraw);

            Method setText = TextView.class.getDeclaredMethod(
                    "setText",
                    CharSequence.class,
                    TextView.BufferType.class);
            setText.setAccessible(true);
            hook(setText)
                    .setId(HOOK_ID_TEXTVIEW_SET_TEXT)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(this::onTextViewSetText);

            Method onAttachedToWindow = View.class.getDeclaredMethod("onAttachedToWindow");
            onAttachedToWindow.setAccessible(true);
            hook(onAttachedToWindow)
                    .setId(HOOK_ID_VIEW_ON_ATTACHED)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(this::onViewAttachedToWindow);

            Method onDetachedFromWindow = View.class.getDeclaredMethod("onDetachedFromWindow");
            onDetachedFromWindow.setAccessible(true);
            hook(onDetachedFromWindow)
                    .setId(HOOK_ID_VIEW_ON_DETACHED)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(this::onViewDetachedFromWindow);

            Method setVisibility = View.class.getDeclaredMethod("setVisibility", int.class);
            setVisibility.setAccessible(true);
            hook(setVisibility)
                    .setId(HOOK_ID_VIEW_SET_VISIBILITY)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(this::onViewSetVisibility);

            Method dispatchWindowVisibility = View.class.getDeclaredMethod(
                    "dispatchWindowVisibilityChanged", int.class);
            dispatchWindowVisibility.setAccessible(true);
            hook(dispatchWindowVisibility)
                    .setId(HOOK_ID_VIEW_WINDOW_VISIBILITY)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(this::onViewWindowVisibilityChanged);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Method setRenderEffect = View.class.getDeclaredMethod(
                        "setRenderEffect", android.graphics.RenderEffect.class);
                setRenderEffect.setAccessible(true);
                hook(setRenderEffect)
                        .setId("zhicolor:view-set-render-effect")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(this::onViewSetRenderEffect);
            }

            Method setContentDescription = View.class.getDeclaredMethod(
                    "setContentDescription",
                    CharSequence.class);
            setContentDescription.setAccessible(true);
            hook(setContentDescription)
                    .setId(HOOK_ID_VIEW_SET_CONTENT_DESCRIPTION)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(ZhiBridgeRuntime.guard(this::onViewSetContentDescription, "onViewSetContentDescription"));

            Method setImageDrawable = ImageView.class.getDeclaredMethod(
                    "setImageDrawable",
                    Drawable.class);
            setImageDrawable.setAccessible(true);
            hook(setImageDrawable)
                    .setId(HOOK_ID_IMAGE_VIEW_SET_IMAGE_DRAWABLE)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(ZhiBridgeRuntime.guard(this::onImageViewSetImage, "onImageViewSetImage"));

            Method setImageBitmap = ImageView.class.getDeclaredMethod(
                    "setImageBitmap",
                    Bitmap.class);
            setImageBitmap.setAccessible(true);
            hook(setImageBitmap)
                    .setId(HOOK_ID_IMAGE_VIEW_SET_IMAGE_BITMAP)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(ZhiBridgeRuntime.guard(this::onImageViewSetImage, "onImageViewSetImage"));

            installLockscreenLyricCard(classLoader);
            tryInstallPluginClassLoaderConstructorHook(classLoader);
            tryInstallLyricsRecyclerViewHook(classLoader);
            tryInstallLockscreenImmersiveControlsHooks(classLoader);
            tryInstallLockscreenNotificationCapsuleHooks(classLoader);
            ensureScreenTimeoutReceiver(currentApplicationContext());
            infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED, "Hooked SystemUI official lyric hooks"
                    + (targets.resolvedByDexKit ? " via DexKit" : " via legacy fallback"));
        } catch (Throwable t) {
            error("Failed to hook SystemUI official lyric TextView draw hooks", t);
        }
    }

    /**
     * KuWo publishes its cover through an http artwork URI that ColorOS refuses to load and
     * a Bitmap lane that does not survive the MediaSession binder crossing, so every
     * metadata-driven MediaData rebuild resolves the artwork to null and the immersive card
     * falls back to the default solid-color art. Capture the last non-null same-track icon
     * seen at the common lookup point and hand it back when the metadata-derived lookup is
     * empty again. Real track changes miss the snapshot and keep native behavior.
     */
    private void installKuWoArtworkSnapshotHook(Class<?> ownerClass) {
        try {
            Method getArtwork = null;
            Class<?> current = ownerClass;
            while (current != null && getArtwork == null) {
                for (Method candidate : current.getDeclaredMethods()) {
                    if ("getArtWorkIconByMediaMetaData".equals(candidate.getName())
                            && (candidate.getParameterCount() == 2
                            || (candidate.getParameterCount() == 4
                            && candidate.getParameterTypes()[2] == android.os.UserHandle.class
                            && "kotlin.coroutines.Continuation".equals(candidate.getParameterTypes()[3].getName())))
                            && candidate.getParameterTypes()[0] == MediaMetadata.class
                            && candidate.getParameterTypes()[1] == String.class) {
                        getArtwork = candidate;
                        break;
                    }
                }
                current = current.getSuperclass();
            }
            if (getArtwork == null) {
                warn(
                        LyricLogFormatter.Area.SYSTEM_UI,
                        "lyric-policy",
                        "Skipped KuWo artwork snapshot hook:"
                                + " getArtWorkIconByMediaMetaData not found");
                return;
            }
            getArtwork.setAccessible(true);
            hook(getArtwork)
                    .setId(HOOK_ID_SYSTEMUI_ARTWORK_ICON)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(ZhiBridgeRuntime.guard(this::onSystemUiKuWoArtworkLookup, "onSystemUiKuWoArtworkLookup"));
            infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED, "Hooked SystemUI media-metadata artwork lookup for KuWo cover snapshot: "
                    + getArtwork.getDeclaringClass().getName());
        } catch (Throwable t) {
            warn(
                    LyricLogFormatter.Area.SYSTEM_UI,
                    "lyric-policy",
                    "Failed to hook KuWo artwork snapshot: " + t);
        }
    }

    private void installKuWoSeedlingArtworkHook(ClassLoader classLoader) {
        try {
            Class<?> dataClass = classLoader.loadClass(
                    "com.oplus.systemui.seedlingservice.mediaControl.SeedlingMediaData");
            Method setArtwork = dataClass.getDeclaredMethod(
                    "setArtworkIcon",
                    Icon.class);
            setArtwork.setAccessible(true);
            hook(setArtwork)
                    .setId(HOOK_ID_SYSTEMUI_SEEDLING_ARTWORK)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(ZhiBridgeRuntime.guard(this::onKuWoSeedlingArtworkChanged, "onKuWoSeedlingArtworkChanged"));
            infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED, "Hooked Seedling artwork for KuWo same-track cover repair");
        } catch (Throwable t) {
            warn(
                    LyricLogFormatter.Area.SYSTEM_UI,
                    "lyric-policy",
                    "Failed to hook Seedling artwork: " + t);
        }
    }

    private Object onKuWoSeedlingArtworkChanged(XposedInterface.Chain chain)
            throws Throwable {
        Object data = null;
        boolean traceLxArtwork = false;
        Object[] proceedArgs = null;
        try {
            data = chain.getThisObject();
            if (data != null && isLxSeedlingData(data)) {
                Object traceData = data;
                Icon incoming = chain.getArg(0) instanceof Icon ? (Icon) chain.getArg(0) : null;
                artworkProbe("SEEDLING_SET_IN", () -> ArtworkDiagnostics.describeSeedling(traceData)
                        + " | incoming=" + ArtworkDiagnostics.describeIcon(incoming));
                traceLxArtwork = true;
            } else if (data != null && isKuwoSeedlingData(data)) {
                String kuwoPackage = invokeStringGetter(data, "getPackageName");
                if (!ZhiBridgeRuntime.enabledFor(kuwoPackage)) {
                    return chain.proceed();
                }
                String title = invokeStringGetter(data, "getSong");
                String artist = invokeStringGetter(data, "getArtist");
                String trackKey = buildTrackKey(title, artist);
                Icon incoming = chain.getArg(0) instanceof Icon ? (Icon) chain.getArg(0) : null;
                Icon snapshot = peekKuWoArtworkSnapshot(trackKey);
                if (KuWoCoverPolicy.shouldRepairSeedlingArtwork(
                        isPlausibleKuWoCoverIcon(incoming),
                        trackKey,
                        buildTrackKey(lastSystemUiSongName, lastSystemUiArtistName),
                        snapshot != null)) {
                    long now = SystemClock.elapsedRealtime();
                    if (kuWoRuntime.takeSeedlingLog(now)) {
                        info(BridgeDebugArea.MEDIA, BridgeEvents.SESSION_REDUCED,
                                "Repaired Seedling album artwork from the same-track snapshot;"
                                        + " incoming=" + describeSeedlingIcon(incoming)
                                        + ", repaired=" + describeSeedlingIcon(snapshot));
                    }
                    proceedArgs = chain.getArgs().toArray(new Object[0]);
                    proceedArgs[0] = snapshot;
                }
            }
        } catch (Throwable t) {
            warn(
                    LyricLogFormatter.Area.SYSTEM_UI,
                    "lyric-policy",
                    "KuWo Seedling artwork repair failed: " + t);
        }
        Object result = HookProceed.once(chain, proceedArgs);
        if (traceLxArtwork && data != null) {
            Object tracedData = data;
            try {
                artworkProbe("SEEDLING_SET_OUT", () -> ArtworkDiagnostics.describeSeedling(tracedData));
            } catch (Throwable ignored) {
                // Diagnostics never own the host result.
            }
        }
        return result;
    }

    private static boolean isKuwoSeedlingData(Object data) {
        try {
            return KuWoMediaIdentityPolicy.isPlayerPackage(
                    invokeStringGetter(data, "getPackageName"));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isLxSeedlingData(Object data) {
        return data != null && isLxPlayerPackage(invokeStringGetter(data, "getPackageName"));
    }

    private void installSystemUiArtworkDiagnosticsHook(ClassLoader classLoader) {
        try {
            Class<?> loaderClass = classLoader.loadClass(
                    "com.oplus.systemui.media.seedling.client.loader.album.artwrok.UriArtworkLoader");
            Method load = null;
            for (Method candidate : loaderClass.getDeclaredMethods()) {
                if ("load".equals(candidate.getName()) && candidate.getParameterCount() == 3) {
                    load = candidate;
                    break;
                }
            }
            if (load == null) return;
            load.setAccessible(true);
            hook(load)
                    .setId(HOOK_ID_SYSTEMUI_ARTWORK_LOADER_PROBE)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(ZhiBridgeRuntime.guard(this::onSystemUiArtworkLoaderProbe, "onSystemUiArtworkLoaderProbe"));
            infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED,
                    "Hooked Seedling artwork loader diagnostics");
        } catch (Throwable t) {
            warn(LyricLogFormatter.Area.SYSTEM_UI, "artwork-probe",
                    "Failed to hook Seedling artwork loader diagnostics: " + t);
        }
    }

    private Object onSystemUiArtworkLoaderProbe(XposedInterface.Chain chain) throws Throwable {
        Object data = chain.getArg(2);
        String packageName = chain.getArg(0) instanceof String ? (String) chain.getArg(0) : "";
        if (!isLxPlayerPackage(packageName) && !isLxSeedlingData(data)) {
            return chain.proceed();
        }
        artworkProbe("LOADER_IN", () -> ArtworkDiagnostics.describeSeedling(data));
        Object result = chain.proceed();
        artworkProbe("LOADER_OUT", () -> ArtworkDiagnostics.describeLoaderResult(result)
                + " | " + ArtworkDiagnostics.describeSeedling(data));
        return result;
    }

    private static String invokeStringGetter(Object owner, String methodName) {
        if (owner == null) {
            return "";
        }
        try {
            Object value = owner.getClass()
                    .getMethod(methodName)
                    .invoke(owner);
            return value instanceof CharSequence ? value.toString() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String describeSeedlingIcon(Icon icon) {
        if (icon == null) {
            return "null";
        }
        Bitmap bitmap = extractIconBitmap(icon);
        return bitmap == null
                ? "icon"
                : bitmap.getWidth() + "x" + bitmap.getHeight()
                        + ":generation-" + bitmap.getGenerationId()
                        + ":identity-" + System.identityHashCode(bitmap);
    }

    private void installKuWoCarLyricMetadataHook(Class<?> ownerClass) {
        try {
            Method changed = null;
            Class<?> current = ownerClass;
            while (current != null && changed == null) {
                for (Method method : current.getDeclaredMethods()) {
                    if ("onMetaDataChanged".equals(method.getName())
                            && method.getParameterCount() == 2
                            && method.getParameterTypes()[0] == String.class
                            && method.getParameterTypes()[1] == MediaMetadata.class) {
                        changed = method;
                        break;
                    }
                }
                current = current.getSuperclass();
            }
            if (changed == null) {
                warn(
                        LyricLogFormatter.Area.SYSTEM_UI,
                        "lyric-policy",
                        "Skipped KuWo car-lyric metadata hook: onMetaDataChanged not found");
                return;
            }
            changed.setAccessible(true);
            hook(changed)
                    .setId(HOOK_ID_MEDIA_DATA_METADATA_CHANGED)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(this::onOplusMediaDataMetadataChanged);
            infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED, "Hooked OPlus media metadata changed for KuWo car-lyric identity: "
                    + changed.getDeclaringClass().getName());
        } catch (Throwable t) {
            warn(
                    LyricLogFormatter.Area.SYSTEM_UI,
                    "lyric-policy",
                    "Failed to hook KuWo car-lyric metadata identity: " + t);
        }
    }

    private static final Pattern VALID_PACKAGE_NAME_PATTERN =
            Pattern.compile("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+");

    static String extractPackageFromNotificationKey(String keyOrPackage) {
        if (keyOrPackage == null || keyOrPackage.isEmpty()) {
            return "";
        }
        String candidate = keyOrPackage.trim();
        int firstPipe = candidate.indexOf('|');
        if (firstPipe >= 0) {
            int secondPipe = candidate.indexOf('|', firstPipe + 1);
            candidate = secondPipe > firstPipe
                    ? candidate.substring(firstPipe + 1, secondPipe)
                    : candidate.substring(firstPipe + 1);
        }
        return VALID_PACKAGE_NAME_PATTERN.matcher(candidate).matches() ? candidate : "";
    }

    private Object onOplusMediaDataMetadataChanged(XposedInterface.Chain chain)
            throws Throwable {
        boolean bridgeEnabled = ZhiBridgeRuntime.enabled();
        boolean wantEmptyTitleFallback = ZhiBridgeRuntime.emptyTitleFallbackEnabled();
        if (!bridgeEnabled && !wantEmptyTitleFallback) {
            return chain.proceed();
        }
        rememberOplusMediaDataManager(chain.getThisObject());
        Object metadataArg = chain.getArg(1);
        if (!(metadataArg instanceof MediaMetadata)) {
            return chain.proceed();
        }
        String keyPkg = chain.getArg(0) instanceof String
                ? extractPackageFromNotificationKey((String) chain.getArg(0))
                : "";
        MediaMetadata metadata = (MediaMetadata) metadataArg;
        String incomingTitle = firstNonEmpty(
                getText(metadata, MediaMetadata.METADATA_KEY_TITLE),
                getText(metadata, MediaMetadata.METADATA_KEY_DISPLAY_TITLE));
        String incomingArtist = firstNonEmpty(
                getText(metadata, MediaMetadata.METADATA_KEY_ARTIST),
                getText(metadata, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE));
        if (bridgeEnabled
                && (keyPkg.isEmpty() || ZhiBridgeRuntime.enabledFor(keyPkg))
                && (keyPkg.isEmpty() || KuWoMediaIdentityPolicy.isPlayerPackage(keyPkg))
                && KuWoMediaIdentityPolicy.isCarLyricMetadataMutation(
                        lastSystemUiSongName,
                        lastSystemUiArtistName,
                        incomingTitle,
                        incomingArtist)) {
            MediaMetadata stable = buildMetadataWithStableSystemUiIdentity(
                    metadata,
                    lastSystemUiSongName,
                    lastSystemUiArtistName);
            Object[] args = chain.getArgs().toArray(new Object[0]);
            args[1] = stable;
            if (kuWoRuntime.takeCarLyricNormalizedLogOnce()) {
                info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Normalized KuWo car-lyric identity before media data update");
            }
            return chain.proceed(args);
        }
        if (wantEmptyTitleFallback) {
            LyricInfoContract.Payload providerPayload = currentLyricProviderPayload;
            String fallbackTitle = LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                    incomingTitle,
                    incomingArtist,
                    providerPayload == null ? "" : providerPayload.songName,
                    providerPayload == null ? "" : providerPayload.artist,
                    lastSystemUiSongName,
                    lastSystemUiArtistName);
            if (fallbackTitle != null) {
                MediaMetadata patched = buildMetadataWithFallbackTitle(metadata, fallbackTitle);
                Object[] args = chain.getArgs().toArray(new Object[0]);
                args[1] = patched;
                return chain.proceed(args);
            }
        }
        return chain.proceed();
    }

    private void installKuWoCarLyricLoadMetadataHook(
            ClassLoader classLoader,
            String className) {
        try {
            Context context = currentApplicationContext();
            Class<?> managerClass = classLoader.loadClass(className);
            Method loadMediaDataInBg = null;
            for (Method method : managerClass.getDeclaredMethods()) {
                if ((("loadMediaDataInBg".equals(method.getName()) && method.getParameterCount() == 4)
                        || ("loadMediaData".equals(method.getName()) && method.getParameterCount() == 5
                        && method.getParameterTypes()[4] == boolean.class))
                        && method.getParameterTypes()[0] == String.class
                        && method.getParameterTypes()[1] == StatusBarNotification.class
                        && method.getParameterTypes()[2] == String.class
                        && method.getParameterTypes()[3] == boolean.class) {
                    loadMediaDataInBg = method;
                    break;
                }
            }
            if (loadMediaDataInBg == null) {
                warn(
                        LyricLogFormatter.Area.SYSTEM_UI,
                        "lyric-policy",
                        "Skipped KuWo car-lyric load hook: loadMediaDataInBg not found");
                return;
            }
            loadMediaDataInBg.setAccessible(true);
            hook(loadMediaDataInBg)
                    .setId(HOOK_ID_MEDIA_DATA_LOAD_METADATA)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(this::onLegacyMediaDataLoad);
            infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED, "Hooked legacy media data loader for KuWo car-lyric identity: "
                    + managerClass.getName());
        } catch (Throwable t) {
            warn(
                    LyricLogFormatter.Area.SYSTEM_UI,
                    "lyric-policy",
                    "Failed to hook legacy media data loader: " + t);
        }
    }

    private Object onLegacyMediaDataLoad(XposedInterface.Chain chain) throws Throwable {
        boolean bridgeEnabled = ZhiBridgeRuntime.enabled();
        boolean wantEmptyTitleFallback = ZhiBridgeRuntime.emptyTitleFallbackEnabled();
        if (!bridgeEnabled && !wantEmptyTitleFallback) {
            return chain.proceed();
        }
        Object notificationArg = chain.getArg(1);
        if (!(notificationArg instanceof android.service.notification.StatusBarNotification)) {
            return chain.proceed();
        }
        android.service.notification.StatusBarNotification notification =
                (android.service.notification.StatusBarNotification) notificationArg;
        String pkg = notification.getPackageName();
        boolean isKuWo = KuWoMediaIdentityPolicy.isPlayerPackage(pkg);
        boolean kuWoEnabled = isKuWo && ZhiBridgeRuntime.enabledFor(pkg);
        boolean emptyTitleEligible = wantEmptyTitleFallback;
        if (!kuWoEnabled && !emptyTitleEligible) {
            return chain.proceed();
        }
        Notification nativeNotification = notification.getNotification();
        Bundle extras = nativeNotification.extras;
        MediaMetadata metadata = extras == null
                ? null
                : extras.getParcelable("android.mediaSession.metadata");
        if (kuWoEnabled) {
            Icon notificationCover = nativeNotification.getLargeIcon();
            if (notificationCover != null && isPlausibleKuWoCoverIcon(notificationCover)) {
                rememberKuWoArtworkSnapshots(metadata, notificationCover);
            }
        }
        if (metadata == null) {
            return chain.proceed();
        }
        String title = firstNonEmpty(
                getText(metadata, MediaMetadata.METADATA_KEY_TITLE),
                getText(metadata, MediaMetadata.METADATA_KEY_DISPLAY_TITLE));
        String artist = firstNonEmpty(
                getText(metadata, MediaMetadata.METADATA_KEY_ARTIST),
                getText(metadata, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE));
        if (kuWoEnabled && KuWoMediaIdentityPolicy.isCarLyricMetadataMutation(
                lastSystemUiSongName,
                lastSystemUiArtistName,
                title,
                artist)) {
            extras.putParcelable(
                    "android.mediaSession.metadata",
                    buildMetadataWithStableSystemUiIdentity(
                            metadata,
                            lastSystemUiSongName,
                            lastSystemUiArtistName));
            nativeNotification.extras = extras;
            if (kuWoRuntime.takeCarLyricNormalizedLogOnce()) {
                info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Normalized KuWo car-lyric identity before legacy media data load");
            }
            return chain.proceed();
        }
        if (metadata != null && emptyTitleEligible) {
            LyricInfoContract.Payload providerPayload = currentLyricProviderPayload;
            String fallbackTitle = LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                    title,
                    artist,
                    providerPayload == null ? "" : providerPayload.songName,
                    providerPayload == null ? "" : providerPayload.artist,
                    lastSystemUiSongName,
                    lastSystemUiArtistName);
            if (fallbackTitle != null) {
                extras.putParcelable(
                        "android.mediaSession.metadata",
                        buildMetadataWithFallbackTitle(metadata, fallbackTitle));
                nativeNotification.extras = extras;
            }
        }
        return chain.proceed();
    }

    private Object onSystemUiKuWoArtworkLookup(XposedInterface.Chain chain) throws Throwable {
        boolean kuwoLookup = false;
        MediaMetadata effectiveMetadata = null;
        Object[] proceedArgs = null;
        try {
            Object packageNameArg = chain.getArg(1);
            String packageName = packageNameArg instanceof String ? (String) packageNameArg : "";
            kuwoLookup = KuWoMediaIdentityPolicy.isPlayerPackage(packageName)
                    && ZhiBridgeRuntime.enabledFor(packageName);
            if (kuwoLookup && chain.getArg(0) instanceof MediaMetadata) {
                effectiveMetadata = (MediaMetadata) chain.getArg(0);
            }
            if (kuwoLookup && effectiveMetadata != null
                    && KuWoMediaIdentityPolicy.isCarLyricMetadataMutation(
                    lastSystemUiSongName,
                    lastSystemUiArtistName,
                    firstNonEmpty(
                            getText(effectiveMetadata, MediaMetadata.METADATA_KEY_TITLE),
                            getText(effectiveMetadata, MediaMetadata.METADATA_KEY_DISPLAY_TITLE)),
                    firstNonEmpty(
                            getText(effectiveMetadata, MediaMetadata.METADATA_KEY_ARTIST),
                            getText(effectiveMetadata, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)))) {
                effectiveMetadata = buildMetadataWithStableSystemUiIdentity(
                        effectiveMetadata,
                        lastSystemUiSongName,
                        lastSystemUiArtistName);
                proceedArgs = chain.getArgs().toArray(new Object[0]);
                proceedArgs[0] = effectiveMetadata;
            }
        } catch (Throwable t) {
            warn(
                    LyricLogFormatter.Area.SYSTEM_UI,
                    "lyric-policy",
                    "KuWo artwork snapshot preprocessing failed: " + t);
        }

        Object result = HookProceed.once(chain, proceedArgs);
        // A suspend getter's sentinel is owned by its continuation. Artwork publication is
        // also observed at Seedling.setArtworkIcon after asynchronous completion.
        if (chain.getExecutable().getParameterCount() == 4
                && result != null && !(result instanceof Icon)) return result;
        if (!kuwoLookup) {
            return result;
        }
        try {
            String trackKey = kuWoArtworkSnapshotKey(effectiveMetadata);
            if (TextUtils.isEmpty(trackKey)) {
                return result;
            }
            if (result instanceof Icon && isPlausibleKuWoCoverIcon((Icon) result)) {
                rememberKuWoArtworkSnapshots(effectiveMetadata, (Icon) result);
                return result;
            }
            Icon snapshot = peekKuWoArtworkSnapshot(trackKey);
            if (snapshot != null) {
                if (kuWoRuntime.takeArtworkRestoreLogOnce()) {
                    info(BridgeDebugArea.MEDIA, BridgeEvents.SESSION_REDUCED, "Restored KuWo album artwork from same-track snapshot after"
                            + (result == null ? " empty" : " implausible")
                            + " metadata lookup");
                }
                return snapshot;
            }
        } catch (Throwable t) {
            warn(
                    LyricLogFormatter.Area.SYSTEM_UI,
                    "lyric-policy",
                    "KuWo artwork snapshot handling failed: " + t);
        }
        return result;
    }

    private static String kuWoArtworkSnapshotKey(MediaMetadata metadata) {
        if (metadata == null) {
            return "";
        }
        return KuWoCoverPolicy.artworkSnapshotKey(
                metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID),
                buildTrackKey(
                        firstNonEmpty(
                                getText(metadata, MediaMetadata.METADATA_KEY_TITLE),
                                getText(metadata, MediaMetadata.METADATA_KEY_DISPLAY_TITLE)),
                        firstNonEmpty(
                                getText(metadata, MediaMetadata.METADATA_KEY_ARTIST),
                                getText(metadata, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE))));
    }

    private static boolean isPlausibleKuWoCoverIcon(Icon icon) {
        try {
            return KuWoCoverPolicy.isPlausibleCoverIconBitmap(extractIconBitmap(icon));
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static Bitmap extractIconBitmap(Icon icon) {
        try {
            android.content.Context context = currentApplicationContext();
            if (context != null) {
                Drawable drawable = icon.loadDrawable(context);
                if (drawable instanceof BitmapDrawable) {
                    return ((BitmapDrawable) drawable).getBitmap();
                }
            }
        } catch (Throwable ignored) {
            // Fall through to the framework-internal accessor below.
        }
        try {
            return (Bitmap) icon.getClass().getMethod("getBitmap").invoke(icon);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void rememberKuWoArtworkSnapshots(MediaMetadata metadata, Icon icon) {
        if (metadata == null || icon == null) {
            return;
        }
        kuWoRuntime.artwork().rememberKeys(
                kuWoArtworkSnapshotKey(metadata),
                buildTrackKey(
                        firstNonEmpty(
                                getText(metadata, MediaMetadata.METADATA_KEY_TITLE),
                                getText(metadata, MediaMetadata.METADATA_KEY_DISPLAY_TITLE)),
                        firstNonEmpty(
                                getText(metadata, MediaMetadata.METADATA_KEY_ARTIST),
                                getText(metadata, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE))),
                icon);
    }

    private Icon peekKuWoArtworkSnapshot(String trackKey) {
        return kuWoRuntime.artwork().peek(trackKey);
    }

    private void refreshLyricRenderingAfterModeChange(boolean active) {
        int generation = ++lyricModeRebindGeneration;
        cancelActiveLyricRefreshCallbacks(!active);
        if (lyricModeRebindRunnable != null) {
            mainHandler.removeCallbacks(lyricModeRebindRunnable);
        }

        Runnable refresh = () -> {
            if (generation != lyricModeRebindGeneration) {
                return;
            }
            // Mode changes only invalidate custom pixels. SystemUI owns the RecyclerView
            // transaction and its geometry; repeated requestLayout/height passes here used to
            // race the hidden-surface preparation performed during immersive-page cross-fades.
            for (View recycler : snapshotLyricsRecyclerViews()) {
                invalidateLyricsRecyclerDescendants(recycler);
                requestLyricAnimationFrame(recycler);
            }
            for (TextView textView : snapshotActiveTextViews()) {
                requestLyricAnimationFrame(textView);
            }
            for (View root : snapshotLyricRootViews()) {
                requestLyricAnimationFrame(root);
            }
            if (active) {
                scheduleActiveLyricRefresh(ACTIVE_LYRIC_FRAME_DELAY_MS);
            }
        };
        lyricModeRebindRunnable = refresh;
        mainHandler.post(refresh);
    }

    private static long resolveLyricGlowPosition(long position) {
        return OfficialLyricViewportSupport.resolveLyricGlowPosition(position);
    }

    private boolean activateSystemUiLyricModeFromSurface(String reason) {
        return activateSystemUiLyricModeFromSurface(reason, false, true);
    }

    private boolean activateSystemUiLyricModeFromVisibleTextView(
            TextView textView,
            View recycler,
            String reason) {
        if (textView == null
                || recycler == null
                || recycler.getVisibility() != View.VISIBLE
                || !isEffectivelyVisible(textView)) {
            return false;
        }
        rememberActiveTextViewReference(textView);
        return activateSystemUiLyricModeFromSurface(reason, true, true);
    }

    private boolean activateSystemUiLyricModeFromPendingDraw(
            TextView textView,
            View recycler,
            String reason) {
        if (!lyricSurfaceReactivationPending
                || textView == null
                || recycler == null
                || !textView.isAttachedToWindow()
                || !recycler.isAttachedToWindow()
                || recycler.getVisibility() != View.VISIBLE) {
            return false;
        }
        rememberActiveTextViewReference(textView);
        prepareLyricSurfaceFromPendingDraw(recycler, "pending-draw");
        View provisionalRecycler = lyricSurfaceProvisionalRecyclerView.get();
        long now = SystemClock.elapsedRealtime();
        if (provisionalRecycler != recycler
                || now >= lyricSurfaceProvisionalDrawUntilElapsedMs) {
            lyricSurfaceProvisionalRecyclerView = new WeakReference<>(recycler);
            lyricSurfaceProvisionalDrawUntilElapsedMs =
                    now + LYRIC_SURFACE_PROVISIONAL_DRAW_GRACE_MS;
        }
        return activateSystemUiLyricModeFromSurface(reason, true, false);
    }

    private boolean activateSystemUiLyricModeFromSurface(
            String reason,
            boolean confirmedLyricTextView,
            boolean settleSurfaceReactivation) {
        if (!ZhiBridgeRuntime.enabled()) return false;
        if ((currentWordLyricModel == null
                && !systemUiHasOfficialLyric
                && !lockscreenTrackLoadingPolicy.isLoading())
                || (!confirmedLyricTextView && !hasStableActiveLyricRefreshSurface())) {
            return false;
        }
        if (settleSurfaceReactivation && lyricSurfaceReactivationPending) {
            cancelLyricSurfaceReactivationCallbacks();
        }
        boolean changed = !systemUiLyricModeKeepAwakeActive;
        systemUiLyricModeKeepAwakeActive = true;
        screenTimeoutPausedByUserPresent = false;
        lastSystemUiLyricModeLogAt = SystemClock.elapsedRealtime();
        if (changed) {
            // Entering the page is not proof that every rebound row has a custom display list.
            // Keep any in-flight handoff until the bound surface is complete (or its existing
            // timeout expires) instead of exposing the first successfully drawn active row.
            maybeLogLyricModeKeepAwake(true);
            info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Observed active lyric surface from " + reason);
            refreshLyricRenderingAfterModeChange(true);
            mainHandler.post(this::refreshTranslationActionViewVisibility);
            mainHandler.postDelayed(() -> {
                discoverTranslationActionViewsNearRememberedLyrics();
                refreshTranslationActionViewVisibility();
            }, 960L);
        } else {
            scheduleActiveLyricRefresh(ACTIVE_LYRIC_FRAME_DELAY_MS);
        }
        if (lockscreenEntryTransition.isLoadingOrActive() || pendingEntryDotsHandoffModel != null) {
            runOnMainThread(this::syncAndTickLockscreenEntryDotsOverlaysOnMain);
        }
        Context immersiveContext = currentApplicationContext();
        immersiveControlsController.onLyricModeChanged(
                true,
                isDeviceKeyguardLocked(immersiveContext),
                currentPlayingForImmersive(),
                hasTimedLyricsForImmersive(null),
                immersiveContext);
        notificationCapsuleController.onLyricModeHintChanged(
                true, isDeviceKeyguardLocked(immersiveContext), immersiveContext);
        updateScreenTimeoutWakeLock(currentApplicationContext());
        return true;
    }

    private void deactivateSystemUiLyricModeAfterSurfaceHidden() {
        boolean changed = systemUiLyricModeKeepAwakeActive;
        systemUiLyricModeKeepAwakeActive = false;
        lockscreenTrackLoadingPolicy.clearWait();
        cancelLockscreenTrackLoadingCallbacksAndResetTransition();
        pauseLyricWakeTransitionIfHidden(null);
        lyricModeRebindGeneration++;
        if (lyricModeRebindRunnable != null) {
            mainHandler.removeCallbacks(lyricModeRebindRunnable);
            lyricModeRebindRunnable = null;
        }
        lastSystemUiLyricModeLogAt = SystemClock.elapsedRealtime();
        cancelActiveLyricRefreshCallbacks(true);
        if ((currentWordLyricModel == null && !systemUiHasOfficialLyric)
                || !hasAttachedLyricsRecyclerView()) {
            cancelLyricSurfaceReactivationCallbacks();
        }
        clearTrackedTranslationActionViews();
        clearScreenTimeoutLyricEvidence();
        if (changed) {
            info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Observed hidden lyric surface; stopping active lyric refresh");
            mainHandler.post(this::refreshTranslationActionViewVisibility);
        }
        if (!hasAttachedVisibleLyricsRecyclerView()) {
            Context immersiveContext = currentApplicationContext();
            immersiveControlsController.onLyricModeChanged(
                    false,
                    isDeviceKeyguardLocked(immersiveContext),
                    false,
                    false,
                    immersiveContext);
            notificationCapsuleController.onLyricModeHintChanged(
                    false, isDeviceKeyguardLocked(immersiveContext), immersiveContext);
        }
        updateScreenTimeoutWakeLock(currentApplicationContext());
    }

    private void runOnMainThread(Runnable task) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            mainHandler.post(task);
        }
    }

    private boolean canAnimateLockscreenEntryDots() {
        return runtimeLyricUiConfig.motionMode != LyricUiConfig.MOTION_OFF
                && !isAodLowFrameRateLyricMode()
                && android.animation.ValueAnimator.areAnimatorsEnabled();
    }

    private void cancelLockscreenTrackLoadingTimeout() {
        Runnable timeout = lockscreenTrackLoadingTimeoutRunnable;
        if (timeout != null) {
            mainHandler.removeCallbacks(timeout);
            lockscreenTrackLoadingTimeoutRunnable = null;
        }
    }

    private void cancelLockscreenEntryDotsFallback() {
        Runnable fallback = lockscreenEntryDotsFallbackRunnable;
        if (fallback != null) {
            mainHandler.removeCallbacks(fallback);
            lockscreenEntryDotsFallbackRunnable = null;
        }
    }

    private void cancelLockscreenTrackLoadingCallbacksAndResetTransition() {
        cancelLockscreenTrackLoadingTimeout();
        LockscreenLyricCard card = lockscreenLyricCard;
        if (card != null) card.release();
        pendingEntryDotsHandoffModel = null;
        clearPendingTrackSwitchDotOrigin();
        runOnMainThread(() -> {
            if (lockscreenTrackLoadingPolicy.isLoading() || pendingEntryDotsHandoffModel != null) {
                return;
            }
            cancelLockscreenEntryDotsFallback();
            cancelLockscreenEntryDotsTick();
            lockscreenMorphHasCachedTarget = false;
            lockscreenMorphTargetMissingSinceMs = -1L;
            lockscreenMorphHasLastDrawnSample = false;
            wasLockscreenDotsMorphing = false;
            lastSuppressedDotsRowIndex = -1;
            lockscreenEntryTransition.reset();
            removeAllLockscreenEntryDotsOverlaysOnMain();
        });
    }

    // Session metadata, the native loader and the outgoing card may arrive in any order.
    void onPlayerTrackChanged(String pkg, String title, String artist) {
        if (!systemUiLyricModeKeepAwakeActive || !ZhiBridgeRuntime.isCurrentPlayerPackage(pkg)
                || TrackIdentity.isBlankDisplayText(title)) return;
        String key = buildTrackKey(title, artist);
        if (key.equals(currentLyricObservedTrackKey) && currentLyricProviderPayload != null) return;
        beginLockscreenTrackWait(pkg, key, currentWordLyricModel, estimatePlaybackPositionMillis());
    }

    private void beginLockscreenTrackWait(
            String pkg, String key, WordLyricModel outgoingModel, long outgoingPosMs) {
        long deadline = lockscreenTrackLoadingPolicy.begin(
                pkg, key, systemUiLyricModeKeepAwakeActive, SystemClock.uptimeMillis());
        if (deadline == 0L) return;
        if (!isLyricScrubOrCommitActive()) {
            extendLyricTrackPositionResetGuard();
        }
        recordPendingTrackSwitchDotOrigin(outgoingModel, outgoingPosMs);
        LockscreenLyricCard card = lockscreenLyricCard;
        if (card != null) card.onTrackChanged();
        lastSystemUiLyricModeLogAt = SystemClock.elapsedRealtime();
        ZhiBridgeRuntime.beginLyricHandoff(key);
        scheduleLockscreenTrackLoadingTimeout(pkg, key, deadline);
        enterLockscreenLoadingDotsFromLoad(key, outgoingModel, outgoingPosMs);
    }

    private void scheduleLockscreenTrackLoadingTimeout(
            String packageName,
            String trackKey,
            long deadlineUptimeMs) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post(() -> scheduleLockscreenTrackLoadingTimeout(
                    packageName, trackKey, deadlineUptimeMs));
            return;
        }
        if (!lockscreenTrackLoadingPolicy.matchesDeadline(packageName, trackKey, deadlineUptimeMs)) {
            return;
        }
        cancelLockscreenTrackLoadingTimeout();
        Runnable runnable = () -> {
            long retryAt = lockscreenTrackLoadingPolicy.retryReadyPayload(
                    packageName, trackKey, deadlineUptimeMs, SystemClock.uptimeMillis(),
                    ZhiBridgeRuntime.isCurrentPlayerPackage(packageName)
                            && ZhiBridgeRuntime.hasCurrentPayload());
            if (retryAt != 0L) {
                scheduleLockscreenTrackLoadingTimeout(packageName, trackKey, retryAt);
                SystemUiMetadataPublisher.forceRepublishPackage(packageName);
                return;
            }
            if (!lockscreenTrackLoadingPolicy.onTimeoutFired(packageName, trackKey, deadlineUptimeMs)) {
                return;
            }
            String readyLyrics = ZhiBridgeRuntime.currentTrackLyrics(packageName, trackKey);
            if (readyLyrics != null) {
                LockscreenLyricCard card = lockscreenLyricCard;
                if (card != null) card.finish(packageName, trackKey, readyLyrics);
                completeLockscreenLoadingDotsWithoutWordModelOnMain();
            } else {
                cancelLockscreenTrackLoadingCallbacksAndResetTransition();
            }
        };
        lockscreenTrackLoadingTimeoutRunnable = runnable;
        long delayMs = Math.max(16L, deadlineUptimeMs - SystemClock.uptimeMillis());
        mainHandler.postDelayed(runnable, delayMs);
    }

    private void enterLockscreenLoadingDotsFromLoad(
            String trackKey,
            WordLyricModel outgoingModel,
            long outgoingPosMs) {
        final LyricTrackEntryTransition.DotSnapshot preCaptured =
                capturePreloadingDotOriginSnapshot(outgoingModel, outgoingPosMs);
        runOnMainThread(() -> enterLockscreenLoadingDotsOnMain(
                trackKey, outgoingModel, outgoingPosMs, preCaptured));
    }

    private void enterLockscreenLoadingDotsOnMain(
            String trackKey,
            WordLyricModel outgoingModel,
            long outgoingPosMs,
            LyricTrackEntryTransition.DotSnapshot preCaptured) {
        if (TextUtils.isEmpty(trackKey)
                || !trackKey.equals(lockscreenTrackLoadingPolicy.activeTrackKey())) {
            return;
        }
        cancelLockscreenEntryDotsFallback();
        pendingEntryDotsHandoffModel = null;
        lockscreenMorphTargetMissingSinceMs = -1L;
        lockscreenMorphHasCachedTarget = false;
        lockscreenMorphHasLastDrawnSample = false;
        LyricTrackEntryTransition.DotSnapshot origin = null;
        if (!lockscreenEntryTransition.isLoading()) {
            if (outgoingModel != null && captureVisibleLockscreenSlotDotsSnapshot(
                    outgoingModel, outgoingPosMs, lockscreenLoadingOriginScratch)) {
                origin = lockscreenLoadingOriginScratch;
                clearPendingTrackSwitchDotOrigin();
            } else if (preCaptured != null && preCaptured.valid) {
                copyDotSnapshot(preCaptured, lockscreenLoadingOriginScratch);
                origin = lockscreenLoadingOriginScratch;
                clearPendingTrackSwitchDotOrigin();
            } else if (consumeFreshPendingTrackSwitchDotOrigin(
                    SystemClock.elapsedRealtime(), lockscreenLoadingOriginScratch)) {
                origin = lockscreenLoadingOriginScratch;
            }
        }
        long nowMs = officialLyricTextRenderer.lyricAnimationTimeMillis();
        boolean animate = canAnimateLockscreenEntryDots();
        lockscreenEntryTransition.updateLoadingState(true, trackKey, nowMs, animate, origin);
        syncAndTickLockscreenEntryDotsOverlaysOnMain();
    }

    private void completeLockscreenLoadingDotsWithoutWordModelOnMain() {
        runOnMainThread(() -> {
            if (lockscreenTrackLoadingPolicy.isLoading() || currentWordLyricModel != null) return;
            cancelLockscreenEntryDotsFallback();
            pendingEntryDotsHandoffModel = null;
            if (!lockscreenEntryTransition.isLoading()) {
                return;
            }
            long nowMs = officialLyricTextRenderer.lyricAnimationTimeMillis();
            lockscreenEntryTransition.onLyricsArrived(
                    -1, nowMs, canAnimateLockscreenEntryDots(), null);
            syncAndTickLockscreenEntryDotsOverlaysOnMain();
        });
    }

    private void armPendingLockscreenEntryDotsHandoff(WordLyricModel model) {
        if (model == null || currentWordLyricModel != model
                || pendingEntryDotsHandoffModel != model) {
            return;
        }
        cancelLockscreenEntryDotsFallback();
        Runnable fallback = () -> {
            if (pendingEntryDotsHandoffModel != model) {
                return;
            }
            if (currentWordLyricModel == model) {
                tryConsumePendingLockscreenEntryDotsHandoffOnMain(null, model, true);
            } else {
                pendingEntryDotsHandoffModel = null;
                lockscreenEntryTransition.reset();
                removeAllLockscreenEntryDotsOverlaysOnMain();
            }
        };
        lockscreenEntryDotsFallbackRunnable = fallback;
        mainHandler.postDelayed(fallback, 1_200L);
        syncAndTickLockscreenEntryDotsOverlaysOnMain();
    }

    private void tryConsumePendingLockscreenEntryDotsHandoffAcrossRecyclers(WordLyricModel model) {
        if (model == null
                || pendingEntryDotsHandoffModel != model
                || pendingBrightLyricGeometryModel == model) {
            return;
        }
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler != null
                    && recycler.isAttachedToWindow()
                    && recycler.getVisibility() == View.VISIBLE
                    && recycler.getHeight() > 0
                    && hasBoundRecyclerChildForModel(recycler, model)) {
                maybeConsumePendingLockscreenEntryDotsHandoffOnRecycler(recycler, model);
                return;
            }
        }
        View standalone = standaloneImmersiveRecyclerRef.get();
        if (standalone != null
                && standalone.isAttachedToWindow()
                && standalone.getVisibility() == View.VISIBLE
                && standalone.getHeight() > 0
                && hasBoundRecyclerChildForModel(standalone, model)) {
            maybeConsumePendingLockscreenEntryDotsHandoffOnRecycler(standalone, model);
        }
    }

    private void maybeConsumePendingLockscreenEntryDotsHandoffOnRecycler(
            View recycler,
            WordLyricModel model) {
        if (model == null
                || pendingEntryDotsHandoffModel != model
                || pendingBrightLyricGeometryModel == model
                || currentWordLyricModel != model
                || recycler == null
                || !recycler.isAttachedToWindow()
                || recycler.getHeight() <= 0
                || !hasBoundRecyclerChildForModel(recycler, model)) {
            return;
        }
        tryConsumePendingLockscreenEntryDotsHandoffOnMain(recycler, model, false);
    }

    private void tryConsumePendingLockscreenEntryDotsHandoffOnMain(
            View recycler,
            WordLyricModel model,
            boolean forceCenterFadeFallback) {
        if (pendingEntryDotsHandoffModel != model) {
            return;
        }
        pendingEntryDotsHandoffModel = null;
        cancelLockscreenEntryDotsFallback();
        long nowMs = officialLyricTextRenderer.lyricAnimationTimeMillis();
        boolean canAnimate = canAnimateLockscreenEntryDots();
        long posMs = resolvePlaybackPositionForLockscreenEntryDots(model);
        WordLine introLine = null;
        if (!forceCenterFadeFallback && recycler != null && canAnimate) {
            introLine = resolveActiveLockscreenIntroDotsLine(
                    model, recycler, posMs, true);
            if (introLine != null && !recycler.isInLayout()) {
                applyVisibleLyricBlockHeights(recycler);
            }
        }
        int introRowIndex = introLine == null ? -1 : model.indexOfLine(introLine);
        LyricTrackEntryTransition.DotSnapshot liveOrigin =
                consumeFreshPendingTrackSwitchDotOrigin(
                        SystemClock.elapsedRealtime(), lockscreenHandoffOriginScratch)
                        ? lockscreenHandoffOriginScratch
                        : null;
        lockscreenMorphTargetMissingSinceMs = -1L;
        lockscreenMorphHasCachedTarget = false;
        lockscreenMorphHasLastDrawnSample = false;
        lockscreenEntryTransition.onLyricsArrived(introRowIndex, nowMs, canAnimate, liveOrigin);
        if (introLine != null && lockscreenEntryTransition.isMorphingToIntroRow()) {
            introLine.waitingDotsPreEntered = true;
        }
        if (!forceCenterFadeFallback && recycler != null && model != null && !isAodLowFrameRateLyricMode()) {
            maybeArmLockscreenTrackChangeEntrySpring(recycler, model);
        }
        syncAndTickLockscreenEntryDotsOverlaysOnMain();
    }

    private boolean isLyricsRecyclerFadingOut(View recycler) {
        if (recycler == null
                || !LyricsRecyclerFieldAccessor.isColorOs17Layout(recycler.getClass())) {
            return false;
        }
        Object phase = OfficialLyricViewportSupport.readFieldValue(recycler, "w");
        if (!(phase instanceof Enum<?>)) {
            return false;
        }
        Enum<?> enumPhase = (Enum<?>) phase;
        return enumPhase.ordinal() == 1 || "FADING_OUT".equals(enumPhase.name());
    }

    private boolean hasBoundRecyclerChildForModel(View recycler, WordLyricModel model) {
        if (!(recycler instanceof ViewGroup)
                || model == null
                || isLyricsRecyclerFadingOut(recycler)) {
            return false;
        }
        ViewGroup group = (ViewGroup) recycler;
        int adapterCount = readLyricsRecyclerAdapterItemCount(recycler);
        int expectedCount = !model.officialLines.isEmpty()
                ? model.officialLines.size()
                : model.lines.size();
        long posMs = resolvePlaybackPositionForLockscreenEntryDots(model);
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null) {
                continue;
            }
            TextView tv = OfficialLyricViewportSupport.findFirstTextView(child);
            if (tv == null || LyricTextSanitizer.isLoadingDotsMarker(tv.getText())) {
                continue;
            }
            int pos = OfficialLyricViewportSupport.readRecyclerChildPosition(recycler, child);
            if (LyricWaitingDotsPolicy.isWaitingDotsText(tv.getText())) {
                WordLine indexed = model.lineAtAdapterIndex(pos);
                if (indexed != null
                        && indexed.isWaitingDots
                        && (adapterCount <= 0 || adapterCount == expectedCount)) {
                    return true;
                }
                continue;
            }
            if (child.getHeight() <= 0) {
                continue;
            }
            String norm = normalizedTextOf(tv);
            if (TextUtils.isEmpty(norm)) {
                continue;
            }
            if (model.lineAtAdapterIndexMatchingText(pos, norm) != null) {
                return true;
            }
            if (!hasStrictOfficialAdapterSlot(model, pos)
                    && findLyricTextMatch(model, tv, norm, posMs).line != null) {
                return true;
            }
        }
        return false;
    }

    private static void copyDotSnapshot(
            LyricTrackEntryTransition.DotSnapshot src,
            LyricTrackEntryTransition.DotSnapshot dst) {
        if (src == null || dst == null) {
            return;
        }
        dst.valid = src.valid;
        dst.pivotX = src.pivotX;
        dst.centerY = src.centerY;
        dst.groupScale = src.groupScale;
        System.arraycopy(src.opacities, 0, dst.opacities, 0, LyricWaitingDotsPolicy.DOT_COUNT);
    }

    private static boolean copyValidSnapshot(
            LyricTrackEntryTransition.DotSnapshot src,
            LyricTrackEntryTransition.DotSnapshot dst) {
        if (src == null || !src.valid || dst == null) {
            return false;
        }
        copyDotSnapshot(src, dst);
        return true;
    }

    private static void copyDotsSample(
            LyricTrackEntryTransition.DotsSample src,
            LyricTrackEntryTransition.DotsSample dst) {
        if (src == null || dst == null) {
            return;
        }
        dst.visible = src.visible;
        dst.suppressTargetRowIndex = src.suppressTargetRowIndex;
        dst.pivotX = src.pivotX;
        dst.centerY = src.centerY;
        dst.groupScale = src.groupScale;
        System.arraycopy(src.opacities, 0, dst.opacities, 0, LyricWaitingDotsPolicy.DOT_COUNT);
    }

    private LyricTrackEntryTransition.DotSnapshot capturePreloadingDotOriginSnapshot(
            WordLyricModel outgoingModel,
            long outgoingPosMs) {
        if (lockscreenEntryTransition.isLoading() || outgoingModel == null) {
            return null;
        }
        LyricTrackEntryTransition.DotSnapshot captured = new LyricTrackEntryTransition.DotSnapshot();
        if (Looper.myLooper() == Looper.getMainLooper()) {
            captureVisibleLockscreenSlotDotsSnapshot(outgoingModel, outgoingPosMs, captured);
        }
        if (!captured.valid) {
            long now = SystemClock.elapsedRealtime();
            synchronized (lastRenderedSlotDotsLock) {
                if (lastRenderedSlotDotsModelRef.get() == outgoingModel
                        && lastRenderedSlotDotsSnapshot.valid
                        && now - lastRenderedSlotDotsAtElapsedMs <= 800L) {
                    copyDotSnapshot(lastRenderedSlotDotsSnapshot, captured);
                }
            }
        }
        if (!captured.valid) {
            long now = SystemClock.elapsedRealtime();
            synchronized (pendingTrackSwitchDotOriginLock) {
                if (pendingTrackSwitchDotOrigin.valid
                        && now - pendingTrackSwitchDotOriginAtElapsedMs <= 1_800L) {
                    copyDotSnapshot(pendingTrackSwitchDotOrigin, captured);
                }
            }
        }
        return captured.valid ? captured : null;
    }

    private void recordPendingTrackSwitchDotOrigin(
            WordLyricModel outgoingModel,
            long outgoingPosMs) {
        if (outgoingModel == null) {
            return;
        }
        LyricTrackEntryTransition.DotSnapshot captured = new LyricTrackEntryTransition.DotSnapshot();
        if (Looper.myLooper() == Looper.getMainLooper()) {
            captureVisibleLockscreenSlotDotsSnapshot(outgoingModel, outgoingPosMs, captured);
        }
        if (!captured.valid) {
            long now = SystemClock.elapsedRealtime();
            synchronized (lastRenderedSlotDotsLock) {
                if (lastRenderedSlotDotsModelRef.get() == outgoingModel
                        && lastRenderedSlotDotsSnapshot.valid
                        && now - lastRenderedSlotDotsAtElapsedMs <= 800L) {
                    copyDotSnapshot(lastRenderedSlotDotsSnapshot, captured);
                }
            }
        }
        if (captured.valid) {
            synchronized (pendingTrackSwitchDotOriginLock) {
                copyDotSnapshot(captured, pendingTrackSwitchDotOrigin);
                pendingTrackSwitchDotOriginAtElapsedMs = SystemClock.elapsedRealtime();
            }
        }
    }

    private boolean hasFreshPendingTrackSwitchDotOrigin(long now) {
        synchronized (pendingTrackSwitchDotOriginLock) {
            return pendingTrackSwitchDotOrigin.valid
                    && pendingTrackSwitchDotOriginAtElapsedMs > 0L
                    && now - pendingTrackSwitchDotOriginAtElapsedMs <= 1_800L;
        }
    }

    private boolean consumeFreshPendingTrackSwitchDotOrigin(
            long now,
            LyricTrackEntryTransition.DotSnapshot out) {
        if (out == null) {
            return false;
        }
        out.clear();
        synchronized (pendingTrackSwitchDotOriginLock) {
            boolean fresh = pendingTrackSwitchDotOrigin.valid
                    && pendingTrackSwitchDotOriginAtElapsedMs > 0L
                    && now - pendingTrackSwitchDotOriginAtElapsedMs <= 1_800L;
            if (fresh) {
                copyDotSnapshot(pendingTrackSwitchDotOrigin, out);
            }
            pendingTrackSwitchDotOrigin.clear();
            pendingTrackSwitchDotOriginAtElapsedMs = -1L;
            return fresh;
        }
    }

    private void clearPendingTrackSwitchDotOrigin() {
        synchronized (pendingTrackSwitchDotOriginLock) {
            pendingTrackSwitchDotOrigin.clear();
            pendingTrackSwitchDotOriginAtElapsedMs = -1L;
        }
    }

    private long resolvePlaybackPositionForLockscreenEntryDots(WordLyricModel model) {
        LyricInfoContract.Payload snapshot = currentLyricProviderPayload;
        if (snapshot != null && snapshot.snapshotPositionMillis >= 0L) {
            return snapshot.snapshotPositionMillis;
        }
        long now = SystemClock.elapsedRealtime();
        long base;
        synchronized (playbackClockLock) {
            base = rawBasePlaybackPositionMillis(now);
        }
        if (base < 0L) {
            return 0L;
        }
        long pos = estimatePlaybackPositionMillis();
        if (pos < 0L) {
            return 0L;
        }
        boolean resetGuardActive;
        synchronized (playbackClockLock) {
            resetGuardActive = lyricTrackPositionResetGuardUntilElapsedMs > now;
        }
        if (resetGuardActive
                && pos > 5_000L
                && !isLyricScrubOrCommitActive()
                && !isPostSeekGuardActive()) {
            return 0L;
        }
        return pos;
    }

    private boolean estimateLockscreenIntroDotsTargetGeometry(
            View recycler,
            WordLine line,
            int adapterIdx,
            long posMs,
            LyricTrackEntryTransition.DotSnapshot out) {
        if (out == null) {
            return false;
        }
        out.clear();
        if (recycler == null
                || line == null
                || !line.isWaitingDots
                || adapterIdx < 0
                || recycler.getWidth() <= 0
                || recycler.getHeight() <= 0) {
            return false;
        }
        int availW = Math.max(
                1, recycler.getWidth() - recycler.getPaddingLeft() - recycler.getPaddingRight());
        float mainSize = OfficialLyricViewportSupport.sp(
                recycler.getContext(),
                LyricUiLayoutPolicy.mainTextSizeSp(runtimeLyricUiConfig, true));
        float boundedSize = LyricWaitingDotsPolicy.boundedTextSize(mainSize, availW);
        int expandedH = Math.max(1, Math.round(LyricWaitingDotsPolicy.rowHeight(mainSize, 0f)));
        if (boundedSize <= 0f || expandedH <= 0) {
            return false;
        }
        int configured = runtimeLyricUiConfig == null
                ? LyricUiConfig.ALIGN_CENTER
                : runtimeLyricUiConfig.alignment;
        int resolvedAlignment = LyricSecondaryLayoutPolicy.alignment(
                configured, line.sourceAlignment);
        boolean rtl = recycler.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        boolean motionEnabled = LyricMotionPolicy.fullMotion(runtimeLyricUiConfig.motionMode)
                && !isAodLowFrameRateLyricMode()
                && android.animation.ValueAnimator.areAnimatorsEnabled();
        LyricWaitingDotsPolicy.DotFrameState dotState = LyricWaitingDotsPolicy.evaluateDots(
                line.timeMillis,
                line.endTimeMillis,
                posMs,
                motionEnabled,
                isSecondaryPlaybackAdvancing(),
                line.waitingDotsPreEntered);
        int desiredCenter = computeActiveLyricsRecyclerDesiredCenter(recycler, adapterIdx);
        float rowTop = recycler.getPaddingTop()
                + LyricPositionPolicy.scrollerTopOffsetPx(
                        runtimeAppearanceSettings.applePosition,
                        adapterIdx,
                        desiredCenter,
                        recycler.getPaddingTop(),
                        expandedH * 0.5f);
        out.valid = true;
        out.pivotX = LyricWaitingDotsPolicy.groupCenterX(
                resolvedAlignment,
                rtl,
                recycler.getPaddingLeft(),
                availW,
                boundedSize);
        out.centerY = rowTop + expandedH * 0.5f;
        out.groupScale = dotState.groupScale;
        System.arraycopy(
                dotState.opacities, 0, out.opacities, 0, LyricWaitingDotsPolicy.DOT_COUNT);
        return true;
    }

    private void invalidateLockscreenDotsRowOnRecycler(View recycler, int rowIndex) {
        if (recycler == null) {
            return;
        }
        WordLyricModel model = currentWordLyricModel;
        WordLine line = (model != null && rowIndex >= 0) ? model.lineAt(rowIndex) : null;
        if (line != null) {
            int adapterIdx = model.adapterIndexOfLine(line);
            View child = findChildForAdapterPos(recycler, adapterIdx);
            TextView tv = OfficialLyricViewportSupport.findFirstTextView(child);
            if (tv != null) {
                tv.invalidate();
                requestLyricAnimationFrame(tv);
                return;
            }
        }
        invalidateLyricsRecyclerDescendants(recycler);
    }

    private WordLine resolveActiveLockscreenIntroDotsLine(
            WordLyricModel model,
            View recycler,
            long posMs,
            boolean animatedDots) {
        if (model == null || model.lines.isEmpty()) {
            return null;
        }
        int anchorAdapterIndex = resolveAnchorIndexForDotsReconcile(recycler, model, posMs);
        WordLine anchorLine = model.lineAtAdapterIndex(anchorAdapterIndex);
        int anchorIndex = anchorLine == null ? -1 : model.indexOfLine(anchorLine);
        if (anchorLine != null
                && anchorLine.isWaitingDots
                && OfficialLyricViewportSupport.resolveWaitingDotsTargetActive(
                        anchorLine, anchorIndex, anchorIndex, posMs, anchorIndex, animatedDots)) {
            return anchorLine;
        }
        WordLine activeDots = LyricWaitingDotsPolicy.activeWaitingDotsLine(model, posMs);
        if (activeDots != null) {
            int idx = model.indexOfLine(activeDots);
            int focusedIdx = anchorIndex >= 0 ? anchorIndex : idx;
            if (idx >= 0
                    && OfficialLyricViewportSupport.resolveWaitingDotsTargetActive(
                            activeDots, idx, focusedIdx, posMs, focusedIdx, animatedDots)) {
                return activeDots;
            }
        }
        return null;
    }

    private WordLine resolveSuppressedLockscreenWaitingDotsLine(WordLyricModel model) {
        if (model == null || !lockscreenEntryTransition.isMorphingToIntroRow()) {
            return null;
        }
        int targetRowIndex = lockscreenEntryTransition.morphTargetRowIndex();
        return targetRowIndex >= 0 ? model.lineAt(targetRowIndex) : null;
    }

    private boolean captureVisibleLockscreenSlotDotsSnapshot(
            WordLyricModel model,
            long posMs,
            LyricTrackEntryTransition.DotSnapshot out) {
        out.clear();
        if (model == null) {
            return false;
        }
        WordLine activeDots = LyricWaitingDotsPolicy.activeWaitingDotsLine(model, posMs);
        if (activeDots == null) {
            return false;
        }
        int adapterIdx = model.adapterIndexOfLine(activeDots);
        if (adapterIdx < 0) {
            return false;
        }
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler == null
                    || !recycler.isAttachedToWindow()
                    || recycler.getVisibility() != View.VISIBLE
                    || recycler.getHeight() <= 0) {
                continue;
            }
            View child = findChildForAdapterPos(recycler, adapterIdx);
            if (child != null && resolveLockscreenRowWaitingDotsGeometry(
                    recycler, child, activeDots, posMs, true, true, out)) {
                return true;
            }
        }
        return false;
    }

    private boolean resolveLockscreenRowWaitingDotsGeometry(
            View recycler,
            View itemChild,
            WordLine line,
            long posMs,
            boolean requireInViewport,
            boolean requireVisibleOpacities,
            LyricTrackEntryTransition.DotSnapshot out) {
        if (out == null) {
            return false;
        }
        out.clear();
        if (recycler == null
                || itemChild == null
                || line == null
                || !line.isWaitingDots
                || itemChild.getWidth() <= 0
                || itemChild.getHeight() <= 0) {
            return false;
        }
        TextView textView = OfficialLyricViewportSupport.findFirstTextView(itemChild);
        if (textView == null || textView.getWidth() <= 0 || textView.getHeight() <= 0) {
            return false;
        }
        float offsetX = 0f;
        float offsetY = 0f;
        View cursor = textView;
        int hops = 0;
        while (cursor != null && cursor != recycler && hops++ < 6) {
            offsetX += cursor.getLeft() + cursor.getTranslationX();
            offsetY += cursor.getTop() + cursor.getTranslationY();
            if (!(cursor.getParent() instanceof View)) {
                return false;
            }
            cursor = (View) cursor.getParent();
        }
        if (cursor != recycler) {
            return false;
        }
        if (requireInViewport) {
            float topInRecycler = itemChild.getTop() + itemChild.getTranslationY();
            float bottomInRecycler = itemChild.getBottom() + itemChild.getTranslationY();
            if (bottomInRecycler <= 0f || topInRecycler >= recycler.getHeight()) {
                return false;
            }
        }
        int availW = Math.max(
                1, textView.getWidth() - textView.getPaddingLeft() - textView.getPaddingRight());
        int availH = Math.max(
                1, textView.getHeight() - textView.getPaddingTop() - textView.getPaddingBottom());
        float mainSize = OfficialLyricViewportSupport.sp(
                recycler.getContext(),
                LyricUiLayoutPolicy.mainTextSizeSp(runtimeLyricUiConfig, true));
        float boundedSize = LyricWaitingDotsPolicy.boundedTextSize(mainSize, availW);
        if (boundedSize <= 0f) {
            return false;
        }
        int resolvedAlignment = LyricSecondaryLayoutPolicy.alignment(
                resolveOfficialLyricAlignment(textView), line.sourceAlignment);
        boolean rtl = textView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        boolean motionEnabled = LyricMotionPolicy.fullMotion(runtimeLyricUiConfig.motionMode)
                && !isAodLowFrameRateLyricMode()
                && android.animation.ValueAnimator.areAnimatorsEnabled();
        LyricWaitingDotsPolicy.DotFrameState dotState = LyricWaitingDotsPolicy.evaluateDots(
                line.timeMillis,
                line.endTimeMillis,
                posMs,
                motionEnabled,
                isSecondaryPlaybackAdvancing(),
                line.waitingDotsPreEntered);
        if (requireVisibleOpacities && !dotState.anyVisible) {
            return false;
        }
        out.valid = true;
        out.pivotX = LyricWaitingDotsPolicy.groupCenterX(
                resolvedAlignment,
                rtl,
                offsetX + textView.getPaddingLeft(),
                availW,
                boundedSize);
        out.centerY = offsetY + textView.getPaddingTop() + availH * 0.5f;
        out.groupScale = dotState.groupScale;
        System.arraycopy(
                dotState.opacities, 0, out.opacities, 0, LyricWaitingDotsPolicy.DOT_COUNT);
        return true;
    }

    private boolean sampleLockscreenEntryDotsForRecycler(
            View recycler,
            LyricTrackEntryTransition.DotsSample out) {
        if (out == null) {
            return false;
        }
        out.clear();
        if (recycler == null
                || !recycler.isAttachedToWindow()
                || recycler.getVisibility() != View.VISIBLE
                || recycler.getWidth() <= 0
                || recycler.getHeight() <= 0) {
            return false;
        }
        int padLeft = recycler.getPaddingLeft();
        int padTop = recycler.getPaddingTop();
        int contentW = Math.max(1, recycler.getWidth() - padLeft - recycler.getPaddingRight());
        int contentH = Math.max(1, recycler.getHeight() - padTop - recycler.getPaddingBottom());
        float centerX = padLeft + contentW * 0.5f;
        float centerY = padTop + contentH * 0.5f;
        // AOD and disabled animations only get one draw. The animated first frame has zero alpha.
        if (!canAnimateLockscreenEntryDots()) {
            if (!lockscreenEntryTransition.isLoading()) return false;
            out.visible = true;
            out.pivotX = centerX;
            out.centerY = centerY;
            out.groupScale = LyricTrackEntryTransition.LOADING_BASE_SCALE;
            java.util.Arrays.fill(out.opacities, 0.42f);
            return true;
        }
        float targetPivotX = centerX;
        float targetCenterY = centerY;
        float targetGroupScale = 1f;
        for (int i = 0; i < lockscreenTargetDotOpacitiesScratch.length; i++) {
            lockscreenTargetDotOpacitiesScratch[i] = 0f;
        }
        long nowMs = officialLyricTextRenderer.lyricAnimationTimeMillis();
        if (lockscreenEntryTransition.isMorphingToIntroRow()) {
            WordLyricModel model = currentWordLyricModel;
            WordLine targetLine = model == null
                    ? null
                    : model.lineAt(lockscreenEntryTransition.morphTargetRowIndex());
            long posMs = resolvePlaybackPositionForLockscreenEntryDots(model);
            int targetAdapterIdx = (model != null && targetLine != null)
                    ? model.adapterIndexOfLine(targetLine)
                    : -1;
            View targetChild = targetAdapterIdx < 0
                    ? null
                    : findChildForAdapterPos(recycler, targetAdapterIdx);
            if (targetLine != null
                    && targetChild != null
                    && resolveLockscreenRowWaitingDotsGeometry(
                            recycler,
                            targetChild,
                            targetLine,
                            posMs,
                            false,
                            false,
                            lockscreenTargetDotsScratch)) {
                lockscreenMorphTargetMissingSinceMs = -1L;
                copyDotSnapshot(lockscreenTargetDotsScratch, lockscreenMorphLastTarget);
                lockscreenMorphHasCachedTarget = true;
                targetPivotX = lockscreenTargetDotsScratch.pivotX;
                targetCenterY = lockscreenTargetDotsScratch.centerY;
                targetGroupScale = lockscreenTargetDotsScratch.groupScale;
                System.arraycopy(
                        lockscreenTargetDotsScratch.opacities,
                        0,
                        lockscreenTargetDotOpacitiesScratch,
                        0,
                        LyricWaitingDotsPolicy.DOT_COUNT);
            } else {
                if (lockscreenMorphTargetMissingSinceMs < 0L) {
                    lockscreenMorphTargetMissingSinceMs = nowMs;
                }
                long missingMs = Math.max(0L, nowMs - lockscreenMorphTargetMissingSinceMs);
                boolean abortMorph = OfficialLyricBlurPolicy.shouldAbortMissingMorphTarget(
                        targetLine != null,
                        posMs,
                        targetLine == null ? 0L : targetLine.endTimeMillis,
                        missingMs,
                        OfficialLyricBlurPolicy.MORPH_TARGET_MISS_GRACE_MS);
                boolean estimated = !abortMorph && (estimateLockscreenIntroDotsTargetGeometry(
                        recycler, targetLine, targetAdapterIdx, posMs, lockscreenTargetDotsScratch)
                        || (lockscreenMorphHasCachedTarget
                                && copyValidSnapshot(lockscreenMorphLastTarget, lockscreenTargetDotsScratch)));
                if (estimated) {
                    targetPivotX = lockscreenTargetDotsScratch.pivotX;
                    targetCenterY = lockscreenTargetDotsScratch.centerY;
                    targetGroupScale = lockscreenTargetDotsScratch.groupScale;
                    System.arraycopy(
                            lockscreenTargetDotsScratch.opacities,
                            0,
                            lockscreenTargetDotOpacitiesScratch,
                            0,
                            LyricWaitingDotsPolicy.DOT_COUNT);
                } else {
                    lockscreenMorphTargetMissingSinceMs = -1L;
                    lockscreenMorphHasCachedTarget = false;
                    lockscreenEntryTransition.onLyricsArrived(
                            -1, nowMs, canAnimateLockscreenEntryDots(), null);
                }
            }
        }
        boolean motionApple = LyricMotionPolicy.appleMotion(runtimeLyricUiConfig.motionMode);
        return lockscreenEntryTransition.sampleDotsOverlay(
                nowMs,
                centerX,
                centerY,
                targetPivotX,
                targetCenterY,
                targetGroupScale,
                lockscreenTargetDotOpacitiesScratch,
                motionApple,
                out);
    }

    private LockscreenEntryDotsDrawable ensureLockscreenEntryDotsOverlayOnMain(View recycler) {
        LockscreenEntryDotsDrawable existing = lockscreenEntryDotsOverlays.get(recycler);
        if (existing == null) {
            existing = new LockscreenEntryDotsDrawable(recycler);
            lockscreenEntryDotsOverlays.put(recycler, existing);
            recycler.getOverlay().add(existing);
        }
        syncLockscreenEntryDotsOverlayBounds(recycler);
        return existing;
    }

    private void syncLockscreenEntryDotsOverlayBounds(View recycler) {
        if (recycler == null) {
            return;
        }
        LockscreenEntryDotsDrawable overlay = lockscreenEntryDotsOverlays.get(recycler);
        if (overlay != null) {
            overlay.setBounds(0, 0, Math.max(0, recycler.getWidth()), Math.max(0, recycler.getHeight()));
        }
    }

    private void removeLockscreenEntryDotsOverlayOnMain(View recycler) {
        if (recycler == null) {
            return;
        }
        LockscreenEntryDotsDrawable overlay = lockscreenEntryDotsOverlays.remove(recycler);
        if (overlay != null) {
            recycler.getOverlay().remove(overlay);
            recycler.invalidate();
        }
    }

    private void removeAllLockscreenEntryDotsOverlaysOnMain() {
        if (lockscreenEntryDotsOverlays.isEmpty()) {
            return;
        }
        ArrayList<View> targets = new ArrayList<>(lockscreenEntryDotsOverlays.keySet());
        for (View recycler : targets) {
            removeLockscreenEntryDotsOverlayOnMain(recycler);
        }
        lockscreenEntryDotsOverlays.clear();
    }

    private void syncAndTickLockscreenEntryDotsOverlaysOnMain() {
        tickLockscreenEntryDotsOverlays();
    }

    private void scheduleLockscreenEntryDotsTick() {
        if (lockscreenEntryDotsTickPosted || !canAnimateLockscreenEntryDots()) {
            return;
        }
        if (!lockscreenEntryTransition.isLoadingOrActive() && pendingEntryDotsHandoffModel == null) {
            return;
        }
        lockscreenEntryDotsTickPosted = true;
        lyricFrameScheduler.post(lockscreenEntryDotsTickRunnable);
    }

    private void cancelLockscreenEntryDotsTick() {
        if (lockscreenEntryDotsTickPosted) {
            lockscreenEntryDotsTickPosted = false;
            lyricFrameScheduler.cancel(lockscreenEntryDotsTickRunnable);
        }
        if (lockscreenEntryDotsHiddenRetryRunnable != null) {
            mainHandler.removeCallbacks(lockscreenEntryDotsHiddenRetryRunnable);
            lockscreenEntryDotsHiddenRetryRunnable = null;
        }
        lockscreenEntryDotsHiddenRetryCount = 0;
    }

    private void tickLockscreenEntryDotsOverlays() {
        lockscreenEntryDotsTickPosted = false;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post(this::tickLockscreenEntryDotsOverlays);
            return;
        }
        if (!canAnimateLockscreenEntryDots() && !lockscreenEntryTransition.isLoading()) {
            lockscreenEntryTransition.reset();
        }
        WordLyricModel pendingModel = pendingEntryDotsHandoffModel;
        if (pendingModel != null && pendingModel == currentWordLyricModel) {
            tryConsumePendingLockscreenEntryDotsHandoffAcrossRecyclers(pendingModel);
        }
        boolean nowMorphing = lockscreenEntryTransition.isMorphingToIntroRow();
        int nowMorphRow = nowMorphing ? lockscreenEntryTransition.morphTargetRowIndex() : -1;
        if (wasLockscreenDotsMorphing
                && (!nowMorphing || nowMorphRow != lastSuppressedDotsRowIndex)) {
            for (View recycler : snapshotLyricsRecyclerViews()) {
                invalidateLockscreenDotsRowOnRecycler(recycler, lastSuppressedDotsRowIndex);
            }
            lockscreenMorphHasLastDrawnSample = false;
        }
        wasLockscreenDotsMorphing = nowMorphing;
        lastSuppressedDotsRowIndex = nowMorphRow;
        if (!lockscreenEntryTransition.isLoadingOrActive() && pendingEntryDotsHandoffModel == null) {
            removeAllLockscreenEntryDotsOverlaysOnMain();
            cancelLockscreenEntryDotsTick();
            return;
        }
        ArrayList<View> recyclers = snapshotLyricsRecyclerViews();
        View standalone = standaloneImmersiveRecyclerRef.get();
        if (recyclers.isEmpty()
                && standalone != null
                && standalone.isAttachedToWindow()
                && ZhiBridgeRuntime.active()) {
            recyclers.add(standalone);
        }
        for (View recycler : recyclers) {
            if (recycler != null && recycler.isAttachedToWindow() && recycler.isShown()) {
                LockscreenEntryDotsDrawable drawable = ensureLockscreenEntryDotsOverlayOnMain(recycler);
                drawable.invalidateSelf();
                recycler.invalidate();
            } else if (recycler != null) {
                removeLockscreenEntryDotsOverlayOnMain(recycler);
            }
        }
        if (!lockscreenEntryDotsOverlays.isEmpty()) {
            ArrayList<View> tracked = new ArrayList<>(lockscreenEntryDotsOverlays.keySet());
            for (View trackedRecycler : tracked) {
                if (trackedRecycler == null
                        || !trackedRecycler.isAttachedToWindow()
                        || !trackedRecycler.isShown()) {
                    removeLockscreenEntryDotsOverlayOnMain(trackedRecycler);
                }
            }
        }
        if (!lockscreenEntryDotsOverlays.isEmpty()) {
            lockscreenEntryDotsHiddenRetryCount = 0;
            if (lockscreenEntryDotsHiddenRetryRunnable != null) {
                mainHandler.removeCallbacks(lockscreenEntryDotsHiddenRetryRunnable);
                lockscreenEntryDotsHiddenRetryRunnable = null;
            }
            scheduleLockscreenEntryDotsTick();
        } else if ((lockscreenEntryTransition.isLoadingOrActive() || pendingEntryDotsHandoffModel != null)
                && hasAttachedLyricsRecyclerView()
                && systemUiLyricModeKeepAwakeActive
                && lockscreenEntryDotsHiddenRetryCount < 20) {
            lockscreenEntryDotsHiddenRetryCount++;
            if (lockscreenEntryDotsHiddenRetryRunnable == null) {
                lockscreenEntryDotsHiddenRetryRunnable = this::tickLockscreenEntryDotsOverlays;
            } else {
                mainHandler.removeCallbacks(lockscreenEntryDotsHiddenRetryRunnable);
            }
            mainHandler.postDelayed(lockscreenEntryDotsHiddenRetryRunnable, 100L);
        }
    }

    private final class LockscreenEntryDotsDrawable extends Drawable {
        private final WeakReference<View> recyclerRef;
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        LockscreenEntryDotsDrawable(View recycler) {
            this.recyclerRef = new WeakReference<>(recycler);
            this.dotPaint.setStyle(Paint.Style.FILL);
        }

        @Override
        public void draw(Canvas canvas) {
            View recycler = recyclerRef.get();
            if (recycler == null
                    || !recycler.isAttachedToWindow()
                    || recycler.getVisibility() != View.VISIBLE
                    || recycler.getWidth() <= 0
                    || recycler.getHeight() <= 0) {
                return;
            }
            boolean wasMorphing = lockscreenEntryTransition.isMorphingToIntroRow();
            int prevMorphRow = lockscreenEntryTransition.morphTargetRowIndex();
            boolean sampledVisible = sampleLockscreenEntryDotsForRecycler(
                    recycler, lockscreenEntryDotsSampleScratch)
                    && lockscreenEntryDotsSampleScratch.visible;
            if (sampledVisible && wasMorphing && lockscreenEntryTransition.isMorphingToIntroRow()) {
                copyDotsSample(lockscreenEntryDotsSampleScratch, lockscreenMorphLastDrawnSample);
                lockscreenMorphHasLastDrawnSample = true;
            } else if (!sampledVisible && wasMorphing && !lockscreenEntryTransition.isMorphingToIntroRow()) {
                mainHandler.post(() -> {
                    invalidateLockscreenDotsRowOnRecycler(recycler, prevMorphRow);
                    tickLockscreenEntryDotsOverlays();
                });
                if (lockscreenMorphHasLastDrawnSample && lockscreenMorphLastDrawnSample.visible) {
                    copyDotsSample(lockscreenMorphLastDrawnSample, lockscreenEntryDotsSampleScratch);
                    lockscreenMorphHasLastDrawnSample = false;
                    sampledVisible = true;
                }
            }
            if (!sampledVisible) {
                return;
            }
            float availWidth = Math.max(
                    1f,
                    recycler.getWidth() - recycler.getPaddingLeft() - recycler.getPaddingRight());
            float mainSize = OfficialLyricViewportSupport.sp(
                    recycler.getContext(),
                    LyricUiLayoutPolicy.mainTextSizeSp(runtimeLyricUiConfig, true));
            float boundedSize = LyricWaitingDotsPolicy.boundedTextSize(mainSize, availWidth);
            if (boundedSize <= 0f) {
                return;
            }
            float radius = boundedSize * (LyricWaitingDotsPolicy.DOT_DIAMETER_EM * 0.5f);
            float pitch = boundedSize * LyricWaitingDotsPolicy.DOT_PITCH_EM;
            sampleLockscreenColorCrossfadeIfRunning();
            int activeRgb = officialLyricTextRenderer.activeDotColorArgb() & 0x00FFFFFF;
            int activeAlphaByte = LyricVisualAlphaPolicy.activeAlpha(runtimeLyricUiConfig);
            boolean rtl = recycler.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            int save = canvas.save();
            try {
                canvas.scale(
                        lockscreenEntryDotsSampleScratch.groupScale,
                        lockscreenEntryDotsSampleScratch.groupScale,
                        lockscreenEntryDotsSampleScratch.pivotX,
                        lockscreenEntryDotsSampleScratch.centerY);
                for (int i = 0; i < LyricWaitingDotsPolicy.DOT_COUNT; i++) {
                    float opacity = Math.max(
                            0f, Math.min(1f, lockscreenEntryDotsSampleScratch.opacities[i]));
                    if (opacity <= 0.002f) {
                        continue;
                    }
                    int visualOrder = rtl ? (LyricWaitingDotsPolicy.DOT_COUNT - 1 - i) : i;
                    float cx = lockscreenEntryDotsSampleScratch.pivotX
                            + (visualOrder - (LyricWaitingDotsPolicy.DOT_COUNT - 1) * 0.5f) * pitch;
                    int alpha = Math.max(0, Math.min(255, Math.round(activeAlphaByte * opacity)));
                    if (alpha <= 0) {
                        continue;
                    }
                    dotPaint.setColor((alpha << 24) | activeRgb);
                    canvas.drawCircle(cx, lockscreenEntryDotsSampleScratch.centerY, radius, dotPaint);
                }
            } finally {
                canvas.restoreToCount(save);
            }
        }

        @Override
        public void setAlpha(int alpha) {
            dotPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter colorFilter) {
            dotPaint.setColorFilter(colorFilter);
        }

        @Override
        @Deprecated
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private boolean retainLyricModeForTransientSurfaceMiss(String reason) {
        long now = SystemClock.elapsedRealtime();
        long elapsedSinceSurfaceSignal = lastSystemUiLyricModeLogAt <= 0L
                ? -1L
                : now - lastSystemUiLyricModeLogAt;
        boolean retain = LockscreenIntegrationPolicy
                .shouldRetainLyricModeForTransientSurfaceMiss(
                        systemUiLyricModeKeepAwakeActive,
                        currentWordLyricModel != null || lockscreenTrackLoadingPolicy.isLoading()
                                || pendingEntryDotsHandoffModel != null,
                        lyricSurfaceReactivationPending,
                        elapsedSinceSurfaceSignal,
                        LYRIC_SURFACE_PROVISIONAL_DRAW_GRACE_MS);
        if (!retain) {
            return false;
        }
        scheduleActiveLyricRefresh(ACTIVE_LYRIC_RETRY_DELAY_MS);
        if (now - lastTransientLyricSurfaceMissLogAt >= 500L) {
            lastTransientLyricSurfaceMissLogAt = now;
            info(BridgeDebugArea.AOD, BridgeEvents.SURFACE_STATE_CHANGED, "Deferred lyric surface deactivation during transient visibility miss"
                    + ", reason=" + reason
                    + ", recyclerAttached=" + hasAttachedLyricsRecyclerView()
                    + ", reactivationPending=" + lyricSurfaceReactivationPending
                    + ", elapsedSinceSurfaceSignal=" + elapsedSinceSurfaceSignal);
        }
        return true;
    }

    private void maybeLogLyricModeKeepAwake(boolean active) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastSystemUiLyricModeStateLogAt < 1_500L) {
            return;
        }
        lastSystemUiLyricModeStateLogAt = now;
        info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Lockscreen lyric UI keep-awake " + (active ? "ON" : "OFF"));
    }

    @SuppressLint("WrongConstant")
    private Object onSystemUiLoadLyricInBg(XposedInterface.Chain chain) throws Throwable {
        String zhiPackage=findPlayerPackageInArgs(chain.getArgs());
        if (!ZhiBridgeRuntime.enabledFor(zhiPackage)
                || (!TextUtils.isEmpty(ZhiBridgeRuntime.currentPackage())
                && !ZhiBridgeRuntime.isCurrentPlayerPackage(zhiPackage))) {
            return chain.proceed();
        }
        long loadEpoch = systemUiLyricPublicationGate.beginLoad();
        rememberOplusMediaDataManager(chain.getThisObject());
        Object[] normalizedArgs = null;
        try {
            Object metadataArg = chain.getArg(1);
            if (metadataArg instanceof MediaMetadata) {
                MediaMetadata metadata = (MediaMetadata) metadataArg;
                rememberTrackDurationFromMetadata(metadata);
                String title = firstNonEmpty(
                        getText(metadata, MediaMetadata.METADATA_KEY_TITLE),
                        getText(metadata, MediaMetadata.METADATA_KEY_DISPLAY_TITLE));
                String artist = firstNonEmpty(
                        getText(metadata, MediaMetadata.METADATA_KEY_ARTIST),
                        getText(metadata, MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
                        getText(metadata, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE));
                String album = getText(metadata, MediaMetadata.METADATA_KEY_ALBUM);
                String packageName = findPlayerPackageInArgs(chain.getArgs());
                String artworkPackage = firstNonEmpty(packageName, currentLyricProviderPackage);
                if (isLxPlayerPackage(artworkPackage)) {
                    MediaMetadata artworkMetadata = metadata;
                    artworkProbe("SYSTEMUI_METADATA", () -> "package=" + artworkPackage
                            + " | " + ArtworkDiagnostics.describeMetadata(artworkMetadata));
                }
                if (SystemUiLoadLyricPolicy.shouldNormalizeKuWoCarLyricIdentity(
                        packageName,
                        lastSystemUiSongName,
                        lastSystemUiArtistName,
                        title,
                        artist)) {
                    metadata = buildMetadataWithStableSystemUiIdentity(
                            metadata,
                            lastSystemUiSongName,
                            lastSystemUiArtistName);
                    title = lastSystemUiSongName;
                    artist = lastSystemUiArtistName;
                    normalizedArgs = chain.getArgs().toArray(new Object[0]);
                    normalizedArgs[1] = metadata;
                    info(BridgeDebugArea.MEDIA, BridgeEvents.SESSION_REDUCED,
                            "Normalized KuWo car-lyric metadata identity for SystemUI load");
                }
                String lyricInfo = ZhiBridgeRuntime.decorate(metadata, packageName);
                LyricInfoContract.NormalizedPayload originalPayload =
                        LyricInfoContract.parseLyricInfo(lyricInfo);
                LyricInfoContract.Payload parsedOriginalPayload =
                        originalPayload == null ? null : originalPayload.payload;
                // The identity this metadata stands for: its own title/artist, or the track whose
                // lyric line the player has put into the title.
                SystemUiLiveLyricIdentity.Resolution identity = systemUiMediaIdentity.resolveLoad(
                        metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID),
                        metadata.getLong(MediaMetadata.METADATA_KEY_DURATION),
                        boundLyricPayloadForMatching(),
                        parsedOriginalPayload,
                        lastSystemUiSongName,
                        lastSystemUiArtistName,
                        title,
                        artist);
                LyricInfoContract.NormalizedPayload normalizedPayload = applyModuleContentCleanup(
                        originalPayload,
                        identity.title,
                        identity.artist,
                        false);
                LyricInfoContract.Payload cleanedPayload =
                        normalizedPayload == null ? null : normalizedPayload.payload;
                normalizedPayload = LyricInfoContract.normalizeOfficialLyricInfo(
                        normalizedPayload.lyricInfo);
                if (runtimeLyricUiConfig.waitingDotsEnabled) {
                    normalizedPayload = LyricWaitingDotsPolicy.injectOfficialWaitingDotsRows(
                            cleanedPayload,
                            normalizedPayload);
                }
                LyricInfoContract.Payload payload = normalizedPayload.payload;
                SystemUiLoadLyricPolicy.Action loadAction =
                        SystemUiLoadLyricPolicy.decide(payload != null);
                if (loadAction == SystemUiLoadLyricPolicy.Action.ACCEPT_PAYLOAD) {
                    MediaMetadata effectiveMetadata = metadata;
                    String existingBundleLyricInfo = metadata.getString("lyricInfo");
                    if (SystemUiLoadLyricPolicy.shouldRewriteMetadataLyricInfo(
                            lyricInfo,
                            normalizedPayload.lyricInfo)
                            || !TextUtils.equals(existingBundleLyricInfo, normalizedPayload.lyricInfo)) {
                        MediaMetadata normalizedMetadata =
                                buildMetadataWithLyricInfoPreservingArtwork(
                                        metadata,
                                        normalizedPayload.lyricInfo,
                                        title,
                                        artist);
                        ZhiBridgeRuntime.trackClone(metadata, normalizedMetadata);
                        normalizedArgs = chain.getArgs().toArray(new Object[0]);
                        normalizedArgs[1] = normalizedMetadata;
                        effectiveMetadata = normalizedMetadata;
                    }
                    String stableSongName;
                    String stableArtistName;
                    if (identity.basis != LyricInfoTrackMatcher.LiveLyricIdentity.NONE) {
                        stableSongName = identity.title;
                        stableArtistName = identity.artist;
                    } else {
                        stableSongName = !LockscreenEmptyTitleFallbackPolicy.isBlankTitle(title)
                                ? title
                                : firstNonEmpty(
                                        payload == null ? "" : payload.songName,
                                        LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                                                title, artist,
                                                payload == null ? "" : payload.songName,
                                                payload == null ? "" : payload.artist,
                                                lastSystemUiSongName,
                                                lastSystemUiArtistName),
                                        lastSystemUiSongName);
                        stableArtistName = resolveStableArtistForBlankTitle(
                                title,
                                artist,
                                stableSongName,
                                payload == null ? "" : payload.artist,
                                lastSystemUiArtistName);
                    }
                    boolean committed;
                    synchronized (wordLyricModelCacheLock) {
                        committed = cacheSystemUiLyricModelLocked(
                                chain,
                                payload,
                                originalPayload == null ? null : originalPayload.payload,
                                loadEpoch,
                                packageName,
                                stableSongName,
                                stableArtistName);
                        if (committed) {
                            lastSystemUiSongName = stableSongName;
                            lastSystemUiArtistName = stableArtistName;
                            lastSystemUiAlbumName = album;
                            rememberSystemUiLyricLoadContext(
                                    chain.getThisObject(),
                                    chain.getArg(0),
                                    effectiveMetadata,
                                    packageName,
                                    stableSongName,
                                    stableArtistName);
                            // Serialize acceptance with the next missing-payload callback. An
                            // earlier song must never cancel the next song's timeout.
                            boolean wasLoading = lockscreenTrackLoadingPolicy.onRealLyricsAccepted(packageName);
                            if (wasLoading) {
                                cancelLockscreenTrackLoadingTimeout();
                                LockscreenLyricCard card = lockscreenLyricCard;
                                if (card != null) {
                                    card.finish(packageName, currentLyricObservedTrackKey, payload.lyric);
                                }
                                if (currentWordLyricModel == null) {
                                    completeLockscreenLoadingDotsWithoutWordModelOnMain();
                                }
                            }
                        }
                    }
                    if (committed) {
                        maybeLogOfficialLyricPayload(
                                payload,
                                normalizedPayload.changed,
                                effectiveMetadata);
                    }
                } else {
                    synchronized (wordLyricModelCacheLock) {
                        if (systemUiLyricPublicationGate.canCommit(loadEpoch)) {
                            String stableSongName;
                            String stableArtistName;
                            if (identity.basis != LyricInfoTrackMatcher.LiveLyricIdentity.NONE) {
                                stableSongName = identity.title;
                                stableArtistName = identity.artist;
                            } else {
                                stableSongName = !LockscreenEmptyTitleFallbackPolicy.isBlankTitle(title)
                                        ? title
                                        : firstNonEmpty(
                                                LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                                                        title, artist, "", "",
                                                        lastSystemUiSongName, lastSystemUiArtistName),
                                                lastSystemUiSongName);
                                stableArtistName = resolveStableArtistForBlankTitle(
                                        title,
                                        artist,
                                        stableSongName,
                                        lastSystemUiArtistName,
                                        currentLyricProviderPayload == null
                                                ? ""
                                                : currentLyricProviderPayload.artist);
                            }
                            if (!LockscreenEmptyTitleFallbackPolicy.isBlankTitle(stableSongName)) {
                                lastSystemUiSongName = stableSongName;
                            }
                            lastSystemUiArtistName = stableArtistName;
                            lastSystemUiAlbumName = album;
                            rememberSystemUiLyricLoadContext(
                                    chain.getThisObject(),
                                    chain.getArg(0),
                                    metadata,
                                    packageName,
                                    stableSongName,
                                    stableArtistName);
                            boolean visible = ZhiBridgeRuntime.isCurrentPlayerPackage(packageName)
                                    && systemUiLyricModeKeepAwakeActive;
                            if (!visible || !shouldRetainLyricModelDuringTransientLyricInfoMiss(
                                    stableSongName, stableArtistName)) {
                                if (visible && !lockscreenTrackLoadingPolicy.isLoadingForPackage(packageName)) {
                                    beginLockscreenTrackWait(packageName,
                                            buildTrackKey(stableSongName, stableArtistName),
                                            currentWordLyricModel, estimatePlaybackPositionMillis());
                                }
                                clearCurrentLyricProvider(stableSongName, stableArtistName, visible);
                            }
                        }
                    }
                    if (isModuleManagedPlayerPackage(packageName)) {
                        scheduleSystemUiPlaybackControllerDiscovery(packageName);
                    }
                }
            }
        } catch (Throwable t) {
            error("Failed to read SystemUI lyricInfo", t);
        }
        return normalizedArgs == null ? chain.proceed() : chain.proceed(normalizedArgs);
    }
    private static String resolveStableArtistForBlankTitle(
            String incomingTitle,
            String incomingArtist,
            String stableSongName,
            String preferredArtist,
            String fallbackArtist) {
        if (!LockscreenEmptyTitleFallbackPolicy.isBlankTitle(incomingTitle)) {
            return incomingArtist;
        }
        String canonicalArtist = firstNonEmpty(preferredArtist, fallbackArtist);
        boolean artistDerivedFromTitleOrComposite = TrackIdentity.isBlankDisplayText(incomingArtist)
                || TrackIdentity.compositeArtistMatchesHint(
                        incomingArtist,
                        TrackIdentity.buildKey(stableSongName, canonicalArtist))
                || TrackIdentity.artistCarriesTrackTitle(incomingArtist, stableSongName);
        return artistDerivedFromTitleOrComposite
                ? firstNonEmpty(canonicalArtist, incomingArtist)
                : incomingArtist;
    }

    private LyricInfoContract.NormalizedPayload applyModuleContentCleanup(
            LyricInfoContract.NormalizedPayload normalized,
            String fallbackTitle,
            String fallbackArtist,
            boolean rememberSnapshot) {
        return applyModuleContentCleanup(
                normalized,
                fallbackTitle,
                fallbackArtist,
                rememberSnapshot,
                lyricContentCleanupConfig);
    }

    private LyricInfoContract.NormalizedPayload applyModuleContentCleanup(
            LyricInfoContract.NormalizedPayload normalized,
            String fallbackTitle,
            String fallbackArtist,
            boolean rememberSnapshot,
            LyricContentCleanupConfig cleanupConfig) {
        if (normalized == null || normalized.payload == null
                || normalized.payload.snapshotPositionMillis >= 0L) {
            // Event-driven row indices must survive content cleanup unchanged.
            return normalized;
        }
        try {
            LyricContentCleanupConfig effectiveConfig = cleanupConfig == null
                    ? LyricContentCleanupConfig.defaults()
                    : cleanupConfig;
            LyricInfoContract.Payload payload = normalized.payload;
            String trackKey = firstNonEmpty(
                    payload.trackKey,
                    buildTrackKey(
                            firstNonEmpty(payload.songName, fallbackTitle),
                            firstNonEmpty(payload.artist, fallbackArtist)));
            String originalDisplay = payload.lyric;
            String originalRaw = payload.rawLyric;
            if (rememberSnapshot) {
                currentCleanupSnapshotTrackKey = trackKey;
                currentCleanupSnapshotDisplayLyric = originalDisplay;
                currentCleanupSnapshotRawLyric = firstNonEmpty(originalRaw, originalDisplay);
                currentCleanupSnapshotTitle = firstNonEmpty(fallbackTitle, payload.songName);
                currentCleanupSnapshotArtist = firstNonEmpty(fallbackArtist, payload.artist);
            }
            LyricOpeningCleanup.Result display = LyricOpeningCleanup.clean(
                    originalDisplay,
                    originalRaw,
                    trackKey,
                    effectiveConfig);
            LyricOpeningCleanup.Result raw = LyricInfoContract.containsTimedLrc(originalRaw)
                    ? LyricOpeningCleanup.clean(
                    originalRaw,
                    trackKey,
                    effectiveConfig)
                    : new LyricOpeningCleanup.Result(originalRaw, new ArrayList<>());
            LyricOpeningCleanup.Result translation = LyricOpeningCleanup.clean(
                    payload.translationLyric,
                    originalRaw,
                    trackKey,
                    effectiveConfig);
            if (TextUtils.equals(display.timedText, payload.lyric)
                    && TextUtils.equals(raw.timedText, payload.rawLyric)
                    && TextUtils.equals(translation.timedText, payload.translationLyric)) {
                return normalized;
            }
            JSONObject object = new JSONObject(normalized.lyricInfo);
            if (LyricInfoContract.containsTimedLrc(display.timedText)) {
                object.put(LyricInfoContract.JSON_LYRIC, display.timedText);
            }
            if (LyricInfoContract.containsTimedLrc(raw.timedText)) {
                object.put(LyricInfoContract.JSON_RAW_LYRIC, raw.timedText);
            }
            LyricInfoContract.replaceTranslationLyric(object, translation.timedText);
            return LyricInfoContract.parseLyricInfo(object.toString());
        } catch (Throwable t) {
            warn(
                    LyricLogFormatter.Area.SETTINGS,
                    "opening-cleanup-invalid",
                    "Kept original timed lyrics because opening cleanup failed");
            return normalized;
        }
    }

    private LyricInfoContract.Payload boundLyricPayloadForMatching() {
        LyricInfoContract.Payload original = currentLyricOriginalPayload;
        return original != null ? original : currentLyricProviderPayload;
    }

    private void acceptCurrentLyricProvider(
            XposedInterface.Chain chain,
            LyricInfoContract.Payload payload,
            LyricInfoContract.Payload originalPayload,
            String observedPackage,
            String observedTitle,
            String observedArtist) {
        LyricInfoContract.Payload previousPayload = currentLyricProviderPayload;
        String nextClockTrackKey = payloadTrackKey(payload);
        boolean shouldResetForTrackChange;
        long resetNow = 0L;
        synchronized (playbackClockLock) {
            boolean nativeClockTrackChanged = LockscreenIntegrationPolicy
                    .shouldResetNativePlaybackClock(
                            isNativeV5Payload(payload),
                            playbackClockTrackKey,
                            nextClockTrackKey)
                    && !LockscreenIntegrationPolicy.isPayloadForAlreadyObservedTrack(
                            lastSystemUiSongName, lastSystemUiArtistName,
                            observedTitle, observedArtist);
            shouldResetForTrackChange = nativeClockTrackChanged
                    || isLyricPayloadTrackChanged(previousPayload, payload);
            if (shouldResetForTrackChange) {
                resetNow = SystemClock.elapsedRealtime();
                resetPlaybackClockForTrackChangeLocked(resetNow);
            }
            if (isNativeV5Payload(payload) && !TextUtils.isEmpty(nextClockTrackKey)) {
                playbackClockTrackKey = nextClockTrackKey;
            }
        }
        if (shouldResetForTrackChange) {
            resetSystemUiLyricStateAfterClockReset(
                    payload == null ? "" : payload.songName,
                    payload == null ? "" : payload.artist,
                    "payload track change",
                    resetNow);
        }
        currentLyricProviderPayload = payload;
        currentLyricOriginalPayload = originalPayload != null ? originalPayload : payload;
        if (payload.snapshotPositionMillis >= 0L) {
            info(BridgeDebugArea.LYRIC, BridgeEvents.DETAIL,
                    "Snapshot accepted; current=" + payload.snapshotPositionMillis / 1000L);
        }
        currentLyricObservedTrackKey = buildTrackKey(observedTitle, observedArtist);
        trackRevealPolicy.observe(currentLyricObservedTrackKey);
        String packageName = !TextUtils.isEmpty(observedPackage)
                ? observedPackage
                : chain == null ? "" : findPlayerPackageInArgs(chain.getArgs());
        if (!TextUtils.isEmpty(packageName)) {
            bindCurrentLyricProviderPackage(packageName, "lyricInfo metadata");
            scheduleSystemUiPlaybackControllerDiscovery(packageName);
        } else if (isLyricPayloadTrackChanged(previousPayload, payload)) {
            currentLyricProviderPackage = "";
            syncEffectiveAlignmentForCurrentPlayer();
        }
        requestSecondaryLyricLayoutRefresh();
    }

    private void restoreProviderWordLyricSurfaceAfterOfficialSuppression(String reason) {
        screenTimeoutLyricEvidenceGraceUntilElapsedMs =
                SystemClock.elapsedRealtime() + SCREEN_TIMEOUT_MODEL_EVIDENCE_GRACE_MS;
        mainHandler.post(() -> {
            restoreSuppressedLyricsRecyclerViews(false);
            primeRememberedLyricsRecyclerViews(reason);
            for (View recycler : snapshotLyricsRecyclerViews()) {
                scheduleLyricSurfaceRenderPass(
                        recycler,
                        reason);
            }
            invalidateRememberedLyricViews();
            refreshTranslationActionViewVisibility();
        });
    }

    private void beginScreenStateLyricSettleWindow() {
        suppressOfficialRowScaleAnimations(LYRIC_RECYCLER_SCREEN_STATE_SETTLE_MS);
        beginLyricRecyclerSettleWindow(
                lastLyricsRecyclerIndex,
                LYRIC_RECYCLER_SCREEN_STATE_SETTLE_MS);
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (shouldModulePositionLyricsRecycler()) {
                // Preserve the known-good one-shot AOD stabilization. On the bright lock screen,
                // the official controller owns its SmoothScroller and child transforms.
                stabilizeLyricsRecyclerScroll(recycler, "screen-state");
            }
            invalidateLyricsRecyclerDescendants(recycler);
            requestLyricAnimationFrame(recycler);
        }
        // Screen transitions replace the previous cadence, including a queued AOD callback.
        cancelActiveLyricRefreshCallbacks(false);
        if (systemUiLyricModeKeepAwakeActive) {
            long refreshDelayMillis = isAodLowFrameRateLyricMode()
                    ? ACTIVE_LYRIC_RETRY_DELAY_MS : ACTIVE_LYRIC_FRAME_DELAY_MS;
            TextView activeView = firstActiveLyricTextView();
            if (activeView != null) {
                scheduleActiveLyricRefresh(activeView, refreshDelayMillis);
            } else {
                scheduleActiveLyricRefresh(refreshDelayMillis);
            }
        }
    }

    private void beginLyricRecyclerSettleWindow(int officialIndex, long durationMs) {
        long now = SystemClock.elapsedRealtime();
        lyricRecyclerSettleUntilElapsedMs = Math.max(
                lyricRecyclerSettleUntilElapsedMs,
                now + Math.max(ACTIVE_LYRIC_RETRY_DELAY_MS, durationMs));
        if (officialIndex >= 0) {
            lyricRecyclerSettleOfficialIndex = officialIndex;
        }
    }

    private boolean isLyricRecyclerSettleWindowActive() {
        return SystemClock.elapsedRealtime() < lyricRecyclerSettleUntilElapsedMs;
    }

    private void suppressOfficialRowScaleAnimations(long durationMs) {
        long now = SystemClock.elapsedRealtime();
        officialRowScaleAnimationSuppressUntilElapsedMs = Math.max(
                officialRowScaleAnimationSuppressUntilElapsedMs,
                now + Math.max(0L, durationMs));
    }

    private boolean shouldAnimateOfficialRowScale(TextView textView) {
        return textView != null
                && textView.isAttachedToWindow()
                && textView.getWindowVisibility() == View.VISIBLE
                && SystemClock.elapsedRealtime() >= officialRowScaleAnimationSuppressUntilElapsedMs
                && !isAodLowFrameRateLyricMode();
    }

    private boolean isAodLowFrameRateLyricMode() {
        if (aodLowFrameRateLyricMode || screenTimeoutPausedByScreenOff) {
            return true;
        }
        PowerManager powerManager = screenTimeoutPowerManager;
        return powerManager != null && !powerManager.isInteractive();
    }

    private int lyricTextLengthLimit() {
        // 1600 Unicode code points plus normalization spaces and surrogate pairs.
        return hasSentenceWindow() ? 4800 : 240;
    }

    private boolean hasSentenceWindow() {
        LyricInfoContract.Payload payload = currentLyricProviderPayload;
        return payload != null && payload.snapshotPositionMillis >= 0L;
    }

    private boolean shouldModulePositionLyricsRecycler() {
        if (hasSentenceWindow()) return true;
        return LyricsRecyclerPolicy.shouldModulePosition(
                aodLowFrameRateLyricMode,
                isScreenInteractiveForWakeLock(),
                systemUiOwnsNativeLyricsRecycler());
    }

    private boolean systemUiOwnsNativeLyricsRecycler() {
        if (hasSentenceWindow()) return false;
        LyricInfoContract.Payload payload = currentLyricProviderPayload;
        if (payload != null) {
            return isNativeV5Payload(payload);
        }
        return currentWordLyricModel != null;
    }

    private static boolean isNativeV5Payload(LyricInfoContract.Payload payload) {
        return payload != null;
    }

    private void setAodLowFrameRateLyricMode(boolean enabled) {
        aodLowFrameRateLyricMode = enabled;
        officialLyricTextRenderer.setAodLowFrameRateMode(enabled);
        refreshLockscreenBackdropContrast(!enabled);
        if (enabled) {
            cancelLockscreenEntryDotsTick();
            if (!isDeviceInteractiveAndNotDozing(currentApplicationContext())) {
                immersiveControlsController.onAodChanged(true);
                notificationCapsuleController.onAodChanged(true);
            }
        } else {
            immersiveControlsController.onAodChanged(false);
            notificationCapsuleController.onAodChanged(false);
        }
        if (lockscreenEntryTransition.isLoadingOrActive() || pendingEntryDotsHandoffModel != null) {
            runOnMainThread(this::syncAndTickLockscreenEntryDotsOverlaysOnMain);
        }
    }

    private void reconcileWaitingDotsOnScreenStateChange(boolean enterAod) {
        clearAppleLyricCascadeStates();
        clearAllWaitingDotsSmoothOwned();
        recentOfficialDrawFrames.clear();
        officialLyricTextRenderer.finishTranslationLayoutChange();
        WordLyricModel model = currentWordLyricModel;
        if (model == null) {
            return;
        }
        prepareCurrentSecondaryLyricLayout(model, false);
        for (View recycler : snapshotLyricsRecyclerViews()) {
            reconcileWaitingDotsOnRecycler(recycler, true);
        }
        if (hasWaitingDotsInModel(model)) {
            mainHandler.post(() -> {
                for (View recycler : snapshotLyricsRecyclerViews()) {
                    reconcileWaitingDotsOnRecycler(recycler, true);
                }
            });
            mainHandler.postDelayed(() -> {
                if (enterAod == isAodLowFrameRateLyricMode()) {
                    for (View recycler : snapshotLyricsRecyclerViews()) {
                        reconcileWaitingDotsOnRecycler(recycler, enterAod);
                    }
                }
            }, 90L);
        }
    }

    private void reconcileWaitingDotsOnRecycler(View recycler) {
        reconcileWaitingDotsOnRecycler(recycler, isAodLowFrameRateLyricMode());
    }

    private void reconcileWaitingDotsOnRecycler(View recycler, boolean snapAnimation) {
        WordLyricModel model = currentWordLyricModel;
        if (!ZhiBridgeRuntime.enabled()
                || recycler == null
                || !recycler.isAttachedToWindow()
                || model == null
                || recycler.isInLayout()
                || isLyricScrubMotionActive(recycler)
                || isLyricScrubbingNow()) {
            return;
        }
        boolean hasDots = hasWaitingDotsInModel(model);
        boolean hasDynamicRows = hasDots || hasSecondaryVocalsInModel(model);
        long position = estimatePlaybackPositionMillis();
        int anchorIndex = hasDynamicRows
                ? resolveAnchorIndexForDotsReconcile(recycler, model, position)
                : -1;
        if (snapAnimation && !isWaitingDotsSmoothOwned(recycler, anchorIndex)) {
            prepareCurrentSecondaryLyricLayout(model, false, anchorIndex);
        }
        boolean needsAlign = false;
        int topOffset = 0;
        if (hasDynamicRows
                && recycler.getHeight() > 0
                && anchorIndex >= 0
                && readRecyclerScrollState(recycler) == 0
                && !isRecyclerActivelySmoothScrolling(recycler)
                && !isWaitingDotsSmoothOwned(recycler, anchorIndex)) {
            topOffset = computeLyricsRecyclerTopOffset(recycler, anchorIndex);
            int desiredTop = (runtimeAppearanceSettings.applePosition && anchorIndex == 0)
                    ? recycler.getPaddingTop() + resolveAppleTopInsetPx(recycler)
                    : recycler.getPaddingTop() + topOffset;
            int currentTop = readChildTopForAdapterPos(recycler, anchorIndex);
            needsAlign = hasChangedDotsRowStrictlyAbove(recycler, model, anchorIndex)
                    || currentTop == Integer.MIN_VALUE
                    || Math.abs(currentTop - desiredTop) > dp(recycler.getContext(), 2f);
        }
        ensureLyricsRecyclerPositionPadding(recycler);
        if (applyVisibleLyricBlockHeights(recycler)) {
            recycler.requestLayout();
        }
        if (needsAlign) {
            stopLyricsRecyclerScroll(recycler);
            OfficialLyricViewportSupport.resetAppleLyricCascadePreserveEntry(recycler);
            syncNativeLyricsAnchor(recycler, anchorIndex);
            scrollLyricsRecyclerToPositionWithOffset(recycler, anchorIndex, topOffset);
        }
        invalidateLyricsRecyclerDescendants(recycler);
        requestLyricAnimationFrame(recycler);
    }

    private boolean isLyricPayloadTrackChanged(
            LyricInfoContract.Payload previous,
            LyricInfoContract.Payload next) {
        if (previous == null || next == null) {
            return false;
        }
        String previousKey = payloadTrackKey(previous);
        String nextKey = payloadTrackKey(next);
        return !TextUtils.isEmpty(previousKey)
                && !TextUtils.isEmpty(nextKey)
                && !previousKey.equals(nextKey);
    }

    private void resetPlaybackClockForTrackChangeLocked(long now) {
        // A no-lyric intermediate track has no payload that could advance the native
        // session generation. Invalidate the previous payload binding here so returning
        // to the same cached song starts a fresh visual clock instead of inheriting the
        // intermediate track's elapsed offset.
        playbackClockTrackKey = "";
        clearSeedlingActiveLyricHint();
        lastComputedPositionMs = 0L;
        lastComputedPositionElapsedMs = lastPlaybackIsPlaying
                ? now
                : -1L;
        clockSlewMs = 0L;
        clockAnchorSynthetic = true;
        lyricTrackPositionResetGuardStartedAtElapsedMs = now;
        lyricTrackPositionResetGuardUntilElapsedMs =
                now + SYSTEMUI_TRACK_RESET_POSITION_GUARD_MS;
    }

    private void resetSystemUiLyricStateAfterClockReset(
            String title,
            String artist,
            String reason,
            long now) {
        cancelActiveScrubAndResetMotion();
        clearActiveRendererTargets();
        activeRendererWordLine = null;
        activeLyricLine = "";
        activeLyricLineTimeMs = -1L;
        lastLyricsRecyclerIndex = 0;
        resetAdaptiveLineTimedRecyclerFollow();
        lastPrimedLyricsRecyclerView = new WeakReference<>(null);
        lastPrimedLyricsRecyclerIndex = -1;
        lastOfficialLyricIndexObservedAtElapsedMs = -1L;
        if (now - lastLyricTrackPositionResetLogAt >= 1_500L) {
            lastLyricTrackPositionResetLogAt = now;
            info(BridgeDebugArea.MEDIA, BridgeEvents.SESSION_REDUCED,
                    "Reset SystemUI lyric playback position after " + reason
                            + ", track=" + SensitiveFieldRedactor.trackHash(
                            buildTrackKey(title, artist)));
        }
    }

    private void resetSystemUiPlaybackPositionForTrackChange(
            String title,
            String artist,
            String reason) {
        long now;
        synchronized (playbackClockLock) {
            now = SystemClock.elapsedRealtime();
            resetPlaybackClockForTrackChangeLocked(now);
        }
        resetSystemUiLyricStateAfterClockReset(title, artist, reason, now);
    }

    private void extendLyricTrackPositionResetGuard() {
        synchronized (playbackClockLock) {
            long now = SystemClock.elapsedRealtime();
            if (lyricTrackPositionResetGuardStartedAtElapsedMs < 0L
                    || now > lyricTrackPositionResetGuardUntilElapsedMs) {
                lyricTrackPositionResetGuardStartedAtElapsedMs = now;
            }
            lyricTrackPositionResetGuardUntilElapsedMs = Math.max(
                    lyricTrackPositionResetGuardUntilElapsedMs,
                    now + SYSTEMUI_TRACK_RESET_POSITION_GUARD_MS);
        }
    }

    private static String findPlayerPackageInArgs(List<Object> args) {
        for (int i = 0; i < args.size(); i++) {
            Object arg = args.get(i);
            if (arg instanceof String && looksLikePackageName((String) arg)) {
                return (String) arg;
            }
        }
        return "";
    }

    private static boolean looksLikePackageName(String value) {
        if (TextUtils.isEmpty(value) || !value.equals(value.toLowerCase(Locale.ROOT))) {
            return false;
        }
        int dots = 0;
        boolean segmentHasCharacter = false;
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character == '.') {
                if (!segmentHasCharacter) {
                    return false;
                }
                dots++;
                segmentHasCharacter = false;
            } else if (Character.isLetterOrDigit(character) || character == '_') {
                segmentHasCharacter = true;
            } else {
                return false;
            }
        }
        return dots >= 1 && segmentHasCharacter;
    }

    private void bindCurrentLyricProviderPackage(String packageName, String source) {
        if (TextUtils.isEmpty(packageName) || packageName.equals(currentLyricProviderPackage)) {
            return;
        }
        currentLyricProviderPackage = packageName;
        lastSystemUiPackageSupported = true;
        mainHandler.post(this::refreshTranslationActionViewVisibility);
        syncEffectiveAlignmentForCurrentPlayer();
        info(BridgeDebugArea.LYRIC, BridgeEvents.DETAIL, "Accepted " + moduleManagedPlayerKind(packageName)
                + " lyricInfo provider " + packageName + " from " + source);
    }

    private boolean tryBindCurrentLyricProvider(String packageName, String songName, String artistName) {
        LyricInfoContract.Payload payload = currentLyricProviderPayload;
        if (payload == null || TextUtils.isEmpty(packageName)) {
            return false;
        }
        if (!TextUtils.isEmpty(currentLyricProviderPackage)) {
            return packageName.equals(currentLyricProviderPackage);
        }
        if (TextUtils.isEmpty(payload.songName)) {
            return false;
        }
        boolean matched = WordLyricRenderSupport.normalizeLine(payload.songName)
                .equals(WordLyricRenderSupport.normalizeLine(songName))
                || payloadMatchesTrack(payload, songName, artistName);
        if (!matched) {
            return false;
        }
        bindCurrentLyricProviderPackage(packageName, "matching SystemUI media data");
        return true;
    }

    private boolean shouldRetainLyricModelDuringTransientLyricInfoMiss(
            String title,
            String artist) {
        LyricInfoContract.Payload payload = currentLyricProviderPayload;
        String boundTrackKey = currentLyricObservedTrackKey;
        if (payload == null || TextUtils.isEmpty(boundTrackKey)) {
            return false;
        }
        if (!LockscreenIntegrationPolicy.canRetainIdentityBoundPayload(
                boundTrackKey,
                TextUtils.isEmpty(title) ? "" : buildTrackKey(title, artist),
                TextUtils.isEmpty(lastSystemUiSongName)
                        ? ""
                        : buildTrackKey(lastSystemUiSongName, lastSystemUiArtistName))) {
            return false;
        }
        return currentWordLyricModel != null
                && lastSystemUiPackageSupported
                && payload != null;
    }

    private void clearCurrentLyricProvider() {
        clearCurrentLyricProvider("", "", false);
    }

    private void clearCurrentLyricProvider(String title, String artist, boolean preserveLyricSurface) {
        if (TextUtils.isEmpty(title)) {
            systemUiMediaIdentity.clear();
        }
        if (ZhiBridgeRuntime.hasPendingLyricHandoff()) {
            if (!TextUtils.isEmpty(title) && currentLyricProviderPayload != null
                    && !payloadMatchesTrack(currentLyricProviderPayload, title, artist)) {
                clearSystemUiLyricModelForTrackChange(title, artist);
            } else {
                clearPendingLyricRenderState();
            }
            return;
        }
        if (shouldRetainLyricModelDuringTransientLyricInfoMiss(title, artist)) {
            screenTimeoutLyricEvidenceGraceUntilElapsedMs =
                    SystemClock.elapsedRealtime() + SCREEN_TIMEOUT_MODEL_EVIDENCE_GRACE_MS;
            long now = SystemClock.elapsedRealtime();
            if (now - lastTransientLyricInfoMissLogAt >= 1_500L) {
                lastTransientLyricInfoMissLogAt = now;
                info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Retained current SystemUI word lyric model during transient lyricInfo miss");
            }
            updateScreenTimeoutWakeLock(currentApplicationContext());
            requestSecondaryLyricLayoutRefresh();
            return;
        }
        if (!TextUtils.isEmpty(title)
                && currentLyricProviderPayload != null
                && !payloadMatchesTrack(currentLyricProviderPayload, title, artist)) {
            clearSystemUiLyricModelForTrackChange(title, artist);
            currentLyricProviderPackage = "";
            lastSystemUiPackageSupported = false;
            syncEffectiveAlignmentForCurrentPlayer();
            return;
        }
        if (currentWordLyricModel != null && hasAttachedLyricsRecyclerView()) {
            beginOfficialLyricTrackHandoff("lyricInfo temporarily unavailable");
        }
        currentLyricProviderPayload = null;
        currentLyricOriginalPayload = null;
        currentLyricObservedTrackKey = "";
        currentLyricProviderPackage = "";
        lastSystemUiPackageSupported = false;
        syncEffectiveAlignmentForCurrentPlayer();
        systemUiHasOfficialLyric = false;
        cancelBrightLyricGeometryCommit();
        currentWordLyricModel = null;
        currentWordLyricModelSignature = "";
        currentWordLyricModelTrackKey = "";
        currentCleanupSnapshotTrackKey = "";
        currentCleanupSnapshotRawLyric = "";
        currentCleanupSnapshotDisplayLyric = "";
        currentCleanupSnapshotTitle = "";
        currentCleanupSnapshotArtist = "";
        clearSeedlingActiveLyricHint();
        if (!preserveLyricSurface) deactivateSystemUiLyricModeAfterSurfaceHidden();
        mainHandler.post(this::clearSystemUiPlaybackControllerBindingIfDisabled);
        mainHandler.post(this::refreshTranslationActionViewVisibility);
        updateScreenTimeoutWakeLock(currentApplicationContext());
    }

    private void clearPendingLyricRenderState() {
        WordLyricModel outgoingModel = currentWordLyricModel;
        long outgoingPosMs = estimatePlaybackPositionMillis();
        recordPendingTrackSwitchDotOrigin(outgoingModel, outgoingPosMs);
        ZhiBridgeRuntime.beginLyricHandoff(lockscreenTrackLoadingPolicy.activeTrackKey());
        systemUiLyricPublicationGate.invalidate();
        systemUiLyricParseFailedForCurrentPayload = false;
        if (currentWordLyricModel != null || !pendingCustomLyricTakeoverFade) {
            beginOfficialLyricTrackHandoff("provider lyrics pending");
        }
        currentLyricProviderPayload = null;
        currentLyricOriginalPayload = null;
        currentLyricObservedTrackKey = "";
        systemUiHasOfficialLyric = false;
        cancelBrightLyricGeometryCommit();
        currentWordLyricModel = null;
        currentWordLyricModelSignature = "";
        currentWordLyricModelTrackKey = "";
        resetAdaptiveLineTimedRecyclerFollow();
        clearSeedlingActiveLyricHint();
        clearActiveRendererTargets();
        activeRendererWordLine = null;
        officialLyricTextRenderer.clearGlowCache();
        if (lockscreenTrackLoadingPolicy.isLoading()) {
            enterLockscreenLoadingDotsFromLoad(
                    lockscreenTrackLoadingPolicy.activeTrackKey(), outgoingModel, outgoingPosMs);
        }
        // Keep the native session clock and cover bound while the provider catches up.
        mainHandler.post(this::refreshTranslationActionViewVisibility);
    }

    private Object onSeedlingMediaBundle(XposedInterface.Chain chain) throws Throwable {
        Object result = chain.proceed();
        if (!(result instanceof Bundle)) {
            return result;
        }
        try {
            Bundle root = (Bundle) result;
            ArrayList<?> mediaList = root.getParcelableArrayList("mediaList");
            if (mediaList == null) {
                readSeedlingMediaBundle(root);
            } else {
                for (Object item : mediaList) {
                    if (item instanceof Bundle && readSeedlingMediaBundle((Bundle) item)) {
                        break;
                    }
                }
            }
        } catch (Throwable t) {
            error("Failed to read Seedling media bundle playback state", t);
        }
        return result;
    }

    private void installLockscreenLyricCard(ClassLoader loader) {
        try {
            LockscreenLyricCard card = new LockscreenLyricCard(loader, this::resolveLockscreenCardLyrics);
            hook(card.send)
                    .setId("oplus-lockscreen-lyric-card")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object arg = chain.getArg(1);
                        StatusBarNotification original = arg instanceof StatusBarNotification
                                ? (StatusBarNotification) arg : null;
                        StatusBarNotification next;
                        try {
                            next = card.prepare(chain.getThisObject(), chain.getArg(0), original);
                        } catch (RuntimeException e) {
                            error("Failed to prepare lockscreen lyric card", e);
                            next = original;
                        }
                        if (next == original) return chain.proceed();
                        return chain.proceed(new Object[]{chain.getArg(0), next});
                    });
            lockscreenLyricCard = card;
            infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED,
                    "Hooked lockscreen lyric card delivery");
        } catch (Throwable t) {
            error("Lockscreen lyric card delivery unavailable", t);
        }
    }

    private String resolveLockscreenCardLyrics(
            String pkg, String title, String artist, String lyrics, boolean supported) {
        if (!systemUiLyricModeKeepAwakeActive || !ZhiBridgeRuntime.active()) return null;
        LockscreenTrackLoadingPolicy policy = lockscreenTrackLoadingPolicy;
        LyricInfoContract.Payload bound = currentLyricProviderPayload;
        boolean knownTitle = !TrackIdentity.isBlankDisplayText(title);
        boolean matches = bound != null && pkg.equals(currentLyricProviderPackage)
                && (!knownTitle || buildTrackKey(title, artist).equals(currentLyricObservedTrackKey)
                || payloadMatchesTrack(bound, title, artist)
                || systemUiMediaIdentity.isSeedlingLiveLyric(bound, lastSystemUiSongName,
                        lastSystemUiArtistName, title, artist));
        // The first blank card can beat both the player callback and the native loader.
        String display = matches ? bound.lyric : null;
        if (!matches && knownTitle && !policy.isLoadingForPackage(pkg)
                && (LockscreenTrackLoadingPolicy.isMissing(lyrics) || !supported)) {
            String key = buildTrackKey(title, artist);
            display = ZhiBridgeRuntime.currentTrackLyrics(pkg, key);
            if (display == null) {
                beginLockscreenTrackWait(pkg, key, currentWordLyricModel, estimatePlaybackPositionMillis());
            }
        }
        return policy.cardLyrics(pkg, systemUiLyricModeKeepAwakeActive, lyrics, supported, display);
    }

    private boolean readSeedlingMediaBundle(Bundle mediaData) {
        String packageName = mediaData.getString("packageName", "");
        if (isLxPlayerPackage(packageName)) {
            artworkProbe("SEEDLING_BUNDLE", () -> ArtworkDiagnostics.describeSeedlingBundle(mediaData));
        }
        String songName = charSequenceToString(mediaData.getCharSequence("songName"));
        String artistName = charSequenceToString(mediaData.getCharSequence("artist"));
        boolean hasSystemUiTrackTitle = !TrackIdentity.isBlankDisplayText(songName);
        boolean liveLyricInTitleUpdate = hasSystemUiTrackTitle
                && systemUiMediaIdentity.isSeedlingLiveLyric(
                        boundLyricPayloadForMatching(),
                        lastSystemUiSongName,
                        lastSystemUiArtistName,
                        songName,
                        artistName);
        if (!isCurrentLyricProviderPackage(packageName)
                && !tryBindCurrentLyricProvider(packageName, songName, artistName)) {
            return false;
        }

        int state = mediaData.getInt("state", -1);
        long storedPosition = mediaData.getLong("position", -1L);
        long lastPositionUpdateTime =
                mediaData.getLong("lastPositionUpdateTime", -1L);
        float speed = mediaData.getFloat("playbackSpeed", 1f);
        long computedPosition = computeSeedlingPosition(
                state,
                storedPosition,
                lastPositionUpdateTime,
                speed);
        String previousTrackKey = buildTrackKey(
                lastSystemUiSongName,
                lastSystemUiArtistName);
        String nextTrackKey = buildTrackKey(songName, artistName);
        boolean systemUiTrackIdentityChanged = hasSystemUiTrackTitle
                && !liveLyricInTitleUpdate
                && !TextUtils.isEmpty(nextTrackKey)
                && !nextTrackKey.equals(previousTrackKey);
        if (systemUiTrackIdentityChanged) {
            lastSystemUiTrackIdentityChangedAtElapsedMs = SystemClock.elapsedRealtime();
            trackRevealPolicy.observe(nextTrackKey);
            backgroundHost.trackIdentityChanged(packageName);
            immersiveControlsController.onTrackChanged(nextTrackKey);
            scheduleImmersiveTrackTransitionRecheck();
        }
        boolean systemUiTrackChanged = hasSystemUiTrackTitle
                && !liveLyricInTitleUpdate
                && lastSystemUiPackageSupported
                && !TextUtils.isEmpty(lastSystemUiSongName)
                && !previousTrackKey.equals(nextTrackKey);
        if (systemUiTrackChanged
                && !payloadMatchesTrack(currentLyricProviderPayload, songName, artistName)) {
            clearSystemUiLyricModelForTrackChange(songName, artistName);
            systemUiMediaIdentity.clear();
        }
        if (systemUiTrackChanged) {
            resetSystemUiPlaybackPositionForTrackChange(
                    songName,
                    artistName,
                    "media track change");
            if (isPlaybackStateInMotion(state) && storedPosition > 3_000L) {
                storedPosition = 0L;
                computedPosition = 0L;
            }
        }
        lastSystemUiPackageSupported = true;
        if (hasSystemUiTrackTitle && !liveLyricInTitleUpdate) {
            lastSystemUiSongName = songName;
            lastSystemUiArtistName = artistName;
        } else if (liveLyricInTitleUpdate
                && TrackIdentity.isBlankDisplayText(lastSystemUiSongName)
                && currentLyricProviderPayload != null
                && !TrackIdentity.isBlankDisplayText(currentLyricProviderPayload.songName)) {
            lastSystemUiSongName = currentLyricProviderPayload.songName;
            lastSystemUiArtistName = nullToEmpty(currentLyricProviderPayload.artist);
        }

        rememberSystemUiPlaybackState(
                state,
                storedPosition,
                computedPosition,
                speed,
                lastPositionUpdateTime,
                systemUiTrackChanged);
        if (!isLyricScrubOrCommitActive() && !isPostSeekGuardActive()) {
            rememberSeedlingActiveLyric(
                    charSequenceToString(mediaData.getCharSequence("currentLyric")), computedPosition);
        }
        return true;
    }

    private void rememberMediaControllerPlaybackState(
            String packageName,
            Object controllerObject) {
        if (!(controllerObject instanceof MediaController)
                || TextUtils.isEmpty(packageName)) {
            return;
        }
        if (!TextUtils.isEmpty(currentLyricProviderPackage)) {
            if (!packageName.equals(currentLyricProviderPackage)) {
                return;
            }
        } else if (!isModuleManagedPlayerPackage(packageName)) {
            return;
        }

        MediaController controller = (MediaController) controllerObject;
        ensureSystemUiPlaybackControllerCallback(packageName, controller);
        rememberTrackDurationFromMetadata(controller.getMetadata());
        PlaybackState playbackState = controller.getPlaybackState();
        if (playbackState == null) {
            return;
        }
        rememberSystemUiPlaybackState(playbackState);
    }

    private final class PlaybackControllerBinding {
        final MediaController controller;
        final Object token;
        final String packageName;
        final long epoch;
        final MediaController.Callback callback;

        PlaybackControllerBinding(
                MediaController controller,
                Object token,
                String packageName,
                long epoch) {
            this.controller = controller;
            this.token = token;
            this.packageName = packageName;
            this.epoch = epoch;
            this.callback = new MediaController.Callback() {
                @Override
                public void onPlaybackStateChanged(PlaybackState state) {
                    onBoundPlaybackStateChanged(
                            PlaybackControllerBinding.this,
                            state);
                }

                @Override
                public void onMetadataChanged(MediaMetadata metadata) {
                    if (isCurrentPlaybackControllerBinding(PlaybackControllerBinding.this)) {
                        rememberTrackDurationFromMetadata(metadata);
                        if (runtimeAppearanceSettings.immersiveLyricControls && metadata != null) {
                            String title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
                            String artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
                            if (!TextUtils.isEmpty(title)
                                    && (currentLyricProviderPayload == null
                                    || !LyricInfoTrackMatcher.payloadContainsLyricLine(
                                            currentLyricProviderPayload, title))) {
                                String trackKey = buildTrackKey(title, artist);
                                if (!TextUtils.isEmpty(trackKey)) {
                                    immersiveControlsController.onTrackChanged(trackKey);
                                    scheduleImmersiveTrackTransitionRecheck();
                                }
                            }
                        }
                        backgroundHost.metadataChanged(controller, metadata);
                    }
                }

                @Override
                public void onSessionDestroyed() {
                    onBoundPlaybackSessionDestroyed(PlaybackControllerBinding.this);
                }
            };
        }

        boolean matches(MediaController candidate, Object candidateToken, String candidatePackage) {
            return packageName.equals(candidatePackage)
                    && (controller == candidate || sameSessionToken(token, candidateToken));
        }
    }

    private void onBoundPlaybackStateChanged(
            PlaybackControllerBinding source,
            PlaybackState state) {
        if (state == null || !isCurrentPlaybackControllerBinding(source)) {
            return;
        }
        if (!TextUtils.isEmpty(currentLyricProviderPackage)
                && !source.packageName.equals(currentLyricProviderPackage)) {
            return;
        }
        rememberSystemUiPlaybackState(state);
        invalidateRememberedLyricViews();
        TextView activeView = firstActiveLyricTextView();
        if (activeView != null) {
            scheduleActiveLyricRefresh(activeView, ACTIVE_LYRIC_FRAME_DELAY_MS);
        }
    }

    private void onBoundPlaybackSessionDestroyed(PlaybackControllerBinding source) {
        synchronized (systemUiPlaybackControllerLock) {
            if (systemUiPlaybackControllerBinding == source) {
                systemUiPlaybackControllerBinding = null;
            }
        }
        backgroundHost.stateChanged();
    }

    private boolean isCurrentPlaybackControllerBinding(PlaybackControllerBinding source) {
        synchronized (systemUiPlaybackControllerLock) {
            return source != null
                    && systemUiPlaybackControllerBinding == source
                    && LockscreenIntegrationPolicy.isCurrentPlaybackControllerEvent(
                    source.epoch,
                    nextSystemUiPlaybackControllerEpoch,
                    source.packageName,
                    systemUiPlaybackControllerBinding == null
                            ? ""
                            : systemUiPlaybackControllerBinding.packageName,
                    systemUiPlaybackControllerBinding != null
                            && sameSessionToken(
                            source.token,
                            systemUiPlaybackControllerBinding.token));
        }
    }

    private static boolean sameSessionToken(Object left, Object right) {
        return left == right || (left != null && left.equals(right));
    }

    private void scheduleSystemUiPlaybackControllerDiscovery(String packageName) {
        if (TextUtils.isEmpty(packageName)) {
            return;
        }
        PlaybackControllerBinding existing;
        synchronized (systemUiPlaybackControllerLock) {
            existing = systemUiPlaybackControllerBinding;
        }
        if (existing != null && packageName.equals(existing.packageName)) {
            rememberSystemUiPlaybackState(existing.controller.getPlaybackState());
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (packageName.equals(lastPlaybackControllerDiscoveryPackage)
                && lastPlaybackControllerDiscoveryElapsedMs >= 0L
                && now - lastPlaybackControllerDiscoveryElapsedMs < 750L) {
            return;
        }
        lastPlaybackControllerDiscoveryPackage = packageName;
        lastPlaybackControllerDiscoveryElapsedMs = now;
        mainHandler.post(() -> discoverSystemUiPlaybackController(packageName));
    }

    @SuppressLint("MissingPermission")
    private void discoverSystemUiPlaybackController(String packageName) {
        try {
            PlaybackControllerBinding existing;
            synchronized (systemUiPlaybackControllerLock) {
                existing = systemUiPlaybackControllerBinding;
            }
            if (existing != null && packageName.equals(existing.packageName)) {
                rememberSystemUiPlaybackState(existing.controller.getPlaybackState());
                return;
            }
            Context context = currentApplicationContext();
            if (context == null) {
                return;
            }
            MediaSessionManager manager = (MediaSessionManager) context.getSystemService(
                    Context.MEDIA_SESSION_SERVICE);
            if (manager == null) {
                return;
            }
            List<MediaController> controllers = manager.getActiveSessions(null);
            ArrayList<String> packages = new ArrayList<>(controllers.size());
            for (MediaController controller : controllers) {
                packages.add(controller == null ? "" : controller.getPackageName());
            }
            int selectedIndex = LockscreenIntegrationPolicy.uniquePackageMatchIndex(
                    packages,
                    packageName);
            if (selectedIndex < 0 || selectedIndex >= controllers.size()) {
                info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL,
                        "Skipped playback controller discovery for package="
                                + packageName
                                + ", candidates=" + packages.size());
                return;
            }
            rememberMediaControllerPlaybackState(packageName, controllers.get(selectedIndex));
        } catch (Throwable t) {
            error("Failed to discover active MediaController for " + packageName, t);
        }
    }

    private void ensureSystemUiPlaybackControllerCallback(
            String packageName,
            MediaController controller) {
        if (TextUtils.isEmpty(packageName) || controller == null) {
            return;
        }
        Object token;
        try {
            token = controller.getSessionToken();
        } catch (Throwable t) {
            error("Failed to read MediaController session token", t);
            return;
        }
        PlaybackControllerBinding previous;
        PlaybackControllerBinding candidate;
        synchronized (systemUiPlaybackControllerLock) {
            previous = systemUiPlaybackControllerBinding;
            if (previous != null && previous.matches(controller, token, packageName)) {
                return;
            }
            candidate = new PlaybackControllerBinding(
                    controller,
                    token,
                    packageName,
                    ++nextSystemUiPlaybackControllerEpoch);
            systemUiPlaybackControllerBinding = candidate;
        }

        if (previous != null) {
            try {
                previous.controller.unregisterCallback(previous.callback);
            } catch (Throwable ignored) {
                // A released/remote session may already have removed the callback.
            }
        }
        try {
            controller.registerCallback(candidate.callback, mainHandler);
        } catch (Throwable t) {
            synchronized (systemUiPlaybackControllerLock) {
                if (systemUiPlaybackControllerBinding == candidate) {
                    systemUiPlaybackControllerBinding = null;
                }
            }
            error("Failed to register MediaController playback callback", t);
            backgroundHost.stateChanged();
            return;
        }
        if (!isCurrentPlaybackControllerBinding(candidate)) {
            try {
                controller.unregisterCallback(candidate.callback);
            } catch (Throwable ignored) {
                // A newer binding already owns playback events.
            }
            return;
        }
        backgroundHost.stateChanged();
        info(BridgeDebugArea.MEDIA, BridgeEvents.SESSION_REDUCED,
                "Registered MediaController playback callback for package=" + packageName
                        + ", epoch=" + candidate.epoch
                        + ", token=" + SensitiveFieldRedactor.trackHash(String.valueOf(token)));
    }

    private void clearSystemUiPlaybackControllerBindingIfDisabled() {
        PlaybackControllerBinding existing;
        synchronized (systemUiPlaybackControllerLock) {
            existing = systemUiPlaybackControllerBinding;
        }
        if (existing != null && !ZhiBridgeRuntime.enabledFor(existing.packageName)) {
            clearSystemUiPlaybackControllerBinding();
        } else {
            backgroundHost.stateChanged();
        }
    }

    private void clearSystemUiPlaybackControllerBinding() {
        PlaybackControllerBinding previous;
        synchronized (systemUiPlaybackControllerLock) {
            previous = systemUiPlaybackControllerBinding;
            if (previous == null) {
                return;
            }
            systemUiPlaybackControllerBinding = null;
            nextSystemUiPlaybackControllerEpoch++;
        }
        try {
            previous.controller.unregisterCallback(previous.callback);
        } catch (Throwable ignored) {
            // Released sessions may already have removed the callback.
        }
        backgroundHost.stateChanged();
    }

    private boolean hasPrimaryPlaybackControllerBinding() {
        synchronized (systemUiPlaybackControllerLock) {
            return systemUiPlaybackControllerBinding != null;
        }
    }

    @SuppressLint("MissingPermission")
    private void syncBackgroundFallbackController() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post(this::syncBackgroundFallbackController);
            return;
        }
        Context context = currentApplicationContext();
        if (context == null) {
            return;
        }
        boolean wantFallback = runtimeAppearanceSettings.appleBackground
                || runtimeAppearanceSettings.immersiveLyricControls;
        MediaSessionManager manager = (MediaSessionManager) context.getSystemService(
                Context.MEDIA_SESSION_SERVICE);
        if (!wantFallback || manager == null) {
            if (backgroundSessionsListener != null && manager != null) {
                try {
                    manager.removeOnActiveSessionsChangedListener(backgroundSessionsListener);
                } catch (Throwable ignored) {
                }
            }
            backgroundSessionsListener = null;
            releaseBackgroundFallbackController();
            backgroundHost.stateChanged();
            return;
        }
        if (backgroundSessionsListener == null) {
            MediaSessionManager.OnActiveSessionsChangedListener listener =
                    controllers -> updateBackgroundFallbackController(controllers);
            backgroundSessionsListener = listener;
            try {
                manager.addOnActiveSessionsChangedListener(listener, null, mainHandler);
            } catch (Throwable t) {
                backgroundSessionsListener = null;
                return;
            }
        }
        try {
            updateBackgroundFallbackController(manager.getActiveSessions(null));
        } catch (Throwable ignored) {
        }
    }

    private void updateBackgroundFallbackController(List<MediaController> controllers) {
        if (!runtimeAppearanceSettings.appleBackground
                && !runtimeAppearanceSettings.immersiveLyricControls) {
            releaseBackgroundFallbackController();
            backgroundHost.stateChanged();
            return;
        }
        MediaController selected = selectBackgroundFallbackController(controllers);
        MediaController current = backgroundFallbackController;
        if (current != null && selected != null) {
            try {
                if (sameSessionToken(current.getSessionToken(), selected.getSessionToken())) {
                    syncBackgroundFallbackPlaybackState(selected.getPlaybackState());
                    if (!hasPrimaryPlaybackControllerBinding()) {
                        backgroundHost.stateChanged();
                    }
                    return;
                }
            } catch (Throwable ignored) {
            }
        } else if (current == null && selected == null) {
            return;
        }
        releaseBackgroundFallbackController();
        if (selected == null) {
            if (!hasPrimaryPlaybackControllerBinding()) {
                backgroundHost.stateChanged();
            }
            return;
        }
        MediaController.Callback callback = new MediaController.Callback() {
            @Override
            public void onPlaybackStateChanged(PlaybackState state) {
                if (backgroundFallbackController != selected) {
                    return;
                }
                syncBackgroundFallbackPlaybackState(state);
                if (!hasPrimaryPlaybackControllerBinding()) {
                    backgroundHost.stateChanged();
                }
            }

            @Override
            public void onMetadataChanged(MediaMetadata metadata) {
                if (backgroundFallbackController != selected) {
                    return;
                }
                if (!hasPrimaryPlaybackControllerBinding()) {
                    if (runtimeAppearanceSettings.immersiveLyricControls && metadata != null) {
                        String trackKey = buildTrackKey(
                                metadata.getString(MediaMetadata.METADATA_KEY_TITLE),
                                metadata.getString(MediaMetadata.METADATA_KEY_ARTIST));
                        if (!TextUtils.isEmpty(trackKey)) {
                            immersiveControlsController.onTrackChanged(trackKey);
                            scheduleImmersiveTrackTransitionRecheck();
                        }
                    }
                    backgroundHost.metadataChanged(selected, metadata);
                    backgroundHost.stateChanged();
                }
            }

            @Override
            public void onSessionDestroyed() {
                if (backgroundFallbackController == selected) {
                    syncBackgroundFallbackController();
                }
            }
        };
        try {
            selected.registerCallback(callback, mainHandler);
            backgroundFallbackController = selected;
            backgroundFallbackCallback = callback;
            syncBackgroundFallbackPlaybackState(selected.getPlaybackState());
            if (!hasPrimaryPlaybackControllerBinding()) {
                MediaMetadata metadata = selected.getMetadata();
                if (runtimeAppearanceSettings.immersiveLyricControls && metadata != null) {
                    String trackKey = buildTrackKey(
                            metadata.getString(MediaMetadata.METADATA_KEY_TITLE),
                            metadata.getString(MediaMetadata.METADATA_KEY_ARTIST));
                    if (!TextUtils.isEmpty(trackKey)) {
                        immersiveControlsController.onTrackChanged(trackKey);
                    }
                }
                backgroundHost.metadataChanged(selected, metadata);
            }
        } catch (Throwable t) {
            backgroundFallbackController = null;
            backgroundFallbackCallback = null;
            backgroundFallbackPlaying = false;
            backgroundFallbackPlaybackState = 0;
        }
        if (!hasPrimaryPlaybackControllerBinding()) {
            backgroundHost.stateChanged();
        }
    }

    private void releaseBackgroundFallbackController() {
        MediaController current = backgroundFallbackController;
        MediaController.Callback callback = backgroundFallbackCallback;
        backgroundFallbackController = null;
        backgroundFallbackCallback = null;
        backgroundFallbackPlaying = false;
        backgroundFallbackPlaybackState = 0;
        if (current != null && callback != null) {
            try {
                current.unregisterCallback(callback);
            } catch (Throwable ignored) {
            }
        }
    }

    private void syncBackgroundFallbackPlaybackState(PlaybackState state) {
        backgroundFallbackPlaybackState = state == null ? 0 : state.getState();
        backgroundFallbackPlaying = state != null
                && isPlaybackStateInMotion(state.getState())
                && isFiniteNonZero(state.getPlaybackSpeed());
        if (!hasPrimaryPlaybackControllerBinding() && runtimeAppearanceSettings.immersiveLyricControls) {
            notifyImmersivePlaybackStateChanged();
        }
    }

    private static MediaController selectBackgroundFallbackController(List<MediaController> controllers) {
        if (controllers == null || controllers.isEmpty()) {
            return null;
        }
        MediaController withMetadata = null;
        MediaController first = null;
        for (MediaController controller : controllers) {
            if (controller == null) {
                continue;
            }
            if (first == null) {
                first = controller;
            }
            PlaybackState state = controller.getPlaybackState();
            if (state != null && isPlaybackStateInMotion(state.getState())) {
                return controller;
            }
            if (withMetadata == null && controller.getMetadata() != null) {
                withMetadata = controller;
            }
        }
        return withMetadata != null ? withMetadata : first;
    }

    private void rememberSystemUiPlaybackState(PlaybackState playbackState) {
        if (playbackState == null) {
            return;
        }
        int state = playbackState.getState();
        long storedPosition = playbackState.getPosition();
        float speed = playbackState.getPlaybackSpeed();
        long computedPosition = LockscreenIntegrationPolicy.extrapolatePlaybackPosition(
                isPlaybackStateInMotion(state),
                storedPosition,
                playbackState.getLastPositionUpdateTime(),
                speed,
                SystemClock.elapsedRealtime());
        rememberSystemUiPlaybackState(
                state,
                storedPosition,
                computedPosition,
                speed,
                playbackState.getLastPositionUpdateTime(),
                false);
    }

    private void rememberTrackDurationFromMetadata(MediaMetadata metadata) {
        if (metadata == null) {
            return;
        }
        try {
            long duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
            if (duration > 0L) {
                currentTrackDurationMs = duration;
            }
        } catch (Throwable ignored) {
            // Optional metadata field.
        }
    }

    private void rememberSystemUiPlaybackState(
            int state,
            long storedPosition,
            long computedPosition,
            float speed,
            long lastPositionUpdateTime,
            boolean syntheticAnchor) {
        long previousPosition;
        long rawComputedPosition = computedPosition;
        long nextPosition = storedPosition >= 0 ? storedPosition : computedPosition;
        boolean ignored = false;
        boolean ignoredNotify = false;
        boolean stale = false;
        boolean acceptedScrubSeek = false;
        boolean likelyTrackRestart = false;
        boolean smoothedTransition = false;
        int previousStateForLog = -1;
        long slew = 0L;
        // The estimate, the stale/restart decision and the commit form one read-modify-write.
        synchronized (playbackClockLock) {
            previousPosition = estimatePlaybackPositionMillis();
            long now = SystemClock.elapsedRealtime();
            boolean incomingPlaying = isPlaybackStateInMotion(state) && isFiniteNonZero(speed);
            LyricScrubSyncPolicy.PlaybackArbitration scrubArbitration =
                    lyricScrubSyncPolicy.observePlaybackState(
                            state,
                            resolvePlaybackStateActivePosition(
                                    state,
                                    storedPosition >= 0 ? storedPosition : computedPosition,
                                    computedPosition),
                            lastPositionUpdateTime,
                            incomingPlaying,
                            speed,
                            now);
            if (scrubArbitration == LyricScrubSyncPolicy.PlaybackArbitration.IGNORE_STALE_POSITION) {
                ignored = true;
                if (lyricScrubSyncPolicy.isBufferingAfterCommit(now)
                        && lastComputedPositionElapsedMs >= 0L
                        && previousPosition >= 0L) {
                    lastComputedPositionMs = previousPosition;
                    lastComputedPositionElapsedMs = -1L;
                    clockSlewMs = 0L;
                }
                if (lyricScrubSyncPolicy.shouldApplyPlaybackFlagsWhenIgnored(
                        state, lastPositionUpdateTime, now)) {
                    lastPlaybackIsPlaying = incomingPlaying;
                    lastPlaybackSpeed = isFiniteNonZero(speed) ? speed : 0f;
                    lastSystemUiPlaybackState = state;
                    ignoredNotify = true;
                }
            } else if (shouldIgnoreStalePlaybackPositionAfterTrackReset(
                    state,
                    previousPosition,
                    storedPosition,
                    computedPosition,
                    lastPositionUpdateTime,
                    now)) {
                stale = true;
                lastPlaybackIsPlaying = incomingPlaying;
                lastPlaybackSpeed = isFiniteNonZero(speed) ? speed : 0f;
                lastComputedPositionMs = 0L;
                lastComputedPositionElapsedMs = now;
                clockSlewMs = 0L;
                clockAnchorSynthetic = true;
                lastSystemUiPlaybackState = state;
            } else {
                acceptedScrubSeek = scrubArbitration
                        == LyricScrubSyncPolicy.PlaybackArbitration.ACCEPT_COMMITTED_SEEK;
                likelyTrackRestart = !acceptedScrubSeek
                        && !lyricScrubSyncPolicy.shouldSuppressTrackRestart(now)
                        && isPlaybackStateInMotion(state)
                        && LockscreenIntegrationPolicy.isLikelyPlaybackTrackRestart(
                        previousPosition,
                        computedPosition);
                previousStateForLog = lastSystemUiPlaybackState;
                if (!acceptedScrubSeek) {
                    long candidateForSmoothing = isPlaybackStateInMotion(state)
                            ? computedPosition
                            : nextPosition;
                    long smoothedPosition = LockscreenIntegrationPolicy.playbackTransitionClockAnchor(
                            lastSystemUiPlaybackState,
                            state,
                            previousPosition,
                            candidateForSmoothing,
                            LyricTimingTuningConstants.LyricGeneral.PLAYBACK_SMALL_CORRECTION_MS,
                            clockAnchorSynthetic);
                    if (isPlaybackStateInMotion(state)) {
                        computedPosition = smoothedPosition;
                    } else {
                        nextPosition = smoothedPosition;
                        if (computedPosition >= 0L) {
                            computedPosition = smoothedPosition;
                        }
                    }
                    smoothedTransition = smoothedPosition != candidateForSmoothing;
                }
                if (isPlaybackStateInMotion(state) && isFiniteNonZero(speed) && computedPosition >= 0) {
                    slew = rawComputedPosition - computedPosition;
                    lastPlaybackIsPlaying = true;
                    lastPlaybackSpeed = speed;
                    lastComputedPositionMs = computedPosition;
                    lastComputedPositionElapsedMs = SystemClock.elapsedRealtime();
                } else if (state >= 0) {
                    lastPlaybackIsPlaying = false;
                    lastPlaybackSpeed = speed;
                    lastComputedPositionMs = nextPosition;
                    lastComputedPositionElapsedMs = -1L;
                } else if (computedPosition >= 0) {
                    lastComputedPositionMs = computedPosition;
                    lastComputedPositionElapsedMs = SystemClock.elapsedRealtime();
                }
                clockSlewMs = slew;
                clockAnchorSynthetic = syntheticAnchor;
                lastSystemUiPlaybackState = state;
            }
        }
        if (ignored) {
            if (ignoredNotify) {
                backgroundHost.stateChanged();
                notifyImmersivePlaybackStateChanged();
                updateScreenTimeoutWakeLock(currentApplicationContext());
            } else if (runtimeAppearanceSettings.immersiveLyricControls) {
                notifyImmersivePlaybackStateChanged();
            }
            return;
        }
        if (stale) {
            maybeLogIgnoredStalePlaybackPositionAfterTrackReset(
                    storedPosition,
                    computedPosition,
                    previousPosition);
            notifyImmersivePlaybackStateChanged();
            updateScreenTimeoutWakeLock(currentApplicationContext());
            requestSecondaryLyricLayoutRefresh();
            backgroundHost.stateChanged();
            return;
        }
        if (likelyTrackRestart) {
            clearSeedlingActiveLyricHint();
            clearActiveRendererTargets();
            activeRendererWordLine = null;
            beginOfficialLyricTrackHandoff("playback position reset");
        }
        if (slew != 0L) {
            info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL,
                    "Slewing small playback clock correction, previousPosition="
                            + previousPosition
                            + ", rawPosition=" + rawComputedPosition
                            + ", slewMs=" + slew);
        } else if (smoothedTransition) {
            info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL,
                    "Smoothed playback clock transition, previousState="
                            + previousStateForLog
                            + ", state=" + state
                            + ", previousPosition=" + previousPosition
                            + ", rawPosition=" + rawComputedPosition
                            + ", acceptedPosition=" + (isPlaybackStateInMotion(state)
                            ? computedPosition : nextPosition));
        }
        backgroundHost.stateChanged();
        maybeLogSeedlingPlaybackState(state, nextPosition, computedPosition, speed);
        long activePosition = resolvePlaybackStateActivePosition(
                state,
                nextPosition,
                computedPosition);
        boolean smoothScrubConvergence = acceptedScrubSeek
                && previousPosition >= 0L
                && activePosition >= 0L
                && Math.abs(activePosition - previousPosition)
                        <= LyricScrubSyncPolicy.COMMIT_CONVERGENCE_TOLERANCE_MS;
        boolean playbackPositionJump = !smoothScrubConvergence
                && shouldObserveLyricsPlaybackPositionJump(
                        state,
                        previousPosition,
                        activePosition);
        if (playbackPositionJump) {
            observeLyricsPlaybackPositionJump(previousPosition, activePosition);
        } else if (acceptedScrubSeek) {
            invalidateRememberedLyricViews();
            TextView activeView = firstActiveLyricTextView();
            if (activeView != null) {
                scheduleActiveLyricRefresh(activeView, ACTIVE_LYRIC_FRAME_DELAY_MS);
            } else {
                scheduleActiveLyricRefresh(ACTIVE_LYRIC_FRAME_DELAY_MS);
            }
        }
        notifyImmersivePlaybackStateChanged();
        updateScreenTimeoutWakeLock(currentApplicationContext());
        requestSecondaryLyricLayoutRefresh();
    }

    private static long resolvePlaybackStateActivePosition(
            int state,
            long nextPosition,
            long computedPosition) {
        if (isPlaybackStateInMotion(state) && computedPosition >= 0L) {
            return computedPosition;
        }
        return nextPosition;
    }

    private boolean shouldObserveLyricsPlaybackPositionJump(
            int state,
            long previousPosition,
            long nextPosition) {
        if (currentWordLyricModel == null
                || !systemUiLyricModeKeepAwakeActive
                || previousPosition < 0L
                || nextPosition < 0L) {
            return false;
        }
        return LockscreenIntegrationPolicy.isPlaybackPositionJump(
                state,
                previousPosition,
                nextPosition,
                LYRIC_PLAYBACK_POSITION_JUMP_MS);
    }

    private boolean shouldIgnoreStalePlaybackPositionAfterTrackReset(
            int state,
            long previousPosition,
            long storedPosition,
            long computedPosition,
            long lastPositionUpdateTime,
            long now) {
        if (!isPlaybackStateInMotion(state)
                || now > lyricTrackPositionResetGuardUntilElapsedMs
                || previousPosition < 0
                || previousPosition > 1_000L) {
            return false;
        }
        if (LockscreenIntegrationPolicy.isFreshPlaybackPositionAfterTrackReset(
                lastPositionUpdateTime,
                lyricTrackPositionResetGuardStartedAtElapsedMs)) {
            return false;
        }
        long candidatePosition = Math.max(storedPosition, computedPosition);
        return candidatePosition >= SYSTEMUI_TRACK_RESET_STALE_POSITION_MS;
    }

    private static boolean isPlaybackStateInMotion(int state) {
        return state == 3 || state == 4 || state == 5;
    }

    private static boolean isFiniteNonZero(float speed) {
        return speed != 0f && !Float.isNaN(speed) && !Float.isInfinite(speed);
    }

    private static long computeSeedlingPosition(
            int state,
            long storedPosition,
            long lastPositionUpdateTime,
            float speed) {
        return LockscreenIntegrationPolicy.extrapolatePlaybackPosition(
                isPlaybackStateInMotion(state),
                storedPosition,
                lastPositionUpdateTime,
                speed,
                SystemClock.elapsedRealtime());
    }

    private void rememberSeedlingActiveLyric(String currentLyric, long position) {
        WordLyricModel model = currentWordLyricModel;
        String normalized = WordLyricRenderSupport.normalizeLine(currentLyric);
        if (model == null || TextUtils.isEmpty(normalized)) {
            return;
        }

        WordLine line = model.findLineByText(normalized, position);
        if (line == null) {
            line = model.findLineByTranslation(normalized, position);
        }
        if (line == null) {
            return;
        }
        lastSeedlingActiveLineTimeMs = line.timeMillis;
        lastSeedlingActiveLineObservedAtMs = SystemClock.elapsedRealtime();
    }

    private void clearSeedlingActiveLyricHint() {
        lastSeedlingActiveLineTimeMs = -1L;
        lastSeedlingActiveLineObservedAtMs = -1L;
    }

    private void observeLyricsPlaybackPositionJump(
            long previousPosition,
            long requestedPosition) {
        if (!systemUiLyricModeKeepAwakeActive || requestedPosition < 0L) {
            return;
        }
        WordLyricModel model = currentWordLyricModel;
        if (model == null || model.lines.isEmpty()) {
            return;
        }
        long position = estimatePlaybackPositionMillis();
        if (position < 0L) {
            position = requestedPosition;
        }
        if (position < 0L) {
            return;
        }
        int targetLineIndex = model.displayIndexAt(position);
        WordLine line = model.lineAt(targetLineIndex);
        if (targetLineIndex < 0 || line == null) {
            return;
        }
        activeLyricLine = line.normalizedText;
        activeLyricLineTimeMs = line.timeMillis;
        clearSeedlingActiveLyricHint();
        clearActiveRendererTargets();
        activeRendererWordLine = null;
        int targetAdapterIndex = model.adapterIndexOfLine(line);
        if (targetAdapterIndex < 0) {
            targetAdapterIndex = targetLineIndex;
        }
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler == null || !recycler.isAttachedToWindow()) {
                continue;
            }
            invalidateLyricsRecyclerDescendants(recycler);
            requestLyricAnimationFrame(recycler);
            scheduleLyricsRecyclerOwnershipSnapshots(
                    recycler,
                    "playback-jump-observed",
                    targetAdapterIndex);
        }
        TextView activeView = firstActiveLyricTextView();
        if (activeView != null) {
            scheduleActiveLyricRefresh(activeView, ACTIVE_LYRIC_FRAME_DELAY_MS);
        } else {
            scheduleActiveLyricRefresh(ACTIVE_LYRIC_FRAME_DELAY_MS);
        }
        if (isLyricLayoutDiagnosticsEnabled()) {
            info(BridgeDebugArea.AOD, BridgeEvents.SURFACE_STATE_CHANGED, "Observed playback jump; SystemUI retains RecyclerView positioning"
                    + ", previousPosition=" + previousPosition
                    + ", targetPosition=" + position
                    + ", targetLineIndex=" + targetLineIndex
                    + ", targetAdapterIndex=" + targetAdapterIndex
                    + ", line=" + shortenForLog(line.normalizedText));
        }
    }

    private Object onTextViewOnDraw(XposedInterface.Chain chain) throws Throwable {
        long performanceStartedAt = performanceSampler.begin();
        try {
            return drawOfficialLyricTextView(chain);
        } finally {
            performanceSampler.end(
                    BridgePerformanceSampler.Metric.TEXT_VIEW_DRAW,
                    performanceStartedAt);
        }
    }

    private Object drawOfficialLyricTextView(XposedInterface.Chain chain) throws Throwable {
        if (!ZhiBridgeRuntime.enabled()) {
            return chain.proceed();
        }
        if (!ZhiBridgeRuntime.active() && !hasPendingCustomLyricOwnership()) {
            return chain.proceed();
        }
        if (!officialLyricDrawCoordinator.shouldHandleDraw()) {
            return chain.proceed();
        }
        Object thisObject = chain.getThisObject();
        Object canvasArg = chain.getArg(0);
        if (!(thisObject instanceof TextView) || !(canvasArg instanceof Canvas)) {
            return chain.proceed();
        }
        return officialLyricDrawCoordinator.draw(
                (TextView) thisObject,
                (Canvas) canvasArg,
                chain::proceed);
    }

    private boolean hasPendingCustomLyricOwnership() {
        long now = SystemClock.elapsedRealtime();
        return currentWordLyricModel != null
                || lockscreenTrackLoadingPolicy.isLoading()
                || pendingEntryDotsHandoffModel != null
                || lyricModelReplacementInProgress
                || now < officialLyricDrawSuppressedUntilElapsedMs
                || now < lyricRecyclerFadeInUntilElapsedMs
                || pendingCustomLyricTakeoverFade;
    }

    private Object onTextViewSetText(XposedInterface.Chain chain) throws Throwable {
        Object thisObject = chain.getThisObject();
        Object result;
        if (thisObject instanceof TextView) {
            TextView textView = (TextView) thisObject;
            boolean wantEmptyTitleFallback = ZhiBridgeRuntime.emptyTitleFallbackEnabled();
            boolean cardContrastActive = runtimeAppearanceSettings.appleBackground
                    && runtimeAppearanceSettings.adaptiveTextColor;
            boolean lyricActive = ZhiBridgeRuntime.active();
            if (!wantEmptyTitleFallback && !cardContrastActive && !lyricActive) {
                return chain.proceed();
            }
            Object arg0 = chain.getArg(0);
            CharSequence incoming = arg0 instanceof CharSequence ? (CharSequence) arg0 : null;
            LyricInfoContract.Payload providerPayload = currentLyricProviderPayload;
            String fallbackTitle = wantEmptyTitleFallback
                    ? backgroundHost.cardContrastSynchronizer().resolveCardTitleFallbackIfBlank(
                            textView,
                            incoming,
                            providerPayload == null ? "" : providerPayload.songName,
                            providerPayload == null ? "" : providerPayload.artist,
                            lastSystemUiSongName,
                            lastSystemUiArtistName)
                    : null;
            if (fallbackTitle != null) {
                Object[] nextArgs = chain.getArgs().toArray(new Object[0]);
                nextArgs[0] = fallbackTitle;
                result = chain.proceed(nextArgs);
            } else {
                result = chain.proceed();
            }
            if (cardContrastActive) {
                backgroundHost.cardContrastSynchronizer().onTextViewTextUpdated(textView);
            }
            if (cardContrastActive || wantEmptyTitleFallback) {
                backgroundHost.cardContrastSynchronizer().onCardSubtitleTextUpdated(
                        textView,
                        providerPayload == null ? "" : providerPayload.songName,
                        providerPayload == null ? "" : providerPayload.artist,
                        lastSystemUiSongName,
                        lastSystemUiArtistName);
            }
            if (!lyricActive) {
                return result;
            }
            // An attached non-lyric TextView keeps its negative parent-chain result until the
            // next attach. Clearing it on every setText made every SystemUI text bind rescan up
            // to twelve ancestors. onViewAttachedToWindow already invalidates the sentinel after
            // a real reparent, while pre-attach lookups are never negatively cached.
            boolean lyricRow = hasCachedLyricTextView(textView)
                    || isInLyricsRecyclerView(textView);
            if (!lyricRow) {
                return result;
            }
            ZhiBridgeRuntime.captureLyricViewState(textView);
            // RecyclerView rebinds the same TextView without detaching it. Every text mutation is
            // therefore a new bind epoch and must discard normalized/frame/parent cache state.
            forgetLyricTextViewCaches(textView);
            beginLyricTextBindEpoch(textView);
            if (currentWordLyricModel != null) {
                scheduleOfficialLyricSlotPrebind(textView);
            }
            return result;
        }
        return chain.proceed();
    }

    private Object onViewAttachedToWindow(XposedInterface.Chain chain) throws Throwable {
        Object result = chain.proceed();
        Object thisObject = chain.getThisObject();
        if (!(thisObject instanceof View)) {
            return result;
        }

        View view = (View) thisObject;
        if (useHeaderTopLeftTranslationButton(view.getContext())) {
            headerTranslationButtonController.observeAttachedView(view);
        }
        boolean anyBackground = runtimeAppearanceSettings.anyBackgroundEnabled();
        boolean glowActive = runtimeAppearanceSettings.appleBackground && runtimeAppearanceSettings.cardGlowSync;
        boolean cardTrackActive = (runtimeAppearanceSettings.appleBackground && runtimeAppearanceSettings.adaptiveTextColor)
                || ZhiBridgeRuntime.emptyTitleFallbackEnabled();
        if (anyBackground) {
            backgroundHost.observeAttached(view);
        }
        if (glowActive) {
            backgroundHost.glowSynchronizer().observeAttachedView(view);
        }
        if (cardTrackActive) {
            backgroundHost.cardContrastSynchronizer().observeAttachedView(view);
        }
        boolean lyricActive = ZhiBridgeRuntime.active();
        boolean immersiveActive = runtimeAppearanceSettings.immersiveLyricControls;
        boolean notifTextActive = runtimeAppearanceSettings.lockscreenMusicNotificationTextLine;
        boolean textView = view instanceof TextView;
        boolean lyricsRecyclerView = !textView && isLyricsRecyclerView(view);
        if (lyricsRecyclerView) {
            standaloneImmersiveRecyclerRef = new WeakReference<>(view);
            ensureScreenTimeoutReceiver(view.getContext());
            if (!lyricsRecyclerHookInstallAttempted && ZhiBridgeRuntime.enabled()) {
                tryInstallLyricsRecyclerViewHook(view.getClass());
            }
            if (notifTextActive && view.getVisibility() == View.VISIBLE && view.isShown()) {
                notificationCapsuleController.onLyricModeHintChanged(
                        true, isDeviceKeyguardLocked(view.getContext()), view.getContext());
            }
        }
        if (!lyricActive && !immersiveActive) {
            return result;
        }
        if (immersiveActive && view instanceof ViewGroup) {
            immersiveControlsController.observeAttachedView(view);
        }
        if (lyricActive && isDirectionAwareSeekBar(view)) {
            observeAttachedDirectionAwareSeekBar(view);
        }
        if (lyricActive && textView) {
            OfficialLyricViewportSupport.forgetNegativeLyricsRecyclerMatch((TextView) view);
        }
        if (!lyricActive) {
            if (lyricsRecyclerView && view.getVisibility() == View.VISIBLE) {
                if (view.isShown()) {
                    ensureScreenTimeoutReceiver(view.getContext());
                    boolean hasTimed = hasTimedLyricsForImmersive(view);
                    immersiveControlsController.onLyricsRecyclerVisible(
                            view,
                            isDeviceKeyguardLocked(view.getContext()),
                            currentPlayingForImmersive(),
                            hasTimed);
                    if (!hasTimed) {
                        scheduleStandaloneTimedLyricRecheck(view);
                    }
                } else {
                    scheduleImmersiveRecyclerShownPostCheck(view, true);
                }
            }
            return result;
        }
        if (OfficialLyricViewportSupport.hasDirtyCascadeViews()
                && !lyricsRecyclerView
                && view != null
                && view.getParent() instanceof View
                && isLyricsRecyclerView((View) view.getParent())) {
            OfficialLyricViewportSupport.sanitizeDirtyCascadeChild(
                    view, (View) view.getParent());
        }
        if (!textView && !lyricsRecyclerView) {
            return result;
        }
        if (lyricsRecyclerView) {
            ZhiBridgeRuntime.captureLyricViewState(view);
            View recyclerView = view;
            rememberLyricsRecyclerView(recyclerView);
            suppressOfficialRowScaleAnimations(OFFICIAL_LYRIC_ROW_SCALE_ATTACH_SUPPRESS_MS);
            configureOfficialLyricLineSpacing(recyclerView);
            configureOfficialLyricScaleOwnership(recyclerView);
            tryInstallLyricsRecyclerViewHook(recyclerView.getClass());
            scheduleLyricsRecyclerPrime(recyclerView);
            scheduleLyricSurfaceRenderPass(recyclerView, "attached");
            requestSecondaryLyricLayoutRefresh();
            recyclerView.post(() -> reconcileWaitingDotsOnRecycler(recyclerView));
            scheduleLyricsRecyclerOwnershipSnapshots(
                    recyclerView,
                    "attached",
                    readLyricsRecyclerCurrentIndex(recyclerView));
            if (recyclerView.getVisibility() == View.VISIBLE && recyclerView.isShown()) {
                ensureScreenTimeoutReceiver(recyclerView.getContext());
                immersiveControlsController.onLyricsRecyclerVisible(
                        recyclerView,
                        isDeviceKeyguardLocked(recyclerView.getContext()),
                        currentPlayingForImmersive(),
                        hasTimedLyricsForImmersive(recyclerView));
                activateSystemUiLyricModeFromSurface("LyricsRecyclerView attachment");
            } else if (immersiveActive && recyclerView.getVisibility() == View.VISIBLE) {
                scheduleImmersiveRecyclerShownPostCheck(recyclerView, false);
            }
            if (!systemUiLyricModeKeepAwakeActive) {
                scheduleLyricSurfaceReactivation("LyricsRecyclerView attachment");
            }
            if (lockscreenEntryTransition.isLoadingOrActive()
                    || pendingEntryDotsHandoffModel != null) {
                runOnMainThread(this::syncAndTickLockscreenEntryDotsOverlaysOnMain);
            }
            if (useHeaderTopLeftTranslationButton(recyclerView.getContext())) {
                headerTranslationButtonController.discoverNearAnchor(recyclerView);
            }
            scheduleActiveLyricRefresh(ACTIVE_LYRIC_FRAME_DELAY_MS);
        }
        if (textView && (hasCachedLyricTextView((TextView) view)
                || isInLyricsRecyclerView((TextView) view))) {
            TextView lyricTextView = (TextView) view;
            ZhiBridgeRuntime.captureLyricViewState(lyricTextView);
            View ownerRecycler = findContainingLyricsRecyclerView(lyricTextView);
            if (OfficialLyricViewportSupport.hasDirtyCascadeViews()) {
                OfficialLyricViewportSupport.sanitizeDirtyCascadeChild(
                        OfficialLyricViewportSupport.findLyricsRecyclerItemView(lyricTextView),
                        ownerRecycler);
            }
            if (ownerRecycler != null) {
                rememberLyricsRecyclerView(ownerRecycler);
                ensureLyricSurfaceRenderPass(ownerRecycler, "text-attached");
                requestSecondaryLyricLayoutRefresh();
            }
            // Vendor binding can prepare scale pivots before the row has a laid-out width.
            // Re-apply once the attach traversal has supplied stable dimensions so centered
            // inactive rows do not scale around the logical-start edge.
            lyricTextView.post(() -> {
                if (lyricTextView.isAttachedToWindow()
                        && isInLyricsRecyclerView(lyricTextView)) {
                    applyOfficialLyricScalePivot(lyricTextView);
                }
            });
            lyricTextView.removeOnLayoutChangeListener(
                    OFFICIAL_LYRIC_SCALE_PIVOT_LAYOUT_LISTENER);
            lyricTextView.addOnLayoutChangeListener(
                    OFFICIAL_LYRIC_SCALE_PIVOT_LAYOUT_LISTENER);
            forgetLyricTextViewCaches(lyricTextView);
            ensureLyricTextBindEpoch(lyricTextView);
            if (currentWordLyricModel != null) {
                if (ownerRecycler != null && ownerRecycler.isInLayout()) {
                    ownerRecycler.post(() -> scheduleOfficialLyricSlotPrebind(lyricTextView));
                } else {
                    scheduleOfficialLyricSlotPrebind(lyricTextView);
                }
            }
        }
        return result;
    }

    private static boolean payloadMatchesTrack(
            LyricInfoContract.Payload payload, String title, String artist) {
        return LyricInfoTrackMatcher.payloadMatchesTrack(payload, title, artist);
    }

    private static String payloadTrackKey(LyricInfoContract.Payload payload) {
        if (payload == null) {
            return "";
        }
        if (!TextUtils.isEmpty(payload.trackKey)) {
            return payload.trackKey;
        }
        if (TextUtils.isEmpty(payload.songName)) {
            return "";
        }
        return buildTrackKey(payload.songName, payload.artist);
    }

    private void clearSystemUiLyricModelForTrackChange(String title, String artist) {
        WordLyricModel previousModel = currentWordLyricModel;
        long previousPosMs = estimatePlaybackPositionMillis();
        recordPendingTrackSwitchDotOrigin(previousModel, previousPosMs);
        cancelActiveScrubAndResetMotion();
        currentTrackDurationMs = -1L;
        systemUiLyricParseFailedForCurrentPayload = false;
        ZhiBridgeRuntime.beginLyricHandoff(buildTrackKey(title, artist));
        systemUiLyricPublicationGate.invalidate();
        resetSystemUiPlaybackPositionForTrackChange(
                title,
                artist,
                "SystemUI track changed");
        beginOfficialLyricTrackHandoff("SystemUI track changed");
        currentLyricProviderPayload = null;
        currentLyricOriginalPayload = null;
        currentLyricObservedTrackKey = "";
        systemUiHasOfficialLyric = false;
        cancelBrightLyricGeometryCommit();
        currentWordLyricModel = null;
        currentWordLyricModelSignature = "";
        currentWordLyricModelTrackKey = "";
        resetAdaptiveLineTimedRecyclerFollow();
        clearSeedlingActiveLyricHint();
        clearActiveRendererTargets();
        activeRendererWordLine = null;
        officialLyricTextRenderer.clearGlowCache();
        if (lockscreenTrackLoadingPolicy.isLoading()) {
            enterLockscreenLoadingDotsFromLoad(
                    buildTrackKey(title, artist), previousModel, previousPosMs);
        }
        activeLyricLine = "";
        activeLyricLineTimeMs = -1L;
        clearScreenTimeoutLyricEvidence();
        mainHandler.post(() -> {
            officialLyricTextRenderer.clearRowViewportEffectStates();
            refreshTranslationActionViewVisibility();
            backgroundHost.cardContrastSynchronizer().reapplyIfActive();
            for (TextView textView : snapshotActiveTextViews()) {
                textView.requestLayout();
                textView.invalidate();
            }
        });
        mainHandler.postDelayed(
                () -> backgroundHost.cardContrastSynchronizer().reapplyIfActive(),
                140L);
        info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL,
                "Cleared previous lyric model after track change, track="
                        + SensitiveFieldRedactor.trackHash(buildTrackKey(title, artist)));
        updateScreenTimeoutWakeLock(currentApplicationContext());
    }

    private Object onViewWindowVisibilityChanged(XposedInterface.Chain chain) throws Throwable {
        Object result = chain.proceed();
        if (runtimeAppearanceSettings.anyBackgroundEnabled() && chain.getThisObject() instanceof View) {
            backgroundHost.onViewWindowVisibilityChanged((View) chain.getThisObject());
        }
        if (ZhiBridgeRuntime.active()) {
            Object visibility = chain.getArg(0);
            if (visibility instanceof Integer && (Integer) visibility != View.VISIBLE
                    && chain.getThisObject() instanceof View
                    && (officialLyricTextRenderer.wakeTransition.isArmed()
                    || officialLyricTextRenderer.wakeTransition.isRunning())) {
                // A window can disappear without changing its children's visibility or detaching.
                pauseLyricWakeTransitionIfHidden((View) chain.getThisObject());
            }
        }
        return result;
    }

    private Object onViewSetRenderEffect(XposedInterface.Chain chain) throws Throwable {
        if (!ZhiBridgeRuntime.enabled()) {
            return chain.proceed();
        }
        Object thisObject = chain.getThisObject();
        if (!(thisObject instanceof ViewGroup) || !isLyricsRecyclerView((ViewGroup) thisObject)) {
            return chain.proceed();
        }
        ViewGroup group = (ViewGroup) thisObject;
        boolean active = chain.getArg(0) != null;
        float parentRadius = active
                ? OfficialLyricViewportSupport.readParentRecyclerBlurRadius(group)
                : 0f;
        Object result = chain.proceed();
        boolean wasDeferring = OfficialLyricViewportSupport.recordViewGroupRenderEffect(
                group, active, parentRadius);
        boolean nowDeferring = active
                && OfficialLyricBlurPolicy.isParentBlurRadiusDeferring(parentRadius);
        if (wasDeferring && !nowDeferring && currentWordLyricModel != null) {
            // Reconcile per-row blur synchronously as soon as ColorOS parent blur drops below 12px.
            officialLyricTextRenderer.syncViewportBlurForBoundsChange(
                    group, true, currentWordLyricModel);
        }
        return result;
    }

    private Object onViewDetachedFromWindow(XposedInterface.Chain chain) throws Throwable {
        Object thisObject = chain.getThisObject();
        boolean lyricActive = ZhiBridgeRuntime.active();
        boolean anyLyricsRecycler = (lyricActive || runtimeAppearanceSettings.immersiveLyricControls)
                && thisObject instanceof View
                && isLyricsRecyclerView((View) thisObject);
        boolean lyricsRecyclerView = lyricActive
                && thisObject instanceof View
                && isLyricsRecyclerView((View) thisObject)
                && isRememberedLyricsRecyclerView((View) thisObject);
        if (lyricActive
                && thisObject instanceof TextView
                && hasCachedLyricTextView((TextView) thisObject)) {
            if (OfficialLyricViewportSupport.hasDirtyCascadeViews()) {
                OfficialLyricViewportSupport.sanitizeDetachedCascadeChild(
                        OfficialLyricViewportSupport.findLyricsRecyclerItemView(
                                (TextView) thisObject));
            }
            ((TextView) thisObject).removeOnLayoutChangeListener(
                    OFFICIAL_LYRIC_SCALE_PIVOT_LAYOUT_LISTENER);
            forgetLyricTextViewCaches((TextView) thisObject);
            forgetActiveRendererTarget((TextView) thisObject);
        }
        Object result = chain.proceed();
        if (thisObject instanceof View) {
            if (thisObject instanceof ViewGroup && isLyricsRecyclerView((View) thisObject)) {
                OfficialLyricViewportSupport.recordViewGroupRenderEffect(
                        (ViewGroup) thisObject, false, 0f);
            }
            if (lyricActive && OfficialLyricViewportSupport.hasDirtyCascadeViews()) {
                OfficialLyricViewportSupport.sanitizeDetachedCascadeChild((View) thisObject);
            }
            headerTranslationButtonController.observeDetachedView((View) thisObject);
            immersiveControlsController.observeDetachedView((View) thisObject);
            if (anyLyricsRecycler) {
                View recyclerView = (View) thisObject;
                boolean keyguardLocked = isDeviceKeyguardLocked(recyclerView.getContext());
                immersiveControlsController.onLyricsRecyclerHidden(
                        recyclerView, keyguardLocked);
                notificationCapsuleController.onLyricModeHintChanged(
                        false, keyguardLocked, recyclerView.getContext());
            }
            if (activeScrubSeekBar.get() == thisObject) {
                activeScrubSeekBar = new WeakReference<>(null);
                if (isLyricScrubbingNow()) {
                    cancelActiveScrubAndResetMotion();
                }
            }
            if (runtimeAppearanceSettings.anyBackgroundEnabled()) {
                backgroundHost.detach((View) thisObject);
            }
            if (lyricActive) {
                pauseLyricWakeTransitionIfHidden((View) thisObject);
            }
        }
        if (lyricsRecyclerView) {
            resetAppleLyricCascade((View) thisObject);
            removeLockscreenEntryDotsOverlayOnMain((View) thisObject);
            ((View) thisObject).removeOnLayoutChangeListener(LYRICS_RECYCLER_BOUNDS_LAYOUT_LISTENER);
            forgetScrubScrollSession((View) thisObject);
            forgetLyricWakeSurfaceVisibility((View) thisObject);
            cancelPendingNativeOverlapHandoff((View) thisObject);
            forgetActiveRendererTarget((View) thisObject);
        }
        if (lyricsRecyclerView
                && !hasActiveLyricRefreshSurface()
                && !retainLyricModeForTransientSurfaceMiss("recycler detached")) {
            deactivateSystemUiLyricModeAfterSurfaceHidden();
        }
        if (lyricsRecyclerView && !hasAttachedLyricsRecyclerView()) {
            cancelLyricSurfaceReactivationCallbacks();
        }
        return result;
    }

    private Object onViewSetContentDescription(XposedInterface.Chain chain) throws Throwable {
        Object descriptionArg = chain.getArg(0);
        boolean translationDescription = descriptionArg instanceof CharSequence
                && isTranslationActionDescription((CharSequence) descriptionArg);
        if (!translationDescription && !translationActionTrackingActive) {
            return chain.proceed();
        }
        Object result = chain.proceed();
        Object thisObject = chain.getThisObject();
        if (!(thisObject instanceof View)) {
            return result;
        }

        View view = (View) thisObject;
        if (LockscreenHeaderTranslationButtonController.isHeaderTranslationButton(view)) {
            return result;
        }
        if (translationDescription) {
            translationButtonDebug("contentDescription matched translation action, view="
                    + describeViewForLog(view)
                    + ", description=" + descriptionArg);
            rememberTranslationActionView(view, false);
        } else if (isRememberedTranslationActionView(view)
                && !isIconMatchedTranslationActionView(view)) {
            translationButtonDebug("contentDescription changed on tracked action, scheduling recheck"
                    + ", view=" + describeViewForLog(view)
                    + ", description=" + descriptionArg);
            // Binding briefly replaces the accessibility label before the matching icon/label is
            // restored. Validate after the bind settles instead of forgetting the action eagerly.
            mainHandler.postDelayed(
                    () -> forgetTranslationActionViewIfRebound(view),
                    LYRIC_VISIBILITY_RECOVERY_FIRST_DELAY_MS);
        }
        return result;
    }

    private Object onViewSetVisibility(XposedInterface.Chain chain) throws Throwable {
        Object thisObject = chain.getThisObject();
        Object visibilityArg = chain.getArg(0);
        if (!(thisObject instanceof View) || !(visibilityArg instanceof Number)) {
            return chain.proceed();
        }

        boolean lyricActive = ZhiBridgeRuntime.active();
        boolean anyBackground = runtimeAppearanceSettings.anyBackgroundEnabled();
        boolean immersiveActive = runtimeAppearanceSettings.immersiveLyricControls;
        boolean notifTextActive = runtimeAppearanceSettings.lockscreenMusicNotificationTextLine;
        if (!lyricActive && !anyBackground && !immersiveActive && !notifTextActive) {
            return chain.proceed();
        }
        View view = (View) thisObject;
        int requestedVisibility = ((Number) visibilityArg).intValue();
        boolean visibilityChanged = view.getVisibility() != requestedVisibility;
        boolean lyricsRecyclerView = (lyricActive || immersiveActive || notifTextActive)
                && isLyricsRecyclerView(view);
        if (!lyricActive) {
            Object result = chain.proceed();
            if (lyricsRecyclerView) {
                ensureScreenTimeoutReceiver(view.getContext());
                boolean keyguardLocked = isDeviceKeyguardLocked(view.getContext());
                if (requestedVisibility == View.VISIBLE) {
                    standaloneImmersiveRecyclerRef = new WeakReference<>(view);
                    boolean hasTimed = hasTimedLyricsForImmersive(view);
                    immersiveControlsController.onLyricsRecyclerVisible(
                            view,
                            keyguardLocked,
                            currentPlayingForImmersive(),
                            hasTimed);
                    notificationCapsuleController.onLyricModeHintChanged(
                            true, keyguardLocked, view.getContext());
                    if (!hasTimed) {
                        scheduleStandaloneTimedLyricRecheck(view);
                    }
                } else {
                    immersiveControlsController.onLyricsRecyclerHidden(
                            view, keyguardLocked);
                    notificationCapsuleController.onLyricModeHintChanged(
                            false, keyguardLocked, view.getContext());
                }
            }
            if (anyBackground && (lyricsRecyclerView || visibilityChanged)) {
                backgroundHost.onViewVisibilityChanged(view);
            }
            return result;
        }
        if (!lyricsRecyclerView && (!lyricActive || !translationActionTrackingActive)) {
            Object result = chain.proceed();
            if (anyBackground && visibilityChanged) {
                backgroundHost.onViewVisibilityChanged(view);
            }
            if (lyricActive && visibilityChanged && requestedVisibility != View.VISIBLE) {
                pauseLyricWakeTransitionIfHidden(null);
            }
            return result;
        }
        ZhiBridgeRuntime.captureLyricViewState(view);
        int previousVisibility = lyricsRecyclerView ? view.getVisibility() : View.VISIBLE;
        float previousAlpha = lyricsRecyclerView ? view.getAlpha() : 1f;
        Object result;
        if (requestedVisibility == View.VISIBLE
                && isRememberedTranslationActionView(view)
                && stillShowsTranslationToggle(view)
                && PlayerTranslationTogglePolicy.shouldForceHideTrackedTranslationActionView(
                        shouldManageTranslationActionViewVisibility(),
                        currentTranslationCountForAction(),
                        userWantsTranslationButton(currentTranslationPreferencePackage()))) {
            Object[] args = chain.getArgs().toArray();
            // Keep the action slot measured so previous/play/next remain centered.
            args[0] = View.INVISIBLE;
            translationButtonDebug("redirect translation action visibility VISIBLE->INVISIBLE"
                    + ", state=" + describeTranslationButtonState()
                    + ", view=" + describeViewForLog(view));
            result = chain.proceed(args);
        } else {
            result = chain.proceed();
        }
        if (lyricsRecyclerView) {
            ensureScreenTimeoutReceiver(view.getContext());
            mainHandler.post(this::refreshTranslationActionViewVisibility);
            if (requestedVisibility == View.VISIBLE) {
                boolean enteringLyrics = previousVisibility != View.VISIBLE
                        || previousAlpha < 0.9f
                        || view.getTranslationY() > dp(view.getContext(), 12f);
                rememberLyricsRecyclerView(view);
                configureOfficialLyricScaleOwnership(view);
                if (enteringLyrics) {
                    maybeArmLockscreenLyricEnterSpring(view);
                }
                scheduleLyricsRecyclerPrime(view);
                scheduleLyricSurfaceRenderPass(view, "visible");
                scheduleLyricsRecyclerOwnershipSnapshots(
                        view,
                        "visibility-visible",
                        readLyricsRecyclerCurrentIndex(view));
                activateSystemUiLyricModeFromSurface("LyricsRecyclerView visibility");
                standaloneImmersiveRecyclerRef = new WeakReference<>(view);
                immersiveControlsController.onLyricsRecyclerVisible(
                        view,
                        isDeviceKeyguardLocked(view.getContext()),
                        currentPlayingForImmersive(),
                        hasTimedLyricsForImmersive(view));
                notificationCapsuleController.onLyricModeHintChanged(
                        true, isDeviceKeyguardLocked(view.getContext()), view.getContext());
                if (!systemUiLyricModeKeepAwakeActive) {
                    scheduleLyricSurfaceReactivation("LyricsRecyclerView visibility");
                }
                if (lockscreenEntryTransition.isLoadingOrActive()
                        || pendingEntryDotsHandoffModel != null) {
                    syncAndTickLockscreenEntryDotsOverlaysOnMain();
                }
            } else {
                resetAppleLyricCascade(view);
                removeLockscreenEntryDotsOverlayOnMain(view);
                forgetActiveRendererTarget(view);
                immersiveControlsController.onLyricsRecyclerHidden(
                        view, isDeviceKeyguardLocked(view.getContext()));
                notificationCapsuleController.onLyricModeHintChanged(
                        false, isDeviceKeyguardLocked(view.getContext()), view.getContext());
                if (!hasActiveLyricRefreshSurface()
                        && !retainLyricModeForTransientSurfaceMiss(
                        "recycler visibility changed")) {
                    deactivateSystemUiLyricModeAfterSurfaceHidden();
                }
            }
        }
        if (anyBackground && (lyricsRecyclerView || visibilityChanged)) {
            backgroundHost.onViewVisibilityChanged(view);
        }
        if (lyricActive && visibilityChanged && requestedVisibility != View.VISIBLE) pauseLyricWakeTransitionIfHidden(null);
        return result;
    }

    private Object onImageViewSetImage(XposedInterface.Chain chain) throws Throwable {
        Object result = chain.proceed();
        Object artworkView = chain.getThisObject();
        if (artworkView instanceof ImageView
                && LockscreenHeaderTranslationButtonController.isHeaderTranslationButton(
                (View) artworkView)) {
            return result;
        }
        if (artworkView instanceof ImageView) {
            ImageView imageView = (ImageView) artworkView;
            synchronized (translationActionViewsLock) {
                if (!Boolean.TRUE.equals(
                        translationActionPresentationInFlight.get(imageView))) {
                    translationActionPresentationStates.remove(imageView);
                }
            }
        }
        if (artworkView instanceof ImageView
                && isLxPlayerPackage(currentLyricProviderPackage)
                && ArtworkDiagnostics.isLikelyArtworkView((ImageView) artworkView)) {
            ImageView imageView = (ImageView) artworkView;
            artworkProbe("FINAL_IMAGE_VIEW", () -> ArtworkDiagnostics.describeImageView(imageView));
        }
        if (translationIconAlphaFingerprint == null
                || (!systemUiLyricModeKeepAwakeActive && !translationActionTrackingActive)) {
            return result;
        }
        Object thisObject = chain.getThisObject();
        if (thisObject instanceof ImageView) {
            detectTranslationActionImageView((ImageView) thisObject, "image binding");
        }
        return result;
    }

    private void detectTranslationActionImageView(ImageView imageView, String reason) {
        if (imageView == null
                || translationIconAlphaFingerprint == null
                || (!isRememberedTranslationActionView(imageView)
                && !isNearRememberedLyricsRecyclerView(imageView))) {
            return;
        }
        if (!looksLikeTranslationIcon(imageView.getDrawable())) {
            return;
        }
        boolean newlyDetected = !isRememberedTranslationActionView(imageView);
        rememberTranslationActionView(imageView, true);
        if (newlyDetected) {
            translationButtonDebug("Detected translation action view from " + reason);
        }
    }

    private boolean isNearRememberedLyricsRecyclerView(View candidate) {
        if (candidate == null) {
            return false;
        }
        synchronized (lyricsRecyclerViewsLock) {
            for (int i = lyricsRecyclerViews.size() - 1; i >= 0; i--) {
                View recycler = lyricsRecyclerViews.get(i).get();
                if (recycler == null) {
                    lyricsRecyclerViews.remove(i);
                    continue;
                }
                View candidateAncestor = candidate;
                for (int candidateDepth = 0;
                        candidateAncestor != null && candidateDepth < 9;
                        candidateDepth++) {
                    View recyclerAncestor = recycler;
                    for (int recyclerDepth = 0;
                            recyclerAncestor != null && recyclerDepth < 9;
                            recyclerDepth++) {
                        if (candidateAncestor == recyclerAncestor) {
                            return true;
                        }
                        Object recyclerParent = recyclerAncestor.getParent();
                        recyclerAncestor = recyclerParent instanceof View
                                ? (View) recyclerParent
                                : null;
                    }
                    Object candidateParent = candidateAncestor.getParent();
                    candidateAncestor = candidateParent instanceof View
                            ? (View) candidateParent
                            : null;
                }
            }
        }
        return false;
    }

    private void rememberTranslationActionView(View view) {
        rememberTranslationActionView(view, false);
    }

    private void rememberTranslationActionView(View view, boolean iconMatched) {
        if (!ZhiBridgeRuntime.enabled() || view == null) {
            return;
        }
        boolean added;
        synchronized (translationActionViewsLock) {
            Boolean previous = translationActionViews.get(view);
            added = previous == null;
            if (!nativeTranslationActionDefaults.containsKey(view))
                nativeTranslationActionDefaults.put(view, new NativeTranslationActionDefaults(view));
            translationActionViews.put(view, iconMatched || Boolean.TRUE.equals(previous));
            translationActionTrackingActive = true;
        }
        applyTranslationActionViewVisibility(view);
        if (!added) {
            return;
        }
        translationButtonDebug("Tracked translation action view, iconMatched=" + iconMatched
                + ", attached=" + view.isAttachedToWindow()
                + ", visibility=" + view.getVisibility());
        view.post(() -> applyTranslationActionViewVisibility(view));
        mainHandler.postDelayed(() -> applyTranslationActionViewVisibility(view), 64L);
        mainHandler.postDelayed(() -> applyTranslationActionViewVisibility(view), 240L);
    }

    private void forgetTranslationActionView(View view) {
        if (view == null) {
            return;
        }
        synchronized (translationActionViewsLock) {
            translationActionViews.remove(view);
            translationActionTrackingActive = !translationActionViews.isEmpty();
        }
    }

    private void clearTrackedTranslationActionViews() {
        synchronized (translationActionViewsLock) {
            translationActionViews.clear();
            translationActionTrackingActive = false;
        }
    }

    private void restoreNativeTranslationActionDefaults() {
        headerTranslationButtonController.removeAll();
        synchronized (translationActionViewsLock) {
            for (Map.Entry<View, NativeTranslationActionDefaults> entry :
                    new ArrayList<>(nativeTranslationActionDefaults.entrySet())) {
                if (entry.getKey() != null) entry.getValue().restore(entry.getKey());
            }
            nativeTranslationActionDefaults.clear();
            translationActionViews.clear();
            translationActionPresentationStates.clear();
            translationActionPresentationInFlight.clear();
            translationActionTrackingActive = false;
        }
    }

    private static final class NativeTranslationActionDefaults {
        final int visibility;
        final CharSequence description;
        final Drawable drawable;
        final int imageAlpha;

        NativeTranslationActionDefaults(View view) {
            visibility = view.getVisibility();
            description = view.getContentDescription();
            drawable = view instanceof ImageView ? ((ImageView) view).getDrawable() : null;
            imageAlpha = view instanceof ImageView ? ((ImageView) view).getImageAlpha() : 255;
        }

        void restore(View view) {
            view.setVisibility(visibility);
            view.setContentDescription(description);
            if (view instanceof ImageView) {
                ((ImageView) view).setImageDrawable(drawable);
                ((ImageView) view).setImageAlpha(imageAlpha);
            }
        }
    }

    private void forgetTranslationActionViewIfRebound(View view) {
        if (view == null
                || !isRememberedTranslationActionView(view)
                || isTranslationActionDescription(view.getContentDescription())) {
            return;
        }
        if (view instanceof ImageView
                && looksLikeTranslationIcon(((ImageView) view).getDrawable())) {
            rememberTranslationActionView(view, true);
            return;
        }
        translationButtonDebug("forget translation action after rebound, view="
                + describeViewForLog(view)
                + ", description=" + view.getContentDescription());
        forgetTranslationActionView(view);
    }

    private boolean isRememberedTranslationActionView(View view) {
        synchronized (translationActionViewsLock) {
            return translationActionViews.containsKey(view);
        }
    }

    private boolean isIconMatchedTranslationActionView(View view) {
        synchronized (translationActionViewsLock) {
            return Boolean.TRUE.equals(translationActionViews.get(view));
        }
    }

    private void refreshTranslationActionViewVisibility() {
        if (useHeaderTopLeftTranslationButton(currentApplicationContext())) {
            headerTranslationButtonController.refreshAll();
            return;
        }
        ArrayList<View> views;
        synchronized (translationActionViewsLock) {
            views = new ArrayList<>(translationActionViews.keySet());
        }
        translationButtonDebug("refresh translation action views, count=" + views.size()
                + ", state=" + describeTranslationButtonState());
        for (View view : views) {
            applyTranslationActionViewVisibility(view);
        }
    }

    private void applyTranslationActionViewVisibility(View view) {
        if (!ZhiBridgeRuntime.enabled()) return;
        if (view == null
                || LockscreenHeaderTranslationButtonController.isHeaderTranslationButton(view)
                || !isRememberedTranslationActionView(view)) {
            return;
        }
        // The media card recycles button views across tracks. If this slot no longer shows the
        // translation toggle (for example the player's own favorite returned for a song without
        // translation), stop managing it so the player's button stays visible.
        if (!stillShowsTranslationToggle(view)) {
            forgetTranslationActionViewIfRebound(view);
            if (!isRememberedTranslationActionView(view)) {
                return;
            }
        }
        applyTranslationActionViewPresentation(view);
        // Before the immersive lyric surface is attached, leave the action at ColorOS' requested
        // visibility. Hiding it during the pre-bind phase can strand a recycled view INVISIBLE.
        if (!shouldManageTranslationActionViewVisibility()) {
            translationButtonDebug("skip translation view visibility management"
                    + ", state=" + describeTranslationButtonState()
                    + ", view=" + describeViewForLog(view));
            return;
        }
        int translationCount = currentTranslationCountForAction();
        boolean userWantsButton = userWantsTranslationButton(
                currentTranslationPreferencePackage());
        if (!PlayerTranslationTogglePolicy.shouldForceShowTrackedTranslationActionView(
                true, translationCount, userWantsButton)
                && !PlayerTranslationTogglePolicy.shouldForceHideTrackedTranslationActionView(
                true, translationCount, userWantsButton)) {
            translationButtonDebug("leave translation view visibility during lyric-model gap"
                    + ", state=" + describeTranslationButtonState()
                    + ", view=" + describeViewForLog(view));
            return;
        }
        int targetVisibility = PlayerTranslationTogglePolicy
                .shouldForceShowTrackedTranslationActionView(
                        true,
                        translationCount,
                        userWantsButton)
                ? View.VISIBLE
                : View.INVISIBLE;
        if (view.getVisibility() != targetVisibility) {
            view.setVisibility(targetVisibility);
            WordLyricModel model = currentWordLyricModel;
            translationButtonDebug("Updated translation action view visibility=" + targetVisibility
                    + ", translations=" + (model == null ? -1 : model.translationCount())
                    + ", attached=" + view.isAttachedToWindow());
            translationButtonDebug("applied translation view visibility=" + targetVisibility
                    + ", state=" + describeTranslationButtonState()
                    + ", view=" + describeViewForLog(view));
        }
    }

    private int currentTranslationCountForAction() {
        // Avoid the parser lock on SystemUI's UI thread. Reject a mixed publication snapshot.
        WordLyricModel model = currentWordLyricModel;
        LyricInfoContract.Payload payload = currentLyricProviderPayload;
        String modelKey = currentWordLyricModelTrackKey;
        String providerPackage = currentLyricProviderPackage;
        if (!ZhiBridgeRuntime.isCurrentPlayerPackage(providerPackage)
                || !ZhiBridgeRuntime.hasCurrentPayload()
                || (payload != null && !TextUtils.isEmpty(lastSystemUiSongName)
                && !payloadMatchesTrack(payload, lastSystemUiSongName, lastSystemUiArtistName))) return -1;
        int count = model != null && payload != null && modelKey.equals(payloadTrackKey(payload))
                ? (availableAuxiliary == LyricAuxiliaryMode.OFF ? 0 : 1) : -1;
        return payload == currentLyricProviderPayload && model == currentWordLyricModel
                && modelKey.equals(currentWordLyricModelTrackKey)
                && providerPackage.equals(currentLyricProviderPackage) ? count : -1;
    }

    private void applyTranslationActionViewPresentation(View view) {
        if (!ZhiBridgeRuntime.enabled()) return;
        if (view == null) return;
        String pkg = currentTranslationPreferencePackage();
        boolean enabled = selectedAuxiliary(pkg) != LyricAuxiliaryMode.OFF;
        String description = auxiliaryActionDescription(pkg);
        CharSequence currentDescription = view.getContentDescription();
        if (!TextUtils.equals(currentDescription, description)) {
            view.setContentDescription(description);
        }
        ImageView imageView = findTranslationActionImageView(
                view,
                0,
                isTranslationActionDescription(view.getContentDescription())
                        || isRememberedTranslationActionView(view));
        if (imageView == null) return;
        synchronized (translationActionViewsLock) {
            if (!nativeTranslationActionDefaults.containsKey(imageView))
                nativeTranslationActionDefaults.put(imageView, new NativeTranslationActionDefaults(imageView));
            if (Boolean.TRUE.equals(translationActionPresentationInFlight.get(imageView))) {
                return;
            }
            if (description.equals(translationActionPresentationStates.get(imageView))) return;
            translationActionPresentationStates.put(imageView, description);
            translationActionPresentationInFlight.put(imageView, true);
        }
        try {
            if (!TextUtils.equals(imageView.getContentDescription(), description)) {
                imageView.setContentDescription(description);
            }
            Drawable drawable = translationToggleActionBinder
                    .createTranslationActionPresentationDrawable(
                            currentTranslationPreferencePackage(),
                            enabled);
            if (drawable != null) {
                // Match the official heart path: swap the bound action icon immediately instead
                // of waiting for the next MediaData/PlaybackState rebuild.
                imageView.setImageAlpha(255);
                imageView.setImageDrawable(drawable);
            } else {
                imageView.setImageAlpha(
                        TranslationActionPresentationPolicy.imageAlpha(enabled));
            }
            imageView.invalidate();
            translationButtonDebug("Rebound translation action icon immediately"
                    + ", drawable=" + (drawable != null)
                    + ", alpha=" + TranslationActionPresentationPolicy.imageAlpha(enabled)
                    + ", enabled=" + enabled
                    + ", view=" + describeViewForLog(imageView));
        } finally {
            synchronized (translationActionViewsLock) {
                translationActionPresentationInFlight.remove(imageView);
            }
        }
    }

    private ImageView findTranslationActionImageView(
            View view,
            int depth,
            boolean trustedActionContainer) {
        if (view == null || depth > 3) return null;
        boolean trusted = trustedActionContainer
                || isTranslationActionDescription(view.getContentDescription());
        if (view instanceof ImageView) {
            ImageView imageView = (ImageView) view;
            return trusted
                    || looksLikeTranslationIcon(imageView.getDrawable())
                    || isRememberedTranslationActionView(imageView)
                    ? imageView
                    : null;
        }
        if (!(view instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) view;
        for (int index = 0; index < group.getChildCount(); index++) {
            ImageView match = findTranslationActionImageView(
                    group.getChildAt(index),
                    depth + 1,
                    trusted);
            if (match != null) return match;
        }
        return null;
    }

    private boolean stillShowsTranslationToggle(View view) {
        if (isTranslationActionDescription(view.getContentDescription())) {
            return true;
        }
        return view instanceof ImageView
                && looksLikeTranslationIcon(((ImageView) view).getDrawable());
    }

    private boolean shouldManageTranslationActionViewVisibility() {
        return systemUiLyricModeKeepAwakeActive && hasAttachedLyricsRecyclerView();
    }

    private String describeTranslationButtonState() {
        WordLyricModel model = currentWordLyricModel;
        return "package=" + nullToEmpty(currentTranslationPreferencePackage())
                + ", provider=" + nullToEmpty(currentLyricProviderPackage)
                + ", modeActive=" + systemUiLyricModeKeepAwakeActive
                + ", recyclerAttached=" + hasAttachedLyricsRecyclerView()
                + ", model=" + (model != null)
                + ", translations=" + (model == null ? -1 : model.translationCount())
                + ", trackedViews=" + rememberedTranslationActionViewCount()
                + ", enabled=" + selectedAuxiliary(currentTranslationPreferencePackage());
    }

    private int rememberedTranslationActionViewCount() {
        synchronized (translationActionViewsLock) {
            return translationActionViews.size();
        }
    }

    private static boolean isTranslationActionDescription(CharSequence description) {
        return TranslationActionPresentationPolicy.isDescription(description);
    }

    private void rememberTranslationIconFingerprint(Drawable drawable) {
        if (translationIconAlphaFingerprint != null) {
            return;
        }
        byte[] fingerprint = renderDrawableAlphaFingerprint(drawable);
        if (fingerprint == null) {
            return;
        }
        translationIconAlphaFingerprint = fingerprint;
    }

    private void discoverTranslationActionViewsNearRememberedLyrics() {
        if (!systemUiLyricModeKeepAwakeActive) {
            return;
        }
        boolean useHeaderSlot = useHeaderTopLeftTranslationButton(currentApplicationContext());
        ArrayList<View> recyclers = new ArrayList<>();
        synchronized (lyricsRecyclerViewsLock) {
            for (int i = lyricsRecyclerViews.size() - 1; i >= 0; i--) {
                View recycler = lyricsRecyclerViews.get(i).get();
                if (recycler == null) {
                    lyricsRecyclerViews.remove(i);
                } else if (recycler.isAttachedToWindow()) {
                    recyclers.add(recycler);
                }
            }
        }
        for (View recycler : recyclers) {
            if (useHeaderSlot) {
                headerTranslationButtonController.discoverNearAnchor(recycler);
            } else {
                discoverTranslationActionViewsNear(recycler);
            }
        }
        if (useHeaderSlot) {
            headerTranslationButtonController.refreshAll();
        }
    }

    private void scheduleTranslationActionViewRecovery() {
        if (translationActionViewRecoveryPosted || !systemUiLyricModeKeepAwakeActive) {
            return;
        }
        translationActionViewRecoveryPosted = true;
        mainHandler.postDelayed(() -> {
            translationActionViewRecoveryPosted = false;
            discoverTranslationActionViewsNearRememberedLyrics();
            refreshTranslationActionViewVisibility();
        }, LYRIC_VISIBILITY_RECOVERY_FIRST_DELAY_MS);
    }

    private void discoverTranslationActionViewsNear(View anchor) {
        if (anchor == null) {
            return;
        }
        View root = anchor;
        for (int i = 0; i < 32; i++) {
            Object parent = root.getParent();
            if (!(parent instanceof View)) {
                break;
            }
            root = (View) parent;
        }
        long now = SystemClock.elapsedRealtime();
        synchronized (translationRootLastScanAt) {
            Long lastScanAt = translationRootLastScanAt.get(root);
            if (lastScanAt != null && now - lastScanAt < 50L) {
                return;
            }
            translationRootLastScanAt.put(root, now);
        }

        ArrayList<View> pending = new ArrayList<>();
        pending.add(root);
        int visited = 0;
        while (!pending.isEmpty() && visited < 6_000) {
            View view = pending.remove(pending.size() - 1);
            visited++;
            boolean descriptionMatched = isTranslationActionDescription(
                    view.getContentDescription());
            if (descriptionMatched) {
                rememberTranslationActionView(view, false);
            }
            if (view instanceof ImageView
                    && (descriptionMatched
                    || (translationIconAlphaFingerprint != null
                    && looksLikeTranslationIcon(((ImageView) view).getDrawable())))) {
                rememberTranslationActionView(view, true);
            }
            if (!(view instanceof ViewGroup)) {
                continue;
            }
            ViewGroup group = (ViewGroup) view;
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View child = group.getChildAt(i);
                if (child != null) {
                    pending.add(child);
                }
            }
        }
    }

    private boolean looksLikeTranslationIcon(Drawable drawable) {
        byte[] expected = translationIconAlphaFingerprint;
        if (drawable == null || expected == null) {
            return false;
        }
        if (drawable instanceof BitmapDrawable) {
            Bitmap bitmap = ((BitmapDrawable) drawable).getBitmap();
            if (bitmap == null || bitmap.isRecycled()) {
                return false;
            }
            synchronized (translationBitmapMatchCache) {
                Boolean cached = translationBitmapMatchCache.get(bitmap);
                if (cached != null) {
                    return cached;
                }
            }
            boolean matches = alphaFingerprintsMatch(
                    expected,
                    renderBitmapAlphaFingerprint(bitmap));
            synchronized (translationBitmapMatchCache) {
                translationBitmapMatchCache.put(bitmap, matches);
            }
            return matches;
        }

        String drawableClassName = drawable.getClass().getName();
        if (!drawableClassName.contains("VectorDrawable")) {
            return false;
        }
        synchronized (translationDrawableMatchCache) {
            Boolean cached = translationDrawableMatchCache.get(drawable);
            if (cached != null) {
                return cached;
            }
        }
        boolean matches = alphaFingerprintsMatch(
                expected,
                renderDrawableAlphaFingerprint(drawable));
        synchronized (translationDrawableMatchCache) {
            translationDrawableMatchCache.put(drawable, matches);
        }
        return matches;
    }

    private static boolean alphaFingerprintsMatch(byte[] expected, byte[] actual) {
        if (expected == null || actual == null || expected.length != actual.length) {
            return false;
        }

        int expectedMax = 0;
        int actualMax = 0;
        for (int i = 0; i < expected.length; i++) {
            expectedMax = Math.max(expectedMax, expected[i] & 0xff);
            actualMax = Math.max(actualMax, actual[i] & 0xff);
        }
        if (expectedMax == 0 || actualMax == 0) {
            return false;
        }

        int expectedThreshold = Math.max(8, expectedMax / 8);
        int actualThreshold = Math.max(8, actualMax / 8);
        int intersection = 0;
        int union = 0;
        int expectedPixels = 0;
        int actualPixels = 0;
        for (int i = 0; i < expected.length; i++) {
            boolean expectedOn = (expected[i] & 0xff) >= expectedThreshold;
            boolean actualOn = (actual[i] & 0xff) >= actualThreshold;
            if (expectedOn) {
                expectedPixels++;
            }
            if (actualOn) {
                actualPixels++;
            }
            if (expectedOn && actualOn) {
                intersection++;
            }
            if (expectedOn || actualOn) {
                union++;
            }
        }
        if (union == 0 || expectedPixels == 0 || actualPixels == 0) {
            return false;
        }
        float areaRatio = actualPixels / (float) expectedPixels;
        float overlap = intersection / (float) union;
        return areaRatio >= 0.72f && areaRatio <= 1.38f && overlap >= 0.68f;
    }

    private static byte[] renderBitmapAlphaFingerprint(Bitmap source) {
        if (source == null || source.isRecycled()) {
            return null;
        }
        Bitmap software = null;
        Bitmap scaled = null;
        try {
            software = source.getConfig() == Bitmap.Config.HARDWARE
                    ? source.copy(Bitmap.Config.ARGB_8888, false)
                    : source;
            if (software == null || software.isRecycled()) {
                return null;
            }
            scaled = Bitmap.createScaledBitmap(
                    software,
                    TRANSLATION_ICON_FINGERPRINT_SIZE,
                    TRANSLATION_ICON_FINGERPRINT_SIZE,
                    true);
            byte[] alpha = new byte[
                    TRANSLATION_ICON_FINGERPRINT_SIZE * TRANSLATION_ICON_FINGERPRINT_SIZE];
            int index = 0;
            for (int y = 0; y < TRANSLATION_ICON_FINGERPRINT_SIZE; y++) {
                for (int x = 0; x < TRANSLATION_ICON_FINGERPRINT_SIZE; x++) {
                    alpha[index++] = (byte) (scaled.getPixel(x, y) >>> 24);
                }
            }
            return alpha;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (scaled != null && scaled != software && scaled != source) {
                scaled.recycle();
            }
            if (software != null && software != source) {
                software.recycle();
            }
        }
    }

    private static byte[] renderDrawableAlphaFingerprint(Drawable drawable) {
        if (drawable == null) {
            return null;
        }
        Bitmap bitmap = null;
        try {
            bitmap = Bitmap.createBitmap(
                    TRANSLATION_ICON_FINGERPRINT_SIZE,
                    TRANSLATION_ICON_FINGERPRINT_SIZE,
                    Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            android.graphics.Rect oldBounds = new android.graphics.Rect(drawable.getBounds());
            int oldAlpha = drawable.getAlpha();
            drawable.setBounds(
                    0,
                    0,
                    TRANSLATION_ICON_FINGERPRINT_SIZE,
                    TRANSLATION_ICON_FINGERPRINT_SIZE);
            drawable.setAlpha(255);
            drawable.draw(canvas);
            drawable.setAlpha(oldAlpha);
            drawable.setBounds(oldBounds);

            byte[] alpha = new byte[
                    TRANSLATION_ICON_FINGERPRINT_SIZE * TRANSLATION_ICON_FINGERPRINT_SIZE];
            int index = 0;
            for (int y = 0; y < TRANSLATION_ICON_FINGERPRINT_SIZE; y++) {
                for (int x = 0; x < TRANSLATION_ICON_FINGERPRINT_SIZE; x++) {
                    alpha[index++] = (byte) (bitmap.getPixel(x, y) >>> 24);
                }
            }
            return alpha;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (bitmap != null) {
                bitmap.recycle();
            }
        }
    }

    private static String charSequenceToString(CharSequence value) {
        return value == null ? "" : value.toString();
    }

    private String normalizedTextOf(TextView textView) {
        if (textView == null) {
            return "";
        }
        CharSequence value = textView.getText();
        if (value == null) {
            return "";
        }
        NormalizedTextSnapshot cached = normalizedLyricTextCache.get(textView);
        if (cached != null
                && cached.source == value
                && cached.length == value.length()
                && value instanceof String) {
            return cached.normalized;
        }
        int contentHash = charSequenceContentHash(value);
        if (cached != null
                && cached.source == value
                && cached.length == value.length()
                && cached.contentHash == contentHash) {
            return cached.normalized;
        }
        String text = value instanceof String ? (String) value : value.toString();
        String normalized = WordLyricRenderSupport.normalizeLine(text);
        normalizedLyricTextCache.put(
                textView,
                new NormalizedTextSnapshot(value, value.length(), contentHash, normalized));
        return normalized;
    }

    private static int charSequenceContentHash(CharSequence value) {
        if (value == null) {
            return 0;
        }
        int hash = 0;
        for (int i = 0; i < value.length(); i++) {
            hash = 31 * hash + value.charAt(i);
        }
        return hash;
    }

    private Object onLyricsRecyclerSetCurrentLyric(XposedInterface.Chain chain) throws Throwable {
        if (LyricsRecyclerPolicy.shouldSkipSetCurrentLyricHook(
                Boolean.TRUE.equals(suppressLyricsRecyclerHook.get()))) {
            return chain.proceed();
        }
        Object recycler = chain.getThisObject();
        View recyclerView = recycler instanceof View ? (View) recycler : null;
        LyricInfoContract.Payload snapshot = currentLyricProviderPayload;
        if (snapshot != null && snapshot.snapshotPositionMillis >= 0L
                && isOfficialTimedCurrentLyricExecutable(chain.getExecutable())) {
            Object[] args = chain.getArgs().toArray(new Object[0]);
            args[1] = TimedLyricMethodPolicy.position(snapshot.snapshotPositionMillis, (Long) args[1]);
            syncNativeLyricsAnchor(recyclerView, resolveLyricsRecyclerTargetIndex(
                    chain, recycler, args[1]));
            Object result = chain.proceed(args);
            if (recyclerView != null) {
                rememberLyricsRecyclerView(recyclerView);
                requestSecondaryLyricLayoutRefresh();
            }
            info(BridgeDebugArea.RENDERER, BridgeEvents.DETAIL,
                    "Pinned native lyric clock; current=" + snapshot.snapshotPositionMillis / 1000L);
            return result;
        }
        if (recyclerView != null) {
            rememberLyricsRecyclerView(recyclerView);
            if (!Boolean.TRUE.equals(drivingLyricsRecyclerFromScrub.get())
                    && isLyricScrubMotionActive(recyclerView)) {
                return null;
            }
        }
        boolean officialTimedCurrentLyric =
                isOfficialTimedCurrentLyricExecutable(chain.getExecutable());
        // Position only: the animate flag and the index/scroll transaction remain the vendor's.
        Object[] guardedArgs = officialTimedCurrentLyric
                ? guardTimedLyricArgs(chain, recyclerView)
                : null;
        if (!isLyricScrubOrCommitActive()
                && !isPostSeekGuardActive()
                && currentWordLyricModel != null) {
            if (officialTimedCurrentLyric) {
                Object posObj = guardedArgs != null ? guardedArgs[1] : chain.getArg(1);
                long effectivePos = posObj instanceof Number
                        ? ((Number) posObj).longValue() : -1L;
                WordLine activeDots = effectivePos > 0L
                        ? LyricWaitingDotsPolicy.activeWaitingDotsLine(
                                currentWordLyricModel, effectivePos)
                        : null;
                if (activeDots != null
                        && activeDots.timeMillis == 0L
                        && effectivePos < activeDots.endTimeMillis
                        && currentWordLyricModel.adapterIndexOfLine(activeDots) == 0
                        && OfficialLyricOverlapModelAdapter.hasOpeningNonSingableRowsAfterDots(
                                currentWordLyricModel, 0)) {
                    if (guardedArgs == null) {
                        guardedArgs = chain.getArgs().toArray(new Object[0]);
                    }
                    guardedArgs[1] = 0L;
                }
            } else {
                Class<?>[] paramTypes = chain.getExecutable().getParameterTypes();
                if (paramTypes.length > 0
                        && paramTypes[0] == int.class
                        && chain.getArg(0) instanceof Integer) {
                    long pos = estimatePlaybackPositionMillis();
                    WordLine activeDots = pos >= 0L
                            ? LyricWaitingDotsPolicy.activeWaitingDotsLine(
                                    currentWordLyricModel, pos)
                            : null;
                    int reqIdx = (Integer) chain.getArg(0);
                    int dotsIdx = activeDots == null
                            ? -1
                            : currentWordLyricModel.adapterIndexOfLine(activeDots);
                    if (OfficialLyricOverlapModelAdapter.shouldHoldWaitingDotsFocus(
                            currentWordLyricModel, activeDots, dotsIdx, reqIdx)) {
                        guardedArgs = chain.getArgs().toArray(new Object[0]);
                        guardedArgs[0] = dotsIdx;
                    }
                }
            }
        }
        int requestedTargetIndex = -1;
        int previousOfficialIndex = -1;
        LyricsRecyclerGeometry beforeGeometry = null;
        try {
            requestedTargetIndex = resolveLyricsRecyclerTargetIndex(
                    chain,
                    recycler,
                    guardedArgs == null ? null : guardedArgs[1]);
            if (recyclerView != null) {
                previousOfficialIndex = readLyricsRecyclerCurrentIndex(recyclerView);
                if (recyclerView.isShown()) {
                    activateSystemUiLyricModeFromSurface("setCurrentLyric");
                }
                int geometryTarget = requestedTargetIndex >= 0
                        ? requestedTargetIndex
                        : previousOfficialIndex;
                beforeGeometry = captureLyricsRecyclerGeometry(recyclerView, geometryTarget);
            }
        } catch (Throwable t) {
            error("Failed while reading LyricsRecyclerView#setCurrentLyric", t);
        }
        // The vendor controller deliberately uses l(false, position) while the immersive page is
        // alpha=0, and l(true, position) for ordinary progression. Do not rewrite that transaction:
        // it is the single owner of n, SmoothScroller cancellation, adapter notifications and row
        // transforms. Earlier seek/re-entry patches changed the boolean and raced those four pieces.
        // Only the position may change: the controller entry aligns it, this call only guards it.
        if (currentWordLyricModel != null && requestedTargetIndex >= 0) {
            prepareCurrentSecondaryLyricLayoutAndSchedulePump(
                    currentWordLyricModel,
                    shouldAnimateSecondaryLyricLayout(),
                    requestedTargetIndex);
        }
        syncNativeLyricsAnchor(recyclerView, requestedTargetIndex);
        Object result = guardedArgs != null ? chain.proceed(guardedArgs) : chain.proceed();
        if (recyclerView != null) {
            int officialIndex = readLyricsRecyclerCurrentIndex(recyclerView);
            int observedTargetIndex = officialIndex >= 0
                    ? officialIndex
                    : requestedTargetIndex;
            if (observedTargetIndex >= 0) {
                rememberLyricsRecyclerTargetIndex(observedTargetIndex);
            }
            maybeLogLyricsRecyclerSetCurrentGeometry(
                    observedTargetIndex,
                    beforeGeometry,
                    captureLyricsRecyclerGeometry(recyclerView, observedTargetIndex));
            scheduleLyricsRecyclerOwnershipSnapshots(
                    recyclerView,
                    officialTimedCurrentLyric
                            ? "official-current-timed"
                            : "official-current-indexed",
                    observedTargetIndex);
            requestSecondaryLyricLayoutRefresh();
        }
        return result;
    }

    private int resolveLyricsRecyclerTargetIndex(
            XposedInterface.Chain chain,
            Object recycler,
            Object guardedPosition) {
        try {
            Class<?>[] parameterTypes = chain.getExecutable().getParameterTypes();
            if (parameterTypes.length > 0) {
                Object first = chain.getArg(0);
                if (first instanceof Integer) {
                    return (Integer) first;
                }
            }
            if (parameterTypes.length == 2
                    && isBooleanParameter(parameterTypes[0])
                    && (parameterTypes[1] == long.class || parameterTypes[1] == Long.class)) {
                Object positionArg = guardedPosition != null ? guardedPosition : chain.getArg(1);
                if (positionArg instanceof Number) {
                    WordLyricModel model = currentWordLyricModel;
                    if (model != null) {
                        return model.adapterIndexAt(((Number) positionArg).longValue());
                    }
                }
            }
            return readLyricsRecyclerCurrentIndex(recycler);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private void rememberLyricsRecyclerTargetIndex(int targetIndex) {
        if (targetIndex < 0) {
            return;
        }
        lastLyricsRecyclerIndex = targetIndex;
        beginLyricRecyclerSettleWindow(
                targetIndex,
                LYRIC_RECYCLER_SET_CURRENT_SETTLE_MS);
        WordLyricModel model = currentWordLyricModel;
        if (model != null) {
            WordLine line = model.lineAtAdapterIndex(lastLyricsRecyclerIndex);
            if (line != null) {
                activeLyricLine = line.normalizedText;
                activeLyricLineTimeMs = line.timeMillis;
                long now = SystemClock.elapsedRealtime();
                lastOfficialLyricIndexObservedAtElapsedMs = now;
                lastSeedlingActiveLineTimeMs = line.timeMillis;
                lastSeedlingActiveLineObservedAtMs = now;
                TextView candidate = firstActiveLyricTextView();
                if (candidate != null) {
                    scheduleActiveLyricRefresh(candidate, 33L);
                }
            }
        }
        maybeLogRecyclerIndex(lastLyricsRecyclerIndex);
    }

    private static void stopLyricsRecyclerScroll(View recycler) {
        tryInvokeNoArgByName(recycler, "stopScroll");
    }

    private void rememberLyricsRecyclerView(View recycler) {
        if (recycler == null) {
            return;
        }
        recycler.removeOnLayoutChangeListener(LYRICS_RECYCLER_BOUNDS_LAYOUT_LISTENER);
        recycler.addOnLayoutChangeListener(LYRICS_RECYCLER_BOUNDS_LAYOUT_LISTENER);
        observeLyricWakeSurfaceVisibility(recycler);
        rememberLyricsRecyclerAdapter(recycler);
        if ((lockscreenEntryTransition.isLoadingOrActive() || pendingEntryDotsHandoffModel != null)
                && recycler.isAttachedToWindow()
                && recycler.getVisibility() == View.VISIBLE) {
            runOnMainThread(() -> ensureLockscreenEntryDotsOverlayOnMain(recycler));
        }
        synchronized (lyricsRecyclerViewsLock) {
            for (int i = lyricsRecyclerViews.size() - 1; i >= 0; i--) {
                View existing = lyricsRecyclerViews.get(i).get();
                if (existing == null) {
                    lyricsRecyclerViews.remove(i);
                } else if (existing == recycler) {
                    return;
                }
            }
            if (lyricsRecyclerViews.size() >= 8) {
                int removableIndex = -1;
                for (int i = 0; i < lyricsRecyclerViews.size(); i++) {
                    View existing = lyricsRecyclerViews.get(i).get();
                    if (existing == null || !existing.isAttachedToWindow()) {
                        removableIndex = i;
                        break;
                    }
                }
                lyricsRecyclerViews.remove(removableIndex >= 0 ? removableIndex : 0);
            }
            lyricsRecyclerViews.add(new WeakReference<>(recycler));
        }
        info(BridgeDebugArea.AOD, BridgeEvents.RECYCLER_ATTACHED, "Observed LyricsRecyclerView attachment"
                + " | rvId=" + objectId(recycler)
                + ", class=" + recycler.getClass().getName());
    }

    private void scheduleLyricSurfaceRenderPass(View recycler, String reason) {
        if (recycler == null) {
            return;
        }
        final int epoch;
        final long startedAt = SystemClock.elapsedRealtime();
        WordLyricModel model = currentWordLyricModel;
        synchronized (lyricSurfaceRenderEpochsLock) {
            Integer previous = lyricSurfaceRenderEpochs.get(recycler);
            epoch = previous == null
                    ? 1
                    : previous == Integer.MAX_VALUE ? 1 : previous + 1;
            lyricSurfaceRenderEpochs.put(recycler, epoch);
            lyricSurfaceReadinessStates.put(
                    recycler,
                    new LyricSurfaceReadinessState(epoch, model, startedAt));
        }
        invalidateLyricsRecyclerDescendants(recycler);
        requestLyricAnimationFrame(recycler);
        recycler.postOnAnimation(() -> continueLyricSurfaceRenderPass(
                recycler,
                model,
                nullToEmpty(reason),
                epoch,
                1,
                startedAt));
    }

    private int beginBrightLyricGeometryCommit(WordLyricModel model, String packageName) {
        cancelAllPendingNativeOverlapHandoffs();
        synchronized (brightLyricGeometryCommitLock) {
            brightLyricGeometryCommitGeneration = brightLyricGeometryCommitGeneration
                    == Integer.MAX_VALUE ? 1 : brightLyricGeometryCommitGeneration + 1;
            pendingBrightLyricGeometryModel = model;
            pendingBrightLyricGeometryPackage = packageName;
            return brightLyricGeometryCommitGeneration;
        }
    }

    private void cancelBrightLyricGeometryCommit() {
        cancelAllPendingNativeOverlapHandoffs();
        synchronized (brightLyricGeometryCommitLock) {
            brightLyricGeometryCommitGeneration = brightLyricGeometryCommitGeneration
                    == Integer.MAX_VALUE ? 1 : brightLyricGeometryCommitGeneration + 1;
            pendingBrightLyricGeometryModel = null;
            pendingBrightLyricGeometryPackage = "";
        }
    }

    private boolean isCurrentBrightLyricGeometryCommit(
            WordLyricModel model,
            int generation) {
        synchronized (brightLyricGeometryCommitLock) {
            return generation == brightLyricGeometryCommitGeneration
                    && pendingBrightLyricGeometryModel == model
                    && currentWordLyricModel == model;
        }
    }

    private void preparePublishedLyricModelGeometry(
            WordLyricModel model,
            int generation) {
        if (!isCurrentBrightLyricGeometryCommit(model, generation)) {
            return;
        }
        if (hasActiveLyricRefreshSurface()) {
            activateSystemUiLyricModeFromSurface("lyric model ready");
        }
        refreshTranslationActionViewVisibility();
        ArrayList<View> recyclers = snapshotLyricsRecyclerViews();
        boolean deferBrightPixels = !isAodLowFrameRateLyricMode() && !recyclers.isEmpty();
        prepareCurrentSecondaryLyricLayout(model, false);
        for (View recycler : recyclers) {
            configureOfficialLyricScaleOwnership(recycler);
            applyVisibleLyricBlockHeights(recycler);
            if (!deferBrightPixels) {
                scheduleLyricSurfaceRenderPass(recycler, "model-ready");
            }
        }
        // Preserve the known-good AOD position/prime order. The bright-screen barrier controls
        // only custom pixels and never takes ownership of RecyclerView positioning.
        primeRememberedLyricsRecyclerViews("model-ready");
        if (!deferBrightPixels) {
            finishBrightLyricGeometryCommit(model, generation, false);
            invalidateRememberedLyricViews();
            return;
        }
        View anchor = recyclers.get(0);
        anchor.postOnAnimation(
                () -> finishBrightLyricGeometryCommit(model, generation, true));
        mainHandler.postDelayed(
                () -> finishBrightLyricGeometryCommit(model, generation, true),
                LYRIC_SURFACE_RENDER_PASS_MAX_MS);
    }

    private void finishBrightLyricGeometryCommit(
            WordLyricModel model,
            int generation,
            boolean scheduleRenderPass) {
        String committedPackage;
        synchronized (brightLyricGeometryCommitLock) {
            if (generation != brightLyricGeometryCommitGeneration
                    || pendingBrightLyricGeometryModel != model
                    || currentWordLyricModel != model
                    || !ZhiBridgeRuntime.isCurrentPlayerPackage(pendingBrightLyricGeometryPackage)) {
                return;
            }
            committedPackage = pendingBrightLyricGeometryPackage;
            pendingBrightLyricGeometryModel = null;
            pendingBrightLyricGeometryPackage = "";
        }
        ZhiBridgeRuntime.completeLyricHandoff(committedPackage);
        boolean aodLowFrameRateMode = isAodLowFrameRateLyricMode();
        boolean trackChanged = trackRevealPolicy.consumeCommittedTrack(
                currentWordLyricModelTrackKey);
        boolean revealCommittedModel = trackChanged &&
                LockscreenIntegrationPolicy.shouldRevealCommittedBrightLyricModel(
                        scheduleRenderPass,
                        aodLowFrameRateMode,
                        lyricUiConfig.motionMode);
        boolean armedAnyEntrySpring = false;
        if (trackChanged
                && scheduleRenderPass
                && !aodLowFrameRateMode
                && runtimeLyricUiConfig != null
                && runtimeLyricUiConfig.lyricEnterSpringEnabled
                && runtimeLyricUiConfig.motionMode != LyricUiConfig.MOTION_OFF) {
            for (View recycler : snapshotLyricsRecyclerViews()) {
                armedAnyEntrySpring |= maybeArmLockscreenTrackChangeEntrySpring(recycler, model);
            }
            if (armedAnyEntrySpring) {
                officialLyricTextRenderer.cancelTrackReveal();
            }
        }
        if (OfficialImmersiveLyricEntryPolicy.shouldArmTrackRevealFallback(
                revealCommittedModel, armedAnyEntrySpring)) {
            // Fall back to the flat reveal only when staggered entry spring motion is disabled
            // or no attached lockscreen LyricsRecyclerView is available.
            officialLyricTextRenderer.armTrackReveal();
        }
        refreshLyricViewsAfterTranslationToggle(++translationLayoutGeneration, false);
        if (scheduleRenderPass) {
            for (View recycler : snapshotLyricsRecyclerViews()) {
                scheduleLyricSurfaceRenderPass(recycler, "model-geometry-committed");
            }
        }
        if (pendingEntryDotsHandoffModel == model) {
            syncAndTickLockscreenEntryDotsOverlaysOnMain();
        }
        invalidateRememberedLyricViews();
        if (isLyricLayoutDiagnosticsEnabled()) {
            info(BridgeDebugArea.AOD, BridgeEvents.AOD_TRANSITION, "Committed published lyric model geometry"
                    + " | generation=" + generation
                    + ", lines=" + (model == null ? 0 : model.lines.size())
                    + ", reveal=" + revealCommittedModel
                    + ", aod=" + aodLowFrameRateMode);
        }
    }

    private void ensureLyricSurfaceRenderPass(View recycler, String reason) {
        if (recycler == null) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        synchronized (lyricSurfaceRenderEpochsLock) {
            LyricSurfaceReadinessState state = lyricSurfaceReadinessStates.get(recycler);
            if (state != null
                    && state.model == currentWordLyricModel
                    && !state.stableReady
                    && now - state.startedAtElapsedMs <= LYRIC_SURFACE_RENDER_PASS_MAX_MS) {
                return;
            }
        }
        scheduleLyricSurfaceRenderPass(recycler, reason);
    }

    private void prepareLyricSurfaceFromPendingDraw(View recycler, String reason) {
        if (recycler == null) {
            return;
        }
        boolean prepare;
        synchronized (lyricSurfaceRenderEpochsLock) {
            Integer previousGeneration = lyricSurfacePendingDrawGenerations.get(recycler);
            prepare = previousGeneration == null
                    || previousGeneration != lyricSurfaceReactivationGeneration;
            if (prepare) {
                lyricSurfacePendingDrawGenerations.put(
                        recycler,
                        lyricSurfaceReactivationGeneration);
            }
        }
        if (!prepare) {
            return;
        }
        rememberLyricsRecyclerView(recycler);
        scheduleLyricSurfaceRenderPass(recycler, reason);
    }

    private void prepareLyricSurfaceFromVisibleSession(View recycler, String reason) {
        if (recycler == null) {
            return;
        }
        boolean prepare;
        synchronized (lyricSurfaceRenderEpochsLock) {
            Integer previousGeneration = lyricSurfaceVisibleSessionGenerations.get(recycler);
            prepare = previousGeneration == null || previousGeneration != lyricModeRebindGeneration;
            if (prepare) {
                lyricSurfaceVisibleSessionGenerations.put(recycler, lyricModeRebindGeneration);
            }
        }
        if (!prepare) {
            return;
        }
        rememberLyricsRecyclerView(recycler);
        scheduleLyricSurfaceRenderPass(recycler, reason);
    }

    private void continueLyricSurfaceRenderPass(
            View recycler,
            WordLyricModel model,
            String reason,
            int epoch,
            int frame,
            long startedAt) {
        LyricSurfaceReadinessState state;
        synchronized (lyricSurfaceRenderEpochsLock) {
            Integer currentEpoch = lyricSurfaceRenderEpochs.get(recycler);
            state = lyricSurfaceReadinessStates.get(recycler);
            if (currentEpoch == null
                    || currentEpoch != epoch
                    || state == null
                    || state.epoch != epoch
                    || state.model != model) {
                return;
            }
        }
        if (!recycler.isAttachedToWindow() || currentWordLyricModel != model) {
            return;
        }

        LyricSurfaceReadinessSnapshot snapshot = captureLyricSurfaceReadiness(
                recycler,
                model,
                epoch);
        boolean stableReady;
        synchronized (lyricSurfaceRenderEpochsLock) {
            LyricSurfaceReadinessState currentState = lyricSurfaceReadinessStates.get(recycler);
            if (currentState != state) {
                return;
            }
            stableReady = state.observe(snapshot);
        }
        long elapsed = SystemClock.elapsedRealtime() - startedAt;
        boolean exhausted = frame >= LYRIC_SURFACE_RENDER_PASS_MAX_FRAMES
                || elapsed >= LYRIC_SURFACE_RENDER_PASS_MAX_MS;
        if (stableReady || exhausted) {
            if (isLyricLayoutDiagnosticsEnabled()) {
                info(BridgeDebugArea.RENDERER, BridgeEvents.RENDER_STATE_CHANGED, "Prepared lyric surface render pass"
                        + " | reason=" + reason
                        + ", rvId=" + objectId(recycler)
                        + ", epoch=" + epoch
                        + ", frames=" + frame
                        + ", stableReady=" + stableReady
                        + ", required=" + snapshot.requiredFrames
                        + ", ready=" + snapshot.readyFrames
                        + ", children=" + snapshot.recyclerChildCount
                        + ", itemCount=" + snapshot.adapterItemCount
                        + ", elapsedMs=" + elapsed);
            }
            return;
        }

        invalidateLyricsRecyclerDescendants(recycler);
        requestLyricAnimationFrame(recycler);
        recycler.postOnAnimation(() -> continueLyricSurfaceRenderPass(
                recycler,
                model,
                reason,
                epoch,
                frame + 1,
                startedAt));
    }

    private void rememberLyricsRecyclerAdapter(View recycler) {
        Object adapter = invokeNoArgByName(recycler, "getAdapter");
        if (adapter == null) {
            return;
        }
        synchronized (lyricsRecyclerAdaptersLock) {
            for (int i = lyricsRecyclerAdapters.size() - 1; i >= 0; i--) {
                Object existing = lyricsRecyclerAdapters.get(i).get();
                if (existing == null) {
                    lyricsRecyclerAdapters.remove(i);
                } else if (existing == adapter) {
                    return;
                }
            }
            if (lyricsRecyclerAdapters.size() >= 8) {
                lyricsRecyclerAdapters.remove(0);
            }
            lyricsRecyclerAdapters.add(new WeakReference<>(adapter));
        }
    }

    private boolean isRememberedLyricsRecyclerAdapter(Object adapter) {
        if (adapter == null) {
            return false;
        }
        synchronized (lyricsRecyclerAdaptersLock) {
            for (int i = lyricsRecyclerAdapters.size() - 1; i >= 0; i--) {
                Object existing = lyricsRecyclerAdapters.get(i).get();
                if (existing == null) {
                    lyricsRecyclerAdapters.remove(i);
                } else if (existing == adapter) {
                    return true;
                }
            }
        }
        return false;
    }

    private void scheduleLyricsRecyclerPrime(View recycler) {
        if (recycler == null) {
            return;
        }
        recycler.post(() -> {
            primeLyricsRecyclerView(recycler, "attached");
            if (LyricsRecyclerPolicy.shouldScheduleFollowUpPrime(
                    hasBoundLyricsRecyclerChildren(recycler))) {
                mainHandler.postDelayed(
                        () -> primeLyricsRecyclerView(recycler, "attached-await-children"),
                        180L);
            }
        });
    }

    private void primeRememberedLyricsRecyclerViews(String reason) {
        ArrayList<View> recyclers = new ArrayList<>();
        synchronized (lyricsRecyclerViewsLock) {
            for (int i = lyricsRecyclerViews.size() - 1; i >= 0; i--) {
                View recycler = lyricsRecyclerViews.get(i).get();
                if (recycler == null) {
                    lyricsRecyclerViews.remove(i);
                } else {
                    recyclers.add(recycler);
                }
            }
        }
        for (View recycler : recyclers) {
            primeLyricsRecyclerView(recycler, reason);
        }
    }

    private void primeLyricsRecyclerView(View recycler, String reason) {
        WordLyricModel model = currentWordLyricModel;
        if (!LyricsRecyclerPolicy.hasPrimeInputs(
                recycler != null,
                model != null && !model.lines.isEmpty(),
                recycler != null && recycler.isAttachedToWindow(),
                recycler != null && recycler.getVisibility() == View.VISIBLE)
                || recycler == null
                || model == null) {
            return;
        }
        if (!shouldModulePositionLyricsRecycler()) {
            maybeLogLyricsRecyclerOwnershipSnapshot(
                    recycler,
                    "module-prime-skipped-" + nullToEmpty(reason),
                    readLyricsRecyclerCurrentIndex(recycler));
            return;
        }
        int targetIndex = resolveLyricsRecyclerPrimeTargetIndex(model);
        WordLine targetLine = model.lineAtAdapterIndex(targetIndex);
        stabilizeLyricsRecyclerScroll(recycler, "prime-" + reason);
        boolean alreadyPrimed = lastPrimedLyricsRecyclerView.get() == recycler
                && lastPrimedLyricsRecyclerIndex == targetIndex
                && hasBoundLyricsRecyclerChildren(recycler);
        boolean positioned = alreadyPrimed || invokeLyricsRecyclerSetCurrentLyric(recycler, targetIndex);
        if (!positioned && hasSentenceWindow()) {
            // Some firmware has no discoverable current-line method. Keep the same official
            // RecyclerView geometry and use the existing layout-manager positioning fallback.
            positioned = forceAlignLyricsRecyclerToIndex(recycler, targetIndex, "sentence-window");
        }
        applyVisibleLyricBlockHeights(recycler);
        if (positioned && hasBoundLyricsRecyclerChildren(recycler)) {
            lastPrimedLyricsRecyclerView = new WeakReference<>(recycler);
            lastPrimedLyricsRecyclerIndex = targetIndex;
            lastLyricsRecyclerIndex = targetIndex;
            if (targetLine != null) {
                activeLyricLine = targetLine.normalizedText;
                activeLyricLineTimeMs = targetLine.timeMillis;
            }
            if (!alreadyPrimed) {
                info(BridgeDebugArea.AOD, BridgeEvents.RECYCLER_PRIMED, "Primed LyricsRecyclerView at index=" + targetIndex + ", reason=" + reason);
            }
        }
    }

    private int resolveLyricsRecyclerPrimeTargetIndex(WordLyricModel model) {
        if (model == null || model.lines.isEmpty()) {
            return -1;
        }
        return model.adapterIndexAt(estimatePlaybackPositionMillis());
    }

    private boolean forceAlignLyricsRecyclerToIndex(
            View recycler,
            int targetIndex,
            String reason) {
        return forceAlignLyricsRecyclerToIndex(recycler, targetIndex, reason, true);
    }

    private boolean forceAlignLyricsRecyclerToIndex(
            View recycler,
            int targetIndex,
            String reason,
            boolean scheduleRetries) {
        return forceAlignLyricsRecyclerToIndex(
                recycler,
                targetIndex,
                reason,
                scheduleRetries,
                false);
    }

    private boolean forceAlignLyricsRecyclerToIndex(
            View recycler,
            int targetIndex,
            String reason,
            boolean scheduleRetries,
            boolean allowNativeAdaptiveRecovery) {
        if (!ZhiBridgeRuntime.enabled()
                || recycler == null
                || targetIndex < 0
                || !recycler.isAttachedToWindow()
                || isLyricScrubOrCommitActive()
                || isLyricScrubMotionActive(recycler)
                || isPostSeekPhaseLocking()
                || (!shouldModulePositionLyricsRecycler()
                && !allowNativeAdaptiveRecovery)) {
            return false;
        }
        int generation = ++lyricRecyclerForceAlignGeneration;
        OfficialLyricViewportSupport.resetAppleLyricCascadePreserveEntry(recycler);
        int topOffset = computeLyricsRecyclerTopOffset(recycler, targetIndex);
        boolean immediate = scrollLyricsRecyclerToPositionWithOffset(
                recycler,
                targetIndex,
                topOffset);
        OfficialLyricViewportSupport.sanitizeDirtyAttachedChildren(recycler);
        if (immediate) {
            maybeLogForcedLyricsRecyclerAlign(recycler, targetIndex, reason);
        }
        if (scheduleRetries) {
            recycler.post(() -> alignLyricsRecyclerAfterLayout(
                    recycler,
                    targetIndex,
                    generation,
                    reason,
                    allowNativeAdaptiveRecovery));
            recycler.postDelayed(
                    () -> alignLyricsRecyclerAfterLayout(
                            recycler,
                            targetIndex,
                            generation,
                            reason,
                            allowNativeAdaptiveRecovery),
                    64L);
            recycler.postDelayed(
                    () -> alignLyricsRecyclerAfterLayout(
                            recycler,
                            targetIndex,
                            generation,
                            reason,
                            allowNativeAdaptiveRecovery),
                    180L);
            recycler.postDelayed(
                    () -> alignLyricsRecyclerAfterLayout(
                            recycler,
                            targetIndex,
                            generation,
                            reason,
                            allowNativeAdaptiveRecovery),
                    320L);
        }
        return immediate;
    }

    private void alignLyricsRecyclerAfterLayout(
            View recycler,
            int targetIndex,
            int generation,
            String reason,
            boolean allowNativeAdaptiveRecovery) {
        boolean generationMatches = generation == lyricRecyclerForceAlignGeneration;
        boolean attached = recycler != null && recycler.isAttachedToWindow();
        if (!ZhiBridgeRuntime.enabled()
                || !generationMatches
                || recycler == null
                || targetIndex < 0
                || !attached
                || isLyricScrubOrCommitActive()
                || isLyricScrubMotionActive(recycler)
                || isPostSeekPhaseLocking()
                || (!shouldModulePositionLyricsRecycler()
                && !allowNativeAdaptiveRecovery)) {
            return;
        }
        stopLyricsRecyclerScroll(recycler);
        applyVisibleLyricBlockHeights(recycler);
        scrollLyricsRecyclerToPositionWithOffset(
                recycler,
                targetIndex,
                computeLyricsRecyclerTopOffset(recycler, targetIndex));
        offsetLyricsRecyclerCurrentLine(recycler, targetIndex);
    }

    private void followAdaptiveNativeLineTimedRecycler(
            WordLyricModel model,
            WordLine activeLine,
            TextView activeView) {
        if (!ZhiBridgeRuntime.enabled()
                || model == null
                || activeLine == null
                || activeView == null
                || activeLine.timingMode != LyricTimingMode.LINE_TIMED
                || currentLyricProviderPayload == null) {
            return;
        }
        int targetIndex = model.adapterIndexOfLine(activeLine);
        View recycler = findContainingLyricsRecyclerView(activeView);
        if (targetIndex < 0 || recycler == null || !recycler.isAttachedToWindow()) {
            return;
        }
        // Scrubbing owns LyricsRecyclerView scroll continuously while leaving OEM officialIndex
        // stale; never treat scrub drag/settle/commit/phase-lock lag as broken line-timed follow.
        if (isLyricScrubOrCommitActive()
                || isLyricScrubMotionActive(recycler)
                || isPostSeekPhaseLocking()) {
            adaptiveLineTimedLagCandidateIndex = -1;
            adaptiveLineTimedLagObservedAtElapsedMs = -1L;
            return;
        }
        boolean transitionSettled = isScreenInteractiveForWakeLock()
                && !isAodLowFrameRateLyricMode()
                && recycler.getVisibility() == View.VISIBLE
                && recycler.getWidth() > 0
                && recycler.getHeight() > 0
                && recycler.getAlpha() >= 0.99f
                && Math.abs(recycler.getTranslationY()) <= 1f;
        LyricsRecyclerGeometry geometry = captureLyricsRecyclerGeometry(recycler, targetIndex);
        int desiredCenter = computeActiveLyricsRecyclerDesiredCenter(recycler, targetIndex);
        int officialIndex = readLyricsRecyclerCurrentIndex(recycler);
        long now = SystemClock.elapsedRealtime();
        boolean knownOfficialLag = transitionSettled
                && officialIndex >= 0
                && Math.abs(targetIndex - officialIndex) >= 2;
        if (!adaptiveLineTimedRecyclerFollowActive) {
            if (!knownOfficialLag) {
                adaptiveLineTimedLagCandidateIndex = -1;
                adaptiveLineTimedLagObservedAtElapsedMs = -1L;
            } else if (adaptiveLineTimedLagCandidateIndex != targetIndex) {
                adaptiveLineTimedLagCandidateIndex = targetIndex;
                adaptiveLineTimedLagObservedAtElapsedMs = now;
            }
        }
        long lagObservedMillis = adaptiveLineTimedLagObservedAtElapsedMs < 0L
                ? -1L
                : Math.max(0L, now - adaptiveLineTimedLagObservedAtElapsedMs);
        if (!adaptiveLineTimedRecyclerFollowActive
                && LyricsRecyclerPolicy.shouldActivateAdaptiveLineTimedFollow(
                true,
                true,
                transitionSettled,
                targetIndex,
                officialIndex,
                lagObservedMillis,
                ADAPTIVE_LINE_TIMED_RECYCLER_MIN_LAG_MS)) {
            adaptiveLineTimedRecyclerFollowActive = true;
            info(BridgeDebugArea.AOD, BridgeEvents.RECYCLER_SCROLL_STABILIZED,
                    "Activated adaptive native line-timed Recycler follow"
                            + " | targetIndex=" + targetIndex
                            + ", officialIndex=" + officialIndex
                            + ", lagObservedMs=" + lagObservedMillis
                            + ", targetCenter=" + geometry.targetCenter
                            + ", desiredCenter=" + desiredCenter
                            + ", rowHeight=" + activeView.getHeight());
        }
        if (!LyricsRecyclerPolicy.shouldFollowAdaptiveLineTimedRow(
                adaptiveLineTimedRecyclerFollowActive,
                transitionSettled,
                targetIndex,
                lastAdaptiveLineTimedRecyclerAlignedIndex)) {
            return;
        }
        if (forceAlignLyricsRecyclerToIndex(
                recycler,
                targetIndex,
                "adaptive-native-line-timed",
                true,
                true)) {
            lastAdaptiveLineTimedRecyclerAlignedIndex = targetIndex;
            lastLyricsRecyclerIndex = targetIndex;
        }
    }

    private void resetAdaptiveLineTimedRecyclerFollow() {
        adaptiveLineTimedRecyclerFollowActive = false;
        lastAdaptiveLineTimedRecyclerAlignedIndex = -1;
        adaptiveLineTimedLagCandidateIndex = -1;
        adaptiveLineTimedLagObservedAtElapsedMs = -1L;
    }

    private void reapplyLyricsRecyclerPosition(boolean forceScroll) {
        for (View recycler : snapshotLyricsRecyclerViews()) {
            configureOfficialLyricLineSpacing(recycler);
            if (!forceScroll || recycler == null || !recycler.isAttachedToWindow()) continue;
            int resolved = readLyricsRecyclerCurrentIndex(recycler);
            if (resolved < 0) resolved = lastLyricsRecyclerIndex;
            if (resolved < 0) continue;
            final int alignIndex = resolved;
            syncNativeLyricsAnchor(recycler, alignIndex);
            recycler.post(() -> {
                if (!ZhiBridgeRuntime.enabled() || !recycler.isAttachedToWindow()) return;
                syncNativeLyricsAnchor(recycler, alignIndex);
                OfficialLyricViewportSupport.resetAppleLyricCascadePreserveEntry(recycler);
                scrollLyricsRecyclerToPositionWithOffset(
                        recycler, alignIndex, computeLyricsRecyclerTopOffset(recycler, alignIndex));
                OfficialLyricViewportSupport.sanitizeDirtyAttachedChildren(recycler);
                requestLyricAnimationFrame(recycler);
            });
        }
    }

    private int computeLyricsRecyclerTopOffset(View recyclerView, int targetIndex) {
        if (recyclerView == null || recyclerView.getHeight() <= 0) {
            return 0;
        }
        ensureLyricsRecyclerPositionPadding(recyclerView);
        int desiredCenter = computeActiveLyricsRecyclerDesiredCenter(recyclerView, targetIndex);
        return computeLyricsRecyclerTopOffset(recyclerView, targetIndex, desiredCenter);
    }

    private int computeActiveLyricsRecyclerDesiredCenter(View recyclerView) {
        int targetIndex = recyclerView == null ? -1 : readLyricsRecyclerCurrentIndex(recyclerView);
        if (targetIndex < 0) targetIndex = lastLyricsRecyclerIndex;
        return computeActiveLyricsRecyclerDesiredCenter(recyclerView, targetIndex);
    }

    private int computeActiveLyricsRecyclerDesiredCenter(View recyclerView, int targetIndex) {
        int anchorHeight = resolveLyricAnchorHeightPx(recyclerView);
        if (recyclerView == null || anchorHeight <= 0) {
            return 0;
        }
        if (runtimeAppearanceSettings.applePosition) {
            int topInset = resolveAppleTopInsetPx(recyclerView);
            float anchor = resolveLyricMainAnchorCenter(recyclerView, targetIndex);
            return LyricPositionPolicy.desiredCenterPx(
                    true, anchorHeight, 0, topInset, anchor);
        }
        float shiftedOffsetDp = ACTIVE_LYRIC_CENTER_OFFSET_DP - ACTIVE_LYRIC_POSITION_SHIFT_UP_DP;
        return LyricPositionPolicy.desiredCenterPx(
                false,
                anchorHeight,
                dp(recyclerView.getContext(), shiftedOffsetDp),
                0,
                0f);
    }

    private int computeLyricsRecyclerTopOffset(
            View recyclerView,
            int targetIndex,
            int desiredCenter) {
        if (recyclerView == null || recyclerView.getHeight() <= 0) {
            return 0;
        }
        float anchor = resolveLyricMainAnchorCenter(recyclerView, targetIndex);
        return LyricPositionPolicy.scrollerTopOffsetPx(
                runtimeAppearanceSettings.applePosition,
                targetIndex,
                desiredCenter,
                recyclerView.getPaddingTop(),
                anchor);
    }

    private float resolveLyricMainAnchorCenter(View recyclerView, int targetIndex) {
        float anchor = -1f;
        if (recyclerView instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) recyclerView;
            View exemplar = null;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (exemplar == null && findFirstTextView(child, new int[]{0}) != null) exemplar = child;
                if (targetIndex >= 0 && readRecyclerChildPosition(recyclerView, child) == targetIndex) {
                    WordLyricModel model = currentWordLyricModel;
                    WordLine targetLine = model == null ? null : model.lineAtAdapterIndex(targetIndex);
                    TextView textView = findFirstTextView(child, new int[]{0});
                    boolean targetHasAboveSecondary = targetLine != null
                            && !targetLine.isWaitingDots
                            && LyricSecondaryLayoutPolicy.isSecondaryAboveMain(targetLine);
                    if ((targetLine == null || !targetLine.isWaitingDots)
                            && !targetHasAboveSecondary
                            && OfficialLyricTextRenderer.mainGeometry(textView) != null) {
                        anchor = lyricMainAnchorCenterInItem(child);
                    } else {
                        anchor = officialLyricTextRenderer.estimateMainAnchor(
                                child, targetLine, targetHasAboveSecondary);
                    }
                    break;
                }
            }
            if (anchor < 0f && exemplar != null) {
                WordLyricModel model = currentWordLyricModel;
                WordLine target = targetIndex < 0 || model == null
                        ? null
                        : model.lineAtAdapterIndex(targetIndex);
                boolean targetHasAboveSecondary = target != null
                        && !target.isWaitingDots
                        && LyricSecondaryLayoutPolicy.isSecondaryAboveMain(target);
                anchor = officialLyricTextRenderer.estimateMainAnchor(
                        exemplar, target, targetHasAboveSecondary);
            }
        }
        if (anchor < 0f) {
            anchor = dp(recyclerView.getContext(), WordLyricRenderConstants.LYRIC_SLOT_HEIGHT_DP) * 0.5f;
        }
        return anchor;
    }

    /** Layout coordinates for native scrolling: the row animator's scale is deliberately excluded. */
    private static float lyricMainAnchorCenterInItem(View row) {
        return OfficialLyricViewportSupport.lyricMainAnchorCenterInItem(row);
    }


    private static boolean hasBoundLyricsRecyclerChildren(View recycler) {
        return recycler instanceof ViewGroup && ((ViewGroup) recycler).getChildCount() > 0;
    }

    private boolean invokeLyricsRecyclerSetCurrentLyric(View recycler, int targetIndex) {
        if (!shouldModulePositionLyricsRecycler()) {
            return false;
        }
        WordLyricModel model = currentWordLyricModel;
        WordLine targetLine = model == null ? null : model.lineAtAdapterIndex(targetIndex);
        return invokeLyricsRecyclerSetCurrentLyricInternal(recycler, targetIndex, targetLine, false);
    }

    private boolean invokeLyricsRecyclerSetCurrentLyricInternal(
            View recycler,
            int targetIndex,
            WordLine targetLine,
            boolean animate) {
        if (lyricsRecyclerSetCurrentUnavailable
                || targetIndex < 0
                || recycler == null
                || !recycler.isAttachedToWindow()) {
            return false;
        }
        Class<?> current = recycler.getClass();
        while (current != null) {
            for (Method method : current.getDeclaredMethods()) {
                Class<?>[] parameterTypes = method.getParameterTypes();
                if (!isLyricsRecyclerCurrentLyricMethod(method)) {
                    continue;
                }
                Object[] args = new Object[parameterTypes.length];
                int integerIndex = 0;
                long targetTimeMillis = targetLine == null ? 0L : targetLine.timeMillis;
                if (parameterTypes.length == 2
                        && isBooleanParameter(parameterTypes[0])
                        && parameterTypes[1] == long.class
                        && targetLine == null) {
                    continue;
                }
                boolean compatible = true;
                for (int i = 0; i < parameterTypes.length; i++) {
                    Class<?> type = parameterTypes[i];
                    if (type == int.class || type == Integer.class) {
                        args[i] = integerIndex++ == 0 ? targetIndex : -1;
                    } else if (isBooleanParameter(type)) {
                        args[i] = animate;
                    } else if (type == long.class || type == Long.class) {
                        args[i] = targetTimeMillis;
                    } else if (type == float.class || type == Float.class) {
                        args[i] = 0f;
                    } else if (!type.isPrimitive()) {
                        args[i] = null;
                    } else {
                        compatible = false;
                        break;
                    }
                }
                if (!compatible) {
                    continue;
                }
                try {
                    method.setAccessible(true);
                    if (isOfficialTimedCurrentLyricMethod(method)) {
                        applyVisibleLyricBlockHeights(recycler);
                    }
                    suppressLyricsRecyclerHook.set(true);
                    method.invoke(recycler, args);
                    return true;
                } catch (Throwable ignored) {
                    // The adapter may not be ready yet; attachment retries will try again.
                } finally {
                    suppressLyricsRecyclerHook.remove();
                }
            }
            current = current.getSuperclass();
        }
        return false;
    }

    private static boolean isLyricsRecyclerView(View view) {
        return OfficialLyricViewportSupport.isLyricsRecyclerView(view);
    }

    private static boolean hasLyricsRecyclerViewClassName(Class<?> viewClass) {
        return OfficialLyricViewportSupport.hasLyricsRecyclerViewClassName(viewClass);
    }

    private void stabilizeLyricsRecyclerScroll(View recycler, String reason) {
        if (recycler == null || !shouldModulePositionLyricsRecycler()) {
            return;
        }
        stopLyricsRecyclerScroll(recycler);
        maybeLogRecyclerScrollStabilize(recycler, reason);
    }

    private boolean applyVisibleLyricBlockHeights(View root) {
        if (!ZhiBridgeRuntime.enabled()) return false;
        refreshLyricUiStyleSettingsIfNeeded();
        applyAuxiliarySelection(false);
        return applyVisibleLyricBlockHeights(root, currentSettlingOfficialLyricIndex());
    }

    private int currentSettlingOfficialLyricIndex() {
        return lyricRecyclerSettleOfficialIndex >= 0
                && SystemClock.elapsedRealtime() < lyricRecyclerSettleUntilElapsedMs
                ? lyricRecyclerSettleOfficialIndex
                : -1;
    }

    private boolean applyVisibleLyricBlockHeights(View root, int activeSlotIndex) {
        if (!ZhiBridgeRuntime.enabled()) return false;
        WordLyricModel model = currentWordLyricModel;
        if (model == null || root == null || !root.isAttachedToWindow()) {
            return false;
        }
        return applyVisibleLyricBlockHeights(root, model, activeSlotIndex, new int[]{0});
    }

    private void offsetLyricsRecyclerCurrentLine(View recyclerView, int targetIndex) {
        if (recyclerView == null
                || targetIndex < 0
                || !recyclerView.isAttachedToWindow()
                || recyclerView.getHeight() <= 0
                || !shouldModulePositionLyricsRecycler()) {
            return;
        }
        int desiredCenter = computeActiveLyricsRecyclerDesiredCenter(recyclerView, targetIndex);
        int topOffset = computeLyricsRecyclerTopOffset(recyclerView, targetIndex);
        OfficialLyricViewportSupport.resetAppleLyricCascadePreserveEntry(recyclerView);
        scrollLyricsRecyclerToPositionWithOffset(recyclerView, targetIndex, topOffset);
        OfficialLyricViewportSupport.sanitizeDirtyAttachedChildren(recyclerView);
        LyricsRecyclerGeometry geometry = captureLyricsRecyclerGeometry(
                recyclerView,
                targetIndex);
        if (geometry.targetCenter == Integer.MIN_VALUE) {
            return;
        }
        int delta = desiredCenter - geometry.targetCenter;
        int tolerance = dp(recyclerView.getContext(), 2f);
        if (Math.abs(delta) <= tolerance) {
            return;
        }
        recyclerView.scrollBy(0, -delta);
        OfficialLyricViewportSupport.sanitizeDirtyAttachedChildren(recyclerView);
    }

    private boolean scrollLyricsRecyclerToPositionWithOffset(
            View recyclerView,
            int targetIndex,
            int topOffset) {
        Object layoutManager = invokeNoArgByName(recyclerView, "getLayoutManager");
        if (layoutManager == null) {
            return false;
        }
        return invokeTwoIntByName(
                layoutManager,
                "scrollToPositionWithOffset",
                targetIndex,
                topOffset);
    }

    private boolean applyVisibleLyricBlockHeights(
            View view,
            WordLyricModel model,
            int activeSlotIndex,
            int[] visited) {
        if (view == null || visited[0]++ > 300 || view.getVisibility() != View.VISIBLE) {
            return false;
        }
        boolean changed = false;
        if (view instanceof TextView) {
            TextView textView = (TextView) view;
            CharSequence text = textView.getText();
            if (text != null
                    && text.length() > 0
                    && text.length() <= lyricTextLengthLimit()
                    && isInLyricsRecyclerView(textView)) {
                long position = estimatePlaybackPositionMillis();
                String normalized = normalizedTextOf(textView);
                LyricTextMatch match = findLyricTextMatch(
                        model,
                        textView,
                        normalized,
                        position);
                WordLine targetLine = match.line;
                if (targetLine != null) {
                    prepareOfficialLyricTextView(textView);
                    changed |= officialLyricTextRenderer.applySlotHeight(textView, targetLine, false);
                }
            }
        }
        if (!(view instanceof ViewGroup)) {
            return changed;
        }
        ViewGroup viewGroup = (ViewGroup) view;
        for (int i = 0; i < viewGroup.getChildCount(); i++) {
            changed |= applyVisibleLyricBlockHeights(
                    viewGroup.getChildAt(i),
                    model,
                    activeSlotIndex,
                    visited);
        }
        return changed;
    }

    private void scheduleOfficialLyricSlotPrebind(TextView textView) {
        if (currentWordLyricModel == null
                || textView == null
                || !textView.isAttachedToWindow()) {
            return;
        }
        CharSequence text = textView.getText();
        if (text == null || text.length() == 0 || text.length() > lyricTextLengthLimit()) {
            return;
        }
        prebindOfficialLyricSlotAfterTextMutation(textView);
        requestLyricAnimationFrame(textView);
    }

    private int beginLyricTextBindEpoch(TextView textView) {
        if (textView == null) {
            return -1;
        }
        synchronized (lyricTextBindEpochsLock) {
            nextLyricTextBindEpoch = nextLyricTextBindEpoch == Integer.MAX_VALUE
                    ? 1
                    : nextLyricTextBindEpoch + 1;
            int epoch = nextLyricTextBindEpoch;
            lyricTextBindEpochs.put(textView, epoch);
            lyricTextBindRetryPostedEpochs.remove(textView);
            lyricTextBindRetryCounts.remove(textView);
            boundLyricFrameStamps.remove(textView);
            return epoch;
        }
    }

    private int ensureLyricTextBindEpoch(TextView textView) {
        if (textView == null) {
            return -1;
        }
        synchronized (lyricTextBindEpochsLock) {
            Integer epoch = lyricTextBindEpochs.get(textView);
            if (epoch != null) {
                return epoch;
            }
        }
        return beginLyricTextBindEpoch(textView);
    }

    private void scheduleBoundLyricFrameRetry(TextView textView, WordLyricModel expectedModel) {
        if (textView == null || expectedModel == null) {
            return;
        }
        int epoch = ensureLyricTextBindEpoch(textView);
        if (epoch < 0) {
            return;
        }
        synchronized (lyricTextBindEpochsLock) {
            Integer postedEpoch = lyricTextBindRetryPostedEpochs.get(textView);
            int retryCount = lyricTextBindRetryCounts.getOrDefault(textView, 0);
            if ((postedEpoch != null && postedEpoch == epoch)
                    || retryCount >= LYRIC_BOUND_FRAME_RETRY_MAX) {
                return;
            }
            lyricTextBindRetryPostedEpochs.put(textView, epoch);
            lyricTextBindRetryCounts.put(textView, retryCount + 1);
        }
        int expectedContentHash = charSequenceContentHash(textView.getText());
        View expectedRecycler = findContainingLyricsRecyclerView(textView);
        textView.postOnAnimation(() -> {
            synchronized (lyricTextBindEpochsLock) {
                Integer postedEpoch = lyricTextBindRetryPostedEpochs.get(textView);
                lyricTextBindRetryPostedEpochs.remove(textView);
                Integer currentEpoch = lyricTextBindEpochs.get(textView);
                if (postedEpoch == null
                        || postedEpoch != epoch
                        || currentEpoch == null
                        || currentEpoch != epoch) {
                    return;
                }
            }
            if (currentWordLyricModel != expectedModel
                    || !textView.isAttachedToWindow()
                    || findContainingLyricsRecyclerView(textView) != expectedRecycler
                    || charSequenceContentHash(textView.getText()) != expectedContentHash) {
                return;
            }
            prebindOfficialLyricSlotAfterTextMutation(textView);
            textView.invalidate();
            requestLyricAnimationFrame(textView);
            if (isLyricVerboseDiagnosticsEnabled()) {
                info(BridgeDebugArea.RENDERER, BridgeEvents.RENDER_STATE_CHANGED, "Retried bound lyric frame"
                        + " | tvId=" + objectId(textView)
                        + ", rvId=" + objectId(expectedRecycler)
                        + ", bindEpoch=" + epoch);
            }
        });
    }

    private void markBoundLyricFrameReady(TextView textView, DrawFrame frame) {
        WordLyricModel model = frame == null ? null : frame.model;
        if (textView == null || model == null || frame.line == null) {
            return;
        }
        View recycler = findContainingLyricsRecyclerView(textView);
        if (recycler == null) {
            return;
        }
        int bindEpoch = ensureLyricTextBindEpoch(textView);
        if (bindEpoch < 0) {
            return;
        }
        int surfaceEpoch;
        synchronized (lyricSurfaceRenderEpochsLock) {
            LyricSurfaceReadinessState state = lyricSurfaceReadinessStates.get(recycler);
            if (state == null || state.model != model || state.stableReady) {
                return;
            }
            surfaceEpoch = state.epoch;
        }
        NormalizedTextSnapshot textSnapshot = normalizedLyricTextCache.get(textView);
        int contentHash = textSnapshot == null
                ? charSequenceContentHash(textView.getText())
                : textSnapshot.contentHash;
        boolean duplicateText = model.hasDuplicateRenderableText(normalizedTextOf(textView));
        int adapterPosition = duplicateText
                ? findValidLyricsRecyclerAdapterPosition(textView, model)
                : -1;
        synchronized (lyricTextBindEpochsLock) {
            lyricTextBindRetryCounts.remove(textView);
            BoundLyricFrameStamp existing = boundLyricFrameStamps.get(textView);
            if (existing != null
                    && existing.sameIdentity(
                    model,
                    recycler,
                    bindEpoch,
                    contentHash,
                    surfaceEpoch,
                    adapterPosition,
                    frame.lineIndex)) {
                return;
            }
            boundLyricFrameStamps.put(
                    textView,
                    new BoundLyricFrameStamp(
                            model,
                            recycler,
                            bindEpoch,
                            contentHash,
                            surfaceEpoch,
                            adapterPosition,
                            frame.lineIndex));
        }
    }

    private boolean isLyricSurfaceCustomFrameReady(View recycler, WordLyricModel model) {
        if (recycler == null || model == null || !recycler.isAttachedToWindow()) {
            return false;
        }
        synchronized (lyricSurfaceRenderEpochsLock) {
            Integer epoch = lyricSurfaceRenderEpochs.get(recycler);
            LyricSurfaceReadinessState state = lyricSurfaceReadinessStates.get(recycler);
            return epoch != null
                    && state != null
                    && state.epoch == epoch
                    && state.model == model
                    && state.stableReady;
        }
    }

    private LyricSurfaceReadinessSnapshot captureLyricSurfaceReadiness(
            View recycler,
            WordLyricModel model,
            int surfaceEpoch) {
        if (model == null) {
            return new LyricSurfaceReadinessSnapshot(
                    0,
                    0,
                    0,
                    recycler instanceof ViewGroup
                            ? ((ViewGroup) recycler).getChildCount() : 0,
                    readLyricsRecyclerAdapterItemCount(recycler));
        }
        int[] counts = {0, 0, 0, 1};
        long position = estimatePlaybackPositionMillis();
        collectLyricSurfaceCustomFrameReadiness(
                recycler,
                recycler,
                model,
                surfaceEpoch,
                position,
                counts);
        int childCount = recycler instanceof ViewGroup
                ? ((ViewGroup) recycler).getChildCount()
                : 0;
        int adapterItemCount = readLyricsRecyclerAdapterItemCount(recycler);
        if (adapterItemCount < 0 && model != null) {
            adapterItemCount = !model.officialLines.isEmpty()
                    ? model.officialLines.size()
                    : model.lines.size();
        }
        return new LyricSurfaceReadinessSnapshot(
                counts[0],
                counts[1],
                counts[3],
                childCount,
                adapterItemCount);
    }

    private void collectLyricSurfaceCustomFrameReadiness(
            View view,
            View recycler,
            WordLyricModel model,
            int surfaceEpoch,
            long position,
            int[] counts) {
        if (view == null || counts[2]++ > 320) {
            return;
        }
        if (view instanceof TextView && view.isAttachedToWindow()) {
            TextView textView = (TextView) view;
            CharSequence text = textView.getText();
            String normalizedText = text == null ? "" : normalizedTextOf(textView);
            if (text != null
                    && text.length() > 0
                    && text.length() <= lyricTextLengthLimit()
                    && model.hasRenderableText(normalizedText)
                    && findContainingLyricsRecyclerView(textView) == recycler) {
                counts[0]++;
                int bindEpoch = ensureLyricTextBindEpoch(textView);
                int contentHash = charSequenceContentHash(text);
                int adapterPosition = findValidLyricsRecyclerAdapterPosition(textView, model);
                boolean duplicateText = model.hasDuplicateRenderableText(normalizedText);
                int resolvedLineIndex = -1;
                if (duplicateText) {
                    LyricTextMatch match = findLyricTextMatch(
                            model,
                            textView,
                            normalizedText,
                            position);
                    WordLine resolvedLine = match.line != null
                            ? match.line
                            : match.translationLine;
                    resolvedLineIndex = model.indexOfLine(resolvedLine);
                }
                BoundLyricFrameStamp stamp;
                synchronized (lyricTextBindEpochsLock) {
                    stamp = boundLyricFrameStamps.get(textView);
                }
                if (stamp != null
                        && stamp.matches(
                        model,
                        recycler,
                        bindEpoch,
                        contentHash,
                        surfaceEpoch,
                        adapterPosition,
                        resolvedLineIndex,
                        duplicateText)) {
                    counts[1]++;
                }
                counts[3] = 31 * counts[3] + System.identityHashCode(textView);
                counts[3] = 31 * counts[3] + bindEpoch;
                counts[3] = 31 * counts[3] + contentHash;
                counts[3] = 31 * counts[3] + adapterPosition;
            }
        }
        if (!(view instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            collectLyricSurfaceCustomFrameReadiness(
                    group.getChildAt(i),
                    recycler,
                    model,
                    surfaceEpoch,
                    position,
                    counts);
        }
    }

    private static int readLyricsRecyclerAdapterItemCount(View recycler) {
        Object adapter = invokeNoArgByName(recycler, "getAdapter");
        Object itemCount = invokeNoArgByName(adapter, "getItemCount");
        return itemCount instanceof Number ? ((Number) itemCount).intValue() : -1;
    }

    private void forgetLyricTextViewCaches(TextView textView) {
        if (textView == null) {
            return;
        }
        normalizedLyricTextCache.remove(textView);
        OfficialLyricTextRenderer.MAIN_ROW_GEOMETRY.remove(textView);
        recentOfficialDrawFrames.remove(textView);
        OfficialLyricViewportSupport.forgetLyricsRecyclerMatch(textView);
        OfficialLyricViewportSupport.invalidateCachedViewVisualEffectMode(textView);
        if (officialLyricTextRenderer != null) {
            officialLyricTextRenderer.invalidateRowViewportEffectState(textView);
        }
        synchronized (lyricTextBindEpochsLock) {
            lyricTextBindEpochs.remove(textView);
            lyricTextBindRetryPostedEpochs.remove(textView);
            lyricTextBindRetryCounts.remove(textView);
            boundLyricFrameStamps.remove(textView);
        }
    }

    private boolean shouldInspectLyricTextViewHooks() {
        if (!ZhiBridgeRuntime.enabled()) return false;
        // Render ownership is independent from keep-awake/visibility lifecycle. SystemUI builds
        // the next immersive lyric surface while alpha=0; the row still needs a complete custom
        // display list before the parent fade begins.
        if (currentWordLyricModel != null || systemUiLyricModeKeepAwakeActive
                || ZhiBridgeRuntime.hasPendingLyricHandoff()
                || lockscreenTrackLoadingPolicy.isLoading()
                || pendingEntryDotsHandoffModel != null
                || lyricModelReplacementInProgress
                || (ZhiBridgeRuntime.hasCurrentPayload()
                        && !systemUiLyricParseFailedForCurrentPayload)) {
            return true;
        }
        if (officialLyricDrawSuppressedUntilElapsedMs <= 0L
                && lyricRecyclerFadeInUntilElapsedMs <= 0L
                && !pendingCustomLyricTakeoverFade) {
            return false;
        }
        long now = SystemClock.elapsedRealtime();
        return now < officialLyricDrawSuppressedUntilElapsedMs
                || now < lyricRecyclerFadeInUntilElapsedMs
                || pendingCustomLyricTakeoverFade;
    }

    private void adoptStandaloneLyricsRecyclerIfAttached() {
        if (!ZhiBridgeRuntime.enabled()) {
            return;
        }
        if (!lyricsRecyclerHookInstallAttempted) {
            for (View recycler : snapshotLyricsRecyclerViews()) {
                if (recycler != null && !lyricsRecyclerHookInstallAttempted) {
                    tryInstallLyricsRecyclerViewHook(recycler.getClass());
                    break;
                }
            }
        }
        View standalone = standaloneImmersiveRecyclerRef.get();
        if (standalone == null || !standalone.isAttachedToWindow()) {
            return;
        }
        ZhiBridgeRuntime.captureLyricViewState(standalone);
        if (!lyricsRecyclerHookInstallAttempted) {
            tryInstallLyricsRecyclerViewHook(standalone.getClass());
        }
        if (!isRememberedLyricsRecyclerView(standalone)) {
            rememberLyricsRecyclerView(standalone);
        }
        configureOfficialLyricLineSpacing(standalone);
        configureOfficialLyricScaleOwnership(standalone);
        invalidateLyricsRecyclerDescendants(standalone);
    }

    private boolean hasCachedLyricTextView(TextView textView) {
        if (textView == null) {
            return false;
        }
        return recentOfficialDrawFrames.containsKey(textView)
                || OfficialLyricViewportSupport.hasUsableLyricsRecyclerMatch(textView);
    }

    private void prebindOfficialLyricSlotAfterTextMutation(TextView textView) {
        try {
            WordLyricModel model = currentWordLyricModel;
            if (model == null
                    || textView == null
                    || !textView.isAttachedToWindow()
                    || !isInLyricsRecyclerView(textView)) {
                return;
            }
            CharSequence text = textView.getText();
            if (text == null || text.length() == 0 || text.length() > lyricTextLengthLimit()) {
                return;
            }
            String normalizedText = normalizedTextOf(textView);
            if (TextUtils.isEmpty(normalizedText)
                    && !LyricWaitingDotsPolicy.isWaitingDotsText(text)) {
                return;
            }
            LyricTextMatch match = findLyricTextMatch(
                    model,
                    textView,
                    normalizedText,
                    estimatePlaybackPositionMillis());
            if (match.line == null) {
                return;
            }
            prepareOfficialLyricTextView(textView);
            officialLyricTextRenderer.applySlotHeight(textView, match.line);
            textView.invalidate();
            requestLyricAnimationFrame(textView);
        } catch (Throwable ignored) {
            // Text mutation happens on many SystemUI labels; never let a lyric guard affect them.
        }
    }

    private void tryInstallLyricsRecyclerViewHook(ClassLoader classLoader) {
        if (lyricsRecyclerHookInstallAttempted || classLoader == null) {
            return;
        }
        try {
            Class<?> lyricsRecyclerViewClass =
                    classLoader.loadClass(LYRICS_RECYCLER_VIEW_CLASS);
            tryInstallLyricsRecyclerViewHook(lyricsRecyclerViewClass);
        } catch (Throwable ignored) {
            // The Seedling plugin class is loaded lazily. The targeted plugin ClassLoader
            // constructor hook, or its first View attachment, installs the lyric-local hooks.
        }
    }

    private static boolean isPlaybackTransitioningState(int state) {
        return state == 6 || state == 8 || state == 9 || state == 10 || state == 11;
    }

    private boolean currentPlayingForImmersive() {
        if (hasPrimaryPlaybackControllerBinding() || ZhiBridgeRuntime.active()) {
            return lastPlaybackIsPlaying
                    || (isPlaybackTransitioningState(lastSystemUiPlaybackState)
                    && immersiveControlsController.lastKnownPlaying());
        }
        return backgroundFallbackPlaying
                || (isPlaybackTransitioningState(backgroundFallbackPlaybackState)
                && immersiveControlsController.lastKnownPlaying());
    }

    private boolean hasTimedLyricsForImmersive(View recyclerHint) {
        if (currentWordLyricModel != null
                || systemUiHasOfficialLyric
                || lockscreenTrackLoadingPolicy.isLoading()) {
            return true;
        }
        if (recyclerHint != null
                && recyclerHint.isAttachedToWindow()
                && readLyricsRecyclerAdapterItemCount(recyclerHint) > 1) {
            return true;
        }
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler != null
                    && recycler.isAttachedToWindow()
                    && recycler.getVisibility() == View.VISIBLE
                    && readLyricsRecyclerAdapterItemCount(recycler) > 1) {
                return true;
            }
        }
        View standalone = standaloneImmersiveRecyclerRef.get();
        if (standalone != null
                && standalone != recyclerHint
                && standalone.isAttachedToWindow()
                && standalone.getVisibility() == View.VISIBLE
                && readLyricsRecyclerAdapterItemCount(standalone) > 1) {
            return true;
        }
        long now = SystemClock.elapsedRealtime();
        boolean trackGrace = ZhiBridgeRuntime.hasPendingLyricHandoff()
                || officialLyricDrawSuppressedUntilElapsedMs > now
                || pendingCustomLyricTakeoverFade
                || (lastSystemUiTrackIdentityChangedAtElapsedMs > 0L
                && now - lastSystemUiTrackIdentityChangedAtElapsedMs <= IMMERSIVE_TRACK_TRANSITION_GRACE_MS);
        if (trackGrace) {
            return immersiveControlsController.lastKnownHasTimedLyrics();
        }
        return false;
    }

    private View firstAttachedVisibleImmersiveLyricsRecyclerView() {
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler != null
                    && recycler.isAttachedToWindow()
                    && recycler.getVisibility() == View.VISIBLE) {
                return recycler;
            }
        }
        View standalone = standaloneImmersiveRecyclerRef.get();
        if (standalone != null
                && standalone.isAttachedToWindow()
                && standalone.getVisibility() == View.VISIBLE) {
            return standalone;
        }
        return null;
    }

    private boolean hasAttachedVisibleLyricsRecyclerView() {
        return firstAttachedVisibleImmersiveLyricsRecyclerView() != null;
    }

    private View firstShownImmersiveLyricsRecyclerView() {
        View primary = firstAttachedVisibleImmersiveLyricsRecyclerView();
        if (primary != null && primary.isShown()) {
            return primary;
        }
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler != null
                    && recycler.isAttachedToWindow()
                    && recycler.getVisibility() == View.VISIBLE
                    && recycler.isShown()) {
                return recycler;
            }
        }
        View standalone = standaloneImmersiveRecyclerRef.get();
        if (standalone != null
                && standalone.isAttachedToWindow()
                && standalone.getVisibility() == View.VISIBLE
                && standalone.isShown()) {
            return standalone;
        }
        return null;
    }

    private boolean isScreenInteractiveForImmersive(Context context) {
        PowerManager powerManager = screenTimeoutPowerManager;
        if (powerManager == null) {
            Context appContext = applicationContextOf(
                    context != null ? context : currentApplicationContext());
            if (appContext != null) {
                try {
                    powerManager = (PowerManager) appContext.getSystemService(Context.POWER_SERVICE);
                    if (powerManager != null) {
                        screenTimeoutPowerManager = powerManager;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        if (powerManager != null) {
            try {
                return powerManager.isInteractive();
            } catch (Throwable ignored) {
            }
        }
        return !screenTimeoutPausedByScreenOff;
    }

    private boolean isStatusBarDozingLive() {
        Object controller = statusBarStateControllerRef.get();
        if (controller != null) {
            Method method = statusBarIsDozingMethod;
            if (method != null) {
                try {
                    Object res = method.invoke(controller);
                    if (res instanceof Boolean) {
                        boolean live = (Boolean) res;
                        statusBarDozing = live;
                        return live;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return statusBarDozing;
    }

    private boolean isDeviceInteractiveAndNotDozing(Context context) {
        return isScreenInteractiveForImmersive(context) && !isStatusBarDozingLive();
    }

    private void notifyImmersiveWakeFromAodOrScreenOn(Context context) {
        Context effective = context != null ? context : currentApplicationContext();
        ensureScreenTimeoutReceiver(effective);
        View visibleRecycler = firstShownImmersiveLyricsRecyclerView();
        boolean playing = currentPlayingForImmersive();
        boolean hasTimed = visibleRecycler != null
                ? hasTimedLyricsForImmersive(visibleRecycler)
                : hasTimedLyricsForImmersive(null);
        boolean keyguardLocked = isDeviceKeyguardLocked(effective);
        immersiveControlsController.onScreenOn(
                keyguardLocked,
                visibleRecycler,
                playing,
                hasTimed,
                effective);
        notificationCapsuleController.onScreenOn(keyguardLocked);
    }

    private void reconcileImmersiveInteractiveWakeState(Context context) {
        if (!runtimeAppearanceSettings.immersiveLyricControls) {
            return;
        }
        Context effective = context != null ? context : currentApplicationContext();
        if (!isDeviceInteractiveAndNotDozing(effective)) {
            return;
        }
        ensureScreenTimeoutReceiver(effective);
        View shownRecycler = firstShownImmersiveLyricsRecyclerView();
        boolean playing = currentPlayingForImmersive();
        boolean hasTimed = shownRecycler != null
                ? hasTimedLyricsForImmersive(shownRecycler)
                : hasTimedLyricsForImmersive(null);
        immersiveControlsController.reconcileActiveWakeState(
                isDeviceKeyguardLocked(effective),
                shownRecycler,
                playing,
                hasTimed,
                effective);
    }

    private void activateImmersiveRecyclerIfAlreadyVisible() {
        if (!runtimeAppearanceSettings.immersiveLyricControls
                || immersiveControlsController.isLyricModeActive()) {
            return;
        }
        View visibleRecycler = firstAttachedVisibleImmersiveLyricsRecyclerView();
        if (visibleRecycler == null || !visibleRecycler.isShown()) {
            return;
        }
        ensureScreenTimeoutReceiver(visibleRecycler.getContext());
        boolean hasTimed = hasTimedLyricsForImmersive(visibleRecycler);
        immersiveControlsController.onLyricsRecyclerVisible(
                visibleRecycler,
                isDeviceKeyguardLocked(visibleRecycler.getContext()),
                currentPlayingForImmersive(),
                hasTimed);
        if (!ZhiBridgeRuntime.active() && !hasTimed) {
            scheduleStandaloneTimedLyricRecheck(visibleRecycler);
        }
    }

    private void scheduleImmersiveRecyclerShownPostCheck(View recycler, boolean checkStandaloneTimed) {
        if (recycler == null) {
            return;
        }
        WeakReference<View> ref = new WeakReference<>(recycler);
        recycler.post(() -> {
            View target = ref.get();
            if (!runtimeAppearanceSettings.immersiveLyricControls
                    || target == null
                    || !target.isAttachedToWindow()
                    || target.getVisibility() != View.VISIBLE
                    || !target.isShown()) {
                return;
            }
            ensureScreenTimeoutReceiver(target.getContext());
            boolean hasTimed = hasTimedLyricsForImmersive(target);
            immersiveControlsController.onLyricsRecyclerVisible(
                    target,
                    isDeviceKeyguardLocked(target.getContext()),
                    currentPlayingForImmersive(),
                    hasTimed);
            if (checkStandaloneTimed && !ZhiBridgeRuntime.active() && !hasTimed) {
                scheduleStandaloneTimedLyricRecheck(target);
            }
        });
    }

    private void scheduleImmersiveTrackTransitionRecheck() {
        mainHandler.removeCallbacks(immersiveTrackTransitionRecheckRunnable);
        mainHandler.postDelayed(
                immersiveTrackTransitionRecheckRunnable,
                IMMERSIVE_TRACK_TRANSITION_GRACE_MS + 100L);
    }

    private void notifyImmersivePlaybackStateChanged() {
        Context context = currentApplicationContext();
        if (runtimeAppearanceSettings.immersiveLyricControls
                && (immersiveControlsController.needsInteractiveWakeHeal()
                || !immersiveControlsController.isLyricModeActive())
                && isDeviceInteractiveAndNotDozing(context)) {
            reconcileImmersiveInteractiveWakeState(context);
            return;
        }
        immersiveControlsController.onPlaybackStateChanged(
                isDeviceKeyguardLocked(context),
                currentPlayingForImmersive(),
                hasTimedLyricsForImmersive(null));
    }

    private void scheduleStandaloneTimedLyricRecheck(View recycler) {
        if (recycler == null) {
            return;
        }
        WeakReference<View> ref = new WeakReference<>(recycler);
        mainHandler.postDelayed(() -> {
            View target = ref.get();
            if (ZhiBridgeRuntime.active()
                    || target == null
                    || !target.isAttachedToWindow()
                    || target.getVisibility() != View.VISIBLE
                    || !target.isShown()) {
                return;
            }
            if (readLyricsRecyclerAdapterItemCount(target) > 1) {
                immersiveControlsController.onPlaybackStateChanged(
                        isDeviceKeyguardLocked(target.getContext()),
                        currentPlayingForImmersive(),
                        true);
            }
        }, 350L);
    }

    private void syncAllLyricsMarginsForImmersive() {
        if (!ZhiBridgeRuntime.enabled()) {
            return;
        }
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler != null
                    && recycler.isAttachedToWindow()
                    && recycler.getHeight() > 0) {
                syncLyricsRecyclerPositionMargins(
                        recycler,
                        resolveConfiguredOrNativeLineSpacingPx(recycler));
            }
        }
    }

    private int resolveLyricAnchorHeightPx(View recyclerView) {
        if (recyclerView == null) {
            return 0;
        }
        int height = recyclerView.getHeight();
        int extra = immersiveControlsController.extraBottomPxForRecycler(recyclerView);
        return extra > 0 && height > extra ? height - extra : height;
    }

    @SuppressLint("PrivateApi") // LSPosed hooks target ColorOS 17 lockscreen immersive SystemUI classes.
    private synchronized void tryInstallLockscreenImmersiveControlsHooks(ClassLoader classLoader) {
        if (lockscreenImmersiveControlsHooksInstalled || classLoader == null) {
            return;
        }
        immersiveControlsController.setNotificationCapsuleBridge(notificationCapsuleController);
        notificationCapsuleController.setUserInteractionCallback(
                immersiveControlsController::onUserInteraction);
        notificationCapsuleController.setSafeBoundsProvider(
                immersiveControlsController::computeBottomShortcutSafeHorizontalBounds);
        notificationCapsuleController.setNotificationPresenceChangedCallback(
                immersiveControlsController::onNotificationPresenceChanged);
        immersiveControlsController.setRevealVisualTickCallback(() -> {
            if (useHeaderTopLeftTranslationButton(currentApplicationContext())) {
                headerTranslationButtonController.refreshAll();
            }
        });
        immersiveControlsController.setPostWakeReconcileCallback(
                () -> reconcileImmersiveInteractiveWakeState(currentApplicationContext()));
        immersiveControlsController.setLayoutSettledCallback(() -> {
            if (!ZhiBridgeRuntime.enabled() || currentWordLyricModel == null) {
                return;
            }
            for (View recycler : snapshotLyricsRecyclerViews()) {
                int pendingGen =
                        immersiveControlsController.peekPendingSettledBlurSyncGeneration(recycler);
                if (pendingGen <= 0) {
                    officialLyricTextRenderer.syncViewportBlurForBoundsChange(
                            recycler, true, currentWordLyricModel);
                } else {
                    scheduleSettledBlurFallback(recycler, pendingGen);
                }
            }
        });
        immersiveControlsController.setMaxExpandChangedCallback(this::syncAllLyricsMarginsForImmersive);
        immersiveControlsController.setPrepareBeforeExpandCallback(this::syncAllLyricsMarginsForImmersive);
        immersiveControlsController.setCurtainVisualBoundsChangedCallback(recycler -> {
            if (ZhiBridgeRuntime.enabled() && currentWordLyricModel != null && recycler != null) {
                officialLyricTextRenderer.syncViewportBlurForBoundsChange(
                        recycler, false, currentWordLyricModel);
            }
        });
        int hooked = 0;
        try {
            Class<?> bgContainerClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.notification.lockscreen.immersive.OplusImmersiveBgContainer");
            Method onMeasure = bgContainerClass == null
                    ? null
                    : findMethodIncludingSuperclasses(bgContainerClass, "onMeasure", int.class, int.class);
            if (onMeasure != null) {
                onMeasure.setAccessible(true);
                hook(onMeasure)
                        .setId("zhicolor:immersive-bg-container-measure")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object result = chain.proceed();
                            Object self = chain.getThisObject();
                            if (self instanceof ViewGroup
                                    && (runtimeAppearanceSettings.immersiveLyricControls
                                            || runtimeAppearanceSettings.lockscreenMusicNotificationTextLine)) {
                                ViewGroup container = (ViewGroup) self;
                                ensureScreenTimeoutReceiver(container.getContext());
                                if (runtimeAppearanceSettings.lockscreenMusicNotificationTextLine) {
                                    notificationCapsuleController.observeImmersiveBgContainer(container);
                                }
                                if (runtimeAppearanceSettings.immersiveLyricControls) {
                                    if (immersiveControlsController.needsInteractiveWakeHeal()) {
                                        reconcileImmersiveInteractiveWakeState(container.getContext());
                                    }
                                    activateImmersiveRecyclerIfAlreadyVisible();
                                    immersiveControlsController.onImmersiveBgContainerMeasured(
                                            container,
                                            ((Number) chain.getArg(0)).intValue(),
                                            ((Number) chain.getArg(1)).intValue());
                                }
                            }
                            return result;
                        });
                hooked++;
            }
            Method onLayout = bgContainerClass == null
                    ? null
                    : findMethodIncludingSuperclasses(
                            bgContainerClass,
                            "onLayout",
                            boolean.class,
                            int.class,
                            int.class,
                            int.class,
                            int.class);
            if (onLayout != null) {
                onLayout.setAccessible(true);
                hook(onLayout)
                        .setId("zhicolor:immersive-bg-container-layout")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object self = chain.getThisObject();
                            if (self instanceof ViewGroup
                                    && runtimeAppearanceSettings.immersiveLyricControls) {
                                immersiveControlsController.onImmersiveBgContainerBeforeLayout(
                                        (ViewGroup) self);
                            }
                            Object result = chain.proceed();
                            if (self instanceof ViewGroup
                                    && runtimeAppearanceSettings.immersiveLyricControls) {
                                immersiveControlsController.onImmersiveBgContainerLaidOut(
                                        (ViewGroup) self);
                            }
                            return result;
                        });
                hooked++;
            }
        } catch (Throwable t) {
            error("Failed to hook OplusImmersiveBgContainer#onMeasure", t);
        }

        try {
            Class<?> touchHandlerClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.notification.lockscreen.immersive.OplusImmersiveTouchHandler");
            Class<?> gestureTypeClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.notification.lockscreen.immersive.OplusImmersiveTouchHandler$GestureType");
            if (touchHandlerClass != null) {
                Method onTouchEvent = findMethodIncludingSuperclasses(
                        touchHandlerClass, "onTouchEvent", MotionEvent.class);
                if (onTouchEvent != null) {
                    onTouchEvent.setAccessible(true);
                    hook(onTouchEvent)
                            .setId("zhicolor:immersive-touch-handler-event")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                if (runtimeAppearanceSettings.immersiveLyricControls) {
                                    immersiveControlsController.observeTouchHandler(
                                            chain.getThisObject());
                                }
                                Object arg0 = chain.getArg(0);
                                if (arg0 instanceof MotionEvent) {
                                    MotionEvent motionEvent = (MotionEvent) arg0;
                                    if (motionEvent.getActionMasked() == MotionEvent.ACTION_DOWN
                                            && runtimeAppearanceSettings.immersiveLyricControls
                                            && (!immersiveControlsController.isLyricModeActive()
                                            || immersiveControlsController.needsInteractiveWakeHeal())) {
                                        Object self = chain.getThisObject();
                                        Context touchContext = self instanceof View
                                                ? ((View) self).getContext()
                                                : currentApplicationContext();
                                        reconcileImmersiveInteractiveWakeState(touchContext);
                                    }
                                    if (immersiveControlsController.isTrackingUserActivity()) {
                                        immersiveControlsController.onLockscreenTouchEvent(motionEvent);
                                    }
                                }
                                return chain.proceed();
                            });
                    hooked++;
                }
                if (gestureTypeClass != null) {
                    Method handleGesture = findMethodIncludingSuperclasses(
                            touchHandlerClass, "handleGesture", gestureTypeClass, float.class, float.class);
                    if (handleGesture != null) {
                        handleGesture.setAccessible(true);
                        hook(handleGesture)
                                .setId("zhicolor:immersive-touch-handler-gesture")
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept(chain -> {
                                    if (immersiveControlsController.tryConsumeWakeTapGesture(chain.getArg(0))) {
                                        return null;
                                    }
                                    return chain.proceed();
                                });
                        hooked++;
                    }
                }
            }
        } catch (Throwable t) {
            error("Failed to hook OplusImmersiveTouchHandler", t);
        }

        try {
            Class<?> shadeWindowClass = optionalClass(
                    classLoader,
                    "com.android.systemui.shade.NotificationShadeWindowView");
            Method dispatchTouchEvent = shadeWindowClass == null
                    ? null
                    : findMethodIncludingSuperclasses(shadeWindowClass, "dispatchTouchEvent", MotionEvent.class);
            if (dispatchTouchEvent != null) {
                dispatchTouchEvent.setAccessible(true);
                hook(dispatchTouchEvent)
                        .setId("zhicolor:immersive-shade-window-dispatch-touch")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object arg0 = chain.getArg(0);
                            if (arg0 instanceof MotionEvent) {
                                MotionEvent motionEvent = (MotionEvent) arg0;
                                if (motionEvent.getActionMasked() == MotionEvent.ACTION_DOWN
                                        && runtimeAppearanceSettings.immersiveLyricControls
                                        && (!immersiveControlsController.isLyricModeActive()
                                        || immersiveControlsController.needsInteractiveWakeHeal())) {
                                    Object self = chain.getThisObject();
                                    Context touchContext = self instanceof View
                                            ? ((View) self).getContext()
                                            : currentApplicationContext();
                                    reconcileImmersiveInteractiveWakeState(touchContext);
                                }
                                if (notificationCapsuleController.isTrackingOutsideCollapseTap()) {
                                    notificationCapsuleController.onShadeWindowTouchEvent(
                                            motionEvent, immersiveControlsController);
                                }
                                if (immersiveControlsController.isTrackingUserActivity()
                                        && immersiveControlsController.onShadeWindowTouchEvent(motionEvent)) {
                                    MotionEvent cancel = MotionEvent.obtain(motionEvent);
                                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                                    try {
                                        chain.proceed(new Object[]{ cancel });
                                    } finally {
                                        cancel.recycle();
                                    }
                                    return Boolean.TRUE;
                                }
                            }
                            return chain.proceed();
                        });
                hooked++;
            }
        } catch (Throwable t) {
            error("Failed to hook NotificationShadeWindowView#dispatchTouchEvent", t);
        }

        try {
            Class<?> binderClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.keyguard.ui.binder.OplusKeyguardBottomAreaViewBinder");
            Method bindMethod = null;
            if (binderClass != null) {
                for (Method candidate : binderClass.getDeclaredMethods()) {
                    if (!"bind".equals(candidate.getName())) {
                        continue;
                    }
                    Class<?>[] params = candidate.getParameterTypes();
                    if (params.length == 6 && View.class.isAssignableFrom(params[1])) {
                        bindMethod = candidate;
                        break;
                    }
                }
            }
            if (bindMethod != null) {
                bindMethod.setAccessible(true);
                hook(bindMethod)
                        .setId("zhicolor:immersive-bottom-area-bind")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object result = chain.proceed();
                            Object viewArg = chain.getArg(1);
                            if (viewArg instanceof ViewGroup) {
                                immersiveControlsController.observeBottomAreaBinding(
                                        (ViewGroup) viewArg,
                                        chain.getArg(3),
                                        chain.getArg(4));
                            }
                            return result;
                        });
                hooked++;
            }
        } catch (Throwable t) {
            error("Failed to hook OplusKeyguardBottomAreaViewBinder#bind", t);
        }

        try {
            Class<?> bottomAreaViewClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.keyguard.ui.view.OplusKeyguardBottomAreaView");
            Method onAttached = bottomAreaViewClass == null
                    ? null
                    : findMethodIncludingSuperclasses(bottomAreaViewClass, "onAttachedToWindow");
            if (onAttached != null) {
                onAttached.setAccessible(true);
                hook(onAttached)
                        .setId("zhicolor:immersive-bottom-area-attached")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object result = chain.proceed();
                            Object self = chain.getThisObject();
                            if (self instanceof ViewGroup) {
                                ViewGroup bottomView = (ViewGroup) self;
                                ensureScreenTimeoutReceiver(bottomView.getContext());
                                immersiveControlsController.observeBottomAreaView(bottomView);
                            }
                            return result;
                        });
                hooked++;
            }
        } catch (Throwable t) {
            error("Failed to hook OplusKeyguardBottomAreaView#onAttachedToWindow", t);
        }

        try {
            Class<?> styleBaseUiClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.keyguard.clockstyle.OplusKeyguardStyleBaseUIControllerImpl");
            Method tryUpdateAffordance = styleBaseUiClass == null
                    ? null
                    : findMethodIncludingSuperclasses(
                            styleBaseUiClass, "tryUpdateAffordanceContainer");
            if (tryUpdateAffordance != null) {
                tryUpdateAffordance.setAccessible(true);
                hook(tryUpdateAffordance)
                        .setId("zhicolor:immersive-style-baseui-affordance")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object result = chain.proceed();
                            immersiveControlsController.observeStyleBaseUIController(
                                    chain.getThisObject());
                            return result;
                        });
                hooked++;
            }
        } catch (Throwable t) {
            error("Failed to hook OplusKeyguardStyleBaseUIControllerImpl#tryUpdateAffordanceContainer", t);
        }

        try {
            Class<?> sbStateClass = optionalClass(
                    classLoader,
                    "com.android.systemui.statusbar.StatusBarStateControllerImpl");
            Method setIsDozing = sbStateClass == null
                    ? null
                    : findMethodIncludingSuperclasses(sbStateClass, "setIsDozing", boolean.class);
            Method isDozing = sbStateClass == null
                    ? null
                    : findMethodIncludingSuperclasses(sbStateClass, "isDozing");
            if (isDozing != null) {
                isDozing.setAccessible(true);
                statusBarIsDozingMethod = isDozing;
            }
            if (setIsDozing != null) {
                setIsDozing.setAccessible(true);
                hook(setIsDozing)
                        .setId("zhicolor:immersive-statusbar-dozing")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object self = chain.getThisObject();
                            if (self != null) {
                                statusBarStateControllerRef = new WeakReference<>(self);
                            }
                            Object result = chain.proceed();
                            Object arg0 = chain.getArg(0);
                            if (arg0 instanceof Boolean) {
                                boolean dozing = (Boolean) arg0;
                                statusBarDozing = dozing;
                                if (runtimeAppearanceSettings.immersiveLyricControls
                                        || runtimeAppearanceSettings.lockscreenMusicNotificationTextLine) {
                                    if (dozing) {
                                        immersiveControlsController.onAodChanged(true);
                                        notificationCapsuleController.onAodChanged(true);
                                    } else {
                                        Context ctx = currentApplicationContext();
                                        if (isScreenInteractiveForImmersive(ctx)) {
                                            notifyImmersiveWakeFromAodOrScreenOn(ctx);
                                        } else {
                                            immersiveControlsController.onAodChanged(false);
                                            notificationCapsuleController.onAodChanged(false);
                                        }
                                    }
                                }
                            }
                            return result;
                        });
                hooked++;
            }
        } catch (Throwable t) {
            error("Failed to hook StatusBarStateControllerImpl#setIsDozing", t);
        }

        try {
            Class<?> immersiveCardControlClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.notification.lockscreen.immersive.ImmersiveCardControl");
            Method hideImmersive = immersiveCardControlClass == null
                    ? null
                    : findMethodIncludingSuperclasses(
                            immersiveCardControlClass,
                            "hide",
                            int.class,
                            int.class,
                            boolean.class,
                            String.class);
            if (hideImmersive != null) {
                hideImmersive.setAccessible(true);
                hook(hideImmersive)
                        .setId("zhicolor:immersive-card-control-hide")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            if (runtimeAppearanceSettings.immersiveLyricControls
                                    || runtimeAppearanceSettings.lockscreenMusicNotificationTextLine) {
                                Object arg1 = chain.getArg(1);
                                Object arg2 = chain.getArg(2);
                                Object arg3 = chain.getArg(3);
                                int toState = arg1 instanceof Number
                                        ? ((Number) arg1).intValue() : -1;
                                boolean animate = Boolean.TRUE.equals(arg2);
                                String reason = arg3 instanceof String ? (String) arg3 : "";
                                boolean keyguardLocked =
                                        isDeviceKeyguardLocked(currentApplicationContext());
                                if (runtimeAppearanceSettings.immersiveLyricControls) {
                                    immersiveControlsController.onImmersiveCardControlHide(
                                            toState,
                                            animate,
                                            reason,
                                            keyguardLocked);
                                }
                                notificationCapsuleController.onImmersiveCardControlHide(
                                        toState, keyguardLocked);
                            }
                            return chain.proceed();
                        });
                hooked++;
            }
        } catch (Throwable t) {
            error("Failed to hook ImmersiveCardControl#hide", t);
        }

        try {
            Class<?> viewManagerClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.notification.lockscreen.immersive.OplusImmersiveViewManager");
            Method applyVisibility = viewManagerClass == null
                    ? null
                    : findMethodIncludingSuperclasses(viewManagerClass, "applyImmersiveVisibility");
            if (applyVisibility != null) {
                Field bouncerShowingField = resolveCachedField(viewManagerClass, "bouncerShowing");
                Field allowShowField = resolveCachedField(viewManagerClass, "isAllowToShowImmersiveView");
                Field suppressedField = resolveCachedField(viewManagerClass, "immersiveShowSuppressed");
                applyVisibility.setAccessible(true);
                hook(applyVisibility)
                        .setId("zhicolor:immersive-apply-visibility")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object result = chain.proceed();
                            if (runtimeAppearanceSettings.immersiveLyricControls
                                    || runtimeAppearanceSettings.lockscreenMusicNotificationTextLine) {
                                Object self = chain.getThisObject();
                                boolean bouncer =
                                        Boolean.TRUE.equals(readField(self, bouncerShowingField));
                                Object allowVal = readField(self, allowShowField);
                                boolean allow =
                                        !(allowVal instanceof Boolean) || (Boolean) allowVal;
                                boolean suppressedFlag =
                                        Boolean.TRUE.equals(readField(self, suppressedField));
                                boolean suppressed = bouncer || !allow || suppressedFlag;
                                if (runtimeAppearanceSettings.immersiveLyricControls) {
                                    immersiveControlsController
                                            .onSystemUiImmersiveSuppressionChanged(suppressed);
                                    if (!suppressed) {
                                        reconcileImmersiveInteractiveWakeState(
                                                currentApplicationContext());
                                    }
                                }
                                notificationCapsuleController
                                        .onSystemUiSuppressionChanged(suppressed);
                            }
                            return result;
                        });
                hooked++;
            }
        } catch (Throwable t) {
            error("Failed to hook OplusImmersiveViewManager#applyImmersiveVisibility", t);
        }

        try {
            Class<?> customRowClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.statusbar.notification.customcard.OplusCustomRow");
            Method updateResource = customRowClass == null
                    ? null
                    : findMethodIncludingSuperclasses(customRowClass, "updateResource", boolean.class);
            if (updateResource != null) {
                updateResource.setAccessible(true);
                hook(updateResource)
                        .setId("zhicolor:immersive-custom-row-update-resource")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object result = chain.proceed();
                            if (Boolean.TRUE.equals(chain.getArg(0))) {
                                Object self = chain.getThisObject();
                                if (self instanceof ViewGroup
                                        && immersiveControlsController.isCardActivelyManaged((ViewGroup) self)) {
                                    immersiveControlsController.onCardBackgroundRebuilt((ViewGroup) self);
                                }
                            }
                            return result;
                        });
                hooked++;
            }
            Method setTranslationY = customRowClass == null
                    ? null
                    : findMethodIncludingSuperclasses(customRowClass, "setTranslationY", float.class);
            if (setTranslationY != null) {
                setTranslationY.setAccessible(true);
                hook(setTranslationY)
                        .setId("zhicolor:immersive-custom-row-set-translation-y")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object self = chain.getThisObject();
                            Object arg0 = chain.getArg(0);
                            if (!immersiveControlsController.isApplyingManagedCardVisual()
                                    && self instanceof ViewGroup
                                    && arg0 instanceof Number
                                    && immersiveControlsController.isCardActivelyManaged((ViewGroup) self)) {
                                ViewGroup card = (ViewGroup) self;
                                float incomingY = ((Number) arg0).floatValue();
                                float rewrittenY = immersiveControlsController
                                        .onExternalCardSetTranslationY(card, incomingY);
                                float savedCurrentTy = immersiveControlsController
                                        .decoupleCustomRowCurrentTranslationY(card, rewrittenY);
                                try {
                                    return chain.proceed(new Object[]{ Float.valueOf(rewrittenY) });
                                } finally {
                                    immersiveControlsController
                                            .restoreCustomRowCurrentTranslationY(card, savedCurrentTy);
                                }
                            }
                            return chain.proceed();
                        });
                hooked++;
            }
            Method dispatchTouchEvent = customRowClass == null
                    ? null
                    : findMethodIncludingSuperclasses(
                            customRowClass, "dispatchTouchEvent", MotionEvent.class);
            if (dispatchTouchEvent != null) {
                dispatchTouchEvent.setAccessible(true);
                hook(dispatchTouchEvent)
                        .setId("zhicolor:immersive-custom-row-dispatch-touch")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object self = chain.getThisObject();
                            if (self instanceof ViewGroup
                                    && immersiveControlsController.shouldBlockCardTouch((ViewGroup) self)) {
                                return Boolean.FALSE;
                            }
                            return chain.proceed();
                        });
                hooked++;
            }
        } catch (Throwable t) {
            error("Failed to hook OplusCustomRow#updateResource/setTranslationY/dispatchTouchEvent", t);
        }

        try {
            Class<?> expandableViewExClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.statusbar.notification.row.OplusExpandableViewExImpl");
            Method onDispatchTouchEvent = expandableViewExClass == null
                    ? null
                    : findMethodIncludingSuperclasses(
                            expandableViewExClass, "onDispatchTouchEvent", MotionEvent.class);
            if (onDispatchTouchEvent != null) {
                onDispatchTouchEvent.setAccessible(true);
                hook(onDispatchTouchEvent)
                        .setId("zhicolor:immersive-expandable-ex-dispatch-touch")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            if (immersiveControlsController.shouldBlockExpandableViewExTouch(
                                    chain.getThisObject())) {
                                return null;
                            }
                            return chain.proceed();
                        });
                hooked++;
            }
        } catch (Throwable t) {
            error("Failed to hook OplusExpandableViewExImpl#onDispatchTouchEvent", t);
        }

        try {
            Class<?> customRowViewStateClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.statusbar.notification.customcard.OplusCustomRow$OplusCustomRowViewState");
            if (customRowViewStateClass != null) {
                Method applyToView = customRowViewStateClass.getDeclaredMethod("applyToView", View.class);
                applyToView.setAccessible(true);
                hook(applyToView)
                        .setId("zhicolor:immersive-custom-row-viewstate-apply")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object viewArg = chain.getArg(0);
                            Object result = chain.proceed();
                            if (viewArg instanceof ViewGroup
                                    && immersiveControlsController.isCardActivelyManaged((ViewGroup) viewArg)) {
                                immersiveControlsController.onManagedCardViewStateApplied(
                                        (ViewGroup) viewArg, chain.getThisObject());
                            }
                            return result;
                        });
                hooked++;

                Class<?> animationPropsClass = optionalClass(
                        classLoader,
                        "com.android.systemui.statusbar.notification.stack.AnimationProperties");
                if (animationPropsClass != null) {
                    Method animateTo = customRowViewStateClass.getDeclaredMethod(
                            "animateTo", View.class, animationPropsClass);
                    animateTo.setAccessible(true);
                    hook(animateTo)
                            .setId("zhicolor:immersive-custom-row-viewstate-animate")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object viewArg = chain.getArg(0);
                                boolean intercepted = viewArg instanceof ViewGroup
                                        && immersiveControlsController
                                        .shouldInterceptViewStateAnimateTo((ViewGroup) viewArg);
                                if (intercepted) {
                                    immersiveControlsController
                                            .prepareManagedCardForViewStateAnimateTo((ViewGroup) viewArg);
                                }
                                try {
                                    return chain.proceed();
                                } finally {
                                    if (intercepted) {
                                        immersiveControlsController.onManagedCardViewStateApplied(
                                                (ViewGroup) viewArg, chain.getThisObject());
                                    }
                                }
                            });
                    hooked++;
                }
            }
        } catch (Throwable t) {
            error("Failed to hook OplusCustomRow$OplusCustomRowViewState", t);
        }

        lockscreenImmersiveControlsHooksInstalled = true;
        infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED,
                "Installed lockscreen immersive controls hooks, count=" + hooked);
    }

    @SuppressLint("PrivateApi") // LSPosed hooks target ColorOS 15/16/17 lockscreen capsule classes with soft probing.
    private synchronized void tryInstallLockscreenNotificationCapsuleHooks(ClassLoader classLoader) {
        if (lockscreenNotificationCapsuleHooksInstalled || classLoader == null) {
            return;
        }
        int hooked = 0;
        try {
            Class<?> ctrlClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.notification.lockscreen.capsule.NotificationCapsuleContainerControllerImpl");
            if (ctrlClass != null) {
                Method onViewAttached = findMethodIncludingSuperclasses(ctrlClass, "onViewAttached");
                if (onViewAttached != null) {
                    onViewAttached.setAccessible(true);
                    hook(onViewAttached)
                            .setId("zhicolor:capsule-ctrl-view-attached")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                notificationCapsuleController.observeContainerController(
                                        chain.getThisObject());
                                return result;
                            });
                    hooked++;
                }
                Method onViewDetached = findMethodIncludingSuperclasses(ctrlClass, "onViewDetached");
                if (onViewDetached != null) {
                    onViewDetached.setAccessible(true);
                    hook(onViewDetached)
                            .setId("zhicolor:capsule-ctrl-view-detached")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                notificationCapsuleController.onContainerControllerDetached(
                                        chain.getThisObject());
                                return chain.proceed();
                            });
                    hooked++;
                }
                Method updateAlpha = findMethodIncludingSuperclasses(
                        ctrlClass, "updateKeyguardCapsuleViewAlpha", float.class);
                if (updateAlpha != null) {
                    updateAlpha.setAccessible(true);
                    hook(updateAlpha)
                            .setId("zhicolor:capsule-ctrl-update-alpha")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object arg0 = chain.getArg(0);
                                if (arg0 instanceof Number
                                        && !notificationCapsuleController.isApplyingManagedCapsuleVisual()) {
                                    float incoming = ((Number) arg0).floatValue();
                                    float rewritten = notificationCapsuleController
                                            .onExternalCapsuleAlphaFromController(
                                                    chain.getThisObject(), incoming);
                                    if (Float.compare(rewritten, incoming) != 0) {
                                        return chain.proceed(new Object[]{ Float.valueOf(rewritten) });
                                    }
                                }
                                return chain.proceed();
                            });
                    hooked++;
                }
                Method updateScale = findMethodIncludingSuperclasses(
                        ctrlClass, "updateScaleWithPivot", float.class, float.class, float.class);
                if (updateScale != null) {
                    updateScale.setAccessible(true);
                    hook(updateScale)
                            .setId("zhicolor:capsule-ctrl-update-scale")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                boolean external = !notificationCapsuleController
                                        .isApplyingManagedCapsuleVisual();
                                Object result = chain.proceed();
                                Object self = chain.getThisObject();
                                if (external) {
                                    Object arg0 = chain.getArg(0);
                                    Object arg1 = chain.getArg(1);
                                    Object arg2 = chain.getArg(2);
                                    if (arg0 instanceof Number
                                            && arg1 instanceof Number
                                            && arg2 instanceof Number) {
                                        notificationCapsuleController
                                                .onExternalCapsuleScaleWithPivot(
                                                        self,
                                                        ((Number) arg0).floatValue(),
                                                        ((Number) arg1).floatValue(),
                                                        ((Number) arg2).floatValue());
                                    } else {
                                        notificationCapsuleController.observeContainerController(
                                                self);
                                    }
                                } else {
                                    notificationCapsuleController.observeContainerController(self);
                                }
                                return result;
                            });
                    hooked++;
                }
            }
        } catch (Throwable t) {
            error("Failed to hook NotificationCapsuleContainerControllerImpl", t);
        }

        try {
            Class<?> containerClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.notification.lockscreen.capsule.NotificationCapsuleContainer");
            if (containerClass != null) {
                Method addContainerView = findMethodIncludingSuperclasses(
                        containerClass, "addContainerView", View.class);
                if (addContainerView != null) {
                    addContainerView.setAccessible(true);
                    hook(addContainerView)
                            .setId("zhicolor:capsule-container-add")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                Object self = chain.getThisObject();
                                if (self instanceof ViewGroup) {
                                    notificationCapsuleController.onCapsuleChildrenChanged(
                                            (ViewGroup) self);
                                }
                                return result;
                            });
                    hooked++;
                }
                Method addContainerViewAt = findMethodIncludingSuperclasses(
                        containerClass, "addContainerViewAt", View.class, int.class);
                if (addContainerViewAt != null) {
                    addContainerViewAt.setAccessible(true);
                    hook(addContainerViewAt)
                            .setId("zhicolor:capsule-container-add-at")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                Object self = chain.getThisObject();
                                if (self instanceof ViewGroup) {
                                    notificationCapsuleController.onCapsuleChildrenChanged(
                                            (ViewGroup) self);
                                }
                                return result;
                            });
                    hooked++;
                }
                Method removeContainerView = findMethodIncludingSuperclasses(
                        containerClass, "removeContainerView", View.class);
                if (removeContainerView != null) {
                    removeContainerView.setAccessible(true);
                    hook(removeContainerView)
                            .setId("zhicolor:capsule-container-remove")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                Object self = chain.getThisObject();
                                if (self instanceof ViewGroup) {
                                    notificationCapsuleController.onCapsuleChildrenChanged(
                                            (ViewGroup) self);
                                }
                                return result;
                            });
                    hooked++;
                }
                Method updateColor = findMethodIncludingSuperclasses(
                        containerClass, "updateCapsuleContentColor", boolean.class);
                if (updateColor != null) {
                    updateColor.setAccessible(true);
                    hook(updateColor)
                            .setId("zhicolor:capsule-container-color")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                Object arg0 = chain.getArg(0);
                                if (arg0 instanceof Boolean) {
                                    notificationCapsuleController.onSystemWallpaperLightChanged(
                                            (Boolean) arg0);
                                }
                                return result;
                            });
                    hooked++;
                }
                Method setVisibility = findMethodIncludingSuperclasses(
                        containerClass, "setVisibility", int.class);
                if (setVisibility != null) {
                    setVisibility.setAccessible(true);
                    hook(setVisibility)
                            .setId("zhicolor:capsule-container-visibility")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                Object self = chain.getThisObject();
                                Object arg0 = chain.getArg(0);
                                if (self instanceof ViewGroup && arg0 instanceof Number) {
                                    notificationCapsuleController.onExternalCapsuleVisibility(
                                            (ViewGroup) self, ((Number) arg0).intValue());
                                }
                                return result;
                            });
                    hooked++;
                }
                Method setShowing = findMethodIncludingSuperclasses(
                        containerClass, "setShowing", boolean.class);
                if (setShowing != null) {
                    setShowing.setAccessible(true);
                    hook(setShowing)
                            .setId("zhicolor:capsule-container-showing")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                Object self = chain.getThisObject();
                                Object arg0 = chain.getArg(0);
                                if (self instanceof ViewGroup && arg0 instanceof Boolean) {
                                    notificationCapsuleController.onCapsuleContainerShowingChanged(
                                            (ViewGroup) self, (Boolean) arg0);
                                }
                                return result;
                            });
                    hooked++;
                }
                Method onInterceptTouch = findMethodIncludingSuperclasses(
                        containerClass, "onInterceptTouchEvent", MotionEvent.class);
                if (onInterceptTouch != null) {
                    onInterceptTouch.setAccessible(true);
                    hook(onInterceptTouch)
                            .setId("zhicolor:capsule-container-intercept-touch")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object self = chain.getThisObject();
                                if (self instanceof ViewGroup
                                        && notificationCapsuleController.shouldBlockCapsuleTouch(
                                                (ViewGroup) self)) {
                                    return Boolean.FALSE;
                                }
                                return chain.proceed();
                            });
                    hooked++;
                }
                Method onTouch = findMethodIncludingSuperclasses(
                        containerClass, "onTouchEvent", MotionEvent.class);
                if (onTouch != null) {
                    onTouch.setAccessible(true);
                    hook(onTouch)
                            .setId("zhicolor:capsule-container-touch")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object self = chain.getThisObject();
                                if (self instanceof ViewGroup
                                        && notificationCapsuleController.shouldBlockCapsuleTouch(
                                                (ViewGroup) self)) {
                                    return Boolean.FALSE;
                                }
                                return chain.proceed();
                            });
                    hooked++;
                }
                for (Method candidate : containerClass.getDeclaredMethods()) {
                    if ("generateStackAnimation".equals(candidate.getName())) {
                        candidate.setAccessible(true);
                        hook(candidate)
                                .setId("zhicolor:capsule-container-stack-anim")
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept(chain -> {
                                    notificationCapsuleController.onStackAnimationTriggered();
                                    return chain.proceed();
                                });
                        hooked++;
                        break;
                    }
                }
                for (Method candidate : containerClass.getDeclaredMethods()) {
                    if ("updateImmersiveCard".equals(candidate.getName())
                            && candidate.getParameterTypes().length == 2) {
                        candidate.setAccessible(true);
                        hook(candidate)
                                .setId("zhicolor:capsule-container-update-immersive-card")
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept(chain -> {
                                    Object result = chain.proceed();
                                    Object self = chain.getThisObject();
                                    Object arg0 = chain.getArg(0);
                                    if (self instanceof ViewGroup) {
                                        notificationCapsuleController.onImmersiveCardUpdated(
                                                (ViewGroup) self,
                                                arg0 instanceof View ? (View) arg0 : null);
                                    }
                                    return result;
                                });
                        hooked++;
                        break;
                    }
                }
                Method setScrimAlpha = findMethodIncludingSuperclasses(
                        containerClass, "setScrimAlpha", float.class);
                if (setScrimAlpha != null) {
                    setScrimAlpha.setAccessible(true);
                    hook(setScrimAlpha)
                            .setId("zhicolor:capsule-set-scrim-alpha")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                Object self = chain.getThisObject();
                                Object arg0 = chain.getArg(0);
                                if (self instanceof ViewGroup && arg0 instanceof Number) {
                                    notificationCapsuleController.onExternalAodProgress(
                                            (ViewGroup) self, ((Number) arg0).floatValue());
                                }
                                return result;
                            });
                    hooked++;
                }
            }
        } catch (Throwable t) {
            error("Failed to hook NotificationCapsuleContainer", t);
        }

        try {
            Class<?> cardViewClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.notification.lockscreen.notification.CapsuleNotificationCardView");
            if (cardViewClass != null) {
                for (Method candidate : cardViewClass.getDeclaredMethods()) {
                    if ("bind".equals(candidate.getName())
                            && candidate.getParameterTypes().length == 1) {
                        candidate.setAccessible(true);
                        hook(candidate)
                                .setId("zhicolor:capsule-card-bind")
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept(chain -> {
                                    Object result = chain.proceed();
                                    Object self = chain.getThisObject();
                                    if (self instanceof View) {
                                        notificationCapsuleController.onNotificationCardBound(
                                                (View) self, chain.getArg(0));
                                    }
                                    return result;
                                });
                        hooked++;
                        break;
                    }
                }
            }
        } catch (Throwable t) {
            error("Failed to hook CapsuleNotificationCardView#bind", t);
        }

        try {
            Class<?> notifContainerClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.notification.lockscreen.notification.CapsuleNotificationContainerView");
            if (notifContainerClass != null) {
                String[] names = new String[]{ "showSingle", "showAggregate", "showCapsule" };
                for (String targetName : names) {
                    for (Method candidate : notifContainerClass.getDeclaredMethods()) {
                        if (targetName.equals(candidate.getName())) {
                            candidate.setAccessible(true);
                            hook(candidate)
                                    .setId("zhicolor:capsule-notif-" + targetName)
                                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                    .intercept(chain -> {
                                        Object result = chain.proceed();
                                        Object self = chain.getThisObject();
                                        if (self instanceof View) {
                                            notificationCapsuleController
                                                    .onNotificationContainerUpdated((View) self);
                                        }
                                        return result;
                                    });
                            hooked++;
                            break;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            error("Failed to hook CapsuleNotificationContainerView", t);
        }

        try {
            Class<?> capsuleCardControlClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.notification.lockscreen.capsule.CapsuleCardControl");
            if (capsuleCardControlClass != null) {
                Method isInCapsuleArea = findMethodIncludingSuperclasses(
                        capsuleCardControlClass, "isInCapsuleArea", float.class, float.class);
                if (isInCapsuleArea != null) {
                    isInCapsuleArea.setAccessible(true);
                    hook(isInCapsuleArea)
                            .setId("zhicolor:capsule-card-control-in-area")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                notificationCapsuleController.observeCapsuleCardControl(
                                        chain.getThisObject());
                                if (notificationCapsuleController
                                        .shouldOverrideIsInCapsuleAreaFalse()) {
                                    return Boolean.FALSE;
                                }
                                return chain.proceed();
                            });
                    hooked++;
                }
            }
        } catch (Throwable t) {
            error("Failed to hook CapsuleCardControl#isInCapsuleArea", t);
        }

        try {
            Class<?> extStateManagerClass = optionalClass(
                    classLoader,
                    "com.oplus.systemui.notification.lockscreen.statemanager.LockScreenNotificationExtStateManager");
            if (extStateManagerClass != null) {
                Method goToExtState = findMethodIncludingSuperclasses(
                        extStateManagerClass,
                        "goToExtState",
                        boolean.class,
                        int.class,
                        String.class,
                        int.class,
                        Bundle.class);
                if (goToExtState != null) {
                    goToExtState.setAccessible(true);
                    hook(goToExtState)
                            .setId("zhicolor:capsule-ext-state-goto")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                Object arg1 = chain.getArg(1);
                                int newState = arg1 instanceof Number
                                        ? ((Number) arg1).intValue() : -1;
                                Object arg4 = chain.getArg(4);
                                Bundle extra = arg4 instanceof Bundle ? (Bundle) arg4 : null;
                                notificationCapsuleController.onExtStateManagerUpdated(
                                        chain.getThisObject(), newState, extra);
                                return result;
                            });
                    hooked++;
                }
            }
        } catch (Throwable t) {
            error("Failed to hook LockScreenNotificationExtStateManager#goToExtState", t);
        }

        lockscreenNotificationCapsuleHooksInstalled = true;
        infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED,
                "Installed lockscreen notification capsule hooks, count=" + hooked);
    }

    @SuppressLint("PrivateApi") // LSPosed hook targets the vendor plugin class loader by name.
    private synchronized void tryInstallPluginClassLoaderConstructorHook(
            ClassLoader classLoader) {
        if (pluginClassLoaderConstructorHookInstalled || classLoader == null) {
            return;
        }
        int hooked = 0;
        try {
            Class<?> pluginClassLoaderClass =
                    classLoader.loadClass(OPLUS_PLUGIN_CLASS_LOADER_CLASS);
            Constructor<?>[] constructors = pluginClassLoaderClass.getDeclaredConstructors();
            for (Constructor<?> constructor : constructors) {
                constructor.setAccessible(true);
                hook(constructor)
                        .setId(HOOK_ID_PLUGIN_CLASS_LOADER_CONSTRUCTOR
                                + "-"
                                + hooked
                                + "-"
                                + constructor.getParameterTypes().length)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(this::onPluginClassLoaderConstructed);
                hooked++;
            }
        } catch (Throwable t) {
            error("Failed to hook OPlus plugin ClassLoader constructors", t);
        }
        int factoryHooks = tryInstallPluginClassLoaderFactoryHook(classLoader);
        pluginClassLoaderConstructorHookInstalled = hooked + factoryHooks > 0;
        if (hooked > 0) {
            infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED,
                    "Hooked OPlus plugin ClassLoader constructors, methods=" + hooked);
        }
        if (factoryHooks > 0) {
            infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED,
                    "Hooked OPlus plugin ClassLoader factory, constructorHooks=" + hooked);
        }
        if (!pluginClassLoaderConstructorHookInstalled) {
            infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_FAILED,
                    "No OPlus plugin ClassLoader constructor or factory; waiting for view attachment");
        }
    }

    /**
     * ColorOS 17 inlines the OPlusPluginClassLoader constructor into
     * {@code PluginInstance$PluginFactory.createClassLoader()}, which assigns the loader's
     * package filter only after construction. Its return value is the first point where the
     * loader can resolve plugin classes.
     */
    @SuppressLint("PrivateApi") // LSPosed hook targets the vendor plugin factory by name.
    private int tryInstallPluginClassLoaderFactoryHook(ClassLoader classLoader) {
        Method factoryMethod;
        try {
            factoryMethod = classLoader.loadClass(OPLUS_PLUGIN_FACTORY_CLASS)
                    .getDeclaredMethod(OPLUS_PLUGIN_FACTORY_CREATE_CLASS_LOADER_METHOD);
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            return 0;
        }
        if (!OplusPluginClassLoaderPolicy.isClassLoaderFactory(factoryMethod)) {
            return 0;
        }
        try {
            factoryMethod.setAccessible(true);
            XposedInterface.HookHandle handle = hook(factoryMethod)
                    .setId(HOOK_ID_PLUGIN_CLASS_LOADER_FACTORY)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(this::onPluginClassLoaderCreated);
            return handle == null ? 0 : 1;
        } catch (Throwable t) {
            error("Failed to hook OPlus plugin ClassLoader factory", t);
            return 0;
        }
    }

    private Object onPluginClassLoaderConstructed(XposedInterface.Chain chain) throws Throwable {
        Object result = chain.proceed();
        Object thisObject = chain.getThisObject();
        if (thisObject instanceof ClassLoader) {
            onPluginClassLoaderReady((ClassLoader) thisObject);
        }
        return result;
    }

    private Object onPluginClassLoaderCreated(XposedInterface.Chain chain) throws Throwable {
        Object result = chain.proceed();
        if (result instanceof ClassLoader
                && OplusPluginClassLoaderPolicy.isPluginClassLoader(
                        result, OPLUS_PLUGIN_CLASS_LOADER_CLASS)) {
            onPluginClassLoaderReady((ClassLoader) result);
        }
        return result;
    }

    private void onPluginClassLoaderReady(ClassLoader pluginLoader) {
        if (!OplusPluginClassLoaderPolicy.isReady(pluginLoader)) {
            return;
        }
        dynamicArtworkRuntime.onPluginClassLoader(pluginLoader);
        activatePluginHookGeneration(pluginLoader);
        tryInstallLyricsRecyclerViewHook(pluginLoader);
        tryInstallKuWoPluginMediaModelHook(pluginLoader);
        tryInstallLyricPositionControllerHook(pluginLoader);
    }

    private void activatePluginHookGeneration(ClassLoader pluginLoader) {
        if (pluginLoader == null) {
            return;
        }
        ArrayList<XposedInterface.HookHandle> staleHandles;
        synchronized (pluginHookGenerationLock) {
            if (activePluginClassLoader.get() == pluginLoader) {
                return;
            }
            OfficialLyricMotionController.restoreAll();
            NativeLyricsAnchorPolicy.restoreAll();
            resetLockscreenBackdropContrast();
            backgroundHost.reset();
            immersiveControlsController.restoreAll();
            notificationCapsuleController.restoreAll();
            staleHandles = new ArrayList<>(activePluginHookHandles);
            activePluginHookHandles.clear();
            activePluginClassLoader = new WeakReference<>(pluginLoader);
            lyricsRecyclerHookInstallAttempted = false;
            lyricsRecyclerSetCurrentUnavailable = false;
            lyricsRecyclerModelUpdateMethod = null;
            lyricsRecyclerModelClass = null;
            oplusPluginMediaModelHookInstalled = false;
            oplusPluginKuWoTargets = null;
            resolvedLyricPositionController = null;
            lyricPositionControllerHooked = false;
        }
        synchronized (pluginSeekBarListenerHookLock) {
            hookedPluginSeekBarListenerClasses.clear();
        }
        cancelActiveScrubAndResetMotion();
        activeScrubSeekBar = new WeakReference<>(null);
        synchronized (officialLyricsRecyclerCompatibilityLock) {
            officialLyricsRecyclerBindings.clear();
            unavailableOfficialLyricsRecyclerBindings.clear();
        }
        LYRICS_RECYCLER_FIELD_ACCESSOR.clearCache();
        for (XposedInterface.HookHandle handle : staleHandles) {
            try {
                handle.unhook();
            } catch (Throwable ignored) {
                // The old plugin generation may already have been detached by SystemUI.
            }
        }
        installBackgroundPluginHooks(pluginLoader);
        dynamicArtworkRuntime.onPluginClassLoader(pluginLoader);
    }

    private void installBackgroundPluginHooks(ClassLoader loader) {
        infoAlways(BridgeDebugArea.BOOTSTRAP, "BACKGROUND_PLUGIN_HOOKS", "Installing native background plugin callbacks");
        try {
            Class<?> builder = Class.forName("com.oplus.systemui.plugins.shared.template.section.media.MPImmersiveSectionViewModel$bgModel$1", false, loader);
            Method build = builder.getDeclaredMethod("invokeSuspend", Object.class);
            build.setAccessible(true);
            rememberPluginHookHandle(loader, hook(build).setId("zhi-system-shaped-background-model")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object nativeModel = chain.proceed();
                        return runtimeAppearanceSettings.anyBackgroundEnabled()
                                ? backgroundHost.nativeBackgroundModelBuilt(chain.getThisObject(), nativeModel)
                                : nativeModel;
                    }));
            infoAlways(BridgeDebugArea.BOOTSTRAP, "SYSTEM_SHAPED_ARTWORK_READY", "Native artwork background model hooked");
        } catch (ReflectiveOperationException | RuntimeException failure) {
            error("System artwork background model unavailable for this plugin", failure);
        }
        try {
            Class<?> lyric = Class.forName(LYRICS_RECYCLER_VIEW_CLASS, false, loader);
            Method mode = lyric.getDeclaredMethod("setAodModeStyle", boolean.class);
            rememberPluginHookHandle(loader, hook(mode).setId("zhi-advanced-native-aod")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                        Object result = chain.proceed();
                        if (runtimeAppearanceSettings.anyBackgroundEnabled()) {
                            backgroundHost.nativeAodChanged((View) chain.getThisObject());
                        }
                        if (chain.getArg(0) instanceof Boolean
                                && (runtimeAppearanceSettings.immersiveLyricControls
                                        || runtimeAppearanceSettings.lockscreenMusicNotificationTextLine)) {
                            boolean aod = (Boolean) chain.getArg(0);
                            Object self = chain.getThisObject();
                            Context viewContext = self instanceof View
                                    ? ((View) self).getContext()
                                    : currentApplicationContext();
                            if (aod && isDeviceInteractiveAndNotDozing(viewContext)) {
                                // Ignore stale AOD-true updates delivered after display wake.
                            } else if (!aod && isDeviceInteractiveAndNotDozing(viewContext)) {
                                notifyImmersiveWakeFromAodOrScreenOn(viewContext);
                            } else {
                                if (runtimeAppearanceSettings.immersiveLyricControls) {
                                    immersiveControlsController.onAodChanged(aod);
                                }
                                notificationCapsuleController.onAodChanged(aod);
                            }
                        }
                        return result;
                    }));
        } catch (ReflectiveOperationException | RuntimeException failure) {
            Log.w("ZHIAdvanced", "native AOD callback unavailable; observing native state at traversal", failure);
        }
        try {
            Class<?> lyric = Class.forName(LYRICS_RECYCLER_VIEW_CLASS, false, loader);
            Method drawMethod = findMethodIncludingSuperclasses(lyric, "draw", Canvas.class);
            if (drawMethod != null) {
                drawMethod.setAccessible(true);
                rememberPluginHookHandle(loader, hook(drawMethod)
                        .setId("zhicolor:lyrics-curtain-fade-draw")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            if (!immersiveControlsController.hasActiveCurtainClip()) {
                                return chain.proceed();
                            }
                            Object self = chain.getThisObject();
                            Object arg0 = chain.getArg(0);
                            if (!(self instanceof View) || !(arg0 instanceof Canvas)) {
                                return chain.proceed();
                            }
                            View view = (View) self;
                            Canvas canvas = (Canvas) arg0;
                            int clipBottom = immersiveControlsController.resolveCurtainClipBottomPx(view);
                            int width = view.getWidth();
                            int height = view.getHeight();
                            if (clipBottom <= 0
                                    || clipBottom >= height
                                    || width <= 0
                                    || !view.isVerticalFadingEdgeEnabled()) {
                                return chain.proceed();
                            }
                            int fadeLen = Math.min(view.getVerticalFadingEdgeLength(), clipBottom / 2);
                            if (fadeLen <= 0) {
                                return chain.proceed();
                            }
                            int fadeTop = clipBottom - fadeLen;
                            if (view instanceof ViewGroup) {
                                ViewGroup group = (ViewGroup) view;
                                boolean hasRowNearEdge = false;
                                int childCount = group.getChildCount();
                                for (int i = 0; i < childCount; i++) {
                                    View child = group.getChildAt(i);
                                    if (child != null
                                            && child.getVisibility() != View.GONE
                                            && child.getBottom() + child.getTranslationY() > fadeTop) {
                                        hasRowNearEdge = true;
                                        break;
                                    }
                                }
                                if (!hasRowNearEdge) {
                                    return chain.proceed();
                                }
                            }
                            if (curtainBottomFadePaint == null) {
                                curtainBottomFadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                                curtainBottomFadePaint.setXfermode(
                                        new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
                                curtainBottomFadeShader = new LinearGradient(
                                        0f, 0f, 0f, 1f,
                                        0x00000000, 0xFF000000,
                                        Shader.TileMode.CLAMP);
                                curtainBottomFadePaint.setShader(curtainBottomFadeShader);
                            }
                            int sx = view.getScrollX();
                            int sy = view.getScrollY();
                            curtainBottomFadeMatrix.setScale(1f, (float) fadeLen);
                            curtainBottomFadeMatrix.postTranslate(0f, (float) (sy + fadeTop));
                            curtainBottomFadeShader.setLocalMatrix(curtainBottomFadeMatrix);
                            if (fadeTop > 0) {
                                int topSave = canvas.save();
                                try {
                                    canvas.clipRect(sx, sy, sx + width, sy + fadeTop);
                                    chain.proceed();
                                } finally {
                                    canvas.restoreToCount(topSave);
                                }
                            }
                            int fadeSave = canvas.saveLayer(
                                    (float) sx,
                                    (float) (sy + fadeTop),
                                    (float) (sx + width),
                                    (float) (sy + clipBottom),
                                    null);
                            try {
                                chain.proceed();
                                canvas.drawRect(
                                        (float) sx,
                                        (float) (sy + fadeTop),
                                        (float) (sx + width),
                                        (float) (sy + clipBottom),
                                        curtainBottomFadePaint);
                            } finally {
                                canvas.restoreToCount(fadeSave);
                            }
                            return null;
                        }));
            }
        } catch (Throwable ignored) {
        }
        try {
            Class<?> lyric = Class.forName(LYRICS_RECYCLER_VIEW_CLASS, false, loader);
            Class<?> background = Class.forName("com.oplus.systemui.plugins.shared.template.section.media.e", false, loader);
            Method bind = LyricBackgroundSurfacePolicy.findSectionBindMethod(
                    new Class<?>[]{
                            optionalClass(loader, "com.oplus.systemui.plugins.shared.template.section.media.Y0"),
                            optionalClass(loader, "com.oplus.systemui.plugins.shared.template.section.media.Z0")
                    },
                    lyric,
                    background);
            rememberPluginHookHandle(loader, hook(bind).setId("zhi-advanced-native-bind")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                        Object result = chain.proceed();
                        if (runtimeAppearanceSettings.anyBackgroundEnabled()) {
                            backgroundHost.observeSection(chain.getThisObject(), (ViewGroup) chain.getArg(0));
                        }
                        return result;
                    }));
            for (Method method : LyricBackgroundSurfacePolicy.findBackgroundControllerMethods(background)) {
                final int count = method.getParameterTypes().length;
                rememberPluginHookHandle(loader, hook(method).setId("zhi-advanced-native-background-" + method.getName())
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                            Object result = chain.proceed();
                            if (runtimeAppearanceSettings.anyBackgroundEnabled()) {
                                backgroundHost.observeBackgroundController(chain.getThisObject(),
                                        count == 3 ? chain.getArg(1) : null, count == 3 ? chain.getArg(2) : null);
                            }
                            return result;
                        }));
            }
            infoAlways(BridgeDebugArea.BOOTSTRAP, "BACKGROUND_PLUGIN_READY", "Native background targets hooked");
        } catch (ReflectiveOperationException | RuntimeException failure) {
            error("Background targets unavailable for this plugin", failure);
        }
        installMediaSeekBarPluginHooks(loader);
        installMediaControlGlowPluginHooks(loader);
        installCardArtworkTransitionHook(loader);
    }

    private void installCardArtworkTransitionHook(ClassLoader loader) {
        try {
            LockscreenCardArtworkTransition binding = LockscreenCardArtworkTransition.resolve(loader);
            rememberPluginHookHandle(loader, hook(binding.build)
                    .setId("zhicolor:card-artwork-return")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object transition = chain.proceed();
                        if (!ZhiBridgeRuntime.enabledFor(ZhiBridgeRuntime.currentPackage())) {
                            return transition;
                        }
                        try {
                            View cover = binding.returningArtwork(chain.getThisObject(), transition,
                                    chain.getArg(0), chain.getArg(1), chain.getArg(2));
                            if (cover != null) {
                                headerTranslationButtonController.onCardArtworkReturning(
                                        binding, transition, cover);
                            } else {
                                View enteringCover = binding.enteringArtwork(
                                        chain.getThisObject(),
                                        transition,
                                        chain.getArg(0),
                                        chain.getArg(1),
                                        chain.getArg(2));
                                if (enteringCover != null) {
                                    headerTranslationButtonController.onCardTransitionEntering(
                                            binding, transition, enteringCover);
                                }
                            }
                        } catch (ReflectiveOperationException | RuntimeException ignored) {
                            // Never replay the builder or replace an OEM transition on failure.
                        }
                        return transition;
                    }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // Other plugin generations retain their native card transition.
        }
    }

    private void installMediaControlGlowPluginHooks(ClassLoader loader) {
        if (loader == null) {
            return;
        }
        int hooked = 0;
        try {
            Class<?> seekBarClass = optionalClass(
                    loader,
                    "com.oplus.systemui.plugins.shared.template.component.media.view.DirectionAwareSeekBar");
            if (seekBarClass != null) {
                Method setConic = findMethodIncludingSuperclasses(seekBarClass, "setConicLightColor", int.class);
                if (setConic != null) {
                    setConic.setAccessible(true);
                    XposedInterface.HookHandle handle = hook(setConic)
                            .setId("zhicolor:media-glow-seekbar-conic")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                if (!(runtimeAppearanceSettings.appleBackground && runtimeAppearanceSettings.cardGlowSync)) {
                                    return chain.proceed();
                                }
                                Object arg0 = chain.getArg(0);
                                if (!(arg0 instanceof Number)) {
                                    return chain.proceed();
                                }
                                int nativeColor = ((Number) arg0).intValue();
                                Object owner = chain.getThisObject();
                                int nextColor = backgroundHost.glowSynchronizer()
                                        .onSeekBarConicLightUpdating(owner, nativeColor);
                                if (nextColor != nativeColor) {
                                    return chain.proceed(new Object[]{ Integer.valueOf(nextColor) });
                                }
                                return chain.proceed();
                            });
                    rememberPluginHookHandle(loader, handle);
                    hooked++;
                }
            }

            Class<?> bgViewClass = optionalClass(
                    loader,
                    "com.oplus.systemui.plugins.shared.template.component.media.view.MediaBackGroundView");
            if (bgViewClass != null) {
                Method setNameMethod = findMethodIncludingSuperclasses(bgViewClass, "setName", String.class);
                if (setNameMethod != null) {
                    setNameMethod.setAccessible(true);
                    XposedInterface.HookHandle handle = hook(setNameMethod)
                            .setId("zhicolor:media-glow-bg-set-name")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object owner = chain.getThisObject();
                                Object arg0 = chain.getArg(0);
                                String name = arg0 instanceof String ? (String) arg0 : null;
                                Object result = chain.proceed();
                                if (owner instanceof View
                                        && useHeaderTopLeftTranslationButton(((View) owner).getContext())) {
                                    headerTranslationButtonController.onBackgroundViewName(owner, name);
                                }
                                if (owner instanceof View) {
                                    if ("MP_Notification".equals(name)) {
                                        immersiveControlsController.observeNotificationCardFromBackgroundView(
                                                (View) owner);
                                    } else if ("MP_StatusBar".equals(name)) {
                                        immersiveControlsController.forgetStatusBarCardFromBackgroundView(
                                                (View) owner);
                                    }
                                }
                                boolean glowActive = runtimeAppearanceSettings.appleBackground
                                        && runtimeAppearanceSettings.cardGlowSync;
                                boolean cardTrackActive = (runtimeAppearanceSettings.appleBackground
                                        && runtimeAppearanceSettings.adaptiveTextColor)
                                        || ZhiBridgeRuntime.emptyTitleFallbackEnabled();
                                if (glowActive) {
                                    backgroundHost.glowSynchronizer().onBackgroundViewName(owner, name);
                                }
                                if (cardTrackActive) {
                                    backgroundHost.cardContrastSynchronizer().onBackgroundViewName(owner, name);
                                }
                                return result;
                            });
                    rememberPluginHookHandle(loader, handle);
                    hooked++;
                }
            }

            Class<?> lightClass = optionalClass(
                    loader,
                    "com.oplus.systemui.plugins.shared.template.component.light.f");
            if (lightClass == null && bgViewClass != null) {
                try {
                    lightClass = bgViewClass.getDeclaredField("F").getType();
                } catch (NoSuchFieldException ignored) {
                }
            }
            Class<?> modelClass = optionalClass(
                    loader,
                    "com.oplus.systemui.plugins.shared.template.component.model.F");
            String lightVariant = "NONE";
            if (lightClass != null && modelClass != null) {
                MediaLightDrawableContract.ResolvedMapping mapping =
                        MediaLightDrawableContract.resolve(loader, lightClass, modelClass);
                if (mapping != null) {
                    lightVariant = mapping.variant.name();
                    mapping.shadowMethod.setAccessible(true);
                    XposedInterface.HookHandle shadowHandle = hook(mapping.shadowMethod)
                            .setId("zhicolor:media-glow-light-shadow")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                if (runtimeAppearanceSettings.appleBackground && runtimeAppearanceSettings.cardGlowSync) {
                                    backgroundHost.glowSynchronizer().onLightModelApplied(
                                            chain.getThisObject(), chain.getArg(0), 2);
                                }
                                return result;
                            });
                    rememberPluginHookHandle(loader, shadowHandle);
                    hooked++;

                    mapping.outlineMethod.setAccessible(true);
                    XposedInterface.HookHandle outlineHandle = hook(mapping.outlineMethod)
                            .setId("zhicolor:media-glow-light-outline")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                if (runtimeAppearanceSettings.appleBackground && runtimeAppearanceSettings.cardGlowSync) {
                                    backgroundHost.glowSynchronizer().onLightModelApplied(
                                            chain.getThisObject(), chain.getArg(0), 1);
                                }
                                return result;
                            });
                    rememberPluginHookHandle(loader, outlineHandle);
                    hooked++;
                } else {
                    infoAlways(
                            BridgeDebugArea.BOOTSTRAP,
                            "CONTROL_GLOW_LIGHT_UNSUPPORTED",
                            "Media control glow light contract unsupported for "
                                    + lightClass.getName()
                                    + " / "
                                    + modelClass.getName());
                }
            }

            if (hooked > 0) {
                infoAlways(
                        BridgeDebugArea.BOOTSTRAP,
                        "CONTROL_GLOW_HOOKS_READY",
                        "Media control glow hooks ready, hooks="
                                + hooked
                                + ", lightVariant="
                                + lightVariant);
            }
        } catch (Throwable failure) {
            error("Media control glow hooks unavailable for this plugin", failure);
        }
    }

    private static Method findMethodIncludingSuperclasses(Class<?> type, String name, Class<?>... parameterTypes) {
        Class<?> cursor = type;
        while (cursor != null && cursor != Object.class) {
            try {
                return cursor.getDeclaredMethod(name, parameterTypes);
            } catch (NoSuchMethodException ignored) {
            }
            cursor = cursor.getSuperclass();
        }
        return null;
    }

    private void installMediaSeekBarPluginHooks(ClassLoader loader) {
        if (loader == null) {
            return;
        }
        try {
            Class<?> seekBarBaseClass = optionalClass(loader, COUI_SEEK_BAR_BASE_CLASS);
            if (seekBarBaseClass == null) {
                return;
            }
            int hooked = 0;
            for (Method method : seekBarBaseClass.getDeclaredMethods()) {
                if (method.isBridge() || java.lang.reflect.Modifier.isStatic(method.getModifiers())
                        || java.lang.reflect.Modifier.isAbstract(method.getModifiers())) {
                    continue;
                }
                Class<?>[] params = method.getParameterTypes();
                if ("setOnSeekBarChangeListener".equals(method.getName()) && params.length == 1) {
                    method.setAccessible(true);
                    XposedInterface.HookHandle handle = hook(method)
                            .setId(HOOK_ID_MEDIA_SEEK_BAR + "-set-listener")
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(ZhiBridgeRuntime.guard(chain -> {
                                Object result = chain.proceed();
                                Object owner = chain.getThisObject();
                                Object listener = chain.getArg(0);
                                if (owner instanceof View
                                        && isDirectionAwareSeekBar((View) owner)
                                        && listener != null) {
                                    ensurePluginSeekBarListenerHooked(
                                            loader, seekBarBaseClass, listener.getClass());
                                }
                                return result;
                            }, "onMediaSeekBarSetListener"));
                    rememberPluginHookHandle(loader, handle);
                    hooked++;
                } else if (method.getReturnType() == void.class
                        && params.length == 2
                        && params[0] == boolean.class
                        && params[1] == boolean.class) {
                    // Unique non-abstract void(boolean, boolean) on core.b: onStartTrackingTouch.
                    method.setAccessible(true);
                    XposedInterface.HookHandle handle = hook(method)
                            .setId(HOOK_ID_MEDIA_SEEK_BAR + "-start-tracking-" + method.getName())
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(ZhiBridgeRuntime.guard(chain -> {
                                Object result = chain.proceed();
                                Object owner = chain.getThisObject();
                                if (owner instanceof View
                                        && isDirectionAwareSeekBar((View) owner)
                                        && Boolean.TRUE.equals(chain.getArg(0))
                                        && Boolean.TRUE.equals(chain.getArg(1))) {
                                    onMediaSeekBarScrubStart((View) owner);
                                }
                                return result;
                            }, "onMediaSeekBarStartTracking"));
                    rememberPluginHookHandle(loader, handle);
                    hooked++;
                }
            }
            if (hooked > 0) {
                infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED,
                        "Hooked media progress SeekBar live-scrub callbacks, methods=" + hooked);
            }
        } catch (Throwable failure) {
            error("Media progress SeekBar hooks unavailable for this plugin", failure);
        }
    }

    private void observeAttachedDirectionAwareSeekBar(View seekBar) {
        if (seekBar == null) {
            return;
        }
        ClassLoader loader = seekBar.getClass().getClassLoader();
        if (loader == null) {
            return;
        }
        Class<?> seekBarBaseClass = findAncestorClassByName(seekBar.getClass(), COUI_SEEK_BAR_BASE_CLASS);
        if (seekBarBaseClass == null) {
            return;
        }
        for (Field field : seekBarBaseClass.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())
                    || !field.getType().isInterface()) {
                continue;
            }
            Object candidate = readField(seekBar, field);
            if (candidate != null && hasPluginSeekBarListenerShape(candidate.getClass(), seekBarBaseClass)) {
                ensurePluginSeekBarListenerHooked(loader, seekBarBaseClass, candidate.getClass());
                return;
            }
        }
    }

    private static boolean hasPluginSeekBarListenerShape(
            Class<?> listenerClass,
            Class<?> seekBarBaseClass) {
        if (listenerClass == null || seekBarBaseClass == null) {
            return false;
        }
        boolean hasProgress = false;
        boolean hasStop = false;
        for (Method method : listenerClass.getDeclaredMethods()) {
            if (method.isBridge() || java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    || method.getReturnType() != void.class) {
                continue;
            }
            Class<?>[] params = method.getParameterTypes();
            if (params.length == 2 && params[0] == seekBarBaseClass && params[1] == int.class) {
                hasProgress = true;
            } else if (params.length == 1 && params[0] == seekBarBaseClass) {
                hasStop = true;
            }
        }
        return hasProgress && hasStop;
    }

    private void ensurePluginSeekBarListenerHooked(
            ClassLoader loader,
            Class<?> seekBarBaseClass,
            Class<?> listenerClass) {
        if (loader == null || seekBarBaseClass == null || listenerClass == null) {
            return;
        }
        synchronized (pluginSeekBarListenerHookLock) {
            if (!hookedPluginSeekBarListenerClasses.add(listenerClass)) {
                return;
            }
        }
        try {
            int hooked = 0;
            for (Method method : listenerClass.getDeclaredMethods()) {
                if (method.isBridge() || java.lang.reflect.Modifier.isStatic(method.getModifiers())
                        || method.getReturnType() != void.class) {
                    continue;
                }
                Class<?>[] params = method.getParameterTypes();
                if (params.length == 2 && params[0] == seekBarBaseClass && params[1] == int.class) {
                    method.setAccessible(true);
                    XposedInterface.HookHandle handle = hook(method)
                            .setId(HOOK_ID_MEDIA_SEEK_BAR + "-progress-" + method.getName())
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(ZhiBridgeRuntime.guard(chain -> {
                                Object result = chain.proceed();
                                Object seekBarObj = chain.getArg(0);
                                Object progressArg = chain.getArg(1);
                                if (seekBarObj instanceof View
                                        && progressArg instanceof Number
                                        && isDirectionAwareSeekBar((View) seekBarObj)
                                        && isPluginSeekBarUserDragging((View) seekBarObj)) {
                                    onMediaSeekBarScrubProgress(
                                            (View) seekBarObj,
                                            ((Number) progressArg).intValue(),
                                            chain.getThisObject());
                                }
                                return result;
                            }, "onMediaSeekBarProgress"));
                    rememberPluginHookHandle(loader, handle);
                    hooked++;
                } else if (params.length == 1 && params[0] == seekBarBaseClass) {
                    method.setAccessible(true);
                    XposedInterface.HookHandle handle = hook(method)
                            .setId(HOOK_ID_MEDIA_SEEK_BAR + "-stop-" + method.getName())
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(ZhiBridgeRuntime.guard(chain -> {
                                Object result = chain.proceed();
                                Object seekBarObj = chain.getArg(0);
                                if (seekBarObj instanceof View
                                        && isDirectionAwareSeekBar((View) seekBarObj)) {
                                    onMediaSeekBarScrubStop(
                                            (View) seekBarObj,
                                            chain.getThisObject());
                                }
                                return result;
                            }, "onMediaSeekBarStopTracking"));
                    rememberPluginHookHandle(loader, handle);
                    hooked++;
                }
            }
            if (hooked > 0) {
                infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED,
                        "Hooked media SeekBar listener " + listenerClass.getName()
                                + ", methods=" + hooked);
            }
        } catch (Throwable failure) {
            synchronized (pluginSeekBarListenerHookLock) {
                hookedPluginSeekBarListenerClasses.remove(listenerClass);
            }
            error("Could not hook media SeekBar listener " + listenerClass.getName(), failure);
        }
    }

    private static boolean isDirectionAwareSeekBar(View view) {
        return view != null
                && findAncestorClassByName(view.getClass(), DIRECTION_AWARE_SEEK_BAR_CLASS) != null;
    }

    private static Class<?> findAncestorClassByName(Class<?> start, String className) {
        for (Class<?> current = start; current != null; current = current.getSuperclass()) {
            if (className.equals(current.getName())) {
                return current;
            }
        }
        return null;
    }

    private boolean isPluginSeekBarUserDragging(View seekBar) {
        if (isLyricScrubbingNow()) {
            return true;
        }
        Object dragging = invokeNoArgByName(seekBar, "getMStartDragging");
        return Boolean.TRUE.equals(dragging);
    }

    private static final class ScrubRecyclerBinding {
        final WordLyricModel model;
        final int width;
        final boolean applePosition;
        final LyricScrubMotionController.ScrollSession session;

        ScrubRecyclerBinding(
                WordLyricModel model,
                int width,
                boolean applePosition,
                LyricScrubMotionController.ScrollSession session) {
            this.model = model;
            this.width = width;
            this.applePosition = applePosition;
            this.session = session;
        }
    }

    private boolean isLyricScrubSyncEnabled() {
        if (!ZhiBridgeRuntime.enabled()) {
            return false;
        }
        LyricUiConfig config = runtimeLyricUiConfig;
        return config == null || config.scrubSyncEnabled;
    }

    private boolean isLyricScrubMotionActive() {
        synchronized (scrubScrollSessionsLock) {
            for (ScrubRecyclerBinding binding : scrubScrollSessions.values()) {
                if (binding != null && binding.session.isActive()) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isLyricScrubMotionActive(View recycler) {
        if (recycler == null) {
            return false;
        }
        synchronized (scrubScrollSessionsLock) {
            ScrubRecyclerBinding binding = scrubScrollSessions.get(recycler);
            return binding != null && binding.session.isActive();
        }
    }

    private boolean shouldSuppressSecondaryAndDotsForScrub() {
        return false;
    }

    private float sampleScrubTrackingBlurFactor(long nowMs) {
        return scrubTrackingBlurTransition.sample(nowMs);
    }

    private boolean isScrubTrackingBlurAnimating(long nowMs) {
        return scrubTrackingBlurTransition.isAnimating(nowMs);
    }

    private boolean isLyricScrubScaleNeutralized() {
        return isLyricScrubbingNow() || scrubTrackingBlurTransition.target() < 0.5f;
    }

    private boolean moduleOwnsOfficialRowScale() {
        return ZhiBridgeRuntime.enabled()
                && systemUiOwnsNativeLyricsRecycler()
                && currentWordLyricModel != null;
    }

    private void forgetScrubScrollSession(View recycler) {
        if (recycler == null) {
            return;
        }
        synchronized (scrubScrollSessionsLock) {
            ScrubRecyclerBinding removed = scrubScrollSessions.remove(recycler);
            if (removed != null) {
                removed.session.cancel();
            }
        }
    }

    private void cancelActiveScrubAndResetMotion() {
        immersiveControlsController.onScrubbingChanged(false);
        lyricScrubSyncPolicy.cancelScrub();
        scrubTrackingBlurTransition.reset();
        scrubSecondaryHandoffForceAnimate = false;
        scrubMotionFramePosted = false;
        mainHandler.removeCallbacks(scrubMotionFrameRunnable);
        synchronized (scrubScrollSessionsLock) {
            for (ScrubRecyclerBinding binding : scrubScrollSessions.values()) {
                if (binding != null) {
                    binding.session.cancel();
                }
            }
            scrubScrollSessions.clear();
        }
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler != null) {
                recycler.removeCallbacks(scrubMotionFrameRunnable);
                if (recycler.isAttachedToWindow()) {
                    invalidateLyricsRecyclerDescendants(recycler);
                }
            }
        }
    }

    private void onMediaSeekBarScrubStart(View seekBar) {
        if (seekBar != null && runtimeAppearanceSettings.immersiveLyricControls) {
            immersiveControlsController.onScrubbingChanged(true);
        }
        if (!isLyricScrubSyncEnabled() || seekBar == null) {
            return;
        }
        WordLyricModel model = currentWordLyricModel;
        if (model == null || model.lines.isEmpty() || !hasAttachedLyricsRecyclerView()) {
            return;
        }
        refreshTrackDurationFromBoundControllerIfMissing();
        activeScrubSeekBar = new WeakReference<>(seekBar);
        long now = SystemClock.elapsedRealtime();
        long initialPos = estimatePlaybackPositionMillis();
        long preSeekPos = rawBasePlaybackPositionMillis(now);
        lyricScrubSyncPolicy.beginScrub(
                initialPos,
                preSeekPos,
                lastPlaybackIsPlaying,
                lastPlaybackSpeed,
                now);
        ++lyricRecyclerForceAlignGeneration;
        adaptiveLineTimedLagCandidateIndex = -1;
        adaptiveLineTimedLagObservedAtElapsedMs = -1L;
        cancelAllPendingNativeOverlapHandoffs();
        clearSeedlingActiveLyricHint();
        timedLyricGuardPosition = -1L;

        boolean motionEnabled = useLyricMotion();
        scrubTrackingBlurTransition.enterTracking(now, motionEnabled);
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler == null
                    || !recycler.isAttachedToWindow()
                    || recycler.getVisibility() != View.VISIBLE) {
                continue;
            }
            invokeNoArgByName(recycler, "stopScroll");
            cancelLyricsRecyclerChildScaleAnimators(recycler);
            resetAppleLyricCascade(recycler);
            ScrubRecyclerBinding binding = ensureScrubScrollBinding(recycler, model);
            if (binding != null) {
                float[] obs = calibrateScrubScrollMapAndObserve(recycler, binding, -1);
                binding.session.enterDragging(obs[0], obs[1] > 0.5f, now, motionEnabled);
            }
            if (motionEnabled && runtimeLyricUiConfig != null && runtimeLyricUiConfig.scaleEnabled) {
                animateLyricsRecyclerScrubScale(recycler, -1, true);
            }
            invalidateLyricsRecyclerDescendants(recycler);
            requestLyricAnimationFrame(recycler);
        }
        if (hasSecondaryVocalsInModel(model) || hasWaitingDotsInModel(model)) {
            prepareCurrentSecondaryLyricLayoutAndSchedulePump(
                    model,
                    shouldAnimateSecondaryLyricLayout(),
                    -1,
                    true);
        }
        scheduleScrubMotionFramePump();
    }

    private void onMediaSeekBarScrubProgress(View seekBar, int progress, Object listener) {
        if (!isLyricScrubSyncEnabled() || seekBar == null) {
            return;
        }
        WordLyricModel model = currentWordLyricModel;
        if (model == null || model.lines.isEmpty() || !hasAttachedLyricsRecyclerView()) {
            return;
        }
        if (!isLyricScrubbingNow()) {
            onMediaSeekBarScrubStart(seekBar);
        }
        int max = readSeekBarMax(seekBar);
        long durationMs = resolveScrubTrackDurationMs(listener, max, model);
        long targetMs = LyricScrubSyncPolicy.progressToMillis(progress, max, durationMs);
        if (targetMs < 0L) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        activeScrubSeekBar = new WeakReference<>(seekBar);
        lyricScrubSyncPolicy.updateScrub(targetMs, now);
        double continuousRow = LyricScrubMotionController.continuousAdapterPosition(model, targetMs, true);
        int targetAdapterIndex = resolveScrubTargetAdapterIndex(model, targetMs);
        WordLine targetLine = targetAdapterIndex >= 0
                ? model.lineAtAdapterIndex(targetAdapterIndex)
                : null;
        if (targetLine != null) {
            activeLyricLine = targetLine.normalizedText;
            activeLyricLineTimeMs = targetLine.timeMillis;
        }
        cancelAllPendingNativeOverlapHandoffs();
        clearSeedlingActiveLyricHint();
        timedLyricGuardPosition = -1L;

        if ((hasSecondaryVocalsInModel(model) || hasWaitingDotsInModel(model))
                && (targetAdapterIndex != secondaryLayoutFocusIndex
                        || hasDynamicRowLayoutMismatch(model, targetMs))) {
            prepareCurrentSecondaryLyricLayoutAndSchedulePump(
                    model,
                    shouldAnimateSecondaryLyricLayout(),
                    targetAdapterIndex,
                    false);
        }

        boolean motionEnabled = useLyricMotion();
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler == null
                    || !recycler.isAttachedToWindow()
                    || recycler.getVisibility() != View.VISIBLE) {
                continue;
            }
            ScrubRecyclerBinding binding = ensureScrubScrollBinding(recycler, model);
            if (binding != null) {
                if (!binding.session.isActive()) {
                    float[] obs = calibrateScrubScrollMapAndObserve(recycler, binding, -1);
                    binding.session.enterDragging(obs[0], obs[1] > 0.5f, now, motionEnabled);
                }
                binding.session.updateDragTarget(continuousRow, now);
            }
        }
        if (!motionEnabled) {
            runScrubMotionFrame();
        } else {
            scheduleScrubMotionFramePump();
        }
    }

    private void onMediaSeekBarScrubStop(View seekBar, Object listener) {
        if (seekBar == null) {
            return;
        }
        immersiveControlsController.onScrubbingChanged(false);
        if (activeScrubSeekBar.get() == seekBar) {
            activeScrubSeekBar = new WeakReference<>(null);
        }
        if (!isLyricScrubSyncEnabled()) {
            cancelActiveScrubAndResetMotion();
            return;
        }
        WordLyricModel model = currentWordLyricModel;
        long now = SystemClock.elapsedRealtime();
        if (model == null || model.lines.isEmpty() || !hasAttachedLyricsRecyclerView()) {
            cancelActiveScrubAndResetMotion();
            return;
        }
        int max = readSeekBarMax(seekBar);
        int progress = readSeekBarProgress(seekBar);
        long durationMs = resolveScrubTrackDurationMs(listener, max, model);
        long finalMs = LyricScrubSyncPolicy.progressToMillis(progress, max, durationMs);
        if (finalMs < 0L) {
            finalMs = lyricScrubSyncPolicy.resolveEffectivePositionMillis(
                    -1L, lastPlaybackIsPlaying, lastPlaybackSpeed, now);
        }
        if (finalMs < 0L) {
            cancelActiveScrubAndResetMotion();
            return;
        }
        lyricScrubSyncPolicy.commitScrub(finalMs, lastPlaybackIsPlaying, now);
        // Hold local fallback clock frozen at finalMs while the player loads/buffers the seek
        // target, preventing premature run-ahead and backward bounce when audio actually resumes.
        lastComputedPositionMs = finalMs;
        lastComputedPositionElapsedMs = -1L;
        timedLyricGuardPosition = -1L;
        clearSeedlingActiveLyricHint();
        cancelAllPendingNativeOverlapHandoffs();

        int targetAdapterIndex = resolveScrubTargetAdapterIndex(model, finalMs);
        WordLine targetLine = targetAdapterIndex >= 0
                ? model.lineAtAdapterIndex(targetAdapterIndex)
                : null;
        if (targetLine != null) {
            activeLyricLine = targetLine.normalizedText;
            activeLyricLineTimeMs = targetLine.timeMillis;
        }
        if (targetAdapterIndex >= 0) {
            lastLyricsRecyclerIndex = targetAdapterIndex;
            lastAdaptiveLineTimedRecyclerAlignedIndex = targetAdapterIndex;
        }
        ++lyricRecyclerForceAlignGeneration;
        adaptiveLineTimedLagCandidateIndex = -1;
        adaptiveLineTimedLagObservedAtElapsedMs = -1L;
        boolean motionEnabled = useLyricMotion();
        int motionMode = runtimeLyricUiConfig == null
                ? LyricUiConfig.MOTION_APPLE
                : runtimeLyricUiConfig.motionMode;
        boolean startedAnySettle = false;
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler == null
                    || !recycler.isAttachedToWindow()
                    || recycler.getVisibility() != View.VISIBLE) {
                continue;
            }
            if (targetAdapterIndex >= 0) {
                writeLyricsRecyclerCurrentIndex(recycler, targetAdapterIndex);
                syncNativeLyricsAnchor(recycler, targetAdapterIndex);
            }
            ScrubRecyclerBinding binding = ensureScrubScrollBinding(recycler, model);
            if (binding != null && targetAdapterIndex >= 0) {
                calibrateScrubScrollMapAndObserve(recycler, binding, targetAdapterIndex);
                binding.session.beginSettle(targetAdapterIndex, now, motionMode, motionEnabled);
                startedAnySettle = true;
            }
        }
        if (!startedAnySettle) {
            scrubTrackingBlurTransition.leaveTracking(now, motionEnabled);
            if (targetAdapterIndex >= 0) {
                prepareCurrentSecondaryLyricLayoutAndSchedulePump(
                        model,
                        shouldAnimateSecondaryLyricLayout(),
                        targetAdapterIndex,
                        true);
            }
        }
        // Step immediately so short drags release blur/scale/secondary handoff with zero frame lag.
        runScrubMotionFrame();
        TextView activeView = firstActiveLyricTextView();
        if (activeView != null) {
            scheduleActiveLyricRefresh(activeView, ACTIVE_LYRIC_FRAME_DELAY_MS);
        }
    }

    private void scheduleScrubMotionFramePump() {
        if (scrubMotionFramePosted) {
            return;
        }
        View anchor = firstAttachedVisibleLyricsRecyclerView();
        scrubMotionFramePosted = true;
        if (anchor != null) {
            anchor.postOnAnimation(scrubMotionFrameRunnable);
        } else {
            mainHandler.post(scrubMotionFrameRunnable);
        }
    }

    private View firstAttachedVisibleLyricsRecyclerView() {
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler != null
                    && recycler.isAttachedToWindow()
                    && recycler.getVisibility() == View.VISIBLE) {
                return recycler;
            }
        }
        return null;
    }

    private void runScrubMotionFrame() {
        scrubMotionFramePosted = false;
        if (!isLyricScrubSyncEnabled()) {
            cancelActiveScrubAndResetMotion();
            return;
        }
        WordLyricModel model = currentWordLyricModel;
        long now = SystemClock.elapsedRealtime();
        boolean anySessionActive = false;
        boolean anyReleasedHandoff = false;
        int releasedHandoffTarget = -1;
        boolean motionEnabled = useLyricMotion();

        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler == null
                    || !recycler.isAttachedToWindow()
                    || recycler.getVisibility() != View.VISIBLE) {
                continue;
            }
            ScrubRecyclerBinding binding;
            synchronized (scrubScrollSessionsLock) {
                binding = scrubScrollSessions.get(recycler);
            }
            if (binding == null || binding.model != model || !binding.session.isActive()) {
                continue;
            }
            int preferRow = binding.session.settleTargetRow();
            float[] obs = calibrateScrubScrollMapAndObserve(recycler, binding, preferRow);
            boolean hasObserved = obs[1] > 0.5f;
            float observedY = obs[0];
            boolean targetLaidOut = preferRow >= 0
                    && findChildForAdapterPos(recycler, preferRow) != null;
            LyricScrubMotionController.StepResult step = binding.session.step(
                    now, observedY, hasObserved, targetLaidOut);
            applyScrubScrollStepToRecycler(recycler, binding, step, observedY, hasObserved);
            if (step.justReleasedHandoff) {
                anyReleasedHandoff = true;
                releasedHandoffTarget = step.settleTargetRow;
                scrubTrackingBlurTransition.leaveTracking(now, motionEnabled);
                if (step.settleTargetRow >= 0) {
                    writeLyricsRecyclerCurrentIndex(recycler, step.settleTargetRow);
                    syncNativeLyricsAnchor(recycler, step.settleTargetRow);
                }
                animateLyricsRecyclerScrubScale(recycler, step.settleTargetRow, motionEnabled);
            }
            if (step.justFinishedSettle && step.settleTargetRow >= 0) {
                finishScrubSettleAnchorPolish(recycler, step.settleTargetRow);
            }
            if (step.active) {
                anySessionActive = true;
            }
            invalidateLyricsRecyclerDescendants(recycler);
            requestLyricAnimationFrame(recycler);
        }

        if (anyReleasedHandoff && model != null) {
            boolean secondaryRunning = prepareCurrentSecondaryLyricLayoutAndSchedulePump(
                    model,
                    shouldAnimateSecondaryLyricLayout(),
                    releasedHandoffTarget,
                    true);
            if (secondaryRunning) {
                lastWaitingDotsAnimationPumpElapsedMs = now;
            }
            for (View recycler : snapshotLyricsRecyclerViews()) {
                if (recycler != null && recycler.isAttachedToWindow() && releasedHandoffTarget >= 0) {
                    syncNativeLyricsAnchor(recycler, releasedHandoffTarget);
                }
            }
            requestSecondaryLyricLayoutRefresh();
        }

        boolean blurAnimating = scrubTrackingBlurTransition.isAnimating(now);
        if (blurAnimating && !anySessionActive) {
            for (View recycler : snapshotLyricsRecyclerViews()) {
                if (recycler != null
                        && recycler.isAttachedToWindow()
                        && recycler.getVisibility() == View.VISIBLE) {
                    invalidateLyricsRecyclerDescendants(recycler);
                    requestLyricAnimationFrame(recycler);
                }
            }
        }
        if (anySessionActive || blurAnimating) {
            scheduleScrubMotionFramePump();
        }
    }

    private void applyScrubScrollStepToRecycler(
            View recycler,
            ScrubRecyclerBinding binding,
            LyricScrubMotionController.StepResult step,
            float beforeObservedY,
            boolean hasBeforeObserved) {
        if (recycler == null || binding == null || step == null) {
            return;
        }
        int dy = Math.round(step.deltaScrollY);
        if (dy == 0 && !step.justFinishedSettle) {
            return;
        }
        int maxSmoothStepPx = Math.max(Math.round(recycler.getHeight() * 1.25f), 400);
        boolean hasChildren = recycler instanceof ViewGroup && ((ViewGroup) recycler).getChildCount() > 0;
        if (hasChildren && Math.abs(dy) <= maxSmoothStepPx) {
            if (dy != 0) {
                recycler.scrollBy(0, dy);
                float[] after = calibrateScrubScrollMapAndObserve(
                        recycler, binding, step.settleTargetRow);
                if (after[1] > 0.5f) {
                    boolean canContinue = recycler.canScrollVertically(dy > 0 ? 1 : -1);
                    boolean hitBoundary = hasBeforeObserved
                            && !canContinue
                            && Math.abs((after[0] - beforeObservedY) - dy) > 2.5f;
                    binding.session.recordAppliedRecyclerY(
                            hasBeforeObserved ? beforeObservedY : Float.NaN,
                            dy,
                            after[0],
                            hitBoundary);
                }
            }
        } else {
            binding.session.map().computePositionAndOffset(step.nextScrollY, scrubRowOffsetScratch);
            scrollLyricsRecyclerToPositionWithOffset(
                    recycler, scrubRowOffsetScratch[0], scrubRowOffsetScratch[1]);
            binding.session.recordAppliedRecyclerY(step.nextScrollY, false);
        }
    }

    private void finishScrubSettleAnchorPolish(View recycler, int targetRow) {
        if (recycler == null || targetRow < 0 || !recycler.isAttachedToWindow()) {
            return;
        }
        writeLyricsRecyclerCurrentIndex(recycler, targetRow);
        lastAdaptiveLineTimedRecyclerAlignedIndex = targetRow;
        adaptiveLineTimedLagCandidateIndex = -1;
        adaptiveLineTimedLagObservedAtElapsedMs = -1L;
        int topOffset = syncNativeLyricsAnchorAndReturnTop(recycler, targetRow);
        if (topOffset == Integer.MIN_VALUE) {
            topOffset = computeLyricsRecyclerTopOffset(recycler, targetRow);
        }
        View targetChild = findChildForAdapterPos(recycler, targetRow);
        if (targetChild != null && targetChild.isLaidOut()) {
            int topMargin = readChildTopMarginPx(targetChild);
            int actualOffset = (targetChild.getTop() - topMargin) - recycler.getPaddingTop();
            int error = actualOffset - topOffset;
            if (Math.abs(error) > 1) {
                if (Math.abs(error) <= Math.max(recycler.getHeight(), 400)) {
                    recycler.scrollBy(0, error);
                } else {
                    scrollLyricsRecyclerToPositionWithOffset(recycler, targetRow, topOffset);
                }
            }
        } else {
            scrollLyricsRecyclerToPositionWithOffset(recycler, targetRow, topOffset);
        }
        requestSecondaryLyricLayoutRefresh();
    }

    private ScrubRecyclerBinding ensureScrubScrollBinding(View recycler, WordLyricModel model) {
        if (recycler == null || model == null || recycler.getHeight() <= 0) {
            return null;
        }
        int adapterCount = readLyricsRecyclerAdapterItemCount(recycler);
        if (adapterCount <= 0) {
            adapterCount = !model.officialLines.isEmpty()
                    ? model.officialLines.size()
                    : model.lines.size();
        }
        if (adapterCount <= 0) {
            return null;
        }
        int width = recycler.getWidth();
        boolean applePosition = runtimeAppearanceSettings.applePosition;
        synchronized (scrubScrollSessionsLock) {
            ScrubRecyclerBinding existing = scrubScrollSessions.get(recycler);
            if (existing != null
                    && existing.model == model
                    && existing.width == width
                    && existing.applePosition == applePosition
                    && existing.session.map().rowCount() == adapterCount) {
                return existing;
            }
            boolean[] waitingFlags = new boolean[adapterCount];
            for (int i = 0; i < adapterCount; i++) {
                WordLine line = model.lineAtAdapterIndex(i);
                waitingFlags[i] = line != null && line.isWaitingDots;
            }
            int normalSpacing = resolveConfiguredOrNativeLineSpacingPx(recycler);
            int defaultRowHeight = Math.max(
                    1,
                    dp(recycler.getContext(), WordLyricRenderConstants.LYRIC_SLOT_MIN_HEIGHT_DP));
            int defaultPitch = Math.max(1, defaultRowHeight + Math.max(0, normalSpacing));
            int firstTopMargin = applePosition ? resolveAppleTopInsetPx(recycler) : 0;
            int defaultTopOffset = applePosition
                    ? Math.max(0, firstTopMargin - recycler.getPaddingTop())
                    : Math.max(
                            0,
                            computeActiveLyricsRecyclerDesiredCenter(recycler, Math.min(1, adapterCount - 1))
                                    - recycler.getPaddingTop()
                                    - defaultRowHeight / 2);
            LyricScrubMotionController.VirtualScrollMap map =
                    new LyricScrubMotionController.VirtualScrollMap(
                            adapterCount,
                            waitingFlags,
                            defaultPitch,
                            firstTopMargin,
                            defaultTopOffset);
            ScrubRecyclerBinding created = new ScrubRecyclerBinding(
                    model,
                    width,
                    applePosition,
                    new LyricScrubMotionController.ScrollSession(map));
            scrubScrollSessions.put(recycler, created);
            return created;
        }
    }

    private float[] calibrateScrubScrollMapAndObserve(
            View recycler,
            ScrubRecyclerBinding binding,
            int preferredRow) {
        float[] result = new float[]{0f, 0f};
        if (!(recycler instanceof ViewGroup) || binding == null) {
            return result;
        }
        LyricScrubMotionController.VirtualScrollMap map = binding.session.map();
        boolean applePosition = runtimeAppearanceSettings.applePosition;
        int firstTopMargin = applePosition ? resolveAppleTopInsetPx(recycler) : 0;
        int defaultTopOffset = applePosition
                ? Math.max(0, firstTopMargin - recycler.getPaddingTop())
                : map.topOffsetOf(Math.min(1, Math.max(0, map.rowCount() - 1)));
        map.updateLayoutConfig(0, firstTopMargin, defaultTopOffset);

        ViewGroup group = (ViewGroup) recycler;
        int paddingTop = recycler.getPaddingTop();
        int fallbackRefRow = -1;
        int fallbackRefOffset = 0;
        int preferredRefRow = -1;
        int preferredRefOffset = 0;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null || !child.isLaidOut()) {
                continue;
            }
            int pos = readRecyclerChildPosition(recycler, child);
            if (pos < 0 || pos >= map.rowCount()) {
                continue;
            }
            int height = child.getHeight();
            WordLine line = binding.model == null ? null : binding.model.lineAtAdapterIndex(pos);
            boolean isWaiting = line != null && line.isWaitingDots;
            if (height <= 0 && !isWaiting) {
                continue;
            }
            int topMargin = readChildTopMarginPx(child);
            int bottomMargin = readChildBottomMarginPx(child);
            int decoratedPitch = Math.max(0, topMargin + height + bottomMargin);
            int topOffset = computeLyricsRecyclerTopOffset(recycler, pos);
            map.updateMeasuredRow(pos, decoratedPitch, topOffset, true);
            int decoratedTopMinusPadding = (child.getTop() - topMargin) - paddingTop;
            if (pos == preferredRow && (!isWaiting || height > 0)) {
                preferredRefRow = pos;
                preferredRefOffset = decoratedTopMinusPadding;
            }
            if (fallbackRefRow < 0 && !isWaiting && height > 0) {
                fallbackRefRow = pos;
                fallbackRefOffset = decoratedTopMinusPadding;
            }
        }
        if (preferredRow >= 0 && preferredRow < map.rowCount() && preferredRefRow < 0) {
            // Keep target row's exact topOffset updated even before it enters the viewport,
            // without marking its estimated pitch as a measured row height.
            int targetTopOffset = computeLyricsRecyclerTopOffset(recycler, preferredRow);
            map.updateTopOffset(preferredRow, targetTopOffset);
        }
        int chosenRow = preferredRefRow >= 0 ? preferredRefRow : fallbackRefRow;
        int chosenOffset = preferredRefRow >= 0 ? preferredRefOffset : fallbackRefOffset;
        if (chosenRow >= 0) {
            result[0] = map.observedScrollY(chosenRow, chosenOffset);
            result[1] = 1f;
        }
        return result;
    }

    private static int readChildTopMarginPx(View child) {
        if (child == null) {
            return 0;
        }
        ViewGroup.LayoutParams lp = child.getLayoutParams();
        return lp instanceof ViewGroup.MarginLayoutParams
                ? Math.max(0, ((ViewGroup.MarginLayoutParams) lp).topMargin)
                : 0;
    }

    private static int readChildBottomMarginPx(View child) {
        if (child == null) {
            return 0;
        }
        ViewGroup.LayoutParams lp = child.getLayoutParams();
        return lp instanceof ViewGroup.MarginLayoutParams
                ? Math.max(0, ((ViewGroup.MarginLayoutParams) lp).bottomMargin)
                : 0;
    }

    private static void cancelLyricsRecyclerChildScaleAnimators(View recycler) {
        if (!(recycler instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) recycler;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null) {
                continue;
            }
            TextView tv = findFirstTextView(child, new int[]{0});
            if (tv != null) {
                tv.animate().cancel();
            }
        }
    }

    private void animateLyricsRecyclerScrubScale(
            View recycler,
            int activeAdapterRow,
            boolean animate) {
        if (!(recycler instanceof ViewGroup) || runtimeLyricUiConfig == null) {
            return;
        }
        if (moduleOwnsOfficialRowScale()) {
            cancelLyricsRecyclerChildScaleAnimators(recycler);
            invalidateLyricsRecyclerDescendants(recycler);
            return;
        }
        float inactiveScale = LockscreenIntegrationPolicy.officialInactiveRowScale(
                runtimeLyricUiConfig.scaleEnabled,
                runtimeLyricUiConfig.inactiveScalePercent);
        int motionMode = runtimeLyricUiConfig.motionMode;
        long duration = LyricMotionPolicy.focusMillis(motionMode);
        boolean appleMotion = LyricMotionPolicy.appleMotion(motionMode);
        boolean runAnim = animate && duration > 0L && useLyricMotion();
        ViewGroup group = (ViewGroup) recycler;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null) {
                continue;
            }
            TextView tv = findFirstTextView(child, new int[]{0});
            if (tv == null) {
                continue;
            }
            int pos = readRecyclerChildPosition(recycler, child);
            float targetScale = (activeAdapterRow >= 0 && pos == activeAdapterRow)
                    ? 1.0f
                    : inactiveScale;
            tv.animate().cancel();
            applyOfficialLyricScalePivot(tv);
            if (Math.abs(tv.getScaleX() - targetScale) <= 0.001f
                    && Math.abs(tv.getScaleY() - targetScale) <= 0.001f) {
                continue;
            }
            if (runAnim) {
                tv.animate()
                        .scaleX(targetScale)
                        .scaleY(targetScale)
                        .setDuration(duration)
                        .setInterpolator(input -> appleMotion
                                ? AppleLyricMotionPolicy.focusInterpolation(input)
                                : ZhiToolLyricMotion.easeOutCubic(input))
                        .start();
            } else {
                tv.setScaleX(targetScale);
                tv.setScaleY(targetScale);
            }
        }
    }

    private static int resolveScrubTargetAdapterIndex(WordLyricModel model, long positionMillis) {
        if (model == null || model.lines.isEmpty()) {
            return -1;
        }
        WordLine activeDots = LyricWaitingDotsPolicy.activeWaitingDotsLine(model, positionMillis);
        if (activeDots != null) {
            int dotsAdapter = model.adapterIndexOfLine(activeDots);
            if (dotsAdapter >= 0) {
                return dotsAdapter;
            }
        }
        int focusIndex = model.focusIndexAt(positionMillis);
        if (focusIndex >= 0) {
            int focusAdapter = model.adapterIndexOfLine(model.lineAt(focusIndex));
            if (focusAdapter >= 0) {
                return focusAdapter;
            }
        }
        WordLine beforeFirst = firstLineBeforeDisplayStart(model, positionMillis);
        if (beforeFirst != null) {
            int firstAdapter = model.adapterIndexOfLine(beforeFirst);
            if (firstAdapter >= 0) {
                return firstAdapter;
            }
        }
        int adapterIdx = model.adapterIndexAt(positionMillis);
        int lastReal = OfficialLyricOverlapModelAdapter.lastRealOfficialAdapterIndex(model);
        if (lastReal >= 0 && adapterIdx > lastReal) {
            return lastReal;
        }
        return adapterIdx;
    }

    private void refreshTrackDurationFromBoundControllerIfMissing() {
        if (currentTrackDurationMs > 0L) {
            return;
        }
        PlaybackControllerBinding binding;
        synchronized (systemUiPlaybackControllerLock) {
            binding = systemUiPlaybackControllerBinding;
        }
        if (binding != null && binding.controller != null) {
            try {
                rememberTrackDurationFromMetadata(binding.controller.getMetadata());
            } catch (Throwable ignored) {
                // Best-effort metadata read.
            }
        }
    }

    private long resolveScrubTrackDurationMs(Object listener, int max, WordLyricModel model) {
        refreshTrackDurationFromBoundControllerIfMissing();
        long sectionDurationMs = currentTrackDurationMs > 0L
                ? -1L
                : readSectionDurationMillisFromSeekBarListener(listener, max);
        long modelDurationMs = currentTrackDurationMs > 0L || sectionDurationMs > 0L
                ? -1L
                : estimateModelDurationMillis(model);
        return LyricScrubSyncPolicy.resolveDurationMillis(
                currentTrackDurationMs,
                sectionDurationMs,
                modelDurationMs);
    }

    private static long readSectionDurationMillisFromSeekBarListener(Object listener, int max) {
        if (listener == null || max <= 0) {
            return -1L;
        }
        try {
            // ColorOS 17 listener (r1/m1) holds synthetic outer MediaPlayerSection (x1/s1),
            // which exposes a unique long(int) helper converting progress -> seconds.
            for (Field field : listener.getClass().getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                Object section = readField(listener, field);
                if (section == null) {
                    continue;
                }
                Method converter = null;
                int matches = 0;
                for (Method m : section.getClass().getDeclaredMethods()) {
                    if (m.isBridge() || java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
                        continue;
                    }
                    Class<?>[] params = m.getParameterTypes();
                    if (m.getReturnType() == long.class && params.length == 1 && params[0] == int.class) {
                        converter = m;
                        matches++;
                    }
                }
                if (matches == 1 && converter != null) {
                    converter.setAccessible(true);
                    Object value = converter.invoke(section, max);
                    if (value instanceof Number) {
                        long seconds = ((Number) value).longValue();
                        if (seconds > 0L && seconds < 86_400L) {
                            return seconds * 1_000L;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // Optional fallback when MediaMetadata duration has not been observed yet.
        }
        return -1L;
    }

    private static long estimateModelDurationMillis(WordLyricModel model) {
        if (model == null || model.lines.isEmpty()) {
            return -1L;
        }
        long maxEnd = -1L;
        for (int i = model.lines.size() - 1; i >= 0; i--) {
            WordLine line = model.lines.get(i);
            if (line == null) {
                continue;
            }
            long candidate = Math.max(line.endTimeMillis, line.timeMillis);
            if (candidate > maxEnd) {
                maxEnd = candidate;
            }
        }
        return maxEnd > 0L ? maxEnd : -1L;
    }

    private static int readSeekBarMax(View seekBar) {
        if (seekBar instanceof ProgressBar) {
            return ((ProgressBar) seekBar).getMax();
        }
        Object max = invokeNoArgByName(seekBar, "getMax");
        return max instanceof Number ? ((Number) max).intValue() : 1000;
    }

    private static int readSeekBarProgress(View seekBar) {
        if (seekBar instanceof ProgressBar) {
            return ((ProgressBar) seekBar).getProgress();
        }
        Object progress = invokeNoArgByName(seekBar, "getProgress");
        return progress instanceof Number ? ((Number) progress).intValue() : -1;
    }

    private static Class<?> optionalClass(ClassLoader loader, String name) {
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException ignored) {
            return null;
        }
    }

    private void rememberPluginHookHandle(
            ClassLoader pluginLoader,
            XposedInterface.HookHandle handle) {
        if (pluginLoader == null || handle == null) {
            return;
        }
        boolean current;
        synchronized (pluginHookGenerationLock) {
            current = activePluginClassLoader.get() == pluginLoader;
            if (current) {
                activePluginHookHandles.add(handle);
            }
        }
        if (!current) {
            try {
                handle.unhook();
            } catch (Throwable ignored) {
                // A newer loader already owns the plugin hooks.
            }
        }
    }

    private void tryInstallKuWoPluginMediaModelHook(ClassLoader pluginLoader) {
        if (oplusPluginMediaModelHookInstalled || pluginLoader == null) {
            return;
        }
        try {
            OplusPluginDexKitAdapter.Targets targets;
            try {
                OplusPluginDexKitAdapter.Resolution resolution =
                        OplusPluginDexKitAdapter.resolveAll(pluginLoader, LYRICS_RECYCLER_VIEW_CLASS);
                // Captured before the media-model check so a model miss cannot drop it.
                resolvedLyricPositionController = resolution.lyricPositionController;
                if (resolution.lyricPositionController == null) {
                    infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_FAILED,
                            "Lyric position controller unresolved; timed lyric guard only: "
                                    + resolution.lyricPositionControllerFailure);
                }
                targets = resolution.requireTargets();
            } catch (Throwable dexKitFailure) {
                warn(
                        LyricLogFormatter.Area.SYSTEM_UI,
                        "lyric-policy",
                        "OPlus plugin DexKit resolution failed, using m6 fallback: "
                                + dexKitFailure);
                targets = OplusPluginDexKitAdapter.legacy(pluginLoader);
            }
            Class<?> modelClass = targets.mediaModelClass;
            oplusPluginKuWoTargets = targets;
            Constructor<?>[] constructors = modelClass.getDeclaredConstructors();
            int hooked = 0;
            for (Constructor<?> constructor : constructors) {
                constructor.setAccessible(true);
                XposedInterface.HookHandle handle = hook(constructor)
                        .setId(HOOK_ID_PLUGIN_CLASS_LOADER_CONSTRUCTOR
                                + "-kuwo-model-" + hooked + "-"
                                + constructor.getParameterTypes().length)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(ZhiBridgeRuntime.guard(this::onKuWoPluginMediaModelBuilt, "onKuWoPluginMediaModelBuilt"));
                rememberPluginHookHandle(pluginLoader, handle);
                hooked++;
            }
            if (hooked > 0) {
                oplusPluginMediaModelHookInstalled = true;
                infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED, "Hooked OPlus KuWo plugin media model, constructors=" + hooked
                        + ", resolver=" + (targets.resolvedByDexKit ? "dexkit" : "legacy"));
            }
        } catch (Throwable t) {
            warn(
                    LyricLogFormatter.Area.SYSTEM_UI,
                    "lyric-policy",
                    "Skipped KuWo plugin media model hook: " + t);
        }
    }

    private void tryInstallLyricPositionControllerHook(ClassLoader pluginLoader) {
        Method controller = resolvedLyricPositionController;
        if (lyricPositionControllerHooked || controller == null || pluginLoader == null) {
            return;
        }
        try {
            XposedInterface.HookHandle handle = hook(controller)
                    .setId(HOOK_ID_LYRICS_RECYCLER + "-controller-position")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(ZhiBridgeRuntime.guard(this::onLyricControllerPositionUpdate, "onLyricControllerPositionUpdate"));
            rememberPluginHookHandle(pluginLoader, handle);
            lyricPositionControllerHooked = true;
            infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED,
                    "Hooked lyric position controller, method="
                            + controller.getDeclaringClass().getName() + "#" + controller.getName());
        } catch (Throwable t) {
            error("Failed to hook lyric position controller", t);
        }
    }

    /**
     * Aligns the position the vendor controller forwards to the timed lyric method and uses for
     * its next row-change timer. Only the position argument changes; see
     * {@link NativeLyricClockPolicy}.
     */
    private Object onLyricControllerPositionUpdate(XposedInterface.Chain chain) throws Throwable {
        Object positionArg = chain.getArg(0);
        if (!(positionArg instanceof Long)) {
            return chain.proceed();
        }
        long vendorPosition = (Long) positionArg;
        if ((isLyricScrubOrCommitActive() || isPostSeekGuardActive())
                && currentWordLyricModel != null) {
            long scrubbed = estimatePlaybackPositionMillis();
            if (scrubbed >= 0L && scrubbed != vendorPosition) {
                Object[] args = chain.getArgs().toArray(new Object[0]);
                args[0] = scrubbed;
                return chain.proceed(args);
            }
            return chain.proceed();
        }
        if (!isModuleLyricClockUsable()) {
            return chain.proceed();
        }
        long aligned = NativeLyricClockPolicy.controllerPosition(
                vendorPosition,
                estimatePlaybackPositionMillis(),
                LyricTimingTuningConstants.LyricGeneral.PLAYBACK_SMALL_CORRECTION_MS);
        if (aligned == vendorPosition) {
            return chain.proceed();
        }
        Object[] args = chain.getArgs().toArray(new Object[0]);
        args[0] = aligned;
        logNativeLyricClockAlignment("controller", vendorPosition, aligned);
        return chain.proceed(args);
    }

    /**
     * The module clock may drive the vendor list only while it runs from a real PlaybackState
     * anchor and the module owns the rendered model; otherwise vendor timing is untouched.
     */
    private boolean isModuleLyricClockUsable() {
        return lastPlaybackIsPlaying
                && lastComputedPositionMs >= 0L
                && lastComputedPositionElapsedMs >= 0L
                && currentWordLyricModel != null
                && !hasSentenceWindow();
    }

    /**
     * Returns replacement arguments for the vendor timed-lyric call, or null to keep them. Only
     * the monotonic guard applies here; see {@link NativeLyricClockPolicy#timedLyricPosition}.
     */
    private Object[] guardTimedLyricArgs(XposedInterface.Chain chain, View recyclerView) {
        Object positionArg = chain.getArg(1);
        WordLyricModel model = currentWordLyricModel;
        if ((isLyricScrubOrCommitActive() || isPostSeekGuardActive())
                && model != null
                && positionArg instanceof Number) {
            timedLyricGuardPosition = -1L;
            long scrubbed = estimatePlaybackPositionMillis();
            if (scrubbed >= 0L && scrubbed != ((Number) positionArg).longValue()) {
                Object[] args = chain.getArgs().toArray(new Object[0]);
                args[1] = scrubbed;
                return args;
            }
            return null;
        }
        if (!(positionArg instanceof Number) || recyclerView == null || !isModuleLyricClockUsable()) {
            timedLyricGuardPosition = -1L;
            return null;
        }
        long now = SystemClock.elapsedRealtime();
        long vendorPosition = ((Number) positionArg).longValue();
        long held = timedLyricGuardRecycler.get() == recyclerView && timedLyricGuardModel.get() == model
                ? NativeLyricClockPolicy.heldPosition(
                timedLyricGuardPosition, timedLyricGuardElapsedMs, now, lastPlaybackSpeed)
                : -1L;
        long guarded = NativeLyricClockPolicy.timedLyricPosition(
                vendorPosition,
                held,
                LyricTimingTuningConstants.LyricGeneral.PLAYBACK_SMALL_CORRECTION_MS);
        timedLyricGuardRecycler = new WeakReference<>(recyclerView);
        timedLyricGuardModel = new WeakReference<>(model);
        timedLyricGuardPosition = guarded;
        timedLyricGuardElapsedMs = now;
        if (guarded == vendorPosition) {
            return null;
        }
        Object[] args = chain.getArgs().toArray(new Object[0]);
        args[1] = guarded;
        logNativeLyricClockAlignment("guard", vendorPosition, guarded);
        return args;
    }

    private void logNativeLyricClockAlignment(String source, long vendorPosition, long aligned) {
        StructuredBridgeLog.debug(
                BridgeDebugArea.RENDERER,
                BridgeEvents.NATIVE_CLOCK_ALIGNED,
                () -> "Aligned vendor lyric clock, source=" + source
                        + ", vendor=" + vendorPosition
                        + ", aligned=" + aligned
                        + ", deltaMs=" + (aligned - vendorPosition)
                        + ", controllerHooked=" + lyricPositionControllerHooked);
    }

    private Object onKuWoPluginMediaModelBuilt(XposedInterface.Chain chain) throws Throwable {
        Object model = chain.proceed();
        if (model == null) {
            model = chain.getThisObject();
        }
        if (model == null
                || !KuWoPluginMediaModelReader.containsPlayerPackage(model)
                || !ZhiBridgeRuntime.enabledFor("cn.kuwo.player")) {
            return model;
        }
        try {
            OplusPluginDexKitAdapter.Targets targets = oplusPluginKuWoTargets;
            String title = readKuWoMediaModelText(
                    model,
                    "h",
                    "f6173h",
                    "songName=",
                    ", artist=");
            String artist = readKuWoMediaModelText(
                    model,
                    "i",
                    "f6174i",
                    "artist=",
                    ", iconBeforeArtist=");
            String trackKey = buildTrackKey(title, artist);
            Field lyricField = targets == null
                    ? findFieldOfType(model.getClass(), "s")
                    : targets.lyricModelField;
            Object lyricModel = lyricField == null ? null : readField(model, lyricField);
            int lineCount = countLyricModelLines(lyricModel);
            boolean albumArtRepaired = false;
            KuWoSameTrackLyricRetention retention = kuWoRuntime.retention();
            synchronized (retention.lock()) {
                KuWoSameTrackLyricRetention.Result result = retention.decide(
                        trackKey,
                        title,
                        artist,
                        lyricModel,
                        lineCount);
                if (result.repairAlbumArt) {
                    albumArtRepaired = repairKuWoPluginAlbumArt(
                            model,
                            result.repairTitle,
                            result.repairArtist);
                }
                if (result.lyricToRestore != null) {
                    if (lyricField != null) {
                        lyricField.setAccessible(true);
                        lyricField.set(model, result.lyricToRestore);
                    }
                    setKuWoPluginLyricSupported(model, targets);
                    lineCount = countLyricModelLines(result.lyricToRestore);
                }
                // Commit even when repairAlbumArt returned false. Repair swallows
                // failures; skipping commit here would drop same-track memory.
                retention.commit(result, trackKey, title, artist, lyricModel);
                long now = SystemClock.elapsedRealtime();
                if (result.action == KuWoSameTrackLyricRetention.Action.RETAIN_CAR_LYRIC_MUTATION
                        && kuWoRuntime.takeMediaModelLog(now)) {
                    info(BridgeDebugArea.MEDIA, BridgeEvents.SESSION_REDUCED, "Ignored KuWo car-lyric metadata mutation while retaining"
                            + " same-track plugin model, lines=" + lineCount);
                } else if (result.action
                        == KuWoSameTrackLyricRetention.Action.CLEAR_FOR_TRACK_CHANGE
                        && kuWoRuntime.takeMediaModelLog(now)) {
                    info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Cleared KuWo plugin lyric retention for real track change: "
                            + trackKey);
                } else if (result.action
                        == KuWoSameTrackLyricRetention.Action.RESTORE_EMPTY_MODEL
                        && kuWoRuntime.takeMediaModelLog(now)) {
                    info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Retained same-track KuWo plugin lyric model, lines=" + lineCount);
                }
            }
            if (albumArtRepaired) {
                long now = SystemClock.elapsedRealtime();
                if (kuWoRuntime.takeMediaModelLog(now)) {
                    info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Repaired KuWo plugin album art from same-track snapshot, "
                            + "lines=" + lineCount);
                }
            }
        } catch (Throwable t) {
            warn(
                    LyricLogFormatter.Area.SYSTEM_UI,
                    "lyric-policy",
                    "KuWo plugin media model retention failed: " + t);
        }
        return model;
    }

    private boolean repairKuWoPluginAlbumArt(
            Object model,
            String title,
            String artist) {
        OplusPluginDexKitAdapter.Targets targets = oplusPluginKuWoTargets;
        if (targets == null) {
            logKuWoPluginAlbumArtSkip(title, artist, "missing-plugin-targets");
            return false;
        }
        Field albumArtField = targets.albumArtField;
        Object albumArt = readField(model, albumArtField);
        if (albumArt == null) {
            logKuWoPluginAlbumArtSkip(title, artist, "no-album-art");
            return false;
        }
        try {
            Object staticIcon = targets.readStaticIcon(albumArt);
            if (staticIcon == null) {
                return false;
            }
            Object lottie = targets.readLottieIcon(albumArt);
            Field drawableField = targets.staticDrawableField;
            Field bitmapField = targets.staticBitmapField;
            Field cardModelField = targets.cardIconModelField;
            Object cardModel = readField(staticIcon, cardModelField);
            Bitmap cardBitmap = cardModel == null
                    ? null
                    : (Bitmap) targets.iconModelBitmapGetter.invoke(cardModel);
            Object staticBitmapValue = readField(staticIcon, bitmapField);
            Bitmap staticBitmap = staticBitmapValue instanceof Bitmap
                    ? (Bitmap) staticBitmapValue
                    : null;
            Object staticDrawableValue = readField(staticIcon, drawableField);
            Drawable staticDrawable = staticDrawableValue instanceof Drawable
                    ? (Drawable) staticDrawableValue
                    : null;
            boolean cardInvalid = !KuWoCoverPolicy.isPlausibleCoverBitmap(cardBitmap);
            boolean staticBitmapInvalid = !KuWoCoverPolicy.isPlausibleCoverBitmap(staticBitmap);
            boolean drawableInvalid = staticDrawable != null
                    && !KuWoCoverPolicy.isPlausibleCoverSize(
                            staticDrawable.getIntrinsicWidth(),
                            staticDrawable.getIntrinsicHeight());
            if (!cardInvalid && !staticBitmapInvalid && !drawableInvalid) {
                return false;
            }
            Icon snapshot = peekKuWoArtworkSnapshot(buildTrackKey(title, artist));
            if (snapshot == null) {
                logKuWoPluginAlbumArtSkip(title, artist, "no-snapshot");
                return false;
            }
            Bitmap bitmap = extractIconBitmap(snapshot);
            if (!KuWoCoverPolicy.isPlausibleCoverBitmap(bitmap)) {
                logKuWoPluginAlbumArtSkip(title, artist, "bad-snapshot");
                return false;
            }
            Drawable repairedDrawable = snapshot.loadDrawable(currentApplicationContext());
            Integer primaryColor = cardModel == null
                    ? null
                    : (Integer) targets.iconModelColorGetter.invoke(cardModel);
            Object repairedCardModel = targets.normalIconConstructor.newInstance(
                    bitmap,
                    primaryColor);
            Object repairedMiniModel = targets.normalIconConstructor.newInstance(
                    bitmap,
                    primaryColor);
            Object repairedStaticIcon = targets.createStaticIcon(
                    snapshot,
                    repairedDrawable,
                    bitmap,
                    repairedMiniModel,
                    repairedCardModel,
                    staticIcon);
            Object repairedAlbumArt = targets.multiIconConstructor.newInstance(
                    repairedStaticIcon,
                    lottie);
            albumArtField.setAccessible(true);
            albumArtField.set(model, repairedAlbumArt);
            return true;
        } catch (Throwable t) {
            warn(
                    LyricLogFormatter.Area.SYSTEM_UI,
                    "lyric-policy",
                    "Failed to repair KuWo plugin album art: " + t);
            return false;
        }
    }

    private static void setKuWoPluginLyricSupported(
            Object model,
            OplusPluginDexKitAdapter.Targets targets) throws IllegalAccessException {
        Field supportedField = targets == null
                ? findBooleanSuffixField(model.getClass(), "u")
                : targets.lyricSupportedField;
        if (supportedField != null) {
            supportedField.setAccessible(true);
            supportedField.setBoolean(model, true);
        }
    }

    private static String readKuWoMediaModelText(
            Object model,
            String primaryField,
            String fallbackField,
            String label,
            String nextLabel) {
        String labeled = KuWoPluginMediaModelReader.readLabeledText(
                String.valueOf(model),
                label,
                nextLabel);
        if (labeled != null) {
            return labeled;
        }
        return readStringFieldByName(model, primaryField, fallbackField);
    }

    private void logKuWoPluginAlbumArtSkip(String title, String artist, String reason) {
        if (!kuWoRuntime.takeMediaModelLog(SystemClock.elapsedRealtime())) {
            return;
        }
        info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Skipped KuWo plugin album art repair; reason=" + reason
                + ", track=" + buildTrackKey(title, artist));
    }

    private static String readStringFieldByName(
            Object target,
            String primaryName,
            String fallbackName) {
        Object value = readNamedFieldValue(target, primaryName);
        if (!(value instanceof String)) {
            value = readNamedFieldValue(target, fallbackName);
        }
        return value instanceof String ? (String) value : "";
    }

    private static Object readNamedFieldValue(Object target, String fieldName) {
        if (target == null || TextUtils.isEmpty(fieldName)) {
            return null;
        }
        try {
            Field field = target.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            return field.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object readField(Object target, Field field) {
        if (target == null || field == null) {
            return null;
        }
        try {
            field.setAccessible(true);
            return field.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Field findFieldOfType(Class<?> type, String simpleName) {
        Class<?> current = type;
        while (current != null) {
            for (Field field : current.getDeclaredFields()) {
                if (field.getType().getSimpleName().equals(simpleName)) {
                    field.setAccessible(true);
                    return field;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private static Field findBooleanSuffixField(Class<?> type, String suffix) {
        Class<?> current = type;
        while (current != null) {
            for (Field field : current.getDeclaredFields()) {
                if (field.getType() == boolean.class && field.getName().endsWith(suffix)) {
                    field.setAccessible(true);
                    return field;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private static int countLyricModelLines(Object lyricModel) {
        if (lyricModel == null) {
            return 0;
        }
        Class<?> current = lyricModel.getClass();
        while (current != null) {
            for (Field field : current.getDeclaredFields()) {
                if (field.getType() != List.class) {
                    continue;
                }
                Object value = readField(lyricModel, field);
                if (value instanceof List) {
                    return ((List<?>) value).size();
                }
            }
            current = current.getSuperclass();
        }
        return 0;
    }

    private synchronized void tryInstallLyricsRecyclerViewHook(Class<?> lyricsRecyclerViewClass) {
        if (lyricsRecyclerHookInstallAttempted || lyricsRecyclerViewClass == null) {
            return;
        }
        // A missing optional obfuscated guard method must not cause repeated hook installation.
        // Re-entering here used to duplicate every setCurrentLyric interceptor on each attach or
        // plugin ClassLoader construction when that method was absent on a firmware variant.
        ClassLoader pluginLoader = lyricsRecyclerViewClass.getClassLoader();
        activatePluginHookGeneration(pluginLoader);
        lyricsRecyclerHookInstallAttempted = true;
        try {
            installOfficialLyricHolderMotionHook(lyricsRecyclerViewClass, pluginLoader);
            installNativeLyricsAnchorHooks(lyricsRecyclerViewClass, pluginLoader);
            int currentLyricHooks = 0;
            int scalePivotHooks = 0;
            Class<?> current = lyricsRecyclerViewClass;
            while (current != null) {
                for (Method method : current.getDeclaredMethods()) {
                    if (isLyricsRecyclerModelUpdateMethod(method)) {
                        method.setAccessible(true);
                        lyricsRecyclerModelUpdateMethod = method;
                        lyricsRecyclerModelClass = method.getParameterTypes()[0];
                        XposedInterface.HookHandle handle = hook(method)
                                .setId(HOOK_ID_LYRICS_RECYCLER + "-model")
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept(ZhiBridgeRuntime.guard(this::onLyricsRecyclerModelUpdate,
                                        "onLyricsRecyclerModelUpdate"));
                        rememberPluginHookHandle(pluginLoader, handle);
                        currentLyricHooks++;
                    } else if (isLyricsRecyclerCurrentLyricMethod(method)) {
                        method.setAccessible(true);
                        XposedInterface.HookHandle handle = hook(method)
                                .setId(HOOK_ID_LYRICS_RECYCLER
                                        + "-current-"
                                        + currentLyricHooks
                                        + "-"
                                        + method.getParameterTypes().length)
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept(ZhiBridgeRuntime.guard(this::onLyricsRecyclerSetCurrentLyric, "onLyricsRecyclerSetCurrentLyric"));
                        rememberPluginHookHandle(pluginLoader, handle);
                        currentLyricHooks++;
                    } else if (isLyricsRecyclerScalePivotMethod(method)) {
                        method.setAccessible(true);
                        XposedInterface.HookHandle handle = hook(method)
                                .setId(HOOK_ID_LYRICS_RECYCLER
                                        + "-pivot-"
                                        + scalePivotHooks)
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept(ZhiBridgeRuntime.guard(this::onLyricsRecyclerPrepareScalePivot, "onLyricsRecyclerPrepareScalePivot"));
                        rememberPluginHookHandle(pluginLoader, handle);
                        scalePivotHooks++;
                    } else if (isLyricsRecyclerApplyHolderStateMethod(method)) {
                        method.setAccessible(true);
                        XposedInterface.HookHandle handle = hook(method)
                                .setId(HOOK_ID_LYRICS_RECYCLER + "-holder-state")
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept(ZhiBridgeRuntime.guard(this::onLyricsRecyclerApplyHolderState, "onLyricsRecyclerApplyHolderState"));
                        rememberPluginHookHandle(pluginLoader, handle);
                    }
                }
                current = current.getSuperclass();
            }
            if (currentLyricHooks > 0 || scalePivotHooks > 0) {
                infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED, "Hooked LyricsRecyclerView runtime methods, currentMethods="
                        + currentLyricHooks
                        + ", pivotMethods=" + scalePivotHooks);
            }
            if (currentLyricHooks == 0) {
                lyricsRecyclerSetCurrentUnavailable = true;
                info(BridgeDebugArea.AOD, BridgeEvents.SURFACE_STATE_CHANGED, "No LyricsRecyclerView current lyric hook target found on "
                        + lyricsRecyclerViewClass.getName());
            }
        } catch (Throwable t) {
            error("Failed to hook LyricsRecyclerView current lyric updates", t);
        }
    }

    private boolean useLyricMotion() {
        return LyricMotionPolicy.animate(runtimeLyricUiConfig.motionMode,
                isAodLowFrameRateLyricMode(), android.animation.ValueAnimator.areAnimatorsEnabled());
    }

    private void installNativeLyricsAnchorHooks(Class<?> recyclerClass, ClassLoader loader) {
        try {
            Method immediate = NativeLyricsAnchorPolicy.immediatePositionMethod(recyclerClass);
            if (immediate != null) {
                XposedInterface.HookHandle handle = hook(immediate)
                        .setId(HOOK_ID_LYRICS_RECYCLER + "-anchor-immediate")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(ZhiBridgeRuntime.guard(chain -> {
                            Object owner = chain.getThisObject();
                            if (owner instanceof View) {
                                View recycler = (View) owner;
                                int targetPos = chain.getArg(0) instanceof Integer
                                        ? (Integer) chain.getArg(0)
                                        : -1;
                                clearWaitingDotsSmoothOwned(recycler);
                                if (currentWordLyricModel != null) {
                                    prepareCurrentSecondaryLyricLayout(
                                            currentWordLyricModel,
                                            false,
                                            targetPos);
                                    if (!recycler.isInLayout()) {
                                        ensureLyricsRecyclerPositionPadding(recycler);
                                        if (applyVisibleLyricBlockHeights(recycler)) {
                                            recycler.requestLayout();
                                        }
                                    }
                                }
                                syncNativeLyricsAnchor(recycler, targetPos);
                                OfficialLyricViewportSupport.resetAppleLyricCascadePreserveEntry(recycler);
                            }
                            Object result = chain.proceed();
                            if (owner instanceof View) {
                                OfficialLyricViewportSupport.sanitizeDirtyAttachedChildren(
                                        (View) owner);
                            }
                            if (owner instanceof View
                                    && (hasWaitingDotsInModel(currentWordLyricModel)
                                            || hasSecondaryVocalsInModel(currentWordLyricModel))) {
                                View recycler = (View) owner;
                                recycler.post(() -> reconcileWaitingDotsOnRecycler(recycler));
                            }
                            return result;
                        }, "onNativeLyricsAnchorImmediate"));
                rememberPluginHookHandle(loader, handle);
            }
        } catch (Throwable failure) {
            error("Could not install immediate lyric anchor hook", failure);
        }
        try {
            Method smooth = NativeLyricsAnchorPolicy.smoothFitMethod(recyclerClass);
            if (smooth != null) {
                XposedInterface.HookHandle handle = hook(smooth)
                        .setId(HOOK_ID_LYRICS_RECYCLER + "-anchor-smooth")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(ZhiBridgeRuntime.guard(chain -> {
                            Object scroller = chain.getThisObject();
                            Object owner = NativeLyricsAnchorPolicy.recyclerFromScroller(scroller);
                            Object target = invokeNoArgByName(scroller, "getTargetPosition");
                            View recycler = null;
                            int targetPos = -1;
                            if (owner instanceof View && target instanceof Number) {
                                recycler = (View) owner;
                                targetPos = ((Number) target).intValue();
                                prepareCurrentSecondaryLyricLayoutAndSchedulePump(
                                        currentWordLyricModel,
                                        shouldAnimateSecondaryLyricLayout(),
                                        targetPos);
                                syncNativeLyricsAnchorAndReturnTop(recycler, targetPos);
                            }
                            Object result = chain.proceed();
                            if (recycler != null && targetPos >= 0 && result instanceof Integer) {
                                int rawDt = (Integer) result;
                                int adjustedDt = adjustCalculateDtToFitForWaitingDots(
                                        recycler,
                                        targetPos,
                                        rawDt,
                                        currentWordLyricModel);
                                float directionDeltaPx = rawDt != 0 ? -rawDt : -adjustedDt;
                                maybeStartAppleLyricCascade(recycler, targetPos, directionDeltaPx);
                                return adjustedDt;
                            }
                            return result;
                        }, "onNativeLyricsAnchorSmooth"));
                rememberPluginHookHandle(loader, handle);
            }
        } catch (Throwable failure) {
            error("Could not install smooth lyric anchor hook", failure);
        }
    }

    private int adjustCalculateDtToFitForWaitingDots(
            View recycler,
            int targetPos,
            int rawDt,
            WordLyricModel model) {
        if (!(recycler instanceof ViewGroup) || model == null || targetPos < 0) {
            return rawDt;
        }
        int waitingDotsAdjustment = 0;
        ViewGroup group = (ViewGroup) recycler;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            int childPos = readRecyclerChildPosition(recycler, child);
            if (childPos < 0) {
                continue;
            }
            WordLine line = model.lineAtAdapterIndex(childPos);
            if (line == null || !line.isWaitingDots) {
                continue;
            }
            if (childPos < targetPos
                    && line.waitingDotsLayoutInitialized
                    && line.waitingDotsLayout.target() < 0.5f) {
                int bottomMargin = 0;
                ViewGroup.LayoutParams lp = child.getLayoutParams();
                if (lp instanceof ViewGroup.MarginLayoutParams) {
                    bottomMargin = Math.max(0, ((ViewGroup.MarginLayoutParams) lp).bottomMargin);
                }
                waitingDotsAdjustment += Math.max(0, child.getHeight()) + bottomMargin;
            } else if (childPos == targetPos
                    && !runtimeAppearanceSettings.applePosition
                    && line.waitingDotsLayoutInitialized
                    && line.waitingDotsLayout.target() > 0.5f) {
                TextView textView = findFirstTextView(child, new int[]{0});
                if (textView != null) {
                    int expandedHeight = officialLyricTextRenderer.estimateExpandedWaitingDotsHeight(textView);
                    int currentHeight = Math.max(0, child.getHeight());
                    if (expandedHeight > currentHeight) {
                        waitingDotsAdjustment -= Math.round((expandedHeight - currentHeight) * 0.5f);
                    }
                }
            }
        }
        if (waitingDotsAdjustment != 0) {
            recordWaitingDotsSmoothOwned(recycler, targetPos);
        }
        return rawDt + waitingDotsAdjustment;
    }

    private void syncNativeLyricsAnchor(View recycler, int targetIndex) {
        syncNativeLyricsAnchorAndReturnTop(recycler, targetIndex);
    }

    private int syncNativeLyricsAnchorAndReturnTop(View recycler, int targetIndex) {
        if (recycler == null
                || !LyricsRecyclerFieldAccessor.isColorOs17Layout(recycler.getClass())) return Integer.MIN_VALUE;

        WordLyricModel model = currentWordLyricModel;
        if (model == null) {
            NativeLyricsAnchorPolicy.restore(recycler);
            resetAppleLyricCascade(recycler);
            return Integer.MIN_VALUE;
        }
        if (targetIndex < 0 || model.lineAtAdapterIndex(targetIndex) == null
                || recycler.getHeight() <= 0) return Integer.MIN_VALUE;
        try {
            ensureLyricsRecyclerPositionPadding(recycler);
            int top = computeLyricsRecyclerTopOffset(recycler, targetIndex,
                    computeActiveLyricsRecyclerDesiredCenter(recycler, targetIndex));
            NativeLyricsAnchorPolicy.writeTopOffset(recycler, top);
            return top;
        } catch (Throwable failure) {
            error("Could not synchronize native lyric main anchor", failure);
            return Integer.MIN_VALUE;
        }
    }

    private void maybeArmLockscreenLyricEnterSpring(View recycler) {
        if (!ZhiBridgeRuntime.enabled()
                || recycler == null
                || runtimeLyricUiConfig == null
                || !runtimeLyricUiConfig.lyricEnterSpringEnabled
                || runtimeLyricUiConfig.motionMode == LyricUiConfig.MOTION_OFF
                || isAodLowFrameRateLyricMode()
                || officialLyricTextRenderer.wakeTransition.isArmed()
                || officialLyricTextRenderer.wakeTransition.isRunning()
                || isLyricScrubbingNow()
                || isLyricScrubOrCommitActive()) {
            return;
        }
        boolean armed = OfficialLyricViewportSupport.armSystemUiEntrySpring(
                recycler,
                lyricFrameScheduler.sampleTimeMillis(),
                this::runAppleCascadePreDraw);
        if (armed) {
            requestLyricAnimationFrame(recycler);
        }
    }

    private boolean maybeArmLockscreenTrackChangeEntrySpring(View recycler, WordLyricModel model) {
        if (!ZhiBridgeRuntime.enabled()
                || recycler == null
                || model == null
                || currentWordLyricModel != model
                || !recycler.isAttachedToWindow()
                || recycler.getVisibility() != View.VISIBLE
                || runtimeLyricUiConfig == null
                || !runtimeLyricUiConfig.lyricEnterSpringEnabled
                || runtimeLyricUiConfig.motionMode == LyricUiConfig.MOTION_OFF
                || isAodLowFrameRateLyricMode()
                || officialLyricTextRenderer.wakeTransition.isArmed()
                || officialLyricTextRenderer.wakeTransition.isRunning()
                || isLyricScrubbingNow()
                || isLyricScrubOrCommitActive()) {
            return false;
        }
        if (lastTrackChangeEntryArmedModels.get(recycler) == model) {
            return OfficialLyricViewportSupport.hasActiveOrArmedEntrySpring(recycler);
        }
        boolean armed = OfficialLyricViewportSupport.armSystemUiEntrySpring(
                recycler,
                lyricFrameScheduler.sampleTimeMillis(),
                -1,
                true,
                1_500L,
                () -> resolveLockscreenIntroDotsAdapterIndex(recycler, model),
                r -> currentWordLyricModel == model
                        && pendingBrightLyricGeometryModel != model
                        && hasBoundRecyclerChildForModel(r, model),
                this::runAppleCascadePreDraw);
        if (armed) {
            lastTrackChangeEntryArmedModels.put(recycler, model);
            requestLyricAnimationFrame(recycler);
        }
        return armed;
    }

    private int resolveLockscreenIntroDotsAdapterIndex(View recycler, WordLyricModel model) {
        if (model == null || currentWordLyricModel != model) {
            return -1;
        }
        WordLine introLine = resolveActiveLockscreenIntroDotsLine(
                model,
                recycler,
                resolvePlaybackPositionForLockscreenEntryDots(model),
                canAnimateLockscreenEntryDots());
        return introLine == null ? -1 : model.adapterIndexOfLine(introLine);
    }

    private void maybeStartAppleLyricCascade(View recycler, int targetPos, float directionDeltaPx) {
        int motionMode = runtimeLyricUiConfig == null
                ? LyricUiConfig.MOTION_APPLE
                : runtimeLyricUiConfig.motionMode;
        boolean started = OfficialLyricViewportSupport.startSystemUiAppleCascade(
                recycler,
                targetPos,
                directionDeltaPx,
                motionMode,
                isAodLowFrameRateLyricMode(),
                isLyricScrubbingNow(),
                lyricFrameScheduler.sampleTimeMillis(),
                this::runAppleCascadePreDraw);
        if (started) {
            invalidateLyricsRecyclerDescendants(recycler);
            requestLyricAnimationFrame(recycler);
        }
    }

    private boolean runAppleCascadePreDraw(View targetRecycler) {
        if (!ZhiBridgeRuntime.enabled() || !targetRecycler.isAttachedToWindow()) {
            resetAppleLyricCascade(targetRecycler);
            return true;
        }
        int mode = runtimeLyricUiConfig == null
                ? LyricUiConfig.MOTION_APPLE
                : runtimeLyricUiConfig.motionMode;
        boolean stillMoving = updateAppleLyricCascade(
                targetRecycler,
                (ViewGroup) targetRecycler,
                mode,
                isAodLowFrameRateLyricMode(),
                lyricFrameScheduler.sampleTimeMillis());
        if (stillMoving) {
            requestLyricAnimationFrame(targetRecycler);
        }
        return true;
    }

    private void refreshAppleLyricCascadeIfActive(View recycler) {
        if (!OfficialLyricViewportSupport.hasActiveAppleCascade(recycler)) {
            OfficialLyricViewportSupport.sanitizeDirtyAttachedChildren(recycler);
            return;
        }
        int motionMode = runtimeLyricUiConfig == null
                ? LyricUiConfig.MOTION_APPLE
                : runtimeLyricUiConfig.motionMode;
        updateAppleLyricCascade(
                recycler,
                (ViewGroup) recycler,
                motionMode,
                isAodLowFrameRateLyricMode(),
                lyricFrameScheduler.sampleTimeMillis());
    }

    private static void resetAppleLyricCascade(View recycler) {
        OfficialLyricViewportSupport.resetAppleLyricCascade(recycler);
    }

    private static void clearAppleLyricCascadeStates() {
        OfficialLyricViewportSupport.clearAppleLyricCascadeStates();
    }

    private static boolean updateAppleLyricCascade(
            View recycler,
            ViewGroup group,
            int motionMode,
            boolean lowFrameRate,
            long nowMillis) {
        LockscreenLyricsModule module = zhiInstance;
        boolean scrubbingNow = module != null && module.isLyricScrubbingNow();
        return OfficialLyricViewportSupport.updateAppleLyricCascade(
                recycler,
                group,
                motionMode,
                lowFrameRate,
                scrubbingNow,
                nowMillis);
    }

    private void installOfficialLyricHolderMotionHook(Class<?> recyclerClass, ClassLoader loader) {
        if (!LyricsRecyclerFieldAccessor.isColorOs17Layout(recyclerClass)) return;
        try {
            Field adapterField = recyclerClass.getDeclaredField("b");
            Class<?> adapterClass = adapterField.getType();
            for (Method method : adapterClass.getDeclaredMethods()) {
                Class<?>[] args = method.getParameterTypes();
                if (method.isBridge() || method.getReturnType() != void.class || args.length != 3
                        || args[1] != int.class || !List.class.isAssignableFrom(args[2])) continue;
                method.setAccessible(true);
                XposedInterface.HookHandle handle = hook(method)
                        .setId(HOOK_ID_LYRICS_RECYCLER + "-holder-motion")
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(ZhiBridgeRuntime.guard(chain -> {
                            Object result = chain.proceed();
                            try {
                                Object holder = chain.getArg(0);
                                Object posArg = chain.getArg(1);
                                boolean moduleOwnsScale = moduleOwnsOfficialRowScale();
                                if (moduleOwnsScale) {
                                    OfficialLyricMotionController.cancelHolderAnimator(holder);
                                } else {
                                    OfficialLyricMotionController.configureHolder(holder,
                                            runtimeLyricUiConfig.motionMode, useLyricMotion(),
                                            () -> runtimeLyricUiConfig.maxRefreshRateHz);
                                }
                                if (posArg instanceof Number) {
                                    int adapterPos = ((Number) posArg).intValue();
                                    applyHolderPositionMargins(
                                            chain.getThisObject(),
                                            holder,
                                            adapterPos);
                                    if (moduleOwnsScale) {
                                        applyAuthoritativeOfficialRowScaleForHolder(
                                                chain.getThisObject(), holder, adapterPos);
                                    }
                                }
                            } catch (ReflectiveOperationException failure) {
                                error("Could not configure lyric holder motion", failure);
                            }
                            return result;
                        }, "onLyricsRecyclerHolderMotion"));
                rememberPluginHookHandle(loader, handle);
            }
        } catch (ReflectiveOperationException failure) {
            error("Could not install lyric holder motion", failure);
        }
    }

    private Object onLyricsRecyclerPrepareScalePivot(XposedInterface.Chain chain) throws Throwable {
        Object result = chain.proceed();
        boolean staticMethod = java.lang.reflect.Modifier.isStatic(chain.getExecutable().getModifiers());
        Object textView = chain.getArg(staticMethod ? 1 : 0);
        if (textView instanceof TextView) {
            TextView tv = (TextView) textView;
            if (!staticMethod && LyricsRecyclerFieldAccessor.isColorOs17Layout(
                    chain.getExecutable().getDeclaringClass())) {
                // The native style method also replaces RenderEffect on cancellation paths.
                // Re-apply ZHIColor's cached effect immediately only if still bound to the same
                // adapter position; otherwise clear stale blur so recycled rows never flash sharp.
                boolean stillBound = OfficialLyricViewportSupport
                        .isViewVisualEffectBoundToCurrentPosition(tv);
                if (!stillBound
                        || !OfficialLyricViewportSupport.reapplyCachedViewVisualEffect(
                                tv, ZhiBridgeRuntime.enabled())) {
                    OfficialLyricViewportSupport.invalidateCachedViewVisualEffectMode(tv);
                    officialLyricTextRenderer.invalidateRowViewportEffectState(tv);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        tv.setRenderEffect(null);
                    }
                    tv.invalidate();
                }
            }
            applyOfficialLyricScalePivot(tv);
        }
        return result;
    }

    private static boolean isLyricsRecyclerModelUpdateMethod(Method method) {
        if (method == null || method.getReturnType() != void.class) {
            return false;
        }
        if (OfficialImmersiveLyricEntryPolicy.matches(method, method.getDeclaringClass())) {
            return true;
        }
        if (!LyricsRecyclerFieldAccessor.isColorOs17Layout(method.getDeclaringClass())) return false;
        Class<?>[] args = method.getParameterTypes();
        if (args.length != 2 || args[1] != boolean.class) return false;
        // The verified model contains its lyric list and current row index, with no clock scalar.
        boolean lines = false, index = false;
        for (Field field : args[0].getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
            lines |= List.class.isAssignableFrom(field.getType());
            index |= field.getType() == int.class;
        }
        return lines && index;
    }

    private Object onLyricsRecyclerModelUpdate(XposedInterface.Chain chain) throws Throwable {
        View recycler = (View) chain.getThisObject();
        rememberLyricsRecyclerView(recycler);

        configureOfficialLyricLineSpacing(recycler);
        configureOfficialLyricScaleOwnership(recycler);
        Object nativeModel = chain.getArg(0);
        WordLyricModel lyricModel = currentWordLyricModel;
        long position = estimatePlaybackPositionMillis();
        boolean moduleScrubDriven = Boolean.TRUE.equals(drivingLyricsRecyclerFromScrub.get());
        boolean scrubOrCommitActive = isLyricScrubOrCommitActive();
        boolean postSeekGuardActive = !scrubOrCommitActive && isPostSeekGuardActive();
        boolean scrubMotionActive = isLyricScrubMotionActive(recycler);
        if (!moduleScrubDriven && (scrubOrCommitActive || scrubMotionActive || postSeekGuardActive)) {
            try {
                Object adapter = invokeNoArgByName(recycler, "getAdapter");
                Object currentList = adapter == null
                        ? null
                        : invokeNoArgByName(adapter, "getCurrentList");
                boolean sameList = OfficialLyricOverlapModelAdapter.hasSameLines(
                        nativeModel, currentList);
                if (!sameList) {
                    // Track changed while scrubbing/settling/guarding: cancel scrub so the native
                    // song switch cross-fade proceeds unhindered.
                    cancelActiveScrubAndResetMotion();
                    scrubOrCommitActive = false;
                    postSeekGuardActive = false;
                    scrubMotionActive = false;
                } else if (scrubMotionActive) {
                    // Continuous scrub drag or release settle spring owns LyricsRecyclerView scroll.
                    return null;
                } else if (scrubOrCommitActive && lyricModel != null && position >= 0L) {
                    int scrubTarget = resolveScrubTargetAdapterIndex(lyricModel, position);
                    if (scrubTarget >= 0
                            && scrubTarget == readLyricsRecyclerCurrentIndex(recycler)
                            && findChildForAdapterPos(recycler, scrubTarget) != null) {
                        // Already anchored on target row while player loads/buffers; drop redundant
                        // native o() churn to avoid smooth-scroller micro-stutters.
                        return null;
                    }
                } else if (postSeekGuardActive && lyricModel != null && position >= 0L) {
                    int expectedTarget = resolveScrubTargetAdapterIndex(lyricModel, position);
                    int nativeTarget = NativeLyricsAnchorPolicy.modelTargetIndex(nativeModel);
                    boolean staleVendorBounce = expectedTarget >= 0
                            && nativeTarget >= 0
                            && (nativeTarget < expectedTarget
                                    || Math.abs(nativeTarget - expectedTarget) >= 2);
                    if (staleVendorBounce
                            && expectedTarget == readLyricsRecyclerCurrentIndex(recycler)
                            && findChildForAdapterPos(recycler, expectedTarget) != null) {
                        return null;
                    }
                }
            } catch (ReflectiveOperationException ignored) {
                // Fall through to safe target-row rewrite.
            }
        }
        Object focusedModel = nativeModel;
        Object preOverlapModel = nativeModel;
        boolean overlapFocusHeld = false;
        try {
            focusedModel = OfficialLyricOverlapModelAdapter.clampTrailingPlaceholderRow(
                    focusedModel, lyricModel);
            if (!scrubOrCommitActive && lyricModel != null && position >= 0L) {
                focusedModel = OfficialLyricOverlapModelAdapter.withFocusedWaitingDotsRow(
                        focusedModel, lyricModel, position);
            }
            preOverlapModel = focusedModel;
            if (!moduleScrubDriven && scrubOrCommitActive && lyricModel != null && position >= 0L) {
                int scrubTarget = resolveScrubTargetAdapterIndex(lyricModel, position);
                focusedModel = OfficialLyricOverlapModelAdapter.withTargetRow(
                        focusedModel, scrubTarget);
            } else if (!moduleScrubDriven && postSeekGuardActive && lyricModel != null && position >= 0L) {
                int expectedTarget = resolveScrubTargetAdapterIndex(lyricModel, position);
                int nativeTarget = NativeLyricsAnchorPolicy.modelTargetIndex(focusedModel);
                boolean staleVendorBounce = expectedTarget >= 0
                        && nativeTarget >= 0
                        && (nativeTarget < expectedTarget
                                || Math.abs(nativeTarget - expectedTarget) >= 2);
                if (staleVendorBounce) {
                    focusedModel = OfficialLyricOverlapModelAdapter.withTargetRow(
                            focusedModel, expectedTarget);
                } else {
                    Object overlapAdjusted = OfficialLyricOverlapModelAdapter.withFocusedOverlapRow(
                            focusedModel, lyricModel, position);
                    if (overlapAdjusted != focusedModel) {
                        overlapFocusHeld = true;
                        focusedModel = overlapAdjusted;
                    }
                }
            } else if (!scrubOrCommitActive) {
                Object overlapAdjusted = OfficialLyricOverlapModelAdapter.withFocusedOverlapRow(
                        focusedModel, lyricModel, position);
                if (overlapAdjusted != focusedModel) {
                    overlapFocusHeld = true;
                    focusedModel = overlapAdjusted;
                }
            }
        } catch (ReflectiveOperationException failure) {
            error("Could not align overlapping lyric focus", failure);
        }
        OfficialLyricMotionController.observeModelUpdate(recycler, focusedModel,
                Boolean.TRUE.equals(chain.getArg(1)), shouldModulePositionLyricsRecycler());
        int modelTarget = NativeLyricsAnchorPolicy.modelTargetIndex(focusedModel);
        if (lyricModel != null) {
            prepareCurrentSecondaryLyricLayoutAndSchedulePump(
                    lyricModel,
                    Boolean.TRUE.equals(chain.getArg(1)) && shouldAnimateSecondaryLyricLayout(),
                    modelTarget);
        }
        syncNativeLyricsAnchor(recycler, modelTarget);
        // Keep the new vendor generation, pending-model queue and animate flag untouched.
        Object result;
        if (focusedModel != nativeModel) {
            Object[] args = chain.getArgs().toArray(new Object[0]);
            args[0] = focusedModel;
            result = chain.proceed(args);
        } else {
            result = chain.proceed();
        }
        if (!scrubOrCommitActive
                && overlapFocusHeld
                && chain.getExecutable() instanceof Method) {
            int heldFocusAdapter = NativeLyricsAnchorPolicy.modelTargetIndex(focusedModel);
            int incomingAdapter = NativeLyricsAnchorPolicy.modelTargetIndex(preOverlapModel);
            rememberNativeOverlapHandoff(recycler, lyricModel, preOverlapModel,
                    (Method) chain.getExecutable(), Boolean.TRUE.equals(chain.getArg(1)),
                    position, heldFocusAdapter, incomingAdapter);
        } else if (scrubOrCommitActive || !shouldRetainPendingNativeOverlapHandoff(recycler, modelTarget)) {
            cancelPendingNativeOverlapHandoff(recycler);
        }
        if (hasWaitingDotsInModel(lyricModel) || hasSecondaryVocalsInModel(lyricModel)) {
            if (!recycler.isInLayout()) {
                ensureLyricsRecyclerPositionPadding(recycler);
                if (applyVisibleLyricBlockHeights(recycler)) {
                    recycler.requestLayout();
                }
            } else {
                secondaryLayoutPumpPending = true;
            }
        }
        invalidateLyricsRecyclerDescendants(recycler);
        requestSecondaryLyricLayoutRefresh();
        return result;
    }

    private final class PendingNativeOverlapHandoff implements Runnable {
        final WeakReference<View> recycler;
        final WordLyricModel model;
        final Object incomingModel;
        final Method update;
        final boolean animate;
        final int focusIndex;
        final int incomingIndex;
        final int focusAdapterIndex;

        PendingNativeOverlapHandoff(View recycler, WordLyricModel model, Object incomingModel,
                Method update, boolean animate, long position,
                int heldFocusAdapter, int incomingAdapter) {
            this.recycler = new WeakReference<>(recycler);
            this.model = model;
            this.incomingModel = incomingModel;
            this.update = update;
            this.animate = animate;
            int resolvedFocus = model.focusIndexAt(position);
            int resolvedIncoming = model.overlapIndexAt(position);
            if (resolvedIncoming < 0 && heldFocusAdapter >= 0 && incomingAdapter >= 0) {
                WordLine focusLine = model.lineAtOfficialDisplayIndex(heldFocusAdapter);
                WordLine incomingLine = model.lineAtOfficialDisplayIndex(incomingAdapter);
                int fIdx = model.indexOfLine(focusLine);
                int iIdx = model.indexOfLine(incomingLine);
                if (fIdx >= 0 && iIdx == fIdx + 1) {
                    resolvedFocus = fIdx;
                    resolvedIncoming = iIdx;
                }
            }
            focusIndex = resolvedFocus;
            incomingIndex = resolvedIncoming;
            focusAdapterIndex = heldFocusAdapter >= 0
                    ? heldFocusAdapter
                    : model.adapterIndexOfLine(model.lineAt(focusIndex));
        }

        @Override public void run() {
            refreshPendingNativeOverlapHandoff(this);
        }
    }

    private void rememberNativeOverlapHandoff(View recycler, WordLyricModel model,
            Object incomingModel, Method update, boolean animate, long position,
            int heldFocusAdapter, int incomingAdapter) {
        cancelPendingNativeOverlapHandoff(recycler);
        PendingNativeOverlapHandoff pending = new PendingNativeOverlapHandoff(
                recycler, model, incomingModel, update, animate, position,
                heldFocusAdapter, incomingAdapter);
        if (pending.focusIndex < 0 || pending.incomingIndex < 0) {
            return;
        }
        synchronized (nativeOverlapHandoffs) {
            nativeOverlapHandoffs.put(recycler, pending);
        }
        mainHandler.post(pending);
    }

    private boolean shouldRetainPendingNativeOverlapHandoff(View recycler, int modelTarget) {
        if (recycler == null || modelTarget < 0) {
            return false;
        }
        PendingNativeOverlapHandoff pending;
        synchronized (nativeOverlapHandoffs) {
            pending = nativeOverlapHandoffs.get(recycler);
        }
        return pending != null
                && pending.model == currentWordLyricModel
                && pending.focusAdapterIndex == modelTarget;
    }

    private void cancelPendingNativeOverlapHandoff(View recycler) {
        PendingNativeOverlapHandoff pending;
        synchronized (nativeOverlapHandoffs) {
            pending = nativeOverlapHandoffs.remove(recycler);
        }
        if (pending != null) mainHandler.removeCallbacks(pending);
    }

    private void refreshPendingNativeOverlapHandoffs() {
        ArrayList<PendingNativeOverlapHandoff> pending;
        synchronized (nativeOverlapHandoffs) {
            pending = new ArrayList<>(nativeOverlapHandoffs.values());
        }
        for (PendingNativeOverlapHandoff handoff : pending) handoff.run();
    }

    private void cancelAllPendingNativeOverlapHandoffs() {
        synchronized (nativeOverlapHandoffs) {
            for (PendingNativeOverlapHandoff handoff : nativeOverlapHandoffs.values()) {
                mainHandler.removeCallbacks(handoff);
            }
            nativeOverlapHandoffs.clear();
        }
    }

    private void refreshPendingNativeOverlapHandoff(PendingNativeOverlapHandoff pending) {
        View recycler = pending.recycler.get();
        synchronized (nativeOverlapHandoffs) {
            if (nativeOverlapHandoffs.get(recycler) != pending) return;
        }
        mainHandler.removeCallbacks(pending);
        if (recycler == null || !recycler.isAttachedToWindow() || currentWordLyricModel != pending.model) {
            cancelPendingNativeOverlapHandoff(recycler);
            return;
        }
        long position = estimatePlaybackPositionMillis();
        int action = LyricOverlapHandoffPolicy.action(
                pending.focusIndex, pending.incomingIndex,
                pending.model.focusIndexAt(position), pending.model.overlapIndexAt(position));
        if (action == LyricOverlapHandoffPolicy.CANCEL
                && OfficialLyricOverlapModelAdapter.shouldWaitForPreArrivalOverlap(
                        pending.model, pending.focusIndex, pending.incomingIndex, position)) {
            action = LyricOverlapHandoffPolicy.WAIT;
        }
        if (action == LyricOverlapHandoffPolicy.WAIT) {
            WordLine focusLine = pending.model.lineAt(pending.focusIndex);
            long delay = focusLine == null
                    ? -1L
                    : LyricOverlapHandoffPolicy.delayMillis(
                            position, focusLine.endTimeMillis,
                            isSecondaryPlaybackAdvancing(), lastPlaybackSpeed);
            if (delay >= 0L) mainHandler.postDelayed(pending, delay);
            return;
        }
        cancelPendingNativeOverlapHandoff(recycler);
        if (action != LyricOverlapHandoffPolicy.RELEASE
                || readLyricsRecyclerCurrentIndex(recycler)
                != pending.model.adapterIndexOfLine(pending.model.lineAt(pending.focusIndex))) return;
        try {
            Object adapter = invokeNoArgByName(recycler, "getAdapter");
            Object currentLines = invokeNoArgByName(adapter, "getCurrentList");
            if (!OfficialLyricOverlapModelAdapter.hasSameLines(pending.incomingModel, currentLines)) return;
            pending.update.invoke(recycler, pending.incomingModel, pending.animate);
            requestSecondaryLyricLayoutRefresh();
            invalidateLyricsRecyclerDescendants(recycler);
        } catch (ReflectiveOperationException failure) {
            error("Could not finish overlapping lyric focus handoff", failure);
        }
    }

    private static boolean isLyricsRecyclerApplyHolderStateMethod(Method method) {
        if (method == null
                || method.getReturnType() != void.class
                || java.lang.reflect.Modifier.isStatic(method.getModifiers())
                || !LyricsRecyclerFieldAccessor.isColorOs17Layout(method.getDeclaringClass())) {
            return false;
        }
        Class<?>[] params = method.getParameterTypes();
        if (params.length != 2 || params[1] != int.class) {
            return false;
        }
        Class<?> holderType = params[0];
        if (holderType.isPrimitive() || holderType == Object.class) {
            return false;
        }
        boolean hasTextField = false;
        boolean hasAnimatorField = false;
        for (Field field : holderType.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            hasTextField |= TextView.class.isAssignableFrom(field.getType());
            hasAnimatorField |= android.animation.AnimatorSet.class.isAssignableFrom(field.getType());
        }
        return hasTextField && hasAnimatorField;
    }

    private Object onLyricsRecyclerApplyHolderState(XposedInterface.Chain chain) throws Throwable {
        Object result = chain.proceed();
        if (!moduleOwnsOfficialRowScale()) {
            return result;
        }
        Object recyclerObj = chain.getThisObject();
        Object holder = chain.getArg(0);
        Object posObj = chain.getArg(1);
        if (recyclerObj instanceof View && holder != null && posObj instanceof Number) {
            applyAuthoritativeOfficialRowScaleForHolder(
                    recyclerObj, holder, ((Number) posObj).intValue());
        }
        return result;
    }

    private void applyAuthoritativeOfficialRowScaleForHolder(
            Object owner, Object holder, int adapterPosition) {
        if (holder == null || adapterPosition < 0 || !moduleOwnsOfficialRowScale()) {
            return;
        }
        Object rawItemView = readFieldValue(holder, "itemView");
        View itemView = rawItemView instanceof View ? (View) rawItemView : null;
        TextView textView = itemView == null ? null : findFirstTextView(itemView, new int[]{0});
        if (textView == null) {
            return;
        }
        WordLyricModel model = currentWordLyricModel;
        WordLine line = model == null ? null : model.lineAtOfficialDisplayIndex(adapterPosition);
        LyricUiConfig config = runtimeLyricUiConfig;
        float inactiveScale = config == null
                ? 1f
                : LockscreenIntegrationPolicy.officialInactiveRowScale(
                        config.scaleEnabled, config.inactiveScalePercent);
        long position = estimatePlaybackPositionMillis();
        boolean scrubNeutralized = isLyricScrubScaleNeutralized();
        boolean expanded = !scrubNeutralized
                && isAdapterRowScaleExpanded(owner, model, line, adapterPosition, position);
        if (OfficialLyricViewportSupport.isViewVisualEffectBoundTo(
                textView, adapterPosition, line)) {
            if (!OfficialLyricViewportSupport.reapplyCachedViewVisualEffect(
                    textView, ZhiBridgeRuntime.enabled())) {
                OfficialLyricViewportSupport.invalidateCachedViewVisualEffectMode(textView);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    textView.setRenderEffect(null);
                }
                textView.invalidate();
            }
        } else {
            OfficialLyricViewportSupport.invalidateCachedViewVisualEffectMode(textView);
            officialLyricTextRenderer.invalidateRowViewportEffectState(textView);
            OfficialLyricViewportSupport.bindViewVisualEffectIdentity(
                    textView, adapterPosition, line);
            if (ZhiBridgeRuntime.enabled()
                    && owner instanceof View
                    && textView.getWidth() > 0
                    && textView.getHeight() > 0) {
                boolean animating = immersiveControlsController.isLayoutAnimatingForRecycler(
                        (View) owner);
                officialLyricTextRenderer.syncSingleRowViewportBlur(
                        (View) owner,
                        textView,
                        adapterPosition,
                        model,
                        line,
                        expanded,
                        animating);
                textView.invalidate();
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    textView.setRenderEffect(null);
                }
                textView.invalidate();
            }
        }
        float desiredScale;
        if (config == null || !config.scaleEnabled) {
            desiredScale = 1f;
        } else if (line != null && line.visualScaleInitialized) {
            long now = officialLyricTextRenderer.lyricAnimationTimeMillis();
            desiredScale = line.visualScale.value(now);
        } else {
            desiredScale = expanded ? 1f : inactiveScale;
            if (line != null) {
                line.visualScale.reset(desiredScale);
                line.visualScaleInitialized = true;
            }
        }
        applyOfficialLyricScalePivot(textView);
        if (Math.abs(textView.getScaleX() - desiredScale) > 0.0005f) {
            textView.setScaleX(desiredScale);
        }
        if (Math.abs(textView.getScaleY() - desiredScale) > 0.0005f) {
            textView.setScaleY(desiredScale);
        }
    }

    private boolean isAdapterRowScaleExpanded(
            Object owner,
            WordLyricModel model,
            WordLine line,
            int adapterPosition,
            long position) {
        if (model == null || line == null || adapterPosition < 0) {
            return false;
        }
        int lineIndex = model.indexOfLine(line);
        if (lineIndex < 0) {
            return false;
        }
        View recycler = owner instanceof View && isLyricsRecyclerView((View) owner)
                ? (View) owner
                : null;
        int officialIndex = recycler != null
                ? readLyricsRecyclerCurrentIndex(recycler)
                : -1;
        WordLine activeLine = resolveRecyclerVisualActiveLyricLine(model, position, officialIndex);
        boolean active = isOfficialWordProgressActive(model, activeLine, line, position);
        WordLine focusAnchor = resolveFocusAnchorLine(model, activeLine, position);
        int focusAnchorIndex = model.indexOfLine(focusAnchor);
        int scaleActiveIndex = resolveOfficialScaleActiveIndex(
                model, activeLine, position, officialIndex);
        boolean focused = isOfficialVisualFocusedLine(lineIndex, focusAnchorIndex, scaleActiveIndex);
        return line.isWaitingDots ? focused : (active || focused);
    }

    private static boolean isLyricsRecyclerCurrentLyricMethod(Method method) {
        if (method == null || method.getReturnType() != void.class) {
            return false;
        }
        Class<?>[] parameterTypes = method.getParameterTypes();
        if ("setCurrentLyric".equals(method.getName())
                && parameterTypes.length > 0
                && parameterTypes[0] == int.class) {
            return true;
        }
        return isOfficialTimedCurrentLyricMethod(method);
    }

    private static boolean isLyricsRecyclerNotifyCrashGuardMethod(Method method) {
        return method != null
                && "e".equals(method.getName())
                && method.getReturnType() == void.class;
    }

    private static boolean isLyricsRecyclerScalePivotMethod(Method method) {
        if (method == null
                || method.getReturnType() != void.class) {
            return false;
        }
        // Method names drift across same-version SystemUIPlugin binaries (verified m/k plus the
        // current u/v/C device variant). The shape is narrow and safe: any LyricsRecyclerView
        // void(single TextView subtype) method can only operate on the lyric row; restoring the
        // configured pivot after it returns is idempotent even for style/binding helpers.
        Class<?>[] parameterTypes = method.getParameterTypes();
        return (parameterTypes.length == 1
                && TextView.class.isAssignableFrom(parameterTypes[0]))
                || (LyricsRecyclerFieldAccessor.isColorOs17Layout(method.getDeclaringClass())
                && parameterTypes.length == 2
                && ((java.lang.reflect.Modifier.isStatic(method.getModifiers())
                && parameterTypes[0] == method.getDeclaringClass()
                && TextView.class.isAssignableFrom(parameterTypes[1]))
                || (!java.lang.reflect.Modifier.isStatic(method.getModifiers())
                && TextView.class.isAssignableFrom(parameterTypes[0])
                && parameterTypes[1] == boolean.class)));
    }

    private static boolean isOfficialTimedCurrentLyricMethod(Method method) {
        return method != null
                && method.getReturnType() == void.class
                && isOfficialTimedCurrentLyricExecutable(method);
    }

    private static boolean isOfficialTimedCurrentLyricExecutable(
            java.lang.reflect.Executable executable) {
        return TimedLyricMethodPolicy.matches(executable);
    }

    private void tryInstallRecyclerAdapterNotifyHook(ClassLoader classLoader) {
        if (recyclerAdapterNotifyHookInstalled || classLoader == null) {
            return;
        }
        try {
            Class<?> adapterClass =
                    classLoader.loadClass("androidx.recyclerview.widget.RecyclerView$Adapter");
            tryInstallRecyclerAdapterNotifyHook(adapterClass, "class-loader");
        } catch (Throwable t) {
            error("Failed to hook RecyclerView.Adapter notify guards", t);
        }
    }

    private void tryInstallRecyclerAdapterNotifyHookFromRecycler(View recycler) {
        if (recyclerAdapterNotifyHookInstalled || recycler == null) {
            return;
        }
        Object adapter = invokeNoArgByName(recycler, "getAdapter");
        Class<?> adapterClass = findRecyclerAdapterBaseClass(adapter);
        if (adapterClass != null) {
            tryInstallRecyclerAdapterNotifyHook(adapterClass, "attached-adapter");
        }
    }

    private static Class<?> findRecyclerAdapterBaseClass(Object adapter) {
        Class<?> current = adapter == null ? null : adapter.getClass();
        while (current != null) {
            if ("androidx.recyclerview.widget.RecyclerView$Adapter".equals(current.getName())) {
                return current;
            }
            current = current.getSuperclass();
        }
        return LyricRecyclerAdapterContract.findBaseClass(adapter);
    }

    private synchronized void tryInstallRecyclerAdapterNotifyHook(
            Class<?> adapterClass,
            String source) {
        if (recyclerAdapterNotifyHookInstalled || adapterClass == null) {
            return;
        }
        int hooked = 0;
        hooked += hookRecyclerAdapterNotifyMethod(adapterClass, "notifyItemChanged", int.class);
        hooked += hookRecyclerAdapterNotifyMethod(
                adapterClass,
                "notifyItemChanged",
                int.class,
                Object.class);
        hooked += hookRecyclerAdapterNotifyMethod(
                adapterClass,
                "notifyItemRangeChanged",
                int.class,
                int.class);
        hooked += hookRecyclerAdapterNotifyMethod(
                adapterClass,
                "notifyItemRangeChanged",
                int.class,
                int.class,
                Object.class);
        recyclerAdapterNotifyHookInstalled = hooked > 0;
        if (hooked > 0) {
            infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.HOOK_INSTALLED, "Hooked RecyclerView.Adapter notify guards, methods=" + hooked
                    + ", source=" + source);
        }
    }

    private void scheduleRecyclerAdapterNotifyHook(View recycler, ClassLoader classLoader) {
        if (recyclerAdapterNotifyHookInstalled || (recycler == null && classLoader == null)) {
            return;
        }
        mainHandler.post(() -> {
            tryInstallRecyclerAdapterNotifyHookFromRecycler(recycler);
            if (!recyclerAdapterNotifyHookInstalled) {
                tryInstallRecyclerAdapterNotifyHook(classLoader);
            }
            if (!recyclerAdapterNotifyHookInstalled) {
                mainHandler.postDelayed(
                        () -> {
                            tryInstallRecyclerAdapterNotifyHookFromRecycler(recycler);
                            if (!recyclerAdapterNotifyHookInstalled) {
                                tryInstallRecyclerAdapterNotifyHook(classLoader);
                            }
                        },
                        100L);
            }
        });
    }

    private int hookRecyclerAdapterNotifyMethod(
            Class<?> adapterClass,
            String methodName,
            Class<?>... parameterTypes) {
        try {
            Method method = adapterClass.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            hook(method)
                    .setId(HOOK_ID_RECYCLER_ADAPTER_NOTIFY_CHANGED
                            + "-"
                            + methodName
                            + "-"
                            + parameterTypes.length)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(ZhiBridgeRuntime.guard(this::onRecyclerAdapterNotifyChanged, "onRecyclerAdapterNotifyChanged"));
            return 1;
        } catch (Throwable t) {
            return 0;
        }
    }

    private Object onRecyclerAdapterNotifyChanged(XposedInterface.Chain chain) throws Throwable {
        if (!isRememberedLyricsRecyclerAdapter(chain.getThisObject())) {
            return chain.proceed();
        }
        try {
            return chain.proceed();
        } catch (IllegalStateException e) {
            if (!LockscreenIntegrationPolicy.isLyricsRecyclerComputingLayoutException(e)) {
                throw e;
            }
            maybeLogRecyclerAdapterNotifyGuard(e);
            return null;
        }
    }

    private Object onLyricsRecyclerNotifyCrashGuard(XposedInterface.Chain chain) throws Throwable {
        try {
            return chain.proceed();
        } catch (IllegalStateException e) {
            Object recycler = chain.getThisObject();
            if (!(recycler instanceof View)
                    || !isLyricsRecyclerView((View) recycler)
                    || !LockscreenIntegrationPolicy.isLyricsRecyclerComputingLayoutException(e)) {
                throw e;
            }
            maybeLogRecyclerAdapterNotifyGuard(e);
            return null;
        }
    }

    private void maybeLogRecyclerAdapterNotifyGuard(Throwable throwable) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastRecyclerAdapterNotifyGuardLogAt < 1_500L) {
            return;
        }
        lastRecyclerAdapterNotifyGuardLogAt = now;
        info(BridgeDebugArea.AOD, BridgeEvents.SURFACE_STATE_CHANGED, "Suppressed RecyclerView.Adapter notify during layout, message="
                + (throwable == null ? "" : throwable.getMessage()));
    }

    private void rememberActiveLyricTextView(Object view, WordLine line) {
        if (!(view instanceof TextView) || line == null || TextUtils.isEmpty(line.text)) {
            return;
        }
        TextView textView = (TextView) view;
        activeLyricLine = line.normalizedText;
        activeLyricLineTimeMs = line.timeMillis;
        rememberActiveTextViewReference(textView);
        scheduleActiveLyricRefresh(textView, 80L);
    }

    private LyricTextMatch findLyricTextMatch(
            WordLyricModel model,
            TextView textView,
            String normalizedText,
            long position) {
        if (model == null || textView == null) {
            return LyricTextMatch.EMPTY;
        }
        boolean waitingDotsText = LyricWaitingDotsPolicy.isWaitingDotsText(textView.getText());
        if (TextUtils.isEmpty(normalizedText) && !waitingDotsText) {
            return LyricTextMatch.EMPTY;
        }

        int adapterPosition = findValidLyricsRecyclerAdapterPosition(textView, model);
        WordLine indexedLine = model.lineAtAdapterIndexMatchingText(
                adapterPosition,
                normalizedText);
        if (waitingDotsText) {
            if (indexedLine != null && indexedLine.isWaitingDots) {
                return new LyricTextMatch(indexedLine, null);
            }
            if (hasStrictOfficialAdapterSlot(model, adapterPosition)) {
                return LyricTextMatch.EMPTY;
            }
            int officialIndex = currentOfficialIndexForTextView(textView);
            WordLine officialWaiting = model.lineAtOfficialIndex(officialIndex);
            if (officialWaiting != null && officialWaiting.isWaitingDots) {
                return new LyricTextMatch(officialWaiting, null);
            }
            WordLine nearestWaiting = model.findNearestWaitingDotsLine(position);
            return nearestWaiting != null ? new LyricTextMatch(nearestWaiting, null) : LyricTextMatch.EMPTY;
        }
        boolean duplicateText = model.hasDuplicateRenderableText(normalizedText);
        int officialIndex = indexedLine == null
                ? currentOfficialIndexForTextView(textView)
                : -1;
        WordLine activeLine = duplicateText
                ? resolveRecyclerVisualActiveLyricLine(model, position, textView)
                : null;
        officialLyricFrameResolver.resolveInto(
                model,
                normalizedText,
                adapterPosition,
                officialIndex,
                indexedLine,
                activeLine,
                position,
                duplicateText,
                "",
                -1L,
                lyricTextMatchSelection);
        return lyricTextMatchSelection.line == null
                && lyricTextMatchSelection.translationLine == null
                ? LyricTextMatch.EMPTY
                : new LyricTextMatch(
                        lyricTextMatchSelection.line,
                        lyricTextMatchSelection.translationLine);
    }

    private DrawFrame findOfficialLyricDrawFrame(TextView textView) {
        long performanceStartedAt = performanceSampler.begin();
        try {
            return resolveOfficialLyricDrawFrame(textView);
        } finally {
            performanceSampler.end(
                    BridgePerformanceSampler.Metric.FRAME_RESOLVE,
                    performanceStartedAt);
        }
    }

    private DrawFrame resolveOfficialLyricDrawFrame(TextView textView) {
        WordLyricModel model = currentWordLyricModel;
        if (model == null || !isReadyForLyricDraw(textView)) {
            return null;
        }
        OfficialLyricViewportSupport.LyricsRecyclerMatch rowMatch = findLyricsRecyclerMatch(textView);
        if (rowMatch == null) {
            return null;
        }
        View recycler = rowMatch.recycler();
        View itemView = rowMatch.itemView();
        if (recycler == null || itemView == null) {
            return null;
        }
        ensureScreenTimeoutReceiver(textView.getContext());

        CharSequence currentText = textView.getText();
        if (currentText == null || currentText.length() == 0 || currentText.length() > lyricTextLengthLimit()) {
            return null;
        }

        boolean waitingDotsText = LyricWaitingDotsPolicy.isWaitingDotsText(currentText);
        String normalizedText = normalizedTextOf(textView);
        if (TextUtils.isEmpty(normalizedText) && !waitingDotsText) {
            return null;
        }

        long position = estimatePlaybackPositionMillis();
        int officialIndex = readLyricsRecyclerCurrentIndex(recycler);
        WordLine activeLine = resolveRecyclerVisualActiveLyricLine(
                model,
                position,
                officialIndex);
        int adapterPosition = readRecyclerChildPosition(recycler, itemView);
        if (adapterPosition < 0
                || (adapterPosition >= model.lines.size()
                && adapterPosition >= model.officialLines.size())) {
            adapterPosition = -1;
        }
        WordLine indexedLine = model.lineAtAdapterIndexMatchingText(
                adapterPosition,
                normalizedText);
        if (shouldSkipStrictOfficialAdapterSlot(
                model, adapterPosition, indexedLine, normalizedText, waitingDotsText)) {
            return null;
        }
        boolean duplicateText = !waitingDotsText && model.hasDuplicateRenderableText(normalizedText);
        boolean rememberedLyricTextView = isRememberedActiveTextView(textView);
        officialLyricFrameResolver.resolveInto(
                model,
                normalizedText,
                adapterPosition,
                officialIndex,
                indexedLine,
                activeLine,
                position,
                duplicateText,
                rememberedLyricTextView ? activeLyricLine : "",
                rememberedLyricTextView ? activeLyricLineTimeMs : -1L,
                officialFrameSelection);
        WordLine line = officialFrameSelection.line;
        WordLine translationLine = officialFrameSelection.translationLine;
        String matchReason = officialFrameSelection.matchReason;
        if (waitingDotsText && line == null && !hasStrictOfficialAdapterSlot(model, adapterPosition)) {
            WordLine officialWaiting = model.lineAtOfficialIndex(officialIndex);
            if (officialWaiting != null && officialWaiting.isWaitingDots) {
                line = officialWaiting;
                matchReason = "official-waiting-dots";
            } else {
                WordLine nearestWaiting = model.findNearestWaitingDotsLine(position);
                if (nearestWaiting != null) {
                    line = nearestWaiting;
                    matchReason = "nearest-waiting-dots";
                }
            }
        }
        boolean knownLyricTextView = rememberedLyricTextView
                || line != null
                || translationLine != null;
        if (!knownLyricTextView) {
            return null;
        }
        if (line == null && translationLine != null) {
            return null;
        }
        if (line == null) {
            return null;
        }
        if (shouldSuppressDuplicateOfficialAdapterDraw(
                model,
                adapterPosition,
                line,
                officialIndex)) {
            return null;
        }
        if (position < 0) {
            position = line.timeMillis;
        }
        maybeLogOfficialFrameDecision(
                "draw",
                model,
                textView,
                normalizedText,
                adapterPosition,
                indexedLine,
                model.rawOfficialLineAt(adapterPosition),
                activeLine,
                line,
                null,
                position,
                matchReason,
                duplicateText);

        boolean active = isOfficialWordProgressActive(model, activeLine, line, position);
        rememberActiveTextViewReference(textView);
        boolean animatedIntro = isAnimatedIntroRow(model, line, position);
        if (active || animatedIntro) {
            if (!model.hasVerifiedOverlapBefore(position) || line == activeLine) {
                activeLyricLine = line.normalizedText;
                activeLyricLineTimeMs = line.timeMillis;
                rememberActiveRendererTextView(textView);
                activeRendererWordLine = line;
            }
            scheduleActiveLyricRefresh(
                    textView,
                    lastPlaybackIsPlaying ? ACTIVE_LYRIC_FRAME_DELAY_MS : 500L);
        }
        int lineIndex = model.indexOfLine(line);
        WordLine focusAnchor = resolveFocusAnchorLine(model, activeLine, position);
        int focusAnchorIndex = model.indexOfLine(focusAnchor);
        int scaleActiveIndex = resolveOfficialScaleActiveIndex(
                model,
                activeLine,
                position,
                officialIndex);
        boolean focused = isOfficialVisualFocusedLine(lineIndex, focusAnchorIndex, scaleActiveIndex);
        return new DrawFrame(
                model,
                line,
                lineIndex,
                focusAnchorIndex,
                scaleActiveIndex,
                position,
                resolveLyricGlowPosition(position),
                active,
                focused,
                shouldAnimateOfficialRowScale(textView));
    }

    private void rememberRecentOfficialDrawFrame(TextView textView, DrawFrame frame) {
        if (textView == null
                || frame == null
                || frame.model == null
                || frame.line == null) {
            return;
        }
        String cacheText = frame.line.isWaitingDots
                ? LyricTextSanitizer.WAITING_DOTS_MARKER
                : frame.line.normalizedText;
        if (TextUtils.isEmpty(cacheText)) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        CachedDrawFrame cached = recentOfficialDrawFrames.get(textView);
        if (cached != null
                && cached.model == frame.model
                && cached.line == frame.line
                && cached.lineTimeMillis == frame.line.timeMillis
                && cached.normalizedText.equals(cacheText)) {
            cached.capturedAtElapsedMs = now;
            return;
        }
        recentOfficialDrawFrames.put(
                textView,
                new CachedDrawFrame(
                        frame.model,
                        frame.line,
                        frame.line.timeMillis,
                        cacheText,
                        now));
    }

    private DrawFrame findRecentOfficialDrawFrame(TextView textView) {
        if (textView == null || !isReadyForLyricDraw(textView) || !isInLyricsRecyclerView(textView)) {
            return null;
        }
        CachedDrawFrame cached = recentOfficialDrawFrames.get(textView);
        WordLyricModel model = currentWordLyricModel;
        long now = SystemClock.elapsedRealtime();
        if (cached == null
                || model == null
                || cached.model != model
                || cached.line == null
                || now - cached.capturedAtElapsedMs > OFFICIAL_DRAW_FRAME_TRANSIENT_MISS_GRACE_MS) {
            return null;
        }

        boolean waitingDotsText = LyricWaitingDotsPolicy.isWaitingDotsText(textView.getText());
        String normalizedText = normalizedTextOf(textView);
        int adapterPosition = findValidLyricsRecyclerAdapterPosition(textView, model);
        WordLine indexedLine = model.lineAtAdapterIndexMatchingText(
                adapterPosition,
                normalizedText);
        long position = estimatePlaybackPositionMillis();
        if (!isCachedDrawFrameStillCompatible(cached, normalizedText, waitingDotsText)) {
            recentOfficialDrawFrames.remove(textView);
            return null;
        }
        if (shouldSkipStrictOfficialAdapterSlot(
                model, adapterPosition, indexedLine, normalizedText, waitingDotsText)
                || shouldSuppressDuplicateOfficialAdapterDraw(
                model,
                adapterPosition,
                cached.line,
                textView)) {
            recentOfficialDrawFrames.remove(textView);
            return null;
        }

        if (position < 0L) {
            position = cached.line.timeMillis;
        }
        WordLine activeLine = resolveRecyclerVisualActiveLyricLine(model, position, textView);
        if (indexedLine != null && indexedLine != cached.line) {
            recentOfficialDrawFrames.remove(textView);
            maybeLogOfficialFrameDecision(
                    "recent-cache-indexed",
                    model,
                    textView,
                    normalizedText,
                    adapterPosition,
                    indexedLine,
                    model.rawOfficialLineAt(adapterPosition),
                    activeLine,
                    indexedLine,
                    cached.line,
                    position,
                    "cached-mismatch-indexed",
                    model.hasDuplicateRenderableText(normalizedText));
            return buildOfficialDrawFrame(model, indexedLine, activeLine, position, textView);
        }
        maybeLogOfficialFrameDecision(
                "recent-cache",
                model,
                textView,
                normalizedText,
                adapterPosition,
                indexedLine,
                model.rawOfficialLineAt(adapterPosition),
                activeLine,
                cached.line,
                cached.line,
                position,
                "cached-compatible",
                model.hasDuplicateRenderableText(normalizedText));
        return buildOfficialDrawFrame(model, cached.line, activeLine, position, textView);
    }

    private boolean isCachedDrawFrameStillCompatible(
            CachedDrawFrame cached,
            String normalizedText,
            boolean waitingDotsText) {
        if (cached == null || cached.line == null || TextUtils.isEmpty(cached.normalizedText)) {
            return false;
        }
        if (waitingDotsText) {
            return cached.line.isWaitingDots;
        }
        if (TextUtils.isEmpty(normalizedText)) {
            return false;
        }
        if (normalizedText.equals(cached.normalizedText)
                || WordLyricRenderSupport.matchesWordLineText(cached.line, normalizedText)) {
            return true;
        }
        return !TextUtils.isEmpty(cached.line.translation)
                && cached.line.normalizedTranslation().equals(normalizedText);
    }

    private DrawFrame buildOfficialDrawFrame(
            WordLyricModel model,
            WordLine line,
            WordLine activeLine,
            long position,
            TextView textView) {
        if (model == null || line == null) {
            return null;
        }
        int lineIndex = model.indexOfLine(line);
        if (lineIndex < 0) {
            return null;
        }
        WordLine focusAnchor = resolveFocusAnchorLine(model, activeLine, position);
        int focusAnchorIndex = model.indexOfLine(focusAnchor);
        int scaleActiveIndex = resolveOfficialScaleActiveIndex(
                model,
                activeLine,
                position,
                textView);
        boolean active = isOfficialWordProgressActive(model, activeLine, line, position);
        boolean focused = isOfficialVisualFocusedLine(lineIndex, focusAnchorIndex, scaleActiveIndex);
        return new DrawFrame(
                model,
                line,
                lineIndex,
                focusAnchorIndex,
                scaleActiveIndex,
                position,
                resolveLyricGlowPosition(position),
                active,
                focused,
                shouldAnimateOfficialRowScale(textView));
    }

    private int resolveOfficialScaleActiveIndex(
            WordLyricModel model,
            WordLine activeLine,
            long position,
            TextView textView) {
        return resolveOfficialScaleActiveIndex(
                model,
                activeLine,
                position,
                readLyricsRecyclerCurrentIndex(
                        findContainingLyricsRecyclerView(textView)));
    }

    private int resolveOfficialScaleActiveIndex(
            WordLyricModel model,
            WordLine activeLine,
            long position,
            int officialIndex) {
        if (model == null) {
            return -1;
        }
        WordLine activeDots = LyricWaitingDotsPolicy.activeWaitingDotsLine(model, position);
        if (activeDots != null) {
            int dotsIndex = model.indexOfLine(activeDots);
            if (dotsIndex >= 0) {
                return dotsIndex;
            }
        }
        if (isBeforeFirstLyricScaleStart(model, position)) {
            return -1;
        }
        if (isLyricScrubOrCommitActive()
                || isPostSeekGuardActive()
                || model.hasVerifiedOverlapBefore(position)) {
            return model.focusIndexAt(position);
        }
        WordLine officialLine = model.lineAtOfficialDisplayIndex(officialIndex);
        int officialLineIndex = model.indexOfLine(officialLine);
        int activeLineIndex = model.indexOfLine(activeLine);
        officialLineIndex = SentenceWindowContract.visualIndex(
                hasSentenceWindow() ? position : -1L, activeLineIndex, officialLineIndex);
        return LockscreenIntegrationPolicy.chooseOfficialLyricVisualIndex(
                officialLineIndex,
                activeLineIndex,
                model.displayIndexAt(position));
    }

    private static boolean isOfficialVisualFocusedLine(
            int lineIndex,
            int focusAnchorIndex,
            int scaleActiveIndex) {
        return OfficialLyricViewportSupport.isOfficialVisualFocusedLine(
                lineIndex, focusAnchorIndex, scaleActiveIndex);
    }

    private static boolean isBeforeFirstLyricScaleStart(WordLyricModel model, long position) {
        return OfficialLyricViewportSupport.isBeforeFirstLyricScaleStart(model, position);
    }

    private static boolean isOfficialWordProgressActive(
            WordLyricModel model,
            WordLine activeLine,
            WordLine line,
            long position) {
        return OfficialLyricViewportSupport.isOfficialWordProgressActive(
                model, activeLine, line, position);
    }

    private boolean shouldSkipStrictOfficialAdapterSlot(
            WordLyricModel model,
            int adapterPosition,
            WordLine indexedLine,
            String normalizedText) {
        return shouldSkipStrictOfficialAdapterSlot(
                model, adapterPosition, indexedLine, normalizedText, false);
    }

    private boolean shouldSkipStrictOfficialAdapterSlot(
            WordLyricModel model,
            int adapterPosition,
            WordLine indexedLine,
            String normalizedText,
            boolean waitingDotsText) {
        if (waitingDotsText) {
            if (!hasStrictOfficialAdapterSlot(model, adapterPosition)) {
                return false;
            }
            if (indexedLine != null && indexedLine.isWaitingDots) {
                return false;
            }
            maybeLogOfficialAdapterSuppression(
                    "waiting-slot-mismatch",
                    adapterPosition,
                    model == null ? -1 : model.indexOfLine(indexedLine),
                    normalizedText,
                    indexedLine);
            return true;
        }
        // RecyclerView pre-layout can expose a new bound string with the previous adapter
        // position for one frame. A unique model string is authoritative in that window;
        // adapter position is only needed to disambiguate repeated lyric text.
        if (model != null
                && model.hasRenderableText(normalizedText)
                && !model.hasDuplicateRenderableText(normalizedText)) {
            return false;
        }
        if (!hasStrictOfficialAdapterSlot(model, adapterPosition)) {
            return false;
        }
        if (indexedLine == null || indexedLine.isWaitingDots) {
            maybeLogOfficialAdapterSuppression(
                    "slot-empty",
                    adapterPosition,
                    -1,
                    normalizedText,
                    indexedLine);
            return true;
        }
        boolean matchesMain = WordLyricRenderSupport.matchesWordLineText(indexedLine, normalizedText);
        boolean matchesTranslation = !TextUtils.isEmpty(indexedLine.translation)
                && indexedLine.normalizedTranslation().equals(normalizedText);
        if (matchesMain || matchesTranslation) {
            return false;
        }
        maybeLogOfficialAdapterSuppression(
                "slot-mismatch",
                adapterPosition,
                model.indexOfLine(indexedLine),
                normalizedText,
                indexedLine);
        return true;
    }

    private static boolean hasStrictOfficialAdapterSlot(
            WordLyricModel model,
            int adapterPosition) {
        return model != null
                && adapterPosition >= 0
                && !model.officialLines.isEmpty()
                && adapterPosition < model.officialLines.size();
    }

    private boolean shouldSuppressDuplicateOfficialAdapterDraw(
            WordLyricModel model,
            int adapterPosition,
            WordLine line,
            TextView textView) {
        return shouldSuppressDuplicateOfficialAdapterDraw(
                model,
                adapterPosition,
                line,
                currentOfficialLyricsRecyclerAdapterIndex(model, textView));
    }

    private boolean shouldSuppressDuplicateOfficialAdapterDraw(
            WordLyricModel model,
            int adapterPosition,
            WordLine line,
            int currentIndex) {
        if (!WordLyricRenderConstants.OFFICIAL_SLOT_ALIAS_REUSE_ENABLED) {
            return false;
        }
        if (!hasStrictOfficialAdapterSlot(model, adapterPosition) || line == null) {
            return false;
        }
        WordLine indexedLine = model.lineAtOfficialIndex(adapterPosition);
        if (indexedLine != line) {
            return false;
        }
        int firstIndex = -1;
        int duplicateCount = 0;
        for (int i = 0; i < model.officialLines.size(); i++) {
            if (model.officialLines.get(i) != line) {
                continue;
            }
            if (firstIndex < 0) {
                firstIndex = i;
            }
            duplicateCount++;
        }
        if (duplicateCount <= 1) {
            return false;
        }
        int keepIndex = firstIndex;
        if (currentIndex >= 0
                && currentIndex < model.officialLines.size()
                && model.officialLines.get(currentIndex) == line) {
            keepIndex = currentIndex;
        }
        boolean suppress = adapterPosition != keepIndex;
        if (suppress) {
            maybeLogOfficialAdapterSuppression(
                    "duplicate-slot",
                    adapterPosition,
                    model.indexOfLine(line),
                    line.normalizedText,
                    line);
        }
        return suppress;
    }

    private int currentOfficialLyricsRecyclerAdapterIndex(
            WordLyricModel model,
            TextView textView) {
        if (model == null) {
            return -1;
        }
        int officialIndex = readLyricsRecyclerCurrentIndex(
                findContainingLyricsRecyclerView(textView));
        if (officialIndex >= 0) {
            return officialIndex;
        }
        return model.adapterIndexAt(estimatePlaybackPositionMillis());
    }

    private void maybeLogOfficialAdapterSuppression(
            String reason,
            int adapterPosition,
            int drawIndex,
            String normalizedText,
            WordLine line) {
        if (!isLyricVerboseDiagnosticsEnabled()) {
            return;
        }
        String key = nullToEmpty(reason)
                + "|" + adapterPosition
                + "|" + drawIndex
                + "|" + shortenForLog(normalizedText)
                + "|" + (line == null ? -1L : line.timeMillis)
                + "|" + shortenForLog(line == null ? "" : line.normalizedText);
        long now = SystemClock.elapsedRealtime();
        Long previous = officialAdapterSuppressionLogTimes.get(key);
        if (previous != null && now - previous < OFFICIAL_ADAPTER_SUPPRESSION_LOG_INTERVAL_MS) {
            return;
        }
        if (officialAdapterSuppressionLogTimes.size() >= 256) {
            officialAdapterSuppressionLogTimes.clear();
        }
        officialAdapterSuppressionLogTimes.put(key, now);
        info(BridgeDebugArea.RENDERER, BridgeEvents.RENDER_STATE_CHANGED, "Suppress official lyric custom draw"
                        + ", reason=" + reason
                        + ", adapterPosition=" + adapterPosition
                        + ", drawIndex=" + drawIndex
                        + ", text=" + shortenForLog(normalizedText)
                        + ", line=" + LyricModelTraceSupport.describeWordLine(line, false));
    }

    private WordLine recentSeedlingActiveLine(WordLyricModel model) {
        if (model == null
                || lastSeedlingActiveLineTimeMs < 0L
                || lastSeedlingActiveLineObservedAtMs < 0L
                || SystemClock.elapsedRealtime() - lastSeedlingActiveLineObservedAtMs > 6_000L) {
            return null;
        }
        return model.findLineAtTime(lastSeedlingActiveLineTimeMs);
    }

    private WordLine resolvePlaybackActiveLyricLine(WordLyricModel model, long position) {
        if (model == null) {
            return null;
        }
        WordLine activeDots = LyricWaitingDotsPolicy.activeWaitingDotsLine(model, position);
        if (activeDots != null) {
            return activeDots;
        }
        WordLine activeLine = position >= 0L
                ? model.lineAt(model.focusIndexAt(position)) : null;
        if (activeLine == null) {
            activeLine = firstLineBeforeDisplayStart(model, position);
        } else {
            WordLine firstDisplayLine = firstLineBeforeDisplayStart(model, position);
            if (firstDisplayLine != null) {
                int activeLineIndex = model.indexOfLine(activeLine);
                int firstDisplayLineIndex = model.indexOfLine(firstDisplayLine);
                if (activeLineIndex < 0
                        || (firstDisplayLineIndex >= 0
                        && activeLineIndex < firstDisplayLineIndex)) {
                    activeLine = firstDisplayLine;
                }
            }
        }
        return activeLine;
    }

    private WordLine resolveRecyclerVisualActiveLyricLine(
            WordLyricModel model,
            long position,
            TextView textView) {
        return resolveRecyclerVisualActiveLyricLine(
                model,
                position,
                readLyricsRecyclerCurrentIndex(
                        findContainingLyricsRecyclerView(textView)));
    }

    private WordLine resolveRecyclerVisualActiveLyricLine(
            WordLyricModel model,
            long position,
            int officialIndex) {
        if (model == null) {
            return null;
        }
        WordLine officialLine = model.lineAtOfficialDisplayIndex(officialIndex);
        WordLine playbackLine = resolvePlaybackActiveLyricLine(model, position);
        if (isLyricScrubOrCommitActive()
                || isPostSeekGuardActive()
                || model.hasVerifiedOverlapBefore(position)) {
            return playbackLine;
        }
        if (officialLine != null
                && !(playbackLine != null
                        && playbackLine.isWaitingDots
                        && officialLine != playbackLine)
                && !(officialLine.isWaitingDots
                        && !LyricWaitingDotsPolicy.isInBreakWindow(officialLine, position))
                && LockscreenIntegrationPolicy.shouldTrustOfficialRecyclerActiveLine(
                systemUiOwnsNativeLyricsRecycler(),
                model.indexOfLine(officialLine),
                model.indexOfLine(playbackLine),
                model.isBeforeFirstProgressStart(position),
                SystemClock.elapsedRealtime() <= lyricTrackPositionResetGuardUntilElapsedMs)) {
            return officialLine;
        }
        return playbackLine;
    }

    private static WordLine firstLineBeforeDisplayStart(WordLyricModel model, long position) {
        return OfficialLyricViewportSupport.firstLineBeforeDisplayStart(model, position);
    }

    private static WordLine resolveFocusAnchorLine(
            WordLyricModel model, WordLine activeLine, long position) {
        return OfficialLyricViewportSupport.resolveFocusAnchorLine(model, activeLine, position);
    }

    private static boolean isReadyForLyricDraw(TextView textView) {
        return textView != null
                && textView.isAttachedToWindow()
                && textView.getVisibility() == View.VISIBLE
                && textView.getWidth() > 0
                && textView.getHeight() > 0;
    }

    private void noteVisibleLockscreenLyricTextView(
            TextView textView,
            View recycler,
            long now) {
        if (textView != null && recycler != null && ZhiBridgeRuntime.enabled()) {
            ZhiBridgeRuntime.captureLyricViewState(textView);
            if (!lyricsRecyclerHookInstallAttempted) {
                tryInstallLyricsRecyclerViewHook(recycler.getClass());
            }
        }
        if (textView == null
                || recycler == null
                || recycler.getVisibility() != View.VISIBLE) {
            return;
        }
        if (systemUiLyricModeKeepAwakeActive
                && !screenTimeoutPausedByUserPresent
                && now - lastVisibleOfficialLyricTextViewAt
                < SCREEN_TIMEOUT_VISIBLE_LYRIC_NOTE_THROTTLE_MS) {
            return;
        }
        if (!isEffectivelyVisible(textView)) {
            return;
        }
        if (!hasUsableLyricText(textView)) {
            return;
        }
        rememberLyricsRecyclerView(recycler);
        lastVisibleOfficialLyricTextViewAt = now;
        if (screenTimeoutPausedByUserPresent
                && isKeyguardShowingForScreenTimeout(textView.getContext())) {
            screenTimeoutPausedByUserPresent = false;
            maybeLogScreenTimeout(
                    "Resumed screen timeout keep-awake after visible lyric confirmed keyguard",
                    true);
        }
        if (screenTimeoutPausedByScreenOff
                || screenTimeoutPausedByUserPresent
                || !hasSupportedSystemUiPlayer()
                || !lastPlaybackIsPlaying) {
            return;
        }
        if (!systemUiLyricModeKeepAwakeActive) {
            prepareLyricSurfaceFromVisibleSession(recycler, "visible-session-draw");
            activateSystemUiLyricModeFromVisibleTextView(
                    textView,
                    recycler,
                    "visible lyric TextView");
            maybeLogScreenTimeout(
                    "Inferred lockscreen lyric UI keep-awake from visible official lyric view",
                    false);
        }
        updateScreenTimeoutWakeLock(textView.getContext());
    }

    private boolean hasUsableLyricText(TextView textView) {
        CharSequence text = textView == null ? null : textView.getText();
        if (text == null || text.length() == 0 || text.length() > lyricTextLengthLimit()) {
            return false;
        }
        return LyricWaitingDotsPolicy.isWaitingDotsText(text)
                || !TextUtils.isEmpty(normalizedTextOf(textView));
    }

    private static int findLyricsRecyclerAdapterPosition(TextView textView) {
        OfficialLyricViewportSupport.LyricsRecyclerMatch match = findLyricsRecyclerMatch(textView);
        return match == null
                ? -1
                : readRecyclerChildPosition(match.recycler(), match.itemView());
    }

    private static int readRecyclerChildPosition(View recyclerView, View child) {
        return OfficialLyricViewportSupport.readRecyclerChildPosition(recyclerView, child);
    }

    private static int findValidLyricsRecyclerAdapterPosition(TextView textView, WordLyricModel model) {
        int position = findLyricsRecyclerAdapterPosition(textView);
        if (model == null
                || position < 0
                || (position >= model.lines.size()
                && position >= model.officialLines.size())) {
            return -1;
        }
        return position;
    }

    private static int currentOfficialIndexForTextView(TextView textView) {
        return readLyricsRecyclerCurrentIndex(findContainingLyricsRecyclerView(textView));
    }

    private static View findContainingLyricsRecyclerView(TextView textView) {
        return OfficialLyricViewportSupport.findContainingLyricsRecyclerView(textView);
    }

    private static View findLyricsRecyclerItemView(TextView textView) {
        return OfficialLyricViewportSupport.findLyricsRecyclerItemView(textView);
    }

    private static OfficialLyricViewportSupport.LyricsRecyclerMatch findLyricsRecyclerMatch(TextView textView) {
        return OfficialLyricViewportSupport.findLyricsRecyclerMatch(textView);
    }





    private void rememberNativeLyricContentDefaults(View recycler) {
        if (recycler == null || nativeLyricContentDefaults.containsKey(recycler)) return;
        OfficialLyricsRecyclerCompatibility.Binding binding = resolveOfficialLyricsRecyclerBinding(recycler);
        if (binding != null) nativeLyricContentDefaults.put(recycler,
                new NativeLyricContentDefaults(recycler, binding));
    }

    private void rebindNativeLyricRows() {
        // Rebinding also lets the OEM own RenderEffect and its internal row styling again.
        // View exposes no RenderEffect getter, so guessing a prior blur would lose native state.
        for (View recycler : snapshotLyricsRecyclerViews()) {
            Object adapter = invokeNoArgByName(recycler, "getAdapter");
            if (adapter != null) invokeNoArgByName(adapter, "notifyDataSetChanged");
            recycler.requestLayout();
            recycler.invalidate();
        }
    }

    private void restoreNativeLyricContentDefaults() {
        for (Map.Entry<View, NativeLyricContentDefaults> entry :
                new ArrayList<>(nativeLyricContentDefaults.entrySet())) {
            if (entry.getKey() != null) entry.getValue().restore(entry.getKey());
        }
        nativeLyricContentDefaults.clear();
    }

    private static final class NativeLyricContentDefaults {
        final OfficialLyricsRecyclerCompatibility.Binding binding;
        final Integer spacing;
        final Float inactiveScale;
        final boolean fading;
        final int fadeLength;
        final int paddingLeft, paddingTop, paddingRight, paddingBottom;
        final boolean hasClipToPadding, clipToPadding;

        NativeLyricContentDefaults(View recycler, OfficialLyricsRecyclerCompatibility.Binding binding) {
            this.binding = binding;
            spacing = binding.readLineSpacing(recycler);
            inactiveScale = binding.readInactiveScale(recycler);
            fading = recycler.isVerticalFadingEdgeEnabled();
            fadeLength = recycler.getVerticalFadingEdgeLength();
            paddingLeft = recycler.getPaddingLeft();
            paddingTop = recycler.getPaddingTop();
            paddingRight = recycler.getPaddingRight();
            paddingBottom = recycler.getPaddingBottom();
            if (recycler instanceof ViewGroup) {
                hasClipToPadding = true;
                clipToPadding = ((ViewGroup) recycler).getClipToPadding();
            } else {
                hasClipToPadding = false;
                clipToPadding = true;
            }
        }

        void restorePositionPadding(View recycler) {
            if (recycler == null) return;
            if (hasClipToPadding && recycler instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) recycler;
                if (group.getClipToPadding() != clipToPadding) {
                    group.setClipToPadding(clipToPadding);
                }
            }
            if (recycler.getPaddingLeft() != paddingLeft
                    || recycler.getPaddingTop() != paddingTop
                    || recycler.getPaddingRight() != paddingRight
                    || recycler.getPaddingBottom() != paddingBottom) {
                recycler.setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom);
            }
        }

        void restore(View recycler) {
            int restoredSpacing = 0;
            if (binding != null) {
                Integer currentSpacing = binding.readLineSpacing(recycler);
                if (spacing != null && binding.writeLineSpacing(recycler, spacing) && currentSpacing != null) {
                    synchronizeBoundLyricItemSpacing(recycler, currentSpacing, spacing);
                }
                if (spacing != null) {
                    restoredSpacing = spacing;
                } else if (currentSpacing != null) {
                    restoredSpacing = currentSpacing;
                }
                if (inactiveScale != null) binding.writeInactiveScale(recycler, inactiveScale);
            }
            restorePositionPadding(recycler);
            restorePositionMargins(recycler, restoredSpacing);
            OfficialLyricViewportSupport.resetLyricsRecyclerChildTranslations(recycler);
            recycler.setFadingEdgeLength(fadeLength);
            recycler.setVerticalFadingEdgeEnabled(fading);
        }
    }

    private int resolveAppleTopInsetPx(View recyclerView) {
        int anchorHeight = resolveLyricAnchorHeightPx(recyclerView);
        if (recyclerView == null || anchorHeight <= 0) {
            return 0;
        }
        int fadeLengthPx = recyclerView.isVerticalFadingEdgeEnabled()
                ? Math.max(0, recyclerView.getVerticalFadingEdgeLength())
                : 0;
        int minTopPx = Math.max(
                dp(recyclerView.getContext(), LyricPositionPolicy.APPLE_MIN_TOP_INSET_DP),
                fadeLengthPx + dp(recyclerView.getContext(), 4f));
        return LyricPositionPolicy.appleTopInsetPx(anchorHeight, minTopPx);
    }

    private int resolveConfiguredOrNativeLineSpacingPx(View recyclerView) {
        if (recyclerView == null) {
            return 0;
        }
        OfficialLyricsRecyclerCompatibility.Binding binding =
                resolveOfficialLyricsRecyclerBinding(recyclerView);
        if (binding != null) {
            Integer nativeSpacing = binding.readLineSpacing(recyclerView);
            if (nativeSpacing != null) {
                return nativeSpacing;
            }
        }
        LyricUiConfig config = runtimeLyricUiConfig == null
                ? LyricUiConfig.defaults()
                : runtimeLyricUiConfig;
        return dp(recyclerView.getContext(), LyricUiLayoutPolicy.lineSpacingTenthsDp(config) / 10f);
    }

    private static void restorePositionMargins(View recycler, int normalSpacing) {
        if (!(recycler instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) recycler;
        int itemCount = readLyricsRecyclerAdapterItemCount(recycler);
        boolean changed = false;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            ViewGroup.LayoutParams params = child.getLayoutParams();
            if (!(params instanceof ViewGroup.MarginLayoutParams)) {
                continue;
            }
            ViewGroup.MarginLayoutParams marginParams = (ViewGroup.MarginLayoutParams) params;
            int adapterPos = readRecyclerChildPosition(recycler, child);
            boolean isLast = itemCount > 0 && adapterPos == itemCount - 1;
            int desiredBottom = isLast ? 0 : normalSpacing;
            if (marginParams.topMargin != 0 || marginParams.bottomMargin != desiredBottom) {
                marginParams.topMargin = 0;
                marginParams.bottomMargin = desiredBottom;
                child.setLayoutParams(marginParams);
                changed = true;
            }
        }
        if (changed) {
            recycler.requestLayout();
        }
    }

    private void ensureLyricsRecyclerPositionPadding(View recyclerView) {
        if (!ZhiBridgeRuntime.enabled() || recyclerView == null) return;
        rememberNativeLyricContentDefaults(recyclerView);
        syncLyricsRecyclerPositionMargins(recyclerView, resolveConfiguredOrNativeLineSpacingPx(recyclerView));
    }

    private void syncLyricsRecyclerPositionMargins(View recyclerView, int normalSpacing) {
        if (!(recyclerView instanceof ViewGroup) || recyclerView.getHeight() <= 0) {
            return;
        }
        ViewGroup group = (ViewGroup) recyclerView;
        int itemCount = readLyricsRecyclerAdapterItemCount(recyclerView);
        boolean changed = false;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            int adapterPos = readRecyclerChildPosition(recyclerView, child);
            if (adapterPos < 0) {
                continue;
            }
            if (applyPositionMarginsToChild(recyclerView, child, adapterPos, itemCount, normalSpacing)) {
                changed = true;
            }
        }
        if (changed) {
            recyclerView.requestLayout();
        }
    }

    private void applyHolderPositionMargins(Object adapter, Object holder, int adapterPosition) {
        if (holder == null || adapterPosition < 0) {
            return;
        }
        Object rawItemView = readFieldValue(holder, "itemView");
        View itemView = rawItemView instanceof View ? (View) rawItemView : null;
        if (itemView == null) {
            return;
        }
        View recycler = null;
        if (itemView.getParent() instanceof View
                && isLyricsRecyclerView((View) itemView.getParent())) {
            recycler = (View) itemView.getParent();
        } else if (adapter != null) {
            for (View candidate : snapshotLyricsRecyclerViews()) {
                if (invokeNoArgByName(candidate, "getAdapter") == adapter) {
                    recycler = candidate;
                    break;
                }
            }
        }
        if (OfficialLyricViewportSupport.hasDirtyCascadeViews()) {
            OfficialLyricViewportSupport.sanitizeDirtyCascadeChild(itemView, recycler);
        }
        float fallbackWidthPx = 0f;
        if (recycler != null && recycler.getWidth() > 0) {
            fallbackWidthPx = Math.max(
                    0f,
                    recycler.getWidth() - recycler.getPaddingLeft() - recycler.getPaddingRight());
        }
        WordLyricModel model = currentWordLyricModel;
        WordLine boundLine = model == null ? null : model.lineAtAdapterIndex(adapterPosition);
        TextView textView = findFirstTextView(itemView, new int[]{0});
        if (textView != null && boundLine != null) {
            prepareOfficialLyricTextView(textView);
            if (itemView != textView && itemView.getMinimumHeight() != 0) {
                itemView.setMinimumHeight(0);
            }
            if (boundLine.isWaitingDots) {
                int dotsHeight = officialLyricTextRenderer.resolveSlotHeight(
                        textView, boundLine, "", false);
                setViewHeight(textView, dotsHeight);
                if (itemView != textView) {
                    setViewHeight(itemView, dotsHeight);
                }
            } else if (textView.getWidth() > 0 || fallbackWidthPx > 1f) {
                int rowHeight = officialLyricTextRenderer.resolveSlotHeight(
                        textView,
                        boundLine,
                        officialLyricTextRenderer.renderableTranslationForLine(boundLine),
                        false,
                        fallbackWidthPx);
                int targetHeight = rowHeight > 0 ? rowHeight : ViewGroup.LayoutParams.WRAP_CONTENT;
                setViewHeight(textView, targetHeight);
                if (itemView != textView) {
                    int itemTargetHeight = targetHeight > 0
                            ? computeItemViewTargetHeight(textView, itemView, targetHeight, false)
                            : targetHeight;
                    setViewHeight(itemView, itemTargetHeight);
                }
                if (rowHeight > 0) {
                    boundLine.appliedSecondaryAmount = (boundLine.secondaryLine != null
                            && !TextUtils.isEmpty(boundLine.secondaryLine.text))
                            ? Math.max(0f, Math.min(1f, boundLine.vocalLayout.value(
                                    officialLyricTextRenderer.lyricAnimationTimeMillis())))
                            : 0f;
                }
            } else if (isZeroLayoutHeight(textView) || (itemView != textView && isZeroLayoutHeight(itemView))) {
                setViewHeight(textView, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (itemView != textView) {
                    setViewHeight(itemView, ViewGroup.LayoutParams.WRAP_CONTENT);
                }
            }
        }
        if (recycler == null || recycler.getHeight() <= 0) {
            return;
        }
        rememberNativeLyricContentDefaults(recycler);
        int itemCount = -1;
        if (adapter != null) {
            Object countObj = invokeNoArgByName(adapter, "getItemCount");
            if (countObj instanceof Number) {
                itemCount = ((Number) countObj).intValue();
            }
        }
        if (itemCount < 0) {
            itemCount = readLyricsRecyclerAdapterItemCount(recycler);
        }
        int normalSpacing = resolveConfiguredOrNativeLineSpacingPx(recycler);
        applyPositionMarginsToChild(recycler, itemView, adapterPosition, itemCount, normalSpacing);
    }

    private static boolean isZeroLayoutHeight(View view) {
        if (view == null) {
            return false;
        }
        ViewGroup.LayoutParams params = view.getLayoutParams();
        return params != null && params.height == 0;
    }

    private boolean applyPositionMarginsToChild(
            View recycler,
            View child,
            int adapterPosition,
            int itemCount,
            int normalSpacing) {
        if (recycler == null || child == null || recycler.getHeight() <= 0) {
            return false;
        }
        ViewGroup.LayoutParams params = child.getLayoutParams();
        if (!(params instanceof ViewGroup.MarginLayoutParams)) {
            return false;
        }
        ViewGroup.MarginLayoutParams marginParams = (ViewGroup.MarginLayoutParams) params;
        boolean applePosition = ZhiBridgeRuntime.enabled() && runtimeAppearanceSettings.applePosition;
        int topInset = applePosition ? resolveAppleTopInsetPx(recycler) : 0;
        int minLastRowPx = dp(recycler.getContext(), WordLyricRenderConstants.LYRIC_SLOT_MIN_HEIGHT_DP);
        int anchorBaseHeight = resolveLyricAnchorHeightPx(recycler);
        int maxImmersiveExpand = runtimeAppearanceSettings.immersiveLyricControls
                ? immersiveControlsController.maxExpandPxForRecycler(recycler)
                : 0;
        int lastBottomMargin = LyricPositionPolicy.lastItemBottomMarginPx(
                applePosition,
                recycler.getHeight(),
                anchorBaseHeight,
                maxImmersiveExpand,
                topInset,
                minLastRowPx);
        boolean isFirst = adapterPosition == 0;
        boolean isLast = itemCount > 0 && adapterPosition == itemCount - 1;
        WordLyricModel model = currentWordLyricModel;
        WordLine line = model == null ? null : model.lineAtAdapterIndex(adapterPosition);
        int desiredTop = (applePosition && isFirst) ? topInset : 0;
        int desiredBottom;
        if (isLast) {
            desiredBottom = lastBottomMargin;
        } else if (line != null && line.isWaitingDots) {
            desiredBottom = Math.round(
                    normalSpacing * officialLyricTextRenderer.waitingDotsLayoutAmount(line));
        } else {
            desiredBottom = normalSpacing;
        }
        if (marginParams.topMargin != desiredTop || marginParams.bottomMargin != desiredBottom) {
            marginParams.topMargin = desiredTop;
            marginParams.bottomMargin = desiredBottom;
            child.setLayoutParams(marginParams);
            return true;
        }
        return false;
    }

    private void configureOfficialLyricLineSpacing(View recyclerView) {
        if (!ZhiBridgeRuntime.enabled()) return;
        rememberNativeLyricContentDefaults(recyclerView);
        if (recyclerView == null) {
            return;
        }
        LyricUiConfig config = runtimeLyricUiConfig == null
                ? LyricUiConfig.defaults()
                : runtimeLyricUiConfig;
        // Keep one RecyclerView-owned edge mask; disabling it preserves the configured length.
        recyclerView.setVerticalFadingEdgeEnabled(config.verticalFadeEnabled);
        recyclerView.setFadingEdgeLength(dp(
                recyclerView.getContext(),
                config.verticalFadeLengthTenthsDp / 10f));
        recyclerView.invalidate();
        OfficialLyricsRecyclerCompatibility.Binding binding =
                resolveOfficialLyricsRecyclerBinding(recyclerView);
        if (binding == null) {
            syncLyricsRecyclerPositionMargins(recyclerView, resolveConfiguredOrNativeLineSpacingPx(recyclerView));
            info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Official lyric line spacing layout unavailable; keeping plugin default");
            return;
        }
        float requestedSpacingDp = LyricUiLayoutPolicy.lineSpacingTenthsDp(config) / 10f;
        int requestedSpacing = dp(recyclerView.getContext(), requestedSpacingDp);
        Integer previousSpacingValue = binding.readLineSpacing(recyclerView);
        if (previousSpacingValue == null) {
            syncLyricsRecyclerPositionMargins(recyclerView, requestedSpacing);
            info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Official lyric line spacing field unavailable; keeping plugin default");
            return;
        }
        int previousSpacing = previousSpacingValue;
        if (previousSpacing != requestedSpacing) {
            if (!binding.writeLineSpacing(recyclerView, requestedSpacing)) {
                syncLyricsRecyclerPositionMargins(recyclerView, previousSpacing);
                info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Could not configure official lyric line spacing; keeping plugin default");
                return;
            }
        }
        Integer appliedSpacing = binding.readLineSpacing(recyclerView);
        if (appliedSpacing == null || appliedSpacing != requestedSpacing) {
            syncLyricsRecyclerPositionMargins(recyclerView, previousSpacing);
            info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Could not configure official lyric line spacing; keeping plugin default");
            return;
        }
        int synchronizedChildren = synchronizeBoundLyricItemSpacing(
                recyclerView,
                previousSpacing,
                requestedSpacing);
        syncLyricsRecyclerPositionMargins(recyclerView, requestedSpacing);
        if (previousSpacing != requestedSpacing || synchronizedChildren > 0) {
            info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Configured official lyric line spacing, from=" + previousSpacing
                    + ", to=" + requestedSpacing
                    + ", layout=" + binding.layoutName
                    + ", synchronizedChildren=" + synchronizedChildren);
        }
    }

    private void configureOfficialLyricScaleOwnership(View recyclerView) {
        if (!ZhiBridgeRuntime.enabled()) return;
        rememberNativeLyricContentDefaults(recyclerView);
        if (recyclerView == null) {
            return;
        }
        OfficialLyricsRecyclerCompatibility.Binding binding =
                resolveOfficialLyricsRecyclerBinding(recyclerView);
        if (binding == null) {
            info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Official lyric inactive scale layout unavailable; keeping plugin scale");
            return;
        }
        float requestedScale = LockscreenIntegrationPolicy.officialInactiveRowScale(
                runtimeLyricUiConfig.scaleEnabled,
                runtimeLyricUiConfig.inactiveScalePercent);
        Float previousScaleValue = binding.readInactiveScale(recyclerView);
        if (previousScaleValue == null || Float.isNaN(previousScaleValue)) {
            info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Official lyric inactive scale field unavailable; keeping plugin scale");
            return;
        }
        float previousScale = previousScaleValue;
        // Keep the vendor RecyclerView as the only row-scale state machine. Its current-index
        // transaction atomically owns child attachment, animation cancellation, pivot preparation
        // and the active/inactive transform. The custom renderer only supplies pixels.
        boolean scaleChanged = Math.abs(previousScale - requestedScale) > 0.001f;
        if (scaleChanged) {
            if (!binding.writeInactiveScale(recyclerView, requestedScale)) {
                info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Could not configure official lyric inactive scale; keeping plugin default");
                return;
            }
            Float appliedScale = binding.readInactiveScale(recyclerView);
            if (appliedScale == null
                    || Float.isNaN(appliedScale)
                    || Math.abs(appliedScale - requestedScale) > 0.001f) {
                info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Could not configure official lyric inactive scale; keeping plugin default");
                return;
            }
        }
        int synchronizedChildren = scaleChanged
                ? synchronizeBoundLyricItemScales(recyclerView, requestedScale)
                : 0;
        synchronizeBoundLyricItemPivots(recyclerView);
        OfficialLyricMotionController.configureScroll(recyclerView,
                runtimeLyricUiConfig.motionMode, useLyricMotion(),
                () -> runtimeLyricUiConfig.maxRefreshRateHz);
        if (scaleChanged || synchronizedChildren > 0) {
            info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Configured official lyric scale ownership, from=" + previousScale
                    + ", to=" + requestedScale
                    + ", layout=" + binding.layoutName
                    + ", synchronizedChildren=" + synchronizedChildren);
        }
    }

    private OfficialLyricsRecyclerCompatibility.Binding resolveOfficialLyricsRecyclerBinding(
            View recyclerView) {
        if (recyclerView == null) {
            return null;
        }
        Class<?> recyclerClass = recyclerView.getClass();
        synchronized (officialLyricsRecyclerCompatibilityLock) {
            OfficialLyricsRecyclerCompatibility.Binding cached =
                    officialLyricsRecyclerBindings.get(recyclerClass);
            if (cached != null) {
                return cached;
            }
            if (unavailableOfficialLyricsRecyclerBindings.containsKey(recyclerClass)) {
                return null;
            }

            OfficialLyricsRecyclerCompatibility.Binding resolved =
                    OfficialLyricsRecyclerCompatibility.resolve(recyclerClass);
            String source = "verified fingerprint";
            if (resolved == null) {
                source = "DexKit semantics";
                try {
                    OfficialLyricsRecyclerDexKitResolver.Resolution resolution =
                            OfficialLyricsRecyclerDexKitResolver.resolve(recyclerView);
                    if (resolution != null) {
                        resolved = resolution.layout;
                        if (resolution.currentIndex != null) {
                            LYRICS_RECYCLER_FIELD_ACCESSOR.registerCurrentIndexField(
                                    recyclerClass,
                                    resolution.currentIndex);
                            infoAlways(BridgeDebugArea.RENDERER, BridgeEvents.RENDER_STATE_CHANGED,
                                    "Resolved official lyric current row field via DexKit semantics, field="
                                            + resolution.currentIndex.getName());
                        }
                    }
                } catch (Throwable t) {
                    error("Failed to resolve LyricsRecyclerView fields via DexKit", t);
                }
            }
            if (resolved == null) {
                unavailableOfficialLyricsRecyclerBindings.put(recyclerClass, Boolean.TRUE);
                info(BridgeDebugArea.AOD, BridgeEvents.SURFACE_STATE_CHANGED, "No unique safe LyricsRecyclerView field layout found; keeping plugin defaults");
                return null;
            }
            officialLyricsRecyclerBindings.put(recyclerClass, resolved);
            info(BridgeDebugArea.AOD, BridgeEvents.SURFACE_STATE_CHANGED, "Resolved LyricsRecyclerView fields via " + source
                    + ", layout=" + resolved.layoutName);
            return resolved;
        }
    }

    private static int synchronizeBoundLyricItemScales(
            View recyclerView,
            float inactiveScale) {
        if (!(recyclerView instanceof ViewGroup)) {
            return 0;
        }
        ViewGroup group = (ViewGroup) recyclerView;
        int officialIndex = readLyricsRecyclerCurrentIndex(recyclerView);
        LockscreenLyricsModule module = zhiInstance;
        WordLyricModel model = module == null ? null : module.currentWordLyricModel;
        boolean moduleOwnsScale = module != null && module.moduleOwnsOfficialRowScale();
        long position = module == null ? -1L : module.estimatePlaybackPositionMillis();
        boolean scrubNeutralized = module != null && module.isLyricScrubScaleNeutralized();
        int changed = 0;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            TextView lyricTextView = findFirstTextView(child, new int[]{0});
            View scaleView = lyricTextView == null ? child : lyricTextView;
            int adapterPosition = readRecyclerChildPosition(recyclerView, child);
            WordLine line = (moduleOwnsScale && model != null && adapterPosition >= 0)
                    ? model.lineAtOfficialDisplayIndex(adapterPosition)
                    : null;
            boolean expanded;
            if (moduleOwnsScale && line != null) {
                expanded = !scrubNeutralized
                        && module.isAdapterRowScaleExpanded(
                                recyclerView, model, line, adapterPosition, position);
            } else {
                expanded = adapterPosition >= 0 && adapterPosition == officialIndex;
            }
            float targetScale = expanded ? 1f : inactiveScale;
            if (line != null) {
                line.visualScale.reset(targetScale);
                line.visualScaleInitialized = true;
            }
            if (Math.abs(scaleView.getScaleX() - targetScale) > 0.001f) {
                scaleView.setScaleX(targetScale);
                changed++;
            }
            if (Math.abs(scaleView.getScaleY() - targetScale) > 0.001f) {
                scaleView.setScaleY(targetScale);
            }
        }
        return changed;
    }

    private static void synchronizeBoundLyricItemPivots(View recyclerView) {
        if (!(recyclerView instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) recyclerView;
        for (int i = 0; i < group.getChildCount(); i++) {
            TextView textView = findFirstTextView(group.getChildAt(i), new int[]{0});
            if (textView != null) {
                applyOfficialLyricScalePivot(textView);
            }
        }
    }

    private static TextView findFirstTextView(View view, int[] visited) {
        return OfficialLyricViewportSupport.findFirstTextView(view, visited);
    }

    private static void applyOfficialLyricScalePivot(TextView textView) {
        OfficialLyricViewportSupport.applyOfficialLyricScalePivot(
                textView, resolveOfficialLyricAlignment(textView));
    }

    private void loadPlayerAlignmentPreferences(SharedPreferences preferences) {
        perAppAlignmentEnabled = LyricUiSettings.perAppAlignmentEnabled(preferences);
        playerAlignmentByPackage.clear();
        if (preferences == null) {
            return;
        }
        String prefix = LyricUiSettings.alignmentKeyForPackage("");
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            String key = entry.getKey();
            if (!LyricUiSettings.isPlayerAlignmentKey(key) || !(entry.getValue() instanceof Number)) {
                continue;
            }
            String pkg = key.substring(prefix.length());
            int value = ((Number) entry.getValue()).intValue();
            if (!pkg.isEmpty()
                    && value >= LyricUiConfig.ALIGN_START
                    && value <= LyricUiConfig.ALIGN_DEFAULT) {
                playerAlignmentByPackage.put(pkg, value);
            }
        }
    }

    private int resolveEffectiveAlignment(int globalAlignment) {
        if (!perAppAlignmentEnabled) {
            return globalAlignment;
        }
        String pkg = !TextUtils.isEmpty(currentLyricProviderPackage)
                ? currentLyricProviderPackage
                : ZhiBridgeRuntime.currentPackage();
        if (TextUtils.isEmpty(pkg)) {
            return globalAlignment;
        }
        Integer override = playerAlignmentByPackage.get(pkg);
        return override == null ? globalAlignment : override;
    }

    private LyricUiConfig effectiveLyricUiConfig(LyricUiConfig base) {
        LyricUiConfig safe = base == null ? LyricUiConfig.defaults() : base;
        int effective = resolveEffectiveAlignment(safe.alignment);
        return effective == safe.alignment ? safe : safe.buildUpon().alignment(effective).build();
    }

    private void syncEffectiveAlignmentForCurrentPlayer() {
        LyricUiConfig effective = effectiveLyricUiConfig(lyricUiConfig);
        LyricUiConfig previous = runtimeLyricUiConfig;
        runtimeLyricUiConfig = effective;
        officialLyricTextRenderer.setConfig(effective);
        if (previous == null || previous.alignment != effective.alignment) {
            resetOfficialRowScaleState();
            redrawLyricRenderTargets(true, true);
        }
    }

    private void syncEffectiveAlignmentIfNeeded() {
        LyricUiConfig base = lyricUiConfig;
        int expected = resolveEffectiveAlignment(base == null ? LyricUiConfig.ALIGN_DEFAULT : base.alignment);
        if (runtimeLyricUiConfig == null
                || runtimeLyricUiConfig.alignment != expected
                || officialLyricTextRenderer.uiConfig.alignment != expected) {
            LyricUiConfig effective = effectiveLyricUiConfig(base);
            runtimeLyricUiConfig = effective;
            officialLyricTextRenderer.setConfig(effective);
        }
    }

    private static int resolveOfficialLyricAlignment(TextView textView) {
        View container = findContainingLyricsRecyclerView(textView);
        if (container instanceof LyricsViewportContainer) {
            return ((LyricsViewportContainer) container).resolveChildScaleAlignment(textView);
        }
        int configured = runtimeLyricUiConfig.alignment;
        if (configured != LyricUiConfig.ALIGN_DEFAULT) return configured;
        LockscreenLyricsModule module = zhiInstance;
        WordLyricModel model = module == null ? null : module.currentWordLyricModel;
        if (model == null || textView == null) return LyricUiConfig.ALIGN_CENTER;
        LyricTextMatch match = module.findLyricTextMatch(
                model, textView, module.normalizedTextOf(textView), module.estimatePlaybackPositionMillis());
        return LyricSecondaryLayoutPolicy.alignment(configured,
                match.line == null ? LyricUiConfig.ALIGN_CENTER : match.line.sourceAlignment);
    }

    private static final View.OnLayoutChangeListener
            OFFICIAL_LYRIC_SCALE_PIVOT_LAYOUT_LISTENER =
            (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                if (view instanceof TextView
                        && (right - left != oldRight - oldLeft
                        || bottom - top != oldBottom - oldTop)) {
                    applyOfficialLyricScalePivot((TextView) view);
                }
            };

    private final View.OnLayoutChangeListener
            LYRICS_RECYCLER_BOUNDS_LAYOUT_LISTENER =
            (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                boolean widthChanged = (right - left) != (oldRight - oldLeft);
                boolean heightChanged = (bottom - top) != (oldBottom - oldTop);
                if (widthChanged || heightChanged) {
                    syncLockscreenEntryDotsOverlayBounds(view);
                }
                if ((bottom - top) > 0 && (widthChanged || heightChanged)) {
                    if (immersiveControlsController.isVisualCurtainActiveForRecycler(view)) {
                        if (widthChanged) {
                            invalidateLyricsRecyclerDescendants(view);
                        }
                        return;
                    }
                    boolean consumedSettled =
                            immersiveControlsController.consumePendingSettledBlurSync(view);
                    if (widthChanged) {
                        invalidateLyricsRecyclerDescendants(view);
                        if (consumedSettled
                                && ZhiBridgeRuntime.enabled()
                                && currentWordLyricModel != null) {
                            officialLyricTextRenderer.syncViewportBlurForBoundsChange(
                                    view, true, currentWordLyricModel);
                        }
                    } else if (consumedSettled
                            && ZhiBridgeRuntime.enabled()
                            && currentWordLyricModel != null) {
                        officialLyricTextRenderer.syncViewportBlurForBoundsChange(
                                view, true, currentWordLyricModel);
                    } else if (immersiveControlsController.isLayoutAnimatingForRecycler(view)
                            && ZhiBridgeRuntime.enabled()
                            && currentWordLyricModel != null) {
                        officialLyricTextRenderer.syncViewportBlurForBoundsChange(
                                view, false, currentWordLyricModel);
                    } else {
                        invalidateLyricsRecyclerDescendants(view);
                    }
                }
            };

    private void scheduleSettledBlurFallback(View recycler, int pendingGen) {
        if (recycler == null || pendingGen <= 0) {
            return;
        }
        Integer alreadyScheduled = scheduledSettledBlurFallbackGen.get(recycler);
        if (alreadyScheduled != null && alreadyScheduled.intValue() == pendingGen) {
            return;
        }
        scheduledSettledBlurFallbackGen.put(recycler, pendingGen);
        WeakReference<View> recyclerRef = new WeakReference<>(recycler);
        Runnable runFallback = () -> {
            View target = recyclerRef.get();
            if (target == null) {
                return;
            }
            Integer currentScheduled = scheduledSettledBlurFallbackGen.get(target);
            if (currentScheduled != null && currentScheduled.intValue() == pendingGen) {
                scheduledSettledBlurFallbackGen.remove(target);
            }
            if (immersiveControlsController.consumePendingSettledBlurSyncIfGeneration(
                    target, pendingGen)
                    && ZhiBridgeRuntime.enabled()
                    && currentWordLyricModel != null) {
                officialLyricTextRenderer.syncViewportBlurForBoundsChange(
                        target, true, currentWordLyricModel);
            }
        };
        ViewTreeObserver vto = recycler.isAttachedToWindow() ? recycler.getViewTreeObserver() : null;
        if (vto != null && vto.isAlive()) {
            vto.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    View current = recyclerRef.get();
                    ViewTreeObserver liveVto =
                            current != null ? current.getViewTreeObserver() : null;
                    if (liveVto != null && liveVto.isAlive()) {
                        liveVto.removeOnPreDrawListener(this);
                    } else if (vto.isAlive()) {
                        vto.removeOnPreDrawListener(this);
                    }
                    runFallback.run();
                    return true;
                }
            });
        } else {
            recycler.post(runFallback);
        }
    }

    private static int synchronizeBoundLyricItemSpacing(
            View recyclerView, int previousSpacing, int requestedSpacing) {
        if (!(recyclerView instanceof ViewGroup) || previousSpacing == requestedSpacing) {
            return 0;
        }
        ViewGroup recyclerGroup = (ViewGroup) recyclerView;
        int synchronizedChildren = 0;
        for (int i = 0; i < recyclerGroup.getChildCount(); i++) {
            View child = recyclerGroup.getChildAt(i);
            ViewGroup.LayoutParams params = child.getLayoutParams();
            if (!(params instanceof ViewGroup.MarginLayoutParams)) {
                continue;
            }
            ViewGroup.MarginLayoutParams marginParams = (ViewGroup.MarginLayoutParams) params;
            if (marginParams.bottomMargin != previousSpacing) {
                continue;
            }
            marginParams.bottomMargin = requestedSpacing;
            child.setLayoutParams(marginParams);
            synchronizedChildren++;
        }
        return synchronizedChildren;
    }

    private static void prepareOfficialLyricTextView(TextView textView) {
        if (textView == null) {
            return;
        }
        // This method is also reached from the per-frame custom draw path. TextView's
        // height setters request a new layout even when the requested value is unchanged,
        // so keep this preparation idempotent to avoid remeasuring the whole shade on
        // every lyric frame.
        if (textView.getIncludeFontPadding()) {
            textView.setIncludeFontPadding(false);
        }
        if (textView.getMinHeight() != 0) {
            textView.setMinHeight(0);
        }
        if (textView.getMinimumHeight() != 0) {
            textView.setMinimumHeight(0);
        }
        View itemView = findLyricsRecyclerItemView(textView);
        if (itemView != null
                && itemView != textView
                && itemView.getMinimumHeight() != 0) {
            itemView.setMinimumHeight(0);
        }
    }

    private static void clearFocusedOfficialLyricViewEffects(TextView textView) {
        applyFocusedOfficialLyricViewEffects(textView, false, false);
    }

    private static void applyFocusedOfficialLyricViewEffects(
            TextView textView,
            boolean inactiveBlur) {
        applyFocusedOfficialLyricViewEffects(textView, inactiveBlur, inactiveBlur);
    }

    private static void applyFocusedOfficialLyricViewEffects(
            TextView textView,
            boolean inactiveBlur,
            boolean keepZeroBlurEffect) {
        applyFocusedOfficialLyricViewEffects(
                textView,
                inactiveBlur ? runtimeLyricUiConfig.blurRadiusTenthsPx / 10f : 0f,
                keepZeroBlurEffect);
    }

    private static void applyFocusedOfficialLyricViewEffects(
            TextView textView,
            float inactiveBlurRadius,
            boolean keepZeroBlurEffect) {
        OfficialLyricViewportSupport.applyFocusedOfficialLyricViewEffects(
                textView, inactiveBlurRadius, keepZeroBlurEffect, ZhiBridgeRuntime.enabled());
    }

    private static void clearViewVisualEffects(View view) {
        OfficialLyricViewportSupport.clearViewVisualEffects(view, ZhiBridgeRuntime.enabled());
    }

    private static void applyViewVisualEffects(View view, boolean inactiveBlur) {
        applyViewVisualEffects(view, inactiveBlur, inactiveBlur);
    }

    private static void applyViewVisualEffects(
            View view,
            boolean inactiveBlur,
            boolean keepZeroBlurEffect) {
        applyViewVisualEffects(
                view,
                inactiveBlur ? runtimeLyricUiConfig.blurRadiusTenthsPx / 10f : 0f,
                keepZeroBlurEffect);
    }

    private static void applyViewVisualEffects(
            View view,
            float inactiveBlurRadius,
            boolean keepZeroBlurEffect) {
        OfficialLyricViewportSupport.applyViewVisualEffects(
                view, inactiveBlurRadius, keepZeroBlurEffect, ZhiBridgeRuntime.enabled());
    }

    private static int computeItemViewTargetHeight(
            TextView textView,
            View itemView,
            int safeHeight,
            boolean allowZero) {
        return OfficialLyricViewportSupport.computeItemViewTargetHeight(
                textView, itemView, safeHeight, allowZero);
    }

    private static boolean setOfficialLyricSlotHeight(TextView textView, int height) {
        return OfficialLyricViewportSupport.setOfficialLyricSlotHeight(textView, height, false);
    }

    private static boolean setOfficialLyricSlotHeight(
            TextView textView,
            int height,
            boolean allowZero) {
        return OfficialLyricViewportSupport.setOfficialLyricSlotHeight(textView, height, allowZero);
    }

    private static boolean setViewHeight(View view, int height) {
        return OfficialLyricViewportSupport.setViewHeight(view, height);
    }

    private boolean isRememberedActiveTextView(TextView target) {
        synchronized (activeLyricTextViewsLock) {
            for (int i = activeLyricTextViews.size() - 1; i >= 0; i--) {
                TextView textView = activeLyricTextViews.get(i).get();
                if (textView == null) {
                    activeLyricTextViews.remove(i);
                } else if (textView == target) {
                    return true;
                }
            }
        }
        return false;
    }

    private void rememberActiveTextViewReference(TextView textView) {
        rememberLyricRootView(textView);
        synchronized (activeLyricTextViewsLock) {
            for (int i = activeLyricTextViews.size() - 1; i >= 0; i--) {
                TextView existing = activeLyricTextViews.get(i).get();
                if (existing == null) {
                    activeLyricTextViews.remove(i);
                } else if (existing == textView) {
                    return;
                }
            }
            if (activeLyricTextViews.size() >= 8) {
                activeLyricTextViews.remove(0);
            }
            activeLyricTextViews.add(new WeakReference<>(textView));
        }
    }

    private void rememberActiveRendererTextView(TextView textView) {
        if (textView == null) {
            return;
        }
        if (activeRendererTextView.get() != textView) {
            activeRendererTextView = new WeakReference<>(textView);
        }
        View recycler = findContainingLyricsRecyclerView(textView);
        if (recycler != null) {
            synchronized (activeRendererTargetsLock) {
                activeRendererTargetsByRecycler.put(recycler, new WeakReference<>(textView));
            }
        }
    }

    private void forgetActiveRendererTarget(TextView textView) {
        if (textView == null) {
            return;
        }
        if (activeRendererTextView.get() == textView) {
            activeRendererTextView = new WeakReference<>(null);
        }
        synchronized (activeRendererTargetsLock) {
            java.util.Iterator<Map.Entry<View, WeakReference<TextView>>> iterator =
                    activeRendererTargetsByRecycler.entrySet().iterator();
            while (iterator.hasNext()) {
                WeakReference<TextView> reference = iterator.next().getValue();
                if (reference == null || reference.get() == null || reference.get() == textView) {
                    iterator.remove();
                }
            }
        }
    }

    private void forgetActiveRendererTarget(View recycler) {
        if (recycler == null) {
            return;
        }
        TextView removed = null;
        synchronized (activeRendererTargetsLock) {
            WeakReference<TextView> reference = activeRendererTargetsByRecycler.remove(recycler);
            removed = reference == null ? null : reference.get();
        }
        if (removed != null && activeRendererTextView.get() == removed) {
            activeRendererTextView = new WeakReference<>(null);
        }
    }

    private ArrayList<TextView> snapshotActiveRendererTargets() {
        ArrayList<TextView> targets = new ArrayList<>(4);
        synchronized (activeRendererTargetsLock) {
            java.util.Iterator<Map.Entry<View, WeakReference<TextView>>> iterator =
                    activeRendererTargetsByRecycler.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<View, WeakReference<TextView>> entry = iterator.next();
                View recycler = entry.getKey();
                WeakReference<TextView> reference = entry.getValue();
                TextView textView = reference == null ? null : reference.get();
                if (recycler == null
                        || textView == null
                        || !recycler.isAttachedToWindow()
                        || !textView.isAttachedToWindow()
                        || findContainingLyricsRecyclerView(textView) != recycler) {
                    iterator.remove();
                    continue;
                }
                targets.add(textView);
            }
        }
        return targets;
    }

    private void clearActiveRendererTargets() {
        activeRendererTextView = new WeakReference<>(null);
        synchronized (activeRendererTargetsLock) {
            activeRendererTargetsByRecycler.clear();
        }
    }

    private void rememberLyricRootView(TextView textView) {
        if (textView == null) {
            return;
        }
        View root = textView.getRootView();
        if (root == null) {
            return;
        }
        synchronized (lyricRootViewsLock) {
            for (int i = lyricRootViews.size() - 1; i >= 0; i--) {
                View existing = lyricRootViews.get(i).get();
                if (existing == null) {
                    lyricRootViews.remove(i);
                } else if (existing == root) {
                    return;
                }
            }
            if (lyricRootViews.size() >= 4) {
                lyricRootViews.remove(0);
            }
            lyricRootViews.add(new WeakReference<>(root));
        }
    }

    private void scheduleActiveLyricRefresh(TextView textView, long delayMillis) {
        scheduleActiveLyricRefresh(textView, delayMillis, null);
    }

    private void scheduleActiveLyricRefresh(
            TextView textView,
            long delayMillis,
            WordLine currentLine) {
        if (textView == null) {
            return;
        }
        if (activeLyricUpdatePosted || !systemUiLyricModeKeepAwakeActive) {
            return;
        }
        activeLyricUpdatePosted = true;
        long resolvedDelayMillis = resolveActiveLyricRefreshDelay(delayMillis, currentLine);
        if (resolvedDelayMillis <= ACTIVE_LYRIC_FRAME_DELAY_MS
                && !isAodLowFrameRateLyricMode()
                && textView.isAttachedToWindow()) {
            activeLyricRefreshAnchor = textView;
            lyricFrameScheduler.post(activeLyricRefreshRunnable);
        } else {
            activeLyricRefreshAnchor = null;
            mainHandler.postDelayed(
                    activeLyricRefreshRunnable,
                    Math.max(16L, Math.min(resolvedDelayMillis, 600L)));
        }
    }

    private void scheduleActiveLyricRefresh(long delayMillis) {
        scheduleActiveLyricRefresh(delayMillis, null);
    }

    private void scheduleActiveLyricRefresh(long delayMillis, WordLine currentLine) {
        if (activeLyricUpdatePosted || !systemUiLyricModeKeepAwakeActive) {
            return;
        }
        activeLyricUpdatePosted = true;
        activeLyricRefreshAnchor = null;
        long resolvedDelayMillis = resolveActiveLyricRefreshDelay(delayMillis, currentLine);
        mainHandler.postDelayed(
                activeLyricRefreshRunnable,
                Math.max(16L, Math.min(resolvedDelayMillis, 600L)));
    }

    private void cancelActiveLyricRefreshCallbacks(boolean ignoredCancelVisibilityRecovery) {
        lyricFrameScheduler.cancel(activeLyricRefreshRunnable);
        mainHandler.removeCallbacks(activeLyricRefreshRunnable);
        View anchor = activeLyricRefreshAnchor;
        if (anchor != null) {
            anchor.removeCallbacks(activeLyricRefreshRunnable);
        }
        activeLyricRefreshAnchor = null;
        activeLyricUpdatePosted = false;
    }

    private void scheduleLyricSurfaceReactivation(String reason) {
        if (systemUiLyricModeKeepAwakeActive
                || (currentWordLyricModel == null && !systemUiHasOfficialLyric
                && !lockscreenTrackLoadingPolicy.isLoading() && pendingEntryDotsHandoffModel == null)) {
            return;
        }
        cancelLyricSurfaceReactivationCallbacks();
        lyricSurfaceReactivationPending = true;
        int generation = lyricSurfaceReactivationGeneration;
        for (int i = 0; i < LYRIC_VISIBILITY_RECOVERY_DELAYS_MS.length; i++) {
            Runnable callback = new LyricSurfaceReactivationTask(
                    generation,
                    reason,
                    i == LYRIC_VISIBILITY_RECOVERY_DELAYS_MS.length - 1);
            synchronized (lyricSurfaceReactivationCallbacksLock) {
                lyricSurfaceReactivationCallbacks.add(callback);
            }
            mainHandler.postDelayed(callback, LYRIC_VISIBILITY_RECOVERY_DELAYS_MS[i]);
        }
    }

    private void cancelLyricSurfaceReactivationCallbacks() {
        lyricSurfaceReactivationGeneration++;
        synchronized (lyricSurfaceReactivationCallbacksLock) {
            for (Runnable callback : lyricSurfaceReactivationCallbacks) {
                mainHandler.removeCallbacks(callback);
            }
            lyricSurfaceReactivationCallbacks.clear();
        }
        lyricSurfaceReactivationPending = false;
        clearLyricSurfaceProvisionalDraw();
    }

    private void clearLyricSurfaceProvisionalDraw() {
        lyricSurfaceProvisionalDrawUntilElapsedMs = 0L;
        lyricSurfaceProvisionalRecyclerView = new WeakReference<>(null);
    }

    private boolean isProvisionalLyricSurfaceDraw(View recycler) {
        if (recycler == null
                || recycler != lyricSurfaceProvisionalRecyclerView.get()
                || SystemClock.elapsedRealtime() >= lyricSurfaceProvisionalDrawUntilElapsedMs) {
            return false;
        }
        return recycler.isAttachedToWindow() && recycler.getVisibility() == View.VISIBLE;
    }

    private final class LyricSurfaceReactivationTask implements Runnable {
        private final int generation;
        private final String reason;
        private final boolean finalPass;

        LyricSurfaceReactivationTask(int generation, String reason, boolean finalPass) {
            this.generation = generation;
            this.reason = reason;
            this.finalPass = finalPass;
        }

        @Override
        public void run() {
            synchronized (lyricSurfaceReactivationCallbacksLock) {
                lyricSurfaceReactivationCallbacks.remove(this);
            }
            if (generation != lyricSurfaceReactivationGeneration) {
                return;
            }
            if (hasStableActiveLyricRefreshSurface()) {
                activateSystemUiLyricModeFromSurface(reason + " delayed");
                return;
            }
            TextView visibleLyricTextView = findVisibleLyricTextViewForSurfaceReactivation();
            View recycler = findContainingLyricsRecyclerView(visibleLyricTextView);
            if (activateSystemUiLyricModeFromVisibleTextView(
                    visibleLyricTextView,
                    recycler,
                    reason + " delayed visible lyric TextView")) {
                return;
            }
            if (finalPass && generation == lyricSurfaceReactivationGeneration) {
                lyricSurfaceReactivationPending = false;
                clearLyricSurfaceProvisionalDraw();
            }
        }
    }

    private TextView findVisibleLyricTextViewForSurfaceReactivation() {
        WordLyricModel model = currentWordLyricModel;
        if (model == null) {
            return null;
        }
        ArrayList<TextView> candidates = new ArrayList<>(4);
        int[] visited = {0};
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler == null
                    || recycler.getVisibility() != View.VISIBLE
                    || recycler.getAlpha() <= 0.05f) {
                continue;
            }
            collectVisibleLyricTextViews(recycler, model, "", candidates, visited);
            if (!candidates.isEmpty()) {
                return candidates.get(0);
            }
        }
        return null;
    }

    private long resolveActiveLyricRefreshDelay(long delayMillis, WordLine currentLine) {
        long boundedDelayMillis = Math.max(16L, Math.min(delayMillis, 600L));
        if (lastPlaybackIsPlaying && isAodLowFrameRateLyricMode()) {
            return Math.max(boundedDelayMillis, AOD_ACTIVE_LYRIC_REFRESH_DELAY_MS);
        }
        if (lastPlaybackIsPlaying
                && boundedDelayMillis <= ACTIVE_LYRIC_FRAME_DELAY_MS
                && !requiresDisplayRateActiveLyricRefresh(currentLine)) {
            return ACTIVE_LYRIC_STATIC_FRAME_DELAY_MS;
        }
        return boundedDelayMillis;
    }







    private boolean requiresDisplayRateActiveLyricRefresh(WordLine currentLine) {
        WordLyricModel currentModel = currentWordLyricModel;
        long currentPosition = estimatePlaybackPositionMillis();
        WordLine activeDots = LyricWaitingDotsPolicy.activeWaitingDotsLine(
                currentModel, currentPosition);
        if (isAnimatedIntroRow(currentModel, activeDots, currentPosition)) {
            return true;
        }
        if (currentModel != null && currentModel.overlapIndexAt(currentPosition) >= 0) {
            return true;
        }
        WordLine line = currentLine;
        if (line == null) {
            WordLyricModel model = currentWordLyricModel;
            if (model == null) {
                return false;
            }
            long position = estimatePlaybackPositionMillis();
            line = resolvePlaybackActiveLyricLine(model, position);
            if (line == null && position >= 0L) {
                line = model.lineAt(model.displayIndexAt(position));
            }
            if (line == null && position < 0L) {
                line = model.findLineAtTime(activeLyricLineTimeMs);
            }
        }
        if (line == null) {
            return false;
        }
        if (line.isWaitingDots) {
            return isAnimatedIntroRow(currentModel, line, currentPosition);
        }
        if (line.timingMode != LyricTimingMode.LINE_TIMED
                || lyricUiLineTimedProgressEnabled) {
            return true;
        }
        return lyricUiInactiveBlurEnabled;
    }

    private boolean isAnimatedIntroRow(WordLyricModel model, WordLine line, long position) {
        boolean waitingMotion = LyricMotionPolicy.fullMotion(runtimeLyricUiConfig.motionMode)
                && useLyricMotion()
                && android.animation.ValueAnimator.areAnimatorsEnabled();
        return LyricWaitingDotsPolicy.shouldAnimate(
                line, position, isSecondaryPlaybackAdvancing(), waitingMotion);
    }

    private void refreshActiveLyricTextView() {
        long performanceStartedAt = performanceSampler.begin();
        try {
            runActiveLyricRefresh();
        } finally {
            performanceSampler.end(
                    BridgePerformanceSampler.Metric.ACTIVE_REFRESH,
                    performanceStartedAt);
        }
    }

    private volatile WordLine lastInvalidatedOverlapLine;

    private void invalidateOverlappingSinger(WordLyricModel model, long position) {
        WordLine incoming = model.lineAt(model.overlapIndexAt(position));
        WordLine previous = lastInvalidatedOverlapLine;
        lastInvalidatedOverlapLine = incoming;
        if (incoming == null && previous == null) return;
        for (TextView target : snapshotActiveTextViews()) {
            if (!isEffectivelyVisible(target)) continue;
            LyricTextMatch match = findLyricTextMatch(
                    model, target, normalizedTextOf(target), position);
            if ((incoming != null && (match.line == incoming || match.translationLine == incoming))
                    || (previous != null && previous != incoming
                            && (match.line == previous || match.translationLine == previous))) {
                requestLyricAnimationFrame(target);
            }
        }
    }

    private WordLine resolveIntroRefreshTargetLine(WordLyricModel model, WordLine waitingLine,
            TextView target, long position) {
        if (model == null || waitingLine == null || target == null) {
            return null;
        }
        if (!LyricWaitingDotsPolicy.isWaitingDotsText(target.getText())) {
            return null;
        }
        int adapterPosition = findValidLyricsRecyclerAdapterPosition(target, model);
        WordLine indexedLine = model.lineAtAdapterIndexMatchingText(adapterPosition, "");
        if (indexedLine == waitingLine) {
            return waitingLine;
        }
        if (!hasStrictOfficialAdapterSlot(model, adapterPosition)) {
            LyricTextMatch match = findLyricTextMatch(model, target, "", position);
            if (match.line == waitingLine) {
                return waitingLine;
            }
        }
        return null;
    }

    private void runActiveLyricRefresh() {
        if (!systemUiLyricModeKeepAwakeActive) {
            return;
        }
        if (!hasActiveLyricRefreshSurface()) {
            if (!retainLyricModeForTransientSurfaceMiss("active refresh surface miss")) {
                deactivateSystemUiLyricModeAfterSurfaceHidden();
            }
            return;
        }
        WordLyricModel model = currentWordLyricModel;
        if (model == null) {
            updateScreenTimeoutWakeLock(currentApplicationContext());
            return;
        }

        long position = estimatePlaybackPositionMillis();
        invalidateOverlappingSinger(model, position);
        if (hasDynamicRowLayoutMismatch(model, position)) {
            requestSecondaryLyricLayoutRefresh();
        }
        WordLine waitingLine = LyricWaitingDotsPolicy.activeWaitingDotsLine(model, position);
        WordLine line = waitingLine != null ? waitingLine : resolvePlaybackActiveLyricLine(model, position);
        if (line == null && position >= 0L) {
            line = model.lineAt(model.displayIndexAt(position));
        }
        if (line == null && position < 0L) {
            line = model.findLineAtTime(activeLyricLineTimeMs);
        }
        if (line == null) {
            return;
        }
        TextView directTarget = null;
        WordLine directLine = null;
        int directTargetsUpdated = 0;
        for (TextView target : snapshotActiveRendererTargets()) {
            if (!isEffectivelyVisible(target)) {
                continue;
            }
            WordLine targetLine = waitingLine != null
                    ? resolveIntroRefreshTargetLine(model, waitingLine, target, position)
                    : resolveRecyclerVisualActiveLyricLine(model, position, target);
            if (targetLine == null
                    || (waitingLine == null
                    && !WordLyricRenderSupport.matchesWordLineText(targetLine, normalizedTextOf(target)))) {
                continue;
            }
            requestLyricAnimationFrame(target);
            if (directTarget == null) {
                directTarget = target;
                directLine = targetLine;
            }
            directTargetsUpdated++;
        }
        if (directTargetsUpdated > 0 && directTarget != null) {
            if (directLine != null) {
                line = directLine;
            }
            activeLyricLine = line.normalizedText;
            activeLyricLineTimeMs = line.timeMillis;
            activeRendererWordLine = line;
            scheduleActiveLyricRefresh(
                    directTarget,
                    lastPlaybackIsPlaying ? ACTIVE_LYRIC_FRAME_DELAY_MS : 500L,
                    line);
            return;
        }

        activeLyricLine = line.normalizedText;
        activeLyricLineTimeMs = line.timeMillis;

        ArrayList<TextView> candidates = activeLyricRefreshCandidates;
        candidates.clear();
        collectActiveTextViews(candidates);
        boolean hasSearchRoot = hasActiveLyricRefreshSurface();
        int rememberedCandidateCount = candidates.size();
        int effectivelyVisibleCandidateCount = countEffectivelyVisibleLyricCandidates(candidates);
        if (LockscreenIntegrationPolicy.shouldSearchAttachedRecyclerForLyricCandidates(
                rememberedCandidateCount,
                effectivelyVisibleCandidateCount)
                && hasSearchRoot) {
            // During SystemUI cross-fades the old row views can stay attached while their
            // ancestor is transparent. A non-empty weak-reference cache must not prevent us
            // from discovering the replacement RecyclerView's already-bound rows.
            mergeVisibleLyricTextViewsFromRoots(candidates, model, activeLyricLine);
            if (candidates.size() > rememberedCandidateCount
                    && isLyricLayoutDiagnosticsEnabled()) {
                info(BridgeDebugArea.AOD, BridgeEvents.SURFACE_STATE_CHANGED, "Recovered lyric candidates from attached RecyclerView"
                        + " | remembered=" + rememberedCandidateCount
                        + ", visibleRemembered=" + effectivelyVisibleCandidateCount
                        + ", discovered=" + (candidates.size() - rememberedCandidateCount));
            }
        }
        if (candidates.isEmpty() && !hasSearchRoot) {
            return;
        }

        int attached = 0;
        int visible = 0;
        int updated = 0;
        for (TextView textView : candidates) {
            if (!textView.isAttachedToWindow()) {
                continue;
            }
            attached++;
            if (!isEffectivelyVisible(textView)) {
                continue;
            }
            visible++;
            CharSequence currentText = textView.getText();
            if (currentText == null) {
                continue;
            }
            String normalized = normalizedTextOf(textView);
            if (!LyricWaitingDotsPolicy.isWaitingDotsText(currentText)
                    && !normalized.equals(activeLyricLine)
                    && !model.hasRenderableText(normalized)) {
                continue;
            }
            LyricTextMatch match = findLyricTextMatch(model, textView, normalized, position);
            if (!WordLyricRenderSupport.sameWordLine(match.line, line)
                    && !WordLyricRenderSupport.sameWordLine(match.translationLine, line)) {
                continue;
            }

            requestLyricAnimationFrame(textView);
            rememberActiveRendererTextView(textView);
            activeRendererWordLine = line;
            updated++;
        }

        boolean settleWindowActive = isLyricRecyclerSettleWindowActive();
        if (updated == 0 && visible > 0 && !settleWindowActive) {
            updated = invalidateRenderableVisibleLyricTextViews(candidates, model, position);
        }
        maybeLogActiveRefresh(position, line.text, candidates.size(), attached, visible, updated);
        long nextDelay = !lastPlaybackIsPlaying
                ? 500L
                : updated > 0
                ? ACTIVE_LYRIC_FRAME_DELAY_MS
                : ACTIVE_LYRIC_RETRY_DELAY_MS;
        TextView nextAnchor = activeRendererTextView.get();
        if (nextAnchor == null
                || !nextAnchor.isAttachedToWindow()
                || !isEffectivelyVisible(nextAnchor)) {
            nextAnchor = firstActiveLyricTextView();
        }
        if (nextAnchor != null) {
            scheduleActiveLyricRefresh(nextAnchor, nextDelay, line);
        } else if (hasSearchRoot) {
            scheduleActiveLyricRefresh(nextDelay, line);
        }
    }

    private static int countEffectivelyVisibleLyricCandidates(
            ArrayList<TextView> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return 0;
        }
        int visible = 0;
        for (TextView candidate : candidates) {
            if (isEffectivelyVisible(candidate)) {
                visible++;
            }
        }
        return visible;
    }

    private int invalidateRenderableVisibleLyricTextViews(
            ArrayList<TextView> candidates, WordLyricModel model, long position) {
        if (candidates == null || model == null) {
            return 0;
        }
        int updated = 0;
        for (TextView textView : candidates) {
            if (textView == null
                    || !textView.isAttachedToWindow()
                    || !isEffectivelyVisible(textView)) {
                continue;
            }
            CharSequence currentText = textView.getText();
            if (currentText == null || currentText.length() == 0 || currentText.length() > lyricTextLengthLimit()) {
                continue;
            }
            String normalized = normalizedTextOf(textView);
            if (!model.hasRenderableText(normalized)) {
                continue;
            }
            LyricTextMatch match = findLyricTextMatch(model, textView, normalized, position);
            WordLine visibleLine = match.line != null ? match.line : match.translationLine;
            if (visibleLine == null) {
                continue;
            }
            requestLyricAnimationFrame(textView);
            rememberActiveTextViewReference(textView);
            if (updated == 0) {
                rememberActiveRendererTextView(textView);
                activeRendererWordLine = visibleLine;
            }
            updated++;
        }
        return updated;
    }

    private ArrayList<TextView> snapshotActiveTextViews() {
        ArrayList<TextView> result = new ArrayList<>();
        collectActiveTextViews(result);
        return result;
    }

    private void collectActiveTextViews(ArrayList<TextView> result) {
        if (result == null) {
            return;
        }
        synchronized (activeLyricTextViewsLock) {
            for (int i = activeLyricTextViews.size() - 1; i >= 0; i--) {
                TextView textView = activeLyricTextViews.get(i).get();
                if (textView == null
                        || !textView.isAttachedToWindow()
                        || !isInLyricsRecyclerView(textView)) {
                    activeLyricTextViews.remove(i);
                } else {
                    result.add(textView);
                }
            }
        }
    }

    private boolean hasAttachedLyricsRecyclerView() {
        synchronized (lyricsRecyclerViewsLock) {
            for (int i = lyricsRecyclerViews.size() - 1; i >= 0; i--) {
                View recycler = lyricsRecyclerViews.get(i).get();
                if (recycler == null) {
                    lyricsRecyclerViews.remove(i);
                } else if (recycler.isAttachedToWindow()) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean hasStableActiveLyricRefreshSurface() {
        synchronized (lyricsRecyclerViewsLock) {
            for (int i = lyricsRecyclerViews.size() - 1; i >= 0; i--) {
                View recycler = lyricsRecyclerViews.get(i).get();
                if (recycler == null) {
                    lyricsRecyclerViews.remove(i);
                } else if (recycler.isAttachedToWindow()
                        && recycler.getVisibility() == View.VISIBLE
                        && recycler.isShown()) {
                    // Alpha, translation, and size are intentionally ignored here. An attached
                    // AOD lyric surface is valid before its first visible frame is committed.
                    return true;
                }
            }
        }
        // Some island transitions render the replacement lyric child before the old container's
        // visibility state has settled. A confirmed visible lyric row is a lyric-local fallback.
        return firstActiveLyricTextView() != null;
    }

    private boolean hasEffectivelyVisibleLyricSurface(View excluding) {
        synchronized (lyricsRecyclerViewsLock) {
            for (int i = lyricsRecyclerViews.size() - 1; i >= 0; i--) {
                View recycler = lyricsRecyclerViews.get(i).get();
                if (recycler == null) {
                    lyricsRecyclerViews.remove(i);
                    continue;
                }
                // During onDetachedFromWindow, the callback's subtree can still report attached.
                View ancestor = recycler;
                boolean excluded = false;
                for (int depth = 0; ancestor != null && depth < 32; depth++) {
                    if (ancestor == excluding) {
                        excluded = true;
                        break;
                    }
                    ancestor = ancestor.getParent() instanceof View ? (View) ancestor.getParent() : null;
                }
                if (!excluded && recycler.getWindowVisibility() == View.VISIBLE
                        && isEffectivelyVisible(recycler)) return true;
            }
        }
        return false;
    }

    private void pauseLyricWakeTransitionIfHidden(View excluding) {
        if ((!officialLyricTextRenderer.wakeTransition.isArmed()
                && !officialLyricTextRenderer.wakeTransition.isRunning())
                || hasEffectivelyVisibleLyricSurface(excluding)) return;
        officialLyricTextRenderer.wakeTransition.sample(SystemClock.elapsedRealtime(), false,
                runtimeLyricUiConfig.motionMode != LyricUiConfig.MOTION_OFF
                        && android.animation.ValueAnimator.areAnimatorsEnabled());
    }

    private void observeLyricWakeSurfaceVisibility(View recycler) {
        ViewTreeObserver observer = recycler.getViewTreeObserver();
        if (!observer.isAlive()) return;
        synchronized (lyricsRecyclerViewsLock) {
            LyricWakeSurfaceObserver previous = lyricWakeSurfaceObservers.get(recycler);
            if (previous != null && previous.observer.get() == observer) return;
            if (previous != null) {
                previous.remove();
                // Attach may merge an unattached observer's listeners into the window observer.
                observer.removeOnPreDrawListener(previous);
            }
            LyricWakeSurfaceObserver listener = new LyricWakeSurfaceObserver(recycler, observer);
            lyricWakeSurfaceObservers.put(recycler, listener);
            observer.addOnPreDrawListener(listener);
        }
    }

    private void forgetLyricWakeSurfaceVisibility(View recycler) {
        synchronized (lyricsRecyclerViewsLock) {
            LyricWakeSurfaceObserver listener = lyricWakeSurfaceObservers.remove(recycler);
            if (listener != null) listener.remove();
        }
    }

    private final class LyricWakeSurfaceObserver implements ViewTreeObserver.OnPreDrawListener {
        final WeakReference<View> recycler;
        final WeakReference<ViewTreeObserver> observer;
        boolean wasVisible;

        LyricWakeSurfaceObserver(View recycler, ViewTreeObserver observer) {
            this.recycler = new WeakReference<>(recycler);
            this.observer = new WeakReference<>(observer);
        }

        void remove() {
            ViewTreeObserver current = observer.get();
            if (current != null && current.isAlive()) current.removeOnPreDrawListener(this);
        }

        @Override
        public boolean onPreDraw() {
            View surface = recycler.get();
            if (surface == null) {
                remove();
                return true;
            }
            if (!officialLyricTextRenderer.wakeTransition.isArmed()
                    && !officialLyricTextRenderer.wakeTransition.isRunning()) {
                wasVisible = false;
                return true;
            }
            boolean visible = surface.getWindowVisibility() == View.VISIBLE
                    && isEffectivelyVisible(surface);
            if (visible && !wasVisible) {
                // Alpha animations can reuse a hidden holder's display list. Invalidate once
                // when its surface becomes visible; hidden surfaces never request a frame here.
                invalidateLyricsRecyclerDescendants(surface);
            } else if (!visible && wasVisible) {
                pauseLyricWakeTransitionIfHidden(null);
            }
            wasVisible = visible;
            return true;
        }
    }

    private boolean hasActiveLyricRefreshSurface() {
        if (hasStableActiveLyricRefreshSurface()) {
            return true;
        }
        View recycler = lyricSurfaceProvisionalRecyclerView.get();
        return recycler != null
                && recycler.isAttachedToWindow()
                && recycler.getVisibility() == View.VISIBLE
                && SystemClock.elapsedRealtime() < lyricSurfaceProvisionalDrawUntilElapsedMs;
    }

    private boolean isRememberedLyricsRecyclerView(View candidate) {
        if (candidate == null) {
            return false;
        }
        synchronized (lyricsRecyclerViewsLock) {
            for (int i = lyricsRecyclerViews.size() - 1; i >= 0; i--) {
                View recycler = lyricsRecyclerViews.get(i).get();
                if (recycler == null) {
                    lyricsRecyclerViews.remove(i);
                } else if (recycler == candidate) {
                    return true;
                }
            }
        }
        return false;
    }

    private ArrayList<View> snapshotLyricRootViews() {
        ArrayList<View> result = new ArrayList<>();
        synchronized (lyricRootViewsLock) {
            for (int i = lyricRootViews.size() - 1; i >= 0; i--) {
                View root = lyricRootViews.get(i).get();
                if (root == null) {
                    lyricRootViews.remove(i);
                } else {
                    result.add(root);
                }
            }
        }
        return result;
    }

    private ArrayList<View> snapshotLyricsRecyclerViews() {
        ArrayList<View> result = new ArrayList<>();
        synchronized (lyricsRecyclerViewsLock) {
            for (int i = lyricsRecyclerViews.size() - 1; i >= 0; i--) {
                View recycler = lyricsRecyclerViews.get(i).get();
                if (recycler == null) {
                    lyricsRecyclerViews.remove(i);
                } else if (recycler.isAttachedToWindow()) {
                    result.add(recycler);
                }
            }
        }
        return result;
    }

    private TextView firstActiveLyricTextView() {
        synchronized (activeLyricTextViewsLock) {
            for (int i = activeLyricTextViews.size() - 1; i >= 0; i--) {
                TextView textView = activeLyricTextViews.get(i).get();
                if (textView == null
                        || !textView.isAttachedToWindow()
                        || !isInLyricsRecyclerView(textView)) {
                    activeLyricTextViews.remove(i);
                } else if (isEffectivelyVisible(textView)) {
                    return textView;
                }
            }
        }
        return null;
    }

    private void mergeVisibleLyricTextViewsFromRoots(
            ArrayList<TextView> candidates, WordLyricModel model, String normalizedLine) {
        if (model == null) {
            return;
        }

        ArrayList<View> roots = new ArrayList<>();
        for (TextView textView : candidates) {
            View recycler = findContainingLyricsRecyclerView(textView);
            if (recycler != null && recycler.isAttachedToWindow() && !containsView(roots, recycler)) {
                roots.add(recycler);
            }
        }
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler != null && recycler.isAttachedToWindow() && !containsView(roots, recycler)) {
                roots.add(recycler);
            }
        }

        for (View root : roots) {
            collectVisibleLyricTextViews(root, model, normalizedLine, candidates, new int[]{0});
        }
    }

    private void collectVisibleLyricTextViews(
            View view, WordLyricModel model, String normalizedLine, ArrayList<TextView> candidates, int[] visited) {
        if (view == null || visited[0]++ > 220 || view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0.05f) {
            return;
        }

        if (view instanceof TextView && isEffectivelyVisible(view)) {
            TextView textView = (TextView) view;
            CharSequence text = textView.getText();
            String normalized = text == null ? "" : normalizedTextOf(textView);
            if (text != null
                    && text.length() <= lyricTextLengthLimit()
                    && isInLyricsRecyclerView(textView)
                    && (normalized.equals(normalizedLine) || model.hasRenderableText(normalized))
                    && !containsTextView(candidates, textView)) {
                candidates.add(textView);
                rememberActiveTextViewReference(textView);
            }
        }

        if (!(view instanceof ViewGroup)) {
            return;
        }
        ViewGroup viewGroup = (ViewGroup) view;
        for (int i = 0; i < viewGroup.getChildCount(); i++) {
            collectVisibleLyricTextViews(viewGroup.getChildAt(i), model, normalizedLine, candidates, visited);
        }
    }

    private static boolean isEffectivelyVisible(View view) {
        return OfficialLyricViewportSupport.isEffectivelyVisible(view);
    }

    private static boolean isInLyricsRecyclerView(TextView textView) {
        return findLyricsRecyclerMatch(textView) != null;
    }

    private static boolean containsTextView(ArrayList<TextView> textViews, TextView target) {
        for (TextView textView : textViews) {
            if (textView == target) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsView(ArrayList<View> views, View target) {
        for (View view : views) {
            if (view == target) {
                return true;
            }
        }
        return false;
    }

    private static String describeViewForLog(View view) {
        return OfficialLyricViewportSupport.describeViewForLog(view);
    }

    private static String describeLayoutParamsForLog(View view) {
        return OfficialLyricViewportSupport.describeLayoutParamsForLog(view);
    }

    private static void tryInvokeOneArgByName(Object target, String methodName, Object arg) {
        OfficialLyricViewportSupport.tryInvokeOneArgByName(target, methodName, arg);
    }

    static Method resolveCachedNoArgMethod(Class<?> clazz, String methodName) {
        return OfficialLyricViewportSupport.resolveCachedNoArgMethod(clazz, methodName);
    }

    static Method resolveCachedTwoIntMethod(Class<?> clazz, String methodName) {
        return OfficialLyricViewportSupport.resolveCachedTwoIntMethod(clazz, methodName);
    }

    static Field resolveCachedField(Class<?> clazz, String fieldName) {
        return OfficialLyricViewportSupport.resolveCachedField(clazz, fieldName);
    }

    private static void tryInvokeNoArgByName(Object target, String methodName) {
        OfficialLyricViewportSupport.tryInvokeNoArgByName(target, methodName);
    }

    private static Object invokeNoArgByName(Object target, String methodName) {
        return OfficialLyricViewportSupport.invokeNoArgByName(target, methodName);
    }

    private static boolean invokeTwoIntByName(
            Object target,
            String methodName,
            int first,
            int second) {
        return OfficialLyricViewportSupport.invokeTwoIntByName(target, methodName, first, second);
    }

    private static boolean isBooleanParameter(Class<?> type) {
        return type == boolean.class || type == Boolean.class;
    }

    private static Method findMethod(
            Class<?> clazz, String methodName, Class<?>... parameterTypes) throws NoSuchMethodException {
        return OfficialLyricViewportSupport.findMethod(clazz, methodName, parameterTypes);
    }

    private static int readIntField(Object target, String fieldName, int defaultValue) {
        return OfficialLyricViewportSupport.readIntField(target, fieldName, defaultValue);
    }

    private static int readLyricsRecyclerCurrentIndex(Object recycler) {
        return LYRICS_RECYCLER_FIELD_ACCESSOR.readCurrentIndex(recycler, -1);
    }

    private static boolean writeLyricsRecyclerCurrentIndex(Object recycler, int index) {
        return LYRICS_RECYCLER_FIELD_ACCESSOR.writeCurrentIndex(recycler, index);
    }

    private static long readLongField(Object target, String fieldName, long defaultValue) {
        return OfficialLyricViewportSupport.readLongField(target, fieldName, defaultValue);
    }

    private static float readFloatField(Object target, String fieldName, float defaultValue) {
        return OfficialLyricViewportSupport.readFloatField(target, fieldName, defaultValue);
    }

    private static boolean readBooleanField(Object target, String fieldName, boolean defaultValue) {
        return OfficialLyricViewportSupport.readBooleanField(target, fieldName, defaultValue);
    }

    private static Object readFieldValue(Object target, String fieldName) {
        return OfficialLyricViewportSupport.readFieldValue(target, fieldName);
    }

    @SuppressLint({"PrivateApi", "DiscouragedPrivateApi"})
    private static Context currentApplicationContext() {
        try {
            Class<?> activityThreadClass = Class.forName("android.app.ActivityThread");
            Method currentApplication = activityThreadClass.getDeclaredMethod("currentApplication");
            currentApplication.setAccessible(true);
            Object application = currentApplication.invoke(null);
            if (application instanceof Context) {
                Context context = ((Context) application).getApplicationContext();
                return context == null ? (Context) application : context;
            }
        } catch (Throwable ignored) {
            // Some early package-ready callbacks run before ActivityThread exposes the app context.
        }
        return null;
    }

    private static Context applicationContextOf(Context context) {
        if (context == null) {
            return null;
        }
        Context appContext = context.getApplicationContext();
        return appContext == null ? context : appContext;
    }

    private void ensureScreenTimeoutReceiver(Context context) {
        if (context == null || screenTimeoutReceiverRegistered) {
            return;
        }
        synchronized (this) {
            if (screenTimeoutReceiverRegistered) {
                return;
            }
            Context appContext = context.getApplicationContext();
            if (appContext == null) {
                appContext = context;
            }
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context receiverContext, Intent intent) {
                    if (intent == null) {
                        return;
                    }
                    String action = intent.getAction();
                    boolean anyBackground = runtimeAppearanceSettings.anyBackgroundEnabled();
                    boolean lyricActive = ZhiBridgeRuntime.active();
                    if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                        if (anyBackground) {
                            backgroundHost.stateChanged();
                        }
                        immersiveControlsController.onScreenOff();
                        notificationCapsuleController.onScreenOff();
                        screenTimeoutPausedByScreenOff = true;
                        screenTimeoutPausedByUserPresent = false;
                        screenTurnedOffForLockState = true;
                        invalidateScreenTimeoutKeyguardCache();
                        resetScreenTimeoutKeepAwakeWindow();
                        if (!lyricActive) {
                            releaseScreenTimeoutWakeLock("inactive");
                            return;
                        }
                        setAodLowFrameRateLyricMode(true);
                        reconcileWaitingDotsOnScreenStateChange(true);
                        beginScreenStateLyricSettleWindow();
                        releaseScreenTimeoutWakeLock("screen off");
                        maybeLogScreenTimeout("Paused screen timeout keep-awake after screen off", true);
                        infoAlways(BridgeDebugArea.PLAYER_SPECIAL, BridgeEvents.TRANSLATION_ACTION_REBIND,
                                "Keyguard locked screen off, requesting rebind for " + currentTranslationPreferencePackage());
                        requestOplusTranslationActionRebind(currentTranslationPreferencePackage());
                        // Keyguard may become locked slightly after SCREEN_OFF; re-run once so the
                        // gate is evaluated against the settled lock state.
                        mainHandler.postDelayed(() -> {
                            if (ZhiBridgeRuntime.active() && isDeviceKeyguardLocked(receiverContext)) {
                                requestOplusTranslationActionRebind(currentTranslationPreferencePackage());
                            }
                        }, 600L);
                        return;
                    }
                    if (Intent.ACTION_SCREEN_ON.equals(action)) {
                        if (anyBackground) {
                            backgroundHost.stateChanged();
                        }
                        boolean wasPausedByScreenOff = screenTimeoutPausedByScreenOff;
                        screenTimeoutPausedByScreenOff = false;
                        screenTimeoutPausedByUserPresent = false;
                        invalidateScreenTimeoutKeyguardCache();
                        notifyImmersiveWakeFromAodOrScreenOn(receiverContext);
                        if (!lyricActive) {
                            if (!isDeviceKeyguardLocked(receiverContext)) {
                                screenTurnedOffForLockState = false;
                            }
                            releaseScreenTimeoutWakeLock("inactive");
                            return;
                        }
                        setAodLowFrameRateLyricMode(false);
                        reconcileWaitingDotsOnScreenStateChange(false);
                        beginScreenStateLyricSettleWindow();
                        if (wasPausedByScreenOff) {
                            maybeLogScreenTimeout("Resumed screen timeout keep-awake after screen on", true);
                        }
                        updateScreenTimeoutWakeLock(receiverContext);
                        // Check if device is actually locked (handles delay-lock window where screen was turned on before keyguard locked)
                        if (!isDeviceKeyguardLocked(receiverContext)) {
                            screenTurnedOffForLockState = false;
                            restoreOriginalPkgActionsRules();
                            requestOplusTranslationActionRebind(currentTranslationPreferencePackage());
                        }
                        return;
                    }
                    if (Intent.ACTION_USER_PRESENT.equals(action)) {
                        invalidateScreenTimeoutKeyguardCache();
                        resetScreenTimeoutKeepAwakeWindow();
                        screenTimeoutPausedByUserPresent = true;
                        releaseScreenTimeoutWakeLock("user present");
                        screenTurnedOffForLockState = false;
                        immersiveControlsController.onUserPresent();
                        notificationCapsuleController.onUserPresent();
                        if (!lyricActive) {
                            return;
                        }
                        setAodLowFrameRateLyricMode(false);
                        scheduleScreenTimeoutUserPresentRecheck(receiverContext);
                        maybeLogScreenTimeout(
                                "Paused screen timeout keep-awake pending keyguard recheck",
                                true);
                        restoreOriginalPkgActionsRules();
                        infoAlways(BridgeDebugArea.PLAYER_SPECIAL, BridgeEvents.TRANSLATION_ACTION_REBIND,
                                "Keyguard unlocked user present, requesting rebind for " + currentTranslationPreferencePackage());
                        requestOplusTranslationActionRebind(currentTranslationPreferencePackage());
                        return;
                    }
                }
            };
            try {
                IntentFilter filter = new IntentFilter();
                filter.addAction(Intent.ACTION_SCREEN_OFF);
                filter.addAction(Intent.ACTION_SCREEN_ON);
                filter.addAction(Intent.ACTION_USER_PRESENT);
                if (Build.VERSION.SDK_INT >= 33) {
                    appContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
                } else {
                    appContext.registerReceiver(receiver, filter);
                }
                screenTimeoutReceiver = receiver;
                screenTimeoutReceiverRegistered = true;
                info(BridgeDebugArea.MEDIA, BridgeEvents.SESSION_REDUCED, "Registered SystemUI screen timeout receiver");
            } catch (Throwable t) {
                error("Failed to register SystemUI screen timeout receiver", t);
            }
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void ensureLyricUiSettingsReceiver(Context context) {
        if (context == null) return;
        ensureScreenTimeoutReceiver(context);
        LyriconPlayerRegistry.refresh(context);
        if (lyricUiSettingsReceiverRegistered) return;
        synchronized (this) {
            if (lyricUiSettingsReceiverRegistered) return;
            Context appContext = context.getApplicationContext();
            if (appContext == null) appContext = context;
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context receiverContext, Intent intent) {
                    if (intent == null) return;
                    if (LyricUiSettings.ACTION_STYLE_CHANGED.equals(intent.getAction())) {
                        handleLyricUiStyleSettingsChanged(receiverContext, intent);
                    } else if (LyricUiSettings.ACTION_PLAYER_TRANSLATION_SETTINGS_CHANGED.equals(
                            intent.getAction())) {
                        handlePlayerTranslationSettingsChanged(receiverContext, intent);
                    } else if (LyricUiSettings.ACTION_REQUEST_MEDIA_SNAPSHOT.equals(
                            intent.getAction())) {
                        sendMediaSnapshotResult(intent);
                    } else if (LyricUiSettings.ACTION_REQUEST_MODULE_STATUS.equals(
                            intent.getAction())) {
                        handleModuleStatusRequest(intent);
                    } else if (LyricUiSettings.ACTION_CONTENT_CLEANUP_CHANGED.equals(
                            intent.getAction())) {
                        handleLyricContentCleanupChanged(receiverContext, intent);
                    } else if (LyricUiSettings.ACTION_DEBUG_SETTINGS_CHANGED.equals(
                            intent.getAction())) {
                        handleBridgeDebugSettingsChanged(receiverContext, intent);
                    } else if (LyricUiSettings.ACTION_RESTART_SYSTEM_UI.equals(
                            intent.getAction())) {
                        handleSystemUiRestartRequest(intent);
                    }
                }
            };
            try {
                IntentFilter filter = new IntentFilter(LyricUiSettings.ACTION_STYLE_CHANGED);
                filter.addAction(LyricUiSettings.ACTION_PLAYER_TRANSLATION_SETTINGS_CHANGED);
                filter.addAction(LyricUiSettings.ACTION_REQUEST_MEDIA_SNAPSHOT);
                filter.addAction(LyricUiSettings.ACTION_REQUEST_MODULE_STATUS);
                filter.addAction(LyricUiSettings.ACTION_CONTENT_CLEANUP_CHANGED);
                filter.addAction(LyricUiSettings.ACTION_DEBUG_SETTINGS_CHANGED);
                filter.addAction(LyricUiSettings.ACTION_RESTART_SYSTEM_UI);
                if (Build.VERSION.SDK_INT >= 33) {
                    appContext.registerReceiver(
                            receiver,
                            filter,
                            LyricUiSettings.CHANGE_SETTINGS_PERMISSION,
                            mainHandler,
                            Context.RECEIVER_EXPORTED);
                } else {
                    appContext.registerReceiver(
                            receiver,
                            filter,
                            LyricUiSettings.CHANGE_SETTINGS_PERMISSION,
                            mainHandler);
                }
                lyricUiSettingsReceiver = receiver;
                lyricUiSettingsReceiverRegistered = true;
                infoAlways(BridgeDebugArea.BOOTSTRAP, BridgeEvents.SYSTEMUI_BOOTSTRAP, "Registered protected SystemUI lyric settings receiver");
                LyriconPlayerRegistry.refresh(appContext);
            } catch (Throwable t) {
                error("Failed to register protected SystemUI lyric settings receiver", t);
            }
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")




    private void syncDeclaredTranslationTogglePackages() {
        providerDeclaredTranslationTogglePackages.clear();
        providerDeclaredTranslationTogglePackages.addAll(
                LyriconPlayerRegistry.extraHistoryPackages());
    }

    /**
     * Restarts only the main SystemUI process after the protected settings broadcast has been
     * delivered.  The settings app cannot kill another UID directly, so the request is handled
     * here while running inside SystemUI.  Sub-processes keep running; the persistent main
     * process is the one that owns the lock-screen surface and will be restarted by the system.
     */
    @SuppressWarnings("deprecation")
    private void handleSystemUiRestartRequest(Intent intent) {
        if (!SYSTEMUI_PACKAGE.equals(logProcessName)) {
            return;
        }
        ResultReceiver receiver = intent == null
                ? null
                : intent.getParcelableExtra(
                LyricUiSettings.EXTRA_SYSTEM_UI_RESTART_RESULT_RECEIVER);
        if (receiver != null) {
            Bundle result = new Bundle();
            result.putLong(
                    LyricUiSettings.RESULT_SYSTEM_UI_RESTART_REQUEST_ID,
                    intent.getLongExtra(
                            LyricUiSettings.EXTRA_SYSTEM_UI_RESTART_REQUEST_ID,
                            -1L));
            result.putBoolean(LyricUiSettings.RESULT_SYSTEM_UI_RESTART_ACCEPTED, true);
            try {
                receiver.send(
                        LyricUiSettings.RESULT_SYSTEM_UI_RESTART_ACKNOWLEDGED,
                        result);
            } catch (Throwable throwable) {
                warn(
                        LyricLogFormatter.Area.SETTINGS,
                        "systemui-restart-ack-failed",
                        "Could not acknowledge SystemUI restart request"
                                + " | error=" + throwable.getClass().getSimpleName());
            }
        }
        mainHandler.postDelayed(() -> {
            try {
                android.os.Process.killProcess(android.os.Process.myPid());
            } catch (Throwable throwable) {
                error("Failed to restart SystemUI process", throwable);
            }
        }, 120L);
    }

    @SuppressWarnings("deprecation")
    private void handleModuleStatusRequest(Intent intent) {
        if (!SYSTEMUI_PACKAGE.equals(logProcessName)) {
            return;
        }
        ResultReceiver receiver = intent == null
                ? null
                : intent.getParcelableExtra(LyricUiSettings.EXTRA_RESULT_RECEIVER);
        if (receiver == null) return;
        Bundle result = new Bundle();
        result.putInt(LyricUiSettings.RESULT_MODULE_VERSION_CODE, BuildConfig.VERSION_CODE);
        result.putString(LyricUiSettings.RESULT_PROCESS, logProcessName);
        result.putLong(LyricUiSettings.RESULT_MODULE_TIMESTAMP, System.currentTimeMillis());
        StructuredBridgeLog.config().putStatus(result);
        try {
            receiver.send(0, result);
        } catch (Throwable throwable) {
            warn(
                    LyricLogFormatter.Area.SETTINGS,
                    "module-status-reply-failed",
                    "Could not answer module status request"
                            + " | error=" + throwable.getClass().getSimpleName());
        }
    }

    @SuppressWarnings("deprecation")
    private void sendMediaSnapshotResult(Intent intent) {
        ResultReceiver receiver = intent.getParcelableExtra(LyricUiSettings.EXTRA_RESULT_RECEIVER);
        if (receiver == null) return;
        Bundle result = new Bundle();
        result.putString(LyricUiSettings.RESULT_TITLE, lastSystemUiSongName);
        result.putString(LyricUiSettings.RESULT_ARTIST, lastSystemUiArtistName);
        result.putString(LyricUiSettings.RESULT_ALBUM, lastSystemUiAlbumName);
        boolean snapshotMatchesCurrent = TextUtils.equals(
                WordLyricRenderSupport.normalizeLine(currentCleanupSnapshotTitle),
                WordLyricRenderSupport.normalizeLine(lastSystemUiSongName))
                && (TextUtils.isEmpty(currentCleanupSnapshotArtist)
                || TextUtils.isEmpty(lastSystemUiArtistName)
                || TextUtils.equals(
                WordLyricRenderSupport.normalizeLine(currentCleanupSnapshotArtist),
                WordLyricRenderSupport.normalizeLine(lastSystemUiArtistName)));
        result.putString(
                LyricUiSettings.RESULT_TRACK_KEY,
                snapshotMatchesCurrent ? currentCleanupSnapshotTrackKey : "");
        result.putString(
                LyricUiSettings.RESULT_RAW_LYRIC,
                snapshotMatchesCurrent
                        ? LyricOpeningCleanup.previewTimedText(currentCleanupSnapshotRawLyric)
                        : "");
        receiver.send(0, result);
    }

    private void scheduleScreenTimeoutUserPresentRecheck(Context context) {
        if (screenTimeoutUserPresentRecheckPosted) {
            return;
        }
        screenTimeoutUserPresentRecheckPosted = true;
        Context appContext = applicationContextOf(context);
        mainHandler.postDelayed(() -> {
            screenTimeoutUserPresentRecheckPosted = false;
            recheckScreenTimeoutAfterUserPresent(appContext);
        }, SCREEN_TIMEOUT_USER_PRESENT_RECHECK_DELAY_MS);
    }

    private void recheckScreenTimeoutAfterUserPresent(Context context) {
        if (!screenTimeoutPausedByUserPresent) {
            updateScreenTimeoutWakeLock(context);
            return;
        }
        if (screenTimeoutPausedByScreenOff) {
            return;
        }
        if (isKeyguardShowingForScreenTimeout(context)) {
            screenTimeoutPausedByUserPresent = false;
            maybeLogScreenTimeout(
                    "Resumed screen timeout keep-awake after keyguard remained visible",
                    true);
            updateScreenTimeoutWakeLock(context);
            return;
        }
        deactivateSystemUiLyricModeAfterSurfaceHidden();
        releaseScreenTimeoutWakeLock("keyguard dismissed");
        maybeLogScreenTimeout("Stopped screen timeout keep-awake after keyguard dismissed", true);
    }

    private void updateScreenTimeoutWakeLock(Context context) {
        if (!hasScreenTimeoutWakeLockBaseConditions(context)) {
            resetScreenTimeoutKeepAwakeWindow();
            maybeLogScreenTimeoutSkip(context);
            releaseScreenTimeoutWakeLock("conditions changed");
            return;
        }
        if (!ensureScreenTimeoutKeepAwakeWindowActive()) {
            maybeLogScreenTimeout("Skip screen timeout wake lock: custom timeout elapsed", false);
            releaseScreenTimeoutWakeLock("custom timeout elapsed");
            return;
        }
        if (context == null) {
            return;
        }
        ensureScreenTimeoutReceiver(context);
        try {
            Context appContext = context.getApplicationContext();
            if (appContext == null) {
                appContext = context;
            }
            PowerManager powerManager = screenTimeoutPowerManager;
            if (powerManager == null) {
                powerManager =
                        (PowerManager) appContext.getSystemService(Context.POWER_SERVICE);
                if (powerManager == null) {
                    return;
                }
                screenTimeoutPowerManager = powerManager;
            }
            if (!powerManager.isInteractive()) {
                releaseScreenTimeoutWakeLock("screen not interactive");
                return;
            }
            PowerManager.WakeLock wakeLock = screenTimeoutWakeLock;
            if (wakeLock == null) {
                wakeLock = powerManager.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK,
                        TAG + ":ScreenTimeout");
                wakeLock.setReferenceCounted(false);
                screenTimeoutWakeLock = wakeLock;
            }
            boolean wasHeld = wakeLock.isHeld();
            long leaseMs = screenTimeoutWakeLockLeaseMs();
            if (!wasHeld) {
                wakeLock.acquire(leaseMs);
            }
            if (!wasHeld) {
                maybeLogScreenTimeout(
                        "Acquired bright screen timeout wake lock lease="
                                + leaseMs + "ms",
                        true);
                pulseScreenTimeoutUserActivity(powerManager, true);
            }
            scheduleScreenTimeoutUserActivityPulse();
        } catch (Throwable t) {
            error("Failed to update screen timeout wake lock", t);
        }
    }

    private boolean shouldHoldScreenTimeoutWakeLock(Context context) {
        return hasScreenTimeoutWakeLockBaseConditions(context)
                && isScreenTimeoutKeepAwakeWindowActive();
    }

    private boolean hasScreenTimeoutWakeLockBaseConditions(Context context) {
        return ZhiBridgeRuntime.enabled() && screenTimeoutSmartEnabled
                && systemUiLyricModeKeepAwakeActive
                && !screenTimeoutPausedByScreenOff
                && !screenTimeoutPausedByUserPresent
                && hasSupportedSystemUiPlayer()
                && lastPlaybackIsPlaying
                && hasScreenTimeoutLyricEvidence()
                && isKeyguardShowingForScreenTimeout(context)
                && isScreenInteractiveForWakeLock();
    }

    private boolean ensureScreenTimeoutKeepAwakeWindowActive() {
        long customDurationMs = screenTimeoutCustomDurationMs();
        if (customDurationMs <= 0L) {
            resetScreenTimeoutKeepAwakeWindow();
            return true;
        }
        long now = SystemClock.elapsedRealtime();
        long until = screenTimeoutKeepAwakeUntilElapsedMs;
        if (until <= 0L) {
            screenTimeoutKeepAwakeUntilElapsedMs = now + customDurationMs;
            maybeLogScreenTimeout(
                    "Started custom screen timeout window duration=" + customDurationMs + "ms",
                    true);
            return true;
        }
        return now <= until;
    }

    private boolean isScreenTimeoutKeepAwakeWindowActive() {
        if (screenTimeoutCustomDurationMs() <= 0L) {
            return true;
        }
        long until = screenTimeoutKeepAwakeUntilElapsedMs;
        return until > 0L && SystemClock.elapsedRealtime() <= until;
    }

    private long screenTimeoutCustomDurationMs() {
        int seconds = LyricUiSettings.sanitizeScreenTimeoutSeconds(screenTimeoutCustomSeconds);
        return seconds <= 0 ? 0L : seconds * 1000L;
    }

    private long screenTimeoutWakeLockLeaseMs() {
        long customDurationMs = screenTimeoutCustomDurationMs();
        if (customDurationMs <= 0L) {
            return SCREEN_TIMEOUT_WAKE_LOCK_LEASE_MS;
        }
        long remainingMs = screenTimeoutKeepAwakeUntilElapsedMs - SystemClock.elapsedRealtime();
        if (remainingMs <= 0L) {
            return 1L;
        }
        return Math.min(SCREEN_TIMEOUT_WAKE_LOCK_LEASE_MS, Math.max(1L, remainingMs));
    }

    private void resetScreenTimeoutKeepAwakeWindow() {
        screenTimeoutKeepAwakeUntilElapsedMs = 0L;
    }

    private boolean hasSupportedSystemUiPlayer() {
        return lastSystemUiPackageSupported
                || (!TextUtils.isEmpty(currentLyricProviderPackage)
                && isCurrentLyricProviderPackage(currentLyricProviderPackage));
    }

    private boolean hasScreenTimeoutLyricEvidence() {
        return hasRecentVisibleOfficialLyricTextView()
                || hasRecentScreenTimeoutLyricModelEvidence();
    }

    private boolean hasRecentVisibleOfficialLyricTextView() {
        long lastVisibleAt = lastVisibleOfficialLyricTextViewAt;
        if (lastVisibleAt <= 0L) {
            return false;
        }
        long age = SystemClock.elapsedRealtime() - lastVisibleAt;
        return age >= 0L && age <= SCREEN_TIMEOUT_VISIBLE_LYRIC_VIEW_MAX_AGE_MS;
    }

    private boolean hasRecentScreenTimeoutLyricModelEvidence() {
        long until = screenTimeoutLyricEvidenceGraceUntilElapsedMs;
        return until > 0L && SystemClock.elapsedRealtime() <= until;
    }

    private void markScreenTimeoutLyricModelEvidence() {
        screenTimeoutLyricEvidenceGraceUntilElapsedMs =
                SystemClock.elapsedRealtime() + SCREEN_TIMEOUT_MODEL_EVIDENCE_GRACE_MS;
    }

    private void clearScreenTimeoutLyricEvidence() {
        lastVisibleOfficialLyricTextViewAt = 0L;
        screenTimeoutLyricEvidenceGraceUntilElapsedMs = 0L;
        resetScreenTimeoutKeepAwakeWindow();
    }

    private void invalidateScreenTimeoutKeyguardCache() {
        screenTimeoutKeyguardCacheUntilElapsedMs = 0L;
    }

    private boolean isScreenInteractiveForWakeLock() {
        PowerManager powerManager = screenTimeoutPowerManager;
        return powerManager == null || powerManager.isInteractive();
    }

    private boolean isDeviceKeyguardLocked(Context context) {
        Context appContext = applicationContextOf(context);
        if (appContext != null) {
            try {
                KeyguardManager keyguardManager = screenTimeoutKeyguardManager;
                if (keyguardManager == null) {
                    keyguardManager =
                            (KeyguardManager) appContext.getSystemService(Context.KEYGUARD_SERVICE);
                    screenTimeoutKeyguardManager = keyguardManager;
                }
                if (keyguardManager != null) {
                    return keyguardManager.isKeyguardLocked();
                }
            } catch (Throwable ignored) {
            }
        }
        return screenTurnedOffForLockState;
    }

    private boolean isKeyguardShowingForScreenTimeout(Context context) {
        long now = SystemClock.elapsedRealtime();
        if (now <= screenTimeoutKeyguardCacheUntilElapsedMs) {
            return screenTimeoutKeyguardLockedCached;
        }
        Context appContext = applicationContextOf(context);
        if (appContext == null) {
            return false;
        }
        try {
            KeyguardManager keyguardManager = screenTimeoutKeyguardManager;
            if (keyguardManager == null) {
                keyguardManager =
                        (KeyguardManager) appContext.getSystemService(Context.KEYGUARD_SERVICE);
                screenTimeoutKeyguardManager = keyguardManager;
            }
            boolean locked = keyguardManager != null && keyguardManager.isKeyguardLocked();
            screenTimeoutKeyguardLockedCached = locked;
            screenTimeoutKeyguardCacheUntilElapsedMs =
                    now + SCREEN_TIMEOUT_KEYGUARD_STATE_CACHE_MS;
            return locked;
        } catch (Throwable t) {
            invalidateScreenTimeoutKeyguardCache();
            maybeLogScreenTimeout("Skip screen timeout wake lock: failed to read keyguard state", false);
            return false;
        }
    }

    private void maybeLogScreenTimeoutSkip(Context context) {
        if (!systemUiLyricModeKeepAwakeActive) {
            return;
        }
        maybeLogScreenTimeout("Skip screen timeout wake lock: screenOff=" + screenTimeoutPausedByScreenOff
                + ", enabled=" + screenTimeoutSmartEnabled
                + ", userPresent=" + screenTimeoutPausedByUserPresent
                + ", supportedPlayer=" + hasSupportedSystemUiPlayer()
                + ", playing=" + lastPlaybackIsPlaying
                + ", hasModel=" + (currentWordLyricModel != null)
                + ", hasOfficialLyric=" + systemUiHasOfficialLyric
                + ", recentOfficialView=" + hasRecentVisibleOfficialLyricTextView()
                + ", modelGrace=" + hasRecentScreenTimeoutLyricModelEvidence()
                + ", customSeconds=" + screenTimeoutCustomSeconds
                + ", customWindowActive=" + isScreenTimeoutKeepAwakeWindowActive()
                + ", keyguardShowing=" + isKeyguardShowingForScreenTimeout(context)
                + ", interactive=" + isScreenInteractiveForWakeLock(), false);
    }

    private void releaseScreenTimeoutWakeLock(String reason) {
        stopScreenTimeoutUserActivityPulse();
        PowerManager.WakeLock wakeLock = screenTimeoutWakeLock;
        if (wakeLock == null) {
            return;
        }
        try {
            if (wakeLock.isHeld()) {
                wakeLock.release();
                maybeLogScreenTimeout("Released screen timeout wake lock: " + reason, true);
            }
        } catch (Throwable t) {
            error("Failed to release screen timeout wake lock", t);
        }
    }

    private void scheduleScreenTimeoutUserActivityPulse() {
        if (screenTimeoutUserActivityPulsePosted) {
            return;
        }
        screenTimeoutUserActivityPulsePosted = true;
        mainHandler.postDelayed(
                screenTimeoutUserActivityPulse,
                nextScreenTimeoutUserActivityPulseDelayMs());
    }

    private void stopScreenTimeoutUserActivityPulse() {
        if (!screenTimeoutUserActivityPulsePosted) {
            return;
        }
        mainHandler.removeCallbacks(screenTimeoutUserActivityPulse);
        screenTimeoutUserActivityPulsePosted = false;
    }

    private void renewScreenTimeoutWakeLockLease(PowerManager powerManager) {
        if (powerManager == null) {
            return;
        }
        PowerManager.WakeLock wakeLock = screenTimeoutWakeLock;
        if (wakeLock == null) {
            return;
        }
        try {
            boolean wasHeld = wakeLock.isHeld();
            long leaseMs = screenTimeoutWakeLockLeaseMs();
            wakeLock.acquire(leaseMs);
            if (!wasHeld) {
                maybeLogScreenTimeout(
                        "Re-acquired bright screen timeout wake lock lease="
                                + leaseMs + "ms",
                        true);
            }
        } catch (Throwable t) {
            error("Failed to renew screen timeout wake lock lease", t);
        }
    }

    private long nextScreenTimeoutUserActivityPulseDelayMs() {
        long customDurationMs = screenTimeoutCustomDurationMs();
        if (customDurationMs <= 0L) {
            return SCREEN_TIMEOUT_USER_ACTIVITY_INTERVAL_MS;
        }
        long remainingMs = screenTimeoutKeepAwakeUntilElapsedMs - SystemClock.elapsedRealtime();
        if (remainingMs <= 0L) {
            return 1L;
        }
        return Math.min(SCREEN_TIMEOUT_USER_ACTIVITY_INTERVAL_MS, Math.max(1L, remainingMs));
    }

    @SuppressLint("DiscouragedPrivateApi")
    private void pulseScreenTimeoutUserActivity(PowerManager powerManager, boolean forceLog) {
        if (powerManager == null) {
            return;
        }
        long uptime = SystemClock.uptimeMillis();
        Throwable firstFailure = null;
        try {
            Method userActivity = PowerManager.class.getDeclaredMethod(
                    "userActivity",
                    long.class,
                    int.class,
                    int.class);
            userActivity.setAccessible(true);
            userActivity.invoke(powerManager, uptime, 0, 1);
            maybeLogScreenTimeout("Pulsed screen timeout user activity without changing lights", forceLog);
            return;
        } catch (NoSuchMethodException ignored) {
            // Fall through to older framework signature.
        } catch (Throwable t) {
            firstFailure = t;
        }
        try {
            Method userActivity = PowerManager.class.getDeclaredMethod(
                    "userActivity",
                    long.class,
                    boolean.class);
            userActivity.setAccessible(true);
            userActivity.invoke(powerManager, uptime, true);
            maybeLogScreenTimeout("Pulsed screen timeout user activity without changing lights", forceLog);
        } catch (Throwable t) {
            if (!screenTimeoutUserActivityFailureLogged) {
                screenTimeoutUserActivityFailureLogged = true;
                if (firstFailure != null) {
                    error("Failed to pulse screen timeout user activity via int signature", firstFailure);
                }
                error("Failed to pulse screen timeout user activity", t);
            }
        }
    }

    private void maybeLogScreenTimeout(String message, boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - lastScreenTimeoutLogAt < 2_000L) {
            return;
        }
        lastScreenTimeoutLogAt = now;
        info(BridgeDebugArea.MEDIA, BridgeEvents.SESSION_REDUCED, message);
    }

    private static boolean hasCustomAction(PlaybackState state, String actionId) {
        if (state == null || TextUtils.isEmpty(actionId)) {
            return false;
        }
        List<PlaybackState.CustomAction> actions = state.getCustomActions();
        if (actions == null) {
            return false;
        }
        for (PlaybackState.CustomAction action : actions) {
            if (action != null && actionId.equals(action.getAction())) {
                return true;
            }
        }
        return false;
    }

    @SuppressLint("WrongConstant")
    private static MediaMetadata buildMetadataWithLyricInfoPreservingArtwork(
            MediaMetadata base,
            String lyricInfo,
            String trackTitle,
            String trackArtist) {
        MediaMetadata.Builder builder = new MediaMetadata.Builder(base);
        copyMediaMetadataArtwork(base, builder);
        return builder
                .putString(OPLUS_LYRIC_INFO_KEY, nullToEmpty(lyricInfo))
                .build();
    }

    private static void copyMediaMetadataArtwork(
            MediaMetadata source,
            MediaMetadata.Builder target) {
        if (source == null || target == null) {
            return;
        }
        boolean hasArtworkUri = false;
        String[] uriKeys = {
                MediaMetadata.METADATA_KEY_ART_URI,
                MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI
        };
        for (String key : uriKeys) {
            if (!TextUtils.isEmpty(source.getString(key))) {
                hasArtworkUri = true;
                break;
            }
        }
        String[] bitmapKeys = {
                MediaMetadata.METADATA_KEY_ART,
                MediaMetadata.METADATA_KEY_ALBUM_ART,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON
        };
        for (String key : bitmapKeys) {
            Bitmap bitmap = source.getBitmap(key);
            if (bitmap != null) {
                if (hasArtworkUri && bitmap.getWidth() <= 1 && bitmap.getHeight() <= 1) {
                    target.putBitmap(key, null);
                } else {
                    target.putBitmap(key, bitmap);
                }
            }
        }
        for (String key : uriKeys) {
            String uri = source.getString(key);
            if (!TextUtils.isEmpty(uri)) {
                target.putString(key, uri);
            }
        }
    }

    @SuppressLint("WrongConstant")
    private static MediaMetadata buildMetadataWithStableSystemUiIdentity(
            MediaMetadata base,
            String title,
            String artist) {
        return new MediaMetadata.Builder(base)
                .putString(MediaMetadata.METADATA_KEY_TITLE, nullToEmpty(title))
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, nullToEmpty(title))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, nullToEmpty(artist))
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, nullToEmpty(artist))
                .build();
    }

    @SuppressLint("WrongConstant")
    private static MediaMetadata buildMetadataWithFallbackTitle(
            MediaMetadata base,
            String fallbackTitle) {
        return new MediaMetadata.Builder(base)
                .putString(MediaMetadata.METADATA_KEY_TITLE, nullToEmpty(fallbackTitle))
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, nullToEmpty(fallbackTitle))
                .build();
    }

    private static String describeMetadataArtwork(MediaMetadata metadata) {
        if (metadata == null) return "metadata-null";
        Bitmap bitmap = firstNonNullBitmap(
                metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
                metadata.getBitmap(MediaMetadata.METADATA_KEY_ART),
                metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART));
        String uri = firstNonEmpty(
                metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI),
                metadata.getString(MediaMetadata.METADATA_KEY_ART_URI),
                metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI));
        return (bitmap == null
                ? "bitmap=null"
                : "bitmap=" + bitmap.getWidth() + 'x' + bitmap.getHeight()
                + ":generation-" + bitmap.getGenerationId()
                + ":identity-" + System.identityHashCode(bitmap))
                + ", uri=" + SensitiveFieldRedactor.uriSummary(uri);
    }

    private static Bitmap firstNonNullBitmap(Bitmap... bitmaps) {
        if (bitmaps == null) return null;
        for (Bitmap bitmap : bitmaps) {
            if (bitmap != null) return bitmap;
        }
        return null;
    }

    static String buildTrackKey(String title, String artist) {
        return TrackIdentity.buildKey(title, artist);
    }

    private boolean cacheSystemUiLyricModelLocked(
            XposedInterface.Chain chain,
            LyricInfoContract.Payload payload,
            LyricInfoContract.Payload originalPayload,
            long loadEpoch,
            String packageName,
            String observedTitle,
            String observedArtist) {
        if (!LyricSourcePolicy.accepts(payload)) {
            return false;
        }
        String displayLyric = payload.lyric;
        String rawLyric = SentenceWindowContract.renderSource(payload);
        String translationLyric = payload.translationLyric;
        boolean displayTimed = LyricInfoContract.containsTimedLrc(displayLyric);
        boolean rawTimed = LyricInfoContract.containsTimedLrc(rawLyric);
        String payloadKey = payloadTrackKey(payload);
        String signature = buildWordLyricModelSignature(payload, rawLyric, translationLyric);
        NativeLyricModelAssembler.AssemblyResult assembled = null;
        if (rawTimed
                && !(currentWordLyricModel != null
                && !TextUtils.isEmpty(signature)
                && signature.equals(currentWordLyricModelSignature))) {
            long parseStartedAt = performanceSampler.begin();
            try {
                assembled = nativeLyricModelAssembler.assemble(
                        rawLyric,
                        true,
                        displayLyric,
                        displayTimed,
                        translationLyric,
                        payload.lineMetadata);
            } finally {
                performanceSampler.end(
                        BridgePerformanceSampler.Metric.MODEL_PARSE,
                        parseStartedAt);
            }
        }

        if (!systemUiLyricPublicationGate.canCommit(loadEpoch)
                || !ZhiBridgeRuntime.isCurrentPlayerPackage(packageName)
                || (ZhiBridgeRuntime.hasPendingLyricHandoff() && !ZhiBridgeRuntime.hasCurrentPayload())) {
            info(BridgeDebugArea.MEDIA, BridgeEvents.SESSION_REDUCED,
                    "Dropped stale SystemUI lyric parse, epoch=" + loadEpoch
                            + ", currentEpoch=" + systemUiLyricPublicationGate.currentEpoch()
                            + ", track=" + SensitiveFieldRedactor.trackHash(
                            buildTrackKey(observedTitle, observedArtist)));
            return false;
        }

        rememberCurrentCleanupSnapshot(originalPayload, observedTitle, observedArtist);
        acceptCurrentLyricProvider(
                chain,
                payload,
                originalPayload,
                packageName,
                observedTitle,
                observedArtist);
        systemUiHasOfficialLyric = displayTimed || rawTimed;
        if (systemUiHasOfficialLyric) {
            markScreenTimeoutLyricModelEvidence();
        } else {
            screenTimeoutLyricEvidenceGraceUntilElapsedMs = 0L;
        }
        if (!rawTimed) {
            if (!lockscreenTrackLoadingPolicy.isLoading()
                    && !ZhiBridgeRuntime.hasPendingLyricHandoff()) {
                systemUiLyricParseFailedForCurrentPayload = true;
            }
            clearWordLyricModelState(
                    BridgeDebugArea.MEDIA,
                    BridgeEvents.DETAIL,
                    "Accepted SystemUI timed lyric without word model");
            return true;
        }
        if (assembled == null) {
            notifyImmersivePlaybackStateChanged();
            updateScreenTimeoutWakeLock(currentApplicationContext());
            return true;
        }

        boolean replacingModel = currentWordLyricModel != null
                && !TextUtils.isEmpty(signature)
                && !signature.equals(currentWordLyricModelSignature);
        if (replacingModel) {
            lyricModelReplacementInProgress = true;
            beginOfficialLyricTrackHandoff("publishing replacement lyric model");
            extendLyricTrackPositionResetGuard();
        }
        if (assembled.aliasesApplied > 0) {
            info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL,
                    "Applied official lyric display aliases, aliases=" + assembled.aliasesApplied
                            + ", first="
                            + LyricModelTraceSupport.describeSensitiveText(assembled.firstAlias));
        }
        if (assembled.supplementalDisplayAdded > 0) {
            info(BridgeDebugArea.PLAYER_SPECIAL, BridgeEvents.DETAIL,
                    "Merged supplemental lyric translations, added="
                            + assembled.supplementalDisplayAdded);
        }
        if (assembled.supplementalTranslationAdded > 0) {
            info(BridgeDebugArea.PLAYER_SPECIAL, BridgeEvents.DETAIL,
                    "Merged supplemental lyric translations, added="
                            + assembled.supplementalTranslationAdded);
        }
        if (assembled.propagatedTranslations > 0) {
            info(BridgeDebugArea.LYRIC, BridgeEvents.DETAIL,
                    "Propagated nearby translations during model assembly, copied="
                            + assembled.propagatedTranslations);
        }

        WordLyricModel model = assembled.model;
        if (payload.snapshotPositionMillis >= 0L) {
            for (WordLine line : model.lines) line.sentenceWindowExpanded = true;
        }
        if (model.lines.isEmpty()) {
            if (!lockscreenTrackLoadingPolicy.isLoading()
                    && !ZhiBridgeRuntime.hasPendingLyricHandoff()) {
                systemUiLyricParseFailedForCurrentPayload = true;
            }
            clearWordLyricModelState(
                    BridgeDebugArea.RENDERER,
                    BridgeEvents.RENDER_STATE_CHANGED,
                    "Lyrics Core returned no renderable model; using official SystemUI lyric renderer");
            return true;
        }
        return publishWordLyricModel(model, signature, payloadKey, loadEpoch);
    }

    private void rememberCurrentCleanupSnapshot(
            LyricInfoContract.Payload originalPayload,
            String fallbackTitle,
            String fallbackArtist) {
        if (originalPayload == null) {
            return;
        }
        currentCleanupSnapshotTrackKey = firstNonEmpty(
                originalPayload.trackKey,
                buildTrackKey(
                        firstNonEmpty(originalPayload.songName, fallbackTitle),
                        firstNonEmpty(originalPayload.artist, fallbackArtist)));
        currentCleanupSnapshotDisplayLyric = originalPayload.lyric;
        currentCleanupSnapshotRawLyric = firstNonEmpty(
                originalPayload.rawLyric,
                originalPayload.lyric);
        currentCleanupSnapshotTitle = firstNonEmpty(fallbackTitle, originalPayload.songName);
        currentCleanupSnapshotArtist = firstNonEmpty(fallbackArtist, originalPayload.artist);
    }

    private void clearWordLyricModelState(BridgeDebugArea area, String event, String message) {
        cancelActiveScrubAndResetMotion();
        cancelBrightLyricGeometryCommit();
        currentWordLyricModel = null;
        currentWordLyricModelSignature = "";
        currentWordLyricModelTrackKey = "";
        resetAdaptiveLineTimedRecyclerFollow();
        clearSeedlingActiveLyricHint();
        clearActiveRendererTargets();
        activeRendererWordLine = null;
        officialLyricTextRenderer.clearGlowCache();
        lyricModelReplacementInProgress = false;
        info(area, event, message);
        mainHandler.post(this::refreshTranslationActionViewVisibility);
        if (!lockscreenTrackLoadingPolicy.isLoading()
                && !ZhiBridgeRuntime.hasPendingLyricHandoff()) {
            finishOfficialLyricTrackHandoff();
        }
        notifyImmersivePlaybackStateChanged();
        updateScreenTimeoutWakeLock(currentApplicationContext());
    }

    private boolean publishWordLyricModel(WordLyricModel model, String signature,
            String payloadKey, long loadEpoch) {
        String translationPackage = currentLyricProviderPackage;
        LyricAuxiliaryMode available = LyricAuxiliaryMode.available(model);
        WordLyricModel previousModel = currentWordLyricModel;
        long previousPosMs = estimatePlaybackPositionMillis();
        boolean sameTrack = previousModel != null && !payloadKey.isEmpty()
                && payloadKey.equals(currentWordLyricModelTrackKey) && available == availableAuxiliary;
        if (!sameTrack && previousModel != null) {
            recordPendingTrackSwitchDotOrigin(previousModel, previousPosMs);
        }
        int selectionGeneration = translationLayoutGeneration;
        int[] committedGeometry = new int[1];
        // Only these short state writes share the epoch lock. Parsing, vendor calls,
        // cache cleanup and UI work stay outside it.
        if (!ZhiBridgeRuntime.isCurrentPlayerPackage(translationPackage)
                || !ZhiBridgeRuntime.hasCurrentPayload()
                || !systemUiLyricPublicationGate.commitIfCurrent(loadEpoch, () -> {
                    committedGeometry[0] = beginBrightLyricGeometryCommit(model, translationPackage);
                    availableAuxiliary = available;
                    currentWordLyricModel = model;
                    currentWordLyricModelSignature = signature;
                    currentWordLyricModelTrackKey = payloadKey;
                    systemUiLyricParseFailedForCurrentPayload = false;
                })) return false;
        int geometryCommitGeneration = committedGeometry[0];
        resetAdaptiveLineTimedRecyclerFollow();
        clearSeedlingActiveLyricHint();
        lyricModelReplacementInProgress = false;
        clearActiveRendererTargets();
        activeRendererWordLine = null;
        officialLyricTextRenderer.clearGlowCache();
        officialLyricTextRenderer.cancelModelSwitchReveal();
        info(BridgeDebugArea.LYRIC, BridgeEvents.DETAIL,
                "Cached native SystemUI word lyric model, parser=" + model.parserName
                        + ", lines=" + model.lines.size()
                        + ", translations=" + model.translationCount());
        maybeLogWordLyricModelSlotIntegrity(model, "systemui-cache");
        final boolean handoffEntryDots = lockscreenTrackLoadingPolicy.isLoading()
                || lockscreenEntryTransition.isLoadingOrActive()
                || pendingEntryDotsHandoffModel != null
                || (!sameTrack && hasFreshPendingTrackSwitchDotOrigin(SystemClock.elapsedRealtime()));
        if (handoffEntryDots) {
            pendingEntryDotsHandoffModel = model;
            lockscreenMorphTargetMissingSinceMs = -1L;
            lockscreenMorphHasCachedTarget = false;
        }
        mainHandler.post(() -> {
            if (currentWordLyricModel != model) return;
            if (!sameTrack) {
                officialLyricTextRenderer.clearRowViewportEffectStates();
            }
            // Preserve a running toggle on a lyric refresh or a tap after publication.
            applyAuxiliarySelection(!sameTrack && selectionGeneration == translationLayoutGeneration);
            preparePublishedLyricModelGeometry(model, geometryCommitGeneration);
        });
        if (handoffEntryDots) {
            mainHandler.post(() -> armPendingLockscreenEntryDotsHandoff(model));
        }
        mainHandler.post(() -> {
            if (currentWordLyricModel != model
                    || !translationPackage.equals(currentLyricProviderPackage)
                    || !payloadKey.equals(currentWordLyricModelTrackKey)
                    || !payloadKey.equals(payloadTrackKey(currentLyricProviderPayload))) return;
            reapplyCurrentTranslationButtonSetting();
            if (useHeaderTopLeftTranslationButton(currentApplicationContext())) {
                return;
            }
            String rebindKey = translationPackage + "|" + payloadKey
                    + "|" + available;
            if (!rebindKey.equals(lastTranslationModelRebindKey)
                    && requestOplusTranslationActionRebind(translationPackage)) {
                lastTranslationModelRebindKey = rebindKey;
            }
        });
        notifyImmersivePlaybackStateChanged();
        updateScreenTimeoutWakeLock(currentApplicationContext());
        return true;
    }
    private void beginOfficialLyricTrackHandoff(String reason) {
        beginOfficialLyricTrackHandoff(reason, true);
    }

    private void beginOfficialLyricTrackHandoff(String reason, boolean armRowRebind) {
        long now = SystemClock.elapsedRealtime();
        if (!shouldStartOfficialLyricTrackHandoff(now)) {
            pendingCustomLyricTakeoverFade = false;
            return;
        }
        if (armRowRebind) {
            lyricTrackRowRebindEligibleUntilElapsedMs =
                    now + SYSTEMUI_LYRIC_ROW_REBIND_WINDOW_MS;
        }
        officialLyricHandoffStartedAtElapsedMs = now;
        officialLyricHandoffReleaseRetryGeneration = -1;
        officialLyricDrawSuppressedUntilElapsedMs =
                now + SYSTEMUI_LYRIC_MODEL_HANDOFF_MAX_MS;
        pendingCustomLyricTakeoverFade = true;
        int generation = ++officialLyricHandoffGeneration;
        if (isLyricLayoutDiagnosticsEnabled()) {
            info(BridgeDebugArea.RENDERER, BridgeEvents.RENDER_STATE_CHANGED, "Suppressing official lyric frames during track handoff, reason=" + reason);
        }
        runOnMainThread(() -> {
            suppressRememberedLyricsRecyclerViews();
            invalidateRememberedLyricViews();
        });
        mainHandler.postDelayed(() -> {
            if (generation != officialLyricHandoffGeneration) {
                return;
            }
            officialLyricDrawSuppressedUntilElapsedMs = 0L;
            officialLyricHandoffStartedAtElapsedMs = 0L;
            officialLyricHandoffReleaseRetryGeneration = -1;
            pendingCustomLyricTakeoverFade = false;
            if (isLyricLayoutDiagnosticsEnabled()) {
                info(BridgeDebugArea.RENDERER, BridgeEvents.RENDER_STATE_CHANGED, "Fading lyric renderer in after handoff timeout");
            }
            restoreSuppressedLyricsRecyclerViews(true);
            invalidateRememberedLyricViews();
        }, SYSTEMUI_LYRIC_MODEL_HANDOFF_MAX_MS);
        scheduleLyricsRecyclerVisibilityWatchdog();
    }

    private void finishOfficialLyricTrackHandoff() {
        if (officialLyricDrawSuppressedUntilElapsedMs <= 0L
                && !pendingCustomLyricTakeoverFade) {
            return;
        }
        officialLyricDrawSuppressedUntilElapsedMs = 0L;
        officialLyricHandoffStartedAtElapsedMs = 0L;
        officialLyricHandoffReleaseRetryGeneration = -1;
        pendingCustomLyricTakeoverFade = false;
        int generation = ++officialLyricHandoffGeneration;
        mainHandler.post(() -> {
            invalidateRememberedLyricViews();
            View anchor = firstAttachedLyricsRecyclerView();
            Runnable restore = () -> {
                if (generation != officialLyricHandoffGeneration
                        || officialLyricDrawSuppressedUntilElapsedMs > 0L) {
                    return;
                }
                restoreSuppressedLyricsRecyclerViews(true);
                invalidateRememberedLyricViews();
            };
            if (anchor != null) {
                anchor.postOnAnimation(restore);
            } else {
                mainHandler.postDelayed(restore, ACTIVE_LYRIC_FRAME_DELAY_MS);
            }
        });
    }

    private void finishOfficialLyricTrackHandoffAfterStableCustomFrame(TextView textView) {
        if (officialLyricDrawSuppressedUntilElapsedMs <= 0L) {
            return;
        }
        if (delayOfficialLyricTrackHandoffReleaseIfNeeded()) {
            return;
        }
        View recycler = textView == null ? null : findContainingLyricsRecyclerView(textView);
        if (recycler == null
                || !recycler.isAttachedToWindow()
                || !hasBoundLyricsRecyclerChildren(recycler)
                || !isLyricSurfaceCustomFrameReady(recycler, currentWordLyricModel)) {
            scheduleOfficialLyricHandoffReleaseRetry(96L);
            return;
        }
        finishOfficialLyricTrackHandoff();
    }

    private boolean delayOfficialLyricTrackHandoffReleaseIfNeeded() {
        long startedAt = officialLyricHandoffStartedAtElapsedMs;
        if (startedAt <= 0L) {
            return false;
        }
        long now = SystemClock.elapsedRealtime();
        long releaseAt = startedAt + SYSTEMUI_LYRIC_HANDOFF_MIN_MASK_MS;
        if (now >= releaseAt) {
            return false;
        }
        scheduleOfficialLyricHandoffReleaseRetry(releaseAt - now + ACTIVE_LYRIC_FRAME_DELAY_MS);
        return true;
    }

    private void scheduleOfficialLyricHandoffReleaseRetry(long delayMs) {
        int generation = officialLyricHandoffGeneration;
        if (officialLyricHandoffReleaseRetryGeneration == generation) {
            return;
        }
        officialLyricHandoffReleaseRetryGeneration = generation;
        mainHandler.postDelayed(() -> {
            if (generation != officialLyricHandoffGeneration
                    || officialLyricDrawSuppressedUntilElapsedMs <= 0L) {
                return;
            }
            officialLyricHandoffReleaseRetryGeneration = -1;
            invalidateRememberedLyricViews();
        }, Math.max(32L, Math.min(delayMs, 260L)));
    }

    private void scheduleLyricsRecyclerVisibilityWatchdog() {
        scheduleLyricsRecyclerVisibilityWatchdog(
                SYSTEMUI_LYRIC_MODEL_HANDOFF_MAX_MS
                        + SYSTEMUI_LYRIC_HANDOFF_FADE_IN_MS
                        + 120L);
    }

    private void scheduleLyricsRecyclerVisibilityWatchdog(long delayMs) {
        mainHandler.postDelayed(() -> {
            long now = SystemClock.elapsedRealtime();
            long holdUntil = currentLyricsRecyclerVisibilityHoldUntil(now);
            if (holdUntil > now) {
                scheduleLyricsRecyclerVisibilityWatchdog(
                        holdUntil - now + ACTIVE_LYRIC_FRAME_DELAY_MS);
                return;
            }
            if (hasSuppressedLyricsRecyclerAlphas()) {
                restoreSuppressedLyricsRecyclerViews(true);
                invalidateRememberedLyricViews();
                pendingCustomLyricTakeoverFade = false;
                if (isLyricLayoutDiagnosticsEnabled()) {
                    info(BridgeDebugArea.AOD, BridgeEvents.SURFACE_STATE_CHANGED, "Visibility watchdog restored module-suppressed lyric RecyclerView alpha");
                }
            }
        }, Math.max(32L, delayMs));
    }

    private long currentLyricsRecyclerVisibilityHoldUntil(long now) {
        long holdUntil = Math.max(
                officialLyricDrawSuppressedUntilElapsedMs,
                lyricRecyclerFadeInUntilElapsedMs);
        return holdUntil > now ? holdUntil : 0L;
    }

    private boolean hasSuppressedLyricsRecyclerAlphas() {
        synchronized (suppressedLyricsRecyclerAlphasLock) {
            return !suppressedLyricsRecyclerAlphas.isEmpty();
        }
    }

    private boolean shouldSuppressOfficialLyricForTrackHandoff() {
        if (lockscreenTrackLoadingPolicy.isLoading()) {
            return true;
        }
        if (ZhiBridgeRuntime.hasPendingLyricHandoff()
                || pendingEntryDotsHandoffModel != null
                || lyricModelReplacementInProgress
                || (currentWordLyricModel != null
                && pendingBrightLyricGeometryModel == currentWordLyricModel)) return true;
        long deadline = officialLyricDrawSuppressedUntilElapsedMs;
        if (deadline <= 0L) {
            return false;
        }
        if (SystemClock.elapsedRealtime() < deadline) {
            return true;
        }
        officialLyricDrawSuppressedUntilElapsedMs = 0L;
        officialLyricHandoffStartedAtElapsedMs = 0L;
        officialLyricHandoffReleaseRetryGeneration = -1;
        return false;
    }

    private void invalidateRememberedLyricViews() {
        for (View recycler : snapshotLyricsRecyclerViews()) {
            requestLyricAnimationFrame(recycler);
        }
        for (TextView textView : snapshotActiveTextViews()) {
            requestLyricAnimationFrame(textView);
        }
        for (View root : snapshotLyricRootViews()) {
            requestLyricAnimationFrame(root);
        }
    }

    private void suppressRememberedLyricsRecyclerViews() {
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler == null
                    || !recycler.isAttachedToWindow()
                    || recycler.getVisibility() != View.VISIBLE
                    || recycler.getWidth() <= 0
                    || recycler.getHeight() <= 0) {
                continue;
            }
            invalidateLyricsRecyclerDescendants(recycler);
            requestLyricAnimationFrame(recycler);
        }
    }

    private void restoreSuppressedLyricsRecyclerViews(boolean animate) {
        synchronized (suppressedLyricsRecyclerAlphasLock) {
            suppressedLyricsRecyclerAlphas.clear();
        }
        for (View recycler : snapshotLyricsRecyclerViews()) {
            invalidateLyricsRecyclerDescendants(recycler);
            requestLyricAnimationFrame(recycler);
        }
    }

    private void fadeInLateCustomLyricTakeover(TextView textView) {
        if (!pendingCustomLyricTakeoverFade
                || textView == null) {
            return;
        }
        View recycler = findContainingLyricsRecyclerView(textView);
        if (recycler == null || !recycler.isAttachedToWindow()) {
            return;
        }
        pendingCustomLyricTakeoverFade = false;
        int handoffGeneration = officialLyricHandoffGeneration;
        recycler.postOnAnimation(() -> {
            if (handoffGeneration != officialLyricHandoffGeneration
                    || officialLyricDrawSuppressedUntilElapsedMs > 0L
                    || !recycler.isAttachedToWindow()) {
                return;
            }
            info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Fading late custom lyric takeover");
            animateLyricsRecyclerFadeIn(recycler, SYSTEMUI_LYRIC_VISIBLE_ALPHA);
        });
    }

    private void animateLyricsRecyclerFadeIn(View recycler, float targetAlpha) {
        if (recycler == null) {
            return;
        }
        lyricRecyclerFadeGeneration++;
        lyricRecyclerFadeInUntilElapsedMs = 0L;
        invalidateLyricsRecyclerDescendants(recycler);
        requestLyricAnimationFrame(recycler);
    }

    private static void invalidateLyricsRecyclerDescendants(View root) {
        invalidateLyricsRecyclerDescendants(root, new int[]{0});
    }

    private static void invalidateLyricsRecyclerDescendants(View view, int[] visited) {
        if (view == null || visited[0]++ > 320) {
            return;
        }
        if (view instanceof TextView) {
            requestLyricAnimationFrame(view);
        }
        if (!(view instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            invalidateLyricsRecyclerDescendants(group.getChildAt(i), visited);
        }
    }

    private View firstAttachedLyricsRecyclerView() {
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler != null && recycler.isAttachedToWindow()) {
                return recycler;
            }
        }
        return null;
    }

    private boolean shouldStartOfficialLyricTrackHandoff(long now) {
        if (hasVisibleLyricsSurfaceForTrackHandoff(now)
                || lockscreenTrackLoadingPolicy.isLoading()
                || ZhiBridgeRuntime.hasPendingLyricHandoff()
                || now < officialLyricDrawSuppressedUntilElapsedMs
                || now <= lyricRecyclerFadeInUntilElapsedMs) {
            return true;
        }
        if (currentWordLyricModel != null && hasAttachedLyricsRecyclerView()) {
            return true;
        }
        if (!systemUiLyricModeKeepAwakeActive) {
            return false;
        }
        return currentWordLyricModel != null || hasAttachedLyricsRecyclerView();
    }

    private boolean hasVisibleLyricsSurfaceForTrackHandoff(long now) {
        if (now < officialLyricDrawSuppressedUntilElapsedMs) {
            return true;
        }
        if (!systemUiLyricModeKeepAwakeActive) {
            return false;
        }
        for (View recycler : snapshotLyricsRecyclerViews()) {
            if (recycler != null
                    && recycler.isAttachedToWindow()
                    && recycler.getVisibility() == View.VISIBLE
                    && recycler.getWidth() > 0
                    && recycler.getHeight() > 0
                    && recycler.getAlpha() > 0.01f) {
                return true;
            }
        }
        return false;
    }

    private static String buildWordLyricModelSignature(
            LyricInfoContract.Payload payload,
            String rawLyric,
            String translationLyric) {
        if (payload == null) {
            return "";
        }
        return firstNonEmpty(payload.trackKey, payload.songId)
                + '|'
                + contentSignature(payload.lyric)
                + '|'
                + contentSignature(rawLyric)
                + '|'
                + contentSignature(translationLyric)
                + '|'
                + contentSignature(payload.lineMetadata);
    }

    private static String contentSignature(String value) {
        if (value == null) {
            return "0:0";
        }
        return value.length() + ":" + Integer.toHexString(value.hashCode());
    }

    private long rawBasePlaybackPositionMillis(long now) {
        long base = lastComputedPositionMs;
        long elapsed = lastComputedPositionElapsedMs;
        if (base < 0L) {
            return -1L;
        }
        if (!lastPlaybackIsPlaying || elapsed < 0L || now < elapsed) {
            return base;
        }
        return Math.max(0L, LockscreenIntegrationPolicy.slewedPlayingPosition(
                base,
                now - elapsed,
                lastPlaybackSpeed,
                clockSlewMs,
                LyricTimingTuningConstants.LyricGeneral.PLAYBACK_CLOCK_SLEW_RATE));
    }

    private long estimatePlaybackPositionMillis() {
        LyricInfoContract.Payload snapshot = currentLyricProviderPayload;
        if (snapshot != null && snapshot.snapshotPositionMillis >= 0L) {
            return snapshot.snapshotPositionMillis;
        }
        long now = SystemClock.elapsedRealtime();
        long basePosition = rawBasePlaybackPositionMillis(now);
        long effectivePosition = lyricScrubSyncPolicy.resolveEffectivePositionMillis(
                basePosition,
                lastPlaybackIsPlaying,
                lastPlaybackSpeed,
                now);
        if (effectivePosition >= 0L) {
            return effectivePosition;
        }

        WordLyricModel model = currentWordLyricModel;
        WordLine hintedLine = model == null
                ? null
                : model.lineAtAdapterIndex(lastLyricsRecyclerIndex);
        if (hintedLine != null) {
            return hintedLine.timeMillis;
        }
        return -1L;
    }

    private boolean isLyricScrubbingNow() {
        return lyricScrubSyncPolicy.isScrubbing(SystemClock.elapsedRealtime());
    }

    private boolean isLyricScrubOrCommitActive() {
        return lyricScrubSyncPolicy.isScrubOrCommitActive(SystemClock.elapsedRealtime());
    }

    private boolean isPostSeekGuardActive() {
        return lyricScrubSyncPolicy.isPostSeekGuardActive(SystemClock.elapsedRealtime());
    }

    private boolean isPostSeekPhaseLocking() {
        return lyricScrubSyncPolicy.isPhaseLocking(SystemClock.elapsedRealtime());
    }

    private void maybeLogOfficialFrameDecision(
            String source,
            WordLyricModel model,
            TextView view,
            String normalizedText,
            int adapterPosition,
            WordLine indexedLine,
            WordLine officialLine,
            WordLine activeLine,
            WordLine selectedLine,
            WordLine cachedLine,
            long position,
            String matchReason,
            boolean duplicateText) {
        if (!isLyricVerboseDiagnosticsEnabled() || model == null) {
            return;
        }
        WordLine slotLine = model.lineAt(adapterPosition);
        int selectedIndex = model.indexOfLine(selectedLine);
        int slotFirstIndex = model.indexOfLine(slotLine);
        int officialIndex = model.indexOfLine(officialLine);
        int activeIndex = model.indexOfLine(activeLine);
        boolean adapterMismatch =
                adapterPosition >= 0 && selectedIndex >= 0 && selectedIndex != adapterPosition;
        boolean slotMismatch = slotLine != null && selectedLine != null && slotLine != selectedLine;
        boolean officialMismatch =
                officialLine != null && selectedLine != null && officialLine != selectedLine;
        boolean duplicateRenderable = duplicateText
                || (selectedLine != null
                && model.hasDuplicateRenderableText(selectedLine.normalizedText));
        if (!adapterMismatch && !slotMismatch && !officialMismatch && !duplicateRenderable) {
            return;
        }

        String key = nullToEmpty(source)
                + "|" + adapterPosition
                + "|" + selectedIndex
                + "|" + activeIndex
                + "|" + objectId(slotLine)
                + "|" + objectId(officialLine)
                + "|" + objectId(selectedLine)
                + "|" + shortenForLog(normalizedText);
        long now = SystemClock.elapsedRealtime();
        if (key.equals(lastOfficialFrameDecisionLogKey)
                && now - lastOfficialFrameDecisionLogAt < 1_000L) {
            return;
        }
        if (!adapterMismatch
                && !slotMismatch
                && now - lastOfficialFrameDecisionLogAt < OFFICIAL_FRAME_DECISION_LOG_INTERVAL_MS) {
            return;
        }
        lastOfficialFrameDecisionLogKey = key;
        lastOfficialFrameDecisionLogAt = now;

        View itemView = findLyricsRecyclerItemView(view);
        View recycler = findContainingLyricsRecyclerView(view);
        LyricsRecyclerGeometry geometry = captureLyricsRecyclerGeometry(recycler, adapterPosition);
        info(BridgeDebugArea.AOD, BridgeEvents.SURFACE_STATE_CHANGED, "Official frame decision"
                + ", source=" + source
                + ", reason=" + matchReason
                + ", position=" + position
                + ", adapterPosition=" + adapterPosition
                + ", selectedIndex=" + selectedIndex
                + ", slotFirstIndex=" + slotFirstIndex
                + ", officialIndex=" + officialIndex
                + ", activeIndex=" + activeIndex
                + ", recyclerIndex=" + lastLyricsRecyclerIndex
                + ", settleIndex=" + lyricRecyclerSettleOfficialIndex
                + ", duplicateText=" + duplicateText
                + ", duplicateRenderable=" + duplicateRenderable
                + ", adapterMismatch=" + adapterMismatch
                + ", slotMismatch=" + slotMismatch
                + ", officialMismatch=" + officialMismatch
                + ", firstVisiblePosition=" + geometry.firstVisiblePosition
                + ", firstVisibleTop=" + geometry.firstVisibleTop
                + ", itemTop=" + (itemView == null ? -1 : itemView.getTop())
                + ", itemHeight=" + (itemView == null ? -1 : itemView.getHeight())
                + ", viewId=" + objectId(view)
                + ", text=" + shortenForLog(normalizedText)
                + ", slot=" + describeDecisionLine(model, slotLine)
                + ", indexed=" + describeDecisionLine(model, indexedLine)
                + ", official=" + describeDecisionLine(model, officialLine)
                + ", cached=" + describeDecisionLine(model, cachedLine)
                + ", selected=" + describeDecisionLine(model, selectedLine)
                + ", active=" + describeDecisionLine(model, activeLine)
                + ", window=" + describeModelWindow(model, adapterPosition, 3));
    }

    private void maybeLogWordLyricModelSlotIntegrity(
            WordLyricModel model,
            String reason) {
        if (!isLyricVerboseDiagnosticsEnabled() || model == null) {
            return;
        }
        IdentityHashMap<WordLine, Integer> firstSlots = new IdentityHashMap<>();
        int duplicateObjects = 0;
        StringBuilder duplicateSamples = new StringBuilder();
        for (int i = 0; i < model.lines.size(); i++) {
            WordLine line = model.lines.get(i);
            if (line == null) {
                continue;
            }
            Integer firstSlot = firstSlots.get(line);
            if (firstSlot == null) {
                firstSlots.put(line, i);
                continue;
            }
            duplicateObjects++;
            if (duplicateSamples.length() < 900) {
                if (duplicateSamples.length() > 0) {
                    duplicateSamples.append(" | ");
                }
                duplicateSamples.append(firstSlot)
                        .append("->")
                        .append(i)
                        .append("#")
                        .append(objectId(line))
                        .append(" ")
                        .append(shortenForLog(line.text));
            }
        }

        int officialAliasMismatches = 0;
        StringBuilder aliasSamples = new StringBuilder();
        for (int i = 0; i < model.officialLines.size(); i++) {
            WordLine officialLine = model.rawOfficialLineAt(i);
            if (officialLine == null) {
                continue;
            }
            int mappedIndex = model.indexOfLine(officialLine);
            if (mappedIndex == i) {
                continue;
            }
            officialAliasMismatches++;
            if (aliasSamples.length() < 900) {
                if (aliasSamples.length() > 0) {
                    aliasSamples.append(" | ");
                }
                aliasSamples.append(i)
                        .append("->")
                        .append(mappedIndex)
                        .append("#")
                        .append(objectId(officialLine))
                        .append(" ")
                        .append(shortenForLog(officialLine.text));
            }
        }
        int focusIndex = model.lines.size() > 108 ? 105 : Math.max(0, model.lines.size() - 1);
        info(BridgeDebugArea.LYRIC, BridgeEvents.LYRIC_PARSED, "Word lyric model slot integrity"
                + ", reason=" + reason
                + ", parser=" + model.parserName
                + ", lines=" + model.lines.size()
                + ", officialLines=" + model.officialLines.size()
                + ", duplicateObjects=" + duplicateObjects
                + ", duplicateSamples=" + duplicateSamples
                + ", officialAliasMismatches=" + officialAliasMismatches
                + ", aliasSamples=" + aliasSamples
                + ", window=" + describeModelWindow(model, focusIndex, 5));
    }

    private static String describeDecisionLine(WordLyricModel model, WordLine line) {
        if (line == null) {
            return "null";
        }
        return "idx=" + (model == null ? -1 : model.indexOfLine(line))
                + "#"
                + objectId(line)
                + " time=" + LyricModelTraceSupport.formatLrcTime(line.timeMillis)
                + " text=" + shortenForLog(line.text);
    }

    private static String describeModelWindow(WordLyricModel model, int centerIndex, int radius) {
        if (model == null || model.lines.isEmpty()) {
            return "";
        }
        int center = Math.max(0, Math.min(model.lines.size() - 1, centerIndex));
        int start = Math.max(0, center - Math.max(0, radius));
        int end = Math.min(model.lines.size() - 1, center + Math.max(0, radius));
        StringBuilder builder = new StringBuilder();
        for (int i = start; i <= end; i++) {
            WordLine line = model.lineAt(i);
            if (builder.length() > 0) {
                builder.append(" | ");
            }
            builder.append(i)
                    .append("=>")
                    .append(describeDecisionLine(model, line));
        }
        return builder.toString();
    }

    private static String objectId(Object value) {
        return value == null ? "null" : Integer.toHexString(System.identityHashCode(value));
    }

    private void maybeLogTextViewSpan(long position, String line, Object view) {
        if (!isLyricVerboseDiagnosticsEnabled()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!LYRIC_VERBOSE_DIAGNOSTICS_ENABLED && now - lastTextViewSpanLogAt < 1_000L) {
            return;
        }
        lastTextViewSpanLogAt = now;
        info(BridgeDebugArea.MEDIA, BridgeEvents.DETAIL, "Observed active lyric TextView at position=" + position
                + ", line=" + line
                + ", view=" + (view == null ? "null" : view.getClass().getName()));
    }

    private void maybeLogTextViewDraw(DrawFrame frame, TextView view) {
        if (!isLyricVerboseDiagnosticsEnabled()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!LYRIC_VERBOSE_DIAGNOSTICS_ENABLED && now - lastTextViewDrawLogAt < 3_000L) {
            return;
        }
        lastTextViewDrawLogAt = now;
        WordLine wordLine = frame == null ? null : frame.line;
        info(BridgeDebugArea.PLAYER_SPECIAL, BridgeEvents.DETAIL, "Custom-drew official lyric TextView at position=" + (frame == null ? -1L : frame.position)
                + ", playing=" + lastPlaybackIsPlaying
                + ", index=" + (frame == null ? -1 : frame.lineIndex)
                + ", active=" + (frame != null && frame.active)
                + ", focused=" + (frame != null && frame.focused)
                + ", activeIndex=" + (frame == null ? -1 : frame.activeIndex)
                + ", scaleActiveIndex=" + (frame == null ? -1 : frame.scaleActiveIndex)
                + ", line=" + (wordLine == null ? "" : wordLine.text)
                + ", timing=" + (wordLine == null ? "" : wordLine.timingMode)
                + ", hasTranslation=" + (wordLine != null && !TextUtils.isEmpty(wordLine.translation))
                + ", view=" + describeViewForLog(view));
        maybeLogOfficialLyricGeometry(frame, view, "draw-main");
    }

    private void maybeLogOfficialRendererFallback(
            String reason,
            TextView view,
            WordLyricModel model,
            String detail) {
        if (!isLyricVerboseDiagnosticsEnabled() || view == null
                || !isInLyricsRecyclerView(view)) {
            return;
        }
        String safeReason = TextUtils.isEmpty(reason) ? "unknown" : reason;
        long now = SystemClock.elapsedRealtime();
        Long last = officialRendererFallbackLogAt.get(safeReason);
        if (last != null && now - last < 3_000L) return;
        officialRendererFallbackLogAt.put(safeReason, now);
        info(BridgeDebugArea.RENDERER, BridgeEvents.RENDER_STATE_CHANGED, "Official lyric renderer fallback"
                + " | reason=" + safeReason
                + ", alignment=" + lyricUiConfig.alignment
                + ", model=" + (model == null ? "null" : "ready")
                + ", source=systemui"
                + ", detail=" + shortenForLog(detail)
                + ", view=" + describeViewForLog(view));
    }

    private void maybeLogOfficialLyricPayload(
            LyricInfoContract.Payload payload,
            boolean normalizedForOfficialList,
            MediaMetadata metadata) {
        if (!isLyricVerboseDiagnosticsEnabled()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!LYRIC_VERBOSE_DIAGNOSTICS_ENABLED && now - lastOfficialLyricPayloadLogAt < 1_500L) {
            return;
        }
        lastOfficialLyricPayloadLogAt = now;
        info(BridgeDebugArea.LYRIC, BridgeEvents.NATIVE_LYRIC_RECEIVED, "Official lyric payload, provider=" + (payload == null ? "" : payload.provider)
                + ", package=" + currentLyricProviderPackage
                + ", normalizedForOfficialList=" + normalizedForOfficialList
                + ", lyricChars=" + (payload == null || payload.lyric == null
                ? 0
                : payload.lyric.length())
                + ", rawChars=" + (payload == null || payload.rawLyric == null
                ? 0
                : payload.rawLyric.length())
                + ", translationChars=" + (payload == null || payload.translationLyric == null
                ? 0
                : payload.translationLyric.length())
                + ", artwork=" + describeMetadataArtwork(metadata));
    }

    private void maybeLogOfficialLyricGeometry(
            DrawFrame frame, TextView view, String role) {
        if (!isLyricVerboseDiagnosticsEnabled()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!LYRIC_VERBOSE_DIAGNOSTICS_ENABLED && now - lastLyricLayoutDiagnosticsLogAt < 1_000L) {
            return;
        }
        lastLyricLayoutDiagnosticsLogAt = now;
        View itemView = findLyricsRecyclerItemView(view);
        View recycler = findContainingLyricsRecyclerView(view);
        int adapterPosition = findLyricsRecyclerAdapterPosition(view);
        LyricsRecyclerGeometry geometry = captureLyricsRecyclerGeometry(
                recycler,
                adapterPosition);
        info(BridgeDebugArea.RENDERER, BridgeEvents.RENDER_STATE_CHANGED, "Official lyric geometry, role=" + role
                + ", adapterPosition=" + adapterPosition
                + ", drawIndex=" + (frame == null ? -1 : frame.lineIndex)
                + ", activeIndex=" + (frame == null ? -1 : frame.activeIndex)
                + ", scaleActiveIndex=" + (frame == null ? -1 : frame.scaleActiveIndex)
                + ", itemHeight=" + (itemView == null ? -1 : itemView.getHeight())
                + ", textMeasuredHeight=" + (view == null ? -1 : view.getMeasuredHeight())
                + ", bottomMargin=" + bottomMarginOf(itemView == null ? view : itemView)
                + ", firstVisiblePosition=" + geometry.firstVisiblePosition
                + ", firstVisibleTop=" + geometry.firstVisibleTop
                + ", targetCenter=" + geometry.targetCenter
                + ", fallbackSlotDp=" + WordLyricRenderConstants.LYRIC_SLOT_HEIGHT_DP
                + ", spacingDp="
                + LyricUiLayoutPolicy.lineSpacingTenthsDp(runtimeLyricUiConfig) / 10f
                + ", wrappedSpacingDp="
                + LyricUiLayoutPolicy.wrappedLineSpacingTenthsDp(
                runtimeLyricUiConfig) / 10f);
    }

    private void maybeLogLyricsRecyclerSetCurrentGeometry(
            int targetIndex,
            LyricsRecyclerGeometry before,
            LyricsRecyclerGeometry after) {
        if (!isLyricVerboseDiagnosticsEnabled()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!LYRIC_VERBOSE_DIAGNOSTICS_ENABLED && now - lastLyricLayoutDiagnosticsLogAt < 750L) {
            return;
        }
        lastLyricLayoutDiagnosticsLogAt = now;
        int beforeCenter = before == null ? Integer.MIN_VALUE : before.targetCenter;
        int afterCenter = after == null ? Integer.MIN_VALUE : after.targetCenter;
        info(BridgeDebugArea.AOD, BridgeEvents.SET_CURRENT_LYRIC_GEOMETRY, "LyricsRecyclerView setCurrentLyric geometry, target=" + targetIndex
                + ", beforeFirst=" + (before == null ? -1 : before.firstVisiblePosition)
                + ", beforeTop=" + (before == null ? 0 : before.firstVisibleTop)
                + ", beforeTargetCenter=" + beforeCenter
                + ", afterFirst=" + (after == null ? -1 : after.firstVisiblePosition)
                + ", afterTop=" + (after == null ? 0 : after.firstVisibleTop)
                + ", afterTargetCenter=" + afterCenter
                + ", targetCenterDelta=" + (beforeCenter == Integer.MIN_VALUE
                || afterCenter == Integer.MIN_VALUE
                ? "unknown"
                : String.valueOf(afterCenter - beforeCenter)));
    }

    private void scheduleLyricsRecyclerOwnershipSnapshots(
            View recycler,
            String event,
            int targetIndex) {
        if (recycler == null || !isLyricVerboseDiagnosticsEnabled()) {
            return;
        }
        maybeLogLyricsRecyclerOwnershipSnapshot(
                recycler,
                nullToEmpty(event) + "-immediate",
                targetIndex);
        recycler.postOnAnimation(() -> maybeLogLyricsRecyclerOwnershipSnapshot(
                recycler,
                nullToEmpty(event) + "-frame",
                targetIndex));
        recycler.postDelayed(() -> maybeLogLyricsRecyclerOwnershipSnapshot(
                recycler,
                nullToEmpty(event) + "-64ms",
                targetIndex), 64L);
    }

    private void maybeLogLyricsRecyclerOwnershipSnapshot(
            View recycler,
            String event,
            int targetIndex) {
        if (recycler == null || !isLyricVerboseDiagnosticsEnabled()) {
            return;
        }
        LyricsRecyclerGeometry geometry = captureLyricsRecyclerGeometry(recycler, targetIndex);
        Object scrollState = invokeNoArgByName(recycler, "getScrollState");
        boolean modulePositionOwner = shouldModulePositionLyricsRecycler();
        info(BridgeDebugArea.AOD, BridgeEvents.AOD_TRANSITION, "LyricsRecyclerView ownership snapshot"
                + " | event=" + shortenForLog(event)
                + ", rvId=" + objectId(recycler)
                + ", owner=" + (modulePositionOwner ? "module-aod-fallback" : "systemui")
                + ", officialIndex=" + readLyricsRecyclerCurrentIndex(recycler)
                + ", targetIndex=" + targetIndex
                + ", children=" + geometry.childCount
                + ", first=" + geometry.firstVisiblePosition
                + ", last=" + geometry.lastVisiblePosition
                + ", firstTop=" + geometry.firstVisibleTop
                + ", targetCenter=" + geometry.targetCenter
                + ", officialOffset=" + readIntField(recycler, "B", Integer.MIN_VALUE)
                + ", scrollState=" + String.valueOf(scrollState)
                + ", attached=" + recycler.isAttachedToWindow()
                + ", shown=" + recycler.isShown()
                + ", visibility=" + recycler.getVisibility()
                + ", size=" + recycler.getWidth() + "x" + recycler.getHeight()
                + ", alpha=" + recycler.getAlpha()
                + ", aod=" + isAodLowFrameRateLyricMode()
                + ", interactive=" + isScreenInteractiveForWakeLock());
    }

    private void maybeLogRecyclerScrollStabilize(View recycler, String reason) {
        if (!isLyricVerboseDiagnosticsEnabled()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!LYRIC_VERBOSE_DIAGNOSTICS_ENABLED && now - lastRecyclerScrollStabilizeLogAt < 1_500L) {
            return;
        }
        lastRecyclerScrollStabilizeLogAt = now;
        info(BridgeDebugArea.AOD, BridgeEvents.RECYCLER_SCROLL_STABILIZED, "Stabilized LyricsRecyclerView scroll, reason=" + reason
                + ", index=" + lastLyricsRecyclerIndex
                + ", recycler=" + describeViewForLog(recycler));
    }

    private void maybeLogForcedLyricsRecyclerAlign(
            View recycler,
            int targetIndex,
            String reason) {
        if (!isLyricVerboseDiagnosticsEnabled()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!LYRIC_VERBOSE_DIAGNOSTICS_ENABLED && now - lastLyricsRecyclerForceAlignLogAt < 1_500L) {
            return;
        }
        lastLyricsRecyclerForceAlignLogAt = now;
        info(BridgeDebugArea.AOD, BridgeEvents.SURFACE_STATE_CHANGED, "Force-aligned LyricsRecyclerView, reason=" + reason
                + ", targetIndex=" + targetIndex
                + ", recycler=" + describeViewForLog(recycler));
    }

    private void maybeLogSeedlingPlaybackState(int state, long storedPosition, long computedPosition, float speed) {
        if (!isLyricVerboseDiagnosticsEnabled()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!LYRIC_VERBOSE_DIAGNOSTICS_ENABLED
                && state == lastLoggedSystemUiPlaybackState
                && now - lastSeedlingPlaybackStateLogAt < 5_000L) {
            return;
        }
        lastLoggedSystemUiPlaybackState = state;
        lastSeedlingPlaybackStateLogAt = now;
        info(BridgeDebugArea.MEDIA, BridgeEvents.SESSION_REDUCED, "Seedling playback state=" + state
                + ", playing=" + lastPlaybackIsPlaying
                + ", storedPosition=" + storedPosition
                + ", computedPosition=" + computedPosition
                + ", speed=" + speed);
    }

    private void maybeLogIgnoredStalePlaybackPositionAfterTrackReset(
            long storedPosition,
            long computedPosition,
            long previousPosition) {
        if (!isLyricLayoutDiagnosticsEnabled()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!LYRIC_VERBOSE_DIAGNOSTICS_ENABLED && now - lastStalePlaybackPositionIgnoredLogAt < 1_500L) {
            return;
        }
        lastStalePlaybackPositionIgnoredLogAt = now;
        info(BridgeDebugArea.MEDIA, BridgeEvents.SESSION_REDUCED, "Ignored stale SystemUI playback position after track reset, previousPosition="
                + previousPosition
                + ", storedPosition=" + storedPosition
                + ", computedPosition=" + computedPosition);
    }

    private void maybeLogActiveRefresh(
            long position, String line, int candidates, int attached, int visible, int updated) {
        if (!isLyricVerboseDiagnosticsEnabled()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!LYRIC_VERBOSE_DIAGNOSTICS_ENABLED && now - lastActiveRefreshLogAt < 3_000L) {
            return;
        }
        lastActiveRefreshLogAt = now;
        info(BridgeDebugArea.RENDERER, BridgeEvents.RENDER_STATE_CHANGED, "Refreshed active lyric renderer at position=" + position
                + ", candidates=" + candidates
                + ", attached=" + attached
                + ", visible=" + visible
                + ", updated=" + updated
                + ", line=" + line);
    }

    private void maybeLogRecyclerIndex(int index) {
        if (!isLyricVerboseDiagnosticsEnabled()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!LYRIC_VERBOSE_DIAGNOSTICS_ENABLED && now - lastRecyclerLogAt < 1_000L) {
            return;
        }
        lastRecyclerLogAt = now;
        info(BridgeDebugArea.AOD, BridgeEvents.SURFACE_STATE_CHANGED, "LyricsRecyclerView current index=" + index);
    }

    private static boolean isLyricLayoutDiagnosticsEnabled() {
        return StructuredBridgeLog.isMasterEnabled()
                || LYRIC_VERBOSE_DIAGNOSTICS_ENABLED
                || Log.isLoggable(TAG, Log.DEBUG);
    }

    private static boolean isLyricVerboseDiagnosticsEnabled() {
        return LYRIC_VERBOSE_DIAGNOSTICS_ENABLED || Log.isLoggable(TAG, Log.VERBOSE);
    }

    private static boolean isLyricParseTraceEnabled() {
        return LYRIC_PARSE_TRACE_ENABLED || Log.isLoggable(LYRIC_PARSE_TRACE_TAG, Log.VERBOSE);
    }

    private static LyricsRecyclerGeometry captureLyricsRecyclerGeometry(
            View recycler, int targetIndex) {
        if (!(recycler instanceof ViewGroup)) {
            return LyricsRecyclerGeometry.EMPTY;
        }
        ViewGroup group = (ViewGroup) recycler;
        int childCount = group.getChildCount();
        int firstVisiblePosition = Integer.MAX_VALUE;
        int lastVisiblePosition = -1;
        int firstVisibleTop = 0;
        int targetCenter = Integer.MIN_VALUE;
        RectF targetBounds = new RectF();
        for (int i = 0; i < childCount; i++) {
            View child = group.getChildAt(i);
            int position = readRecyclerChildPosition(recycler, child);
            if (position >= 0 && position < firstVisiblePosition) {
                firstVisiblePosition = position;
                firstVisibleTop = child.getTop();
            }
            if (position > lastVisiblePosition) {
                lastVisiblePosition = position;
            }
            if (position == targetIndex) {
                targetCenter = OfficialLyricTextRenderer.mapMainLyricBounds(child, recycler, targetBounds, false)
                        ? Math.round(targetBounds.centerY())
                        : child.getTop() + Math.round(lyricMainAnchorCenterInItem(child));
            }
        }
        if (firstVisiblePosition == Integer.MAX_VALUE) {
            firstVisiblePosition = -1;
        }
        return new LyricsRecyclerGeometry(
                firstVisiblePosition,
                lastVisiblePosition,
                firstVisibleTop,
                targetCenter,
                childCount);
    }

    private static int bottomMarginOf(View view) {
        if (view == null) {
            return 0;
        }
        ViewGroup.LayoutParams params = view.getLayoutParams();
        return params instanceof ViewGroup.MarginLayoutParams
                ? ((ViewGroup.MarginLayoutParams) params).bottomMargin
                : 0;
    }

    private static String shortenForLog(String text) {
        if (text == null) {
            return "";
        }
        String normalized = text.replace('\n', ' ').replace('\r', ' ').trim();
        return normalized.length() <= 80 ? normalized : normalized.substring(0, 77) + "...";
    }

    private static String sanitizeForOplusLyric(String rawLyric) {
        return OplusLyricNormalizer.normalizeForOfficialList(rawLyric);
    }

    private static String getText(MediaMetadata metadata, String key) {
        if (metadata == null || TextUtils.isEmpty(key)) {
            return "";
        }
        CharSequence value = metadata.getText(key);
        if (value == null) {
            return "";
        }
        return value.toString().trim();
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) {
            if (!TextUtils.isEmpty(value)) {
                return value;
            }
        }
        return "";
    }

    private static String normalizeLooseMetadataText(String value) {
        if (TextUtils.isEmpty(value)) {
            return "";
        }
        String trimmed = value.trim().toLowerCase(Locale.ROOT);
        StringBuilder builder = new StringBuilder(trimmed.length());
        for (int i = 0; i < trimmed.length(); i++) {
            char character = trimmed.charAt(i);
            if (Character.isLetterOrDigit(character) || character > 0x7F) {
                builder.append(character);
            }
        }
        return builder.toString();
    }

    private static void traceLyricParse(String message) {
        if (!isLyricParseTraceEnabled()) {
            return;
        }
        String value = LyricModelTraceSupport.sanitizeTraceMessage(message);
        for (String chunk : LyricLogFormatter.chunks(value, LYRIC_PARSE_TRACE_CHUNK_SIZE)) {
            Log.i(
                    LYRIC_PARSE_TRACE_TAG,
                    LyricLogFormatter.format(
                            logProcessName,
                            LyricLogFormatter.Area.PARSER,
                            "trace",
                            chunk));
        }
    }

    private static boolean containsAny(String value, String... needles) {
        if (TextUtils.isEmpty(value)) {
            return false;
        }
        for (String needle : needles) {
            if (!TextUtils.isEmpty(needle) && value.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isShortStandaloneLyricLine(WordLine line) {
        return line != null && isShortStandaloneLyricText(line.text);
    }

    private static boolean isShortStandaloneLyricText(String text) {
        String normalized = WordLyricRenderSupport.normalizeLine(text);
        if (TextUtils.isEmpty(normalized) || normalized.length() > 18) {
            return false;
        }
        for (int i = 0; i < normalized.length(); i++) {
            if (Character.isWhitespace(normalized.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private void rememberSystemUiLyricLoadContext(
            Object owner,
            Object keyArg,
            MediaMetadata metadata,
            String packageName,
            String title,
            String artist) {
        if (owner == null
                || !(keyArg instanceof String)
                || metadata == null) {
            return;
        }
        Method refreshMethod = resolveSystemUiMetadataRefreshMethod(owner);
        if (refreshMethod == null) {
            return;
        }
        latestSystemUiLyricLoadContext = new SystemUiLyricLoadContext(
                owner,
                refreshMethod,
                (String) keyArg,
                metadata,
                packageName,
                title,
                artist,
                SystemClock.elapsedRealtime());
    }

    private Method resolveSystemUiMetadataRefreshMethod(Object owner) {
        Method cached = systemUiMetadataRefreshMethod;
        if (cached != null && cached.getDeclaringClass().isInstance(owner)) {
            return cached;
        }
        Class<?> ownerClass = owner.getClass();
        Method candidate = null;
        for (Method method : ownerClass.getDeclaredMethods()) {
            Class<?>[] parameterTypes = method.getParameterTypes();
            if (java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    || method.getReturnType() != void.class
                    || parameterTypes.length != 2
                    || parameterTypes[0] != String.class
                    || parameterTypes[1] != MediaMetadata.class) {
                continue;
            }
            if ("onMetaDataChanged".equals(method.getName())) {
                candidate = method;
                break;
            }
            if (candidate == null) {
                candidate = method;
            }
        }
        if (candidate == null) {
            if (!systemUiMetadataRefreshMethodUnavailableLogged) {
                systemUiMetadataRefreshMethodUnavailableLogged = true;
                warn(
                        LyricLogFormatter.Area.SYSTEM_UI,
                        "metadata-refresh-unavailable",
                        "No SystemUI metadata refresh method for lyric reload");
            }
            return null;
        }
        candidate.setAccessible(true);
        systemUiMetadataRefreshMethod = candidate;
        return candidate;
    }

    private static String nullToEmpty(String value) {
        return OfficialLyricViewportSupport.nullToEmpty(value);
    }

    private static int dp(Context context, float value) {
        return OfficialLyricViewportSupport.dp(context, value);
    }

    private static float sp(Context context, float value) {
        return OfficialLyricViewportSupport.sp(context, value);
    }

    void info(BridgeDebugArea area, String event, String message) {
        StructuredBridgeLog.info(area, event, message);
    }

    private void artworkProbe(String stage, Supplier<String> details) {
        StructuredBridgeLog.debug(
                BridgeDebugArea.MEDIA,
                BridgeEvents.ARTWORK_PROBE + '_' + nullToEmpty(stage),
                () -> "stage=" + nullToEmpty(stage) + " | "
                        + (details == null ? "" : nullToEmpty(details.get())));
    }

    private static boolean isLxPlayerPackage(String packageName) {
        return PlayerSystemUiPolicy.LX_MUSIC.equals(packageName)
                || PlayerSystemUiPolicy.LX_WALNUT.equals(packageName);
    }

    void infoAlways(BridgeDebugArea area, String event, String message) {
        StructuredBridgeLog.infoAlways(area, event, message);
    }

    private void settingsInfo(String message) {
        StructuredBridgeLog.infoAlways(
                BridgeDebugArea.BOOTSTRAP,
                BridgeEvents.SETTINGS_APPLIED,
                message);
    }

    private void translationButtonDebug(String message) {
        StructuredBridgeLog.debug(
                BridgeDebugArea.PLAYER_SPECIAL,
                BridgeEvents.DETAIL,
                () -> message);
    }

    private void warn(LyricLogFormatter.Area area, String event, String message) {
        StructuredBridgeLog.warn(
                mapLogArea(area),
                event == null || event.isEmpty() ? BridgeEvents.DETAIL : event,
                message);
    }

    void error(String message, Throwable throwable) {
        StructuredBridgeLog.error(message, throwable);
    }

    private void configureBridgeDiagnostics(BridgeDebugConfig nextConfig) {
        StructuredBridgeLog.setLogTagForcesDebug(Log.isLoggable(TAG, Log.DEBUG));
        StructuredBridgeLog.configure(
                nextConfig,
                logProcessName,
                this::writeLogcat,
                this::writeFrameworkLog);
    }

    private void loadBridgeDebugSettings(Context context) {
        if (context == null) {
            return;
        }
        Context appContext = context.getApplicationContext();
        if (appContext == null) {
            appContext = context;
        }
        applyBridgeDebugConfig(
                BridgeDebugConfig.load(appContext.getSharedPreferences(
                        BridgeDebugConfig.PREFS_NAME,
                        Context.MODE_PRIVATE)),
                "systemui-preferences");
    }

    private void handleBridgeDebugSettingsChanged(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        BridgeDebugConfig config = BridgeDebugConfig.fromIntent(
                intent,
                StructuredBridgeLog.config());
        Context appContext = context.getApplicationContext();
        if (appContext == null) {
            appContext = context;
        }
        BridgeDebugConfig.save(
                appContext.getSharedPreferences(
                        BridgeDebugConfig.PREFS_NAME,
                        Context.MODE_PRIVATE),
                config);
        applyBridgeDebugConfig(config, "settings-broadcast");
        sendDebugSettingsApplyResult(intent, true, config, "applied");
    }

    private void applyBridgeDebugConfig(BridgeDebugConfig config, String source) {
        BridgeDebugConfig next = config == null ? BridgeDebugConfig.disabled() : config;
        BridgeDebugConfig previous = StructuredBridgeLog.config();
        boolean reconfigure = BridgeDebugApplyPolicy.shouldReconfigure(previous, next);
        boolean announce = BridgeDebugApplyPolicy.shouldAnnounce(
                previous, next, bridgeDebugConfigAnnounced, source);
        if (reconfigure || !bridgeDebugConfigAnnounced) {
            configureBridgeDiagnostics(next);
        } else {
            StructuredBridgeLog.setLogTagForcesDebug(Log.isLoggable(TAG, Log.DEBUG));
        }
        if (SYSTEMUI_PACKAGE.equals(logProcessName)) {
            dynamicArtworkRuntime.onDiagnosticsChanged();
        }
        if (!announce) {
            return;
        }
        bridgeDebugConfigAnnounced = true;
        StructuredBridgeLog.infoAlways(
                BridgeDebugArea.BOOTSTRAP,
                BridgeEvents.DEBUG_CONFIG_APPLIED,
                "Applied bridge debug logging"
                        + " | source=" + nullToEmpty(source)
                        + ", revision=" + next.revision
                        + ", master=" + next.masterEnabled
                        + ", areas=" + next.enabledAreasLabel());
    }

    @SuppressWarnings("deprecation")
    private void sendDebugSettingsApplyResult(
            Intent intent,
            boolean applied,
            BridgeDebugConfig config,
            String reason) {
        if (intent == null) {
            return;
        }
        ResultReceiver receiver = intent.getParcelableExtra(LyricUiSettings.EXTRA_RESULT_RECEIVER);
        if (receiver == null) {
            return;
        }
        Bundle result = new Bundle();
        result.putBoolean(LyricUiSettings.RESULT_APPLIED, applied);
        result.putLong(
                LyricUiSettings.RESULT_CONFIG_REVISION,
                intent.getLongExtra(LyricUiSettings.EXTRA_CONFIG_REVISION, -1L));
        result.putString(LyricUiSettings.RESULT_PROCESS, logProcessName);
        result.putString(LyricUiSettings.RESULT_REASON, nullToEmpty(reason));
        if (config != null) {
            config.putStatus(result);
        }
        try {
            receiver.send(
                    applied
                            ? LyricUiSettings.RESULT_SETTINGS_APPLIED
                            : LyricUiSettings.RESULT_SETTINGS_REJECTED,
                    result);
        } catch (Throwable throwable) {
            warn(
                    LyricLogFormatter.Area.SETTINGS,
                    "debug-settings-ack-failed",
                    "Could not acknowledge debug settings"
                            + " | error=" + throwable.getClass().getSimpleName());
        }
    }

    private void writeLogcat(int level, String tag, String message, Throwable throwable) {
        if (throwable != null) {
            Log.println(level, tag, message);
            Log.e(tag, message, throwable);
        } else {
            Log.println(level, tag, message);
        }
    }

    private void writeFrameworkLog(int level, String tag, String message, Throwable throwable) {
        if (throwable != null) {
            log(level, tag, message, throwable);
        } else {
            log(level, tag, message);
        }
    }

    private static BridgeDebugArea mapLogArea(LyricLogFormatter.Area area) {
        if (area == null) {
            return BridgeDebugArea.MEDIA;
        }
        switch (area) {
            case LIFECYCLE:
            case HOOK:
            case SETTINGS:
                return BridgeDebugArea.BOOTSTRAP;
            case PLAYER:
            case TRANSACTION:
            case SYSTEM_UI:
            case SCREEN:
                return BridgeDebugArea.MEDIA;
            case PROVIDER:
            case PARSER:
                return BridgeDebugArea.LYRIC;
            case RENDER:
            case RECYCLER:
                return BridgeDebugArea.RENDERER;
            case AOD:
                return BridgeDebugArea.AOD;
            case TRANSLATION:
                return BridgeDebugArea.PLAYER_SPECIAL;
            default:
                return BridgeDebugArea.MEDIA;
        }
    }

    static final class SystemUiLyricLoadContext {
        final WeakReference<Object> owner;
        final Method refreshMethod;
        final String key;
        final WeakReference<MediaMetadata> metadata;
        final String packageName;
        final String title;
        final String artist;
        final long observedAtElapsedMillis;

        SystemUiLyricLoadContext(
                Object owner,
                Method refreshMethod,
                String key,
                MediaMetadata metadata,
                String packageName,
                String title,
                String artist,
                long observedAtElapsedMillis) {
            this.owner = new WeakReference<>(owner);
            this.refreshMethod = refreshMethod;
            this.key = nullToEmpty(key);
            this.metadata = new WeakReference<>(metadata);
            this.packageName = nullToEmpty(packageName);
            this.title = nullToEmpty(title);
            this.artist = nullToEmpty(artist);
            this.observedAtElapsedMillis = observedAtElapsedMillis;
        }
    }


    static final class OplusMediaWhitelistBypassList extends AbstractList<String> {
        private final ArrayList<String> baseValues = new ArrayList<>();

        OplusMediaWhitelistBypassList(List<?> delegate) {
            if (delegate != null) {
                for (Object value : delegate) {
                    if (value != null) {
                        addIfAbsent(baseValues, value.toString());
                    }
                }
            }
        }

        private static void addIfAbsent(List<String> target, String value) {
            if (value != null && !value.isEmpty() && !target.contains(value)) {
                target.add(value);
            }
        }

        private ArrayList<String> effectiveValues() {
            ArrayList<String> effective = new ArrayList<>(baseValues);
            if (ZhiBridgeRuntime.systemMediaWhitelistEnabled()) {
                for (String packageName : ZhiBridgeRuntime.packages().toArray(new String[0])) {
                    addIfAbsent(effective, packageName);
                }
            }
            return effective;
        }

        @Override
        public String get(int index) {
            return effectiveValues().get(index);
        }

        @Override
        public int size() {
            return effectiveValues().size();
        }

        @Override
        public boolean contains(Object object) {
            return effectiveValues().contains(object);
        }

        @Override
        public String toString() {
            return effectiveValues().toString();
        }
    }

    private static final class MetadataTrackIdentity {
        final String title;
        final String artist;
        final boolean saltRelay;

        MetadataTrackIdentity(String title, String artist, boolean saltRelay) {
            this.title = title;
            this.artist = artist;
            this.saltRelay = saltRelay;
        }
    }

    private static final class NormalizedTextSnapshot {
        final CharSequence source;
        final int length;
        final int contentHash;
        final String normalized;

        NormalizedTextSnapshot(
                CharSequence source, int length, int contentHash, String normalized) {
            this.source = source;
            this.length = length;
            this.contentHash = contentHash;
            this.normalized = normalized;
        }
    }

    private static final class BoundLyricFrameStamp {
        final WordLyricModel model;
        final WeakReference<View> recycler;
        final int bindEpoch;
        final int contentHash;
        final int surfaceEpoch;
        final int adapterPosition;
        final int lineIndex;

        BoundLyricFrameStamp(
                WordLyricModel model,
                View recycler,
                int bindEpoch,
                int contentHash,
                int surfaceEpoch,
                int adapterPosition,
                int lineIndex) {
            this.model = model;
            this.recycler = new WeakReference<>(recycler);
            this.bindEpoch = bindEpoch;
            this.contentHash = contentHash;
            this.surfaceEpoch = surfaceEpoch;
            this.adapterPosition = adapterPosition;
            this.lineIndex = lineIndex;
        }

        boolean sameIdentity(
                WordLyricModel expectedModel,
                View expectedRecycler,
                int expectedBindEpoch,
                int expectedContentHash,
                int expectedSurfaceEpoch,
                int expectedAdapterPosition,
                int expectedLineIndex) {
            return model == expectedModel
                    && recycler.get() == expectedRecycler
                    && bindEpoch == expectedBindEpoch
                    && contentHash == expectedContentHash
                    && surfaceEpoch == expectedSurfaceEpoch
                    && adapterPosition == expectedAdapterPosition
                    && lineIndex == expectedLineIndex;
        }

        boolean matches(
                WordLyricModel expectedModel,
                View expectedRecycler,
                int expectedBindEpoch,
                int expectedContentHash,
                int expectedSurfaceEpoch,
                int expectedAdapterPosition,
                int expectedLineIndex,
                boolean duplicateText) {
            boolean baseMatch = model == expectedModel
                    && recycler.get() == expectedRecycler
                    && bindEpoch == expectedBindEpoch
                    && contentHash == expectedContentHash
                    && surfaceEpoch == expectedSurfaceEpoch;
            if (!baseMatch || !duplicateText) {
                return baseMatch;
            }
            return expectedAdapterPosition >= 0
                    && adapterPosition == expectedAdapterPosition
                    && expectedLineIndex >= 0
                    && lineIndex == expectedLineIndex;
        }
    }

    private static final class LyricSurfaceReadinessSnapshot {
        final int requiredFrames;
        final int readyFrames;
        final int cohortSignature;
        final int recyclerChildCount;
        final int adapterItemCount;

        LyricSurfaceReadinessSnapshot(
                int requiredFrames,
                int readyFrames,
                int cohortSignature,
                int recyclerChildCount,
                int adapterItemCount) {
            this.requiredFrames = requiredFrames;
            this.readyFrames = readyFrames;
            this.cohortSignature = cohortSignature;
            this.recyclerChildCount = recyclerChildCount;
            this.adapterItemCount = adapterItemCount;
        }
    }

    private static final class LyricSurfaceReadinessState {
        final int epoch;
        final WordLyricModel model;
        final long startedAtElapsedMs;
        int lastCohortSignature;
        int lastRequiredFrames = -1;
        int lastRecyclerChildCount = -1;
        int consecutiveCompleteFrames;
        boolean stableReady;

        LyricSurfaceReadinessState(
                int epoch,
                WordLyricModel model,
                long startedAtElapsedMs) {
            this.epoch = epoch;
            this.model = model;
            this.startedAtElapsedMs = startedAtElapsedMs;
        }

        boolean observe(LyricSurfaceReadinessSnapshot snapshot) {
            int expectedBoundRows = snapshot.adapterItemCount > 0
                    ? Math.min(snapshot.recyclerChildCount, snapshot.adapterItemCount)
                    : snapshot.recyclerChildCount;
            boolean cohortSufficient = snapshot.requiredFrames > 0
                    && snapshot.requiredFrames >= Math.max(1, expectedBoundRows)
                    && (snapshot.adapterItemCount <= 1 || snapshot.recyclerChildCount >= 2);
            boolean complete = cohortSufficient
                    && snapshot.readyFrames == snapshot.requiredFrames;
            boolean sameCohort = complete
                    && snapshot.cohortSignature == lastCohortSignature
                    && snapshot.requiredFrames == lastRequiredFrames
                    && snapshot.recyclerChildCount == lastRecyclerChildCount;
            consecutiveCompleteFrames = complete
                    ? (sameCohort ? consecutiveCompleteFrames + 1 : 1)
                    : 0;
            lastCohortSignature = snapshot.cohortSignature;
            lastRequiredFrames = snapshot.requiredFrames;
            lastRecyclerChildCount = snapshot.recyclerChildCount;
            stableReady = consecutiveCompleteFrames >= 2;
            return stableReady;
        }
    }

    private static final class LyricTextMatch {
        static final LyricTextMatch EMPTY = new LyricTextMatch(null, null);

        final WordLine line;
        final WordLine translationLine;

        LyricTextMatch(WordLine line, WordLine translationLine) {
            this.line = line;
            this.translationLine = translationLine;
        }
    }

}
