package tv.wanban.service.backup;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;

/** Short-lived LAN transfer. Only the television can authorize a restore. */
public final class BackupTransferServer implements Closeable {
 public interface Listener { void uploaded(BackupArchive archive); void downloaded(); }
 private final ServerSocket server;
 private final ExecutorService clients=new ThreadPoolExecutor(2,2,0L,TimeUnit.SECONDS,new ArrayBlockingQueue<>(2));
 private final Set<Socket> sockets=Collections.newSetFromMap(new ConcurrentHashMap<Socket,Boolean>());
 private final File transferDir,download;
 private final Listener listener;
 private final String token;
 private final long expires=System.nanoTime()+TimeUnit.MINUTES.toNanos(10);
 private volatile boolean closed,received;
 public BackupTransferServer(File root,File download,Listener listener)throws IOException{
  this.download=download;this.listener=listener;transferDir=new File(root,"transfer-"+UUID.randomUUID());
  if(!transferDir.mkdirs())throw new IOException("无法创建传输目录");
  byte[] secret=new byte[24];new SecureRandom().nextBytes(secret);StringBuilder b=new StringBuilder();for(byte v:secret)b.append(String.format(Locale.US,"%02x",v&255));token=b.toString();
  server=new ServerSocket(0);Thread thread=new Thread(this::accept,"backup-transfer");thread.setDaemon(true);thread.start();
 }
 public int port(){return server.getLocalPort();}
 public String path(){return "/"+token+"/";}
 public boolean expired(){return System.nanoTime()>expires;}
 public String url()throws IOException{
  String fallback="";Enumeration<NetworkInterface> networks=NetworkInterface.getNetworkInterfaces();
  while(networks!=null&&networks.hasMoreElements()){
   NetworkInterface n=networks.nextElement();if(!n.isUp()||n.isLoopback())continue;
   Enumeration<InetAddress> addresses=n.getInetAddresses();while(addresses.hasMoreElements()){
    InetAddress a=addresses.nextElement();if(!(a instanceof Inet4Address)||a.isLoopbackAddress()||a.isLinkLocalAddress())continue;
    String name=n.getName();String ip=a.getHostAddress();if(name.startsWith("wlan")||name.startsWith("eth")||name.startsWith("ap"))return "http://"+ip+":"+port()+path();if(a.isSiteLocalAddress())fallback=ip;
   }
  }
  if(fallback.isEmpty())throw new IOException("未找到局域网地址，请连接 Wi-Fi 或有线网络");return "http://"+fallback+":"+port()+path();
 }
 private void accept(){while(!closed)try{
  Socket s=server.accept();s.setSoTimeout(30000);sockets.add(s);
  try{clients.execute(()->serve(s));}catch(RejectedExecutionException full){sockets.remove(s);s.close();}
 }catch(IOException end){if(!closed)close();}}
 private static String line(InputStream in,int limit)throws IOException{
  ByteArrayOutputStream out=new ByteArrayOutputStream();int c;
  while((c=in.read())!=-1){if(c=='\n')return out.toString("US-ASCII").replace("\r","");if(out.size()>=limit)throw new IOException("请求头过长");out.write(c);}throw new EOFException();
 }
 private void serve(Socket socket){
  try(Socket s=socket){
   InputStream in=new BufferedInputStream(s.getInputStream());OutputStream out=s.getOutputStream();
   String[] request=line(in,2048).split(" ");if(request.length!=3){reply(out,400,"请求无效");return;}
   Map<String,String> headers=new HashMap<>();int size=0;String h;
   while(!(h=line(in,4096)).isEmpty()){
    if((size+=h.length())>8192){reply(out,431,"请求头过长");return;}int p=h.indexOf(':');if(p<=0){reply(out,400,"请求无效");return;}
    String key=h.substring(0,p).toLowerCase(Locale.US);if(headers.put(key,h.substring(p+1).trim())!=null){reply(out,400,"重复请求头");return;}
   }
   if(closed||expired()){reply(out,410,"扫码已过期，请在电视重新打开");return;}
   if(!request[1].startsWith(path())){reply(out,403,"请扫描电视当前二维码");return;}
   String origin=headers.get("origin"),host=headers.get("host");
   if(host==null||origin!=null&&!origin.equals("http://"+host)){reply(out,403,"来源无效");return;}
   if(request[0].equals("GET")&&request[1].equals(path())){
    byte[] page=page(download!=null).getBytes(StandardCharsets.UTF_8);head(out,200,"text/html; charset=utf-8",page.length,"");out.write(page);
   }else if(request[0].equals("GET")&&request[1].equals(path()+"download")&&download!=null){
    head(out,200,"application/octet-stream",download.length(),"Content-Disposition: attachment; filename=\"Wanban-save-"+download.lastModified()+".wbsave\"\r\n");
    try(InputStream file=new FileInputStream(download)){byte[] b=new byte[32768];int n;while((n=file.read(b))!=-1)out.write(b,0,n);}out.flush();if(!closed)listener.downloaded();
   }else if(request[0].equals("POST")&&request[1].equals(path()+"upload")&&download==null){
    if(received){reply(out,409,"文件已提交，请在电视上操作");return;}
    if(headers.containsKey("transfer-encoding")||!"application/octet-stream".equals(headers.get("content-type"))){reply(out,415,"请选择玩伴备份文件");return;}
    long length;try{String declared=headers.get("content-length");length=Long.parseLong(declared==null?"-1":declared);}catch(NumberFormatException bad){length=-1;}
    if(length<=0||length>BackupArchive.MAX_BYTES){reply(out,413,"备份文件需小于 64 MiB");return;}
    BackupArchive uploaded;
    synchronized(this){
     if(received||closed||expired()){reply(out,409,"传输已结束");return;}
     File file=new File(transferDir,"upload.wbsave");
     try(FileOutputStream disk=new FileOutputStream(file)){byte[] b=new byte[32768];long left=length;while(left>0){int n=in.read(b,0,(int)Math.min(b.length,left));if(n<0)throw new EOFException();disk.write(b,0,n);left-=n;}disk.getFD().sync();}
     BackupArchive archive;
     try{archive=BackupArchive.read(file);}catch(IOException bad){file.delete();reply(out,422,"备份校验失败，请选择有效的玩伴备份文件");return;}
     file.delete();if(closed||expired()){reply(out,410,"传输已结束，请重新扫码");return;}received=true;uploaded=archive;
    }
    reply(out,200,"上传成功，请在电视上选择游戏并确认恢复");
    out.flush();s.shutdownOutput();
    if(!closed)listener.uploaded(uploaded);
   }else reply(out,404,"页面不存在");
  }catch(IOException|RuntimeException ignored){/* A partial upload never reaches a storage adapter. */}
  finally{sockets.remove(socket);}
 }
 private static void head(OutputStream out,int code,String type,long size,String extra)throws IOException{
  out.write(("HTTP/1.1 "+code+" "+(code==200?"OK":"Error")+"\r\nContent-Type: "+type+"\r\nContent-Length: "+size+"\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n"+extra+"\r\n").getBytes(StandardCharsets.US_ASCII));
 }
 private static void reply(OutputStream out,int code,String message)throws IOException{byte[] b=message.getBytes(StandardCharsets.UTF_8);head(out,code,"text/plain; charset=utf-8",b.length,"");out.write(b);}
 private static String page(boolean export){return "<!doctype html><html lang='zh-CN'><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><title>玩伴存档</title><style>body{font:18px system-ui;background:#18232f;color:#edf3f7;max-width:560px;margin:48px auto;padding:24px}h1{font-size:30px}a,button{display:block;margin:28px 0;padding:18px;background:#c9e2f1;color:#172533;border:0;border-radius:12px;font:inherit;text-align:center;text-decoration:none}input{max-width:100%}p{line-height:1.7}</style><h1>玩伴 · 存档与备份</h1>"+(export?
  "<p>下载后请妥善保存。换电视时，在新电视的存档与备份页选择导入。</p><a href='download' download>下载备份文件</a><p>备份包含已选择游戏的数据，不含游戏安装包、ROM 或网页数据。</p>":
  "<p>选择手机保存的 .wbsave 文件。上传后需要在电视上确认，才会替换存档。</p><input id='file' type='file' accept='.wbsave'><button id='send'>上传到电视</button><p id='status'></p><script>document.getElementById('send').onclick=async function(){let f=document.getElementById('file').files[0],s=document.getElementById('status');if(!f){s.textContent='请先选择备份文件';return}if(f.size>67108864){s.textContent='文件超过 64 MiB';return}this.disabled=true;s.textContent='正在上传，请保持页面打开…';try{let r=await fetch('upload',{method:'POST',headers:{'Content-Type':'application/octet-stream'},body:f});s.textContent=await r.text();if(!r.ok)this.disabled=false}catch(e){s.textContent='连接中断，请检查同一网络后重新上传';this.disabled=false}};</script>")+"<p>手机与电视需连接同一局域网。二维码十分钟有效，关闭电视传输页后失效。</p></html>";}
 @Override public void close(){closed=true;try{server.close();}catch(IOException ignored){}for(Socket s:sockets)try{s.close();}catch(IOException ignored){}clients.shutdownNow();new File(transferDir,"upload.wbsave").delete();transferDir.delete();}
}

