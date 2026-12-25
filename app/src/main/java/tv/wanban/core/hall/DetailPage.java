package tv.wanban.core.hall;

/**
 * v2 全屏应用详情页（规范 §14.10 / DS-04，画板 3982 / 4022 / 4060）的纯数据与九宫格焦点逻辑。
 *
 * <p>九宫格沿用暂停面板语言：格 196×160 r14，内边距 32、格间距 16（列 x=32/244/456，行 y=96/272/448，
 * 相对操作面板左上角）。v2.0 落位（D-052）：
 * <ul>
 *   <li>中上 {@link #CELL_FAVORITE} 收藏、左中 {@link #CELL_CLOSE} 关闭、右上 {@link #CELL_REMOVE} 移除（仅已安装）；</li>
 *   <li>正中 {@link #CELL_PRIMARY} 主键（打开 / 下载 / 下载更新 x.y.z），任何方向键一步可达；</li>
 *   <li>中下 {@link #CELL_OPEN} 立即打开（仅可更新态）。</li>
 * </ul>
 * 另含 FR-62「应用详情入口」三模式的取值与判定（纯逻辑，供设置页与 ArcadeView 共用、单测直测）。
 */
public final class DetailPage {
    /* ---------------- 三态 ---------------- */
    public static final int MODE_INSTALLED = 0;
    public static final int MODE_DOWNLOAD = 1;
    public static final int MODE_UPDATE = 2;

    /* ---------------- 九宫格键位 ---------------- */
    public static final int CELL_FAVORITE = 0;
    public static final int CELL_CLOSE = 1;
    public static final int CELL_REMOVE = 2;
    public static final int CELL_PRIMARY = 3;
    public static final int CELL_OPEN = 4;

    /** 面板内格左上角（画板 px），索引与 CELL_* 对应。 */
    public static final float[] CELL_X = {244f, 32f, 456f, 244f, 244f};
    public static final float[] CELL_Y = {96f, 272f, 96f, 272f, 448f};
    public static final float CELL_W = 196f;
    public static final float CELL_H = 160f;

    public static final String TITLE = "应用详情";
    public static final String CLOSE_LABEL = "关闭";
    public static final String OPEN_LABEL = "立即打开";

    /* ---------------- 应用详情入口（FR-62） ---------------- */
    public static final int ENTRY_DIRECT = 0;
    public static final int ENTRY_DETAIL = 1;
    public static final int ENTRY_SMART = 2;
    public static final int ENTRY_COUNT = 3;

    public static final String[] ENTRY_LABELS = {"直接进入应用", "先进入详情页", "智能详情页"};
    public static final String[] ENTRY_DESCS = {
            "点开即启动，不经过详情页，速度最快",
            "每次都先看详情，再按「打开」启动",
            "平时直接进入；检测到有更新时先进入详情页，其余与「直接进入应用」相同",
    };

    private DetailPage() { }

    public static String entryLabel(int mode) {
        return ENTRY_LABELS[Math.max(0, Math.min(ENTRY_COUNT - 1, mode))];
    }

    public static String entryDesc(int mode) {
        return ENTRY_DESCS[Math.max(0, Math.min(ENTRY_COUNT - 1, mode))];
    }

    public static int clampEntryMode(int mode) {
        return mode < 0 || mode >= ENTRY_COUNT ? ENTRY_SMART : mode;
    }

    /** 落盘 key → 模式；缺省 / 未知值回落默认「智能详情页」。 */
    public static int parseEntryMode(String stored) {
        if ("direct".equals(stored)) return ENTRY_DIRECT;
        if ("detail".equals(stored)) return ENTRY_DETAIL;
        return ENTRY_SMART;
    }

    public static String entryModeKey(int mode) {
        switch (clampEntryMode(mode)) {
            case ENTRY_DIRECT: return "direct";
            case ENTRY_DETAIL: return "detail";
            default: return "smart";
        }
    }

    /**
     * 已下载应用点按后是打开详情还是直接启动（FR-62）：
     * 未下载流程由调用方先行分流，本方法只处理已下载项。
     */
    public static boolean opensDetailForInstalled(int mode, boolean updatable) {
        switch (clampEntryMode(mode)) {
            case ENTRY_DIRECT: return false;
            case ENTRY_DETAIL: return true;
            default: return updatable; /* 智能详情页：仅最近刷新标记可更新时进详情 */
        }
    }

    /** 某格在当前状态下是否存在。 */
    public static boolean cellVisible(int cell, boolean hasRemove, boolean hasOpen) {
        switch (cell) {
            case CELL_FAVORITE:
            case CELL_CLOSE:
            case CELL_PRIMARY:
                return true;
            case CELL_REMOVE:
                return hasRemove;
            case CELL_OPEN:
                return hasOpen;
            default:
                return false;
        }
    }

    /**
     * 九宫格方向移动：列 c∈{0,1,2}、行 r∈{0,1,2}。
     * 环绕中心的四格（中上 / 左中 / 右上 / 中下）朝中心按一下即到正中主键；
     * 空格跳过或落回主键，外边界停住不循环。
     */
    public static int moveCell(int current, int dx, int dy, boolean hasRemove, boolean hasOpen) {
        if (!cellVisible(current, hasRemove, hasOpen)) return CELL_PRIMARY;
        if (dx == 0 && dy == 0) return current;
        switch (current) {
            case CELL_PRIMARY:
                if (dx < 0) return CELL_CLOSE;
                if (dx > 0) return hasRemove ? CELL_REMOVE : CELL_PRIMARY;
                if (dy < 0) return CELL_FAVORITE;
                if (dy > 0) return hasOpen ? CELL_OPEN : CELL_PRIMARY;
                return current;
            case CELL_FAVORITE:
                if (dy > 0) return CELL_PRIMARY;
                return current;
            case CELL_CLOSE:
                if (dx > 0) return CELL_PRIMARY;
                return current;
            case CELL_REMOVE:
                if (dy > 0) return CELL_PRIMARY;
                if (dx < 0) return CELL_FAVORITE;
                return current;
            case CELL_OPEN:
                if (dy < 0) return CELL_PRIMARY;
                return current;
            default:
                return CELL_PRIMARY;
        }
    }

    public static int cellCol(int cell) {
        if (cell == CELL_CLOSE) return 0;
        if (cell == CELL_REMOVE) return 2;
        return 1;
    }

    public static int cellRow(int cell) {
        if (cell == CELL_FAVORITE || cell == CELL_REMOVE) return 0;
        if (cell == CELL_OPEN) return 2;
        return 1;
    }

    /** 触摸命中：点 (px,py)（画板坐标系，已换算）落在哪个键上；未命中返回 -1。 */
    public static int cellAt(float panelBoardX, float panelBoardY, float bx, float by,
            boolean hasRemove, boolean hasOpen) {
        for (int i = 0; i < 5; i++) {
            if (!cellVisible(i, hasRemove, hasOpen)) continue;
            float l = panelBoardX + CELL_X[i], t = panelBoardY + CELL_Y[i];
            if (bx >= l && bx <= l + CELL_W && by >= t && by <= t + CELL_H) return i;
        }
        return -1;
    }

    /* ---------------- 文案 ---------------- */

    public static String favoriteLabel(boolean favorite) {
        return favorite ? "已收藏" : "收藏";
    }

    public static String removeLabel(boolean confirmArmed) {
        return confirmArmed ? "确认移除" : "移除";
    }

    public static String primaryLabel(int mode, String latestVersion, int percent, boolean downloading) {
        if (downloading) return "下载中 " + Math.max(0, percent) + "%";
        if (mode == MODE_UPDATE) {
            String v = latestVersion == null ? "" : latestVersion.trim();
            return v.isEmpty() ? "下载更新" : "下载更新 " + v;
        }
        if (mode == MODE_DOWNLOAD) return "下载";
        return "打开";
    }

    public static String statusLabel(int mode, boolean downloading, int percent) {
        if (downloading) return "下载中 " + Math.max(0, percent) + "%";
        if (mode == MODE_UPDATE) return "已安装 · 可更新";
        if (mode == MODE_DOWNLOAD) return "未安装";
        return "已安装";
    }

    public static String footnote(int mode, String currentVersion, String latestVersion) {
        String cur = currentVersion == null || currentVersion.isEmpty() ? "—" : currentVersion;
        if (mode == MODE_DOWNLOAD) return "下载完成后进入「我的」· 按 M 键也可收藏";
        if (mode == MODE_UPDATE) {
            String latest = latestVersion == null || latestVersion.isEmpty() ? "—" : latestVersion;
            return "当前版本 " + cur + " · 最新 " + latest + " · 更新保留存档";
        }
        return "当前版本 " + cur + " · 更新请在「设置 › 市场源管理」刷新";
    }
}
