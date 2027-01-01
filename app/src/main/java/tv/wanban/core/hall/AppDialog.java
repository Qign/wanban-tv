package tv.wanban.core.hall;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import java.util.ArrayList;
import tv.wanban.core.input.FocusModel;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.sdk.AppCallback;

/** Host-owned message, confirmation and scrollable choice components. */
public final class AppDialog implements FocusModel {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Runnable changed;
    private final ArrayList<String> lines = new ArrayList<>();
    private String owner = "", title = "";
    private String[] options = new String[0];
    private int kind, selected, first;
    private boolean visible;
    private AppCallback<Integer> callback;
    private static final int ROWS = 7;

    public AppDialog(Runnable changed) { this.changed = changed; }
    public boolean visible() { return visible; }
    public String owner() { return owner; }
    public boolean open(String owner, int kind, String title, String message, String[] options,
                        int selected, AppCallback<Integer> callback) {
        if (visible) return false;
        this.owner = owner; this.kind = kind; this.title = title;
        this.options = options == null ? new String[0] : options.clone();
        this.callback = callback; this.visible = true; this.first = 0;
        this.selected = kind == 2 ? Math.max(0, Math.min(this.options.length - 1, selected)) : 0;
        lines.clear();
        paint.setTextSize(24); paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        for (String paragraph : message.split("\n", -1)) {
            String rest = paragraph;
            if (rest.isEmpty()) lines.add("");
            while (!rest.isEmpty()) {
                int take = paint.breakText(rest, true, 728f, null);
                if (take <= 0) take = Math.min(30, rest.length());
                if (take < rest.length() && Character.isHighSurrogate(rest.charAt(take - 1))) take--;
                if (take == 0) take = Math.min(2, rest.length());
                lines.add(rest.substring(0, take)); rest = rest.substring(take);
            }
        }
        reveal(); changed.run(); return true;
    }
    public void discard(String owner) {
        if (visible && this.owner.equals(owner)) { visible = false; callback = null; changed.run(); }
    }
    private void finish(int result) {
        AppCallback<Integer> current = callback;
        visible = false; callback = null; changed.run();
        if (current != null) current.onResult(result, null);
    }
    @Override public int count() { return kind == 2 ? options.length : kind == 1 ? 2 : 1; }
    @Override public int focus() { return visible ? selected : -1; }
    @Override public void focus(int index) {
        if (index < 0 || index >= count()) return;
        selected = index; reveal(); changed.run();
    }
    private void reveal() {
        if (kind != 2) return;
        if (selected < first) first = selected;
        if (selected >= first + ROWS) first = selected - ROWS + 1;
    }
    @Override public boolean move(int dx, int dy) {
        if (!visible) return false;
        if (kind == 2) {
            int next = Math.max(0, Math.min(count() - 1, selected + dy));
            if (next == selected) return false;
            focus(next); return true;
        }
        if (dx != 0 && kind == 1) {
            int next = Math.max(0, Math.min(1, selected + dx));
            if (next == selected) return false;
            focus(next); return true;
        }
        return dy != 0 && scroll(dy);
    }
    @Override public boolean scroll(float dy) {
        if (dy == 0) return false;
        if (kind == 2) return move(0, dy > 0 ? 1 : -1);
        int next = Math.max(0, Math.min(Math.max(0, lines.size() - ROWS), first + (dy > 0 ? 1 : -1)));
        if (first == next) return false;
        first = next; changed.run(); return true;
    }
    @Override public boolean activate(int index) {
        if (!visible || index < 0 || index >= count()) return false;
        finish(index); return true;
    }
    @Override public boolean back() {
        if (!visible) return false;
        finish(kind == 2 ? -1 : 0); return true;
    }
    @Override public int hit(float x, float y) {
        if (!visible) return -1;
        if (kind == 2 && x >= 270 && x <= 1010 && y >= 204 && y < 498) {
            int index = first + (int) ((y - 204) / 42);
            return index < options.length ? index : -1;
        }
        if (kind != 2 && y >= 542 && y <= 594) {
            if (kind == 0 && x >= 490 && x <= 790) return 0;
            if (kind == 1 && x >= 330 && x <= 610) return 0;
            if (kind == 1 && x >= 670 && x <= 950) return 1;
        }
        return -1;
    }
    public void draw(Canvas canvas) {
        if (!visible) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(UiTokens.alpha(UiTokens.Colors.OVERLAY_SCRIM, 45));
        canvas.drawRect(0, 0, 1280, 720, paint);
        paint.setColor(UiTokens.Colors.BG_SURFACE);
        canvas.drawRoundRect(230, 120, 1050, 620, 18, 18, paint);
        text(canvas, fit(title, 592), 270, 174, 30, UiTokens.Colors.TEXT_PRIMARY);
        if (kind == 2) {
            for (int row = 0; row < ROWS && first + row < options.length; row++) {
                int index = first + row;
                float top = 204 + row * 42;
                if (index == selected) {
                    paint.setColor(UiTokens.Colors.BG_FOCUS);
                    canvas.drawRoundRect(266, top, 1014, top + 40, 8, 8, paint);
                    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2);
                    paint.setColor(UiTokens.Colors.BRAND_PRIMARY);
                    canvas.drawRoundRect(266, top, 1014, top + 40, 8, 8, paint);
                    paint.setStyle(Paint.Style.FILL);
                }
                text(canvas, fit(options[index], 700), 282, top + 29, 24, UiTokens.Colors.TEXT_PRIMARY);
            }
            text(canvas, (selected + 1) + " / " + options.length + "    方向键选择 · 确认 · 返回取消",
                    270, 572, 20, UiTokens.Colors.TEXT_MUTED);
        } else {
            for (int row = 0; row < ROWS && first + row < lines.size(); row++)
                text(canvas, lines.get(first + row), 270, 230 + row * 40, 24, UiTokens.Colors.TEXT_SECONDARY);
            if (lines.size() > ROWS)
                text(canvas, "↑↓ 滚动  " + (first + 1) + "/" + (lines.size() - ROWS + 1), 270, 518, 18, UiTokens.Colors.TEXT_MUTED);
            if (kind == 0) button(canvas, "知道了", 490, 790, selected == 0);
            else { button(canvas, "取消", 330, 610, selected == 0); button(canvas, "确定", 670, 950, selected == 1); }
        }
    }
    private void button(Canvas c, String label, float left, float right, boolean focused) {
        paint.setColor(focused ? UiTokens.Colors.BG_FOCUS : UiTokens.Colors.BG_ELEVATED);
        c.drawRoundRect(left, 542, right, 594, 10, 10, paint);
        if (focused) {
            paint.setColor(UiTokens.Colors.BRAND_PRIMARY); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2);
            c.drawRoundRect(left, 542, right, 594, 10, 10, paint); paint.setStyle(Paint.Style.FILL);
        }
        paint.setTextSize(24);
        text(c, label, (left + right - paint.measureText(label)) / 2, 578, 24, UiTokens.Colors.TEXT_PRIMARY);
    }
    private String fit(String value, float width) {
        paint.setTextSize(24);
        if (paint.measureText(value) <= width) return value;
        int count = paint.breakText(value, true, width - 24, null);
        return value.substring(0, Math.max(0, count)) + "…";
    }
    private void text(Canvas c, String text, float x, float y, float size, int color) {
        paint.setTextSize(size); paint.setColor(color); c.drawText(text, x, y, paint);
    }
}
