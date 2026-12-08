package moe.frisk.myhooks.nn;

import moe.frisk.myhooks.hook.Hooks;

public final class NnShellCompat {
    private NnShellCompat() {}

    public static void install() {
        try {
            System.loadLibrary("nncompat");
        } catch (Throwable failure) {
            Hooks.log("[MyHooks/NN] Cannot load arm64 shell compatibility: " + failure);
        }
    }
}
