package tv.wanban.core.hall;
import tv.wanban.service.nes.NesHeader;
import tv.wanban.service.rom.RomEntry;

/**
 * A5.3: the one place that decides what the second line of a hall card says.
 *
 * <p>Formatting only — no Android types — so the card states (未下载 / 下载中 / 就绪 / 失败，
 * 小应用另有「可更新」) are unit-testable and cannot drift between the hall and the game screen.
 */
public final class HallCardText {
    /**
     * 卡片状态。Both spellings exist so callers read naturally
     * ({@code ST_*} for the state machine, bare names inside this formatter) —
     * they are the same values, not a second truth.
     */
    public static final int ST_MISSING = 0, ST_DOWNLOADING = 1, ST_READY = 2, ST_FAILED = 3,
            ST_UPDATABLE = 4;
    public static final int MISSING = ST_MISSING, DOWNLOADING = ST_DOWNLOADING,
            READY = ST_READY, FAILED = ST_FAILED, UPDATABLE = ST_UPDATABLE;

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

    /**
     * 分发小应用卡片第二行：五态文案统一在这里拼，AppLibrary 只负责给状态与版本号。
     *
     * @param updating 下载中是否为「更新已装旧版」（与首次安装的「安装中」区分）
     * @param error    更新失败但旧版仍可玩时，状态保持可更新、文案退成「更新失败 · OK 重试」
     */
    public static String app(int state, String activeVersion, String latestVersion, long bytes,
                             int percent, boolean updating, String error) {
        if (state == DOWNLOADING) {
            int shown = Math.max(0, Math.min(99, percent));
            return (updating ? "更新中 " : "安装中 ") + shown + "% · 返回键取消";
        }
        if (state == FAILED) {
            return trim(error == null || error.isEmpty() ? "安装失败" : error, 8) + " · OK 重试";
        }
        if (state == UPDATABLE) {
            if (error != null && !error.isEmpty()) return "更新失败 · OK 重试";
            /* 卡片第二行只有约 180px：状态必须放在最前，避免被 fitText 截断吃掉「可更新」。 */
            return "可更新至 v" + latestVersion + " · " + sizeHint(bytes);
        }
        if (state == READY) {
            return "v" + activeVersion + " · " + sizeHint(bytes) + " · 已安装";
        }
        return "v" + latestVersion + " · " + sizeHint(bytes) + " · OK 安装";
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
