package com.stepx.swipeclean;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;

/** Frosts only the active photo under a capsule. Never samples the window or any other app. */
final class PhotoGlass extends Drawable {
    private final View anchor, viewport;
    private final float radius;
    private final int[] anchorLocation = new int[2], viewportLocation = new int[2];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF imageRect = new RectF();
    private final Path mask = new Path();
    private Bitmap blurred;
    private int imageWidth, imageHeight;
    private int opacity = 218;
    private boolean complete, enabled;

    PhotoGlass(View anchor, View viewport, float radius) {
        this.anchor = anchor;
        this.viewport = viewport;
        this.radius = radius;
    }

    void sample(Bitmap sample, int w, int h) {
        blurred = sample;
        imageWidth = w;
        imageHeight = h;
        invalidateSelf();
    }

    void setComplete(boolean complete) {
        this.complete = complete;
        invalidateSelf();
    }

    void setFrostVisible(boolean visible) {
        enabled = visible;
        invalidateSelf();
    }

    @Override public void draw(Canvas canvas) {
        int w = viewport.getWidth(), h = viewport.getHeight();
        if (!enabled || blurred == null || w == 0 || h == 0 || imageWidth == 0 || imageHeight == 0) return;
        float sx = w / (float) imageWidth, sy = h / (float) imageHeight;
        float scale = PhotoPresentation.shouldFill(complete, w, h, imageWidth, imageHeight)
                ? Math.max(sx, sy) : Math.min(sx, sy);
        float width = imageWidth * scale, height = imageHeight * scale;
        anchor.getLocationInWindow(anchorLocation);
        viewport.getLocationInWindow(viewportLocation);
        float x = (w - width) / 2f + viewportLocation[0] - anchorLocation[0];
        float y = (h - height) / 2f + viewportLocation[1] - anchorLocation[1];
        imageRect.set(x, y, x + width, y + height);
        if (!RectF.intersects(imageRect, new RectF(getBounds()))) return;
        mask.reset();
        mask.addRoundRect(getBounds().left, getBounds().top, getBounds().right, getBounds().bottom,
                radius, radius, Path.Direction.CW);
        int restore = canvas.save();
        canvas.clipPath(mask);
        paint.setAlpha(opacity);
        canvas.drawBitmap(blurred, null, imageRect, paint);
        canvas.restoreToCount(restore);
    }

    @Override public void setAlpha(int alpha) { opacity = alpha; invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    /** A bounded, tiny photo copy. Run off the UI thread. */
    static Bitmap makeSample(Bitmap source) {
        float scale = Math.min(1f, 88f / Math.max(source.getWidth(), source.getHeight()));
        int w = Math.max(1, Math.round(source.getWidth() * scale));
        int h = Math.max(1, Math.round(source.getHeight() * scale));
        Bitmap tiny = Bitmap.createScaledBitmap(source, w, h, true);
        int[] a = new int[w * h], b = new int[w * h];
        tiny.getPixels(a, 0, w, 0, 0, w, h);
        for (int i = 0; i < 2; i++) {
            pass(a, b, w, h, true);
            pass(b, a, w, h, false);
        }
        return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888);
    }

    private static void pass(int[] from, int[] to, int w, int h, boolean horizontal) {
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int a = 0, r = 0, g = 0, b = 0;
                for (int i = -2; i <= 2; i++) {
                    int xx = horizontal ? Math.min(w - 1, Math.max(0, x + i)) : x;
                    int yy = horizontal ? y : Math.min(h - 1, Math.max(0, y + i));
                    int argb = from[yy * w + xx], alpha = argb >>> 24;
                    a += alpha;
                    r += ((argb >>> 16) & 255) * alpha;
                    g += ((argb >>> 8) & 255) * alpha;
                    b += (argb & 255) * alpha;
                }
                if (a == 0) to[y * w + x] = 0;
                else to[y * w + x] = ((a / 5) << 24) | ((r / a) << 16) | ((g / a) << 8) | (b / a);
            }
        }
    }
}
