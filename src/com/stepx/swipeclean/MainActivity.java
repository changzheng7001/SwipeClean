package com.stepx.swipeclean;

import android.Manifest;
import com.stepx.swipeclean.MediaRepository.Item;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.format.Formatter;
import android.util.LruCache;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int REQ_PERM = 10;
    private static final int REQ_DEL = 11;

    private static final int S_ALL = 0;
    private static final int S_DAY = 1;
    private static final int S_WEEK = 2;
    private static final int S_MONTH = 3;
    private static final int S_DAYS = 4;

    private final List<Item> pool = new ArrayList<>();     // 全部图片
    private final List<Item> queue = new ArrayList<>();    // 当前筛选后的队列
    private final List<Item> marked = new ArrayList<>();   // 标记删除
    private final List<Item> kept = new ArrayList<>();     // 标记保留
    private final List<Item> later = new ArrayList<>();    // 稍后再看
    private int index = 0;

    private int filterScope = S_ALL;
    private final java.util.HashSet<Integer> selDays = new java.util.HashSet<>();
    private boolean filterShot = false;
    private int filterYear, filterMonth, filterDay;
    private String filterLabel = "全部图片";

    private FrameLayout cardHost;
    private CardView card;
    private ImageView image;

    private CardView nextCard;
    private ImageView nextImage;
    private CardView prevCard;
    private ImageView prevImage;
    private TextView counter, filterTitle, reviewButton;
    private LinearLayout controls;
    private android.widget.ProgressBar progress;
    private ReviewState reviewState;
    private boolean loadingLibrary, inLater;
    private int loadGeneration;
    private int accessMode = -1;
    private List<String> pendingTrash = new ArrayList<>();
    private boolean trashPreparing;
    private LinearLayout loading;
    private LinearLayout trashHint, keepHint, laterHint, backHint;
    private LinearLayout topBar;
    private FrameLayout flyLayer;
    private SharedPreferences prefs;
    private int sens = 60;
    private java.util.Set<String> keptHidden = new java.util.HashSet<>();   // 保留过、以后不再出现的图
    private boolean keepHide = true;     // 开关：保留后是否不再出现              // 灵敏度 10~100，越大越省力
    private static final int DIR_NONE = 0, DIR_RIGHT = 1, DIR_BOTTOM = 2, DIR_TOP = 3, DIR_LEFT = 4;

    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>((int) Math.max(4_194_304L, Math.min(32_000_000L, Runtime.getRuntime().maxMemory() / 8))) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getAllocationByteCount(); }
    };
    private final ExecutorService pool_exec = Executors.newSingleThreadExecutor();
    private final ExecutorService previewExecutor = Executors.newFixedThreadPool(2);
    private String currentUriStr;
    private int enterDir = DIR_NONE;   // 下一张卡的入场方向
    private View flyingOld = null;      // 正在滑出的旧卡，留在原位不搬容器
    private boolean pendingEnter = false;   // 图片还没就绪，等贴好图再播入场动画

    private float downY, downX, curY, curX;
    private android.view.VelocityTracker velocityTracker;
    private float releaseVx, releaseVy;
    private boolean dragging;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("swipeclean", MODE_PRIVATE);
        sens = prefs.getInt("sens", 60);
        keptHidden = new java.util.HashSet<>(prefs.getStringSet("kept_hidden", new java.util.HashSet<>()));
        keepHide = prefs.getBoolean("keep_hide", true);
        filterShot = prefs.getBoolean("filter_shot", false);
        filterScope = prefs.getInt("filter_scope", S_ALL);
        filterYear = prefs.getInt("filter_year", 0);
        filterMonth = prefs.getInt("filter_month", 0);
        filterDay = prefs.getInt("filter_day", 0);
        for (String day : prefs.getStringSet("filter_days", java.util.Collections.emptySet())) {
            try { selDays.add(Integer.parseInt(day)); } catch (NumberFormatException ignored) { }
        }
        reviewState = new ReviewState(prefs.getStringSet("review_v1", java.util.Collections.emptySet()));
        if (b != null) {
            ArrayList<String> pending = b.getStringArrayList("pending_trash");
            if (pending != null) pendingTrash = pending;
        }
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        int mode = photoAccess();
        if (mode != accessMode) {
            accessMode = mode;
            if (mode != 0) loadImages();
            else {
                loadGeneration++;
                loadingLibrary = false;
                cache.evictAll();
                pool.clear();
                queue.clear();
                marked.clear();
                later.clear();
                kept.clear();
                cardHost.removeAllViews();
                card = null;
                filterTitle.setText("未授权相册");
                updateSessionUi();
                showLibraryState("从相册开始", "允许访问照片后，即可离线整理。上滑只做标记，不会删除原图。", "授权访问", this::askPermission);
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        b.putStringArrayList("pending_trash", new ArrayList<>(pendingTrash));
        super.onSaveInstanceState(b);
    }

    @Override
    protected void onDestroy() {
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
        pool_exec.shutdownNow();
        previewExecutor.shutdownNow();
        cache.evictAll();
        super.onDestroy();
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#10141D"));
        root.setClipChildren(false);
        root.setClipToPadding(false);

        cardHost = new FrameLayout(this);
        cardHost.setClipChildren(false);
        cardHost.setClipToPadding(false);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(-1, -1);
        root.addView(cardHost, hp);

        LinearLayout top = new LinearLayout(this);
        topBar = top;
        top.setOrientation(LinearLayout.VERTICAL);
        top.setPadding(dp(4), dp(3), dp(4), dp(4));
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        tlp.setMargins(dp(14), dp(8), dp(14), 0);
        root.addView(top, tlp);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = label("划图清理", 23, "#F3F5FA");
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        if (Build.VERSION.SDK_INT >= 28) brand.setAccessibilityHeading(true);
        titleRow.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        titleRow.addView(makeAction("筛选", "#D7DFEC", this::openFilter));
        titleRow.addView(makeAction("设置", "#D7DFEC", this::openSettings));
        top.addView(titleRow);

        LinearLayout infoRow = new LinearLayout(this);
        infoRow.setGravity(Gravity.CENTER_VERTICAL);
        filterTitle = label("全部图片", 13, "#B9C3D4");
        filterTitle.setSingleLine();
        filterTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        infoRow.addView(filterTitle, new LinearLayout.LayoutParams(0, -2, 1));
        counter = label("", 13, "#A3E6CE");
        infoRow.addView(counter);
        top.addView(infoRow, new LinearLayout.LayoutParams(-1, dp(28)));

        progress = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#A3E6CE")));
        progress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#30394A")));
        progress.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        top.addView(progress, new LinearLayout.LayoutParams(-1, dp(4)));

        trashHint = makeHint(R.drawable.ic_trash, "待清理", "#FFACB4",
                Gravity.TOP | Gravity.CENTER_HORIZONTAL, dp(132));
        root.addView(trashHint);
        keepHint = makeHint(R.drawable.ic_keep, "保留", "#A3E6CE",
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, dp(144));
        root.addView(keepHint);
        laterHint = makeHint(R.drawable.ic_later, "稍后", "#FFD68F",
                Gravity.LEFT | Gravity.CENTER_VERTICAL, dp(26));
        root.addView(laterHint);
        backHint = makeHint(R.drawable.ic_back, "撤回", "#BFD2FF",
                Gravity.RIGHT | Gravity.CENTER_VERTICAL, dp(26));
        root.addView(backHint);

        loading = new LinearLayout(this);
        loading.setOrientation(LinearLayout.VERTICAL);
        loading.setGravity(Gravity.CENTER);
        loading.setPadding(dp(22), dp(8), dp(22), dp(8));
        root.addView(loading, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));

        flyLayer = new FrameLayout(this);
        flyLayer.setClipChildren(false);
        flyLayer.setClipToPadding(false);
        flyLayer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        root.addView(flyLayer, new FrameLayout.LayoutParams(-1, -1));

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(6), dp(4), dp(6), dp(4));
        controls.setBackground(surface("#171E2B", "#303B50", 20));
        LinearLayout actions = new LinearLayout(this);
        addDeckAction(actions, "← 稍后", "#FFD68F", () -> commitLater(false));
        addDeckAction(actions, "↓ 保留", "#A3E6CE", () -> commit(false));
        addDeckAction(actions, "↑ 标记", "#FFACB4", () -> commit(true));
        addDeckAction(actions, "→ 撤回", "#BFD2FF", this::undoLast);
        controls.addView(actions);
        reviewButton = makeAction("待清理", "#F3F5FA", this::openReview);
        reviewButton.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        controls.addView(reviewButton);
        FrameLayout.LayoutParams footer = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        footer.setMargins(dp(12), 0, dp(12), dp(8));
        root.addView(controls, footer);

        setContentView(root);
        android.view.Window win = getWindow();
        win.setStatusBarColor(Color.TRANSPARENT);
        win.setNavigationBarColor(Color.TRANSPARENT);
        win.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int t = insets.getSystemWindowInsetTop(), b = insets.getSystemWindowInsetBottom();
            int l = insets.getSystemWindowInsetLeft(), r = insets.getSystemWindowInsetRight();
            tlp.setMargins(l + dp(14), t + dp(7), r + dp(14), 0);
            top.setLayoutParams(tlp);
            footer.setMargins(l + dp(12), 0, r + dp(12), b + dp(8));
            controls.setLayoutParams(footer);
            return insets;
        });
        View.OnLayoutChangeListener sizeDeck = (v, l, t, r, b, ol, ot, or, ob) -> {
            int bottom = Math.max(0, root.getHeight() - controls.getTop()) + dp(6);
            int topEdge = top.getBottom() + dp(6);
            if (hp.topMargin != topEdge || hp.bottomMargin != bottom
                    || hp.leftMargin != footer.leftMargin || hp.rightMargin != footer.rightMargin) {
                hp.setMargins(footer.leftMargin, topEdge, footer.rightMargin, bottom);
                cardHost.setLayoutParams(hp);
            }
        };
        top.addOnLayoutChangeListener(sizeDeck);
        controls.addOnLayoutChangeListener(sizeDeck);
        root.requestApplyInsets();
    }

    private TextView label(String text, int sp, String color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(Color.parseColor(color));
        return t;
    }

    private GradientDrawable surface(String color, String stroke, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor(color));
        g.setCornerRadius(dp(radius));
        if (stroke != null) g.setStroke(dp(1), Color.parseColor(stroke));
        return g;
    }

    private void addDeckAction(LinearLayout row, String title, String color, Runnable action) {
        TextView button = makeAction(title, color, action);
        button.setPadding(dp(2), 0, dp(2), 0);
        button.setMaxLines(2);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(2), 0, dp(2), 0);
        row.addView(button, lp);
    }

    private void updateSessionUi() {
        progress.setMax(Math.max(1, queue.size()));
        progress.setProgress(index);
        counter.setText(queue.isEmpty() ? "" : Math.min(index + 1, queue.size()) + " / " + queue.size());
        reviewButton.setText("待清理" + (marked.isEmpty() ? "" : "  ·  " + marked.size() + " 张"));
    }

    /** 设置页：手感模式 / 灵敏度 / 关于 */
    private void openSettings() {
        ScrollView sc = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(18), dp(20), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(22));
        bg.setColor(Color.parseColor("#F5292C38"));
        bg.setStroke(dp(1), Color.parseColor("#3DFFFFFF"));
        box.setBackground(bg);
        sc.addView(box);

        TextView title = new TextView(this);
        title.setText("设置");
        title.setTextColor(Color.WHITE);
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(title);

        final TextView sensVal = settingLabel("滑动灵敏度  " + sens + "%");
        box.addView(sensVal);
        SeekBar sb = new SeekBar(this);
        sb.setMax(90);
        sb.setProgress(Math.max(0, Math.min(90, sens - 10)));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int p, boolean fromUser) {
                sens = p + 10;
                sensVal.setText("滑动灵敏度  " + sens + "%");
                prefs.edit().putInt("sens", sens).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });
        box.addView(sb);
        TextView tip = new TextView(this);
        tip.setText("往右更省力、滑入更快；往左更稳、滑入更慢。默认 60% 就是原来的手感");
        tip.setTextSize(11);
        tip.setTextColor(Color.parseColor("#8E8E9C"));
        box.addView(tip);

        TextView reset = settingLine("恢复默认灵敏度（60%）");
        reset.setTextColor(Color.parseColor("#FFD166"));
        reset.setOnClickListener(v -> {
            sens = 60;
            prefs.edit().putInt("sens", 60).apply();
            sb.setProgress(50);
            sensVal.setText("滑动灵敏度  60%");
            Toast.makeText(this, "已恢复默认手感", Toast.LENGTH_SHORT).show();
        });
        box.addView(reset);

        box.addView(settingLabel("照片访问"));
        box.addView(settingLine("离线整理。照片与整理记录不会上传。"));
        if (Build.VERSION.SDK_INT >= 34 && accessMode == 1) {
            box.addView(makeAction("选择更多照片", "#A3E6CE", this::askPermission));
        }
        if (accessMode != 0) box.addView(makeAction("刷新相册", "#BFD2FF", this::loadImages));
        box.addView(settingLabel("保留记录"));
        android.widget.Switch keepSwitch = new android.widget.Switch(this);
        keepSwitch.setText("保留后不再出现");
        keepSwitch.setMinHeight(dp(48));
        keepSwitch.setChecked(keepHide);
        keepSwitch.setOnCheckedChangeListener((v, checked) -> {
            keepHide = checked;
            prefs.edit().putBoolean("keep_hide", checked).apply();
            if (photoAccess() != 0) applyFilter();
        });
        box.addView(keepSwitch);
        TextView hid = settingLine("已设为不再出现：" + keptHidden.size() + " 张（点这里清空）");
        hid.setTextColor(Color.parseColor("#7FD1FF"));
        hid.setOnClickListener(v -> {
            keptHidden.clear();
            prefs.edit().putStringSet("kept_hidden", new java.util.HashSet<>()).apply();
            hid.setText("已设为不再出现：0 张（点这里清空）");
            applyFilter();
            Toast.makeText(this, "已清空，保留过的图会重新出现", Toast.LENGTH_SHORT).show();
        });
        box.addView(hid);

        box.addView(settingLabel("关于"));
        box.addView(settingLine("版本  v" + versionName()));
        final TextView repo = settingLine("项目地址  github.com/changzheng7001/SwipeClean");
        repo.setTextColor(Color.parseColor("#BFD2FF"));
        repo.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/changzheng7001/SwipeClean")));
            } catch (Exception ignored) { }
        });
        box.addView(repo);

        TextView ok = new TextView(this);
        ok.setText("完成");
        ok.setTextSize(15);
        ok.setTextColor(Color.WHITE);
        ok.setGravity(Gravity.CENTER);
        ok.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable og = new GradientDrawable();
        og.setCornerRadius(dp(16));
        og.setColor(Color.parseColor("#4D3A7BD5"));
        ok.setBackground(og);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.setMargins(0, dp(16), 0, 0);
        box.addView(ok, olp);

        AlertDialog dlg = new AlertDialog.Builder(this).setView(sc).create();
        ok.setOnClickListener(v -> dlg.dismiss());
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        dlg.show();
        if (dlg.getWindow() != null) {
            int w = (int) (getResources().getDisplayMetrics().widthPixels * 0.88f);
            dlg.getWindow().setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private TextView settingLabel(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(12);
        v.setTextColor(Color.parseColor("#9A9AA8"));
        v.setPadding(0, dp(16), 0, dp(7));
        return v;
    }

    private TextView settingLine(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(13);
        v.setTextColor(Color.parseColor("#D8D8E2"));
        v.setPadding(0, dp(3), 0, dp(3));
        return v;
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private TextView makeAction(String text, String color, Runnable r) {
        TextView t = label(text, 13, color);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48));
        t.setMinWidth(dp(48));
        t.setPadding(dp(9), dp(4), dp(9), dp(4));
        t.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x40FFFFFF),
                surface("#202A3A", null, 13), null));
        t.setFocusable(true);
        t.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(dp(5), 0, 0, 0);
        t.setLayoutParams(lp);
        return t;
    }

    /** 上滑/下滑时浮现的圆形图标 + 文字 */
    private LinearLayout makeHint(int iconRes, String label, String color, int gravity, int margin) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(Color.parseColor(color));
        iv.setBackground(g);
        iv.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(56), dp(56));
        box.addView(iv, il);

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.parseColor(color));
        tv.setTextSize(13);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.setMargins(0, dp(6), 0, 0);
        box.addView(tv, tl);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, gravity);
        int h = gravity & Gravity.HORIZONTAL_GRAVITY_MASK;
        int v = gravity & Gravity.VERTICAL_GRAVITY_MASK;
        if (h == Gravity.LEFT) lp.setMargins(margin, 0, 0, 0);
        else if (h == Gravity.RIGHT) lp.setMargins(0, 0, margin, 0);
        else if (v == Gravity.TOP) lp.setMargins(0, margin, 0, 0);
        else if (v == Gravity.BOTTOM) lp.setMargins(0, 0, 0, margin);
        else lp.setMargins(0, 0, 0, 0);
        box.setLayoutParams(lp);
        box.setAlpha(0f);
        return box;
    }

    private String fullPhotoPermission() {
        return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_IMAGES
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    private int photoAccess() {
        if (checkSelfPermission(fullPhotoPermission()) == PackageManager.PERMISSION_GRANTED) return 2;
        if (Build.VERSION.SDK_INT >= 34 && checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                == PackageManager.PERMISSION_GRANTED) return 1;
        return 0;
    }

    private void askPermission() {
        if (Build.VERSION.SDK_INT >= 34) {
            requestPermissions(new String[]{fullPhotoPermission(),
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED}, REQ_PERM);
        } else {
            requestPermissions(new String[]{fullPhotoPermission()}, REQ_PERM);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code != REQ_PERM) return;
        accessMode = photoAccess();
        if (accessMode != 0) {
            loadImages();
        } else {
            showLibraryState("还没有相册权限", "可在系统设置中为划图清理开启照片权限。",
                    "打开系统设置", () -> startActivity(new Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + getPackageName()))));
        }
    }

    private void showLibraryState(String title, String description, String button, Runnable action) {
        loading.removeAllViews();
        TextView heading = label(title, 20, "#F3F5FA");
        heading.setGravity(Gravity.CENTER);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        loading.addView(heading);
        TextView body = label(description, 14, "#B9C3D4");
        body.setGravity(Gravity.CENTER);
        body.setPadding(0, dp(8), 0, dp(14));
        loading.addView(body);
        if (button != null) loading.addView(makeAction(button, "#A3E6CE", action));
        loading.setVisibility(View.VISIBLE);
    }

    private void loadImages() {
        if (loadingLibrary) return;
        loadingLibrary = true;
        final int request = ++loadGeneration;
        cardHost.removeAllViews();
        card = nextCard = prevCard = null;
        image = nextImage = prevImage = null;
        cache.evictAll();
        cardHost.setVisibility(View.INVISIBLE);
        controls.setEnabled(false);
        showLibraryState("正在读取相册", "只读取此设备上的照片", null, null);
        MediaRepository repository = new MediaRepository(getContentResolver());
        pool_exec.execute(() -> {
            try {
                List<Item> photos = repository.query();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || request != loadGeneration) return;
                    loadingLibrary = false;
                    if (photoAccess() == 0) return;
                    pool.clear();
                    pool.addAll(photos);
                    marked.clear();
                    later.clear();
                    kept.clear();
                    for (Item it : photos) {
                        ReviewState.Decision decision = reviewState.get(it.key);
                        if (decision == ReviewState.Decision.MARKED) marked.add(it);
                        else if (decision == ReviewState.Decision.LATER) later.add(it);
                    }
                    loading.setVisibility(View.GONE);
                    cardHost.setVisibility(View.VISIBLE);
                    controls.setEnabled(true);
                    applyFilter();
                });
            } catch (RuntimeException e) {
                android.util.Log.w("SwipeClean", "Could not read MediaStore", e);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || request != loadGeneration) return;
                    loadingLibrary = false;
                    showLibraryState("暂时读不到相册", "请检查照片权限，或刷新重试。", "重试", this::loadImages);
                });
            }
        });
    }

    private void saveReview() {
        prefs.edit().putStringSet("review_v1", reviewState.snapshot()).apply();
    }

    private void setDecision(Item it, ReviewState.Decision decision) {
        marked.remove(it);
        later.remove(it);
        if (decision == null) reviewState.clear(it.key);
        else reviewState.set(it.key, decision);
        if (decision == ReviewState.Decision.MARKED) marked.add(it);
        if (decision == ReviewState.Decision.LATER) later.add(it);
        saveReview();
    }

    private void applyFilter() {
        if (loadingLibrary) return;
        inLater = false;
        java.util.Set<String> days = new java.util.HashSet<>();
        for (int day : selDays) days.add(Integer.toString(day));
        prefs.edit().putBoolean("filter_shot", filterShot).putInt("filter_scope", filterScope)
                .putInt("filter_year", filterYear).putInt("filter_month", filterMonth)
                .putInt("filter_day", filterDay).putStringSet("filter_days", days).apply();
        queue.clear();
        long from = 0, to = 0;
        if (filterScope == S_DAY) {
            from = dayStartSec(filterYear, filterMonth, filterDay);
            to = ReviewState.daysAfter(from, 1, java.time.ZoneId.systemDefault());
        } else if (filterScope == S_WEEK) {
            from = weekStartSec(filterYear, filterMonth, filterDay);
            to = ReviewState.daysAfter(from, 7, java.time.ZoneId.systemDefault());
        } else if (filterScope == S_MONTH) {
            from = dayStartSec(filterYear, filterMonth, 1);
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.setTimeInMillis(from * 1000L);
            c.add(java.util.Calendar.MONTH, 1);
            to = c.getTimeInMillis() / 1000L;
        }
        for (Item it : pool) {
            boolean inRange;
            if (filterScope == S_ALL) inRange = true;
            else if (filterScope == S_DAYS) inRange =
                    selDays.contains(it.year * 10000 + it.month * 100 + it.day);
            else inRange = it.added >= from && it.added < to;
            if (!inRange) continue;
            if (filterShot && !it.shot) continue;
            if (!availableForReview(it)) continue;
            queue.add(it);
        }
        index = 0;
        String base;
        if (filterScope == S_DAY) base = filterYear + "年" + filterMonth + "月" + filterDay + "日";
        else if (filterScope == S_WEEK) base = weekLabel();
        else if (filterScope == S_MONTH) base = filterYear + "年" + filterMonth + "月";
        else if (filterScope == S_DAYS) base = "选中的 " + selDays.size() + " 天";
        else base = "全部图片";
        filterLabel = filterShot ? base + " · 仅截图" : base;
        filterTitle.setText(filterLabel + (accessMode == 1 ? " · 部分相册" : ""));
        showNext();
    }

    private String weekLabel() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(weekStartSec(filterYear, filterMonth, filterDay) * 1000L);
        int m1 = c.get(java.util.Calendar.MONTH) + 1, d1 = c.get(java.util.Calendar.DAY_OF_MONTH);
        c.add(java.util.Calendar.DAY_OF_MONTH, 6);
        int m2 = c.get(java.util.Calendar.MONTH) + 1, d2 = c.get(java.util.Calendar.DAY_OF_MONTH);
        return m1 + "月" + d1 + "日-" + m2 + "月" + d2 + "日";
    }

    private long dayStartSec(int y, int m, int d) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.set(y, m - 1, d, 0, 0, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        return c.getTimeInMillis() / 1000L;
    }

    private long weekStartSec(int y, int m, int d) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.set(y, m - 1, d, 0, 0, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        int dow = c.get(java.util.Calendar.DAY_OF_WEEK);
        int back = (dow + 5) % 7;
        c.add(java.util.Calendar.DAY_OF_MONTH, -back);
        return c.getTimeInMillis() / 1000L;
    }

    private void openFilter() {
        if (loadingLibrary || photoAccess() == 0) return;
        int y, m;
        if (filterScope != S_ALL && filterYear > 0 && filterMonth > 0) { y = filterYear; m = filterMonth; }
        else if (!pool.isEmpty()) { y = pool.get(0).year; m = pool.get(0).month; }
        else { java.time.LocalDate today = java.time.LocalDate.now(); y = today.getYear(); m = today.getMonthValue(); }

        final int[] scopeSel = { filterScope == S_ALL ? S_DAY : filterScope };
        final boolean[] shotSel = { filterShot };
        final int[] state = { y, m };
        final java.util.Set<Integer> draftDays = new java.util.HashSet<>(selDays);
        final Runnable[] render0 = new Runnable[1];

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(12), dp(14), dp(10));

        final TextView summary = new TextView(this);
        summary.setTextColor(Color.WHITE);
        summary.setTextSize(13);
        box.addView(summary);

        // 范围粒度
        LinearLayout scopeRow = new LinearLayout(this);
        scopeRow.setOrientation(LinearLayout.HORIZONTAL);
        scopeRow.setPadding(0, dp(10), 0, 0);
        box.addView(scopeRow);
        final String[] scopeNames = {"按日", "按周", "按月", "多选"};
        final int[] scopeVals = { S_DAY, S_WEEK, S_MONTH, S_DAYS };
        final TextView[] scopeChips = new TextView[4];
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView chip = makeChip(scopeNames[i]);
            chip.setOnClickListener(v -> { scopeSel[0] = scopeVals[idx]; render0[0].run(); });
            scopeChips[i] = chip;
            scopeRow.addView(chip);
        }

        // 类型
        LinearLayout typeRow = new LinearLayout(this);
        typeRow.setOrientation(LinearLayout.HORIZONTAL);
        typeRow.setPadding(0, dp(8), 0, dp(4));
        box.addView(typeRow);
        final String[] typeNames = {"全部图片", "仅截图"};
        final TextView[] typeChips = new TextView[2];
        for (int i = 0; i < 2; i++) {
            final boolean isShot = i == 1;
            TextView chip = makeChip(typeNames[i]);
            chip.setOnClickListener(v -> { shotSel[0] = isShot; render0[0].run(); });
            typeChips[i] = chip;
            typeRow.addView(chip);
        }

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        nav.setPadding(0, dp(6), 0, dp(2));
        box.addView(nav);

        TextView prev = makeNavBtn("\u2039");
        TextView next = makeNavBtn("\u203a");
        final TextView title = new TextView(this);
        title.setTextColor(Color.WHITE);
        title.setTextSize(16);
        title.setGravity(Gravity.CENTER);
        prev.setContentDescription("上个月");
        next.setContentDescription("下个月");
        nav.addView(prev);
        nav.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nav.addView(next);

        LinearLayout weekHead = new LinearLayout(this);
        weekHead.setOrientation(LinearLayout.HORIZONTAL);
        box.addView(weekHead);
        String[] wk = {"一", "二", "三", "四", "五", "六", "日"};
        for (String w : wk) {
            TextView t = new TextView(this);
            t.setText(w);
            t.setTextColor(Color.parseColor("#8A8A99"));
            t.setTextSize(11);
            t.setGravity(Gravity.CENTER);
            weekHead.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }

        final LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        box.addView(grid);

        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(10), 0, 0);
        box.addView(foot);

        ScrollView scroller = new ScrollView(this);
        scroller.addView(box);
        final AlertDialog dialog = new AlertDialog.Builder(this).setTitle("筛选照片").setView(scroller)
                .setNegativeButton("取消", null).create();

        TextView allBtn = makeFootBtn("不限日期");
        allBtn.setOnClickListener(v -> {
            filterScope = S_ALL;
            filterShot = shotSel[0];
            dialog.dismiss();
            applyFilter();
        });
        foot.addView(allBtn);

        final TextView multiBtn = makeFootBtn("开始整理");
        multiBtn.setOnClickListener(v -> {
            if (draftDays.isEmpty()) {
                Toast.makeText(MainActivity.this, "请先选择日期", Toast.LENGTH_SHORT).show();
                return;
            }
            selDays.clear();
            selDays.addAll(draftDays);
            filterYear = state[0];
            filterMonth = state[1];
            filterDay = 1;
            filterScope = S_DAYS;
            filterShot = shotSel[0];
            dialog.dismiss();
            applyFilter();
        });
        foot.addView(multiBtn);

        render0[0] = new Runnable() {
            @Override public void run() {
                for (int i = 0; i < 4; i++) styleChip(scopeChips[i], scopeVals[i] == scopeSel[0]);
                styleChip(typeChips[0], !shotSel[0]);
                styleChip(typeChips[1], shotSel[0]);

                final int year = state[0], month = state[1];
                title.setText(year + "年" + month + "月");
                grid.removeAllViews();

                int totalAll = 0, totalPick = 0, shotN = 0, maxCount = 1;
                int[] dayCount = new int[32];
                for (Item it : pool) {
                    if (!availableForReview(it)) continue;
                    if (it.year == year && it.month == month && it.day >= 1 && it.day <= 31) {
                        if (it.shot) shotN++;
                        totalAll++;
                        if (!shotSel[0] || it.shot) {
                            dayCount[it.day]++;
                            totalPick++;
                            if (dayCount[it.day] > maxCount) maxCount = dayCount[it.day];
                        }
                    }
                }
                String mode;
                if (scopeSel[0] == S_DAY) mode = "点日期查看当天";
                else if (scopeSel[0] == S_WEEK) mode = "点日期查看所在周";
                else if (scopeSel[0] == S_MONTH) mode = "点日期查看所在月";
                else mode = "点多天可自由组合，底部开始整理（已选 " + draftDays.size() + " 天）";
                summary.setText("本月待整理 " + totalAll + " 张（截图 " + shotN + "），点击可选 " + totalPick + " 张\n" + mode);
                multiBtn.setVisibility(scopeSel[0] == S_DAYS ? View.VISIBLE : View.GONE);
                multiBtn.setText("开始整理 " + draftDays.size() + " 天");

                java.util.Calendar c = java.util.Calendar.getInstance();
                c.set(year, month - 1, 1);
                int firstDow = c.get(java.util.Calendar.DAY_OF_WEEK);
                int offset = (firstDow + 5) % 7;
                int days = c.getActualMaximum(java.util.Calendar.DAY_OF_MONTH);
                int rows = (offset + days + 6) / 7;

                for (int r = 0; r < rows; r++) {
                    LinearLayout row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    grid.addView(row, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    for (int col = 0; col < 7; col++) {
                        final int dayNo = r * 7 + col - offset + 1;
                        LinearLayout cell = new LinearLayout(MainActivity.this);
                        cell.setOrientation(LinearLayout.VERTICAL);
                        cell.setGravity(Gravity.CENTER);
                        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(44), 1f);
                        clp.setMargins(dp(2), dp(2), dp(2), dp(2));
                        row.addView(cell, clp);
                        if (dayNo < 1 || dayNo > days) continue;

                        int cnt = dayCount[dayNo];
                        TextView dn = new TextView(MainActivity.this);
                        dn.setText(String.valueOf(dayNo));
                        dn.setGravity(Gravity.CENTER);
                        dn.setTextSize(12);
                        dn.setTextColor(cnt > 0 ? Color.WHITE : Color.parseColor("#5E5E6C"));
                        cell.addView(dn);

                        TextView cn = new TextView(MainActivity.this);
                        cn.setGravity(Gravity.CENTER);
                        cn.setTextSize(9);
                        if (cnt > 0) {
                            boolean picked = scopeSel[0] == S_DAYS && draftDays.contains(year * 10000 + month * 100 + dayNo);
                            cn.setText(cnt + "");
                            cn.setTextColor(picked ? Color.WHITE : Color.parseColor("#D9E4FF"));
                            GradientDrawable g = new GradientDrawable();
                            if (picked) {
                                g.setColor(Color.parseColor("#F2A23C"));
                                g.setStroke(dp(2), Color.WHITE);
                            } else {
                                int a = 45 + (int) (175f * cnt / maxCount);
                                g.setColor(Color.argb(Math.min(235, a), 58, 123, 213));
                            }
                            g.setCornerRadius(dp(9));
                            cell.setBackground(g);
                            cell.setFocusable(true);
                            cell.setContentDescription(month + "月" + dayNo + "日，" + cnt + " 张"
                                    + (picked ? "，已选中" : ""));
                            cell.setOnClickListener(v -> {
                                if (scopeSel[0] == S_DAYS) {
                                    int key = year * 10000 + month * 100 + dayNo;
                                    if (!draftDays.remove(key)) draftDays.add(key);
                                    render0[0].run();
                                    return;
                                }
                                filterScope = scopeSel[0];
                                filterShot = shotSel[0];
                                filterYear = year;
                                filterMonth = month;
                                filterDay = dayNo;
                                dialog.dismiss();
                                applyFilter();
                            });
                        } else {
                            cn.setText("\u2014");
                            cn.setTextColor(Color.parseColor("#33333D"));
                        }
                        cell.addView(cn);
                    }
                }
            }
        };

        render0[0].run();
        prev.setOnClickListener(v -> {
            state[1]--;
            if (state[1] < 1) { state[1] = 12; state[0]--; }
            render0[0].run();
        });
        next.setOnClickListener(v -> {
            state[1]++;
            if (state[1] > 12) { state[1] = 1; state[0]++; }
            render0[0].run();
        });

        dialog.show();
    }

    private TextView makeChip(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), dp(7), dp(14), dp(7));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(8), 0);
        t.setLayoutParams(lp);
        styleChip(t, false);
        return t;
    }

    private void styleChip(TextView t, boolean active) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setColor(active ? Color.parseColor("#3A7BD5") : Color.parseColor("#2A2A34"));
        t.setBackground(g);
        t.setTextColor(active ? Color.WHITE : Color.parseColor("#B8B8C6"));
    }

    private TextView makeNavBtn(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(22);
        t.setTextColor(Color.parseColor("#7FD1FF"));
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(18), dp(2), dp(18), dp(6));
        return t;
    }

    private TextView makeFootBtn(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setTextColor(Color.WHITE);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor("#2A2A34"));
        g.setCornerRadius(dp(12));
        t.setBackground(g);
        t.setPadding(dp(20), dp(8), dp(20), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(6), 0, dp(6), 0);
        t.setLayoutParams(lp);
        return t;
    }

    private void showNext() {
        updateSessionUi();
        hideHints(null);
        if (index >= queue.size()) {
            cardHost.removeAllViews();
            card = null;
            image = null;
            prevCard = null;
            prevImage = null;
            nextCard = null;
            nextImage = null;
            showDone();
            return;
        }
        final Item it = queue.get(index);
        currentUriStr = it.uri.toString();

        boolean reused = false;
        if (nextCard != null && nextImage != null && nextImage.getDrawable() != null
                && currentUriStr.equals(nextImage.getTag())) {
            // 接龙：已加载好的下一张直接提为当前卡，避免销毁重建导致闪一下
            if (prevCard != null && prevCard != flyingOld && prevCard.getParent() == cardHost) cardHost.removeView(prevCard);
            if (card != null && card != flyingOld && card.getParent() == cardHost) cardHost.removeView(card);
            card = nextCard;
            image = nextImage;
            card.setScaleX(1f);
            card.setScaleY(1f);
            card.setAlpha(1f);
            card.setRotation(0f);
            card.setTranslationX(0f);
            card.setTranslationY(0f);
            while (card.getChildCount() > 1) card.removeViewAt(card.getChildCount() - 1);
            addDeco(card, it);
            reused = true;
        }

        prevCard = null;
        prevImage = null;
        nextCard = null;
        nextImage = null;

        if (!reused) {
            // 旧卡片先留在下面垫着，等新图加载完再移除，避免黑帧闪烁
            staleViews.clear();
            for (int i = 0; i < cardHost.getChildCount(); i++) {
                View ch = cardHost.getChildAt(i);
                if (ch != flyingOld) staleViews.add(ch);
            }
            card = new CardView(this);
            card.setAlpha(0f);   // 先透明，等图片贴好再显形
            cardHost.addView(card, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setBackgroundColor(Color.parseColor("#1A1A20"));
            card.addView(image, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            addDeco(card, it);
            // 硬件图层：拖动旋转时不重复光栅化，跟手更顺
            card.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            loadBitmap(it.uri, image);
        }

        createNextCard();

        installGesture();



        if (enterDir != DIR_NONE) {
            int w = cardHost.getWidth() > 0 ? cardHost.getWidth()
                    : getResources().getDisplayMetrics().widthPixels;
            int h = cardHost.getHeight() > 0 ? cardHost.getHeight() : dp(480);
            float ox = 0, oy = 0;
            if (enterDir == DIR_RIGHT) ox = w * 0.62f;
            else if (enterDir == DIR_LEFT) ox = -w * 0.62f;
            else if (enterDir == DIR_TOP) oy = -h * 0.55f;
            else if (enterDir == DIR_BOTTOM) oy = h * 0.55f;
            card.setTranslationX(ox);
            card.setTranslationY(oy);
            card.setScaleX(0.94f);
            card.setScaleY(0.94f);
            card.animate().cancel();
            card.setAlpha(0f);   // 等图贴好再露脸
            pendingEnter = true;
            enterDir = DIR_NONE;
            // 图片还没贴好就先停在起点，等 bind 完成再播，避免动画跑在空白卡上
            if (image != null && image.getDrawable() != null) playEnter();
        }
    }

    /** 记下「保留」过的图，下次不再出现 */
    private boolean availableForReview(Item it) {
        if (reviewState.get(it.key) != null) return false;
        return !keepHide || (!keptHidden.contains(it.key) && !keptHidden.contains(legacyUri(it)));
    }

    private String legacyUri(Item it) {
        return android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                android.content.ContentUris.parseId(it.uri)).toString();
    }

    private void hideKept(String uri) {
        if (!keepHide) return;
        if (keptHidden.add(uri)) {
            prefs.edit().putStringSet("kept_hidden", new java.util.HashSet<>(keptHidden)).apply();
        }
    }

    /** 图贴好后播放入场动画 */
    private void playEnter() {
        if (!pendingEnter || card == null) return;
        pendingEnter = false;
        card.animate().cancel();
        card.setAlpha(0.35f);
        card.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).alpha(1f)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f))
                .setDuration(enterDuration()).start();
    }

    /** 入场时长：灵敏度越低，滑入越慢，动画看得更完整 */
    private int enterDuration() {
        int s = Math.max(10, Math.min(100, sens));
        return (int) (340 - 1.8f * s);   // 100%→160ms  60%→232ms  10%→322ms
    }

    /** 新的下一张垫在最底层，平时停在右侧屏外 */
    private void createNextCard() {
        if (index + 1 >= queue.size()) return;
        nextCard = new CardView(this);
        cardHost.addView(nextCard, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        nextImage = new ImageView(this);
        nextImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        nextImage.setBackgroundColor(Color.parseColor("#1A1A20"));
        nextCard.addView(nextImage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        nextCard.setTranslationX(cardHost.getWidth() > 0 ? cardHost.getWidth()
                : getResources().getDisplayMetrics().widthPixels);
        loadBitmap(queue.get(index + 1).uri, nextImage);
    }

    private TextView infoView;
    private final java.util.List<View> staleViews = new java.util.ArrayList<>();

    /** 卡片上的信息层与截图角标 */
    private void addDeco(CardView c, Item it) {
        infoView = new TextView(this);
        infoView.setTextColor(Color.parseColor("#F2F2F7"));
        infoView.setTextSize(11);
        GradientDrawable ig = new GradientDrawable();
        ig.setCornerRadius(dp(11));
        ig.setColor(Color.parseColor("#A6000000"));
        infoView.setBackground(ig);
        infoView.setPadding(dp(12), dp(6), dp(12), dp(6));
        FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        il.setMargins(dp(10), 0, 0, dp(10));
        c.addView(infoView, il);
        infoView.setText(formatMeta(it));
        if (image != null) image.setContentDescription(it.name + "，" + formatMeta(it));

        if (it.shot) {
            TextView badge = new TextView(this);
            badge.setText("截图");
            badge.setTextColor(Color.WHITE);
            badge.setTextSize(11);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#D93A7BD5"));
            bg.setCornerRadius(dp(9));
            bg.setStroke(dp(1), Color.parseColor("#5CFFFFFF"));
            badge.setBackground(bg);
            badge.setPadding(dp(8), dp(3), dp(8), dp(3));
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.END);
            bl.setMargins(0, dp(10), dp(10), 0);
            c.addView(badge, bl);
        }
    }

    private void loadBitmap(Uri u, ImageView iv) {
        String key = u.toString();
        iv.setTag(key);
        iv.setImageDrawable(null);
        Bitmap hit = cache.get(key);
        if (hit != null) {
            bind(hit, iv);
            return;
        }
        pool_exec.execute(() -> {
            Bitmap bm = decode(u, 2000);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || !key.equals(iv.getTag())) return;
                if (bm != null) cache.put(key, bm);
                bind(bm, iv);
            });
        });
    }

    private Bitmap decode(Uri u, int maxSide) {
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                return android.graphics.ImageDecoder.decodeBitmap(
                        android.graphics.ImageDecoder.createSource(getContentResolver(), u),
                        (decoder, info, source) -> {
                            int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                            float ratio = Math.min(1f, maxSide / (float) Math.max(w, h));
                            decoder.setAllocator(android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE);
                            decoder.setTargetSize(Math.max(1, Math.round(w * ratio)), Math.max(1, Math.round(h * ratio)));
                        });
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (java.io.InputStream is = getContentResolver().openInputStream(u)) {
                BitmapFactory.decodeStream(is, null, o);
            }
            int s = 1;
            while (Math.max(o.outWidth, o.outHeight) / s > maxSide) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s;
            try (java.io.InputStream is = getContentResolver().openInputStream(u)) {
                return BitmapFactory.decodeStream(is, null, o2);
            }
        } catch (Exception e) {
            return null;
        }
    }

    private void bind(Bitmap bm, ImageView iv) {
        boolean isCurrent = iv == image;
        if (isCurrent) {
            clearStale();
            if (card != null && !pendingEnter) card.setAlpha(1f);
            playEnter();
        }
        if (bm == null) {
            iv.setImageDrawable(null);
            if (isCurrent && infoView != null) infoView.setText("无法读取该图片 · 可选「稍后」");
            return;
        }
        iv.setImageBitmap(bm);

    }

    private void clearStale() {
        for (View v : staleViews) {
            if (v != null && v != flyingOld && v.getParent() == cardHost) cardHost.removeView(v);
        }
        staleViews.clear();
    }

    private String formatMeta(Item it) {
        return Formatter.formatShortFileSize(this, it.bytes) + "  ·  "
                + new SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                .format(new Date(it.added * 1000L));
    }

    private void installGesture() {
        card.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (loadingLibrary || trashPreparing || !pendingTrash.isEmpty() || !v.isShown()) return false;
                    downY = e.getRawY();
                    downX = e.getRawX();
                    curY = downY;
                    curX = downX;
                    dragging = true;
                    v.animate().cancel();
                    if (v.getScaleX() != 1f || v.getScaleY() != 1f) {
                        v.setScaleX(1f);
                        v.setScaleY(1f);
                    }
                    if (v.getAlpha() < 1f) v.setAlpha(1f);
                    if (velocityTracker == null) velocityTracker = android.view.VelocityTracker.obtain();
                    velocityTracker.clear();
                    velocityTracker.addMovement(e);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    if (!dragging) return true;
                    curY = e.getRawY();
                    curX = e.getRawX();
                    if (velocityTracker != null) velocityTracker.addMovement(e);
                    float dx = curX - downX;
                    float dy = curY - downY;
                    // 1:1 跟手：手指走多少，卡片就走多少
                    v.setTranslationX(dx);
                    v.setTranslationY(dy);
                    // 默认手感：小位移就有反馈，拖远平滑收住
                    float rot = dx * 0.05f;
                    if (rot > 14f) rot = 14f;
                    else if (rot < -14f) rot = -14f;
                    v.setRotation(rot);

                    updateNextCard(dx, dy);
                    if (dx > 0) updatePrevCard(dx);

                    boolean horizontal = Math.abs(dx) > Math.abs(dy);
                    float shown = Math.min(1f, (horizontal ? Math.abs(dx) : Math.abs(dy)) / dp(120));
                    if (horizontal) {
                        trashHint.setAlpha(0f);
                        keepHint.setAlpha(0f);
                        if (dx < 0) {
                            backHint.setAlpha(0f);
                            showHint(laterHint, shown, 0);
                        } else if (index > 0) {
                            laterHint.setAlpha(0f);
                            showHint(backHint, shown, 0);
                        } else {
                            laterHint.setAlpha(0f);
                            backHint.setAlpha(0f);
                        }
                    } else {
                        laterHint.setAlpha(0f);
                        backHint.setAlpha(0f);
                        if (dy < 0) {
                            keepHint.setAlpha(0f);
                            showHint(trashHint, shown, -1);
                        } else {
                            trashHint.setAlpha(0f);
                            showHint(keepHint, shown, 1);
                        }
                    }
                    return true;
                }
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    if (velocityTracker != null) {
                        velocityTracker.recycle();
                        velocityTracker = null;
                    }
                    resetCard(v);
                    return true;
                case MotionEvent.ACTION_UP: {
                    if (!dragging || v != card) return true;
                    dragging = false;
                    curX = e.getRawX();
                    curY = e.getRawY();
                    releaseVx = 0f;
                    releaseVy = 0f;
                    if (velocityTracker != null) {
                        velocityTracker.addMovement(e);
                        velocityTracker.computeCurrentVelocity(1000, 6000f);
                        releaseVx = velocityTracker.getXVelocity();
                        releaseVy = velocityTracker.getYVelocity();
                        velocityTracker.recycle();
                        velocityTracker = null;
                    }
                    float dx = curX - downX;
                    float dy = curY - downY;
                    boolean horizontal = Math.abs(dx) > Math.abs(dy);
                    final float mul = 60f / Math.max(10, Math.min(100, sens));
                    final float THROW = 620f * mul;
                    final int distH = (int) (44 * mul);
                    final int distV = (int) (50 * mul);
                    boolean throwLeft = dx < -dp(6) && releaseVx < -THROW;
                    boolean throwRight = dx > dp(6) && releaseVx > THROW;
                    if (horizontal && (dx < -dp(distH) || throwLeft)) {
                        commitLater(false);
                    } else if (horizontal && (dx > dp(distH) || throwRight)) {
                        if (index == 0) {
                            resetCard(v);
                        } else {
                            // 撤回：旧卡立刻飞走，状态马上回退，右手快速连滑也不丢
                            liftToFlyLayer(v);
                            v.animate().translationX(dp(780))
                                    .rotation(v.getRotation() + 10f)
                                    .alpha(0.55f).setDuration(240)
                                    .withEndAction(() -> releaseFly(v)).start();
                            hideHints(null);
                            undoLast(true);
                        }
                    } else if (!horizontal && dy < -dp(distV)) {
                        commit(true);
                    } else if (!horizontal && dy > dp(distV)) {
                        commit(false);
                    } else {
                        resetCard(v);
                    }
                    return true;
                }
            }
            return false;
        });
    }


    /** 把旧卡搬到最上层飞行层，按原始偏移精确定位，滑出动画才看得见 */
    private void liftToFlyLayer(View c) {
        if (c == null || c.getParent() != cardHost || flyLayer == null) return;
        int w = cardHost.getWidth(), h = cardHost.getHeight();
        if (w <= 0 || h <= 0) return;
        float tx = c.getTranslationX(), ty = c.getTranslationY();
        c.setOnTouchListener(null);
        c.setClickable(false);
        cardHost.removeView(c);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.leftMargin = cardHost.getLeft() + Math.round(tx);
        lp.topMargin = cardHost.getTop() + Math.round(ty);
        flyLayer.addView(c, lp);
        c.setTranslationX(0f);
        c.setTranslationY(0f);
        flyingOld = c;
    }

    private void releaseFly(View c) {
        if (c == null) return;
        c.animate().cancel();
        if (c.getParent() instanceof ViewGroup) {
            ((ViewGroup) c.getParent()).removeView(c);
        }
        if (flyingOld == c) flyingOld = null;
    }

    /** 没到阈值：平滑归位 */
    private void resetCard(View v) {
        v.animate().cancel();
        v.setAlpha(1f);
        v.setVisibility(View.VISIBLE);
        v.animate().translationX(0f).translationY(0f).rotation(0f)
                .setInterpolator(new android.view.animation.OvershootInterpolator(0.18f))
                .setDuration(170).start();
        hideHints(null);
        updateNextCard(0f, 0f);

        // 兜底：只处理这张卡自己没归位的情况，且避开换卡与入场动画
        v.postDelayed(() -> {
            if (card != v || v.getParent() != cardHost) return;
            if (enterDir != DIR_NONE) return;
            if (v.animate() != null && Math.abs(v.getTranslationX()) > 1f) return;
            if (Math.abs(v.getTranslationY()) > 1f || v.getAlpha() < 1f) {
                v.setTranslationY(0f);
                v.setAlpha(1f);
                v.setVisibility(View.VISIBLE);
            }
        }, 700);
        if (prevCard != null) {
            int w = cardHost.getWidth() > 0 ? cardHost.getWidth()
                    : getResources().getDisplayMetrics().widthPixels;
            prevCard.animate().translationX(w).setDuration(180).start();
        }
    }

    private void updateNextCard(float dx, float dy) {
        if (nextCard == null) return;
        int w = cardHost.getWidth() > 0 ? cardHost.getWidth()
                : getResources().getDisplayMetrics().widthPixels;
        boolean horizontal = Math.abs(dx) > Math.abs(dy);
        if (horizontal && dx > 0) {
            nextCard.setTranslationX(w);
            nextCard.setTranslationY(0f);
            return;
        }
        float dist = Math.max(Math.abs(dx), Math.abs(dy));
        float p = Math.min(1f, dist / (w * 0.75f));
        nextCard.setTranslationX(w * (1f - p));
        nextCard.setTranslationY(0f);
    }

    private void showHint(View hintView, float p, int dir) {
        hintView.setAlpha(p);
        float s = 0.72f + 0.28f * p;
        hintView.setScaleX(s);
        hintView.setScaleY(s);
        hintView.setTranslationY(dir * dp(10) * (1f - p));
    }

    private void hideHints(View animWith) {
        trashHint.animate().alpha(0f).setDuration(150).start();
        keepHint.animate().alpha(0f).setDuration(150).start();
        laterHint.animate().alpha(0f).setDuration(150).start();
        backHint.animate().alpha(0f).setDuration(150).start();
    }

    /** 按松手速度算飞出的时长，甩得越快飞得越快 */
    private void commit(boolean delete) {
        if (loadingLibrary || trashPreparing || !pendingTrash.isEmpty() || card == null || index < 0 || index >= queue.size()) return;
        if (delete && (image == null || image.getDrawable() == null)) {
            resetCard(card);
            Toast.makeText(this, "看清照片后再标记", Toast.LENGTH_SHORT).show();
            return;
        }
        final View c = card;
        final Item it = queue.get(index);
        showHint(delete ? trashHint : keepHint, 1f, delete ? -1 : 1);
        enterDir = DIR_RIGHT;
        // 旧卡搬到飞行层继续滑出，状态立刻推进，新卡同时就位
        liftToFlyLayer(c);
        if (delete) {
            kept.remove(it);
            setDecision(it, ReviewState.Decision.MARKED);
        } else {
            setDecision(it, null);
            if (!kept.contains(it)) kept.add(it);
            hideKept(it.key);
        }
        index++;
        showNext();
        c.animate().translationY(delete ? -dp(780) : dp(780))
                .rotation(c.getRotation() + (delete ? -10f : 10f))
                .alpha(0.55f).setDuration(240)
                .withEndAction(() -> releaseFly(c)).start();
    }

    private void commitLater(boolean right) {
        if (loadingLibrary || trashPreparing || !pendingTrash.isEmpty() || card == null || index < 0 || index >= queue.size()) return;
        final View c = card;
        final Item it = queue.get(index);
        showHint(laterHint, 1f, 0);
        liftToFlyLayer(c);
        kept.remove(it);
        setDecision(it, ReviewState.Decision.LATER);
        index++;
        enterDir = DIR_RIGHT;
        showNext();
        c.animate().translationX(right ? dp(780) : -dp(780))
                .rotation(c.getRotation() + (right ? 10f : -10f))
                .alpha(0.55f).setDuration(240)
                .withEndAction(() -> releaseFly(c)).start();
    }

    private void undoLast() { undoLast(true); }

    private void undoLast(boolean animateEnter) {
        if (loadingLibrary || trashPreparing || !pendingTrash.isEmpty()) return;
        if (index == 0) {
            Toast.makeText(this, "已经是第一张了", Toast.LENGTH_SHORT).show();
            return;
        }
        index--;
        final Item it = queue.get(index);
        int dir = DIR_NONE;
        if (marked.contains(it)) dir = DIR_TOP;          // 原来是删除 → 从上切回
        else if (kept.remove(it)) {
            dir = DIR_BOTTOM;                          // 原来是保留 → 从下切回
            keptHidden.remove(it.key);
            prefs.edit().putStringSet("kept_hidden", new java.util.HashSet<>(keptHidden)).apply();
        }
        else if (later.contains(it)) dir = DIR_LEFT;     // 原来是稍后 → 从左切回

        setDecision(it, null);
        if (card == null || card.getParent() != cardHost) {
            enterDir = animateEnter ? DIR_LEFT : DIR_NONE;   // 右划撤回：新图从左侧进来
            showNext();
            return;
        }

        currentUriStr = it.uri.toString();
        card.animate().cancel();
        card.setVisibility(View.VISIBLE);
        card.setAlpha(1f);
        card.setTranslationX(0f);
        card.setTranslationY(0f);
        card.setRotation(0f);
        card.setScaleX(1f);
        card.setScaleY(1f);
        while (card.getChildCount() > 1) card.removeViewAt(card.getChildCount() - 1);
        addDeco(card, it);

        if (prevCard != null) {
            if (prevCard.getParent() == cardHost) cardHost.removeView(prevCard);
            prevCard = null;
            prevImage = null;
        }
        if (nextCard != null) {
            if (nextCard.getParent() == cardHost) cardHost.removeView(nextCard);
            nextCard = null;
            nextImage = null;
        }

        // 同一张卡上直接换图：缓存命中即刻替换，卡片不会消失
        Bitmap hit = cache.get(currentUriStr);
        if (hit != null) bind(hit, image);
        else loadBitmap(it.uri, image);

        createNextCard();
        installGesture();
        updateSessionUi();

        if (animateEnter && dir != DIR_NONE) {
            // 撤回后同样统一从右侧滑入，时长跟随灵敏度
            int w = cardHost.getWidth() > 0 ? cardHost.getWidth()
                    : getResources().getDisplayMetrics().widthPixels;
            card.setTranslationX(w * 0.62f);
            card.setTranslationY(0f);
            card.setScaleX(0.94f);
            card.setScaleY(0.94f);
            card.setAlpha(0.55f);
            card.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).alpha(1f)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f))
                    .setDuration(enterDuration()).start();
        }
    }

    private void updatePrevCard(float dx) {
        if (index <= 0) return;
        int w = cardHost.getWidth() > 0 ? cardHost.getWidth()
                : getResources().getDisplayMetrics().widthPixels;
        int h = cardHost.getHeight() > 0 ? cardHost.getHeight() : dp(480);
        if (prevCard == null) {
            prevCard = new CardView(this);
            cardHost.addView(prevCard, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            prevImage = new ImageView(this);
            prevImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
            prevImage.setBackgroundColor(Color.parseColor("#1A1A20"));
            prevCard.addView(prevImage, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            loadBitmap(queue.get(index - 1).uri, prevImage);
        }
        Item prevItem = queue.get(index - 1);
        int dir = DIR_NONE;
        if (marked.contains(prevItem)) dir = DIR_TOP;
        else if (kept.contains(prevItem)) dir = DIR_BOTTOM;
        else if (later.contains(prevItem)) dir = DIR_LEFT;
        float p = Math.min(1f, dx / (w * 0.7f));
        float ox = 0, oy = 0;
        if (dir == DIR_TOP) oy = -h * (1f - p);
        else if (dir == DIR_BOTTOM) oy = h * (1f - p);
        else if (dir == DIR_LEFT) ox = -w * (1f - p);
        prevCard.setTranslationX(ox);
        prevCard.setTranslationY(oy);
    }

    private void showDone() {
        cardHost.removeAllViews();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(12), 0, dp(12), 0);

        String title = pool.isEmpty() ? "没有可访问的照片"
                : queue.isEmpty() ? "当前范围没有待整理照片" : "这一轮看完了";
        TextView heading = label(title, 22, "#F3F5FA");
        heading.setGravity(Gravity.CENTER);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(heading);

        TextView summary = label("待清理 " + marked.size() + " 张  ·  本轮保留 " + kept.size()
                + " 张  ·  稍后 " + later.size() + " 张", 14, "#B9C3D4");
        summary.setGravity(Gravity.CENTER);
        summary.setPadding(0, dp(10), 0, dp(15));
        box.addView(summary);

        if (!marked.isEmpty()) box.addView(makeAction("检查待清理照片", "#FFACB4", this::openReview));
        if (!later.isEmpty()) box.addView(makeAction("再看稍后 " + later.size() + " 张", "#FFD68F", () -> {
            queue.clear();
            queue.addAll(later);
            index = 0;
            inLater = true;
            filterTitle.setText("稍后再看");
            showNext();
        }));
        if (accessMode == 1) box.addView(makeAction("选择更多照片", "#A3E6CE", this::askPermission));
        if (inLater) box.addView(makeAction("返回筛选范围", "#BFD2FF", this::applyFilter));
        else box.addView(makeAction("换个筛选范围", "#BFD2FF", this::openFilter));
        cardHost.addView(box, new FrameLayout.LayoutParams(-1, -1));
    }

    private void openReview() {
        if (loadingLibrary || trashPreparing || !pendingTrash.isEmpty() || photoAccess() == 0) return;
        new ReviewDialog(this, this::loadReviewPreview, this::formatMeta).show(marked, item -> {
            setDecision(item, null);
            updateSessionUi();
            if (index >= queue.size()) showDone();
        }, this::requestTrash);
    }

    private void loadReviewPreview(Item item, ImageView view, int maxSide) {
        String key = "review:" + maxSide + ":" + item.key;
        Bitmap hit = cache.get(key);
        if (hit != null) {
            view.setImageBitmap(hit);
            return;
        }
        previewExecutor.execute(() -> {
            Bitmap bmp = decode(item.uri, maxSide);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (bmp != null) {
                    cache.put(key, bmp);
                    view.setImageBitmap(bmp);
                } else view.setContentDescription("无法预览 " + item.name);
            });
        });
    }

    private void requestTrash(List<Item> selected) {
        if (Build.VERSION.SDK_INT < 30 || selected.isEmpty() || trashPreparing || !pendingTrash.isEmpty()) return;
        trashPreparing = true;
        MediaRepository repository = new MediaRepository(getContentResolver());
        pool_exec.execute(() -> {
            try {
                // Revalidate the exact identities shown in review. Don't replace stale entries with new photos.
                java.util.Set<String> live = new java.util.HashSet<>();
                for (Item item : repository.query()) live.add(item.key);
                List<Uri> uris = new ArrayList<>();
                List<String> keys = new ArrayList<>();
                for (Item item : selected) {
                    if (live.contains(item.key)) {
                        uris.add(item.uri);
                        keys.add(item.key);
                    }
                }
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    trashPreparing = false;
                    if (keys.size() != selected.size()) {
                        Toast.makeText(this, "相册已变化，请刷新后重新核对", Toast.LENGTH_LONG).show();
                        loadImages();
                        return;
                    }
                    try {
                        IntentSender sender = MediaStore.createTrashRequest(getContentResolver(), uris, true).getIntentSender();
                        pendingTrash = keys;
                        startIntentSenderForResult(sender, REQ_DEL, null, 0, 0, 0);
                    } catch (RuntimeException | IntentSender.SendIntentException e) {
                        pendingTrash.clear();
                        android.util.Log.w("SwipeClean", "Could not request system trash", e);
                        Toast.makeText(this, "无法发起系统回收站请求，照片未改动", Toast.LENGTH_LONG).show();
                    }
                });
            } catch (RuntimeException e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    trashPreparing = false;
                    Toast.makeText(this, "无法核对相册，未提交清理", Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_DEL) return;
        List<String> submitted = pendingTrash;
        pendingTrash = new ArrayList<>();
        if (res != RESULT_OK) {
            Toast.makeText(this, "已取消，待清理标记仍保留", Toast.LENGTH_SHORT).show();
            return;
        }
        for (String key : submitted) reviewState.clear(key);
        saveReview();
        cache.evictAll();
        Toast.makeText(this, "系统已确认移入回收站", Toast.LENGTH_SHORT).show();
        loadImages();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    static class CardView extends FrameLayout {
        CardView(Activity a) {
            super(a);
            GradientDrawable g = new GradientDrawable();
            g.setColor(Color.parseColor("#191A22"));
            g.setCornerRadius(30 * a.getResources().getDisplayMetrics().density);
            g.setStroke((int) (1 * a.getResources().getDisplayMetrics().density),
                    Color.parseColor("#26FFFFFF"));
            setBackground(g);
            setElevation(26 * a.getResources().getDisplayMetrics().density);
            setCameraDistance(16000 * a.getResources().getDisplayMetrics().density);
            setClipToOutline(true);
        }
    }
}
