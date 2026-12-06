package moe.frisk.myhooks.youtube;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.HookGroup;

public final class YouTubeHook implements HookGroup {
    static final String PACKAGE = "com.google.android.youtube";
    private final List<AppHook> features = Collections.unmodifiableList(Arrays.asList(
        new YouTubeImageSaveHook(), new ShortsRelativeSeekHook(), new YouTubeShareLinkHook()
    ));

    @Override public String getKey() { return "youtube_enabled"; }
    @Override public String getTitle() { return "YouTube"; }
    @Override public String getDescription() { return "长按保存图片、相对拖动 Shorts 进度条，以及分享完整视频链接。"; }
    @Override public String[] getTargetPackages() { return new String[]{PACKAGE}; }
    @Override public List<AppHook> features() { return features; }
}
