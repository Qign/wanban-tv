package tv.wanban.core.hall;

import static tv.wanban.core.ui.UiTokens.*;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Picture;
import android.graphics.Typeface;
import android.os.Build;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.KeyCharacterMap;
import android.hardware.input.InputManager;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import android.view.WindowInsets;

import java.util.ArrayList;
import tv.wanban.arcade.MainActivity;
import tv.wanban.arcade.LiveProbeActivity;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.InputActions;
import tv.wanban.sdk.InputEvent;
import tv.wanban.sdk.InputSpec;
import tv.wanban.core.input.ArcadeInput;
import tv.wanban.core.input.DeviceProfile;
import tv.wanban.core.input.FocusModel;
import tv.wanban.core.input.GamepadInput;
import tv.wanban.core.input.InputRouter;
import tv.wanban.core.input.Keymap;
import tv.wanban.core.input.MenuKeyPolicy;
import tv.wanban.core.input.VirtualPadInput;
import tv.wanban.core.input.KeyDiagnostics;
import tv.wanban.core.input.TvPadPolicy;
import tv.wanban.core.search.SearchModel;
import tv.wanban.core.search.SearchResults;
import tv.wanban.core.ui.Theme;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.core.ui.GameViewport;
import tv.wanban.core.ui.BackLayerStack;
import tv.wanban.core.settings.SettingsScreen;
import tv.wanban.core.settings.SettingsPage;
import tv.wanban.service.nes.NesGameModule;
import tv.wanban.service.rom.RomEntry;
import tv.wanban.service.rom.RomLibrary;
import tv.wanban.service.market.MarketSources;
import tv.wanban.service.market.SourceIndex;
import tv.wanban.service.apps.AppLibrary;
import tv.wanban.service.apps.DexRuntime;
import tv.wanban.service.web.WebAppLibrary;
import tv.wanban.service.web.WebGameModule;
import tv.wanban.service.pad.PhonePadServer;
import tv.wanban.service.pad.PhoneMouse;
import tv.wanban.service.plugin.PluginCenter;
import tv.wanban.service.pad.PhonePadLink;
import tv.wanban.service.pad.PhonePadDialog;
import tv.wanban.service.pad.QrCode;
import tv.wanban.service.update.GitHubUpdater;
import tv.wanban.service.update.UpdateCenter;
import tv.wanban.service.music.MusicHub;
import tv.wanban.service.music.MusicLibrary;
import tv.wanban.service.music.MusicQueue;

/** A compact, dependency-free TV arcade screen and first two games. */
public final class ArcadeView extends View {
    private final java.text.SimpleDateFormat clockFormat=new java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault());
    private String clockText="";
    private long clockMinute=-1;
    /* C-01：大厅的 screen 标识用空串（InputSpec.HALL）；内容屏一律是字符串 id。 */
    private static final String MENU = InputSpec.HALL;

    /** 当前是否停在大厅（screen 为空串）。 */
    private boolean inMenu() { return MENU.equals(screen); }
    private static final float W = 1280, H = 720;
    /* v0.3.0：本类不再就地定义颜色，全部取自 {@link UiTokens}（唯一 token 源）。 */
    private final Paint p = new Paint(3);
    /* v0.3.0.11：网页应用真封面/图标缓存（assets 相对路径 -> Bitmap）；读不到记进 missing，避免每帧重试。 */
    private final java.util.HashMap<String, android.graphics.Bitmap> coverCache =
            new java.util.HashMap<String, android.graphics.Bitmap>();
    private final java.util.HashSet<String> coverMissing = new java.util.HashSet<String>();
    private final Paint coverPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    /** 封面右上角小图标的边长（设计像素）。 */
    private static final float CARD_ICON_SIZE = 44f;
    private final SharedPreferences prefs;
    private final GamepadInput gamepadInput = new GamepadInput();
    private tv.wanban.core.input.PlayerDeviceRegistry playerDevices;
    private final java.util.HashMap<Integer,GamepadInput> nesDeviceAxes=new java.util.HashMap<>();
    private final long[] playerStartAt=new long[2], playerMenuAt=new long[2];
    private final int[] playerStartDevice=new int[2], playerMenuDevice=new int[2];
    private boolean nesAssignmentsActive;
    private boolean explicitPhoneDisconnect;
    private String screen = MENU;
    private int selected = 0;

    // Startup self-check banner: empty when every card matches the game it launches.
    private String hallWarning = "";

    /* v0.2.6.8（1220 反馈 2）：设置页「检查更新」的后台查询器，同一时刻只跑一次。 */
    private final GitHubUpdater updater = new GitHubUpdater();
    /* v0.4.2：设置模块（设置首页 + 版本与更新页）自绘与遥控器导航。 */
    private SettingsScreen settingsScreen;

    // Scroll/focus safe area; the list itself paints to the physical screen edge.
    private static final float MENU_BOTTOM = CONTENT_BOTTOM,
            MENU_DRAG_SLOP = 22f * BOARD_TO_DESIGN;

    /*
     * v2 完整稿（规范 §14 / §2.2 语义字阶）页面几何，单位均为画板 px × 2/3：
     * 顶栏 0–88，页面主标题顶边 132（display-m 64/80），页头分割线 244，内容自 272 起。
     */
    private static final float PAGE_TITLE_TOP = 132f * BOARD_TO_DESIGN;
    private static final float PAGE_LINE_Y = 244f * BOARD_TO_DESIGN;
    private static final float PAGE_LINE_H = 1f;
    private static final UiTokens.TypeToken PAGE_TITLE_TYPE = UiTokens.Type.TV_DISPLAY_M;
    /* 0.5.2.8 反馈 4：市场页头副标题已不再绘制，常量保留避免历史测试引用断裂。 */
    private static final UiTokens.TypeToken PAGE_SUB_TYPE = UiTokens.Type.TV_BODY_S;
    private static final UiTokens.TypeToken NAV_TEXT_TYPE = UiTokens.Type.TV_TITLE_M;
    private static final UiTokens.TypeToken NAV_TEXT_ON_TYPE = UiTokens.Type.TV_TITLE_M.withWeight(600);
    private static final UiTokens.TypeToken BRAND_TYPE = UiTokens.Type.TV_TITLE_L.withWeight(700);
    private static final UiTokens.TypeToken SEARCH_BTN_TYPE = UiTokens.Type.TV_BODY_S.withWeight(500);
    private static final UiTokens.TypeToken SECTION_TITLE_TYPE = UiTokens.Type.TV_HEADLINE_M;
    /* 0.5.2.7 反馈：顶栏时钟加大到 32px（TV_TITLE_M）+ 主文字色，不再用 24px 弱化灰字。 */
    private static final UiTokens.TypeToken CLOCK_TYPE = UiTokens.Type.TV_TITLE_M;
    private static final float PAGE_TITLE_SIZE = PAGE_TITLE_TYPE.size();
    private static final float NAV_TEXT_SIZE = NAV_TEXT_TYPE.size();
    private static final float BRAND_TEXT_SIZE = BRAND_TYPE.size();

    /**
     * 当前 Tab 的滚动窗口上沿。
     *
     * <p>v0.2.6.4（1220 反馈 3）：窗口上沿回到 0 —— 顶部导航已经画进滚动内容里，
     * 往下翻时它自己也往上滚走，不再常驻置顶。
     */
    private float menuTop() {
        return 0f;
    }
    private float menuScroll, menuDownY, menuLastY;
    /* 0.5.2.9 反馈 3：打开详情卡前的滚动位置，关闭时原样恢复，避免画面与选中错位。 */
    private float detailOpenMenuScroll;
    private boolean menuDragging;
    private final GameViewport viewport = new GameViewport();
    private final ArcadeInput input = new ArcadeInput();
    private long repeatAt;
    private int repeatAction = -1, pointerDownCard = -1;
    private String pointerDownScreen = MENU;
    private String repeatToken;
    /* v0.2.5.1: 按下时命中的 Tab 序号，抬起时要求同一个 Tab 才算一次点击。 */
    private int pointerDownTab = -1;
    private boolean pointerDown;
    private boolean paused;

    // A2: one pause panel shared by every game. B1-B4: phone-only virtual buttons.
    private final PauseDialog pauseDialog = new PauseDialog();
    private final AppDialog appDialog = new AppDialog(this::invalidate);
    private Picture dexFrame;
    private String dexFrameOwner = "";
    private float appDialogTouchY;
    private boolean appDialogDragging;
    private final VirtualPadInput virtualPad = new VirtualPadInput();
    private final VirtualPadInput.Sink virtualSink = new VirtualPadInput.Sink() {
        @Override public void onVirtualKey(int keyCode, boolean down) { injectVirtualKey(keyCode, down); }
    };
    private String padScreen = null;
    /** v0.5.2.2：当前已交给虚拟手柄的 pad-layout 插件版本（空串 = 内置布局）。 */
    private String appliedLayoutVersion = "";

    /*
     * v0.3.0.1：手机 H5 虚拟手柄。
     * TV 端内嵌局域网 HTTP + WebSocket 服务（端口固定 8765），手机浏览器扫码打开 H5；
     * 手机上报的语义键/摇杆在这里注入既有 {@link GamepadInput}，不新增任何输入通道。
     */
    private PhonePadServer phonePadServer;
    private final PhonePadDialog phonePadDialog = new PhonePadDialog();
    /* 手机最近一次上报的摇杆量，按键引起 GamepadInput 切设备重置后按此值补回。 */
    private float phonePadAxisX, phonePadAxisY;
    /*
     * v0.3.0.5：四层解耦后的手机手柄开关。
     * 开关（设置页）只管服务与配对，浮层只做二维码/状态展示，输入层按通用手柄协议直通，
     * 断开只有「设置页关掉开关」这一条路。默认关闭，并记住上次状态。
     */
    private boolean phonePadServiceOn = false;
    /*
     * v0.3.0.5：手机来源事件正在派发中。
     * 置位期间浮层、暂停面板、弹窗都不许拦截，事件按通用 Android 手柄语义直通；
     * 遥控器 / 键盘事件不受影响，保持原有按键处理。
     */
    private boolean phonePadDispatching;

    /**
     * v0.3.0.6：共享暂停面板当前是不是「手机请求打开的」。
     *
     * <p>置真后只要面板被关掉（电视遥控器点继续、重开、返回大厅），就回一条
     * {@code control:pause_closed} 让手机那张本地暂停卡片同步收起。
     */
    private boolean phonePadPauseHeld;
    private final PhoneMouse phoneMouse=new PhoneMouse();
    private long phoneMouseDownAt;
    private boolean phoneMouseDispatching;

    /** 手机端事件一律投回 UI 线程，落到既有输入链上，串行且与遥控器同序。 */
    private final PhonePadServer.Listener phonePadListener = new PhonePadServer.Listener() {
        @Override public void onPhonePadKey(final int keyCode, final boolean down) {
            post(new Runnable() { @Override public void run() { applyPhonePadKey(keyCode, down); } });
        }
        @Override public void onPhonePadAxis(final float x, final float y) {
            post(new Runnable() { @Override public void run() { applyPhonePadAxis(x, y); } });
        }
        @Override public void onPhonePadChanged() {
            /*
             * v0.3.0.3：连接状态变化（握手成功 / 拒连 / 断开 / 超时）先就地重绘一帧，
             * 再把二维码刷新交给编码支线。旧实现只走二维码这一条链，
             * 状态变了而 url 没变时没有任何重绘触发，浮层就会一直停在二维码上。
             */
            postInvalidateOnAnimation();
            deliverPhonePadUrl(phonePadServer == null ? "" : phonePadServer.url());
            final PhonePadLink link = phonePadServer == null ? null : phonePadServer.link();
            final boolean linked = link != null && link.connected();
            post(new Runnable() {
                @Override public void run() {
                    nes.releaseDevice(PHONE_PAD_DEVICE_ID);nesDeviceAxes.remove(PHONE_PAD_DEVICE_ID);
                    phonePadAxisX=phonePadAxisY=0;
                    for(int i=0;i<2;i++){if(playerStartDevice[i]==PHONE_PAD_DEVICE_ID)playerStartAt[i]=0;if(playerMenuDevice[i]==PHONE_PAD_DEVICE_ID)playerMenuAt[i]=0;}
                    if(!linked)explicitPhoneDisconnect=false;
                    /* v0.3.0.6：手机一连上就把二维码浮层收掉，不挡电视画面；
                     * 只收浮层，服务、token、连接全部保持。 */
                    if (linked && phonePadDialog.visible()) hidePhonePad();
                    clearPhoneMouse();
                    refreshPlayerDevices();
                    hallDirty = true;
                    invalidate();
                    /* 设置页的扫码弹窗（添加源·扫码 / 通用手机入口）跟随连接状态刷新 */
                    if (hubQrWanted) pushHubQr();
                }
            });
        }
        @Override public void onPhonePadControl(final String action) {
            post(new Runnable() { @Override public void run() { handlePhonePadControl(action); } });
        }
        @Override public void onPhonePadKeyboard(final int keyCode, final boolean down, final int repeatCount) {
            post(new Runnable() {
                @Override public void run() { applyPhonePadKeyboard(keyCode, down, repeatCount); }
            });
        }
        @Override public void onPhonePadMouse(String action,String button,float dx,float dy) {
            post(()->{if(phonePadServer!=null&&phonePadServer.link().connected()&&hasWindowFocus())applyPhoneMouse(action,dx,dy);});
        }
        @Override public void onPhonePadMode(String mode) {
            post(()->{
                nes.releaseDevice(PHONE_PAD_DEVICE_ID);phonePadAxisX=phonePadAxisY=0;
                for(int i=0;i<2;i++){if(playerStartDevice[i]==PHONE_PAD_DEVICE_ID)playerStartAt[i]=0;if(playerMenuDevice[i]==PHONE_PAD_DEVICE_ID)playerMenuAt[i]=0;}
                refreshNesHoldClock();clearPhoneMouse();
                if("mouse".equals(mode)&&hasWindowFocus()&&phonePadServer!=null&&phonePadServer.link().connected()){phoneMouse.move(0,0);invalidate();}
            });
        }
        @Override public void onPhonePadHub(final String json) {
            post(new Runnable() {
                @Override public void run() {
                    if (settingsScreen != null) settingsScreen.onHubEvent(json);
                }
            });
        }
    };

    /** 设置页扫码弹窗（添加源·扫码 / 通用手机入口）的二维码与连接状态回传。 */
    public interface HubQrSink {
        void onHubQr(String hubUrl, QrCode code, String status, boolean connected);
    }

    private HubQrSink hubQrSink;
    private boolean hubQrWanted;
    private String hubQrPushedUrl = "";
    private QrCode hubQrPushedCode;

    /** 设置页打开扫码弹窗：按需拉起手机服务，并把同一张通用入口码（/hub）编好回传。 */
    public void settingsRequestHubQr(HubQrSink sink) {
        hubQrSink = sink;
        hubQrWanted = true;
        hubQrPushedUrl = "";
        hubQrPushedCode = null;
        if (phonePadServer == null) return;
        phonePadServer.requestStart();
        pushHubQr();
    }

    /** 设置页关掉扫码弹窗：服务是这次弹窗顺便拉起的就一并停掉，开关本就开着则保持。 */
    public void settingsReleaseHubQr() {
        boolean wasWanted = hubQrWanted;
        hubQrWanted = false;
        hubQrSink = null;
        hubQrPushedUrl = "";
        hubQrPushedCode = null;
        if (wasWanted && !phonePadServiceOn && phonePadServer != null && phonePadServer.isRunning()) {
            phonePadServer.requestStop();
        }
    }

    private void pushHubQr() {
        final HubQrSink sink = hubQrSink;
        if (!hubQrWanted || sink == null || phonePadServer == null) return;
        final String hubUrl = phonePadServer.hubUrl();
        final String status = phonePadServer.link().shortStatus(SystemClock.uptimeMillis());
        final boolean connected = phonePadServer.link().connected();
        if (hubUrl.isEmpty()) {
            sink.onHubQr("", null, status, connected);
            return;
        }
        if (hubUrl.equals(hubQrPushedUrl)) {
            sink.onHubQr(hubUrl, hubQrPushedCode, status, connected);
            return;
        }
        final String encoding = hubUrl;
        Thread worker = new Thread(() -> {
            final QrCode code = encodeQrQuietly(encoding);
            post(new Runnable() {
                @Override public void run() {
                    if (!hubQrWanted) return;
                    hubQrPushedUrl = encoding;
                    hubQrPushedCode = code;
                    if (hubQrSink != null) hubQrSink.onHubQr(encoding, code, status, connected);
                    invalidate();
                }
            });
        }, "hub-qr-encode");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * v0.3.0.2：把「取地址 → 编二维码 → 交给浮层」整条链留在后台线程，
     * UI 线程只接收编好的矩阵；主线程发起时也不在这里就地编码。
     */
    private void deliverPhonePadUrl(final String next) {
        /* v0.3.0.4：地址没变且矩阵已在缓存里就直接复用——稳定态不重复编码，
         * 也不让后台线程白跑一趟（IP 不变时二维码一直有效）。 */
        if (next != null && !next.isEmpty()
                && next.equals(phonePadDialog.cachedUrl()) && phonePadDialog.hasCode()) {
            return;
        }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            Thread worker = new Thread(() -> deliverPhonePadUrl(next), "phonepad-qr-encode");
            worker.setDaemon(true);
            worker.start();
            return;
        }
        final QrCode matrix = encodeQrQuietly(next);
        post(new Runnable() {
            @Override public void run() {
                if (!phonePadDialog.visible()) return;
                /* 编码期间可能已经换 token 或关过浮层：迟到的旧地址不许覆盖新二维码。 */
                String current = phonePadServer == null ? "" : phonePadServer.url();
                if (!current.equals(next)) return;
                phonePadDialog.setCode(next, matrix);
                invalidate();
            }
        });
    }

    /** 后台线程编码；内容为空或编码失败都退回 null，由浮层显示占位/错误。 */
    private static QrCode encodeQrQuietly(String text) {
        if (text == null || text.isEmpty()) return null;
        try {
            return QrCode.encode(text);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /* v0.2.6.4（1220 反馈 6）：电视版虚拟按键整套删除，电视上不再画任何虚拟键。 */
    private boolean television;
    /* ④: 手柄实时探测结果，暂停面板的"按键样式"一格只在手机布局出现。 */
    private boolean gamepadPresent;
    private long lastGamepadProbe;
    /* ⑤: 大厅返回键先弹「取消 / 退出」，确认「退出」才结束应用。 */
    private final HallExitPrompt hallExit = new HallExitPrompt();
    private Runnable exitHost;

    // A3-A7: NES module (FCEUmm core) plus the START tap/hold timer that decides
    // between "pass through to the game" and "open the pause panel".
    private final NesGameModule nes;
    // A5: 在线 ROM 白名单与下载状态；大厅卡片第二行、加速开关都从这里取。
    private final RomLibrary library;
    private final AppLibrary appLibrary;
    private final WebAppLibrary webAppLibrary;
    private final DexRuntime dexRuntime;
    /* v0.2.5.1: 大厅三 Tab 的纯逻辑（Tab/焦点/收藏/命中），绘制与按键只做转发。 */
    private final HallModel hall;
    private final RecentPlays recentPlays;
    private final PersonalLibrary personal;
    private boolean migrateExistingWeb;
    private int discoveryFilter;
    private DiscoveryFilter.Selection contentFilter = new DiscoveryFilter.Selection();
    private int panelKind;
    private boolean detailFromTasks, cShowFocus=true;
    private float cDownX,cDownY,cLastY;
    private boolean cDragged;
    private final FilterSheet filters = new FilterSheet(new FilterSheet.Host() {
        public void apply(DiscoveryFilter.Selection value) {
            contentFilter=value; discoveryFilter=value.device;
            prefs.edit().putInt("discovery_filter",discoveryFilter).apply();
            filters.close(); inputRouter.reset(); hallDirty=true; hallRefresh(); menuScroll=0; hallFocus.focusDiscovery(); invalidate();
        }
        public void dismiss(){filters.close();inputRouter.reset();hallFocus.focusDiscovery();invalidate();}
        public void changed(){invalidate();}
    });
    private final ContentListPanel contentPanel = new ContentListPanel(this::invalidate, () -> closeContentPanel());
    private boolean managingApps, updatesOnly;
    private final DiscoveryPanel discovery = new DiscoveryPanel(new DiscoveryPanel.Host() {
        @Override public void choose(int item) { applyDiscoveryChoice(item); }
        @Override public void dismiss() { closeDiscovery(); }
        @Override public void changed() { invalidate(); }
    });


    /* v2 市场页（§14.1 / §14.10 / §14.12）：默认「全部」= 应用 / 游戏两节；也可切到单一市场源，由 MarketLayout 分节。 */
    private MarketSources marketSources;
    private String marketSourceId = MarketLayout.ALL;
    private tv.wanban.service.market.AppNewsStore newsStore;
    private java.util.List<tv.wanban.service.market.AppNews.Item> newsItems=java.util.Collections.emptyList();
    private int newsSlide;
    private long newsSwitchAt;
    private boolean detailFromNews;
    /** 上次应用布局时选中的源页签下标（用于检测键盘/指针切换页签后重建布局）。 */
    private int appliedSourceTab;
    private boolean marketPickerOpen;
    private boolean marketPickerPressInside;
    private int marketPickerIndex;
    /* v2 搜索页（§14.10 / DS-07）：输入态（最近搜索 + A–Z 软键盘）/ 结果态 / 空态。 */
    private boolean searchOpen;
    private SearchModel searchModel;
    /** false = 输入态（软键盘展开）；true = 结果/空态（软键盘收起）。 */
    private boolean searchResultsMode;
    /** 输入态：0..chips-1 是最近搜索，其后为软键盘键 0..28；结果态：结果卡下标。 */
    private int searchFocus;
    /** 输入态最近停留的键盘键，从结果态 Back 回来时回到该键。 */
    private int searchLastKey = SearchModel.KEY_A;
    private final java.util.List<String> searchInstalledMatches = new java.util.ArrayList<String>();
    private final java.util.List<String> searchMarketMatches = new java.util.ArrayList<String>();
    private String searchScopeText = "";
    private float searchResultsScroll, searchTouchY;
    private int searchPressed = -1;
    private boolean searchDragged, detailFromSearch;

    /* v2 全屏应用详情页（§14.10 / DS-04）：九宫格三态（已安装 / 未安装 / 可更新）。 */
    private boolean detailOpen;
    private String detailGameId;
    private int detailCell = DetailPage.CELL_PRIMARY;
    private boolean detailRemoveConfirm;
    /* v0.2.5.1: 市场卡片的下载介绍卡（未下载/下载中/就绪/失败 四态）。 */
    private final DownloadIntroCard intro = new DownloadIntroCard();
    /* v0.2.5.2: 大厅菜单键呼出的卡片详情（收藏/取消收藏 · 进入游戏 · 移除游戏）。 */
    private final GameCardMenu cardMenu = new GameCardMenu();
    /* v0.4.0.4（交互协议步骤 2 试点）：卡片详情弹窗走 FocusModel + InputRouter。 */
    private final InputRouter inputRouter = new InputRouter();
    private final GameCardMenuFocus cardMenuFocus = new GameCardMenuFocus(cardMenu, new GameCardMenuFocus.Host() {
        @Override public void activateResult(int result, String gameId) { applyCardMenuResult(result, gameId); }
        @Override public void dismiss() { cardMenu.close(); inputRouter.reset(); invalidate(); }
        @Override public void changed() { invalidate(); }
    });
    /* v0.4.0.4（交互协议步骤 2）：其余大厅层同样走 FocusModel + InputRouter。 */
    private final PauseDialogFocus pauseFocus = new PauseDialogFocus(pauseDialog, new PauseDialogFocus.Host() {
        @Override public void activateItem(int cell) {
            pauseDialog.select(cell);
            activatePauseItem(SystemClock.uptimeMillis());
        }
        @Override public void dismiss() { closePause(); }
        @Override public void changed() { invalidate(); }
    });
    private final HallExitPromptFocus hallExitFocus = new HallExitPromptFocus(hallExit, new HallExitPromptFocus.Host() {
        @Override public void activateItem(int item) { hallExit.select(item); activateHallExit(); }
        @Override public void dismiss() { hallExit.close(); inputRouter.reset(); invalidate(); }
        @Override public void changed() { invalidate(); }
    });
    private final DownloadIntroCardFocus introFocus = new DownloadIntroCardFocus(intro, new DownloadIntroCardFocus.Host() {
        @Override public void activateAction(int action) { applyIntroAction(action); }
        @Override public void dismiss() { intro.close(); inputRouter.reset(); invalidate(); }
        @Override public void changed() { invalidate(); }
    });
    private final PhonePadDialogFocus phonePadFocus = new PhonePadDialogFocus(phonePadDialog, new PhonePadDialogFocus.Host() {
        @Override public void dismiss() { hidePhonePad(); inputRouter.reset(); }
    });
    private final HallFocusModel hallFocus;
    /** v0.5.5.3：大厅顶栏音乐条单击后弹出的音乐控制面板（上一首 / 收藏 / 暂停播放 / 下一首）。 */
    private final MusicPanel musicPanel = new MusicPanel();
    private final MusicPanelFocus musicPanelFocus;
    private SettingsFocusModel settingsFocusModel;
    /** 步骤 3：鼠标悬停在可交互项上时是否已切到手型光标，避免每帧重复设 PointerIcon。 */
    private boolean handPointer;
    /** 本次指针按下所路由的 FocusModel；MOVE / UP 必须仍落在同一层，避免索引串层。 */
    private FocusModel gestureModel;
    /* v0.2.6.4：只剩手机虚拟键一个开关，落盘 phone_pad_on。 */
    private boolean phonePadOn = true;
    /* v0.2.5.6（1219 反馈 1）：菜单键按下后自动抬手的时间点。
     * 菜单别名键不论按多久都只发一次 START 短按，按住期间不重发、不续发，也不弹暂停面板。 */
    private static final long MENU_TAP_MS = NesGameModule.TAP_HOLD_MS;
    private long menuTapAt;
    /* v0.2.5.4: 卡片详情的长按计时（手机按住 500ms / 手柄长按 A 500ms）。 */
    private long cardHoldAt;
    /* v0.2.5.5: 卡片详情弹出时刻，紧跟其后的抬手不算关闭手势。 */
    private static final long CARD_MENU_GRACE_MS = 450;
    private long cardMenuOpenedAt;
    private boolean cardHoldArmed;
    private boolean cardHoldFired;
    private boolean cardHoldTouch;
    /* v0.2.5.1: 音效总开关。暂停面板与设置页共用这一个值，落盘到 wanban_local。 */
    private boolean soundOn = true;
    /* A5.1: 最近一次按键的 keyCode，页脚常驻显示，遥控器到底发了哪个键一眼可见。 */
    private int lastKeyCode;
    private long startDownAt;
    private boolean startPauseFired;

    /* v0.4.2：贪吃蛇 / 坦克大战状态随内置 Java 小游戏移出主包一并删除。 */
    private int navigationDirection = -1;

    public ArcadeView(Context context) {
        super(context);
        /* 0.5.2.8：大厅不再整层开软件渲染层（1080p 全屏 CPU 软绘位图极慢），
         * 走默认 GPU 硬件加速；焦点光晕改由多层半透明描边绘制。 */
        prefs = context.getSharedPreferences("wanban_local", Context.MODE_PRIVATE);
        /* 2026-12-29 多色主题：绘制前先把已保存的大厅主题写入 token（未选择时使用中性冷银）。 */
        Theme.forHost(prefs.getString("theme_id", null)).apply();
        boolean firstPersonal=!prefs.contains("personal_library_v1");
        migrateExistingWeb=firstPersonal?!prefs.getAll().isEmpty():prefs.getBoolean("web_migrate_pending",false);
        personal=new PersonalLibrary(prefs.getString("web_added_ids_v1",""),prefs.getString("favorite_snapshots_v1",""));
        prefs.edit().putBoolean("personal_library_v1",true).putBoolean("web_migrate_pending",migrateExistingWeb).apply();
        nes = new NesGameModule(context);
        library = RomLibrary.load(context);
        library.setTarget(this);
        /* 阶段 2：wanban-apps 渠道小应用（DEX）与 FC 源共用同一套市场/卡片/下载状态机。 */
        appLibrary = AppLibrary.load(context);
        appLibrary.setTarget(this);
        MusicHub.setTarget(this);
        /* 在线网页应用清单 webapps.json：从 wanban-apps 仓库在线拉取，宿主不内置在线站点。 */
        webAppLibrary = WebAppLibrary.load(context);
        webAppLibrary.setTarget(this);
        /* v0.5.2：插件中心（手机手柄 H5 在线插件）——启动读缓存 + 后台静默刷新清单，不自动下载。 */
        PluginCenter.load(context);
        dexRuntime = new DexRuntime(context);
        dexRuntime.setToastSink(new DexRuntime.ToastSink() {
            @Override public void show(String text) { showToast(text); }
        });
        dexRuntime.setUiSink(new DexRuntime.UiSink() {
            @Override public boolean show(String owner, int kind, String title, String message,
                                          String[] options, int selected, tv.wanban.sdk.AppCallback<Integer> callback) {
                if (!screen.equals(owner) || appDialog.visible() || phonePadDialog.visible()) return false;
                if (!paused) openPause();
                inputRouter.reset();
                return appDialog.open(owner, kind, title, message, options, selected, callback);
            }
            @Override public void close(String owner) { appDialog.discard(owner); }
            @Override public void changed(String owner) {
                if (screen.equals(owner) && pauseDialog.visible()) syncPauseActions();
                invalidate();
            }
        });
        appLibrary.setInstallHook(new AppLibrary.InstallHook() {
            @Override public void onInstalled(String id) {
                /* 更新 / 重装成功后丢掉旧版本的类与实例缓存，下次启动按新的 active 加载。 */
                dexRuntime.evict(id);
            }
        });
        dexRuntime.setListener(new DexRuntime.Listener() {
            @Override public void onAppFailure(String id, String message) {
                hallWarning = message;
                if (screen.equals(id)) {
                    pauseDialog.close();
                    paused = false;
                    screen = MENU;
                    menuScroll = 0f;
                    hall.setTabFocused(false);
                    resetController();
                }
                hallRefresh();
                invalidate();
            }
        });
        hall = new HallModel(prefs.getString("fav_ids", null));
        recentPlays = RecentPlays.fromStored(prefs.getString("recent_plays_v1", ""));
        recentPlays.remove(PersonalLibrary.RETIRED_H5);
        prefs.edit().putString("fav_ids",hall.persist()).putString("recent_plays_v1",recentPlays.persist()).apply();
        discoveryFilter = DiscoveryFilter.normalize(prefs.getInt("discovery_filter", DiscoveryFilter.ALL));
        contentFilter.device=discoveryFilter;
        /* v2 市场源：注册表来自 assets/market/sources.json；当前选中源落盘在 market_source（默认全部）。 */
        marketSources = MarketSources.load(context);
        String savedMarketSource = prefs.getString("market_source", MarketLayout.ALL);
        marketSourceId = savedMarketSource == null ? MarketLayout.ALL : savedMarketSource;
        /* 大厅页 FocusModel 依赖 hall 实例，放在字段声明处会触发未初始化前向引用，故在构造器内装配。 */
        hallFocus = new HallFocusModel(hall, new HallFocusModel.Host() {
            @Override public int tabAt(float x, float y) { return hallTabAt(x, y); }
            @Override public boolean searchAt(float x, float y) { return hallSearchAt(x, y); }
            @Override public boolean musicAt(float x, float y) { return hallMusicAt(x, y); }
            @Override public float scrollOffset() { return menuScroll; }
            @Override public boolean hasQueue() { return MusicHub.snapshot(getContext()).hasQueue; }
            @Override public boolean discoveryEnabled() { return true; }
            @Override public boolean discoveryAt(float x, float y) { return discoveryButtonAt(x, y); }
            @Override public void activateDiscovery() { openDiscovery(); }
            @Override public void activateMusic() { openMusicPanel(); }
            @Override public boolean sourceButtonAt(float x, float y) {
                if (hall.tab() == HallModel.TAB_MARKET) return marketSourceButtonAt(x, y);
                if (hall.tab() == HallModel.TAB_MINE) return liveButtonAt(x, y);
                return false;
            }
            @Override public void activateSourceButton() {
                if (hall.tab() == HallModel.TAB_MINE) openLive();
                else openMarketPicker();
            }
            @Override public int sourceTabAt(float x, float y) { return marketSourceTabAt(x, y); }
            @Override public int sourceTabCount() {
                if (hall.tab() != HallModel.TAB_MARKET) return 0;
                if (!tv.wanban.arcade.BuildConfig.LEGACY_HALL) return hall.newsVisible?3:2;
                MarketLayout.Tab[] tabs = currentSourceTabs();
                return tabs == null ? 0 : tabs.length;
            }
            @Override public boolean activateSourceTab(int index) {
                if(tv.wanban.arcade.BuildConfig.LEGACY_HALL)return false;
                activateMarketTool(index);return true;
            }
            @Override public int cardAt(float x, float y) { return cardAtHall(x, y); }
            @Override public void activateTab(int tab) { selectHallTab(tab); }
            @Override public boolean emptySecondary(){return hall.tab()==HallModel.TAB_MARKET&&marketFailed()&&contentFilter.empty()&&marketQuick==0;}
            @Override public void activateEmptySecondary(){
                selectHallTab(HallModel.TAB_SETTINGS);settingsScreen().enterMarketSources();invalidate();
            }
            @Override public boolean resetEmpty(){return !contentFilter.empty();}
            @Override public void activateEmpty(){
                if(!contentFilter.empty()){
                    boolean favorite="favorite".equals(contentFilter.type);
                    contentFilter=new DiscoveryFilter.Selection();discoveryFilter=0;prefs.edit().putInt("discovery_filter",0).apply();
                    if(favorite)selectHallTab(HallModel.TAB_MARKET);
                }
                else if(marketQuick!=0)marketQuick=0;
                else refreshMarket();
                hallDirty=true;hallRefresh();menuScroll=0;invalidate();
            }
            @Override public void activateSearch() { openSearchPage(); }
            @Override public void activateCard(int card) { activateHallCard(card); }
            @Override public boolean scrollBy(float dy) { return scrollMenu(dy); }
            @Override public void changed() {
                if (hall.tab() == HallModel.TAB_MARKET && !hall.tabFocused()
                        && tv.wanban.arcade.BuildConfig.LEGACY_HALL && currentSourceTabs() != null && hall.sourceTab() != appliedSourceTab) {
                    applyMarketPlan();
                    menuScroll = 0f;
                }
                selected = hall.cardIndex();
                invalidate();
            }
        });
        musicPanelFocus = new MusicPanelFocus(musicPanel, new MusicPanelFocus.Host() {
            @Override public void activateMusicAction(int action) { applyMusicAction(action); }
            @Override public void activatePlaylist(int index) { playMusicPlaylist(index); }
            @Override public void activateTrack(int index) {
                MusicHub.playBrowsedTrack(getContext(),musicPanel.browsedId(),index);
                musicPanel.update(MusicHub.snapshot(getContext()),MusicHub.libraryState());invalidate();
            }
            @Override public void dismissMusicPanel() { closeMusicPanel(); }
            @Override public void changed() { invalidate(); }
            @Override public void activateSource(int index) {
                MusicPanel.Source source = musicPanel.source(index);
                if (source == null) return;
                if (MusicHub.FAVORITES_ID.equals(source.id)) {
                    musicPanel.showPlaylists();
                    musicPanel.openTracks(MusicHub.favoritesPlaylist());
                    MusicHub.browseFavorites(getContext());
                    musicPanel.browseState(MusicHub.browseState(),MusicHub.currentTrackKey(getContext()));
                    invalidate();return;
                }
                MusicHub.browseSource(getContext(), source.url, source.id, source.name);
                musicPanel.showPlaylists();
                musicPanel.update(MusicHub.snapshot(getContext()), MusicHub.libraryState());
                invalidate();
            }
            @Override public void manageMusicSources() {
                boolean add = tv.wanban.service.market.SourceStore.get(getContext()).list("music").isEmpty();
                closeMusicPanel();
                selectHallTab(HallModel.TAB_SETTINGS);
                settingsScreen().enterMusicSources(add);
                inputRouter.reset();
                invalidate();
            }
        });
        /* v0.2.5.6（1219 反馈 2）：全新安装默认静音。
         * getBoolean 只在没落盘过时取默认值，老配置一律保持原样，不被这次改动覆盖。 */
        soundOn = tv.wanban.core.settings.AppSounds.enabled(prefs, 0);
        dexRuntime.setSoundEnabled(tv.wanban.core.settings.AppSounds.enabled(prefs, 1));
        /* v0.2.6.4：电视版虚拟按键已删除，只保留手机虚拟键的显隐；手柄样式改由 layout 包定义。 */
        phonePadOn = prefs.getBoolean("phone_pad_on", prefs.getBoolean("pad_on", true));
        virtualPad.setPreferredStyleId(prefs.getString("pad_style", ""));
        virtualPad.setStyleListener(new VirtualPadInput.StyleListener() {
            @Override public void onStyleChanged(String styleId) {
                prefs.edit().putString("pad_style", styleId).apply();
                showToast("手柄样式：" + virtualPad.styleName());
            }
        });
        nes.setSound(soundOn);
        virtualPad.setEnabled(VirtualPadInput.shouldActivate(context));
        television = !VirtualPadInput.shouldActivate(context);
        playerDevices=new tv.wanban.core.input.PlayerDeviceRegistry(context);
        refreshPlayerDevices();
        showHomeFocus = television;
        gamepadPresent = hasPhysicalGamepad();
        /* 0.5.2.8：自检挪到首帧上屏之后再跑，绝不占启动关键路径。 */
        hallWarning = "";
        final Context appContext = getContext();
        postDelayed(new Runnable() {
            @Override public void run() {
                hallWarning = runHallSelfCheck(appContext);
                invalidate();
            }
        }, 1500L);
        /* v0.4.2：每日首次启动检查一次更新（自动检查开关打开时），失败静默不影响大厅。 */
        UpdateCenter.get(context).checkIfDueOnLaunch();
        /* v0.3.0.1：手机手柄服务只建对象不占端口，用户点入口时才真正监听 8765。 */
        phonePadServer = new PhonePadServer(context, phonePadListener);
        /*
         * v0.3.0.5：开关状态落盘在 wanban_local.phone_pad_service_on，默认关闭。
         * 上次开着就异步把服务恢复起来（requestStart 只在后台线程绑端口、探 IP、算 token），
         * 这样二维码在开关开启期间长期有效，不因为切页面 / 重启视图而失效。
         */
        phonePadServiceOn = prefs.getBoolean("phone_pad_service_on", false);
        if (phonePadServiceOn) phonePadServer.requestStart();
        hallRefresh();
        setFocusable(true);
        setClickable(true);
    }

    /**
     * Startup self-check: every hall slot must paint the same game it launches,
     * and every emulator card must own an existing ROM asset. Failures are logged
     * in full and surfaced as one red line on the hall, never silently swallowed.
     */
    private static String runHallSelfCheck(Context context) {
        java.util.List<String> problems = HallConsistencyCheck.problems(new HallConsistencyCheck.AssetProbe() {
            @Override public boolean exists(String assetPath) {
                try { context.getAssets().open(assetPath).close(); return true; }
                catch (Exception e) { return false; }
            }
        });
        for (int i = 0; i < problems.size(); i++) android.util.Log.e("WanbanHall", problems.get(i));
        if (problems.isEmpty()) return "";
        return "大厅自检 " + problems.size() + " 项不一致：" + problems.get(0);
    }

    /** v0.3.0.1：视图销毁就把 8765 收掉，端口不留给下一次进程。 */
    @Override protected void onDetachedFromWindow() {
        if (phonePadServer != null) phonePadServer.requestStop();
        phonePadDialog.close();
        removeCallbacks(redraw);
        super.onDetachedFromWindow();
    }

    /* v0.4：虚拟按键按屏幕物理像素布局，View 尺寸 / 系统安全区变化时重算。 */
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        syncVirtualPadLayout(getRootWindowInsets());
    }

    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        syncVirtualPadLayout(insets);
        return super.onApplyWindowInsets(insets);
    }

    /**
     * 把当前 View 尺寸、density、系统安全区（手势条 + 挖孔）交给虚拟按键布局。
     * 重算前 virtualPad 会把仍按住的虚拟键抬起，避免 inset 异步到达时卡方向。
     */
    private void syncVirtualPadLayout(WindowInsets insets) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        int left = 0, right = 0, top = 0, bottom = 0;
        if (insets != null) {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(
                        WindowInsets.Type.systemGestures() | WindowInsets.Type.displayCutout());
                left = i.left; right = i.right; top = i.top; bottom = i.bottom;
            } else {
                /* API 23~29：没有 Type 接口，退回系统窗口 inset（手势条/导航栏高度）。 */
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
        }
        // Gesture exclusions belong to the game pad. Hall content only avoids hardware
        // cutouts/corners; transient system bars must not shrink the hall after a game.
        int padLeft = left, padRight = right, padTop = top, padBottom = bottom;
        if (!tv.wanban.arcade.BuildConfig.LEGACY_HALL) {
            left = right = top = bottom = 0;
            if (insets != null && Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                android.view.DisplayCutout cutout = insets.getDisplayCutout();
                left = Math.max(left, cutout.getSafeInsetLeft());
                right = Math.max(right, cutout.getSafeInsetRight());
                top = Math.max(top, cutout.getSafeInsetTop());
                bottom = Math.max(bottom, cutout.getSafeInsetBottom());
            }
            HostLayout grid = new HostLayout(w, h, getResources().getDisplayMetrics().density,
                    left, top, right, bottom, television, getResources().getConfiguration().fontScale);
            hall.setLayout(grid);
            hall.setMarketLayout(new HostLayout(w,h,getResources().getDisplayMetrics().density,
                    left,top,right,bottom,television,getResources().getConfiguration().fontScale,true));
            surface.resize(w, h, getResources().getDisplayMetrics().density, left, top, right, bottom, television);
            filters.layout(surface.width,surface.height,television);
            contentPanel.layout(surface.width,surface.height,television);
            reader.layout(surface.width, surface.height, television);
            pauseDialog.setSurface(surface.width, surface.height, television);
            legacyHost.resize(w - left - right, h - top - bottom);
            legacyHost.left += left;
            legacyHost.top += top;
            hallDirty = true;
            if (homeActive() && showHomeFocus) scrollToSelected();
        }
        virtualPad.updateLayout(w, h, getResources().getDisplayMetrics().density,
                Math.max(left,padLeft), Math.max(right,padRight), Math.max(top,padTop), Math.max(bottom,padBottom), virtualSink);
    }

    private final GameViewport legacyHost = new GameViewport();
    private boolean showHomeFocus;
    private HallModel.Position detailPosition;
    private final HomeRenderer home = new HomeRenderer(new HomeRenderer.Content() {
        public String name(String id) { return entryDisplayName(id); }
        public android.graphics.Bitmap icon(String id) {
            return marketIconBitmap(id);
        }
        public boolean fc(String id) { return RomLibrary.isFc(id); }
        public boolean resumable(String id) { return nes.hasSavedSession(id); }
        public int state(String id) { return cardState(id); }
        public int percent(String id) { return cardPercent(id); }
        public boolean recent(String id) { return tv.wanban.service.market.MarketRefresh.shared.ledger.recent(id); }
        public String marketStatus() { return (marketQuick==1?"最近新增 · "+hall.cardCount()+" 项  |  ":marketQuick==2?"可更新 · "+hall.cardCount()+" 项  |  ":"")+tv.wanban.service.market.MarketRefresh.shared.summary(); }
        public int quick(){return marketQuick;}
        public String cardStatus(String id){return entryStatus(id);}
        public String downloadsLabel(){
            int n=0;for(String id:appLibrary.entryIds())if(isUpdatableEntry(id))n++;
            for(tv.wanban.service.market.ContentTasks.Snapshot task:tv.wanban.service.market.ContentTasks.shared.snapshots())if(task.active()&&!isUpdatableEntry(task.id))n++;
            return "下载与更新"+(n>0?"（"+n+"）":"");
        }
        public int emptyKind(){if("favorite".equals(contentFilter.type))return 1;return hall.tab()==HallModel.TAB_MARKET?marketFailed()&&contentFilter.empty()&&marketQuick==0?3:2:!contentFilter.empty()?2:0;}
        public String emptySecondary(){return emptyKind()==3?"源管理":"";}
        public String emptyAction(){return "favorite".equals(contentFilter.type)?"去市场收藏":!contentFilter.empty()?"重置筛选":hall.tab()!=HallModel.TAB_MARKET?"去市场":marketQuick!=0?"查看全部":"重试检查更新";}
        public String sourceName() { return "来源："+marketSourceName()+" ▾"; }
        public String newsText() {
            if(newsItems.isEmpty())return "";
            tv.wanban.service.market.AppNews.Item item=newsItems.get(Math.min(newsSlide,newsItems.size()-1));
            return "["+(newsSlide+1)+"/"+newsItems.size()+"] "+entryDisplayName(item.id)+"："+item.summary;
        }
        public void bitmap(Canvas c, android.graphics.Bitmap image, float x, float y, float size, float r) {
            drawBitmapInRoundRect(c, image, x, y, size, size, r, true);
        }
    });

    private boolean homePage() {
        return inMenu() && hall.grid() != null && !searchOpen && !detailOpen && !contentPanel.visible() && !filters.visible();
    }

    private boolean homeActive() {
        return homePage() && !marketPickerOpen && activeFocusModel() == hallFocus;
    }

    private GameViewport overlaySpace() {
        return tv.wanban.arcade.BuildConfig.LEGACY_HALL ? viewport : legacyHost;
    }

    private GameViewport pointerSpace() {
        if(companionActive()||phonePadDialog.visible()&&!tv.wanban.arcade.BuildConfig.LEGACY_HALL)return surface.space;
        if(cSurfaceActive()) return surface.space;
        if (surfacePointer()) return surface.space;
        return inMenu() || pauseDialog.visible() || appDialog.visible() || phonePadDialog.visible()
                ? overlaySpace() : viewport;
    }

    private void beginLayer(Canvas c, GameViewport space) {
        c.save();
        c.translate(space.left, space.top);
        c.scale(space.scale, space.scale);
    }

    private void drawHome(Canvas c, long now) {
        syncNews(now);
        ensureHallFresh();
        HostLayout g = hall.grid();
        menuScroll = Math.max(0, Math.min(menuScroll, menuLimit()));
        long wall = System.currentTimeMillis();
        if (wall / 60000 != clockMinute) {
            clockMinute = wall / 60000;
            clockText = clockFormat.format(new java.util.Date(wall));
        }
        c.save();
        c.translate(g.left, g.top);
        c.scale(g.scale, g.scale);
        c.clipRect(0, 0, g.width, g.height);
        String filter = contentFilter.empty()?"筛选与排序":"筛选与排序 · 已选";
        String hint = "favorite".equals(contentFilter.type)?"还没有符合条件的收藏":hall.tab()==HallModel.TAB_MARKET ? marketQuick==1?"暂无最近新增":marketQuick==2?"暂无可更新内容":!contentFilter.empty()?"没有符合筛选条件的内容":marketFailed()?"暂时无法连接市场":"市场暂无内容" : updatesOnly && managingApps ? "没有可更新的小应用" : !contentFilter.empty()
                ? "没有符合筛选条件的应用" : "从第一款应用开始";
        home.draw(c, hall, hallFocus, showHomeFocus && homeActive(), cardHoldArmed,
                menuScroll, now, Theme.byId(settingsThemeId()), lightweightHall(),
                MusicHub.snapshot(getContext()), clockText, filter, hint);
        c.restore();
        syncIntroCard();
    }

    @Override protected void onDraw(Canvas raw) {
        super.onDraw(raw);
        syncAppControllers();
        viewport.resize(getWidth(), getHeight());
        raw.drawColor(BACKGROUND);
        if (inMenu() && !tv.wanban.arcade.BuildConfig.LEGACY_HALL)
            hostPaint.background(raw, getWidth(), getHeight(), Theme.byId(settingsThemeId()));
        beginLayer(raw, viewport);
        long now = SystemClock.uptimeMillis();
        if(!NesGameModule.isNes(screen)&&nesAssignmentsActive){
            nesAssignmentsActive=false;playerDevices.assignments.endGame();refreshPlayerDevices();
        }
        if (NesGameModule.isNes(screen)) {
            /* v0.2.5.7（修法B）：手柄摇杆每帧采样一次电平，推住就一直是这个方向。 */
            ensureNesAssignments();
            tickStartHold(now);
            nes.draw(raw, now);
            /* v0.2.5.1: 核心/ROM 在运行期挂掉时不再停在黑屏，直接回大厅并给出可读提示。 */
            if (nes.blocked()) {
                hallWarning = nes.message();
                screen = MENU; menuScroll = 0f; pointerDownTab = -1;
                hall.setTabFocused(false);
                invalidate();
            }
        }
        else if (dexRuntime.isApp(screen)) {
            /* v0.4.0.8：暂停面板打开时不再整帧重画 DEX 小游戏，避免 31fps 空转。
             * 暂停时由面板交互与音乐状态变化触发刷新。 */
            if (!paused) {
                if (dexFrame == null) dexFrame = new Picture();
                Canvas frame = dexFrame.beginRecording(1280, 720);
                try { dexRuntime.draw(frame, screen, now); }
                finally { dexFrame.endRecording(); }
                dexFrameOwner = screen;
            }
            if (dexFrame != null && screen.equals(dexFrameOwner)) raw.drawPicture(dexFrame);
        }
        else {
            raw.restore();
            if (homePage()) {
                drawHome(raw, now);
                beginLayer(raw, overlaySpace());
            } else if(adaptiveSettings()) {
                beginLayer(raw,surface.space);
                settingsScreen().configureSurface(surface.width,surface.height,television,companionShowFocus);
                settingsScreen().draw(raw);
                raw.restore();beginLayer(raw,overlaySpace());
            } else if (migratedSearch()) {
                beginLayer(raw,surface.space); drawAdaptiveSearch(raw); raw.restore(); beginLayer(raw,overlaySpace());
            } else if (contentPanel.visible() || filters.visible()) {
                if (filters.visible()) drawHome(raw, now);
                beginLayer(raw,surface.space);
                if(panelKind==1&&contentPanel.visible()) contentPanel.update(taskRows());

                contentPanel.draw(raw,cShowFocus); filters.draw(raw,cShowFocus);
                raw.restore();beginLayer(raw,overlaySpace());
            } else if (migratedDetail()) {
                beginLayer(raw, surface.space);
                drawAdaptiveDetail(raw);
                raw.restore();
                beginLayer(raw, overlaySpace());
            } else {
                beginLayer(raw, overlaySpace());
                drawMenu(raw);
            }
            /* v0.5.5.5：面板每帧同步播放快照与歌单库（切歌单 / 停止 / 载入中都会即时反映）。 */
            if (musicPanel.visible()) {
                musicPanel.update(MusicHub.snapshot(getContext()), MusicHub.libraryState());
                raw.restore();beginLayer(raw,surface.space);
                musicPanel.configureSurface(surface.width,surface.height,television);
                musicPanel.showFocus(companionShowFocus);
                musicPanel.browseState(MusicHub.browseState(),MusicHub.currentTrackKey(getContext()));
                musicPanel.draw(raw);
                raw.restore();beginLayer(raw,overlaySpace());
            }
            if (intro.visible()) drawIntroCard(raw);
            /* v0.2.5.2: 大厅卡片详情的覆盖层，画在介绍卡之后。 */
            if (cardMenu.visible()) drawCardMenu(raw);
            /* v2 市场源切换弹层：画在卡片层之上、行内弹层同一层。 */
            if (marketPickerOpen) drawMarketPicker(raw);
            if (discovery.visible()) discovery.draw(raw);
        }
        if (!screen.equals(padScreen)) {
            padScreen = screen; virtualPad.configure(screen);
            gamepadPresent = hasPhysicalGamepad();
            syncPadState();
        }
        /* v0.2.5.6（1219 反馈 1）：菜单键的 START 由这里按时自动抬手，与按住时长无关。 */
        tickMenuTap(SystemClock.uptimeMillis());
        /* v0.2.5.4: 长按 500ms 的统一计时 —— START 呼出暂停面板、卡片呼出详情。 */
        hookKeyHold();
        /* v0.3.0.6：手机按暂停 -> 电视开面板；电视侧把面板关掉（继续 / 重开 / 回大厅）
         * 就回一条 pause_closed，手机那张本地暂停卡片跟着收起。 */
        if (phonePadPauseHeld && !pauseDialog.visible()) {
            phonePadPauseHeld = false;
            if (phonePadServer != null) phonePadServer.sendControl("pause_closed");
        }
        raw.restore();
        if (pauseDialog.visible() || reader.visible()) hostPaint.fill(raw, 0, 0, getWidth(), getHeight(), 0, 0x55101820);
        beginLayer(raw, surface.space);
        if (pauseDialog.visible()) pauseDialog.setMusic(MusicHub.snapshot(getContext()));
        pauseDialog.draw(raw);
        reader.draw(raw);
        raw.restore();
        beginLayer(raw, overlaySpace());
        appDialog.draw(raw);
        raw.restore();
        hallExit.drawScrim(raw, getWidth(), getHeight());
        beginLayer(raw, overlaySpace());
        hallExit.draw(raw);
        /* v0.3.0.2：手机手柄浮层此前只改 visible 却没有绘制，导致"点了没反应、界面像卡死"。
         * 现在固定画在最上层，任何入口点开都立即可见。 */
        if(tv.wanban.arcade.BuildConfig.LEGACY_HALL)phonePadDialog.draw(raw,phonePadServer,SystemClock.uptimeMillis());
        else{
            raw.restore();beginLayer(raw,surface.space);
            phonePadDialog.drawAdaptive(raw,phonePadServer,SystemClock.uptimeMillis(),surface.width,surface.height,television);
        }
        raw.restore();
        /* v0.4：虚拟按键按屏幕物理像素布局，必须在 viewport 变换还原之后画（否则会被二次缩放/平移）。
           它画在暂停面板 / 扫码浮层 / 退出确认之后，所以这几层可见时不再画，避免盖住弹层。 */
        if (phonePadVisible() && !phonePadDialog.visible() && !hallExit.isVisible()) {
            /* v0.5.2.2：M 键连发脉冲每帧推进一次；布局包变更在这里即时生效。 */
            syncPadLayout();
            virtualPad.tick(now, virtualSink);
            virtualPad.draw(raw, false);
        }
        tickDownloadWatch();
        tickMarketCheck();
        drawWeakToasts(raw);
        drawPhoneMouse(raw);
        scheduleFrame(now);
    }

    private final Runnable redraw = this::invalidate;

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        removeCallbacks(redraw);
        if (focused) {
            requestApplyInsets();
            syncVirtualPadLayout(getRootWindowInsets());
            invalidate();
        }
        else {for(DownloadWatch watch:downloadWatch.values())watch.autoStart=false;resetController();}
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (redraw != null) removeCallbacks(redraw);
        if (visibility == VISIBLE) invalidate();
    }

    private void scheduleFrame(long now) {
        removeCallbacks(redraw);
        long event = weakToasts.nextExpiryDelay(now);
        if (homeActive()) event = Math.min(event, home.next(now));
        if(homeActive()&&hall.newsVisible&&newsItems.size()>1&&!(hall.sourceTabFocused()&&hall.focusedSourceTab()==2))
            event=Math.min(event,Math.max(1,newsSwitchAt-now));
        if (cardHoldArmed && !cardHoldFired) event = Math.min(event, cardHoldAt + 500L - now);
        if (startDownAt != 0 && !startPauseFired) event = Math.min(event, startDownAt + 500L - now);
        if (menuTapAt != 0) event = Math.min(event, menuTapAt + MENU_TAP_MS - now);
        long delay = FrameSchedule.delay(hasWindowFocus() && getWindowVisibility() == VISIBLE,
                !paused && dexRuntime.isApp(screen), !paused && NesGameModule.isNes(screen),
                !downloadWatch.isEmpty() || appLibrary.downloading() || library.downloading(),
                phonePadDialog.visible(), event, System.currentTimeMillis());
        if (delay == FrameSchedule.VSYNC) postInvalidateOnAnimation();
        else if (delay != FrameSchedule.STOP) postDelayed(redraw, delay);
    }

    private void drawMenu(Canvas c) {
        ensureHallFresh();
        if (searchOpen) {
            drawSearch(c);
            return;
        }
        if (detailOpen) {
            drawDetail(c);
            return;
        }
        menuScroll = Math.max(0f, Math.min(menuLimit(), menuScroll));
        int stack = c.save();
        if (hall.tab() == HallModel.TAB_SETTINGS) {
            /* v2：设置四页全屏、不带头部 Tab 栏（§14.1）。2026-12-29：设置页是独立整屏，
             * 不再套大厅滚动裁剪 MENU_BOTTOM(640)，整屏 0..H 交给设置模块自行管理
             * （左右两栏各自按需滚动并自裁剪，标题组与内容一直排到底部安全区）。 */
            c.clipRect(0f, 0f, W, H);
            drawSettingsRows(c);
            c.restoreToCount(stack);
            syncIntroCard();
            /* 0.5.2.8 反馈 2：设置页左下角旧提示（在线 ROM 数量 / 已移除记录）全部去掉，
             * 状态提示由全局弱提示 toast 接管。 */
            return;
        }
        c.clipRect(0f, 0f, W, H);
        /*
         * v2 补充口径：我的 / 市场页往下滑时顶部 Tab 一起收起，不常驻固定。
         * 顶栏按 topBarOffset() 上移（0 → −TOPBAR_H），滚过顶栏高度即完全收起；
         * 回到顶部（或上滑回顶）重新展开。
         */
        c.save();
        c.translate(0f, topBarOffset());
        drawTopBar(c);
        c.restore();
        c.save();
        c.translate(0f, -menuScroll);
        drawPageHead(c);
        if (hall.tab() == HallModel.TAB_MINE) drawSections(c);
        else {
            drawSourceTabs(c);
            drawMarketGrid(c);
        }
        c.restore();
        c.restoreToCount(stack);
        /* v0.2.5.2: 下载在后台跑完也要把介绍卡/卡片状态拉齐，不能停在「下载中」。 */
        syncIntroCard();
    }

    /** 顶栏收起位移：0（展开）→ −TOPBAR_H（完全收起），随滚动量线性收起。 */
    private float topBarOffset() {
        return -Math.min(Math.max(0f, menuScroll), TOPBAR_H);
    }

    /**
     * 顶部导航栏（v2 §14.1）：品牌字标 + 我的 / 市场 / 设置 + 右侧「搜索」胶囊按钮 + 时钟。
     * 选中的 tab 文字主色高亮 + 48×3 主色下划线；焦点落到 tab 时中性浮起底 + 4px 主色外描边。
     */
    private void drawTopBar(Canvas c) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(TOPBAR_BG);
        c.drawRect(0f, 0f, W, TOPBAR_H, p);
        p.setColor(TOPBAR_LINE);
        c.drawRect(0f, TOPBAR_H - TOPBAR_LINE_H, W, TOPBAR_H, p);
        text(c, "玩伴 TV", TOPBAR_BRAND_X, barBaseline(BRAND_TYPE), BRAND_TYPE, Colors.TEXT_PRIMARY, 700);
        float pad = TOPBAR_HIT_PAD;
        for (int i = 0; i < HallModel.TAB_COUNT; i++) {
            float left = navItemLeft(i), w = navItemWidth(i);
            boolean on = hall.tab() == i;
            /* 反馈 1：焦点框跟着 focusedTab 走，当前页面下划线只留在 hall.tab() 上。
               v0.5.5.4：焦点在顶栏音乐条时，focusedTab 仍是上一次停留的 tab，不能再画它的焦点框（否则两个都像被选中）。 */
            boolean focused = hall.tabFocused() && !hall.searchFocused() && !hall.musicFocused()
                    && hall.focusedTab() == i;
            /* v0.5.5.5：选中态（主色字 + 下划线）只属于当前页 tab；焦点经过其它 tab 时只画中性浮起底 +
               主色描边，文字保持常规次色，不再抢「已选中」的样式（从设置移到音乐条时设置的下划线仍在）。 */
            boolean selected = on;
            if (focused) {
                float focusLeft = left - pad, focusTop = (TOPBAR_H - TOPBAR_SEARCH_H) / 2f;
                float focusRight = left + w + pad, focusBottom = focusTop + TOPBAR_SEARCH_H;
                p.setStyle(Paint.Style.FILL);
                p.setColor(Colors.BG_SELECTED);
                c.drawRoundRect(focusLeft, focusTop, focusRight, focusBottom,
                        UiTokens.Shape.BUTTON, UiTokens.Shape.BUTTON, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(FOCUS_STROKE);
                p.setColor(Colors.BRAND_PRIMARY);
                c.drawRoundRect(focusLeft - FOCUS_STROKE / 2f, focusTop - FOCUS_STROKE / 2f,
                        focusRight + FOCUS_STROKE / 2f, focusBottom + FOCUS_STROKE / 2f,
                        UiTokens.Shape.BUTTON, UiTokens.Shape.BUTTON, p);
                p.setStyle(Paint.Style.FILL);
            }
            text(c, HallModel.title(i), left, barBaseline(selected ? NAV_TEXT_ON_TYPE : NAV_TEXT_TYPE),
                    selected ? NAV_TEXT_ON_TYPE : NAV_TEXT_TYPE,
                    selected ? Colors.TEXT_PRIMARY : Colors.TEXT_SECONDARY, selected ? 600 : 500);
            if (on) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(Colors.BRAND_PRIMARY);
                float ux = left + (w - TOPBAR_UNDERLINE_W) / 2f;
                c.drawRoundRect(ux, TOPBAR_UNDERLINE_Y, ux + TOPBAR_UNDERLINE_W,
                        TOPBAR_UNDERLINE_Y + TOPBAR_UNDERLINE_H,
                        TOPBAR_UNDERLINE_H, TOPBAR_UNDERLINE_H, p);
            }
        }
        drawSearchButton(c);
        drawMusicChip(c);
        drawClock(c, TOPBAR_CLOCK_RIGHT, barBaseline(CLOCK_TYPE));
    }

    /** 大厅顶栏音乐条几何（画板/设计单位）：右侧搜索按钮左边 24，宽 320。 */
    private float musicChipLeft() {
        return TOPBAR_SEARCH_RIGHT - TOPBAR_SEARCH_W - 24f * BOARD_TO_DESIGN - 320f * BOARD_TO_DESIGN;
    }

    private float musicChipWidth() { return 320f * BOARD_TO_DESIGN; }

    /** 顶栏音乐条命中（同样按滚动后的内容坐标判定；无队列时仍可点）。 */
    private boolean hallMusicAt(float x, float y) {
        float yy = y + menuScroll;
        if (yy < 0f || yy > TOPBAR_H) return false;
        if (yy < TOPBAR_SEARCH_Y || yy > TOPBAR_SEARCH_Y + TOPBAR_SEARCH_H) return false;
        float left = musicChipLeft();
        return x >= left && x <= left + musicChipWidth();
    }

    /** 大厅顶栏音乐条（始终保留入口；可聚焦，单击/OK 打开音乐控制面板）。 */
    private void drawMusicChip(Canvas c) {
        MusicQueue.MusicSnapshot snap = MusicHub.snapshot(getContext());
        hall.setMusicSlot(true);
        pauseDialog.musicBar().set(snap);
        boolean focused = hall.tabFocused() && hall.musicFocused();
        pauseDialog.musicBar().drawCompact(c, musicChipLeft(), TOPBAR_SEARCH_Y,
                musicChipWidth(), TOPBAR_SEARCH_H, focused);
    }

    /* ---------------- v0.5.5.3：大厅音乐控制面板（顶栏音乐条单击 / OK） ---------------- */

    private void openMusicPanel() {
        MusicQueue.MusicSnapshot snap = MusicHub.snapshot(getContext());
        MusicLibrary lib = MusicHub.libraryState();
        java.util.List<MusicPanel.Source> sources = new java.util.ArrayList<MusicPanel.Source>();
        for (tv.wanban.service.market.SourceStore.Entry entry : tv.wanban.service.market.SourceStore.get(getContext()).list("music")) {
            if (entry.enabled) sources.add(new MusicPanel.Source(entry.id, entry.name, entry.url));
        }
        if (!lib.loading && !sources.isEmpty()) {
            MusicPanel.Source source = sources.get(0);
            for (MusicPanel.Source candidate : sources) if (candidate.id.equals(lib.sourceId)) source = candidate;
            MusicHub.browseSource(getContext(), source.url, source.id, source.name);
            lib = MusicHub.libraryState();
        }
        if (sources.isEmpty()) lib = MusicLibrary.empty();
        sources.add(0,new MusicPanel.Source(MusicHub.FAVORITES_ID,"★ 我的收藏",""));
        musicPanel.setSources(sources);
        musicPanel.configureSurface(surface.width,surface.height,television);
        musicPanel.open(snap, lib);
        inputRouter.reset();
        invalidate();
    }

    private void closeMusicPanel() {
        musicPanel.close();
        inputRouter.reset();
        invalidate();
    }

    /** 大厅音乐面板里选歌单：切换并播放该歌单（在同一源的歌单间切换，不跨源）。 */
    private void playMusicPlaylist(int index) {
        MusicLibrary lib = MusicHub.libraryState();
        if (index < 0 || index >= lib.size()) return;
        tv.wanban.service.music.MusicPlaylist playlist=lib.playlists.get(index);
        if(playlist.kind!=tv.wanban.service.music.MusicPlaylist.KIND_DIRECT
                &&playlist.kind!=tv.wanban.service.music.MusicPlaylist.KIND_LOCAL){
            musicPanel.openTracks(playlist);MusicHub.browsePlaylist(getContext(),index);inputRouter.reset();invalidate();return;
        }
        String name = lib.playlists.get(index).title;
        boolean same = index == lib.current && MusicHub.snapshot(getContext()).hasQueue;
        MusicHub.playPlaylist(getContext(), index);
        if (!same) showToast("正在载入歌单「" + name + "」…");
        musicPanel.update(MusicHub.snapshot(getContext()), MusicHub.libraryState());
        invalidate();
    }

    /** 执行音乐面板动作（与暂停面板音乐条同一套 MusicHub 入口）。 */
    private void applyMusicAction(int action) {
        switch (action) {
            case MusicBar.ACTION_PREV:
                MusicHub.prev(getContext());
                break;
            case MusicBar.ACTION_FAV:
                MusicHub.favoriteToggle(getContext());
                showToast(MusicHub.snapshot(getContext()).favorite ? "已收藏当前曲目" : "已取消收藏");
                break;
            case MusicBar.ACTION_TOGGLE:
                if(!MusicHub.snapshot(getContext()).hasQueue)MusicHub.playFromPause(getContext());
                else MusicHub.toggle(getContext());
                break;
            case MusicBar.ACTION_NEXT:
                MusicHub.next(getContext());
                break;
            case MusicBar.ACTION_STOP:
                MusicHub.stop(getContext());
                showToast("已结束播放");
                break;
            default: break;
        }
        musicPanel.update(MusicHub.snapshot(getContext()), MusicHub.libraryState());
        invalidate();
    }

    private void handleMusicPanelTouch(MotionEvent event,float x,float y) {
        if(tv.wanban.arcade.BuildConfig.LEGACY_HALL)legacyMusicPanelTouch(event,x,y);
        else handleCompanionTouch(event,musicPanelFocus,x,y);
    }
    private void legacyMusicPanelTouch(MotionEvent event, float x, float y) {
        int action = event.getActionMasked();
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_CANCEL) { inputRouter.reset(); return; }
        if (action == MotionEvent.ACTION_DOWN) {
            InputEvent down = InputEvent.pointer(InputActions.POINTER_DOWN, InputEvent.DOWN,
                    DeviceProfile.MOUSE, x, y, now);
            inputRouter.route(down, musicPanelFocus);
            return;
        }
        if (action != MotionEvent.ACTION_UP) return;
        int hit = musicPanelFocus.hit(x, y);
        if (hit >= 0) performClick();
        InputEvent up = InputEvent.pointer(InputActions.POINTER_UP, InputEvent.UP,
                DeviceProfile.MOUSE, x, y, now);
        inputRouter.route(up, musicPanelFocus);
    }

    /** 文字在顶栏（或任意高度 h 的条）内垂直居中后的基线。 */
    private float barBaseline(UiTokens.TypeToken t) {
        return (TOPBAR_H - t.lineHeight()) / 2f + t.baseline(0f);
    }

    /** 导航条右侧「搜索」胶囊按钮：132×52 r26，bg/surface-alt + 1px border/outline，放大镜 24 + 「搜索」。 */
    private void drawSearchButton(Canvas c) {
        float sx = TOPBAR_SEARCH_RIGHT - TOPBAR_SEARCH_W;
        float sy = TOPBAR_SEARCH_Y;
        float sw = TOPBAR_SEARCH_W, sh = TOPBAR_SEARCH_H, sr = UiTokens.Shape.SEARCH_PILL;
        boolean focused = hall.tabFocused() && hall.searchFocused();
        p.setStyle(Paint.Style.FILL);
        p.setColor(focused ? Colors.BG_SELECTED : Colors.BG_SURFACE_ALT);
        c.drawRoundRect(sx, sy, sx + sw, sy + sh, sr, sr, p);
        if (focused) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(FOCUS_STROKE);
            p.setColor(Colors.BRAND_PRIMARY);
            c.drawRoundRect(sx - FOCUS_STROKE / 2f, sy - FOCUS_STROKE / 2f,
                    sx + sw + FOCUS_STROKE / 2f, sy + sh + FOCUS_STROKE / 2f, sr, sr, p);
        } else {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1f);
            p.setColor(Colors.BORDER_OUTLINE);
            c.drawRoundRect(sx + 0.5f, sy + 0.5f, sx + sw - 0.5f, sy + sh - 0.5f, sr, sr, p);
        }
        p.setStyle(Paint.Style.FILL);
        float cy = sy + sh / 2f;
        int fg = focused ? Colors.TEXT_PRIMARY : Colors.TEXT_SECONDARY;
        drawMagnifier(c, sx + 38f * BOARD_TO_DESIGN, cy - 2f * BOARD_TO_DESIGN,
                24f * BOARD_TO_DESIGN, fg);
        float base = sy + (sh - SEARCH_BTN_TYPE.lineHeight()) / 2f + SEARCH_BTN_TYPE.baseline(0f);
        text(c, "搜索", sx + 56f * BOARD_TO_DESIGN, base, SEARCH_BTN_TYPE, fg, 500);
    }

    /* ---------------- 自定义源页签行（§14.12） ---------------- */

    /** 页签胶囊画板几何：176×56 r999，间距 16，位于页头分割线下方 y=272。 */
    private static final float SOURCE_TAB_Y = 272f * BOARD_TO_DESIGN;
    private static final float SOURCE_TAB_W = 176f * BOARD_TO_DESIGN;
    private static final float SOURCE_TAB_H = 56f * BOARD_TO_DESIGN;
    private static final float SOURCE_TAB_GAP = 16f * BOARD_TO_DESIGN;
    private static final UiTokens.TypeToken SOURCE_TAB_TYPE = UiTokens.Type.TV_BODY_S.withWeight(500);

    /** 当前单源源配置声明的 tabs；未选单源或源未声明 → null。 */
    private MarketLayout.Tab[] currentSourceTabs() {
        if (marketSourceId == null || MarketLayout.ALL.equals(marketSourceId) || marketSources == null) {
            return null;
        }
        MarketSources.Source s = marketSources.byId(marketSourceId);
        if (s == null || !s.hasTabs()) return null;
        MarketLayout.Tab[] out = new MarketLayout.Tab[s.tabs.length];
        for (int i = 0; i < s.tabs.length; i++) {
            MarketSources.Tab t = s.tabs[i];
            out[i] = new MarketLayout.Tab(t.label, t.split, t.games);
        }
        return out;
    }

    private void drawSourceTabs(Canvas c) {
        MarketLayout.Tab[] tabs = currentSourceTabs();
        if (tabs == null || tabs.length == 0) return;
        float y = SOURCE_TAB_Y;
        for (int i = 0; i < tabs.length; i++) {
            float x = CONTENT_LEFT + i * (SOURCE_TAB_W + SOURCE_TAB_GAP);
            boolean selected = i == hall.sourceTab();
            boolean focused = hall.sourceTabFocused() && i == hall.focusedSourceTab();
            p.setStyle(Paint.Style.FILL);
            p.setColor(selected ? Colors.BRAND_PRIMARY : (focused ? Colors.BG_SELECTED : Colors.BG_SURFACE_ALT));
            c.drawRoundRect(x, y, x + SOURCE_TAB_W, y + SOURCE_TAB_H, UiTokens.Shape.PILL,
                    UiTokens.Shape.PILL, p);
            if (!selected) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1f);
                p.setColor(Colors.BORDER_OUTLINE);
                c.drawRoundRect(x + 0.5f, y + 0.5f, x + SOURCE_TAB_W - 0.5f, y + SOURCE_TAB_H - 0.5f,
                        UiTokens.Shape.PILL, UiTokens.Shape.PILL, p);
            }
            if (focused) {
                float s = FOCUS_STROKE;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(s);
                p.setColor(Colors.BRAND_PRIMARY);
                c.drawRoundRect(x - s / 2f, y - s / 2f, x + SOURCE_TAB_W + s / 2f, y + SOURCE_TAB_H + s / 2f,
                        UiTokens.Shape.PILL, UiTokens.Shape.PILL, p);
            }
            p.setStyle(Paint.Style.FILL);
            UiTokens.TypeToken type = selected ? SOURCE_TAB_TYPE.withWeight(600) : SOURCE_TAB_TYPE;
            textCenteredAt(c, tabs[i].label, x + SOURCE_TAB_W / 2f,
                    y + (SOURCE_TAB_H - type.lineHeight()) / 2f + type.baseline(0f),
                    type, selected ? Colors.BG_BASE : (focused ? Colors.TEXT_PRIMARY : Colors.TEXT_SECONDARY), type.weight);
        }
    }

    /** 页签行命中（含滚动偏移）：返回页签下标，未命中 -1。 */
    private int marketSourceTabAt(float x, float y) {
        MarketLayout.Tab[] tabs = currentSourceTabs();
        if (tabs == null || tabs.length == 0) return -1;
        float yy = y + menuScroll;
        if (yy < SOURCE_TAB_Y || yy > SOURCE_TAB_Y + SOURCE_TAB_H) return -1;
        for (int i = 0; i < tabs.length; i++) {
            float left = CONTENT_LEFT + i * (SOURCE_TAB_W + SOURCE_TAB_GAP);
            if (x >= left && x <= left + SOURCE_TAB_W) return i;
        }
        return -1;
    }

    /** 放大镜图标：圆环 + 45° 手柄（24px 基准，同 §14.10 空态放大镜比例）。 */
    private void drawMagnifier(Canvas c, float cx, float cy, float size, int color) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(size * 0.11f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(color);
        float r = size * 0.32f;
        float ox = cx - size * 0.08f, oy = cy - size * 0.08f;
        c.drawCircle(ox, oy, r, p);
        float hx = ox + r * 0.72f, hy = oy + r * 0.72f;
        c.drawLine(hx, hy, cx + size * 0.42f, cy + size * 0.42f, p);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStyle(Paint.Style.FILL);
    }

    /** 导航项按实际文字量取宽，避免三项等宽时视觉间距不均。 */
    private float navItemWidth(int tab) {
        p.setTextSize(NAV_TEXT_TYPE.size());
        p.setTypeface(NAV_TEXT_TYPE.typeface());
        return p.measureText(HallModel.title(tab));
    }

    /** 导航项左线：首项左线固定 + 每项实测字宽 + 固定间距顺排。 */
    private float navItemLeft(int tab) {
        int index = Math.max(0, Math.min(HallModel.TAB_COUNT - 1, tab));
        float x = TOPBAR_NAV_X;
        for (int i = 0; i < index; i++) x += navItemWidth(i) + TOPBAR_NAV_GAP;
        return x;
    }

    /**
     * 顶部导航命中：项宽度按实际文字量算，左右各留 TOPBAR_HIT_PAD；没命中返回 -1。
     * 顶栏会随内容滚走，命中判定要把 menuScroll 加回去——滚下去后点不到看不见的 tab。
     */
    private int hallTabAt(float x, float y) {
        float yy = y + menuScroll;
        if (yy < 0f || yy > TOPBAR_H) return -1;
        for (int i = 0; i < HallModel.TAB_COUNT; i++) {
            float left = navItemLeft(i);
            if (x >= left - TOPBAR_HIT_PAD && x <= left + navItemWidth(i) + TOPBAR_HIT_PAD) return i;
        }
        return -1;
    }

    /** 顶栏「搜索」胶囊按钮命中（同样按滚动后的内容坐标判定）。 */
    private boolean hallSearchAt(float x, float y) {
        float yy = y + menuScroll;
        if (yy < 0f || yy > TOPBAR_H) return false;
        float sx = TOPBAR_SEARCH_RIGHT - TOPBAR_SEARCH_W;
        return x >= sx && x <= sx + TOPBAR_SEARCH_W
                && yy >= TOPBAR_SEARCH_Y && yy <= TOPBAR_SEARCH_Y + TOPBAR_SEARCH_H;
    }

    /** 页面标题 + 页头分割线（v2 §14.3：标题顶边 132、分割线 244）。 */
    private void drawPageHead(Canvas c) {
        int tab = hall.tab();
        String title = tab == HallModel.TAB_MINE && managingApps ? (updatesOnly ? "可更新" : "应用管理") : HallModel.title(tab);
        text(c, title, CONTENT_LEFT, PAGE_TITLE_TYPE.baseline(PAGE_TITLE_TOP),
                PAGE_TITLE_TYPE, Colors.TEXT_PRIMARY, 700);
        /* 0.5.2.8 反馈 4：市场源下方的小提示（共 N 款内容）去掉，不再留。 */
        if (tab == HallModel.TAB_MARKET) drawMarketHeadButtons(c);
        /* v0.5.3.2：「我的」页头右侧直接放「▶ 直播」入口，不再走 adb 调试拉起。 */
        if (tab == HallModel.TAB_MINE) drawLiveHeadButton(c);
        if (tab != HallModel.TAB_SETTINGS) {
            drawHeadButton(c, discoveryButtonLeft(), DISCOVERY_BTN_W,
                    DiscoveryFilter.LABELS[discoveryFilter] + " · 管理", hallFocus.discoveryFocused());
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(Colors.BORDER_OUTLINE);
        c.drawRect(CONTENT_LEFT, PAGE_LINE_Y, CONTENT_RIGHT, PAGE_LINE_Y + PAGE_LINE_H, p);
    }

    /* 页头源切换按钮几何（画板 px）：y=142 高 56，右缘对齐内容区右缘 1792（配置按钮已按反馈 3 移除）。 */
    private static final float HEAD_BTN_Y = 142f * BOARD_TO_DESIGN;
    private static final float HEAD_BTN_H = 56f * BOARD_TO_DESIGN;
    private static final float HEAD_BTN_SRC_RIGHT = 1792f * BOARD_TO_DESIGN;
    private static final float HEAD_BTN_SRC_MIN_W = 260f * BOARD_TO_DESIGN;
    private static final float HEAD_BTN_SRC_MAX_W = 420f * BOARD_TO_DESIGN;
    private static final UiTokens.TypeToken HEAD_BTN_TYPE = UiTokens.Type.TV_LABEL_M;

    /** 市场页头源切换按钮：`市场源：X ▾`（260×56，源名长时加宽，上限 420），右对齐内容区右缘。 */
    private void drawMarketHeadButtons(Canvas c) {
        String label = "市场源：" + marketSourceName() + " ▾";
        float srcW = marketSourceBtnWidth();
        float srcX = HEAD_BTN_SRC_RIGHT - srcW;
        drawHeadButton(c, srcX, srcW, label, hall.sourceButtonFocused());
        marketSourceBtnLeft = srcX;
        marketSourceBtnW = srcW;
    }

    private float marketSourceBtnWidth() {
        String label = "市场源：" + marketSourceName() + " ▾";
        p.setTextSize(HEAD_BTN_TYPE.size());
        p.setTypeface(HEAD_BTN_TYPE.typeface());
        float need = p.measureText(label) + 40f * BOARD_TO_DESIGN;
        return Math.max(HEAD_BTN_SRC_MIN_W, Math.min(HEAD_BTN_SRC_MAX_W, need));
    }

    /* 最近一次绘制得到的源按钮几何（Canvas 单位），供命中判定复用。 */
    private float marketSourceBtnLeft = HEAD_BTN_SRC_RIGHT - HEAD_BTN_SRC_MIN_W;
    private float marketSourceBtnW = HEAD_BTN_SRC_MIN_W;

    private void drawHeadButton(Canvas c, float x, float w, String label, boolean focused) {
        float y = HEAD_BTN_Y, h = HEAD_BTN_H, r = UiTokens.Shape.HEADER_BUTTON;
        p.setStyle(Paint.Style.FILL);
        p.setColor(focused ? Colors.BG_SELECTED : Colors.BG_SURFACE);
        c.drawRoundRect(x, y, x + w, y + h, r, r, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(focused ? FOCUS_STROKE : 1f);
        p.setColor(focused ? Colors.BRAND_PRIMARY : Colors.BORDER_OUTLINE);
        c.drawRoundRect(x - (focused ? FOCUS_STROKE / 2f : -0.5f), y - (focused ? FOCUS_STROKE / 2f : -0.5f),
                x + w + (focused ? FOCUS_STROKE / 2f : -0.5f), y + h + (focused ? FOCUS_STROKE / 2f : -0.5f), r, r, p);
        p.setStyle(Paint.Style.FILL);
        p.setTextSize(HEAD_BTN_TYPE.size());
        p.setTypeface(HEAD_BTN_TYPE.typeface());
        float tw = p.measureText(label);
        text(c, label, x + (w - tw) / 2f,
                y + (h - HEAD_BTN_TYPE.lineHeight()) / 2f + HEAD_BTN_TYPE.baseline(0f),
                HEAD_BTN_TYPE, focused ? Colors.TEXT_PRIMARY : Colors.TEXT_SECONDARY, focused ? 600 : 500);
    }

    /** 页头源按钮命中（含滚动偏移；只有页头还在屏幕内才可能命中）。 */
    private boolean marketSourceButtonAt(float x, float y) {
        float yy = y + menuScroll;
        if (yy < HEAD_BTN_Y || yy > HEAD_BTN_Y + HEAD_BTN_H) return false;
        float w = marketSourceBtnWidth();
        float left = HEAD_BTN_SRC_RIGHT - w;
        return x >= left && x <= left + w;
    }

    /* 「我的」页头「▶ 直播」入口：与市场源按钮同款几何与焦点态（v0.5.3.2）。 */
    private static final float LIVE_BTN_W = 200f * BOARD_TO_DESIGN;
    private static final String LIVE_BTN_LABEL = "▶ 直播";

    private void drawLiveHeadButton(Canvas c) {
        drawHeadButton(c, HEAD_BTN_SRC_RIGHT - LIVE_BTN_W, LIVE_BTN_W,
                LIVE_BTN_LABEL, hall.liveButtonFocused());
    }

    private static final float DISCOVERY_BTN_W = 380f * BOARD_TO_DESIGN;
    private float discoveryButtonLeft() {
        float rightWidth = hall.tab() == HallModel.TAB_MARKET ? marketSourceBtnWidth() : LIVE_BTN_W;
        return HEAD_BTN_SRC_RIGHT - rightWidth - 24f * BOARD_TO_DESIGN - DISCOVERY_BTN_W;
    }
    private boolean discoveryButtonAt(float x, float y) {
        float yy = y + menuScroll, left = discoveryButtonLeft();
        return hall.tab() != HallModel.TAB_SETTINGS && x >= left && x <= left + DISCOVERY_BTN_W
                && yy >= HEAD_BTN_Y && yy <= HEAD_BTN_Y + HEAD_BTN_H;
    }
    private void openDiscovery() {
        clearCardHold(); inputRouter.reset();
        if (!tv.wanban.arcade.BuildConfig.LEGACY_HALL) {
            contentFilter.device=discoveryFilter;
            java.util.Set<String> categories=new java.util.TreeSet<>();
            for(MarketLayout.Entry e:marketEntries()) categories.add(detailContent(e.id).categoryLabel());
            java.util.List<String> ids=marketSourceIds(), names=marketSourceLabels();
            filters.open(contentFilter,new ArrayList<>(categories),ids.subList(1,ids.size()),names.subList(1,names.size()));
            cShowFocus=showHomeFocus;invalidate();return;
        }
        String[] installed = hallMineIds();
        int updates = 0;
        for (String id : installed) if (isUpdatableEntry(id)) updates++;
        discovery.open(discoveryFilter, managingApps && hall.tab() == HallModel.TAB_MINE,
                installed.length, updates, currentDevicesText());
        invalidate();
    }
    private void closeDiscovery() {
        discovery.close(); inputRouter.reset(); hallFocus.focusDiscovery(); invalidate();
    }
    private void applyDiscoveryChoice(int item) {
        closeDiscovery();
        if (item < 6) {
            discoveryFilter = DiscoveryFilter.normalize(item);
            prefs.edit().putInt("discovery_filter", discoveryFilter).apply();
        } else if (item == DiscoveryPanel.CONNECT) {
            if (phonePadServiceOn) openPhonePad(); else setPhonePadService(true);
            return;
        } else {
            boolean leave = item == DiscoveryPanel.MANAGE && managingApps && hall.tab() == HallModel.TAB_MINE;
            managingApps = !leave;
            updatesOnly = item == DiscoveryPanel.UPDATES;
            // Management must reveal every installed item, including those hidden by an input filter.
            discoveryFilter = DiscoveryFilter.ALL;
            prefs.edit().putInt("discovery_filter", discoveryFilter).apply();
            hall.setTab(HallModel.TAB_MINE);
        }
        hall.setCardIndex(0); menuScroll = 0f;
        hallRefresh(); hallFocus.focusDiscovery(); invalidate();
    }
    private boolean handleDiscoveryKey(int keyCode, KeyEvent event) {
        String token = Keymap.tokenFor(InputSpec.of(InputSpec.HALL), keyCode,
                event != null && GamepadInput.isControllerKeyEvent(event));
        if (token != null && (event == null || event.getRepeatCount() == 0 || InputActions.isMove(token))) {
            inputRouter.route(InputEvent.key(token, InputEvent.DOWN, DeviceProfile.REMOTE, SystemClock.uptimeMillis()), discovery);
        }
        return true;
    }
    private void handleDiscoveryTouch(MotionEvent event, float x, float y) {
        if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) { inputRouter.reset(); return; }
        boolean down = event.getActionMasked() == MotionEvent.ACTION_DOWN;
        if (!down && event.getActionMasked() != MotionEvent.ACTION_UP) return;
        InputEvent input = InputEvent.pointer(down ? InputActions.POINTER_DOWN : InputActions.POINTER_UP,
                down ? InputEvent.DOWN : InputEvent.UP, DeviceProfile.TOUCH, x, y, SystemClock.uptimeMillis());
        inputRouter.route(input, discovery);
    }
    private int currentDeviceBits() {
        int bits = television ? GameMetadata.DEV_REMOTE : GameMetadata.DEV_MOUSE;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice device = InputDevice.getDevice(id);
            if (device == null || device.isVirtual()) continue;
            int sources = device.getSources();
            if ((sources & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                    || (sources & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) bits |= GameMetadata.DEV_GAMEPAD;
            if (device.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC) bits |= GameMetadata.DEV_KEYBOARD;
            if ((sources & InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE
                    || (!television && (sources & InputDevice.SOURCE_TOUCHSCREEN) == InputDevice.SOURCE_TOUCHSCREEN)) bits |= GameMetadata.DEV_MOUSE;
            if ((sources & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD) bits |= GameMetadata.DEV_REMOTE;
        }
        return bits;
    }
    private boolean currentPhonePad() {
        return (!television && phonePadOn) || (phonePadServer != null && phonePadServer.link().connected());
    }
    private String currentDevicesText() {
        int bits = currentDeviceBits();
        StringBuilder out = new StringBuilder("当前：");
        if ((bits & GameMetadata.DEV_REMOTE) != 0) out.append("遥控器 ");
        if ((bits & GameMetadata.DEV_GAMEPAD) != 0) out.append("手柄 ");
        if ((bits & GameMetadata.DEV_KEYBOARD) != 0) out.append("键盘 ");
        if ((bits & GameMetadata.DEV_MOUSE) != 0) out.append(television ? "鼠标 " : "触屏/鼠标 ");
        if (currentPhonePad()) out.append("手机手柄");
        if (out.length() == 3) out.append("未识别到输入设备");
        return out.toString().trim();
    }
    private boolean discoveryMatches(String id, boolean market, int available, boolean phone) {
        InputSpec spec = InputSpec.of(id);
        if (market && appLibrary != null) {
            SourceIndex.Item item = appLibrary.item(id);
            if (item != null) spec = item.input;
        }
        RomEntry rom = RomLibrary.entry(id);
        if (rom != null) spec = rom.input;
        boolean matches=DiscoveryFilter.matches(discoveryFilter, available, phone, metaOf(id), spec);
        if(!matches)return false;
        if("favorite".equals(contentFilter.type)&&!hall.favorites().contains(id))return false;
        tv.wanban.service.market.ContentInfo info=detailContent(id);
        String[] sources=appLibrary.item(id)!=null?appLibrary.sourcesOf(id):rom==null?new String[0]:rom.sourceIds.toArray(new String[0]);
        if(rom!=null){java.util.List<String> all=new ArrayList<>(java.util.Arrays.asList(sources));all.add(rom.sourceId);sources=all.toArray(new String[0]);}
        if(isWebEntry(id))sources=new String[]{PersonalLibrary.WEB_SOURCE};
        return contentFilter.matches(info.type,info.kind,info.platform,info.categoryLabel(),sources,isInstalledEntry(id),isUpdatableEntry(id));
    }
    private void recordSuccessfulLaunch(String id) {
        recentPlays.record(id, System.currentTimeMillis());
        prefs.edit().putString("recent_plays_v1", recentPlays.persist()).apply();
        hallDirty = true;
    }

    private boolean liveButtonAt(float x, float y) {
        float yy = y + menuScroll;
        float left = HEAD_BTN_SRC_RIGHT - LIVE_BTN_W;
        return x >= left && x <= HEAD_BTN_SRC_RIGHT
                && yy >= HEAD_BTN_Y && yy <= HEAD_BTN_Y + HEAD_BTN_H;
    }

    /** 从「我的」页头入口直接进入直播页（系统 VideoView 解码，清单来自分发仓库）。 */
    private void openLive() {
        try {
            Intent intent = new Intent();
            intent.setClassName(getContext(), LiveProbeActivity.class.getName());
            intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            getContext().startActivity(intent);
        } catch (Throwable error) {
            hallWarning = "直播入口启动失败，请重试";
            invalidate();
        }
    }

    /* ---------------- 市场源切换弹层（§13.4 单按钮 + 弹层，v2 样式） ---------------- */

    private java.util.List<String> marketSourceIds() {
        ensureSourcesFresh();
        java.util.List<String> out = new java.util.ArrayList<String>();
        out.add(MarketLayout.ALL);
        if (marketSources != null) {
            for (MarketSources.Source s : marketSources.all()) {
                if (s.enabled && !s.devOnly) out.add(s.id);
            }
        }
        return out;
    }

    private java.util.List<String> marketSourceLabels() {
        ensureSourcesFresh();
        java.util.List<String> out = new java.util.ArrayList<String>();
        out.add(MarketLayout.TAB_ALL);
        if (marketSources != null) {
            for (MarketSources.Source s : marketSources.all()) {
                if (s.enabled && !s.devOnly) out.add(s.name);
            }
        }
        return out;
    }

    private void openMarketPicker() {
        if(!tv.wanban.arcade.BuildConfig.LEGACY_HALL){openSourcePanel();return;}
        java.util.List<String> ids = marketSourceIds();
        marketPickerOpen = true;
        marketPickerIndex = Math.max(0, ids.indexOf(marketSourceId == null ? MarketLayout.ALL : marketSourceId));
        hall.setSourceButtonFocused(true);
        invalidate();
    }

    /** 选中源：落盘、回顶、重建市场分节（源页签回到第一个页签），焦点留在源切换按钮。 */
    private void applyMarketSource(String id) {
        sourceCategoryTab=0;
        marketSourceId = id == null ? MarketLayout.ALL : id;
        prefs.edit().putString("market_source", marketSourceId).apply();
        marketPickerOpen = false;
        menuScroll = 0f;
        hall.setMarketTabs(null, 0);
        hall.setCardIndex(0);
        hallRefresh();
        hall.setSourceButtonFocused(true);
        invalidate();
    }

    /* 弹层几何（画板 px）：居中面板 520 宽，行高 72。 */
    private static final float PICKER_W = 520f * BOARD_TO_DESIGN;
    private static final float PICKER_ROW_H = 72f * BOARD_TO_DESIGN;
    private static final float PICKER_PAD = 24f * BOARD_TO_DESIGN;
    private static final float PICKER_HEAD = 88f * BOARD_TO_DESIGN;

    private float pickerTop(int rows) {
        float h = PICKER_HEAD + rows * PICKER_ROW_H + PICKER_PAD;
        return (UiTokens.DESIGN_H - h) / 2f;
    }

    private float pickerLeft() { return (UiTokens.DESIGN_W - PICKER_W) / 2f; }

    private void drawMarketPicker(Canvas c) {
        java.util.List<String> ids = marketSourceIds();
        java.util.List<String> labels = marketSourceLabels();
        int rows = ids.size();
        p.setStyle(Paint.Style.FILL);
        p.setColor(alpha(Colors.OVERLAY_SCRIM, 55f));
        c.drawRect(0f, 0f, UiTokens.DESIGN_W, UiTokens.DESIGN_H, p);
        float left = pickerLeft(), top = pickerTop(rows), w = PICKER_W;
        float h = PICKER_HEAD + rows * PICKER_ROW_H + PICKER_PAD;
        p.setColor(Colors.BG_SURFACE);
        c.drawRoundRect(left, top, left + w, top + h, UiTokens.Shape.SHEET, UiTokens.Shape.SHEET, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1f);
        p.setColor(Colors.BORDER_OUTLINE);
        c.drawRoundRect(left + 0.5f, top + 0.5f, left + w - 0.5f, top + h - 0.5f,
                UiTokens.Shape.SHEET, UiTokens.Shape.SHEET, p);
        p.setStyle(Paint.Style.FILL);
        text(c, "市场源", left + PICKER_PAD, top + (PICKER_HEAD - UiTokens.Type.TV_TITLE_M.lineHeight()) / 2f
                + UiTokens.Type.TV_TITLE_M.baseline(0f), UiTokens.Type.TV_TITLE_M, Colors.TEXT_PRIMARY, 600);
        for (int i = 0; i < rows; i++) {
            float ry = top + PICKER_HEAD + i * PICKER_ROW_H;
            boolean on = i == marketPickerIndex;
            float rx = left + 16f * BOARD_TO_DESIGN, rw = w - 32f * BOARD_TO_DESIGN;
            float r = UiTokens.Shape.GRID_CELL;
            if (on) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(Colors.BG_FOCUS);
                c.drawRoundRect(rx, ry, rx + rw, ry + PICKER_ROW_H, r, r, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                p.setColor(Colors.BRAND_PRIMARY);
                c.drawRoundRect(rx, ry, rx + rw, ry + PICKER_ROW_H, r, r, p);
                p.setStyle(Paint.Style.FILL);
            }
            boolean current = ids.get(i).equals(marketSourceId);
            text(c, labels.get(i), rx + PICKER_PAD,
                    ry + (PICKER_ROW_H - UiTokens.Type.TV_BODY_M.lineHeight()) / 2f
                            + UiTokens.Type.TV_BODY_M.baseline(0f),
                    UiTokens.Type.TV_BODY_M, on ? Colors.TEXT_PRIMARY : Colors.TEXT_SECONDARY, on ? 600 : 400);
            if (current) {
                text(c, "✓", rx + rw - PICKER_PAD - 16f * BOARD_TO_DESIGN,
                        ry + (PICKER_ROW_H - UiTokens.Type.TV_BODY_M.lineHeight()) / 2f
                                + UiTokens.Type.TV_BODY_M.baseline(0f),
                        UiTokens.Type.TV_BODY_M, Colors.BRAND_PRIMARY, 600);
            }
        }
    }

    /**
     * 0.5.2.7 反馈：手机点市场源弹层「立马消失、必须长按」修复。
     * 根因是旧逻辑在 ACTION_DOWN 开弹层、又在同一次手势的 ACTION_UP 按「点在行外」把弹层关掉。
     * 现在统一在抬手（ACTION_UP）触发：弹层外按下的抬手才关闭；弹层内按下的抬手只有落在某一行才切源，
     * 落在标题/内边距或滑出面板则保持弹层常挂，不再闪退。
     */
    private void handleMarketPickerTouch(MotionEvent event, float x, float y) {
        int action = event.getActionMasked();
        java.util.List<String> ids = marketSourceIds();
        float top = pickerTop(ids.size());
        float left = pickerLeft();
        float h = PICKER_HEAD + ids.size() * PICKER_ROW_H + PICKER_PAD;
        if (action == MotionEvent.ACTION_DOWN) {
            marketPickerPressInside = x >= left && x <= left + PICKER_W && y >= top && y <= top + h;
            int row = (int) Math.floor((y - (top + PICKER_HEAD)) / PICKER_ROW_H);
            if (marketPickerPressInside && row >= 0 && row < ids.size() && row != marketPickerIndex) {
                marketPickerIndex = row;
                invalidate();
            }
            return;
        }
        if (action != MotionEvent.ACTION_UP) return;
        boolean startedInside = marketPickerPressInside;
        marketPickerPressInside = false;
        if (!startedInside) {
            marketPickerOpen = false;
            hall.setSourceButtonFocused(true);
            invalidate();
            return;
        }
        int row = (int) Math.floor((y - (top + PICKER_HEAD)) / PICKER_ROW_H);
        if (row < 0 || row >= ids.size()) return;
        String chosen = ids.get(row);
        String oldId = marketSourceId;
        applyMarketSource(chosen);
        if (!chosen.equals(oldId)) showToast("已切换市场源：" + marketSourceName());
    }

    /** 遥控器/键盘在源切换弹层内导航：上下循环选源，OK 应用并回焦点到源切换按钮，Back 只关弹层。 */
    private boolean handleMarketPickerKey(int keyCode, KeyEvent event) {
        boolean repeat = event != null && event.getRepeatCount() > 0;
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (!repeat) {
                marketPickerOpen = false;
                hall.setSourceButtonFocused(true);
                invalidate();
            }
            return true;
        }
        java.util.List<String> ids = marketSourceIds();
        int n = ids.size();
        if (n <= 0) { marketPickerOpen = false; invalidate(); return true; }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (!repeat) {
                int delta = keyCode == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
                marketPickerIndex = ((marketPickerIndex + delta) % n + n) % n;
                invalidate();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || keyCode == KeyEvent.KEYCODE_BUTTON_A) {
            if (!repeat) applyMarketSource(ids.get(marketPickerIndex));
            return true;
        }
        return true; /* 其余按键一律由模态弹层吃掉，不穿透到背后卡片 */
    }

    /** 源切换弹层悬停：只更新弹层内高亮行，不让背后大厅模型移动焦点。 */
    private boolean handleMarketPickerHover(float x, float y) {
        java.util.List<String> ids = marketSourceIds();
        float top = pickerTop(ids.size());
        float left = pickerLeft();
        int row = -1;
        if (x >= left && x <= left + PICKER_W) {
            int r = (int) Math.floor((y - (top + PICKER_HEAD)) / PICKER_ROW_H);
            if (r >= 0 && r < ids.size()) row = r;
        }
        if (row >= 0 && row != marketPickerIndex) {
            marketPickerIndex = row;
            invalidate();
        }
        updatePointerIcon(row >= 0);
        return true;
    }

    /** 0.5.2.8 反馈 4：页头右侧辅助文案已按反馈不再绘制；方法体保留供历史测试核对文案口径。 */
    private String pageSubtitle(int tab) {
        if (tab == HallModel.TAB_MARKET)
            return "共 " + hall.ids().length + " 款内容 · 下载后进入「我的」";
        return "";
    }

    /* v0.2.6.4: 左侧竖排 rail 已被顶部横向导航取代，相关绘制整体移除。 */

    /** 卡片副标题（旧封面卡的元信息行；v2 卡片层不再显示，保留给弹窗/详情使用）。 */
    private String cardSubtitle(String gameId) {
        if (WebGameModule.isWeb(gameId)) return WebGameModule.cardText(gameId);
        if (dexRuntime.isApp(gameId)) return appLibrary.cardText(gameId);
        return library.cardText(gameId);
    }

    /** 「我的」页（v2 §14.1）：收藏 → 全部两区，同一套 6 列统一图标卡栅格；标题不显示数量。 */
    private void drawSections(Canvas c) {
        drawHallSections(c, updatesOnly && managingApps ? "没有可更新的小应用" : discoveryFilter != DiscoveryFilter.ALL
                ? "没有符合设备条件的内容，可在「筛选与管理」切换设备或连接手机手柄" : "这一栏还是空的：到「市场」下载内容");
    }

    /** 市场页（v2 §14.1 / §14.10 / §14.12）：多节（应用 / 游戏、单源分类、自定义源页签）共用同一绘制。 */
    private void drawMarketGrid(Canvas c) {
        drawHallSections(c, discoveryFilter == DiscoveryFilter.ALL ? "市场还没有可下载的内容"
                : "没有符合设备条件的内容，可切换设备筛选或连接手机手柄");
    }

    private void drawHallSections(Canvas c, String emptyHint) {
        String[] ids = hall.ids();
        if (ids.length == 0) {
            drawEmptyHint(c, emptyHint);
            return;
        }
        /* 可见列表画满整屏；MENU_BOTTOM 仅用于焦点与滚动安全区，不能当绘制下边界。
         * 画布已 translate(0, -menuScroll)，可见内容坐标为 [menuScroll, menuScroll + H]。
         * 800+ 条市场里每帧只画约 30 张可见卡，而不是全量 800 张。 */
        float visTop = menuScroll - 12f;
        float visBottom = menuScroll + H + 12f;
        for (HallModel.Section s : hall.sections()) {
            if (s.hasTitle() && s.titleY + SECTION_TITLE_TYPE.lineHeight() >= visTop
                    && s.titleY <= visBottom) {
                drawSectionHead(c, s.title, s.titleY);
            }
            for (int i = s.start; i < s.start + s.count; i++) {
                float top = hall.cardY(i);
                if (top > visBottom) break;
                if (top + GameCatalog.ROW_H < visTop) continue;
                drawUnifiedCard(c, i, ids[i]);
            }
        }
    }

    private void drawEmptyHint(Canvas c, String hint) {
        text(c, hint, CONTENT_LEFT, UiTokens.Type.TV_BODY_M.baseline(GameCatalog.ROW_TOP),
                UiTokens.Type.TV_BODY_M, Colors.TEXT_SECONDARY, 400);
    }

    /** 分区标题（v2：type/tv/headline-m 40/56 600，不显示数量）。topY 为标题顶边。 */
    private void drawSectionHead(Canvas c, String title, float topY) {
        text(c, title, CONTENT_LEFT, SECTION_TITLE_TYPE.baseline(topY),
                SECTION_TITLE_TYPE, Colors.TEXT_PRIMARY, 600);
    }

    /**
     * v2 统一图标卡（§14.2 / §14.4 / §14.5 / §14.6）：
     * 长条背景块 240×136 r32（中性面或回退深色纯色填充，v0.5.3.4 去掉块与图标内描边），
     * 方形图标 112 r28 居中（自带图标位图 / 回退亮色 + 名称首字 60px），
     * 名称在块下 16（type/tv/title-s 28/40，默认 text/secondary 500、焦点 text/primary 600），
     * 状态只留：可更新 12px 红点、下载中底部 200×5 进度条、失败 20px 红底 !。
     */
    private void drawUnifiedCard(Canvas c, int index, String gameId) {
        boolean focus = !hall.tabFocused() && !hall.sourceTabFocused()
                && !hall.sourceButtonFocused() && !hall.liveButtonFocused()
                && !hallFocus.discoveryFocused() && hall.cardIndex() == index;
        float x = hall.cardX(index);
        float y = hall.cardY(index) - (focus ? FOCUS_LIFT : 0f);
        drawUnifiedCardAt(c, gameId, x, y, focus);
    }

    /* ---- 0.5.2.7 小应用 icon / cover 图片解析（走市场源 repo + 磁盘缓存） ---- */

    private tv.wanban.service.market.AppArtwork appArtwork;

    private tv.wanban.service.market.AppArtwork art() {
        if (appArtwork == null) {
            appArtwork = appLibrary == null
                    ? new tv.wanban.service.market.AppArtwork(getContext())
                    : appLibrary.artwork();
            appArtwork.setOnImageReady(new Runnable() {
                @Override public void run() { invalidate(); }
            });
        }
        return appArtwork;
    }

    private android.graphics.Bitmap marketIconBitmap(String gameId) {
        if (appLibrary != null && gameId != null) {
            SourceIndex.Item it = appLibrary.item(gameId);
            if (it != null && !it.iconUrl.isEmpty()) {
                android.graphics.Bitmap b = art().bitmap(it.iconUrl, it.iconUrlFallback, 256);
                if (b != null) return b;
            }
        }
        return coverBitmap(WebGameModule.iconAsset(gameId));
    }

    private android.graphics.Bitmap marketCoverBitmap(String gameId, int maxDim) {
        if (appLibrary != null && gameId != null) {
            SourceIndex.Item it = appLibrary.item(gameId);
            if (it != null && !it.coverUrl.isEmpty()) {
                android.graphics.Bitmap b = art().bitmap(it.coverUrl, it.coverUrlFallback, maxDim);
                if (b != null) return b;
            }
        }
        return coverBitmap(WebGameModule.coverAsset(gameId));
    }

    /** 统一图标卡绘制（显式坐标；搜索页结果卡也复用同一渲染）。 */
    private void drawUnifiedCardAt(Canvas c, String gameId, float x, float y, boolean focus) {
        GameMetadata meta = metaOf(gameId);
        if (meta == null) return;
        String name = entryDisplayName(gameId);
        float w = GameCatalog.PLATE_W, h = GameCatalog.PLATE_H, r = GameCatalog.PLATE_RADIUS;
        /* 0.5.4.1：小应用网格卡默认用底部封面；文字 icon 不再画方形底块与描边，
         * 无封面时直接落到封面同款底部色块上，透明图标（带 alpha）叠在封面/色块上也支持。
         * 卡片列表封面按 512 解码即可清晰显示（块宽约 240px），避免解码 1024 大图撑爆内存缓存。 */
        android.graphics.Bitmap coverArt = marketCoverBitmap(gameId, 512);
        android.graphics.Bitmap ownIcon = marketIconBitmap(gameId);
        int plate = UiTokens.fallbackPlate(name);

        /* 1) 底部色块：纯色；焦点主色光晕用三层外扩半透明描边实现（硬件加速下无需 setShadowLayer）。 */
        if (focus) {
            float[] radii = {18f, 11f, 6f};
            float[] alphas = {9f, 14f, 20f};
            p.setStyle(Paint.Style.STROKE);
            for (int g = 0; g < radii.length; g++) {
                float sw = radii[g] * BOARD_TO_DESIGN;
                p.setStrokeWidth(sw);
                p.setColor(alpha(Colors.BRAND_PRIMARY, alphas[g]));
                c.drawRoundRect(x - sw / 2f, y - sw / 2f + 3f * BOARD_TO_DESIGN,
                        x + w + sw / 2f, y + h + sw / 2f + 3f * BOARD_TO_DESIGN,
                        r + sw / 2f, r + sw / 2f, p);
            }
            p.setStyle(Paint.Style.FILL);
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(plate);
        c.drawRoundRect(x, y, x + w, y + h, r, r, p);

        if (coverArt != null) {
            /* 默认封面铺满；后续配置了透明 icon 时直接叠在封面上，不加底块 / 描边 */
            drawBitmapInRoundRect(c, coverArt, x, y, w, h, r, true);
            if (ownIcon != null && isTransparentIcon(ownIcon)) {
                float ix = x + (w - GameCatalog.ICON_SIZE) / 2f;
                float iy = y + (h - GameCatalog.ICON_SIZE) / 2f;
                drawBitmapInRoundRect(c, ownIcon, ix, iy, GameCatalog.ICON_SIZE, GameCatalog.ICON_SIZE,
                        GameCatalog.ICON_RADIUS, false);
            }
        } else if (ownIcon != null) {
            /* 无封面：透明图标 / 普通图标都直接画在底部色块上，不再另铺方形底块或描边 */
            float ix = x + (w - GameCatalog.ICON_SIZE) / 2f;
            float iy = y + (h - GameCatalog.ICON_SIZE) / 2f;
            drawBitmapInRoundRect(c, ownIcon, ix, iy, GameCatalog.ICON_SIZE, GameCatalog.ICON_SIZE,
                    GameCatalog.ICON_RADIUS, false);
        } else if (!name.isEmpty()) {
            /* 无图文字 icon：去掉背景块与描边，首字直接居中落在底部色块上 */
            String letter = name.substring(0, 1);
            UiTokens.TypeToken letterType = new UiTokens.TypeToken(600,
                    GameCatalog.FALLBACK_LETTER_SIZE / BOARD_TO_DESIGN, 72f);
            float base = y + (h - letterType.lineHeight()) / 2f + letterType.baseline(0f);
            textCenteredAt(c, letter, x + w / 2f, base, letterType, Colors.TEXT_PRIMARY, 600);
        }

        /* 3) 状态标记（§14.6）：右上红点 / 进度条 / 失败圆点 !。 */
        drawCardStatus(c, gameId, x, y, w, h);

        /* 4) 焦点外描边 4px brand/primary（Outside）。 */
        if (focus) {
            float s = FOCUS_STROKE;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(s);
            p.setColor(Colors.BRAND_PRIMARY);
            c.drawRoundRect(x - s / 2f, y - s / 2f, x + w + s / 2f, y + h + s / 2f,
                    r + s / 2f, r + s / 2f, p);
            p.setStyle(Paint.Style.FILL);
        }

        /* 5) 名称：块下 16，单行居中，超长单行省略（§15.2）。 */
        UiTokens.TypeToken nameType = focus ? GameCatalog.NAME_TYPE.withWeight(600) : GameCatalog.NAME_TYPE;
        String shown = fitTextTypeface(name, nameType, w);
        float nameTop = y + h + GameCatalog.NAME_GAP;
        textCenteredAt(c, shown, x + w / 2f, nameType.baseline(nameTop), nameType,
                focus ? Colors.TEXT_PRIMARY : Colors.TEXT_SECONDARY, nameType.weight);
    }

    /** 透明图标判定：带 alpha 通道且角部存在透明像素，可叠在封面 / 底部色块上而不加底块。 */
    private boolean isTransparentIcon(android.graphics.Bitmap b) {
        if (b == null || !b.hasAlpha()) return false;
        int w = b.getWidth(), h = b.getHeight();
        if (w <= 0 || h <= 0) return false;
        try {
            return android.graphics.Color.alpha(b.getPixel(0, 0)) < 255
                    || android.graphics.Color.alpha(b.getPixel(w - 1, 0)) < 255
                    || android.graphics.Color.alpha(b.getPixel(0, h - 1)) < 255
                    || android.graphics.Color.alpha(b.getPixel(w - 1, h - 1)) < 255;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 统一图标卡状态标记（§14.6）：未下载/已安装无标记；可更新红点、下载中进度条、失败 !。 */
    private void drawCardStatus(Canvas c, String gameId, float x, float y, float w, float h) {
        int state = cardState(gameId);
        if (state == HallCardText.UPDATABLE) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Colors.STATUS_NOTIFY);
            float d = GameCatalog.DOT_SIZE;
            float cx = x + w - GameCatalog.DOT_INSET_RIGHT - d / 2f;
            float cy = y + GameCatalog.DOT_INSET_TOP + d / 2f;
            c.drawCircle(cx, cy, d / 2f, p);
        } else if (state == HallCardText.DOWNLOADING) {
            int pct = cardPercent(gameId);
            float bw = GameCatalog.BAR_W, bh = GameCatalog.BAR_H;
            float bx = x + (w - bw) / 2f;
            float by = y + h - GameCatalog.BAR_INSET_BOTTOM - bh;
            float br = bh / 2f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(alpha(Colors.OVERLAY_WHITE, 16f));
            c.drawRoundRect(bx, by, bx + bw, by + bh, br, br, p);
            float fill = bw * Math.max(0, Math.min(100, pct)) / 100f;
            if (fill > 0f) {
                p.setColor(alpha(Colors.OVERLAY_WHITE, 100f));
                c.drawRoundRect(bx, by, bx + Math.max(bh, fill), by + bh, br, br, p);
            }
        } else if (state == HallCardText.FAILED) {
            float d = GameCatalog.FAIL_SIZE;
            float cx = x + w - GameCatalog.FAIL_INSET_RIGHT - d / 2f;
            float cy = y + GameCatalog.DOT_INSET_TOP + d / 2f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(Colors.STATUS_NOTIFY);
            c.drawCircle(cx, cy, d / 2f, p);
            UiTokens.TypeToken mark = new UiTokens.TypeToken(700, 14f, 14f);
            textCenteredAt(c, "!", cx, cy + mark.size() * 0.36f, mark, Colors.TEXT_PRIMARY, 700);
        }
    }

    /** 卡片状态（§14.6 口径）：小应用走 AppLibrary，FC 走 RomLibrary，其余内容视为就绪。 */
    private int cardState(String gameId) {
        if (dexRuntime.isApp(gameId)) return appLibrary.state(gameId);
        if (RomLibrary.isFc(gameId)) return library.state(gameId);
        return isInstalledEntry(gameId)?HallCardText.READY:HallCardText.MISSING;
    }

    private int cardPercent(String gameId) {
        if (dexRuntime.isApp(gameId)) return appLibrary.percent(gameId);
        if (RomLibrary.isFc(gameId)) return library.percent(gameId);
        return 0;
    }

    /** 按字族 + 样式宽度截断并追加省略号（单行）。 */
    private String fitTextTypeface(String s, UiTokens.TypeToken type, float maxW) {
        String str = s == null ? "" : s;
        p.setTextSize(type.size());
        p.setTypeface(type.typeface());
        if (p.measureText(str) <= maxW) return str;
        for (int n = str.length() - 1; n > 0; n--) {
            String cut = str.substring(0, n) + "…";
            if (p.measureText(cut) <= maxW) return cut;
        }
        return "…";
    }

    /** 按传入中心点横向居中的语义字阶文字。 */
    private void textCenteredAt(Canvas c, String s, float centerX, float baseline,
                                UiTokens.TypeToken type, int color, int weight) {
        p.setColor(color);
        p.setTextSize(type.size());
        p.setTypeface(type == null ? UiTokens.typefaceForWeight(weight) : type.typeface());
        c.drawText(s, centerX - p.measureText(s) / 2f, baseline, p);
    }

    /**
     * v0.3.0.11：把位图按圆角矩形裁切后画到指定位置。
     *
     * @param crop true = 居中裁切；false = 直接缩放铺满（正方形图标）。
     */
    private void drawBitmapInRoundRect(Canvas c, android.graphics.Bitmap bmp,
                                       float x, float y, float w, float h,
                                       float radius, boolean crop) {
        if (bmp == null || w <= 0f || h <= 0f) return;
        android.graphics.Path path = new android.graphics.Path();
        path.addRoundRect(new android.graphics.RectF(x, y, x + w, y + h), radius, radius,
                android.graphics.Path.Direction.CW);
        c.save();
        c.clipPath(path);
        android.graphics.Rect dst = new android.graphics.Rect(
                Math.round(x), Math.round(y), Math.round(x + w), Math.round(y + h));
        float bw = bmp.getWidth(), bh = bmp.getHeight();
        if (crop && bw > 0f && bh > 0f) {
            float scale = Math.max(w / bw, h / bh);
            float sw = w / scale, sh = h / scale;
            float left = (bw - sw) / 2f, top = (bh - sh) / 2f;
            android.graphics.Rect src = new android.graphics.Rect(
                    Math.round(left), Math.round(top),
                    Math.round(left + sw), Math.round(top + sh));
            c.drawBitmap(bmp, src, dst, coverPaint);
        } else {
            c.drawBitmap(bmp, null, dst, coverPaint);
        }
        c.restore();
    }

    /** 读 assets 里的图标素材并按路径缓存；资源缺失或解码失败时静默退回占位绘制。 */
    private android.graphics.Bitmap coverBitmap(String assetPath) {
        if (assetPath == null || assetPath.isEmpty()) return null;
        android.graphics.Bitmap cached = coverCache.get(assetPath);
        if (cached != null) return cached;
        if (coverMissing.contains(assetPath)) return null;
        java.io.InputStream in = null;
        try {
            in = getContext().getAssets().open(assetPath);
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeStream(in);
            if (bmp != null) {
                coverCache.put(assetPath, bmp);
                return bmp;
            }
        } catch (Exception ignored) {
            // 素材缺失不影响大厅其它卡片
        } finally {
            if (in != null) {
                try { in.close(); } catch (Exception ignored) { }
            }
        }
        coverMissing.add(assetPath);
        return null;
    }

    /** 按可用宽度截断并追加省略号；只做度量，不改变调用方的绘制状态（旧弹窗沿用）。 */
    /* ================= 0.5.2.7 左下角弱提示（WeakToast） ================= */

    private final WeakToast weakToasts = new WeakToast();
    private String lastToastWarning = "";

    /** 对外统一入口：任何模块要弹弱提示都调这里；画在最顶层屏幕坐标，不被 16:9 画布裁切。 */
    public void showToast(String text) {
        if (text == null) return;
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return;
        /* 小应用或清单错误文案可能很长，统一限长，避免 WeakToast 存超长文本。 */
        weakToasts.post(trimmed.length() > 120 ? trimmed.substring(0, 120) + "…" : trimmed,
                SystemClock.uptimeMillis());
        invalidate();
    }

    /**
     * 黑色药丸 50% 透明 + 白字，左下角距边留白，5 秒消失；
     * 最新一条贴底（alpha 1.0），上一条往上叠并更透明（0.65 / 0.35），最多 3 条。
     */
    private void drawWeakToasts(Canvas c) {
        if (!hallWarning.equals(lastToastWarning)) {
            lastToastWarning = hallWarning;
            if (hallWarning != null && !hallWarning.isEmpty()) showToast(hallWarning);
        }
        long now = SystemClock.uptimeMillis();
        java.util.List<WeakToast.Item> list = weakToasts.visible(now);
        if (list.isEmpty()) return;
        float d = getResources().getDisplayMetrics().density;
        float pillH = 44f * d, gap = 10f * d, padH = 20f * d, marginL = 28f * d, marginB = 34f * d;
        float textSize = 15f * d;
        /* 手机虚拟按键显示时左下是摇杆/方向键、右下是 A/B，弱提示改落底部中央空隙，避免压键。 */
        boolean padVisible = phonePadVisible();
        float maxTextW = Math.max((padVisible ? 96f : 120f) * d,
                getWidth() * WeakToast.textWidthRatio(padVisible) - padH * 2f);
        p.setShadowLayer(0f, 0f, 0f, 0);
        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.LEFT);
        for (int i = 0; i < list.size(); i++) {
            float factor = WeakToast.ALPHA_FACTORS[Math.min(i, WeakToast.ALPHA_FACTORS.length - 1)];
            String shown = fitText(list.get(i).text, textSize, maxTextW);
            float tw = p.measureText(shown);
            float w = tw + padH * 2f;
            float left = padVisible ? (getWidth() - w) / 2f : marginL;
            float bottom = getHeight() - marginB - i * (pillH + gap);
            float top = bottom - pillH;
            p.setColor(alpha(0xFF000000, 50f * factor));
            c.drawRoundRect(left, top, left + w, bottom, pillH / 2f, pillH / 2f, p);
            p.setColor(alpha(0xFFFFFFFF, 100f * factor));
            p.setTextSize(textSize);
            p.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            c.drawText(shown, left + padH, baselineCenter(p, top, pillH), p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    private static float baselineCenter(Paint paint, float top, float height) {
        Paint.FontMetrics fm = paint.getFontMetrics();
        return top + (height - (fm.descent - fm.ascent)) / 2f - fm.ascent;
    }

    private String fitText(String s, float size, float maxW) {
        String str = s == null ? "" : s;
        p.setTextSize(size);
        p.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        if (p.measureText(str) <= maxW) return str;
        for (int n = str.length() - 1; n > 0; n--) {
            String cut = str.substring(0, n) + "…";
            p.setTextSize(size);
            if (p.measureText(cut) <= maxW) return cut;
        }
        return "…";
    }

    /** 语义字阶文字：显式字重（覆盖 token 默认字重，如品牌字 700）。 */
    private void text(Canvas c, String s, float x, float baseline, UiTokens.TypeToken type,
                      int color, int weight) {
        p.setColor(color);
        p.setTextSize(type.size());
        p.setTypeface(UiTokens.typefaceForWeight(weight));
        c.drawText(s, x, baseline, p);
    }

    /* v0.2.6.4: 旧横排卡片（图标块 + 两行字 + 设备文字）已由 drawHallCard 的分区网格取代。 */


    /* =====================================================================
     * v2 搜索页（§14.10 / DS-07）：输入态 / 结果态 / 空态
     * ===================================================================== */

    /** 进入搜索页：重置输入，焦点默认落左侧键盘首键 A（无右侧最近项时同样可立即输入）。 */
    private boolean migratedSearch(){return searchOpen&&!tv.wanban.arcade.BuildConfig.LEGACY_HALL;}
    private boolean cSurfaceActive(){return !appDialog.visible()&&!phonePadDialog.visible()&&!hallExit.isVisible()
            &&(filters.visible()||contentPanel.visible()||migratedSearch());}
    private void closeContentPanel(){contentPanel.close();inputRouter.reset();invalidate();}
    private void activateMarketTool(int index){
        clearCardHold();inputRouter.reset();
        if(index==0)openTaskPanel();
        else if(index==2)openNewsPanel();
        else openMarketMore();
    }
    private void syncNews(long now) {
        if(hall.tab()!=HallModel.TAB_MARKET)return;
        if(newsStore==null)newsStore=new tv.wanban.service.market.AppNewsStore(getContext());
        boolean enabled=false;
        for(MarketSources.Source source:marketSourcesRegistry().all())if("wanban-apps".equals(source.id)&&source.enabled)enabled=true;
        java.util.List<tv.wanban.service.market.AppNews.Item> visible=new ArrayList<>();
        if(tv.wanban.service.market.AppNews.scope(marketSourceId,enabled)){
            newsStore.refresh(this,false);
            for(tv.wanban.service.market.AppNews.Item item:newsStore.items(System.currentTimeMillis())){
                SourceIndex.Item target=appLibrary.item(item.id);
                if(target!=null&&"wanban-apps".equals(target.sourceId)&&item.version.equals(target.version))visible.add(item);
            }
        }
        newsItems=visible;
        boolean show=!visible.isEmpty();
        if(hall.newsVisible!=show){hall.newsVisible=show;hallDirty=true;newsSlide=0;newsSwitchAt=now+7000;}
        if(show){newsSlide=Math.min(newsSlide,visible.size()-1);
            if(hall.sourceTabFocused()&&hall.focusedSourceTab()==2)newsSwitchAt=now+7000;
            else if(now>=newsSwitchAt){newsSlide=(newsSlide+1)%visible.size();newsSwitchAt=now+7000;}
        }
    }
    private void openNewsPanel(){
        panelKind=5;cShowFocus=showHomeFocus;
        java.util.List<ContentListPanel.Item> rows=new ArrayList<>();
        for(tv.wanban.service.market.AppNews.Item item:newsItems){
            rows.add(new ContentListPanel.Item(item.id,entryDisplayName(item.id)+" · v"+item.version+" · "+item.summary,
                    item.publishedAt.substring(0,10)+" 发布 · "+entryStatus(item.id)+" · 查看详情 ›",()->{
                        detailFromNews=true;contentPanel.close();openDetailPage(item.id);
                    }));
        }
        contentPanel.open("小应用动态","最近 30 天 · 每款应用展示最新动态",rows);invalidate();
    }
    private boolean marketFailed(){
        java.util.List<tv.wanban.service.market.MarketRefresh.Row> rows=tv.wanban.service.market.MarketRefresh.shared.rows();
        if(rows.isEmpty())return false;for(tv.wanban.service.market.MarketRefresh.Row row:rows)if(row.running||row.error.isEmpty())return false;return true;
    }
    private int marketQuick;
    private boolean marketCheckPending;
    private String checkingSource=MarketLayout.ALL;
    private void refreshMarket(){
        if(newsStore!=null)newsStore.refresh(this,true);
        tv.wanban.service.market.MarketRefresh report=tv.wanban.service.market.MarketRefresh.shared;
        if(marketCheckPending||appLibrary.checking()){showToast("检查更新中…");return;}
        checkingSource=marketSourceId;
        java.util.List<MarketSources.Source> selectedSources=new ArrayList<>();
        java.util.List<String> appIds=new ArrayList<>();
        for(MarketSources.Source source:marketSourcesRegistry().all()){
            if(source.enabled&&!source.devOnly&&(MarketLayout.ALL.equals(checkingSource)||source.id.equals(checkingSource))){
                selectedSources.add(source);if(source.isAppSource())appIds.add(source.id);
            }
        }
        report.begin(selectedSources);
        if(selectedSources.isEmpty()){showToast("没有可检查的市场源");return;}
        marketCheckPending=true;
        if(!appIds.isEmpty()&&!appLibrary.checkForUpdates(appIds))for(MarketSources.Source source:selectedSources)
            if(source.isAppSource())report.complete(source.id,source.name,"检查未能启动",java.util.Collections.emptyList());
        for(MarketSources.Source source:selectedSources){
            if(source.isFcSource()&&!library.retrySource(source.id))report.complete(source.id,source.name,"检查未能启动",java.util.Collections.emptyList());
            if(source.isWebSource()&&!webAppLibrary.checkForUpdates())report.complete(source.id,source.name,"检查未能启动",java.util.Collections.emptyList());
        }
        showToast("检查更新中…");invalidate();
    }
    private void tickMarketCheck(){
        tv.wanban.service.market.MarketRefresh report=tv.wanban.service.market.MarketRefresh.shared;
        if(marketCheckPending)for(tv.wanban.service.market.MarketRefresh.Row row:report.rows())if(row.running){
            MarketSources.Source source=marketSourcesRegistry().byId(row.id);
            if(source==null||!source.enabled)report.complete(row.id,row.name,"来源已关闭",java.util.Collections.emptyList());
        }
        if(!marketCheckPending||report.running())return;
        marketCheckPending=false;
        java.util.Set<String> updatable=new java.util.HashSet<>();
        for(MarketLayout.Entry entry:marketEntries())if((MarketLayout.ALL.equals(checkingSource)||entry.inSource(checkingSource))&&isUpdatableEntry(entry.id))updatable.add(entry.id);
        showToast(report.resultText(updatable.size()));
        hallDirty=true;
    }
    private void openMarketMore(){
        panelKind=4;cShowFocus=showHomeFocus;
        java.util.List<ContentListPanel.Item> rows=new ArrayList<>();
        rows.add(new ContentListPanel.Item("@check",marketCheckPending?"检查中…":"检查更新","检查所选来源："+marketSourceName(),()->{closeContentPanel();refreshMarket();}));
        rows.add(new ContentListPanel.Item("@sources","管理市场源","添加、启用或关闭市场源",()->{
            closeContentPanel();selectHallTab(HallModel.TAB_SETTINGS);settingsScreen().enterMarketSources();invalidate();
        }));
        contentPanel.open("更多","市场",rows);invalidate();
    }
    private void openSourcePanel(){
        clearCardHold();inputRouter.reset();panelKind=2;cShowFocus=showHomeFocus;
        java.util.List<ContentListPanel.Item> rows=new ArrayList<>();
        java.util.List<String> ids=marketSourceIds(),names=marketSourceLabels();
        for(int i=0;i<ids.size();i++){
            String id=ids.get(i),name=names.get(i);
            rows.add(new ContentListPanel.Item(id,(id.equals(marketSourceId)?"●  ":"")+name,"切换来源，保留当前筛选",()->{
                closeContentPanel();applyMarketSource(id);hallDirty=true;hallRefresh();
            }));
        }
        MarketLayout.Tab[] tabs=currentSourceTabs();
        if(tabs!=null)for(int i=0;i<tabs.length;i++){
            final int index=i;
            rows.add(new ContentListPanel.Item("tab:"+i,"源栏目 · "+tabs[i].label,"查看来源配置的内容栏目",()->{
                sourceCategoryTab=index;closeContentPanel();hallDirty=true;hallRefresh();menuScroll=0;
            }));
        }
        contentPanel.open("来源与栏目","仅展示已启用的市场源",rows);invalidate();
    }
    private int sourceCategoryTab;
    private java.util.List<ContentListPanel.Item> taskRows(){
        java.util.List<ContentListPanel.Item> rows=new ArrayList<>();java.util.Set<String> seen=new java.util.HashSet<>();
        for(tv.wanban.service.market.ContentTasks.Snapshot task:tv.wanban.service.market.ContentTasks.shared.snapshots()){
            seen.add(task.id);
            rows.add(taskRow(task.id,task.label(),task.version));
        }
        for(String id:appLibrary.entryIds())if(isUpdatableEntry(id)&&seen.add(id))rows.add(taskRow(id,"可更新",detailLatestVersion(id)));
        return rows;
    }
    private ContentListPanel.Item taskRow(String id,String state,String version){
        String subtitle=state+(version==null||version.isEmpty()||version.startsWith("rom:")?"":" · v"+version)+" · 查看详情";
        ContentListPanel.Item item=new ContentListPanel.Item(id,entryDisplayName(id),subtitle,()->{
            if(metaOf(id)==null){showToast("请先启用原来源并刷新清单，再重试此任务");return;}
            contentPanel.close();detailFromTasks=true;openDetailPage(id);
        });
        tv.wanban.service.market.ContentTasks.Snapshot task=tv.wanban.service.market.ContentTasks.shared.get(id);
        boolean active=task!=null&&task.active(),verifying=task!=null&&task.phase==tv.wanban.service.market.ContentTasks.VERIFYING;
        boolean failed=task!=null&&(task.phase==tv.wanban.service.market.ContentTasks.FAILED||task.phase==tv.wanban.service.market.ContentTasks.CANCELLED);
        boolean update=isUpdatableEntry(id);
        item.group=active?1:update?2:!failed&&isInstalledEntry(id)?3:0;item.icon=marketIconBitmap(id);
        item.percent=active?task.percent:-1;
        item.primary=active?"后台下载":update?"立即更新":failed?"失败重试":isInstalledEntry(id)?"立即开始":"获取";
        if(verifying)item.primary="后台安装";
        item.secondary=task!=null&&task.cancellable()?"取消下载":"查看详情";
        item.runPrimary=()->{
            if(active){closeContentPanel();return;}
            if(metaOf(id)==null){showToast("请先启用原来源并刷新清单");return;}
            if(update||failed||!isInstalledEntry(id))startDetailDownload(id);
            else {closeContentPanel();startGame(id);}
            contentPanel.update(taskRows());invalidate();
        };
        item.runSecondary=task!=null&&task.cancellable()?()->{cancelDetailDownload(id);contentPanel.update(taskRows());invalidate();}:item.action;
        return item;
    }
    private void openTaskPanel(){panelKind=1;cShowFocus=showHomeFocus;
        contentPanel.taskActions(()->{closeContentPanel();selectHallTab(HallModel.TAB_MARKET);},(c,image,b)->drawBitmapInRoundRect(c,image,b.x,b.y,b.w,b.h,b.w*.2f,true));
        contentPanel.open("下载与更新","下载离页后继续，更新失败可保留旧版",taskRows());invalidate();}
    private SearchSurface adaptiveSearch(){SearchSurface l=new SearchSurface(surface.width,surface.height,television);return searchModel!=null&&searchModel.hasQuery()?l.groups(searchInstalledMatches.size()):l;}
    private final SearchRenderer searchRenderer = new SearchRenderer();
    private void drawAdaptiveSearch(Canvas canvas) {
        ensureHallFresh();
        SearchSurface layout = adaptiveSearch();
        int total = searchModel.hasQuery() ? searchTotalResults() : searchChipCount();
        searchResultsScroll = Math.max(0, Math.min(layout.limit(total), searchResultsScroll));
        searchRenderer.draw(canvas, layout, searchModel, searchInstalledMatches.size(), searchMarketMatches.size(),
                searchResultsMode, searchFocus, searchCloseFocus, cShowFocus, searchResultsScroll,
                Theme.byId(settingsThemeId()), new SearchRenderer.Content() {
                    public android.graphics.Bitmap icon(int index){return marketIconBitmap(searchResultId(index));}
                    public void bitmap(Canvas c,android.graphics.Bitmap image,HostLayout.Box b){drawBitmapInRoundRect(c,image,b.x,b.y,b.w,b.h,b.w*.2f,true);}
                    public String name(int index) {
                        return searchDisplayName(searchResultId(index), index >= searchInstalledMatches.size());
                    }
                    public String status(int index) {
                        String id = searchResultId(index);
                        tv.wanban.service.market.ContentTasks.Snapshot task = tv.wanban.service.market.ContentTasks.shared.get(id);
                        if (task != null && task.phase == tv.wanban.service.market.ContentTasks.VERIFYING) return task.label();
                        return detailDownloading(id) ? "下载中 " + detailPercent(id) + "%"
                                : isUpdatableEntry(id) ? "可更新" : isInstalledEntry(id) ? "可打开" : "获取";
                    }
                });
    }
    private boolean searchCloseFocus;
    private void openSearchPage() {
        if (searchModel == null) {
            searchModel = SearchModel.fromStored(prefs.getString("search_recent", ""));
        }
        searchModel.clear();
        searchResultsScroll = 0f;
        searchInstalledMatches.clear();
        searchMarketMatches.clear();
        searchOpen = true;
        cShowFocus=showHomeFocus;searchCloseFocus=false;
        searchResultsMode = false;
        int chips = searchModel.recent().size();
        searchLastKey = SearchModel.KEY_A;
        searchFocus = chips + SearchModel.KEY_A;
        searchRefreshMatches();
        invalidate();
    }

    private void closeSearchPage() {
        searchOpen = false;
        searchResultsMode = false;
        invalidate();
    }

    /** 顶栏/搜索按钮打开搜索页后，若设置页焦点模型仍在，清掉它避免串页。 */
    private void openSearchFromButton() {
        hall.setTabFocused(false);
        openSearchPage();
    }

    private int searchChipCount() { return searchModel == null ? 0 : searchModel.recent().size(); }

    private int searchTotalResults() { return searchInstalledMatches.size() + searchMarketMatches.size(); }

    private boolean searchMatchesContent(String id, boolean market) {
        String query = searchModel.query();
        if (SearchModel.matches(searchDisplayName(id, market), id, query)) return true;
        tv.wanban.service.market.ContentInfo info = detailContent(id);
        if (!info.category.isEmpty() && (SearchModel.matches(info.categoryLabel(), "", query)
                || SearchModel.matches(info.category, "", query))) return true;
        for (String tag : info.tags) if (SearchModel.matches(tag, "", query)) return true;
        return false;
    }

    /** 计算命中结果：已安装（「我的」可玩清单）在前、市场（全部源且未安装）在后。 */
    private void searchRefreshMatches() {
        String focusedId = searchResultsMode ? searchResultId(searchFocus) : null;
        searchInstalledMatches.clear();
        searchMarketMatches.clear();
        java.util.List<String> installedList=new ArrayList<>();
        for(String id:hallMineIds())if(isInstalledEntry(id))installedList.add(id);
        String[] installedIds=installedList.toArray(new String[0]);
        int installedTotal = installedIds.length;
        if (searchModel != null && searchModel.hasQuery()) {
            java.util.Set<String> installedSet = new java.util.HashSet<>(java.util.Arrays.asList(installedIds));
            int available = currentDeviceBits(); boolean phone = currentPhonePad();
            for (String id : installedIds) {
                if (discoveryMatches(id, false, available, phone)
                        && searchMatchesContent(id, false)) searchInstalledMatches.add(id);
            }
            java.util.Set<String> marketSet = new java.util.HashSet<>();
            for(String id:hall.favorites())if(!installedSet.contains(id)&&searchMatchesContent(id,true)&&discoveryMatches(id,true,available,phone)){
                searchMarketMatches.add(id);marketSet.add(id);
            }
            for (MarketLayout.Entry entry : marketEntries()) {
                String id = entry.id;
                if (installedSet.contains(id) || !marketSet.add(id)) continue;
                if (discoveryMatches(id, true, available, phone)
                        && searchMatchesContent(id, true)) searchMarketMatches.add(id);
            }
            sortSearchMatches(searchInstalledMatches, false);
            sortSearchMatches(searchMarketMatches, true);
        }
        if (searchResultsMode) {
            searchFocus = Math.max(0, Math.min(Math.max(0, searchTotalResults() - 1), searchFocus));
            if (focusedId != null) for (int i = 0; i < searchTotalResults(); i++) {
                if (focusedId.equals(searchResultId(i))) { searchFocus = i; break; }
            }
            searchResultsScroll = Math.max(0f, Math.min(searchLayout().scrollLimit(), searchResultsScroll));
        }
        searchScopeText = "已安装 " + installedTotal + " 个 · 市场 " + countMarketSources() + " 个源 · " + DiscoveryFilter.LABELS[discoveryFilter];
    }

    private void sortSearchMatches(java.util.List<String> ids, boolean market) {
        java.util.Map<String, Integer> ranks = new java.util.HashMap<>();
        for (String id : ids) ranks.put(id, SearchModel.score(searchDisplayName(id, market), id, searchModel.query()));
        java.util.Collections.sort(ids, (a, b) -> Integer.compare(ranks.get(a), ranks.get(b)));
    }

    private String searchDisplayName(String id, boolean market) {
        if (market && appLibrary != null) {
            SourceIndex.Item item = appLibrary.item(id);
            if (item != null) return item.name;
        }
        GameMetadata meta = metaOf(id);
        return meta == null ? entryDisplayName(id) : meta.name;
    }

    /** 市场优先展示渠道名称，「我的」和运行时保留本机名称。 */
    private String entryDisplayName(String id) {
        if (hall.tab() == HallModel.TAB_MARKET && appLibrary != null) {
            SourceIndex.Item market = appLibrary.item(id);
            if (market != null) return market.name;
        }
        GameMetadata meta = metaOf(id);
        if (meta != null && meta.name != null && !meta.name.isEmpty()) return meta.name;
        if (appLibrary != null) {
            SourceIndex.Item it = appLibrary.item(id);
            if (it != null && it.name != null && !it.name.isEmpty()) return it.name;
        }
        RomEntry re = RomLibrary.entry(id);
        return re != null && re.name != null ? re.name : (id == null ? "" : id);
    }

    private int countMarketSources() {
        int n = 0;
        if (marketSources != null) {
            for (MarketSources.Source s : marketSources.all()) {
                if (s.enabled && !s.devOnly) n++;
            }
        }
        return n;
    }

    /** 结果区可见的卡片 id（已安装在前、市场在后）。 */
    private String searchResultId(int index) {
        int n1 = searchInstalledMatches.size();
        if (index >= 0 && index < n1) return searchInstalledMatches.get(index);
        int j = index - n1;
        if (j >= 0 && j < searchMarketMatches.size()) return searchMarketMatches.get(j);
        return null;
    }

    /* ---------------- 搜索页按键 ---------------- */

    private boolean handleSearchKeyDown(int keyCode, KeyEvent event) {
        if (searchModel == null) return true;
        if(migratedSearch())cShowFocus=true;
        boolean repeat = event != null && event.getRepeatCount() > 0;
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE || keyCode == KeyEvent.KEYCODE_BUTTON_B) {
            if (!repeat) searchBack();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                || keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (repeat) return true;
            int dx = keyCode == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0);
            int dy = keyCode == KeyEvent.KEYCODE_DPAD_UP ? -1 : (keyCode == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0);
            searchMove(dx, dy);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || keyCode == KeyEvent.KEYCODE_BUTTON_A) {
            if (!repeat) searchActivate();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_FORWARD_DEL) {
            if (!repeat) {
                searchModel.deleteLast();
                searchAfterQueryEdit();
            }
            return true;
        }
        if (keyCode >= KeyEvent.KEYCODE_A && keyCode <= KeyEvent.KEYCODE_Z) {
            if (!repeat) {
                searchModel.append((char) ('A' + (keyCode - KeyEvent.KEYCODE_A)));
                searchAfterQueryEdit();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_SPACE && !repeat) {
            searchModel.append(' ');
            searchAfterQueryEdit();
            return true;
        }
        return true;
    }

    /** 改词后：仍在输入态时只刷新命中数；物理键盘在结果态打字则回到输入态继续输入。 */
    private void searchAfterQueryEdit() {
        searchResultsMode = false;
        searchResultsScroll = 0f;
        searchFocus = searchChipCount() + searchLastKey;
        searchRefreshMatches();
        invalidate();
    }

    private void searchBack() {
        if (searchResultsMode) {
            searchResultsMode = false;
            int chips = searchChipCount();
            int key = (searchLastKey >= 0 && searchLastKey < SearchModel.KEY_COUNT)
                    ? searchLastKey : SearchModel.KEY_A;
            searchFocus = chips + key;
            invalidate();
            return;
        }
        closeSearchPage();
    }

    /**
     * 输入态方向移动（反馈 6）：
     * - 键盘区 7 列多行自由移动，功能键「删除 / 清空 / 搜索」单独一行；
     * - 左右穿透：字母行首按左绕到本行末键；行末按右穿透到右侧「最近搜索」对应行（无最近项则本行环绕）；
     * - 最近搜索列按左穿透回键盘对应行末键，按右穿透回键盘对应行首键，上下在最近项内移动。
     */
    private void searchMove(int dx, int dy) {
        if(migratedSearch()){
            cShowFocus=true;
            if(searchCloseFocus){searchCloseFocus=false;searchResultsMode=false;searchFocus=searchChipCount()+searchLastKey;invalidate();return;}
            if(searchResultsMode){
                int next=adaptiveSearch().moved(searchFocus,dx,dy,searchTotalResults());
                if(dx<0&&next==searchFocus){searchResultsMode=false;searchFocus=searchChipCount()+searchLastKey;}
                else if(dy<0&&next==searchFocus)searchCloseFocus=true;
                else {searchFocus=next;searchResultsScroll=adaptiveSearch().reveal(searchFocus,searchResultsScroll,searchTotalResults());}
            }else if(searchFocus<searchChipCount()){
                if(dx<0){searchFocus=searchChipCount()+searchLastKey;}
                else if(dy!=0)searchFocus=Math.max(0,Math.min(searchChipCount()-1,searchFocus+dy));
            }else{
                int key=searchFocus-searchChipCount();
                if(dx>0&&key==SearchModel.rowLastKey(SearchModel.keyRow(key))){
                    searchLastKey=key;
                    if(searchTotalResults()>0){searchResultsMode=true;searchFocus=0;}
                    else if(!searchModel.hasQuery()&&searchChipCount()>0)searchFocus=0;
                    else searchCloseFocus=true;
                }else if(dy<0&&SearchModel.keyRow(key)==0)searchCloseFocus=true;
                else{searchLastKey=SearchModel.moveKey(key,dx,dy);searchFocus=searchChipCount()+searchLastKey;}
            }
            invalidate();return;
        }
        if (searchResultsMode) {
            searchMoveResult(dx, dy);
            return;
        }
        int chips = searchChipCount();
        if (searchFocus < chips) {
            if (dy != 0) {
                searchFocus = Math.max(0, Math.min(chips - 1, searchFocus + dy));
            } else if (dx < 0) {
                int key = SearchModel.keyForChip(searchFocus, chips);
                searchLastKey = key;
                searchFocus = chips + key;
            } else if (dx > 0) {
                int row = Math.max(0, Math.min(3, searchFocus));
                int key = SearchModel.rowFirstKey(row);
                searchLastKey = key;
                searchFocus = chips + key;
            }
            invalidate();
            return;
        }
        int key = searchFocus - chips;
        if (key < 0 || key >= SearchModel.KEY_COUNT) key = SearchModel.KEY_A;
        int row = SearchModel.keyRow(key);
        int nextKey;
        if (dx < 0) {
            nextKey = SearchModel.keyCol(key) == 0 ? SearchModel.rowLastKey(row)
                    : SearchModel.moveKey(key, -1, 0);
        } else if (dx > 0) {
            if (key == SearchModel.rowLastKey(row) && chips > 0) {
                int chip = SearchModel.chipForKey(key, chips);
                if (chip >= 0) {
                    searchLastKey = key;
                    searchFocus = chip;
                    invalidate();
                    return;
                }
            }
            nextKey = key == SearchModel.rowLastKey(row) ? SearchModel.rowFirstKey(row)
                    : SearchModel.moveKey(key, 1, 0);
        } else {
            nextKey = SearchModel.moveKey(key, 0, dy);
        }
        if (nextKey != key || searchFocus != chips + nextKey) {
            searchLastKey = nextKey;
            searchFocus = chips + nextKey;
            invalidate();
        }
    }

    private SearchResults searchLayout() { return new SearchResults(searchInstalledMatches.size(), searchMarketMatches.size()); }

    private void searchMoveResult(int dx, int dy) {
        if (searchTotalResults() == 0) return;
        searchFocus = searchLayout().move(searchFocus, dx, dy);
        searchResultsScroll = searchLayout().reveal(searchFocus, searchResultsScroll);
        invalidate();
    }

    private void scrollSearch(float dy) {
        if(migratedSearch()){searchResultsScroll=Math.max(0,Math.min(adaptiveSearch().limit(searchTotalResults()),searchResultsScroll+dy));invalidate();return;}
        searchResultsScroll = Math.max(0f, Math.min(searchLayout().scrollLimit(), searchResultsScroll + dy));
        invalidate();
    }

    private void searchActivate() {
        if(migratedSearch()&&searchCloseFocus){searchBack();return;}
        if (searchResultsMode) {
            if (searchTotalResults() <= 0) return;
            String id = searchResultId(Math.max(0, Math.min(searchTotalResults() - 1, searchFocus)));
            if (id == null) return;
            if (searchModel.hasQuery()) {
                searchModel.addRecent(searchModel.query());
                prefs.edit().putString("search_recent", searchModel.persist()).apply();
            }
            detailFromSearch = true;
            searchOpen = false;
            openDetailPage(id);
            return;
        }
        int chips = searchChipCount();
        if (searchFocus < chips) {
            searchModel.setQuery(searchModel.recent().get(searchFocus));
            searchResultsMode = true;
            searchResultsScroll = 0f;
            searchFocus = 0;
            searchRefreshMatches();
            invalidate();
            return;
        }
        int key = searchFocus - chips;
        if (key < 26) {
            searchModel.append((char) ('A' + key));
            searchAfterQueryEdit();
        } else if (key == SearchModel.KEY_DELETE) {
            searchModel.deleteLast();
            searchAfterQueryEdit();
        } else if (key == SearchModel.KEY_CLEAR) {
            searchModel.clear();
            searchAfterQueryEdit();
        } else if (key == SearchModel.KEY_SEARCH) {
            if (searchModel.hasQuery()) {
                searchLastKey = key;
                searchResultsMode = true;
                searchResultsScroll = 0f;
                searchFocus = 0;
                searchRefreshMatches();
                invalidate();
            }
        }
    }

    /* ---------------- 搜索页触摸（点击 chip / 键 / 结果卡） ---------------- */

    private static final float SEARCH_LEFT_W = 1056f * BOARD_TO_DESIGN;
    private static final float SEARCH_KB_Y = 332f * BOARD_TO_DESIGN;
    private static final float SEARCH_KEY_H = 80f * BOARD_TO_DESIGN;
    private static final float SEARCH_STEP_Y = 92f * BOARD_TO_DESIGN;
    private static final float SEARCH_GAP_X = 12f * BOARD_TO_DESIGN;
    private static final float SEARCH_FN_GAP_X = 16f * BOARD_TO_DESIGN;
    private static final float SEARCH_RECENT_X = 1232f * BOARD_TO_DESIGN;
    private static final float SEARCH_RECENT_W = 560f * BOARD_TO_DESIGN;

    private float searchKeyW(int key) {
        if (key >= SearchModel.KEY_DELETE) return (SEARCH_LEFT_W - 2f * SEARCH_FN_GAP_X) / 3f;
        return (SEARCH_LEFT_W - (SearchModel.KEY_COLS - 1) * SEARCH_GAP_X) / SearchModel.KEY_COLS;
    }

    private float searchKeyLeft(int key) {
        float w = searchKeyW(key);
        float gap = key >= SearchModel.KEY_DELETE ? SEARCH_FN_GAP_X : SEARCH_GAP_X;
        return CONTENT_LEFT + SearchModel.keyCol(key) * (w + gap);
    }

    private float searchKeyTop(int key) {
        return SEARCH_KB_Y + SearchModel.keyRow(key) * SEARCH_STEP_Y;
    }

    private float searchChipLeft() { return SEARCH_RECENT_X; }

    private float searchChipTop(int chip) { return SEARCH_KB_Y + chip * SEARCH_STEP_Y; }

    private int searchChipAt(float x, float y) {
        int chips = searchChipCount();
        float left = searchChipLeft();
        if (x < left || x > left + SEARCH_RECENT_W) return -1;
        for (int i = 0; i < chips; i++) {
            float top = searchChipTop(i);
            if (y >= top && y <= top + SEARCH_KEY_H) return i;
        }
        return -1;
    }

    private int searchHit(float x, float y) {
        if(migratedSearch()){
            SearchSurface g=adaptiveSearch();if(g.close().hit(x,y))return 2000;
            int key=g.keyAt(x,y);if(key>=0)return searchChipCount()+key;
            int result=g.resultAt(x,y,searchModel.hasQuery()?searchTotalResults():searchChipCount(),searchResultsScroll);
            return result<0?-1:searchModel.hasQuery()?1000+result:result;
        }
        if (searchResultsMode) return searchLayout().hit(x, y, searchResultsScroll);
        int chip = searchChipAt(x, y);
        if (chip >= 0) return chip;
        int key = searchKeyAt(x, y);
        return key >= 0 ? searchChipCount() + key : -1;
    }

    private boolean handleSearchTouch(MotionEvent event, float x, float y) {
        if(migratedSearch()){
            cShowFocus=false;int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){searchTouchY=y;cDownX=x;cDownY=y;searchDragged=false;searchPressed=searchHit(x,y);return true;}
            if(action==MotionEvent.ACTION_CANCEL){searchPressed=-1;return true;}
            if(action==MotionEvent.ACTION_MOVE){
                if(Math.abs(y-cDownY)>8||Math.abs(x-cDownX)>8)searchDragged=true;
                if(searchDragged&&cDownX>=adaptiveSearch().resultX)scrollSearch(searchTouchY-y);searchTouchY=y;return true;
            }
            if(action==MotionEvent.ACTION_UP){int hit=searchHit(x,y);if(!searchDragged&&hit>=0&&hit==searchPressed){
                searchCloseFocus=hit==2000;
                if(hit>=1000&&hit<2000){searchResultsMode=true;searchFocus=hit-1000;}
                else if(hit<1000){searchResultsMode=false;searchFocus=hit;if(hit>=searchChipCount())searchLastKey=hit-searchChipCount();}
                searchActivate();
            }searchPressed=-1;return true;}return true;
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            searchTouchY = y; searchDragged = false; searchPressed = searchHit(x, y);
            return true;
        }
        if (action == MotionEvent.ACTION_CANCEL) { searchPressed = -1; return true; }
        if (action == MotionEvent.ACTION_MOVE) {
            float delta = searchTouchY - y;
            if (searchResultsMode && (searchDragged || Math.abs(delta) > 8f)) {
                searchDragged = true; searchTouchY = y; scrollSearch(delta);
            }
            return true;
        }
        if (action != MotionEvent.ACTION_UP) return true;
        int hit = searchHit(x, y);
        if (!searchDragged && hit >= 0 && hit == searchPressed) {
            performClick(); searchFocus = hit;
            if (!searchResultsMode && hit >= searchChipCount()) searchLastKey = hit - searchChipCount();
            searchActivate();
        }
        searchPressed = -1;
        return true;
    }

    private int searchKeyAt(float x, float y) {
        for (int key = 0; key < SearchModel.KEY_COUNT; key++) {
            float left = searchKeyLeft(key), top = searchKeyTop(key);
            if (x >= left && x <= left + searchKeyW(key)
                    && y >= top && y <= top + SEARCH_KEY_H) return key;
        }
        return -1;
    }

    /* ---------------- 搜索页绘制 ---------------- */

    private void drawSearch(Canvas c) {
        c.drawColor(Colors.BG_BASE);
        UiTokens.TypeToken titleType = UiTokens.Type.TV_HEADLINE_L;
        text(c, "搜索", CONTENT_LEFT, titleType.baseline(112f * BOARD_TO_DESIGN), titleType, Colors.TEXT_PRIMARY, 700);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Colors.BORDER_OUTLINE);
        c.drawRect(CONTENT_LEFT, 196f * BOARD_TO_DESIGN, CONTENT_RIGHT, 196f * BOARD_TO_DESIGN + 1f, p);
        drawSearchField(c);
        if (searchResultsMode) {
            if (searchTotalResults() > 0) drawSearchResults(c);
            else drawSearchEmpty(c);
        } else {
            drawSearchInput(c);
        }
    }

    private void drawSearchField(Canvas c) {
        float fx = CONTENT_LEFT, fy = 220f * BOARD_TO_DESIGN;
        float fw = searchResultsMode ? UiTokens.CONTENT_W : SEARCH_LEFT_W;
        float fh = 88f * BOARD_TO_DESIGN, r = UiTokens.Shape.CARD;
        p.setStyle(Paint.Style.FILL);
        p.setColor(Colors.BG_SURFACE);
        c.drawRoundRect(fx, fy, fx + fw, fy + fh, r, r, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2f);
        p.setColor(Colors.BRAND_PRIMARY);
        c.drawRoundRect(fx + 1f, fy + 1f, fx + fw - 1f, fy + fh - 1f, r - 1f, r - 1f, p);
        p.setStyle(Paint.Style.FILL);
        drawMagnifier(c, fx + 48f * BOARD_TO_DESIGN, fy + fh / 2f, 32f * BOARD_TO_DESIGN, Colors.TEXT_SECONDARY);
        UiTokens.TypeToken bodyType = UiTokens.Type.TV_BODY_M;
        float tx = fx + 116f * BOARD_TO_DESIGN;
        float base = fy + (fh - bodyType.lineHeight()) / 2f + bodyType.baseline(0f);
        String q = searchModel == null ? "" : searchModel.query();
        if (q.isEmpty()) {
            text(c, "搜索应用与游戏（支持拼音首字母）", tx, base, bodyType, Colors.TEXT_MUTED, 400);
        } else {
            text(c, q, tx, base, bodyType, Colors.TEXT_PRIMARY, 400);
            p.setTextSize(bodyType.size());
            p.setTypeface(UiTokens.typefaceForWeight(400));
            float tw = p.measureText(q);
            p.setColor(Colors.BRAND_PRIMARY);
            c.drawRoundRect(tx + tw + 6f * BOARD_TO_DESIGN,
                    fy + (fh - 40f * BOARD_TO_DESIGN) / 2f,
                    tx + tw + 8f * BOARD_TO_DESIGN,
                    fy + (fh + 40f * BOARD_TO_DESIGN) / 2f, 1f, 1f, p);
        }
        /* 输入框右端常驻首字母提示（仅在输入态放得下时绘制）。 */
        if (!searchResultsMode) {
            UiTokens.TypeToken tipType = UiTokens.Type.TV_BODY_S;
            String tip = "支持首字母，如 tkdz";
            p.setTextSize(tipType.size());
            p.setTypeface(tipType.typeface());
            float tw = p.measureText(tip);
            if (q.isEmpty()) {
                text(c, tip, fx + fw - tw - 32f * BOARD_TO_DESIGN, base,
                        tipType, Colors.TEXT_TERTIARY, 400);
            }
        }
    }

    private void drawSearchInput(Canvas c) {
        int chips = searchChipCount();
        UiTokens.TypeToken secType = UiTokens.Type.TV_TITLE_M.withWeight(700);
        float headBoxTop = 220f * BOARD_TO_DESIGN, headBoxH = 88f * BOARD_TO_DESIGN;
        text(c, "最近搜索", searchChipLeft(),
                headBoxTop + (headBoxH - secType.lineHeight()) / 2f + secType.baseline(0f),
                secType, Colors.TEXT_PRIMARY, 700);
        float left = searchChipLeft(), w = SEARCH_RECENT_W, h = SEARCH_KEY_H, r = UiTokens.Shape.GRID_CELL;
        for (int i = 0; i < chips; i++) {
            float top = searchChipTop(i);
            boolean focused = searchFocus == i;
            p.setStyle(Paint.Style.FILL);
            p.setColor(focused ? Colors.BG_SELECTED : Colors.BG_SURFACE_ALT);
            c.drawRoundRect(left, top, left + w, top + h, r, r, p);
            if (focused) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(FOCUS_STROKE);
                p.setColor(Colors.BRAND_PRIMARY);
                c.drawRoundRect(left - FOCUS_STROKE / 2f, top - FOCUS_STROKE / 2f,
                        left + w + FOCUS_STROKE / 2f, top + h + FOCUS_STROKE / 2f, r, r, p);
            } else {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1f);
                p.setColor(Colors.BORDER_OUTLINE);
                c.drawRoundRect(left + 0.5f, top + 0.5f, left + w - 0.5f, top + h - 0.5f, r, r, p);
            }
            p.setStyle(Paint.Style.FILL);
            UiTokens.TypeToken chipType = UiTokens.Type.TV_BODY_M;
            String label = fitTextTypeface(searchModel.recent().get(i), chipType, w - 48f * BOARD_TO_DESIGN);
            text(c, label, left + 24f * BOARD_TO_DESIGN,
                    top + (h - chipType.lineHeight()) / 2f + chipType.baseline(0f),
                    chipType, focused ? Colors.TEXT_PRIMARY : Colors.TEXT_SECONDARY, focused ? 600 : 500);
        }
        if (chips == 0) {
            text(c, "暂无最近搜索", left, searchChipTop(0) + h / 2f + 8f,
                    UiTokens.Type.TV_BODY_S, Colors.TEXT_MUTED, 400);
        }
        /* 与「删除 / 清空 / 搜索」同一行高度的右侧操作提示。 */
        UiTokens.TypeToken subHint = UiTokens.Type.TV_BODY_S;
        float hintBoxTop = SEARCH_KB_Y + 4 * SEARCH_STEP_Y;
        text(c, "Enter 搜索 · ← 返回键盘", left + 8f * BOARD_TO_DESIGN,
                hintBoxTop + (h - subHint.lineHeight()) / 2f + subHint.baseline(0f),
                subHint, Colors.TEXT_MUTED, 400);

        drawSearchKeyboard(c);
        UiTokens.TypeToken hintType = UiTokens.Type.TV_BODY_S;
        textCenteredAt(c, "方向键 移动焦点 · ←/→ 穿透最近搜索 · Enter 确认 · Back 返回", W / 2f,
                hintType.baseline(806f * BOARD_TO_DESIGN), hintType, Colors.TEXT_MUTED, 400);
    }

    private void drawSearchKeyboard(Canvas c) {
        float kh = SEARCH_KEY_H, rad = UiTokens.Shape.GRID_CELL;
        int chips = searchChipCount();
        for (int key = 0; key < SearchModel.KEY_COUNT; key++) {
            float left = searchKeyLeft(key), top = searchKeyTop(key), w = searchKeyW(key);
            boolean focused = searchFocus == chips + key;
            boolean primary = key == SearchModel.KEY_SEARCH;
            boolean fn = key >= SearchModel.KEY_DELETE;
            p.setStyle(Paint.Style.FILL);
            if (primary) {
                p.setColor(Colors.BRAND_PRIMARY);
            } else if (fn) {
                p.setColor(focused ? Colors.BG_SELECTED : Colors.BG_SURFACE_ALT);
            } else {
                p.setColor(focused ? Colors.BG_SELECTED : Colors.BG_ELEVATED);
            }
            c.drawRoundRect(left, top, left + w, top + kh, rad, rad, p);
            if (focused) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(FOCUS_STROKE);
                p.setColor(primary ? Colors.TEXT_PRIMARY : Colors.BRAND_PRIMARY);
                c.drawRoundRect(left - FOCUS_STROKE / 2f, top - FOCUS_STROKE / 2f,
                        left + w + FOCUS_STROKE / 2f, top + kh + FOCUS_STROKE / 2f, rad, rad, p);
            } else if (fn) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1f);
                p.setColor(Colors.BORDER_OUTLINE);
                c.drawRoundRect(left + 0.5f, top + 0.5f, left + w - 0.5f, top + kh - 0.5f, rad, rad, p);
            }
            p.setStyle(Paint.Style.FILL);
            UiTokens.TypeToken type = fn ? UiTokens.Type.TV_LABEL_M : UiTokens.Type.TV_TITLE_S.withWeight(600);
            int color = primary ? Colors.BG_BASE : Colors.TEXT_PRIMARY;
            textCenteredAt(c, SearchModel.keyLabel(key), left + w / 2f,
                    top + (kh - type.lineHeight()) / 2f + type.baseline(0f), type, color, type.weight);
        }
    }

    private float searchCardX(int index) { return searchLayout().x(index); }

    private float searchCardY(int index) { return searchLayout().y(index) - searchResultsScroll; }

    private void drawSearchResults(Canvas c) {
        UiTokens.TypeToken scopeType = UiTokens.Type.TV_BODY_S;
        text(c, searchScopeText, CONTENT_LEFT, scopeType.baseline(348f * BOARD_TO_DESIGN),
                scopeType, Colors.TEXT_MUTED, 400);
        SearchResults layout = searchLayout();
        int saved = c.save();
        c.clipRect(CONTENT_LEFT - FOCUS_STROKE, SearchResults.VIEW_TOP,
                CONTENT_RIGHT + FOCUS_STROKE, SearchResults.VIEW_BOTTOM);
        c.translate(0f, -searchResultsScroll);
        UiTokens.TypeToken sectionType = UiTokens.Type.TV_TITLE_M.withWeight(700);
        if (!searchInstalledMatches.isEmpty()) {
            text(c, "已安装 · " + searchInstalledMatches.size(), CONTENT_LEFT, sectionType.baseline(layout.titleY(false)),
                    sectionType, Colors.TEXT_PRIMARY, 700);
        }
        if (!searchMarketMatches.isEmpty()) {
            text(c, "市场 · " + searchMarketMatches.size(), CONTENT_LEFT, sectionType.baseline(layout.titleY(true)),
                    sectionType, Colors.TEXT_PRIMARY, 700);
        }
        for (int i = 0; i < searchTotalResults(); i++) {
            float top = layout.y(i);
            if (top + GameCatalog.ROW_H < SearchResults.VIEW_TOP + searchResultsScroll) continue;
            if (top > SearchResults.VIEW_BOTTOM + searchResultsScroll) break;
            boolean focused = searchFocus == i;
            drawUnifiedCardAt(c, searchResultId(i), layout.x(i), top - (focused ? FOCUS_LIFT : 0f), focused);
        }
        c.restoreToCount(saved);
        UiTokens.TypeToken hintType = UiTokens.Type.TV_BODY_S;
        String position = (searchFocus + 1) + "/" + searchTotalResults();
        textCenteredAt(c, position + " · 方向键/滚轮 浏览全部结果 · 确认查看详情 · 返回修改搜索", W / 2f,
                hintType.baseline(990f * BOARD_TO_DESIGN), hintType, Colors.TEXT_MUTED, 400);
    }



    private void drawSearchEmpty(Canvas c) {
        float cx = W / 2f;
        drawMagnifier(c, cx, 364f * BOARD_TO_DESIGN, 96f * BOARD_TO_DESIGN, Colors.TEXT_MUTED);
        UiTokens.TypeToken head = UiTokens.Type.TV_HEADLINE_S.withWeight(600);
        String q = searchModel == null ? "" : searchModel.query();
        textCenteredAt(c, "没有找到「" + q + "」", cx, head.baseline(470f * BOARD_TO_DESIGN),
                head, Colors.TEXT_PRIMARY, 600);
        UiTokens.TypeToken desc = UiTokens.Type.TV_BODY_S;
        textCenteredAt(c, "换个关键词试试，或到市场浏览全部分类", cx, desc.baseline(536f * BOARD_TO_DESIGN),
                desc, Colors.TEXT_SECONDARY, 400);
        UiTokens.TypeToken hintType = UiTokens.Type.TV_BODY_S;
        textCenteredAt(c, "Back 返回搜索 · 可按「清空」重新输入", cx,
                hintType.baseline(806f * BOARD_TO_DESIGN), hintType, Colors.TEXT_MUTED, 400);
    }

    /* =====================================================================
     * v2 全屏应用详情页（§14.10 / DS-04，画板 3982 / 4022 / 4060）
     * ===================================================================== */

    private boolean companionShowFocus=true,companionDragging;
    private float companionDownX,companionDownY,companionLastY;
    private boolean adaptiveSettings(){
        return !tv.wanban.arcade.BuildConfig.LEGACY_HALL&&inMenu()&&hall.tab()==HallModel.TAB_SETTINGS
                &&!searchOpen&&!detailOpen&&!contentPanel.visible()&&!filters.visible()&&!musicPanel.visible()
                &&!appDialog.visible()&&!phonePadDialog.visible()&&!hallExit.isVisible();
    }
    private boolean companionActive(){
        return !tv.wanban.arcade.BuildConfig.LEGACY_HALL&&!appDialog.visible()&&!phonePadDialog.visible()
                &&!hallExit.isVisible()&&(musicPanel.visible()||adaptiveSettings());
    }
    private boolean handleCompanionTouch(MotionEvent event,FocusModel model,float x,float y){
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            companionDownX=x;companionDownY=companionLastY=y;companionDragging=false;
            if(!surface.inside(x,y)){inputRouter.reset();return true;}
            routePointer(event,model,x,y);return true;
        }
        if(action==MotionEvent.ACTION_MOVE){
            if(Math.hypot(x-companionDownX,y-companionDownY)>10)companionDragging=true;
            if(companionDragging){inputRouter.reset();model.scroll(companionLastY-y);companionLastY=y;}
            return true;
        }
        if(action==MotionEvent.ACTION_UP){
            if(companionDragging||!surface.inside(x,y)){inputRouter.reset();companionDragging=false;return true;}
            routePointer(event,model,x,y);performClick();return true;
        }
        inputRouter.reset();return true;
    }
    public void settingsReturnHome(){selectHallTab(HallModel.TAB_MINE);}
    public void settingsNavigate(int item){
        inputRouter.reset();
        if(item<3)selectHallTab(item);
        else if(item==3)openMusicPanel();
        else if(item==4)openSearchPage();
    }
    private final SurfaceLayout surface = new SurfaceLayout();
    private final HostPaint hostPaint = new HostPaint();
    private final DetailRenderer detailRenderer = new DetailRenderer();
    private DetailArtwork detailArtwork;
    private final ContentReader reader = new ContentReader(() -> { resetController(); invalidate(); });
    private boolean detailMore, detailFocus = true;
    private int detailPicture = -1, detailPressed = -1;
    private float detailDownX, detailDownY, readerDownY;
    private boolean detailDragged, readerDragged;
    private String helpDevice = DeviceProfile.REMOTE;

    private boolean migratedDetail() { return detailOpen && !tv.wanban.arcade.BuildConfig.LEGACY_HALL; }
    private boolean surfacePointer() {
        return reader.visible() || (migratedDetail() || pauseDialog.visible() && !tv.wanban.arcade.BuildConfig.LEGACY_HALL) && !appDialog.visible()
                && !phonePadDialog.visible() && !hallExit.isVisible();
    }
    private DetailArtwork detailArtwork() {
        if (detailArtwork == null) detailArtwork = new DetailArtwork(
                id -> { SourceIndex.Item item = appLibrary.item(id); return item != null ? item : appLibrary.localItem(id); }, art());
        return detailArtwork;
    }
    private boolean installedPackage(String id) {
        if (dexRuntime.isApp(id)) return appLibrary.installedVersion(id) != null;
        if (RomLibrary.isFc(id)) return library.state(id) == HallCardText.READY
                || library.state(id) == HallCardText.UPDATABLE || nes.hasSavedSession(id);
        return isInstalledEntry(id);
    }
    private DetailPresentation detailPresentation() {
        String id = detailGameId;
        boolean installed = installedPackage(id);
        String current = detailCurrentVersion(id), target = detailLatestVersion(id);
        boolean update = isUpdatableEntry(id) || installed && target != null && !target.isEmpty() && !target.equals(current);
        String error = dexRuntime.isApp(id) ? appLibrary.error(id) : RomLibrary.isFc(id) ? library.error(id) : "";
        tv.wanban.service.market.ContentTasks.Snapshot task=tv.wanban.service.market.ContentTasks.shared.get(id);
        if(error.isEmpty()&&task!=null&&task.phase==tv.wanban.service.market.ContentTasks.FAILED)error=task.error;
        boolean intro = hostPaint.lines(detailIntroText(id), surface.width * .56f - (television ? 74 : 28), television ? 23 : 16).size() > (!television && detailArtwork().count(id) > 0 ? 1 : 2);
        RomEntry rom = RomLibrary.entry(id);
        DetailPresentation data = new DetailPresentation(entryDisplayName(id), detailContent(id), runtimeContent(id), detailCurrentVersion(id),
                target, installed, update, detailDownloading(id), detailPercent(id),
                nes.hasSavedSession(id), (installed || isWebEntry(id)&&personal.added(id)) && (dexRuntime.isApp(id) || RomLibrary.isFc(id) || isWebEntry(id)),
                !contentHelp(id).isEmpty(), intro, error, rom == null ? 0 : rom.releaseYear());
        data.web=isWebEntry(id);
        data.unavailable=!installed&&!sourceAvailable(id);
        data.packageSize=appLibrary.targetPackageSize(id);
        if(data.web)data.packageSize=-1;
        data.verifying=task!=null&&task.phase==tv.wanban.service.market.ContentTasks.VERIFYING;
        return data;
    }
    private DetailLayout detailLayout(DetailPresentation data) {
        return new DetailLayout(surface.width, surface.height, television, data.actions(detailMore),
                detailMore ? 0 : detailArtwork().count(detailGameId));
    }
    private boolean detailBack() {
        if (detailPicture >= 0) { detailCell = DetailPresentation.GALLERY + detailPicture; detailPicture = -1; }
        else if (detailMore) { detailMore = false; detailCell = DetailPresentation.MORE; }
        else closeDetailPage();
        detailPressed = -1; invalidate(); return true;
    }
    private final FocusModel detailFocusModel = new FocusModel() {
        public int count() { return 24; }
        public int focus() { return detailCell; }
        public void focus(int index) {
            if (detailPicture >= 0) { detailCell = index; invalidate(); return; }
            if (detailPicture < 0 && detailLayout(detailPresentation()).boxes.containsKey(index)) { detailCell = index; invalidate(); }
        }
        public boolean move(int dx, int dy) {
            detailFocus = true;
            if (detailPicture >= 0) {
                if (dx != 0) detailPicture = Math.max(0, Math.min(detailArtwork().count(detailGameId) - 1, detailPicture + dx));
            } else detailCell = detailLayout(detailPresentation()).move(detailCell, dx, dy);
            invalidate(); return true;
        }
        public boolean activate(int index) { detailCell = index; detailActivateCell(); return true; }
        public int hit(float x, float y) {
            if (!surface.inside(x,y)) return -1;
            if (detailPicture >= 0) {
                if (x >= 24 && x < 72 && y >= 12 && y < 60) return DetailPage.CELL_CLOSE;
                if (y > surface.height*.3f && y < surface.height*.7f) {
                    if (x < 72) return 30;
                    if (x > surface.width-72) return 31;
                }
                return -1;
            }
            return detailLayout(detailPresentation()).hit(x, y);
        }
        public boolean back() { return detailBack(); }
    };

    private static final float DETAIL_PANEL_X = 1108f;
    private static final float DETAIL_PANEL_Y = 232f;

    private void openDetailPage(String id) {
        if (id == null || id.isEmpty()) return;
        detailPosition = hall.position(discoveryFilter, menuScroll);
        detailGameId = id;
        detailOpen = true;
        detailMore = false; detailPicture = -1; detailPressed = -1; detailFocus = showHomeFocus || television;
        detailCell = !isInstalledEntry(id)&&!sourceAvailable(id)?DetailPage.CELL_FAVORITE:DetailPage.CELL_PRIMARY;
        detailRemoveConfirm = false;
        if (intro.visible()) intro.close();
        if (cardMenu.visible()) cardMenu.close();
        hall.setTabFocused(false);
        hall.setCardIndex(Math.max(0, hall.cardIndex()));
        detailOpenMenuScroll = menuScroll;
        menuScroll = 0f;
        invalidate();
    }

    private void closeDetailPage() { closeDetailPage(true); }

    /** restoreScroll=false 用于卸载后：保留 removeGame 已对齐到前一个应用的画面位置。 */
    private void closeDetailPage(boolean restoreScroll) {
        for(DownloadWatch watch:downloadWatch.values())watch.autoStart=false;
        detailOpen = false;
        if (detailFromSearch) {
            searchOpen = true; searchResultsMode = true; detailFromSearch = false;
        }
        detailGameId = null;
        detailRemoveConfirm = false;
        hallRefresh();
        if (detailPosition != null && hall.grid() != null && detailPosition.tab == hall.tab()
                && detailPosition.filter == discoveryFilter) {
            hall.restore(detailPosition);
            selected = hall.cardIndex();
            menuScroll = Math.min(menuLimit(), detailPosition.scroll);
            if (!searchOpen && hall.cardCount() > 0) scrollToSelected();
        } else if (restoreScroll) menuScroll = Math.max(0f, Math.min(menuLimit(), detailOpenMenuScroll));
        detailPosition = null;
        if(detailFromTasks){detailFromTasks=false;panelKind=1;contentPanel.update(taskRows());contentPanel.resume();}
        if(detailFromNews){detailFromNews=false;contentPanel.resume();}
        invalidate();
    }

    private boolean isInstalledEntry(String id) {
        if(id==null||id.isEmpty())return false;
        if(isWebEntry(id))return personal.added(id)&&WebGameModule.isWeb(id);
        GameMetadata meta=metaOf(id);if(meta==null)return false;
        if(GameMetadata.KIND_APP.equals(meta.kind))return appLibrary.installedVersion(id)!=null;
        if(GameMetadata.KIND_FC.equals(meta.kind)){
            int state=library.state(id);return state==HallCardText.READY||state==HallCardText.UPDATABLE;
        }
        return !hall.isFavorite(id)||GameCatalog.meta(id)!=null;
    }

    private boolean isUpdatableEntry(String id) {
        if (dexRuntime.isApp(id)) return appLibrary.state(id) == HallCardText.UPDATABLE;
        if (RomLibrary.isFc(id)) return library.state(id) == HallCardText.UPDATABLE;
        return false;
    }

    private int detailModeOf(String id) {
        if (id == null) return DetailPage.MODE_INSTALLED;
        if (!isInstalledEntry(id)) return DetailPage.MODE_DOWNLOAD;
        return isUpdatableEntry(id) ? DetailPage.MODE_UPDATE : DetailPage.MODE_INSTALLED;
    }

    private boolean detailDownloading(String id) {
        if (id == null) return false;
        if (dexRuntime.isApp(id)) return appLibrary.state(id) == HallCardText.DOWNLOADING;
        if (RomLibrary.isFc(id)) return library.state(id) == HallCardText.DOWNLOADING;
        return false;
    }

    private int detailPercent(String id) {
        if (dexRuntime.isApp(id)) return appLibrary.percent(id);
        return library.percent(id);
    }

    private boolean detailHasRemove(String id, int mode) {
        return (mode != DetailPage.MODE_DOWNLOAD || isWebEntry(id)&&personal.added(id)) && (dexRuntime.isApp(id) || RomLibrary.isFc(id) || isWebEntry(id));
    }

    private int detailAppEntryMode() {
        return DetailPage.parseEntryMode(prefs.getString("app_entry_mode", null));
    }

    /** 供 SettingsScreen 读写 FR-62「应用详情入口」。 */
    public int settingsAppEntryMode() { return detailAppEntryMode(); }

    public boolean lightweightHall() { return prefs.getBoolean("hall_lightweight", false); }

    public void toggleLightweightHall() {
        prefs.edit().putBoolean("hall_lightweight", !lightweightHall()).apply();
        invalidate();
    }

    public String settingsThemeId() {
        return Theme.forHost(prefs.getString("theme_id", null)).id;
    }

    /** 确认切换大厅主题：落盘 + 立即写入 token + 重绘。只作用于大厅壳，小应用与手柄不跟随。 */
    public void settingsSetTheme(String id) {
        Theme t = Theme.byId(id);
        prefs.edit().putString("theme_id", t.id).apply();
        t.apply();
        invalidate();
    }

    public void settingsSetAppEntryMode(int mode) {
        prefs.edit().putString("app_entry_mode", DetailPage.entryModeKey(mode)).apply();
        invalidate();
    }

    private String detailLatestVersion(String id) {
        if (dexRuntime.isApp(id)) {
            String v = appLibrary.latestVersion(id);
            return v == null ? "" : v;
        }
        return "";
    }

    private String detailCurrentVersion(String id) {
        if (dexRuntime.isApp(id)) {
            String v = appLibrary.installedVersion(id);
            return v == null || v.isEmpty() ? appLibrary.latestVersion(id) : v;
        }
        return "";
    }

    private long detailSizeBytes(String id) {
        if (appLibrary != null) {
            SourceIndex.Item it = appLibrary.item(id);
            if (it != null && it.size > 0L) return it.size;
        }
        RomEntry re = RomLibrary.entry(id);
        if (re != null && re.bytes > 0L) return re.bytes;
        return 0L;
    }

    private tv.wanban.service.market.ContentInfo detailContent(String id) {
        SourceIndex.Item item = appLibrary == null ? null : appLibrary.item(id);
        if (item == null && appLibrary != null) item = appLibrary.localItem(id);
        if (item != null) return item.content;
        RomEntry rom = RomLibrary.entry(id);
        if(rom!=null)return rom.content;
        tv.wanban.service.web.WebGameModule.Site site=WebGameModule.site(id);
        if(site!=null)return site.content;
        PersonalLibrary.Snapshot saved=personal.snapshot(id);
        return saved==null?tv.wanban.service.market.ContentInfo.EMPTY:saved.content();
    }

    private tv.wanban.service.market.ContentInfo runtimeContent(String id) {
        SourceIndex.Item item = appLibrary == null ? null : appLibrary.localItem(id);
        if (item == null && appLibrary != null) item = appLibrary.item(id);
        if (item != null) return item.content;
        RomEntry rom = library.runtimeEntry(id);
        if(rom!=null)return rom.content;
        tv.wanban.service.web.WebGameModule.Site site=WebGameModule.site(id);
        if(site!=null)return site.content;
        PersonalLibrary.Snapshot saved=personal.snapshot(id);
        return saved==null?tv.wanban.service.market.ContentInfo.EMPTY:saved.content();
    }

    private String detailIntroText(String id) { return detailContent(id).desc; }

    private String contentHelp(String id) {
        return ContentHelp.text(runtimeContent(id), InputSpec.of(id));
    }

    private boolean detailCellVisible(int cell, boolean remove, boolean open, boolean downloading) {
        return DetailPage.contentCellVisible(cell, remove, open, downloading,
                !detailIntroText(detailGameId).isEmpty(), !contentHelp(detailGameId).isEmpty(),
                !detailContent(detailGameId).releaseNotes.isEmpty());
    }

    private void showContentText(String id, int section) {
        boolean installedText = section == DetailPage.CELL_HELP || section == DetailPresentation.CURRENT_NOTES;
        tv.wanban.service.market.ContentInfo info = installedText ? runtimeContent(id) : detailContent(id);
        String title = section == DetailPage.CELL_INFO ? "简介" : section == DetailPage.CELL_NOTES || section == DetailPresentation.CURRENT_NOTES ? "版本说明" : "操作说明";
        String message = section == DetailPage.CELL_INFO ? info.desc : section == DetailPage.CELL_NOTES || section == DetailPresentation.CURRENT_NOTES ? info.releaseNotes : info.instructions;
        java.util.List<ContentHelp.Row> keys = section == DetailPage.CELL_HELP ? ContentHelp.rows(InputSpec.of(id), helpDevice) : java.util.Collections.emptyList();
        if (message.isEmpty() && keys.isEmpty()) return;
        String version = installedText ? detailCurrentVersion(id) : info.version;
        String device = DeviceProfile.KEYBOARD.equals(helpDevice) ? "键盘" : DeviceProfile.GAMEPAD.equals(helpDevice) ? "手柄" : DeviceProfile.VIRTUAL_PAD.equals(helpDevice) ? "虚拟手柄" : "遥控器";
        inputRouter.reset(); resetController();
        reader.layout(surface.width, surface.height, television);
        reader.open(title, entryDisplayName(id) + (version == null || version.isEmpty() ? "" : "  /  v" + version), message, keys, device);
    }

    /**
     * 0.5.2.7 修复：详情卡点「下载更新」没反应的根因是旧代码统一调了 appLibrary.prepare()，
     * 而 prepare 对 UPDATABLE 直接返回不下载；可更新态必须走 appLibrary.update()。
     * 同时每次点击都给出弱提示反馈（开始下载 / 失败原因 / 未能启动），不再静默无响应。
     */
    private void startDetailDownload(String id) {
        detailRemoveConfirm = false;
        if (id == null || id.isEmpty()) return;
        if(isWebEntry(id)){
            if(!sourceAvailable(id)){showToast("来源不可用，可取消收藏");return;}
            personal.addWeb(id);savePersonal();hallRefresh();showToast("已添加到我的 · 打开需要联网");invalidate();return;
        }
        if(!sourceAvailable(id)){showToast("来源不可用，可取消收藏");return;}
        if (detailDownloading(id)) { showToast("正在下载中"); return; }
        int mode = detailModeOf(id);
        boolean appItem = dexRuntime.isApp(id);
        boolean fcItem = RomLibrary.isFc(id);
        if (!appItem && !fcItem) { showToast("该内容暂不支持在线下载"); return; }
        if (appItem) {
            if (mode == DetailPage.MODE_UPDATE) appLibrary.update(id);
            else appLibrary.prepare(id);
        } else {
            library.prepare(id);
        }
        if (detailDownloading(id)) {
            DownloadWatch watch=new DownloadWatch(mode == DetailPage.MODE_UPDATE, SystemClock.uptimeMillis());
            watch.autoStart=mode==DetailPage.MODE_DOWNLOAD&&detailOpen&&id.equals(detailGameId);
            downloadWatch.put(id,watch);
            showToast((mode == DetailPage.MODE_UPDATE ? "开始更新「" : "开始下载「") + entryDisplayName(id) + "」");
        } else {
            String err = appItem ? appLibrary.error(id) : library.error(id);
            if (err != null && !err.isEmpty()) showToast("下载失败：" + err);
            else showToast("下载未能启动，请稍后重试");
        }
        hallRefresh();
        invalidate();
    }

    /** 0.5.2.7：下载中右侧「取消下载」——直接取消并清理临时文件，弱提示告知结果。 */
    private void cancelDetailDownload(String id) {
        if (id == null || id.isEmpty()) return;
        detailRemoveConfirm = false;
        boolean cancelled = false;
        if (dexRuntime.isApp(id)) cancelled = appLibrary.cancel(id);
        else if (RomLibrary.isFc(id)) cancelled = library.cancel(id);
        downloadWatch.remove(id);
        showToast(cancelled ? "已取消下载" : "当前没有正在进行的下载");
        hallRefresh();
        invalidate();
    }

    private static final class DownloadWatch {
        final boolean updating;
        final long startedAt;
        boolean seenRunning;
        boolean autoStart;
        DownloadWatch(boolean updating, long startedAt) { this.updating = updating; this.startedAt = startedAt; }
    }

    private final java.util.Map<String, DownloadWatch> downloadWatch = new java.util.HashMap<String, DownloadWatch>();

    /** 轮询本页发起过的下载：成功 / 失败 / 取消收尾时弹一次弱提示（页面收起后依然生效）。 */
    private void tickDownloadWatch() {
        if (downloadWatch.isEmpty()) return;
        long now = SystemClock.uptimeMillis();
        java.util.List<String> ids = new ArrayList<String>(downloadWatch.keySet());
        boolean changed = false;
        for (String id : ids) {
            DownloadWatch w = downloadWatch.get(id);
            if (w == null) continue;
            if (detailDownloading(id)) { w.seenRunning = true; continue; }
            if (!w.seenRunning && now - w.startedAt < 2000L) continue;
            downloadWatch.remove(id);
            changed = true;
            boolean appItem = dexRuntime.isApp(id);
            String err = appItem ? appLibrary.error(id) : (RomLibrary.isFc(id) ? library.error(id) : "");
            if (err != null && !err.isEmpty()) {
                showToast("下载失败：" + err);
            } else if (isInstalledEntry(id)) {
                showToast((w.updating ? "更新完成「" : "下载完成「") + entryDisplayName(id) + "」");
                if(w.autoStart&&detailOpen&&id.equals(detailGameId)&&inMenu()&&hasWindowFocus()){
                    closeDetailPage();startGame(id);
                }
            }
        }
        if (changed) hallRefresh();
    }

    private void detailActivateCell() {
        String id = detailGameId;
        if (id == null) return;
        if (migratedDetail()) {
            DetailPresentation data = detailPresentation();
            if (detailPicture >= 0) {
                if (detailCell == 30 || detailCell == 31) detailPicture = Math.max(0, Math.min(detailArtwork().count(id)-1, detailPicture+(detailCell==30?-1:1)));
                else detailBack();
                invalidate(); return;
            }
            if (detailCell == DetailPresentation.MORE) { detailMore = true; detailCell = DetailPage.CELL_PRIMARY; invalidate(); return; }
            if (detailCell >= DetailPresentation.GALLERY) { detailPicture = detailCell - DetailPresentation.GALLERY; detailCell = DetailPage.CELL_CLOSE; invalidate(); return; }
            if (detailCell == DetailPage.CELL_CLOSE) { detailBack(); return; }
            if (detailCell == DetailPresentation.CURRENT_NOTES) { showContentText(id, detailCell); return; }
            if (detailCell == DetailPresentation.SAVE_BACKUP) {
                closeDetailPage(); selectHallTab(HallModel.TAB_SETTINGS); settingsScreen().openGameBackup(id); return;
            }
            if (detailCell == DetailPresentation.RESTART) {
                final String owner = id;
                appDialog.open(screen, 1, "重新开始", "将结束保留的这一局，是否继续？", null, 0,
                    (result, error) -> { if (result != null && result == 1 && detailOpen && owner.equals(detailGameId)) {
                        nes.discardSavedSession(owner); closeDetailPage(); startGame(owner);
                    }});
                invalidate(); return;
            }
            if (detailCell == DetailPage.CELL_REMOVE) {
                String impact=isWebEntry(id)?"从我的移除该网页应用，并取消收藏。是否继续？":dexRuntime.isApp(id)?"将删除安装包，保留存档、本地数据和收藏。存档可在设置中管理。是否继续？"
                        :"仅移除下载的 ROM 与临时文件，存档、分数和收藏保留。是否继续？";
                appDialog.open(screen, 1, isWebEntry(id)?"从我的移除":"卸载", impact, null, 0,
                    (result, error) -> { if (result != null && result == 1 && detailOpen && id.equals(detailGameId)) { removeGame(id); closeDetailPage(false); }});
                invalidate(); return;
            }
            if (detailCell == DetailPage.CELL_OPEN && data.resumable) { showToast("请先继续或结束保留的本局，再下载更新"); return; }
            if (detailCell == DetailPage.CELL_OPEN || detailCell == DetailPage.CELL_PRIMARY && data.installed && (data.resumable || !data.update && !data.downloading)) {
                closeDetailPage(); startGame(id); return;
            }
        }
        int mode = detailModeOf(id);
        boolean downloading = detailDownloading(id);
        boolean hasRemove = detailHasRemove(id, mode);
        boolean hasOpen = !downloading && mode == DetailPage.MODE_UPDATE;
        if (!detailCellVisible(detailCell, hasRemove, hasOpen, downloading)) detailCell = DetailPage.CELL_PRIMARY;
        switch (detailCell) {
            case DetailPage.CELL_INFO: case DetailPage.CELL_HELP: case DetailPage.CELL_NOTES:
                detailRemoveConfirm = false;
                showContentText(id, detailCell);
                return;
            case DetailPage.CELL_FAVORITE:
                detailRemoveConfirm = false;
                hallToggleFavorite(id);
                if(!hall.isFavorite(id)&&!isInstalledEntry(id)&&hall.tab()==HallModel.TAB_MINE){closeDetailPage();return;}
                break;
            case DetailPage.CELL_CLOSE:
                closeDetailPage();
                return;
            case DetailPage.CELL_REMOVE:
                if (!detailHasRemove(id, mode)) return;
                if (!detailRemoveConfirm) {
                    detailRemoveConfirm = true;
                    invalidate();
                    return;
                }
                detailRemoveConfirm = false;
                removeGame(id);
                closeDetailPage(false);
                return;
            case DetailPage.CELL_PRIMARY:
                /* 下载中主键 = 后台下载：收起详情回大厅，下载任务继续。 */
                if (downloading) {
                    closeDetailPage();
                    showToast("已转到后台下载");
                    return;
                }
                if (mode == DetailPage.MODE_INSTALLED) {
                    closeDetailPage();
                    startGame(id);
                    return;
                }
                startDetailDownload(id);
                break;
            case DetailPage.CELL_CANCEL_DOWNLOAD:
                if (downloading) cancelDetailDownload(id);
                break;
            case DetailPage.CELL_OPEN:
                closeDetailPage();
                startGame(id);
                return;
            default:
                break;
        }
        invalidate();
    }

    private boolean handleDetailKeyDown(int keyCode, KeyEvent event) {
        boolean repeat = event != null && event.getRepeatCount() > 0;
        if (migratedDetail()) {
            detailFocus = true;
            routeKeyToken(keyCode, event, detailFocusModel);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE || keyCode == KeyEvent.KEYCODE_BUTTON_B) {
            if (!repeat) closeDetailPage();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_M || KeyDiagnostics.isMenuAlias(keyCode)) {
            if (!repeat && detailGameId != null) {
                detailRemoveConfirm = false;
                hallToggleFavorite(detailGameId);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                || keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (repeat) return true;
            int dx = keyCode == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0);
            int dy = keyCode == KeyEvent.KEYCODE_DPAD_UP ? -1 : (keyCode == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0);
            String id = detailGameId;
            int mode = detailModeOf(id);
            boolean downloading = detailDownloading(id);
            boolean hasRemove = detailHasRemove(id, mode);
            boolean hasOpen = !downloading && mode == DetailPage.MODE_UPDATE;
            int next = DetailPage.moveContentCell(detailCell, dx, dy, hasRemove, hasOpen, downloading,
                    !detailIntroText(id).isEmpty(), !contentHelp(id).isEmpty(), !detailContent(id).releaseNotes.isEmpty());
            if (next != detailCell) detailRemoveConfirm = false;
            detailCell = next;
            invalidate();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || keyCode == KeyEvent.KEYCODE_BUTTON_A) {
            if (!repeat) detailActivateCell();
            return true;
        }
        return true;
    }

    private boolean handleDetailTouch(MotionEvent event, float x, float y) {
        if (migratedDetail()) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                detailFocus = event.isFromSource(InputDevice.SOURCE_MOUSE);
                detailPressed = detailFocusModel.hit(x,y); detailDownX = x; detailDownY = y; detailDragged = false;
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (Math.abs(x-detailDownX) > 8 || Math.abs(y-detailDownY) > 8) detailDragged = true;
            } else if (action == MotionEvent.ACTION_UP) {
                int hit = detailFocusModel.hit(x,y), pressed = detailPressed; detailPressed = -1;
                if (!detailDragged && hit >= 0 && hit == pressed) detailFocusModel.activate(hit);
            } else if (action == MotionEvent.ACTION_CANCEL) detailPressed = -1;
            invalidate(); return true;
        }
        if (event.getActionMasked() != MotionEvent.ACTION_UP) return true;
        float bx = x / BOARD_TO_DESIGN, by = y / BOARD_TO_DESIGN;
        String id = detailGameId;
        int mode = detailModeOf(id);
        boolean downloading = detailDownloading(id);
        boolean hasRemove = detailHasRemove(id, mode);
        boolean hasOpen = !downloading && mode == DetailPage.MODE_UPDATE;
        int hit = -1;
        for (int cell = 0; cell < DetailPage.CELL_X.length; cell++) {
            if (!detailCellVisible(cell, hasRemove, hasOpen, downloading)) continue;
            float left = DETAIL_PANEL_X + DetailPage.CELL_X[cell], top = DETAIL_PANEL_Y + DetailPage.CELL_Y[cell];
            if (bx >= left && bx <= left + DetailPage.CELL_W && by >= top && by <= top + DetailPage.CELL_H) hit = cell;
        }
        if (hit >= 0) {
            detailCell = hit;
            detailActivateCell();
        }
        return true;
    }

    /* ---------------- 详情页绘制 ---------------- */

    private final DetailRenderer.Images detailImages = new DetailRenderer.Images() {
        public android.graphics.Bitmap icon(String id) { return homeIcon(id); }
        public int count(String id) { return detailArtwork().count(id); }
        public android.graphics.Bitmap image(String id, String version, int index, boolean full) {
            return detailArtwork().image(id, version, index, full);
        }
        public void bitmap(Canvas c, android.graphics.Bitmap image, HostLayout.Box box) {
            drawBitmapInRoundRect(c, image, box.x, box.y, box.w, box.h, 12, true);
        }
    };
    private android.graphics.Bitmap homeIcon(String id) {
        return marketIconBitmap(id);
    }
    private void drawAdaptiveDetail(Canvas c) {
        if (detailGameId == null) return;
        DetailPresentation data = detailPresentation();
        DetailLayout layout = detailLayout(data);
        if (!layout.boxes.containsKey(detailCell)) detailCell = data.unavailable?DetailPage.CELL_FAVORITE:DetailPage.CELL_PRIMARY;
        GameMetadata detailMeta=metaOf(detailGameId);
        int dev = detailMeta==null?0:detailMeta.devices;
        String devices = (dev & GameMetadata.DEV_REMOTE) != 0 ? "遥控器 / 手柄" : (dev & GameMetadata.DEV_MOUSE) != 0 ? "触摸 / 鼠标" : "按内容声明";
        detailRenderer.draw(c, data, layout, detailCell, detailFocus, hall.isFavorite(detailGameId), detailMore,
                clockFormat.format(new java.util.Date()), devices, detailImages, detailGameId, Theme.byId(settingsThemeId()));
        if (detailPicture >= 0) {
            hostPaint.fill(c, 0, 0, surface.width, surface.height, 0, 0xff0f171f);
            android.graphics.Bitmap image = detailImages.image(detailGameId, data.currentVersion, detailPicture, true);
            if (image != null) {
                float scale = Math.min((surface.width - 48) / image.getWidth(), (surface.height - 78) / image.getHeight());
                float w = image.getWidth() * scale, h = image.getHeight() * scale;
                detailImages.bitmap(c, image, new HostLayout.Box((surface.width-w)/2, (surface.height-h)/2, w,h));
            }
            hostPaint.text(c, "返回关闭 · ←→ 切换画面  " + (detailPicture+1) + " / " + detailArtwork().count(detailGameId), 28, surface.height-20, television?22:15, HostPaint.WHITE, false, surface.width-56);
            hostPaint.button(c, new HostLayout.Box(24,12,48,48), "‹", false, detailFocus && detailCell==DetailPage.CELL_CLOSE, television);
            hostPaint.button(c, new HostLayout.Box(12,surface.height*.5f-24,48,48), "‹", false, detailFocus && detailCell==30, television);
            hostPaint.button(c, new HostLayout.Box(surface.width-60,surface.height*.5f-24,48,48), "›", false, detailFocus && detailCell==31, television);
        }
    }

    private void drawDetail(Canvas c) {
        if (migratedDetail()) { drawAdaptiveDetail(c); return; }
        String id = detailGameId;
        if (id == null) return;
        ensureHallFresh();
        int mode = detailModeOf(id);
        boolean downloading = detailDownloading(id);
        int percent = detailPercent(id);
        boolean hasRemove = detailHasRemove(id, mode);
        boolean hasOpen = !downloading && mode == DetailPage.MODE_UPDATE;
        if (!detailCellVisible(detailCell, hasRemove, hasOpen, downloading)) detailCell = DetailPage.CELL_PRIMARY;

        c.drawColor(Colors.BG_BASE);
        UiTokens.TypeToken titleType = UiTokens.Type.TV_HEADLINE_L;
        text(c, DetailPage.TITLE, CONTENT_LEFT, titleType.baseline(112f * BOARD_TO_DESIGN),
                titleType, Colors.TEXT_PRIMARY, 700);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Colors.BORDER_OUTLINE);
        c.drawRect(CONTENT_LEFT, 196f * BOARD_TO_DESIGN, CONTENT_RIGHT,
                196f * BOARD_TO_DESIGN + 1f, p);

        drawDetailLeftColumn(c, id, mode);
        drawDetailPanel(c, id, mode, downloading, percent, hasRemove, hasOpen);
    }

    private void drawDetailLeftColumn(Canvas c, String id, int mode) {
        GameMetadata meta = metaOf(id);
        String name = entryDisplayName(id);
        float hx = CONTENT_LEFT, hy = 232f * BOARD_TO_DESIGN;
        float hw = 936f * BOARD_TO_DESIGN, hh = 416f * BOARD_TO_DESIGN;
        float hr = 32f * BOARD_TO_DESIGN;

        p.setStyle(Paint.Style.FILL);
        p.setColor(UiTokens.fallbackPlate(name));
        c.drawRoundRect(hx, hy, hx + hw, hy + hh, hr, hr, p);

        android.graphics.Bitmap coverArt = marketCoverBitmap(id, 1024);
        if (coverArt != null) {
            /* 0.5.2.7：详情页有背景图优先铺图，不套 icon 色块；底部加柔和暗渐变保证标题/副标题可读。 */
            drawBitmapInRoundRect(c, coverArt, hx, hy, hw, hh, hr, true);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new android.graphics.LinearGradient(0f, hy + hh * 0.40f, 0f, hy + hh,
                    new int[]{alpha(0xFF000000, 0f), alpha(0xFF000000, 78f)}, null,
                    android.graphics.Shader.TileMode.CLAMP));
            c.drawRoundRect(hx, hy, hx + hw, hy + hh, hr, hr, p);
            p.setShader(null);
            float tx = hx + 40f * BOARD_TO_DESIGN;
            float maxTw = hw - 80f * BOARD_TO_DESIGN;
            UiTokens.TypeToken nameType = UiTokens.Type.TV_HEADLINE_L;
            text(c, fitTextTypeface(name, nameType, maxTw), tx,
                    nameType.baseline(hy + hh - 196f * BOARD_TO_DESIGN), nameType, Colors.TEXT_PRIMARY, 700);
            UiTokens.TypeToken subType = UiTokens.Type.TV_BODY_S;
            String sub = cardSubtitle(id);
            if (sub == null || sub.isEmpty()) sub = mode == DetailPage.MODE_DOWNLOAD ? "市场内容" : "已加入「我的」";
            text(c, fitTextTypeface(sub, subType, maxTw), tx,
                    subType.baseline(hy + hh - 146f * BOARD_TO_DESIGN), subType, Colors.TEXT_PRIMARY, 400);
            /* 0.5.2.9 反馈 1：类型标记独立成行，位于副标题下一行、状态行之上。 */
            drawHeroTypeTag(c, id, tx, hy + hh - 112f * BOARD_TO_DESIGN);
            int dotColor = downloadingLabel(id, mode).startsWith("下载中") ? Colors.BRAND_PRIMARY
                    : (mode == DetailPage.MODE_DOWNLOAD ? Colors.TEXT_MUTED
                    : (mode == DetailPage.MODE_UPDATE ? Colors.BRAND_ACCENT : Colors.STATUS_SUCCESS));
            float dotY = hy + hh - 34f * BOARD_TO_DESIGN;
            p.setStyle(Paint.Style.FILL);
            p.setColor(dotColor);
            c.drawCircle(tx + 8f * BOARD_TO_DESIGN, dotY, 8f * BOARD_TO_DESIGN, p);
            text(c, downloadingLabel(id, mode), tx + 28f * BOARD_TO_DESIGN,
                    UiTokens.Type.TV_LABEL_M.baseline(dotY - 22f * BOARD_TO_DESIGN),
                    UiTokens.Type.TV_LABEL_M, Colors.TEXT_PRIMARY, 500);
            strokeRound(c, hx + 0.5f, hy + 0.5f, hx + hw - 0.5f, hy + hh - 0.5f, hr - 0.5f, 1f,
                    alpha(Colors.OVERLAY_WHITE, 14f));
            drawDetailMetaIntroChips(c, id, meta, hx, hw);
            return;
        }

        /* 168 r36 图标：优先图标资源，缺省回退亮色 + 首字。 */
        float is = 168f * BOARD_TO_DESIGN, ir = 36f * BOARD_TO_DESIGN;
        float ix = hx + 56f * BOARD_TO_DESIGN, iy = hy + (hh - is) / 2f;
        android.graphics.Bitmap icon = marketIconBitmap(id);
        if (icon != null) {
            drawBitmapInRoundRect(c, icon, ix, iy, is, is, ir, false);
        } else {
            p.setColor(UiTokens.fallbackIcon(name));
            c.drawRoundRect(ix, iy, ix + is, iy + is, ir, ir, p);
            if (!name.isEmpty()) {
                UiTokens.TypeToken letterType = new UiTokens.TypeToken(700, 72f, 88f);
                textCenteredAt(c, name.substring(0, 1), ix + is / 2f,
                        iy + (is - letterType.lineHeight()) / 2f + letterType.baseline(0f),
                        letterType, Colors.TEXT_PRIMARY, 700);
            }
        }

        float tx = ix + is + 40f * BOARD_TO_DESIGN;
        float maxTw = hx + hw - 48f * BOARD_TO_DESIGN - tx;
        UiTokens.TypeToken nameType = UiTokens.Type.TV_HEADLINE_L;
        text(c, fitTextTypeface(name, nameType, maxTw), tx,
                nameType.baseline(hy + 100f * BOARD_TO_DESIGN), nameType, Colors.TEXT_PRIMARY, 700);
        UiTokens.TypeToken subType = UiTokens.Type.TV_BODY_S;
        String sub = cardSubtitle(id);
        if (sub == null || sub.isEmpty()) sub = mode == DetailPage.MODE_DOWNLOAD ? "市场内容" : "已加入「我的」";
        text(c, fitTextTypeface(sub, subType, maxTw), tx,
                subType.baseline(hy + 180f * BOARD_TO_DESIGN), subType, Colors.TEXT_SECONDARY, 400);
        /* 0.5.2.9 反馈 1：类型标记独立成行，位于副标题下一行、状态行之上。 */
        drawHeroTypeTag(c, id, tx, hy + 216f * BOARD_TO_DESIGN);
        /* Hero 上的状态行 */
        int dotColor = detailDownloading(id) ? Colors.BRAND_PRIMARY : (mode == DetailPage.MODE_DOWNLOAD ? Colors.TEXT_MUTED
                : (mode == DetailPage.MODE_UPDATE ? Colors.BRAND_ACCENT : Colors.STATUS_SUCCESS));
        float dotY = hy + 302f * BOARD_TO_DESIGN;
        p.setStyle(Paint.Style.FILL);
        p.setColor(dotColor);
        c.drawCircle(tx + 8f * BOARD_TO_DESIGN, dotY, 8f * BOARD_TO_DESIGN, p);
        String stText = downloadingLabel(id, mode);
        text(c, stText, tx + 28f * BOARD_TO_DESIGN,
                UiTokens.Type.TV_LABEL_M.baseline(dotY - 22f * BOARD_TO_DESIGN),
                UiTokens.Type.TV_LABEL_M, Colors.TEXT_PRIMARY, 500);

        drawDetailMetaIntroChips(c, id, meta, hx, hw);
    }

    /** 0.5.2.9 反馈 1：详情 Hero 内独立成行的应用类型胶囊，按载体分色。 */
    private void drawHeroTypeTag(Canvas c, String id, float x, float topY) {
        String typeLabel = detailTypeLabel(id);
        if (typeLabel.isEmpty()) return;
        int color = detailTypeColor(typeLabel);
        UiTokens.TypeToken tagType = UiTokens.Type.TV_LABEL_S;
        float tagPad = 16f * BOARD_TO_DESIGN, tagH = 40f * BOARD_TO_DESIGN;
        p.setStyle(Paint.Style.FILL);
        p.setTextSize(tagType.size());
        p.setTypeface(tagType.typeface());
        float tagW = p.measureText(typeLabel) + tagPad * 2f;
        p.setColor(alpha(color, 15f));
        c.drawRoundRect(x, topY, x + tagW, topY + tagH,
                UiTokens.Shape.BUTTON, UiTokens.Shape.BUTTON, p);
        strokeRound(c, x, topY, x + tagW, topY + tagH,
                UiTokens.Shape.BUTTON, 1.5f, alpha(color, 40f));
        p.setStyle(Paint.Style.FILL);
        text(c, typeLabel, x + tagPad,
                tagType.baseline(topY + (tagH - tagType.lineHeight()) / 2f),
                tagType, color, 600);
    }

    /** 五类载体各自的强调色（低饱和底 + 同色描边/文字）。 */
    private static int detailTypeColor(String typeLabel) {
        if (DetailTypeLabel.FC.equals(typeLabel)) return Colors.BRAND_ACCENT;
        if (DetailTypeLabel.MINI_GAME.equals(typeLabel)) return Colors.STATUS_SUCCESS;
        if (DetailTypeLabel.MINI_APP.equals(typeLabel)) return Colors.BRAND_PRIMARY;
        if (DetailTypeLabel.H5.equals(typeLabel)) return Colors.HANDHELD_ACCENT_BLUE;
        if (DetailTypeLabel.WEB.equals(typeLabel)) return Colors.TEXT_TERTIARY;
        return Colors.TEXT_SECONDARY;
    }

    /** 详情左栏下半部分：元信息行 + 介绍卡 + 输入方式 chips（背景图分支与非图分支共用）。 */
    private void drawDetailMetaIntroChips(Canvas c, String id, GameMetadata meta, float hx, float hw) {
        /* 元信息行 @y664：类型胶囊已上移到 Hero（0.5.2.9 反馈 1），这里恢复纯元信息。 */
        float metaCursor = CONTENT_LEFT;
        long bytes = detailSizeBytes(id);
        tv.wanban.service.market.ContentInfo info = detailContent(id);
        StringBuilder metaLine = new StringBuilder(info == tv.wanban.service.market.ContentInfo.EMPTY ? "" : info.categoryLabel());
        if (bytes > 0L) {
            if (metaLine.length() > 0) metaLine.append(" · ");
            metaLine.append(HallCardText.sizeHint(bytes).replace("未下载 ", ""));
        }
        for (String tag : info.tags) metaLine.append(" · ").append(tag);
        text(c, fitTextTypeface(metaLine.toString(), UiTokens.Type.TV_BODY_S, hw), metaCursor, UiTokens.Type.TV_BODY_S.baseline(664f * BOARD_TO_DESIGN),
                UiTokens.Type.TV_BODY_S, Colors.TEXT_SECONDARY, 400);

        /* 介绍卡（v0.5.4.2）：简介最多 200 字，卡片随行数加高，超出以「…」收尾；输入方式行随卡片下移。 */
        float introX = hx + 36f * BOARD_TO_DESIGN;
        float introW = hw - 72f * BOARD_TO_DESIGN;
        java.util.List<String> introLines = detailIntroLines(detailIntroText(id), introW, DETAIL_INTRO_MAX_CHARS);
        boolean compact = introLines.size() >= 5;
        float introPadTop = (compact ? 32f : 42f) * BOARD_TO_DESIGN;
        float introStep = (compact ? 36f : 40f) * BOARD_TO_DESIGN;
        float introPadBottom = (compact ? 20f : 38f) * BOARD_TO_DESIGN;
        float cy = 714f * BOARD_TO_DESIGN;
        float ch = introPadTop + Math.max(0, introLines.size() - 1) * introStep
                + UiTokens.Type.TV_BODY_S.lineHeight() + introPadBottom;
        ch = introLines.isEmpty() ? 0f : Math.max(ch, 196f * BOARD_TO_DESIGN);
        if (!introLines.isEmpty()) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(Colors.BG_SURFACE);
        c.drawRoundRect(hx, cy, hx + hw, cy + ch, UiTokens.Shape.SHEET, UiTokens.Shape.SHEET, p);
        strokeRound(c, hx, cy, hx + hw, cy + ch, UiTokens.Shape.SHEET, 1f, Colors.BORDER_OUTLINE);
        UiTokens.TypeToken introType = UiTokens.Type.TV_BODY_S;
        for (int i = 0; i < introLines.size(); i++) {
            float lineTop = cy + introPadTop + i * introStep;
            text(c, introLines.get(i), introX, introType.baseline(lineTop), introType,
                    Colors.TEXT_SECONDARY, 400);
        }

        }
        /* 输入方式行：标题 + 4 枚 chip 144×56 r10（x=292 / 448 / 604 / 760） */
        float rowY = cy + ch + 16f * BOARD_TO_DESIGN, rowH = 56f * BOARD_TO_DESIGN;
        UiTokens.TypeToken labelType = UiTokens.Type.TV_BODY_S;
        text(c, "输入方式", CONTENT_LEFT,
                labelType.baseline(rowY + (rowH - labelType.lineHeight()) / 2f),
                labelType, Colors.TEXT_SECONDARY, 400);
        String[] chips = {"遥控器", "手柄", "键盘", "手机"};
        int dev = GameCatalog.devices(id);
        if (dev == 0 && meta != null) dev = GameMetadata.DEV_REMOTE | GameMetadata.DEV_KEYBOARD | GameMetadata.DEV_GAMEPAD;
        boolean[] supported = {
                (dev & GameMetadata.DEV_REMOTE) != 0,
                (dev & GameMetadata.DEV_GAMEPAD) != 0,
                (dev & GameMetadata.DEV_KEYBOARD) != 0,
                (dev & GameMetadata.DEV_MOUSE) != 0 || meta != null,
        };
        float[] chipX = {292f, 448f, 604f, 760f};
        for (int i = 0; i < 4; i++) {
            float cx = chipX[i] * BOARD_TO_DESIGN, cw = 144f * BOARD_TO_DESIGN;
            boolean on = supported[i];
            p.setStyle(Paint.Style.FILL);
            p.setColor(on ? Colors.BG_ELEVATED : Colors.BG_SURFACE);
            c.drawRoundRect(cx, rowY, cx + cw, rowY + rowH, UiTokens.Shape.BUTTON, UiTokens.Shape.BUTTON, p);
            strokeRound(c, cx, rowY, cx + cw, rowY + rowH, UiTokens.Shape.BUTTON, 1f,
                    on ? Colors.BRAND_PRIMARY : Colors.BORDER_OUTLINE);
            UiTokens.TypeToken ct = UiTokens.Type.TV_LABEL_S;
            textCenteredAt(c, chips[i], cx + cw / 2f,
                    rowY + (rowH - ct.lineHeight()) / 2f + ct.baseline(0f), ct,
                    on ? Colors.TEXT_PRIMARY : Colors.TEXT_MUTED, 500);
        }
    }

    /** 详情卡类型标签：按载体口径由现有元数据推导，见 {@link DetailTypeLabel}。 */
    private String detailTypeLabel(String id) {
        GameMetadata meta = metaOf(id);
        SourceIndex.Item item = appLibrary == null ? null : appLibrary.item(id);
        tv.wanban.service.market.ContentInfo info = detailContent(id);
        if ("EMU".equals(info.kind)) return info.platformLabel();
        return DetailTypeLabel.of(
                meta == null ? null : meta.kind,
                item == null ? null : item.kind,
                item == null ? null : item.type,
                WebGameModule.isOffline(id));
    }

    private String downloadingLabel(String id, int mode) {
        if (detailDownloading(id)) return "下载中 " + detailPercent(id) + "%";
        if (mode == DetailPage.MODE_DOWNLOAD) return "未安装";
        if (mode == DetailPage.MODE_UPDATE) return "已安装 · 可更新";
        return "已安装";
    }

    private void drawDetailPanel(Canvas c, String id, int mode, boolean downloading, int percent,
            boolean hasRemove, boolean hasOpen) {
        float px0 = DETAIL_PANEL_X * BOARD_TO_DESIGN, py0 = DETAIL_PANEL_Y * BOARD_TO_DESIGN;
        float pw = 684f * BOARD_TO_DESIGN, ph = 738f * BOARD_TO_DESIGN;
        p.setStyle(Paint.Style.FILL);
        p.setColor(Colors.BG_SURFACE);
        c.drawRoundRect(px0, py0, px0 + pw, py0 + ph, UiTokens.Shape.SHEET, UiTokens.Shape.SHEET, p);
        strokeRound(c, px0, py0, px0 + pw, py0 + ph, UiTokens.Shape.SHEET, 1f, Colors.BORDER_OUTLINE);

        /* 状态行 */
        int dotColor = downloading ? Colors.BRAND_PRIMARY
                : (mode == DetailPage.MODE_DOWNLOAD ? Colors.TEXT_MUTED
                : (mode == DetailPage.MODE_UPDATE ? Colors.BRAND_ACCENT : Colors.STATUS_SUCCESS));
        p.setStyle(Paint.Style.FILL);
        p.setColor(dotColor);
        float dotCx = px0 + 46f * BOARD_TO_DESIGN, dotCy = py0 + 52f * BOARD_TO_DESIGN;
        c.drawCircle(dotCx, dotCy, 7f * BOARD_TO_DESIGN, p);
        UiTokens.TypeToken stType = UiTokens.Type.TV_BODY_M;
        String stText = downloadingLabel(id, mode);
        float stX = px0 + 64f * BOARD_TO_DESIGN;
        text(c, stText, stX, py0 + 62f * BOARD_TO_DESIGN, stType, Colors.TEXT_PRIMARY, 600);
        p.setTextSize(stType.size());
        p.setTypeface(UiTokens.typefaceForWeight(600));
        float endX = stX + p.measureText(stText) + 16f * BOARD_TO_DESIGN;
        if (mode == DetailPage.MODE_UPDATE) {
            float bw = 92f * BOARD_TO_DESIGN, bh = 30f * BOARD_TO_DESIGN;
            float by = dotCy - bh / 2f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(alpha(Colors.BRAND_ACCENT, 15f));
            c.drawRoundRect(endX, by, endX + bw, by + bh, UiTokens.Shape.PILL, UiTokens.Shape.PILL, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setColor(alpha(Colors.BRAND_ACCENT, 40f));
            c.drawRoundRect(endX, by, endX + bw, by + bh, UiTokens.Shape.PILL, UiTokens.Shape.PILL, p);
            p.setStyle(Paint.Style.FILL);
            UiTokens.TypeToken bt = UiTokens.Type.TV_LABEL_S;
            textCenteredAt(c, "可更新", endX + bw / 2f,
                    by + (bh - bt.lineHeight()) / 2f + bt.baseline(0f), bt, Colors.BRAND_ACCENT, 600);
        }

        /* 格 196×160 r14；下载中主键为「后台下载」，其右侧（右中位 456,272）新增「取消下载」 */
        int[] cells = {DetailPage.CELL_FAVORITE, DetailPage.CELL_REMOVE, DetailPage.CELL_CLOSE,
                DetailPage.CELL_PRIMARY, DetailPage.CELL_OPEN, DetailPage.CELL_CANCEL_DOWNLOAD,
                DetailPage.CELL_INFO, DetailPage.CELL_HELP, DetailPage.CELL_NOTES};
        for (int cell : cells) {
            if (!detailCellVisible(cell, hasRemove, hasOpen, downloading)) continue;
            float left = px0 + DetailPage.CELL_X[cell] * BOARD_TO_DESIGN;
            float top = py0 + DetailPage.CELL_Y[cell] * BOARD_TO_DESIGN;
            float w = DetailPage.CELL_W * BOARD_TO_DESIGN, h = DetailPage.CELL_H * BOARD_TO_DESIGN;
            boolean focus = detailCell == cell;
            boolean primary = cell == DetailPage.CELL_PRIMARY;
            boolean fav = hall.isFavorite(id);
            String label;
            String glyph;
            if (cell == DetailPage.CELL_INFO || cell == DetailPage.CELL_HELP || cell == DetailPage.CELL_NOTES) {
                label = cell == DetailPage.CELL_INFO ? "简介" : cell == DetailPage.CELL_HELP ? "操作说明" : "更新说明";
                glyph = "info";
            } else if (cell == DetailPage.CELL_FAVORITE) {
                label = DetailPage.favoriteLabel(fav); glyph = "fav";
            } else if (cell == DetailPage.CELL_CLOSE) {
                label = DetailPage.CLOSE_LABEL; glyph = "close";
            } else if (cell == DetailPage.CELL_REMOVE) {
                label = DetailPage.removeLabel(detailRemoveConfirm); glyph = "remove";
            } else if (cell == DetailPage.CELL_CANCEL_DOWNLOAD) {
                label = DetailPage.CANCEL_DOWNLOAD_LABEL; glyph = "close";
            } else if (cell == DetailPage.CELL_PRIMARY) {
                label = DetailPage.primaryLabel(mode, detailLatestVersion(id), percent, downloading);
                glyph = !downloading && mode == DetailPage.MODE_INSTALLED ? "play" : "download";
            } else {
                label = DetailPage.OPEN_LABEL; glyph = "play";
            }
            int fill = primary ? Colors.BRAND_PRIMARY : Colors.BG_ELEVATED;
            p.setStyle(Paint.Style.FILL);
            p.setColor(fill);
            float rad = UiTokens.Shape.GRID_CELL;
            c.drawRoundRect(left, top, left + w, top + h, rad, rad, p);
            if (primary) strokeRound(c, left, top, left + w, top + h, rad, 2f, alpha(Colors.BG_BASE, 30f));
            if (focus) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(UiTokens.FOCUS_STROKE);
                p.setColor(primary ? Colors.TEXT_PRIMARY : Colors.BRAND_PRIMARY);
                float half = UiTokens.FOCUS_STROKE / 2f;
                c.drawRoundRect(left - half, top - half, left + w + half, top + h + half,
                        rad + half, rad + half, p);
                p.setStyle(Paint.Style.FILL);
            } else if (!primary) {
                strokeRound(c, left, top, left + w, top + h, rad, 1f, Colors.BORDER_OUTLINE);
            }
            int fg = primary ? Colors.BG_BASE
                    : (cell == DetailPage.CELL_REMOVE || cell == DetailPage.CELL_CANCEL_DOWNLOAD
                            ? Colors.STATUS_ERROR : Colors.TEXT_SECONDARY);
            drawDetailGlyph(c, glyph, left + w / 2f, top + 60f * BOARD_TO_DESIGN,
                    fav && cell == DetailPage.CELL_FAVORITE ? Colors.BRAND_PRIMARY : fg, fav && cell == DetailPage.CELL_FAVORITE);
            UiTokens.TypeToken lt = cell == DetailPage.CELL_PRIMARY && label.length() > 8
                    ? UiTokens.Type.TV_LABEL_M : UiTokens.Type.TV_LABEL_M.withWeight(600);
            String shown = fitTextTypeface(label, lt, w - 14f * BOARD_TO_DESIGN);
            textCenteredAt(c, shown, left + w / 2f,
                    top + (h - lt.lineHeight()) / 2f + lt.baseline(0f) + 38f * BOARD_TO_DESIGN,
                    lt, fg, lt.weight);
        }
        /* 0.5.2.7 反馈：去掉面板底部「按 M 键也可收藏 / xx 版本提示」等脚注文字，按钮区已自解释。 */
    }

    /** 详情页简介卡上限（v0.5.4.2）：最多 200 字，超出以「…」收尾。 */
    static final int DETAIL_INTRO_MAX_CHARS = 200;
    /** 简介卡最多 6 行（36 字 / 行 ≈ 216 字容量 ≥ 200 字），行距 / 内边距按行数自适应。 */
    static final int DETAIL_INTRO_MAX_LINES = 6;

    /**
     * 按宽度贪心折行（纯几何，不依赖排版引擎换行）：先按 {@code maxChars} 截断，超长补「…」；
     * 超过 {@code DETAIL_INTRO_MAX_LINES} 行的尾巴在最后一行以「…」收束，保证卡片高度可预期。
     */
    private java.util.List<String> detailIntroLines(String body, float maxW, int maxChars) {
        java.util.List<String> lines = new java.util.ArrayList<String>();
        String s = body == null ? "" : body.replace('\n', ' ').replace('\r', ' ').trim();
        boolean clipped = s.length() > maxChars;
        if (clipped) s = s.substring(0, maxChars).trim();
        UiTokens.TypeToken type = UiTokens.Type.TV_BODY_S;
        p.setTextSize(type.size());
        p.setTypeface(type.typeface());
        int pos = 0;
        while (pos < s.length() && lines.size() < DETAIL_INTRO_MAX_LINES) {
            int end = pos + 1;
            while (end <= s.length() && p.measureText(s, pos, end) <= maxW) end++;
            end = Math.max(pos + 1, end - 1);
            String line = s.substring(pos, end);
            boolean last = end >= s.length();
            if (last && clipped) {
                line = line + "…";
                while (line.length() > 1 && p.measureText(line) > maxW) {
                    line = line.substring(0, line.length() - 2) + "…";
                }
            }
            lines.add(line);
            pos = end;
            while (pos < s.length() && s.charAt(pos) == ' ') pos++;
        }
        if (pos < s.length() && !lines.isEmpty()) {
            int lastIdx = lines.size() - 1;
            String line = lines.get(lastIdx);
            while (line.length() > 1 && p.measureText(line + "…") > maxW) {
                line = line.substring(0, line.length() - 1);
            }
            lines.set(lastIdx, line + "…");
        }
        return lines;
    }

    private void strokeRound(Canvas c, float l, float t, float r, float b, float radius,
            float widthPx, int color) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(widthPx);
        p.setColor(color);
        float h = widthPx / 2f;
        c.drawRoundRect(l + h, t + h, r - h, b - h, Math.max(0f, radius - h), Math.max(0f, radius - h), p);
        p.setStyle(Paint.Style.FILL);
    }

    /** 纯几何矢量图标（不依赖字体符号，避免电视字体缺字形豆腐块）。 */
    private void drawDetailGlyph(Canvas c, String kind, float cx, float cy, int color, boolean filled) {
        p.setColor(color);
        p.setStrokeWidth(3.5f * BOARD_TO_DESIGN);
        p.setStrokeCap(Paint.Cap.ROUND);
        float s = BOARD_TO_DESIGN;
        if ("play".equals(kind)) {
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(cx - 14f * s, cy - 20f * s);
            path.lineTo(cx + 20f * s, cy);
            path.lineTo(cx - 14f * s, cy + 20f * s);
            path.close();
            p.setStyle(Paint.Style.FILL);
            c.drawPath(path, p);
        } else if ("download".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            c.drawLine(cx, cy - 20f * s, cx, cy + 12f * s, p);
            c.drawLine(cx - 13f * s, cy, cx, cy + 13f * s, p);
            c.drawLine(cx + 13f * s, cy, cx, cy + 13f * s, p);
            c.drawLine(cx - 19f * s, cy + 20f * s, cx + 19f * s, cy + 20f * s, p);
        } else if ("close".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            c.drawLine(cx - 14f * s, cy - 14f * s, cx + 14f * s, cy + 14f * s, p);
            c.drawLine(cx + 14f * s, cy - 14f * s, cx - 14f * s, cy + 14f * s, p);
        } else if ("remove".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            c.drawCircle(cx, cy, 19f * s, p);
            c.drawLine(cx - 10f * s, cy, cx + 10f * s, cy, p);
        } else if ("info".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            c.drawRoundRect(cx - 16f * s, cy - 20f * s, cx + 16f * s, cy + 20f * s, 3f * s, 3f * s, p);
            for (int row = -1; row <= 1; row++)
                c.drawLine(cx - 9f * s, cy + row * 10f * s, cx + 9f * s, cy + row * 10f * s, p);
        } else if ("fav".equals(kind)) {
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(cx, cy + 18f * s);
            path.cubicTo(cx - 24f * s, cy + 2f * s, cx - 24f * s, cy - 18f * s, cx - 10f * s, cy - 19f * s);
            path.cubicTo(cx - 3f * s, cy - 19f * s, cx, cy - 13f * s, cx, cy - 12f * s);
            path.cubicTo(cx, cy - 13f * s, cx + 3f * s, cy - 19f * s, cx + 10f * s, cy - 19f * s);
            path.cubicTo(cx + 24f * s, cy - 18f * s, cx + 24f * s, cy + 2f * s, cx, cy + 18f * s);
            path.close();
            p.setStyle(filled ? Paint.Style.FILL : Paint.Style.STROKE);
            c.drawPath(path, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    private void drawSettingsRows(Canvas c) {
        /* v0.4.2：设置页改为「左导航 + 行列表」，整页交给 SettingsScreen 按设计稿自绘。 */
        settingsScreen().draw(c);
    }

    private SettingsScreen settingsScreen() {
        if (settingsScreen == null) settingsScreen = new SettingsScreen(this, getContext());
        return settingsScreen;
    }

    /* v0.4.0.3：设置页左栏最上方再按上键，焦点交回顶部 tab 行。 */
    public void settingsFocusTopTab() {
        hall.setTabFocused(true);
        invalidate();
    }

    /* v0.2.5.2: 后台下载跑完以后把介绍卡的状态/进度/按钮一起拉齐。 */
    private void syncIntroCard() {
        if (!intro.visible()) return;
        String id = intro.gameId();
        if (dexRuntime.isApp(id)) {
            intro.sync(appLibrary.state(id), appLibrary.percent(id), appLibrary.error(id));
        } else {
            intro.sync(library.state(id), library.percent(id), library.error(id));
        }
    }

    /* v0.2.5.2: 大厅卡片详情覆盖层（收藏/取消收藏 · 进入游戏 · 移除游戏）。 */
    private void drawCardMenu(Canvas c) {
        String id = cardMenu.gameId();
        GameMetadata meta = metaOf(id);
        /* v0.2.5.9: 弹窗里也要给出手柄/遥控器的按键说明，遥控器可玩只给人工确认过的条目。 */
        cardMenu.draw(c, meta == null ? ("游戏 " + id) : meta.name,
                cardSubtitle(id), hall.isFavorite(id),
                library.controls(id), meta != null && meta.remotePlayable);
    }

    /* v0.2.5.1: 下载介绍卡覆盖层，四态各给一组按钮。 */
    private void drawIntroCard(Canvas c) {
        String id = intro.gameId();
        GameMetadata meta = metaOf(id);
        boolean remote = meta != null && meta.remotePlayable;
        p.setStyle(Paint.Style.FILL);
        p.setColor(SCRIM); c.drawRect(0, 0, 1280, 720, p);
        /* v0.2.5.9: 市场引导卡放大到 (300,96)-(980,586)，给遥控器提示与按键说明腾出位置。 */
        /* v0.3.0: 弹层圆角走 RADIUS_SHEET，标题 Subtitle、正文与说明 Caption，不再出现 19/20/21/32 裸字号。 */
        card(c, 300f, 96f, 680f, 490f, true, RADIUS_SHEET);
        text(c, meta == null ? ("游戏 " + id) : meta.name, 340f, 158f, TYPE_SUBTITLE, TEXT_PRIMARY, true);
        text(c, meta == null ? "" : cardSubtitle(id), 340f, 196f, TYPE_CAPTION, TEXT_SECONDARY, false);
        /* v0.2.5.9: 只有人工确认过「方向键 + A」的条目才标遥控器可玩。 */
        if (remote) text(c, GameCardMenu.REMOTE_HINT, 340f, 234f, TYPE_CAPTION, PRIMARY, true);
        float lineY = 278f;
        for (String line : GameCardMenu.wrap(library.controls(id), TYPE_CAPTION, 600f, 3)) {
            text(c, line, 340f, lineY, TYPE_CAPTION, TEXT_PRIMARY, false);
            lineY += TYPE_CAPTION * 1.5f;
        }
        String statusText = intro.state() == HallCardText.UPDATABLE && dexRuntime.isApp(id)
                ? DownloadIntroCard.statusLine(intro.state(), intro.percent(), intro.error(),
                        appLibrary.installedVersion(id), appLibrary.latestVersion(id))
                : DownloadIntroCard.statusLine(intro.state(), intro.percent(), intro.error());
        text(c, statusText, 340f, 390f, TYPE_CAPTION,
                intro.state() == HallCardText.FAILED ? ERROR : TEXT_PRIMARY, false);
        if (intro.state() == HallCardText.DOWNLOADING) {
            /* v0.3.0: 进度条圆角也走 token（UNIT × 3 = 8 设计像素），不再裸写 8f。 */
            p.setColor(SURFACE_ELEVATED);
            c.drawRoundRect(340f, 404f, 940f, 420f, UNIT * 3f, UNIT * 3f, p);
            p.setColor(PRIMARY);
            float fill = 600f * Math.max(0, Math.min(100, intro.percent())) / 100f;
            c.drawRoundRect(340f, 404f, 340f + fill, 420f, UNIT * 3f, UNIT * 3f, p);
        }
        int[] actions = intro.actions();
        float w = DownloadIntroCard.buttonWidth(actions.length);
        for (int i = 0; i < actions.length; i++) {
            float left = DownloadIntroCard.buttonX(i, actions.length);
            boolean on = intro.focused() == i;
            p.setColor(on ? FOCUS_SURFACE : SURFACE);
            c.drawRoundRect(left + 6f, DownloadIntroCard.BUTTON_Y,
                    left + w - 6f, DownloadIntroCard.BUTTON_Y + DownloadIntroCard.BUTTON_H,
                    RADIUS_CARD, RADIUS_CARD, p);
            if (on) {
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(FOCUS_STROKE); p.setColor(PRIMARY);
                c.drawRoundRect(left + 6f, DownloadIntroCard.BUTTON_Y,
                        left + w - 6f, DownloadIntroCard.BUTTON_Y + DownloadIntroCard.BUTTON_H,
                        RADIUS_CARD, RADIUS_CARD, p);
                p.setStyle(Paint.Style.FILL);
            }
            /* v0.3.0: 按钮标题走 Body 并用真实居中，不再用 label.length()*11 估算字宽。 */
            String label = DownloadIntroCard.label(actions[i], hall.isFavorite(id));
            textCenter(c, label, left + w / 2f,
                    DownloadIntroCard.BUTTON_Y + DownloadIntroCard.BUTTON_H / 2f + TYPE_BODY * 0.36f,
                    TYPE_BODY, on ? PRIMARY : TEXT_SECONDARY, on);
        }
    }

    private int cardAtHall(float x, float y) { return hall.cardAt(x, y, menuScroll); }

    /* v0.2.6.4: 导航命中已改为顶部横向项（见顶部 hallTabAt），旧左侧 rail 命中整体移除。 */

    /** 手机点 Tab：切过去、清焦点、回到顶部并重画；同 Tab 重复点不重置滚动。 */
    private void selectHallTab(int tab) {
        if(settingsScreen!=null&&hall.tab()==HallModel.TAB_SETTINGS&&tab!=HallModel.TAB_SETTINGS){
            if(settingsScreen.backupBusy()){showToast("正在处理存档，请稍候");return;}
            settingsScreen.leaveSettings();
        }
        musicPanel.close();
        boolean changed = hall.tab() != tab;
        hall.setTab(tab);
        hall.setTabFocused(false);
        if (changed) { hall.setCardIndex(0); menuScroll = 0f; }
        if (changed && tab == HallModel.TAB_SETTINGS) settingsScreen().enterHome();
        menuDragging = false;
        selected = hall.cardIndex();
        scrollToSelected();
        invalidate();
    }

    /* Farthest scroll offset the current card stack allows. */
    private float menuLimit() {
        if (hall.grid() != null) return hall.grid().limit(hall.contentHeight());
        return Math.max(0f, hallContentHeight() - MENU_BOTTOM);
    }

    private boolean scrollMenu(float delta) {
        float limit = menuLimit();
        if (limit <= 0f) return false;
        float next = Math.max(0f, Math.min(limit, menuScroll + delta));
        if (next == menuScroll) return false;
        menuScroll = next;
        invalidate();
        return true;
    }

    /* v0.2.6.6（1220 反馈 2）：右侧滚动条整条去掉，大厅不再画滚动条。 */

    /**
     * v0.3.0: 卡片底盘。圆角 18px（RADIUS_CARD），平态 SURFACE + Outline 描边，
     * 焦点态提亮到 FOCUS_SURFACE + 3px 主色描边（上浮由调用方减 FOCUS_LIFT）。
     */
    private void card(Canvas c, float x, float y, float w, float h, boolean focus) {
        card(c, x, y, w, h, focus, RADIUS_CARD);
    }

    /** v0.3.0: 卡片圆角 18px、弹层圆角 24px，两档都走 token，不再就地写死。 */
    private void card(Canvas c, float x, float y, float w, float h, boolean focus, float radius) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(focus ? FOCUS_SURFACE : SURFACE);
        c.drawRoundRect(x, y, x + w, y + h, radius, radius, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(focus ? FOCUS_STROKE : 1f);
        p.setColor(focus ? PRIMARY : OUTLINE);
        c.drawRoundRect(x + 2, y + 2, x + w - 2, y + h - 2, radius, radius, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void text(Canvas c, String s, float x, float y, float size, int color, boolean bold) {
        p.setColor(color); p.setTextSize(size); p.setTypeface(bold ? Typeface.create("sans-serif",Typeface.BOLD) : Typeface.create("sans-serif",Typeface.NORMAL));
        c.drawText(s,x,y,p);
    }
    /**
     * v0.3.0 修复：按传入的<b>中心点</b>横向居中。
     *
     * <p>旧实现 {@code text(..., bold, true)} 一律按整屏宽度 {@code W} 居中，
     * 会丢掉传入的 x —— 导航栏文字因此飘到屏幕正中。居中的基准必须由调用方
     * 按各自的控件几何给出，这里只负责减掉半个文字宽度。
     */
    private void textCenter(Canvas c, String s, float centerX, float y, float size, int color, boolean bold) {
        p.setColor(color); p.setTextSize(size); p.setTypeface(bold ? Typeface.create("sans-serif",Typeface.BOLD) : Typeface.create("sans-serif",Typeface.NORMAL));
        c.drawText(s, centerX - p.measureText(s) / 2f, y, p);
    }
    private void drawClock(Canvas c, float right, float baseline) {
        long now=System.currentTimeMillis();
        if(now/60000!=clockMinute){clockMinute=now/60000;clockText=clockFormat.format(new java.util.Date(now));}
        /* 0.5.2.7 反馈：时钟改走 TV_TITLE_M（32/44）+ text/primary，清晰正常显示。 */
        p.setColor(Colors.TEXT_PRIMARY);
        p.setTextSize(CLOCK_TYPE.size());
        p.setTypeface(CLOCK_TYPE.typeface());
        c.drawText(clockText, right - p.measureText(clockText), baseline, p);
    }

    /** v0.2.6.4（1220 反馈 6）：电视版虚拟按键已删除，手机虚拟键的显隐只看 phone_pad_on，跨游戏记住。 */
    private boolean phonePadVisible() {
        return phonePadOn && !television && !inMenu() && !pauseDialog.visible() && !reader.visible() && !appDialog.visible()
                && !directAppPointer();
    }

    private boolean directAppPointer() {
        return dexRuntime.isApp(screen) && InputSpec.of(screen).pointer().needsPointer();
    }

    /** v0.2.6.4：暂停面板那一格开关只服务手机虚拟键。 */
    private boolean padOnForDevice() { return phonePadOn; }

    private boolean phoneLayout() { return !television; }

    /** v0.2.5.4: 设置页「按键调试」，默认关；开着才显示按键提示与最近按键。 */
    private boolean keyDebugOn() { return prefs.getBoolean("key_debug", false); }

    /** ④: 有没有"真手柄"——有 SOURCE_GAMEPAD 且不是虚拟输入设备即算。 */
    private boolean hasPhysicalGamepad() {
        InputManager im = (InputManager) getContext().getSystemService(Context.INPUT_SERVICE);
        if (im == null) return false;
        return TvPadPolicy.hasPhysicalGamepad(im.getInputDeviceIds(), id -> {
            InputDevice device = im.getInputDevice(id);
            if (device == null) return null;
            return new TvPadPolicy.DeviceInfo(
                    (device.getSources() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD,
                    device.isVirtual());
        });
    }

    /** ④: 手柄插拔后立刻重算显隐，暂停面板里的开关文案同步刷新。 */
    public void onGamepadChanged() {
        refreshPlayerDevices();
        if (homeActive()) {
            cancelHomeGesture();
            navigationDirection = -1;
            gamepadInput.reset();
            input.clear();
        }
        appAxisDirections.clear();
        dexRuntime.refreshInputDevices();
        hallDirty = true;
        gamepadPresent = hasPhysicalGamepad();
        syncPadState();
        invalidate();
    }

    /** v0.2.5.2: 暂停面板「按键样式」显示的是手机虚拟按键当前模式（方向键 / 摇杆）。 */
    private boolean padShown() { return virtualPad.mode() == VirtualPadInput.MODE_JOYSTICK; }

    /** v0.2.6.4: 显隐开关只剩手机虚拟键一套，落盘 phone_pad_on，跨游戏记住。 */
    private void setPadOn(boolean on) {
        phonePadOn = on;
        prefs.edit().putBoolean("phone_pad_on", on).apply();
        syncPadState();
        resetController();
        showToast(on ? "虚拟按键显示已开启" : "虚拟按键显示已关闭");
        refreshPlayerDevices();
        invalidate();
    }

    /** v0.2.6.4: 暂停面板与当前设备的虚拟按键状态对齐（可用性/样式/开关/布局）。 */
    private void syncPadState() {
        pauseDialog.setPad(phoneLayout() && !inMenu(), padShown(), padOnForDevice(), phoneLayout());
        /* v0.2.5.4: 暂停面板底部的操作提示同样归「按键调试」管。 */
        pauseDialog.setKeyDebug(keyDebugOn());
    }

    /** v0.2.5.4: 进入"可能长按"状态；500ms 由 hookKeyHold 统一判定。 */
    private void armCardHold(boolean touch) {
        cardHoldAt = SystemClock.uptimeMillis();
        cardHoldArmed = true;
        cardHoldFired = false;
        cardHoldTouch = touch;
        invalidate();
    }

    private void clearCardHold() {
        cardHoldAt = 0; cardHoldArmed = false; cardHoldFired = false; cardHoldTouch = false;
    }

    /** v0.2.5.4: 500ms 长按统一判定 —— START 呼出暂停面板，卡片呼出详情。 */
    private void hookKeyHold() {
        long now = SystemClock.uptimeMillis();
        tickStartHold(now);
        if (!cardHoldArmed || cardHoldFired) return;
        if (now - cardHoldAt < 500) return;
        if (pressedCard != null && (!homeActive() || !sameCard() || !cardFocused())) {
            cancelHomeGesture();
            return;
        }
        cardHoldFired = true;
        cardHoldAt = 0;
        openCardMenu();
        invalidate();
    }

    /** 手机虚拟按键切到下一套布局样式（仅设置页入口兜底；游戏内走顶部小按键）。 */
    private void cyclePadStyleFromSettings() {
        if (!virtualPad.cycleStyle(SystemClock.uptimeMillis(), virtualSink)) return;
        syncPadState();
        resetController();
        invalidate();
    }

    /**
     * ⑤: 大厅返回键先弹「取消 / 退出」。
     *
     * <p>v0.2.6.4（1220 反馈 5）：游戏页和市场页往下翻着找游戏时，返回键不再一上来就问退出——
     * 只要滚动超过 6 行、或者顶部 tab 已经被滚出屏幕，第一次返回先把列表回到顶部，
     * 第二次返回才弹是否退出。
     */
    private boolean handleHallBack() {
        if (hallExit.isVisible()) {
            hallExit.close();
            invalidate();
            return true;
        }
        if (hallScrolledAway()) {
            menuScroll = 0f;
            /* v0.2.6.8（1220 反馈 1，方案 A）：回顶不能只拉视图，焦点也要一起收回第一行
               （列沿用当前 displayColumn，落空则退到该行第一张），否则焦点框还留在下方那张
               屏幕外看不见的卡片上。 */
            hall.focusFirstRow();
            selected = hall.cardIndex();
            invalidate();
            return true;
        }
        if (managingApps && hall.tab() == HallModel.TAB_MINE) {
            managingApps = false; updatesOnly = false;
            hallRefresh(); menuScroll = 0f; hallFocus.focusDiscovery(); invalidate(); return true;
        }
        hallExit.open();
        invalidate();
        return true;
    }

    /**
     * 大厅列表是否已经滚离顶部：滚过 6 行卡片，或顶部导航被完全滚走，都算「滚远了」。
     * 设置页只有几行、没有长列表，不参与这套返回键分级。
     */
    private boolean hallScrolledAway() {
        if (hall.tab() == HallModel.TAB_SETTINGS) return false;
        if (hall.grid() != null) return menuScroll > 0;
        if (menuScroll <= 0f) return false;
        float sixRows = 6f * (GameCatalog.CARD_H + GameCatalog.CARD_GAP_Y);
        return menuScroll >= sixRows || menuScroll >= TOPBAR_H;
    }

    /** ⑤: MainActivity 注入"真正退出应用"的动作，View 自己不持有 Activity。 */
    public void setExitHost(Runnable host) {
        exitHost = host;
    }

    /**
     * v0.4.0.x：手机键鼠「键盘」模式的派发出口。
     *
     * <p>键盘按键要按真实键盘语义走完整条分发链（{@code Activity.dispatchKeyEvent} →
     * DecorView → 焦点 View），菜单键别名兜底、重复计数规则才和物理键盘一致。
     * 沿用「View 不持有 Activity」的约定：宿主 Activity 启动时把这个出口注进来。
     */
    public interface KeySink {
        boolean dispatch(KeyEvent event);
    }

    private KeySink keySink;

    public void setKeySink(KeySink sink) {
        keySink = sink;
    }

    boolean isHallExitVisible() {
        return hallExit.isVisible();
    }

    /** ⑤: 确认框的按键语义统一交给 FocusModel：左右换项、OK 确认、返回键取消。 */
    private void handleHallExitKey(int keyCode, KeyEvent event) {
        if (event != null && event.getAction() == KeyEvent.ACTION_UP) return;
        routeKeyToken(keyCode, event, hallExitFocus);
    }

    private void handleHallExitTouch(MotionEvent event, float x, float y) {
        routePointer(event, hallExitFocus, x, y);
    }

    private void activateHallExit() {
        int result = hallExit.activate();
        hallExit.close();
        invalidate();
        if (result == HallExitPrompt.RESULT_EXIT && exitHost != null) exitHost.run();
    }

    /**
     * v0.2.6.7（0.2.6.6 反馈 3 / A）：返回键按统一覆盖层优先级栈收敛，顺序固定：
     * 取消下载 → 下载卡（intro） → 卡片菜单 → 退出确认 → 暂停面板 → 页面级回顶/退出。
     *
     * <p>此前这里是逐对象 if 链且缺 intro 分支，导致市场未下载卡片弹层按返回会直接
     * 弹「是否退出应用」。层级顺序抽到 {@link BackLayerStack#resolve} 里做纯逻辑判定，
     * 单测可覆盖；本方法只按判定结果分派，每个分支都 invalidate() 并 return true。
     */
    public boolean handleBack() {
        if (homeActive()) cancelHomeGesture();
        if (reader.visible()) return reader.back();
        if (appDialog.visible()) return appDialog.back();
        if (filters.visible()) return filters.back();
        if (contentPanel.visible()) return contentPanel.back();
        if (discovery.visible()) { closeDiscovery(); return true; }
        /* v0.3.0.1：扫码浮层是最高一层，返回键先收它，不与游戏内其他弹窗抢焦点。
         * v0.3.0.4：只隐藏浮层，服务与手机连接保持不变，手机继续当手柄。
         * v0.3.0.5：手机来源的返回键不归浮层管——它是通用手柄的 BACK，照常打游戏出暂停面板。 */
        if (marketPickerOpen) {
            marketPickerOpen = false;
            hall.setSourceButtonFocused(true);
            invalidate();
            return true;
        }
        if (searchOpen) {
            searchBack();
            return true;
        }
        if (detailOpen) {
            if (migratedDetail()) return detailBack();
            closeDetailPage();
            return true;
        }
        if (phonePadDialog.visible() && !phonePadDispatching) {
            hidePhonePad();
            return true;
        }
        if (musicPanel.visible()) {
            musicPanelFocus.back();
            return true;
        }
        switch (backLayer()) {
            case BackLayerStack.LAYER_CANCEL_DOWNLOADS:
                library.cancelAll();
                invalidate();
                return true;
            case BackLayerStack.LAYER_INTRO:
                intro.close();
                invalidate();
                return true;
            case BackLayerStack.LAYER_CARD_MENU:
                cardMenu.close();
                invalidate();
                return true;
            case BackLayerStack.LAYER_HALL_EXIT:
                hallExit.close();
                invalidate();
                return true;
            case BackLayerStack.LAYER_PAUSE:
                closePause();
                invalidate();
                return true;
            case BackLayerStack.LAYER_HALL:
                /* v2：版本更新详情 / 弹窗先用返回键逐层收起；设置首页 Back 回大厅（焦点落顶部 Tab）。 */
                if (hall.tab() == HallModel.TAB_SETTINGS && !hall.tabFocused()) {
                    if (settingsScreen().handleBack()) return true;
                    hall.setTab(HallModel.TAB_MINE);
                    hall.setTabFocused(true);
                    menuScroll = 0f;
                    invalidate();
                    return true;
                }
                return handleHallBack();
            case BackLayerStack.LAYER_PAUSE_OPEN:
            default:
                openPause();
                return true;
        }
    }

    /** 当前最该被返回键消费的覆盖层：只做只读探测，不改任何状态。 */
    private int backLayer() {
        return BackLayerStack.resolve(inMenu(), library.downloading(),
                intro.visible(), cardMenu.visible(), hallExit.isVisible(), pauseDialog.visible());
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        lastKeyCode=keyCode;
        companionShowFocus=true;musicPanel.showFocus(true);
        helpDevice = isPhonePadEvent(event) ? DeviceProfile.PHONE_PAD : GamepadInput.isControllerKeyEvent(event) ? DeviceProfile.GAMEPAD
                : event.isFromSource(InputDevice.SOURCE_KEYBOARD) ? DeviceProfile.KEYBOARD : DeviceProfile.REMOTE;
        if (reader.visible()) { routeKeyToken(keyCode, event, reader); return true; }
        if (keyCode == confirmKey && event.getDeviceId() == confirmDevice) return true;
        if (homeActive()) {
            String token = semanticTokenForKey(keyCode, event);
            if (InputActions.CONFIRM.equals(token)) {
                if (event.getRepeatCount() != 0 || confirmKey != -1) return true;
                takeHomeFocus();
                confirmKey = keyCode;
                confirmDevice = event.getDeviceId();
                confirmIndex = hallFocus.focus();
                if (cardFocused()) armHomeCard(false);
                invalidate();
                return true;
            }
            if (InputActions.isMove(token) || KeyDiagnostics.isMenuAlias(keyCode)) takeHomeFocus();
        }
        /*
         * v0.3.0.5：手机来源的按键先做直通——等同实体手柄，浮层 / 暂停面板 / 弹窗都不许拦。
         * 遥控器与键盘事件继续往下走原有语义（菜单键别名、卡片长按、浮层吃键等）。
         */
        if(isPhonePadEvent(event))return handlePhonePadKeyDown(keyCode,event);
        /* v0.3.0.1：手机手柄扫码浮层是最高优先级模态层，先于一切浮层吃键。 */
        if(phonePadDialog.visible())return handlePhonePadOverlayKey(keyCode,event);
        if (appDialog.visible()) { routeKeyToken(keyCode, event, appDialog); return true; }
        if (filters.visible() || contentPanel.visible()) {
            cShowFocus=true;routeKeyToken(keyCode,event,filters.visible()?filters:contentPanel);return true;
        }
        if(hallExit.isVisible()){handleHallExitKey(keyCode,event);return true;}
        if(cardMenu.visible()){handleCardMenuKey(keyCode,event);return true;}
        if(discovery.visible())return handleDiscoveryKey(keyCode,event);
        if (musicPanel.visible()) {
            if (InputActions.CANCEL.equals(semanticTokenForKey(keyCode, event))) {
                if (event.getRepeatCount() == 0) musicPanelFocus.back();
            } else routeKeyToken(keyCode, event, musicPanelFocus);
            return true;
        }
        if(marketPickerOpen)return handleMarketPickerKey(keyCode,event);
        if(searchOpen)return handleSearchKeyDown(keyCode,event);
        if(detailOpen)return handleDetailKeyDown(keyCode,event);
        /* v0.2.5.2(1219 定义): 大厅菜单键只弹卡片详情，不再切加速通道；未下载的市场卡不响应。 */
        if(inMenu()&&event.getRepeatCount()==0&&KeyDiagnostics.isMenuAlias(keyCode)){
            openCardMenu();return true;
        }
        /*
         * v0.2.5.4 菜单键根因修复（一）：菜单别名必须排在所有浮层之前直投 nesKeyDown。
         * 0.2.5.3 的顺序是 电视浮层 → NES，而六键浮层会把 DPAD_LEFT/RIGHT/OK 全吃掉改作
         * "挪焦点/按焦点键"，菜单键虽然能穿透浮层，但浮层可见时遥控器在模拟器里的实际
         * 输入早被改写；再加上 Activity 侧先 super 派发，View 一丢焦点就被 DecorView 的
         * options-menu 分支吞掉，于是出现"大厅能按、进模拟器按了没反应"。
         */
        if(NesGameModule.isNes(screen)&&!pauseDialog.visible()&&KeyDiagnostics.isMenuAlias(keyCode)){
            /* v0.2.5.6（1219 反馈 1）：菜单别名键不管短按还是长按，都只等价于一次 START 短按——
             * 按下立即发 START down，{@link #MENU_TAP_MS} 后自动抬手；按住期间不重发，抬手不补发，
             * 也不会被 tickStartHold 抢去弹暂停面板。真手柄的 START 仍按原样走短按/长按两套。 */
            if(keyCode==KeyEvent.KEYCODE_BUTTON_START)return nesKeyDown(keyCode,event);
            return menuTapStart(event);
        }
        /*
         * v0.2.6.4（1220 反馈 6）：电视三键浮层整套删除，遥控器方向键与确认键直接进游戏，
         * 不再有"浮层挪焦点"这一层中转。真手柄事件照旧直通游戏。
         */
        /*
         * v0.2.5.4: 手柄 A 在大厅卡片上支持长短按（长按 500ms 弹详情、短按进游戏）。
         * 只在大厅生效，游戏内 A 依旧按下即响应，遥控器 OK 也不受影响。
         */
        if(inMenu()&&keyCode==KeyEvent.KEYCODE_BUTTON_A&&GamepadInput.isControllerKeyEvent(event)
                &&!intro.visible()&&!hallExit.isVisible()&&!cardMenu.visible()){
            if(event.getRepeatCount()==0)armCardHold(false);
            return true;
        }
        if(NesGameModule.isNes(screen)&&!pauseDialog.visible())return nesKeyDown(keyCode,event);
        return handleControllerKeyDown(keyCode,event);
    }

    /**
     * v0.3.0.5：通用手柄按下链路（实体手柄 / 手机手柄共用一条，不新增旁路）。
     *
     * <p>从 {@link #onKeyDown} 尾部抽出，供手机来源直通复用：写 {@link GamepadInput}
     * 状态、映射动作、按重复规则分派，最后按「动作处理 / 手柄处理 / 系统兜底」返回。
     */
    private final java.util.Map<Integer,Integer> appAxisDirections=new java.util.HashMap<>();
    private boolean appAxis(int deviceId,String source,float x,float y) {
        if(!dexRuntime.isApp(screen)||pauseDialog.visible()||appDialog.visible())return false;
        SourceIndex.Item item=appLibrary.localItem(screen);
        if(item==null||!item.hasCapability("players"))return false;
        syncAppControllers();
        Integer previous=appAxisDirections.get(deviceId);
        int next=axisDirection(x,y),before=previous==null?-1:previous;
        if(next!=before) {
            long now=SystemClock.uptimeMillis();
            if(before!=-1) {
                String token=Keymap.tokenFor(InputSpec.of(screen),before,true);
                if(token!=null)dexRuntime.onInput(screen,token,InputEvent.UP,now,deviceId,source,0);
            }
            if(next!=-1) {
                String token=Keymap.tokenFor(InputSpec.of(screen),next,true);
                if(token!=null)dexRuntime.onInput(screen,token,InputEvent.DOWN,now,deviceId,source,0);
            }
            if(next==-1)appAxisDirections.remove(deviceId);else appAxisDirections.put(deviceId,next);
        }
        return true;
    }

    private void syncAppControllers() {
        dexRuntime.setControllerAvailability(phonePadServer!=null&&phonePadServer.link().connected(),
                !television&&phonePadOn);
    }
    private boolean appKey(String token,int phase,long now,KeyEvent event) {
        syncAppControllers();
        int id=event.getDeviceId();
        String source=isPhonePadEvent(event)?DeviceProfile.PHONE_PAD:
                id==VirtualPadInput.VIRTUAL_DEVICE?DeviceProfile.VIRTUAL_PAD:
                GamepadInput.isControllerKeyEvent(event)?DeviceProfile.GAMEPAD:
                event.getDevice()!=null&&event.getDevice().getKeyboardType()==InputDevice.KEYBOARD_TYPE_ALPHABETIC
                        ?DeviceProfile.KEYBOARD:DeviceProfile.REMOTE;
        return dexRuntime.onInput(screen,token,phase,now,id,source,event.getRepeatCount());
    }

    private boolean handleControllerKeyDown(int keyCode,KeyEvent event){
        if (appDialog.visible()) { routeKeyToken(keyCode, event, appDialog); return true; }
        boolean controller=GamepadInput.isControllerKeyEvent(event);
        boolean controllerHandled=controller && gamepadInput.onKeyDown(event);
        /* C-03 4.1 / 6：menu 与 pause 切割——大厅为卡片详情；游戏内声明 menu 才交应用，
           未声明 / 手柄 X / 暂停面板可见一律无触发（大厅暂停面板统一由返回键呼出）。 */
        String token=Keymap.tokenFor(InputSpec.of(screen),keyCode,controller);
        if(InputActions.MENU.equals(token)){
            int action=MenuKeyPolicy.resolve(InputSpec.of(screen),inMenu(),pauseDialog.visible(),
                    controller&&keyCode==KeyEvent.KEYCODE_BUTTON_X);
            if(action==MenuKeyPolicy.HALL_DETAIL){
                if(event.getRepeatCount()==0)openCardMenu();
                return true;
            }
            if(action==MenuKeyPolicy.TO_APP&&dexRuntime.isApp(screen)){
                if(event.getRepeatCount()>0)return true;
                long menuNow=SystemClock.uptimeMillis();
                appKey(token,InputEvent.DOWN,menuNow,event);
                if(dexRuntime.blocked(screen)){hallWarning=dexRuntime.message(screen);exitToHall();}
            }
            return true;
        }
        if(dexRuntime.isApp(screen)){
            InputSpec appSpec=InputSpec.of(screen);
            long appNow=SystemClock.uptimeMillis();
            /* 暂停面板弹着时，实体键 / 手势返回与旧链路同义：先归面板（方向挪焦点、确认激活、返回继续），
               不再下发给小应用——否则面板看得见、按键却全被游戏吃掉。 */
            if(pauseDialog.visible()&&!phonePadDispatching){
                if(token==null)return controllerHandled||super.onKeyDown(keyCode,event);
                if(event.getRepeatCount()>0)return true;
                return handlePauseAction(Keymap.legacyCode(appSpec,token),appNow);
            }
            /* C-03 4.4：cancel 先交应用（仅清单声明了 cancel 才给），未消费再由宿主 handleBack ——
               游戏内即呼出暂停面板，覆盖层则逐层关闭；否则手势返回会被小应用层吞掉、卡在游戏里。 */
            if(InputActions.CANCEL.equals(token)||InputActions.PAUSE.equals(token)){
                if(event.getRepeatCount()>0)return true;
                if(InputActions.CANCEL.equals(token)&&appSpec.hasAction(token)
                        &&appKey(token,InputEvent.DOWN,appNow,event)){
                    if(dexRuntime.blocked(screen)){hallWarning=dexRuntime.message(screen);exitToHall();}
                    return true;
                }
                /* cancel 未声明/未消费、pause（恒由框架消费，C-03）一律走返回栈：游戏内=呼出暂停面板。 */
                handleBack();
                invalidate();
                return true;
            }
            /* C-02：其余语义 token 直接吃（含 secondary），不再经旧键码兼容层。 */
            if(token==null)return controllerHandled || super.onKeyDown(keyCode,event);
            if(event.getRepeatCount()>0){
                if(!appSpec.repeats(token))return true;
                if(!token.equals(repeatToken)||appNow-repeatAt>=140){
                    repeatAt=appNow;repeatToken=token;
                    appKey(token,InputEvent.DOWN,appNow,event);
                    if(dexRuntime.blocked(screen)){hallWarning=dexRuntime.message(screen);exitToHall();}
                }
                return true;
            }
            boolean handledApp=appKey(token,InputEvent.DOWN,appNow,event);
            if(dexRuntime.blocked(screen)){hallWarning=dexRuntime.message(screen);exitToHall();}
            return handledApp || true;
        }
        int action=ArcadeInput.map(screen,keyCode,controller);
        if(action==ArcadeInput.NONE)return controllerHandled || super.onKeyDown(keyCode,event);
        long now=SystemClock.uptimeMillis();
        if(event.getRepeatCount()>0){
            if(!input.isHeld(action) || !ArcadeInput.repeats(screen,action))return true;
            if(action!=repeatAction || now-repeatAt>=140){repeatAt=now;repeatAction=action;dispatchAction(action,now);}
            return true;
        }
        input.press(event.getDeviceId(),keyCode,action);
        repeatAt=now;repeatAction=action;
        // ⑤: 大厅的返回键不再直接交给系统退出，统一由 handleBack() 先弹确认框。
        boolean wasPaused=paused;
        boolean handled=dispatchAction(action,now);
        if(wasPaused || paused)resetController();
        return handled || controllerHandled || super.onKeyDown(keyCode,event);
    }

    /**
     * A4: NES keys bypass {@link ArcadeInput} so B/A/START keep their console meaning.
     * v0.2.5.6（1219 反馈 1）：遥控器菜单别名键不再走这里，改由 {@link #menuTapStart} 发一次短按。
     */
    private void refreshPlayerDevices() {
        if(playerDevices==null)return;
        tv.wanban.core.input.PlayerDeviceAssignments a=playerDevices.assignments;
        java.util.List<tv.wanban.core.input.PlayerDeviceAssignments.Device> before=a.devices();
        java.util.HashMap<Integer,Integer> old=new java.util.HashMap<>();
        for(tv.wanban.core.input.PlayerDeviceAssignments.Device d:before)old.put(d.id,a.playerFor(d.id));
        PhonePadLink link=phonePadServer==null?null:phonePadServer.link();
        playerDevices.refresh(!explicitPhoneDisconnect&&link!=null&&link.connected(),link==null?"":link.deviceName(),!television&&phonePadOn);
        for(tv.wanban.core.input.PlayerDeviceAssignments.Device d:before) {
            tv.wanban.core.input.PlayerDeviceAssignments.Device next=a.device(d.id);
            if(next==null||!next.key.equals(d.key)||old.get(d.id)!=a.playerFor(d.id)) {
                nes.releaseDevice(d.id);nesDeviceAxes.remove(d.id);
                for(int i=0;i<2;i++){if(playerStartDevice[i]==d.id)playerStartAt[i]=0;if(playerMenuDevice[i]==d.id)playerMenuAt[i]=0;}
            }
        }
        refreshNesHoldClock();
        if(phonePadServer!=null)phonePadServer.setPlayerSlot(a.playerFor(PHONE_PAD_DEVICE_ID));
    }
    private void ensureNesAssignments() {
        if(nesAssignmentsActive||playerDevices==null)return;
        refreshPlayerDevices();playerDevices.assignments.beginGame();nesAssignmentsActive=true;
        if(phonePadServer!=null)phonePadServer.setPlayerSlot(playerDevices.assignments.playerFor(PHONE_PAD_DEVICE_ID));
    }
    private int nesPlayer(int device) {
        ensureNesAssignments();
        return playerDevices==null?1:playerDevices.assignments.playerFor(device);
    }
    public tv.wanban.core.input.PlayerDeviceAssignments settingsPlayers(){return playerDevices.assignments;}
    public void settingsRefreshPlayers(){refreshPlayerDevices();}
    public void settingsResetPhonePairing(){if(phonePadServer!=null)phonePadServer.resetPairing();}
    public void settingsPlayersChanged(){resetController();playerDevices.save();refreshPlayerDevices();invalidate();}
    public void settingsDisconnectPhone(){
        explicitPhoneDisconnect=true;
        playerDevices.assignments.disconnect(PHONE_PAD_DEVICE_ID);
        nes.releaseDevice(PHONE_PAD_DEVICE_ID);setPhonePadService(false);settingsPlayersChanged();
    }
    private void refreshNesHoldClock(){
        startDownAt=0;menuTapAt=0;startPauseFired=false;
        for(int i=0;i<2;i++){
            if(playerStartAt[i]!=0&&(startDownAt==0||playerStartAt[i]<startDownAt))startDownAt=playerStartAt[i];
            if(playerMenuAt[i]!=0&&(menuTapAt==0||playerMenuAt[i]<menuTapAt))menuTapAt=playerMenuAt[i];
        }
    }
    private boolean nesKeyDown(int keyCode,KeyEvent event){
        long now=SystemClock.uptimeMillis();
        int bit=NesGameModule.bit(keyCode,GamepadInput.isControllerKeyEvent(event));
        if(bit==NesGameModule.KEY_NONE)return super.onKeyDown(keyCode,event);
        if(bit==NesGameModule.KEY_CANCEL){handleBack();return true;}
        if(event.getRepeatCount()>0)return true;
        int player=nesPlayer(event.getDeviceId());if(player<1||player>2)return true;
        if(bit==NesGameModule.BIT_START){
            /* v0.2.5.6（1219 反馈 1）：走到这里的 START 只来自真手柄，按住时长仍按原规则计；
               遥控器菜单别名键已经改由 menuTapStart 发一次短按，不再经过本方法。 */
            playerStartAt[player-1]=now;playerStartDevice[player-1]=event.getDeviceId();refreshNesHoldClock();
        }
        nes.onPlayerKeyDown(player,event.getDeviceId(),bit,now);
        return true;
    }

    private boolean nesKeyUp(int keyCode,KeyEvent event){
        long now=SystemClock.uptimeMillis();
        int bit=NesGameModule.bit(keyCode,GamepadInput.isControllerKeyEvent(event));
        if(bit==NesGameModule.KEY_NONE)return super.onKeyUp(keyCode,event);
        if(bit==NesGameModule.KEY_CANCEL)return true;
        int player=nesPlayer(event.getDeviceId());if(player<1||player>2)return true;
        if(bit==NesGameModule.BIT_START&&playerStartDevice[player-1]==event.getDeviceId()){playerStartAt[player-1]=0;refreshNesHoldClock();}
        nes.onPlayerKeyUp(player,event.getDeviceId(),bit,now);
        return true;
    }

    /** v0.2.5.6（1219 反馈 1）：菜单别名键 = 一次 START 短按，按住期间不重发。 */
    private boolean menuTapStart(KeyEvent event){
        int player=nesPlayer(event.getDeviceId());if(player<1||player>2)return true;
        int i=player-1;if(playerMenuAt[i]!=0||event.getRepeatCount()>0)return true;
        long now=SystemClock.uptimeMillis();
        playerMenuAt[i]=now;playerMenuDevice[i]=event.getDeviceId();
        nes.onPlayerKeyDown(player,event.getDeviceId(),NesGameModule.BIT_START,now);
        refreshNesHoldClock();
        invalidate();
        return true;
    }

    /** v0.2.5.6（1219 反馈 1）：到点自动抬手 —— 菜单键按多久都只有这一次短按。 */
    private void tickMenuTap(long now){
        for(int i=0;i<2;i++)if(playerMenuAt[i]!=0&&now>=playerMenuAt[i]+MENU_TAP_MS){
            nes.onPlayerKeyUp(i+1,playerMenuDevice[i],NesGameModule.BIT_START,playerMenuAt[i]+MENU_TAP_MS);playerMenuAt[i]=0;
        }
        refreshNesHoldClock();
    }

    /** A4: START held past 500 ms opens the shared panel, shorter presses stay in-game. */
    private void tickStartHold(long now){
        for(int i=0;i<2;i++)if(playerStartAt[i]!=0&&now-playerStartAt[i]>=500){
            playerStartAt[i]=0;
            nes.onPlayerKeyUp(i+1,playerStartDevice[i],NesGameModule.BIT_START,now);
            refreshNesHoldClock();if(!pauseDialog.visible())openPause();break;
        }
    }

    private int directionBit(int action){
        if(action==KeyEvent.KEYCODE_DPAD_UP)return NesGameModule.BIT_UP;
        if(action==KeyEvent.KEYCODE_DPAD_DOWN)return NesGameModule.BIT_DOWN;
        if(action==KeyEvent.KEYCODE_DPAD_LEFT)return NesGameModule.BIT_LEFT;
        if(action==KeyEvent.KEYCODE_DPAD_RIGHT)return NesGameModule.BIT_RIGHT;
        return 0;
    }

    private boolean dispatchAction(int action,long now) {
        if(!appDialog.visible()&&(filters.visible()||contentPanel.visible())){
            cShowFocus=true;String token=Keymap.legacyToken(action);
            if(token!=null)inputRouter.route(InputEvent.key(token,InputEvent.DOWN,DeviceProfile.REMOTE,now),filters.visible()?filters:contentPanel);return true;
        }
        if (reader.visible()) {
            String token = Keymap.legacyToken(action);
            if (token != null) inputRouter.route(InputEvent.key(token, InputEvent.DOWN, DeviceProfile.REMOTE, now), reader);
            return true;
        }
        if (appDialog.visible()) {
            String token = Keymap.legacyToken(action);
            if (token != null) inputRouter.route(InputEvent.key(token, InputEvent.DOWN, DeviceProfile.REMOTE, now), appDialog);
            return true;
        }
        if (inMenu() && searchOpen) return handleSearchKeyDown(action, null);
        if (inMenu() && detailOpen) return handleDetailKeyDown(action, null);
        /* v0.3.0.5：手机来源直通——暂停面板不许把手机按键吞成面板操作。 */
        if(pauseDialog.visible()&&!phonePadDispatching)return handlePauseAction(action,now);
        if(action==KeyEvent.KEYCODE_BACK)return handleBack();
        /* v0.2.5.1: 游戏内菜单键不再直接开面板 —— 短按透传 START，长按 500ms 才呼出（tickStartHold）。 */
        if(inMenu()){
            FocusModel model=activeFocusModel();
            String token=Keymap.legacyToken(action);
            if(model==null||token==null)return false;
            if (homeActive() && InputActions.isMove(token)) {
                if (confirmKey != -1) return true;
                takeHomeFocus();
            }
            boolean wasTabFocused=hall.tabFocused();
            boolean handled=inputRouter.route(InputEvent.key(token,InputEvent.DOWN,
                    DeviceProfile.REMOTE,now),model);
            if(handled){
                selected=hall.cardIndex();
                if(wasTabFocused&&!hall.tabFocused()&&hall.tab()==HallModel.TAB_SETTINGS)settingsScreen().enterHome();
                if (model == hallFocus && inMenu() && !detailOpen && !searchOpen) scrollToSelected();
                invalidate();
            }
            return handled;
        }
        if(NesGameModule.isNes(screen)){
            /* v0.2.5.7（修法B）：方向只走标准键事件与摇杆电平采样，这里不再代发方向。 */
            return true;
        }
        if(dexRuntime.isApp(screen)){
            String token=Keymap.legacyToken(action);
            boolean handled=token!=null&&dexRuntime.onKeyDown(screen,token,now);
            if(dexRuntime.blocked(screen)){hallWarning=dexRuntime.message(screen);exitToHall();}
            return handled;
        }
        return false;
    }

    /* ---------------- 交互协议步骤 2/3：FocusModel 路由与指针辅助 ---------------- */

    /** 当前最上层可交互模型：扫码浮层 → 退出/卡片/介绍卡 → 暂停面板 → 大厅/设置。 */
    private FocusModel activeFocusModel() {
        if (phonePadDialog.visible()) return phonePadFocus;
        if (reader.visible()) return reader;
        if (appDialog.visible()) return appDialog;
        if (filters.visible()) return filters;
        if (contentPanel.visible()) return contentPanel;
        if (discovery.visible()) return discovery;
        if (hallExit.isVisible()) return hallExitFocus;
        if (cardMenu.visible()) return cardMenuFocus;
        if (pauseDialog.visible()) return pauseFocus;
        if (musicPanel.visible()) return musicPanelFocus;
        if (inMenu()) {
            if (migratedDetail()) return detailFocusModel;
            if (searchOpen || detailOpen) return null;
            if (intro.visible()) return introFocus;
            if (hall.tab() == HallModel.TAB_SETTINGS && !hall.tabFocused()) return settingsFocus();
            return hallFocus;
        }
        return null;
    }

    private SettingsFocusModel settingsFocus() {
        if (settingsFocusModel == null) settingsFocusModel = new SettingsFocusModel(settingsScreen());
        return settingsFocusModel;
    }

    /**
     * 菜单屏的指针目标层：设置页里顶部 Tab 仍归大厅模型，其余区域归设置页模型。
     * 键盘/滚轮仍走 {@link #activeFocusModel()}，不改变现有设置页方向键语义。
     */
    private FocusModel menuPointerModel(float x, float y) {
        FocusModel model = activeFocusModel();
        if (tv.wanban.arcade.BuildConfig.LEGACY_HALL && model == settingsFocusModel && hallTabAt(x, y) >= 0) return hallFocus;
        return model;
    }

    /** 按键 → 大厅语义 token（菜单/浮层层统一用 hall 声明，查不到返回 null）。 */
    private String semanticTokenForKey(int keyCode, KeyEvent event) {
        boolean controller = event != null && GamepadInput.isControllerKeyEvent(event);
        return Keymap.tokenFor(InputSpec.of(InputSpec.HALL), keyCode, controller);
    }

    private String sourceForKey(KeyEvent event) {
        return event != null && GamepadInput.isControllerKeyEvent(event)
                ? DeviceProfile.GAMEPAD : DeviceProfile.KEYBOARD;
    }

    private boolean routeKeyToken(int keyCode, KeyEvent event, FocusModel model) {
        if (model == null) return false;
        String token = semanticTokenForKey(keyCode, event);
        if (token == null) return false;
        /* 4.2/6.3：只有显式声明可连发的 move.* 吃系统重复；confirm / cancel 等重复帧直接丢弃。 */
        if (event != null && event.getRepeatCount() > 0 && !InputActions.isMove(token)) return false;
        long now = event != null && event.getEventTime() > 0 ? event.getEventTime() : SystemClock.uptimeMillis();
        return inputRouter.route(InputEvent.key(token, InputEvent.DOWN, sourceForKey(event), now), model);
    }

    /** 指针（鼠标 / 触屏）按下与抬起：交给 InputRouter 的 POINTER 动词。 */
    private boolean routePointer(MotionEvent event, FocusModel model, float x, float y) {
        if (model == null || event == null) return false;
        boolean mouse = event.isFromSource(InputDevice.SOURCE_MOUSE);
        String source = mouse ? DeviceProfile.MOUSE : DeviceProfile.TOUCH;
        long now = SystemClock.uptimeMillis();
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            int hit = model.hit(x, y);
            boolean handled = inputRouter.route(
                    InputEvent.pointer(InputActions.POINTER_DOWN, InputEvent.DOWN, source, x, y, now), model);
            if (mouse) updatePointerIcon(hit >= 0);
            return handled;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            int hit = model.hit(x, y);
            boolean handled = inputRouter.route(
                    InputEvent.pointer(InputActions.POINTER_MOVE, InputEvent.AXIS, source, x, y, now), model);
            if (mouse) updatePointerIcon(hit >= 0);
            return handled;
        }
        if (action == MotionEvent.ACTION_UP) {
            int hit = model.hit(x, y);
            boolean handled = inputRouter.route(
                    InputEvent.pointer(InputActions.POINTER_UP, InputEvent.UP, source, x, y, now), model);
            if (handled) performClick();
            if (mouse) updatePointerIcon(hit >= 0);
            return handled;
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            inputRouter.reset();
            if (mouse) updatePointerIcon(false);
        }
        return false;
    }

    /** 大厅卡片激活：把焦点落到该卡并走既有 startSelected（含市场未下载 → 介绍卡）。 */
    private void activateHallCard(int card) {
        hall.setTabFocused(false);
        hall.setSourceButtonFocused(false);
        hall.setSourceTabFocused(false);
        hall.setCardIndex(card);
        selected = card;
        startSelected();
    }

    /** 鼠标悬停目标切换手型 / 默认箭头（只在大厅及大厅浮层使用；右键不映射）。 */
    private void updatePointerIcon(boolean hand) {
        if (handPointer == hand) return;
        handPointer = hand;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
        try {
            setPointerIcon(hand
                    ? PointerIcon.getSystemIcon(getContext(), PointerIcon.TYPE_HAND)
                    : PointerIcon.getSystemIcon(getContext(), PointerIcon.TYPE_DEFAULT));
        } catch (Throwable ignored) {
            // 个别 ROM 的 PointerIcon 实现异常时退回默认光标，不影响点击
        }
    }

    /* ---------- v0.2.5.1 大厅：三 Tab（我的游戏 / 市场 / 设置）+ 下载介绍卡 ---------- */

    private GameMetadata metaOf(String gameId) {
        GameMetadata live=GameCatalog.meta(gameId);if(live!=null)return live;
        PersonalLibrary.Snapshot saved=personal==null?null:personal.snapshot(gameId);
        if(saved==null)return null;
        return new GameMetadata(saved.id,saved.kind,saved.name,saved.icon,
                GameMetadata.DEV_REMOTE|GameMetadata.DEV_KEYBOARD|GameMetadata.DEV_GAMEPAD|GameMetadata.DEV_MOUSE,
                GameMetadata.LAYOUT_IMMERSIVE,GameMetadata.NEED_CONFIRM,null,GameMetadata.pad(GameMetadata.PAD_CONFIRM,"确认"));
    }
    private boolean isWebEntry(String id){GameMetadata meta=metaOf(id);return meta!=null&&GameMetadata.KIND_WEB.equals(meta.kind);}
    private boolean sourceAvailable(String id){
        if(isWebEntry(id))return webAppLibrary.sourceEnabled()&&WebGameModule.isWeb(id);
        if(appLibrary.item(id)!=null)return true;
        return RomLibrary.isFc(id)&&!library.isLocalOnly(id);
    }
    private String entryStatus(String id){
        if(!isInstalledEntry(id)&&!sourceAvailable(id))return "来源不可用";
        if(isWebEntry(id))return personal.added(id)?"已添加 · 需要联网":"未添加 · 需要联网";
        int state=cardState(id);
        if(state==HallCardText.DOWNLOADING)return "下载中 "+cardPercent(id)+"%";
        if(state==HallCardText.UPDATABLE)return "可更新";
        if(state==HallCardText.FAILED)return "下载失败 · 可重试";
        return isInstalledEntry(id)?"":"未下载";
    }
    private void savePersonal(){
        prefs.edit().putString("web_added_ids_v1",personal.addedIds()).putString("favorite_snapshots_v1",personal.encode()).apply();
    }
    private void syncPersonal(){
        if(migrateExistingWeb&&webAppLibrary.hasCatalog()){
            for(String id:WebGameModule.ids())personal.addWeb(id);
            migrateExistingWeb=false;prefs.edit().putBoolean("web_migrate_pending",false).apply();savePersonal();
        }
        String before=personal.encode();
        for(String id:hall.favorites())personal.remember(GameCatalog.meta(id),detailContent(id));
        for(String id:WebGameModule.ids())if(personal.added(id))personal.remember(GameCatalog.meta(id),detailContent(id));
        personal.retain(hall.favorites());
        if(!before.equals(personal.encode()))savePersonal();
    }

    /** 「我的游戏」：收藏优先，其后是其余可玩的游戏；FC ROM 与小应用只有就绪才出现。 */
    private String[] hallMineIds() {
        java.util.List<String> ids=new ArrayList<>();
        for(int slot=0;slot<GameCatalog.slots();slot++)ids.add(GameCatalog.gameOfSlot(slot));
        return personal.mineIds(ids,hall.favorites(),this::isInstalledEntry,this::isWebEntry);
    }

    /** 「市场」：按当前市场源由 {@link MarketLayout} 分节（§14.1 / §14.10），返回展平后的全部 id。 */
    private String[] hallMarketIds() {
        return applyMarketPlan();
    }

    /** 当前市场源显示名；「全部」= 全部。 */
    private String marketSourceName() {
        if (marketSourceId == null || MarketLayout.ALL.equals(marketSourceId)) return MarketLayout.TAB_ALL;
        MarketSources.Source s = marketSources == null ? null : marketSources.byId(marketSourceId);
        return s == null ? MarketLayout.TAB_ALL : s.name;
    }

    private String fcSourceId() {
        MarketSources.Source s = marketSources == null ? null : marketSources.fcSource();
        return s == null ? "" : s.id;
    }

    private String appSourceId() {
        MarketSources.Source s = marketSources == null ? null : marketSources.appSource();
        return s == null ? "" : s.id;
    }

    /** 市场条目：小应用源在前、FC 源在后（同节内按源优先级，§14.1）；FC 条目带多源成员集合（v0.5.4.2）。 */
    private java.util.List<MarketLayout.Entry> marketEntries() {
        java.util.List<MarketLayout.Entry> out = new java.util.ArrayList<MarketLayout.Entry>();
        for (String id : appLibrary.entryIds()) {
            SourceIndex.Item it = appLibrary.item(id);
            String type = it == null || it.type == null ? "game" : it.type;
            out.add(new MarketLayout.Entry(id, it==null?appSourceId():it.sourceId, it == null ? "" : it.content.category, "app".equals(type),appLibrary.sourcesOf(id)));
        }
        for (String id : library.ids()) {
            RomEntry re = RomLibrary.entry(id);
            String[] members = re == null || re.sourceIds.isEmpty() ? null
                    : re.sourceIds.toArray(new String[0]);
            String primary = re == null || re.sourceId.isEmpty() ? fcSourceId() : re.sourceId;
            out.add(new MarketLayout.Entry(id, primary, re == null ? "" : re.content.category, false, members));
        }
        if(webAppLibrary.sourceEnabled())for(String id:WebGameModule.ids()){
            tv.wanban.service.web.WebGameModule.Site site=WebGameModule.site(id);
            if(site!=null)out.add(new MarketLayout.Entry(id,PersonalLibrary.WEB_SOURCE,"", "app".equals(site.type)));
        }
        return out;
    }

    /**
     * v0.5.4.2：设置页源启停后 MarketSources.invalidate() 会换缓存实例；大厅持有引用时按引用对比同步，
     * 选中的源被关闭时回落到「全部」。
     */
    private void ensureSourcesFresh() {
        MarketSources cur = MarketSources.load(getContext());
        if (cur == marketSources) return;
        marketSources = cur;
        if (marketSourceId != null && !MarketLayout.ALL.equals(marketSourceId)) {
            boolean stillThere = false;
            for (MarketSources.Source s : cur.all()) {
                if (s.enabled && !s.devOnly && s.id.equals(marketSourceId)) { stillThere = true; break; }
            }
            if (!stillThere) marketSourceId = MarketLayout.ALL;
        }
        hallDirty = true;
    }

    /** 把当前源的布局写进 HallModel，并同步「可玩清单」（§14.1 / §14.10 / §14.12）。 */
    private String[] applyMarketPlan() {
        java.util.List<MarketLayout.Entry> all = new java.util.ArrayList<>();
        int available = currentDeviceBits(); boolean phone = currentPhonePad();
        for (MarketLayout.Entry entry : marketEntries()) {
            if (discoveryMatches(entry.id, true, available, phone)
                    &&(marketQuick!=1||tv.wanban.service.market.MarketRefresh.shared.ledger.recent(entry.id))
                    &&(marketQuick!=2||isUpdatableEntry(entry.id))) all.add(entry);
        }
        if(contentFilter.sort==1)java.util.Collections.sort(all,(a,b)->Boolean.compare(
                tv.wanban.service.market.MarketRefresh.shared.ledger.recent(b.id),tv.wanban.service.market.MarketRefresh.shared.ledger.recent(a.id)));
        MarketLayout.Plan plan;
        MarketLayout.Tab[] tabs = currentSourceTabs();
        if (marketSourceId == null || MarketLayout.ALL.equals(marketSourceId)) {
            if(tv.wanban.arcade.BuildConfig.LEGACY_HALL)hall.setMarketTabs(null, 0);
            appliedSourceTab = 0;
            plan = MarketLayout.buildAll(all);
        } else {
            java.util.List<MarketLayout.Entry> sub = new java.util.ArrayList<MarketLayout.Entry>();
            for (MarketLayout.Entry e : all) if (e.inSource(marketSourceId)) sub.add(e);
            if (tabs != null) {
                String[] labels = new String[tabs.length];
                for (int i = 0; i < tabs.length; i++) labels[i] = tabs[i].label;
                if(tv.wanban.arcade.BuildConfig.LEGACY_HALL)hall.setMarketTabs(labels, hall.sourceTab());
            } else {
                if(tv.wanban.arcade.BuildConfig.LEGACY_HALL)hall.setMarketTabs(null, 0);
            }
            appliedSourceTab = hall.sourceTab();
            plan = MarketLayout.buildSingle(sub, marketSourceName(), tabs, tv.wanban.arcade.BuildConfig.LEGACY_HALL?hall.sourceTab():sourceCategoryTab);
        }
        if(!tv.wanban.arcade.BuildConfig.LEGACY_HALL)hall.setMarketTabs(hall.newsVisible?new String[]{"下载与更新","更多","小应用动态"}:new String[]{"下载与更新","更多"},0);
        hall.setMarketSections(plan.ids, plan.titles, plan.counts, tabs != null && tabs.length > 0);
        hall.setReadyIds(plan.ids);
        return plan.ids;
    }

    private volatile boolean hallDirty = true;
    private int lastLibSig = -1;
    private long lastHallRefreshAt;

    private int librarySignature() {
        return (library == null ? 0 : library.dataVersion()) * 31
                + (appLibrary == null ? 0 : appLibrary.dataVersion()) * 17
                + (webAppLibrary == null ? 0 : webAppLibrary.dataVersion());
    }

    /**
     * 0.5.2.8：替代原先 drawMenu 每 32ms 一次的无条件 hallRefresh()。
     * 只在数据确实变化（清单后台解析完成、下载/安装回调 bump dataVersion、主动置脏）
     * 或下载进行中（约 4fps 刷进度条）时重建大厅布局；平时一帧都不重建。
     */
    private void ensureHallFresh() {
        long now = android.os.SystemClock.uptimeMillis();
        int sig = librarySignature();
        boolean downloading = (library != null && library.downloading())
                || (appLibrary != null && appLibrary.downloading());
        if (hallDirty || sig != lastLibSig
                || (downloading && now - lastHallRefreshAt >= 250L)) {
            hallRefresh();
        }
    }

    private void hallRefresh() {
        if(hall==null)return;
        ensureSourcesFresh();
        syncPersonal();
        /* v0.5.5.3：顶栏音乐条槽位随播放队列有无同步（无队列时焦点跳过该槽位）。 */
        hall.setMusicSlot(true);
        HallModel.Position before = hall.position(discoveryFilter, menuScroll);
        String[] installed = hallMineIds();
        java.util.List<String> visible = new java.util.ArrayList<>();
        int available = currentDeviceBits(); boolean phone = currentPhonePad();
        for (String id : installed) {
            if (updatesOnly && managingApps && !isUpdatableEntry(id)) continue;
            if (discoveryMatches(id, false, available, phone)) visible.add(id);
        }
        if (managingApps) java.util.Collections.sort(visible, (a, b) -> Boolean.compare(isUpdatableEntry(b), isUpdatableEntry(a)));
        hall.setManaging(managingApps);
        hall.setRecentIds(recentPlays.visible(visible, hall.recentLimit()));
        hall.setMineIds(visible.toArray(new String[0]));
        applyMarketPlan();
        hall.restore(before);
        if (homeActive() && showHomeFocus && !pointerDown && !menuDragging) scrollToSelected();
        int count=hall.cardCount();
        if(count==0)hall.setCardIndex(0);
        else if(hall.cardIndex()>=count)hall.setCardIndex(count-1);
        selected=hall.cardIndex();
        hallDirty = false;
        lastLibSig = librarySignature();
        lastHallRefreshAt = android.os.SystemClock.uptimeMillis();
        if(searchOpen&&searchModel!=null)searchRefreshMatches();
    }

    private void hallToggleFavorite(String id) {
        boolean favorite=hall.toggleFavorite(id);
        if(favorite){personal.remember(metaOf(id),detailContent(id));if(isWebEntry(id))personal.addWeb(id);}
        personal.retain(hall.favorites());savePersonal();
        prefs.edit().putString("fav_ids",hall.persist()).apply();
        hallRefresh();
    }

    private int currentSoundCategory() { return dexRuntime.isApp(screen) ? 1 : 0; }
    private boolean currentSoundOn() { return settingsSoundCategoryOn(currentSoundCategory()); }
    private void setGameSound(boolean on) { settingsSetSoundCategory(currentSoundCategory(),on); }
    public boolean settingsSoundCategoryOn(int category) { return tv.wanban.core.settings.AppSounds.enabled(prefs,category); }
    public void settingsSetSoundCategory(int category,boolean on) {
        tv.wanban.core.settings.AppSounds.set(prefs,category,on);
        soundOn=settingsSoundCategoryOn(0);nes.setSound(soundOn);
        dexRuntime.setSoundEnabled(settingsSoundCategoryOn(1));
        pauseDialog.setSound(currentSoundOn());
        invalidate();
    }
    public void trimAudioMemory() { dexRuntime.trimAudioMemory(); }

    private void startSelected() {
        if (discovery.visible()) { discovery.activate(discovery.focus()); return; }
        if (hallFocus.discoveryFocused()) { openDiscovery(); return; }
        if(searchOpen || detailOpen)return;
        if(marketPickerOpen){applyMarketSource(marketSourceIds().get(marketPickerIndex));return;}
        if(intro.visible()){handleIntroAction();return;}
        if(hall.tabFocused()){
            if(hall.musicFocused()){openMusicPanel();return;}
            if(hall.searchFocused()){hall.setTabFocused(false);openSearchPage();return;}
            selectHallTab(hall.focusedTab());
            return;
        }
        if(hall.sourceButtonFocused()){openMarketPicker();return;}
        if(hall.liveButtonFocused()){openLive();return;}
        if(hall.sourceTabFocused()){
            if(!tv.wanban.arcade.BuildConfig.LEGACY_HALL){activateMarketTool(hall.focusedSourceTab());return;}
            hall.selectSourceTab(hall.focusedSourceTab());
            hall.setSourceTabFocused(false);
            applyMarketPlan();
            menuScroll=0f;
            invalidate();
            return;
        }
        if(hall.tab()==HallModel.TAB_SETTINGS){
            settingsScreen().dispatchKey(KeyEvent.KEYCODE_DPAD_CENTER);
            scrollToSelected();
            invalidate();
            return;
        }
        String id=hall.selectedId();
        if(id==null||id.isEmpty())return;
        /* FR-62 应用详情入口：只作用于已下载应用；未安装统一走小应用详情卡（反馈 4）。 */
        if(isInstalledEntry(id)){
            if((nes.hasSavedSession(id) && detailAppEntryMode() != DetailPage.ENTRY_DIRECT)
                    || (managingApps && hall.tab() == HallModel.TAB_MINE)
                    || DetailPage.opensDetailForInstalled(detailAppEntryMode(), isUpdatableEntry(id))){
                openDetailPage(id);
            }else{
                startGame(id);
            }
            return;
        }
        openDetailPage(id);
    }

    private void startGame(String id) {
        if(settingsScreen!=null&&settingsScreen.backupBusy()){showToast("正在处理存档，请稍候");return;}
        if(!isInstalledEntry(id)){openDetailPage(id);return;}
        searchOpen = false; detailFromSearch = false;
        contentPanel.close();filters.close();detailFromTasks=false;detailFromNews=false;
        if(playerDevices!=null)playerDevices.assignments.endGame();nesAssignmentsActive=false;
        resetController();screen=id;
        if(!WebGameModule.isWeb(screen)&&NesGameModule.isNes(screen)){
            /* A5.2: 只有文件落盘且体积与索引一致才启动；否则先下载，卡片自己显示进度。 */
            if(RomLibrary.isFc(screen)&&!library.prepare(screen)){invalidate();return;}
            ensureNesAssignments();nes.setRom(screen);nes.start(SystemClock.uptimeMillis());
            /* v0.2.5.1: 启动失败（核心缺失/ROM 损坏/原生库异常）就直接回大厅，不再让玩家看到黑屏。 */
            if(nes.blocked()){
                hallWarning=nes.message();
                screen=MENU;menuScroll=0f;
                invalidate();
            } else recordSuccessfulLaunch(id);
        }
        else if(WebGameModule.isWeb(screen)){
            /* v0.4.0.3: 4 款网页应用 —— 小恐龙 / GamesOnTV / Surf / 节奏接物·TV（内置离线 H5，页面在 assets 内）。
               主路径内嵌 WebView；在线站点失败才退到系统浏览器，离线游戏没有可外链的地址（openExternal 返回 false），
               所以把失败落到大厅提示上，别让玩家点了卡片像没反应一样。 */
            if(!WebGameModule.openEmbedded(getContext(),screen)
                    &&!WebGameModule.openExternal(getContext(),screen)){
                hallWarning=WebGameModule.title(screen)+"启动失败，请重试";
            } else recordSuccessfulLaunch(id);
            screen=MENU;
        }
        else if(dexRuntime.isApp(screen)){
            /* 小应用就绪才允许启动；DexRuntime 内部加载失败会贴 hallWarning 并回大厅。 */
            if(!appLibrary.prepare(screen)){invalidate();return;}
            dexRuntime.start(screen,SystemClock.uptimeMillis());
            if(dexRuntime.blocked(screen)){
                hallWarning=dexRuntime.message(screen);
                screen=MENU;menuScroll=0f;hall.setTabFocused(false);
            }else{
                /* 新版首次加载失败会自动回滚到上一版并继续启动，这里把回滚结果提示出来。 */
                recordSuccessfulLaunch(id);
                String notice=dexRuntime.takeNotice(screen);
                if(!notice.isEmpty())hallWarning=notice;
            }
        }
        invalidate();
    }

    private void handleIntroAction() { applyIntroAction(intro.activate()); }

    private void applyIntroAction(int action) {
        String id=intro.gameId();
        switch(action){
            case DownloadIntroCard.ACT_UPDATE:
                if(dexRuntime.isApp(id)){
                    appLibrary.update(id);
                    intro.sync(appLibrary.state(id),appLibrary.percent(id),appLibrary.error(id));
                }
                break;
            case DownloadIntroCard.ACT_DOWNLOAD:
            case DownloadIntroCard.ACT_RETRY:
                if(dexRuntime.isApp(id)){
                    appLibrary.prepare(id);
                    intro.sync(appLibrary.state(id),appLibrary.percent(id),appLibrary.error(id));
                }else{
                    library.prepare(id);
                    intro.sync(library.state(id),library.percent(id),library.error(id));
                }
                break;
            case DownloadIntroCard.ACT_CANCEL:
                if(dexRuntime.isApp(id))appLibrary.cancel(id);else library.cancel(id);
                intro.close();
                break;
            case DownloadIntroCard.ACT_BACKGROUND:
            case DownloadIntroCard.ACT_CLOSE:
                intro.close();
                break;
            case DownloadIntroCard.ACT_ENTER:
                intro.close();
                startGame(id);
                break;
            case DownloadIntroCard.ACT_FAVORITE:
                hallToggleFavorite(id);
                syncIntroCard();
                break;
            default:break;
        }
        hallRefresh();
        invalidate();
    }


    private void moveMenuSelection(int key) {
        if(marketPickerOpen){
            int n=marketSourceIds().size();
            if(n>0&&key==KeyEvent.KEYCODE_DPAD_UP)marketPickerIndex=(marketPickerIndex+n-1)%n;
            else if(n>0&&key==KeyEvent.KEYCODE_DPAD_DOWN)marketPickerIndex=(marketPickerIndex+1)%n;
            invalidate();
            return;
        }
        if(intro.visible()){
            if(key==KeyEvent.KEYCODE_DPAD_LEFT)intro.moveLeft();
            else if(key==KeyEvent.KEYCODE_DPAD_RIGHT)intro.moveRight();
            invalidate();
            return;
        }
        /* v0.4.2：设置页有自己的左导航与行列表，焦点落下后方向键直接交给设置模块。 */
        if(hall.tab()==HallModel.TAB_SETTINGS && !hall.tabFocused()){
            settingsScreen().dispatchKey(key);
            return;
        }
        if(key==KeyEvent.KEYCODE_DPAD_LEFT)hall.moveLeft();
        else if(key==KeyEvent.KEYCODE_DPAD_RIGHT)hall.moveRight();
        else if(key==KeyEvent.KEYCODE_DPAD_UP)hall.moveUp();
        else if(key==KeyEvent.KEYCODE_DPAD_DOWN)hall.moveDown();
        selected=hall.cardIndex();
        /* 每次从顶部 tab 行重新落回设置页都从首页开始，避免停在版本与更新子页。 */
        if(hall.tab()==HallModel.TAB_SETTINGS)settingsScreen().enterHome();
        scrollToSelected();
        invalidate();
    }

    private float hallContentHeight() {
        /* v0.4.2：设置模块按设计稿固定布局自绘，整页不滚动，菜单高度即视口高度。 */
        if(hall.tab()==HallModel.TAB_SETTINGS)return MENU_BOTTOM;
        /* v0.2.6.4: 分区页的分区标题会占额外高度，按实例几何算真实内容高度。 */
        return hall.contentHeight();
    }

    /* Keep the focused card inside the visible window while the hall scrolls. */
    private void scrollToSelected() {
        /*
         * v0.2.6.6（1220 反馈 1）：焦点往上顶到头部 tab 时，整列视图也得跟着回到顶部，
         * 否则焦点在 tab 上、画面还停在下面几栏，看不见自己选到哪儿。
         */
        if(hall.tabFocused() || hall.sourceButtonFocused() || hall.sourceTabFocused()){ menuScroll=0f; return; }
        if(hall.liveButtonFocused() || hallFocus.discoveryFocused()){ menuScroll=0f; return; }
        /* v0.4.2：设置模块是固定 1080p 设计稿布局，整页不滚动。 */
        if(hall.tab()==HallModel.TAB_SETTINGS){ menuScroll=0f; return; }
        if (hall.grid() != null) {
            if (hall.cardCount() == 0) menuScroll = 0;
            else menuScroll = hall.grid().reveal(menuScroll, hall.cardY(hall.cardIndex()), hall.contentHeight());
            return;
        }
        float top=hall.cardY(hall.cardIndex());
        /* v2 卡片占位 240×188（块 136 + 间距 16 + 名称行高 36），底部按名称行算。 */
        float bottom=top+GameCatalog.PLATE_H+GameCatalog.NAME_GAP+GameCatalog.NAME_TYPE.lineHeight();
        float limit=menuLimit();
        float winTop=menuTop();
        if(top-menuScroll<winTop+12f)menuScroll=Math.max(0f,Math.min(limit,top-winTop-12f));
        else if(bottom-menuScroll>MENU_BOTTOM-12f)menuScroll=Math.max(0f,Math.min(limit,bottom-MENU_BOTTOM+12f));
    }
    @Override public boolean onKeyUp(int key,KeyEvent event) {
        if (key == confirmKey && event.getDeviceId() == confirmDevice) {
            hookKeyHold();
            boolean activate = !event.isCanceled() && !cardHoldFired && homeActive()
                    && hallFocus.focus() == confirmIndex && sameCard();
            cancelHomeGesture();
            if (activate) hallFocus.activate(confirmIndex);
            invalidate();
            return true;
        }
        /*
         * v0.3.0.3：抬手也要走浮层的按键通道。
         * 旧实现只回 return true 把 up 吞掉，返回键是否生效完全押在 down 上，
         * 遥控器 / 手柄（部分机型只补发 up，或 down 被系统手势拦掉）就会出现"按了没反应"。
         */
        /* v0.3.0.5：手机来源的抬手同样直通通用手柄链路，不被浮层 / 弹窗拦。 */
        if(isPhonePadEvent(event))return handlePhonePadKeyUp(key,event);
        if(phonePadDialog.visible())return handlePhonePadOverlayKey(key,event);
        if(hallExit.isVisible())return true;
        if(musicPanel.visible())return true;
        if(cardMenu.visible())return true;
        if(discovery.visible() || marketPickerOpen)return true;
        if(searchOpen || detailOpen)return true;
        /* v0.2.5.4: 手柄 A 抬起 —— 没触发长按才算"单击进入游戏"，长按已经弹过卡片详情。 */
        if(inMenu()&&key==KeyEvent.KEYCODE_BUTTON_A&&cardHoldArmed&&!cardHoldTouch){
            boolean fired=cardHoldFired;
            clearCardHold();
            if(!fired)startSelected();
            invalidate();
            return true;
        }
        /* v0.2.5.6（1219 反馈 1）：菜单键的抬手由 tickMenuTap 负责，这里不重复送一次 up。 */
        if(NesGameModule.isNes(screen)&&!pauseDialog.visible()&&KeyDiagnostics.isMenuAlias(key)){
            if(key!=KeyEvent.KEYCODE_BUTTON_START && menuTapAt!=0)return true;
            return nesKeyUp(key,event);
        }
        if(NesGameModule.isNes(screen)&&!pauseDialog.visible())return nesKeyUp(key,event);
        return handleControllerKeyUp(key,event);
    }

    /** v0.3.0.5：通用手柄抬手链路（实体手柄 / 手机手柄共用）。 */
    private boolean handleControllerKeyUp(int key,KeyEvent event){
        if (reader.visible() || appDialog.visible()) return true;
        boolean controller=GamepadInput.isControllerKeyEvent(event);
        boolean handled=gamepadInput.onKeyUp(event);
        input.release(event.getDeviceId(),key);
        if(dexRuntime.isApp(screen)){
            InputSpec appSpec=InputSpec.of(screen);
            String token=Keymap.tokenFor(appSpec,key,controller);
            /* 与按下同一口径：pause、未声明的 cancel、以及未声明（或面板已开）的 menu 不给小应用补发抬手。 */
            boolean framework=InputActions.PAUSE.equals(token)
                    ||(InputActions.CANCEL.equals(token)&&!appSpec.hasAction(token))
                    ||(InputActions.MENU.equals(token)&&(pauseDialog.visible()||!appSpec.hasAction(token)));
            if(token!=null&&!framework){
                handled=appKey(token,InputEvent.UP,SystemClock.uptimeMillis(),event)||handled;
                if(dexRuntime.blocked(screen)){hallWarning=dexRuntime.message(screen);exitToHall();}
            }
            return handled || token!=null || super.onKeyUp(key,event);
        }
        int action=ArcadeInput.map(screen,key,controller);
        return handled || action!=ArcadeInput.NONE || super.onKeyUp(key,event);
    }

    @Override public boolean onGenericMotionEvent(MotionEvent event) {
        if(event.isFromSource(InputDevice.SOURCE_MOUSE)){
            int action=event.getActionMasked();
            /* 步骤 3：滚轮经 InputRouter 的 SCROLL 动词交给当前层（大厅滚动）。 */
            if(action==MotionEvent.ACTION_SCROLL){
                if(reader.visible()) { reader.scroll(-event.getAxisValue(MotionEvent.AXIS_VSCROLL)); return true; }
                if(appDialog.visible()){
                    appDialog.scroll(-event.getAxisValue(MotionEvent.AXIS_VSCROLL));
                    return true;
                }
                if(inMenu()){
                    if (homeActive()) {
                        HostLayout g = hall.grid();
                        if (!g.inside(g.x(event.getX()), g.y(event.getY()))) return true;
                        cancelHomeGesture();
                        showHomeFocus = false;
                    }
                    float dy=-event.getAxisValue(MotionEvent.AXIS_VSCROLL)*70f;
                    if (searchOpen) { if (searchResultsMode) scrollSearch(dy); return true; }
                    FocusModel model=activeFocusModel();
                    if(model!=null)inputRouter.route(
                            InputEvent.scroll(dy,DeviceProfile.MOUSE,SystemClock.uptimeMillis()),model);
                    return true;
                }
                return super.onGenericMotionEvent(event);
            }
            if(action==MotionEvent.ACTION_HOVER_MOVE || action==MotionEvent.ACTION_MOVE
                    || action==MotionEvent.ACTION_HOVER_ENTER || action==MotionEvent.ACTION_HOVER_EXIT)
                return pointerMove(event) || super.onGenericMotionEvent(event);
            /* 右键 / 侧键本期不映射，直接吞掉，不产生任何动作。 */
            if(action==MotionEvent.ACTION_BUTTON_PRESS || action==MotionEvent.ACTION_BUTTON_RELEASE)return true;
            return super.onGenericMotionEvent(event);
        }
        if(NesGameModule.isNes(screen)&&!pauseDialog.visible()){
            GamepadInput pad=nesDeviceAxes.get(event.getDeviceId());
            if(pad==null){pad=new GamepadInput();nesDeviceAxes.put(event.getDeviceId(),pad);}
            if(pad.onGenericMotionEvent(event)){
                nes.setPlayerAxes(nesPlayer(event.getDeviceId()),event.getDeviceId(),NesGameModule.axesBits(pad.movementX(),pad.movementY()));
                invalidate();return true;
            }
        }
        if(gamepadInput.onGenericMotionEvent(event)){
            companionShowFocus=true;musicPanel.showFocus(true);
            if(appAxis(event.getDeviceId(),DeviceProfile.GAMEPAD,
                    event.getAxisValue(MotionEvent.AXIS_X)+event.getAxisValue(MotionEvent.AXIS_HAT_X),
                    event.getAxisValue(MotionEvent.AXIS_Y)+event.getAxisValue(MotionEvent.AXIS_HAT_Y))) {
                invalidate(); return true;
            }
            /* v0.2.5.9: 管理弹窗可见时方向键只用来切按钮，必须在这里先返回；
               否则 MENU 屏的 dispatchAction 会把方向变成大厅移动/切 Tab。 */
            if(cardMenu.visible()){
                float mx=gamepadInput.movementX(),my=gamepadInput.movementY();
                int next=Math.max(Math.abs(mx),Math.abs(my))<.45f?-1:Math.abs(mx)>=Math.abs(my)?
                    (mx>0?KeyEvent.KEYCODE_DPAD_RIGHT:KeyEvent.KEYCODE_DPAD_LEFT):
                    (my>0?KeyEvent.KEYCODE_DPAD_DOWN:KeyEvent.KEYCODE_DPAD_UP);
                if(next!=-1&&next!=navigationDirection){
                    /* 弹窗按钮只有一行，上下与左右等价：向上/向左为前一个，向下/向右为后一个。 */
                    cardMenu.move(next==KeyEvent.KEYCODE_DPAD_LEFT||next==KeyEvent.KEYCODE_DPAD_UP?-1:1);
                }
                navigationDirection=next;
                invalidate();
                return true;
            }
            /* v0.4.2：内置 Java 小游戏移出后，方向跳格只剩大厅 / 设置页 / 小应用；
               暂停面板可见时方向优先归面板（由 dispatchAction 路由）。 */
            {
                float x=gamepadInput.movementX(),y=gamepadInput.movementY();
                int next=Math.max(Math.abs(x),Math.abs(y))<.45f?-1:Math.abs(x)>=Math.abs(y)?
                    (x>0?KeyEvent.KEYCODE_DPAD_RIGHT:KeyEvent.KEYCODE_DPAD_LEFT):
                    (y>0?KeyEvent.KEYCODE_DPAD_DOWN:KeyEvent.KEYCODE_DPAD_UP);
                /* v0.2.5.7（修法B）：NES 的方向不再靠轴事件续命，由 onDraw 每帧采样电平驱动，
                   这里只保留大厅 / 小游戏的方向跳格。
                   v0.2.5.8（修法A）：暂停面板可见时方向归面板，不能再被 NES 分支吞掉。 */
                if(NesGameModule.isNes(screen)&&!pauseDialog.visible()){
                    /* 摇杆方向交给电平采样，事件本身不再派发动作。 */
                }else if(next!=navigationDirection&&next!=-1){
                    dispatchAction(ArcadeInput.map(screen,next,true),SystemClock.uptimeMillis());
                    removeCallbacks(repeatStick);
                    if (homeActive()) postDelayed(repeatStick, 360);
                }
                navigationDirection=next;
            }
            return true;
        }
        return super.onGenericMotionEvent(event);
    }
    @Override public boolean onHoverEvent(MotionEvent event) {
        if(event.isFromSource(InputDevice.SOURCE_MOUSE)){
            if(event.getActionMasked()==MotionEvent.ACTION_HOVER_EXIT){updatePointerIcon(false);return true;}
            return pointerMove(event) || super.onHoverEvent(event);
        }
        return super.onHoverEvent(event);
    }
    private boolean pointerMove(MotionEvent event) {
        if(!phoneMouseDispatching&&phoneMouse.visible()){clearPhoneMouse();invalidate();}
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_HOVER_EXIT){updatePointerIcon(false);return true;}
        viewport.resize(getWidth(),getHeight());
        GameViewport space = pointerSpace();
        float x=space.x(event.getX()),y=space.y(event.getY());
        long now=SystemClock.uptimeMillis();
        if (homeActive()) {
            if (homePointer) return true;
            HostLayout g = hall.grid();
            x = g.x(event.getX());
            y = g.y(event.getY());
            showHomeFocus = true;
            invalidate();
        }
        InputEvent move=InputEvent.pointer(InputActions.POINTER_MOVE,InputEvent.AXIS,
                DeviceProfile.MOUSE,x,y,now);
        /* v0.3.0.1：扫码浮层只做展示，悬停不穿透到下面。 */
        if(phonePadDialog.visible()){updatePointerIcon(false);return true;}
        if(filters.visible()||contentPanel.visible()){
            cShowFocus=true;FocusModel model=filters.visible()?filters:contentPanel;
            int hit=model.hit(x,y);if(hit>=0)model.focus(hit);updatePointerIcon(hit>=0);return true;
        }
        if (searchOpen) {
            int hit = searchHit(x, y);
            if (hit >= 0) {
                if(migratedSearch()){
                    cShowFocus=true;searchCloseFocus=hit==2000;
                    if(hit>=1000&&hit<2000){searchResultsMode=true;searchFocus=hit-1000;}
                    else if(hit<1000){searchResultsMode=false;searchFocus=hit;if(hit>=searchChipCount())searchLastKey=hit-searchChipCount();}
                }else searchFocus=hit;
                invalidate();
            }
            updatePointerIcon(hit >= 0); return true;
        }
        if (discovery.visible()) {
            int hit = discovery.hit(x, y);
            if (hit >= 0) discovery.focus(hit);
            updatePointerIcon(hit >= 0); return true;
        }
        if (reader.visible()) { inputRouter.route(move, reader); updatePointerIcon(reader.hit(x,y)>=0); return true; }
        if (migratedDetail() && !appDialog.visible()) { detailFocus = true; inputRouter.route(move, detailFocusModel); updatePointerIcon(detailFocusModel.hit(x,y)>=0); return true; }
        if(marketPickerOpen)return handleMarketPickerHover(x,y);
        if(hallExit.isVisible()){
            int hit=hallExitFocus.hit(x,y);
            inputRouter.route(move,hallExitFocus);
            updatePointerIcon(hit>=0);return true;
        }
        if(musicPanel.visible()){
            int hit=musicPanelFocus.hit(x,y);
            inputRouter.route(move,musicPanelFocus);
            updatePointerIcon(hit>=0);return true;
        }
        if(cardMenu.visible()){
            int hit=cardMenuFocus.hit(x,y);
            inputRouter.route(move,cardMenuFocus);
            updatePointerIcon(hit>=0);return true;
        }
        if(appDialog.visible()){
            int hit=appDialog.hit(x,y);
            inputRouter.route(move,appDialog);
            updatePointerIcon(hit>=0);return true;
        }
        if(pauseDialog.visible()){
            int hit=pauseFocus.hit(x,y);
            inputRouter.route(move,pauseFocus);
            updatePointerIcon(hit>=0);return true;
        }
        /* 步骤 3：大厅及大厅浮层的悬停 = 焦点（同一份 FocusModel 状态），悬停到可交互项换手型。 */
        if(inMenu()){
            FocusModel model=menuPointerModel(x,y);
            if(model!=null){
                int hit=model.hit(x,y);
                inputRouter.route(move,model);
                updatePointerIcon(hit>=0);
            }
            return true;
        }
        updatePointerIcon(false);
        if(NesGameModule.isNes(screen))return true;
        return false;
    }
    private boolean homePointer;
    private float homeDownX;
    private HallModel.Position pressedCard;
    private int confirmKey = -1, confirmDevice, confirmIndex;
    private final Runnable repeatStick = new Runnable() {
        @Override public void run() {
            if (!homeActive() || navigationDirection < 0 || !hasWindowFocus()) return;
            dispatchAction(ArcadeInput.map(screen, navigationDirection, true), SystemClock.uptimeMillis());
            postDelayed(this, 145);
        }
    };

    private void cancelHomeGesture() {
        homePointer = false;
        pointerDown = false;
        menuDragging = false;
        gestureModel = null;
        confirmKey = -1;
        pressedCard = null;
        clearCardHold();
        inputRouter.reset();
        removeCallbacks(repeatStick);
    }

    private boolean sameCard() {
        return pressedCard == null || (pressedCard.index == hall.cardIndex()
                && pressedCard.id.equals(hall.selectedId())
                && pressedCard.group.equals(hall.position(discoveryFilter, menuScroll).group));
    }

    private boolean cardFocused() {
        return hall.selectedId() != null && !hall.tabFocused() && !hall.liveButtonFocused()
                && !hall.sourceButtonFocused() && !hall.sourceTabFocused() && !hallFocus.discoveryFocused() && !hallFocus.marketFocused();
    }

    private void armHomeCard(boolean touch) {
        pressedCard = hall.position(discoveryFilter, menuScroll);
        armCardHold(touch);
    }

    /** Restore the closest fully visible card before handing a scrolled list back to keys. */
    private void takeHomeFocus() {
        if (showHomeFocus && !homePointer) return;
        if (homePointer) cancelHomeGesture();
        showHomeFocus = true;
        if (menuScroll > 0 && hall.cardCount() > 0) hallFocus.focusCard(hall.nearestVisible(menuScroll));
        invalidate();
    }

    private boolean homeTouch(MotionEvent event, boolean mouse) {
        int a = event.getActionMasked();
        HostLayout g = hall.grid();
        float x = g.x(event.getX()), y = g.y(event.getY());
        if (a == MotionEvent.ACTION_DOWN) {
            cancelHomeGesture();
            if (!g.inside(x, y)) return true;
            requestFocus();
            homePointer = pointerDown = true;
            showHomeFocus = mouse;
            homeDownX = x;
            menuDownY = menuLastY = y;
            if (routePointer(event, hallFocus, x, y) && cardFocused()) armHomeCard(true);
            invalidate();
            return true;
        }
        if (!homePointer) return true;
        if (a == MotionEvent.ACTION_CANCEL || a == MotionEvent.ACTION_POINTER_DOWN || !g.inside(x, y)) {
            cancelHomeGesture(); invalidate(); return true;
        }
        if (g.dragged(x - homeDownX, y - menuDownY)) {
            menuDragging = true;
            showHomeFocus = false;
            clearCardHold();
            inputRouter.reset();
        }
        if (a == MotionEvent.ACTION_MOVE && menuDragging) {
            scrollMenu(menuLastY - y);
            menuLastY = y;
        } else if (a == MotionEvent.ACTION_UP) {
            hookKeyHold();
            boolean activate = !menuDragging && !cardHoldFired && sameCard() && homeActive();
            homePointer = pointerDown = false;
            clearCardHold();
            if (activate) routePointer(event, hallFocus, x, y);
            cancelHomeGesture();
            invalidate();
        }
        return true;
    }

    // Click helpers (routePointer, homeTouch and handleAppPointer) emit performClick after hit testing.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent event) {
        if(!phoneMouseDispatching&&phoneMouse.visible()){clearPhoneMouse();invalidate();}
        boolean mouse=event.isFromSource(InputDevice.SOURCE_MOUSE);
        boolean touch=event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN);
        if(!mouse&&!touch)return super.onTouchEvent(event);
        /* 右键本期不映射：鼠标只认左键（按下判定在浮层分流之前，避免右键落进浮层）。 */
        if(mouse&&event.getActionMasked()==MotionEvent.ACTION_DOWN
                &&!event.isButtonPressed(MotionEvent.BUTTON_PRIMARY))return false;
        viewport.resize(getWidth(),getHeight());
        GameViewport space = pointerSpace();
        float x=space.x(event.getX()),y=space.y(event.getY());
        // A long press may already have opened legacy detail. Its UP belongs to Home.
        if (homePointer && !homeActive()) {
            if (event.getActionMasked() == MotionEvent.ACTION_UP
                    || event.getActionMasked() == MotionEvent.ACTION_CANCEL) cancelHomeGesture();
            if (event.getActionMasked() != MotionEvent.ACTION_DOWN) return true;
            cancelHomeGesture();
        }
        if(companionActive()){
            companionShowFocus=false;musicPanel.showFocus(false);
            FocusModel model=musicPanel.visible()?musicPanelFocus:settingsFocus();
            if(adaptiveSettings())settingsScreen().surfacePointer(x,y);
            return handleCompanionTouch(event,model,x,y);
        }
        if(cSurfaceActive()&&(filters.visible()||contentPanel.visible())){
            cShowFocus=mouse;FocusModel model=filters.visible()?filters:contentPanel;
            int a=event.getActionMasked();
            if(a==MotionEvent.ACTION_DOWN){cDownX=x;cDownY=cLastY=y;cDragged=false;}
            if(a==MotionEvent.ACTION_MOVE){
                if(Math.abs(x-cDownX)>8||Math.abs(y-cDownY)>8)cDragged=true;
                if(cDragged){inputRouter.reset();if(contentPanel.visible())contentPanel.scroll(cLastY-y);cLastY=y;return true;}
            }
            if(a==MotionEvent.ACTION_CANCEL||a==MotionEvent.ACTION_UP&&cDragged){inputRouter.reset();return true;}
            if(!surface.inside(x,y)){inputRouter.reset();return true;}
            routePointer(event,model,x,y);invalidate();return true;
        }
        if (reader.visible()) {
            int a = event.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) { readerDownY = y; readerDragged = false; }
            if (a == MotionEvent.ACTION_MOVE && Math.abs(y-readerDownY) > 12) {
                reader.scrollAt(x, y < readerDownY ? 1 : -1); readerDownY = y; readerDragged = true; inputRouter.reset(); return true;
            }
            if (a == MotionEvent.ACTION_CANCEL || a == MotionEvent.ACTION_UP && readerDragged) { inputRouter.reset(); return true; }
            routePointer(event, reader, x, y); return true;
        }
        if (homeActive()) return homeTouch(event, mouse);
        if (migratedDetail() && !appDialog.visible() && !phonePadDialog.visible()) return handleDetailTouch(event,x,y);
        if (inMenu() && hall.grid() != null && (x < 0 || x >= W || y < 0 || y >= H)) {
            inputRouter.reset();
            return true;
        }
        /* v0.3.0.1：扫码浮层吃掉全部触摸，点空白不穿透到下面的游戏/浮层。 */
        if(phonePadDialog.visible())return handlePhonePadTouch(event);
        if(appDialog.visible()){
            if(event.getActionMasked()==MotionEvent.ACTION_DOWN){appDialogTouchY=y;appDialogDragging=false;}
            if(event.getActionMasked()==MotionEvent.ACTION_MOVE&&Math.abs(y-appDialogTouchY)>30){
                appDialog.scroll(y<appDialogTouchY?1:-1);appDialogTouchY=y;appDialogDragging=true;inputRouter.reset();return true;
            }
            if(appDialogDragging&&event.getActionMasked()==MotionEvent.ACTION_UP){appDialogDragging=false;inputRouter.reset();return true;}
            routePointer(event,appDialog,x,y);return true;
        }
        if(hallExit.isVisible()){handleHallExitTouch(event,x,y);return true;}
        if(musicPanel.visible()){handleMusicPanelTouch(event,x,y);return true;}
        if(cardMenu.visible()){handleCardMenuTouch(event,x,y);return true;}
        if(discovery.visible()){handleDiscoveryTouch(event,x,y);return true;}
        if(searchOpen)return handleSearchTouch(event,x,y);
        if(detailOpen)return handleDetailTouch(event,x,y);
        if(pauseDialog.visible()){handlePauseTouch(event,x,y);return true;}
        if(inMenu()&&marketPickerOpen){handleMarketPickerTouch(event,x,y);return true;}
        /* 0.5.2.7：源按钮改为抬手打开弹层并完整吃掉本次 down/up，不落到背后卡片，也不会同手势开关。 */
        if(inMenu()&&hall.tab()==HallModel.TAB_MARKET&&marketSourceButtonAt(x,y)){
            int a=event.getActionMasked();
            if(a==MotionEvent.ACTION_DOWN){pointerDown=false;clearCardHold();hall.setSourceButtonFocused(true);invalidate();return true;}
            if(a==MotionEvent.ACTION_UP){pointerDown=false;hall.setSourceButtonFocused(true);openMarketPicker();return true;}
            if(a==MotionEvent.ACTION_CANCEL){pointerDown=false;return true;}
        }
        /* v0.5.3.2：「我的」页头直播入口同样抬手进入，不穿透到背后卡片。 */
        if(inMenu()&&hall.tab()==HallModel.TAB_MINE&&liveButtonAt(x,y)){
            int a=event.getActionMasked();
            if(a==MotionEvent.ACTION_DOWN){pointerDown=false;clearCardHold();hall.setLiveButtonFocused(true);invalidate();return true;}
            if(a==MotionEvent.ACTION_UP){pointerDown=false;hall.setLiveButtonFocused(true);openLive();return true;}
            if(a==MotionEvent.ACTION_CANCEL){pointerDown=false;return true;}
        }
        /* v0.2.6.4（1220 反馈 6）：电视版虚拟按键已删除，触摸只处理手机九键虚拟键。
           v0.4：虚拟按键直接吃屏幕坐标（与 viewport 无关），不再传 viewport。 */
        if (directAppPointer() && !paused) return handleAppPointer(event, mouse);
        if(phonePadVisible()&&virtualPad.handleTouch(event,virtualSink))return true;
        int action=event.getActionMasked();
        switch(action){
            case MotionEvent.ACTION_DOWN:
                if(mouse&&!event.isButtonPressed(MotionEvent.BUTTON_PRIMARY))return false;
                requestFocus();pointerDown=true;pointerDownScreen=screen;
                pointerDownTab=(inMenu()&&!intro.visible())?hallTabAt(x,y):-1;
                pointerDownCard=pointerDownTab>=0?-3:(intro.visible()?-2:
                        (inMenu()&&hall.tab()==HallModel.TAB_SETTINGS?-1:cardAtHall(x,y)));
                menuDownY=menuLastY=y;menuDragging=false;
                /* v0.2.5.4: 手指按在游戏卡片上就进入长按监视，500ms 后弹详情（hookKeyHold）。 */
                if(inMenu()&&pointerDownCard>=0)armCardHold(true);else clearCardHold();
                if(inMenu()){
                    /* 步骤 2/3：大厅与设置页触摸按下同样交给 FocusModel → InputRouter。 */
                    gestureModel=menuPointerModel(x,y);
                    routePointer(event,gestureModel,x,y);
                    return true;
                }
                pointerMove(event);return true;
            case MotionEvent.ACTION_MOVE:
                if(inMenu()){
                    if(Math.abs(y-menuDownY)>MENU_DRAG_SLOP)menuDragging=true;
                    if(menuDragging){
                        clearCardHold();
                        inputRouter.reset();
                        FocusModel model=activeFocusModel();
                        if(model!=null)inputRouter.route(
                                InputEvent.scroll(menuLastY-y,DeviceProfile.TOUCH,SystemClock.uptimeMillis()),model);
                        menuLastY=y;
                        return true;
                    }
                    if(pointerDown){
                        FocusModel model=gestureModel!=null?gestureModel:menuPointerModel(x,y);
                        routePointer(event,model,x,y);
                        return true;
                    }
                    pointerMove(event);return true;
                }
                return pointerMove(event) || pointerDown;
            case MotionEvent.ACTION_UP:
                if(!pointerDown)return false;
                pointerDown=false;
                if(menuDragging){
                    menuDragging=false;inputRouter.reset();gestureModel=null;
                    return true;
                }
                if(!screen.equals(pointerDownScreen)){
                    inputRouter.reset();gestureModel=null;
                    return true;
                }
                if(inMenu()){
                    /* v0.2.5.4: 长按已经弹过卡片详情，抬手就不要再进游戏。 */
                    boolean longFired=cardHoldFired;
                    clearCardHold();
                    FocusModel model=gestureModel!=null?gestureModel:menuPointerModel(x,y);
                    gestureModel=null;
                    if(longFired){inputRouter.reset();return true;}
                    routePointer(event,model,x,y);
                    return true;
                }
                return false;
            case MotionEvent.ACTION_CANCEL:
                pointerDown=false;clearCardHold();
                if(inMenu()){
                    FocusModel model=gestureModel!=null?gestureModel:activeFocusModel();
                    routePointer(event,model,x,y);
                }else inputRouter.reset();
                gestureModel=null;
                return true;
            default:return super.onTouchEvent(event);
        }
    }
    @Override public boolean performClick(){super.performClick();return true;}

    private int appPointerId = -1;
    private String appPointerOwner = "";

    /** Pointer-enabled DEX apps receive direct touch; button-only apps retain the virtual pad. */
    private boolean handleAppPointer(MotionEvent event, boolean mouse) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) {
            dexRuntime.releaseInputs(screen);
            appPointerId = -1; appPointerOwner = "";
            return true;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            appPointerId = event.getPointerId(0);
            appPointerOwner = screen;
            float x = viewport.x(event.getX()), y = viewport.y(event.getY());
            if (x < 0 || x > W || y < 0 || y > H) { appPointerId = -1; return true; }
            requestFocus();
        }
        int index = appPointerId < 0 ? -1 : event.findPointerIndex(appPointerId);
        if (index < 0 || !screen.equals(appPointerOwner)) return true;
        if (action == MotionEvent.ACTION_POINTER_DOWN) return true;
        if (action == MotionEvent.ACTION_POINTER_UP && event.getActionIndex() != index) return true;
        boolean down = action == MotionEvent.ACTION_DOWN;
        boolean up = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP;
        if (!down && !up && action != MotionEvent.ACTION_MOVE) return true;
        float x = viewport.x(event.getX(index)), y = viewport.y(event.getY(index));
        String token = down ? InputActions.POINTER_DOWN : up ? InputActions.POINTER_UP : InputActions.POINTER_MOVE;
        dexRuntime.onPointer(screen, token, down ? InputEvent.DOWN : up ? InputEvent.UP : InputEvent.AXIS,
                x, y, SystemClock.uptimeMillis(), event.getDeviceId(), mouse ? DeviceProfile.MOUSE : DeviceProfile.TOUCH);
        if (up) { appPointerId = -1; appPointerOwner = ""; performClick(); }
        if (dexRuntime.blocked(screen)) { hallWarning = dexRuntime.message(screen); exitToHall(); }
        invalidate();
        return true;
    }
    private void handlePauseTouch(MotionEvent event,float x,float y) {
        routePointer(event,pauseFocus,x,y);
    }
    private void drawDevices(Canvas c,int mask,float x,float y) {
        for(int kind:new int[]{GameCatalog.REMOTE,GameCatalog.KEYBOARD,GameCatalog.GAMEPAD,GameCatalog.MOUSE}){
            if((mask&kind)==0)continue;
            p.setColor(PRIMARY);p.setStrokeWidth(2);p.setStyle(Paint.Style.STROKE);
            if(kind==GameCatalog.REMOTE){c.drawRoundRect(x+6,y-10,x+18,y+12,4,4,p);c.drawCircle(x+12,y+1,3,p);}
            else if(kind==GameCatalog.KEYBOARD){c.drawRoundRect(x,y-8,x+27,y+10,3,3,p);for(int i=0;i<4;i++)c.drawLine(x+5+i*5,y-3,x+5+i*5,y+5,p);}
            else if(kind==GameCatalog.GAMEPAD){c.drawRoundRect(x,y-7,x+28,y+11,6,6,p);c.drawLine(x+5,y+2,x+13,y+2,p);c.drawLine(x+9,y-2,x+9,y+6,p);c.drawCircle(x+21,y,2,p);}
            else {c.drawRoundRect(x+5,y-10,x+21,y+12,8,8,p);c.drawLine(x+13,y-8,x+13,y-1,p);}
            p.setStyle(Paint.Style.FILL);x+=43;
        }
    }
    /**
     * A5.1: Activity 层兜底投递 —— 系统或厂商把菜单键吞掉时，这里按"菜单别名"再处理一次。
     * 不伪造修复：只有 Activity 未消费时才走到这里，投递次数由 MainActivity 记进诊断日志。
     */
    public boolean deliverMenuKey(KeyEvent event) {
        if (event == null) return false;
        int keyCode = event.getKeyCode();
        if (!KeyDiagnostics.isMenuAlias(keyCode)) return false;
        lastKeyCode = keyCode;
        KeyDiagnostics.countSwallow();
        /* v0.2.5.4: 兜底投递也走 onKeyDown/onKeyUp 那条路，这样 START 的短按透传与
           长按 500ms 弹面板在"主路径"和"兜底路径"上完全一致（以前这里只发 START down，
           长按永远等不到计时，等于模拟器里按菜单没有反馈）。 */
        if (inMenu()) {
            if (event.getAction() == KeyEvent.ACTION_UP) { invalidate(); return true; }
            openCardMenu();
            return true;
        }
        if (NesGameModule.isNes(screen) && !pauseDialog.visible()) {
            /* v0.2.5.6（1219 反馈 1）：兜底路径直接复用主路径，菜单键"只算一次 START 短按"
               在两条路上行为一致，不再各写一套。 */
            return event.getAction() == KeyEvent.ACTION_UP
                    ? onKeyUp(keyCode, event)
                    : onKeyDown(keyCode, event);
        }
        /* DEX 小应用的菜单别名键（含 KEYCODE_MENU / SETTINGS / TV_CONTENTS_MENU 等）：
           与 onKeyDown/onKeyUp 的 menu token 同一口径——声明了 menu 才交应用（暂停面板开着不给），
           未声明一律无触发，不再绕过声明直接弹大厅暂停面板。 */
        if (dexRuntime.isApp(screen)) {
            InputSpec appSpec = InputSpec.of(screen);
            if (pauseDialog.visible() || !appSpec.hasAction(InputActions.MENU)) {
                invalidate();
                return true;
            }
            long now = SystemClock.uptimeMillis();
            if (event.getAction() == KeyEvent.ACTION_UP) {
                dexRuntime.onKeyUp(screen, InputActions.MENU, now);
            } else if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                dexRuntime.onKeyDown(screen, InputActions.MENU, now);
            }
            if (dexRuntime.blocked(screen)) { hallWarning = dexRuntime.message(screen); exitToHall(); }
            invalidate();
            return true;
        }
        /* 其余游戏内菜单键同样不弹大厅暂停面板（宿主暂停统一由返回键处理），吃掉防系统菜单。 */
        invalidate();
        return true;
    }

    public void settingsBackupChanged() { dexRuntime.close(); dexFrame=null; dexFrameOwner=""; nes.invalidateSavedSession(); invalidate(); }

    public void releaseAppSessions() { if(settingsScreen!=null)settingsScreen.pauseTransfers(); dexRuntime.close(); dexFrame = null; dexFrameOwner = ""; }

    public void pauseForBackground() {
        if(settingsScreen!=null)settingsScreen.pauseTransfers();
        if(!inMenu()&&!paused)openPause();
        resetController();invalidate();
    }
    void resetController() {
        clearPhoneMouse();
        appPointerId = -1; appPointerOwner = "";
        cancelHomeGesture();
        appAxisDirections.clear();
        gamepadInput.reset();input.clear();navigationDirection=-1;pointerDown=false;
        virtualPad.releaseAll(virtualSink);
        menuTapAt=0;startDownAt=0;
        java.util.Arrays.fill(playerStartAt,0);java.util.Arrays.fill(playerMenuAt,0);nesDeviceAxes.clear();
        nes.releaseInputs();
        if(dexRuntime.isApp(screen))dexRuntime.releaseInputs(screen);
        repeatToken=null;
    }

    /* ---------------- v0.2.5.2: 大厅菜单键 → 卡片详情 ---------------- */

    /**
     * 1219 定义：大厅里菜单键只用来打开「已安装游戏」的卡片详情。
     * 未下载 / 下载中的市场卡片不响应；介绍卡、退出提示开着时也不抢焦点。
     */
    /**
     * 0.5.2.5 反馈 5：我的与市场页按菜单键（含长按）统一打开新的小应用详情卡，
     * 不再弹旧的卡片菜单，也不再限制只有已下载卡片才能呼出。
     */
    private void openCardMenu() {
        if (activeFocusModel() != hallFocus || marketPickerOpen) return;
        if (hall.tab() == HallModel.TAB_SETTINGS || hallFocus.marketFocused()) return;
        if (hall.tabFocused() || hall.sourceButtonFocused() || hall.liveButtonFocused() || hallFocus.discoveryFocused()) return;
        String id = hall.selectedId();
        if (id == null || id.isEmpty()) return;
        openDetailPage(id);
    }

    /** 卡片详情弹窗按键路径：归一成语义动作后交给 InputRouter → FocusModel。 */
    private void handleCardMenuKey(int keyCode, KeyEvent event) {
        if (!cardMenu.visible()) return;
        /* 菜单别名键在详情弹窗里仍按既有约定直接关闭。 */
        if (KeyDiagnostics.isMenuAlias(keyCode)) { cardMenuFocus.back(); return; }
        boolean controller = event != null && GamepadInput.isControllerKeyEvent(event);
        String token = Keymap.tokenFor(InputSpec.of(InputSpec.HALL), keyCode, controller);
        if (token == null) return;
        if (event.getRepeatCount() > 0 && !InputActions.isMove(token)) return;
        InputEvent semantic = InputEvent.key(token, InputEvent.DOWN,
                controller ? DeviceProfile.GAMEPAD : DeviceProfile.REMOTE, SystemClock.uptimeMillis());
        inputRouter.route(semantic, cardMenuFocus);
    }

    /** 卡片详情弹窗触摸/鼠标路径：同样走 InputRouter 的 POINTER 动词。 */
    private void handleCardMenuTouch(MotionEvent event, float x, float y) {
        int action = event.getActionMasked();
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_CANCEL) { inputRouter.reset(); return; }
        if (action == MotionEvent.ACTION_DOWN) {
            InputEvent down = InputEvent.pointer(InputActions.POINTER_DOWN, InputEvent.DOWN,
                    DeviceProfile.MOUSE, x, y, now);
            if (!inputRouter.route(down, cardMenuFocus) && cardMenu.outside(x, y)) {
                cardMenuFocus.back();
            }
            return;
        }
        if (action != MotionEvent.ACTION_UP) return;
        /*
         * v0.2.5.5: 呼出弹窗的那一根手指抬手，不能被当成"点了空白处"。
         * 以前长按 500ms 弹出详情、手指一松弹窗立刻关掉，用户根本来不及点。
         */
        if (now - cardMenuOpenedAt < CARD_MENU_GRACE_MS) { inputRouter.reset(); return; }
        int hit = cardMenuFocus.hit(x, y);
        if (hit >= 0) performClick();
        InputEvent up = InputEvent.pointer(InputActions.POINTER_UP, InputEvent.UP,
                DeviceProfile.MOUSE, x, y, now);
        if (!inputRouter.route(up, cardMenuFocus) && hit < 0 && cardMenu.outside(x, y)) {
            cardMenuFocus.back();
        }
    }

    /** 卡片详情弹窗激活结果：收藏切换 / 进入游戏 / 移除（二次确认后）与关闭。 */
    private void applyCardMenuResult(int result, String id) {
        if (result == GameCardMenu.RESULT_TOGGLE_FAVORITE) {
            hallToggleFavorite(id);
            cardMenu.close();
        } else if (result == GameCardMenu.RESULT_ENTER) {
            cardMenu.close();
            startGame(id);
        } else if (result == GameCardMenu.RESULT_CONFIRM_REMOVE) {
            /* 二次确认之后才真正删本机 ROM；确认前只是把面板切成确认态。 */
            cardMenu.close();
            removeGame(id);
        }
        invalidate();
    }

    /** v0.2.5.2: 移除已安装游戏 —— 删本机 ROM 与残留 .part，卡片回到「未下载」，市场可再下载。 */
    private void removeGame(String id) {
        GameMetadata meta = metaOf(id);
        String name = meta == null ? ("游戏 " + id) : meta.name;
        int removedIndex = hall.cardIndex();
        boolean removed = false;
        if(isWebEntry(id)){
            personal.removeWeb(id);if(hall.isFavorite(id))hall.toggleFavorite(id);
            personal.retain(hall.favorites());savePersonal();prefs.edit().putString("fav_ids",hall.persist()).apply();
            hallWarning="已从我的移除 "+name;removed=true;
        } else if (dexRuntime.isApp(id)) {
            if (appLibrary.remove(id)) {
                dexRuntime.evict(id);
                hallWarning = "已移除 " + name;
                removed = true;
            } else hallWarning = "移除失败 " + name + "：本机小应用没有删掉";
        } else if (!RomLibrary.isFc(id)) {
            /* 预置 ROM 随包发布，删了补不回来，这里只提示不真删。 */
            hallWarning = name + " 是预置游戏，不能移除";
        } else if (library.remove(id)) {
            hallWarning = "已移除 " + name;
            removed = true;
        } else {
            hallWarning = "移除失败 " + name + "：本机 ROM 没有删掉";
        }
        if (removed) {
            recentPlays.remove(id);
            prefs.edit().putString("recent_plays_v1", recentPlays.persist()).apply();
        }
        showToast(hallWarning);
        hallRefresh();
        /* 0.5.2.8 反馈 1：卸载后「我的」列表少一项，焦点与画面都对准被卸载项的前一个应用，
         * 不再留在原下标跳到后一项、把视觉画面往上顶。 */
        if (removed && hall.grid() == null) {
            int target = Math.max(0, Math.min(Math.max(0, hall.cardCount() - 1), removedIndex - 1));
            hall.setCardIndex(target);
            selected = target;
            scrollToSelected();
        }
        invalidate();
    }

    /** A2: opening the panel freezes the game and drops every held button. */
    private void openPause() {
        if(inMenu()||paused)return;
        long now=SystemClock.uptimeMillis();
        syncPadState();
        pauseDialog.setSound(currentSoundOn());
        pauseDialog.open();
        pauseDialog.setTitle(entryDisplayName(screen));
        if(phonePadServer!=null)phonePadServer.sendControl("pause");
        paused=true;
        if(NesGameModule.isNes(screen))nes.pause(now);
        if(dexRuntime.isApp(screen))dexRuntime.pause(screen,now);
        syncPauseActions();
        resetController();
        invalidate();
    }

    /** A2: closing the panel means continue; only 返回大厅 leaves the game. */
    private void closePause() {
        long now=SystemClock.uptimeMillis();
        pauseDialog.close();
        paused=false;
        if(NesGameModule.isNes(screen))nes.resume(now);
        else if(dexRuntime.isApp(screen))dexRuntime.resume(screen,now);
        resetController();
        invalidate();
    }

    private void syncPauseActions() {
        pauseDialog.setResumeSupported(NesGameModule.isNes(screen) && !nes.blocked());
        pauseDialog.setHelpAvailable(!contentHelp(screen).isEmpty());
        pauseDialog.setActions(dexRuntime.isApp(screen) ? dexRuntime.pauseActions(screen) : null,
                dexRuntime.isApp(screen) ? dexRuntime.pauseColumns(screen) : 4);
    }

    private void restartGame(long now) {
        appDialog.discard(screen); dexFrameOwner = "";
        pauseDialog.close();
        paused=false;
        resetController();
        if(NesGameModule.isNes(screen)){nes.setRom(screen);nes.restart(now);invalidate();}
        else if(dexRuntime.isApp(screen)){dexRuntime.stop(screen);dexRuntime.start(screen,now);invalidate();}
    }

    private void exitToHall() {
        appDialog.discard(screen); dexFrame = null; dexFrameOwner = "";
        pauseDialog.close();
        if(NesGameModule.isNes(screen))nes.stop();
        else if(dexRuntime.isApp(screen))dexRuntime.stop(screen);
        resetController();
        screen=MENU;paused=false;nesAssignmentsActive=false;
        if(playerDevices!=null)playerDevices.assignments.endGame();
        scrollToSelected();
        invalidate();
    }

    private boolean handlePauseAction(int action,long now) {
        if(action==KeyEvent.KEYCODE_MENU)return true;
        String token=Keymap.legacyToken(action);
        if(token==null)return true;
        inputRouter.route(InputEvent.key(token,InputEvent.DOWN,DeviceProfile.REMOTE,now),pauseFocus);
        return true;
    }

    private void activatePauseItem(long now) {
        int result = pauseDialog.activate();
        if (result >= PauseDialog.RESULT_APP_BASE) {
            String id = pauseDialog.actionId(result);
            if (id != null) dexRuntime.activatePauseAction(screen, id);
            if (pauseDialog.visible()) syncPauseActions();
            invalidate(); return;
        }
        switch(result){
            case PauseDialog.RESULT_HELP: showContentText(screen, DetailPage.CELL_HELP); break;
            case PauseDialog.RESULT_CONTINUE: closePause(); break;
            case PauseDialog.RESULT_RESTART: restartGame(SystemClock.uptimeMillis()); break;
            case PauseDialog.RESULT_EXIT_KEEP: exitToHall(); break;
            case PauseDialog.RESULT_EXIT_FRESH:
                if(NesGameModule.isNes(screen)) nes.discardState();
                exitToHall();
                break;
            case PauseDialog.RESULT_TOGGLE_SOUND:
                setGameSound(!currentSoundOn());
                pauseDialog.setSound(currentSoundOn());
                break;
            case PauseDialog.RESULT_TOGGLE_PAD:
                /* v0.2.5.2: 这一格就是一个显隐开关，同时管电视浮层与手机虚拟键。 */
                /* v0.2.5.4: 电视上管三键浮层，手机上管九键虚拟键。 */
                setPadOn(!padOnForDevice());
                break;
            case PauseDialog.RESULT_OPEN_PHONE_PAD:
                /*
                 * v0.3.0.1：暂停面板左下角「手机手柄」，打开扫码浮层。
                 * v0.3.0.5：服务与配对只归设置页开关管。开关开着就只是把浮层显示回来；
                 * 开关关着时按这里等同于「现在要用手机手柄」，直接打开开关（起服务 + 出码），
                 * 但断开仍然只能去设置页关开关，面板不提供断开入口。
                 */
                if (phonePadServiceOn) openPhonePad(); else setPhonePadService(true);
                break;
            case PauseDialog.RESULT_MUSIC_PREV:
                MusicHub.prev(getContext());
                break;
            case PauseDialog.RESULT_MUSIC_FAV:
                MusicHub.favoriteToggle(getContext());
                showToast(MusicHub.snapshot(getContext()).favorite ? "已收藏当前曲目" : "已取消收藏");
                break;
            case PauseDialog.RESULT_MUSIC_TOGGLE:
                MusicHub.playFromPause(getContext());
                break;
            case PauseDialog.RESULT_MUSIC_NEXT:
                MusicHub.next(getContext());
                break;
            case PauseDialog.RESULT_MUSIC_STOP:
                MusicHub.stop(getContext());
                showToast("已结束播放");
                break;
            default: break;
        }
        invalidate();
    }

    /**
     * v0.5.2.2：虚拟键按标准 Android 手柄协议注入——与手机手柄 / 实体手柄走同一条链路
     * （合成 SOURCE_GAMEPAD KeyEvent，deviceId 用 {@link VirtualPadInput#VIRTUAL_DEVICE}）。
     * 不再经过旧键盘兼容表，X/Y/LB/RB/LT/RT 等扩展键可按 input 声明映射到动作。
     */
    private void injectVirtualKey(int keyCode,boolean down) {
        if(NesGameModule.isNes(screen)){injectNesVirtualKey(keyCode,down);return;}
        long now=SystemClock.uptimeMillis();
        KeyEvent event=new KeyEvent(now,now,
                down?KeyEvent.ACTION_DOWN:KeyEvent.ACTION_UP,
                keyCode,0,0,VirtualPadInput.VIRTUAL_DEVICE,0,0,InputDevice.SOURCE_GAMEPAD);
        if(down)handleControllerKeyDown(keyCode,event);
        else handleControllerKeyUp(keyCode,event);
        invalidate();
    }

    /** v0.5.2.2：pad-layout 插件变化时重新取布局包交给虚拟手柄（onDraw 每帧只做字符串比较）。 */
    private void syncPadLayout() {
        PluginCenter pc=null;
        try{pc=PluginCenter.get();}catch(RuntimeException ignored){}
        String version=pc==null?"":pc.layoutVersion();
        if(version.equals(appliedLayoutVersion))return;
        appliedLayoutVersion=version;
        virtualPad.setLayout(pc==null?null:pc.activeLayout());
        syncVirtualPadLayout(getRootWindowInsets());
    }

    /**
     * A4 on the phone: the virtual pad repeats the same B/A/START meaning instead of
     * falling through {@link ArcadeInput}, where B would degrade into BACK.
     */
    private void injectNesVirtualKey(int keyCode,boolean down) {
        long now=SystemClock.uptimeMillis();
        if(pauseDialog.visible()){
            /* A2 on the phone: while the panel is open the pad drives the menu, as a remote would */
            if(down){
                int action=keyCode==KeyEvent.KEYCODE_BUTTON_A?KeyEvent.KEYCODE_DPAD_CENTER:keyCode;
                handlePauseAction(action,now);
            }
            return;
        }
        KeyEvent event=new KeyEvent(now,now,down?KeyEvent.ACTION_DOWN:KeyEvent.ACTION_UP,
                keyCode,0,0,VirtualPadInput.VIRTUAL_DEVICE,0,0,InputDevice.SOURCE_GAMEPAD);
        if(down)nesKeyDown(keyCode,event);else nesKeyUp(keyCode,event);
        invalidate();
    }

    /*
     * v0.3.0.1：手机 H5 手柄 → 既有手柄协议。
     * v0.3.0.5：四层解耦后这里只做两件事，语义完全等同实体手柄：
     * 1) 写进同一套 {@link GamepadInput} 状态（Button 枚举 + 左摇杆轴），
     *    于是 isDown()/movementX()/movementY() 对手机手柄与实体手柄一视同仁；
     * 2) 交回本类的通用手柄链路（handleControllerKeyDown/Up 与 {@link #dispatchAction}），
     *    大厅导航与确认、设置页移动、游戏内操作全部走同一套映射，不做任何自定义语义。
     * 手机来源在 {@link #onKeyDown}/{@link #onKeyUp} 开头就分流，浮层、暂停面板、弹窗都拦不住。
     */
    private static final int PHONE_PAD_DEVICE_ID = -0x0F00;

    /** 手机来源判定：注入事件统一带 {@link #PHONE_PAD_DEVICE_ID}，遥控器 / 键盘不会命中。 */
    private static boolean isPhonePadEvent(KeyEvent event) {
        return event != null && event.getDeviceId() == PHONE_PAD_DEVICE_ID;
    }

    /**
     * v0.3.0.5：手机按键按下——先置派发标记，再走与实体手柄完全相同的链路。
     *
     * <p>NES 屏与实体手柄一样直投 {@link #nesKeyDown}（不走 ArcadeInput），
     * 其他屏走通用手柄链路；全程不做"浮层先吃键"这类自定义处理。
     */
    private boolean handlePhonePadKeyDown(int keyCode, KeyEvent event) {
        if (reader.visible()) { routeKeyToken(keyCode, event, reader); return true; }
        if (inMenu() && appDialog.visible()) { routeKeyToken(keyCode, event, appDialog); return true; }
        if (inMenu() && searchOpen) return handleSearchKeyDown(keyCode, event);
        if (inMenu() && detailOpen) return handleDetailKeyDown(keyCode, event);
        if (discovery.visible()) return handleDiscoveryKey(keyCode, event);
        phonePadDispatching = true;
        try {
            if (NesGameModule.isNes(screen)) {
                if(pauseDialog.visible()){phonePadDispatching=false;return handleControllerKeyDown(keyCode,event);}
                return nesKeyDown(keyCode,event);
            }
            return handleControllerKeyDown(keyCode, event);
        } finally {
            phonePadDispatching = false;
        }
    }

    /** v0.3.0.5：手机按键抬起——与按下同一套语义，同样不被浮层 / 弹窗拦截。 */
    private boolean handlePhonePadKeyUp(int keyCode, KeyEvent event) {
        if (inMenu() && (searchOpen || detailOpen || discovery.visible())) return true;
        phonePadDispatching = true;
        try {
            if (NesGameModule.isNes(screen)) {
                if(pauseDialog.visible())return true;
                return nesKeyUp(keyCode,event);
            }
            return handleControllerKeyUp(keyCode, event);
        } finally {
            phonePadDispatching = false;
        }
    }

    private MotionEvent phoneMouseEvent(int action,float wheel) {
        long now=SystemClock.uptimeMillis();
        MotionEvent.PointerProperties property=new MotionEvent.PointerProperties();
        property.id=0;property.toolType=MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords coords=new MotionEvent.PointerCoords();
        coords.x=phoneMouse.x(getWidth());coords.y=phoneMouse.y(getHeight());
        coords.pressure=phoneMouse.down()?1:0;coords.setAxisValue(MotionEvent.AXIS_VSCROLL,wheel);
        return MotionEvent.obtain(phoneMouseDownAt==0?now:phoneMouseDownAt,now,action,1,
                new MotionEvent.PointerProperties[]{property},new MotionEvent.PointerCoords[]{coords},
                0,phoneMouse.down()?MotionEvent.BUTTON_PRIMARY:0,1,1,PHONE_PAD_DEVICE_ID,0,InputDevice.SOURCE_MOUSE,0);
    }
    private void dispatchPhoneMouse(int action,float wheel) {
        MotionEvent event=phoneMouseEvent(action,wheel);phoneMouseDispatching=true;
        try {
            if(action==MotionEvent.ACTION_SCROLL)onGenericMotionEvent(event);
            else if(action==MotionEvent.ACTION_HOVER_MOVE)onHoverEvent(event);
            else onTouchEvent(event);
        } finally {phoneMouseDispatching=false;event.recycle();}
    }
    private void applyPhoneMouse(String action,float dx,float dy) {
        if("move".equals(action)){
            phoneMouse.move(dx,dy);dispatchPhoneMouse(phoneMouse.down()?MotionEvent.ACTION_MOVE:MotionEvent.ACTION_HOVER_MOVE,0);
        }else if("wheel".equals(action)){
            phoneMouse.move(0,0);dispatchPhoneMouse(MotionEvent.ACTION_SCROLL,-dy/48f);
        }else if("down".equals(action)&&phoneMouse.press(true)){
            phoneMouseDownAt=SystemClock.uptimeMillis();dispatchPhoneMouse(MotionEvent.ACTION_DOWN,0);
        }else if("up".equals(action)&&phoneMouse.press(false)){
            dispatchPhoneMouse(MotionEvent.ACTION_UP,0);phoneMouseDownAt=0;
        }
        invalidate();
    }
    private void clearPhoneMouse() {
        boolean held=phoneMouse.down();
        phoneMouse.reset();
        if(held)dispatchPhoneMouse(MotionEvent.ACTION_CANCEL,0);
        phoneMouseDownAt=0;updatePointerIcon(false);
    }
    private void drawPhoneMouse(Canvas c) {
        if(!phoneMouse.visible())return;
        float x=phoneMouse.x(getWidth()),y=phoneMouse.y(getHeight());
        float r=(television?10:7)*getResources().getDisplayMetrics().density;
        p.setStyle(Paint.Style.FILL);p.setColor(0x99202b39);c.drawCircle(x,y,r+3,p);
        p.setColor(phoneMouse.down()?0xffbcebd6:0xfff5f8fc);c.drawCircle(x,y,r,p);
        p.setColor(0xff314557);c.drawCircle(x,y,r*.30f,p);
    }

    private void applyPhonePadKey(int keyCode, boolean down) {
        GamepadInput.Button button = GamepadInput.buttonForKeyCode(keyCode);
        if (button != null) gamepadInput.setButton(button, down);
        long now = SystemClock.uptimeMillis();
        KeyEvent event = new KeyEvent(now, now, down ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP,
                keyCode, 0, 0, PHONE_PAD_DEVICE_ID, 0, 0, InputDevice.SOURCE_GAMEPAD);
        if (down) onKeyDown(keyCode, event); else onKeyUp(keyCode, event);
        /* GamepadInput 换设备时会清零摇杆，按手机最近一次上报值补回。 */
        if (phonePadAxisX != 0f || phonePadAxisY != 0f) gamepadInput.setLeftAxis(phonePadAxisX, phonePadAxisY);
        invalidate();
    }

    /**
     * v0.4.0.x：手机键盘 → 普通键盘事件（键鼠模式）。
     *
     * <p>三条硬约束，缺一条就会把键盘事件污染成手柄事件：
     * 1) deviceId 不能用 {@link #PHONE_PAD_DEVICE_ID}。那个 id 命中 {@link #isPhonePadEvent}，
     *    会被 {@link #handlePhonePadKeyDown} 直通到 {@link GamepadInput#buttonForKeyCode}，
     *    w/a/s/d 就被翻成方向动作、字母打不出来。这里用虚拟键盘 id + {@link InputDevice#SOURCE_KEYBOARD}。
     * 2) 不置 {@link #phonePadDispatching}。键盘是通用输入语义，扫码浮层、卡片菜单、
     *    暂停面板该吃键就让它们吃，顺序必须与物理键盘一致。
     * 3) 派发出口由宿主注入（{@link #setKeySink}）；没有宿主时退化为本地 onKeyDown/onKeyUp，
     *    保证大厅至少还能用。
     *
     * @param repeatCount 前端只能给出「是不是长按重复」，因此落成 0 / 1
     */
    private void applyPhonePadKeyboard(int keyCode, boolean down, int repeatCount) {
        long now = SystemClock.uptimeMillis();
        KeyEvent event = new KeyEvent(now, now,
                down ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP,
                keyCode, Math.max(0, repeatCount), 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0,
                InputDevice.SOURCE_KEYBOARD);
        if (keySink != null) {
            keySink.dispatch(event);
            return;
        }
        if (down) onKeyDown(keyCode, event); else onKeyUp(keyCode, event);
    }

    /**
     * v0.3.0.5：手机摇杆上报——同样是通用手柄语义。
     *
     * <p>轴值先写进 {@link GamepadInput} 供 game 循环取用；屏幕需要「方向跳格」
     * （大厅、小游戏、设置页）时再补一个方向动作。派发期间置 {@link #phonePadDispatching}，
     * 于是暂停面板、卡片菜单等浮层都不会把这方向吞成自己的焦点操作。
     */
    private void applyPhonePadAxis(float x, float y) {
        phonePadAxisX = x;
        phonePadAxisY = y;
        if(NesGameModule.isNes(screen)&&!pauseDialog.visible()){
            nes.setPlayerAxes(nesPlayer(PHONE_PAD_DEVICE_ID),PHONE_PAD_DEVICE_ID,NesGameModule.axesBits(x,y));
            invalidate();return;
        }
        if(appAxis(PHONE_PAD_DEVICE_ID,DeviceProfile.PHONE_PAD,x,y)){invalidate();return;}
        gamepadInput.setLeftAxis(x, y);
        boolean discrete = !NesGameModule.isNes(screen)||pauseDialog.visible();
        if (discrete) {
            int next = axisDirection(x, y);
            if (next != -1 && next != navigationDirection) {
                int action = ArcadeInput.map(screen, next, true);
                if (action != ArcadeInput.NONE) {
                    phonePadDispatching = !NesGameModule.isNes(screen);
                    try {
                        dispatchAction(action, SystemClock.uptimeMillis());
                    } finally {
                        phonePadDispatching = false;
                    }
                }
            }
            navigationDirection = next;
        }
        invalidate();
    }

    /** 摇杆 → 方向键：超过死区才认，取偏移较大的那一轴。 */
    private static int axisDirection(float x, float y) {
        if (Math.max(Math.abs(x), Math.abs(y)) < 0.45f) return -1;
        if (Math.abs(x) >= Math.abs(y)) {
            return x > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
        }
        return y > 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP;
    }

    /**
     * v0.3.0.6：手机控制通道落地。
     *
     * <p>「暂停」是实体手柄上没有的按钮，不能借 START：短按只透传给游戏、长按要等
     * 500ms 才开面板，都会先动到游戏本身。这条路直接开共享暂停面板，与遥控器
     * 长按 START 得到的是同一个面板。
     */
    private void handlePhonePadControl(String action) {
        if (action == null || action.isEmpty()) return;
        if ("disconnect".equals(action)) {settingsDisconnectPhone();return;}
        if ("pause".equals(action)) {
            if (pauseDialog.visible()) {
                phonePadPauseHeld = true;
                return;
            }
            if (inMenu()) {
                /* 大厅没有可暂停的游戏，直接让手机把本地卡片收起来。 */
                if (phonePadServer != null) phonePadServer.sendControl("pause_closed");
                return;
            }
            openPause();
            phonePadPauseHeld = pauseDialog.visible();
            invalidate();
            return;
        }
        if ("resume".equals(action)) {
            if (pauseDialog.visible()) closePause();
            return;
        }
    }

    /**
     * v0.3.0.5：设置页开关——TV 侧唯一的总开关。
     *
     * <p>打开：起服务（后台绑端口 / 探 IP / 发 token），并弹浮层显示二维码；
     * 关闭：先给手机发 close 帧「电视已关闭手机手柄」，再停服务、断手机、立刻释放端口，
     * URL 与 token 一并作废，旧二维码同时失效。
     */
    private void setPhonePadService(boolean on) {
        phonePadServiceOn = on;
        prefs.edit().putBoolean("phone_pad_service_on", on).apply();
        if (on) {
            openPhonePad();
            return;
        }
        closePhonePad();
    }

    /*
     * v0.3.0.5：浮层只做展示（二维码 / 状态），起服务交给开关。
     * 所有耗时动作（端口绑定、IP 探测、token、二维码编码）都在后台线程。
     */
    private void openPhonePad() {
        phonePadDialog.open();
        if (phonePadServer != null) {
            GameMetadata meta = GameCatalog.meta(screen);
            phonePadServer.setGameId(meta == null ? "" : meta.name);
            phonePadServer.setPadStyle(padShown() ? "joystick" : "dpad");
            /* v0.3.0.2：先给占位再交给后台起服务——端口绑定、IP 探测、token 发放、
             * 二维码编码一律不在 UI 线程做，点开即有反馈且按键始终可响应。
             * v0.3.0.4：已有地址且矩阵还在缓存里就直接复用，不重新生成 token。
             * v0.3.0.5：开关开着时二维码长期有效，只有 IP 变化或服务重启才换码。 */
            if (!phonePadDialog.hasCode()) phonePadDialog.setPreparing();
            phonePadServer.requestStart();
        }
        invalidate();
    }

    /**
     * v0.3.0.5：只隐藏浮层，服务与连接都保持。
     *
     * <p>收起浮层只是把画面收回来，不碰服务、不碰 token，手机继续当手柄；
     * 需要真正断开只有一条路——去设置页把「手机手柄」开关关掉。
     */
    private void hidePhonePad() {
        phonePadDialog.close();
        phonePadAxisX = 0f;
        phonePadAxisY = 0f;
        navigationDirection = -1;
        gamepadInput.setLeftAxis(0f, 0f);
        invalidate();
    }

    /**
     * v0.3.0.5：关闭开关的收尾——停服务 + 收浮层 + 清摇杆状态。
     *
     * <p>{@link PhonePadServer#requestStop()} 会先给手机发「电视已关闭手机手柄」
     * 的 bye 文本帧与 WebSocket close 帧，再关连接、立刻释放 8765 端口，
     * 全程不在 UI 线程做阻塞动作。
     */
    private void closePhonePad() {
        phonePadDialog.close();
        phonePadAxisX = 0f;
        phonePadAxisY = 0f;
        navigationDirection = -1;
        gamepadInput.setLeftAxis(0f, 0f);
        if (phonePadServer != null) phonePadServer.requestStop();
        invalidate();
    }

    /** 端口占用 / 起服务失败后的重试入口：开关开着且报错时才允许刷新。 */
    private void retryPhonePad() {
        if (phonePadServer == null) return;
        phonePadDialog.setPreparing();
        phonePadServer.requestRefresh();
        invalidate();
    }

    /**
     * v0.3.0.5：浮层只吃遥控器 / 键盘的按键，且只有一个动作——返回键收起浮层（连接保持）。
     *
     * <p>0.3.0.4 的「断开手柄」按钮、方向键聚焦、OK 确认断开已全部拆除：
     * 浮层不再有可操作项，也不消费手机手柄的任何按键（手机事件在 {@link #onKeyDown} 就已分流）。
     */
    private boolean handlePhonePadOverlayKey(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            /* v0.3.0.3：按下就关，不等抬手，避免长按 / 丢 up 造成"返回键失效"。
               步骤 2：收起动作交给 PhonePadDialogFocus.back（InputRouter 的 BACK 动词）。 */
            int action = event == null ? KeyEvent.ACTION_DOWN : event.getAction();
            if (action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_UP) {
                if (!routeKeyToken(keyCode, event, phonePadFocus)) hidePhonePad();
            }
            return true;
        }
        return true;
    }

    /** 浮层吃掉的触摸：单纯拦一层，不提供任何操作入口（断开只能走设置页开关）。 */
    private boolean phonePadBackPressed;
    private boolean handlePhonePadTouch(MotionEvent event) {
        if(event!=null&&!tv.wanban.arcade.BuildConfig.LEGACY_HALL){
            float x=surface.space.x(event.getX()),y=surface.space.y(event.getY());
            if(event.getActionMasked()==MotionEvent.ACTION_DOWN)phonePadBackPressed=phonePadDialog.hitBack(x,y);
            if(event.getActionMasked()==MotionEvent.ACTION_MOVE&&!phonePadDialog.hitBack(x,y))phonePadBackPressed=false;
            if(event.getActionMasked()==MotionEvent.ACTION_UP){if(phonePadBackPressed&&phonePadDialog.hitBack(x,y))hidePhonePad();phonePadBackPressed=false;}
            if(event.getActionMasked()==MotionEvent.ACTION_CANCEL)phonePadBackPressed=false;
        }
        if (event != null && event.getActionMasked() == MotionEvent.ACTION_CANCEL) inputRouter.reset();
        return true;
    }

    /** 设置页「手机手柄」行右侧状态：关时为「关」，开时给 未连接 / 等待扫码 / 已连接 · 1P。 */
    private String phonePadSettingStatus() {
        PhonePadLink link = phonePadServer == null ? null : phonePadServer.link();
        if (link == null) return SettingsPage.PHONE_PAD_IDLE;
        return link.shortStatus(SystemClock.uptimeMillis());
    }

    /* v0.4.2：设置模块的取值与开关入口，只给 SettingsScreen 用，避免各处直接摸字段。 */
    public boolean settingsSoundOn() { return soundOn; }
    public boolean settingsKeyDebugOn() { return keyDebugOn(); }
    public boolean settingsPadStick() { return virtualPad.mode() == VirtualPadInput.MODE_JOYSTICK; }
    public boolean settingsPhonePadOn() { return phonePadServiceOn; }
    public String settingsPhonePadStatus() { return phonePadSettingStatus(); }
    public String settingsAcceleratorText() { return library.acceleratorLine(); }
    public String settingsAcceleratorOptionText() { return library.acceleratorOptionText(); }

    public void settingsToggleSound() { setGameSound(!currentSoundOn()); }
    public void settingsToggleKeyDebug() {
        prefs.edit().putBoolean("key_debug", !keyDebugOn()).apply();
        syncPadState();
        invalidate();
    }
    public void settingsTogglePadStick() { cyclePadStyleFromSettings(); }
    public void settingsTogglePhonePad() { setPhonePadService(!phonePadServiceOn); }

    /** 设置页「通用手机入口」弹窗的「进入手柄」：保留会话直接打开手机手柄开关并显示配对浮层。 */
    public void settingsEnterHandheld() {
        hubQrWanted = false;
        hubQrSink = null;
        hubQrPushedUrl = "";
        hubQrPushedCode = null;
        phonePadServiceOn = true;
        prefs.edit().putBoolean("phone_pad_service_on", true).apply();
        if (phonePadServer != null && phonePadServer.link().connected()) {
            /* 手机已从通用入口连上：直接进手柄态，不再弹旧二维码浮层 */
            phonePadDialog.close();
            invalidate();
        } else {
            openPhonePad();
        }
    }
    public void settingsToggleAccelerator() { library.toggleAccelerator(); invalidate(); }
    public void drawSettingsTopBar(Canvas c) { drawTopBar(c); }

    /** 供 SettingsScreen「市场源管理」读取与大厅同一份 sources.json 解析结果。 */
    public MarketSources marketSourcesRegistry() {
        if (marketSources == null) marketSources = MarketSources.load(getContext());
        else ensureSourcesFresh();
        return marketSources;
    }

    /** 供 SettingsScreen 源行点击「查看 / 刷新」跳到市场并切到对应源。 */
    public void settingsOpenMarketSource(String sourceId) {
        hall.setTab(HallModel.TAB_MARKET);
        hall.setTabFocused(false);
        applyMarketSource(sourceId);
        hallRefresh();
        scrollToSelected();
        invalidate();
    }
}
