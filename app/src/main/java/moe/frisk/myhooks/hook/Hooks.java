package moe.frisk.myhooks.hook;

import android.content.SharedPreferences;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import io.github.libxposed.api.XposedInterface;

public final class Hooks {
    private static XposedInterface framework;
    private static final CopyOnWriteArrayList<Runnable> unloadCallbacks = new CopyOnWriteArrayList<>();
    private Hooks() {}

    public interface Registration { void unhook(); }
    public static void initialize(XposedInterface api) { framework = api; }
    public static void onUnload(Runnable callback) {
        if (callback != null) unloadCallbacks.add(callback);
    }
    public static void runUnloadCallbacks() {
        for (Runnable r : unloadCallbacks) {
            try {
                r.run();
            } catch (Throwable ignored) { }
        }
        unloadCallbacks.clear();
    }
    public static boolean isEnabled(String key) {
        return preferences().getBoolean(key, true);
    }
    public static SharedPreferences preferences() {
        return framework.getRemotePreferences(moe.frisk.myhooks.HookPreferences.PREFS_NAME);
    }
    public static void log(String text) { framework.log(Log.INFO, "MyHooks", text); }
    public static void log(Throwable error) { framework.log(Log.ERROR, "MyHooks", "Hook callback failed", error); }

    public static Registration hookMethod(Executable method, HookCallback callback) {
        return framework.hook(method).intercept(callback::intercept)::unhook;
    }

    private static Class<?>[] signature(Object[] parameters) {
        return Arrays.copyOf(parameters, parameters.length - 1, Class[].class);
    }

    public static Registration findAndHookMethod(Class<?> type, String name, Object... parameters) {
        Method method = Reflect.findMethodExact(type, name, signature(parameters));
        return hookMethod(method, (HookCallback) parameters[parameters.length - 1]);
    }

    public static Registration findAndHookMethod(String type, ClassLoader loader, String name, Object... parameters) {
        return findAndHookMethod(Reflect.findClass(type, loader), name, parameters);
    }

    public static Registration findAndHookConstructor(Class<?> type, Object... parameters) {
        try {
            Constructor<?> constructor = type.getDeclaredConstructor(signature(parameters));
            return hookMethod(constructor, (HookCallback) parameters[parameters.length - 1]);
        } catch (NoSuchMethodException error) {
            throw new IllegalArgumentException(type.getName(), error);
        }
    }

    public static List<Registration> hookAllConstructors(Class<?> type, HookCallback callback) {
        List<Registration> handles = new ArrayList<>();
        try {
            for (Constructor<?> c : type.getDeclaredConstructors()) handles.add(hookMethod(c, callback));
        } catch (RuntimeException | Error failure) {
            for (Registration handle : handles) handle.unhook();
            throw failure;
        }
        return handles;
    }

    public static void hookAllMethods(Class<?> type, String name, HookCallback callback) {
        for (Method m : type.getDeclaredMethods()) {
            if (m.getName().equals(name)) hookMethod(m, callback);
        }
    }
}
