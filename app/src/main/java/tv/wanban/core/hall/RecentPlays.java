package tv.wanban.core.hall;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Successful launches only; persisted independently from favorites and save data. */
public final class RecentPlays {
    public static final int MAX_ENTRIES = 40, VISIBLE_LIMIT = 6;
    public static final class Entry {
        public final String id;
        public final long lastPlayed, launches;
        Entry(String id, long lastPlayed, long launches) {
            this.id = id; this.lastPlayed = lastPlayed; this.launches = launches;
        }
    }
    private final List<Entry> entries = new ArrayList<>();

    public static RecentPlays fromStored(String stored) {
        RecentPlays out = new RecentPlays();
        if (stored == null) return out;
        for (String row : stored.split(";")) {
            String[] fields = row.split("[|]");
            if (fields.length != 3 || !validId(fields[0]) || out.find(fields[0]) != null) continue;
            try {
                long time = Long.parseLong(fields[1]), count = Long.parseLong(fields[2]);
                if (time >= 0 && count > 0) out.entries.add(new Entry(fields[0], time, count));
            } catch (NumberFormatException ignored) { }
            if (out.entries.size() == MAX_ENTRIES) break;
        }
        return out;
    }
    private static boolean validId(String id) {
        return HallModel.isKnownGame(id) && id.indexOf('|') < 0 && id.indexOf(';') < 0;
    }
    public Entry find(String id) {
        for (Entry entry : entries) if (entry.id.equals(id)) return entry;
        return null;
    }
    public void record(String id, long time) {
        if (!validId(id)) return;
        Entry previous = find(id);
        long count = previous == null ? 1 : previous.launches == Long.MAX_VALUE ? Long.MAX_VALUE : previous.launches + 1;
        entries.remove(previous);
        entries.add(0, new Entry(id, Math.max(0, time), count));
        while (entries.size() > MAX_ENTRIES) entries.remove(entries.size() - 1);
    }
    public void remove(String id) { entries.remove(find(id)); }
    public String[] visible(Collection<String> available) {
        return visible(available, VISIBLE_LIMIT);
    }
    public String[] visible(Collection<String> available, int columns) {
        List<String> ids = new ArrayList<>();
        for (Entry entry : entries) {
            if (available.contains(entry.id)) ids.add(entry.id);
            if (ids.size() >= columns) break;
        }
        return ids.toArray(new String[0]);
    }
    public String persist() {
        StringBuilder out = new StringBuilder();
        for (Entry entry : entries) {
            if (out.length() > 0) out.append(';');
            out.append(entry.id).append('|').append(entry.lastPlayed).append('|').append(entry.launches);
        }
        return out.toString();
    }
}
