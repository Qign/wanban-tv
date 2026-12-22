package tv.wanban.core.hall;
import tv.wanban.service.nes.NesHeader;
import tv.wanban.service.rom.RomEntry;

/**
 * A5.3: the one place that decides what the second line of a hall card says.
 *
 * <p>Formatting only — no Android types — so the four states (未下载 / 下载中 / 就绪 / 失败)
 * are unit-testable and cannot drift between the hall and the game screen.
 */
public final class HallCardText {
    /**
     * A5.3: four card states. Both spellings exist so callers read naturally
     * ({@code ST_*} for the state machine, bare names inside this formatter) —
     * they are the same values, not a second truth.
     */
    public static final int ST_MISSING = 0, ST_DOWNLOADING = 1, ST_READY = 2, ST_FAILED = 3;
    public static final int MISSING = ST_MISSING, DOWNLOADING = ST_DOWNLOADING,
            READY = ST_READY, FAILED = ST_FAILED;

    private HallCardText() { }

    public static String online(RomEntry entry, int state, int percent, String error) {
        if (entry == null) return "";
        if (state == DOWNLOADING) {
            int shown = Math.max(0, Math.min(99, percent));
            return "下载中 " + shown + "% · 返回键取消";
        }
        if (state == FAILED) return trim(error == null || error.isEmpty() ? "下载失败" : error, 14) + " · OK 重试";
        if (state == READY) {
            StringBuilder out = new StringBuilder(entry.label());
            NesHeader head = entry.header;
            out.append(" · ").append(sizeHint(entry.bytes));
            if (head != null && head.valid) {
                if (head.battery) out.append(" · 存档");
                out.append(" · M").append(head.mapper);
                String mark = head.marker();
                if (!mark.isEmpty()) out.append(" · ").append(mark);
            } else {
                out.append(" · 头部未识别");
            }
            return out.toString();
        }
        return entry.label() + " · 未下载 " + sizeHint(entry.bytes) + " · OK 下载";
    }

    public static String builtIn(String name, long bytes, NesHeader head) {
        StringBuilder out = new StringBuilder("内置 · ").append(sizeHint(bytes));
        if (head != null && head.valid) {
            out.append(head.battery ? " · 存档" : " · 无存档");
            out.append(" · M").append(head.mapper);
            String mark = head.marker();
            if (!mark.isEmpty()) out.append(" · ").append(mark);
        } else {
            out.append(" · 头部未识别");
        }
        return out.toString();
    }

    public static String sizeHint(long bytes) {
        if (bytes <= 0) return "体积未知";
        if (bytes >= 1048576L) {
            double value = Math.round(bytes / 1048576.0 * 10) / 10.0;
            return (value == Math.floor(value) ? String.valueOf((long) value) : String.valueOf(value)) + "M";
        }
        return Math.max(1L, Math.round(bytes / 1024.0)) + "K";
    }

    public static String trim(String text, int max) {
        if (text == null) return "";
        String clean = text.replace('\n', ' ').trim();
        if (clean.length() == 0) return "";
        return clean.length() <= max ? clean : clean.substring(0, max) + "…";
    }
}
