package moe.frisk.myhooks.fileexplorer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class NasPathSupport {

    static final int MAX_HISTORY = 10;

    private NasPathSupport() {
    }

    public static String normalizePath(String rawInput, String rootPath) {
        if (rawInput == null) {
            return null;
        }
        String input = rawInput.trim().replace('\\', '/');
        while (input.contains("//")) {
            input = input.replace("//", "/");
        }
        if (input.isEmpty()) {
            return null;
        }
        if (input.length() > 1 && input.endsWith("/")) {
            input = trimTrailingSlashes(input);
        }

        String cleanRoot = cleanRoot(rootPath);
        if (cleanRoot.isEmpty()) {
            return input;
        }

        // Map Windows drive paths (e.g. C:\Users\...) to /root_c/Users/... when NAS uses /root_<drive>.
        if (isXiaomiRootDriveFormat(cleanRoot)) {
            String mapped = mapWindowsDriveToXiaomiRoot(input);
            if (mapped != null) {
                return mapped;
            }
        }

        if (isSameOrChild(input, cleanRoot)) {
            return input;
        }

        if (cleanRoot.startsWith("/") && !input.startsWith("/")) {
            String withSlash = "/" + input;
            if (isSameOrChild(withSlash, cleanRoot)) {
                return withSlash;
            }
            if (hasDrivePrefix(input)) {
                return withSlash;
            }
            return joinPath(cleanRoot, input);
        }

        if (!cleanRoot.startsWith("/") && input.startsWith("/")) {
            String withoutSlash = input.substring(1);
            if (isSameOrChild(withoutSlash, cleanRoot)) {
                return withoutSlash;
            }
            return input;
        }

        if (!input.startsWith("/") && !hasDrivePrefix(input)) {
            return joinPath(cleanRoot, input);
        }

        return input;
    }

    public static List<String> buildSegmentPaths(String rootPath, String targetPath) {
        List<String> segments = new ArrayList<>();
        String cleanRoot = cleanRoot(rootPath);
        if (targetPath == null || targetPath.isEmpty()) {
            if (!cleanRoot.isEmpty()) {
                segments.add(cleanRoot);
            }
            return segments;
        }
        if (cleanRoot.isEmpty()) {
            segments.add(targetPath);
            return segments;
        }

        segments.add(cleanRoot);
        if (cleanRoot.equals(targetPath)) {
            return segments;
        }

        if (!isChildOf(targetPath, cleanRoot)) {
            segments.add(targetPath);
            return segments;
        }

        String relative = "/".equals(cleanRoot)
            ? targetPath.substring(1)
            : targetPath.substring(cleanRoot.length() + 1);
        String current = cleanRoot;
        for (String part : relative.split("/")) {
            if (part.isEmpty()) {
                continue;
            }
            current = joinPath(current, part);
            segments.add(current);
        }
        return segments;
    }

    public static boolean isUnderRoot(String targetPath, String rootPath) {
        String cleanRoot = cleanRoot(rootPath);
        if (cleanRoot.isEmpty() || targetPath == null || targetPath.isEmpty()) {
            return false;
        }
        return isSameOrChild(targetPath, cleanRoot);
    }

    public static String extractDisplayName(String path) {
        if (path == null || path.isEmpty()) {
            return "";
        }
        String trimmed = trimTrailingSlashes(path);
        int idx = trimmed.lastIndexOf('/');
        if (idx < 0 || idx == trimmed.length() - 1) {
            return trimmed;
        }
        return trimmed.substring(idx + 1);
    }

    public static List<String> decodeHistory(String serialized) {
        if (serialized == null || serialized.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> result = new ArrayList<>();
        for (String line : serialized.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !result.contains(trimmed)) {
                result.add(trimmed);
            }
        }
        return result;
    }

    public static String recordHistory(String serialized, String path, int maxEntries) {
        return recordHistory(serialized, path, maxEntries, false);
    }

    public static String recordHistory(String serialized, String path, int maxEntries, boolean fromBrowse) {
        if (path == null || path.trim().isEmpty()) {
            return serialized == null ? "" : serialized;
        }
        String clean = path.trim();
        List<String> items = new ArrayList<>(decodeHistory(serialized));

        if (fromBrowse && !items.isEmpty()) {
            String top = items.get(0);
            // Navigating back up to a parent of the latest deep path should keep the deep path on top.
            if (isChildOf(top, clean)) {
                return serializeHistory(items);
            }
            // Drilling down through intermediate folders replaces the just-visited parent entry.
            if (isChildOf(clean, top)) {
                items.remove(0);
            }
        }

        items.remove(clean);
        items.add(0, clean);
        while (items.size() > maxEntries) {
            items.remove(items.size() - 1);
        }
        return serializeHistory(items);
    }

    public static String removeHistory(String serialized, String path) {
        List<String> items = new ArrayList<>(decodeHistory(serialized));
        items.remove(path);
        return serializeHistory(items);
    }

    private static String serializeHistory(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(items.get(i));
        }
        return sb.toString();
    }

    private static boolean isXiaomiRootDriveFormat(String cleanRoot) {
        return cleanRoot.length() == 7
            && cleanRoot.startsWith("/root_")
            && Character.isLetter(cleanRoot.charAt(6));
    }

    private static String mapWindowsDriveToXiaomiRoot(String input) {
        String candidate = input.startsWith("/") ? input.substring(1) : input;
        if (!hasDrivePrefix(candidate)) {
            return null;
        }
        char drive = Character.toLowerCase(candidate.charAt(0));
        String rest = candidate.substring(2);
        if (rest.isEmpty() || "/".equals(rest)) {
            return "/root_" + drive;
        }
        if (rest.startsWith("/")) {
            return "/root_" + drive + rest;
        }
        return "/root_" + drive + "/" + rest;
    }

    private static String cleanRoot(String rootPath) {
        if (rootPath == null) {
            return "";
        }
        String clean = rootPath.trim().replace('\\', '/');
        while (clean.contains("//")) {
            clean = clean.replace("//", "/");
        }
        if (clean.length() > 1 && clean.endsWith("/")) {
            clean = trimTrailingSlashes(clean);
        }
        return clean;
    }

    private static String trimTrailingSlashes(String value) {
        int end = value.length();
        while (end > 1 && value.charAt(end - 1) == '/') {
            end--;
        }
        return value.substring(0, end);
    }

    private static boolean isSameOrChild(String path, String root) {
        return path.equals(root) || isChildOf(path, root);
    }

    private static boolean isChildOf(String path, String root) {
        if ("/".equals(root)) {
            return path.startsWith("/") && path.length() > 1;
        }
        return path.length() > root.length()
            && path.startsWith(root)
            && path.charAt(root.length()) == '/';
    }

    private static boolean hasDrivePrefix(String path) {
        return path.length() >= 2
            && Character.isLetter(path.charAt(0))
            && path.charAt(1) == ':';
    }

    private static String joinPath(String base, String child) {
        if ("/".equals(base)) {
            return "/" + child;
        }
        return base + "/" + child;
    }
}
