package moe.frisk.myhooks.nn;

import android.app.AlarmManager;
import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;

public final class NnAutoPauseHook implements AppHook {
    private static final String KEY = "nn_auto_pause_time";
    private static final long POLL_MS = 5_000L;
    private static final int COUNTDOWN_COLOR = 0xFFFF7800;

    private Handler main;
    private final IdlePausePolicy policy = new IdlePausePolicy();
    private final Runnable tick = () -> check(false);
    private final Runnable uiTick = () -> updateCountdownUi(false);
    private final AlarmManager.OnAlarmListener alarm = () -> {
        alarmAt = -1;
        check(false);
    };
    private NnHost host;
    private Object observedRepository;
    private Context context;
    private AlarmManager alarms;
    private WeakReference<TextView> statusView;
    private CharSequence baseStatusText;
    private boolean mineTimingShown;
    private long alarmAt = -1;
    private boolean attempted;
    private boolean errorLogged;
    private IdlePausePolicy.TimingState lastState;
    private boolean wasAccelerating;

    @Override public String getKey() { return KEY; }
    @Override public String getTitle() { return "自动暂停计时"; }
    @Override public String getDescription() {
        return "确认停止加速时同时暂停计时；计时开启且连续 3 分钟未加速时自动暂停，开始倒计时和暂停时弹出提示，并在“我的”页显示倒计时。"
            + "适配 3.0.1；活动时长等不可暂停时长沿用应用规则。";
    }
    @Override public String[] getTargetPackages() { return new String[]{NnHook.PACKAGE}; }

    @Override public void onPackageLoaded(HostPackage pkg) {
        if (!NnHook.PACKAGE.equals(pkg.processName)) return;
        log("Waiting for unpacked application");
        NnHook.whenUnpacked(pkg, this::install);
    }

    private void install(Application app) {
        if (attempted) return;
        attempted = true;
        List<Hooks.Registration> handles = new ArrayList<>();
        try {
            NnHost bindings = new NnHost(app.getClassLoader());
            main = new Handler(Looper.getMainLooper());
            HookCallback stopped = new HookCallback() {
                @Override protected void after(Call call) {
                    if (!call.hasThrowable()) {
                        log("Stop acceleration confirmed");
                        main.post(() -> check(true));
                    }
                }
            };
            handles.add(Hooks.hookMethod(bindings.stopConfirmed, stopped));
            handles.add(Hooks.findAndHookMethod(bindings.transitClass, "L", bindings.activityClass, stopped));
            HookCallback accelerationChanged = new HookCallback() {
                @Override protected void after(Call call) {
                    if (call.hasThrowable() || NnHost.isSuspended(call.getResult())) return;
                    main.post(() -> {
                        if (wasAccelerating) policy.resetIdle();
                        check(false);
                    });
                }
            };
            HookCallback accelerationStarted = new HookCallback() {
                @Override protected void after(Call call) {
                    if (call.hasThrowable() || NnHost.isSuspended(call.getResult())) return;
                    main.post(() -> {
                        policy.accelerationStarted();
                        check(false);
                    });
                }
            };
            handles.add(Hooks.hookMethod(bindings.mobileStarted, accelerationStarted));
            handles.add(Hooks.hookMethod(bindings.mobileStopped, accelerationChanged));
            handles.add(Hooks.findAndHookMethod(bindings.transitClass, "o", accelerationStarted));
            handles.add(Hooks.findAndHookMethod(bindings.transitClass, "I", accelerationChanged));
            handles.add(Hooks.findAndHookMethod(bindings.mineFragmentClass, "l0", new HookCallback() {
                @Override protected void after(Call call) {
                    if (call.hasThrowable()) return;
                    TextView view = mineStatusView(bindings, call.thisObject);
                    if (view == null) return;
                    statusView = new WeakReference<>(view);
                    baseStatusText = view.getText();
                    mineTimingShown = true;
                    updateCountdownUi(true);
                }
            }));
            handles.add(Hooks.findAndHookMethod(bindings.mineFragmentClass, "m0", new HookCallback() {
                @Override protected void after(Call call) {
                    if (call.hasThrowable()) return;
                    TextView view = mineStatusView(bindings, call.thisObject);
                    if (view != null) statusView = new WeakReference<>(view);
                    baseStatusText = null;
                    mineTimingShown = false;
                    main.removeCallbacks(uiTick);
                }
            }));
            handles.add(Hooks.findAndHookMethod(bindings.mineFragmentClass, "onResume", new HookCallback() {
                @Override protected void after(Call call) {
                    if (call.hasThrowable()) return;
                    TextView view = mineStatusView(bindings, call.thisObject);
                    if (view != null) statusView = new WeakReference<>(view);
                    updateCountdownUi(true);
                }
            }));
            handles.add(Hooks.findAndHookMethod(bindings.baseFragmentClass, "onHiddenChanged", boolean.class,
                new HookCallback() {
                    @Override protected void after(Call call) {
                        if (call.hasThrowable() || !bindings.mineFragmentClass.isInstance(call.thisObject)) return;
                        if (Boolean.TRUE.equals(call.args[0])) {
                            main.removeCallbacks(uiTick);
                        } else {
                            TextView view = mineStatusView(bindings, call.thisObject);
                            if (view != null) statusView = new WeakReference<>(view);
                            updateCountdownUi(true);
                        }
                    }
                }));
            handles.add(Hooks.findAndHookMethod(bindings.baseFragmentClass, "onDestroyView", new HookCallback() {
                @Override protected void before(Call call) {
                    if (!bindings.mineFragmentClass.isInstance(call.thisObject)) return;
                    main.removeCallbacks(uiTick);
                    statusView = null;
                    baseStatusText = null;
                    mineTimingShown = false;
                }
            }));
            context = app;
            alarms = app.getSystemService(AlarmManager.class);
            host = bindings;
            main.post(tick);
            log("Installed for 3.0.1 (701)");
        } catch (Throwable failure) {
            for (Hooks.Registration handle : handles) handle.unhook();
            log("Install failed: " + failure);
        }
    }

    private void check(boolean stoppedByUser) {
        if (host == null) return;
        main.removeCallbacks(tick);
        try {
            long now = SystemClock.elapsedRealtime();
            Object repository = host.repository();
            if (repository != null && repository != observedRepository) {
                host.observe(repository, () -> main.post(tick));
                observedRepository = repository;
            }
            IdlePausePolicy.TimingState state = !NnHook.isFeatureEnabled(KEY)
                ? IdlePausePolicy.TimingState.NOT_TIMING
                : host.timingState(repository);
            boolean accelerating = state != IdlePausePolicy.TimingState.NOT_TIMING && host.isAccelerating();
            if (state != lastState || accelerating != wasAccelerating) {
                log("State: timing=" + state + ", accelerating=" + accelerating);
                lastState = state;
                wasAccelerating = accelerating;
            }
            if (policy.update(now, state, accelerating, stoppedByUser)) {
                log(stoppedByUser || policy.isStopRequested()
                    ? "Pause requested after stop confirmation"
                    : "Pause requested after 180s idle");
                try {
                    host.pause(repository, result -> main.post(() -> completed(result)));
                } catch (Throwable failure) {
                    completed(null);
                    log("Pause invocation failed: " + failure.getClass().getSimpleName());
                }
            } else if (policy.consumeIdleStartNotification()) {
                log("Idle countdown started (180s)");
                Toast.makeText(context, "MyHooks：已开始计时，3 分钟未加速将自动暂停", Toast.LENGTH_SHORT).show();
            }
            scheduleAlarm(policy.deadline(now));
            updateCountdownUi(false);
            errorLogged = false;
        } catch (Throwable failure) {
            policy.resetIdle();
            scheduleAlarm(-1);
            updateCountdownUi(false);
            if (!errorLogged) {
                log("State check failed: " + failure);
                errorLogged = true;
            }
        } finally {
            main.removeCallbacks(tick);
            main.postDelayed(tick, POLL_MS);
        }
    }

    private void completed(Object result) {
        policy.completed(SystemClock.elapsedRealtime());
        boolean success = false;
        try {
            success = NnHost.isSuccess(result);
        } catch (Throwable failure) {
            log("Cannot read pause result: " + failure.getClass().getSimpleName());
        }
        log(success ? "Time paused successfully" : "Pause failed; will retry while idle");
        Toast.makeText(context, success ? "MyHooks：已暂停计时" : "MyHooks：暂停计时失败，将在未加速时重试",
            Toast.LENGTH_SHORT).show();
        check(false);
    }

    private void scheduleAlarm(long deadline) {
        if (alarms == null || alarmAt == deadline) return;
        if (alarmAt >= 0) alarms.cancel(alarm);
        alarmAt = -1;
        if (deadline < 0) return;
        try {
            alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, "MyHooks.NnIdle", alarm, main);
            alarmAt = deadline;
        } catch (SecurityException ignored) {
            // The main-loop check still works if exact alarms are unavailable.
        }
    }

    private static TextView mineStatusView(NnHost bindings, Object fragment) {
        Object view = bindings.mineStatusView(fragment);
        return view instanceof TextView ? (TextView) view : null;
    }

    private void updateCountdownUi(boolean deferIfHidden) {
        if (main == null) return;
        main.removeCallbacks(uiTick);
        if (!mineTimingShown || baseStatusText == null) return;
        TextView view = statusView != null ? statusView.get() : null;
        if (view == null || !view.isAttachedToWindow()) return;

        long now = SystemClock.elapsedRealtime();
        String suffix = null;
        long nextDelay = -1;
        if (NnHook.isFeatureEnabled(KEY)) {
            if (policy.isInFlight()) {
                suffix = " · 正在自动暂停";
            } else {
                long retryMs = policy.remainingRetryMs(now);
                long idleMs = policy.remainingIdleMs(now);
                if (retryMs > 0) {
                    suffix = " · " + formatCountdown(retryMs) + "后重试暂停";
                    nextDelay = nextTickDelay(retryMs);
                } else if (idleMs > 0) {
                    suffix = " · " + formatCountdown(idleMs) + "后自动暂停";
                    nextDelay = nextTickDelay(idleMs);
                } else if (idleMs == 0) {
                    suffix = " · 即将自动暂停";
                }
            }
        }

        if (suffix == null) {
            view.setText(baseStatusText);
            return;
        }
        SpannableStringBuilder text = new SpannableStringBuilder(baseStatusText);
        int start = text.length();
        text.append(suffix);
        text.setSpan(new ForegroundColorSpan(COUNTDOWN_COLOR), start, text.length(),
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(text);
        if (nextDelay > 0) {
            if (view.isShown()) {
                main.postDelayed(uiTick, nextDelay);
            } else if (deferIfHidden) {
                view.post(uiTick);
            }
        }
    }

    private static long nextTickDelay(long remainingMs) {
        long mod = remainingMs % 1_000L;
        return Math.max(50L, mod == 0 ? 1_000L : mod);
    }

    private static String formatCountdown(long remainingMs) {
        long totalSeconds = (remainingMs + 999L) / 1_000L;
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }

    private static void log(String message) { NnHook.log(message); }
}
