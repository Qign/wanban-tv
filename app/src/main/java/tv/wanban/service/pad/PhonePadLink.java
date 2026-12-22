package tv.wanban.service.pad;

import android.view.KeyEvent;

import java.util.Locale;
import tv.wanban.core.input.ArcadeInput;
import tv.wanban.core.input.GamepadInput;

/**
 * v0.3.0.1: 手机手柄的连接状态机 + 语义按键映射。
 *
 * <p>硬性约束：手机手柄必须和实体手柄走同一套协议。所以这里不做任何"手机专属键位"——
 * H5 上报的语义（A/B/X/Y/LB/RB/LT/RT/START/SELECT/DPAD_*）在这里翻译成 Android 手柄键码，
 * 由 {@link GamepadInput#buttonForKeyCode(int)} 再落到 {@link GamepadInput.Button} 枚举上；
 * 摇杆同样只产出 leftX/leftY 两个值。整条链路没有第二套输入协议。
 *
 * <p>本类保持纯 Java（除 KeyEvent 常量），方便单元测试直接驱动状态迁移。
 */
public final class PhonePadLink {

    /** 技术方案第 8.1 条收口：端口固定 8765，避开 80/8080 这类常用端口。 */
    public static final int PORT = 8765;

    /*
     * v0.3.0.4：二维码取消「120 秒过期」。
     * token 与本次服务会话绑定：只要局域网 IP 与端口不变就长期有效，
     * 只有 IP 变化 / 端口被重新占用 / 服务重启才换 token 与地址。
     * 因此这里不再有有效期常量，也不再有「已过期」状态。
     */

    /** 心跳超时 5 秒（技术方案四·连接中断）。 */
    static final long HEARTBEAT_TIMEOUT_MS = 5_000L;

    /** 手机手柄的虚拟设备号，只用于 ArcadeInput.press/release 记账，不参与键位判定。 */
    static final int VIRTUAL_DEVICE = 0x50484E45;

    static final String STATE_IDLE = "未连接";
    static final String STATE_WAITING = "等待扫码";
    static final String STATE_CONNECTED = "已连接";

    private boolean waiting;
    public boolean connected;
    private String token = "";
    private String url = "";
    private String deviceName = "";
    private long lastSeen;
    private String lastReject = "";
    /** v0.3.0.4：token 是否已被用过；用过之后只允许原设备（同 IP）凭原地址重连。 */
    private boolean tokenUsed;
    /** 上一次成功接入的设备 IP，用于判断「原设备重连」还是「别人捡到码」。 */
    private String deviceIp = "";
    /** v0.3.0.5：上一次准入是否顶掉了正在用的旧手机（抢占成功）。 */
    private boolean takeover;

    /** 语义按键 → Android 手柄键码；未知语义返回 0（调用方直接忽略）。 */
    public static int keyCodeOf(String semantic) {
        if (semantic == null) return 0;
        switch (semantic.trim().toUpperCase(Locale.US)) {
            case "A": return KeyEvent.KEYCODE_BUTTON_A;
            case "B": return KeyEvent.KEYCODE_BUTTON_B;
            case "X": return KeyEvent.KEYCODE_BUTTON_X;
            case "Y": return KeyEvent.KEYCODE_BUTTON_Y;
            case "LB": return KeyEvent.KEYCODE_BUTTON_L1;
            case "RB": return KeyEvent.KEYCODE_BUTTON_R1;
            case "LT": return KeyEvent.KEYCODE_BUTTON_L2;
            case "RT": return KeyEvent.KEYCODE_BUTTON_R2;
            case "L3": return KeyEvent.KEYCODE_BUTTON_THUMBL;
            case "R3": return KeyEvent.KEYCODE_BUTTON_THUMBR;
            case "START": return KeyEvent.KEYCODE_BUTTON_START;
            case "SELECT": return KeyEvent.KEYCODE_BUTTON_SELECT;
            case "DPAD_UP": return KeyEvent.KEYCODE_DPAD_UP;
            case "DPAD_DOWN": return KeyEvent.KEYCODE_DPAD_DOWN;
            case "DPAD_LEFT": return KeyEvent.KEYCODE_DPAD_LEFT;
            case "DPAD_RIGHT": return KeyEvent.KEYCODE_DPAD_RIGHT;
            default: return 0;
        }
    }

    /** 键码 → 语义，用于调试与单元测试（与 {@link #keyCodeOf(String)} 互逆）。 */
    static String semanticOf(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_A: return "A";
            case KeyEvent.KEYCODE_BUTTON_B: return "B";
            case KeyEvent.KEYCODE_BUTTON_X: return "X";
            case KeyEvent.KEYCODE_BUTTON_Y: return "Y";
            case KeyEvent.KEYCODE_BUTTON_L1: return "LB";
            case KeyEvent.KEYCODE_BUTTON_R1: return "RB";
            case KeyEvent.KEYCODE_BUTTON_L2: return "LT";
            case KeyEvent.KEYCODE_BUTTON_R2: return "RT";
            case KeyEvent.KEYCODE_BUTTON_THUMBL: return "L3";
            case KeyEvent.KEYCODE_BUTTON_THUMBR: return "R3";
            case KeyEvent.KEYCODE_BUTTON_START: return "START";
            case KeyEvent.KEYCODE_BUTTON_SELECT: return "SELECT";
            case KeyEvent.KEYCODE_DPAD_UP: return "DPAD_UP";
            case KeyEvent.KEYCODE_DPAD_DOWN: return "DPAD_DOWN";
            case KeyEvent.KEYCODE_DPAD_LEFT: return "DPAD_LEFT";
            case KeyEvent.KEYCODE_DPAD_RIGHT: return "DPAD_RIGHT";
            default: return "";
        }
    }

    /** 摇杆归一化：夹到 [-1,1]，并沿用实体手柄同样的死区口径。 */
    static float axis(double value) {
        float v = (float) Math.max(-1d, Math.min(1d, value));
        return Math.abs(v) < 0.15f ? 0f : v;
    }

    public void opened(String url, String token, long now) {
        this.url = url == null ? "" : url;
        this.token = token == null ? "" : token;
        this.waiting = true;
        this.connected = false;
        this.deviceName = "";
        this.lastReject = "";
        this.tokenUsed = false;
        this.deviceIp = "";
    }

    /** 服务真正收摊（App 退出 / 视图销毁 / 显式断开）后的收敛：回到「未连接」。 */
    void closed() {
        waiting = false;
        connected = false;
        deviceName = "";
        token = "";
        url = "";
        tokenUsed = false;
        deviceIp = "";
    }

    /**
     * v0.3.0.4：IP 变化 / 端口重占 / 服务重启后换 token 与地址，浮层不关。
     *
     * <p>同一会话内不再因为时间流逝调用本方法，二维码保持原样。
     */
    void refreshed(String url, String token, long now) {
        this.url = url == null ? "" : url;
        this.token = token == null ? "" : token;
        this.waiting = true;
        this.lastReject = "";
        this.tokenUsed = false;
        this.deviceIp = "";
    }

    /**
     * 握手准入：v0.3.0.5 抢占式配对。
     *
     * <p>开关打开期间二维码长期有效，不再校验有效期。当前已有手机在用、又有新手机
     * 持当前这把码接入时直接顶掉旧连接（{@link #tookOver()} 置真，旧连接由
     * {@link PhonePadServer} 负责补 close 帧说明原因），TV 侧永远只认最后一台。
     *
     * <p>v0.3.0.6 放宽：局域网里不卡太死。同一 IP 视为原设备，token 换了 / 已用过都
     * 直接放行，手机网页关掉再打开仍能凭原地址进来；只有 IP 不同的陌生设备才必须带
     * 当前这把 token，捡到旧码也进不来。
     *
     * @param token      手机带上来的当前会话 token
     * @param clientIp   这条 WebSocket 的对端 IP，用于识别「原设备重连」
     * @param deviceName 设备名，仅用于浮层展示
     * @return true 表示接纳；false 时 {@link #lastReject()} 给出原因，供手机端提示文案。
     */
    public boolean accept(String token, String clientIp, String deviceName, long now) {
        takeover = false;
        if (!waiting) {
            lastReject = "TV 端未打开手机手柄";
            return false;
        }
        String ip = clientIp == null ? "" : clientIp.trim();
        /* v0.3.0.6：同一 IP 就是同一台设备——它手里的地址哪怕 token 已换代也照样放行，
         * 手机网页关掉再打开、断线重连都不用回电视重新扫码。 */
        boolean knownDevice = !ip.isEmpty() && !deviceIp.isEmpty() && ip.equals(deviceIp);
        if (!this.token.isEmpty() && !this.token.equals(token) && !knownDevice) {
            lastReject = "二维码与会话不匹配，请重新扫码";
            return false;
        }
        /* 正在连接时再来一台就是抢占；断开态下同 IP 原设备直接进，别的 IP 必须带当前码。 */
        boolean replaces = connected;
        if (tokenUsed && !replaces && !knownDevice) {
            lastReject = "这枚二维码已经用过，请在电视上重新打开手机手柄";
            return false;
        }
        takeover = replaces;
        connected = true;
        tokenUsed = true;
        deviceIp = ip;
        this.deviceName = deviceName == null || deviceName.isEmpty() ? "手机" : deviceName.trim();
        lastSeen = now;
        lastReject = "";
        return true;
    }

    void touch(long now) { lastSeen = now; }

    /** 心跳超时（拔 Wi-Fi 5 秒内进入断开态）。 */
    public boolean timedOut(long now) {
        return connected && now - lastSeen > HEARTBEAT_TIMEOUT_MS;
    }

    /**
     * 连接中断：回到「等待扫码」，游戏不暂停。
     *
     * <p>v0.3.0.4：token 与地址保持不变，手机页面自动重连即可继续用，
     * 不需要电视上重新扫码（旧实现会在这里换 token，导致必须重扫）。
     */
    public boolean dropped(long now) {
        if (!connected) return false;
        connected = false;
        deviceName = "";
        waiting = true;
        return true;
    }

    /** 上一次准入是否顶掉了已在连接的旧手机（抢占式配对）。 */
    public boolean tookOver() { return takeover; }

    public boolean waiting() { return waiting; }

    public boolean connected() { return connected; }

    public String deviceName() { return deviceName; }

    public String token() { return token; }

    String url() { return url; }

    public String lastReject() { return lastReject; }

    /** 设置页右侧状态：短文案，一行能放下。 */
    public String shortStatus(long now) {
        if (connected) return STATE_CONNECTED + " · 1P";
        if (waiting) return STATE_WAITING;
        return STATE_IDLE;
    }

    /** 扫码浮层标题下的状态：带设备名，扫码成功后必须有明确反馈。 */
    public String statusText(long now) {
        if (connected) {
            return deviceName.isEmpty() ? STATE_CONNECTED + " · 1P" : STATE_CONNECTED + " · 1P · " + deviceName;
        }
        if (!waiting) return STATE_IDLE;
        return STATE_WAITING;
    }
}
