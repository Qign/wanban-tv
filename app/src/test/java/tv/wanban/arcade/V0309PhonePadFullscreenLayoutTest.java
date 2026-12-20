package tv.wanban.arcade;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;

/**
 * v0.3.0.9：手机手柄 H5「全屏铺满 + 左右分散自适应 + 去掉机身外框」的回归锁。
 *
 * <p>改造口径：
 * 1) 删掉固定 812 宽、圆角 24、居中 transform:scale 的「手机机身」外框，.stage 直接铺满视口；
 * 2) 尺寸与纵向坐标统一乘 s = min(vw/812, vh/375)，横向改成锚点分散：
 *    左组贴左边（data-gl → x*s）、右组贴右边（data-gr → vw-(812-x-w)*s）、中部按中心偏移（data-gc）；
 * 3) 页头 56*s 贴顶，手柄区在剩余高度内垂直居中，不贴边溢出；
 * 4) resize / orientationchange / visualViewport resize-scroll / fullscreenchange 都用 rAF 节流重算 fit()；
 * 5) 触摸热区随缩放同步变化（元素自身 left/top/width/height 真尺寸，不再依赖整体 scale）；
 * 6) WebSocket 协议、按键键名、轴上报、控制通道一律不动。
 *
 * <p>纯源码语义断言，不依赖 Android 运行时。
 */
public class V0309PhonePadFullscreenLayoutTest {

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

    /* ---------------- 一、去掉机身外框，铺满视口 ---------------- */

    @Test public void stageFillsViewportWithoutFrame() {
        String html = read(HANDHELD);
        assertFalse("不再固定 812x375 画布", html.contains("width:812px;height:375px;"));
        assertFalse("不再有 24 圆角机身", html.contains("border-radius:24px"));
        assertFalse("不再整块 transform:scale", html.contains("stage.style.transform"));
        assertFalse("不再用 scale() 字符串缩放", html.contains("transform: scale("));
        assertTrue("stage 铺满且无边框圆角阴影",
                html.contains(".stage{position:absolute;left:0;top:0;width:100%;height:100%;")
                        && html.contains("border:0;border-radius:0;box-shadow:none;"));
        assertTrue("底色铺满，不留外框留白", html.contains("background:#0F1319"));
        assertTrue("安全区仍由 env() 吃掉",
                html.contains("env(safe-area-inset-top") && html.contains("env(safe-area-inset-left"));
    }

    /* ---------------- 二、缩放与锚点分散 ---------------- */

    @Test public void scaleAndAnchorsSpreadAcrossWidth() {
        String html = read(HANDHELD);
        assertTrue("设计基准 812x375", html.contains("var DESIGN_W = 812;") && html.contains("var DESIGN_H = 375;"));
        assertTrue("页头设计高 56", html.contains("var HEAD_H = 56;"));
        assertTrue("等比缩放 s = min(vw/812, vh/375)",
                html.contains("scaleK = Math.min(w / DESIGN_W, h / DESIGN_H);"));
        assertTrue("缩放值写进 CSS 变量", html.contains("style.setProperty(\"--s\", String(s))"));
        assertTrue("左组锚左边缘", html.contains("el.style.left = (box.l * s) + \"px\";"));
        assertTrue("右组锚右边缘", html.contains("el.style.left = (w - box.r * s - ew) + \"px\";"));
        assertTrue("中部件锚中心", html.contains("el.style.left = (w / 2 + box.c * s - ew / 2) + \"px\";"));
        assertTrue("宽高随 s 缩放",
                html.contains("el.style.width = ew + \"px\";") && html.contains("el.style.height = (box.h * s) + \"px\";"));
        assertTrue("圆角随 s 缩放", html.contains("el.style.borderRadius = (box.rad * s) + \"px\";"));
        assertTrue("锚点来自 data-* 属性",
                html.contains("querySelectorAll(\"[data-gy]\")")
                        && html.contains("p + \"gl\"") && html.contains("p + \"gr\"") && html.contains("p + \"gc\""));
    }

    /* ---------------- 三、纵向：页头贴顶 + 手柄区居中 ---------------- */

    @Test public void headerSticksToTopAndPadCentersVertically() {
        String html = read(HANDHELD);
        assertTrue("页头高按 s 计算", html.contains("var headH = HEAD_H * s;"));
        assertTrue("垂直余量居中不贴边",
                html.contains("var padTop = headH + Math.max(0, (h - DESIGN_H * s) / 2);"));
        assertTrue("页头高度与整宽动态设置",
                html.contains("hdEl.style.width = w + \"px\";") && html.contains("hdEl.style.height = headH + \"px\";"));
        assertTrue("纵向按是否页头元素分段计算",
                html.contains("el.style.top = (box.y < HEAD_H ? box.y * s : padTop + (box.y - HEAD_H) * s) + \"px\";"));
        assertTrue("分割线随 s 贴页头底部", html.contains("lineEl.style.top = (HEAD_H - 1) * s + \"px\";"));
    }

    /* ---------------- 四、rAF 节流与全屏重算 ---------------- */

    @Test public void refitsOnResizeAndFullscreen() {
        String html = read(HANDHELD);
        assertTrue("rAF 节流", html.contains("function scheduleFit()")
                && html.contains("window.requestAnimationFrame(function () { fitRaf = 0; fit(); })"));
        assertTrue("监听 resize", html.contains("window.addEventListener(\"resize\", scheduleFit);"));
        assertTrue("监听 orientationchange",
                html.contains("window.addEventListener(\"orientationchange\", function () { scheduleFit(); setTimeout(fit, 160); });"));
        assertTrue("监听 visualViewport resize",
                html.contains("window.visualViewport.addEventListener(\"resize\", scheduleFit);"));
        assertTrue("监听 visualViewport scroll",
                html.contains("window.visualViewport.addEventListener(\"scroll\", scheduleFit);"));
        assertTrue("全屏切换后重算", html.contains("document.addEventListener(\"fullscreenchange\", scheduleFit);"));
        assertTrue("全屏进入/退出仍是同一套布局", html.contains("toggleFullscreen")
                && html.contains("exitFullscreen") && html.contains("enterFullscreen"));
    }

    /* ---------------- 五、触摸热区跟随缩放 ---------------- */

    @Test public void touchZonesFollowScale() {
        String html = read(HANDHELD);
        assertTrue("摇杆帽按 s 定位与缩放",
                html.contains("kg.el.style.left = (kg.x * s) + \"px\";")
                        && html.contains("kg.el.style.width = (kg.w * s) + \"px\";")
                        && html.contains("kg.el.style.height = (kg.h * s) + \"px\";"));
        assertTrue("摇杆帽位移直接按 px 换算，不再除以 scaleK",
                html.contains("knob.style.transform = \"translate(\" + kx.toFixed(2) + \"px,\" + ky.toFixed(2) + \"px) scale(\""));
        assertFalse("旧的 dx / k 换算已删除", html.contains("dx / k"));
        assertTrue("行程与热区按实际 rect 宽度算（自然跟随缩放）",
                html.contains("travel: (rect.width || 1) * ST_TRAVEL")
                        && html.contains("maxOrigin: (rect.width || 1) * ST_ORIGIN"));
        assertTrue("按键统一按 data-code 绑 pointer 事件",
                html.contains("document.querySelectorAll(\"[data-code]\")"));
    }

    /* ---------------- 六、业务协议零改动 ---------------- */

    @Test public void protocolAndBusinessLogicUntouched() {
        String html = read(HANDHELD);
        assertTrue("握手仍在", html.contains("send({ type: \"hello\", t: token"));
        assertTrue("按下键名不变", html.contains("send({ type: \"key\", code: code, action: \"down\" });"));
        assertTrue("抬起键名不变", html.contains("send({ type: \"key\", code: code, action: \"up\" });"));
        assertTrue("轴上报不变", html.contains("send({ type: \"axis\", x: Math.round(axisX * 1000) / 1000"));
        assertTrue("控制回执不变", html.contains("send({ type: \"control\", action: \"resume\" });"));
        assertTrue("心跳不变", html.contains("send({ type: \"ping\""));
        assertTrue("主动断开不变", html.contains("send({ type: \"bye\""));
        assertTrue("断线重连仍在", html.contains("scheduleReconnect"));
        assertTrue("页头不再有暂停按钮", !html.contains("getElementById(\"pauseKey\")"));
    }

    /* ---------------- 七、版本 ---------------- */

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
