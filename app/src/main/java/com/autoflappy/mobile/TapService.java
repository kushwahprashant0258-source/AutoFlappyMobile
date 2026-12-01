package com.autoflappy.mobile;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.widget.*;

/** Floating controls, on-screen setup, and the tapping itself. */
public class TapService extends AccessibilityService {
    static volatile TapService instance;

    private static final String[] STEPS = {
            "1/6 Tap the exact middle of the BIRD\n(Volume Down cancels)",
            "2/6 Tap the middle of a PIPE body (not its brightest stripe)",
            "3/6 Tap the middle of a pipe END CAP, not its bright stripe (no cap? tap the body)",
            "4/6 Tap the TOP-LEFT corner of the game",
            "5/6 Tap the BOTTOM-RIGHT of the sky, just above the ground",
            "6/6 Tap where the bot should tap to flap"
    };

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private LinearLayout panel;
    private FrameLayout picker;
    private Button runButton;
    private boolean running;
    private final int[] xs = new int[6], ys = new int[6];
    private int step;
    private Bitmap shot;
    private final Runnable shotTimer = this::takeShot;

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
        if (picker != null && e.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN) {
            closePicker();
            showButtons();
            return true;
        }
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
            lp.gravity = Gravity.BOTTOM | Gravity.END;   // over the ground, clear of the pipes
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
        if (c.bottom <= c.top || c.right <= c.left) { toast("Run SETUP first"); return; }
        DisplayMetrics screen = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(screen);
        if (c.right > screen.widthPixels || c.bottom > screen.heightPixels) {
            toast("Screen is rotated differently. Open the game, then run SETUP");
            return;
        }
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

    /** Stops the bot and any setup, because screen positions change on rotation. */
    void onRotated() {
        main.post(() -> {
            stopBot();
            closePicker();
            showButtons();
        });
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

    /** Waits 3 seconds, freezes the screen, then lets the user pick points on the picture. */
    private void startSetup() {
        stopBot();
        closePicker();
        if (panel == null || CaptureService.instance == null) return;
        panel.setVisibility(View.GONE);
        toast("Screenshot in about 3 seconds. Get the bird AND a pipe on screen");
        main.postDelayed(shotTimer, 3500);
    }

    private void takeShot() {
        CaptureService s = CaptureService.instance;
        if (s == null || panel == null) return;
        s.snapshot(bitmap -> {
            if (panel == null) return;
            if (bitmap == null) { toast("No screen image yet, press SETUP again"); showButtons(); return; }
            shot = bitmap;
            openPicker();
        });
    }

    private void openPicker() {
        step = 0;
        picker = new FrameLayout(this);
        View image = new View(this) {
            private final int[] at = new int[2];
            @Override protected void onDraw(Canvas canvas) {
                if (shot == null) return;
                getLocationOnScreen(at);   // keeps the picture lined up with screen positions
                canvas.drawBitmap(shot, -at[0], -at[1], null);
            }
        };
        picker.addView(image, new FrameLayout.LayoutParams(-1, -1));
        TextView hint = new TextView(this);
        hint.setText(STEPS[0]);
        hint.setTextColor(Color.WHITE);
        hint.setBackgroundColor(0xDD000000);
        hint.setPadding(24, 16, 24, 16);
        picker.addView(hint, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        image.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_UP) picked((int) e.getRawX(), (int) e.getRawY(), hint);
            return true;
        });
        wm.addView(picker, params(-1, -1));
    }

    private void picked(int x, int y, TextView hint) {
        if (shot == null || step >= STEPS.length) return;
        if (x < 0 || y < 0 || x >= shot.getWidth() || y >= shot.getHeight()) return;
        xs[step] = x;
        ys[step] = y;
        step++;
        if (step < STEPS.length) {
            hint.setText(STEPS[step]);
            // Move the instructions away from the bottom corner while it is being picked.
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) hint.getLayoutParams();
            lp.gravity = (step == 4 ? Gravity.TOP : Gravity.BOTTOM) | Gravity.CENTER_HORIZONTAL;
            hint.setLayoutParams(lp);
        } else {
            save();
        }
    }

    private void save() {
        Bitmap picture = shot;
        closePicker();
        showButtons();
        if (xs[4] <= xs[3] || ys[4] <= ys[3] || xs[0] <= xs[3] || xs[0] >= xs[4]) {
            toast("Corners are wrong, run SETUP again");
            return;
        }
        FlappyBrain.Pixels pixels = new FlappyBrain.Pixels() {
            public int rgb(int x, int y) { return picture.getPixel(x, y) & 0xFFFFFF; }
            public int width() { return picture.getWidth(); }
            public int height() { return picture.getHeight(); }
        };
        int[] bird = FlappyBrain.learnBird(pixels, xs[0], ys[0], xs[3], ys[3], xs[4], ys[4]);
        if (bird.length == 0) {
            toast("Could not tell the bird from the background. Run SETUP again");
            return;
        }
        StringBuilder list = new StringBuilder();
        for (int color : bird) list.append(list.length() == 0 ? "" : ",").append(color);
        Settings.prefs(this).edit()
                .putInt("birdX", xs[0]).putString("birdColors", list.toString())
                .putInt("pipeColor", pixels.rgb(xs[1], ys[1])).putInt("capColor", pixels.rgb(xs[2], ys[2]))
                .putInt("left", xs[3]).putInt("top", ys[3]).putInt("right", xs[4]).putInt("bottom", ys[4])
                .putInt("tapX", xs[5]).putInt("tapY", ys[5])
                .apply();
        toast("Setup saved. Start the game, then press START");
    }

    private void showButtons() { if (panel != null) panel.setVisibility(View.VISIBLE); }

    private void closePicker() {
        main.removeCallbacks(shotTimer);
        if (picker != null) wm.removeView(picker);
        picker = null;
        shot = null;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
