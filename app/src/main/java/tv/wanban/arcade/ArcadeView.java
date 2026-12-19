package tv.wanban.arcade;

import static tv.wanban.arcade.UiTokens.*;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.hardware.input.InputManager;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.Random;

/** A compact, dependency-free TV arcade screen and first two games. */
final class ArcadeView extends View {
    private final java.text.SimpleDateFormat clockFormat=new java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault());
    private String clockText="";
    private long clockMinute=-1;
    private static final int MENU = 0, SNAKE = 1, TANKS = 2;
    private static final float W = 1280, H = 720;
    /* v0.3.0：本类不再就地定义颜色，全部取自 {@link UiTokens}（唯一 token 源）。 */
    private final Paint p = new Paint(3);
    private final SharedPreferences prefs;
    private final Random random = new Random();
    private final GamepadInput gamepadInput = new GamepadInput();
    private final RemoteMiniGames remoteGames = new RemoteMiniGames();
    private int screen = MENU, selected = 0, highScore;

    // Startup self-check banner: empty when every card matches the game it launches.
    private String hallWarning = "";

    // Hall scroll: the card list is taller than one screen, so it scrolls vertically.
    private static final float MENU_TOP = CONTENT_TOP - 20f, MENU_BOTTOM = CONTENT_BOTTOM,
            MENU_DRAG_SLOP = 22f * BOARD_TO_DESIGN;

    /*
     * v4（C 板）：大厅排版全部按画板坐标换算。顶部 88px 导航、页面标题 (128,104)、
     * 副标题 (128,152)，卡片区从 SECTION_HEAD_GAP 之上开始。
     */
    private static final float PAGE_TITLE_Y = 104f * BOARD_TO_DESIGN;
    private static final float PAGE_SUB_Y = 152f * BOARD_TO_DESIGN;
    private static final float PAGE_TITLE_SIZE = 56f * BOARD_TO_DESIGN;
    private static final float PAGE_SUB_SIZE = 26f * BOARD_TO_DESIGN;
    private static final float NAV_TEXT_SIZE = 32f * BOARD_TO_DESIGN;
    private static final float BRAND_TEXT_SIZE = 34f * BOARD_TO_DESIGN;

    /** 当前 Tab 的滚动窗口上沿：v4 统一从顶部导航下沿开始，标题与卡片一起滚。 */
    private float menuTop() {
        return TOPBAR_H;
    }
    private float menuScroll, menuDownY, menuLastY;
    private boolean menuDragging;
    private final GameViewport viewport = new GameViewport();
    private final ArcadeInput input = new ArcadeInput();
    private long repeatAt;
    private int repeatAction = -1, pointerDownScreen = -1, pointerDownCard = -1;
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

    // ④: on a television an NES session gets a focusable handset overlay, because a
    // remote has no A/B/START/SELECT and no touch surface. Phone play keeps virtualPad.
    private final TvGamepadOverlay tvPad = new TvGamepadOverlay();
    private final TvGamepadOverlay.Sink tvPadSink = new TvGamepadOverlay.Sink() {
        @Override public void onPadKey(int keyCode, boolean down) { injectNesVirtualKey(keyCode, down); }

        /* v0.2.5.4: 浮层上的「关闭」= 把电视这一套虚拟按键关掉并记住。 */
        @Override public void onPadOff() { closeTvPad(); }
    };
    private boolean television;
    /* ④: 自动 / 强制开 / 强制关 三态，外加一个"当前有没有真手柄"的实时探测结果。 */
    private int tvPadMode = TvPadPolicy.MODE_AUTO;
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
    /* v0.2.5.1: 大厅三 Tab 的纯逻辑（Tab/焦点/收藏/命中），绘制与按键只做转发。 */
    private final HallModel hall;
    /* v0.2.5.1: 市场卡片的下载介绍卡（未下载/下载中/就绪/失败 四态）。 */
    private final DownloadIntroCard intro = new DownloadIntroCard();
    /* v0.2.5.2: 大厅菜单键呼出的卡片详情（收藏/取消收藏 · 进入游戏 · 移除游戏）。 */
    private final GameCardMenu cardMenu = new GameCardMenu();
    /* v0.2.5.2: 两套虚拟按键（电视浮层 / 手机虚拟键）共用的显隐开关，落盘 pad_on。 */
    /* v0.2.5.4: 电视三键浮层与手机九键虚拟键彻底分家，各一个开关、各一个落盘 key。 */
    private boolean phonePadOn = true;
    private boolean tvPadOn = false;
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

    ArcadeView(Context context) {
        super(context);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        prefs = context.getSharedPreferences("wanban_local", Context.MODE_PRIVATE);
        highScore = prefs.getInt("snake_best", 0);
        remoteGames.setPreferences(prefs);
        nes = new NesGameModule(context);
        library = RomLibrary.load(context);
        library.setTarget(this);
        hall = new HallModel(prefs.getString("fav_ids", null));
        /* v0.2.5.6（1219 反馈 2）：全新安装默认静音、电视三键浮层默认收起。
         * getBoolean 只在没落盘过时取默认值，老配置一律保持原样，不被这次改动覆盖。 */
        soundOn = prefs.getBoolean("sound_on", false);
        /* v0.2.5.2: 虚拟按键显隐与手机按键样式（方向键/摇杆）都跨游戏保留。 */
        /* v0.2.5.4: 两套虚拟按键各记各的开关；手机开关首次升级时沿用旧的 pad_on。 */
        phonePadOn = prefs.getBoolean("phone_pad_on", prefs.getBoolean("pad_on", true));
        tvPadOn = prefs.getBoolean("tv_pad_shown", false);
        virtualPad.setMode(prefs.getInt("pad_mode", VirtualPadInput.MODE_DPAD));
        nes.setSound(soundOn);
        hallRefresh();
        virtualPad.setEnabled(VirtualPadInput.shouldActivate(context));
        television = !VirtualPadInput.shouldActivate(context);
        tvPadMode = TvPadPolicy.initialMode(prefs.getInt("tv_pad_mode", TvPadPolicy.UNKNOWN),
                prefs.contains("tv_pad_on"), prefs.getBoolean("tv_pad_on", true));
        gamepadPresent = hasPhysicalGamepad();
        hallWarning = runHallSelfCheck(context);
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
        else if (screen >= RemoteMiniGames.TETRIS) remoteGames.draw(raw, screen, now);
        else {
            drawMenu(raw);
            if (intro.visible()) drawIntroCard(raw);
            /* v0.2.5.2: 大厅卡片详情的覆盖层，画在介绍卡之后。 */
            if (cardMenu.visible()) drawCardMenu(raw);
        }
        if (screen != MENU && GameCatalog.mouse(screen)) drawMouseButtons(raw);
        if (screen != padScreen) {
            padScreen = screen; virtualPad.configure(screen); tvPad.reset();
            tvPadHeldKeys.clear();
            gamepadPresent = hasPhysicalGamepad();
            syncPadState();
        }
        /* v0.2.5.6（1219 反馈 1）：菜单键的 START 由这里按时自动抬手，与按住时长无关。 */
        tickMenuTap(SystemClock.uptimeMillis());
        /* v0.2.5.4: 长按 500ms 的统一计时 —— START 呼出暂停面板、卡片呼出详情。 */
        hookKeyHold();
        if (!pauseDialog.visible()) {
            /* v0.2.5.4: 电视只画三键浮层，手机只画九键虚拟键，两个开关各管各的。 */
            if (phonePadVisible()) virtualPad.draw(raw, false);
            if (tvPadVisible()) tvPad.draw(raw, keyDebugOn());
        }
        pauseDialog.draw(raw);
        hallExit.draw(raw);
        raw.restore();
        postInvalidateDelayed(32);
    }

    private void drawMenu(Canvas c) {
        hallRefresh();
        drawTopBar(c);
        menuScroll = Math.max(0f, Math.min(menuLimit(), menuScroll));
        int stack = c.save();
        c.clipRect(0f, menuTop(), W, MENU_BOTTOM);
        c.translate(0f, -menuScroll);
        drawPageHead(c);
        if (hall.tab() == HallModel.TAB_SETTINGS) drawSettingsRows(c);
        else if (hall.tab() == HallModel.TAB_MINE) drawSections(c);
        else drawMarketGrid(c);
        c.restoreToCount(stack);
        drawMenuScrollbar(c);
        /* v0.2.5.2: 下载在后台跑完也要把介绍卡/卡片状态拉齐，不能停在「下载中」。 */
        syncIntroCard();
        /* v4：大厅不再有底部分类 tiles 与提示条，只有设置页保留状态行。 */
        if (hall.tab() == HallModel.TAB_SETTINGS) drawMenuFooter(c);
    }

    /**
     * v4（C 板）：顶部 88px 横向导航。
     *
     * <p>44×44 主色圆角 logo + 品牌字 + 三项一级入口 + 右上时钟；选中项白字 +
     * 48×3 主色下划线，焦点用中性浮起底托住，不再整块主色实心，与 v4 语言一致。
     */
    private void drawTopBar(Canvas c) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(TOPBAR_BG);
        c.drawRect(0f, 0f, W, TOPBAR_H, p);
        p.setColor(TOPBAR_LINE);
        c.drawRect(0f, TOPBAR_H - TOPBAR_LINE_H, W, TOPBAR_H, p);
        p.setColor(PRIMARY);
        c.drawRoundRect(TOPBAR_LOGO_X, TOPBAR_LOGO_Y, TOPBAR_LOGO_X + TOPBAR_LOGO_SIZE,
                TOPBAR_LOGO_Y + TOPBAR_LOGO_SIZE, TOPBAR_LOGO_RADIUS, TOPBAR_LOGO_RADIUS, p);
        textCenter(c, "玩", TOPBAR_LOGO_X + TOPBAR_LOGO_SIZE / 2f,
                TOPBAR_LOGO_Y + TOPBAR_LOGO_SIZE / 2f + TOPBAR_LOGO_TEXT * 0.36f,
                TOPBAR_LOGO_TEXT, TEXT_PRIMARY, true);
        text(c, "玩伴 TV", TOPBAR_BRAND_X, TOPBAR_TEXT_Y, BRAND_TEXT_SIZE, TEXT_PRIMARY, true);
        float pad = TOPBAR_HIT_PAD;
        for (int i = 0; i < HallModel.TAB_COUNT; i++) {
            float left = navItemLeft(i), w = navItemWidth(i);
            boolean on = hall.tab() == i, focused = on && hall.tabFocused();
            if (focused) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(SURFACE_ELEVATED);
                c.drawRoundRect(left - pad, TOPBAR_TEXT_Y - NAV_TEXT_SIZE,
                        left + w + pad, TOPBAR_TEXT_Y + pad * 0.6f,
                        RADIUS_CARD, RADIUS_CARD, p);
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

    private float navItemLeft(int tab) {
        int index = Math.max(0, Math.min(HallModel.TAB_COUNT - 1, tab));
        return index == 0 ? TOPBAR_ITEM_X_0 : index == 1 ? TOPBAR_ITEM_X_1 : TOPBAR_ITEM_X_2;
    }

    /** 顶部导航命中：项宽度按实际文字量算，左右各留 TOPBAR_HIT_PAD；没命中返回 -1。 */
    private int hallTabAt(float x, float y) {
        if (y < 0f || y > TOPBAR_H) return -1;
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
            return "共 " + hall.ids().length + " 款游戏 · 收藏后进入「我的游戏」";
        int total = hall.ids().length, fav = hall.favoriteCount();
        return "共 " + total + " 款游戏 · 收藏 " + fav + " 款 · 其余 " + (total - fav) + " 款";
    }

    /* v0.2.6.4: 左侧竖排 rail 已被顶部横向导航取代，相关绘制整体移除。 */

    /* v0.2.5.3: 网页游戏没有 ROM，卡片第二行写它们自己的操作方式。 */
    private String cardSubtitle(int gameId) {
        return WebGameModule.isWeb(gameId) ? WebGameModule.cardText(gameId) : library.cardText(gameId);
    }

    /**
     * v4（C 板）：「我的游戏」页 —— 「收藏」置顶 + 「全部」两区，两区标题右侧都带数量。
     * 收藏为空时整区不画，「全部」区直接上移到卡片区顶部。
     */
    private void drawSections(Canvas c) {
        int[] ids = hall.ids();
        if (ids.length == 0) {
            text(c, "这一栏还是空的：到「市场」按 OK 收藏游戏",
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
        p.setStyle(Paint.Style.FILL);
        p.setColor(base);
        c.drawRoundRect(cx, cy, cx + cw, cy + ch,
                GameCatalog.COVER_RADIUS, GameCatalog.COVER_RADIUS, p);
        drawCoverName(c, name, cx, cy, liftColor(base));
        /* 封面 8% 黑蒙层：保证角标与水印名压在封面上仍然读得清。 */
        p.setColor(0x14000000);
        c.drawRoundRect(cx, cy, cx + cw, cy + ch,
                GameCatalog.COVER_RADIUS, GameCatalog.COVER_RADIUS, p);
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
        if (kind == HallModel.KIND_WEB) return SUCCESS;
        return ACCENT;
    }

    /**
     * v4 支持方式图标组：顺序固定 遥控器 / 手柄 / 键盘 / 鼠标，每枚 32×32、间距 6，
     * 右对齐到封面右下角内缩 DEVICE_INSET；不支持的方式画灰态，不再整枚隐藏。
     */
    private void drawSupportIcons(Canvas c, int mask, float right, float bottom) {
        int[] kinds = {GameCatalog.REMOTE, GameCatalog.GAMEPAD,
                GameCatalog.KEYBOARD, GameCatalog.MOUSE};
        float icon = GameCatalog.DEVICE_ICON, gap = GameCatalog.DEVICE_GAP;
        float left = right - (kinds.length * icon + (kinds.length - 1) * gap);
        float top = bottom - icon;
        for (int i = 0; i < kinds.length; i++) {
            drawSupportIcon(c, kinds[i], left + i * (icon + gap), top, icon,
                    (mask & kinds[i]) != 0);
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
        String version = BuildConfig.VERSION_NAME;
        boolean accelerator = library.accelerator();
        boolean keyDebug = keyDebugOn();
        /* v0.2.5.2: 这一行显示的是手机虚拟按键的样式，来源改成 virtualPad 自己的模式。 */
        boolean stick = virtualPad.mode() == VirtualPadInput.MODE_JOYSTICK;
        boolean focusOnRow = !hall.tabFocused();
        for (int row = 0; row < SettingsPage.ROW_COUNT; row++) {
            float top = SettingsPage.rowTop(row);
            boolean on = focusOnRow && hall.cardIndex() == row;
            card(c, CONTENT_LEFT, top, CONTENT_W, SettingsPage.rowHeight(), on);
            float baseline = top + SettingsPage.rowHeight() / 2f + TYPE_BODY * 0.36f;
            text(c, SettingsPage.title(row), CONTENT_LEFT + 16f, baseline, TYPE_BODY, TEXT_PRIMARY, on);
            text(c, SettingsPage.value(row, version, accelerator, keyDebug, soundOn, stick),
                    CONTENT_LEFT + 596f, baseline, TYPE_BODY, on ? PRIMARY : TEXT_SECONDARY, on);
        }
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
        intro.sync(library.state(id), library.percent(id), library.error(id));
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

    private void scrollMenu(float delta) {
        float limit = menuLimit();
        if (limit <= 0f) return;
        float next = Math.max(0f, Math.min(limit, menuScroll + delta));
        if (next != menuScroll) { menuScroll = next; invalidate(); }
    }

    private void drawMenuScrollbar(Canvas c) {
        float limit = menuLimit();
        if (limit <= 0f) return;
        float barTop = menuTop();
        float track = MENU_BOTTOM - barTop;
        float span = Math.max(track, hallContentHeight() - barTop);
        float thumb = Math.max(72f, track * (track / span));
        float top = barTop + (track - thumb) * (menuScroll / limit);
        float barLeft = CONTENT_RIGHT + 4f, barRight = barLeft + SCROLLBAR_W;
        /* v0.3.0: 滚动条轨道走 OUTLINE_SOFT，圆角走 UNIT × 1.5。 */
        p.setColor(OUTLINE_SOFT);
        c.drawRoundRect(barLeft, barTop, barRight, MENU_BOTTOM, UNIT * 1.5f, UNIT * 1.5f, p);
        p.setColor(PRIMARY);
        c.drawRoundRect(barLeft, top, barRight, top + thumb, UNIT * 1.5f, UNIT * 1.5f, p);
    }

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
        text(c, "贪吃蛇", 130, 102, 32, PRIMARY, true);
        text(c, "分数  " + snakeScore + "     最高分  " + highScore, 640, 100, 20, TEXT_PRIMARY, false);
        drawClock(c, 1110, 100);
        float left = 184, top = 132, cw = 38, ch = 36;
        p.setColor(BACKGROUND); c.drawRoundRect(left - 8, top - 8, left + 24*cw + 8, top + 14*ch + 8, 18, 18, p);
        for (int i = 0; i < 24 * 14; i++) {
            float x = left + (i % 24) * cw, y = top + (i / 24) * ch;
            p.setColor(i == food ? ACCENT : (snake.contains(i) ? PRIMARY : SURFACE_ELEVATED));
            float inset = i == food || snake.contains(i) ? 3 : 13;
            c.drawRoundRect(x + inset, y + inset, x + cw - inset, y + ch - inset, 7, 7, p);
        }
        if (keyDebugOn())
            text(c, "方向键 / WASD 移动    OK / Enter 暂停    Esc / 返回回大厅", 300, 650, 19, TEXT_MUTED, false);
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
        p.setColor(BACKGROUND); c.drawRect(0, 0, W, H, p);
        p.setColor(OUTLINE); p.setStrokeWidth(1);
        for (int x=40;x<1240;x+=48) c.drawLine(x,90,x,650,p);
        for (int y=100;y<650;y+=48) c.drawLine(40,y,1240,y,p);
        text(c,"坦克大战",40,58,28,ACCENT,true);
        if(keyDebugOn())
            text(c,"第 "+tankLevel+" / 6 关 · 四方向移动 · J / 空格开火 · P / START 暂停",270,56,18,TEXT_PRIMARY,false);
        block(c,540,275); block(c,588,275); block(c,540,323); block(c,780,420);
        if(!paused&&!over) updateTanks(now); else lastTankStep=now;
        tank(c,playerX,playerY,playerAngle,PRIMARY,true);
        for(Enemy enemy:enemies) tank(c,enemy.x,enemy.y,enemy.angle,ACCENT,false);
        for(Bullet bullet:bullets){p.setColor(ACCENT);c.drawCircle(bullet.x,bullet.y,7,p);}
        if(keyDebugOn())
            text(c,"目标剩余 "+enemies.size()+" · Esc / 返回回大厅",40,685,18,TEXT_MUTED,false);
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
        p.setColor(OUTLINE); c.drawRoundRect(x, y, x+42, y+42, 6, 6, p);
        p.setColor(SURFACE_ELEVATED); c.drawRect(x+4,y+4,x+38,y+9,p);
    }
    private void tank(Canvas c, float x, float y, float a, int color, boolean player) {
        c.save(); c.rotate((float)Math.toDegrees(a), x, y);
        p.setColor(color); c.drawRoundRect(x-22,y-19,x+22,y+19,8,8,p);
        p.setColor(BACKGROUND); c.drawRoundRect(x-25,y-22,x-14,y+22,4,4,p); c.drawRoundRect(x+14,y-22,x+25,y+22,4,4,p);
        p.setColor(player ? TEXT_PRIMARY : ACCENT); c.drawCircle(x,y,10,p);
        p.setColor(ACCENT); c.drawRoundRect(x+3,y-4,x+37,y+4,3,3,p);
        c.restore();
    }

    private void panel(Canvas c, float l, float t, float r, float b) { p.setColor(SURFACE); c.drawRoundRect(l,t,r,b,24,24,p); }
    private void overlay(Canvas c, String title, String hint) {
        p.setColor(SCRIM); c.drawRoundRect(390, 260, 890, 460, 22, 22, p);
        textCenter(c, title, W / 2f, 335, 34, TEXT_PRIMARY, true);
        textCenter(c, hint, W / 2f, 395, 18, PRIMARY, false);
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

    /** ④: the handset overlay only exists for NES on a big screen. */
    private boolean tvPadAvailable() {
        return television && NesGameModule.isNes(screen);
    }

    /**
     * v0.2.5.4 回归修复：电视浮层的显隐只认 tv_pad_shown 这一个开关。
     * 0.2.5.3 里它被 TvPadPolicy 的自动判定掐着（检测到"手柄/遥控器"就当有手柄而不画），
     * 电视上的遥控器本身常被认成 gamepad，于是浮层再也不出来 —— 这就是"TV 上不能显示"的根因。
     */
    private boolean tvPadVisible() {
        return tvPadOn && tvPadAvailable() && !pauseDialog.visible();
    }

    /** v0.2.5.4: 手机虚拟键的显隐只看 phone_pad_on，跨游戏记住。 */
    private boolean phonePadVisible() {
        return phonePadOn && !television && screen > 0 && !pauseDialog.visible();
    }

    /** v0.2.5.4: 暂停面板那一格开关，操作的是"当前设备"这一套。 */
    private boolean padOnForDevice() { return television ? tvPadOn : phonePadOn; }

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
    void onGamepadChanged() {
        gamepadPresent = hasPhysicalGamepad();
        syncPadState();
        invalidate();
    }

    /** v0.2.5.2: 暂停面板「按键样式」显示的是手机虚拟按键当前模式（方向键 / 摇杆）。 */
    private boolean padShown() { return virtualPad.mode() == VirtualPadInput.MODE_JOYSTICK; }

    /**
     * v0.2.5.4: 显隐开关按设备分开落盘 —— 电视写 tv_pad_shown，手机写 phone_pad_on，
     * 互不覆盖；两套都跨游戏记住，都从暂停面板这一格进。
     */
    private void setPadOn(boolean on) {
        if (television) {
            tvPadOn = on;
            prefs.edit().putBoolean("tv_pad_shown", on).apply();
        } else {
            phonePadOn = on;
            prefs.edit().putBoolean("phone_pad_on", on).apply();
        }
        syncPadState();
        resetController();
        invalidate();
    }

    /** v0.2.5.4: 电视三键浮层上的「关闭」—— 关掉这一套并记住，下次进游戏不再出现。 */
    private void closeTvPad() {
        tvPadOn = false;
        prefs.edit().putBoolean("tv_pad_shown", false).apply();
        syncPadState();
        resetController();
        invalidate();
    }

    /** v0.2.5.4: 暂停面板与当前设备的虚拟按键状态对齐（可用性/样式/开关/布局）。 */
    private void syncPadState() {
        pauseDialog.setPad(tvPadAvailable(), padShown(), padOnForDevice(), phoneLayout());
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

    /** ④: 手动值优先——用户在暂停面板切过就不再用自动判定结果。 */
    private void setTvPadMode(int mode) {
        tvPadMode = TvPadPolicy.normalize(mode);
        prefs.edit().putInt("tv_pad_mode", tvPadMode).apply();
        syncPadState();
        resetController();
        invalidate();
    }

    /** ⑤: 大厅返回键先弹「取消 / 退出」。 */
    private boolean handleHallBack() {
        if (hallExit.isVisible()) {
            hallExit.close();
            invalidate();
            return true;
        }
        hallExit.open();
        invalidate();
        return true;
    }

    /** ⑤: MainActivity 注入"真正退出应用"的动作，View 自己不持有 Activity。 */
    void setExitHost(Runnable host) {
        exitHost = host;
    }

    boolean isHallExitVisible() {
        return hallExit.isVisible();
    }

    /** ⑤: 确认框自己的按键语义——左右换项、OK 确认、返回键当取消。 */
    private void handleHallExitKey(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            hallExit.close();
            invalidate();
            return;
        }
        if (isDirection(keyCode)) {
            hallExit.move(keyCode);
            invalidate();
            return;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            activateHallExit();
        }
    }

    private void handleHallExitTouch(MotionEvent event, float x, float y) {
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            int item = hallExit.itemAt(x, y);
            if (item >= 0) {
                hallExit.select(item);
                activateHallExit();
            }
        } else if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            int item = hallExit.itemAt(x, y);
            if (item >= 0) {
                hallExit.select(item);
                invalidate();
            }
        }
    }

    private void activateHallExit() {
        int result = hallExit.activate();
        hallExit.close();
        invalidate();
        if (result == HallExitPrompt.RESULT_EXIT && exitHost != null) exitHost.run();
    }

    boolean handleBack() {
        /* A5.2: 大厅里还有下载在飞时，返回键先取消下载，而不是弹退出确认。 */
        if(screen==MENU&&library.cancelAll()){invalidate();return true;}
        if(hallExit.isVisible()){hallExit.close();invalidate();return true;}
        if(pauseDialog.visible()){closePause();return true;}
        if(screen==MENU)return handleHallBack();
        openPause();
        return true;
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        lastKeyCode=keyCode;
        if(hallExit.isVisible()){handleHallExitKey(keyCode);return true;}
        if(cardMenu.visible()){handleCardMenuKey(keyCode);return true;}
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
        /* v0.2.5.6（1219 反馈 3）：电视三键浮层可见时，遥控器的方向键与确认键交给浮层挪焦点/注入，
         * 游戏这一侧暂时收不到。想恢复操作就选中「关闭」按确认，浮层收起后遥控器立刻直连游戏。
         * 真手柄事件不走这条路，仍旧直通游戏。 */
        if(tvPadKeyDown(keyCode,event))return true;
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
        boolean controller=GamepadInput.isControllerKeyEvent(event);
        boolean controllerHandled=controller && gamepadInput.onKeyDown(event);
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
        boolean remote=screen>=RemoteMiniGames.TETRIS && !NesGameModule.isNes(screen);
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

    /* v0.2.5.6（1219 反馈 3）：被电视三键浮层吃掉的遥控器按键，抬手时要配对还给浮层。 */
    private final java.util.HashSet<Integer> tvPadHeldKeys = new java.util.HashSet<>();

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

    /** v0.2.5.6: 浮层认的方向键/确认键这一族。 */
    private boolean isTvPadNavKey(int keyCode){
        switch(keyCode){
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:return true;
            default:return false;
        }
    }

    /**
     * v0.2.5.6（1219 反馈 3）：浮层可见时，遥控器方向键挪焦点、确认键注入当前格。
     * 这一路会暂时顶掉游戏操作，是用户明确接受的取舍：选中「关闭」按确认后浮层收起，遥控器恢复直连。
     */
    private boolean tvPadKeyDown(int keyCode,KeyEvent event){
        if(!tvPadVisible())return false;
        if(GamepadInput.isControllerKeyEvent(event))return false;
        if(event.getRepeatCount()>0)return isTvPadNavKey(keyCode);
        switch(keyCode){
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_UP:tvPad.moveFocus(-1,tvPadSink);break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_DOWN:tvPad.moveFocus(1,tvPadSink);break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:tvPad.confirm(true,tvPadSink);break;
            default:return false;
        }
        tvPadHeldKeys.add(keyCode);
        invalidate();
        return true;
    }

    /** v0.2.5.6（1219 反馈 3）：抬手配对 —— 只有被浮层吃过的键在这里收尾。 */
    private boolean tvPadKeyUp(int keyCode,KeyEvent event){
        if(!tvPadHeldKeys.remove(keyCode))return false;
        if(tvPadVisible()&&!GamepadInput.isControllerKeyEvent(event)){
            switch(keyCode){
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:tvPad.confirm(false,tvPadSink);break;
                default:break;
            }
        }
        invalidate();
        return true;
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
        if(pauseDialog.visible())return handlePauseAction(action,now);
        if(action==KeyEvent.KEYCODE_BACK)return handleBack();
        /* v0.2.5.1: 游戏内菜单键不再直接开面板 —— 短按透传 START，长按 500ms 才呼出（tickStartHold）。 */
        if(screen==MENU){
            if(action==KeyEvent.KEYCODE_DPAD_CENTER){startSelected();return true;}
            if(isDirection(action)){moveMenuSelection(action);return true;}
            return false;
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
        return remoteGames.onKeyDown(screen,action,now);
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
            available.add(id);
        }
        return HallModel.order(registered,hall.favorites(),available);
    }

    /** 「市场」：在线 ROM 白名单的全部条目，含已就绪（就绪卡给的是「进入游戏」）。 */
    private int[] hallMarketIds() {
        ArrayList<Integer> ids=new ArrayList<>();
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
            activateSettingRow(hall.cardIndex());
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
            /* v0.2.5.4: 3 款网页游戏（小恐龙 / GamesOnTV / Surf；17 Flappy Bird 已下架）—— 主路径内嵌 WebView，失败才退到系统浏览器。 */
            if(!WebGameModule.openEmbedded(getContext(),screen))WebGameModule.openExternal(getContext(),screen);
            screen=MENU;
        }
        else remoteGames.start(screen,SystemClock.uptimeMillis());
        invalidate();
    }

    private void handleIntroAction() {
        int id=intro.gameId();
        switch(intro.activate()){
            case DownloadIntroCard.ACT_DOWNLOAD:
            case DownloadIntroCard.ACT_RETRY:
                library.prepare(id);
                intro.sync(library.state(id),library.percent(id),library.error(id));
                break;
            case DownloadIntroCard.ACT_CANCEL:
                library.cancel(id);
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

    private void activateSettingRow(int row) {
        if(SettingsPage.action(row)==SettingsPage.ACTION_CHECK_UPDATE){
            hallWarning="当前版本 v"+BuildConfig.VERSION_NAME+"（已是最新）";
            invalidate();
            return;
        }
        if(!SettingsPage.toggle(row))return;
        if(row==SettingsPage.ROW_ACCELERATOR)library.toggleAccelerator();
        else if(row==SettingsPage.ROW_KEY_DEBUG){
            /* v0.2.5.4: 默认关；开/关互切必须与 keyDebugOn() 用同一个默认值。 */
            prefs.edit().putBoolean("key_debug",!prefs.getBoolean("key_debug",false)).apply();
            syncPadState();
        }
        else if(row==SettingsPage.ROW_SOUND)setGameSound(!soundOn);
        /* v0.2.5.2: 设置页这一行改的是手机虚拟按键样式，和暂停面板同一套状态。 */
        else if(row==SettingsPage.ROW_PAD_STYLE)togglePadStickStyle();
        invalidate();
    }

    private void moveMenuSelection(int key) {
        if(intro.visible()){
            if(key==KeyEvent.KEYCODE_DPAD_LEFT)intro.moveLeft();
            else if(key==KeyEvent.KEYCODE_DPAD_RIGHT)intro.moveRight();
            invalidate();
            return;
        }
        if(key==KeyEvent.KEYCODE_DPAD_LEFT)hall.moveLeft();
        else if(key==KeyEvent.KEYCODE_DPAD_RIGHT)hall.moveRight();
        else if(key==KeyEvent.KEYCODE_DPAD_UP)hall.moveUp();
        else if(key==KeyEvent.KEYCODE_DPAD_DOWN)hall.moveDown();
        selected=hall.cardIndex();
        scrollToSelected();
        invalidate();
    }

    private float hallContentHeight() {
        if(hall.tab()==HallModel.TAB_SETTINGS)
            return SettingsPage.rowTop(SettingsPage.ROW_COUNT-1)+SettingsPage.rowHeight();
        /* v0.2.6.4: 分区页的分区标题会占额外高度，按实例几何算真实内容高度。 */
        return hall.contentHeight();
    }

    /* Keep the focused card inside the visible window while the hall scrolls. */
    private void scrollToSelected() {
        float top,bottom,limit=menuLimit();
        if(hall.tab()==HallModel.TAB_SETTINGS){
            top=SettingsPage.rowTop(hall.cardIndex());
            bottom=top+SettingsPage.rowHeight();
        }else{
            top=hall.cardY(hall.cardIndex());
            bottom=top+GameCatalog.CARD_H;
        }
        float winTop=menuTop();
        if(top-menuScroll<winTop+12f)menuScroll=Math.max(0f,Math.min(limit,top-winTop-12f));
        else if(bottom-menuScroll>MENU_BOTTOM-12f)menuScroll=Math.max(0f,Math.min(limit,bottom-MENU_BOTTOM+12f));
    }
    @Override public boolean onKeyUp(int key,KeyEvent event) {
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
        /* v0.2.5.6（1219 反馈 3）：被浮层吃掉的遥控器方向键/确认键，抬手也必须由浮层收尾。 */
        if(tvPadKeyUp(key,event))return true;
        if(NesGameModule.isNes(screen)&&!pauseDialog.visible())return nesKeyUp(key,event);
        boolean controller=GamepadInput.isControllerKeyEvent(event);
        boolean handled=gamepadInput.onKeyUp(event);
        input.release(event.getDeviceId(),key);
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
            if(event.getActionMasked()==MotionEvent.ACTION_SCROLL && screen==MENU){
                scrollMenu(-event.getAxisValue(MotionEvent.AXIS_VSCROLL)*70f);
                return true;
            }
            if(event.getActionMasked()==MotionEvent.ACTION_HOVER_MOVE || event.getActionMasked()==MotionEvent.ACTION_MOVE)
                return pointerMove(event) || super.onGenericMotionEvent(event);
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
        if(event.isFromSource(InputDevice.SOURCE_MOUSE))return pointerMove(event) || super.onHoverEvent(event);
        return super.onHoverEvent(event);
    }
    private boolean pointerMove(MotionEvent event) {
        if(pauseDialog.visible())return true;
        viewport.resize(getWidth(),getHeight());
        float x=viewport.x(event.getX()),y=viewport.y(event.getY());
        /* v0.2.5.1: 悬停命中也按当前 Tab 走 hall，避免三 Tab 下高亮落到别的列表。 */
        if(screen==MENU){int card=cardAtHall(x,y);if(card>=0){selected=card;invalidate();}return true;}
        if(NesGameModule.isNes(screen))return true;
        return remoteGames.onPointerMove(screen,x,y);
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        boolean mouse=event.isFromSource(InputDevice.SOURCE_MOUSE);
        boolean touch=event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN);
        if(!mouse&&!touch)return super.onTouchEvent(event);
        viewport.resize(getWidth(),getHeight());
        float x=viewport.x(event.getX()),y=viewport.y(event.getY());
        if(hallExit.isVisible()){handleHallExitTouch(event,x,y);return true;}
        if(cardMenu.visible()){handleCardMenuTouch(event,x,y);return true;}
        if(pauseDialog.visible()){handlePauseTouch(event,x,y);return true;}
        /* v0.2.5.4: 两套虚拟按键各按各的开关接触摸；电视三键浮层在触摸/鼠标下也能点。 */
        if(tvPadVisible()&&tvPad.handleTouch(x,y,event.getActionMasked(),tvPadSink)){invalidate();return true;}
        if(phonePadVisible()&&virtualPad.handleTouch(event,viewport,virtualSink))return true;
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                if(mouse&&!event.isButtonPressed(MotionEvent.BUTTON_PRIMARY))return false;
                requestFocus();pointerDown=true;pointerDownScreen=screen;
                pointerDownTab=(screen==MENU&&!intro.visible())?hallTabAt(x,y):-1;
                pointerDownCard=pointerDownTab>=0?-3:(intro.visible()?-2:cardAtHall(x,y));
                menuDownY=menuLastY=y;menuDragging=false;
                /* v0.2.5.4: 手指按在游戏卡片上就进入长按监视，500ms 后弹详情（hookKeyHold）。 */
                if(screen==MENU&&pointerDownCard>=0)armCardHold(true);else clearCardHold();
                pointerMove(event);return true;
            case MotionEvent.ACTION_MOVE:
                if(screen==MENU){
                    if(Math.abs(y-menuDownY)>MENU_DRAG_SLOP)menuDragging=true;
                    if(menuDragging){clearCardHold();scrollMenu(menuLastY-y);menuLastY=y;return true;}
                }
                return pointerMove(event) || pointerDown;
            case MotionEvent.ACTION_UP:
                if(!pointerDown)return false;
                pointerDown=false;
                if(menuDragging){menuDragging=false;return true;}
                if(screen!=pointerDownScreen)return true;
                if(screen==MENU){
                    /* v0.2.5.4: 长按已经弹过卡片详情，抬手就不要再进游戏。 */
                    boolean longFired=cardHoldFired;
                    clearCardHold();
                    if(longFired)return true;
                    /* v0.2.5.1: 下载介绍卡是覆盖层，先让它吃触摸；卡不在时才把触摸交给 Tab。 */
                    if(intro.visible()){
                        int slot=intro.buttonAt(x,y);
                        if(slot>=0){performClick();intro.focus(slot);startSelected();}
                        return true;
                    }
                    int tapTab=hallTabAt(x,y);
                    if(tapTab>=0){
                        if(tapTab==pointerDownTab){performClick();selectHallTab(tapTab);}
                        return true;
                    }
                    /* v0.2.6.4: 分类 chips 已取消，点击直接落到卡片或空白。 */
                    int card=cardAtHall(x,y);
                    if(card>=0&&card==pointerDownCard){performClick();hall.setTabFocused(false);hall.setCardIndex(card);selected=card;startSelected();}
                    return true;
                }
                if(GameCatalog.mouse(screen)){
                    if(GameCatalog.inside(x,y,1112,662,128,40)){performClick();openPause();return true;}
                    return remoteGames.onPointerClick(screen,x,y,SystemClock.uptimeMillis());
                }
                return false;
            case MotionEvent.ACTION_CANCEL: pointerDown=false;clearCardHold();return true;
            default:return super.onTouchEvent(event);
        }
    }
    @Override public boolean performClick(){super.performClick();return true;}
    private void handlePauseTouch(MotionEvent event,float x,float y) {
        if(event.getActionMasked()!=MotionEvent.ACTION_UP)return;
        int item=pauseDialog.itemAt(x,y);
        if(item<0)return;
        performClick();
        pauseDialog.select(item);
        activatePauseItem(SystemClock.uptimeMillis());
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
    boolean deliverMenuKey(KeyEvent event) {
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

    void pauseForBackground() {
        long now=SystemClock.uptimeMillis();
        if(screen!=MENU){paused=true;pauseDialog.open();}
        remoteGames.pause(now);
        if(NesGameModule.isNes(screen))nes.pause(now);
        resetController();invalidate();
    }
    void resetController() {
        gamepadInput.reset();input.clear();navigationDirection=-1;pointerDown=false;
        virtualPad.releaseAll(virtualSink);
        tvPad.releaseAll(tvPadSink);
        tvPadHeldKeys.clear();
        menuTapAt=0;
        remoteGames.releaseInputs();
        nes.releaseInputs();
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
        cardMenu.open(id);
        /* v0.2.5.5: 记下呼出时刻，紧跟其后的那次抬手不算"点空白关闭"。 */
        cardMenuOpenedAt = SystemClock.uptimeMillis();
        invalidate();
    }

    private void handleCardMenuKey(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE
                || KeyDiagnostics.isMenuAlias(keyCode)) {
            cardMenu.close(); invalidate(); return;
        }
        /* v0.2.5.9: 上下左右都能切按钮，只有上下键的遥控器也能操作弹窗。 */
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            cardMenu.move(-1); invalidate(); return;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            cardMenu.move(1); invalidate(); return;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            activateCardMenuItem();
        }
    }

    private void handleCardMenuTouch(MotionEvent event, float x, float y) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            int item = cardMenu.tapAt(x, y);
            if (item >= 0) invalidate();
            else if (cardMenu.outside(x, y)) { cardMenu.close(); invalidate(); }
            return;
        }
        if (action != MotionEvent.ACTION_UP) return;
        /*
         * v0.2.5.5: 呼出弹窗的那一根手指抬手，不能被当成"点了空白处"。
         * 以前长按 500ms 弹出详情、手指一松弹窗立刻关掉，用户根本来不及点。
         */
        if (SystemClock.uptimeMillis() - cardMenuOpenedAt < CARD_MENU_GRACE_MS) return;
        int item = cardMenu.itemAt(x, y);
        if (item < 0) {
            if (cardMenu.outside(x, y)) { cardMenu.close(); invalidate(); }
            return;
        }
        performClick();
        activateCardMenuItem();
    }

    private void activateCardMenuItem() {
        int id = cardMenu.gameId();
        int result = cardMenu.activate();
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
        resetController();
        invalidate();
    }

    /** A2: closing the panel means continue; only 返回大厅 leaves the game. */
    private void closePause() {
        long now=SystemClock.uptimeMillis();
        pauseDialog.close();
        paused=false;lastTankStep=lastMove=now;
        if(NesGameModule.isNes(screen))nes.resume(now);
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
        else{remoteGames.start(screen,now);invalidate();}
    }

    private void exitToHall() {
        pauseDialog.close();
        if(NesGameModule.isNes(screen))nes.stop();
        resetController();
        screen=MENU;paused=over=false;
        scrollToSelected();
        invalidate();
    }

    private boolean handlePauseAction(int action,long now) {
        if(action==KeyEvent.KEYCODE_MENU)return true;
        if(isDirection(action)){
            int dx=action==KeyEvent.KEYCODE_DPAD_LEFT?-1:(action==KeyEvent.KEYCODE_DPAD_RIGHT?1:0);
            int dy=action==KeyEvent.KEYCODE_DPAD_UP?-1:(action==KeyEvent.KEYCODE_DPAD_DOWN?1:0);
            pauseDialog.move(dx,dy);invalidate();return true;
        }
        if(action==KeyEvent.KEYCODE_DPAD_CENTER){activatePauseItem(now);return true;}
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

    private static final class Bullet {
        float x,y,angle; boolean fromPlayer;
        Bullet(float x,float y,float angle,boolean fromPlayer) { this.x=x;this.y=y;this.angle=angle;this.fromPlayer=fromPlayer; }
    }
    private static final class Enemy {
        float x,y,angle; float cooldown;
        Enemy(float x,float y) { this.x=x;this.y=y;this.cooldown=20; }
    }
}
