package com.stepx.swipegallery;

import android.content.ContentResolver;
import android.content.res.AssetFileDescriptor;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Size;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Decode only the currently selected animation, leaving archived cards and the grid static. */
final class AnimatedPhotoLoader {
    interface Result { void ready(String key, AnimatedImageDrawable animation); }

    private static final int MAX_EDGE = 1280;
    private static final int MAX_PIXELS = 590_000;
    private static final long MAX_INPUT = 48L * 1024 * 1024;
    private static final RejectedImage SKIP = new RejectedImage();

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 12L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1));
    private final ContentResolver resolver;
    private final Result observer;
    private volatile int generation;
    private String key;
    private boolean released;

    AnimatedPhotoLoader(ContentResolver resolver, Result observer) {
        this.resolver = resolver;
        this.observer = observer;
        worker.allowCoreThreadTimeOut(true);
    }

    void show(MediaLibrary.Item item) {
        if (released) return;
        String newKey = item == null || item.video ? null : item.key;
        if (newKey == null ? key == null : newKey.equals(key)) return;
        key = newKey;
        int request = ++generation;
        worker.getQueue().clear();
        main.removeCallbacksAndMessages(null);
        if (newKey == null) return;
        try {
            worker.execute(() -> {
                if (request != generation) return;
                AnimatedImageDrawable animation = decode(item.uri, request);
                if (animation == null || request != generation) return;
                main.post(() -> {
                    if (!released && request == generation) observer.ready(newKey, animation);
                });
            });
        } catch (RejectedExecutionException ignored) {
            // Lifecycle may have closed the worker; the already-loaded poster remains visible.
        }
    }

    private AnimatedImageDrawable decode(Uri uri, int request) {
        try {
            if (!candidate(resolver.getType(uri)) || request != generation) return null;
            try (AssetFileDescriptor file = resolver.openAssetFileDescriptor(uri, "r")) {
                if (file == null || file.getLength() <= 0 || file.getLength() > MAX_INPUT) return null;
            }
            if (request != generation) return null;
            Drawable drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(resolver, uri),
                    (decoder, info, source) -> {
                        if (!info.isAnimated() || request != generation) throw SKIP;
                        Size size = info.getSize();
                        int w = size.getWidth(), h = size.getHeight();
                        if (w <= 0 || h <= 0 || w > 32_768 || h > 32_768) throw SKIP;
                        float scale = ViewerMotion.decodeScale(w, h, MAX_EDGE, MAX_PIXELS);
                        decoder.setMemorySizePolicy(ImageDecoder.MEMORY_POLICY_LOW_RAM);
                        // 同静态图：避免硬件位图让系统控件扫描取像素时崩溃
                        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                        decoder.setTargetSize(Math.max(1, (int) (w * scale)), Math.max(1, (int) (h * scale)));
                    });
            return drawable instanceof AnimatedImageDrawable ? (AnimatedImageDrawable) drawable : null;
        } catch (Exception | OutOfMemoryError inaccessibleOrUnsupported) {
            // Unsupported/static/malformed format, access revocation or low memory: keep the poster.
            return null;
        }
    }

    private static boolean candidate(String mime) {
        if (mime == null) return true;
        switch (mime.toLowerCase(Locale.ROOT)) {
            case "image/gif": case "image/webp": case "image/png": case "image/apng":
            case "image/avif": case "image/avif-sequence": case "image/heif-sequence":
            case "image/heic-sequence": case "application/octet-stream": case "image/*":
                return true;
            default: return false;
        }
    }

    void close() {
        released = true;
        generation++;
        key = null;
        main.removeCallbacksAndMessages(null);
        worker.shutdownNow();
    }

    private static final class RejectedImage extends RuntimeException {
        RejectedImage() { super(null, null, false, false); }
    }
}
