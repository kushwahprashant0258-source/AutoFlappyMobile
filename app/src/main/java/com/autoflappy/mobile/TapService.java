package com.autoflappy.mobile;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.widget.*;

/** Floating controls, on-screen setup, and the tapping itself. */
public class TapService extends AccessibilityService {
    static volatile TapService instance;

    private static final String[] STEPS = {
            "1/8 Tap the BIRD's dark outline",
            "2/8 Tap the TOP edge of the game area",
            "3/8 Tap the BOTTOM edge of the sky (just above ground)",
            "4/8 Tap the LOWEST height the bird may fall to",
            "5/8 Tap the LEFT edge of the pipe search zone (right of bird)",
            "6/8 Tap the RIGHT edge of the pipe search zone",
            "7/8 Tap just LEFT of the bird (passed-pipe check)",
            "8/8 Tap empty BACKGROUND. The bot will also tap here"
    };

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private LinearLayout panel;
    private FrameLayout picker;
    private Button runButton;
    private boolean running;
    private final int[] xs = new int[8], ys = new int[8];
    private int step, birdColor;

    @Override protected void onServiceConnected() {
        instance = this;
        wm = getSystemService(WindowManager.class);
        if (CaptureService.instance != null) showPanel();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { stopBot(); }

    @Override public boolean onUnbind(Intent i) {
        stopBot();
        hidePanel();
        instance = null;
        return super.onUnbind(i);
    }

    /** Volume Down is the kill switch while the bot is running. */
    @Override protected boolean onKeyEvent(KeyEvent e) {
        if (running && e.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN) {
            stopBot();
            toast("AutoFlappy stopped");
            return true;
        }
        return false;
    }

    void showPanel() {
        main.post(() -> {
            if (panel != null || wm == null) return;
            panel = new LinearLayout(this);
            panel.setBackgroundColor(0xCC222222);
            panel.addView(button("SETUP", v -> startSetup()));
            runButton = button("START", v -> { if (running) stopBot(); else startBot(); });
            panel.addView(runButton);
            panel.addView(button("X", v -> {
                stopBot();
                stopService(new Intent(this, CaptureService.class));
            }));
            WindowManager.LayoutParams lp = params(WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.TOP | Gravity.END;
            wm.addView(panel, lp);
        });
    }

    void hidePanel() {
        main.post(() -> {
            running = false;
            closePicker();
            if (panel != null) wm.removeView(panel);
            panel = null;
        });
    }

    private Button button(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(l);
        return b;
    }

    private WindowManager.LayoutParams params(int w, int h) {
        return new WindowManager.LayoutParams(w, h,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
    }

    private void startBot() {
        FlappyBrain.Config c = Settings.load(this);
        if (CaptureService.instance == null) return;
        if (c.bottomY <= c.topY || c.range <= 0) { toast("Run SETUP first"); return; }
        closePicker();
        running = true;
        runButton.setText("STOP");
        CaptureService.instance.startBot();
    }

    private void stopBot() {
        running = false;
        if (runButton != null) runButton.setText("START");
        if (CaptureService.instance != null) CaptureService.instance.stopBot();
    }

    void onBotStopped(String why) { main.post(() -> { stopBot(); toast(why); }); }

    void tap(int x, int y) {
        main.post(() -> {
            if (!running) return;
            Path p = new Path();
            p.moveTo(x, y);
            dispatchGesture(new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(p, 0, 20)).build(), null, null);
        });
    }

    private void startSetup() {
        stopBot();
        closePicker();
        step = 0;
        picker = new FrameLayout(this);
        TextView hint = new TextView(this);
        hint.setText(STEPS[0]);
        hint.setTextColor(Color.WHITE);
        hint.setBackgroundColor(0xDD000000);
        hint.setPadding(24, 16, 24, 16);
        // Instructions sit at the bottom of the screen, over the ground area.
        picker.addView(hint, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        picker.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_UP) picked((int) e.getRawX(), (int) e.getRawY(), hint);
            return true;
        });
        wm.addView(picker, params(-1, -1));
        // Re-add the panel so it stays above the picker and X remains usable.
        View p = panel;
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) p.getLayoutParams();
        wm.removeView(p);
        wm.addView(p, lp);
    }

    private void picked(int x, int y, TextView hint) {
        if (step >= STEPS.length || CaptureService.instance == null) return;
        xs[step] = x;
        ys[step] = y;
        if (step == 0 || step == 7) {
            int current = step;
            step = STEPS.length; // ignore taps while the colour is being read
            CaptureService.instance.readColor(x, y, current == 0, color -> {
                if (picker == null) return;
                if (color < 0) { toast("No screen image yet, run SETUP again"); closePicker(); return; }
                if (current == 0) { birdColor = color; step = 1; hint.setText(STEPS[1]); }
                else save(color);
            });
        } else {
            step++;
            hint.setText(STEPS[step]);
        }
    }

    private void save(int backColor) {
        closePicker();
        if (ys[2] <= ys[1] || xs[5] <= xs[4]) { toast("Points were in the wrong order, run SETUP again"); return; }
        SharedPreferences.Editor e = Settings.prefs(this).edit();
        e.putInt("flappyX", xs[0]).putInt("birdColor", birdColor)
                .putInt("topY", ys[1]).putInt("bottomY", ys[2]).putInt("minY", ys[3])
                .putInt("pipeX", (xs[4] + xs[5]) / 2).putInt("range", xs[5] - xs[4])
                .putInt("checkPipeX", xs[6])
                .putInt("tapX", xs[7]).putInt("tapY", ys[7]).putInt("backColor", backColor)
                .apply();
        toast("Setup saved. Press START");
    }

    private void closePicker() {
        if (picker != null) wm.removeView(picker);
        picker = null;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
