package moe.frisk.myhooks;

import moe.frisk.myhooks.bili.BiliHook;
import moe.frisk.myhooks.extlink.ExternalLinkHook;
import moe.frisk.myhooks.fileexplorer.NasPathJumpHook;
import moe.frisk.myhooks.nn.NnHook;
import moe.frisk.myhooks.unreal.UnrealGraphicsGroup;
import moe.frisk.myhooks.refresh.VideoRefreshHook;
import moe.frisk.myhooks.framework.HideAdbFrameworkHook;
import moe.frisk.myhooks.framework.StockEmojiHook;
import moe.frisk.myhooks.fullscreen.LegacyFullscreenHook;
import moe.frisk.myhooks.milink.BlockHpplayExternalDirHook;
import moe.frisk.myhooks.qq.MultiForwardAvatarUrlHook;
import moe.frisk.myhooks.rdp.RdpHook;
import moe.frisk.myhooks.securitycenter.SecurityCenterHook;
import moe.frisk.myhooks.screenshot.LongScreenshotHook;
import moe.frisk.myhooks.screenrecorder.LegacyFloatRecorderHook;
import moe.frisk.myhooks.systemui.HyperOsNavBarHook;
import moe.frisk.myhooks.twitter.TwitterDeepLinkHook;
import moe.frisk.myhooks.voiceassist.VoiceAssistHook;
import moe.frisk.myhooks.youtube.YouTubeHook;

public final class HookRegistry {

    private HookRegistry() {
    }

    public static final RdpHook RDP = new RdpHook();

    // Preserve first-added order; append new hooks so home groups keep that order.
    public static final AppHook[] HOOKS = new AppHook[]{
        new MultiForwardAvatarUrlHook(),
        new BiliHook(),
        new HyperOsNavBarHook(),
        new SecurityCenterHook(),
        RDP,
        new StockEmojiHook(),
        new VideoRefreshHook(),
        new YouTubeHook(),
        new UnrealGraphicsGroup(),
        new NnHook(),
        new LongScreenshotHook(),
        new HideAdbFrameworkHook(),
        new NasPathJumpHook(),
        new LegacyFullscreenHook(),
        new ExternalLinkHook(),
        new TwitterDeepLinkHook(),
        new VoiceAssistHook(),
        new BlockHpplayExternalDirHook(),
        new LegacyFloatRecorderHook()
    };
}
