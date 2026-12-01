package com.autoflappy.mobile;

import android.app.Activity;
import android.content.Intent;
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
            + "6. Start a new game and press START.\n"
            + "Run SETUP again for each different game.\n\n"
            + "Works best when the bird and pipes have clearly different, steady colours.\n\n"
            + "STOP: press Volume Down or the STOP button. X closes screen reading.\n\n"
            + "Based on AutoFlappy by itsmarsss. GPL-3.0 licence, no warranty.";

    private LinearLayout root;
    private EditText tolerance, target, cooldown, lookahead;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 40, 40, 80);
        root.setFitsSystemWindows(true);
        text(GUIDE);
        button("1. Enable tapping", () ->
                startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        button("2. Start screen reading", this::askCapture);
        FlappyBrain.Config c = Settings.load(this);
        tolerance = field("Colour tolerance % (0-100)", c.tolerance);
        target = field("Target height in gap, % from bottom (0-100)", c.targetPercent);
        cooldown = field("Minimum time between taps, ms", c.cooldownMs);
        lookahead = field("Reaction prediction, ms (0-300)", c.lookaheadMs);
        button("Save settings", this::save);
        ScrollView s = new ScrollView(this);
        s.addView(root);
        setContentView(s);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 2);
    }

    private void text(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(16);
        root.addView(t);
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
                .putInt("lookaheadMs", number(lookahead, 0, 300)).apply();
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
