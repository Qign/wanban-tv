package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

import tv.wanban.core.hall.HallCardText;
import tv.wanban.core.settings.SettingsPage;
import tv.wanban.service.apps.AppDataStore;
import tv.wanban.service.apps.AppInstallRecord;
import tv.wanban.service.apps.AppUpdatePolicy;
import tv.wanban.service.apps.DexInstaller;

/** 小应用在线更新（0.5.1）：版本比对规则、安装记录、旧版本清理、卡片文案、设置入口。 */
public class V0503AppUpdateTest {
    /* ---------------- 版本比对与不降级 ---------------- */

    @Test public void compareVersionIsNumericPerSegment() {
        assertTrue(AppUpdatePolicy.compareVersion("0.1.10", "0.1.9") > 0);
        assertTrue(AppUpdatePolicy.compareVersion("0.1.1", "0.1.0") > 0);
        assertTrue(AppUpdatePolicy.compareVersion("0.2.0", "0.10.0") < 0);
        assertEquals(0, AppUpdatePolicy.compareVersion("0.1.1", "0.1.1"));
        assertEquals(0, AppUpdatePolicy.compareVersion("0.1", "0.1.0"));
    }

    @Test public void policyDistinguishesMissingUpdatableReadyAndNeverDowngrades() {
        assertEquals(HallCardText.MISSING, AppUpdatePolicy.state(null, "0.1.1"));
        assertEquals(HallCardText.MISSING, AppUpdatePolicy.state("", "0.1.1"));
        assertEquals(HallCardText.UPDATABLE, AppUpdatePolicy.state("0.1.0", "0.1.1"));
        assertEquals(HallCardText.READY, AppUpdatePolicy.state("0.1.1", "0.1.1"));
        /* 索引回退到比已装更低的版本：保持 READY，不覆盖用户手里更新的版本。 */
        assertEquals(HallCardText.READY, AppUpdatePolicy.state("0.2.0", "0.1.1"));
        assertFalse(AppUpdatePolicy.shouldUpdate("0.2.0", "0.1.1"));
        assertTrue(AppUpdatePolicy.shouldUpdate("0.1.0", "0.1.1"));
    }

    /* ---------------- installed.json 记录 ---------------- */

    @Test public void installRecordRoundTrips() {
        AppInstallRecord rec = new AppInstallRecord("0.1.1", "0.1.0", "wanban-apps", 1766000000000L);
        AppInstallRecord back = AppInstallRecord.parse(rec.toJson());
        assertNotNull(back);
        assertEquals("0.1.1", back.active);
        assertEquals("0.1.0", back.previous);
        assertEquals("wanban-apps", back.sourceId);
        assertEquals(1766000000000L, back.installedAt);
        assertNull("缺 active 的记录视为无效", AppInstallRecord.parse("{\"previous\":\"0.1.0\"}"));
        assertNull("坏 JSON 不抛异常", AppInstallRecord.parse("not json"));
    }

    /* ---------------- 旧版本清理：只留 active + previous，记录与存档不碰 ---------------- */

    @Test public void pruneKeepsActivePreviousRecordAndAppData() throws Exception {
        File files = Files.createTempDirectory("wanban-update-test").toFile();
        File root = new File(new File(files, "apps"), "tv.wanban.demo");
        assertTrue(new File(root, "0.1.0").mkdirs());
        assertTrue(new File(root, "0.1.1").mkdirs());
        assertTrue(new File(root, "0.1.2").mkdirs());
        assertTrue(new File(root, ".staging-0.1.2").mkdirs());
        File record = DexInstaller.recordFile(files, "tv.wanban.demo");
        Files.write(record.toPath(), "{\"active\":\"0.1.2\"}".getBytes(StandardCharsets.UTF_8));
        File appData = AppDataStore.dataDir(files, "tv.wanban.demo");
        File save = new File(appData, "save.bin");
        assertTrue(save.getParentFile().mkdirs());
        Files.write(save.toPath(), "keep".getBytes(StandardCharsets.UTF_8));
        assertEquals("存档目录在 appdata 下，不在版本目录里",
                new File(new File(files, "appdata"), "tv.wanban.demo").getCanonicalFile(),
                appData.getCanonicalFile());

        Set<String> keep = new HashSet<String>(Arrays.asList("0.1.2", "0.1.1"));
        DexInstaller.pruneVersions(files, "tv.wanban.demo", keep);

        assertFalse("更旧的 0.1.0 被清掉", new File(root, "0.1.0").exists());
        assertTrue("保留上一版 0.1.1 供自动回滚", new File(root, "0.1.1").exists());
        assertTrue("保留当前 active 0.1.2", new File(root, "0.1.2").exists());
        assertFalse("残留 staging 清掉", new File(root, ".staging-0.1.2").exists());
        assertTrue("installed.json 不被动", record.isFile());
        assertTrue("appdata 不在 apps/<id> 下，不受清理影响", appData.isDirectory());
        assertTrue("存档文件仍在", save.isFile());
    }

    /* ---------------- 卡片文案：五态 ---------------- */

    @Test public void appCardTextCoversFiveStates() {
        long size = 31744L;
        assertEquals("v0.1.1 · 31K · OK 安装",
                HallCardText.app(HallCardText.MISSING, null, "0.1.1", size, 0, false, ""));
        assertEquals("更新中 42% · 返回键取消",
                HallCardText.app(HallCardText.DOWNLOADING, "0.1.0", "0.1.1", size, 42, true, ""));
        assertEquals("安装中 7% · 返回键取消",
                HallCardText.app(HallCardText.DOWNLOADING, null, "0.1.1", size, 7, false, ""));
        String updatable = HallCardText.app(HallCardText.UPDATABLE, "0.1.0", "0.1.1", size, 0, false, "");
        assertEquals("可更新至 v0.1.1 · 31K", updatable);
        assertTrue("「可更新」必须放在最前，卡片宽度不足被截断时也先保住提示",
                updatable.startsWith("可更新"));
        assertEquals("更新失败但旧版可玩：给重试",
                "更新失败 · OK 重试",
                HallCardText.app(HallCardText.UPDATABLE, "0.1.0", "0.1.1", size, 0, false, "安装包校验失败"));
        assertEquals("卡片显示已装版本而不是索引版本",
                "v0.1.0 · 31K · 已安装",
                HallCardText.app(HallCardText.READY, "0.1.0", "0.1.1", size, 0, false, ""));
        assertEquals("网络不可用 · OK 重试",
                HallCardText.app(HallCardText.FAILED, null, "0.1.1", size, 0, false, "网络不可用"));
    }

    /* ---------------- 存档命名：a.b 与 a-b 不再撞车 ---------------- */

    @Test public void prefsNamesSeparateLookalikeIds() {
        assertEquals("wanban_app_tv.wanban.demo", AppDataStore.name("tv.wanban.demo"));
        assertFalse("新命名保留 . 与 -",
                AppDataStore.name("tv.wanban.demo").equals(AppDataStore.name("tv-wanban-demo")));
        assertEquals("旧命名保留兼容读取", AppDataStore.legacyName("tv.wanban.demo"),
                AppDataStore.legacyName("tv-wanban-demo"));
    }

    /* ---------------- 设置 › 版本与更新：新增「小应用更新」行 ---------------- */

    @Test public void settingsUpdateCategoryHasMiniUpdateRow() {
        assertEquals(3, SettingsPage.homeRowCount(SettingsPage.CATEGORY_UPDATE));
        assertEquals(7, SettingsPage.homeRowCount(SettingsPage.CATEGORY_GENERAL));
        assertEquals(3, SettingsPage.homeRowCount(SettingsPage.CATEGORY_PLUGINS));
        assertEquals("小应用更新", SettingsPage.UPDATE_MINI_TITLE);
        assertEquals("检查已安装的小应用是否有新版本", SettingsPage.UPDATE_MINI_DESC);
        assertEquals("检查中…", SettingsPage.miniUpdateValue(true, false, false, 0));
        assertEquals("尚未检查", SettingsPage.miniUpdateValue(false, false, false, 0));
        assertEquals("检查失败", SettingsPage.miniUpdateValue(false, true, true, 0));
        assertEquals("已是最新", SettingsPage.miniUpdateValue(false, true, false, 0));
        assertEquals("可更新 3", SettingsPage.miniUpdateValue(false, true, false, 3));
    }
}
