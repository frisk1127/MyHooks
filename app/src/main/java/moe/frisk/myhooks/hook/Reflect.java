package moe.frisk.myhooks.hook;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

public final class Reflect {
    private Reflect() {}
    private static final Class<?>[] NO_TYPES = {};
    private static final Map<Object, Map<String, Object>> attached = new WeakHashMap<>();
    private static final Map<Class<?>, Members> members = new ConcurrentHashMap<>();
    private static final class Members {
        final Map<String, Field> fields = new ConcurrentHashMap<>();
        final Map<String, Method> methods = new ConcurrentHashMap<>();
    }

    public static Class<?> findClassIfExists(String name, ClassLoader loader) {
        try { return Class.forName(name, false, loader); }
        catch (ClassNotFoundException e) { return null; }
    }

    public static Class<?> findClass(String name, ClassLoader loader) {
        try { return Class.forName(name, false, loader); }
        catch (ClassNotFoundException e) { throw new IllegalArgumentException(name, e); }
    }

    public static Field findField(Class<?> type, String name) {
        return members.computeIfAbsent(type, ignored -> new Members()).fields.computeIfAbsent(name, key -> {
            for (Class<?> c = type; c != null; c = c.getSuperclass()) {
                try {
                    Field f = c.getDeclaredField(key);
                    f.setAccessible(true);
                    return f;
                } catch (NoSuchFieldException ignored) {}
            }
            throw new IllegalArgumentException(type.getName() + "#" + key);
        });
    }

    public static Method findMethodExact(Class<?> type, String name, Class<?>... params) {
        try {
            Method m = type.getDeclaredMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException e) { throw new IllegalArgumentException(type.getName() + "#" + name, e); }
    }

    public static Object getObjectField(Object target, String name) {
        try { return findField(target.getClass(), name).get(target); }
        catch (IllegalAccessException e) { throw new IllegalStateException(e); }
    }
    public static boolean getBooleanField(Object o, String name) { return (boolean) getObjectField(o, name); }
    public static int getIntField(Object o, String name) { return (int) getObjectField(o, name); }

    public static void setObjectField(Object target, String name, Object value) {
        try { findField(target.getClass(), name).set(target, value); }
        catch (IllegalAccessException e) { throw new IllegalStateException(e); }
    }
    public static void setBooleanField(Object o, String name, boolean value) { setObjectField(o, name, value); }

    public static Object callMethod(Object target, String name) { return callMethod(target, name, NO_TYPES); }
    public static Object callMethod(Object target, String name, Class<?>[] types, Object... args) {
        Class<?> type = target.getClass();
        String key = types.length == 0 ? name : name + Arrays.toString(types);
        Method m = members.computeIfAbsent(type, ignored -> new Members()).methods.computeIfAbsent(key, unused -> {
            for (Class<?> c = type; c != null; c = c.getSuperclass()) {
                try {
                    Method found = c.getDeclaredMethod(name, types);
                    found.setAccessible(true);
                    return found;
                } catch (NoSuchMethodException ignored) {}
            }
            try { return type.getMethod(name, types); }
            catch (NoSuchMethodException e) { throw new IllegalArgumentException(type.getName() + "#" + name, e); }
        });
        try { return m.invoke(target, args); }
        catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    public static synchronized Object getAdditionalInstanceField(Object o, String key) {
        Map<String, Object> fields = attached.get(o);
        return fields == null ? null : fields.get(key);
    }
    public static synchronized void setAdditionalInstanceField(Object o, String key, Object value) {
        attached.computeIfAbsent(o, unused -> new HashMap<>()).put(key, value);
    }
    public static synchronized void removeAdditionalInstanceField(Object o, String key) {
        Map<String, Object> fields = attached.get(o);
        if (fields != null) fields.remove(key);
    }
}
