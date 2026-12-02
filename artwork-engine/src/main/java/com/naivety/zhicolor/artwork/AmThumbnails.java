package com.naivety.zhicolor.artwork;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Thumbnail cache for the artwork settings UI; never used by the lock-screen service.
 * Keeps a memory LRU cache and persists selected bound thumbnails on disk for offline display.
 */
final class AmThumbnails {
    private static final int MAX_BYTES = 1024 * 1024;
    private static final LruCache<String, Bitmap> MEMORY = new LruCache<>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getAllocationByteCount(); }
    };
    private static final ThreadPoolExecutor IO = new ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(64), runnable -> {
                Thread thread = new Thread(runnable, "artwork-am-thumbs");
                thread.setDaemon(true);
                return thread;
            }, new ThreadPoolExecutor.DiscardOldestPolicy());

    private AmThumbnails() {}

    static Bitmap loadAlbum(Context context, String url, int px) {
        if (url == null || url.isEmpty()) return null;
        String key = "album:" + url;
        Bitmap cached = MEMORY.get(key);
        if (cached != null) return cached;
        Context app = context.getApplicationContext();
        boolean netease = NcmArtwork.imageHost(URI.create(url));
        if (!AmSettings.connected(app) || (netease && !NcmSession.enabled(app))) return null;
        try {
            Bitmap loaded = download(url, Math.max(1, px));
            if (loaded != null) MEMORY.put(key, loaded);
            return loaded;
        } catch (IOException ignored) {
            return null;
        }
    }

    static Bitmap loadVideo(File file, int px) {
        if (file == null || !file.isFile()) return null;
        String key = "video:" + file.getName();
        Bitmap cached = MEMORY.get(key);
        if (cached != null) return cached;
        try {
            Bitmap loaded = frame(file, Math.max(1, px));
            if (loaded != null) MEMORY.put(key, loaded);
            return loaded;
        } catch (IOException ignored) {
            return null;
        }
    }

    static Bitmap loadBound(Context context, String scope, String albumId, int px) {
        if (scope == null || scope.isEmpty() || albumId == null || albumId.isEmpty()) return null;
        String key = boundKey(scope, albumId);
        Bitmap cached = MEMORY.get(key);
        if (cached != null) return cached;
        File file = boundFile(context, scope, albumId);
        if (!file.isFile()) return null;
        Bitmap loaded = decodeFile(file, Math.max(1, px));
        if (loaded != null) MEMORY.put(key, loaded);
        return loaded;
    }

    static void albumAsync(Context context, String url, int px, Consumer<Bitmap> onLoaded) {
        String key = (url == null || url.isEmpty()) ? null : "album:" + url;
        loadAsync(key, () -> loadAlbum(context, url, px), onLoaded);
    }

    static void videoAsync(File file, int px, Consumer<Bitmap> onLoaded) {
        String key = file == null ? null : "video:" + file.getName();
        loadAsync(key, () -> loadVideo(file, px), onLoaded);
    }

    static void boundAsync(Context context, String scope, String albumId, int px, Consumer<Bitmap> onLoaded) {
        String key = (scope == null || scope.isEmpty() || albumId == null || albumId.isEmpty())
                ? null : boundKey(scope, albumId);
        loadAsync(key, () -> loadBound(context, scope, albumId, px), onLoaded);
    }

    /** Keeps the search art of a newly bound album, if it was shown or cached in memory. */
    static void keep(Context context, String url, String scope, String albumId) {
        Bitmap bitmap = (url == null || url.isEmpty()) ? null : MEMORY.get("album:" + url);
        if (bitmap == null) return;
        MEMORY.put(boundKey(scope, albumId), bitmap);
        File target = boundFile(context, scope, albumId);
        submit(() -> {
            File folder = target.getParentFile();
            if (folder == null || !folder.isDirectory() && !folder.mkdirs()) return null;
            File temp = File.createTempFile("thumb-", ".part", folder);
            try {
                try (FileOutputStream stream = new FileOutputStream(temp)) {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 88, stream);
                }
                if (!temp.renameTo(target)) throw new IOException("thumb_commit");
            } finally {
                if (temp.isFile()) temp.delete();
            }
            return null;
        });
    }

    static void forget(Context context, String scope, String albumId) {
        MEMORY.remove(boundKey(scope, albumId));
        File file = boundFile(context, scope, albumId);
        submit(file::delete);
    }

    private static String boundKey(String scope, String albumId) { return "bound:" + scope + "-" + albumId; }

    /** Scope is a validated AM country, "local", or "netease"; the album ID is digits/UUID. */
    private static File boundFile(Context context, String scope, String albumId) {
        return new File(new File(context.getCacheDir(), "am-thumbs"),
                scope.toLowerCase(Locale.ROOT) + "-" + albumId + ".jpg");
    }

    private static void loadAsync(String key, Callable<Bitmap> source, Consumer<Bitmap> onLoaded) {
        Bitmap cached = key == null ? null : MEMORY.get(key);
        if (cached != null) {
            onLoaded.accept(cached);
            return;
        }
        onLoaded.accept(null);
        if (key == null) return;
        Looper mainLooper = Looper.getMainLooper();
        Handler main = mainLooper == null ? null : new Handler(mainLooper);
        submit(() -> {
            Bitmap bitmap = source.call();
            if (bitmap == null) return null;
            if (main != null) main.post(() -> onLoaded.accept(bitmap));
            else onLoaded.accept(bitmap);
            return null;
        });
    }

    private static void submit(Callable<?> work) {
        try {
            IO.execute(() -> {
                try { work.call(); } catch (Exception ignored) { /* missing thumbnail keeps placeholder */ }
            });
        } catch (RejectedExecutionException ignored) { /* queue full */ }
    }

    private static Bitmap download(String url, int px) throws IOException {
        URI uri = URI.create(url);
        boolean netease = NcmArtwork.imageHost(uri);
        if (!AmPage.artworkHost(uri) && !netease) return null;
        HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
        try {
            connection.setConnectTimeout(8_000);
            connection.setReadTimeout(8_000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            if (netease) {
                connection.setRequestProperty("Referer", "https://music.163.com/");
                connection.setRequestProperty("Cookie", "");
                connection.setRequestProperty("Authorization", "");
            }
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK
                    || connection.getContentLengthLong() > MAX_BYTES) return null;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream stream = connection.getInputStream()) {
                byte[] buffer = new byte[16 * 1024];
                for (int count; (count = stream.read(buffer)) != -1;) {
                    bytes.write(buffer, 0, count);
                    if (bytes.size() > MAX_BYTES) return null;
                }
            }
            byte[] data = bytes.toByteArray();
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample(bounds, px);
            return BitmapFactory.decodeByteArray(data, 0, data.length, options);
        } finally {
            connection.disconnect();
        }
    }

    private static Bitmap decodeFile(File file, int px) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), bounds);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample(bounds, px);
        return BitmapFactory.decodeFile(file.getPath(), options);
    }

    private static Bitmap frame(File file, int px) throws IOException {
        try (MediaMetadataRetriever retriever = new MediaMetadataRetriever()) {
            retriever.setDataSource(file.getPath());
            return retriever.getScaledFrameAtTime(400_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, px, px);
        }
    }

    private static int sample(BitmapFactory.Options bounds, int px) {
        int sample = 1, smaller = Math.min(bounds.outWidth, bounds.outHeight);
        while (smaller / (sample * 2) >= px) sample *= 2;
        return sample;
    }
}
