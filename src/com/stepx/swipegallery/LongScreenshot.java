package com.stepx.swipegallery;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.LruCache;
import android.view.View;
import android.widget.OverScroller;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Only decode visible full-width strips. The pager's existing preview stays below while a strip is pending. */
@SuppressWarnings("deprecation")
final class LongScreenshot extends View {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor io = new ThreadPoolExecutor(1, 1, 15, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(12), new ThreadPoolExecutor.AbortPolicy());
    private final Set<Integer> pending = new HashSet<>();
    private final Paint filter = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF dest = new RectF();
    private final OverScroller flinger;
    private final ContentResolver resolver;
    private final LruCache<Integer, Bitmap> tiles = new LruCache<Integer, Bitmap>(6 * 1024 * 1024) {
        @Override protected int sizeOf(Integer key, Bitmap b) { return b.getAllocationByteCount(); }
    };
    private Uri uri;
    private int generation, imageW, imageH, tileHeight, sample;
    private float offset;
    private boolean firstDraw, available, released;
    private final Runnable stateChanged;
    private final Supplier<Bitmap> preview;

    LongScreenshot(Context ctx, Runnable stateChanged, Supplier<Bitmap> preview) {
        super(ctx);
        resolver = ctx.getContentResolver();
        this.stateChanged = stateChanged;
        this.preview = preview;
        flinger = new OverScroller(ctx);
        io.allowCoreThreadTimeOut(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    boolean active() { return available; }
    boolean hasTiles() { return firstDraw; }

    void show(Uri item) {
        if (released || item.equals(uri)) return;
        if (uri != null) clear();
        uri = item;
        inspect();
    }

    void clear() {
        if (uri == null && !available) return;
        generation++;
        uri = null;
        available = false;
        firstDraw = false;
        offset = 0;
        imageW = imageH = 0;
        pending.clear();
        tiles.evictAll();
        io.getQueue().clear();
        stopPan();
        invalidate();
    }

    private void inspect() {
        if (released || uri == null || getWidth() == 0 || getHeight() == 0) return;
        int request = ++generation;
        Uri target = uri;
        submit(() -> {
            int width = 0, height = 0;
            try (ParcelFileDescriptor file = resolver.openFileDescriptor(target, "r")) {
                if (file != null) {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeFileDescriptor(file.getFileDescriptor(), null, o);
                    width = o.outWidth; height = o.outHeight;
                }
            } catch (Exception | OutOfMemoryError ignored) {}
            final int w = width, h = height;
            main.post(() -> {
                if (request != generation) return;
                available = w <= 1_000_000 && h <= 1_000_000
                        && ViewerMotion.isLongPhoto(w, h, getWidth(), getHeight());
                if (available) {
                    imageW = w; imageH = h;
                    sample = ViewerMotion.tileSample(w, getWidth());
                    tileHeight = Math.max(1, (int) Math.min(h,
                            Math.max(128, w * 500L / Math.max(1, getWidth()))));
                }
                stateChanged.run();
                invalidate();
            });
        });
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        if (uri != null && (w != oldW || h != oldH)) {
            Uri old = uri;
            clear();
            show(old);
        }
    }

    boolean pan(float change) {
        if (!available) return false;
        offset = ViewerMotion.clamp(offset + change, 0, ViewerMotion.maxPan(imageW, imageH, getWidth(), getHeight()));
        invalidate();
        return true;
    }

    void stopPan() { if (!flinger.isFinished()) flinger.abortAnimation(); }

    void fling(float velocity) {
        if (!available) return;
        int edge = Math.round(ViewerMotion.maxPan(imageW, imageH, getWidth(), getHeight()));
        flinger.fling(0, Math.round(offset), 0, (int) velocity, 0, 0, 0, edge);
        postInvalidateOnAnimation();
    }

    @Override public void computeScroll() {
        if (flinger.computeScrollOffset()) {
            offset = flinger.getCurrY();
            postInvalidateOnAnimation();
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        if (released || !available || getWidth() == 0) return;
        float scale = getWidth() / (float) imageW;
        Bitmap placeholder = preview.get();
        if (placeholder != null) {
            dest.set(0f, -offset, getWidth(), imageH * scale - offset);
            canvas.drawBitmap(placeholder, null, dest, filter);
        }
        int first = Math.max(0, (int) (offset / scale / tileHeight));
        int last = Math.min((imageH - 1) / tileHeight, (int) ((offset + getHeight()) / scale / tileHeight));
        for (int i = first; i <= last; i++) {
            Bitmap b = tiles.get(i);
            if (b == null) { requestTile(i); continue; }
            int top = i * tileHeight;
            dest.set(0f, top * scale - offset, getWidth(),
                    Math.min(imageH, top + tileHeight) * scale - offset + .5f);
            canvas.drawBitmap(b, null, dest, filter);
        }
    }

    private void requestTile(int index) {
        if (pending.contains(index) || uri == null || pending.size() >= 8) return;
        int request = generation;
        Uri target = uri;
        int top = index * tileHeight;
        Rect region = new Rect(0, top, imageW, Math.min(imageH, top + tileHeight));
        int downsample = ViewerMotion.boundedTileSample(region.width(), region.height(), sample, 625_000);
        pending.add(index);
        boolean accepted = submit(() -> {
            Bitmap bitmap = null;
            try {
                bitmap = readTile(target, region, downsample);
            } catch (OutOfMemoryError exhausted) {
                tiles.evictAll();
                try { bitmap = readTile(target, region, downsample * 2); }
                catch (Exception | OutOfMemoryError ignored) {}
            } catch (Exception ignored) { }
            Bitmap ready = bitmap;
            main.post(() -> {
                if (request != generation) return;
                pending.remove(index);
                if (ready != null) {
                    tiles.put(index, ready);
                    if (!firstDraw) {
                        firstDraw = true;
                        stateChanged.run();
                    }
                    invalidate();
                } else {
                    available = false;
                    firstDraw = false;
                    stateChanged.run();
                    invalidate();
                }
            });
        });
        if (!accepted) pending.remove(index);
    }

    private Bitmap readTile(Uri target, Rect region, int downsample) throws Exception {
        try (ParcelFileDescriptor file = resolver.openFileDescriptor(target, "r")) {
            if (file == null) return null;
            BitmapRegionDecoder reader = BitmapRegionDecoder.newInstance(file.getFileDescriptor(), false);
            if (reader == null) return null;
            try {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = downsample;
                return reader.decodeRegion(region, options);
            } finally { reader.recycle(); }
        }
    }

    private boolean submit(Runnable work) {
        if (released) return false;
        try {
            io.execute(work);
            return true;
        } catch (RejectedExecutionException busyOrClosed) { return false; }
    }

    void release() {
        clear();
        released = true;
        io.shutdownNow();
        main.removeCallbacksAndMessages(null);
    }
}
