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
        {"01 / 右侧递牌", "从右边递一张", "点一下右侧的示例照片，把它递到中间。"},
        {"02 / 左划稍后", "先放一边", "把这张示例牌向左划，放到稍后堆。"},
        {"03 / 下划保留", "这张想留下", "把照片往下划。只记录保留，不改原图。"},
        {"04 / 上划标记", "先放进待清理", "把照片往上划，待会核对。标记不等于删除。"},
        {"05 / 右划撤回", "从原堆取回来", "往右拖当前卡，看看刚才标记的那张怎样从上方滑回来。"},
        {"06 / 捏合总览", "看看透明面板", "双指向内捏合示例面板，可看到四个方向。正式使用时，点堆叠可进入，双击空白返回。"},
        {"07 / 日历多选", "滑过不止一个日期", "按住一个示例日期，滑过另一个日期再松手。"},
        {"08 / 清理前复核", "确认之前先看一眼", "点示例照片完成复核练习。这里不读取或删除你的照片。"}
    };
    private final boolean[] passed = new boolean[STEPS.length];
    private final Activity activity;
    private final Runnable finished;
    private final TextView tag, heading, detail, previous, next, status;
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
        status = text("", 13, 0xFFC8FFEA);
        status.setPadding(0, dp(8), 0, dp(4));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(status);
        scroll.addView(body);
        glass.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout nav = new LinearLayout(activity);
        previous = button("上一步", () -> {
            if (step > 0) { step--; render(); }
        });
        next = button("下一步", () -> {
            if (!passed[step]) return;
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
        displayGate();
        example.removeAllViews();
        final int current = step;
        LinearLayout demo = new LinearLayout(activity);
        demo.setOrientation(LinearLayout.VERTICAL);
        if (step == 5) {
            BoardView board = new BoardView(activity, true, null);
            board.setPracticePinch(() -> complete(current));
            demo.addView(board, new LinearLayout.LayoutParams(-1, dp(240)));
            demo.addView(button("用按钮练习捏合", () -> {
                board.playDemo();
                board.postDelayed(() -> complete(current), 850L);
            }));
        } else {
            int mode = current == 0 ? PracticeCard.RECEIVE : current == 4 ? PracticeCard.UNDO
                    : current == 6 ? PracticeCard.CALENDAR : current == 7 ? PracticeCard.REVIEW : PracticeCard.SWIPE;
            DeckMotion.Direction direction = current == 1 ? DeckMotion.Direction.LEFT
                    : current == 2 ? DeckMotion.Direction.DOWN : current == 3 ? DeckMotion.Direction.UP
                    : current == 4 ? DeckMotion.Direction.RIGHT : DeckMotion.Direction.NONE;
            PracticeCard card = new PracticeCard(activity, mode, direction, () -> complete(current),
                    value -> { if (step == current) status.setText(value); });
            demo.addView(card, new LinearLayout.LayoutParams(-1, dp(190)));
            demo.addView(button("用按钮练习这一步", card::practice));
        }
        example.addView(demo);
        scroll.scrollTo(0, 0);
    }

    private void complete(int completed) {
        passed[completed] = true;
        if (step == completed) displayGate();
    }

    private void displayGate() {
        next.setEnabled(passed[step]);
        next.setAlpha(passed[step] ? 1f : .46f);
        next.setText(step + 1 == STEPS.length ? "开始划卡" : "下一步");
        status.setText(passed[step] ? "✓  练习完成，可以继续。" : "先完成上方练习，再点下一步。");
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
