package tv.wanban.core.hall;

import java.util.Locale;

/**
 * 应用详情卡「应用类型」标签（0.5.2.8 后续沟通 3）：按<b>载体</b>口径从现有元数据推导，
 * 不改清单 schema、不重打小应用包。
 *
 * <p>取值口径：
 * <ul>
 *   <li>已知 FC/NES → FC 经典；未知 EMU 只标模拟器游戏，具体平台由内容元数据提供</li>
 *   <li>内置离线 H5 → H5</li>
 *   <li>在线网页应用（{@code WEB} / {@code kind=web}）→ Web</li>
 *   <li>{@code DEX} + {@code type=game} → 小游戏；{@code DEX} + {@code type=app} → 小应用</li>
 * </ul>
 * 无法判定时返回空串，展示层不画标签。
 */
public final class DetailTypeLabel {
    public static final String FC = "FC 经典";
    public static final String MINI_GAME = "小游戏";
    public static final String MINI_APP = "小应用";
    public static final String WEB = "Web";
    public static final String H5 = "H5";

    private DetailTypeLabel() { }

    /**
     * @param metaKind   {@link tv.wanban.sdk.GameMetadata#kind}（web / fc / nes / app），可空
     * @param itemKind   清单条目 {@code kind}（DEX / WEB / EMU），可空
     * @param itemType   清单条目 {@code type}（game / app），可空
     * @param offlineWeb 是否为内置离线 H5（{@code WebGameModule.isOffline}）
     */
    public static String of(String metaKind, String itemKind, String itemType, boolean offlineWeb) {
        String mk = metaKind == null ? "" : metaKind.trim().toLowerCase(Locale.US);
        String ik = itemKind == null ? "" : itemKind.trim().toUpperCase(Locale.US);
        String it = itemType == null ? "" : itemType.trim().toLowerCase(Locale.US);
        if ("fc".equals(mk) || "nes".equals(mk)) return FC;
        if ("EMU".equals(ik)) return "模拟器游戏";
        if (offlineWeb) return H5;
        if ("WEB".equals(ik) || "web".equals(mk)) return WEB;
        if ("DEX".equals(ik) || "app".equals(mk)) return "game".equals(it) ? MINI_GAME : MINI_APP;
        return "";
    }
}
