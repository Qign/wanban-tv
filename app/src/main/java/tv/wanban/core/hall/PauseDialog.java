package tv.wanban.core.hall;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import tv.wanban.core.ui.UiTokens;

/**
 * v0.2.5.1: 九宫格暂停面板。
 *
 * <pre>
 *   音效开关      重新开始      (空)
 *   返回大厅·保留  继续游戏     返回大厅·重新
 *   手机手柄      虚拟按键      按键样式（仅手机布局）
 * </pre>
 *
 * <p>焦点永远从正中间的"继续游戏"开始；四向移动会跳过空格，不会停在看不见的按钮上。
 * "返回大厅·保留"先存档再退出，"返回大厅·重新"清档，语义和 FC 的存档行为一致。
 *
 * <p>v0.3.0.1：左下角换成「手机手柄」入口（TV / 手机布局都在），点一下弹出扫码浮层；
 * 原来的「按键样式」角落顺延到右下角，只在手机布局出现。
 */
public final class PauseDialog {
    public static final int CELL_SOUND = 0;
    public static final int CELL_RESTART = 1;
    public static final int CELL_SAVE_EXIT = 3;
    public static final int CELL_CONTINUE = 4;
    public static final int CELL_FRESH_EXIT = 5;
    public static final int CELL_PAD = 7;
    /** v0.3.0.1：左下角「手机手柄」入口（扫码配对），两种布局都可用。 */
    public static final int CELL_PHONE_PAD = 6;
    /** v0.2.5.2：手机虚拟按键的样式开关（方向键 / 摇杆），v0.3.0.1 顺延到右下角。 */
    public static final int CELL_PAD_STYLE = 8;
    static final int CELLS = 9;
    static final int EMPTY = -1;

    static final int RESULT_NONE = 0;
    public static final int RESULT_CONTINUE = 1;
    public static final int RESULT_RESTART = 2;
    public static final int RESULT_EXIT_KEEP = 3;
    public static final int RESULT_EXIT_FRESH = 4;
    public static final int RESULT_TOGGLE_SOUND = 5;
    public static final int RESULT_TOGGLE_PAD = 6;
    /* v0.2.5.2: 手机虚拟按键在方向键与摇杆之间切换。 */
    public static final int RESULT_TOGGLE_PAD_STYLE = 7;
    /** v0.3.0.1：打开 / 刷新 TV 扫码接入手柄浮层。 */
    public static final int RESULT_OPEN_PHONE_PAD = 8;

    private static final float CELL_W = 190f;
    private static final float CELL_H = 120f;
    private static final float LEFT = 335f;
    private static final float TOP = 210f;
    private static final float GAP_X = 20f;
    private static final float GAP_Y = 16f;

    private boolean visible;
    private int selected = CELL_CONTINUE;
    private boolean sound = true;
    private boolean padAvailable;
    private boolean padStick;
    private boolean padOn = true;
    /** v0.2.5.4: true = 手机布局（九键里带"按键样式"），false = 电视布局（只认三键浮层）。 */
    private boolean padPhone = true;
    /** v0.2.5.4: 只有设置页「按键调试」打开时才显示底部操作提示。 */
    private boolean keyDebug;

    public boolean visible() { return visible; }

    public void open() {
        visible = true;
        selected = CELL_CONTINUE;
    }

    public void close() {
        visible = false;
        selected = CELL_CONTINUE;
    }

    public int selected() { return selected; }

    public void select(int cell) {
        if (cellEnabled(cell)) selected = cell;
    }

    public void setSound(boolean on) { sound = on; }

    boolean sound() { return sound; }

    /** v0.2.5.2: 两参版本保留给老调用与单测，等价于“虚拟按键开着”。 */
    public void setPad(boolean available, boolean stick) {
        setPad(available, stick, true);
    }

    /** v0.2.5.2: shown 是两套虚拟按键（电视浮层 / 手机虚拟键）共用的显隐开关状态。 */
    public void setPad(boolean available, boolean stick, boolean shown) {
        setPad(available, stick, shown, true);
    }

    /** v0.2.5.4: phoneLayout 决定「按键样式」这一格在电视上是否可点（电视没有方向/摇杆）。 */
    public void setPad(boolean available, boolean stick, boolean shown, boolean phoneLayout) {
        padAvailable = available;
        padStick = stick;
        padOn = shown;
        padPhone = phoneLayout;
        if (!cellEnabled(selected)) selected = CELL_CONTINUE;
    }

    void setKeyDebug(boolean on) { keyDebug = on; }

    public boolean isEmpty(int cell) {
        /* v0.2.6.4（1220 反馈 6）：电视版虚拟按键已删除，「虚拟按键」与「按键样式」两格只在手机布局出现。
           v0.3.0.1：左下角「手机手柄」是常驻入口，两种布局都在。 */
        if (cell == CELL_PAD || cell == CELL_PAD_STYLE) return !padPhone;
        return !(cell == CELL_SOUND || cell == CELL_RESTART || cell == CELL_SAVE_EXIT
                || cell == CELL_CONTINUE || cell == CELL_FRESH_EXIT || cell == CELL_PHONE_PAD);
    }

    /**
     * v0.2.5.2: 某格此刻能不能选/能不能点。九宫格原有格子不动，只把左下角
     * 这一格打开成“手机虚拟按键样式”开关（方向键 / 摇杆）。
     */
    public boolean cellEnabled(int cell) {
        /* v0.2.6.4（1220 反馈 6）：电视版虚拟按键已删除，这两格在电视布局上直接不出现。 */
        if (cell == CELL_PAD || cell == CELL_PAD_STYLE) return padPhone;
        return !isEmpty(cell);
    }

    public static String label(int cell) {
        switch (cell) {
            case CELL_CONTINUE: return "继续游戏";
            case CELL_RESTART: return "重新开始";
            case CELL_SAVE_EXIT: return "返回大厅·保留";
            case CELL_FRESH_EXIT: return "返回大厅·重新";
            case CELL_PAD: return "虚拟按键";
            case CELL_PHONE_PAD: return "手机手柄";
            default: return "";
        }
    }

    /** 音效开关与虚拟按键的标签带当前状态，其余是固定文案。 */
    public String labelOf(int cell) {
        if (cell == CELL_SOUND) return "音效 " + (sound ? "开" : "关");
        /* v0.2.6.4（1220 反馈 6）：电视版虚拟按键已删除，这一格只在手机布局出现。 */
        if (cell == CELL_PAD) return "虚拟按键 " + (padOn ? "开" : "关");
        if (cell == CELL_PAD_STYLE) return "按键样式 " + (padStick ? "摇杆" : "方向键");
        return label(cell);
    }

    /**
     * 四向移动：越过空格继续找下一个可用格子，走到边界就停住（不环绕，避免误触）。
     */
    public void move(int dx, int dy) {
        int col = selected % 3;
        int row = selected / 3;
        while (true) {
            col += dx;
            row += dy;
            if (col < 0 || col > 2 || row < 0 || row > 2) return;
            int cell = row * 3 + col;
            if (cellEnabled(cell)) {
                selected = cell;
                return;
            }
        }
    }

    public int activate() {
        switch (selected) {
            case CELL_CONTINUE: return RESULT_CONTINUE;
            case CELL_RESTART: return RESULT_RESTART;
            case CELL_SAVE_EXIT: return RESULT_EXIT_KEEP;
            case CELL_FRESH_EXIT: return RESULT_EXIT_FRESH;
            case CELL_SOUND: return RESULT_TOGGLE_SOUND;
            case CELL_PAD: return RESULT_TOGGLE_PAD;
            case CELL_PAD_STYLE: return RESULT_TOGGLE_PAD_STYLE;
            /* v0.3.0.1：左下角手机手柄入口，弹扫码浮层。 */
            case CELL_PHONE_PAD: return RESULT_OPEN_PHONE_PAD;
            default: return RESULT_NONE;
        }
    }

    private static final int CELL_TOGGLE_PLACEHOLDER = -2;

    /* ---------- 几何：绘制与触摸命中共用 ---------- */

    /** 居中绘制辅助：给定中心点与文字宽度，返回左侧起点。 */
    public static float centeredX(float center, float width) { return center - width / 2f; }

    public static float centerX(int cell) {
        int col = Math.max(0, Math.min(8, cell)) % 3;
        return LEFT + col * (CELL_W + GAP_X) + CELL_W / 2f;
    }

    public static float centerY(int cell) {
        int row = Math.max(0, Math.min(8, cell)) / 3;
        return TOP + row * (CELL_H + GAP_Y) + CELL_H / 2f;
    }

    public int itemAt(float x, float y) {
        for (int cell = 0; cell < CELLS; cell++) {
            if (!cellEnabled(cell)) continue;
            float left = centerX(cell) - CELL_W / 2f;
            float top = centerY(cell) - CELL_H / 2f;
            if (x >= left && x <= left + CELL_W && y >= top && y <= top + CELL_H) return cell;
        }
        return EMPTY;
    }

    /** 触摸/鼠标直接点某格时同时把焦点移过去，视觉与操作保持一致。 */
    int tapAt(float x, float y) {
        int cell = itemAt(x, y);
        if (cell != EMPTY) select(cell);
        return cell;
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    void draw(Canvas c) {
        if (!visible) return;
        /* v0.3.0：遮罩 / 面板 / 按钮 / 焦点态全部走 UiTokens，字号收敛到五级 Type Scale。 */
        paint.setColor(UiTokens.SCRIM);
        c.drawRect(0, 0, 1280f, 720f, paint);

        paint.setColor(UiTokens.SURFACE_ELEVATED);
        rect.set(300f, 150f, 980f, 650f);
        c.drawRoundRect(rect, UiTokens.RADIUS_SHEET, UiTokens.RADIUS_SHEET, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(UiTokens.OUTLINE);
        c.drawRoundRect(rect, UiTokens.RADIUS_SHEET, UiTokens.RADIUS_SHEET, paint);
        paint.setStyle(Paint.Style.FILL);

        text(c, "暂停", 640f, 190f, UiTokens.SP_SUBTITLE, UiTokens.TEXT_PRIMARY, true);
        /* v0.2.5.4: 面板底部操作提示也归「按键调试」管，默认不显示。 */
        if (keyDebug) text(c, "方向键移动 · OK 确认", 640f, 680f, UiTokens.SP_BODY,
                UiTokens.TEXT_MUTED, false);

        for (int cell = 0; cell < CELLS; cell++) {
            if (!cellEnabled(cell)) continue;
            float cx = centerX(cell);
            float cy = centerY(cell);
            rect.set(cx - CELL_W / 2f, cy - CELL_H / 2f, cx + CELL_W / 2f, cy + CELL_H / 2f);
            boolean focus = cell == selected;
            paint.setColor(focus ? UiTokens.FOCUS_SURFACE : UiTokens.SURFACE);
            c.drawRoundRect(rect, UiTokens.RADIUS_CARD, UiTokens.RADIUS_CARD, paint);
            if (focus) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(UiTokens.FOCUS_STROKE);
                paint.setColor(UiTokens.PRIMARY);
                c.drawRoundRect(rect, UiTokens.RADIUS_CARD, UiTokens.RADIUS_CARD, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            String text = labelOf(cell);
            float size = text.length() > 7 ? UiTokens.SP_CAPTION : UiTokens.SP_BODY;
            text(c, text, cx, cy + 8f, size,
                    focus ? UiTokens.TEXT_PRIMARY : UiTokens.TEXT_SECONDARY, true);
        }
    }

    private void text(Canvas c, String value, float cx, float baseline, float size, int color, boolean bold) {
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFakeBoldText(bold);
        c.drawText(value, cx, baseline, paint);
        paint.setFakeBoldText(false);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    /** 供绘制层画标题栏/测试断言使用。 */
    public static String[] layout() {
        return new String[]{
                "音效开关", "重新开始", "",
                "返回大厅·保留", "继续游戏", "返回大厅·重新",
                "手机手柄", "虚拟按键", "按键样式"
        };
    }

    public static int cellAt(int row, int col) {
        if (row < 0 || row > 2 || col < 0 || col > 2) return EMPTY;
        int cell = row * 3 + col;
        /* v0.2.6.4：静态版本只认固定格子，电视上那两格由 cellEnabled 挡住。
           v0.3.0.1：左下角换成手机手柄，按键样式顺延到右下角。 */
        boolean fixed = cell == CELL_SOUND || cell == CELL_RESTART || cell == CELL_SAVE_EXIT
                || cell == CELL_CONTINUE || cell == CELL_FRESH_EXIT
                || cell == CELL_PHONE_PAD || cell == CELL_PAD || cell == CELL_PAD_STYLE;
        return fixed ? cell : EMPTY;
    }
}
