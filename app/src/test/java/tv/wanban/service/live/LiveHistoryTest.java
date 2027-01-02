package tv.wanban.service.live;
import org.junit.Test;
import static org.junit.Assert.*;
public class LiveHistoryTest {
    @Test public void boundedUniqueAndRoundTrips(){LiveHistory h=new LiveHistory("[]");for(int i=0;i<12;i++)h.played("channel"+i);h.played("channel5");assertEquals(10,h.ids().size());assertEquals("channel5",h.ids().get(0));assertEquals(h.ids(),new LiveHistory(h.json()).ids());}
    @Test public void malformedHistoryIsHarmless(){LiveHistory h=new LiveHistory("bad");assertTrue(h.ids().isEmpty());h.played("");assertTrue(h.ids().isEmpty());}
}
