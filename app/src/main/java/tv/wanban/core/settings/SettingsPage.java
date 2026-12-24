package tv.wanban.core.settings;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.service.update.UpdateChannel;
import tv.wanban.service.update.UpdatePhase;
import tv.wanban.service.update.UpdateState;

/**
 * v0.4.1：设置模块的纯数据模型（文案 / 行序 / 可聚焦项 / 取值），不含任何绘制。
 *
 * <p>为什么把文案与坐标口径全抽在这里：{@link SettingsScreen} 只负责画和接键，这样
 * 「Beta 通道置灰」「更新页四个状态各显示什么」这类规则都能脱离 Canvas 单测（见
 * {@code V0401UpdateFlowTest}）。
 *
 * <p>v0.4.1 相对旧版的改动（按设计稿）：首页从「单列七行」变成「左侧分类导航 + 右侧
 * 四行通用设置」，原来的版本号 / 检查更新 / 下载代理加速三行收进「版本与更新」子页。
 */
public final class SettingsPage {
    /* ---------------- 页面层级 ---------------- */

    /** 设置首页。 */
    static final int SCREEN_HOME = 0;
    /** 版本与更新子页（检查 / 下载 / 安装都在这一页内完成，不弹窗）。 */
    static final int SCREEN_UPDATE = 1;

    /* ---------------- 首页左导航分类 ---------------- */

    /* 页面级标题（设计稿原文），集中放这里，绘制与测试都取同一份文案。 */
    public static final String PAGE_HOME_TITLE = "设置";
    public static final String PAGE_HOME_SUB = "修改即时生效，无需二次确认";
    public static final String PAGE_UPDATE_TITLE = "版本与更新";
    static final String PAGE_UPDATE_SUB = "管理应用版本、检查更新与安装包下载";
    public static final String BREADCRUMB = PAGE_HOME_TITLE + "   ›   " + PAGE_UPDATE_TITLE;

    public static final int CATEGORY_GENERAL = 0;
    public static final int CATEGORY_UPDATE = 1;
    /** v0.5.2：扩展与插件分类。 */
    public static final int CATEGORY_PLUGINS = 2;
    public static final int CATEGORY_COUNT = 3;

    static final String CATEGORY_GENERAL_TITLE = "通用与操作";
    static final String CATEGORY_GENERAL_DESC = "音效 · 按键调试 · 手柄";
    static final String CATEGORY_UPDATE_TITLE = "版本与更新";
    public static final String CATEGORY_UPDATE_DESC = "版本号 · 检查 / 下载 / 安装";
    public static final String CATEGORY_PLUGINS_TITLE = "扩展与插件";
    static final String CATEGORY_PLUGINS_DESC = "手柄页面 · 布局 · 核心";

    /* ---------------- 扩展与插件分类（v0.5.2） ---------------- */

    public static final int PLUGIN_ROW_PAD = 0;
    public static final int PLUGIN_ROW_RESET = 1;
    public static final int PLUGIN_ROW_LAYOUT = 2;
    public static final int PLUGIN_ROW_LAYOUT_RESET = 3;
    public static final int PLUGIN_ROW_CORE = 4;
    public static final int PLUGIN_ROW_COUNT = 5;

    static final String PLUGIN_PAD_TITLE = "手机手柄 H5";
    static final String PLUGIN_PAD_DESC = "扫码手机手柄页面，支持在线更新";
    static final String PLUGIN_RESET_TITLE = "恢复内置手柄页";
    static final String PLUGIN_RESET_DESC = "移除在线页面，改回随包内置版本";
    static final String PLUGIN_LAYOUT_TITLE = "虚拟手柄布局";
    static final String PLUGIN_LAYOUT_DESC = "按钮位置与尺寸布局包，支持在线更新";
    static final String PLUGIN_LAYOUT_RESET_TITLE = "恢复内置布局";
    static final String PLUGIN_LAYOUT_RESET_DESC = "移除布局包，改回随包内置布局";
    static final String PLUGIN_CORE_TITLE = "模拟器核心";
    static final String PLUGIN_CORE_DESC = "按需下载模拟器核心（后续开放）";
    public static final String PLUGIN_SOON = "敬请期待";
    public static final String PLUGIN_PAD_BUILTIN = "内置版";
    public static final String PLUGIN_PAD_CHECKING = "检查中…";
    public static final String PLUGIN_PAD_DOWNLOADING = "下载中";
    public static final String PLUGIN_PAD_UPDATABLE = "可更新 v";
    public static final String PLUGIN_PAD_INSTALLED = "插件 v";
    public static final String PLUGIN_PAD_FAILED = "更新失败";

    /* ---------------- 首页右侧四行 ---------------- */

    public static final int HOME_ROW_SOUND = 0;
    public static final int HOME_ROW_KEY_DEBUG = 1;
    public static final int HOME_ROW_PHONE_DIR = 2;
    public static final int HOME_ROW_PHONE_PAD = 3;
    public static final int HOME_ROW_COUNT = 4;

    /** 版本与更新分类右栏两行：0 = 进入「版本与更新」子页，1 = 检查小应用更新。 */
    public static final int UPDATE_ROW_MINI = 1;
    public static final int UPDATE_ROW_COUNT = 2;
    public static final String UPDATE_MINI_TITLE = "小应用更新";
    public static final String UPDATE_MINI_DESC = "检查已安装的小应用是否有新版本";
    public static final String UPDATE_MINI_CHECKING = "检查中…";
    public static final String UPDATE_MINI_UNCHECKED = "尚未检查";
    public static final String UPDATE_MINI_FAILED = "检查失败";
    public static final String UPDATE_MINI_LATEST = "已是最新";

    /** 首页可聚焦项总数：两个分类导航 + 四行设置。 */
    public static final int HOME_FOCUS_COUNT = CATEGORY_COUNT + HOME_ROW_COUNT;

    /* ---------------- 版本与更新页可聚焦项 ---------------- */

    public static final int FOCUS_CHECK = 0;
    public static final int FOCUS_ACTION = 1;
    public static final int FOCUS_CHANNEL = 2;
    static final int FOCUS_AUTO = 3;
    static final int FOCUS_PROXY = 4;
    /** 左侧「通用与操作」返回入口（遥控器按左键聚焦、按 OK 回首页）。 */
    public static final int FOCUS_BACK = 5;

    /* ---------------- 更新页文案 ---------------- */

    public static final String TEXT_CHECK = "检查更新";
    public static final String TEXT_CHECKING = "检查中…";
    public static final String TEXT_DOWNLOAD = "立即下载";
    public static final String TEXT_REDOWNLOAD = "重新下载";
    /** Ready 态按钮按用户口径用画板原文「安装更新」。 */
    public static final String TEXT_INSTALL = "安装更新";
    static final String TEXT_CHANNEL_TITLE = "更新通道";
    static final String TEXT_CHANNEL_HINT = "新版本仅在所选通道内检测";
    static final String TEXT_AUTO_TITLE = "自动检查更新";
    static final String TEXT_AUTO_HINT = "每日首次启动时检查，不打扰观看";
    static final String TEXT_PROXY_TITLE = "下载代理加速";
    static final String TEXT_NOT_CHECKED = "尚未检查更新";
    static final String TEXT_BETA_LOCKED = "Beta 通道暂不可用";
    static final String TEXT_DOWNLOADING_HINT = "下载中，可在下方卡片查看进度";
    static final String TEXT_INSTALL_NEED_PERMISSION = "请先允许安装未知应用";

    /* ---------------- 首页静态页脚（设计稿原文，不接真实网络/代理状态） ---------------- */

    public static final String HOME_FOOT = "";

    /* ---------------- 手机手柄状态文案（沿用旧口径，供 ArcadeView 取值） ---------------- */

    static final String PHONE_PAD_OFF = "关";
    public static final String PHONE_PAD_IDLE = "未连接";

    /* ---------------- 首页取值 ---------------- */

    public static String title(int row) {
        switch (row) {
            case HOME_ROW_SOUND: return "音效";
            case HOME_ROW_KEY_DEBUG: return "按键调试";
            case HOME_ROW_PHONE_DIR: return "手机方向键";
            case HOME_ROW_PHONE_PAD: return "手机手柄";
            default: return "";
        }
    }

    public static String desc(int row) {
        switch (row) {
            case HOME_ROW_SOUND: return "启动音效与按键反馈音";
            case HOME_ROW_KEY_DEBUG: return "显示按键映射与调试信息";
            case HOME_ROW_PHONE_DIR: return "手机控制端虚拟键布局";
            case HOME_ROW_PHONE_PAD: return "扫码连接手机作为手柄";
            default: return "";
        }
    }

    public static boolean homeRowToggle(int row) {
        return true;
    }

    public static String homeValue(int row, boolean soundOn, boolean keyDebug, boolean stick,
            boolean phonePadOn, String phonePadStatus) {
        switch (row) {
            case HOME_ROW_SOUND: return soundOn ? "开启" : "关闭";
            case HOME_ROW_KEY_DEBUG: return keyDebug ? "开启" : "关闭";
            case HOME_ROW_PHONE_DIR: return stick ? "摇杆版" : "方向键版";
            case HOME_ROW_PHONE_PAD: {
                if (!phonePadOn) return "已关闭";
                return phonePadStatus == null || phonePadStatus.isEmpty() ? "未连接" : phonePadStatus;
            }
            default: return "";
        }
    }

    public static String categoryTitle(int category) {
        if (category == CATEGORY_UPDATE) return CATEGORY_UPDATE_TITLE;
        if (category == CATEGORY_PLUGINS) return CATEGORY_PLUGINS_TITLE;
        return CATEGORY_GENERAL_TITLE;
    }

    static String categoryDesc(int category) {
        if (category == CATEGORY_UPDATE) return CATEGORY_UPDATE_DESC;
        if (category == CATEGORY_PLUGINS) return CATEGORY_PLUGINS_DESC;
        return CATEGORY_GENERAL_DESC;
    }

    /** 首页聚焦项是否落在左导航上。 */
    public static boolean isCategoryFocus(int focus) {
        return focus >= 0 && focus < CATEGORY_COUNT;
    }

    /** 聚焦项 - CATEGORY_COUNT = 右侧行号。 */
    public static int rowOfFocus(int focus) {
        return focus - CATEGORY_COUNT;
    }

    public static int focusOfRow(int row) {
        return row + CATEGORY_COUNT;
    }

    /** 左栏上下切换的哨兵值：已在最上再按上，焦点交回顶部 tab。 */
    public static final int FOCUS_TOP_TAB = -1;

    /**
     * 首页左栏上下切分类：返回新分类号；已在最上继续按上返回 {@link #FOCUS_TOP_TAB}，
     * 已在最下继续按下停在原分类（不循环）。纯逻辑，便于单测。
     */
    public static int movedCategory(int category, int step) {
        int next = category + step;
        if (next < 0) return FOCUS_TOP_TAB;
        if (next >= CATEGORY_COUNT) return category;
        return next;
    }

    /**
     * 首页右栏上下切行：到达顶部/底部边界停在原地，不回跳左栏（回左栏只走左方向键）。
     */
    public static int movedRow(int row, int step, int rowCount) {
        int next = row + step;
        if (next < 0 || next >= rowCount) return row;
        return next;
    }

    /** 某分类下右栏的行数：通用四行，版本与更新两行，扩展与插件四行。 */
    public static int homeRowCount(int category) {
        if (category == CATEGORY_UPDATE) return UPDATE_ROW_COUNT;
        if (category == CATEGORY_PLUGINS) return PLUGIN_ROW_COUNT;
        return HOME_ROW_COUNT;
    }

    /* ---------------- 扩展与插件行文案与取值 ---------------- */

    public static String pluginRowTitle(int row) {
        switch (row) {
            case PLUGIN_ROW_PAD: return PLUGIN_PAD_TITLE;
            case PLUGIN_ROW_RESET: return PLUGIN_RESET_TITLE;
            case PLUGIN_ROW_LAYOUT: return PLUGIN_LAYOUT_TITLE;
            case PLUGIN_ROW_LAYOUT_RESET: return PLUGIN_LAYOUT_RESET_TITLE;
            case PLUGIN_ROW_CORE: return PLUGIN_CORE_TITLE;
            default: return "";
        }
    }

    public static String pluginRowDesc(int row) {
        switch (row) {
            case PLUGIN_ROW_PAD: return PLUGIN_PAD_DESC;
            case PLUGIN_ROW_RESET: return PLUGIN_RESET_DESC;
            case PLUGIN_ROW_LAYOUT: return PLUGIN_LAYOUT_DESC;
            case PLUGIN_ROW_LAYOUT_RESET: return PLUGIN_LAYOUT_RESET_DESC;
            case PLUGIN_ROW_CORE: return PLUGIN_CORE_DESC;
            default: return "";
        }
    }

    /** 占位行（仅模拟器核心）当前不可点；手柄页 / 布局 / 两个恢复行均可用（v0.5.2.2）。 */
    public static boolean pluginRowEnabled(int row) {
        return row == PLUGIN_ROW_PAD || row == PLUGIN_ROW_RESET
                || row == PLUGIN_ROW_LAYOUT || row == PLUGIN_ROW_LAYOUT_RESET;
    }

    /**
     * 「手机手柄 H5」行右侧取值。
     *
     * @param checking  正在检查清单
     * @param downloading 正在下载插件页
     * @param percent    下载进度 0..99
     * @param installed  已装插件版本（空 = 用内置页）
     * @param latest     清单里的最新版本（空 = 尚未拉到清单）
     * @param error      上次失败原因（空 = 无失败）
     */
    public static String pluginPadValue(boolean checking, boolean downloading, int percent,
                                        String installed, String latest, String error) {
        if (downloading) return PLUGIN_PAD_DOWNLOADING + " " + percent + "%";
        if (checking) return PLUGIN_PAD_CHECKING;
        if (error != null && !error.isEmpty()) return PLUGIN_PAD_FAILED;
        String current = installed == null || installed.isEmpty()
                ? tv.wanban.service.plugin.PluginIndex.BUILTIN_PAD_VERSION : installed;
        if (latest != null && !latest.isEmpty()
                && tv.wanban.service.plugin.PluginIndex.newer(latest, current)) {
            return PLUGIN_PAD_UPDATABLE + latest;
        }
        if (installed != null && !installed.isEmpty()) return PLUGIN_PAD_INSTALLED + installed;
        return PLUGIN_PAD_BUILTIN;
    }

    /** 「恢复内置手柄页」行右侧取值。 */
    public static String pluginResetValue(boolean hasPlugin, String installed) {
        if (!hasPlugin) return PLUGIN_PAD_BUILTIN;
        return PLUGIN_PAD_INSTALLED + (installed == null ? "" : installed);
    }

    /** v0.5.2.2：「虚拟手柄布局」行右侧取值（内置布局不参与版本比较，latest 非空即提示可更新）。 */
    public static String pluginLayoutValue(boolean checking, boolean downloading, int percent,
                                           String installed, String latest, String error) {
        if (downloading) return PLUGIN_PAD_DOWNLOADING + " " + percent + "%";
        if (checking) return PLUGIN_PAD_CHECKING;
        if (error != null && !error.isEmpty()) return PLUGIN_PAD_FAILED;
        if (latest != null && !latest.isEmpty()
                && tv.wanban.service.plugin.PluginIndex.newer(latest, installed == null ? "" : installed)) {
            return PLUGIN_PAD_UPDATABLE + latest;
        }
        if (installed != null && !installed.isEmpty()) return PLUGIN_PAD_INSTALLED + installed;
        return PLUGIN_PAD_BUILTIN;
    }

    /** v0.5.2.2：「恢复内置布局」行右侧取值。 */
    public static String pluginLayoutResetValue(boolean hasLayout, String installed) {
        if (!hasLayout) return PLUGIN_PAD_BUILTIN;
        return PLUGIN_PAD_INSTALLED + (installed == null ? "" : installed);
    }

    /** 「小应用更新」行右侧取值：检查中 / 尚未检查 / 检查失败 / 可更新 N / 已是最新。 */
    public static String miniUpdateValue(boolean checking, boolean checked, boolean failed, int updates) {
        if (checking) return UPDATE_MINI_CHECKING;
        if (!checked) return UPDATE_MINI_UNCHECKED;
        if (failed) return UPDATE_MINI_FAILED;
        return updates > 0 ? "可更新 " + updates : UPDATE_MINI_LATEST;
    }

    /* ---------------- 更新页状态文案 ---------------- */

    /** Btn_CheckUpdate 的字。 */
    public static String checkButtonText(UpdateState state) {
        return state != null && state.phase == UpdatePhase.CHECKING ? TEXT_CHECKING : TEXT_CHECK;
    }

    /** 新版本卡片右上角主按钮的字；返回空串表示当前阶段没有主按钮。 */
    public static String actionText(UpdateState state) {
        if (state == null || state.release == null) return "";
        switch (state.phase) {
            case FOUND: return TEXT_DOWNLOAD;
            case DOWNLOADING: return "下载中 " + state.percent() + "%";
            case READY: return TEXT_INSTALL;
            case FAILED: return TEXT_REDOWNLOAD;
            default: return "";
        }
    }

    /** 主按钮能否被激活（下载中按了不重入）。 */
    public static boolean actionEnabled(UpdateState state) {
        if (state == null || state.release == null) return false;
        return state.phase != UpdatePhase.DOWNLOADING && state.phase != UpdatePhase.CHECKING;
    }

    /** 当前阶段是否为「有新版本」类状态，决定卡片 2 是否出现。 */
    public static boolean showsRelease(UpdatePhase phase) {
        return phase != null && phase.showsRelease();
    }

    /**
     * 按状态判断卡片 2 是否出现。
     *
     * <p>比只看 phase 多一条：下载/续传失败时 {@link UpdatePhase#FAILED} 里仍留着 release，
     * 这时要照常画卡片，用户才能按到设计稿的「重新下载」；纯网络失败没有 release，卡片不出现。
     */
    public static boolean showsRelease(UpdateState state) {
        if (state == null || state.phase == null) return false;
        if (state.phase.showsRelease()) return true;
        return state.phase == UpdatePhase.FAILED && state.release != null;
    }

    /** 焦点项在给定阶段是否可聚焦（找不到主按钮时跳过 FOCUS_ACTION）。 */
    public static boolean focusable(int focus, UpdatePhase phase) {
        if (focus == FOCUS_ACTION) return showsRelease(phase);
        return focus >= FOCUS_CHECK && focus <= FOCUS_BACK;
    }

    /** 同上，但看完整状态：失败态里有 release 才给主按钮焦点。 */
    public static boolean focusable(int focus, UpdateState state) {
        if (focus == FOCUS_ACTION) return showsRelease(state);
        return focus >= FOCUS_CHECK && focus <= FOCUS_BACK;
    }

    /** 焦点在 UP/DOWN 方向上的下一个可聚焦项；找不到返回原值。 */
    public static int nextFocus(int focus, int step, UpdatePhase phase) {
        return nextFocus(focus, step, phase == null ? null : showsRelease(phase));
    }

    /** 焦点移动的状态版：失败态带 release 时主按钮仍可聚焦。 */
    public static int nextFocus(int focus, int step, UpdateState state) {
        return nextFocus(focus, step, state == null ? null : showsRelease(state));
    }

    public static int nextFocus(int focus, int step, Boolean hasAction) {
        if (step == 0) return focus;
        int probe = focus + step;
        while (probe >= FOCUS_CHECK && probe < FOCUS_BACK) {
            boolean ok = probe == FOCUS_ACTION ? Boolean.TRUE.equals(hasAction)
                    : (probe >= FOCUS_CHECK && probe <= FOCUS_BACK);
            if (ok) return probe;
            probe += step;
        }
        /* 越界就停在边上：不做循环，避免遥控器长按绕圈。 */
        return focus;
    }

    /** 卡片 1 状态行文案（设计稿四态各一句）。 */
    public static String statusLine(UpdateState state, String lastCheckText) {
        if (state == null) return TEXT_NOT_CHECKED;
        switch (state.phase) {
            case CHECKING: return "正在检查更新…";
            case LATEST: return "已是最新版本  ·  上次检查 " + safe(lastCheckText);
            case FOUND: return "检测到新版本，请在下方新版本卡片中选择是否更新";
            case DOWNLOADING: return TEXT_DOWNLOADING_HINT;
            case READY: return "安装包已下载，可直接安装";
            case FAILED: return "上次操作失败：" + safe(state.detail);
            default: return TEXT_NOT_CHECKED;
        }
    }

    /** 新版本卡片左上角的标签。 */
    static String releaseLabel(UpdateState state) {
        if (state == null) return "";
        switch (state.phase) {
            case FOUND: return "有新版本";
            case DOWNLOADING: return "下载中";
            case READY: return "待安装";
            case FAILED: return "下载失败";
            default: return "";
        }
    }

    static String channelNote(UpdateChannel channel) {
        if (channel == null) return "";
        return channel.selectable() ? "" : channel.unavailableNote();
    }

    static String safe(String text) {
        return text == null ? "" : text;
    }
}
