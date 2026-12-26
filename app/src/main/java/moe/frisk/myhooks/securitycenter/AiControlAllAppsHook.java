package moe.frisk.myhooks.securitycenter;

import android.app.Application;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;
import org.luckypray.dexkit.result.MethodDataList;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.dexkit.DexKitHost;
import moe.frisk.myhooks.dexkit.DexKitMethodLocator;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.hook.Reflect;

public final class AiControlAllAppsHook implements AppHook {

    private static final String TARGET_PACKAGE = "com.miui.securitycenter";
    private static final String TAG = "[MyHooks/securitycenter_ai_control_all_apps] ";
    private static final int MATCH_ANY_USER = 0x00400000;

    @Override
    public boolean isSystemHook() {
        return true;
    }

    @Override
    public String getKey() {
        return "securitycenter_ai_control_all_apps";
    }

    @Override
    public String getTitle() {
        return "AI 智控解除第三方应用限制";
    }

    @Override
    public String getDescription() {
        return "解除手机管家 AI 智控应用管理页的白名单限制，允许显示并管理所有第三方应用。";
    }

    @Override
    public String[] getTargetPackages() {
        return new String[]{TARGET_PACKAGE};
    }

    @Override
    public void onPackageLoaded(HostPackage host) throws Exception {
        if (!TARGET_PACKAGE.equals(host.packageName) || !TARGET_PACKAGE.equals(host.processName)) {
            return;
        }

        Method whiteListMethod = DexKitHost.requireMethod(host.classLoader, getKey(), new DexKitMethodLocator() {
            @Override
            public String getCacheKey() {
                return "agent_ctl_app_white_list";
            }

            @Override
            public MethodData find(DexKitBridge bridge) throws Exception {
                return findWhiteListMethod(bridge);
            }
        });
        Hooks.hookMethod(whiteListMethod, new ExpandWhiteListCallback(host.classLoader));
        Hooks.log(TAG + "Installed whitelist hook: " + whiteListMethod);

        try {
            Method visibleMethod = DexKitHost.requireMethod(host.classLoader, getKey(), new DexKitMethodLocator() {
                @Override
                public String getCacheKey() {
                    return "agent_ctl_visible";
                }

                @Override
                public MethodData find(DexKitBridge bridge) throws Exception {
                    return findAgentCtlVisibleMethod(bridge);
                }
            });
            Hooks.hookMethod(visibleMethod, new HookCallback() {
                @Override
                protected void after(Call call) {
                    call.setResult(Boolean.TRUE);
                }
            });
            Hooks.log(TAG + "Installed visibility hook: " + visibleMethod);
        } catch (Throwable error) {
            Hooks.log(TAG + "Optional visibility hook skipped: " + error);
        }
    }

    static MethodData findWhiteListMethod(DexKitBridge bridge) throws NoSuchMethodException {
        MethodDataList matches = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
            .modifiers(Modifier.STATIC)
            .returnType("java.util.List")
            .paramCount(0)
            .usingStrings("agentCtlAppWhiteList", "getAgentCtlAppWhiteList: from cloud = ")));
        if (matches.size() != 1) {
            throw new NoSuchMethodException("Expected one getAgentCtlAppWhiteList method, found " + matches.size());
        }
        return matches.get(0);
    }

    static MethodData findAgentCtlVisibleMethod(DexKitBridge bridge) throws NoSuchMethodException {
        MethodDataList matches = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
            .modifiers(Modifier.STATIC)
            .returnType("boolean")
            .paramCount(0)
            .usingStrings("isAgentCtlVisible: device=")));
        if (matches.size() != 1) {
            throw new NoSuchMethodException("Expected one isAgentCtlVisible method, found " + matches.size());
        }
        return matches.get(0);
    }

    private static final class ExpandWhiteListCallback extends HookCallback {
        private final ClassLoader classLoader;
        private final AtomicBoolean loggedOnce = new AtomicBoolean(false);

        ExpandWhiteListCallback(ClassLoader classLoader) {
            this.classLoader = classLoader;
        }

        @Override
        protected void after(Call call) {
            if (call.hasThrowable()) {
                return;
            }
            Context context = resolveContext(classLoader);
            if (context == null) {
                Hooks.log(TAG + "Context unavailable, keeping original whitelist");
                return;
            }

            Set<String> merged = new LinkedHashSet<>();
            Object original = call.getResult();
            if (original instanceof Collection<?>) {
                for (Object item : (Collection<?>) original) {
                    if (item instanceof String) {
                        merged.add((String) item);
                    }
                }
            }

            int beforeSize = merged.size();
            PackageManager pm = context.getPackageManager();
            List<ApplicationInfo> apps = queryInstalledApplications(pm);
            for (ApplicationInfo app : apps) {
                if (app != null && app.packageName != null && !app.packageName.isEmpty()) {
                    merged.add(app.packageName);
                }
            }

            call.setResult(new ArrayList<>(merged));
            if (loggedOnce.compareAndSet(false, true)) {
                Hooks.log(TAG + "Expanded AI control whitelist: " + beforeSize + " -> " + merged.size());
            }
        }
    }

    private static List<ApplicationInfo> queryInstalledApplications(PackageManager pm) {
        try {
            List<ApplicationInfo> all = pm.getInstalledApplications(MATCH_ANY_USER);
            if (all != null && !all.isEmpty()) {
                return all;
            }
        } catch (Throwable ignored) {
        }
        try {
            List<ApplicationInfo> current = pm.getInstalledApplications(0);
            if (current != null) {
                return current;
            }
        } catch (Throwable error) {
            Hooks.log(TAG + "getInstalledApplications failed: " + error);
        }
        return new ArrayList<>();
    }

    private static Context resolveContext(ClassLoader classLoader) {
        try {
            Class<?> atClass = Class.forName("android.app.ActivityThread");
            Method currentApp = atClass.getMethod("currentApplication");
            Object app = currentApp.invoke(null);
            if (app instanceof Application) {
                return (Application) app;
            }
        } catch (Throwable ignored) {
        }
        try {
            Class<?> scApp = Reflect.findClassIfExists("com.miui.securitycenter.Application", classLoader);
            if (scApp != null) {
                Method getInstance = scApp.getMethod("B");
                Object app = getInstance.invoke(null);
                if (app instanceof Context) {
                    return (Context) app;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
