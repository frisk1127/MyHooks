package moe.frisk.myhooks.screenshot;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Insets;
import android.graphics.Rect;
import android.os.Looper;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import dalvik.system.PathClassLoader;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;

public final class ScreenshotProbe {
    private static int checks;

    private static void check(boolean success, String label) {
        if (!success) throw new AssertionError(label);
        System.out.println("PASS " + label);
        checks++;
    }

    public static void main(String[] args) {
        try {
            run(args[0]);
            System.exit(0);
        } catch (Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(String apk) throws Throwable {
        try {
            Class<?> shared = Class.forName("com.android.internal.os.ApplicationSharedMemory");
            shared.getMethod("setInstance", shared).invoke(null, shared.getMethod("create").invoke(null));
        } catch (ClassNotFoundException ignored) {
            // Older Android releases do not use application shared memory.
        }
        Looper.prepareMainLooper();
        Class<?> activityThread = Class.forName("android.app.ActivityThread");
        Object thread = activityThread.getMethod("systemMain").invoke(null);
        Context system = (Context) activityThread.getMethod("getSystemContext").invoke(thread);
        Context context = new ContextWrapper(system.createPackageContext("com.miui.screenshot", 0)) {
            @Override public Context getApplicationContext() { return this; }
        };
        ClassLoader loader = new PathClassLoader(apk, ScreenshotProbe.class.getClassLoader());
        LongScreenshotHook hook = new LongScreenshotHook();
        hook.onPackageLoaded(new HostPackage("unrelated.package", "unrelated.package", loader));
        hook.onPackageLoaded(new HostPackage("com.miui.screenshot", "com.miui.screenshot:other", loader));
        check(Hooks.hooks.isEmpty(), "unrelated hosts and secondary processes untouched");
        hook.onPackageLoaded(new HostPackage("com.miui.screenshot", "com.miui.screenshot", loader));
        check(Hooks.hooks.size() == 1, "only the screenshot navigation-height method is hooked");
        Method target = (Method) Hooks.hooks.keySet().iterator().next();
        HookCallback callback = Hooks.hooks.get(target);
        int resource = (Integer) target.invoke(null, context);
        check(resource > 0, "real screenshot APK reads a nonzero resource height: " + resource);
        WindowManager manager = context.getSystemService(WindowManager.class);
        Insets actual = manager.getMaximumWindowMetrics().getWindowInsets()
            .getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars());
        int result = corrected(callback, context, resource);
        check(result == (Insets.NONE.equals(actual) ? 0 : resource),
            "real device insets " + actual + " yield navigation height " + result);

        check(corrected(callback, withInsets(context, Insets.NONE, false), resource) == 0,
            "hidden gesture bar removes the stale footer reservation");
        check(corrected(callback, withInsets(context, Insets.of(0, 0, 0, resource), true), resource) == resource,
            "visible bottom navigation keeps its original reservation");
        check(corrected(callback, withInsets(context, Insets.of(0, 0, 0, resource), false), resource) == resource,
            "temporary immersive mode still respects stable navigation insets");
        check(corrected(callback, withInsets(context, Insets.of(resource, 0, 0, 0), true), resource) == resource,
            "side navigation is preserved");
        check(corrected(callback, withInsets(context, Insets.NONE, false), 0) == 0,
            "already-zero height stays zero");
        Context broken = new ContextWrapper(context) {
            @Override public Object getSystemService(String name) {
                if (WINDOW_SERVICE.equals(name)) throw new IllegalStateException("probe failure");
                return super.getSystemService(name);
            }
        };
        check(corrected(callback, broken, resource) == resource, "failed inset lookup preserves native result");
        check(corrected(callback, null, resource) == resource, "missing context preserves native result");
        HookCallback.Call failed = new HookCallback.Call();
        failed.args = new Object[]{context};
        failed.error = new IllegalArgumentException("native failure");
        callback.runAfter(failed);
        check(failed.hasThrowable(), "native failure is not swallowed");
        System.out.println("PASS total=" + checks + "; real screenshot APK and Android insets; recording hook shim");
    }

    private static int corrected(HookCallback callback, Context context, int original) throws Throwable {
        HookCallback.Call call = new HookCallback.Call();
        call.args = new Object[]{context};
        call.setResult(original);
        callback.runAfter(call);
        return (Integer) call.getResult();
    }

    private static Context withInsets(Context base, Insets insets, boolean visible) {
        WindowManager real = base.getSystemService(WindowManager.class);
        WindowInsets windowInsets = new WindowInsets.Builder()
            .setInsetsIgnoringVisibility(WindowInsets.Type.navigationBars(), insets)
            .setInsets(WindowInsets.Type.navigationBars(), visible ? insets : Insets.NONE)
            .setVisible(WindowInsets.Type.navigationBars(), visible).build();
        WindowMetrics metrics = new WindowMetrics(new Rect(0, 0, 1200, 2608), windowInsets, 3f);
        WindowManager fake = (WindowManager) Proxy.newProxyInstance(ScreenshotProbe.class.getClassLoader(),
            new Class<?>[]{WindowManager.class}, (object, method, args) -> {
                if (method.getName().equals("getMaximumWindowMetrics")) return metrics;
                return method.invoke(real, args);
            });
        return new ContextWrapper(base) {
            @Override public Object getSystemService(String name) {
                return WINDOW_SERVICE.equals(name) ? fake : super.getSystemService(name);
            }
        };
    }
}
