package tv.wanban.service.pad;

import static tv.wanban.core.ui.UiTokens.*;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.ui.UiTokens;

/**
 * v0.3.0.1: TV 端「手机当手柄」扫码浮层。
 *
 * <p>版式对齐设计稿 {@code G · 组件与浮层 v4 / Frame - TV扫码接入手柄弹窗}：
 * 标题 + 左侧二维码 180×180 + 右侧三步指引 + 底部提示。
 * 扫码握手成功后浮层原地切成「已连接 · 1P · 设备名」，不另开新弹窗。
 *
 * <p>v0.3.0.5 语义收口：这是纯展示层。
 * <ul>
 *   <li>浮层只负责画二维码与状态，不提供任何操作入口——0.3.0.4 那个「断开手柄」按钮
 *       连同方向键聚焦、OK 确认断开一并删除；开关在设置页，断开整条链路走设置页开关；</li>
 *   <li>二维码不按时间过期：同一 URL 的矩阵只编码一次并缓存，稳定态既不重编码也不重新布局。</li>
 * </ul>
 *
 * <p>本类只负责画与命中判定，不管输入与网络：二维码内容由 {@link PhonePadServer#url()} 给，
 * 状态文案由 {@link PhonePadLink} 给，按键/触摸路由在 {@link ArcadeView}。
 */
public final class PhonePadDialog {

    private static final float CARD_X = 170f;
    private static final float CARD_Y = 118f;
    private static final float CARD_W = 940f;
    private static final float CARD_H = 468f;
    private static final float QR_SIZE = 180f;

    private static final int WHITE = 0xFFFFFFFF;
    private static final int QUIET = 4;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public boolean visible;
    /** v0.3.0.2：后台还在准备二维码，先画「正在准备二维码」占位。 */
    private boolean preparing;
    private String url = "";
    private QrCode code;
    private final tv.wanban.core.ui.CompanionSurface companion=new tv.wanban.core.ui.CompanionSurface();
    public boolean hitBack(float x,float y){return companion.layout!=null&&companion.layout.back.hit(x,y);}
    public void drawAdaptive(Canvas c,PhonePadServer server,long now,float width,float height,boolean television){
        if(!visible)return;
        PhonePadLink link=server==null?null:server.link();
        String error=server==null?"连接服务不可用":server.error();
        boolean connected=link!=null&&link.connected();
        companion.begin("phone-pad",width,height,television,true);
        companion.row(-1,connected?"已连接 · 手机网页手柄":"手机与电视连接同一局域网","");
        companion.row(-1,connected?"手机横屏后即可操作":"扫描左侧动态二维码","");
        companion.row(-1,"返回可隐藏连接页","服务与已建立的连接保持");
        if(!error.isEmpty())companion.row(-1,error,"可返回设置后重试");
        companion.draw(c,"手机网页手柄",connected?link.shortStatus(now):error.isEmpty()?hasCode()?"等待连接":"正在准备二维码":error,-2,false);
        tv.wanban.core.ui.CompanionLayout l=companion.layout;
        float size=Math.min(l.leftWidth,Math.min(l.bottom-l.top,television?230:180));
        companion.qr(c,connected?null:code,connected?"已连接":error.isEmpty()?"正在准备…":"连接不可用",l.margin,l.top,size);
    }

    public boolean visible() { return visible; }

    public void open() {
        visible = true;
    }

    public void close() {
        visible = false;
    }

    /**
     * v0.3.0.2：二维码矩阵已经在后台线程编好（{@link QrCode#encode(String)} 含 8 个掩码试算，
     * 属于纯 CPU 重活），这里只做一次赋值，UI 线程不再承担任何编码开销。
     *
     * <p>v0.3.0.4：同一个 URL 且已有矩阵时直接返回，稳定态不会重复编码。
     */
    public void setCode(String next, QrCode matrix) {
        String value = next == null ? "" : next;
        if (!value.isEmpty() && value.equals(url) && code != null) {
            preparing = false;
            return;
        }
        url = value;
        code = value.isEmpty() ? null : matrix;
        preparing = false;
    }

    /** 打开浮层先给占位：服务启动 / IP 探测 / token 发放都还在后台跑。 */
    public void setPreparing() {
        url = "";
        code = null;
        preparing = true;
    }

    void clear() {
        url = "";
        code = null;
        preparing = false;
    }

    boolean preparing() { return preparing; }

    /** 已缓存的二维码内容；用于判重，避免同一 URL 反复编码。 */
    public String cachedUrl() { return url; }

    /** 是否已有可画、可复用的二维码矩阵。 */
    public boolean hasCode() { return code != null; }

    /**
     * @param server 服务实例，取连接状态与地址；可为 null（服务起不来时只显示错误）
     * @param now    SystemClock.uptimeMillis()
     */
    public void draw(Canvas c, PhonePadServer server, long now) {
        if (!visible) return;
        PhonePadLink link = server == null ? null : server.link();
        boolean connected = link != null && link.connected();
        String error = server == null ? "" : server.error();
        /* v0.3.0.2：还没拿到矩阵就等于还在准备；准备期间只显示占位。 */
        boolean pending = !connected && code == null && error.isEmpty();
        String status = pending ? "正在准备" : (link == null ? "未连接" : link.shortStatus(now));

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(SCRIM);
        c.drawRect(0f, 0f, 1280f, 720f, paint);

        paint.setColor(connected ? PAD_FOCUS_SURFACE : SURFACE);
        c.drawRoundRect(CARD_X, CARD_Y, CARD_X + CARD_W, CARD_Y + CARD_H,
                RADIUS_SHEET, RADIUS_SHEET, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(FOCUS_STROKE);
        paint.setColor(connected ? PAD_SUCCESS : PAD_PRIMARY);
        c.drawRoundRect(CARD_X + 2, CARD_Y + 2, CARD_X + CARD_W - 2, CARD_Y + CARD_H - 2,
                RADIUS_SHEET, RADIUS_SHEET, paint);
        paint.setStyle(Paint.Style.FILL);

        String title = connected ? "手机手柄已连接" : "手机当手柄";
        text(c, title, CARD_X + 40, CARD_Y + 58, 34f, TEXT_PRIMARY, true);
        text(c, connected ? "手机横屏即可操作这一局游戏" : "手机扫一下，横屏就变手柄",
                CARD_X + 40, CARD_Y + 92, 18f, TEXT_SECONDARY, false);

        float boxLeft = CARD_X + 40;
        float boxTop = CARD_Y + 118;
        if (connected) {
            drawConnectedBox(c, boxLeft, boxTop);
        } else {
            drawQrBox(c, boxLeft, boxTop, error, pending);
        }

        float column = boxLeft + QR_SIZE + 112f;
        if (connected) {
            drawConnectedSteps(c, column, boxTop, link, now);
        } else {
            drawSteps(c, column, boxTop, pending);
        }

        /* 状态行：左下角对二维码区域。v0.3.0.4 取消「即将过期」变色。 */
        text(c, "状态 · " + status, boxLeft, CARD_Y + 372, 18f,
                connected ? PAD_SUCCESS : TEXT_SECONDARY, true);
        if (!error.isEmpty()) {
            text(c, error, boxLeft, CARD_Y + 400, 16f, ERROR, false);
        }

        /* v0.3.0.5：浮层只展示，不再承担操作。关闭服务/断开的唯一入口是设置页开关。 */
        text(c, "返回键隐藏浮层 · 需要断开时去设置页关闭「手机手柄」", CARD_X + CARD_W / 2f - 110f,
                CARD_Y + CARD_H - 22, 16f, TEXT_MUTED, false);
    }

    /** 触点是否落在二维码方块上（已取消过期刷新，仅保留几何判定给自检用）。 */
    boolean inQrArea(float x, float y) {
        float left = CARD_X + 40f - 14f;
        float top = CARD_Y + 118f - 14f;
        return x >= left && x <= left + QR_SIZE + 28f && y >= top && y <= top + QR_SIZE + 28f;
    }

    private void drawQrBox(Canvas c, float left, float top, String error, boolean pending) {
        boolean ready = code != null;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ready ? WHITE : SURFACE_ELEVATED);
        c.drawRoundRect(left - 14, top - 14, left + QR_SIZE + 14, top + QR_SIZE + 14, 14f, 14f, paint);

        if (!ready) {
            if (pending) {
                /* 占位优先：先进浮层就能看到反馈，后台准备结果到了再换成二维码。 */
                textCenter(c, "正在准备二维码", left + QR_SIZE / 2f, top + QR_SIZE / 2f - 4, 17f,
                        TEXT_PRIMARY, true);
                textCenter(c, "正在探测局域网地址…", left + QR_SIZE / 2f, top + QR_SIZE / 2f + 24, 14f,
                        TEXT_MUTED, false);
                return;
            }
            String hint = error.isEmpty() ? "二维码未就绪" : "二维码不可用";
            textCenter(c, hint, left + QR_SIZE / 2f, top + QR_SIZE / 2f + 6, 16f,
                    error.isEmpty() ? TEXT_MUTED : ERROR, false);
            return;
        }
        int n = code.size();
        float cell = QR_SIZE / (n + QUIET * 2f);
        paint.setColor(0xFF0A0C11);
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (!code.get(x, y)) continue;
                float x0 = left + (QUIET + x) * cell;
                float y0 = top + (QUIET + y) * cell;
                c.drawRect(x0, y0, x0 + cell + 0.4f, y0 + cell + 0.4f, paint);
            }
        }
    }

    private void drawConnectedBox(Canvas c, float left, float top) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor((PAD_SUCCESS & 0x00FFFFFF) | 0x22000000);
        c.drawRoundRect(left - 14, top - 14, left + QR_SIZE + 14, top + QR_SIZE + 14, 14f, 14f, paint);

        float cx = left + QR_SIZE / 2f, cy = top + QR_SIZE / 2f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(6f);
        paint.setColor(PAD_SUCCESS);
        c.drawCircle(cx, cy - 14, 34f, paint);
        c.drawLine(cx - 15, cy - 14, cx - 3, cy - 1, paint);
        c.drawLine(cx - 3, cy - 1, cx + 16, cy - 28, paint);
        paint.setStyle(Paint.Style.FILL);
        textCenter(c, "已接入", cx, cy + 58, 18f, PAD_SUCCESS, true);
    }

    private void drawSteps(Canvas c, float left, float top, boolean pending) {
        String[] steps = {
                "手机与电视连同一个 Wi-Fi",
                "用手机相机 / 微信扫左侧二维码",
                "手机横屏，立刻变成这一局的手柄"
        };
        float y = top + 16f;
        for (int i = 0; i < steps.length; i++) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((PAD_PRIMARY & 0x00FFFFFF) | 0x2A000000);
            c.drawCircle(left + 14f, y - 6f, 14f, paint);
            textCenter(c, String.valueOf(i + 1), left + 14f, y, 16f, PAD_PRIMARY, true);
            text(c, steps[i], left + 42f, y, 18f, TEXT_PRIMARY, false);
            y += 46f;
        }
        if (pending) {
            text(c, "正在准备二维码，请稍候…", left, y + 10f, 16f, TEXT_SECONDARY, true);
        } else {
            /* v0.3.0.4：不写过期与倒计时，只说明「扫一次就够」。 */
            text(c, "二维码在同一 Wi-Fi 下长期有效，不用重复扫", left, y + 10f, 16f, TEXT_SECONDARY, false);
        }
        /* v0.3.0.5：抢占式配对——一台电视同时只认一台手机，新手机扫码会接管旧连接。 */
        text(c, "同一时间只接 1 台手机，新手机扫码会接管旧连接", left, y + 38f, 16f, TEXT_MUTED, false);
    }

    private void drawConnectedSteps(Canvas c, float left, float top, PhonePadLink link, long now) {
        text(c, link == null ? "已连接 · 1P" : link.statusText(now), left, top + 22f, 20f, PAD_SUCCESS, true);
        String[] lines = {
                "手感与实体手柄一致：A / B / X / Y、肩键、方向键、左摇杆",
                "手机可直接退出页面；断开时游戏不暂停，继续用原输入设备",
                "要断开这台手机，回到设置页把「手机手柄」关掉即可"
        };
        float y = top + 62f;
        for (String line : lines) {
            paint.setColor(TEXT_MUTED);
            paint.setStyle(Paint.Style.FILL);
            c.drawCircle(left + 4f, y - 6f, 3.5f, paint);
            text(c, line, left + 16f, y, 17f, TEXT_SECONDARY, false);
            y += 40f;
        }
    }

    private void text(Canvas c, String s, float x, float y, float size, int color, boolean bold) {
        textPaint.setColor(color);
        textPaint.setTextSize(size);
        textPaint.setTypeface(bold
                ? Typeface.create("sans-serif", Typeface.BOLD)
                : Typeface.create("sans-serif", Typeface.NORMAL));
        c.drawText(s, x, y, textPaint);
    }

    private void textCenter(Canvas c, String s, float centerX, float baseline, float size,
                            int color, boolean bold) {
        textPaint.setColor(color);
        textPaint.setTextSize(size);
        textPaint.setTypeface(bold
                ? Typeface.create("sans-serif", Typeface.BOLD)
                : Typeface.create("sans-serif", Typeface.NORMAL));
        c.drawText(s, centerX - textPaint.measureText(s) / 2f, baseline, textPaint);
    }
}
