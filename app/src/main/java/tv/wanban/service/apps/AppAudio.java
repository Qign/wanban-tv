package tv.wanban.service.apps;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** One app session's short effects. All calls and completion callbacks run on the main thread. */
final class AppAudio {
    static final long MAX_FILE_BYTES = 256 * 1024;
    // Rhythm Catch uses 12 catch pitches plus 14 event effects in one session.
    static final int MAX_SAMPLES = 32;

    interface Completion { void complete(int sample, boolean success); }
    interface Backend {
        void onLoaded(Completion completion);
        int load(File file);
        void play(int sample);
        void stopAll();
        void release();
    }
    interface Factory { Backend create(); }

    private final File root;
    private final Factory factory;
    private final Map<String, Integer> samples = new HashMap<>();
    private final Set<Integer> ready = new HashSet<>();
    private final Set<Integer> pending = new HashSet<>();
    private Backend backend;
    private boolean enabled, active, closed;

    AppAudio(File root, Factory factory) {
        this.root = root;
        this.factory = factory;
    }

    void setEnabled(boolean value) {
        enabled = value;
        if (!value) silence();
    }

    void resume() { if (!closed) active = true; }

    void pause() {
        active = false;
        silence();
    }

    void play(String name) {
        if (!enabled || !active || closed) return;
        try {
            File file = resolve(root, name);
            if (file == null) return;
            String path = file.getPath();
            Integer sample = samples.get(path);
            if (sample == null) {
                if (samples.size() >= MAX_SAMPLES) return;
                if (backend == null) {
                    final Backend created = factory.create();
                    backend = created;
                    created.onLoaded((id, success) -> {
                        if (closed || backend != created) return;
                        boolean requested = pending.remove(id);
                        if (success) ready.add(id);
                        if (success && requested && enabled && active) {
                            try { created.play(id); } catch (RuntimeException ignored) { }
                        }
                    });
                }
                int id = backend.load(file);
                if (id == 0) return;
                samples.put(path, id);
                pending.add(id); // Coalesce repeated requests while decoding.
            } else if (ready.contains(sample)) {
                backend.play(sample);
            } else {
                pending.add(sample);
            }
        } catch (RuntimeException | IOException ignored) {
            // Missing, malformed or unsupported audio must never disable an app.
        }
    }

    private void silence() {
        pending.clear(); // A completion after pause/mute must not replay an old event.
        if (backend != null) backend.stopAll();
    }

    void close() {
        if (closed) return;
        closed = true;
        active = false;
        pending.clear();
        ready.clear();
        samples.clear();
        Backend old = backend;
        backend = null;
        if (old != null) old.release();
    }

    static File resolve(File root, String name) throws IOException {
        if (name == null || name.isEmpty() || name.startsWith("/") || name.indexOf(':') >= 0 || name.indexOf('\\') >= 0
                || new File(name).isAbsolute()) return null;
        for (String part : name.split("/")) if ("..".equals(part)) return null;
        String lower = name.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".wav") && !lower.endsWith(".ogg")) return null;
        File file = new File(root, name).getCanonicalFile();
        String prefix = root.getCanonicalPath() + File.separator;
        if (!file.getPath().startsWith(prefix) || !file.isFile()
                || file.length() <= 0 || file.length() > MAX_FILE_BYTES) return null;
        return file;
    }
}
