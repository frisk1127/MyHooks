package moe.frisk.myhooks.nn;

import android.app.AlarmManager;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;

public final class NnAutoPauseHook implements AppHook {
    private static final String PACKAGE = "com.nn.accelerator.box";
    private static final String KEY = "nn_auto_pause_time";
    private static final long POLL_MS = 5_000L;

    private Handler main;
    private final IdlePausePolicy policy = new IdlePausePolicy();
    private final Runnable tick = () -> check(false);
    private final AlarmManager.OnAlarmListener alarm = () -> {
        alarmAt = -1;
        check(false);
    };
    private NnHost host;
    private Object observedRepository;
    private Context context;
    private AlarmManager alarms;
    private long alarmAt = -1;
    private boolean attempted;
    private boolean errorLogged;
    private boolean hasState;
    private boolean wasTiming;
    private boolean wasAccelerating;

    @Override public String getKey() { return KEY; }
    @Override public String getTitle() { return "雷神加速器自动暂停计时"; }
    @Override public String getDescription() {
        return "确认停止加速时同时暂停计时；计时开启且连续 3 分钟未加速时自动暂停。"
            + "适配 3.0.1；活动时长等不可暂停时长沿用应用规则。";
    }
    @Override public String[] getTargetPackages() { return new String[]{PACKAGE}; }

    @Override public void onPackageLoaded(HostPackage pkg) {
        if (!PACKAGE.equals(pkg.processName)) return;
        log("Waiting for unpacked application");
        // The shell loads the real DEX during Application.attachBaseContext.
        Hooks.findAndHookMethod(Instrumentation.class, "callApplicationOnCreate", Application.class,
            new HookCallback() {
                @Override protected void before(Call call) {
                    Application app = (Application) call.args[0];
                    if (PACKAGE.equals(app.getPackageName())) install(app);
                }
            });
    }

    private void install(Application app) {
        if (attempted) return;
        attempted = true;
        List<Hooks.Registration> handles = new ArrayList<>();
        try {
            if (app.getPackageManager().getPackageInfo(PACKAGE, 0).getLongVersionCode() != 701) {
                log("Unsupported host version; hooks skipped");
                return;
            }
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
                        policy.resetIdle();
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
            boolean timing = Hooks.isEnabled(KEY) && repository != null && host.isTiming(repository);
            boolean accelerating = timing && host.isAccelerating();
            if (!hasState || timing != wasTiming || accelerating != wasAccelerating) {
                log("State: timing=" + timing + ", accelerating=" + accelerating);
                hasState = true;
                wasTiming = timing;
                wasAccelerating = accelerating;
            }
            if (policy.update(now, timing, accelerating, stoppedByUser)) {
                log(stoppedByUser ? "Pause requested after stop confirmation" : "Pause requested after 180s idle");
                try {
                    host.pause(repository, result -> main.post(() -> completed(result)));
                } catch (Throwable failure) {
                    completed(null);
                    log("Pause invocation failed: " + failure.getClass().getSimpleName());
                }
            }
            scheduleAlarm(policy.deadline());
            errorLogged = false;
        } catch (Throwable failure) {
            policy.resetIdle();
            scheduleAlarm(-1);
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

    private static void log(String message) { Hooks.log("[MyHooks/NN] " + message); }
}
