package com.naivety.zhicolor.bridge;

/**
 * Pure-JVM backdrop color extraction and Tone-80 glow calibration shared between the rendered
 * Apple artwork backdrop and the lockscreen media control glow synchronizer.
 */
public final class AppleBackdropGlowColorPolicy {
    public static final int GRID_COLS = 12;
    public static final int GRID_ROWS = 16;
    public static final int SAMPLE_COUNT = GRID_COLS * GRID_ROWS;

    private static final int HUE_BINS = 12;
    private static final float HUE_BIN_DEGREES = 30.0f;
    private static final float MAX_SCRIM_DARKENING = 0.4f;
    private static final float MIN_SCRIM_FACTOR = 1.0f - MAX_SCRIM_DARKENING;
    private static final float MIN_CHROMATIC_SATURATION = 0.14f;
    private static final float MIN_CHROMATIC_VALUE = 0.10f;
    private static final float MIN_CHROMATIC_DELTA = 0.06f;
    private static final int DEFAULT_ACHROMATIC_GLOW = 0xFFE4E7ED;

    private AppleBackdropGlowColorPolicy() {
    }

    /**
     * Extracts a luminous Tone-80 glow color matching the dominant rendered backdrop region,
     * compensating for the lower-half darkening scrim in the pinch shader.
     */
    public static int extractGlowColor(int[] samples, int cols, int rows) {
        if (samples == null || cols <= 0 || rows <= 0 || samples.length < cols * rows) {
            return 0;
        }

        float totalWeight = 0.0f;
        float weightedR = 0.0f;
        float weightedG = 0.0f;
        float weightedB = 0.0f;

        float chromaticWeight = 0.0f;
        float[] binWeight = new float[HUE_BINS];
        float[] binSin = new float[HUE_BINS];
        float[] binCos = new float[HUE_BINS];
        float[] binSat = new float[HUE_BINS];
        float[] binVal = new float[HUE_BINS];
        float[] hsv = new float[3];

        for (int row = 0; row < rows; row++) {
            float ny = (row + 0.5f) / rows;
            float glY = 1.0f - ny;
            float scrimDarken = clamp(1.0f - 2.0f * glY, 0.0f, 1.0f);
            float scrimFactor = Math.max(MIN_SCRIM_FACTOR, 1.0f - MAX_SCRIM_DARKENING * scrimDarken);

            // Upweight the lower-middle control band where the seekbar and media buttons sit while
            // still letting the upper card edges contribute cleanly.
            float controlOffset = (ny - 0.68f) / 0.28f;
            float verticalWeight = 0.70f + 0.80f * (float) Math.exp(-(controlOffset * controlOffset));

            int rowBase = row * cols;
            for (int col = 0; col < cols; col++) {
                int argb = samples[rowBase + col];
                int alpha = (argb >>> 24) & 0xFF;
                if (alpha < 8) {
                    continue;
                }

                float nx = (col + 0.5f) / cols;
                float edgeBias = 0.90f + 0.20f * Math.abs(nx * 2.0f - 1.0f);
                float sampleWeight = (alpha / 255.0f) * verticalWeight * edgeBias;

                float r = clamp((((argb >>> 16) & 0xFF) / 255.0f) / scrimFactor, 0.0f, 1.0f);
                float g = clamp((((argb >>> 8) & 0xFF) / 255.0f) / scrimFactor, 0.0f, 1.0f);
                float b = clamp(((argb & 0xFF) / 255.0f) / scrimFactor, 0.0f, 1.0f);

                totalWeight += sampleWeight;
                weightedR += r * sampleWeight;
                weightedG += g * sampleWeight;
                weightedB += b * sampleWeight;

                rgbToHsv(r, g, b, hsv);
                float hue = hsv[0];
                float sat = hsv[1];
                float val = hsv[2];
                float delta = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));

                if (sat >= MIN_CHROMATIC_SATURATION && val >= MIN_CHROMATIC_VALUE && delta >= MIN_CHROMATIC_DELTA) {
                    float vibrancy = sampleWeight
                            * (0.25f + 1.75f * sat * sat)
                            * (0.20f + 0.80f * clamp(val, 0.0f, 1.0f));
                    int bin = hueToBin(hue);
                    double rad = Math.toRadians(hue);
                    binWeight[bin] += vibrancy;
                    binSin[bin] += (float) Math.sin(rad) * vibrancy;
                    binCos[bin] += (float) Math.cos(rad) * vibrancy;
                    binSat[bin] += sat * vibrancy;
                    binVal[bin] += val * vibrancy;
                    chromaticWeight += vibrancy;
                }
            }
        }

        if (totalWeight <= 1.0e-5f) {
            return 0;
        }

        if (chromaticWeight <= 1.0e-4f || chromaticWeight < totalWeight * 0.06f) {
            return calibrateAchromaticGlow(
                    weightedR / totalWeight,
                    weightedG / totalWeight,
                    weightedB / totalWeight);
        }

        int bestBin = -1;
        float bestScore = -1.0f;
        for (int b = 0; b < HUE_BINS; b++) {
            if (binWeight[b] <= 0.0f) {
                continue;
            }
            int prev = (b + HUE_BINS - 1) % HUE_BINS;
            int next = (b + 1) % HUE_BINS;
            float score = binWeight[b] + 0.35f * (binWeight[prev] + binWeight[next]);
            if (score > bestScore) {
                bestScore = score;
                bestBin = b;
            }
        }

        if (bestBin < 0) {
            return DEFAULT_ACHROMATIC_GLOW;
        }

        // Split-complementary fallback: if the dominant cluster has very weak saturation while a
        // +/- 150 deg cluster carries stronger chromatic clarity, prefer the vivid cluster.
        float bestAvgSat = binWeight[bestBin] > 1.0e-5f ? (binSat[bestBin] / binWeight[bestBin]) : 0.0f;
        if (bestAvgSat < 0.25f) {
            int bestSplitBin = -1;
            float bestSplitScore = 0.0f;
            for (int offset : new int[]{5, 7}) {
                int candidate = (bestBin + offset) % HUE_BINS;
                if (binWeight[candidate] <= 1.0e-5f) {
                    continue;
                }
                float candidateSat = binSat[candidate] / binWeight[candidate];
                if (candidateSat >= 0.28f && binWeight[candidate] >= binWeight[bestBin] * 0.55f) {
                    float splitScore = binWeight[candidate] * candidateSat;
                    if (splitScore > bestSplitScore) {
                        bestSplitScore = splitScore;
                        bestSplitBin = candidate;
                    }
                }
            }
            if (bestSplitBin >= 0) {
                bestBin = bestSplitBin;
            }
        }

        float clusterWeight = binWeight[bestBin];
        float sumSin = binSin[bestBin];
        float sumCos = binCos[bestBin];
        float sumSat = binSat[bestBin];
        float sumVal = binVal[bestBin];

        int prev = (bestBin + HUE_BINS - 1) % HUE_BINS;
        int next = (bestBin + 1) % HUE_BINS;
        for (int neighbor : new int[]{prev, next}) {
            if (binWeight[neighbor] >= binWeight[bestBin] * 0.25f) {
                float neighborFactor = 0.65f;
                clusterWeight += binWeight[neighbor] * neighborFactor;
                sumSin += binSin[neighbor] * neighborFactor;
                sumCos += binCos[neighbor] * neighborFactor;
                sumSat += binSat[neighbor] * neighborFactor;
                sumVal += binVal[neighbor] * neighborFactor;
            }
        }

        if (clusterWeight <= 1.0e-5f) {
            return DEFAULT_ACHROMATIC_GLOW;
        }

        float finalHue = (float) Math.toDegrees(Math.atan2(sumSin, sumCos));
        if (finalHue < 0.0f) {
            finalHue += 360.0f;
        }
        float avgSat = clamp(sumSat / clusterWeight, 0.0f, 1.0f);
        float avgVal = clamp(sumVal / clusterWeight, 0.0f, 1.0f);
        if (avgSat < MIN_CHROMATIC_SATURATION * 0.85f) {
            return DEFAULT_ACHROMATIC_GLOW;
        }

        return calibrateTone80Glow(finalHue, avgSat, avgVal);
    }

    /**
     * Smoothly blends two ARGB glow colors while preserving full opacity.
     */
    public static int blendGlowColor(int fromColor, int toColor, float fraction) {
        if (toColor == 0) {
            return 0;
        }
        if (fromColor == 0 || fraction >= 1.0f) {
            return toColor | 0xFF000000;
        }
        if (fraction <= 0.0f) {
            return fromColor | 0xFF000000;
        }

        float t = clamp(fraction, 0.0f, 1.0f);
        int fr = (fromColor >>> 16) & 0xFF;
        int fg = (fromColor >>> 8) & 0xFF;
        int fb = fromColor & 0xFF;

        int tr = (toColor >>> 16) & 0xFF;
        int tg = (toColor >>> 8) & 0xFF;
        int tb = toColor & 0xFF;

        int r = Math.round(fr + (tr - fr) * t);
        int g = Math.round(fg + (tg - fg) * t);
        int b = Math.round(fb + (tb - fb) * t);
        return 0xFF000000 | (clampChannel(r) << 16) | (clampChannel(g) << 8) | clampChannel(b);
    }

    /**
     * Returns true when changing between two glow colors produces a perceptible visual difference,
     * suppressing sub-threshold noise across animation frames.
     */
    public static boolean isSignificantColorChange(int firstColor, int secondColor) {
        if (firstColor == secondColor) {
            return false;
        }
        if (firstColor == 0 || secondColor == 0) {
            return true;
        }

        int r1 = (firstColor >>> 16) & 0xFF;
        int g1 = (firstColor >>> 8) & 0xFF;
        int b1 = firstColor & 0xFF;
        int r2 = (secondColor >>> 16) & 0xFF;
        int g2 = (secondColor >>> 8) & 0xFF;
        int b2 = secondColor & 0xFF;

        int dr = Math.abs(r1 - r2);
        int dg = Math.abs(g1 - g2);
        int db = Math.abs(b1 - b2);
        int maxDelta = Math.max(dr, Math.max(dg, db));
        if (maxDelta >= 14 || (dr + dg + db) >= 24) {
            return true;
        }

        float[] hsv1 = new float[3];
        float[] hsv2 = new float[3];
        rgbToHsv(r1 / 255.0f, g1 / 255.0f, b1 / 255.0f, hsv1);
        rgbToHsv(r2 / 255.0f, g2 / 255.0f, b2 / 255.0f, hsv2);
        if (hsv1[1] >= 0.20f && hsv2[1] >= 0.20f) {
            float hueDiff = Math.abs(hsv1[0] - hsv2[0]);
            if (hueDiff > 180.0f) {
                hueDiff = 360.0f - hueDiff;
            }
            return hueDiff >= 10.0f;
        }
        return false;
    }

    private static int calibrateAchromaticGlow(float avgR, float avgG, float avgB) {
        float[] hsv = new float[3];
        rgbToHsv(avgR, avgG, avgB, hsv);
        float sat = Math.min(hsv[1], 0.08f);
        float val = clamp(0.86f + hsv[2] * 0.06f, 0.86f, 0.92f);
        return hsvToArgb(hsv[0], sat, val);
    }

    private static int calibrateTone80Glow(float hue, float avgSat, float avgVal) {
        float targetSat = clamp(0.40f + (avgSat - MIN_CHROMATIC_SATURATION) * 0.56f, 0.40f, 0.82f);
        float targetVal = clamp(0.85f + avgVal * 0.08f, 0.85f, 0.94f);

        // Blue/indigo/violet hues carry lower relative luminance on dark cards and need an extra
        // chroma/value boost to stay vibrant instead of disappearing into grey.
        float blueBoost = blueVioletBoostFactor(hue);
        if (blueBoost > 0.0f) {
            targetSat = clamp(targetSat + 0.14f * blueBoost, 0.42f, 0.94f);
            targetVal = clamp(targetVal + 0.05f * blueBoost, 0.86f, 0.98f);
        }

        return hsvToArgb(hue, targetSat, targetVal);
    }

    private static float blueVioletBoostFactor(float hue) {
        if (hue <= 195.0f || hue >= 300.0f) {
            return 0.0f;
        }
        float distance = Math.abs(hue - 248.0f) / 52.0f;
        return clamp(1.0f - distance * distance, 0.0f, 1.0f);
    }

    private static int hueToBin(float hue) {
        float shifted = hue + (HUE_BIN_DEGREES * 0.5f);
        if (shifted >= 360.0f) {
            shifted -= 360.0f;
        }
        int bin = (int) (shifted / HUE_BIN_DEGREES);
        if (bin < 0) {
            return 0;
        }
        if (bin >= HUE_BINS) {
            return HUE_BINS - 1;
        }
        return bin;
    }

    private static void rgbToHsv(float r, float g, float b, float[] out) {
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float delta = max - min;
        float hue;
        if (delta <= 1.0e-5f) {
            hue = 0.0f;
        } else if (max == r) {
            hue = 60.0f * (((g - b) / delta) % 6.0f);
        } else if (max == g) {
            hue = 60.0f * (((b - r) / delta) + 2.0f);
        } else {
            hue = 60.0f * (((r - g) / delta) + 4.0f);
        }
        if (hue < 0.0f) {
            hue += 360.0f;
        }
        out[0] = hue;
        out[1] = max <= 1.0e-5f ? 0.0f : (delta / max);
        out[2] = max;
    }

    private static int hsvToArgb(float hue, float sat, float val) {
        float h = ((hue % 360.0f) + 360.0f) % 360.0f;
        float s = clamp(sat, 0.0f, 1.0f);
        float v = clamp(val, 0.0f, 1.0f);

        float c = v * s;
        float x = c * (1.0f - Math.abs(((h / 60.0f) % 2.0f) - 1.0f));
        float m = v - c;

        float rf;
        float gf;
        float bf;
        if (h < 60.0f) {
            rf = c;
            gf = x;
            bf = 0.0f;
        } else if (h < 120.0f) {
            rf = x;
            gf = c;
            bf = 0.0f;
        } else if (h < 180.0f) {
            rf = 0.0f;
            gf = c;
            bf = x;
        } else if (h < 240.0f) {
            rf = 0.0f;
            gf = x;
            bf = c;
        } else if (h < 300.0f) {
            rf = x;
            gf = 0.0f;
            bf = c;
        } else {
            rf = c;
            gf = 0.0f;
            bf = x;
        }

        int r = clampChannel(Math.round((rf + m) * 255.0f));
        int g = clampChannel(Math.round((gf + m) * 255.0f));
        int b = clampChannel(Math.round((bf + m) * 255.0f));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int clampChannel(int channel) {
        return Math.max(0, Math.min(255, channel));
    }
}
