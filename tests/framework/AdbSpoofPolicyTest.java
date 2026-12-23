package moe.frisk.myhooks.framework;

public final class AdbSpoofPolicyTest {
    public static void main(String[] args) {
        assertFalse(AdbSpoofPolicy.isAppOrIsolatedUid(-1));
        assertFalse(AdbSpoofPolicy.isAppOrIsolatedUid(0));
        assertFalse(AdbSpoofPolicy.isAppOrIsolatedUid(1000));
        assertFalse(AdbSpoofPolicy.isAppOrIsolatedUid(2000));
        assertFalse(AdbSpoofPolicy.isAppOrIsolatedUid(101000));
        assertTrue(AdbSpoofPolicy.isAppOrIsolatedUid(10000));
        assertTrue(AdbSpoofPolicy.isAppOrIsolatedUid(10501));
        assertTrue(AdbSpoofPolicy.isAppOrIsolatedUid(110501));
        assertTrue(AdbSpoofPolicy.isAppOrIsolatedUid(90021));
        assertTrue(AdbSpoofPolicy.isAppOrIsolatedUid(99207));

        assertFalse(AdbSpoofPolicy.isIsolatedUid(10501));
        assertFalse(AdbSpoofPolicy.isIsolatedUid(89999));
        assertTrue(AdbSpoofPolicy.isIsolatedUid(90000));
        assertTrue(AdbSpoofPolicy.isIsolatedUid(99999));
        assertTrue(AdbSpoofPolicy.isIsolatedUid(199207));
        assertFalse(AdbSpoofPolicy.isIsolatedUid(100000));

        assertTrue(AdbSpoofPolicy.isGetMethod("GET_global"));
        assertTrue(AdbSpoofPolicy.isGetMethod("GET_secure"));
        assertTrue(AdbSpoofPolicy.isGetMethod("GET_system"));
        assertFalse(AdbSpoofPolicy.isGetMethod("PUT_global"));
        assertTrue(AdbSpoofPolicy.isListMethod("LIST_global"));
        assertTrue(AdbSpoofPolicy.isListMethod("LIST_secure"));
        assertTrue(AdbSpoofPolicy.isListMethod("LIST_system"));
        assertFalse(AdbSpoofPolicy.isListMethod("GET_global"));

        assertEquals("0", AdbSpoofPolicy.spoofedValue("adb_enabled"));
        assertEquals("0", AdbSpoofPolicy.spoofedValue("adb_wifi_enabled"));
        assertEquals("0", AdbSpoofPolicy.spoofedValue("development_settings_enabled"));
        assertEquals("0", AdbSpoofPolicy.spoofedValue("adb_allowed_connection_time"));
        assertEquals("1", AdbSpoofPolicy.spoofedValue("verifier_verify_adb_installs"));
        assertNull(AdbSpoofPolicy.spoofedValue("device_name"));
        assertNull(AdbSpoofPolicy.spoofedValue(null));

        assertEquals("adb_enabled=0", AdbSpoofPolicy.rewriteSettingEntry("adb_enabled=1"));
        assertEquals("verifier_verify_adb_installs=1", AdbSpoofPolicy.rewriteSettingEntry("verifier_verify_adb_installs=0"));
        assertNull(AdbSpoofPolicy.rewriteSettingEntry("airplane_mode_on=0"));
        assertNull(AdbSpoofPolicy.rewriteSettingEntry("no_equals_sign"));
        assertNull(AdbSpoofPolicy.rewriteSettingEntry("=1"));
        assertNull(AdbSpoofPolicy.rewriteSettingEntry(null));

        assertTrue(AdbSpoofPolicy.isSettingsTableSegment("global"));
        assertTrue(AdbSpoofPolicy.isSettingsTableSegment("adb_enabled"));
        assertFalse(AdbSpoofPolicy.isSettingsTableSegment("config"));

        assertTrue(AdbSpoofPolicy.needsAppendedNameColumn("global", new String[]{"value"}));
        assertTrue(AdbSpoofPolicy.needsAppendedNameColumn("global", new String[]{"_id", "value"}));
        assertFalse(AdbSpoofPolicy.needsAppendedNameColumn("global", new String[]{"name", "value"}));
        assertFalse(AdbSpoofPolicy.needsAppendedNameColumn("global", null));
        assertFalse(AdbSpoofPolicy.needsAppendedNameColumn("global", new String[]{"_id"}));
        assertFalse(AdbSpoofPolicy.needsAppendedNameColumn("adb_enabled", new String[]{"value"}));
        String[] expanded = AdbSpoofPolicy.appendNameColumn(new String[]{"value"});
        assertEquals(2, expanded.length);
        assertEquals("value", expanded[0]);
        assertEquals("name", expanded[1]);

        assertTrue(AdbSpoofPolicy.isUsbStateAction("android.hardware.usb.action.USB_STATE"));
        assertFalse(AdbSpoofPolicy.isUsbStateAction("android.intent.action.BATTERY_CHANGED"));

        assertTrue(AdbSpoofPolicy.isAdbNotificationChannel("DEVELOPER"));
        assertTrue(AdbSpoofPolicy.isAdbNotificationChannel("DEVELOPER_IMPORTANT"));
        assertFalse(AdbSpoofPolicy.isAdbNotificationChannel("USB"));

        System.out.println("PASS: AdbSpoofPolicyTest");
    }

    private static void assertTrue(boolean condition) {
        if (!condition) throw new AssertionError("Expected true");
    }

    private static void assertFalse(boolean condition) {
        if (condition) throw new AssertionError("Expected false");
    }

    private static void assertNull(Object value) {
        if (value != null) throw new AssertionError("Expected null, got " + value);
    }

    private static void assertEquals(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }
}
