package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.service.pad.PhonePadServer;
import tv.wanban.service.pad.PhonePadLink;
import tv.wanban.service.pad.PhonePadDialog;

/**
 * v0.3.0.3：手机手柄「扫码成功后浮层卡死 + 返回键失效 + H5 不全屏」的回归锁。
 *
 * <p>缺陷现象：
 * 1) 手机扫完码能正常打开 H5，但电视上的浮层一直停在二维码，既不切「已连接」，按返回键也没反应；
 * 2) 手机端断开或拔 Wi-Fi 后浮层不回到等待态；
 * 3) 手机 H5 横屏后不是真全屏，挖孔与系统手势条压住顶部按钮和底部按键。
 *
 * <p>根因与对应修法（本测试逐条钉死）：
 * 1) 连接状态变化只走了「二维码地址投递」一条链，url 没变时没有重绘触发，浮层冻结在二维码；
 *    现在状态回调第一件事就是 postInvalidateOnAnimation()，浮层每帧从不可变状态快照读连接态。
 * 2) 握手与数据帧读取用 setSoTimeout(0)（无限阻塞）时，半开连接会把读线程钉死，断开无法回收；
 *    现在握手 8s、数据帧 1s，超时后按心跳判定断线并回等待态。
 * 3) start / stop / refreshToken 曾在整方法 synchronized 里做 bind、IP 探测 join、socket close，
 *    读状态的线程要跟着排队；现在锁只覆盖字段更新，阻塞 IO 全部移到锁外。
 * 4) 返回键原来只在 ACTION_UP 关闭浮层，遥控器/系统手势只补发 up 或吞掉 up 时表现为「返回没反应」；
 *    现在按下即关，且 onKeyUp 不再无条件吞事件。
 * 5) H5 用全屏 API + viewport-fit=cover + env(safe-area-inset-*) 做留白，禁滚动禁缩放。
 *
 * <p>纯逻辑 + 反射 + 源码语义断言，不依赖 Android 运行时。
 */
public class V0303PhonePadLiveStateTest {

    private static final String SRC = "src/main/java/tv/wanban/arcade/";
    private static final String ARCADE_VIEW = "src/main/java/tv/wanban/core/hall/ArcadeView.java";
    private static final String PHONE_PAD_SERVER = "src/main/java/tv/wanban/service/pad/PhonePadServer.java";
    private static final String PHONE_PAD_DIALOG = "src/main/java/tv/wanban/service/pad/PhonePadDialog.java";
    private static final String HANDHELD = "src/main/assets/www/handheld.html";
    private static final String GRADLE = "build.gradle.kts";

    private static String read(String path) {
        for (String base : new String[] {"", "app/"}) {
            File f = new File(base + path);
            if (f.exists()) {
                try {
                    return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        throw new IllegalStateException("找不到源文件：" + path);
    }

    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue("源码里找不到方法：" + signature, start >= 0);
        int open = source.indexOf('{', start);
        int depth = 0;
        for (int i = open; i < source.length(); i++) {
            char ch = source.charAt(i);
            if (ch == '{') depth++;
            else if (ch == '}') {
                depth--;
                if (depth == 0) return source.substring(open, i + 1);
            }
        }
        throw new IllegalStateException("方法没有闭合：" + signature);
    }

    /** 判断某段代码是否落在 synchronized (this) 的临界区里。 */
    private static boolean insideLock(String body, String needle) {
        int target = body.indexOf(needle);
        assertTrue("源码里找不到：" + needle, target >= 0);
        int from = 0;
        while (from < body.length()) {
            int head = body.indexOf("synchronized (this) {", from);
            if (head < 0) return false;
            int open = body.indexOf('{', head);
            int depth = 0;
            int close = -1;
            for (int i = open; i < body.length(); i++) {
                char ch = body.charAt(i);
                if (ch == '{') depth++;
                else if (ch == '}') {
                    depth--;
                    if (depth == 0) {
                        close = i;
                        break;
                    }
                }
            }
            if (close < 0) return false;
            if (target > open && target < close) return true;
            from = close;
        }
        return false;
    }

    private static Method method(String name) {
        try {
            Method m = PhonePadServer.class.getDeclaredMethod(name);
            assertNotNull("缺少方法：" + name, m);
            return m;
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("缺少方法：" + name, e);
        }
    }

    /* ---------------- 一、socket 读取必须带超时 ---------------- */

    @Test public void socketReadsAreBounded() {
        String src = read(PHONE_PAD_SERVER);
        assertFalse("setSoTimeout(0) 等于无限阻塞，半开连接会把读线程钉死", src.contains("setSoTimeout(0);"));
        assertTrue("握手读取要带超时常量", src.contains("HANDSHAKE_TIMEOUT_MS"));
        assertTrue("数据帧读取要带超时常量", src.contains("WS_READ_TIMEOUT_MS"));
        assertTrue("握手阶段必须 setSoTimeout", src.contains("setSoTimeout(HANDSHAKE_TIMEOUT_MS)"));
        assertTrue("WebSocket 读循环必须 setSoTimeout", src.contains("setSoTimeout(WS_READ_TIMEOUT_MS)"));
        assertTrue("读超时要用 SocketTimeoutException 接住",
                methodBody(src, "private void pump(").contains("SocketTimeoutException"));
    }

    /* ---------------- 二、锁内不许做阻塞 IO ---------------- */

    @Test public void blockingIoStaysOutOfLocks() {
        assertFalse("start() 不能整方法 synchronized（bind 会阻塞）",
                Modifier.isSynchronized(method("start").getModifiers()));
        assertFalse("requestStop() 不能整方法 synchronized（close 可能等内核回收）",
                Modifier.isSynchronized(method("requestStop").getModifiers()));
        assertFalse("refreshToken() 不能整方法 synchronized（IP 探测要 join）",
                Modifier.isSynchronized(method("refreshToken").getModifiers()));

        String src = read(PHONE_PAD_SERVER);
        String start = methodBody(src, "void start()");
        String stop = methodBody(src, "void requestStop()");
        String refresh = methodBody(src, "void refreshToken()");

        assertTrue("锁要缩成短临界区", start.contains("synchronized (this)"));
        assertFalse("端口绑定不许在锁里做", insideLock(start, "socket.bind("));
        assertFalse("IP 探测（join）不许在锁里做", insideLock(refresh, "localIpBounded()"));
        assertFalse("客户端 socket 关闭不许在锁里做", insideLock(stop, "closeQuietly(client)"));
        assertFalse("监听 socket 关闭不许在锁里做", insideLock(stop, "closeQuietly(server)"));
    }

    /* ---------------- 三、握手成功 / 断线回退都要通知界面 ---------------- */

    @Test public void handshakeNotifiesUi() {
        String onMessage = methodBody(read(PHONE_PAD_SERVER), "private void onMessage(");
        assertTrue("hello 要走 link.accept 校验 token", onMessage.contains("link.accept("));
        int notify = onMessage.split("onPhonePadChanged\\(\\)", -1).length - 1;
        assertTrue("握手成功与拒连都要立刻通知界面刷新（至少 2 处）", notify >= 2);
    }

    @Test public void dropReclaimsOnlyItsOwnSocket() {
        String src = read(PHONE_PAD_SERVER);
        String handleDrop = methodBody(src, "private void handleDrop(");
        assertTrue("收尾前必须确认还是当前连接，否则旧连接会把新连接状态踩掉",
                handleDrop.contains("clientSocket != client") || handleDrop.contains("clientSocket == client"));
        assertTrue("断线要回等待态", handleDrop.contains("link.dropped("));
        assertTrue("断线要通知界面重绘", handleDrop.contains("onPhonePadChanged()"));
    }

    /* ---------------- 四、浮层每帧读快照，状态变化立即重绘 ---------------- */

    @Test public void overlayReadsLiveSnapshot() {
        String view = read(ARCADE_VIEW);
        String onChanged = methodBody(view, "void onPhonePadChanged()");
        assertTrue("状态变化第一件事就要重绘，不能只等二维码地址变化",
                onChanged.contains("postInvalidateOnAnimation()"));
        assertTrue("二维码地址变化仍要走后台编码链", onChanged.contains("deliverPhonePadUrl("));
        assertTrue("重绘要在投递二维码之前发生",
                onChanged.indexOf("postInvalidateOnAnimation()") < onChanged.indexOf("deliverPhonePadUrl("));

        String onDraw = methodBody(view, "void onDraw(Canvas");
        assertTrue("浮层要挂进 onDraw 才可见", onDraw.contains("phonePadDialog.draw("));
        assertFalse("绘制线程不许拿锁", onDraw.contains("synchronized"));
        assertFalse("绘制线程不许等待后台线程", onDraw.contains(".join("));
        assertFalse("绘制线程不许做网络动作", onDraw.contains("accept("));
    }

    @Test public void overlaySwitchesToConnectedCard() {
        String dialog = read("src/main/java/tv/wanban/service/pad/PhonePadDialog.java");
        String draw = methodBody(dialog, "void draw(Canvas");
        assertTrue("必须能从链接状态切到已连接卡片", draw.contains("drawConnectedBox("));
        assertTrue("未连接时才画二维码框", draw.contains("drawQrBox("));
        assertTrue("已连接分支要带设备名（已连接 · 1P · 设备名）", dialog.contains("link.statusText(now)"));
    }

    /* ---------------- 五、返回键只隐藏浮层，连接保持 ---------------- */

    @Test public void backHidesOverlayKeepingLink() {
        String view = read(ARCADE_VIEW);
        String onKeyUp = methodBody(view, "boolean onKeyUp(");
        assertTrue("抬手事件要交给浮层处理，不许无条件吞掉",
                onKeyUp.contains("handlePhonePadOverlayKey("));
        assertFalse("抬手事件不许直接 return true 把返回键吃掉",
                onKeyUp.contains("phonePadDialog.visible()) return true;"));

        String key = methodBody(view, "private boolean handlePhonePadOverlayKey(");
        assertTrue("返回键要按下即收，不能等 ACTION_UP（部分遥控器只补发 up 或被系统手势吞）",
                key.contains("ACTION_DOWN"));
        assertTrue("返回键入口改为隐藏浮层", key.contains("hidePhonePad()"));
        assertFalse("返回键不许再走关服务链路", key.contains("requestStop()"));

        String back = methodBody(view, "boolean handleBack()");
        assertTrue("系统返回键要优先收浮层", back.contains("phonePadDialog.visible()"));
        assertTrue("系统返回键要调到隐藏入口", back.contains("hidePhonePad()"));

        String hide = methodBody(view, "private void hidePhonePad()");
        assertFalse("隐藏浮层必须保住服务与连接", hide.contains("requestStop()"));
        assertFalse("隐藏浮层不许同步 stop()", hide.contains("phonePadServer.stop()"));
        assertTrue("隐藏后要收回手机上报的摇杆量，避免残留方向",
                hide.contains("setLeftAxis(0f, 0f)"));
    }

    /** v0.3.0.5：浮层退化成纯展示层，0.3.0.4 的「断开手柄」按钮与确认链路必须全部拆掉。 */
    @Test public void overlayIsPureDisplayWithoutUnbindEntry() {
        String view = read(ARCADE_VIEW);
        assertFalse("浮层按键处理不许再有 OK 确认断开的动作", view.contains("confirmPhonePadAction"));
        assertFalse("TV 侧不许再有单独的断开方法", view.contains("disconnectPhonePad"));
        assertFalse("方向键聚焦断开按钮的逻辑必须删除", view.contains("setDisconnectFocus"));
        assertFalse("触摸命中断开按钮的逻辑必须删除", view.contains("inDisconnectArea"));

        String key = methodBody(view, "private boolean handlePhonePadOverlayKey(");
        assertTrue("浮层按键只保留返回键收起", key.contains("hidePhonePad()"));
        assertFalse("浮层按键不许再消费 OK / 方向做断开动作",
                key.contains("disconnectPhonePad") || key.contains("setDisconnectFocus"));

        String touch = methodBody(view, "private boolean handlePhonePadTouch(");
        assertTrue("触摸返回只隐藏浮层并保留服务", touch.contains("hitBack(x,y)") && touch.contains("hidePhonePad()"));
        assertFalse("浮层触摸不许命中断开区域", touch.contains("inDisconnectArea"));

        String dialog = read(PHONE_PAD_DIALOG);
        assertFalse("浮层不再画断开按钮", dialog.contains("drawDisconnectButton("));
        assertFalse("浮层不再有断开按钮可聚焦状态", dialog.contains("setDisconnectFocus("));
        assertFalse("浮层不再有断开按钮命中区域",
                dialog.contains("inDisconnectArea(") || dialog.contains("BTN_W"));
        assertFalse("浮层不再有断开按钮可用判定", dialog.contains("disconnectAvailable("));
        assertFalse("浮层文案不再引导「断开手柄」按钮", dialog.contains("\"断开手柄\""));

        String server = read(PHONE_PAD_SERVER);
        assertFalse("服务端不再保留 0.3.0.4 的浮层断开入口", server.contains("requestDisconnect("));
        assertFalse("0.3.0.4 的解绑方法必须删除", server.contains("link.detached("));
    }

    /** v0.3.0.5：设置页开关是 TV 侧唯一的整体断开口，关掉就走 requestStop()。 */
    @Test public void settingsSwitchIsTheOnlyDisconnectEntry() {
        String view = read(ARCADE_VIEW);
        String toggle = methodBody(view, "private void setPhonePadService(boolean on)");
        assertTrue("开关状态要持久化，重进应用保持上次选择",
                toggle.contains("putBoolean(\"phone_pad_service_on\""));
        assertTrue("打开开关才起服务 / 出码", toggle.contains("openPhonePad()"));
        assertTrue("关闭开关走整体断开", toggle.contains("closePhonePad()"));

        String close = methodBody(view, "private void closePhonePad()");
        assertTrue("关开关必须停服务（断手机 + 释放端口 + 旧码失效）", close.contains("requestStop()"));

        String stop = methodBody(read(PHONE_PAD_SERVER), "void requestStop()");
        assertTrue("停服务要先给手机一个明确的关闭原因", stop.contains("CLOSE_DISABLED"));
        assertTrue("关闭原因文案必须说清楚是电视关了开关",
                "电视已关闭手机手柄".equals(PhonePadServer.CLOSE_DISABLED));
        assertTrue("停服务要立刻释放监听端口", stop.contains("closeQuietly(server)"));
        assertTrue("停服务要清掉 URL，旧二维码同时失效", stop.contains("url = \"\""));
        assertTrue("停服务要退出接客循环", stop.contains("running = false"));
    }

    /* ---------------- 六、状态机：接到握手 → 已连接 → 超时 → 回等待态 ---------------- */

    @Test public void linkStateMachineRecoversFromDrop() {
        PhonePadLink link = new PhonePadLink();
        link.opened("http://192.168.1.9:8765/handheld?t=abc", "abc", 1_000L);
        assertTrue("打开浮层即等扫码", link.waiting());
        assertFalse("还没握手就不该显示已连接", link.connected());
        assertTrue("状态文案要写等待扫码", link.shortStatus(2_000L).contains("等待扫码"));

        assertFalse("token 不对必须拒连", link.accept("bogus", "192.168.1.23", "手机", 2_000L));
        assertFalse("拒连后仍是等待态", link.connected());
        assertFalse("拒连原因要能显示给用户", link.lastReject().isEmpty());

        assertTrue("token 正确要接住", link.accept("abc", "192.168.1.23", "Pixel 8", 2_000L));
        assertTrue("握手成功后立刻是已连接", link.connected());
        assertEquals("Pixel 8", link.deviceName());
        String status = link.shortStatus(2_000L);
        assertTrue("状态行要显示已连接：" + status, status.contains("已连接"));
        assertTrue("扫码成功后要带设备名：" + link.statusText(2_000L),
                link.statusText(2_000L).contains("Pixel 8"));

        assertFalse("刚握手不应判超时", link.timedOut(2_500L));
        assertTrue("心跳停了 10 分钟必须判超时", link.timedOut(600_000L));
        assertTrue("超时收尾要回到等待态", link.dropped(600_000L));
        assertFalse("收尾后不再是已连接", link.connected());
        assertTrue("收尾后浮层回等待扫码", link.waiting());
        assertFalse("设备名要清掉，下次重新配对", link.deviceName().contains("Pixel"));
    }

    /** v0.3.0.5：二维码在开关打开期间长期有效，只有 IP 变化 / 服务重启才换 token。 */
    @Test public void linkKeepsQrValidWithinSession() {
        PhonePadLink link = new PhonePadLink();
        link.opened("http://192.168.1.9:8765/handheld?t=abc", "abc", 0L);
        assertTrue("一小时后扫同一张码仍要接住",
                link.accept("abc", "192.168.1.23", "手机", 3_600_000L));
        assertTrue("接住后就是已连接", link.connected());
        assertFalse("首台接入不算抢占", link.tookOver());

        assertTrue("心跳超时要能收尾", link.dropped(3_700_000L));
        assertTrue("断连后原 token 不变，手机可原地重连", "abc".equals(link.token()));
        assertTrue("原设备（同 IP）凭原地址能自动重连",
                link.accept("abc", "192.168.1.23", "手机", 3_700_001L));
    }

    /** v0.3.0.5：新手机扫码直接顶掉正在用的手机，token 只给原设备留一条原地重连的路。 */
    @Test public void linkTakesOverInsteadOfRejectingSecondPhone() {
        PhonePadLink link = new PhonePadLink();
        link.opened("http://192.168.1.9:8765/handheld?t=abc", "abc", 0L);
        assertTrue("首台手机接入", link.accept("abc", "192.168.1.23", "手机", 1_000L));

        assertTrue("正在用的手机在线时，新手机扫码要直接接管",
                link.accept("abc", "192.168.1.77", "新手机", 2_000L));
        assertTrue("接管要留标记，服务端据此给旧手机补 close 帧", link.tookOver());
        assertEquals("TV 侧只认最后一台", "新手机", link.deviceName());

        assertFalse("错 token 一律拒连",
                link.accept("bogus", "192.168.1.88", "第三台", 3_000L));
        assertTrue("拒连原因要可读", link.lastReject().contains("二维码"));

        link.dropped(60_000L);
        assertTrue("断连后当前设备（同 IP）凭原地址能自动重连",
                link.accept("abc", "192.168.1.77", "新手机", 61_000L));
        link.dropped(62_000L);
        assertFalse("已断连时换一台陌生手机不许凭旧码进来（要电视重新出码）",
                link.accept("abc", "192.168.1.99", "陌生手机", 63_000L));
        assertTrue("拒连原因要说清令牌已用过", link.lastReject().contains("用过"));
    }

    /* ---------------- 七、手机 H5：全屏 + 安全区 + 禁滚动缩放 ---------------- */

    @Test public void handheldRequestsRealFullscreen() {
        String html = read(HANDHELD);
        assertTrue("要请求全屏（标准 API）", html.contains("requestFullscreen"));
        assertTrue("要兼容 WebKit / Android WebView", html.contains("webkitRequestFullscreen"));
        assertTrue("要锁横屏", html.contains("orientation.lock") && html.contains("landscape"));
        assertTrue("拿到全屏后要再锁一次方向", html.contains("fullscreenchange"));
        assertTrue("要有用户手势入口（全屏必须由手势触发）", html.contains("id=\"fullscreen\">全屏<"));
    }

    @Test public void handheldRespectsSafeArea() {
        String html = read(HANDHELD);
        assertTrue("viewport 要覆盖刘海区", html.contains("viewport-fit=cover"));
        assertTrue("禁缩放", html.contains("user-scalable=no"));
        assertTrue("禁滚动", html.contains("overflow: hidden"));
        assertTrue("禁手势缩放", html.contains("touch-action:none"));
        assertTrue("顶部安全区留白", html.contains("env(safe-area-inset-top"));
        assertTrue("底部安全区留白（手势条）", html.contains("env(safe-area-inset-bottom"));
        assertTrue("左侧安全区留白", html.contains("env(safe-area-inset-left"));
        assertTrue("右侧安全区留白", html.contains("env(safe-area-inset-right"));
        assertTrue("旧内核用 constant() 兜底", html.contains("constant(safe-area-inset-"));
    }

    /**
     * v0.3.0.9：按 FigCraft「phoneA_connected」设计稿（812x375 设计坐标）重排，
     * 但不再有「固定 812 宽 + 圆角 24 机身 + 整体 transform:scale」的外框：
     * 尺寸与纵向坐标统一乘 s = min(vw/812, vh/375)，横向按 data-gl / data-gr / data-gc 锚点分散铺满，
     * 页头贴顶，手柄区在剩余高度内垂直居中。
     */
    @Test public void handheldLayoutFollowsDesign() {
        String html = read(HANDHELD);
        assertTrue("缩放取 min 等比", html.contains("Math.min(w / DESIGN_W, h / DESIGN_H)"));
        assertTrue("设计画布常量保留", html.contains("var DESIGN_W = 812") && html.contains("var DESIGN_H = 375"));
        assertFalse("不再固定 812x375 画布", html.contains("width:812px;height:375px;"));
        assertFalse("机身圆角 24 已移除", html.contains("border-radius:24px"));
        assertFalse("不再整块 transform:scale", html.contains("stage.style.transform"));
        assertTrue("stage 铺满视口且无边框无圆角",
                html.contains(".stage{position:absolute;left:0;top:0;width:100%;height:100%;"));
        assertTrue("尺寸随缩放变量走", html.contains("var(--s)"));

        assertTrue("页头 56 高贴顶", html.contains("height:56px;background:#0D1017"));
        assertTrue("页头 1px 分割线", html.contains("background:#1A1F29"));
        assertTrue("品牌左锚 (28,18)", html.contains("data-gl=\"28\" data-gy=\"18\""));
        assertTrue("肩键 L1 (24,68,116x38)", html.contains("data-gl=\"24\" data-gy=\"68\" data-gw=\"116\" data-gh=\"38\""));
        assertTrue("肩键 L2 (24,114,116x32)", html.contains("data-gl=\"24\" data-gy=\"114\" data-gw=\"116\" data-gh=\"32\""));
        assertTrue("左摇杆 (44,194,130x130)", html.contains("data-gl=\"44\" data-gy=\"194\" data-gw=\"130\" data-gh=\"130\""));
        assertTrue("左摇杆帽 56 居中", html.contains("data-kx=\"37\" data-ky=\"37\" data-kw=\"56\" data-kh=\"56\""));
        assertTrue("十字键 42x42 上 (253,218)", html.contains("data-gl=\"253\" data-gy=\"218\" data-gw=\"42\" data-gh=\"42\""));
        assertTrue("十字键 42x42 下 (253,301)", html.contains("data-gl=\"253\" data-gy=\"301\" data-gw=\"42\" data-gh=\"42\""));
        assertTrue("十字键 42x42 左 (211,260)", html.contains("data-gl=\"211\" data-gy=\"260\" data-gw=\"42\" data-gh=\"42\""));
        assertTrue("十字键 42x42 右 (295,259)", html.contains("data-gl=\"295\" data-gy=\"259\" data-gw=\"42\" data-gh=\"42\""));
        assertTrue("视图左锚 (177,156,76x28)", html.contains("data-gl=\"177\" data-gy=\"156\" data-gw=\"76\" data-gh=\"28\""));
        assertTrue("菜单右锚 (559,156,76x28)", html.contains("data-gr=\"177\" data-gy=\"156\" data-gw=\"76\" data-gh=\"28\""));
        assertTrue("HOME 中心锚 (196,64x24)", html.contains("data-gc=\"0\" data-gy=\"196\" data-gw=\"64\" data-gh=\"24\""));
        assertTrue("右肩键 R1 右锚 (24,68,116x38)", html.contains("data-gr=\"24\" data-gy=\"68\" data-gw=\"116\" data-gh=\"38\""));
        assertTrue("右肩键 R2 右锚 (24,114,116x32)", html.contains("data-gr=\"24\" data-gy=\"114\" data-gw=\"116\" data-gh=\"32\""));
        assertTrue("右摇杆右锚 (229,232,108x108)", html.contains("data-gr=\"229\" data-gy=\"232\" data-gw=\"108\" data-gh=\"108\""));
        assertTrue("右摇杆帽 48 居中", html.contains("data-kx=\"30\" data-ky=\"30\" data-kw=\"48\" data-kh=\"48\""));
        assertTrue("ABXY 52 圆形 Y (665,182)", html.contains("data-gr=\"95\" data-gy=\"182\" data-gw=\"52\" data-gh=\"52\""));
        assertTrue("ABXY 52 圆形 X (617,230)", html.contains("data-gr=\"143\" data-gy=\"230\" data-gw=\"52\" data-gh=\"52\""));
        assertTrue("ABXY 52 圆形 B (713,230)", html.contains("data-gr=\"47\" data-gy=\"230\" data-gw=\"52\" data-gh=\"52\""));
        assertTrue("ABXY 52 圆形 A (665,279)", html.contains("data-gr=\"95\" data-gy=\"279\" data-gw=\"52\" data-gh=\"52\""));
        assertTrue("右摇杆补齐", html.contains("id=\"stickR\""));
        assertTrue("纵向余量垂直居中", html.contains("(h - DESIGN_H * s) / 2"));
        assertTrue("rAF 节流重算", html.contains("scheduleFit") && html.contains("requestAnimationFrame"));
        assertTrue("监听 visualViewport 尺寸变化", html.contains("visualViewport.addEventListener(\"resize\""));
        assertFalse("旧三栏 grid 已废弃", html.contains("grid-template-columns:1fr auto 1fr"));
        assertFalse("旧 dpad 样式已废弃", html.contains(".dpad {"));
    }

/**
 * v0.3.0.8：用户要求先移除 H5 里的中文「暂停」按钮。
 * 这里锁住按键区不再有暂停入口，同时 HOME 仍在原位。
 */
@Test public void handheldPauseButtonRemovedFromKeyArea() {
    String html = read(HANDHELD);
    String pad = html.substring(html.indexOf("<div class=\"pad\">"), html.indexOf("<div class=\"toast\""));
    assertFalse("暂停按钮已移除", pad.contains("id=\"pauseKey\""));
    assertFalse("不再有暂停按钮的 DOM 获取", html.contains("getElementById(\"pauseKey\")"));
    assertTrue("HOME 仍在按键区", pad.contains("id=\"homeKey\""));
    assertFalse("页头也没有暂停", html.contains("left:704px;top:14px;width:88px;height:28px"));
}

/**
 * v0.3.0.8：顶栏「断开连接」右边新增「全屏」按钮，单击在进入/退出全屏之间切换。
 */
@Test public void handheldFullscreenToggleButton() {
    String html = read(HANDHELD);
    assertTrue("顶栏要有全屏按钮", html.contains("id=\"fullscreen\">全屏<"));
    int at = html.indexOf("id=\"fullscreen\">全屏<");
    assertTrue("全屏按钮在断开连接右边", at > html.indexOf("id=\"disconnect\">断开连接<"));
    assertTrue("要能退出全屏（标准 API）", html.contains("exitFullscreen"));
    assertTrue("要兼容 WebKit 退出全屏", html.contains("webkitExitFullscreen"));
    assertTrue("单击要在进入/退出间切换", html.contains("toggleFullscreen"));
    String body = html.substring(html.indexOf("function toggleFullscreen()"));
    body = body.substring(0, body.indexOf("\n  }"));
    assertTrue("判断当前是否全屏", body.contains("isFullscreen()"));
    assertTrue("已全屏则退出", body.contains("exitFullscreen()"));
    assertTrue("未全屏则进入", body.contains("enterFullscreen()"));
}

    /** 二维码长期有效后，断线不能只留一句「回电视重扫」：按钮必须真的能重连。 */
    @Test public void handheldRetryButtonReconnects() {
        String html = read(HANDHELD);
        assertTrue("重试按钮要有事件绑定",
                html.contains("getElementById(\"retry\")") && html.contains("addEventListener(\"click\""));
        assertTrue("重试要真的走 connect()", html.contains("connect();"));
        assertFalse("不能再让用户回电视重扫", html.contains("然后在电视上重新打开「手机手柄」二维码。"));
    }

    /** 从某条 CSS 声明块里取第一个 `名称: NNpx` 的数值；from 用于跳过前面的同名块。 */
    private static double pxOf(String html, String blockStart, String name, int from) {
        int at = html.indexOf(blockStart, from);
        if (at < 0) return -1;
        int end = html.indexOf('}', at);
        if (end < 0) return -1;
        String block = html.substring(at, end);
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?:^|[;{\\s])" + name + "\\s*:\\s*(-?[0-9.]+)px")
                .matcher(block);
        return m.find() ? Double.parseDouble(m.group(1)) : -1;
    }

    /* ---------------- 八、版本号 ---------------- */

    @Test public void versionBumpedToCurrent() {
        String gradle = read(GRADLE);
        java.util.regex.Matcher vb = java.util.regex.Pattern
                .compile("appVersionCode\\s*=\\s*(\\d+)").matcher(gradle);
        assertTrue("能读到 versionCode", vb.find());
        assertTrue("versionCode 不倒退（v0.4.0 基线 45）", Integer.parseInt(vb.group(1)) >= 45);
        assertFalse("不能残留 0.3.0.10 的 versionName", gradle.contains("appVersionName = \"0.3.0.10\""));
        assertFalse("不能残留 0.3.0.9 的 versionCode", gradle.contains("appVersionCode = 42"));
        assertFalse("不能残留 0.3.0.8 的 versionCode", gradle.contains("appVersionCode = 41"));
    }
}
