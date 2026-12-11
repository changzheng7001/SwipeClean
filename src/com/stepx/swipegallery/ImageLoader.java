package com.stepx.swipegallery;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Bounded decode queues and bitmap cache. Tags keep recycled rows and pager slots isolated. */
final class ImageLoader {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ContentResolver resolver;
    private final ExecutorService thumbs = pool(2, 72);
    private final ExecutorService pages = pool(2, 12);
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value.getAllocationByteCount();
        }
    };

    ImageLoader(ContentResolver resolver) { this.resolver = resolver; }

    private static ExecutorService pool(int threads, int queued) {
        return new ThreadPoolExecutor(threads, threads, 20L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queued), new ThreadPoolExecutor.DiscardOldestPolicy());
    }

    void load(ImageView view, MediaLibrary.Item item, int pixels, boolean thumb) {
        if (item == null) {
            view.setTag(null);
            view.setImageDrawable(null);
            return;
        }
        int size = thumb ? Math.max(144, Math.min(pixels, 360))
                : Math.max(720, Math.min(pixels, 2048));
        String key = item.key + ":" + size + ":" + thumb;
        if (key.equals(view.getTag()) && view.getDrawable() != null) return;
        view.setTag(key);
        Bitmap hit = cache.get(key);
        view.setImageBitmap(hit);
        if (hit != null) return;
        (thumb ? thumbs : pages).execute(() -> {
            Bitmap bitmap = cache.get(key);
            if (bitmap == null) {
                try {
                    if (thumb || item.video) {
                        bitmap = resolver.loadThumbnail(item.uri, new Size(size, size), null);
                    } else {
                        bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, item.uri),
                                (decoder, info, src) -> {
                                    Size nativeSize = info.getSize();
                                    float scale = Math.min(1f, size / (float) Math.max(nativeSize.getWidth(), nativeSize.getHeight()));
                                    decoder.setTargetSize(Math.max(1, Math.round(nativeSize.getWidth() * scale)),
                                            Math.max(1, Math.round(nativeSize.getHeight() * scale)));
                                });
                    }
                    cache.put(key, bitmap);
                } catch (Exception ignored) {
                    return; // Media may have been removed or access changed since the query.
                }
            }
            Bitmap ready = bitmap;
            main.post(() -> {
                if (key.equals(view.getTag())) view.setImageBitmap(ready);
            });
        });
    }

    void close() {
        thumbs.shutdownNow();
        pages.shutdownNow();
        cache.evictAll();
        main.removeCallbacksAndMessages(null);
    }
}
