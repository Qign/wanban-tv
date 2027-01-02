package tv.wanban.service.backup;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

public class BackupTransferServerTest {
 @Rule public TemporaryFolder temp=new TemporaryFolder();
 private final AtomicInteger uploads=new AtomicInteger(),downloads=new AtomicInteger();
 private final BackupTransferServer.Listener listener=new BackupTransferServer.Listener(){public void uploaded(BackupArchive a){uploads.incrementAndGet();}public void downloaded(){downloads.incrementAndGet();}};
 private File archive()throws Exception{File f=temp.newFile();new BackupArchive(1,"test",Arrays.asList(BackupArchiveTest.app("tv.wanban.sample","old"))).write(f);return f;}
 private byte[] request(BackupTransferServer server,String method,String path,String headers,byte[] body)throws Exception{
  try(Socket s=new Socket("127.0.0.1",server.port())){s.setSoTimeout(3000);OutputStream out=s.getOutputStream();out.write((method+" "+path+" HTTP/1.1\r\nHost: 127.0.0.1:"+server.port()+"\r\n"+headers+"\r\n").getBytes(StandardCharsets.US_ASCII));if(body!=null)out.write(body);out.flush();s.shutdownOutput();return BackupArchive.readLimited(s.getInputStream(),1024*1024);}
 }
 private String text(byte[] b){return new String(b,StandardCharsets.UTF_8);}
 @Test public void onlyCurrentTokenCanReadPage()throws Exception{try(BackupTransferServer s=new BackupTransferServer(temp.newFolder(),null,listener)){assertTrue(text(request(s,"GET","/old/","",null)).startsWith("HTTP/1.1 403"));assertTrue(text(request(s,"GET",s.path(),"",null)).contains("上传到电视"));}}
 @Test public void uploadValidatedOnceAndOnlyNotifiesPreview()throws Exception{
  byte[] body=Files.readAllBytes(archive().toPath());try(BackupTransferServer s=new BackupTransferServer(temp.newFolder(),null,listener)){
   String h="Content-Type: application/octet-stream\r\nContent-Length: "+body.length+"\r\n";
   assertTrue(text(request(s,"POST",s.path()+"upload",h,body)).startsWith("HTTP/1.1 200"));assertEquals(1,uploads.get());
   assertTrue(text(request(s,"POST",s.path()+"upload",h,body)).startsWith("HTTP/1.1 409"));assertEquals(1,uploads.get());
  }
 }
 @Test public void truncatedAndCorruptUploadsNeverReachPreview()throws Exception{try(BackupTransferServer s=new BackupTransferServer(temp.newFolder(),null,listener)){
  request(s,"POST",s.path()+"upload","Content-Type: application/octet-stream\r\nContent-Length: 1000\r\n",new byte[]{1,2});assertEquals(0,uploads.get());
  assertTrue(text(request(s,"POST",s.path()+"upload","Content-Type: application/octet-stream\r\nContent-Length: 2\r\n",new byte[]{1,2})).startsWith("HTTP/1.1 422"));assertEquals(0,uploads.get());
 }}
 @Test public void crossOriginAndOversizeRequestsRejectedBeforeReadingBody()throws Exception{try(BackupTransferServer s=new BackupTransferServer(temp.newFolder(),null,listener)){
  assertTrue(text(request(s,"POST",s.path()+"upload","Origin: https://example.com\r\n",null)).startsWith("HTTP/1.1 403"));
  assertTrue(text(request(s,"POST",s.path()+"upload","Content-Type: application/octet-stream\r\nContent-Length: 999999999\r\n",null)).startsWith("HTTP/1.1 413"));assertEquals(0,uploads.get());
 }}
 @Test public void exportStreamsExactArchiveAndRejectsUpload()throws Exception{File file=archive();byte[] expected=Files.readAllBytes(file.toPath());try(BackupTransferServer s=new BackupTransferServer(temp.newFolder(),file,listener)){
  byte[] response=request(s,"GET",s.path()+"download","",null);String head=text(response);int at=head.indexOf("\r\n\r\n")+4;assertTrue(head.startsWith("HTTP/1.1 200"));assertArrayEquals(expected,Arrays.copyOfRange(response,at,response.length));
  assertTrue(text(request(s,"POST",s.path()+"upload","Content-Length: 0\r\n",null)).startsWith("HTTP/1.1 404"));
 }}
 @Test public void closingSessionClosesListeningSocket()throws Exception{BackupTransferServer s=new BackupTransferServer(temp.newFolder(),null,listener);int port=s.port();s.close();assertThrows(IOException.class,()->{try(Socket ignored=new Socket("127.0.0.1",port)){} });}
}

