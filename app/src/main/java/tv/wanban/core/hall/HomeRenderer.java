package tv.wanban.core.hall;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import tv.wanban.core.hall.HostLayout.Box;
import tv.wanban.core.ui.Theme;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.core.ui.TvHeader;
import tv.wanban.service.music.MusicQueue;

/** Paint the Mine page in HostLayout units. No catalog mutations or input handling. */
final class HomeRenderer {
    interface Content {
        String name(String id);
        Bitmap icon(String id);
        boolean fc(String id);
        boolean resumable(String id);
        int state(String id);
        int percent(String id);
        default boolean recent(String id) { return false; }
        default String marketStatus() { return ""; }
        default int quick(){return 0;}
        default String cardStatus(String id){return "";}
        default String downloadsLabel(){return "下载与更新";}
        default String emptyAction(){return "去市场";}
        default int emptyKind(){return 0;}
        default String emptySecondary(){return "";}
        default String sourceName() { return "来源"; }
        default String newsText() { return ""; }
        void bitmap(Canvas c, Bitmap bitmap, float x, float y, float size, float radius);
    }

    private static final int WHITE = 0xfff5f8fc, MUTED = 0xffc3cdda, PANEL = 0xff303e4e;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TvHeader header = new TvHeader();
    private final HallMotion motion = new HallMotion();
    private final Content content;
    private HostLayout g;
    private boolean lite;
    private float stroke;
    private int selected;

    HomeRenderer(Content content) { this.content = content; }

    long next(long now) { return motion.next(now, lite); }

    void draw(Canvas c, HallModel hall, HallFocusModel focus, boolean show, boolean pressed,
              float scroll, long now, Theme theme, boolean lightweight,
              MusicQueue.MusicSnapshot music, String time, String filter, String emptyHint) {
        g = hall.grid();
        lite = lightweight;
        stroke = g.tv ? (lite ? 5 : 4) : 2;
        selected = theme == Theme.NEUTRAL ? 0xff46596d : theme.bgSelected;
        int current = show ? focus.focus() : -1;
        int card = show && !hall.tabFocused() && !hall.liveButtonFocused() && !focus.discoveryFocused()
                && !focus.marketFocused() && !focus.emptyOtherFocused() && !hall.sourceButtonFocused() && !hall.sourceTabFocused() ? hall.cardIndex() : -1;
        String id = card >= 0 ? hall.selectedId() : null;
        motion.focus(card, id, now);
        // ArcadeView paints one physical-screen backdrop, including the cutout area.
        // Painting a second gradient in safe-area coordinates creates a visible seam.
        c.save();
        c.translate(0, -scroll);
        if (scroll < g.firstTitle + g.head) {
            navigation(c, current, hall.tab(), music, time);
            button(c, g.filter, filter, show && focus.discoveryFocused(), false);
            button(c, g.live, g.market ? content.sourceName() : "直播", show && (hall.liveButtonFocused() || hall.sourceButtonFocused()), false);
            if (g.market) {
                String[] tools={content.downloadsLabel(),""};
                for(int i=0;i<tools.length;i++) button(c,g.tool(i),tools[i],show&&hall.sourceTabFocused()&&hall.focusedSourceTab()==i,false);
                if(hall.newsVisible){
                    Box news=g.news();float side=g.tv?20:12,prefix=g.tv?180:96,end=g.tv?180:100;
                    fill(c,news.x,news.y,news.w,news.h,g.tv?16:12,PANEL);
                    label(c,"小应用动态",news.x+side,news.cy()+(g.tv?8:5),g.tv?24:14,WHITE,true,prefix-side,false);
                    label(c,content.newsText(),news.x+prefix,news.cy()+(g.tv?8:5),g.tv?23:14,MUTED,false,news.w-prefix-end,false);
                    label(c,"查看更多 ›",news.x+news.w-end+side,news.cy()+(g.tv?8:5),g.tv?23:14,WHITE,false,end-2*side,false);
                    if(show&&hall.sourceTabFocused()&&hall.focusedSourceTab()==2)ring(c,news.x,news.y,news.w,news.h,g.tv?16:12);
                }
            }
            if (g.tv && !g.market) {
                String headline = hall.cardCount() == 0 ? "我的" : hall.cardCount() <= 2 ? "新游戏装好了，试试吧。"
                        : hall.section(0).title.equals("最近游玩") ? "好游戏，随时开一局。" : "我的应用";
                if (id != null && content.resumable(id)) headline = "上次那一局，还在等你。";
                if (id != null && motion.settled(now)) {
                    String name = content.name(id);
                    p.setTextSize(30 * g.font);
                    if (p.measureText(name) > g.pitch - 16) headline = name;
                }
                label(c, headline, g.margin, 253, 50, WHITE, true, g.width - 2 * g.margin, false);
            }
        }
        if (hall.cardCount() == 0) {
            float symbol=g.tv?90:42,cx=g.width/2,sy=g.height*(g.market?.57f:.39f);
            fill(c,cx-symbol/2,sy-symbol/2,symbol,symbol,symbol*.25f,PANEL);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(g.tv?4:2);p.setColor(MUTED);
            if(content.emptyKind()==3){
                for(int i=0;i<2;i++){float y=sy-symbol*.28f+i*symbol*.34f;c.drawRect(cx-symbol*.3f,y,cx+symbol*.3f,y+symbol*.2f,p);c.drawCircle(cx-symbol*.18f,y+symbol*.1f,1.5f,p);}
            }else if(content.emptyKind()==1){
                for(int i=0;i<5;i++){double a=-Math.PI/2+i*Math.PI*.4,b=a+Math.PI*.8;c.drawLine(cx+(float)Math.cos(a)*symbol*.3f,sy+(float)Math.sin(a)*symbol*.3f,cx+(float)Math.cos(b)*symbol*.3f,sy+(float)Math.sin(b)*symbol*.3f,p);}
            }else if(content.emptyKind()==0){c.drawLine(cx-symbol*.22f,sy,cx+symbol*.22f,sy,p);c.drawLine(cx,sy-symbol*.22f,cx,sy+symbol*.22f,p);}
            else{c.drawCircle(cx-(g.tv?4:2),sy-(g.tv?4:2),symbol*.2f,p);c.drawLine(cx+symbol*.1f,sy+symbol*.1f,cx+symbol*.28f,sy+symbol*.28f,p);}p.setStyle(Paint.Style.FILL);
            label(c, emptyHint, g.width / 2, g.height * (g.market?.66f:.55f), g.tv ? 38 : 21,
                    WHITE, true, g.width * .8f, true);
            label(c, content.emptyKind()==3?"已安装的应用仍可从“我的”进入":g.market ? "可重置筛选、切换来源或重试检查更新" : "到市场收藏、下载或添加，内容会出现在这里", g.width / 2, g.height * (g.market?.71f:.61f),
                    g.tv ? 26 : 14, MUTED, false, g.width * .8f, true);
        }
        for (HallModel.Section s : hall.sections()) {
            boolean first = s.start == 0;
            String title = s.title.equals("收藏") ? "我的收藏" : s.title.equals("全部") ? "全部应用" : s.title;
            if (!s.title.isEmpty() && s.titleY + g.head >= scroll && s.titleY < scroll + g.height) {
                if (g.market) title += " · " + s.count;
                label(c, title, g.margin, s.titleY + (g.tv ? 39 : g.market ? 24 : first ? 33 : 40),
                        g.market ? (g.tv ? 29 : 18) : g.tv ? 27 : first ? 21 : 17,
                        g.market ? WHITE : g.tv ? MUTED : WHITE, g.market || !g.tv,
                        g.market ? g.width - 2 * g.margin : g.filter.x - g.margin, false);
            }
            int firstRow = Math.max(0, (int) ((scroll - s.rowTop - g.padding) / g.row));
            for (int i = s.start + firstRow * g.columns; i < s.start + s.count; i++) {
                float y = hall.cardY(i);
                if (y > scroll + g.height + g.padding) break;
                card(c, hall.ids()[i], hall.cardX(i), y, i == card, pressed, now);
            }
        }
        if (hall.offerMarket()) {
            boolean second=hall.cardCount()==0&&!content.emptySecondary().isEmpty();
            button(c,hall.cardCount()==0?g.emptyPrimary(second):g.market(hall.cardCount()),hall.cardCount()==0?content.emptyAction():"去市场",show&&focus.marketFocused(),hall.cardCount()==0);
            if(second)button(c,g.emptyOther(),content.emptySecondary(),show&&focus.emptyOtherFocused(),false);
        }
        c.restore();
        float limit = g.limit(hall.contentHeight());
        if (limit > 0) {
            float x = g.width - g.margin * .53f, y = Math.max(g.padding, g.firstTitle + g.head - scroll);
            float track = g.height - y - g.padding, thumb = track * track / (track + limit);
            float start = y + (track - thumb) * scroll / limit, w = g.tv ? 6 : 2;
            fill(c, x, y, w, track, w / 2, 0x554e6276);
            fill(c, x, start, w, thumb, w / 2, 0xffa6bacf);
        }
    }

    private void navigation(Canvas c, int current, int active, MusicQueue.MusicSnapshot music, String time) {
        if(g.tv) {
            header.draw(c,active,current,selected,g.font,music.hasQueue,music.title,music.playing(),time);
            return;
        }
        float cy = g.tabs[0].cy(), logo = g.tv ? 44 : 24;
        if (g.tabs[0].x > g.margin + logo * 3.5f) {
            fill(c, g.margin, cy - logo / 2, logo, logo, logo * .27f, WHITE);
            label(c, "W", g.margin + logo / 2, cy + logo * .23f, logo * .63f, 0xff1f2936, true, logo, true);
            label(c, "玩伴", g.margin + logo * 1.36f, cy + logo * .29f, g.tv ? 34 : 19,
                    WHITE, true, g.tabs[0].x - g.margin - logo * 1.5f, false);
        }
        float h = g.tv ? 72 : 40;
        fill(c, g.tabs[0].x, cy - h / 2, g.tabs[0].w * 3, h, h / 2, 0x88313e4d);
        for (int i = 0; i < 3; i++) {
            Box b = g.tabs[i];
            float bh = h - 8;
            if (i == active) fill(c, b.x + 3, cy - bh / 2, b.w - 6, bh, bh / 2, selected);
            label(c, HallModel.title(i), b.cx(), cy + (g.tv ? 10 : 5), g.tv ? 28 : 15,
                    i == active ? WHITE : MUTED, i == active, b.w - 6, true);
            if (current == i) ring(c, b.x + 2, cy - bh / 2, b.w - 4, bh, bh / 2);
        }
        Box m = music.hasQueue ? g.music : g.musicSmall;
        float size = g.tv ? 64 : 38, u = size / 38;
        float mw = m.w - (g.tv ? 4 : 10), mx = m.cx() - mw / 2;
        fill(c, mx, cy - size / 2, mw, size, size / 2, PANEL);
        float note = mx + size / 2;
        // The music symbol is missing in some TV fonts.
        p.setColor(WHITE);
        p.setStrokeWidth(1.5f * u);
        c.drawLine(note - 4*u, cy + 5*u, note - 4*u, cy - 5*u, p);
        c.drawLine(note - 4*u, cy - 5*u, note + 5*u, cy - 7*u, p);
        c.drawLine(note + 5*u, cy - 7*u, note + 5*u, cy + 3*u, p);
        c.drawCircle(note - 6*u, cy + 5*u, 2.6f*u, p);
        c.drawCircle(note + 3*u, cy + 3*u, 2.6f*u, p);
        if (mw > size * 1.65f) {
            label(c, music.title, mx + size * .84f, cy + 5 * u, g.tv ? 24 : 13,
                    WHITE, false, mw - size * 1.58f, false);
            for (int i = 0; i < (music.playing() ? 3 : 2); i++) {
                float bar = (music.playing() && i == 1 ? 16 : 10) * u;
                fill(c, mx + mw - (21 - i * 5) * u, cy - bar / 2, 2.5f * u, bar, u,
                        music.playing() ? 0xff99ddc7 : MUTED);
            }
        }
        if (current == HallModel.MUSIC_INDEX) ring(c, mx, cy - size / 2, mw, size, size / 2);
        float sx = g.search.cx();
        fill(c, sx - size / 2, cy - size / 2, size, size, size / 2, PANEL);
        if (current == HallModel.SEARCH_INDEX) ring(c, sx - size / 2, cy - size / 2, size, size, size / 2);
        p.setColor(WHITE);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * u);
        c.drawCircle(sx - u, cy - u, 6 * u, p);
        c.drawLine(sx + 3 * u, cy + 3 * u, sx + 8 * u, cy + 8 * u, p);
        p.setStyle(Paint.Style.FILL);
        label(c, time, g.clockRight - (g.tv ? 48 : 23), cy + (g.tv ? 11 : 6),
                g.tv ? 32 : 16, WHITE, false, g.tv ? 132 : 64, true);
    }

    private void card(Canvas c, String id, float x, float y, boolean focus, boolean pressed, long now) {
        float size = g.icon * (focus && g.tv ? motion.scale(now, lite, pressed) : 1);
        float left = x + (g.icon - size) / 2, top = y + (g.icon - size) / 2;
        float r = size * .19f;
        String name = content.name(id);
        Bitmap image = content.icon(id);
        fill(c, left, top, size, size, r, UiTokens.fallbackPlate(id));
        if (image != null) content.bitmap(c, image, left, top, size, r);
        else {
            int tint = UiTokens.fallbackIcon(id);
            if (!lite) {
                p.setShader(new LinearGradient(left, top, left + size, top + size,
                        tint, UiTokens.fallbackPlate(id), Shader.TileMode.CLAMP));
                c.drawRoundRect(left, top, left + size, top + size, r, r, p);
                p.setShader(null);
            }
            if (!name.isEmpty()) label(c, name.substring(0, name.offsetByCodePoints(0, 1)),
                    left + size / 2, top + size * .68f, size * .51f, WHITE, true, size * .85f, true);
            if (content.fc(id)) {
                float dot = size * .055f;
                fill(c, left + dot * 2, top + dot * 3, dot * 3, dot, 0, WHITE);
                fill(c, left + dot * 3, top + dot * 2, dot, dot * 3, 0, WHITE);
                label(c, "FC", left + size * .81f, top + size * .9f, size * .14f, WHITE, true, size * .32f, true);
            }
        }
        if (focus) ring(c, left, top, size, size, r);
        if(g.market&&content.recent(id)) {
            fill(c,left+size*.68f,top+size*.02f,size*.29f,size*.25f,size*.12f,0xffbcebd6);
            label(c,"新",left+size*.825f,top+size*.205f,size*.16f,0xff172b23,true,size*.26f,true);
        }
        int state = content.state(id);
        if (state == HallCardText.UPDATABLE || state == HallCardText.FAILED) {
            p.setColor(0xffff7676);
            c.drawCircle(left + size * .88f, top + size * .12f, size * .065f, p);
            if (state == HallCardText.FAILED) label(c, "!", left + size * .88f, top + size * .16f,
                    size * .11f, WHITE, true, size * .12f, true);
        }
        if (state == HallCardText.DOWNLOADING) {
            fill(c, left + size * .1f, top + size * .91f, size * .8f, size * .03f, 2, PANEL);
            fill(c, left + size * .1f, top + size * .91f, size * .008f * content.percent(id),
                    size * .03f, 2, WHITE);
        } else if (content.resumable(id)) {
            fill(c, left + size * .06f, top + size * .76f, size * .49f, size * .19f, size * .1f, 0xffffedc4);
            label(c, "可继续", left + size * .305f, top + size * .895f, size * .11f, 0xff392e21, true, size * .46f, true);
        }
        label(c, name, x + g.icon / 2, y + g.nameBaseline, g.tv ? 30 : 14, focus ? WHITE : MUTED,
                focus, Math.max(g.icon, g.pitch - (g.tv ? 16 : 8)), true);
        if(g.market || state!=HallCardText.READY || !content.cardStatus(id).isEmpty()) {
            String status=state==HallCardText.UPDATABLE?"可更新":state==HallCardText.DOWNLOADING?"下载中 "+content.percent(id)+"%":state==HallCardText.READY?"已安装":state==HallCardText.FAILED?"失败 · 可重试":"获取";
            if(!content.cardStatus(id).isEmpty())status=content.cardStatus(id);
            label(c,status,x+g.icon/2,y+g.nameBaseline+(g.tv?36:19),g.tv?24:12,MUTED,false,Math.max(g.icon,g.pitch-8),true);
        }
    }

    private void button(Canvas c, Box b, String text, boolean focus, boolean primary) {
        float h = g.tv || g.market&&text.isEmpty() ? b.h : b.h - 14;
        float y = b.cy() - h / 2;
        fill(c, b.x, y, b.w, h, h / 2, primary ? WHITE : PANEL);
        if (focus) ring(c, b.x, y, b.w, h, h / 2);
        if(g.market&&text.isEmpty()) {
            p.setColor(WHITE);float step=h*.16f,r=h*.035f;
            for(int i=-1;i<=1;i++)c.drawCircle(b.cx()+i*step,b.cy(),r,p);
            return;
        }
        boolean dropdown=g.market&&b==g.live;
        String title=dropdown&&text.endsWith("▾")?text.substring(0,text.length()-1).trim():text;
        label(c, title, b.cx()-(dropdown?(g.tv?12:7):0), b.cy() + (g.tv ? 9 : 5), g.tv ? 26 : 14,
                primary ? 0xff172030 : WHITE, primary, b.w-(dropdown?(g.tv?60:32):8), true);
        if(dropdown) {
            float x=b.x+b.w-(g.tv?28:14),cy=b.cy(),u=g.tv?6:3;
            p.setColor(WHITE);p.setStrokeWidth(g.tv?2.5f:1.5f);
            c.drawLine(x-u,cy-u/2,x,cy+u/2,p);c.drawLine(x,cy+u/2,x+u,cy-u/2,p);
        }
    }

    private void label(Canvas c, String text, float x, float y, float size, int color,
                       boolean bold, float width, boolean center) {
        if (text == null || width <= 0) return;
        p.setTextSize(size * g.font);
        p.setColor(color);
        p.setFakeBoldText(bold);
        p.setTextAlign(center ? Paint.Align.CENTER : Paint.Align.LEFT);
        if (p.measureText(text) > width) {
            int end = p.breakText(text, true, Math.max(0, width - p.measureText("…")), null);
            if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) end--;
            text = text.substring(0, end) + "…";
        }
        c.drawText(text, x, y, p);
    }

    private void fill(Canvas c, float x, float y, float w, float h, float r, int color) {
        p.setColor(color);
        c.drawRoundRect(x, y, x + w, y + h, r, r, p);
    }

    private void ring(Canvas c, float x, float y, float w, float h, float radius) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(stroke);
        float d = stroke;
        fill(c, x - d, y - d, w + 2 * d, h + 2 * d, radius + d, WHITE);
        p.setStyle(Paint.Style.FILL);
    }
}
