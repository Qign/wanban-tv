package tv.wanban.arcade;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.KeyEvent;

/**
 * 0.2.2 版反馈 3：大厅（MENU 屏）按遥控器返回不退出，先弹两项确认框「取消 / 退出」。
 *
 * <p>默认焦点落在「退出」上，方向键左右切换，OK 确认；返回键继续视为「取消」。
 * 只有确认「退出」才结束应用。
 */
final class HallExitPrompt {
    static final int ITEM_CANCEL = 0, ITEM_EXIT = 1;
    static final int RESULT_NONE = 0, RESULT_CANCEL = 1, RESULT_EXIT = 2;

    private static final String[] LABELS = {"取消", "退出"};

    // 1280 x 720 design space, same as the hall and the pause panel.
    private static final float PANEL_LEFT = 400, PANEL_TOP = 216, PANEL_RIGHT = 880, PANEL_BOTTOM = 486;
    private static final float BUTTON_WIDTH = 180, BUTTON_HEIGHT = 66, BUTTON_GAP = 32;
    private static final float BUTTON_LEFT = (1280 - (BUTTON_WIDTH * 2 + BUTTON_GAP)) / 2f;
    private static final float BUTTON_TOP = 356;

    private static final int TEXT = 0xffced8cc, MINT = 0xff9cb69c, GOLD = 0xffbcb08b;
    private static final int DIM = 0xff6f8374, ROW = 0xff223428, ROW_FOCUS = 0xff314a37;

    private Paint p;   // created on first draw so unit tests stay free of Android natives
    private boolean visible;
    private int selected = ITEM_EXIT;

    boolean isVisible() { return visible; }

    int selected() { return selected; }

    int items() { return LABELS.length; }

    void open() {
        visible = true;
        selected = ITEM_EXIT;
    }

    void close() { visible = false; }

    void select(int item) {
        if (item >= 0 && item < items()) selected = item;
    }

    String label(int item) {
        return item >= 0 && item < LABELS.length ? LABELS[item] : "";
    }

    /** 左右（以及上下，照顾没有侧键的遥控器）在两项之间切换，不回绕。 */
    boolean move(int action) {
        if (action == KeyEvent.KEYCODE_DPAD_LEFT || action == KeyEvent.KEYCODE_DPAD_UP) {
            selected = ITEM_CANCEL;
            return true;
        }
        if (action == KeyEvent.KEYCODE_DPAD_RIGHT || action == KeyEvent.KEYCODE_DPAD_DOWN) {
            selected = ITEM_EXIT;
            return true;
        }
        return false;
    }

    int activate() {
        switch (selected) {
            case ITEM_CANCEL: return RESULT_CANCEL;
            case ITEM_EXIT: return RESULT_EXIT;
            default: return RESULT_NONE;
        }
    }

    private float buttonLeft(int item) {
        return BUTTON_LEFT + item * (BUTTON_WIDTH + BUTTON_GAP);
    }

    int itemAt(float x, float y) {
        for (int i = 0; i < LABELS.length; i++) {
            float left = buttonLeft(i);
            if (x >= left && x < left + BUTTON_WIDTH
                    && y >= BUTTON_TOP && y < BUTTON_TOP + BUTTON_HEIGHT) return i;
        }
        return -1;
    }

    void draw(Canvas c) {
        if (!visible) return;
        if (p == null) p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xb2000000);
        c.drawRect(0, 0, 1280, 720, p);

        p.setColor(0xf01b2b22);
        c.drawRoundRect(PANEL_LEFT, PANEL_TOP, PANEL_RIGHT, PANEL_BOTTOM, 26, 26, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(0x55314a37);
        c.drawRoundRect(PANEL_LEFT, PANEL_TOP, PANEL_RIGHT, PANEL_BOTTOM, 26, 26, p);
        p.setStyle(Paint.Style.FILL);

        text(c, "退出 玩伴TV？", 640, PANEL_TOP + 68, 30, TEXT, true, true);
        text(c, "退出后需要重新打开应用", 640, PANEL_TOP + 106, 18, DIM, false, true);

        for (int i = 0; i < LABELS.length; i++) {
            float left = buttonLeft(i);
            p.setColor(i == selected ? ROW_FOCUS : ROW);
            c.drawRoundRect(left, BUTTON_TOP, left + BUTTON_WIDTH, BUTTON_TOP + BUTTON_HEIGHT, 16, 16, p);
            text(c, LABELS[i], left + BUTTON_WIDTH / 2f, BUTTON_TOP + 44, 25,
                    i == selected ? GOLD : MINT, i == selected, true);
        }

        text(c, "← → 选择 · OK 确认 · 返回键 取消", 640, PANEL_BOTTOM - 26, 17, DIM, false, true);
    }

    private void text(Canvas c, String s, float x, float y, float size, int color,
                      boolean bold, boolean center) {
        p.setColor(color);
        p.setTextSize(size);
        p.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        if (center) x = PauseDialog.centeredX(x, p.measureText(s));
        c.drawText(s, x, y, p);
    }
}
