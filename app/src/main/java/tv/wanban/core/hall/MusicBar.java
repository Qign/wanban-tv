package tv.wanban.core.hall;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

import tv.wanban.core.ui.UiTokens;
import tv.wanban.service.music.MusicQueue;

/**
 * 公共音乐控制条组件（评估稿 §5.3 / D-067：暂停面板内一条独立横条槽位，不占九宫格、不挤底部）。
 *
 * <p>纯自绘矢量图标，不依赖 emoji 字体；只读 {@link MusicQueue.MusicSnapshot}，不直接碰播放器。
 * 五个动作键（v0.5.5.5）：上一首 / 收藏 / 暂停或播放 / 下一首 / 停止；无队列或开关关闭时置灰。
 * 结束播放清空队列，主页音乐入口始终保留。
 */
public final class MusicBar {
    public static final int ACTION_PREV = 0;
    public static final int ACTION_FAV = 1;
    public static final int ACTION_TOGGLE = 2;
    public static final int ACTION_NEXT = 3;
    public static final int ACTION_STOP = 4;
    public static final int ACTION_COUNT = 5;

    /* 画板 px（相对面板左上角） */
    public static final float BAR_LEFT_B = 30f;
    public static final float BAR_TOP_B = 624f;
    public static final float BAR_W_B = 620f;
    public static final float BAR_H_B = 96f;

    /* 5 键时单键收窄到 64、间距 8：5*64 + 4*8 = 352，曲名区仍留约 210 画板 px。 */
    private static final float BTN_W_B = 64f, BTN_H_B = 64f, BTN_GAP_B = 8f;
    private static final float BTN_TOP_B = 16f, BTN_RIGHT_B = 20f;
    private static final float BTN_START_B = BAR_W_B - BTN_RIGHT_B - (ACTION_COUNT * BTN_W_B + (ACTION_COUNT - 1) * BTN_GAP_B);
    private static final float TEXT_LEFT_B = 20f;
    private static final float TEXT_RIGHT_B = BTN_START_B - 16f;

    private static final Typeface LABEL_FACE = Typeface.create("sans-serif", Typeface.NORMAL);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private MusicQueue.MusicSnapshot state = new MusicQueue.MusicSnapshot(
            MusicQueue.State.IDLE, "", false, true, false, false, false, "");

    public void set(MusicQueue.MusicSnapshot snapshot) {
        state = snapshot == null ? new MusicQueue.MusicSnapshot(
                MusicQueue.State.IDLE, "", false, true, false, false, false, "") : snapshot;
    }

    public MusicQueue.MusicSnapshot state() { return state; }

    private boolean emptyPlayEntry;
    public void setEmptyPlayEntry(boolean enabled) { emptyPlayEntry = enabled; }
    public boolean available() { return emptyPlayEntry || state.playable(); }

    public boolean actionEnabled(int action) {
        if (action == ACTION_STOP) return state.hasQueue || state.switching;
        if (action == ACTION_FAV) return state.hasQueue;
        if (action == ACTION_TOGGLE && emptyPlayEntry) return !state.busy() && !state.switching;
        if (!state.playable()) return false;
        if (action == ACTION_TOGGLE) return !state.busy();
        if (action == ACTION_PREV) return state.canPrev;
        if (action == ACTION_NEXT) return state.canNext;
        return false;
    }

    /** 命中测试：坐标为 Canvas 像素，barLeft / barTop 为本条左上角。 */
    public int buttonAt(float x, float y, float barLeft, float barTop) {
        for (int i = 0; i < ACTION_COUNT; i++) {
            float bx = barLeft + bp(BTN_START_B + i * (BTN_W_B + BTN_GAP_B));
            float by = barTop + bp(BTN_TOP_B);
            if (x >= bx && x <= bx + bp(BTN_W_B) && y >= by && y <= by + bp(BTN_H_B)) return i;
        }
        return -1;
    }

    private static float bp(float boardPx) { return UiTokens.fromBoard(boardPx); }

    /** 在面板中绘制完整控制条；focused 为当前焦点键（0..4，-1 表示焦点不在控制条上）。 */
    public void draw(Canvas c, float barLeft, float barTop, int focused) {
        float w = bp(BAR_W_B), h = bp(BAR_H_B), r = bp(14f);
        rect.set(barLeft, barTop, barLeft + w, barTop + h);
        paint.setFakeBoldText(false);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(UiTokens.Colors.BG_ELEVATED);
        c.drawRoundRect(rect, r, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        paint.setColor(UiTokens.Colors.BORDER_OUTLINE);
        c.drawRoundRect(rect, r, r, paint);
        paint.setStyle(Paint.Style.FILL);

        /* 左：♪ + 曲名 + 状态 */
        float tx = barLeft + bp(TEXT_LEFT_B);
        float maxW = bp(TEXT_RIGHT_B - TEXT_LEFT_B);
        UiTokens.TypeToken titleType = UiTokens.Type.TV_BODY_S;
        UiTokens.TypeToken subType = UiTokens.Type.TV_LABEL_M;
        String title = "♪  " + (state.hasQueue ? state.title : "未播放");
        String shown = fit(title, titleType, maxW);
        textLeft(c, shown, tx, titleType.baseline(barTop + bp(32f)), titleType,
                state.playable() ? UiTokens.Colors.TEXT_PRIMARY : UiTokens.Colors.TEXT_DISABLED);
        textLeft(c, fit(state.statusLine(), subType, maxW), tx,
                subType.baseline(barTop + bp(66f)), subType, UiTokens.Colors.TEXT_MUTED);

        for (int i = 0; i < ACTION_COUNT; i++) {
            float bx = barLeft + bp(BTN_START_B + i * (BTN_W_B + BTN_GAP_B));
            float by = barTop + bp(BTN_TOP_B);
            float bw = bp(BTN_W_B), bh = bp(BTN_H_B), br = bp(12f);
            boolean enabled = actionEnabled(i);
            boolean focus = focused == i;
            rect.set(bx, by, bx + bw, by + bh);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(!enabled ? UiTokens.Colors.BG_INSET
                    : (focus ? UiTokens.Colors.BG_FOCUS : UiTokens.Colors.BG_SURFACE_ALT));
            c.drawRoundRect(rect, br, br, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(focus ? UiTokens.FOCUS_STROKE : 1f);
            paint.setColor(focus ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.BORDER_SUBTLE);
            if (focus) {
                float half = UiTokens.FOCUS_STROKE / 2f;
                c.drawRoundRect(bx - half, by - half, bx + bw + half, by + bh + half,
                        br + half, br + half, paint);
            } else {
                c.drawRoundRect(rect, br, br, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            int fg = !enabled ? UiTokens.Colors.TEXT_DISABLED
                    : (focus ? UiTokens.Colors.TEXT_PRIMARY : UiTokens.Colors.TEXT_SECONDARY);
            drawIcon(c, i, bx + bw / 2f, by + bh / 2f, bp(28f), fg);
        }
    }

    /** 大厅顶栏精简条：始终显示；可聚焦，单击/按 OK 打开音乐控制面板。 */
    public void drawCompact(Canvas c, float x, float y, float w, float h) {
        drawCompact(c, x, y, w, h, false);
    }

    /** focused=true 时与顶栏搜索按钮同款焦点描边（BG_SELECTED + 品牌色 2px 外框）。 */
    public void drawCompact(Canvas c, float x, float y, float w, float h, boolean focused) {
        float r = UiTokens.Shape.PILL;
        float half = UiTokens.FOCUS_STROKE / 2f;
        rect.set(x, y, x + w, y + h);
        paint.setFakeBoldText(false);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(focused ? UiTokens.Colors.BG_SELECTED : UiTokens.Colors.BG_SURFACE_ALT);
        c.drawRoundRect(rect, r, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(focused ? UiTokens.FOCUS_STROKE : 1f);
        paint.setColor(focused ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.BORDER_OUTLINE);
        if (focused) {
            c.drawRoundRect(x - half, y - half, x + w + half, y + h + half, r + half, r + half, paint);
        } else {
            c.drawRoundRect(rect, r, r, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        UiTokens.TypeToken type = UiTokens.Type.TV_LABEL_M;
        /* 播放中只显示曲名；已停止 / 暂停 / 载入中带状态前缀，停止后入口仍在（如「已停止 · 曲名」）。 */
        String label = compactLabel();
        textLeft(c, fit(label, type, w - bp(32f)), x + bp(16f),
                type.baseline(y + (h - type.lineHeight()) / 2f), type, UiTokens.Colors.TEXT_PRIMARY);
    }

    public String compactLabel() {
        if (!state.hasQueue) return "♪  音乐";
        if (state.error()) return "♪  播放失败";
        return "♪  " + (state.playing() ? "" : state.statusLine() + " · ") + state.title;
    }

    private void drawIcon(Canvas c, int action, float cx, float cy, float s, int color) {
        paint.setColor(color);
        paint.setStyle(Paint.Style.FILL);
        float r = s / 2f;
        switch (action) {
            case ACTION_PREV: {
                c.drawRect(cx - r * 0.85f, cy - r * 0.7f, cx - r * 0.55f, cy + r * 0.7f, paint);
                path.reset();
                path.moveTo(cx + r * 0.75f, cy - r * 0.7f);
                path.lineTo(cx - r * 0.35f, cy);
                path.lineTo(cx + r * 0.75f, cy + r * 0.7f);
                path.close();
                c.drawPath(path, paint);
                break;
            }
            case ACTION_NEXT: {
                c.drawRect(cx + r * 0.55f, cy - r * 0.7f, cx + r * 0.85f, cy + r * 0.7f, paint);
                path.reset();
                path.moveTo(cx - r * 0.75f, cy - r * 0.7f);
                path.lineTo(cx + r * 0.35f, cy);
                path.lineTo(cx - r * 0.75f, cy + r * 0.7f);
                path.close();
                c.drawPath(path, paint);
                break;
            }
            case ACTION_TOGGLE: {
                if (state.playing()) {
                    c.drawRect(cx - r * 0.6f, cy - r * 0.75f, cx - r * 0.15f, cy + r * 0.75f, paint);
                    c.drawRect(cx + r * 0.15f, cy - r * 0.75f, cx + r * 0.6f, cy + r * 0.75f, paint);
                } else {
                    path.reset();
                    path.moveTo(cx - r * 0.45f, cy - r * 0.8f);
                    path.lineTo(cx + r * 0.85f, cy);
                    path.lineTo(cx - r * 0.45f, cy + r * 0.8f);
                    path.close();
                    c.drawPath(path, paint);
                }
                break;
            }
            case ACTION_STOP: {
                /* 实心方块：停止播放（只停服务，保留队列与位置）。 */
                float half = r * 0.58f;
                c.drawRoundRect(cx - half, cy - half, cx + half, cy + half, r * 0.16f, r * 0.16f, paint);
                break;
            }
            case ACTION_FAV: {
                path.reset();
                for (int i = 0; i < 10; i++) {
                    double ang = -Math.PI / 2 + i * Math.PI / 5;
                    double rad = (i % 2 == 0) ? r * 0.9 : r * 0.4;
                    float px = cx + (float) (Math.cos(ang) * rad);
                    float py = cy + (float) (Math.sin(ang) * rad);
                    if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
                }
                path.close();
                if (state.favorite) {
                    c.drawPath(path, paint);
                } else {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(s * 0.1f);
                    c.drawPath(path, paint);
                    paint.setStyle(Paint.Style.FILL);
                }
                break;
            }
            default: break;
        }
    }

    private String fit(String s, UiTokens.TypeToken type, float maxW) {
        paint.setTextSize(type.size());
        paint.setTypeface(LABEL_FACE);
        if (paint.measureText(s) <= maxW) return s;
        String out = s;
        while (out.length() > 1 && paint.measureText(out + "…") > maxW) {
            out = out.substring(0, out.length() - 1);
        }
        return out + "…";
    }

    private void textLeft(Canvas c, String value, float x, float baseline, UiTokens.TypeToken type, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setTextSize(type.size());
        paint.setTypeface(LABEL_FACE);
        paint.setTextAlign(Paint.Align.LEFT);
        c.drawText(value, x, baseline, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }
}
