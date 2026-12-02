package com.naivety.zhicolor.bridge.systemui.artwork;

import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import com.naivety.zhicolor.artwork.contract.ArtworkContract;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.json.JSONArray;

/**
 * Saved dynamic artwork display settings: an own preference domain and broadcast, never part of
 * LyricUiConfig. The app holds the source copy; SystemUI keeps the last applied copy so the display
 * survives a SystemUI restart.
 */
public record ArtworkDisplaySettings(
        long revision,
        boolean enabled,
        String component,
        String signer,
        int protocolMajor,
        boolean cardEnabled,
        boolean immersiveEnabled,
        boolean keepAwake,
        int frameRateLimit,
        Set<String> excludedPackages,
        Set<String> allowedDefaultPackages) {
    public static final String PREFERENCES = "zhicolor_dynamic_artwork";
    public static final String ACTION_CHANGED = "com.naivety.zhicolor.action.ARTWORK_SETTINGS_CHANGED";
    public static final String ACTION_REQUEST_STATUS = "com.naivety.zhicolor.action.REQUEST_ARTWORK_STATUS";
    public static final String EXTRA_RESULT_RECEIVER = "result_receiver";
    public static final String DEFAULT_HOST_PACKAGE = "com.naivety.zhicolor";
    public static final String BUILT_IN_SERVICE_CLASS = "com.naivety.zhicolor.artwork.DynamicArtworkService";
    public static final int SCHEMA = 1;
    static final String KEY_SCHEMA = "artwork_schema";
    static final String KEY_REVISION = "artwork_revision";
    static final String KEY_ENABLED = "artwork_enabled";
    static final String KEY_COMPONENT = "artwork_component";
    static final String KEY_SIGNER = "artwork_signer";
    static final String KEY_PROTOCOL = "artwork_protocol_major";
    static final String KEY_CARD = "artwork_card_enabled";
    static final String KEY_IMMERSIVE = "artwork_immersive_enabled";
    static final String KEY_KEEP_AWAKE = "artwork_keep_awake";
    static final String KEY_FRAME_RATE = "artwork_frame_rate_limit";
    static final String KEY_EXCLUDED_PACKAGES = "artwork_excluded_packages";
    static final String KEY_ALLOWED_DEFAULT_PACKAGES = "artwork_allowed_default_packages";
    /** Lowest user cap; below this a looping cover reads as a slideshow. */
    public static final int FRAME_RATE_MIN = 10;
    /** Covers are 30fps; this value presents every decoded frame and is the default. */
    public static final int FRAME_RATE_UNLIMITED = 30;
    /** Status reply from SystemUI: which settings it runs and what the display last did. */
    public static final String STATUS_REVISION = "artwork_status_revision";
    public static final String STATUS_SOURCE = "artwork_status_source";
    public static final String STATUS_ACTIVE = "artwork_status_active";
    public static final String STATUS_STATE = "artwork_status_state";
    public static final String STATUS_AGE_MS = "artwork_status_age_ms";
    public static final String STATUS_HOOKS = "artwork_status_hooks";
    private static final Pattern COMPONENT = Pattern.compile(
            "(?=.{3,511}$)[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+/\\.?[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*");
    private static final Pattern SIGNER = Pattern.compile("[0-9a-f]{64}(:[0-9a-f]{64}){0,7}");

    public ArtworkDisplaySettings {
        excludedPackages = ArtworkAppFilterPolicy.sanitizePackages(excludedPackages);
        allowedDefaultPackages = ArtworkAppFilterPolicy.sanitizePackages(allowedDefaultPackages);
    }

    public ArtworkDisplaySettings(
            long revision,
            boolean enabled,
            String component,
            String signer,
            int protocolMajor,
            boolean cardEnabled,
            boolean immersiveEnabled,
            boolean keepAwake,
            int frameRateLimit) {
        this(revision, enabled, component, signer, protocolMajor, cardEnabled, immersiveEnabled,
                keepAwake, frameRateLimit, Set.of(), Set.of());
    }

    public static String builtInComponentName(String hostPackage) {
        String pkg = hostPackage == null || hostPackage.trim().isEmpty() ? DEFAULT_HOST_PACKAGE : hostPackage.trim();
        return pkg + "/" + BUILT_IN_SERVICE_CLASS;
    }

    public static ArtworkDisplaySettings defaults() {
        return new ArtworkDisplaySettings(0, false, "", "", ArtworkContract.MAJOR, true, true, false,
                FRAME_RATE_UNLIMITED, Set.of(), Set.of());
    }

    /** A complete, current-protocol provider reference; whether it is still installed is checked elsewhere. */
    public boolean selected() {
        return COMPONENT.matcher(component).matches() && SIGNER.matcher(signer).matches()
                && protocolMajor == ArtworkContract.MAJOR;
    }

    /** Whether SystemUI should run the display at all. */
    public boolean active() {
        return enabled && selected() && (cardEnabled || immersiveEnabled);
    }

    public boolean isPackageExcluded(String packageName) {
        return ArtworkAppFilterPolicy.isExcluded(packageName, excludedPackages, allowedDefaultPackages);
    }

    public ArtworkPlaybackConfig playback() {
        if (!active()) return ArtworkPlaybackConfig.DISABLED;
        return new ArtworkPlaybackConfig(true, ComponentName.unflattenFromString(component), signer, revision,
                false, keepAwake, cardEnabled, immersiveEnabled, frameRateLimit,
                excludedPackages, allowedDefaultPackages);
    }

    public ArtworkDisplaySettings withRevision(long value) {
        return new ArtworkDisplaySettings(value, enabled, component, signer, protocolMajor,
                cardEnabled, immersiveEnabled, keepAwake, frameRateLimit, excludedPackages, allowedDefaultPackages);
    }

    public ArtworkDisplaySettings withEnabled(boolean value) {
        return new ArtworkDisplaySettings(revision, value, component, signer, protocolMajor,
                cardEnabled, immersiveEnabled, keepAwake, frameRateLimit, excludedPackages, allowedDefaultPackages);
    }

    public ArtworkDisplaySettings withSelection(String flattenedComponent, String signingIdentity) {
        return new ArtworkDisplaySettings(revision, enabled,
                flattenedComponent == null ? "" : flattenedComponent,
                signingIdentity == null ? "" : signingIdentity,
                ArtworkContract.MAJOR, cardEnabled, immersiveEnabled, keepAwake, frameRateLimit,
                excludedPackages, allowedDefaultPackages);
    }

    public ArtworkDisplaySettings withCard(boolean value) {
        return new ArtworkDisplaySettings(revision, enabled, component, signer, protocolMajor,
                value, immersiveEnabled, keepAwake, frameRateLimit, excludedPackages, allowedDefaultPackages);
    }

    public ArtworkDisplaySettings withImmersive(boolean value) {
        return new ArtworkDisplaySettings(revision, enabled, component, signer, protocolMajor,
                cardEnabled, value, keepAwake, frameRateLimit, excludedPackages, allowedDefaultPackages);
    }

    public ArtworkDisplaySettings withKeepAwake(boolean value) {
        return new ArtworkDisplaySettings(revision, enabled, component, signer, protocolMajor,
                cardEnabled, immersiveEnabled, value, frameRateLimit, excludedPackages, allowedDefaultPackages);
    }

    public ArtworkDisplaySettings withFrameRateLimit(int fps) {
        return new ArtworkDisplaySettings(revision, enabled, component, signer, protocolMajor,
                cardEnabled, immersiveEnabled, keepAwake, clampFrameRate(fps), excludedPackages, allowedDefaultPackages);
    }

    public ArtworkDisplaySettings withExcludedPackages(Set<String> packages) {
        return new ArtworkDisplaySettings(revision, enabled, component, signer, protocolMajor,
                cardEnabled, immersiveEnabled, keepAwake, frameRateLimit, packages, allowedDefaultPackages);
    }

    public ArtworkDisplaySettings withAllowedDefaultPackages(Set<String> packages) {
        return new ArtworkDisplaySettings(revision, enabled, component, signer, protocolMajor,
                cardEnabled, immersiveEnabled, keepAwake, frameRateLimit, excludedPackages, packages);
    }

    public ArtworkDisplaySettings withResetExclusions() {
        return new ArtworkDisplaySettings(revision, enabled, component, signer, protocolMajor,
                cardEnabled, immersiveEnabled, keepAwake, frameRateLimit, Set.of(), Set.of());
    }

    public ArtworkDisplaySettings withPackageExcluded(String packageName, boolean exclude) {
        String pkg = ArtworkAppFilterPolicy.normalizePackage(packageName);
        if (pkg.isEmpty()) return this;
        LinkedHashSet<String> nextExcluded = new LinkedHashSet<>(excludedPackages);
        LinkedHashSet<String> nextAllowed = new LinkedHashSet<>(allowedDefaultPackages);
        if (ArtworkAppFilterPolicy.isDefaultExcluded(pkg)) {
            nextExcluded.remove(pkg);
            if (exclude) nextAllowed.remove(pkg);
            else nextAllowed.add(pkg);
        } else {
            nextAllowed.remove(pkg);
            if (exclude) nextExcluded.add(pkg);
            else nextExcluded.remove(pkg);
        }
        return withExcludedPackages(nextExcluded).withAllowedDefaultPackages(nextAllowed);
    }

    public static int clampFrameRate(int fps) {
        return Math.max(FRAME_RATE_MIN, Math.min(FRAME_RATE_UNLIMITED, fps));
    }

    public Map<String, Object> toMap() {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put(KEY_SCHEMA, SCHEMA);
        values.put(KEY_REVISION, revision);
        values.put(KEY_ENABLED, enabled);
        values.put(KEY_COMPONENT, component);
        values.put(KEY_SIGNER, signer);
        values.put(KEY_PROTOCOL, protocolMajor);
        values.put(KEY_CARD, cardEnabled);
        values.put(KEY_IMMERSIVE, immersiveEnabled);
        values.put(KEY_KEEP_AWAKE, keepAwake);
        values.put(KEY_FRAME_RATE, frameRateLimit);
        values.put(KEY_EXCLUDED_PACKAGES, encodePackages(excludedPackages));
        values.put(KEY_ALLOWED_DEFAULT_PACKAGES, encodePackages(allowedDefaultPackages));
        return values;
    }

    /**
     * Lenient for stored values: a missing or mistyped field takes its default, and a malformed
     * selection is cleared, so damaged storage can only turn the display off, never point it elsewhere.
     */
    public static ArtworkDisplaySettings fromMap(Map<String, ?> values) {
        ArtworkDisplaySettings defaults = defaults();
        if (values == null) return defaults;
        String component = text(values.get(KEY_COMPONENT)), signer = text(values.get(KEY_SIGNER));
        int protocol = values.get(KEY_PROTOCOL) instanceof Integer major ? major : defaults.protocolMajor;
        if (!COMPONENT.matcher(component).matches() || !SIGNER.matcher(signer).matches()) {
            component = "";
            signer = "";
            protocol = ArtworkContract.MAJOR;
        }
        return new ArtworkDisplaySettings(
                values.get(KEY_REVISION) instanceof Long value ? Math.max(0, value) : 0,
                flag(values.get(KEY_ENABLED), defaults.enabled), component, signer, protocol,
                flag(values.get(KEY_CARD), defaults.cardEnabled),
                flag(values.get(KEY_IMMERSIVE), defaults.immersiveEnabled),
                flag(values.get(KEY_KEEP_AWAKE), defaults.keepAwake),
                values.get(KEY_FRAME_RATE) instanceof Integer fps ? clampFrameRate(fps) : defaults.frameRateLimit,
                decodePackages(values.get(KEY_EXCLUDED_PACKAGES)),
                decodePackages(values.get(KEY_ALLOWED_DEFAULT_PACKAGES)));
    }

    /** Strict for core transport: requires a valid schema and all 9 core keys. */
    public static ArtworkDisplaySettings fromIntent(Intent intent) {
        Bundle extras = intent == null ? null : intent.getExtras();
        return fromBundle(extras);
    }

    public static ArtworkDisplaySettings fromBundle(Bundle extras) {
        if (extras == null || extras.getInt(KEY_SCHEMA, -1) != SCHEMA) {
            throw new IllegalArgumentException("artwork_settings_schema");
        }
        Map<String, Object> values = new LinkedHashMap<>();
        for (String key : new String[] {KEY_REVISION, KEY_ENABLED, KEY_COMPONENT, KEY_SIGNER, KEY_PROTOCOL,
                KEY_CARD, KEY_IMMERSIVE, KEY_KEEP_AWAKE, KEY_FRAME_RATE}) {
            if (!extras.containsKey(key)) throw new IllegalArgumentException("artwork_settings_incomplete");
            values.put(key, extras.get(key));
        }
        if (extras.containsKey(KEY_EXCLUDED_PACKAGES)) {
            values.put(KEY_EXCLUDED_PACKAGES, extras.get(KEY_EXCLUDED_PACKAGES));
        }
        if (extras.containsKey(KEY_ALLOWED_DEFAULT_PACKAGES)) {
            values.put(KEY_ALLOWED_DEFAULT_PACKAGES, extras.get(KEY_ALLOWED_DEFAULT_PACKAGES));
        }
        return fromMap(values);
    }

    public Bundle toBundle() {
        Bundle out = new Bundle();
        out.putInt(KEY_SCHEMA, SCHEMA);
        out.putLong(KEY_REVISION, revision);
        out.putBoolean(KEY_ENABLED, enabled);
        out.putString(KEY_COMPONENT, component);
        out.putString(KEY_SIGNER, signer);
        out.putInt(KEY_PROTOCOL, protocolMajor);
        out.putBoolean(KEY_CARD, cardEnabled);
        out.putBoolean(KEY_IMMERSIVE, immersiveEnabled);
        out.putBoolean(KEY_KEEP_AWAKE, keepAwake);
        out.putInt(KEY_FRAME_RATE, frameRateLimit);
        out.putString(KEY_EXCLUDED_PACKAGES, encodePackages(excludedPackages));
        out.putString(KEY_ALLOWED_DEFAULT_PACKAGES, encodePackages(allowedDefaultPackages));
        return out;
    }

    public Intent putExtras(Intent intent) {
        return intent.putExtra(KEY_SCHEMA, SCHEMA)
                .putExtra(KEY_REVISION, revision)
                .putExtra(KEY_ENABLED, enabled)
                .putExtra(KEY_COMPONENT, component)
                .putExtra(KEY_SIGNER, signer)
                .putExtra(KEY_PROTOCOL, protocolMajor)
                .putExtra(KEY_CARD, cardEnabled)
                .putExtra(KEY_IMMERSIVE, immersiveEnabled)
                .putExtra(KEY_KEEP_AWAKE, keepAwake)
                .putExtra(KEY_FRAME_RATE, frameRateLimit)
                .putExtra(KEY_EXCLUDED_PACKAGES, encodePackages(excludedPackages))
                .putExtra(KEY_ALLOWED_DEFAULT_PACKAGES, encodePackages(allowedDefaultPackages));
    }

    public static ArtworkDisplaySettings load(SharedPreferences preferences) {
        return preferences == null ? defaults() : fromMap(preferences.getAll());
    }

    /** Synchronous: the settings page reports a failed write. */
    public boolean save(SharedPreferences preferences) {
        return editor(preferences).commit();
    }

    /** Asynchronous, for SystemUI's copy written on its main thread. */
    public void persist(SharedPreferences preferences) {
        editor(preferences).apply();
    }

    private SharedPreferences.Editor editor(SharedPreferences preferences) {
        SharedPreferences.Editor editor = preferences.edit().clear();
        for (Map.Entry<String, Object> entry : toMap().entrySet()) {
            Object value = entry.getValue();
            if (value instanceof Boolean flag) editor.putBoolean(entry.getKey(), flag);
            else if (value instanceof Integer number) editor.putInt(entry.getKey(), number);
            else if (value instanceof Long number) editor.putLong(entry.getKey(), number);
            else editor.putString(entry.getKey(), (String) value);
        }
        return editor;
    }

    private static String encodePackages(Set<String> packages) {
        JSONArray array = new JSONArray();
        for (String pkg : packages) array.put(pkg);
        return array.toString();
    }

    private static Set<String> decodePackages(Object raw) {
        if (raw instanceof Collection<?> items) {
            LinkedHashSet<String> out = new LinkedHashSet<>();
            for (Object item : items) {
                if (item instanceof String text) {
                    String clean = ArtworkAppFilterPolicy.normalizePackage(text);
                    if (!clean.isEmpty()) out.add(clean);
                }
            }
            return ArtworkAppFilterPolicy.sanitizePackages(out);
        }
        if (!(raw instanceof String text)) return Set.of();
        String trimmed = text.trim();
        if (trimmed.isEmpty() || "[]".equals(trimmed) || trimmed.length() > 32 * 1024) return Set.of();
        try {
            JSONArray array = new JSONArray(trimmed);
            LinkedHashSet<String> out = new LinkedHashSet<>();
            for (int i = 0; i < array.length() && out.size() < 512; i++) {
                String item = ArtworkAppFilterPolicy.normalizePackage(array.optString(i, ""));
                if (!item.isEmpty()) out.add(item);
            }
            return ArtworkAppFilterPolicy.sanitizePackages(out);
        } catch (Exception ignored) {
            return Set.of();
        }
    }

    private static String text(Object value) {
        return value instanceof String string && string.length() <= 1024 ? string : "";
    }

    private static boolean flag(Object value, boolean fallback) {
        return value instanceof Boolean flag ? flag : fallback;
    }
}
