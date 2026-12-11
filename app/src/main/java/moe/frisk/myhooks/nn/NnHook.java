package moe.frisk.myhooks.nn;

import android.app.Application;
import android.app.Instrumentation;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.HookGroup;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;

public final class NnHook implements HookGroup {
    static final String PACKAGE = "com.nn.accelerator.box";
    static final String KEY = "nn_enabled";
    static final long VERSION_CODE = 701L;

    private final List<AppHook> features = Collections.unmodifiableList(Arrays.asList(
        new NnAutoPauseHook(), new NnSkipSplashAdHook()
    ));

    @Override public String getKey() { return KEY; }
    @Override public String getTitle() { return "雷神加速器"; }
    @Override public String getDescription() { return "自动暂停计时，并去除启动开屏广告。"; }
    @Override public String[] getTargetPackages() { return new String[]{PACKAGE}; }
    @Override public List<AppHook> features() { return features; }

    static boolean isFeatureEnabled(String featureKey) {
        return Hooks.isEnabled(KEY) && Hooks.isEnabled(featureKey);
    }

    static void whenUnpacked(HostPackage pkg, Consumer<Application> onReady) {
        if (!PACKAGE.equals(pkg.processName)) return;
        // The shell loads the real DEX during Application.attachBaseContext.
        Hooks.findAndHookMethod(Instrumentation.class, "callApplicationOnCreate", Application.class,
            new HookCallback() {
                private boolean invoked;

                @Override protected void before(Call call) {
                    if (invoked) return;
                    Application app = (Application) call.args[0];
                    if (!PACKAGE.equals(app.getPackageName())) return;
                    invoked = true;
                    try {
                        if (app.getPackageManager().getPackageInfo(PACKAGE, 0).getLongVersionCode() != VERSION_CODE) {
                            log("Unsupported host version; hooks skipped");
                            return;
                        }
                        onReady.accept(app);
                    } catch (Throwable failure) {
                        log("Version check failed: " + failure);
                    }
                }
            });
    }

    static void log(String message) { Hooks.log("[MyHooks/NN] " + message); }
}
