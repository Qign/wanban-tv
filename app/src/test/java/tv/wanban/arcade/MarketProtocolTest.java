package tv.wanban.arcade;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

import tv.wanban.service.market.AppIdRegistry;
import tv.wanban.service.market.MarketSources;
import tv.wanban.service.market.MiniJson;
import tv.wanban.service.market.SourceIndex;

import static org.junit.Assert.*;

/** C-01 / E-07 host-side protocol: source registry, v2 index parsing, slot registry. */
public class MarketProtocolTest {

    private static final String INDEX = "{"
            + "\"version\":2,"
            + "\"repo\":\"https://raw.githubusercontent.com/Qign/wanban-apps/main/\","
            + "\"base\":\"apps/\","
            + "\"proxy\":\"https://gh-proxy.org/\","
            + "\"items\":[{"
            + "\"id\":\"tv.wanban.maze\",\"name\":\"迷宫追逐\",\"desc\":\"迷宫\",\"type\":\"game\","
            + "\"tags\":[\"迷宫\",\"街机\"],\"kind\":\"DEX\",\"version\":\"0.1.0\",\"apiVersion\":1,"
            + "\"entry\":\"tv.wanban.apps.maze.MazeChaseApp\","
            + "\"capabilities\":[\"input.dpad\",\"pause\"],"
            + "\"input\":{\"actions\":[\"move.up\",\"move.down\",\"move.left\",\"move.right\",\"confirm\"],"
            + "\"labels\":{\"confirm\":\"确定\"},\"repeat\":[],\"pointer\":{\"mode\":\"none\"},\"pad\":\"auto\"},"
            + "\"backPolicy\":\"hall\","
            + "\"file\":\"tv.wanban.maze/0.1.0.wba\",\"size\":6800,"
            + "\"sha256\":\"202c09b1971e60b2a8e09620899d5c16feffbde30e9b70bbc8561383740baaeb\""
            + "}]}";

    @Test public void indexParsesEnvelopeAndItem() throws Exception {
        SourceIndex index = SourceIndex.parseSource(INDEX, "wanban-apps");
        assertEquals(2, index.version);
        assertEquals("wanban-apps", index.sourceId);
        assertEquals(1, index.items.size());
        SourceIndex.Item item = index.items.get(0);
        assertEquals("tv.wanban.maze", item.id);
        assertEquals("迷宫追逐", item.name);
        assertEquals("DEX", item.kind);
        assertEquals("0.1.0", item.version);
        assertEquals("tv.wanban.apps.maze.MazeChaseApp", item.entry);
        assertEquals("tv.wanban.maze/0.1.0.wba", item.file);
        assertEquals(6800, item.size);
        assertEquals(2, item.tags.size());
        assertNotNull(item.input);
        assertEquals("确定", item.input.label("confirm", "确认"));
        assertTrue(item.input.hasAction("move.up"));
        assertEquals("https://gh-proxy.org/https://raw.githubusercontent.com/Qign/wanban-apps/main/apps/tv.wanban.maze/0.1.0.wba", item.url);
        assertEquals("https://raw.githubusercontent.com/Qign/wanban-apps/main/apps/tv.wanban.maze/0.1.0.wba", item.urlFallback);
        assertTrue(index.warnings.isEmpty());
    }

    @Test public void badItemIsSkippedWithoutLosingTheList() throws Exception {
        String json = INDEX.replace("\"id\":\"tv.wanban.maze\"", "\"id\":\"Bad_ID\"");
        SourceIndex index = SourceIndex.parseSource(json, "wanban-apps");
        assertEquals(0, index.items.size());
        assertEquals(1, index.warnings.size());
        assertTrue(index.warnings.get(0).contains("bad-id"));
    }

    @Test public void wrongSourceVersionIsRejected() {
        try {
            SourceIndex.parseSource(INDEX.replace("\"version\":2", "\"version\":1"), "wanban-apps");
            fail("v1 fc list must not parse as an app source");
        } catch (MiniJson.ParseException expected) {
            assertTrue(expected.getMessage().contains("version"));
        }
    }

    @Test public void packageManifestHoldsExactlyOneItem() throws Exception {
        String pkg = "{\"version\":2,\"items\":[{\"id\":\"tv.wanban.maze\",\"name\":\"迷宫追逐\","
                + "\"type\":\"game\",\"kind\":\"DEX\",\"version\":\"0.1.0\","
                + "\"entry\":\"tv.wanban.apps.maze.MazeChaseApp\"}]}";
        SourceIndex.Item item = SourceIndex.parsePackageItem(pkg);
        assertEquals("tv.wanban.maze", item.id);
        assertNull(item.file);
        assertTrue(item.url.isEmpty());
    }

    @Test public void idsMustBeNamespaced() {
        assertTrue(SourceIndex.validId("tv.wanban.maze"));
        assertTrue(SourceIndex.validId("github.qizhuocai.reader"));
        assertFalse(SourceIndex.validId("maze"));
        assertFalse(SourceIndex.validId("app1"));
        assertFalse(SourceIndex.validId("TV.WanBan.Maze"));
        assertFalse(SourceIndex.validId("tv..maze"));
    }

    @Test public void sourcesRegistryKeepsRangesDisjoint() throws Exception {
        String json = "{\"schemaVersion\":1,\"sources\":["
                + "{\"id\":\"fc-rom\",\"name\":\"FC 游戏\",\"schema\":\"fc-rom-v1\",\"manifest\":\"asset:market/fc-rom.json\",\"slotRange\":[100,299],\"default\":true},"
                + "{\"id\":\"wanban-apps\",\"name\":\"玩伴小应用\",\"schema\":\"wanban-v2\",\"manifest\":\"https://x/index.json\",\"slotRange\":[300,499]}"
                + "]}";
        List<String> warnings = new ArrayList<String>();
        MarketSources sources = MarketSources.parse(json, warnings);
        assertTrue(warnings.toString(), warnings.isEmpty());
        assertEquals(2, sources.all().size());
        assertNotNull(sources.fcSource());
        assertNotNull(sources.appSource());
        assertEquals("fc-rom", sources.defaultSource().id);
        assertTrue(sources.appSource().isRemote());
        assertTrue(sources.fcSource().isAsset());
        assertEquals("market/fc-rom.json", sources.fcSource().assetPath());

        String overlap = json.replace("[300,499]", "[299,499]");
        List<String> overlapWarnings = new ArrayList<String>();
        MarketSources parsed = MarketSources.parse(overlap, overlapWarnings);
        assertEquals(1, parsed.all().size());
        assertEquals(1, overlapWarnings.size());
    }

    @Test public void registryFreezesFcSlotsAndAllocatesAppsAbove() {
        java.io.File dir = new java.io.File(System.getProperty("java.io.tmpdir"), "wanban-reg-" + System.nanoTime());
        java.io.File file = new java.io.File(dir, "registry.json");
        AppIdRegistry registry = AppIdRegistry.forFile(file);
        assertEquals(100, registry.slotOfFc("contra", 0));
        assertEquals(101, registry.slotOfFc("smb3", 1));
        assertEquals(100, registry.slotOfFc("contra", 0)); // frozen
        assertEquals(300, registry.slotOfApp("tv.wanban.maze"));
        assertEquals(301, registry.slotOfApp("tv.wanban.reader"));
        assertEquals(300, registry.slotOfApp("tv.wanban.maze"));

        // A row inserted at the front later keeps old slots and takes the lowest free FC slot.
        assertEquals(102, registry.slotOfFc("newgame", 0));
        assertEquals(100, registry.slotOf("contra"));
        assertEquals("tv.wanban.maze", registry.idOf(300));

        // Reload from disk keeps every decision.
        AppIdRegistry again = AppIdRegistry.forFile(file);
        assertEquals(100, again.slotOf("contra"));
        assertEquals(102, again.slotOf("newgame"));
        assertEquals(300, again.slotOf("tv.wanban.maze"));
        assertEquals(302, again.slotOfApp("tv.wanban.clock"));
        assertTrue(AppIdRegistry.isAppSlot(300));
        assertFalse(AppIdRegistry.isAppSlot(299));
        assertTrue(AppIdRegistry.isFcSlot(299));
        java.io.File[] children = dir.listFiles();
        if (children != null) for (java.io.File child : children) //noinspection ResultOfMethodCallIgnored
            child.delete();
        //noinspection ResultOfMethodCallIgnored
        dir.delete();
    }
}
