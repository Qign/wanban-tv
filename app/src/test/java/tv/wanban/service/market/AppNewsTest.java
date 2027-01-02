package tv.wanban.service.market;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class AppNewsTest {
    private final long now=java.time.Instant.parse("2027-01-02T12:00:00Z").toEpochMilli();
    private String row(String id,String version,String time){Map<String,Object> r=new LinkedHashMap<>();r.put("id",id);r.put("version",version);r.put("publishedAt",time);r.put("summary","新增玩法");return MiniJson.stringify(r);}
    private String feed(String...rows){return "{\"schemaVersion\":1,\"items\":["+String.join(",",rows)+"]}";}
    @Test public void latestVersionWinsAndNewestFirst()throws Exception{
        List<AppNews.Item> items=AppNews.parse(feed(row("a","0.1.1","2027-01-01T00:00:00Z"),row("a","0.1.2","2027-01-02T01:00:00Z"),row("b","1.0.0","2027-01-02T02:00:00Z")),now);
        assertEquals(2,items.size());assertEquals("b",items.get(0).id);assertEquals("0.1.2",items.get(1).version);
    }
    @Test public void thirtyDayBoundaryIsExclusiveAndFutureHidden()throws Exception{
        assertEquals(1,AppNews.parse(feed(row("old","1.0.0","2026-12-03T12:00:00Z"),row("fresh","1.0.0","2026-12-03T12:00:01Z"),row("future","1.0.0","2027-01-03T00:00:00Z")),now).size());
    }
    @Test public void editingAnOlderVersionCannotDisplaceLatest()throws Exception{
        assertEquals("0.1.10",AppNews.parse(feed(row("a","0.1.10","2027-01-01T00:00:00Z"),row("a","0.1.9","2027-01-02T00:00:00Z")),now).get(0).version);
    }
    @Test public void badEntriesDoNotDropGoodRows()throws Exception{
        assertEquals(1,AppNews.parse(feed(row("a","0.1.0","2027-01-01T00:00:00Z"),row("b","0.1.0","2027-02-31T00:00:00Z"),row("c","bad","2027-01-01T00:00:00Z")),now).size());
    }
    @Test public void sourceScopeHonorsDisabledSource(){assertTrue(AppNews.scope("all",true));assertTrue(AppNews.scope("wanban-apps",true));assertFalse(AppNews.scope("fc-rom1",true));assertFalse(AppNews.scope("all",false));}
    @Test(expected=MiniJson.ParseException.class)public void unsupportedSchemaIsRejected()throws Exception{AppNews.parse("{\"schemaVersion\":2}",now);}
}
