package moe.frisk.myhooks;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.UserManager;

import java.util.Map;

import moe.frisk.myhooks.fortnite.FortniteOptions;
import moe.frisk.myhooks.refresh.VideoRefreshConfig;

public final class HookPreferences {
    public static final String PREFS_NAME = "hook_prefs";
    private static final String FRAMEWORK_PREFS = "framework_hooks";

    private HookPreferences() {}

    public static boolean isHookEnabled(Context context, AppHook hook) {
        if (VideoRefreshConfig.KEY.equals(hook.getKey())) return VideoRefreshConfig.enabled(context);
        return preferences(context, hook).getBoolean(hook.getKey(), true);
    }

    public static void setHookEnabled(Context context, AppHook hook, boolean enabled) {
        if (VideoRefreshConfig.KEY.equals(hook.getKey())) {
            VideoRefreshConfig.setEnabled(context, enabled);
        } else {
            preferences(context, hook).edit().putBoolean(hook.getKey(), enabled).apply();
        }
        ((ModuleApplication) context.getApplicationContext()).onSwitchChanged(hook, enabled);
    }

    private static SharedPreferences preferences(Context context, AppHook hook) {
        return hook.targetsSystemFramework()
            ? localPreferences(context.createDeviceProtectedStorageContext(), FRAMEWORK_PREFS)
            : appPreferences(context);
    }

    public static SharedPreferences localPreferences(Context context, String name) {
        return context.getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    public static SharedPreferences appPreferences(Context context) {
        return localPreferences(context, PREFS_NAME);
    }

    static boolean sync(Context context, SharedPreferences remote) {
        SharedPreferences.Editor editor = remote.edit();
        Map<String, ?> existing = remote.getAll();
        if (context.getSystemService(UserManager.class).isUserUnlocked()) {
            SharedPreferences app = appPreferences(context);
            copyBooleans(app, existing, editor);
            for (String key : new String[]{FortniteOptions.FPS, FortniteOptions.PERCENT, FortniteOptions.AA}) {
                if (app.contains(key)) {
                    int value = app.getInt(key, 0);
                    if (!Integer.valueOf(value).equals(existing.get(key))) editor.putInt(key, value);
                }
            }
        }
        copyBooleans(localPreferences(context.createDeviceProtectedStorageContext(), FRAMEWORK_PREFS), existing, editor);
        return editor.commit();
    }

    private static void copyBooleans(SharedPreferences local, Map<String, ?> existing, SharedPreferences.Editor editor) {
        for (Map.Entry<String, ?> entry : local.getAll().entrySet()) {
            if (entry.getValue() instanceof Boolean && !entry.getValue().equals(existing.get(entry.getKey()))) {
                editor.putBoolean(entry.getKey(), (Boolean) entry.getValue());
            }
        }
    }
}
