package moe.frisk.myhooks;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;

public final class HookEntry extends XposedModule {
    private String process;
    private final List<Object[]> loadedHosts = new ArrayList<>();

    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        process = param.getProcessName();
        Hooks.initialize(this);
        if ("com.nn.accelerator.box".equals(process) || process.startsWith("com.nn.accelerator.box:")) {
            moe.frisk.myhooks.nn.NnShellCompat.install();
        }
    }

    @Override public void onPackageReady(PackageReadyParam param) {
        recordAndInstall(param.getPackageName(), process, param.getClassLoader());
    }

    @Override public void onSystemServerStarting(SystemServerStartingParam param) {
        recordAndInstall("system", "system_server", param.getClassLoader());
    }

    @Override public boolean onHotReloading(HotReloadingParam param) {
        if (!("system".equals(process) || "android".equals(process) || "system_server".equals(process))) {
            return false;
        }
        Hooks.runUnloadCallbacks();
        List<Object[]> snapshot;
        synchronized (loadedHosts) {
            snapshot = new ArrayList<>(loadedHosts);
        }
        param.setSavedInstanceState(snapshot);
        return true;
    }

    @Override public void onHotReloaded(HotReloadedParam param) {
        process = param.getProcessName();
        Hooks.initialize(this);
        for (XposedInterface.HookHandle handle : param.getOldHookHandles()) {
            try {
                handle.unhook();
            } catch (Throwable ignored) { }
        }
        Object saved = param.getSavedInstanceState();
        if (saved instanceof List<?>) {
            for (Object entry : (List<?>) saved) {
                if (entry instanceof Object[]) {
                    Object[] arr = (Object[]) entry;
                    if (arr.length == 3 && arr[0] instanceof String && arr[1] instanceof String
                            && arr[2] instanceof ClassLoader) {
                        recordAndInstall((String) arr[0], (String) arr[1], (ClassLoader) arr[2]);
                    }
                }
            }
        }
        Hooks.log("[MyHooks] hot reloaded in " + process + " (" + loadedHosts.size() + " hosts)");
    }

    private void recordAndInstall(String pkg, String proc, ClassLoader loader) {
        synchronized (loadedHosts) {
            boolean exists = false;
            for (Object[] arr : loadedHosts) {
                if (pkg.equals(arr[0]) && proc.equals(arr[1]) && loader == arr[2]) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                loadedHosts.add(new Object[]{pkg, proc, loader});
            }
        }
        install(new HostPackage(pkg, proc, loader));
    }

    private void install(HostPackage host) {
        for (AppHook hook : HookRegistry.HOOKS) {
            if (Arrays.asList(hook.getTargetPackages()).contains(host.packageName)) {
                hook.installIfEnabled(host);
            }
        }
    }
}
