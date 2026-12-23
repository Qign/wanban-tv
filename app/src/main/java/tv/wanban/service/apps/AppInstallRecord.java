package tv.wanban.service.apps;

import java.util.Map;

import tv.wanban.service.market.MiniJson;

/**
 * 一个小应用的安装事实记录，落在 {@code files/apps/<id>/installed.json}。
 *
 * <p>{@code active} 是当前生效版本，{@code previous} 是保留下来用于自动回滚的上一版；
 * 两份版本目录并在磁盘上，存档 / 分数放在 {@link AppDataStore}（与版本无关），更新不丢。
 */
public final class AppInstallRecord {
    public final String active;
    public final String previous;
    public final String sourceId;
    public final long installedAt;

    public AppInstallRecord(String active, String previous, String sourceId, long installedAt) {
        this.active = active == null ? "" : active;
        this.previous = previous == null ? "" : previous;
        this.sourceId = sourceId == null ? "" : sourceId;
        this.installedAt = installedAt;
    }

    public String toJson() {
        return "{\"active\":\"" + escape(active) + "\",\"previous\":\"" + escape(previous)
                + "\",\"sourceId\":\"" + escape(sourceId) + "\",\"installedAt\":" + installedAt + "}";
    }

    /** 解析失败或字段缺失返回 null，由调用方按「无记录」从目录兜底。 */
    public static AppInstallRecord parse(String json) {
        if (json == null || json.trim().isEmpty()) return null;
        try {
            Map<String, Object> root = MiniJson.parseObject(json);
            String active = MiniJson.str(root, "active", "");
            if (active.isEmpty()) return null;
            return new AppInstallRecord(active, MiniJson.str(root, "previous", ""),
                    MiniJson.str(root, "sourceId", ""), MiniJson.number(root, "installedAt", 0L));
        } catch (Exception bad) {
            return null;
        }
    }

    private static String escape(String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '"' || ch == '\\') out.append('\\');
            out.append(ch);
        }
        return out.toString();
    }
}
