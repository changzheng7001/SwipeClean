package com.stepx.swipegallery;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Outline;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.SystemClock;
import android.widget.Toast;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.view.accessibility.AccessibilityNodeInfo;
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
        MediaLibrary.Item nextAfterMark();
        void fullScreenChanged(boolean fullScreen);
        void pinchBackdrop(boolean revealing);
        void trash();
        void openBatch();
        void overview();
        void revealGrid(float opacity);
    }
    private static final int A11Y_PREVIOUS = 0x10010001, A11Y_NEXT = 0x10010002,
            A11Y_TRASH = 0x10010003, A11Y_OVERVIEW = 0x10010004,
            A11Y_VIEW_MODE = 0x10010005;
    private final ImageLoader loader;
    private final AnimatedPhotoLoader animatedLoader;
    private final MotionPhotoSource motionPhotos;
    private final TextView motionAction;
    private MotionPhotoMetadata.Clip motionClip;
    private MotionPhotoPlayer motionPlayer;
    private final ImageView animationImage;
    private AnimatedImageDrawable animation;
    private Card animationCard;
    private boolean animationPlaying;
    private final Listener listener;
    private final FrameLayout stage;
    private Card before, current, after, rising;
    private final LongScreenshot longPhoto;
    private final View touch, tint;
    private final TextView back, date, videoAction, videoFullscreen;
    private final LinearLayout tips, videoTransport, frameControls;
    private final TextView speedHud, frameBack, frameForward;
    private final ImageView videoFrame;
    private final VideoFrameStepper frameStepper;
    private MediaPlayer actualVideo;
    private long frameTimeUs = -1;
    private boolean framePending;
    private int speedStep = VideoSpeed.NORMAL, speedAtHold = VideoSpeed.NORMAL;
    private float speedOriginY;
    private boolean speedDragging, speedSuspended, speedTouched, speedHintShown;
    private final Runnable hideSpeed;
    private final Runnable armSpeed;
    private final TextView hint, batchAction;
    private final SeekBar seek;
    private final ScaleGestureDetector scale;
    private final int slop;
    private final int tiltStep, swipeDistance, flickDistance, minFlick, maxFlick;
    private final float density;
    private VideoView video;
    private MediaLibrary.Item shown;
    private enum Flight { ENTRY, REST, PAGE, MARK, CLOSE }
    private ValueAnimator motion;
    private Flight flight;
    private VelocityTracker velocity;
    private final ViewerMotion deck;
    private ViewerMotion.Direction axis = ViewerMotion.Direction.NONE;
    private float downX, downY, atGrabX, atGrabY, localGrabX, localGrabY, lastY;
    private float shiftX, shiftY, zoom = 1f, markPull, lastVy;
    private long grabbedAt;
    private int pointerId = -1;
    private boolean hadMoveSample;
    private boolean multi, busy, seeking, animateClose, fullScreen, marking, panning;
    private boolean moved, risingReady, pinchReveal, hintShown;
    private boolean hasBefore, hasAfter, pendingTransform;
    private boolean hintDismissed, batchAvailable;
    private float lastGridReveal = Float.NaN;
    private final Runnable transformFrame = () -> {
        pendingTransform = false;
        paintTransform();
    };
    private final Runnable hideHint;
    private final Runnable syncPlayback = new Runnable() {
        @Override public void run() {
            if (video == null) return;
            syncTransport();
            postDelayed(this, 250);
        }
    };

    GalleryViewer(Context ctx, ImageLoader loader, Listener listener) {
        super(ctx);
        this.loader = loader;
        frameStepper = new VideoFrameStepper(ctx.getContentResolver());
        videoFrame = new ImageView(ctx);
        videoFrame.setScaleType(ImageView.ScaleType.FIT_CENTER);
        videoFrame.setBackgroundColor(Color.BLACK);
        videoFrame.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        animatedLoader = new AnimatedPhotoLoader(ctx.getContentResolver(), this::showAnimation);
        motionPhotos = new MotionPhotoSource(ctx.getContentResolver(), this::showMotionAction);
        animationImage = new ImageView(ctx);
        animationImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        animationImage.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        this.listener = listener;
        ViewConfiguration vc = ViewConfiguration.get(ctx);
        slop = vc.getScaledTouchSlop();
        maxFlick = vc.getScaledMaximumFlingVelocity();
        density = ctx.getResources().getDisplayMetrics().density;
        tiltStep = Glass.dp(ctx, 15);
        swipeDistance = Glass.dp(ctx, 52);
        flickDistance = Math.max(slop, Glass.dp(ctx, 11));
        minFlick = Glass.dp(ctx, 720);
        deck = new ViewerMotion(Math.max(slop, Glass.dp(ctx, 12)));
        stage = new FrameLayout(ctx);
        stage.setClipChildren(true);
        addView(stage, new LayoutParams(-1, -1));
        before = card();
        after = card();
        rising = card();
        current = card();
        longPhoto = new LongScreenshot(ctx, this::paintTransform, () -> {
            Drawable poster = current.image.getDrawable();
            return poster instanceof BitmapDrawable ? ((BitmapDrawable) poster).getBitmap() : null;
        });
        stage.addView(longPhoto, new LayoutParams(-1, -1));
        longPhoto.setZ(2f);
        tint = new View(ctx);
        tint.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(120, 209, 28, 67), Color.TRANSPARENT}));
        tint.setAlpha(0);
        stage.addView(tint, new LayoutParams(-1, Glass.dp(ctx, 200), Gravity.TOP));
        tint.setZ(3f);
        touch = new View(ctx);
        touch.setFocusable(true);
        touch.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        addView(touch, new LayoutParams(-1, -1));
        touch.setOnTouchListener((v, e) -> gesture(e));
        touch.setOnClickListener(v -> {
            if (shown != null && shown.video) toggleVideo();
            else setFullScreen(!fullScreen);
        });
        touch.setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                if (listener.around(-1) != null) action(info, A11Y_PREVIOUS, "上一张");
                if (listener.around(1) != null) action(info, A11Y_NEXT, "下一张");
                if (!fullScreen) action(info, A11Y_TRASH, "标记待清理");
                action(info, A11Y_OVERVIEW, "返回图库");
                action(info, A11Y_VIEW_MODE, fullScreen ? "退出全屏" : "全屏查看");
            }
            @Override public boolean performAccessibilityAction(View host, int action, Bundle args) {
                if (busy || !touch.isEnabled()) return false;
                switch (action) {
                    case A11Y_PREVIOUS: return page(-1);
                    case A11Y_NEXT: return page(1);
                    case A11Y_TRASH:
                        if (fullScreen) return false;
                        listener.trash();
                        return true;
                    case A11Y_OVERVIEW: closeToGrid(); return true;
                    case A11Y_VIEW_MODE: setFullScreen(!fullScreen); return true;
                    default: return super.performAccessibilityAction(host, action, args);
                }
            }
        });
        back = Glass.control(ctx, "‹ 图库");
        back.setContentDescription("返回图库");
        back.setOnClickListener(v -> exitAnimated());
        addView(back, corner(Gravity.START | Gravity.TOP));
        date = Glass.control(ctx, "");
        addView(date, corner(Gravity.END | Gravity.TOP));
        motionAction = Glass.control(ctx, "▶ 实况");
        motionAction.setVisibility(GONE);
        motionAction.setContentDescription("播放实况照片");
        motionAction.setOnClickListener(v -> playMotionPhoto());
        addView(motionAction, corner(Gravity.CENTER_HORIZONTAL | Gravity.TOP));

        tips = new LinearLayout(ctx);
        tips.setGravity(Gravity.CENTER);
        tips.setOrientation(LinearLayout.VERTICAL);
        hint = Glass.label(ctx, "上划标记 · 点按全屏 · 捏合返回", 12);
        hideHint = () -> {
            hintDismissed = true;
            if (getVisibility() == VISIBLE) hint.animate().alpha(0f).setDuration(190)
                    .withEndAction(() -> hint.setVisibility(GONE)).start();
            else hint.setVisibility(GONE);
        };
        hint.setBackground(Glass.panel(ctx, 15));
        hint.setPadding(Glass.dp(ctx, 11), Glass.dp(ctx, 7), Glass.dp(ctx, 11), Glass.dp(ctx, 7));
        tips.addView(hint, new LinearLayout.LayoutParams(-2, -2));
        frameControls = new LinearLayout(ctx);
        frameControls.setGravity(Gravity.CENTER);
        frameControls.setBackground(Glass.panel(ctx, 24));
        frameBack = Glass.control(ctx, "‹ 上一帧");
        frameForward = Glass.control(ctx, "下一帧 ›");
        frameBack.setOnClickListener(v -> stepVideo(-1));
        frameForward.setOnClickListener(v -> stepVideo(1));
        frameControls.addView(frameBack);
        frameControls.addView(frameForward);
        frameControls.setVisibility(GONE);
        LinearLayout.LayoutParams frameRow = new LinearLayout.LayoutParams(-2, -2);
        frameRow.bottomMargin = Glass.dp(ctx, 5);
        tips.addView(frameControls, frameRow);
        videoTransport = new LinearLayout(ctx);
        videoTransport.setGravity(Gravity.CENTER_VERTICAL);
        videoTransport.setVisibility(GONE);
        videoAction = Glass.control(ctx, "播放");
        videoAction.setOnClickListener(v -> toggleVideo());
        videoTransport.addView(videoAction);
        seek = new SeekBar(ctx);
        seek.setContentDescription("视频播放进度");
        seek.setVisibility(GONE);
        videoTransport.addView(seek, new LinearLayout.LayoutParams(Glass.dp(ctx, 116), -2));
        videoFullscreen = Glass.control(ctx, "全屏");
        videoFullscreen.setOnClickListener(v -> {
            if (!busy && touch.isEnabled() && shown != null && shown.video)
                setFullScreen(!fullScreen);
        });
        videoTransport.addView(videoFullscreen);
        videoTransport.setBackground(Glass.panel(ctx, 24));
        tips.addView(videoTransport, new LinearLayout.LayoutParams(-2, -2));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { seeking = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                clearVideoFrame(false);
                if (video != null) video.seekTo(bar.getProgress());
                seeking = false;
                syncTransport();
            }
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {}
        });
        batchAction = Glass.control(ctx, "");
        batchAction.setVisibility(GONE);
        batchAction.setOnClickListener(v -> { if (!busy && touch.isEnabled()) listener.openBatch(); });
        tips.addView(batchAction, new LinearLayout.LayoutParams(-2, -2));
        LayoutParams tip = corner(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        addView(tips, tip);
        speedHud = Glass.control(ctx, VideoSpeed.label(VideoSpeed.NORMAL));
        speedHud.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        speedHud.setVisibility(GONE);
        addView(speedHud, corner(Gravity.CENTER));
        hideSpeed = () -> speedHud.setVisibility(GONE);
        armSpeed = () -> {
            if (!fullScreen || shown == null || !shown.video || velocity == null
                    || multi || moved || busy || !touch.isEnabled()) return;
            speedDragging = true;
            speedAtHold = speedStep;
            speedOriginY = lastY;
            speedHud.setText(VideoSpeed.label(speedStep));
            speedHud.setVisibility(VISIBLE);
            removeCallbacks(hideSpeed);
        };
        scale = new ScaleGestureDetector(ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScaleBegin(ScaleGestureDetector detector) { return true; }
            @Override public boolean onScale(ScaleGestureDetector detector) {
                zoom = Math.max(0.55f, Math.min(1f, zoom * detector.getScaleFactor()));
                if (fullScreen && !pinchReveal && zoom < .985f) {
                    pinchReveal = true;
                    listener.pinchBackdrop(true);
                }
                scheduleTransform();
                return true;
            }
        });
        scale.setQuickScaleEnabled(false);
    }

    private static void action(AccessibilityNodeInfo info, int id, String name) {
        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(id, name));
    }

    void setControlInsets(Insets safe, boolean immersive) {
        // Only floating controls respect these insets; the photo stage stays edge to edge.
        int top = immersive ? 0 : safe.top;
        int bottom = immersive ? 0 : safe.bottom;
        setControlMargin(back, top, 0);
        setControlMargin(date, top, 0);
        setControlMargin(tips, 0, fullScreen ? safe.bottom : bottom);
        LayoutParams p = (LayoutParams) tips.getLayoutParams();
        int sides = Glass.dp(getContext(), 12) + (fullScreen ? Math.max(safe.left, safe.right) : 0);
        if (p.leftMargin != sides || p.rightMargin != sides) {
            p.leftMargin = p.rightMargin = sides;
            tips.setLayoutParams(p);
        }
        layoutMotionAction(top, safe);
    }

    private void layoutMotionAction(int cardTop, Insets safe) {
        LayoutParams p = (LayoutParams) motionAction.getLayoutParams();
        int pad = Glass.dp(getContext(), 12);
        int gravity = Gravity.CENTER_HORIZONTAL | (fullScreen ? Gravity.BOTTOM : Gravity.TOP);
        int top = pad + (fullScreen ? 0 : cardTop + Glass.dp(getContext(), 46));
        int bottom = pad + (fullScreen ? safe.bottom : 0);
        // Symmetric horizontal margins keep the control centered and clear side cutouts in landscape.
        int side = pad + (fullScreen ? Math.max(safe.left, safe.right) : 0);
        if (p.gravity == gravity && p.topMargin == top && p.bottomMargin == bottom
                && p.leftMargin == side && p.rightMargin == side) return;
        p.gravity = gravity;
        p.setMargins(side, top, side, bottom);
        motionAction.setLayoutParams(p);
    }

    private void setControlMargin(View control, int top, int bottom) {
        LayoutParams p = (LayoutParams) control.getLayoutParams();
        int pad = Glass.dp(getContext(), 12);
        if (p.topMargin == pad + top && p.bottomMargin == pad + bottom) return;
        p.topMargin = pad + top;
        p.bottomMargin = pad + bottom;
        control.setLayoutParams(p);
    }

    private LayoutParams corner(int gravity) {
        LayoutParams p = new LayoutParams(-2, -2, gravity);
        int m = Glass.dp(getContext(), 12);
        p.setMargins(m, m, m, m);
        return p;
    }

    private final class Card extends FrameLayout {
        final ImageView image;
        Card() {
            super(GalleryViewer.this.getContext());
            setClipChildren(true);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            image = new ImageView(getContext());
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            addView(image, new LayoutParams(-1, -1));
            setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, getWidth(), getHeight(),
                            fullScreen ? 0f : Glass.dp(getContext(), 30));
                }
            });
            setClipToOutline(true);
        }
        void style() {
            int inset = fullScreen ? 0 : Glass.dp(getContext(), 12);
            int bars = fullScreen ? 0 : Math.min(Glass.dp(getContext(), 82), getMeasuredInset());
            LayoutParams params = new LayoutParams(-1, -1);
            params.setMargins(inset, bars, inset, bars);
            setLayoutParams(params);
            if (fullScreen) {
                setBackgroundColor(Color.BLACK);
                setForeground(null);
            } else {
                GradientDrawable cardBorder = new GradientDrawable();
                cardBorder.setColor(Color.TRANSPARENT);
                cardBorder.setCornerRadius(Glass.dp(getContext(), 30));
                cardBorder.setStroke(Glass.dp(getContext(), 1), 0x8ce1f2ff);
                setBackgroundColor(0xb9151f29);
                setForeground(cardBorder);
            }
            invalidateOutline();
        }
    }

    private int getMeasuredInset() {
        int height = getHeight() > 0 ? getHeight() : getResources().getDisplayMetrics().heightPixels;
        return Math.max(0, (height - Glass.dp(getContext(), 190)) / 3);
    }

    private Card card() {
        Card card = new Card();
        stage.addView(card, new LayoutParams(-1, -1));
        card.style();
        return card;
    }

    void open() {
        if (fullScreen) setFullScreen(false);
        lastGridReveal = Float.NaN;
        bind();
        multi = pinchReveal = false;
        animateClose = false;
        if (!hintShown) {
            hintShown = true;
            postDelayed(hideHint, 4200);
        }
        zoom = .93f;
        paintTransform();
        glide(0, 0, 1f, 0f, 175, Flight.ENTRY, null);
    }

    void bind() {
        MediaLibrary.Item item = listener.around(0);
        if (shown == null || item == null || !shown.key.equals(item.key)) {
            stopPlayback();
            speedStep = VideoSpeed.NORMAL;
            speedTouched = false;
            detachAnimation();
            clearMotionSelection();
        }
        shown = item;
        animatedLoader.show(item);
        motionPhotos.show(item);
        syncViewerControls();
        if (item == null) return;
        MediaLibrary.Item previous = listener.around(-1), next = listener.around(1);
        hasBefore = previous != null;
        hasAfter = next != null;
        MediaLibrary.Item candidate = listener.nextAfterMark();
        risingReady = candidate != null;
        normaliseSlots();
        int raster = pagePixels();
        // Always prioritise the center, then the shared right/incoming image.
        loader.load(current.image, item, raster, false);
        loader.load(after.image, next, raster, false);
        loader.load(rising.image, candidate, raster, false);
        loader.load(before.image, previous, raster, false);
        date.setText(item.day.format(GalleryGrid.HEADER));
        bindLongPhoto();
        paintTransform();
    }

    private int pagePixels() {
        return Math.max(getResources().getDisplayMetrics().widthPixels,
                getResources().getDisplayMetrics().heightPixels);
    }

    private void bindLongPhoto() {
        if (fullScreen && shown != null && !shown.video && animation == null && motionPlayer == null)
            longPhoto.show(shown.uri);
        else longPhoto.clear();
    }

    private void showMotionAction(String key, MotionPhotoMetadata.Clip clip) {
        if (getVisibility() != VISIBLE || shown == null || !key.equals(shown.key)
                || shown.video || animation != null) return;
        motionClip = clip;
        motionAction.setVisibility(VISIBLE);
    }

    private void playMotionPhoto() {
        if (busy || !touch.isEnabled() || shown == null || motionClip == null || !hasWindowFocus()) return;
        if (motionPlayer != null) {
            stopMotionPhoto();
            return;
        }
        MotionPhotoPlayer player = new MotionPhotoPlayer(getContext(), shown.uri, motionClip, (ended, error) -> {
            if (ended != motionPlayer) return;
            stopMotionPhoto();
            if (error && hasWindowFocus()) {
                android.widget.Toast.makeText(getContext(), "此实况无法播放，仍可查看照片",
                        android.widget.Toast.LENGTH_SHORT).show();
            }
        });
        ExitDiagnostics.step("播放实况照片");
        motionPlayer = player;
        current.addView(player, new LayoutParams(-1, -1, Gravity.CENTER));
        motionAction.setText("■ 停止");
        motionAction.setContentDescription("停止实况播放");
        bindLongPhoto();
        paintTransform();
    }

    private void stopMotionPhoto() {
        MotionPhotoPlayer player = motionPlayer;
        if (player == null) return;
        motionPlayer = null;
        player.close();
        if (player.getParent() instanceof FrameLayout) ((FrameLayout) player.getParent()).removeView(player);
        motionAction.setText("▶ 实况");
        motionAction.setContentDescription("播放实况照片");
        bindLongPhoto();
        paintTransform();
    }

    private void clearMotionSelection() {
        stopMotionPhoto();
        motionClip = null;
        motionAction.setVisibility(GONE);
    }

    private void showAnimation(String key, AnimatedImageDrawable next) {
        if (getVisibility() != VISIBLE || shown == null || !key.equals(shown.key)) return;
        detachAnimation();
        animation = next;
        animationCard = current;
        animationImage.setImageDrawable(next);
        current.addView(animationImage, new LayoutParams(-1, -1));
        current.image.setVisibility(INVISIBLE);
        touch.setContentDescription("动图，点按切换全屏");
        bindLongPhoto();
        paintTransform();
        syncAnimationPlayback();
    }

    private void detachAnimation() {
        if (animation == null) return;
        try { animation.stop(); } catch (RuntimeException ignored) {}
        animationPlaying = false;
        animation = null;
        animationImage.setImageDrawable(null);
        if (animationCard != null) {
            animationCard.removeView(animationImage);
            animationCard.image.setVisibility(VISIBLE);
            animationCard = null;
        }
    }

    private void syncAnimationPlayback() {
        if (animation == null) return;
        boolean play = isShown() && isAttachedToWindow() && getWindowVisibility() == VISIBLE
                && hasWindowFocus() && touch.isEnabled() && !busy && velocity == null;
        if (play == animationPlaying) return;
        animationPlaying = play;
        try {
            if (play) animation.start();
            else animation.stop();
        } catch (RuntimeException | OutOfMemoryError unsupported) {
            detachAnimation();
            bindLongPhoto();
            paintTransform();
        }
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (animatedLoader == null) return; // FrameLayout construction can dispatch visibility.
        if (changedView == this && visibility == GONE) {
            animatedLoader.show(null);
            detachAnimation();
            if (motionPhotos != null && motionAction != null) {
                motionPhotos.show(null);
                clearMotionSelection();
            }
        } else syncAnimationPlayback();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != VISIBLE) stopMotionPhoto();
        syncAnimationPlayback();
    }

    boolean isFullscreen() { return fullScreen; }

    private void setFullScreen(boolean full) {
        if (fullScreen == full) return;
        if (!full) {
            endSpeedGesture();
            clearVideoFrame(true);
        }
        fullScreen = full;
        back.setVisibility(full ? GONE : VISIBLE);
        date.setVisibility(full ? GONE : VISIBLE);
        syncViewerControls();
        for (Card c : new Card[]{ before, after, rising, current }) c.style();
        bindLongPhoto();
        listener.fullScreenChanged(full);
        if (full && !speedHintShown && shown != null && shown.video) {
            speedHintShown = true;
            speedHud.setText("长按画面后，上拖加速、下拖减速");
            speedHud.setVisibility(VISIBLE);
            removeCallbacks(hideSpeed);
            postDelayed(hideSpeed, 2200L);
        }
        paintTransform();
    }

    private void syncViewerControls() {
        boolean videoItem = shown != null && shown.video;
        tips.setVisibility(!fullScreen || videoItem ? VISIBLE : GONE);
        videoTransport.setVisibility(videoItem ? VISIBLE : GONE);
        hint.setText(videoItem ? "点视频播放 · 捏合返回" : "上划标记 · 点按全屏 · 捏合返回");
        hint.setVisibility(fullScreen || hintDismissed ? GONE : VISIBLE);
        batchAction.setVisibility(!fullScreen && batchAvailable ? VISIBLE : GONE);
        videoFullscreen.setText(fullScreen ? "退出全屏" : "全屏");
        videoFullscreen.setContentDescription(fullScreen ? "退出视频全屏" : "全屏查看视频");
        syncTransport();
        touch.setContentDescription(videoItem ? (fullScreen ? "全屏视频，点按播放或暂停，长按后上下调速" : "视频，点按播放或暂停") : animation != null ? "动图，点按切换全屏"
                : fullScreen ? "全屏照片，点按返回卡片" : "照片，点按全屏");
    }

    void updateBatch(int count, boolean currentMarked, boolean enabled) {
        String badge = currentMarked ? "已标记  ·  待清理 " + count : "待清理 " + count;
        if (!badge.contentEquals(batchAction.getText())) batchAction.setText(badge);
        batchAvailable = count > 0;
        batchAction.setVisibility(!fullScreen && batchAvailable ? VISIBLE : GONE);
        batchAction.setEnabled(enabled);
    }

    boolean inMotion() { return busy || velocity != null; }

    void setBlocked(boolean blocked) {
        touch.setEnabled(!blocked);
        if (blocked) {
            if (velocity != null) cancelContact();
            stopMotionPhoto();
        }
        syncAnimationPlayback();
    }

    private void cancelContact() {
        endSpeedGesture();
        if (pendingTransform) removeCallbacks(transformFrame);
        pendingTransform = false;
        if (velocity != null) {
            velocity.recycle();
            velocity = null;
        }
        if (pinchReveal) listener.pinchBackdrop(false);
        pinchReveal = multi = false;
        pointerId = -1;
        axis = ViewerMotion.Direction.NONE;
        shiftX = shiftY = markPull = 0f;
        zoom = 1f;
        paintTransform();
        syncAnimationPlayback();
    }

    private void scheduleTransform() {
        if (pendingTransform) return;
        pendingTransform = true;
        postOnAnimation(transformFrame);
    }

    private void flushTransform() {
        if (pendingTransform) {
            removeCallbacks(transformFrame);
            pendingTransform = false;
            paintTransform();
        }
    }

    private boolean takeMotionForGrab() {
        if (!busy || motion == null) return true;
        if (flight == Flight.CLOSE || (flight == Flight.REST && multi)) return false;
        if (flight == Flight.REST) {
            // Inherited from the old deck: re-grab a springing card exactly where it is.
            motion.cancel();
        } else {
            // An accepted page or mark is final. Finish its one callback and bind the
            // incoming item before accepting another gesture; never queue to the old item.
            motion.end();
        }
        return !busy && getVisibility() == VISIBLE && touch.isEnabled();
    }

    private boolean gesture(MotionEvent ev) {
        if (!touch.isEnabled()) return true;
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            try {
                if (!takeMotionForGrab()) return true;
            } catch (RuntimeException failed) {
                // 拖动起点重建失败时不要让整页崩掉，回到静止态继续用
                ExitDiagnostics.recover(failed);
                return true;
            }
            ExitDiagnostics.step("拖动照片卡片");
            pointerId = ev.getPointerId(0);
            downX = ev.getRawX();
            downY = lastY = ev.getRawY();
            localGrabX = ev.getX();
            localGrabY = ev.getY();
            atGrabX = shiftX;
            atGrabY = shiftY;
            grabbedAt = ev.getEventTime();
            lastVy = 0;
            deck.reset();
            axis = ViewerMotion.Direction.NONE;
            panning = multi = moved = pinchReveal = hadMoveSample = false;
            longPhoto.stopPan();
            if (velocity != null) velocity.recycle();
            velocity = VelocityTracker.obtain();
            syncAnimationPlayback();
            velocity.addMovement(ev);
            scale.onTouchEvent(ev);
            if (fullScreen && shown != null && shown.video) {
                removeCallbacks(armSpeed);
                long delay = Math.max(0L, grabbedAt + ViewConfiguration.getLongPressTimeout()
                        - SystemClock.uptimeMillis());
                postDelayed(armSpeed, delay);
            }
            return true;
        }
        if (busy || velocity == null) return true;
        if (speedDragging) {
            if (action == MotionEvent.ACTION_POINTER_DOWN) speedSuspended = true;
            if (action == MotionEvent.ACTION_MOVE && !speedSuspended && ev.getPointerCount() == 1
                    && ev.getPointerId(0) == pointerId) {
                setVideoSpeed(VideoSpeed.drag(speedAtHold, speedOriginY - ev.getRawY(), Glass.dp(getContext(), 48)));
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                final boolean wasUp = action == MotionEvent.ACTION_UP;
                // Give the scale detector the terminal event so the next touch starts cleanly.
                scale.onTouchEvent(ev);
                cancelContact();
                if (wasUp) {
                    speedHud.setText(VideoSpeed.label(speedStep));
                    speedHud.setVisibility(VISIBLE);
                    postDelayed(hideSpeed, 900L);
                }
            }
            return true;
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_CANCEL || (action == MotionEvent.ACTION_MOVE
                && Math.max(Math.abs(ev.getRawX() - downX), Math.abs(ev.getRawY() - downY)) > slop)) {
            removeCallbacks(armSpeed);
        }
        velocity.addMovement(ev);
        if (action == MotionEvent.ACTION_POINTER_DOWN && !multi) {
            multi = true;
            stopPlayback();
            longPhoto.stopPan();
            shiftX = shiftY = markPull = 0f;
            axis = ViewerMotion.Direction.NONE;
            scheduleTransform();
        }
        scale.onTouchEvent(ev);
        if (action == MotionEvent.ACTION_MOVE && !multi && ev.getPointerCount() == 1
                && ev.getPointerId(0) == pointerId) {
            hadMoveSample = true;
            dragAt(ev.getRawX(), ev.getRawY());
        }
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
            int releasedPointer = pointerId;
            pointerId = -1;
            boolean up = action == MotionEvent.ACTION_UP;
            float rawX = ev.getRawX(), rawY = ev.getRawY();
            float dx = rawX - downX, dy = rawY - downY;
            if (up && !multi && ev.getPointerId(0) == releasedPointer) dragAt(rawX, rawY);
            flushTransform();
            velocity.computeCurrentVelocity(1000, maxFlick);
            float vx = ViewerMotion.releaseVelocity(velocity.getXVelocity(releasedPointer),
                    dx, ev.getEventTime() - grabbedAt, hadMoveSample);
            float vy = ViewerMotion.releaseVelocity(velocity.getYVelocity(releasedPointer),
                    dy, ev.getEventTime() - grabbedAt, hadMoveSample);
            velocity.recycle();
            velocity = null;
            ViewerMotion.Direction released = ViewerMotion.commitDirection(dx, dy, vx, vy,
                    swipeDistance, flickDistance, minFlick);
            if (up && multi && GalleryLogic.pinchReturns(zoom)) {
                closeToGrid();
            } else if (up && !multi && panning) {
                longPhoto.fling(-vy);
            } else if (up && !multi && isHorizontal(released) && (!fullScreen || isHorizontal(axis) || !hadMoveSample)
                    && page(released == ViewerMotion.Direction.LEFT ? 1 : -1, vx)) {
                // The accepted target and its slide both use the point of release.
            } else if (up && !multi && !fullScreen && released == ViewerMotion.Direction.UP) {
                lastVy = vy;
                listener.trash();
                if (!busy) settleDeck();
            } else if (up && !multi && !moved && Math.max(Math.abs(dx), Math.abs(dy)) <= slop
                    && Math.max(Math.abs(atGrabX), Math.abs(atGrabY)) < slop) {
                shiftX = shiftY = markPull = 0f;
                paintTransform();
                if (fullScreen || (photoHit(localGrabX, localGrabY) && photoHit(ev.getX(), ev.getY()))) {
                    touch.performClick();
                }
            } else {
                settleDeck();
            }
            syncAnimationPlayback();
        }
        return true;
    }

    private void dragAt(float rawX, float rawY) {
        float dx = rawX - downX, dy = rawY - downY;
        float previousY = lastY;
        lastY = rawY;
        ViewerMotion.Direction cue = deck.update(dx, dy);
        if (!moved && Math.max(Math.abs(dx), Math.abs(dy)) > slop) {
            moved = true;
            stopPlayback();
        }
        if (fullScreen) {
            if (axis == ViewerMotion.Direction.NONE) axis = cue;
            if (isVertical(axis)) {
                panning |= longPhoto.pan(previousY - lastY);
                shiftX = shiftY = markPull = 0f;
            } else if (isHorizontal(axis)) {
                shiftX = horizontalShift(dx);
            }
        } else {
            // Exactly like 四叠清图: no axis lock, attenuation, or gain change at diagonals.
            // Relative motion drives previews and release classification, never the held card.
            shiftX = ViewerMotion.anchoredAxis(atGrabX, downX, rawX);
            shiftY = ViewerMotion.anchoredAxis(atGrabY, downY, rawY);
            axis = cue;
            markPull = ViewerMotion.markPull(dx, dy, getWidth(), getHeight(), slop);
        }
        paintActivePose();
        scheduleTransform();
    }

    private void settleDeck() {
        glide(0f, 0f, 1f, 0f, multi ? 190 : 175, Flight.REST, () -> {
            if (pinchReveal) listener.pinchBackdrop(false);
            pinchReveal = false;
            multi = false;
            axis = ViewerMotion.Direction.NONE;
            paintTransform();
        });
    }

    private boolean photoHit(float x, float y) {
        ImageView photo = animationCard == current && animation != null ? animationImage : current.image;
        Drawable d = photo.getDrawable();
        if (d == null || shown == null) return false;
        // The touch overlay covers the view, but the FIT_CENTER photo does not.
        // Presses are checked with the deck settled, with no scale or rotation applied.
        float left = stage.getLeft() + current.getLeft() + photo.getLeft() + photo.getPaddingLeft()
                - touch.getLeft();
        float top = stage.getTop() + current.getTop() + photo.getTop() + photo.getPaddingTop()
                - touch.getTop();
        return ViewerMotion.hitFitCenter(x - left, y - top,
                photo.getWidth() - photo.getPaddingLeft() - photo.getPaddingRight(),
                photo.getHeight() - photo.getPaddingTop() - photo.getPaddingBottom(),
                d.getIntrinsicWidth(), d.getIntrinsicHeight());
    }

    private static boolean isHorizontal(ViewerMotion.Direction cue) {
        return cue == ViewerMotion.Direction.LEFT || cue == ViewerMotion.Direction.RIGHT;
    }

    private static boolean isVertical(ViewerMotion.Direction cue) {
        return cue == ViewerMotion.Direction.UP || cue == ViewerMotion.Direction.DOWN;
    }

    private float horizontalShift(float dx) {
        int step = dx < 0 ? 1 : -1;
        float limit = getWidth() * 1.04f;
        float drag = ViewerMotion.clamp(dx, -limit, limit);
        return (step < 0 ? !hasBefore : !hasAfter) ? drag * .24f : drag;
    }

    private void resetSlot(Card card, boolean active) {
        card.setTranslationY(0f);
        card.setRotation(0f);
        card.setScaleX(1f);
        card.setScaleY(1f);
        card.setAlpha(1f);
        card.setZ(active ? 1f : 0f);
    }

    private void normaliseSlots() {
        resetSlot(before, false);
        resetSlot(after, false);
        resetSlot(rising, false);
        resetSlot(current, true);
    }

    private static void visible(View view, boolean shown) {
        int state = shown ? VISIBLE : INVISIBLE;
        if (view.getVisibility() != state) view.setVisibility(state);
    }

    private void paintTransform() {
        if (longPhoto == null || tint == null) return;
        float width = getWidth();
        boolean horizontal = !marking && isHorizontal(axis);
        visible(before, horizontal && axis == ViewerMotion.Direction.RIGHT && shiftX > 0 && hasBefore);
        visible(after, horizontal && axis == ViewerMotion.Direction.LEFT && shiftX < 0 && hasAfter);
        visible(rising, markPull > .01f && risingReady && (axis == ViewerMotion.Direction.UP || marking));
        before.setTranslationX(shiftX - width);
        after.setTranslationX(shiftX + width);
        rising.setTranslationX(ViewerMotion.markEntry(width) * (1f - markPull));
        rising.setAlpha(ViewerMotion.clamp(markPull * 2.4f, 0f, 1f));
        rising.setScaleX(.91f + .09f * markPull);
        rising.setScaleY(.91f + .09f * markPull);
        paintActivePose();
        // Keep the preview underneath any pending strips; remove it from the long-image
        // viewport once detailed pixels arrive, except when linking a horizontal gesture.
        boolean showLong = fullScreen && animation == null && !horizontal && longPhoto.active();
        visible(longPhoto, showLong);
        visible(current, !showLong || (!longPhoto.hasTiles() && !(current.image.getDrawable() instanceof BitmapDrawable)));
        stage.setScaleX(zoom);
        stage.setScaleY(zoom);
        stage.setAlpha(ViewerMotion.clamp(animateClose ? (zoom - .47f) / .53f
                : (zoom - .4f) / .6f, animateClose ? 0f : .46f, 1f));
        tint.setAlpha(fullScreen || (axis != ViewerMotion.Direction.UP && !marking)
                ? 0f : ViewerMotion.clamp(-shiftY / (density * 95f), 0f, 1f));
        if (getVisibility() == VISIBLE) {
            float reveal = (multi && (!fullScreen || pinchReveal)) || animateClose ? (1f - zoom) / .44f : 0f;
            float clamped = ViewerMotion.clamp(reveal, 0f, 1f);
            if (clamped != lastGridReveal) {
                lastGridReveal = clamped;
                listener.revealGrid(clamped);
            }
        }
    }

    private void paintActivePose() {
        current.setTranslationX(shiftX);
        current.setTranslationY(shiftY);
        current.setRotation(fullScreen ? 0f : ViewerMotion.fingerTilt(shiftX, tiltStep));
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        for (Card c : new Card[]{ before, after, rising, current }) c.style();
        paintTransform();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) {
            if (velocity != null) cancelContact();
            stopMotionPhoto();
        }
        syncAnimationPlayback();
    }

    private boolean page(int step) { return page(step, 0f); }

    private boolean page(int step, float vx) {
        if (busy || (step < 0 ? !hasBefore : !hasAfter)) return false;
        stopPlayback();
        axis = step > 0 ? ViewerMotion.Direction.LEFT : ViewerMotion.Direction.RIGHT;
        float end = -step * getWidth();
        float speed = vx * end > 0f ? vx : 0f;
        glide(end, 0f, 1f, 0f, ViewerMotion.flightDuration(Math.abs(end - shiftX), getWidth(), speed, density),
                Flight.PAGE, () -> {
            Card oldCenter = current;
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
            axis = ViewerMotion.Direction.NONE;
            listener.advance(step);
            bind();
        });
        return true;
    }

    void exitAnimated() {
        if (busy || !touch.isEnabled()) return;
        if (fullScreen) {
            multi = false;
            axis = ViewerMotion.Direction.NONE;
            setFullScreen(false);
        } else closeToGrid();
    }

    private void closeToGrid() {
        if (busy || !touch.isEnabled()) return;
        stopPlayback();
        if (fullScreen && !pinchReveal) {
            pinchReveal = true;
            listener.pinchBackdrop(true);
        }
        animateClose = true;
        glide(0f, 0f, .47f, 0f, 190, Flight.CLOSE, () -> {
            animateClose = multi = false;
            axis = ViewerMotion.Direction.NONE;
            setVisibility(GONE);
            if (pinchReveal) listener.pinchBackdrop(false);
            pinchReveal = false;
            if (fullScreen) setFullScreen(false);
            lastGridReveal = Float.NaN;
            listener.overview();
            zoom = 1f;
            paintTransform();
        });
    }

    void afterTrash(Runnable update) {
        stopPlayback();
        marking = true;
        MediaLibrary.Item candidate = listener.nextAfterMark();
        risingReady = candidate != null;
        loader.load(rising.image, candidate, pagePixels(), false);
        float end = -getHeight();
        float speed = lastVy < 0f ? lastVy : 0f;
        lastVy = 0f;
        glide(0f, end, 1f, candidate == null ? 0f : 1f,
                ViewerMotion.flightDuration(Math.abs(end - shiftY), getHeight(), speed, density),
                Flight.MARK, () -> {
            if (candidate != null) {
                Card oldCenter = current;
                current = rising;
                rising = oldCenter;
                current.setAlpha(1f);
                current.setScaleX(1f);
                current.setScaleY(1f);
                current.setTranslationX(0f);
            }
            shiftX = shiftY = markPull = 0f;
            marking = false;
            axis = ViewerMotion.Direction.NONE;
            update.run();
            bind();
        });
    }

    private void glide(float x, float y, float z, float incoming, int duration, Flight kind, Runnable done) {
        if (motion != null) motion.cancel();
        float sx = shiftX, sy = shiftY, sz = zoom, sm = markPull;
        busy = true;
        syncAnimationPlayback();
        flight = kind;
        motion = ValueAnimator.ofFloat(0f, 1f);
        motion.setInterpolator(ViewerMotion::softSettle);
        motion.setDuration(duration);
        motion.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            shiftX = sx + (x - sx) * f;
            shiftY = sy + (y - sy) * f;
            zoom = sz + (z - sz) * f;
            markPull = ViewerMotion.clamp(sm + (incoming - sm) * f, 0f, 1f);
            paintTransform();
        });
        motion.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(Animator a) {
                if (motion != a) return;
                motion = null;
                flight = null;
                busy = false;
                if (!cancelled && done != null) done.run();
                if (!cancelled) syncAnimationPlayback();
            }
        });
        motion.start();
    }

    private void endSpeedGesture() {
        removeCallbacks(armSpeed);
        removeCallbacks(hideSpeed);
        speedDragging = speedSuspended = false;
        speedHud.setVisibility(GONE);
    }

    private void setVideoSpeed(int next) {
        if (next == speedStep) return;
        speedStep = next;
        speedTouched = true;
        speedHud.setText(VideoSpeed.label(speedStep));
        applyVideoSpeed();
        syncTransport();
    }

    private void applyVideoSpeed() {
        MediaPlayer player = actualVideo;
        if (!speedTouched || player == null || video == null || !video.isPlaying()) return;
        try {
            PlaybackParams parameters = player.getPlaybackParams();
            if (parameters.getSpeed() != VideoSpeed.factor(speedStep))
                player.setPlaybackParams(parameters.setSpeed(VideoSpeed.factor(speedStep)));
        } catch (RuntimeException unavailable) {
            speedStep = VideoSpeed.NORMAL;
            speedTouched = false;
            speedHud.setText("此视频不支持调速");
        }
    }

    private void syncTransport() {
        if (video == null || actualVideo == null) {
            frameControls.setVisibility(GONE);
            videoAction.setText("播放");
            return;
        }
        boolean playing = video.isPlaying();
        String label = playing ? "暂停" : "播放";
        if (!label.contentEquals(videoAction.getText())) videoAction.setText(label);
        frameControls.setVisibility(fullScreen && !playing ? VISIBLE : GONE);
        frameBack.setEnabled(!framePending);
        frameForward.setEnabled(!framePending);
        if (!seeking && video.getDuration() > 0) {
            seek.setMax(video.getDuration());
            seek.setProgress(frameTimeUs >= 0 ? (int) Math.min(seek.getMax(), frameTimeUs / 1000L)
                    : video.getCurrentPosition());
        }
    }

    private void stepVideo(int direction) {
        if (busy || !touch.isEnabled() || framePending || !fullScreen || shown == null
                || !shown.video || actualVideo == null || video.isPlaying()) return;
        MediaLibrary.Item source = shown;
        VideoView player = video;
        boolean exactAnchor = frameTimeUs >= 0;
        long anchor = exactAnchor ? frameTimeUs : player.getCurrentPosition() * 1000L + 499L;
        framePending = true;
        syncTransport();
        ExitDiagnostics.step("视频逐帧");
        frameStepper.step(source.uri, anchor, direction, exactAnchor, (bitmap, timestampUs) -> {
            framePending = false;
            if (video != player || shown == null || !source.key.equals(shown.key)
                    || !fullScreen || player.isPlaying()) return;
            if (bitmap == null || timestampUs < 0L) {
                Toast.makeText(getContext(), "已到帧边界，或此视频暂不支持逐帧", Toast.LENGTH_SHORT).show();
            } else {
                frameTimeUs = timestampUs;
                videoFrame.setImageBitmap(bitmap);
                if (videoFrame.getParent() != current) {
                    if (videoFrame.getParent() instanceof FrameLayout)
                        ((FrameLayout) videoFrame.getParent()).removeView(videoFrame);
                    current.addView(videoFrame, new LayoutParams(-1, -1));
                }
            }
            syncTransport();
        });
    }

    private void clearVideoFrame(boolean reposition) {
        frameStepper.cancel();
        framePending = false;
        long timeUs = frameTimeUs;
        frameTimeUs = -1L;
        if (reposition && timeUs >= 0L && actualVideo != null) {
            try { actualVideo.seekTo((timeUs + 500L) / 1000L, MediaPlayer.SEEK_CLOSEST); }
            catch (RuntimeException ignored) {}
        }
        if (videoFrame.getParent() instanceof FrameLayout)
            ((FrameLayout) videoFrame.getParent()).removeView(videoFrame);
        videoFrame.setImageDrawable(null);
    }

    private void toggleVideo() {
        if (busy || !touch.isEnabled() || shown == null || !shown.video) return;
        if (video != null) {
            if (actualVideo == null) return;
            if (video.isPlaying()) video.pause();
            else {
                boolean fromFrame = frameTimeUs >= 0;
                clearVideoFrame(true);
                if (!fromFrame && video.getDuration() > 0
                        && video.getCurrentPosition() >= video.getDuration() - 50) video.seekTo(0);
                video.start();
                applyVideoSpeed();
            }
            syncTransport();
            return;
        }
        VideoView player = new VideoView(getContext());
        video = player;
        current.addView(player, new LayoutParams(-1, -1, Gravity.CENTER));
        player.setOnPreparedListener(mp -> {
            if (video != player) return;
            actualVideo = mp;
            seek.setVisibility(VISIBLE);
            seek.setMax(player.getDuration());
            post(() -> { if (video == player) { applyVideoSpeed(); syncTransport(); } });
        });
        player.setOnCompletionListener(mp -> { if (video == player) syncTransport(); });
        player.setOnErrorListener((mp, what, extra) -> {
            if (video != player) return true;
            stopPlayback();
            Toast.makeText(getContext(), "无法播放此视频", Toast.LENGTH_SHORT).show();
            return true;
        });
        video.setVideoURI(shown.uri);
        video.start();
        post(syncPlayback);
    }

    void stopPlayback() {
        stopMotionPhoto();
        clearVideoFrame(false);
        VideoView player = video;
        if (player == null) return;
        video = null;
        actualVideo = null;
        removeCallbacks(syncPlayback);
        player.setOnPreparedListener(null);
        player.setOnCompletionListener(null);
        player.setOnErrorListener(null);
        try { player.stopPlayback(); } catch (IllegalStateException ignored) { }
        if (player.getParent() instanceof FrameLayout) ((FrameLayout) player.getParent()).removeView(player);
        seek.setVisibility(GONE);
        seeking = false;
        syncTransport();
    }

    void release() {
        stopPlayback();
        removeCallbacks(hideHint);
        if (motion != null) motion.cancel();
        cancelContact();
        longPhoto.release();
        frameStepper.close();
        animatedLoader.close();
        motionPhotos.close();
        detachAnimation();
    }
}
