package tv.wanban.service.backup;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import tv.wanban.service.market.MiniJson;

/** Data-only portable ZIP. Member names never become destination paths. */
public final class BackupArchive {
 public static final long MAX_BYTES=64L*1024*1024;
 public static final int MAX_FILE=4*1024*1024, MAX_FILES=4096, MAX_ITEMS=256;
 public final long createdAt;
 public final String hostVersion;
 public final List<Entry> entries;
 public static final class Entry {
  public final String kind,id,name,version,source,romHash,coreHash;
  public final Map<String,byte[]> files;
  public final boolean pending;
  public Entry(String kind,String id,String name,String version,String source,String romHash,String coreHash,boolean pending,Map<String,byte[]> files){
   this.kind=kind;this.id=id;this.name=name;this.version=version;this.source=source;
   this.romHash=romHash;this.coreHash=coreHash;this.pending=pending;this.files=Collections.unmodifiableMap(new TreeMap<>(files));
  }
  public String key(){return kind+":"+(kind.equals("nes")?romHash:id);}
  public long bytes(){long n=0;for(byte[] b:files.values())n+=b.length;return n;}
  public Entry withPending(boolean p){return new Entry(kind,id,name,version,source,romHash,coreHash,p,files);}
 }
 public BackupArchive(long at,String host,List<Entry> entries){createdAt=at;hostVersion=host;this.entries=Collections.unmodifiableList(new ArrayList<>(entries));}
 public void write(File target)throws IOException{
  if(entries.size()>MAX_ITEMS)throw new IOException("备份游戏过多");
  List<Object> rows=new ArrayList<>();Set<String> keys=new HashSet<>();long total=0;int count=1;
  for(int i=0;i<entries.size();i++){
   Entry e=entries.get(i);validate(e);if(!keys.add(e.key()))throw new IOException("重复存档");
   Map<String,Object> row=new LinkedHashMap<>();
   row.put("kind",e.kind);row.put("id",e.id);row.put("name",e.name);row.put("version",e.version);row.put("source",e.source);
   row.put("romHash",e.romHash);row.put("coreHash",e.coreHash);row.put("pending",e.pending);
   List<Object> members=new ArrayList<>();
   for(Map.Entry<String,byte[]> f:e.files.entrySet()){
    byte[] b=f.getValue();total+=b.length;
    if(b.length>MAX_FILE||total>MAX_BYTES||++count>MAX_FILES)throw new IOException("备份容量超限");
    Map<String,Object> m=new LinkedHashMap<>();m.put("path",f.getKey());m.put("member",member(i,members.size()));
    m.put("size",b.length);m.put("sha256",hash(b));members.add(m);
   }
   row.put("files",members);rows.add(row);
  }
  Map<String,Object> root=new LinkedHashMap<>();root.put("format","wanban-save");root.put("version",1);
  root.put("createdAt",createdAt);root.put("hostVersion",hostVersion);root.put("entries",rows);
  byte[] manifest=MiniJson.stringify(root).getBytes(StandardCharsets.UTF_8);
  if(manifest.length>1024*1024)throw new IOException("备份目录过大");
  File parent=target.getParentFile();if(!parent.isDirectory()&&!parent.mkdirs())throw new IOException("无法创建备份目录");
  try(FileOutputStream disk=new FileOutputStream(target);ZipOutputStream zip=new ZipOutputStream(disk)){
   put(zip,"manifest.json",manifest);
   for(int i=0;i<entries.size();i++){int j=0;for(byte[] b:entries.get(i).files.values())put(zip,member(i,j++),b);}
   zip.finish();zip.flush();disk.getFD().sync();
  }
  if(target.length()>MAX_BYTES)throw new IOException("备份文件超过 64 MiB");
 }
 private static String member(int i,int j){return "data/"+i+"/"+j;}
 private static void put(ZipOutputStream z,String p,byte[] b)throws IOException{z.putNextEntry(new ZipEntry(p));z.write(b);z.closeEntry();}
 @SuppressWarnings("unchecked") public static BackupArchive read(File file)throws IOException{
  if(!file.isFile()||file.length()>MAX_BYTES)throw new IOException("备份不存在或超过 64 MiB");
  try(ZipFile zip=new ZipFile(file)){
   Set<String> actual=new HashSet<>();Enumeration<? extends ZipEntry> all=zip.entries();
   while(all.hasMoreElements()){
    ZipEntry z=all.nextElement();String n=z.getName();
    if(z.isDirectory()||!actual.add(n)||actual.size()>MAX_FILES||!(n.equals("manifest.json")||n.matches("data/[0-9]+/[0-9]+")))throw new IOException("备份目录无效");
   }
   Map<String,Object> root=MiniJson.parseObject(new String(readMember(zip,"manifest.json",1024*1024),StandardCharsets.UTF_8));
   if(!"wanban-save".equals(root.get("format"))||!Long.valueOf(1).equals(root.get("version")))throw new IOException("不支持的备份格式，请升级玩伴");
   Object list=root.get("entries");if(!(list instanceof List)||((List<?>)list).size()>MAX_ITEMS)throw new IOException("备份条目无效");
   List<Entry> result=new ArrayList<>();Set<String> keys=new HashSet<>(),used=new HashSet<>();used.add("manifest.json");long total=0;
   for(Object v:(List<?>)list){
    if(!(v instanceof Map))throw new IOException("备份条目无效");Map<String,Object> row=(Map<String,Object>)v;
    Map<String,byte[]> files=new TreeMap<>();Object members=row.get("files");if(!(members instanceof List))throw new IOException("文件列表无效");
    for(Object obj:(List<?>)members){
     if(!(obj instanceof Map))throw new IOException("存档文件无效");Map<String,Object> m=(Map<String,Object>)obj;
     String p=str(m,"path"),n=str(m,"member");long size=MiniJson.number(m,"size",-1);
     if(size<0||size>MAX_FILE||(total+=size)>MAX_BYTES||!used.add(n)||!actual.contains(n)||files.containsKey(p))throw new IOException("存档大小或文件名无效");
     byte[] b=readMember(zip,n,(int)size);if(b.length!=size||!hash(b).equals(str(m,"sha256")))throw new IOException("备份校验失败，文件可能已损坏");files.put(p,b);
    }
    Entry e=new Entry(str(row,"kind"),str(row,"id"),str(row,"name"),str(row,"version"),str(row,"source"),str(row,"romHash"),str(row,"coreHash"),Boolean.TRUE.equals(row.get("pending")),files);
    validate(e);if(!keys.add(e.key()))throw new IOException("重复游戏存档");result.add(e);
   }
   if(!used.equals(actual))throw new IOException("备份含未声明文件");
   return new BackupArchive(MiniJson.number(root,"createdAt",0),str(root,"hostVersion"),result);
  }catch(MiniJson.ParseException|IllegalArgumentException bad){throw new IOException("备份格式无效",bad);}
 }
 private static String str(Map<String,Object> m,String k)throws IOException{Object v=m.get(k);if(!(v instanceof String)||((String)v).length()>1024)throw new IOException("备份字段无效："+k);return (String)v;}
 public static void validate(Entry e)throws IOException{
  if(e.name.length()>160||e.source.length()>128||e.id.length()>64)throw new IOException("存档标识过长");
  if(e.kind.equals("app")){
   if(!validId(e.id)||!e.version.matches("[0-9]+([.][0-9]+){0,3}")||e.version.length()>40)throw new IOException("小应用标识或版本无效");
  }else if(e.kind.equals("nes")){
   if(!e.romHash.matches("[0-9a-f]{40}")||!e.coreHash.matches("[0-9a-f]{64}"))throw new IOException("FC 存档标识无效");
  }else throw new IOException("不支持的存档类型");
  long size=0;
  for(Map.Entry<String,byte[]> f:e.files.entrySet()){
   String p=f.getKey();safePath(p);
   if(e.kind.equals("nes")){if(!p.equals("state.sav"))throw new IOException("FC 存档文件无效");}
   else if(p.equals("prefs.json"))validatePrefs(f.getValue());
   else{if(!p.startsWith("data/")||f.getValue().length>1024*1024)throw new IOException("小应用数据文件无效");size+=f.getValue().length;}
  }
  if(size>16L*1024*1024||e.kind.equals("app")&&!e.files.containsKey("prefs.json"))throw new IOException("小应用数据容量或键值存档无效");
 }
 public static boolean validId(String id){return id!=null&&id.length()<=64&&id.matches("[a-z][a-z0-9-]*([.][a-z0-9][a-z0-9-]*)+")&&!id.endsWith("-");}
 public static void safePath(String p)throws IOException{
  if(p==null||p.isEmpty()||p.length()>245||p.startsWith("/")||p.contains("\\")||p.contains(":")||p.indexOf(0)>=0)throw new IOException("存档路径无效");
  for(String part:p.split("/",-1))if(part.isEmpty()||part.equals(".")||part.equals("..")||part.endsWith(".pending"))throw new IOException("存档路径无效");
 }
 public static Map<String,Object> validatePrefs(byte[] b)throws IOException{
  if(b.length>1024*1024)throw new IOException("键值存档过大");
  try{Map<String,Object> m=MiniJson.parseObject(new String(b,StandardCharsets.UTF_8));
   for(Map.Entry<String,Object> p:m.entrySet()){
    if(p.getKey().equals("best_score")){if(!(p.getValue() instanceof Long)||((Long)p.getValue())<Integer.MIN_VALUE||((Long)p.getValue())>Integer.MAX_VALUE)throw new IOException("最高分无效");}
    else if(!p.getKey().startsWith("s.")||!(p.getValue() instanceof String))throw new IOException("键值存档类型无效");
   }return m;
  }catch(MiniJson.ParseException bad){throw new IOException("键值存档无效",bad);}
 }
 private static byte[] readMember(ZipFile zip,String name,int max)throws IOException{ZipEntry z=zip.getEntry(name);if(z==null)throw new IOException("备份缺少文件");try(InputStream in=zip.getInputStream(z)){return readLimited(in,max);}}
 public static byte[] readLimited(InputStream in,int max)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[16384];int n;while((n=in.read(b))!=-1){if(out.size()+n>max)throw new IOException("存档数据超过限制");out.write(b,0,n);}return out.toByteArray();}
 public static String hash(byte[] b)throws IOException{try{return hex(MessageDigest.getInstance("SHA-256").digest(b));}catch(Exception bad){throw new IOException(bad);}}
 public static String hash(File f,String algorithm)throws IOException{try(InputStream in=new FileInputStream(f)){MessageDigest d=MessageDigest.getInstance(algorithm);byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1)d.update(b,0,n);return hex(d.digest());}catch(java.security.NoSuchAlgorithmException bad){throw new IOException(bad);}}
 private static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte v:b)s.append(String.format(Locale.US,"%02x",v&255));return s.toString();}
}

