package moe.frisk.myhooks;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;

import java.io.File;
import java.util.Map;

import moe.frisk.myhooks.refresh.VideoRefreshConfig;

import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedHelpers;

public final class HookPreferences {

    public static final String MODULE_PACKAGE = "moe.frisk.myhooks";
    public static final String PREFS_NAME = "hook_prefs";
    private static final String FRAMEWORK_PREFS = "framework_hooks";

    private static SharedPreferences appPrefs;
    private static boolean legacyAppPrefs;

    private HookPreferences() {
    }

    public static boolean isHookEnabled(Context context, AppHook hook) {
        if (VideoRefreshConfig.KEY.equals(hook.getKey())) return VideoRefreshConfig.enabled(context);
        return preferences(context, hook).getBoolean(hook.getKey(), true);
    }

    public static void setHookEnabled(Context context, AppHook hook, boolean enabled) {
        if (VideoRefreshConfig.KEY.equals(hook.getKey())) {
            VideoRefreshConfig.setEnabled(context, enabled);
            return;
        }
        SharedPreferences.Editor editor = preferences(context, hook).edit().putBoolean(hook.getKey(), enabled);
        if (hook.targetsSystemFramework()) {
            if (editor.commit()) {
                File data = context.createDeviceProtectedStorageContext().getDataDir();
                File dir = new File(data, "shared_prefs");
                data.setExecutable(true, false);
                dir.setExecutable(true, false);
                new File(dir, FRAMEWORK_PREFS + ".xml").setReadable(true, false);
            }
            return;
        }
        if (legacyAppPrefs) {
            if (editor.commit()) ensurePrefsReadable(context);
        } else {
            editor.apply();
        }
    }

    private static SharedPreferences preferences(Context context, AppHook hook) {
        if (hook.targetsSystemFramework()) {
            // system_server reads its switches before the first user unlock.
            return localPreferences(context.createDeviceProtectedStorageContext(), FRAMEWORK_PREFS);
        }
        return appPreferences(context);
    }

    // LSPosed redirects named preferences. The direct-boot readers still use the original file.
    public static SharedPreferences localPreferences(Context context, String name) {
        File file = new File(new File(context.getDataDir(), "shared_prefs"), name + ".xml");
        try {
            return (SharedPreferences) XposedHelpers.callMethod(context, "getSharedPreferences",
                file, Context.MODE_PRIVATE);
        } catch (NoClassDefFoundError | NoSuchMethodError unavailable) {
            return context.getSharedPreferences(name, Context.MODE_PRIVATE);
        }
    }

    @SuppressWarnings("deprecation")
    public static synchronized SharedPreferences appPreferences(Context context) {
        if (appPrefs != null) return appPrefs;
        try {
            appPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_WORLD_READABLE);
        } catch (SecurityException unavailable) {
            legacyAppPrefs = true;
            appPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            return appPrefs;
        }
        SharedPreferences old = localPreferences(context, PREFS_NAME);
        SharedPreferences.Editor migration = appPrefs.edit();
        for (Map.Entry<String, ?> entry : old.getAll().entrySet()) {
            if (entry.getValue() instanceof Boolean && !appPrefs.contains(entry.getKey())) {
                migration.putBoolean(entry.getKey(), (boolean) entry.getValue());
            }
        }
        migration.apply();
        return appPrefs;
    }

    public static boolean isHookEnabledInHost(AppHook hook) {
        XSharedPreferences prefs = hook.targetsSystemFramework()
            ? new XSharedPreferences(new File(Environment.getDataDirectory(),
                "user_de/0/" + MODULE_PACKAGE + "/shared_prefs/" + FRAMEWORK_PREFS + ".xml"))
            : new XSharedPreferences(MODULE_PACKAGE, PREFS_NAME);
        prefs.reload();
        return prefs.getBoolean(hook.getKey(), true);
    }

    public static void ensurePrefsReadable(Context context) {
        appPreferences(context);
        if (!legacyAppPrefs) return;
        try {
            File prefsDir = new File(context.getApplicationInfo().dataDir, "shared_prefs");
            File prefsFile = new File(prefsDir, PREFS_NAME + ".xml");
            if (prefsDir.exists()) {
                prefsDir.setReadable(true, false);
                prefsDir.setExecutable(true, false);
            }
            if (prefsFile.exists()) {
                prefsFile.setReadable(true, false);
            }
        } catch (Throwable ignored) {
        }
    }
}
