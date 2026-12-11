package com.stepx.swipegallery;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Surface;
import android.view.TextureView;

/** Native playback of the validated descriptor range; never copy/extract the clip to storage. */
final class MotionPhotoPlayer extends TextureView implements TextureView.SurfaceTextureListener {
    interface End { void ended(MotionPhotoPlayer source, boolean error); }
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("SwipeGallery-MotionPhoto");
    private final Handler io;
    private final Uri uri;
    private final MotionPhotoMetadata.Clip clip;
    private final End callback;
    private volatile boolean closed;
    private MediaPlayer player; // Playback thread only.
    private Surface surface; // Playback thread only.
    private final Runnable startupTimeout = () -> finish(true);
    private int videoW, videoH; // Main thread only.

    MotionPhotoPlayer(Context ctx, Uri uri, MotionPhotoMetadata.Clip clip, End callback) {
        super(ctx);
        this.uri = uri;
        this.clip = clip;
        this.callback = callback;
        setOpaque(false);
        // Still almost covers the view, but keep a drawable TextureView layer so it can create its Surface.
        setAlpha(.01f);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        thread.start();
        io = new Handler(thread.getLooper());
        setSurfaceTextureListener(this);
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
        if (closed) return;
        Surface next = new Surface(texture);
        if (!io.post(() -> prepare(next))) next.release();
    }

    private void prepare(Surface next) {
        if (closed) { next.release(); return; }
        dropPlayer();
        surface = next;
        try (AssetFileDescriptor asset = getContext().getContentResolver().openAssetFileDescriptor(uri, "r")) {
            if (asset == null) { finish(true); return; }
            long base = asset.getStartOffset(), length = asset.getLength();
            if (base < 0 || base > Long.MAX_VALUE - clip.offset
                    || (length >= 0 && (clip.offset > length || clip.length > length - clip.offset))) {
                finish(true); return;
            }
            MediaPlayer nativePlayer = new MediaPlayer();
            player = nativePlayer;
            nativePlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());
            nativePlayer.setDataSource(asset.getFileDescriptor(), base + clip.offset, clip.length);
            nativePlayer.setSurface(surface);
            nativePlayer.setOnVideoSizeChangedListener((p, w, h) -> ui.post(() -> {
                if (!closed) { videoW = w; videoH = h; requestLayout(); }
            }));
            nativePlayer.setOnInfoListener((p, what, extra) -> {
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    io.removeCallbacks(startupTimeout);
                    ui.post(this::showFirstFrame);
                }
                return false;
            });
            nativePlayer.setOnPreparedListener(p -> {
                if (closed || player != p) return;
                try {
                    if (p.getVideoWidth() <= 0 || p.getVideoHeight() <= 0) { finish(true); return; }
                    p.start(); // The still already represents clip.presentationUs; play the clip from the start.
                } catch (RuntimeException invalid) { finish(true); }
            });
            nativePlayer.setOnCompletionListener(p -> finish(false));
            nativePlayer.setOnErrorListener((p, what, extra) -> { finish(true); return true; });
            nativePlayer.prepareAsync();
            io.postDelayed(startupTimeout, 8000L);
        } catch (Exception | OutOfMemoryError unavailable) { finish(true); }
    }

    private void finish(boolean error) {
        dropPlayer();
        ui.post(() -> { if (!closed) callback.ended(this, error); });
    }

    private void dropPlayer() {
        io.removeCallbacks(startupTimeout);
        if (player != null) {
            MediaPlayer old = player;
            player = null;
            try { old.release(); } catch (RuntimeException ignored) {}
        }
        if (surface != null) { surface.release(); surface = null; }
    }

    void close() {
        if (closed) return;
        closed = true;
        setSurfaceTextureListener(null);
        ui.removeCallbacksAndMessages(null);
        io.post(this::dropPlayer);
        thread.quitSafely();
    }

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        if (!closed) io.post(() -> finish(false));
        return true;
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {}
    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) { showFirstFrame(); }

    private void showFirstFrame() {
        if (!closed && getAlpha() < 1f) {
            io.removeCallbacks(startupTimeout);
            setAlpha(1f);
        }
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        super.onMeasure(widthSpec, heightSpec);
        if (videoW <= 0 || videoH <= 0) return;
        int w = getMeasuredWidth(), h = getMeasuredHeight();
        float fit = Math.min(w / (float) videoW, h / (float) videoH);
        setMeasuredDimension(Math.max(1, Math.round(videoW * fit)), Math.max(1, Math.round(videoH * fit)));
    }
}
