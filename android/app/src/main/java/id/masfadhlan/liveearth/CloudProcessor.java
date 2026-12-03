package id.masfadhlan.liveearth;

/**
 * Turns NOAA's global longwave-infrared mosaic into a cloud-opacity map (0..255 per pixel).
 * Pure Java, no Android dependencies, so it can be tested on a computer.
 *
 * In the infrared picture bright = cold. Cloud tops are cold, but so is winter ground, so
 * brightness alone is not cloud. Each pixel is compared with an estimate of the clear-sky
 * background around it (a grey-scale "opening" on a coarse grid); cloud is what stands above it.
 * Where no satellite sees (beyond about 72 degrees latitude) the static cloud map is used.
 * Output is two bytes per pixel: opacity, then cloud-top height (colder top = higher).
 */
public final class CloudProcessor {
    private CloudProcessor() {}

    static final int COARSE = 8;        // background grid: 8x8 source pixels per cell
    static final int WINDOW = 5;        // opening radius in coarse cells (~7 degrees at 2048 px wide)
    static final float EX_LO = 10f, EX_HI = 70f;    // brightness above background -> opacity ramp
    static final float COLD_LO = 200f, COLD_HI = 240f; // very cold tops are cloud whatever the background
    static final float TOP_LO = 110f, TOP_HI = 235f;     // IR brightness -> cloud-top height 0..1
    static final float LIVE_LAT_FULL = 62f, LIVE_LAT_NONE = 70f; // blend to static map toward the poles

    /**
     * @param argb     source pixels (ARGB ints), w x h, equirectangular, -180..180, 90..-90
     * @param fallback static cloud opacity (w*h bytes) for where there is no data; may be null
     * @return 2*w*h bytes: per pixel opacity then top height (unsigned)
     */
    public static byte[] process(int[] argb, int w, int h, byte[] fallback) {
        int n = w * h;
        int[] value = new int[n];
        boolean[] seen = new boolean[n];
        for (int i = 0; i < n; i++) {
            int p = argb[i];
            int a = p >>> 24;
            int r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
            if (a >= 8) { value[i] = (r + g + b) / 3; seen[i] = true; }
        }
        closeSeams(value, seen, w, h);
        float[] bg = background(value, seen, w, h);

        byte[] out = new byte[2 * n];
        for (int y = 0; y < h; y++) {
            float lat = Math.abs(90f - (y + 0.5f) * 180f / h);
            float liveW = 1f - smoothstep(LIVE_LAT_FULL, LIVE_LAT_NONE, lat);
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                float fb = fallback != null ? (fallback[i] & 255) : 0f;
                float fbH = smoothstep(.15f * 255f, 255f, fb) * 255f;   // static map: thicker = taller
                if (!seen[i] || liveW <= 0f) {
                    out[2 * i] = (byte) Math.round(fb);
                    out[2 * i + 1] = (byte) Math.round(fbH);
                    continue;
                }
                float ex = value[i] - bg[i];
                float c = Math.max(smoothstep(EX_LO, EX_HI, ex), smoothstep(COLD_LO, COLD_HI, value[i]));
                float v = c * 255f * liveW + fb * (1f - liveW);
                float hgt = smoothstep(TOP_LO, TOP_HI, value[i]) * 255f * liveW + fbH * (1f - liveW);
                out[2 * i] = (byte) Math.round(Math.min(255f, Math.max(0f, v)));
                out[2 * i + 1] = (byte) Math.round(Math.min(255f, Math.max(0f, hgt)));
            }
        }
        return out;
    }

    /** Fill one-pixel holes (the mosaic has a seam at the antimeridian). */
    static void closeSeams(int[] value, boolean[] seen, int w, int h) {
        boolean[] was = seen.clone();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (was[i]) continue;
                int l = y * w + (x + w - 1) % w, r = y * w + (x + 1) % w;
                if (was[l] && was[r]) { value[i] = (value[l] + value[r]) / 2; seen[i] = true; }
            }
        }
    }

    /** Clear-sky estimate: coarse mean, then min-filter, then max-filter (opening), upsampled. */
    static float[] background(int[] value, boolean[] seen, int w, int h) {
        int cw = w / COARSE, ch = h / COARSE;
        float[] mean = new float[cw * ch];
        boolean[] ok = new boolean[cw * ch];
        for (int cy = 0; cy < ch; cy++) {
            for (int cx = 0; cx < cw; cx++) {
                long sum = 0; int cnt = 0;
                for (int dy = 0; dy < COARSE; dy++) {
                    int row = (cy * COARSE + dy) * w;
                    for (int dx = 0; dx < COARSE; dx++) {
                        int i = row + cx * COARSE + dx;
                        if (seen[i]) { sum += value[i]; cnt++; }
                    }
                }
                int c = cy * cw + cx;
                if (cnt > COARSE * COARSE / 4) { mean[c] = (float) sum / cnt; ok[c] = true; }
            }
        }
        float[] eroded = filter(mean, ok, cw, ch, true);
        float[] opened = filter(eroded, ok, cw, ch, false);

        float[] bg = new float[w * h];
        for (int y = 0; y < h; y++) {
            float fy = (y + 0.5f) / COARSE - 0.5f;
            int y0 = clamp((int) Math.floor(fy), 0, ch - 1), y1 = clamp(y0 + 1, 0, ch - 1);
            float ty = Math.min(1f, Math.max(0f, fy - y0));
            for (int x = 0; x < w; x++) {
                float fx = (x + 0.5f) / COARSE - 0.5f;
                int x0 = (int) Math.floor(fx);
                float tx = fx - x0;
                x0 = (x0 % cw + cw) % cw;
                int x1 = (x0 + 1) % cw;
                float a = lerp(opened[y0 * cw + x0], opened[y0 * cw + x1], tx);
                float b = lerp(opened[y1 * cw + x0], opened[y1 * cw + x1], tx);
                bg[y * w + x] = lerp(a, b, ty);
            }
        }
        return bg;
    }

    /** Separable min (erode) or max (dilate) over a square window; x wraps, y clamps. */
    static float[] filter(float[] src, boolean[] ok, int cw, int ch, boolean min) {
        float init = min ? Float.MAX_VALUE : -Float.MAX_VALUE;
        float[] tmp = new float[cw * ch];
        for (int y = 0; y < ch; y++) {
            for (int x = 0; x < cw; x++) {
                float m = init;
                for (int d = -WINDOW; d <= WINDOW; d++) {
                    int c = y * cw + ((x + d) % cw + cw) % cw;
                    if (ok[c]) m = min ? Math.min(m, src[c]) : Math.max(m, src[c]);
                }
                tmp[y * cw + x] = m;
            }
        }
        float[] out = new float[cw * ch];
        for (int y = 0; y < ch; y++) {
            for (int x = 0; x < cw; x++) {
                float m = init;
                for (int d = -WINDOW; d <= WINDOW; d++) {
                    int yy = y + d;
                    if (yy < 0 || yy >= ch) continue;
                    float v = tmp[yy * cw + x];
                    if (v != init) m = min ? Math.min(m, v) : Math.max(m, v);
                }
                out[y * cw + x] = (m == init) ? 0f : m;
            }
        }
        return out;
    }

    static float smoothstep(float a, float b, float x) {
        float t = Math.min(1f, Math.max(0f, (x - a) / (b - a)));
        return t * t * (3f - 2f * t);
    }
    static float lerp(float a, float b, float t) { return a + (b - a) * t; }
    static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
}
