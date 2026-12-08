package moe.frisk.myhooks;

import java.util.Arrays;

import io.github.libxposed.api.XposedModule;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;

public final class HookEntry extends XposedModule {
    private String process;

    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        process = param.getProcessName();
        Hooks.initialize(this);
        if ("com.nn.accelerator.box".equals(process) || process.startsWith("com.nn.accelerator.box:")) {
            moe.frisk.myhooks.nn.NnShellCompat.install();
        }
    }

    @Override public void onPackageReady(PackageReadyParam param) {
        install(new HostPackage(param.getPackageName(), process, param.getClassLoader()));
    }

    @Override public void onSystemServerStarting(SystemServerStartingParam param) {
        install(new HostPackage("system", "system_server", param.getClassLoader()));
    }

    private void install(HostPackage host) {
        for (AppHook hook : HookRegistry.HOOKS) {
            if (Arrays.asList(hook.getTargetPackages()).contains(host.packageName)) {
                hook.installIfEnabled(host);
            }
        }
    }
}
