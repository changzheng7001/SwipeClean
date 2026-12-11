package com.stepx.swipeclean;

import android.app.Activity;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A glass coach on the real deck: no mock photos, no tutorial-initiated deletion. */
final class Tutorial extends LinearLayout {
    private final TextView copy, title, next;
    private final Runnable stop;
    private final GuideProgress guide = new GuideProgress();
    private boolean closed;

    Tutorial(Activity activity, Runnable stop) {
        super(activity);
        this.stop = stop;
        setOrientation(VERTICAL);
        int px = Math.round(11 * getResources().getDisplayMetrics().density);
        setPadding(px, px / 2, px / 2, px / 2);
        setBackground(Glass.contrast(getResources().getDisplayMetrics().density, 19));

        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        title = new TextView(activity);
        title.setTextSize(13);
        title.setTextColor(0xFFBDF3E7);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        next = GlassSheet.button(activity, "跳过", false, () -> {
            if (!closed && guide.skip()) advance();
        });
        header.addView(next);
        header.addView(GlassSheet.button(activity, "结束", false, this::finish));
        addView(header, new LinearLayout.LayoutParams(-1, -2));

        copy = new TextView(activity);
        copy.setTextSize(13);
        copy.setTextColor(0xFFF2FCFF);
        copy.setPadding(0, 0, px, px / 2);
        copy.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        addView(copy, new LinearLayout.LayoutParams(-1, -2));
        render();
    }

    void observed(String event) {
        if (!closed && guide.observe(event)) advance();
    }

    private void advance() {
        if (!guide.complete()) { render(); return; }
        copy.setText("教程完成。以后可在设置里重看。");
        next.setEnabled(false);
        postDelayed(this::finish, 675L);
    }

    void finish() {
        if (closed) return;
        closed = true;
        stop.run();
    }

    private void render() {
        next.setText(GuideProgress.NOTES.equals(guide.step()) ? "完成" : "跳过");
        String name, hint;
        switch (guide.step()) {
            case GuideProgress.CLEAN:
                name = "标记清理";
                hint = "把眼前的照片往上划，或点红色「清理」。数字实时加一，只标记，不删除。";
                break;
            case GuideProgress.UNDO:
                name = "沿原路撤回";
                hint = "慢慢向右划，看看照片从上方滑回来。也可以点「撤回」。";
                break;
            case GuideProgress.KEEP:
                name = "保留照片";
                hint = "向下划，或点绿色「保留」。想让保留照片以后不再递入，可在设置里打开。";
                break;
            case GuideProgress.LATER:
                name = "推到稍后";
                hint = "往左划，或点黄色「稍后」。顺序不变；本轮滑完后可回头处理。";
                break;
            case GuideProgress.OVERVIEW:
                name = "缩小到四堆总览";
                hint = "在照片上双指向内捏合。进入后可以继续缩放、用一根手指拖动面板。";
                break;
            case GuideProgress.REVIEW:
                name = "认识四个牌堆";
                hint = "点上方清理堆进入复核，练习不用移入回收站。左边可提前处理稍后，下方复核保留，右边预览待递入。";
                break;
            case GuideProgress.BACK:
                name = "回到刚才的进度";
                hint = "先关掉复核，再双击总览空白处，或点底部返回。提前处理「稍后」后，也可以回到原来的进度。";
                break;
            case GuideProgress.FILTER:
                name = "挑选要整理的照片";
                hint = "点工具栏的筛选/进度。试试按日、周、月或仅截图。「多选」中滑过日期可连选，从已选日期起滑可取消一片。";
                break;
            case GuideProgress.FRAME:
                name = "切换取景框";
                hint = "点「取景」切换圆角留边和铺满，也能在设置里切换。";
                break;
            case GuideProgress.LAYOUT:
                name = "把按钮放到顺手的位置";
                hint = "长按任一按钮，拖向希望放置的位置，看亮线后松手。点「完成」保存；面板中可以找回隐藏按钮。";
                break;
            default:
                name = "几个常用开关";
                hint = "设置里可换划动提示、开关震动与音效。刷新相册会清空「稍后」；清空保留记录不会删除原图。复核后还要经 Android 确认才会移入回收站。";
        }
        title.setText((guide.index() + 1) + "/" + guide.size() + "  " + name);
        copy.setText(hint);
    }
}
