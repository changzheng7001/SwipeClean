package com.stepx.swipegallery;

import android.content.ContentResolver;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.nio.ByteBuffer;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Frame stepping from decoded presentation timestamps; never substitutes a time skip. */
final class VideoFrameStepper {
    interface Callback { void ready(Bitmap bitmap, long timestampUs); }
    private final ContentResolver resolver;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 12, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), new ThreadPoolExecutor.DiscardOldestPolicy());
    private volatile int generation;
    private boolean closed;

    VideoFrameStepper(ContentResolver resolver) {
        this.resolver = resolver;
        worker.allowCoreThreadTimeOut(true);
    }

    void step(Uri uri, long anchorUs, int direction, boolean exactAnchor, Callback callback) {
        if (closed) return;
        int request = ++generation;
        worker.getQueue().clear();
        worker.execute(() -> {
            Frame frame = null;
            try { frame = decode(uri, anchorUs, direction, exactAnchor, request); }
            catch (Exception | OutOfMemoryError unsupported) { }
            if (request != generation) {
                if (frame != null) frame.bitmap.recycle();
                return;
            }
            Frame result = frame;
            main.post(() -> {
                if (request == generation) callback.ready(result == null ? null : result.bitmap,
                        result == null ? -1 : result.pts);
                else if (result != null) result.bitmap.recycle();
            });
        });
    }

    void cancel() { generation++; worker.getQueue().clear(); }
    void close() { closed = true; cancel(); worker.shutdownNow(); }

    private static final class Frame {
        final Bitmap bitmap;
        final long pts;
        Frame(Bitmap bitmap, long pts) { this.bitmap = bitmap; this.pts = pts; }
    }

    private Frame decode(Uri uri, long anchor, int direction, boolean exactAnchor, int request) throws Exception {
        if (request != generation || direction == 0 || (direction < 0 && anchor <= 0)) return null;
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try (AssetFileDescriptor file = resolver.openAssetFileDescriptor(uri, "r")) {
            if (file == null) return null;
            if (file.getLength() >= 0) extractor.setDataSource(file.getFileDescriptor(),
                    file.getStartOffset(), file.getLength());
            else if (file.getStartOffset() == 0) extractor.setDataSource(file.getFileDescriptor());
            else return null;
            MediaFormat format = null;
            String mime = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat track = extractor.getTrackFormat(i);
                String type = track.getString(MediaFormat.KEY_MIME);
                if (type != null && type.startsWith("video/")) {
                    extractor.selectTrack(i); format = track; mime = type; break;
                }
            }
            if (format == null) return null;
            if ((long) format.getInteger(MediaFormat.KEY_WIDTH) * format.getInteger(MediaFormat.KEY_HEIGHT)
                    > 9_000_000L) return null;
            int rotation = format.containsKey(MediaFormat.KEY_ROTATION)
                    ? format.getInteger(MediaFormat.KEY_ROTATION) : 0;
            extractor.seekTo(Math.max(0, direction < 0 && exactAnchor ? anchor - 1 : anchor),
                    MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            final boolean skipFloor = VideoFrameTimeline.skipsFloor(direction, exactAnchor);
            if (skipFloor) {
                long sync = extractor.getSampleTime();
                if (sync > 0) extractor.seekTo(sync - 1, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            }
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long limit = SystemClock.elapsedRealtime() + 2500L;
            boolean inputDone = false;
            int pendingIndex = -1, earlierIndex = -1;
            long candidateTime = Long.MIN_VALUE, earlierTime = Long.MIN_VALUE;
            long last = Long.MIN_VALUE;
            for (int frames = 0; frames < (skipFloor ? 360 : 200) && request == generation
                    && SystemClock.elapsedRealtime() < limit;) {
                if (!inputDone) {
                    int slot = codec.dequeueInputBuffer(3000);
                    if (slot >= 0) {
                        ByteBuffer buffer = codec.getInputBuffer(slot);
                        if (buffer == null) return null;
                        buffer.clear();
                        int count = extractor.readSampleData(buffer, 0);
                        if (count < 0) {
                            codec.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(slot, 0, count, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                int out = codec.dequeueOutputBuffer(info, 5000);
                if (out < 0) continue;
                boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    frames++;
                    long pts = info.presentationTimeUs;
                    if (pts < last) return null; // Don't guess if a decoder does not emit display order.
                    if (pts == last) {
                        codec.releaseOutputBuffer(out, false);
                    } else {
                        last = pts;
                        if (direction > 0 && VideoFrameTimeline.reachedBoundary(pts, anchor, direction, exactAnchor)) return frame(codec, out, pts, rotation);
                        if (direction < 0 && VideoFrameTimeline.reachedBoundary(pts, anchor, direction, exactAnchor)) {
                            codec.releaseOutputBuffer(out, false);
                            int index = skipFloor ? earlierIndex : pendingIndex;
                            long time = skipFloor ? earlierTime : candidateTime;
                            return index < 0 ? null : frame(codec, index, time, rotation);
                        }
                        if (direction < 0) {
                            if (earlierIndex >= 0) codec.releaseOutputBuffer(earlierIndex, false);
                            if (skipFloor) { earlierIndex = pendingIndex; earlierTime = candidateTime; }
                            else if (pendingIndex >= 0) codec.releaseOutputBuffer(pendingIndex, false);
                            pendingIndex = out;
                            candidateTime = pts;
                        } else codec.releaseOutputBuffer(out, false);
                    }
                } else codec.releaseOutputBuffer(out, false);
                if (eos) {
                    int index = skipFloor ? earlierIndex : pendingIndex;
                    long time = skipFloor ? earlierTime : candidateTime;
                    return index < 0 ? null : frame(codec, index, time, rotation);
                }
            }
            return null;
        } finally {
            if (codec != null) { try { codec.release(); } catch (RuntimeException ignored) {} }
            extractor.release();
        }
    }

    private static Frame frame(MediaCodec codec, int index, long pts, int rotation) {
        try (Image image = codec.getOutputImage(index)) {
            if (image == null || image.getFormat() != ImageFormat.YUV_420_888) return null;
            Image.Plane[] planes = image.getPlanes();
            Rect crop = image.getCropRect();
            int width = crop.width(), height = crop.height();
            if (width <= 0 || height <= 0 || planes.length != 3) return null;
            int factor = Math.max(1, (Math.max(width, height) + 1279) / 1280);
            int w = (width + factor - 1) / factor, h = (height + factor - 1) / factor;
            int[] pixels = new int[w * h];
            ByteBuffer[] data = new ByteBuffer[3];
            int[] row = new int[3], stride = new int[3], base = new int[3];
            for (int i = 0; i < 3; i++) {
                data[i] = planes[i].getBuffer();
                row[i] = planes[i].getRowStride();
                stride[i] = planes[i].getPixelStride();
                base[i] = data[i].position();
            }
            for (int y = 0; y < h; y++) {
                int iy = crop.top + y * factor;
                for (int x = 0; x < w; x++) {
                    int ix = crop.left + x * factor;
                    int yy = data[0].get(base[0] + iy * row[0] + ix * stride[0]) & 255;
                    int u = (data[1].get(base[1] + (iy >> 1) * row[1] + (ix >> 1) * stride[1]) & 255) - 128;
                    int v = (data[2].get(base[2] + (iy >> 1) * row[2] + (ix >> 1) * stride[2]) & 255) - 128;
                    int l = Math.max(0, yy - 16) * 298;
                    pixels[y * w + x] = 0xff000000 | clip((l + 409 * v + 128) >> 8) << 16
                            | clip((l - 100 * u - 208 * v + 128) >> 8) << 8 | clip((l + 516 * u + 128) >> 8);
                }
            }
            Bitmap bitmap = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);
            if (rotation % 360 != 0) {
                Matrix matrix = new Matrix();
                matrix.postRotate(rotation);
                Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0, w, h, matrix, true);
                if (rotated != bitmap) bitmap.recycle();
                bitmap = rotated;
            }
            return new Frame(bitmap, pts);
        } finally { codec.releaseOutputBuffer(index, false); }
    }

    private static int clip(int v) { return Math.max(0, Math.min(255, v)); }
}
