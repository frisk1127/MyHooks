package moe.frisk.myhooks.framework;

import android.app.Notification;
import android.content.ContentProvider;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.res.Resources;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import moe.frisk.myhooks.AppHook;
import moe.frisk.myhooks.hook.HookCallback;
import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.hook.HostPackage;
import moe.frisk.myhooks.hook.Reflect;

public final class HideAdbFrameworkHook implements AppHook {
    private static final String KEY_CALLER_UID = "caller_uid";
    private static final String KEY_ADDED_NAME_COL = "added_name_col";
    private static final String SETTINGS_AUTHORITY = "settings";
    private static final String SETTINGS_PROVIDER_CLASS = "com.android.providers.settings.SettingsProvider";

    private final AtomicBoolean settingsHooked = new AtomicBoolean();
    private final ConcurrentHashMap<Integer, Boolean> systemAppCache = new ConcurrentHashMap<>();
    private volatile Context systemContext;
    private volatile Locale adbNotifLocale;
    private volatile Set<String> adbNotifTitles;

    @Override
    public String getKey() {
        return "hide_adb_framework";
    }

    @Override
    public boolean isSystemHook() {
        return true;
    }

    @Override
    public String getTitle() {
        return "隐藏调试状态 (系统框架)";
    }

    @Override
    public String getDescription() {
        return "在 system_server 中向第三方应用隐藏 USB/无线调试设置与 USB_STATE 广播中的 ADB 状态，并屏蔽 USB 调试常驻通知。";
    }

    @Override
    public String[] getTargetPackages() {
        return new String[]{"system"};
    }

    @Override
    public void onPackageLoaded(HostPackage lpparam) {
        if (!"system".equals(lpparam.packageName)
                || !("android".equals(lpparam.processName) || "system_server".equals(lpparam.processName))) {
            return;
        }
        resolveSystemContext();
        installSettingsHook();
        installUsbStateBroadcastHook(lpparam.classLoader);
        installNotificationHook(lpparam.classLoader);
    }

    private void resolveSystemContext() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("currentActivityThread").invoke(null);
            if (thread == null) return;
            Object ctx = at.getMethod("getSystemContext").invoke(thread);
            if (ctx instanceof Context) systemContext = (Context) ctx;
        } catch (Throwable ignored) { }
    }

    private void installSettingsHook() {
        tryHookLoadedSettingsProvider();
        Hooks.hookAllMethods(ContentProvider.class, "attachInfo", new HookCallback() {
            @Override
            protected void after(Call call) {
                if (settingsHooked.get()) return;
                if (!(call.thisObject instanceof ContentProvider)) return;
                ContentProvider provider = (ContentProvider) call.thisObject;
                ProviderInfo info = null;
                for (Object arg : call.args) {
                    if (arg instanceof ProviderInfo) {
                        info = (ProviderInfo) arg;
                        break;
                    }
                }
                boolean matchesAuthority = info != null && SETTINGS_AUTHORITY.equals(info.authority);
                boolean matchesClass = SETTINGS_PROVIDER_CLASS.equals(provider.getClass().getName());
                if (!matchesAuthority && !matchesClass) return;

                Context ctx = provider.getContext();
                if (ctx != null) systemContext = ctx;
                if (settingsHooked.compareAndSet(false, true)) {
                    hookSettingsProvider(provider.getClass());
                }
            }
        });
    }

    private void tryHookLoadedSettingsProvider() {
        if (settingsHooked.get()) return;
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("currentActivityThread").invoke(null);
            if (thread == null) return;
            Object map = Reflect.getObjectField(thread, "mProviderMap");
            if (!(map instanceof java.util.Map<?, ?>)) return;
            for (Object record : ((java.util.Map<?, ?>) map).values()) {
                if (record == null) continue;
                Object provider = Reflect.getObjectField(record, "mLocalProvider");
                if (!(provider instanceof ContentProvider)) continue;
                if (SETTINGS_PROVIDER_CLASS.equals(provider.getClass().getName())) {
                    Context ctx = ((ContentProvider) provider).getContext();
                    if (ctx != null) systemContext = ctx;
                    if (settingsHooked.compareAndSet(false, true)) {
                        hookSettingsProvider(provider.getClass());
                    }
                    return;
                }
            }
        } catch (Throwable ignored) { }
    }

    private void hookSettingsProvider(Class<?> providerClass) {
        int callCount = 0;
        int queryCount = 0;
        for (Method m : providerClass.getDeclaredMethods()) {
            if ("call".equals(m.getName()) && m.getParameterTypes().length >= 3) {
                Hooks.hookMethod(m, settingsCallCallback);
                callCount++;
            } else if ("query".equals(m.getName()) && m.getParameterTypes().length >= 3) {
                Hooks.hookMethod(m, settingsQueryCallback);
                queryCount++;
            }
        }
        Hooks.log("[MyHooks/hide_adb_framework] SettingsProvider hooked: call=" + callCount + ", query=" + queryCount);
    }

    private final HookCallback settingsCallCallback = new HookCallback() {
        @Override
        protected void before(Call call) {
            call.setObjectExtra(KEY_CALLER_UID, Binder.getCallingUid());
        }

        @Override
        protected void after(Call call) {
            if (call.hasThrowable() || !(call.getResult() instanceof Bundle)) return;
            Integer uid = (Integer) call.getObjectExtra(KEY_CALLER_UID);
            if (uid == null) return;

            String method = null;
            String key = null;
            for (int i = 0; i < call.args.length; i++) {
                Object arg = call.args[i];
                if (arg instanceof String) {
                    String text = (String) arg;
                    if (AdbSpoofPolicy.isGetMethod(text) || AdbSpoofPolicy.isListMethod(text)) {
                        method = text;
                        if (i + 1 < call.args.length && call.args[i + 1] instanceof String) {
                            key = (String) call.args[i + 1];
                        }
                        break;
                    }
                }
            }
            if (method == null) return;

            boolean listing = AdbSpoofPolicy.isListMethod(method);
            String spoofed = listing ? null : AdbSpoofPolicy.spoofedValue(key);
            if (!listing && spoofed == null) return;
            if (!shouldSpoofUid(uid, null)) return;

            Bundle original = (Bundle) call.getResult();
            if (listing) {
                ArrayList<String> entries = original.getStringArrayList(AdbSpoofPolicy.CALL_SETTINGS_LIST);
                if (entries == null || entries.isEmpty()) return;
                ArrayList<String> copiedList = null;
                for (int i = 0; i < entries.size(); i++) {
                    String rewritten = AdbSpoofPolicy.rewriteSettingEntry(entries.get(i));
                    if (rewritten != null) {
                        if (copiedList == null) copiedList = new ArrayList<>(entries);
                        copiedList.set(i, rewritten);
                    }
                }
                if (copiedList != null) {
                    Bundle copy = new Bundle(original);
                    copy.putStringArrayList(AdbSpoofPolicy.CALL_SETTINGS_LIST, copiedList);
                    call.setResult(copy);
                }
                return;
            }

            if (original.getString(AdbSpoofPolicy.CALL_VALUE) != null) {
                Bundle copy = new Bundle(original);
                copy.putString(AdbSpoofPolicy.CALL_VALUE, spoofed);
                copy.putInt(AdbSpoofPolicy.CALL_GENERATION_INDEX, -1);
                call.setResult(copy);
            }
        }
    };

    private final HookCallback settingsQueryCallback = new HookCallback() {
        @Override
        protected void before(Call call) {
            int uid = Binder.getCallingUid();
            call.setObjectExtra(KEY_CALLER_UID, uid);
            if (call.args.length < 2 || !(call.args[0] instanceof Uri)) return;
            Uri uri = (Uri) call.args[0];
            String leaf = uri.getLastPathSegment();
            if (!AdbSpoofPolicy.isSettingsTableSegment(leaf)) return;
            if (!(call.args[1] instanceof String[])) return;
            String[] projection = (String[]) call.args[1];
            if (AdbSpoofPolicy.needsAppendedNameColumn(leaf, projection) && shouldSpoofUid(uid, null)) {
                call.args[1] = AdbSpoofPolicy.appendNameColumn(projection);
                call.setObjectExtra(KEY_ADDED_NAME_COL, Boolean.TRUE);
            }
        }

        @Override
        protected void after(Call call) {
            if (call.hasThrowable() || !(call.getResult() instanceof Cursor)) return;
            Integer uid = (Integer) call.getObjectExtra(KEY_CALLER_UID);
            if (uid == null) return;
            Uri uri = null;
            for (Object arg : call.args) {
                if (arg instanceof Uri) {
                    uri = (Uri) arg;
                    break;
                }
            }
            if (uri == null || !AdbSpoofPolicy.isSettingsTableSegment(uri.getLastPathSegment())) return;
            boolean addedNameCol = Boolean.TRUE.equals(call.getObjectExtra(KEY_ADDED_NAME_COL));
            if (!addedNameCol && !shouldSpoofUid(uid, null)) return;
            Cursor original = (Cursor) call.getResult();
            Cursor rewritten = rewriteSettingsCursor(original, uri.getLastPathSegment(), addedNameCol);
            if (rewritten != original) {
                call.setResult(rewritten);
            }
        }
    };

    private void installUsbStateBroadcastHook(ClassLoader classLoader) {
        Class<?> ams = Reflect.findClassIfExists("com.android.server.am.ActivityManagerService", classLoader);
        if (ams == null) return;
        int hooked = 0;
        for (Method m : ams.getDeclaredMethods()) {
            if ("registerReceiverWithFeature".equals(m.getName()) && m.getReturnType() == Intent.class) {
                Hooks.hookMethod(m, usbStateCallback);
                hooked++;
            }
        }
        Hooks.log("[MyHooks/hide_adb_framework] ActivityManagerService.registerReceiverWithFeature hooked=" + hooked);
    }

    private final HookCallback usbStateCallback = new HookCallback() {
        @Override
        protected void before(Call call) {
            call.setObjectExtra(KEY_CALLER_UID, Binder.getCallingUid());
        }

        @Override
        protected void after(Call call) {
            if (call.hasThrowable() || !(call.getResult() instanceof Intent)) return;
            Intent intent = (Intent) call.getResult();
            if (!AdbSpoofPolicy.isUsbStateAction(intent.getAction())) return;
            if (!intent.getBooleanExtra(AdbSpoofPolicy.EXTRA_ADB, false)) return;

            Integer uid = (Integer) call.getObjectExtra(KEY_CALLER_UID);
            if (uid == null || !shouldSpoofUid(uid, call.thisObject)) return;

            Intent copy = new Intent(intent);
            Bundle extras = intent.getExtras();
            if (extras != null) {
                Bundle sanitized = new Bundle(extras);
                sanitized.remove(AdbSpoofPolicy.EXTRA_ADB);
                copy.replaceExtras(sanitized);
            } else {
                copy.removeExtra(AdbSpoofPolicy.EXTRA_ADB);
            }
            call.setResult(copy);
        }
    };

    private void installNotificationHook(ClassLoader classLoader) {
        Class<?> nms = Reflect.findClassIfExists("com.android.server.notification.NotificationManagerService", classLoader);
        if (nms == null) return;
        int hooked = 0;
        for (Method m : nms.getDeclaredMethods()) {
            if (!"enqueueNotificationInternal".equals(m.getName())) continue;
            final boolean returnsBoolean = m.getReturnType() == boolean.class;
            Hooks.hookMethod(m, new HookCallback() {
                @Override
                protected void before(Call call) {
                    if (call.args.length == 0 || !(call.args[0] instanceof String)) return;
                    String pkg = (String) call.args[0];
                    if (!"android".equals(pkg) && !"com.android.systemui".equals(pkg)) return;
                    Notification notification = null;
                    for (Object arg : call.args) {
                        if (arg instanceof Notification) {
                            notification = (Notification) arg;
                            break;
                        }
                    }
                    if (notification != null && isAdbDebugNotification(notification)) {
                        call.setResult(returnsBoolean ? Boolean.FALSE : null);
                    }
                }
            });
            hooked++;
        }
        Hooks.log("[MyHooks/hide_adb_framework] NotificationManagerService.enqueueNotificationInternal hooked=" + hooked);
    }

    private boolean isAdbDebugNotification(Notification notification) {
        if (!AdbSpoofPolicy.isAdbNotificationChannel(notification.getChannelId())) return false;
        Bundle extras = notification.extras;
        if (extras == null) return false;
        CharSequence titleSeq = extras.getCharSequence(Notification.EXTRA_TITLE);
        if (titleSeq == null) return false;
        String title = titleSeq.toString();
        Set<String> titles = resolveAdbNotificationTitles();
        return titles.contains(title);
    }

    private Set<String> resolveAdbNotificationTitles() {
        Locale currentLocale = Locale.getDefault();
        Set<String> cached = adbNotifTitles;
        if (cached != null && currentLocale.equals(adbNotifLocale)) return cached;
        Set<String> resolved = new HashSet<>();
        Resources res = Resources.getSystem();
        for (String name : new String[]{"adb_active_notification_title", "adb_wifi_active_notification_title"}) {
            int id = res.getIdentifier(name, "string", "android");
            if (id != 0) {
                try {
                    String text = res.getString(id);
                    if (text != null && !text.isEmpty()) resolved.add(text);
                } catch (Throwable ignored) {
                }
            }
        }
        if (!resolved.isEmpty()) {
            adbNotifLocale = currentLocale;
            adbNotifTitles = resolved;
        }
        return resolved;
    }

    private boolean shouldSpoofUid(int uid, Object amsInstance) {
        if (!AdbSpoofPolicy.isAppOrIsolatedUid(uid)) return false;
        if (AdbSpoofPolicy.isIsolatedUid(uid)) return true;

        int appId = uid % 100000;
        Boolean cachedSystem = systemAppCache.get(appId);
        if (cachedSystem != null) return !cachedSystem;

        Context ctx = resolveContext(amsInstance);
        if (ctx == null) return false;

        long token = Binder.clearCallingIdentity();
        try {
            PackageManager pm = ctx.getPackageManager();
            if (pm == null) return false;
            String[] pkgs = pm.getPackagesForUid(uid);
            if (pkgs == null || pkgs.length == 0) return false;
            boolean isSystem = false;
            for (String pkg : pkgs) {
                try {
                    ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
                    int mask = ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP;
                    if ((info.flags & mask) != 0) {
                        isSystem = true;
                        break;
                    }
                } catch (PackageManager.NameNotFoundException ignored) {
                }
            }
            systemAppCache.put(appId, isSystem);
            return !isSystem;
        } catch (Throwable ignored) {
            return false;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private Context resolveContext(Object amsInstance) {
        Context ctx = systemContext;
        if (ctx != null) return ctx;
        if (amsInstance != null) {
            try {
                Object field = Reflect.getObjectField(amsInstance, "mContext");
                if (field instanceof Context) {
                    systemContext = (Context) field;
                    return systemContext;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static Cursor rewriteSettingsCursor(Cursor cursor, String uriLeaf, boolean stripLastNameCol) {
        if (cursor == null || cursor.isClosed()) return cursor;
        int nameIdx = cursor.getColumnIndex("name");
        int valueIdx = cursor.getColumnIndex("value");
        if (valueIdx < 0 && !stripLastNameCol) return cursor;
        if (nameIdx < 0 && AdbSpoofPolicy.spoofedValue(uriLeaf) == null && !stripLastNameCol) return cursor;

        String[] columns = cursor.getColumnNames();
        if (columns == null || columns.length == 0) return cursor;
        int outColCount = (stripLastNameCol && columns.length > 1 && "name".equals(columns[columns.length - 1]))
                ? columns.length - 1
                : columns.length;
        String[] outColumns = outColCount == columns.length ? columns : java.util.Arrays.copyOf(columns, outColCount);
        MatrixCursor matrix = new MatrixCursor(outColumns, Math.max(cursor.getCount(), 0));
        boolean changed = outColCount != columns.length;
        int savedPos = cursor.getPosition();
        try {
            if (cursor.moveToFirst()) {
                do {
                    String key = nameIdx >= 0 ? cursor.getString(nameIdx) : uriLeaf;
                    String spoofed = AdbSpoofPolicy.spoofedValue(key);
                    Object[] row = new Object[outColCount];
                    for (int i = 0; i < outColCount; i++) {
                        if (i == valueIdx && spoofed != null && !cursor.isNull(i)) {
                            row[i] = spoofed;
                            changed = true;
                        } else {
                            switch (cursor.getType(i)) {
                                case Cursor.FIELD_TYPE_NULL:
                                    row[i] = null;
                                    break;
                                case Cursor.FIELD_TYPE_INTEGER:
                                    row[i] = cursor.getLong(i);
                                    break;
                                case Cursor.FIELD_TYPE_FLOAT:
                                    row[i] = cursor.getDouble(i);
                                    break;
                                case Cursor.FIELD_TYPE_BLOB:
                                    row[i] = cursor.getBlob(i);
                                    break;
                                default:
                                    row[i] = cursor.getString(i);
                                    break;
                            }
                        }
                    }
                    matrix.addRow(row);
                } while (cursor.moveToNext());
            }
        } catch (Throwable ignored) {
            cursor.moveToPosition(savedPos);
            matrix.close();
            return cursor;
        }
        if (!changed) {
            cursor.moveToPosition(savedPos);
            matrix.close();
            return cursor;
        }
        Bundle extras = cursor.getExtras();
        if (extras != null) matrix.setExtras(extras);
        cursor.close();
        return matrix;
    }
}
