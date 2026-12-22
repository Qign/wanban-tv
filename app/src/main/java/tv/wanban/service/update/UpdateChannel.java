package tv.wanban.service.update;

/**
 * v0.4.1：更新通道。
 *
 * <p>设计稿口径是「更新通道（仅正式版）/（正式版+Beta）」两段。Beta 通道已开放：
 * 正式版只查 GitHub latest release（自动排除 prerelease）；Beta 查 releases 列表，
 * 连 Pre-release 一起参与挑选（见 {@link GitHubUpdater#checkUrl(UpdateChannel)} 与
 * {@link ReleaseInfo#parseList(String, UpdateChannel)}）。
 */
public enum UpdateChannel {
    /** 正式版：走现有 GitHub latest release。 */
    STABLE("stable", "正式版", true),
    /** Beta 版：查 releases 列表，包含 Pre-release。 */
    BETA("beta", "Beta", true);

    /** 分段控件上的两段文字（设计稿原文）。 */
    public static final String OPTION_STABLE = "仅正式版";
    public static final String OPTION_BETA = "正式版+Beta";

    private final String id;
    private final String label;
    private final boolean available;

    UpdateChannel(String id, String label, boolean available) {
        this.id = id;
        this.label = label;
        this.available = available;
    }

    public String id() {
        return id;
    }

    /** 卡片上「· 正式版 / · Beta」用的那一段文字。 */
    public String label() {
        return label;
    }

    /** 通道是否已经有可用的下载来源。 */
    public boolean available() {
        return available;
    }

    /** 遥控器能不能把焦点落到这个通道上。 */
    public boolean selectable() {
        return available;
    }

    /** 置灰时的说明文案；可用的通道返回空串。 */
    public String unavailableNote() {
        return available ? "" : "暂未开放";
    }

    /** 持久化值反解；脏数据一律回到正式版，不允许出现「无通道」这种中间态。 */
    public static UpdateChannel of(String id) {
        if (id != null) {
            for (UpdateChannel channel : values()) {
                if (channel.id.equals(id)) return channel;
            }
        }
        return STABLE;
    }

    /** 从当前通道切到另一条；切不过去（对方不可用）时原样返回。 */
    public UpdateChannel toggle() {
        UpdateChannel other = this == STABLE ? BETA : STABLE;
        return other.available() ? other : this;
    }
}
