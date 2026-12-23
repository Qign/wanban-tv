package tv.wanban.arcade;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.hall.HallConsistencyCheck;
import tv.wanban.service.web.WebGameModule;
import tv.wanban.apps.builtin.RemoteGameModule;

/**
 * v0.4.0.1 unit coverage：新增 21 号「快手」——快手 PC 网页版（{@code /new-reco}）。
 *
 * <p>这款与前三款网页应用只有一处根本差异：<b>UA 必须是桌面 Chrome</b>。移动 UA 下快手会把
 * 推荐流入口判成移动站，直接甩到"下载 App"落地页，所以 UA 从全局唯一改成按 gameId 取，
 * 这里把"21 桌面 / 其余移动"两条线都钉住，防止以后又被人合并回一条。
 */
public class V0401ChangesTest {

    @Test public void kuaishouReportsAsDesktopChrome() {
        assertEquals("快手 PC 版必须按电脑浏览器上报",
                WebGameModule.USER_AGENT_DESKTOP, WebGameModule.userAgentOf(WebGameModule.KUAISHOU_ID));
        assertTrue("桌面 UA 得有 Windows 段",
                WebGameModule.USER_AGENT_DESKTOP.contains("Windows NT 10.0"));
        assertFalse("桌面 UA 不能带 Mobile 段",
                WebGameModule.USER_AGENT_DESKTOP.contains("Mobile"));
        assertTrue(WebGameModule.isDesktopUa(WebGameModule.KUAISHOU_ID));
    }

    @Test public void theOtherThreeWebAppsKeepTheMobileUa() {
        for (String id : new String[]{WebGameModule.DINO_ID, WebGameModule.GAMES_ON_TV_ID,
                WebGameModule.SURF_ID}) {
            assertEquals("app " + id + " 的 UA 不能跟着变",
                    WebGameModule.USER_AGENT, WebGameModule.userAgentOf(id));
            assertFalse("app " + id + " 不是桌面 UA", WebGameModule.isDesktopUa(id));
        }
    }

    @Test public void entryIsThePcRecommendFeed() {
        assertEquals("https://www.kuaishou.com/new-reco", WebGameModule.url(WebGameModule.KUAISHOU_ID));
        assertEquals("快手", WebGameModule.title(WebGameModule.KUAISHOU_ID));
        assertTrue(WebGameModule.isWeb(WebGameModule.KUAISHOU_ID));
    }

    @Test public void retiredIdsStayBuried() {
        /* v0.5.0：号段与 isRetired 已删除；作废的旧站点 id 只是不在册（无 url、无注册条目）。 */
        for (String id : new String[]{"tv.wanban.web.douyin", "tv.wanban.web.kuaishou-old", "tv.wanban.web.flappy"}) {
            assertFalse(id + " 不能被当成网页应用", WebGameModule.isWeb(id));
            assertNull(id + " 不该再注册进大厅", GameRegistry.get().find(id));
        }
    }

    @Test public void hostsCoverTheSiteAndItsCdn() {
        assertTrue(WebGameModule.allowsHost(WebGameModule.KUAISHOU_ID, "www.kuaishou.com"));
        assertTrue("扫码登录走 passport 子域", WebGameModule.allowsHost(WebGameModule.KUAISHOU_ID, "passport.kuaishou.com"));
        assertTrue("封面/头像走 CDN 子域", WebGameModule.allowsHost(WebGameModule.KUAISHOU_ID, "p1.a.yximgs.com"));
        assertFalse("站外域名一律拦掉", WebGameModule.allowsHost(WebGameModule.KUAISHOU_ID, "evil.example.com"));
        assertFalse("快手的白名单不能污染别的应用",
                WebGameModule.allowsHost(WebGameModule.DINO_ID, "www.kuaishou.com"));
    }

    @Test public void kuaishouHasACardAndItsOwnConfirmKey() {
        GameMetadata meta = GameRegistry.get().find(WebGameModule.KUAISHOU_ID);
        assertNotNull("21 必须注册进注册表", meta);
        assertEquals("快手", meta.name);
        assertEquals("快", meta.icon);
        assertEquals("网页应用沿用 RemoteGameModule 路由", RemoteGameModule.class, meta.module);
        assertTrue("21 必须在大厅里有卡片", GameCatalog.slotOfGame(WebGameModule.KUAISHOU_ID) >= 0);
        assertArrayEquals("确认键 = 下一条", new String[]{WebGameModule.KEY_DOWN},
                WebGameModule.confirmKeys(WebGameModule.KUAISHOU_ID));
        assertEquals("ArrowDown", WebGameModule.confirmHint(WebGameModule.KUAISHOU_ID));
    }

    @Test public void selfCheckStaysClean() {
        assertTrue("注册表 / 槽位 / 网页应用表三处常量都已跟着 21 走，自检不该再报问题："
                        + HallConsistencyCheck.problems(),
                HallConsistencyCheck.problems().isEmpty());
    }

    @BeforeClass public static void installWebApps() { TestWebApps.install(); }
}
