package tv.wanban.core.hall;

/** One active target, no pending callbacks tied to recycled card indices. */
final class HallMotion {
    private int index = -1;
    private String id;
    private long since;

    void focus(int next, String key, long now) {
        if (next == index && java.util.Objects.equals(key, id)) return;
        since = now;
        index = next;
        id = key;
    }

    float scale(long now, boolean lite, boolean pressed) {
        if (lite || index < 0) return 1;
        float remaining = 1 - Math.min(1, (now - since) / 160f);
        return (1 + (1 - remaining * remaining * remaining) / 12) * (pressed ? .98f : 1);
    }

    float glow(long now, boolean lite) { return 0; }

    boolean settled(long now) { return index >= 0 && now - since >= 180; }

    long next(long now, boolean lite) {
        if (index < 0) return Long.MAX_VALUE;
        long age = now - since;
        if (!lite && age < 160) return 16;
        if (age < 180) return 180 - age;
        return Long.MAX_VALUE;
    }
}
