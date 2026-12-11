package com.stepx.swipegallery;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.Insets;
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
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.DatePicker;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ScrollView;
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
    private List<MediaLibrary.Item> allItems = Collections.emptyList();
    private List<MediaLibrary.Item> items = Collections.emptyList();
    private MediaLibrary library;
    private ImageLoader loader;
    private GalleryGrid adapter;
    private GalleryViewer viewer;
    private FrameLayout root, gallery;
    private LinearLayout empty, galleryHeader;
    private Insets safeInsets = Insets.NONE;
    private boolean immersive, previewBackdrop, updatingGridPadding, gridDecorDirty;
    private LinearLayout settings;
    private TextView resetControl, resetDetails;
    private boolean resettingVisits;
    private ListView grid;
    private GalleryFastHandle fastHandle;
    private PendingReview review;
    private TextView emptyLabel, access, batchControl;
    private View date;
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
        ExitDiagnostics.install(this);
        ExitDiagnostics.step("启动");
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
        if (state != null && state.getBoolean("settings_open")) openSettings();
        if (state == null && !hasAnyAccess()) {
            ui.post(() -> {
                if (!destroyed && !hasAnyAccess()) askAccess();
            });
        }
    }

    private void configureWindow() {
        Window win = getWindow();
        win.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        win.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION
                | WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        win.setDecorFitsSystemWindows(false);
        WindowManager.LayoutParams lp = win.getAttributes();
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        win.setAttributes(lp);
        win.setStatusBarColor(Color.TRANSPARENT);
        win.setNavigationBarColor(Color.TRANSPARENT);
        win.setNavigationBarDividerColor(Color.TRANSPARENT);
        win.setStatusBarContrastEnforced(false);
        win.setNavigationBarContrastEnforced(false);
        win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    }

    private void build() {
        root = new FrameLayout(this);
        setContentView(root);
        gallery = new FrameLayout(this);
        root.addView(gallery, new FrameLayout.LayoutParams(-1, -1));
        grid = new ListView(this);
        grid.setDivider(null);
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        grid.setItemsCanFocus(true);
        grid.setCacheColorHint(Color.TRANSPARENT);
        grid.setClipToPadding(false);
        grid.setVerticalScrollBarEnabled(false);
        grid.setVerticalFadingEdgeEnabled(false);
        adapter = new GalleryGrid(this, loader, counts, new GalleryGrid.Listener() {
            @Override public void open(String key) {
                int item = find(key);
                if (item >= 0) show(item, true);
            }
            @Override public void date(LocalDate day) { pickDate(day); }
        });
        grid.setAdapter(adapter);
        grid.addOnLayoutChangeListener((v, l, t, r, b, pl, pt, pr, pb) -> {
            if (r-l != pr-pl && r > l) {
                LocalDate anchor = adapter.dateAt(grid.getFirstVisiblePosition());
                if (adapter.configureWidth(r-l) && anchor != null) grid.setSelection(adapter.datePosition(anchor));
            }
            if (fastHandle != null) fastHandle.refresh();
        });
        gallery.addView(grid, new FrameLayout.LayoutParams(-1, -1));
        fastHandle = new GalleryFastHandle(this, grid, adapter);
        gallery.addView(fastHandle, new FrameLayout.LayoutParams(-1, -1));

        int pad = Glass.dp(this, 6);
        galleryHeader = new LinearLayout(this);
        galleryHeader.setOrientation(LinearLayout.VERTICAL);
        date = galleryIcon(R.drawable.ic_calendar, "按日期跳转", this::chooseDateFromTop);
        galleryHeader.addView(screenHeader("所有照片", date,
                galleryIcon(R.drawable.ic_options, "设置", this::openSettings)),
                new LinearLayout.LayoutParams(-1, Glass.dp(this, 60)));
        access = Glass.control(this, "管理照片与视频访问");
        access.setOnClickListener(v -> askAccess());
        LinearLayout.LayoutParams accessSlot = new LinearLayout.LayoutParams(-2, -2);
        accessSlot.gravity = Gravity.CENTER_HORIZONTAL;
        accessSlot.bottomMargin = pad;
        galleryHeader.addView(access, accessSlot);
        gallery.addView(galleryHeader, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        batchControl = Glass.control(this, "");
        batchControl.setOnClickListener(v -> openBatch());
        gallery.addView(batchControl, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));

        empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        empty.setBackground(Glass.panel(this, 24));
        int box = Glass.dp(this, 18);
        empty.setPadding(box, box, box, box);
        emptyLabel = Glass.label(this, "正在读取图库…", 15);
        empty.addView(emptyLabel);
        gallery.addView(empty, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        viewer = new GalleryViewer(this, loader, this);
        viewer.setVisibility(View.GONE);
        root.addView(viewer, new FrameLayout.LayoutParams(-1, -1));
        buildSettings();

        galleryHeader.addOnLayoutChangeListener((v, l, t, r, b, pl, pt, pr, pb) -> scheduleGridPadding());
        batchControl.addOnLayoutChangeListener((v, l, t, r, b, pl, pt, pr, pb) -> scheduleGridPadding());
        root.setOnApplyWindowInsetsListener((v, w) -> {
            safeInsets = w.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            // Only fixed controls stay in the safe area. The list itself reaches both display edges.
            applySafeMargins(gallery, Insets.of(safeInsets.left, 0, safeInsets.right, 0));
            applySafeMargins(galleryHeader, Insets.of(0, safeInsets.top, 0, 0));
            applySafeMargins(batchControl, Insets.of(0, 0, 0, safeInsets.bottom + Glass.dp(this, 6)));
            updateViewerInsets();
            applySafeMargins(settings, safeInsets);
            scheduleGridPadding();
            return w;
        });
        root.requestApplyInsets();
        refreshBatch();
        refreshAccessControl();
    }

    private void scheduleGridPadding() {
        if (updatingGridPadding || grid == null) return;
        updatingGridPadding = true;
        grid.post(() -> {
            updatingGridPadding = false;
            if (destroyed) return;
            int leading = safeInsets.top + galleryHeader.getHeight();
            fastHandle.safeTrack(leading + Glass.dp(this, 4), safeInsets.bottom
                    + (batchControl.getVisibility() == View.VISIBLE ? batchControl.getHeight() : 0) + Glass.dp(this, 10));
            int trailing = batchControl.getVisibility() == View.VISIBLE
                    ? safeInsets.bottom + batchControl.getHeight() + Glass.dp(this, 12) : 0;
            if (grid.getPaddingTop() != leading || grid.getPaddingBottom() != trailing) {
                grid.setPadding(0, leading, 0, trailing);
            }
        });
    }

    private void applySafeMargins(View view, Insets safe) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
        if (lp.leftMargin == safe.left && lp.topMargin == safe.top
                && lp.rightMargin == safe.right && lp.bottomMargin == safe.bottom) return;
        lp.setMargins(safe.left, safe.top, safe.right, safe.bottom);
        view.setLayoutParams(lp);
    }

    private void updateViewerInsets() {
        if (viewer == null) return;
        // The photo stage must extend under both transparent bars. Pad only
        // the viewer's fixed chrome; a dragged/tilted card can cross the safe edge.
        applySafeMargins(viewer, immersive ? Insets.NONE
                : Insets.of(safeInsets.left, 0, safeInsets.right, 0));
        viewer.setControlInsets(immersive ? 0 : safeInsets.top, immersive ? 0 : safeInsets.bottom);
    }

    @Override public void fullScreenChanged(boolean fullScreen) {
        boolean modeChanged = immersive != fullScreen;
        immersive = fullScreen;
        previewBackdrop = false;
        paintWindowBackground();
        updateViewerInsets();
        if (modeChanged) updateSystemBars();
    }

    @Override public void pinchBackdrop(boolean revealing) {
        if (!immersive || previewBackdrop == revealing) return;
        previewBackdrop = revealing;
        paintWindowBackground();
    }

    private void paintWindowBackground() {
        int color = immersive && !previewBackdrop ? Color.BLACK : Color.TRANSPARENT;
        if (root != null) root.setBackgroundColor(color);
        // Cover any area that the device reserves outside the app's content frame.
        getWindow().setBackgroundDrawable(new ColorDrawable(color));
    }

    private void updateSystemBars() {
        WindowInsetsController c = getWindow().getInsetsController();
        if (c == null) return;
        c.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        if (immersive) c.hide(WindowInsets.Type.systemBars());
        else c.show(WindowInsets.Type.systemBars());
    }

    @Override public void onWindowFocusChanged(boolean active) {
        super.onWindowFocusChanged(active);
        if (active) updateSystemBars();
    }

    private ImageButton galleryIcon(int res, String label, Runnable action) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(res);
        b.setScaleType(ImageView.ScaleType.CENTER);
        b.setContentDescription(label);
        b.setBackground(Glass.iconBackground(this, 23));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private FrameLayout screenHeader(String caption, View left, View right) {
        FrameLayout row = new FrameLayout(this);
        TextView title = Glass.label(this, caption, 20);
        title.setGravity(Gravity.CENTER);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setAccessibilityHeading(true);
        title.setPadding(Glass.dp(this, 17), 0, Glass.dp(this, 17), 0);
        title.setBackground(Glass.softPill(this, 21));
        row.addView(title, new FrameLayout.LayoutParams(-2, Glass.dp(this, 41), Gravity.CENTER));
        if (left != null) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Glass.dp(this, 46), Glass.dp(this, 46),
                    Gravity.CENTER_VERTICAL | Gravity.START);
            lp.setMarginStart(Glass.dp(this, 13));
            row.addView(left, lp);
        }
        if (right != null) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Glass.dp(this, 46), Glass.dp(this, 46),
                    Gravity.CENTER_VERTICAL | Gravity.END);
            lp.setMarginEnd(Glass.dp(this, 13));
            row.addView(right, lp);
        }
        return row;
    }

    private void chooseDateFromTop() {
        LocalDate current = adapter.dateAt(grid.getFirstVisiblePosition());
        pickDate(current == null ? LocalDate.now() : current);
    }

    private void buildSettings() {
        settings = new LinearLayout(this);
        settings.setOrientation(LinearLayout.VERTICAL);
        settings.setClickable(true);
        settings.setVisibility(View.GONE);
        LinearLayout.LayoutParams header = new LinearLayout.LayoutParams(-1, Glass.dp(this, 60));
        settings.addView(screenHeader("设置", galleryIcon(R.drawable.ic_gallery_back, "返回图库", this::closeSettings),
                null), header);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setClipToPadding(false);
        settings.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout options = new LinearLayout(this);
        options.setOrientation(LinearLayout.VERTICAL);
        int side = Glass.dp(this, 17);
        options.setPadding(side, Glass.dp(this, 8), side, side);
        scroll.addView(options);

        LinearLayout history = settingGroup(options, "浏览记录");
        resetDetails = settingsText("绿点和淡绿色蒙版只记录你在这台设备上看过的照片与视频。", 14);
        history.addView(resetDetails);
        resetControl = Glass.control(this, "重置浏览记录");
        resetControl.setTextColor(0xFFFFBAC7);
        resetControl.setOnClickListener(v -> confirmResetVisits());
        addSettingsRow(history, resetControl);

        LinearLayout accessGroup = settingGroup(options, "相册访问");
        accessGroup.addView(settingsText("照片和视频在本机读取，不会上传。只授予部分权限时，图库仅显示选中的项目。", 14));
        TextView manage = Glass.control(this, "打开系统权限设置");
        manage.setOnClickListener(v -> {
            Intent app = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(app);
        });
        addSettingsRow(accessGroup, manage);

        LinearLayout gestureGroup = settingGroup(options, "查看与清理");
        gestureGroup.addView(settingsText("默认用圆角卡片查看。点照片进黑底全屏；长图可上下读。上滑标记后，在「待清理」里一次提交。", 14));
        LinearLayout diagnostics = settingGroup(options, "异常诊断");
        diagnostics.addView(settingsText("只在本机保留异常类型和代码位置，不记录照片或路径。你点复制后才能自行分享。", 14));
        TextView copy = Glass.control(this, "复制最近异常");
        copy.setOnClickListener(v -> copyLastExit());
        addSettingsRow(diagnostics, copy);
        String version = "";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {}
        TextView about = Glass.label(this, getString(R.string.app_name) + "  " + version, 12);
        about.setPadding(0, Glass.dp(this, 4), 0, Glass.dp(this, 7));
        options.addView(about, new LinearLayout.LayoutParams(-1, -2));
        root.addView(settings, new FrameLayout.LayoutParams(-1, -1));
    }

    private void copyLastExit() {
        worker.execute(() -> {
            String report = ExitDiagnostics.latest(this);
            ui.post(() -> {
                if (destroyed || !foreground) return;
                android.content.ClipboardManager clipboard =
                        getSystemService(android.content.ClipboardManager.class);
                if (report.isEmpty() || clipboard == null) {
                    Toast.makeText(this, "没有找到可复制的异常记录", Toast.LENGTH_SHORT).show();
                    return;
                }
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("一掠图库异常", report));
                if (Build.VERSION.SDK_INT < 33)
                    Toast.makeText(this, "已复制异常记录", Toast.LENGTH_SHORT).show();
            });
        });
    }

    private LinearLayout settingGroup(LinearLayout area, String caption) {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setBackground(Glass.panel(this, 22));
        int pad = Glass.dp(this, 15);
        section.setPadding(pad, pad, pad, pad);
        TextView text = settingsText(caption, 17);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setPadding(0, 0, 0, Glass.dp(this, 7));
        section.addView(text);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Glass.dp(this, 11);
        area.addView(section, lp);
        return section;
    }

    private TextView settingsText(String title, int size) {
        TextView text = Glass.label(this, title, size);
        text.setTextColor(0xFFF1F5F8);
        text.setLineSpacing(Glass.dp(this, 2), 1f);
        return text;
    }

    private void addSettingsRow(LinearLayout parent, TextView text) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Glass.dp(this, 11);
        text.setGravity(Gravity.CENTER);
        parent.addView(text, lp);
    }

    private void openSettings() {
        if (pendingTrash != null || preparingTrash || viewer.getVisibility() == View.VISIBLE) return;
        gallery.setVisibility(View.INVISIBLE);
        gallery.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        settings.setVisibility(View.VISIBLE);
        fullScreenChanged(false);
    }

    private void closeSettings() {
        if (resettingVisits) return;
        settings.setVisibility(View.GONE);
        fullScreenChanged(false);
        revealGrid(1f);
        gallery.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
    }

    private void confirmResetVisits() {
        if (resettingVisits) return;
        Dialog dialog = new Dialog(this);
        dialog.getWindow().requestFeature(Window.FEATURE_NO_TITLE);
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        LinearLayout area = new LinearLayout(this);
        area.setOrientation(LinearLayout.VERTICAL);
        area.setPadding(Glass.dp(this, 14), Glass.dp(this, 14), Glass.dp(this, 14), Glass.dp(this, 2));
        LinearLayout section = settingGroup(area, "重置浏览记录？");
        TextView details = settingsText("绿色浏览标记会清空，不会删除照片、视频或待清理标记。", 14);
        details.setMaxWidth(Glass.dp(this, 250));
        section.addView(details);
        TextView confirm = Glass.control(this, "重置记录");
        confirm.setTextColor(0xFFFFBAC7);
        confirm.setOnClickListener(v -> {
            dialog.dismiss();
            resetVisits();
        });
        addSettingsRow(section, confirm);
        TextView cancel = Glass.control(this, "取消");
        cancel.setOnClickListener(v -> dialog.dismiss());
        addSettingsRow(section, cancel);
        dialog.setContentView(area);
        dialog.show();
    }

    private void resetVisits() {
        if (resettingVisits) return;
        resettingVisits = true;
        generation++;            // Ignore any older query that still carries pre-reset counts.
        ui.removeCallbacks(reload);
        resetControl.setEnabled(false);
        resetControl.setText("正在重置…");
        worker.execute(() -> {
            boolean ok;
            try {
                library.clearVisits();
                ok = true;
            } catch (RuntimeException e) {
                ok = false;
            }
            boolean completed = ok;
            ui.post(() -> {
                if (destroyed) return;
                resettingVisits = false;
                resetControl.setText("重置浏览记录");
                resetControl.setEnabled(true);
                if (completed) {
                    counts.clear();
                    invalidateGridDecor();
                    resetDetails.setText("浏览记录已重置。下次打开照片或视频会重新计数。");
                } else {
                    Toast.makeText(this, "浏览记录未能重置，请重试", Toast.LENGTH_SHORT).show();
                }
                scheduleScan(0);
            });
        });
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
        access.setText(hasAnyAccess() ? "管理照片与视频访问" : "允许读取照片与视频");
        emptyLabel.setText(!hasAnyAccess() ? "授权后即可查看本机照片和视频"
                : loaded ? (batch.size() > 0 ? "图库没有可显示的项目，可在待清理中恢复" : "没有可访问的照片或视频")
                : "正在读取图库…");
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
        if (destroyed || resettingVisits) return;
        if (pendingTrash != null || preparingTrash || waitingAnimation || viewer.inMotion() || fastHandle.isDragging()) {
            scheduleScan(350);
            return;
        }
        int version = ++generation;
        Set<String> checked = batch.snapshot();
        worker.execute(() -> {
            MediaLibrary.Scan scanned;
            boolean full = hasFullAccess();
            Set<String> volumesBefore = full ? library.availableVolumes() : Collections.emptySet();
            Map<String, Integer> previous;
            try {
                scanned = library.scanState();
                previous = library.visits();
            } catch (RuntimeException e) {
                ui.post(() -> {
                    if (!destroyed && version == generation)
                        Toast.makeText(this, "读取图库失败，返回后可重试", Toast.LENGTH_SHORT).show();
                });
                return;
            }
            Set<String> confirmedVolumes = new HashSet<>(volumesBefore);
            if (!hasFullAccess() || !scanned.complete) confirmedVolumes.clear();
            else confirmedVolumes.retainAll(library.availableVolumes());
            ui.post(() -> {
                if (destroyed || resettingVisits || version != generation) return;
                if (pendingTrash != null || preparingTrash || waitingAnimation || viewer.inMotion() || fastHandle.isDragging()) {
                    scheduleScan(350);
                    return;
                }
                for (Map.Entry<String, Integer> entry : previous.entrySet()) {
                    counts.merge(entry.getKey(), entry.getValue(), Math::max);
                }
                if (hasFullAccess() && !confirmedVolumes.isEmpty()) {
                    Set<String> visibleKeys = new HashSet<>();
                    for (MediaLibrary.Item item : scanned.items)
                        if (batch.contains(item.key)) visibleKeys.add(item.key);
                    if (batch.pruneMissing(visibleKeys, confirmedVolumes, checked)) saveMarks();
                }
                apply(scanned.items);
            });
        });
    }
    private void apply(List<MediaLibrary.Item> scanned) {
        boolean initial = !loaded;
        loaded = true;
        MediaLibrary.Item at = around(0);
        String key = at == null ? restoredKey : at.key;
        restoredKey = null;
        allItems = scanned;
        Set<String> stillListed = new HashSet<>();
        for (MediaLibrary.Item item : allItems)
            if (excludedTrash.contains(item.key)) stillListed.add(item.key);
        excludedTrash.retainAll(stillListed);
        rebuildVisible();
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
        if (review != null) review.refresh(allItems, batch.snapshot());
    }

    private void rebuildVisible() {
        int firstRow = grid.getFirstVisiblePosition();
        LocalDate anchorDay = adapter.dateAt(firstRow);
        View child = grid.getChildAt(0);
        int offset = child == null ? 0 : child.getTop() - grid.getPaddingTop();
        GalleryLogic.Row row = anchorDay == null ? null : adapter.getItem(firstRow);
        String anchorKey = row == null || row.count == 0 || row.first >= items.size()
                ? null : items.get(row.first).key;
        Set<String> hidden = batch.snapshot();
        hidden.addAll(excludedTrash);
        items = GalleryLogic.visibleMedia(allItems, it -> it.key, hidden);
        gridDecorDirty = false;
        adapter.replace(items);
        if (anchorDay != null) {
            int anchorIndex = find(anchorKey);
            int target = anchorIndex < 0 ? adapter.datePosition(anchorDay) : adapter.itemPosition(anchorIndex);
            if (target >= 0) grid.setSelectionFromTop(target, offset);
        }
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
        grid.post(fastHandle::refresh);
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
        if (selected < 0 || selected >= items.size() || pendingTrash != null || preparingTrash
                || settings.getVisibility() == View.VISIBLE) return;
        ExitDiagnostics.step("打开媒体");
        index = selected;
        viewer.setBlocked(false);
        viewer.setVisibility(View.VISIBLE);
        if (mark) visit();
        refreshBatch();
        gallery.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        viewer.open();
    }
    @Override public MediaLibrary.Item around(int step) {
        int pos = GalleryLogic.neighbor(index, step, items.size());
        return pos < 0 ? null : items.get(pos);
    }
    @Override public void advance(int step) {
        ExitDiagnostics.step("左右切换");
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
        invalidateGridDecor();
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
    private void invalidateGridDecor() {
        if (viewer != null && viewer.getVisibility() == View.VISIBLE && gallery.getVisibility() != View.VISIBLE) {
            gridDecorDirty = true;
        } else {
            gridDecorDirty = false;
            adapter.notifyDataSetChanged();
        }
    }

    @Override public void revealGrid(float opacity) {
        if (opacity > 0f && gridDecorDirty) {
            gridDecorDirty = false;
            adapter.notifyDataSetChanged();
        }
        gallery.setAlpha(opacity);
        gallery.setVisibility(opacity > 0f ? View.VISIBLE : View.INVISIBLE);
    }
    @Override public void overview() {
        ExitDiagnostics.step("返回总览");
        fullScreenChanged(false);
        int row = adapter.itemPosition(index);
        viewer.setVisibility(View.GONE);
        revealGrid(1f);
        gallery.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        index = -1;
        if (row >= 0 && (row < grid.getFirstVisiblePosition() || row > grid.getLastVisiblePosition())) {
            int top = adapter.datePosition(adapter.dateAt(row));
            grid.setSelection(row - top <= 3 ? top : row);
        }
    }
    private int nextAfterMarkIndex() {
        return GalleryLogic.neighbor(index, 1, items.size());
    }

    @Override public MediaLibrary.Item nextAfterMark() {
        int next = nextAfterMarkIndex();
        return next < 0 ? null : items.get(next);
    }

    @Override public void trash() {
        ExitDiagnostics.step("上滑标记");
        MediaLibrary.Item item = around(0);
        if (item == null || pendingTrash != null || preparingTrash || waitingAnimation) return;
        if (!batch.contains(item.key) && !batch.mark(item.key)) {
            Toast.makeText(this, "已标记 500 项，请先提交这一批或取消一些标记", Toast.LENGTH_SHORT).show();
            return;
        }
        saveMarks();
        refreshBatch();
        waitingAnimation = true;
        viewer.afterTrash(() -> {
            waitingAnimation = false;
            MediaLibrary.Item next = nextAfterMark();
            rebuildVisible();
            index = next == null ? -1 : find(next.key);
            if (index >= 0) visit();
            else overview();
            stateOfGrid();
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
        scheduleGridPadding();
        MediaLibrary.Item current = around(0);
        viewer.updateBatch(batch.size(), current != null && batch.contains(current.key), available);
    }

    @Override public void openBatch() {
        if (review != null || batch.size() == 0 || preparingTrash || pendingTrash != null || waitingAnimation || viewer.inMotion()) return;
        ExitDiagnostics.step("待清理复核");
        viewer.stopPlayback();
        fullScreenChanged(false);
        review = new PendingReview(this, loader, new PendingReview.Listener() {
            @Override public void restore(Set<String> keys) {
                batch.remove(keys);
                changedMarks();
            }
            @Override public void submit() { submitBatch(); }
            @Override public void closed() {
                review = null;
                if (!destroyed) fullScreenChanged(viewer.getVisibility() == View.VISIBLE && viewer.isFullscreen());
            }
        });
        review.refresh(allItems, batch.snapshot());
        review.show();
    }

    private void changedMarks() {
        saveMarks();
        MediaLibrary.Item current = around(0);
        rebuildVisible();
        if (current != null) {
            index = find(current.key);
            if (index < 0) overview();
            else viewer.bind();
        }
        stateOfGrid();
        if (review != null) review.refresh(allItems, batch.snapshot());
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
        scheduleScan(0);
        Toast.makeText(this, "已移入系统回收站", Toast.LENGTH_SHORT).show();
    }
    @Override public void onBackPressed() {
        if (settings.getVisibility() == View.VISIBLE) {
            closeSettings();
        } else if (viewer.getVisibility() == View.VISIBLE) {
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
        state.putBoolean("settings_open", settings.getVisibility() == View.VISIBLE);
        state.putInt("row", grid.getFirstVisiblePosition());
        View child = grid.getChildAt(0);
        state.putInt("row_top", child == null ? 0 : child.getTop() - grid.getPaddingTop());
    }
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (loader != null) loader.trim(level);
    }

    @Override protected void onDestroy() {
        destroyed = true;
        ui.removeCallbacksAndMessages(null);
        if (review != null) review.dismiss();
        viewer.release();
        loader.close();
        worker.execute(library::close);
        worker.shutdown();
        super.onDestroy();
    }
}
