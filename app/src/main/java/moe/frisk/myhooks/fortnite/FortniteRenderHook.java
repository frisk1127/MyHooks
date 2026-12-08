package moe.frisk.myhooks.fortnite;

import android.app.Activity;
import android.util.DisplayMetrics;
import android.view.Display;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.hook.Reflect;

public final class FortniteRenderHook implements AppHook {
    private static final String PACKAGE = "com.epicgames.fortnite";
    private static final String COMPAT = "AndroidCompat.";
    private static final String DPI = COMPAT + "Android.WindowDPI";
    private static final String PIXELS = COMPAT + "Android.3DSceneMaxDesiredPixelCount";
    private FortniteRenderSession session;

    @Override public String getKey() { return "fortnite_native_render"; }
    @Override public String getTitle() { return "Fortnite 画质控制"; }
    @Override public String getDescription() {
        return "设置大厅和对局的帧率、3D 分辨率、抗锯齿与场景细节。";
    }
    @Override public String[] getTargetPackages() { return new String[]{PACKAGE}; }

    @Override public void onPackageLoaded(HostPackage host) {
        if (!PACKAGE.equals(host.processName)) return;
        Class<?> game = Reflect.findClass("com.epicgames.unreal.GameActivity", host.classLoader);
        Hooks.findAndHookMethod(game,
            "SetNativeConfigRuleVariables", Map.class, new HookCallback() {
                @Override protected void before(Call call) {
                    Map<?, ?> rules = (Map<?, ?>) call.args[0];
                    // The activity also sends an empty map before device detection finishes.
                    if (rules == null || !rules.containsKey(DPI) || !rules.containsKey(PIXELS)) return;
                    Activity activity = (Activity) call.thisObject;
                    Display display = activity.getWindowManager().getDefaultDisplay();
                    Display.Mode mode = display.getMode();
                    DisplayMetrics metrics = new DisplayMetrics();
                    display.getRealMetrics(metrics);
                    int dpi = (int) Math.ceil(Math.max(metrics.xdpi, metrics.ydpi));
                    long pixels = (long) mode.getPhysicalWidth() * mode.getPhysicalHeight();
                    if (dpi <= 0 || dpi == Integer.MAX_VALUE || pixels <= 0 || pixels > Integer.MAX_VALUE) return;

                    Map<Object, Object> renderRules = new HashMap<>(rules);
                    renderRules.put(DPI, Integer.toString(dpi));
                    renderRules.put(PIXELS, Long.toString(pixels));
                    call.args[0] = renderRules;
                    Hooks.log("[MyHooks/Fortnite] Render target " + mode.getPhysicalWidth() + "x"
                        + mode.getPhysicalHeight() + ", DPI " + rules.get(DPI) + " -> " + dpi
                        + ", pixel budget " + rules.get(PIXELS) + " -> " + pixels);
                }
            });
        Method graphicsCommand = Reflect.findMethodExact(game, "nativeConsoleCommand", String.class);
        Hooks.findAndHookMethod(game, "onResume", new HookCallback() {
            @Override protected void after(Call call) {
                if (session != null) session.close();
                session = new FortniteRenderSession((Activity) call.thisObject, graphicsCommand);
                session.start();
            }
        });
        Hooks.findAndHookMethod(game, "onPause", new HookCallback() {
            @Override protected void before(Call call) {
                if (session != null && session.belongsTo((Activity) call.thisObject)) {
                    session.close();
                    session = null;
                }
            }
        });
    }
}
