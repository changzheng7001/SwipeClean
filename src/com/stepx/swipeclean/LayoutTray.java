package com.stepx.swipeclean;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;
import java.util.function.Consumer;

/** Non-modal edit panel. The original top/bottom toolbars are the real drop targets. */
final class LayoutTray extends LinearLayout {
    interface Drag { boolean start(View source, String key); }

    private final Activity activity;
    private final LinearLayout hidden;
    private final Drag drag;
    private final Consumer<String> restore;

    LayoutTray(Activity activity, Drag drag, Consumer<String> restore, Runnable reset, Runnable cancel, Runnable save) {
        super(activity);
        this.activity = activity;
        this.drag = drag;
        this.restore = restore;
        setOrientation(VERTICAL);
        setPadding(dp(10), dp(8), dp(10), dp(6));
        setBackground(Glass.contrast(getResources().getDisplayMetrics().density, 22));
        setClickable(true);

        TextView instructions = new TextView(activity);
        instructions.setText("正编辑布局 · 把按钮拖到主界面顶部或底部。拖到此面板可隐藏。");
        instructions.setTextColor(0xFFFFFDFF);
        instructions.setTextSize(13);
        instructions.setPadding(dp(3), 0, dp(3), dp(5));
        addView(instructions);
        HorizontalScrollView scroll = new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        hidden = new LinearLayout(activity);
        hidden.setGravity(Gravity.CENTER_VERTICAL);
        scroll.addView(hidden);
        addView(scroll, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout actions = new LinearLayout(activity);
        actions.setGravity(Gravity.END);
        for (TextView button : new TextView[]{
                GlassSheet.button(activity, "恢复默认", false, reset),
                GlassSheet.button(activity, "取消", false, cancel),
                GlassSheet.button(activity, "完成", true, save)}) {
            actions.addView(button, new LinearLayout.LayoutParams(-2, -2));
        }
        addView(actions, new LinearLayout.LayoutParams(-1, -2));
    }

    void render(List<String> keys) {
        hidden.removeAllViews();
        if (keys.isEmpty()) {
            TextView empty = new TextView(activity);
            empty.setText("没有隐藏按钮");
            empty.setTextColor(0xFFCBD9E5);
            empty.setTextSize(12);
            empty.setPadding(dp(4), dp(8), dp(4), dp(8));
            hidden.addView(empty);
        }
        for (String key : keys) {
            TextView tool = GlassSheet.button(activity, ChromeLayout.label(key), false, () -> restore.accept(key));
            tool.setContentDescription(ChromeLayout.label(key) + "，长按拖到工具栏，或点一下移到底部");
            tool.setOnLongClickListener(v -> drag.start(v, key));
            hidden.addView(tool);
        }
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
}
