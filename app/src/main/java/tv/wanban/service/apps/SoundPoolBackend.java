package tv.wanban.service.apps;

import android.media.AudioAttributes;
import android.media.SoundPool;

import java.io.File;

/** Native adapter. Short effects mix with user-selected music without taking audio focus. */
final class SoundPoolBackend implements AppAudio.Backend {
    private static final int MAX_STREAMS = 4;
    private final SoundPool pool = new SoundPool.Builder()
            .setMaxStreams(MAX_STREAMS)
            .setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .build();
    private final int[] streams = new int[MAX_STREAMS];
    private int next;

    @Override public void onLoaded(AppAudio.Completion completion) {
        pool.setOnLoadCompleteListener((source, sample, status) -> completion.complete(sample, status == 0));
    }

    @Override public int load(File file) { return pool.load(file.getPath(), 1); }

    @Override public void play(int sample) {
        if (streams[next] != 0) pool.stop(streams[next]);
        streams[next] = pool.play(sample, 0.65f, 0.65f, 1, 0, 1f);
        next = (next + 1) % MAX_STREAMS;
    }

    @Override public void stopAll() {
        for (int i = 0; i < streams.length; i++) {
            if (streams[i] != 0) pool.stop(streams[i]);
            streams[i] = 0;
        }
    }

    @Override public void release() {
        pool.setOnLoadCompleteListener(null);
        pool.release();
    }
}
