package com.naivety.zhicolor.artwork;

import android.graphics.Bitmap;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.util.EnumMap;
import java.util.Map;

/** Generates crisp square QR matrices and Bitmaps locally without external web dependencies. */
public final class NcmQrGenerator {
    private NcmQrGenerator() {}

    /** Encodes UTF-8 payload into a square boolean matrix (true = dark module). */
    public static boolean[][] encodeMatrix(String content, int minSizePx) {
        if (content == null || content.isEmpty()) {
            throw new IllegalArgumentException("empty_qr_content");
        }
        int target = Math.max(64, minSizePx);
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
        hints.put(EncodeHintType.MARGIN, 1);
        hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
        try {
            BitMatrix matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, target, target, hints);
            int width = matrix.getWidth();
            int height = matrix.getHeight();
            boolean[][] grid = new boolean[height][width];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    grid[y][x] = matrix.get(x, y);
                }
            }
            return grid;
        } catch (WriterException error) {
            throw new IllegalStateException("qr_encode_failed", error);
        }
    }

    /** Renders a monochrome ARGB_8888 Bitmap suitable for Compose Image display. */
    public static Bitmap generateBitmap(String content, int sizePx) {
        boolean[][] grid = encodeMatrix(content, sizePx);
        int height = grid.length;
        int width = grid[0].length;
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            int row = y * width;
            for (int x = 0; x < width; x++) {
                pixels[row + x] = grid[y][x] ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
        return bitmap;
    }
}
