package tv.wanban.core.input;

import static tv.wanban.core.ui.UiTokens.*;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.KeyEvent;
import android.view.MotionEvent;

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
 * <p>v0.4 修正（横屏真机几何）：
 * <ul>
 *   <li>十字键纵向按<b>屏高</b>取比例（{@code DPAD_BOTTOM_RATIO = 0.24}）。App 锁横屏时
 *       shortSide 就是屏高，旧值 0.36 会把十字键顶到屏幕中线附近。</li>
 *   <li>A/B 之间留显式间隙 {@code SECOND_GAP}（16 基准单位 ≈ 6dp）。旧公式
 *       {@code 2*confirmR + secondR} 让两圆水平方向正好相切，只靠 18u 的 Y 差拉开，
 *       实测间隙不到 1px，描边直接叠在一起。</li>
 *   <li>摇杆只保留 {@code joyDead} 一个死区，去掉 35% 半径的二次门槛；回死区时杆头回中。</li>
 * </ul>
 *
 * <p>坐标系：{@link #handleTouch} 与 {@link #draw} 都吃<b>屏幕物理像素</b>，宿主必须在
 * viewport 变换之外（还原之后）绘制，否则会被二次缩放/平移。
 *
 * <p>A/B 底边保护：{@code A_CY = max(18% 短边, insetBottom + R_A + 8dp)}，
 * B 同理。防全面屏手势条压到按键下边缘。
 *
 * <p>v0.4.1：A/B 放大到与十字键视觉等大（84 / 72），Y 不再各自按"距底比例"错开，
 * 而是对齐到十字键中心同高，仅保留底边保护兜底；START/SELECT 同步放大。
 *
 * <p>v0.4.2：摇杆改为四向（每 90° 一档 + 10° 滞回），不再输出斜向组合；当前只服务 FC
 * 游戏，后续扩展其他平台按钮时再补斜向/肩键。死区仍只有 {@code joyDead} 一个。
 *
 * <p>v0.5.2：摇杆指针锁定 —— 手指按在摇杆区即把该 pointerId 交给摇杆，之后滑出底盘
 * （甚至滑出屏幕边缘）仍按相对圆心的角度继续出方向，不再因为离开底盘而松键；
 * A/B 放大到激进档（半径 120u / 108u），窄屏按可用宽度等比回缩，不压摇杆区。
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

    /** A 键（confirm）半径。v0.4.1：62 → 84；v0.5.2：84 → 120（激进档，窄屏自适应缩小）。 */
    private static final float CONFIRM_RADIUS = 120f;
    /** B 键（second）半径。v0.4.1：50 → 72；v0.5.2：72 → 108（激进档，窄屏自适应缩小）。 */
    private static final float SECOND_RADIUS = 108f;
    /** A/B 两圆之间的显式间隙（基准值 16u ≈ 短边 2.22%），避免描边相切、误触。 */
    private static final float SECOND_GAP = 16f;
    /** START 半径。v0.4.1：40 → 50。 */
    private static final float START_RADIUS = 50f;
    /** SELECT 半径。v0.4.1：38 → 48。 */
    private static final float SELECT_RADIUS = 48f;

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

    /* ---- 视觉 tokens ---- */
    private static final int FILL = PAD_FILL, FILL_DOWN = PAD_FILL_ON, EDGE = PAD_EDGE;
    private static final int LABEL = TEXT_PRIMARY, LABEL_DIM = TEXT_SECONDARY;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Map<Integer, int[]> pointers = new HashMap<>();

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

    private boolean enabled;
    private String gameId = "";
    public int mode = MODE_DPAD;
    private GameMetadata.Pad pad = GameMetadata.pad(0, "");

    /* ---- 布局缓存，由 updateLayout 填充 ---- */
    private boolean layoutReady;
    private int screenW, screenH;
    private float shortSide, unit;
    private float insetLeft, insetRight, insetTop, insetBottom;
    private float dpadCx, dpadCy, keySize, arm;
    private float confirmX, confirmY, confirmR;
    private float secondX, secondY, secondR;
    private float startX, startY, startR;
    private float selectX, selectY, selectR;
    private float joyR, joyThumb, joyDead, joySlop;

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
     * v0.4: 宿主 View（ArcadeView）在 onSizeChanged / onApplyWindowInsets 时调用。
     * 所有坐标在这里一次性算好，后续 handleTouch / draw 都读缓存字段。
     *
     * <p>布局变化会清掉按住的指针，调用方拿不到 sink 时应在调用前自行
     * {@link #releaseAll}，或者直接用带 sink 的重载，避免按键卡住。
     *
     * @param width/height 屏幕物理像素（View.onSizeChanged 直接给的）
     * @param density      display density（用于 dp→px）
     * @param safeLeft/Right/Top/Bottom 系统安全区像素值，来自
     *                     {@code WindowInsets.getInsets(Type.systemGestures() | Type.displayCutout())}，
     *                     调用方自己取，本类不依赖 WindowInsets API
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

        /* B 键：A 键左侧，两圆之间留 SECOND_GAP；与 A 同高 */
        secondX = confirmX - confirmR - secondR - SECOND_GAP * unit;
        secondY = abCy;

        /* START/SELECT：右上角低频位 */
        startX = screenW - insetRight - startR;
        startY = insetTop + START_TOP_RATIO * shortSide;
        selectX = startX - startR - selectR - SELECT_GAP_RATIO * shortSide;
        selectY = startY;

        layoutReady = true;
        if (sink != null) releaseAll(sink);
        else pointers.clear();
        resetStick();
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        pointers.clear();
        resetStick();
    }

    boolean isEnabled() { return enabled; }

    public int mode() { return mode; }

    boolean stick() { return mode == MODE_JOYSTICK; }

    public void setMode(int next) {
        int value = next == MODE_JOYSTICK ? MODE_JOYSTICK : MODE_DPAD;
        if (value == mode) return;
        mode = value;
        pointers.clear();
        resetStick();
    }

    public void toggleMode() { setMode(mode == MODE_JOYSTICK ? MODE_DPAD : MODE_JOYSTICK); }

    /** Takes the declared pad of a game; the hall (empty id) and pointer games keep touch only. */
    public void configure(String gameId) {
        this.gameId = gameId == null ? "" : gameId;
        pointers.clear();
        GameMetadata metadata = GameCatalog.meta(this.gameId);
        pad = (this.gameId.isEmpty() || metadata == null || metadata.touchOnly())
                ? GameMetadata.pad(0, "")
                : metadata.pad;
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

    /** Cross pad first: an overlapping edge always resolves to a direction. */
    int keyAt(float x, float y) {
        int[] keys = keysAt(x, y);
        return keys.length == 0 ? NONE : keys[0];
    }

    /**
     * 返回数组以兼容多键同按（当前四向摇杆只出单方向，后续扩展肩键/组合键时直接复用）。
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
            return new int[]{KeyEvent.KEYCODE_DPAD_CENTER};
        }
        if (declares(GameMetadata.PAD_START) && circle(x, y, startX, startY, startR)) {
            return new int[]{KeyEvent.KEYCODE_MENU};
        }
        if (declares(GameMetadata.PAD_SELECT) && circle(x, y, selectX, selectY, selectR)) {
            return new int[]{KeyEvent.KEYCODE_BUTTON_SELECT};
        }
        if (declares(GameMetadata.PAD_SECOND) && circle(x, y, secondX, secondY, secondR)) {
            return new int[]{secondKeyCode()};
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
     * 摇杆四向（v0.4.2）：当前只服务 FC 游戏，按角度归到最近的正方向，每 90° 一档，
     * 不再输出斜向组合。扇区中心：0=右(0°)、1=下(90°)、2=左(180°)、3=上(-90°)。
     * 扇区边界加 10° 滞回（半档 45° + 10°），手指压在分界线上不会来回跳。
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
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int index = event.getActionIndex();
                int pointerId = event.getPointerId(index);
                float px = event.getX(index);
                float py = event.getY(index);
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
                bind(pointerId, keys, sink);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                boolean consumed = false;
                for (int i = 0; i < event.getPointerCount(); i++) {
                    int pointerId = event.getPointerId(i);
                    float px = event.getX(i);
                    float py = event.getY(i);
                    boolean onStick = pointerId == stickPointerId;
                    int[] keys = keysForPointer(pointerId, px, py);
                    int[] bound = pointers.get(pointerId);
                    if (keys.length == 0) {
                        if (bound != null) {
                            release(bound, sink);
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
                        bind(pointerId, keys, sink);
                        consumed = true;
                    }
                }
                return consumed;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int pointerId = event.getPointerId(event.getActionIndex());
                int[] bound = pointers.remove(pointerId);
                if (pointerId == stickPointerId) resetStick();
                if (pointers.isEmpty()) resetStick();
                if (bound == null) return false;
                release(bound, sink);
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                releaseAll(sink);
                return true;
            default:
                return false;
        }
    }

    /** Clears every held virtual key: pause, background and device changes all come through here. */
    public void releaseAll(Sink sink) {
        resetStick();
        if (pointers.isEmpty()) return;
        Set<Integer> unique = new HashSet<>();
        for (int[] keys : pointers.values()) {
            for (int key : keys) {
                if (unique.add(key)) sink.onVirtualKey(key, false);
            }
        }
        pointers.clear();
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
                pad(c, dpadCx, dpadCy - arm, fill, KeyEvent.KEYCODE_DPAD_UP, "↑");
                pad(c, dpadCx, dpadCy + arm, fill, KeyEvent.KEYCODE_DPAD_DOWN, "↓");
                pad(c, dpadCx - arm, dpadCy, fill, KeyEvent.KEYCODE_DPAD_LEFT, "←");
                pad(c, dpadCx + arm, dpadCy, fill, KeyEvent.KEYCODE_DPAD_RIGHT, "→");
            }
        }
        if (declares(GameMetadata.PAD_CONFIRM)) {
            button(c, confirmX, confirmY, confirmR, pad.confirm, fill,
                    KeyEvent.KEYCODE_DPAD_CENTER, 26);
        }
        if (declares(GameMetadata.PAD_START)) {
            button(c, startX, startY, startR, pad.start, fill, KeyEvent.KEYCODE_MENU, 20);
        }
        if (declares(GameMetadata.PAD_SELECT)) {
            button(c, selectX, selectY, selectR, "SELECT", fill,
                    KeyEvent.KEYCODE_BUTTON_SELECT, 18);
        }
        if (declares(GameMetadata.PAD_SECOND)) {
            button(c, secondX, secondY, secondR, pad.second, fill, secondKeyCode(), 22);
        }
    }

    /** 摇杆：底盘 + 摇杆头，摇杆头跟随手指（限制在底盘半径内）。 */
    private void drawStick(Canvas c, int fill) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(fill);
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
        label(c, "摇杆", dpadCx, dpadCy + joyR + 26 * unit, 20 * unit, LABEL_DIM);
    }

    private boolean isStickDown() {
        Set<Integer> held = heldKeys();
        return held.contains(KeyEvent.KEYCODE_DPAD_UP) || held.contains(KeyEvent.KEYCODE_DPAD_DOWN)
                || held.contains(KeyEvent.KEYCODE_DPAD_LEFT) || held.contains(KeyEvent.KEYCODE_DPAD_RIGHT);
    }

    /** The key family the second action is injected as: SPACE for 直落, B for NES. */
    int secondKeyCode() {
        return pad.secondKey == GameMetadata.SECOND_KEY_SPACE
                ? KeyEvent.KEYCODE_SPACE
                : KeyEvent.KEYCODE_BUTTON_B;
    }

    private void pad(Canvas c, float cx, float cy, int fill, int key, String label) {
        boolean down = isDown(key);
        p.setStyle(Paint.Style.FILL);
        p.setColor(down ? FILL_DOWN : fill);
        c.drawRoundRect(cx - keySize / 2f, cy - keySize / 2f,
                cx + keySize / 2f, cy + keySize / 2f, 16, 16, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(EDGE);
        c.drawRoundRect(cx - keySize / 2f, cy - keySize / 2f,
                cx + keySize / 2f, cy + keySize / 2f, 16, 16, p);
        p.setStyle(Paint.Style.FILL);
        label(c, label, cx, cy + 12 * unit, 32 * unit, down ? LABEL : LABEL_DIM);
    }

    private void button(Canvas c, float cx, float cy, float r, String label, int fill, int key, float sizeDp) {
        boolean down = isDown(key);
        float size = sizeDp * unit;
        p.setStyle(Paint.Style.FILL);
        p.setColor(down ? FILL_DOWN : fill);
        c.drawCircle(cx, cy, r, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(EDGE);
        c.drawCircle(cx, cy, r, p);
        p.setStyle(Paint.Style.FILL);
        label(c, label, cx, cy + size * 0.36f, size, down ? LABEL : LABEL_DIM);
    }

    private void label(Canvas c, String text, float cx, float baseline, float size, int color) {
        if (text == null || text.isEmpty()) return;
        p.setColor(color);
        p.setTextSize(size);
        p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        c.drawText(text, cx - p.measureText(text) / 2f, baseline, p);
    }

    private boolean isDown(int key) { return heldKeys().contains(key); }

    private void bind(int pointerId, int[] keys, Sink sink) {
        int[] previous = pointers.put(pointerId, keys);
        if (previous == null) {
            for (int key : keys) sink.onVirtualKey(key, true);
            return;
        }
        for (int key : previous) {
            if (!contains(keys, key)) sink.onVirtualKey(key, false);
        }
        for (int key : keys) {
            if (!contains(previous, key)) sink.onVirtualKey(key, true);
        }
    }

    private void release(int[] keys, Sink sink) {
        Set<Integer> unique = new HashSet<>();
        for (int key : keys) {
            if (unique.add(key)) sink.onVirtualKey(key, false);
        }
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