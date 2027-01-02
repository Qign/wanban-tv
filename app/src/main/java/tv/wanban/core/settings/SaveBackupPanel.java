package tv.wanban.core.settings;
import android.graphics.Canvas;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import tv.wanban.arcade.BuildConfig;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.ui.CompanionSurface;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.service.backup.*;
import tv.wanban.service.backup.BackupArchive.Entry;
import tv.wanban.service.pad.QrCode;

/** TV owns selection and confirmation; phone only transfers one opaque file. */
final class SaveBackupPanel {
 private static final int CLOSED=0,HOME=1,EXPORT=2,IMPORT=3,DELETE=4,CONFIRM=5,QR=6;
 private final ArcadeView view;
 private final BackupManager manager;
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private int mode,focus,previous,generation;
 private boolean busy,paused;
 private String status="",url="";
 private QrCode qr;
 private BackupTransferServer transfer;
 private BackupArchive archive;
 private final Set<Integer> chosen=new HashSet<>();
 private final List<String> descriptions=new ArrayList<>(),problems=new ArrayList<>();
 private boolean undo;
 private String onlyId;
 SaveBackupPanel(ArcadeView view){this.view=view;manager=new BackupManager(view.getContext());}
 boolean open(){return mode!=CLOSED;}
 boolean busy(){return busy;}
 void show(){show(null);}
 void show(String id){paused=false;onlyId=id;mode=HOME;focus=0;status=id==null?"游戏进度与最高分 · 网页数据不备份":"仅管理当前游戏 · 导入时按游戏匹配";view.invalidate();}
 private boolean matches(Entry e){return onlyId==null||onlyId.equals(e.id);}
 void close(){if(busy)return;stopTransfer();generation++;mode=CLOSED;archive=null;chosen.clear();}
 private void stopTransfer(){if(transfer!=null){transfer.close();transfer=null;}qr=null;url="";}
 void pause(){paused=true;stopTransfer();if(mode==QR){mode=HOME;focus=0;status="传输已关闭，重新选择导出或导入可再扫码";}view.invalidate();}
 boolean back(){if(!open())return false;if(busy){view.showToast("正在处理存档，请稍候");return true;}
  stopTransfer();generation++;if(mode==HOME)close();else{mode=HOME;focus=0;archive=null;status="";}view.invalidate();return true;}
 int count(){if(busy||mode==QR)return 1;if(mode==HOME)return 5;if(mode==CONFIRM)return 2+(undo?archive.entries.size():selected().size());return 3+(archive==null?0:archive.entries.size());}
 int focus(){return Math.min(focus,count()-1);}
 boolean focus(int index){if(index<0||index>=count())return false;focus=index;view.invalidate();return true;}
 boolean move(int dx,int dy){return focus(Math.max(0,Math.min(count()-1,focus()+(dy!=0?dy:dx))));}
 private interface Work<T>{T run()throws Exception;}
 private interface Done<T>{void run(T result)throws Exception;}
 private <T> void task(String message,Work<T> work,Done<T> done){
  busy=true;status=message;focus=0;int ticket=++generation;view.invalidate();
  worker.execute(()->{try{T value=work.run();view.post(()->{if(ticket!=generation)return;busy=false;try{done.run(value);}catch(Exception bad){status=error(bad);}view.invalidate();});}
   catch(Exception bad){view.post(()->{if(ticket!=generation)return;busy=false;status=error(bad);view.invalidate();});}});
 }
 private static String error(Exception bad){String m=bad.getMessage();return m==null?"存档操作失败，请重试":m;}
 private void load(int next){stopTransfer();undo=false;task("正在读取存档…",manager::collect,a->{archive=a;prepare(next);});}
 private void prepare(int next)throws IOException{
  if(onlyId!=null){List<Entry> entries=new ArrayList<>();for(Entry e:archive.entries)if(matches(e))entries.add(e);archive=new BackupArchive(archive.createdAt,archive.hostVersion,entries);}
  descriptions.clear();problems.clear();chosen.clear();mode=next;focus=0;
  for(int i=0;i<archive.entries.size();i++){
   Entry e=archive.entries.get(i);String p=next==IMPORT?manager.problem(e):"";problems.add(p);
   descriptions.add(next==IMPORT?manager.status(e):e.kind.equals("nes")?"FC 即时存档":e.pending?"未安装 · 待恢复存档":"小应用 v"+e.version);
   if(p.isEmpty())chosen.add(i);
  }
  status=archive.entries.isEmpty()?(next==IMPORT?"备份中没有匹配的游戏存档":"暂无可备份的游戏存档"):next==DELETE?"删除前会保留原档，可撤回上次操作":"已默认选择全部可用存档，可逐项调整";
 }
 private List<Entry> selected(){List<Entry> out=new ArrayList<>();if(archive!=null)for(int i=0;i<archive.entries.size();i++)if(chosen.contains(i))out.add(archive.entries.get(i));return out;}
 boolean activate(int index){
  if(index==CompanionSurface.BACK)return back();
  if(!focus(index))return false;if(busy)return true;paused=false;
  if(mode==HOME){
   if(index==0)load(EXPORT);
   else if(index==1)startTransfer(null);
   else if(index==2){if(!manager.hasUndo()){status="还没有可撤回的恢复或删除操作";view.invalidate();}else task("正在读取原档…",manager::undoPreview,a->{archive=a;undo=true;previous=HOME;mode=CONFIRM;focus=0;status="撤回会恢复下面这些游戏在上次操作前的数据";});}
   else if(index==3)load(DELETE);else close();
  }else if(mode==QR){back();}
  else if(mode==CONFIRM){
   if(index==0){if(undo){mode=HOME;undo=false;}else mode=previous;focus=0;status="";}
   else if(index==1)perform();
  }else if(index==0){boolean all=chosen.size()==eligible();chosen.clear();if(!all)for(int i=0;i<problems.size();i++)if(problems.get(i).isEmpty())chosen.add(i);}
  else if(index==2)back();
  else if(index==1){if(chosen.isEmpty())status="请至少选择一个游戏";
   else if(mode==EXPORT)export();else{previous=mode;mode=CONFIRM;focus=0;status=previous==DELETE?"确认删除所选游戏的本机存档？可撤回本次操作":"确认恢复所选游戏？同游戏的本机进度将整体替换，操作后可以撤回";}}
  else{int n=index-3;if(problems.get(n).isEmpty()){if(!chosen.add(n))chosen.remove(n);}else status=problems.get(n);}
  view.invalidate();return true;
 }
 private int eligible(){int n=0;for(String p:problems)if(p.isEmpty())n++;return n;}
 private void export(){List<Entry> entries=selected();task("正在生成备份文件…",()->{
  File dir=new File(manager.root(),"exports");File f=new File(dir,"save-"+UUID.randomUUID()+".wbsave");
  new BackupArchive(System.currentTimeMillis(),BuildConfig.VERSION_NAME,entries).write(f);BackupArchive.read(f);
  File[] old=dir.listFiles((d,n)->n.startsWith("save-")&&n.endsWith(".wbsave"));if(old!=null){Arrays.sort(old,(a,b)->Long.compare(b.lastModified(),a.lastModified()));for(int i=3;i<old.length;i++)if(!old[i].equals(f))old[i].delete();}return f;
 },this::startTransfer);}
 private void perform(){
  List<Entry> target=undo?archive.entries:selected();boolean deleting=!undo&&previous==DELETE;boolean reverting=undo;
  task("正在写入存档，请稍候…",()->{
   if(reverting)manager.undo();else if(deleting){List<Entry> empty=new ArrayList<>();for(Entry e:target){Map<String,byte[]> f=new TreeMap<>();if(e.kind.equals("app"))f.put("prefs.json","{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));empty.add(new Entry(e.kind,e.id,e.name,e.version,e.source,e.romHash,e.coreHash,false,f));}manager.clear(empty);}
   else manager.restore(target);return true;
  },ok->{view.settingsBackupChanged();archive=null;chosen.clear();mode=HOME;focus=0;undo=false;status=reverting?"已撤回上次操作":deleting?"已删除所选存档，可撤回上次操作":"已恢复所选存档；未安装游戏的数据已保留待恢复";});
 }
 private void startTransfer(File file){
  stopTransfer();int ticket=generation+1;task("正在准备扫码…",()->{
   BackupTransferServer server=new BackupTransferServer(manager.root(),file,new BackupTransferServer.Listener(){
    public void uploaded(BackupArchive a){view.post(()->{if(ticket!=generation||mode!=QR||transfer==null)return;stopTransfer();archive=a;try{prepare(IMPORT);}catch(IOException bad){mode=HOME;status=error(bad);}view.invalidate();});}
    public void downloaded(){view.post(()->{if(ticket==generation&&mode==QR){status="传输已完成，请在手机文件管理中确认已保存";view.invalidate();}});}
   });
   try{String address=server.url();QrCode code=QrCode.encode(address);return new Object[]{server,address,code};}catch(Exception bad){server.close();throw bad;}
  },result->{if(paused){((BackupTransferServer)result[0]).close();mode=HOME;status="传输已关闭，请重新扫码";return;}transfer=(BackupTransferServer)result[0];url=(String)result[1];qr=(QrCode)result[2];mode=QR;focus=0;status=file==null?"手机选择备份文件并上传，随后在电视确认恢复":"手机扫码后点击下载，保存 .wbsave 备份文件";});
 }
 void draw(Canvas c,CompanionSurface ui,float w,float h,boolean tv,boolean showFocus){
  if(mode==QR&&transfer!=null&&transfer.expired()){stopTransfer();mode=HOME;focus=0;status="二维码已过期，请重新打开传输";}
  ui.begin("save-backup-"+mode,w,h,tv,mode==QR);
  String title="存档与备份",sub=status;
  if(busy)ui.row(0,"正在处理，请稍候",status);
  else if(mode==HOME){
   ui.row(0,"导出备份","选择游戏 · 手机扫码保存");ui.row(1,"导入备份","手机扫码上传 · 电视确认恢复");
   ui.row(2,"撤回上次操作",manager.hasUndo()?"恢复操作前的存档":"暂无记录");ui.row(3,"管理本机存档","卸载后保留的存档也在这里");ui.row(4,"返回设置","");
  }else if(mode==QR){ui.row(0,"关闭传输","二维码立即失效");}
  else if(mode==CONFIRM){
   title=undo?"撤回上次操作":previous==DELETE?"删除存档确认":"恢复存档确认";
   ui.row(0,"取消","");ui.row(1,undo?"确认撤回":previous==DELETE?"确认删除":"确认恢复","");
   int i=2;for(Entry e:undo?archive.entries:selected())ui.row(i++,e.name,e.kind.equals("nes")?"FC 即时存档":"进度 · 最高分 · 持久数据");
  }else{
   title=mode==EXPORT?"选择备份的游戏":mode==DELETE?"管理本机存档":"选择恢复的游戏";
   String at=new SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.CHINA).format(new Date(archive.createdAt));
   sub=(mode==IMPORT?"备份时间 "+at+" · ":"")+"已选 "+chosen.size()+" / "+archive.entries.size()+" · "+status;
   ui.row(0,chosen.size()==eligible()?"取消全选":"全选可用存档","");
   ui.row(1,mode==EXPORT?"生成备份并扫码下载":mode==DELETE?"删除所选存档":"预览恢复",chosen.size()+" 个游戏");ui.row(2,"返回","");
   for(int i=0;i<archive.entries.size();i++){Entry e=archive.entries.get(i);ui.row(i+3,(chosen.contains(i)?"☑ ":"☐ ")+e.name,descriptions.get(i),format(e.bytes()),true,chosen.contains(i));}
  }
  ui.draw(c,title,sub,focus(),showFocus);
  if(mode==QR){float size=Math.min(ui.layout.leftWidth,Math.min(ui.layout.bottom-ui.layout.top,tv?260:190));ui.qr(c,qr,"正在准备…",ui.layout.margin,ui.layout.top,size);ui.text(c,url,ui.layout.margin,ui.layout.top+size+36,tv?16:13,UiTokens.Colors.TEXT_SECONDARY,ui.layout.leftWidth,false);}
 }
 private static String format(long n){return n<1024?n+" B":n<1024*1024?(n/1024)+" KiB":String.format(Locale.US,"%.1f MiB",n/1048576d);}
}

