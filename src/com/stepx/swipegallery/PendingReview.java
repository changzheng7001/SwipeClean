package com.stepx.swipegallery;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class PendingReview {
    interface Listener {
        void restore(Set<String> keys);
        void submit();
        void closed();
    }

    private final Context context;
    private final Dialog dialog;
    private final Listener listener;
    private final ImageLoader loader;
    private final ListView list;
    private final TextView title, submit, restoreAll, note;
    private final List<Entry> entries = new ArrayList<>();
    private final Set<String> displayed = new LinkedHashSet<>();
    private final Rows rows = new Rows();

    private static final class Entry {
        final String key;
        final MediaLibrary.Item item;
        Entry(String key, MediaLibrary.Item item) { this.key = key; this.item = item; }
    }

    PendingReview(Context context, ImageLoader loader, Listener listener) {
        this.context = context;
        this.loader = loader;
        this.listener = listener;
        dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16), dp(12), dp(16), dp(12));
        panel.setBackground(Glass.panel(context, 24));

        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        title = Glass.label(context, "", 19);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = Glass.control(context, "关闭");
        close.setOnClickListener(v -> dismiss());
        header.addView(close, new LinearLayout.LayoutParams(-2, -2));
        panel.addView(header, new LinearLayout.LayoutParams(-1, -2));

        note = Glass.label(context, "", 13);
        note.setPadding(0, dp(4), 0, dp(4));
        panel.addView(note, new LinearLayout.LayoutParams(-1, -2));
        list = new ListView(context);
        list.setDivider(new ColorDrawable(0x26FFFFFF));
        list.setDividerHeight(dp(1));
        list.setItemsCanFocus(true);
        list.setAdapter(rows);
        panel.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));

        restoreAll = Glass.control(context, "全部恢复");
        restoreAll.setGravity(Gravity.CENTER);
        restoreAll.setOnClickListener(v -> listener.restore(new LinkedHashSet<>(displayed)));
        panel.addView(restoreAll, new LinearLayout.LayoutParams(-1, -2));
        submit = Glass.control(context, "提交回收站确认");
        submit.setGravity(Gravity.CENTER);
        submit.setOnClickListener(v -> { dismiss(); listener.submit(); });
        panel.addView(submit, new LinearLayout.LayoutParams(-1, -2));
        dialog.setContentView(panel);
        dialog.setOnDismissListener(d -> {
            for (int i = 0; i < list.getChildCount(); i++) {
                View row = list.getChildAt(i);
                if (row instanceof RowView) loader.load(((RowView) row).image, null, 0, true);
            }
            listener.closed();
        });
    }

    void show() {
        dialog.show();
        int w = context.getResources().getDisplayMetrics().widthPixels;
        int h = context.getResources().getDisplayMetrics().heightPixels;
        dialog.getWindow().setLayout(Math.min(w - dp(24), dp(440)),
                Math.min(h - dp(38), Math.min(dp(520), Math.max(dp(240), h * 4 / 5))));
    }
    void dismiss() { dialog.dismiss(); }
    int dp(int n) { return Glass.dp(context, n); }

    void refresh(List<MediaLibrary.Item> media, Set<String> marked) {
        entries.clear();
        displayed.clear();
        for (MediaLibrary.Item item : media) {
            if (marked.contains(item.key) && displayed.add(item.key))
                entries.add(new Entry(item.key, item));
        }
        for (String key : marked) {
            if (displayed.add(key)) entries.add(new Entry(key, null));
        }
        title.setText("待清理 · " + entries.size());
        note.setText(entries.isEmpty() ? "没有待清理项目"
                : "恢复只取消标记；提交后由系统确认移入回收站。");
        submit.setEnabled(!entries.isEmpty());
        restoreAll.setEnabled(!entries.isEmpty());
        rows.notifyDataSetChanged();
    }

    private final class RowView extends LinearLayout {
        final ImageView image;
        final TextView details, restore;
        RowView() {
            super(context);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(0, dp(5), 0, dp(5));
            image = new ImageView(context);
            image.setBackgroundColor(0x263D4D5F);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            addView(image, new LinearLayout.LayoutParams(dp(52), dp(52)));
            details = Glass.label(context, "", 14);
            details.setPadding(dp(9), 0, dp(5), 0);
            addView(details, new LinearLayout.LayoutParams(0, -2, 1f));
            restore = Glass.control(context, "恢复");
            addView(restore, new LinearLayout.LayoutParams(-2, -2));
        }
        @Override protected void onDetachedFromWindow() {
            loader.load(image, null, 0, true);
            super.onDetachedFromWindow();
        }
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return entries.size(); }
        @Override public Entry getItem(int position) { return entries.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View recycled, ViewGroup parent) {
            RowView row = recycled == null ? new RowView() : (RowView) recycled;
            Entry entry = getItem(position);
            loader.load(row.image, entry.item, dp(52), true);
            String description = entry.item == null ? "暂不可访问"
                    : entry.item.day.format(GalleryGrid.HEADER) + (entry.item.video ? " · 视频" : " · 照片");
            row.details.setText(description);
            row.restore.setContentDescription("恢复第 " + (position + 1) + " 项，" + description);
            row.restore.setOnClickListener(v -> listener.restore(Collections.singleton(entry.key)));
            return row;
        }
    }
}
