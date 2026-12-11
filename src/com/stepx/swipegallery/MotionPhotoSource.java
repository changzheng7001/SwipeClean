package com.stepx.swipegallery;

import android.content.ContentResolver;
import android.content.res.AssetFileDescriptor;
import android.os.Handler;
import android.os.Looper;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Probe the selected still only. A generation guard prevents late results on a different card. */
final class MotionPhotoSource {
    interface Result { void ready(String key, MotionPhotoMetadata.Clip clip); }
    private final ContentResolver resolver;
    private final Result observer;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor io = new ThreadPoolExecutor(1, 1, 12L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1));
    private String key;
    private volatile int generation;
    private boolean disposed;

    MotionPhotoSource(ContentResolver resolver, Result observer) {
        this.resolver = resolver;
        this.observer = observer;
        io.allowCoreThreadTimeOut(true);
    }

    void show(MediaLibrary.Item item) {
        if (disposed) return;
        String next = item == null || item.video ? null : item.key;
        if (next == null ? key == null : next.equals(key)) return;
        key = next;
        int request = ++generation;
        io.getQueue().clear();
        ui.removeCallbacksAndMessages(null);
        if (next == null) return;
        try {
            io.execute(() -> {
                MotionPhotoMetadata.Clip clip = find(item, request);
                if (clip != null && request == generation) ui.post(() -> {
                    if (!disposed && request == generation) observer.ready(next, clip);
                });
            });
        } catch (RejectedExecutionException ignored) { }
    }

    private MotionPhotoMetadata.Clip find(MediaLibrary.Item item, int request) {
        try {
            if (request != generation) return null;
            String type = resolver.getType(item.uri);
            if (type != null && !("image/jpeg".equalsIgnoreCase(type) || "image/heic".equalsIgnoreCase(type)
                    || "image/heif".equalsIgnoreCase(type) || "image/avif".equalsIgnoreCase(type)
                    || "application/octet-stream".equalsIgnoreCase(type))) return null;
            try (AssetFileDescriptor asset = resolver.openAssetFileDescriptor(item.uri, "r")) {
                if (asset == null) return null;
                try (FileInputStream input = asset.createInputStream()) {
                    FileChannel channel = input.getChannel();
                    long start = asset.getStartOffset();
                    long bytes = asset.getLength();
                    if (bytes < 0) bytes = channel.size() - start;
                    final long bounded = bytes;
                    return MotionPhotoMetadata.find((at, count) -> {
                        if (request != generation || at < 0 || count < 0 || at > bounded
                                || count > bounded - at || start < 0 || start > Long.MAX_VALUE - at
                                || count > Long.MAX_VALUE - start - at)
                            throw new IOException("Motion Photo data outside asset");
                        ByteBuffer data = ByteBuffer.allocate(count);
                        while (data.hasRemaining()) {
                            if (channel.read(data, start + at + data.position()) <= 0)
                                throw new IOException("Motion Photo data unavailable");
                        }
                        return data.array();
                    }, bounded);
                }
            }
        } catch (Exception | OutOfMemoryError ignored) { return null; }
    }

    void close() {
        disposed = true;
        generation++;
        key = null;
        ui.removeCallbacksAndMessages(null);
        io.shutdownNow();
    }
}
