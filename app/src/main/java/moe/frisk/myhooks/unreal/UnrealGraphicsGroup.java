package moe.frisk.myhooks.unreal;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.HookGroup;

public final class UnrealGraphicsGroup implements HookGroup {
    static final String KEY = "unreal_graphics";
    private final List<AppHook> games = Collections.unmodifiableList(Arrays.asList(UnrealGame.values()));

    @Override public String getKey() { return KEY; }
    @Override public String getTitle() { return "Unreal 引擎画质控制"; }
    @Override public String getDescription() { return "分别设置 Fortnite 和怪物猎人：旅人的帧率与画质。"; }
    @Override public List<AppHook> features() { return games; }
    @Override public String[] getTargetPackages() {
        return games.stream().flatMap(game -> Arrays.stream(game.getTargetPackages())).toArray(String[]::new);
    }
}
