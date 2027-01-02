package tv.wanban.core.settings;
import tv.wanban.core.hall.DetailPage;
import tv.wanban.service.market.SourceRules;
import tv.wanban.service.music.MusicPresets;
import tv.wanban.service.update.UpdateChannel;
import tv.wanban.service.update.UpdatePhase;
import tv.wanban.service.update.UpdateState;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * v2 设置模块纯数据模型（规范 §14.10 / §14.11 / DS-03，画板 3767 / 3801 / 3865 / 3923 / 4434 / 4637 / 4672 / 4713）。
 *
 * <p>不含任何绘制：分类与行序、文案、行高档位、焦点移动、弹窗选项、版本更新详情按钮可见性
 * 与「上次刷新」时间格式都在这里，供 {@link SettingsScreen} 与单测共用。
 */
public final class SettingsPage {
    /* ---------------- 页面层级 ---------------- */

    /** 设置主页（左四分类 + 右行区）。 */
    public static final int SCREEN_HOME = 0;
    /** 版本更新详情（v2.0 全宽单栏子页，无左栏）。 */
    public static final int SCREEN_UPDATE = 1;

    /* ---------------- 页面文案 ---------------- */

    public static final String PAGE_HOME_TITLE = "设置";
    /** v1.9 起删除副标题「修改即时生效，无需二次确认」（保留常量置空供兼容引用）。 */
    public static final String PAGE_HOME_SUB = "";
    public static final String PAGE_UPDATE_TITLE = "版本更新";
    public static final String PAGE_UPDATE_DESC = "当前版本 · 更新说明 · 更新通道";
    public static final String PAGE_UPDATE_BACK_HINT = "Back 返回「版本与更新」";
    public static final String BREADCRUMB = PAGE_HOME_TITLE + "   ›   " + PAGE_UPDATE_TITLE;

    /* ---------------- 左栏四大分类 ---------------- */

    public static final int CATEGORY_GENERAL = 0;
    public static final int CATEGORY_PLAYERS = 1;
    public static final int CATEGORY_SOURCES = 2;
    public static final int CATEGORY_UPDATE = 3;
    public static final int CATEGORY_PLUGINS = 4;
    public static final int CATEGORY_SOUND = 5;
    public static final int CATEGORY_COUNT = 6;

    public static final String CATEGORY_GENERAL_TITLE = "通用与操作";
    /** 2026-12-29：副标题由条目罗列改为用途概括（原「主题 · 音效 · 按键调试 · 详情入口 · 手柄」超宽出卡）。 */
    public static final String CATEGORY_GENERAL_DESC = "常用功能配置";
    public static final String CATEGORY_SOURCES_TITLE = "源管理";
    public static final String CATEGORY_SOURCES_DESC = "市场源 · 直播源 · 音乐源";
    public static final String CATEGORY_UPDATE_TITLE = "版本与更新";
    public static final String CATEGORY_UPDATE_DESC = "版本号 · 检查 / 下载 / 安装";
    public static final String CATEGORY_PLUGINS_TITLE = "扩展与插件";
    public static final String CATEGORY_PLUGINS_DESC = "手柄页面 · 布局 · 核心";

    /** 右栏列头说明（画板 y=228，2026-12-29 页头上移 40px）。 */
    static final String[] CATEGORY_PANE_SUB = {
            "主题、按键调试与应用进入方式",
            "管理设备与 P1–P4 · FC 本轮使用 P1、P2",
            CATEGORY_SOURCES_DESC,
            "当前版本 · 检测结果 · 更新通道",
            "手柄页与布局包在线更新、恢复内置",
            "按应用类型记忆 · 播放器声音由播放器控制",
    };

    /*
     * 通用与操作 6 行（2026-12-29：删「手机方向键」行——手机键位布局已由手机端配置独立管理，
     * 设置页不再重复入口；主题行仍排最后）。
     */
    public static final int HOME_ROW_SOUND = 99;
    public static final int HOME_ROW_KEY_DEBUG = 0;
    public static final int HOME_ROW_APP_ENTRY = 1;
    /** Compatibility-only id; phone connection now lives under Devices & Players. */
    public static final int HOME_ROW_PHONE_PAD = 100;
    public static final int HOME_ROW_STORAGE = 2;
    public static final int HOME_ROW_THEME = 3;
    public static final int HOME_ROW_BACKUP = 4;
    public static final int HOME_ROW_COUNT = 5;

    /* ---------------- 通用与操作 · 主题（2026-12-29 多色主题） ---------------- */

    public static final String THEME_TITLE = "主题";
    public static final String THEME_ROW_DESC = "大厅主色与选中 / 状态配色";
    public static final String THEME_POPUP_DESC = "方向键即时预览，Enter 确认 · 小应用与手机手柄保持原配色";
    public static final String THEME_CONFIRM_HINT = "方向键 选择 · Enter 确认 · Back 取消";

    /* ---------------- 通用与操作 · 存储与缓存（v0.5.4.2） ---------------- */

    public static final String STORAGE_TITLE = "存储与缓存";
    public static final String STORAGE_DESC = "查看占用并清理图片、清单与直播缓存";
    public static final String STORAGE_POPUP_TITLE = "存储与缓存";
    public static final String STORAGE_POPUP_DESC = "只清理可再生缓存；已安装内容、存档与源配置不受影响";
    public static final String STORAGE_CLEAR_LABEL = "清理缓存";
    public static final String STORAGE_CLOSE_LABEL = "关闭";
    public static final String STORAGE_TOTAL_PREFIX = "合计 ";
    public static final String STORAGE_EMPTY_HINT = "暂无可清理的缓存";

    public static final String APP_ENTRY_TITLE = "应用详情入口";
    public static final String APP_ENTRY_ROW_DESC = "打开已下载应用时的进入方式";

    /* ---------------- 版本与更新 3 行（v1.9） ---------------- */

    public static final int UPDATE_ROW_VERSION = 0;
    public static final int UPDATE_ROW_AUTO = 1;
    public static final int UPDATE_ROW_PROXY = 2;
    public static final int UPDATE_ROW_COUNT = 3;

    /** 旧「小应用更新」行已移至市场源管理（保留文案常量供历史测试引用）。 */
    public static final int UPDATE_ROW_MINI = UPDATE_ROW_VERSION;
    public static final String UPDATE_MINI_TITLE = "小应用更新";
    public static final String UPDATE_MINI_DESC = "检查已安装的小应用是否有新版本";
    public static final String UPDATE_MINI_CHECKING = "检查中…";
    public static final String UPDATE_MINI_UNCHECKED = "尚未检查";
    public static final String UPDATE_MINI_FAILED = "检查失败";
    public static final String UPDATE_MINI_LATEST = "已是最新";

    /* ---------------- 扩展与插件 3 行（v2） ---------------- */

    public static final int PLUGIN_ROW_PAD = 0;
    public static final int PLUGIN_ROW_LAYOUT = 1;
    public static final int PLUGIN_ROW_CORE = 2;
    public static final int PLUGIN_ROW_COUNT = 3;

    /** 兼容旧引用：恢复内置已收进对应插件弹窗。 */
    public static final int PLUGIN_ROW_RESET = PLUGIN_ROW_PAD;
    public static final int PLUGIN_ROW_LAYOUT_RESET = PLUGIN_ROW_LAYOUT;

    public static final String PLUGIN_PAD_TITLE = "手机手柄 H5";
    public static final String PLUGIN_PAD_DESC = "扫码手机手柄页面，支持在线更新";
    public static final String PLUGIN_LAYOUT_TITLE = "虚拟手柄布局";
    public static final String PLUGIN_LAYOUT_DESC = "按钮位置与尺寸布局包，支持在线更新";
    public static final String PLUGIN_CORE_TITLE = "模拟器核心";
    public static final String PLUGIN_CORE_DESC = "按需下载模拟器核心（后续开放）";
    public static final String PLUGIN_SOON = "暂未开放";
    public static final String PLUGIN_PAD_BUILTIN = "内置版";
    public static final String PLUGIN_PAD_CHECKING = "检查中…";
    public static final String PLUGIN_PAD_DOWNLOADING = "下载中";
    public static final String PLUGIN_PAD_UPDATABLE = "可更新 v";
    public static final String PLUGIN_PAD_INSTALLED = "插件 v";
    public static final String PLUGIN_PAD_FAILED = "更新失败";

    /** 行尾 chevron 的取值口径：插件行尾只放版本或状态。 */
    public static String pluginValuePrefix(int row) {
        if (row == PLUGIN_ROW_PAD) return "手柄页 ";
        if (row == PLUGIN_ROW_LAYOUT) return "布局包 ";
        return "";
    }

    /** 首页可聚焦项上限常量（焦点编号 = 分类 0..3 或 CATEGORY_COUNT + row）。 */
    public static final int HOME_FOCUS_COUNT = CATEGORY_COUNT + HOME_ROW_COUNT;

    /* ---------------- 版本更新详情（全宽）焦点项 ---------------- */

    public static final int DETAIL_FOCUS_CHECK = 0;
    public static final int DETAIL_FOCUS_ACTION = 1;
    public static final int DETAIL_FOCUS_NOTES = 2;
    public static final int DETAIL_FOCUS_CHANNEL = 3;

    /* 旧子页焦点常量别名，避免历史代码/测试编译断裂。 */
    public static final int FOCUS_CHECK = DETAIL_FOCUS_CHECK;
    public static final int FOCUS_ACTION = DETAIL_FOCUS_ACTION;
    public static final int FOCUS_CHANNEL = DETAIL_FOCUS_CHANNEL;
    static final int FOCUS_AUTO = 4;
    static final int FOCUS_PROXY = 5;
    public static final int FOCUS_BACK = 6;

    /* ---------------- 更新文案 ---------------- */

    public static final String TEXT_CHECK = "检查更新";
    public static final String TEXT_CHECKING = "检查中…";
    public static final String TEXT_DOWNLOAD = "立即下载";
    public static final String TEXT_REDOWNLOAD = "重新下载";
    public static final String TEXT_INSTALL = "安装更新";
    static final String TEXT_CHANNEL_TITLE = "更新通道";
    static final String TEXT_CHANNEL_HINT = "新版本仅在所选通道内检测；Beta 通道含预发布版本";
    static final String TEXT_AUTO_TITLE = "自动检查更新";
    static final String TEXT_AUTO_HINT = "每日首次启动时检查，不打扰观看";
    static final String TEXT_PROXY_TITLE = "下载代理加速";
    static final String TEXT_PROXY_HINT = "开启后通过加速通道下载安装包与游戏资源";
    static final String TEXT_NOT_CHECKED = "尚未检查更新";
    static final String TEXT_BETA_LOCKED = "Beta 通道暂不可用";
    static final String TEXT_DOWNLOADING_HINT = "下载中，可在下方卡片查看进度";
    static final String TEXT_INSTALL_NEED_PERMISSION = "请先允许安装未知应用";

    public static final String HOME_FOOT = "";

    static final String PHONE_PAD_OFF = "关";
    public static final String PHONE_PAD_IDLE = "未连接";

    /* ---------------- 通用行文案与取值 ---------------- */

    public static String title(int row) {
        switch (row) {
            case HOME_ROW_SOUND: return "应用声音";
            case HOME_ROW_KEY_DEBUG: return "按键调试";
            case HOME_ROW_APP_ENTRY: return APP_ENTRY_TITLE;
            case HOME_ROW_PHONE_PAD: return "手机手柄";
            case HOME_ROW_STORAGE: return STORAGE_TITLE;
            case HOME_ROW_THEME: return THEME_TITLE;
            case HOME_ROW_BACKUP: return "存档与备份";
            default: return "";
        }
    }

    public static String desc(int row) {
        switch (row) {
            case HOME_ROW_SOUND: return "按 FC、小应用和打包 H5 分别控制";
            case HOME_ROW_KEY_DEBUG: return "显示按键映射与调试信息";
            case HOME_ROW_APP_ENTRY: return APP_ENTRY_ROW_DESC;
            case HOME_ROW_PHONE_PAD: return "扫码连接手机作为手柄";
            case HOME_ROW_STORAGE: return STORAGE_DESC;
            case HOME_ROW_THEME: return THEME_ROW_DESC;
            case HOME_ROW_BACKUP: return "手机扫码导出、导入与换设备恢复";
            default: return "";
        }
    }

    /** 除「应用详情入口」「存储与缓存」「主题」为弹窗行外，其余三行都是开关行（兼容 homeRowToggle 调用方）。 */
    public static boolean homeRowToggle(int row) {
        return row >= 0 && row < HOME_ROW_COUNT && row != HOME_ROW_APP_ENTRY
                && row != HOME_ROW_STORAGE && row != HOME_ROW_THEME && row != HOME_ROW_BACKUP;
    }

    public static String homeValue(int row, boolean soundOn, boolean keyDebug, boolean stick,
            boolean phonePadOn, String phonePadStatus) {
        return homeValue(row, soundOn, keyDebug, stick, phonePadOn, phonePadStatus,
                DetailPage.ENTRY_SMART);
    }

    public static String homeValue(int row, boolean soundOn, boolean keyDebug, boolean stick,
            boolean phonePadOn, String phonePadStatus, int appEntryMode) {
        return homeValue(row, soundOn, keyDebug, stick, phonePadOn, phonePadStatus,
                appEntryMode, null);
    }

    /**
     * 通用行取值。{@code stick} 参数保留仅为兼容历史调用方（「手机方向键」行 2026-12-29 已移除，
     * 键位布局改由手机端配置独立管理，不再有行读取该值）。
     */
    public static String homeValue(int row, boolean soundOn, boolean keyDebug, boolean stick,
            boolean phonePadOn, String phonePadStatus, int appEntryMode, String themeLabel) {
        switch (row) {
            case HOME_ROW_SOUND: return soundOn ? "开启" : "关闭";
            case HOME_ROW_KEY_DEBUG: return keyDebug ? "开启" : "关闭";
            case HOME_ROW_APP_ENTRY: return DetailPage.entryLabel(appEntryMode);
            case HOME_ROW_PHONE_PAD: {
                if (!phonePadOn) return "已关闭";
                return phonePadStatus == null || phonePadStatus.isEmpty() ? PHONE_PAD_IDLE : phonePadStatus;
            }
            case HOME_ROW_THEME:
                return themeLabel == null || themeLabel.isEmpty()
                        ? tv.wanban.core.ui.Theme.DEFAULT.label : themeLabel;
            default: return "";
        }
    }

    public static String categoryTitle(int category) {
        switch (category) {
            case CATEGORY_SOUND: return "应用声音";
            case CATEGORY_PLAYERS: return "设备与玩家";
            case CATEGORY_SOURCES: return CATEGORY_SOURCES_TITLE;
            case CATEGORY_UPDATE: return CATEGORY_UPDATE_TITLE;
            case CATEGORY_PLUGINS: return CATEGORY_PLUGINS_TITLE;
            default: return CATEGORY_GENERAL_TITLE;
        }
    }

    public static String categoryDesc(int category) {
        switch (category) {
            case CATEGORY_SOUND: return "FC · 小应用 · H5";
            case CATEGORY_PLAYERS: return "玩家位置 · 手机手柄 · 已连接设备";
            case CATEGORY_SOURCES: return CATEGORY_SOURCES_DESC;
            case CATEGORY_UPDATE: return CATEGORY_UPDATE_DESC;
            case CATEGORY_PLUGINS: return CATEGORY_PLUGINS_DESC;
            default: return CATEGORY_GENERAL_DESC;
        }
    }

    public static String paneSub(int category) {
        int i = category < 0 || category >= CATEGORY_COUNT ? 0 : category;
        return CATEGORY_PANE_SUB[i];
    }

    public static boolean isCategoryFocus(int focus) {
        return focus >= 0 && focus < CATEGORY_COUNT;
    }

    public static int rowOfFocus(int focus) { return focus - CATEGORY_COUNT; }

    public static int focusOfRow(int row) { return row + CATEGORY_COUNT; }

    /** 左栏上下切分类：不循环，到顶/到底停住（v2 设置全屏无顶部 Tab，焦点不外抛）。 */
    public static int movedCategory(int category, int step) {
        int next = category + step;
        if (next < 0) return CATEGORY_GENERAL;
        if (next >= CATEGORY_COUNT) return CATEGORY_COUNT - 1;
        return next;
    }

    /** 保留旧哨兵常量（不再触发，避免旧代码编译报错）。 */
    public static final int FOCUS_TOP_TAB = -1;

    public static int movedRow(int row, int step, int rowCount) {
        int next = row + step;
        if (next < 0 || next >= rowCount) return row;
        return next;
    }

    /** 某分类下右栏焦点行数：通用 5、市场源 1（刷新全部）+ 源个数、更新 3、插件 3。 */
    public static int homeRowCount(int category) {
        return homeRowCount(category, 0);
    }

    public static int homeRowCount(int category, int sourceCount) {
        if (category == CATEGORY_SOUND) return 3;
        if (category == CATEGORY_PLAYERS) return 7;
        if (category == CATEGORY_SOURCES) return 1 + Math.max(0, sourceCount);
        if (category == CATEGORY_UPDATE) return UPDATE_ROW_COUNT;
        if (category == CATEGORY_PLUGINS) return PLUGIN_ROW_COUNT;
        return HOME_ROW_COUNT;
    }

    /**
     * 行高档：≤4 行 112 / >4 行固定 96；间距 16 / 10。
     *
     * <p>2026-12-29 起<b>不再随条数继续压缩</b>（原 7 行起的 88/8 档删除）：条数超出一屏由右栏视口
     * 按需滚动承担，行高只按舒适档 / 标准档两档取。
     */
    public static float rowHeight(int rowCount) {
        return rowCount > 4 ? 96f : 112f;
    }

    public static float rowGap(int rowCount) {
        return rowCount > 4 ? 10f : 16f;
    }

    /* ---------------- 双栏按需滚动（2026-12-29；纯数学，供左右栏视口与单测共用） ---------------- */

    /** n 项纵向堆叠总高：{@code n × itemH + (n-1) × gap}；n≤0 为 0。 */
    public static float stackExtent(int count, float itemH, float gap) {
        if (count <= 0) return 0f;
        return count * itemH + (count - 1) * gap;
    }

    /** 最大滚动偏移：内容不超出视口时恒为 0（按需滚动，不超界不滚）。 */
    public static float maxScroll(float contentExtent, float viewportExtent) {
        return Math.max(0f, contentExtent - viewportExtent);
    }

    /**
     * 焦点跟随：把 {@code [itemTop, itemBottom]}（相对内容顶边）连同 {@code pad} 余量完整带入视口所需的最小偏移。
     * 已经完整可见时原样返回；结果夹在 {@code [0, maxScroll]} 内。
     */
    public static float revealScroll(float scroll, float itemTop, float itemBottom,
                                     float viewportExtent, float pad, float maxScroll) {
        float s = Math.max(0f, Math.min(maxScroll, scroll));
        float top = itemTop - pad, bottom = itemBottom + pad;
        if (top < s) s = top;
        else if (bottom > s + viewportExtent) s = bottom - viewportExtent;
        return Math.max(0f, Math.min(maxScroll, s));
    }

    /* ---------------- 插件行文案与取值 ---------------- */

    public static String pluginRowTitle(int row) {
        switch (row) {
            case PLUGIN_ROW_PAD: return PLUGIN_PAD_TITLE;
            case PLUGIN_ROW_LAYOUT: return PLUGIN_LAYOUT_TITLE;
            case PLUGIN_ROW_CORE: return PLUGIN_CORE_TITLE;
            default: return "";
        }
    }

    public static String pluginRowDesc(int row) {
        switch (row) {
            case PLUGIN_ROW_PAD: return PLUGIN_PAD_DESC;
            case PLUGIN_ROW_LAYOUT: return PLUGIN_LAYOUT_DESC;
            case PLUGIN_ROW_CORE: return PLUGIN_CORE_DESC;
            default: return "";
        }
    }

    /** 可打开插件弹窗的行（模拟器核心也可打开「未开放」态弹窗，按钮禁用）。 */
    public static boolean pluginRowEnabled(int row) {
        return row >= 0 && row < PLUGIN_ROW_COUNT;
    }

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

    public static String pluginResetValue(boolean hasPlugin, String installed) {
        if (!hasPlugin) return PLUGIN_PAD_BUILTIN;
        return PLUGIN_PAD_INSTALLED + (installed == null ? "" : installed);
    }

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

    public static String pluginLayoutResetValue(boolean hasLayout, String installed) {
        if (!hasLayout) return PLUGIN_PAD_BUILTIN;
        return PLUGIN_PAD_INSTALLED + (installed == null ? "" : installed);
    }

    /** 插件弹窗主按钮文案（DS-03 §4）。 */
    public static String pluginDialogPrimaryLabel(boolean locked, boolean hasUpdate, String latestVersion) {
        if (locked) return PLUGIN_SOON;
        if (hasUpdate && latestVersion != null && !latestVersion.isEmpty()) return "下载并安装 v" + latestVersion;
        return TEXT_CHECK;
    }

    public static String miniUpdateValue(boolean checking, boolean checked, boolean failed, int updates) {
        if (checking) return UPDATE_MINI_CHECKING;
        if (!checked) return UPDATE_MINI_UNCHECKED;
        if (failed) return UPDATE_MINI_FAILED;
        return updates > 0 ? "可更新 " + updates : UPDATE_MINI_LATEST;
    }

    /* ---------------- 源管理页（v2 源管理：市场源 / 直播源 / 音乐源） ---------------- */

    public static final String SRC_TAB_MARKET = "市场源";
    public static final String SRC_TAB_LIVE = "直播源";
    public static final String SRC_TAB_MUSIC = "音乐源";
    public static final String SRC_SUMMARY_MARKET = "已启用市场源";
    public static final String SRC_SUMMARY_LIVE = "当前生效直播源 · 其余为备选";
    public static final String SRC_SUMMARY_MUSIC = "书架 / RSS / 直链 · 点行进入歌单";
    public static final String SRC_COUNT_SUFFIX = " 个源";
    public static final String SRC_ADD_LABEL = "＋ 添加源";
    public static final String SRC_REFRESH_ALL = "刷新全部";
    public static final String SRC_LIST_MARKET = "已配置源";
    public static final String SRC_LIST_LIVE = "直播源 · 仅默认源生效";
    public static final String SRC_LIST_MUSIC = "音乐源 · 点击行进入歌单";
    public static final String SRC_STOP_LABEL = "停止播放";
    public static final String SRC_MUSIC_EMPTY = "还没有音乐源，点「＋ 添加源」粘贴电台直链 / .m3u / 播客 RSS / 书架 index.json";
    public static final String SRC_DELETE = "删除";
    public static final String SRC_EMPTY = "还没有自定义源，点「＋ 添加源」开始";
    public static final String SRC_RISK = "建议使用可靠的市场源、直播源，来源由你自行判断";
    public static final String SRC_ADD_TITLE = "添加源";
    public static final String SRC_ADD_NAME = "源名称";
    public static final String SRC_ADD_URL = "源地址";
    public static final String SRC_ADD_QR = "扫码输入";
    public static final String SRC_ADD_CANCEL = "取消";
    public static final String SRC_ADD_CONFIRM = "确认添加";
    public static final String SRC_ADD_IME_BADGE = "屏幕键盘";
    public static final String SRC_ADD_NAME_HINT = "给这个源起个名字";
    public static final String SRC_ADD_URL_HINT = "http(s):// 电台直链 / .m3u / 播客 RSS / 书架 index.json";
    public static final String SRC_QR_TITLE = "手机端一次配齐";
    public static final String SRC_QR_SUB = "用手机扫一扫 · 同一张设备码";
    public static final String SRC_QR_WAIT = "等待手机回传…";
    public static final String SRC_QR_DONE = "校验通过 · 已回传电视";
    public static final String SRC_HUB_TITLE = "扫码连接手机 · 通用入口";
    public static final String SRC_HUB_SUB = "一个二维码覆盖源配置、手机手柄与后续调试模式";
    public static final String SRC_HUB_CLOSE = "关闭";
    public static final String SRC_HUB_PAD = "进入手柄";
    public static final String SRC_HUB_CONNECTED = "● 已连接 · 1P · 手机控制端";

    /** 源管理页右栏焦点行编号（相对 focusOfRow）。 */
    public static final int SRC_ROW_TAB_MARKET = 0;
    public static final int SRC_ROW_TAB_LIVE = 1;
    public static final int SRC_ROW_TAB_MUSIC = 2;
    public static final int SRC_ROW_ADD = 3;
    public static final int SRC_ROW_REFRESH = 4;
    public static final int SRC_ROW_SOURCE_BASE = 5;

    /** 源管理页右栏可聚焦项数：tab×2 + 添加源 + 刷新全部 + 源行 + 自定义源删除按钮。 */
    public static int sourceRowCount(int sourceCount, int deleteCount) {
        return SRC_ROW_SOURCE_BASE + Math.max(0, sourceCount) + Math.max(0, deleteCount);
    }

    /** 市场源行状态文字（设计稿口径：已启用 · 默认 · 不可关闭 / 已启用 · 可关闭 / 已停用）。 */
    public static String sourceStatus(boolean builtin, boolean closable, boolean enabled, boolean isDefault) {
        if (!enabled) return "已停用";
        if (isDefault) return closable ? "已启用 · 默认" : "已启用 · 默认 · 不可关闭";
        return closable ? "已启用 · 可关闭" : "已启用";
    }

    /** 直播源行状态文字（单选口径：仅默认源生效，其余启用源为备选，不叠加）。 */
    public static String liveSourceStatus(boolean closable, boolean enabled, boolean isDefault) {
        if (!enabled) return "已停用";
        if (isDefault) return closable ? "默认 · 生效中" : "默认 · 生效中 · 不可关闭";
        return "备选 · 未生效";
    }

    /** 音乐源行状态文字（点击行解析歌单并播放第一个歌单）。 */
    public static String musicSourceStatus(boolean enabled) {
        return enabled ? "已启用 · 点行选歌单" : "已停用";
    }

    /** 源行 meta 说明。 */
    public static String sourceMeta(String type, boolean builtin, boolean deletable, String id, boolean live) {
        if (SourceRules.TYPE_MUSIC.equals(type)) {
            /* 内置「中文电台书架」显示书架说明；用户自加源（RSS / m3u / 直链 / 书架）是通用说明。 */
            MusicPresets.Bundle bundle = MusicPresets.bundleById(id);
            if (bundle != null) return bundle.desc;
            return "直链 / .m3u / RSS / 书架 · 点行选歌单 · 可删除";
        }
        if (live) {
            return builtin ? "直播源 · 央视 / 地方 · 随 App 下发"
                    : "直播源 · 自定义 m3u · 设为默认后生效";
        }
        if (!builtin) return "用户添加 · 可关闭 · 可删除";
        if (SourceStoreIds.BUILTIN_APPS.equals(id)) return "内置集成 · wanban-apps · 随 App 下发";
        return "内置 · " + id + " · 可关闭";
    }

    /** 仅用于文案拼装，避免 settings 包直接依赖 store 实现细节。 */
    public static final class SourceStoreIds {
        public static final String BUILTIN_APPS = "wanban-apps";
        public static final String BUILTIN_FC = "fc-rom";
        public static final String BUILTIN_LIVE = "builtin-live";
    }

    /* ---------------- 源管理「添加源」屏幕键盘（TV 无系统输入法时的自绘键盘） ---------------- */

    public static final String KEY_DONE = "完成";
    public static final String KEY_DEL = "⌫";
    public static final String KEY_CLEAR = "清空";
    public static final String KEY_SPACE = "空格";

    public static final String[][] KEY_NAME_ROWS = {
            {"A", "B", "C", "D", "E", "F", "G", "H", "I", "J"},
            {"K", "L", "M", "N", "O", "P", "Q", "R", "S", "T"},
            {"U", "V", "W", "X", "Y", "Z", "0", "1", "2", "3"},
            {"4", "5", "6", "7", "8", "9", "-", "_", ".", KEY_SPACE},
            {KEY_CLEAR, KEY_DEL, KEY_DONE},
    };

    public static final String[][] KEY_URL_ROWS = {
            {"a", "b", "c", "d", "e", "f", "g", "h", "i", "j"},
            {"k", "l", "m", "n", "o", "p", "q", "r", "s", "t"},
            {"u", "v", "w", "x", "y", "z", "0", "1", "2", "3"},
            {"4", "5", "6", "7", "8", "9", ":", "/", ".", "-"},
            {"_", "?", "=", "&", "%", "#", "~", KEY_CLEAR, KEY_DEL, KEY_DONE},
    };

    public static String[][] keyRows(boolean url) { return url ? KEY_URL_ROWS : KEY_NAME_ROWS; }

    public static int keyCount(boolean url) {
        int n = 0;
        for (String[] row : keyRows(url)) n += row.length;
        return n;
    }

    /** 键盘第 index 个键的显示文字；"空格" 显示为空格符号。 */
    public static String keyLabel(boolean url, int index) {
        if (index < 0) return "";
        int cursor = 0;
        for (String[] row : keyRows(url)) {
            for (String key : row) {
                if (cursor == index) return KEY_SPACE.equals(key) ? "空格" : key;
                cursor++;
            }
        }
        return "";
    }

    /** 键盘方向键移动：按行列寻址，目标行较短时落到该行末键。 */
    public static int moveKey(boolean url, int index, int dx, int dy) {
        String[][] rows = keyRows(url);
        int total = keyCount(url);
        if (index < 0 || index >= total) return 0;
        int row = 0, col = 0, cursor = 0;
        for (int r = 0; r < rows.length; r++) {
            if (index < cursor + rows[r].length) { row = r; col = index - cursor; break; }
            cursor += rows[r].length;
        }
        int nextRow = Math.max(0, Math.min(rows.length - 1, row + dy));
        int nextCol = Math.max(0, Math.min(rows[nextRow].length - 1, col + dx));
        int nextCursor = 0;
        for (int r = 0; r < nextRow; r++) nextCursor += rows[r].length;
        return nextCursor + nextCol;
    }

    /** 按下键盘键后得到的新文本；功能键（清空 / 删除 / 完成）分别清空、退格、保持不变。 */
    public static String applyKey(String text, String key, int maxLen) {
        String current = text == null ? "" : text;
        if (key == null || key.isEmpty()) return current;
        if (KEY_CLEAR.equals(key)) return "";
        if (KEY_DEL.equals(key)) return current.isEmpty() ? "" : current.substring(0, current.length() - 1);
        if (KEY_DONE.equals(key)) return current;
        String insert = KEY_SPACE.equals(key) ? " " : key;
        if (current.length() + insert.length() > maxLen) return current;
        return current + insert;
    }

    /* ---------------- 市场源管理「上次刷新」格式 ---------------- */

    /** 例：「● 上次刷新：刚刚 · 共发现 3 个更新」；未刷新过返回「尚未刷新」。 */
    public static String refreshResultLine(boolean checking, long lastCheckAt, long now, int updates) {
        if (checking) return "● 正在刷新小应用源…";
        if (lastCheckAt <= 0L) return "尚未刷新小应用更新";
        return "● 上次刷新：" + relativeTime(lastCheckAt, now) + " · 共发现 " + Math.max(0, updates) + " 个更新";
    }

    public static String relativeTime(long time, long now) {
        long diff = now - time;
        if (diff < 60_000L && diff >= 0L) return "刚刚";
        long min = diff / 60_000L;
        if (min < 60L) return min + " 分钟前";
        return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(time));
    }

    /* ---------------- 更新状态文案与焦点 ---------------- */

    public static String checkButtonText(UpdateState state) {
        return state != null && state.phase == UpdatePhase.CHECKING ? TEXT_CHECKING : TEXT_CHECK;
    }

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

    /** v2 全宽详情卡主按钮文案（§14.11：下载更新 / 取消下载 / 安装更新 / 重新下载）。 */
    public static String detailActionLabel(UpdateState state) {
        if (state == null || state.release == null) return "";
        switch (state.phase) {
            case FOUND: return "下载更新";
            case DOWNLOADING: return "取消下载";
            case READY: return TEXT_INSTALL;
            case FAILED: return TEXT_REDOWNLOAD;
            default: return "";
        }
    }

    public static boolean actionEnabled(UpdateState state) {
        if (state == null || state.release == null) return false;
        return state.phase != UpdatePhase.DOWNLOADING && state.phase != UpdatePhase.CHECKING;
    }

    /** 0.5.2.8 反馈 6：下载中主按钮改为可点的「取消下载」。 */
    public static boolean cancelEnabled(UpdateState state) {
        return state != null && state.release != null && state.phase == UpdatePhase.DOWNLOADING;
    }

    public static boolean showsRelease(UpdatePhase phase) {
        return phase != null && phase.showsRelease();
    }

    public static boolean showsRelease(UpdateState state) {
        if (state == null || state.phase == null) return false;
        if (state.phase.showsRelease()) return true;
        return state.phase == UpdatePhase.FAILED && state.release != null;
    }

    /** 全宽详情页是否有「主下载按钮」。 */
    public static boolean hasDetailAction(UpdateState state) { return showsRelease(state); }

    /** 全宽详情页是否有「查看更新说明 / 查看完整说明」按钮。 */
    public static boolean hasDetailNotesButton(UpdateState state, boolean hasCurrentNotes) {
        if (showsRelease(state)) {
            return state.release != null && state.release.noteItemCount() > 0;
        }
        return hasCurrentNotes;
    }

    public static boolean focusable(int focus, UpdatePhase phase) {
        if (focus == DETAIL_FOCUS_ACTION) return showsRelease(phase);
        if (focus == DETAIL_FOCUS_NOTES) return false; // 需要完整数据版重载
        return focus >= DETAIL_FOCUS_CHECK && focus <= DETAIL_FOCUS_CHANNEL;
    }

    public static boolean focusable(int focus, UpdateState state) {
        return focusable(focus, state, false);
    }

    public static boolean focusable(int focus, UpdateState state, boolean hasCurrentNotes) {
        if (focus == DETAIL_FOCUS_CHECK || focus == DETAIL_FOCUS_CHANNEL) return true;
        if (focus == DETAIL_FOCUS_ACTION) return hasDetailAction(state) || cancelEnabled(state);
        if (focus == DETAIL_FOCUS_NOTES) return hasDetailNotesButton(state, hasCurrentNotes);
        return false;
    }

    public static int nextFocus(int focus, int step, UpdatePhase phase) {
        int probe = focus + step;
        while (probe >= DETAIL_FOCUS_CHECK && probe <= DETAIL_FOCUS_CHANNEL) {
            if (probe == DETAIL_FOCUS_CHECK || probe == DETAIL_FOCUS_CHANNEL) return probe;
            if (probe == DETAIL_FOCUS_ACTION && showsRelease(phase)) return probe;
            probe += step;
        }
        return focus;
    }

    public static int nextFocus(int focus, int step, UpdateState state) {
        return nextDetailFocus(focus, step, state, false);
    }

    /** 全宽详情页垂直焦点移动（跳过当前态不显示的按钮，边界停住）。 */
    public static int nextDetailFocus(int focus, int step, UpdateState state, boolean hasCurrentNotes) {
        if (step == 0) return focus;
        int probe = focus + step;
        while (probe >= DETAIL_FOCUS_CHECK && probe <= DETAIL_FOCUS_CHANNEL) {
            if (focusable(probe, state, hasCurrentNotes)) return probe;
            probe += step;
        }
        return focus;
    }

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
