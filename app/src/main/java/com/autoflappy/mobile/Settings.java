package com.autoflappy.mobile;

import android.content.Context;
import android.content.SharedPreferences;

final class Settings {
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("flappy3", Context.MODE_PRIVATE); }

    static FlappyBrain.Config load(Context ctx) {
        SharedPreferences p = prefs(ctx);
        FlappyBrain.Config c = new FlappyBrain.Config();
        c.left = p.getInt("left", 0);
        c.top = p.getInt("top", 0);
        c.right = p.getInt("right", 0);
        c.bottom = p.getInt("bottom", 0);
        c.birdX = p.getInt("birdX", 0);
        c.tapX = p.getInt("tapX", 0);
        c.tapY = p.getInt("tapY", 0);
        String saved = p.getString("birdColors", "");
        if (!saved.isEmpty()) {
            String[] parts = saved.split(",");
            c.birdColors = new int[parts.length];
            for (int i = 0; i < parts.length; i++) c.birdColors[i] = Integer.parseInt(parts[i]);
        }
        c.capColor = p.getInt("capColor", 0);
        c.pipeColor = p.getInt("pipeColor", 0);
        c.tolerance = p.getInt("tolerance", c.tolerance);
        c.targetPercent = p.getInt("targetPercent", c.targetPercent);
        c.cooldownMs = p.getInt("cooldownMs", c.cooldownMs);
        c.lookaheadMs = p.getInt("lookaheadMs", c.lookaheadMs);
        c.tapMs = p.getInt("tapMs", c.tapMs);
        c.trim = p.getInt("trim", c.trim);
        c.smart = p.getBoolean("smart", false);
        return c;
    }
}
