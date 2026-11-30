package com.autoflappy.mobile;

import android.content.Context;
import android.content.SharedPreferences;

final class Settings {
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("flappy", Context.MODE_PRIVATE); }

    static FlappyBrain.Config load(Context ctx) {
        SharedPreferences p = prefs(ctx);
        FlappyBrain.Config c = new FlappyBrain.Config();
        c.flappyX = p.getInt("flappyX", 0);
        c.pipeX = p.getInt("pipeX", 0);
        c.checkPipeX = p.getInt("checkPipeX", 0);
        c.topY = p.getInt("topY", 0);
        c.bottomY = p.getInt("bottomY", 0);
        c.minY = p.getInt("minY", 0);
        c.range = p.getInt("range", 0);
        c.tapX = p.getInt("tapX", 0);
        c.tapY = p.getInt("tapY", 0);
        c.birdColor = p.getInt("birdColor", c.birdColor);
        c.backColor = p.getInt("backColor", c.backColor);
        c.tolerance = p.getInt("tolerance", c.tolerance);
        c.targetPercent = p.getInt("targetPercent", c.targetPercent);
        c.cooldownMs = p.getInt("cooldownMs", c.cooldownMs);
        return c;
    }
}
