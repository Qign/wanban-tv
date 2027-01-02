package tv.wanban.service.backup;
import android.content.*;
import android.content.pm.ApplicationInfo;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import tv.wanban.service.apps.*;
import tv.wanban.service.backup.BackupArchive.Entry;
import tv.wanban.service.market.*;

/** Exercise real adapters using disk files and an in-memory Android preference service. */
public class BackupManagerTest {
 @Rule public TemporaryFolder temp=new TemporaryFolder();
 private static class Host extends ContextWrapper {
  final File files; final ApplicationInfo info=new ApplicationInfo();final Map<String,Map<String,Object>> prefs=new HashMap<>();
  Host(File root)throws Exception{super(null);files=new File(root,"files");files.mkdirs();info.dataDir=root.getAbsolutePath();info.nativeLibraryDir=new File(root,"lib").getAbsolutePath();new File(info.nativeLibraryDir).mkdirs();Files.write(new File(info.nativeLibraryDir,"libfceumm_libretro_android.so").toPath(),new byte[]{1});Files.write(new File(info.nativeLibraryDir,"libwanban_nes.so").toPath(),new byte[]{2});}
  @Override public Context getApplicationContext(){return this;}
  @Override public File getFilesDir(){return files;}
  @Override public ApplicationInfo getApplicationInfo(){return info;}
  @Override public SharedPreferences getSharedPreferences(String name,int mode){
   Map<String,Object> values=prefs.computeIfAbsent(name,k->new HashMap<>());
   return (SharedPreferences)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.class},(p,m,args)->{
    switch(m.getName()){
     case "getAll":return new HashMap<>(values);case "contains":return values.containsKey(args[0]);
     case "getString":case "getInt":case "getLong":case "getBoolean":case "getFloat":case "getStringSet":return values.getOrDefault(args[0],args[1]);
     case "edit":Map<String,Object> updates=new HashMap<>();Set<String> removals=new HashSet<>();boolean[] clear={false};
      return Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.Editor.class},(editor,method,a)->{
       String n=method.getName();if(n.startsWith("put")){updates.put((String)a[0],a[1]);return editor;}
       if(n.equals("clear")){clear[0]=true;return editor;}if(n.equals("remove")){removals.add((String)a[0]);return editor;}
       if(n.equals("commit")||n.equals("apply")){if(clear[0])values.clear();for(String r:removals)values.remove(r);values.putAll(updates);return n.equals("commit")?Boolean.TRUE:null;}return null;
      });default:return null;
    }
   });
  }
 }
 private Host host;private BackupManager manager;
 @Before public void setup()throws Exception{host=new Host(temp.newFolder());manager=new BackupManager(host);}
 private SourceIndex.Item install(String id,String version,String source)throws Exception{
  String manifest="{\"version\":2,\"items\":[{\"id\":\""+id+"\",\"name\":\"测试\",\"kind\":\"DEX\",\"type\":\"game\",\"version\":\""+version+"\",\"entry\":\"tv.wanban.apps.sample.SampleApp\"}]}";
  File root=new File(host.files,"apps/"+id);File dir=new File(root,version);dir.mkdirs();Files.write(new File(dir,"manifest.json").toPath(),manifest.getBytes(StandardCharsets.UTF_8));Files.write(new File(dir,"app.dex").toPath(),new byte[]{1});AtomicText.write(new File(root,"installed.json"),new AppInstallRecord(version,"",source,1).toJson());return SourceIndex.parsePackageItem(manifest);
 }
 @Test public void restoreAndUndoReplacePrefsAndDataButLeaveCacheUntouched()throws Exception{
  String id="tv.wanban.sample";install(id,"0.1.2","wanban-apps");AppDataStore.prefs(host,id).edit().putString("s.old","keep-before").putInt("best_score",8).commit();
  File data=new File(host.files,"appdata/"+id+"/data/old.txt"),cache=new File(host.files,"appdata/"+id+"/cache/x");data.getParentFile().mkdirs();cache.getParentFile().mkdirs();Files.write(data.toPath(),new byte[]{3});Files.write(cache.toPath(),new byte[]{4});
  manager.restore(Arrays.asList(BackupArchiveTest.app(id,"new")));assertNull(AppDataStore.prefs(host,id).getString("s.old",null));assertEquals(42,AppDataStore.prefs(host,id).getInt("best_score",0));assertFalse(data.exists());assertTrue(cache.exists());
  manager.undo();assertEquals("keep-before",AppDataStore.prefs(host,id).getString("s.old",null));assertEquals(8,AppDataStore.prefs(host,id).getInt("best_score",0));assertArrayEquals(new byte[]{3},Files.readAllBytes(data.toPath()));assertTrue(cache.exists());
 }
 @Test public void missingAppsAreGatedUntilCompatiblePackageInstalled()throws Exception{
  String id="tv.wanban.sample";manager.restore(Arrays.asList(BackupArchiveTest.app(id,"new")));assertTrue(manager.collect().entries.get(0).pending);
  SourceIndex.Item old=install(id,"0.1.1","wanban-apps");assertThrows(IOException.class,()->manager.beforeLaunch(old));assertEquals("new",AppDataStore.prefs(host,id).getString("s.progress",null));
  SourceIndex.Item current=install(id,"0.1.2","wanban-apps");manager.beforeLaunch(current);assertFalse(manager.collect().entries.get(0).pending);
 }
 @Test public void sourceConflictAndNewerDataNeverOverwriteExistingSaves()throws Exception{
  String id="tv.wanban.sample";install(id,"0.1.2","another-source");assertFalse(manager.problem(BackupArchiveTest.app(id,"x")).isEmpty());assertThrows(IOException.class,()->manager.restore(Arrays.asList(BackupArchiveTest.app(id,"x"))));
  install(id,"0.1.1","wanban-apps");assertFalse(manager.problem(BackupArchiveTest.app(id,"x")).isEmpty());
 }
 @Test public void higherCompatibleVersionAcceptedAndOldCachedFilesExcluded()throws Exception{
  String id="tv.wanban.sample";SourceIndex.Item item=install(id,"0.2.0","wanban-apps");manager.restore(Arrays.asList(BackupArchiveTest.app(id,"new")));manager.beforeLaunch(item);BackupArchive collected=manager.collect();assertEquals(1,collected.entries.size());assertEquals("0.2.0",collected.entries.get(0).version);assertEquals(2,collected.entries.get(0).files.size());
 }
 @Test public void clearIsExplicitAndReversible()throws Exception{
  String id="tv.wanban.sample";install(id,"0.1.2","wanban-apps");manager.restore(Arrays.asList(BackupArchiveTest.app(id,"new")));
  Entry e=BackupArchiveTest.app(id,"new");manager.clear(Arrays.asList(new Entry(e.kind,e.id,e.name,e.version,e.source,"","",false,Collections.singletonMap("prefs.json","{}".getBytes(StandardCharsets.UTF_8)))));
  assertTrue(AppDataStore.prefs(host,id).getAll().isEmpty());manager.undo();assertEquals("new",AppDataStore.prefs(host,id).getString("s.progress",null));
 }
 @Test public void fcMismatchRejectedAndExactStateContentRestored()throws Exception{
  String hash=BackupArchiveTest.repeat('a',40);Entry good=new Entry("nes","fc.sample","FC","0","",hash,manager.coreHash(),false,Collections.singletonMap("state.sav",new byte[]{1,2}));manager.restore(Arrays.asList(good));File f=new File(host.files,"nes/state/"+hash+".sav");assertArrayEquals(new byte[]{1,2},Files.readAllBytes(f.toPath()));manager.checkNes(f);
  Entry bad=new Entry("nes","fc.sample","FC","0","",hash,BackupArchiveTest.repeat('b',64),false,good.files);assertThrows(IOException.class,()->manager.restore(Arrays.asList(bad)));assertArrayEquals(new byte[]{1,2},Files.readAllBytes(f.toPath()));
 }
 @Test public void collectingBeforeLaunchPreservesPendingOriginAndVersion()throws Exception{
  String id="tv.wanban.sample";manager.restore(Arrays.asList(BackupArchiveTest.app(id,"new")));
  SourceIndex.Item other=install(id,"0.1.1","another-source");manager.collect();manager.rememberInstalled(id);
  Entry e=manager.collect().entries.get(0);assertEquals("wanban-apps",e.source);assertEquals("0.1.2",e.version);assertTrue(e.pending);assertThrows(IOException.class,()->manager.beforeLaunch(other));
 }
 @Test public void collectingAfterDowngradeCannotRelabelRetainedData()throws Exception{
  String id="tv.wanban.sample";SourceIndex.Item current=install(id,"0.1.2","wanban-apps");manager.restore(Arrays.asList(BackupArchiveTest.app(id,"new")));manager.beforeLaunch(current);
  SourceIndex.Item old=install(id,"0.1.1","wanban-apps");assertEquals("0.1.2",manager.collect().entries.get(0).version);manager.rememberInstalled(id);assertThrows(IOException.class,()->manager.beforeLaunch(old));
 }
 @Test public void clearingBlockedDataAllowsFreshLaunchFromAnotherSource()throws Exception{
  String id="tv.wanban.sample";Entry data=BackupArchiveTest.app(id,"new");manager.restore(Arrays.asList(data));SourceIndex.Item other=install(id,"0.1.1","another-source");
  manager.clear(Arrays.asList(new Entry(data.kind,data.id,data.name,data.version,data.source,"","",false,Collections.singletonMap("prefs.json","{}".getBytes(StandardCharsets.UTF_8)))));
  manager.beforeLaunch(other);assertTrue(AppDataStore.prefs(host,id).getAll().isEmpty());manager.undo();assertThrows(IOException.class,()->manager.beforeLaunch(other));
 }
}

