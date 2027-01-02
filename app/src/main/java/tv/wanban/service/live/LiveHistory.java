package tv.wanban.service.live;

import java.util.*;
import tv.wanban.service.market.MiniJson;

/** Only confirmed playback enters this bounded, most-recent-first history. */
public final class LiveHistory {
    public static final int LIMIT=10;
    private final List<String> ids=new ArrayList<>();
    public LiveHistory(String json) {
        try { List<Object> rows=MiniJson.list(MiniJson.parseObject("{\"items\":"+json+"}"),"items");
            if(rows!=null)for(Object value:rows)if(value instanceof String&&!((String)value).isEmpty()&&!ids.contains(value)&&ids.size()<LIMIT)ids.add((String)value);
        } catch(Exception ignored) { }
    }
    public void played(String id) {if(id==null||id.isEmpty())return;ids.remove(id);ids.add(0,id);while(ids.size()>LIMIT)ids.remove(ids.size()-1);}
    public List<String> ids(){return new ArrayList<>(ids);}
    public String json(){return MiniJson.stringify(ids);}
}
