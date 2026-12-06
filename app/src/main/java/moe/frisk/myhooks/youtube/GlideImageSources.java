package moe.frisk.myhooks.youtube;

import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.Reflect;
import moe.frisk.myhooks.dexkit.DexKitHost;
import moe.frisk.myhooks.dexkit.DexKitMethodLocator;
import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;
import org.luckypray.dexkit.result.MethodDataList;

final class GlideImageSources {
    private static final class Request {
        final List<String> urls;
        final int generation;
        Request(List<String> urls, Bitmap bitmap) {
            this.urls = urls;
            generation = bitmap.getGenerationId();
        }
    }

    private static final Map<Bitmap, Request> requests = Collections.synchronizedMap(new WeakHashMap<>());

    private static final Map<Object, List<String>> animations = Collections.synchronizedMap(new WeakHashMap<>());

    // Different drawable instances can display the same decoded frame sequence.
    static Object frameSequence(Drawable drawable) {
        if (!"android.support.rastermill.FrameSequenceDrawable".equals(drawable.getClass().getName())) return null;
        try {
            return Reflect.getObjectField(drawable, "mFrameSequence");
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    static List<String> animationUrls(Object sequence) {
        List<String> urls = animations.get(sequence);
        return urls == null ? Collections.emptyList() : urls;
    }

    static void install(ClassLoader loader) {
        try {
            Method ready = findReady(loader);
            Class<?> request = ready.getDeclaringClass();
            Method get = objectGetter(ready.getParameterTypes()[0]);
            Method getLock = objectGetter(request);
            ArrayList<Field> objects = new ArrayList<>();
            for (Field f : request.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) && f.getType() == Object.class) {
                    f.setAccessible(true);
                    objects.add(f);
                }
            }
            Hooks.hookMethod(ready, new HookCallback() {
                @Override protected void before(Call param) throws Throwable {
                    if (param.args[0] == null) return;
                    Object result = get.invoke(param.args[0]);
                    Bitmap bitmap = result instanceof Bitmap ? (Bitmap) result :
                        result instanceof BitmapDrawable ? ((BitmapDrawable) result).getBitmap() : null;
                    Object sequence = bitmap == null && result instanceof Drawable ? frameSequence((Drawable) result) : null;
                    if (bitmap == null && sequence == null) return;
                    Object lock = getLock.invoke(param.thisObject);
                    Object model = null;
                    for (Field f : objects) {
                        Object value = f.get(param.thisObject);
                        if (value == null || value == lock) continue;
                        if (model != null) { model = null; break; }
                        model = value;
                    }
                    List<String> urls = modelUrls(model);
                    if (sequence != null) {
                        if (urls.isEmpty()) animations.remove(sequence);
                        else animations.put(sequence, urls);
                    } else if (urls.isEmpty()) {
                        requests.remove(bitmap);
                    } else {
                        requests.put(bitmap, new Request(urls, bitmap));
                    }
                }
            });
        } catch (Exception | LinkageError error) {
            Hooks.log("[MyHooks/youtube] Glide image sources unavailable: " + error);
        }
    }

    private static Method objectGetter(Class<?> type) throws NoSuchMethodException {
        Method match = null;
        for (Method m : type.getDeclaredMethods()) {
            if (m.getReturnType() != Object.class || m.getParameterTypes().length != 0
                || Modifier.isStatic(m.getModifiers())) continue;
            if (match != null) throw new NoSuchMethodException(type.getName() + ": ambiguous getter");
            match = m;
        }
        if (match == null) throw new NoSuchMethodException(type.getName());
        match.setAccessible(true);
        return match;
    }

    private static Method findReady(ClassLoader loader) throws Exception {
        Class<?> known = Reflect.findClassIfExists("fvq", loader);
        Class<?> resource = Reflect.findClassIfExists("fnw", loader);
        if (known != null && resource != null) {
            try { return known.getDeclaredMethod("g", resource, int.class); }
            catch (NoSuchMethodException ignored) { }
        }
        return DexKitHost.requireMethod(loader, "youtube", new DexKitMethodLocator() {
            @Override public String getCacheKey() { return "glide_resource_ready"; }
            @Override public MethodData find(DexKitBridge bridge) {
                MethodDataList hits = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                    .returnType("void").usingStrings("Expected to receive a Resource<R> with an object of ")));
                return hits.size() == 1 ? hits.get(0) : null;
            }
        });
    }

    static List<String> urls(Bitmap bitmap) {
        Request request = requests.get(bitmap);
        return request != null && request.generation == bitmap.getGenerationId()
            ? request.urls : Collections.emptyList();
    }

    private static List<String> modelUrls(Object model) {
        if (model == null) return Collections.emptyList();
        if (model instanceof Uri || model instanceof String) {
            String url = model.toString();
            return ImageDownload.isImageUrl(url) ? Collections.singletonList(url) : Collections.emptyList();
        }
        if (model.getClass().getClassLoader() == Bitmap.class.getClassLoader()) return Collections.emptyList();
        ArrayList<String> urls = new ArrayList<>();
        try {
            if ("com.google.android.libraries.glide.fife.ProvidedFifeUrl".equals(model.getClass().getName())) {
                addUrlFields(model, urls);
            } else {
                // YouTube also passes a thumbnail proto containing a list of variants of one image.
                for (Field f : model.getClass().getFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || !List.class.isAssignableFrom(f.getType())) continue;
                    List<?> variants = (List<?>) f.get(model);
                    if (variants == null) continue;
                    for (Object item : variants) {
                        if (item != null) addUrlFields(item, urls);
                    }
                }
            }
        } catch (IllegalAccessException | RuntimeException ignored) { }
        return urls;
    }

    private static void addUrlFields(Object item, List<String> urls) throws IllegalAccessException {
        for (Field f : item.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType() != String.class) continue;
            f.setAccessible(true);
            String value = (String) f.get(item);
            if (ImageDownload.isImageUrl(value) && !urls.contains(value)) urls.add(value);
        }
    }
}
