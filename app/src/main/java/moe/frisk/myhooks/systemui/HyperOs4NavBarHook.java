package moe.frisk.myhooks.systemui;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.provider.Settings;
import android.util.Log;
import android.util.SparseArray;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.Reflect;

final class HyperOs4NavBarHook {
    private static final String NAVIGATION_BAR = "com.android.systemui.navigationbar.views.NavigationBar";
    private static final String INJECTOR = "com.android.systemui.statusbar.phone.NavigationModeControllerInjector";
    private static final String RESTORE_INJECTOR = "myhooks.restoreGestureLineInjector";
    private static final String RESTORE_MESSAGE = "myhooks.restoreNavigationMessage";

    private final List<Hooks.Registration> hooks = new ArrayList<>();
    private volatile boolean hideGestureLine;
    private Context context;
    private Object controller;
    private boolean insetStateLogged;
    private boolean insetErrorLogged;

    void install(ClassLoader loader) throws Throwable {
        Class<?> navigationBar = Reflect.findClass(NAVIGATION_BAR, loader);
        Class<?> navigationController = Reflect.findClass(
            "com.android.systemui.navigationbar.NavigationBarControllerImpl", loader);
        Class<?> injector = Reflect.findClass(INJECTOR, loader);
        Class<?> handler = Reflect.findClass(INJECTOR + "$mHandler$1", loader);
        Class<?> handle = Reflect.findClass(
            "com.android.systemui.navigationbar.gestural.NavigationHandle", loader);
        Class<?> windowManager = Reflect.findClass("android.view.WindowManagerImpl", loader);

        // Resolve critical members before installing any hooks in SystemUI.
        Reflect.findField(injector, "mHideGestureLine");
        Reflect.findField(injector, "mIsFsgMode");
        Reflect.findField(navigationController, "mNavigationModeControllerInjector");
        Reflect.findField(navigationController, "mNavigationBars");
        Reflect.findField(navigationController, "mContext");
        Reflect.findField(injector, "context");
        Reflect.findField(navigationBar, "mView");
        Reflect.findField(handler, "this$0");
        Reflect.findField(WindowManager.LayoutParams.class, "providedInsets");
        Reflect.findMethodExact(navigationBar, "repositionNavigationBar", int.class);
        Method create = findCreateNavigationBar(navigationController);
        Method layout = Reflect.findMethodExact(navigationBar, "getBarLayoutParamsForRotation", int.class);
        Method message = Reflect.findMethodExact(handler, "handleMessage", Message.class);
        Method draw = Reflect.findMethodExact(handle, "onDraw", Canvas.class);

        try {
            hooks.add(Hooks.hookMethod(create, new HookCallback() {
                @Override
                protected void before(Call param) {
                    Display display = (Display) param.args[0];
                    if (display == null || display.getDisplayId() != Display.DEFAULT_DISPLAY) {
                        return;
                    }
                    observeSettings((Context) Reflect.getObjectField(param.thisObject, "mContext"));
                    readSettings();
                    Object mode = Reflect.getObjectField(param.thisObject, "mNavigationModeControllerInjector");
                    if (hideGestureLine && Reflect.getBooleanField(mode, "mIsFsgMode")
                        && Reflect.getBooleanField(mode, "mHideGestureLine")) {
                        Reflect.setBooleanField(mode, "mHideGestureLine", false);
                        param.setObjectExtra(RESTORE_INJECTOR, mode);
                    }
                }

                @Override
                protected void after(Call param) {
                    Object mode = param.getObjectExtra(RESTORE_INJECTOR);
                    if (mode != null) {
                        Reflect.setBooleanField(mode, "mHideGestureLine", true);
                    }
                }
            }));
            hooks.add(Hooks.hookMethod(message, new HookCallback() {
                @Override
                protected void before(Call param) {
                    Object mode = Reflect.getObjectField(param.thisObject, "this$0");
                    observeSettings((Context) Reflect.getObjectField(mode, "context"));
                    readSettings();
                    Message msg = (Message) param.args[0];
                    if (msg != null && msg.what == 1 && hideGestureLine
                        && Reflect.getBooleanField(mode, "mIsFsgMode")) {
                        // Only replace the gesture-setting removal; configuration rebuilds still work.
                        param.setObjectExtra(RESTORE_MESSAGE, msg.what);
                        msg.what = 0;
                    }
                }

                @Override
                protected void after(Call param) {
                    Object what = param.getObjectExtra(RESTORE_MESSAGE);
                    if (what != null) {
                        ((Message) param.args[0]).what = (Integer) what;
                    }
                    if (!param.hasThrowable()) {
                        refreshNavigationBar();
                    }
                }
            }));
            hooks.add(Hooks.hookMethod(layout, new HookCallback() {
                @Override
                protected void after(Call param) {
                    if (hideGestureLine && param.getResult() instanceof WindowManager.LayoutParams) {
                        WindowManager.LayoutParams params = (WindowManager.LayoutParams) param.getResult();
                        if (isDefaultNavigationBar(params)) {
                            clearVisualInsets(params);
                        }
                    }
                }
            }));
            HookCallback windowHook = new HookCallback() {
                @Override
                protected void before(Call param) {
                    if (hideGestureLine && param.args[1] instanceof WindowManager.LayoutParams) {
                        WindowManager.LayoutParams params = (WindowManager.LayoutParams) param.args[1];
                        if (isDefaultNavigationBar(params)) {
                            clearVisualInsets(params);
                        }
                    }
                }
            };
            hooks.add(Hooks.findAndHookMethod(windowManager, "addView",
                View.class, ViewGroup.LayoutParams.class, windowHook));
            hooks.add(Hooks.findAndHookMethod(windowManager, "updateViewLayout",
                View.class, ViewGroup.LayoutParams.class, windowHook));
            hooks.add(Hooks.hookMethod(draw, new HookCallback() {
                @Override
                protected void before(Call param) {
                    View view = (View) param.thisObject;
                    Display display = view.getDisplay();
                    if (hideGestureLine && display != null
                        && display.getDisplayId() == Display.DEFAULT_DISPLAY) {
                        param.setResult(null);
                    }
                }
            }));
            hooks.addAll(Hooks.hookAllConstructors(injector, new HookCallback() {
                @Override
                protected void after(Call param) {
                    if (!param.hasThrowable()) {
                        observeSettings((Context) Reflect.getObjectField(param.thisObject, "context"));
                    }
                }
            }));
            hooks.addAll(Hooks.hookAllConstructors(navigationController, new HookCallback() {
                @Override
                protected void after(Call param) {
                    if (!param.hasThrowable()) {
                        controller = param.thisObject;
                        observeSettings((Context) Reflect.getObjectField(controller, "mContext"));
                    }
                }
            }));
            try {
                Class<?> at = Class.forName("android.app.ActivityThread");
                Object app = at.getMethod("currentApplication").invoke(null);
                if (app instanceof Context) {
                    observeSettings((Context) app);
                }
            } catch (Throwable ignored) { }
            log("HyperOS 4 independent gesture-line hiding installed; native rotation policy preserved.");
        } catch (Throwable error) {
            for (Hooks.Registration hook : hooks) {
                hook.unhook();
            }
            hooks.clear();
            throw error;
        }
    }

    private Method findCreateNavigationBar(Class<?> clazz) throws NoSuchMethodException {
        for (Method method : clazz.getDeclaredMethods()) {
            Class<?>[] args = method.getParameterTypes();
            if ("createNavigationBar".equals(method.getName()) && args.length == 3
                && args[0] == Display.class && method.getReturnType() == void.class) {
                return method;
            }
        }
        throw new NoSuchMethodException(clazz.getName() + "#createNavigationBar(Display, ...)");
    }

    private void observeSettings(Context hostContext) {
        if (context != null) {
            return;
        }
        context = hostContext;
        readSettings();
        ContentResolver resolver = context.getContentResolver();
        ContentObserver observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
            @Override
            public void onChange(boolean selfChange) {
                readSettings();
                refreshNavigationBar();
            }
        };
        resolver.registerContentObserver(Settings.Global.getUriFor("hide_gesture_line"), false, observer);
        resolver.registerContentObserver(Settings.Global.getUriFor("force_fsg_nav_bar"), false, observer);
        Hooks.onUnload(() -> {
            try { resolver.unregisterContentObserver(observer); } catch (Throwable ignored) { }
        });
        log("Module gesture-line hiding active=" + hideGestureLine);
    }

    private void readSettings() {
        if (context == null) {
            return;
        }
        ContentResolver resolver = context.getContentResolver();
        // The launcher's native hide setting also changes its quick-switch gesture region.
        // Hide the handle independently so that setting can remain off.
        boolean hidden = Settings.Global.getInt(resolver, "force_fsg_nav_bar", 0) == 1;
        if (hideGestureLine != hidden) {
            hideGestureLine = hidden;
            log("Module gesture-line hiding active=" + hidden);
        }
    }

    private void refreshNavigationBar() {
        if (controller == null) {
            return;
        }
        try {
            SparseArray<?> bars = (SparseArray<?>) Reflect.getObjectField(controller, "mNavigationBars");
            Object bar = bars.get(Display.DEFAULT_DISPLAY);
            if (bar == null) {
                return;
            }
            View view = (View) Reflect.getObjectField(bar, "mView");
            if (view == null || !view.isAttachedToWindow() || view.getDisplay() == null) {
                return;
            }
            // Rebuild from system resources to restore the original insets in button navigation.
            Reflect.callMethod(bar, "repositionNavigationBar", new Class<?>[]{int.class}, view.getDisplay().getRotation());
            int id = view.getResources().getIdentifier("home_handle", "id", "com.android.systemui");
            View handle = id == 0 ? null : view.findViewById(id);
            if (handle != null) {
                handle.invalidate();
            }
        } catch (Throwable error) {
            log("NavigationBar refresh failed: " + error);
        }
    }

    private boolean isDefaultNavigationBar(WindowManager.LayoutParams params) {
        CharSequence title = params.getTitle();
        return params.type == 2019 && title != null && "NavigationBar0".contentEquals(title);
    }

    private void clearVisualInsets(WindowManager.LayoutParams params) {
        try {
            clearVisualProviders(params);
            Object rotations = Reflect.getObjectField(params, "paramsForRotation");
            if (rotations instanceof WindowManager.LayoutParams[]) {
                for (WindowManager.LayoutParams rotated : (WindowManager.LayoutParams[]) rotations) {
                    if (rotated != null) {
                        clearVisualProviders(rotated);
                    }
                }
            }
        } catch (Throwable error) {
            if (!insetErrorLogged) {
                insetErrorLogged = true;
                log("NavigationBar inset update failed: " + error);
            }
        }
    }

    private void clearVisualProviders(WindowManager.LayoutParams params) {
        Object providers = Reflect.getObjectField(params, "providedInsets");
        if (providers == null) {
            return;
        }
        boolean changed = false;
        for (int i = 0; i < Array.getLength(providers); i++) {
            Object provider = Array.get(providers, i);
            if (provider == null) {
                continue;
            }
            int type = (Integer) Reflect.callMethod(provider, "getType");
            if (type == WindowInsets.Type.navigationBars() || type == WindowInsets.Type.tappableElement()) {
                // Preserve provider identities and gesture insets across WindowManager relayouts.
                Reflect.callMethod(provider, "setInsetsSize", new Class<?>[]{Insets.class}, Insets.NONE);
                changed = true;
            }
        }
        if (changed && !insetStateLogged) {
            insetStateLogged = true;
            log("NavigationBar visual insets cleared; gesture inset providers retained.");
        }
    }

    private void log(String message) {
        Hooks.log("[MyHooks/HyperOS4] " + message);
        Log.i("MyHooksHyperOS", message);
    }
}
