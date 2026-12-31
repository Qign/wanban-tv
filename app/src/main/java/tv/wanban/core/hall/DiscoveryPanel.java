package tv.wanban.core.hall;

import android.graphics.Canvas;
import android.graphics.Paint;
import tv.wanban.core.input.FocusModel;
import tv.wanban.core.ui.UiTokens;

/** One modal focus surface for input filters, installed content and phone pairing. */
public final class DiscoveryPanel implements FocusModel {
    public interface Host { void choose(int item); void dismiss(); void changed(); }
    public static final int MANAGE = 6, UPDATES = 7, CONNECT = 8;
    private static final float S = UiTokens.BOARD_TO_DESIGN;
    private static final float LEFT = 440f * S, TOP = 80f * S, WIDTH = 1040f * S;
    private static final float ROW_TOP = 208f * S, ROW_H = 80f * S, INSET = 32f * S;
    private final Host host;
    private boolean visible, managing;
    private int selected, filter, installed, updates;
    private String devices = "";
    private Paint paint;
    public DiscoveryPanel(Host host) { this.host = host; }
    public boolean visible() { return visible; }
    public void open(int filter, boolean managing, int installed, int updates, String devices) {
        this.filter = DiscoveryFilter.normalize(filter); this.managing = managing;
        this.installed = installed; this.updates = updates; this.devices = devices;
        selected = this.filter; visible = true;
    }
    public void close() { visible = false; }
    @Override public int count() { return 9; }
    @Override public int focus() { return selected; }
    @Override public void focus(int index) {
        if (index < 0 || index >= count()) return;
        selected = index; host.changed();
    }
    @Override public boolean move(int dx, int dy) {
        int before = selected;
        if (dy != 0) selected = Math.max(0, Math.min(count() - 1, selected + dy));
        if (selected != before) host.changed();
        return selected != before;
    }
    @Override public boolean activate(int index) {
        if (!visible || index < 0 || index >= count()) return false;
        host.choose(index); return true;
    }
    @Override public boolean back() { host.dismiss(); return true; }
    @Override public boolean scroll(float dy) { return move(0, dy > 0 ? 1 : dy < 0 ? -1 : 0); }
    @Override public int hit(float x, float y) {
        if (!visible || x < LEFT + INSET || x > LEFT + WIDTH - INSET || y < ROW_TOP) return -1;
        int row = (int) ((y - ROW_TOP) / ROW_H);
        return row < count() ? row : -1;
    }
    public String label(int index) {
        if (index < DiscoveryFilter.LABELS.length) return (index == filter ? "●  " : "    ") + DiscoveryFilter.LABELS[index];
        if (index == MANAGE) return managing ? "返回我的应用" : "管理已安装 · " + installed;
        if (index == UPDATES) return "查看可更新 · " + updates;
        return "连接手机手柄";
    }
    public void draw(Canvas canvas) {
        if (!visible) return;
        if (paint == null) paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.FILL); paint.setColor(UiTokens.SCRIM);
        canvas.drawRect(0, 0, 1280, 720, paint);
        paint.setColor(UiTokens.Colors.BG_ELEVATED);
        canvas.drawRoundRect(LEFT, TOP, LEFT + WIDTH, 1000f * S, UiTokens.Shape.SHEET, UiTokens.Shape.SHEET, paint);
        text(canvas, "筛选与管理", LEFT + INSET, 112f * S, UiTokens.Type.TV_HEADLINE_M, UiTokens.Colors.TEXT_PRIMARY);
        text(canvas, devices, LEFT + INSET, 172f * S, UiTokens.Type.TV_BODY_S, UiTokens.Colors.TEXT_SECONDARY);
        for (int i = 0; i < count(); i++) {
            float y = ROW_TOP + i * ROW_H;
            if (i == selected) {
                paint.setColor(UiTokens.Colors.BG_FOCUS);
                canvas.drawRoundRect(LEFT + INSET, y + 4f * S, LEFT + WIDTH - INSET, y + ROW_H - 4f * S,
                        UiTokens.Shape.CARD, UiTokens.Shape.CARD, paint);
                paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(UiTokens.FOCUS_STROKE); paint.setColor(UiTokens.PRIMARY);
                canvas.drawRoundRect(LEFT + INSET - UiTokens.FOCUS_STROKE / 2f, y + 4f * S - UiTokens.FOCUS_STROKE / 2f,
                        LEFT + WIDTH - INSET + UiTokens.FOCUS_STROKE / 2f, y + ROW_H - 4f * S + UiTokens.FOCUS_STROKE / 2f,
                        UiTokens.Shape.CARD, UiTokens.Shape.CARD, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            UiTokens.TypeToken type = UiTokens.Type.TV_BODY_M;
            text(canvas, label(i), LEFT + INSET + 24f * S, y + (ROW_H - type.lineHeight()) / 2f,
                    type, i == selected ? UiTokens.Colors.TEXT_PRIMARY : UiTokens.Colors.TEXT_SECONDARY);
        }
        text(canvas, "↑ ↓ 选择 · 确认应用 · 返回关闭", LEFT + INSET, 952f * S, UiTokens.Type.TV_BODY_S, UiTokens.Colors.TEXT_MUTED);
    }
    private void text(Canvas canvas, String value, float x, float top, UiTokens.TypeToken type, int color) {
        paint.setColor(color); paint.setTypeface(type.typeface()); paint.setTextSize(type.size());
        canvas.drawText(value, x, type.baseline(top), paint);
    }
}
