package tv.wanban.arcade;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import tv.wanban.core.settings.SettingsPage;

import static org.junit.Assert.*;

/**
 * 直播源单选收口（D-065 后续）：多个直播源不再暗示叠加，只有默认源生效，其余为备选；
 * 同时修复「内置直播源关闭后仍回落远程清单 / 内置兜底」的问题。
 */
public class LiveSingleSourceTest {

    @Test public void liveCopyStatesSingleDefaultSource() {
        assertTrue(SettingsPage.SRC_SUMMARY_LIVE.contains("当前生效直播源"));
        assertTrue(SettingsPage.SRC_SUMMARY_LIVE.contains("其余为备选"));
        assertTrue(SettingsPage.SRC_LIST_LIVE.contains("仅默认源生效"));
        assertEquals("默认 · 生效中", SettingsPage.liveSourceStatus(true, true, true));
        assertEquals("备选 · 未生效", SettingsPage.liveSourceStatus(true, true, false));
        assertEquals("已停用", SettingsPage.liveSourceStatus(true, false, false));
        assertTrue(SettingsPage.sourceMeta("live", false, true, "cl-1", true).contains("设为默认后生效"));
        assertFalse(SettingsPage.sourceMeta("live", false, true, "cl-1", true).contains("可关闭"));
    }

    @Test public void settingsScreenCountsOnlyDefaultLiveSource() throws Exception {
        String screen = read("app/src/main/java/tv/wanban/core/settings/SettingsScreen.java");
        String summary = methodBody(screen, "private void drawSrcSummary(Canvas c)");
        assertTrue("直播源摘要只统计生效的默认源",
                summary.contains("srcTab == 1 ? (e.enabled && e.isDefault) : e.enabled"));
        String list = methodBody(screen, "private void drawSrcList(Canvas c)");
        assertTrue("直播源行用单选状态文案", list.contains("SettingsPage.liveSourceStatus("));
        assertTrue("直播源备选不用成功色",
                list.contains("(srcTab == 1 ? (e.enabled && e.isDefault) : e.enabled)"));
    }

    @Test public void sourceStoreUsesSingleSelectSemanticsForLive() throws Exception {
        String store = read("app/src/main/java/tv/wanban/service/market/SourceStore.java");
        String setDefault = methodBody(store, "public synchronized Result setDefault(String type, String id)");
        assertTrue("直播源设为默认可隐式启用", setDefault.contains("if (!SourceRules.isLive(type))"));
        assertTrue("隐式启用也落盘", setDefault.contains("persist()"));
        String activate = methodBody(store, "public synchronized Result activateRow(String type, String id)");
        assertTrue("直播源行主键走单选分支", activate.contains("if (SourceRules.isLive(type))"));
        assertTrue("非默认行直接设为默认", activate.contains("if (!entry.isDefault) return setDefault(type, id);"));
        String custom = methodBody(store, "public String customLiveDefaultUrl()");
        assertTrue("只取一个默认自定义源", custom.contains("if (e.isDefault && !e.builtin) return e.url;"));
    }

    @Test public void liveActivityRespectsBuiltinSwitchAndNeverMergesSources() throws Exception {
        String live = read("app/src/main/java/tv/wanban/arcade/LiveProbeActivity.java");
        String resolve = methodBody(live, "private String resolveSource()");
        assertTrue("自定义默认源优先且只返回一个地址", resolve.contains("return custom;"));
        assertTrue("内置源关闭时不回落内置清单",
                resolve.contains("if (!store.liveBuiltinEnabled() || !store.hasEnabledLive()) return \"\";"));
        String load = methodBody(live, "private void loadSource()");
        assertTrue("仍只拉单个 m3u 源", load.contains("String source = resolveSource();"));
        assertFalse("不做多源拉取合并", load.contains("parseM3uAll") || load.contains("for (String url :"));
    }

    @Test public void phoneHubUsesSingleSelectCopyAndDefaultField() throws Exception {
        String hub = read("app/src/main/assets/www/hub.html");
        assertTrue("首页说明仅默认源生效", hub.contains("仅默认源生效，其余为备选"));
        assertTrue("列表副标题提示切换方式", hub.contains("点「设为默认」切换"));
        assertTrue("读取 SourceHub 的 default 字段", hub.contains("e.default || e.isDefault"));
        assertTrue("备选文案", hub.contains("备选 · 未生效"));
        String toggle = methodBody(hub, "function toggleSrc(id)");
        assertTrue("直播源点击切默认或停用", toggle.contains("sendHub(\"default\"") && toggle.contains("sendHub(\"toggle\""));
        String render = methodBody(hub, "function renderList()");
        assertTrue("仅默认源亮起", render.contains("var active = live ? (e.enabled && isDef) : e.enabled;"));
    }

    private static String read(String path) throws Exception {
        String stripped = path.startsWith("app/") ? path.substring(4) : path;
        for (String base : new String[] {"", "app/"}) {
            File f = new File(base + stripped);
            if (f.isFile()) return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        }
        throw new IllegalStateException("找不到源文件：" + path);
    }

    private static String methodBody(String source, String signature) {
        int from = source.indexOf(signature);
        if (from < 0) throw new IllegalStateException("找不到方法：" + signature);
        int depth = 0;
        for (int i = source.indexOf('{', from); i < source.length(); i++) {
            char ch = source.charAt(i);
            if (ch == '{') depth++;
            else if (ch == '}' && --depth == 0) return source.substring(from, i + 1);
        }
        throw new IllegalStateException("方法未闭合：" + signature);
    }
}
