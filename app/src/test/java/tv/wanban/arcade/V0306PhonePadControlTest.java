package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.service.pad.PhonePadServer;
import tv.wanban.service.pad.PhonePadLink;

/**
 * v0.3.0.6：手机手柄 H5 重做 + TV 控制通道回归锁。
 *
 * <p>0.3.0.5 的实机反馈集中在四件事，本用例逐条钉死：
 * <ol>
 *   <li>手机连上以后电视的二维码浮层要自动收起（服务、token、连接一个都不能动）；</li>
 *   <li>中文「暂停」是实体手柄没有的按钮，必须走独立 control 通道直接开共享暂停面板，
 *       不许借 START（会先触发游戏内暂停且有 500ms 长按延迟）；</li>
 *   <li>H5 按设计稿「页面 J · 手机手柄 H5 状态A」重排：顶栏常驻状态 / 1P 切换（不可点）/
 *       重试连接 / 断开连接，中部一条短提示，断线不再整屏压蒙版；</li>
 *   <li>长按选择与复制一律屏蔽；token 策略放宽到「同一 IP 直接进」。</li>
 * </ol>
 */
public class V0306PhonePadControlTest {

    private static final String SRC = "src/main/java/tv/wanban/arcade/";
    private static final String ARCADE_VIEW = "src/main/java/tv/wanban/core/hall/ArcadeView.java";
    private static final String PHONE_PAD_SERVER = "src/main/java/tv/wanban/service/pad/PhonePadServer.java";
    private static final String PHONE_PAD_LINK = "src/main/java/tv/wanban/service/pad/PhonePadLink.java";
    private static final String HANDHELD = "src/main/assets/www/handheld.html";
    private static final String GRADLE = "build.gradle.kts";

    /* ---------------- TV 端：独立控制通道 ---------------- */

    @Test public void serverAcceptsControlChannel() {
        String src = read(PHONE_PAD_SERVER);
        /* 手机发 {"type":"control","action":"pause"}，服务端必须单开一条分支，不能落进按键分支。 */
        assertTrue("缺少 control 消息分支", src.contains("case \"control\""));
        assertTrue("control 分支未交给监听器", src.contains("listener.onPhonePadControl(action)"));
        assertFalse("control 不能复用按键路径", src.contains("onPhonePadKey(PhonePadLink.keyCodeOf(action)"));
    }

    @Test public void listenerExposesControlCallback() {
        String src = read(PHONE_PAD_SERVER);
        assertTrue("Listener 缺 onPhonePadControl", src.contains("void onPhonePadControl(String action)"));
    }

    @Test public void serverCanPushPauseClosedBack() {
        String src = read(PHONE_PAD_SERVER);
        assertTrue("缺 sendControl", src.contains("void sendControl(String action)"));
        assertTrue("回执走 control 类型", src.contains("{\\\"type\\\":\\\"control\\\",\\\"action\\\":\\\""));
        assertTrue("空动作直接丢", src.contains("if (action == null || action.isEmpty()) return;"));
    }

    @Test public void pauseButtonOpensSharedPausePanel() {
        String body = methodBody(read(ARCADE_VIEW), "private void handlePhonePadControl(String action)");
        assertTrue("pause 必须走 openPause", body.contains("openPause()"));
        assertTrue("resume 必须走 closePause", body.contains("closePause()"));
        assertTrue("需要记下手机请求过暂停", body.contains("phonePadPauseHeld"));
    }

    @Test public void pauseButtonNeverBorrowsStart() {
        String body = methodBody(read(ARCADE_VIEW), "private void handlePhonePadControl(String action)");
        /* START 短按只会透传给游戏，长按要等 500ms，借它就等于先动游戏。 */
        assertFalse("不得借用 START", body.contains("KEYCODE_BUTTON_START"));
        assertFalse("不得借用 START 语义", body.contains("\"START\""));
        assertFalse("不得走虚拟按键长按计时", body.contains("tickStartHold"));
    }

    @Test public void tvClosesPauseTellsPhone() {
        String src = read(ARCADE_VIEW);
        assertTrue("暂停面板被电视侧关掉时要回执", src.contains("phonePadServer.sendControl(\"pause_closed\")"));
        assertTrue("回执只在手机请求过暂停时发", src.contains("phonePadPauseHeld && !pauseDialog.visible()"));
    }

    @Test public void hallPauseRequestIsRejectedPolitely() {
        String body = methodBody(read(ARCADE_VIEW), "private void handlePhonePadControl(String action)");
        /* 大厅没有可暂停的游戏：直接让手机收起卡片，不开面板。 */
        assertTrue("大厅判定（去槽位后 screen 为字符串，用 inMenu()）", body.contains("inMenu()"));
        assertTrue(body.contains("sendControl(\"pause_closed\")"));
    }

    /* ---------------- TV 端：连上就收起二维码浮层 ---------------- */

    @Test public void overlayClosesWhenPhoneLinks() {
        String src = read(ARCADE_VIEW);
        assertTrue("连接变化时要主动收浮层", src.contains("if (linked && phonePadDialog.visible()) hidePhonePad();"));
        assertTrue("只看当前连接状态", src.contains("link.connected()"));
    }

    @Test public void hidingOverlayKeepsServiceAlive() {
        String body = methodBody(read(ARCADE_VIEW), "private void hidePhonePad()");
        assertFalse("收浮层不能停服务", body.contains("requestStop()"));
        assertFalse("收浮层不能断连接", body.contains("closePhonePad()"));
    }

    /* ---------------- token：局域网放宽到同一 IP ---------------- */

    @Test public void resetTokenRejectsOldAddressesEvenForSameIp() {
        tv.wanban.service.pad.PhonePadLink link=new tv.wanban.service.pad.PhonePadLink();
        link.opened("http://tv", "first",0);
        assertTrue(link.accept("first","192.168.1.8","phone",1));
        link.dropped(2);link.opened("http://tv","second",3);
        assertFalse(link.accept("first","192.168.1.8","phone",4));
        assertTrue(link.accept("second","192.168.1.8","phone",5));
    }
    @Test public void currentAddressCanBeReusedFromANewIpAfterDisconnect() {
        tv.wanban.service.pad.PhonePadLink link=new tv.wanban.service.pad.PhonePadLink();
        link.opened("http://tv","stable",0);
        assertTrue(link.accept("stable","192.168.1.8","one",1));link.dropped(2);
        assertTrue(link.accept("stable","192.168.1.9","two",3));
        assertFalse(link.accept("old","192.168.1.9","two",4));
    }

    /* ---------------- H5：按状态 A 重排 ---------------- */

    @Test public void handheldTopBarMatchesDesign() {
        String html = read(HANDHELD);
        assertTrue("缺状态胶囊", html.contains("id=\"status\""));
        assertTrue("1P 切换要常驻且不可点", html.contains("id=\"slot\" disabled"));
        assertTrue("缺重试连接", html.contains("id=\"retry\""));
        assertTrue("缺断开连接", html.contains("id=\"disconnect\""));
    }

    @Test public void handheldDropsFullScreenOfflinePage() {
        String html = read(HANDHELD);
        /* 0.3.0.5 反馈：电视关开关时手机被整屏蒙版压住，这次只改胶囊 + 一句短提示。 */
        assertFalse("不得再有整屏断线页", html.contains("id=\"offline\""));
        assertFalse("不得再有 showOffline", html.contains("function showOffline"));
        assertTrue("缺短提示条", html.contains("id=\"toast\""));
        assertTrue("提示默认 5 秒消失", html.contains("ms || 5000"));
    }

    /** v0.3.0.8：暂停按钮已从 H5 移除，但 control 通道与电视端回执必须保留。 */
    @Test public void handheldPauseButtonRemovedButChannelKept() {
        String html = read(HANDHELD);
        assertFalse("暂停按钮已移除", html.contains("id=\"pauseKey\""));
        assertTrue("control 通道仍在", html.contains("send({ type: \"control\""));
        assertTrue("继续游戏走控制通道", html.contains("send({ type: \"control\", action: \"resume\" })"));
        assertTrue("要能收到电视回执", html.contains("msg.action === \"pause_closed\""));
    }

    /** 电视端推送暂停仍要能弹出本地卡片（入口只剩它，卡片逻辑不能丢）。 */
    @Test public void handheldPauseSheetStillAvailable() {
        String html = read(HANDHELD);
        assertTrue("暂停卡片仍在", html.contains("id=\"pauseSheet\""));
        assertTrue("卡片要有继续游戏", html.contains("id=\"pauseResume\""));
        assertTrue("卡片可被打开", html.contains("function showPauseSheet"));
        assertTrue("卡片可被关闭", html.contains("function hidePauseSheet"));
    }

    @Test public void handheldBlocksLongPressCopy() {
        String html = read(HANDHELD);
        assertTrue("-webkit-touch-callout 未屏蔽", html.contains("-webkit-touch-callout:none"));
        assertTrue("user-select 未屏蔽", html.contains("user-select:none"));
        assertTrue("contextmenu 未拦截",
                html.contains("addEventListener(\"contextmenu\"")
                        && html.contains("function (e) { e.preventDefault(); }"));
        assertTrue("selectstart 未拦截", html.contains("selectstart"));
        assertTrue("touch-action 未关闭", html.contains("touch-action:none"));
    }

    @Test public void handheldKeepsStandardGamepadCodes() {
        String html = read(HANDHELD);
        String[] codes = {"A", "B", "X", "Y", "LB", "RB", "LT", "RT",
                "SELECT", "START", "DPAD_UP", "DPAD_DOWN", "DPAD_LEFT", "DPAD_RIGHT"};
        for (String code : codes) {
            assertTrue("缺标准键 " + code, html.contains("data-code=\"" + code + "\""));
        }
        assertFalse("不得出现自定义动作键", html.contains("data-code=\"HOME\""));
    }

    @Test public void handheldRetryRebuildsSocketOnly() {
        String body = methodBody(read(HANDHELD), "retryEl.addEventListener(\"click\"");
        assertTrue("重试要重建连接", body.contains("connect()"));
        assertFalse("重试不能要求重新扫码", body.contains("location.reload"));
    }

    @Test public void handheldKeepsRetryingWithBoundedBackoff() {
        String html = read(HANDHELD);
        assertTrue("断线自动重试", html.contains("scheduleReconnect()"));
        assertFalse(html.contains("retryCount >= 3"));
        assertTrue(html.contains("Math.min(10000"));
    }

    /* ---------------- 版本 ---------------- */

    @Test public void versionBumpedToCurrent() {
        String gradle = read(GRADLE);
        java.util.regex.Matcher vb = java.util.regex.Pattern
                .compile("appVersionCode\\s*=\\s*(\\d+)").matcher(gradle);
        assertTrue(vb.find());
        assertTrue(Integer.parseInt(vb.group(1)) >= 45);
        assertFalse(gradle.contains("appVersionName = \"0.3.0.10\""));
    }

    /* ---------------- 工具 ---------------- */

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new AssertionError("读取失败: " + path, e);
        }
    }

    /** 取一段源码：从签名所在位置到下一个同级 {@code \n    }} 为止，够做局部断言。 */
    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue("找不到片段: " + signature, start >= 0);
        int end = source.indexOf("\n    }", start);
        if (end < 0) end = Math.min(source.length(), start + 4000);
        return source.substring(start, end);
    }
}
