package tv.wanban.core.hall;

import android.graphics.Canvas;
import java.util.*;
import tv.wanban.core.input.FocusModel;
import tv.wanban.core.hall.HostLayout.Box;

/** Shared full-window help reader. Its modal lifetime never resumes the underlying game. */
final class ContentReader implements FocusModel {
    private final Runnable changed;
    private final HostPaint ui = new HostPaint();
    private boolean visible, tv;
    private String title = "", subtitle = "", body = "", device = "遥控器";
    private List<ContentHelp.Row> keys = Collections.emptyList();
    private List<String> lines = Collections.emptyList(), keyLines = Collections.emptyList();
    private float width = 1280, height = 720, margin, top, bottom, step, bodyX, bodyW;
    private int first, keyFirst, capacity;
    private boolean keyFocus;
    ContentReader(Runnable changed) { this.changed = changed; }
    boolean visible() { return visible; }
    void open(String title, String subtitle, String body, List<ContentHelp.Row> rows, String device) {
        this.title = title; this.subtitle = subtitle; this.body = body; keys = rows; this.device = device;
        visible = true; first = keyFirst = 0; keyFocus = body.isEmpty(); reflow(); changed.run();
    }
    void layout(float w, float h, boolean television) {
        if (w == width && h == height && tv == television) return;
        width = w; height = h; tv = television; reflow();
    }
    private void reflow() {
        margin = tv ? 74 : 28; top = tv ? 184 : 102; bottom = height - (tv ? 76 : 56);
        step = tv ? 42 : 32; capacity = Math.max(1, (int)((bottom - top) / step));
        boolean dual = !keys.isEmpty() && !body.isEmpty();
        bodyX = dual ? width * .4f : margin; bodyW = width - margin - bodyX;
        lines = ui.lines(body, bodyW - 18, tv ? 23 : 16);
        ArrayList<String> table = new ArrayList<>();
        for (ContentHelp.Row row : keys) {
            float span = (dual ? width * .34f : width - 2 * margin) - (tv ? 130 : 82);
            List<String> wrapped = ui.lines(row.label, span, tv ? 21 : 15);
            for (int i = 0; i < wrapped.size(); i++) table.add((i == 0 ? row.key : "") + "\t" + wrapped.get(i));
        }
        keyLines = table; clamp();
    }
    private void clamp() { first = Math.min(first, limit()); keyFirst = Math.min(keyFirst, keyLimit()); }
    int first() { return first; }
    int limit() { return Math.max(0, lines.size() - capacity); }
    int keyLimit() { return Math.max(0, keyLines.size() - capacity); }
    @Override public int count() { return 1; }
    @Override public int focus() { return visible ? 0 : -1; }
    @Override public void focus(int index) { }
    @Override public boolean activate(int index) { return back(); }
    @Override public boolean back() { if (!visible) return false; visible = false; changed.run(); return true; }
    @Override public boolean move(int dx, int dy) {
        if (dx != 0 && !keys.isEmpty() && !body.isEmpty()) { keyFocus = dx < 0; changed.run(); return true; }
        return scroll(dy);
    }
    @Override public boolean scroll(float dy) {
        if (dy == 0) return false;
        int old = keyFocus ? keyFirst : first, max = keyFocus ? keyLimit() : limit();
        int next = Math.max(0, Math.min(max, old + (dy > 0 ? 1 : -1)));
        if (keyFocus) keyFirst = next; else first = next;
        if (old != next) changed.run(); return old != next;
    }
    void scrollAt(float x, float dy) { keyFocus = !keys.isEmpty() && (body.isEmpty() || x < bodyX - 12); scroll(dy); }
    @Override public int hit(float x, float y) { return closeBox().hit(x,y)?0:-1; }
    private Box closeBox(){return new Box(margin,tv?44:8,48,48);}
    void draw(Canvas c) {
        if (!visible) return; ui.fill(c, 0, 0, width, height, 0, 0xff172330);
        ui.text(c, title, margin+64, tv ? 78 : 39, tv ? 29.333f : 24, HostPaint.WHITE, true, width - 2 * margin);
        ui.text(c, subtitle, margin, tv ? 124 : 69, tv ? 23 : 14, 0xffe1c58f, false, width - 2 * margin);
        ui.fill(c, margin, top - (tv ? 36 : 26), width - 2 * margin, 1, 0, 0xff3a4b5b);
        if (!keys.isEmpty()) {
            float keyX = margin, span = body.isEmpty() ? width - 2 * margin : bodyX - margin - (tv ? 40 : 20);
            ui.text(c, device + (keyFocus ? " · ↑↓" : ""), keyX, top - 2, tv ? 23 : 16, HostPaint.WHITE, true, span);
            for (int i = 0; i < capacity && keyFirst + i < keyLines.size(); i++) {
                String[] row = keyLines.get(keyFirst + i).split("\t", -1);
                float y = top + (i + 1) * step;
                if(!row[0].isEmpty())ui.fill(c,keyX,y-(tv?27:21),tv?118:74,tv?36:28,8,0xff34495a);
                ui.text(c, row[0], keyX+8, y, tv ? 20 : 14, 0xffd6e6ef, true, tv ? 102 : 60);
                ui.text(c, row[1], keyX + (tv ? 130 : 82), y, tv ? 21 : 15, HostPaint.WHITE, false, span - (tv ? 130 : 82));
            }
            if (!body.isEmpty()) ui.fill(c, bodyX - (tv ? 35 : 15), top, 1, bottom - top, 0, 0xff3a4b5b);
        }
        if (!body.isEmpty()) {
            for (int i = 0; i < capacity && first + i < lines.size(); i++) {
                String line=lines.get(first+i);boolean heading=line.matches("^#{1,3} .*");
                ui.text(c,heading?line.replaceFirst("^#{1,3} ",""):line,bodyX,top+(i+1)*step,heading?(tv?25:18):(tv?23:16),HostPaint.WHITE,heading,bodyW-18);
            }
            if (limit() > 0) {
                float track = bottom - top, thumb = track * capacity / lines.size();
                ui.fill(c, width - margin + 6, top, tv ? 4 : 2, track, 2, 0xff3a4b5b);
                ui.fill(c, width - margin + 6, top + (track - thumb) * first / limit(), tv ? 4 : 2, thumb, 2, 0xffadc2d4);
            }
        }
        ui.button(c, closeBox(), "‹", false, true, tv);
        ui.text(c, "↑↓ / 滑动阅读" + (!keys.isEmpty() && !body.isEmpty() ? " · ←→切换栏" : ""), margin, height - 18, tv ? 18 : 12, HostPaint.MUTED, false, width - margin * 2 - 150);
    }
}
