package tv.wanban.service.market;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class ScreenshotSetTest {
    private SourceIndex.Item parse(String fields, boolean channel) throws Exception {
        String row = """
            {"id":"github.example.demo","name":"Demo","type":"game","kind":"DEX",
             "version":"0.1.0","entry":"example.Demo","file":"demo/0.1.0.wba","size":12,
             "sha256":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            """ + fields + "}";
        String json = """
            {"version":2,"repo":"https://example.test/repo/","base":"packages/",
             "proxy":"https://proxy.test/","items":[
            """ + row + "]}";
        return channel ? SourceIndex.parseSource(json, "test").items.get(0) : SourceIndex.parsePackageItem(json);
    }
    @Test public void resolvesOrderedImagesFromRepoRootAndProxy() throws Exception {
        SourceIndex.Item item = parse("""
            "screenshots":["apps/demo/artwork/v1/one.png","https://cdn.test/v2/two.png"]
            """, true);
        assertEquals(2, item.screenshots.urls.size());
        assertEquals("https://proxy.test/https://example.test/repo/apps/demo/artwork/v1/one.png", item.screenshots.urls.get(0));
        assertEquals("https://cdn.test/v2/two.png", item.screenshots.fallbacks.get(1));
    }
    @Test public void invalidOptionalFieldsDoNotDiscardApplication() throws Exception {
        SourceIndex.Item item = parse("""
            "screenshots":[null,123,"../bad.png","/bad.png","http://bad.test/a.png","", "a.png", "a.png", "b.png", "c.png", "d.png", "e.png"]
            """, true);
        assertEquals(Arrays.asList("a.png","b.png","c.png","d.png"), item.screenshots.paths);
        assertTrue(parse("\"screenshots\":{}", true).screenshots.urls.isEmpty());
    }
    @Test public void packageWithoutRepoOnlyResolvesAbsoluteImagesAndOldPackagesRemainValid() throws Exception {
        assertEquals(Collections.singletonList("https://cdn.test/one.png"), parse("""
            "screenshots":["relative.png","https://cdn.test/one.png"]
            """, false).screenshots.urls);
        assertTrue(parse("\"desc\":\"legacy\"", true).screenshots.urls.isEmpty());
    }
    @Test public void changingImageUrlChangesCacheIdentityWithoutChangingRuntimeVersion() throws Exception {
        SourceIndex.Item a=parse("\"screenshots\":[\"v1/a.png\"]", true);
        SourceIndex.Item b=parse("\"screenshots\":[\"v2/a.png\"]", true);
        assertEquals(a.version,b.version);
        assertNotEquals(a.screenshots.urls,b.screenshots.urls);
        try { a.screenshots.urls.add("bad"); fail(); } catch (UnsupportedOperationException expected) { }
    }
}
