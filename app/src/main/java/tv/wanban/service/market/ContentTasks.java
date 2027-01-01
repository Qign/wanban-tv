package tv.wanban.service.market;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** One executor owns a content ID until it publishes a terminal state. Snapshots are immutable. */
public final class ContentTasks {
    public static final ContentTasks shared = new ContentTasks();
    public static final int DOWNLOADING=0, VERIFYING=1, READY=2, FAILED=3, CANCELLED=4;
    public static final class Snapshot {
        public final String id, source, version, error; public final int phase, percent;
        Snapshot(String id,String source,String version,int phase,int percent,String error) {
            this.id=id;this.source=source;this.version=version;this.phase=phase;
            this.percent=Math.max(0,Math.min(100,percent));this.error=error==null?"":error;
        }
        public boolean active(){ return phase==DOWNLOADING || phase==VERIFYING; }
        public boolean cancellable(){ return phase==DOWNLOADING; }
        public String label(){ return phase==VERIFYING?"校验安装中":phase==READY?"安装完成":phase==FAILED?"失败 · "+error:phase==CANCELLED?"已取消":"下载中 "+percent+"%"; }
        public String key(){ return source+"/"+id+"/"+version; }
    }
    private final Map<String,Snapshot> tasks=new LinkedHashMap<>();
    private File file;
    public synchronized void init(File dir){
        if(file!=null)return; file=new File(dir,"market/content-tasks-v1.txt");
        try { restore(AtomicText.read(file)); }catch(IOException ignored){}
    }
    public synchronized boolean acquire(String id,String source,String version){
        Snapshot old=tasks.get(id); if(old!=null&&old.active())return false;
        tasks.put(id,new Snapshot(id,source,version,DOWNLOADING,0,""));save();return true;
    }
    public synchronized void update(String id,int phase,int percent,String error){
        Snapshot old=tasks.get(id);if(old==null)return;
        tasks.put(id,new Snapshot(id,old.source,old.version,phase,percent,error));
        if(old.phase!=phase)save();
    }
    public synchronized Snapshot get(String id){return tasks.get(id);}
    public synchronized List<Snapshot> snapshots(){return Collections.unmodifiableList(new ArrayList<>(tasks.values()));}
    public synchronized void forget(String id){Snapshot s=tasks.get(id);if(s==null||!s.active()){tasks.remove(id);save();}}
    public synchronized String encode(){
        StringBuilder out=new StringBuilder();
        for(Snapshot s:tasks.values())out.append(s.id).append('\t').append(s.source).append('\t').append(s.version).append('\t').append(s.phase).append('\n');
        return out.toString();
    }
    public synchronized void restore(String text){
        tasks.clear();for(String row:text.split("\n")){String[] p=row.split("\t",-1);if(p.length!=4)continue;
            try{int phase=Integer.parseInt(p[3]);boolean interrupted=phase==DOWNLOADING||phase==VERIFYING;
                tasks.put(p[0],new Snapshot(p[0],p[1],p[2],interrupted?FAILED:phase,phase==READY?100:0,interrupted?"上次任务中断，请重试":"请重试"));
            }catch(NumberFormatException ignored){}
        }
    }
    private void save(){if(file!=null)AtomicText.write(file,encode());}
}
