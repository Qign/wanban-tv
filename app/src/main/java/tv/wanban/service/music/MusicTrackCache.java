package tv.wanban.service.music;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import tv.wanban.service.market.AtomicText;
import tv.wanban.service.market.MiniJson;

/** Caches directory metadata only; audio is streamed by the player. Disk work stays on music IO. */
public final class MusicTrackCache {
    static final long FRESH_MS = 30L * 60 * 1000;
    private static final int LIMIT = 24;
    public static final class Entry {
        public final List<MusicTrack> tracks;
        public final long savedAt;
        Entry(List<MusicTrack> tracks, long savedAt) {
            this.tracks = Collections.unmodifiableList(new ArrayList<>(tracks));
            this.savedAt = savedAt;
        }
        public boolean fresh(long now) { return now >= savedAt && now - savedAt < FRESH_MS; }
    }
    private final File directory;
    private final Map<String, Entry> memory = new LinkedHashMap<String, Entry>(32, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, MusicTrackCache.Entry> e) { return size() > LIMIT; }
    };
    public MusicTrackCache(File cacheDir) { directory = new File(cacheDir, "music-tracks"); }
    private String key(MusicPlaylist p) { return p.sourceId + "\n" + p.id + "\n" + p.url + "\n" + p.kind; }
    private File file(String key) {
        return new File(directory, UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)) + ".json");
    }
    public Entry peek(MusicPlaylist p) { synchronized(memory) { return memory.get(key(p)); } }
    public Entry read(MusicPlaylist p) {
        String key = key(p);
        Entry found = peek(p);
        if (found != null) return found;
        File file = file(key);
        if (!file.isFile() || file.length() > 2 * 1024 * 1024) return null;
        try {
            Map<String, Object> json = MiniJson.parseObject(AtomicText.read(file));
            if (!key.equals(MiniJson.str(json, "key", ""))) return null;
            List<Object> raw = MiniJson.list(json, "tracks");
            if (raw == null) return null;
            List<MusicTrack> tracks = new ArrayList<>();
            for (Object item : raw) if (item instanceof Map) {
                @SuppressWarnings("unchecked") Map<String, Object> row = (Map<String, Object>) item;
                String url = MiniJson.str(row, "url", "");
                if (MusicParser.isPlayableUrl(url)) tracks.add(new MusicTrack(p.sourceId,
                        MiniJson.str(row, "title", ""), url, MiniJson.integer(row, "kind", 0),
                        MiniJson.str(row, "headers", "")));
            }
            if (tracks.isEmpty()) return null;
            Entry entry = new Entry(tracks, Long.parseLong(MiniJson.str(json, "savedAt", "0")));
            synchronized(memory) { memory.put(key, entry); }
            return entry;
        } catch (Exception ignored) { return null; }
    }
    public void put(MusicPlaylist p, List<MusicTrack> tracks, long now) {
        if (tracks == null || tracks.isEmpty()) return; // A failed refresh never erases a usable directory.
        String key = key(p);
        Entry entry = new Entry(tracks, now);
        synchronized(memory) { memory.put(key, entry); }
        StringBuilder json = new StringBuilder("{\"key\":").append(quote(key))
                .append(",\"savedAt\":").append(quote(Long.toString(now))).append(",\"tracks\":[");
        for (int i = 0; i < entry.tracks.size(); i++) {
            MusicTrack t = entry.tracks.get(i);
            if (i > 0) json.append(',');
            json.append("{\"title\":").append(quote(t.title)).append(",\"url\":").append(quote(t.url))
                    .append(",\"kind\":").append(t.kind).append(",\"headers\":").append(quote(t.headers)).append('}');
        }
        AtomicText.write(file(key), json.append("]}").toString());
        File[] files = directory.listFiles((dir, name) -> name.endsWith(".json"));
        if (files != null && files.length > LIMIT) {
            java.util.Arrays.sort(files, (a,b) -> Long.compare(a.lastModified(),b.lastModified()));
            for (int i = 0; i < files.length - LIMIT; i++) files[i].delete();
        }
    }
    private static String quote(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '"' || ch == '\\') out.append('\\').append(ch);
            else if (ch < 32) out.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) ch));
            else out.append(ch);
        }
        return out.append('"').toString();
    }
}
