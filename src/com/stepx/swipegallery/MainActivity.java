package com.stepx.swipegallery;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.DatePicker;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements GalleryViewer.Listener {
    private static final int PERMISSION = 70, TRASH_REQUEST = 71;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Map<String, Integer> counts = new HashMap<>();
    private List<MediaLibrary.Item> items = Collections.emptyList();
    private MediaLibrary library;
    private ImageLoader loader;
    private GalleryGrid adapter;
    private GalleryViewer viewer;
    private LinearLayout gallery, empty;
    private ListView grid;
    private TextView date, emptyLabel, access, batchControl;
    private int index = -1, generation, restoreRow, restoreRowTop;
    private boolean observerRegistered, destroyed, waitingAnimation, loaded;
    private final TrashBatch batch = new TrashBatch();
    private final Set<String> excludedTrash = new HashSet<>();
    private List<String> pendingTrash;
    private String restoredKey;
    private boolean preparingTrash, foreground;
    private static final String MARKS = "trash_marks_v1";
    private final Runnable reload = this::scan;
    private final ContentObserver observer = new ContentObserver(ui) {
        @Override public void onChange(boolean selfChange) { scheduleScan(220); }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        configureWindow();
        batch.restore(getPreferences(MODE_PRIVATE).getStringSet(MARKS, Collections.emptySet()));
        if (state != null) {
            pendingTrash = state.getStringArrayList("pending_batch");
            List<String> excluded = state.getStringArrayList("excluded_batch");
            if (excluded != null) excludedTrash.addAll(excluded);
            restoredKey = state.getString("item");
            restoreRow = state.getInt("row");
            restoreRowTop = state.getInt("row_top");
        }
        library = new MediaLibrary(this);
        loader = new ImageLoader(getContentResolver());
        build();
        if (state == null && !hasAnyAccess()) {
            ui.post(() -> {
                if (!destroyed && !hasAnyAccess()) askAccess();
            });
        }
    }

    private void configureWindow() {
        Window win = getWindow();
        win.setDecorFitsSystemWindows(false);
        win.setStatusBarColor(Color.TRANSPARENT);
        win.setNavigationBarColor(Color.TRANSPARENT);
        win.setStatusBarContrastEnforced(false);
        win.setNavigationBarContrastEnforced(false);
        win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    }

    private void build() {
        FrameLayout root = new FrameLayout(this);
        setContentView(root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bounds = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            v.setPadding(bounds.left, bounds.top, bounds.right, bounds.bottom);
            return insets;
        });
        gallery = new LinearLayout(this);
        gallery.setOrientation(LinearLayout.VERTICAL);
        int pad = Glass.dp(this, 6);
        gallery.setPadding(pad, pad, pad, 0);
        root.addView(gallery, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(Glass.dp(this, 10), 0, Glass.dp(this, 2), Glass.dp(this, 4));
        TextView title = Glass.label(this, "划片图库", 23);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, Glass.dp(this, 52), 1));
        date = Glass.control(this, "选日期");
        date.setContentDescription("选择日期并跳转");
        date.setOnClickListener(v -> {
            LocalDate current = adapter.dateAt(grid.getFirstVisiblePosition());
            pickDate(current == null ? LocalDate.now() : current);
        });
        toolbar.addView(date);
        access = Glass.control(this, "授权");
        access.setOnClickListener(v -> askAccess());
        LinearLayout.LayoutParams accessParams = new LinearLayout.LayoutParams(-2, -2);
        accessParams.setMarginStart(pad);
        toolbar.addView(access, accessParams);
        gallery.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));
        FrameLayout content = new FrameLayout(this);
        gallery.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        batchControl = Glass.control(this, "");
        batchControl.setOnClickListener(v -> openBatch());
        LinearLayout.LayoutParams batchParams = new LinearLayout.LayoutParams(-2, -2);
        batchParams.gravity = Gravity.CENTER_HORIZONTAL;
        batchParams.setMargins(0, pad, 0, pad);
        gallery.addView(batchControl, batchParams);
        grid = new ListView(this);
        grid.setDivider(null);
        grid.setItemsCanFocus(true);
        grid.setCacheColorHint(Color.TRANSPARENT);
        grid.setClipToPadding(false);
        grid.setPadding(0, 0, 0, Glass.dp(this, 8));
        adapter = new GalleryGrid(this, loader, counts, batch, new GalleryGrid.Listener() {
            @Override public void open(int item) { show(item, true); }
            @Override public void date(LocalDate day) { pickDate(day); }
        });
        grid.setAdapter(adapter);
        content.addView(grid, new FrameLayout.LayoutParams(-1, -1));
        empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        empty.setBackground(Glass.panel(this, 24));
        int box = Glass.dp(this, 18);
        empty.setPadding(box, box, box, box);
        emptyLabel = Glass.label(this, "正在读取图库…", 15);
        empty.addView(emptyLabel);
        content.addView(empty, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        viewer = new GalleryViewer(this, loader, this);
        viewer.setVisibility(View.GONE);
        root.addView(viewer, new FrameLayout.LayoutParams(-1, -1));
        refreshBatch();
        refreshAccessControl();
    }

    private boolean allowed(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }
    private boolean hasFullAccess() {
        if (Build.VERSION.SDK_INT < 33) return allowed(Manifest.permission.READ_EXTERNAL_STORAGE);
        return allowed(Manifest.permission.READ_MEDIA_IMAGES) && allowed(Manifest.permission.READ_MEDIA_VIDEO);
    }
    private boolean hasAnyAccess() {
        return hasFullAccess() || (Build.VERSION.SDK_INT >= 33
                && (allowed(Manifest.permission.READ_MEDIA_IMAGES) || allowed(Manifest.permission.READ_MEDIA_VIDEO)
                || (Build.VERSION.SDK_INT >= 34 && allowed(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))));
    }
    private void askAccess() {
        if (Build.VERSION.SDK_INT >= 34) {
            requestPermissions(new String[]{Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED}, PERMISSION);
        } else if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO}, PERMISSION);
        } else {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, PERMISSION);
        }
    }
    private void refreshAccessControl() {
        access.setVisibility(hasFullAccess() ? View.GONE : View.VISIBLE);
        access.setText(hasAnyAccess() ? "管理访问" : "授权");
        emptyLabel.setText(!hasAnyAccess() ? "授权后即可查看本机照片和视频"
                : loaded ? "没有可访问的照片或视频" : "正在读取图库…");
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] granted) {
        super.onRequestPermissionsResult(request, permissions, granted);
        if (request == PERMISSION) {
            refreshAccessControl();
            if (!hasAnyAccess()) {
                Toast.makeText(this, "可在系统应用设置中授予照片与视频权限", Toast.LENGTH_SHORT).show();
            }
            observe();
            scheduleScan(0);
        }
    }
    @Override protected void onResume() {
        super.onResume();
        foreground = true;
        refreshAccessControl();
        observe();
        if (pendingTrash == null && !preparingTrash && !waitingAnimation) scheduleScan(0);
    }
    @Override protected void onPause() {
        foreground = false;
        super.onPause();
    }
    @Override protected void onStop() {
        viewer.stopPlayback();
        if (observerRegistered) {
            getContentResolver().unregisterContentObserver(observer);
            observerRegistered = false;
        }
        super.onStop();
    }
    private void observe() {
        if (observerRegistered || !hasAnyAccess()) return;
        try {
            getContentResolver().registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer);
            getContentResolver().registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer);
            observerRegistered = true;
        } catch (SecurityException ignored) {
            getContentResolver().unregisterContentObserver(observer);
        }
    }
    private void scheduleScan(long delay) {
        if (destroyed) return;
        ui.removeCallbacks(reload);
        ui.postDelayed(reload, delay);
    }
    private void scan() {
        if (destroyed) return;
        if (pendingTrash != null || preparingTrash || waitingAnimation || viewer.inMotion()) {
            scheduleScan(350);
            return;
        }
        int version = ++generation;
        worker.execute(() -> {
            List<MediaLibrary.Item> scanned;
            Map<String, Integer> previous;
            try {
                scanned = library.scan();
                previous = library.visits();
            } catch (RuntimeException e) {
                ui.post(() -> {
                    if (!destroyed && version == generation)
                        Toast.makeText(this, "读取图库失败，返回后可重试", Toast.LENGTH_SHORT).show();
                });
                return;
            }
            ui.post(() -> {
                if (destroyed || version != generation) return;
                if (pendingTrash != null || preparingTrash || waitingAnimation || viewer.inMotion()) {
                    scheduleScan(350);
                    return;
                }
                for (Map.Entry<String, Integer> entry : previous.entrySet()) {
                    counts.merge(entry.getKey(), entry.getValue(), Math::max);
                }
                apply(scanned);
            });
        });
    }
    private void apply(List<MediaLibrary.Item> scanned) {
        boolean initial = !loaded;
        loaded = true;
        MediaLibrary.Item at = around(0);
        String key = at == null ? restoredKey : at.key;
        restoredKey = null;
        List<MediaLibrary.Item> filtered = new ArrayList<>(scanned.size());
        Set<String> stillListed = new HashSet<>();
        for (MediaLibrary.Item item : scanned) {
            if (excludedTrash.contains(item.key)) stillListed.add(item.key);
            else filtered.add(item);
        }
        excludedTrash.retainAll(stillListed);
        items = filtered;
        adapter.replace(items);
        if (initial && restoreRow < adapter.getCount()) grid.setSelectionFromTop(restoreRow, restoreRowTop);
        int newIndex = find(key);
        if (newIndex >= 0) {
            if (at == null) show(newIndex, false);
            else {
                index = newIndex;
                viewer.bind();
            }
        } else if (at != null) {
            int next = GalleryLogic.nextAfterRemoval(index, items.size());
            if (next >= 0) show(next, true);
            else overview();
        }
        stateOfGrid();
    }
    private int find(String key) {
        if (key == null) return -1;
        for (int i = 0; i < items.size(); i++) {
            if (key.equals(items.get(i).key)) return i;
        }
        return -1;
    }
    private void stateOfGrid() {
        date.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        refreshAccessControl();
        refreshBatch();
    }
    private void pickDate(LocalDate base) {
        if (items.isEmpty()) return;
        LocalDate oldest = items.get(items.size() - 1).day;
        LocalDate newest = items.get(0).day;
        LocalDate start = base.isBefore(oldest) ? oldest : base.isAfter(newest) ? newest : base;
        Dialog dialog = new Dialog(this);
        dialog.getWindow().requestFeature(Window.FEATURE_NO_TITLE);
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setBackground(Glass.panel(this, 27));
        int margin = Glass.dp(this, 10);
        panel.setPadding(margin, margin, margin, margin);
        panel.addView(Glass.label(this, "跳转日期", 19));
        DatePicker picker = new DatePicker(new ContextThemeWrapper(this, R.style.GalleryDatePicker));
        ZoneId zone = ZoneId.systemDefault();
        picker.setMinDate(oldest.atStartOfDay(zone).toInstant().toEpochMilli());
        picker.setMaxDate(newest.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1);
        picker.init(start.getYear(), start.getMonthValue() - 1, start.getDayOfMonth(), null);
        panel.addView(picker, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout actions = new LinearLayout(this);
        TextView cancel = Glass.control(this, "取消");
        cancel.setOnClickListener(v -> dialog.dismiss());
        actions.addView(cancel);
        TextView go = Glass.control(this, "跳转");
        LinearLayout.LayoutParams goParams = new LinearLayout.LayoutParams(-2, -2);
        goParams.setMarginStart(margin);
        actions.addView(go, goParams);
        go.setOnClickListener(v -> {
            picker.clearFocus();
            LocalDate chosen = LocalDate.of(picker.getYear(), picker.getMonth() + 1, picker.getDayOfMonth());
            int row = adapter.datePosition(chosen);
            if (row >= 0) grid.setSelection(row);
            dialog.dismiss();
        });
        panel.addView(actions);
        dialog.setContentView(panel);
        dialog.show();
    }
    private void show(int selected, boolean mark) {
        if (selected < 0 || selected >= items.size() || pendingTrash != null || preparingTrash) return;
        index = selected;
        if (mark) visit();
        viewer.setBlocked(false);
        viewer.setVisibility(View.VISIBLE);
        refreshBatch();
        gallery.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        viewer.open();
    }
    @Override public MediaLibrary.Item around(int step) {
        int pos = GalleryLogic.neighbor(index, step, items.size());
        return pos < 0 ? null : items.get(pos);
    }
    @Override public void advance(int step) {
        int target = GalleryLogic.neighbor(index, step, items.size());
        if (target >= 0) {
            index = target;
            refreshBatch();
            visit();
        }
    }
    private void visit() {
        MediaLibrary.Item selected = around(0);
        if (selected == null) return;
        String key = selected.key;
        counts.put(key, GalleryLogic.nextVisitCount(counts.getOrDefault(key, 0)));
        adapter.notifyDataSetChanged();
        worker.execute(() -> {
            try {
                library.record(key);
            } catch (RuntimeException ignored) {
                ui.post(() -> {
                    if (!destroyed) Toast.makeText(this, "浏览标记未能保存", Toast.LENGTH_SHORT).show();
                });
            }
        });
    }
    @Override public void revealGrid(float opacity) {
        gallery.setAlpha(opacity);
        gallery.setVisibility(opacity > 0f ? View.VISIBLE : View.INVISIBLE);
    }
    @Override public void overview() {
        int row = adapter.itemPosition(index);
        viewer.setVisibility(View.GONE);
        revealGrid(1f);
        gallery.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        index = -1;
        adapter.notifyDataSetChanged();
        if (row >= 0 && (row < grid.getFirstVisiblePosition() || row > grid.getLastVisiblePosition())) {
            int top = adapter.datePosition(adapter.dateAt(row));
            grid.setSelection(row - top <= 3 ? top : row);
        }
    }
    @Override public void trash() {
        MediaLibrary.Item item = around(0);
        if (item == null || pendingTrash != null || preparingTrash || waitingAnimation) return;
        if (!batch.contains(item.key) && !batch.mark(item.key)) {
            Toast.makeText(this, "已标记 500 项，请先提交这一批或取消一些标记", Toast.LENGTH_SHORT).show();
            return;
        }
        saveMarks();
        refreshBatch();
        adapter.notifyDataSetChanged();
        waitingAnimation = true;
        viewer.afterTrash(() -> {
            waitingAnimation = false;
            int next = index + 1;
            while (next < items.size() && batch.contains(items.get(next).key)) next++;
            if (next < items.size()) {
                index = next;
                visit();
                refreshBatch();
            } else {
                overview();
            }
        });
    }

    private void saveMarks() {
        getPreferences(MODE_PRIVATE).edit().putStringSet(MARKS, batch.snapshot()).apply();
    }

    private void refreshBatch() {
        if (batchControl == null || viewer == null) return;
        boolean available = pendingTrash == null && !preparingTrash;
        String label = "待清理 " + batch.size();
        batchControl.setText(label);
        batchControl.setVisibility(batch.size() == 0 ? View.GONE : View.VISIBLE);
        batchControl.setEnabled(available);
        MediaLibrary.Item current = around(0);
        viewer.updateBatch(batch.size(), current != null && batch.contains(current.key), available);
    }

    @Override public void openBatch() {
        if (batch.size() == 0 || preparingTrash || pendingTrash != null || waitingAnimation || viewer.inMotion()) return;
        viewer.stopPlayback();
        Dialog dialog = new Dialog(this);
        dialog.getWindow().requestFeature(Window.FEATURE_NO_TITLE);
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Glass.panel(this, 24));
        int inset = Glass.dp(this, 18);
        panel.setPadding(inset, inset, inset, inset);
        panel.addView(Glass.label(this, "待清理 " + batch.size() + " 项", 19));
        TextView note = Glass.label(this, "上滑只是标记，原文件还在。提交后，Android 会为这一批弹出一次回收站确认。", 14);
        note.setMaxWidth(Glass.dp(this, 260));
        note.setPadding(0, inset / 2, 0, inset);
        panel.addView(note);
        MediaLibrary.Item current = around(0);
        if (current != null && batch.contains(current.key)) {
            addBatchAction(panel, "取消当前这项的标记", () -> {
                batch.remove(Collections.singleton(current.key));
                changedMarks();
                dialog.dismiss();
            });
        }
        addBatchAction(panel, "提交系统确认", () -> {
            dialog.dismiss();
            submitBatch();
        });
        addBatchAction(panel, "清空标记（不删除文件）", () -> {
            batch.remove(batch.snapshot());
            changedMarks();
            dialog.dismiss();
        });
        addBatchAction(panel, "暂不处理", dialog::dismiss);
        dialog.setContentView(panel);
        dialog.show();
    }

    private void addBatchAction(LinearLayout panel, String title, Runnable action) {
        TextView button = Glass.control(this, title);
        button.setGravity(Gravity.CENTER);
        button.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1, -2);
        row.topMargin = Glass.dp(this, 5);
        panel.addView(button, row);
    }

    private void changedMarks() {
        saveMarks();
        refreshBatch();
        adapter.notifyDataSetChanged();
    }

    private void submitBatch() {
        if (pendingTrash != null || preparingTrash || batch.size() == 0) return;
        Set<String> selection = batch.snapshot();
        preparingTrash = true;
        viewer.setBlocked(true);
        refreshBatch();
        worker.execute(() -> {
            try {
                List<String> keys = new ArrayList<>();
                List<Uri> uris = new ArrayList<>();
                for (MediaLibrary.Item current : library.scan()) {
                    if (selection.contains(current.key)) {
                        keys.add(current.key);
                        uris.add(current.uri);
                    }
                }
                ui.post(() -> {
                    if (destroyed) return;
                    if (!foreground) {
                        preparingTrash = false;
                        viewer.setBlocked(false);
                        refreshBatch();
                        return;
                    }
                    // Never silently submit a different subset than the user saw.
                    if (!TrashBatch.matches(selection, keys)) {
                        preparingTrash = false;
                        viewer.setBlocked(false);
                        refreshBatch();
                        Toast.makeText(this, "有标记项目已移走或未授权，请恢复访问或清空后重新标记", Toast.LENGTH_LONG).show();
                        scheduleScan(0);
                        return;
                    }
                    try {
                        PendingIntent request = MediaStore.createTrashRequest(getContentResolver(), uris, true);
                        pendingTrash = keys;
                        preparingTrash = false;
                        startIntentSenderForResult(request.getIntentSender(), TRASH_REQUEST, null, 0, 0, 0);
                    } catch (Exception e) {
                        trashError();
                    }
                });
            } catch (RuntimeException e) {
                ui.post(() -> { if (!destroyed) trashError(); });
            }
        });
    }

    private void trashError() {
        preparingTrash = false;
        pendingTrash = null;
        viewer.setBlocked(false);
        refreshBatch();
        Toast.makeText(this, "无法提交，原文件没有改动，标记仍保留", Toast.LENGTH_LONG).show();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != TRASH_REQUEST) return;
        List<String> submitted = pendingTrash;
        pendingTrash = null;
        viewer.setBlocked(false);
        if (result != RESULT_OK || submitted == null) {
            refreshBatch();
            scheduleScan(0);
            return;
        }
        excludedTrash.addAll(submitted);
        batch.remove(submitted);
        changedMarks();
        if (excludedTrash.contains(restoredKey)) restoredKey = null;
        // Immediately hide confirmed IDs, then rebind from the system index.
        if (loaded) apply(items);
        scheduleScan(0);
        Toast.makeText(this, "已移入系统回收站", Toast.LENGTH_SHORT).show();
    }
    @Override public void onBackPressed() {
        if (viewer.getVisibility() == View.VISIBLE) {
            if (pendingTrash == null && !preparingTrash && !waitingAnimation) {
                viewer.exitAnimated();
            }
        } else super.onBackPressed();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (pendingTrash != null) state.putStringArrayList("pending_batch", new ArrayList<>(pendingTrash));
        state.putStringArrayList("excluded_batch", new ArrayList<>(excludedTrash));
        MediaLibrary.Item item = around(0);
        if (item != null) state.putString("item", item.key);
        state.putInt("row", grid.getFirstVisiblePosition());
        View child = grid.getChildAt(0);
        state.putInt("row_top", child == null ? 0 : child.getTop());
    }
    @Override protected void onDestroy() {
        destroyed = true;
        ui.removeCallbacksAndMessages(null);
        viewer.release();
        loader.close();
        worker.execute(library::close);
        worker.shutdown();
        super.onDestroy();
    }
}
