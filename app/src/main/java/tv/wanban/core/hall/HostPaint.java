package tv.wanban.core.hall;

import android.graphics.*;
import java.util.*;
import tv.wanban.core.ui.Theme;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.core.hall.HostLayout.Box;

/** Small drawing primitives used by migrated host surfaces. */
final class HostPaint {
    static final int WHITE = 0xfff5f8fc, MUTED = 0xffc3cdda, PANEL = 0xff303e4e;
    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    void text(Canvas c, String s, float x, float y, float size, int color, boolean bold, float max) {
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setTextAlign(Paint.Align.LEFT);
        p.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        p.setTextSize(size); p.setColor(color);
        c.drawText(fit(s, max), x, y, p);
    }
    String fit(String s, float max) {
        if (s == null) return "";
        if (p.measureText(s) <= max) return s;
        int n = p.breakText(s, true, Math.max(1, max - p.measureText("…")), null);
        if (n > 0 && Character.isHighSurrogate(s.charAt(n - 1))) n--;
        return s.substring(0, n) + "…";
    }
    List<String> lines(String body, float width, float size) {
        p.setTextSize(size); p.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        ArrayList<String> out = new ArrayList<>();
        for (String paragraph : body.split("\n", -1)) {
            if (paragraph.isEmpty()) out.add("");
            String rest = paragraph;
            while (!rest.isEmpty()) {
                int n = p.breakText(rest, true, Math.max(1, width), null);
                n = Math.max(1, n);
                if (n < rest.length() && Character.isHighSurrogate(rest.charAt(n - 1))) n = Math.max(2, n - 1);
                out.add(rest.substring(0, n)); rest = rest.substring(n);
            }
        }
        return out;
    }
    void fill(Canvas c, float x, float y, float w, float h, float r, int color) {
        p.setShader(null); p.setStyle(Paint.Style.FILL); p.setColor(color);
        c.drawRoundRect(x, y, x + w, y + h, r, r, p);
    }
    void button(Canvas c, Box b, String label, boolean primary, boolean focus, boolean tv) {
        float radius = tv ? 16 : 12;
        fill(c, b.x, b.y, b.w, b.h, radius, primary ? WHITE : focus ? UiTokens.tintSurface(PANEL, .14f) : PANEL);
        p.setTextSize(tv ? 22 : 15); p.setTypeface(Typeface.create("sans-serif", primary ? Typeface.BOLD : Typeface.NORMAL));
        String s = fit(label, b.w - 20);
        text(c, s, b.cx() - p.measureText(s) / 2, b.cy() + (tv ? 8 : 5), tv ? 22 : 15, primary ? 0xff172331 : WHITE, primary, b.w - 12);
        if (focus) ring(c, b, tv ? 3 : 2, radius);
    }
    void ring(Canvas c, Box b, float stroke) {
        ring(c, b, stroke, 12);
    }
    void ring(Canvas c, Box b, float stroke, float radius) {
        p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setColor(WHITE); p.setStrokeWidth(stroke);
        c.drawRoundRect(b.x - 4, b.y - 4, b.x + b.w + 4, b.y + b.h + 4, radius + 4, radius + 4, p);
        p.setStyle(Paint.Style.FILL);
    }
    static int background(Theme theme) {
        return theme == Theme.GREEN ? 0xff1e3936 : theme == Theme.PINK ? 0xff3a2936
                : theme == Theme.BLUE ? 0xff232f50 : 0xff222b38;
    }
    void background(Canvas c, float w, float h, Theme theme) {
        p.setShader(new LinearGradient(0, 0, 0, h, background(theme), 0xff0f141b, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p); p.setShader(null);
    }
}
