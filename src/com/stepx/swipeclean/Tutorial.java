package com.stepx.swipeclean;

import android.app.Activity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A short coach banner over the real deck, observing actual App actions. */
final class Tutorial extends LinearLayout {
    private static final String[] INSTRUCTIONS = {
            "上划或点「清理」。只是标记当前照片，不会删除。",
            "右划或点撤回，把刚才那张从清理堆取回来。",
            "下划或点「保留」，把眼前这张留下。",
            "左划或点「稍后」，把下一张放一放。",
            "在照片上用双指慢慢捏合，打开四堆总览。",
            "双击总览空白，或点底部返回，继续整理。"
    };
    private final TextView copy;
    private final Runnable stop;
    private final GuideProgress guide = new GuideProgress();
    private boolean closed;

    Tutorial(Activity activity, Runnable stop) {
        super(activity);
        this.stop = stop;
        setOrientation(HORIZONTAL);
        setGravity(android.view.Gravity.CENTER_VERTICAL);
        int px = Math.round(9 * getResources().getDisplayMetrics().density);
        setPadding(px, px / 2, px / 2, px / 2);
        setBackground(Glass.contrast(getResources().getDisplayMetrics().density, 19));

        copy = new TextView(activity);
        copy.setTextSize(13);
        copy.setTextColor(0xFFF2FCFF);
        copy.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        TextView skip = GlassSheet.button(activity, "结束", false, this::finish);
        addView(skip, new LinearLayout.LayoutParams(-2, -2));
        render();
    }

    void observed(String event) {
        if (closed || !guide.observe(event)) return;
        if (guide.complete()) {
            copy.setText("练习完成，接着整理吧。");
            postDelayed(this::finish, 625L);
        } else {
            render();
        }
    }

    void finish() {
        if (closed) return;
        closed = true;
        stop.run();
    }

    private void render() {
        copy.setText((guide.index() + 1) + " / " + guide.size() + "   " + INSTRUCTIONS[guide.index()]);
    }
}
