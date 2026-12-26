package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.BeforeClass;
import org.junit.Test;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.hall.HallModel;
import tv.wanban.core.settings.SettingsScreen;
import tv.wanban.service.update.GitHubUpdater;
import tv.wanban.service.update.UpdateCenter;

/**
 * v0.2.6.8（0.2.6.7 反馈 1/2）：
 * 1 返回键回顶时焦点一起收回到第一行（方案 A，列沿用 {@code displayColumn}）；
 * 2 检查更新改成真去 GitHub 查 latest release，只提示不跳转，失败不许冒充「已是最新」。
 * <p>只测纯逻辑、常量与源码语义断言，不依赖 Android 运行时与真实网络。
 */
public class V0268ChangesTest {

    private static final String SRC = "src/main/java/tv/wanban/arcade/";
    private static final String ARCADE_VIEW = "src/main/java/tv/wanban/core/hall/ArcadeView.java";
    private static final String HALL_MODEL = "src/main/java/tv/wanban/core/hall/HallModel.java";
    private static final String UPDATER = "src/main/java/tv/wanban/service/update/GitHubUpdater.java";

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

    private static HallModel hall(String favorites, String[] mineIds) {
        HallModel model = new HallModel(favorites);
        model.setTab(HallModel.TAB_MINE);
        model.setMineIds(mineIds);
        return model;
    }

    /* ---------- 反馈 1：回顶时焦点一起回到第一行 ---------- */

    @Test public void backToTopMovesFocusTogether() {
        String back = methodBody(read(ARCADE_VIEW), "private boolean handleHallBack()");
        int reset = back.indexOf("menuScroll = 0f");
        int focus = back.indexOf("hall.focusFirstRow()");
        assertTrue("回顶仍然先清滚动量", reset >= 0);
        assertTrue("回顶顺手把焦点收回第一行", focus > reset);
    }

    @Test public void focusFirstRowKeepsTheColumn() {
        /* 收藏占第一行两格，其余 13 张排在后面的节；即便滑到最后一节深处，也回「页面第一行」。 */
        HallModel model = hall("tv.wanban.web.dino,tv.wanban.web.gamesontv",
                new String[] {"tv.wanban.web.dino", "tv.wanban.web.gamesontv",
                        "a1", "a2", "a3", "a4", "a5", "a6", "a7", "a8", "a9", "a10", "a11", "a12", "a13"});

        /* 1) 页面第一行放得下该列：列号严格保持。 */
        model.setCardIndex(3);
        int column = model.displayColumn(model.cardIndex());
        assertTrue("前置条件：焦点避开页面第一行", model.displayRow(model.cardIndex()) > 0);
        model.focusFirstRow();
        assertEquals("回到页面第一行", 0, model.displayRow(model.cardIndex()));
        assertEquals("列沿用回顶前那一列", column, model.displayColumn(model.cardIndex()));
        assertEquals("落在页面第一行同一列", 0 + column, model.cardIndex());

        /* 2) 滑进后面很深的节（模拟市场「其他」深处）：也回页面第一行，不留在后面那节。 */
        model.setCardIndex(13);
        assertTrue("前置条件：焦点在后面节深处", model.cardIndex() >= 10);
        model.focusFirstRow();
        assertEquals("深层返回也回页面第一行", 0, model.displayRow(model.cardIndex()));
        assertEquals("第一行只有两格时夹紧到该行末张", 1, model.cardIndex());
    }

    @Test public void focusFirstRowFallsBackWhenTheColumnIsEmpty() {
        /* 第一行只有 1 张 → 第一行只有第 0 列，其余列是空位。 */
        HallModel model = hall("tv.wanban.web.dino",
                new String[] {"tv.wanban.web.dino",
                        "a1", "a2", "a3", "a4", "a5", "a6", "a7", "a8", "a9", "a10", "a11"});
        model.setCardIndex(5);
        int col = model.displayColumn(model.cardIndex());
        assertTrue("前置条件：焦点避开页面第一行", model.displayRow(model.cardIndex()) > 0);
        assertEquals(4, col);

        model.focusFirstRow();

        /* 0.5.2.8：回「页面第一行」；该列在第一行是空位时退到第一行最后一张（第 0 列）。 */
        assertEquals("退到第一行第 0 列", 0, model.cardIndex());
        assertEquals("落在页面第一行", 0, model.displayRow(model.cardIndex()));
        assertEquals("列夹紧到第一行有效列", 0, model.displayColumn(model.cardIndex()));
    }

    @Test public void focusResetDoesNotStealTheTabFocusRule() {
        String model = read(HALL_MODEL);
        String focus = methodBody(model, "void focusFirstRow()");
        assertFalse("回顶只管卡片焦点，别把焦点送进 tab 区", focus.contains("tabFocused"));

        String up = methodBody(model, "void moveUp()");
        int rowZero = up.indexOf("row > 0");
        int toTab = up.lastIndexOf("tabFocused = true");
        assertTrue("「第一行再按 ↑ 才进 tab」的兜底语义保持在 row > 0 分支之后", rowZero >= 0 && toTab > rowZero);
    }

    /* ---------- 反馈 2：真联网查最新版本 ---------- */

    @Test public void versionCompareUsesNumericSegments() {
        assertTrue("远端 0.2.6 < 本地 0.2.6.8：缺位补 0，判本地更新",
                GitHubUpdater.compareDigits(GitHubUpdater.parse("v0.2.6"),
                        GitHubUpdater.parse("0.2.6.8")) < 0);
        assertTrue("远端 0.2.9 > 本地 0.2.6.8",
                GitHubUpdater.compareDigits(GitHubUpdater.parse("v0.2.9"),
                        GitHubUpdater.parse("0.2.6.8")) > 0);
        assertEquals("0.2.6 与 v0.2.6 视为同一版",
                0, GitHubUpdater.compareDigits(GitHubUpdater.parse("0.2.6"),
                        GitHubUpdater.parse("v0.2.6")));
        assertTrue("v1 比 0.9.9 新",
                GitHubUpdater.compareDigits(GitHubUpdater.parse("v1"),
                        GitHubUpdater.parse("0.9.9")) > 0);
        assertNull("解析不出来的 tag 不算新版", GitHubUpdater.parse("latest"));
    }

    @Test public void failureNeverPretendsToBeLatest() throws Exception {
        String failed = GitHubUpdater.statusText("0.2.6.8", GitHubUpdater.Result.failed());
        assertEquals("网络异常要明说", GitHubUpdater.TEXT_FAILED, failed);
        assertFalse("失败时严禁退回「已是最新」", failed.contains("已是最新"));

        String latest = GitHubUpdater.statusText("0.2.6.8", GitHubUpdater.Result.of("0.2.6.8", "v0.2.6.8"));
        assertTrue("同版本才提示已是最新", latest.contains("已是最新"));

        GitHubUpdater.Result newer = GitHubUpdater.Result.of("0.2.5.8", "v0.2.6");
        assertNotNull(newer);
        assertTrue("远端更新要报版本号", newer.newer);
        assertEquals("提示文案带版本号", "发现新版本 v0.2.6",
                GitHubUpdater.statusText("0.2.5.8", newer));

        assertEquals("从 release JSON 里抠出 tag_name", "v0.2.6",
                GitHubUpdater.tagNameOf("{\"tag_name\":\"v0.2.6\",\"name\":\"0.2.6\"}"));
        assertTrue("完全没有版本号的 tag 算失败", GitHubUpdater.Result.of("0.2.5.8", "latest").failed);
        assertTrue("JSON 里没有 tag_name 也算失败",
                GitHubUpdater.Result.of("0.2.5.8", GitHubUpdater.tagNameOf("{\"name\":\"x\"}")).failed);
    }

    @Test public void checkUpdateRunsInBackgroundAndDedupes() {
        String updater = read(UPDATER);
        assertTrue("查的是 GitHub latest release",
                updater.contains("api.github.com/repos/Qign/wanban-tv/releases/latest"));
        assertTrue("GitHub 要求带 User-Agent", updater.contains("setRequestProperty(\"User-Agent\""));
        assertTrue("必须有超时，别让用户干等", updater.contains("setConnectTimeout(TIMEOUT_MS)")
                && updater.contains("TIMEOUT_MS = 6000"));
        assertTrue("单线程池", updater.contains("newSingleThreadExecutor"));
        assertTrue("在途标记挡住重复按键", updater.contains("compareAndSet(false, true)"));

        /* v0.4.2：检查更新从设置页行内联逻辑收进 UpdateCenter，页面只订阅状态。 */
        String center = read("src/main/java/tv/wanban/service/update/UpdateCenter.java");
        assertTrue("检查更新跑在后台单线程池", center.contains("newSingleThreadExecutor"));
        assertTrue("失败不冒充最新", center.contains("toFailed(") && !center.contains("toLatest(GitHubUpdater.TEXT_FAILED"));
        String screen = read("src/main/java/tv/wanban/core/settings/SettingsScreen.java");
        assertTrue("设置页「检查更新」按键落到 UpdateCenter", screen.contains("center.checkNow()"));
        assertFalse("更新页不弹窗，只画在页内", screen.contains("AlertDialog"));
    }

    @BeforeClass public static void installWebApps() { TestWebApps.install(); }
}
