package tv.wanban.service.apps;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Main-thread owned, bounded decoded sample cache for one application session. */
final class AppAudio {
    static final long MAX_FILE_BYTES=256*1024;
    static final int MAX_SAMPLES=256;
    static final long MAX_PCM_BYTES=16L*1024*1024;
    static final long MAX_SAMPLE_PCM_BYTES=1_000_000;
    static final class Info {
        final long bytes, durationMs;
        Info(long bytes,long durationMs){this.bytes=bytes;this.durationMs=durationMs;}
    }
    interface Completion { void complete(int sample,boolean success); }
    interface Backend {
        void onLoaded(Completion completion);
        int load(File file);
        void play(int sample);
        void stopAll();
        void release();
        default Info inspect(File file) throws IOException { return new Info(MAX_SAMPLE_PCM_BYTES,6000); }
        default void unload(int sample) {}
        default long now(){return System.nanoTime()/1_000_000;}
        default void diagnostic(String reason,int samples,long bytes) {}
    }
    interface Factory { Backend create(); }
    private static final class Sample {
        final int id;final Info info;
        boolean ready,wanted;long playingUntil;
        Sample(int id,Info info){this.id=id;this.info=info;wanted=true;}
    }
    private final File root;
    private final Factory factory;
    private final LinkedHashMap<String,Sample> samples=new LinkedHashMap<>(16,.75f,true);
    private final Set<String> known=new HashSet<>();
    private Backend backend;
    private long pcmBytes;
    private boolean enabled,active,closed;
    AppAudio(File root,Factory factory){this.root=root;this.factory=factory;}
    void setEnabled(boolean value){enabled=value;if(!value)silence();}
    void resume(){if(!closed)active=true;}
    void pause(){active=false;silence();}
    int cachedSamples(){return samples.size();}
    long decodedBytes(){return pcmBytes;}
    private void report(String reason){if(backend!=null)backend.diagnostic(reason,samples.size(),pcmBytes);}
    void play(String name){
        if(!enabled||!active||closed)return;
        try {
            File file=resolve(root,name);if(file==null){report("invalid-file");return;}
            String path=file.getPath();Sample sample=samples.get(path);
            if(sample!=null){if(sample.ready)start(sample);else sample.wanted=true;return;}
            if(!known.contains(path)&&known.size()>=MAX_SAMPLES){report("sample-limit");return;}
            ensureBackend();
            Info info=backend.inspect(file);
            if(info==null||info.bytes<=0||info.bytes>MAX_SAMPLE_PCM_BYTES||info.durationMs<=0){report("invalid-decoded-size");return;}
            reclaim(info.bytes,false);
            if(pcmBytes+info.bytes>MAX_PCM_BYTES){report("cache-busy");return;}
            int id=backend.load(file);if(id==0){report("load-failed");return;}
            samples.put(path,new Sample(id,info));known.add(path);pcmBytes+=info.bytes;report("loading");
        }catch(RuntimeException|IOException failure){report("load-error:"+failure.getClass().getSimpleName());}
    }
    private void ensureBackend(){
        if(backend!=null)return;
        final Backend created=factory.create();backend=created;
        created.onLoaded((id,success)->{
            if(closed||backend!=created)return;
            Iterator<Map.Entry<String,Sample>> it=samples.entrySet().iterator();
            while(it.hasNext()){
                Sample s=it.next().getValue();if(s.id!=id)continue;
                if(!success){it.remove();pcmBytes-=s.info.bytes;created.unload(id);report("decode-failed");return;}
                s.ready=true;boolean requested=s.wanted;s.wanted=false;
                if(requested&&enabled&&active)try{start(s);}catch(RuntimeException error){report("play-failed");}
                report("loaded");return;
            }
        });
    }
    private void start(Sample sample){
        backend.play(sample.id);
        sample.playingUntil=backend.now()+sample.info.durationMs+100;
    }
    private void reclaim(long needed,boolean all){
        if(backend==null)return;
        long now=backend.now();Iterator<Sample> it=samples.values().iterator();
        while(it.hasNext()&&(all||pcmBytes+needed>MAX_PCM_BYTES)){
            Sample s=it.next();
            // Pending decodes and samples with live streams are never unloaded.
            if(!s.ready||s.playingUntil>now)continue;
            backend.unload(s.id);pcmBytes-=s.info.bytes;it.remove();
        }
    }
    void trimMemory(){reclaim(0,true);report("memory-trim");}
    private void silence(){
        for(Sample s:samples.values()){s.wanted=false;s.playingUntil=0;}
        if(backend!=null)backend.stopAll();
    }
    void close(){
        if(closed)return;closed=true;active=false;
        samples.clear();known.clear();pcmBytes=0;
        Backend old=backend;backend=null;if(old!=null)old.release();
    }
    static File resolve(File root,String name) throws IOException {
        if(name==null||name.isEmpty()||name.startsWith("/")||name.indexOf(':')>=0||name.indexOf('\\')>=0||new File(name).isAbsolute())return null;
        for(String part:name.split("/"))if("..".equals(part))return null;
        String lower=name.toLowerCase(Locale.ROOT);if(!lower.endsWith(".wav")&&!lower.endsWith(".ogg"))return null;
        File file=new File(root,name).getCanonicalFile();
        if(!file.getPath().startsWith(root.getCanonicalPath()+File.separator)||!file.isFile()||file.length()<=0||file.length()>MAX_FILE_BYTES)return null;
        return file;
    }
}
