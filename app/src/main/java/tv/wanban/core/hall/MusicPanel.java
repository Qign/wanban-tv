package tv.wanban.core.hall;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.util.ArrayList;
import java.util.List;

import tv.wanban.core.ui.UiTokens;
import tv.wanban.service.music.MusicLibrary;
import tv.wanban.service.music.MusicPlaylist;
import tv.wanban.service.music.MusicQueue;

/**
 * 大厅顶栏音乐条单击后弹出的音乐面板（v0.5.5.5）。
 *
 * <p>「源 → 歌单 → 歌曲」结构下，大厅面板负责 <b>切歌单</b>：
 * <ul>
 *   <li>上半：当前源的歌单列表（↑↓ 选歌单，OK 切换并播放；当前播放歌单带 ● 标记，正在载入显示「载入歌单中…」）；</li>
 *   <li>下半：复用 {@link MusicBar} 五键（上一首 / 收藏 / 暂停或播放 / 下一首 / 停止），
 *       只管当前歌单内的曲目，不跨歌单。</li>
 * </ul>
 * 方向键在歌单列表与控制条间移动（列表 → 右进控制条，控制条 → 上进列表），OK 执行，Back 关闭。
 * 只读快照（{@link MusicQueue.MusicSnapshot} + {@link MusicLibrary}），不直接碰播放器；纯逻辑 + 自绘，可单测。
 */
public final class MusicPanel {
    public static final String TITLE = "音乐控制";
    public static final String HINT = "↑↓ 选歌单 · → 控制键 · OK 确认 · Back 关闭";
    public static final String EMPTY_HINT = "还没有歌单：到「设置 › 源管理 › 音乐源」点一个源开始";
    public static final int ZONE_PLAYLISTS = 0;
    public static final int ZONE_BAR = 1;
    /** 歌单列表最多同屏显示的行数，超出随焦点滚动。 */
    public static final int VISIBLE_ROWS = 6;

    /* 画板 px 几何（v0.5.5.6：面板加宽，操作说明独立放到底部一行，不再与标题 / 副标题挤在同一行） */
    private static final float PANEL_W_B = 760f, PANEL_R_B = 18f;
    private static final float PAD_X_B = 30f;
    private static final float LIST_W_B = 700f;
    private static final float TITLE_TOP_B = 24f;
    private static final float LIST_TOP_B = 76f;
    private static final float ROW_H_B = 52f, ROW_GAP_B = 8f;
    private static final float LIST_GAP_B = 14f;
    private static final float FOOT_GAP_B = 10f;
    private static final float FOOT_H_B = 36f;
    private static final float BOTTOM_PAD_B = 16f;

    private static final Typeface LABEL_FACE = Typeface.create("sans-serif", Typeface.NORMAL);

    private final MusicBar bar = new MusicBar();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final List<MusicPlaylist> playlists = new ArrayList<MusicPlaylist>();

    private boolean visible;
    private int zone = ZONE_BAR;
    private int selected = MusicBar.ACTION_TOGGLE;
    private int playlistSelected;
    private int firstRow;
    private int current = -1;
    private boolean loading;
    private String sourceName = "";

    /* Canvas 单位几何：随歌单行数重算 */
    private float panelW, panelH, panelLeft, panelTop, listTop, barTop, barLeft, hintTop;

    private static float bp(float boardPx) { return UiTokens.fromBoard(boardPx); }

    public boolean visible() { return visible; }
    /** 控制条当前聚焦的动作键（焦点在歌单列表时仍保留上一次的控制键焦点）。 */
    public int selected() { return selected; }
    public int zone() { return zone; }
    public int playlistSelected() { return playlistSelected; }
    public int playlistCount() { return playlists.size(); }
    public String playlistTitle(int index) { return index >= 0 && index < playlists.size() ? playlists.get(index).title : ""; }
    public boolean loading() { return loading; }
    public MusicBar bar() { return bar; }
    public MusicQueue.MusicSnapshot snapshot() { return bar.state(); }

    /** FocusModel 索引空间：0..歌单数-1 为歌单行，歌单数..歌单数+4 为控制条五键。 */
    public int count() { return playlists.size() + MusicBar.ACTION_COUNT; }

    public int focusIndex() {
        if (!visible) return -1;
        if (zone == ZONE_PLAYLISTS && !playlists.isEmpty()) return playlistSelected;
        return playlists.size() + selected;
    }

    public boolean barActionEnabled(int action) { return bar.actionEnabled(action); }
    public boolean actionEnabled(int action) { return bar.actionEnabled(action); }

    public void open(MusicQueue.MusicSnapshot snap, MusicLibrary lib) {
        visible = true;
        apply(snap, lib);
        if (playlists.isEmpty()) {
            zone = ZONE_BAR;
            return;
        }
        if (playlists.size() > 1) {
            /* 多个歌单：默认把焦点放在当前歌单上，方便直接换歌单。 */
            zone = ZONE_PLAYLISTS;
            playlistSelected = current >= 0 && current < playlists.size() ? current : 0;
            ensureVisible();
        } else {
            zone = ZONE_BAR;
            selected = bar.actionEnabled(MusicBar.ACTION_TOGGLE) ? MusicBar.ACTION_TOGGLE : firstEnabled();
            if (selected < 0) selected = MusicBar.ACTION_TOGGLE;
        }
    }

    /** 播放状态 / 歌单库变化后刷新控件；队列与歌单都为空时面板自行关闭。 */
    public void update(MusicQueue.MusicSnapshot snap, MusicLibrary lib) {
        if (!visible) return;
        apply(snap, lib);
        if (!snap.hasQueue && playlists.isEmpty()) {
            visible = false;
            return;
        }
        if (playlists.isEmpty()) {
            if (zone == ZONE_PLAYLISTS) zone = ZONE_BAR;
        } else {
            if (playlistSelected >= playlists.size()) playlistSelected = playlists.size() - 1;
            if (playlistSelected < 0) playlistSelected = 0;
            ensureVisible();
        }
        if (!bar.actionEnabled(selected)) {
            int next = firstEnabled();
            selected = next >= 0 ? next : MusicBar.ACTION_TOGGLE;
        }
    }

    private void apply(MusicQueue.MusicSnapshot snap, MusicLibrary lib) {
        bar.set(snap);
        playlists.clear();
        if (lib != null && lib.playlists != null) playlists.addAll(lib.playlists);
        current = lib == null ? -1 : lib.current;
        loading = lib != null && lib.loading;
        sourceName = lib == null ? "" : lib.sourceName;
        layout();
    }

    private void layout() {
        panelW = bp(PANEL_W_B);
        int rows = visibleRows();
        float listH = rows * bp(ROW_H_B) + (rows - 1) * bp(ROW_GAP_B);
        panelH = bp(LIST_TOP_B) + listH + bp(LIST_GAP_B) + bp(MusicBar.BAR_H_B)
                + bp(FOOT_GAP_B) + bp(FOOT_H_B) + bp(BOTTOM_PAD_B);
        panelLeft = (UiTokens.DESIGN_W - panelW) / 2f;
        panelTop = (UiTokens.DESIGN_H - panelH) / 2f;
        listTop = panelTop + bp(LIST_TOP_B);
        barTop = listTop + listH + bp(LIST_GAP_B);
        /* 控制条固定 620 宽，在加宽后的面板里水平居中 */
        barLeft = panelLeft + (panelW - bp(MusicBar.BAR_W_B)) / 2f;
        hintTop = barTop + bp(MusicBar.BAR_H_B) + bp(FOOT_GAP_B);
    }

    /** 操作说明所在的底部一行（Canvas y 区间），供绘制与单测核对：恒在控制条下方、面板内。 */
    public float barBottom() { return barTop + bp(MusicBar.BAR_H_B); }
    public float hintTop() { return hintTop; }
    public float hintBottom() { return hintTop + bp(FOOT_H_B); }
    public float panelBottom() { return panelTop + panelH; }

    private int visibleRows() {
        return Math.max(1, Math.min(VISIBLE_ROWS, playlists.size()));
    }

    public void close() { visible = false; }

    private int firstEnabled() {
        for (int i = 0; i < MusicBar.ACTION_COUNT; i++) if (bar.actionEnabled(i)) return i;
        return -1;
    }

    private void ensureVisible() {
        int rows = visibleRows();
        if (playlistSelected < firstRow) firstRow = playlistSelected;
        if (playlistSelected >= firstRow + rows) firstRow = playlistSelected - rows + 1;
        firstRow = Math.max(0, Math.min(firstRow, Math.max(0, playlists.size() - rows)));
    }

    /** 四向移动：返回焦点是否变化。 */
    public boolean move(int dx, int dy) {
        if (!visible) return false;
        if (zone == ZONE_PLAYLISTS) {
            if (dy < 0) return movePlaylist(-1);
            if (dy > 0) return movePlaylist(1);
            if (dx > 0) {
                zone = ZONE_BAR;
                if (!bar.actionEnabled(selected)) {
                    int next = firstEnabled();
                    if (next >= 0) selected = next;
                }
                return true;
            }
            return false;
        }
        if (dy < 0) {
            if (playlists.isEmpty()) return false;
            zone = ZONE_PLAYLISTS;
            ensureVisible();
            return true;
        }
        if (dy > 0 || dx == 0) return false;
        int before = selected;
        int next = selected;
        for (int step = 0; step < MusicBar.ACTION_COUNT; step++) {
            next += dx;
            if (next < 0 || next >= MusicBar.ACTION_COUNT) break;
            if (bar.actionEnabled(next)) { selected = next; break; }
        }
        return selected != before;
    }

    private boolean movePlaylist(int delta) {
        int next = playlistSelected + delta;
        if (next < 0 || next >= playlists.size()) return false;
        playlistSelected = next;
        ensureVisible();
        return true;
    }

    /** 焦点移到某个动作键（不可用时忽略）。 */
    public void focus(int action) {
        if (action >= 0 && action < MusicBar.ACTION_COUNT && bar.actionEnabled(action)) {
            zone = ZONE_BAR;
            selected = action;
        }
    }

    /** 焦点移到某个歌单行。 */
    public void focusPlaylist(int index) {
        if (index < 0 || index >= playlists.size()) return;
        zone = ZONE_PLAYLISTS;
        playlistSelected = index;
        ensureVisible();
    }

    /** FocusModel 焦点落到索引空间（歌单行或控制条键）。返回是否成功。 */
    public boolean focusIndex(int index) {
        if (!visible || index < 0 || index >= count()) return false;
        if (index < playlists.size()) {
            focusPlaylist(index);
            return true;
        }
        int action = index - playlists.size();
        if (!bar.actionEnabled(action)) return false;
        focus(action);
        return true;
    }

    /** 执行控制条当前聚焦的动作，返回动作码（{@link MusicBar#ACTION_*}）；不可执行返回 -1。 */
    public int activate() {
        if (!visible || zone != ZONE_BAR || !bar.actionEnabled(selected)) return -1;
        return selected;
    }

    /** 激活的歌单下标（焦点在歌单列表时有效），否则 -1。 */
    public int activatePlaylist() {
        if (!visible || zone != ZONE_PLAYLISTS) return -1;
        if (playlistSelected < 0 || playlistSelected >= playlists.size()) return -1;
        return playlistSelected;
    }

    /** 命中测试（Canvas 像素）：歌单行返回 FocusModel 索引，未命中返回 -1。 */
    public int playlistAt(float x, float y) {
        if (!visible || playlists.isEmpty()) return -1;
        float left = panelLeft + bp(PAD_X_B);
        float w = bp(LIST_W_B);
        if (x < left || x > left + w) return -1;
        int rows = visibleRows();
        for (int r = 0; r < rows; r++) {
            float top = listTop + r * bp(ROW_H_B + ROW_GAP_B);
            if (y >= top && y <= top + bp(ROW_H_B)) {
                int i = firstRow + r;
                return i < playlists.size() ? i : -1;
            }
        }
        return -1;
    }

    /** 命中测试（Canvas 像素）：控制条动作码（{@link MusicBar#ACTION_*}），未命中返回 -1。 */
    public int buttonAt(float x, float y) {
        if (!visible) return -1;
        int action = bar.buttonAt(x, y, barLeft, barTop);
        return action >= 0 && bar.actionEnabled(action) ? action : -1;
    }

    public void draw(Canvas c) {
        if (!visible) return;
        paint.setFakeBoldText(false);
        /* 遮罩：与暂停面板同一层深色半透明，聚焦在面板不穿透背后卡片 */
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(UiTokens.alpha(UiTokens.Colors.OVERLAY_SCRIM, 60f));
        c.drawRect(0, 0, UiTokens.DESIGN_W, UiTokens.DESIGN_H, paint);

        float pr = bp(PANEL_R_B);
        rect.set(panelLeft, panelTop, panelLeft + panelW, panelTop + panelH);
        paint.setColor(UiTokens.Colors.BG_ELEVATED);
        c.drawRoundRect(rect, pr, pr, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        paint.setColor(UiTokens.Colors.BORDER_OUTLINE);
        c.drawRoundRect(rect, pr, pr, paint);
        paint.setStyle(Paint.Style.FILL);

        UiTokens.TypeToken titleType = UiTokens.Type.TV_BODY_S.withWeight(600);
        float titleBase = titleType.baseline(panelTop + bp(TITLE_TOP_B));
        float titleX = panelLeft + bp(PAD_X_B);
        textLeft(c, TITLE, titleX, titleBase, titleType, UiTokens.Colors.TEXT_PRIMARY);
        float titleW = measure(TITLE, titleType);
        /* 标题行只留标题 + 歌单进度 / 载入状态；操作说明统一挪到面板最下方，避免同排文字重叠。 */
        String sub = playlists.size() > 1
                ? "歌单 " + (playlistSelected + 1) + "/" + playlists.size() + (loading ? " · 载入歌单中…" : "")
                : (loading ? "载入歌单中…" : "");
        if (!sub.isEmpty()) {
            UiTokens.TypeToken subType = UiTokens.Type.TV_LABEL_M;
            textLeft(c, sub, titleX + titleW + bp(14f), subType.baseline(panelTop + bp(TITLE_TOP_B + 2f)),
                    subType, loading ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.TEXT_TERTIARY);
        }

        drawPlaylists(c);
        bar.draw(c, barLeft, barTop,
                zone == ZONE_BAR && bar.actionEnabled(selected) ? selected : -1);

        /* v0.5.5.6：操作说明放面板最下方单独一行，居中显示，超宽时截断 */
        UiTokens.TypeToken hintType = UiTokens.Type.TV_LABEL_M;
        String hint = loading ? "载入歌单中…" : HINT;
        String shownHint = fit(hint, hintType, panelW - bp(PAD_X_B) * 2f);
        float hw = measure(shownHint, hintType);
        float hintY = hintTop + (bp(FOOT_H_B) - hintType.lineHeight()) / 2f;
        textLeft(c, shownHint, panelLeft + (panelW - hw) / 2f,
                hintType.baseline(hintY), hintType,
                loading ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.TEXT_TERTIARY);
    }

    private void drawPlaylists(Canvas c) {
        float left = panelLeft + bp(PAD_X_B);
        float w = bp(LIST_W_B);
        float h = bp(ROW_H_B);
        float rad = bp(12f);
        if (playlists.isEmpty()) {
            UiTokens.TypeToken emptyType = UiTokens.Type.TV_BODY_S;
            String msg = fit(loading ? "载入歌单中…" : EMPTY_HINT, emptyType, w);
            float mw = measure(msg, emptyType);
            textLeft(c, msg, panelLeft + (panelW - mw) / 2f,
                    emptyType.baseline(listTop + h * 0.5f - emptyType.lineHeight() * 0.5f),
                    emptyType, UiTokens.Colors.TEXT_MUTED);
            return;
        }
        int rows = visibleRows();
        UiTokens.TypeToken rowType = UiTokens.Type.TV_BODY_S;
        UiTokens.TypeToken subType = UiTokens.Type.TV_LABEL_M;
        UiTokens.TypeToken idxType = UiTokens.Type.TV_LABEL_M;
        for (int r = 0; r < rows; r++) {
            int i = firstRow + r;
            if (i >= playlists.size()) break;
            MusicPlaylist p = playlists.get(i);
            float top = listTop + r * bp(ROW_H_B + ROW_GAP_B);
            boolean focused = zone == ZONE_PLAYLISTS && playlistSelected == i;
            boolean playing = i == current;
            rect.set(left, top, left + w, top + h);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(focused ? UiTokens.Colors.BG_FOCUS
                    : (playing ? UiTokens.Colors.BG_SELECTED : UiTokens.Colors.BG_SURFACE_ALT));
            c.drawRoundRect(rect, rad, rad, paint);
            if (focused) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(UiTokens.FOCUS_STROKE);
                paint.setColor(UiTokens.Colors.BRAND_PRIMARY);
                float half = UiTokens.FOCUS_STROKE / 2f;
                c.drawRoundRect(left - half, top - half, left + w + half, top + h + half,
                        rad + half, rad + half, paint);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1f);
                paint.setColor(playing ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.BORDER_SUBTLE);
                c.drawRoundRect(rect, rad, rad, paint);
            }
            paint.setStyle(Paint.Style.FILL);

            /* 左侧标记：当前播放歌单画实心圆点，其余画序号 */
            float markX = left + bp(26f);
            float cy = top + h / 2f;
            if (playing) {
                paint.setColor(UiTokens.Colors.BRAND_PRIMARY);
                c.drawCircle(markX, cy, bp(5f), paint);
            } else {
                String no = String.valueOf(i + 1);
                float nw = measure(no, idxType);
                textLeft(c, no, markX - nw / 2f, idxType.baseline(top + (h - idxType.lineHeight()) / 2f),
                        idxType, UiTokens.Colors.TEXT_MUTED);
            }

            /* 右侧副标题（如「10 个电台」）先量宽度，标题按剩余宽度截断 */
            String subtitle = p.subtitle == null ? "" : p.subtitle;
            float subW = 0f;
            float subX = left + w - bp(16f);
            if (!subtitle.isEmpty()) {
                subW = measure(subtitle, subType);
                subX -= subW;
                textLeft(c, subtitle, subX, subType.baseline(top + (h - subType.lineHeight()) / 2f),
                        subType, playing ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.TEXT_TERTIARY);
            }
            float titleX = left + bp(48f);
            float titleMax = subX - bp(12f) - titleX;
            String shown = fit(p.title, rowType, titleMax);
            textLeft(c, shown, titleX, rowType.baseline(top + (h - rowType.lineHeight()) / 2f),
                    rowType, playing || focused ? UiTokens.Colors.TEXT_PRIMARY : UiTokens.Colors.TEXT_SECONDARY);
        }
    }

    private float measure(String s, UiTokens.TypeToken type) {
        paint.setTextSize(type.size());
        paint.setTypeface(LABEL_FACE);
        return paint.measureText(s == null ? "" : s);
    }

    private String fit(String s, UiTokens.TypeToken type, float maxW) {
        paint.setTextSize(type.size());
        paint.setTypeface(LABEL_FACE);
        if (maxW <= 0f || paint.measureText(s) <= maxW) return s;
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
