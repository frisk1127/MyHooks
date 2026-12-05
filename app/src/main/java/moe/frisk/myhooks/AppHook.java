package moe.frisk.myhooks;

import java.util.Arrays;

import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;

public interface AppHook {

    String getKey();

    default boolean isSystemHook() {
        return false;
    }

    String getTitle();

    String getDescription();

    String[] getTargetPackages();

    default boolean targetsSystemFramework() {
        return Arrays.asList(getTargetPackages()).contains("system");
    }

    default boolean shouldInstallInHost() {
        return Hooks.isEnabled(getKey());
    }

    default void installIfEnabled(HostPackage lpparam) {
        try {
            if (!shouldInstallInHost()) return;
            onPackageLoaded(lpparam);
        } catch (Throwable error) {
            Hooks.log("[MyHooks/" + getKey() + "] " + android.util.Log.getStackTraceString(error));
        }
    }

    void onPackageLoaded(HostPackage lpparam) throws Throwable;
}
