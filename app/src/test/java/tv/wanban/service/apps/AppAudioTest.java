package tv.wanban.service.apps;

import java.io.File;
import java.io.RandomAccessFile;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class AppAudioTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static final class Fake implements AppAudio.Backend {
        AppAudio.Completion completion;
        int loads, plays, stops, releases;
        public AppAudio.Info inspect(File f){return new AppAudio.Info(1024,1);}
        public void onLoaded(AppAudio.Completion value) { completion = value; }
        public int load(File file) { return ++loads; }
        public void play(int sample) { plays++; }
        public void stopAll() { stops++; }
        public void release() { releases++; }
    }

    private File audioRoot(String name) throws Exception {
        File root = tmp.newFolder(name);
        java.nio.file.Files.write(new File(root, "hit.wav").toPath(), new byte[] {1, 2});
        return root;
    }

    private AppAudio session(File root, Fake fake) {
        AppAudio audio = new AppAudio(root, () -> fake);
        audio.setEnabled(true);
        audio.resume();
        return audio;
    }

    @Test public void loadsOnceAndCoalescesFirstRequests() throws Exception {
        Fake fake = new Fake();
        AppAudio audio = session(audioRoot("one"), fake);
        audio.play("hit.wav"); audio.play("hit.wav");
        assertEquals(1, fake.loads); assertEquals(0, fake.plays);
        fake.completion.complete(1, true);
        assertEquals(1, fake.plays);
        audio.play("hit.wav");
        assertEquals(2, fake.plays); assertEquals(1, fake.loads);
    }

    @Test public void pauseMuteAndCloseDiscardLateCompletions() throws Exception {
        for (int mode = 0; mode < 3; mode++) {
            Fake fake = new Fake();
            AppAudio audio = session(audioRoot("mode" + mode), fake);
            audio.play("hit.wav");
            if (mode == 0) { audio.pause(); audio.resume(); }
            if (mode == 1) { audio.setEnabled(false); audio.setEnabled(true); }
            if (mode == 2) audio.close();
            fake.completion.complete(1, true);
            assertEquals(0, fake.plays);
            audio.play("hit.wav");
            assertEquals(mode == 2 ? 0 : 1, fake.plays);
            audio.close(); audio.close();
            assertEquals(1, fake.releases);
        }
    }

    @Test public void disabledAndInactiveSessionsNeverCreateNativePlayers() throws Exception {
        Fake fake = new Fake();
        AppAudio audio = new AppAudio(audioRoot("silent"), () -> { fail("native player created"); return fake; });
        audio.resume(); audio.play("hit.wav");
        audio.pause(); audio.setEnabled(true); audio.play("hit.wav");
        audio.close(); audio.resume(); audio.play("hit.wav");
    }

    @Test public void malformedFilesAndDecodeFailuresStaySilent() throws Exception {
        File root = audioRoot("bad");
        Fake fake = new Fake();
        AppAudio audio = session(root, fake);
        for (String name : new String[] {"../hit.wav", "../bad/hit.wav", "/hit.wav", "a\\hit.wav", "http://x/hit.wav", "missing.wav", "hit.mp3", ""})
            audio.play(name);
        audio.play(null);
        assertEquals(0, fake.loads);
        File big = new File(root, "large.ogg");
        try (RandomAccessFile file = new RandomAccessFile(big, "rw")) { file.setLength(AppAudio.MAX_FILE_BYTES + 1); }
        audio.play("large.ogg"); assertEquals(0, fake.loads);
        audio.play("hit.wav"); fake.completion.complete(1, false);
        assertEquals(0, fake.plays);
    }

    @Test public void sampleBudgetIsBoundedAndAppsReleaseIndependently() throws Exception {
        File root = audioRoot("budget");
        Fake one = new Fake(), two = new Fake();
        AppAudio first = session(root, one), second = session(root, two);
        for (int i = 0; i <= AppAudio.MAX_SAMPLES; i++) {
            String name = i + ".wav";
            java.nio.file.Files.write(new File(root, name).toPath(), new byte[] {1});
            first.play(name);
        }
        assertEquals(AppAudio.MAX_SAMPLES, one.loads);
        second.play("hit.wav");
        first.close();
        one.completion.complete(1, true);
        two.completion.complete(1, true);
        assertEquals(0, one.plays); assertEquals(1, two.plays);
        assertEquals(0, two.releases);
    }

    @Test public void completeRhythmBankCanLoadAndPlayBeyondSixteenSamples() throws Exception {
        File root = audioRoot("rhythm-bank");
        Fake fake = new Fake();
        AppAudio audio = session(root, fake);
        for (int i = 0; i < 26; i++) {
            String name = "effect-" + i + ".wav";
            java.nio.file.Files.write(new File(root, name).toPath(), new byte[]{1});
            audio.play(name);
            assertEquals(i + 1, fake.loads);
            fake.completion.complete(i + 1, true);
        }
        assertEquals(26, fake.plays);
        audio.pause();
        assertEquals(1, fake.stops);
    }
}
