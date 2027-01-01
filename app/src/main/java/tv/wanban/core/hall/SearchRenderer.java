package tv.wanban.core.hall;

import android.graphics.Canvas;
import tv.wanban.core.search.SearchModel;
import tv.wanban.core.ui.Theme;

/** Draws the keyboard and results from one snapshot; navigation lives in ArcadeView. */
final class SearchRenderer {
    interface Content {
        String name(int index);
        String status(int index);
    }
    private final HostPaint paint = new HostPaint();

    void draw(Canvas canvas, SearchSurface layout, SearchModel model, int installed, int market,
              boolean resultsFocused, int focus, boolean closeFocused, boolean showFocus,
              float scroll, Theme theme, Content content) {
        boolean tv = layout.tv;
        paint.background(canvas, layout.w, layout.h, theme);
        paint.text(canvas, "搜索", layout.margin, tv ? 76 : 35, tv ? 38 : 23,
                HostPaint.WHITE, true, layout.w * .5f);
        paint.button(canvas, layout.close(), "返回", false, showFocus && closeFocused, tv);
        paint.fill(canvas, layout.margin, tv ? 106 : 48, layout.leftWidth, tv ? 66 : 48, 12, HostPaint.PANEL);
        paint.text(canvas, model.hasQuery() ? model.query() : "输入名称 / 拼音首字母 / 标签",
                layout.margin + 14, tv ? 148 : 79, tv ? 27 : 14,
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
            paint.text(canvas, title, box.x + 14, box.y + (tv ? 35 : 25), tv ? 25 : 17,
                    HostPaint.WHITE, true, box.w - 28);
            paint.text(canvas, status, box.x + 14, box.y + (tv ? 66 : 48), tv ? 20 : 12,
                    HostPaint.MUTED, false, box.w - 28);
            boolean focused = model.hasQuery() ? resultsFocused && focus == i : !resultsFocused && focus == i;
            if (showFocus && !closeFocused && focused) paint.ring(canvas, box, tv ? 3 : 2);
        }
        canvas.restore();
        if (total == 0) {
            paint.text(canvas, model.hasQuery() ? "没有匹配结果，试试其他关键词" : "暂无最近搜索",
                    layout.resultX, layout.resultTop + 38, tv ? 25 : 16,
                    HostPaint.MUTED, false, layout.resultWidth);
        }
    }
}
