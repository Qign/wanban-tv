package tv.wanban.core.hall;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 小应用在线更新：介绍卡「可更新」态的按钮顺序、文案与焦点收敛。 */
public class DownloadIntroCardUpdateTest {
    @Test public void updatableOffersUpdateEnterFavoriteClose() {
        int[] actions = DownloadIntroCard.actionsFor(HallCardText.UPDATABLE);
        assertEquals(4, actions.length);
        assertEquals(DownloadIntroCard.ACT_UPDATE, actions[0]);
        assertEquals(DownloadIntroCard.ACT_ENTER, actions[1]);
        assertEquals(DownloadIntroCard.ACT_FAVORITE, actions[2]);
        assertEquals(DownloadIntroCard.ACT_CLOSE, actions[3]);
        assertEquals("立即更新", DownloadIntroCard.label(DownloadIntroCard.ACT_UPDATE, false));
        assertTrue("更新态文案要说明保留存档",
                DownloadIntroCard.statusLine(HallCardText.UPDATABLE, 0, "").contains("保留存档"));
        String versions = DownloadIntroCard.statusLine(HallCardText.UPDATABLE, 0, "", "0.1.0", "0.1.1");
        assertTrue("详情卡要写明已装版本与目标版本", versions.contains("v0.1.0") && versions.contains("v0.1.1"));
        assertTrue("版本行也要说明保留存档", versions.contains("保留存档"));
        assertTrue("更新失败要带原因",
                DownloadIntroCard.statusLine(HallCardText.UPDATABLE, 0, "网络不可用").contains("网络不可用"));
    }

    @Test public void updatableSyncAndFocusClamp() {
        DownloadIntroCard card = new DownloadIntroCard();
        card.open("tv.wanban.demo", HallCardText.UPDATABLE);
        assertEquals(HallCardText.UPDATABLE, card.state());
        assertEquals(DownloadIntroCard.ACT_UPDATE, card.activate());
        card.focus(3);
        /* 更新完成后切到 READY（3 个按钮），原焦点落回最后一个，不越界。 */
        card.sync(HallCardText.READY, 0, "");
        assertEquals(2, card.focused());
    }
}
