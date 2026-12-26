package moe.frisk.myhooks.securitycenter;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.HookGroup;

public final class SecurityCenterHook implements HookGroup {

    static final String TARGET_PACKAGE = "com.miui.securitycenter";

    private final List<AppHook> features = Collections.unmodifiableList(Arrays.asList(
        new AutoFastChargeHook(),
        new AiControlAllAppsHook()
    ));

    @Override
    public boolean isSystemHook() {
        return true;
    }

    @Override
    public String getKey() {
        return "securitycenter_enabled";
    }

    @Override
    public String getTitle() {
        return "手机管家";
    }

    @Override
    public String getDescription() {
        return "快充通知自动启用，解除 AI 智控第三方应用白名单限制。";
    }

    @Override
    public String[] getTargetPackages() {
        return new String[]{TARGET_PACKAGE};
    }

    @Override
    public List<AppHook> features() {
        return features;
    }
}
