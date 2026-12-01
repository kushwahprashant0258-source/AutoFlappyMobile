// Based on AutoFlappy by itsmarsss (GPL-3.0). Rewritten for Android, 2026-11-30.
package com.autoflappy.mobile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the bird and pipes by colour and decides when to tap.
 * No Android code here, so it can be tested on a PC.
 */
public class FlappyBrain {
    public interface Pixels { int rgb(int x, int y); int width(); int height(); }

    public static class Config {
        public int left, top, right, bottom;   // play area
        public int birdX, tapX, tapY;
        public int[] birdColors = new int[0];  // colours that belong to the bird only
        public int pipeColor, capColor;
        public int tolerance = 8, targetPercent = 30, cooldownMs = 150, lookaheadMs = 80, tapMs = 30, trim = 0;
        public boolean smart;
    }

    private static final int STEP = 4;
    private static final int BIRD_TOLERANCE = 6;
    private final Config c;
    private int lastY = -1;
    private long lastTime;
    private double speed;                      // pixels per ms, positive = falling

    public boolean birdSeen;
    public int birdY = -1, gapTop = -1, gapBottom = -1;
    public double target;

    private final Pilot pilot;

    public FlappyBrain(Config c) { this(c, c.smart ? new Pilot(c.lookaheadMs) : null); }

    /** Passing the same pilot again keeps what it has learned between games. */
    FlappyBrain(Config c, Pilot pilot) {
        this.c = c;
        this.pilot = pilot;
    }

    public static boolean close(int a, int b, int tolerancePercent) {
        double t = 255 * (tolerancePercent / 100.0);
        return Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) <= t
                && Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)) <= t
                && Math.abs((a & 255) - (b & 255)) <= t;
    }

    /** Looks at one frame and returns true if the screen should be tapped. */
    public boolean shouldTap(Pixels p, long timeMs) {
        int left = Math.max(0, c.left), top = Math.max(0, c.top);
        int right = Math.min(p.width(), c.right), bottom = Math.min(p.height(), c.bottom);
        birdSeen = false;
        if (right - left < 50 || bottom - top < 50) return false;
        int reach = reach(left, right);

        int y = findBird(p, left, top, right, bottom, reach);
        if (y < 0) return false;
        birdSeen = true;
        birdY = y;

        long dt = timeMs - lastTime;
        if (lastY < 0 || dt <= 0 || dt > 300 || Math.abs(y - lastY) > (bottom - top) / 5) {
            speed = 0;
        } else {
            speed = 0.4 * speed + 0.6 * (y - lastY) / dt;
        }
        lastY = y;
        lastTime = timeMs;

        boolean pipe = findGap(p, Math.max(left, c.birdX - reach), top, right, bottom);
        if (pilot != null) {
            pilot.see(timeMs, y, bottom - top);
            target = pipe ? pilot.line(gapTop, gapBottom, reach / 2, c.trim) : top + (bottom - top) * 0.6;
            boolean tap = pilot.shouldTap(target);
            if (tap) pilot.tapped(timeMs);
            return tap;
        }
        if (pipe) {
            target = gapBottom - (gapBottom - gapTop) * (c.targetPercent / 100.0);
        } else {
            target = top + (bottom - top) * 0.55;  // no pipe yet: hover near the middle
        }
        double predicted = y + Math.max(0, speed) * c.lookaheadMs;
        return predicted > target;
    }

    public static int reach(int left, int right) { return Math.max(8, (right - left) / 40); }

    /**
     * Picks the colours around the tapped point that are rare in the rest of the picture,
     * so that scenery with similar colours is not mistaken for the bird.
     */
    public static int[] learnBird(Pixels p, int bx, int by, int left, int top, int right, int bottom) {
        int r = reach(left, right);
        Map<Integer, int[]> bins = new HashMap<>();   // key -> {inside, outside, sample colour}
        for (int y = Math.max(0, top); y < Math.min(p.height(), bottom); y++) {
            for (int x = Math.max(0, left); x < Math.min(p.width(), right); x++) {
                boolean inside = (x - bx) * (x - bx) + (y - by) * (y - by) <= r * r * 4 / 9;
                boolean near = Math.abs(x - bx) <= r && Math.abs(y - by) <= r;
                if (near && !inside) continue;        // edge of the bird: counts for neither
                int rgb = p.rgb(x, y);
                int key = rgb & 0xF8F8F8;
                int[] b = bins.get(key);
                if (b == null) bins.put(key, b = new int[]{0, 0, rgb});
                if (inside) { b[0]++; b[2] = rgb; } else b[1]++;
            }
        }
        List<int[]> found = new ArrayList<>();        // {inside, colour}
        for (int[] b : bins.values()) {
            if (b[0] == 0) continue;
            int outside = 0;
            for (int[] o : bins.values()) {
                if (o[1] > 0 && close(b[2], o[2], BIRD_TOLERANCE)) outside += o[1];
            }
            if (outside <= b[0] / 2) found.add(new int[]{b[0], b[2]});
        }
        found.sort((a, b) -> b[0] != a[0] ? b[0] - a[0] : a[1] - b[1]);
        int[] colors = new int[Math.min(24, found.size())];
        for (int i = 0; i < colors.length; i++) colors[i] = found.get(i)[1];
        return colors;
    }

    private boolean isBird(int rgb) {
        for (int color : c.birdColors) if (close(rgb, color, BIRD_TOLERANCE)) return true;
        return false;
    }

    /** Height of the densest patch of bird-only colours in the bird's column, or -1. */
    private int findBird(Pixels p, int left, int top, int right, int bottom, int reach) {
        int near = (bottom - top) / 7;
        // Search near the last position first, then the whole height.
        if (lastY >= 0) {
            int y = cluster(p, left, right, Math.max(top, lastY - near), Math.min(bottom, lastY + near), reach);
            if (y >= 0) return y;
        }
        return cluster(p, left, right, top, bottom, reach);
    }

    private int cluster(Pixels p, int left, int right, int y0, int y1, int reach) {
        int x0 = Math.max(left, c.birdX - reach), x1 = Math.min(right, c.birdX + reach + 1);
        if (x1 <= x0 || y1 <= y0) return -1;
        int[] rows = new int[(y1 - y0 + 1) / 2];
        for (int i = 0; i < rows.length; i++) {
            for (int x = x0; x < x1; x += 2) {
                if (isBird(p.rgb(x, y0 + i * 2))) rows[i]++;
            }
        }
        int window = Math.max(1, reach), sum = 0, best = 0, bestEnd = 0;
        for (int i = 0; i < rows.length; i++) {
            sum += rows[i];
            if (i >= window) sum -= rows[i - window];
            if (sum > best) { best = sum; bestEnd = i; }
        }
        if (best < Math.max(3, reach / 3)) return -1;
        long total = 0;
        for (int i = Math.max(0, bestEnd - window + 1); i <= bestEnd; i++) total += (long) rows[i] * (y0 + i * 2);
        return (int) (total / best);
    }

    private int pipePixels(Pixels p, int x, int top, int bottom) {
        int n = 0;
        for (int y = top; y < bottom; y += STEP) {
            if (close(p.rgb(x, y), c.pipeColor, c.tolerance)) n++;
        }
        return n;
    }

    /** A row belongs to the pipe if the body or end-cap colour shows anywhere across its width. */
    private boolean isPipeRow(Pixels p, int firstX, int lastX, int y) {
        for (int x = firstX; x <= lastX; x += 2) {
            int rgb = p.rgb(x, y);
            if (close(rgb, c.pipeColor, c.tolerance) || close(rgb, c.capColor, c.tolerance + 4)) return true;
        }
        return false;
    }

    /** Finds the opening in the nearest pipe that the bird has not passed yet. */
    private boolean findGap(Pixels p, int from, int top, int right, int bottom) {
        int rows = (bottom - top + STEP - 1) / STEP;
        int needed = Math.max(3, rows * 15 / 100);
        int firstX = -1, lastX = -1, best = 0, misses = 0;
        for (int x = from; x < right; x += STEP) {
            int n = pipePixels(p, x, top, bottom);
            if (n >= needed) {
                misses = 0;
                if (firstX < 0) firstX = x;
                lastX = x;
                best = Math.max(best, n);
            } else if (firstX >= 0 && ++misses > 3) {
                break;                          // end of the first pipe
            }
        }
        if (firstX < 0) return false;

        int start = top, bestStart = 0, bestLength = 0;
        for (int y = top; y <= bottom; y += STEP) {
            boolean pipe = y >= bottom || isPipeRow(p, firstX, lastX, y);
            if (pipe) {
                if (y - start > bestLength) { bestLength = y - start; bestStart = start; }
                start = y + STEP;
            }
        }
        int height = bottom - top;
        if (bestLength < height * 8 / 100 || bestLength > height * 85 / 100) return false;
        gapTop = bestStart;
        gapBottom = Math.min(bottom, bestStart + bestLength);
        return true;
    }
}
