package moe.frisk.myhooks.youtube;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import moe.frisk.myhooks.hook.Hooks;
import moe.frisk.myhooks.util.AndroidUi;

final class ImageStore {
    private static final String ALBUM = Environment.DIRECTORY_PICTURES + "/YouTube";
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor();

    private interface Writer {
        void write(OutputStream out) throws IOException;
    }

    static void save(Context context, Bitmap snapshot, List<String> urls, boolean animated) {
        if (!urls.isEmpty()) AndroidUi.toast(context, animated ? "正在获取动图" : "正在获取高清图片");
        WRITER.execute(() -> {
            try (ImageDownload image = ImageDownload.fetch(context, urls, snapshot.getWidth(), snapshot.getHeight(), animated)) {
                String name = "YouTube-" + UUID.randomUUID() + (image != null ? image.extension : ".png");
                String mime = image != null ? image.mime : "image/png";
                Writer writer = image != null ? image::copyTo : out -> write(snapshot, out);
                if (Build.VERSION.SDK_INT >= 29) {
                    writeMedia(context.getContentResolver(), name, mime, writer);
                } else {
                    writeLegacy(context, name, mime, writer);
                }
                String details = image != null ? "已保存图片 " + image.width + "×" + image.height
                    : (animated ? "动图源文件不可用，已保存当前帧 " : "已保存预览图 ") + snapshot.getWidth() + "×" + snapshot.getHeight();
                AndroidUi.toast(context, details + " · " + ALBUM);
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                Hooks.log(e);
                AndroidUi.toast(context, "保存图片失败，请检查存储空间和权限");
            } finally {
                snapshot.recycle();
            }
        });
    }

    private static void writeMedia(ContentResolver resolver, String name, String mime, Writer writer) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Images.Media.MIME_TYPE, mime);
        values.put(MediaStore.Images.Media.RELATIVE_PATH, ALBUM);
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("Could not create image");
        boolean published = false;
        try {
            try (OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) throw new IOException("Could not open image");
                writer.write(out);
            }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            if (resolver.update(uri, values, null, null) != 1) throw new IOException("Could not publish image");
            published = true;
        } finally {
            if (!published) resolver.delete(uri, null, null);
        }
    }

    private static void writeLegacy(Context context, String name, String mime, Writer writer) throws IOException {
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "YouTube");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Could not create " + dir);
        File file = new File(dir, name);
        boolean complete = false;
        try {
            try (OutputStream out = new FileOutputStream(file)) {
                writer.write(out);
            }
            complete = true;
        } finally {
            if (!complete) file.delete();
        }
        MediaScannerConnection.scanFile(context, new String[]{file.getPath()}, new String[]{mime}, null);
    }

    private static void write(Bitmap bitmap, OutputStream out) throws IOException {
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
            throw new IOException("Could not write PNG");
        }
    }
}
