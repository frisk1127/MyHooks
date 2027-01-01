package moe.frisk.myhooks.screenrecorder;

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

public final class LegacyFloatRecorderHook implements AppHook {

    private static final String TARGET_PACKAGE = "com.miui.screenrecorder";
    private static final String TAG = "[MyHooks/screenrecorder_legacy_float] ";

    @Override
    public boolean isSystemHook() {
        return true;
    }

    @Override
    public String getKey() {
        return "screenrecorder_legacy_float";
    }

    @Override
    public String getTitle() {
        return "屏幕录制回退旧版悬浮窗";
    }

    @Override
    public String getDescription() {
        return "禁用系统屏幕录制的超级岛交互，自动回退为旧版悬浮窗录屏与旧版设置项，同时保留录制完成通知。";
    }

    @Override
    public String[] getTargetPackages() {
        return new String[]{TARGET_PACKAGE};
    }

    @Override
    public void onPackageLoaded(HostPackage host) throws Exception {
        if (!TARGET_PACKAGE.equals(host.packageName)) {
            return;
        }

        Method isIslandReady = DexKitHost.requireMethod(host.classLoader, getKey(), new DexKitMethodLocator() {
            @Override
            public String getCacheKey() {
                return "island_compat_is_ready";
            }

            @Override
            public MethodData find(DexKitBridge bridge) throws Exception {
                return findIsIslandReady(bridge);
            }
        });

        final AtomicBoolean logged = new AtomicBoolean();
        Hooks.hookMethod(isIslandReady, new HookCallback() {
            @Override
            protected void before(Call call) {
                call.setResult(Boolean.FALSE);
                if (logged.compareAndSet(false, true)) {
                    Hooks.log(TAG + "Forced IslandCompat.isIslandReady -> false in " + host.processName);
                }
            }
        });
        Hooks.log(TAG + "Installed: " + isIslandReady + " in " + host.processName);
    }

    static MethodData findIsIslandReady(DexKitBridge bridge) throws NoSuchMethodException {
        MethodDataList matches = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
            .declaredClass(ClassMatcher.create().usingStrings("IslandCompat", "miui.systemui.support_screen_recorder_island"))
            .modifiers(Modifier.STATIC)
            .returnType("boolean")
            .paramTypes("android.content.Context")
            .usingStrings("IslandCompat", "isIslandReady=")));
        if (matches.size() != 1) {
            throw new NoSuchMethodException("Expected one IslandCompat.isIslandReady method, found " + matches.size());
        }
        return matches.get(0);
    }
}
