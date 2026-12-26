package moe.frisk.myhooks.voiceassist;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.hook.Reflect;

public final class BlockExternalAudioDirHook implements AppHook {

    private static final String TARGET_PACKAGE = "com.miui.voiceassist";
    private static final String TAG = "[MyHooks/voiceassist_block_external_audio_dir] ";
    private static final String FILE_UTIL_CLASS = "com.xiaomi.aivsbluetoothsdk.utils.FileUtil";

    @Override
    public boolean isSystemHook() {
        return true;
    }

    @Override
    public String getKey() {
        return "voiceassist_block_external_audio_dir";
    }

    @Override
    public String getTitle() {
        return "禁止生成外部空 audio 目录";
    }

    @Override
    public String getDescription() {
        return "拦截蓝牙语音 SDK 调试路径拼接，阻止在 /sdcard 根目录创建无用的 com.miui.voiceassist/audio 空目录。";
    }

    @Override
    public String[] getTargetPackages() {
        return new String[]{TARGET_PACKAGE};
    }

    @Override
    public void onPackageLoaded(HostPackage host) {
        if (!TARGET_PACKAGE.equals(host.packageName) || !TARGET_PACKAGE.equals(host.processName)) {
            return;
        }

        Class<?> fileUtil = Reflect.findClassIfExists(FILE_UTIL_CLASS, host.classLoader);
        if (fileUtil == null) {
            Hooks.log(TAG + "FileUtil not found");
            return;
        }

        Hooks.findAndHookMethod(
            fileUtil,
            "splicingFilePath",
            String.class,
            String.class,
            String.class,
            String.class,
            new HookCallback() {
                @Override
                protected void before(Call call) {
                    if (TARGET_PACKAGE.equals(call.args[0]) && "audio".equals(call.args[1])) {
                        call.setResult("");
                        Hooks.log(TAG + "Blocked creating /sdcard/com.miui.voiceassist/audio");
                    }
                }
            }
        );

        Hooks.log(TAG + "Installed hook on " + FILE_UTIL_CLASS + ".splicingFilePath");
    }
}
