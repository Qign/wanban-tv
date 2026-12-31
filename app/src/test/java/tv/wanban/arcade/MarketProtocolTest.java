package tv.wanban.arcade;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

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
        String json = INDEX.replace("\"items\":[", "\"items\":[{\"id\":\"Bad_ID\"},");
        SourceIndex index = SourceIndex.parseSource(json, "wanban-apps");
        assertEquals(1, index.items.size());
        assertEquals("tv.wanban.maze", index.items.get(0).id);
        assertEquals(1, index.warnings.size());
        assertTrue(index.warnings.get(0).contains("bad-id"));
    }

    @Test public void onlyExplicitEmptyArrayCanClearMarket() throws Exception {
        assertTrue(SourceIndex.parseSource("{\"version\":2,\"items\":[]}", "src").items.isEmpty());
        for (String bad : new String[]{"{\"version\":2}", "{\"version\":2,\"items\":{}}",
                "{\"version\":2,\"items\":[{}]}", "{\"version\":2,\"items\":[null,12]}",
                "{\"version\":2.1,\"items\":[]}"}) {
            try {
                SourceIndex.parseSource(bad, "src");
                fail(bad);
            } catch (MiniJson.ParseException expected) { /* keep last good index */ }
        }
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

    @Test public void sourcesRegistryResolvesByIdOnly() throws Exception {
        /* C-01 §5.2：源身份是字符串 id，不再有 slotRange 号段。 */
        String json = "{\"schemaVersion\":1,\"sources\":["
                + "{\"id\":\"fc-rom\",\"name\":\"FC 游戏\",\"schema\":\"fc-rom-v1\",\"manifest\":\"https://x/fc-rom.json\",\"default\":true},"
                + "{\"id\":\"wanban-apps\",\"name\":\"玩伴小应用\",\"schema\":\"wanban-v2\",\"manifest\":\"https://x/index.json\"}"
                + "]}";
        List<String> warnings = new ArrayList<String>();
        MarketSources sources = MarketSources.parse(json, warnings);
        assertTrue(warnings.toString(), warnings.isEmpty());
        assertEquals(2, sources.all().size());
        assertNotNull(sources.fcSource());
        assertNotNull(sources.appSource());
        assertEquals("fc-rom", sources.defaultSource().id);
        assertEquals("wanban-apps", sources.byId("wanban-apps").id);
        assertNull(sources.byId("300"));
        assertTrue(sources.appSource().isRemote());
        /* fc-rom.json 迁到 wanban-apps 仓库后，宿主只保留在线拉取（缓存 files/market/fc-rom.json）。 */
        assertTrue(sources.fcSource().isRemote());
        assertEquals("https://x/fc-rom.json", sources.fcSource().manifest);

        /* 重复 id 的第二条被丢弃并告警。 */
        String duplicate = json.replace("\"id\":\"wanban-apps\"", "\"id\":\"fc-rom\"");
        List<String> duplicateWarnings = new ArrayList<String>();
        MarketSources parsed = MarketSources.parse(duplicate, duplicateWarnings);
        assertEquals(1, parsed.all().size());
        assertEquals(1, duplicateWarnings.size());
        assertTrue(duplicateWarnings.get(0).contains("duplicate source id: fc-rom"));
    }
}
