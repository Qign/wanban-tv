package tv.wanban.service.market;

import java.util.*;

/** Successful source snapshots only. Failed requests never move the baseline. */
public final class DiscoveryLedger {
    private final Map<String, Set<String>> snapshots = new LinkedHashMap<>();
    private final Set<String> recent = new LinkedHashSet<>(), pending = new LinkedHashSet<>();
    private boolean batch;
    public synchronized void begin() { pending.clear(); batch = true; }
    public synchronized void finish() {
        if (!pending.isEmpty()) { recent.clear(); recent.addAll(pending); }
        pending.clear(); batch = false;
    }
    public synchronized void success(String source, Collection<String> ids) {
        Set<String> next = new LinkedHashSet<>(ids), old = snapshots.put(source, next);
        if (old == null) return;
        Set<String> added = new LinkedHashSet<>(next); added.removeAll(old);
        if (batch) pending.addAll(added);
        else if (!added.isEmpty()) { recent.clear(); recent.addAll(added); }
    }
    public synchronized boolean hasSource(String id) { return snapshots.containsKey(id); }
    public synchronized boolean recent(String id) { return recent.contains(id); }
    public synchronized int count() { return recent.size(); }
    public synchronized String encode() {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, Set<String>> e : snapshots.entrySet())
            out.append(e.getKey()).append('\t').append(String.join(",", e.getValue())).append('\n');
        return out.append("@recent\t").append(String.join(",", recent)).append('\n').toString();
    }
    public synchronized void restore(String text) {
        snapshots.clear(); recent.clear();
        if (text == null) return;
        for (String line : text.split("\n")) {
            int tab = line.indexOf('\t'); if (tab < 0) continue;
            Set<String> ids = new LinkedHashSet<>();
            for (String id : line.substring(tab + 1).split(",")) if (!id.isEmpty()) ids.add(id);
            if (line.startsWith("@recent\t")) recent.addAll(ids);
            else snapshots.put(line.substring(0, tab), ids);
        }
    }
}
