package moe.frisk.myhooks.youtube;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.SystemClock;

import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ImageDownload implements Closeable {
    private static final Pattern FIFE_SIZE = Pattern.compile("=(?:s|w|h)\\d+(?:[-=][^/]*)?$");
    private static final Pattern FIFE_DIRECTORY = Pattern.compile("/(?:s|w|h)\\d+(?:-[^/]*)?/(?=[^/]+$)");
    private static final Pattern VIDEO = Pattern.compile(
        "^/(vi|vi_webp)/([a-zA-Z0-9_-]{11})/(?:default|mqdefault|hqdefault|sddefault|maxresdefault|hq720)"
        + "(_live|_custom_\\d+)?\\.(?:jpg|webp)$");
    private static final long LIMIT = 96L * 1024 * 1024;

    final File file;
    final String mime;
    final String extension;
    final int width, height;

    private ImageDownload(File file, BitmapFactory.Options bounds, String extension) {
        this.file = file;
        this.mime = bounds.outMimeType;
        this.extension = extension;
        this.width = bounds.outWidth;
        this.height = bounds.outHeight;
    }

    static boolean isImageUrl(String value) {
        if (value == null || !value.startsWith("https://")) return false;
        Uri uri = Uri.parse(value);
        String host = uri.getHost();
        if (host == null || !host.equalsIgnoreCase(uri.getEncodedAuthority())) return false;
        host = host.toLowerCase(Locale.ROOT);
        return host.endsWith(".ytimg.com") || host.endsWith(".ggpht.com")
            || host.endsWith(".googleusercontent.com");
    }

    private static Set<String> candidates(List<String> urls) {
        Set<String> originals = new LinkedHashSet<>();
        Set<String> alternatives = new LinkedHashSet<>();
        Set<String> requested = new LinkedHashSet<>();
        for (int i = urls.size() - 1; i >= 0; i--) {
            String url = urls.get(i);
            if (!isImageUrl(url)) continue;
            requested.add(url);
            Uri uri = Uri.parse(url);
            String path = uri.getEncodedPath();
            if (path == null || path.endsWith("/")) continue;
            if (uri.getHost().endsWith(".ytimg.com")) {
                Matcher video = VIDEO.matcher(path);
                if (!video.matches()) continue;
                // Size-specific query parameters also resize the maxres response.
                String base = "https://" + uri.getHost();
                addVideoVariant(originals, base, video, "maxresdefault");
                addVideoVariant(alternatives, base, video, "hq720");
                addVideoVariant(alternatives, base, video, "sddefault");
                addVideoVariant(alternatives, base, video, "hqdefault");
            } else {
                Matcher size = FIFE_SIZE.matcher(path);
                Matcher directory = FIFE_DIRECTORY.matcher(path);
                String full = size.find() ? path.substring(0, size.start()) + "=s0"
                    : directory.find() ? directory.replaceFirst("/s0/") : path + "=s0";
                originals.add(uri.buildUpon().encodedPath(full).build().toString());
            }
        }
        originals.addAll(alternatives);
        originals.addAll(requested);
        return originals;
    }

    private static void addVideoVariant(Set<String> urls, String base, Matcher video, String quality) {
        String file = video.group(2) + "/" + quality + (video.group(3) == null ? "" : video.group(3));
        if ("vi_webp".equals(video.group(1))) urls.add(base + "/vi_webp/" + file + ".webp");
        urls.add(base + "/vi/" + file + ".jpg");
    }

    static ImageDownload fetch(Context context, List<String> urls, int previewWidth, int previewHeight, boolean animated) {
        if (urls.isEmpty()) return null;
        long deadline = SystemClock.elapsedRealtime() + 25_000;
        File file = null;
        try {
            file = File.createTempFile("myhooks-youtube-", ".image", context.getCacheDir());
            // Rewriting an animation URL as a thumbnail can turn it into a still image.
            Iterable<String> sources = animated ? urls : candidates(urls);
            for (String url : sources) {
                if (SystemClock.elapsedRealtime() >= deadline) break;
                try {
                    download(url, file, deadline);
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(file.getPath(), bounds);
                    String ext = extension(bounds.outMimeType);
                    if (ext == null || bounds.outWidth <= 0 || bounds.outHeight <= 0
                        || (long) bounds.outWidth * bounds.outHeight < (long) previewWidth * previewHeight) continue;
                    // Some unavailable YouTube video variants return a 120x90 placeholder with HTTP 200.
                    if (bounds.outWidth == 120 && bounds.outHeight == 90 && !urls.contains(url)) continue;
                    ImageDownload image = new ImageDownload(file, bounds, ext);
                    file = null;
                    return image;
                } catch (IOException ignored) { }
            }
        } catch (IOException | RuntimeException ignored) {
            // The already loaded bitmap is still available offline.
        } finally {
            if (file != null) file.delete();
        }
        return null;
    }

    private static String extension(String mime) {
        if (mime == null) return null;
        switch (mime) {
            case "image/jpeg": return ".jpg";
            case "image/png": return ".png";
            case "image/gif": return ".gif";
            case "image/webp": return ".webp";
            case "image/avif": return ".avif";
            case "image/heif": return ".heif";
            case "image/heic": return ".heic";
            default: return null;
        }
    }

    private static void download(String url, File file, long deadline) throws IOException {
        URL next = new URL(url);
        for (int i = 0; i < 4 && isImageUrl(next.toString()); i++) {
            int remaining = (int) (deadline - SystemClock.elapsedRealtime());
            if (remaining <= 0) break;
            HttpURLConnection conn = (HttpURLConnection) next.openConnection();
            try {
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(Math.min(remaining, 5000));
                conn.setReadTimeout(Math.min(remaining, 8000));
                int status = conn.getResponseCode();
                if (status >= 300 && status < 400) {
                    String location = conn.getHeaderField("Location");
                    if (location == null) throw new IOException("Missing redirect");
                    next = new URL(next, location);
                    continue;
                }
                if (status != HttpURLConnection.HTTP_OK) throw new IOException("Image HTTP " + status);
                long expected = conn.getContentLengthLong();
                if (expected > LIMIT) throw new IOException("Image too large");
                try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(file)) {
                    byte[] buffer = new byte[32768];
                    long size = 0;
                    int n;
                    while ((n = in.read(buffer)) != -1) {
                        size += n;
                        if (size > LIMIT || SystemClock.elapsedRealtime() >= deadline) throw new IOException("Image limit");
                        out.write(buffer, 0, n);
                    }
                    if (size == 0 || (expected >= 0 && expected != size)) throw new IOException("Incomplete image");
                }
                return;
            } finally {
                conn.disconnect();
            }
        }
        throw new IOException("Image request did not finish");
    }

    void copyTo(OutputStream out) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[32768];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
        }
    }

    @Override public void close() { file.delete(); }
}
