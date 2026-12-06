package moe.frisk.myhooks.youtube;

import android.content.Context;
import android.graphics.Point;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import java.lang.reflect.Method;

import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.Reflect;

final class ShortsSeekPreview implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
    private static final String PREVIEW =
        "com.google.android.apps.youtube.app.extensions.reel.watch.player.ReelScrubbedPreviewView";

    private final View preview;
    private final Method thumb;
    private final int wrapperId;
    private final int clearance;
    private final int[] location = new int[2];
    private final Point playhead = new Point();
    private View bar;

    static void install(ClassLoader loader, Method thumb) {
        Class<?> type = Reflect.findClassIfExists(PREVIEW, loader);
        if (type == null) return;
        Hooks.findAndHookConstructor(type, Context.class, AttributeSet.class, new HookCallback() {
            @Override protected void after(Call call) {
                View preview = (View) call.thisObject;
                preview.addOnAttachStateChangeListener(new ShortsSeekPreview(preview, thumb));
            }
        });
    }

    private ShortsSeekPreview(View preview, Method thumb) {
        this.preview = preview;
        this.thumb = thumb;
        wrapperId = preview.getResources().getIdentifier("reel_time_bar", "id", preview.getContext().getPackageName());
        clearance = Math.round(16 * preview.getResources().getDisplayMetrics().density);
    }

    @Override public void onViewAttachedToWindow(View view) {
        view.getViewTreeObserver().addOnPreDrawListener(this);
    }

    @Override public void onViewDetachedFromWindow(View view) {
        view.getViewTreeObserver().removeOnPreDrawListener(this);
        bar = null;
    }

    @Override public boolean onPreDraw() {
        if (!preview.isShown() || preview.getAlpha() == 0 || preview.getHeight() == 0) return true;
        if (bar == null || !bar.isAttachedToWindow()) {
            bar = null;
            View wrapper = preview.getRootView().findViewById(wrapperId);
            if (!(wrapper instanceof ViewGroup)) return true;
            ViewGroup group = (ViewGroup) wrapper;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (thumb.getDeclaringClass().isInstance(child)) {
                    bar = child;
                    break;
                }
            }
        }
        if (bar == null || bar.getHeight() == 0) return true;
        try {
            thumb.invoke(bar, playhead);
        } catch (ReflectiveOperationException e) {
            preview.getViewTreeObserver().removeOnPreDrawListener(this);
            Hooks.log(e);
            return true;
        }
        // The native thumb is in the wrapper's coordinates; the preview is in the Shorts fragment.
        bar.getLocationInWindow(location);
        int maxBottom = location[1] + playhead.y - bar.getTop() - clearance;
        preview.getLocationInWindow(location);
        int overlap = location[1] + preview.getHeight() - maxBottom;
        if (overlap > 0) preview.setTranslationY(preview.getTranslationY() - overlap);
        return true;
    }
}
