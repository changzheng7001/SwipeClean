package com.stepx.swipeclean;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;

/** Tinted optical layers over a truly transparent window, without screen capture or a global blur. */
final class Glass {
    private Glass() {}

    static Drawable panel(float density, int radius, boolean legible) {
        float round = radius * density;
        GradientDrawable body = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                legible ? new int[]{0xDB364D61, 0xC6213044, 0xD12C4853}
                        : new int[]{0x7A83A4B8, 0x57273850, 0x84687585});
        body.setCornerRadius(round);
        body.setStroke(Math.max(1, Math.round(density)), 0x77E2F5FF);
        GradientDrawable sheen = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x37FFFFFF, 0x09FFFFFF, Color.TRANSPARENT, 0x1BC8FBFF});
        sheen.setCornerRadius(Math.max(0f, round - density));
        LayerDrawable out = new LayerDrawable(new Drawable[]{body, sheen});
        int inset = Math.max(1, Math.round(density));
        out.setLayerInset(1, inset, inset, inset, inset);
        return out;
    }
    static Drawable contrast(float density, int radius) {
        GradientDrawable backing = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xD1324659, 0xC20A1421, 0xD0203648});
        backing.setCornerRadius(radius * density);
        backing.setStroke(Math.max(1, Math.round(density)), 0xA0E6F6FF);
        GradientDrawable sheen = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x25FFFFFF, 0x00FFFFFF, 0x10D1F1FF});
        sheen.setCornerRadius(radius * density);
        return new LayerDrawable(new Drawable[]{backing, sheen});
    }

    static Drawable touch(float density, int radius) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(density * radius);
        return new RippleDrawable(ColorStateList.valueOf(0x46D8F5FF), null, mask);
    }

    static Drawable tintedTouch(float density, int radius, int color) {
        int rgb = color & 0x00FFFFFF;
        GradientDrawable body = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{rgb | 0x33_000000, rgb | 0x13_000000});
        body.setCornerRadius(density * radius);
        body.setStroke(Math.max(1, Math.round(density)), rgb | 0x47_000000);
        return new RippleDrawable(ColorStateList.valueOf(rgb | 0x60_000000), body, null);
    }

    static Drawable button(float density, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x49E4FBFF), panel(density, radius, false), null);
    }

    /** The highlight moves around the border with the finger; the photo pixels remain untouched. */
    static final class Rim extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF shape = new RectF();
        private final float radius, density;
        private float tiltX, tiltY;
        private int opacity = 255;

        Rim(float density, float radius) {
            this.density = density;
            this.radius = radius * density;
            paint.setStyle(Paint.Style.STROKE);
        }

        void tilt(float x, float y) {
            tiltX = Math.max(-1f, Math.min(1f, x));
            tiltY = Math.max(-1f, Math.min(1f, y));
            invalidateSelf();
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;
            shape.set(bounds);
            shape.inset(density, density);
            paint.setStrokeWidth(density);
            paint.setShader(null);
            paint.setColor(0x53E2F5FF);
            paint.setAlpha(opacity * 83 / 255);
            canvas.drawRoundRect(shape, radius, radius, paint);
            float x = shape.left + shape.width() * (.38f + .31f * tiltX);
            float y = shape.top + shape.height() * (.15f + .45f * tiltY);
            paint.setShader(new RadialGradient(x, y, Math.max(1f, shape.width() * .72f),
                    new int[]{0xCEFFFFFF, 0x75BBF5FF, 0x0089A9FC}, new float[]{0f, .38f, 1f},
                    Shader.TileMode.CLAMP));
            paint.setAlpha(opacity);
            paint.setStrokeWidth(1.6f * density);
            canvas.drawRoundRect(shape, radius, radius, paint);
        }

        @Override public void setAlpha(int alpha) { opacity = alpha; invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
