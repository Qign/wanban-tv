package tv.wanban.core.hall;

import android.graphics.*;
import java.util.*;
import tv.wanban.core.ui.Theme;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.core.hall.HostLayout.Box;

final class DetailRenderer {
    interface Images {
        Bitmap icon(String id);
        Bitmap image(String id, String version, int index, boolean full);
        void bitmap(Canvas c, Bitmap image, Box box);
        int count(String id);
    }
    private final HostPaint ui = new HostPaint();
    void draw(Canvas c, DetailPresentation data, DetailLayout g, int selected, boolean showFocus,
              boolean favorite, boolean more, String time, String devices, Images images, String id, Theme theme) {
        float w = g.width, h = g.height, m = g.margin; boolean tv = g.tv;
        ui.background(c, w, h, theme);
        Bitmap art = images.image(id, data.currentVersion, -1, false);
        if (art != null) {
            images.bitmap(c, art, new Box(0, 0, w, h));
            Bitmap troops = images.image(id, data.currentVersion, -2, false);
            if (troops != null) {
                int tileW = troops.getWidth() / 4, tileH = troops.getHeight() / 2;
                for (int i = 0; i < 3; i++) {
                    float size = (tv ? 250 : 148) * (i == 2 ? 1.12f : 1);
                    float x = w * .53f + i * size * .52f, y = h * .37f - i * size * .05f;
                    c.drawBitmap(troops, new Rect(i * tileW, 0, (i+1)*tileW, tileH),
                            new RectF(x, y, x+size, y+size*.7f), ui.p);
                }
            }
            ui.p.setShader(new LinearGradient(w * .38f, 0, w * .85f, 0, 0xe3202b33, 0x14202b33, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, ui.p); ui.p.setShader(null);
            ui.p.setShader(new LinearGradient(0, h * .38f, 0, h * .85f, 0x00101820, 0xf5101820, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, ui.p); ui.p.setShader(null);
        } else {
            float side = tv ? 220 : Math.min(156, h * .43f), x = w * .77f - side / 2, y = h * .23f;
            int tint = UiTokens.fallbackPlate(id);
            if("EMU".equals(data.info.kind)){
                ui.p.setStyle(Paint.Style.STROKE);ui.p.setStrokeWidth(tv?3:2);ui.p.setColor(0x55849eaf);
                c.drawCircle(x+side/2,y+side/2,side*.80f,ui.p);c.drawCircle(x+side/2,y+side/2,side*.98f,ui.p);ui.p.setStyle(Paint.Style.FILL);
                for(int i=0;i<6;i++)ui.fill(c,x-side*.3f+i*side*.28f,y+side*1.2f+(i%2)*12,8,8,0,0x77849eaf);
            }else{
                for(int i=4;i>=0;i--)ui.fill(c,x-side*.30f-i*8,y-side*.20f-i*6,side*(1.6f)+i*16,side*1.4f+i*12,32,(tint&0xffffff)|0x11000000);
            }
            ui.fill(c, x, y, side, side, side * .2f, tint);
            Bitmap icon = images.icon(id);
            if (icon != null) images.bitmap(c, icon, new Box(x, y, side, side));
            else {
                String first = data.title.isEmpty() ? "?" : data.title.substring(0, data.title.offsetByCodePoints(0, 1));
                ui.text(c, first, x + side * .24f, y + side * .69f, side * .5f, HostPaint.WHITE, true, side);
                if ("EMU".equals(data.info.kind)) {
                    ui.text(c, data.info.platformLabel(), x + 14, y + side - 14, tv ? 20 : 12, HostPaint.WHITE, true, side - 28);
                    for (int i = 0; i < 5; i++) ui.fill(c, x + 16 + i * 12, y + 14, 6, 6, 0, 0x889fbdcf);
                }
            }
        }
        ui.button(c, g.boxes.get(DetailPage.CELL_CLOSE), "‹", false, showFocus && selected == DetailPage.CELL_CLOSE, tv);

        ui.text(c, time, w - m - (tv ? 80 : 50), tv ? 70 : 42, tv ? 24 : 17, HostPaint.WHITE, false, 100);
        ui.text(c, data.breadcrumb(), m, tv ? 145 : 88, tv ? 23 : 14, 0xffb3d0ca, false, g.bodyWidth);
        boolean phonePictures = !tv && images.count(id) > 0;
        ui.text(c, data.title, m, tv ? 222 : phonePictures ? 123 : 140, tv ? 56 : 34, HostPaint.WHITE, true, g.bodyWidth);
        List<String> desc = ui.lines(data.info.desc, g.bodyWidth, tv ? 23 : 16);
        for (int i = 0; i < Math.min(phonePictures ? 1 : 2, desc.size()); i++)
            ui.text(c, desc.get(i), m, (tv ? 280 : phonePictures ? 156 : 174) + i * (tv ? 31 : 24), tv ? 23 : 16, HostPaint.MUTED, false, g.bodyWidth);
        // Status remains visible above the actions, including errors and update version pairs.
        ui.text(c, data.status()+(!tv&&images.count(id)>0&&"DEX".equals(data.info.kind)?" · 安装包大小 "+data.packageSizeText():""), m, g.actionY - (tv ? 14 : 10), tv ? 18 : 12, 0xffe1c58f, false, w * .68f);
        for (int action : data.actions(false)) {
            Box b = more ? new DetailLayout(w, h, tv, data.actions(false), images.count(id)).boxes.get(action) : g.boxes.get(action);
            ui.button(c, b, data.label(action, favorite), action == DetailPage.CELL_PRIMARY, !more && showFocus && selected == action, tv);
        }
        if (!more) {
            boolean nativeApp="DEX".equals(data.info.kind);
            int fields=nativeApp?4:3;
            float col = (w - 2 * m) / fields;
            String[] labels = {"操作方式", data.releaseYear > 0 ? "发行年份" : "当前版本", "内容分类", "安装包大小"};
            String version = data.currentVersion.isEmpty() ? data.targetVersion : data.currentVersion;
            String[] values = {devices, data.releaseYear > 0 ? String.valueOf(data.releaseYear) : version.isEmpty() ? "—" : version, data.info.categoryLabel(),data.web?"需要联网":data.packageSizeText()};
            for (int i = 0; i < (tv || images.count(id) == 0 ? fields : 0); i++) {
                ui.text(c, labels[i], m + col * i, g.metaY, tv ? 18 : 12, HostPaint.MUTED, false, col - 16);
                ui.text(c, values[i], m + col * i, g.metaY + (tv ? 30 : 22), tv ? 23 : 15, HostPaint.WHITE, false, col - 16);
            }
            if(tv&&images.count(id)>0)ui.text(c,"应用截图",m,g.galleryY-16,18,HostPaint.MUTED,false,200);
            for (int i = 0; i < images.count(id); i++) {
                Box b = g.boxes.get(DetailPresentation.GALLERY + i); if (b == null) continue;
                ui.fill(c, b.x, b.y, b.w, b.h, 12, HostPaint.PANEL);
                Bitmap thumb = images.image(id, data.currentVersion, i, false);
                if (thumb != null) images.bitmap(c, thumb, b);

                if (showFocus && selected == DetailPresentation.GALLERY + i) ui.ring(c, b, tv ? 3 : 2);
            }
        } else {
            ui.fill(c, 0, 0, w, h, 0, 0xe5101820);
            ui.button(c, g.boxes.get(DetailPage.CELL_CLOSE), "‹", false, showFocus && selected == DetailPage.CELL_CLOSE, tv);
            ui.text(c, "更多操作 · 返回关闭", m + 64, tv ? 70 : 42, tv ? 28 : 20, HostPaint.WHITE, true, w - 2*m - 64);
            for (int action : data.actions(true))
                ui.button(c, g.boxes.get(action), data.label(action, favorite), action == DetailPage.CELL_PRIMARY, showFocus && selected == action, tv);
        }
    }
}
