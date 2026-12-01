package com.autoflappy.mobile;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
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
    private int step, refused, tapMs = 30;
    private Bitmap shot;
    private final Runnable shotTimer = this::takeShot;

    /** Stops taps when the screen turns off, so nothing is pressed unattended. */
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { if (running) stopBot(); }
    };
    private String homePackage = "";

    @Override protected void onServiceConnected() {
        instance = this;
        wm = getSystemService(WindowManager.class);
        registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        ResolveInfo home = getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        if (home != null) homePackage = home.activityInfo.packageName;
        Report.add(this, "Accessibility connected");
        if (CaptureService.instance != null) showPanel();
    }

    /** Safety stop when you leave the game for the home screen. */
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (running && homePackage.contentEquals(String.valueOf(e.getPackageName()))) {
            stopBot();
            toast("Stopped: you left the game");
        }
    }

    @Override public void onInterrupt() { stopBot(); }

    @Override public boolean onUnbind(Intent i) {
        Report.add(this, "Accessibility turned off by the phone or by you");
        stopBot();
        removePanel();
        unregisterReceiver(screenOff);
        instance = null;
        return super.onUnbind(i);
    }

    /** Volume Down stops. Volume Up brings back lost buttons (and still changes the volume). */
    @Override protected boolean onKeyEvent(KeyEvent e) {
        boolean press = e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0;
        if (e.getKeyCode() == KeyEvent.KEYCODE_VOLUME_UP) {
            if (press && !running && picker == null && CaptureService.instance != null) resetPanel();
            return false;
        }
        if (e.getKeyCode() != KeyEvent.KEYCODE_VOLUME_DOWN) return false;
        if (picker != null) {
            if (press) { closePicker(); showButtons(); }
            return true;
        }
        if (running) {
            stopBot();
            toast("AutoFlappy stopped");
            return true;
        }
        return false;
    }

    void showPanel() { main.post(this::addPanel); }

    /** Removes and adds the buttons again, in case the phone hid them. */
    void resetPanel() { main.post(() -> { stopBot(); removePanel(); addPanel(); }); }

    private void addPanel() {
        if (instance != this || wm == null) return;
        if (panel != null) {
            panel.setVisibility(View.VISIBLE);
            updateButtons();
            return;
        }
        try {
            LinearLayout bar = new LinearLayout(this);
            bar.setBackgroundColor(0xCC222222);
            bar.addView(button("SETUP", v -> startSetup()));
            runButton = button("START", v -> toggleBot());
            bar.addView(runButton);
            bar.addView(button("TAP", v -> testTap()));
            bar.addView(button("X", v -> {
                stopBot();
                if (CaptureService.instance != null) CaptureService.instance.quit(); else removePanel();
            }));
            WindowManager.LayoutParams lp = params(WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.BOTTOM | Gravity.END;   // over the ground, clear of the pipes
            wm.addView(bar, lp);
            panel = bar;
            updateButtons();
            Report.add(this, "Floating buttons shown");
        } catch (Exception e) {
            Report.add(this, "Floating buttons failed: " + e);
            toast("Buttons could not be shown. Use the notification controls");
        }
    }

    private void removePanel() {
        running = false;
        closePicker();
        if (panel != null) {
            try { wm.removeView(panel); } catch (Exception e) { Report.add(this, "Remove failed: " + e); }
        }
        panel = null;
    }

    /** If reading stops unexpectedly the buttons stay, offering a restart. */
    void onCaptureLost(boolean userQuit) {
        main.post(() -> {
            running = false;
            closePicker();
            if (userQuit) removePanel(); else { showButtons(); updateButtons(); }
        });
    }

    private void updateButtons() {
        if (runButton == null) return;
        runButton.setText(CaptureService.instance == null ? "RESTART" : running ? "STOP" : "START");
    }

    void toggleBot() {
        if (CaptureService.instance == null) startActivity(CaptureService.restartIntent(this));
        else if (running) stopBot();
        else startBot();
    }

    private void testTap() {
        FlappyBrain.Config c = Settings.load(this);
        if (c.tapX <= 0 && c.tapY <= 0) { toast("Run SETUP first"); return; }
        if (running) return;
        gesture(c.tapX, c.tapY, c.tapMs);
        toast("Test tap sent. The bird should flap");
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
        if (c.bottom <= c.top || c.right <= c.left || c.birdColors.length == 0) { toast("Run SETUP first"); return; }
        DisplayMetrics screen = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(screen);
        if (c.right > screen.widthPixels || c.bottom > screen.heightPixels
                || screen.widthPixels != Settings.prefs(this).getInt("screenWidth", 0)) {
            toast("Screen is rotated differently. Open the game, then run SETUP");
            return;
        }
        if (onButtons(c.tapX, c.tapY)) { toast("The flap spot is under the buttons. Run SETUP again"); return; }
        closePicker();
        showButtons();
        running = true;
        tapMs = c.tapMs;
        refused = 0;
        updateButtons();
        Report.add(this, "Bot started");
        CaptureService.instance.startBot();
    }

    private boolean onButtons(int x, int y) {
        if (panel == null) return false;
        int[] at = new int[2];
        panel.getLocationOnScreen(at);
        return x >= at[0] && x < at[0] + panel.getWidth() && y >= at[1] && y < at[1] + panel.getHeight();
    }

    private void stopBot() {
        running = false;
        updateButtons();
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
        main.post(() -> { if (running) gesture(x, y, tapMs); });
    }

    private void gesture(int x, int y, int ms) {
        Path p = new Path();
        p.moveTo(Math.max(0, x), Math.max(0, y));
        boolean sent = dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, ms)).build(), null, null);
        if (!sent && ++refused == 5) {
            stopBot();
            Report.add(this, "Taps refused by the phone");
            toast("The phone refused the taps. Turn Accessibility off and on");
        }
    }

    /** Waits 3 seconds, freezes the screen, then lets the user pick points on the picture. */
    void startSetup() {
        if (CaptureService.instance == null) { toast("Press RESTART first"); return; }
        stopBot();
        closePicker();
        addPanel();
        if (panel == null) return;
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
            if (blank(bitmap)) {
                toast("The screenshot is black. This game or phone is blocking screen reading");
                Report.add(this, "Black screenshot");
                showButtons();
                return;
            }
            shot = bitmap;
            openPicker();
        });
    }

    private static boolean blank(Bitmap b) {
        for (int y = 0; y < b.getHeight(); y += 20) {
            for (int x = 0; x < b.getWidth(); x += 20) {
                if ((b.getPixel(x, y) & 0xF0F0F0) != 0) return false;
            }
        }
        return true;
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
                .putInt("screenWidth", picture.getWidth())
                .apply();
        toast("Setup saved. Press TAP to test, then START");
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
