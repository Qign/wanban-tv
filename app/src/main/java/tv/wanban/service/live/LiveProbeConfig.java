package tv.wanban.service.live;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import tv.wanban.service.market.MiniJson;

/**
 * 直播解码验证清单解析器（宿主只保存清单地址，不内置任何 m3u8 流链接）。
 *
 * <p>清单真源在分发仓库 {@code wanban-apps/live-probe.json}，与 {@code fc-rom.json} /
 * {@code webapps.json} 同为「在线拉取 + 缓存 + 跳过坏条目」口径。本类保持纯 Java 以便单测。
 */
public final class LiveProbeConfig {
    public static final int VERSION = 1;
    public static final String MANIFEST_URL =
            "https://raw.githubusercontent.com/Qign/wanban-apps/main/live-probe.json";
    public static final String PROXY_URL =
            "https://gh-proxy.com/raw.githubusercontent.com/Qign/wanban-apps/main/live-probe.json";

    private static final int MAX_ITEMS = 12;
    private static final int MAX_URL = 1024;

    public static final class Channel {
        public final String id;
        public final String name;
        public final String url;

        public Channel(String id, String name, String url) {
            this.id = id;
            this.name = name;
            this.url = url;
        }
    }

    private LiveProbeConfig() { }

    /** 解析清单；坏条目跳过并写 warnings，整份 schema 不对时抛 ParseException。 */
    public static List<Channel> parse(String json, List<String> warnings) throws MiniJson.ParseException {
        if (warnings == null) warnings = new ArrayList<String>();
        if (json == null || json.trim().isEmpty()) return Collections.emptyList();
        Map<String, Object> root = MiniJson.parseObject(json);
        if (MiniJson.integer(root, "version", 0) != VERSION) {
            throw new MiniJson.ParseException("live-probe version must be " + VERSION);
        }
        List<Object> rows = MiniJson.list(root, "items");
        if (rows == null || rows.isEmpty()) return Collections.emptyList();
        List<Channel> out = new ArrayList<Channel>();
        for (Object raw : rows) {
            if (out.size() >= MAX_ITEMS) break;
            if (!(raw instanceof Map)) { warnings.add("channel skipped: not an object"); continue; }
            @SuppressWarnings("unchecked") Map<String, Object> row = (Map<String, Object>) raw;
            String id = MiniJson.str(row, "id", "").trim();
            String name = MiniJson.str(row, "name", "").trim();
            String url = MiniJson.str(row, "url", "").trim();
            if (id.isEmpty() || name.isEmpty() || !isM3u8Url(url)) {
                warnings.add("channel skipped: " + id);
                continue;
            }
            boolean duplicate = false;
            for (Channel other : out) if (other.id.equals(id)) { duplicate = true; break; }
            if (duplicate) { warnings.add("duplicate channel id: " + id); continue; }
            out.add(new Channel(id, name, url));
        }
        return out;
    }

    /** 只接受 http/https 的 m3u8 地址；query 允许（防盗链参数常见）。 */
    public static boolean isM3u8Url(String url) {
        if (url == null || url.isEmpty() || url.length() > MAX_URL) return false;
        String lower = url.toLowerCase(Locale.US);
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return false;
        int cut = lower.indexOf('?');
        String path = cut >= 0 ? lower.substring(0, cut) : lower;
        int hash = path.indexOf('#');
        if (hash >= 0) path = path.substring(0, hash);
        return path.endsWith(".m3u8");
    }
}
