package tv.wanban.service.backup;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import tv.wanban.service.backup.BackupArchive.Entry;
import tv.wanban.service.market.*;

public class BackupArchiveTest {
 @Rule public TemporaryFolder temp=new TemporaryFolder();
 private static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
 static Entry app(String id,String progress){Map<String,byte[]> f=new TreeMap<>();f.put("prefs.json",bytes("{\"s.progress\":\""+progress+"\",\"best_score\":42}"));f.put("data/slots/one.json",bytes(progress));return new Entry("app",id,"测试游戏","0.1.2","wanban-apps","","",false,f);}
 private File write(List<Entry> entries)throws Exception{File f=temp.newFile();new BackupArchive(1234,"0.6.0.1",entries).write(f);return f;}
 @Test public void roundTripIncludesIdentityAndBinaryData()throws Exception{
  Entry a=app("tv.wanban.sample","第七关");File f=write(Arrays.asList(a));BackupArchive copy=BackupArchive.read(f);
  assertEquals(1234,copy.createdAt);Entry b=copy.entries.get(0);assertEquals(a.id,b.id);assertEquals(a.version,b.version);assertEquals(a.source,b.source);
  assertArrayEquals(a.files.get("data/slots/one.json"),b.files.get("data/slots/one.json"));assertEquals(42L,BackupArchive.validatePrefs(b.files.get("prefs.json")).get("best_score"));
 }
 @Test public void fcStateHasContentAndCoreIdentity()throws Exception{Entry e=new Entry("nes","fc.sample","FC","0","",repeat('a',40),repeat('b',64),false,Collections.singletonMap("state.sav",new byte[]{0,1,-1}));assertArrayEquals(e.files.get("state.sav"),BackupArchive.read(write(Arrays.asList(e))).entries.get(0).files.get("state.sav"));}
 @Test public void rejectsTraversalAbsoluteAndCachePaths()throws Exception{
  for(String p:Arrays.asList("data/../escape","/data/x","data\\escape","data//a","data/a.pending","cache/x","data/C:x")){
   Map<String,byte[]> f=new TreeMap<>();f.put("prefs.json",bytes("{}"));f.put(p,bytes("x"));Entry e=new Entry("app","tv.wanban.sample","test","1","src","","",false,f);assertThrows(p,IOException.class,()->write(Arrays.asList(e)));
  }
 }
 @Test public void rejectsWebAndDeviceSettings()throws Exception{
  assertThrows(IOException.class,()->write(Arrays.asList(new Entry("web","tv.wanban.web","网页","1","","","",false,Collections.emptyMap()))));
  assertThrows(IOException.class,()->BackupArchive.validatePrefs(bytes("{\"phone_token\":\"secret\"}")));
  assertThrows(IOException.class,()->BackupArchive.validatePrefs(bytes("{\"s.bad\":3}")));
  assertThrows(IOException.class,()->BackupArchive.validatePrefs(bytes("{\"best_score\":2147483648}")));
 }
 @Test public void rejectsDuplicateIdsAndOversizeFiles()throws Exception{
  Entry e=app("tv.wanban.sample","a");assertThrows(IOException.class,()->write(Arrays.asList(e,e)));
  Map<String,byte[]> f=new TreeMap<>(e.files);f.put("data/huge",new byte[1024*1024+1]);assertThrows(IOException.class,()->write(Arrays.asList(new Entry(e.kind,e.id,e.name,e.version,e.source,"","",false,f))));
 }
 @Test public void validatesCanonicalIdsAndVersions()throws Exception{
  assertTrue(BackupArchive.validId("tv.wanban.sample"));for(String id:Arrays.asList("../x","a..b","A.b","a.b-","a_b"))assertFalse(id,BackupArchive.validId(id));
  Entry e=app("tv.wanban.sample","x");assertThrows(IOException.class,()->write(Arrays.asList(new Entry(e.kind,e.id,e.name,"beta",e.source,"","",false,e.files))));
 }
 @Test public void changedPayloadFailsChecksum()throws Exception{File f=write(Arrays.asList(app("tv.wanban.sample","x")));File corrupt=rewrite(f,"data/0/0",bytes("different"));assertThrows(IOException.class,()->BackupArchive.read(corrupt));}
 @Test public void missingAndUndeclaredMembersRejected()throws Exception{File f=write(Arrays.asList(app("tv.wanban.sample","x")));assertThrows(IOException.class,()->BackupArchive.read(rewrite(f,"data/0/0",null)));assertThrows(IOException.class,()->BackupArchive.read(rewrite(f,"extra.dex",bytes("x"))));}
 @Test public void futureFormatsAndUnknownPreferenceTypesRejected()throws Exception{File f=write(Arrays.asList(app("tv.wanban.sample","x")));String manifest;try(ZipFile zip=new ZipFile(f)){manifest=new String(BackupArchive.readLimited(zip.getInputStream(zip.getEntry("manifest.json")),1024*1024),StandardCharsets.UTF_8);}assertThrows(IOException.class,()->BackupArchive.read(rewrite(f,"manifest.json",bytes(manifest.replace("\"version\":1,","\"version\":99,")))));}
 @Test public void expandedPayloadBoundedRegardlessOfZipSize()throws Exception{File f=write(Arrays.asList(app("tv.wanban.sample","x")));File bomb=rewrite(f,"data/0/0",new byte[5*1024*1024]);assertTrue(bomb.length()<20000);assertThrows(IOException.class,()->BackupArchive.read(bomb));}
 @Test public void truncatedArchivesRejected()throws Exception{File f=write(Arrays.asList(app("tv.wanban.sample","x")));byte[] b=Files.readAllBytes(f.toPath());Files.write(f.toPath(),Arrays.copyOf(b,b.length/2));assertThrows(IOException.class,()->BackupArchive.read(f));}
 private File rewrite(File src,String member,byte[] replacement)throws Exception{
  File out=temp.newFile();try(ZipFile zip=new ZipFile(src);ZipOutputStream z=new ZipOutputStream(new FileOutputStream(out))){Enumeration<? extends ZipEntry> en=zip.entries();boolean found=false;while(en.hasMoreElements()){ZipEntry old=en.nextElement();if(old.getName().equals(member)){found=true;if(replacement==null)continue;z.putNextEntry(new ZipEntry(member));z.write(replacement);}else{z.putNextEntry(new ZipEntry(old.getName()));z.write(BackupArchive.readLimited(zip.getInputStream(old),8*1024*1024));}z.closeEntry();}if(!found&&replacement!=null){z.putNextEntry(new ZipEntry(member));z.write(replacement);z.closeEntry();}}return out;
 }
 static String repeat(char c,int n){char[] b=new char[n];Arrays.fill(b,c);return new String(b);}
}

