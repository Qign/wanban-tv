package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.input.ArcadeInput;
import tv.wanban.core.input.GamepadInput;
import tv.wanban.core.settings.SettingsPage;
import tv.wanban.service.pad.PhonePadServer;
import tv.wanban.service.pad.PhonePadLink;
import tv.wanban.service.pad.PhonePadDialog;

/**
 * v0.3.0.5：手机手柄四层解耦回归锁。
 *
 * <p>0.3.0.4 把「断开手柄」做进了浮层，浮层因此既画二维码又消费按键，语义互相纠缠。
 * 0.3.0.5 按四层切开，本用例逐层钉死：
 * 1) 开关层：设置页「手机手柄」是功能开关（默认关闭、持久化），是 TV 侧唯一整体断开口；
 * 2) 展示层：浮层只画二维码与状态，返回键收起，不再消费手机的任何按键；
 * 3) 输入层：手机上报的轴/键按通用 Android 手柄协议注入 GamepadInput，与实体手柄同一条链路，
 *    浮层、暂停面板、弹窗一律不得拦截手机来源事件；
 * 4) 传输层：新手机扫码抢占旧连接，旧连接先收 close 帧再关闭，收尾不得覆盖新连接状态；
 *    TV 关开关时手机收到「电视已关闭手机手柄」。
 *
 * <p>纯逻辑 + 源码语义断言，不依赖 Android 运行时。
 */
public class V0305FourLayerDecouplingTest {

    private static final String SRC = "src/main/java/tv/wanban/arcade/";
    private static final String ARCADE_VIEW = "src/main/java/tv/wanban/core/hall/ArcadeView.java";
    private static final String PHONE_PAD_SERVER = "src/main/java/tv/wanban/service/pad/PhonePadServer.java";
    private static final String PHONE_PAD_DIALOG = "src/main/java/tv/wanban/service/pad/PhonePadDialog.java";
    private static final String PHONE_PAD_LINK = "src/main/java/tv/wanban/service/pad/PhonePadLink.java";
    private static final String SETTINGS_PAGE = "src/main/java/tv/wanban/core/settings/SettingsPage.java";
    private static final String HANDHELD = "src/main/assets/www/handheld.html";
    private static final String GRADLE = "build.gradle.kts";

    /* ---------------- 一、开关层 ---------------- */

    /** 开关默认关闭，状态落盘，重进应用保持上次选择。 */
    @Test public void switchDefaultsOffAndPersists() {
        String view = read(ARCADE_VIEW);
        assertTrue("要有一个独立的总开关字段，默认关闭",
                view.contains("private boolean phonePadServiceOn = false;"));
        assertTrue("构造时要读上次的开关状态",
                view.contains("getBoolean(\"phone_pad_service_on\", false)"));
        String toggle = methodBody(view, "private void setPhonePadService(boolean on)");
        assertTrue("切换要落盘", toggle.contains("putBoolean(\"phone_pad_service_on\""));
        assertTrue("打开就起服务并出码", toggle.contains("openPhonePad()"));
        assertTrue("关闭就整体断开", toggle.contains("closePhonePad()"));
    }

    /** 设置首页「手机手柄」行是开关行，OK 键走切换。 */
    @Test public void settingsRowIsASwitchNotAnAction() {
        String page = read(SETTINGS_PAGE);
        assertFalse("动作码常量必须删除", page.contains("ACTION_OPEN_PHONE_PAD"));
        assertTrue("该行要参与开关", page.contains("HOME_ROW_PHONE_PAD"));
        String toggle = methodBody(page, "public static boolean homeRowToggle(int row)");
        assertTrue("除「应用详情入口」弹窗行外首页行都参与开关",
                toggle.contains("row != HOME_ROW_APP_ENTRY"));
        String value = methodBody(page, "boolean phonePadOn, String phonePadStatus, int appEntryMode, String themeLabel)");
        assertTrue("关闭时显示「已关闭」", value.contains("已关闭"));
        assertTrue("开启后显示连接状态（PHONE_PAD_IDLE = 未连接）",
                value.contains("PHONE_PAD_IDLE") && page.contains("\"未连接\""));

        String view = read(ARCADE_VIEW);
        String activate = methodBody(view, "void settingsTogglePhonePad()");
        assertTrue("设置页激活要走开关切换", activate.contains("setPhonePadService(!phonePadServiceOn)"));
        assertFalse("不能再有「打开浮层」这种动作语义", activate.contains("ACTION_OPEN_PHONE_PAD"));
    }

    /* ---------------- 二、展示层 ---------------- */

    /** 浮层只画二维码与状态：按键只认返回键收起，触摸整层吞掉，没有操作入口。 */
    @Test public void overlayNeverConsumesPhoneInput() {
        String view = read(ARCADE_VIEW);
        assertFalse("0.3.0.4 的 OK 确认链路必须删除", view.contains("confirmPhonePadAction"));
        assertFalse("浮层内的断开方法必须删除", view.contains("disconnectPhonePad"));
        assertFalse("方向键聚焦断开按钮必须删除", view.contains("setDisconnectFocus"));

        String key = methodBody(view, "private boolean handlePhonePadOverlayKey(");
        assertTrue("只保留返回键收起浮层", key.contains("hidePhonePad()"));
        assertFalse("不许再消费 OK 做断开", key.contains("requestStop()"));
        assertFalse("浮层按键不许动服务", key.contains("closePhonePad()"));

        String touch = methodBody(view, "private boolean handlePhonePadTouch(");
        assertFalse("浮层触摸不许有空能区域", touch.contains("inDisconnectArea"));

        String dialog = read(PHONE_PAD_DIALOG);
        assertFalse("浮层不再画按钮", dialog.contains("drawDisconnectButton("));
        assertFalse("浮层不再有命中判定", dialog.contains("inDisconnectArea("));
        assertFalse("浮层文案不再引导按钮", dialog.contains("\"断开手柄\""));
    }

    /* ---------------- 三、输入层 ---------------- */

    /** 手机来源按键在浮层判断之前就分流，走与实体手柄完全相同的按下/抬手链路。 */
    @Test public void phoneInputBypassesOverlayAndJoinsGamepadChain() {
        String view = read(ARCADE_VIEW);
        String down = methodBody(view, "boolean onKeyDown(int keyCode, KeyEvent event)");
        int phoneDown = down.indexOf("isPhonePadEvent(event)");
        int overlayDown = down.indexOf("phonePadDialog.visible()");
        assertTrue("按键按下要先判定手机来源", phoneDown >= 0);
        assertTrue("手机来源必须排在浮层拦截之前：" + phoneDown + " vs " + overlayDown,
                overlayDown < 0 || phoneDown < overlayDown);
        assertTrue("手机来源走直通入口", down.contains("handlePhonePadKeyDown("));

        String up = methodBody(view, "boolean onKeyUp(int key,KeyEvent event)");
        int phoneUp = up.indexOf("isPhonePadEvent(event)");
        int overlayUp = up.indexOf("phonePadDialog.visible()");
        assertTrue("抬手同样要先判定手机来源", phoneUp >= 0);
        assertTrue("手机来源必须排在浮层拦截之前：" + phoneUp + " vs " + overlayUp,
                overlayUp < 0 || phoneUp < overlayUp);
        assertTrue("手机来源走直通入口", up.contains("handlePhonePadKeyUp("));

        String padDown = methodBody(view, "private boolean handlePhonePadKeyDown(");
        assertTrue("手机按下要复用通用手柄链路", padDown.contains("handleControllerKeyDown("));
        assertTrue("派发期间要置直通标记", padDown.contains("phonePadDispatching = true"));
        String padUp = methodBody(view, "private boolean handlePhonePadKeyUp(");
        assertTrue("手机抬手要复用通用手柄链路", padUp.contains("handleControllerKeyUp("));

        String ctrl = methodBody(view, "private boolean handleControllerKeyDown(");
        assertTrue("通用链路要写同一个 GamepadInput", ctrl.contains("gamepadInput.onKeyDown("));
        assertTrue("通用链路要跑同一套映射与分发",
                ctrl.contains("ArcadeInput.map(") && ctrl.contains("dispatchAction("));
    }

    /** 浮层、暂停面板、弹窗都不拦手机来源事件；遥控器/键盘语义保持不变。 */
    @Test public void overlaysDoNotBlockPhoneEvents() {
        String view = read(ARCADE_VIEW);
        String dispatch = methodBody(view, "private boolean dispatchAction(int action,long now)");
        assertTrue("暂停面板只在非手机来源时优先吃键",
                dispatch.contains("pauseDialog.visible()") && dispatch.contains("!phonePadDispatching"));
        String back = methodBody(view, "boolean handleBack()");
        assertTrue("返回键不被浮层吃掉（手机来源是通用手柄 BACK）",
                back.contains("phonePadDialog.visible()") && back.contains("!phonePadDispatching"));
        String axis = methodBody(view, "private void applyPhonePadAxis(float x, float y)");
        assertTrue("手机摇杆的离散方向不能被卡牌/暂停弹窗吃掉",
                axis.contains("phonePadDispatching = true"));
    }

    /** 手机上报的按键与轴按通用 Android 手柄协议注入，不做自定义语义。 */
    @Test public void phoneEventsUseStandardGamepadProtocol() {
        String view = read(ARCADE_VIEW);
        String applyKey = methodBody(view, "private void applyPhonePadKey(int keyCode, boolean down)");
        assertTrue("虚拟设备号要挂在事件上，便于识别来源",
                applyKey.contains("PHONE_PAD_DEVICE_ID"));
        assertTrue("事件来源必须是 SOURCE_GAMEPAD", applyKey.contains("SOURCE_GAMEPAD"));
        assertTrue("按键值走通用映射", applyKey.contains("GamepadInput.buttonForKeyCode("));
        assertTrue("最终仍回到 onKeyDown/onKeyUp 统一处理",
                applyKey.contains("onKeyDown(") && applyKey.contains("onKeyUp("));

        String applyAxis = methodBody(view, "private void applyPhonePadAxis(float x, float y)");
        assertTrue("左摇杆写同一套 GamepadInput", applyAxis.contains("gamepadInput.setLeftAxis("));
        assertTrue("死区离散成 DPAD 方向", applyAxis.contains("axisDirection("));
    }

    /* ---------------- 四、传输层：抢占 / 关闭 ---------------- */

    /** 新手机扫码抢占：旧连接先收 close 帧，再关；旧连接收尾不得覆盖新连接。 */
    @Test public void newPhoneTakesOverOldConnection() {
        assertEquals("关闭原因文案要与 H5 约定一致",
                "已被另一台手机接管", PhonePadServer.CLOSE_TAKEOVER);
        assertEquals("关开关原因文案要与 H5 约定一致",
                "电视已关闭手机手柄", PhonePadServer.CLOSE_DISABLED);

        String server = read(PHONE_PAD_SERVER);
        String onMessage = methodBody(server, "private void onMessage(Socket client, String text,");
        assertTrue("握手成功要能问出是否抢占", onMessage.contains("link.tookOver()"));
        assertTrue("要先把连接指针换成新 socket", onMessage.contains("clientSocket = client;"));
        assertTrue("被顶掉的旧连接要先收到 close 原因",
                onMessage.contains("sayBye(previousOut, CLOSE_TAKEOVER)"));
        assertTrue("发完 close 帧再关旧 socket", onMessage.contains("closeQuietly(previous)"));
        assertTrue("非 hello 报文只认当前这台手机的 socket",
                onMessage.contains("client != clientSocket"));

        String sayBye = methodBody(server, "private static void sayBye(");
        assertTrue("先发 bye 文本帧，老页面也能显示原因", sayBye.contains("send(out, json)"));
        assertTrue("再补标准 WebSocket close 帧", sayBye.contains("writeFrame(out, 0x8,"));
        assertTrue("close 帧 payload 要带原因", sayBye.contains("\\\"reason\\\":\\\""));

        String drop = methodBody(server, "private void handleDrop(Socket client)");
        assertTrue("旧连接收尾要校验 socket 身份",
                drop.contains("clientSocket != client") || (drop.contains("clientSocket != client") || drop.contains("clientSocket == client")));
        assertTrue("身份不符时不许清状态", drop.contains("return"));
    }

    /** TV 关开关：先告诉手机原因，再断连接并立刻释放端口，二维码同时失效。 */
    @Test public void stoppingServiceSaysByeAndReleasesPort() {
        String server = read(PHONE_PAD_SERVER);
        String stop = methodBody(server, "void requestStop()");
        assertTrue("要带原因跟手机说再见", stop.contains("sayBye(out, CLOSE_DISABLED)"));
        assertTrue("端口要立刻还回去", stop.contains("closeQuietly(server)"));
        assertTrue("服务标记要复位", stop.contains("running = false"));
        assertTrue("二维码地址要清空，旧码失效", stop.contains("url = \"\""));
        int byeAt = stop.indexOf("sayBye(out, CLOSE_DISABLED)");
        int closeAt = stop.indexOf("closeQuietly(client)");
        assertTrue("必须先发 close 帧再关 socket：" + byeAt + " vs " + closeAt,
                byeAt >= 0 && closeAt > byeAt);
    }

    /** 二维码在开关打开期间长期有效：不按时间过期，只有 IP 变化或服务重启才换码。 */
    @Test public void qrStaysValidWhileSwitchIsOn() {
        String link = read(PHONE_PAD_LINK);
        assertFalse("不许再有时间过期字段", link.contains("expiresAt"));
        assertFalse("不许再有 expired() 判定", link.contains("expired("));
        assertFalse("不许再有 TTL 常量", link.contains("QR_TTL_MS"));

        String server = read(PHONE_PAD_SERVER);
        String drift = methodBody(server, "void checkIpDrift()");
        assertTrue("IP 漂移才换码", drift.contains("refreshToken()"));

        String html = read(HANDHELD);
        assertFalse("H5 不许再提倒计时过期", html.contains("二维码已过期"));
    }

    /* ---------------- 五、H5 顶部状态栏与断开按钮 ---------------- */

    /**
     * v0.3.0.6：顶栏按设计稿「页面 J · 状态A」固定成四件套——
     * 状态胶囊 / 1P 切换（先不做，按图保持不可点）/ 重试连接 / 断开连接，全部常驻。
     */
    @Test public void handheldTopBarShowsStateAndDisconnect() {
        String html = read(HANDHELD);
        assertTrue("要有状态胶囊", html.contains("id=\"status\""));
        assertTrue("1P 切换按图常驻且不可点", html.contains("id=\"slot\" disabled"));
        assertTrue("重试连接常驻", html.contains("id=\"retry\">重试连接<"));
        assertTrue("断开连接常驻", html.contains("id=\"disconnect\">断开连接<"));
        assertTrue("连接成功显示槽位状态", html.contains("\"已连接 · \""));

        String at = methodBody(html, "disconnectEl.addEventListener(\"click\"");
        assertTrue("断开要先告诉电视", at.contains("send({ type: \"bye\""));
        assertTrue("断开要真的关连接", at.contains("closeQuietly(ws)"));
    }

    /** 电视端原因要透传到手机：关开关 / 被接管都有明确文案。 */
    /**
     * 电视端原因要透传到手机：关开关 / 被接管都有明确文案。
     * v0.3.0.6 起这些原因不再单独出整屏页，改走「胶囊变色 + 顶部一句话」，
     * 断线时按键区必须原地保留，不能再压一层蒙版。
     */
    @Test public void handheldShowsServerCloseReason() {
        String html = read(HANDHELD);
        assertTrue("要能解析 close 帧里的原因", html.contains("function reasonOf("));
        assertTrue("被接管文案", html.contains("已被另一台手机接管"));
        assertTrue("关开关文案", html.contains("电视已关闭手机手柄"));
        assertFalse("断线不再整屏压蒙版", html.contains("id=\"offline\""));
        assertTrue("原因只在提示条里出现", html.contains("toast("));
    }

    /* ---------------- 版本号 ---------------- */

    @Test public void versionBumpedToCurrent() {
        String gradle = read(GRADLE);
        java.util.regex.Matcher vb = java.util.regex.Pattern
                .compile("appVersionCode\\s*=\\s*(\\d+)").matcher(gradle);
        assertTrue("能读到 versionCode", vb.find());
        assertTrue("versionCode 不倒退（v0.4.0 基线 45）", Integer.parseInt(vb.group(1)) >= 45);
        assertFalse("不能残留 0.3.0.10 的 versionName", gradle.contains("appVersionName = \"0.3.0.10\""));
    }

    /* ---------------- 工具 ---------------- */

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
}
