package tv.wanban.core.hall;

import tv.wanban.core.ui.TvHeader;

/** TV uses the 1920 board. Phones use safe-window dp. All boxes are half-open. */
final class HostLayout {
    static final class Box {
        final float x, y, w, h;
        Box(float x, float y, float w, float h) {
            this.x = x; this.y = y; this.w = w; this.h = h;
        }
        float cx() { return x + w / 2; }
        float cy() { return y + h / 2; }
        boolean hit(float px, float py) { return GameCatalog.inside(px, py, x, y, w, h); }
    }

    final boolean tv;
    final boolean market;
    final int columns;
    final float left, top, scale, width, height, font, margin, icon, pitch;
    final float firstTitle, head, row, tail, nameBaseline, cardHeight, padding;
    final Box[] tabs = new Box[3];
    final Box search, music, musicSmall, filter, live, empty;
    final float clockRight;

    HostLayout(int w, int h, float density, int l, int t, int r, int b, boolean tv, float fontScale) {
        this(w,h,density,l,t,r,b,tv,fontScale,false);
    }
    HostLayout(int w, int h, float density, int l, int t, int r, int b, boolean tv, float fontScale, boolean market) {
        this.tv = tv;
        this.market = market;
        float aw = Math.max(1, w - l - r), ah = Math.max(1, h - t - b);
        scale = Math.max(.001f, tv ? Math.min(aw / 1920, ah / 1080) : density);
        width = tv ? 1920 : aw / scale;
        height = tv ? 1080 : ah / scale;
        left = l + (aw - width * scale) / 2;
        top = t + (ah - height * scale) / 2;
        font = Math.min(1.3f, Math.max(.9f, fontScale));
        margin = tv ? 112 : Math.min(36, width * .043f);
        float span = width - 2 * margin;
        float preferred = tv ? 240 : Math.max(68, Math.min(88, 76 + (height - 360) * .4f));
        columns = tv ? 6 : Math.max(1, Math.min(7, (int) ((span + 12) / (preferred + 12))));
        icon = Math.min(span, preferred);
        pitch = columns == 1 ? 0 : (span - icon) / (columns - 1);
        firstTitle = market ? (tv ? 302 : 120) : tv ? 266 : 56;
        head = market ? (tv ? 72 : 38) : tv ? 74 : 52;
        nameBaseline = icon + (tv ? 58 : 19) * font;
        cardHeight = nameBaseline + (market ? (tv ? 46 : 24) : tv ? 40 : 24) * font;
        // A section adds its heading once. Keep the next row below the two-row landing view.
        row = cardHeight + (tv ? 44 : market ? 2 : 24);
        tail = market ? (tv ? 24 : 16) : tv ? -46 : -42;
        padding = tv ? 28 : 10;
        clockRight = tv ? width - 64 : width - margin;
        float barY = tv ? 62 : 6, barH = tv ? 72 : 48;
        float sw = tv ? 68 : 48;
        search = tv ? box(TvHeader.search()) : new Box(clockRight - 112, barY, sw, barH);
        float tabW = tv ? 150 : Math.max(48, Math.min(74, (search.x - 54 - margin - 60) / 3));
        float navX = Math.min((width - 3 * tabW) / 2, search.x - 54 - 3 * tabW);
        for (int i = 0; i < 3; i++) tabs[i] = tv ? box(TvHeader.tab(i)) : new Box(navX + i * tabW, barY, tabW, barH);
        float end = search.x - (tv ? 12 : 2);
        musicSmall = tv ? box(TvHeader.music(false)) : new Box(end - sw, barY, sw, barH);
        float mw = Math.min(tv ? 280 : 124, end - navX - 3 * tabW - 4);
        music = tv ? box(TvHeader.music(true)) : new Box(end - mw, barY, mw, barH);
        float edge = width - margin;
        live = market ? marketSlot(0) : new Box(edge - (tv ? 200 : 74), firstTitle, tv ? 200 : 74, tv ? 54 : 48);
        filter = market ? marketSlot(1) : new Box(live.x - (tv ? 264 : 120), firstTitle, tv ? 244 : 112, live.h);
        float ew = tv ? 304 : 144, eh = tv ? 80 : 48;
        empty = new Box((width - ew) / 2, Math.min(height - eh - padding, height * .73f), ew, eh);
    }

    private static Box box(tv.wanban.core.ui.CompanionLayout.Box b) { return new Box(b.x,b.y,b.w,b.h); }

    private Box marketSlot(int slot) {
        float gap=tv?16:8, h=tv?64:48;
        // Content-sized pills and one circular overflow action. Keep spare space on the right.
        float[] preferred={tv?320:180,tv?236:132,tv?286:176,h};
        float available=width-2*margin-3*gap-h;
        float factor=Math.min(1,available/(preferred[0]+preferred[1]+preferred[2]));
        float x=margin;
        for(int i=0;i<slot;i++)x+=(i==3?h:preferred[i]*factor)+gap;
        return new Box(x,tv?190:60,slot==3?h:preferred[slot]*factor,h);
    }
    Box tool(int index) { return marketSlot(index+2); }
    Box news() { return new Box(margin,tv?278:116,width-2*margin,tv?64:48); }

    Box emptyPrimary(boolean secondary) { return secondary ? new Box(empty.x-(empty.w+(tv?36:16))/2,empty.y,empty.w,empty.h) : empty; }
    Box emptyOther() { return new Box(empty.x+(empty.w+(tv?36:16))/2,empty.y,empty.w,empty.h); }
    float x(float raw) { return (raw - left) / scale; }
    float y(float raw) { return (raw - top) / scale; }
    boolean inside(float x, float y) { return x >= 0 && x < width && y >= 0 && y < height; }
    float cardX(int col) { return margin + pitch * col; }
    Box card(int col, float y) { return new Box(cardX(col), y, icon, cardHeight); }
    Box market(int count) {
        if (count == 0) return empty;
        float h = tv ? 72 : 48;
        return new Box(cardX(count), firstTitle + head + (icon - h) / 2, icon, h);
    }
    boolean dragged(float dx, float dy) {
        float slop = tv ? 15 : 8;
        return Math.abs(dx) > slop || Math.abs(dy) > slop;
    }

    float limit(float bottom) { return Math.max(0, bottom + padding - height); }
    float reveal(float scroll, float y, float bottom) {
        float next = Math.max(y + cardHeight + padding - height, Math.min(scroll, y - padding));
        return Math.max(0, Math.min(limit(bottom), next));
    }
}
