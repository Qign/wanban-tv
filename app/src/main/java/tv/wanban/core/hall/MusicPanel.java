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

/** Left: current playback and vertical controls. Right: browsable playlists / sources. */
public final class MusicPanel {
    public static final String TITLE = "音乐";
    public static final String HINT = "←→ 切换区域 · ↑↓ 选择 · OK 确认 · 返回关闭";
    public static final String EMPTY_HINT = "选择音乐源，开始听音乐";
    public static final int ZONE_PLAYLISTS = 0, ZONE_BAR = 1, ZONE_SOURCE = 2, ZONE_MANAGE = 3;
    public static final int VISIBLE_ROWS = 6;
    private static final int[] CONTROL_ORDER = {MusicBar.ACTION_TOGGLE, MusicBar.ACTION_PREV,
            MusicBar.ACTION_NEXT, MusicBar.ACTION_FAV, MusicBar.ACTION_STOP};
    private static final float W = 1360f, H = 944f, LEFT = 40f, LEFT_W = 420f;
    private static final float RIGHT = 528f, RIGHT_W = 792f;
    private static final float SOURCE_Y = 104f, LIST_Y = 208f, ROW_H = 80f, STEP = 92f;
    private static final float CONTROLS_Y = 344f, CONTROL_STEP = 92f, MANAGE_Y = 784f, FOOT_Y = 888f;
    private static final Typeface FACE = Typeface.create("sans-serif", Typeface.NORMAL);

    public static final class Source {
        public final String id, name, url;
        public Source(String id, String name, String url) { this.id = id; this.name = name; this.url = url; }
    }
    private MusicPanelLayout adaptive;
    private final MusicPanelRenderer renderer=new MusicPanelRenderer();
    private tv.wanban.service.music.MusicBrowse browse=tv.wanban.service.music.MusicBrowse.empty();
    private boolean tracksMode,sourceReturnTracks,focusVisible=true;
    private String browsedId="",playingKey="";
    private int trackSelected,trackFirst;
    private final MusicBar bar = new MusicBar();
    public void configureSurface(float w,float h,boolean tv){adaptive=new MusicPanelLayout(w,h,tv);bar.setEmptyPlayEntry(true);}
    public void showFocus(boolean value){focusVisible=value;}
    public boolean tracksVisible(){return tracksMode&&!sourceMode;}
    public String browsedId(){return browsedId;}
    public void openTracks(MusicPlaylist playlist){
        tracksMode=true;sourceMode=false;browsedId=playlist.id;trackSelected=trackFirst=0;
        browse=tv.wanban.service.music.MusicBrowse.empty().open(playlist);zone=ZONE_PLAYLISTS;rightZone=ZONE_PLAYLISTS;
    }
    public void browseState(tv.wanban.service.music.MusicBrowse state,String currentKey){
        playingKey=currentKey;
        if(state!=null&&state.playlistId.equals(browsedId)){
            boolean pending=browse.loading;browse=state;trackSelected=clamp(trackSelected,browse.tracks.size());
            if(pending&&!browse.loading&&tracksVisible()&&rowCount()>0)zone=ZONE_PLAYLISTS;
        }
    }
    public boolean scroll(float dy){
        int first=firstVisibleRow(),next=Math.max(0,Math.min(Math.max(0,rowCount()-visibleRows()),first+(dy>0?1:-1)));
        if(sourceMode)sourceFirst=next;else if(tracksMode)trackFirst=next;else playlistFirst=next;
        return first!=next;
    }
    private int visibleRows(){return adaptive==null?VISIBLE_ROWS:adaptive.visibleRows;}
    String rowTitle(int i){return sourceMode?sources.get(i).name:tracksMode?browse.tracks.get(i).displayTitle():playlists.get(i).title;}
    String rowDetail(int i){
        if(sourceMode)return "";
        if(tracksMode)return sourceName;
        return playlists.get(i).subtitle;
    }
    boolean rowPlaying(int i){
        if(sourceMode)return false;
        return bar.state().hasQueue&&(tracksMode?browse.tracks.get(i).key().equals(playingKey):i==current);
    }
    String heading(){return sourceMode?"音乐源":tracksMode?"‹ 歌单 · "+browse.title:"歌单与电台";}
    String sourceLabel(){return (sourceMode?"‹ 返回":"音乐源 · ")+(sourceName.isEmpty()?"选择来源":sourceName);}
    String emptyMessage(){return tracksMode?browse.loading?"正在载入…":browsedId.equals(tv.wanban.service.music.MusicHub.FAVORITES_ID)&&browse.tracks.isEmpty()?"还没有收藏，播放喜欢的内容后点收藏":browse.message:loading?"正在载入…":message.isEmpty()?EMPTY_HINT:message;}
    boolean rowFocused(int i){return zone==ZONE_PLAYLISTS&&rowSelected()==i;}

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final List<MusicPlaylist> playlists = new ArrayList<MusicPlaylist>();
    private final List<Source> sources = new ArrayList<Source>();
    private boolean visible, loading, sourceMode, sourcesConfigured;
    private int zone = ZONE_SOURCE, rightZone = ZONE_PLAYLISTS, selected = MusicBar.ACTION_TOGGLE;
    private int playlistSelected, sourceSelected, playlistFirst, sourceFirst, current = -1;
    private String sourceId = "", sourceName = "", message = "";

    private static float bp(float value) { return UiTokens.fromBoard(value); }
    private static float px() { return (UiTokens.DESIGN_W - bp(W)) / 2f; }
    private static float py() { return (UiTokens.DESIGN_H - bp(H)) / 2f; }
    public boolean visible() { return visible; }
    public int selected() { return selected; }
    public int zone() { return zone; }
    public int playlistSelected() { return playlistSelected; }
    public int playlistCount() { return playlists.size(); }
    public String playlistTitle(int i) { return i >= 0 && i < playlists.size() ? playlists.get(i).title : ""; }
    public boolean loading() { return loading; }
    public MusicBar bar() { return bar; }
    public MusicQueue.MusicSnapshot snapshot() { return bar.state(); }
    public boolean sourcesVisible() { return sourceMode; }
    public Source source(int i) { return i >= 0 && i < sources.size() ? sources.get(i) : null; }
    public int rowCount() { return sourceMode ? sources.size() : tracksMode ? browse.tracks.size() : playlists.size(); }
    public int sourceButtonIndex() { return rowCount() + MusicBar.ACTION_COUNT; }
    public int manageButtonIndex() { return sourceButtonIndex() + 1; }
    public int count() { return manageButtonIndex() + 1; }
    public int firstVisibleRow() { return sourceMode ? sourceFirst : tracksMode ? trackFirst : playlistFirst; }
    public boolean barActionEnabled(int action) { return bar.actionEnabled(action); }
    public boolean actionEnabled(int action) { return bar.actionEnabled(action); }
    public void setSources(List<Source> list) {
        sourcesConfigured = true;
        sources.clear();
        if (list != null) sources.addAll(list);
        sourceSelected = clamp(sourceSelected, sources.size());
        ensureVisible();
    }
    public int focusIndex() {
        if (!visible) return -1;
        if (zone == ZONE_SOURCE) return sourceButtonIndex();
        if (zone == ZONE_MANAGE) return manageButtonIndex();
        if (zone == ZONE_PLAYLISTS && rowCount() > 0) return rowSelected();
        return rowCount() + selected;
    }
    public void open(MusicQueue.MusicSnapshot snap, MusicLibrary lib) {
        visible = true;
        sourceMode = false; tracksMode=false; browsedId="";
        apply(snap, lib);
        selected = MusicBar.ACTION_TOGGLE;
        if (snap.hasQueue && selectEnabledControl()) zone = ZONE_BAR;
        else zone = rowCount() > 0 ? ZONE_PLAYLISTS : (sources.isEmpty() ? ZONE_MANAGE : ZONE_SOURCE);
        rightZone = rowCount() > 0 ? ZONE_PLAYLISTS : ZONE_SOURCE;
        ensureVisible();
    }
    public void update(MusicQueue.MusicSnapshot snap, MusicLibrary lib) {
        if (!visible) return;
        boolean wasLoading = loading;
        apply(snap, lib);
        if (wasLoading && !loading && !snap.hasQueue && zone == ZONE_SOURCE && rowCount() > 0) zone = ZONE_PLAYLISTS;
        if (zone == ZONE_BAR && !selectEnabledControl()) zone = rowCount() > 0 ? ZONE_PLAYLISTS : ZONE_SOURCE;
        if (zone == ZONE_PLAYLISTS && rowCount() == 0) zone = sources.isEmpty() ? ZONE_MANAGE : ZONE_SOURCE;
    }
    private void apply(MusicQueue.MusicSnapshot snap, MusicLibrary lib) {
        bar.set(snap);
        if (sourcesConfigured && lib != null) {
            boolean enabled = false;
            for (Source source : sources) if (source.id.equals(lib.sourceId)) enabled = true;
            if (!enabled) lib = MusicLibrary.empty();
        }
        String nextId = lib == null ? "" : lib.sourceId;
        if (!sourceId.equals(nextId)) { playlistSelected=0;playlistFirst=0;tracksMode=false;browsedId=""; }
        playlists.clear();
        if (lib != null) playlists.addAll(lib.playlists);
        current = lib == null ? -1 : lib.current;
        loading = lib != null && lib.loading;
        sourceId = nextId;
        sourceName = lib == null ? "" : lib.sourceName;
        message = lib == null ? "" : lib.message;
        playlistSelected = clamp(playlistSelected, playlists.size());
    }
    private static int clamp(int value, int count) { return Math.max(0, Math.min(value, Math.max(0, count - 1))); }
    private int rowSelected() { return sourceMode?sourceSelected:tracksMode?trackSelected:playlistSelected; }
    private void setRow(int value) { if(sourceMode)sourceSelected=value;else if(tracksMode)trackSelected=value;else playlistSelected=value;ensureVisible(); }
    private void ensureVisible() {
        int first = firstVisibleRow(), selectedRow = rowSelected(), n = rowCount();
        if (selectedRow < first) first = selectedRow;
        if(selectedRow>=first+visibleRows())first=selectedRow-visibleRows()+1;
        first=Math.max(0,Math.min(first,Math.max(0,n-visibleRows())));
        if(sourceMode)sourceFirst=first;else if(tracksMode)trackFirst=first;else playlistFirst=first;
    }
    private boolean selectEnabledControl() {
        if (bar.actionEnabled(selected)) return true;
        for (int action : CONTROL_ORDER) if (bar.actionEnabled(action)) { selected = action; return true; }
        return false;
    }
    public void showSources() {
        if(!sourceMode)sourceReturnTracks=tracksMode;
        sourceMode = !sourceMode;
        zone = rowCount() > 0 ? ZONE_PLAYLISTS : ZONE_MANAGE;
        rightZone = zone;
        ensureVisible();
    }
    public void showPlaylists() { sourceMode=false;tracksMode=false;browsedId="";zone=playlists.isEmpty()?ZONE_SOURCE:ZONE_PLAYLISTS;ensureVisible(); }
    public boolean backToPlaylists(){
        if(sourceMode){sourceMode=false;tracksMode=sourceReturnTracks;zone=ZONE_SOURCE;ensureVisible();return true;}
        if(tracksMode){showPlaylists();return true;}return false;
    }
    public void close() { visible = false; }
    public boolean move(int dx, int dy) {
        if (!visible) return false;
        if (zone == ZONE_BAR) {
            if(adaptive!=null&&!adaptive.tv){
                if(dy<0){zone=ZONE_SOURCE;return true;}
                if(dx!=0){int[] order=MusicPanelRenderer.PHONE_ORDER;int pos=0;
                    while(pos<order.length&&order[pos]!=selected)pos++;
                    for(int i=pos+dx;i>=0&&i<order.length;i+=dx)if(bar.actionEnabled(order[i])){selected=order[i];return true;}
                    if(dx>0){zone=rowCount()>0?ZONE_PLAYLISTS:ZONE_MANAGE;return true;}
                }
                return false;
            }
            if (dx > 0) { zone = rightZone; if (zone == ZONE_PLAYLISTS && rowCount() == 0) zone = ZONE_SOURCE; return true; }
            if(dy<0&&selected==MusicBar.ACTION_TOGGLE){zone=ZONE_SOURCE;return true;}
            if (dy == 0) return false;
            int pos = 0;
            while (pos < CONTROL_ORDER.length && CONTROL_ORDER[pos] != selected) pos++;
            for (pos += dy; pos >= 0 && pos < CONTROL_ORDER.length; pos += dy) {
                if (bar.actionEnabled(CONTROL_ORDER[pos])) { selected = CONTROL_ORDER[pos]; return true; }
            }
            return false;
        }
        if(zone==ZONE_MANAGE&&dx>0&&rowCount()>0){zone=ZONE_PLAYLISTS;return true;}
        if(zone==ZONE_SOURCE&&dx>0){zone=ZONE_MANAGE;return true;}
        if(zone==ZONE_MANAGE&&dx<0&&(!sources.isEmpty()||rowCount()>0)){zone=ZONE_SOURCE;return true;}
        if(zone==ZONE_SOURCE&&dy>0){
            if(bar.actionEnabled(MusicBar.ACTION_TOGGLE)){selected=MusicBar.ACTION_TOGGLE;zone=ZONE_BAR;}
            else if(selectEnabledControl())zone=ZONE_BAR;
            else zone=rowCount()>0?ZONE_PLAYLISTS:ZONE_MANAGE;
            return true;
        }
        if (dx < 0) { if (!selectEnabledControl()) return false; rightZone = zone; zone = ZONE_BAR; return true; }
        if (dy == 0) return false;
        if (zone == ZONE_SOURCE && dy > 0) { zone = rowCount() > 0 ? ZONE_PLAYLISTS : ZONE_MANAGE; return true; }
        if(zone==ZONE_MANAGE&&dy!=0){zone=dy<0?ZONE_SOURCE:rowCount()>0?ZONE_PLAYLISTS:ZONE_BAR;return true;}
        if (zone != ZONE_PLAYLISTS) return false;
        int next = rowSelected() + dy;
        if (next < 0) zone = ZONE_SOURCE;
        else if (next >= rowCount()) zone = ZONE_MANAGE;
        else setRow(next);
        return true;
    }
    public void focus(int action) { if (bar.actionEnabled(action)) { zone = ZONE_BAR; selected = action; } }
    public void focusPlaylist(int index) {
        if (index >= 0 && index < rowCount()) { zone = ZONE_PLAYLISTS; rightZone = zone; setRow(index); }
    }
    public boolean focusIndex(int index) {
        if (!visible || index < 0 || index >= count()) return false;
        if (index == sourceButtonIndex()) { zone = ZONE_SOURCE; return true; }
        if (index == manageButtonIndex()) { zone = ZONE_MANAGE; return true; }
        if (index < rowCount()) { focusPlaylist(index); return true; }
        int action = index - rowCount();
        if (!bar.actionEnabled(action)) return false;
        focus(action); return true;
    }
    public int activate() { return visible && zone == ZONE_BAR && bar.actionEnabled(selected) ? selected : -1; }
    public int activatePlaylist() { return visible && zone == ZONE_PLAYLISTS && rowCount() > 0 ? rowSelected() : -1; }
    public int playlistAt(float x,float y){
        if(adaptive!=null){if(!visible)return -1;
            for(int i=0;i<Math.min(visibleRows(),rowCount()-firstVisibleRow());i++)if(adaptive.row(i).hit(x,y))return firstVisibleRow()+i;
            return -1;}

        if (!visible || x < px() + bp(RIGHT) || x > px() + bp(RIGHT + RIGHT_W)) return -1;
        for (int r = 0; r < Math.min(VISIBLE_ROWS, rowCount() - firstVisibleRow()); r++) {
            float top = py() + bp(LIST_Y + r * STEP);
            if (y >= top && y <= top + bp(ROW_H)) return firstVisibleRow() + r;
        }
        return -1;
    }
    public int buttonAt(float x,float y){
        if(adaptive!=null){if(!visible)return -1;
            int[] order=adaptive.tv?CONTROL_ORDER:MusicPanelRenderer.PHONE_ORDER;
            for(int i=0;i<5;i++)if(adaptive.controls[i].hit(x,y))return order[i];return -1;}

        if (!visible || x < px() + bp(LEFT) || x > px() + bp(LEFT + LEFT_W)) return -1;
        for (int i = 0; i < CONTROL_ORDER.length; i++) {
            float top = py() + bp(CONTROLS_Y + i * CONTROL_STEP);
            if (y >= top && y <= top + bp(ROW_H)) return CONTROL_ORDER[i];
        }
        return -1;
    }
    public int specialAt(float x,float y){
        if(adaptive!=null){if(!visible)return -1;
            if(adaptive.back.hit(x,y))return count();
            if(adaptive.source.hit(x,y))return sourceButtonIndex();
            if(adaptive.manage.hit(x,y))return manageButtonIndex();return -1;}

        if (!visible || x < px() + bp(RIGHT) || x > px() + bp(RIGHT + RIGHT_W)) return -1;
        if (y >= py() + bp(SOURCE_Y) && y <= py() + bp(SOURCE_Y + ROW_H)) return sourceButtonIndex();
        if (y >= py() + bp(MANAGE_Y) && y <= py() + bp(MANAGE_Y + ROW_H)) return manageButtonIndex();
        return -1;
    }
    public float barBottom() { return py() + bp(CONTROLS_Y + 4 * CONTROL_STEP + ROW_H); }
    public float hintTop() { return py() + bp(FOOT_Y); }
    public float hintBottom() { return hintTop() + bp(32f); }
    public float panelBottom() { return py() + bp(H); }

    public void draw(Canvas canvas) {
        if (!visible) return;
        if(adaptive!=null){renderer.draw(canvas,this,adaptive,focusVisible);return;}
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(UiTokens.alpha(UiTokens.Colors.OVERLAY_SCRIM, 60f));
        canvas.drawRect(0f, 0f, UiTokens.DESIGN_W, UiTokens.DESIGN_H, paint);
        box(canvas, 0f, 0f, W, H, UiTokens.Colors.BG_ELEVATED, false);
        text(canvas, TITLE, LEFT, 28f, UiTokens.Type.TV_HEADLINE_M, UiTokens.Colors.TEXT_PRIMARY, LEFT_W);
        text(canvas, sourceMode ? "音乐源" : "歌单", RIGHT, 36f, UiTokens.Type.TV_TITLE_S, UiTokens.Colors.TEXT_SECONDARY, RIGHT_W);
        MusicQueue.MusicSnapshot snap = bar.state();
        text(canvas, snap.hasQueue ? snap.statusLine() : "未播放", LEFT, 104f, UiTokens.Type.TV_LABEL_M,
                snap.error() ? UiTokens.Colors.STATUS_ERROR : UiTokens.Colors.TEXT_TERTIARY, LEFT_W);
        drawTitle(canvas, snap.hasQueue ? snap.title : "选点喜欢的，边玩边听");
        text(canvas, snap.playlistTitle, LEFT, 268f, UiTokens.Type.TV_BODY_S, UiTokens.Colors.TEXT_SECONDARY, LEFT_W);
        for (int i = 0; i < CONTROL_ORDER.length; i++) {
            int action = CONTROL_ORDER[i];
            boolean enabled = bar.actionEnabled(action);
            boolean focused = zone == ZONE_BAR && selected == action;
            box(canvas, LEFT, CONTROLS_Y + i * CONTROL_STEP, LEFT_W, ROW_H,
                    !enabled ? UiTokens.Colors.BG_INSET : (focused ? UiTokens.Colors.BG_FOCUS : UiTokens.Colors.BG_SURFACE_ALT), focused);
            text(canvas, controlLabel(action), LEFT + 24f, CONTROLS_Y + i * CONTROL_STEP + 20f, UiTokens.Type.TV_BODY_M,
                    enabled ? UiTokens.Colors.TEXT_PRIMARY : UiTokens.Colors.TEXT_DISABLED, LEFT_W - 48f);
        }
        box(canvas, RIGHT, SOURCE_Y, RIGHT_W, ROW_H, UiTokens.Colors.BG_SURFACE_ALT, zone == ZONE_SOURCE);
        String sourceLabel = sourceMode ? "返回歌单" : "切换音乐源";
        if (!sourceName.isEmpty()) sourceLabel += " · " + sourceName;
        text(canvas, sourceLabel, RIGHT + 24f, SOURCE_Y + 20f, UiTokens.Type.TV_BODY_M, UiTokens.Colors.TEXT_PRIMARY, RIGHT_W - 48f);
        if (rowCount() == 0) {
            text(canvas, loading ? "正在载入歌单…" : (!message.isEmpty() ? message : EMPTY_HINT),
                    RIGHT + 24f, LIST_Y + 120f, UiTokens.Type.TV_BODY_M, UiTokens.Colors.TEXT_SECONDARY, RIGHT_W - 48f);
            text(canvas, sources.isEmpty() ? "添加音乐源后即可选择内容" : "可切换音乐源，或前往管理添加",
                    RIGHT + 24f, LIST_Y + 176f, UiTokens.Type.TV_BODY_S, UiTokens.Colors.TEXT_TERTIARY, RIGHT_W - 48f);
        }
        for (int row = 0; row < Math.min(VISIBLE_ROWS, rowCount() - firstVisibleRow()); row++) {
            int i = firstVisibleRow() + row;
            float top = LIST_Y + row * STEP;
            boolean focused = zone == ZONE_PLAYLISTS && rowSelected() == i;
            boolean playing = !sourceMode && snap.hasQueue && i == current;
            box(canvas, RIGHT, top, RIGHT_W, ROW_H, playing ? UiTokens.Colors.BG_SELECTED : UiTokens.Colors.BG_SURFACE_ALT, focused);
            String title = sourceMode ? sources.get(i).name : playlists.get(i).title;
            text(canvas, title, RIGHT + 24f, top + 20f, UiTokens.Type.TV_BODY_M, UiTokens.Colors.TEXT_PRIMARY, RIGHT_W - (playing ? 204f : 48f));
            if (playing) text(canvas, "当前播放", RIGHT + RIGHT_W - 156f, top + 24f, UiTokens.Type.TV_LABEL_M, UiTokens.Colors.BRAND_PRIMARY, 136f);
        }
        if (rowCount() > VISIBLE_ROWS) {
            float track = VISIBLE_ROWS * STEP - 12f;
            float thumb = Math.max(24f, track * VISIBLE_ROWS / rowCount());
            float offset = (track - thumb) * firstVisibleRow() / (rowCount() - VISIBLE_ROWS);
            box(canvas, RIGHT + RIGHT_W + 12f, LIST_Y + offset, 4f, thumb, UiTokens.Colors.TEXT_TERTIARY, false);
        }
        box(canvas, RIGHT, MANAGE_Y, RIGHT_W, ROW_H, UiTokens.Colors.BG_SURFACE_ALT, zone == ZONE_MANAGE);
        text(canvas, sources.isEmpty() ? "添加音乐源" : "管理音乐源", RIGHT + 24f, MANAGE_Y + 20f,
                UiTokens.Type.TV_BODY_M, UiTokens.Colors.TEXT_PRIMARY, RIGHT_W - 48f);
        text(canvas, message.isEmpty() ? HINT : message, LEFT, FOOT_Y, UiTokens.Type.TV_LABEL_M,
                message.isEmpty() ? UiTokens.Colors.TEXT_TERTIARY : UiTokens.Colors.STATUS_ERROR, W - LEFT * 2f);
    }
    public String controlLabel(int action) {
        if (action == MusicBar.ACTION_TOGGLE) return bar.state().error() ? "重试" : bar.state().playing() ? "暂停" : "播放";
        if (action == MusicBar.ACTION_PREV) return "上一首 / 上一台";
        if (action == MusicBar.ACTION_NEXT) return "下一首 / 下一台";
        if (action == MusicBar.ACTION_FAV) return bar.state().favorite ? "取消收藏" : "收藏";
        return "结束播放";
    }
    private void drawTitle(Canvas canvas, String title) {
        UiTokens.TypeToken type = UiTokens.Type.TV_HEADLINE_S;
        paint.setTextSize(type.size()); paint.setTypeface(FACE);
        int count = paint.breakText(title, true, bp(LEFT_W), null);
        if (count <= 0 || count >= title.length()) { text(canvas, title, LEFT, 154f, type, UiTokens.Colors.TEXT_PRIMARY, LEFT_W); return; }
        text(canvas, title.substring(0, count), LEFT, 154f, type, UiTokens.Colors.TEXT_PRIMARY, LEFT_W);
        text(canvas, title.substring(count), LEFT, 210f, type, UiTokens.Colors.TEXT_PRIMARY, LEFT_W);
    }
    private void box(Canvas canvas, float x, float y, float w, float h, int color, boolean focused) {
        rect.set(px() + bp(x), py() + bp(y), px() + bp(x + w), py() + bp(y + h));
        paint.setStyle(Paint.Style.FILL); paint.setColor(color);
        canvas.drawRoundRect(rect, bp(18f), bp(18f), paint);
        if (focused) {
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(UiTokens.FOCUS_STROKE); paint.setColor(UiTokens.Colors.BRAND_PRIMARY);
            float half = UiTokens.FOCUS_STROKE / 2f;
            canvas.drawRoundRect(rect.left - half, rect.top - half, rect.right + half, rect.bottom + half, bp(18f), bp(18f), paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }
    private void text(Canvas canvas, String value, float x, float y, UiTokens.TypeToken type, int color, float width) {
        paint.setTypeface(FACE); paint.setTextSize(type.size()); paint.setFakeBoldText(type.weight >= 600);
        paint.setTextAlign(Paint.Align.LEFT); paint.setColor(color); paint.setStyle(Paint.Style.FILL);
        String text = value == null ? "" : value;
        if (paint.measureText(text) > bp(width)) {
            int count = paint.breakText(text, true, Math.max(0f, bp(width) - paint.measureText("…")), null);
            text = text.substring(0, Math.max(0, count)) + "…";
        }
        canvas.drawText(text, px() + bp(x), type.baseline(py() + bp(y)), paint);
        paint.setFakeBoldText(false);
    }
}
