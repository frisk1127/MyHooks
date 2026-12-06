package moe.frisk.myhooks;

import moe.frisk.myhooks.bili.AutoClickViewOriginalImageHook;
import moe.frisk.myhooks.refresh.VideoRefreshHook;
import moe.frisk.myhooks.framework.StockEmojiHook;
import moe.frisk.myhooks.qq.MultiForwardAvatarUrlHook;
import moe.frisk.myhooks.rdp.RdpHook;
import moe.frisk.myhooks.securitycenter.AutoFastChargeHook;
import moe.frisk.myhooks.systemui.HyperOsNavBarHook;
import moe.frisk.myhooks.youtube.ShortsRelativeSeekHook;
import moe.frisk.myhooks.youtube.YouTubeImageSaveHook;

public final class HookRegistry {

    private HookRegistry() {
    }

    public static final RdpHook RDP = new RdpHook();

    public static final AppHook[] HOOKS = new AppHook[]{
        new MultiForwardAvatarUrlHook(),
        new AutoClickViewOriginalImageHook(),
        new YouTubeImageSaveHook(),
        new ShortsRelativeSeekHook(),
        new VideoRefreshHook(),
        new HyperOsNavBarHook(),
        new AutoFastChargeHook(),
        new StockEmojiHook(),
        RDP
    };
}
