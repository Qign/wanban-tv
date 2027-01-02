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
    public static final int HOST_HELP = 2, RESULT_HELP = 96;
    private boolean resumeSupported, helpAvailable;
    public static final String TITLE = "游戏已暂停", PLACEHOLDER_LABEL = "", FOOT_HINT = "方向键 选择 · 确认 · 返回继续游戏";
    private static final float MUSIC_X = (1280f - UiTokens.fromBoard(MusicBar.BAR_W_B)) / 2f, MUSIC_Y = 558f;
    private final MusicBar musicBar = new MusicBar();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path icon = new Path();
    private String soundLabel = "应用声音";
    public void setSoundLabel(String label) { soundLabel=label; }
    private boolean visible, sound = true, padPhone = true, padOn = true;
    private int selected = CELL_CONTINUE, columns = 4, page;
    private PauseAction[] actions = new PauseAction[0];
    private String clockText = "";
    private boolean adaptive, television = true;
    private float surfaceWidth = 1280, surfaceHeight = 720;
    private final HostPaint ui = new HostPaint();
    private String gameTitle = "";
    public void setTitle(String title) { gameTitle = title == null ? "" : title; }
    public void setSurface(float width, float height, boolean tv) {
        adaptive = true; surfaceWidth = width; surfaceHeight = height; television = tv;
    }
    private float musicScale() { return adaptive && !television ? 1.125f : 1; }
    private float musicX() { return adaptive ? (surfaceWidth - UiTokens.fromBoard(MusicBar.BAR_W_B)*musicScale()) / 2 : MUSIC_X; }
    private float musicY() { return adaptive ? surfaceHeight - (television ? 114 : 80) : MUSIC_Y; }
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
        return Math.max(1, (actions.length + actionOffset() + pageSize() -1) / pageSize());
    }
    public int columns() {
        return columns;
    }
    private int pageSize() {
        return adaptive ? 6 : columns * 4;
    }
    private int actionOffset() { return 1; }
    public void setActions(PauseAction[] provided, int columns) {
        String active = selected >= APP_BASE && selected - APP_BASE < actions.length ? actions[selected - APP_BASE].id : null;
        actions = provided == null ? new PauseAction[0] : provided.clone();
        this.columns = adaptive ? 2 : Math.max(1, Math.min(6, columns));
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
        if (cell >= APP_BASE) page = (cell - APP_BASE + actionOffset()) / pageSize();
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
        selected = CELL_PHONE_PAD;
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
        if (cell == HOST_HELP) return !helpAvailable;
        if (cell == CELL_SAVE_EXIT) return !resumeSupported;
        if (cell >= APP_BASE) return cell - APP_BASE >= actions.length;
        switch (cell) {
            case CELL_SAVE_EXIT : case CELL_RESTART : case CELL_SOUND : case CELL_CONTINUE : case CELL_FRESH_EXIT : case CELL_PHONE_PAD : return false;
            case CELL_PAD : return !padPhone;
            default : return true;
        }
    }
    public boolean cellEnabled(int cell) {
        if (cell == HOST_HELP) return helpAvailable;
        if (cell >= MUSIC_BASE && cell < MUSIC_BASE + MusicBar.ACTION_COUNT) return musicBar.actionEnabled(cell - MUSIC_BASE);
        if (cell == PAGE_PREV) return page > 0;
        if (cell == PAGE_NEXT) return page + 1 < pages();
        if (isEmpty(cell)) return false;
        return cell < APP_BASE || actions[cell - APP_BASE].enabled;
    }
    private boolean shown(int cell) {
        if (cell == HOST_HELP) return helpAvailable;
        if (cell == PAGE_PREV || cell == PAGE_NEXT) return cellEnabled(cell);
        if (cell == CELL_RESTART) return page == 0;
        if (cell >= APP_BASE) {
            int slot = cell - APP_BASE + actionOffset();
            return slot < actions.length + actionOffset() && slot / pageSize() == page;
        }
        if (cell >= MUSIC_BASE && cell < MUSIC_BASE + MusicBar.ACTION_COUNT) return true;
        return !isEmpty(cell);
    }
    public static String label(int cell) {
        switch (cell) {
            case CELL_SAVE_EXIT : return "保留并返回";
            case CELL_RESTART : return "重新开始";
            case CELL_SOUND : return "音效";
            case CELL_CONTINUE : return "继续";
            case CELL_FRESH_EXIT : return "返回大厅";
            case CELL_PHONE_PAD : return "游戏手柄";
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
        if (cell == HOST_HELP) return "操作说明";
        if (cell == CELL_SOUND) return soundLabel + " " + (sound ? "开" : "关");
        if (cell == CELL_PAD) return "虚拟按键 " + (padOn ? "开" : "关");
        if (cell == PAGE_PREV) return "上一页";
        if (cell == PAGE_NEXT) return "下一页";
        if (cell >= APP_BASE && cell - APP_BASE < actions.length) return actions[cell - APP_BASE].label;
        return label(cell);
    }
    public void move(int dx, int dy) {
        if (dx == 0 && dy == 0) return;
        if (adaptive && selected == CELL_CONTINUE && dx < 0 && !resumeSupported) return;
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
        if (selected == HOST_HELP) return RESULT_HELP;
        if (musicBarFocused()) return RESULT_MUSIC_PREV + selected - MUSIC_BASE;
        if (selected == PAGE_PREV || selected == PAGE_NEXT) {
            page += selected == PAGE_NEXT ? 1 : -1;
            selected = page == 0 ? CELL_RESTART : APP_BASE + page * pageSize() - actionOffset();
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
        if (cell == CELL_RESTART) return 620;
        return cell == CELL_FRESH_EXIT || cell == CELL_CONTINUE || cell == CELL_PHONE_PAD ? 266 : 70;
    }
    private static float baseTop(int cell) {
        switch (cell) {
            case CELL_SOUND : case CELL_FRESH_EXIT : case CELL_RESTART : return 146;
            case CELL_SAVE_EXIT : case CELL_CONTINUE : return 256;
            default : return 366;
        }
    }
    public static float centerX(int cell) {
        return label(cell).isEmpty() ? Float.NaN : baseLeft(cell) + (cell == CELL_RESTART ? 70 : 256f / 3f);
    }
    public static float centerY(int cell) {
        return label(cell).isEmpty() ? Float.NaN : baseTop(cell) + (cell == CELL_RESTART ? 39 : 100f / 3f);
    }
    private boolean isMusic(int cell) {
        return cell >= MUSIC_BASE && cell < MUSIC_BASE + MusicBar.ACTION_COUNT;
    }
    private boolean isApp(int cell) {
        return cell == CELL_RESTART || cell >= APP_BASE;
    }
    private int slot(int cell) {
        return(cell == CELL_RESTART ? 0 : cell - APP_BASE + actionOffset()) % pageSize();
    }
    private float adaptiveLeft() { return (surfaceWidth - adaptiveW()*5 - (television ? 18 : 12)*4) / 2; }
    private float adaptiveTop() { return television ? 224 : Math.min(60, surfaceHeight * .16f); }
    private float adaptiveW() { return television ? 170.667f : Math.min(142, (surfaceWidth - 56 - 48)/5); }
    private float adaptiveH() { return television ? 66.667f : 48; }
    private float width(int cell) {
        if (adaptive) {
            if (isMusic(cell)) return UiTokens.fromBoard(64)*musicScale();
            if (cell == PAGE_PREV || cell == PAGE_NEXT) return television ? 110 : 80;
            return adaptiveW();
        }
        if (isMusic(cell)) return UiTokens.fromBoard(64);
        if (cell == PAGE_PREV || cell == PAGE_NEXT) return 140;
        if (cell == HOST_HELP) return 170;
        return isApp(cell) ? (590 - (columns -1) * 10f) / columns : 512f / 3f;
    }
    private float height(int cell) {
        if (adaptive) return isMusic(cell) ? UiTokens.fromBoard(64)*musicScale() : cell == PAGE_PREV || cell == PAGE_NEXT ? 48 : adaptiveH();
        if (cell == HOST_HELP) return 34;
        if (isMusic(cell)) return UiTokens.fromBoard(64);
        if (cell == PAGE_PREV || cell == PAGE_NEXT) return 34;
        return isApp(cell) && cell != HOST_HELP ? 78 : 200f / 3f;
    }
    private float left(int cell) {
        if (adaptive) {
            float start = adaptiveLeft(), pitch = adaptiveW() + (television ? 18 : 12);
            if (isMusic(cell)) return musicX() + UiTokens.fromBoard(248 + (cell - MUSIC_BASE) * 72)*musicScale();
            if (cell == PAGE_PREV || cell == PAGE_NEXT) return start + pitch * 3 + (cell == PAGE_NEXT ? (television ? 120 : 90) : 0);
            if (cell == HOST_HELP) return start + pitch;
            if (isApp(cell)) return start + pitch * (3 + slot(cell) % 2);
            if (cell == CELL_PAD) return start;
            if (cell == CELL_SAVE_EXIT || cell == CELL_SOUND) return start + pitch;
            return start + pitch * 2;
        }
        if (cell == HOST_HELP) return 620;
        if (isMusic(cell)) return MUSIC_X + UiTokens.fromBoard(248 + (cell - MUSIC_BASE) * 72);
        if (cell == PAGE_PREV || cell == PAGE_NEXT) return cell == PAGE_PREV ? 920 : 1070;
        return isApp(cell) ? 620 + (slot(cell) % columns) * (width(cell) + 10) : baseLeft(cell);
    }
    private float top(int cell) {
        if (adaptive) {
            float start = adaptiveTop(), pitch = adaptiveH() + (television ? 46 : 8);
            if (isMusic(cell)) return musicY() + UiTokens.fromBoard(16)*musicScale();
            if (cell == PAGE_PREV || cell == PAGE_NEXT) return start + pitch * 2 + adaptiveH() + (television?14:8);
            if (cell == HOST_HELP) return start+pitch*2;
            if (isApp(cell)) return start + slot(cell) / 2 * pitch;
            if (cell == CELL_SOUND || cell == CELL_FRESH_EXIT) return start;
            if (cell == CELL_SAVE_EXIT || cell == CELL_CONTINUE) return start + pitch;
            return start + pitch * 2;
        }
        if (cell == HOST_HELP) return 506;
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
        if (shown(HOST_HELP) && x >= left(HOST_HELP) && x <= left(HOST_HELP) + width(HOST_HELP)
                && y >= top(HOST_HELP) && y <= top(HOST_HELP) + height(HOST_HELP)) return HOST_HELP;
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
        if (adaptive) { drawAdaptive(c); return; }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(UiTokens.alpha(UiTokens.Colors.OVERLAY_SCRIM, 45));
        c.drawRect(0, 0, 1280, 720, paint);
        text(c, clockText, 1150, 94, 26, UiTokens.Colors.TEXT_PRIMARY, false);
        if (pages() > 1) text(c, (page + 1) + " / " + pages() + " 页", 1100, 130, 20, UiTokens.Colors.TEXT_MUTED, false);
        for (int cell = 0; cell < count(); cell++) {
            if (!shown(cell) || (cell >= MUSIC_BASE && cell < MUSIC_BASE + MusicBar.ACTION_COUNT)) continue;
            bounds(cell, rect);
            boolean focus = selected == cell, primary = cell == CELL_CONTINUE, enabled = cellEnabled(cell);
            paint.setColor(primary ? 0xFFEBF0F7 : focus ? UiTokens.Colors.BG_FOCUS : UiTokens.Colors.BG_ELEVATED);
            c.drawRoundRect(rect, 12, 12, paint);
            if (focus) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.5f);
                paint.setColor(UiTokens.Colors.TEXT_PRIMARY);
                c.drawRoundRect(rect.left - 4, rect.top - 4, rect.right + 4, rect.bottom + 4, 16, 16, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            int color = !enabled ? UiTokens.Colors.TEXT_DISABLED : primary ? UiTokens.Colors.BG_BASE : UiTokens.Colors.TEXT_PRIMARY;
            float cx = rect.centerX(), cy = rect.centerY();
            if (!isApp(cell) && cell != HOST_HELP && cell != PAGE_PREV && cell != PAGE_NEXT) {
                drawHostIcon(c, cell, rect.left + 23, cy, color);
                paint.setTypeface(Typeface.create("sans-serif", primary ? Typeface.BOLD : Typeface.NORMAL));
                paint.setTextSize(18); paint.setColor(color); paint.setTextAlign(Paint.Align.LEFT);
                c.drawText(labelOf(cell), rect.left + 45, cy + 6, paint);
                continue;
            }
            if (primary) {
                paint.setColor(color);
                icon.reset();
                icon.moveTo(rect.left + 23, cy -9);
                icon.lineTo(rect.left + 36, cy);
                icon.lineTo(rect.left + 23, cy + 9);
                icon.close();
                c.drawPath(icon, paint);
                cx += 10;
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
    }

    public void setResumeSupported(boolean supported) {
        resumeSupported = supported;
        if (!cellEnabled(selected)) selected = CELL_CONTINUE;
    }
    public void setHelpAvailable(boolean available) {
        helpAvailable = available;
        if (selected == HOST_HELP && !available) selected = CELL_CONTINUE;
    }
    private void drawAdaptive(Canvas c) {
        ui.fill(c, 0, 0, surfaceWidth, surfaceHeight, 0, 0x77101820);
        ui.text(c, gameTitle.isEmpty() ? "已暂停" : gameTitle + " · 已暂停", 28, television ? 66 : 37, television ? 30 : 20, HostPaint.WHITE, true, surfaceWidth - 200);
        ui.text(c, clockText, surfaceWidth - (television ? 130 : 85), television ? 66 : 37, television ? 26 : 17, HostPaint.WHITE, false, 100);
        for (int cell = 0; cell < count(); cell++) {
            if (!shown(cell) || isMusic(cell)) continue;
            HostLayout.Box b = new HostLayout.Box(left(cell), top(cell), width(cell), height(cell));
            boolean host=!isApp(cell)&&cell!=PAGE_PREV&&cell!=PAGE_NEXT;
            ui.button(c, b, host?"":labelOf(cell), cell == CELL_CONTINUE, selected == cell, television);
            if(host){
                int color=cell==CELL_CONTINUE?0xff172331:HostPaint.WHITE;
                drawHostIcon(c,cell,b.x+(television?23:17),b.cy(),color);
                ui.text(c,labelOf(cell),b.x+(television?47:32),b.cy()+(television?8:5),television?19:13,color,cell==CELL_CONTINUE,b.w-(television?54:38));
            }
            if (!cellEnabled(cell)) ui.fill(c, b.x, b.y, b.w, b.h, 12, 0x88303e4e);
        }
        if (pages() > 1) ui.text(c, (page + 1) + " / " + pages(), left(PAGE_PREV), top(PAGE_PREV)-10, television ? 20 : 14, HostPaint.MUTED, false, 85);
        c.save(); c.translate(musicX(), musicY()); c.scale(musicScale(), musicScale());
        musicBar.draw(c, 0, 0, musicBarFocused() ? selected - MUSIC_BASE : -1);
        c.restore();
    }

    private void drawHostIcon(Canvas c, int cell, float x, float y, int color) {
        paint.setColor(color); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.6f);
        icon.reset();
        if (cell == CELL_CONTINUE) {
            paint.setStyle(Paint.Style.FILL);
            icon.moveTo(x - 4, y - 7); icon.lineTo(x + 7, y); icon.lineTo(x - 4, y + 7); icon.close();
        } else if (cell == HOST_HELP) {
            c.drawRect(x-9,y-7,x,y+7,paint);c.drawRect(x,y-7,x+9,y+7,paint);
        } else if (cell == CELL_FRESH_EXIT) {
            icon.moveTo(x - 8, y); icon.lineTo(x, y - 8); icon.lineTo(x + 8, y);
            icon.moveTo(x - 5, y - 2); icon.lineTo(x - 5, y + 8); icon.lineTo(x + 5, y + 8); icon.lineTo(x + 5, y - 2);
        } else if (cell == CELL_SAVE_EXIT) {
            c.drawRoundRect(x - 8, y - 8, x + 8, y + 8, 1, 1, paint);
            c.drawRect(x - 4, y - 8, x + 4, y - 1, paint); c.drawRect(x - 5, y + 2, x + 5, y + 8, paint);
        } else if (cell == CELL_SOUND) {
            icon.moveTo(x - 8, y - 3); icon.lineTo(x - 4, y - 3); icon.lineTo(x + 1, y - 7);
            icon.lineTo(x + 1, y + 7); icon.lineTo(x - 4, y + 3); icon.lineTo(x - 8, y + 3); icon.close();
            icon.moveTo(x + 4, y - 5); icon.lineTo(x + 7, y); icon.lineTo(x + 4, y + 5);
        } else {
            c.drawRoundRect(x - 9, y - 6, x + 9, y + 6, 4, 4, paint);
            c.drawLine(x - 6, y, x, y, paint); c.drawLine(x - 3, y - 3, x - 3, y + 3, paint);
            c.drawCircle(x + 4, y, 1, paint);
        }
        c.drawPath(icon, paint); paint.setStyle(Paint.Style.FILL);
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
