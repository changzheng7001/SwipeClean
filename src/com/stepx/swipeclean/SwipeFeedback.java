package com.stepx.swipeclean;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.View;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Short synthesized paper-like clicks, with no recordings or third-party code. */
final class SwipeFeedback {
    private final ExecutorService audio = Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy = new AtomicBoolean();
    private final AudioManager manager;

    SwipeFeedback(Context context) {
        manager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
    }

    void emit(View view, boolean haptic, boolean sound, DeckMotion.Direction direction) {
        if (haptic && view != null) view.performHapticFeedback(Build.VERSION.SDK_INT >= 30
                ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY);
        if (!sound || manager == null || manager.getRingerMode() != AudioManager.RINGER_MODE_NORMAL
                || manager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
                || audio.isShutdown() || !busy.compareAndSet(false, true)) return;
        audio.execute(() -> {
            AudioTrack track = null;
            try {
                short[] sample = SwipePulse.make(direction);
                track = new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                        .setAudioFormat(new AudioFormat.Builder().setSampleRate(SwipePulse.RATE)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                        .setBufferSizeInBytes(sample.length * 2).setTransferMode(AudioTrack.MODE_STATIC).build();
                if (track.getState() == AudioTrack.STATE_UNINITIALIZED) return;
                if (track.write(sample, 0, sample.length) <= 0) return;
                track.setVolume(.26f);
                track.play();
                Thread.sleep(130L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException ignored) {
                // Gesture decisions still work when a device disallows or interrupts sound.
            } finally {
                if (track != null) track.release();
                busy.set(false);
            }
        });
    }

    void close() { audio.shutdownNow(); }
}
