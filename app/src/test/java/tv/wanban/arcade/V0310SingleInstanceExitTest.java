package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Test;
import tv.wanban.core.lifecycle.ExitChain;
import tv.wanban.core.lifecycle.SingleInstanceGuard;

/**
 * v0.3.0.10：单实例（防多开）+ 真退出 两条链路的单测。
 *
 * <p>这两件事的真机行为没法在 JVM 单测里跑，所以把 Android API 抽到
 * {@link SingleInstanceGuard} / {@link ExitChain} 两个纯逻辑类里，这里锁住：
 * <ul>
 *   <li>同一网页应用不会重复开容器，容器关掉后又能重新开；</li>
 *   <li>退出顺序必须是 finishAffinity → finishAndRemoveTask → 延迟结束进程，
 *       少一步就会留下可恢复快照或驻留后台；</li>
 *   <li>两个 Activity 的 launchMode 在 manifest 里确实写成了 singleTask
 *       （漏写就会出现"两套大厅叠在任务栈里"，单测抓不到只能靠这条兜底）。</li>
 * </ul>
 */
public class V0310SingleInstanceExitTest {

    /** 任意网页应用的字符串 id（v0.5.0：id 为字符串）。 */
    private static final String APP_A = "tv.wanban.web.surf";
    private static final String APP_B = "tv.wanban.web.gamesontv";

    @After public void tearDown() {
        SingleInstanceGuard.reset();
    }

    @Test public void theSameWebAppIsNeverOpenedTwice() {
        SingleInstanceGuard.reset();
        assertFalse("冷启动时没有任何网页容器", SingleInstanceGuard.webAlreadyOpen(APP_A));

        SingleInstanceGuard.openWeb(APP_A);
        assertTrue("已经开着就必须被拦下", SingleInstanceGuard.webAlreadyOpen(APP_A));
        assertFalse("不同的网页应用仍允许打开", SingleInstanceGuard.webAlreadyOpen(APP_B));
        assertEquals(APP_A, SingleInstanceGuard.openWebGame());
    }

    @Test public void closingTheContainerLetsItOpenAgain() {
        SingleInstanceGuard.reset();
        SingleInstanceGuard.openWeb(APP_A);
        SingleInstanceGuard.closeWeb(APP_A);
        assertFalse("关掉之后必须能再次进入", SingleInstanceGuard.webAlreadyOpen(APP_A));
        assertEquals("", SingleInstanceGuard.openWebGame());

        SingleInstanceGuard.closeWeb(APP_A); // 重复注销不能把计数压成负数
        SingleInstanceGuard.openWeb(APP_B);
        SingleInstanceGuard.closeWeb(APP_A); // gameId 对不上时不误伤
        assertTrue("错配的注销不能抹掉别的网页应用", SingleInstanceGuard.webAlreadyOpen(APP_B));
    }

    @Test public void repeatedOpenNeverStacksMoreThanOneContainer() {
        SingleInstanceGuard.reset();
        SingleInstanceGuard.openWeb(APP_A);
        SingleInstanceGuard.openWeb(APP_A);
        SingleInstanceGuard.closeWeb(APP_A);
        assertFalse("重复登记后一次关闭就要彻底清空，否则大厅会发现卡片点不开",
                SingleInstanceGuard.webAlreadyOpen(APP_A));
    }

    @Test public void exitChainClosesEverythingInTheRightOrder() {
        final List<String> calls = new ArrayList<String>();
        ExitChain.run(new ExitChain.Host() {
            @Override public void finishAffinity() { calls.add("finishAffinity"); }
            @Override public void finishAndRemoveTask() { calls.add("finishAndRemoveTask"); }
            @Override public void killProcessAfter(long delayMs) { calls.add("kill:" + delayMs); }
        });
        assertEquals("退出必须依次收页面、摘任务快照、再结束进程",
                "[finishAffinity, finishAndRemoveTask, kill:300]", calls.toString());
        assertEquals("延迟要留够系统把 removeTask 落库", 300L, ExitChain.KILL_DELAY_MS);
    }

    @Test public void exitChainToleratesMissingHost() {
        ExitChain.run(null); // 不该抛异常
    }

    @Test public void bothActivitiesAreDeclaredSingleTask() throws IOException {
        String manifest = readManifest();
        Assume.assumeTrue("拿不到 manifest 时跳过（不同构建环境的相对路径不一样）", manifest != null);

        assertTrue("MainActivity 必须是 singleTask，否则桌面重复点击会叠出第二套大厅",
                singleTaskDeclared(manifest, ".MainActivity"));
        assertTrue("WebGameActivity 必须是 singleTask，否则内嵌容器会重复叠窗口",
                singleTaskDeclared(manifest, ".WebGameActivity"));
    }

    /** 取 manifest 原文；找不到就返回 null，由调用方 Assume 跳过。 */
    private static String readManifest() throws IOException {
        String[] candidates = {
                "src/main/AndroidManifest.xml",
                "app/src/main/AndroidManifest.xml",
                "../app/src/main/AndroidManifest.xml",
        };
        for (String candidate : candidates) {
            File file = new File(candidate);
            if (!file.isFile()) continue;
            byte[] bytes = Files.readAllBytes(file.toPath());
            return new String(bytes, StandardCharsets.UTF_8);
        }
        return null;
    }

    /** manifest 里 {@code android:name="X"} 所在的那个 activity 标签内是否有 launchMode="singleTask"。 */
    private static boolean singleTaskDeclared(String manifest, String activityName) {
        int at = manifest.indexOf("android:name=\"" + activityName + "\"");
        if (at < 0) return false;
        int open = manifest.lastIndexOf("<activity", at);
        /* 只截到当前标签自己的 '>'（MainActivity 里还嵌着 intent-filter，不能用 "/>" 找结尾）。 */
        int close = manifest.indexOf('>', at);
        if (open < 0 || close < 0) return false;
        String tag = manifest.substring(open, close);
        return tag.contains("android:launchMode=\"singleTask\"");
    }

    @BeforeClass public static void installWebApps() { TestWebApps.install(); }
}
