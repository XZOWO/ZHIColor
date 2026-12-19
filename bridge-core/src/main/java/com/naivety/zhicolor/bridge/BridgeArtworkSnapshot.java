package com.naivety.zhicolor.bridge;

import android.graphics.Bitmap;

/**
 * Shares the latest real track artwork captured or decoded in SystemUI with the media bridge
 * so players that omit inline MediaMetadata bitmaps after track changes still sync to the app.
 */
public final class BridgeArtworkSnapshot {
    public static final class Snapshot {
        public final String playerPackage;
        public final String title;
        public final String artist;
        public final String identity;
        public final Bitmap bitmap;
        public final long updatedAtMs;

        Snapshot(
                String playerPackage,
                String title,
                String artist,
                String identity,
                Bitmap bitmap,
                long updatedAtMs) {
            this.playerPackage = playerPackage == null ? "" : playerPackage;
            this.title = title == null ? "" : title;
            this.artist = artist == null ? "" : artist;
            this.identity = identity == null ? "" : identity;
            this.bitmap = bitmap;
            this.updatedAtMs = updatedAtMs;
        }

        public boolean matchesTrackIdentity(
                String mediaId,
                String title,
                String artist,
                String album) {
            if (identity.isEmpty() || playerPackage.isEmpty() || mediaId == null || mediaId.isEmpty()) {
                return false;
            }
            return identity.equals(BackgroundTrackIdentity.key(
                    playerPackage,
                    mediaId,
                    null,
                    title,
                    artist,
                    album));
        }
    }

    private static volatile Snapshot current;

    private BridgeArtworkSnapshot() {}

    public static void publish(
            String playerPackage,
            String title,
            String artist,
            String identity,
            Bitmap bitmap,
            boolean artMissing) {
        if (artMissing || bitmap == null || bitmap.isRecycled() || playerPackage == null || playerPackage.isEmpty()) {
            clearIfPlayerMatchesOrAll(playerPackage);
            return;
        }
        current = new Snapshot(
                playerPackage,
                title,
                artist,
                identity,
                bitmap,
                System.currentTimeMillis());
    }

    public static Snapshot latest() {
        Snapshot snapshot = current;
        if (snapshot == null || snapshot.bitmap == null || snapshot.bitmap.isRecycled()) {
            return null;
        }
        return snapshot;
    }

    public static void clear() {
        current = null;
    }

    private static void clearIfPlayerMatchesOrAll(String playerPackage) {
        Snapshot snapshot = current;
        if (snapshot == null) return;
        if (playerPackage == null || playerPackage.isEmpty() || playerPackage.equals(snapshot.playerPackage)) {
            current = null;
        }
    }
}
