package tv.wanban.core.hall;

import static tv.wanban.core.ui.UiTokens.*;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Build;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.hardware.input.InputManager;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.Random;
import tv.wanban.arcade.MainActivity;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GamePalette;
import tv.wanban.sdk.InputActions;
import tv.wanban.sdk.InputEvent;
import tv.wanban.sdk.InputSpec;
import tv.wanban.core.input.ArcadeInput;
import tv.wanban.core.input.DeviceProfile;
import tv.wanban.core.input.FocusModel;
import tv.wanban.core.input.GamepadInput;
import tv.wanban.core.input.InputRouter;
import tv.wanban.core.input.Keymap;
import tv.wanban.core.input.VirtualPadInput;
import tv.wanban.core.input.KeyDiagnostics;
import tv.wanban.core.input.TvPadPolicy;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.core.ui.GameViewport;
import tv.wanban.core.ui.BackLayerStack;
import tv.wanban.core.settings.SettingsScreen;
import tv.wanban.core.settings.SettingsPage;
import tv.wanban.service.nes.NesGameModule;
import tv.wanban.service.rom.RomLibrary;
import tv.wanban.service.apps.AppLibrary;
import tv.wanban.service.apps.DexRuntime;
import tv.wanban.service.web.WebGameModule;
import tv.wanban.service.pad.PhonePadServer;
import tv.wanban.service.pad.PhonePadLink;
import tv.wanban.service.pad.PhonePadDialog;
import tv.wanban.service.pad.QrCode;
import tv.wanban.service.update.GitHubUpdater;
import tv.wanban.service.update.UpdateCenter;
import tv.wanban.apps.builtin.RemoteMiniGames;
import tv.wanban.apps.builtin.SnakeTurnBuffer;

/** A compact, dependency-free TV arcade screen and first two games. */
public final class ArcadeView extends View {
    private final java.text.SimpleDateFormat clockFormat=new java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault());
    private String clockText="";
    private long clockMinute=-1;
    private static final int MENU = 0, SNAKE = 1, TANKS = 2;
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
    private final Random random = new Random();
    private final GamepadInput gamepadInput = new GamepadInput();
    private final RemoteMiniGames remoteGames = new RemoteMiniGames();
    private int screen = MENU, selected = 0, highScore;

    // Startup self-check banner: empty when every card matches the game it launches.
    private String hallWarning = "";

    /* v0.2.6.8（1220 反馈 2）：设置页「检查更新」的后台查询器，同一时刻只跑一次。 */
    private final GitHubUpdater updater = new GitHubUpdater();
    /* v0.4.2：设置模块（设置首页 + 版本与更新页）自绘与遥控器导航。 */
    private SettingsScreen settingsScreen;

    // Hall scroll: the card list is taller than one screen, so it scrolls vertically.
    private static final float MENU_BOTTOM = CONTENT_BOTTOM,
            MENU_DRAG_SLOP = 22f * BOARD_TO_DESIGN;

    /*
     * v4（C 板）：大厅排版全部按画板坐标换算。页面标题 (128,104)、副标题 (128,152)，
     * 卡片区从 SECTION_HEAD_GAP 之上开始。
     *
     * v0.2.6.4（1220 反馈 3）：顶部导航不再固定在画布上，而是跟着内容一起滚，
     * 所以「标题 / 副标题 / 卡片」整块下移一个 TOPBAR_H，避免导航压住大标题。
     */
    private static final float PAGE_TITLE_Y = TOPBAR_H + 120f * BOARD_TO_DESIGN;
    private static final float PAGE_SUB_Y = TOPBAR_H + 168f * BOARD_TO_DESIGN;
    private static final float PAGE_TITLE_SIZE = 56f * BOARD_TO_DESIGN;
    private static final float PAGE_SUB_SIZE = 26f * BOARD_TO_DESIGN;
    private static final float NAV_TEXT_SIZE = 32f * BOARD_TO_DESIGN;
    private static final float BRAND_TEXT_SIZE = 34f * BOARD_TO_DESIGN;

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
    private boolean menuDragging;
    private final GameViewport viewport = new GameViewport();
    private final ArcadeInput input = new ArcadeInput();
    private long repeatAt;
    private int repeatAction = -1, pointerDownScreen = -1, pointerDownCard = -1;
    private String repeatToken;
    /* v0.2.5.1: 按下时命中的 Tab 序号，抬起时要求同一个 Tab 才算一次点击。 */
    private int pointerDownTab = -1;
    private boolean pointerDown;
    private long lastMove;
    private boolean paused, over, tankWon;
    private int tankLevel=1;

    // A2: one pause panel shared by every game. B1-B4: phone-only virtual buttons.
    private final PauseDialog pauseDialog = new PauseDialog();
    private final VirtualPadInput virtualPad = new VirtualPadInput();
    private final VirtualPadInput.Sink virtualSink = new VirtualPadInput.Sink() {
        @Override public void onVirtualKey(int keyCode, boolean down) { injectVirtualKey(keyCode, down); }
    };
    private int padScreen = -2;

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
                    /* v0.3.0.6：手机一连上就把二维码浮层收掉，不挡电视画面；
                     * 只收浮层，服务、token、连接全部保持。 */
                    if (linked && phonePadDialog.visible()) hidePhonePad();
                }
            });
        }
        @Override public void onPhonePadControl(final String action) {
            post(new Runnable() { @Override public void run() { handlePhonePadControl(action); } });
        }
    };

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
    private final DexRuntime dexRuntime;
    /* v0.2.5.1: 大厅三 Tab 的纯逻辑（Tab/焦点/收藏/命中），绘制与按键只做转发。 */
    private final HallModel hall;
    /* v0.2.5.1: 市场卡片的下载介绍卡（未下载/下载中/就绪/失败 四态）。 */
    private final DownloadIntroCard intro = new DownloadIntroCard();
    /* v0.2.5.2: 大厅菜单键呼出的卡片详情（收藏/取消收藏 · 进入游戏 · 移除游戏）。 */
    private final GameCardMenu cardMenu = new GameCardMenu();
    /* v0.4.0.4（交互协议步骤 2 试点）：卡片详情弹窗走 FocusModel + InputRouter。 */
    private final InputRouter inputRouter = new InputRouter();
    private final GameCardMenuFocus cardMenuFocus = new GameCardMenuFocus(cardMenu, new GameCardMenuFocus.Host() {
        @Override public void activateResult(int result, int gameId) { applyCardMenuResult(result, gameId); }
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

    // Snake state
    private final ArrayList<Integer> snake = new ArrayList<>();
    private final SnakeTurnBuffer snakeTurns = new SnakeTurnBuffer();
    private int direction = 1, food, snakeScore;
    private int navigationDirection = -1;

    // Tank state; all coordinates use the 1280x720 design space.
    private float playerX = 250, playerY = 360, playerAngle;
    private long lastTankStep;
    private final ArrayList<Bullet> bullets = new ArrayList<>();
    private final ArrayList<Enemy> enemies = new ArrayList<>();

    public ArcadeView(Context context) {
        super(context);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        prefs = context.getSharedPreferences("wanban_local", Context.MODE_PRIVATE);
        highScore = prefs.getInt("snake_best", 0);
        remoteGames.setPreferences(prefs);
        nes = new NesGameModule(context);
        library = RomLibrary.load(context);
        library.setTarget(this);
        /* 阶段 2：wanban-apps 渠道小应用（DEX）与 FC 源共用同一套市场/卡片/下载状态机。 */
        appLibrary = AppLibrary.load(context);
        appLibrary.setTarget(this);
        dexRuntime = new DexRuntime(context);
        dexRuntime.setListener(new DexRuntime.Listener() {
            @Override public void onAppFailure(int slot, String message) {
                hallWarning = message;
                if (screen == slot) {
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
        /* 大厅页 FocusModel 依赖 hall 实例，放在字段声明处会触发未初始化前向引用，故在构造器内装配。 */
        hallFocus = new HallFocusModel(hall, new HallFocusModel.Host() {
            @Override public int tabAt(float x, float y) { return hallTabAt(x, y); }
            @Override public int cardAt(float x, float y) { return cardAtHall(x, y); }
            @Override public void activateTab(int tab) { selectHallTab(tab); }
            @Override public void activateCard(int card) { activateHallCard(card); }
            @Override public boolean scrollBy(float dy) { return scrollMenu(dy); }
            @Override public void changed() { selected = hall.cardIndex(); invalidate(); }
        });
        /* v0.2.5.6（1219 反馈 2）：全新安装默认静音。
         * getBoolean 只在没落盘过时取默认值，老配置一律保持原样，不被这次改动覆盖。 */
        soundOn = prefs.getBoolean("sound_on", false);
        /* v0.2.6.4：电视版虚拟按键已删除，只保留手机虚拟键的显隐与按键样式。 */
        phonePadOn = prefs.getBoolean("phone_pad_on", prefs.getBoolean("pad_on", true));
        virtualPad.setMode(prefs.getInt("pad_mode", VirtualPadInput.MODE_DPAD));
        nes.setSound(soundOn);
        hallRefresh();
        virtualPad.setEnabled(VirtualPadInput.shouldActivate(context));
        television = !VirtualPadInput.shouldActivate(context);
        gamepadPresent = hasPhysicalGamepad();
        hallWarning = runHallSelfCheck(context);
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
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas raw) {
        super.onDraw(raw);
        viewport.resize(getWidth(), getHeight());
        raw.save();
        raw.translate(viewport.left, viewport.top);
        raw.scale(viewport.scale, viewport.scale);
        raw.drawColor(BACKGROUND);
        long now = SystemClock.uptimeMillis();
        remoteGames.setMovement(stronger(input.x(), gamepadInput.movementX()), stronger(input.y(), gamepadInput.movementY()));
        if (screen == SNAKE) drawSnake(raw, now);
        else if (screen == TANKS) drawTanks(raw, now);
        else if (NesGameModule.isNes(screen)) {
            /* v0.2.5.7（修法B）：手柄摇杆每帧采样一次电平，推住就一直是这个方向。 */
            nes.setAxes(NesGameModule.axesBits(gamepadInput.movementX(),gamepadInput.movementY()));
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
        else if (dexRuntime.isApp(screen)) dexRuntime.draw(raw, screen, now);
        else if (screen >= RemoteMiniGames.TETRIS) remoteGames.draw(raw, screen, now);
        else {
            drawMenu(raw);
            if (intro.visible()) drawIntroCard(raw);
            /* v0.2.5.2: 大厅卡片详情的覆盖层，画在介绍卡之后。 */
            if (cardMenu.visible()) drawCardMenu(raw);
        }
        if (screen != MENU && GameCatalog.mouse(screen)) drawMouseButtons(raw);
        if (screen != padScreen) {
            padScreen = screen; virtualPad.configure(screen);
            gamepadPresent = hasPhysicalGamepad();
            syncPadState();
        }
        /* v0.2.5.6（1219 反馈 1）：菜单键的 START 由这里按时自动抬手，与按住时长无关。 */
        tickMenuTap(SystemClock.uptimeMillis());
        /* v0.2.5.4: 长按 500ms 的统一计时 —— START 呼出暂停面板、卡片呼出详情。 */
        hookKeyHold();
        if (!pauseDialog.visible()) {
            /* v0.2.6.4：电视版虚拟按键已删除，只剩手机九键虚拟键。 */
            if (phonePadVisible()) virtualPad.draw(raw, false);
        }
        /* v0.3.0.6：手机按暂停 -> 电视开面板；电视侧把面板关掉（继续 / 重开 / 回大厅）
         * 就回一条 pause_closed，手机那张本地暂停卡片跟着收起。 */
        if (phonePadPauseHeld && !pauseDialog.visible()) {
            phonePadPauseHeld = false;
            if (phonePadServer != null) phonePadServer.sendControl("pause_closed");
        }
        pauseDialog.draw(raw);
        hallExit.draw(raw);
        /* v0.3.0.2：手机手柄浮层此前只改 visible 却没有绘制，导致"点了没反应、界面像卡死"。
         * 现在固定画在最上层，任何入口点开都立即可见。 */
        phonePadDialog.draw(raw, phonePadServer, SystemClock.uptimeMillis());
        raw.restore();
        postInvalidateDelayed(32);
    }

    private void drawMenu(Canvas c) {
        hallRefresh();
        menuScroll = Math.max(0f, Math.min(menuLimit(), menuScroll));
        int stack = c.save();
        c.clipRect(0f, menuTop(), W, MENU_BOTTOM);
        c.translate(0f, -menuScroll);
        /* v0.2.6.4（1220 反馈 3）：顶栏画在滚动内容里，往下翻时跟着一起往上滚走，不再常驻置顶。 */
        drawTopBar(c);
        if (hall.tab() == HallModel.TAB_SETTINGS) {
            /* v0.4.2：设置模块按设计稿自绘页头、左导航与行列表，不再复用大厅页头。 */
            drawSettingsRows(c);
            c.restoreToCount(stack);
            syncIntroCard();
            if (!hallWarning.isEmpty()) drawMenuFooter(c);
            return;
        }
        drawPageHead(c);
        if (hall.tab() == HallModel.TAB_MINE) drawSections(c);
        else drawMarketGrid(c);
        c.restoreToCount(stack);
        /* v0.2.6.6（1220 反馈 2）：不再画右侧滚动条，滚动只靠方向键与拖动。 */
        /* v0.2.5.2: 下载在后台跑完也要把介绍卡/卡片状态拉齐，不能停在「下载中」。 */
        syncIntroCard();
    }

    /**
     * v4（C 板）：顶部 88px 横向导航。
     *
     * <p>品牌字 + 三项一级入口 + 右上时钟；选中项白字 + 48×3 主色下划线，
     * 焦点用中性浮起底托住，不再整块主色实心，与 v4 语言一致。
     *
     * <p>v0.2.6.4（1220 反馈 3）：左侧 logo 方块整体去掉，品牌字贴左边距；
     * 三项 tab 改成按字宽顺排，不再靠固定左线挤成一堆。
     */
    private void drawTopBar(Canvas c) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(TOPBAR_BG);
        c.drawRect(0f, 0f, W, TOPBAR_H, p);
        p.setColor(TOPBAR_LINE);
        c.drawRect(0f, TOPBAR_H - TOPBAR_LINE_H, W, TOPBAR_H, p);
        text(c, "玩伴 TV", TOPBAR_BRAND_X, TOPBAR_TEXT_Y, BRAND_TEXT_SIZE, TEXT_PRIMARY, true);
        float pad = TOPBAR_HIT_PAD;
        for (int i = 0; i < HallModel.TAB_COUNT; i++) {
            float left = navItemLeft(i), w = navItemWidth(i);
            boolean on = hall.tab() == i, focused = on && hall.tabFocused();
            if (focused) {
                /*
                 * v0.2.6.7（B）：焦点落到 tab 时必须有明确焦点框。
                 * 以前只铺 FOCUS_SURFACE(#1F2531) 底托，在 TOPBAR_BG(#0D1017) 上几乎和选中态分不出来，
                 * 用户看不出焦点已经到了 tab。现在改为「比 SURFACE_ELEVATED 更亮的填充 + 主色描边」。
                 */
                float focusLeft = left - pad, focusTop = TOPBAR_TEXT_Y - NAV_TEXT_SIZE;
                float focusRight = left + w + pad, focusBottom = TOPBAR_TEXT_Y + pad * 0.6f;
                p.setStyle(Paint.Style.FILL);
                p.setColor(TOPBAR_TAB_FOCUS_FILL);
                c.drawRoundRect(focusLeft, focusTop, focusRight, focusBottom,
                        RADIUS_CARD, RADIUS_CARD, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(TOPBAR_TAB_FOCUS_STROKE);
                p.setColor(PRIMARY);
                c.drawRoundRect(focusLeft, focusTop, focusRight, focusBottom,
                        RADIUS_CARD, RADIUS_CARD, p);
                p.setStyle(Paint.Style.FILL);
            }
            text(c, HallModel.title(i), left, TOPBAR_TEXT_Y, NAV_TEXT_SIZE,
                    on ? TEXT_PRIMARY : TEXT_SECONDARY, on);
            if (on) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(PRIMARY);
                float ux = left + (w - TOPBAR_UNDERLINE_W) / 2f;
                c.drawRoundRect(ux, TOPBAR_UNDERLINE_Y, ux + TOPBAR_UNDERLINE_W,
                        TOPBAR_UNDERLINE_Y + TOPBAR_UNDERLINE_H,
                        TOPBAR_UNDERLINE_H, TOPBAR_UNDERLINE_H, p);
            }
        }
        drawClock(c, TOPBAR_CLOCK_RIGHT, TOPBAR_TEXT_Y);
    }

    /** 导航项按实际文字量取宽，避免三项等宽时视觉间距不均。 */
    private float navItemWidth(int tab) {
        p.setTextSize(NAV_TEXT_SIZE);
        p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        return p.measureText(HallModel.title(tab));
    }

    /**
     * 导航项左线：v0.2.6.4（1220 反馈 3）按「首项左线 + 前面每项实测字宽 + 固定间距」顺排，
     * 避免固定坐标把中文标题挤在一起。
     */
    private float navItemLeft(int tab) {
        int index = Math.max(0, Math.min(HallModel.TAB_COUNT - 1, tab));
        float x = TOPBAR_NAV_X;
        for (int i = 0; i < index; i++) x += navItemWidth(i) + TOPBAR_NAV_GAP;
        return x;
    }

    /**
     * 顶部导航命中：项宽度按实际文字量算，左右各留 TOPBAR_HIT_PAD；没命中返回 -1。
     *
     * <p>v0.2.6.4（1220 反馈 3）：顶栏已经跟着内容滚动，命中判定要把 menuScroll 加回去，
     * 否则滚下去以后点到的是看不见的旧位置。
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

    /** 页面标题 + 副标题：设置页不画副标题，其余页面按规格给计数文案。 */
    private void drawPageHead(Canvas c) {
        int tab = hall.tab();
        text(c, HallModel.title(tab), CONTENT_LEFT, PAGE_TITLE_Y, PAGE_TITLE_SIZE, TEXT_PRIMARY, true);
        String sub = pageSubtitle(tab);
        if (!sub.isEmpty()) text(c, sub, CONTENT_LEFT, PAGE_SUB_Y, PAGE_SUB_SIZE, TEXT_SECONDARY, false);
    }

    private String pageSubtitle(int tab) {
        if (tab == HallModel.TAB_SETTINGS) return "";
        if (tab == HallModel.TAB_MARKET)
            return "共 " + hall.ids().length + " 款游戏 · 下载后进入「我的游戏」";
        int total = hall.ids().length, fav = hall.favoriteCount();
        return "共 " + total + " 款游戏 · 收藏 " + fav + " 款 · 其余 " + (total - fav) + " 款";
    }

    /* v0.2.6.4: 左侧竖排 rail 已被顶部横向导航取代，相关绘制整体移除。 */

    /* v0.2.5.3: 网页游戏没有 ROM，卡片第二行写它们自己的操作方式。 */
    private String cardSubtitle(int gameId) {
        if (WebGameModule.isWeb(gameId)) return WebGameModule.cardText(gameId);
        if (dexRuntime.isApp(gameId)) return appLibrary.cardText(gameId);
        return library.cardText(gameId);
    }

    /**
     * v4（C 板）：「我的游戏」页 —— 「收藏」置顶 + 「全部」两区，两区标题右侧都带数量。
     * 收藏为空时整区不画，「全部」区直接上移到卡片区顶部。
     */
    private void drawSections(Canvas c) {
        int[] ids = hall.ids();
        if (ids.length == 0) {
            text(c, "这一栏还是空的：到「市场」按 OK 下载游戏",
                    CONTENT_LEFT, GameCatalog.CARD_TOP + 12f, TYPE_BODY, TEXT_SECONDARY, false);
            return;
        }
        int fav = hall.favoriteCount();
        if (fav > 0) {
            drawSectionHead(c, HallModel.SECTION_FAVORITE, fav, "款 · 置顶显示");
            for (int i = 0; i < fav; i++) drawHallCard(c, i, ids[i]);
        }
        drawSectionHead(c, HallModel.SECTION_ALL, ids.length - fav, "款 · 除收藏外");
        for (int i = fav; i < ids.length; i++) drawHallCard(c, i, ids[i]);
    }

    /** v4：市场页保持单一网格，不分收藏/全部。 */
    private void drawMarketGrid(Canvas c) {
        int[] ids = hall.ids();
        if (ids.length == 0) {
            text(c, "市场还没有可下载的游戏",
                    CONTENT_LEFT, GameCatalog.CARD_TOP + 12f, TYPE_BODY, TEXT_SECONDARY, false);
            return;
        }
        for (int i = 0; i < ids.length; i++) drawHallCard(c, i, ids[i]);
    }

    /** 分区标题 + 右侧数量：标题基线由 HallModel 给出，数量比标题低 4 画板 px。 */
    private void drawSectionHead(Canvas c, int section, int count, String suffix) {
        float y = hall.sectionHeaderY(section);
        String title = HallModel.sectionTitle(section);
        text(c, title, CONTENT_LEFT, y, GameCatalog.SECTION_TITLE_SIZE, TEXT_PRIMARY, true);
        p.setTextSize(GameCatalog.SECTION_TITLE_SIZE);
        p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        float x = CONTENT_LEFT + p.measureText(title) + 14f;
        text(c, count + " " + suffix, x, y + HallModel.SECTION_COUNT_DY,
                GameCatalog.SECTION_COUNT_SIZE, TEXT_SECONDARY, false);
    }

    /**
     * v4 卡片：322×253、圆角 18；封面 306×172 内缩 8，左上分类角标，右下角叠支持方式图标组。
     * 无真封面时按游戏名哈希取占位底色并居中写完整游戏名，不显示单字占位。
     */
    private void drawHallCard(Canvas c, int index, int gameId) {
        GameMetadata meta = metaOf(gameId);
        if (meta == null) return;
        String name = meta.name == null ? "" : meta.name;
        boolean focus = !hall.tabFocused() && hall.cardIndex() == index;
        float x = hall.cardX(index), y = hall.cardY(index) - (focus ? FOCUS_LIFT : 0f);
        float w = GameCatalog.CARD_W, h = GameCatalog.CARD_H;
        card(c, x, y, w, h, focus);
        float cx = x + GameCatalog.CARD_PAD, cy = y + GameCatalog.CARD_PAD;
        float cw = GameCatalog.COVER_W, ch = GameCatalog.COVER_H;
        int base = placeholderColor(name);
        /* v0.4.0：有真封面的应用优先画图，没有才退回"占位底色 + 水印名"（当前四款网页应用都走占位）。 */
        android.graphics.Bitmap cover = coverBitmap(WebGameModule.coverAsset(gameId));
        if (cover != null) {
            drawBitmapInRoundRect(c, cover, cx, cy, cw, ch, GameCatalog.COVER_RADIUS, true);
        } else {
            p.setStyle(Paint.Style.FILL);
            p.setColor(base);
            c.drawRoundRect(cx, cy, cx + cw, cy + ch,
                    GameCatalog.COVER_RADIUS, GameCatalog.COVER_RADIUS, p);
            drawCoverName(c, name, cx, cy, liftColor(base));
        }
        /* 封面 8% 黑蒙层：保证角标与水印名压在封面上仍然读得清。 */
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x14000000);
        c.drawRoundRect(cx, cy, cx + cw, cy + ch,
                GameCatalog.COVER_RADIUS, GameCatalog.COVER_RADIUS, p);
        /* 右上角小图标（512×512 素材），与左上分类角标对称。 */
        android.graphics.Bitmap icon = coverBitmap(WebGameModule.iconAsset(gameId));
        if (icon != null) {
            float iconSize = CARD_ICON_SIZE;
            drawBitmapInRoundRect(c, icon,
                    cx + cw - GameCatalog.DEVICE_INSET - iconSize, cy + GameCatalog.DEVICE_INSET,
                    iconSize, iconSize, iconSize * 0.24f, false);
        }
        drawBadge(c, gameId, x + GameCatalog.BADGE_X, y + GameCatalog.BADGE_Y);
        drawSupportIcons(c, meta.devices,
                cx + cw - GameCatalog.DEVICE_INSET, cy + ch - GameCatalog.DEVICE_INSET);
        float textW = w - GameCatalog.CARD_NAME_X * 2f;
        text(c, fitText(name, GameCatalog.CARD_NAME_SIZE, textW),
                x + GameCatalog.CARD_NAME_X, y + GameCatalog.CARD_NAME_Y,
                GameCatalog.CARD_NAME_SIZE, TEXT_PRIMARY, focus);
        text(c, fitText(cardSubtitle(gameId), GameCatalog.CARD_META_SIZE, textW),
                x + GameCatalog.CARD_NAME_X, y + GameCatalog.CARD_META_Y,
                GameCatalog.CARD_META_SIZE, TEXT_MUTED, false);
    }

    /**
     * v0.3.0.11：把位图按圆角矩形裁切后画到指定位置。
     *
     * @param crop true = 居中裁切（封面 1280×720 与 306×172 同比例，实际不会被裁）；
     *             false = 直接缩放铺满（图标 512×512 的正方形）。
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
        /* Canvas 只有 drawBitmap(Bitmap, Rect, Rect, Paint) 这一个戴 src/dst 的重载，
           RectF 版本会编译不过，所以这里统一转成整数 Rect。 */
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

    /** 读 assets 里的封面/图标并按路径缓存；资源缺失或解码失败时静默退回占位绘制。 */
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

    /** 封面内水印名：居中写完整游戏名，宽度不够时先缩字号再截断。 */
    private void drawCoverName(Canvas c, String name, float cx, float cy, int color) {
        if (name.length() == 0) return;
        float maxW = GameCatalog.COVER_W - 24f;
        float size = GameCatalog.COVER_NAME_SIZE;
        String shown = fitText(name, size, maxW);
        /* 长名字优先缩字号，最低退到 70% 再截断。 */
        while (shown.endsWith("…") && size > GameCatalog.COVER_NAME_SIZE * 0.7f) {
            size -= 2f;
            shown = fitText(name, size, maxW);
        }
        p.setTextSize(size);
        p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);
        c.drawText(shown, cx + (GameCatalog.COVER_W - p.measureText(shown)) / 2f,
                cy + GameCatalog.COVER_NAME_Y, p);
    }

    /** 按可用宽度截断并追加省略号；只做度量，不改变调用方的绘制状态。 */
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

    /** 无封面占位底色：按游戏名哈希取四档深色，同一款游戏每次一致。 */
    private int placeholderColor(String name) {
        int[] palette = {0xFF232A3C, 0xFF2A2440, 0xFF33281C, 0xFF1C3138};
        int hash = name == null ? 0 : Math.abs(name.hashCode());
        return palette[hash % palette.length];
    }

    /** 占位底色提亮 60，作为水印名字色，保证在深底上可读。 */
    private int liftColor(int color) {
        int r = Math.min(0xFF, ((color >> 16) & 0xFF) + 60);
        int g = Math.min(0xFF, ((color >> 8) & 0xFF) + 60);
        int b = Math.min(0xFF, (color & 0xFF) + 60);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** 分类角标：内置/FC 用主色、网页用成功绿、NES 与棋牌用强调橙，20% 同色底 + 同色字。 */
    private void drawBadge(Canvas c, int gameId, float x, float y) {
        int ink = badgeColor(HallModel.badgeKind(gameId));
        float textSize = Math.min(GameCatalog.BADGE_TEXT, GameCatalog.BADGE_H * 0.8f);
        p.setStyle(Paint.Style.FILL);
        p.setColor((ink & 0x00FFFFFF) | 0x33000000);
        c.drawRoundRect(x, y, x + GameCatalog.BADGE_W, y + GameCatalog.BADGE_H,
                GameCatalog.BADGE_H / 2f, GameCatalog.BADGE_H / 2f, p);
        textCenter(c, HallModel.badgeText(gameId), x + GameCatalog.BADGE_W / 2f,
                y + GameCatalog.BADGE_H / 2f + textSize * 0.36f, textSize, ink, true);
    }

    private int badgeColor(int kind) {
        if (kind == HallModel.KIND_BOARD) return PRIMARY;
        if (kind == HallModel.KIND_WEB || kind == HallModel.KIND_APP) return SUCCESS;
        return ACCENT;
    }

    /**
     * v4 支持方式图标组：顺序固定 遥控器 / 手柄 / 键盘 / 鼠标，每枚 32×32、间距 6，
     * 右对齐到封面右下角内缩 DEVICE_INSET。
     *
     * <p>v0.2.6.4（1220 反馈 2）：只画亮起来的那几枚，没支持的图标不再画灰态占位，
     * 于是某款游戏只支持遥控器时右下角就只有一枚遥控器图标。
     */
    private void drawSupportIcons(Canvas c, int mask, float right, float bottom) {
        int[] kinds = {GameCatalog.REMOTE, GameCatalog.GAMEPAD,
                GameCatalog.KEYBOARD, GameCatalog.MOUSE};
        float icon = GameCatalog.DEVICE_ICON, gap = GameCatalog.DEVICE_GAP;
        int lit = 0;
        for (int i = 0; i < kinds.length; i++) {
            if ((mask & kinds[i]) != 0) lit++;
        }
        if (lit == 0) return;
        float left = right - (lit * icon + (lit - 1) * gap);
        float top = bottom - icon;
        int slot = 0;
        for (int i = 0; i < kinds.length; i++) {
            if ((mask & kinds[i]) == 0) continue;
            drawSupportIcon(c, kinds[i], left + slot * (icon + gap), top, icon, true);
            slot++;
        }
    }

    /** 单枚支持方式图标：支持态主色 13% 填充 + 主色描边，不支持态深底 + 描边 + 灰色图形。 */
    private void drawSupportIcon(Canvas c, int kind, float x, float y, float size, boolean on) {
        float radius = size * 0.28f, u = size / 32f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(on ? ((PRIMARY & 0x00FFFFFF) | 0x22000000) : 0xFF1A1F29);
        c.drawRoundRect(x, y, x + size, y + size, radius, radius, p);
        float cx = x + size / 2f, cy = y + size / 2f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, 2f * u));
        p.setColor(on ? PRIMARY : 0xFF5F6A7D);
        if (kind == GameCatalog.REMOTE) {
            c.drawRoundRect(cx - 4 * u, cy - 8 * u, cx + 4 * u, cy + 8 * u, 3 * u, 3 * u, p);
            c.drawCircle(cx, cy - 4 * u, 1.4f * u, p);
        } else if (kind == GameCatalog.GAMEPAD) {
            c.drawRoundRect(cx - 9 * u, cy - 4 * u, cx + 9 * u, cy + 7 * u, 5 * u, 5 * u, p);
            c.drawLine(cx - 5 * u, cy + 1 * u, cx - 1 * u, cy + 1 * u, p);
            c.drawLine(cx - 3 * u, cy - 1 * u, cx - 3 * u, cy + 3 * u, p);
            c.drawCircle(cx + 5 * u, cy + 1 * u, 1.4f * u, p);
        } else if (kind == GameCatalog.KEYBOARD) {
            c.drawRoundRect(cx - 9 * u, cy - 5 * u, cx + 9 * u, cy + 5 * u, 2f * u, 2f * u, p);
            c.drawLine(cx - 5 * u, cy, cx + 5 * u, cy, p);
        } else {
            c.drawRoundRect(cx - 5 * u, cy - 8 * u, cx + 5 * u, cy + 8 * u, 5 * u, 5 * u, p);
            c.drawLine(cx, cy - 6 * u, cx, cy - 1 * u, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    /* v0.2.6.4: 旧横排卡片（图标块 + 两行字 + 设备文字）已由 drawHallCard 的分区网格取代。 */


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

    private void drawMenuFooter(Canvas c) {
        /* v0.3.0: 底栏两行都按 Caption（16sp / 32px，规范下限），不再出现 16px 字。 */
        text(c, library.acceleratorLine(), CONTENT_LEFT, 676f, TYPE_CAPTION, SUCCESS, false);
        String busyLine = library.downloadLine();
        if (!busyLine.isEmpty()) text(c, busyLine, 720f, 676f, TYPE_CAPTION, ACCENT, false);
        if (!hallWarning.isEmpty()) text(c, hallWarning, CONTENT_LEFT, 702f, TYPE_CAPTION, ERROR, false);
        /* v0.2.5.4: 操作提示与"最近按键"只在设置页「按键调试」打开时出现，默认干净。 */
        else if (keyDebugOn()) text(c, "收藏会落盘 · 返回键回大厅 · 最近按键 " + KeyDiagnostics.name(lastKeyCode),
                CONTENT_LEFT, 702f, TYPE_CAPTION, TEXT_MUTED, false);
    }

    /* v0.2.5.2: 后台下载跑完以后把介绍卡的状态/进度/按钮一起拉齐。 */
    private void syncIntroCard() {
        if (!intro.visible()) return;
        int id = intro.gameId();
        if (dexRuntime.isApp(id)) {
            intro.sync(appLibrary.state(id), appLibrary.percent(id), appLibrary.error(id));
        } else {
            intro.sync(library.state(id), library.percent(id), library.error(id));
        }
    }

    /* v0.2.5.2: 大厅卡片详情覆盖层（收藏/取消收藏 · 进入游戏 · 移除游戏）。 */
    private void drawCardMenu(Canvas c) {
        int id = cardMenu.gameId();
        GameMetadata meta = metaOf(id);
        /* v0.2.5.9: 弹窗里也要给出手柄/遥控器的按键说明，遥控器可玩只给人工确认过的条目。 */
        cardMenu.draw(c, meta == null ? ("游戏 " + id) : meta.name,
                cardSubtitle(id), hall.isFavorite(id),
                library.controls(id), meta != null && meta.remotePlayable);
    }

    /* v0.2.5.1: 下载介绍卡覆盖层，四态各给一组按钮。 */
    private void drawIntroCard(Canvas c) {
        int id = intro.gameId();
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
        text(c, DownloadIntroCard.statusLine(intro.state(), intro.percent(), intro.error()),
                340f, 390f, TYPE_CAPTION, intro.state() == HallCardText.FAILED ? ERROR : TEXT_PRIMARY, false);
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
        boolean changed = hall.tab() != tab;
        hall.setTab(tab);
        hall.setTabFocused(false);
        if (changed) { hall.setCardIndex(0); menuScroll = 0f; }
        menuDragging = false;
        selected = hall.cardIndex();
        scrollToSelected();
        invalidate();
    }

    /* Farthest scroll offset the current card stack allows. */
    private float menuLimit() {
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

    private void startSnake() {
        screen = SNAKE; paused = false; over = false; snakeScore = 0;
        snake.clear(); snake.add(cell(6, 7)); snake.add(cell(5, 7)); snake.add(cell(4, 7));
        direction = 1; snakeTurns.reset(); placeFood(); lastMove = SystemClock.uptimeMillis();
        invalidate();
    }

    private int cell(int x, int y) { return y * 24 + x; }
    private void placeFood() {
        if (snake.size() == 24 * 14) { food = -1; over = true; return; }
        do { food = random.nextInt(24 * 14); } while (snake.contains(food));
    }

    private void drawSnake(Canvas c, long now) {
        if (!paused && !over && now - lastMove >= 215) { stepSnake(); lastMove = now; }
        panel(c, 70, 48, 1210, 684);
        text(c, "贪吃蛇", 130, 102, 32, GamePalette.PRIMARY, true);
        text(c, "分数  " + snakeScore + "     最高分  " + highScore, 640, 100, 20, GamePalette.TEXT_PRIMARY, false);
        drawClock(c, 1110, 100);
        float left = 184, top = 132, cw = 38, ch = 36;
        p.setColor(GamePalette.BACKGROUND); c.drawRoundRect(left - 8, top - 8, left + 24*cw + 8, top + 14*ch + 8, 18, 18, p);
        for (int i = 0; i < 24 * 14; i++) {
            float x = left + (i % 24) * cw, y = top + (i / 24) * ch;
            p.setColor(i == food ? GamePalette.ACCENT : (snake.contains(i) ? GamePalette.PRIMARY : GamePalette.SURFACE_ELEVATED));
            float inset = i == food || snake.contains(i) ? 3 : 13;
            c.drawRoundRect(x + inset, y + inset, x + cw - inset, y + ch - inset, 7, 7, p);
        }
        if (keyDebugOn())
            text(c, "方向键 / WASD 移动    OK / Enter 暂停    Esc / 返回回大厅", 300, 650, 19, GamePalette.TEXT_MUTED, false);
        if ((paused && !pauseDialog.visible()) || over) {
            overlay(c, paused ? "已暂停" : "游戏结束", over ? "OK 再来一局     返回 回大厅" : "OK 继续     返回 回大厅");
        }
    }

    private void stepSnake() {
        direction = snakeTurns.advance();
        int head = snake.get(0), x = head % 24, y = head / 24;
        if (direction == 0) y--; else if (direction == 1) x++; else if (direction == 2) y++; else x--;
        if (x < 0 || x >= 24 || y < 0 || y >= 14) { endSnake(); return; }
        int next = cell(x, y);
        boolean eating = next == food;
        if (snake.contains(next) && !(next == snake.get(snake.size() - 1) && !eating)) { endSnake(); return; }
        snake.add(0, next);
        if (eating) { snakeScore += 10; if (snakeScore > highScore) { highScore = snakeScore; prefs.edit().putInt("snake_best", highScore).apply(); } placeFood(); }
        else snake.remove(snake.size() - 1);
    }

    private void endSnake() { over = true; }

    private void startTanks() {
        screen = TANKS; paused = false; tankLevel = 1; gamepadInput.reset(); startTankLevel();
    }
    private void startTankLevel() {
        over=false;tankWon=false;playerX=250;playerY=360;playerAngle=0;bullets.clear();enemies.clear();
        int count=Math.min(6,1+tankLevel);
        float[][] spots={{940,250},{1010,490},{820,150},{1120,360},{760,560},{1080,590}};
        for(int i=0;i<count;i++)enemies.add(new Enemy(spots[i][0],spots[i][1]));
        lastTankStep=SystemClock.uptimeMillis();invalidate();
    }

    private void drawTanks(Canvas c, long now) {
        p.setColor(GamePalette.BACKGROUND); c.drawRect(0, 0, W, H, p);
        p.setColor(GamePalette.OUTLINE); p.setStrokeWidth(1);
        for (int x=40;x<1240;x+=48) c.drawLine(x,90,x,650,p);
        for (int y=100;y<650;y+=48) c.drawLine(40,y,1240,y,p);
        text(c,"坦克大战",40,58,28,GamePalette.ACCENT,true);
        if(keyDebugOn())
            text(c,"第 "+tankLevel+" / 6 关 · 四方向移动 · J / 空格开火 · P / START 暂停",270,56,18,GamePalette.TEXT_PRIMARY,false);
        block(c,540,275); block(c,588,275); block(c,540,323); block(c,780,420);
        if(!paused&&!over) updateTanks(now); else lastTankStep=now;
        tank(c,playerX,playerY,playerAngle,GamePalette.PRIMARY,true);
        for(Enemy enemy:enemies) tank(c,enemy.x,enemy.y,enemy.angle,GamePalette.ACCENT,false);
        for(Bullet bullet:bullets){p.setColor(GamePalette.ACCENT);c.drawCircle(bullet.x,bullet.y,7,p);}
        if(keyDebugOn())
            text(c,"目标剩余 "+enemies.size()+" · Esc / 返回回大厅",40,685,18,GamePalette.TEXT_MUTED,false);
        if(enemies.isEmpty()){over=true;tankWon=true;}
        if((paused && !pauseDialog.visible()) || over) overlay(c,over?(tankWon?(tankLevel<6?"本关完成！":"全部通关！"):"被击中了"):"已暂停",over&&tankWon&&tankLevel<6?"OK / A / Enter 下一关":"OK / A / Enter 继续或重玩 · 返回回大厅");
    }

    private void updateTanks(long now) {
        float step=Math.min(3f, Math.max(0,(now-lastTankStep)/32f));
        lastTankStep=now;
        float moveX=stronger(input.x(),gamepadInput.movementX());
        float moveY=stronger(input.y(),gamepadInput.movementY());
        // Quantize movement to one axis. Diagonal tank motion is difficult to
        // control with a remote and makes wall collisions unpredictable.
        if(Math.abs(moveX)>=Math.abs(moveY)) moveY=0; else moveX=0;
        float aimX = gamepadInput.rightX();
        float aimY = gamepadInput.rightY();
        if (Math.abs(aimX) > .05f || Math.abs(aimY) > .05f) {
            if(Math.abs(aimX)>=Math.abs(aimY))playerAngle=aimX>=0?0:(float)Math.PI;else playerAngle=aimY>=0?(float)Math.PI/2f:(float)-Math.PI/2f;
        } else if (Math.abs(moveX) > .05f || Math.abs(moveY) > .05f) {
            if(Math.abs(moveX)>=Math.abs(moveY))playerAngle=moveX>=0?0:(float)Math.PI;else playerAngle=moveY>=0?(float)Math.PI/2f:(float)-Math.PI/2f;
        }
        if (Math.abs(moveX) > .05f || Math.abs(moveY) > .05f) movePlayer(moveX * 6.7f * step, moveY * 6.7f * step);
        moveBullets(step);
        for (Enemy e : enemies) {
            float a = (float)Math.atan2(playerY - e.y, playerX - e.x);
            e.angle = a;
            float ex = e.x + (float)Math.cos(a) * .74f * step;
            float ey = e.y + (float)Math.sin(a) * .74f * step;
            if (!nearBlock(ex, ey) && dist(ex, ey, playerX, playerY) > 82) { e.x = ex; e.y = ey; }
            e.cooldown -= step;
            if (e.cooldown <= 0) {
                bullets.add(new Bullet(e.x + (float)Math.cos(a)*26, e.y + (float)Math.sin(a)*26, a, false));
                e.cooldown = 84 + random.nextInt(75);
            }
        }
    }

    private void movePlayer(float dx, float dy) {
        float nx = clamp(playerX + dx, 65, 1215), ny = clamp(playerY + dy, 110, 625);
        if (!nearBlock(nx, ny)) { playerX = nx; playerY = ny; }
    }
    private boolean nearBlock(float x, float y) {
        return (x > 515 && x < 650 && y > 250 && y < 370) || (x > 755 && x < 840 && y > 390 && y < 475);
    }
    private void fire() {
        if (screen != TANKS || paused || over) return;
        bullets.add(new Bullet(playerX + (float)Math.cos(playerAngle)*32, playerY + (float)Math.sin(playerAngle)*32, playerAngle, true));
    }
    private void moveBullets(float step) {
        Iterator<Bullet> it = bullets.iterator();
        while (it.hasNext()) {
            Bullet b = it.next(); b.x += Math.cos(b.angle) * 13 * step; b.y += Math.sin(b.angle) * 13 * step;
            if (b.x < 40 || b.x > 1240 || b.y < 90 || b.y > 650 || nearBlock(b.x,b.y)) { it.remove(); continue; }
            if (b.fromPlayer) {
                boolean hit = false;
                Iterator<Enemy> ei = enemies.iterator();
                while (ei.hasNext()) { Enemy e = ei.next(); if (dist(b.x,b.y,e.x,e.y) < 31) { ei.remove(); hit = true; break; } }
                if (hit) it.remove();
            } else if (dist(b.x,b.y,playerX,playerY) < 27) { over = true; it.remove(); }
        }
    }

    private void block(Canvas c, float x, float y) {
        p.setColor(GamePalette.OUTLINE); c.drawRoundRect(x, y, x+42, y+42, 6, 6, p);
        p.setColor(GamePalette.SURFACE_ELEVATED); c.drawRect(x+4,y+4,x+38,y+9,p);
    }
    private void tank(Canvas c, float x, float y, float a, int color, boolean player) {
        c.save(); c.rotate((float)Math.toDegrees(a), x, y);
        p.setColor(color); c.drawRoundRect(x-22,y-19,x+22,y+19,8,8,p);
        p.setColor(GamePalette.BACKGROUND); c.drawRoundRect(x-25,y-22,x-14,y+22,4,4,p); c.drawRoundRect(x+14,y-22,x+25,y+22,4,4,p);
        p.setColor(player ? GamePalette.TEXT_PRIMARY : GamePalette.ACCENT); c.drawCircle(x,y,10,p);
        p.setColor(GamePalette.ACCENT); c.drawRoundRect(x+3,y-4,x+37,y+4,3,3,p);
        c.restore();
    }

    private void panel(Canvas c, float l, float t, float r, float b) { p.setColor(GamePalette.SURFACE); c.drawRoundRect(l,t,r,b,24,24,p); }
    private void overlay(Canvas c, String title, String hint) {
        p.setColor(GamePalette.SCRIM); c.drawRoundRect(390, 260, 890, 460, 22, 22, p);
        textCenter(c, title, W / 2f, 335, 34, GamePalette.TEXT_PRIMARY, true);
        textCenter(c, hint, W / 2f, 395, 18, GamePalette.PRIMARY, false);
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
        /* v0.3.0: 顶栏时钟按 Body 字号 + 弱化文本色，去掉 19sp 与旧绿灰。 */
        p.setTextSize(SP_BODY);
        p.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        p.setColor(TEXT_MUTED);
        c.drawText(clockText,right-p.measureText(clockText),baseline,p);
    }
    private float clamp(float v,float lo,float hi) { return Math.max(lo,Math.min(hi,v)); }
    private float dist(float x1,float y1,float x2,float y2) { return (float)Math.hypot(x1-x2,y1-y2); }

    /** v0.2.6.4（1220 反馈 6）：电视版虚拟按键已删除，手机虚拟键的显隐只看 phone_pad_on，跨游戏记住。 */
    private boolean phonePadVisible() {
        return phonePadOn && !television && screen > 0 && !pauseDialog.visible();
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
        invalidate();
    }

    /** v0.2.6.4: 暂停面板与当前设备的虚拟按键状态对齐（可用性/样式/开关/布局）。 */
    private void syncPadState() {
        pauseDialog.setPad(phoneLayout() && screen > 0, padShown(), padOnForDevice(), phoneLayout());
        /* v0.2.5.4: 暂停面板底部的操作提示同样归「按键调试」管。 */
        pauseDialog.setKeyDebug(keyDebugOn());
    }

    /** v0.2.5.4: 进入"可能长按"状态；500ms 由 hookKeyHold 统一判定。 */
    private void armCardHold(boolean touch) {
        cardHoldAt = SystemClock.uptimeMillis();
        cardHoldArmed = true;
        cardHoldFired = false;
        cardHoldTouch = touch;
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
        cardHoldFired = true;
        cardHoldAt = 0;
        openCardMenu();
        invalidate();
    }

    /** v0.2.5.2: 手机虚拟按键样式切换 —— 真正调用 virtualPad，并落盘，下次进游戏仍然是这个样式。 */
    private void togglePadStickStyle() {
        virtualPad.toggleMode();
        prefs.edit().putInt("pad_mode", virtualPad.mode()).apply();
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
        if (menuScroll <= 0f) return false;
        float sixRows = 6f * (GameCatalog.CARD_H + GameCatalog.CARD_GAP_Y);
        return menuScroll >= sixRows || menuScroll >= TOPBAR_H;
    }

    /** ⑤: MainActivity 注入"真正退出应用"的动作，View 自己不持有 Activity。 */
    public void setExitHost(Runnable host) {
        exitHost = host;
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
        /* v0.3.0.1：扫码浮层是最高一层，返回键先收它，不与游戏内其他弹窗抢焦点。
         * v0.3.0.4：只隐藏浮层，服务与手机连接保持不变，手机继续当手柄。
         * v0.3.0.5：手机来源的返回键不归浮层管——它是通用手柄的 BACK，照常打游戏出暂停面板。 */
        if (phonePadDialog.visible() && !phonePadDispatching) {
            hidePhonePad();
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
                /* v0.4.2：版本与更新子页先用返回键回设置首页，再把返回交给大厅逻辑。 */
                if (hall.tab() == HallModel.TAB_SETTINGS && !hall.tabFocused()
                        && settingsScreen().handleBack()) return true;
                return handleHallBack();
            case BackLayerStack.LAYER_PAUSE_OPEN:
            default:
                openPause();
                return true;
        }
    }

    /** 当前最该被返回键消费的覆盖层：只做只读探测，不改任何状态。 */
    private int backLayer() {
        return BackLayerStack.resolve(screen == MENU, library.downloading(),
                intro.visible(), cardMenu.visible(), hallExit.isVisible(), pauseDialog.visible());
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        lastKeyCode=keyCode;
        /*
         * v0.3.0.5：手机来源的按键先做直通——等同实体手柄，浮层 / 暂停面板 / 弹窗都不许拦。
         * 遥控器与键盘事件继续往下走原有语义（菜单键别名、卡片长按、浮层吃键等）。
         */
        if(isPhonePadEvent(event))return handlePhonePadKeyDown(keyCode,event);
        /* v0.3.0.1：手机手柄扫码浮层是最高优先级模态层，先于一切浮层吃键。 */
        if(phonePadDialog.visible())return handlePhonePadOverlayKey(keyCode,event);
        if(hallExit.isVisible()){handleHallExitKey(keyCode,event);return true;}
        if(cardMenu.visible()){handleCardMenuKey(keyCode,event);return true;}
        /* v0.2.5.2(1219 定义): 大厅菜单键只弹卡片详情，不再切加速通道；未下载的市场卡不响应。 */
        if(screen==MENU&&event.getRepeatCount()==0&&KeyDiagnostics.isMenuAlias(keyCode)){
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
        if(screen==MENU&&keyCode==KeyEvent.KEYCODE_BUTTON_A&&GamepadInput.isControllerKeyEvent(event)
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
    private boolean handleControllerKeyDown(int keyCode,KeyEvent event){
        boolean controller=GamepadInput.isControllerKeyEvent(event);
        boolean controllerHandled=controller && gamepadInput.onKeyDown(event);
        /* 交互协议 4.2 + 6.6：键盘 M / 手柄 X 的 menu 动作。
           大厅上下文为卡片详情；游戏内未声明 menu 时由框架弹暂停（手柄 X 按约定仅大厅生效）。 */
        String token=Keymap.tokenFor(InputSpec.of(screen),keyCode,controller);
        if(InputActions.MENU.equals(token)){
            if(event.getRepeatCount()>0)return true;
            if(screen==MENU){openCardMenu();return true;}
            if(controller && keyCode==KeyEvent.KEYCODE_BUTTON_X)return true;
            if(!InputSpec.of(screen).hasAction(InputActions.MENU)){
                if(!pauseDialog.visible())openPause();
                return true;
            }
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
                        &&dexRuntime.onKeyDown(screen,token,appNow)){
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
                    dexRuntime.onKeyDown(screen,token,appNow);
                    if(dexRuntime.blocked(screen)){hallWarning=dexRuntime.message(screen);exitToHall();}
                }
                return true;
            }
            boolean handledApp=dexRuntime.onKeyDown(screen,token,appNow);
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
        boolean remote=screen>=RemoteMiniGames.TETRIS && !NesGameModule.isNes(screen) && !dexRuntime.isApp(screen);
        boolean wasPaused=remote?remoteGames.isPaused():paused;
        boolean handled=dispatchAction(action,now);
        if(wasPaused || (remote?remoteGames.isPaused():paused))resetController();
        return handled || controllerHandled || super.onKeyDown(keyCode,event);
    }

    /**
     * A4: NES keys bypass {@link ArcadeInput} so B/A/START keep their console meaning.
     * v0.2.5.6（1219 反馈 1）：遥控器菜单别名键不再走这里，改由 {@link #menuTapStart} 发一次短按。
     */
    private boolean nesKeyDown(int keyCode,KeyEvent event){
        long now=SystemClock.uptimeMillis();
        int bit=NesGameModule.bit(keyCode,GamepadInput.isControllerKeyEvent(event));
        if(bit==NesGameModule.KEY_NONE)return super.onKeyDown(keyCode,event);
        if(bit==NesGameModule.KEY_CANCEL){handleBack();return true;}
        if(event.getRepeatCount()>0)return true;
        if(bit==NesGameModule.BIT_START){
            /* v0.2.5.6（1219 反馈 1）：走到这里的 START 只来自真手柄，按住时长仍按原规则计；
               遥控器菜单别名键已经改由 menuTapStart 发一次短按，不再经过本方法。 */
            startDownAt=now;
            startPauseFired=false;
        }
        nes.onKeyDown(bit,now);
        return true;
    }

    private boolean nesKeyUp(int keyCode,KeyEvent event){
        long now=SystemClock.uptimeMillis();
        int bit=NesGameModule.bit(keyCode,GamepadInput.isControllerKeyEvent(event));
        if(bit==NesGameModule.KEY_NONE)return super.onKeyUp(keyCode,event);
        if(bit==NesGameModule.KEY_CANCEL)return true;
        if(bit==NesGameModule.BIT_START)startDownAt=0;
        nes.onKeyUp(bit,now);
        return true;
    }

    /** v0.2.5.6（1219 反馈 1）：菜单别名键 = 一次 START 短按，按住期间不重发。 */
    private boolean menuTapStart(KeyEvent event){
        if(menuTapAt!=0||event.getRepeatCount()>0)return true;
        long now=SystemClock.uptimeMillis();
        menuTapAt=now;
        startDownAt=0;
        startPauseFired=false;
        nes.onKeyDown(NesGameModule.BIT_START,now);
        invalidate();
        return true;
    }

    /** v0.2.5.6（1219 反馈 1）：到点自动抬手 —— 菜单键按多久都只有这一次短按。 */
    private void tickMenuTap(long now){
        if(menuTapAt==0)return;
        long due=menuTapAt+MENU_TAP_MS;
        if(now<due)return;
        menuTapAt=0;
        nes.onKeyUp(NesGameModule.BIT_START,due);
        invalidate();
    }

    /** A4: START held past 500 ms opens the shared panel, shorter presses stay in-game. */
    private void tickStartHold(long now){
        if(startDownAt==0||startPauseFired)return;
        if(now-startDownAt<500)return;
        startPauseFired=true;startDownAt=0;
        nes.onKeyUp(NesGameModule.BIT_START,now);
        if(!pauseDialog.visible())openPause();
    }

    private int directionBit(int action){
        if(action==KeyEvent.KEYCODE_DPAD_UP)return NesGameModule.BIT_UP;
        if(action==KeyEvent.KEYCODE_DPAD_DOWN)return NesGameModule.BIT_DOWN;
        if(action==KeyEvent.KEYCODE_DPAD_LEFT)return NesGameModule.BIT_LEFT;
        if(action==KeyEvent.KEYCODE_DPAD_RIGHT)return NesGameModule.BIT_RIGHT;
        return 0;
    }

    private boolean dispatchAction(int action,long now) {
        /* v0.3.0.5：手机来源直通——暂停面板不许把手机按键吞成面板操作。 */
        if(pauseDialog.visible()&&!phonePadDispatching)return handlePauseAction(action,now);
        if(action==KeyEvent.KEYCODE_BACK)return handleBack();
        /* v0.2.5.1: 游戏内菜单键不再直接开面板 —— 短按透传 START，长按 500ms 才呼出（tickStartHold）。 */
        if(screen==MENU){
            FocusModel model=activeFocusModel();
            String token=Keymap.legacyToken(action);
            if(model==null||token==null)return false;
            boolean wasTabFocused=hall.tabFocused();
            boolean handled=inputRouter.route(InputEvent.key(token,InputEvent.DOWN,
                    DeviceProfile.REMOTE,now),model);
            if(handled){
                selected=hall.cardIndex();
                if(wasTabFocused&&!hall.tabFocused()&&hall.tab()==HallModel.TAB_SETTINGS)settingsScreen().enterHome();
                scrollToSelected();
                invalidate();
            }
            return handled;
        }
        if(NesGameModule.isNes(screen)){
            /* v0.2.5.7（修法B）：方向只走标准键事件与摇杆电平采样，这里不再代发方向。 */
            return true;
        }
        if(screen==TANKS || screen==SNAKE){
            if(action==KeyEvent.KEYCODE_DPAD_CENTER){
                if(over){if(screen==TANKS){if(tankWon&&tankLevel<6){tankLevel++;startTankLevel();}else startTanks();}else startSnake();}
                else if(paused){closePause();}
                else if(screen==TANKS)fire();else openPause();
                return true;
            }
            if(isDirection(action)){
                if(screen==SNAKE&&!paused&&!over)snakeTurns.offer(directionIndex(action));
                return true;
            }
            return false;
        }
        if(dexRuntime.isApp(screen)){
            String token=Keymap.legacyToken(action);
            boolean handled=token!=null&&dexRuntime.onKeyDown(screen,token,now);
            if(dexRuntime.blocked(screen)){hallWarning=dexRuntime.message(screen);exitToHall();}
            return handled;
        }
        return remoteGames.onKeyDown(screen,action,now);
    }

    /* ---------------- 交互协议步骤 2/3：FocusModel 路由与指针辅助 ---------------- */

    /** 当前最上层可交互模型：扫码浮层 → 退出/卡片/介绍卡 → 暂停面板 → 大厅/设置。 */
    private FocusModel activeFocusModel() {
        if (phonePadDialog.visible()) return phonePadFocus;
        if (hallExit.isVisible()) return hallExitFocus;
        if (cardMenu.visible()) return cardMenuFocus;
        if (pauseDialog.visible()) return pauseFocus;
        if (screen == MENU) {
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
        if (model == settingsFocusModel && hallTabAt(x, y) >= 0) return hallFocus;
        return model;
    }

    /** 按键 → 大厅语义 token（菜单/浮层层统一用 hall 声明，查不到返回 null）。 */
    private String semanticTokenForKey(int keyCode, KeyEvent event) {
        boolean controller = event != null && GamepadInput.isControllerKeyEvent(event);
        return Keymap.tokenFor(InputSpec.of(0), keyCode, controller);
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

    private GameMetadata metaOf(int gameId) {
        int slot=GameCatalog.slotOfGame(gameId);
        return slot<0?null:GameCatalog.metaOfSlot(slot);
    }

    /** 「我的游戏」：收藏优先，其后是其余可玩的游戏；在线 ROM 只有就绪才出现。 */
    private int[] hallMineIds() {
        ArrayList<Integer> registered=new ArrayList<>();
        for(int slot=0;slot<GameCatalog.slots();slot++)registered.add(GameCatalog.gameOfSlot(slot));
        ArrayList<Integer> available=new ArrayList<>();
        for(Integer id:registered){
            if(metaOf(id)==null)continue;
            if(RomLibrary.isOnlineId(id)&&library.state(id)!=HallCardText.READY)continue;
            if(dexRuntime.isApp(id)&&appLibrary.state(id)!=HallCardText.READY)continue;
            available.add(id);
        }
        return HallModel.order(registered,hall.favorites(),available);
    }

    /** 「市场」：在线 ROM 白名单的全部条目，含已就绪（就绪卡给的是「进入游戏」）。 */
    private int[] hallMarketIds() {
        ArrayList<Integer> ids=new ArrayList<>();
        /* C-01：市场网格先列「玩伴小应用」源（wanban-apps，槽位 300 起），再接 FC 源条目；
           源切换条 UI 留待阶段 3，当前用固定顺序把自有渠道源放最上方（新装/新上架的小应用第一眼可见）。 */
        for(int id:appLibrary.entryIds())ids.add(id);
        for(int id=RomLibrary.BASE_ID;id<RomLibrary.BASE_ID+RomLibrary.CAPACITY;id++){
            if(RomLibrary.entry(id)!=null)ids.add(id);
        }
        int[] out=new int[ids.size()];
        for(int i=0;i<out.length;i++)out[i]=ids.get(i);
        return out;
    }

    private void hallRefresh() {
        if(hall==null)return;
        hall.setMineIds(hallMineIds());
        hall.setMarketIds(hallMarketIds());
        hall.setReadyIds(hallMarketIds());
        int count=hall.cardCount();
        if(count==0)hall.setCardIndex(0);
        else if(hall.cardIndex()>=count)hall.setCardIndex(count-1);
        selected=hall.cardIndex();
    }

    private void hallToggleFavorite(int id) {
        hall.toggleFavorite(id);
        prefs.edit().putString("fav_ids",hall.persist()).apply();
        hallRefresh();
    }

    /** 音效总开关：暂停面板与设置页写的是同一个 sound_on。 */
    private void setGameSound(boolean on) {
        soundOn=on;
        prefs.edit().putBoolean("sound_on",on).apply();
        nes.setSound(on);
        pauseDialog.setSound(on);
        invalidate();
    }

    private void startSelected() {
        if(intro.visible()){handleIntroAction();return;}
        if(hall.tabFocused()){hall.setTabFocused(false);scrollToSelected();invalidate();return;}
        if(hall.tab()==HallModel.TAB_SETTINGS){
            settingsScreen().dispatchKey(KeyEvent.KEYCODE_DPAD_CENTER);
            scrollToSelected();
            invalidate();
            return;
        }
        int id=hall.selectedId();
        if(id<=0)return;
        if(RomLibrary.isOnlineId(id)&&library.state(id)!=HallCardText.READY){
            /* v0.2.5.1: 没下载先进介绍卡，不再直接跳进模拟器报「ROM 不存在」。 */
            intro.open(id,library.state(id));
            intro.sync(library.state(id),library.percent(id),library.error(id));
            invalidate();
            return;
        }
        if(dexRuntime.isApp(id)&&appLibrary.state(id)!=HallCardText.READY){
            /* 小应用同理：未安装/安装中/失败先进介绍卡，就绪才直接进。 */
            intro.open(id,appLibrary.state(id));
            intro.sync(appLibrary.state(id),appLibrary.percent(id),appLibrary.error(id));
            invalidate();
            return;
        }
        startGame(id);
    }

    private void startGame(int id) {
        resetController();screen=id;
        if(screen==SNAKE)startSnake();else if(screen==TANKS)startTanks();
        else if(!WebGameModule.isWeb(screen)&&NesGameModule.isNes(screen)){
            /* A5.2: 只有文件落盘且体积与索引一致才启动；否则先下载，卡片自己显示进度。 */
            if(RomLibrary.isOnlineId(screen)&&!library.prepare(screen)){invalidate();return;}
            nes.setRom(screen);nes.start(SystemClock.uptimeMillis());
            /* v0.2.5.1: 启动失败（核心缺失/ROM 损坏/原生库异常）就直接回大厅，不再让玩家看到黑屏。 */
            if(nes.blocked()){
                hallWarning=nes.message();
                screen=MENU;menuScroll=0f;
                invalidate();
            }
        }
        else if(WebGameModule.isWeb(screen)){
            /* v0.4.0.3: 4 款网页应用 —— 小恐龙 / GamesOnTV / Surf / 节奏接物·TV（内置离线 H5，页面在 assets 内）。
               主路径内嵌 WebView；在线站点失败才退到系统浏览器，离线游戏没有可外链的地址（openExternal 返回 false），
               所以把失败落到大厅提示上，别让玩家点了卡片像没反应一样。 */
            if(!WebGameModule.openEmbedded(getContext(),screen)
                    &&!WebGameModule.openExternal(getContext(),screen)){
                hallWarning=WebGameModule.title(screen)+"启动失败，请重试";
            }
            screen=MENU;
        }
        else if(dexRuntime.isApp(screen)){
            /* 小应用就绪才允许启动；DexRuntime 内部加载失败会贴 hallWarning 并回大厅。 */
            if(!appLibrary.prepare(screen)){invalidate();return;}
            dexRuntime.start(screen,SystemClock.uptimeMillis());
            if(dexRuntime.blocked(screen)){
                hallWarning=dexRuntime.message(screen);
                screen=MENU;menuScroll=0f;hall.setTabFocused(false);
            }
        }
        else remoteGames.start(screen,SystemClock.uptimeMillis());
        invalidate();
    }

    private void handleIntroAction() { applyIntroAction(intro.activate()); }

    private void applyIntroAction(int action) {
        int id=intro.gameId();
        switch(action){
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
                intro.sync(library.state(id),library.percent(id),library.error(id));
                break;
            default:break;
        }
        hallRefresh();
        invalidate();
    }


    private void moveMenuSelection(int key) {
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
        if(hall.tabFocused()){ menuScroll=0f; return; }
        /* v0.4.2：设置模块是固定 1080p 设计稿布局，整页不滚动。 */
        if(hall.tab()==HallModel.TAB_SETTINGS){ menuScroll=0f; return; }
        float top=hall.cardY(hall.cardIndex());
        float bottom=top+GameCatalog.CARD_H;
        float limit=menuLimit();
        float winTop=menuTop();
        if(top-menuScroll<winTop+12f)menuScroll=Math.max(0f,Math.min(limit,top-winTop-12f));
        else if(bottom-menuScroll>MENU_BOTTOM-12f)menuScroll=Math.max(0f,Math.min(limit,bottom-MENU_BOTTOM+12f));
    }
    @Override public boolean onKeyUp(int key,KeyEvent event) {
        /*
         * v0.3.0.3：抬手也要走浮层的按键通道。
         * 旧实现只回 return true 把 up 吞掉，返回键是否生效完全押在 down 上，
         * 遥控器 / 手柄（部分机型只补发 up，或 down 被系统手势拦掉）就会出现"按了没反应"。
         */
        /* v0.3.0.5：手机来源的抬手同样直通通用手柄链路，不被浮层 / 弹窗拦。 */
        if(isPhonePadEvent(event))return handlePhonePadKeyUp(key,event);
        if(phonePadDialog.visible())return handlePhonePadOverlayKey(key,event);
        if(hallExit.isVisible())return true;
        if(cardMenu.visible())return true;
        /* v0.2.5.4: 手柄 A 抬起 —— 没触发长按才算"单击进入游戏"，长按已经弹过卡片详情。 */
        if(screen==MENU&&key==KeyEvent.KEYCODE_BUTTON_A&&cardHoldArmed&&!cardHoldTouch){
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
        boolean controller=GamepadInput.isControllerKeyEvent(event);
        boolean handled=gamepadInput.onKeyUp(event);
        input.release(event.getDeviceId(),key);
        if(dexRuntime.isApp(screen)){
            InputSpec appSpec=InputSpec.of(screen);
            String token=Keymap.tokenFor(appSpec,key,controller);
            /* 与按下同一口径：pause 与未声明的 cancel 归框架（暂停面板 / 返回栈），不给小应用补发抬手。 */
            boolean framework=InputActions.PAUSE.equals(token)
                    ||(InputActions.CANCEL.equals(token)&&!appSpec.hasAction(token));
            if(token!=null&&!framework){
                handled=dexRuntime.onKeyUp(screen,token,SystemClock.uptimeMillis())||handled;
                if(dexRuntime.blocked(screen)){hallWarning=dexRuntime.message(screen);exitToHall();}
            }
            return handled || token!=null || super.onKeyUp(key,event);
        }
        int action=ArcadeInput.map(screen,key,controller);
        if(screen>=RemoteMiniGames.TETRIS && !NesGameModule.isNes(screen) && action!=ArcadeInput.NONE)
            handled=remoteGames.onKeyUp(screen,action,SystemClock.uptimeMillis()) || handled;
        return handled || action!=ArcadeInput.NONE || super.onKeyUp(key,event);
    }
    private boolean isDirection(int key){return key>=KeyEvent.KEYCODE_DPAD_UP&&key<=KeyEvent.KEYCODE_DPAD_RIGHT;}
    private int directionIndex(int key){return key==KeyEvent.KEYCODE_DPAD_UP?0:key==KeyEvent.KEYCODE_DPAD_RIGHT?1:key==KeyEvent.KEYCODE_DPAD_DOWN?2:3;}
    private float stronger(float a,float b){return Math.abs(a)>Math.abs(b)?a:b;}

    @Override public boolean onGenericMotionEvent(MotionEvent event) {
        if(event.isFromSource(InputDevice.SOURCE_MOUSE)){
            int action=event.getActionMasked();
            /* 步骤 3：滚轮经 InputRouter 的 SCROLL 动词交给当前层（大厅滚动）。 */
            if(action==MotionEvent.ACTION_SCROLL){
                if(screen==MENU){
                    float dy=-event.getAxisValue(MotionEvent.AXIS_VSCROLL)*70f;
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
        if(gamepadInput.onGenericMotionEvent(event)){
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
            /* v0.2.5.8（修法A）：暂停面板可见时方向优先归面板，任何游戏屏都必须走到这里，
               否则 TANKS / PLANE_WARS / BRICK_BREAKER 面板里摇杆同样失灵。 */
            if(pauseDialog.visible()||(screen!=TANKS && screen!=RemoteMiniGames.PLANE_WARS && screen!=RemoteMiniGames.BRICK_BREAKER)){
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
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_HOVER_EXIT){updatePointerIcon(false);return true;}
        viewport.resize(getWidth(),getHeight());
        float x=viewport.x(event.getX()),y=viewport.y(event.getY());
        long now=SystemClock.uptimeMillis();
        InputEvent move=InputEvent.pointer(InputActions.POINTER_MOVE,InputEvent.AXIS,
                DeviceProfile.MOUSE,x,y,now);
        /* v0.3.0.1：扫码浮层只做展示，悬停不穿透到下面。 */
        if(phonePadDialog.visible()){updatePointerIcon(false);return true;}
        if(hallExit.isVisible()){
            int hit=hallExitFocus.hit(x,y);
            inputRouter.route(move,hallExitFocus);
            updatePointerIcon(hit>=0);return true;
        }
        if(cardMenu.visible()){
            int hit=cardMenuFocus.hit(x,y);
            inputRouter.route(move,cardMenuFocus);
            updatePointerIcon(hit>=0);return true;
        }
        if(pauseDialog.visible()){
            int hit=pauseFocus.hit(x,y);
            inputRouter.route(move,pauseFocus);
            updatePointerIcon(hit>=0);return true;
        }
        /* 步骤 3：大厅及大厅浮层的悬停 = 焦点（同一份 FocusModel 状态），悬停到可交互项换手型。 */
        if(screen==MENU){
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
        return remoteGames.onPointerMove(screen,x,y);
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        boolean mouse=event.isFromSource(InputDevice.SOURCE_MOUSE);
        boolean touch=event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN);
        if(!mouse&&!touch)return super.onTouchEvent(event);
        /* 右键本期不映射：鼠标只认左键（按下判定在浮层分流之前，避免右键落进浮层）。 */
        if(mouse&&event.getActionMasked()==MotionEvent.ACTION_DOWN
                &&!event.isButtonPressed(MotionEvent.BUTTON_PRIMARY))return false;
        viewport.resize(getWidth(),getHeight());
        float x=viewport.x(event.getX()),y=viewport.y(event.getY());
        /* v0.3.0.1：扫码浮层吃掉全部触摸，点空白不穿透到下面的游戏/浮层。 */
        if(phonePadDialog.visible())return handlePhonePadTouch(event);
        if(hallExit.isVisible()){handleHallExitTouch(event,x,y);return true;}
        if(cardMenu.visible()){handleCardMenuTouch(event,x,y);return true;}
        if(pauseDialog.visible()){handlePauseTouch(event,x,y);return true;}
        /* v0.2.6.4（1220 反馈 6）：电视版虚拟按键已删除，触摸只处理手机九键虚拟键。 */
        if(phonePadVisible()&&virtualPad.handleTouch(event,viewport,virtualSink))return true;
        int action=event.getActionMasked();
        switch(action){
            case MotionEvent.ACTION_DOWN:
                if(mouse&&!event.isButtonPressed(MotionEvent.BUTTON_PRIMARY))return false;
                requestFocus();pointerDown=true;pointerDownScreen=screen;
                pointerDownTab=(screen==MENU&&!intro.visible())?hallTabAt(x,y):-1;
                pointerDownCard=pointerDownTab>=0?-3:(intro.visible()?-2:
                        (screen==MENU&&hall.tab()==HallModel.TAB_SETTINGS?-1:cardAtHall(x,y)));
                menuDownY=menuLastY=y;menuDragging=false;
                /* v0.2.5.4: 手指按在游戏卡片上就进入长按监视，500ms 后弹详情（hookKeyHold）。 */
                if(screen==MENU&&pointerDownCard>=0)armCardHold(true);else clearCardHold();
                if(screen==MENU){
                    /* 步骤 2/3：大厅与设置页触摸按下同样交给 FocusModel → InputRouter。 */
                    gestureModel=menuPointerModel(x,y);
                    routePointer(event,gestureModel,x,y);
                    return true;
                }
                pointerMove(event);return true;
            case MotionEvent.ACTION_MOVE:
                if(screen==MENU){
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
                if(screen!=pointerDownScreen){
                    inputRouter.reset();gestureModel=null;
                    return true;
                }
                if(screen==MENU){
                    /* v0.2.5.4: 长按已经弹过卡片详情，抬手就不要再进游戏。 */
                    boolean longFired=cardHoldFired;
                    clearCardHold();
                    FocusModel model=gestureModel!=null?gestureModel:menuPointerModel(x,y);
                    gestureModel=null;
                    if(longFired){inputRouter.reset();return true;}
                    routePointer(event,model,x,y);
                    return true;
                }
                if(GameCatalog.mouse(screen)){
                    if(GameCatalog.inside(x,y,1112,662,128,40)){performClick();openPause();return true;}
                    return remoteGames.onPointerClick(screen,x,y,SystemClock.uptimeMillis());
                }
                return false;
            case MotionEvent.ACTION_CANCEL:
                pointerDown=false;clearCardHold();
                if(screen==MENU){
                    FocusModel model=gestureModel!=null?gestureModel:activeFocusModel();
                    routePointer(event,model,x,y);
                }else inputRouter.reset();
                gestureModel=null;
                return true;
            default:return super.onTouchEvent(event);
        }
    }
    @Override public boolean performClick(){super.performClick();return true;}
    private void handlePauseTouch(MotionEvent event,float x,float y) {
        routePointer(event,pauseFocus,x,y);
    }
    private void drawMouseButtons(Canvas c) {
        card(c,1112,662,128,40,false);
        text(c,"菜单",1154,689,18,PRIMARY,false);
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
        if (screen == MENU) {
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
        if (event.getAction() == KeyEvent.ACTION_UP) { invalidate(); return true; }
        openPause();
        return true;
    }

    public void pauseForBackground() {
        long now=SystemClock.uptimeMillis();
        if(screen!=MENU){paused=true;pauseDialog.open();}
        remoteGames.pause(now);
        if(NesGameModule.isNes(screen))nes.pause(now);
        if(dexRuntime.isApp(screen))dexRuntime.pause(screen,now);
        resetController();invalidate();
    }
    void resetController() {
        gamepadInput.reset();input.clear();navigationDirection=-1;pointerDown=false;
        virtualPad.releaseAll(virtualSink);
        menuTapAt=0;
        remoteGames.releaseInputs();
        nes.releaseInputs();
        if(dexRuntime.isApp(screen))dexRuntime.releaseInputs(screen);
        repeatToken=null;
    }

    /* ---------------- v0.2.5.2: 大厅菜单键 → 卡片详情 ---------------- */

    /**
     * 1219 定义：大厅里菜单键只用来打开「已安装游戏」的卡片详情。
     * 未下载 / 下载中的市场卡片不响应；介绍卡、退出提示开着时也不抢焦点。
     */
    private void openCardMenu() {
        if (intro.visible() || hallExit.isVisible()) return;
        if (hall.tab() == HallModel.TAB_SETTINGS) return;
        if (hall.tabFocused()) return;
        int id = hall.selectedId();
        if (id <= 0 || metaOf(id) == null) return;
        if (RomLibrary.isOnlineId(id) && library.state(id) != HallCardText.READY) return;
        if (dexRuntime.isApp(id) && appLibrary.state(id) != HallCardText.READY) return;
        cardMenu.open(id);
        /* v0.2.5.5: 记下呼出时刻，紧跟其后的那次抬手不算"点空白关闭"。 */
        cardMenuOpenedAt = SystemClock.uptimeMillis();
        invalidate();
    }

    /** 卡片详情弹窗按键路径：归一成语义动作后交给 InputRouter → FocusModel。 */
    private void handleCardMenuKey(int keyCode, KeyEvent event) {
        if (!cardMenu.visible()) return;
        /* 菜单别名键在详情弹窗里仍按既有约定直接关闭。 */
        if (KeyDiagnostics.isMenuAlias(keyCode)) { cardMenuFocus.back(); return; }
        boolean controller = event != null && GamepadInput.isControllerKeyEvent(event);
        String token = Keymap.tokenFor(InputSpec.of(0), keyCode, controller);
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
    private void applyCardMenuResult(int result, int id) {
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
    private void removeGame(int id) {
        GameMetadata meta = metaOf(id);
        String name = meta == null ? ("游戏 " + id) : meta.name;
        if (dexRuntime.isApp(id)) {
            if (appLibrary.remove(id)) {
                dexRuntime.evict(id);
                hallWarning = "已移除 " + name + "（市场里可重新安装）";
            } else hallWarning = "移除失败 " + name + "：本机小应用没有删掉";
            hallRefresh();
            invalidate();
            return;
        }
        if (!RomLibrary.isOnlineId(id)) {
            /* 预置 ROM 随包发布，删了补不回来，这里只提示不真删。 */
            hallWarning = name + " 是预置游戏，不能移除";
            hallRefresh();
            invalidate();
            return;
        }
        if (library.remove(id)) hallWarning = "已移除 " + name + "（市场里可重新下载）";
        else hallWarning = "移除失败 " + name + "：本机 ROM 没有删掉";
        hallRefresh();
        invalidate();
    }

    /** A2: opening the panel freezes the game and drops every held button. */
    private void openPause() {
        if(screen==MENU)return;
        long now=SystemClock.uptimeMillis();
        syncPadState();
        pauseDialog.setSound(soundOn);
        pauseDialog.open();
        paused=true;lastTankStep=lastMove=now;
        remoteGames.pause(now);
        if(NesGameModule.isNes(screen))nes.pause(now);
        if(dexRuntime.isApp(screen))dexRuntime.pause(screen,now);
        resetController();
        invalidate();
    }

    /** A2: closing the panel means continue; only 返回大厅 leaves the game. */
    private void closePause() {
        long now=SystemClock.uptimeMillis();
        pauseDialog.close();
        paused=false;lastTankStep=lastMove=now;
        if(NesGameModule.isNes(screen))nes.resume(now);
        else if(dexRuntime.isApp(screen))dexRuntime.resume(screen,now);
        else if(screen>=RemoteMiniGames.TETRIS)remoteGames.resume(now);
        resetController();
        invalidate();
    }

    private void restartGame(long now) {
        pauseDialog.close();
        paused=false;over=false;tankWon=false;
        resetController();
        if(screen==SNAKE)startSnake();
        else if(screen==TANKS){tankLevel=1;startTanks();}
        else if(NesGameModule.isNes(screen)){nes.setRom(screen);nes.restart(now);invalidate();}
        else if(dexRuntime.isApp(screen)){dexRuntime.stop(screen);dexRuntime.start(screen,now);invalidate();}
        else{remoteGames.start(screen,now);invalidate();}
    }

    private void exitToHall() {
        pauseDialog.close();
        if(NesGameModule.isNes(screen))nes.stop();
        else if(dexRuntime.isApp(screen))dexRuntime.stop(screen);
        resetController();
        screen=MENU;paused=over=false;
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
        switch(pauseDialog.activate()){
            case PauseDialog.RESULT_CONTINUE: closePause(); break;
            case PauseDialog.RESULT_RESTART: restartGame(now); break;
            case PauseDialog.RESULT_EXIT_KEEP: exitToHall(); break;
            case PauseDialog.RESULT_EXIT_FRESH:
                /* 「返回大厅·重新」：先丢存档再退出，下次进游戏从标题画面开始。 */
                if(NesGameModule.isNes(screen))nes.discardState();
                exitToHall();
                break;
            case PauseDialog.RESULT_TOGGLE_SOUND:
                setGameSound(!soundOn);
                pauseDialog.setSound(soundOn);
                break;
            case PauseDialog.RESULT_TOGGLE_PAD:
                /* v0.2.5.2: 这一格就是一个显隐开关，同时管电视浮层与手机虚拟键。 */
                /* v0.2.5.4: 电视上管三键浮层，手机上管九键虚拟键。 */
                setPadOn(!padOnForDevice());
                break;
            case PauseDialog.RESULT_TOGGLE_PAD_STYLE:
                /* v0.2.5.2: 手机虚拟按键在方向键 / 摇杆之间切换（旧版切了没反应，因为改的是电视三态）。 */
                togglePadStickStyle();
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
            default: break;
        }
        invalidate();
    }

    /** B4: virtual buttons reuse the hardware key path, so the input layer never knows the source. */
    private void injectVirtualKey(int keyCode,boolean down) {
        if(NesGameModule.isNes(screen)){injectNesVirtualKey(keyCode,down);return;}
        int action=ArcadeInput.map(screen,keyCode,false);
        if(action==ArcadeInput.NONE)return;
        if(!down){
            input.release(VirtualPadInput.VIRTUAL_DEVICE,keyCode);
            if(screen>=RemoteMiniGames.TETRIS)remoteGames.onKeyUp(screen,action,SystemClock.uptimeMillis());
            return;
        }
        long now=SystemClock.uptimeMillis();
        input.press(VirtualPadInput.VIRTUAL_DEVICE,keyCode,action);
        dispatchAction(action,now);
        invalidate();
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
        int bit=NesGameModule.bit(keyCode,false);
        if(bit==NesGameModule.KEY_NONE)return;
        if(bit==NesGameModule.KEY_CANCEL){if(down)handleBack();return;}
        if(bit==NesGameModule.BIT_START){if(down){startDownAt=now;startPauseFired=false;}else startDownAt=0;}
        if(down)nes.onKeyDown(bit,now);else nes.onKeyUp(bit,now);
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
        phonePadDispatching = true;
        try {
            if (NesGameModule.isNes(screen)) return nesKeyDown(keyCode, event);
            return handleControllerKeyDown(keyCode, event);
        } finally {
            phonePadDispatching = false;
        }
    }

    /** v0.3.0.5：手机按键抬起——与按下同一套语义，同样不被浮层 / 弹窗拦截。 */
    private boolean handlePhonePadKeyUp(int keyCode, KeyEvent event) {
        phonePadDispatching = true;
        try {
            if (NesGameModule.isNes(screen)) return nesKeyUp(keyCode, event);
            return handleControllerKeyUp(keyCode, event);
        } finally {
            phonePadDispatching = false;
        }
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
     * v0.3.0.5：手机摇杆上报——同样是通用手柄语义。
     *
     * <p>轴值先写进 {@link GamepadInput} 供 game 循环取用；屏幕需要「方向跳格」
     * （大厅、小游戏、设置页）时再补一个方向动作。派发期间置 {@link #phonePadDispatching}，
     * 于是暂停面板、卡片菜单等浮层都不会把这方向吞成自己的焦点操作。
     */
    private void applyPhonePadAxis(float x, float y) {
        phonePadAxisX = x;
        phonePadAxisY = y;
        gamepadInput.setLeftAxis(x, y);
        boolean discrete = !NesGameModule.isNes(screen)
                && screen != TANKS
                && screen != RemoteMiniGames.PLANE_WARS
                && screen != RemoteMiniGames.BRICK_BREAKER;
        if (discrete) {
            int next = axisDirection(x, y);
            if (next != -1 && next != navigationDirection) {
                int action = ArcadeInput.map(screen, next, true);
                if (action != ArcadeInput.NONE) {
                    phonePadDispatching = true;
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
        if ("pause".equals(action)) {
            if (pauseDialog.visible()) {
                phonePadPauseHeld = true;
                return;
            }
            if (screen == MENU) {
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
    private boolean handlePhonePadTouch(MotionEvent event) {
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

    public void settingsToggleSound() { setGameSound(!soundOn); }
    public void settingsToggleKeyDebug() {
        prefs.edit().putBoolean("key_debug", !keyDebugOn()).apply();
        syncPadState();
        invalidate();
    }
    public void settingsTogglePadStick() { togglePadStickStyle(); }
    public void settingsTogglePhonePad() { setPhonePadService(!phonePadServiceOn); }
    public void settingsToggleAccelerator() { library.toggleAccelerator(); invalidate(); }
    public void drawSettingsTopBar(Canvas c) { drawTopBar(c); }

    private static final class Bullet {
        float x,y,angle; boolean fromPlayer;
        Bullet(float x,float y,float angle,boolean fromPlayer) { this.x=x;this.y=y;this.angle=angle;this.fromPlayer=fromPlayer; }
    }
    private static final class Enemy {
        float x,y,angle; float cooldown;
        Enemy(float x,float y) { this.x=x;this.y=y;this.cooldown=20; }
    }
}
