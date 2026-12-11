package com.stepx.swipegallery;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.SectionIndexer;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.view.ViewOutlineProvider;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

final class GalleryGrid extends BaseAdapter implements SectionIndexer {
    interface Listener {
        void open(int index);
        void date(LocalDate day);
    }
    static final DateTimeFormatter HEADER = DateTimeFormatter.ofPattern("yyyy年M月d日");
    private final Context ctx;
    private final ImageLoader loader;
    private final Listener listener;
    private int columns, tile;
    private final Map<String, Integer> visits;
    private final TrashBatch batch;
    private List<MediaLibrary.Item> media = Collections.emptyList();
    private List<GalleryLogic.Row> rows = Collections.emptyList();
    private int[] dayStarts = new int[0];
    private String[] daySections = new String[0];
    GalleryGrid(Context ctx, ImageLoader loader, Map<String, Integer> visits, TrashBatch batch, Listener listener) {
        this.ctx = ctx;
        this.loader = loader;
        this.visits = visits;
        this.batch = batch;
        this.listener = listener;
        configureWidth(ctx.getResources().getDisplayMetrics().widthPixels);
    }
    boolean configureWidth(int width) {
        if (width <= 0) return false;
        int gap = Glass.dp(ctx, 2);
        int nextColumns = Math.max(3, Math.min(7, width / Glass.dp(ctx, 104)));
        int nextTile = Math.max(1, (width - (nextColumns - 1) * gap) / nextColumns);
        if (columns == nextColumns && tile == nextTile) return false;
        columns = nextColumns;
        tile = nextTile;
        replace(media);
        return true;
    }

    void replace(List<MediaLibrary.Item> items) {
        media = items;
        ArrayList<LocalDate> dates = new ArrayList<>(items.size());
        for (MediaLibrary.Item item : items) dates.add(item.day);
        rows = GalleryLogic.rows(dates, columns);
        dayStarts = GalleryLogic.sectionStarts(rows);
        daySections = new String[dayStarts.length];
        LocalDate today = LocalDate.now();
        for (int i = 0; i < dayStarts.length; i++) {
            daySections[i] = GalleryLogic.dayTitle(rows.get(dayStarts[i]).day, today);
        }
        notifyDataSetChanged();
    }
    @Override public Object[] getSections() { return daySections; }
    @Override public int getPositionForSection(int section) {
        return GalleryLogic.startOfSection(dayStarts, section);
    }
    @Override public int getSectionForPosition(int position) {
        return GalleryLogic.sectionAt(dayStarts, position);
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
            FrameLayout header = convert == null ? new FrameLayout(ctx) : (FrameLayout) convert;
            TextView label;
            if (header.getChildCount() == 0) {
                int inset = Glass.dp(ctx, 14);
                header.setPadding(inset, Glass.dp(ctx, 11), inset, Glass.dp(ctx, 5));
                label = Glass.label(ctx, "", 17);
                label.setGravity(Gravity.CENTER_VERTICAL);
                label.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                label.setPadding(Glass.dp(ctx, 10), 0, Glass.dp(ctx, 10), 0);
                label.setBackground(Glass.softPill(ctx, 20));
                header.addView(label, new FrameLayout.LayoutParams(-2, Glass.dp(ctx, 34), Gravity.START));
            } else label = (TextView) header.getChildAt(0);
            label.setText(GalleryLogic.dayTitle(row.day, LocalDate.now()));
            header.setContentDescription(row.day.format(HEADER) + "，点按选择跳转日期");
            header.setOnClickListener(v -> listener.date(row.day));
            header.setFocusable(true);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            return header;
        }
        LinearLayout line = (LinearLayout) convert;
        if (line == null || line.getChildCount() != columns) line = newLine();
        for (int col = 0; col < columns; col++) {
            Tile view = (Tile) line.getChildAt(col);
            if (view.getLayoutParams().height != tile) {
                view.getLayoutParams().height = tile;
                view.requestLayout();
            }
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
                view.overlay.setBackgroundColor(Color.argb(GalleryLogic.greenAlpha(count), 38, 150, 107));
                view.visited.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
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
            lp.setMargins(0, 0, col < columns - 1 ? Glass.dp(ctx, 2) : 0, Glass.dp(ctx, 2));
            line.addView(new Tile(ctx), lp);
        }
        return line;
    }
    private static final class Tile extends FrameLayout {
        final ImageView image;
        final View overlay;
        final TextView video, marked;
        final View visited;
        Tile(Context ctx) {
            super(ctx);
            setBackgroundColor(0x33253442);
            setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), Glass.dp(ctx, 3));
                }
            });
            setClipToOutline(true);
            setFocusable(true);
            image = new ImageView(ctx);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            overlay = new View(ctx);
            video = Glass.label(ctx, "", 12);
            video.setBackground(Glass.softPill(ctx, 9));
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
            visited = new View(ctx);
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(0xFF84DFB7);
            dot.setStroke(Glass.dp(ctx, 1), 0xBC163B2C);
            visited.setBackground(dot);
            LayoutParams dotPos = new LayoutParams(Glass.dp(ctx, 7), Glass.dp(ctx, 7), Gravity.TOP | Gravity.END);
            dotPos.setMargins(0, Glass.dp(ctx, 6), Glass.dp(ctx, 6), 0);
            addView(visited, dotPos);
        }
    }
}
