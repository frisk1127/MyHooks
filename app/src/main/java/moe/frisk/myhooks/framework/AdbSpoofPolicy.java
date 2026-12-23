package moe.frisk.myhooks.framework;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public final class AdbSpoofPolicy {
    public static final String ACTION_USB_STATE = "android.hardware.usb.action.USB_STATE";
    public static final String EXTRA_ADB = "adb";
    public static final String CALL_VALUE = "value";
    public static final String CALL_GENERATION_INDEX = "_generation_index";
    public static final String CALL_SETTINGS_LIST = "result_settings_list";

    private static final int PER_USER_RANGE = 100000;
    private static final int FIRST_APP_UID = 10000;
    private static final int FIRST_ISOLATED_UID = 90000;
    private static final int LAST_ISOLATED_UID = 99999;

    private static final Map<String, String> SPOOF_VALUES;

    static {
        Map<String, String> values = new HashMap<>();
        values.put("adb_enabled", "0");
        values.put("adb_wifi_enabled", "0");
        values.put("development_settings_enabled", "0");
        values.put("adb_allowed_connection_time", "0");
        values.put("verifier_verify_adb_installs", "1");
        SPOOF_VALUES = Collections.unmodifiableMap(values);
    }

    private AdbSpoofPolicy() {
    }

    public static boolean isAppOrIsolatedUid(int uid) {
        if (uid < 0) return false;
        return (uid % PER_USER_RANGE) >= FIRST_APP_UID;
    }

    public static boolean isIsolatedUid(int uid) {
        if (uid < 0) return false;
        int appId = uid % PER_USER_RANGE;
        return appId >= FIRST_ISOLATED_UID && appId <= LAST_ISOLATED_UID;
    }

    public static boolean isGetMethod(String method) {
        return "GET_global".equals(method)
                || "GET_secure".equals(method)
                || "GET_system".equals(method);
    }

    public static boolean isListMethod(String method) {
        return "LIST_global".equals(method)
                || "LIST_secure".equals(method)
                || "LIST_system".equals(method);
    }

    public static String spoofedValue(String key) {
        return key == null ? null : SPOOF_VALUES.get(key);
    }

    public static String rewriteSettingEntry(String entry) {
        if (entry == null) return null;
        int sep = entry.indexOf('=');
        if (sep <= 0) return null;
        String spoofed = SPOOF_VALUES.get(entry.substring(0, sep));
        if (spoofed == null) return null;
        return entry.substring(0, sep + 1) + spoofed;
    }

    public static boolean isSettingsTableSegment(String segment) {
        return "global".equals(segment)
                || "secure".equals(segment)
                || "system".equals(segment)
                || SPOOF_VALUES.containsKey(segment);
    }

    public static boolean needsAppendedNameColumn(String uriLeaf, String[] projection) {
        if (projection == null || projection.length == 0) return false;
        if (spoofedValue(uriLeaf) != null) return false;
        boolean hasValue = false;
        for (String col : projection) {
            if ("name".equals(col)) return false;
            if ("value".equals(col)) hasValue = true;
        }
        return hasValue;
    }

    public static String[] appendNameColumn(String[] projection) {
        String[] expanded = new String[projection.length + 1];
        System.arraycopy(projection, 0, expanded, 0, projection.length);
        expanded[projection.length] = "name";
        return expanded;
    }

    public static boolean isUsbStateAction(String action) {
        return ACTION_USB_STATE.equals(action);
    }

    public static boolean isAdbNotificationChannel(String channelId) {
        return "DEVELOPER".equals(channelId) || "DEVELOPER_IMPORTANT".equals(channelId);
    }
}
