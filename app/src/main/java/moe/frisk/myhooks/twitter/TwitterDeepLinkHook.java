package moe.frisk.myhooks.twitter;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.window.SplashScreenView;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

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

public final class TwitterDeepLinkHook implements AppHook {
    private static final String PACKAGE = "com.twitter.android";
    private static final String TAG = "[MyHooks/twitter_deeplink] ";

    @Override public String getKey() { return "twitter_no_deeplink_restart"; }
    @Override public String getTitle() { return "X 外链直接打开"; }
    @Override public String getDescription() {
        return "从其他应用打开 X 链接时直接在当前任务中加载页面，不重启至主界面任务栈。";
    }
    @Override public String[] getTargetPackages() { return new String[]{PACKAGE}; }

    @Override
    public void onPackageLoaded(HostPackage host) throws Exception {
        if (!PACKAGE.equals(host.packageName) || !PACKAGE.equals(host.processName)) return;

        Method handler = DexKitHost.requireMethod(host.classLoader, getKey(), new DexKitMethodLocator() {
            @Override public String getCacheKey() { return "x_deeplink_restart_handler"; }
            @Override public MethodData find(DexKitBridge bridge) throws Exception {
                return findDeepLinkHandler(bridge);
            }
        });

        ThreadLocal<Object> activePredicate = new ThreadLocal<>();
        Set<Class<?>> hookedPredicates = Collections.newSetFromMap(new ConcurrentHashMap<>());

        Hooks.hookMethod(handler, new HookCallback() {
            @Override protected void before(Call call) {
                if (call.args.length < 3 || call.args[2] == null) return;
                Object predicate = call.args[2];
                Class<?> predClass = predicate.getClass();
                if (hookedPredicates.add(predClass)) {
                    for (Method m : predClass.getDeclaredMethods()) {
                        if (!"invoke".equals(m.getName()) || m.getParameterCount() != 1) continue;
                        Hooks.hookMethod(m, new HookCallback() {
                            @Override protected void before(Call predCall) {
                                if (predCall.thisObject == activePredicate.get()) {
                                    predCall.setResult(Boolean.FALSE);
                                }
                            }
                        });
                    }
                }
                activePredicate.set(predicate);
            }

            @Override protected void after(Call call) {
                activePredicate.remove();
            }
        });
        hookSkipDeepLinkSplash(host.classLoader);
        Hooks.log(TAG + "Installed: " + handler);
    }

    private static void hookSkipDeepLinkSplash(ClassLoader loader) {
        try {
            Class<?> mainActivity = Class.forName("com.x.android.main.MainActivity", false, loader);
            Hooks.findAndHookMethod(mainActivity, "onCreate", Bundle.class, new HookCallback() {
                @Override protected void before(Call call) {
                    Activity activity = (Activity) call.thisObject;
                    if (!isExternalWebView(activity)) return;
                    int night = activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
                    int bg = night == Configuration.UI_MODE_NIGHT_YES ? Color.BLACK : Color.WHITE;
                    activity.getWindow().setBackgroundDrawable(new ColorDrawable(bg));
                }

                @Override protected void after(Call call) {
                    if (Build.VERSION.SDK_INT < 31) return;
                    Activity activity = (Activity) call.thisObject;
                    if (!isExternalWebView(activity)) return;
                    activity.getSplashScreen().setOnExitAnimationListener(SplashScreenView::remove);
                }
            });
        } catch (Throwable e) {
            Hooks.log(TAG + "splash hook: " + e);
        }
    }

    private static boolean isExternalWebView(Activity activity) {
        if (activity == null) return false;
        Intent intent = activity.getIntent();
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction())) return false;
        String scheme = intent.getScheme();
        return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
    }

    static MethodData findDeepLinkHandler(DexKitBridge bridge) throws NoSuchMethodException {
        MethodDataList matches = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
            .modifiers(Modifier.STATIC)
            .paramCount(4)
            .usingStrings("com.x.deeplink.EXTRA_DEEP_LINK_INTENT", "SAVED_DEEP_LINK_STATE", "DEEP_LINK_HANDLED")));
        if (matches.size() != 1) {
            throw new NoSuchMethodException("Expected one X deep-link handler, found " + matches.size());
        }
        return matches.get(0);
    }
}
