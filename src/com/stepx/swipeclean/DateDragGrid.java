package com.stepx.swipeclean;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;
import java.util.Set;

/** Calendar tap targets stay accessible. In multi-select, a finger can paint across any row. */
final class DateDragGrid extends LinearLayout {
    static final class Cell {
        final int key;
        final Runnable repaint;
        Cell(int key, Runnable repaint) { this.key = key; this.repaint = repaint; }
    }

    private final int slop;
    private final float sampleSpacing;
    private final Set<Integer> selected;
    private final Runnable countChanged;
    private boolean enabled, captured, ignoreUntilUp;
    private int pointer;
    private float downX, downY, lastX, lastY;
    private Cell anchor;
    private SelectionStroke stroke;

    DateDragGrid(Context context, Set<Integer> selected, Runnable countChanged) {
        super(context);
        setOrientation(VERTICAL);
        this.selected = selected;
        this.countChanged = countChanged;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        sampleSpacing = Math.max(2f, 4f * getResources().getDisplayMetrics().density);
    }

    void setDragSelection(boolean enabled) {
        this.enabled = enabled;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                anchor = enabled ? hit(event.getX(), event.getY()) : null;
                captured = false;
                ignoreUntilUp = false;
                stroke = null;
                pointer = event.getPointerId(0);
                lastX = downX = event.getX();
                lastY = downY = event.getY();
                if (anchor != null) getParent().requestDisallowInterceptTouchEvent(true);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                break;
            default:
                break;
        }
        return super.dispatchTouchEvent(event);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (anchor == null) return false;
        if (event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN) {
            ignoreUntilUp = true;
            return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE &&
                Math.hypot(event.getX() - downX, event.getY() - downY) > slop) {
            captured = true;
            stroke = new SelectionStroke(selected, anchor.key);
            visit(anchor);
            // ViewGroup cancels the child on this very event, so paint this segment here.
            traceEvent(event);
            return true;
        }
        return false;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!captured && !ignoreUntilUp) return super.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                if (!ignoreUntilUp && event.getPointerId(0) == pointer) traceEvent(event);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                ignoreUntilUp = true;
                cancelStroke();
                break;
            case MotionEvent.ACTION_CANCEL:
                cancelStroke();
                finish();
                break;
            case MotionEvent.ACTION_UP:
                if (!ignoreUntilUp && event.getPointerId(0) == pointer) traceEvent(event);
                finish();
                break;
            default:
                break;
        }
        return true;
    }

    private void cancelStroke() {
        if (stroke == null) return;
        stroke.cancel();
        for (int r = 0; r < getChildCount(); r++) {
            LinearLayout row = (LinearLayout) getChildAt(r);
            for (int c = 0; c < row.getChildCount(); c++) {
                Object tag = row.getChildAt(c).getTag();
                if (tag instanceof Cell) ((Cell) tag).repaint.run();
            }
        }
        countChanged.run();
        stroke = null;
    }

    private void finish() {
        captured = false;
        ignoreUntilUp = false;
        anchor = null;
        stroke = null;
    }

    private void traceEvent(MotionEvent event) {
        for (int i = 0; i < event.getHistorySize(); i++) {
            trace(event.getHistoricalX(i), event.getHistoricalY(i));
        }
        trace(event.getX(), event.getY());
    }

    private void trace(float x, float y) {
        int steps = Math.min(300, Math.max(1, (int) Math.ceil(Math.hypot(x - lastX, y - lastY) / sampleSpacing)));
        for (int n = 1; n <= steps; n++) {
            float f = n / (float) steps;
            visit(hit(lastX + (x - lastX) * f, lastY + (y - lastY) * f));
        }
        lastX = x;
        lastY = y;
    }

    private void visit(Cell cell) {
        if (cell != null && stroke != null && stroke.visit(cell.key)) {
            cell.repaint.run();
            countChanged.run();
        }
    }

    private Cell hit(float x, float y) {
        for (int r = 0; r < getChildCount(); r++) {
            LinearLayout row = (LinearLayout) getChildAt(r);
            if (y < row.getTop() || y >= row.getBottom()) continue;
            for (int c = 0; c < row.getChildCount(); c++) {
                View cell = row.getChildAt(c);
                float colX = x - row.getLeft(), colY = y - row.getTop();
                if (colX >= cell.getLeft() && colX < cell.getRight() &&
                        colY >= cell.getTop() && colY < cell.getBottom() && cell.getTag() instanceof Cell) {
                    return (Cell) cell.getTag();
                }
            }
        }
        return null;
    }
}
