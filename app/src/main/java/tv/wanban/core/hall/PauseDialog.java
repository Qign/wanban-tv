package tv.wanban.core.hall;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.service.music.MusicQueue;

/**
 * 游戏内暂停面板：按 DS-05 / 规范 §13.1 九宫格设计稿摆放。
 *
 * <pre>
 *   返回大厅·保留   重新开始       可扩展（占位）
 *   音效 开|关      继续（主键）    返回大厅
 *   手机手柄        虚拟按键 开|关   可扩展（占位）
 * </pre>
 *
 * <p>面板 680×632 画板 px（#161A23 r18），格 196×160 r14、列间距 16、行间距 16，
 * 中心「继续」固定 brand/primary 实心 + bg/base 图标文案；占位格 bg/inset 画「可扩展」不可聚焦。
 * 坐标按规范 §12.1 由 1920×1080 画板 px 乘 {@link UiTokens#BOARD_TO_DESIGN} 映射到 1280×720 Canvas。
 */
public final class PauseDialog {
    /* 格编号 = 九宫格槽位 row * 3 + col。 */
    public static final int CELL_SAVE_EXIT = 0;
    public static final int CELL_RESTART = 1;
    public static final int CELL_SOUND = 3;
    public static final int CELL_CONTINUE = 4;
    public static final int CELL_FRESH_EXIT = 5;
    public static final int CELL_PHONE_PAD = 6;
    public static final int CELL_PAD = 7;
    public static final int CELLS = 9;
    static final int EMPTY = -1;
    /** D-067：音乐横条槽位的焦点索引从九宫格之后顺延，九宫格 0..8 逻辑不动。 */
    public static final int MUSIC_BASE = CELLS;

    static final int RESULT_NONE = 0;
    public static final int RESULT_CONTINUE = 1;
    public static final int RESULT_RESTART = 2;
    public static final int RESULT_EXIT_KEEP = 3;
    public static final int RESULT_EXIT_FRESH = 4;
    public static final int RESULT_TOGGLE_SOUND = 5;
    public static final int RESULT_TOGGLE_PAD = 6;
    public static final int RESULT_OPEN_PHONE_PAD = 8;
    public static final int RESULT_MUSIC_PREV = 10;
    public static final int RESULT_MUSIC_FAV = 11;
    public static final int RESULT_MUSIC_TOGGLE = 12;
    public static final int RESULT_MUSIC_NEXT = 13;
    /** v0.5.5.5：停止键（RESULT_MUSIC_PREV + MusicBar.ACTION_STOP），只停播放服务、保留队列。 */
    public static final int RESULT_MUSIC_STOP = 14;

    public static final String TITLE = "游戏已暂停";
    public static final String PLACEHOLDER_LABEL = "可扩展";
    public static final String FOOT_HINT = "方向键 移动焦点 · Enter 确认 · Back 返回游戏";

    /* ---------- 画板 px 几何 ---------- */
    /* v0.5.5.1：面板加高一行放 MusicBar 横条槽位（D-067 桌面图标布局，九宫格不动）。 */
    private static final float PANEL_W_B = 680f, PANEL_H_B = 744f, PANEL_R_B = 18f;
    private static final float CELL_W_B = 196f, CELL_H_B = 160f, CELL_R_B = 14f;
    private static final float GRID_LEFT_B = 30f;  /* (680 - (3*196 + 2*16)) / 2 = 30，水平居中 */
    private static final float GRID_TOP_B = 96f;   /* 行 y = 96 / 272 / 448 */
    private static final float STEP_X_B = 212f;    /* 196 + 16 */
    private static final float STEP_Y_B = 176f;    /* 160 + 16 */

    /* ---------- Canvas 单位（画板 × 2/3） ---------- */
    private static final float PANEL_W = bp(PANEL_W_B), PANEL_H = bp(PANEL_H_B);
    private static final float PANEL_LEFT = (UiTokens.DESIGN_W - PANEL_W) / 2f;
    private static final float PANEL_TOP = (UiTokens.DESIGN_H - PANEL_H) / 2f;
    private static final float CELL_W = bp(CELL_W_B), CELL_H = bp(CELL_H_B);

    private final MusicBar musicBar = new MusicBar();
    private int musicFocus = -1;

    private boolean visible;
    private int selected = CELL_CONTINUE;
    private boolean sound = true;
    private boolean padAvailable;
    private boolean padStick;
    private boolean padOn = true;
    private boolean padPhone = true;
    private boolean keyDebug;
    private String clockText = "";

    private static float bp(float boardPx) { return UiTokens.fromBoard(boardPx); }

    public boolean visible() { return visible; }

    public void open() {
        visible = true;
        selected = CELL_CONTINUE;
        musicFocus = -1;
        clockText = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                .format(new java.util.Date());
    }

    public void close() {
        visible = false;
        selected = CELL_CONTINUE;
        musicFocus = -1;
    }

    /** 当前焦点：0..8 九宫格，9..13 音乐横条五键（上一首 / 收藏 / 暂停播放 / 下一首 / 停止）。 */
    public int selected() { return musicFocus >= 0 ? MUSIC_BASE + musicFocus : selected; }

    public void select(int cell) {
        if (cell >= MUSIC_BASE && cell < MUSIC_BASE + MusicBar.ACTION_COUNT) {
            if (musicBar.actionEnabled(cell - MUSIC_BASE)) musicFocus = cell - MUSIC_BASE;
            return;
        }
        if (cellEnabled(cell)) selected = cell;
    }

    public void setMusic(MusicQueue.MusicSnapshot snapshot) { musicBar.set(snapshot); }

    public MusicBar musicBar() { return musicBar; }

    public boolean musicAvailable() { return musicBar.available(); }

    public boolean musicBarFocused() { return musicFocus >= 0; }

    /** 从九宫格底行下移进入音乐条，默认停在「暂停/播放」键。 */
    public boolean enterMusicBar() {
        if (!musicBar.available()) return false;
        musicFocus = musicBar.actionEnabled(MusicBar.ACTION_TOGGLE) ? MusicBar.ACTION_TOGGLE : MusicBar.ACTION_FAV;
        return true;
    }

    /**
     * 音乐条上移回到九宫格（按横向位置就近归列）。
     * v0.5.5.6：同列自下而上找第一个可用格——占位格（8）与电视上关闭的虚拟按键格（7）直接穿透，不卡住。
     */
    public void leaveMusicBar() {
        if (musicFocus < 0) return;
        int col = musicFocus <= 0 ? 0 : (musicFocus <= 2 ? 1 : 2);
        musicFocus = -1;
        int cell = firstEnabledUp(col);
        if (cell < 0) cell = firstEnabledUp(col == 0 ? 1 : (col == 1 ? 2 : 1));
        if (cell < 0) cell = firstEnabledUp(col == 0 ? 2 : 0);
        if (cell >= 0) selected = cell;
    }

    /** 同列自下而上找第一个可用格：占位格 / 不可用格直接穿透。 */
    private int firstEnabledUp(int col) {
        for (int row = 2; row >= 0; row--) {
            int cell = row * 3 + col;
            if (cellEnabled(cell)) return cell;
        }
        return -1;
    }

    public void setMusicButtonFocus(int index) {
        musicFocus = index >= 0 && index < MusicBar.ACTION_COUNT && musicBar.actionEnabled(index) ? index : -1;
    }

    public void setSound(boolean on) { sound = on; }

    boolean sound() { return sound; }

    public void setClock(String clock) { clockText = clock == null ? "" : clock; }

    public void setPad(boolean available, boolean stick) {
        setPad(available, stick, true);
    }

    public void setPad(boolean available, boolean stick, boolean shown) {
        setPad(available, stick, shown, true);
    }

    public void setPad(boolean available, boolean stick, boolean shown, boolean phoneLayout) {
        padAvailable = available;
        padStick = stick;
        padOn = shown;
        padPhone = phoneLayout;
        if (!cellEnabled(selected)) selected = CELL_CONTINUE;
    }

    void setKeyDebug(boolean on) { keyDebug = on; }

    /** 占位槽 2 / 8 恒为空格；电视布局下「虚拟按键」格按设计口径不启用。 */
    public boolean isEmpty(int cell) {
        if (cell == 2 || cell == 8 || cell < 0 || cell >= CELLS) return true;
        if (cell == CELL_PAD) return !padPhone;
        return !(cell == CELL_SOUND || cell == CELL_RESTART || cell == CELL_SAVE_EXIT
                || cell == CELL_CONTINUE || cell == CELL_FRESH_EXIT || cell == CELL_PHONE_PAD);
    }

    public boolean cellEnabled(int cell) {
        return !isEmpty(cell);
    }

    public static String label(int cell) {
        switch (cell) {
            case CELL_SAVE_EXIT: return "返回大厅·保留";
            case CELL_RESTART: return "重新开始";
            case CELL_SOUND: return "音效";
            case CELL_CONTINUE: return "继续";
            case CELL_FRESH_EXIT: return "返回大厅";
            case CELL_PHONE_PAD: return "手机手柄";
            case CELL_PAD: return "虚拟按键";
            default: return "";
        }
    }

    public String labelOf(int cell) {
        if (cell == CELL_SOUND) return "音效 " + (sound ? "开" : "关");
        if (cell == CELL_PAD) return "虚拟按键 " + (padOn ? "开" : "关");
        return label(cell);
    }

    /** 四向移动：越过空格（占位格 / 电视上关闭的虚拟按键格）继续找下一个可用格，边界停住不循环。 */
    public void move(int dx, int dy) {
        if (dx == 0 && dy == 0) return;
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
        if (musicFocus >= 0) {
            if (!musicBar.actionEnabled(musicFocus)) return RESULT_NONE;
            return RESULT_MUSIC_PREV + musicFocus;
        }
        switch (selected) {
            case CELL_CONTINUE: return RESULT_CONTINUE;
            case CELL_RESTART: return RESULT_RESTART;
            case CELL_SAVE_EXIT: return RESULT_EXIT_KEEP;
            case CELL_FRESH_EXIT: return RESULT_EXIT_FRESH;
            case CELL_SOUND: return RESULT_TOGGLE_SOUND;
            case CELL_PAD: return RESULT_TOGGLE_PAD;
            case CELL_PHONE_PAD: return RESULT_OPEN_PHONE_PAD;
            default: return RESULT_NONE;
        }
    }

    /* ---------- 几何：绘制与触摸命中共用 ---------- */

    public static float centeredX(float center, float width) { return center - width / 2f; }

    public static float centerX(int cell) {
        int slot = Math.max(0, Math.min(8, cell));
        float leftB = GRID_LEFT_B + (slot % 3) * STEP_X_B;
        return bp(PANEL_LEFT_B() + leftB) + CELL_W / 2f;
    }

    private static float PANEL_LEFT_B() { return (UiTokens.BOARD_W - PANEL_W_B) / 2f; }

    public static float centerY(int cell) {
        int slot = Math.max(0, Math.min(8, cell));
        float topB = GRID_TOP_B + (slot / 3) * STEP_Y_B;
        return bp((UiTokens.BOARD_H - PANEL_H_B) / 2f + topB) + CELL_H / 2f;
    }

    private static float cellLeft(int cell) {
        return PANEL_LEFT + bp(GRID_LEFT_B + (cell % 3) * STEP_X_B);
    }

    private static float cellTop(int cell) {
        return PANEL_TOP + bp(GRID_TOP_B + (cell / 3) * STEP_Y_B);
    }

    public int itemAt(float x, float y) {
        for (int cell = 0; cell < CELLS; cell++) {
            if (!cellEnabled(cell)) continue;
            float left = cellLeft(cell), top = cellTop(cell);
            if (x >= left && x <= left + CELL_W && y >= top && y <= top + CELL_H) return cell;
        }
        int action = musicBar.buttonAt(x, y,
                PANEL_LEFT + bp(MusicBar.BAR_LEFT_B), PANEL_TOP + bp(MusicBar.BAR_TOP_B));
        if (action >= 0 && musicBar.actionEnabled(action)) return MUSIC_BASE + action;
        return EMPTY;
    }

    int tapAt(float x, float y) {
        int cell = itemAt(x, y);
        if (cell != EMPTY) select(cell);
        return cell;
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    /** 0.5.2.8 反馈 3：格子按钮文字强制常规体，避免系统字体/伪粗体回退成加粗。 */
    private static final Typeface LABEL_FACE = Typeface.create("sans-serif", Typeface.NORMAL);

    void draw(Canvas c) {
        if (!visible) return;
        paint.setFakeBoldText(false);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(UiTokens.alpha(UiTokens.Colors.OVERLAY_SCRIM, 60f));
        c.drawRect(0, 0, UiTokens.DESIGN_W, UiTokens.DESIGN_H, paint);

        /* 面板 680×632 r18 #161A23 + 1px #2C3341 */
        float pr = bp(PANEL_R_B);
        rect.set(PANEL_LEFT, PANEL_TOP, PANEL_LEFT + PANEL_W, PANEL_TOP + PANEL_H);
        paint.setColor(UiTokens.Colors.BG_SURFACE);
        c.drawRoundRect(rect, pr, pr, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        paint.setColor(UiTokens.Colors.BORDER_OUTLINE);
        c.drawRoundRect(rect, pr, pr, paint);
        paint.setStyle(Paint.Style.FILL);

        /* 标题「游戏已暂停」左上 + 时钟 HH:mm 右上 */
        UiTokens.TypeToken titleType = UiTokens.Type.TV_BODY_L.withWeight(600);
        /* 0.5.2.7 反馈：面板时钟加大到 32px（与标题同号）并改主文字色，不再用过小的弱化灰字。 */
        UiTokens.TypeToken clockType = UiTokens.Type.TV_TITLE_M;
        float headBase = titleType.baseline(PANEL_TOP + bp(28f));
        textLeft(c, TITLE, PANEL_LEFT + bp(32f), headBase, titleType, UiTokens.Colors.TEXT_PRIMARY, 600);
        if (clockText == null || clockText.isEmpty()) {
            clockText = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                    .format(new java.util.Date());
        }
        paint.setTextSize(clockType.size());
        paint.setTypeface(clockType.typeface());
        float cw = paint.measureText(clockText);
        textLeft(c, clockText, PANEL_LEFT + PANEL_W - bp(32f) - cw,
                clockType.baseline(PANEL_TOP + bp(28f)),
                clockType, UiTokens.Colors.TEXT_PRIMARY, clockType.weight);

        /* 0.5.2.7/0.5.2.8 反馈：九宫格按钮文字（重新开始 / 音效 / 返回大厅 / 手机手柄等）
         * 统一显式常规体 400，不再加粗。 */
        UiTokens.TypeToken labelType = UiTokens.Type.TV_BODY_S;
        for (int cell = 0; cell < CELLS; cell++) {
            float left = cellLeft(cell), top = cellTop(cell);
            float rad = bp(CELL_R_B);
            rect.set(left, top, left + CELL_W, top + CELL_H);
            boolean enabled = cellEnabled(cell);
            boolean focus = enabled && cell == selected;
            boolean primary = cell == CELL_CONTINUE;

            if (!enabled) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(UiTokens.Colors.BG_INSET);
                c.drawRoundRect(rect, rad, rad, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1f);
                paint.setColor(UiTokens.Colors.BORDER_OUTLINE);
                c.drawRoundRect(rect, rad, rad, paint);
                paint.setStyle(Paint.Style.FILL);
                UiTokens.TypeToken phType = UiTokens.Type.TV_LABEL_M;
                textCenter(c, PLACEHOLDER_LABEL, left + CELL_W / 2f,
                        labelType.baseline(top + bp(58f)) + bp(8f),
                        phType, UiTokens.Colors.TEXT_DISABLED, false);
                continue;
            }

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(primary ? UiTokens.Colors.BRAND_PRIMARY
                    : (focus ? UiTokens.Colors.BG_FOCUS : UiTokens.Colors.BG_ELEVATED));
            c.drawRoundRect(rect, rad, rad, paint);
            if (focus) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(UiTokens.FOCUS_STROKE);
                paint.setColor(primary ? UiTokens.Colors.TEXT_PRIMARY : UiTokens.Colors.BRAND_PRIMARY);
                float half = UiTokens.FOCUS_STROKE / 2f;
                c.drawRoundRect(left - half, top - half, left + CELL_W + half, top + CELL_H + half,
                        rad + half, rad + half, paint);
                paint.setStyle(Paint.Style.FILL);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1f);
                paint.setColor(UiTokens.Colors.BORDER_OUTLINE);
                c.drawRoundRect(rect, rad, rad, paint);
                paint.setStyle(Paint.Style.FILL);
            }

            int fg = primary ? UiTokens.Colors.BG_BASE : UiTokens.Colors.TEXT_SECONDARY;
            float cx = left + CELL_W / 2f;
            drawCellIcon(c, cell, cx, top + bp(56f), bp(32f), fg);
            String text = labelOf(cell);
            String shown = fitLabel(text, labelType, CELL_W - bp(16f));
            textCenter(c, shown, cx, labelType.baseline(top + bp(94f)),
                    labelType, primary ? UiTokens.Colors.BG_BASE : UiTokens.Colors.TEXT_SECONDARY, false);
        }

        /* D-067 音乐横条槽位（与九宫格同级，不占 9 格、不挤底部） */
        musicBar.draw(c, PANEL_LEFT + bp(MusicBar.BAR_LEFT_B), PANEL_TOP + bp(MusicBar.BAR_TOP_B), musicFocus);

        /* 底部操作提示 */
        UiTokens.TypeToken hintType = UiTokens.Type.TV_BODY_S;
        textCenter(c, FOOT_HINT, UiTokens.DESIGN_W / 2f,
                PANEL_TOP + PANEL_H + bp(40f), hintType, UiTokens.Colors.TEXT_MUTED, false);
    }

    private String fitLabel(String s, UiTokens.TypeToken type, float maxW) {
        paint.setTextSize(type.size());
        paint.setTypeface(LABEL_FACE);
        if (paint.measureText(s) <= maxW) return s;
        String out = s;
        while (out.length() > 1 && paint.measureText(out + "…") > maxW) {
            out = out.substring(0, out.length() - 1);
        }
        return out + "…";
    }

    /** 自绘矢量小图标（32 画板 px 尺寸档），不依赖 emoji 字体。 */
    private void drawCellIcon(Canvas c, int cell, float cx, float cy, float s, int color) {
        paint.setColor(color);
        paint.setStrokeWidth(s * 0.11f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        float r = s / 2f;
        switch (cell) {
            case CELL_CONTINUE: {
                paint.setStyle(Paint.Style.FILL);
                path.reset();
                path.moveTo(cx - r * 0.55f, cy - r * 0.8f);
                path.lineTo(cx + r * 0.85f, cy);
                path.lineTo(cx - r * 0.55f, cy + r * 0.8f);
                path.close();
                c.drawPath(path, paint);
                break;
            }
            case CELL_SAVE_EXIT: { /* 带存档点的房子 */
                paint.setStyle(Paint.Style.STROKE);
                path.reset();
                path.moveTo(cx - r * 0.85f, cy - r * 0.1f);
                path.lineTo(cx, cy - r * 0.85f);
                path.lineTo(cx + r * 0.85f, cy - r * 0.1f);
                path.moveTo(cx - r * 0.6f, cy - r * 0.32f);
                path.lineTo(cx - r * 0.6f, cy + r * 0.8f);
                path.lineTo(cx + r * 0.6f, cy + r * 0.8f);
                path.lineTo(cx + r * 0.6f, cy - r * 0.32f);
                c.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy + r * 0.25f, s * 0.11f, paint);
                break;
            }
            case CELL_RESTART: { /* 重开回旋箭头 */
                paint.setStyle(Paint.Style.STROKE);
                rect.set(cx - r * 0.78f, cy - r * 0.78f, cx + r * 0.78f, cy + r * 0.78f);
                c.drawArc(rect, -55f, 275f, false, paint);
                path.reset();
                float ax = cx + r * 0.44f, ay = cy - r * 0.62f;
                path.moveTo(ax - s * 0.22f, ay - s * 0.04f);
                path.lineTo(ax + s * 0.04f, ay - s * 0.06f);
                path.lineTo(ax + s * 0.02f, ay - s * 0.30f);
                c.drawPath(path, paint);
                break;
            }
            case CELL_SOUND: { /* 喇叭 + 声波 / 静音叉 */
                paint.setStyle(Paint.Style.FILL);
                path.reset();
                path.moveTo(cx - r * 0.85f, cy - r * 0.32f);
                path.lineTo(cx - r * 0.4f, cy - r * 0.32f);
                path.lineTo(cx + r * 0.05f, cy - r * 0.78f);
                path.lineTo(cx + r * 0.05f, cy + r * 0.78f);
                path.lineTo(cx - r * 0.4f, cy + r * 0.32f);
                path.lineTo(cx - r * 0.85f, cy + r * 0.32f);
                path.close();
                c.drawPath(path, paint);
                paint.setStyle(Paint.Style.STROKE);
                if (sound) {
                    rect.set(cx - r * 0.25f, cy - r * 0.5f, cx + r * 0.65f, cy + r * 0.5f);
                    c.drawArc(rect, -50f, 100f, false, paint);
                    rect.set(cx - r * 0.15f, cy - r * 0.82f, cx + r * 1.05f, cy + r * 0.82f);
                    c.drawArc(rect, -48f, 96f, false, paint);
                } else {
                    c.drawLine(cx + r * 0.3f, cy - r * 0.32f, cx + r * 0.95f, cy + r * 0.32f, paint);
                    c.drawLine(cx + r * 0.95f, cy - r * 0.32f, cx + r * 0.3f, cy + r * 0.32f, paint);
                }
                break;
            }
            case CELL_FRESH_EXIT: { /* 出口门 + 右箭头（不保留） */
                paint.setStyle(Paint.Style.STROKE);
                path.reset();
                path.moveTo(cx - r * 0.15f, cy - r * 0.8f);
                path.lineTo(cx - r * 0.8f, cy - r * 0.8f);
                path.lineTo(cx - r * 0.8f, cy + r * 0.8f);
                path.lineTo(cx - r * 0.15f, cy + r * 0.8f);
                path.moveTo(cx - r * 0.25f, cy);
                path.lineTo(cx + r * 0.85f, cy);
                path.moveTo(cx + r * 0.4f, cy - r * 0.42f);
                path.lineTo(cx + r * 0.85f, cy);
                path.lineTo(cx + r * 0.4f, cy + r * 0.42f);
                c.drawPath(path, paint);
                break;
            }
            case CELL_PHONE_PAD: { /* 手机轮廓 */
                paint.setStyle(Paint.Style.STROKE);
                rect.set(cx - r * 0.58f, cy - r * 0.85f, cx + r * 0.58f, cy + r * 0.85f);
                c.drawRoundRect(rect, s * 0.14f, s * 0.14f, paint);
                c.drawLine(cx - r * 0.2f, cy + r * 0.55f, cx + r * 0.2f, cy + r * 0.55f, paint);
                break;
            }
            case CELL_PAD: { /* 十字方向键 */
                paint.setStyle(Paint.Style.FILL);
                float t = s * 0.22f, len = s * 0.82f;
                c.drawRoundRect(cx - t / 2f, cy - len, cx + t / 2f, cy + len, t / 3f, t / 3f, paint);
                c.drawRoundRect(cx - len, cy - t / 2f, cx + len, cy + t / 2f, t / 3f, t / 3f, paint);
                break;
            }
            default:
                break;
        }
        /* 图标可能以 STROKE 收尾；离开前恢复默认绘制状态，避免污染后续文字/边框。 */
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStrokeJoin(Paint.Join.MITER);
    }

    private void textLeft(Canvas c, String value, float x, float baseline, UiTokens.TypeToken type,
            int color, int weight) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setTextSize(type.size());
        paint.setTypeface(UiTokens.typefaceForWeight(weight));
        paint.setFakeBoldText(false);
        paint.setTextAlign(Paint.Align.LEFT);
        c.drawText(value, x, baseline, paint);
    }

    private void textCenter(Canvas c, String value, float cx, float baseline, UiTokens.TypeToken type,
            int color, boolean bold) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setTextSize(type.size());
        paint.setTypeface(bold ? UiTokens.typefaceForWeight(600) : LABEL_FACE);
        paint.setFakeBoldText(false);
        paint.setTextAlign(Paint.Align.CENTER);
        c.drawText(value, cx, baseline, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    /** 供单测核对的九宫格槽位文案（下标 = 槽位 row*3+col；占位槽为空串）。 */
    public static String[] layout() {
        String[] out = new String[9];
        for (int i = 0; i < 9; i++) out[i] = label(i);
        return out;
    }

    public static int cellAt(int row, int col) {
        if (row < 0 || row > 2 || col < 0 || col > 2) return EMPTY;
        int slot = row * 3 + col;
        return (slot == 2 || slot == 8) ? EMPTY : slot;
    }
}
