package moe.frisk.myhooks.youtube;

import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.lang.ref.WeakReference;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.util.AndroidUi;

public final class YouTubeImageSaveHook implements AppHook {
    private static final String PACKAGE = "com.google.android.youtube";
    private static final String GESTURE = "myhooks.youtube.imagePress";

    @Override public String getKey() { return "youtube_save_image"; }
    @Override public String getTitle() { return "YouTube 长按保存图片"; }
    @Override public String getDescription() {
        return "长按帖子配图、封面或头像，优先保存高清源图到 Pictures/YouTube。";
    }
    @Override public String[] getTargetPackages() { return new String[]{PACKAGE}; }

    @Override public void onPackageLoaded(XC_LoadPackage.LoadPackageParam app) {
        if (!PACKAGE.equals(app.processName)) return;
        ClassLoader loader = app.classLoader;
        GlideImageSources.install(loader);
        LithoMounts litho = LithoMounts.resolve(loader);
        XposedHelpers.findAndHookMethod("com.android.internal.policy.DecorView", loader,
            "dispatchTouchEvent", MotionEvent.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    View decor = (View) param.thisObject;
                    Press press = (Press) XposedHelpers.getAdditionalInstanceField(decor, GESTURE);
                    if (press == null) {
                        press = new Press(decor, litho);
                        XposedHelpers.setAdditionalInstanceField(decor, GESTURE, press);
                    }
                    if (press.onTouch(decor, (MotionEvent) param.args[0])) param.setResult(true);
                }
            });
    }

    private static final class Press implements Runnable {
        final WeakReference<View> window;
        final LithoMounts litho;
        final int slop;
        float x, y;
        long downTime;
        boolean pending, consumed, sendingCancel;

        Press(View decor, LithoMounts litho) {
            this.window = new WeakReference<>(decor);
            this.litho = litho;
            slop = ViewConfiguration.get(decor.getContext()).getScaledTouchSlop();
        }

        boolean onTouch(View decor, MotionEvent event) {
            if (sendingCancel) return false;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                reset(decor);
                consumed = false;
                if (event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER) {
                    x = event.getX();
                    y = event.getY();
                    downTime = event.getDownTime();
                    pending = true;
                    decor.getHandler().postAtTime(this, downTime + ViewConfiguration.getLongPressTimeout());
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                boolean handled = consumed;
                reset(decor);
                consumed = false;
                return handled;
            } else if (pending && (event.getPointerCount() != 1 || moved(event.getX(), event.getY()))) {
                reset(decor);
            } else if (pending && action == MotionEvent.ACTION_MOVE) {
                for (int i = 0; i < event.getHistorySize(); i++) {
                    if (moved(event.getHistoricalX(i), event.getHistoricalY(i))) {
                        reset(decor);
                        break;
                    }
                }
            }
            return consumed;
        }

        private boolean moved(float px, float py) {
            return Math.hypot(px - x, py - y) > slop;
        }

        private void reset(View decor) {
            if (pending) decor.removeCallbacks(this);
            pending = false;
        }

        @Override public void run() {
            pending = false;
            View decor = window.get();
            if (decor == null || !decor.isAttachedToWindow() || !decor.hasWindowFocus()) return;
            try {
                Bitmap image = new ImageHitTest(litho).find(decor, x, y);
                if (image == null) return;
                // YouTube can return a mutable bitmap to its pool as soon as the gesture is cancelled.
                List<String> urls = GlideImageSources.urls(image);
                Bitmap snapshot = image.copy(Bitmap.Config.ARGB_8888, false);
                if (snapshot == null) throw new IllegalStateException("Bitmap copy failed");
                MotionEvent cancel = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(),
                    MotionEvent.ACTION_CANCEL, x, y, 0);
                sendingCancel = true;
                try {
                    decor.dispatchTouchEvent(cancel);
                } finally {
                    sendingCancel = false;
                    cancel.recycle();
                }
                consumed = true;
                decor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                ImageStore.save(decor.getContext().getApplicationContext(), snapshot, urls);
            } catch (RuntimeException | OutOfMemoryError error) {
                XposedBridge.log(error);
                AndroidUi.toast(decor.getContext(), "无法读取这张图片");
            }
        }
    }
}
