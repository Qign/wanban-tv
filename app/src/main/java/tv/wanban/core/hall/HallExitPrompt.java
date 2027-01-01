package tv.wanban.core.hall;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.KeyEvent;
import tv.wanban.core.ui.UiTokens;

/**
 * 0.2.2 版反馈 3：大厅（MENU 屏）按遥控器返回不退出，先弹两项确认框「取消 / 退出」。
 *
 * <p>默认焦点落在「退出」上，方向键左右切换，OK 确认；返回键继续视为「取消」。
 * 只有确认「退出」才结束应用。
 */
public final class HallExitPrompt {
    public static final int ITEM_CANCEL = 0, ITEM_EXIT = 1;
    public static final int RESULT_NONE = 0, RESULT_CANCEL = 1, RESULT_EXIT = 2;

    private static final String[] LABELS = {"取消", "退出"};

    // 1280 x 720 design space, same as the hall and the pause panel.
    private static final float PANEL_LEFT = 400, PANEL_TOP = 216, PANEL_RIGHT = 880, PANEL_BOTTOM = 486;
    private static final float BUTTON_WIDTH = 180, BUTTON_HEIGHT = 66, BUTTON_GAP = UiTokens.CARD_GAP;
    private static final float BUTTON_LEFT = (1280 - (BUTTON_WIDTH * 2 + BUTTON_GAP)) / 2f;
    private static final float BUTTON_TOP = 356;

    /* v0.3.0：弹层色值全部走 UiTokens（唯一颜色源），不再出现旧绿灰字面量。 */
    private static final int TEXT = UiTokens.TEXT_PRIMARY;
    private static final int MINT = UiTokens.TEXT_SECONDARY;
    private static final int GOLD = UiTokens.ACCENT;
    private static final int DIM = UiTokens.TEXT_MUTED;
    private static final int ROW = UiTokens.SURFACE;
    private static final int EDGE = UiTokens.OUTLINE;
    /* 2026-12-29 多色主题：聚焦底与聚焦描边不再静态缓存，绘制时直接读 UiTokens 当前主题值。 */

    private Paint p;   // created on first draw so unit tests stay free of Android natives
    private boolean visible;
    public int selected = ITEM_EXIT;

    public boolean isVisible() { return visible; }

    public int selected() { return selected; }

    public int items() { return LABELS.length; }

    public void open() {
        visible = true;
        selected = ITEM_EXIT;
    }

    public void close() { visible = false; }

    public void select(int item) {
        if (item >= 0 && item < items()) selected = item;
    }

    public String label(int item) {
        return item >= 0 && item < LABELS.length ? LABELS[item] : "";
    }

    /** 左右（以及上下，照顾没有侧键的遥控器）在两项之间切换，不回绕。 */
    public boolean move(int action) {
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

    public int activate() {
        switch (selected) {
            case ITEM_CANCEL: return RESULT_CANCEL;
            case ITEM_EXIT: return RESULT_EXIT;
            default: return RESULT_NONE;
        }
    }

    private float buttonLeft(int item) {
        return BUTTON_LEFT + item * (BUTTON_WIDTH + BUTTON_GAP);
    }

    public int itemAt(float x, float y) {
        for (int i = 0; i < LABELS.length; i++) {
            float left = buttonLeft(i);
            if (x >= left && x < left + BUTTON_WIDTH
                    && y >= BUTTON_TOP && y < BUTTON_TOP + BUTTON_HEIGHT) return i;
        }
        return -1;
    }

    void drawScrim(Canvas c, float width, float height) {
        if (!visible) return;
        if (p == null) p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(UiTokens.SCRIM);
        c.drawRect(0, 0, width, height, p);
    }

    /** Panel coordinates stay aligned with overlaySpace for pointer hit testing. */
    void draw(Canvas c) {
        if (!visible) return;
        if (p == null) p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(UiTokens.SURFACE_ELEVATED);
        c.drawRoundRect(PANEL_LEFT, PANEL_TOP, PANEL_RIGHT, PANEL_BOTTOM,
                UiTokens.RADIUS_SHEET, UiTokens.RADIUS_SHEET, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(EDGE);
        c.drawRoundRect(PANEL_LEFT, PANEL_TOP, PANEL_RIGHT, PANEL_BOTTOM,
                UiTokens.RADIUS_SHEET, UiTokens.RADIUS_SHEET, p);
        p.setStyle(Paint.Style.FILL);

        text(c, "退出玩伴？", 640, PANEL_TOP + 68, UiTokens.SP_SUBTITLE, TEXT, true, true);
        text(c, "退出后需要重新打开应用", 640, PANEL_TOP + 106, UiTokens.SP_BODY, DIM, false, true);

        for (int i = 0; i < LABELS.length; i++) {
            float left = buttonLeft(i);
            boolean focus = i == selected;
            p.setColor(focus ? UiTokens.FOCUS_SURFACE : ROW);
            c.drawRoundRect(left, BUTTON_TOP, left + BUTTON_WIDTH, BUTTON_TOP + BUTTON_HEIGHT,
                    UiTokens.RADIUS_CARD, UiTokens.RADIUS_CARD, p);
            if (focus) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(UiTokens.FOCUS_STROKE);
                p.setColor(UiTokens.PRIMARY);
                c.drawRoundRect(left, BUTTON_TOP, left + BUTTON_WIDTH, BUTTON_TOP + BUTTON_HEIGHT,
                        UiTokens.RADIUS_CARD, UiTokens.RADIUS_CARD, p);
                p.setStyle(Paint.Style.FILL);
            }
            text(c, LABELS[i], left + BUTTON_WIDTH / 2f, BUTTON_TOP + 44, UiTokens.SP_SUBTITLE,
                    focus ? GOLD : MINT, focus, true);
        }

        text(c, "← → 选择 · OK 确认 · 返回键 取消", 640, PANEL_BOTTOM - 26,
                UiTokens.SP_CAPTION, DIM, false, true);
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
