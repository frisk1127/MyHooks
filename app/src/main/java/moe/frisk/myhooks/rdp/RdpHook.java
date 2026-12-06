package moe.frisk.myhooks.rdp;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.HookGroup;

public final class RdpHook implements HookGroup {
    static final String TARGET_PACKAGE = "com.microsoft.rdc.androidx";
    public static final String TITLE = "RDP";
    public static final List<AppHook> FEATURES = Collections.unmodifiableList(Arrays.asList(
        new RdpSessionControlsHook(), new RdpDisplayCutoutHook()
    ));

    @Override public String getKey() { return "rdp_enabled"; }
    @Override public String getTitle() { return TITLE; }
    @Override public String getDescription() {
        return "三指呼出隐藏的悬浮栏，长按音量减切换键盘，横屏可使用刘海区域。";
    }
    @Override public String[] getTargetPackages() { return new String[]{TARGET_PACKAGE}; }

    @Override public List<AppHook> features() { return FEATURES; }
}
