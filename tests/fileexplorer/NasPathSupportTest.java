package moe.frisk.myhooks.fileexplorer;

import java.util.Arrays;
import java.util.List;

public final class NasPathSupportTest {

    public static void main(String[] args) {
        testNormalizeWindowsAndSlashRoot();
        testNormalizeXiaomiRootDriveFormat();
        testNormalizeRelativeAndNoLeadingSlashRoot();
        testBuildSegmentPaths();
        testHistoryOperations();
        testBrowseHistoryCollapsing();
        System.out.println("NasPathSupportTest passed");
    }

    private static void testNormalizeWindowsAndSlashRoot() {
        assertEq("/C:/Users/me/outputs/apk/release",
            NasPathSupport.normalizePath("C:\\Users\\me\\outputs\\apk\\release\\", "/C:"));
        assertEq("/C:/Users/me/outputs",
            NasPathSupport.normalizePath("/C://Users//me//outputs/", "/C:"));
        assertEq("/C:/Users/me",
            NasPathSupport.normalizePath("Users/me", "/C:"));
        assertEq("/D:/Work",
            NasPathSupport.normalizePath("D:\\Work\\", "/C:"));
        assertEq("/C:",
            NasPathSupport.normalizePath("/C:/", "/C:"));
        assertEq(null,
            NasPathSupport.normalizePath("   ", "/C:"));
    }

    private static void testNormalizeXiaomiRootDriveFormat() {
        assertEq("/root_c/Users/Frisk1127/Projects/app/release",
            NasPathSupport.normalizePath("C:\\Users\\Frisk1127\\Projects\\app\\release\\", "/root_c"));
        assertEq("/root_d/Work",
            NasPathSupport.normalizePath("D:/Work/", "/root_c"));
        assertEq("/root_c",
            NasPathSupport.normalizePath("C:\\", "/root_c"));
        assertEq("/root_c/Users/Frisk1127",
            NasPathSupport.normalizePath("Users/Frisk1127", "/root_c"));
    }

    private static void testNormalizeRelativeAndNoLeadingSlashRoot() {
        assertEq("C:/Users/me",
            NasPathSupport.normalizePath("/C:/Users/me", "C:"));
        assertEq("C:/Users/me",
            NasPathSupport.normalizePath("Users\\me", "C:"));
        assertEq("/share/movies/2026",
            NasPathSupport.normalizePath("movies/2026", "/share"));
    }

    private static void testBuildSegmentPaths() {
        List<String> segments = NasPathSupport.buildSegmentPaths("/root_c", "/root_c/Users/me/release");
        assertEq(
            Arrays.asList("/root_c", "/root_c/Users", "/root_c/Users/me", "/root_c/Users/me/release"),
            segments
        );

        List<String> crossDrive = NasPathSupport.buildSegmentPaths("/root_c", "/root_d/Work");
        assertEq(Arrays.asList("/root_c", "/root_d/Work"), crossDrive);

        assertEq("release", NasPathSupport.extractDisplayName("/root_c/Users/me/release/"));
        assertTrue(NasPathSupport.isUnderRoot("/root_c/Users/me", "/root_c"));
        assertTrue(!NasPathSupport.isUnderRoot("/root_d/Work", "/root_c"));
    }

    private static void testHistoryOperations() {
        String h = "";
        h = NasPathSupport.recordHistory(h, "/root_c/a", 3);
        h = NasPathSupport.recordHistory(h, "/root_c/b", 3);
        h = NasPathSupport.recordHistory(h, "/root_c/c", 3);
        h = NasPathSupport.recordHistory(h, "/root_c/d", 3);
        assertEq(Arrays.asList("/root_c/d", "/root_c/c", "/root_c/b"), NasPathSupport.decodeHistory(h));

        h = NasPathSupport.recordHistory(h, "/root_c/b", 3);
        assertEq(Arrays.asList("/root_c/b", "/root_c/d", "/root_c/c"), NasPathSupport.decodeHistory(h));

        h = NasPathSupport.removeHistory(h, "/root_c/d");
        assertEq(Arrays.asList("/root_c/b", "/root_c/c"), NasPathSupport.decodeHistory(h));
    }

    private static void testBrowseHistoryCollapsing() {
        String h = "";
        h = NasPathSupport.recordHistory(h, "/root_c/Users", 5, true);
        h = NasPathSupport.recordHistory(h, "/root_c/Users/me", 5, true);
        h = NasPathSupport.recordHistory(h, "/root_c/Users/me/release", 5, true);
        assertEq(Arrays.asList("/root_c/Users/me/release"), NasPathSupport.decodeHistory(h));

        // Navigating back up keeps the deep path on top.
        h = NasPathSupport.recordHistory(h, "/root_c/Users/me", 5, true);
        assertEq(Arrays.asList("/root_c/Users/me/release"), NasPathSupport.decodeHistory(h));

        // Entering a sibling branch adds a separate entry.
        h = NasPathSupport.recordHistory(h, "/root_c/Users/me/debug", 5, true);
        assertEq(Arrays.asList("/root_c/Users/me/debug", "/root_c/Users/me/release"), NasPathSupport.decodeHistory(h));
    }

    private static void assertEq(Object expected, Object actual) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("Expected " + expected + " but got " + actual);
        }
    }

    private static void assertTrue(boolean cond) {
        if (!cond) {
            throw new AssertionError("Expected true");
        }
    }
}
