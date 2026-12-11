package com.stepx.swipeclean;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.stepx.swipeclean.MediaRepository.Item;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** Review UI only. The caller manages the underlying marks and system request. */
final class ReviewDialog {
    interface PreviewLoader { void load(Item item, ImageView view, int maxSide); }
    static final int MAX_TRASH_BATCH = 500;
    private final Activity activity;
    private final PreviewLoader previews;
    private final Function<Item, String> formatMeta;

    ReviewDialog(Activity activity, PreviewLoader previews, Function<Item, String> formatMeta) {
        this.activity = activity;
        this.previews = previews;
        this.formatMeta = formatMeta;
    }

    void show(List<Item> marked, Consumer<Item> onUnmark, Consumer<List<Item>> onTrash) {
        if (marked.isEmpty()) {
            new AlertDialog.Builder(activity).setTitle("没有待清理照片")
                    .setMessage("上滑或点「标记」把照片放进这里。原图不会被修改。")
                    .setPositiveButton("知道了", null).show();
            return;
        }
        List<Item> displayed = new ArrayList<>(marked);
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(16), dp(8), dp(16), dp(8));
        TextView summary = label("", 14, "#D7DFEC");
        summary.setPadding(0, 0, 0, dp(10));
        layout.addView(summary);

        android.widget.ListView listView = new android.widget.ListView(activity);
        listView.setDivider(new ColorDrawable(0x203A4C66));
        listView.setDividerHeight(dp(1));
        layout.addView(listView, new LinearLayout.LayoutParams(-1,
                Math.min(dp(336), activity.getResources().getDisplayMetrics().heightPixels / 2)));

        AlertDialog.Builder builder = new AlertDialog.Builder(activity).setTitle("检查待清理照片")
                .setView(layout).setNegativeButton("返回", null);
        if (Build.VERSION.SDK_INT >= 30) builder.setPositiveButton("移到回收站", null);
        AlertDialog dialog = builder.create();
        Runnable update = () -> {
            int count = displayed.size();
            if (Build.VERSION.SDK_INT < 30) {
                summary.setText(count + " 张待清理。此系统不支持安全移入回收站，应用不会删除原图。");
            } else {
                summary.setText(count + " 张待清理。"
                        + (count > MAX_TRASH_BATCH ? "本次提交列表前 " + MAX_TRASH_BATCH + " 张。" : "")
                        + "点缩略图可放大，取消标记不会修改原图。");
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(count > 0);
            }
        };
        android.widget.BaseAdapter adapter = new android.widget.BaseAdapter() {
            @Override public int getCount() { return displayed.size(); }
            @Override public Item getItem(int pos) { return displayed.get(pos); }
            @Override public long getItemId(int pos) { return pos; }

            @Override public View getView(int position, View recycled, ViewGroup parent) {
                Item item = getItem(position);
                LinearLayout row = recycled instanceof LinearLayout ? (LinearLayout) recycled : new LinearLayout(activity);
                row.removeAllViews();
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(6), 0, dp(6));
                ImageView thumb = new ImageView(activity);
                thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                thumb.setBackgroundColor(0xFF202A3A);
                thumb.setContentDescription("预览 " + item.name);
                thumb.setFocusable(true);
                row.addView(thumb, new LinearLayout.LayoutParams(dp(56), dp(56)));
                previews.load(item, thumb, 160);
                thumb.setOnClickListener(v -> {
                    ImageView preview = new ImageView(activity);
                    preview.setAdjustViewBounds(true);
                    preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    preview.setContentDescription(item.name);
                    FrameLayout holder = new FrameLayout(activity);
                    holder.addView(preview, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
                    AlertDialog detail = new AlertDialog.Builder(activity).setTitle(item.name)
                            .setView(holder)
                            .setPositiveButton("关闭", null).create();
                    holder.setMinimumHeight(activity.getResources().getDisplayMetrics().heightPixels / 2);
                    detail.show();
                    previews.load(item, preview, 1400);
                });
                TextView details = label(item.name + "\n" + formatMeta.apply(item), 12, "#D7DFEC");
                details.setMaxLines(3);
                details.setEllipsize(android.text.TextUtils.TruncateAt.END);
                details.setPadding(dp(8), 0, dp(4), 0);
                row.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
                row.addView(makeAction("取消标记", "#BFD2FF", () -> {
                    onUnmark.accept(item);
                    displayed.remove(item);
                    notifyDataSetChanged();
                    update.run();
                }));
                return row;
            }
        };
        listView.setAdapter(adapter);
        dialog.show();
        update.run();
        if (Build.VERSION.SDK_INT >= 30) {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                List<Item> selected = new ArrayList<>(displayed.subList(0, Math.min(MAX_TRASH_BATCH, displayed.size())));
                dialog.dismiss();
                onTrash.accept(selected);
            });
        }
    }

    private TextView label(String text, int sp, String color) {
        TextView t = new TextView(activity);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(Color.parseColor(color));
        return t;
    }

    private TextView makeAction(String title, String color, Runnable action) {
        TextView button = label(title, 13, color);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(48));
        button.setPadding(dp(8), 0, dp(8), 0);
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xFF202A3A);
        background.setCornerRadius(dp(12));
        button.setBackground(background);
        button.setFocusable(true);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
