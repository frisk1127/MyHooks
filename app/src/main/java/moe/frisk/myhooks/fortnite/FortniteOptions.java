package moe.frisk.myhooks.fortnite;

import android.content.SharedPreferences;

public final class FortniteOptions {
    public static final String FPS = "fortnite_target_fps";
    public static final String PERCENT = "fortnite_render_percent";
    public static final String AA = "fortnite_antialiasing";
    static final String FPS_LOCK = "fortnite_lock_fps";
    static final String SCALE_LOCK = "fortnite_lock_scale";
    static final String CLOTH = "fortnite_cloth";
    static final String TEXTURES = "fortnite_textures";
    static final String EPIC = "fortnite_epic";

    final int fps, percent, aa;
    final boolean lockFps, lockScale, cloth, textures, epic;

    FortniteOptions(SharedPreferences prefs) {
        fps = read(prefs, FPS, 120, 1, 360);
        percent = read(prefs, PERCENT, 100, 1, 100);
        aa = read(prefs, AA, 1, 0, 2);
        lockFps = prefs.getBoolean(FPS_LOCK, true);
        lockScale = prefs.getBoolean(SCALE_LOCK, true);
        cloth = prefs.getBoolean(CLOTH, false);
        textures = prefs.getBoolean(TEXTURES, false);
        epic = prefs.getBoolean(EPIC, false);
    }

    boolean sameQuality(FortniteOptions other) {
        return aa == other.aa && cloth == other.cloth && textures == other.textures && epic == other.epic;
    }

    private static int read(SharedPreferences prefs, String key, int def, int min, int max) {
        int value = prefs.getInt(key, def);
        return value >= min && value <= max ? value : def;
    }
}
