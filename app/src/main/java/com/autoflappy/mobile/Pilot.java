// Part of AutoFlappy Mobile (GPL-3.0), added 2026-12-01.
package com.autoflappy.mobile;

import java.util.Arrays;

/**
 * A very light on-device bot. It learns how fast the bird falls, how strong a flap is and how
 * late taps arrive, then predicts where the bird will be when a new tap would take effect.
 * It uses a few small arrays and a handful of calculations per frame.
 */
class Pilot {
    private static final int SIZE = 24, MEMORY = 15;
    private final double[] times = new double[SIZE], heights = new double[SIZE];
    private int count;                          // samples since the last flap was seen

    private final double[] gravities = new double[MEMORY], flaps = new double[MEMORY];
    private int gravityCount, flapCount;
    double gravity, flap, delay;
    private double frame = 25;

    private final double[] pending = new double[8];  // send times of taps not yet seen
    private int waiting;
    private double lastTime = -1, lastY, lastSpeed;
    private boolean flapped;                     // the current samples began with a flap
    private double flapTap = -1;                 // send time of the tap that caused that flap
    private final double[] delays = new double[MEMORY];
    private int delayCount;
    private double oldTime, oldHeight, oldSpeed; // curve of the samples before that flap
    private boolean haveOld;

    Pilot(int startDelayMs) { delay = Math.max(30, Math.min(220, startDelayMs)); }

    void see(long time, int y, int area) {
        if (gravity == 0) { gravity = area * 2e-6; flap = area * 7e-4; }   // starting guesses
        double dt = time - lastTime;
        if (lastTime < 0 || dt <= 0 || dt > 250 || Math.abs(y - lastY) > area / 5.0) {
            count = 0;
            waiting = 0;
            flapped = false;
            haveOld = false;
            lastSpeed = 0;
            add(time, y);
        } else {
            frame += 0.1 * (dt - frame);
            boolean jump = false;
            if (count >= 2) {
                // Compare the movement over two frames with what falling alone would give.
                double span = time - times[count - 2];
                double moved = (y - heights[count - 2]) / span;
                int keep = count--;
                double lastBefore = lastTime;
                lastTime = times[count - 1];
                double before = speed() + gravity * (time - span / 2 - lastTime);
                lastTime = lastBefore;
                count = keep;
                jump = moved < -flap * 0.2 && moved - before < -flap * JUMP;
            }
            if (jump) {
                double keptTime = times[count - 1], keptY = heights[count - 1];
                count--;                                  // this sample may be after the flap
                finishSegment();
                haveOld = fit();
                oldTime = fitTime; oldHeight = fitHeight; oldSpeed = fitSpeed;
                flapTap = -1;
                if (waiting > 0) { flapTap = pending[0]; drop(); }
                count = 0;
                add(keptTime, keptY);
                flapped = true;
            }
            add(time, y);
            lastSpeed = (y - lastY) / dt;
        }
        while (waiting > 0 && time - pending[0] > delay + (delayCount < 3 ? 250 : 130)) drop();   // the game ignored it
        lastTime = time;
        lastY = y;
    }

    void tapped(long time) {
        if (waiting == pending.length) drop();
        pending[waiting++] = time;
    }

    private void drop() {
        System.arraycopy(pending, 1, pending, 0, --waiting);
    }

    private void add(double time, double y) {
        if (count == SIZE) {
            System.arraycopy(times, 1, times, 0, SIZE - 1);
            System.arraycopy(heights, 1, heights, 0, SIZE - 1);
            count--;
            flapped = false;
        }
        times[count] = time;
        heights[count++] = y;
    }

    private double fitSpeed, fitHeight, fitTime;

    /** Fits the falling curve to the current samples, using the learned gravity. */
    private boolean fit() {
        int from = count > 3 ? 1 : 0, n = count - from;
        if (n < 3) return false;
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        for (int i = from; i < count; i++) {
            double x = times[i] - times[from];
            double y = heights[i] - 0.5 * gravity * x * x;
            sx += x; sy += y; sxx += x * x; sxy += x * y;
        }
        double d = n * sxx - sx * sx;
        if (d == 0) return false;
        fitSpeed = (n * sxy - sx * sy) / d;
        fitHeight = (sy - fitSpeed * sx) / n;
        fitTime = times[from];
        return true;
    }

    /** Where the curves before and after a flap cross is the moment the flap happened. */
    private void measureFlap() {
        if (!haveOld || !fit()) return;
        double newTime = fitTime, newHeight = fitHeight, newSpeed = fitSpeed;
        double t = times[0];
        for (int i = 0; i < 6; i++) {
            double a = t - oldTime, b = t - newTime;
            double difference = oldHeight + oldSpeed * a + 0.5 * gravity * a * a
                    - (newHeight + newSpeed * b + 0.5 * gravity * b * b);
            double slope = oldSpeed + gravity * a - (newSpeed + gravity * b);
            if (Math.abs(slope) < 1e-6) return;
            t -= difference / slope;
        }
        if (Math.abs(t - times[0]) > 120) return;
        double start = -(newSpeed + gravity * (t - newTime));
        if (start > gravity * 80 && start < gravity * 900) {
            flaps[flapCount++ % MEMORY] = start;
            if (flapCount >= 3) flap = median(flaps, flapCount);
        }
        if (flapTap >= 0 && t - flapTap > 0 && t - flapTap < 300) {
            delays[delayCount++ % MEMORY] = t - flapTap;
            if (delayCount >= 3) delay = median(delays, delayCount);
        }
    }

    private void finishSegment() {
        if (flapped) measureFlap();
        if (count < 6 || times[count - 1] - times[0] < 150) return;
        double s0 = 0, s1 = 0, s2 = 0, s3 = 0, s4 = 0, t0 = 0, t1 = 0, t2 = 0;
        for (int i = 1; i < count; i++) {
            double x = times[i] - times[1], v = heights[i];
            s0++; s1 += x; s2 += x * x; s3 += x * x * x; s4 += x * x * x * x;
            t0 += v; t1 += x * v; t2 += x * x * v;
        }
        double det = s4 * (s2 * s0 - s1 * s1) - s3 * (s3 * s0 - s1 * s2) + s2 * (s3 * s1 - s2 * s2);
        if (Math.abs(det) < 1e-6) return;
        double a = (t2 * (s2 * s0 - s1 * s1) - s3 * (t1 * s0 - s1 * t0) + s2 * (t1 * s1 - s2 * t0)) / det;
        double g = 2 * a;
        if (g < gravity * 0.3 || g > gravity * 3) return;
        gravities[gravityCount++ % MEMORY] = g;
        if (gravityCount >= 3) gravity = median(gravities, gravityCount);
    }

    private static double median(double[] values, int n) {
        double[] copy = Arrays.copyOf(values, Math.min(n, MEMORY));
        Arrays.sort(copy);
        return copy[copy.length / 2];
    }

    /** Current speed (positive = falling), from the recent samples and the learned gravity. */
    private double speed() {
        int from = Math.max(0, count - 5);
        int n = count - from;
        double since = lastTime - times[0] + frame / 2;
        double expected = flapped ? -flap + gravity * since : lastSpeed + gravity * frame / 2;
        if (n < 2) return expected;
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        for (int i = from; i < count; i++) {
            double x = times[i] - lastTime;
            double y = heights[i] - 0.5 * gravity * x * x;     // remove the curve, leaving a line
            sx += x; sy += y; sxx += x * x; sxy += x * y;
        }
        double d = n * sxx - sx * sx;
        if (d == 0) return expected;
        double fitted = (n * sxy - sx * sy) / d;
        double trust = flapped ? Math.min(1, (n - 1) / 4.0) : 1;
        return fitted * trust + expected * (1 - trust);
    }

    double lift() { return flap * flap / (2 * gravity); }

    /** The height below which the bird should not be allowed to fall. */
    double line(int gapTop, int gapBottom, int birdHalf, int trimPercent) {
        double gap = gapBottom - gapTop;
        double lowest = gapBottom - birdHalf - gap * MARGIN;
        double centred = gapTop + gap * AIM + lift() / 2;
        double clearsTop = gapTop + birdHalf + gap * TOP + lift();
        return Math.min(lowest, Math.max(centred, clearsTop)) - gap * trimPercent / 100.0;
    }

    private static final double AIM = 0.5, TOP = 0.04, MARGIN = 0.08, AHEAD = 0, RISE = 0.6, JUMP = 0.45;

    boolean shouldTap(double line) {
        double y = lastY, v = speed(), t = lastTime;
        double end = lastTime + delay + frame * AHEAD;
        for (int i = 0; i < waiting; i++) {             // apply taps that are still on their way
            double effect = Math.max(t, pending[i] + delay);
            if (effect >= end) return false;
            double step = effect - t;
            y += v * step + 0.5 * gravity * step * step;
            v = -flap;
            t = effect;
        }
        double step = end - t;
        y += v * step + 0.5 * gravity * step * step;
        v += gravity * step;
        return y >= line && v > -flap * RISE;
    }
}
