package com.stepx.swipeclean;

import android.Manifest;
import com.stepx.swipeclean.MediaRepository.Item;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.Typeface;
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
import android.view.ViewTreeObserver;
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
    private CardView undoPreview;
    private ImageView undoImage;
    private float undoPull;
    private Bitmap recentUndoBitmap;
    private String recentUndoKey;
    private final java.util.Set<String> priorKept = new java.util.HashSet<>();
    private FocusedLater focusedLater;
    private final class FocusedLater {
        final List<String> keys = DeckCheckpoint.keys(queue, item -> item.key);
        final int progress = index;
        final String label = scopeText;
        final java.util.Map<String, ReviewState.Decision> decisions = new java.util.HashMap<>(priorDecisions);
        final java.util.Map<String, DeckMotion.Direction> origins = new java.util.HashMap<>(pileOrigins);
        final java.util.Set<String> retained = new java.util.HashSet<>(priorKept);
        final java.util.Set<String> touched = new java.util.HashSet<>();
    }
    private TextView counter;
    private View locationControl;
    private View fitControl;
    private View statsReview, statsKeep, statsLater;
    private String scopeText = "全部图片";
    private boolean insetDeck;
    private int hintStyle;
    private ChromeLayout chromeLayout, editOriginal;
    private LayoutTray layoutTray;
    private ToolDrag toolDrag;
    private final android.graphics.Rect toolBounds = new android.graphics.Rect();
    private int toolPointer = -1;
    private float toolX, toolY;
    private static final String CLEAN_COLOR = "#FFADBE", KEEP_COLOR = "#9AF2C7", LATER_COLOR = "#FFD75F";
    private Float livePinch;
    private boolean overviewTransition;
    private static final long OVERVIEW_MS = 370L;
    private LinearLayout topTools, bottomTools, bottomChrome;
    private int safeTop, safeBottom, safeLeft, safeRight;
    private PhotoGlass headerFrost, footerFrost;
    private int frostGeneration;
    private boolean frostAtRest;
    private int trashedCount;
    private final java.util.Map<String, ReviewState.Decision> priorDecisions = new java.util.HashMap<>();
    private View edgeCue;
    private DeckMotion.Direction cueSide, entryTint;
    private SwipeFeedback feedback;
    private boolean hapticsEnabled, soundsEnabled;
    private static final long ENTRY_MS = 325L;
    private ReviewState reviewState;
    private boolean loadingLibrary, inLater;
    private int loadGeneration;
    private int accessMode = -1;
    private List<String> pendingTrash = new ArrayList<>();
    private boolean trashPreparing;
    private LinearLayout loading;
    private LinearLayout trashHint, keepHint, laterHint, backHint;
    private FrameLayout flyLayer;
    private SharedPreferences prefs;
    private int sens = 60;
    private java.util.Set<String> keptHidden = new java.util.HashSet<>();   // 保留过、以后不再出现的图
    private boolean keepHide = true;     // 开关：保留后是否不再出现              // 灵敏度 10~100，越大越省力

    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>((int) Math.max(4_194_304L, Math.min(32_000_000L, Runtime.getRuntime().maxMemory() / 8))) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getAllocationByteCount(); }
    };
    private final ExecutorService pool_exec = Executors.newSingleThreadExecutor();
    private final ExecutorService previewExecutor = Executors.newFixedThreadPool(2);
    private DeckMotion.Direction entrySide = DeckMotion.Direction.NONE;
    private final java.util.Map<String, DeckMotion.Direction> pileOrigins = new java.util.HashMap<>();
    private boolean awaitingEntry;
    private BoardHost boardHost;
    private FrameLayout scene;
    private BoardView overview;
    private FrameLayout overviewLayer;
    private int overviewGeneration;
    private Tutorial tutorial;
    private boolean guidePending;
    private DeckMotion motion;
    private boolean dragging;
    private float downY, downX, dragStartX, dragStartY;
    private int pointerId = -1;
    private View outgoing;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("swipeclean", MODE_PRIVATE);
        sens = prefs.getInt("sens", 60);
        feedback = new SwipeFeedback(this);
        hapticsEnabled = prefs.getBoolean("swipe_haptics", true);
        soundsEnabled = prefs.getBoolean("swipe_sounds", true);
        insetDeck = prefs.getBoolean("inset_deck_v2", prefs.getBoolean("uncropped_photo", false));
        hintStyle = Math.max(0, Math.min(2, prefs.getInt("swipe_hint_style", 0)));
        chromeLayout = new ChromeLayout(prefs.getString("tools_layout", null));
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
        guidePending = b == null && !prefs.getBoolean("tutorial_live_done", false);

    }

    @Override
    protected void onResume() {
        super.onResume();
        int mode = photoAccess();
        if (mode != accessMode) {
            accessMode = mode;
            if (mode != 0) loadImages();
            else {
                if (tutorial != null) tutorial.finish();
                closeOverview();
                focusedLater = null;
                loadGeneration++;
                loadingLibrary = false;
                cache.evictAll();
                pool.clear();
                queue.clear();
                marked.clear();
                later.clear();
                kept.clear();
                resetDeck();
                setScope("未授权相册");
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
        if (feedback != null) feedback.close();
        pool_exec.shutdownNow();
        previewExecutor.shutdownNow();
        cache.evictAll();
        super.onDestroy();
    }

    private void buildUi() {
        boardHost = new BoardHost(this, this::canOpenOverview, this::openOverview, this::showPinchScale);
        scene = new FrameLayout(this);
        FrameLayout root = scene;
        boardHost.routeTouches(this::routeToolTouch);
        boardHost.addView(scene, new FrameLayout.LayoutParams(-1, -1));
        root.setBackgroundColor(Color.TRANSPARENT);
        root.setClipChildren(false);
        root.setClipToPadding(false);

        edgeCue = new View(this);
        edgeCue.setAlpha(0f);
        edgeCue.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.addView(edgeCue, new FrameLayout.LayoutParams(-1, -1));
        // The photo plane is truly edge-to-edge. Insets move the controls, not the image.
        cardHost = new FrameLayout(this);
        cardHost.setClipChildren(false);
        cardHost.setClipToPadding(false);
        root.addView(cardHost, new FrameLayout.LayoutParams(-1, -1));
        flyLayer = new FrameLayout(this);
        flyLayer.setClipChildren(false);
        flyLayer.setClipToPadding(false);
        flyLayer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        root.addView(flyLayer, new FrameLayout.LayoutParams(-1, -1));

        trashHint = makeHint(R.drawable.ic_trash, "清理", CLEAN_COLOR,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL, dp(105));
        root.addView(trashHint);
        keepHint = makeHint(R.drawable.ic_keep, "保留", KEEP_COLOR,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, dp(124));
        root.addView(keepHint);
        laterHint = makeHint(R.drawable.ic_later, "稍后", LATER_COLOR,
                Gravity.LEFT | Gravity.CENTER_VERTICAL, dp(21));
        root.addView(laterHint);
        backHint = makeHint(R.drawable.ic_back, "撤回", "#DFE7FF",
                Gravity.RIGHT | Gravity.CENTER_VERTICAL, dp(21));
        root.addView(backHint);

        loading = new LinearLayout(this);
        loading.setOrientation(LinearLayout.VERTICAL);
        loading.setGravity(Gravity.CENTER);
        loading.setPadding(dp(22), dp(14), dp(22), dp(14));
        loading.setBackground(glass(24, true));
        FrameLayout.LayoutParams statePanel = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        statePanel.setMargins(dp(26), 0, dp(26), 0);
        root.addView(loading, statePanel);

        topTools = new LinearLayout(this);
        topTools.setOrientation(LinearLayout.VERTICAL);
        headerFrost = glassChrome(topTools);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        root.addView(topTools, tlp);

        bottomChrome = new LinearLayout(this);
        bottomChrome.setOrientation(LinearLayout.VERTICAL);
        bottomTools = new LinearLayout(this);
        bottomTools.setOrientation(LinearLayout.VERTICAL);
        footerFrost = glassChrome(bottomTools);
        LinearLayout.LayoutParams low = new LinearLayout.LayoutParams(-1, -2);
        low.bottomMargin = dp(6);
        bottomChrome.addView(bottomTools, low);

        FrameLayout.LayoutParams footer = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        root.addView(bottomChrome, footer);
        renderToolbars();

        setContentView(boardHost);
        android.view.Window win = getWindow();
        win.setStatusBarColor(Color.TRANSPARENT);
        win.setNavigationBarColor(Color.TRANSPARENT);
        win.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        if (Build.VERSION.SDK_INT >= 29) {
            win.setStatusBarContrastEnforced(false);
            win.setNavigationBarContrastEnforced(false);
        }
        win.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            safeTop = insets.getSystemWindowInsetTop();
            safeBottom = insets.getSystemWindowInsetBottom();
            safeLeft = insets.getSystemWindowInsetLeft();
            safeRight = insets.getSystemWindowInsetRight();
            tlp.setMargins(safeLeft + dp(14), safeTop + dp(7), safeRight + dp(14), 0);
            topTools.setLayoutParams(tlp);
            footer.setMargins(safeLeft + dp(16), 0, safeRight + dp(16), safeBottom + dp(8));
            bottomChrome.setLayoutParams(footer);
            updateDeckBounds();
            return insets;
        });
        View.OnLayoutChangeListener deckBounds = (v, l, t, r, b, ol, ot, or, ob) -> updateDeckBounds();
        topTools.addOnLayoutChangeListener(deckBounds);
        bottomChrome.addOnLayoutChangeListener(deckBounds);
        root.addOnLayoutChangeListener(deckBounds);
        root.requestApplyInsets();
    }

    private LinearLayout toolRow() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(3), 0, dp(3), 0);
        return row;
    }

    private void renderToolbars() {
        counter = null;
        locationControl = null;
        fitControl = null;
        statsReview = statsKeep = statsLater = null;
        renderTools(topTools, ChromeLayout.TOP);
        renderTools(bottomTools, ChromeLayout.BOTTOM);
        updateFitControl();
        updateSessionUi();
        scene.post(this::updateDeckBounds);
    }

    private void renderTools(LinearLayout shelf, int zone) {
        shelf.removeAllViews();
        List<String> order = chromeLayout.row(zone);
        shelf.setVisibility(order.isEmpty() && editOriginal == null ? View.GONE : View.VISIBLE);
        shelf.setMinimumHeight(editOriginal != null ? dp(54) : 0);
        int rows = (order.size() + 4) / 5;
        for (int group = 0; group < rows; group++) {
            int from = group * order.size() / rows;
            int to = (group + 1) * order.size() / rows;
            LinearLayout row = toolRow();
            for (int i = from; i < to; i++) {
                String key = order.get(i);
                View button;
                switch (key) {
                    case ChromeLayout.UNDO: button = toolControl(key, "撤回", "#FFFFFF", this::undoLast); break;
                    case ChromeLayout.BOARD: button = toolControl(key, "总览", "#FFFFFF", this::openOverview); break;
                    case ChromeLayout.REVIEW: button = toolControl(key, "复核", "#FFFFFF", this::openReview); break;
                    case ChromeLayout.FRAME:
                        fitControl = toolControl(key, "取景", "#FFFFFF", this::togglePhotoFit);
                        button = fitControl; break;
                    case ChromeLayout.FILTER:
                        button = toolControl(key, "筛选", "#FFFFFF", this::openFilter);
                        counter = (TextView) button.getTag();
                        locationControl = button;
                        break;
                    case ChromeLayout.TRASH_STAT:
                        statsReview = toolControl(key, "清理", CLEAN_COLOR, () -> commit(true));
                        button = statsReview; break;
                    case ChromeLayout.KEEP_STAT:
                        statsKeep = toolControl(key, "保留", KEEP_COLOR, () -> commit(false));
                        button = statsKeep; break;
                    case ChromeLayout.LATER_STAT:
                        statsLater = toolControl(key, "稍后", LATER_COLOR, this::commitLater);
                        button = statsLater; break;
                    default: button = toolControl(key, "设置", "#FFFFFF", this::openSettings);
                }
                button.setTag(R.id.chrome_drag_key, key);
                button.setOnLongClickListener(v -> {
                    if (livePinch != null) showPinchScale(1.0);
                    beginLiveEdit();
                    return startToolDrag(v, key);
                });
                row.addView(button, new LinearLayout.LayoutParams(0, -1, key.equals(ChromeLayout.FILTER) ? 1.35f : 1f));
            }
            shelf.addView(row, new LinearLayout.LayoutParams(-1, dp(54)));
        }
    }

    private void openLayoutEditor() {
        if (settingsDialog != null) settingsDialog.dismiss();
        beginLiveEdit();
    }

    private void beginLiveEdit() {
        if (editOriginal != null) return;
        editOriginal = new ChromeLayout(chromeLayout.save());
        for (LinearLayout shelf : new LinearLayout[]{topTools, bottomTools}) {
            shelf.setVisibility(View.VISIBLE);
            shelf.setMinimumHeight(dp(54));
        }
        layoutTray = new LayoutTray(this, this::startToolDrag,
                key -> moveTool(key, ChromeLayout.BOTTOM, null),
                () -> {
                    chromeLayout = new ChromeLayout(null);
                    renderToolbars();
                    syncLayoutTray();
                }, () -> finishEdit(false), () -> finishEdit(true));
        FrameLayout.LayoutParams dock = new FrameLayout.LayoutParams(-1, -2,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dock.setMargins(dp(14), 0, dp(14), dp(135) + safeBottom);
        boardHost.addView(layoutTray, dock);
        syncLayoutTray();
        boardHost.post(this::positionLayoutTray);
    }

    private void finishEdit(boolean save) {
        if (editOriginal == null) return;
        if (toolDrag != null) endToolDrag(false);
        if (save) prefs.edit().putString("tools_layout", chromeLayout.save()).apply();
        else chromeLayout = editOriginal;
        editOriginal = null;
        boardHost.removeView(layoutTray);
        layoutTray = null;
        renderToolbars();
    }

    private void syncLayoutTray() {
        if (layoutTray != null) layoutTray.render(chromeLayout.row(ChromeLayout.HIDDEN));
    }

    private Rect bounds(View v, Rect reuse) {
        v.getDrawingRect(reuse);
        boardHost.offsetDescendantRectToMyCoords(v, reuse);
        return reuse;
    }

    private boolean routeToolTouch(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (toolDrag != null) endToolDrag(false);
            toolPointer = event.getPointerId(0);
        }
        int at = event.findPointerIndex(toolPointer);
        if (at >= 0) {
            toolX = event.getX(at);
            toolY = event.getY(at);
        }
        if (toolDrag == null) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN
                    || (action == MotionEvent.ACTION_POINTER_UP && event.getPointerId(event.getActionIndex()) == toolPointer)) toolPointer = -1;
            return false;
        }
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN || at < 0) {
            toolPointer = -1;
            endToolDrag(false);
        } else {
            toolDrag.aim(toolX, toolY);
            if (action == MotionEvent.ACTION_UP) {
                toolPointer = -1;
                endToolDrag(true);
            }
        }
        return true;
    }

    private boolean startToolDrag(View source, String key) {
        // Accessibility long-click can open the editor without a physical touch stream.
        if (toolPointer < 0 || toolDrag != null) return true;
        toolDrag = new ToolDrag(source, key);
        boardHost.addView(toolDrag, new FrameLayout.LayoutParams(-1, -1));
        toolDrag.aim(toolX, toolY);
        toolDrag.animate().alpha(1f).setDuration(110L).start();
        return true;
    }

    private void endToolDrag(boolean accept) {
        ToolDrag drag = toolDrag;
        if (drag == null) return;
        toolDrag = null;
        drag.source.setAlpha(1f);
        boardHost.removeView(drag);
        if (accept && drag.zone >= 0) {
            if (hapticsEnabled) boardHost.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
            LayoutTray session = layoutTray;
            scene.post(() -> {
                if (layoutTray != session || editOriginal == null) return;
                moveTool(drag.key, drag.zone, drag.slot == null ? null : drag.slot.before);
                if (drag.zone != ChromeLayout.HIDDEN) animateToolLanding(drag);
            });
        }
    }

    private void animateToolLanding(ToolDrag drag) {
        LinearLayout shelf = drag.zone == ChromeLayout.TOP ? topTools : bottomTools;
        shelf.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
          @Override public boolean onPreDraw() {
            ViewTreeObserver current = shelf.getViewTreeObserver();
            if (current.isAlive()) current.removeOnPreDrawListener(this);
            if (editOriginal == null || toolDrag != null) return true;
            // Keys use a keyed tag, so find the matching slot in the rebuilt toolbar.
            for (int r = 0; r < shelf.getChildCount(); r++) {
                LinearLayout row = (LinearLayout) shelf.getChildAt(r);
                for (int n = 0; n < row.getChildCount(); n++) {
                    View child = row.getChildAt(n);
                    if (!drag.key.equals(child.getTag(R.id.chrome_drag_key)) || child.getWidth() < 1) continue;
                    Rect dst = bounds(child, new Rect());
                    child.setTranslationX(Math.max(-dp(34), Math.min(dp(34), drag.x - dst.exactCenterX())));
                    child.setTranslationY(Math.max(-dp(28), Math.min(dp(28), drag.y - dp(27) - dst.exactCenterY())));
                    child.setAlpha(.62f);
                    child.animate().translationX(0).translationY(0).alpha(1f).setDuration(180L)
                            .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
                    return true;
                }
            }
            return true;
          }
        });
    }

    private void moveTool(String key, int zone, String before) {
        if (editOriginal == null) return;
        String prior = chromeLayout.save();
        chromeLayout.move(key, zone, before);
        if (prior.equals(chromeLayout.save())) return;
        renderToolbars();
        syncLayoutTray();
        guideEvent(GuideProgress.LAYOUT);
    }

    private LinearLayout shelfAt(float x, float y) {
        LinearLayout winner = null;
        float best = Float.MAX_VALUE;
        for (LinearLayout shelf : new LinearLayout[]{topTools, bottomTools}) {
            bounds(shelf, toolBounds);
            if (x < toolBounds.left - dp(16) || x > toolBounds.right + dp(16)
                    || y < toolBounds.top - dp(22) || y > toolBounds.bottom + dp(22)) continue;
            float distance = Math.abs(y - toolBounds.exactCenterY());
            if (distance < best) { best = distance; winner = shelf; }
        }
        return winner;
    }

    private final class ToolDrag extends View {
        final View source;
        final String key, title;
        final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        final android.graphics.drawable.Drawable tile = Glass.contrast(getResources().getDisplayMetrics().density, 18);
        final android.graphics.drawable.Drawable icon;
        final android.graphics.RectF glow = new android.graphics.RectF();
        int zone = -1;
        ToolDrop.Slot slot;
        float x, y;

        ToolDrag(View source, String key) {
            super(MainActivity.this);
            this.source = source;
            this.key = key;
            title = ChromeLayout.label(key);
            icon = getDrawable(toolIcon(key)).mutate();
            icon.setTint(Color.parseColor(toolColor(key)));
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            source.setAlpha(.32f);
            setAlpha(.7f);
        }

        void aim(float x, float y) {
            this.x = x;
            this.y = y;
            slot = null;
            zone = -1;
            glow.setEmpty();
            if (layoutTray != null && !ChromeLayout.SETTINGS.equals(key)) {
                bounds(layoutTray, toolBounds);
                if (toolBounds.contains((int) x, (int) y)) {
                    zone = ChromeLayout.HIDDEN;
                    glow.set(toolBounds);
                    invalidate();
                    return;
                }
            }
            LinearLayout shelf = shelfAt(x, y);
            if (shelf != null) {
                zone = shelf == topTools ? ChromeLayout.TOP : ChromeLayout.BOTTOM;
                bounds(shelf, toolBounds);
                glow.set(toolBounds);
                List<ToolDrop.Row> rows = new ArrayList<>();
                for (int r = 0; r < shelf.getChildCount(); r++) {
                    if (!(shelf.getChildAt(r) instanceof LinearLayout)) continue;
                    LinearLayout row = (LinearLayout) shelf.getChildAt(r);
                    Rect rect = bounds(row, new Rect());
                    List<String> keys = new ArrayList<>();
                    float[] lefts = new float[row.getChildCount()], centers = new float[row.getChildCount()];
                    int i = 0;
                    for (int j = 0; j < row.getChildCount(); j++) {
                        View child = row.getChildAt(j);
                        Object id = child.getTag(R.id.chrome_drag_key);
                        if (!(id instanceof String)) continue;
                        keys.add((String) id);
                        bounds(child, toolBounds);
                        lefts[i] = toolBounds.left;
                        centers[i++] = toolBounds.exactCenterX();
                    }
                    rows.add(new ToolDrop.Row(rect.top, rect.bottom, rect.right - dp(4), keys, lefts, centers));
                }
                if (rows.isEmpty()) rows.add(new ToolDrop.Row(glow.top, glow.bottom, glow.left + dp(10),
                        java.util.Collections.emptyList(), new float[0], new float[0]));
                slot = ToolDrop.at(rows, key, x, y);
            }
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (!glow.isEmpty()) {
                paint.setColor(0x284FDECE);
                canvas.drawRoundRect(glow, dp(17), dp(17), paint);
                paint.setColor(0xFF99F4E0);
                paint.setStrokeWidth(dp(3));
                paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                if (slot != null) canvas.drawLine(slot.x, slot.top + dp(7), slot.x, slot.bottom - dp(7), paint);
                else {
                    paint.setStyle(android.graphics.Paint.Style.STROKE);
                    canvas.drawRoundRect(glow, dp(17), dp(17), paint);
                    paint.setStyle(android.graphics.Paint.Style.FILL);
                }
            }
            int half = dp(39), height = dp(54);
            int left = Math.max(dp(3), Math.min(getWidth() - 2 * half - dp(3), Math.round(x) - half));
            int top = Math.max(dp(3), Math.min(getHeight() - height - dp(3), Math.round(y) - dp(60)));
            tile.setBounds(left, top, left + 2 * half, top + height);
            tile.draw(canvas);
            int center = left + half;
            icon.setBounds(center - dp(10), top + dp(7), center + dp(10), top + dp(27));
            icon.draw(canvas);
            paint.setColor(Color.parseColor(toolColor(key)));
            paint.setTextAlign(android.graphics.Paint.Align.CENTER);
            paint.setTextSize(13 * getResources().getDisplayMetrics().scaledDensity);
            canvas.drawText(title, center, top + dp(44), paint);
        }
    }

    private void positionLayoutTray() {
        if (layoutTray == null || bottomChrome == null) return;
        FrameLayout.LayoutParams dock = (FrameLayout.LayoutParams) layoutTray.getLayoutParams();
        int desired = safeBottom + bottomChrome.getHeight() + dp(25);
        if (dock.bottomMargin == desired) return;
        dock.bottomMargin = desired;
        layoutTray.setLayoutParams(dock);
    }

    private void updateDeckBounds() {
        positionLayoutTray();
        positionTutorial();
        if (scene == null || cardHost == null || topTools == null || bottomChrome == null) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) cardHost.getLayoutParams();
        int left = insetDeck ? safeLeft + dp(12) : 0;
        int right = insetDeck ? safeRight + dp(12) : 0;
        int top = insetDeck ? Math.max(dp(96), (topTools.getVisibility() == View.VISIBLE
                ? Math.max(safeTop, topTools.getBottom()) : safeTop) + dp(8)) : 0;
        int bottom = insetDeck ? Math.max(dp(96), Math.max(safeBottom, bottomTools.getVisibility() == View.VISIBLE
                ? scene.getHeight() - bottomChrome.getTop() : safeBottom) + dp(8)) : 0;
        if (scene.getHeight() > 0 && top + bottom > scene.getHeight() - dp(80)) {
            top = safeTop;
            bottom = safeBottom;
        }
        if (lp.leftMargin == left && lp.rightMargin == right && lp.topMargin == top && lp.bottomMargin == bottom) return;
        lp.setMargins(left, top, right, bottom);
        cardHost.setLayoutParams(lp);
    }

    private PhotoGlass glassChrome(View view) {
        PhotoGlass frost = new PhotoGlass(view, cardHost, dp(26));
        frost.setComplete(insetDeck);
        view.setBackground(new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{frost, Glass.contrast(getResources().getDisplayMetrics().density, 26)}));
        return frost;
    }

    private void setFrostAtRest(boolean atRest) {
        frostAtRest = atRest;
        if (headerFrost != null) headerFrost.setFrostVisible(atRest);
        if (footerFrost != null) footerFrost.setFrostVisible(atRest);
    }

    private void clearFrost() {
        frostGeneration++;
        setFrostAtRest(false);
        if (headerFrost != null) headerFrost.sample(null, 0, 0);
        if (footerFrost != null) footerFrost.sample(null, 0, 0);
    }

    private void prepareFrost(ImageView target) {
        if (target == null || !(target.getDrawable() instanceof android.graphics.drawable.BitmapDrawable)) return;
        Bitmap photo = ((android.graphics.drawable.BitmapDrawable) target.getDrawable()).getBitmap();
        if (photo == null || photo.isRecycled()) return;
        int generation = ++frostGeneration;
        previewExecutor.execute(() -> {
            try {
                Bitmap tiny = PhotoGlass.makeSample(photo);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || generation != frostGeneration || target != image) return;
                    headerFrost.sample(tiny, photo.getWidth(), photo.getHeight());
                    footerFrost.sample(tiny, photo.getWidth(), photo.getHeight());
                    setFrostAtRest(frostAtRest && !dragging);
                });
            } catch (RuntimeException ignored) {
                // A panel still has the ordinary translucent glass tint if sampling isn't possible.
            }
        });
    }

    private View hairline() {
        View line = new View(this);
        GradientDrawable fade = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00FFFFFF, 0x60ECF6FF, 0x00FFFFFF});
        line.setBackground(fade);
        return line;
    }

    private static int toolIcon(String key) {
        switch (key) {
            case ChromeLayout.UNDO: return R.drawable.ic_back;
            case ChromeLayout.BOARD: return R.drawable.ic_overview;
            case ChromeLayout.REVIEW: return R.drawable.ic_review;
            case ChromeLayout.FRAME: return R.drawable.ic_frame;
            case ChromeLayout.FILTER: return R.drawable.ic_filter;
            case ChromeLayout.TRASH_STAT: return R.drawable.ic_trash;
            case ChromeLayout.KEEP_STAT: return R.drawable.ic_keep;
            case ChromeLayout.LATER_STAT: return R.drawable.ic_later;
            default: return R.drawable.ic_settings;
        }
    }

    private static String toolColor(String key) {
        if (ChromeLayout.TRASH_STAT.equals(key)) return CLEAN_COLOR;
        if (ChromeLayout.KEEP_STAT.equals(key)) return KEEP_COLOR;
        if (ChromeLayout.LATER_STAT.equals(key)) return LATER_COLOR;
        return "#FFFFFF";
    }

    private View toolControl(String key, String title, String color, Runnable tap) {
        LinearLayout button = new LinearLayout(this);
        button.setOrientation(LinearLayout.VERTICAL);
        button.setGravity(Gravity.CENTER);
        button.setContentDescription(title);
        button.setFocusable(true);
        float density = getResources().getDisplayMetrics().density;
        int accent = Color.parseColor(color);
        button.setBackground(ChromeLayout.isStat(key) ? Glass.tintedTouch(density, 21, accent)
                : Glass.touch(density, 21));
        button.setOnClickListener(v -> { if (editOriginal == null) tap.run(); });
        ImageView icon = new ImageView(this);
        icon.setImageResource(toolIcon(key));
        icon.setColorFilter(accent);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        button.addView(icon, new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView caption = label(ChromeLayout.isStat(key) ? title + " 0" : title, 12, color);
        caption.setGravity(Gravity.CENTER);
        caption.setSingleLine(true);
        caption.setEllipsize(android.text.TextUtils.TruncateAt.END);
        caption.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tintText(caption);
        caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams text = new LinearLayout.LayoutParams(-1, -2);
        text.topMargin = dp(3);
        button.addView(caption, text);
        button.setTag(caption);
        return button;
    }

    private void tintText(TextView text) {
        text.setShadowLayer(dp(3), 0, dp(1), 0xFF050B13);
    }

    private void togglePhotoFit() {
        insetDeck = !insetDeck;
        prefs.edit().putBoolean("inset_deck_v2", insetDeck).apply();
        updateDeckBounds();
        applyPhotoFit(image);
        applyPhotoFit(nextImage);
        applyPhotoFit(undoImage);
        for (CardView tile : new CardView[]{card, nextCard, undoPreview}) if (tile != null) tile.style(insetDeck);
        headerFrost.setComplete(insetDeck);
        footerFrost.setComplete(insetDeck);
        updateFitControl();
        guideEvent(GuideProgress.FRAME);
        Toast.makeText(this, insetDeck ? "留边布局：照片在控件之间" : "铺满布局：照片延伸到屏幕边缘",
                Toast.LENGTH_SHORT).show();
    }

    private void updateFitControl() {
        if (fitControl == null) return;
        fitControl.setContentDescription(insetDeck ? "当前为留边布局，点按切换铺满"
                : "当前为铺满布局，点按切换留边");
        fitControl.setSelected(insetDeck);
        fitControl.setAlpha(1f);
        fitControl.setBackground(insetDeck ? Glass.button(getResources().getDisplayMetrics().density, 22)
                : Glass.touch(getResources().getDisplayMetrics().density, 22));
    }

    private void applyPhotoFit(ImageView view) {
        if (view == null || view.getDrawable() == null) return;
        android.graphics.drawable.Drawable bitmap = view.getDrawable();
        boolean fill = PhotoPresentation.shouldFill(insetDeck, view.getWidth(), view.getHeight(),
                bitmap.getIntrinsicWidth(), bitmap.getIntrinsicHeight());
        ImageView.ScaleType type = fill ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER;
        if (view.getScaleType() != type) view.setScaleType(type);
    }

    private void setScope(String value) {
        scopeText = value;
        updatePosition();
    }

    private void updatePosition() {
        if (counter == null || locationControl == null) return;
        String position = queue.isEmpty() ? scopeText
                : Math.min(index + 1, queue.size()) + "  /  " + queue.size();
        counter.setText(queue.isEmpty() ? "筛选" : position);
        locationControl.setContentDescription("筛选照片，" + scopeText + "，" + position);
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

    private android.graphics.drawable.Drawable glass(int radius, boolean legible) {
        return Glass.panel(getResources().getDisplayMetrics().density, radius, legible);
    }

    private void updateSessionUi() {
        updatePosition();
        renderCount(statsReview, marked.size());
        renderCount(statsKeep, kept.size());
        renderCount(statsLater, later.size());
        String review = "将当前照片标为清理，清理堆 " + marked.size() + " 张";
        if (trashedCount > 0) review += "，本次已移入回收站 " + trashedCount + " 张";
        if (statsReview != null) statsReview.setContentDescription(review);
        if (statsKeep != null) statsKeep.setContentDescription("保留当前照片，保留堆 " + kept.size() + " 张");
        if (statsLater != null) statsLater.setContentDescription("稍后整理当前照片，已有 " + later.size() + " 张");
    }

    private void renderCount(View stat, int value) {
        if (stat == null) return;
        TextView text = (TextView) stat.getTag();
        String change = ChromeLayout.label((String) stat.getTag(R.id.chrome_drag_key)) + " " + value;
        if (change.contentEquals(text.getText())) return;
        text.setText(change);
        text.animate().cancel();
        text.setAlpha(.6f);
        text.animate().alpha(1f).setDuration(180L).start();
    }

    /** 设置页：手感模式 / 灵敏度 / 关于 */
    private GlassSheet settingsDialog;

    private void openSettings() {
        ScrollView sc = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(2), dp(2), dp(2), dp(8));
        sc.addView(box);
        TextView status = label("划图清理  ·  " + versionName(), 18, "#F5FCFF");
        status.setTypeface(Typeface.DEFAULT_BOLD);
        status.setPadding(dp(6), dp(4), dp(6), dp(6));
        box.addView(status);
        TextView privacy = settingLine("只在本机整理  /  " + (accessMode == 1 ? "部分相册"
                : accessMode == 2 ? "全部照片" : "尚未授权"));
        privacy.setPadding(dp(6), dp(2), dp(6), dp(12));
        box.addView(privacy);
        LinearLayout gestureSection = settingSection(box, "01  划动与反馈", "反馈只在操作生效时触发，音效遵循设备静音。");

        final TextView sensVal = settingLabel("滑动灵敏度  " + sens + "%");
        gestureSection.addView(sensVal);
        SeekBar sb = new SeekBar(this);
        sb.setMax(90);
        sb.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFFC5F6E9));
        sb.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x558FA9B9));
        sb.setThumbTintList(android.content.res.ColorStateList.valueOf(0xFFF0FFF9));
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
        gestureSection.addView(sb);
        TextView tip = new TextView(this);
        tip.setText("灵敏度越高，触发操作需要滑动的距离越短。");
        tip.setTextSize(11);
        tip.setTextColor(Color.parseColor("#8E8E9C"));
        gestureSection.addView(tip);

        TextView reset = settingLine("恢复默认灵敏度（60%）");
        reset.setTextColor(Color.parseColor("#FFD166"));
        reset.setOnClickListener(v -> {
            sens = 60;
            prefs.edit().putInt("sens", 60).apply();
            sb.setProgress(50);
            sensVal.setText("滑动灵敏度  60%");
            Toast.makeText(this, "已恢复默认手感", Toast.LENGTH_SHORT).show();
        });
        gestureSection.addView(reset);

        TextView vibration = makeAction(hapticsEnabled ? "震动  ·  开启" : "震动  ·  关闭", "#FFFFFF", () -> {});
        vibration.setOnClickListener(v -> {
            hapticsEnabled = !hapticsEnabled;
            prefs.edit().putBoolean("swipe_haptics", hapticsEnabled).apply();
            vibration.setText(hapticsEnabled ? "震动  ·  开启" : "震动  ·  关闭");
            feedback.emit(v, hapticsEnabled, false, DeckMotion.Direction.DOWN);
        });
        gestureSection.addView(vibration);
        TextView audio = makeAction(soundsEnabled ? "音效  ·  开启" : "音效  ·  关闭", "#FFFFFF", () -> {});
        audio.setOnClickListener(v -> {
            soundsEnabled = !soundsEnabled;
            prefs.edit().putBoolean("swipe_sounds", soundsEnabled).apply();
            audio.setText(soundsEnabled ? "音效  ·  开启" : "音效  ·  关闭");
            feedback.emit(v, false, soundsEnabled, DeckMotion.Direction.DOWN);
        });
        gestureSection.addView(audio);
        LinearLayout appearance = settingSection(box, "02  布局与外观",
                "当前为" + (insetDeck ? "圆角留边" : "全屏画布") + "；工具和三项统计都可以换位置。");
        appearance.addView(makeAction("自定义工具栏", "#FFFFFF", this::openLayoutEditor));
        appearance.addView(makeAction("切换留边 / 铺满布局", "#FFFFFF", () -> {
            if (settingsDialog != null) settingsDialog.dismiss();
            togglePhotoFit();
        }));
        String[] hints = {"划动提示：玻璃标签", "划动提示：仅图标", "划动提示：关闭"};
        TextView hintOption = makeAction(hints[hintStyle], "#FFFFFF", () -> {});
        hintOption.setOnClickListener(v -> {
            hintStyle = (hintStyle + 1) % hints.length;
            prefs.edit().putInt("swipe_hint_style", hintStyle).apply();
            hintOption.setText(hints[hintStyle]);
            hideHints();
        });
        appearance.addView(hintOption);
        LinearLayout albums = settingSection(box, "03  相册与牌堆", "刷新只整理记录，不会改动原图。");
        albums.addView(makeAction("打开照片筛选", "#FFFFFF", () -> {
            if (settingsDialog != null) settingsDialog.dismiss();
            openFilter();
        }));
        albums.addView(makeAction("复核待清理", "#FFFFFF", () -> {
            if (settingsDialog != null) settingsDialog.dismiss();
            openReview();
        }));
        albums.addView(makeAction("打开四堆总览", "#C6F3EE", () -> {
            if (settingsDialog != null) settingsDialog.dismiss();
            openOverview();
        }));
        albums.addView(settingLabel("照片访问"));
        albums.addView(settingLine("离线整理。照片与整理记录不会上传。"));
        if (Build.VERSION.SDK_INT >= 34 && accessMode == 1) {
            albums.addView(makeAction("选择更多照片", "#A3E6CE", this::askPermission));
        }
        if (accessMode != 0) box.addView(makeAction("刷新相册 · 清空稍后", "#BFD2FF", () -> {
            if (settingsDialog != null) settingsDialog.dismiss();
            loadImages(true);
        }));
        albums.addView(settingLabel("保留记录"));
        TextView keepSwitch = GlassSheet.button(this, "", true, () -> {});
        Runnable renderKeep = () -> {
            keepSwitch.setText(keepHide ? "✓  保留后不再出现" : "○  保留后仍可出现");
            keepSwitch.setSelected(keepHide);
        };
        keepSwitch.setOnClickListener(v -> {
            keepHide = !keepHide;
            prefs.edit().putBoolean("keep_hide", keepHide).apply();
            renderKeep.run();
            if (photoAccess() != 0) applyFilter();
        });
        renderKeep.run();
        albums.addView(keepSwitch);
        TextView hiddenSummary = settingLine("设为不再出现：" + keptHidden.size() + " 张");
        albums.addView(hiddenSummary);
        albums.addView(makeAction("清空保留记录", "#BFD2FF", () -> {
            kept.clear();
            keptHidden.clear();
            prefs.edit().remove("kept_hidden").apply();
            hiddenSummary.setText("设为不再出现：0 张");
            applyFilter();
            updateSessionUi();
            Toast.makeText(this, "保留堆已归零，原图没改动", Toast.LENGTH_SHORT).show();
        }));

        LinearLayout support = settingSection(box, "04  帮助与项目", "在真实界面练习，不要求删除照片。");
        support.addView(makeAction("重新观看分步教程", "#C6E8FB", () -> {
            if (settingsDialog != null) settingsDialog.dismiss();
            openTutorial();
        }));
        support.addView(settingLabel("关于"));
        support.addView(settingLine("版本  v" + versionName()));
        final TextView repo = settingLine("项目地址  github.com/changzheng7001/SwipeClean");
        repo.setTextColor(Color.parseColor("#BFD2FF"));
        repo.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/changzheng7001/SwipeClean")));
            } catch (Exception ignored) { }
        });
        support.addView(repo);

        GlassSheet sheet = new GlassSheet(this, "设置", sc);
        settingsDialog = sheet;
        sheet.setOnDismissListener(d -> settingsDialog = null);
        sheet.action("完成", true, sheet::dismiss);
        sheet.show();
    }

    private LinearLayout settingSection(LinearLayout host, String title, String subtitle) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(13), dp(12), dp(13), dp(9));
        card.setBackground(glass(20, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        host.addView(card, lp);
        TextView head = label(title, 15, "#F7FDFF");
        head.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(head);
        TextView sub = settingLine(subtitle);
        sub.setPadding(0, dp(4), 0, dp(8));
        card.addView(sub);
        return card;
    }

    private TextView settingLabel(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(12);
        v.setTextColor(0xFFD7E4F2);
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
        t.setBackground(Glass.button(getResources().getDisplayMetrics().density, 16));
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
        box.setPadding(dp(6), dp(6), dp(6), dp(6));
        box.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(Color.WHITE);
        int tint = Color.parseColor(color);
        iv.setBackground(surface(String.format(java.util.Locale.ROOT, "#DC%06X",
                ((tint & 0xFEFEFE) >> 1) & 0xFFFFFF), "#E0FFFFFF", 35));
        iv.setPadding(dp(15), dp(15), dp(15), dp(15));
        box.addView(iv, new LinearLayout.LayoutParams(dp(64), dp(64)));
        TextView tv = label(label, 12, "#FFFFFF");
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(8), dp(2), dp(8), dp(2));
        tv.setBackground(glass(12, true));
        box.addView(tv);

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
        loadImages(false);
    }

    private void loadImages(boolean clearLater) {
        if (loadingLibrary) return;
        loadingLibrary = true;
        final int request = ++loadGeneration;
        final boolean replaying = inLater && !clearLater;
        resetDeck();
        cache.evictAll();
        cardHost.setVisibility(View.INVISIBLE);
        showLibraryState("正在读取相册", "只读取此设备上的照片", null, null);
        MediaRepository repository = new MediaRepository(getContentResolver());
        pool_exec.execute(() -> {
            try {
                List<Item> photos = repository.query();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || request != loadGeneration) return;
                    loadingLibrary = false;
                    if (photoAccess() == 0) return;
                    int cleared = 0;
                    if (clearLater) {
                        cleared = reviewState.clearLater();
                        saveReview();
                    }
                    pool.clear();
                    pool.addAll(photos);
                    marked.clear();
                    later.clear();
                    java.util.Set<String> saved = new java.util.HashSet<>();
                    for (Item item : kept) saved.add(item.key);
                    kept.clear();
                    for (Item it : photos) {
                        ReviewState.Decision decision = reviewState.get(it.key);
                        if (decision == null && (saved.contains(it.key) || keptHidden.contains(it.key)
                                || keptHidden.contains(legacyUri(it)))) kept.add(it);
                        if (decision == ReviewState.Decision.MARKED) marked.add(it);
                        else if (decision == ReviewState.Decision.LATER) later.add(it);
                    }
                    loading.setVisibility(View.GONE);
                    cardHost.setVisibility(View.VISIBLE);
                    if (focusedLater != null && clearLater) finishFocusedLater(false);
                    else if (replaying) replayLater(); else applyFilter();
                    if (clearLater) Toast.makeText(this,
                            "已刷新相册，稍后堆已清空（" + cleared + " 张）", Toast.LENGTH_SHORT).show();
                    if (overview != null) refreshOverview();
                });
            } catch (RuntimeException e) {
                android.util.Log.w("SwipeClean", "Could not read MediaStore", e);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || request != loadGeneration) return;
                    loadingLibrary = false;
                    showLibraryState("暂时读不到相册", "请检查照片权限，或刷新重试。", "重试", () -> loadImages(clearLater));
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
        if (focusedLater != null) finishFocusedLater(false);
        inLater = false;
        // Leave a replay without losing any photos that were sitting in its incoming deck.
        later.clear();
        for (Item photo : pool) {
            if (reviewState.get(photo.key) == ReviewState.Decision.LATER) later.add(photo);
        }
        resetDeck();
        priorDecisions.clear();
        priorKept.clear();
        pileOrigins.clear();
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
        setScope(filterLabel + (accessMode == 1 ? " · 部分相册" : ""));
        entrySide = DeckMotion.Direction.RIGHT;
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
        if (focusedLater != null) finishFocusedLater(false);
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
            scopeRow.addView(chip, new LinearLayout.LayoutParams(0, -2, 1));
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
            typeRow.addView(chip, new LinearLayout.LayoutParams(0, -2, 1));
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

        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(10), 0, 0);
        box.addView(foot);

        ScrollView scroller = new ScrollView(this);
        scroller.addView(box);
        final GlassSheet dialog = new GlassSheet(this, "筛选照片", scroller);
        dialog.action("取消", false, dialog::dismiss);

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

        final String[] monthSummary = {""};
        Runnable updateMulti = () -> {
            boolean multi = scopeSel[0] == S_DAYS;
            if (multi) summary.setText(monthSummary[0] + "\n滑过日期可连选；从已选日期起滑可连取消（已选 " + draftDays.size() + " 天）");
            multiBtn.setText("整理 " + draftDays.size() + " 天");
        };
        final DateDragGrid grid = new DateDragGrid(this, draftDays, updateMulti);
        box.addView(grid, box.indexOfChild(foot));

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
                else mode = "点日期查看所在月";
                monthSummary[0] = "本月待整理 " + totalAll + " 张（截图 " + shotN + "），符合类型 " + totalPick + " 张";
                boolean multi = scopeSel[0] == S_DAYS;
                grid.setDragSelection(multi);
                summary.setText(monthSummary[0] + "\n" + mode);
                multiBtn.setVisibility(multi ? View.VISIBLE : View.GONE);
                updateMulti.run();
                final int peak = maxCount;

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
                            int key = year * 10000 + month * 100 + dayNo;
                            cn.setText(String.valueOf(cnt));
                            Runnable paintCell = () -> {
                                boolean picked = scopeSel[0] == S_DAYS && draftDays.contains(key);
                                cn.setTextColor(picked ? 0xFF14212B : 0xFFD9E4FF);
                                dn.setTextColor(picked ? 0xFF14212B : Color.WHITE);
                                int alpha = 60 + (int) (120f * cnt / peak);
                                cell.setBackground(picked ? surface("#BDF5E4", "#EEFFFA", 10)
                                        : surface(String.format(java.util.Locale.ROOT, "#%02X4E698F", alpha), "#4DDEECFF", 10));
                                cell.setSelected(picked);
                                cell.setContentDescription(month + "月" + dayNo + "日，" + cnt + " 张"
                                        + (picked ? "，已选中" : ""));
                            };
                            cell.setTag(new DateDragGrid.Cell(key, paintCell));
                            cell.setFocusable(true);
                            paintCell.run();
                            cell.setOnClickListener(v -> {
                                if (scopeSel[0] == S_DAYS) {
                                    if (!draftDays.remove(key)) draftDays.add(key);
                                    paintCell.run();
                                    updateMulti.run();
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
        guideEvent(GuideProgress.FILTER);
    }

    private TextView makeChip(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(5), dp(8), dp(5), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(8), 0);
        t.setLayoutParams(lp);
        styleChip(t, false);
        return t;
    }

    private void styleChip(TextView t, boolean active) {
        t.setBackground(active ? glass(15, false) : Glass.touch(getResources().getDisplayMetrics().density, 15));
        t.setTextColor(active ? 0xFFE7FFF5 : 0xFFC1D3E1);
        t.setSelected(active);
        t.setFocusable(true);
    }

    private TextView makeNavBtn(String text) {
        TextView t = label(text, 22, "#C6EBFC");
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(44));
        t.setMinHeight(dp(43));
        t.setBackground(Glass.touch(getResources().getDisplayMetrics().density, 15));
        t.setFocusable(true);
        return t;
    }

    private TextView makeFootBtn(String text) {
        TextView t = GlassSheet.button(this, text, true, () -> {});
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(3), 0, dp(3), 0);
        t.setLayoutParams(lp);
        return t;
    }

    private void resetDeck() {
        entryTint = null;
        hideCue();
        clearFrost();
        dragging = false;
        pointerId = -1;
        if (card != null) card.animate().cancel();
        if (nextCard != null) nextCard.animate().cancel();
        removeUndoPreview();
        if (outgoing != null) {
            View old = outgoing;
            outgoing = null;
            old.animate().withEndAction(null).cancel();
        }
        if (flyLayer != null) flyLayer.removeAllViews();
        cardHost.removeAllViews();
        card = nextCard = null;
        image = nextImage = null;
        recentUndoBitmap = null;
        recentUndoKey = null;
        imageError = null;
        entrySide = DeckMotion.Direction.NONE;
        awaitingEntry = false;
    }

    private CardView createCard(Item item, boolean isPreview) {
        CardView view = new CardView(this);
        view.style(insetDeck);
        ImageView photo = new ImageView(this);
        photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        photo.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l != oldR - oldL || b - t != oldB - oldT) applyPhotoFit(photo);
        });
        photo.setContentDescription(item.name + "，" + formatMeta(item));
        view.addView(photo, new FrameLayout.LayoutParams(-1, -1));
        view.setImportantForAccessibility(isPreview ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        view.setTag(item.key);
        return view;
    }

    private float deckWidth() {
        return Math.max(dp(140), cardHost.getWidth() > 0 ? cardHost.getWidth()
                : getResources().getDisplayMetrics().widthPixels);
    }

    private void showNext() {
        clearFrost();
        hideHints();
        updateSessionUi();
        if (index >= queue.size()) {
            if (focusedLater != null) {
                finishFocusedLater(true);
                return;
            }
            entrySide = DeckMotion.Direction.NONE;
            entryTint = null;
            awaitingEntry = false;
            card = nextCard = null;
            image = nextImage = null;
            imageError = null;
            showDone();
            return;
        }
        Item item = queue.get(index);
        boolean promote = nextCard != null && item.key.equals(nextCard.getTag());
        if (promote) {
            card = nextCard;
            image = nextImage;
        } else {
            cardHost.removeAllViews();
            card = createCard(item, false);
            image = (ImageView) card.getChildAt(0);
            cardHost.addView(card, new FrameLayout.LayoutParams(-1, -1));
        }
        card.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        card.setContentDescription(item.name + "，" + formatMeta(item));
        card.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                        R.id.action_mark_photo, "标记待清理"));
                info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                        R.id.action_board_overview, "打开四堆总览"));
            }
            @Override public boolean performAccessibilityAction(View host, int action, Bundle args) {
                if (host == card && action == R.id.action_mark_photo) { commit(true); return true; }
                if (host == card && action == R.id.action_board_overview) { openOverview(); return true; }
                return super.performAccessibilityAction(host, action, args);
            }
        });
        card.animate().cancel();
        if (!promote) card.setTranslationY(0);
        card.setRotation(0);
        card.setScaleX(1f);
        card.setScaleY(1f);
        DeckMotion.Direction from = entrySide;
        entrySide = DeckMotion.Direction.NONE;
        awaitingEntry = !promote && from != DeckMotion.Direction.NONE;
        if (!promote) {
            float height = cardHost.getHeight() > 0 ? cardHost.getHeight() : dp(340);
            card.setTranslationX(DeckMotion.entryX(from, deckWidth()));
            card.setTranslationY(DeckMotion.entryY(from, height));
            card.setAlpha(awaitingEntry ? 0f : 1f);
        }
        addDeco(card, item);
        if (guidePending && queue.size() - index >= 3) {
            guidePending = false;
            scene.post(() -> { if (!isFinishing() && !isDestroyed() && tutorial == null) openTutorial(); });
        }

        if (!promote || (image.getDrawable() == null && !item.key.equals(image.getTag()))) {
            loadBitmap(item, image);
        } else if (image.getDrawable() == null && Boolean.TRUE.equals(image.getTag(R.id.decode_failed))) {
            imageError.setText("无法读取该图片 · 可选「稍后」");
            imageError.setVisibility(View.VISIBLE);
        }
        if (promote) {
            if (image.getDrawable() != null) prepareFrost(image);
            finishEntry(card);
        }
        nextCard = null;
        nextImage = null;
        if (index + 1 < queue.size()) {
            Item incoming = queue.get(index + 1);
            nextCard = createCard(incoming, true);
            nextImage = (ImageView) nextCard.getChildAt(0);
            cardHost.addView(nextCard, 0, new FrameLayout.LayoutParams(-1, -1));
            nextCard.setTranslationX(deckWidth() * .76f);
            nextCard.setAlpha(0f);
            loadBitmap(incoming, nextImage);
        }
        prepareUndoPreview();
        installGesture();
    }

    private void finishEntry(CardView active) {
        awaitingEntry = false;
        if (entryTint != null) {
            colorCue(entryTint, .76f);
            entryTint = null;
            if (hintStyle != 2) edgeCue.animate().alpha(0f).setDuration(ENTRY_MS + 65L).start();
        }
        active.animate().translationX(0f).translationY(0f).rotation(0f).alpha(1f)
                .setDuration(ENTRY_MS).setInterpolator(DeckMotion::softSettle)
                .withEndAction(() -> { if (card == active && !dragging) setFrostAtRest(true); }).start();
    }

    private boolean availableForReview(Item it) {
        if (reviewState.get(it.key) != null) return false;
        return !keepHide || (!keptHidden.contains(it.key) && !keptHidden.contains(legacyUri(it)));
    }

    private String legacyUri(Item it) {
        return android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                android.content.ContentUris.parseId(it.uri)).toString();
    }

    private void setKept(Item item, boolean record) {
        kept.remove(item);
        boolean changed = keptHidden.remove(legacyUri(item));
        if (record) {
            kept.add(item);
            changed |= keptHidden.add(item.key);
        } else {
            changed |= keptHidden.remove(item.key);
        }
        if (changed) prefs.edit().putStringSet("kept_hidden", new java.util.HashSet<>(keptHidden)).apply();
    }

    private TextView imageError;

    /** 卡片上的信息层与截图角标 */
    private void addDeco(CardView c, Item it) {
        TextView infoView = new TextView(this);
        imageError = infoView;
        infoView.setTextColor(Color.parseColor("#F2F2F7"));
        infoView.setTextSize(11);
        infoView.setBackground(glass(13, true));
        infoView.setPadding(dp(12), dp(6), dp(12), dp(6));
        FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        il.setMargins(dp(15), 0, 0, dp(103));
        c.addView(infoView, il);
        infoView.setVisibility(View.INVISIBLE);
        infoView.setText(formatMeta(it));
        if (image != null) image.setContentDescription(it.name + "，" + formatMeta(it));

    }

    private void loadBitmap(Item item, ImageView iv) {
        String key = item.key;
        Uri u = item.uri;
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
                if (isFinishing() || isDestroyed() || !key.equals(iv.getTag()) || (iv != image && iv != nextImage && iv != undoImage)) return;
                if (bm != null) cache.put(key, bm);
                bind(bm, iv);
                if (iv == undoImage && undoPull > 0f && previousOrigin() != null) poseUndo(previousOrigin(), undoPull);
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
        iv.setImageBitmap(bm);
        applyPhotoFit(iv);
        iv.setTag(R.id.decode_failed, bm == null);
        if (iv == image && card != null) {
            if (bm != null) prepareFrost(iv);
            if (awaitingEntry) finishEntry(card);
        }
        if (bm == null && iv == image && imageError != null) {
            imageError.setText("无法读取该图片 · 可选「稍后」");
            imageError.setVisibility(View.VISIBLE);
        }
    }

    private String formatMeta(Item it) {
        return Formatter.formatShortFileSize(this, it.bytes) + "  ·  "
                + new SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                .format(new Date(it.added * 1000L));
    }

    private void installGesture() {
        CardView active = card;
        active.setOnTouchListener((view, event) -> {
            if (active != card || awaitingEntry || deckBlocked()) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    pointerId = event.getPointerId(0);
                    downX = event.getRawX();
                    downY = event.getRawY();
                    motion = new DeckMotion(dp(12));
                    dragging = true;
                    active.animate().withEndAction(null).cancel();
                    setFrostAtRest(false);
                    if (nextCard != null) nextCard.animate().cancel();
                    if (undoPreview != null) undoPreview.animate().cancel();
                    // Keep the interrupted card at its onscreen pose; drag deltas start from there.
                    dragStartX = active.getTranslationX();
                    dragStartY = active.getTranslationY();
                    active.setAlpha(1f);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging || event.getPointerId(0) != pointerId) return true;
                    float dx = event.getRawX() - downX;
                    float dy = event.getRawY() - downY;
                    active.setTranslationX(dragStartX + dx);
                    active.setTranslationY(dragStartY + dy);
                    active.setRotation(Math.max(-10f, Math.min(10f, dx / dp(15))));
                    active.rim.setAlpha(Math.round(160f * Math.min(1f, (float) Math.hypot(dx, dy) / dp(90))));
                    active.rim.tilt(dx / dp(150), dy / dp(150));
                    DeckMotion.Direction direction = motion.update(dx, dy);
                    if (direction == DeckMotion.Direction.RIGHT && previousOrigin() != null) drawIncoming(0f, 0f);
                    else drawIncoming(dx, dy);
                    drawUndo(dx, dy, direction);
                    showHint(direction, Math.max(Math.abs(dx), Math.abs(dy)) / dp(90));
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    pointerId = -1;
                    settle(active);
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!dragging || event.getPointerId(0) != pointerId) return true;
                    dragging = false;
                    pointerId = -1;
                    dx = event.getRawX() - downX;
                    dy = event.getRawY() - downY;
                    float threshold = dp(52) * 60f / Math.max(10, Math.min(100, sens));
                    direction = motion.release(dx, dy, Math.max(dp(28), threshold));
                    if (direction == DeckMotion.Direction.UP) commit(true);
                    else if (direction == DeckMotion.Direction.DOWN) commit(false);
                    else if (direction == DeckMotion.Direction.LEFT) commitLater();
                    else if (direction == DeckMotion.Direction.RIGHT && index > 0) undoLast(true);
                    else {
                        settle(active);
                        if (Math.hypot(dx, dy) < dp(9) && imageError != null && image != null
                                && image.getDrawable() != null) {
                            imageError.setVisibility(imageError.getVisibility() == View.VISIBLE ? View.INVISIBLE : View.VISIBLE);
                        }
                    }
                    return true;
                default:
                    return true;
            }
        });
    }

    private DeckMotion.Direction previousOrigin() {
        if (index <= 0 || index > queue.size()) return null;
        return pileOrigins.get(queue.get(index - 1).key);
    }

    private void removeUndoPreview() {
        if (undoPreview != null) {
            undoPreview.animate().cancel();
            cardHost.removeView(undoPreview);
        }
        undoPreview = null;
        undoImage = null;
        undoPull = 0f;
    }

    private void prepareUndoPreview() {
        removeUndoPreview();
        DeckMotion.Direction origin = previousOrigin();
        if (origin == null || card == null) return;
        Item previous = queue.get(index - 1);
        undoPreview = createCard(previous, true);
        undoImage = (ImageView) undoPreview.getChildAt(0);
        // Below the current visual card, and above the hidden forward candidate.
        cardHost.addView(undoPreview, Math.max(0, cardHost.indexOfChild(card)),
                new FrameLayout.LayoutParams(-1, -1));
        poseUndo(origin, 0f);
        if (previous.key.equals(recentUndoKey) && recentUndoBitmap != null) {
            undoImage.setTag(previous.key);
            bind(recentUndoBitmap, undoImage);
        } else loadBitmap(previous, undoImage);
        recentUndoBitmap = null;
        recentUndoKey = null;
    }

    private void poseUndo(DeckMotion.Direction origin, float pull) {
        if (undoPreview == null) return;
        float h = Math.max(dp(140), cardHost.getHeight());
        undoPreview.setTranslationX(DeckMotion.entryX(origin, deckWidth()) * (1f - pull));
        undoPreview.setTranslationY(DeckMotion.entryY(origin, h) * (1f - pull));
        undoPreview.setAlpha(undoImage != null && undoImage.getDrawable() != null ? pull : 0f);
    }

    private void drawUndo(float dx, float dy, DeckMotion.Direction direction) {
        DeckMotion.Direction origin = previousOrigin();
        if (origin == null || undoPreview == null) return;
        undoPull = direction == DeckMotion.Direction.RIGHT ? DeckMotion.undoPull(dx, dy, deckWidth(), dp(10)) : 0f;
        poseUndo(origin, undoPull);
    }

    private void drawIncoming(float dx, float dy) {
        if (nextCard == null) return;
        float width = deckWidth();
        float pull = DeckMotion.incomingPull(dx, dy, width, cardHost.getHeight(), dp(11));
        nextCard.setTranslationX(width * (.76f - .39f * pull));
        nextCard.setTranslationY(0f);
        nextCard.setScaleX(.965f + .035f * pull);
        nextCard.setScaleY(.965f + .035f * pull);
        nextCard.setAlpha(nextImage != null && nextImage.getDrawable() != null ? .90f * pull : 0f);
    }

    private void settle(View view) {
        hideHints();
        if (view == null) return;
        if (view instanceof CardView) {
            ((CardView) view).rim.setAlpha(0);
            ((CardView) view).rim.tilt(0f, 0f);
        }
        view.animate().translationX(0).translationY(0).rotation(0).alpha(1f)
                .setDuration(225L).setInterpolator(DeckMotion::softSettle)
                .withEndAction(() -> { if (card == view && !dragging) setFrostAtRest(true); }).start();
        DeckMotion.Direction origin = previousOrigin();
        if (undoPreview != null && origin != null) {
            undoPull = 0;
            undoPreview.animate().translationX(DeckMotion.entryX(origin, deckWidth()))
                    .translationY(DeckMotion.entryY(origin, Math.max(dp(140), cardHost.getHeight())))
                    .alpha(0f).setDuration(170L).start();
        }
        if (nextCard != null) {
            nextCard.animate().translationX(deckWidth() * .76f).alpha(0f).setDuration(170L)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
    }

    private void showHint(DeckMotion.Direction direction, float amount) {
        hideBadges();
        if (hintStyle == 2) { hideCue(); return; }
        LinearLayout target;
        switch (direction) {
            case UP: target = trashHint; break;
            case DOWN: target = keepHint; break;
            case LEFT: target = laterHint; break;
            case RIGHT: if (previousOrigin() == null) { hideCue(); return; } target = backHint; break;
            default: hideCue(); return;
        }
        target.getChildAt(1).setVisibility(hintStyle == 1 ? View.GONE : View.VISIBLE);
        target.setAlpha(Math.min(1f, amount * 1.20f));
        colorCue(direction == DeckMotion.Direction.RIGHT ? previousOrigin() : direction, Math.min(.85f, amount));
    }

    private void colorCue(DeckMotion.Direction side, float alpha) {
        if (edgeCue == null || side == null || hintStyle == 2) return;
        edgeCue.animate().cancel();
        if (cueSide != side) {
            cueSide = side;
            GradientDrawable.Orientation axis;
            int color;
            switch (side) {
                case UP: axis = GradientDrawable.Orientation.TOP_BOTTOM; color = 0xD8F65E79; break;
                case DOWN: axis = GradientDrawable.Orientation.BOTTOM_TOP; color = 0xD453DAA6; break;
                case LEFT: axis = GradientDrawable.Orientation.LEFT_RIGHT; color = 0xD8FFC333; break;
                default: axis = GradientDrawable.Orientation.RIGHT_LEFT; color = 0xC88DABFF;
            }
            edgeCue.setBackground(new GradientDrawable(axis,
                    new int[]{color, (color & 0x00FFFFFF) | 0x1B000000, Color.TRANSPARENT}));
        }
        edgeCue.setAlpha(alpha);
    }

    private void hideCue() {
        if (edgeCue != null) {
            edgeCue.animate().cancel();
            edgeCue.setAlpha(0f);
        }
    }

    private void hideBadges() {
        trashHint.setAlpha(0f);
        keepHint.setAlpha(0f);
        laterHint.setAlpha(0f);
        backHint.setAlpha(0f);
    }

    private void hideHints() {
        hideBadges();
        hideCue();
    }

    private void animateDiscard(CardView old, DeckMotion.Direction direction) {
        // Only the just-committed card can be in the flight layer. It cannot participate in gestures.
        if (outgoing != null) {
            outgoing.animate().withEndAction(null).cancel();
            flyLayer.removeView(outgoing);
            outgoing = null;
        }
        old.animate().cancel();
        old.setOnTouchListener(null);
        old.setEnabled(false);
        old.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        int width = cardHost.getWidth(), height = cardHost.getHeight();
        cardHost.removeView(old);
        if (width <= 0 || height <= 0) return;
        FrameLayout.LayoutParams size = new FrameLayout.LayoutParams(width, height);
        size.leftMargin = cardHost.getLeft();
        size.topMargin = cardHost.getTop();
        flyLayer.addView(old, size);
        outgoing = old;
        float x = old.getTranslationX(), y = old.getTranslationY();
        if (direction == DeckMotion.Direction.LEFT) x = -width * 1.12f;
        if (direction == DeckMotion.Direction.RIGHT) x = width * 1.12f;
        if (direction == DeckMotion.Direction.UP) y = -height * 1.12f;
        if (direction == DeckMotion.Direction.DOWN) y = height * 1.12f;
        old.animate().translationX(x).translationY(y).alpha(0f).setDuration(175L)
                .setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withEndAction(() -> {
                    if (outgoing == old) {
                        flyLayer.removeView(old);
                        outgoing = null;
                    }
                }).start();
    }

    private void commit(boolean delete) {
        changeCard(delete ? DeckMotion.Direction.UP : DeckMotion.Direction.DOWN);
    }

    private void commitLater() {
        changeCard(DeckMotion.Direction.LEFT);
    }

    private boolean deckBlocked() {
        return editOriginal != null || loadingLibrary || trashPreparing || !pendingTrash.isEmpty() || photoAccess() == 0;
    }

    private void changeCard(DeckMotion.Direction direction) {
        if (deckBlocked() || awaitingEntry || card == null || index >= queue.size()) return;
        if (direction == DeckMotion.Direction.UP && (image == null || image.getDrawable() == null)) {
            settle(card);
            Toast.makeText(this, "看清照片后再标记", Toast.LENGTH_SHORT).show();
            return;
        }
        Item item = queue.get(index);
        if (focusedLater != null) focusedLater.touched.add(item.key);
        priorDecisions.put(item.key, reviewState.get(item.key));
        pileOrigins.put(item.key, direction);
        if (kept.contains(item)) priorKept.add(item.key); else priorKept.remove(item.key);
        setKept(item, direction == DeckMotion.Direction.DOWN);
        feedback.emit(cardHost, hapticsEnabled, soundsEnabled, direction);
        guideEvent(direction == DeckMotion.Direction.UP ? GuideProgress.CLEAN
                : direction == DeckMotion.Direction.DOWN ? GuideProgress.KEEP : GuideProgress.LATER);
        if (direction == DeckMotion.Direction.UP) setDecision(item, ReviewState.Decision.MARKED);
        else if (direction == DeckMotion.Direction.LEFT) setDecision(item, ReviewState.Decision.LATER);
        else setDecision(item, null);
        if (image != null && image.getDrawable() instanceof android.graphics.drawable.BitmapDrawable) {
            recentUndoBitmap = ((android.graphics.drawable.BitmapDrawable) image.getDrawable()).getBitmap();
            recentUndoKey = item.key;
        }
        dragging = false;
        pointerId = -1;
        removeUndoPreview();
        animateDiscard(card, direction);
        card = null;
        image = null;
        index++;
        entrySide = DeckMotion.Direction.RIGHT;
        entryTint = direction;
        showNext();
    }

    private void undoLast() { undoLast(false); }

    private void undoLast(boolean interactive) {
        if (deckBlocked() || index == 0) return;
        DeckMotion.Direction origin = previousOrigin();
        if (origin == null) {
            settle(card);
            Toast.makeText(this, "上一张已在其他牌堆处理，不能覆盖它的新决定", Toast.LENGTH_SHORT).show();
            return;
        }
        Item item = queue.get(--index);
        feedback.emit(cardHost, hapticsEnabled, soundsEnabled, DeckMotion.Direction.RIGHT);
        guideEvent(GuideProgress.UNDO);
        setKept(item, priorKept.remove(item.key));
        pileOrigins.remove(item.key);
        ReviewState.Decision prior = priorDecisions.remove(item.key);
        setDecision(item, prior);
        if (inLater && prior == ReviewState.Decision.LATER) later.remove(item);

        boolean carry = interactive && undoPreview != null && undoImage != null
                && undoImage.getDrawable() != null && item.key.equals(undoPreview.getTag());
        if (carry) {
            if (nextCard != null) {
                nextCard.animate().cancel();
                cardHost.removeView(nextCard);
            }
            if (card != null) animateDiscard(card, DeckMotion.Direction.RIGHT);
            nextCard = undoPreview;
            nextImage = undoImage;
            undoPreview = null;
            undoImage = null;
            undoPull = 0f;
            card = null;
            image = null;
        } else {
            resetDeck();
            entrySide = origin;
        }
        entryTint = origin;
        showNext();
    }

    private void replayLater() {
        if (deckBlocked()) return;
        resetDeck();
        queue.clear();
        queue.addAll(later);
        queue.sort(MediaRepository.NEWEST_FIRST);
        // The pile was physically moved to the right. Pending decisions remain persisted for recovery.
        later.clear();
        priorDecisions.clear();
        priorKept.clear();
        pileOrigins.clear();
        index = 0;
        inLater = true;
        setScope("稍后再看" + (accessMode == 1 ? " · 部分相册" : ""));
        entrySide = DeckMotion.Direction.RIGHT;
        showNext();
    }

    private void showDone() {
        cardHost.removeAllViews();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(14), dp(14), dp(14), dp(14));
        box.setBackground(glass(24, true));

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
        if (!later.isEmpty()) box.addView(makeAction("从堆底再看 " + later.size() + " 张", "#FFD68F", this::replayLater));
        if (accessMode == 1) box.addView(makeAction("选择更多照片", "#A3E6CE", this::askPermission));
        if (focusedLater != null) box.addView(makeAction("回到总览与原进度", "#BFD2FF", () -> finishFocusedLater(true)));
        else if (inLater) box.addView(makeAction("返回筛选范围", "#BFD2FF", this::applyFilter));
        else box.addView(makeAction("换个筛选范围", "#BFD2FF", this::openFilter));
        FrameLayout.LayoutParams done = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        done.setMargins(dp(24), 0, dp(24), 0);
        cardHost.addView(box, done);
    }

    private void openReview() {
        if (loadingLibrary || trashPreparing || !pendingTrash.isEmpty() || photoAccess() == 0) return;
        new ReviewDialog(this, this::loadReviewPreview, this::formatMeta).show(marked, item -> {
            setDecision(item, null);
            priorDecisions.remove(item.key);
            priorKept.remove(item.key);
            pileOrigins.remove(item.key);
            prepareUndoPreview();
            updateSessionUi();
            if (index >= queue.size()) showDone();
            refreshOverview();
        }, this::requestTrash);
        guideEvent(GuideProgress.REVIEW);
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
        trashedCount += submitted.size();
        saveReview();
        cache.evictAll();
        Toast.makeText(this, "系统已确认移入回收站", Toast.LENGTH_SHORT).show();
        if (pool.isEmpty() || loadingLibrary || submitted.isEmpty()) {
            loadImages();
        } else {
            java.util.Set<String> removed = new java.util.HashSet<>(submitted);
            List<String> old = DeckCheckpoint.keys(queue, item -> item.key);
            java.util.Map<String, Item> live = new java.util.HashMap<>();
            pool.removeIf(item -> removed.contains(item.key));
            marked.removeIf(item -> removed.contains(item.key));
            kept.removeIf(item -> removed.contains(item.key));
            later.removeIf(item -> removed.contains(item.key));
            for (Item photo : pool) live.put(photo.key, photo);
            DeckCheckpoint.Restored<Item> returned = DeckCheckpoint.restore(old, index, live);
            resetDeck();
            queue.clear();
            queue.addAll(returned.cards);
            index = returned.index;
            for (String key : removed) {
                pileOrigins.remove(key);
                priorDecisions.remove(key);
                priorKept.remove(key);
                if (focusedLater != null) focusedLater.touched.add(key);
            }
            showNext();
            refreshOverview();
        }
    }

    private boolean canOpenOverview() {
        return overview == null && scene != null && !deckBlocked();
    }

    private void showPinchScale(double value) {
        if (overview != null || scene == null) return;
        scene.animate().withEndAction(null).cancel();
        float ratio = (float) value;
        if (ratio >= 1f) {
            livePinch = null;
            scene.animate().scaleX(1f).scaleY(1f).setDuration(145L).start();
        } else {
            livePinch = ratio;
            scene.setScaleX(ratio);
            scene.setScaleY(ratio);
        }
    }

    private void openOverview() {
        if (!canOpenOverview()) return;
        if (dragging && card != null) settle(card);
        dragging = false;
        pointerId = -1;
        overviewLayer = new FrameLayout(this);
        overviewLayer.setClickable(true);
        overview = new BoardView(this, false, this::closeOverview);
        overview.setStackAction(this::openStack);
        overviewLayer.addView(overview, new FrameLayout.LayoutParams(-1, -1));

        TextView header = label("照片总览", 16, "#F2FFFF");
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setGravity(Gravity.CENTER);
        header.setPadding(dp(16), dp(10), dp(16), dp(10));
        header.setBackground(glass(23, true));
        FrameLayout.LayoutParams top = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        top.topMargin = dp(38);
        overviewLayer.addView(header, top);

        TextView footer = makeAction("点牌堆进入 · 双击空白回到划卡", "#DCFBF8", this::closeOverview);
        footer.setBackground(glass(23, true));
        FrameLayout.LayoutParams foot = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        foot.bottomMargin = dp(28);
        overviewLayer.addView(footer, foot);
        overviewLayer.setOnApplyWindowInsetsListener((v, insets) -> {
            top.topMargin = insets.getSystemWindowInsetTop() + dp(8);
            foot.bottomMargin = insets.getSystemWindowInsetBottom() + dp(8);
            header.setLayoutParams(top);
            footer.setLayoutParams(foot);
            return insets;
        });
        FrameLayout incoming = overviewLayer;
        boolean fromPinch = livePinch != null;
        livePinch = null;
        overviewTransition = true;
        scene.animate().withEndAction(null).cancel();
        incoming.setAlpha(0f);
        incoming.setClickable(true);
        boardHost.addView(incoming, new FrameLayout.LayoutParams(-1, -1));
        if (tutorial != null) tutorial.bringToFront();
        incoming.requestApplyInsets();
        refreshOverview();
        BoardView board = overview;
        incoming.postOnAnimation(() -> {
            if (overviewLayer != incoming || overview != board) return;
            board.reveal(fromPinch ? 1.60f : 1.37f, OVERVIEW_MS);
            incoming.animate().alpha(1f).setDuration(OVERVIEW_MS).start();
            scene.animate().scaleX(.64f).scaleY(.64f).alpha(0f).setDuration(OVERVIEW_MS)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.35f))
                    .withEndAction(() -> {
                        if (overviewLayer != incoming) return;
                        scene.setVisibility(View.INVISIBLE);
                        overviewTransition = false;
                        guideEvent(GuideProgress.OVERVIEW);
                    }).start();
        });
    }

    private List<Item> incomingCards() {
        return queue.subList(Math.min(index + 1, queue.size()), queue.size());
    }

    private void openStack(int slot) {
        if (overview == null || overviewTransition || deckBlocked()) return;
        switch (slot) {
            case BoardGeometry.TRASH:
                openReview();
                break;
            case BoardGeometry.KEEP:
                StackBrowser.show(this, "复核已保留", kept, this::unkeepFromBoard,
                        this::loadReviewPreview, this::formatMeta);
                break;
            case BoardGeometry.INCOMING:
                StackBrowser.show(this, "待递入照片", incomingCards(), null,
                        this::loadReviewPreview, this::formatMeta);
                break;
            case BoardGeometry.LATER:
                if (later.isEmpty()) {
                    StackBrowser.show(this, "稍后处理", later, null, this::loadReviewPreview, this::formatMeta);
                } else if (inLater) {
                    Toast.makeText(this, "先完成当前的稍后一轮", Toast.LENGTH_SHORT).show();
                } else {
                    focusedLater = new FocusedLater();
                    closeOverview();
                    replayLater();
                }
                break;
            default:
                break;
        }
    }

    private void unkeepFromBoard(Item item) {
        setKept(item, false);
        pileOrigins.remove(item.key);
        priorDecisions.remove(item.key);
        priorKept.remove(item.key);
        if (focusedLater != null) focusedLater.touched.add(item.key);
        prepareUndoPreview();
        updateSessionUi();
        refreshOverview();
    }

    private void finishFocusedLater(boolean board) {
        FocusedLater previous = focusedLater;
        if (previous == null) return;
        focusedLater = null;
        java.util.Map<String, Item> live = new java.util.HashMap<>();
        for (Item photo : pool) live.put(photo.key, photo);
        DeckCheckpoint.Restored<Item> restore = DeckCheckpoint.restore(previous.keys, previous.progress, live);
        resetDeck();
        queue.clear();
        queue.addAll(restore.cards);
        index = restore.index;
        inLater = false;
        priorDecisions.clear();
        priorKept.clear();
        pileOrigins.clear();
        priorDecisions.putAll(previous.decisions);
        priorKept.addAll(previous.retained);
        pileOrigins.putAll(previous.origins);
        for (String key : previous.touched) {
            priorDecisions.remove(key);
            priorKept.remove(key);
            pileOrigins.remove(key);
        }
        later.clear();
        for (Item photo : pool) if (reviewState.get(photo.key) == ReviewState.Decision.LATER) later.add(photo);
        setScope(previous.label);
        showNext();
        if (board) openOverview();
    }

    private void refreshOverview() {
        if (overview == null) return;
        int epoch = ++overviewGeneration;
        List<Item> centered = index < queue.size() ? queue.subList(index, index + 1)
                : java.util.Collections.emptyList();
        List<Item> incoming = incomingCards();
        if (!centered.isEmpty() && image != null
                && image.getDrawable() instanceof android.graphics.drawable.BitmapDrawable) {
            overview.setStack(BoardGeometry.CENTER, 1);
            overview.setThumbnail(BoardGeometry.CENTER, 0,
                    ((android.graphics.drawable.BitmapDrawable) image.getDrawable()).getBitmap());
        } else {
            fillStack(BoardGeometry.CENTER, centered, false, epoch);
        }
        fillStack(BoardGeometry.TRASH, marked, true, epoch);
        fillStack(BoardGeometry.KEEP, kept, true, epoch);
        fillStack(BoardGeometry.LATER, later, true, epoch);
        fillStack(BoardGeometry.INCOMING, incoming, false, epoch);
    }

    private void fillStack(int slot, List<Item> items, boolean fromTop, int epoch) {
        BoardView board = overview;
        board.setStack(slot, items.size());
        for (int i = 0; i < Math.min(items.size(), 3); i++) {
            Item item = items.get(fromTop ? items.size() - 1 - i : i);
            int layer = i;
            String key = "board:" + item.key;
            Bitmap hit = cache.get(key);
            if (hit != null) {
                board.setThumbnail(slot, layer, hit);
                continue;
            }
            previewExecutor.execute(() -> {
                Bitmap thumb = decode(item.uri, 224);
                runOnUiThread(() -> {
                    if (isDestroyed() || overview != board || overviewGeneration != epoch || thumb == null) return;
                    cache.put(key, thumb);
                    board.setThumbnail(slot, layer, thumb);
                });
            });
        }
    }

    private void closeOverview() {
        if (overviewLayer == null) return;
        overviewGeneration++;
        overviewTransition = false;
        overviewLayer.animate().cancel();
        boardHost.removeView(overviewLayer);
        overviewLayer = null;
        overview = null;
        scene.animate().withEndAction(null).cancel();
        scene.setAlpha(1f);
        scene.setScaleX(1f);
        scene.setScaleY(1f);
        scene.setVisibility(View.VISIBLE);
        guideEvent(GuideProgress.BACK);
    }

    private void openTutorial() {
        if (tutorial != null) return;
        if (editOriginal != null) finishEdit(false);
        if (overview != null) closeOverview();
        if (photoAccess() == 0) {
            askPermission();
            return;
        }
        if (queue.size() - index < 3) {
            Toast.makeText(this, "至少准备三张待整理照片，再打开实操教程。", Toast.LENGTH_LONG).show();
            return;
        }
        tutorial = new Tutorial(this, () -> {
            prefs.edit().putBoolean("tutorial_live_done", true).apply();
            if (tutorial != null) boardHost.removeView(tutorial);
            tutorial = null;
        });
        FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        boardHost.addView(tutorial, position);
        positionTutorial();
    }

    private void positionTutorial() {
        if (tutorial == null || topTools == null) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) tutorial.getLayoutParams();
        int top = Math.max(safeTop + dp(59), topTools.getBottom() + dp(9));
        if (lp.topMargin == top && lp.leftMargin == dp(14)) return;
        lp.setMargins(dp(14), top, dp(14), 0);
        tutorial.setLayoutParams(lp);
    }

    private void guideEvent(String event) {
        if (tutorial != null) tutorial.observed(event);
    }

    @Override public void onBackPressed() {
        if (editOriginal != null) {
            finishEdit(false);
        } else if (overview != null) {
            closeOverview();
        } else if (focusedLater != null) {
            finishFocusedLater(true);
        } else if (tutorial != null) {
            tutorial.finish();
        } else {
            super.onBackPressed();
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    static class CardView extends FrameLayout {
        final Glass.Rim rim;
        private final float density;
        private final GradientDrawable frame = new GradientDrawable();
        private final GradientDrawable border = new GradientDrawable();

        CardView(Activity a) {
            super(a);
            density = a.getResources().getDisplayMetrics().density;
            rim = new Glass.Rim(density, 30);
            setBackground(frame);
            border.setColor(Color.TRANSPARENT);
            setForeground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{border, rim}));
            rim.setAlpha(0);
            setCameraDistance(16000 * density);
            setClipToOutline(true);
        }

        void style(boolean inset) {
            float radius = PhotoPresentation.frameRadius(inset) * density;
            frame.setCornerRadius(radius);
            frame.setColor(inset ? 0xFF191A22 : 0x00000000);
            border.setCornerRadius(radius);
            border.setStroke(inset ? Math.max(1, Math.round(density)) : 0, 0x45FFFFFF);
            setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View view, android.graphics.Outline target) {
                    target.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
                }
            });
            setClipToOutline(inset);
            setElevation(inset ? 26 * density : 0);
            invalidateOutline();
        }
    }
}
