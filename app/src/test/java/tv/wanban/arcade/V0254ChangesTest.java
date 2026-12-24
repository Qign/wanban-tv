package tv.wanban.arcade;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.core.hall.HallModel;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.hall.HallConsistencyCheck;
import tv.wanban.core.hall.PauseDialog;
import tv.wanban.service.nes.NesGameModule;
import tv.wanban.service.web.WebGameModule;

/**
 * v0.2.5.4 unit coverage: Flappy Bird 下架、默认收藏缩到三款、电视暂停面板不再露出摇杆开关。
 *
 * <p>0.2.5.3 那版把 Flappy Bird（id 17）挂上了网页游戏路由，实测打开是黑屏。
 * 这一版把它摘掉，但 id 必须永久作废——不能顺手让下一个新游戏复用 17，
 * 否则老玩家收藏里残留的 17 会静默变成另一款游戏。
 */
public class V0254ChangesTest {

    @Test public void flappyBirdIsRetiredAndNeverReused() {
        /* v0.5.0：id 改为字符串，旧数字号段与 isRetired 一起删除；下线的 id 只是不在册。 */
        assertArrayEquals("网页栏目为小恐龙 / GamesOnTV / Surf / 快手 / 节奏接物",
                new String[]{WebGameModule.DINO_ID, WebGameModule.GAMES_ON_TV_ID,
                        WebGameModule.SURF_ID, WebGameModule.KUAISHOU_ID, WebGameModule.RHYTHM_TV_ID},
                WebGameModule.ids());
        assertFalse("下线的 Flappy 不能再被当成网页游戏打开", WebGameModule.isWeb("tv.wanban.web.flappy"));
        assertFalse("下线的 Flappy 不能再走 NES 路由", NesGameModule.isNes("tv.wanban.web.flappy"));
        assertNull("大厅里不该再有 Flappy Bird 的卡片", GameRegistry.get().find("tv.wanban.web.flappy"));
    }

    @Test public void hallLostExactlyOneSlot() {
        /* v0.4.0.3：上界到 22（节奏接物），作废 17 / 19 / 20，加上下线的内置 FC 14 / 15，实际 17 行。
           v0.4.0.5：10 迷宫追逐移出宿主（改为 wanban-apps 渠道 DEX 小应用），实际 16 行。
           v0.4.2：内置 Java 小游戏 1-8 / 11-13 整体移出主包，只剩 5 款网页应用（9 / 16 / 18 / 21 / 22）。 */
        /* 0.5.0.1：在线 4 款网页应用迁到 wanban-apps/webapps.json，宿主内置下限只剩离线 22 号；
           夹具已安装 webapps.json（4 条在线）+ 内置 1 条离线 = 5 张卡。 */
        assertEquals(1, HallConsistencyCheck.EXPECTED_ROWS);
        assertEquals(5, GameCatalog.slots());
        assertEquals(5, GameRegistry.get().all().size());
        assertTrue("自检必须干净，否则开局大厅挂红条", HallConsistencyCheck.problems().isEmpty());
    }

    @Test public void defaultFavouriteIsOnlyTheBuiltInOfflineGame() {
        HallModel hall = new HallModel(null);
        assertEquals("0.5.0.4 起默认收藏只留宿主内置离线 22 号；在线网页应用走渠道清单、不再默认收藏", 1,
                hall.favorites().size());
        assertTrue("收藏里缺少内置离线 22 号", hall.isFavorite(WebGameModule.RHYTHM_TV_ID));
        for (String id : new String[]{WebGameModule.DINO_ID, WebGameModule.GAMES_ON_TV_ID,
                WebGameModule.SURF_ID, WebGameModule.KUAISHOU_ID}) {
            assertFalse("渠道网页应用不该被默认收藏：" + id, hall.isFavorite(id));
        }
        assertFalse(hall.isFavorite("tv.wanban.web.flappy"));
        assertFalse("已移出的五子棋当然不是默认收藏", hall.isFavorite("tv.wanban.java.gomoku"));
        assertEquals("tv.wanban.web.rhythm-tv", hall.persist());
    }

    @Test public void favoritesRoundTripAsStringIds() {
        /* C-01：收藏存字符串 id 逗号串；内测期不做旧 int 串迁移。 */
        HallModel hall = new HallModel("tv.wanban.web.surf,tv.wanban.maze");
        assertEquals(2, hall.favorites().size());
        assertTrue(hall.isFavorite(WebGameModule.SURF_ID));
        assertTrue("尚未安装/注册的小应用 id 也照存，由展示层过滤", hall.isFavorite("tv.wanban.maze"));
        assertFalse(hall.isFavorite(WebGameModule.DINO_ID));
        assertEquals("tv.wanban.web.surf,tv.wanban.maze", hall.persist());
    }

    @Test public void emptyStoredFavoritesStayEmpty() {
        HallModel hall = new HallModel("");
        assertTrue("用户清空过收藏要尊重为空", hall.favorites().isEmpty());
        assertFalse(hall.isFavorite(WebGameModule.SURF_ID));
    }

    @Test public void threeWebGamesKeepTheirOwnConfirmKeys() {
        assertArrayEquals(new String[]{WebGameModule.KEY_ENTER},
                WebGameModule.confirmKeys(WebGameModule.GAMES_ON_TV_ID));
        assertArrayEquals(new String[]{WebGameModule.KEY_SPACE},
                WebGameModule.confirmKeys(WebGameModule.SURF_ID));
        assertArrayEquals("小恐龙的行为不能跟着变",
                new String[]{WebGameModule.KEY_SPACE},
                WebGameModule.confirmKeys(WebGameModule.DINO_ID));
    }

    @Test public void pausePanelPutsBothPadCellsOnPhoneLayoutOnly() {
        PauseDialog dialog = new PauseDialog();
        dialog.open();
        dialog.setPad(true, true, true, false);
        /* v0.2.6.4（1220 反馈 6）：电视版虚拟按键整套删除，两格在电视布局上都不该出现。 */
        assertFalse("电视上没有按键样式切换", dialog.cellEnabled(PauseDialog.CELL_PAD_STYLE));
        assertFalse("电视上没有虚拟按键开关", dialog.cellEnabled(PauseDialog.CELL_PAD));
        assertTrue("电视上这两格按空格处理", dialog.isEmpty(PauseDialog.CELL_PAD));
        dialog.setPad(true, true, true, true);
        assertTrue("手机版仍能切方向键/摇杆", dialog.cellEnabled(PauseDialog.CELL_PAD_STYLE));
        assertTrue("手机版仍能开关虚拟按键", dialog.cellEnabled(PauseDialog.CELL_PAD));
        dialog.setPad(false, false, false, true);
        assertEquals("虚拟按键 关", dialog.labelOf(PauseDialog.CELL_PAD));
        dialog.setPad(true, false, true, true);
        assertEquals("虚拟按键 开", dialog.labelOf(PauseDialog.CELL_PAD));
    }

    @BeforeClass public static void installWebApps() { TestWebApps.install(); }
}
