package moe.frisk.myhooks.youtube;

import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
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
            XposedBridge.hookMethod(ready, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                    if (param.args[0] == null) return;
                    Object result = get.invoke(param.args[0]);
                    Bitmap bitmap = result instanceof Bitmap ? (Bitmap) result :
                        result instanceof BitmapDrawable ? ((BitmapDrawable) result).getBitmap() : null;
                    if (bitmap == null) return;
                    Object lock = getLock.invoke(param.thisObject);
                    Object model = null;
                    for (Field f : objects) {
                        Object value = f.get(param.thisObject);
                        if (value == null || value == lock) continue;
                        if (model != null) { model = null; break; }
                        model = value;
                    }
                    List<String> urls = modelUrls(model);
                    if (urls.isEmpty()) requests.remove(bitmap);
                    else requests.put(bitmap, new Request(urls, bitmap));
                }
            });
        } catch (Exception | LinkageError error) {
            XposedBridge.log("[MyHooks/youtube] Glide image sources unavailable: " + error);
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
        Class<?> known = XposedHelpers.findClassIfExists("fvq", loader);
        Class<?> resource = XposedHelpers.findClassIfExists("fnw", loader);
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
