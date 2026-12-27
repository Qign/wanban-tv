package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;
import tv.wanban.core.hall.HallModel;

/**
 * 0.5.2.8：冷启动「先进入、先玩本地的」+ 市场 800+ 条流畅滚动 + 返回回顶到页面第一行。
 *
 * <p>只跑纯 JVM 逻辑与源码语义断言，不改全局 GameRegistry 单例，不依赖 Android 运行时。
 */
public class V0528ChangesTest {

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

    @Test public void registryUsesHashIndexAndSlotLookupAvoidsFullCopy() {
        String reg = read("src/main/java/tv/wanban/sdk/GameRegistry.java");
        String find = methodBody(reg, "public synchronized GameMetadata find(String id)");
        assertTrue("find 走 byId 哈希索引", find.contains("byId.get(id)"));
        assertFalse("find 不再线性扫描 games", find.contains("for ("));

        String cat = read("src/main/java/tv/wanban/core/hall/GameCatalog.java");
        String metaOfSlot = methodBody(cat, "public static GameMetadata metaOfSlot(int slot)");
        assertTrue("metaOfSlot 按下标 O(1) 直取", metaOfSlot.contains(".at("));
        assertFalse("metaOfSlot 不再每次 all() 全表复制", metaOfSlot.contains(".all()"));
    }

    @Test public void marketJsonParsedOffMainThreadAndLocalPlayableFirst() {
        String rom = read("src/main/java/tv/wanban/service/rom/RomLibrary.java");
        String romCtor = methodBody(rom, "private RomLibrary(Context context)");
        assertTrue("fc-rom 缓存在后台线程加载解析",
                romCtor.contains("loadSources()") && rom.contains("pool.execute"));
        assertFalse("RomLibrary 不再在主线程跑整份 applyIndex", rom.contains("applyIndex("));

        String apps = read("src/main/java/tv/wanban/service/apps/AppLibrary.java");
        String state = methodBody(apps, "public int state(String id)");
        assertTrue("市场索引缺条目时本地已安装目录完整仍判 READY", state.contains("DexInstaller.isInstalled"));
        assertTrue("本地已装包内 manifest 兜底注册", apps.contains("registerLocalInstalledMetadata()"));

        String dex = read("src/main/java/tv/wanban/service/apps/DexRuntime.java");
        assertTrue("DexRuntime 启动在索引缺条目时回退本机包内清单", dex.contains("library.localItem(slot)"));
    }

    @Test public void hallUsesHardwareLayerViewportCullingAndFreshOnChange() {
        String view = read("src/main/java/tv/wanban/core/hall/ArcadeView.java");
        String ctor = methodBody(view, "public ArcadeView(Context context)");
        assertFalse("大厅不再整层软件渲染", ctor.contains("LAYER_TYPE_SOFTWARE"));

        String menu = methodBody(view, "private void drawMenu(Canvas c)");
        assertTrue("菜单绘制走按变化刷新", menu.contains("ensureHallFresh()"));
        assertFalse("菜单绘制不再每帧无条件 hallRefresh()", menu.contains("hallRefresh();"));

        String draw = methodBody(view, "private void drawHallSections(Canvas c, String emptyHint)");
        assertTrue("分节绘制做视口裁剪", draw.contains("visTop") && draw.contains("visBottom"));
        assertTrue("滚出当前屏下沿即停止本节后续绘制", draw.contains("break;"));
    }

    @Test public void launchWindowUsesHallDarkBackgroundInsteadOfDefaultGray() {
        String manifest = read("src/main/AndroidManifest.xml");
        assertTrue("主窗口使用自定义 Theme.Wanban", manifest.contains("@style/Theme.Wanban"));
        String styles = read("src/main/res/values/styles.xml");
        assertTrue("启动窗口底色与大厅一致 #0A0C11", styles.contains("#0A0C11"));
    }

    @Test public void backFromDeepOtherSectionReturnsToPageFirstRowKeepingColumn() throws Exception {
        /* 复现线上场景：前几节分类共 92 条，最后的「其他」节 764 条（合计 856），焦点滑到第 800 张。 */
        HallModel model = new HallModel(null);
        model.setTab(HallModel.TAB_MARKET);
        int total = 856;
        String[] ids = new String[total];
        for (int i = 0; i < total; i++) ids[i] = "rom." + i;
        Method m = HallModel.class.getDeclaredMethod("setMarketSections",
                String[].class, String[].class, int[].class, boolean.class);
        m.setAccessible(true);
        m.invoke(model, ids, new String[]{"动作", "其他"}, new int[]{92, 764}, false);

        model.setCardIndex(803);
        int col = model.displayColumn(model.cardIndex());
        assertTrue("前置条件：焦点在「其他」节深处", col > 0);

        model.focusFirstRow();

        assertEquals("回到页面第一行", 0, model.displayRow(model.cardIndex()));
        assertEquals("列号保持", col, model.displayColumn(model.cardIndex()));
        assertEquals("焦点落在第一节第一行对应列（在屏幕顶部可视区内）", col, model.cardIndex());
    }
}
