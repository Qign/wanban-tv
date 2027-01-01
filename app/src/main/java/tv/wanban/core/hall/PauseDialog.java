package tv.wanban.core.hall;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.sdk.PauseAction;
import tv.wanban.service.music.MusicQueue;
/** Wide launcher-style pause surface; application actions are not fixed host slots. */
public final class PauseDialog {
    public static final int CELL_SAVE_EXIT = 0, CELL_RESTART = 1, CELL_SOUND = 3, CELL_CONTINUE = 4, CELL_FRESH_EXIT = 5, CELL_PHONE_PAD = 6, CELL_PAD = 7, CELLS = 9, MUSIC_BASE = 9;
    public static final int PAGE_PREV = 14, PAGE_NEXT = 15, APP_BASE = 16;
    public static final int RESULT_NONE = 0, RESULT_CONTINUE = 1, RESULT_RESTART = 2, RESULT_EXIT_KEEP = 3, RESULT_EXIT_FRESH = 4, RESULT_TOGGLE_SOUND = 5, RESULT_TOGGLE_PAD = 6, RESULT_OPEN_PHONE_PAD = 8, RESULT_MUSIC_PREV = 10, RESULT_MUSIC_FAV = 11, RESULT_MUSIC_TOGGLE = 12, RESULT_MUSIC_NEXT = 13, RESULT_MUSIC_STOP = 14, RESULT_APP_BASE = 100;
    static final int EMPTY = -1;
    public static final String TITLE = "游戏已暂停", PLACEHOLDER_LABEL = "", FOOT_HINT = "方向键 选择 · 确认 · 返回继续游戏";
    private static final float MUSIC_X = (1280f - UiTokens.fromBoard(MusicBar.BAR_W_B)) / 2f, MUSIC_Y = 558f;
    private final MusicBar musicBar = new MusicBar();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path icon = new Path();
    private boolean visible, sound = true, padPhone = true, padOn = true;
    private int selected = CELL_CONTINUE, columns = 4, page;
    private PauseAction[] actions = new PauseAction[0];
    private String clockText = "";
    public PauseDialog() {
        musicBar.setEmptyPlayEntry(true);
    }
    public boolean visible() {
        return visible;
    }
    public void open() {
        visible = true;
        selected = CELL_CONTINUE;
        page = 0;
        clockText = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(new java.util.Date());
    }
    public void close() {
        visible = false;
        selected = CELL_CONTINUE;
        page = 0;
        actions = new PauseAction[0];
    }
    public int selected() {
        return selected;
    }
    public int count() {
        return APP_BASE + actions.length;
    }
    public int page() {
        return page;
    }
    public int pages() {
        return Math.max(1, (actions.length + 1 + pageSize() -1) / pageSize());
    }
    public int columns() {
        return columns;
    }
    private int pageSize() {
        return columns * 4;
    }
    public void setActions(PauseAction[] provided, int columns) {
        String active = selected >= APP_BASE && selected - APP_BASE < actions.length ? actions[selected - APP_BASE].id : null;
        actions = provided == null ? new PauseAction[0] : provided.clone();
        this.columns = Math.max(1, Math.min(6, columns));
        page = Math.min(page, pages() -1);
        if (active != null) {
            selected = CELL_CONTINUE;
            for (int i = 0; i < actions.length; i++) if (active.equals(actions[i].id) && actions[i].enabled) {
                select(APP_BASE + i);
                break;
            }
        }
        if (!cellEnabled(selected)) selected = CELL_CONTINUE;
    }
    public String actionId(int result) {
        int i = result - RESULT_APP_BASE;
        return i >= 0 && i < actions.length ? actions[i].id : null;
    }
    public void select(int cell) {
        if (!cellEnabled(cell)) return;
        selected = cell;
        if (cell >= APP_BASE) page = (cell - APP_BASE + 1) / pageSize();
        else if (cell == CELL_RESTART) page = 0;
    }
    public void setMusic(MusicQueue.MusicSnapshot snapshot) {
        musicBar.set(snapshot);
        if (musicBarFocused() && !musicBar.actionEnabled(selected - MUSIC_BASE)) selected = MUSIC_BASE + MusicBar.ACTION_TOGGLE;
    }
    public MusicBar musicBar() {
        return musicBar;
    }
    public boolean musicAvailable() {
        return true;
    }
    public boolean musicBarFocused() {
        return selected >= MUSIC_BASE && selected < MUSIC_BASE + MusicBar.ACTION_COUNT;
    }
    public boolean enterMusicBar() {
        selected = MUSIC_BASE + MusicBar.ACTION_TOGGLE;
        return true;
    }
    public void leaveMusicBar() {
        selected = CELL_CONTINUE;
    }
    public void setMusicButtonFocus(int index) {
        select(MUSIC_BASE + index);
    }
    public void setSound(boolean on) {
        sound = on;
    }
    boolean sound() {
        return sound;
    }
    public void setClock(String clock) {
        clockText = clock == null ? "" : clock;
    }
    public void setPad(boolean available, boolean stick) {
        setPad(available, stick, true, true);
    }
    public void setPad(boolean available, boolean stick, boolean shown) {
        setPad(available, stick, shown, true);
    }
    public void setPad(boolean available, boolean stick, boolean shown, boolean phone) {
        padOn = shown;
        padPhone = phone;
        if (!cellEnabled(selected)) selected = CELL_CONTINUE;
    }
    void setKeyDebug(boolean on) {
    }
    public boolean isEmpty(int cell) {
        if (cell >= APP_BASE) return cell - APP_BASE >= actions.length;
        switch (cell) {
            case CELL_SAVE_EXIT : case CELL_RESTART : case CELL_SOUND : case CELL_CONTINUE : case CELL_FRESH_EXIT : case CELL_PHONE_PAD : return false;
            case CELL_PAD : return !padPhone;
            default : return true;
        }
    }
    public boolean cellEnabled(int cell) {
        if (cell >= MUSIC_BASE && cell < MUSIC_BASE + MusicBar.ACTION_COUNT) return musicBar.actionEnabled(cell - MUSIC_BASE);
        if (cell == PAGE_PREV) return page > 0;
        if (cell == PAGE_NEXT) return page + 1 < pages();
        if (isEmpty(cell)) return false;
        return cell < APP_BASE || actions[cell - APP_BASE].enabled;
    }
    private boolean shown(int cell) {
        if (cell == PAGE_PREV || cell == PAGE_NEXT) return cellEnabled(cell);
        if (cell == CELL_RESTART) return page == 0;
        if (cell >= APP_BASE) {
            int slot = cell - APP_BASE + 1;
            return slot < actions.length + 1 && slot / pageSize() == page;
        }
        if (cell >= MUSIC_BASE && cell < MUSIC_BASE + MusicBar.ACTION_COUNT) return true;
        return !isEmpty(cell);
    }
    public static String label(int cell) {
        switch (cell) {
            case CELL_SAVE_EXIT : return "返回大厅·保留";
            case CELL_RESTART : return "重新开始";
            case CELL_SOUND : return "音效";
            case CELL_CONTINUE : return "继续";
            case CELL_FRESH_EXIT : return "返回大厅";
            case CELL_PHONE_PAD : return "手机手柄";
            case CELL_PAD : return "虚拟按键";
            default : return "";
        }
    }
    /** Legacy logical IDs retained for callers; rendering uses the wide layout. */
    public static String[] layout() {
        String[] labels = new String[CELLS];
        for (int i = 0; i < CELLS; i++) labels[i] = label(i);
        return labels;
    }
    public static int cellAt(int row, int col) {
        int id = row * 3 + col;
        return row >= 0 && row < 3 && col >= 0 && col < 3 && !label(id).isEmpty() ? id : -1;
    }
    public String labelOf(int cell) {
        if (cell == CELL_SOUND) return "音效 " + (sound ? "开" : "关");
        if (cell == CELL_PAD) return "虚拟按键 " + (padOn ? "开" : "关");
        if (cell == PAGE_PREV) return "上一页";
        if (cell == PAGE_NEXT) return "下一页";
        if (cell >= APP_BASE && cell - APP_BASE < actions.length) return actions[cell - APP_BASE].label;
        return label(cell);
    }
    public void move(int dx, int dy) {
        if (dx == 0 && dy == 0) return;
        if (musicBarFocused()) {
            if (dy < 0) {
                leaveMusicBar();
                return;
            }
            if (dx != 0) for (int next = selected + dx; next >= MUSIC_BASE && next < MUSIC_BASE + MusicBar.ACTION_COUNT; next += dx) if (cellEnabled(next)) {
                selected = next;
                return;
            }
            return;
        }
        float sx = x(selected), sy = y(selected), best = Float.MAX_VALUE;
        int target = -1;
        for (int candidate = 0; candidate < count(); candidate++) {
            if (candidate == selected || !shown(candidate) || !cellEnabled(candidate)) continue;
            if (candidate >= MUSIC_BASE && candidate < MUSIC_BASE + MusicBar.ACTION_COUNT && candidate != MUSIC_BASE + MusicBar.ACTION_TOGGLE) continue;
            float vx = x(candidate) - sx, vy = y(candidate) - sy;
            float primary = dx != 0 ? vx * dx : vy * dy, secondary = dx != 0 ? Math.abs(vy) : Math.abs(vx);
            if (primary < 4 || secondary > primary * 1.8f) continue;
            float score = primary + secondary * 3;
            if (score < best) {
                best = score;
                target = candidate;
            }
        }
        if (target >= 0) select(target);
        else if (dy > 0) enterMusicBar();
    }
    public int activate() {
        if (!cellEnabled(selected)) return RESULT_NONE;
        if (musicBarFocused()) return RESULT_MUSIC_PREV + selected - MUSIC_BASE;
        if (selected == PAGE_PREV || selected == PAGE_NEXT) {
            page += selected == PAGE_NEXT ? 1 : -1;
            selected = page == 0 ? CELL_RESTART : APP_BASE + page * pageSize() -1;
            if (!cellEnabled(selected)) selected = CELL_CONTINUE;
            return RESULT_NONE;
        }
        if (selected >= APP_BASE) return RESULT_APP_BASE + selected - APP_BASE;
        switch (selected) {
            case CELL_CONTINUE : return RESULT_CONTINUE;
            case CELL_RESTART : return RESULT_RESTART;
            case CELL_SAVE_EXIT : return RESULT_EXIT_KEEP;
            case CELL_FRESH_EXIT : return RESULT_EXIT_FRESH;
            case CELL_SOUND : return RESULT_TOGGLE_SOUND;
            case CELL_PAD : return RESULT_TOGGLE_PAD;
            case CELL_PHONE_PAD : return RESULT_OPEN_PHONE_PAD;
            default : return RESULT_NONE;
        }
    }
    public static float centeredX(float center, float width) {
        return center - width / 2;
    }
    private static float baseLeft(int cell) {
        if (cell == CELL_CONTINUE) return 424;
        if (cell == CELL_RESTART) return 620;
        return cell == CELL_FRESH_EXIT || cell == CELL_PAD ? 234 : 70;
    }
    private static float baseTop(int cell) {
        switch (cell) {
            case CELL_SAVE_EXIT : case CELL_FRESH_EXIT : case CELL_RESTART : return 146;
            case CELL_CONTINUE : return 256;
            case CELL_SOUND : case CELL_PAD : return 260;
            default : return 374;
        }
    }
    public static float centerX(int cell) {
        return label(cell).isEmpty() ? Float.NaN : baseLeft(cell) + (cell == CELL_RESTART ? 70 : 76);
    }
    public static float centerY(int cell) {
        return label(cell).isEmpty() ? Float.NaN : baseTop(cell) + (cell == CELL_CONTINUE ? 88 : 47);
    }
    private boolean isMusic(int cell) {
        return cell >= MUSIC_BASE && cell < MUSIC_BASE + MusicBar.ACTION_COUNT;
    }
    private boolean isApp(int cell) {
        return cell == CELL_RESTART || cell >= APP_BASE;
    }
    private int slot(int cell) {
        return(cell == CELL_RESTART ? 0 : cell - APP_BASE + 1) % pageSize();
    }
    private float width(int cell) {
        if (isMusic(cell)) return UiTokens.fromBoard(64);
        if (cell == PAGE_PREV || cell == PAGE_NEXT) return 140;
        return isApp(cell) ? (590 - (columns -1) * 10f) / columns : 152;
    }
    private float height(int cell) {
        if (isMusic(cell)) return UiTokens.fromBoard(64);
        if (cell == PAGE_PREV || cell == PAGE_NEXT) return 34;
        return isApp(cell) ? 78 : cell == CELL_CONTINUE ? 176 : 94;
    }
    private float left(int cell) {
        if (isMusic(cell)) return MUSIC_X + UiTokens.fromBoard(248 + (cell - MUSIC_BASE) * 72);
        if (cell == PAGE_PREV || cell == PAGE_NEXT) return cell == PAGE_PREV ? 920 : 1070;
        return isApp(cell) ? 620 + (slot(cell) % columns) * (width(cell) + 10) : baseLeft(cell);
    }
    private float top(int cell) {
        if (isMusic(cell)) return MUSIC_Y + UiTokens.fromBoard(16);
        if (cell == PAGE_PREV || cell == PAGE_NEXT) return 518;
        return isApp(cell) ? 146 + (slot(cell) / columns) * 88 : baseTop(cell);
    }
    private void bounds(int cell, RectF out) {
        out.set(left(cell), top(cell), left(cell) + width(cell), top(cell) + height(cell));
    }
    private float x(int cell) {
        return left(cell) + width(cell) / 2;
    }
    private float y(int cell) {
        return top(cell) + height(cell) / 2;
    }
    public int itemAt(float x, float y) {
        for (int cell = 0; cell < count(); cell++) if (shown(cell) && cellEnabled(cell)) {
            if (x >= left(cell) && x <= left(cell) + width(cell) && y >= top(cell) && y <= top(cell) + height(cell)) return cell;
        }
        return EMPTY;
    }
    int tapAt(float x, float y) {
        int cell = itemAt(x, y);
        if (cell != EMPTY) select(cell);
        return cell;
    }
    void draw(Canvas c) {
        if (!visible) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(UiTokens.alpha(UiTokens.Colors.OVERLAY_SCRIM, 45));
        c.drawRect(0, 0, 1280, 720, paint);
        paint.setColor(UiTokens.alpha(UiTokens.Colors.BG_SURFACE, 85));
        c.drawRoundRect(40, 52, 1240, 652, 18, 18, paint);
        text(c, TITLE, 70, 94, 28, UiTokens.Colors.TEXT_PRIMARY, false);
        text(c, clockText, 1150, 94, 26, UiTokens.Colors.TEXT_PRIMARY, false);
        text(c, "宿主", 70, 130, 20, UiTokens.Colors.TEXT_MUTED, false);
        text(c, "应用", 620, 130, 20, UiTokens.Colors.TEXT_MUTED, false);
        if (pages() > 1) text(c, (page + 1) + " / " + pages() + " 页", 1100, 130, 20, UiTokens.Colors.TEXT_MUTED, false);
        for (int cell = 0; cell < count(); cell++) {
            if (!shown(cell) || (cell >= MUSIC_BASE && cell < MUSIC_BASE + MusicBar.ACTION_COUNT)) continue;
            bounds(cell, rect);
            boolean focus = selected == cell, primary = cell == CELL_CONTINUE, enabled = cellEnabled(cell);
            paint.setColor(primary ? UiTokens.Colors.BRAND_PRIMARY : focus ? UiTokens.Colors.BG_FOCUS : UiTokens.Colors.BG_ELEVATED);
            c.drawRoundRect(rect, 12, 12, paint);
            if (focus) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.5f);
                paint.setColor(primary ? UiTokens.Colors.TEXT_PRIMARY : UiTokens.Colors.BRAND_PRIMARY);
                c.drawRoundRect(rect, 12, 12, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            int color = !enabled ? UiTokens.Colors.TEXT_DISABLED : primary ? UiTokens.Colors.BG_BASE : UiTokens.Colors.TEXT_PRIMARY;
            float cx = rect.centerX(), cy = rect.centerY();
            if (primary) {
                paint.setColor(color);
                icon.reset();
                icon.moveTo(cx -13, cy -37);
                icon.lineTo(cx + 18, cy -18);
                icon.lineTo(cx -13, cy + 1);
                icon.close();
                c.drawPath(icon, paint);
                cy += 30;
            }
            paint.setTextSize(22);
            String label = labelOf(cell);
            float width = rect.width() -14;
            if (paint.measureText(label) > width && height(cell) > 60) {
                int n = Math.max(1, paint.breakText(label, true, width, null));
                String tail = label.substring(n);
                if (paint.measureText(tail) > width) {
                    int end = Math.max(0, paint.breakText(tail, true, Math.max(1, width -22), null));
                    tail = tail.substring(0, end) + "…";
                }
                text(c, label.substring(0, n), cx, cy -6, 22, color, true);
                text(c, tail, cx, cy + 22, 22, color, true);
            } else text(c, label, cx, cy + 8, 22, color, true);
        }
        musicBar.draw(c, MUSIC_X, MUSIC_Y, musicBarFocused() ? selected - MUSIC_BASE : -1);
        text(c, FOOT_HINT, 640, 690, 20, UiTokens.Colors.TEXT_SECONDARY, true);
    }
    private void text(Canvas c, String text, float x, float y, float size, int color, boolean centered) {
        paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        paint.setFakeBoldText(false);
        paint.setTextSize(size);
        paint.setColor(color);
        paint.setTextAlign(Paint.Align.LEFT);
        c.drawText(text, centered ? x - paint.measureText(text) / 2 : x, y, paint);
    }
}
