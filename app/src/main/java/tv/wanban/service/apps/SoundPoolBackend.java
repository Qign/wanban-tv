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

    @Override public AppAudio.Info inspect(File file) throws java.io.IOException {
        if(file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".wav"))return AudioMetadata.wav(file);
        android.media.MediaExtractor extractor=new android.media.MediaExtractor();
        try {
            extractor.setDataSource(file.getPath());
            for(int i=0;i<extractor.getTrackCount();i++) {
                android.media.MediaFormat format=extractor.getTrackFormat(i);
                String mime=format.getString(android.media.MediaFormat.KEY_MIME);
                if(mime==null||!mime.startsWith("audio/"))continue;
                long micros=format.getLong(android.media.MediaFormat.KEY_DURATION);
                int channels=format.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT);
                int rate=format.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE);
                if(micros<=0||micros>30_000_000||channels<1||channels>2||rate<8000||rate>192000)return null;
                // SoundPool stores 16-bit PCM, including compressed OGG inputs.
                long frames=(micros*rate+999999)/1000000;
                return new AppAudio.Info(frames*channels*2,(micros+999)/1000);
            }
            return null;
        } finally { extractor.release(); }
    }
    @Override public void unload(int sample) { pool.unload(sample); }
    @Override public void diagnostic(String reason,int samples,long bytes) {
        android.util.Log.d("WanbanAudio",reason+" samples="+samples+" pcmBytes="+bytes);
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
