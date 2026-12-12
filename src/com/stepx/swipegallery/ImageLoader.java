package com.stepx.swipegallery;

import android.content.ContentResolver;
import android.content.ComponentCallbacks2;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Handler;
import android.os.CancellationSignal;
import android.os.Looper;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Bound raster allocation and share in-flight requests among all recycled targets. */
final class ImageLoader {
    static final int MAX_PAGE_PIXELS = 1_200_000;
    private static final int MB = 1024 * 1024;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ContentResolver resolver;
    private final ThreadPoolExecutor thumbs = pool(1, 36);
    private final ThreadPoolExecutor pages = pool(1, 8);
    private final LruCache<String, Bitmap> thumbCache = cache(5 * MB);
    private final LruCache<String, Bitmap> pageCache = cache(9 * MB);
    // Accessed only from the owning activity's UI thread and main callbacks.
    private final Map<String, Request> requests = new HashMap<>();
    private final Map<ImageView, Request> targets = new HashMap<>();
    private boolean closed;

    ImageLoader(ContentResolver resolver) { this.resolver = resolver; }

    private static LruCache<String, Bitmap> cache(int bytes) {
        return new LruCache<String, Bitmap>(bytes) {
            @Override protected int sizeOf(String key, Bitmap value) { return value.getAllocationByteCount(); }
        };
    }

    private static ThreadPoolExecutor pool(int threads, int queued) {
        ThreadPoolExecutor result = new ThreadPoolExecutor(threads, threads, 20L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queued));
        result.allowCoreThreadTimeOut(true);
        return result;
    }

    void load(ImageView view, MediaLibrary.Item item, int pixels, boolean thumbnail) {
        if (closed) return;
        if (item == null) {
            disconnect(view);
            if (view.getTag() != null || view.getDrawable() != null) {
                view.setTag(null);
                view.setImageDrawable(null);
            }
            return;
        }
        int size = thumbnail ? Math.max(136, Math.min(pixels, 320)) : Math.max(640, Math.min(pixels, 1680));
        String key = item.key + ":" + size + ":" + thumbnail;
        if (key.equals(view.getTag()) && (view.getDrawable() != null || targets.containsKey(view))) return;
        disconnect(view);
        view.setTag(key);
        Bitmap cached = (thumbnail ? thumbCache : pageCache).get(key);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        if (view.getDrawable() != null) view.setImageDrawable(null);
        Request existing = requests.get(key);
        if (existing != null) {
            existing.destinations.add(view);
            targets.put(view, existing);
            return;
        }
        Request request = new Request(key, item.uri, item.video, size, thumbnail);
        request.destinations.add(view);
        requests.put(key, request);
        targets.put(view, request);
        enqueue(request);
    }

    private void disconnect(ImageView view) {
        Request previous = targets.remove(view);
        if (previous == null) return;
        previous.destinations.remove(view);
        if (previous.destinations.isEmpty()) {
            previous.cancel();
            requests.remove(previous.key, previous);
            previous.executor.remove(previous); // Stale views must not obstruct the current page.
        }
    }

    private void enqueue(Request request) {
        try {
            request.executor.execute(request);
        } catch (RejectedExecutionException full) {
            Runnable oldest = request.executor.getQueue().poll();
            if (oldest instanceof Request) {
                Request dropped = (Request) oldest;
                dropped.cancel();
                complete(dropped, null);
            }
            try {
                request.executor.execute(request);
            } catch (RejectedExecutionException unavailable) {
                complete(request, null);
            }
        }
    }

    private void complete(Request request, Bitmap bitmap) {
        // Taken from both UI enqueue and handler paths; do not touch view bindings from the decoder.
        if (requests.remove(request.key, request) && bitmap != null && !closed) {
            request.cache.put(request.key, bitmap);
        }
        for (ImageView view : request.destinations) {
            if (!targets.remove(view, request)) continue;
            if (bitmap != null && !closed && request.key.equals(view.getTag())) view.setImageBitmap(bitmap);
        }
        request.destinations.clear();
    }

    private final class Request implements Runnable {
        final String key;
        final Uri uri;
        final boolean video;
        final int size;
        final boolean thumbnail;
        final ThreadPoolExecutor executor;
        final LruCache<String, Bitmap> cache;
        final Set<ImageView> destinations = new HashSet<>();
        final CancellationSignal signal = new CancellationSignal();
        volatile boolean cancelled;

        void cancel() {
            cancelled = true;
            signal.cancel();
        }

        Request(String key, Uri uri, boolean video, int size, boolean thumbnail) {
            this.key = key;
            this.uri = uri;
            this.video = video;
            this.size = size;
            this.thumbnail = thumbnail;
            executor = thumbnail ? thumbs : pages;
            cache = thumbnail ? thumbCache : pageCache;
        }

        @Override public void run() {
            if (cancelled) return;
            Bitmap bitmap = null;
            try {
                bitmap = decode(uri, video || thumbnail, size, signal);
            } catch (OutOfMemoryError exhausted) {
                // A native image decode can fail on a memory-constrained device; retain the gesture/UI.
                pageCache.evictAll();
                thumbCache.evictAll();
                if (!cancelled) {
                    try {
                        bitmap = decode(uri, video || thumbnail, Math.min(size, thumbnail ? 144 : 736), signal);
                    } catch (Exception | OutOfMemoryError ignored) { /* Leave an empty poster, never crash. */ }
                }
            } catch (Exception inaccessibleOrDamaged) {
                // Files permission can change, or a photo can be removed while the request is queued.
            }
            Bitmap ready = bitmap;
            if (!cancelled) {
                main.post(() -> complete(this, ready));
            }
        }
    }

    private Bitmap decode(Uri uri, boolean thumbnail, int size, CancellationSignal signal) throws Exception {
        if (thumbnail) {
            int limited = Math.min(size, (int) Math.sqrt(MAX_PAGE_PIXELS));
            Bitmap thumb = resolver.loadThumbnail(uri, new Size(limited, limited), signal);
            // 系统控件扫描会对位图取像素，硬件位图会崩，缩略图也转软件位图
            if (thumb != null && thumb.getConfig() == Bitmap.Config.HARDWARE) {
                Bitmap copy = thumb.copy(Bitmap.Config.ARGB_8888, false);
                if (copy != null) return copy;
            }
            return thumb;
        }
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri), (decoder, info, src) -> {
            Size nativeSize = info.getSize();
            int w = nativeSize.getWidth(), h = nativeSize.getHeight();
            float scale = ViewerMotion.decodeScale(w, h, size, MAX_PAGE_PIXELS);
            decoder.setMemorySizePolicy(ImageDecoder.MEMORY_POLICY_LOW_RAM);
            // 系统侧控件扫描会对位图取像素，硬件位图不支持 getPixel 会直接崩，这里统一解码到软件位图
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            decoder.setTargetSize(Math.max(1, (int) (w * scale)), Math.max(1, (int) (h * scale)));
        });
    }

    void trim(int level) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
                || level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            pageCache.evictAll();
            thumbCache.evictAll();
        } else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            pageCache.trimToSize(2 * MB);
            thumbCache.trimToSize(2 * MB);
        }
    }

    void close() {
        closed = true;
        for (Request request : new ArrayList<>(requests.values())) {
            request.cancel();
            complete(request, null);
        }
        thumbs.shutdownNow();
        pages.shutdownNow();
        thumbCache.evictAll();
        pageCache.evictAll();
        main.removeCallbacksAndMessages(null);
    }
}
