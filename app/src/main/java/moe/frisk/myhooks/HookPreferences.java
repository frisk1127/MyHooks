package moe.frisk.myhooks;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.UserManager;

import java.util.Map;

import moe.frisk.myhooks.extlink.ExternalLinkConfig;
import moe.frisk.myhooks.fullscreen.FullscreenConfig;
import moe.frisk.myhooks.unreal.UnrealOptions;
import moe.frisk.myhooks.refresh.VideoRefreshConfig;

public final class HookPreferences {
    public static final String PREFS_NAME = "hook_prefs";
    private static final String FRAMEWORK_PREFS = "framework_hooks";

    private HookPreferences() {}

    public static boolean isHookEnabled(Context context, AppHook hook) {
        if (VideoRefreshConfig.KEY.equals(hook.getKey())) return VideoRefreshConfig.enabled(context);
        if (FullscreenConfig.KEY.equals(hook.getKey())) return FullscreenConfig.enabled(context);
        if (ExternalLinkConfig.KEY.equals(hook.getKey())) return ExternalLinkConfig.enabled(context);
        return preferences(context, hook).getBoolean(hook.getKey(), true);
    }

    public static void setHookEnabled(Context context, AppHook hook, boolean enabled) {
        if (VideoRefreshConfig.KEY.equals(hook.getKey())) {
            VideoRefreshConfig.setEnabled(context, enabled);
        } else if (FullscreenConfig.KEY.equals(hook.getKey())) {
            FullscreenConfig.setEnabled(context, enabled);
        } else if (ExternalLinkConfig.KEY.equals(hook.getKey())) {
            ExternalLinkConfig.setEnabled(context, enabled);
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
            copySettings(app, existing, editor);
        }
        copySettings(localPreferences(context.createDeviceProtectedStorageContext(), FRAMEWORK_PREFS), existing, editor);
        return editor.commit();
    }

    private static void copySettings(SharedPreferences local, Map<String, ?> existing, SharedPreferences.Editor editor) {
        for (Map.Entry<String, ?> entry : local.getAll().entrySet()) {
            if (entry.getValue() instanceof Integer && UnrealOptions.isNumericKey(entry.getKey())
                && !entry.getValue().equals(existing.get(entry.getKey()))) {
                editor.putInt(entry.getKey(), (Integer) entry.getValue());
            } else if (entry.getValue() instanceof Boolean && !entry.getValue().equals(existing.get(entry.getKey()))) {
                editor.putBoolean(entry.getKey(), (Boolean) entry.getValue());
            }
        }
    }
}
