package com.stepx.swipegallery;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.widget.TextView;

final class Glass {
    private Glass() {}
    static int dp(Context ctx, float dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }
    static GradientDrawable panel(Context ctx, float radius) {
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xdd263748, 0xd61c2535, 0xe314202c});
        fill.setCornerRadius(dp(ctx, radius));
        fill.setStroke(dp(ctx, 1), 0x80def2ff);
        return fill;
    }
    static TextView label(Context ctx, CharSequence title, int size) {
        TextView text = new TextView(ctx);
        text.setText(title);
        text.setTextColor(Color.WHITE);
        text.setTextSize(size);
        text.setGravity(Gravity.CENTER);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setShadowLayer(dp(ctx, 2), 0, dp(ctx, 1), 0xdd000000);
        return text;
    }
    static Drawable iconBackground(Context ctx, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x50D9FAFF), softPill(ctx, radius), null);
    }

    static Drawable softPill(Context ctx, int radius) {
        GradientDrawable body = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xD62A3746, 0xA8121C28});
        body.setCornerRadius(dp(ctx, radius));
        body.setStroke(Math.max(1, dp(ctx, 1)), 0x39E3F6FF);
        return body;
    }

    static TextView control(Context ctx, CharSequence title) {
        TextView text = label(ctx, title, 15);
        text.setMinHeight(dp(ctx, 48));
        text.setMinWidth(dp(ctx, 48));
        text.setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0);
        text.setBackground(new RippleDrawable(ColorStateList.valueOf(0x4ebfeaff), panel(ctx, 22), null));
        return text;
    }
}
