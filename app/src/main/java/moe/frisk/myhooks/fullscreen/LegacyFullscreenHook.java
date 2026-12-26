package moe.frisk.myhooks.fullscreen;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.view.WindowManager;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.hook.Reflect;

public final class LegacyFullscreenHook implements AppHook {
    private static final long ENFORCE_EDGE_TO_EDGE = 309578419L;
    private static final int CUTOUT_MODE_ALWAYS = 3;

    @Override public String getKey() { return FullscreenConfig.KEY; }
    @Override public boolean isSystemHook() { return true; }
    @Override public boolean shouldInstallInHost() { return true; }
    @Override public String getTitle() { return "旧应用强制全面屏"; }
    @Override public String getDescription() {
        return "选择应用，解除 1.86 比例限制、允许绘制到挖孔区并启用 Edge-to-Edge 铺满状态栏。";
    }
    @Override public String[] getTargetPackages() { return new String[]{"system"}; }

    @Override public void onPackageLoaded(HostPackage lp) {
        if (!"system".equals(lp.packageName)
                || !("android".equals(lp.processName) || "system_server".equals(lp.processName))) {
            return;
        }
        FullscreenSelection selection = new FullscreenSelection();
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("currentActivityThread").invoke(null);
            if (thread != null) {
                Object ctx = at.getMethod("getSystemContext").invoke(thread);
                if (ctx instanceof Context) selection.start((Context) ctx);
            }
        } catch (Throwable ignored) { }
        try {
            hookAspectRatio(lp.classLoader, selection);
        } catch (Throwable e) {
            Hooks.log("[MyHooks/legacy_fullscreen] aspectRatio: " + e);
        }
        try {
            hookCutout(lp.classLoader, selection);
        } catch (Throwable e) {
            Hooks.log("[MyHooks/legacy_fullscreen] cutout: " + e);
        }
        try {
            hookEdgeToEdge(lp.classLoader, selection);
        } catch (Throwable e) {
            Hooks.log("[MyHooks/legacy_fullscreen] edgeToEdge: " + e);
        }
    }

    private static Field findFieldIfExists(Class<?> type, String name) {
        try {
            return Reflect.findField(type, name);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static Method findMethodIfExists(Class<?> type, String name, Class<?>... params) {
        try {
            return Reflect.findMethodExact(type, name, params);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static void hookAspectRatio(ClassLoader loader, FullscreenSelection selection) {
        Class<?> activityRecord = Reflect.findClassIfExists("com.android.server.wm.ActivityRecord", loader);
        if (activityRecord != null) {
            Field pkgField = findFieldIfExists(activityRecord, "packageName");
            if (pkgField != null) {
                Method getMax = findMethodIfExists(activityRecord, "getMaxAspectRatio");
                if (getMax != null) {
                    Hooks.hookMethod(getMax, new HookCallback() {
                        @Override protected void after(Call call) throws Throwable {
                            String pkg = (String) pkgField.get(call.thisObject);
                            if (selection.contains(pkg)) call.setResult(0f);
                        }
                    });
                }
            }
        }

        Class<?> policy = Reflect.findClassIfExists("com.android.server.wm.AppCompatAspectRatioPolicy", loader);
        if (policy != null) {
            Field recordField = findFieldIfExists(policy, "mActivityRecord");
            Method getMax = findMethodIfExists(policy, "getMaxAspectRatio");
            if (recordField != null && getMax != null) {
                Hooks.hookMethod(getMax, new HookCallback() {
                    @Override protected void after(Call call) throws Throwable {
                        Object record = recordField.get(call.thisObject);
                        if (record == null) return;
                        Object pkg = Reflect.getObjectField(record, "packageName");
                        if (pkg instanceof String && selection.contains((String) pkg)) {
                            call.setResult(0f);
                        }
                    }
                });
            }
        }
    }

    private static void hookCutout(ClassLoader loader, FullscreenSelection selection) {
        Class<?> displayPolicy = Reflect.findClassIfExists("com.android.server.wm.DisplayPolicy", loader);
        Class<?> windowState = Reflect.findClassIfExists("com.android.server.wm.WindowState", loader);
        if (displayPolicy != null) {
            Hooks.hookAllConstructors(displayPolicy, new HookCallback() {
                @Override protected void after(Call call) {
                    Object ctx = Reflect.getObjectField(call.thisObject, "mContext");
                    if (ctx instanceof Context) selection.start((Context) ctx);
                }
            });

            if (windowState != null) {
                Field attrsField = findFieldIfExists(windowState, "mAttrs");
                if (attrsField != null) {
                    int mode = Build.VERSION.SDK_INT >= 30 ? CUTOUT_MODE_ALWAYS
                        : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                    for (Method m : displayPolicy.getDeclaredMethods()) {
                        if (!"layoutWindowLw".equals(m.getName())) continue;
                        Class<?>[] params = m.getParameterTypes();
                        if (params.length > 0 && params[0] == windowState) {
                            Hooks.hookMethod(m, new HookCallback() {
                                @Override protected void before(Call call) throws Throwable {
                                    Object win = call.args[0];
                                    if (win == null) return;
                                    WindowManager.LayoutParams attrs = (WindowManager.LayoutParams) attrsField.get(win);
                                    if (attrs == null || attrs.type != WindowManager.LayoutParams.TYPE_BASE_APPLICATION) return;
                                    if (selection.contains(attrs.packageName)
                                            && attrs.layoutInDisplayCutoutMode == WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT) {
                                        attrs.layoutInDisplayCutoutMode = mode;
                                    }
                                }
                            });
                        }
                    }
                }
            }
        }

        Class<?> stub = Reflect.findClassIfExists("com.android.server.wm.WindowStateStubImpl", loader);
        if (stub != null) {
            Method always = findMethodIfExists(stub, "isMiuiLayoutInCutoutAlways", WindowManager.LayoutParams.class);
            if (always != null) {
                Hooks.hookMethod(always, new HookCallback() {
                    @Override protected void after(Call call) {
                        WindowManager.LayoutParams attrs = (WindowManager.LayoutParams) call.args[0];
                        if (attrs != null && selection.contains(attrs.packageName)) {
                            call.setResult(Boolean.TRUE);
                        }
                    }
                });
            }
        }
    }

    private static void hookEdgeToEdge(ClassLoader loader, FullscreenSelection selection) {
        Class<?> compat = Reflect.findClassIfExists("com.android.server.compat.PlatformCompat", loader);
        if (compat == null) return;

        Hooks.hookAllConstructors(compat, new HookCallback() {
            @Override protected void after(Call call) {
                Object ctx = Reflect.getObjectField(call.thisObject, "mContext");
                if (ctx instanceof Context) selection.start((Context) ctx);
            }
        });

        HookCallback changeEnabledCallback = new HookCallback() {
            @Override protected void after(Call call) {
                if (call.args.length < 2) return;
                if (!(call.args[0] instanceof Long) || (Long) call.args[0] != ENFORCE_EDGE_TO_EDGE) return;
                if (!(call.args[1] instanceof ApplicationInfo)) return;
                ApplicationInfo info = (ApplicationInfo) call.args[1];
                if (selection.contains(info.packageName)) {
                    call.setResult(Boolean.TRUE);
                }
            }
        };

        for (String name : new String[]{"isChangeEnabled", "isChangeEnabledInternalNoLogging"}) {
            Method m = findMethodIfExists(compat, name, long.class, ApplicationInfo.class);
            if (m != null) Hooks.hookMethod(m, changeEnabledCallback);
        }

        Method getEnabled = findMethodIfExists(compat, "getEnabledChanges", ApplicationInfo.class);
        if (getEnabled != null) {
            Hooks.hookMethod(getEnabled, new HookCallback() {
                @Override protected void after(Call call) {
                    if (!(call.args[0] instanceof ApplicationInfo)) return;
                    ApplicationInfo info = (ApplicationInfo) call.args[0];
                    if (!selection.contains(info.packageName)) return;
                    long[] existing = (long[]) call.getResult();
                    if (existing == null) {
                        call.setResult(new long[]{ENFORCE_EDGE_TO_EDGE});
                        return;
                    }
                    for (long id : existing) {
                        if (id == ENFORCE_EDGE_TO_EDGE) return;
                    }
                    long[] updated = Arrays.copyOf(existing, existing.length + 1);
                    updated[existing.length] = ENFORCE_EDGE_TO_EDGE;
                    call.setResult(updated);
                }
            });
        }

        Method getDisabled = findMethodIfExists(compat, "getDisabledChanges", ApplicationInfo.class);
        if (getDisabled != null) {
            Hooks.hookMethod(getDisabled, new HookCallback() {
                @Override protected void after(Call call) {
                    if (!(call.args[0] instanceof ApplicationInfo)) return;
                    ApplicationInfo info = (ApplicationInfo) call.args[0];
                    if (!selection.contains(info.packageName)) return;
                    long[] existing = (long[]) call.getResult();
                    if (existing == null || existing.length == 0) return;
                    int match = -1;
                    for (int i = 0; i < existing.length; i++) {
                        if (existing[i] == ENFORCE_EDGE_TO_EDGE) {
                            match = i;
                            break;
                        }
                    }
                    if (match < 0) return;
                    long[] updated = new long[existing.length - 1];
                    System.arraycopy(existing, 0, updated, 0, match);
                    System.arraycopy(existing, match + 1, updated, match, existing.length - match - 1);
                    call.setResult(updated);
                }
            });
        }
    }
}
