package moe.frisk.myhooks.bili;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.hook.Reflect;

public final class LiveDanmakuCutoutFixHook implements AppHook {

    private static final String TAG = "[MyHooks/bili_live_danmaku_cutout_fix] ";
    private static final String CHRONOS_PACKAGE_CLASS = "com.bilibili.cron.ChronosPackage";
    private static final String LIVE_JS_ENTRY = "res/src/danmaku/business/live/index_live.js";
    private static final String TARGET_SNIPPET = "this._cutoutMask.contentHost.addSubView(this._displayer)";
    private static final String PATCHED_SNIPPET = "this._view.addSubView(this._displayer)";
    private static final String CACHE_PREFIX = "myhooks_live_dm_nocutout_";

    private static volatile boolean sHooked = false;

    @Override
    public String getKey() {
        return "bili_live_danmaku_cutout_fix";
    }

    @Override
    public String getTitle() {
        return "修复横屏直播弹幕不显示";
    }

    @Override
    public String getDescription() {
        return "绕过热更新直播弹幕包中的 _cutoutMask 遮罩节点，修复旧版 Chronos 原生引擎裁空横屏弹幕。";
    }

    @Override
    public String[] getTargetPackages() {
        return new String[]{BiliHook.TARGET_PACKAGE};
    }

    @Override
    public void onPackageLoaded(HostPackage lpparam) {
        if (sHooked || !BiliHook.TARGET_PACKAGE.equals(lpparam.processName)) {
            return;
        }
        Class<?> chronosPackageClass = Reflect.findClassIfExists(CHRONOS_PACKAGE_CLASS, lpparam.classLoader);
        if (chronosPackageClass == null) {
            return;
        }
        Hooks.findAndHookMethod(
            chronosPackageClass,
            "createPackageFromFile",
            Context.class,
            File.class,
            new HookCallback() {
                @Override
                protected void before(Call call) {
                    Context ctx = (Context) call.args[0];
                    File file = (File) call.args[1];
                    if (ctx == null || file == null || !file.isFile()) {
                        return;
                    }
                    try {
                        File patched = getOrCreatePatchedPackage(ctx, file);
                        if (patched != null) {
                            call.args[1] = patched;
                            Hooks.log(TAG + "Redirected " + file.getName() + " -> " + patched.getName());
                        }
                    } catch (Throwable error) {
                        Hooks.log(TAG + "Failed to patch " + file.getName() + ": " + error);
                    }
                }
            }
        );
        sHooked = true;
        Hooks.log(TAG + "Hook installed");
    }

    private static File getOrCreatePatchedPackage(Context ctx, File src) throws IOException {
        File cacheDir = ctx.getCacheDir();
        if (cacheDir == null) {
            return null;
        }
        String cacheName = CACHE_PREFIX + src.getName() + "_" + src.length() + "_" + src.lastModified() + ".zip";
        File cached = new File(cacheDir, cacheName);
        if (cached.isFile() && cached.length() > 0) {
            return cached;
        }

        try (ZipFile zf = new ZipFile(src)) {
            ZipEntry jsEntry = zf.getEntry(LIVE_JS_ENTRY);
            if (jsEntry == null) {
                return null;
            }
            String js = new String(readAll(zf.getInputStream(jsEntry)), StandardCharsets.UTF_8);
            if (!js.contains(TARGET_SNIPPET)) {
                return null;
            }
            String patchedJs = js.replace(TARGET_SNIPPET, PATCHED_SNIPPET);
            File tmp = new File(cacheDir, cacheName + ".tmp");
            try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(tmp))) {
                Enumeration<? extends ZipEntry> entries = zf.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    zos.putNextEntry(new ZipEntry(entry.getName()));
                    if (!entry.isDirectory()) {
                        if (LIVE_JS_ENTRY.equals(entry.getName())) {
                            zos.write(patchedJs.getBytes(StandardCharsets.UTF_8));
                        } else {
                            copyStream(zf.getInputStream(entry), zos);
                        }
                    }
                    zos.closeEntry();
                }
            }
            if (!tmp.renameTo(cached)) {
                tmp.delete();
                return null;
            }
            cleanupOldCaches(cacheDir, cacheName);
            return cached;
        }
    }

    private static void cleanupOldCaches(File cacheDir, String keepName) {
        File[] files = cacheDir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            String name = f.getName();
            if (name.startsWith(CACHE_PREFIX) && !name.equals(keepName)) {
                f.delete();
            }
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream is = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            copyStream(is, out);
            return out.toByteArray();
        }
    }

    private static void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) {
            out.write(buf, 0, n);
        }
    }
}
