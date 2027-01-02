package tv.wanban.service.music;
import android.content.*;
import java.lang.reflect.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class MusicFavoritePersistenceTest {
    private static void resetHub() throws Exception {
        for(String name:new String[]{"queue","store"}){Field field=MusicHub.class.getDeclaredField(name);field.setAccessible(true);field.set(null,null);}
        MusicStore.reset();
    }
    private static Context context(Map<String,Object> data){
        SharedPreferences.Editor editor=(SharedPreferences.Editor)Proxy.newProxyInstance(MusicFavoritePersistenceTest.class.getClassLoader(),new Class[]{SharedPreferences.Editor.class},(p,m,a)->{
            if(m.getName().startsWith("put")){data.put((String)a[0],a[1]);return p;}
            if(m.getName().equals("remove")){data.remove(a[0]);return p;}
            return m.getReturnType()==boolean.class?true:null;
        });
        SharedPreferences prefs=(SharedPreferences)Proxy.newProxyInstance(MusicFavoritePersistenceTest.class.getClassLoader(),new Class[]{SharedPreferences.class},(p,m,a)->{
            if(m.getName().equals("edit"))return editor;
            if(m.getName().startsWith("get"))return data.getOrDefault(a[0],a[1]);return null;
        });
        return new ContextWrapper(null){public Context getApplicationContext(){return this;}public SharedPreferences getSharedPreferences(String n,int mode){return prefs;}};
    }
    @Test public void cancellingFavoritePersistsRemovalAndOtherSourceMetadataSurvives()throws Exception{
        Map<String,Object> data=new HashMap<>();Context context=context(data);resetHub();
        MusicTrack a=new MusicTrack("a","跨源保留的收藏","https://example.invalid/a",0,"");
        MusicTrack b=new MusicTrack("b","第二个收藏","https://example.invalid/b",0,"");
        MusicQueue queue=MusicHub.queue(context);queue.playQueue(Arrays.asList(a),0);MusicHub.favoriteToggle(context);
        queue.playQueue(Arrays.asList(b),0);MusicHub.favoriteToggle(context);
        assertEquals(2,MusicHub.favoriteTracks(context).size());MusicHub.favoriteToggle(context);
        assertEquals(1,MusicHub.favoriteTracks(context).size());
        resetHub();MusicQueue restored=MusicHub.queue(context);
        assertTrue(restored.favorites().contains(a.key()));assertFalse(restored.favorites().contains(b.key()));
        assertEquals(a.key(),MusicHub.favoriteTracks(context).get(0).key());resetHub();
    }
    @Test public void rowStatusDistinguishesConnectionBufferFailureAndPause(){
        MusicQueue.State[] states={MusicQueue.State.RESOLVING,MusicQueue.State.BUFFERING,MusicQueue.State.ERROR,MusicQueue.State.PAUSED};
        String[] labels={"连接中","缓冲中","播放失败","已暂停"};
        for(int i=0;i<states.length;i++)assertEquals(labels[i],new MusicQueue.MusicSnapshot(states[i],"",false,true,true,false,false,"").rowStatus());
    }
}
