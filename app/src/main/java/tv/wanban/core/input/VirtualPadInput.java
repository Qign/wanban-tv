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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.core.ui.GameViewport;

/**
 * Platform level virtual buttons for a phone that runs the APK standalone.
 *
 * <p>B1: active only when there is no television feature and the UI mode is not
 * television, i.e. exactly the phone install that has no remote or gamepad.
 * B2: the rendered keys come from {@link GameMetadata.Pad} — the per-game
 * capability declaration — so an NES game shows the cross pad plus A/B/START/
 * SELECT and never an X or a Y, a mouse game shows nothing, and no code path
 * switches on the game id any more. B4: the cross pad is laid out and
 * hit-tested before the action buttons, every button is labelled with the
 * action it performs, several pointers can hold a direction and an action at
 * once, and each press is injected into {@link ArcadeInput} through the same
 * key path the hardware buttons use.
 *
 * <p>v0.2.5.1: 方向键区域整体放大（手指更容易按中），并且多了一种"摇杆"样式：
 * 一个圆盘 + 可拖动的摇杆头，按角度同时给出上下左右里的 1~2 个方向，即八向。
 * 样式存在 wanban_local 里，暂停面板的"虚拟按键"项负责切换。
 */
public final class VirtualPadInput {
    /** Injects a virtual press back into the view's key path. */
    public interface Sink { void onVirtualKey(int keyCode, boolean down); }

    /** Device id used for virtual presses so they never collide with real devices. */
    public static final int VIRTUAL_DEVICE = -777;

    public static final int MODE_DPAD = 0;
    public static final int MODE_JOYSTICK = 1;

    private static final int NONE = 0;

    // 1280 x 720 design space. v0.2.5.1: 十字键再放大一档（键 72 -> 96，臂 78 -> 100），
    // 左边缘 52px、下边缘 608px，仍在安全边距内。
    public static final float DPAD_CX = 200, DPAD_CY = 460, ARM = 100, KEY = 96;
    static final float JOY_R = 132, JOY_THUMB = 56, JOY_DEAD = 16;
    /**
     * v0.2.5.5: 摇杆只在底盘这一片区域里生效。以前 stickKeys 对全屏任何坐标都算方向，
     * 手指按右侧 A 键时离心距被判成"右下方 + 满偏"，于是 A 永远按不到、只剩拖摇杆。
     */
    static final float JOY_SLOP = 28;
    /** 八向扇区的切换滞回角，手指在分界线上抖动时方向不会来回跳。 */
    static final float JOY_HYST_DEG = 8;
    /* v0.3.0（I 板）：按 UI-v4 黄金区原则重排——A/B 往右贴到拇指自然落点，
       START/SELECT 上移到右上低频位，不再占拇指高频区。 */
    public static final float CONFIRM_X = 1168, CONFIRM_Y = 596, CONFIRM_R = 62;
    public static final float START_X = 1156, START_Y = 356, START_R = 40;
    public static final float SELECT_X = 1024, SELECT_Y = 358, SELECT_R = 38;
    public static final float SECOND_X = 1042, SECOND_Y = 648, SECOND_R = 50;

    /* v0.3.0（I 板）：按键底色/描边/文字全部走 UiTokens，旧绿灰字面量清零。 */
    private static final int FILL = PAD_FILL, FILL_DOWN = PAD_FILL_ON, EDGE = PAD_EDGE;
    private static final int LABEL = TEXT_PRIMARY, LABEL_DIM = TEXT_SECONDARY;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Map<Integer, int[]> pointers = new HashMap<>();

    /** v0.2.5.5: 摇杆当前扇区（-1 为居中），用于八向滞回；以及摇杆头实际跟手坐标。 */
    private int stickSector = -1;
    private final float[] stickPoint = {-1f, -1f};

    private boolean enabled;
    private int gameId;
    public int mode = MODE_DPAD;
    private GameMetadata.Pad pad = GameMetadata.pad(0, "");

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

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        pointers.clear();
    }

    boolean isEnabled() { return enabled; }

    public int mode() { return mode; }

    boolean stick() { return mode == MODE_JOYSTICK; }

    public void setMode(int next) {
        int value = next == MODE_JOYSTICK ? MODE_JOYSTICK : MODE_DPAD;
        if (value == mode) return;
        mode = value;
        pointers.clear();
    }

    public void toggleMode() { setMode(mode == MODE_JOYSTICK ? MODE_DPAD : MODE_JOYSTICK); }

    /** Takes the declared pad of a game; the hall (0) and pointer games keep touch only. */
    public void configure(int gameId) {
        this.gameId = gameId;
        pointers.clear();
        GameMetadata metadata = GameCatalog.meta(gameId);
        pad = (gameId <= 0 || metadata == null || metadata.touchOnly())
                ? GameMetadata.pad(0, "")
                : metadata.pad;
    }

    boolean isVisible() {
        if (!enabled || gameId <= 0 || pad.empty()) return false;
        return true;   // B3: pointer games declare no keys, so they never draw a pad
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
     * 一次触点可能要同时按两个方向（摇杆的斜向），所以返回数组。
     */
    int[] keysAt(float x, float y) {
        if (!isVisible()) return new int[0];
        if (declares(GameMetadata.PAD_DPAD)) {
            if (mode == MODE_JOYSTICK) {
                /* v0.2.5.5: 只有落在底盘范围内的手指才当摇杆，右侧动作键不再被误判成拖摇杆。 */
                if (stickArea(x, y)) {
                    int[] stick = stickKeys(x, y);
                    if (stick.length > 0) return stick;
                    /* 底盘里的死区：消费掉但不注入方向，也不再往下落到别的按钮。 */
                    return new int[0];
                }
            } else {
                if (box(x, y, DPAD_CX, DPAD_CY - ARM, KEY, KEY)) return new int[]{KeyEvent.KEYCODE_DPAD_UP};
                if (box(x, y, DPAD_CX, DPAD_CY + ARM, KEY, KEY)) return new int[]{KeyEvent.KEYCODE_DPAD_DOWN};
                if (box(x, y, DPAD_CX - ARM, DPAD_CY, KEY, KEY)) return new int[]{KeyEvent.KEYCODE_DPAD_LEFT};
                if (box(x, y, DPAD_CX + ARM, DPAD_CY, KEY, KEY)) return new int[]{KeyEvent.KEYCODE_DPAD_RIGHT};
            }
        }
        if (declares(GameMetadata.PAD_CONFIRM) && circle(x, y, CONFIRM_X, CONFIRM_Y, CONFIRM_R)) {
            return new int[]{KeyEvent.KEYCODE_DPAD_CENTER};
        }
        if (declares(GameMetadata.PAD_START) && circle(x, y, START_X, START_Y, START_R)) {
            return new int[]{KeyEvent.KEYCODE_MENU};
        }
        if (declares(GameMetadata.PAD_SELECT) && circle(x, y, SELECT_X, SELECT_Y, SELECT_R)) {
            return new int[]{KeyEvent.KEYCODE_BUTTON_SELECT};
        }
        if (declares(GameMetadata.PAD_SECOND) && circle(x, y, SECOND_X, SECOND_Y, SECOND_R)) {
            return new int[]{secondKeyCode()};
        }
        return new int[0];
    }

    /** v0.2.5.5: 手指是否落在摇杆底盘（含少量容差）内。 */
    public boolean stickArea(float x, float y) {
        if (mode != MODE_JOYSTICK) return false;
        float dx = x - DPAD_CX;
        float dy = y - DPAD_CY;
        float r = JOY_R + JOY_SLOP;
        return dx * dx + dy * dy <= r * r;
    }

    /**
     * 摇杆八向：按手指相对底盘中心的角度切 8 个 45° 扇区，斜向走 45° 扇区而不是
     * "横竖各过阈值"。扇区边界加 {@link #JOY_HYST_DEG} 滞回，手指压在分界线上不会来回跳。
     */
    public int[] stickKeys(float x, float y) {
        float dx = x - DPAD_CX;
        float dy = y - DPAD_CY;
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length <= JOY_DEAD) {
            stickSector = -1;
            return new int[0];
        }
        /* 摇杆头跟手，但视觉上限制在底盘内。 */
        float k = length > JOY_R ? JOY_R / length : 1f;
        stickPoint[0] = DPAD_CX + dx * k;
        stickPoint[1] = DPAD_CY + dy * k;
        if (length < JOY_R * 0.35f) {
            stickSector = -1;
            return new int[0];
        }
        double deg = Math.toDegrees(Math.atan2(dy, dx));
        int sector = stickSector;
        if (sector < 0
                || Math.abs(normalizeDeg(deg - sectorCenterDeg(sector))) > 22.5 + JOY_HYST_DEG) {
            sector = sectorAt(deg);
        }
        stickSector = sector;
        return keysOfSector(sector);
    }

    private static int sectorAt(double deg) {
        double shifted = normalizeDeg(deg) + 22.5;
        int s = (int) Math.floor(shifted / 45.0);
        return ((s % 8) + 8) % 8;
    }

    private static double sectorCenterDeg(int sector) {
        return sector * 45.0;
    }

    private static double normalizeDeg(double deg) {
        double d = deg % 360.0;
        if (d > 180) d -= 360;
        if (d <= -180) d += 360;
        return d;
    }

    /** 扇区 0 = 正右，顺时针每 45° 一档；0/2/4/6 为单向，奇数档为斜向。 */
    private static int[] keysOfSector(int sector) {
        switch (sector) {
            case 0: return new int[]{KeyEvent.KEYCODE_DPAD_RIGHT};
            case 1: return new int[]{KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT};
            case 2: return new int[]{KeyEvent.KEYCODE_DPAD_DOWN};
            case 3: return new int[]{KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT};
            case 4: return new int[]{KeyEvent.KEYCODE_DPAD_LEFT};
            case 5: return new int[]{KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT};
            case 6: return new int[]{KeyEvent.KEYCODE_DPAD_UP};
            case 7: return new int[]{KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_RIGHT};
            default: return new int[0];
        }
    }

    /** Pointer routing; returns true when the pad consumed the event. */
    public boolean handleTouch(MotionEvent event, GameViewport viewport, Sink sink) {
        if (!isVisible()) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int index = event.getActionIndex();
                float px = viewport.x(event.getX(index));
                float py = viewport.y(event.getY(index));
                int[] keys = keysAt(px, py);
                /* v0.2.5.5: 落在摇杆底盘里就算本层消费（哪怕正处在死区）。 */
                if (keys.length == 0 && !stickArea(px, py)) return false;
                bind(event.getPointerId(index), keys, sink);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                boolean consumed = false;
                for (int i = 0; i < event.getPointerCount(); i++) {
                    int pointerId = event.getPointerId(i);
                    float px = viewport.x(event.getX(i));
                    float py = viewport.y(event.getY(i));
                    int[] keys = keysAt(px, py);
                    boolean onStick = stickArea(px, py);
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
                int[] bound = pointers.remove(event.getPointerId(event.getActionIndex()));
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

    /** v0.2.5.5: 摇杆回到居中（扇区与跟手坐标一起清），避免下一局开局方向还按着。 */
    private void resetStick() {
        stickSector = -1;
        stickPoint[0] = -1f;
        stickPoint[1] = -1f;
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
                pad(c, DPAD_CX, DPAD_CY - ARM, fill, KeyEvent.KEYCODE_DPAD_UP, "↑");
                pad(c, DPAD_CX, DPAD_CY + ARM, fill, KeyEvent.KEYCODE_DPAD_DOWN, "↓");
                pad(c, DPAD_CX - ARM, DPAD_CY, fill, KeyEvent.KEYCODE_DPAD_LEFT, "←");
                pad(c, DPAD_CX + ARM, DPAD_CY, fill, KeyEvent.KEYCODE_DPAD_RIGHT, "→");
            }
        }
        if (declares(GameMetadata.PAD_CONFIRM)) {
            button(c, CONFIRM_X, CONFIRM_Y, CONFIRM_R, pad.confirm, fill,
                    KeyEvent.KEYCODE_DPAD_CENTER, 22);
        }
        if (declares(GameMetadata.PAD_START)) {
            button(c, START_X, START_Y, START_R, pad.start, fill, KeyEvent.KEYCODE_MENU, 18);
        }
        if (declares(GameMetadata.PAD_SELECT)) {
            button(c, SELECT_X, SELECT_Y, SELECT_R, "SELECT", fill,
                    KeyEvent.KEYCODE_BUTTON_SELECT, 16);
        }
        if (declares(GameMetadata.PAD_SECOND)) {
            button(c, SECOND_X, SECOND_Y, SECOND_R, pad.second, fill, secondKeyCode(), 18);
        }
    }

    /** 摇杆：底盘 + 摇杆头，摇杆头跟随手指（限制在底盘半径内）。 */
    private void drawStick(Canvas c, int fill) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(fill);
        c.drawCircle(DPAD_CX, DPAD_CY, JOY_R, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(EDGE);
        c.drawCircle(DPAD_CX, DPAD_CY, JOY_R, p);
        c.drawCircle(DPAD_CX, DPAD_CY, JOY_R * 0.55f, p);
        p.setStyle(Paint.Style.FILL);

        float thumbX = DPAD_CX;
        float thumbY = DPAD_CY;
        /* v0.2.5.5: 摇杆头直接跟手（已在 stickKeys 里限制在底盘内），斜向不再显示偏一边。 */
        if (stickPoint[0] >= 0 && stickPoint[1] >= 0) {
            thumbX = stickPoint[0];
            thumbY = stickPoint[1];
        }
        p.setColor(isStickDown() ? FILL_DOWN : PAD_FILL_SOFT);
        c.drawCircle(thumbX, thumbY, JOY_THUMB, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(EDGE);
        c.drawCircle(thumbX, thumbY, JOY_THUMB, p);
        p.setStyle(Paint.Style.FILL);
        label(c, "摇杆", DPAD_CX, DPAD_CY + JOY_R + 26, 20, LABEL_DIM);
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
        c.drawRoundRect(cx - KEY / 2f, cy - KEY / 2f, cx + KEY / 2f, cy + KEY / 2f, 16, 16, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(EDGE);
        c.drawRoundRect(cx - KEY / 2f, cy - KEY / 2f, cx + KEY / 2f, cy + KEY / 2f, 16, 16, p);
        p.setStyle(Paint.Style.FILL);
        label(c, label, cx, cy + 12, 32, down ? LABEL : LABEL_DIM);
    }

    private void button(Canvas c, float cx, float cy, float r, String label, int fill, int key, float size) {
        boolean down = isDown(key);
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
