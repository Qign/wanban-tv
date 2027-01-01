package tv.wanban.service.rom;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import tv.wanban.service.market.ContentTasks;
import static org.junit.Assert.*;

/** Local byte fixtures exercise the real downloader without any market content. */
public class RomDownloadTaskTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private static String hash(byte[] bytes) throws Exception {
        StringBuilder out=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))out.append(String.format("%02x",b&255));
        return out.toString();
    }
    private static final class Watch implements RomDownloader.Watch {
        final CountDownLatch done=new CountDownLatch(1);final RomDownloader downloader;final String id;
        volatile String error="";
        Watch(RomDownloader downloader,String id){this.downloader=downloader;this.id=id;}
        public void changed(){if(!downloader.isRunning(id))done.countDown();}
        public void failed(String id,String error){this.error=error;}
    }
    private static final class ByteServer implements AutoCloseable {
        final ServerSocket server;final Thread thread;volatile IOException failure;
        ByteServer(byte[] good,byte[] bad) throws IOException {
            server=new ServerSocket(0,4,InetAddress.getByName("127.0.0.1"));
            thread=new Thread(()->{
                while(!server.isClosed())try(Socket socket=server.accept()) {
                    socket.setSoTimeout(5000);
                    BufferedReader in=new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.US_ASCII));
                    String request=in.readLine(),line;
                    while((line=in.readLine())!=null&&!line.isEmpty()){}
                    byte[] bytes=request!=null&&request.contains(" /good ")?good:bad;
                    OutputStream out=socket.getOutputStream();
                    out.write(("HTTP/1.1 200 OK\r\nContent-Length: "+bytes.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    out.write(bytes);out.flush();
                }catch(IOException error){if(!server.isClosed())failure=error;break;}
            },"rom-fixture-server");thread.setDaemon(true);thread.start();
        }
        String base(){return "http://127.0.0.1:"+server.getLocalPort();}
        public void close() throws Exception {server.close();thread.join(1000);}
    }
    private void download(boolean fallback) throws Exception {
        byte[] old=new byte[4096],good=new byte[4096],bad=new byte[4096];Arrays.fill(old,(byte)1);Arrays.fill(good,(byte)2);Arrays.fill(bad,(byte)3);
        File target=temp.newFile();Files.write(target.toPath(),old);
        String id="fixture."+UUID.randomUUID();RomDownloader downloader=new RomDownloader();Watch watch=new Watch(downloader,id);
        try (ByteServer server=new ByteServer(good,bad)) {
            assertTrue(ContentTasks.shared.acquire(id,"fixture","2"));
            String base=server.base();
            downloader.start(id,base+"/bad",fallback?base+"/good":"",target,good.length,hash(good),watch);
            assertTrue("download timed out",watch.done.await(10,TimeUnit.SECONDS));
            assertArrayEquals(fallback?good:old,Files.readAllBytes(target.toPath()));assertFalse(RomStore.part(target).exists());
            ContentTasks.Snapshot task=ContentTasks.shared.get(id);
            assertEquals(fallback?ContentTasks.READY:ContentTasks.FAILED,task.phase);assertFalse(task.active());
            assertNull(server.failure);
        } finally {ContentTasks.shared.forget(id);}
    }
    @Test public void rejectedUpdateRetainsOldFileAndPublishesRetryableFailure() throws Exception {download(false);}
    @Test public void checksumFailureCanFallBackAndAtomicallyReplaceOldFile() throws Exception {download(true);}
}
