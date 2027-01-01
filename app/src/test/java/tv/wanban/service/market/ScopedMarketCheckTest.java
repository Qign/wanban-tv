package tv.wanban.service.market;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ScopedMarketCheckTest {
    private List<MarketSources.Source> sources()throws Exception{
        return MarketSources.parse("{\"schemaVersion\":1,\"sources\":["
            +"{\"id\":\"apps\",\"name\":\"应用\",\"schema\":\"wanban-v2\",\"manifest\":\"https://example.invalid/a\"},"
            +"{\"id\":\"web\",\"name\":\"网页\",\"schema\":\"webapps-v2\",\"manifest\":\"https://example.invalid/w\"}]}",new ArrayList<>()).all();
    }
    @Test public void oneSelectedSourceIgnoresUnrelatedStartupRefreshes()throws Exception{
        MarketRefresh refresh=new MarketRefresh();refresh.begin(sources().subList(0,1));
        refresh.complete("web","网页","失败",Collections.emptyList());
        assertTrue(refresh.running());assertEquals(1,refresh.rows().size());
        refresh.complete("apps","应用","",Arrays.asList("a","a"));
        assertFalse(refresh.running());assertEquals("检查到 1 款应用可更新",refresh.resultText(1));
        assertEquals("已是最新，暂无可更新应用",refresh.resultText(0));
    }
    @Test public void allScopeDistinguishesPartialAndTotalFailure()throws Exception{
        MarketRefresh refresh=new MarketRefresh();refresh.begin(sources());
        refresh.complete("apps","应用","",Arrays.asList("a"));assertTrue(refresh.running());
        refresh.complete("web","网页","网络失败",Collections.emptyList());assertFalse(refresh.running());
        assertTrue(refresh.resultText(1).contains("部分来源检查失败"));assertFalse(refresh.resultText(0).contains("已是最新"));
        refresh.begin(sources());for(MarketSources.Source s:sources())refresh.complete(s.id,s.name,"失败",Collections.emptyList());
        assertEquals("检查失败，请稍后重试",refresh.resultText(0));
    }
    @Test public void webSourceIsRecognizedWithoutBecomingDexOrFc()throws Exception{
        MarketSources.Source web=sources().get(1);assertTrue(web.isWebSource());assertFalse(web.isAppSource());assertFalse(web.isFcSource());
    }
}
