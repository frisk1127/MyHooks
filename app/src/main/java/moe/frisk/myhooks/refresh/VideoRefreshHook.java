package moe.frisk.myhooks.refresh;

import android.content.Context;
import android.view.Display;
import android.view.WindowManager;

import java.lang.reflect.Field;
import java.util.regex.Pattern;

import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.Reflect;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.AppHook;

public final class VideoRefreshHook implements AppHook {
    static final String POWERKEEPER = "com.miui.powerkeeper";
    private static final Pattern TARGET_60 = Pattern.compile("(^|[,\"])TargetFPS:60(?=[,\"]|$)");

    @Override public String getKey() { return VideoRefreshConfig.KEY; }
    @Override public boolean isSystemHook() { return true; }
    @Override public boolean shouldInstallInHost() { return true; }
    @Override public String getTitle() { return "应用高刷与画质增强"; }
    @Override public String getDescription() { return "选择应用，解除 PowerKeeper 的应用限帧，并让支持双芯增强的播放页请求 120 Hz。"; }
    @Override public String[] getTargetPackages() { return new String[]{"system", POWERKEEPER}; }

    @Override public void onPackageLoaded(HostPackage lp) {
        VideoSelection selection = new VideoSelection();
        if (POWERKEEPER.equals(lp.processName)) {
            PowerKeeperRefresh.install(lp.classLoader, selection);
        } else if ("system".equals(lp.packageName)
                && ("android".equals(lp.processName) || "system_server".equals(lp.processName))) {
            try {
                Class<?> at = Class.forName("android.app.ActivityThread");
                Object thread = at.getMethod("currentActivityThread").invoke(null);
                if (thread != null) {
                    Object ctx = at.getMethod("getSystemContext").invoke(thread);
                    if (ctx instanceof Context) selection.start((Context) ctx, null);
                }
            } catch (Throwable ignored) { }
            try {
                hookVideoCommand(lp.classLoader, selection);
            } catch (Throwable e) {
                Hooks.log("[MyHooks/video_refresh] Dual DPU: " + e);
            }
            hookWindowPolicy(lp.classLoader, selection);
        }
    }

    private static void hookVideoCommand(ClassLoader loader, VideoSelection selection) {
        Class<?> dual = Reflect.findClass("com.android.server.ui.display.DisplayDualDpuHandler", loader);
        Field instance = Reflect.findField(dual, "mInstance");
        Field foreground = Reflect.findField(dual, "mCurPackage");
        Hooks.findAndHookConstructor(dual, Context.class, new HookCallback() {
            @Override protected void after(Call p) {
                selection.start((Context) p.args[0], null);
            }
        });
        Hooks.findAndHookMethod("com.android.server.ui.utils.ServiceManagerUtil", loader,
            "notifyFrameMaster", int.class, int.class, int.class, String.class, String.class,
            new HookCallback() {
                @Override protected void before(Call p) throws IllegalAccessException {
                    // Only rewrite an existing video-MEMC enable command at the stock 120 Hz setting.
                    if ((int) p.args[0] != 2 || (int) p.args[1] != 1 || (int) p.args[2] != 120) return;
                    Object handler = instance.get(null);
                    if (handler == null || !selection.packages().contains(foreground.get(handler))) return;
                    if (selection.userLimit() < 119.9f) return;
                    String cmd = (String) p.args[3];
                    if (cmd != null) p.args[3] = TARGET_60.matcher(cmd).replaceFirst("$1TargetFPS:120");
                }
            });
    }

    private static void hookWindowPolicy(ClassLoader loader, VideoSelection selection) {
        Class<?> policy = Reflect.findClass("com.android.server.wm.RefreshRatePolicy", loader);
        Class<?> win = Reflect.findClass("com.android.server.wm.WindowState", loader);
        Field info = Reflect.findField(policy, "mDisplayInfo");
        Field attrs = Reflect.findField(win, "mAttrs");
        Field modes = Reflect.findField(info.getType(), "supportedModes");
        Hooks.hookAllConstructors(policy, new HookCallback() {
            @Override protected void after(Call p) {
                Context context = (Context) Reflect.getObjectField(p.args[0], "mContext");
                selection.start(context, null);
            }
        });
        Hooks.findAndHookMethod(policy, "getPreferredMinRefreshRate", win, new HookCallback() {
            @Override protected void after(Call p) throws IllegalAccessException {
                Object w = p.args[0];
                WindowManager.LayoutParams a = (WindowManager.LayoutParams) attrs.get(w);
                if (a.type != WindowManager.LayoutParams.TYPE_BASE_APPLICATION
                    || !selection.packages().contains(a.packageName)
                    || !(boolean) Reflect.callMethod(w, "isFocused")
                    || (boolean) Reflect.callMethod(w, "inMultiWindowMode")
                    || (boolean) Reflect.callMethod(w, "isAnimationRunningSelfOrParent")
                    || (boolean) Reflect.callMethod(w, "isInsetsAnimationRunning")) return;
                float limit = selection.userLimit();
                Object display = info.get(p.thisObject);
                Display.Mode current = (Display.Mode) Reflect.callMethod(display, "getMode");
                float original = (float) p.getResult();
                float best = original;
                for (Display.Mode mode : (Display.Mode[]) modes.get(display)) {
                    float rate = mode.getRefreshRate();
                    if (mode.getPhysicalWidth() == current.getPhysicalWidth()
                        && mode.getPhysicalHeight() == current.getPhysicalHeight()
                        && rate > 60.1f && rate <= limit + 0.1f) best = Math.max(best, rate);
                }
                if (best > original) p.setResult(best);
            }
        });
    }
}
