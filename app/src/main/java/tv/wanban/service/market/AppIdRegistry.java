package tv.wanban.service.market;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * C-01 §4.4: persistent map from the canonical string id to the host's internal int slot.
 *
 * <p>The host keys favorites, saves and cards by {@code int}, but the source manifests
 * only own string ids. The mapping is written once and frozen: FC slugs from
 * {@code fc-rom.json} take {@code 100 + order} on first sight (so the existing 0.4.0.4
 * installs keep their slots), distributed mini-apps take {@code 300..499} in order.
 * Inserting or re-ordering a manifest row never moves an existing slot; an id that was
 * handed out once is never reused, even after uninstall.
 *
 * <p>Stored at {@code files/apps/registry.json}. Pure {@code java.io} + {@link MiniJson}
 * so the allocation rules are unit-testable off-device.
 */
public final class AppIdRegistry {
    public static final int FC_MIN = 100, FC_MAX = 299;
    public static final int APP_MIN = 300, APP_MAX = 499;

    private static final String FILE_NAME = "apps/registry.json";

    public static boolean isFcSlot(int slot) { return slot >= FC_MIN && slot <= FC_MAX; }

    public static boolean isAppSlot(int slot) { return slot >= APP_MIN && slot <= APP_MAX; }

    private final File file;
    private final Map<String, Integer> slots = new LinkedHashMap<String, Integer>();
    private final Map<Integer, String> bySlot = new LinkedHashMap<Integer, String>();
    private int nextSlot = APP_MIN;

    private AppIdRegistry(File file) {
        this.file = file;
        read();
    }

    public static synchronized AppIdRegistry load(Context context) {
        return new AppIdRegistry(new File(context.getApplicationContext().getFilesDir(), FILE_NAME));
    }

    /** Test / CLI entry: a registry backed by an arbitrary file. */
    public static AppIdRegistry forFile(File file) {
        return new AppIdRegistry(file);
    }

    public synchronized int slotOf(String id) {
        Integer slot = id == null ? null : slots.get(id);
        return slot == null ? -1 : slot;
    }

    public synchronized String idOf(int slot) {
        return bySlot.get(slot);
    }

    public synchronized int size() { return slots.size(); }

    /**
     * FC slug: keep the frozen slot, otherwise take {@code 100 + orderIndex} when free,
     * else the lowest free FC slot. Never crosses into the app range.
     */
    public synchronized int slotOfFc(String slug, int orderIndex) {
        if (slug == null || slug.isEmpty()) return -1;
        Integer existing = slots.get(slug);
        if (existing != null) return existing;
        int candidate = FC_MIN + Math.max(0, orderIndex);
        if (candidate > FC_MAX || bySlot.containsKey(candidate)) candidate = freeSlot(FC_MIN, FC_MAX);
        if (candidate < 0) return -1;
        assign(slug, candidate);
        return candidate;
    }

    /** Distributed mini-app id: allocate from {@code 300..499}, only growing. */
    public synchronized int slotOfApp(String id) {
        if (id == null || id.isEmpty()) return -1;
        Integer existing = slots.get(id);
        if (existing != null) return existing;
        int candidate = freeSlot(Math.max(APP_MIN, nextSlot), APP_MAX);
        if (candidate < 0) candidate = freeSlot(APP_MIN, APP_MAX);
        if (candidate < 0) return -1;
        nextSlot = Math.max(nextSlot, candidate + 1);
        assign(id, candidate);
        return candidate;
    }

    private int freeSlot(int from, int to) {
        for (int slot = Math.max(from, 0); slot <= to; slot++) if (!bySlot.containsKey(slot)) return slot;
        return -1;
    }

    private void assign(String id, int slot) {
        slots.put(id, Integer.valueOf(slot));
        bySlot.put(Integer.valueOf(slot), id);
        if (slot >= APP_MIN) nextSlot = Math.max(nextSlot, slot + 1);
        save();
    }

    /* ---------------- persistence ---------------- */

    private void read() {
        if (file == null || !file.isFile()) return;
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int got;
            while ((got = in.read(buffer)) > 0) out.write(buffer, 0, got);
            Map<String, Object> root = MiniJson.parseObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
            nextSlot = Math.max(APP_MIN, MiniJson.integer(root, "nextSlot", APP_MIN));
            Map<String, Object> stored = MiniJson.obj(root, "slots");
            if (stored != null) {
                for (Map.Entry<String, Object> row : stored.entrySet()) {
                    if (!(row.getValue() instanceof Number)) continue;
                    int slot = ((Number) row.getValue()).intValue();
                    if (slot < 0 || bySlot.containsKey(slot)) continue;
                    slots.put(row.getKey(), Integer.valueOf(slot));
                    bySlot.put(Integer.valueOf(slot), row.getKey());
                    if (slot >= APP_MIN) nextSlot = Math.max(nextSlot, slot + 1);
                }
            }
        } catch (Exception error) {
            /* A corrupt registry must not brick the hall; keep what parsed so far. */
            android.util.Log.e("WanbanMarket", "registry unreadable: " + error);
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
        }
    }

    private void save() {
        if (file == null) return;
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            StringBuilder json = new StringBuilder();
            json.append("{\n  \"version\": 1,\n  \"nextSlot\": ").append(nextSlot).append(",\n  \"slots\": {");
            boolean first = true;
            for (Map.Entry<String, Integer> row : slots.entrySet()) {
                json.append(first ? "\n    " : ",\n    ");
                first = false;
                json.append('"').append(escape(row.getKey())).append("\": ").append(row.getValue());
            }
            json.append(first ? "}\n}\n" : "\n  }\n}\n");
            File tmp = new File(file.getAbsolutePath() + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                out.write(json.toString().getBytes(StandardCharsets.UTF_8));
                out.flush();
            } finally {
                out.close();
            }
            if (file.exists()) file.delete();
            if (!tmp.renameTo(file)) {
                android.util.Log.e("WanbanMarket", "registry rename failed");
            }
        } catch (Exception error) {
            android.util.Log.e("WanbanMarket", "registry unwritable: " + error);
        }
    }

    private static String escape(String text) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '"' || ch == '\\') out.append('\\').append(ch);
            else if (ch < 0x20) out.append(String.format("\\u%04x", (int) ch));
            else out.append(ch);
        }
        return out.toString();
    }
}
