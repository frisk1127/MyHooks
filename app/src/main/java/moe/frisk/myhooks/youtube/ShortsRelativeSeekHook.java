package moe.frisk.myhooks.youtube;

import android.graphics.Point;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.WeakHashMap;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.hook.Reflect;

public final class ShortsRelativeSeekHook implements AppHook {
    private static final String PACKAGE = "com.google.android.youtube";
    private static final String WRAPPER = "com.google.android.apps.youtube.app.common.player.overlay.InlineTimeBarWrapper";

    @Override public String getKey() { return "youtube_shorts_relative_seek"; }
    @Override public String getTitle() { return "Shorts 相对滑动进度条"; }
    @Override public String getDescription() {
        return "在 Shorts 底部进度条左右滑动，从当前播放位置快进或回退。";
    }
    @Override public String[] getTargetPackages() { return new String[]{PACKAGE}; }

    private static final class Drag {
        final float downX;
        final int thumbX;
        final long downTime;
        MotionEvent dispatch;

        Drag(MotionEvent down, int thumbX) {
            this.downX = down.getRawX();
            this.downTime = down.getDownTime();
            this.thumbX = thumbX;
        }
    }

    @Override public void onPackageLoaded(HostPackage host) throws ReflectiveOperationException {
        if (!PACKAGE.equals(host.processName)) return;
        Class<?> wrapper = Reflect.findClass(WRAPPER, host.classLoader);
        for (Field child : wrapper.getDeclaredFields()) {
            Class<?> bar = child.getType();
            if (Modifier.isStatic(child.getModifiers()) || !View.class.isAssignableFrom(bar)) continue;
            Method thumb = findMethod(bar, void.class, Point.class);
            Method pointer = findMethod(bar, Point.class, MotionEvent.class);
            if (thumb != null && pointer != null) {
                install(bar.getDeclaredMethod("onTouchEvent", MotionEvent.class), thumb, pointer, wrapper);
                ShortsSeekPreview.install(host.classLoader, thumb);
                return;
            }
        }
        Hooks.log("[MyHooks/shorts] No compatible native seek bar");
    }

    private static Method findMethod(Class<?> type, Class<?> result, Class<?> argument) {
        for (Class<?> c = type; c != null && c != View.class; c = c.getSuperclass()) {
            Method match = null;
            for (Method m : c.getDeclaredMethods()) {
                if (Modifier.isStatic(m.getModifiers()) || m.getReturnType() != result || m.getParameterCount() != 1
                    || m.getParameterTypes()[0] != argument) continue;
                if (match != null) return null;
                match = m;
            }
            if (match != null) {
                match.setAccessible(true);
                return match;
            }
        }
        return null;
    }

    private static void install(Method touch, Method thumb, Method pointer, Class<?> wrapper) {
        WeakHashMap<View, Drag> drags = new WeakHashMap<>();
        Hooks.hookMethod(touch, new HookCallback() {
            @Override protected void before(Call call) throws ReflectiveOperationException {
                View bar = (View) call.thisObject;
                MotionEvent event = (MotionEvent) call.args[0];
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    drags.remove(bar);
                    if (!wrapper.isInstance(bar.getParent()) || event.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER) return;
                    ViewGroup parent = (ViewGroup) bar.getParent();
                    int id = bar.getResources().getIdentifier("reel_time_bar", "id", PACKAGE);
                    if (id == 0 || parent.getId() != id || !bar.isEnabled() || bar.getWidth() == 0) return;
                    Point playhead = new Point();
                    thumb.invoke(bar, playhead);
                    drags.put(bar, new Drag(event, playhead.x - bar.getLeft()));
                }
                Drag drag = drags.get(bar);
                if (drag != null && drag.downTime == event.getDownTime()) drag.dispatch = event;
            }

            @Override protected void after(Call call) {
                View bar = (View) call.thisObject;
                Drag drag = drags.get(bar);
                if (drag == null) return;
                drag.dispatch = null;
                int action = ((MotionEvent) call.args[0]).getActionMasked();
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) drags.remove(bar);
            }
        });
        Hooks.hookMethod(pointer, new HookCallback() {
            @Override protected void after(Call call) {
                Drag drag = drags.get((View) call.thisObject);
                MotionEvent event = (MotionEvent) call.args[0];
                if (drag == null || drag.dispatch != event || call.hasThrowable()) return;
                // The host also uses this method to hit-test the bar before dispatch. Keep that check in screen coordinates.
                Point local = (Point) call.getResult();
                local.x = drag.thumbX + Math.round(event.getRawX() - drag.downX);
            }
        });
    }
}
