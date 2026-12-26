package tv.wanban.core.settings;

import tv.wanban.arcade.BuildConfig;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.hall.DetailPage;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.service.apps.AppLibrary;
import tv.wanban.service.market.MarketSources;
import tv.wanban.service.plugin.PluginCenter;
import tv.wanban.service.plugin.PluginIndex;
import tv.wanban.service.update.ReleaseInfo;
import tv.wanban.service.update.UpdateCenter;
import tv.wanban.service.update.UpdateChannel;
import tv.wanban.service.update.UpdateInstaller;
import tv.wanban.service.update.UpdatePhase;
import tv.wanban.service.update.UpdateState;

/**
 * v2 设置页绘制与交互（规范 §14.10 / §14.11 / DS-03）。
 *
 * <p>结构：
 * <ul>
 *   <li>{@link #SCREEN_HOME}：全屏无顶部 Tab、无副标题；左栏 4 张分类卡（通用与操作 / 市场源管理 / 版本与更新 / 扩展与插件），
 *       右栏对应 5 / (1+源数) / 3 / 3 行；行数 &gt;4 用 96 高档、间距 10，否则 112 高档、间距 16。</li>
 *   <li>{@link #SCREEN_UPDATE}：版本更新详情全宽单栏页（1664 宽三卡：当前版本 / 结果或新版本 / 更新通道），
 *       支持查看当前版本或新版本的完整更新说明弹窗（FR-63）。</li>
 *   <li>弹窗（55% 遮罩）：完整更新说明（1100×752 滚动）、应用详情入口三选一（960×596）、插件详情（1000×580）。</li>
 * </ul>
 * 所有尺寸按 1920×1080 画板 px 书写，乘 {@link UiTokens#BOARD_TO_DESIGN} 落到 1280×720 画布。
 */
public final class SettingsScreen implements UpdateCenter.Listener, PluginCenter.Listener {
    /* 字号基线常量（画板 px；供排版断言与盒内文字共用）。 */
    private static final float TEXT_H1 = 48f;
    private static final float TEXT_H2 = 32f;
    private static final float TEXT_ITEM = 28f;
    private static final float TEXT_BODY = 24f;
    private static final float TEXT_CAPTION = 24f;

    /* 首页几何（画板 px，§14.10 / DS-03 §2.3） */
    private static final float HOME_X = 128f;
    private static final float HOME_TITLE_TOP = 112f;
    private static final float HOME_LINE_Y = 196f;
    private static final float NAV_X = 128f;
    private static final float NAV_Y = 232f;
    private static final float NAV_W = 420f;
    private static final float NAV_ITEM_H = 112f;
    private static final float NAV_ITEM_GAP = 16f;
    private static final float ROW_X = 596f;
    private static final float ROW_W = 1196f;
    private static final float ROW_Y = 324f;
    private static final float ROW_HEAD_TITLE_TOP = 224f;
    private static final float ROW_HEAD_DESC_TOP = 268f;
    private static final float SRC_SUMMARY_TOP = 324f;
    private static final float SRC_SUMMARY_H = 112f;
    private static final float SRC_LIST_TOP = 460f;
    private static final float SRC_NOTE_TOP = 876f;
    private static final float SRC_ROW_H = 96f;
    private static final float SRC_ROW_GAP = 16f;

    /* 版本更新详情（全宽，§14.11） */
    private static final float UPD_X = 128f;
    private static final float UPD_W = 1664f;
    private static final float CARD1_Y = 252f, CARD1_H = 180f;
    private static final float CARD2_Y = 452f, CARD2_H_NOTES = 304f, CARD2_H_NEW = 312f, CARD2_H_COMPACT = 224f;
    private static final float CHANNEL_H = 176f;
    private static final float CARD_GAP = 20f;
    private static final float CHECK_X = 1432f, CHECK_W = 320f, CHECK_H = 72f;
    private static final float BTN_H = 72f;

    private final ArcadeView view;
    private final Context context;
    private final UpdateCenter center;
    private final PluginCenter plugins;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int screen = SettingsPage.SCREEN_HOME;
    private int focus = SettingsPage.CATEGORY_GENERAL;
    private int category = SettingsPage.CATEGORY_GENERAL;
    private int updateFocus = SettingsPage.DETAIL_FOCUS_CHECK;

    /* 弹窗状态 */
    private boolean appEntryPopupOpen;
    private int appEntryPopupFocus;
    private boolean notesPopupOpen;
    private boolean notesIsNewVersion;
    private int notesReturnFocus = SettingsPage.DETAIL_FOCUS_NOTES;
    private float notesScrollPx;
    private float maxNotesScrollPx;
    private int pluginPopupRow = -1;
    private int pluginPopupFocus;

    /* 插件异步结果提示去重 */
    private String seenPluginResult = "", seenPluginError = "";
    private String seenLayoutResult = "", seenLayoutError = "";

    private List<MarketSources.Source> cachedSources = new ArrayList<MarketSources.Source>();

    public SettingsScreen(ArcadeView view, Context context) {
        this.view = view;
        this.context = context;
        this.center = UpdateCenter.get(context);
        center.addListener(this);
        this.plugins = PluginCenter.get();
        if (plugins != null) plugins.addListener(this);
        refreshSourceList();
    }

    /* ---------------- 状态与页面切换 ---------------- */

    int screen() { return screen; }

    boolean onUpdateScreen() { return screen == SettingsPage.SCREEN_UPDATE; }

    boolean updateBusy() {
        return center.state() != null && center.state().phase == UpdatePhase.DOWNLOADING;
    }

    public void enterHome() {
        screen = SettingsPage.SCREEN_HOME;
        category = SettingsPage.CATEGORY_GENERAL;
        focus = SettingsPage.CATEGORY_GENERAL;
        closeAllPopups();
        view.invalidate();
    }

    void enterUpdate() {
        screen = SettingsPage.SCREEN_UPDATE;
        category = SettingsPage.CATEGORY_UPDATE;
        updateFocus = SettingsPage.DETAIL_FOCUS_CHECK;
        notesPopupOpen = false;
        center.syncReadyFromDisk();
        view.invalidate();
    }

    private void closeAllPopups() {
        appEntryPopupOpen = false;
        notesPopupOpen = false;
        pluginPopupRow = -1;
    }

    private boolean anyPopupOpen() {
        return appEntryPopupOpen || notesPopupOpen || pluginPopupRow >= 0;
    }

    /** 返回键：先收弹窗 → 详情页回设置主页 → 主页交回大厅。 */
    public boolean handleBack() {
        if (notesPopupOpen) {
            notesPopupOpen = false;
            updateFocus = notesReturnFocus;
            view.invalidate();
            return true;
        }
        if (appEntryPopupOpen) {
            appEntryPopupOpen = false;
            view.invalidate();
            return true;
        }
        if (pluginPopupRow >= 0) {
            pluginPopupRow = -1;
            view.invalidate();
            return true;
        }
        if (screen == SettingsPage.SCREEN_UPDATE) {
            screen = SettingsPage.SCREEN_HOME;
            category = SettingsPage.CATEGORY_UPDATE;
            focus = SettingsPage.focusOfRow(SettingsPage.UPDATE_ROW_VERSION);
            view.invalidate();
            return true;
        }
        return false;
    }

    /* ---------------- FocusModel 桥接（弹窗打开时映射到弹窗项） ---------------- */

    public int itemCount() {
        if (appEntryPopupOpen) return DetailPage.ENTRY_COUNT;
        if (notesPopupOpen) return 1;
        if (pluginPopupRow >= 0) return pluginPopupRow == SettingsPage.PLUGIN_ROW_CORE ? 1 : 2;
        if (screen == SettingsPage.SCREEN_UPDATE) return SettingsPage.DETAIL_FOCUS_CHANNEL + 1;
        return SettingsPage.CATEGORY_COUNT + rowCount();
    }

    public int itemFocus() {
        if (appEntryPopupOpen) return appEntryPopupFocus;
        if (notesPopupOpen) return 0;
        if (pluginPopupRow >= 0) return pluginPopupFocus;
        return screen == SettingsPage.SCREEN_HOME ? focus : updateFocus;
    }

    public boolean focusItem(int index) {
        if (appEntryPopupOpen) {
            if (index < 0 || index >= DetailPage.ENTRY_COUNT || appEntryPopupFocus == index) return false;
            appEntryPopupFocus = index;
            view.invalidate();
            return true;
        }
        if (notesPopupOpen) return false;
        if (pluginPopupRow >= 0) {
            int max = pluginPopupRow == SettingsPage.PLUGIN_ROW_CORE ? 1 : 2;
            if (index < 0 || index >= max || pluginPopupFocus == index) return false;
            pluginPopupFocus = index;
            view.invalidate();
            return true;
        }
        if (screen == SettingsPage.SCREEN_UPDATE) {
            if (!SettingsPage.focusable(index, center.state(), hasCurrentNotes())) return false;
            if (updateFocus == index) return false;
            updateFocus = index;
            view.invalidate();
            return true;
        }
        if (index < 0 || index >= itemCount()) return false;
        if (!SettingsPage.isCategoryFocus(index) && SettingsPage.rowOfFocus(index) >= rowCount()) return false;
        if (focus == index) return false;
        focus = index;
        if (SettingsPage.isCategoryFocus(focus)) category = focus;
        view.invalidate();
        return true;
    }

    public boolean moveItem(int dx, int dy) {
        if (appEntryPopupOpen) {
            if (dy == 0) return true;
            int next = SettingsPage.movedRow(appEntryPopupFocus, dy, DetailPage.ENTRY_COUNT);
            return focusItem(next);
        }
        if (notesPopupOpen) {
            if (dy == 0) return false;
            float next = Math.max(0f, Math.min(maxNotesScrollPx, notesScrollPx + dy * px(60f)));
            if (next != notesScrollPx) {
                notesScrollPx = next;
                view.invalidate();
            }
            return true;
        }
        if (pluginPopupRow >= 0) {
            if (dx == 0 && dy == 0) return true;
            int step = dx != 0 ? dx : dy;
            return focusItem(pluginPopupFocus + step);
        }
        if (screen == SettingsPage.SCREEN_UPDATE) {
            UpdateState state = center.state();
            if (dx != 0) {
                /* 0.5.2.8 反馈 6：「查看完整说明」在「下载更新 / 安装更新」左侧，按左/按右直接横向切换。 */
                if (dx < 0 && updateFocus == SettingsPage.DETAIL_FOCUS_ACTION
                        && SettingsPage.focusable(SettingsPage.DETAIL_FOCUS_NOTES, state, hasCurrentNotes())) {
                    return focusItem(SettingsPage.DETAIL_FOCUS_NOTES);
                }
                if (dx > 0 && updateFocus == SettingsPage.DETAIL_FOCUS_NOTES
                        && SettingsPage.focusable(SettingsPage.DETAIL_FOCUS_ACTION, state, hasCurrentNotes())) {
                    return focusItem(SettingsPage.DETAIL_FOCUS_ACTION);
                }
                if (updateFocus == SettingsPage.DETAIL_FOCUS_CHANNEL) {
                    switchChannel(dx < 0 ? UpdateChannel.STABLE : UpdateChannel.BETA);
                }
                return true;
            }
            if (dy == 0) return true;
            int next = SettingsPage.nextDetailFocus(updateFocus, dy, state, hasCurrentNotes());
            return focusItem(next);
        }
        return moveHome(dy, dx);
    }

    public boolean activateItem(int index) {
        if (appEntryPopupOpen) {
            if (index >= 0 && index < DetailPage.ENTRY_COUNT) appEntryPopupFocus = index;
            commitAppEntry();
            return true;
        }
        if (notesPopupOpen) {
            notesPopupOpen = false;
            updateFocus = notesReturnFocus;
            view.invalidate();
            return true;
        }
        if (pluginPopupRow >= 0) {
            if (index >= 0) pluginPopupFocus = index;
            activatePluginPopup();
            return true;
        }
        if (itemFocus() != index && !focusItem(index)) return false;
        activate();
        view.invalidate();
        return true;
    }

    public int hitItem(float x, float y) {
        if (appEntryPopupOpen) {
            for (int i = 0; i < DetailPage.ENTRY_COUNT; i++) {
                if (inBox(x, y, px(528f), px(400f + i * 124f), px(864f), px(112f))) return i;
            }
            return -1;
        }
        if (notesPopupOpen) {
            return inBox(x, y, px(1302f), px(826f), px(160f), px(56f)) ? 0 : -1;
        }
        if (pluginPopupRow >= 0) {
            if (inBox(x, y, px(540f), px(692f), px(420f), px(80f))) return 0;
            if (pluginPopupRow != SettingsPage.PLUGIN_ROW_CORE
                    && inBox(x, y, px(980f), px(692f), px(420f), px(80f))) return 1;
            return -1;
        }
        if (screen == SettingsPage.SCREEN_UPDATE) return hitUpdateDetail(x, y);
        for (int i = 0; i < SettingsPage.CATEGORY_COUNT; i++) {
            if (inBox(x, y, px(NAV_X), px(navItemTop(i)), px(NAV_W), px(NAV_ITEM_H))) return i;
        }
        for (int row = 0; row < rowCount(); row++) {
            float top = px(rowTop(row));
            float h = px(currentRowHeight());
            if (x >= px(ROW_X) && x <= px(ROW_X + ROW_W) && y >= top && y <= top + h) {
                return SettingsPage.focusOfRow(row);
            }
        }
        return -1;
    }

    private static boolean inBox(float x, float y, float l, float t, float w, float h) {
        return x >= l && x <= l + w && y >= t && y <= t + h;
    }

    /* ---------------- 回调 ---------------- */

    @Override public void onUpdateState(UpdateState state) {
        view.invalidate();
    }

    @Override public void onPluginState() {
        maybePluginToast();
        view.invalidate();
    }

    private void maybePluginToast() {
        if (plugins == null || plugins.isBusy()) return;
        String result = plugins.lastResult();
        if (result != null && !result.isEmpty() && !result.equals(seenPluginResult)) {
            seenPluginResult = result;
            if ("updated".equals(result)) toast("手柄页已更新到 v" + plugins.currentVersion());
            else if ("latest".equals(result)) toast("手柄页已是最新");
        }
        String error = plugins.lastError();
        if (error != null && !error.isEmpty() && !error.equals(seenPluginError)) {
            seenPluginError = error;
            toast("手柄页更新失败：" + error);
        }
        String layoutResult = plugins.layoutResult();
        if (layoutResult != null && !layoutResult.isEmpty() && !layoutResult.equals(seenLayoutResult)) {
            seenLayoutResult = layoutResult;
            if ("updated".equals(layoutResult)) toast("布局包已更新到 v" + plugins.layoutVersion());
            else if ("latest".equals(layoutResult)) toast("布局包已是最新");
        }
        String layoutError = plugins.layoutError();
        if (layoutError != null && !layoutError.isEmpty() && !layoutError.equals(seenLayoutError)) {
            seenLayoutError = layoutError;
            toast("布局包更新失败：" + layoutError);
        }
    }

    /** 0.5.2.7：统一走宿主左下角全局弱提示，不再画会被手机画布裁掉的底部横条。 */
    private void toast(String text) {
        view.showToast(text);
    }

    /* ---------------- 按键分发 ---------------- */

    public boolean dispatchKey(int action) {
        switch (action) {
            case KeyEvent.KEYCODE_DPAD_UP: return moveItem(0, -1);
            case KeyEvent.KEYCODE_DPAD_DOWN: return moveItem(0, 1);
            case KeyEvent.KEYCODE_DPAD_LEFT: return moveItem(-1, 0);
            case KeyEvent.KEYCODE_DPAD_RIGHT: return moveItem(1, 0);
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                activate();
                return true;
            case KeyEvent.KEYCODE_BACK:
                return handleBack();
            default:
                return false;
        }
    }

    /* ---------------- 首页移动与激活 ---------------- */

    private void refreshSourceList() {
        cachedSources = new ArrayList<MarketSources.Source>();
        MarketSources registry = view.marketSourcesRegistry();
        if (registry != null) {
            for (MarketSources.Source s : registry.all()) {
                if (s.enabled && !s.devOnly) cachedSources.add(s);
            }
        }
    }

    private int sourceCount() { return cachedSources.size(); }

    private int rowCount() { return SettingsPage.homeRowCount(category, sourceCount()); }

    private float currentRowHeight() {
        if (category == SettingsPage.CATEGORY_SOURCES) return SRC_ROW_H;
        return SettingsPage.rowHeight(rowCount());
    }

    private float currentRowGap() {
        if (category == SettingsPage.CATEGORY_SOURCES) return SRC_ROW_GAP;
        return SettingsPage.rowGap(rowCount());
    }

    private float rowBaseY() {
        return category == SettingsPage.CATEGORY_SOURCES ? SRC_LIST_TOP : ROW_Y;
    }

    private float rowTop(int row) {
        return rowBaseY() + row * (currentRowHeight() + currentRowGap());
    }

    private float navItemTop(int index) {
        return NAV_Y + index * (NAV_ITEM_H + NAV_ITEM_GAP);
    }

    private boolean moveHome(int dy, int dx) {
        if (SettingsPage.isCategoryFocus(focus)) {
            /* 左栏按右键直接进入右侧第一行（修复 dy == 0 提前返回挡住右键的问题）。 */
            if (dx > 0) {
                category = focus;
                focus = SettingsPage.focusOfRow(0);
                view.invalidate();
                return true;
            }
            if (dx < 0 || dy == 0) return true;
            int next = SettingsPage.movedCategory(category, dy);
            if (next != category) {
                category = next;
                focus = next;
                view.invalidate();
            }
            return true;
        }
        /* 右栏：按左回左栏当前分类；上下走 movedRow 边界停住。 */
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

    private void activate() {
        if (appEntryPopupOpen) {
            commitAppEntry();
            return;
        }
        if (notesPopupOpen) {
            notesPopupOpen = false;
            updateFocus = notesReturnFocus;
            view.invalidate();
            return;
        }
        if (pluginPopupRow >= 0) {
            activatePluginPopup();
            return;
        }
        if (screen == SettingsPage.SCREEN_HOME) activateHome();
        else activateUpdate();
    }

    private void activateHome() {
        if (SettingsPage.isCategoryFocus(focus)) {
            category = focus;
            focus = SettingsPage.focusOfRow(0);
            view.invalidate();
            return;
        }
        int row = SettingsPage.rowOfFocus(focus);
        if (category == SettingsPage.CATEGORY_PLUGINS) {
            pluginPopupRow = row;
            pluginPopupFocus = 0;
            view.invalidate();
            return;
        }
        if (category == SettingsPage.CATEGORY_SOURCES) {
            if (row == 0) {
                checkMiniUpdate();
                return;
            }
            MarketSources.Source source = row - 1 < cachedSources.size() ? cachedSources.get(row - 1) : null;
            if (source == null) return;
            if (source.isAppSource()) checkMiniUpdate();
            else view.settingsOpenMarketSource(source.id);
            return;
        }
        if (category == SettingsPage.CATEGORY_UPDATE) {
            switch (row) {
                case SettingsPage.UPDATE_ROW_VERSION:
                    enterUpdate();
                    break;
                case SettingsPage.UPDATE_ROW_AUTO:
                    center.setAutoCheck(!center.autoCheck());
                    view.invalidate();
                    break;
                case SettingsPage.UPDATE_ROW_PROXY:
                    view.settingsToggleAccelerator();
                    toast("下载代理：" + view.settingsAcceleratorOptionText());
                    break;
                default:
                    break;
            }
            return;
        }
        switch (row) {
            case SettingsPage.HOME_ROW_SOUND:
                view.settingsToggleSound();
                break;
            case SettingsPage.HOME_ROW_KEY_DEBUG:
                view.settingsToggleKeyDebug();
                break;
            case SettingsPage.HOME_ROW_APP_ENTRY:
                appEntryPopupOpen = true;
                appEntryPopupFocus = DetailPage.clampEntryMode(view.settingsAppEntryMode());
                view.invalidate();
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

    private void commitAppEntry() {
        view.settingsSetAppEntryMode(appEntryPopupFocus);
        appEntryPopupOpen = false;
        toast("已切换为「" + DetailPage.entryLabel(appEntryPopupFocus) + "」");
        view.invalidate();
    }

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

    private void activatePluginPopup() {
        int row = pluginPopupRow;
        if (row < 0) return;
        if (row == SettingsPage.PLUGIN_ROW_CORE) {
            pluginPopupRow = -1;
            view.invalidate();
            return;
        }
        if (plugins == null) {
            toast("插件中心不可用");
            return;
        }
        boolean layout = row == SettingsPage.PLUGIN_ROW_LAYOUT;
        if (pluginPopupFocus == 0) {
            if (plugins.isBusy()) {
                toast("正在处理插件更新，请稍候");
                return;
            }
            seenPluginResult = seenPluginError = "";
            seenLayoutResult = seenLayoutError = "";
            boolean started = layout ? plugins.checkAndInstallLayout() : plugins.checkAndInstall();
            toast(started ? (layout ? "正在检查布局包更新…" : "正在检查手柄页更新…") : "上一次任务还没结束");
        } else {
            if (plugins.isBusy()) {
                toast("正在处理插件，请稍候");
                return;
            }
            if (!layout) {
                if (!plugins.hasPlugin()) toast("当前已是内置手柄页");
                else if (plugins.restoreBuiltin()) toast("已恢复内置手柄页");
            } else {
                if (!plugins.hasLayout()) toast("当前已是内置布局");
                else if (plugins.restoreBuiltinLayout()) toast("已恢复内置布局");
            }
        }
        view.invalidate();
    }

    /* ---------------- 版本更新详情 ---------------- */

    private boolean hasCurrentNotes() {
        return center.hasCurrentVersionNotes();
    }

    private boolean releaseHasNotes(UpdateState state) {
        return state != null && state.release != null && state.release.noteItemCount() > 0;
    }

    private int hitUpdateDetail(float x, float y) {
        UpdateState state = center.state();
        if (inBox(x, y, px(CHECK_X), px(CARD1_Y + 54f), px(CHECK_W), px(CHECK_H))) {
            return SettingsPage.DETAIL_FOCUS_CHECK;
        }
        if (SettingsPage.showsRelease(state)) {
            if (SettingsPage.hasDetailNotesButton(state, hasCurrentNotes())
                    && inBox(x, y, px(1212f), px(CARD2_Y + 28f), px(260f), px(BTN_H))) {
                return SettingsPage.DETAIL_FOCUS_NOTES;
            }
            if (inBox(x, y, px(1492f), px(CARD2_Y + 28f), px(260f), px(BTN_H))) {
                return SettingsPage.DETAIL_FOCUS_ACTION;
            }
        } else if (SettingsPage.hasDetailNotesButton(state, hasCurrentNotes())
                && inBox(x, y, px(1472f), px(CARD2_Y + 28f), px(280f), px(BTN_H))) {
            return SettingsPage.DETAIL_FOCUS_NOTES;
        }
        float chTop = cardChannelTop(state);
        if (inBox(x, y, px(1272f), px(chTop + 58f), px(480f), px(60f))) {
            return SettingsPage.DETAIL_FOCUS_CHANNEL;
        }
        return -1;
    }

    private float card2Height(UpdateState state) {
        if (!SettingsPage.showsRelease(state)) return hasCurrentNotes() ? CARD2_H_NOTES : CARD2_H_COMPACT;
        return releaseHasNotes(state) ? CARD2_H_NEW : CARD2_H_COMPACT;
    }

    private float cardChannelTop(UpdateState state) {
        return CARD2_Y + card2Height(state) + CARD_GAP;
    }

    private void activateUpdate() {
        UpdateState state = center.state();
        switch (updateFocus) {
            case SettingsPage.DETAIL_FOCUS_CHECK:
                if (state.phase == UpdatePhase.CHECKING) toast("正在检查更新…");
                else if (!center.checkNow()) toast("上一次检查还没结束");
                break;
            case SettingsPage.DETAIL_FOCUS_ACTION:
                activateAction(state);
                break;
            case SettingsPage.DETAIL_FOCUS_NOTES:
                openNotesPopup(state);
                break;
            case SettingsPage.DETAIL_FOCUS_CHANNEL:
                switchChannel(center.channel().toggle());
                break;
            default:
                break;
        }
        view.invalidate();
    }

    private void switchChannel(UpdateChannel next) {
        if (next == null) return;
        if (!center.setChannel(next)) toast(SettingsPage.TEXT_BETA_LOCKED);
        view.invalidate();
    }

    /** 0.5.2.8 反馈 6：手机触摸滑动走 SCROLL 动词，直接滚「查看完整更新说明」弹窗内容。 */
    public boolean scrollNotes(float dy) {
        if (!notesPopupOpen) return false;
        float next = Math.max(0f, Math.min(maxNotesScrollPx, notesScrollPx + dy));
        if (next == notesScrollPx) return false;
        notesScrollPx = next;
        view.invalidate();
        return true;
    }

    private void openNotesPopup(UpdateState state) {
        notesIsNewVersion = SettingsPage.showsRelease(state);
        if (notesIsNewVersion) {
            if (!releaseHasNotes(state)) return;
        } else if (!center.hasCurrentVersionNotes()) {
            return;
        }
        notesReturnFocus = updateFocus;
        notesScrollPx = 0f;
        maxNotesScrollPx = 0f;
        notesRowsDirty = true;
        notesPopupOpen = true;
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
                center.cancelDownload();
                toast("已取消下载");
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
        c.drawColor(UiTokens.Colors.BG_BASE);
        refreshSourceList();
        if (screen == SettingsPage.SCREEN_HOME) drawHome(c);
        else drawUpdateDetail(c);
        /* 0.5.2.7：提示已改由 ArcadeView 全局左下角弱提示绘制，不再画旧底部横条。 */
        if (appEntryPopupOpen) drawAppEntryPopup(c);
        if (notesPopupOpen) drawNotesPopup(c);
        if (pluginPopupRow >= 0) drawPluginPopup(c);
    }


    private void drawHome(Canvas c) {
        textTop(c, SettingsPage.PAGE_HOME_TITLE, HOME_X, HOME_TITLE_TOP, UiTokens.Type.TV_HEADLINE_L, 700);
        line(c, px(HOME_X), px(HOME_LINE_Y), px(HOME_X + UPD_W), UiTokens.Colors.BORDER_OUTLINE, px(2f));

        for (int i = 0; i < SettingsPage.CATEGORY_COUNT; i++) drawNavItem(c, i);

        textTop(c, SettingsPage.categoryTitle(category), ROW_X, ROW_HEAD_TITLE_TOP,
                UiTokens.Type.TV_TITLE_M, 700);
        textTop(c, SettingsPage.paneSub(category), ROW_X, ROW_HEAD_DESC_TOP,
                UiTokens.Type.TV_LABEL_S, 400, UiTokens.Colors.TEXT_TERTIARY);

        if (category == SettingsPage.CATEGORY_SOURCES) {
            drawSourcesSummary(c);
            for (int row = 0; row < rowCount(); row++) drawSourceRow(c, row);
            rect(c, px(ROW_X), px(SRC_NOTE_TOP), px(ROW_X + ROW_W), px(SRC_NOTE_TOP + 64f),
                    UiTokens.Colors.BG_SURFACE, UiTokens.Shape.CARD);
            strokeRect(c, px(ROW_X), px(SRC_NOTE_TOP), px(ROW_X + ROW_W), px(SRC_NOTE_TOP + 64f),
                    UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.CARD, px(1f));
            textInBox(c, "「全部」= 按应用 / 游戏分节合并展示（同节内按源优先级）",
                    px(ROW_X + 40f), px(SRC_NOTE_TOP), px(64f), px(TEXT_BODY),
                    UiTokens.Colors.TEXT_SECONDARY, false);
            return;
        }

        for (int row = 0; row < rowCount(); row++) drawSettingRow(c, row);
    }

    private void drawNavItem(Canvas c, int index) {
        boolean focused = focus == index && screen == SettingsPage.SCREEN_HOME && !anyPopupOpen();
        boolean current = category == index;
        float top = navItemTop(index);
        rect(c, px(NAV_X), px(top), px(NAV_X + NAV_W), px(top + NAV_ITEM_H),
                current ? UiTokens.Colors.BG_ELEVATED : UiTokens.Colors.BG_SURFACE,
                UiTokens.Shape.SHEET);
        if (current) {
            strokeRect(c, px(NAV_X), px(top), px(NAV_X + NAV_W), px(top + NAV_ITEM_H),
                    UiTokens.Colors.BRAND_PRIMARY, UiTokens.Shape.SHEET, px(2f));
        } else {
            strokeRect(c, px(NAV_X), px(top), px(NAV_X + NAV_W), px(top + NAV_ITEM_H),
                    UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.SHEET, px(1f));
        }
        if (focused) {
            ring(c, px(NAV_X), px(top), px(NAV_X + NAV_W), px(top + NAV_ITEM_H), UiTokens.Shape.SHEET);
        }
        textInBox(c, SettingsPage.categoryTitle(index), px(NAV_X + 32f), px(top + 16f), px(40f),
                px(TEXT_ITEM), UiTokens.Colors.TEXT_PRIMARY, true);
        textInBox(c, SettingsPage.categoryDesc(index), px(NAV_X + 32f), px(top + 62f), px(32f),
                px(TEXT_BODY), UiTokens.Colors.TEXT_SECONDARY, false);
    }

    private void drawSourcesSummary(Canvas c) {
        float top = SRC_SUMMARY_TOP;
        rect(c, px(ROW_X), px(top), px(ROW_X + ROW_W), px(top + SRC_SUMMARY_H),
                UiTokens.Colors.BG_SURFACE, UiTokens.Shape.CARD);
        strokeRect(c, px(ROW_X), px(top), px(ROW_X + ROW_W), px(top + SRC_SUMMARY_H),
                UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.CARD, px(1f));
        int enabledCount = sourceCount();
        textInBox(c, "已安装源", px(ROW_X + 40f), px(top + 14f), px(40f),
                px(TEXT_ITEM), UiTokens.Colors.TEXT_PRIMARY, true);
        String summary = enabledCount + " 个源 · " + enabledCount + " 个启用";
        textRightInBox(c, summary, px(ROW_X + ROW_W - 40f), px(top + 14f), px(40f),
                px(TEXT_BODY), UiTokens.Colors.TEXT_SECONDARY, true);
        AppLibrary app = AppLibrary.get();
        boolean checking = app != null && app.checking();
        long lastAt = app == null ? 0L : app.lastCheckAt();
        int updates = app == null ? 0 : app.updateCount();
        textInBox(c, SettingsPage.refreshResultLine(checking, lastAt, System.currentTimeMillis(), updates),
                px(ROW_X + 40f), px(top + 60f), px(36f), px(TEXT_BODY),
                checking ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.STATUS_SUCCESS, false);
    }

    private void drawSourceRow(Canvas c, int row) {
        float top = rowTop(row), h = currentRowHeight();
        boolean focused = focus == SettingsPage.focusOfRow(row) && screen == SettingsPage.SCREEN_HOME && !anyPopupOpen();
        drawRowFrame(c, top, h, focused);
        String title, desc, value;
        int valueColor = focused ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.TEXT_SECONDARY;
        if (row == 0) {
            title = "刷新全部";
            desc = "一键检查全部小应用源的新版本（小应用更新只在本页刷新）";
            AppLibrary app = AppLibrary.get();
            value = app != null && app.checking() ? SettingsPage.UPDATE_MINI_CHECKING : "刷新";
            if (app != null && app.checking()) valueColor = UiTokens.Colors.BRAND_PRIMARY;
        } else {
            MarketSources.Source source = row - 1 < cachedSources.size() ? cachedSources.get(row - 1) : null;
            title = source == null ? "市场源" : source.name;
            desc = source == null ? "" : (source.isAppSource() ? "小应用源 · " + source.schema : "FC 经典源 · " + source.schema);
            if (source != null && source.isAppSource()) {
                AppLibrary app = AppLibrary.get();
                value = app == null ? SettingsPage.UPDATE_MINI_UNCHECKED
                        : SettingsPage.miniUpdateValue(app.checking(), app.lastCheckAt() > 0L,
                        !app.lastCheckError().isEmpty(), app.updateCount());
                if (value.startsWith("可更新")) valueColor = UiTokens.Colors.BRAND_ACCENT;
            } else {
                value = "查看";
            }
        }
        textInBox(c, title, px(ROW_X + 40f), px(top + 14f), px(36f), px(TEXT_BODY + 2f),
                UiTokens.Colors.TEXT_PRIMARY, true);
        textInBox(c, desc, px(ROW_X + 40f), px(top + 50f), px(32f), px(TEXT_BODY),
                UiTokens.Colors.TEXT_SECONDARY, false);
        textRightInBox(c, value, px(ROW_X + 1080f), px(top + 32f), px(32f), px(TEXT_BODY),
                valueColor, true);
        textCenterInBox(c, "›", px(ROW_X + 1136f), px(top + 32f), px(32f),
                px(TEXT_H2), UiTokens.Colors.TEXT_MUTED, false);
    }

    private void drawRowFrame(Canvas c, float top, float h, boolean focused) {
        rect(c, px(ROW_X), px(top), px(ROW_X + ROW_W), px(top + h),
                focused ? UiTokens.Colors.BG_ELEVATED : UiTokens.Colors.BG_SURFACE, UiTokens.Shape.CARD);
        if (focused) {
            strokeRect(c, px(ROW_X), px(top), px(ROW_X + ROW_W), px(top + h),
                    UiTokens.Colors.BRAND_PRIMARY, UiTokens.Shape.CARD, px(2f));
            ring(c, px(ROW_X), px(top), px(ROW_X + ROW_W), px(top + h), UiTokens.Shape.CARD);
        } else {
            strokeRect(c, px(ROW_X), px(top), px(ROW_X + ROW_W), px(top + h),
                    UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.CARD, px(1f));
        }
    }

    private void drawSettingRow(Canvas c, int row) {
        boolean focused = focus == SettingsPage.focusOfRow(row) && screen == SettingsPage.SCREEN_HOME && !anyPopupOpen();
        float top = rowTop(row), h = currentRowHeight();
        drawRowFrame(c, top, h, focused);

        int count = rowCount();
        float titleOffset = count > 4 ? 14f : 22f;
        float descOffset = count > 4 ? 50f : 60f;
        float valueOffset = count > 4 ? 32f : 40f;

        String title, desc, value;
        int valueColor = UiTokens.Colors.TEXT_SECONDARY;

        if (category == SettingsPage.CATEGORY_PLUGINS) {
            title = SettingsPage.pluginRowTitle(row);
            desc = SettingsPage.pluginRowDesc(row);
            PluginCenter pc = plugins;
            if (row == SettingsPage.PLUGIN_ROW_PAD) {
                String v = pc == null ? SettingsPage.PLUGIN_PAD_BUILTIN : SettingsPage.pluginPadValue(
                        pc.isChecking(), pc.isDownloading(), pc.percent(), pc.currentVersion(),
                        pc.latestVersion(), pc.lastError());
                value = v.startsWith("插件 ") ? "手柄页 " + v.substring(3) : v;
            } else if (row == SettingsPage.PLUGIN_ROW_LAYOUT) {
                String v = pc == null ? SettingsPage.PLUGIN_PAD_BUILTIN : SettingsPage.pluginLayoutValue(
                        pc.layoutIsChecking(), pc.layoutIsDownloading(), pc.layoutPercent(),
                        pc.layoutVersion(), pc.layoutLatestVersion(), pc.layoutError());
                value = v.startsWith("插件 ") ? "布局包 " + v.substring(3) : v;
            } else {
                value = SettingsPage.PLUGIN_SOON;
                valueColor = UiTokens.Colors.TEXT_MUTED;
            }
        } else if (category == SettingsPage.CATEGORY_UPDATE) {
            if (row == SettingsPage.UPDATE_ROW_VERSION) {
                title = "版本更新";
                desc = "当前版本 · 检测结果 · 更新通道";
                value = BuildConfig.VERSION_NAME;
            } else if (row == SettingsPage.UPDATE_ROW_AUTO) {
                title = SettingsPage.TEXT_AUTO_TITLE;
                desc = SettingsPage.TEXT_AUTO_HINT;
                boolean on = center.autoCheck();
                value = on ? "开启" : "关闭";
                valueColor = on ? UiTokens.Colors.STATUS_SUCCESS : UiTokens.Colors.TEXT_SECONDARY;
            } else {
                title = SettingsPage.TEXT_PROXY_TITLE;
                desc = SettingsPage.TEXT_PROXY_HINT;
                value = view.settingsAcceleratorOptionText();
            }
        } else {
            title = SettingsPage.title(row);
            desc = SettingsPage.desc(row);
            value = SettingsPage.homeValue(row, view.settingsSoundOn(), view.settingsKeyDebugOn(),
                    view.settingsPadStick(), view.settingsPhonePadOn(), view.settingsPhonePadStatus(),
                    view.settingsAppEntryMode());
            if ((row == SettingsPage.HOME_ROW_SOUND && view.settingsSoundOn())
                    || (row == SettingsPage.HOME_ROW_KEY_DEBUG && view.settingsKeyDebugOn())) {
                valueColor = UiTokens.Colors.STATUS_SUCCESS;
            }
        }

        textInBox(c, title, px(ROW_X + 40f), px(top + titleOffset), px(36f),
                px(TEXT_ITEM - 2f), UiTokens.Colors.TEXT_PRIMARY, true);
        textInBox(c, desc, px(ROW_X + 40f), px(top + descOffset), px(32f), px(TEXT_BODY),
                UiTokens.Colors.TEXT_SECONDARY, false);
        textRightInBox(c, value, px(ROW_X + 1080f), px(top + valueOffset), px(32f), px(TEXT_BODY),
                focused ? UiTokens.Colors.BRAND_PRIMARY : valueColor, true);
        textCenterInBox(c, "›", px(ROW_X + 1136f), px(top + valueOffset), px(32f),
                px(TEXT_H2), UiTokens.Colors.TEXT_MUTED, false);
    }

    /* ---------------- 版本更新详情（全宽）绘制 ---------------- */

    private void drawUpdateDetail(Canvas c) {
        textTop(c, SettingsPage.PAGE_UPDATE_TITLE, UPD_X, 112f, UiTokens.Type.TV_HEADLINE_L, 700);
        textTop(c, SettingsPage.PAGE_UPDATE_DESC, UPD_X, 180f, UiTokens.Type.TV_BODY_S,
                400, UiTokens.Colors.TEXT_TERTIARY);
        textRightInBox(c, SettingsPage.PAGE_UPDATE_BACK_HINT, px(1792f), px(124f), px(32f),
                px(TEXT_BODY), UiTokens.Colors.TEXT_MUTED, false);
        line(c, px(UPD_X), px(224f), px(UPD_X + UPD_W), UiTokens.Colors.BORDER_OUTLINE, px(1f));

        UpdateState state = center.state();
        boolean hasNotes = SettingsPage.hasDetailNotesButton(state, hasCurrentNotes());
        if (!SettingsPage.focusable(updateFocus, state, hasCurrentNotes())) updateFocus = SettingsPage.DETAIL_FOCUS_CHECK;

        drawCurrentVersionCard(c, state);

        if (SettingsPage.showsRelease(state)) drawNewVersionCard(c, state);
        else drawLatestResultCard(c, state);

        drawChannelCard(c, cardChannelTop(state));
    }

    private void card(Canvas c, float top, float height) {
        rect(c, px(UPD_X), px(top), px(UPD_X + UPD_W), px(top + height), UiTokens.Colors.BG_SURFACE,
                UiTokens.Shape.SHEET);
        strokeRect(c, px(UPD_X), px(top), px(UPD_X + UPD_W), px(top + height), UiTokens.Colors.BORDER_OUTLINE,
                UiTokens.Shape.SHEET, px(1f));
    }

    private void drawButton(Canvas c, String label, float boardX, float boardY, float boardW, float boardH,
            boolean primary, boolean enabled, boolean focused) {
        int fill = !enabled ? UiTokens.Colors.BG_ELEVATED
                : (primary ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.BG_ELEVATED);
        rect(c, px(boardX), px(boardY), px(boardX + boardW), px(boardY + boardH), fill, UiTokens.Shape.CARD);
        if (enabled && !primary) {
            strokeRect(c, px(boardX), px(boardY), px(boardX + boardW), px(boardY + boardH),
                    UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.CARD, px(1f));
        }
        /* 0.5.2.8 反馈 6：下载更新 / 安装更新 / 取消下载这类填充主按钮选中时加白框。 */
        if (focused) {
            if (primary) whiteRing(c, px(boardX), px(boardY), px(boardX + boardW), px(boardY + boardH),
                    UiTokens.Shape.CARD);
            else ring(c, px(boardX), px(boardY), px(boardX + boardW), px(boardY + boardH), UiTokens.Shape.CARD);
        }
        int color = !enabled ? UiTokens.Colors.TEXT_DISABLED
                : (primary ? UiTokens.Colors.BG_BASE : UiTokens.Colors.TEXT_PRIMARY);
        textCenterInBox(c, label, px(boardX + boardW / 2f), px(boardY), px(boardH),
                px(TEXT_BODY), color, true);
    }

    private void drawCurrentVersionCard(Canvas c, UpdateState state) {
        card(c, CARD1_Y, CARD1_H);
        rect(c, px(168f), px(CARD1_Y + 50f), px(248f), px(CARD1_Y + 130f),
                UiTokens.Colors.BRAND_PRIMARY, UiTokens.Shape.CARD);
        textCenterInBox(c, "V", px(208f), px(CARD1_Y + 50f), px(80f), px(36f),
                UiTokens.Colors.BG_BASE, true);
        textInBox(c, "当前版本", px(272f), px(CARD1_Y + 30f), px(32f), px(TEXT_BODY),
                UiTokens.Colors.TEXT_SECONDARY, false);
        String versionText = BuildConfig.VERSION_NAME + "  ·  Build " + BuildConfig.VERSION_CODE;
        textInBox(c, versionText, px(272f), px(CARD1_Y + 62f), px(44f), px(TEXT_H2),
                UiTokens.Colors.TEXT_PRIMARY, true);
        textInBox(c, "● " + SettingsPage.statusLine(state, center.lastCheckText()), px(272f),
                px(CARD1_Y + 118f), px(32f), px(TEXT_BODY), statusColor(state), false);

        drawButton(c, SettingsPage.checkButtonText(state), CHECK_X, CARD1_Y + 54f, CHECK_W, CHECK_H,
                false, true, updateFocus == SettingsPage.DETAIL_FOCUS_CHECK && !anyPopupOpen());
    }

    private void drawLatestResultCard(Canvas c, UpdateState state) {
        boolean hasNotes = hasCurrentNotes();
        float h = card2Height(state);
        card(c, CARD2_Y, h);
        textInBox(c, "当前已是最新版本", px(168f), px(CARD2_Y + 28f), px(38f), px(TEXT_ITEM - 2f),
                UiTokens.Colors.TEXT_PRIMARY, true);
        String meta = "检测通道：" + center.channel().label() + "  ·  检测时间 " + safeText(center.lastCheckText());
        textInBox(c, meta, px(168f), px(CARD2_Y + 70f), px(30f), px(TEXT_BODY),
                UiTokens.Colors.TEXT_TERTIARY, false);
        if (!hasNotes) {
            textInBox(c, "检测到新版本后，新版本信息与更新说明直接显示在此处，无需弹窗", px(168f),
                    px(CARD2_Y + 112f), px(34f), px(TEXT_BODY), UiTokens.Colors.TEXT_SECONDARY, false);
            return;
        }
        drawButton(c, "查看更新说明", 1472f, CARD2_Y + 28f, 280f, BTN_H, false, true,
                updateFocus == SettingsPage.DETAIL_FOCUS_NOTES && !anyPopupOpen());

        line(c, px(168f), px(CARD2_Y + 120f), px(1752f), UiTokens.Colors.BORDER_OUTLINE, px(1f));
        ReleaseInfo info = center.currentVersionRelease();
        drawNotesPreview(c, info, CARD2_Y, "当前版本 " + BuildConfig.VERSION_NAME + " 更新内容");
    }

    private void drawNewVersionCard(Canvas c, UpdateState state) {
        float h = card2Height(state);
        card(c, CARD2_Y, h);
        boolean hasNotes = releaseHasNotes(state);

        rect(c, px(168f), px(CARD2_Y + 24f), px(280f), px(CARD2_Y + 54f),
                alpha(UiTokens.Colors.BRAND_ACCENT, 0x1F), UiTokens.Shape.PILL);
        strokeRect(c, px(168f), px(CARD2_Y + 24f), px(280f), px(CARD2_Y + 54f),
                alpha(UiTokens.Colors.BRAND_ACCENT, 0x66), UiTokens.Shape.PILL, px(1f));
        textCenterInBox(c, SettingsPage.releaseLabel(state), px(224f), px(CARD2_Y + 24f), px(30f), px(TEXT_BODY),
                UiTokens.Colors.BRAND_ACCENT, true);

        String verTitle = state.release.version + "  ·  " + center.channel().label();
        textInBox(c, verTitle, px(168f), px(CARD2_Y + 62f), px(44f), px(TEXT_H1 - 16f),
                UiTokens.Colors.TEXT_PRIMARY, true);
        String meta;
        if (state.phase == UpdatePhase.DOWNLOADING) {
            meta = state.progressText() + "  ·  " + state.remainingText();
        } else {
            meta = "安装包 " + UpdateState.formatBytes(state.release.apkSize)
                    + "  ·  " + state.publishedText() + " 发布  ·  " + state.diffText(BuildConfig.VERSION_NAME);
        }
        textInBox(c, meta, px(168f), px(CARD2_Y + 108f), px(30f), px(TEXT_BODY),
                UiTokens.Colors.TEXT_TERTIARY, false);

        boolean enabled = SettingsPage.actionEnabled(state) || SettingsPage.cancelEnabled(state);
        if (hasNotes) {
            drawButton(c, "查看完整说明", 1212f, CARD2_Y + 28f, 260f, BTN_H, false, true,
                    updateFocus == SettingsPage.DETAIL_FOCUS_NOTES && !anyPopupOpen());
        }
        drawButton(c, SettingsPage.detailActionLabel(state), 1492f, CARD2_Y + 28f, 260f, BTN_H,
                true, enabled, updateFocus == SettingsPage.DETAIL_FOCUS_ACTION && !anyPopupOpen());

        if (!hasNotes) return;
        if (state.phase == UpdatePhase.DOWNLOADING) {
            float barY = CARD2_Y + 152f;
            rect(c, px(168f), px(barY), px(1120f), px(barY + 10f), UiTokens.Colors.BG_ELEVATED, 5f);
            float ratio = Math.max(0f, Math.min(1f, state.percent() / 100f));
            if (ratio > 0f) rect(c, px(168f), px(barY), px(168f + 952f * ratio), px(barY + 10f),
                    UiTokens.Colors.BRAND_PRIMARY, 5f);
        } else {
            line(c, px(168f), px(CARD2_Y + 120f), px(1752f), UiTokens.Colors.BORDER_OUTLINE, px(1f));
        }
        drawNotesPreview(c, state.release, CARD2_Y, "更新内容");
    }

    private void drawNotesPreview(Canvas c, ReleaseInfo info, float cardTop, String caption) {
        textInBox(c, caption, px(168f), px(cardTop + 136f), px(28f), px(TEXT_BODY),
                UiTokens.Colors.TEXT_TERTIARY, true);
        if (info == null) return;
        int total = info.noteItemCount();
        if (total > ReleaseInfo.MAX_NOTES) {
            textRightInBox(c, "共 " + total + " 条 · 仅展示前 3 条", px(1752f), px(cardTop + 136f), px(28f),
                    px(TEXT_BODY), UiTokens.Colors.TEXT_MUTED, false);
        }
        List<String> preview = info.previewNotes();
        for (int i = 0; i < preview.size() && i < ReleaseInfo.MAX_NOTES; i++) {
            textInBox(c, "·  " + preview.get(i), px(168f), px(cardTop + 168f + i * 38f), px(36f),
                    px(TEXT_BODY), UiTokens.Colors.TEXT_SECONDARY, false);
        }
    }

    private void drawChannelCard(Canvas c, float cardTop) {
        card(c, cardTop, CHANNEL_H);
        textInBox(c, SettingsPage.TEXT_CHANNEL_TITLE, px(168f), px(cardTop + 40f), px(40f),
                px(TEXT_ITEM - 2f), UiTokens.Colors.TEXT_PRIMARY, true);
        String note = SettingsPage.channelNote(UpdateChannel.BETA);
        textInBox(c, SettingsPage.TEXT_CHANNEL_HINT + (note.isEmpty() ? "" : " · " + note),
                px(168f), px(cardTop + 86f), px(32f), px(TEXT_BODY), UiTokens.Colors.TEXT_SECONDARY, false);

        float segX = 1272f, segY = cardTop + 58f, segW = 480f, segH = 60f, pad = 4f;
        float halfW = (segW - pad * 2f) / 2f;
        boolean focused = updateFocus == SettingsPage.DETAIL_FOCUS_CHANNEL && !anyPopupOpen();
        rect(c, px(segX), px(segY), px(segX + segW), px(segY + segH),
                UiTokens.Colors.BG_BASE, UiTokens.Shape.PILL);
        strokeRect(c, px(segX), px(segY), px(segX + segW), px(segY + segH),
                UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.PILL, px(1f));
        if (focused) ring(c, px(segX), px(segY), px(segX + segW), px(segY + segH), UiTokens.Shape.PILL);

        UpdateChannel channel = center.channel();
        boolean stable = channel == UpdateChannel.STABLE;
        float activeX = stable ? segX + pad : segX + pad + halfW;
        rect(c, px(activeX), px(segY + pad), px(activeX + halfW), px(segY + segH - pad),
                UiTokens.Colors.BRAND_PRIMARY, UiTokens.Shape.PILL);
        textCenterInBox(c, UpdateChannel.OPTION_STABLE, px(segX + pad + halfW / 2f), px(segY + pad),
                px(segH - pad * 2f), px(TEXT_BODY), stable ? UiTokens.Colors.BG_BASE : UiTokens.Colors.TEXT_SECONDARY, stable);
        textCenterInBox(c, UpdateChannel.OPTION_BETA, px(segX + pad + halfW * 1.5f), px(segY + pad),
                px(segH - pad * 2f), px(TEXT_BODY), !stable ? UiTokens.Colors.BG_BASE : UiTokens.Colors.TEXT_SECONDARY, !stable);
    }

    private String safeText(String s) { return s == null || s.isEmpty() ? "—" : s; }

    private int statusColor(UpdateState state) {
        if (state == null || state.phase == null) return UiTokens.Colors.TEXT_TERTIARY;
        switch (state.phase) {
            case LATEST:
            case READY: return UiTokens.Colors.STATUS_SUCCESS;
            case FOUND: return UiTokens.Colors.BRAND_ACCENT;
            case DOWNLOADING:
            case CHECKING: return UiTokens.Colors.BRAND_PRIMARY;
            case FAILED: return UiTokens.Colors.STATUS_ERROR;
            default: return UiTokens.Colors.TEXT_TERTIARY;
        }
    }

    /* ---------------- 弹窗绘制 ---------------- */

    private void drawOverlay(Canvas c) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(140, 0, 0, 0));
        c.drawRect(0f, 0f, c.getWidth(), c.getHeight(), paint);
    }

    private void drawAppEntryPopup(Canvas c) {
        drawOverlay(c);
        float x = 480f, y = 242f, w = 960f, h = 596f;
        rect(c, px(x), px(y), px(x + w), px(y + h), UiTokens.Colors.BG_SURFACE, UiTokens.Shape.SHEET);
        strokeRect(c, px(x), px(y), px(x + w), px(y + h), UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.SHEET, px(1f));

        textInBox(c, "应用详情入口", px(x + 48f), px(y + 34f), px(42f), px(TEXT_H2),
                UiTokens.Colors.TEXT_PRIMARY, true);
        textInBox(c, "选择打开已下载应用时的进入方式，修改后立即生效", px(x + 48f), px(y + 86f), px(32f),
                px(TEXT_BODY), UiTokens.Colors.TEXT_SECONDARY, false);

        for (int i = 0; i < DetailPage.ENTRY_COUNT; i++) {
            float cy = 400f + i * 124f, cw = 864f, ch = 112f;
            boolean on = appEntryPopupFocus == i;
            rect(c, px(528f), px(cy), px(528f + cw), px(cy + ch),
                    on ? UiTokens.Colors.BG_ELEVATED : UiTokens.Colors.BG_SURFACE_ALT, UiTokens.Shape.CARD);
            strokeRect(c, px(528f), px(cy), px(528f + cw), px(cy + ch),
                    on ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.BORDER_OUTLINE,
                    UiTokens.Shape.CARD, px(on ? 2f : 1f));

            float rcx = 528f + 48f, rcy = cy + ch / 2f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(px(2f));
            paint.setColor(on ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.TEXT_MUTED);
            c.drawCircle(px(rcx), px(rcy), px(16f), paint);
            if (on) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(UiTokens.Colors.BRAND_PRIMARY);
                c.drawCircle(px(rcx), px(rcy), px(16f), paint);
                paint.setColor(UiTokens.Colors.BG_BASE);
                c.drawCircle(px(rcx), px(rcy), px(6f), paint);
            }

            float textX = 528f + 92f;
            textInBox(c, DetailPage.ENTRY_LABELS[i], px(textX), px(cy + 16f), px(38f),
                    px(TEXT_ITEM - 2f), UiTokens.Colors.TEXT_PRIMARY, true);
            if (i == DetailPage.ENTRY_SMART) {
                float tw = measureBoard(DetailPage.ENTRY_LABELS[i], TEXT_ITEM - 2f, true);
                rect(c, px(textX + tw + 16f), px(cy + 22f), px(textX + tw + 88f), px(cy + 50f),
                        alpha(UiTokens.Colors.BRAND_PRIMARY, 0x26), UiTokens.Shape.PILL);
                textCenterInBox(c, "推荐", px(textX + tw + 52f), px(cy + 22f), px(28f),
                        px(TEXT_BODY), UiTokens.Colors.BRAND_PRIMARY, true);
            }
            textInBox(c, DetailPage.ENTRY_DESCS[i], px(textX), px(cy + 60f), px(34f),
                    px(TEXT_BODY), UiTokens.Colors.TEXT_SECONDARY, false);
        }
        textInBox(c, "方向键 选择 · Enter 确认 · Back 取消", px(528f), px(y + h - 62f), px(32f),
                px(TEXT_BODY), UiTokens.Colors.TEXT_MUTED, false);
    }

    private float measureBoard(String s, float designSize, boolean bold) {
        paint.setTextSize(px(designSize));
        paint.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        float w = paint.measureText(s);
        return w / UiTokens.BOARD_TO_DESIGN;
    }

    private static final class NotesRow {
        final String text;
        final boolean header;
        final float heightPx;
        NotesRow(String text, boolean header, float heightPx) {
            this.text = text; this.header = header; this.heightPx = heightPx;
        }
    }

    private final List<NotesRow> notesRows = new ArrayList<NotesRow>();
    private boolean notesRowsDirty = true;

    private ReleaseInfo notesRelease() {
        if (notesIsNewVersion) return center.state().release;
        return center.currentVersionRelease();
    }

    private void ensureNotesRows() {
        if (!notesRowsDirty) return;
        notesRowsDirty = false;
        notesRows.clear();
        ReleaseInfo info = notesRelease();
        List<ReleaseInfo.NoteLine> lines = info == null ? null : info.noteLines;
        if (lines == null || lines.isEmpty()) {
            if (info != null) {
                for (String s : info.notes) notesRows.add(new NotesRow("· " + s, false, px(44f)));
            }
            return;
        }
        paint.setTextSize(UiTokens.Type.TV_BODY_S.size());
        paint.setTypeface(UiTokens.typefaceForWeight(400));
        float maxW = px(940f);
        boolean firstLine = true;
        for (ReleaseInfo.NoteLine line : lines) {
            if (line.header) {
                if (!firstLine) notesRows.add(new NotesRow("", false, px(20f)));
                notesRows.add(new NotesRow(line.text, true, px(52f)));
                firstLine = false;
                continue;
            }
            String body = line.text;
            while (!body.isEmpty()) {
                int end = body.length();
                while (end > 1 && paint.measureText(body, 0, end) > maxW) end--;
                if (end < body.length()) {
                    int back = end;
                    while (back > end - 14 && back > 1 && body.charAt(back) != ' ' && body.charAt(back) != '，'
                            && body.charAt(back) != '、') back--;
                    if (back > end - 14 && back > 1) end = back + 1;
                }
                end = Math.min(end, body.length());
                String part = body.substring(0, end).trim();
                notesRows.add(new NotesRow("· " + part, false, px(40f)));
                body = body.substring(end).trim();
                firstLine = false;
            }
        }
    }

    private void drawNotesPopup(Canvas c) {
        drawOverlay(c);
        ReleaseInfo info = notesRelease();
        float x = 410f, y = 164f, w = 1100f, h = 752f;
        rect(c, px(x), px(y), px(x + w), px(y + h), UiTokens.Colors.BG_SURFACE, UiTokens.Shape.SHEET);
        strokeRect(c, px(x), px(y), px(x + w), px(y + h), UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.SHEET, px(1f));

        String title = (notesIsNewVersion ? "新版本 " : "当前版本 ")
                + (info != null ? info.version : BuildConfig.VERSION_NAME) + " 更新说明";
        textInBox(c, title, px(x + 48f), px(y + 28f), px(44f), px(TEXT_H2),
                UiTokens.Colors.TEXT_PRIMARY, true);
        String meta = "";
        if (info != null) {
            meta = info.channelLabel() + "  ·  " + safeText(info.publishedDate) + " 发布"
                    + (info.apkSize > 0 ? "  ·  安装包 " + UpdateState.formatBytes(info.apkSize) : "");
        }
        textInBox(c, meta, px(x + 48f), px(y + 82f), px(32f), px(TEXT_BODY),
                UiTokens.Colors.TEXT_TERTIARY, false);
        line(c, px(x + 48f), px(y + 128f), px(x + w - 48f), UiTokens.Colors.BORDER_OUTLINE, px(1f));

        ensureNotesRows();
        float boxLeft = x + 48f, boxTop = 312f, boxW = 1004f, boxH = 492f;
        float totalH = 0f;
        for (NotesRow r : notesRows) totalH += r.heightPx;
        maxNotesScrollPx = Math.max(0f, totalH - px(boxH));
        if (notesScrollPx > maxNotesScrollPx) notesScrollPx = maxNotesScrollPx;

        int save = c.save();
        c.clipRect(new Rect(Math.round(px(boxLeft)), Math.round(px(boxTop)),
                Math.round(px(boxLeft + boxW)), Math.round(px(boxTop + boxH))));
        float cy = px(boxTop) - notesScrollPx;
        for (NotesRow r : notesRows) {
            if (cy + r.heightPx >= px(boxTop) && cy <= px(boxTop + boxH) && !r.text.isEmpty()) {
                if (r.header) {
                    textInBox(c, r.text, px(boxLeft), cy, px(40f), px(TEXT_BODY),
                            UiTokens.Colors.TEXT_PRIMARY, true);
                } else {
                    textInBox(c, r.text, px(boxLeft), cy, r.heightPx, px(TEXT_BODY),
                            UiTokens.Colors.TEXT_SECONDARY, false);
                }
            }
            cy += r.heightPx;
        }
        c.restoreToCount(save);

        float trackX = x + 1066f, trackY = boxTop, trackH = boxH;
        rect(c, px(trackX), px(trackY), px(trackX + 6f), px(trackY + trackH),
                UiTokens.Colors.BG_SURFACE_ALT, px(3f));
        if (totalH > 0f) {
            float thumbH = maxNotesScrollPx > 0f ? Math.max(px(60f), px(trackH) * (px(trackH) / totalH)) : px(trackH);
            float thumbY = px(trackY) + (maxNotesScrollPx > 0f
                    ? (px(trackH) - thumbH) * (notesScrollPx / maxNotesScrollPx) : 0f);
            rect(c, px(trackX), thumbY, px(trackX + 6f), thumbY + thumbH,
                    UiTokens.Colors.BRAND_PRIMARY, px(3f));
        }

        int sections = 0;
        for (NotesRow r : notesRows) if (r.header) sections++;
        String scrollHint = sections > 0 ? "↑↓ 滚动查看全部 " + sections + " 节 · Back 关闭"
                : "↑↓ 滚动查看 · Back 关闭";
        textInBox(c, scrollHint, px(x + 48f), px(y + h - 62f), px(32f),
                px(TEXT_BODY), UiTokens.Colors.TEXT_MUTED, false);
        drawButton(c, "关闭", 1302f, 826f, 160f, 56f, false, true, true);
    }

    private void drawPluginPopup(Canvas c) {
        drawOverlay(c);
        float x = 460f, y = 250f, w = 1000f, h = 580f;
        rect(c, px(x), px(y), px(x + w), px(y + h), UiTokens.Colors.BG_SURFACE, UiTokens.Shape.SHEET);
        strokeRect(c, px(x), px(y), px(x + w), px(y + h), UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.SHEET, px(1f));

        int row = pluginPopupRow;
        boolean locked = row == SettingsPage.PLUGIN_ROW_CORE;
        textInBox(c, SettingsPage.pluginRowTitle(row), px(x + 48f), px(y + 36f), px(44f), px(TEXT_H2),
                UiTokens.Colors.TEXT_PRIMARY, true);
        textInBox(c, SettingsPage.pluginRowDesc(row), px(x + 48f), px(y + 88f), px(32f), px(TEXT_BODY),
                UiTokens.Colors.TEXT_SECONDARY, false);

        rect(c, px(x + 48f), px(y + 152f), px(x + w - 48f), px(y + 368f),
                UiTokens.Colors.BG_ELEVATED, UiTokens.Shape.CARD);
        textInBox(c, pluginStatusLine(row), px(x + 88f), px(y + 180f), px(40f), px(TEXT_ITEM - 4f),
                UiTokens.Colors.TEXT_PRIMARY, true);
        textInBox(c, pluginDetailLine(row), px(x + 88f), px(y + 236f), px(36f), px(TEXT_BODY),
                UiTokens.Colors.TEXT_SECONDARY, false);

        if (locked) {
            drawButton(c, "暂未开放", 540f, 692f, 420f, 80f, true, false, false);
        } else {
            boolean layout = row == SettingsPage.PLUGIN_ROW_LAYOUT;
            boolean hasUpdate = layout
                    ? plugins != null && plugins.layoutLatestVersion() != null
                        && !plugins.layoutLatestVersion().isEmpty()
                        && PluginIndex.newer(plugins.layoutLatestVersion(), plugins.layoutVersion())
                    : plugins != null && plugins.latestVersion() != null && !plugins.latestVersion().isEmpty()
                        && PluginIndex.newer(plugins.latestVersion(), plugins.currentVersion());
            String latest = layout ? (plugins == null ? "" : plugins.layoutLatestVersion())
                    : (plugins == null ? "" : plugins.latestVersion());
            String primaryLabel = SettingsPage.pluginDialogPrimaryLabel(false, hasUpdate, latest);
            drawButton(c, primaryLabel, 540f, 692f, 420f, 80f, true, true, pluginPopupFocus == 0);
            drawButton(c, layout ? "恢复内置布局" : "恢复内置手柄页", 980f, 692f, 420f, 80f,
                    false, true, pluginPopupFocus == 1);
        }
        textInBox(c, "方向键 选择 · Enter 确认 · Back 关闭", px(x + 48f), px(y + h - 52f), px(32f),
                px(TEXT_BODY), UiTokens.Colors.TEXT_MUTED, false);
    }

    private String pluginStatusLine(int row) {
        if (plugins == null) return "插件中心不可用";
        if (row == SettingsPage.PLUGIN_ROW_CORE) return "未开放";
        if (row == SettingsPage.PLUGIN_ROW_PAD) {
            if (plugins.isDownloading()) return "下载中 " + plugins.percent() + "%";
            if (plugins.isChecking()) return SettingsPage.PLUGIN_PAD_CHECKING;
            return "当前：手柄页 v" + plugins.currentVersion();
        }
        if (plugins.layoutIsDownloading()) return "下载中 " + plugins.layoutPercent() + "%";
        if (plugins.layoutIsChecking()) return SettingsPage.PLUGIN_PAD_CHECKING;
        return "当前：布局包 v" + plugins.layoutVersion();
    }

    private String pluginDetailLine(int row) {
        if (plugins == null || row == SettingsPage.PLUGIN_ROW_CORE) return "后续版本开放";
        String err = row == SettingsPage.PLUGIN_ROW_PAD ? plugins.lastError() : plugins.layoutError();
        if (err != null && !err.isEmpty()) return "上次失败：" + err;
        String latest = row == SettingsPage.PLUGIN_ROW_PAD ? plugins.latestVersion() : plugins.layoutLatestVersion();
        if (latest != null && !latest.isEmpty()) return "线上最新：v" + latest;
        return "尚未拉取线上版本，点击「检查更新」获取最新状态";
    }

    /* ---------------- 基础绘制工具 ---------------- */

    private static float px(float design) { return design * UiTokens.BOARD_TO_DESIGN; }

    private void paintFill(int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setStrokeWidth(0f);
    }

    private void rect(Canvas c, float l, float t, float r, float b, int color, float radius) {
        paintFill(color);
        c.drawRoundRect(l, t, r, b, radius, radius, paint);
    }

    private static int alpha(int color, int alpha255) {
        return (color & 0x00FFFFFF) | ((alpha255 & 0xFF) << 24);
    }

    private void strokeRect(Canvas c, float l, float t, float r, float b, int color, float radius, float width) {
        float half = width / 2f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setColor(color);
        c.drawRoundRect(l + half, t + half, r - half, b - half,
                Math.max(0f, radius - half), Math.max(0f, radius - half), paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** 焦点描边 4px 按 Outside 外扩绘制（规范 §3.3）。 */
    private void ring(Canvas c, float l, float t, float r, float b, float radius) {
        float sw = UiTokens.FOCUS_STROKE;
        float half = sw / 2f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(sw);
        paint.setColor(UiTokens.Colors.BRAND_PRIMARY);
        c.drawRoundRect(l - half, t - half, r + half, b + half,
                radius + half, radius + half, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** 0.5.2.8 反馈 6：主操作按钮（下载更新 / 安装更新 / 取消下载）选中时的白框。 */
    private void whiteRing(Canvas c, float l, float t, float r, float b, float radius) {
        float sw = UiTokens.FOCUS_STROKE;
        float half = sw / 2f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(sw);
        paint.setColor(UiTokens.Colors.OVERLAY_WHITE);
        c.drawRoundRect(l - half, t - half, r + half, b + half,
                radius + half, radius + half, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void line(Canvas c, float x1, float y1, float x2, int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, width));
        paint.setColor(color);
        c.drawLine(x1, y1, x2, y1, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private float baselineInBox(float top, float height) {
        Paint.FontMetrics fm = paint.getFontMetrics();
        return top + height / 2f - (fm.ascent + fm.descent) / 2f;
    }

    private void styleText(float size, int color, Paint.Align align, boolean bold) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTextAlign(align);
        paint.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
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

    private void textTop(Canvas c, String s, float boardLeft, float boardTop, UiTokens.TypeToken type, int weight) {
        textTop(c, s, boardLeft, boardTop, type, weight, UiTokens.Colors.TEXT_PRIMARY);
    }

    private void textTop(Canvas c, String s, float boardLeft, float boardTop, UiTokens.TypeToken type,
            int weight, int color) {
        if (s == null || s.isEmpty()) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTypeface(UiTokens.typefaceForWeight(weight));
        paint.setTextSize(type.size());
        c.drawText(s, px(boardLeft), type.baseline(px(boardTop)), paint);
    }
}
