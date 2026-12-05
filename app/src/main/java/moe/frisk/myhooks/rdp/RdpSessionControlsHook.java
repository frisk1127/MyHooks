package moe.frisk.myhooks.rdp;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;

import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.Reflect;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.AppHook;

public final class RdpSessionControlsHook implements AppHook {

    private static final String LOG_TAG = "MyHooksRdp";
    private static final String B_BAR_CLASS = "com.microsoft.a3rdc.desktop.view.BBar";
    private static final String LEGACY_SESSION_ACTIVITY_CLASS =
        "com.microsoft.a3rdc.ui.activities.LegacySessionActivity";

    private static final String FIELD_REVEAL_UNTIL = "myhooks_rdp_reveal_until";
    private static final String FIELD_HIDE_RUNNABLE = "myhooks_rdp_hide_runnable";
    private static final String FIELD_TOOLBAR_GESTURE = "myhooks_rdp_toolbar_gesture";
    private static final long REVEAL_DURATION_MS = 10000L;

    private Class<?> bBarClass;
    private Class<?> sessionActivityClass;

    @Override
    public String getKey() {
        return "rdp_session_controls";
    }

    @Override
    public String getTitle() {
        return "会话控件增强";
    }

    @Override
    public String getDescription() {
        return "默认隐藏会话悬浮栏；三指轻触可临时呼出，长按音量减可直接切换原生键盘。";
    }

    @Override
    public String[] getTargetPackages() {
        return new String[]{RdpHook.TARGET_PACKAGE};
    }

    @Override
    public void onPackageLoaded(HostPackage lpparam) throws NoSuchMethodException {
        bBarClass = Reflect.findClassIfExists(B_BAR_CLASS, lpparam.classLoader);
        sessionActivityClass = Reflect.findClassIfExists(
            LEGACY_SESSION_ACTIVITY_CLASS,
            lpparam.classLoader
        );
        if (bBarClass == null || sessionActivityClass == null) {
            log("Unsupported RDP version: required session classes were not found.");
            return;
        }

        Hooks.findAndHookMethod(bBarClass, "onAttachedToWindow", new HookCallback() {
            @Override protected void after(Call param) {
                hideBar((View) param.thisObject);
            }
        });
        hookBarVisibility();
        hookRevealGesture();
        hookKeyboardShortcut();
        hookKeyboardButton();
        log("Session controls hooks installed.");
    }

    private void hookBarVisibility() {
        Hooks.findAndHookMethod(
            View.class,
            "setVisibility",
            int.class,
            new HookCallback() {
                @Override
                protected void before(Call param) {
                    if (!bBarClass.isInstance(param.thisObject)) {
                        return;
                    }
                    int visibility = (Integer) param.args[0];
                    if (visibility == View.VISIBLE && !isTemporarilyRevealed((View) param.thisObject)) {
                        param.args[0] = View.GONE;
                    }
                }
            }
        );
    }

    private void hookRevealGesture() throws NoSuchMethodException {
        Hooks.hookMethod(
            sessionActivityClass.getMethod("dispatchTouchEvent", MotionEvent.class),
            new HookCallback() {
                @Override
                protected void before(Call param) {
                    if (!sessionActivityClass.isInstance(param.thisObject)) {
                        return;
                    }
                    MotionEvent event = (MotionEvent) param.args[0];
                    Activity activity = (Activity) param.thisObject;
                    int action = event.getActionMasked();
                    if (action == MotionEvent.ACTION_DOWN) {
                        Reflect.removeAdditionalInstanceField(activity, FIELD_TOOLBAR_GESTURE);
                        return;
                    }
                    if (Reflect.getAdditionalInstanceField(activity, FIELD_TOOLBAR_GESTURE) != null) {
                        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                            Reflect.removeAdditionalInstanceField(activity, FIELD_TOOLBAR_GESTURE);
                        }
                        param.setResult(true);
                        return;
                    }
                    if (action != MotionEvent.ACTION_POINTER_DOWN || event.getPointerCount() != 3) return;
                    View bar = findView(activity, "bbar");
                    if (bar == null) return;
                    toggleBar(bar);
                    Reflect.setAdditionalInstanceField(activity, FIELD_TOOLBAR_GESTURE, true);
                    // End the two-finger stream already delivered to the remote desktop.
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    param.args[0] = cancel;
                    param.setObjectExtra("rdpCancel", cancel);
                }

                @Override protected void after(Call param) {
                    if (((MotionEvent) param.args[0]).getActionMasked() != MotionEvent.ACTION_CANCEL) return;
                    MotionEvent cancel = (MotionEvent) param.getObjectExtra("rdpCancel");
                    if (cancel != null) {
                        cancel.recycle();
                        if (!param.hasThrowable()) param.setResult(true);
                    }
                }
            }
        );
    }

    private void hookKeyboardShortcut() {
        Hooks.findAndHookMethod(
            sessionActivityClass,
            "onKeyDown",
            int.class,
            KeyEvent.class,
            new HookCallback() {
                @Override
                protected void before(Call param) {
                    int keyCode = (Integer) param.args[0];
                    KeyEvent event = (KeyEvent) param.args[1];
                    if (keyCode != KeyEvent.KEYCODE_VOLUME_DOWN || event.getRepeatCount() == 0) {
                        return;
                    }
                    if (event.getRepeatCount() == 1) {
                        toggleKeyboard((Activity) param.thisObject);
                    }
                    param.setResult(true);
                }
            }
        );
    }

    private void hookKeyboardButton() {
        Hooks.findAndHookMethod(
            View.class,
            "performClick",
            new HookCallback() {
                @Override
                protected void after(Call param) {
                    View clickedView = (View) param.thisObject;
                    if (!isNamedView(clickedView, "bbar_keyboard")) {
                        return;
                    }
                    Activity activity = findActivity(clickedView.getContext());
                    if (activity == null || !sessionActivityClass.isInstance(activity)) {
                        return;
                    }
                    View auxKeyboard = findView(activity, "aux_keyboard");
                    if (auxKeyboard != null && auxKeyboard.getVisibility() == View.VISIBLE) {
                        requestIme(activity, 50L, false);
                        requestIme(activity, 250L, false);
                        requestIme(activity, 650L, true);
                    }
                }
            }
        );
    }

    private void toggleBar(View bar) {
        if (bar.getVisibility() == View.VISIBLE && bar.isShown()) {
            hideBar(bar);
            log("Session toolbar hidden by gesture.");
            return;
        }

        long revealUntil = SystemClock.elapsedRealtime() + REVEAL_DURATION_MS;
        Reflect.setAdditionalInstanceField(bar, FIELD_REVEAL_UNTIL, revealUntil);
        bar.setVisibility(View.VISIBLE);
        bar.bringToFront();
        bar.requestLayout();
        scheduleHide(bar);
        log("Session toolbar revealed for 10 seconds.");
    }

    private void toggleKeyboard(Activity activity) {
        View bar = findView(activity, "bbar");
        View keyboardButton = findView(activity, "bbar_keyboard");
        if (bar == null || keyboardButton == null || !keyboardButton.performClick()) {
            log("Keyboard shortcut failed: native keyboard button was not found.");
            return;
        }
        hideBar(bar);
        log("Native keyboard toggled by volume shortcut.");
    }

    @SuppressWarnings("deprecation")
    private void requestIme(final Activity activity, long delayMs, final boolean force) {
        activity.getWindow().getDecorView().postDelayed(new Runnable() {
            @Override
            public void run() {
                View input = findView(activity, "textInput");
                View auxKeyboard = findView(activity, "aux_keyboard");
                if (input == null || auxKeyboard == null
                    || auxKeyboard.getVisibility() != View.VISIBLE) {
                    return;
                }
                if (Build.VERSION.SDK_INT >= 30 && input.getRootWindowInsets() != null
                    && input.getRootWindowInsets().isVisible(WindowInsets.Type.ime())) {
                    return;
                }
                input.setFocusableInTouchMode(true);
                input.requestFocusFromTouch();
                InputMethodManager inputMethodManager =
                    (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
                if (inputMethodManager != null) {
                    inputMethodManager.restartInput(input);
                    inputMethodManager.showSoftInput(
                        input,
                        force ? InputMethodManager.SHOW_FORCED : InputMethodManager.SHOW_IMPLICIT
                    );
                }
                if (Build.VERSION.SDK_INT >= 30
                    && activity.getWindow().getInsetsController() != null) {
                    activity.getWindow().getInsetsController().show(WindowInsets.Type.ime());
                }
            }
        }, delayMs);
    }

    private void scheduleHide(final View bar) {
        Object oldValue = Reflect.getAdditionalInstanceField(bar, FIELD_HIDE_RUNNABLE);
        if (oldValue instanceof Runnable) {
            bar.removeCallbacks((Runnable) oldValue);
        }
        Runnable hideRunnable = new Runnable() {
            @Override
            public void run() {
                hideBar(bar);
                log("Session toolbar auto-hidden.");
            }
        };
        Reflect.setAdditionalInstanceField(bar, FIELD_HIDE_RUNNABLE, hideRunnable);
        bar.postDelayed(hideRunnable, REVEAL_DURATION_MS);
    }

    private boolean isTemporarilyRevealed(View bar) {
        Object value = Reflect.getAdditionalInstanceField(bar, FIELD_REVEAL_UNTIL);
        return value instanceof Long && SystemClock.elapsedRealtime() < (Long) value;
    }

    private View findView(Activity activity, String resourceName) {
        int id = activity.getResources().getIdentifier(resourceName, "id", RdpHook.TARGET_PACKAGE);
        return id == 0 ? null : activity.findViewById(id);
    }

    private boolean isNamedView(View view, String resourceName) {
        int id = view.getResources().getIdentifier(resourceName, "id", RdpHook.TARGET_PACKAGE);
        return id != 0 && view.getId() == id;
    }

    private void hideBar(View bar) {
        Object hideRunnable = Reflect.getAdditionalInstanceField(bar, FIELD_HIDE_RUNNABLE);
        if (hideRunnable instanceof Runnable) {
            bar.removeCallbacks((Runnable) hideRunnable);
            Reflect.removeAdditionalInstanceField(bar, FIELD_HIDE_RUNNABLE);
        }
        Reflect.setAdditionalInstanceField(bar, FIELD_REVEAL_UNTIL, 0L);
        bar.setVisibility(View.GONE);
    }

    private Activity findActivity(Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Activity) {
                return (Activity) current;
            }
            Context base = ((ContextWrapper) current).getBaseContext();
            if (base == current) {
                break;
            }
            current = base;
        }
        return null;
    }

    private static void log(String message) {
        Hooks.log("[" + LOG_TAG + "] " + message);
        Log.i(LOG_TAG, message);
    }
}
