// Based on AutoFlappy by itsmarsss (GPL-3.0). Rewritten for Android, 2026-11-30.
package com.autoflappy.mobile;

import java.util.Arrays;

/**
 * Finds the bird and pipes by colour and decides when to tap.
 * No Android code here, so it can be tested on a PC.
 */
public class FlappyBrain {
    public interface Pixels { int rgb(int x, int y); int width(); int height(); }

    public static class Config {
        public int left, top, right, bottom;   // play area
        public int birdX, tapX, tapY;
        public int birdColor, pipeColor;
        public int tolerance = 10, targetPercent = 30, cooldownMs = 150, lookaheadMs = 80;
    }

    private static final int STEP = 4;
    private final Config c;
    private int lastY = -1;
    private long lastTime;
    private double speed;                      // pixels per ms, positive = falling

    public boolean birdSeen;
    public int birdY = -1, gapTop = -1, gapBottom = -1;
    public double target;

    public FlappyBrain(Config c) { this.c = c; }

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
        int reach = Math.max(8, (right - left) / 30);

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

        if (findGap(p, Math.max(left, c.birdX - reach), top, right, bottom)) {
            target = gapBottom - (gapBottom - gapTop) * (c.targetPercent / 100.0);
        } else {
            target = top + (bottom - top) * 0.55;  // no pipe yet: hover near the middle
        }
        double predicted = y + Math.max(0, speed) * c.lookaheadMs;
        return predicted > target;
    }

    /** Middle height of the bird-coloured pixels around the bird's column, or -1. */
    private int findBird(Pixels p, int left, int top, int right, int bottom, int reach) {
        int from = Math.max(left, c.birdX - reach), to = Math.min(right, c.birdX + reach + 1);
        int near = (bottom - top) / 7;
        // Search near the last position first, then the whole height.
        if (lastY >= 0) {
            int y = median(p, from, to, Math.max(top, lastY - near), Math.min(bottom, lastY + near));
            if (y >= 0) return y;
        }
        return median(p, from, to, top, bottom);
    }

    private int median(Pixels p, int x0, int x1, int y0, int y1) {
        if (x1 <= x0 || y1 <= y0) return -1;
        int[] found = new int[((x1 - x0) / 2 + 1) * ((y1 - y0) / 2 + 1)];
        int n = 0;
        for (int y = y0; y < y1; y += 2) {
            for (int x = x0; x < x1; x += 2) {
                if (close(p.rgb(x, y), c.birdColor, c.tolerance)) found[n++] = y;
            }
        }
        if (n < 3) return -1;
        Arrays.sort(found, 0, n);
        return found[n / 2];
    }

    private int pipePixels(Pixels p, int x, int top, int bottom) {
        int n = 0;
        for (int y = top; y < bottom; y += STEP) {
            if (close(p.rgb(x, y), c.pipeColor, c.tolerance)) n++;
        }
        return n;
    }

    /** Finds the opening in the nearest pipe that the bird has not passed yet. */
    private boolean findGap(Pixels p, int from, int top, int right, int bottom) {
        int rows = (bottom - top + STEP - 1) / STEP;
        int needed = Math.max(3, rows * 15 / 100);
        int bestX = -1, best = 0, misses = 0;
        for (int x = from; x < right; x += STEP) {
            int n = pipePixels(p, x, top, bottom);
            if (n >= needed) {
                misses = 0;
                if (n > best) { best = n; bestX = x; }
            } else if (bestX >= 0 && ++misses > 3) {
                break;                          // end of the first pipe
            }
        }
        if (bestX < 0) return false;

        int start = top, bestStart = 0, bestLength = 0;
        for (int y = top; y <= bottom; y += STEP) {
            boolean pipe = y >= bottom || close(p.rgb(bestX, y), c.pipeColor, c.tolerance);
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
