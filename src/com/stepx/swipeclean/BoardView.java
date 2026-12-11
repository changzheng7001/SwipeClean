package com.stepx.swipeclean;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/** A lightweight, read-only canvas. Cards and photos are never moved by overview gestures. */
final class BoardView extends View {
    private static final String[] NAMES = {"正在查看", "待清理", "保留", "稍后", "待递入"};
    private static final int[] COLORS = {0xFFC7F8EE, 0xFFFFB7CF, 0xFFB7F1D8, 0xFFFDDBB0, 0xFFBBCDFF};
    private final RectF rect = new RectF();
    private final Rect src = new Rect();
    private final Path clip = new Path();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final int[] counts = new int[BoardGeometry.SLOTS];
    private final Bitmap[][] thumbnails = new Bitmap[BoardGeometry.SLOTS][3];
    private final GestureDetector gesture;
    private final ScaleGestureDetector scale;
    private final boolean demo;
    private final Runnable exit;
    private java.util.function.IntConsumer stackTap;
    private Runnable practicePinch;
    private float practiceStart;
    private float zoom = .95f;
    private float panX, panY;
    private ValueAnimator demoAnimation;
    private boolean multiTouch;

    BoardView(Context context, boolean demo, Runnable exit) {
        super(context);
        this.demo = demo;
        this.exit = exit;
        setLayerType(View.LAYER_TYPE_HARDWARE, null);
        setFocusable(true);
        setClickable(!demo);
        if (demo) {
            counts[0] = 1; counts[1] = 2; counts[2] = 4; counts[3] = 3; counts[4] = 6;
        }
        updateDescription();
        gesture = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onScroll(MotionEvent first, MotionEvent current, float dx, float dy) {
                if (!scaleInProgress() && !multiTouch && current.getPointerCount() == 1) {
                    panX -= dx;
                    panY -= dy;
                    limitPan();
                    invalidate();
                }
                return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if (demo || multiTouch || stackTap == null) return false;
                int slot = slotAt(e);
                if (slot <= BoardGeometry.CENTER) return false;
                stackTap.accept(slot);
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (!multiTouch && slotAt(e) < 0) {
                    if (demo) playDemo(); else performClick();
                }
                return true;
            }
        });
        scale = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScaleBegin(ScaleGestureDetector ignored) {
                if (demoAnimation != null) demoAnimation.cancel();
                practiceStart = zoom;
                return true;
            }
            @Override public boolean onScale(ScaleGestureDetector detector) {
                float before = zoom;
                zoom = BoardGeometry.clampZoom(zoom * detector.getScaleFactor());
                if (practicePinch != null && zoom < practiceStart * .87f) {
                    Runnable done = practicePinch;
                    practicePinch = null;
                    done.run();
                }
                float ratio = zoom / before;
                float dx = detector.getFocusX() - getWidth() / 2f - panX;
                float dy = detector.getFocusY() - getHeight() / 2f - panY;
                panX += dx * (1f - ratio);
                panY += dy * (1f - ratio);
                limitPan();
                invalidate();
                return true;
            }
        });
        scale.setQuickScaleEnabled(false);
    }

    private int slotAt(MotionEvent e) {
        float factor = fit() * zoom;
        return BoardGeometry.hit(
                BoardGeometry.pixelToWorld(e.getX(), getWidth() / 2f + panX, factor),
                BoardGeometry.pixelToWorld(e.getY(), getHeight() / 2f + panY, factor));
    }

    void setPracticePinch(Runnable done) { practicePinch = done; }

    void setStackAction(java.util.function.IntConsumer action) { stackTap = action; }

    @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (demo || stackTap == null) return;
        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(R.id.open_trash_stack, "打开待清理复核"));
        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(R.id.open_keep_stack, "打开已保留复核"));
        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(R.id.open_later_stack, "处理稍后"));
        info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(R.id.open_incoming_stack, "查看待递入"));
    }

    @Override public boolean performAccessibilityAction(int action, android.os.Bundle args) {
        if (!demo && stackTap != null) {
            int slot = action == R.id.open_trash_stack ? BoardGeometry.TRASH : action == R.id.open_keep_stack ? BoardGeometry.KEEP
                    : action == R.id.open_later_stack ? BoardGeometry.LATER : action == R.id.open_incoming_stack ? BoardGeometry.INCOMING : -1;
            if (slot >= 0) { stackTap.accept(slot); return true; }
        }
        return super.performAccessibilityAction(action, args);
    }

    private boolean scaleInProgress() { return scale != null && scale.isInProgress(); }

    void setStack(int slot, int count) {
        counts[slot] = count;
        java.util.Arrays.fill(thumbnails[slot], null);
        updateDescription();
        invalidate();
    }

    void setThumbnail(int slot, int layer, Bitmap image) {
        thumbnails[slot][layer] = image;
        invalidate();
    }

    private void updateDescription() {
        if (demo) {
            setContentDescription("示例：中心正在查看，上方待清理，下方保留，左侧稍后，右侧待递入。");
        } else {
            setContentDescription("照片总览，待清理 " + counts[1] + "，保留 " + counts[2]
                    + "，稍后 " + counts[3] + "，待递入 " + counts[4]
                    + "。点牌堆进入，双击空白返回划卡。");
        }
    }

    void reveal(float from, long millis) {
        animateScale(from, .95f, millis);
    }

    private void animateScale(float from, float to, long millis) {
        if (demoAnimation != null) demoAnimation.cancel();
        demoAnimation = ValueAnimator.ofFloat(from, to);
        demoAnimation.setDuration(millis);
        demoAnimation.addUpdateListener(a -> {
            zoom = (float) a.getAnimatedValue();
            invalidate();
        });
        demoAnimation.start();
    }

    void playDemo() {
        if (!demo) return;
        panX = panY = 0f;
        animateScale(1.68f, .91f, 850L);
    }

    @Override protected void onDetachedFromWindow() {
        if (demoAnimation != null) demoAnimation.cancel();
        super.onDetachedFromWindow();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            if (demoAnimation != null) demoAnimation.cancel();
            multiTouch = false;
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        if (event.getPointerCount() > 1) multiTouch = true;
        scale.onTouchEvent(event);
        if (!multiTouch) gesture.onTouchEvent(event);
        if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            if (multiTouch) {
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                gesture.onTouchEvent(cancel);
                cancel.recycle();
            }
            getParent().requestDisallowInterceptTouchEvent(false);
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        if (!demo && exit != null) exit.run();
        return true;
    }

    private float fit() {
        return Math.max(.01f, Math.min(getWidth() / 428f, getHeight() / 520f));
    }

    private void limitPan() {
        float x = 185f * fit() * zoom, y = 215f * fit() * zoom;
        panX = Math.max(-x, Math.min(x, panX));
        panY = Math.max(-y, Math.min(y, panY));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.save();
        canvas.translate(getWidth() / 2f + panX, getHeight() / 2f + panY);
        canvas.scale(fit() * zoom, fit() * zoom);
        paint.setColor(0x5CE4F7FF);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.2f);
        rect.set(-202, -239, 202, 239);
        canvas.drawRoundRect(rect, 28f, 28f, paint);
        paint.setColor(0x32DEF8FF);
        canvas.drawLine(-87, 0, -57, 0, paint);
        canvas.drawLine(57, 0, 87, 0, paint);
        canvas.drawLine(0, -99, 0, -60, paint);
        canvas.drawLine(0, 60, 0, 99, paint);
        paint.setStyle(Paint.Style.FILL);
        for (int slot = 0; slot < BoardGeometry.SLOTS; slot++) drawSlot(canvas, slot);
        canvas.restore();
    }

    private void drawSlot(Canvas canvas, int slot) {
        float x = BoardGeometry.x(slot), y = BoardGeometry.y(slot);
        float w = BoardGeometry.width(slot), h = BoardGeometry.height(slot);
        int layers = Math.max(1, Math.min(counts[slot], 3));
        for (int i = layers - 1; i >= 0; i--) {
            float shift = i * 5f;
            rect.set(x - w / 2f + shift, y - h / 2f - shift, x + w / 2f + shift, y + h / 2f - shift);
            int tint = COLORS[slot];
            paint.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                    new int[]{(tint & 0x00FFFFFF) | 0x96000000, 0xC01E2A3E}, null, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(rect, 12f, 12f, paint);
            paint.setShader(null);
            if (thumbnails[slot][i] != null) drawImage(canvas, thumbnails[slot][i]);
            else if (demo && i == 0) drawDemoPhoto(canvas, tint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor((tint & 0x00FFFFFF) | (i == 0 ? 0xD0000000 : 0x89000000));
            paint.setStrokeWidth(i == 0 ? 1.45f : 1f);
            canvas.drawRoundRect(rect, 12f, 12f, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        String title = NAMES[slot] + (slot == BoardGeometry.CENTER ? "" : " " + counts[slot]);
        paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        paint.setTextSize(14f);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(0xD4182636);
        float tw = paint.measureText(title) / 2f + 8f;
        rect.set(x - tw, y + h / 2f + 5f, x + tw, y + h / 2f + 27f);
        canvas.drawRoundRect(rect, 11f, 11f, paint);
        paint.setColor(Color.WHITE);
        canvas.drawText(title, x, y + h / 2f + 21f, paint);
    }

    private void drawImage(Canvas canvas, Bitmap image) {
        if (image.isRecycled()) return;
        clip.reset();
        clip.addRoundRect(rect, 12f, 12f, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);
        int w = image.getWidth(), h = image.getHeight();
        float targetRatio = rect.width() / rect.height();
        float sourceRatio = w / (float) h;
        if (sourceRatio > targetRatio) {
            int fit = Math.max(1, Math.round(h * targetRatio));
            src.set((w - fit) / 2, 0, (w - fit) / 2 + fit, h);
        } else {
            int fit = Math.max(1, Math.round(w / targetRatio));
            src.set(0, (h - fit) / 2, w, (h - fit) / 2 + fit);
        }
        paint.setColor(Color.WHITE);
        canvas.drawBitmap(image, src, rect, paint);
        canvas.restore();
    }

    private void drawDemoPhoto(Canvas canvas, int accent) {
        clip.reset();
        clip.addRoundRect(rect, 12f, 12f, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);
        float x = rect.left, y = rect.top, w = rect.width(), h = rect.height();
        paint.setColor((accent & 0x00FFFFFF) | 0xCC000000);
        canvas.drawCircle(x + w * .73f, y + h * .28f, w * .09f, paint);
        clip.reset();
        clip.moveTo(x, y + h * .8f);
        clip.lineTo(x + .38f * w, y + .43f * h);
        clip.lineTo(x + .58f * w, y + .65f * h);
        clip.lineTo(x + .78f * w, y + .50f * h);
        clip.lineTo(x + w, y + .7f * h);
        clip.lineTo(x + w, y + h);
        clip.lineTo(x, y + h);
        clip.close();
        paint.setColor((accent & 0x00FFFFFF) | 0xA6000000);
        canvas.drawPath(clip, paint);
        canvas.restore();
    }
}
