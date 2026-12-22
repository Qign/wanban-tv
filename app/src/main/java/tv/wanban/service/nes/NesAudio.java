package tv.wanban.service.nes;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Build;
import android.util.Log;

/**
 * v0.2.5.1: the Java end of the NES audio path.
 *
 * <p>The libretro core hands the native bridge interleaved stereo s16 batches; the bridge calls
 * {@link #onAudio(short[], int)} on this object, which owns one {@link AudioTrack} in
 * {@code MODE_STREAM}. Everything here degrades to silence instead of failing the game: a console
 * without a working audio device keeps rendering frames, it just makes no sound.
 */
final class NesAudio {

    private static final String TAG = "NesAudio";

    /** Used when the core has not reported its rate yet (or reports nonsense). */
    static final int FALLBACK_RATE = 44100;
    /** ~60 ms of stereo s16, the buffer the spec asks for. */
    private static final int BUFFER_MS = 60;

    private AudioTrack track;
    private int rate = FALLBACK_RATE;
    private boolean enabled = true;
    private boolean failed;
    private long pushed;

    /** Called from native code (nes_bridge.c -> Java_tv_wanban_service_nes_NesCore_bindAudio). */
    void onAudio(short[] samples, int frames) {
        AudioTrack sink = track;
        if (sink == null || failed || !enabled || samples == null || frames <= 0) return;
        int count = frames * 2;
        if (samples.length < count) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                sink.write(samples, 0, count, AudioTrack.WRITE_NON_BLOCKING);
            } else {
                sink.write(samples, 0, count);
            }
            pushed += frames;
        } catch (Throwable error) {
            // A dead AudioTrack must never take the emulator down with it.
            failed = true;
            Log.w(TAG, "write failed, muting: " + error);
        }
    }

    /** Frames accepted so far; diagnostics only (dev log / unit tests never touch native). */
    long pushed() { return pushed; }

    boolean failed() { return failed; }

    int rate() { return rate; }

    /**
     * Builds the stream. Safe to call repeatedly: a previous track is released first.
     *
     * @param sampleRate the core's av_info rate, or 0 when unknown
     * @return true when sound is actually possible
     */
    boolean start(int sampleRate) {
        release();
        rate = sampleRate >= 8000 && sampleRate <= 192000 ? sampleRate : FALLBACK_RATE;
        int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) min = rate / 4;
        int buffer = Math.max(min * 2, rate * BUFFER_MS / 1000 * 4);
        try {
            AudioTrack built;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                built = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build())
                        .setAudioFormat(new AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                                .setSampleRate(rate)
                                .build())
                        .setBufferSizeInBytes(buffer)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build();
            } else {
                built = new AudioTrack(android.media.AudioManager.STREAM_MUSIC, rate,
                        AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT,
                        buffer, AudioTrack.MODE_STREAM);
            }
            if (built.getState() != AudioTrack.STATE_INITIALIZED) {
                built.release();
                failed = true;
                Log.w(TAG, "AudioTrack not initialised, running silent");
                return false;
            }
            track = built;
            failed = false;
            applied();
            return true;
        } catch (Throwable error) {
            failed = true;
            Log.w(TAG, "AudioTrack unavailable, running silent: " + error);
            return false;
        }
    }

    /** The single in-game sound switch. Off = muted but the track stays allocated. */
    void setEnabled(boolean on) {
        if (enabled == on) return;
        enabled = on;
        pushed = 0;
        applied();
    }

    boolean enabled() { return enabled; }

    /** Panel opened / app backgrounded. */
    void pause() {
        AudioTrack sink = track;
        if (sink == null || failed) return;
        try {
            sink.pause();
            sink.flush();
        } catch (Throwable ignored) { }
    }

    /** Panel closed. */
    void play() {
        AudioTrack sink = track;
        if (sink == null || failed) return;
        try {
            if (enabled) sink.play();
        } catch (Throwable ignored) { }
    }

    /** Left the game for good: the next boot builds a fresh track. */
    void release() {
        AudioTrack sink = track;
        track = null;
        if (sink == null) return;
        try {
            sink.pause();
            sink.flush();
            sink.stop();
        } catch (Throwable ignored) { }
        try {
            sink.release();
        } catch (Throwable ignored) { }
    }

    private void applied() {
        AudioTrack sink = track;
        if (sink == null || failed) return;
        try {
            if (enabled) {
                if (sink.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) sink.play();
            } else {
                sink.pause();
                sink.flush();
            }
        } catch (Throwable ignored) { }
    }
}
