package tv.wanban.service.music;

import java.util.ArrayList;
import java.util.List;

/**
 * 本地内置音乐源清单（v0.5.5.5 起）。
 *
 * <p>内置只有一条「中文电台书架」源：数据来自公开的 bb-radio-shelves 播客书架
 * （{@value #SHELVES_INDEX_URL}，每日健康检查、自动替换失效台），
 * 一个源下挂 10 个歌单（华语流行 / 全球热门 / 老歌怀旧 / 爵士 / 古典 / 电子 / 摇滚 / 轻音乐 / 儿歌 / 助眠），
 * 每个歌单 10 个电台直播流。原先的英文「电台直链」合集与「中文播客 RSS」合集已撤掉；
 * 播客 RSS 留给用户在「设置 › 源管理 › 音乐源 › 添加源」自行粘贴（1 个 RSS = 1 个歌单）。
 */
public final class MusicPresets {
    /** 内置书架合集源地址（非真实 URL，仅作为内置源的稳定标识，不参与校验与网络请求）。 */
    public static final String PRESET_SHELVES = "wanban-preset://shelves";
    public static final String ID_SHELVES = "cmu-preset-shelves";
    public static final String NAME_SHELVES = "中文电台书架";
    /** 书架索引真实地址。 */
    public static final String SHELVES_INDEX_URL =
            "https://xinjiebi.github.io/bb-radio-shelves/shelves/index.json";

    /** 一条内置源：设置页音乐源列表里的一行。 */
    public static final class Bundle {
        public final String id;
        public final String name;
        public final String uri;
        public final String desc;

        Bundle(String id, String name, String uri, String desc) {
            this.id = id;
            this.name = name;
            this.uri = uri;
            this.desc = desc;
        }
    }

    private MusicPresets() { }

    /** 内置源清单（只有书架这一条）。 */
    public static List<Bundle> bundles() {
        List<Bundle> out = new ArrayList<Bundle>();
        out.add(new Bundle(ID_SHELVES, NAME_SHELVES, PRESET_SHELVES,
                "播客书架 · 10 个歌单（华语流行 / 老歌怀旧 / 爵士 / 古典 …）· 点行选歌单"));
        return out;
    }

    public static boolean isPreset(String uri) {
        return uri != null && PRESET_SHELVES.equals(uri.trim());
    }

    /** 按合集地址取内置源；非内置源返回 null。 */
    public static Bundle bundleFor(String uri) {
        if (uri == null) return null;
        String u = uri.trim();
        for (Bundle b : bundles()) if (b.uri.equals(u)) return b;
        return null;
    }

    /** 内置源 id → 内置源（给设置页文案用）。 */
    public static Bundle bundleById(String id) {
        if (id == null) return null;
        for (Bundle b : bundles()) if (b.id.equals(id)) return b;
        return null;
    }

    /** 内置占位地址换成真实数据地址；普通源原样返回。 */
    public static String resolveUrl(String uri) {
        if (uri == null) return "";
        String u = uri.trim();
        return isPreset(u) ? SHELVES_INDEX_URL : u;
    }
}
