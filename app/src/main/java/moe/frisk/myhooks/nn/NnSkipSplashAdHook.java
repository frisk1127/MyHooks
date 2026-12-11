package moe.frisk.myhooks.nn;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;

import java.lang.reflect.Method;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.hook.Reflect;

public final class NnSkipSplashAdHook implements AppHook {
    private static final String KEY = "nn_skip_splash_ad";

    @Override public String getKey() { return KEY; }
    @Override public String getTitle() { return "去除开屏广告"; }
    @Override public String getDescription() {
        return "跳过启动页第三方及官方开屏广告，直接进入主界面。适配 3.0.1。";
    }
    @Override public String[] getTargetPackages() { return new String[]{NnHook.PACKAGE}; }

    @Override public void onPackageLoaded(HostPackage pkg) {
        NnHook.whenUnpacked(pkg, this::install);
    }

    private void install(Application app) {
        try {
            ClassLoader loader = app.getClassLoader();
            Class<?> welcomeClass = Reflect.findClass("com.nn.accelerator.box.activity.WelcomeActivity", loader);
            Class<?> continuationClass = Reflect.findClass("kotlin.coroutines.d", loader);
            Object unit = Reflect.findField(Reflect.findClass("kotlin.h0", loader), "a").get(null);
            Method toMain = Reflect.findMethodExact(welcomeClass, "L");
            Method loadAd = Reflect.findMethodExact(welcomeClass, "H", continuationClass);
            Hooks.hookMethod(loadAd, new HookCallback() {
                @Override protected void before(Call call) {
                    if (!NnHook.isFeatureEnabled(KEY)) return;
                    Activity activity = (Activity) call.thisObject;
                    Runnable jump = () -> {
                        try {
                            toMain.invoke(activity);
                        } catch (Throwable failure) {
                            NnHook.log("Splash skip jump failed: " + failure);
                        }
                    };
                    if (Looper.myLooper() == Looper.getMainLooper()) jump.run();
                    else activity.runOnUiThread(jump);
                    call.setResult(unit);
                    NnHook.log("Skipped splash ad");
                }
            });
            NnHook.log("Splash ad skip installed for 3.0.1 (701)");
        } catch (Throwable failure) {
            NnHook.log("Splash ad skip install failed: " + failure);
        }
    }
}
