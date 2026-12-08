package moe.frisk.myhooks.hook;

import java.lang.reflect.Executable;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Hooks {
    public interface Registration { void unhook(); }
    public static final Map<Executable, HookCallback> hooks = new LinkedHashMap<>();
    public static boolean isEnabled(String key) { return true; }
    public static Registration hookMethod(Executable method, HookCallback hook) {
        hooks.put(method, hook);
        return () -> hooks.remove(method);
    }
    public static void log(String message) { System.out.println(message); }
}
