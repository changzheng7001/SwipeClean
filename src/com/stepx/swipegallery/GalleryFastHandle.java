package com.stepx.swipegallery;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.time.LocalDate;

/** The visible grip and its touch target are both independent of the system back edge. */
final class GalleryFastHandle extends FrameLayout implements AbsListView.OnScrollListener {
    private final ListView list;
    private final GalleryGrid rows;
    private final TextView preview;
    private final View grip;
    private int topInset, bottomInset;
    private int pointer = MotionEvent.INVALID_POINTER_ID;
    private float progress, grabOffset;
    private int lastRow = -1, visibleAtGrab = 1;

    GalleryFastHandle(Context context, ListView list, GalleryGrid rows) {
        super(context);
        this.list = list;
        this.rows = rows;
        preview = new TextView(context);
        preview.setTextSize(15);
        preview.setTextColor(0xFFF4F8FA);
        preview.setGravity(Gravity.CENTER);
        preview.setMinHeight(dp(34));
        preview.setBackgroundResource(R.drawable.fast_preview);
        preview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams label = new LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
        label.rightMargin = dp(74);
        addView(preview, label);
        preview.setVisibility(INVISIBLE);

        grip = new View(context) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                float right = getWidth() - dp(4);
                float left = right - dp(26);
                float y = getHeight() * .5f;
                paint.setColor(Color.rgb(253, 253, 253));
                canvas.drawRoundRect(left, y - dp(17), right, y + dp(17), dp(8), dp(8), paint);
                paint.setColor(Color.rgb(153, 155, 160));
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(dp(2));
                float cx = (left + right) * .5f;
                for (int line = -1; line <= 1; ++line)
                    canvas.drawLine(cx - dp(5), y + line * dp(6), cx + dp(5), y + line * dp(6), paint);
            }
            @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(info);
                info.setClassName("android.widget.SeekBar");
                info.setScrollable(true);
                info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(
                        AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT, 0f, 1f, progress));
                if (progress > 0f) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
                if (progress < 1f) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS);
            }
            @Override public boolean performAccessibilityAction(int action, Bundle args) {
                float move;
                if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) move = progress + .1f;
                else if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) move = progress - .1f;
                else if (action == android.R.id.accessibilityActionSetProgress && args != null)
                    move = args.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, progress);
                else return super.performAccessibilityAction(action, args);
                visibleAtGrab = Math.max(1, list.getChildCount() - 1);
                lastRow = -1;
                jump(move);
                return true;
            }
        };
        grip.setContentDescription("图库快速滚动");
        grip.setFocusable(true);
        grip.setOnTouchListener((v, e) -> drag(e));
        LayoutParams handle = new LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.RIGHT);
        handle.rightMargin = dp(6);
        addView(grip, handle);
        preview.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) ->
                alignPreview(grip.getTranslationY()));
        setVisibility(INVISIBLE);
        list.setOnScrollListener(this);
    }

    boolean isDragging() { return pointer != MotionEvent.INVALID_POINTER_ID; }

    private int dp(int size) { return Glass.dp(getContext(), size); }
    void safeTrack(int top, int bottom) {
        topInset = top;
        bottomInset = bottom;
        place();
    }
    private float end() {
        return Math.max(topInset + 1f, getHeight() - bottomInset - dp(48));
    }
    private void place() {
        float y = topInset + (end() - topInset) * progress;
        grip.setTranslationY(y);
        alignPreview(y);
    }
    private void alignPreview(float gripY) {
        int height = preview.getHeight() > 0 ? preview.getHeight() : dp(34);
        float y = gripY + (dp(48) - height) / 2f;
        preview.setTranslationY(Math.max(0f, Math.min(y, getHeight() - height)));
    }
    void refresh() {
        if (pointer != MotionEvent.INVALID_POINTER_ID) {
            if (rows.getCount() <= 1) finish();
            else return;
        }
        int n = rows.getCount();
        boolean scrollable = n > 1 && list.getChildCount() > 0
                && (list.canScrollVertically(-1) || list.canScrollVertically(1) || n > list.getChildCount());
        setVisibility(scrollable ? VISIBLE : INVISIBLE);
        if (!scrollable) return;
        if (!list.canScrollVertically(-1)) progress = 0f;
        else if (!list.canScrollVertically(1)) progress = 1f;
        else {
            View first = list.getChildAt(0);
            if (first == null) return;
            float part = Math.max(0f, Math.min(1f,
                    (list.getPaddingTop() - first.getTop()) / (float) Math.max(1, first.getHeight())));
            float visible = Math.max(1f, list.getChildCount() - 1f);
            progress = GalleryLogic.unitProgress((list.getFirstVisiblePosition() + part)
                    / Math.max(1f, n - visible));
        }
        place();
    }
    @Override public void onScroll(AbsListView view, int first, int visible, int total) { refresh(); }
    @Override public void onScrollStateChanged(AbsListView view, int state) {}
    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) { place(); }

    private boolean drag(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (getVisibility() != VISIBLE) return false;
                ExitDiagnostics.step("拖动快滚条");
                pointer = e.getPointerId(0);
                grabOffset = e.getRawY() - grip.getTranslationY();
                visibleAtGrab = Math.max(1, list.getChildCount() - 1);
                lastRow = -1;
                showDay(Math.max(0, list.getFirstVisiblePosition()));
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                int i = e.findPointerIndex(pointer);
                if (i < 0) { finish(); return true; }
                jump((e.getRawY(i) - grabOffset - topInset) / (end() - topInset));
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getPointerId(e.getActionIndex()) == pointer) finish();
                return true;
            case MotionEvent.ACTION_UP:
                // A grab without a move must not unexpectedly jump elsewhere.
                if (lastRow >= 0 && pointer != MotionEvent.INVALID_POINTER_ID)
                    jump((e.getRawY() - grabOffset - topInset) / (end() - topInset));
                finish();
                return true;
            case MotionEvent.ACTION_CANCEL:
                finish();
                return true;
            default: return true;
        }
    }
    private void jump(float fraction) {
        progress = GalleryLogic.unitProgress(fraction);
        place();
        int total = rows.getCount();
        int row = progress == 1f ? total - 1
                : GalleryLogic.fastScrollRow(progress, total - visibleAtGrab + 1);
        if (row < 0) return;
        if (row != lastRow) {
            lastRow = row;
            list.setSelectionFromTop(row, 0);
            if (pointer != MotionEvent.INVALID_POINTER_ID) showDay(row);
        }
    }
    private void showDay(int row) {
        LocalDate day = rows.dateAt(row);
        if (day == null) return;
        preview.setText(day.format(GalleryGrid.HEADER));
        preview.setVisibility(VISIBLE);
    }
    private void finish() {
        pointer = MotionEvent.INVALID_POINTER_ID;
        preview.setVisibility(INVISIBLE);
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
        post(this::refresh);
    }
}
