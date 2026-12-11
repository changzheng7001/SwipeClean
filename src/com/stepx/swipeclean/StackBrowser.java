package com.stepx.swipeclean;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import com.stepx.swipeclean.MediaRepository.Item;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** Read-only incoming list, or a keep review with an explicit unmark action. */
final class StackBrowser {
    static void show(Activity owner, String title, List<Item> source, Consumer<Item> unkeep,
                     ReviewDialog.PreviewLoader previews, Function<Item, String> describe) {
        float d = owner.getResources().getDisplayMetrics().density;
        List<Item> items = new ArrayList<>(source);
        LinearLayout body = new LinearLayout(owner);
        body.setOrientation(LinearLayout.VERTICAL);
        TextView status = new TextView(owner);
        status.setTextColor(0xFFE5F1FC);
        status.setTextSize(13);
        status.setPadding(0, 0, 0, dp(d, 8));
        body.addView(status);
        Runnable refresh = () -> status.setText(items.isEmpty() ? "这堆目前没有照片。"
                : items.size() + " 张 · 点缩略图看完整照片");
        refresh.run();
        ListView list = new ListView(owner);
        int height = Math.max(dp(d, 96), Math.min(dp(d, 420),
                owner.getResources().getDisplayMetrics().heightPixels - dp(d, 290)));
        if (!items.isEmpty()) body.addView(list, new LinearLayout.LayoutParams(-1, height));

        BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Item getItem(int position) { return items.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                Item item = getItem(position);
                LinearLayout row = convertView instanceof LinearLayout ? (LinearLayout) convertView : new LinearLayout(owner);
                row.removeAllViews();
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(d, 5), 0, dp(d, 5));
                ImageView thumb = new ImageView(owner);
                thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                thumb.setContentDescription("查看 " + item.name);
                row.addView(thumb, new LinearLayout.LayoutParams(dp(d, 52), dp(d, 52)));
                thumb.setFocusable(true);
                thumb.setOnClickListener(v -> {
                    FrameLayout frame = new FrameLayout(owner);
                    int previewHeight = Math.max(dp(d, 120), owner.getResources().getDisplayMetrics().heightPixels / 2);
                    frame.setMinimumHeight(previewHeight);
                    ImageView photo = new ImageView(owner);
                    photo.setContentDescription(item.name);
                    photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    frame.addView(photo, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
                    GlassSheet detail = new GlassSheet(owner, item.name, frame);
                    detail.action("返回", true, detail::dismiss);
                    detail.show();
                    previews.load(item, photo, 1400);
                });
                previews.load(item, thumb, 152);

                TextView meta = new TextView(owner);
                meta.setText(item.name + "\n" + describe.apply(item));
                meta.setMaxLines(3);
                meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
                meta.setTextSize(12);
                meta.setTextColor(0xFFF2F8FF);
                meta.setPadding(dp(d, 8), 0, dp(d, 5), 0);
                row.addView(meta, new LinearLayout.LayoutParams(0, -2, 1));
                if (unkeep != null) row.addView(GlassSheet.button(owner, "取消保留", false, () -> {
                    unkeep.accept(item);
                    items.remove(item);
                    notifyDataSetChanged();
                    refresh.run();
                }));
                return row;
            }
        };
        list.setAdapter(adapter);
        GlassSheet sheet = new GlassSheet(owner, title, body);
        sheet.action("返回总览", true, sheet::dismiss);
        sheet.show();
    }

    private static int dp(float density, int value) { return Math.round(density * value); }
    private StackBrowser() {}
}
