package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.BeforeClass;
import org.junit.Test;
import tv.wanban.service.web.WebGameModule;

/**
 * v0.4.0.2 单元覆盖：21 号快手网页应用的「静音修复」与「显示分辨率锁定」改动的回退。
 *
 * <p>A 回退 —— 锁 1920 布局视口的常量、按 gameId 取视口宽度的方法、改写次数上限、
 * 改写 {@code meta[name=viewport]} 的脚本全部删除；桌面 UA 下宽视口与总览模式都关掉，
 * 容器完全不干预页面缩放，视口由站点自己的 meta 决定；
 * B 解除静音 —— 注入脚本仍把 video/audio 的 muted 解掉、volume 拉满，并盯住 SPA 新元素；
 * C 容器侧 —— 音量键仍按 gameId 钉到媒体流、注入只对桌面网页生效；
 * D 版本 —— 曾按住 0.4.0.2 / 47 不动，0.4.0.3 出包起接续为 0.4.0.3 / 48。
 *
 * <p>只测纯逻辑、常量与源码语义断言，不依赖 Android 运行时。
 */
public class V0402ChangesTest {

    private static final String SRC = "src/main/java/tv/wanban/arcade/";
    private static final String ACTIVITY = "src/main/java/tv/wanban/arcade/WebGameActivity.java";
    private static final String MODULE = "src/main/java/tv/wanban/service/web/WebGameModule.java";

    /* ---------------- A：视口锁定已整体回退 ---------------- */

    @Test public void scriptNoLongerTouchesViewport() {
        String js = WebGameModule.mediaGovernanceJs();
        assertFalse("不再改写 viewport meta", js.contains("viewport"));
        assertFalse("不再固定布局视口宽度与缩放比例", js.contains("initial-scale=1"));
        assertFalse("改写次数控制已删除", js.contains("LOCK_MAX"));
        assertFalse("不再新建 meta 元素", js.contains("document.createElement('meta')"));
    }

    @Test public void moduleDropsViewportLockApi() {
        String source = read(MODULE);
        assertFalse("视口宽度常量已删除", source.contains("DESKTOP_LAYOUT_WIDTH"));
        assertFalse("改写次数上限已删除", source.contains("VIEWPORT_REWRITE_LIMIT"));
        assertFalse("按 gameId 取视口宽度的方法已删除", source.contains("desktopLayoutWidth"));
        assertFalse("旧的治理脚本入口已删除", source.contains("desktopGovernanceJs"));
    }

    @Test public void desktopUaLeavesViewportToTheSite() {
        String body = methodBody(read(ACTIVITY),
                "private static void applyUserAgent(WebSettings settings, String gameId)");
        assertTrue("桌面 UA 分支按 gameId 判定", body.contains("WebGameModule.isDesktopUa(gameId)"));
        assertTrue("桌面 UA 下关掉宽视口", body.contains("settings.setUseWideViewPort(false)"));
        assertTrue("桌面 UA 下关掉总览模式", body.contains("settings.setLoadWithOverviewMode(false)"));
        assertTrue("其余网页应用仍打开宽视口", body.contains("settings.setUseWideViewPort(true)"));
        assertTrue("其余网页应用仍打开总览模式", body.contains("settings.setLoadWithOverviewMode(true)"));
    }

    /* ---------------- B：解除静音 ---------------- */

    @Test public void scriptUnmutesMedia() {
        String js = WebGameModule.mediaGovernanceJs();
        assertTrue("原生的 muted 属性也要摘掉", js.contains("el.defaultMuted=false"));
        assertTrue("运行期 muted 置 false", js.contains("if(el.muted){el.muted=false;}"));
        assertTrue("volume 拉满", js.contains("if(el.volume<1){el.volume=1;}"));
        assertTrue("属性残留一并移除", js.contains("removeAttribute('muted')"));
        assertTrue("只扫 video/audio", js.contains("tag!=='video'&&tag!=='audio'"));
    }

    @Test public void scriptOnlyResumesNeverStartedMedia() {
        String js = WebGameModule.mediaGovernanceJs();
        assertTrue("从头没播起来才自动 play", js.contains("if(el.paused&&!el.ended&&el.currentTime<0.05)"));
        assertTrue("play 的 rejection 要吞掉，避免控制台报错", js.contains("p.catch(function(){})"));
    }

    @Test public void scriptSurvivesSpaRewrite() {
        String js = WebGameModule.mediaGovernanceJs();
        assertTrue("SPA 换视频时新建的元素靠低频扫描补挂 observer",
                js.contains("setInterval(function(){if(document.hidden){return;}govern();},SCAN_MS)"));
        assertTrue("扫描间隔来自常量", js.contains("var SCAN_MS=1000"));
        assertEquals(1000, WebGameModule.MEDIA_SCAN_INTERVAL_MS);
        assertTrue("站点自己改回来时立刻纠正", js.contains("addEventListener('volumechange'"));
        assertTrue("重复注入不重复挂监听器", js.contains("if(window.__wanbanMediaReady){return;}"));
        assertFalse("不在 document 上挂 observer，避免整页 DOM 变动空转",
                js.contains("observe(document."));
    }

    @Test public void scriptWatchesOnlyMediaOwnNodesAndAttributes() {
        String js = WebGameModule.mediaGovernanceJs();
        assertTrue("逐个 video/audio 元素单独挂 observer",
                js.contains("el.__wbMo.observe(el,{childList:true,attributes:true,"));
        assertTrue("只盯 muted / volume / src 三个属性",
                js.contains("attributeFilter:['muted','volume','src']"));
        assertFalse("不开 subtree", js.contains("subtree:true"));
        assertTrue("同一个元素只挂一次", js.contains("el.__wbWatch"));
        assertTrue("自动 play 有次数上限，不跟手动暂停打架", js.contains("if(el.__wbPlay<PLAY_MAX)"));
        assertEquals(3, WebGameModule.MEDIA_PLAY_ATTEMPT_LIMIT);
    }

    /* ---------------- C：容器侧 ---------------- */

    @Test public void volumeKeysArePinnedToMediaStream() {
        String source = read(ACTIVITY);
        assertTrue("需要 AudioManager", source.contains("import android.media.AudioManager;"));
        String pin = methodBody(source, "private void applyVolumeStream(String id)");
        assertTrue("遥控器音量键钉到媒体流，页面才会有声",
                pin.contains("setVolumeControlStream(AudioManager.STREAM_MUSIC)"));
        assertTrue("按 gameId 判定，只对桌面 UA 的网页应用生效",
                pin.contains("WebGameModule.isDesktopUa(id)"));
        assertTrue("其余网页应用恢复系统默认流向，不改变行为",
                pin.contains("USE_DEFAULT_STREAM_TYPE"));
        assertTrue("onCreate 里等 gameId 定下来再设",
                methodBody(source, "protected void onCreate(Bundle savedInstanceState)")
                        .contains("applyVolumeStream(gameId)"));
        assertTrue("复用容器换了网页应用也要按新 gameId 重算",
                methodBody(source, "protected void onNewIntent(android.content.Intent intent)")
                        .contains("applyVolumeStream(gameId)"));
    }

    @Test public void mediaGovernanceIsInjectedOnlyForDesktopApps() {
        String source = read(ACTIVITY);
        String body = methodBody(source, "private void applyMediaGovernance(WebView view)");
        assertTrue("按声明治理档位 media-unmute 决定是否注入",
                body.contains("WebGameModule.hasGovernance(gameId, \"media-unmute\")"));
        assertTrue("非桌面网页直接返回", body.contains("view == null"));
        assertTrue(body.contains("evaluateJavascript"));
        assertTrue("首屏 DOM 就绪后注入",
                methodBody(source, "public void onPageFinished(WebView view, String pageUrl)")
                        .contains("applyMediaGovernance(view)"));
        assertTrue("复用容器换了网页应用也要重新治理",
                methodBody(source, "protected void onNewIntent(android.content.Intent intent)")
                        .contains("applyUserAgent"));
    }

    @Test public void moduleStillDeclaresTheScriptForBothSides() {
        assertTrue("脚本正文放在纯 Java 层，单测才读得到",
                read(MODULE).contains("static String mediaGovernanceJs()"));
        assertTrue("Activity 侧只留转发入口",
                read(ACTIVITY).contains("static String mediaGovernanceJs()"));
    }

    /* ---------------- D：版本 ---------------- */

    @Test public void versionBumpedTo0405() {
        String gradle = read("build.gradle.kts");
        /* 0.4.0.1..0.4.0.8 按第 4 位递增规则逐版升号；0.5.0 / 54 转正式版收口；
         * 0.5.0.1 / 55 是去数字槽位重构的 Beta 测试包；0.5.0.2 / 56 是在线网页应用迁 webapps.json；
         * 0.5.0.3 / 57 是分发小应用在线更新；0.5.0.4 / 58 是默认收藏只留内置离线 22 号；
         * 0.5.1 / 59 转正式版收口（0.5.0.1~0.5.0.4 全部 Beta 改动 + 手机虚拟按键 v0.4.1/v0.4.2）；
         * 0.5.2.1 / 60 是 Beta 测试包：虚拟按键指针锁定 + 激进 A/B（120u/108u）+ 插件通道（手机手柄 H5）+ 设置扩展与插件分类；
         * 0.5.2.2 / 61 是 Beta 测试包：虚拟手柄标准 Android 手柄协议（DPAD_* / A/B/X/Y / L1/R1/L2/R2 / START/SELECT/BACK，
         * 按键由 input 声明决定）+ pad-layout 布局参数包（设置 › 扩展与插件）+ M 键连发修饰；
         * 0.5.2.3 / 62 是 Beta 测试包：连发改由分发声明 input.turbo 给出（宿主不再识别 KIND_FC）、
         * pad-layout 升 v2 多样式（顶部切换键，默认左摇杆）、暂停面板移除「按键样式」、
         * 连发视觉改为 M 键外圈提示色 + 连发键右上角小点、取消窗口常亮跟随系统自动休眠。 */
        assertFalse("0.4.0.8 已由 0.5.0 接续", gradle.contains("appVersionName = \"0.4.0.8\""));
        assertFalse("0.5.1 已由 0.5.2.1 接续", gradle.contains("appVersionName = \"0.5.1\""));
        assertFalse("0.5.2.1 已由 0.5.2.2 接续", gradle.contains("appVersionName = \"0.5.2.1\""));
        assertFalse("0.5.2.2 已由 0.5.2.3 接续", gradle.contains("appVersionName = \"0.5.2.2\""));
        assertFalse("0.5.2.3 已由 0.5.2.4 接续", gradle.contains("appVersionName = \"0.5.2.3\""));
        assertFalse("0.5.2.4 已由 0.5.2.5 接续", gradle.contains("appVersionName = \"0.5.2.4\""));
        assertFalse("0.5.2.5 已由 0.5.2.6 接续", gradle.contains("appVersionName = \"0.5.2.5\""));
        assertFalse("0.5.2.6 已由 0.5.2.7 接续", gradle.contains("appVersionName = \"0.5.2.6\""));
        assertFalse("0.5.2.7 已由 0.5.2.8 接续", gradle.contains("appVersionName = \"0.5.2.7\""));
        assertFalse("0.5.2.8 已由 0.5.2.9 接续", gradle.contains("appVersionName = \"0.5.2.8\""));
        assertFalse("0.5.2.9 已由 0.5.2.10 接续", gradle.contains("appVersionName = \"0.5.2.9\""));
        assertFalse("0.5.2.10 已由 0.5.3 正式版接续", gradle.contains("appVersionName = \"0.5.2.10\""));
        assertFalse("0.5.3 正式版已由测试包接续", gradle.contains("appVersionName = \"0.5.3\""));
        assertFalse("0.5.3.1 测试包已由 0.5.3.2 接续", gradle.contains("appVersionName = \"0.5.3.1\""));
        assertFalse("0.5.3.2 测试包已由 0.5.3.3 接续", gradle.contains("appVersionName = \"0.5.3.2\""));
        assertFalse("0.5.3.3 测试包已由 0.5.3.4 本地包接续", gradle.contains("appVersionName = \"0.5.3.3\""));
        assertFalse("0.5.3.4 本地包已由 0.5.4 正式版接续", gradle.contains("appVersionName = \"0.5.3.4\""));
        assertTrue("versionName 升到测试包 0.5.5.12", gradle.contains("appVersionName = \"0.5.5.12\""));
        assertFalse("0.5.5 正式版已由 0.5.5.10 测试包接续", gradle.contains("appVersionName = \"0.5.5\""));
        assertFalse("0.5.5.1 本地包已由 0.5.5.10 接续", gradle.contains("appVersionName = \"0.5.5.1\""));
        assertFalse("0.5.5.2 本地包已由 0.5.5.10 接续", gradle.contains("appVersionName = \"0.5.5.2\""));
        assertFalse("0.5.5.3 本地包已由 0.5.5.10 接续", gradle.contains("appVersionName = \"0.5.5.3\""));
        assertFalse("0.5.5.4 本地包已由 0.5.5.10 接续", gradle.contains("appVersionName = \"0.5.5.4\""));
        assertFalse("0.5.5.5 本地包已由 0.5.5.10 接续", gradle.contains("appVersionName = \"0.5.5.5\""));
        assertFalse("0.5.5.6 测试包已由 0.5.5.10 接续", gradle.contains("appVersionName = \"0.5.5.6\""));
        assertFalse("0.5.5.7 测试包已由 0.5.5.10 接续", gradle.contains("appVersionName = \"0.5.5.7\""));
        assertFalse("0.5.5.8 测试包已由 0.5.5.10 接续", gradle.contains("appVersionName = \"0.5.5.8\""));
        Matcher matcher = Pattern.compile("appVersionCode\\s*=\\s*(\\d+)").matcher(gradle);
        assertTrue("能读到 versionCode", matcher.find());
        assertEquals("versionCode 升到 90", 90, Integer.parseInt(matcher.group(1)));
        assertFalse("不能残留 86 的 versionCode", gradle.contains("appVersionCode = 86"));
        assertFalse("不能残留 84 的 versionCode", gradle.contains("appVersionCode = 84"));
        assertFalse("不能残留 83 的 versionCode", gradle.contains("appVersionCode = 83"));
        assertFalse("不能残留 77 的 versionCode", gradle.contains("appVersionCode = 77"));
        assertFalse("不能残留 76 的 versionCode", gradle.contains("appVersionCode = 76"));
        assertFalse("不能残留 70 的 versionCode", gradle.contains("appVersionCode = 70"));
        assertFalse("不能残留 71 的 versionCode", gradle.contains("appVersionCode = 71"));
        assertFalse("不能残留 72 的 versionCode", gradle.contains("appVersionCode = 72"));
        assertFalse("不能残留 73 的 versionCode", gradle.contains("appVersionCode = 73"));
        assertFalse("不能残留 74 的 versionCode", gradle.contains("appVersionCode = 74"));
        assertFalse("不能残留 65 的 versionCode", gradle.contains("appVersionCode = 65"));
        assertFalse("不能残留 66 的 versionCode", gradle.contains("appVersionCode = 66"));
        assertFalse("不能残留 67 的 versionCode", gradle.contains("appVersionCode = 67"));
        assertFalse("不能残留 68 的 versionCode", gradle.contains("appVersionCode = 68"));
        assertFalse("不能残留 69 的 versionCode", gradle.contains("appVersionCode = 69"));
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

    @BeforeClass public static void installWebApps() { TestWebApps.install(); }
}
