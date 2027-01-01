package tv.wanban.core.hall;

import java.util.*;
import tv.wanban.core.hall.HostLayout.Box;

/** Bounds are shared by the renderer, directional navigation and pointer hit testing. */
final class DetailLayout {
    final float width, height, margin, bodyWidth, actionY, metaY, galleryY, galleryH;
    final boolean tv;
    final LinkedHashMap<Integer, Box> boxes = new LinkedHashMap<>();
    DetailLayout(float w, float h, boolean tv, int[] actions, int pictures) {
        width = w; height = h; this.tv = tv; margin = tv ? 74 : 28;
        bodyWidth = w * .56f - margin;
        actionY = tv ? 356 : pictures > 0 ? Math.max(174, h * .49f) : Math.max(190, h * .56f);
        metaY = actionY + (tv ? 100 : 76);
        galleryY = tv ? 548 : actionY + 80;
        galleryH = Math.max(48, Math.min(tv ? 136 : 110, h - galleryY - (tv ? 24 : 12)));
        boxes.put(DetailPage.CELL_CLOSE, new Box(margin, tv ? 36 : 10, 48, 48));
        int columns = Math.min(5, actions.length);
        float gap = tv ? 14 : 10, bh = tv ? 56 : 48;
        float span = Math.min(w - 2 * margin, w * .68f);
        float bw = (span - gap * (columns - 1)) / columns;
        for (int i = 0; i < actions.length; i++)
            boxes.put(actions[i], new Box(margin + (i % columns) * (bw + gap), actionY + (i / columns) * (bh + gap), bw, bh));
        if(actions.length<=5){
            float moreW=bh,secondary=tv?148:96,primary=tv?228:140;
            float needed=gap*(actions.length-1);for(int action:actions)needed+=action==DetailPage.CELL_PRIMARY?primary:action==DetailPresentation.MORE?moreW:secondary;
            float factor=Math.min(1,span/Math.max(1,needed));float x=margin;
            for(int action:actions){float a=(action==DetailPage.CELL_PRIMARY?primary:action==DetailPresentation.MORE?moreW:secondary)*factor;
                boxes.put(action,new Box(x,actionY,a,bh));x+=a+gap;}
        }
        // Extra actions occupy a modal sheet; they never overlap metadata or picture targets.
        if (actions.length > 5) {
            float sheetW = Math.min(w - 2 * margin, tv ? 740 : 650);
            float cellW = (sheetW - gap * 2) / 3;
            for (int i = 0; i < actions.length; i++)
                boxes.put(actions[i], new Box((w - sheetW) / 2 + (i % 3) * (cellW + gap),
                        Math.max(tv ? 170 : 78, (h - ((actions.length + 2) / 3) * (bh + gap)) / 2) + (i / 3) * (bh + gap), cellW, bh));
        }
        if (pictures > 0) {
            float pw = (w - 2 * margin - gap * (pictures - 1)) / pictures;
            for (int i = 0; i < pictures; i++) boxes.put(DetailPresentation.GALLERY + i, new Box(margin + i * (pw + gap), galleryY, pw, galleryH));
        }
    }
    int hit(float x, float y) {
        for (Map.Entry<Integer, Box> e : boxes.entrySet()) if (e.getValue().hit(x, y)) return e.getKey();
        return -1;
    }
    int move(int current, int dx, int dy) {
        Box origin = boxes.get(current); if (origin == null) return DetailPage.CELL_PRIMARY;
        int next = current; float best = Float.MAX_VALUE;
        for (Map.Entry<Integer, Box> e : boxes.entrySet()) {
            Box b = e.getValue(); float vx = b.cx() - origin.cx(), vy = b.cy() - origin.cy();
            float primary = dx != 0 ? vx * dx : vy * dy, secondary = dx != 0 ? Math.abs(vy) : Math.abs(vx);
            if (primary <= 0) continue;
            float score = primary + secondary * 3;
            if (score < best) { best = score; next = e.getKey(); }
        }
        return next;
    }
}
