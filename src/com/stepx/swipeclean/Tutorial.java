package com.stepx.swipeclean;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A custom in-app glass onboarding surface, not an Android dialog. Uses demo cards only. */
final class Tutorial extends FrameLayout {
    private static final String[][] STEPS = {
        {"01 / 右侧递牌", "先看中间这一张", "右侧待递入的照片，由新到旧一张张递到中间。", "▱   ←   ▱ ▱"},
        {"02 / 分到三堆", "左稍后，上清理，下保留", "向左放进稍后，向上标为待清理，向下保留。右划撤回，上一张会从它所在的堆滑回来。", "↑\n←   ▱   →\n↓"},
        {"03 / 透明总览", "捏合，把整块板缩小", "双指向内捏合，四堆和中间这张会一起出现。拖动面板，点一堆可进入对应页面，双击空白回到划卡。下方可以先用示例牌试一遍。", ""},
        {"04 / 稍后重看", "从堆底按原顺序递回", "右堆递完，点「从堆底再看」。稍后照片仍从新到旧。设置中刷新会清空稍后堆，不会改原图。", "▱ ▱   ↻   ▱"},
        {"05 / 日历筛选", "一划选中多天", "在筛选开启「多选」。从未选日期起滑可连选，从已选日期起滑可连取消。", "⊞   ↔   ⊞"},
        {"06 / 先核对再清理", "标记不是删除", "点「复核待清理」可放大查看或取消标记。只有在系统界面确认后，才会移到系统回收站。", "✓"}
    };

    private final Activity activity;
    private final Runnable finished;
    private final TextView tag, heading, detail, previous, next;
    private final FrameLayout example;
    private final ScrollView scroll;
    private final LinearLayout glass;
    private int step;

    Tutorial(Activity activity, Runnable finished) {
        super(activity);
        this.activity = activity;
        this.finished = finished;
        setClickable(true);
        setFocusable(true);

        glass = new LinearLayout(activity);
        glass.setOrientation(LinearLayout.VERTICAL);
        glass.setPadding(dp(17), dp(12), dp(17), dp(12));
        glass.setBackground(Glass.panel(getResources().getDisplayMetrics().density, 30, true));
        LayoutParams outer = new LayoutParams(-1, -1, Gravity.CENTER);
        outer.setMargins(dp(14), dp(22), dp(14), dp(22));
        addView(glass, outer);

        LinearLayout title = new LinearLayout(activity);
        title.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = text("划图清理", 17, 0xFFEDF9FF);
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        title.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        title.addView(button("跳过", finished));
        glass.addView(title);

        scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(9), 0, dp(9));
        tag = text("", 12, 0xFFA9F2DF);
        heading = text("", 25, Color.WHITE);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        detail = text("", 15, 0xFFE4F0FC);
        detail.setPadding(0, dp(8), 0, dp(13));
        example = new FrameLayout(activity);
        body.addView(tag);
        body.addView(heading);
        body.addView(detail);
        body.addView(example, new LinearLayout.LayoutParams(-1, -2));
        scroll.addView(body);
        glass.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout nav = new LinearLayout(activity);
        previous = button("上一步", () -> {
            if (step > 0) { step--; render(); }
        });
        next = button("下一步", () -> {
            if (step + 1 == STEPS.length) finished.run();
            else { step++; render(); }
        });
        nav.addView(previous, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams last = new LinearLayout.LayoutParams(0, -2, 1);
        last.leftMargin = dp(8);
        nav.addView(next, last);
        glass.addView(nav);

        setOnApplyWindowInsetsListener((v, insets) -> {
            outer.setMargins(insets.getSystemWindowInsetLeft() + dp(14), insets.getSystemWindowInsetTop() + dp(10),
                    insets.getSystemWindowInsetRight() + dp(14), insets.getSystemWindowInsetBottom() + dp(10));
            glass.setLayoutParams(outer);
            return insets;
        });
        render();
    }

    void back() {
        if (step == 0) finished.run();
        else { step--; render(); }
    }

    private void render() {
        tag.setText(STEPS[step][0] + "     " + (step + 1) + " / " + STEPS.length);
        heading.setText(STEPS[step][1]);
        detail.setText(STEPS[step][2]);
        previous.setEnabled(step != 0);
        previous.setAlpha(step == 0 ? .45f : 1f);
        next.setText(step + 1 == STEPS.length ? "开始划卡" : "下一步");
        example.removeAllViews();
        if (step == 2) {
            LinearLayout demo = new LinearLayout(activity);
            demo.setOrientation(LinearLayout.VERTICAL);
            BoardView board = new BoardView(activity, true, null);
            int height = Math.max(dp(180), Math.min(dp(330), getResources().getDisplayMetrics().heightPixels / 2));
            demo.addView(board, new LinearLayout.LayoutParams(-1, height));
            demo.addView(button("播放捏合演示", board::playDemo));
            example.addView(demo);
            board.post(board::playDemo);
        } else {
            TextView illustration = text(STEPS[step][3], 31, 0xFFC5F9E9);
            illustration.setGravity(Gravity.CENTER);
            illustration.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            illustration.setBackground(Glass.panel(getResources().getDisplayMetrics().density, 22, false));
            example.addView(illustration, new LayoutParams(-1, dp(158)));
        }
        scroll.scrollTo(0, 0);
    }

    private TextView button(String title, Runnable action) {
        TextView view = text(title, 14, 0xFFE8FFFF);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(48));
        view.setPadding(dp(12), dp(4), dp(12), dp(4));
        view.setFocusable(true);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x42C5EFFF),
                Glass.panel(getResources().getDisplayMetrics().density, 18, false), null));
        view.setOnClickListener(v -> action.run());
        return view;
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
