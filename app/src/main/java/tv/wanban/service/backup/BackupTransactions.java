package tv.wanban.service.backup;
import java.io.*;
import java.util.*;
import tv.wanban.service.market.AtomicText;

/** Durable before-image journal. Recovery is idempotent and must precede game startup. */
public final class BackupTransactions {
 public interface Storage { BackupArchive.Entry snapshot(BackupArchive.Entry hint)throws IOException; void apply(BackupArchive.Entry entry)throws IOException; }
 private final File root,active,last;
 private final Storage storage;
 public BackupTransactions(File root,Storage storage){this.root=root;this.storage=storage;active=new File(root,"active");last=new File(root,"last-undo");}
 private String read(File f)throws IOException{return f.isFile()?AtomicText.read(f).trim():"";}
 private File record(String name)throws IOException{if(!name.matches("restore-[a-zA-Z0-9-]+"))throw new IOException("恢复日志无效");return new File(root,name+".wbsave");}
 public synchronized boolean recover()throws IOException{
  String name=read(active);if(name.isEmpty())return false;
  for(BackupArchive.Entry e:BackupArchive.read(record(name)).entries)storage.apply(e);
  if(!AtomicText.write(active,""))throw new IOException("无法提交存档回退，请重新启动");return true;
 }
 public synchronized boolean hasUndo(){try{return !read(last).isEmpty()&&record(read(last)).isFile();}catch(IOException bad){return false;}}
 public synchronized BackupArchive undoPreview()throws IOException{return BackupArchive.read(record(read(last)));}
 public synchronized void restore(List<BackupArchive.Entry> target,String host)throws IOException{
  if(target.isEmpty())throw new IOException("请先选择存档");recover();
  List<BackupArchive.Entry> before=new ArrayList<>();Set<String> keys=new HashSet<>();long size=0;
  for(BackupArchive.Entry e:target){BackupArchive.validate(e);if(!keys.add(e.key()))throw new IOException("重复存档");before.add(storage.snapshot(e));size+=e.bytes();}
  if(!root.isDirectory()&&!root.mkdirs())throw new IOException("无法创建恢复目录");
  if(root.getUsableSpace()<size*2+8L*1024*1024)throw new IOException("剩余空间不足，请先清理缓存");
  String name="restore-"+UUID.randomUUID();File image=record(name);
  new BackupArchive(System.currentTimeMillis(),host,before).write(image);
  BackupArchive.read(image); // Never begin a destructive write without a readable before-image.
  if(!AtomicText.write(active,name))throw new IOException("无法写入恢复保护日志");
  try{
   for(BackupArchive.Entry e:target)storage.apply(e);
   if(!AtomicText.write(last,name)||!AtomicText.write(active,""))throw new IOException("无法提交恢复记录");
  }catch(IOException|RuntimeException failure){
   try{recover();}catch(IOException recovery){failure.addSuppressed(recovery);throw new IOException("恢复中断，原档受保护；请重启玩伴以回退",failure);}
   throw new IOException("恢复失败，已还原操作前存档",failure);
  }
  File[] history=root.listFiles((d,n)->n.startsWith("restore-")&&n.endsWith(".wbsave"));
  if(history!=null){Arrays.sort(history,(a,b)->Long.compare(b.lastModified(),a.lastModified()));for(int i=3;i<history.length;i++)if(!history[i].equals(image))history[i].delete();}
 }
}

