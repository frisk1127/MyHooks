package moe.frisk.myhooks.milink;

import android.content.Context;

import java.util.Iterator;
import java.util.Map;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.hook.Reflect;

public final class BlockHpplayExternalDirHook implements AppHook {

    private static final String TARGET_PACKAGE = "com.milink.service";
    private static final String TAG = "[MyHooks/milink_block_hpplay_external_dir] ";
    private static final String CONTEXT_PATH_CLASS = "com.hpplay.common.utils.ContextPath";
    private static final String SDCARD_KEY_PREFIX = "sdcard_";

    @Override
    public boolean isSystemHook() {
        return true;
    }

    @Override
    public String getKey() {
        return "milink_block_hpplay_external_dir";
    }

    @Override
    public String getTitle() {
        return "小米互联禁止生成外部目录";
    }

    @Override
    public String getDescription() {
        return "拦截乐播投屏 SDK 在 /sdcard 根目录创建 Xiaomi/com.milink.service 目录及冗余 lecast 备份文件，鉴权信息继续使用应用私有存储。";
    }

    @Override
    public String[] getTargetPackages() {
        return new String[]{TARGET_PACKAGE};
    }

    @Override
    public void onPackageLoaded(HostPackage host) {
        if (!TARGET_PACKAGE.equals(host.packageName)) {
            return;
        }

        Class<?> contextPath = Reflect.findClassIfExists(CONTEXT_PATH_CLASS, host.classLoader);
        if (contextPath == null) {
            Hooks.log(TAG + "ContextPath not found in " + host.processName);
            return;
        }

        Hooks.findAndHookMethod(
            contextPath,
            "makeDir",
            String[].class,
            String.class,
            new HookCallback() {
                @Override
                protected void before(Call call) {
                    if (hasSdcardKey(call.args[0])) {
                        call.setResult(null);
                        Hooks.log(TAG + "Blocked hpplay external makeDir: " + call.args[1]);
                    }
                }
            }
        );

        Hooks.findAndHookMethod(
            contextPath,
            "initDirs",
            Context.class,
            int.class,
            String.class,
            new HookCallback() {
                @Override
                protected void after(Call call) {
                    clearSdcardPaths(call.thisObject);
                }
            }
        );

        Hooks.log(TAG + "Installed hooks on " + CONTEXT_PATH_CLASS + " in " + host.processName);
    }

    private static boolean hasSdcardKey(Object arg) {
        if (!(arg instanceof String[])) {
            return false;
        }
        for (String key : (String[]) arg) {
            if (key != null && key.startsWith(SDCARD_KEY_PREFIX)) {
                return true;
            }
        }
        return false;
    }

    private static void clearSdcardPaths(Object contextPath) {
        if (contextPath == null) {
            return;
        }
        Object raw = Reflect.getObjectField(contextPath, "dirMap");
        if (!(raw instanceof Map<?, ?>)) {
            return;
        }
        int removed = 0;
        Iterator<?> it = ((Map<?, ?>) raw).entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<?, ?> entry = (Map.Entry<?, ?>) it.next();
            Object key = entry.getKey();
            if (key instanceof String && ((String) key).startsWith(SDCARD_KEY_PREFIX)) {
                it.remove();
                removed++;
            }
        }
        if (removed > 0) {
            Hooks.log(TAG + "Cleared " + removed + " hpplay sdcard path entries");
        }
    }
}
