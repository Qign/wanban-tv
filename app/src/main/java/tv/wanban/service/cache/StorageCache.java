package tv.wanban.service.cache;

import java.io.File;

/**
 * v0.5.4.2：设置页「存储与缓存」——统计并清理三类可再生缓存（纯 Java，供单测）：
 * <ul>
 *   <li>图片缓存：{@code files/market/art}（封面 / 图标，已由 AppArtwork 做白名单 + 30 天 / 16MB 治理）；</li>
 *   <li>市场清单缓存：{@code files/market/*.json}（小应用索引、FC 精选 / 全量清单、检查结果）；</li>
 *   <li>直播节目单缓存：{@code files/live/iptv.m3u}（直播页拉到的 m3u 节目单文本）。</li>
 * </ul>
 * 只删缓存，不碰已安装的小应用 / ROM、存档、设置与源配置；清理后下次进入会重新拉取。
 */
public final class StorageCache {
    public static final int IMAGES = 0, INDEXES = 1, LIVE = 2, COUNT = 3;

    public static final String[] LABELS = {"图片缓存", "市场清单缓存", "直播节目单缓存"};
    public static final String[] DESCS = {
            "封面与图标（超期 / 超容量自动淘汰）",
            "小应用索引、FC 精选与全量清单",
            "m3u 节目单文本（下次进直播页重拉）",
    };

    private StorageCache() { }

    public static File imageDir(File filesDir) {
        return new File(new File(filesDir, "market"), "art");
    }

    public static File indexDir(File filesDir) {
        return new File(filesDir, "market");
    }

    public static File liveFile(File filesDir) {
        return new File(new File(filesDir, "live"), "iptv.m3u");
    }

    /** 三类缓存的 [images, indexes, live] 占用字节数。 */
    public static long[] summary(File filesDir) {
        long[] out = new long[COUNT];
        if (filesDir == null) return out;
        out[IMAGES] = dirSize(imageDir(filesDir));
        out[INDEXES] = jsonSize(indexDir(filesDir));
        File live = liveFile(filesDir);
        out[LIVE] = live.isFile() ? live.length() : 0L;
        return out;
    }

    public static long total(long[] sizes) {
        long sum = 0L;
        if (sizes == null) return 0L;
        for (long v : sizes) if (v > 0L) sum += v;
        return sum;
    }

    /** 清理全部三类缓存，返回清理前的占用（调用方据此提示「已清理 X」）。 */
    public static long[] clearAll(File filesDir) {
        long[] before = summary(filesDir);
        if (filesDir == null) return before;
        clearImages(filesDir);
        clearIndexes(filesDir);
        File live = liveFile(filesDir);
        if (live.isFile()) //noinspection ResultOfMethodCallIgnored
            live.delete();
        return before;
    }

    public static void clearImages(File filesDir) {
        deleteChildren(imageDir(filesDir));
    }

    public static void clearIndexes(File filesDir) {
        File dir = indexDir(filesDir);
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isFile() && f.getName().endsWith(".json")) //noinspection ResultOfMethodCallIgnored
                f.delete();
        }
    }

    private static void deleteChildren(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isFile()) //noinspection ResultOfMethodCallIgnored
                f.delete();
        }
    }

    private static long dirSize(File dir) {
        long sum = 0L;
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return 0L;
        for (File f : files) if (f.isFile()) sum += f.length();
        return sum;
    }

    private static long jsonSize(File dir) {
        long sum = 0L;
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return 0L;
        for (File f : files) {
            if (f.isFile() && f.getName().endsWith(".json")) sum += f.length();
        }
        return sum;
    }

    /** 体积文案：0 / 12K / 1.3M（与 HallCardText.sizeHint 口径一致）。 */
    public static String format(long bytes) {
        if (bytes <= 0L) return "0K";
        if (bytes >= 1048576L) {
            double value = Math.round(bytes / 1048576.0 * 10) / 10.0;
            return (value == Math.floor(value) ? String.valueOf((long) value) : String.valueOf(value)) + "M";
        }
        return Math.max(1L, Math.round(bytes / 1024.0)) + "K";
    }
}
