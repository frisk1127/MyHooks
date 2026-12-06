package moe.frisk.myhooks.youtube;

import android.content.ClipData;
import android.content.Intent;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.hook.Reflect;

public final class YouTubeShareLinkHook implements AppHook {
    private static final Pattern SHORT_LINK = Pattern.compile(
        "(?<![\\w:/@=%])(?i:https?://(?:www\\.)?youtu\\.be/)([A-Za-z0-9_-]{11})/?"
        + "(?=$|[?#\\s\\p{Pe}\\p{Pf}.,!;:，。！？、])(?:\\?([^\\s#<>\"'()\\[\\]，。！？、]*))?");

    @Override public String getKey() { return "youtube_full_share_links"; }
    @Override public String getTitle() { return "分享完整链接"; }
    @Override public String getDescription() { return "分享或复制视频时，将 youtu.be 短链展开为完整视频地址，保留时间戳和播放列表。"; }
    @Override public String[] getTargetPackages() { return new String[]{YouTubeHook.PACKAGE}; }

    @Override public void onPackageLoaded(HostPackage host) {
        if (!YouTubeHook.PACKAGE.equals(host.processName)) return;
        Hooks.findAndHookMethod(ClipData.class, "newPlainText", CharSequence.class, CharSequence.class, new HookCallback() {
            @Override protected void before(Call call) {
                call.args[1] = expand((CharSequence) call.args[1]);
            }
        });

        HookCallback shareText = new HookCallback() {
            @Override protected void before(Call call) {
                if (Intent.EXTRA_TEXT.equals(call.args[0])) call.args[1] = expand((CharSequence) call.args[1]);
            }
        };
        Hooks.findAndHookMethod(Intent.class, "putExtra", String.class, String.class, shareText);
        Hooks.findAndHookMethod(Intent.class, "putExtra", String.class, CharSequence.class, shareText);

        // ReVanced also prepares app-specific share extras before building the outgoing intent.
        Class<?> patch = Reflect.findClassIfExists("app.revanced.extension.shared.patches.SanitizeSharingLinksPatch", host.classLoader);
        if (patch != null) Hooks.hookAllMethods(patch, "sanitize", new HookCallback() {
            @Override protected void after(Call call) {
                if (call.getResult() instanceof String) call.setResult(expand((String) call.getResult()));
            }
        });
    }

    private static CharSequence expand(CharSequence text) {
        if (text == null) return null;
        Matcher links = SHORT_LINK.matcher(text);
        if (!links.find()) return text;
        StringBuilder result = new StringBuilder();
        int end = 0;
        do {
            result.append(text, end, links.start()).append("https://www.youtube.com/watch?v=").append(links.group(1));
            String query = links.group(2);
            if (query != null) {
                for (String param : query.split("&")) {
                    int equals = param.indexOf('=');
                    String key = equals < 0 ? param : param.substring(0, equals);
                    if (!key.isEmpty() && !key.equals("v") && !key.equals("si") && !key.equals("feature")) {
                        result.append('&').append(param);
                    }
                }
            }
            end = links.end();
        } while (links.find());
        return result.append(text, end, text.length()).toString();
    }
}
