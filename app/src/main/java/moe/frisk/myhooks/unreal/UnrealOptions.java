package moe.frisk.myhooks.unreal;

import android.content.SharedPreferences;

public final class UnrealOptions {
    static final String FPS = "target_fps";
    static final String PERCENT = "render_percent";
    static final String AA = "antialiasing";
    static final String FPS_LOCK = "lock_fps";
    static final String SCALE_LOCK = "lock_scale";
    static final String CLOTH = "cloth";
    static final String TEXTURES = "textures";
    static final String EPIC = "epic";

    final int fps, percent, aa;
    final boolean lockFps, lockScale, cloth, textures, epic;

    UnrealOptions(SharedPreferences prefs, UnrealGame game) {
        fps = read(prefs, game.key(FPS), game == UnrealGame.FORTNITE ? 120 : 60, 1, 360);
        percent = read(prefs, game.key(PERCENT), 100, 1, 100);
        aa = read(prefs, game.key(AA), game == UnrealGame.FORTNITE ? 1 : 0, 0, 2);
        lockFps = prefs.getBoolean(game.key(FPS_LOCK), true);
        lockScale = prefs.getBoolean(game.key(SCALE_LOCK), true);
        cloth = prefs.getBoolean(game.key(CLOTH), false);
        textures = prefs.getBoolean(game.key(TEXTURES), false);
        epic = prefs.getBoolean(game.key(EPIC), false);
    }

    public static boolean isNumericKey(String key) {
        for (UnrealGame game : UnrealGame.values()) {
            if (key.equals(game.key(FPS)) || key.equals(game.key(PERCENT)) || key.equals(game.key(AA))) return true;
        }
        return false;
    }

    boolean sameQuality(UnrealOptions other) {
        return aa == other.aa && cloth == other.cloth && textures == other.textures && epic == other.epic;
    }

    private static int read(SharedPreferences prefs, String key, int def, int min, int max) {
        int value = prefs.getInt(key, def);
        return value >= min && value <= max ? value : def;
    }
}
