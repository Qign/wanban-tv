package tv.wanban.service.market;
import android.content.*;import java.lang.reflect.*;import java.util.*;import org.junit.Test;
import static org.junit.Assert.*;
public class SourcePersistenceTest {
 static SharedPreferences prefs(Map<String,Object> values){
  SharedPreferences.Editor edit=(SharedPreferences.Editor)Proxy.newProxyInstance(SourcePersistenceTest.class.getClassLoader(),new Class[]{SharedPreferences.Editor.class},(o,m,a)->{
   if(m.getName().equals("putString")){values.put((String)a[0],a[1]);return o;}return null;
  });
  return (SharedPreferences)Proxy.newProxyInstance(SourcePersistenceTest.class.getClassLoader(),new Class[]{SharedPreferences.class},(o,m,a)->{
   switch(m.getName()){case "edit":return edit;case "getString":return values.containsKey(a[0])?values.get(a[0]):a[1];case "getBoolean":return true;default:return null;}
  });
 }
 static SourceStore store(Map<String,Object> values)throws Exception{
  SharedPreferences p=prefs(values);Context c=new ContextWrapper(null){public Context getApplicationContext(){return this;}public SharedPreferences getSharedPreferences(String n,int mode){return p;}};
  Constructor<SourceStore> ctor=SourceStore.class.getDeclaredConstructor(Context.class);ctor.setAccessible(true);return ctor.newInstance(c);
 }
 static Object field(Object o,String name)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
 @Test public void builtinOverridesSurviveDiskRoundTripWithoutUrls()throws Exception{
  Map<String,Object> v=new HashMap<>();v.put("items","[{\"id\":\"fc-rom1\",\"builtin\":true,\"enabled\":true},{\"id\":\"web-apps\",\"builtin\":true,\"enabled\":false}]");
  SourceStore s=store(v);Map<?,?> saved=(Map<?,?>)field(s,"builtinOverrides");assertEquals(true,saved.get("fc-rom1"));assertEquals(false,saved.get("web-apps"));
  Method persist=SourceStore.class.getDeclaredMethod("persist");persist.setAccessible(true);persist.invoke(s);
  assertEquals(saved,field(store(v),"builtinOverrides"));
 }
 @Test public void customEntriesStillRequireNonemptyUrl()throws Exception{
  Map<String,Object> v=new HashMap<>();v.put("items","[{\"id\":\"bad\",\"name\":\"Bad\"},{\"id\":\"good\",\"name\":\"Good\",\"url\":\"https://example.org/index.json\"}]");
  assertEquals(1,((List<?>)field(store(v),"custom")).size());
 }
}
