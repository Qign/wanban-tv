package tv.wanban.service.market;

import java.util.*;
import java.text.SimpleDateFormat;

/** Source-scoped news, one latest published version per app, in a rolling 30-day window. */
public final class AppNews {
    public static final long WINDOW_MS=30L*24*60*60*1000;
    public static final class Item {
        public final String id,version,publishedAt,summary;
        public final long time;
        private Item(String id,String version,String at,String summary,long time){this.id=id;this.version=version;publishedAt=at;this.summary=summary;this.time=time;}
    }
    public static List<Item> parse(String json,long now) throws MiniJson.ParseException {
        Map<String,Object> root=MiniJson.parseObject(json);
        if(MiniJson.integer(root,"schemaVersion",0)!=1)throw new MiniJson.ParseException("unsupported news schema");
        List<Object> rows=MiniJson.list(root,"items");
        Map<String,Item> latest=new LinkedHashMap<>();
        SimpleDateFormat format=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'",Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));format.setLenient(false);
        if(rows!=null)for(Object value:rows)if(value instanceof Map){
            @SuppressWarnings("unchecked") Map<String,Object> row=(Map<String,Object>)value;
            String id=MiniJson.str(row,"id",""),version=MiniJson.str(row,"version",""),at=MiniJson.str(row,"publishedAt",""),summary=MiniJson.str(row,"summary","").trim();
            if(id.isEmpty()||!version.matches("[0-9]+[.][0-9]+[.][0-9]+")||summary.isEmpty()||summary.length()>200)continue;
            java.text.ParsePosition pos=new java.text.ParsePosition(0);Date date=format.parse(at,pos);
            if(date==null||pos.getIndex()!=at.length()||date.getTime()>now)continue;
            Item item=new Item(id,version,at,summary,date.getTime()),old=latest.get(id);
            if(old==null||compareVersion(version,old.version)>0||version.equals(old.version)&&item.time>old.time)latest.put(id,item);
        }
        List<Item> result=new ArrayList<>();
        for(Item item:latest.values())if(now-item.time<WINDOW_MS)result.add(item);
        Collections.sort(result,(a,b)->Long.compare(b.time,a.time));return Collections.unmodifiableList(result);
    }
    private static int compareVersion(String a,String b){String[] x=a.split("[.]"),y=b.split("[.]");for(int i=0;i<3;i++){int n=new java.math.BigInteger(x[i]).compareTo(new java.math.BigInteger(y[i]));if(n!=0)return n;}return 0;}
    public static boolean scope(String sourceId,boolean enabled){return enabled&&("all".equals(sourceId)||"wanban-apps".equals(sourceId));}
}
