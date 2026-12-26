package tv.wanban.core.input;

import static tv.wanban.core.ui.UiTokens.*;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.sdk.GameMetadata;

/**
 * Platform level virtual buttons for a phone that runs the APK standalone.
 *
 * <p>v0.4: 虚拟按键浮层不再受游戏 viewport 约束，直接铺满屏幕。所有坐标用
 * {@link #updateLayout} 按短边基准 + 系统安全区推导出来，避免黑边 + 旧设计空间
 * 双倍缩进导致按键靠里。
 *
 * <p>短边基准：{@code unit = min(w, h) / 720}。旧 1280×720 设计空间里的像素值
 * 直接当成"基准值"，乘 unit 就是新屏幕上的长度。位置全部由 inset 推导——左右
 * 上下四边 inset = max(6% 短边, 系统安全区 + 8dp)，横屏挖孔不对称也能跟着走。
 *
 * <p>v0.4.1：A/B 放大到与十字键视觉等大（84 / 72），Y 对齐十字键中心同高，仅保留
 * 底边保护兜底；START/SELECT 同步放大。
 *
 * <p>v0.4.2：摇杆四向（每 90° 一档 + 10° 滞回），死区仍只有 {@code joyDead} 一个。
 *
 * <p>v0.5.2：摇杆指针锁定（手指滑出底盘仍按相对圆心的角度持续出方向）；A/B 激进档
 * （半径 120u / 108u），窄屏按可用宽度等比回缩，不压摇杆区。
 *
 * <p><b>v0.5.2.2：标准 Android 手柄协议 + 布局参数包 + M 键连发。</b>
 * <ul>
 *   <li>按键全部改发标准手柄键码：十字键 {@code DPAD_*}，A/B/X/Y = {@code BUTTON_A/B/X/Y}，
 *       肩键 LB/RB/LT/RT = {@code BUTTON_L1/R1/L2/R2}，START / SELECT = {@code BUTTON_START/SELECT}。
 *       宿主把它们当实体手柄走同一条注入链路（{@code SOURCE_GAMEPAD}）。</li>
 *   <li>显示哪些键只由游戏声明（{@code GameMetadata.pad}）决定；{@link #setLayout} 可整体
 *       替换位置与尺寸（{@code pad-layout} 插件），缺省元素回落内置布局。</li>
 *   <li>M 键是连发修饰键：按住 M 再点一下 A/B/X/LB/RB/LT/RT 开 / 关该键的连发；双击 M 清空
 *       全部连发；连发中的键按住时按 {@link #TURBO_PERIOD_MS}（≈7.5Hz）自动通断。
 *       默认连发与核心侧连发都由游戏分发声明 input.turbo 给出，本类不再识别游戏品类。</li>
 *   <li>连发视觉：M 键外圈在任一键开了连发时变为提示色；连发中的按键不换色、不加「连」字，
 *       只在右上角加一个实心小点。</li>
 * </ul>
 *
 * <p>坐标系：{@link #handleTouch} 与 {@link #draw} 都吃<b>屏幕物理像素</b>，宿主必须在
 * viewport 变换之外（还原之后）绘制，否则会被二次缩放/平移。
 */
public final class VirtualPadInput {
    /** Injects a virtual press back into the view's key path. */
    public interface Sink { void onVirtualKey(int keyCode, boolean down); }

    /** Device id used for virtual presses so they never collide with real devices. */
    public static final int VIRTUAL_DEVICE = -777;

    public static final int MODE_DPAD = 0;
    public static final int MODE_JOYSTICK = 1;

    private static final int NONE = 0;

    /* ---- 布局常量（短边比例 / dp） ---- */

    /** 基础美学边距：短边 6%。 */
    private static final float BASE_INSET_RATIO = 0.06f;
    /** inset 与系统安全区之间的余量。 */
    private static final float INSET_GAP_DP = 8f;
    /** A/B 与底部手势区之间的余量。 */
    private static final float AB_PAD_DP = 8f;

    /** 十字键单键（720 基准值）。 */
    private static final float DPAD_KEY = 96f;
    /** 十字键臂长（中心到单键中心）。 */
    private static final float DPAD_ARM = 100f;
    /** 十字键中心距底：屏高 24%（横屏 shortSide==屏高；按屏高算竖屏也不会贴中线）。 */
    private static final float DPAD_BOTTOM_RATIO = 0.24f;

    /** A 键半径。v0.4.1：62 → 84；v0.5.2：84 → 120（激进档，窄屏自适应缩小）。 */
    private static final float CONFIRM_RADIUS = 120f;
    /** B 键半径。v0.4.1：50 → 72；v0.5.2：72 → 108（激进档，窄屏自适应缩小）。 */
    private static final float SECOND_RADIUS = 108f;
    /** A/B 两圆之间的显式间隙（基准值 16u ≈ 短边 2.22%），避免描边相切、误触。 */
    private static final float SECOND_GAP = 16f;
    /** START 半径。v0.4.1：40 → 50。 */
    private static final float START_RADIUS = 50f;
    /** SELECT 半径。v0.4.1：38 → 48。 */
    private static final float SELECT_RADIUS = 48f;
    /** X / Y 半径（v0.5.2.2 新增，默认摆在 B / A 上方）。 */
    private static final float X_RADIUS = 84f;
    /** 肩键 LB / RB 半径（v0.5.2.2）。 */
    private static final float SHOULDER_RADIUS = 54f;
    /** 扳机 LT / RT 半径（v0.5.2.2）。 */
    private static final float TRIGGER_RADIUS = 50f;
    /** BACK 键半径（v0.5.2.2）。 */
    private static final float BACK_RADIUS = 48f;
    /** 连发修饰键 M 的半径（v0.5.2.2）。 */
    private static final float TURBO_RADIUS = 36f;

    /** 肩键中心距安全边（u）与同侧两肩键的中心间距（u，LB/RB 在 LT/RT 内侧）。 */
    private static final float SHOULDER_INSET = 64f;
    private static final float SHOULDER_X = 182f;
    /** M 键中心距安全顶边（u）；下移到 104 给顶部样式切换键（y=36）让出位置。 */
    private static final float M_TOP = 104f;

    /** A 键底边保护兜底：短边 18%。v0.4.1 起 A/B 同高，只在兜底时生效。 */
    private static final float CONFIRM_BOTTOM_RATIO = 0.18f;
    /** B 键底边保护兜底：短边 13%。 */
    private static final float SECOND_BOTTOM_RATIO = 0.13f;
    /** START/SELECT 中心距顶：短边 20%。 */
    private static final float START_TOP_RATIO = 0.20f;
    /** SELECT 与 START 之间的间隙。 */
    private static final float SELECT_GAP_RATIO = 0.035f;

    /** 摇杆底盘半径。 */
    private static final float JOY_RADIUS = 132f;
    /** 摇杆杆头半径。 */
    private static final float JOY_THUMB_RADIUS = 56f;
    /** 摇杆死区半径。 */
    private static final float JOY_DEAD_RADIUS = 16f;
    /** 摇杆底盘容差（手指落在底盘外这个距离内仍算摇杆）。 */
    private static final float JOY_SLOP = 28f;
    /** 摇杆四向滞回角（度）：半档 45° + 滞回 10°，压在分界线上不会来回跳。 */
    private static final double JOY_HYST_DEG = 10.0;

    /** 连发节奏：≈7.5Hz（与 FC 历史 B 连发一致），前半周期按下、后半周期松开。 */
    public static final long TURBO_PERIOD_MS = 133L;
    /** M 键双击判定窗口（毫秒）。 */
    public static final long TURBO_DOUBLE_MS = 350L;

    /* ---- 视觉 tokens ---- */
    private static final int FILL = PAD_FILL, FILL_DOWN = PAD_FILL_ON, EDGE = PAD_EDGE;
    private static final int LABEL = TEXT_PRIMARY, LABEL_DIM = TEXT_SECONDARY;
    /** 连发提示色：M 键外圈 + 连发按键右上角的小点。 */
    private static final int TURBO_MARK = ACCENT;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Map<Integer, int[]> pointers = new HashMap<>();
    /** 已经通过 sink 报成「按下」的键码集合，保证 down / up 严格成对。 */
    private final Set<Integer> emitted = new HashSet<>();

    /** 摇杆当前扇区（-1 为居中），用于四向滞回；以及摇杆头实际跟手坐标。 */
    private int stickSector = -1;
    private final float[] stickPoint = {-1f, -1f};
    /**
     * v0.5.2：当前被摇杆锁定的指针 id（-1 表示没有）。
     *
     * <p>手指按在摇杆区那一刻就把这个 pointerId 交给摇杆，之后无论滑出底盘多远都按
     * 「相对底盘圆心的角度」继续出方向（杆头视觉停在边缘）；不再因为离开底盘而松键。
     */
    private int stickPointerId = -1;

    /* ---- v0.5.2.2：连发修饰键 M 与连发表 ---- */
    /** 已开启连发的键码（A/B/X/Y/L1/R1/L2/R2）；configure 时 FC 默认塞入 B。 */
    private final Set<Integer> turboKeys = new HashSet<>();
    /** 正在脉冲输出的指针 → 本轮起始时刻。 */
    private final Map<Integer, Long> pulseStart = new HashMap<>();
    /** 当前脉冲处于「按下」半周期的指针。 */
    private final Set<Integer> pulseDown = new HashSet<>();
    /** 被 M 吃掉的点击指针（开/关连发的那一下，不向游戏出键）。 */
    private final Set<Integer> mTapPointers = new HashSet<>();
    private boolean turboHeld;
    private int turboPointerId = -1;
    /** 本次按住 M 期间是否点过某个键（点过就不算双击的第一击）。 */
    private boolean mToggledThisPress;
    private boolean mLastPressToggled;
    private long lastMUpAt;

    private boolean enabled;
    private String gameId = "";
    /** 由游戏分发声明 input.turbo.core 给出的「核心侧按帧翻转」键码（如 FC 的 B）。 */
    private final Set<Integer> coreTurbo = new HashSet<>();
    /** 当前样式模式（dpad / stick），由布局包 styles[].mode 决定，默认左摇杆。 */
    public int mode = MODE_JOYSTICK;
    private GameMetadata.Pad pad = GameMetadata.pad(0, "");
    /** 当前生效的布局（null 时用 {@link PadLayout#builtin()} 内置两样式布局）。 */
    private PadLayout layout = PadLayout.builtin();
    /** 当前样式下标（与 layout.styles() 对齐）。 */
    private int styleIndex;
    /** 期望的样式 id（落盘的玩家选择）；布局里不存在时回退第一个样式。 */
    private String preferredStyleId = "";
    private StyleListener styleListener;

    /** 样式切换回调（宿主用来把选中的样式 id 落盘）。 */
    public interface StyleListener { void onStyleChanged(String styleId); }

    /* ---- 布局缓存，由 updateLayout 填充 ---- */
    private boolean layoutReady;
    private int screenW, screenH;
    private float shortSide, unit;
    private float insetLeft, insetRight, insetTop, insetBottom;
    private float dpadCx, dpadCy, keySize, arm;
    private float confirmX, confirmY, confirmR;
    private float secondX, secondY, secondR;
    private float xBtnX, xBtnY, xBtnR;
    private float yBtnX, yBtnY, yBtnR;
    private float l1X, l1Y, l1R, r1X, r1Y, r1R;
    private float l2X, l2Y, l2R, r2X, r2Y, r2R;
    private float startX, startY, startR;
    private float selectX, selectY, selectR;
    private float backX, backY, backR;
    private float turboX, turboY, turboR;
    /** 顶部样式切换键（仅多样式布局显示）。 */
    private float switchX, switchY, switchR;
    private float joyR, joyThumb, joyDead, joySlop;
    /* 最近一次 updateLayout 的参数，样式切换时原样重算几何。 */
    private int lastW, lastH;
    private float lastDensity;
    private int lastSafeLeft, lastSafeRight, lastSafeTop, lastSafeBottom;

    /** True only for a standalone phone install: phone UI mode, touch screen, no television. */
    public static boolean shouldActivate(Context context) {
        PackageManager pm = context.getPackageManager();
        boolean television = pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION)
                || pm.hasSystemFeature("android.hardware.type.television")
                || pm.hasSystemFeature("android.software.leanback");
        int uiMode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK;
        boolean televisionUi = uiMode == Configuration.UI_MODE_TYPE_TELEVISION;
        boolean touch = pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
        return touch && !television && !televisionUi;
    }

    /**
     * 应用一份布局参数包；传 null 回到宿主内置布局。下一次 {@link #updateLayout} 生效。
     */
    public void setLayout(PadLayout layout) {
        this.layout = layout == null ? PadLayout.builtin() : layout;
        resolveStyle();
    }

    /** 设置期望的样式 id（玩家上次选择）；布局更新后找不到该 id 时回退第一个样式。 */
    public void setPreferredStyleId(String id) {
        preferredStyleId = id == null ? "" : id;
        resolveStyle();
    }

    public void setStyleListener(StyleListener listener) {
        this.styleListener = listener;
    }

    private void resolveStyle() {
        int count = layout == null ? 0 : layout.styleCount();
        if (count <= 0) {
            styleIndex = 0;
            return;
        }
        int found = -1;
        if (!preferredStyleId.isEmpty()) {
            for (int i = 0; i < count; i++) {
                PadLayout.Style style = layout.style(i);
                if (style != null && preferredStyleId.equals(style.id)) {
                    found = i;
                    break;
                }
            }
        }
        styleIndex = found >= 0 ? found : 0;
        PadLayout.Style style = layout.style(styleIndex);
        if (style != null) mode = style.isStick() ? MODE_JOYSTICK : MODE_DPAD;
    }

    /** 当前样式 id（没有布局时为 "stick"）。 */
    public String styleId() {
        PadLayout.Style style = currentStyle();
        return style == null ? "" : style.id;
    }

    /** 当前样式显示名（布局包 style.name，缺省回退 styleId）。 */
    public String styleName() {
        PadLayout.Style style = currentStyle();
        return style == null ? styleId() : style.name;
    }

    public int styleCount() { return layout == null ? 0 : layout.styleCount(); }

    /** 顶部切换键把样式按声明顺序切到下一套；只有一套样式时不响应。 */
    public boolean cycleStyle(long now, Sink sink) {
        if (layout == null || layout.styleCount() <= 1) return false;
        releaseAll(sink);
        styleIndex = (styleIndex + 1) % layout.styleCount();
        PadLayout.Style style = layout.style(styleIndex);
        if (style != null) mode = style.isStick() ? MODE_JOYSTICK : MODE_DPAD;
        preferredStyleId = styleId();
        if (lastW > 0 && lastH > 0) {
            updateLayout(lastW, lastH, lastDensity, lastSafeLeft, lastSafeRight,
                    lastSafeTop, lastSafeBottom, sink);
        }
        if (styleListener != null) styleListener.onStyleChanged(preferredStyleId);
        return true;
    }

    /** 当前样式里的元素（布局包可只覆盖部分键）。 */
    private PadLayout.Element styleElement(String id) {
        PadLayout.Style style = currentStyle();
        return style == null ? null : style.element(id);
    }

    private PadLayout.Style currentStyle() {
        if (layout == null) return null;
        return layout.style(styleIndex);
    }

    PadLayout layout() { return layout; }

    /**
     * v0.4: 宿主 View（ArcadeView）在 onSizeChanged / onApplyWindowInsets 时调用。
     * 所有坐标在这里一次性算好，后续 handleTouch / draw 都读缓存字段。
     *
     * <p>布局变化会清掉按住的指针，调用方拿不到 sink 时应在调用前自行
     * {@link #releaseAll}，或者直接用带 sink 的重载，避免按键卡住。
     */
    public void updateLayout(int width, int height, float density,
                             int safeLeft, int safeRight, int safeTop, int safeBottom) {
        updateLayout(width, height, density, safeLeft, safeRight, safeTop, safeBottom, null);
    }

    /**
     * 带 sink 的重载：布局变化前先把仍按住的虚拟键全部抬起，再清指针。
     * 用于 onSizeChanged / onApplyWindowInsets（inset 可能异步到达，刷新时手指还按在键上）。
     */
    public void updateLayout(int width, int height, float density,
                             int safeLeft, int safeRight, int safeTop, int safeBottom, Sink sink) {
        if (width <= 0 || height <= 0) return;
        lastW = width;
        lastH = height;
        lastDensity = density;
        lastSafeLeft = safeLeft;
        lastSafeRight = safeRight;
        lastSafeTop = safeTop;
        lastSafeBottom = safeBottom;
        screenW = width;
        screenH = height;
        shortSide = Math.min(width, height);
        unit = shortSide / 720f;
        float gap = INSET_GAP_DP * density;
        float abPad = AB_PAD_DP * density;

        float base = BASE_INSET_RATIO * shortSide;
        insetLeft = Math.max(base, safeLeft + gap);
        insetRight = Math.max(base, safeRight + gap);
        insetTop = Math.max(base, safeTop + gap);
        insetBottom = Math.max(base, safeBottom + gap);

        keySize = DPAD_KEY * unit;
        arm = DPAD_ARM * unit;
        confirmR = CONFIRM_RADIUS * unit;
        secondR = SECOND_RADIUS * unit;
        startR = START_RADIUS * unit;
        selectR = SELECT_RADIUS * unit;
        joyR = JOY_RADIUS * unit;
        joyThumb = JOY_THUMB_RADIUS * unit;
        joyDead = JOY_DEAD_RADIUS * unit;
        joySlop = JOY_SLOP * unit;

        /* 十字键：贴左 inset + 臂长 + 半键宽；纵向按屏高取比例（横屏 shortSide==屏高） */
        dpadCx = insetLeft + arm + keySize / 2f;
        dpadCy = screenH - insetBottom - DPAD_BOTTOM_RATIO * screenH;

        /* v0.5.2.2：布局包可覆盖十字键（同时是摇杆底盘中心）与摇杆底盘 / 杆头尺寸 */
        PadLayout.Element e = element("dpad");
        if (e != null) {
            dpadCx = anchorX(e);
            dpadCy = anchorY(e);
            keySize = e.size * unit;
            arm = e.arm * unit;
        }
        e = element("stick");
        if (e != null) {
            if (element("dpad") == null) {
                dpadCx = anchorX(e);
                dpadCy = anchorY(e);
            }
            joyR = e.size * unit;
            joyThumb = e.thumb * unit;
        }

        /* v0.5.2：A/B 激进档（120u / 108u）。窄屏 / 4:3 以下先等比缩回，保证不压到摇杆区：
         * 左侧摇杆区右缘取「方向键块 + 摇杆底盘含容差」二者较大值，A/B 左缘至少再让 16u。 */
        float leftZoneRight = dpadCx + Math.max(arm + keySize / 2f, joyR + joySlop);
        float abRoom = screenW - insetRight - leftZoneRight - 16f * unit;
        float abWanted = 2f * (confirmR + secondR) + SECOND_GAP * unit;
        if (abWanted > abRoom) {
            float fit = Math.max(0.3f, (abRoom - SECOND_GAP * unit) / (2f * (confirmR + secondR)));
            confirmR *= fit;
            secondR *= fit;
        }

        /* v0.4.1：A/B 中心 Y 对齐十字键中心同高；底边保护只作兜底（手势区/小屏时抬高） */
        float abCy = Math.max(dpadCy,
                screenH - Math.max(CONFIRM_BOTTOM_RATIO * shortSide,
                        insetBottom + confirmR + abPad));
        abCy = Math.max(abCy,
                screenH - Math.max(SECOND_BOTTOM_RATIO * shortSide,
                        insetBottom + secondR + abPad));

        /* A 键：贴右 inset + 半径 */
        confirmX = screenW - insetRight - confirmR;
        confirmY = abCy;
        e = element("a");
        if (e != null) {
            confirmX = anchorX(e);
            confirmY = anchorY(e);
            confirmR = e.size * unit;
        }

        /* B 键：A 键左侧，两圆之间留 SECOND_GAP；与 A 同高 */
        secondX = confirmX - confirmR - secondR - SECOND_GAP * unit;
        secondY = confirmY;
        e = element("b");
        if (e != null) {
            secondX = anchorX(e);
            secondY = anchorY(e);
            secondR = e.size * unit;
        }

        /* v0.5.2.2：X 在 B 上方、Y 在 A 上方（默认），布局包可分别覆盖 */
        xBtnR = X_RADIUS * unit;
        yBtnR = X_RADIUS * unit;
        xBtnX = secondX;
        xBtnY = secondY - secondR - xBtnR - SECOND_GAP * unit;
        yBtnX = confirmX;
        yBtnY = confirmY - confirmR - yBtnR - SECOND_GAP * unit;
        e = element("x");
        if (e != null) {
            xBtnX = anchorX(e);
            xBtnY = anchorY(e);
            xBtnR = e.size * unit;
        }
        e = element("y");
        if (e != null) {
            yBtnX = anchorX(e);
            yBtnY = anchorY(e);
            yBtnR = e.size * unit;
        }

        /* v0.5.2.2：肩键默认贴顶两角（外侧 LT/RT，内侧 LB/RB） */
        l2X = insetLeft + SHOULDER_INSET * unit;
        l2Y = insetTop + SHOULDER_INSET * unit;
        l2R = TRIGGER_RADIUS * unit;
        l1X = insetLeft + SHOULDER_X * unit;
        l1Y = insetTop + SHOULDER_INSET * unit;
        l1R = SHOULDER_RADIUS * unit;
        r2X = screenW - insetRight - SHOULDER_INSET * unit;
        r2Y = insetTop + SHOULDER_INSET * unit;
        r2R = TRIGGER_RADIUS * unit;
        r1X = screenW - insetRight - SHOULDER_X * unit;
        r1Y = insetTop + SHOULDER_INSET * unit;
        r1R = SHOULDER_RADIUS * unit;
        boolean shoulders = declares(GameMetadata.PAD_L1) || declares(GameMetadata.PAD_R1)
                || declares(GameMetadata.PAD_L2) || declares(GameMetadata.PAD_R2);
        e = element("l1");
        if (e != null) { l1X = anchorX(e); l1Y = anchorY(e); l1R = e.size * unit; }
        e = element("l2");
        if (e != null) { l2X = anchorX(e); l2Y = anchorY(e); l2R = e.size * unit; }
        e = element("r1");
        if (e != null) { r1X = anchorX(e); r1Y = anchorY(e); r1R = e.size * unit; }
        e = element("r2");
        if (e != null) { r2X = anchorX(e); r2Y = anchorY(e); r2R = e.size * unit; }

        /* START/SELECT：右上角低频位；声明了肩键时整体下移避开右上角肩键 */
        startX = screenW - insetRight - startR;
        startY = insetTop + START_TOP_RATIO * shortSide;
        selectX = startX - startR - selectR - SELECT_GAP_RATIO * shortSide;
        selectY = startY;
        if (shoulders) {
            float clear = insetTop + (SHOULDER_INSET + SHOULDER_RADIUS) * unit + startR + 16f * unit;
            if (startY < clear) {
                startY = clear;
                selectY = clear;
            }
        }
        e = element("start");
        if (e != null) { startX = anchorX(e); startY = anchorY(e); startR = e.size * unit; }
        e = element("select");
        if (e != null) { selectX = anchorX(e); selectY = anchorY(e); selectR = e.size * unit; }
        /* v0.5.2.2：BACK 默认在 SELECT 左侧，布局包可单独覆盖 */
        backR = BACK_RADIUS * unit;
        backX = selectX - selectR - backR - SELECT_GAP_RATIO * shortSide;
        backY = selectY;
        e = element("back");
        if (e != null) { backX = anchorX(e); backY = anchorY(e); backR = e.size * unit; }

        /* M（连发修饰键）：默认顶部居中 */
        turboR = TURBO_RADIUS * unit;
        turboX = screenW / 2f;
        turboY = insetTop + M_TOP * unit;
        e = element("m");
        if (e != null) { turboX = anchorX(e); turboY = anchorY(e); turboR = e.size * unit; }

        /* v0.6：顶部样式切换键（多样式才显示）；布局包 switch 可覆盖位置与尺寸 */
        switchR = 24f * unit;
        switchX = screenW / 2f;
        switchY = insetTop + 36f * unit;
        PadLayout.Element sw = layout == null ? null : layout.switchElement;
        if (sw != null) {
            switchX = anchorX(sw);
            switchY = anchorY(sw);
            switchR = sw.size * unit;
        }

        layoutReady = true;
        if (sink != null) releaseAll(sink);
        else clearPointers();
    }

    private PadLayout.Element element(String id) {
        return styleElement(id);
    }

    private float anchorX(PadLayout.Element e) {
        if (e.horizontal == PadLayout.LEFT) return insetLeft + e.x * unit;
        if (e.horizontal == PadLayout.RIGHT) return screenW - insetRight - e.x * unit;
        return screenW / 2f + e.x * unit;
    }

    private float anchorY(PadLayout.Element e) {
        if (e.vertical == PadLayout.TOP) return insetTop + e.y * unit;
        if (e.vertical == PadLayout.BOTTOM) return screenH - insetBottom - e.y * unit;
        return screenH / 2f + e.y * unit;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        clearPointers();
    }

    boolean isEnabled() { return enabled; }

    public int mode() { return mode; }

    boolean stick() { return mode == MODE_JOYSTICK; }

    public void setMode(int next) {
        int value = next == MODE_JOYSTICK ? MODE_JOYSTICK : MODE_DPAD;
        if (value == mode) return;
        mode = value;
        clearPointers();
    }

    public void toggleMode() { setMode(mode == MODE_JOYSTICK ? MODE_DPAD : MODE_JOYSTICK); }

    /** Takes the declared pad of a game; the hall (empty id) and pointer games keep touch only. */
    public void configure(String gameId) {
        this.gameId = gameId == null ? "" : gameId;
        clearPointers();
        GameMetadata metadata = GameCatalog.meta(this.gameId);
        pad = (this.gameId.isEmpty() || metadata == null || metadata.touchOnly())
                ? GameMetadata.pad(0, "")
                : metadata.pad;
        /* 连发预设完全由游戏分发声明 input.turbo 决定（default = 默认开连发；core = 核心侧按帧翻转），
           宿主不再识别具体游戏类型；没有声明时所有键都不带连发。 */
        turboKeys.clear();
        coreTurbo.clear();
        if (!pad.empty()) {
            for (String name : pad.turboDefault) {
                int key = turboKeyOf(name);
                if (key != NONE) turboKeys.add(key);
            }
            for (String name : pad.turboCore) {
                int key = turboKeyOf(name);
                if (key != NONE) coreTurbo.add(key);
            }
        }
    }

    /** input.turbo 里的按键名 → 标准手柄键码；不认识返回 0。 */
    private static int turboKeyOf(String name) {
        if (name == null) return NONE;
        switch (name) {
            case "a": return KeyEvent.KEYCODE_BUTTON_A;
            case "b": return KeyEvent.KEYCODE_BUTTON_B;
            case "x": return KeyEvent.KEYCODE_BUTTON_X;
            case "y": return KeyEvent.KEYCODE_BUTTON_Y;
            case "l1": return KeyEvent.KEYCODE_BUTTON_L1;
            case "r1": return KeyEvent.KEYCODE_BUTTON_R1;
            case "l2": return KeyEvent.KEYCODE_BUTTON_L2;
            case "r2": return KeyEvent.KEYCODE_BUTTON_R2;
            default: return NONE;
        }
    }

    boolean isVisible() {
        if (!enabled || !layoutReady || gameId == null || gameId.isEmpty() || pad.empty()) return false;
        return true;
    }

    /** Declared key bits, for the self check and the unit tests. */
    int padButtons() { return pad.buttons; }

    boolean declares(int padButton) { return pad.has(padButton); }

    String confirmLabel() { return pad.confirm; }

    String secondLabel() { return pad.second; }

    String startLabel() { return pad.start; }

    /** 当前开启连发的键码集合（副本）。 */
    Set<Integer> turboKeys() { return new HashSet<>(turboKeys); }

    boolean isTurboHeld() { return turboHeld; }

    /** Cross pad first: an overlapping edge always resolves to a direction. */
    int keyAt(float x, float y) {
        int[] keys = keysAt(x, y);
        return keys.length == 0 ? NONE : keys[0];
    }

    /**
     * 返回标准 Android 手柄键码数组（v0.5.2.2 起全部按标准手柄协议发键）。
     */
    int[] keysAt(float x, float y) {
        if (!isVisible()) return new int[0];
        if (declares(GameMetadata.PAD_DPAD)) {
            if (mode == MODE_JOYSTICK) {
                if (stickArea(x, y)) {
                    int[] stick = stickKeys(x, y);
                    if (stick.length > 0) return stick;
                    /* 底盘里的死区：消费掉但不注入方向。 */
                    return new int[0];
                }
            } else {
                if (box(x, y, dpadCx, dpadCy - arm, keySize, keySize)) return new int[]{KeyEvent.KEYCODE_DPAD_UP};
                if (box(x, y, dpadCx, dpadCy + arm, keySize, keySize)) return new int[]{KeyEvent.KEYCODE_DPAD_DOWN};
                if (box(x, y, dpadCx - arm, dpadCy, keySize, keySize)) return new int[]{KeyEvent.KEYCODE_DPAD_LEFT};
                if (box(x, y, dpadCx + arm, dpadCy, keySize, keySize)) return new int[]{KeyEvent.KEYCODE_DPAD_RIGHT};
            }
        }
        if (declares(GameMetadata.PAD_CONFIRM) && circle(x, y, confirmX, confirmY, confirmR)) {
            return new int[]{KeyEvent.KEYCODE_BUTTON_A};
        }
        if (declares(GameMetadata.PAD_SECOND) && circle(x, y, secondX, secondY, secondR)) {
            return new int[]{secondKeyCode()};
        }
        if (declares(GameMetadata.PAD_X) && circle(x, y, xBtnX, xBtnY, xBtnR)) {
            return new int[]{KeyEvent.KEYCODE_BUTTON_X};
        }
        if (declares(GameMetadata.PAD_Y) && circle(x, y, yBtnX, yBtnY, yBtnR)) {
            return new int[]{KeyEvent.KEYCODE_BUTTON_Y};
        }
        if (declares(GameMetadata.PAD_L1) && circle(x, y, l1X, l1Y, l1R)) {
            return new int[]{KeyEvent.KEYCODE_BUTTON_L1};
        }
        if (declares(GameMetadata.PAD_R1) && circle(x, y, r1X, r1Y, r1R)) {
            return new int[]{KeyEvent.KEYCODE_BUTTON_R1};
        }
        if (declares(GameMetadata.PAD_L2) && circle(x, y, l2X, l2Y, l2R)) {
            return new int[]{KeyEvent.KEYCODE_BUTTON_L2};
        }
        if (declares(GameMetadata.PAD_R2) && circle(x, y, r2X, r2Y, r2R)) {
            return new int[]{KeyEvent.KEYCODE_BUTTON_R2};
        }
        if (declares(GameMetadata.PAD_START) && circle(x, y, startX, startY, startR)) {
            return new int[]{KeyEvent.KEYCODE_BUTTON_START};
        }
        if (declares(GameMetadata.PAD_SELECT) && circle(x, y, selectX, selectY, selectR)) {
            return new int[]{KeyEvent.KEYCODE_BUTTON_SELECT};
        }
        if (declares(GameMetadata.PAD_BACK) && circle(x, y, backX, backY, backR)) {
            return new int[]{KeyEvent.KEYCODE_BACK};
        }
        return new int[0];
    }

    /** 手指是否落在摇杆底盘（含容差）内。 */
    public boolean stickArea(float x, float y) {
        if (mode != MODE_JOYSTICK) return false;
        float dx = x - dpadCx;
        float dy = y - dpadCy;
        float r = joyR + joySlop;
        return dx * dx + dy * dy <= r * r;
    }

    /**
     * v0.5.2：按指针归属取键。被摇杆锁定的指针一律走 {@link #stickKeys}，
     * 不再要求手指仍在底盘内 —— 滑出边界后继续按角度出方向，不会松键停机；
     * 其它指针仍按几何命中（十字键 / 功能键 / 摇杆初始落点）。
     */
    int[] keysForPointer(int pointerId, float x, float y) {
        if (mode == MODE_JOYSTICK && stickPointerId != -1 && pointerId == stickPointerId) {
            return stickKeys(x, y);
        }
        return keysAt(x, y);
    }

    /**
     * 摇杆四向（v0.4.2）：按角度归到最近的正方向，每 90° 一档，不出斜向组合。
     * 扇区中心：0=右(0°)、1=下(90°)、2=左(180°)、3=上(-90°)；边界加 10° 滞回。
     */
    public int[] stickKeys(float x, float y) {
        float dx = x - dpadCx;
        float dy = y - dpadCy;
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length <= joyDead) {
            /* 死区：不出方向，杆头回到居中。 */
            stickSector = -1;
            stickPoint[0] = -1f;
            stickPoint[1] = -1f;
            return new int[0];
        }
        /* 摇杆头跟手，但视觉上限制在底盘内。 */
        float k = length > joyR ? joyR / length : 1f;
        stickPoint[0] = dpadCx + dx * k;
        stickPoint[1] = dpadCy + dy * k;
        double deg = Math.toDegrees(Math.atan2(dy, dx));
        int sector = stickSector;
        if (sector < 0
                || Math.abs(normalizeDeg(deg - sectorCenterDeg(sector))) > 45.0 + JOY_HYST_DEG) {
            sector = sectorAt(deg);
        }
        stickSector = sector;
        return keysOfSector(sector);
    }

    /** 四向：每 90° 一档，0=右，1=下，2=左，3=上。 */
    private static int sectorAt(double deg) {
        double shifted = normalizeDeg(deg) + 45.0;
        int s = (int) Math.floor(shifted / 90.0);
        return ((s % 4) + 4) % 4;
    }

    private static double sectorCenterDeg(int sector) {
        switch (sector) {
            case 0: return 0.0;     // 右
            case 1: return 90.0;    // 下
            case 2: return 180.0;   // 左
            default: return -90.0;  // 上
        }
    }

    private static double normalizeDeg(double deg) {
        double d = deg % 360.0;
        if (d > 180) d -= 360;
        if (d <= -180) d += 360;
        return d;
    }

    /** 四向单向键：0=右，1=下，2=左，3=上；只返回单个方向，不出斜向组合。 */
    private static int[] keysOfSector(int sector) {
        switch (sector) {
            case 0: return new int[]{KeyEvent.KEYCODE_DPAD_RIGHT};
            case 1: return new int[]{KeyEvent.KEYCODE_DPAD_DOWN};
            case 2: return new int[]{KeyEvent.KEYCODE_DPAD_LEFT};
            default: return new int[]{KeyEvent.KEYCODE_DPAD_UP};
        }
    }

    /**
     * v0.4: 直接吃屏幕坐标（overlay View 全屏）。不再需要 GameViewport——
     * 虚拟按键浮层是独立于游戏画布的。
     */
    public boolean handleTouch(MotionEvent event, Sink sink) {
        if (!isVisible()) return false;
        long now = event.getEventTime() > 0 ? event.getEventTime() : SystemClock.uptimeMillis();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int index = event.getActionIndex();
                return touchDown(event.getPointerId(index), event.getX(index), event.getY(index), now, sink);
            }
            case MotionEvent.ACTION_MOVE: {
                boolean consumed = false;
                for (int i = 0; i < event.getPointerCount(); i++) {
                    int pointerId = event.getPointerId(i);
                    if (pointerId == turboPointerId || mTapPointers.contains(pointerId)) {
                        consumed = true;
                        continue;
                    }
                    float px = event.getX(i);
                    float py = event.getY(i);
                    boolean onStick = pointerId == stickPointerId;
                    int[] keys = keysForPointer(pointerId, px, py);
                    int[] bound = pointers.get(pointerId);
                    if (keys.length == 0) {
                        if (bound != null) {
                            releaseKeys(pointerId, bound, sink);
                            if (onStick) pointers.put(pointerId, new int[0]);
                            else pointers.remove(pointerId);
                            consumed = true;
                        } else if (onStick) {
                            pointers.put(pointerId, new int[0]);
                            consumed = true;
                        }
                        continue;
                    }
                    if (bound == null || !sameKeys(bound, keys)) {
                        bind(pointerId, keys, now, sink);
                        consumed = true;
                    }
                }
                return consumed;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                return touchUp(event.getPointerId(event.getActionIndex()), now, sink);
            }
            case MotionEvent.ACTION_CANCEL:
                releaseAll(sink);
                return true;
            default:
                return false;
        }
    }

    /** 单指针按下（从 {@link #handleTouch} 拆出，便于单测直接驱动）。 */
    boolean touchDown(int pointerId, float px, float py, long now, Sink sink) {
        if (hitSwitch(px, py)) {
            /* 顶部小按键：单击切换下一套手柄样式（不产生游戏按键）。 */
            cycleStyle(now, sink);
            mTapPointers.add(pointerId);
            return true;
        }
        if (hitTurbo(px, py)) {
            pressTurbo(pointerId, now);
            return true;
        }
        if (turboHeld) {
            int key = turboKeyAt(px, py);
            if (key != 0) {
                toggleTurbo(key, now, sink);
                mToggledThisPress = true;
                mTapPointers.add(pointerId);
                pointers.put(pointerId, new int[0]);
                return true;
            }
        }
        int[] keys = keysAt(px, py);
        /* 摇杆区只在游戏声明了方向键时才成立；否则左侧底盘是个看不见的触摸黑洞。 */
        boolean onStick = declares(GameMetadata.PAD_DPAD) && stickArea(px, py);
        /* v0.5.2：按在摇杆区就把这个指针锁定给摇杆，之后滑出底盘也继续出方向。 */
        if (onStick && mode == MODE_JOYSTICK) {
            stickPointerId = pointerId;
            keys = stickKeys(px, py);
        }
        /* 落在摇杆底盘里就算本层消费（哪怕正处在死区）。 */
        if (keys.length == 0 && !onStick) return false;
        bind(pointerId, keys, now, sink);
        return true;
    }

    /** 单指针抬起（从 {@link #handleTouch} 拆出）。 */
    boolean touchUp(int pointerId, long now, Sink sink) {
        if (pointerId == turboPointerId) {
            releaseTurbo(now);
            return true;
        }
        if (mTapPointers.remove(pointerId)) {
            pointers.remove(pointerId);
            return true;
        }
        int[] bound = pointers.remove(pointerId);
        if (bound != null) releaseKeys(pointerId, bound, sink);
        if (pointerId == stickPointerId) resetStick();
        if (pointers.isEmpty()) resetStick();
        return bound != null;
    }

    /* ---------------- v0.5.2.2：M 键连发 ---------------- */

    /** 有没有任何可连发的按键被声明（A/B/X/Y/LB/RB/LT/RT）；没有就不画 M 键。 */
    private boolean turboAvailable() {
        return declares(GameMetadata.PAD_CONFIRM) || declares(GameMetadata.PAD_SECOND)
                || declares(GameMetadata.PAD_X) || declares(GameMetadata.PAD_Y)
                || declares(GameMetadata.PAD_L1) || declares(GameMetadata.PAD_R1)
                || declares(GameMetadata.PAD_L2) || declares(GameMetadata.PAD_R2);
    }

    private boolean hitTurbo(float x, float y) {
        return turboAvailable() && circle(x, y, turboX, turboY, turboR);
    }

    private boolean hitSwitch(float x, float y) {
        return layout != null && layout.styleCount() > 1 && circle(x, y, switchX, switchY, switchR);
    }

    /** 命中可连发的声明按键（A/B/X/Y/LB/RB/LT/RT）返回键码，否则 0。 */
    private int turboKeyAt(float x, float y) {
        if (declares(GameMetadata.PAD_CONFIRM) && circle(x, y, confirmX, confirmY, confirmR)) {
            return KeyEvent.KEYCODE_BUTTON_A;
        }
        if (declares(GameMetadata.PAD_SECOND) && circle(x, y, secondX, secondY, secondR)) {
            return KeyEvent.KEYCODE_BUTTON_B;
        }
        if (declares(GameMetadata.PAD_X) && circle(x, y, xBtnX, xBtnY, xBtnR)) {
            return KeyEvent.KEYCODE_BUTTON_X;
        }
        if (declares(GameMetadata.PAD_Y) && circle(x, y, yBtnX, yBtnY, yBtnR)) {
            return KeyEvent.KEYCODE_BUTTON_Y;
        }
        if (declares(GameMetadata.PAD_L1) && circle(x, y, l1X, l1Y, l1R)) {
            return KeyEvent.KEYCODE_BUTTON_L1;
        }
        if (declares(GameMetadata.PAD_R1) && circle(x, y, r1X, r1Y, r1R)) {
            return KeyEvent.KEYCODE_BUTTON_R1;
        }
        if (declares(GameMetadata.PAD_L2) && circle(x, y, l2X, l2Y, l2R)) {
            return KeyEvent.KEYCODE_BUTTON_L2;
        }
        if (declares(GameMetadata.PAD_R2) && circle(x, y, r2X, r2Y, r2R)) {
            return KeyEvent.KEYCODE_BUTTON_R2;
        }
        return 0;
    }

    public static boolean isTurboCapable(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_BUTTON_A || keyCode == KeyEvent.KEYCODE_BUTTON_B
                || keyCode == KeyEvent.KEYCODE_BUTTON_X || keyCode == KeyEvent.KEYCODE_BUTTON_Y
                || keyCode == KeyEvent.KEYCODE_BUTTON_L1 || keyCode == KeyEvent.KEYCODE_BUTTON_R1
                || keyCode == KeyEvent.KEYCODE_BUTTON_L2 || keyCode == KeyEvent.KEYCODE_BUTTON_R2;
    }

    private void pressTurbo(int pointerId, long now) {
        boolean doubleTap = !mLastPressToggled && lastMUpAt > 0 && now - lastMUpAt <= TURBO_DOUBLE_MS;
        turboPointerId = pointerId;
        turboHeld = true;
        mToggledThisPress = false;
        pointers.put(pointerId, new int[0]);
        if (doubleTap) {
            /* 双击 M：清空全部连发；已按住的键由下一次 tick 落回常按。本次按住 M 已消费，
               松开后 mLastPressToggled 为 true，连点第三下不会被再次当成双击。 */
            turboKeys.clear();
            mToggledThisPress = true;
        }
    }

    private void releaseTurbo(long now) {
        if (turboPointerId != -1) pointers.remove(turboPointerId);
        turboPointerId = -1;
        turboHeld = false;
        lastMUpAt = now;
        mLastPressToggled = mToggledThisPress;
        mToggledThisPress = false;
    }

    /** 开 / 关某个键的连发；若该键此刻正被按住，开启时立刻开始脉冲。 */
    private void toggleTurbo(int key, long now, Sink sink) {
        /* 核心侧连发键（input.turbo.core）由游戏核心按帧翻转，M 键不切换它。 */
        if (coreTurbo.contains(key)) return;
        if (turboKeys.remove(key)) return;
        turboKeys.add(key);
        for (Map.Entry<Integer, int[]> entry : pointers.entrySet()) {
            if (!contains(entry.getValue(), key)) continue;
            if (pulseStart.containsKey(entry.getKey())) continue;
            pulseStart.put(entry.getKey(), now);
            pulseDown.add(entry.getKey());
            emit(key, true, sink);
        }
    }

    /**
     * 连发脉冲推进（宿主在虚拟手柄可见时定期调用，约每 16ms 一次即可）。
     *
     * @return true 表示仍有连发键被按住，需要继续调 {@link #tick}
     */
    public boolean tick(long now, Sink sink) {
        if (!isVisible() || pulseStart.isEmpty()) return false;
        boolean any = false;
        for (Integer pid : new ArrayList<>(pulseStart.keySet())) {
            int[] keys = pointers.get(pid);
            if (keys == null || keys.length == 0) {
                pulseStart.remove(pid);
                pulseDown.remove(pid);
                continue;
            }
            int key = keys[0];
            if (!turboKeys.contains(key)) {
                /* 连发被关掉：该键落回常按（若正处在松开半周期，补一次按下；已按下则不重复发）。 */
                pulseStart.remove(pid);
                pulseDown.remove(pid);
                emit(key, true, sink);
                continue;
            }
            any = true;
            long elapsed = (now - pulseStart.get(pid)) % TURBO_PERIOD_MS;
            if (elapsed < 0) elapsed += TURBO_PERIOD_MS;
            boolean wantDown = elapsed < TURBO_PERIOD_MS / 2L;
            boolean isDown = pulseDown.contains(pid);
            if (wantDown != isDown) {
                emit(key, wantDown, sink);
                if (wantDown) pulseDown.add(pid);
                else pulseDown.remove(pid);
            }
        }
        return any;
    }

    /** Clears every held virtual key: pause, background and device changes all come through here. */
    public void releaseAll(Sink sink) {
        resetStick();
        for (int key : new ArrayList<>(emitted)) sink.onVirtualKey(key, false);
        clearPointers();
    }

    private void clearPointers() {
        pointers.clear();
        emitted.clear();
        pulseStart.clear();
        pulseDown.clear();
        mTapPointers.clear();
        turboHeld = false;
        turboPointerId = -1;
        mToggledThisPress = false;
        mLastPressToggled = false;
        lastMUpAt = 0L;
        resetStick();
    }

    private void resetStick() {
        stickSector = -1;
        stickPoint[0] = -1f;
        stickPoint[1] = -1f;
        stickPointerId = -1;
    }

    Set<Integer> heldKeys() {
        Set<Integer> unique = new HashSet<>();
        for (int[] keys : pointers.values()) {
            for (int key : keys) unique.add(key);
        }
        return unique;
    }

    /** Draws the declared keys only — nothing the game cannot read reaches the screen. */
    public void draw(Canvas c, boolean dimmed) {
        if (!isVisible()) return;
        int fill = dimmed ? PAD_FILL_DIM : FILL;
        if (declares(GameMetadata.PAD_DPAD)) {
            if (mode == MODE_JOYSTICK) {
                drawStick(c, fill);
            } else {
                pad(c, dpadCx, dpadCy - arm, fill, KeyEvent.KEYCODE_DPAD_UP, "↑", "dpad");
                pad(c, dpadCx, dpadCy + arm, fill, KeyEvent.KEYCODE_DPAD_DOWN, "↓", "dpad");
                pad(c, dpadCx - arm, dpadCy, fill, KeyEvent.KEYCODE_DPAD_LEFT, "←", "dpad");
                pad(c, dpadCx + arm, dpadCy, fill, KeyEvent.KEYCODE_DPAD_RIGHT, "→", "dpad");
            }
        }
        if (declares(GameMetadata.PAD_CONFIRM)) {
            button(c, confirmX, confirmY, confirmR, pad.confirm, fill, KeyEvent.KEYCODE_BUTTON_A, 26, "a");
        }
        if (declares(GameMetadata.PAD_SECOND)) {
            button(c, secondX, secondY, secondR, pad.second, fill, secondKeyCode(), 22, "b");
        }
        if (declares(GameMetadata.PAD_X)) {
            button(c, xBtnX, xBtnY, xBtnR, "X", fill, KeyEvent.KEYCODE_BUTTON_X, 24, "x");
        }
        if (declares(GameMetadata.PAD_Y)) {
            button(c, yBtnX, yBtnY, yBtnR, "Y", fill, KeyEvent.KEYCODE_BUTTON_Y, 24, "y");
        }
        if (declares(GameMetadata.PAD_L1)) {
            button(c, l1X, l1Y, l1R, "LB", fill, KeyEvent.KEYCODE_BUTTON_L1, 18, "l1");
        }
        if (declares(GameMetadata.PAD_R1)) {
            button(c, r1X, r1Y, r1R, "RB", fill, KeyEvent.KEYCODE_BUTTON_R1, 18, "r1");
        }
        if (declares(GameMetadata.PAD_L2)) {
            button(c, l2X, l2Y, l2R, "LT", fill, KeyEvent.KEYCODE_BUTTON_L2, 18, "l2");
        }
        if (declares(GameMetadata.PAD_R2)) {
            button(c, r2X, r2Y, r2R, "RT", fill, KeyEvent.KEYCODE_BUTTON_R2, 18, "r2");
        }
        if (declares(GameMetadata.PAD_START)) {
            button(c, startX, startY, startR, pad.start, fill, KeyEvent.KEYCODE_BUTTON_START, 20, "start");
        }
        if (declares(GameMetadata.PAD_SELECT)) {
            button(c, selectX, selectY, selectR, "SELECT", fill, KeyEvent.KEYCODE_BUTTON_SELECT, 18, "select");
        }
        if (declares(GameMetadata.PAD_BACK)) {
            button(c, backX, backY, backR, "BACK", fill, KeyEvent.KEYCODE_BACK, 16, "back");
        }
        if (turboAvailable()) drawTurbo(c, fill);
        if (layout != null && layout.styleCount() > 1) drawSwitch(c, fill);
    }

    /* 0.5.2.7：颜色优先级 = 元素自身 color/textColor → 布局包全局默认 → 宿主默认色。 */
    private int fillFor(String id, int fallback) {
        if (layout == null) return fallback;
        PadLayout.Element e = styleElement(id);
        if (e != null && e.color != null) return e.color;
        if ("stick".equals(id) && e != null && e.color == null) {
            PadLayout.Element d = styleElement("dpad");
            if (d != null && d.color != null) return d.color;
        }
        return layout.color != null ? layout.color : fallback;
    }

    private int textFor(String id, int fallback) {
        if (layout == null) return fallback;
        PadLayout.Element e = styleElement(id);
        if (e != null && e.textColor != null) return e.textColor;
        if ("stick".equals(id) && e != null && e.textColor == null) {
            PadLayout.Element d = styleElement("dpad");
            if (d != null && d.textColor != null) return d.textColor;
        }
        return layout.textColor != null ? layout.textColor : fallback;
    }

    /** 顶部样式切换键：单击切到下一套样式；只有一套样式时不画。 */
    private void drawSwitch(Canvas c, int fill) {
        Integer cf = layout == null ? null : layout.fillColorOf(layout.switchElement);
        Integer tc = layout == null ? null : layout.textColorOf(layout.switchElement);
        p.setStyle(Paint.Style.FILL);
        p.setColor(cf != null ? cf.intValue() : fill);
        c.drawCircle(switchX, switchY, switchR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(EDGE);
        c.drawCircle(switchX, switchY, switchR, p);
        p.setStyle(Paint.Style.FILL);
        float size = Math.min(18f * unit, switchR * 0.82f);
        label(c, "切换", switchX, switchY + size * 0.36f, size, tc != null ? tc.intValue() : LABEL_DIM);
    }

    /** M 键：按住时高亮；任一键开了连发时外圈换成提示色。 */
    private void drawTurbo(Canvas c, int fill) {
        boolean on = turboHeld;
        boolean any = !turboKeys.isEmpty();
        p.setStyle(Paint.Style.FILL);
        p.setColor(on ? FILL_DOWN : fillFor("m", fill));
        c.drawCircle(turboX, turboY, turboR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(any ? TURBO_MARK : EDGE);
        c.drawCircle(turboX, turboY, turboR, p);
        p.setStyle(Paint.Style.FILL);
        label(c, "M", turboX, turboY + 10f * unit, 26f * unit, textFor("m", on ? LABEL : LABEL_DIM));
    }

    /** 摇杆：底盘 + 摇杆头，摇杆头跟随手指（限制在底盘半径内）。 */
    private void drawStick(Canvas c, int fill) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(fillFor("stick", fill));
        c.drawCircle(dpadCx, dpadCy, joyR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(EDGE);
        c.drawCircle(dpadCx, dpadCy, joyR, p);
        c.drawCircle(dpadCx, dpadCy, joyR * 0.55f, p);
        p.setStyle(Paint.Style.FILL);

        float thumbX = dpadCx;
        float thumbY = dpadCy;
        if (stickPoint[0] >= 0 && stickPoint[1] >= 0) {
            thumbX = stickPoint[0];
            thumbY = stickPoint[1];
        }
        p.setColor(isStickDown() ? FILL_DOWN : PAD_FILL_SOFT);
        c.drawCircle(thumbX, thumbY, joyThumb, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(EDGE);
        c.drawCircle(thumbX, thumbY, joyThumb, p);
        p.setStyle(Paint.Style.FILL);
        label(c, "摇杆", dpadCx, dpadCy + joyR + 26 * unit, 20 * unit, textFor("stick", LABEL_DIM));
    }

    private boolean isStickDown() {
        Set<Integer> held = heldKeys();
        return held.contains(KeyEvent.KEYCODE_DPAD_UP) || held.contains(KeyEvent.KEYCODE_DPAD_DOWN)
                || held.contains(KeyEvent.KEYCODE_DPAD_LEFT) || held.contains(KeyEvent.KEYCODE_DPAD_RIGHT);
    }

    /** 第二动作键（B）：标准安卓手柄 B 键。 */
    int secondKeyCode() {
        return KeyEvent.KEYCODE_BUTTON_B;
    }

    private void pad(Canvas c, float cx, float cy, int fill, int key, String label, String id) {
        boolean down = isDown(key);
        p.setStyle(Paint.Style.FILL);
        p.setColor(down ? FILL_DOWN : fillFor(id, fill));
        c.drawRoundRect(cx - keySize / 2f, cy - keySize / 2f,
                cx + keySize / 2f, cy + keySize / 2f, 16, 16, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(EDGE);
        c.drawRoundRect(cx - keySize / 2f, cy - keySize / 2f,
                cx + keySize / 2f, cy + keySize / 2f, 16, 16, p);
        p.setStyle(Paint.Style.FILL);
        label(c, label, cx, cy + 12 * unit, 32 * unit, textFor(id, down ? LABEL : LABEL_DIM));
    }

    private void button(Canvas c, float cx, float cy, float r, String label, int fill, int key, float sizeDp,
                        String id) {
        boolean down = isDown(key);
        float size = sizeDp * unit;
        p.setStyle(Paint.Style.FILL);
        p.setColor(down ? FILL_DOWN : fillFor(id, fill));
        c.drawCircle(cx, cy, r, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(EDGE);
        c.drawCircle(cx, cy, r, p);
        p.setStyle(Paint.Style.FILL);
        label(c, label, cx, cy + size * 0.36f, size, textFor(id, down ? LABEL : LABEL_DIM));
        if (turboKeys.contains(key) && isTurboCapable(key)) turboDot(c, cx, cy, r);
    }

    /** 连发中的按键：不换色、不加「连」字，只在右上角加一个实心小点。 */
    private void turboDot(Canvas c, float cx, float cy, float r) {
        float br = Math.max(6f * unit, r * 0.12f);
        p.setStyle(Paint.Style.FILL);
        p.setColor(TURBO_MARK);
        c.drawCircle(cx + r * 0.70f, cy - r * 0.70f, br, p);
    }

    private void label(Canvas c, String text, float cx, float baseline, float size, int color) {
        if (text == null || text.isEmpty()) return;
        p.setColor(color);
        p.setTextSize(size);
        p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        c.drawText(text, cx - p.measureText(text) / 2f, baseline, p);
    }

    private boolean isDown(int key) { return heldKeys().contains(key); }

    /** 统一出口：同一键码的 down / up 严格成对。 */
    private void emit(int key, boolean down, Sink sink) {
        if (down) {
            if (emitted.add(key)) sink.onVirtualKey(key, true);
        } else {
            if (emitted.remove(key)) sink.onVirtualKey(key, false);
        }
    }

    private void bind(int pointerId, int[] keys, long now, Sink sink) {
        int[] previous = pointers.put(pointerId, keys);
        if (previous != null) {
            pulseStart.remove(pointerId);
            pulseDown.remove(pointerId);
            for (int key : previous) {
                if (!contains(keys, key)) emit(key, false, sink);
            }
        }
        for (int key : keys) {
            if (previous != null && contains(previous, key)) continue;
            if (turboKeys.contains(key) && isTurboCapable(key) && !coreAutoFire(key)) {
                pulseStart.put(pointerId, now);
                pulseDown.add(pointerId);
            }
            emit(key, true, sink);
        }
    }

    /** 该键的连发是否由游戏核心按帧负责（input.turbo.core）。 */
    private boolean coreAutoFire(int key) {
        return coreTurbo.contains(key);
    }

    private void releaseKeys(int pointerId, int[] keys, Sink sink) {
        pulseStart.remove(pointerId);
        pulseDown.remove(pointerId);
        for (int key : keys) emit(key, false, sink);
    }

    private static boolean contains(int[] keys, int key) {
        for (int value : keys) if (value == key) return true;
        return false;
    }

    private static boolean sameKeys(int[] a, int[] b) {
        if (a.length != b.length) return false;
        for (int key : a) if (!contains(b, key)) return false;
        return true;
    }

    private static boolean box(float x, float y, float cx, float cy, float w, float h) {
        return x >= cx - w / 2f && x <= cx + w / 2f && y >= cy - h / 2f && y <= cy + h / 2f;
    }

    private static boolean circle(float x, float y, float cx, float cy, float r) {
        float dx = x - cx, dy = y - cy;
        return dx * dx + dy * dy <= r * r;
    }
}
