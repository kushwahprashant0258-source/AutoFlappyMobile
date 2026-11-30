// Ported from AutoFlappy by itsmarsss (GPL-3.0). Modified for Android, 2026-11-30.
package com.autoflappy.mobile;

/** Decides when to tap. No Android code here, so it can be tested on a PC. */
public class FlappyBrain {
    public interface Pixels { int rgb(int x, int y); int width(); int height(); }

    public static class Config {
        public int flappyX, pipeX, checkPipeX, topY, bottomY, minY, range, tapX, tapY;
        public int birdColor = 0x412936, backColor = 0xFFFFFF;
        public int tolerance = 10, targetPercent = 55, cooldownMs = 120;
    }

    private final Config c;
    private int top = -1, bottom = -1;
    private double target;
    public boolean birdSeen;

    public FlappyBrain(Config c) { this.c = c; }

    public double target() { return target; }

    public static boolean close(int a, int b, int tolerancePercent) {
        double t = 255 * (tolerancePercent / 100.0);
        return Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) <= t
                && Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)) <= t
                && Math.abs((a & 255) - (b & 255)) <= t;
    }

    private boolean isBack(int rgb) { return close(rgb, c.backColor, c.tolerance); }

    /** Looks at one frame and returns true if the screen should be tapped. */
    public boolean shouldTap(Pixels p) {
        int end = Math.min(c.bottomY, p.height());
        int height = end - c.topY;
        birdSeen = false;
        if (height <= 6 || c.flappyX >= p.width() || c.checkPipeX >= p.width()) return false;

        if (!isBack(p.rgb(c.checkPipeX, c.topY + 2))) updateGap(p, height);

        for (int y = 0; y < height; y++) {
            if (close(p.rgb(c.flappyX, c.topY + y), c.birdColor, c.tolerance)) {
                birdSeen = true;
                boolean belowTarget = top >= 0 && bottom > 0 && y > target;
                return belowTarget || c.topY + y > c.minY;
            }
        }
        return false;
    }

    private void updateGap(Pixels p, int height) {
        int left = Math.max(0, c.pipeX - c.range / 2);
        int right = Math.min(p.width(), c.pipeX + c.range / 2);
        if (left >= right) return;
        int x = left;
        for (int i = left; i < right; i++) {
            if (!isBack(p.rgb(i, c.topY + 5))) x = i;
        }
        int gapStart = -1;
        for (int y = 0; y < height; y++) {
            boolean back = isBack(p.rgb(x, c.topY + y));
            if (gapStart < 0) {
                if (back) gapStart = y;
            } else if (!back) {
                top = gapStart;
                bottom = y;
                target = bottom + (top - bottom) * (c.targetPercent / 100.0);
                return;
            }
        }
    }
}
