package com.naivety.zhicolor.bridge;

import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.widget.TextView;

import java.util.Arrays;
import java.util.WeakHashMap;

/** Non-nested auxiliary text passes on the renderer's drawing thread. */
final class LyricAuxiliaryBlur {
    static final int TRANSLATION = 0;
    static final int ROMANIZATION = 1;
    static final int SECONDARY_TRANSLATION = 2;
    static final int SECONDARY_ROMANIZATION = 3;
    private static final int SLOT_COUNT = 4;
    private static final int LEVELS = 16;
    private static final float MAX_RADIUS_DP = 4f;
    private static final int MAX_WIDTH = 4096;
    private static final int MAX_HEIGHT = 1024;
    private static final int MAX_PIXELS = 1536 * 1024;

    // Display lists retain node references, so sharing a mutable node between rows or passes
    // would replace earlier text before the render thread consumes the frame.
    private final WeakHashMap<TextView, RenderNode[]> rows = new WeakHashMap<>();
    private final RenderEffect[] effects = new RenderEffect[LEVELS + 1];
    private final BlurMaskFilter[] masks = new BlurMaskFilter[LEVELS + 1];
    private float density;
    private RenderNode recording;
    private BlurMaskFilter mask;

    Canvas begin(Canvas canvas, TextView view, int slot, float amount, float top, float bottom) {
        mask = null;
        if (canvas == null || view == null || slot < 0 || slot >= SLOT_COUNT
                || !Float.isFinite(amount) || !Float.isFinite(top) || !Float.isFinite(bottom)
                || bottom <= top) return canvas;
        int level = Math.round(Math.min(1f, amount) * LEVELS);
        if (level <= 0) return canvas;
        try {
            float scale = view.getResources().getDisplayMetrics().density;
            if (!Float.isFinite(scale) || scale <= 0f) return canvas;
            if (density != scale) {
                density = scale;
                Arrays.fill(effects, null);
                Arrays.fill(masks, null);
            }
            float radius = Math.min(20f, MAX_RADIUS_DP * density) * level / LEVELS;
            if (!canvas.isHardwareAccelerated()) {
                if (masks[level] == null) {
                    masks[level] = new BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL);
                }
                mask = masks[level];
                return canvas;
            }

            int width = view.getWidth();
            if (width <= 0 || width > MAX_WIDTH || top < -MAX_HEIGHT
                    || bottom > (float) view.getHeight() + MAX_HEIGHT) return canvas;
            int pad = (int) Math.ceil(3f * radius) + 1;
            int y = (int) Math.floor(top) - pad;
            int h = (int) Math.ceil(bottom) + pad - y;
            int w = width + 2 * pad;
            if (w > MAX_WIDTH || h <= 0 || h > MAX_HEIGHT || w * h > MAX_PIXELS) return canvas;

            RenderNode[] slots = rows.get(view);
            if (slots == null) {
                slots = new RenderNode[SLOT_COUNT];
                rows.put(view, slots);
            }
            RenderNode node = slots[slot];
            if (node == null) {
                node = new RenderNode("ZHIColor auxiliary lyric");
                slots[slot] = node;
            }
            if (effects[level] == null) {
                effects[level] = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.DECAL);
            }
            node.setRenderEffect(effects[level]);
            node.setPosition(-pad, y, width + pad, y + h);
            Canvas target = node.beginRecording(w, h);
            recording = node;
            // Keep the caller's coordinates. Its clip and transforms apply once at drawRenderNode.
            target.translate(pad, -y);
            return target;
        } catch (RuntimeException | LinkageError | OutOfMemoryError unavailable) {
            finishRecording(null);
            return canvas;
        }
    }

    BlurMaskFilter softwareMask() {
        return mask;
    }

    boolean end(Canvas original) {
        mask = null;
        return finishRecording(original);
    }

    private boolean finishRecording(Canvas original) {
        RenderNode node = recording;
        recording = null;
        if (node == null) return true;
        try {
            node.endRecording();
            if (original != null) original.drawRenderNode(node);
            return true;
        } catch (RuntimeException | LinkageError | OutOfMemoryError unavailable) {
            // Drop the failed node before the next pass. The original canvas was never modified.
            rows.clear();
            return false;
        }
    }
}
