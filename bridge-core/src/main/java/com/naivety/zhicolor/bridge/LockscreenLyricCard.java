package com.naivety.zhicolor.bridge;

import android.app.Notification;
import android.os.Bundle;
import android.os.Handler;
import android.service.notification.StatusBarNotification;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;

/** ColorOS 17 media card, at the last handoff from MediaLiveAlertController to the plugin. */
final class LockscreenLyricCard {
    interface Resolver {
        String resolve(String pkg, String title, String artist, String lyrics, boolean supported);
    }

    private static final String SEND = "sendLiveAlert";
    private static final String MEDIA = "oplus.mediaData";
    private static final String PLAYERS = "playerArr";
    private static final String CARD = "oplus.livealert.card";
    private final Resolver resolver;
    final Method send;
    private final Field handler;
    private final Field current;
    private final Field destroyed;
    private final Field tag;
    private volatile Pending pending;
    private volatile StatusBarNotification restoring;

    void onTrackChanged() {
        pending = null;
    }

    LockscreenLyricCard(ClassLoader loader, Resolver resolver) throws ReflectiveOperationException {
        Class<?> controller = loader.loadClass(
                "com.oplus.systemui.media.seedling.livealert.MediaLiveAlertController");
        send = controller.getDeclaredMethod("sendDataToPlugin", String.class, StatusBarNotification.class);
        send.setAccessible(true);
        handler = field(controller, "myHandler");
        current = field(controller, "sbn");
        destroyed = field(controller, "isMediaCardDestroy");
        tag = field(controller, "timeStamp");
        this.resolver = resolver;
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        Field result = owner.getDeclaredField(name);
        result.setAccessible(true);
        return result;
    }

    // The controller stores the original SBN before sending it. Clone only on a change and
    // copy the entire nested path, since Notification.clone can share nested parcelables.
    StatusBarNotification prepare(Object owner, Object action, StatusBarNotification original) {
        if (original != null && original == restoring) return original;
        pending = null;
        if (!SEND.equals(action) || original == null || !ZhiBridgeRuntime.enabled()) return original;
        return copyCard(owner, original, resolver);
    }

    @SuppressWarnings("deprecation")
    private StatusBarNotification copyCard(Object owner, StatusBarNotification original, Resolver resolve) {
        Notification notification = original.getNotification();
        if (notification == null || notification.extras == null) return original;
        Bundle media = notification.extras.getBundle(MEDIA);
        ArrayList<?> players = media == null ? null : media.getParcelableArrayList(PLAYERS);
        if (players == null) return original;
        for (int i = 0; i < players.size(); i++) {
            if (!(players.get(i) instanceof Bundle)) continue;
            Bundle player = (Bundle) players.get(i);
            Bundle card = player.getBundle(CARD);
            if (card == null) continue;
            Bundle primary = card.getBundle("primaryData");
            Bundle extra = card.getBundle("extra");
            if (primary == null || extra == null) continue;
            String pkg = primary.getString("pkg", "");
            if (!ZhiBridgeRuntime.isCurrentPlayerPackage(pkg)) continue;
            String lyrics = resolve.resolve(pkg, primary.getString("title", ""),
                    primary.getString("content", ""), extra.getString("lyric"),
                    extra.getBoolean("isLyricSupported"));
            if (lyrics == null) continue;

            Bundle nextExtra = new Bundle(extra);
            nextExtra.putString("lyric", lyrics);
            nextExtra.putBoolean("isLyricSupported", true);
            Bundle nextCard = new Bundle(card);
            nextCard.putBundle("extra", nextExtra);
            Bundle nextPlayer = new Bundle(player);
            nextPlayer.putBundle(CARD, nextCard);
            ArrayList<Bundle> nextPlayers = new ArrayList<>(players.size());
            for (Object item : players) {
                if (!(item instanceof Bundle)) return original;
                nextPlayers.add((Bundle) item);
            }
            nextPlayers.set(i, nextPlayer);
            Bundle nextMedia = new Bundle(media);
            nextMedia.putParcelableArrayList(PLAYERS, nextPlayers);
            StatusBarNotification copy = original.clone();
            copy.getNotification().extras = new Bundle(notification.extras);
            copy.getNotification().extras.putBundle(MEDIA, nextMedia);
            if (resolve == resolver && LockscreenTrackLoadingPolicy.DOTS.equals(lyrics)) {
                pending = new Pending(owner, original);
            }
            return copy;
        }
        return original;
    }

    void release() {
        finish(null, null, null);
    }

    // Give native delivery the first chance. A new card or cancellation supersedes this one.
    // Never rebuild the player list, which could resurrect a dismissed notification.
    void finish(String pkg, String trackKey, String lyrics) {
        Pending request = pending;
        if (request == null) return;
        try {
            Object owner = request.controller.get();
            if (owner == null) return;
            Handler target = (Handler) handler.get(owner);
            if (target == null) return;
            target.postDelayed(() -> {
                if (pending != request) return;
                StatusBarNotification original = request.notification.get();
                try {
                    if (original == null || current.get(owner) != original
                            || destroyed.getBoolean(owner) || original.getTag() == null
                            || !original.getTag().equals(tag.get(owner))) return;
                    StatusBarNotification next = original;
                    if (lyrics != null) {
                        next = copyCard(owner, original, (player, title, artist, nativeText, supported) -> {
                            if (!pkg.equals(player) || !TrackIdentity.matchesHintKey(
                                    trackKey, TrackIdentity.buildKey(title, artist))) return null;
                            return LockscreenTrackLoadingPolicy.padShortLyrics(lyrics);
                        });
                        if (next == original) return;
                    }
                    if (pending != request) return;
                    pending = null;
                    restoring = next;
                    try {
                        send.invoke(owner, SEND, next);
                    } finally {
                        restoring = null;
                    }
                } catch (ReflectiveOperationException | RuntimeException e) {
                    android.util.Log.w("ZHIColorDelivery", "Could not restore lyric card", e);
                }
            }, lyrics == null ? 0L : 250L);
        } catch (IllegalAccessException e) {
            android.util.Log.w("ZHIColorDelivery", "Could not access media handler", e);
        }
    }

    private static final class Pending {
        final WeakReference<Object> controller;
        final WeakReference<StatusBarNotification> notification;

        Pending(Object owner, StatusBarNotification original) {
            controller = new WeakReference<>(owner);
            notification = new WeakReference<>(original);
        }
    }
}
