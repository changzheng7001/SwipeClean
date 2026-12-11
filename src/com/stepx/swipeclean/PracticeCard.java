package com.stepx.swipeclean;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import java.util.function.Consumer;

/** Self-contained demo scenes; never uses MediaStore or the real deck. */
final class PracticeCard extends View {
    static final int RECEIVE = 0, SWIPE = 1, UNDO = 2, CALENDAR = 3, REVIEW = 4;
    private final int mode;
    private final DeckMotion.Direction expected;
    private final Runnable success;
    private final Consumer<String> hint;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF frame = new RectF();
    private final Path path = new Path();
    private float startX, startY, x, y, density;
    private int firstDay = -1, lastDay = -1;
    private boolean complete, tracking, busy;
    private ValueAnimator animation;

    PracticeCard(Context context, int mode, DeckMotion.Direction expected, Runnable success, Consumer<String> hint) {
        super(context);
        this.mode = mode;
        this.expected = expected;
        this.success = success;
        this.hint = hint;
        density = getResources().getDisplayMetrics().density;
        setContentDescription(mode == CALENDAR ? "示例日历，可横向拖选" : "示例照片练习");
        setFocusable(true);
        setClickable(true);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (busy || complete) return true;
                getParent().requestDisallowInterceptTouchEvent(true);
                startX = e.getX(); startY = e.getY();
                tracking = true;
                if (mode == CALENDAR) firstDay = lastDay = dayAt(startX);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!tracking) return true;
                if (mode == CALENDAR) lastDay = dayAt(e.getX());
                else if (mode == SWIPE || mode == UNDO) {
                    x = (e.getX() - startX) * .74f;
                    y = (e.getY() - startY) * .74f;
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                tracking = false;
                x = y = 0f;
                firstDay = lastDay = -1;
                getParent().requestDisallowInterceptTouchEvent(false);
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                getParent().requestDisallowInterceptTouchEvent(false);
                if (!tracking) return true;
                tracking = false;
                if (mode == CALENDAR) {
                    lastDay = dayAt(e.getX());
                    if (firstDay >= 0 && lastDay >= 0 && firstDay != lastDay) practice();
                    else retry("从一个日期按住，滑过另一个日期再松手。");
                } else if (mode == SWIPE || mode == UNDO) {
                    DeckMotion.Direction released = new DeckMotion(0).release(e.getX() - startX, e.getY() - startY, 27 * density);
                    if (released == expected) practice();
                    else retry("再试一次，沿箭头方向多划一点。");
                } else {
                    performClick();
                }
                return true;
            default: return true;
        }
    }

    @Override public boolean performClick() {
        super.performClick();
        if (mode == RECEIVE || mode == REVIEW) practice();
        return true;
    }

    void practice() {
        if (complete || busy) return;
        busy = true;
        if (mode == CALENDAR) {
            if (firstDay == lastDay || firstDay < 0 || lastDay < 0) { firstDay = 1; lastDay = 4; }
            complete();
            return;
        }
        final float priorX = x, priorY = y;
        float targetX = 0, targetY = 0;
        if (mode == RECEIVE) x = getWidth() * .65f;
        if (mode == UNDO) {
            targetX = getWidth() * .87f;
        } else if (mode == SWIPE) {
            if (expected == DeckMotion.Direction.LEFT) targetX = -getWidth() * .58f;
            else targetY = getHeight() * (expected == DeckMotion.Direction.UP ? -.56f : .56f);
        }
        final float fromX = mode == RECEIVE ? x : priorX, fromY = priorY, endX = targetX, endY = targetY;
        animation = ValueAnimator.ofFloat(0f, 1f);
        animation.setDuration(350L);
        animation.addUpdateListener(a -> {
            float t = DeckMotion.softSettle((float) a.getAnimatedValue());
            x = fromX + (endX - fromX) * t;
            y = fromY + (endY - fromY) * t;
            if (a.getAnimatedFraction() >= 1f) complete();
            invalidate();
        });
        animation.start();
    }

    private void retry(String text) {
        x = y = 0;
        firstDay = lastDay = -1;
        hint.accept(text);
        invalidate();
    }

    private void complete() {
        if (complete) return;
        complete = true;
        busy = false;
        invalidate();
        success.run();
    }

    @Override protected void onDetachedFromWindow() {
        if (animation != null) animation.cancel();
        super.onDetachedFromWindow();
    }

    private int dayAt(float pixel) {
        float margin = 12f * density;
        return Math.max(0, Math.min(6, (int) ((pixel - margin) / ((getWidth() - margin * 2f) / 7f))));
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth(), h = getHeight();
        if (w <= 0f || h <= 0f) return;
        frame.set(0, 0, w, h);
        paint.setShader(new LinearGradient(0, 0, w, h, new int[]{0x88356086, 0x88243F4C, 0xAB201D42}, null, Shader.TileMode.CLAMP));
        c.drawRoundRect(frame, 21 * density, 21 * density, paint);
        paint.setShader(null);
        if (mode == CALENDAR) {
            float m = 12 * density, cell = (w - m * 2f) / 7f;
            for (int i = 0; i < 7; i++) {
                boolean chosen = firstDay >= 0 && i >= Math.min(firstDay, lastDay) && i <= Math.max(firstDay, lastDay);
                paint.setColor(chosen ? 0xE4A9EEDC : 0x653A6C8F);
                frame.set(m + i * cell + 2, h * .37f, m + (i+1) * cell - 2, h * .65f);
                c.drawRoundRect(frame, 9 * density, 9 * density, paint);
                text(c, Integer.toString(i + 8), frame.centerX(), frame.centerY() + 5*density, 14*density,
                        chosen ? 0xFF163041 : 0xFFF2FFFF);
            }
            return;
        }

        float cx = w * .5f, cy = h * .49f, cardW = w * .32f, cardH = h * .51f;
        if (mode == RECEIVE && !busy && !complete) photo(c, w * .72f, cy, cardW, cardH, 0xFF49B1C3);
        else if (mode == UNDO) {
            // After a previous 'up' practice, the returning card comes from the upper pile.
            float pull = Math.min(1f, Math.max(0f, x / (w * .7f)));
            if (tracking || busy || complete) photo(c, cx, cy - h * .57f * (1f - pull), cardW, cardH, 0xFFB56C9A);
            if (!complete) photo(c, cx + x, cy + y, cardW, cardH, 0xFF49B1C3);
        } else {
            if (mode == SWIPE) photo(c, cx + w * .22f, cy + 5*density, cardW * .95f, cardH * .94f, 0xFF586EA4);
            if (!complete || mode != SWIPE) photo(c, cx + x, cy + y, cardW, cardH, 0xFF49B1C3);
        }
        String arrow = mode == REVIEW ? "点一下，确认示例"
                : mode == RECEIVE ? "点右侧照片，递入一张"
                : expected == DeckMotion.Direction.LEFT ? "←  向左稍后"
                : expected == DeckMotion.Direction.UP ? "↑  向上标记"
                : expected == DeckMotion.Direction.DOWN ? "↓  向下保留" : "→  向右撤回";
        text(c, complete ? "✓  已完成" : arrow, cx, h * .89f, 13*density,
                complete ? 0xFFADFFE3 : 0xFFEAF6FF);
    }

    private void photo(Canvas c, float x, float y, float w, float h, int tone) {
        frame.set(x - w/2f, y - h/2f, x + w/2f, y + h/2f);
        paint.setShader(new LinearGradient(frame.left, frame.top, frame.right, frame.bottom,
                tone, 0xFF17374E, Shader.TileMode.CLAMP));
        c.drawRoundRect(frame, 11*density, 11*density, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(0xAEEDF8FF);
        paint.setStrokeWidth(density);
        c.drawRoundRect(frame, 11*density, 11*density, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xCFFFF5BE);
        c.drawCircle(x + w*.19f, y - h*.21f, w*.075f, paint);
        path.reset();
        path.moveTo(frame.left+3*density, y+h*.32f);
        path.lineTo(x-w*.14f, y-h*.10f);
        path.lineTo(x+w*.04f, y+h*.08f);
        path.lineTo(x+w*.19f, y-h*.016f);
        path.lineTo(frame.right-3*density, y+h*.28f);
        path.lineTo(frame.right-3*density, frame.bottom-4*density);
        path.lineTo(frame.left+3*density, frame.bottom-4*density);
        path.close();
        paint.setColor(0xDB73D8C8);
        c.drawPath(path, paint);
    }

    private void text(Canvas c, String value, float x, float y, float size, int color) {
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTextAlign(Paint.Align.CENTER);
        c.drawText(value, x, y, paint);
    }
}
