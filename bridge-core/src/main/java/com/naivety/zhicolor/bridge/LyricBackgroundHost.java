package com.naivety.zhicolor.bridge;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import com.naivety.zhicolor.bridge.advanced.AdvancedBackdrop;
import com.naivety.zhicolor.bridge.diagnostics.StructuredBridgeLog;
import com.naivety.zhicolor.bridge.diagnostics.BridgeDebugArea;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Background content only. Native lyrics, touch, layout and transitions retain their owners. */
final class LyricBackgroundHost {
    interface Runtime {
        boolean active();
        boolean mediaPlaying();
        MediaController controller();
        default boolean packageActive(String packageName) {
            return packageName == null || packageName.isEmpty()
                    ? active()
                    : ZhiBridgeRuntime.enabledFor(packageName);
        }
        default Context context() {
            return null;
        }
        default boolean bridgeEnabled() {
            return ZhiBridgeRuntime.enabled();
        }
        default boolean appleForegroundCoverNeeded(String packageName) {
            return false;
        }
        default void onAppleBackdropLuminanceChanged(
                boolean active, float lyricsLuminance, float cardLuminance) {
        }
    }
    private static final String TAG = "ZHIBackground";
    private final Runtime runtime;
    private final SystemShapedArtworkPolicy systemShapedArtwork;
    private String reportedState = "";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService mediaWorker = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "ZHIColor-background-media"); thread.setDaemon(true); return thread;
    });
    private final Map<View, BackdropSlot> backgrounds = new IdentityHashMap<>();
    private final Map<View, SectionSlot> sections = new IdentityHashMap<>();
    private static final long UNATTACHED_RETENTION_MS = 5_000L;
    private volatile LyricAppearanceSettings options;
    private Context hostContext, moduleContext;
    private boolean scheduled, mediaPending, staticRetryScheduled;
    private volatile int immersiveBgHostId;
    private DisplayManager displays;
    private final java.util.Set<View> observedTargets = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    private final View.OnAttachStateChangeListener attachmentListener = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View view) { observeTarget(view); stateChanged(); }
        @Override public void onViewDetachedFromWindow(View view) { detach(view); }
    };
    private final View.OnLayoutChangeListener layoutChangeListener = (v, l, t, r, b, ol, ot, or, ob) -> {
        if ((r - l) != (or - ol) || (b - t) != (ob - ot)) {
            stateChanged();
        }
    };
    private final Runnable staticArtRetry = () -> {
        staticRetryScheduled = false;
        refreshSlots();
    };
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { stateChanged(); }
        @Override public void onDisplayRemoved(int id) { stateChanged(); }
        @Override public void onDisplayChanged(int id) { stateChanged(); }
    };
    private PowerManager power;
    private long mediaReadAt, audioSessionReadAt;
    private int generation, missingArtRetries;
    private boolean metadataDirty = true, audioSessionDirty = true;
    private MediaFrame mediaFrame;
    private final MediaControlGlowSynchronizer glowSynchronizer = new MediaControlGlowSynchronizer();
    private final LockscreenMediaCardContrastSynchronizer cardContrastSynchronizer =
            new LockscreenMediaCardContrastSynchronizer();
    private boolean lastPublishedBackdropContrastActive;
    private float lastPublishedLyricsLuminance = -1f;
    private float lastPublishedCardLuminance = -1f;
    private volatile Bitmap nativeFallbackArt;
    private volatile long nativeFallbackArtAtMs;
    private volatile long nativeFallbackMediaGeneration = -1L;
    private volatile java.lang.ref.WeakReference<Bitmap> lastCapturedNativeSourceRef;
    private volatile int lastCapturedNativeGeneration;
    private java.lang.ref.WeakReference<Bitmap> lastConsumedNativeFallbackRef;
    private final java.util.WeakHashMap<Class<?>, java.lang.reflect.Field[]> nativeBitmapFieldCache =
            new java.util.WeakHashMap<>();
    private String lastTrackSignalPlayer = "";
    private long lastTrackSignalAtMs;
    private long lastIdentityChangedAtMs;
    private MediaController mediaController;
    private String mediaIdentity = "";
    private String mediaTrackKey = "";
    private volatile String stableMediaTitle = "";
    private volatile String stableMediaArtist = "";
    private volatile String stableMediaAlbum = "";
    private volatile long stableMediaDurationMs = 0L;
    private long mediaGeneration, metadataRevision;
    private MediaMetadata pendingMetadata;
    private WeakReference<Object> backgroundControllerRef;
    private AudioManager audioManager;
    private boolean playbackCallbackRegistered;
    private final AudioManager.AudioPlaybackCallback playbackCallback = new AudioManager.AudioPlaybackCallback() {
        @Override public void onPlaybackConfigChanged(List<android.media.AudioPlaybackConfiguration> configs) {
            audioSessionDirty = true;
            stateChanged();
        }
    };
    private Boolean lastPublishedShapedEnabled;
    private LyricAppearanceSettings lastPublishedShapedOptions;
    private boolean lastPublishedShapedBridge;
    private volatile String cachedAudioPlayerPackage = "";
    private volatile int cachedAudioPlayerUid = -1;
    private final java.util.concurrent.atomic.AtomicBoolean immediateRefreshPending =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private final Runnable immediateRefresh = () -> {
        immediateRefreshPending.set(false);
        refreshSlots();
        schedule();
    };
    private final Runnable pulse = () -> {
        scheduled = false;
        refreshSlots();
        schedule();
    };

    LyricBackgroundHost(Runtime runtime) {
        this.runtime = runtime;
        this.systemShapedArtwork = new SystemShapedArtworkPolicy(this::shouldForceShapedForPackage);
    }


    private LyricAppearanceSettings ensureOptions() {
        LyricAppearanceSettings current = options;
        if (current != null) return current;
        Context context = hostContext != null ? hostContext : runtime.context();
        if (context == null) return null;
        current = LyricAppearanceSettings.load(context);
        options = current;
        return current;
    }

    private boolean shouldForceShapedForPackage(String packageName) {
        LyricAppearanceSettings current = ensureOptions();
        if (current == null || !runtime.bridgeEnabled() || !runtime.packageActive(packageName)) {
            return false;
        }
        return current.systemShapedArtwork || current.appleBackground;
    }

    private boolean systemShapedOptionEnabled() {
        LyricAppearanceSettings current = ensureOptions();
        return current != null && runtime.bridgeEnabled()
                && (current.systemShapedArtwork || current.appleBackground);
    }

    int backgroundChoice() {
        LyricAppearanceSettings current = ensureOptions();
        return current == null ? LyricAppearanceSettings.SYSTEM : current.background;
    }

    boolean isAppleBackdropActiveFor(String packageName) {
        LyricAppearanceSettings current = ensureOptions();
        return current != null && current.appleBackground
                && runtime.bridgeEnabled()
                && runtime.packageActive(packageName);
    }

    boolean isSystemShapedActiveFor(String packageName) {
        LyricAppearanceSettings current = ensureOptions();
        return current != null && current.systemShapedArtwork
                && runtime.bridgeEnabled()
                && runtime.packageActive(packageName);
    }

    boolean forcesShapedForPackage(String packageName) {
        return shouldForceShapedForPackage(packageName);
    }

    void setAppearanceForTesting(LyricAppearanceSettings settings) {
        this.options = settings;
    }

    /** Native visibility/playback events are immediate; the periodic pulse is only clock correction. */
    private void postImmediateRefresh() {
        if (immediateRefreshPending.compareAndSet(false, true)) {
            main.post(immediateRefresh);
        }
    }

    void stateChanged() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            postImmediateRefresh(); return;
        }
        if (!backgrounds.isEmpty() || !sections.isEmpty() || systemShapedArtwork.hasTrackedModels()) {
            postImmediateRefresh();
        }
    }

    void onViewVisibilityChanged(View view) {
        if (isRelevantForVisibility(view)) {
            stateChanged();
        }
    }

    void onViewWindowVisibilityChanged(View view) {
        if (view != null
                && (backgrounds.containsKey(view)
                || sections.containsKey(view)
                || observedTargets.contains(view))) {
            stateChanged();
        }
    }

    private boolean isRelevantForVisibility(View view) {
        if (view == null) return false;
        if (backgrounds.isEmpty()
                && sections.isEmpty()
                && observedTargets.isEmpty()
                && !systemShapedArtwork.hasTrackedModels()
                && !glowSynchronizer.hasTrackedViews()
                && !cardContrastSynchronizer.hasTrackedViews()) {
            return false;
        }
        if (backgrounds.containsKey(view)
                || sections.containsKey(view)
                || observedTargets.contains(view)
                || glowSynchronizer.tracksView(view)
                || cardContrastSynchronizer.tracksView(view)
                || OfficialLyricViewportSupport.isLyricsRecyclerView(view)) {
            return true;
        }
        for (SectionSlot slot : sections.values()) {
            if (slot != null && slot.aodOwner == view) {
                return true;
            }
        }
        if (view instanceof ViewGroup) {
            for (View bgTarget : backgrounds.keySet()) {
                if (isAncestorView(view, bgTarget)) return true;
            }
            for (View sectionTarget : sections.keySet()) {
                if (isAncestorView(view, sectionTarget)) return true;
            }
        }
        return false;
    }

    private static boolean isAncestorView(View candidateAncestor, View descendant) {
        if (candidateAncestor == null || descendant == null) return false;
        android.view.ViewParent cur = descendant.getParent();
        int hops = 0;
        while (cur != null && hops < 24) {
            if (cur == candidateAncestor) return true;
            cur = cur.getParent();
            hops++;
        }
        return false;
    }

    void settings(Context context) {
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post(() -> settings(context)); return; }
        hostContext = context;
        options = LyricAppearanceSettings.loadRuntime(context);
        if (options.anyBackgroundEnabled()) {
            power = context.getSystemService(PowerManager.class);
            if (displays == null) {
                displays = context.getSystemService(DisplayManager.class);
                if (displays != null) displays.registerDisplayListener(displayListener, main);
            }
        }
        boolean nextShaped = systemShapedOptionEnabled();
        systemShapedArtwork.setEnabled(nextShaped);
        lastPublishedShapedEnabled = nextShaped;
        lastPublishedShapedOptions = options;
        lastPublishedShapedBridge = runtime.bridgeEnabled();
        reportState();
        for (View target : backgrounds.keySet()) target.invalidate();
        refreshSlots();
        schedule();
    }


    void observeSection(Object section) {
        observeSection(section, null);
    }
    void observeSection(Object section, ViewGroup container) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(() -> observeSection(section, container)); return;
        }
        Object lyric = field(section, "n");
        if (container != null) {
            recordBgHost(container);
            observeMediaContainer(container, lyric instanceof View ? (View) lyric : null);
            sections.put(container, new SectionSlot(container, lyric instanceof View ? (View) lyric : null, section));
        }
        observeBackgroundController(field(section, "x"), null, null);
        reportState();
    }
    /** The native bound section remains the owner even when its lyric child is GONE. */
    void observeMediaContainer(View container) { observeMediaContainer(container, null); }
    private void observeMediaContainer(View container, View aodOwner) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(() -> observeMediaContainer(container, aodOwner)); return;
        }
        if (options == null) settings(container.getContext());
        sections.put(container, new SectionSlot(container, aodOwner, null));
        stateChanged();
    }
    void observeBackgroundController(Object controller, Object previous, Object next) {
        if (controller == null) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(() -> observeBackgroundController(controller, previous, next)); return;
        }
        backgroundControllerRef = new WeakReference<>(controller);
        recordBgHost(field(controller, "h"));
        observeRenderer(field(controller, "i"));
        observeRenderer(previous);
        observeRenderer(next);
        if (!backgrounds.isEmpty()) refreshSlots();
        schedule();
    }
    private void recordBgHost(Object hostCandidate) {
        if (!(hostCandidate instanceof ViewGroup group)) return;
        if (group.getId() != View.NO_ID) {
            immersiveBgHostId = group.getId();
        }
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child != null) observeTarget(child);
        }
    }
    private void observeRenderer(Object renderer) {
        View result = invokeRendererTargetView(renderer);
        if (result != null) observeTarget(result);
    }




    /** Also catches a reused native surface whose controller bind preceded hook installation. */
    void observeAttached(View target) {
        if ("com.oplus.systemui.plugins.shared.template.component.media.view.q".equals(target.getClass().getName())) {
            if (immersiveBgHostId == 0 && target.getParent() instanceof View parent && parent.getId() != View.NO_ID) {
                immersiveBgHostId = parent.getId();
            }
            observeTarget(target);
            stateChanged();
        } else if (immersiveBgHostId != 0
                && target.getParent() instanceof View parent
                && parent.getId() == immersiveBgHostId) {
            observeTarget(target);
            stateChanged();
        }
    }
    private void observeTarget(View target) {
        if (options == null) settings(target.getContext());
        if (observedTargets.add(target)) {
            target.addOnAttachStateChangeListener(attachmentListener);
            target.addOnLayoutChangeListener(layoutChangeListener);
        }
        if (!backgrounds.containsKey(target)) {
            backgrounds.put(target, new BackdropSlot(target));
            Log.i(TAG, "background host attached: " + target.getClass().getName());
        }
        stateChanged();
    }

    MediaControlGlowSynchronizer glowSynchronizer() {
        return glowSynchronizer;
    }

    LockscreenMediaCardContrastSynchronizer cardContrastSynchronizer() {
        return cardContrastSynchronizer;
    }

    void trackIdentityChanged(String playerPackage) {
        final String nextPlayer = playerPackage != null ? playerPackage : "";
        Runnable action = () -> {
            metadataRevision++;
            metadataDirty = true;
            missingArtRetries = 0;
            lastTrackSignalPlayer = nextPlayer;
            lastTrackSignalAtMs = android.os.SystemClock.elapsedRealtime();
            if (mediaFrame == null || mediaFrame.art == null || mediaFrame.artMissing
                    || !Objects.equals(mediaFrame.player, lastTrackSignalPlayer)) {
                schedule();
            } else {
                postImmediateRefresh();
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run();
        } else {
            main.post(action);
        }
    }

    void detach(View target) {
        if (target == null) return;
        boolean removedSection = sections.remove(target) != null;
        BackdropSlot backdrop = backgrounds.remove(target);
        if (backdrop != null) backdrop.release();
        if (!removedSection
                && backdrop == null
                && !observedTargets.contains(target)
                && !glowSynchronizer.tracksView(target)
                && !cardContrastSynchronizer.tracksView(target)) {
            return;
        }
        stateChanged();
        syncControlGlow();
        syncBackdropContrast();
    }
    void reset() {
        systemShapedArtwork.reset();
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post(this::resetViews); return; }
        resetViews();
    }
    private void resetViews() {
        generation++;
        immersiveBgHostId = 0;
        main.removeCallbacks(pulse);
        main.removeCallbacks(immediateRefresh);
        immediateRefreshPending.set(false);
        main.removeCallbacks(staticArtRetry);
        scheduled = false;
        staticRetryScheduled = false;
        setPlaybackCallbackRegistered(false);
        for (BackdropSlot slot : new ArrayList<>(backgrounds.values())) slot.release();
        backgroundControllerRef = null;
        backgrounds.clear(); sections.clear(); mediaFrame = null;
        for (View target : new ArrayList<>(observedTargets)) {
            target.removeOnAttachStateChangeListener(attachmentListener);
            target.removeOnLayoutChangeListener(layoutChangeListener);
        }
        observedTargets.clear();
        mediaController = null; mediaIdentity = ""; mediaTrackKey = ""; pendingMetadata = null;
        stableMediaTitle = ""; stableMediaArtist = ""; stableMediaAlbum = ""; stableMediaDurationMs = 0L;
        BridgeArtworkSnapshot.clear();
        metadataDirty = true; audioSessionDirty = true; missingArtRetries = 0;
        mediaReadAt = 0L; audioSessionReadAt = 0L;
        lastPublishedShapedEnabled = null; lastPublishedShapedOptions = null;
        mediaGeneration++; metadataRevision++;
        nativeFallbackArt = null;
        nativeFallbackArtAtMs = 0L;
        nativeFallbackMediaGeneration = -1L;
        lastTrackSignalPlayer = "";
        lastTrackSignalAtMs = 0L;
        glowSynchronizer.reset();
        cardContrastSynchronizer.reset();
        lastPublishedBackdropContrastActive = false;
        lastPublishedLyricsLuminance = -1f;
        lastPublishedCardLuminance = -1f;
        syncControlGlow();
        runtime.onAppleBackdropLuminanceChanged(false, -1f, -1f);
    }
    private boolean enabled() { return options != null && options.appleBackground && runtime.active(); }
    Object nativeBackgroundModelBuilt(Object builder, Object nativeModel) {
        systemShapedArtwork.setEnabledWithoutPublish(systemShapedOptionEnabled());
        boolean capturedFallback = captureNativeArtworkBitmap(builder, nativeModel);
        if (capturedFallback && (mediaFrame == null || mediaFrame.artMissing)) {
            metadataDirty = true;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            postImmediateRefresh();
        } else if (capturedFallback && (mediaFrame == null || mediaFrame.artMissing)) {
            schedule();
        }
        return systemShapedArtwork.modelBuilt(builder, nativeModel);
    }
    private boolean interactive() {
        return power != null && power.isInteractive();
    }


    private boolean displayOn(View target) {
        Display display = target.getDisplay();
        return display != null && display.getState() == Display.STATE_ON;
    }
    private boolean displayVisible(View target) {
        Display display = target.getDisplay();
        return display != null && LyricBackgroundSurfacePolicy.displayVisible(display.getState());
    }
    private boolean hasVisibleMedia() {
        if (!enabled() || !interactive()) return false;
        for (BackdropSlot slot : backgrounds.values()) if (backgroundRunning(slot.target)) return true;
        return false;
    }
    private boolean hasStaticVisibleMedia() {
        if (!enabled()) return false;
        for (BackdropSlot slot : backgrounds.values()) if (backgroundStaticVisible(slot.target)) return true;
        return false;
    }
    private boolean hasMediaSurface() {
        if (!enabled()) return false;
        for (SectionSlot slot : sections.values())
            if (slot.target.isAttachedToWindow() && slot.target.isShown()
                    && slot.target.getWindowVisibility() == View.VISIBLE) return true;
        return LyricBackgroundSurfacePolicy.visible(enabled(), false, hasVisibleBackground());
    }
    private boolean hasVisibleBackground() {
        for (BackdropSlot slot : backgrounds.values()) {
            View target = slot.target;
            if (target.isAttachedToWindow() && target.isShown()
                    && target.getWindowVisibility() == View.VISIBLE) return true;
        }
        return false;
    }
    private boolean backgroundEligible(View target) {
        return hasMediaSurface() && target.isAttachedToWindow() && target.isShown()
                && target.getWindowVisibility() == View.VISIBLE;
    }
    private boolean backgroundRunning(View target) {
        return LyricBackgroundSurfacePolicy.running(backgroundEligible(target), interactive(), displayOn(target));
    }
    private boolean backgroundStaticVisible(View target) {
        return LyricBackgroundSurfacePolicy.staticVisible(backgroundEligible(target), displayVisible(target));
    }
    /** OEM lyric styling can remain AOD-styled on an awake screen; it never gates the backdrop. */
    void nativeAodChanged(View owner) { stateChanged(); }



    private void refreshSlots() {
        boolean nextShapedEnabled = systemShapedOptionEnabled();
        boolean currentBridgeEnabled = runtime.bridgeEnabled();
        if (lastPublishedShapedEnabled == null
                || lastPublishedShapedEnabled != nextShapedEnabled
                || lastPublishedShapedOptions != options
                || lastPublishedShapedBridge != currentBridgeEnabled) {
            systemShapedArtwork.setEnabled(nextShapedEnabled);
            lastPublishedShapedEnabled = nextShapedEnabled;
            lastPublishedShapedOptions = options;
            lastPublishedShapedBridge = currentBridgeEnabled;
        }
        synchronizeMediaController();
        long now = SystemClock.uptimeMillis();
        for (SectionSlot slot : new ArrayList<>(sections.values())) {
            if ((slot.everAttached && !slot.target.isAttachedToWindow())
                    || (!slot.everAttached && !slot.target.isAttachedToWindow()
                    && now - slot.observedAt > UNATTACHED_RETENTION_MS)) {
                sections.remove(slot.target);
            } else slot.everAttached |= slot.target.isAttachedToWindow();
        }
        boolean visible = enabled() && hasVisibleMedia();
        boolean staticVisibleAny = visible || hasStaticVisibleMedia();
        setPlaybackCallbackRegistered(visible);
        for (BackdropSlot slot : new ArrayList<>(backgrounds.values())) {
            if (slot.everAttached && !slot.target.isAttachedToWindow()) { detach(slot.target); continue; }
            if (!slot.everAttached && !slot.target.isAttachedToWindow()
                    && now - slot.observedAt > UNATTACHED_RETENTION_MS) { detach(slot.target); continue; }
            slot.everAttached |= slot.target.isAttachedToWindow();
            boolean active = backgroundRunning(slot.target);
            boolean staticVisible = active || backgroundStaticVisible(slot.target);
            if (staticVisible) slot.ensureContent();
            boolean eligible = slot.content != null && backgroundEligible(slot.target);
            if (slot.content != null) {
                slot.content.setOptions(true, options.backgroundAnimation);
                slot.content.setStaticVisible(staticVisible);
                slot.content.setActive(active);
                if (staticVisible) {
                    layout(slot.view, slot.target);
                    slot.overlay.setBounds(0, 0, slot.target.getWidth(), slot.target.getHeight());
                    if (slot.foregroundWrapper != null && slot.target.getForeground() == slot.foregroundWrapper) {
                        slot.foregroundWrapper.setBounds(0, 0, slot.target.getWidth(), slot.target.getHeight());
                    }
                    slot.playback();
                }
                if (!backgroundEligible(slot.target)) slot.handoffStarted = 0L;
            } else {
                slot.handoffStarted = 0L;
            }
            slot.updateOverlay(eligible);
            syncNativeRendererAnimation(slot, eligible && slot.isOverlayOpaque());
        }
        if (!visible) { main.removeCallbacks(pulse); scheduled = false; }
        if (!staticVisibleAny) { main.removeCallbacks(staticArtRetry); staticRetryScheduled = false; }
        if (staticVisibleAny && !mediaPending) {
            boolean needMetadata = metadataDirty
                    || pendingMetadata != null
                    || shouldRetryMetadata(mediaFrame, missingArtRetries, mediaReadAt, now);
            if (needMetadata) {
                readMedia(true, visible);
            } else if (visible) {
                boolean needAudioSession = (audioSessionDirty && now - audioSessionReadAt >= 300L)
                        || (runtime.mediaPlaying() && mediaFrame.session <= 0 && now - audioSessionReadAt >= 2000L);
                if (needAudioSession) {
                    readMedia(false, true);
                }
            }
        }
        syncControlGlow();
        syncBackdropContrast();
        reportState();
    }
    private void reportState() {
        StringBuilder status = new StringBuilder("choice=")
                .append(options == null ? -1 : options.background)
                .append(", enabled=").append(enabled()).append(", interactive=").append(interactive())
                .append(", animation=").append(options != null && options.backgroundAnimation)
                .append(", sections=").append(sections.size()).append(", targets=").append(backgrounds.size());
        for (BackdropSlot slot : backgrounds.values()) {
            status.append("; ").append(slot.target.getClass().getName())
                    .append(" attached=").append(slot.target.isAttachedToWindow())
                    .append(" shown=").append(slot.target.isShown())
                    .append(" size=").append(slot.target.getWidth()).append('x').append(slot.target.getHeight())
                    .append(" eligible=").append(backgroundEligible(slot.target))
                    .append(" displayOn=").append(displayOn(slot.target))
                    .append(" staticVisible=").append(backgroundStaticVisible(slot.target))
                    .append(" running=").append(backgroundRunning(slot.target))
                    .append(" content=").append(slot.content != null)
                    .append(" ready=").append(slot.content != null && slot.content.isReady())
                    .append(" fgWrapped=").append(slot.foregroundWrapper != null
                            && slot.target.getForeground() == slot.foregroundWrapper);
        }
        String next = status.toString();
        if (next.equals(reportedState)) return;
        reportedState = next;
        StructuredBridgeLog.infoAlways(BridgeDebugArea.BOOTSTRAP, "BACKGROUND_STATE", next);
    }
    private void schedule() {
        if (!enabled() || !hasVisibleMedia() || scheduled) return;
        scheduled = true;
        main.postDelayed(pulse, 1000L);
    }
    private void setPlaybackCallbackRegistered(boolean register) {
        if (register == playbackCallbackRegistered) return;
        Context context = hostContext;
        if (context == null) return;
        if (audioManager == null) {
            audioManager = context.getSystemService(AudioManager.class);
        }
        if (audioManager == null) return;
        try {
            if (register) {
                audioManager.registerAudioPlaybackCallback(playbackCallback, main);
                playbackCallbackRegistered = true;
            } else {
                audioManager.unregisterAudioPlaybackCallback(playbackCallback);
                playbackCallbackRegistered = false;
            }
        } catch (RuntimeException ignored) {
            playbackCallbackRegistered = false;
        }
    }
    private void readMedia(boolean fetchMetadata, boolean fetchAudioSession) {
        final MediaController controller = runtime.controller();
        final int epoch = generation;
        final long expectedMediaGeneration = mediaGeneration, expectedRevision = metadataRevision;
        final String snapshotIdentity = mediaIdentity;
        final String snapshotTitle = stableMediaTitle;
        final String snapshotArtist = stableMediaArtist;
        final String snapshotAlbum = stableMediaAlbum;
        final long snapshotDurationMs = stableMediaDurationMs;
        final MediaMetadata snapshot = pendingMetadata;
        final MediaFrame previousFrame = mediaFrame;
        if (fetchMetadata) pendingMetadata = null;
        if (controller == null || hostContext == null) return;
        if (!fetchMetadata && previousFrame == null) return;
        final Context context = hostContext;
        mediaPending = true;
        long now = SystemClock.uptimeMillis();
        if (fetchMetadata) {
            mediaReadAt = now;
            metadataDirty = false;
        }
        if (fetchAudioSession) {
            audioSessionReadAt = now;
            audioSessionDirty = false;
        }
        mediaWorker.execute(() -> {
            MediaFrame frame = new MediaFrame();
            frame.controller = controller;
            frame.player = fetchMetadata ? controller.getPackageName() : previousFrame.player;
            MetadataSnapshot resolvedMeta = null;
            try {
                if (fetchMetadata) {
                    MediaMetadata data = snapshot != null ? snapshot : controller.getMetadata();
                    resolvedMeta = inspectMetadata(
                            frame.player, data, snapshotIdentity,
                            snapshotTitle, snapshotArtist, snapshotAlbum, snapshotDurationMs);
                    frame.identity = resolvedMeta.identity;
                    if (data != null) {
                        frame.art = data.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                        if (frame.art == null) frame.art = data.getBitmap(MediaMetadata.METADATA_KEY_ART);
                        if (frame.art == null) frame.art = data.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                        if (frame.art == null) frame.art = data.getDescription().getIconBitmap();
                        if (frame.art == null) {
                            frame.art = decodeLocalMetadataArtworkUri(context, data);
                        }
                    }
                } else {
                    frame.identity = previousFrame.identity;
                    frame.art = previousFrame.art;
                }
                if (fetchAudioSession) {
                    readAudioSession(context, frame);
                } else if (previousFrame != null && sameSession(controller, previousFrame.controller)) {
                    frame.session = previousFrame.session;
                    frame.route = previousFrame.route;
                }
            } catch (RuntimeException failure) { Log.w(TAG, "media snapshot failed", failure); }
            final MetadataSnapshot committedMeta = resolvedMeta;
            main.post(() -> {
                mediaPending = false;
                if (epoch != generation || expectedMediaGeneration != mediaGeneration
                        || expectedRevision != metadataRevision || !sameSession(controller, runtime.controller())) return;
                if (!fetchMetadata) {
                    if (previousFrame != null && frame.session == previousFrame.session
                            && Objects.equals(frame.route, previousFrame.route)) {
                        return;
                    }
                    frame.generation = previousFrame != null ? previousFrame.generation : mediaGeneration;
                    frame.track = previousFrame != null ? previousFrame.track : "";
                    frame.artMissing = previousFrame != null && previousFrame.artMissing;
                    mediaFrame = frame;
                    for (BackdropSlot slot : backgrounds.values()) if (slot.content != null) slot.playback();
                    return;
                }
                boolean identityChanged = !frame.identity.isEmpty() && !frame.identity.equals(mediaIdentity);
                boolean trackChanged = identityChanged && !(committedMeta != null && committedMeta.sameTrackRecovery);
                long nowElapsed = SystemClock.elapsedRealtime();
                if (frame.art == null) {
                    Bitmap fallback = usableNativeFallbackArt(trackChanged);
                    if (fallback != null) {
                        frame.art = fallback;
                    }
                }
                if (committedMeta != null && !committedMeta.driftedSameTrack) {
                    rememberStableMetadataLocked(committedMeta, trackChanged);
                }
                if (trackChanged) {
                    mediaIdentity = frame.identity;
                    mediaGeneration++;
                    mediaTrackKey = "";
                    lastIdentityChangedAtMs = nowElapsed;
                } else if (identityChanged) {
                    mediaIdentity = frame.identity;
                }
                if (mediaTrackKey.isEmpty() && !mediaIdentity.isEmpty()) {
                    mediaTrackKey = "media:" + mediaGeneration + ":" + Integer.toHexString(mediaIdentity.hashCode());
                }
                if (frame.art == null) {
                    frame.artMissing = true;
                    missingArtRetries++;
                } else {
                    frame.artMissing = false;
                    missingArtRetries = 0;
                }
                frame.generation = mediaGeneration;
                frame.track = !mediaTrackKey.isEmpty()
                        ? mediaTrackKey
                        : ("media:" + mediaGeneration + ":" + Integer.toHexString(mediaIdentity.hashCode()));
                Bitmap realArtForBridge = frame.artMissing ? null : frame.art;
                String bridgeTitle = !TrackIdentity.isBlankDisplayText(stableMediaTitle)
                        ? stableMediaTitle
                        : (committedMeta != null ? committedMeta.title : "");
                String bridgeArtist = !TrackIdentity.isBlankDisplayText(stableMediaArtist)
                        ? stableMediaArtist
                        : (committedMeta != null ? committedMeta.artist : "");
                // A new track can publish identity before its artwork. Keep the completed
                // visual until a replacement is ready; session/player/generation stay new.
                if (frame.art == null && mediaFrame != null
                        && Objects.equals(frame.player, mediaFrame.player)
                        && sameSession(frame.controller, mediaFrame.controller)) {
                    frame.art = mediaFrame.art;
                }
                mediaFrame = frame;
                BridgeArtworkSnapshot.publish(
                        frame.player,
                        bridgeTitle,
                        bridgeArtist,
                        mediaIdentity,
                        realArtForBridge,
                        frame.artMissing);
                for (BackdropSlot slot : backgrounds.values()) if (slot.content != null) slot.playback();
                if (frame.artMissing && missingArtRetries < 5 && !hasVisibleMedia()
                        && hasStaticVisibleMedia() && !staticRetryScheduled) {
                    staticRetryScheduled = true;
                    main.postDelayed(staticArtRetry, 1500L);
                }
            });
        });
    }
    private void synchronizeMediaController() {
        MediaController current = runtime.controller();
        if (mediaController == current) return;
        if (sameSession(mediaController, current)) {
            mediaController = current;
            return;
        }
        mediaController = current;
        mediaIdentity = "";
        mediaTrackKey = "";
        stableMediaTitle = "";
        stableMediaArtist = "";
        stableMediaAlbum = "";
        stableMediaDurationMs = 0L;
        BridgeArtworkSnapshot.clear();
        pendingMetadata = null;
        metadataDirty = true;
        audioSessionDirty = true;
        missingArtRetries = 0;
        mediaGeneration++;
        metadataRevision++;
        mediaReadAt = 0L;
        audioSessionReadAt = 0L;
    }
    /** Called from the existing MediaController callback, independent of lyric arrival. */
    void metadataChanged(MediaController controller, MediaMetadata metadata) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(() -> metadataChanged(controller, metadata)); return;
        }
        if (controller == null || !sameSession(controller, runtime.controller())) return;
        synchronizeMediaController();
        MetadataSnapshot snapshot;
        try {
            snapshot = inspectMetadata(
                    controller.getPackageName(), metadata, mediaIdentity,
                    stableMediaTitle, stableMediaArtist, stableMediaAlbum, stableMediaDurationMs);
        } catch (RuntimeException failure) {
            Log.w(TAG, "metadata identity unavailable", failure);
            snapshot = MetadataSnapshot.EMPTY;
        }
        String identity = snapshot.identity;
        boolean identityChanged = !identity.isEmpty() && !identity.equals(mediaIdentity);
        boolean trackChanged = identityChanged && !snapshot.sameTrackRecovery;
        if (!snapshot.driftedSameTrack) {
            rememberStableMetadataLocked(snapshot, trackChanged);
        }
        if (snapshot.driftedSameTrack && !identityChanged
                && mediaFrame != null && !mediaFrame.artMissing
                && sameSession(controller, mediaFrame.controller)) {
            return;
        }
        if (snapshot.sameTrackRecovery) {
            if (!identity.isEmpty()) {
                mediaIdentity = identity;
            }
            if (mediaTrackKey.isEmpty() && !mediaIdentity.isEmpty()) {
                mediaTrackKey = "media:" + mediaGeneration + ":" + Integer.toHexString(mediaIdentity.hashCode());
            }
            if (mediaFrame != null && !mediaFrame.artMissing && sameSession(controller, mediaFrame.controller)) {
                return;
            }
        } else if (trackChanged) {
            mediaIdentity = identity;
            mediaGeneration++;
            mediaTrackKey = "";
        }
        metadataRevision++;
        pendingMetadata = metadata;
        metadataDirty = true;
        audioSessionDirty = true;
        missingArtRetries = 0;
        mediaReadAt = 0L;
        stateChanged();
    }
    private void rememberStableMetadataLocked(MetadataSnapshot snapshot, boolean identityChanged) {
        if (snapshot == null || snapshot.identity.isEmpty()
                || TrackIdentity.isBlankDisplayText(snapshot.title)) {
            return;
        }
        boolean recoveringStableTitle = !stableMediaTitle.isEmpty()
                && isSameTrackLiveLyricMetadata(
                        snapshot.title, snapshot.artist, snapshot.album, snapshot.durationMs,
                        stableMediaTitle, stableMediaArtist, stableMediaAlbum, stableMediaDurationMs);
        if (stableMediaTitle.isEmpty() || recoveringStableTitle || identityChanged) {
            stableMediaTitle = snapshot.title;
            stableMediaArtist = snapshot.artist;
            stableMediaAlbum = snapshot.album;
            stableMediaDurationMs = snapshot.durationMs;
        } else if (stableMediaDurationMs <= 0L && snapshot.durationMs > 0L
                && stableMediaTitle.equals(snapshot.title)
                && stableMediaArtist.equals(snapshot.artist)) {
            stableMediaDurationMs = snapshot.durationMs;
            if (stableMediaAlbum.isEmpty() && !snapshot.album.isEmpty()) {
                stableMediaAlbum = snapshot.album;
            }
        }
    }
    static boolean isSameTrackLiveLyricMetadata(
            String stableTitle,
            String stableArtist,
            String stableAlbum,
            long stableDurationMs,
            String incomingTitle,
            String incomingArtist,
            String incomingAlbum,
            long incomingDurationMs) {
        if (TrackIdentity.isBlankDisplayText(stableTitle)
                || TrackIdentity.isBlankDisplayText(stableArtist)) {
            return false;
        }
        boolean durationMismatch = stableDurationMs > 0L
                && incomingDurationMs > 0L
                && Math.abs(stableDurationMs - incomingDurationMs) > 3_000L;
        if (durationMismatch) {
            return false;
        }
        if (TrackIdentity.isLiveLyricInTitleIdentity(
                        stableTitle, stableArtist, incomingTitle, incomingArtist)
                || TrackIdentity.isBlankTitleSameTrackMutation(
                        stableTitle, stableArtist, incomingTitle, incomingArtist)) {
            return true;
        }
        if (stableDurationMs <= 0L || incomingDurationMs <= 0L) {
            return false;
        }
        String cleanStableAlbum = stableAlbum == null ? "" : stableAlbum.trim();
        String cleanIncomingAlbum = incomingAlbum == null ? "" : incomingAlbum.trim();
        return !cleanStableAlbum.isEmpty()
                && cleanStableAlbum.equals(cleanIncomingAlbum)
                && TrackIdentity.isWeakLiveLyricInTitleIdentity(
                        stableTitle, stableArtist, incomingTitle, incomingArtist);
    }
    private static MetadataSnapshot inspectMetadata(
            String player,
            MediaMetadata metadata,
            String currentIdentity,
            String knownTitle,
            String knownArtist,
            String knownAlbum,
            long knownDurationMs) {
        if (metadata == null) {
            return MetadataSnapshot.EMPTY;
        }
        String mediaId = safeMetadataString(metadata, MediaMetadata.METADATA_KEY_MEDIA_ID);
        String mediaUri = safeMetadataString(metadata, MediaMetadata.METADATA_KEY_MEDIA_URI);
        String title = safeMetadataString(metadata, MediaMetadata.METADATA_KEY_TITLE);
        if (title.isEmpty()) {
            title = safeMetadataString(metadata, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        }
        String artist = safeMetadataString(metadata, MediaMetadata.METADATA_KEY_ARTIST);
        if (artist.isEmpty()) {
            artist = safeMetadataString(metadata, MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        }
        if (artist.isEmpty()) {
            artist = safeMetadataString(metadata, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        }
        String album = safeMetadataString(metadata, MediaMetadata.METADATA_KEY_ALBUM);
        long durationMs = safeMetadataLong(metadata, MediaMetadata.METADATA_KEY_DURATION);
        String rawIdentity = BackgroundTrackIdentity.key(
                player, mediaId, mediaUri, title, artist, album);
        if (currentIdentity != null && !currentIdentity.isEmpty()) {
            if ((mediaId.isEmpty() && mediaUri.isEmpty())
                    && isSameTrackLiveLyricMetadata(
                            knownTitle, knownArtist, knownAlbum, knownDurationMs,
                            title, artist, album, durationMs)) {
                return new MetadataSnapshot(currentIdentity, title, artist, album, durationMs, true, false);
            }
            if ((!mediaId.isEmpty() || !mediaUri.isEmpty())
                    && rawIdentity.equals(currentIdentity)
                    && isSameTrackLiveLyricMetadata(
                            knownTitle, knownArtist, knownAlbum, knownDurationMs,
                            title, artist, album, durationMs)) {
                return new MetadataSnapshot(currentIdentity, title, artist, album, durationMs, true, false);
            }
            if (!rawIdentity.equals(currentIdentity)
                    && !currentIdentity.startsWith("2:id;")
                    && !currentIdentity.startsWith("3:uri;")
                    && isSameTrackLiveLyricMetadata(
                            title, artist, album, durationMs,
                            knownTitle, knownArtist, knownAlbum, knownDurationMs)) {
                return new MetadataSnapshot(rawIdentity, title, artist, album, durationMs, false, true);
            }
        }
        return new MetadataSnapshot(rawIdentity, title, artist, album, durationMs, false, false);
    }
    private static String safeMetadataString(MediaMetadata metadata, String key) {
        CharSequence value = metadata == null || key == null ? null : metadata.getText(key);
        return value == null ? "" : value.toString().trim();
    }
    private static long safeMetadataLong(MediaMetadata metadata, String key) {
        return metadata == null || key == null ? 0L : Math.max(0L, metadata.getLong(key));
    }
    private static final class MetadataSnapshot {
        static final MetadataSnapshot EMPTY = new MetadataSnapshot("", "", "", "", 0L, false, false);
        final String identity;
        final String title;
        final String artist;
        final String album;
        final long durationMs;
        final boolean driftedSameTrack;
        final boolean sameTrackRecovery;

        MetadataSnapshot(
                String identity,
                String title,
                String artist,
                String album,
                long durationMs,
                boolean driftedSameTrack,
                boolean sameTrackRecovery) {
            this.identity = identity == null ? "" : identity;
            this.title = title == null ? "" : title;
            this.artist = artist == null ? "" : artist;
            this.album = album == null ? "" : album;
            this.durationMs = durationMs;
            this.driftedSameTrack = driftedSameTrack;
            this.sameTrackRecovery = sameTrackRecovery;
        }
    }
    private static boolean sameSession(MediaController first, MediaController second) {
        return first == second || (first != null && second != null
                && first.getSessionToken().equals(second.getSessionToken()));
    }
    private static String metadataIdentity(String player, MediaMetadata metadata) {
        if (metadata == null) return "";
        String title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
        if (title == null || title.isEmpty()) title = metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        String artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
        if (artist == null || artist.isEmpty()) artist = metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        return BackgroundTrackIdentity.key(player, metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID),
                metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_URI), title, artist,
                metadata.getString(MediaMetadata.METADATA_KEY_ALBUM));
    }
    private int resolvePlayerUid(Context context, String playerPackage)
            throws android.content.pm.PackageManager.NameNotFoundException {
        if (playerPackage == null || playerPackage.isEmpty()) return -1;
        if (playerPackage.equals(cachedAudioPlayerPackage) && cachedAudioPlayerUid >= 0) {
            return cachedAudioPlayerUid;
        }
        int uid = context.getPackageManager().getApplicationInfo(playerPackage, 0).uid;
        cachedAudioPlayerPackage = playerPackage;
        cachedAudioPlayerUid = uid;
        return uid;
    }
    private static boolean isPlaybackConfigurationMuted(Object config) {
        Method isMuted = resolveNoArgMethod(config.getClass(), "isMuted");
        if (isMuted != null) {
            try {
                if (Boolean.TRUE.equals(isMuted.invoke(config))) return true;
                return false;
            } catch (ReflectiveOperationException ignored) { }
        }
        Method mutedState = resolveNoArgMethod(config.getClass(), "getMutedState");
        if (mutedState != null) {
            try {
                Object state = mutedState.invoke(config);
                if (state instanceof Number n) return n.intValue() != 0;
            } catch (ReflectiveOperationException ignored) { }
        }
        return false;
    }

    static String extractPlaybackRoute(Object config) {
        if (config == null) return "";
        java.util.TreeSet<Integer> ids = new java.util.TreeSet<>();
        Method devicesMethod = resolveNoArgMethod(config.getClass(), "getAudioDeviceInfos");
        if (devicesMethod != null) {
            try {
                collectPlaybackDeviceIds(devicesMethod.invoke(config), ids);
            } catch (ReflectiveOperationException ignored) { }
        }
        if (ids.isEmpty()) {
            Method singleMethod = resolveNoArgMethod(config.getClass(), "getAudioDeviceInfo");
            if (singleMethod != null) {
                try {
                    collectPlaybackDeviceIds(singleMethod.invoke(config), ids);
                } catch (ReflectiveOperationException ignored) { }
            }
        }
        return formatRouteIds(ids);
    }

    private static void collectPlaybackDeviceIds(Object devices, java.util.Set<Integer> ids) {
        if (devices instanceof AudioDeviceInfo single) {
            if (single.getType() != AudioDeviceInfo.TYPE_REMOTE_SUBMIX) {
                ids.add(single.getId());
            }
        } else if (devices instanceof AudioDeviceInfo[] array) {
            for (AudioDeviceInfo device : array) {
                if (device != null && device.getType() != AudioDeviceInfo.TYPE_REMOTE_SUBMIX) {
                    ids.add(device.getId());
                }
            }
        } else if (devices instanceof Iterable<?> iterable) {
            for (Object entry : iterable) {
                if (entry instanceof AudioDeviceInfo device
                        && device.getType() != AudioDeviceInfo.TYPE_REMOTE_SUBMIX) {
                    ids.add(device.getId());
                }
            }
        }
    }

    static String formatRouteIds(Iterable<Integer> ids) {
        if (ids == null) return "";
        java.util.TreeSet<Integer> sorted = new java.util.TreeSet<>();
        for (Integer id : ids) {
            if (id != null) {
                sorted.add(id);
            }
        }
        if (sorted.isEmpty()) return "";
        StringBuilder route = new StringBuilder();
        for (int id : sorted) {
            if (route.length() > 0) route.append(',');
            route.append(id);
        }
        return route.toString();
    }

    private void readAudioSession(Context context, MediaFrame frame) {
        try {
            int uid = resolvePlayerUid(context, frame.player);
            if (uid < 0) return;
            AudioManager manager = audioManager != null ? audioManager : context.getSystemService(AudioManager.class);
            if (manager == null) return;
            int bestTier = Integer.MAX_VALUE;
            int bestSession = 0;
            Object bestConfig = null;
            for (Object config : manager.getActivePlaybackConfigurations()) {
                Method isActiveMethod = resolveNoArgMethod(config.getClass(), "isActive");
                if (isActiveMethod == null || !Boolean.TRUE.equals(isActiveMethod.invoke(config))) continue;
                Method getUidMethod = resolveNoArgMethod(config.getClass(), "getClientUid");
                if (getUidMethod == null || ((Number) getUidMethod.invoke(config)).intValue() != uid) continue;
                int usage = AudioAttributes.USAGE_UNKNOWN;
                if (config instanceof AudioPlaybackConfiguration apc && apc.getAudioAttributes() != null) {
                    usage = apc.getAudioAttributes().getUsage();
                }
                if (usage != AudioAttributes.USAGE_MEDIA && usage != AudioAttributes.USAGE_UNKNOWN) continue;
                int candidateSession = 0;
                for (String name : new String[] {"getAudioSessionId", "getSessionId", "getClientAudioSessionId"}) {
                    Method sessionMethod = resolveNoArgMethod(config.getClass(), name);
                    if (sessionMethod == null) continue;
                    try {
                        candidateSession = ((Number) sessionMethod.invoke(config)).intValue();
                        if (candidateSession > 0) break;
                    } catch (ReflectiveOperationException ignored) { }
                }
                if (candidateSession <= 0) continue;
                boolean muted = isPlaybackConfigurationMuted(config);
                int tier = (usage == AudioAttributes.USAGE_MEDIA ? 0 : 2) + (muted ? 1 : 0);
                if (tier < bestTier) {
                    bestTier = tier;
                    bestSession = candidateSession;
                    bestConfig = config;
                    if (tier == 0) break;
                }
            }
            if (bestSession > 0 && bestConfig != null) {
                frame.session = bestSession;
                frame.route = extractPlaybackRoute(bestConfig);
            }
        } catch (ReflectiveOperationException | android.content.pm.PackageManager.NameNotFoundException | RuntimeException ignored) { }
    }
    private static void layout(View content, View target) {
        int width = target.getWidth(), height = target.getHeight();
        if (width <= 0 || height <= 0) return;
        if (content.getWidth() != width || content.getHeight() != height || content.isLayoutRequested()) {
            content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            content.layout(0, 0, width, height);
        }
    }
    private static final Object MISSING_MEMBER = new Object();
    private static final Object REFLECTION_CACHE_LOCK = new Object();
    private static final WeakHashMap<Class<?>, ConcurrentHashMap<String, Object>> FIELD_CACHE =
            new WeakHashMap<>();
    private static final WeakHashMap<Class<?>, ConcurrentHashMap<String, Object>> NO_ARG_METHOD_CACHE =
            new WeakHashMap<>();
    private static final WeakHashMap<Class<?>, ConcurrentHashMap<String, Object>> ONE_BOOL_METHOD_CACHE =
            new WeakHashMap<>();
    private static ConcurrentHashMap<String, Object> memberCache(
            WeakHashMap<Class<?>, ConcurrentHashMap<String, Object>> root, Class<?> ownerClass) {
        synchronized (REFLECTION_CACHE_LOCK) {
            ConcurrentHashMap<String, Object> map = root.get(ownerClass);
            if (map == null) {
                map = new ConcurrentHashMap<>();
                root.put(ownerClass, map);
            }
            return map;
        }
    }
    private static Field resolveField(Class<?> ownerClass, String name) {
        if (ownerClass == null || name == null) return null;
        ConcurrentHashMap<String, Object> cache = memberCache(FIELD_CACHE, ownerClass);
        Object entry = cache.get(name);
        if (entry == MISSING_MEMBER) return null;
        if (entry instanceof WeakReference<?> ref) {
            Object cached = ref.get();
            if (cached instanceof Field f) return f;
        }
        Field resolved = null;
        for (Class<?> type = ownerClass; type != null && resolved == null; type = type.getSuperclass()) {
            for (Field candidate : type.getDeclaredFields()) {
                if (name.equals(candidate.getName())) {
                    candidate.setAccessible(true);
                    resolved = candidate;
                    break;
                }
            }
        }
        cache.put(name, resolved == null ? MISSING_MEMBER : new WeakReference<>(resolved));
        return resolved;
    }
    private static Method resolveNoArgMethod(Class<?> ownerClass, String name) {
        if (ownerClass == null || name == null) return null;
        ConcurrentHashMap<String, Object> cache = memberCache(NO_ARG_METHOD_CACHE, ownerClass);
        Object entry = cache.get(name);
        if (entry == MISSING_MEMBER) return null;
        if (entry instanceof WeakReference<?> ref) {
            Object cached = ref.get();
            if (cached instanceof Method m) return m;
        }
        Method resolved = null;
        for (Class<?> type = ownerClass; type != null && resolved == null; type = type.getSuperclass()) {
            for (Method candidate : type.getDeclaredMethods()) {
                if (name.equals(candidate.getName()) && candidate.getParameterCount() == 0) {
                    candidate.setAccessible(true);
                    resolved = candidate;
                    break;
                }
            }
        }
        if (resolved == null) {
            try {
                Method pub = ownerClass.getMethod(name);
                pub.setAccessible(true);
                resolved = pub;
            } catch (NoSuchMethodException | RuntimeException ignored) { }
        }
        cache.put(name, resolved == null ? MISSING_MEMBER : new WeakReference<>(resolved));
        return resolved;
    }
    private static Method resolveOneBooleanMethod(Class<?> ownerClass, String name) {
        if (ownerClass == null || name == null) return null;
        ConcurrentHashMap<String, Object> cache = memberCache(ONE_BOOL_METHOD_CACHE, ownerClass);
        Object entry = cache.get(name);
        if (entry == MISSING_MEMBER) return null;
        if (entry instanceof WeakReference<?> ref) {
            Object cached = ref.get();
            if (cached instanceof Method m) return m;
        }
        Method resolved = null;
        for (Class<?> type = ownerClass; type != null && resolved == null; type = type.getSuperclass()) {
            for (Method candidate : type.getDeclaredMethods()) {
                if (!name.equals(candidate.getName()) || candidate.getParameterCount() != 1) continue;
                Class<?> param = candidate.getParameterTypes()[0];
                if (param == boolean.class || param == Boolean.class) {
                    candidate.setAccessible(true);
                    resolved = candidate;
                    break;
                }
            }
        }
        cache.put(name, resolved == null ? MISSING_MEMBER : new WeakReference<>(resolved));
        return resolved;
    }
    static Object field(Object owner, String name) {
        if (owner == null) return null;
        Field f = resolveField(owner.getClass(), name);
        if (f == null) return null;
        try { return f.get(owner); }
        catch (ReflectiveOperationException | RuntimeException ignored) { return null; }
    }
    private static View invokeRendererTargetView(Object renderer) {
        if (renderer == null) return null;
        Method method = resolveNoArgMethod(renderer.getClass(), "d");
        if (method == null) return null;
        try {
            Object result = method.invoke(renderer);
            return result instanceof View view ? view : null;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }
    static boolean setRendererAnimation(Object renderer, boolean start) {
        if (renderer == null) return false;
        Method method = resolveOneBooleanMethod(renderer.getClass(), "f");
        if (method == null) return false;
        try {
            method.invoke(renderer, start);
            return true;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return false;
        }
    }
    static boolean isWrappedDrawableAnimating(Drawable wrapped) {
        return wrapped != null && field(wrapped, "h") != null;
    }
    private void syncNativeRendererAnimation(BackdropSlot slot, boolean pauseNative) {
        Object controller = backgroundControllerRef != null ? backgroundControllerRef.get() : null;
        Object renderer = controller != null ? field(controller, "i") : null;
        if (pauseNative) {
            if (renderer == null) return;
            View rendererTarget = invokeRendererTargetView(renderer);
            if (rendererTarget != null && rendererTarget != slot.target) return;
            Drawable wrapped = slot.foregroundWrapper != null ? slot.foregroundWrapper.wrapped() : null;
            if (slot.pausedNativeRenderer != renderer || isWrappedDrawableAnimating(wrapped)) {
                if (setRendererAnimation(renderer, false)) {
                    slot.pausedNativeRenderer = renderer;
                }
            }
            return;
        }
        Object paused = slot.pausedNativeRenderer;
        if (paused == null) return;
        slot.pausedNativeRenderer = null;
        boolean shouldRun = controller != null
                && Boolean.TRUE.equals(field(controller, "q"))
                && slot.target.isAttachedToWindow()
                && interactive();
        if (shouldRun) {
            View rendererTarget = renderer != null ? invokeRendererTargetView(renderer) : null;
            Object targetRenderer = (renderer != null && (rendererTarget == null || rendererTarget == slot.target))
                    ? renderer : paused;
            setRendererAnimation(targetRenderer, true);
        }
    }

    private static final class SectionSlot {
        final View target, aodOwner;
        final Object section;
        final long observedAt = SystemClock.uptimeMillis();
        boolean everAttached;
        SectionSlot(View target, View aodOwner, Object section) {
            this.target = target; this.aodOwner = aodOwner; this.section = section;
            everAttached = target.isAttachedToWindow();
        }
    }
    private final class BackdropSlot {
        final View target;
        View view;
        AdvancedBackdrop content;
        BackdropForegroundDrawable foregroundWrapper;
        Object pausedNativeRenderer;
        boolean failed, everAttached, overlayAdded, pauseSyncPending;
        private Bitmap lastArt;
        private int lastArtGeneration;
        private int lastGlowColor;
        private float lastLyricsLuminance = -1f;
        private float lastCardLuminance = -1f;
        private boolean lastPlaying;
        private int lastSession = -1;
        private String lastRoute, lastPlayer, lastTrack;
        private final Runnable requestNativePause = () -> {
            pauseSyncPending = false;
            syncNativeRendererAnimation(BackdropSlot.this, isOverlayOpaque());
        };
        final Drawable overlay = new Drawable() {
            @Override public void draw(Canvas canvas) {
                if (content == null || !backgroundEligible(target) || !content.isReady()) return;
                if (handoffStarted == 0L) handoffStarted = SystemClock.uptimeMillis();
                float fraction = handoffFraction();
                int save = fraction < 1f ? canvas.saveLayerAlpha(0, 0, target.getWidth(), target.getHeight(),
                        Math.round(255f * fraction)) : canvas.save();
                view.draw(canvas);
                canvas.restoreToCount(save);
                if (fraction < 1f && backgroundRunning(target)) target.postInvalidateOnAnimation();
            }
            @Override public void setAlpha(int alpha) { }
            @Override public void setColorFilter(ColorFilter filter) { }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
        long handoffStarted;
        final long observedAt = SystemClock.uptimeMillis();
        BackdropSlot(View target) { this.target = target; everAttached = target.isAttachedToWindow(); }
        float handoffFraction() {
            if (handoffStarted == 0L) return 0f;
            LyricAppearanceSettings currentOptions = options;
            if (!backgroundRunning(target) || currentOptions == null
                    || !android.animation.ValueAnimator.areAnimatorsEnabled()) {
                return 1f;
            }
            float raw = Math.min(1f, (SystemClock.uptimeMillis() - handoffStarted) / 180f);
            return raw * raw * (3f - 2f * raw);
        }
        boolean isOverlayOpaque() {
            return content != null && backgroundEligible(target) && content.isReady()
                    && (!backgroundRunning(target) || handoffFraction() >= 0.999f);
        }
        boolean ensureContent() {
            if (content != null) return true;
            if (failed) return false;
            try {
                if (moduleContext == null) moduleContext = target.getContext().createPackageContext(
                        BuildConfig.APPLICATION_ID, Context.CONTEXT_IGNORE_SECURITY);
                Class<?> type = Class.forName("com.naivety.zhicolor.advanced.AdvancedMusicBackdrop", true,
                        LyricBackgroundHost.class.getClassLoader());
                Object instance = type.getConstructor(Context.class, Context.class).newInstance(target.getContext(), moduleContext);
                content = (AdvancedBackdrop) instance; view = (View) instance;
                content.setInvalidateCallback(() -> {
                    if (!backgroundEligible(target)) return;
                    BackdropForegroundDrawable wrapper = foregroundWrapper;
                    if (wrapper != null && target.getForeground() == wrapper) {
                        wrapper.invalidateSelf();
                    } else {
                        overlay.invalidateSelf();
                        target.invalidate();
                    }
                });
                content.setGlowColorCallback(color -> {
                    lastGlowColor = color;
                    syncControlGlow();
                });
                content.setBackdropLuminanceCallback((lyricsLum, cardLum) -> {
                    lastLyricsLuminance = lyricsLum;
                    lastCardLuminance = cardLum;
                    syncBackdropContrast();
                });
                content.setOptions(true, options.backgroundAnimation);
                playback();
                Log.i(TAG, "advanced background ready");
                return true;
            } catch (ReflectiveOperationException | android.content.pm.PackageManager.NameNotFoundException | RuntimeException failure) {
                failed = true; Log.e(TAG, "advanced background initialization failed", failure); return false;
            }
        }
        void playback() {
            MediaFrame frame = mediaFrame;
            if (frame != null && content != null) {
                boolean current = frame.generation == mediaGeneration && sameSession(frame.controller, runtime.controller());
                boolean nextPlaying = current && runtime.mediaPlaying();
                int nextSession = current ? frame.session : 0;
                int nextArtGeneration = frame.art != null ? frame.art.getGenerationId() : 0;
                if (frame.art == lastArt
                        && nextArtGeneration == lastArtGeneration
                        && nextPlaying == lastPlaying
                        && nextSession == lastSession
                        && Objects.equals(frame.route, lastRoute)
                        && Objects.equals(frame.player, lastPlayer)
                        && Objects.equals(frame.track, lastTrack)) {
                    return;
                }
                lastArt = frame.art;
                lastArtGeneration = nextArtGeneration;
                lastPlaying = nextPlaying;
                lastSession = nextSession;
                lastRoute = frame.route;
                lastPlayer = frame.player;
                lastTrack = frame.track;
                content.setPlayback(frame.art, nextPlaying, nextSession,
                        frame.route, frame.player, frame.track);
            }
        }
        void updateOverlay(boolean visible) {
            if (visible) {
                Drawable currentFg = target.getForeground();
                if (foregroundWrapper != null && currentFg == foregroundWrapper) {
                    if (overlayAdded) {
                        overlayAdded = false;
                        target.getOverlay().remove(overlay);
                    }
                    foregroundWrapper.attachWrappedCallback();
                    return;
                }
                if (currentFg != null) {
                    if (overlayAdded) {
                        overlayAdded = false;
                        target.getOverlay().remove(overlay);
                    }
                    if (foregroundWrapper != null) {
                        foregroundWrapper.detachWrapped();
                        foregroundWrapper = null;
                    }
                    BackdropForegroundDrawable wrapper = new BackdropForegroundDrawable(
                            currentFg, overlay, this::isOverlayOpaque, () -> {
                                if (!pauseSyncPending) {
                                    pauseSyncPending = true;
                                    main.post(requestNativePause);
                                }
                            });
                    foregroundWrapper = wrapper;
                    target.setForeground(wrapper);
                    // View.setForeground(wrapper) clears currentFg's callback after our constructor ran; re-attach now.
                    wrapper.attachWrappedCallback();
                    if (target.getWidth() > 0 && target.getHeight() > 0) {
                        overlay.setBounds(0, 0, target.getWidth(), target.getHeight());
                        wrapper.setBounds(0, 0, target.getWidth(), target.getHeight());
                    }
                    return;
                }
                if (foregroundWrapper != null) {
                    foregroundWrapper.detachWrapped();
                    foregroundWrapper = null;
                }
                if (!overlayAdded) {
                    overlayAdded = true;
                    target.getOverlay().add(overlay);
                }
                return;
            }
            main.removeCallbacks(requestNativePause);
            pauseSyncPending = false;
            syncNativeRendererAnimation(this, false);
            if (foregroundWrapper != null) {
                BackdropForegroundDrawable wrapper = foregroundWrapper;
                foregroundWrapper = null;
                Drawable original = wrapper.detachWrapped();
                if (target.getForeground() == wrapper) {
                    target.setForeground(original);
                    target.invalidate();
                }
            }
            if (overlayAdded) {
                overlayAdded = false;
                target.getOverlay().remove(overlay);
            }
        }
        void release() {
            updateOverlay(false);
            if (content != null) {
                content.setGlowColorCallback(null);
                content.setBackdropLuminanceCallback(null);
                content.release();
            }
            content = null; view = null;
            lastArt = null; lastArtGeneration = 0; lastGlowColor = 0; lastPlaying = false; lastSession = -1;
            lastLyricsLuminance = -1f; lastCardLuminance = -1f;
            lastRoute = null; lastPlayer = null; lastTrack = null;
            target.invalidate();
        }
    }

    /**
     * Wraps a renderer view's opaque native foreground drawable (e.g. FlowLight COEShadowDrawable or ArtColor)
     * so our overlay draws after it within the same View.onDrawForeground pass.
     */
    static class BackdropForegroundDrawable extends Drawable implements Drawable.Callback {
        private Drawable wrapped;
        private final Drawable overlay;
        private final java.util.function.BooleanSupplier overlayOpaque;
        private final Runnable onOpaqueWrappedActive;
        private boolean detached;

        BackdropForegroundDrawable(
                Drawable wrapped,
                Drawable overlay,
                java.util.function.BooleanSupplier overlayOpaque) {
            this(wrapped, overlay, overlayOpaque, null);
        }

        BackdropForegroundDrawable(
                Drawable wrapped,
                Drawable overlay,
                java.util.function.BooleanSupplier overlayOpaque,
                Runnable onOpaqueWrappedActive) {
            Drawable unwrapped = wrapped instanceof BackdropForegroundDrawable existing
                    ? existing.detachWrapped()
                    : wrapped;
            this.wrapped = unwrapped;
            this.overlay = overlay;
            this.overlayOpaque = overlayOpaque;
            this.onOpaqueWrappedActive = onOpaqueWrappedActive;
            if (unwrapped != null) {
                unwrapped.setCallback(this);
                Rect existingBounds = unwrapped.getBounds();
                if (existingBounds != null && !existingBounds.isEmpty()) {
                    setBounds(existingBounds);
                    overlay.setBounds(existingBounds);
                }
            }
        }

        Drawable wrapped() {
            return wrapped;
        }

        void attachWrappedCallback() {
            if (!detached && wrapped != null && wrapped.getCallback() != this) {
                wrapped.setCallback(this);
            }
        }

        Drawable detachWrapped() {
            detached = true;
            Drawable original = wrapped;
            wrapped = null;
            if (original != null && original.getCallback() == this) {
                original.setCallback(null);
            }
            return original;
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds != null && !bounds.isEmpty()) {
                overlay.setBounds(bounds);
                if (wrapped != null && !bounds.equals(wrapped.getBounds())) {
                    wrapped.setBounds(bounds);
                }
            }
            boolean opaque = overlayOpaque.getAsBoolean();
            if (!opaque && wrapped != null) {
                wrapped.draw(canvas);
            } else if (opaque && wrapped != null && onOpaqueWrappedActive != null
                    && isWrappedDrawableAnimating(wrapped)) {
                onOpaqueWrappedActive.run();
            }
            overlay.draw(canvas);
        }

        @Override protected void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            if (wrapped != null) {
                wrapped.setBounds(bounds);
            }
            overlay.setBounds(bounds);
        }

        @Override public void setAlpha(int alpha) {
            if (wrapped != null) wrapped.setAlpha(alpha);
        }

        @Override public void setColorFilter(ColorFilter colorFilter) {
            if (wrapped != null) wrapped.setColorFilter(colorFilter);
        }

        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override public boolean isStateful() {
            return wrapped != null && wrapped.isStateful();
        }

        @Override protected boolean onStateChange(int[] state) {
            boolean changed = super.onStateChange(state);
            if (wrapped != null && wrapped.setState(state)) {
                changed = true;
            }
            return changed;
        }

        @Override protected boolean onLevelChange(int level) {
            boolean changed = super.onLevelChange(level);
            if (wrapped != null && wrapped.setLevel(level)) {
                changed = true;
            }
            return changed;
        }

        @Override public boolean setVisible(boolean visible, boolean restart) {
            boolean changed = super.setVisible(visible, restart);
            if (wrapped != null && wrapped.setVisible(visible, restart)) {
                changed = true;
            }
            return changed;
        }

        @Override public void invalidateDrawable(Drawable who) {
            if (!detached && (who != wrapped || !overlayOpaque.getAsBoolean())) {
                invalidateSelf();
            }
        }

        @Override public void scheduleDrawable(Drawable who, Runnable what, long when) {
            if (!detached) {
                scheduleSelf(what, when);
            }
        }

        @Override public void unscheduleDrawable(Drawable who, Runnable what) {
            if (!detached) {
                unscheduleSelf(what);
            }
        }
    }

    static boolean shouldRetryMetadata(MediaFrame frame, int missingArtRetries, long mediaReadAt, long now) {
        return frame == null
                || shouldRetryMetadata(frame.art == null, frame.artMissing, missingArtRetries, mediaReadAt, now);
    }

    static boolean shouldRetryMetadata(boolean artNull, boolean artMissing, int missingArtRetries, long mediaReadAt, long now) {
        return (artNull || artMissing) && missingArtRetries < 5 && now - mediaReadAt >= 1500L;
    }

    static int activeAppleGlowColor(boolean enabled, boolean hasMediaSurface, int extractedGlowColor) {
        return (enabled && hasMediaSurface) ? extractedGlowColor : 0;
    }

    private void syncControlGlow() {
        int rawGlow = 0;
        boolean glowEnabled = enabled() && options != null && options.cardGlowSync;
        if (glowEnabled) {
            for (BackdropSlot slot : backgrounds.values()) {
                if (slot != null && slot.content != null && slot.content.isReady()
                        && slot.lastGlowColor != 0 && backgroundEligible(slot.target)) {
                    rawGlow = slot.lastGlowColor;
                    if (slot.target.isAttachedToWindow()) {
                        break;
                    }
                }
            }
            if (rawGlow == 0) {
                for (BackdropSlot slot : backgrounds.values()) {
                    if (slot != null && slot.content != null && slot.content.isReady()
                            && slot.lastGlowColor != 0) {
                        rawGlow = slot.lastGlowColor;
                        break;
                    }
                }
            }
        }
        glowSynchronizer.sync(activeAppleGlowColor(glowEnabled, hasMediaSurface(), rawGlow));
    }

    private void syncBackdropContrast() {
        float lyricsLum = -1f;
        float cardLum = -1f;
        boolean hasReadyBackdrop = false;
        boolean contrastEnabled = enabled() && options != null && options.adaptiveTextColor;
        if (contrastEnabled) {
            for (BackdropSlot slot : backgrounds.values()) {
                if (slot != null && slot.content != null && slot.content.isReady()
                        && slot.lastLyricsLuminance >= 0f && backgroundEligible(slot.target)) {
                    lyricsLum = slot.lastLyricsLuminance;
                    cardLum = slot.lastCardLuminance;
                    hasReadyBackdrop = true;
                    if (slot.target.isAttachedToWindow()) {
                        break;
                    }
                }
            }
            if (!hasReadyBackdrop) {
                for (BackdropSlot slot : backgrounds.values()) {
                    if (slot != null && slot.content != null && slot.content.isReady()
                            && slot.lastLyricsLuminance >= 0f) {
                        lyricsLum = slot.lastLyricsLuminance;
                        cardLum = slot.lastCardLuminance;
                        hasReadyBackdrop = true;
                        break;
                    }
                }
            }
        }
        boolean active = contrastEnabled && hasMediaSurface() && hasReadyBackdrop;
        float effectiveLyricsLum = active ? lyricsLum : -1f;
        float effectiveCardLum = active ? cardLum : -1f;
        boolean changed = active != lastPublishedBackdropContrastActive
                || Math.abs(effectiveLyricsLum - lastPublishedLyricsLuminance) >= 0.005f
                || Math.abs(effectiveCardLum - lastPublishedCardLuminance) >= 0.005f;
        if (changed) {
            lastPublishedBackdropContrastActive = active;
            lastPublishedLyricsLuminance = effectiveLyricsLum;
            lastPublishedCardLuminance = effectiveCardLum;
            runtime.onAppleBackdropLuminanceChanged(active, effectiveLyricsLum, effectiveCardLum);
        }
    }

    private boolean captureNativeArtworkBitmap(Object builder, Object nativeModel) {
        Bitmap raw = findBitmapInObject(nativeModel, 0);
        if (raw == null) {
            raw = findBitmapInObject(builder, 0);
        }
        if (raw == null || raw.isRecycled() || raw.getWidth() < 16 || raw.getHeight() < 16) {
            return false;
        }
        Bitmap prevSource = lastCapturedNativeSourceRef != null ? lastCapturedNativeSourceRef.get() : null;
        int rawGeneration = raw.getGenerationId();
        Bitmap existingFallback = nativeFallbackArt;
        if (raw == prevSource && rawGeneration == lastCapturedNativeGeneration
                && existingFallback != null && !existingFallback.isRecycled()) {
            return false;
        }
        Bitmap normalized = normalizeNativeFallbackBitmap(raw);
        if (normalized == null || normalized.isRecycled()) {
            return false;
        }
        lastCapturedNativeSourceRef = new java.lang.ref.WeakReference<>(raw);
        lastCapturedNativeGeneration = rawGeneration;
        nativeFallbackArt = normalized;
        nativeFallbackArtAtMs = SystemClock.elapsedRealtime();
        nativeFallbackMediaGeneration = mediaGeneration;
        return true;
    }

    private Bitmap usableNativeFallbackArt(boolean identityChanged) {
        Bitmap art = nativeFallbackArt;
        if (art == null || art.isRecycled()) {
            return null;
        }
        long artAt = nativeFallbackArtAtMs;
        long signalAt = Math.max(lastTrackSignalAtMs, lastIdentityChangedAtMs);
        if (signalAt > 0L && artAt < signalAt) {
            return null;
        }
        if (identityChanged && lastTrackSignalAtMs <= 0L) {
            return null;
        }
        Bitmap prevConsumed = lastConsumedNativeFallbackRef != null ? lastConsumedNativeFallbackRef.get() : null;
        if (identityChanged && art == prevConsumed) {
            return null;
        }
        lastConsumedNativeFallbackRef = new java.lang.ref.WeakReference<>(art);
        return art;
    }

    private Bitmap findBitmapInObject(Object obj, int depth) {
        if (obj == null || depth > 2) {
            return null;
        }
        if (obj instanceof Bitmap) {
            return (Bitmap) obj;
        }
        if (obj instanceof android.graphics.drawable.BitmapDrawable) {
            return ((android.graphics.drawable.BitmapDrawable) obj).getBitmap();
        }
        if (obj instanceof Drawable) {
            Drawable current = ((Drawable) obj).getCurrent();
            if (current != null && current != obj) {
                Bitmap nested = findBitmapInObject(current, depth + 1);
                if (nested != null) {
                    return nested;
                }
            }
        }
        if (depth >= 2) {
            return null;
        }
        java.lang.reflect.Field[] fields = declaredFieldsCached(obj.getClass());
        int inspected = 0;
        for (java.lang.reflect.Field field : fields) {
            Class<?> fieldType = field.getType();
            if (!Bitmap.class.isAssignableFrom(fieldType) && !Drawable.class.isAssignableFrom(fieldType)) {
                continue;
            }
            inspected++;
            if (inspected > 16) {
                break;
            }
            try {
                Object val = field.get(obj);
                if (val != null && val != obj) {
                    Bitmap nested = findBitmapInObject(val, depth + 1);
                    if (nested != null) {
                        return nested;
                    }
                }
            } catch (IllegalAccessException | RuntimeException ignored) {
            }
        }
        return null;
    }

    private java.lang.reflect.Field[] declaredFieldsCached(Class<?> type) {
        java.lang.reflect.Field[] cached = nativeBitmapFieldCache.get(type);
        if (cached != null) {
            return cached;
        }
        java.lang.reflect.Field[] declared = type.getDeclaredFields();
        for (java.lang.reflect.Field field : declared) {
            try {
                field.setAccessible(true);
            } catch (RuntimeException ignored) {
            }
        }
        nativeBitmapFieldCache.put(type, declared);
        return declared;
    }

    private static Bitmap normalizeNativeFallbackBitmap(Bitmap raw) {
        try {
            int width = raw.getWidth();
            int height = raw.getHeight();
            int maxDim = Math.max(width, height);
            if (maxDim <= 512) {
                return raw.copy(Bitmap.Config.ARGB_8888, false);
            }
            float scale = 512.0f / maxDim;
            int dstW = Math.max(1, Math.round(width * scale));
            int dstH = Math.max(1, Math.round(height * scale));
            Bitmap software = raw.getConfig() == Bitmap.Config.HARDWARE
                    ? raw.copy(Bitmap.Config.ARGB_8888, false)
                    : raw;
            if (software == null || software.isRecycled()) {
                return null;
            }
            Bitmap scaled = Bitmap.createScaledBitmap(software, dstW, dstH, true);
            if (software != raw && scaled != software) {
                software.recycle();
            }
            return scaled;
        } catch (OutOfMemoryError | RuntimeException ignored) {
            return null;
        }
    }

    private static Bitmap decodeLocalMetadataArtworkUri(Context context, MediaMetadata data) {
        if (context == null || data == null) {
            return null;
        }
        String[] uriKeys = new String[]{
                MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
                MediaMetadata.METADATA_KEY_ART_URI,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI
        };
        for (String key : uriKeys) {
            String rawUri = data.getString(key);
            if (android.text.TextUtils.isEmpty(rawUri)) {
                continue;
            }
            android.net.Uri uri = android.net.Uri.parse(rawUri);
            String scheme = uri.getScheme();
            if (!"content".equalsIgnoreCase(scheme) && !"file".equalsIgnoreCase(scheme)) {
                continue;
            }
            java.io.InputStream boundsStream = null;
            java.io.InputStream decodeStream = null;
            try {
                boundsStream = context.getContentResolver().openInputStream(uri);
                if (boundsStream == null) {
                    continue;
                }
                android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeStream(boundsStream, null, bounds);
                boundsStream.close();
                boundsStream = null;
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    continue;
                }
                int sampleSize = 1;
                while ((bounds.outWidth / sampleSize) > 512 || (bounds.outHeight / sampleSize) > 512) {
                    sampleSize *= 2;
                }
                decodeStream = context.getContentResolver().openInputStream(uri);
                if (decodeStream == null) {
                    continue;
                }
                android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
                opts.inSampleSize = sampleSize;
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap decoded = android.graphics.BitmapFactory.decodeStream(decodeStream, null, opts);
                if (decoded != null && !decoded.isRecycled()) {
                    return decoded;
                }
            } catch (Exception | OutOfMemoryError ignored) {
            } finally {
                if (boundsStream != null) {
                    try { boundsStream.close(); } catch (java.io.IOException ignored) { }
                }
                if (decodeStream != null) {
                    try { decodeStream.close(); } catch (java.io.IOException ignored) { }
                }
            }
        }
        return null;
    }

    static final class MediaFrame {
        Bitmap art;
        boolean artMissing;
        int session;
        long generation;
        MediaController controller;
        String player = "", track = "", route = "", identity = "";
    }
}
