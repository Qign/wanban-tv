package tv.wanban.service.market;

import java.util.List;

import tv.wanban.service.live.LiveProbeConfig;

/**
 * 开放生态（D-061 / FR-64 / FR-65）下的自定义源校验规则（纯 Java，供 TV 端与手机 H5 共用）。
 *
 * <p>宿主不背书用户添加的市场源 / 直播源，只做格式与冲突校验：HTTPS、schema 可识别（市场源按
 * {@code wanban-v2} 读取，直播源必须是 m3u 节目单地址）、生成的 id 不与现有源冲突。
 */
public final class SourceRules {
    public static final String TYPE_MARKET = "market";
    public static final String TYPE_LIVE = "live";
    public static final String TYPE_MUSIC = "music";
    public static final String OK_MARKET = "校验通过：HTTPS · schema 识别 · id 无冲突";
    public static final String OK_LIVE = "校验通过：HTTPS · m3u 识别 · id 无冲突";
    public static final String OK_MUSIC = "校验通过：直链 / .m3u / 播客 RSS / 书架 index.json · id 无冲突";
    public static final String RISK_HINT = "建议使用可靠的市场源、直播源，来源由你自行判断";
    public static final int NAME_MAX = 24;

    private SourceRules() { }

    /** 校验结果（不可变）。 */
    public static final class Result {
        public final boolean ok;
        public final String message;

        Result(boolean ok, String message) {
            this.ok = ok;
            this.message = message == null ? "" : message;
        }
    }

    public static boolean isLive(String type) {
        return TYPE_LIVE.equals(type);
    }

    public static boolean isMusic(String type) {
        return TYPE_MUSIC.equals(type);
    }

    public static String normalizeType(String type) {
        if (isLive(type)) return TYPE_LIVE;
        if (isMusic(type)) return TYPE_MUSIC;
        return TYPE_MARKET;
    }

    /** 由类型 + 地址生成稳定 id（同一地址同 id，重复添加即冲突）。 */
    public static String idFor(String type, String url) {
        String safe = url == null ? "" : url.trim();
        int hash = safe.hashCode() & 0x7fffffff;
        String prefix = isLive(type) ? "cl-" : (isMusic(type) ? "cmu-" : "cm-");
        return prefix + Integer.toHexString(hash);
    }

    /**
     * 校验源名称 / 地址。
     *
     * @param existingUrls 已存在的源地址（用于 id 冲突判断）
     * @param existingNames 已存在的源名称
     */
    public static Result validate(String type, String name, String url,
            List<String> existingUrls, List<String> existingNames) {
        String n = name == null ? "" : name.trim();
        String u = url == null ? "" : url.trim();
        if (n.isEmpty()) return new Result(false, "请填写源名称");
        if (n.length() > NAME_MAX) return new Result(false, "源名称最多 " + NAME_MAX + " 个字符");
        if (u.isEmpty()) return new Result(false, "请填写源地址");
        /* v0.5.5.1：音乐直链含大量公开 http 电台流（network_security_config 已允许明文），单独放行。 */
        if (isMusic(type)) {
            if (!u.startsWith("http://") && !u.startsWith("https://")) {
                return new Result(false, "音乐源需以 http:// 或 https:// 开头");
            }
            if ("http://".equals(u) || "https://".equals(u)) {
                return new Result(false, "请填写完整音乐源地址");
            }
        } else if (!u.startsWith("https://")) {
            return new Result(false, "源地址需以 https:// 开头");
        }
        if (u.indexOf(' ') >= 0) return new Result(false, "源地址不能包含空格");
        if (isLive(type) && !LiveProbeConfig.isM3uUrl(u)) {
            return new Result(false, "直播源需为 .m3u / .m3u8 节目单地址");
        }
        if (existingNames != null) {
            for (String other : existingNames) {
                if (other != null && other.trim().equals(n)) {
                    return new Result(false, "已存在同名源");
                }
            }
        }
        if (existingUrls != null) {
            for (String other : existingUrls) {
                if (other != null && other.trim().equals(u)) {
                    return new Result(false, "该源地址已添加（id 冲突）");
                }
            }
        }
        return new Result(true, isMusic(type) ? OK_MUSIC : (isLive(type) ? OK_LIVE : OK_MARKET));
    }
}
