package tv.wanban.service.backup;
import android.content.Context;
import android.content.SharedPreferences;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import tv.wanban.arcade.BuildConfig;
import tv.wanban.service.apps.*;
import tv.wanban.service.market.*;
import tv.wanban.service.backup.BackupArchive.Entry;

/** Host-owned save adapters. WebView data, CACHE, packages and device credentials are excluded. */
public final class BackupManager implements BackupTransactions.Storage {
 public static final Object LOCK=new Object();
 private final Context context;
 private final File files,root;
 private final BackupTransactions transactions;
 private String cachedCore;
 public BackupManager(Context context){Context app=context.getApplicationContext();this.context=app==null?context:app;files=canonical(this.context.getFilesDir());root=new File(files,"backup");transactions=new BackupTransactions(root,this);}
 private static File canonical(File file){try{return file.getCanonicalFile();}catch(IOException bad){return file.getAbsoluteFile();}}
 public File root(){return root;}
 public void clear(List<Entry> empty)throws IOException{synchronized(LOCK){transactions.restore(empty,BuildConfig.VERSION_NAME);}}
 public boolean recover()throws IOException{synchronized(LOCK){return transactions.recover();}}
 public boolean hasUndo(){return transactions.hasUndo();}
 public BackupArchive undoPreview()throws IOException{return transactions.undoPreview();}
 public void undo()throws IOException{synchronized(LOCK){transactions.restore(transactions.undoPreview().entries,BuildConfig.VERSION_NAME);}}
 public void restore(List<Entry> entries)throws IOException{synchronized(LOCK){
  List<Entry> accepted=new ArrayList<>();
  for(Entry e:entries){String problem=problem(e);if(!problem.isEmpty())throw new IOException(e.name+"："+problem);accepted.add(e.withPending(e.kind.equals("app")&&installed(e.id)==null));}
  transactions.restore(accepted,BuildConfig.VERSION_NAME);
 }}
 /** Empty means restorable; a missing app is staged in its final namespace behind a launch gate. */
 public String problem(Entry e)throws IOException{
  if(e.kind.equals("nes"))return e.coreHash.equals(coreHash())?"":"模拟器版本不同，暂不能恢复";
  Installed local=installed(e.id);
  if(local==null)return "";
  if(!local.source.equals(e.source))return "应用来源不同，不能覆盖";
  if(AppUpdatePolicy.compareVersion(local.item.version,e.version)<0)return "请先升级到 v"+e.version+" 或更高版本";
  return "";
 }
 public String status(Entry e)throws IOException{String p=problem(e);if(!p.isEmpty())return p;if(e.kind.equals("app")&&installed(e.id)==null)return "未安装 · 保留待恢复";return e.kind.equals("nes")?"相同 ROM 内容时生效":"可恢复 · 整体替换本机存档";}
 public BackupArchive collect()throws IOException{synchronized(LOCK){
  Set<String> ids=new TreeSet<>();
  for(File d:list(new File(files,"apps")))if(d.isDirectory()&&BackupArchive.validId(d.getName()))ids.add(d.getName());
  for(File d:list(new File(files,"appdata")))if(d.isDirectory()&&BackupArchive.validId(d.getName()))ids.add(d.getName());
  File prefsDir=new File(canonical(new File(context.getApplicationInfo().dataDir)),"shared_prefs");
  for(File p:list(prefsDir)){String n=p.getName();if(n.startsWith("wanban_app_")&&n.endsWith(".xml")){String id=n.substring(11,n.length()-4);if(BackupArchive.validId(id))ids.add(id);}}
  for(File m:list(new File(root,"catalog")))if(m.getName().startsWith("app-")){String id=m.getName().substring(4);if(BackupArchive.validId(id))ids.add(id);}
  List<Entry> entries=new ArrayList<>();long total=0;
  for(String id:ids){
   Installed local=installed(id);Entry hint=descriptor("app",id);
   if(local!=null){if(!"DEX".equals(local.item.kind))continue;hint=new Entry("app",id,local.item.name,local.item.version,local.source,"","",false,Collections.emptyMap());}
   if(hint==null)hint=new Entry("app",id,id,"0","","","",false,Collections.emptyMap());
   Entry e=snapshot(hint);Map<String,Object> p=BackupArchive.validatePrefs(e.files.get("prefs.json"));
   if(!p.isEmpty()||e.files.size()>1||e.pending){entries.add(e);total+=e.bytes();remember(e);}
  }
  Map<String,String[]> names=romNames();String core=null;
  for(File f:list(new File(files,"nes/state"))){
   if(!f.getName().matches("[0-9a-f]{40}[.]sav")||f.length()==0)continue;
   if(core==null)core=coreHash();String hash=f.getName().substring(0,40);Entry meta=descriptor("nes",hash);String[] name=names.get(hash);
   Entry hint=meta!=null?meta:new Entry("nes",name==null?"":name[0],name==null?"FC 存档 "+hash.substring(0,8):name[1],"0","",hash,core,false,Collections.emptyMap());
   Entry e=snapshot(hint);entries.add(e);total+=e.bytes();remember(e);
  }
  if(total>BackupArchive.MAX_BYTES||entries.size()>BackupArchive.MAX_ITEMS)throw new IOException("存档过多，请清理不需要的存档后重试");
  return new BackupArchive(System.currentTimeMillis(),BuildConfig.VERSION_NAME,entries);
 }}
 @Override public Entry snapshot(Entry hint)throws IOException{
  Map<String,byte[]> data=new TreeMap<>();Entry saved=descriptor(hint.kind,hint.kind.equals("app")?hint.id:hint.romHash);
  Entry meta=saved==null?hint:saved;
  if(hint.kind.equals("app")){
   Installed local=installed(hint.id);
   if(local!=null&&saved==null)meta=new Entry("app",hint.id,local.item.name,local.item.version,local.source,"","",false,Collections.emptyMap());
   SharedPreferences p=AppDataStore.prefs(context,hint.id);if(!p.edit().commit())throw new IOException("无法保存键值存档");
   data.put("prefs.json",MiniJson.stringify(p.getAll()).getBytes(StandardCharsets.UTF_8));
   collectFiles(new File(AppDataStore.dataDir(files,hint.id),"data"),"data",data);
  }else{File f=new File(files,"nes/state/"+hint.romHash+".sav");if(f.isFile())data.put("state.sav",read(f,BackupArchive.MAX_FILE));}
  Entry result=new Entry(hint.kind,hint.id,meta.name,meta.version,meta.source,hint.romHash,meta.coreHash,saved!=null&&saved.pending,data);BackupArchive.validate(result);return result;
 }
 @Override public void apply(Entry e)throws IOException{
  BackupArchive.validate(e);
  if(e.kind.equals("app")){
   Map<String,Object> prefs=BackupArchive.validatePrefs(e.files.get("prefs.json"));
   File data=new File(AppDataStore.dataDir(files,e.id),"data");erase(data);
   for(Map.Entry<String,byte[]> f:e.files.entrySet())if(f.getKey().startsWith("data/"))write(new File(AppDataStore.dataDir(files,e.id),f.getKey()),f.getValue());
   SharedPreferences.Editor edit=AppDataStore.prefs(context,e.id).edit().clear();
   for(Map.Entry<String,Object> p:prefs.entrySet())if(p.getValue() instanceof String)edit.putString(p.getKey(),(String)p.getValue());else edit.putInt(p.getKey(),((Number)p.getValue()).intValue());
   if(!edit.commit())throw new IOException("键值存档写入失败");
  }else{File f=new File(files,"nes/state/"+e.romHash+".sav");byte[] b=e.files.get("state.sav");if(b==null){if(f.exists()&&!f.delete())throw new IOException("无法回退 FC 存档");}else write(f,b);}
  remember(e);
 }
 private File catalog(String kind,String key){return new File(new File(root,"catalog"),kind+"-"+key);}
 private Entry descriptor(String kind,String key)throws IOException{
  File f=catalog(kind,key);if(!f.isFile())return null;
  try{Map<String,Object> m=MiniJson.parseObject(AtomicText.read(f));return new Entry(kind,MiniJson.str(m,"id",""),MiniJson.str(m,"name",""),MiniJson.str(m,"version","0"),MiniJson.str(m,"source",""),kind.equals("nes")?key:"",MiniJson.str(m,"coreHash",""),Boolean.TRUE.equals(m.get("pending")),Collections.emptyMap());}
  catch(MiniJson.ParseException bad){throw new IOException("本机存档目录损坏",bad);}
 }
 public void remember(Entry e)throws IOException{
  Map<String,Object> m=new LinkedHashMap<>();m.put("id",e.id);m.put("name",e.name);m.put("version",e.version);m.put("source",e.source);m.put("coreHash",e.coreHash);m.put("pending",e.pending);
  if(!AtomicText.write(catalog(e.kind,e.kind.equals("app")?e.id:e.romHash),MiniJson.stringify(m)))throw new IOException("无法保存存档目录");
 }
 public void rememberInstalled(String id)throws IOException{synchronized(LOCK){Entry prior=descriptor("app",id);if(prior!=null)return;Installed i=installed(id);if(i!=null)remember(new Entry("app",id,i.item.name,i.item.version,i.source,"","",false,Collections.emptyMap()));}}
 public void beforeLaunch(SourceIndex.Item item)throws IOException{synchronized(LOCK){
  recover();Entry p=descriptor("app",item.id);if(p==null)return;
  Entry current=snapshot(p);boolean hasData=current.files.size()>1||!BackupArchive.validatePrefs(current.files.get("prefs.json")).isEmpty();
  String problem=hasData?problem(p):"";if(!problem.isEmpty())throw new IOException("待恢复存档："+problem);
  if(hasData&&AppUpdatePolicy.compareVersion(item.version,p.version)<0)throw new IOException("此版本无法读取待恢复存档");
  Installed local=installed(item.id);
  remember(new Entry("app",item.id,item.name,item.version,local==null?p.source:local.source,"","",false,Collections.emptyMap()));
 }}
 public void checkNes(File state)throws IOException{recover();if(!state.isFile())return;String n=state.getName();if(!n.matches("[0-9a-f]{40}[.]sav"))return;Entry e=descriptor("nes",n.substring(0,40));if(e!=null&&!e.coreHash.equals(coreHash()))throw new IOException("此存档来自不同模拟器版本");}
 public String coreHash()throws IOException{
  if(cachedCore!=null)return cachedCore;
  File core=new File(context.getApplicationInfo().nativeLibraryDir,"libfceumm_libretro_android.so");
  File bridge=new File(context.getApplicationInfo().nativeLibraryDir,"libwanban_nes.so");
  return cachedCore=BackupArchive.hash((BackupArchive.hash(core,"SHA-256")+BackupArchive.hash(bridge,"SHA-256")).getBytes(StandardCharsets.US_ASCII));
 }
 private static final class Installed{SourceIndex.Item item;String source;}
 private Installed installed(String id)throws IOException{
  if(!BackupArchive.validId(id))return null;File dir=new File(files,"apps/"+id),record=new File(dir,"installed.json");
  if(!record.isFile())return null;AppInstallRecord r=AppInstallRecord.parse(new String(read(record,1024*1024),StandardCharsets.UTF_8));if(r==null)return null;
  File manifest=new File(dir,r.active+"/manifest.json");if(!manifest.isFile())return null;
  try{Installed v=new Installed();v.item=SourceIndex.parsePackageItem(new String(read(manifest,1024*1024),StandardCharsets.UTF_8));v.source=r.sourceId;return v.item==null?null:v;}
  catch(Exception bad){throw new IOException("已安装应用信息无效",bad);}
 }
 @SuppressWarnings("unchecked") private Map<String,String[]> romNames()throws IOException{
  Map<String,String[]> out=new HashMap<>();File record=new File(files,"nes/rom/installed.json");if(!record.isFile())return out;
  try{Object rows=MiniJson.parseObject(AtomicText.read(record)).get("items");if(rows instanceof List)for(Object row:(List<?>)rows)if(row instanceof Map){Map<String,Object> r=(Map<String,Object>)row;String name=MiniJson.str(r,"file","");
   File rom=new File(files,"nes/rom/dl/"+tv.wanban.service.rom.RomStore.safeName(name));if(rom.isFile())out.put(BackupArchive.hash(rom,"SHA-1"),new String[]{MiniJson.str(r,"id",""),MiniJson.str(r,"name","FC 游戏")});
  }}catch(MiniJson.ParseException bad){throw new IOException("ROM 目录无效",bad);}return out;
 }
 private static File[] list(File dir)throws IOException{if(!dir.exists())return new File[0];safe(dir);File[] f=dir.listFiles();if(f==null)throw new IOException("无法读取存档目录");Arrays.sort(f,(a,b)->a.getName().compareTo(b.getName()));return f;}
 private static void collectFiles(File f,String path,Map<String,byte[]> out)throws IOException{if(!f.exists())return;safe(f);if(out.size()>=BackupArchive.MAX_FILES)throw new IOException("存档文件过多");if(f.isFile()){BackupArchive.safePath(path);out.put(path,read(f,1024*1024));}else for(File child:list(f))collectFiles(child,path+"/"+child.getName(),out);}
 private static void safe(File f)throws IOException{if(!f.getAbsoluteFile().equals(f.getCanonicalFile()))throw new IOException("存档路径越界");}
 private static byte[] read(File f,int limit)throws IOException{safe(f);try(InputStream in=new FileInputStream(f)){return BackupArchive.readLimited(in,limit);}}
 private static void write(File f,byte[] b)throws IOException{safe(f);File d=f.getParentFile();if(!d.isDirectory()&&!d.mkdirs())throw new IOException("无法创建数据目录");File tmp=File.createTempFile("save-",".tmp",d);try{try(FileOutputStream out=new FileOutputStream(tmp)){out.write(b);out.getFD().sync();}if(!AtomicText.replace(tmp,f))throw new IOException("无法写入存档");}finally{tmp.delete();}}
 private static void erase(File f)throws IOException{if(!f.exists())return;safe(f);if(f.isDirectory())for(File c:list(f))erase(c);if(!f.delete())throw new IOException("无法替换原存档文件");}
}

