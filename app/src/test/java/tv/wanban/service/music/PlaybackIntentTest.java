package tv.wanban.service.music;

import java.util.Arrays;
import org.junit.Test;

import static org.junit.Assert.*;

public class PlaybackIntentTest {
    private final MusicQueue queue = new MusicQueue();

    private void load() {
        queue.playQueue(Arrays.asList(
                new MusicTrack("s", "A", "https://a.test/1", MusicTrack.DIRECT, ""),
                new MusicTrack("s", "B", "https://a.test/2", MusicTrack.DIRECT, "")), 0);
    }

    @Test public void focusLossWhileBufferingRejectsLateEvents() {
        load();
        queue.markBuffering();
        queue.onAudioFocusLost();
        queue.onPrepared();
        assertFalse(queue.onCompletion());
        assertFalse(queue.onError("late"));
        assertEquals(MusicQueue.State.PAUSED, queue.state());
        assertEquals(0, queue.index());
        assertTrue(queue.resume());
        queue.markBuffering();
        queue.onPrepared();
        assertEquals(MusicQueue.State.PLAYING, queue.state());
    }

    @Test public void repeatedCommandsAreIdempotentDuringResolveAndPlay() {
        load();
        assertTrue(queue.pause());
        assertFalse(queue.pause());
        queue.markBuffering();
        queue.onPrepared();
        assertEquals(MusicQueue.State.PAUSED, queue.state());
        assertTrue(queue.resume());
        assertFalse(queue.resume());
        queue.onPrepared();
        assertFalse(queue.resume());
        assertEquals(MusicQueue.State.PLAYING, queue.state());
        assertTrue(queue.pause());
        assertFalse(queue.pause());
        assertEquals(MusicQueue.State.PAUSED, queue.state());
    }

    @Test public void stopOrMuteNeverAutoplaysOnPrepared() {
        load();
        queue.stop();
        queue.onPrepared();
        assertEquals(MusicQueue.State.IDLE, queue.state());
        assertFalse(queue.resume());
        assertFalse(queue.onError("late"));
        assertEquals(0, queue.size());
        queue.setMusicOn(false);
        load();
        queue.setMusicOn(true);
        queue.onPrepared();
        assertEquals(MusicQueue.State.PAUSED, queue.state());
    }
}
