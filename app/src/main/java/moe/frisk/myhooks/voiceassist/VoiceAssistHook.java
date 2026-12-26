package moe.frisk.myhooks.voiceassist;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.HookGroup;

public final class VoiceAssistHook implements HookGroup {

    static final String TARGET_PACKAGE = "com.miui.voiceassist";

    private final List<AppHook> features = Collections.unmodifiableList(Arrays.asList(
        new ExpertModeNewSessionHook(),
        new BlockExternalAudioDirHook()
    ));

    @Override
    public boolean isSystemHook() {
        return true;
    }

    @Override
    public String getKey() {
        return "voiceassist_enabled";
    }

    @Override
    public String getTitle() {
        return "超级小爱";
    }

    @Override
    public String getDescription() {
        return "专家模式新会话上下文隔离，禁止在内部存储根目录生成无用空 audio 目录。";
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
