package com.autoflappy.mobile;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.content.SharedPreferences;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.widget.*;

public class MainActivity extends Activity {
    private static final String GUIDE =
            "HOW TO USE\n\n"
            + "1. Press 'Enable tapping' and turn AutoFlappy on in Accessibility.\n"
            + "   If it is greyed out: phone Settings > Apps > AutoFlappy > menu (3 dots) > Allow restricted settings.\n"
            + "2. Press 'Start screen reading' and choose the ENTIRE screen.\n"
            + "3. Open any Flappy-style game. Rotating is fine, but run SETUP in the game.\n"
            + "4. Press SETUP while playing. After 3 seconds the screen freezes. Have the bird and a pipe visible.\n"
            + "5. Tap the 6 points on the frozen picture.\n"
            + "6. Press TAP to check the bird flaps, start a game, then press START.\n"
            + "Run SETUP again for each different game.\n\n"
            + "STOP: Volume Down or the STOP button.\n"
            + "BUTTONS MISSING: press Volume Up, or use the AutoFlappy notification.\n"
            + "APP KEEPS CLOSING: press 'Stop the phone closing the app', allow background activity and auto-launch, "
            + "and lock AutoFlappy in recent apps. Then send the report.\n\n"
            + "Based on AutoFlappy by itsmarsss. GPL-3.0 licence, no warranty.";

    private LinearLayout root;
    private EditText tolerance, target, cooldown, lookahead, tapLength;
    private CheckBox weakPhone, smart;
    private EditText aim;
    private TextView status;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 40, 40, 80);
        root.setFitsSystemWindows(true);
        status = text("");
        text(GUIDE);
        button("1. Enable tapping", () ->
                startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        button("2. Start screen reading", this::askCapture);
        button("Stop the phone closing the app", () ->
                open(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)));
        button("App settings (battery, auto-launch)", () -> open(new Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", getPackageName(), null))));
        button("Copy problem report", () -> {
            getSystemService(ClipboardManager.class)
                    .setPrimaryClip(ClipData.newPlainText("AutoFlappy report", Report.text(this)));
            Toast.makeText(this, "Report copied. Paste it in the chat", Toast.LENGTH_LONG).show();
        });
        FlappyBrain.Config c = Settings.load(this);
        tolerance = field("Colour tolerance % (0-100)", c.tolerance);
        target = field("Target height in gap, % from bottom (0-100)", c.targetPercent);
        cooldown = field("Minimum time between taps, ms", c.cooldownMs);
        lookahead = field("Reaction prediction, ms (0-300)", c.lookaheadMs);
        tapLength = field("Tap length, ms (10-100). Raise if the game ignores taps", c.tapMs);
        weakPhone = new CheckBox(this);
        weakPhone.setText("Weak phone mode (uses less memory). To apply: press X, then start screen reading again");
        weakPhone.setChecked(Settings.prefs(this).getBoolean("lowMemory", true));
        root.addView(weakPhone);
        smart = new CheckBox(this);
        smart.setText("Smart bot (new, offline): learns the game by itself. Uses your colour tolerance, "
                + "tap length and prediction (as its first delay guess)");
        smart.setChecked(c.smart);
        root.addView(smart);
        aim = field("Smart bot aim (30-70). 50 is normal, higher flies higher", 50 + c.trim);
        button("Save settings", this::save);
        ScrollView s = new ScrollView(this);
        s.addView(root);
        setContentView(s);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 2);
        if (b == null) handle(getIntent());
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handle(i);
    }

    /** Used by the RESTART button and the "stopped" notification. */
    private void handle(Intent i) {
        if (i.getBooleanExtra("capture", false)) {
            i.removeExtra("capture");
            askCapture();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        status.setText("Tapping: " + (TapService.instance != null ? "ON" : "OFF (do step 1)")
                + "\nScreen reading: " + (CaptureService.instance != null ? "ON" : "OFF (do step 2)") + "\n");
    }

    private void open(Intent i) {
        try { startActivity(i); } catch (Exception e) {
            Toast.makeText(this, "Open this from the phone's Settings app", Toast.LENGTH_LONG).show();
        }
    }

    private TextView text(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(16);
        root.addView(t);
        return t;
    }

    private void button(String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(v -> action.run());
        root.addView(b);
    }

    private EditText field(String label, int value) {
        text(label);
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setText(String.valueOf(value));
        root.addView(e);
        return e;
    }

    private static int number(EditText e, int min, int max) {
        int v;
        try { v = Integer.parseInt(e.getText().toString()); } catch (NumberFormatException x) { v = min; }
        v = Math.max(min, Math.min(max, v));
        e.setText(String.valueOf(v));
        return v;
    }

    private void save() {
        SharedPreferences.Editor e = Settings.prefs(this).edit();
        e.putInt("tolerance", number(tolerance, 0, 100))
                .putInt("targetPercent", number(target, 0, 100))
                .putInt("cooldownMs", number(cooldown, 50, 2000))
                .putInt("lookaheadMs", number(lookahead, 0, 300))
                .putInt("tapMs", number(tapLength, 10, 100))
                .putBoolean("lowMemory", weakPhone.isChecked())
                .putBoolean("smart", smart.isChecked()).putInt("trim", number(aim, 30, 70) - 50).apply();
        Toast.makeText(this, "Saved. Press STOP then START to apply", Toast.LENGTH_SHORT).show();
    }

    private void askCapture() {
        if (TapService.instance == null) {
            Toast.makeText(this, "Do step 1 first", Toast.LENGTH_SHORT).show();
            return;
        }
        MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
        Intent i = Build.VERSION.SDK_INT >= 34
                ? m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                : m.createScreenCaptureIntent();
        startActivityForResult(i, 1);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request != 1 || result != RESULT_OK || data == null) return;
        startForegroundService(new Intent(this, CaptureService.class).putExtra("code", result).putExtra("data", data));
    }
}
