package tv.wanban.service.market;

import android.content.Context;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Fetch plain news data from the app distribution repository; last-good cache survives offline. */
public final class AppNewsStore {
    public static final String URL="https://raw.githubusercontent.com/Qign/wanban-apps/main/app-news.json";
    private String cached="";
    private volatile boolean running;
    private long attempted;
    private final File file;
    public AppNewsStore(Context context){file=new File(context.getFilesDir(),"market/app-news.json");try{cached=read(new FileInputStream(file));}catch(IOException ignored){}}
    public List<AppNews.Item> items(long now){try{return AppNews.parse(cached,now);}catch(Exception ignored){return Collections.emptyList();}}
    public void refresh(android.view.View target,boolean force){
        long now=System.currentTimeMillis();if(running||!force&&now-attempted<5*60*1000)return;
        running=true;attempted=now;
        new Thread(()->{
            String result=null;
            for(String url:new String[]{URL,"https://gh-proxy.org/"+URL}){
                HttpURLConnection c=null;
                try{c=(HttpURLConnection)new java.net.URL(url).openConnection();c.setConnectTimeout(10000);c.setReadTimeout(15000);
                    if(c.getResponseCode()!=200)continue;
                    String text;try(InputStream in=c.getInputStream()){text=read(in);}
                    AppNews.parse(text,System.currentTimeMillis());result=text;break;
                }catch(Exception error){android.util.Log.w("WanbanNews","news refresh failed",error);}finally{if(c!=null)c.disconnect();}
            }
            final String loaded=result;
            if(loaded!=null){try{File parent=file.getParentFile();if(parent!=null)parent.mkdirs();File tmp=new File(file+".tmp");try(OutputStream out=new FileOutputStream(tmp)){out.write(loaded.getBytes(StandardCharsets.UTF_8));}if(!tmp.renameTo(file))android.util.Log.w("WanbanNews","cache rename failed");}catch(IOException error){android.util.Log.w("WanbanNews","cache write failed",error);}}
            target.post(()->{if(loaded!=null)cached=loaded;running=false;target.invalidate();});
        },"wanban-news").start();
    }
    private static String read(InputStream in)throws IOException{try(InputStream stream=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=stream.read(b))!=-1){if(out.size()+n>256*1024)throw new IOException("news too large");out.write(b,0,n);}return new String(out.toByteArray(),StandardCharsets.UTF_8);}}
}
