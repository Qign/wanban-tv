package tv.wanban.core.hall;

import android.graphics.Canvas;
import tv.wanban.core.search.SearchModel;
import tv.wanban.core.ui.Theme;

/** Draws the keyboard and results from one snapshot; navigation lives in ArcadeView. */
final class SearchRenderer {
    interface Content {
        String name(int index);
        String status(int index);
        default android.graphics.Bitmap icon(int index){return null;}
        default void bitmap(Canvas c,android.graphics.Bitmap image,HostLayout.Box b){}
    }
    private final HostPaint paint = new HostPaint();

    void draw(Canvas canvas, SearchSurface layout, SearchModel model, int installed, int market,
              boolean resultsFocused, int focus, boolean closeFocused, boolean showFocus,
              float scroll, Theme theme, Content content) {
        boolean tv = layout.tv;
        paint.background(canvas, layout.w, layout.h, theme);
        paint.text(canvas, "搜索", layout.margin+(tv?54:64), tv ? 78 : 35, tv ? 29.333f : 23,
                HostPaint.WHITE, true, layout.w * .5f);
        paint.button(canvas, layout.close(), "‹", false, showFocus && closeFocused, tv);
        if(tv)paint.text(canvas,new java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(new java.util.Date()),layout.w-124,73,21.333f,HostPaint.WHITE,false,80);
        paint.fill(canvas, layout.margin, tv ? 114 : 48, layout.leftWidth, tv ? 58 : 48, 12, HostPaint.PANEL);
        paint.text(canvas, model.hasQuery() ? model.query() : "输入名称 / 拼音首字母 / 标签",
                layout.margin + 14, tv ? 152 : 79, tv ? 27 : 14,
                model.hasQuery() ? HostPaint.WHITE : HostPaint.MUTED, false, layout.leftWidth - 28);
        int recentCount = model.recent().size();
        for (int key = 0; key < SearchModel.KEY_COUNT; key++) {
            paint.button(canvas, layout.key(key), SearchModel.keyLabel(key), key == SearchModel.KEY_SEARCH,
                    showFocus && !closeFocused && !resultsFocused && focus == recentCount + key, tv);
        }
        paint.text(canvas, model.hasQuery() ? "已安装 " + installed + " · 市场 " + market : "最近搜索",
                layout.resultX, tv ? 146 : 78, tv ? 24 : 14, HostPaint.MUTED, false, layout.resultWidth);
        int total = model.hasQuery() ? installed + market : recentCount;
        canvas.save();
        canvas.clipRect(layout.resultX - 4, layout.resultTop - 4,
                layout.w - layout.margin + 4, layout.h - 12);
        for (int i = 0; i < total; i++) {
            HostLayout.Box box = layout.result(i, scroll);
            if (box.y + box.h < layout.resultTop || box.y > layout.h) continue;
            paint.fill(canvas, box.x, box.y, box.w, box.h, 12, HostPaint.PANEL);
            String title = model.hasQuery() ? content.name(i) : model.recent().get(i);
            String status = model.hasQuery()
                    ? (i < installed ? "已安装" : "市场") + " · " + content.status(i)
                    : "点击再次搜索";
            boolean marketCard=model.hasQuery()&&i>=installed;
            float side=marketCard?(tv?106:62):(tv?58:42),ix=marketCard?box.cx()-side/2:box.x+14,iy=box.y+(tv?16:10);
            if(model.hasQuery()){
                paint.fill(canvas,ix,iy,side,side,side*.2f,0xff43596e);
                android.graphics.Bitmap icon=content.icon(i);
                if(icon!=null)content.bitmap(canvas,icon,new HostLayout.Box(ix,iy,side,side));
                else if(!title.isEmpty())paint.text(canvas,title.substring(0,title.offsetByCodePoints(0,1)),ix+side*.25f,iy+side*.73f,side*.55f,HostPaint.WHITE,true,side*.65f);
            }
            float tx=model.hasQuery()&&!marketCard?box.x+side+30:box.x+14;
            float ty=marketCard?box.y+side+(tv?51:37):box.y+(tv?35:25),textW=box.w-(tx-box.x)-14-(model.hasQuery()&&!marketCard?(tv?116:76):0);
            paint.text(canvas,title,tx,ty,tv?23:16,HostPaint.WHITE,true,textW);
            paint.text(canvas,status,tx,ty+(tv?30:22),tv?18:12,HostPaint.MUTED,false,textW);
            if(model.hasQuery()&&!marketCard)paint.button(canvas,new HostLayout.Box(box.x+box.w-(tv?124:90),box.y+(box.h-48)/2,tv?110:76,48),"开始",false,false,tv);
            boolean focused = model.hasQuery() ? resultsFocused && focus == i : !resultsFocused && focus == i;
            if (showFocus && !closeFocused && focused) paint.ring(canvas, box, tv ? 3 : 2);
        }
        if(model.hasQuery()&&market>0&&installed>0){float y=layout.marketTop()-scroll-18;
            if(y>layout.resultTop-32)paint.text(canvas,"市场 · "+market,layout.resultX,y,tv?23:14,HostPaint.MUTED,false,layout.resultWidth);
        }
        canvas.restore();
        if (total == 0) {
            paint.text(canvas, model.hasQuery() ? "没有匹配结果，试试其他关键词" : "暂无最近搜索",
                    layout.resultX, layout.resultTop + 38, tv ? 25 : 16,
                    HostPaint.MUTED, false, layout.resultWidth);
        }
    }
}
