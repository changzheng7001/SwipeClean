package com.stepx.swipegallery;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.VideoView;

final class GalleryViewer extends FrameLayout {
    interface Listener {
        MediaLibrary.Item around(int step);
        void advance(int step);
        void trash();
        void openBatch();
        void overview();
        void revealGrid(float opacity);
    }
    private static final int AXIS_NONE = 0, HORIZONTAL = 1, VERTICAL = 2;
    private static final int A11Y_PREVIOUS = 0x10010001, A11Y_NEXT = 0x10010002,
            A11Y_TRASH = 0x10010003, A11Y_OVERVIEW = 0x10010004;
    private final ImageLoader loader;
    private final Listener listener;
    private final FrameLayout stage;
    private ImageView before, current, after;
    private final View touch, tint;
    private final TextView date, videoAction;
    private final LinearLayout tips;
    private final TextView hint, batchAction;
    private final SeekBar seek;
    private final ScaleGestureDetector scale;
    private final int slop;
    private VideoView video;
    private MediaLibrary.Item shown;
    private ValueAnimator motion;
    private VelocityTracker velocity;
    private int axis;
    private float downX, downY, shiftX, shiftY, zoom = 1f;
    private boolean multi, busy, seeking, animateClose;
    private final Runnable syncPlayback = new Runnable() {
        @Override public void run() {
            if (video == null) return;
            if (!seeking && video.getDuration() > 0) {
                seek.setMax(video.getDuration());
                seek.setProgress(video.getCurrentPosition());
            }
            videoAction.setText(video.isPlaying() ? "暂停" : "播放");
            postDelayed(this, 250);
        }
    };

    GalleryViewer(Context ctx, ImageLoader loader, Listener listener) {
        super(ctx);
        this.loader = loader;
        this.listener = listener;
        slop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        stage = new FrameLayout(ctx);
        stage.setClipChildren(true);
        addView(stage, new LayoutParams(-1, -1));
        before = image();
        after = image();
        current = image();
        tint = new View(ctx);
        tint.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(120, 209, 28, 67), Color.TRANSPARENT}));
        tint.setAlpha(0);
        stage.addView(tint, new LayoutParams(-1, Glass.dp(ctx, 200), Gravity.TOP));
        touch = new View(ctx);
        touch.setFocusable(true);
        touch.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        addView(touch, new LayoutParams(-1, -1));
        touch.setOnTouchListener((v, e) -> gesture(e));
        touch.setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                if (listener.around(-1) != null) action(info, A11Y_PREVIOUS, "上一张");
                if (listener.around(1) != null) action(info, A11Y_NEXT, "下一张");
                action(info, A11Y_TRASH, "标记待清理");
                action(info, A11Y_OVERVIEW, "返回图库");
            }
            @Override public boolean performAccessibilityAction(View host, int action, Bundle args) {
                if (busy) return false;
                switch (action) {
                    case A11Y_PREVIOUS: return page(-1);
                    case A11Y_NEXT: return page(1);
                    case A11Y_TRASH: listener.trash(); return true;
                    case A11Y_OVERVIEW: exitAnimated(); return true;
                    default: return super.performAccessibilityAction(host, action, args);
                }
            }
        });
        TextView back = Glass.control(ctx, "‹ 图库");
        back.setContentDescription("返回图库");
        back.setOnClickListener(v -> exitAnimated());
        addView(back, corner(Gravity.START | Gravity.TOP));
        date = Glass.control(ctx, "");
        addView(date, corner(Gravity.END | Gravity.TOP));

        tips = new LinearLayout(ctx);
        tips.setGravity(Gravity.CENTER);
        tips.setOrientation(LinearLayout.VERTICAL);
        hint = Glass.label(ctx, "左右翻阅  ·  上滑标记清理  ·  双指捏合返回", 12);
        hint.setBackground(Glass.panel(ctx, 15));
        hint.setPadding(Glass.dp(ctx, 11), Glass.dp(ctx, 7), Glass.dp(ctx, 11), Glass.dp(ctx, 7));
        tips.addView(hint, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout transport = new LinearLayout(ctx);
        transport.setGravity(Gravity.CENTER_VERTICAL);
        videoAction = Glass.control(ctx, "播放");
        videoAction.setOnClickListener(v -> toggleVideo());
        transport.addView(videoAction);
        seek = new SeekBar(ctx);
        seek.setContentDescription("视频播放进度");
        seek.setVisibility(GONE);
        transport.addView(seek, new LinearLayout.LayoutParams(Glass.dp(ctx, 145), -2));
        transport.setBackground(Glass.panel(ctx, 24));
        tips.addView(transport, new LinearLayout.LayoutParams(-2, -2));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { seeking = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                if (video != null) video.seekTo(bar.getProgress());
                seeking = false;
            }
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {}
        });
        batchAction = Glass.control(ctx, "");
        batchAction.setVisibility(GONE);
        batchAction.setOnClickListener(v -> { if (!busy && touch.isEnabled()) listener.openBatch(); });
        tips.addView(batchAction, new LinearLayout.LayoutParams(-2, -2));
        LayoutParams tip = corner(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        addView(tips, tip);
        scale = new ScaleGestureDetector(ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScaleBegin(ScaleGestureDetector detector) { return true; }
            @Override public boolean onScale(ScaleGestureDetector detector) {
                zoom = Math.max(0.55f, Math.min(1f, zoom * detector.getScaleFactor()));
                paintTransform();
                return true;
            }
        });
        scale.setQuickScaleEnabled(false);
    }

    private static void action(AccessibilityNodeInfo info, int id, String name) {
        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(id, name));
    }

    private LayoutParams corner(int gravity) {
        LayoutParams p = new LayoutParams(-2, -2, gravity);
        int m = Glass.dp(getContext(), 12);
        p.setMargins(m, m, m, m);
        return p;
    }

    private ImageView image() {
        ImageView iv = new ImageView(getContext());
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        stage.addView(iv, new LayoutParams(-1, -1));
        return iv;
    }

    void open() {
        bind();
        multi = false;
        animateClose = false;
        zoom = .93f;
        paintTransform();
        glide(0, 0, 1f, 220, null);
    }

    void bind() {
        MediaLibrary.Item item = listener.around(0);
        if (shown == null || item == null || !shown.key.equals(item.key)) stopPlayback();
        shown = item;
        if (item == null) return;
        int pixels = Math.max(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels);
        loader.load(before, listener.around(-1), pixels, false);
        loader.load(after, listener.around(1), pixels, false);
        loader.load(current, item, pixels, false);
        date.setText(item.day.format(GalleryGrid.HEADER));
        touch.setContentDescription(item.video ? "视频查看器" : "照片查看器");
        tips.getChildAt(1).setVisibility(item.video ? VISIBLE : GONE);
        paintTransform();
    }

    void updateBatch(int count, boolean currentMarked, boolean enabled) {
        batchAction.setText(currentMarked ? "已标记  ·  待清理 " + count : "待清理 " + count);
        batchAction.setVisibility(count > 0 ? VISIBLE : GONE);
        batchAction.setEnabled(enabled);
    }

    boolean inMotion() { return busy || velocity != null; }

    void setBlocked(boolean blocked) { touch.setEnabled(!blocked); }

    private boolean gesture(MotionEvent ev) {
        if (busy || !touch.isEnabled()) return true;
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = ev.getX();
            downY = ev.getY();
            axis = AXIS_NONE;
            multi = false;
            if (velocity != null) velocity.recycle();
            velocity = VelocityTracker.obtain();
            velocity.addMovement(ev);
            scale.onTouchEvent(ev);
            return true;
        }
        if (velocity == null) return true;
        velocity.addMovement(ev);
        if (action == MotionEvent.ACTION_POINTER_DOWN && !multi) {
            multi = true;
            stopPlayback();
            shiftX = shiftY = 0f;
            paintTransform();
        }
        scale.onTouchEvent(ev);
        if (action == MotionEvent.ACTION_MOVE && !multi && ev.getPointerCount() == 1) {
            float dx = ev.getX() - downX, dy = ev.getY() - downY;
            if (axis == AXIS_NONE && Math.max(Math.abs(dx), Math.abs(dy)) > slop) {
                axis = Math.abs(dx) >= Math.abs(dy) ? HORIZONTAL : VERTICAL;
                stopPlayback();
            }
            if (axis == HORIZONTAL) {
                int step = dx < 0 ? 1 : -1;
                shiftX = listener.around(step) == null ? dx * .24f : dx;
            } else if (axis == VERTICAL) {
                shiftY = dy < 0 ? dy * .82f : dy * .16f;
            }
            paintTransform();
        }
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
            velocity.computeCurrentVelocity(1000);
            float vx = velocity.getXVelocity(), vy = velocity.getYVelocity();
            velocity.recycle();
            velocity = null;
            if (action == MotionEvent.ACTION_UP && multi && GalleryLogic.pinchReturns(zoom)) {
                exitAnimated();
            } else if (action == MotionEvent.ACTION_UP && !multi && axis == HORIZONTAL
                    && GalleryLogic.horizontalCommit(shiftX, vx, getWidth(), slop, Glass.dp(getContext(), 860))
                    && page(shiftX < 0 ? 1 : -1)) {
                // page() continues the same gesture with both photos moving.
            } else if (action == MotionEvent.ACTION_UP && !multi && axis == VERTICAL
                    && GalleryLogic.trashCommit(shiftY, vy, slop, Glass.dp(getContext(), 88),
                    Glass.dp(getContext(), 950))) {
                listener.trash();
                if (!busy) glide(0f, 0f, 1f, 160, null);
            } else {
                if (!multi && axis == AXIS_NONE && action == MotionEvent.ACTION_UP) {
                    touch.performClick();
                    if (shown != null && shown.video) toggleVideo();
                }
                glide(0f, 0f, 1f, 200, null);
            }
        }
        return true;
    }

    private void paintTransform() {
        float width = getWidth();
        before.setTranslationX(shiftX - width);
        after.setTranslationX(shiftX + width);
        current.setTranslationX(shiftX);
        current.setTranslationY(shiftY);
        stage.setScaleX(zoom);
        stage.setScaleY(zoom);
        stage.setAlpha(animateClose ? Math.max(0f, (zoom - .47f) / .53f)
                : Math.max(.46f, (zoom - .4f) / .6f));
        tint.setAlpha(Math.max(0f, Math.min(1f, -shiftY / Glass.dp(getContext(), 95))));
        if (getVisibility() == VISIBLE) {
            float reveal = multi || animateClose ? (1f - zoom) / .44f : 0f;
            listener.revealGrid(Math.max(0f, Math.min(1f, reveal)));
        }
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        paintTransform();
    }

    private boolean page(int step) {
        if (busy || listener.around(step) == null) return false;
        stopPlayback();
        glide(-step * getWidth(), 0f, 1f, 260, () -> {
            // Reuse decoded page slots, so the new center never flashes between frames.
            ImageView oldCenter = current;
            if (step > 0) {
                current = after;
                after = before;
                before = oldCenter;
            } else {
                current = before;
                before = after;
                after = oldCenter;
            }
            shiftX = 0;
            listener.advance(step);
            bind();
        });
        return true;
    }

    void exitAnimated() {
        if (busy || !touch.isEnabled()) return;
        stopPlayback();
        animateClose = true;
        glide(0f, 0f, .47f, 225, () -> {
            animateClose = false;
            setVisibility(GONE);
            listener.overview();
            zoom = 1f;
            paintTransform();
        });
    }

    void afterTrash(Runnable update) {
        stopPlayback();
        glide(0f, -getHeight(), 1f, 225, () -> {
            shiftY = 0f;
            update.run();
            bind();
        });
    }

    private void glide(float x, float y, float z, int duration, Runnable done) {
        if (motion != null) motion.cancel();
        float sx = shiftX, sy = shiftY, sz = zoom;
        busy = true;
        motion = ValueAnimator.ofFloat(0f, 1f);
        motion.setInterpolator(new DecelerateInterpolator(1.55f));
        motion.setDuration(duration);
        motion.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            shiftX = sx + (x - sx) * f;
            shiftY = sy + (y - sy) * f;
            zoom = sz + (z - sz) * f;
            paintTransform();
        });
        motion.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(Animator a) {
                motion = null;
                busy = false;
                if (!cancelled && done != null) done.run();
            }
        });
        motion.start();
    }

    private void toggleVideo() {
        if (busy || !touch.isEnabled() || shown == null || !shown.video) return;
        if (video != null) {
            if (video.isPlaying()) video.pause();
            else {
                if (video.getCurrentPosition() >= video.getDuration() - 50) video.seekTo(0);
                video.start();
            }
            return;
        }
        video = new VideoView(getContext());
        stage.addView(video, stage.indexOfChild(tint), new LayoutParams(-1, -1, Gravity.CENTER));
        video.setOnPreparedListener(mp -> {
            seek.setVisibility(VISIBLE);
            seek.setMax(video.getDuration());
        });
        video.setOnErrorListener((mp, what, extra) -> {
            stopPlayback();
            android.widget.Toast.makeText(getContext(), "无法播放此视频", android.widget.Toast.LENGTH_SHORT).show();
            return true;
        });
        video.setVideoURI(shown.uri);
        video.start();
        post(syncPlayback);
    }

    void stopPlayback() {
        removeCallbacks(syncPlayback);
        if (video != null) {
            video.setOnPreparedListener(null);
            video.setOnErrorListener(null);
            video.stopPlayback();
            stage.removeView(video);
            video = null;
        }
        videoAction.setText("播放");
        seek.setVisibility(GONE);
        seeking = false;
    }

    void release() {
        stopPlayback();
        if (velocity != null) {
            velocity.recycle();
            velocity = null;
        }
        if (motion != null) motion.cancel();
    }
}
