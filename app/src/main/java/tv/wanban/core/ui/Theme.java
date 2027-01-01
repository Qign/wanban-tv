package tv.wanban.core.ui;

/**
 * 大厅主题预设（多色主题，2026-12-29 新增；对应设计稿 {@code UI/wanban-tv-ui-v2.figcraft} 的
 * {@code 04_配色方案} 页与 Tokens 变量集合的 4 个 mode）。
 *
 * <p>每套主题只改 4 个语义色，结构性暗色底 / 文字色阶 / 琥珀提示色 / 状态红保持中性不变：
 * <ul>
 *   <li>{@link #primary} → {@code brand/primary}：焦点描边、主按钮、选中 tab 字与下划线、下载中状态点；</li>
 *   <li>{@link #success} → {@code status/success}：已安装 / 开启等正向状态；</li>
 *   <li>{@link #bgSelected} → {@code bg/selected}：选中行 / 签页底；</li>
 *   <li>{@link #bgFocus} → {@code bg/focus}：聚焦卡片提亮底。</li>
 * </ul>
 *
 * <p>作用范围只限「大厅壳」（大厅、设置、详情、弹层、音乐面板）。小应用（{@code AppPalette} /
 * {@code GamePalette}）与手机手柄浮层是外置配色，不参与主题，分别用各自的固定常量。
 */
public final class Theme {
    private Theme(String id, String label, int primary, int success, int bgSelected, int bgFocus) {
        this.id = id;
        this.label = label;
        this.primary = primary;
        this.success = success;
        this.bgSelected = bgSelected;
        this.bgFocus = bgFocus;
    }

    /** 默认主题（= 既有蓝色配色）。 */
    public static final Theme BLUE = new Theme("blue", "极光蓝",
            0xFF6E7CFF, 0xFF4ADE9B, 0xFF2A3345, 0xFF222A3A);
    public static final Theme GREEN = new Theme("green", "松绿",
            0xFF5AC97C, 0xFF3FD4C0, 0xFF22372D, 0xFF1C2C25);
    public static final Theme PINK = new Theme("pink", "樱粉",
            0xFFEE7BB0, 0xFF45D0A8, 0xFF3A2432, 0xFF2A1C24);
    public static final Theme NEUTRAL = new Theme("neutral", "中性冷银",
            0xFFD5DCE8, 0xFF6AD6A6, 0xFF2C3341, 0xFF232A36);

    /** 全部预设（顺序即设置页弹窗顺序，blue 固定在下标 0）。 */
    public static final Theme[] ALL = { BLUE, GREEN, PINK, NEUTRAL };
    public static final Theme DEFAULT = BLUE;

    public final String id;
    public final String label;
    public final int primary;
    public final int success;
    public final int bgSelected;
    public final int bgFocus;

    /** 把本主题写入 {@link UiTokens}（立即生效，不需要重建界面）。 */
    public void apply() {
        UiTokens.applyTheme(primary, success, bgSelected, bgFocus);
    }

    /** 无选择记录时采用新版默认，旧 ID 继续按原有规则解释。 */
    public static Theme forHost(String storedId) {
        return storedId == null ? NEUTRAL : byId(storedId);
    }

    /** 按下标取预设（越界回落到默认主题）。 */
    public static Theme byIndex(int index) {
        if (index < 0 || index >= ALL.length) return DEFAULT;
        return ALL[index];
    }

    /** 按持久化 id 取预设（空 / 未知 id 回落默认主题，保证升级与脏数据安全）。 */
    public static Theme byId(String id) {
        if (id != null) {
            for (Theme t : ALL) {
                if (t.id.equals(id)) return t;
            }
        }
        return DEFAULT;
    }

    /** 在 {@link #ALL} 中的下标；未知 id 返回默认主题下标。 */
    public static int indexOf(String id) {
        Theme t = byId(id);
        for (int i = 0; i < ALL.length; i++) {
            if (ALL[i] == t) return i;
        }
        return 0;
    }
}
