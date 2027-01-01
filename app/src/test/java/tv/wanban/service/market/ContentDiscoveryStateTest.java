package tv.wanban.service.market;

import org.junit.Test;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class ContentDiscoveryStateTest {
    @Test public void firstSuccessIsBaselineAndMetadataOnlyRefreshAddsNothing() {
        DiscoveryLedger ledger=new DiscoveryLedger();ledger.success("a",Arrays.asList("one","two"));assertEquals(0,ledger.count());
        ledger.success("a",Arrays.asList("two","one","one"));assertEquals(0,ledger.count());
        ledger.success("a",Arrays.asList("one","two","three","three"));assertEquals(1,ledger.count());assertTrue(ledger.recent("three"));
        ledger.success("a",Arrays.asList("one","two","three"));assertTrue(ledger.recent("three"));
    }
    @Test public void threeSourcesPartialFailureRetryAndRestartDoNotDoubleCount() {
        MarketRefresh report=new MarketRefresh();
        List<MarketSources.Source> sources=Arrays.asList(source("a"),source("b"),source("c"));
        for(MarketSources.Source s:sources)report.complete(s.id,s.name,"",Arrays.asList("old"));
        report.begin(sources);report.complete("a","a","",Arrays.asList("old","new"));report.complete("b","b","offline",Collections.emptyList());
        assertTrue(report.running());report.complete("c","c","",Arrays.asList("old","new"));assertFalse(report.running());
        assertTrue(report.summary().contains("部分"));assertEquals(1,report.ledger.count());
        report.retry("b","b");report.complete("b","b","",Arrays.asList("old","new"));assertEquals(1,report.ledger.count());
        DiscoveryLedger restored=new DiscoveryLedger();restored.restore(report.ledger.encode());assertTrue(restored.recent("new"));
        restored.success("b",Arrays.asList("old","new"));assertEquals(1,restored.count());
    }
    @Test public void failedSourceRetainsItsPreviousSuccessfulBaseline() {
        MarketRefresh report=new MarketRefresh();report.complete("a","a","",Arrays.asList("one"));
        report.complete("a","a","offline",Arrays.asList("invented"));
        report.complete("a","a","",Arrays.asList("one","two"));assertEquals(1,report.ledger.count());assertTrue(report.ledger.recent("two"));
    }
    @Test public void newNonemptyBatchReplacesThePreviousRecentResult() {
        DiscoveryLedger l=new DiscoveryLedger();l.success("a",Arrays.asList("a"));
        l.begin();l.success("a",Arrays.asList("a","b"));l.finish();assertTrue(l.recent("b"));
        l.begin();l.success("a",Arrays.asList("a","b","c"));l.finish();assertFalse(l.recent("b"));assertTrue(l.recent("c"));
    }
    @Test public void concurrentRequestsForDifferentVersionsHaveOneExecutor() throws Exception {
        ContentTasks tasks=new ContentTasks();AtomicInteger accepted=new AtomicInteger();
        ExecutorService pool=Executors.newFixedThreadPool(8);List<Future<?>> work=new ArrayList<>();
        try {for(int i=0;i<32;i++){final int v=i;work.add(pool.submit(()->{if(tasks.acquire("app","source","1.0."+v))accepted.incrementAndGet();}));}
            for(Future<?> f:work)f.get(5,TimeUnit.SECONDS);
        }finally{pool.shutdownNow();}
        assertEquals(1,accepted.get());assertEquals(1,tasks.snapshots().size());
    }
    @Test public void taskSnapshotIsImmutableAndRetryUsesANewTarget() {
        ContentTasks t=new ContentTasks();assertTrue(t.acquire("app","source","1.0.0"));
        ContentTasks.Snapshot old=t.get("app");t.update("app",ContentTasks.VERIFYING,100,"");
        assertTrue(old.cancellable());assertFalse(t.get("app").cancellable());assertFalse(t.acquire("app","source","2.0.0"));
        t.update("app",ContentTasks.FAILED,0,"checksum");assertTrue(t.acquire("app","source","2.0.0"));assertTrue(t.get("app").key().endsWith("2.0.0"));
    }
    @Test public void interruptedTasksBecomeRetryableAndCompletedTasksStayReady() {
        ContentTasks t=new ContentTasks();t.acquire("a","s","1");t.acquire("b","s","1");t.update("b",ContentTasks.READY,100,"");
        ContentTasks restored=new ContentTasks();restored.restore(t.encode());
        assertEquals(ContentTasks.FAILED,restored.get("a").phase);assertFalse(restored.get("a").active());assertTrue(restored.acquire("a","s","1"));
        assertEquals(ContentTasks.READY,restored.get("b").phase);assertEquals(100,restored.get("b").percent);
    }
    private static MarketSources.Source source(String id){return new MarketSources.Source(id,id,MarketSources.SCHEMA_APPS,"https://example.invalid/"+id,false,true,false,null);}
}
