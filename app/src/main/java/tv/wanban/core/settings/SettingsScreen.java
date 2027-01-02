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
import java.util.Map;

import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.hall.DetailPage;
import tv.wanban.core.ui.Theme;
import tv.wanban.core.ui.CompanionLayout.Box;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.service.apps.AppLibrary;
import tv.wanban.service.cache.StorageCache;
import tv.wanban.service.market.MarketSources;
import tv.wanban.service.market.MiniJson;
import tv.wanban.service.market.SourceRules;
import tv.wanban.service.market.SourceStore;
import tv.wanban.service.pad.PhonePadLink;
import tv.wanban.service.pad.QrCode;
import tv.wanban.service.plugin.PluginCenter;
import tv.wanban.service.plugin.PluginIndex;
import tv.wanban.service.music.MusicHub;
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
public final class SettingsScreen implements UpdateCenter.Listener, PluginCenter.Listener, ArcadeView.HubQrSink {
    /* 字号基线常量（画板 px；供排版断言与盒内文字共用）。 */
    private static final float TEXT_H1 = 48f;
    private static final float TEXT_H2 = 32f;
    private static final float TEXT_ITEM = 28f;
    private static final float TEXT_BODY = 24f;
    private static final float TEXT_CAPTION = 24f;

    /*
     * 首页几何（画板 px，§14.10 / DS-03 §2.3）。
     * 2026-12-29：设置页为独立全屏，页头整组上移 40px（标题 112→72，仍在顶部 54px 过扫描安全线内），
     * 对应设计稿坐标同步上移；右栏行区起点 324→284。
     */
    private static final float HOME_X = 128f;
    private static final float HOME_TITLE_TOP = 72f;
    private static final float HOME_LINE_Y = 156f;
    private static final float NAV_X = 128f;
    private static final float NAV_Y = 192f;
    private static final float NAV_W = 420f;
    private static final float NAV_ITEM_H = 112f;
    private static final float NAV_ITEM_GAP = 16f;
    private static final float ROW_X = 596f;
    private static final float ROW_W = 1196f;
    private static final float ROW_Y = 284f;
    private static final float ROW_HEAD_TITLE_TOP = 184f;
    private static final float ROW_HEAD_DESC_TOP = 228f;
    /*
     * 双栏按需滚动视口（2026-12-29）：整屏 1080 内，左右两栏各自在底边 1040 前形成滚动框架；
     * 内容不超出视口时偏移恒为 0 且不画滚动条；顶部 8px 只给焦点环留余量（不露出上一行卡片）。
     */
    private static final float PANE_BOTTOM = 1040f;
    private static final float PANE_CLIP_PAD = 8f;
    private static final float REVEAL_PAD = 8f;
    private static final float SRC_TAB_Y = 288f;
    private static final float SRC_TAB_H = 64f;
    private static final float SRC_TAB_W = 232f;
    private static final float SRC_TAB_GAP = 20f;
    private static final float SRC_TAB_MUSIC_W = 320f;
    private static final float SRC_SUMMARY_TOP = 372f;
    private static final float SRC_SUMMARY_H = 112f;
    private static final float SRC_LIST_TOP = 504f;
    private static final float SRC_LIST_PAD = 32f;
    private static final float SRC_LIST_HEAD_H = 80f;
    private static final float SRC_ROW_H = 88f;
    private static final float SRC_ROW_GAP = 12f;
    private static final float SRC_ADD_BTN_W = 208f;
    private static final float SRC_ADD_BTN_H = 56f;
    private static final float SRC_REFRESH_BTN_W = 204f;
    private static final float SRC_REFRESH_BTN_H = 52f;
    /* 源列表固定一屏高度（画板 504..1040，行区上移 40 后同底边比原来多放 40）；条目超出一屏时随焦点滚动。 */
    private static final float SRC_LIST_H = 536f;
    private static final float SRC_LIST_INNER_H = SRC_LIST_H - SRC_LIST_HEAD_H - 16f;
    private static final float SRC_ROW_STEP = SRC_ROW_H + SRC_ROW_GAP;
    private float srcListScroll = 0f;
    /* 双栏独立滚动偏移（2026-12-29）：不超视口恒为 0；进入设置页 / 切分类归零 */
    private float navScroll = 0f;
    private float homeScroll = 0f;

    /* 版本更新详情（全宽，§14.11）；2026-12-29 页头与卡片整组上移 40px，与设置首页标题位一致。 */
    private static final float UPD_X = 128f;
    private static final float UPD_W = 1664f;
    private static final float UPD_TITLE_TOP = 72f;
    private static final float UPD_DESC_TOP = 140f;
    private static final float UPD_BACK_TOP = 84f;
    private static final float UPD_LINE_Y = 184f;
    private static final float CARD1_Y = 212f, CARD1_H = 180f;
    private static final float CARD2_Y = 412f, CARD2_H_NOTES = 304f, CARD2_H_NEW = 312f, CARD2_H_COMPACT = 224f;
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
    /* 存储与缓存弹窗（v0.5.4.2）：0 = 清理缓存，1 = 关闭 */
    private boolean storagePopupOpen;
    private int storagePopupFocus;
    private long[] storageSizes = new long[StorageCache.COUNT];
    /* 主题弹窗（2026-12-29 多色主题）：方向键即时预览，Enter 落盘，Back / 关闭回滚 */
    private boolean channelPopupOpen,installPermissionOpen;
    private int installPermissionFocus;
    private int channelDraft,channelFocus;
    private int themeDraft;
    private boolean lightDraft;
    private boolean themePopupOpen;
    private int themePopupFocus;
    private String themePopupOriginal = Theme.DEFAULT.id;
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

    /* 源管理页（v2 源管理）状态 */
    private final tv.wanban.core.ui.CompanionSurface companion=new tv.wanban.core.ui.CompanionSurface();
    private final PlayerDevicesPanel playerPanel;
    private final SaveBackupPanel backupPanel;
    private boolean adaptiveSurface,companionTv,companionFocus=true;
    private float companionW=1280,companionH=720;
    private boolean sourceDeleteOpen;
    private int sourceDeleteFocus;
    private SourceStore.Entry sourceDeleteEntry;
    private int companionHeaderFocus=-1, selectedSourceIndex;
    private static final int FORM_TAB=100020;
    public void configureSurface(float w,float h,boolean television,boolean showFocus) {
        adaptiveSurface=true;companionW=w;companionH=h;companionTv=television;companionFocus=showFocus;
    }
    public void surfacePointer(float x,float y){companion.pointer(x,y);}
    private int srcTab = 0; // 0 市场源 / 1 直播源 / 2 音乐源
    private List<SourceStore.Entry> srcEntries = new ArrayList<SourceStore.Entry>();
    private List<SourceStore.Entry> cachedSources = new ArrayList<SourceStore.Entry>();

    /* 添加源弹窗（IME / 屏幕键盘） */
    private static final int SRC_ADD_FOCUS_TABS = 0;
    private static final int SRC_ADD_FOCUS_NAME = 1;
    private static final int SRC_ADD_FOCUS_URL = 2;
    private static final int SRC_ADD_FOCUS_QR = 3;
    private static final int SRC_ADD_FOCUS_CANCEL = 4;
    private static final int SRC_ADD_FOCUS_CONFIRM = 5;
    private static final int SRC_ADD_ITEM_COUNT = 6;
    private boolean srcAddOpen;
    private int srcAddFocus = SRC_ADD_FOCUS_NAME;
    private boolean srcAddKeyOpen;
    private boolean srcAddKeyUrl;
    private int srcAddKeyFocus;
    private static final int KEY_QR=100050;
    private String srcAddName = "";
    private String srcAddUrl = "";
    private boolean srcAddValid;
    private String srcAddMessage = "";

    /* 添加源·手机扫码弹窗 */
    private boolean srcQrOpen;
    private int srcQrFocus;
    private String srcQrName = "";
    private String srcQrUrl = "";
    private String srcQrMessage = SettingsPage.SRC_QR_WAIT;

    /* 扫码连接手机 · 通用入口弹窗 */
    private boolean phoneHubOpen;
    private int phoneHubFocus;
    private String hubQrUrl = "";
    private QrCode hubQrCode;
    private String hubStatus = "";
    private boolean hubConnected;

    public SettingsScreen(ArcadeView view, Context context) {
        this.view = view;
        this.context = context;
        this.playerPanel = new PlayerDevicesPanel(view,()->openPhoneHub());
        this.backupPanel = new SaveBackupPanel(view);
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
        if(backupPanel.busy())return;
        companionHeaderFocus=-1;
        screen = SettingsPage.SCREEN_HOME;
        view.settingsRefreshPlayers();
        srcListScroll = 0f;
        closeAllPopups();
        view.invalidate();
    }

    /** Direct route from the music panel, reusing the existing source manager. */
    public void enterMarketSources(){
        enterHome();category=SettingsPage.CATEGORY_SOURCES;srcTab=0;refreshSourceList();
        focus=SettingsPage.focusOfRow(SettingsPage.SRC_ROW_REFRESH);view.invalidate();
    }

    public void enterMusicSources(boolean add) {
        enterHome();
        category = SettingsPage.CATEGORY_SOURCES;
        srcTab = 2;
        refreshSourceList();
        focus = SettingsPage.focusOfRow(SettingsPage.SRC_ROW_ADD);
        if (add) openSrcAdd();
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

    public void pauseTransfers() { backupPanel.pause(); }
    public void leaveSettings() { backupPanel.close(); }
    public boolean backupBusy() { return backupPanel.busy(); }
    public void openGameBackup(String id) { closeAllPopups(); backupPanel.show(id); }

    private void closeAllPopups() {
        backupPanel.close();
        playerPanel.close();
        channelPopupOpen=false;installPermissionOpen=false;
        sourceDeleteOpen=false;sourceDeleteEntry=null;
        appEntryPopupOpen = false;
        storagePopupOpen = false;
        if (themePopupOpen) {
            themePopupOpen = false;
            Theme.byId(themePopupOriginal).apply();
        }
        notesPopupOpen = false;
        pluginPopupRow = -1;
        if (srcQrOpen || phoneHubOpen) view.settingsReleaseHubQr();
        srcAddOpen = false;
        srcAddKeyOpen = false;
        srcQrOpen = false;
        phoneHubOpen = false;
    }

    private boolean anyPopupOpen() {
        return backupPanel.open() || playerPanel.open() || installPermissionOpen || channelPopupOpen || sourceDeleteOpen || appEntryPopupOpen || storagePopupOpen || themePopupOpen || notesPopupOpen || pluginPopupRow >= 0
                || srcAddOpen || srcQrOpen || phoneHubOpen;
    }

    /** 返回键：先收弹窗 → 详情页回设置主页 → 主页交回大厅。 */
    public boolean handleBack() {
        if(backupPanel.back())return true;
        if(playerPanel.back()){view.invalidate();return true;}
        if(category==SettingsPage.CATEGORY_PLAYERS&&!anyPopupOpen()&&!SettingsPage.isCategoryFocus(focus)){
            focus=category;view.invalidate();return true;
        }
        if(installPermissionOpen){installPermissionOpen=false;view.invalidate();return true;}
        if(channelPopupOpen){channelPopupOpen=false;view.invalidate();return true;}
        if(sourceDeleteOpen){sourceDeleteOpen=false;sourceDeleteEntry=null;view.invalidate();return true;}
        if (phoneHubOpen) {
            closePhoneHub();
            return true;
        }
        if (srcQrOpen) {
            closeSrcQr();
            return true;
        }
        if (srcAddOpen) {
            if (srcAddKeyOpen) {
                srcAddKeyOpen = false;
                srcAddFocus = srcAddKeyUrl ? SRC_ADD_FOCUS_URL : SRC_ADD_FOCUS_NAME;
                validateSrcAdd();
            } else {
                closeSrcAdd();
            }
            view.invalidate();
            return true;
        }
        if (notesPopupOpen) {
            notesPopupOpen = false;
            updateFocus = notesReturnFocus;
            view.invalidate();
            return true;
        }
        if (themePopupOpen) {
            cancelThemePopup();
            return true;
        }
        if (appEntryPopupOpen) {
            appEntryPopupOpen = false;
            view.invalidate();
            return true;
        }
        if (storagePopupOpen) {
            storagePopupOpen = false;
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
            homeScroll = 0f;
            ensureHomeRowVisible();
            view.invalidate();
            return true;
        }
        return false;
    }

    /* ---------------- FocusModel 桥接（弹窗打开时映射到弹窗项） ---------------- */

    public int itemCount() {
        if(backupPanel.open())return backupPanel.count();
        if(playerPanel.open())return playerPanel.count();
        if(installPermissionOpen)return 2;
        if(channelPopupOpen)return 4;
        if(sourceDeleteOpen)return 2;
        if (phoneHubOpen) return 2;
        if (srcQrOpen) return 2;
        if (srcAddOpen) return srcAddKeyOpen ? SettingsPage.keyCount(srcAddKeyUrl)+(adaptiveSurface&&companionTv?1:0) : SRC_ADD_ITEM_COUNT;
        if (themePopupOpen) return adaptiveSurface?8:Theme.ALL.length + 1;
        if (appEntryPopupOpen) return DetailPage.ENTRY_COUNT;
        if (storagePopupOpen) return 2;
        if (notesPopupOpen) return 1;
        if (pluginPopupRow >= 0) return adaptiveSurface ? 3 : pluginPopupRow == SettingsPage.PLUGIN_ROW_CORE ? 1 : 2;
        if (screen == SettingsPage.SCREEN_UPDATE) return SettingsPage.DETAIL_FOCUS_CHANNEL + 1;
        return SettingsPage.CATEGORY_COUNT + rowCount();
    }

    public int itemFocus() {
        if(backupPanel.open())return backupPanel.focus();
        if(playerPanel.open())return playerPanel.focus();
        if(installPermissionOpen)return installPermissionFocus;
        if(channelPopupOpen)return channelFocus;
        if(companionHeaderFocus>=0&&!anyPopupOpen()&&screen==SettingsPage.SCREEN_HOME)
            return tv.wanban.core.ui.CompanionSurface.HEADER+companionHeaderFocus;
        if(sourceDeleteOpen)return sourceDeleteFocus;
        if (phoneHubOpen) return phoneHubFocus;
        if (srcQrOpen) return srcQrFocus;
        if (srcAddOpen) return srcAddKeyOpen ? srcAddKeyFocus
                :adaptiveSurface&&companionTv&&srcAddFocus==SRC_ADD_FOCUS_TABS?FORM_TAB+srcTab:srcAddFocus;
        if (themePopupOpen) return themePopupFocus;
        if (appEntryPopupOpen) return appEntryPopupFocus;
        if (storagePopupOpen) return storagePopupFocus;
        if (notesPopupOpen) return 0;
        if (pluginPopupRow >= 0) return pluginPopupFocus;
        return screen == SettingsPage.SCREEN_HOME ? focus : updateFocus;
    }

    public boolean focusItem(int index) {
        if(backupPanel.open())return backupPanel.focus(index);
        if(playerPanel.open()){boolean changed=playerPanel.focus(index);view.invalidate();return changed;}
        if(installPermissionOpen){if(index<0||index>1)return false;installPermissionFocus=index;view.invalidate();return true;}
        if(channelPopupOpen){if(index<0||index>3)return false;channelFocus=index;view.invalidate();return true;}
        if(srcAddOpen&&!srcAddKeyOpen&&index>=FORM_TAB&&index<FORM_TAB+3){
            srcTab=index-FORM_TAB;srcAddFocus=SRC_ADD_FOCUS_TABS;refreshSourceList();validateSrcAdd();view.invalidate();return true;
        }
        if(index>=tv.wanban.core.ui.CompanionSurface.HEADER&&index<tv.wanban.core.ui.CompanionSurface.HEADER+5
                &&adaptiveSurface&&companionTv&&!anyPopupOpen()&&screen==SettingsPage.SCREEN_HOME){
            companionHeaderFocus=index-tv.wanban.core.ui.CompanionSurface.HEADER;view.invalidate();return true;
        }
        companionHeaderFocus=-1;
        if(index==tv.wanban.core.ui.CompanionSurface.BACK)return false;
        if(sourceDeleteOpen){if(index<0||index>1)return false;sourceDeleteFocus=index;view.invalidate();return true;}
        if (phoneHubOpen) {
            if (index < 0 || index >= 2 || phoneHubFocus == index) return false;
            phoneHubFocus = index;
            view.invalidate();
            return true;
        }
        if (srcQrOpen) {
            if (index < 0 || index >= 2 || srcQrFocus == index) return false;
            srcQrFocus = index;
            view.invalidate();
            return true;
        }
        if (srcAddOpen) {
            if (srcAddKeyOpen) {
                if(index==KEY_QR&&adaptiveSurface&&companionTv){srcAddKeyFocus=index;view.invalidate();return true;}
                if (index < 0 || index >= SettingsPage.keyCount(srcAddKeyUrl) || index == srcAddKeyFocus) return false;
                srcAddKeyFocus = index;
            } else {
                if (index < 0 || index >= SRC_ADD_ITEM_COUNT || index == srcAddFocus) return false;
                srcAddFocus = index;
            }
            view.invalidate();
            return true;
        }
        if (themePopupOpen) {
            if (index < 0 || index >= (adaptiveSurface?8:Theme.ALL.length+1) || themePopupFocus == index) return false;
            themePopupFocus = index;
            if (index < Theme.ALL.length) Theme.ALL[index].apply();
            else Theme.byIndex(themeDraft).apply();
            view.invalidate();
            return true;
        }
        if (appEntryPopupOpen) {
            if (index < 0 || index >= DetailPage.ENTRY_COUNT || appEntryPopupFocus == index) return false;
            appEntryPopupFocus = index;
            view.invalidate();
            return true;
        }
        if (storagePopupOpen) {
            if (index < 0 || index >= 2 || storagePopupFocus == index) return false;
            storagePopupFocus = index;
            view.invalidate();
            return true;
        }
        if (notesPopupOpen) return false;
        if (pluginPopupRow >= 0) {
            int max = adaptiveSurface ? 3 : pluginPopupRow == SettingsPage.PLUGIN_ROW_CORE ? 1 : 2;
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
        if (SettingsPage.isCategoryFocus(focus)) {
            if (category != focus) homeScroll = 0f;
            category = focus;
            ensureNavVisible();
        } else {
            ensureHomeRowVisible();
        }
        view.invalidate();
        return true;
    }

    public boolean moveItem(int dx, int dy) {
        if(backupPanel.open())return backupPanel.move(dx,dy);
        if(playerPanel.open()){playerPanel.move(dx,dy);view.invalidate();return true;}
        if(adaptiveSurface&&(installPermissionOpen||channelPopupOpen||themePopupOpen||pluginPopupRow>=0||screen==SettingsPage.SCREEN_UPDATE&&!anyPopupOpen())){
            return focusItem(companion.moved(itemFocus(),dx,dy));
        }
        if(companionHeaderFocus>=0&&!anyPopupOpen()&&screen==SettingsPage.SCREEN_HOME){
            if(dy>0){companionHeaderFocus=-1;focus=category;}
            else if(dx!=0)companionHeaderFocus=Math.max(0,Math.min(4,companionHeaderFocus+dx));
            view.invalidate();return true;
        }
        if(sourceDeleteOpen){return focusItem(Math.max(0,Math.min(1,sourceDeleteFocus+(dx!=0?dx:dy))));}
        if(adaptiveSurface&&notesPopupOpen){companion.scroll(dy*(companionTv?60:44));view.invalidate();return true;}
        if (phoneHubOpen) {
            if (dx != 0) focusItem(phoneHubFocus == 0 ? 1 : 0);
            return true;
        }
        if (srcQrOpen) {
            if (dx != 0) focusItem(srcQrFocus == 0 ? 1 : 0);
            return true;
        }
        if (srcAddOpen) return moveSrcAdd(dx, dy);
        if (themePopupOpen) {
            if (dx == 0 && dy == 0) return true;
            int step = dx != 0 ? dx : dy;
            int next = Math.max(0, Math.min(Theme.ALL.length, themePopupFocus + step));
            return focusItem(next);
        }
        if (appEntryPopupOpen) {
            if (dy == 0) return true;
            int next = SettingsPage.movedRow(appEntryPopupFocus, dy, DetailPage.ENTRY_COUNT);
            return focusItem(next);
        }
        if (storagePopupOpen) {
            if (dx != 0) focusItem(storagePopupFocus == 0 ? 1 : 0);
            return true;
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
        if(backupPanel.open())return backupPanel.activate(index);
        if(playerPanel.open()){boolean handled=playerPanel.activate(index);view.invalidate();return handled;}
        if(installPermissionOpen){
            installPermissionOpen=false;
            if(index==1)UpdateInstaller.requestPermission(context);
            view.invalidate();return true;
        }
        if(channelPopupOpen){
            if(index<2)channelDraft=index;
            else {if(index==3)switchChannel(channelDraft==0?UpdateChannel.STABLE:UpdateChannel.BETA);channelPopupOpen=false;}
            view.invalidate();return true;
        }
        if(srcAddOpen&&!srcAddKeyOpen&&index>=FORM_TAB&&index<FORM_TAB+3){focusItem(index);return true;}
        if(index>=tv.wanban.core.ui.CompanionSurface.HEADER&&index<tv.wanban.core.ui.CompanionSurface.HEADER+5
                &&!anyPopupOpen()&&screen==SettingsPage.SCREEN_HOME){
            companionHeaderFocus=-1;view.settingsNavigate(index-tv.wanban.core.ui.CompanionSurface.HEADER);return true;
        }
        if(index==tv.wanban.core.ui.CompanionSurface.BACK){if(!handleBack())view.settingsReturnHome();return true;}
        if(sourceDeleteOpen){
            sourceDeleteOpen=false;
            if(index==1&&sourceDeleteEntry!=null){
                SourceStore store=SourceStore.get(context);
                SourceStore.Result result=store.remove(currentSourceType(),sourceDeleteEntry.id);
                if(srcTab==2&&result.ok)MusicHub.removeSource(context,sourceDeleteEntry.id);
                toast(result.message);refreshSourceList();
                focus=SettingsPage.focusOfRow(SettingsPage.SRC_ROW_REFRESH);
            }
            sourceDeleteEntry=null;view.invalidate();return true;
        }
        if (phoneHubOpen) {
            if (index >= 0) phoneHubFocus = index;
            activatePhoneHub();
            return true;
        }
        if (srcQrOpen) {
            if (index >= 0) srcQrFocus = index;
            activateSrcQr();
            return true;
        }
        if (srcAddOpen) {
            if (srcAddKeyOpen) {
                if (index >= 0) srcAddKeyFocus = index;
                pressSrcKey();
            } else {
                if (index >= 0) srcAddFocus = index;
                activateSrcAdd();
            }
            return true;
        }
        if (themePopupOpen) {
            if(adaptiveSurface){
                if(index<4){themeDraft=index;themePopupFocus=index;Theme.byIndex(index).apply();}
                else if(index<6){lightDraft=index==5;themePopupFocus=index;}
                else if(index==6)cancelThemePopup();
                else if(index==7){themePopupFocus=themeDraft;if(view.lightweightHall()!=lightDraft)view.toggleLightweightHall();commitThemePopup();}
                view.invalidate();return true;
            }
            if (index == Theme.ALL.length) { view.toggleLightweightHall(); return true; }
            if (index >= 0 && index < Theme.ALL.length) themePopupFocus = index;
            commitThemePopup();
            return true;
        }
        if (appEntryPopupOpen) {
            if (index >= 0 && index < DetailPage.ENTRY_COUNT) appEntryPopupFocus = index;
            commitAppEntry();
            return true;
        }
        if (storagePopupOpen) {
            if (index >= 0 && index < 2) storagePopupFocus = index;
            if (storagePopupFocus == 0) clearStorageCache();
            else storagePopupOpen = false;
            view.invalidate();
            return true;
        }
        if (notesPopupOpen) {
            notesPopupOpen = false;
            updateFocus = notesReturnFocus;
            view.invalidate();
            return true;
        }
        if (pluginPopupRow >= 0) {
            if (adaptiveSurface && index == 2) { pluginPopupRow=-1;view.invalidate();return true; }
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
        if(backupPanel.open())return companion.hit(x,y);
        if(playerPanel.open()||category==SettingsPage.CATEGORY_PLAYERS)return companion.hit(x,y);
        if(adaptiveSurface)return companion.hit(x,y);
        if (phoneHubOpen || srcQrOpen || srcAddOpen) return hitSrcPopup(x, y);
        if (themePopupOpen) {
            for (int i = 0; i <= Theme.ALL.length; i++) {
                if (inBox(x, y, px(528f), px(360f + i * 100f), px(864f), px(88f))) return i;
            }
            return -1;
        }
        if (appEntryPopupOpen) {
            for (int i = 0; i < DetailPage.ENTRY_COUNT; i++) {
                if (inBox(x, y, px(528f), px(400f + i * 124f), px(864f), px(112f))) return i;
            }
            return -1;
        }
        if (storagePopupOpen) {
            for (int i = 0; i < 2; i++) {
                if (inBox(x, y, px(528f + i * 440f), px(734f), px(416f), px(84f))) return i;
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
        if (y >= px(NAV_Y) && y <= px(PANE_BOTTOM)) {
            for (int i = 0; i < SettingsPage.CATEGORY_COUNT; i++) {
                if (inBox(x, y, px(NAV_X), px(navItemTop(i) - navScroll), px(NAV_W), px(NAV_ITEM_H))) return i;
            }
        }
        if (category == SettingsPage.CATEGORY_SOURCES) return hitSourcePage(x, y);
        if (y < px(ROW_Y) || y > px(PANE_BOTTOM)) return -1;
        for (int row = 0; row < rowCount(); row++) {
            float top = px(rowTop(row) - homeScroll);
            float h = px(currentRowHeight());
            if (x >= px(ROW_X) && x <= px(ROW_X + ROW_W) && y >= top && y <= top + h) {
                return SettingsPage.focusOfRow(row);
            }
        }
        return -1;
    }

    private int hitSourcePage(float x, float y) {
        for (int i = 0; i < 3; i++) {
            float bx = ROW_X + i * (SRC_TAB_W + SRC_TAB_GAP);
            float bw = i == 2 ? SRC_TAB_MUSIC_W : SRC_TAB_W;
            if (inBox(x, y, px(bx), px(SRC_TAB_Y), px(bw), px(SRC_TAB_H))) {
                return SettingsPage.focusOfRow(i);
            }
        }
        float abx = ROW_X + ROW_W - SRC_LIST_PAD - SRC_ADD_BTN_W;
        float aby = SRC_SUMMARY_TOP + (SRC_SUMMARY_H - SRC_ADD_BTN_H) / 2f;
        if (inBox(x, y, px(abx), px(aby), px(SRC_ADD_BTN_W), px(SRC_ADD_BTN_H))) {
            return SettingsPage.focusOfRow(SettingsPage.SRC_ROW_ADD);
        }
        float rbx = ROW_X + ROW_W - SRC_LIST_PAD - SRC_REFRESH_BTN_W;
        if (inBox(x, y, px(rbx), px(SRC_LIST_TOP + 16f), px(SRC_REFRESH_BTN_W), px(SRC_REFRESH_BTN_H))) {
            return SettingsPage.focusOfRow(SettingsPage.SRC_ROW_REFRESH);
        }
        float listTop = SRC_LIST_TOP + SRC_LIST_HEAD_H;
        float listBottom = listTop + SRC_LIST_INNER_H;
        if (y < px(listTop) || y > px(listBottom)) return -1;
        for (int i = 0; i < srcEntries.size(); i++) {
            float rowTop = listTop + i * SRC_ROW_STEP - srcListScroll;
            if (rowTop + SRC_ROW_H <= listTop || rowTop >= listBottom) continue;
            float rx = ROW_X + SRC_LIST_PAD;
            float rw = ROW_W - SRC_LIST_PAD * 2f;
            if (!inBox(x, y, px(rx), px(rowTop), px(rw), px(SRC_ROW_H))) continue;
            if (srcEntries.get(i).deletable) {
                float dx = rx + rw - 24f - 104f;
                if (inBox(x, y, px(dx), px(rowTop + 24f), px(104f), px(40f))) {
                    return SettingsPage.focusOfRow(srcDeleteRow(i));
                }
            }
            return SettingsPage.focusOfRow(SettingsPage.SRC_ROW_SOURCE_BASE + i);
        }
        return -1;
    }

    private int hitSrcPopup(float x, float y) {
        if (phoneHubOpen || srcQrOpen) {
            float by = QR_POP_Y + QR_POP_H - 40f - 76f;
            if (inBox(x, y, px(QR_POP_X + QR_POP_W - 48f - 260f - 20f - 220f), px(by), px(220f), px(76f))) return 0;
            if (inBox(x, y, px(QR_POP_X + QR_POP_W - 48f - 260f), px(by), px(260f), px(76f))) return 1;
            return -1;
        }
        if (srcAddOpen) {
            float x0 = ADD_POP_X, y0 = ADD_POP_Y, w = ADD_POP_W, h = ADD_POP_H;
            if (srcAddKeyOpen) {
                String[][] rows = SettingsPage.keyRows(srcAddKeyUrl);
                float kx = x0 + 48f, ky = y0 + 276f, keyH = 72f, gap = 10f, fullW = w - 96f;
                int index = 0;
                for (int r = 0; r < rows.length; r++) {
                    int cols = rows[r].length;
                    float keyW = (fullW - (cols - 1) * gap) / cols;
                    float rowTop = ky + r * (keyH + gap);
                    if (y >= px(rowTop) && y <= px(rowTop + keyH)) {
                        int c = (int) ((x - px(kx)) / px(keyW + gap));
                        if (c >= 0 && c < cols && x >= px(kx + c * (keyW + gap))
                                && x <= px(kx + c * (keyW + gap) + keyW)) return index + c;
                    }
                    index += cols;
                }
                return -1;
            }
            float ty = y0 + 132f;
            float tx = x0 + 48f;
            float[] widths = {200f, 200f, 320f};
            for (int i = 0; i < 3; i++) {
                if (i < 2 && inBox(x, y, px(tx), px(ty), px(widths[i]), px(56f))) return 0;
                tx += widths[i] + 16f;
            }
            float inX = x0 + 48f, inW = w - 96f;
            if (inBox(x, y, px(inX), px(y0 + 244f), px(inW), px(76f))) return 1;
            if (inBox(x, y, px(inX), px(y0 + 372f), px(inW), px(84f))) return 2;
            float by = y0 + h - 40f - 80f;
            if (inBox(x, y, px(x0 + 48f), px(by), px(300f), px(80f))) return 3;
            if (inBox(x, y, px(x0 + w - 48f - 280f - 20f - 200f), px(by), px(200f), px(80f))) return 4;
            if (inBox(x, y, px(x0 + w - 48f - 280f), px(by), px(280f), px(80f))) return 5;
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
                activateItem(itemFocus());
                return true;
            case KeyEvent.KEYCODE_BACK:
                return handleBack();
            default:
                return false;
        }
    }

    /* ---------------- 首页移动与激活 ---------------- */

    private void refreshSourceList() {
        SourceStore store = SourceStore.get(context);
        srcEntries = store == null ? new ArrayList<SourceStore.Entry>() : store.list(currentSourceType());
        cachedSources = srcEntries;
    }

    private String currentSourceType() {
        if (srcTab == 2) return SourceRules.TYPE_MUSIC;
        return srcTab == 1 ? SourceRules.TYPE_LIVE : SourceRules.TYPE_MARKET;
    }

    private int sourceCount() { return srcEntries.size(); }

    private int srcDeleteCount() {
        int n = 0;
        for (SourceStore.Entry e : srcEntries) if (e.deletable) n++;
        return n;
    }

    /** 源行 i 的删除按钮在右栏焦点行中的编号；不可删除返回 -1。 */
    private int srcDeleteRow(int entryIndex) {
        if (entryIndex < 0 || entryIndex >= srcEntries.size()) return -1;
        if (!srcEntries.get(entryIndex).deletable) return -1;
        int d = 0;
        for (int i = 0; i < entryIndex; i++) if (srcEntries.get(i).deletable) d++;
        return SettingsPage.SRC_ROW_SOURCE_BASE + srcEntries.size() + d;
    }

    private int srcEntryIndexForDeleteRow(int row) {
        int base = SettingsPage.SRC_ROW_SOURCE_BASE + srcEntries.size();
        if (row < base) return -1;
        int d = row - base;
        int seen = 0;
        for (int i = 0; i < srcEntries.size(); i++) {
            if (!srcEntries.get(i).deletable) continue;
            if (seen == d) return i;
            seen++;
        }
        return -1;
    }

    private int rowCount() {
        if (category == SettingsPage.CATEGORY_SOURCES) {
            return SettingsPage.sourceRowCount(srcEntries.size(), srcDeleteCount());
        }
        return SettingsPage.homeRowCount(category, sourceCount());
    }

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

    /* ---------------- 双栏按需滚动（2026-12-29） ---------------- */

    /** 左栏视口高（NAV_Y..PANE_BOTTOM）。 */
    private float navViewportH() { return PANE_BOTTOM - NAV_Y; }

    private float navMaxScroll() {
        return SettingsPage.maxScroll(
                SettingsPage.stackExtent(SettingsPage.CATEGORY_COUNT, NAV_ITEM_H, NAV_ITEM_GAP),
                navViewportH());
    }

    /** 右栏行区视口高（ROW_Y..PANE_BOTTOM）。源管理分类有独立列表滚动，不参与。 */
    private float homeViewportH() { return PANE_BOTTOM - ROW_Y; }

    private float homeMaxScroll() {
        if (category == SettingsPage.CATEGORY_SOURCES) return 0f;
        return SettingsPage.maxScroll(
                SettingsPage.stackExtent(rowCount(), currentRowHeight(), currentRowGap()),
                homeViewportH());
    }

    /** 焦点在左栏时：把该分类卡（含焦点环余量）带入左栏视口；内容不超界时偏移保持 0。 */
    private void ensureNavVisible() {
        int idx = SettingsPage.isCategoryFocus(focus) ? focus : category;
        float top = idx * (NAV_ITEM_H + NAV_ITEM_GAP);
        navScroll = SettingsPage.revealScroll(navScroll, top, top + NAV_ITEM_H,
                navViewportH(), REVEAL_PAD, navMaxScroll());
    }

    /** 焦点在右栏行区时：把该行（含焦点环余量）带入右栏视口；内容不超界时偏移保持 0。 */
    private void ensureHomeRowVisible() {
        if (category == SettingsPage.CATEGORY_SOURCES) return;
        int row = SettingsPage.rowOfFocus(focus);
        if (row < 0) row = 0;
        if (row >= rowCount()) row = rowCount() - 1;
        float h = currentRowHeight(), step = h + currentRowGap();
        float top = row * step;
        homeScroll = SettingsPage.revealScroll(homeScroll, top, top + h,
                homeViewportH(), REVEAL_PAD, homeMaxScroll());
    }

    private boolean moveHome(int dy, int dx) {
        if (SettingsPage.isCategoryFocus(focus)) {
            if(adaptiveSurface&&companionTv&&dy<0&&category==0){
                companionHeaderFocus=2;view.invalidate();return true;
            }
            /* 左栏按右键直接进入右侧第一行（修复 dy == 0 提前返回挡住右键的问题）。 */
            if (dx > 0) {
                category = focus;
                homeScroll = 0f;
                if (category == SettingsPage.CATEGORY_SOURCES) {
                    focus = SettingsPage.focusOfRow(activeTabRow());
                } else {
                    focus = SettingsPage.focusOfRow(0);
                    ensureHomeRowVisible();
                }
                view.invalidate();
                return true;
            }
            if (dx < 0 || dy == 0) return true;
            int next = SettingsPage.movedCategory(category, dy);
            if (next != category) {
                category = next;
                focus = next;
                homeScroll = 0f;
                ensureNavVisible();
                view.invalidate();
            }
            return true;
        }
        /* 右栏：源管理页左右键交给 moveSourceFocus（页签行左右切市场源 / 直播源）；
         * 其余分类按左回左栏当前分类，上下走 movedRow 边界停住。 */
        if (category == SettingsPage.CATEGORY_SOURCES) return moveSourceFocus(dx, dy);
        if(category==SettingsPage.CATEGORY_PLAYERS){
            int row=SettingsPage.rowOfFocus(focus);
            if(dx<0){focus=row==5?SettingsPage.focusOfRow(4):category;}
            else if(dx>0&&row==4)focus=SettingsPage.focusOfRow(5);
            else if(dy<0&&row>=4)focus=SettingsPage.focusOfRow(3);
            else if(dy!=0)focus=SettingsPage.focusOfRow(Math.max(0,Math.min(4,row+dy)));
            view.invalidate();return true;
        }
        if (dx < 0) {
            focus = category;
            ensureNavVisible();
            view.invalidate();
            return true;
        }
        if (dx > 0) {
            if (category == SettingsPage.CATEGORY_GENERAL
                    && SettingsPage.rowOfFocus(focus) == SettingsPage.HOME_ROW_PHONE_PAD) {
                openPhoneHub();
            }
            return true;
        }
        if (dy == 0) return true;
        int row = SettingsPage.rowOfFocus(focus);
        int next = SettingsPage.movedRow(row, dy, rowCount());
        if (next != row) {
            focus = SettingsPage.focusOfRow(next);
            ensureHomeRowVisible();
            view.invalidate();
        }
        return true;
    }

    private void activate() {
        if (phoneHubOpen) {
            activatePhoneHub();
            return;
        }
        if (srcQrOpen) {
            activateSrcQr();
            return;
        }
        if (srcAddOpen) {
            if (srcAddKeyOpen) pressSrcKey();
            else activateSrcAdd();
            return;
        }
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
            homeScroll = 0f;
            ensureHomeRowVisible();
            view.invalidate();
            return;
        }
        int row = SettingsPage.rowOfFocus(focus);
        if(category==SettingsPage.CATEGORY_SOUND){view.settingsSetSoundCategory(row,!view.settingsSoundCategoryOn(row));return;}
        if(category==SettingsPage.CATEGORY_PLAYERS){playerPanel.activateHome(row);view.invalidate();return;}
        if (category == SettingsPage.CATEGORY_PLUGINS) {
            pluginPopupRow = row;
            pluginPopupFocus = 0;
            view.invalidate();
            return;
        }
        if (category == SettingsPage.CATEGORY_SOURCES) {
            activateSourceRow(SettingsPage.rowOfFocus(focus));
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
            case SettingsPage.HOME_ROW_PHONE_PAD:
                view.settingsTogglePhonePad();
                break;
            case SettingsPage.HOME_ROW_BACKUP:
                backupPanel.show();
                break;
            case SettingsPage.HOME_ROW_STORAGE:
                openStoragePopup();
                break;
            case SettingsPage.HOME_ROW_THEME:
                openThemePopup();
                break;
            default:
                break;
        }
        view.invalidate();
    }

    /* ---------------- 存储与缓存弹窗（v0.5.4.2） ---------------- */

    /* ---------------- 主题弹窗（2026-12-29 多色主题） ---------------- */

    private void openThemePopup() {
        themePopupOriginal = view.settingsThemeId();
        themePopupFocus = Theme.indexOf(themePopupOriginal);
        themeDraft=themePopupFocus;lightDraft=view.lightweightHall();
        themePopupOpen = true;
        view.invalidate();
    }

    /** 取消：把预览中的主色回滚到打开弹窗前的已保存主题。 */
    private void cancelThemePopup() {
        themePopupOpen = false;
        Theme.byId(themePopupOriginal).apply();
        view.invalidate();
    }

    private void commitThemePopup() {
        Theme t = Theme.byIndex(themePopupFocus);
        themePopupOpen = false;
        view.settingsSetTheme(t.id);
        toast("已切换为「" + t.label + "」");
        view.invalidate();
    }

    private void openStoragePopup() {
        storageSizes = StorageCache.summary(context.getFilesDir());
        storagePopupOpen = true;
        storagePopupFocus = 0;
        view.invalidate();
    }

    private void clearStorageCache() {
        long[] before = StorageCache.clearAll(context.getFilesDir());
        AppLibrary library = AppLibrary.get();
        if (library != null) library.artwork().clearMemory();
        storageSizes = StorageCache.summary(context.getFilesDir());
        long freed = StorageCache.total(before);
        toast(freed > 0L ? "已清理 " + StorageCache.format(freed) : SettingsPage.STORAGE_EMPTY_HINT);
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

    /* ---------------- 源管理页（v2 源管理）交互 ---------------- */

    private int activeTabRow() {
        if (srcTab == 2) return SettingsPage.SRC_ROW_TAB_MUSIC;
        return srcTab == 1 ? SettingsPage.SRC_ROW_TAB_LIVE : SettingsPage.SRC_ROW_TAB_MARKET;
    }

    private boolean moveSourceFocus(int dx, int dy) {
        int row = SettingsPage.rowOfFocus(focus);
        if (row <= SettingsPage.SRC_ROW_TAB_MUSIC) {
            if (dx < 0) {
                if (row > SettingsPage.SRC_ROW_TAB_MARKET) {
                    srcTab = row - 1;
                    srcListScroll = 0f;
                    refreshSourceList();
                    focus = SettingsPage.focusOfRow(srcTab);
                } else {
                    focus = category;
                }
            } else if (dx > 0) {
                if (row < SettingsPage.SRC_ROW_TAB_MUSIC) {
                    srcTab = row + 1;
                    srcListScroll = 0f;
                    refreshSourceList();
                    focus = SettingsPage.focusOfRow(srcTab);
                }
            } else if (dy > 0) {
                focus = SettingsPage.focusOfRow(SettingsPage.SRC_ROW_ADD);
            } else if(dy<0&&adaptiveSurface&&companionTv){
                companionHeaderFocus=2;
            }
            view.invalidate();
            return true;
        }
        if (row == SettingsPage.SRC_ROW_ADD) {
            if (dx < 0) focus = category;
            else if (dx > 0) focus = SettingsPage.focusOfRow(SettingsPage.SRC_ROW_REFRESH);
            else if (dy > 0 && !srcEntries.isEmpty()) focus = SettingsPage.focusOfRow(SettingsPage.SRC_ROW_SOURCE_BASE);
            else if (dy < 0) focus = SettingsPage.focusOfRow(activeTabRow());
            view.invalidate();
            return true;
        }
        if (row == SettingsPage.SRC_ROW_REFRESH) {
            if (dx < 0) focus = SettingsPage.focusOfRow(SettingsPage.SRC_ROW_ADD);
            else if (dy > 0) {
                if (!srcEntries.isEmpty()) focus = SettingsPage.focusOfRow(SettingsPage.SRC_ROW_SOURCE_BASE);
            } else if (dy < 0) {
                focus = SettingsPage.focusOfRow(activeTabRow());
            }
            view.invalidate();
            return true;
        }
        int delIdx = srcEntryIndexForDeleteRow(row);
        if (delIdx >= 0) {
            if (dx < 0) {
                focus = SettingsPage.focusOfRow(SettingsPage.SRC_ROW_SOURCE_BASE + delIdx);
            } else if (dy > 0 && delIdx + 1 < srcEntries.size()) {
                focus = SettingsPage.focusOfRow(SettingsPage.SRC_ROW_SOURCE_BASE + delIdx + 1);
            } else if (dy < 0) {
                focus = SettingsPage.focusOfRow(SettingsPage.SRC_ROW_SOURCE_BASE + Math.max(0, delIdx - 1));
            }
            view.invalidate();
            return true;
        }
        int idx = row - SettingsPage.SRC_ROW_SOURCE_BASE;
        if (idx >= 0 && idx < srcEntries.size()) {
            if (dx < 0) {
                focus = category;
            } else if (dx > 0) {
                int delRow = srcDeleteRow(idx);
                if (delRow >= 0) focus = SettingsPage.focusOfRow(delRow);
            } else if (dy > 0) {
                if (idx + 1 < srcEntries.size()) focus = SettingsPage.focusOfRow(SettingsPage.SRC_ROW_SOURCE_BASE + idx + 1);
            } else if (dy < 0) {
                focus = idx == 0 ? SettingsPage.focusOfRow(SettingsPage.SRC_ROW_REFRESH)
                        : SettingsPage.focusOfRow(SettingsPage.SRC_ROW_SOURCE_BASE + idx - 1);
            }
            view.invalidate();
            return true;
        }
        return true;
    }

    private void activateSourceRow(int row) {
        if (row <= SettingsPage.SRC_ROW_TAB_MUSIC) {
            if (row != srcTab) {
                srcTab = row;
                srcListScroll = 0f;
                refreshSourceList();
            }
            view.invalidate();
            return;
        }
        if (row == SettingsPage.SRC_ROW_ADD) {
            openSrcAdd();
            return;
        }
        if (row == SettingsPage.SRC_ROW_REFRESH) {
            refreshSources();
            return;
        }
        SourceStore store = SourceStore.get(context);
        if (store == null) return;
        if (row >= rowCount()) {
            focus = SettingsPage.focusOfRow(SettingsPage.SRC_ROW_REFRESH);
            view.invalidate();
            return;
        }
        int delIdx = srcEntryIndexForDeleteRow(row);
        if (delIdx >= 0) {
            sourceDeleteEntry=srcEntries.get(delIdx);sourceDeleteOpen=true;sourceDeleteFocus=0;
            view.invalidate();return;
        }
        int idx = row - SettingsPage.SRC_ROW_SOURCE_BASE;
        if (idx < 0 || idx >= srcEntries.size()) return;
        SourceStore.Entry e = srcEntries.get(idx);
        if (srcTab == 2) {
            if (!e.enabled) {
                toast("该音乐源已停用");
                return;
            }
            toast("正在载入「" + e.name + "」…");
            MusicHub.browseSource(context, e.url, e.id, e.name);
            return;
        }
        SourceStore.Result r = store.activateRow(currentSourceType(), e.id);
        toast(r.message);
        refreshSourceList();
        view.invalidate();
    }

    private void refreshSources() {
        if (srcTab == 2) {
            MusicHub.stop(context);
            toast("已停止播放");
            view.invalidate();
            return;
        }
        if (srcTab == 1) {
            refreshSourceList();
            toast("已重新载入直播源");
            return;
        }
        checkMiniUpdate();
        refreshSourceList();
        view.invalidate();
    }

    /* ---------------- 源管理弹窗：添加源 / 扫码 / 通用手机入口 ---------------- */

    private void openSrcAdd() {
        srcAddOpen = true;
        srcAddFocus = SRC_ADD_FOCUS_NAME;
        srcAddKeyOpen = false;
        srcAddName = "";
        srcAddUrl = srcTab == 2 ? "" : "https://";
        srcAddValid = false;
        srcAddMessage = srcTab == 2
                ? "填写名称与电台直链 / .m3u / 播客 RSS 后校验"
                : "填写源名称与源地址（HTTPS）后校验";
        view.invalidate();
    }

    private void closeSrcAdd() {
        srcAddOpen = false;
        srcAddKeyOpen = false;
        view.invalidate();
    }

    private void validateSrcAdd() {
        SourceStore store = SourceStore.get(context);
        if (store == null) {
            srcAddValid = false;
            srcAddMessage = "源存储不可用";
            return;
        }
        String url = srcAddUrl.trim();
        if (url.equals("https://") || url.isEmpty()) {
            srcAddValid = false;
            srcAddMessage = "请填写源地址";
            return;
        }
        if (srcAddName.trim().isEmpty()) {
            srcAddValid = false;
            srcAddMessage = "请填写源名称";
            return;
        }
        SourceRules.Result r = store.validate(currentSourceType(), srcAddName, srcAddUrl);
        srcAddValid = r.ok;
        srcAddMessage = r.message;
    }

    private void openSrcKey(boolean url) {
        srcAddKeyOpen = true;
        srcAddKeyUrl = url;
        srcAddKeyFocus = 0;
        if (url && srcTab != 2 && (srcAddUrl == null || srcAddUrl.isEmpty())) srcAddUrl = "https://";
        view.invalidate();
    }

    private void pressSrcKey() {
        if(srcAddKeyFocus==KEY_QR){srcAddKeyOpen=false;openSrcQr();return;}
        String key = SettingsPage.keyLabel(srcAddKeyUrl, srcAddKeyFocus);
        if (SettingsPage.KEY_DONE.equals(key)) {
            srcAddKeyOpen = false;
            srcAddFocus = srcAddKeyUrl ? SRC_ADD_FOCUS_URL : SRC_ADD_FOCUS_NAME;
            validateSrcAdd();
            view.invalidate();
            return;
        }
        if (srcAddKeyUrl) {
            srcAddUrl = SettingsPage.applyKey(srcAddUrl, key, 200);
        } else {
            srcAddName = SettingsPage.applyKey(srcAddName, key, SourceRules.NAME_MAX);
        }
        validateSrcAdd();
        view.invalidate();
    }

    private void activateSrcAdd() {
        switch (srcAddFocus) {
            case SRC_ADD_FOCUS_TABS:
                srcTab = (srcTab + 1) % 3;
                srcListScroll = 0f;
                refreshSourceList();
                validateSrcAdd();
                break;
            case SRC_ADD_FOCUS_NAME:
                openSrcKey(false);
                break;
            case SRC_ADD_FOCUS_URL:
                openSrcKey(true);
                break;
            case SRC_ADD_FOCUS_QR:
                openSrcQr();
                break;
            case SRC_ADD_FOCUS_CANCEL:
                closeSrcAdd();
                break;
            case SRC_ADD_FOCUS_CONFIRM:
                confirmSrcAdd();
                break;
            default:
                break;
        }
        view.invalidate();
    }

    private void confirmSrcAdd() {
        validateSrcAdd();
        SourceStore store = SourceStore.get(context);
        if (store == null || !srcAddValid) {
            toast(srcAddMessage.isEmpty() ? "请先填写并校验源地址" : srcAddMessage);
            return;
        }
        SourceStore.Result r = store.add(currentSourceType(), srcAddName, srcAddUrl);
        toast(r.message);
        if (r.ok) {
            srcAddOpen = false;
            srcAddKeyOpen = false;
            refreshSourceList();
        }
        view.invalidate();
    }

    private boolean moveSrcAdd(int dx, int dy) {
        if (srcAddKeyOpen) {
            if(adaptiveSurface&&companionTv){
                if(srcAddKeyFocus==KEY_QR){if(dx<0)focusItem(SettingsPage.keyCount(srcAddKeyUrl)-1);return true;}
                int right=SettingsPage.moveKey(srcAddKeyUrl,srcAddKeyFocus,1,0);
                if(dx>0&&right==srcAddKeyFocus){focusItem(KEY_QR);return true;}
            }
            int nextKey = SettingsPage.moveKey(srcAddKeyUrl, srcAddKeyFocus, dx, dy);
            if (nextKey != srcAddKeyFocus) focusItem(nextKey);
            return true;
        }
        int next = srcAddFocus;
        if (srcAddFocus == SRC_ADD_FOCUS_TABS) {
            if (dx != 0) {
                srcTab = dx > 0 ? (srcTab + 1) % 3 : (srcTab + 2) % 3;
                srcListScroll = 0f;
                refreshSourceList();
                validateSrcAdd();
                view.invalidate();
                return true;
            }
            if (dy > 0) next = SRC_ADD_FOCUS_NAME;
        } else if (srcAddFocus == SRC_ADD_FOCUS_NAME) {
            if (dy > 0) next = SRC_ADD_FOCUS_URL;
            else if (dy < 0) next = SRC_ADD_FOCUS_TABS;
        } else if (srcAddFocus == SRC_ADD_FOCUS_URL) {
            if (dy > 0) next = SRC_ADD_FOCUS_CONFIRM;
            else if (dy < 0) next = SRC_ADD_FOCUS_NAME;
        } else {
            if (dy < 0) next = SRC_ADD_FOCUS_URL;
            else if (dx != 0) next = Math.max(SRC_ADD_FOCUS_QR, Math.min(SRC_ADD_FOCUS_CONFIRM, srcAddFocus + dx));
        }
        if (next != srcAddFocus) {
            srcAddFocus = next;
            view.invalidate();
        }
        return true;
    }

    private void openSrcQr() {
        srcAddKeyOpen = false;
        srcQrOpen = true;
        srcQrFocus = 0;
        srcQrName = "";
        srcQrUrl = "";
        srcQrMessage = SettingsPage.SRC_QR_WAIT;
        hubQrUrl = "";
        hubQrCode = null;
        view.settingsRequestHubQr(this);
        view.invalidate();
    }

    private void closeSrcQr() {
        srcQrOpen = false;
        view.settingsReleaseHubQr();
        if (srcAddOpen) srcAddFocus = SRC_ADD_FOCUS_QR;
        view.invalidate();
    }

    private void activateSrcQr() {
        if (srcQrFocus == 0) {
            closeSrcQr();
            return;
        }
        if (srcQrName.isEmpty()) {
            toast("请先在手机上添加源");
            return;
        }
        srcQrOpen = false;
        srcAddOpen = false;
        view.settingsReleaseHubQr();
        toast("已添加源「" + srcQrName + "」");
        refreshSourceList();
        view.invalidate();
    }

    private void openPhoneHub() {
        phoneHubOpen = true;
        phoneHubFocus = 0;
        hubQrUrl = "";
        hubQrCode = null;
        view.settingsRequestHubQr(this);
        view.invalidate();
    }

    private void closePhoneHub() {
        phoneHubOpen = false;
        view.settingsReleaseHubQr();
        view.invalidate();
    }

    private void activatePhoneHub() {
        if (phoneHubFocus == 0) {
            closePhoneHub();
            return;
        }
        if(hubQrUrl.isEmpty()){view.settingsRequestHubQr(this);view.invalidate();return;}
        /* 进入手柄：保留当前会话与 token，手机可直接跳到旧手柄页，无需重新扫码 */
        phoneHubOpen = false;
        view.settingsEnterHandheld();
        view.invalidate();
    }

    /** 手机 H5 源配置通道回传（type:hub 原始报文），扫码添加弹窗据此显示回传结果。 */
    public void onHubEvent(String json) {
        if (json == null || !srcQrOpen) return;
        try {
            Map<String, Object> msg = MiniJson.parseObject(json);
            String action = MiniJson.str(msg, "action", "");
            if ("add".equals(action)) {
                String name = MiniJson.str(msg, "name", "");
                if (!name.isEmpty()) {
                    srcQrName = name;
                    srcQrUrl = MiniJson.str(msg, "url", "");
                    srcQrMessage = SettingsPage.SRC_QR_DONE;
                    refreshSourceList();
                    view.invalidate();
                }
            }
        } catch (Exception ignored) {
            /* 非 JSON 报文忽略 */
        }
    }

    @Override public void onHubQr(String hubUrl, QrCode code, String status, boolean connected) {
        hubQrUrl = hubUrl == null ? "" : hubUrl;
        hubQrCode = code;
        hubStatus = status == null ? "" : status;
        hubConnected = connected;
        view.invalidate();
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
                else { if (!center.checkNow()) toast("上一次检查还没结束"); if(plugins!=null)plugins.checkAvailable(); }
                break;
            case SettingsPage.DETAIL_FOCUS_ACTION:
                activateAction(state);
                break;
            case SettingsPage.DETAIL_FOCUS_NOTES:
                openNotesPopup(state);
                break;
            case SettingsPage.DETAIL_FOCUS_CHANNEL:
                channelDraft=center.channel()==UpdateChannel.BETA?1:0;channelFocus=channelDraft;channelPopupOpen=true;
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

    /**
     * 拖动手势 / 滚轮统一入口。
     * 设置首页：两栏各自按需滚动（焦点在左栏滚分类卡、右栏滚行区；源管理页滚源列表），
     * 内容不超出视口时偏移恒为 0 直接返回 false；其它场景滚「查看完整更新说明」弹窗。
     * 2026-12-29：全部不画滚动条，超界只靠焦点跟随 + 底部自然露头提示。
     */
    public boolean scrollBy(float dy) {
        if(backupPanel.open()){companion.scroll(dy);view.invalidate();return true;}
        if(adaptiveSurface){companion.scroll(dy);view.invalidate();return true;}
        if (screen == SettingsPage.SCREEN_HOME && !anyPopupOpen()) {
            if (category == SettingsPage.CATEGORY_SOURCES) {
                ensureSrcRowVisible();
                float max = srcListMaxScroll();
                if (max <= 0f) return false;
                float next = Math.max(0f, Math.min(max, srcListScroll + dy));
                if (next == srcListScroll) return false;
                srcListScroll = next;
                view.invalidate();
                return true;
            }
            if (SettingsPage.isCategoryFocus(focus)) {
                float max = navMaxScroll();
                if (max <= 0f) return false;
                float next = Math.max(0f, Math.min(max, navScroll + dy));
                if (next == navScroll) return false;
                navScroll = next;
                view.invalidate();
                return true;
            }
            float max = homeMaxScroll();
            if (max <= 0f) return false;
            float next = Math.max(0f, Math.min(max, homeScroll + dy));
            if (next == homeScroll) return false;
            homeScroll = next;
            view.invalidate();
            return true;
        }
        return scrollNotes(dy);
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
            if(adaptiveSurface){installPermissionOpen=true;installPermissionFocus=1;view.invalidate();return;}
            toast(SettingsPage.TEXT_INSTALL_NEED_PERMISSION);
            UpdateInstaller.requestPermission(context);
            return;
        }
        if (!UpdateInstaller.install(context, apk)) toast("无法拉起安装界面");
    }

    /* ---------------- 绘制 ---------------- */

    public void draw(Canvas c) {
        if(backupPanel.open()){backupPanel.draw(c,companion,adaptiveSurface?companionW:1280,adaptiveSurface?companionH:720,adaptiveSurface?companionTv:true,companionFocus);return;}
        if(adaptiveSurface||category==SettingsPage.CATEGORY_PLAYERS||playerPanel.open()){drawCompanion(c);return;}
        c.drawColor(UiTokens.Colors.BG_BASE);
        refreshSourceList();
        if (screen == SettingsPage.SCREEN_HOME) drawHome(c);
        else drawUpdateDetail(c);
        /* 0.5.2.7：提示已改由 ArcadeView 全局左下角弱提示绘制，不再画旧底部横条。 */
        if (themePopupOpen) drawThemePopup(c);
        if (appEntryPopupOpen) drawAppEntryPopup(c);
        if (storagePopupOpen) drawStoragePopup(c);
        if (notesPopupOpen) drawNotesPopup(c);
        if (pluginPopupRow >= 0) drawPluginPopup(c);
        if (srcAddOpen) drawSrcAddPopup(c);
        if (srcQrOpen) drawSrcQrPopup(c);
        if (phoneHubOpen) drawPhoneHubPopup(c);
    }


    private void drawHome(Canvas c) {
        textTop(c, SettingsPage.PAGE_HOME_TITLE, HOME_X, HOME_TITLE_TOP, UiTokens.Type.TV_HEADLINE_L, 700);
        line(c, px(HOME_X), px(HOME_LINE_Y), px(HOME_X + UPD_W), UiTokens.Colors.BORDER_OUTLINE, px(2f));

        /* 左栏滚动框架：只在 NAV_Y..PANE_BOTTOM 内绘制；顶部多留 PANE_CLIP_PAD 给焦点环 */
        int navStack = c.save();
        c.clipRect(px(NAV_X - PANE_CLIP_PAD), px(NAV_Y - PANE_CLIP_PAD),
                px(NAV_X + NAV_W + PANE_CLIP_PAD), px(PANE_BOTTOM));
        for (int i = 0; i < SettingsPage.CATEGORY_COUNT; i++) drawNavItem(c, i);
        c.restoreToCount(navStack);

        /* 右栏列头固定不滚（2026-12-29） */
        textTop(c, SettingsPage.categoryTitle(category), ROW_X, ROW_HEAD_TITLE_TOP,
                UiTokens.Type.TV_TITLE_M, 700);
        textTop(c, SettingsPage.paneSub(category), ROW_X, ROW_HEAD_DESC_TOP,
                UiTokens.Type.TV_LABEL_S, 400, UiTokens.Colors.TEXT_TERTIARY);

        /* 右栏滚动框架：行区按视口裁剪，超出部分自然露头 / 可滚；不画滚动条 */
        int rowStack = c.save();
        c.clipRect(px(ROW_X - PANE_CLIP_PAD), px(ROW_Y - PANE_CLIP_PAD),
                px(ROW_X + ROW_W + PANE_CLIP_PAD), px(PANE_BOTTOM));
        if (category == SettingsPage.CATEGORY_SOURCES) {
            drawSourcesPage(c);
        } else {
            for (int row = 0; row < rowCount(); row++) drawSettingRow(c, row);
        }
        c.restoreToCount(rowStack);
    }

    private void drawNavItem(Canvas c, int index) {
        boolean focused = focus == index && screen == SettingsPage.SCREEN_HOME && !anyPopupOpen();
        boolean current = category == index;
        float top = navItemTop(index) - navScroll;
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

    /* ---------------- 源管理页（v2 源管理）绘制 ---------------- */

    private boolean srcFocused(int row) {
        return screen == SettingsPage.SCREEN_HOME && category == SettingsPage.CATEGORY_SOURCES
                && focus == SettingsPage.focusOfRow(row) && !anyPopupOpen();
    }

    private void drawSourcesPage(Canvas c) {
        drawSrcTabs(c);
        drawSrcSummary(c);
        drawSrcList(c);
    }

    private void drawSrcTabs(Canvas c) {
        String[] labels = {SettingsPage.SRC_TAB_MARKET, SettingsPage.SRC_TAB_LIVE, SettingsPage.SRC_TAB_MUSIC};
        float[] widths = {SRC_TAB_W, SRC_TAB_W, SRC_TAB_MUSIC_W};
        float x = ROW_X;
        for (int i = 0; i < 3; i++) {
            float w = widths[i];
            boolean selected = srcTab == i;
            boolean focused = srcFocused(i);
            rect(c, px(x), px(SRC_TAB_Y), px(x + w), px(SRC_TAB_Y + SRC_TAB_H),
                    selected ? UiTokens.Colors.BG_SELECTED : UiTokens.Colors.BG_SURFACE, UiTokens.Shape.PILL);
            strokeRect(c, px(x), px(SRC_TAB_Y), px(x + w), px(SRC_TAB_Y + SRC_TAB_H),
                    selected ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.BORDER_OUTLINE,
                    UiTokens.Shape.PILL, px(selected ? 2f : 1f));
            if (focused) ring(c, px(x), px(SRC_TAB_Y), px(x + w), px(SRC_TAB_Y + SRC_TAB_H), UiTokens.Shape.PILL);
            textCenterInBox(c, labels[i], px(x + w / 2f), px(SRC_TAB_Y), px(SRC_TAB_H), px(26f),
                    selected ? UiTokens.Colors.TEXT_PRIMARY : UiTokens.Colors.TEXT_SECONDARY, selected);
            x += w + SRC_TAB_GAP;
        }
    }

    private void drawSrcSummary(Canvas c) {
        float top = SRC_SUMMARY_TOP;
        rect(c, px(ROW_X), px(top), px(ROW_X + ROW_W), px(top + SRC_SUMMARY_H),
                UiTokens.Colors.BG_SURFACE, UiTokens.Shape.SHEET);
        strokeRect(c, px(ROW_X), px(top), px(ROW_X + ROW_W), px(top + SRC_SUMMARY_H),
                UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.SHEET, px(1f));
        int enabled = 0;
        for (SourceStore.Entry e : srcEntries) {
            if (srcTab == 1 ? (e.enabled && e.isDefault) : e.enabled) enabled++;
        }
        String summary = srcTab == 2 ? SettingsPage.SRC_SUMMARY_MUSIC
                : (srcTab == 1 ? SettingsPage.SRC_SUMMARY_LIVE : SettingsPage.SRC_SUMMARY_MARKET);
        textInBox(c, summary,
                px(ROW_X + 32f), px(top + 16f), px(32f), px(24f), UiTokens.Colors.TEXT_SECONDARY, false);
        textInBox(c, enabled + SettingsPage.SRC_COUNT_SUFFIX, px(ROW_X + 32f), px(top + 48f), px(48f),
                px(40f), UiTokens.Colors.TEXT_PRIMARY, true);

        float bx = ROW_X + ROW_W - SRC_LIST_PAD - SRC_ADD_BTN_W;
        float by = top + (SRC_SUMMARY_H - SRC_ADD_BTN_H) / 2f;
        boolean focused = srcFocused(SettingsPage.SRC_ROW_ADD);
        rect(c, px(bx), px(by), px(bx + SRC_ADD_BTN_W), px(by + SRC_ADD_BTN_H),
                UiTokens.Colors.BG_ELEVATED, UiTokens.Shape.CARD);
        strokeRect(c, px(bx), px(by), px(bx + SRC_ADD_BTN_W), px(by + SRC_ADD_BTN_H),
                focused ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.BORDER_OUTLINE,
                UiTokens.Shape.CARD, px(focused ? 2f : 1f));
        if (focused) ring(c, px(bx), px(by), px(bx + SRC_ADD_BTN_W), px(by + SRC_ADD_BTN_H), UiTokens.Shape.CARD);
        textCenterInBox(c, SettingsPage.SRC_ADD_LABEL, px(bx + SRC_ADD_BTN_W / 2f), px(by), px(SRC_ADD_BTN_H),
                px(24f), UiTokens.Colors.TEXT_PRIMARY, true);
    }

    /** 源列表当前最大滚动量（内容不足一屏为 0）。 */
    private float srcListMaxScroll() {
        int n = srcEntries.size();
        if (n <= 0) return 0f;
        float content = n * SRC_ROW_STEP - SRC_ROW_GAP;
        return Math.max(0f, content - SRC_LIST_INNER_H);
    }

    /** 焦点落在源行（或它的删除按钮）上时，只滚最小距离让它回到可视区。 */
    private void ensureSrcRowVisible() {
        float max = srcListMaxScroll();
        float scroll = Math.max(0f, Math.min(srcListScroll, max));
        int row = SettingsPage.rowOfFocus(focus);
        int viewRow = -1;
        if (row >= SettingsPage.SRC_ROW_SOURCE_BASE) {
            if (row < SettingsPage.SRC_ROW_SOURCE_BASE + srcEntries.size()) {
                viewRow = row - SettingsPage.SRC_ROW_SOURCE_BASE;
            } else {
                int di = srcEntryIndexForDeleteRow(row);
                if (di >= 0) viewRow = di;
            }
        }
        if (viewRow >= 0) {
            float rowTop = viewRow * SRC_ROW_STEP;
            float rowBottom = rowTop + SRC_ROW_H;
            if (rowTop < scroll) scroll = rowTop;
            else if (rowBottom > scroll + SRC_LIST_INNER_H) scroll = rowBottom - SRC_LIST_INNER_H;
        }
        srcListScroll = Math.max(0f, Math.min(scroll, max));
    }

    private void drawSrcList(Canvas c) {
        int n = srcEntries.size();
        float h = SRC_LIST_H;
        float top = SRC_LIST_TOP;
        ensureSrcRowVisible();
        rect(c, px(ROW_X), px(top), px(ROW_X + ROW_W), px(top + h),
                UiTokens.Colors.BG_SURFACE, UiTokens.Shape.SHEET);
        strokeRect(c, px(ROW_X), px(top), px(ROW_X + ROW_W), px(top + h),
                UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.SHEET, px(1f));
        String listTitle = srcTab == 2 ? SettingsPage.SRC_LIST_MUSIC
                : (srcTab == 1 ? SettingsPage.SRC_LIST_LIVE : SettingsPage.SRC_LIST_MARKET);
        textInBox(c, listTitle,
                px(ROW_X + SRC_LIST_PAD), px(top + 24f), px(40f), px(28f), UiTokens.Colors.TEXT_PRIMARY, true);

        float rx = ROW_X + ROW_W - SRC_LIST_PAD - SRC_REFRESH_BTN_W;
        float ry = top + 16f;
        boolean refreshFocused = srcFocused(SettingsPage.SRC_ROW_REFRESH);
        rect(c, px(rx), px(ry), px(rx + SRC_REFRESH_BTN_W), px(ry + SRC_REFRESH_BTN_H),
                UiTokens.Colors.BG_SURFACE_ALT, UiTokens.Shape.BUTTON);
        strokeRect(c, px(rx), px(ry), px(rx + SRC_REFRESH_BTN_W), px(ry + SRC_REFRESH_BTN_H),
                refreshFocused ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.BORDER_OUTLINE,
                UiTokens.Shape.BUTTON, px(refreshFocused ? 2f : 1f));
        if (refreshFocused) ring(c, px(rx), px(ry), px(rx + SRC_REFRESH_BTN_W), px(ry + SRC_REFRESH_BTN_H), UiTokens.Shape.BUTTON);
        textCenterInBox(c, srcTab == 2 ? SettingsPage.SRC_STOP_LABEL : SettingsPage.SRC_REFRESH_ALL,
                px(rx + SRC_REFRESH_BTN_W / 2f), px(ry),
                px(SRC_REFRESH_BTN_H), px(22f), UiTokens.Colors.TEXT_SECONDARY, false);

        if (n == 0) {
            textCenterInBox(c, srcTab == 2 ? SettingsPage.SRC_MUSIC_EMPTY : SettingsPage.SRC_EMPTY,
                    px(ROW_X + ROW_W / 2f),
                    px(top + SRC_LIST_HEAD_H), px(SRC_ROW_H * 2f), px(24f), UiTokens.Colors.TEXT_MUTED, false);
            return;
        }
        float listTop = top + SRC_LIST_HEAD_H;
        c.save();
        c.clipRect(px(ROW_X), px(listTop - 3f), px(ROW_X + ROW_W), px(listTop + SRC_LIST_INNER_H + 3f));
        for (int i = 0; i < n; i++) {
            SourceStore.Entry e = srcEntries.get(i);
            float rowTop = listTop + i * SRC_ROW_STEP - srcListScroll;
            float x = ROW_X + SRC_LIST_PAD;
            float w = ROW_W - SRC_LIST_PAD * 2f;
            boolean focused = srcFocused(SettingsPage.SRC_ROW_SOURCE_BASE + i);
            rect(c, px(x), px(rowTop), px(x + w), px(rowTop + SRC_ROW_H),
                    focused ? UiTokens.Colors.BG_SELECTED : UiTokens.Colors.BG_ELEVATED, UiTokens.Shape.CARD);
            strokeRect(c, px(x), px(rowTop), px(x + w), px(rowTop + SRC_ROW_H),
                    focused ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.BORDER_SUBTLE,
                    UiTokens.Shape.CARD, px(focused ? 2f : 1f));
            if (focused) ring(c, px(x), px(rowTop), px(x + w), px(rowTop + SRC_ROW_H), UiTokens.Shape.CARD);
            textInBox(c, e.name, px(x + 24f), px(rowTop + 12f), px(36f), px(28f),
                    UiTokens.Colors.TEXT_PRIMARY, true);
            textInBox(c, SettingsPage.sourceMeta(currentSourceType(), e.builtin, e.deletable, e.id, srcTab == 1),
                    px(x + 24f), px(rowTop + 48f), px(32f), px(24f), UiTokens.Colors.TEXT_TERTIARY, false);
            String status = srcTab == 2 ? SettingsPage.musicSourceStatus(e.enabled)
                    : (srcTab == 1 ? SettingsPage.liveSourceStatus(e.closable, e.enabled, e.isDefault)
                    : SettingsPage.sourceStatus(e.builtin, e.closable, e.enabled, e.isDefault));
            int statusColor = (srcTab == 1 ? (e.enabled && e.isDefault) : e.enabled)
                    ? UiTokens.Colors.STATUS_SUCCESS : UiTokens.Colors.TEXT_MUTED;
            if (e.deletable) {
                float dw = 104f, dh = 40f;
                float dx = x + w - 24f - dw;
                float dy = rowTop + (SRC_ROW_H - dh) / 2f;
                boolean delFocused = srcFocused(srcDeleteRow(i));
                rect(c, px(dx), px(dy), px(dx + dw), px(dy + dh),
                        delFocused ? UiTokens.Colors.BG_SELECTED : UiTokens.Colors.BG_SURFACE, UiTokens.Shape.PILL);
                strokeRect(c, px(dx), px(dy), px(dx + dw), px(dy + dh),
                        delFocused ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.BORDER_SUBTLE,
                        UiTokens.Shape.PILL, px(delFocused ? 2f : 1f));
                if (delFocused) ring(c, px(dx), px(dy), px(dx + dw), px(dy + dh), UiTokens.Shape.PILL);
                textCenterInBox(c, SettingsPage.SRC_DELETE, px(dx + dw / 2f), px(dy), px(dh), px(22f),
                        delFocused ? UiTokens.Colors.TEXT_PRIMARY : UiTokens.Colors.TEXT_SECONDARY, false);
                textRightInBox(c, status, px(dx - 16f), px(rowTop), px(SRC_ROW_H), px(24f), statusColor, true);
            } else {
                textRightInBox(c, status, px(x + w - 24f), px(rowTop), px(SRC_ROW_H), px(24f), statusColor, true);
            }
        }
        c.restore();
        /* 滚动条：内容超出一屏时右侧显示细竖条（轨道 + 当前视口滑块）。 */
        float max = srcListMaxScroll();
        if (max > 0f) {
            float trackX = ROW_X + ROW_W - 18f, trackW = 6f;
            float trackTop = listTop + 4f, trackH = SRC_LIST_INNER_H - 8f;
            rect(c, px(trackX), px(trackTop), px(trackX + trackW), px(trackTop + trackH),
                    UiTokens.Colors.BG_INSET, UiTokens.Shape.PILL);
            float content = n * SRC_ROW_STEP - SRC_ROW_GAP;
            float thumbH = Math.max(48f, trackH * SRC_LIST_INNER_H / content);
            float thumbTop = trackTop + (trackH - thumbH) * (srcListScroll / max);
            rect(c, px(trackX), px(thumbTop), px(trackX + trackW), px(thumbTop + thumbH),
                    UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.PILL);
        }
    }

    /* ---------------- 源管理弹窗绘制 ---------------- */

    private static final float ADD_POP_X = 380f, ADD_POP_Y = 160f, ADD_POP_W = 1160f, ADD_POP_H = 760f;
    private static final float QR_POP_X = 380f, QR_POP_Y = 170f, QR_POP_W = 1160f, QR_POP_H = 710f;

    private void srcButton(Canvas c, String label, float bx, float by, float bw, float bh,
            boolean primary, boolean cancelStyle, boolean focused) {
        float radius = UiTokens.Shape.CARD;
        rect(c, px(bx), px(by), px(bx + bw), px(by + bh),
                primary ? UiTokens.Colors.BRAND_PRIMARY
                        : (cancelStyle ? UiTokens.Colors.BG_INSET : UiTokens.Colors.BG_SURFACE_ALT), radius);
        if (!primary) {
            strokeRect(c, px(bx), px(by), px(bx + bw), px(by + bh), UiTokens.Colors.BORDER_OUTLINE, radius, px(1f));
        }
        if (focused) {
            if (primary) whiteRing(c, px(bx), px(by), px(bx + bw), px(by + bh), radius);
            else ring(c, px(bx), px(by), px(bx + bw), px(by + bh), radius);
        }
        textCenterInBox(c, label, px(bx + bw / 2f), px(by), px(bh), px(26f),
                primary ? UiTokens.Colors.BG_BASE : UiTokens.Colors.TEXT_PRIMARY, true);
    }

    private void drawQrPaper(Canvas c, float paperLeft, float paperTop, float paperSize,
            float qrSize, String emptyHint) {
        rect(c, px(paperLeft), px(paperTop), px(paperLeft + paperSize), px(paperTop + paperSize),
                UiTokens.Colors.QR_PAPER, UiTokens.Shape.CARD);
        float qx = paperLeft + (paperSize - qrSize) / 2f;
        float qy = paperTop + (paperSize - qrSize) / 2f;
        if (hubQrCode == null) {
            textCenterInBox(c, emptyHint, px(paperLeft + paperSize / 2f), px(paperTop), px(paperSize),
                    px(22f), UiTokens.Colors.TEXT_MUTED, false);
            return;
        }
        int n = hubQrCode.size();
        float cell = px(qrSize) / n;
        paintFill(0xFF0A0C11);
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (hubQrCode.get(x, y)) {
                    c.drawRect(px(qx) + x * cell, px(qy) + y * cell,
                            px(qx) + (x + 1) * cell + 0.6f, px(qy) + (y + 1) * cell + 0.6f, paint);
                }
            }
        }
    }

    private void drawSrcAddPopup(Canvas c) {
        drawOverlay(c);
        float x = ADD_POP_X, y = ADD_POP_Y, w = ADD_POP_W, h = ADD_POP_H;
        rect(c, px(x), px(y), px(x + w), px(y + h), UiTokens.Colors.BG_ELEVATED, UiTokens.Shape.SHEET);
        strokeRect(c, px(x), px(y), px(x + w), px(y + h), UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.SHEET, px(1f));
        textInBox(c, SettingsPage.SRC_ADD_TITLE, px(x + 48f), px(y + 28f), px(56f), px(TEXT_H1),
                UiTokens.Colors.TEXT_PRIMARY, true);
        line(c, px(x + 48f), px(y + 108f), px(x + w - 48f), UiTokens.Colors.BORDER_OUTLINE, px(1f));

        if (srcAddKeyOpen) {
            drawSrcKeyboard(c, x, y, w, h);
            return;
        }

        /* 类型 tab */
        String[] tabLabels = {SettingsPage.SRC_TAB_MARKET, SettingsPage.SRC_TAB_LIVE, SettingsPage.SRC_TAB_MUSIC};
        float[] tabWidths = {200f, 200f, 320f};
        float tx = x + 48f;
        float ty = y + 132f;
        for (int i = 0; i < 3; i++) {
            boolean selected = srcTab == i;
            boolean focused = srcAddFocus == SRC_ADD_FOCUS_TABS && srcTab == i;
            rect(c, px(tx), px(ty), px(tx + tabWidths[i]), px(ty + 56f),
                    selected ? UiTokens.Colors.BG_SELECTED : UiTokens.Colors.BG_SURFACE, UiTokens.Shape.PILL);
            strokeRect(c, px(tx), px(ty), px(tx + tabWidths[i]), px(ty + 56f),
                    selected ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.PILL,
                    px(selected ? 2f : 1f));
            if (focused) ring(c, px(tx), px(ty), px(tx + tabWidths[i]), px(ty + 56f), UiTokens.Shape.PILL);
            textCenterInBox(c, tabLabels[i], px(tx + tabWidths[i] / 2f), px(ty), px(56f), px(24f),
                    selected ? UiTokens.Colors.TEXT_PRIMARY : UiTokens.Colors.TEXT_SECONDARY, selected);
            tx += tabWidths[i] + 16f;
        }

        /* 源名称 */
        textInBox(c, SettingsPage.SRC_ADD_NAME, px(x + 48f), px(y + 212f), px(32f), px(24f),
                UiTokens.Colors.TEXT_SECONDARY, false);
        boolean nameFocus = srcAddFocus == SRC_ADD_FOCUS_NAME;
        float inX = x + 48f, inW = w - 96f;
        rect(c, px(inX), px(y + 244f), px(inX + inW), px(y + 320f), UiTokens.Colors.BG_INPUT, UiTokens.Shape.CARD);
        strokeRect(c, px(inX), px(y + 244f), px(inX + inW), px(y + 320f),
                nameFocus ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.BORDER_SUBTLE,
                UiTokens.Shape.CARD, px(nameFocus ? 2f : 1f));
        if (nameFocus) ring(c, px(inX), px(y + 244f), px(inX + inW), px(y + 320f), UiTokens.Shape.CARD);
        if (srcAddName.isEmpty()) {
            textInBox(c, SettingsPage.SRC_ADD_NAME_HINT, px(inX + 24f), px(y + 244f), px(76f), px(26f),
                    UiTokens.Colors.TEXT_MUTED, false);
        } else {
            textInBox(c, srcAddName, px(inX + 24f), px(y + 244f), px(76f), px(28f),
                    UiTokens.Colors.TEXT_PRIMARY, false);
        }

        /* 源地址 */
        textInBox(c, SettingsPage.SRC_ADD_URL, px(x + 48f), px(y + 340f), px(32f), px(24f),
                UiTokens.Colors.TEXT_SECONDARY, false);
        boolean urlFocus = srcAddFocus == SRC_ADD_FOCUS_URL;
        rect(c, px(inX), px(y + 372f), px(inX + inW), px(y + 456f),
                urlFocus ? UiTokens.Colors.BG_FOCUS : UiTokens.Colors.BG_INPUT, UiTokens.Shape.CARD);
        strokeRect(c, px(inX), px(y + 372f), px(inX + inW), px(y + 456f),
                urlFocus ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.BORDER_SUBTLE,
                UiTokens.Shape.CARD, px(urlFocus ? 3f : 1f));
        if (urlFocus) ring(c, px(inX), px(y + 372f), px(inX + inW), px(y + 456f), UiTokens.Shape.CARD);
        textInBox(c, srcAddUrl.isEmpty() && srcTab == 2 ? SettingsPage.SRC_ADD_URL_HINT : srcAddUrl,
                px(inX + 24f), px(y + 372f), px(84f), px(28f),
                srcAddUrl.isEmpty() ? UiTokens.Colors.TEXT_MUTED : UiTokens.Colors.TEXT_PRIMARY, false);
        float badgeW = 176f, badgeH = 44f;
        float badgeX = inX + inW - 20f - badgeW;
        float badgeY = y + 372f + (84f - badgeH) / 2f;
        rect(c, px(badgeX), px(badgeY), px(badgeX + badgeW), px(badgeY + badgeH),
                UiTokens.Colors.BG_SURFACE_ALT, UiTokens.Shape.CARD);
        strokeRect(c, px(badgeX), px(badgeY), px(badgeX + badgeW), px(badgeY + badgeH),
                UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.CARD, px(1f));
        textCenterInBox(c, SettingsPage.SRC_ADD_IME_BADGE, px(badgeX + badgeW / 2f), px(badgeY), px(badgeH),
                px(20f), UiTokens.Colors.TEXT_TERTIARY, false);

        /* 校验结果 */
        boolean ok = srcAddValid;
        int msgColor = ok ? UiTokens.Colors.STATUS_SUCCESS
                : (srcAddMessage.startsWith("请填写") ? UiTokens.Colors.TEXT_TERTIARY : UiTokens.Colors.STATUS_ERROR);
        textInBox(c, "● " + srcAddMessage, px(x + 48f), px(y + 476f), px(36f), px(24f), msgColor, false);
        textInBox(c, SettingsPage.SRC_RISK, px(x + 48f), px(y + 522f), px(32f), px(22f),
                UiTokens.Colors.TEXT_MUTED, false);

        /* 底部按钮 */
        float by = y + h - 40f - 80f;
        srcButton(c, SettingsPage.SRC_ADD_QR, x + 48f, by, 300f, 80f, false, false,
                srcAddFocus == SRC_ADD_FOCUS_QR);
        srcButton(c, SettingsPage.SRC_ADD_CANCEL, x + w - 48f - 280f - 20f - 200f, by, 200f, 80f, false, true,
                srcAddFocus == SRC_ADD_FOCUS_CANCEL);
        srcButton(c, SettingsPage.SRC_ADD_CONFIRM, x + w - 48f - 280f, by, 280f, 80f, true, false,
                srcAddFocus == SRC_ADD_FOCUS_CONFIRM);
        textInBox(c, "方向键选择 · OK 确认 · Back 关闭", px(x + 48f), px(y + h - 36f), px(28f), px(20f),
                UiTokens.Colors.TEXT_MUTED, false);
    }

    private void drawSrcKeyboard(Canvas c, float x, float y, float w, float h) {
        String[][] rows = SettingsPage.keyRows(srcAddKeyUrl);
        String value = srcAddKeyUrl ? srcAddUrl : srcAddName;
        textInBox(c, srcAddKeyUrl ? "输入源地址" : "输入源名称", px(x + 48f), px(y + 128f), px(40f), px(26f),
                UiTokens.Colors.TEXT_SECONDARY, false);
        rect(c, px(x + 48f), px(y + 172f), px(x + w - 48f), px(y + 256f), UiTokens.Colors.BG_FOCUS, UiTokens.Shape.CARD);
        strokeRect(c, px(x + 48f), px(y + 172f), px(x + w - 48f), px(y + 256f), UiTokens.Colors.BRAND_PRIMARY,
                UiTokens.Shape.CARD, px(3f));
        textInBox(c, value + "▏", px(x + 72f), px(y + 172f), px(84f), px(30f), UiTokens.Colors.TEXT_PRIMARY, false);

        float kx = x + 48f;
        float ky = y + 276f;
        float keyH = 72f, gap = 10f;
        float fullW = w - 96f;
        int index = 0;
        for (int r = 0; r < rows.length; r++) {
            int cols = rows[r].length;
            float keyW = (fullW - (cols - 1) * gap) / cols;
            for (int cidx = 0; cidx < cols; cidx++) {
                String label = rows[r][cidx];
                float bx = kx + cidx * (keyW + gap);
                float by = ky + r * (keyH + gap);
                boolean focused = srcAddKeyFocus == index;
                boolean action = SettingsPage.KEY_DONE.equals(label) || SettingsPage.KEY_DEL.equals(label)
                        || SettingsPage.KEY_CLEAR.equals(label);
                rect(c, px(bx), px(by), px(bx + keyW), px(by + keyH),
                        focused ? UiTokens.Colors.BG_SELECTED : (action ? UiTokens.Colors.BG_SURFACE_ALT : UiTokens.Colors.BG_SURFACE),
                        UiTokens.Shape.CARD);
                strokeRect(c, px(bx), px(by), px(bx + keyW), px(by + keyH),
                        focused ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.BORDER_SUBTLE,
                        UiTokens.Shape.CARD, px(focused ? 2f : 1f));
                if (focused) ring(c, px(bx), px(by), px(bx + keyW), px(by + keyH), UiTokens.Shape.CARD);
                String shown = SettingsPage.KEY_SPACE.equals(label) ? "空格" : label;
                textCenterInBox(c, shown, px(bx + keyW / 2f), px(by), px(keyH), px(24f),
                        focused ? UiTokens.Colors.TEXT_PRIMARY
                                : (action ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.TEXT_SECONDARY), focused);
                index++;
            }
        }
        textInBox(c, "方向键选择 · OK 输入 · Back 收起键盘", px(x + 48f), px(y + h - 36f), px(28f), px(20f),
                UiTokens.Colors.TEXT_MUTED, false);
    }

    private void drawSrcQrPopup(Canvas c) {
        drawOverlay(c);
        float x = QR_POP_X, y = QR_POP_Y, w = QR_POP_W, h = QR_POP_H;
        rect(c, px(x), px(y), px(x + w), px(y + h), UiTokens.Colors.BG_ELEVATED, UiTokens.Shape.SHEET);
        strokeRect(c, px(x), px(y), px(x + w), px(y + h), UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.SHEET, px(1f));

        float paper = 240f;
        drawQrPaper(c, x + 48f, y + 64f, paper, 150f, "准备中…");
        textCenterInBox(c, "用手机扫一扫", px(x + 48f + paper / 2f), px(y + 64f + paper + 12f), px(36f),
                px(24f), UiTokens.Colors.TEXT_PRIMARY, true);
        textCenterInBox(c, "同一张设备码", px(x + 48f + paper / 2f), px(y + 64f + paper + 48f), px(32f),
                px(20f), UiTokens.Colors.TEXT_TERTIARY, false);

        float rx = x + 48f + paper + 40f;
        float rw = x + w - 48f - rx;
        textInBox(c, SettingsPage.SRC_QR_TITLE, px(rx), px(y + 48f), px(44f), px(32f),
                UiTokens.Colors.TEXT_PRIMARY, true);
        textInBox(c, "打开手机浏览器扫码，在源配置页添加后自动回传", px(rx), px(y + 98f), px(32f), px(22f),
                UiTokens.Colors.TEXT_TERTIARY, false);
        rect(c, px(rx), px(y + 140f), px(rx + rw), px(y + 320f), UiTokens.Colors.BG_SURFACE, UiTokens.Shape.CARD);
        strokeRect(c, px(rx), px(y + 140f), px(rx + rw), px(y + 320f), UiTokens.Colors.BORDER_OUTLINE,
                UiTokens.Shape.CARD, px(1f));
        String[] steps = {"① 扫码打开手机通用入口", "② 选择「源配置」→「添加源」", "③ 填好名称与 HTTPS 地址保存，结果自动回传电视"};
        for (int i = 0; i < steps.length; i++) {
            textInBox(c, steps[i], px(rx + 24f), px(y + 160f + i * 48f), px(40f), px(24f),
                    UiTokens.Colors.TEXT_SECONDARY, false);
        }
        textInBox(c, "扫码回传结果", px(rx), px(y + 344f), px(32f), px(22f),
                UiTokens.Colors.TEXT_TERTIARY, false);
        rect(c, px(rx), px(y + 376f), px(rx + rw), px(y + 440f), UiTokens.Colors.BG_INPUT, UiTokens.Shape.CARD);
        strokeRect(c, px(rx), px(y + 376f), px(rx + rw), px(y + 440f), UiTokens.Colors.BORDER_SUBTLE,
                UiTokens.Shape.CARD, px(1f));
        String resultText = srcQrName.isEmpty() ? srcQrMessage : (srcQrName + "  ·  " + srcQrUrl);
        textInBox(c, resultText, px(rx + 20f), px(y + 376f), px(64f), px(22f),
                srcQrName.isEmpty() ? UiTokens.Colors.TEXT_TERTIARY : UiTokens.Colors.TEXT_PRIMARY, false);
        boolean done = !srcQrName.isEmpty();
        String status = done ? SettingsPage.SRC_QR_DONE
                : (hubConnected ? "手机已连接 · 等待回传" : "等待手机扫码连接");
        textInBox(c, "● " + status, px(rx), px(y + 460f), px(36f), px(24f),
                done ? UiTokens.Colors.STATUS_SUCCESS : UiTokens.Colors.TEXT_TERTIARY, false);

        float by = y + h - 40f - 76f;
        srcButton(c, SettingsPage.SRC_ADD_CANCEL, x + w - 48f - 260f - 20f - 220f, by, 220f, 76f, false, true,
                srcQrFocus == 0);
        srcButton(c, SettingsPage.SRC_ADD_CONFIRM, x + w - 48f - 260f, by, 260f, 76f, true, false, srcQrFocus == 1);
    }

    private void drawPhoneHubPopup(Canvas c) {
        drawOverlay(c);
        float x = QR_POP_X, y = QR_POP_Y, w = QR_POP_W, h = QR_POP_H;
        rect(c, px(x), px(y), px(x + w), px(y + h), UiTokens.Colors.BG_ELEVATED, UiTokens.Shape.SHEET);
        strokeRect(c, px(x), px(y), px(x + w), px(y + h), UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.SHEET, px(1f));

        float paper = 240f;
        drawQrPaper(c, x + 48f, y + 64f, paper, 150f, "准备中…");
        textCenterInBox(c, "用手机扫一扫", px(x + 48f + paper / 2f), px(y + 64f + paper + 12f), px(36f),
                px(24f), UiTokens.Colors.TEXT_PRIMARY, true);
        textCenterInBox(c, "同一张设备码", px(x + 48f + paper / 2f), px(y + 64f + paper + 48f), px(32f),
                px(20f), UiTokens.Colors.TEXT_TERTIARY, false);

        float rx = x + 48f + paper + 40f;
        float rw = x + w - 48f - rx;
        textInBox(c, SettingsPage.SRC_HUB_TITLE, px(rx), px(y + 44f), px(52f), px(40f),
                UiTokens.Colors.TEXT_PRIMARY, true);
        textInBox(c, SettingsPage.SRC_HUB_SUB, px(rx), px(y + 98f), px(32f), px(22f),
                UiTokens.Colors.TEXT_TERTIARY, false);
        rect(c, px(rx), px(y + 140f), px(rx + rw), px(y + 320f), UiTokens.Colors.BG_SURFACE, UiTokens.Shape.CARD);
        strokeRect(c, px(rx), px(y + 140f), px(rx + rw), px(y + 320f), UiTokens.Colors.BORDER_OUTLINE,
                UiTokens.Shape.CARD, px(1f));
        String[] steps = {"① 源配置：添加 / 启停 / 删除市场源与直播源", "② 手机手柄：横屏手柄页，按键与摇杆直接注入",
                "③ 调试模式：后续开放按键诊断与日志"};
        for (int i = 0; i < steps.length; i++) {
            textInBox(c, steps[i], px(rx + 24f), px(y + 160f + i * 48f), px(40f), px(24f),
                    UiTokens.Colors.TEXT_SECONDARY, false);
        }
        rect(c, px(rx), px(y + 360f), px(rx + rw), px(y + 424f), UiTokens.Colors.BG_INPUT, UiTokens.Shape.CARD);
        strokeRect(c, px(rx), px(y + 360f), px(rx + rw), px(y + 424f),
                hubConnected ? UiTokens.Colors.STATUS_SUCCESS : UiTokens.Colors.BORDER_SUBTLE,
                UiTokens.Shape.CARD, px(1f));
        String text = hubConnected ? SettingsPage.SRC_HUB_CONNECTED
                : "● " + (hubStatus.isEmpty() ? "等待手机扫码连接" : hubStatus);
        textInBox(c, text, px(rx + 20f), px(y + 360f), px(64f), px(24f),
                hubConnected ? UiTokens.Colors.STATUS_SUCCESS : UiTokens.Colors.TEXT_TERTIARY, false);

        float by = y + h - 40f - 76f;
        srcButton(c, SettingsPage.SRC_HUB_CLOSE, x + w - 48f - 260f - 20f - 220f, by, 220f, 76f, false, true,
                phoneHubFocus == 0);
        srcButton(c, SettingsPage.SRC_HUB_PAD, x + w - 48f - 260f, by, 260f, 76f, true, false, phoneHubFocus == 1);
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

    private String[] companionSettingRow(int row) {
        String title, desc, value;
        int valueColor = UiTokens.Colors.TEXT_SECONDARY;

        if (category == SettingsPage.CATEGORY_SOUND) {
            title=AppSounds.TITLES[row];desc=AppSounds.DESCRIPTIONS[row]+" · 此类应用共用，下次记住";
            value=view.settingsSoundCategoryOn(row)?"开启":"关闭";
        } else if (category == SettingsPage.CATEGORY_PLUGINS) {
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
                    view.settingsAppEntryMode(), Theme.byId(view.settingsThemeId()).label);
            if ((row == SettingsPage.HOME_ROW_SOUND && view.settingsSoundOn())
                    || (row == SettingsPage.HOME_ROW_KEY_DEBUG && view.settingsKeyDebugOn())) {
                valueColor = UiTokens.Colors.STATUS_SUCCESS;
            }
            if (row == SettingsPage.HOME_ROW_STORAGE) {
                long[] sizes = StorageCache.summary(context.getFilesDir());
                storageSizes = sizes;
                value = StorageCache.format(StorageCache.total(sizes));
            }
        }

        return new String[]{title,desc,value};
    }

    private void drawSettingRow(Canvas c, int row) {
        boolean focused = focus == SettingsPage.focusOfRow(row) && screen == SettingsPage.SCREEN_HOME && !anyPopupOpen();
        float top = rowTop(row) - homeScroll, h = currentRowHeight();
        drawRowFrame(c, top, h, focused);

        /* 行高只两档：≤4 行 112（上下留白更大）/ >4 行固定 96（不再随条数压缩） */
        int count = rowCount();
        float titleOffset = count > 4 ? 14f : 22f;
        float descOffset = count > 4 ? 50f : 60f;
        float valueOffset = count > 4 ? 32f : 40f;

        String title, desc, value;
        int valueColor = UiTokens.Colors.TEXT_SECONDARY;

        if (category == SettingsPage.CATEGORY_SOUND) {
            title=AppSounds.TITLES[row];desc=AppSounds.DESCRIPTIONS[row]+" · 此类应用共用，下次记住";
            value=view.settingsSoundCategoryOn(row)?"开启":"关闭";
        } else if (category == SettingsPage.CATEGORY_PLUGINS) {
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
                    view.settingsAppEntryMode(), Theme.byId(view.settingsThemeId()).label);
            if ((row == SettingsPage.HOME_ROW_SOUND && view.settingsSoundOn())
                    || (row == SettingsPage.HOME_ROW_KEY_DEBUG && view.settingsKeyDebugOn())) {
                valueColor = UiTokens.Colors.STATUS_SUCCESS;
            }
            if (row == SettingsPage.HOME_ROW_STORAGE) {
                long[] sizes = StorageCache.summary(context.getFilesDir());
                storageSizes = sizes;
                value = StorageCache.format(StorageCache.total(sizes));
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
        textTop(c, SettingsPage.PAGE_UPDATE_TITLE, UPD_X, UPD_TITLE_TOP, UiTokens.Type.TV_HEADLINE_L, 700);
        textTop(c, SettingsPage.PAGE_UPDATE_DESC, UPD_X, UPD_DESC_TOP, UiTokens.Type.TV_BODY_S,
                400, UiTokens.Colors.TEXT_TERTIARY);
        textRightInBox(c, SettingsPage.PAGE_UPDATE_BACK_HINT, px(1792f), px(UPD_BACK_TOP), px(32f),
                px(TEXT_BODY), UiTokens.Colors.TEXT_MUTED, false);
        line(c, px(UPD_X), px(UPD_LINE_Y), px(UPD_X + UPD_W), UiTokens.Colors.BORDER_OUTLINE, px(1f));

        UpdateState state = center.state();
        boolean hasNotes = SettingsPage.hasDetailNotesButton(state, hasCurrentNotes());
        if (!SettingsPage.focusable(updateFocus, state, hasCurrentNotes())) updateFocus = SettingsPage.DETAIL_FOCUS_CHECK;

        drawCurrentVersionCard(c, state);

        if (SettingsPage.showsRelease(state)) drawNewVersionCard(c, state);
        else drawLatestResultCard(c, state);
        if(plugins!=null)textInBox(c,plugins.checkSummary(),px(168),px(1010),px(20),px(1580),UiTokens.Colors.TEXT_SECONDARY,false);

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

    private void drawStoragePopup(Canvas c) {
        drawOverlay(c);
        float x = 480f, y = 242f, w = 960f, h = 624f;
        rect(c, px(x), px(y), px(x + w), px(y + h), UiTokens.Colors.BG_SURFACE, UiTokens.Shape.SHEET);
        strokeRect(c, px(x), px(y), px(x + w), px(y + h), UiTokens.Colors.BORDER_OUTLINE,
                UiTokens.Shape.SHEET, px(1f));

        textInBox(c, SettingsPage.STORAGE_POPUP_TITLE, px(x + 48f), px(y + 34f), px(42f), px(TEXT_H2),
                UiTokens.Colors.TEXT_PRIMARY, true);
        textInBox(c, SettingsPage.STORAGE_POPUP_DESC, px(x + 48f), px(y + 86f), px(32f),
                px(TEXT_BODY), UiTokens.Colors.TEXT_SECONDARY, false);

        long total = 0L;
        for (int i = 0; i < StorageCache.COUNT; i++) {
            long size = i < storageSizes.length ? storageSizes[i] : 0L;
            total += Math.max(0L, size);
            float rowTop = y + 140f + i * 102f;
            rect(c, px(x + 48f), px(rowTop), px(x + w - 48f), px(rowTop + 88f),
                    UiTokens.Colors.BG_SURFACE_ALT, UiTokens.Shape.CARD);
            strokeRect(c, px(x + 48f), px(rowTop), px(x + w - 48f), px(rowTop + 88f),
                    UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.CARD, px(1f));
            textInBox(c, StorageCache.LABELS[i], px(x + 76f), px(rowTop + 8f), px(38f),
                    px(TEXT_ITEM - 2f), UiTokens.Colors.TEXT_PRIMARY, true);
            textInBox(c, StorageCache.DESCS[i], px(x + 76f), px(rowTop + 46f), px(34f),
                    px(TEXT_BODY), UiTokens.Colors.TEXT_SECONDARY, false);
            textRightInBox(c, StorageCache.format(size), px(x + 48f), px(rowTop), px(88f),
                    px(TEXT_ITEM), UiTokens.Colors.TEXT_PRIMARY, true);
        }
        String totalLine = total > 0L ? SettingsPage.STORAGE_TOTAL_PREFIX + StorageCache.format(total)
                : SettingsPage.STORAGE_EMPTY_HINT;
        textInBox(c, totalLine, px(x + 48f), px(y + 452f), px(32f), px(TEXT_BODY),
                total > 0L ? UiTokens.Colors.TEXT_SECONDARY : UiTokens.Colors.TEXT_MUTED, false);

        String[] labels = {SettingsPage.STORAGE_CLEAR_LABEL, SettingsPage.STORAGE_CLOSE_LABEL};
        for (int i = 0; i < 2; i++) {
            float bx = x + 48f + i * 440f, by = y + 492f, bw = 416f, bh = 84f;
            boolean focused = storagePopupFocus == i;
            boolean primary = i == 0;
            rect(c, px(bx), px(by), px(bx + bw), px(by + bh),
                    primary ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.BG_ELEVATED,
                    UiTokens.Shape.CARD);
            if (focused) {
                if (primary) whiteRing(c, px(bx), px(by), px(bx + bw), px(by + bh), UiTokens.Shape.CARD);
                else ring(c, px(bx), px(by), px(bx + bw), px(by + bh), UiTokens.Shape.CARD);
            } else if (!primary) {
                strokeRect(c, px(bx), px(by), px(bx + bw), px(by + bh),
                        UiTokens.Colors.BORDER_OUTLINE, UiTokens.Shape.CARD, px(1f));
            }
            textCenterInBox(c, labels[i], px(bx + bw / 2f), px(by), px(bh), px(TEXT_ITEM),
                    primary ? UiTokens.Colors.BG_BASE : UiTokens.Colors.TEXT_PRIMARY, true);
        }
        textInBox(c, "方向键 选择 · Enter 确认 · Back 关闭", px(x + 48f), px(y + h - 40f), px(30f),
                px(TEXT_BODY), UiTokens.Colors.TEXT_MUTED, false);
    }

    private void drawThemePopup(Canvas c) {
        drawOverlay(c);
        float x = 480f, y = 220f, w = 960f, h = 740f;
        rect(c, px(x), px(y), px(x + w), px(y + h), UiTokens.Colors.BG_SURFACE, UiTokens.Shape.SHEET);
        strokeRect(c, px(x), px(y), px(x + w), px(y + h), UiTokens.Colors.BORDER_OUTLINE,
                UiTokens.Shape.SHEET, px(1f));

        textInBox(c, SettingsPage.THEME_TITLE, px(x + 48f), px(y + 34f), px(42f), px(TEXT_H2),
                UiTokens.Colors.TEXT_PRIMARY, true);
        textInBox(c, SettingsPage.THEME_POPUP_DESC, px(x + 48f), px(y + 86f), px(32f),
                px(TEXT_BODY), UiTokens.Colors.TEXT_SECONDARY, false);

        for (int i = 0; i < Theme.ALL.length; i++) {
            Theme t = Theme.ALL[i];
            float cy = 360f + i * 100f, cw = 864f, ch = 88f;
            boolean on = themePopupFocus == i;
            rect(c, px(528f), px(cy), px(528f + cw), px(cy + ch),
                    on ? UiTokens.Colors.BG_ELEVATED : UiTokens.Colors.BG_SURFACE_ALT, UiTokens.Shape.CARD);
            strokeRect(c, px(528f), px(cy), px(528f + cw), px(cy + ch),
                    on ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.BORDER_OUTLINE,
                    UiTokens.Shape.CARD, px(on ? 2f : 1f));

            float rcx = 528f + 44f, rcy = cy + ch / 2f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(px(2f));
            paint.setColor(on ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.TEXT_MUTED);
            c.drawCircle(px(rcx), px(rcy), px(14f), paint);
            if (on) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(UiTokens.Colors.BRAND_PRIMARY);
                c.drawCircle(px(rcx), px(rcy), px(14f), paint);
                paint.setColor(UiTokens.Colors.BG_BASE);
                c.drawCircle(px(rcx), px(rcy), px(5f), paint);
            }

            /* 色样：主色 + 成功态（本色即主题实际写入 token 的值） */
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(t.primary);
            c.drawCircle(px(528f + 92f), px(rcy), px(13f), paint);
            paint.setColor(t.success);
            c.drawCircle(px(528f + 128f), px(rcy), px(13f), paint);

            textInBox(c, t.label, px(528f + 156f), px(cy + 22f), px(40f), px(TEXT_ITEM),
                    UiTokens.Colors.TEXT_PRIMARY, true);
            textRightInBox(c, "主色 " + hexColor(t.primary) + " · 成功 " + hexColor(t.success),
                    px(528f + cw - 32f), px(cy + 28f), px(32f), px(TEXT_BODY),
                    UiTokens.Colors.TEXT_SECONDARY, false);
        }
        boolean liteFocus = themePopupFocus == Theme.ALL.length;
        rect(c, px(528), px(760), px(1392), px(848), UiTokens.Colors.BG_SURFACE_ALT, UiTokens.Shape.CARD);
        if (liteFocus) strokeRect(c, px(528), px(760), px(1392), px(848), UiTokens.Colors.TEXT_PRIMARY,
                UiTokens.Shape.CARD, px(3));
        textInBox(c, "轻量模式    " + (view.lightweightHall() ? "已开启" : "已关闭"),
                px(568), px(782), px(40), px(TEXT_ITEM), UiTokens.Colors.TEXT_PRIMARY, true);
        textInBox(c, SettingsPage.THEME_CONFIRM_HINT, px(528f), px(y + h - 62f), px(32f),
                px(TEXT_BODY), UiTokens.Colors.TEXT_MUTED, false);
    }

    private static String hexColor(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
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


    private void companionRow(int id,String title,String detail,String value,boolean enabled,boolean selected){
        companion.row(id,title,detail,value,enabled,selected);
    }
    private String companionKey(){
        if(sourceDeleteOpen)return "delete-source";
        if(phoneHubOpen)return "phone-hub";
        if(srcQrOpen)return "source-qr";
        if(srcAddOpen)return srcAddKeyOpen?"keyboard-"+srcAddKeyUrl:"add-source";
        if(themePopupOpen)return "themes";
        if(appEntryPopupOpen)return "entry";
        if(storagePopupOpen)return "storage";
        if(notesPopupOpen)return "notes-"+notesIsNewVersion;
        if(pluginPopupRow>=0)return "plugin-"+pluginPopupRow;
        return "settings-"+screen+"-"+category+"-"+srcTab;
    }
    private void drawCompanion(Canvas c){
        refreshSourceList();maybePluginToast();
        if(playerPanel.open()){playerPanel.draw(c,companion,companionW,companionH,companionTv,companionFocus);return;}
        if(installPermissionOpen){drawInstallPermission(c);return;}
        if(channelPopupOpen){drawChannelCards(c);return;}
        if(themePopupOpen){drawThemeCards(c);return;}
        if(storagePopupOpen){drawStorageCards(c);return;}
        if(pluginPopupRow>=0){drawPluginCards(c);return;}
        if(phoneHubOpen||srcQrOpen){drawConnectionCards(c);return;}
        if(screen==SettingsPage.SCREEN_UPDATE&&!anyPopupOpen()){drawUpdateCards(c);return;}
        if(companionTv&&srcAddOpen&&!srcAddKeyOpen&&!srcQrOpen){drawCompanionSourceForm(c);return;}
        boolean popup=anyPopupOpen(),qr=phoneHubOpen||srcQrOpen;
        boolean navigation=screen==SettingsPage.SCREEN_HOME&&!popup;
        companion.begin(companionKey(),companionW,companionH,companionTv,navigation||qr);
        String title="设置",subtitle=navigation?SettingsPage.categoryTitle(category):"";
        if(navigation){
            for(int i=0;i<SettingsPage.CATEGORY_COUNT;i++)companion.nav.add(new tv.wanban.core.ui.CompanionSurface.Row(i,SettingsPage.categoryTitle(i),"","",true,category==i));
            if(category==SettingsPage.CATEGORY_SOURCES){
                String summary=srcTab==1?"仅默认直播源生效，其他为备选":srcTab==2?"已配置的音乐源":"已启用源合并展示，选择源可切换启用与默认状态";
                subtitle="源管理 · "+(srcTab==0?"市场源":srcTab==1?"直播源":"音乐源");
                boolean removable=false;for(SourceStore.Entry entry:srcEntries)if(entry.deletable)removable=true;
                companion.sourcePage(summary,removable);
                for(int i=0;i<3;i++)companion.place(SettingsPage.focusOfRow(i),i==0?"市场源":i==1?"直播源":"音乐源",srcTab==i,companion.sourceTab(i));
                companion.place(SettingsPage.focusOfRow(SettingsPage.SRC_ROW_ADD),"添加源",false,companion.sourceAction(0));
                companion.place(SettingsPage.focusOfRow(SettingsPage.SRC_ROW_REFRESH),srcTab==2?"停止播放":"刷新全部",false,companion.sourceAction(1));
                int row=SettingsPage.rowOfFocus(focus),deleteIndex=srcEntryIndexForDeleteRow(row);
                if(deleteIndex>=0)selectedSourceIndex=deleteIndex;
                else if(row>=SettingsPage.SRC_ROW_SOURCE_BASE&&row<SettingsPage.SRC_ROW_SOURCE_BASE+srcEntries.size())selectedSourceIndex=row-SettingsPage.SRC_ROW_SOURCE_BASE;
                selectedSourceIndex=Math.max(0,Math.min(Math.max(0,srcEntries.size()-1),selectedSourceIndex));
                for(int i=0;i<srcEntries.size();i++){
                    SourceStore.Entry e=srcEntries.get(i);
                    String meta=tv.wanban.service.music.MusicPresets.isPreset(e.url)?"内置电台 · 分类歌单"
                            :e.builtin?e.closable?"内置源 · 可关闭":"内置集成 · 随应用提供":e.url;
                    String status=srcTab==2?SettingsPage.musicSourceStatus(e.enabled):srcTab==1?SettingsPage.liveSourceStatus(e.closable,e.enabled,e.isDefault)
                            :SettingsPage.sourceStatus(e.builtin,e.closable,e.enabled,e.isDefault);
                    if(!e.closable)status="已启用 · 固定";
                    companionRow(SettingsPage.focusOfRow(SettingsPage.SRC_ROW_SOURCE_BASE+i),e.name,meta,status,true,deleteIndex==i);
                    if(e.deletable&&i==selectedSourceIndex)companion.place(SettingsPage.focusOfRow(srcDeleteRow(i)),"删除此源",false,companion.sourceDelete());
                }
                if(srcEntries.isEmpty())companionRow(-1,"没有可用源","添加源后刷新即可浏览","",false,false);

            }else if(category==SettingsPage.CATEGORY_PLAYERS){playerPanel.placeHome(companion,companionTv);}
            else for(int i=0;i<rowCount();i++){
                String[] data=companionSettingRow(i);
                companionRow(SettingsPage.focusOfRow(i),data[0],data[1],data[2],true,false);
            }
        }else if(sourceDeleteOpen){
            title="移除源？";subtitle=sourceDeleteEntry==null?"":sourceDeleteEntry.name;
            companion.row(0,"取消","");companion.row(1,"确认移除", "");
        }else if(qr){
            title=srcQrOpen?"手机添加源":"连接手机";subtitle=hubStatus.isEmpty()?"正在准备连接…":hubStatus;
            companion.row(0,srcQrOpen?"返回添加源":"关闭","");
            companion.row(1,srcQrOpen?"完成":"进入手机手柄",hubConnected?"已连接":"等待连接");
            companionRow(-1,"手机与电视连接同一局域网","扫描左侧动态二维码","",false,false);
            if(srcQrOpen&&!srcQrMessage.isEmpty())companionRow(-1,srcQrMessage,srcQrName,"",false,false);
        }else if(srcAddOpen){
            title=srcAddKeyOpen?(srcAddKeyUrl?"输入源地址":"输入源名称"):"添加源";
            subtitle=srcAddKeyOpen?"":srcAddMessage;
            if(!srcAddKeyOpen){
                companion.row(SRC_ADD_FOCUS_TABS,"源类型",srcTab==0?"市场":srcTab==1?"直播":"音乐");
                companion.row(SRC_ADD_FOCUS_NAME,"名称",srcAddName.isEmpty()?"点击输入":srcAddName);
                companion.row(SRC_ADD_FOCUS_URL,"地址",srcAddUrl.isEmpty()?"点击输入":srcAddUrl);
                companion.row(SRC_ADD_FOCUS_QR,"手机扫码添加", "›");
                companion.row(SRC_ADD_FOCUS_CANCEL,"取消", "");
                companion.row(SRC_ADD_FOCUS_CONFIRM,srcAddValid?"校验通过 · 添加":"校验并添加", "");
            }
        }else if(themePopupOpen){
            title="主题";subtitle="方向键预览 · 确认保存 · 返回取消";
            for(int i=0;i<Theme.ALL.length;i++)companionRow(i,Theme.ALL[i].label,"","",true,Theme.ALL[i].id.equals(view.settingsThemeId()));
            companion.row(Theme.ALL.length,"轻量模式",view.lightweightHall()?"开启":"关闭");
        }else if(appEntryPopupOpen){
            title=SettingsPage.APP_ENTRY_TITLE;
            for(int i=0;i<DetailPage.ENTRY_COUNT;i++)companionRow(i,DetailPage.ENTRY_LABELS[i],DetailPage.ENTRY_DESCS[i],"",true,i==view.settingsAppEntryMode());
        }else if(storagePopupOpen){
            title=SettingsPage.STORAGE_TITLE;subtitle=SettingsPage.STORAGE_POPUP_DESC;
            companion.row(0,"清理缓存",StorageCache.format(StorageCache.total(storageSizes)));companion.row(1,"关闭","");
            for(int i=0;i<StorageCache.COUNT;i++)companionRow(-1,StorageCache.LABELS[i],StorageCache.DESCS[i],StorageCache.format(storageSizes[i]),false,false);
        }else if(notesPopupOpen){
            title="更新说明";ReleaseInfo info=notesRelease();subtitle=info==null?"":info.versionLabel();
            Box b=panelBox(810.667f,560);companion.modal(b);companion.document();
            companion.bodyArea(b.x+32,b.y+(companionTv?136:112),b.w-64,b.y+b.h-(companionTv?112:84),companionTv?32:27);
            companion.place(0,"关闭",false,new Box(b.x+b.w-(companionTv?232:174),b.y+b.h-80,companionTv?200:142,48));
            if(info!=null){
                if(!info.noteLines.isEmpty())for(ReleaseInfo.NoteLine line:info.noteLines)companion.documentParagraph(line.text,line.header);
                else for(String note:info.notes)companion.documentParagraph(note,false);
            }
        }else if(pluginPopupRow>=0){
            title=SettingsPage.pluginRowTitle(pluginPopupRow);subtitle=pluginStatusLine(pluginPopupRow);
            companionRow(-1,pluginDetailLine(pluginPopupRow),SettingsPage.pluginRowDesc(pluginPopupRow),"",false,false);
            boolean core=pluginPopupRow==SettingsPage.PLUGIN_ROW_CORE,layout=pluginPopupRow==SettingsPage.PLUGIN_ROW_LAYOUT;
            boolean update=plugins!=null&&(layout?PluginIndex.newer(plugins.layoutLatestVersion(),plugins.layoutVersion()):PluginIndex.newer(plugins.latestVersion(),plugins.currentVersion()));
            companionRow(0,core?"暂未开放":update?"下载更新":"检查更新","","",!core,false);
            if(!core)companion.row(1,layout?"恢复内置布局":"恢复内置手柄页", "");
        }else{
            title="玩伴 · 版本与更新";UpdateState state=center.state();subtitle="当前宿主 v"+BuildConfig.VERSION_NAME+" · "+SettingsPage.statusLine(state,center.lastCheckText());
            if(!SettingsPage.focusable(updateFocus,state,hasCurrentNotes()))updateFocus=SettingsPage.DETAIL_FOCUS_CHECK;
            companionRow(SettingsPage.DETAIL_FOCUS_CHECK,state.phase==UpdatePhase.CHECKING?"检查中…":"检查更新",state.detail,"",state.phase!=UpdatePhase.CHECKING,false);
            if(SettingsPage.focusable(SettingsPage.DETAIL_FOCUS_ACTION,state,hasCurrentNotes())){
                String label=SettingsPage.detailActionLabel(state);
                if(state.phase==UpdatePhase.READY&&UpdateInstaller.needsPermission(context))label="允许安装更新";
                companion.row(SettingsPage.DETAIL_FOCUS_ACTION,label,state.phase==UpdatePhase.DOWNLOADING?state.percent()+"%":state.versionLabel());
            }
            if(SettingsPage.focusable(SettingsPage.DETAIL_FOCUS_NOTES,state,hasCurrentNotes()))companion.row(SettingsPage.DETAIL_FOCUS_NOTES,"宿主更新说明", "›");
            companion.row(SettingsPage.DETAIL_FOCUS_CHANNEL,"更新通道",center.channel().label());
            if(state.phase==UpdatePhase.DOWNLOADING)companionRow(-1,state.progressText(),state.remainingText(),"",false,false);
        }
        if(srcAddOpen&&srcAddKeyOpen&&companionTv)companion.place(KEY_QR,"手机扫码输入",false,new Box(companionW-272,520,224,48));
        companion.draw(c,title,subtitle,itemFocus(),companionFocus);
        if(navigation&&category==SettingsPage.CATEGORY_PLAYERS)playerPanel.decorateHome(c,companion,companionTv);
        if(srcAddOpen&&srcAddKeyOpen){
            Box input=new Box(companion.layout.margin,companionTv?134:66,companionW-2*companion.layout.margin,companionTv?58:48);
            companion.fill(c,input.x,input.y,input.w,input.h,0xff344757);
            String value=srcAddKeyUrl?srcAddUrl:srcAddName;
            companion.text(c,(value.length()>80?"…"+value.substring(value.length()-80):value)+"▏",input.x+16,input.y+input.h*.66f,companionTv?23:16,UiTokens.Colors.TEXT_PRIMARY,input.w-32,false);
            companion.keyboard(c,SettingsPage.keyRows(srcAddKeyUrl),srcAddKeyFocus,companionFocus,companionTv?Math.min(724,companionW-400):companion.layout.rightWidth);
        }
        if(qr){
            tv.wanban.core.ui.CompanionLayout l=companion.layout;
            float size=Math.min(l.leftWidth,Math.min(l.bottom-l.top,companionTv?230:180));
            companion.qr(c,hubQrCode,"正在准备…",l.margin,l.top,size);
        }
    }

    private Box panelBox(float maxW,float maxH){float w=Math.min(companionW-40,maxW),h=Math.min(companionH-32,maxH);return new Box((companionW-w)/2,(companionH-h)/2,w,h);}
    private void panelBegin(String key,Box panel){companion.begin(key,companionW,companionH,companionTv,false);companion.modal(panel);}
    private void panelText(Canvas c,String text,float x,float y,float size,float width,boolean bold){companion.text(c,text,x,y,size,UiTokens.Colors.TEXT_PRIMARY,width,bold);}
    private void drawUpdateCards(Canvas c){
        companion.begin("update-cards",companionW,companionH,companionTv,false);
        UpdateState state=center.state();boolean tv=companionTv;
        float m=companion.layout.margin,gap=tv?32:16,top=tv?145.333f:100,cardH=Math.max(156,Math.min(tv?382:230,companionH-top-(tv?190:112)));
        float leftW=(companionW-2*m-gap)*.38f,rightX=m+leftW+gap,rightW=companionW-m-rightX,pad=tv?26:16;
        companion.plate(new Box(m,top,leftW,cardH));companion.plate(new Box(rightX,top,rightW,cardH));
        float by=top+cardH-(tv?76:60),bw=Math.min(tv?198:145,leftW-2*pad);
        companion.place(SettingsPage.DETAIL_FOCUS_CHECK,state.phase==UpdatePhase.CHECKING?"检查中…":"检查更新","","",state.phase!=UpdatePhase.CHECKING,false,new Box(m+pad,by,bw,48));
        if(SettingsPage.focusable(SettingsPage.DETAIL_FOCUS_ACTION,state,hasCurrentNotes())){
            String label=state.phase==UpdatePhase.READY&&UpdateInstaller.needsPermission(context)?"允许安装更新":SettingsPage.detailActionLabel(state);
            companion.place(SettingsPage.DETAIL_FOCUS_ACTION,label,false,new Box(rightX+pad,by,Math.min(tv?198:145,(rightW-3*pad)/2),48));
        }
        if(SettingsPage.focusable(SettingsPage.DETAIL_FOCUS_NOTES,state,hasCurrentNotes()))companion.place(SettingsPage.DETAIL_FOCUS_NOTES,"更新说明",false,new Box(rightX+rightW-pad-Math.min(tv?198:126,(rightW-3*pad)/2),by,Math.min(tv?198:126,(rightW-3*pad)/2),48));
        companion.place(SettingsPage.DETAIL_FOCUS_CHANNEL,"更新通道","",center.channel().label()+"  ›",true,false,new Box(m,top+cardH+(tv?27:14),companionW-2*m,48));
        companion.draw(c,"版本更新","",updateFocus,companionFocus);
        if(plugins!=null)panelText(c,plugins.checkSummary(),m,top+cardH+(tv?115:76),tv?17:11,companionW-2*m,false);
        panelText(c,"当前安装",m+pad,top+pad+16,tv?19:14,leftW-2*pad,false);
        panelText(c,"玩伴",m+pad,top+(tv?94:68),tv?30:22,leftW-2*pad,true);
        panelText(c,"v"+BuildConfig.VERSION_NAME,m+pad,top+(tv?138:100),tv?25:17,leftW-2*pad,false);
        if(tv)panelText(c,"Beta 测试版",m+pad,top+182,18,leftW-2*pad,false);
        panelText(c,state.release==null?"更新状态":"新版本",rightX+pad,top+pad+16,tv?19:14,rightW-2*pad,false);
        panelText(c,state.release==null?SettingsPage.statusLine(state,center.lastCheckText()):state.versionLabel(),rightX+pad,top+(tv?96:68),tv?30:22,rightW-2*pad,true);
        ReleaseInfo shown=state.release!=null?state.release:center.currentVersionRelease();
        if(shown!=null){
            float noteY=top+(tv?146:98),step=tv?29:19;
            int i=0;for(String note:shown.previewNotes()){
                if(i>=2||noteY+i*step>by-(tv?70:12))break;
                panelText(c,note,rightX+pad,noteY+i++*step,tv?19:13,rightW-2*pad,false);
            }
        }
        if(state.phase==UpdatePhase.DOWNLOADING){
            float y=by-(tv?68:26);panelText(c,state.progressText()+" · "+state.percent()+"%",rightX+pad,y,tv?19:13,rightW-2*pad,false);
            companion.progress(c,rightX+pad,y+18,rightW-2*pad,state.percent()/100f);
        }else if(tv){
            String detail=state.phase==UpdatePhase.FAILED?state.detail:state.phase==UpdatePhase.READY&&UpdateInstaller.needsPermission(context)?"允许玩伴安装应用后，返回此页继续安装":state.release!=null?state.sizeText():"通道："+center.channel().label();
            panelText(c,detail,rightX+pad,by-40,18,rightW-2*pad,false);
        }
    }
    private void drawInstallPermission(Canvas c){
        Box b=panelBox(820,400);panelBegin("install-permission",b);float pad=28;
        companion.place(0,"稍后",false,new Box(b.x+pad,b.y+b.h-74,150,48));
        companion.place(1,"前往系统授权",false,new Box(b.x+b.w-pad-220,b.y+b.h-74,220,48));
        companion.draw(c,"允许安装更新","",installPermissionFocus,companionFocus);
        panelText(c,"更新包已准备好，需要先允许玩伴安装应用",b.x+pad,b.y+116,companionTv?25:18,b.w-2*pad,true);
        panelText(c,"在系统页面开启安装授权，再返回这里继续安装",b.x+pad,b.y+170,companionTv?20:15,b.w-2*pad,false);
        panelText(c,"现有版本和下载好的更新包都会保留",b.x+pad,b.y+218,companionTv?18:13,b.w-2*pad,false);
    }
    private void drawChannelCards(Canvas c){
        Box b=panelBox(760,440);panelBegin("update-channel",b);float pad=28,w=b.w-56;
        companion.place(0,"仅正式版","仅接收经过验收的正式版本","",true,channelDraft==0,new Box(b.x+pad,b.y+90,w,72));
        companion.place(1,"正式版 + Beta","同时接收测试版本，便于提前体验","",true,channelDraft==1,new Box(b.x+pad,b.y+178,w,72));
        companion.place(2,"取消",false,new Box(b.x+pad,b.y+b.h-72,150,48));
        companion.place(3,"确认保存",false,new Box(b.x+b.w-pad-180,b.y+b.h-72,180,48));
        companion.draw(c,"更新通道","",channelFocus,companionFocus);
    }
    private void drawThemeCards(Canvas c){
        Box b=panelBox(1080,580);panelBegin("theme-cards",b);float pad=28,gap=16,cw=(b.w-2*pad-3*gap)/4,ch=companionTv?184:90;
        for(int i=0;i<4;i++)companion.place(i,"","","",true,i==themeDraft,new Box(b.x+pad+i*(cw+gap),b.y+90,cw,ch));
        float modeY=b.y+90+ch+(companionTv?40:22);
        companion.place(4,"标准动效",false,new Box(b.x+pad,modeY,Math.min(210,(b.w-3*pad)/2),48));
        companion.place(5,"轻量模式",false,new Box(b.x+pad+Math.min(210,(b.w-3*pad)/2)+16,modeY,Math.min(210,(b.w-3*pad)/2),48));
        companion.place(6,"取消",false,new Box(b.x+pad,b.y+b.h-72,132,48));
        companion.place(7,"保存",false,new Box(b.x+b.w-pad-160,b.y+b.h-72,160,48));
        companion.draw(c,"主题与动效","",themePopupFocus,companionFocus);
        for(int i=0;i<4;i++){
            float x=b.x+pad+i*(cw+gap)+12,y=b.y+106;
            panelText(c,Theme.ALL[i].label+(Theme.ALL[i].id.equals(themePopupOriginal)?" · 使用中":""),x,b.y+90+ch-16,companionTv?18:13,cw-24,i==themeDraft);
            companion.fill(c,x,y,cw-24,ch-66,Theme.ALL[i].bgSelected);
            companion.fill(c,x+10,y+12,cw-44,8,Theme.ALL[i].primary);
            for(int j=0;j<3;j++)companion.fill(c,x+10+j*(cw-44)/3,y+38,(cw-56)/3,Math.max(12,ch-122),Theme.ALL[i].bgFocus);
        }
        panelText(c,lightDraft?"已选：轻量模式":"已选：标准动效",b.x+pad,modeY-12,companionTv?18:13,b.w-2*pad,false);
    }
    private void drawStorageCards(Canvas c){
        Box b=panelBox(940,584);panelBegin("storage-cards",b);float pad=28;
        companion.place(0,"清理缓存",false,new Box(b.x+pad,b.y+b.h-74,180,48));
        companion.place(1,"关闭",false,new Box(b.x+b.w-pad-150,b.y+b.h-74,150,48));
        companion.draw(c,SettingsPage.STORAGE_TITLE,"",storagePopupFocus,companionFocus);
        panelText(c,StorageCache.format(StorageCache.total(storageSizes))+" 可清理",b.x+pad,b.y+(companionTv?106:90),companionTv?34:24,b.w-2*pad,true);
        float y=b.y+(companionTv?136:112),step=companionTv?66:38;
        for(int i=0;i<StorageCache.COUNT;i++){
            companion.fill(c,b.x+pad,y+i*step,b.w-2*pad,step-6,0xff2d3d4c);
            panelText(c,StorageCache.LABELS[i],b.x+pad+16,y+i*step+step*.6f,companionTv?19:14,b.w*.5f,false);
            if(companionTv)companion.text(c,StorageCache.DESCS[i],b.x+pad+220,y+i*step+step*.6f,16,UiTokens.Colors.TEXT_SECONDARY,b.w-500,false);
            panelText(c,StorageCache.format(storageSizes[i]),b.x+b.w-180,y+i*step+step*.6f,companionTv?19:14,140,false);
        }
        panelText(c,"保留已安装内容、存档和源配置",b.x+pad,b.y+b.h-92,companionTv?17:12,b.w-2*pad,false);
    }
    private void drawPluginCards(Canvas c){
        Box b=panelBox(940,500);panelBegin("plugin-cards-"+pluginPopupRow,b);float pad=28,gap=20,cw=(b.w-2*pad-gap)/2;
        boolean core=pluginPopupRow==SettingsPage.PLUGIN_ROW_CORE,layout=pluginPopupRow==SettingsPage.PLUGIN_ROW_LAYOUT;
        boolean busy=plugins!=null&&(layout?plugins.layoutIsDownloading():plugins.isDownloading());
        boolean update=plugins!=null&&(layout?PluginIndex.newer(plugins.layoutLatestVersion(),plugins.layoutVersion()):PluginIndex.newer(plugins.latestVersion(),plugins.currentVersion()));
        String current=plugins==null?"不可用":layout?plugins.layoutVersion():plugins.currentVersion();
        String latest=plugins==null?"":layout?plugins.layoutLatestVersion():plugins.latestVersion();
        companion.plate(new Box(b.x+pad,b.y+94,cw,Math.max(92,b.h-256)));companion.plate(new Box(b.x+pad+cw+gap,b.y+94,cw,Math.max(92,b.h-256)));
        companion.place(0,core?"暂未开放":busy?"下载中…":update?"下载更新":"检查更新","","",!core&&!busy,false,new Box(b.x+pad,b.y+b.h-74,Math.min(210,cw),48));
        if(!core)companion.place(1,layout?"恢复内置布局":"恢复内置手柄页","","",!busy,false,new Box(b.x+b.w-pad-Math.min(210,cw),b.y+b.h-74,Math.min(210,cw),48));
        companion.place(2,"关闭",false,new Box(b.x+b.w-pad-72,b.y+18,72,48));
        companion.draw(c,SettingsPage.pluginRowTitle(pluginPopupRow),"",pluginPopupFocus,companionFocus);
        panelText(c,"当前版本",b.x+pad+18,b.y+130,18,cw-36,false);
        panelText(c,core?"随宿主提供":"v"+current,b.x+pad+18,b.y+174,24,cw-36,true);
        panelText(c,"线上版本",b.x+pad+cw+gap+18,b.y+130,18,cw-36,false);
        panelText(c,core?"暂未开放":latest==null||latest.isEmpty()?"待检查":"v"+latest,b.x+pad+cw+gap+18,b.y+174,24,cw-36,true);
        panelText(c,pluginDetailLine(pluginPopupRow),b.x+pad,b.y+b.h-124,companionTv?18:13,b.w-2*pad,false);
        if(busy)companion.progress(c,b.x+pad,b.y+b.h-100,b.w-2*pad,(layout?plugins.layoutPercent():plugins.percent())/100f);
    }
    private void drawConnectionCards(Canvas c){
        Box b=panelBox(980,520);panelBegin(srcQrOpen?"source-qr-cards":"connection-cards",b);
        float pad=28,size=Math.min(companionTv?220:154,b.h-140),rx=b.x+pad+size+32,rw=b.x+b.w-pad-rx;
        companion.place(0,srcQrOpen?"返回添加源":"关闭",false,new Box(rx,b.y+b.h-74,Math.min(176,(rw-16)/2),48));
        companion.place(1,srcQrOpen?"完成":hubQrUrl.isEmpty()?"重新连接":"进入手机手柄",false,new Box(rx+rw-Math.min(190,(rw-16)/2),b.y+b.h-74,Math.min(190,(rw-16)/2),48));
        companion.draw(c,srcQrOpen?"手机添加源":"连接手机","",itemFocus(),companionFocus);
        companion.qr(c,hubQrCode,"正在准备…",b.x+pad,b.y+90,size);
        String status=srcQrOpen&&!srcQrName.isEmpty()?"已接收 · "+srcQrName:hubConnected?"手机已连接":hubQrCode!=null?"等待手机扫码连接":hubStatus.isEmpty()?"正在准备连接…":hubStatus;
        panelText(c,status,rx,b.y+126,companionTv?28:20,rw,true);
        panelText(c,"手机和电视连接同一局域网",rx,b.y+176,companionTv?19:14,rw,false);
        if(companionTv)panelText(c,srcQrOpen?"扫码打开源配置，保存后自动回传":"扫码打开通用入口，可进入游戏手柄",rx,b.y+216,18,rw,false);
        panelText(c,hubQrUrl,rx,b.y+b.h-114,companionTv?18:12,rw,false);
    }

    private void drawCompanionSourceForm(Canvas c){
        companion.begin("source-form-"+srcTab,companionW,companionH,true,false);
        tv.wanban.core.ui.SourceFormLayout f=new tv.wanban.core.ui.SourceFormLayout(companionW,companionH);
        companion.modal(f.panel);
        String[] labels={"市场源","直播源","音乐源"};
        for(int i=0;i<3;i++)companion.place(FORM_TAB+i,labels[i],srcTab==i,f.tabs[i]);
        companion.place(SRC_ADD_FOCUS_NAME,srcAddName.isEmpty()?"点击输入源名称":srcAddName,false,f.name);
        companion.place(SRC_ADD_FOCUS_URL,srcAddUrl.isEmpty()?"点击输入源地址":srcAddUrl,false,f.url);
        companion.place(SRC_ADD_FOCUS_QR,"扫码输入",false,f.qr);
        companion.place(SRC_ADD_FOCUS_CANCEL,"取消",false,f.cancel);
        companion.place(SRC_ADD_FOCUS_CONFIRM,"确认添加",false,f.confirm);
        companion.draw(c,"添加源","",itemFocus(),companionFocus);
        companion.text(c,"源名称",f.name.x,f.name.y-12,18,UiTokens.Colors.TEXT_SECONDARY,f.name.w,false);
        companion.text(c,"源地址",f.url.x,f.url.y-12,18,UiTokens.Colors.TEXT_SECONDARY,f.url.w,false);
        companion.text(c,srcAddMessage,f.url.x,f.url.y+f.url.h+34,17,
                srcAddValid?UiTokens.Colors.STATUS_SUCCESS:UiTokens.Colors.TEXT_SECONDARY,f.url.w,false);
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
