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

/** Tinted optical layers over a truly transparent window, without screen capture or a global blur. */
final class Glass {
    private Glass() {}

    static Drawable panel(float density, int radius, boolean legible) {
        float round = radius * density;
        GradientDrawable body = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                legible ? new int[]{0xCA28313E, 0xA1111722, 0xB3213540}
                        : new int[]{0x6B415662, 0x4A232B39, 0x64464469});
        body.setCornerRadius(round);
        body.setStroke(Math.max(1, Math.round(density)), 0x64EBF6FE);
        GradientDrawable sheen = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x31FFFFFF, 0x08FFFFFF, Color.TRANSPARENT, 0x07C8FBFF});
        sheen.setCornerRadius(Math.max(0f, round - density));
        LayerDrawable out = new LayerDrawable(new Drawable[]{body, sheen});
        int inset = Math.max(1, Math.round(density));
        out.setLayerInset(1, inset, inset, inset, inset);
        return out;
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
