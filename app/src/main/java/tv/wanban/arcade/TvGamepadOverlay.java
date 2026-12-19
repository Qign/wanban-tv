package tv.wanban.arcade;

import static tv.wanban.arcade.UiTokens.*;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.KeyEvent;
import android.view.MotionEvent;

/**
 * v0.2.5.4: 电视版虚拟按键 —— 只补遥控器缺的三颗：选择键、开始键、关闭。
 *
 * <p>0.2.5.2/0.2.5.3 的六键版本（左右方向 + A/B/START/SELECT）有两个毛病：
 * 一是它排在 NES 之前会吃掉方向键与 OK，遥控器一进模拟器操作就被改写；
 * 二是"有没有手柄"的自动判定把电视遥控器也认成 gamepad，浮层干脆不画。
 * 现在这个类<b>完全不拦按键</b>：遥控器方向 / OK / 菜单 / 返回一律直通 NES 与暂停面板，
 * 浮层只在触摸或鼠标点按时注入对应的手柄键，点「关闭」则把这一套关掉并记住。
 */
final class TvGamepadOverlay {
    interface Sink {
        /** 点按「选择键 / 开始键」时注入的手柄键，down=true 按下、false 抬起。 */
        void onPadKey(int keyCode, boolean down);

        /** 点「关闭」：把电视这一套虚拟按键关掉并落盘。 */
        void onPadOff();
    }

    static final int CHIP_OK = 0;
    static final int CHIP_START = 1;
    static final int CHIP_OFF = 2;
    static final int CHIP_COUNT = 3;

    private static final String[] LABELS = {"选择键", "开始键", "关闭"};

    /** 与 NesGameModule.bit() 里遥控器/手柄的语义对齐：选择=A，开始=START，关闭不注入。 */
    private static final int[] KEYS = {
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_UNKNOWN
    };

    private static final float CHIP_W = 168f;
    private static final float CHIP_H = 64f;
    private static final float CHIP_GAP = 20f;
    private static final float CHIP_TOP = 620f;
    private static final float ROW_W = CHIP_COUNT * CHIP_W + (CHIP_COUNT - 1) * CHIP_GAP;
    private static final float ROW_LEFT = (1280f - ROW_W) / 2f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private int focus = CHIP_START;
    private int pressed = -1;

    static int chipKey(int chip) { return KEYS[chip]; }

    static String chipLabel(int chip) { return LABELS[chip]; }

    int focus() { return focus; }

    int pressed() { return pressed; }

    void reset() {
        focus = CHIP_START;
        pressed = -1;
    }

    /** 兜底：切换/退出时把还按着的键放开，避免停在按下态。 */
    void releaseAll(Sink sink) {
        if (pressed >= 0 && pressed < CHIP_COUNT && KEYS[pressed] != KeyEvent.KEYCODE_UNKNOWN) {
            sink.onPadKey(KEYS[pressed], false);
        }
        pressed = -1;
    }

    /**
     * v0.2.5.6（1219 反馈 3）：遥控器方向键挪焦点，前后都生效，到边即循环。
     * 挪之前先把还按着的键抬起，避免注入的键停在下按态。
     */
    void moveFocus(int step, Sink sink) {
        if (step == 0) return;
        releaseAll(sink);
        focus = ((focus + step) % CHIP_COUNT + CHIP_COUNT) % CHIP_COUNT;
    }

    /**
     * v0.2.5.6（1219 反馈 3）：遥控器确认键。
     * 「选择键 / 开始键」按下注入对应手柄键、抬起释放；「关闭」按下即回调 onPadOff()，
     * 浮层消失后遥控器恢复直连游戏。
     */
    void confirm(boolean down, Sink sink) {
        if (focus == CHIP_OFF) {
            if (down) sink.onPadOff();
            return;
        }
        if (down) {
            if (pressed == focus) return;
            int held = pressed;
            pressed = focus;
            if (held >= 0 && held < CHIP_COUNT && KEYS[held] != KeyEvent.KEYCODE_UNKNOWN) {
                sink.onPadKey(KEYS[held], false);
            }
            sink.onPadKey(KEYS[focus], true);
            return;
        }
        int held = pressed;
        pressed = -1;
        if (held >= 0 && held < CHIP_COUNT && KEYS[held] != KeyEvent.KEYCODE_UNKNOWN) {
            sink.onPadKey(KEYS[held], false);
        }
    }

    /** v0.2.5.6: 当前焦点格（0 选择键 / 1 开始键 / 2 关闭）。 */
    int focused() { return focus; }

    private float leftOf(int chip) { return ROW_LEFT + chip * (CHIP_W + CHIP_GAP); }

    int chipAt(float x, float y) {
        for (int chip = 0; chip < CHIP_COUNT; chip++) {
            float left = leftOf(chip);
            if (x >= left && x <= left + CHIP_W && y >= CHIP_TOP && y <= CHIP_TOP + CHIP_H) return chip;
        }
        return -1;
    }

    /**
     * 触摸入口。v0.2.5.6 起遥控器方向键与确认键也归本浮层（见 moveFocus / confirm），
     * 由 ArcadeView 的按键分发转发进来；两个入口共用 focus 与 pressed。
     */
    boolean handleTouch(float x, float y, int action, Sink sink) {
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                int chip = chipAt(x, y);
                if (chip < 0) return false;
                focus = chip;
                if (chip != CHIP_OFF) {
                    pressed = chip;
                    sink.onPadKey(KEYS[chip], true);
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                int chip = chipAt(x, y);
                int held = pressed;
                pressed = -1;
                if (held >= 0 && held < CHIP_COUNT && KEYS[held] != KeyEvent.KEYCODE_UNKNOWN) {
                    sink.onPadKey(KEYS[held], false);
                }
                if (chip < 0) return held >= 0;
                focus = chip;
                if (chip == CHIP_OFF) {
                    sink.onPadOff();
                    return true;
                }
                /* 按下时没落在这一格（从别处滑过来），抬起仍按一次完整点按处理。 */
                if (held != chip) {
                    sink.onPadKey(KEYS[chip], true);
                    sink.onPadKey(KEYS[chip], false);
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                return releaseAllHeld(sink);
            default:
                return false;
        }
    }

    private boolean releaseAllHeld(Sink sink) {
        boolean had = pressed >= 0;
        releaseAll(sink);
        return had;
    }

    /** showHint 来自设置页「按键调试」，默认关，界面上就只剩三颗键。 */
    void draw(Canvas c, boolean showHint) {
        for (int chip = 0; chip < CHIP_COUNT; chip++) {
            float left = leftOf(chip);
            rect.set(left, CHIP_TOP, left + CHIP_W, CHIP_TOP + CHIP_H);
            boolean on = chip == pressed || (pressed < 0 && chip == focus);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(on ? PAD_FILL_ON : PAD_FILL);
            c.drawRoundRect(rect, 16f, 16f, paint);
            boolEdge(c, rect, chip);
            paint.setStyle(Paint.Style.FILL);
            paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            paint.setTextSize(24f);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setColor(chip == CHIP_OFF ? ERROR : (on ? ACCENT : TEXT_PRIMARY));
            c.drawText(LABELS[chip], left + CHIP_W / 2f, CHIP_TOP + CHIP_H / 2f + 9f, paint);
        }
        /* v0.2.5.6（1219 反馈 3）：遥控器现在被浮层接管，必须常驻一行说明，
         * 否则用户会以为人物不动是卡死；调试模式下再加一行细说明。 */
        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(16f);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(TEXT_SECONDARY);
        if (showHint) {
            c.drawText("方向键切换 · 确认键注入 · 关闭后遥控器直连游戏", 640f, CHIP_TOP - 14f, paint);
        } else {
            c.drawText("遥控器：←→ 切换 · OK 注入 · 选「关闭」恢复人物操作", 640f, CHIP_TOP - 14f, paint);
        }
    }

    private void boolEdge(Canvas c, RectF box, int chip) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(chip == focus ? ACCENT : PAD_EDGE);
        c.drawRoundRect(box, 16f, 16f, paint);
    }
}
