package moe.frisk.myhooks.screenshot;

import android.content.Context;
import android.graphics.Insets;
import android.os.Build;
import android.view.Display;
import android.view.WindowInsets;
import android.view.WindowManager;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.concurrent.atomic.AtomicBoolean;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;
import org.luckypray.dexkit.result.MethodDataList;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.dexkit.DexKitHost;
import moe.frisk.myhooks.dexkit.DexKitMethodLocator;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;

public final class LongScreenshotHook implements AppHook {
    private static final String PACKAGE = "com.miui.screenshot";
    private static final String TAG = "[MyHooks/long_screenshot_footer] ";

    @Override public String getKey() { return "long_screenshot_footer"; }
    @Override public boolean isSystemHook() { return true; }
    @Override public String getTitle() { return "长截图底部重复修复"; }
    @Override public String getDescription() {
        return "修复隐藏手势线后，系统长截图底部重复出现一截内容的问题。保留应用自身的固定底栏。";
    }
    @Override public String[] getTargetPackages() { return new String[]{PACKAGE}; }

    @Override
    public void onPackageLoaded(HostPackage host) throws Exception {
        if (!PACKAGE.equals(host.packageName) || !PACKAGE.equals(host.processName)
                || Build.VERSION.SDK_INT < 30) return;

        Method height = DexKitHost.requireMethod(host.classLoader, getKey(), new DexKitMethodLocator() {
            @Override public String getCacheKey() { return "screen_util_navigation_height"; }
            @Override public MethodData find(DexKitBridge bridge) throws Exception {
                return findNavigationHeight(bridge);
            }
        });
        Hooks.hookMethod(height, new HeightCorrection());
        Hooks.log(TAG + "Installed: " + height);
    }

    static MethodData findNavigationHeight(DexKitBridge bridge) throws NoSuchMethodException {
        MethodDataList matches = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
            .declaredClass(ClassMatcher.create().usingStrings("ScreenUtil", "getScreenWH: "))
            .modifiers(Modifier.STATIC)
            .returnType("int").paramTypes("android.content.Context")
            .usingStrings("navigation_bar_height", "dimen", "android")));
        if (matches.size() != 1) {
            throw new NoSuchMethodException("Expected one screenshot navigation-height method, found "
                + matches.size());
        }
        return matches.get(0);
    }

    static final class HeightCorrection extends HookCallback {
        private final AtomicBoolean corrected = new AtomicBoolean();
        private final AtomicBoolean failed = new AtomicBoolean();

        @Override
        protected void after(Call call) {
            if (call.hasThrowable() || !(call.getResult() instanceof Integer)) return;
            int original = (Integer) call.getResult();
            if (original <= 0 || !(call.args[0] instanceof Context)) return;
            try {
                Context context = (Context) call.args[0];
                WindowManager manager = context.getSystemService(WindowManager.class);
                if (manager == null || manager.getDefaultDisplay().getDisplayId() != Display.DEFAULT_DISPLAY) return;

                // Stable insets avoid mistaking temporary immersive mode for a removed gesture bar.
                Insets insets = manager.getMaximumWindowMetrics().getWindowInsets()
                    .getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars());
                if (!Insets.NONE.equals(insets)) return;
                call.setResult(0);
                if (corrected.compareAndSet(false, true)) {
                    Hooks.log(TAG + "Navigation height " + original + " -> 0; no reserved navigation inset");
                }
            } catch (RuntimeException error) {
                if (failed.compareAndSet(false, true)) {
                    Hooks.log(TAG + "Keeping original navigation height: " + error);
                }
            }
        }
    }
}
