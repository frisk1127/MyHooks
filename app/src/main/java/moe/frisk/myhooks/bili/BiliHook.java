package moe.frisk.myhooks.bili;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.HookGroup;

public final class BiliHook implements HookGroup {

    static final String TARGET_PACKAGE = "tv.danmaku.bili";

    private final List<AppHook> features = Collections.unmodifiableList(Arrays.asList(
        new AutoClickViewOriginalImageHook(),
        new LiveDanmakuCutoutFixHook()
    ));

    @Override
    public String getKey() {
        return "bili_enabled";
    }

    @Override
    public String getTitle() {
        return "哔哩哔哩";
    }

    @Override
    public String getDescription() {
        return "图片自动点击查看原图，修复 8.60.0 横屏直播弹幕不显示。";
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
