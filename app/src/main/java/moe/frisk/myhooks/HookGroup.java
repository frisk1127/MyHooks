package moe.frisk.myhooks;

import java.util.List;

import moe.frisk.myhooks.hook.HostPackage;

public interface HookGroup extends AppHook {
    List<AppHook> features();

    @Override default void onPackageLoaded(HostPackage host) {
        for (AppHook feature : features()) feature.installIfEnabled(host);
    }
}
