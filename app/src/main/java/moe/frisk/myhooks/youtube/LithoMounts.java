package moe.frisk.myhooks.youtube;

import android.view.View;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import de.robv.android.xposed.XposedBridge;

final class LithoMounts {
    private final Class<?> host;
    private final Method count, itemAt;
    private final Field content;

    private LithoMounts(Class<?> host, Method count, Method itemAt, Field content) {
        this.host = host;
        this.count = count;
        this.itemAt = itemAt;
        this.content = content;
    }

    static LithoMounts resolve(ClassLoader loader) {
        try {
            Class<?> host = Class.forName("com.facebook.litho.ComponentHost", false, loader);
            // The RenderCore Host API survives obfuscation: count(), itemAt(int), MountItem.content.
            Method count = null, itemAt = null;
            for (Method m : host.getSuperclass().getDeclaredMethods()) {
                if (!Modifier.isAbstract(m.getModifiers())) continue;
                Class<?>[] args = m.getParameterTypes();
                if (args.length == 0 && m.getReturnType() == int.class) count = m;
                if (args.length == 1 && args[0] == int.class && !m.getReturnType().isPrimitive()) itemAt = m;
            }
            if (count != null && itemAt != null) {
                for (Field f : itemAt.getReturnType().getDeclaredFields()) {
                    int flags = f.getModifiers();
                    if (f.getType() == Object.class && Modifier.isFinal(flags) && !Modifier.isStatic(flags)) {
                        count.setAccessible(true);
                        itemAt.setAccessible(true);
                        f.setAccessible(true);
                        return new LithoMounts(host, count, itemAt, f);
                    }
                }
            }
            XposedBridge.log("[MyHooks/youtube] Unsupported Litho mount layout");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            XposedBridge.log("[MyHooks/youtube] " + e);
        }
        return null;
    }

    boolean isHost(View view) { return host.isInstance(view); }
    int size(View view) throws ReflectiveOperationException { return (int) count.invoke(view); }
    Object contentAt(View view, int index) throws ReflectiveOperationException {
        return content.get(itemAt.invoke(view, index));
    }
}
