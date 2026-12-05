package moe.frisk.myhooks.hook;
import java.lang.reflect.*;
import java.util.*;
public final class Hooks {
    public interface Registration { void unhook(); }
    public static Registration findAndHookMethod(Class<?> cls, String name, Object... args) {
        return hookMethod(Reflect.findMethodExact(cls, name, Arrays.copyOf(args, args.length - 1, Class[].class)),
            (HookCallback) args[args.length - 1]);
    }
    public static final Map<Member, HookCallback> hooks = new LinkedHashMap<>();
    public static Registration hookMethod(Member method, HookCallback hook) {
        hooks.put(method, hook);
        return () -> hooks.remove(method);
    }
    public static Set<Registration> hookAllConstructors(Class<?> cls, HookCallback hook) {
        Set<Registration> result = new HashSet<>();
        for (Constructor<?> c : cls.getDeclaredConstructors()) result.add(hookMethod(c, hook));
        return result;
    }
    public static void log(String text) {
        System.out.println(text);
    }
}
