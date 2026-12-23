package tv.wanban.core.hall;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import tv.wanban.core.ui.UiTokens;

/**
 * v0.2.5.2: 大厅卡片的“更多设置”弹层，按 1219 遥控器定义由菜单键呼出。
 *
 * <pre>
 *   对已安装的游戏：收藏/取消收藏 · 进入游戏 · 移除游戏
 *   点“移除游戏”先切成二次确认：确定移除 · 取消
 * </pre>
 *
 * <p>未下载的市场卡片不弹这个层（由 ArcadeView 在按键入口拦掉），
 * 因此这里只管“已就绪的游戏”。焦点默认停在“进入游戏”，左右移动，OK 确认，返回键关闭。
 */
public final class GameCardMenu {
    public static final int ACT_FAVORITE = 0;
    public static final int ACT_ENTER = 1;
    public static final int ACT_REMOVE = 2;

    public static final int RESULT_NONE = 0;
    public static final int RESULT_TOGGLE_FAVORITE = 1;
    public static final int RESULT_ENTER = 2;
    public static final int RESULT_CONFIRM_REMOVE = 3;
    public static final int RESULT_CANCEL_REMOVE = 4;

    static final float PANEL_LEFT = 310f;
    /** v0.2.5.9: 上沿 140 → 120，给按键说明腾出一行位置。 */
    static final float PANEL_TOP = 120f;
    static final float PANEL_RIGHT = 970f;
    /** v0.2.5.9: 下沿 580 → 600；按钮区（BTN_TOP）保持不动。 */
    static final float PANEL_BOTTOM = 600f;
    public static final float BTN_W = 196f;
    public static final float BTN_H = 88f;
    static final float BTN_GAP = UiTokens.CARD_GAP;
    public static final float BTN_TOP = 430f;
    static final float DESIGN_W = 1280f;
    static final float DESIGN_H = 720f;

    private boolean visible;
    private boolean confirming;
    private String gameId;
    public int index = ACT_ENTER;

    public boolean visible() { return visible; }

    public boolean confirming() { return confirming; }

    public String gameId() { return gameId; }

    public int index() { return index; }

    /** 直接设置焦点（FocusModel.focus / 悬停用）；越界忽略。 */
    public void select(int next) {
        if (!visible) return;
        if (next >= 0 && next < count()) index = next;
    }

    public void open(String id) {
        visible = true;
        confirming = false;
        gameId = id;
        index = ACT_ENTER;
    }

    public void close() {
        visible = false;
        confirming = false;
        gameId = null;
        index = ACT_ENTER;
    }

    public int count() { return confirming ? 2 : 3; }

    /** 从左到右移动焦点，不环绕，避免遥控器一路按到意外的按钮上。 */
    public void move(int dx) {
        if (!visible) return;
        int next = index + (dx > 0 ? 1 : -1);
        if (next < 0 || next >= count()) return;
        index = next;
    }

    public String label(int i, boolean favorite) {
        if (confirming) {
            return i == 0 ? "确定移除" : "取消";
        }
        if (i == ACT_FAVORITE) return favorite ? "取消收藏" : "收藏";
        if (i == ACT_ENTER) return "进入游戏";
        return "移除游戏";
    }

    /**
     * 确认当前按钮。移除要二次确认，所以第一次按只切状态、返回 RESULT_NONE，
     * 由 ArcadeView 重绘；真正删除只发生在确认态按下“确定移除”之后。
     *
     * <p>v0.2.5.8（1219 反馈「移除确认后没删除」）：确认态默认焦点必须落在「确定移除」，
     * 且离开确认态时复位。原来切确认态时 {@code index = 1} 把焦点停在「取消」上，
     * 用户再按一次 OK 走的是取消分支，看着就像“确认了却没删”。
     */
    public int activate() {
        if (!visible) return RESULT_NONE;
        if (confirming) {
            boolean remove = index == 0;
            confirming = false;
            index = ACT_REMOVE;
            return remove ? RESULT_CONFIRM_REMOVE : RESULT_CANCEL_REMOVE;
        }
        if (index == ACT_FAVORITE) return RESULT_TOGGLE_FAVORITE;
        if (index == ACT_ENTER) return RESULT_ENTER;
        confirming = true;
        index = 0;
        return RESULT_NONE;
    }

    /* ---------- 几何 ---------- */

    public static float buttonLeft(int i, int n) {
        float total = n * BTN_W + (n - 1) * BTN_GAP;
        return (DESIGN_W - total) / 2f + i * (BTN_W + BTN_GAP);
    }

    /** 触摸/鼠标命中；返回按钮下标，未命中返回 -1。 */
    public int itemAt(float x, float y) {
        if (!visible) return -1;
        if (y < BTN_TOP || y > BTN_TOP + BTN_H) return -1;
        int n = count();
        for (int i = 0; i < n; i++) {
            float left = buttonLeft(i, n);
            if (x >= left && x <= left + BTN_W) return i;
        }
        return -1;
    }

    public int tapAt(float x, float y) {
        int hit = itemAt(x, y);
        if (hit >= 0) index = hit;
        return hit;
    }

    /** 点在面板外就当成“关闭”。 */
    public boolean outside(float x, float y) {
        return x < PANEL_LEFT || x > PANEL_RIGHT || y < PANEL_TOP || y > PANEL_BOTTOM;
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    /* ---------- v0.2.5.9：按键说明排版（弹窗与市场引导卡共用） ---------- */

    /** 人工确认过「方向键 + A 就能玩」的条目才显示这一行。 */
    static final String REMOTE_HINT = "遥控器可玩 · 方向键 + A 即可";
    /** v0.2.5.9: 上下方向键也能切按钮，提示语跟着改。 */
    static final String HINT = "菜单键呼出 · 上下左右选 · OK 确认 · 返回键关闭";
    static final float CONTROLS_W = 600f;
    static final float CONTROLS_TOP = 290f;
    static final float CTL_SIZE = UiTokens.SP_BODY;
    static final float CTL_LINE_H = UiTokens.SP_BODY * 1.5f;
    static final int CTL_MAX_LINES = 3;

    /**
     * v0.2.5.9: 按估算字宽把按键说明折成最多 {@code maxLines} 行。
     *
     * <p>纯字符计算，不碰 Paint，因此可以在 JVM 单测里直接验证；
     * 中文按一个字宽、ASCII 按 0.55 个字宽估算，断行优先落在「·」两侧的空格上。
     */
    public static java.util.List<String> wrap(String text, float size, float width, int maxLines) {
        java.util.List<String> lines = new java.util.ArrayList<String>();
        String rest = text == null ? "" : text.trim();
        while (!rest.isEmpty() && lines.size() < maxLines) {
            if (measure(rest, size) <= width) {
                lines.add(rest);
                break;
            }
            int fit = 0;
            float used = 0f;
            int space = -1;
            while (fit < rest.length()) {
                float next = used + charWidth(rest.charAt(fit), size);
                if (next > width) break;
                used = next;
                fit++;
                if (rest.charAt(fit - 1) == ' ') space = fit - 1;
            }
            if (fit <= 0) fit = 1;
            int cut = space > 0 ? space : fit;
            String head = rest.substring(0, cut).trim();
            if (!head.isEmpty()) lines.add(head);
            rest = rest.substring(cut).trim();
        }
        return lines;
    }

    /** v0.2.5.9: 单字宽度估算，中文与全角标点按整字、ASCII 按 0.55 字。 */
    static float charWidth(char ch, float size) {
        return size * (ch < 0x80 ? 0.55f : 1f);
    }

    public static float measure(String text, float size) {
        if (text == null) return 0f;
        float sum = 0f;
        for (int i = 0; i < text.length(); i++) sum += charWidth(text.charAt(i), size);
        return sum;
    }

    /**
     * v0.2.5.9: 管理弹窗补上精选 ROM 的按键说明；遥控器可玩只给人工确认过的条目加一行绿字。
     * 确认态不展示说明，只留原有的移除警示与问句，避免和按钮抢位置。
     */
    void draw(Canvas c, String name, String status, boolean favorite,
              String controls, boolean remotePlayable) {
        if (!visible) return;
        /* v0.3.0：弹层色值 / 圆角 / 字号全部走 UiTokens（唯一颜色源）。 */
        paint.setColor(UiTokens.SCRIM);
        c.drawRect(0, 0, DESIGN_W, DESIGN_H, paint);

        paint.setColor(UiTokens.SURFACE_ELEVATED);
        rect.set(PANEL_LEFT, PANEL_TOP, PANEL_RIGHT, PANEL_BOTTOM);
        c.drawRoundRect(rect, UiTokens.RADIUS_SHEET, UiTokens.RADIUS_SHEET, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(UiTokens.OUTLINE);
        c.drawRoundRect(rect, UiTokens.RADIUS_SHEET, UiTokens.RADIUS_SHEET, paint);
        paint.setStyle(Paint.Style.FILL);

        text(c, name == null || name.isEmpty() ? "游戏卡片" : name, 640f, 172f,
                UiTokens.SP_SUBTITLE, UiTokens.TEXT_PRIMARY, true);
        text(c, status == null ? "" : status, 640f, 214f,
                UiTokens.SP_BODY, UiTokens.TEXT_SECONDARY, false);
        if (confirming) {
            text(c, "移除后本机存档与 ROM 一并删除，之后可在市场重新下载", 640f, 300f,
                    UiTokens.SP_BODY, UiTokens.ERROR, false);
            text(c, "确定要移除这个游戏吗？", 640f, 350f,
                    UiTokens.SP_TITLE, UiTokens.TEXT_PRIMARY, true);
        } else {
            if (remotePlayable) text(c, REMOTE_HINT, 640f, 250f,
                    UiTokens.SP_BODY, UiTokens.SUCCESS, true);
            float y = CONTROLS_TOP;
            for (String line : wrap(controls, CTL_SIZE, CONTROLS_W, CTL_MAX_LINES)) {
                text(c, line, 640f, y, CTL_SIZE, UiTokens.TEXT_SECONDARY, false);
                y += CTL_LINE_H;
            }
            text(c, HINT, 640f, 404f, UiTokens.SP_BODY, UiTokens.TEXT_MUTED, false);
        }

        int n = count();
        for (int i = 0; i < n; i++) {
            float left = buttonLeft(i, n);
            rect.set(left, BTN_TOP, left + BTN_W, BTN_TOP + BTN_H);
            boolean focus = i == index;
            paint.setColor(focus ? UiTokens.FOCUS_SURFACE : UiTokens.SURFACE);
            c.drawRoundRect(rect, UiTokens.RADIUS_CARD, UiTokens.RADIUS_CARD, paint);
            if (focus) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(UiTokens.FOCUS_STROKE);
                paint.setColor(UiTokens.PRIMARY);
                c.drawRoundRect(rect, UiTokens.RADIUS_CARD, UiTokens.RADIUS_CARD, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            String label = label(i, favorite);
            text(c, label, left + BTN_W / 2f, BTN_TOP + BTN_H / 2f + 9f,
                    label.length() > 5 ? UiTokens.SP_BODY : UiTokens.SP_SUBTITLE,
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
}
