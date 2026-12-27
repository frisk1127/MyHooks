package moe.frisk.myhooks;

import android.app.Application;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;
import android.util.Log;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import io.github.libxposed.service.HookedTarget;
import io.github.libxposed.service.HotReloadResult;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import moe.frisk.myhooks.extlink.ExternalLinkConfig;
import moe.frisk.myhooks.fullscreen.FullscreenConfig;
import moe.frisk.myhooks.refresh.VideoRefreshConfig;

public final class ModuleApplication extends Application implements XposedServiceHelper.OnServiceListener {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<Runnable> observers = new HashSet<>();
    private final Set<String> inFlight = new HashSet<>();
    private XposedService service;
    private static final String QUEUED = "pending_scope_features";

    @Override public void onCreate() {
        super.onCreate();
        XposedServiceHelper.registerListener(this);
    }

    @Override public void onServiceBind(XposedService connected) {
        main.post(() -> {
            if (service != connected) inFlight.clear();
            service = connected;
            for (Runnable observer : observers) observer.run();
            syncSettings();
            requestQueuedScopes();
        });
    }

    @Override public void onServiceDied(XposedService disconnected) {
        main.post(() -> {
            if (service != disconnected) return;
            service = null;
            inFlight.clear();
            for (Runnable observer : observers) observer.run();
        });
    }

    boolean connected() { return service != null; }
    void observe(Runnable observer) { observers.add(observer); observer.run(); }
    void stopObserving(Runnable observer) { observers.remove(observer); }

    void onSettingsOpened() {
        syncSettings();
        requestQueuedScopes();
    }

    void onSwitchChanged(AppHook hook, boolean enabled) {
        syncSettings();
        Set<String> queued = pending();
        if (enabled && needsScope(hook)) queued.add(hook.getKey());
        else queued.remove(hook.getKey());
        savePending(queued);
        if (service == null && enabled && !queued.isEmpty()) toast(R.string.scope_waiting);
        requestQueuedScopes();
        if (hook.targetsSystemFramework() && !usesLiveContentProvider(hook.getKey())) {
            hotReloadSystemServer(false);
        }
    }

    private static boolean usesLiveContentProvider(String key) {
        return VideoRefreshConfig.KEY.equals(key)
            || FullscreenConfig.KEY.equals(key)
            || ExternalLinkConfig.KEY.equals(key);
    }

    public void hotReloadSystemServer(boolean manual) {
        XposedService connected = service;
        if (connected == null) {
            if (manual) toast(R.string.hot_reload_not_connected);
            return;
        }
        try {
            List<HookedTarget> targets = connected.getRunningTargets();
            HookedTarget systemTarget = null;
            for (HookedTarget target : targets) {
                String proc = target.getProcessName();
                if ("system".equals(proc) || "android".equals(proc) || "system_server".equals(proc)) {
                    systemTarget = target;
                    break;
                }
            }
            if (systemTarget == null) {
                if (manual) toast(R.string.hot_reload_target_missing);
                return;
            }
            connected.hotReloadModule(systemTarget, null, (target, result) -> main.post(() -> {
                if (result == null) return;
                HotReloadResult.Status status = result.status();
                if (status == HotReloadResult.Status.SUCCEEDED) {
                    toast(R.string.hot_reload_succeeded);
                } else if (status != HotReloadResult.Status.IN_PROGRESS) {
                    Log.w("MyHooks", "Hot reload system_server status=" + status + " msg=" + result.message());
                    toast(R.string.hot_reload_failed);
                }
            }));
        } catch (RuntimeException e) {
            Log.w("MyHooks", "Cannot hot reload system_server", e);
            if (manual) toast(R.string.hot_reload_failed);
        }
    }

    public void syncSettings() {
        if (service == null) return;
        try {
            if (!HookPreferences.sync(this, service.getRemotePreferences(HookPreferences.PREFS_NAME))) {
                toast(R.string.scope_sync_error);
            }
        } catch (RuntimeException e) {
            Log.w("MyHooks", "Cannot sync module preferences", e);
            toast(R.string.scope_sync_error);
        }
    }

    private boolean needsScope(AppHook hook) {
        if (!HookPreferences.isHookEnabled(this, hook)) return false;
        if (hook instanceof HookGroup) {
            for (AppHook feature : ((HookGroup) hook).features()) {
                if (HookPreferences.isHookEnabled(this, feature)) return true;
            }
            return false;
        }
        for (AppHook parent : HookRegistry.HOOKS) {
            if (parent instanceof HookGroup && ((HookGroup) parent).features().contains(hook)) {
                return HookPreferences.isHookEnabled(this, parent);
            }
        }
        return true;
    }

    private SharedPreferences queuePrefs() {
        return createDeviceProtectedStorageContext().getSharedPreferences("scope_requests", MODE_PRIVATE);
    }
    private Set<String> pending() {
        return new LinkedHashSet<>(queuePrefs().getStringSet(QUEUED, Collections.emptySet()));
    }
    private void savePending(Set<String> queued) {
        queuePrefs().edit().putStringSet(QUEUED, new LinkedHashSet<>(queued)).apply();
    }

    private void requestQueuedScopes() {
        if (service == null || !getSystemService(UserManager.class).isUserUnlocked()) return;
        Set<String> queued = pending();
        if (queued.isEmpty()) return;

        XposedService connected = service;
        Set<String> missing = new LinkedHashSet<>();
        try {
            Set<String> granted = new HashSet<>(connected.getScope());
            List<AppHook> features = new ArrayList<>(Arrays.asList(HookRegistry.HOOKS));
            for (AppHook parent : HookRegistry.HOOKS) {
                if (parent instanceof HookGroup) features.addAll(((HookGroup) parent).features());
            }
            for (AppHook hook : features) {
                if (!queued.contains(hook.getKey())) continue;
                Set<String> targets = new LinkedHashSet<>();
                List<AppHook> candidates = hook instanceof HookGroup
                    ? ((HookGroup) hook).features() : Collections.singletonList(hook);
                for (AppHook candidate : candidates) {
                    if (!needsScope(candidate)) continue;
                    for (String pkg : candidate.getTargetPackages()) {
                        if (!granted.contains(pkg) && !inFlight.contains(pkg) && installed(pkg)) targets.add(pkg);
                    }
                }
                if (!targets.isEmpty() && !inFlight.isEmpty()) continue;
                missing.addAll(targets);
                queued.remove(hook.getKey());
            }
            if (!missing.isEmpty()) {
                inFlight.addAll(missing);
                connected.requestScope(new ArrayList<>(missing), new XposedService.OnScopeEventListener() {
                    @Override public void onScopeRequestApproved(List<String> approved) {
                        main.post(() -> finishRequest(connected, missing, approved.containsAll(missing), null));
                    }
                    @Override public void onScopeRequestFailed(String message) {
                        main.post(() -> finishRequest(connected, missing, false, message));
                    }
                });
                toast(R.string.scope_requested);
            }
            savePending(queued);
        } catch (RuntimeException e) {
            // Keep queued feature keys for the next bind or explicit switch action.
            inFlight.removeAll(missing);
            Log.w("MyHooks", "Cannot request module scope", e);
            toast(R.string.scope_request_failed);
        }
    }

    private void finishRequest(XposedService connected, Set<String> requested, boolean approved, String reason) {
        if (service != connected) return;
        inFlight.removeAll(requested);
        if (!approved) {
            Log.i("MyHooks", "Scope request incomplete for " + requested + ": " + reason);
            toast(R.string.scope_request_failed);
        }
        requestQueuedScopes();
    }

    private boolean installed(String pkg) {
        if ("system".equals(pkg)) return true;
        try {
            getPackageManager().getApplicationInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException absent) {
            return false;
        }
    }

    private void toast(int message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
}
