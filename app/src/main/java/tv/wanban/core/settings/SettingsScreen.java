package tv.wanban.core.settings;

import tv.wanban.arcade.BuildConfig;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.io.File;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.service.apps.AppLibrary;
import tv.wanban.service.plugin.PluginCenter;
import tv.wanban.service.update.ReleaseInfo;
import tv.wanban.service.update.UpdateCenter;
import tv.wanban.service.update.UpdateChannel;
import tv.wanban.service.update.UpdateInstaller;
import tv.wanban.service.update.UpdatePhase;
import tv.wanban.service.update.UpdateState;

/**
 * v0.4.1：设置模块的绘制与按键处理（首页 + 版本与更新子页）。
 *
 * <p>坐标口径：设计稿是 1920×1080，本 View 画布是 1280×720，{@link UiTokens#BOARD_TO_DESIGN}
 * 正好是 2/3，所以这里所有尺寸都按「设计 px」写常量、画之前乘一次系数，跟设计稿逐图层
 * 对得上（sp = dp = 设计px ÷ 2）。
 *
 * <p>v0.4.0.4 排版口径对齐《玩伴TV UI 设计规范 v1.0》：
 * <ul>
 *   <li>字号只取四档基线：H1 48 / H2 32 / 正文 24–28 / 辅助 22（20–24 区间）；20px 是绝对下限。</li>
 *   <li>所有文字在各自的盒子内按字体度量垂直居中，不再用「顶边减 ascent」的基线写法，
 *       避免加粗 / 普通切换或行高变化时文字上下跳位；文案不越出卡片边框。</li>
 *   <li>焦点描边 4px 按 Outside 外扩绘制；普通描边向内收，边框不再占用内容区。</li>
 *   <li>圆角只用五档：0 / 10 / 18 / 24 / 999。</li>
 * </ul>
 *
 * <p>版本与更新的四个状态（已是最新 / 发现新版本 / 下载中 / 待安装）是同一页的变体，
 * 全程不弹窗：状态只改卡片内容和按钮文案，焦点位置不动。
 */
public final class SettingsScreen implements UpdateCenter.Listener, PluginCenter.Listener {
    /* ---------------- 字号阶梯（设计 px；规范 §2.1 / §2.2） ---------------- */
    private static final float TEXT_H1 = 48f;       // 页面大标题
    private static final float TEXT_H2 = 32f;       // 分区 / 卡片标题
    private static final float TEXT_ITEM = 28f;     // 列表项标题 / 按钮（正文上限 28）
    private static final float TEXT_BODY = 24f;     // 正文 / 列表说明（正文基线 24）
    private static final float TEXT_CAPTION = 22f;  // 辅助说明 / 状态提示（20–24 区间）

    /* ---------------- 首页（设计 px） ---------------- */
    private static final float HOME_X = 128f;
    private static final float HOME_TITLE_TOP = 128f;
    private static final float HOME_TITLE_H = 64f;
    private static final float HOME_SUB_TOP = 200f;
    private static final float HOME_SUB_H = 32f;
    private static final float HOME_LINE_Y = 256f;
    private static final float HOME_LINE_W = 1664f;

    /* Left column: category nav card. */
    private static final float NAV_X = 128f;
    private static final float NAV_Y = 300f;
    private static final float NAV_W = 420f;
    private static final float NAV_ITEM_H = 112f;
    private static final float NAV_ITEM_GAP = 16f;
    private static final float NAV_PAD_X = 32f;
    private static final float NAV_TITLE_TOP = 20f;
    private static final float NAV_TITLE_H = 40f;
    private static final float NAV_DESC_TOP = 64f;
    private static final float NAV_DESC_H = 32f;

    /* Right column: category header + rows. */
    private static final float ROW_X = 596f;
    private static final float ROW_Y = 400f;
    private static final float ROW_W = 1196f;
    private static final float ROW_H = 112f;
    private static final float ROW_GAP = 16f;
    private static final float ROW_HEAD_TITLE_TOP = 300f;
    private static final float ROW_HEAD_TITLE_H = 40f;
    private static final float ROW_HEAD_DESC_TOP = 344f;
    private static final float ROW_HEAD_DESC_H = 32f;
    private static final float ROW_PAD_X = 40f;
    private static final float ROW_TITLE_TOP = 20f;
    private static final float ROW_TITLE_H = 36f;
    private static final float ROW_DESC_TOP = 60f;
    private static final float ROW_DESC_H = 32f;
    private static final float ROW_VALUE_RIGHT = 1748f;
    private static final float ROW_CHEVRON_CENTER_X = 1772f;

    private static final float FOOT_X = 596f;
    private static final float FOOT_TOP = 944f;
    private static final float FOOT_H = 32f;

    private static final float HINT_X = 320f;
    private static final float HINT_TOP = 1010f;
    private static final float HINT_H = 30f;

    /* Update page header + left sidebar. */
    private static final float UPD_LEFT = 128f;
    private static final float UPD_SIDE_W = 192f;
    private static final float UPD_SIDE_BACK_Y = 320f;
    private static final float UPD_SIDE_ACTIVE_Y = 388f;
    private static final float UPD_SIDE_ITEM_H = 56f;
    private static final float UPD_X = 320f;
    private static final float UPD_BREAD_TOP = 132f;
    private static final float UPD_BREAD_H = 28f;
    private static final float UPD_TITLE_TOP = 164f;
    private static final float UPD_TITLE_H = 64f;
    private static final float UPD_SUB_TOP = 232f;
    private static final float UPD_SUB_H = 32f;
    private static final float UPD_LINE_Y = 296f;
    private static final float UPD_LINE_W = 1472f;
    private static final float CARD_RIGHT = 1792f;

    /* Current version card. */
    private static final float CARD1_Y = 320f;
    private static final float CARD1_H = 152f;
    private static final float ICON_X = 360f;
    private static final float ICON_SIZE = 84f;
    private static final float ICON_Y = CARD1_Y + (CARD1_H - ICON_SIZE) / 2f;
    private static final float VER_TEXT_X = 476f;
    private static final float VER_LABEL_TOP = 340f;
    private static final float VER_LABEL_H = 28f;
    private static final float VER_VALUE_TOP = 368f;
    private static final float VER_VALUE_H = 40f;
    private static final float VER_STATUS_TOP = 414f;
    private static final float VER_STATUS_H = 30f;
    private static final float CHECK_X = 1428f;
    private static final float CHECK_W = 344f;
    private static final float CHECK_H = 88f;
    private static final float CHECK_Y = CARD1_Y + (CARD1_H - CHECK_H) / 2f;

    /* New version card: height shrinks with notes, no blank block when empty. */
    private static final float CARD2_GAP = 20f;
    private static final float CARD2_TEXT_X = 360f;
    private static final float REL_LABEL_TOP = 24f;
    private static final float REL_LABEL_H = 28f;
    private static final float REL_TITLE_TOP = 54f;
    private static final float REL_TITLE_H = 40f;
    private static final float REL_META_TOP = 96f;
    private static final float REL_META_H = 28f;
    private static final float REL_NOTE_TOP = 132f;
    private static final float REL_NOTE_H = 30f;
    private static final float REL_NOTE_STEP = 32f;
    private static final float REL_H_COMPACT = 196f;
    private static final float REL_INFO_H = 28f;
    private static final float REL_BOTTOM_PAD = 18f;
    private static final float ACTION_DIV_X = 1384f;
    private static final float ACTION_X = 1424f;
    private static final float ACTION_W = 336f;
    private static final float ACTION_H = 96f;
    private static final float PROGRESS_W = 984f;
    private static final float PROGRESS_H = 16f;

    /* Update settings card: channel / auto check / accelerator. */
    private static final float CARD3_GAP = 20f;
    private static final float CARD3_H = 200f;
    private static final float CH_TITLE_TOP = 24f;
    private static final float CH_TITLE_H = 40f;
    private static final float SEG_X = 360f;
    private static final float SEG_TOP = 74f;
    private static final float SEG_W = 520f;
    private static final float SEG_H = 56f;
    private static final float SEG_PAD = 4f;
    private static final float SEG_ACTIVE_W = (SEG_W - SEG_PAD * 2f) / 2f;
    private static final float CH_HINT_TOP = 138f;
    private static final float CH_HINT_H = 30f;
    private static final float AUTO_X = 1072f;
    private static final float AUTO_TITLE_TOP = 24f;
    private static final float AUTO_TITLE_H = 40f;
    private static final float AUTO_HINT_TOP = 66f;
    private static final float AUTO_HINT_H = 30f;
    private static final float AUTO_DIV_Y = 132f;
    private static final float TOGGLE_X = 1696f;
    private static final float TOGGLE_TOP = 38f;
    private static final float TOGGLE_W = 104f;
    private static final float TOGGLE_H = 46f;
    private static final float PROXY_ROW_X = 1072f;
    private static final float PROXY_ROW_TOP = 136f;
    private static final float PROXY_ROW_H = 56f;
    private static final float PROXY_ROW_RIGHT = 1752f;
    private static final float PROXY_VALUE_RIGHT = 1712f;
    private static final float PROXY_CHEVRON_CENTER_X = 1736f;

    private final ArcadeView view;
    private final Context context;
    private final UpdateCenter center;
    private final PluginCenter plugins;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int screen = SettingsPage.SCREEN_HOME;
    private int focus = SettingsPage.CATEGORY_GENERAL;
    private int category = SettingsPage.CATEGORY_GENERAL;
    private int updateFocus = SettingsPage.FOCUS_CHECK;
    private String hint = "";
    private long hintUntil;
    private String seenPluginResult = "";
    private String seenPluginError = "";
    private String seenLayoutResult = "";
    private String seenLayoutError = "";

    public SettingsScreen(ArcadeView view, Context context) {
        this.view = view;
        this.context = context;
        this.center = UpdateCenter.get(context);
        center.addListener(this);
        this.plugins = PluginCenter.get();
        if (plugins != null) plugins.addListener(this);
    }

    /* ---------------- 状态 ---------------- */

    int screen() {
        return screen;
    }

    boolean onUpdateScreen() {
        return screen == SettingsPage.SCREEN_UPDATE;
    }

    /** 当前所在页面是否处于「更新中/有可安装包」，供返回键与页面切换判断。 */
    boolean updateBusy() {
        UpdateState state = center.state();
        return state.phase == UpdatePhase.DOWNLOADING;
    }

    public void enterHome() {
        screen = SettingsPage.SCREEN_HOME;
        category = SettingsPage.CATEGORY_GENERAL;
        /* 与其它菜单一致：进入设置先落在左栏分类上，右或 OK 才进右侧内容。 */
        focus = SettingsPage.CATEGORY_GENERAL;
        view.invalidate();
    }

    void enterUpdate() {
        screen = SettingsPage.SCREEN_UPDATE;
        category = SettingsPage.CATEGORY_UPDATE;
        updateFocus = SettingsPage.FOCUS_CHECK;
        center.syncReadyFromDisk();
        view.invalidate();
    }

    /** 返回键：更新页回首页，首页不动（交给大厅原有逻辑退出）。 */
    public boolean handleBack() {
        if (screen == SettingsPage.SCREEN_UPDATE) {
            screen = SettingsPage.SCREEN_HOME;
            focus = SettingsPage.CATEGORY_UPDATE;
            view.invalidate();
            return true;
        }
        return false;
    }

    /* ---------------- 交互协议步骤 2：FocusModel 桥接 ---------------- */

    /** 当前页可聚焦项数量（首页与更新页都是 6 个：左栏分类/返回 + 右侧内容）。 */
    public int itemCount() { return SettingsPage.HOME_FOCUS_COUNT; }

    /** 当前焦点项编号（首页与更新页各自的聚焦编号空间与 SettingsPage 常量一致）。 */
    public int itemFocus() { return screen == SettingsPage.SCREEN_HOME ? focus : updateFocus; }

    /** 设置焦点（悬停 / 方向移动都走这里）；越界或当前页不可聚焦时忽略。 */
    public boolean focusItem(int index) {
        if (index < 0 || index >= itemCount()) return false;
        if (screen == SettingsPage.SCREEN_HOME) {
            if (!SettingsPage.isCategoryFocus(index) && SettingsPage.rowOfFocus(index) >= rowCount()) return false;
            if (focus == index) return false;
            focus = index;
            view.invalidate();
            return true;
        }
        if (!SettingsPage.focusable(index, center.state())) return false;
        if (updateFocus == index) return false;
        updateFocus = index;
        view.invalidate();
        return true;
    }

    /** 方向导航（FocusModel.move）：dx/dy 换算成既有双栏/子页导航。 */
    public boolean moveItem(int dx, int dy) {
        int beforeFocus = itemFocus();
        int beforeCategory = category;
        int beforeScreen = screen;
        move(dy, dx);
        return beforeFocus != itemFocus() || beforeCategory != category || beforeScreen != screen;
    }

    /** 激活指定项（FocusModel.activate）：先落焦点再执行既有确认逻辑。 */
    public boolean activateItem(int index) {
        if (index < 0 || index >= itemCount()) return false;
        if (itemFocus() != index) focusItem(index);
        if (itemFocus() != index) return false;
        activate();
        view.invalidate();
        return true;
    }

    /** 指针/触摸命中当前页的可聚焦项（坐标与画布同为 1280×720 设计坐标）。 */
    public int hitItem(float x, float y) {
        if (screen == SettingsPage.SCREEN_HOME) {
            for (int i = 0; i < SettingsPage.CATEGORY_COUNT; i++) {
                float left = px(NAV_X), top = px(navItemTop(i));
                if (x >= left && x <= left + px(NAV_W)
                        && y >= top && y <= top + px(NAV_ITEM_H)) return i;
            }
            for (int row = 0; row < rowCount(); row++) {
                float left = px(ROW_X), top = px(rowTop(row));
                if (x >= left && x <= left + px(ROW_W)
                        && y >= top && y <= top + px(rowH())) return SettingsPage.focusOfRow(row);
            }
            return -1;
        }
        UpdateState state = center.state();
        float backLeft = px(UPD_LEFT), backTop = px(UPD_SIDE_BACK_Y);
        if (x >= backLeft && x <= backLeft + px(UPD_SIDE_W)
                && y >= backTop && y <= backTop + px(UPD_SIDE_ITEM_H)) return SettingsPage.FOCUS_BACK;
        float checkLeft = px(CHECK_X), checkTop = px(CHECK_Y);
        if (x >= checkLeft && x <= checkLeft + px(CHECK_W)
                && y >= checkTop && y <= checkTop + px(CHECK_H)) return SettingsPage.FOCUS_CHECK;
        if (SettingsPage.showsRelease(state)) {
            float actionTop = card2Top() + (card2Height(state) - ACTION_H) / 2f;
            float left = px(ACTION_X), top = px(actionTop);
            if (x >= left && x <= left + px(ACTION_W)
                    && y >= top && y <= top + px(ACTION_H)) return SettingsPage.FOCUS_ACTION;
        }
        float cardTop = card3Top(state);
        float segLeft = px(SEG_X), segTop = px(cardTop + SEG_TOP);
        if (x >= segLeft && x <= segLeft + px(SEG_W)
                && y >= segTop && y <= segTop + px(SEG_H)) return SettingsPage.FOCUS_CHANNEL;
        if (x >= px(1040f) && x <= px(PROXY_ROW_RIGHT)
                && y >= px(cardTop + 16f) && y <= px(cardTop + AUTO_DIV_Y)) return SettingsPage.FOCUS_AUTO;
        float proxyLeft = px(PROXY_ROW_X), proxyTop = px(cardTop + PROXY_ROW_TOP);
        if (x >= proxyLeft && x <= px(PROXY_ROW_RIGHT)
                && y >= proxyTop && y <= proxyTop + px(PROXY_ROW_H)) return SettingsPage.FOCUS_PROXY;
        return -1;
    }

    @Override public void onUpdateState(UpdateState state) {
        view.invalidate();
    }

    @Override public void onPluginState() {
        maybePluginToast();
        view.invalidate();
    }

    /** 插件任务结束时给一次性提示（更新成功 / 已是最新 / 失败），避免重复弹。 */
    private void maybePluginToast() {
        if (plugins == null || plugins.isBusy()) return;
        String result = plugins.lastResult();
        if (result != null && !result.isEmpty() && !result.equals(seenPluginResult)) {
            seenPluginResult = result;
            if ("updated".equals(result)) {
                toast("手柄页已更新到 v" + plugins.currentVersion());
            } else if ("latest".equals(result)) {
                toast("手柄页已是最新");
            }
        }
        String error = plugins.lastError();
        if (error != null && !error.isEmpty() && !error.equals(seenPluginError)) {
            seenPluginError = error;
            toast("手柄页更新失败：" + error);
        }
        /* v0.5.2.2：布局包结果与手柄页独立去重，文案区分。 */
        String layoutResult = plugins.layoutResult();
        if (layoutResult != null && !layoutResult.isEmpty() && !layoutResult.equals(seenLayoutResult)) {
            seenLayoutResult = layoutResult;
            if ("updated".equals(layoutResult)) {
                toast("布局包已更新到 v" + plugins.layoutVersion());
            } else if ("latest".equals(layoutResult)) {
                toast("布局包已是最新");
            }
        }
        String layoutError = plugins.layoutError();
        if (layoutError != null && !layoutError.isEmpty() && !layoutError.equals(seenLayoutError)) {
            seenLayoutError = layoutError;
            toast("布局包更新失败：" + layoutError);
        }
    }

    private void toast(String text) {
        hint = text == null ? "" : text;
        hintUntil = SystemClock.uptimeMillis() + 3200L;
        view.invalidate();
    }

    /* ---------------- 按键 ---------------- */

    public boolean dispatchKey(int action) {
        switch (action) {
            case KeyEvent.KEYCODE_DPAD_UP: return move(-1, 0);
            case KeyEvent.KEYCODE_DPAD_DOWN: return move(1, 0);
            case KeyEvent.KEYCODE_DPAD_LEFT: return move(0, -1);
            case KeyEvent.KEYCODE_DPAD_RIGHT: return move(0, 1);
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                activate();
                return true;
            default:
                return false;
        }
    }

    private boolean move(int dy, int dx) {
        if (screen == SettingsPage.SCREEN_HOME) return moveHome(dy, dx);
        return moveUpdate(dy, dx);
    }

    /**
     * 首页双栏焦点：
     * <ul>
     *   <li>左栏：上下切分类，最上再按上交给顶部 tab；右 / OK 进右栏第一行。</li>
     *   <li>右栏：上下切行（到顶/到底停住，不回跳）；按左回到左栏当前分类。</li>
     * </ul>
     */
    private boolean moveHome(int dy, int dx) {
        if (SettingsPage.isCategoryFocus(focus)) {
            if (dx < 0) return true;
            if (dx > 0) {
                category = focus;
                focus = SettingsPage.focusOfRow(0);
                view.invalidate();
                return true;
            }
            if (dy == 0) return true;
            int next = SettingsPage.movedCategory(category, dy);
            if (next == SettingsPage.FOCUS_TOP_TAB) {
                view.settingsFocusTopTab();
                return true;
            }
            if (next != category) {
                category = next;
                focus = next;
                view.invalidate();
            }
            return true;
        }
        /* 右栏：当前分类下的条目。 */
        if (dx < 0) {
            focus = category;
            view.invalidate();
            return true;
        }
        if (dx > 0 || dy == 0) return true;
        int row = SettingsPage.rowOfFocus(focus);
        int next = SettingsPage.movedRow(row, dy, rowCount());
        if (next != row) {
            focus = SettingsPage.focusOfRow(next);
            view.invalidate();
        }
        return true;
    }

    private int rowCount() {
        return SettingsPage.homeRowCount(category);
    }

    private boolean moveUpdate(int dy, int dx) {
        UpdateState updateState = center.state();
        if (dx < 0) {
            updateFocus = SettingsPage.FOCUS_BACK;
            view.invalidate();
            return true;
        }
        if (dx > 0 && updateFocus == SettingsPage.FOCUS_BACK) {
            updateFocus = SettingsPage.FOCUS_CHECK;
            view.invalidate();
            return true;
        }
        if (dy != 0 && updateFocus != SettingsPage.FOCUS_BACK) {
            int next = SettingsPage.nextFocus(updateFocus, dy, updateState);
            if (next != updateFocus) {
                updateFocus = next;
                view.invalidate();
            }
        }
        return true;
    }

    private void activate() {
        if (screen == SettingsPage.SCREEN_HOME) {
            activateHome();
            return;
        }
        activateUpdate();
    }

    private void activateHome() {
        if (SettingsPage.isCategoryFocus(focus)) {
            /* 左栏 OK 与右键一致：先选中右侧第一行，再由右栏 OK 进入（版本与更新子页同理）。 */
            category = focus;
            focus = SettingsPage.focusOfRow(0);
            view.invalidate();
            return;
        }
        int row = SettingsPage.rowOfFocus(focus);
        if (category == SettingsPage.CATEGORY_PLUGINS) {
            activatePlugin(row);
            return;
        }
        if (category == SettingsPage.CATEGORY_UPDATE) {
            if (row == SettingsPage.UPDATE_ROW_MINI) {
                checkMiniUpdate();
                return;
            }
            enterUpdate();
            return;
        }
        switch (row) {
            case SettingsPage.HOME_ROW_SOUND:
                view.settingsToggleSound();
                break;
            case SettingsPage.HOME_ROW_KEY_DEBUG:
                view.settingsToggleKeyDebug();
                break;
            case SettingsPage.HOME_ROW_PHONE_DIR:
                view.settingsTogglePadStick();
                break;
            case SettingsPage.HOME_ROW_PHONE_PAD:
                view.settingsTogglePhonePad();
                break;
            default:
                break;
        }
        view.invalidate();
    }

    /** 扩展与插件分类：手柄页 / 布局包（检查并更新）、两个恢复内置行、模拟器核心占位。 */
    private void activatePlugin(int row) {
        switch (row) {
            case SettingsPage.PLUGIN_ROW_PAD:
                if (plugins == null) {
                    toast("插件中心不可用");
                    return;
                }
                if (plugins.isBusy()) {
                    toast(plugins.isDownloading() ? "正在下载手柄页…" : "正在检查手柄页更新…");
                    return;
                }
                seenPluginResult = "";
                seenPluginError = "";
                if (plugins.checkAndInstall()) toast("正在检查手柄页更新…");
                break;
            case SettingsPage.PLUGIN_ROW_RESET:
                if (plugins == null) {
                    toast("插件中心不可用");
                    return;
                }
                if (plugins.isBusy()) {
                    toast("正在处理手柄页，请稍候");
                    return;
                }
                if (!plugins.hasPlugin()) {
                    toast("当前已是内置手柄页");
                    return;
                }
                if (plugins.restoreBuiltin()) toast("已恢复内置手柄页");
                break;
            case SettingsPage.PLUGIN_ROW_LAYOUT:
                if (plugins == null) {
                    toast("插件中心不可用");
                    return;
                }
                if (plugins.isBusy()) {
                    toast(plugins.layoutIsDownloading() ? "正在下载布局包…" : "正在检查布局包更新…");
                    return;
                }
                seenLayoutResult = "";
                seenLayoutError = "";
                if (plugins.checkAndInstallLayout()) toast("正在检查布局包更新…");
                break;
            case SettingsPage.PLUGIN_ROW_LAYOUT_RESET:
                if (plugins == null) {
                    toast("插件中心不可用");
                    return;
                }
                if (plugins.isBusy()) {
                    toast("正在处理布局包，请稍候");
                    return;
                }
                if (!plugins.hasLayout()) {
                    toast("当前已是内置布局");
                    return;
                }
                if (plugins.restoreBuiltinLayout()) toast("已恢复内置布局");
                break;
            default:
                toast("后续版本开放");
                break;
        }
        view.invalidate();
    }

    /** 过渡入口（方案 B）：显式触发小应用清单检查；只比对不下载，结果值由 AppLibrary 刷新。 */
    private void checkMiniUpdate() {
        AppLibrary library = AppLibrary.get();
        if (library == null) {
            toast("小应用更新不可用");
            return;
        }
        if (library.checking()) {
            toast("正在检查小应用更新…");
            return;
        }
        if (!library.checkForUpdates()) {
            toast("上一次检查还没结束");
            return;
        }
        toast("正在检查小应用更新…");
    }

    private String miniUpdateValue() {
        AppLibrary library = AppLibrary.get();
        if (library == null) {
            return SettingsPage.miniUpdateValue(false, false, false, 0);
        }
        return SettingsPage.miniUpdateValue(library.checking(), library.lastCheckAt() > 0L,
                !library.lastCheckError().isEmpty(), library.updateCount());
    }

    private void activateUpdate() {
        UpdateState state = center.state();
        switch (updateFocus) {
            case SettingsPage.FOCUS_BACK:
                screen = SettingsPage.SCREEN_HOME;
                focus = SettingsPage.CATEGORY_UPDATE;
                break;
            case SettingsPage.FOCUS_CHECK:
                if (state.phase == UpdatePhase.CHECKING) {
                    toast("正在检查更新…");
                } else if (!center.checkNow()) {
                    toast("上一次检查还没结束");
                }
                break;
            case SettingsPage.FOCUS_ACTION:
                activateAction(state);
                break;
            case SettingsPage.FOCUS_CHANNEL: {
                UpdateChannel next = center.channel().toggle();
                if (!center.setChannel(next)) {
                    toast(SettingsPage.TEXT_BETA_LOCKED);
                }
                break;
            }
            case SettingsPage.FOCUS_AUTO:
                center.setAutoCheck(!center.autoCheck());
                break;
            case SettingsPage.FOCUS_PROXY:
                view.settingsToggleAccelerator();
                toast("下载代理：" + view.settingsAcceleratorOptionText());
                break;
            default:
                break;
        }
        view.invalidate();
    }

    private void activateAction(UpdateState state) {
        switch (state.phase) {
            case FOUND:
            case FAILED:
                if (!center.startDownload()) toast("下载未能启动，请稍后重试");
                break;
            case READY:
                installApk();
                break;
            case DOWNLOADING:
                toast("正在下载 " + state.percent() + "%，请稍候");
                break;
            default:
                break;
        }
    }

    private void installApk() {
        File apk = center.apkFile();
        if (apk == null) {
            toast("安装包不存在，请重新下载");
            return;
        }
        if (UpdateInstaller.needsPermission(context)) {
            toast(SettingsPage.TEXT_INSTALL_NEED_PERMISSION);
            UpdateInstaller.requestPermission(context);
            return;
        }
        if (!UpdateInstaller.install(context, apk)) toast("无法拉起安装界面");
    }

    /* ---------------- 绘制 ---------------- */

    public void draw(Canvas c) {
        c.drawColor(UiTokens.BACKGROUND);
        view.drawSettingsTopBar(c);
        if (screen == SettingsPage.SCREEN_HOME) drawHome(c);
        else drawUpdate(c);
        drawHint(c);
    }

    private void drawHint(Canvas c) {
        if (hint == null || hint.isEmpty()) return;
        if (SystemClock.uptimeMillis() > hintUntil) {
            hint = "";
            return;
        }
        textInBox(c, hint, px(HINT_X), px(HINT_TOP), px(HINT_H), px(TEXT_CAPTION),
                UiTokens.ACCENT, false);
    }

    private void drawHome(Canvas c) {
        textInBox(c, SettingsPage.PAGE_HOME_TITLE, px(HOME_X), px(HOME_TITLE_TOP),
                px(HOME_TITLE_H), px(TEXT_H1), UiTokens.SPEC_TEXT_PRIMARY, true);
        textInBox(c, SettingsPage.PAGE_HOME_SUB, px(HOME_X), px(HOME_SUB_TOP),
                px(HOME_SUB_H), px(TEXT_CAPTION), UiTokens.SPEC_TEXT_TERTIARY, false);
        line(c, px(HOME_X), px(HOME_LINE_Y), px(HOME_X + HOME_LINE_W),
                UiTokens.SPEC_BORDER_SUBTLE, px(2f));

        for (int i = 0; i < SettingsPage.CATEGORY_COUNT; i++) {
            drawNavItem(c, i);
        }
        /* 右栏列头：标明当前分类，双栏结构更明确。 */
        textInBox(c, SettingsPage.categoryTitle(category), px(ROW_X),
                px(ROW_HEAD_TITLE_TOP), px(ROW_HEAD_TITLE_H), px(TEXT_H2),
                UiTokens.PRIMARY, true);
        textInBox(c, SettingsPage.categoryDesc(category), px(ROW_X),
                px(ROW_HEAD_DESC_TOP), px(ROW_HEAD_DESC_H), px(TEXT_BODY),
                UiTokens.SPEC_TEXT_TERTIARY, false);
        for (int row = 0; row < rowCount(); row++) {
            drawSettingRow(c, row);
        }
        textInBox(c, SettingsPage.HOME_FOOT, px(FOOT_X), px(FOOT_TOP), px(FOOT_H),
                px(TEXT_CAPTION), UiTokens.SPEC_TEXT_MUTED, false);
    }

    private float navItemTop(int index) {
        return NAV_Y + index * (NAV_ITEM_H + NAV_ITEM_GAP);
    }

    private void drawNavItem(Canvas c, int index) {
        boolean focused = focus == index;
        boolean current = category == index;
        float top = navItemTop(index);
        rect(c, px(NAV_X), px(top), px(NAV_X + NAV_W), px(top + NAV_ITEM_H),
                focused ? UiTokens.SPEC_NAV_ACTIVE_FILL
                        : (current ? UiTokens.SURFACE : UiTokens.SPEC_SURFACE_ALT),
                UiTokens.SPEC_RADIUS_LG);
        if (focused) {
            ring(c, px(NAV_X), px(top), px(NAV_X + NAV_W), px(top + NAV_ITEM_H),
                    UiTokens.SPEC_RADIUS_LG);
        } else {
            strokeRect(c, px(NAV_X), px(top), px(NAV_X + NAV_W), px(top + NAV_ITEM_H),
                    UiTokens.OUTLINE, UiTokens.SPEC_RADIUS_LG);
        }
        int titleColor = current || focused ? UiTokens.PRIMARY : UiTokens.SPEC_TEXT_PRIMARY;
        textInBox(c, SettingsPage.categoryTitle(index), px(NAV_X + NAV_PAD_X),
                px(top + NAV_TITLE_TOP), px(NAV_TITLE_H), px(TEXT_H2), titleColor, true);
        textInBox(c, SettingsPage.categoryDesc(index), px(NAV_X + NAV_PAD_X),
                px(top + NAV_DESC_TOP), px(NAV_DESC_H), px(TEXT_BODY),
                UiTokens.SPEC_TEXT_SECONDARY, false);
    }

    private float rowH() { return rowCount() > 4 ? 96f : ROW_H; }

    private float rowGap() { return rowCount() > 4 ? 10f : ROW_GAP; }

    private float rowTop(int row) {
        return ROW_Y + row * (rowH() + rowGap());
    }

    private void drawSettingRow(Canvas c, int row) {
        boolean focused = focus == SettingsPage.focusOfRow(row);
        float top = rowTop(row);
        rect(c, px(ROW_X), px(top), px(ROW_X + ROW_W), px(top + ROW_H),
                focused ? UiTokens.SPEC_ELEVATED : UiTokens.SURFACE, UiTokens.SPEC_RADIUS_LG);
        if (focused) {
            ring(c, px(ROW_X), px(top), px(ROW_X + ROW_W), px(top + ROW_H),
                    UiTokens.SPEC_RADIUS_LG);
        } else {
            strokeRect(c, px(ROW_X), px(top), px(ROW_X + ROW_W), px(top + ROW_H),
                    UiTokens.OUTLINE, UiTokens.SPEC_RADIUS_LG);
        }
        float textX = px(ROW_X + ROW_PAD_X);
        if (category == SettingsPage.CATEGORY_PLUGINS) {
            boolean on = SettingsPage.pluginRowEnabled(row);
            textInBox(c, SettingsPage.pluginRowTitle(row), textX, px(top + ROW_TITLE_TOP),
                    px(ROW_TITLE_H), px(TEXT_ITEM),
                    on ? UiTokens.SPEC_TEXT_PRIMARY : UiTokens.SPEC_TEXT_SECONDARY, true);
            textInBox(c, SettingsPage.pluginRowDesc(row), textX, px(top + ROW_DESC_TOP),
                    px(ROW_DESC_H), px(TEXT_BODY), UiTokens.SPEC_TEXT_SECONDARY, false);
            String value;
            if (row == SettingsPage.PLUGIN_ROW_PAD) {
                PluginCenter pc = plugins;
                value = pc == null ? SettingsPage.PLUGIN_PAD_BUILTIN : SettingsPage.pluginPadValue(
                        pc.isChecking(), pc.isDownloading(), pc.percent(), pc.currentVersion(),
                        pc.latestVersion(), pc.lastError());
            } else if (row == SettingsPage.PLUGIN_ROW_RESET) {
                PluginCenter pc = plugins;
                value = pc == null ? SettingsPage.PLUGIN_PAD_BUILTIN
                        : SettingsPage.pluginResetValue(pc.hasPlugin(), pc.currentVersion());
            } else if (row == SettingsPage.PLUGIN_ROW_LAYOUT) {
                PluginCenter pc = plugins;
                value = pc == null ? SettingsPage.PLUGIN_PAD_BUILTIN : SettingsPage.pluginLayoutValue(
                        pc.layoutIsChecking(), pc.layoutIsDownloading(), pc.layoutPercent(),
                        pc.layoutVersion(), pc.layoutLatestVersion(), pc.layoutError());
            } else if (row == SettingsPage.PLUGIN_ROW_LAYOUT_RESET) {
                PluginCenter pc = plugins;
                value = pc == null ? SettingsPage.PLUGIN_PAD_BUILTIN
                        : SettingsPage.pluginLayoutResetValue(pc.hasLayout(), pc.layoutVersion());
            } else {
                value = SettingsPage.PLUGIN_SOON;
            }
            textRightInBox(c, value, px(ROW_VALUE_RIGHT), px(top), px(rowH()), px(TEXT_BODY),
                    !on ? UiTokens.SPEC_TEXT_MUTED
                            : (focused ? UiTokens.PRIMARY : UiTokens.SPEC_TEXT_SECONDARY), on);
            if (on) {
                textCenterInBox(c, "›", px(ROW_CHEVRON_CENTER_X), px(top), px(rowH()),
                        px(TEXT_H2), UiTokens.SPEC_TEXT_MUTED, false);
            }
            return;
        }
        if (category == SettingsPage.CATEGORY_UPDATE) {
            if (row == SettingsPage.UPDATE_ROW_MINI) {
                textInBox(c, SettingsPage.UPDATE_MINI_TITLE, textX, px(top + ROW_TITLE_TOP),
                        px(ROW_TITLE_H), px(TEXT_ITEM), UiTokens.SPEC_TEXT_PRIMARY, true);
                textInBox(c, SettingsPage.UPDATE_MINI_DESC, textX, px(top + ROW_DESC_TOP),
                        px(ROW_DESC_H), px(TEXT_BODY), UiTokens.SPEC_TEXT_SECONDARY, false);
                textRightInBox(c, miniUpdateValue(), px(ROW_VALUE_RIGHT),
                        px(top), px(rowH()), px(TEXT_BODY),
                        focused ? UiTokens.PRIMARY : UiTokens.SPEC_TEXT_SECONDARY, true);
                textCenterInBox(c, "›", px(ROW_CHEVRON_CENTER_X), px(top), px(rowH()),
                        px(TEXT_H2), UiTokens.SPEC_TEXT_MUTED, false);
                return;
            }
            /* 版本与更新分类下第一行：OK 进入更新子页。 */
            textInBox(c, SettingsPage.CATEGORY_UPDATE_TITLE, textX, px(top + ROW_TITLE_TOP),
                    px(ROW_TITLE_H), px(TEXT_ITEM), UiTokens.SPEC_TEXT_PRIMARY, true);
            textInBox(c, SettingsPage.CATEGORY_UPDATE_DESC, textX, px(top + ROW_DESC_TOP),
                    px(ROW_DESC_H), px(TEXT_BODY), UiTokens.SPEC_TEXT_SECONDARY, false);
            textRightInBox(c, "v" + BuildConfig.VERSION_NAME, px(ROW_VALUE_RIGHT),
                    px(top), px(rowH()), px(TEXT_BODY),
                    focused ? UiTokens.PRIMARY : UiTokens.SPEC_TEXT_SECONDARY, true);
            textCenterInBox(c, "›", px(ROW_CHEVRON_CENTER_X), px(top), px(rowH()),
                    px(TEXT_H2), UiTokens.SPEC_TEXT_MUTED, false);
            return;
        }
        textInBox(c, SettingsPage.title(row), textX, px(top + ROW_TITLE_TOP),
                px(ROW_TITLE_H), px(TEXT_ITEM), UiTokens.SPEC_TEXT_PRIMARY, true);
        textInBox(c, SettingsPage.desc(row), textX, px(top + ROW_DESC_TOP),
                px(ROW_DESC_H), px(TEXT_BODY), UiTokens.SPEC_TEXT_SECONDARY, false);

        String value = SettingsPage.homeValue(row, view.settingsSoundOn(), view.settingsKeyDebugOn(),
                view.settingsPadStick(), view.settingsPhonePadOn(), view.settingsPhonePadStatus());
        textRightInBox(c, value, px(ROW_VALUE_RIGHT), px(top), px(rowH()), px(TEXT_BODY),
                focused ? UiTokens.PRIMARY : UiTokens.SPEC_TEXT_SECONDARY, true);
        textCenterInBox(c, "›", px(ROW_CHEVRON_CENTER_X), px(top), px(rowH()),
                px(TEXT_H2), UiTokens.SPEC_TEXT_MUTED, false);
    }

    private void drawUpdate(Canvas c) {
        textInBox(c, SettingsPage.BREADCRUMB, px(UPD_X), px(UPD_BREAD_TOP), px(UPD_BREAD_H),
                px(TEXT_CAPTION), UiTokens.SPEC_TEXT_TERTIARY, false);
        textInBox(c, SettingsPage.PAGE_UPDATE_TITLE, px(UPD_X), px(UPD_TITLE_TOP),
                px(UPD_TITLE_H), px(TEXT_H1), UiTokens.SPEC_TEXT_PRIMARY, true);
        textInBox(c, SettingsPage.PAGE_UPDATE_SUB, px(UPD_X), px(UPD_SUB_TOP),
                px(UPD_SUB_H), px(TEXT_CAPTION), UiTokens.SPEC_TEXT_TERTIARY, false);
        line(c, px(UPD_X), px(UPD_LINE_Y), px(UPD_X + UPD_LINE_W),
                UiTokens.SPEC_BORDER_SUBTLE, px(2f));

        drawUpdateLeftNav(c);
        drawCurrentVersionCard(c);
        UpdateState state = center.state();
        if (SettingsPage.showsRelease(state)) drawReleaseCard(c, state);
        drawUpdateSettingsCard(c);
    }

    private float card2Top() {
        return CARD1_Y + CARD1_H + CARD2_GAP;
    }

    /* 只有拿到可展示的更新说明时才算「有说明」，空列表等同于没有说明。 */
    private boolean card2HasNotes(UpdateState state) {
        return state != null && state.release != null
                && state.release.notes != null && !state.release.notes.isEmpty();
    }

    /* 没有更新说明时卡片压到紧凑高度，说明区整块不占位。 */
    private float card2Height(UpdateState state) {
        if (!card2HasNotes(state)) return REL_H_COMPACT;
        int count = Math.min(state.release.notes.size(), ReleaseInfo.MAX_NOTES);
        return REL_NOTE_TOP + count * REL_NOTE_STEP + 56f;
    }

    /* 更新设置卡片紧贴上一张卡片，卡片被隐藏时不留空档。 */
    private float card3Top(UpdateState state) {
        if (!SettingsPage.showsRelease(state)) return card2Top();
        return card2Top() + card2Height(state) + CARD3_GAP;
    }

    /**
     * 更新子页左栏：父级「通用与操作」是返回入口（按左聚焦、OK / 返回回首页），
     * 当前页「版本与更新」用主色实心项标明所在位置；焦点框只画在返回入口上。
     */
    private void drawUpdateLeftNav(Canvas c) {
        boolean backFocused = updateFocus == SettingsPage.FOCUS_BACK;
        rect(c, px(UPD_LEFT), px(UPD_SIDE_BACK_Y), px(UPD_LEFT + UPD_SIDE_W),
                px(UPD_SIDE_BACK_Y + UPD_SIDE_ITEM_H),
                backFocused ? UiTokens.SPEC_ELEVATED : UiTokens.SPEC_SURFACE_ALT,
                UiTokens.SPEC_RADIUS_LG);
        if (backFocused) {
            ring(c, px(UPD_LEFT), px(UPD_SIDE_BACK_Y), px(UPD_LEFT + UPD_SIDE_W),
                    px(UPD_SIDE_BACK_Y + UPD_SIDE_ITEM_H), UiTokens.SPEC_RADIUS_LG);
        } else {
            strokeRect(c, px(UPD_LEFT), px(UPD_SIDE_BACK_Y), px(UPD_LEFT + UPD_SIDE_W),
                    px(UPD_SIDE_BACK_Y + UPD_SIDE_ITEM_H), UiTokens.OUTLINE,
                    UiTokens.SPEC_RADIUS_LG);
        }
        textCenterInBox(c, SettingsPage.CATEGORY_GENERAL_TITLE,
                px(UPD_LEFT + UPD_SIDE_W / 2f), px(UPD_SIDE_BACK_Y), px(UPD_SIDE_ITEM_H),
                px(TEXT_BODY), backFocused ? UiTokens.PRIMARY : UiTokens.SPEC_TEXT_SECONDARY, true);

        rect(c, px(UPD_LEFT), px(UPD_SIDE_ACTIVE_Y), px(UPD_LEFT + UPD_SIDE_W),
                px(UPD_SIDE_ACTIVE_Y + UPD_SIDE_ITEM_H), UiTokens.PRIMARY,
                UiTokens.SPEC_RADIUS_LG);
        textCenterInBox(c, SettingsPage.CATEGORY_UPDATE_TITLE,
                px(UPD_LEFT + UPD_SIDE_W / 2f), px(UPD_SIDE_ACTIVE_Y), px(UPD_SIDE_ITEM_H),
                px(TEXT_ITEM), UiTokens.SPEC_TEXT_PRIMARY, true);
    }

    private void card(Canvas c, float top, float height) {
        rect(c, px(UPD_X), px(top), px(CARD_RIGHT), px(top + height), UiTokens.SURFACE,
                UiTokens.SPEC_RADIUS_LG);
        strokeRect(c, px(UPD_X), px(top), px(CARD_RIGHT), px(top + height), UiTokens.OUTLINE,
                UiTokens.SPEC_RADIUS_LG);
    }

    private void drawCurrentVersionCard(Canvas c) {
        card(c, CARD1_Y, CARD1_H);
        rect(c, px(ICON_X), px(ICON_Y), px(ICON_X + ICON_SIZE), px(ICON_Y + ICON_SIZE),
                UiTokens.PRIMARY, UiTokens.SPEC_RADIUS_LG);
        textCenterInBox(c, "v", px(ICON_X + ICON_SIZE / 2f), px(ICON_Y), px(ICON_SIZE),
                px(TEXT_H2), UiTokens.SPEC_TEXT_PRIMARY, true);
        textInBox(c, "当前版本", px(VER_TEXT_X), px(VER_LABEL_TOP), px(VER_LABEL_H),
                px(TEXT_CAPTION), UiTokens.SPEC_TEXT_TERTIARY, false);
        textInBox(c, localVersionText(), px(VER_TEXT_X), px(VER_VALUE_TOP), px(VER_VALUE_H),
                px(TEXT_H2), UiTokens.SPEC_TEXT_PRIMARY, true);
        UpdateState state = center.state();
        textInBox(c, SettingsPage.statusLine(state, center.lastCheckText()), px(VER_TEXT_X),
                px(VER_STATUS_TOP), px(VER_STATUS_H), px(TEXT_CAPTION), statusColor(state), false);

        boolean focused = updateFocus == SettingsPage.FOCUS_CHECK;
        rect(c, px(CHECK_X), px(CHECK_Y), px(CHECK_X + CHECK_W), px(CHECK_Y + CHECK_H),
                focused ? UiTokens.SPEC_ELEVATED : UiTokens.SURFACE, UiTokens.SPEC_RADIUS_LG);
        if (focused) {
            ring(c, px(CHECK_X), px(CHECK_Y), px(CHECK_X + CHECK_W), px(CHECK_Y + CHECK_H),
                    UiTokens.SPEC_RADIUS_LG);
        } else {
            strokeRect(c, px(CHECK_X), px(CHECK_Y), px(CHECK_X + CHECK_W),
                    px(CHECK_Y + CHECK_H), UiTokens.OUTLINE, UiTokens.SPEC_RADIUS_LG);
        }
        textCenterInBox(c, SettingsPage.checkButtonText(state), px(CHECK_X + CHECK_W / 2f),
                px(CHECK_Y), px(CHECK_H), px(TEXT_ITEM),
                focused ? UiTokens.SPEC_TEXT_PRIMARY : UiTokens.SPEC_TEXT_SECONDARY, true);
    }

    private String localVersionText() {
        return "v" + BuildConfig.VERSION_NAME + "  ·  Build " + BuildConfig.VERSION_CODE;
    }

    private int statusColor(UpdateState state) {
        switch (state.phase) {
            case LATEST:
            case READY:
                return UiTokens.SUCCESS;
            case FOUND:
                return UiTokens.ACCENT;
            case DOWNLOADING:
            case CHECKING:
                return UiTokens.PRIMARY;
            case FAILED:
                return UiTokens.ERROR;
            default:
                return UiTokens.SPEC_TEXT_TERTIARY;
        }
    }

    private void drawReleaseCard(Canvas c, UpdateState state) {
        float cardTop = card2Top();
        boolean hasNotes = card2HasNotes(state);
        float cardHeight = card2Height(state);
        float infoY = cardTop + cardHeight - REL_BOTTOM_PAD - REL_INFO_H;
        card(c, cardTop, cardHeight);
        int labelColor = state.phase == UpdatePhase.FAILED ? UiTokens.ERROR
                : (state.phase == UpdatePhase.READY ? UiTokens.SUCCESS : UiTokens.PRIMARY);
        textInBox(c, SettingsPage.releaseLabel(state), px(CARD2_TEXT_X),
                px(cardTop + REL_LABEL_TOP), px(REL_LABEL_H), px(TEXT_CAPTION),
                labelColor, true);
        textInBox(c, state.versionLabel(), px(CARD2_TEXT_X), px(cardTop + REL_TITLE_TOP),
                px(REL_TITLE_H), px(TEXT_H2), UiTokens.SPEC_TEXT_PRIMARY, true);

        String meta;
        if (state.phase == UpdatePhase.DOWNLOADING) {
            meta = state.progressText() + "  ·  " + state.remainingText();
        } else {
            meta = state.sizeText() + "  ·  " + state.publishedText() + "  ·  "
                    + state.diffText(BuildConfig.VERSION_NAME);
        }
        textInBox(c, meta, px(CARD2_TEXT_X), px(cardTop + REL_META_TOP),
                px(REL_META_H), px(TEXT_CAPTION), UiTokens.SPEC_TEXT_TERTIARY, false);

        if (hasNotes) {
            int line = 0;
            for (String note : state.release.notes) {
                textInBox(c, "·  " + note, px(CARD2_TEXT_X),
                        px(cardTop + REL_NOTE_TOP + line * REL_NOTE_STEP),
                        px(REL_NOTE_H), px(TEXT_BODY), UiTokens.SPEC_TEXT_SECONDARY, false);
                line++;
                if (line >= ReleaseInfo.MAX_NOTES) break;
            }
        }

        if (state.phase == UpdatePhase.DOWNLOADING) {
            float barTop = infoY + (REL_INFO_H - PROGRESS_H) / 2f;
            rect(c, px(CARD2_TEXT_X), px(barTop), px(CARD2_TEXT_X + PROGRESS_W),
                    px(barTop + PROGRESS_H), UiTokens.SPEC_ELEVATED, 8f);
            float fill = Math.max(0f, Math.min(1f, state.percent() / 100f));
            if (fill > 0f) {
                rect(c, px(CARD2_TEXT_X), px(barTop),
                        px(CARD2_TEXT_X + PROGRESS_W * fill), px(barTop + PROGRESS_H),
                        UiTokens.PRIMARY, 8f);
            }
        } else {
            textInBox(c, "安装包大小 " + UpdateState.formatBytes(releaseSize(state))
                    + "  ·  签名校验 通过", px(CARD2_TEXT_X), px(infoY), px(REL_INFO_H),
                    px(TEXT_CAPTION), UiTokens.SPEC_TEXT_MUTED, false);
        }

        line(c, px(ACTION_DIV_X), px(cardTop + 24f), px(ACTION_DIV_X), UiTokens.OUTLINE,
                px(2f), px(cardTop + cardHeight - 24f));

        boolean focused = updateFocus == SettingsPage.FOCUS_ACTION;
        boolean enabled = SettingsPage.actionEnabled(state);
        float actionTop = cardTop + (cardHeight - ACTION_H) / 2f;
        rect(c, px(ACTION_X), px(actionTop), px(ACTION_X + ACTION_W), px(actionTop + ACTION_H),
                enabled ? UiTokens.PRIMARY : UiTokens.SPEC_ELEVATED, UiTokens.SPEC_RADIUS_LG);
        if (focused) {
            ring(c, px(ACTION_X), px(actionTop), px(ACTION_X + ACTION_W),
                    px(actionTop + ACTION_H), UiTokens.SPEC_RADIUS_LG);
        }
        textCenterInBox(c, SettingsPage.actionText(state), px(ACTION_X + ACTION_W / 2f),
                px(actionTop), px(ACTION_H), px(TEXT_ITEM),
                enabled ? UiTokens.SPEC_TEXT_PRIMARY : UiTokens.SPEC_TEXT_TERTIARY, true);
    }

    private long releaseSize(UpdateState state) {
        if (state.totalBytes > 0L) return state.totalBytes;
        return state.release == null ? 0L : state.release.apkSize;
    }

    private void drawUpdateSettingsCard(Canvas c) {
        float cardTop = card3Top(center.state());
        card(c, cardTop, CARD3_H);
        textInBox(c, SettingsPage.TEXT_CHANNEL_TITLE, px(CARD2_TEXT_X),
                px(cardTop + CH_TITLE_TOP), px(CH_TITLE_H), px(TEXT_H2),
                UiTokens.SPEC_TEXT_PRIMARY, true);

        boolean channelFocused = updateFocus == SettingsPage.FOCUS_CHANNEL;
        rect(c, px(SEG_X), px(cardTop + SEG_TOP), px(SEG_X + SEG_W), px(cardTop + SEG_TOP + SEG_H),
                UiTokens.BACKGROUND, UiTokens.SPEC_RADIUS_PILL);
        if (channelFocused) {
            ring(c, px(SEG_X), px(cardTop + SEG_TOP), px(SEG_X + SEG_W),
                    px(cardTop + SEG_TOP + SEG_H), UiTokens.SPEC_RADIUS_PILL);
        } else {
            strokeRect(c, px(SEG_X), px(cardTop + SEG_TOP), px(SEG_X + SEG_W),
                    px(cardTop + SEG_TOP + SEG_H), UiTokens.OUTLINE, UiTokens.SPEC_RADIUS_PILL);
        }

        UpdateChannel channel = center.channel();
        boolean stable = channel == UpdateChannel.STABLE;
        float activeX = stable ? SEG_X + SEG_PAD : SEG_X + SEG_PAD + SEG_ACTIVE_W;
        rect(c, px(activeX), px(cardTop + SEG_TOP + SEG_PAD),
                px(activeX + SEG_ACTIVE_W), px(cardTop + SEG_TOP + SEG_H - SEG_PAD),
                UiTokens.PRIMARY, UiTokens.SPEC_RADIUS_PILL);
        /* 两段都可选；若将来某条通道置灰，文案由 SettingsPage.channelNote 给出。 */
        float segTextTop = cardTop + SEG_TOP + SEG_PAD;
        float segTextH = SEG_H - SEG_PAD * 2f;
        textCenterInBox(c, UpdateChannel.OPTION_STABLE,
                px(SEG_X + SEG_PAD + SEG_ACTIVE_W / 2f), px(segTextTop), px(segTextH),
                px(TEXT_BODY), stable ? UiTokens.SPEC_TEXT_PRIMARY : UiTokens.SPEC_TEXT_MUTED, true);
        textCenterInBox(c, UpdateChannel.OPTION_BETA,
                px(SEG_X + SEG_PAD + SEG_ACTIVE_W * 1.5f), px(segTextTop), px(segTextH),
                px(TEXT_BODY), !stable ? UiTokens.SPEC_TEXT_PRIMARY : UiTokens.SPEC_TEXT_MUTED, true);
        String note = SettingsPage.channelNote(UpdateChannel.BETA);
        textInBox(c, SettingsPage.TEXT_CHANNEL_HINT + (note.isEmpty() ? "" : "  ·  Beta " + note),
                px(SEG_X), px(cardTop + CH_HINT_TOP), px(CH_HINT_H), px(TEXT_CAPTION),
                UiTokens.SPEC_TEXT_MUTED, false);

        line(c, px(1032f), px(cardTop + 24f), px(1032f), UiTokens.OUTLINE, px(2f),
                px(cardTop + CARD3_H - 24f));

        textInBox(c, SettingsPage.TEXT_AUTO_TITLE, px(AUTO_X), px(cardTop + AUTO_TITLE_TOP),
                px(AUTO_TITLE_H), px(TEXT_H2), UiTokens.SPEC_TEXT_PRIMARY, true);
        textInBox(c, SettingsPage.TEXT_AUTO_HINT, px(AUTO_X), px(cardTop + AUTO_HINT_TOP),
                px(AUTO_HINT_H), px(TEXT_CAPTION), UiTokens.SPEC_TEXT_MUTED, false);

        boolean auto = center.autoCheck();
        rect(c, px(TOGGLE_X), px(cardTop + TOGGLE_TOP),
                px(TOGGLE_X + TOGGLE_W), px(cardTop + TOGGLE_TOP + TOGGLE_H),
                auto ? UiTokens.PRIMARY : UiTokens.SPEC_ELEVATED, UiTokens.SPEC_RADIUS_PILL);
        float knobX = auto ? TOGGLE_X + TOGGLE_W - 5f - 36f : TOGGLE_X + 5f;
        rect(c, px(knobX), px(cardTop + TOGGLE_TOP + 5f),
                px(knobX + 36f), px(cardTop + TOGGLE_TOP + TOGGLE_H - 5f),
                auto ? UiTokens.SPEC_TEXT_PRIMARY : UiTokens.SPEC_TEXT_TERTIARY,
                UiTokens.SPEC_RADIUS_PILL);
        if (updateFocus == SettingsPage.FOCUS_AUTO) {
            ring(c, px(TOGGLE_X - 8f), px(cardTop + TOGGLE_TOP - 8f),
                    px(TOGGLE_X + TOGGLE_W + 8f), px(cardTop + TOGGLE_TOP + TOGGLE_H + 8f),
                    UiTokens.SPEC_RADIUS_PILL);
        }

        line(c, px(AUTO_X), px(cardTop + AUTO_DIV_Y), px(PROXY_ROW_RIGHT),
                UiTokens.OUTLINE, px(2f), px(cardTop + AUTO_DIV_Y));
        boolean proxyFocused = updateFocus == SettingsPage.FOCUS_PROXY;
        float proxyTop = cardTop + PROXY_ROW_TOP;
        if (proxyFocused) {
            ring(c, px(PROXY_ROW_X), px(proxyTop), px(PROXY_ROW_RIGHT),
                    px(proxyTop + PROXY_ROW_H), UiTokens.SPEC_RADIUS_SM);
        }
        textInBox(c, SettingsPage.TEXT_PROXY_TITLE, px(AUTO_X), px(proxyTop), px(PROXY_ROW_H),
                px(TEXT_H2), UiTokens.SPEC_TEXT_PRIMARY, true);
        textRightInBox(c, view.settingsAcceleratorOptionText(), px(PROXY_VALUE_RIGHT), px(proxyTop),
                px(PROXY_ROW_H), px(TEXT_BODY),
                proxyFocused ? UiTokens.PRIMARY : UiTokens.SPEC_TEXT_SECONDARY, true);
        textCenterInBox(c, "›", px(PROXY_CHEVRON_CENTER_X), px(proxyTop), px(PROXY_ROW_H),
                px(TEXT_H2), UiTokens.SPEC_TEXT_MUTED, false);
    }

    /* ---------------- 基础绘制 ---------------- */

    private static float px(float design) {
        return design * UiTokens.BOARD_TO_DESIGN;
    }

    private void paintFill(int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setStrokeWidth(0f);
        paint.setTypeface(Typeface.DEFAULT);
    }

    private void rect(Canvas c, float l, float t, float r, float b, int color, float radius) {
        paintFill(color);
        c.drawRoundRect(l, t, r, b, radius, radius, paint);
    }

    /** 普通描边按 Inside 向内收，不占用内容区（规范 §3.3 的对齐口径）。 */
    private void strokeRect(Canvas c, float l, float t, float r, float b, int color, float radius) {
        float sw = Math.max(1f, px(2f));
        float half = sw / 2f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(sw);
        paint.setColor(color);
        float rad = Math.max(0f, radius - half);
        c.drawRoundRect(l + half, t + half, r - half, b - half, rad, rad, paint);
    }

    /** 焦点描边 4px 按 Outside 外扩绘制（规范 §3.3）。 */
    private void ring(Canvas c, float l, float t, float r, float b, float radius) {
        float sw = UiTokens.SPEC_FOCUS_STROKE;
        float half = sw / 2f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(sw);
        paint.setColor(UiTokens.PRIMARY);
        float rad = radius + half;
        c.drawRoundRect(l - half, t - half, r + half, b + half, rad, rad, paint);
    }

    private void line(Canvas c, float x1, float y1, float x2, int color, float width) {
        line(c, x1, y1, x2, color, width, y1);
    }

    private void line(Canvas c, float x1, float y1, float x2, int color, float width, float y2) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, width));
        paint.setColor(color);
        c.drawLine(x1, y1, x2, y2, paint);
    }

    private void styleText(float size, int color, Paint.Align align, boolean bold) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTextAlign(align);
        paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    /** 以字体度量把文字垂直居中到 [top, top + height] 的盒子里，避免不同字重/字号基线跳位。 */
    private float baselineInBox(float top, float height) {
        Paint.FontMetrics fm = paint.getFontMetrics();
        return top + height / 2f - (fm.ascent + fm.descent) / 2f;
    }

    private void textInBox(Canvas c, String value, float left, float top, float height,
            float size, int color, boolean bold) {
        if (value == null || value.isEmpty()) return;
        styleText(size, color, Paint.Align.LEFT, bold);
        c.drawText(value, left, baselineInBox(top, height), paint);
    }

    private void textRightInBox(Canvas c, String value, float right, float top, float height,
            float size, int color, boolean bold) {
        if (value == null || value.isEmpty()) return;
        styleText(size, color, Paint.Align.RIGHT, bold);
        c.drawText(value, right, baselineInBox(top, height), paint);
    }

    private void textCenterInBox(Canvas c, String value, float centerX, float top, float height,
            float size, int color, boolean bold) {
        if (value == null || value.isEmpty()) return;
        styleText(size, color, Paint.Align.CENTER, bold);
        c.drawText(value, centerX, baselineInBox(top, height), paint);
    }
}
