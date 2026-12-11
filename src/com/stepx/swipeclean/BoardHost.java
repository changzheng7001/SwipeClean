package com.stepx.swipeclean;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import java.util.function.BooleanSupplier;

/** Detects a real inward pinch before child card touches can commit. */
final class BoardHost extends FrameLayout {
    private final BooleanSupplier canOpen;
    private final Runnable open;
    private final java.util.function.DoubleConsumer shrink;
    interface TouchRouter { boolean route(MotionEvent event); }
    private TouchRouter touchRouter;
    private boolean routing;
    private float startingSpan;

    void routeTouches(TouchRouter router) { touchRouter = router; }
    private boolean swallow, shrinking;

    BoardHost(Context context, BooleanSupplier canOpen, Runnable open, java.util.function.DoubleConsumer shrink) {
        super(context);
        this.canOpen = canOpen;
        this.open = open;
        this.shrink = shrink;
        setClickable(true);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            swallow = false;
            shrinking = false;
            startingSpan = 0f;
        }
        if (action == MotionEvent.ACTION_DOWN) routing = false;
        if (touchRouter != null && touchRouter.route(event)) {
            if (!routing) {
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
            }
            routing = action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL;
            return true;
        }
        if (routing) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) routing = false;
            return true;
        }
        if (swallow) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) swallow = false;
            return true;
        }
        if (!canOpen.getAsBoolean()) {
            startingSpan = 0f;
            return super.dispatchTouchEvent(event);
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN && event.getPointerCount() == 2) {
            startingSpan = span(event);
        } else if (action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 2 && startingSpan > 0f) {
            float current = span(event);
            double visual = BoardGeometry.pinchScale(startingSpan, current);
            if (visual < 1 || shrinking) shrink.accept(visual);
            shrinking = visual < 1;
            if (BoardGeometry.isInwardPinch(startingSpan, current, 18f * getResources().getDisplayMetrics().density)) {
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                swallow = true;
                shrinking = false;
                startingSpan = 0f;
                open.run();
                return true;
            }
        } else if (action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_CANCEL
                || action == MotionEvent.ACTION_UP || (action == MotionEvent.ACTION_POINTER_DOWN && event.getPointerCount() > 2)) {
            if (shrinking) shrink.accept(1.0);
            shrinking = false;
            startingSpan = 0f;
        }
        return super.dispatchTouchEvent(event);
    }

    private static float span(MotionEvent event) {
        return (float) Math.hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0));
    }
}
