package com.stepx.swipeclean;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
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
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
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

    /** 相册里的一张图 */
    private static class Item {
        Uri uri;
        long added;
        boolean shot;
        boolean hasTaken;  // 是否有拍摄时间
        int year, month;   // month 1-12
        int day;           // 1-31
    }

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
    private TextView hint, counter, filterTitle;
    private LinearLayout loading;
    private LinearLayout trashHint, keepHint, laterHint, backHint;
    private LinearLayout topBar;
    private FrameLayout flyLayer;
    private SharedPreferences prefs;
    private int sens = 60;
    private java.util.Set<String> keptHidden = new java.util.HashSet<>();   // 保留过、以后不再出现的图
    private boolean keepHide = true;     // 开关：保留后是否不再出现              // 灵敏度 10~100，越大越省力
    private static final int D_LATER = 2;
    private static final int DIR_NONE = 0, DIR_RIGHT = 1, DIR_BOTTOM = 2, DIR_TOP = 3, DIR_LEFT = 4;

    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(6) {
        @Override protected int sizeOf(String k, Bitmap b) { return 1; }
    };
    private final ExecutorService pool_exec = Executors.newSingleThreadExecutor();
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
        buildUi();
        askPermission();
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        root.setClipChildren(false);
        root.setClipToPadding(false);

        cardHost = new FrameLayout(this);
        cardHost.setClipChildren(false);
        cardHost.setClipToPadding(false);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        hp.setMargins(dp(12), dp(96), dp(12), dp(96));
        root.addView(cardHost, hp);

        hint = new TextView(this);
        hint.setText("↑删除   ↓保留   ←稍后   →撤回");
        hint.setTextColor(Color.parseColor("#F2F3F7"));
        hint.setTextSize(13);
        hint.setGravity(Gravity.CENTER);
        GradientDrawable hbg = new GradientDrawable();
        hbg.setCornerRadius(dp(18));
        hbg.setColor(Color.parseColor("#E62B2E3C"));
        hbg.setStroke(dp(1), Color.parseColor("#3DFFFFFF"));
        hint.setBackground(hbg);
        hint.setPadding(dp(18), dp(8), dp(18), dp(8));
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hlp.setMargins(0, 0, 0, dp(34));
        root.addView(hint, hlp);

        // ---- 顶部栏 ----
        LinearLayout top = new LinearLayout(this);
        topBar = top;
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(14), dp(9), dp(10), dp(9));
        GradientDrawable topBg = new GradientDrawable();
        topBg.setCornerRadius(dp(20));
        topBg.setColor(Color.parseColor("#E62B2E3C"));
        topBg.setStroke(dp(1), Color.parseColor("#3DFFFFFF"));
        top.setBackground(topBg);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        tlp.setMargins(dp(10), dp(10), dp(10), 0);
        root.addView(top, tlp);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        top.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        counter = new TextView(this);
        counter.setTextColor(Color.WHITE);
        counter.setTextSize(14);
        counter.setMaxLines(1);
        counter.setSingleLine(true);
        counter.setEllipsize(android.text.TextUtils.TruncateAt.END);
        left.addView(counter);

        filterTitle = new TextView(this);
        filterTitle.setTextColor(Color.parseColor("#9A9AA8"));
        filterTitle.setTextSize(11);
        filterTitle.setMaxLines(1);
        filterTitle.setSingleLine(true);
        filterTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        filterTitle.setText("范围：全部图片");
        left.addView(filterTitle);

        prefs = getSharedPreferences("swipeclean", MODE_PRIVATE);
        sens = prefs.getInt("sens", 60);
        keptHidden = new java.util.HashSet<>(prefs.getStringSet("kept_hidden", new java.util.HashSet<>()));
        keepHide = prefs.getBoolean("keep_hide", true);

        top.addView(makeAction("筛选", "#FFD166", () -> openFilter()));
        top.addView(makeAction("设置", "#C9B6FF", () -> openSettings()));
        top.addView(makeAction("撤销", "#7FD1FF", () -> undoLast()));
        top.addView(makeAction("清理", "#FF6B6B", () -> confirmDeleteAll()));

        // ---- 拖拽时出现的图标 ----
        trashHint = makeHint(R.drawable.ic_trash, "删除", "#FF5A5F",
                Gravity.TOP | Gravity.CENTER_HORIZONTAL, dp(104));
        root.addView(trashHint);

        keepHint = makeHint(R.drawable.ic_keep, "保留", "#35C759",
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, dp(118));
        root.addView(keepHint);

        laterHint = makeHint(R.drawable.ic_later, "稍后", "#FFC53D",
                Gravity.LEFT | Gravity.CENTER_VERTICAL, dp(26));
        root.addView(laterHint);

        backHint = makeHint(R.drawable.ic_back, "撤回", "#7FD1FF",
                Gravity.RIGHT | Gravity.CENTER_VERTICAL, dp(26));
        root.addView(backHint);

        loading = new LinearLayout(this);
        loading.setOrientation(LinearLayout.VERTICAL);
        loading.setGravity(Gravity.CENTER);
        TextView lt = new TextView(this);
        lt.setText("正在读取相册…");
        lt.setTextColor(Color.parseColor("#9A9AA8"));
        lt.setTextSize(15);
        loading.addView(lt);
        root.addView(loading);

        flyLayer = new FrameLayout(this);
        flyLayer.setClipChildren(false);
        flyLayer.setClipToPadding(false);
        root.addView(flyLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);

        // 状态栏 / 手势导航条透明，内容延伸到系统栏下方
        android.view.Window win = getWindow();
        win.setStatusBarColor(Color.TRANSPARENT);
        win.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) {
            win.setNavigationBarDividerColor(Color.TRANSPARENT);
            win.setNavigationBarContrastEnforced(false);
            win.setStatusBarContrastEnforced(false);
        }
        win.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int t = insets.getSystemWindowInsetTop();
            int b = insets.getSystemWindowInsetBottom();
            if (topBar != null && topBar.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams lp1 = (FrameLayout.LayoutParams) topBar.getLayoutParams();
                lp1.topMargin = t + dp(10);
                topBar.setLayoutParams(lp1);
            }
            if (hint != null && hint.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams lp2 = (FrameLayout.LayoutParams) hint.getLayoutParams();
                lp2.bottomMargin = b + dp(26);
                hint.setLayoutParams(lp2);
            }
            return insets;
        });
        root.requestApplyInsets();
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

        box.addView(settingLabel("保留记录"));
        final TextView kt = settingLine("");
        kt.setTextColor(Color.parseColor("#FFD166"));
        kt.setText(keepHide ? "保留后不再出现：已开启（点这里关闭）" : "保留后不再出现：已关闭（点这里开启）");
        kt.setOnClickListener(v -> {
            keepHide = !keepHide;
            prefs.edit().putBoolean("keep_hide", keepHide).apply();
            kt.setText(keepHide ? "保留后不再出现：已开启（点这里关闭）" : "保留后不再出现：已关闭（点这里开启）");
            applyFilter();
        });
        box.addView(kt);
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
        repo.setTextColor(Color.parseColor("#7FD1FF"));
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
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.parseColor(color));
        t.setTextSize(13);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(13), dp(8), dp(13), dp(8));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(16));
        g.setColor(Color.parseColor("#33FFFFFF"));
        g.setStroke(dp(1), Color.parseColor("#45FFFFFF"));
        t.setBackground(g);
        t.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(6), 0, 0, 0);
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

    private void askPermission() {
        String p = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_IMAGES
                : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) {
            loadImages();
        } else {
            requestPermissions(new String[]{p}, REQ_PERM);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == REQ_PERM) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) loadImages();
            else {
                loading.removeAllViews();
                TextView t = new TextView(this);
                t.setText("没有相册权限，无法开始哦");
                t.setTextColor(Color.WHITE);
                t.setTextSize(16);
                loading.addView(t);
            }
        }
    }

    private void loadImages() {
        pool_exec.execute(() -> {
            List<Item> list = new ArrayList<>();
            String[] proj = {
                    MediaStore.Images.Media._ID,
                    MediaStore.Images.Media.DATE_ADDED,
                    MediaStore.Images.Media.RELATIVE_PATH,
                    MediaStore.Images.Media.DATE_TAKEN
            };
            try (Cursor c = getContentResolver().query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj,
                    null, null, MediaStore.Images.Media.DATE_ADDED + " DESC")) {
                if (c != null) {
                    while (c.moveToNext()) {
                        Item it = new Item();
                        long id = c.getLong(0);
                        long addedSec = c.getLong(1);
                        String path = c.getString(2);
                        long takenMs = 0;
                        String takenStr = c.isNull(3) ? null : c.getString(3);
                        if (takenStr != null) {
                            try { takenMs = Long.parseLong(takenStr); } catch (Exception ignored) { }
                        }
                        // 优先使用拍摄/创建时间，缺失时回退到入库时间
                        it.added = takenMs > 0 ? takenMs / 1000L : addedSec;
                        it.hasTaken = takenMs > 0;
                        it.uri = ContentUris.withAppendedId(
                                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
                        if (path == null) path = "";
                        String low = path.toLowerCase();
                        it.shot = low.contains("screenshot") || low.contains("截屏")
                                || low.contains("screencap") || low.contains("截图");
                        java.util.Calendar cal = java.util.Calendar.getInstance();
                        cal.setTimeInMillis(it.added * 1000L);
                        it.year = cal.get(java.util.Calendar.YEAR);
                        it.month = cal.get(java.util.Calendar.MONTH) + 1;
                        it.day = cal.get(java.util.Calendar.DAY_OF_MONTH);
                        list.add(it);
                    }
                }
            } catch (Exception ignored) { }
            // 按"拍摄时间"统一倒序排列，保证滑动顺序与显示的日期一致
            Collections.sort(list, new Comparator<Item>() {
                @Override public int compare(Item a, Item b) {
                    if (a.added != b.added) return a.added > b.added ? -1 : 1;
                    return a.uri.toString().compareTo(b.uri.toString());
                }
            });
            runOnUiThread(() -> {
                pool.clear();
                pool.addAll(list);
                loading.setVisibility(View.GONE);
                if (pool.isEmpty()) {
                    TextView t = new TextView(this);
                    t.setText("相册里没有找到图片");
                    t.setTextColor(Color.WHITE);
                    t.setTextSize(16);
                    t.setGravity(Gravity.CENTER);
                    cardHost.addView(t);
                    counter.setText("");
                    return;
                }
                applyFilter();
            });
        });
    }

    private void applyFilter() {
        queue.clear();
        long from = 0, to = 0;
        if (filterScope == S_DAY) {
            from = dayStartSec(filterYear, filterMonth, filterDay);
            to = from + 86400L;
        } else if (filterScope == S_WEEK) {
            from = weekStartSec(filterYear, filterMonth, filterDay);
            to = from + 7 * 86400L;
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
            if (keepHide && keptHidden.contains(it.uri.toString())) continue;   // 保留过的不再出现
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
        filterTitle.setText("范围：" + filterLabel + "  " + queue.size() + " 张");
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
        int y, m;
        if (filterScope != S_ALL) { y = filterYear; m = filterMonth; }
        else if (!pool.isEmpty()) { y = pool.get(0).year; m = pool.get(0).month; }
        else { y = 2026; m = 1; }

        final int[] scopeSel = { filterScope == S_ALL ? S_DAY : filterScope };
        final boolean[] shotSel = { filterShot };
        final int[] state = { y, m };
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

        final AlertDialog dialog = new AlertDialog.Builder(this).setView(box).create();

        TextView allBtn = makeFootBtn("全部图片");
        allBtn.setOnClickListener(v -> {
            filterScope = S_ALL;
            filterShot = false;
            dialog.dismiss();
            applyFilter();
        });
        foot.addView(allBtn);

        final TextView multiBtn = makeFootBtn("开始清理");
        multiBtn.setOnClickListener(v -> {
            if (selDays.isEmpty()) {
                Toast.makeText(MainActivity.this, "先点几天呀", Toast.LENGTH_SHORT).show();
                return;
            }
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
                if (scopeSel[0] == S_DAY) mode = "点日期 = 清那一天";
                else if (scopeSel[0] == S_WEEK) mode = "点日期 = 清那一整周";
                else if (scopeSel[0] == S_MONTH) mode = "点日期 = 清那一整月";
                else mode = "点多天可自由组合，底部开始清理（已选 " + selDays.size() + " 天）";
                summary.setText("本月共 " + totalAll + " 张（截图 " + shotN + "），点击可选 " + totalPick + " 张\n" + mode);
                multiBtn.setVisibility(scopeSel[0] == S_DAYS ? View.VISIBLE : View.GONE);
                multiBtn.setText("开始清理 " + selDays.size() + " 天");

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
                            boolean picked = selDays.contains(year * 10000 + month * 100 + dayNo);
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
                            cell.setOnClickListener(v -> {
                                if (scopeSel[0] == S_DAYS) {
                                    int key = year * 10000 + month * 100 + dayNo;
                                    if (!selDays.remove(key)) selDays.add(key);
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
        if (nextCard != null && nextImage != null && currentUriStr.equals(nextImage.getTag())) {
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
            image.setScaleType(ImageView.ScaleType.MATRIX);
            image.setBackgroundColor(Color.parseColor("#1A1A20"));
            card.addView(image, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            addDeco(card, it);
            // 硬件图层：拖动旋转时不重复光栅化，跟手更顺
            card.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            loadBitmap(it.uri, image, infoView);
        }

        createNextCard();

        card.capturedDown = 0;
        installGesture();

        counter.setText((index + 1) + "/" + queue.size() + " 删" + marked.size()
                + " 留" + kept.size() + " 稍后" + later.size());

        if (index + 1 < queue.size()) prefetch(queue.get(index + 1).uri);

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
        nextImage.setScaleType(ImageView.ScaleType.MATRIX);
        nextImage.setBackgroundColor(Color.parseColor("#1A1A20"));
        nextCard.addView(nextImage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        nextCard.setTranslationX(cardHost.getWidth() > 0 ? cardHost.getWidth()
                : getResources().getDisplayMetrics().widthPixels);
        loadBitmap(queue.get(index + 1).uri, nextImage, new TextView(this));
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
        infoView.setText(fmtSize(it.uri));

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

    private void prefetch(Uri u) {
        String key = u.toString();
        if (cache.get(key) != null) return;
        pool_exec.execute(() -> {
            Bitmap bm = decode(u, 1600);
            if (bm != null) runOnUiThread(() -> cache.put(key, bm));
        });
    }

    private void loadBitmap(Uri u, ImageView iv, TextView info) {
        final String key = u.toString();
        iv.setTag(key);
        Bitmap hit = cache.get(key);
        if (hit != null) { bind(hit, iv, info, u); return; }
        pool_exec.execute(() -> {
            Bitmap bm = decode(u, 2400);
            runOnUiThread(() -> {
                if (key.equals(iv.getTag())) {
                    cache.put(key, bm);
                    bind(bm, iv, info, u);
                }
            });
        });
    }

    private Bitmap decode(Uri u, int maxSide) {
        try {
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

    private void bind(Bitmap bm, ImageView iv, TextView info, Uri u) {
        boolean isCurrent = iv == image;
        if (isCurrent) {
            clearStale();
            if (card != null && !pendingEnter) card.setAlpha(1f);
            playEnter();
        }
        if (bm == null) {
            iv.setImageDrawable(null);
            if (info != null) info.setText("无法读取该图片");
            return;
        }
        float vw = iv.getWidth(), vh = iv.getHeight();
        if (vw <= 0 || vh <= 0) {
            vw = cardHost.getWidth() > 0 ? cardHost.getWidth()
                    : getResources().getDisplayMetrics().widthPixels - dp(28);
            vh = cardHost.getHeight() > 0 ? cardHost.getHeight() : dp(480);
        }
        if (vw > 0 && vh > 0) applyMatrix(iv, bm, vw, vh);
        iv.setImageBitmap(bm);
        if (info != null) info.setText(fmtSize(u));
    }

    private void clearStale() {
        for (View v : staleViews) {
            if (v != null && v != flyingOld && v.getParent() == cardHost) cardHost.removeView(v);
        }
        staleViews.clear();
    }

    private void applyMatrix(ImageView iv, Bitmap bm, float vw, float vh) {
        if (bm == null || vw <= 0 || vh <= 0) return;
        float scale = Math.min(vw / bm.getWidth(), vh / bm.getHeight());
        Matrix m = new Matrix();
        m.postScale(scale, scale);
        m.postTranslate((vw - bm.getWidth() * scale) / 2f, (vh - bm.getHeight() * scale) / 2f);
        iv.setImageMatrix(m);
    }

    private String fmtSize(Uri u) {
        try (Cursor c = getContentResolver().query(u,
                new String[]{MediaStore.Images.Media.SIZE, MediaStore.Images.Media.DATE_ADDED,
                        MediaStore.Images.Media.DATE_TAKEN},
                null, null, null)) {
            if (c != null && c.moveToFirst()) {
                long size = c.getLong(0);
                long sec = c.getLong(1);
                long takenMs = 0;
                String takenStr = c.isNull(2) ? null : c.getString(2);
                if (takenStr != null) {
                    try { takenMs = Long.parseLong(takenStr); } catch (Exception ignored) { }
                }
                if (takenMs > 0) sec = takenMs / 1000L;
                return Formatter.formatShortFileSize(this, size) + "  ·  "
                        + new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(sec * 1000L));
            }
        } catch (Exception ignored) { }
        return "";
    }

    private void installGesture() {
        card.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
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
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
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
    private int flyDuration(float dist, float v) {
        float speed = Math.max(1100f, Math.abs(v));
        int d = (int) (dist / speed * 1000f);
        return Math.max(150, Math.min(300, d));
    }

    private void commit(boolean delete) {
        if (index < 0 || index >= queue.size()) return;
        final View c = card;
        final Item it = queue.get(index);
        showHint(delete ? trashHint : keepHint, 1f, delete ? -1 : 1);
        enterDir = DIR_RIGHT;
        // 旧卡搬到飞行层继续滑出，状态立刻推进，新卡同时就位
        liftToFlyLayer(c);
        if (delete) {
            marked.add(it);
        } else {
            kept.add(it);
            hideKept(it.uri.toString());
        }
        index++;
        showNext();
        c.animate().translationY(delete ? -dp(780) : dp(780))
                .rotation(c.getRotation() + (delete ? -10f : 10f))
                .alpha(0.55f).setDuration(240)
                .withEndAction(() -> releaseFly(c)).start();
    }

    private void commitLater(boolean right) {
        if (index < 0 || index >= queue.size()) return;
        final View c = card;
        final Item it = queue.get(index);
        showHint(laterHint, 1f, 0);
        liftToFlyLayer(c);
        later.add(it);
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
        if (index == 0) {
            Toast.makeText(this, "已经是第一张了", Toast.LENGTH_SHORT).show();
            return;
        }
        index--;
        final Item it = queue.get(index);
        int dir = DIR_NONE;
        if (marked.remove(it)) dir = DIR_TOP;          // 原来是删除 → 从上切回
        else if (kept.remove(it)) {
            dir = DIR_BOTTOM;                          // 原来是保留 → 从下切回
            keptHidden.remove(it.uri.toString());
            prefs.edit().putStringSet("kept_hidden", new java.util.HashSet<>(keptHidden)).apply();
        }
        else if (later.remove(it)) dir = DIR_LEFT;     // 原来是稍后 → 从左切回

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
        if (hit != null) bind(hit, image, infoView, it.uri);
        else loadBitmap(it.uri, image, infoView);

        createNextCard();
        card.capturedDown = 0;
        installGesture();
        counter.setText((index + 1) + "/" + queue.size() + " 删" + marked.size()
                + " 留" + kept.size() + " 稍后" + later.size());
        prefetch(it.uri);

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
            prevImage.setScaleType(ImageView.ScaleType.MATRIX);
            prevImage.setBackgroundColor(Color.parseColor("#1A1A20"));
            prevCard.addView(prevImage, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            loadBitmap(queue.get(index - 1).uri, prevImage, new TextView(this));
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

        TextView t = new TextView(this);
        t.setText("这个范围看完了");
        t.setTextColor(Color.WHITE);
        t.setTextSize(22);
        t.setGravity(Gravity.CENTER);
        box.addView(t);

        TextView s = new TextView(this);
        s.setText(filterLabel + "\n删除 " + marked.size() + " · 保留 " + kept.size()
                + " · 稍后 " + later.size());
        s.setTextColor(Color.parseColor("#9A9AA8"));
        s.setTextSize(14);
        s.setGravity(Gravity.CENTER);
        s.setPadding(dp(20), dp(12), dp(20), dp(24));
        box.addView(s);

        if (!marked.isEmpty()) {
            TextView del = new TextView(this);
            del.setText("删除这 " + marked.size() + " 张");
            del.setTextColor(Color.WHITE);
            del.setTextSize(16);
            GradientDrawable g = new GradientDrawable();
            g.setColor(Color.parseColor("#FF5A5F"));
            g.setCornerRadius(dp(14));
            del.setBackground(g);
            del.setPadding(dp(30), dp(12), dp(30), dp(12));
            del.setOnClickListener(v -> confirmDeleteAll());
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dl.setMargins(0, 0, 0, dp(14));
            box.addView(del, dl);
        }

        if (!later.isEmpty()) {
            TextView laterBtn = new TextView(this);
            laterBtn.setText("再看稍后 " + later.size() + " 张");
            laterBtn.setTextColor(Color.parseColor("#20232A"));
            laterBtn.setTextSize(15);
            GradientDrawable g2 = new GradientDrawable();
            g2.setColor(Color.parseColor("#FFC53D"));
            g2.setCornerRadius(dp(14));
            laterBtn.setBackground(g2);
            laterBtn.setPadding(dp(28), dp(11), dp(28), dp(11));
            laterBtn.setOnClickListener(v -> {
                queue.clear();
                queue.addAll(later);
                later.clear();
                index = 0;
                showNext();
            });
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ll.setMargins(0, 0, 0, dp(10));
            box.addView(laterBtn, ll);
        }

        TextView again = new TextView(this);
        again.setText("换个范围再看");
        again.setTextColor(Color.parseColor("#7FD1FF"));
        again.setTextSize(15);
        again.setPadding(dp(20), dp(10), dp(20), dp(10));
        again.setOnClickListener(v -> openFilter());
        box.addView(again);

        cardHost.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        counter.setText("已标记删除 " + marked.size() + " 张");
    }

    private void confirmDeleteAll() {
        if (marked.isEmpty()) {
            Toast.makeText(this, "还没有标记任何图片", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("删除图片")
                .setMessage("将删除 " + marked.size() + " 张图片，删除后可在系统最近删除里找回。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> doDelete())
                .show();
    }

    private void doDelete() {
        List<Uri> list = new ArrayList<>();
        for (Item it : marked) list.add(it.uri);
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                IntentSender si = MediaStore.createDeleteRequest(getContentResolver(), list).getIntentSender();
                startIntentSenderForResult(si, REQ_DEL, null, 0, 0, 0);
            } catch (Exception e) {
                Toast.makeText(this, "发起删除失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        } else {
            ContentResolver cr = getContentResolver();
            int ok = 0;
            for (Uri u : list) {
                try {
                    cr.delete(u, null, null);
                    ok++;
                } catch (Exception ignored) { }
            }
            Toast.makeText(this, "已删除 " + ok + " 张", Toast.LENGTH_SHORT).show();
            marked.clear();
            kept.clear();
            pool.removeIf(i -> list.contains(i.uri));
            applyFilter();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_DEL) {
            if (res == RESULT_OK) {
                int n = marked.size();
                List<Uri> gone = new ArrayList<>();
                for (Item it : marked) gone.add(it.uri);
                marked.clear();
                kept.clear();
                later.removeIf(i -> gone.contains(i.uri));
                pool.removeIf(i -> gone.contains(i.uri));
                Toast.makeText(this, "已删除 " + n + " 张", Toast.LENGTH_SHORT).show();
                applyFilter();
            } else {
                Toast.makeText(this, "已取消删除", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    static class CardView extends FrameLayout {
        long capturedDown;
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
