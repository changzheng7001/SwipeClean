package com.stepx.swipeclean;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

final class Tutorial {
    private Tutorial() {}

    private static final String[][] STEPS = {
        {"▱   ←   ▱ ▱", "右侧递来照片", "右边是还没看的照片，按拍摄时间从新到旧，一次递来一张。先看清当前照片，再决定放到哪一堆。"},
        {"▱   ←", "左划 · 稍后", "还没想好就往左划。照片会叠到左边的「稍后」堆。底部数字会立即更新。"},
        {"▱\n↓", "下划 · 保留", "想留下就往下划，放进下方的「保留」堆。原图不变。向右划可以撤回上一张的决定。"},
        {"↑\n▱", "上划 · 待清理", "不想要就往上划，放进上方的「待清理」堆。上划不删除原图，之后还可以逐张复核。"},
        {"▱ ▱   ↻   ▱", "右边递完，再看稍后", "点「从堆底再看」，把左边的稍后堆放回右侧。从堆底开始抽，仍按原来的新到旧顺序递。"},
        {"⊞   ↔   ⊞", "滑动选择多天", "打开「筛选 → 多选」，按住一个日期格滑过其他日期。由未选的日期起滑是连选，由已选的日期起滑是连取消。可以翻月后再继续选。"},
        {"✓", "最后复核，再移到回收站", "打开「复核待清理」，点照片可放大，也可逐张取消标记。核对好后，在系统界面确认是否移到回收站。"}
    };

    static void show(Activity activity, Runnable onFinish) {
        float density = activity.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * density);
        box.setPadding(pad, pad, pad, pad);
        box.setBackground(Glass.panel(density, 22, true));
        TextView number = text(activity, 13, 0xFFB7D4EE);
        TextView illustration = text(activity, 29, 0xFFC3F8EB);
        illustration.setGravity(Gravity.CENTER);
        illustration.setMinHeight(Math.round(74 * density));
        illustration.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        TextView heading = text(activity, 21, Color.WHITE);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        TextView description = text(activity, 15, 0xFFE5EDF8);
        description.setPadding(0, Math.round(8 * density), 0, 0);
        box.addView(number);
        box.addView(illustration);
        box.addView(heading);
        box.addView(description);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(box);

        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("划卡教程")
                .setView(scroll).setNeutralButton("跳过", (d, w) -> onFinish.run())
                .setNegativeButton("上一步", null).setPositiveButton("下一步", null).create();
        int[] current = {0};
        Runnable render = () -> {
            number.setText("第 " + (current[0] + 1) + " / " + STEPS.length + " 步");
            illustration.setText(STEPS[current[0]][0]);
            heading.setText(STEPS[current[0]][1]);
            description.setText(STEPS[current[0]][2]);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(current[0] > 0);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(current[0] == STEPS.length - 1 ? "开始整理" : "下一步");
            scroll.scrollTo(0, 0);
        };
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
            current[0]--;
            render.run();
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (current[0] == STEPS.length - 1) {
                onFinish.run();
                dialog.dismiss();
            } else {
                current[0]++;
                render.run();
            }
        });
        render.run();
    }

    private static TextView text(Activity activity, int sp, int color) {
        TextView v = new TextView(activity);
        v.setTextSize(sp);
        v.setTextColor(color);
        return v;
    }
}
