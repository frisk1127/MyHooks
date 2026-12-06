package moe.frisk.myhooks.youtube;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.LayerDrawable;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import moe.frisk.myhooks.hook.Reflect;

final class ImageHitTest {
    static final class Image {
        private final Bitmap bitmap;
        private final Drawable animation;
        final List<String> urls;

        private Image(Bitmap bitmap, Drawable animation, List<String> urls) {
            this.bitmap = bitmap;
            this.animation = animation;
            this.urls = urls;
        }

        static Image still(Bitmap bitmap) {
            return bitmap == null || bitmap.isRecycled() ? null : new Image(bitmap, null, GlideImageSources.urls(bitmap));
        }

        boolean isAnimated() { return animation != null; }

        int width() { return animation == null ? bitmap.getWidth() : animation.getIntrinsicWidth(); }
        int height() { return animation == null ? bitmap.getHeight() : animation.getIntrinsicHeight(); }

        Bitmap snapshot() {
            if (animation == null) return bitmap.copy(Bitmap.Config.ARGB_8888, false);
            Bitmap frame = Bitmap.createBitmap(width(), height(), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(frame);
            Rect bounds = animation.getBounds();
            canvas.scale((float) width() / bounds.width(), (float) height() / bounds.height());
            canvas.translate(-bounds.left, -bounds.top);
            animation.draw(canvas);
            return frame;
        }
    }

    private final LithoMounts litho;
    private Image image;
    private int minSize;

    ImageHitTest(LithoMounts litho) {
        this.litho = litho;
    }

    Image find(View root, float x, float y) {
        image = null;
        minSize = Math.round(32 * root.getResources().getDisplayMetrics().density);
        visit(root, x, y);
        return image;
    }

    private boolean visit(View view, float x, float y) {
        if (view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0
            || x < 0 || y < 0 || x >= view.getWidth() || y >= view.getHeight()) return false;
        Rect clip = view.getClipBounds();
        if (clip != null && !clip.contains((int) x, (int) y)) return false;
        if (view instanceof SurfaceView || view instanceof TextureView
            || isPlayer(view)) return true;

        x += view.getScrollX();
        y += view.getScrollY();
        if (view instanceof ImageView) {
            ImageView iv = (ImageView) view;
            if (iv.getImageAlpha() != 0) {
                float[] point = {x - iv.getPaddingLeft(), y - iv.getPaddingTop()};
                boolean allowPreview = !(iv instanceof ImageButton) && iv.getWidth() >= minSize && iv.getHeight() >= minSize;
                if (toLocal(iv.getImageMatrix(), point) && match(iv.getDrawable(), point[0], point[1], allowPreview)) return true;
            }
        } else if (view instanceof ViewGroup) {
            if (visitChildren((ViewGroup) view, x, y)) return true;
        }
        return view instanceof ImageButton || view.isOpaque() || view.isClickable() || view.isLongClickable();
    }

    private boolean visitChildren(ViewGroup group, float x, float y) {
        if (litho != null && litho.isHost(group)) {
            try {
                // Mounted drawables and actual child views share one drawing order.
                for (int i = litho.size(group) - 1; i >= 0; i--) {
                    Object item = litho.contentAt(group, i);
                    if (item instanceof View && child((View) item, x, y)) return true;
                    if (item instanceof Drawable) {
                        Drawable drawable = (Drawable) item;
                        Rect bounds = drawable.getBounds();
                        if (match(drawable, x, y, bounds.width() >= minSize && bounds.height() >= minSize)) return true;
                    }
                }
                return false;
            } catch (ReflectiveOperationException ignored) {
                // Other versions can still expose images as normal child views.
            }
        }
        int count = group.getChildCount();
        // A ViewPager can have no drawing-order table until custom ordering is enabled.
        boolean customOrder = count > 1 && (boolean) Reflect.callMethod(group, "isChildrenDrawingOrderEnabled");
        ArrayList<View> children = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int index = customOrder ? (int) Reflect.callMethod(group, "getChildDrawingOrder", new Class<?>[]{int.class, int.class}, count, i) : i;
            children.add(group.getChildAt(index));
        }
        children.sort(Comparator.comparingDouble(View::getZ));
        for (int i = children.size() - 1; i >= 0; i--) {
            if (child(children.get(i), x, y)) return true;
        }
        return false;
    }

    private boolean child(View view, float x, float y) {
        float[] point = {x - view.getLeft(), y - view.getTop()};
        return toLocal(view.getMatrix(), point) && visit(view, point[0], point[1]);
    }

    private static boolean toLocal(Matrix transform, float[] point) {
        if (transform.isIdentity()) return true;
        Matrix inverse = new Matrix();
        if (!transform.invert(inverse)) return false;
        inverse.mapPoints(point);
        return true;
    }

    private static boolean isPlayer(View view) {
        if (view.getId() == View.NO_ID) return false;
        try {
            switch (view.getResources().getResourceEntryName(view.getId())) {
                case "inline_player_container":
                case "player_container":
                case "player_view":
                case "player_overlays":
                case "reel_player_overlay_root":
                case "reel_player_page_container":
                    return true;
            }
        } catch (Resources.NotFoundException ignored) { }
        return false;
    }

    private boolean match(Drawable drawable, float x, float y, boolean allowPreview) {
        if (drawable == null || !drawable.isVisible() || drawable.getAlpha() == 0
            || x < drawable.getBounds().left || x >= drawable.getBounds().right
            || y < drawable.getBounds().top || y >= drawable.getBounds().bottom) return false;
        Image found = source(drawable, x, y, 0);
        if (found == null) return false;
        // Small avatars can be narrower than toolbar icons. Require a known photo source there.
        if ((!allowPreview || found.width() < 32 || found.height() < 32)
            && found.urls.isEmpty()) return false;
        image = found;
        return true;
    }

    private static Image source(Drawable d, float x, float y, int depth) {
        if (d == null || depth > 8 || !d.isVisible() || d.getAlpha() == 0) return null;
        if (d instanceof BitmapDrawable) return Image.still(((BitmapDrawable) d).getBitmap());
        Object sequence = GlideImageSources.frameSequence(d);
        if (sequence != null && !d.getBounds().isEmpty() && d.getIntrinsicWidth() > 0 && d.getIntrinsicHeight() > 0) {
            return new Image(null, d, GlideImageSources.animationUrls(sequence));
        }
        if (d instanceof DrawableWrapper) return source(((DrawableWrapper) d).getDrawable(), x, y, depth + 1);
        if (d.getCurrent() != d) return source(d.getCurrent(), x, y, depth + 1);
        if (d instanceof LayerDrawable) {
            LayerDrawable layers = (LayerDrawable) d;
            for (int i = layers.getNumberOfLayers() - 1; i >= 0; i--) {
                Drawable layer = layers.getDrawable(i);
                if (!layer.getBounds().contains((int) Math.floor(x), (int) Math.floor(y))) continue;
                Image found = source(layer, x, y, depth + 1);
                if (found != null) return found;
            }
            return null;
        }

        // Elements uses app drawables that wrap the displayed image or hold the decoded Bitmap directly.
        for (Class<?> type = d.getClass(); type.getClassLoader() != Drawable.class.getClassLoader(); type = type.getSuperclass()) {
            Bitmap bitmap = null;
            Drawable child = null;
            try {
                for (Field f : type.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    if (Bitmap.class == f.getType()) {
                        f.setAccessible(true);
                        Bitmap value = (Bitmap) f.get(d);
                        if (value != null && bitmap != null && value != bitmap) return null;
                        if (value != null) bitmap = value;
                    } else if (Drawable.class.isAssignableFrom(f.getType())) {
                        f.setAccessible(true);
                        Drawable value = (Drawable) f.get(d);
                        if (value != null && child != null && value != child) return null;
                        if (value != null) child = value;
                    }
                }
            } catch (IllegalAccessException | RuntimeException | LinkageError ignored) {
                return null;
            }
            if (child != null && child != d) {
                Image nested = source(child, x, y, depth + 1);
                if (nested != null) return nested;
            }
            if (bitmap != null) return Image.still(bitmap);
        }
        return null;
    }
}
