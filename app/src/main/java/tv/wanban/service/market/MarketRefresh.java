package tv.wanban.service.market;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Shared read-only refresh report, fed by the existing source loaders. */
public final class MarketRefresh {
    public static final MarketRefresh shared = new MarketRefresh();
    public final DiscoveryLedger ledger = new DiscoveryLedger();
    public static final class Row {
        public final String id, name, error; public final boolean running;
        Row(String id, String name, boolean running, String error) {
            this.id=id; this.name=name; this.running=running; this.error=error;
        }
    }
    private final Map<String, Row> rows = new LinkedHashMap<>();
    private File file; private boolean batch, scoped;
    public synchronized void init(File dir) {
        if (file != null) return;
        file = new File(dir, "market/discovery-snapshots-v1.txt");
        try { ledger.restore(AtomicText.read(file)); }
        catch (IOException ignored) { }
    }
    public synchronized void begin(Collection<MarketSources.Source> sources) {
        rows.clear(); batch = true; scoped = true; ledger.begin();
        for (MarketSources.Source s : sources) if (s.enabled && !s.devOnly) rows.put(s.id, new Row(s.id,s.name,true,""));
        if (rows.isEmpty()) { batch=false; ledger.finish(); }
    }
    public synchronized void baseline(String id, Collection<String> ids) {
        if (!ledger.hasSource(id)) ledger.success(id, ids);
    }
    public synchronized void complete(String id, String name, String error, Collection<String> ids) {
        if (error == null || error.isEmpty()) ledger.success(id, ids);
        if(!scoped||rows.containsKey(id))rows.put(id,new Row(id,name,false,error == null ? "" : error));
        if (batch && !running()) { batch=false; ledger.finish(); }
        if (file != null) AtomicText.write(file,ledger.encode());
    }
    public synchronized List<Row> rows() { return Collections.unmodifiableList(new ArrayList<>(rows.values())); }
    public synchronized void retry(String id,String name) { rows.put(id,new Row(id,name,true,"")); }
    public synchronized boolean running() { for (Row r:rows.values()) if(r.running)return true; return false; }
    public synchronized String resultText(int updates) {
        int failed=0;
        for(Row row:rows.values())if(!row.error.isEmpty())failed++;
        if(rows.isEmpty())return "没有可检查的市场源";
        if(failed==rows.size())return "检查失败，请稍后重试";
        if(failed>0)return updates>0?"发现 "+updates+" 款可更新，部分来源检查失败":"部分来源检查失败，请稍后重试";
        return updates>0?"检查到 "+updates+" 款应用可更新":"已是最新，暂无可更新应用";
    }
    public synchronized String summary() {
        if (running()) return "正在检查已启用源…";
        if (rows.isEmpty()) return "刷新清单并检查内容更新";
        int failed=0; for(Row r:rows.values()) if(!r.error.isEmpty())failed++;
        return failed==rows.size()?"检查失败 · 沿用缓存，可重试":failed>0?"部分源失败 · "+failed+" / "+rows.size()+" · 可重试":"检查完成 · 最近新增 "+ledger.count()+" 项";
    }
}
