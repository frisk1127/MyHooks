package moe.frisk.myhooks.rdp;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowMetrics;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.Reflect;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.AppHook;

public final class RdpDisplayCutoutHook implements AppHook {
    @Override public String getKey() { return "rdp_landscape_cutout"; }
    @Override public String getTitle() { return "横屏使用刘海区域"; }
    @Override public String getDescription() {
        return "横屏全屏连接时，让远程桌面延伸到摄像头孔两侧。更改后需重启远程桌面应用。";
    }
    @Override public String[] getTargetPackages() {
        return new String[]{RdpHook.TARGET_PACKAGE};
    }

    @Override public void onPackageLoaded(HostPackage pkg) throws Throwable {
        if (Build.VERSION.SDK_INT < 30) return;
        ClassLoader loader = pkg.classLoader;
        Class<?> session = loader.loadClass("com.microsoft.a3rdc.ui.activities.SessionActivity");
        Class<?> dimensions = loader.loadClass("com.microsoft.a3rdc.desktop.ScreenDimensions");
        Field screenSize = Reflect.findField(dimensions, "b");
        Method calculate = dimensions.getDeclaredMethod("a", Activity.class);
        Method bindInsets = loader.loadClass("com.microsoft.a3rdc.ui.activities.BasePresenterActivity")
            .getDeclaredMethod("V0", View.class);

        Hooks.hookMethod(calculate, new HookCallback() {
            @Override protected void after(Call param) throws Throwable {
                Activity activity = (Activity) param.args[0];
                if (!session.isInstance(activity) || activity.isInMultiWindowMode()) return;
                // The session can calculate its size before Android rotates the activity.
                int orientation = activity.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
                    .getInt("display_orientation", 0);
                if (orientation != 2 && (orientation != 0 || !isFullscreenLandscape(activity))) return;
                WindowMetrics metrics = activity.getWindowManager().getCurrentWindowMetrics();
                DisplayCutout cutout = metrics.getWindowInsets().getDisplayCutout();
                if (cutout == null) return;
                Rect bounds = metrics.getBounds();
                boolean landscape = bounds.width() > bounds.height();
                int full = Math.max(bounds.width(), bounds.height());
                int excluded = landscape ? cutout.getSafeInsetLeft() + cutout.getSafeInsetRight()
                    : cutout.getSafeInsetTop() + cutout.getSafeInsetBottom();
                Point size = (Point) screenSize.get(param.thisObject);
                if (size == null || excluded <= 0 || Math.max(size.x, size.y) != full - excluded) return;
                if (size.x > size.y) {
                    size.x = full;
                } else {
                    size.y = full;
                }
                Hooks.log("[MyHooks/RDP] Session dimensions " + size.x + "x" + size.y);
            }
        });

        Hooks.hookMethod(bindInsets, new HookCallback() {
            @Override protected void after(Call param) {
                if (!session.isInstance(param.thisObject)) return;
                Activity activity = (Activity) param.thisObject;
                View root = (View) param.args[0];
                if (root == null) return;
                Object info = Reflect.getObjectField(root, "mListenerInfo");
                if (info == null) return;
                View.OnApplyWindowInsetsListener original = (View.OnApplyWindowInsetsListener)
                    Reflect.getObjectField(info, "mOnApplyWindowInsetsListener");
                if (original == null) return;
                root.setOnApplyWindowInsetsListener((view, insets) ->
                    original.onApplyWindowInsets(view, isFullscreenLandscape(activity)
                        ? withoutHorizontalCutout(insets) : insets));
            }
        });
        Hooks.log("[MyHooks/RDP] Landscape cutout hooks installed");
    }

    private static boolean isFullscreenLandscape(Activity activity) {
        return !activity.isInMultiWindowMode()
            && activity.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private static WindowInsets withoutHorizontalCutout(WindowInsets insets) {
        int type = WindowInsets.Type.displayCutout();
        Insets visible = insets.getInsets(type);
        Insets stable = insets.getInsetsIgnoringVisibility(type);
        if ((visible.left | visible.right | stable.left | stable.right) == 0) return insets;
        return new WindowInsets.Builder(insets)
            .setInsets(type, Insets.of(0, visible.top, 0, visible.bottom))
            .setInsetsIgnoringVisibility(type, Insets.of(0, stable.top, 0, stable.bottom))
            .build();
    }
}
