package tv.wanban.core.hall;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.service.market.ContentInfo;

/** User-owned web shortcuts and display-only favorite snapshots, independent of sources. */
public final class PersonalLibrary {
    public interface Lookup { boolean test(String id); }
    public static final String RETIRED_H5 = "tv.wanban.web.rhythm-tv";
    public static final String WEB_SOURCE = "web-apps";
    private final Set<String> web = new LinkedHashSet<>();
    private final Map<String, Snapshot> snapshots = new LinkedHashMap<>();
    public static final class Snapshot {
        public final String id, name, kind, icon, type, category, version;
        Snapshot(String[] row) { id=row[0];name=row[1];kind=row[2];icon=row[3];type=row[4];category=row[5];version=row[6]; }
        public ContentInfo content() {
            Map<String,Object> row=new LinkedHashMap<>();row.put("kind",kind);row.put("type",type);row.put("category",category);row.put("version",version);
            return new ContentInfo(row,null);
        }
    }
    public PersonalLibrary(String added, String saved) {
        if(added!=null)for(String id:added.split(","))if(valid(id))web.add(id);
        if(saved!=null)for(String line:saved.split("\n")){
            try {String[] row=line.split("\t",-1);if(row.length!=7)continue;
                for(int i=0;i<row.length;i++)row[i]=URLDecoder.decode(row[i],StandardCharsets.UTF_8.name());
                if(valid(row[0]))snapshots.put(row[0],new Snapshot(row));
            }catch(Exception ignored){}
        }
    }
    private static boolean valid(String id){return HallModel.isKnownGame(id)&&!RETIRED_H5.equals(id);}
    public boolean added(String id){return web.contains(id);}
    public void addWeb(String id){if(valid(id))web.add(id);}
    public void removeWeb(String id){web.remove(id);}
    public Snapshot snapshot(String id){return snapshots.get(id);}
    public void remember(GameMetadata meta, ContentInfo info){
        if(meta!=null&&valid(meta.id))snapshots.put(meta.id,new Snapshot(new String[]{meta.id,meta.name,meta.kind,meta.icon,info.type,info.category,info.version}));
    }
    public void retain(Collection<String> favorites){
        Set<String> keep=new HashSet<>(favorites);keep.addAll(web);snapshots.keySet().retainAll(keep);
    }
    public String addedIds(){return String.join(",",web);}
    public String encode(){
        StringBuilder out=new StringBuilder();
        for(Snapshot s:snapshots.values()){
            if(out.length()>0)out.append('\n');
            String[] row={s.id,s.name,s.kind,s.icon,s.type,s.category,s.version};
            for(int i=0;i<row.length;i++){if(i>0)out.append('\t');
                try{out.append(URLEncoder.encode(row[i],StandardCharsets.UTF_8.name()));}catch(Exception ignored){}
            }
        }return out.toString();
    }
    public static boolean inMine(boolean installed,boolean added,boolean favorite){return installed||added||favorite;}
    public String[] mineIds(Collection<String> registered,Collection<String> favorites,
                            Lookup installed,Lookup isWeb){
        LinkedHashSet<String> candidates=new LinkedHashSet<>(favorites);candidates.addAll(registered);candidates.addAll(web);
        List<String> visible=new ArrayList<>();
        for(String id:candidates)if(valid(id)&&inMine(installed.test(id),isWeb.test(id)&&added(id),favorites.contains(id)))visible.add(id);
        return visible.toArray(new String[0]);
    }
}
