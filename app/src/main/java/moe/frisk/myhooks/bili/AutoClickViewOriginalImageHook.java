package moe.frisk.myhooks.bili;

import android.app.Dialog;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.WeakHashMap;

import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.Reflect;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.AppHook;

public class AutoClickViewOriginalImageHook implements AppHook {

    private static final String TARGET_PACKAGE = "tv.danmaku.bili";
    private static final String DIALOG_CLASS = "androidx.activity.ComponentDialog";
    private static final String TARGET_TEXT = "查看原图";

    private static volatile boolean sHooked = false;
    private static final WeakHashMap<Dialog, Boolean> sWatchingDialogs = new WeakHashMap<>();
    private static final WeakHashMap<Dialog, View> sLastClickedTarget = new WeakHashMap<>();

    @Override
    public String getKey() {
        return "bili_auto_click_view_original";
    }

    @Override
    public String getTitle() {
        return "B 站自动点查看原图";
    }

    @Override
    public String getDescription() {
        return "打开图片弹窗或浏览动态多图时，自动加载当前图片的原图。";
    }

    @Override
    public String[] getTargetPackages() {
        return new String[]{
            TARGET_PACKAGE
        };
    }

    @Override
    public void onPackageLoaded(HostPackage lpparam) throws Throwable {
        if (sHooked) {
            return;
        }
        ClassLoader loader = lpparam.classLoader;
        Class<?> dialogClass = Reflect.findClassIfExists(DIALOG_CLASS, loader);
        if (dialogClass != null) {
            Hooks.findAndHookMethod(dialogClass, "onStart", new HookCallback() {
                @Override protected void after(Call call) {
                    startWatching((Dialog) call.thisObject);
                }
            });
        }
        hookDynamicGallery(loader);
        sHooked = true;
    }

    private static void hookDynamicGallery(ClassLoader loader) throws ReflectiveOperationException {
        String painting = "com.bilibili.bplus.followinglist.page.browser.painting.";
        Class<?> image = Reflect.findClassIfExists("com.bilibili.lib.imageviewer.fragment.ImageFragment", loader);
        Class<?> gallery = Reflect.findClassIfExists(painting + "PaintingGalleryView", loader);
        if (image == null || gallery == null) return;
        Method current = gallery.getMethod("getCurrentFragment");
        Hooks.findAndHookMethod(image, "onViewCreated", View.class, Bundle.class, new HookCallback() {
            @Override protected void after(Call call) {
                if (!call.thisObject.getClass().getName().startsWith(painting)) return;
                View root = (View) call.args[0];
                int id = root.getResources().getIdentifier("view_origin", "id", TARGET_PACKAGE);
                View button = id == 0 ? null : root.findViewById(id);
                if (!(button instanceof TextView)) return;
                OriginalButton watcher = new OriginalButton(button, call.thisObject, current);
                button.addOnAttachStateChangeListener(watcher);
                if (button.isAttachedToWindow()) watcher.onViewAttachedToWindow(button);
            }
        });
        Hooks.log("[MyHooks/bili] Dynamic image viewer hook installed");
    }

    private static final class OriginalButton implements View.OnAttachStateChangeListener,
            ViewTreeObserver.OnPreDrawListener, Runnable {
        private final View button;
        private final Object fragment;
        private final Method currentFragment;
        private final Rect visible = new Rect();
        private View gallery;
        private boolean queued;

        OriginalButton(View button, Object fragment, Method currentFragment) {
            this.button = button;
            this.fragment = fragment;
            this.currentFragment = currentFragment;
        }

        @Override public void onViewAttachedToWindow(View view) {
            for (ViewParent p = view.getParent(); p != null; p = p.getParent()) {
                if (currentFragment.getDeclaringClass().isInstance(p)) {
                    gallery = (View) p;
                    view.getViewTreeObserver().addOnPreDrawListener(this);
                    return;
                }
            }
        }

        @Override public void onViewDetachedFromWindow(View view) {
            if (view.getViewTreeObserver().isAlive()) view.getViewTreeObserver().removeOnPreDrawListener(this);
            view.removeCallbacks(this);
            queued = false;
            gallery = null;
        }

        private boolean ready() {
            if (gallery == null || !button.hasWindowFocus() || !button.isShown() || !button.isEnabled()
                    || !button.hasOnClickListeners() || !button.getGlobalVisibleRect(visible)
                    || visible.width() < button.getWidth()) return false;
            try {
                return currentFragment.invoke(gallery) == fragment;
            } catch (ReflectiveOperationException error) {
                stop();
                Hooks.log(error);
                return false;
            }
        }

        @Override public boolean onPreDraw() {
            if (!queued && ready()) queued = button.post(this);
            return true;
        }

        @Override public void run() {
            queued = false;
            if (ready() && button.performClick()) {
                stop();
                Hooks.log("[MyHooks/bili] Clicked original on current dynamic image");
            }
        }

        private void stop() {
            onViewDetachedFromWindow(button);
            button.removeOnAttachStateChangeListener(this);
        }
    }

    private void startWatching(final Dialog dialog) {
        Window window = dialog.getWindow();
        if (window == null) {
            return;
        }
        final View decorView = window.getDecorView();
        if (decorView == null) {
            return;
        }
        if (Boolean.TRUE.equals(sWatchingDialogs.get(dialog))) {
            scanAndClick(dialog);
            return;
        }
        sWatchingDialogs.put(dialog, Boolean.TRUE);
        decorView.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (dialog.isShowing()) {
                    scanAndClick(dialog);
                } else {
                    sWatchingDialogs.remove(dialog);
                    sLastClickedTarget.remove(dialog);
                }
            }
        });
        scanAndClick(dialog);
    }

    private void scanAndClick(final Dialog dialog) {
        Window window = dialog.getWindow();
        if (window == null || !dialog.isShowing()) {
            sWatchingDialogs.remove(dialog);
            sLastClickedTarget.remove(dialog);
            return;
        }
        final View decorView = window.getDecorView();
        if (decorView == null) {
            sWatchingDialogs.remove(dialog);
            sLastClickedTarget.remove(dialog);
            return;
        }
        decorView.post(new Runnable() {
            @Override
            public void run() {
                if (!dialog.isShowing()) {
                    sWatchingDialogs.remove(dialog);
                    sLastClickedTarget.remove(dialog);
                    return;
                }
                View target = findTargetView(decorView);
                if (target == null) {
                    sLastClickedTarget.remove(dialog);
                    return;
                }
                View lastTarget = sLastClickedTarget.get(dialog);
                if (lastTarget == target) {
                    return;
                }
                sLastClickedTarget.put(dialog, target);
                clickView(target);
            }
        });
    }

    private void clickView(View target) {
        View clickTarget = findClickableTarget(target);
        try {
            boolean clicked = clickTarget.performClick();
            if (!clicked) {
                clicked = clickTarget.callOnClick();
            }
            if (!clicked && clickTarget != target) {
                clicked = target.performClick();
                if (!clicked) {
                    target.callOnClick();
                }
            }
        } catch (Throwable e) {
            Hooks.log("[MyHooks/" + getKey() + "] "
                + android.util.Log.getStackTraceString(e));
        }
    }

    private View findTargetView(View root) {
        if (!root.isShown()) {
            return null;
        }
        if (isTargetTextView(root)) {
            return root;
        }
        if (!(root instanceof ViewGroup)) {
            return null;
        }
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            View found = findTargetView(group.getChildAt(i));
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private boolean isTargetTextView(View view) {
        if (!(view instanceof TextView)) {
            return false;
        }
        CharSequence text = ((TextView) view).getText();
        if (text == null) {
            return false;
        }
        String value = text.toString().trim();
        return value.equals(TARGET_TEXT)
            || value.startsWith(TARGET_TEXT + " ")
            || value.startsWith(TARGET_TEXT + "(")
            || value.startsWith(TARGET_TEXT + "（")
            || value.contains(TARGET_TEXT);
    }

    private View findClickableTarget(View target) {
        View current = target;
        while (current != null) {
            if (current.isClickable() && current.isEnabled()) {
                return current;
            }
            Object parent = current.getParent();
            if (!(parent instanceof View)) {
                break;
            }
            current = (View) parent;
        }
        return target;
    }
}
