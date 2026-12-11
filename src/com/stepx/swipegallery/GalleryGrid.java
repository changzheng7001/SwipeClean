package com.stepx.swipegallery;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

final class GalleryGrid extends BaseAdapter {
    interface Listener {
        void open(int index);
        void date(LocalDate day);
    }
    static final DateTimeFormatter HEADER = DateTimeFormatter.ofPattern("yyyy年M月d日");
    private final Context ctx;
    private final ImageLoader loader;
    private final Listener listener;
    private final int columns;
    private final int tile;
    private final Map<String, Integer> visits;
    private final TrashBatch batch;
    private List<MediaLibrary.Item> media = Collections.emptyList();
    private List<GalleryLogic.Row> rows = Collections.emptyList();
    GalleryGrid(Context ctx, ImageLoader loader, Map<String, Integer> visits, TrashBatch batch, Listener listener) {
        this.ctx = ctx;
        this.loader = loader;
        this.visits = visits;
        this.batch = batch;
        this.listener = listener;
        int width = ctx.getResources().getDisplayMetrics().widthPixels - Glass.dp(ctx, 12);
        columns = Math.max(3, Math.min(7, width / Glass.dp(ctx, 104)));
        tile = Math.max(Glass.dp(ctx, 48), width / columns);
    }
    void replace(List<MediaLibrary.Item> items) {
        media = items;
        ArrayList<LocalDate> dates = new ArrayList<>(items.size());
        for (MediaLibrary.Item item : items) dates.add(item.day);
        rows = GalleryLogic.rows(dates, columns);
        notifyDataSetChanged();
    }
    int datePosition(LocalDate day) { return GalleryLogic.jumpRow(rows, day); }
    int itemPosition(int index) {
        for (int i = 0; i < rows.size(); i++) {
            GalleryLogic.Row row = rows.get(i);
            if (index >= row.first && index < row.first + row.count) return i;
        }
        return -1;
    }
    LocalDate dateAt(int row) { return row >= 0 && row < rows.size() ? rows.get(row).day : null; }
    @Override public int getCount() { return rows.size(); }
    @Override public GalleryLogic.Row getItem(int position) { return rows.get(position); }
    @Override public long getItemId(int position) { return position; }
    @Override public int getViewTypeCount() { return 2; }
    @Override public int getItemViewType(int position) { return getItem(position).isHeader() ? 0 : 1; }
    @Override public View getView(int position, View convert, ViewGroup parent) {
        GalleryLogic.Row row = getItem(position);
        if (row.isHeader()) {
            TextView label = convert == null ? Glass.control(ctx, "") : (TextView) convert;
            label.setText(row.day.format(HEADER) + "  ▾");
            label.setContentDescription(row.day.format(HEADER) + "，点按选择跳转日期");
            label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            label.setOnClickListener(v -> listener.date(row.day));
            return label;
        }
        LinearLayout line = convert == null ? newLine() : (LinearLayout) convert;
        for (int col = 0; col < columns; col++) {
            Tile view = (Tile) line.getChildAt(col);
            if (col >= row.count) {
                view.setVisibility(View.INVISIBLE);
                loader.load(view.image, null, tile, true);
                view.setOnClickListener(null);
            } else {
                int index = row.first + col;
                MediaLibrary.Item item = media.get(index);
                int count = visits.getOrDefault(item.key, 0);
                view.setVisibility(View.VISIBLE);
                loader.load(view.image, item, tile, true);
                view.overlay.setBackgroundColor(Color.argb(GalleryLogic.greenAlpha(count), 16, 220, 103));
                boolean marked = batch.contains(item.key);
                view.marked.setVisibility(marked ? View.VISIBLE : View.GONE);
                view.video.setVisibility(item.video ? View.VISIBLE : View.GONE);
                if (item.video) view.video.setText("▶  " + duration(item.duration));
                view.setContentDescription(item.day.format(HEADER) + (item.video ? " 视频" : " 照片")
                        + (count > 0 ? "，已浏览 " + count + " 次" : "，未浏览") + (marked ? "，标记待清理" : ""));
                view.setOnClickListener(v -> listener.open(index));
            }
        }
        return line;
    }
    static String duration(long millis) {
        long sec = Math.max(0, millis / 1000);
        return String.format(java.util.Locale.ROOT, "%d:%02d", sec / 60, sec % 60);
    }
    private LinearLayout newLine() {
        LinearLayout line = new LinearLayout(ctx);
        line.setOrientation(LinearLayout.HORIZONTAL);
        for (int col = 0; col < columns; col++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, tile, 1);
            lp.setMargins(0, Glass.dp(ctx, 2), Glass.dp(ctx, 2), 0);
            line.addView(new Tile(ctx), lp);
        }
        return line;
    }
    private static final class Tile extends FrameLayout {
        final ImageView image;
        final View overlay;
        final TextView video, marked;
        Tile(Context ctx) {
            super(ctx);
            setBackgroundColor(0x24253442);
            setFocusable(true);
            image = new ImageView(ctx);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            overlay = new View(ctx);
            video = Glass.label(ctx, "", 12);
            video.setBackground(Glass.panel(ctx, 10));
            video.setPadding(Glass.dp(ctx, 6), Glass.dp(ctx, 2), Glass.dp(ctx, 6), Glass.dp(ctx, 2));
            addView(image, new LayoutParams(-1, -1));
            addView(overlay, new LayoutParams(-1, -1));
            LayoutParams inset = new LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            inset.setMargins(0, 0, Glass.dp(ctx, 3), Glass.dp(ctx, 3));
            addView(video, inset);
            marked = Glass.label(ctx, "待清理", 11);
            marked.setTextColor(0xFFFFB9C6);
            marked.setBackground(Glass.panel(ctx, 9));
            marked.setPadding(Glass.dp(ctx, 5), Glass.dp(ctx, 2), Glass.dp(ctx, 5), Glass.dp(ctx, 2));
            LayoutParams badge = new LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
            badge.setMargins(Glass.dp(ctx, 3), Glass.dp(ctx, 3), 0, 0);
            addView(marked, badge);
        }
    }
}
