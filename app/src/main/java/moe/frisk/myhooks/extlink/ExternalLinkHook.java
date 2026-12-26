package moe.frisk.myhooks.extlink;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.SystemClock;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.hook.Reflect;

public final class ExternalLinkHook implements AppHook {
    private static final String EXTRA_CUSTOM_TABS_SESSION = "android.support.customtabs.extra.SESSION";
    private static final int DETACHED_TASK_FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK
        | Intent.FLAG_ACTIVITY_CLEAR_TOP
        | Intent.FLAG_ACTIVITY_SINGLE_TOP;
    private static final long SKIP_SPLASH_WINDOW_MS = 1500L;

    private volatile String lastDetachedPkg;
    private volatile long lastDetachedUntil;

    @Override public String getKey() { return ExternalLinkConfig.KEY; }
    @Override public boolean isSystemHook() { return true; }
    @Override public boolean shouldInstallInHost() { return true; }
    @Override public String getTitle() { return "外部链接独立打开"; }
    @Override public String getDescription() {
        return "选择应用，跨应用打开其网页链接时独立拉起目标应用卡片，避免内嵌在调用方任务栈中。";
    }
    @Override public String[] getTargetPackages() { return new String[]{"system"}; }

    @Override public void onPackageLoaded(HostPackage lp) {
        if (!"system".equals(lp.packageName)
                || !("android".equals(lp.processName) || "system_server".equals(lp.processName))) {
            return;
        }
        ExternalLinkSelection selection = new ExternalLinkSelection();
        Context existing = currentSystemContext();
        if (existing != null) selection.start(existing);
        try {
            hookContextBootstrap(lp.classLoader, selection);
        } catch (Throwable e) {
            Hooks.log("[MyHooks/external_link] bootstrap: " + e);
        }
        try {
            hookActivityStarter(lp.classLoader, selection);
        } catch (Throwable e) {
            Hooks.log("[MyHooks/external_link] starter: " + e);
        }
        try {
            hookSkipStartingWindow(lp.classLoader);
        } catch (Throwable e) {
            Hooks.log("[MyHooks/external_link] startingWindow: " + e);
        }
    }

    private boolean shouldSkipSplash(String pkg) {
        return pkg != null && pkg.equals(lastDetachedPkg)
            && SystemClock.uptimeMillis() <= lastDetachedUntil;
    }

    private static Context currentSystemContext() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("currentActivityThread").invoke(null);
            if (thread == null) return null;
            Object ctx = at.getMethod("getSystemContext").invoke(thread);
            return ctx instanceof Context ? (Context) ctx : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Field findFieldIfExists(Class<?> type, String name) {
        try {
            return Reflect.findField(type, name);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static void hookContextBootstrap(ClassLoader loader, ExternalLinkSelection selection) {
        Class<?> atms = Reflect.findClassIfExists("com.android.server.wm.ActivityTaskManagerService", loader);
        if (atms == null) return;
        Hooks.hookAllConstructors(atms, new HookCallback() {
            @Override protected void after(Call call) {
                Object ctx = Reflect.getObjectField(call.thisObject, "mContext");
                if (ctx instanceof Context) selection.start((Context) ctx);
            }
        });
    }

    private void hookActivityStarter(ClassLoader loader, ExternalLinkSelection selection) {
        Class<?> starterClass = Reflect.findClassIfExists("com.android.server.wm.ActivityStarter", loader);
        Class<?> requestClass = Reflect.findClassIfExists("com.android.server.wm.ActivityStarter$Request", loader);
        if (starterClass == null || requestClass == null) return;

        Field serviceField = findFieldIfExists(starterClass, "mService");
        Field intentField = findFieldIfExists(requestClass, "intent");
        Field activityInfoField = findFieldIfExists(requestClass, "activityInfo");
        Field callingPackageField = findFieldIfExists(requestClass, "callingPackage");
        Field requestCodeField = findFieldIfExists(requestClass, "requestCode");
        if (intentField == null || activityInfoField == null || callingPackageField == null || requestCodeField == null) {
            Hooks.log("[MyHooks/external_link] missing Request fields");
            return;
        }

        for (Method m : starterClass.getDeclaredMethods()) {
            if (!"executeRequest".equals(m.getName())) continue;
            Class<?>[] params = m.getParameterTypes();
            if (params.length != 1 || params[0] != requestClass) continue;
            Hooks.hookMethod(m, new HookCallback() {
                @Override protected void before(Call call) throws Throwable {
                    if (serviceField != null) {
                        Object service = serviceField.get(call.thisObject);
                        if (service != null) {
                            Object ctx = Reflect.getObjectField(service, "mContext");
                            if (ctx instanceof Context) selection.start((Context) ctx);
                        }
                    }
                    Object req = call.args[0];
                    if (req == null) return;
                    ActivityInfo info = (ActivityInfo) activityInfoField.get(req);
                    if (info == null || !selection.contains(info.packageName)) return;

                    Intent intent = (Intent) intentField.get(req);
                    if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction())) return;

                    String scheme = intent.getScheme();
                    if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) return;
                    if ((intent.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0) return;

                    int requestCode = requestCodeField.getInt(req);
                    if (requestCode >= 0) return;

                    String callingPkg = (String) callingPackageField.get(req);
                    if (info.packageName.equals(callingPkg)) return;

                    if (intent.hasExtra(EXTRA_CUSTOM_TABS_SESSION)) return;

                    intent.addFlags(DETACHED_TASK_FLAGS);
                    lastDetachedPkg = info.packageName;
                    lastDetachedUntil = SystemClock.uptimeMillis() + SKIP_SPLASH_WINDOW_MS;
                }
            });
            return;
        }
        Hooks.log("[MyHooks/external_link] executeRequest(Request) not found");
    }

    private void hookSkipStartingWindow(ClassLoader loader) {
        Class<?> activityRecord = Reflect.findClassIfExists("com.android.server.wm.ActivityRecord", loader);
        if (activityRecord == null) return;
        Field pkgField = findFieldIfExists(activityRecord, "packageName");
        if (pkgField == null) return;

        for (Method m : activityRecord.getDeclaredMethods()) {
            String name = m.getName();
            if (!"showStartingWindow".equals(name) && !"addStartingWindow".equals(name)) continue;
            Object skipResult = m.getReturnType() == boolean.class ? Boolean.FALSE : null;
            Hooks.hookMethod(m, new HookCallback() {
                @Override protected void before(Call call) throws Throwable {
                    String pkg = (String) pkgField.get(call.thisObject);
                    if (shouldSkipSplash(pkg)) {
                        call.setResult(skipResult);
                    }
                }
            });
        }

        Class<?> controller = Reflect.findClassIfExists("com.android.server.wm.StartingSurfaceController", loader);
        if (controller != null) {
            for (Method m : controller.getDeclaredMethods()) {
                if (!"createSplashScreenStartingSurface".equals(m.getName())) continue;
                Class<?>[] params = m.getParameterTypes();
                int recordIdx = -1;
                for (int i = 0; i < params.length; i++) {
                    if (params[i] == activityRecord) {
                        recordIdx = i;
                        break;
                    }
                }
                if (recordIdx < 0) continue;
                final int idx = recordIdx;
                Hooks.hookMethod(m, new HookCallback() {
                    @Override protected void before(Call call) throws Throwable {
                        Object record = call.args[idx];
                        if (record == null) return;
                        String pkg = (String) pkgField.get(record);
                        if (shouldSkipSplash(pkg)) {
                            call.setResult(null);
                        }
                    }
                });
            }
        }

        Class<?> organizer = Reflect.findClassIfExists("com.android.server.wm.TaskOrganizerController", loader);
        if (organizer != null) {
            for (Method m : organizer.getDeclaredMethods()) {
                if (!"addStartingWindow".equals(m.getName())) continue;
                Class<?>[] params = m.getParameterTypes();
                int recordIdx = -1;
                for (int i = 0; i < params.length; i++) {
                    if (params[i] == activityRecord) {
                        recordIdx = i;
                        break;
                    }
                }
                if (recordIdx < 0) continue;
                final int idx = recordIdx;
                Object skipResult = m.getReturnType() == boolean.class ? Boolean.FALSE : null;
                Hooks.hookMethod(m, new HookCallback() {
                    @Override protected void before(Call call) throws Throwable {
                        Object record = call.args[idx];
                        if (record == null) return;
                        String pkg = (String) pkgField.get(record);
                        if (shouldSkipSplash(pkg)) {
                            call.setResult(skipResult);
                        }
                    }
                });
            }
        }
    }
}
