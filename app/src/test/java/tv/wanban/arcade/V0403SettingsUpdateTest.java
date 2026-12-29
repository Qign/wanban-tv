package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

import org.junit.Test;
import tv.wanban.core.settings.SettingsScreen;
import tv.wanban.core.settings.SettingsPage;
import tv.wanban.service.update.GitHubUpdater;
import tv.wanban.service.update.ReleaseInfo;
import tv.wanban.service.update.UpdateCenter;
import tv.wanban.service.update.UpdateChannel;
import tv.wanban.service.update.UpdateDownloader;
import tv.wanban.service.update.UpdateInstaller;
import tv.wanban.service.update.UpdatePhase;
import tv.wanban.service.update.UpdateState;

/**
 * v0.4.2：设置模块重做的回归测试。
 *
 * <p>覆盖三块纯逻辑：
 *
 * <ul>
 *   <li>版本比较：{@link GitHubUpdater#parse} / {@link GitHubUpdater#compareDigits} / {@link GitHubUpdater.Result}。</li>
 *   <li>更新通道：正式版只看 latest，Beta 查 releases 列表并包含 Pre-release。</li>
 *   <li>下载状态机：{@link UpdateState} 的阶段迁移与页面文案（不弹窗，全部落在页内）。</li>
 * </ul>
 */
public class V0403SettingsUpdateTest {

    private static final String SRC = "app/src/main/java/tv/wanban/arcade/";
    private static final String SETTINGS_PAGE = "app/src/main/java/tv/wanban/core/settings/SettingsPage.java";
    private static final String SETTINGS_SCREEN = "app/src/main/java/tv/wanban/core/settings/SettingsScreen.java";
    private static final String UPDATE_CENTER = "app/src/main/java/tv/wanban/service/update/UpdateCenter.java";
    private static final String UPDATE_DOWNLOADER = "app/src/main/java/tv/wanban/service/update/UpdateDownloader.java";
    private static final String UPDATE_INSTALLER = "app/src/main/java/tv/wanban/service/update/UpdateInstaller.java";
    private static final String UPDATE_PROVIDER = "app/src/main/java/tv/wanban/arcade/UpdateApkProvider.java";
    private static final String MANIFEST = "app/src/main/AndroidManifest.xml";

    private static String read(String path) {
        for (String base : new String[] {"", "../"}) {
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

    /* ================= 一、版本比较 ================= */

    @Test public void versionDigitsParseIgnoringPrefix() {
        assertEquals("[0, 4, 1]", Arrays.toString(GitHubUpdater.parse("v0.4.1")));
        assertEquals("[0, 4, 1, 5]", Arrays.toString(GitHubUpdater.parse("release-0.4.1.5")));
        assertNull("没有数字段就不算版本号", GitHubUpdater.parse("latest"));
        assertNull("空段要判失败", GitHubUpdater.parse("v0.4..1"));
        assertEquals("对外显示去掉 v", "0.4.1", GitHubUpdater.display("v0.4.1"));
    }

    @Test public void versionCompareTreatsMissingDigitAsZero() {
        assertTrue(GitHubUpdater.compareDigits(
                GitHubUpdater.parse("0.4.1"), GitHubUpdater.parse("0.4.0")) > 0);
        assertEquals(0, GitHubUpdater.compareDigits(
                GitHubUpdater.parse("0.4.0"), GitHubUpdater.parse("0.4.0.0")));
        assertTrue("缺位补 0：0.4.1 不比 0.4.1.5 新",
                GitHubUpdater.compareDigits(
                        GitHubUpdater.parse("0.4.1"), GitHubUpdater.parse("0.4.1.5")) < 0);
    }

    @Test public void resultNeverPretendsLatestOnFailure() {
        GitHubUpdater.Result newer = GitHubUpdater.Result.of("0.4.0", "v0.4.1");
        assertFalse(newer.failed);
        assertTrue(newer.newer);
        assertEquals("0.4.1", newer.version);

        GitHubUpdater.Result same = GitHubUpdater.Result.of("0.4.1", "v0.4.1");
        assertFalse("同版本不算新", same.newer);
        assertFalse(same.failed);

        assertTrue("解析不出 tag 必须判失败", GitHubUpdater.Result.of("0.4.0", "nightly").failed);
        assertTrue("本地版本坏了也判失败", GitHubUpdater.Result.of("dev", "v0.4.1").failed);
        assertEquals(GitHubUpdater.TEXT_FAILED,
                GitHubUpdater.statusText("0.4.0", GitHubUpdater.Result.failed()));
    }

    /* ================= 二、Beta 通道已开放 ================= */

    @Test public void betaChannelIsOpen() {
        assertEquals("正式版", UpdateChannel.STABLE.label());
        assertEquals("Beta", UpdateChannel.BETA.label());
        assertTrue("正式版可选", UpdateChannel.STABLE.selectable());
        assertTrue("Beta 已开放，可选", UpdateChannel.BETA.selectable());
        assertEquals("开放后没有置灰说明", "", UpdateChannel.BETA.unavailableNote());
        assertEquals("正式版没有置灰说明", "", UpdateChannel.STABLE.unavailableNote());

        assertEquals("分段控件文案", "仅正式版", UpdateChannel.OPTION_STABLE);
        assertEquals("分段控件文案", "正式版+Beta", UpdateChannel.OPTION_BETA);

        assertEquals("正式版可切到 Beta", UpdateChannel.BETA, UpdateChannel.STABLE.toggle());
        assertEquals("Beta 可切回正式版", UpdateChannel.STABLE, UpdateChannel.BETA.toggle());
        assertEquals("落盘值能反解", UpdateChannel.BETA, UpdateChannel.of("beta"));
        assertEquals("脏值兜底正式版", UpdateChannel.STABLE, UpdateChannel.of("whatever"));
        assertEquals("空值兜底正式版", UpdateChannel.STABLE, UpdateChannel.of(null));
        assertEquals("落盘值", "stable", UpdateChannel.STABLE.id());
    }

    @Test public void updateUrlFollowsChannel() {
        assertEquals("正式版只看 latest（自动排除 Pre-release）",
                GitHubUpdater.LATEST_URL, GitHubUpdater.checkUrl(UpdateChannel.STABLE));
        assertEquals("Beta 查 releases 列表", GitHubUpdater.RELEASES_URL,
                GitHubUpdater.checkUrl(UpdateChannel.BETA));
        assertTrue("列表地址真的指向 releases 列表",
                GitHubUpdater.RELEASES_URL.contains("/repos/Qign/wanban-tv/releases?"));
        String center = read(UPDATE_CENTER);
        assertTrue("检查更新按通道选地址", center.contains("GitHubUpdater.checkUrl(channel)"));
        assertTrue("Beta 走列表解析", center.contains("ReleaseInfo.parseList(body, channel)"));
    }

    /* ================= 三、下载状态机 ================= */

    private static ReleaseInfo sampleRelease() {
        return ReleaseInfo.of("0.4.1", "2026-12-18",
                Arrays.asList("设置页新增版本与更新"), "https://example.com/a.apk",
                30L * 1024L * 1024L, UpdateChannel.STABLE);
    }

    @Test public void downloadPhaseWalksThroughThePage() {
        UpdateState state = UpdateState.initial();
        assertEquals("初始就是「还没查过」", UpdatePhase.IDLE, state.phase);
        assertEquals(SettingsPage.TEXT_CHECK, SettingsPage.checkButtonText(state));
        assertEquals("IDLE 没有主按钮", "", SettingsPage.actionText(state));
        assertFalse("IDLE 没有卡片 2", SettingsPage.showsRelease(state.phase));

        state = state.toChecking();
        assertEquals(UpdatePhase.CHECKING, state.phase);
        assertEquals(SettingsPage.TEXT_CHECKING, SettingsPage.checkButtonText(state));
        assertTrue("检查中占用通道", state.phase.busy());

        state = state.toFound(sampleRelease(), 1000L);
        assertEquals(UpdatePhase.FOUND, state.phase);
        assertEquals(SettingsPage.TEXT_DOWNLOAD, SettingsPage.actionText(state));
        assertTrue("有新版时主按钮出现", SettingsPage.focusable(
                SettingsPage.FOCUS_ACTION, state.phase));
        assertEquals("总量取自 release", 30L * 1024L * 1024L, state.totalBytes);
        assertEquals("安装包 30.0 MB", "安装包 30.0 MB", state.sizeText());
        assertEquals("0%", 0, state.percent());
        assertEquals("较当前版本 +1 个版本", "+1", state.diffText("0.4.0").replaceAll("[^+0-9]", ""));

        state = state.toDownloading();
        assertEquals(UpdatePhase.DOWNLOADING, state.phase);
        state = state.withProgress(15L * 1024L * 1024L, 30L * 1024L * 1024L, 60000L);
        assertEquals("进度换算", 50, state.percent());
        assertEquals("15.0 MB / 30.0 MB", state.progressText());
        assertEquals("下载中 50%", SettingsPage.TEXT_DOWNLOAD.isEmpty()
                ? "" : SettingsPage.actionText(state));
        assertFalse("下载中按了不重入", SettingsPage.actionEnabled(state));
        assertEquals("剩余约 1 分钟", "剩余约 1 分钟", state.remainingText());
        assertTrue("切页不丢进度，状态留在 UpdateCenter 里",
                read(UPDATE_CENTER).contains("Listener"));

        state = state.toReady(2000L);
        assertEquals(UpdatePhase.READY, state.phase);
        assertEquals("Ready 态按钮文案", "安装更新", SettingsPage.actionText(state));
        assertEquals("安装更新", SettingsPage.TEXT_INSTALL);
        assertTrue("Ready 可以点安装", SettingsPage.actionEnabled(state));
        assertEquals("待安装总量等于总量", state.totalBytes, state.doneBytes);
        assertTrue("要记下下载完成时间", state.downloadedAt > 0L);
        assertEquals("READY 状态行", "安装包已下载，可直接安装",
                SettingsPage.statusLine(state, "今天 09:00"));
    }

    @Test public void downloadFailureKeepsReleaseForRetry() {
        UpdateState state = UpdateState.initial()
                .toFound(sampleRelease(), 1000L)
                .toDownloading()
                .withProgress(4L * 1024L * 1024L, 30L * 1024L * 1024L, 5000L)
                .toFailed("网络中断，请重新下载", 6000L);
        assertEquals(UpdatePhase.FAILED, state.phase);
        assertNotNull("失败也要留住版本信息", state.release);
        assertEquals("失败给「重新下载」", SettingsPage.TEXT_REDOWNLOAD,
                SettingsPage.actionText(state));
        assertTrue("失败可以重试", state.phase.retryable());
        assertTrue("失败原因要显示", SettingsPage.statusLine(state, "").contains("网络中断"));
        assertTrue("进度不回退成 0", state.doneBytes > 0L);
    }

    @Test public void latestStateClearsReleaseCard() {
        UpdateState state = UpdateState.initial().toLatest("0.3.9", 9000L);
        assertEquals(UpdatePhase.LATEST, state.phase);
        assertNull("已是最新就没有版本卡片", state.release);
        assertFalse(state.phase.showsRelease());
        assertFalse("没有主按钮可聚焦",
                SettingsPage.focusable(SettingsPage.FOCUS_ACTION, state.phase));
        assertEquals("焦点从检查按钮直接落到通道行",
                SettingsPage.FOCUS_CHANNEL,
                SettingsPage.nextFocus(SettingsPage.FOCUS_CHECK, 1, state.phase));
        assertTrue(SettingsPage.statusLine(state, "今天 10:00").contains("已是最新版本"));
    }

    @Test public void focusNeverLandsOnTheMissingAction() {
        assertEquals("FOUND 时下移落到主按钮", SettingsPage.FOCUS_ACTION,
                SettingsPage.nextFocus(SettingsPage.FOCUS_CHECK, 1, UpdatePhase.FOUND));
        assertEquals("IDLE 时跳过主按钮", SettingsPage.FOCUS_CHANNEL,
                SettingsPage.nextFocus(SettingsPage.FOCUS_CHECK, 1, UpdatePhase.IDLE));
        assertEquals("边界不绕圈", SettingsPage.FOCUS_BACK,
                SettingsPage.nextFocus(SettingsPage.FOCUS_BACK, 1, UpdatePhase.FOUND));
        assertEquals("边界不绕圈", SettingsPage.FOCUS_CHECK,
                SettingsPage.nextFocus(SettingsPage.FOCUS_CHECK, -1, UpdatePhase.FOUND));
    }

    @Test public void byteFormattingStaysReadable() {
        assertEquals("0 MB", UpdateState.formatBytes(0L));
        assertEquals("512 KB", UpdateState.formatBytes(512L * 1024L));
        assertEquals("1.0 MB", UpdateState.formatBytes(1024L * 1024L));
        assertEquals("28.6 MB", UpdateState.formatBytes((long) (28.6d * 1024d * 1024d)));
    }

    /* ================= 四、release 解析 ================= */

    private static final String RELEASE_JSON = "{"
            + "\"tag_name\":\"v0.4.1\","
            + "\"published_at\":\"2026-12-18T09:20:00Z\","
            + "\"body\":\"- 设置页新增版本与更新\\n- 修复若干问题\","
            + "\"assets\":["
            + "{\"name\":\"notes.txt\",\"browser_download_url\":\"https://example.com/n.txt\",\"size\":12},"
            + "{\"name\":\"WanbanTV-arm64-v0.4.1-release.apk\","
            + "\"browser_download_url\":\"https://example.com/WanbanTV-arm64.apk\",\"size\":29989273}"
            + "]}";

    @Test public void releaseJsonParsesVersionAndApk() {
        ReleaseInfo info = ReleaseInfo.parse(RELEASE_JSON, UpdateChannel.STABLE);
        assertNotNull(info);
        assertEquals("0.4.1", info.version);
        assertEquals("2026-12-18", info.publishedDate);
        assertTrue("要挑 APK 资源", info.hasApk());
        assertTrue(info.apkUrl.endsWith(".apk"));
        assertEquals(29989273L, info.apkSize);
        assertTrue("卡片标题带通道", info.versionLabel().contains("v0.4.1")
                && info.versionLabel().contains("正式版"));
        assertFalse("更新说明最多几条，不能刷屏", info.notes.isEmpty());

        assertNull("没有 APK 资源就算解析失败", ReleaseInfo.parse(
                "{\"tag_name\":\"v0.4.1\",\"assets\":[]}", UpdateChannel.STABLE));
        assertNull("没有 tag 也算失败", ReleaseInfo.parse("{\"assets\":[]}", UpdateChannel.STABLE));
    }

    private static String releaseJson(String tag, boolean prerelease, boolean draft, boolean withApk) {
        return "{"
                + "\"tag_name\":\"" + tag + "\","
                + "\"prerelease\":" + prerelease + ","
                + "\"draft\":" + draft + ","
                + "\"published_at\":\"2026-12-21T10:00:00Z\","
                + "\"body\":\"- 测试包\","
                + "\"assets\":[" + (withApk
                ? "{\"name\":\"WanbanTV-arm64-" + tag + "-release.apk\","
                + "\"browser_download_url\":\"https://example.com/" + tag + ".apk\",\"size\":12345}"
                : "") + "]}";
    }

    @Test public void releaseListPicksPreReleaseOnlyForBetaChannel() {
        String list = "["
                + releaseJson("v0.4.2", false, true, true) + ","
                + releaseJson("v0.4.0.6", true, false, true) + ","
                + releaseJson("v0.4.0.5", false, false, false) + ","
                + releaseJson("v0.4.0.4", false, false, true)
                + "]";

        ReleaseInfo beta = ReleaseInfo.parseList(list, UpdateChannel.BETA);
        assertNotNull("Beta 通道要从列表里挑出 Pre-release", beta);
        assertEquals("0.4.0.6", beta.version);
        assertTrue("识得出是 Pre-release", beta.prerelease);
        assertEquals("Beta 的 Pre-release 卡片标 Beta", "v0.4.0.6  ·  Beta", beta.versionLabel());
        assertFalse("草稿不参与挑选", beta.version.equals("0.4.2"));

        ReleaseInfo stable = ReleaseInfo.parseList(list, UpdateChannel.STABLE);
        assertNotNull("正式版通道只挑正式版", stable);
        assertEquals("0.4.0.4", stable.version);
        assertFalse("正式版不会拿到 Pre-release", stable.prerelease);
        assertTrue("卡片标正式版", stable.versionLabel().contains("正式版"));

        assertNull("不是数组（比如接口报错对象）算解析失败",
                ReleaseInfo.parseList("{\"message\":\"rate limit\"}", UpdateChannel.BETA));
        assertNull("列表里没有可用包也算失败",
                ReleaseInfo.parseList("[" + releaseJson("v0.4.0.6", true, false, true) + "]",
                        UpdateChannel.STABLE));
    }

    @Test public void betaChannelTakesNewerStableWhenItIsNewer() {
        String list = "["
                + releaseJson("v0.4.1", false, false, true) + ","
                + releaseJson("v0.4.0.6", true, false, true)
                + "]";
        ReleaseInfo beta = ReleaseInfo.parseList(list, UpdateChannel.BETA);
        assertNotNull(beta);
        assertEquals("同通道里正式版更新就取正式版", "0.4.1", beta.version);
        assertFalse("正式版不冒充 Beta", beta.prerelease);
        assertTrue("卡片按实际类型标正式版", beta.versionLabel().contains("正式版"));
    }

    /* ================= 五、模块接线（不弹窗、页内完成） ================= */

    @Test public void updateFlowStaysInsideThePage() {
        String screen = read(SETTINGS_SCREEN);
        assertFalse("更新全程不弹窗", screen.contains("AlertDialog"));
        assertFalse("不另开对话框", screen.contains("new Dialog("));
        assertTrue("检查更新按钮", screen.contains("center.checkNow()"));
        assertTrue("下载按钮", screen.contains("center.startDownload()"));
        assertTrue("安装按钮", screen.contains("installApk()"));
        assertTrue("页面订阅状态", screen.contains("UpdateCenter.Listener"));
    }

    @Test public void downloadKeepsRunningWhileAppAlive() {
        String center = read(UPDATE_CENTER);
        assertTrue("进程级单例，切页不重建", center.contains("static synchronized UpdateCenter get("));
        assertTrue("后台线程池", center.contains("newSingleThreadExecutor"));
        assertTrue("状态整体替换后广播", center.contains("CopyOnWriteArrayList<Listener>"));

        String downloader = read(UPDATE_DOWNLOADER);
        assertTrue("落在应用私有目录", downloader.contains("filesDir"));
        assertTrue("固定文件名", downloader.contains("wanban-update.apk"));
        assertEquals("update", UpdateDownloader.DIR);
        assertTrue("先写 .part，成功再改名", downloader.contains(".part"));
        assertTrue("可取消", methodBody(downloader, "void cancel()").contains("cancel"));
    }

    @Test public void processDeathStopsDownloadAndOffersRetry() {
        String center = read(UPDATE_CENTER);
        assertTrue("记住上次发现的版本", center.contains("PREF_RELEASE_VERSION"));
        assertTrue("启动时还原状态", center.contains("restoreRelease()"));
        assertTrue("已落盘改成 READY", center.contains("toReady(apk.lastModified())"));
        assertTrue("没落盘给可重新下载", center.contains("toFailed(REASON_INTERRUPTED"));
        assertTrue("装上了就作废旧记录", center.contains("clearRelease()"));

        String downloader = read(UPDATE_DOWNLOADER);
        assertTrue("启动清掉半截包", downloader.contains("clearPartial"));

        /* 页面上「重新下载」只在 FAILED 出现，重启后正是这个态。 */
        UpdateState interrupted = UpdateState.initial()
                .toFound(ReleaseInfo.of("0.4.1", "2026-12-20", null,
                        "https://example.com/a.apk", 30_000_000L, UpdateChannel.STABLE),
                        System.currentTimeMillis())
                .toFailed(UpdateCenter.REASON_INTERRUPTED, System.currentTimeMillis());
        assertEquals(UpdatePhase.FAILED, interrupted.phase);
        assertEquals("重新下载", SettingsPage.actionText(interrupted));
        assertTrue("保留版本卡片", SettingsPage.showsRelease(interrupted));
        assertTrue("重新下载按钮可聚焦", SettingsPage.focusable(SettingsPage.FOCUS_ACTION, interrupted));
        assertEquals("v0.4.1  ·  正式版", interrupted.versionLabel());
    }

    @Test public void installerGoesThroughSystemPackageInstaller() {
        String installer = read(UPDATE_INSTALLER);
        assertTrue("拉起系统安装器", installer.contains("Intent.ACTION_VIEW"));
        assertTrue("APK 的 MIME", installer.contains("application/vnd.android.package-archive"));
        assertTrue("走 provider 的 content:// URI", installer.contains("UpdateApkProvider.uriFor("));
        assertTrue("临时授权读权限", installer.contains("FLAG_GRANT_READ_URI_PERMISSION"));
        assertFalse("不做静默安装", installer.contains("\"su\"") || installer.contains("pm install"));

        String provider = read(UPDATE_PROVIDER);
        assertTrue("只暴露固定那一个 APK",
                provider.contains("APK_SEGMENT = UpdateDownloader.APK_NAME")
                        || provider.contains("UpdateDownloader.APK_NAME"));
        assertTrue("权威名与安装器一致", provider.contains("tv.wanban.arcade.updates"));

        String manifest = read(MANIFEST);
        assertTrue("申请安装未知应用权限",
                manifest.contains("android.permission.REQUEST_INSTALL_PACKAGES"));
        assertTrue("注册 provider", manifest.contains(".UpdateApkProvider"));
        assertTrue("原有联网权限保留", manifest.contains("android.permission.INTERNET"));
    }

    /* ================= 六、设置首页布局（设计稿口径） ================= */

    @Test public void settingsHomeMatchesTheSpec() {
        assertEquals("设置", SettingsPage.PAGE_HOME_TITLE);
        assertEquals("v2 设置主页无副标题", "", SettingsPage.PAGE_HOME_SUB);
        assertEquals("版本更新", SettingsPage.PAGE_UPDATE_TITLE);
        assertEquals("面包屑", "设置   ›   版本更新", SettingsPage.BREADCRUMB);
        assertEquals("通用与操作", SettingsPage.categoryTitle(SettingsPage.CATEGORY_GENERAL));
        assertEquals("源管理", SettingsPage.categoryTitle(SettingsPage.CATEGORY_SOURCES));
        assertEquals("版本与更新", SettingsPage.categoryTitle(SettingsPage.CATEGORY_UPDATE));
        assertEquals("音效", SettingsPage.title(SettingsPage.HOME_ROW_SOUND));
        assertEquals("按键调试", SettingsPage.title(SettingsPage.HOME_ROW_KEY_DEBUG));
        assertEquals("应用详情入口", SettingsPage.title(SettingsPage.HOME_ROW_APP_ENTRY));
        assertEquals("手机方向键", SettingsPage.title(SettingsPage.HOME_ROW_PHONE_DIR));
        assertEquals("手机手柄", SettingsPage.title(SettingsPage.HOME_ROW_PHONE_PAD));
        assertEquals("主题", SettingsPage.title(SettingsPage.HOME_ROW_THEME));
        assertEquals("扩展与插件", SettingsPage.categoryTitle(SettingsPage.CATEGORY_PLUGINS));
        assertEquals("首页分类数是 4", 4, SettingsPage.CATEGORY_COUNT);
        assertEquals("首页行数是 7（v0.5.4.2 存储与缓存 + 2026-12-29 主题）", 7, SettingsPage.HOME_ROW_COUNT);
        assertEquals("焦点数 = 分类 + 行", 11, SettingsPage.HOME_FOCUS_COUNT);
        /* 状态行不再静态假数据：HOME_FOOT 已清空，避免把编造的网络/代理/手柄状态显示给用户。 */
        assertEquals("首页状态行不再静态假数据", "", SettingsPage.HOME_FOOT);
    }
}
