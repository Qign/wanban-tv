package tv.wanban.service.apps;

import java.io.File;
import java.io.RandomAccessFile;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import tv.wanban.sdk.*;
import static org.junit.Assert.*;

/** Actual disk and loopback HTTP; callbacks are explicitly drained on the test/main thread. */
public class AppServicesTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private final LinkedBlockingQueue<Runnable> main = new LinkedBlockingQueue<>();
    private final AppSession session = new AppSession(main::add, error -> { throw new AssertionError(error); });
    @After public void close() { session.close(); }
    private static final class Result<T> { T value; String error; boolean called; }
    private <T> Result<T> await(Function<AppCallback<T>, AppTask> operation) throws Exception {
        Result<T> result = new Result<>();
        Thread owner = Thread.currentThread();
        operation.apply((value, error) -> {
            assertSame(owner, Thread.currentThread());
            result.value = value; result.error = error; result.called = true;
        });
        Runnable delivery = main.poll(5, TimeUnit.SECONDS);
        assertNotNull("worker completion", delivery);
        delivery.run(); assertTrue(result.called); return result;
    }

    @Test public void updatesPreserveDataAndCacheClearDoesNotTouchOtherApps() throws Exception {
        File root = temp.newFolder("appdata");
        AppFiles a = new AppFileStore(new File(root,"tv.wanban.a"),session);
        AppFiles b = new AppFileStore(new File(root,"tv.wanban.b"),session);
        assertNull(this.<Boolean>await(cb -> a.write(AppFiles.DATA,"settings.json",new byte[]{1},cb)).error);
        assertNull(this.<Boolean>await(cb -> a.write(AppFiles.DATA,"settings.json",new byte[]{2,3},cb)).error);
        this.<Boolean>await(cb -> a.write(AppFiles.CACHE,"nested/art",new byte[]{4},cb));
        this.<Boolean>await(cb -> b.write(AppFiles.CACHE,"nested/art",new byte[]{9},cb));
        AppFiles upgraded = new AppFileStore(new File(root,"tv.wanban.a"),session);
        assertArrayEquals(new byte[]{2,3},this.<byte[]>await(cb -> upgraded.read(AppFiles.DATA,"settings.json",cb)).value);
        this.<Boolean>await(upgraded::clearCache);
        assertEquals("NOT_FOUND",this.<byte[]>await(cb -> a.read(AppFiles.CACHE,"nested/art",cb)).error);
        assertArrayEquals(new byte[]{9},this.<byte[]>await(cb -> b.read(AppFiles.CACHE,"nested/art",cb)).value);
        assertEquals(Long.valueOf(2),this.<Long>await(cb -> a.size(AppFiles.DATA,cb)).value);
    }
    @Test public void invalidPathsSizesAndQuotaAreReportedWithoutReplacingGoodFiles() throws Exception {
        File root = temp.newFolder("one");
        AppFiles files = new AppFileStore(root,session);
        for(String path:new String[]{"../other", "/root", "a/../../b", "C:/root", "a\\b", "a//b", "x.pending"})
            assertEquals(path,"INVALID_PATH",this.<Boolean>await(cb -> files.write(AppFiles.DATA,path,new byte[]{1},cb)).error);
        assertEquals("INVALID_AREA",this.<Long>await(cb -> files.size("other",cb)).error);
        assertEquals("FILE_TOO_LARGE",this.<Boolean>await(cb -> files.write(AppFiles.DATA,"big",new byte[1024*1024+1],cb)).error);
        File data = new File(root,"data"); assertTrue(data.mkdirs());
        try(RandomAccessFile large = new RandomAccessFile(new File(data,"existing"),"rw")){large.setLength(AppFileStore.QUOTA);}
        assertEquals("QUOTA_EXCEEDED",this.<Boolean>await(cb -> files.write(AppFiles.DATA,"new",new byte[]{1},cb)).error);
        assertFalse(new File(data,"new").exists());
    }
    @Test public void symlinkEscapesAreRejectedWhenPlatformSupportsLinks() throws Exception {
        File root=temp.newFolder("links"), outside=temp.newFolder("outside");
        File data=new File(root,"data");assertTrue(data.mkdir());
        try { Files.createSymbolicLink(new File(data,"escape").toPath(),outside.toPath()); }
        catch(Exception unsupported){return;}
        AppFiles files=new AppFileStore(root,session);
        assertEquals("INVALID_PATH",this.<Boolean>await(cb -> files.write(AppFiles.DATA,"escape/file",new byte[]{1},cb)).error);
        assertFalse(new File(outside,"file").exists());
    }
    @Test public void cancelAndCloseSuppressAlreadyQueuedResults() throws Exception {
        boolean[] delivered={false};
        AppTask task=session.submit(job -> "old",(value,error)->delivered[0]=true);
        Runnable callback=main.poll(5,TimeUnit.SECONDS);assertNotNull(callback);
        task.cancel();callback.run();assertFalse(delivered[0]);
        session.submit(job -> "old",(value,error)->delivered[0]=true);
        callback=main.poll(5,TimeUnit.SECONDS);assertNotNull(callback);
        session.close();callback.run();assertFalse(delivered[0]);
    }
    @Test public void callbackFailuresAreReportedAndUnexpectedErrorsDoNotExposePaths() throws Exception {
        Throwable[] caught={null};
        AppSession isolated=new AppSession(main::add,error->caught[0]=error);
        try {
            IllegalStateException failure=new IllegalStateException("app callback");
            isolated.submit(job->true,(value,error)->{throw failure;});
            Runnable delivery=main.poll(5,TimeUnit.SECONDS);assertNotNull(delivery);delivery.run();
            assertSame(failure,caught[0]);
            assertEquals("IO_ERROR",this.<Boolean>await(cb->session.submit(job->{throw new java.io.IOException("/private/path");},cb)).error);
        } finally {isolated.close();}
    }
    @Test public void closeCancelsWorkBeforeItCanCreateData() throws Exception {
        CountDownLatch started=new CountDownLatch(1),release=new CountDownLatch(1);
        File output=new File(temp.getRoot(),"late");
        session.submit(job->{started.countDown();release.await();job.check();Files.write(output.toPath(),new byte[]{1});return true;},null);
        assertTrue(started.await(5,TimeUnit.SECONDS));session.close();release.countDown();
        assertFalse(output.exists());
    }
    @Test public void httpPostHeadersRedirectAndNonSuccessStatusRemainUsable() throws Exception {
        try (Loopback server=new Loopback()) {
            String url=server.url();
            HttpRequest request=new HttpRequest(url+"/echo","POST",Collections.singletonMap("X-Test","header"),"json".getBytes(StandardCharsets.UTF_8),2000);
            Result<HttpResponse> result=await(cb->session.submit(job->AppHttp.execute(request,job),cb));
            assertNull(result.error);assertEquals(418,result.value.status);assertEquals("POST:header:json",result.value.text());
            result=await(cb->session.submit(job->AppHttp.execute(new HttpRequest(url+"/redirect"),job),cb));
            assertNull(result.error);assertEquals(418,result.value.status);
        }
    }
    @Test public void httpOversizeInvalidProtocolAndRedirectLoopFailAsResults() throws Exception {
        try (Loopback server=new Loopback()) {
            String url=server.url();
            assertEquals("RESPONSE_TOO_LARGE",this.<HttpResponse>await(cb->session.submit(job->AppHttp.execute(new HttpRequest(url+"/big"),job),cb)).error);
            assertEquals("TOO_MANY_REDIRECTS",this.<HttpResponse>await(cb->session.submit(job->AppHttp.execute(new HttpRequest(url+"/loop"),job),cb)).error);
            assertEquals("INVALID_URL",this.<HttpResponse>await(cb->session.submit(job->AppHttp.execute(new HttpRequest("file:///tmp/private"),job),cb)).error);
        }
    }

    /** Protocol fixture using only APIs visible through Android's bootclasspath. */
    private static final class Loopback implements AutoCloseable {
        final ServerSocket server=new ServerSocket(0,8,java.net.InetAddress.getByName("127.0.0.1"));
        volatile boolean running=true;
        Loopback() throws Exception {
            Thread thread=new Thread(()->{
                while(running)try(Socket socket=server.accept()){
                    java.io.BufferedReader in=new java.io.BufferedReader(new java.io.InputStreamReader(socket.getInputStream(),StandardCharsets.UTF_8));
                    String line=in.readLine();if(line==null)continue;
                    String[] request=line.split(" ");String header="null";int length=0;
                    while((line=in.readLine())!=null&&!line.isEmpty()){
                        int colon=line.indexOf(':');if(colon<0)continue;
                        String key=line.substring(0,colon),value=line.substring(colon+1).trim();
                        if(key.equalsIgnoreCase("X-Test"))header=value;
                        if(key.equalsIgnoreCase("Content-Length"))length=Integer.parseInt(value);
                    }
                    char[] body=new char[length];int pos=0;
                    while(pos<length){int n=in.read(body,pos,length-pos);if(n<0)break;pos+=n;}
                    String path=request[1],status="418 Teapot",extra="X-Reply: yes\r\n";
                    String result=request[0]+":"+header+":"+new String(body);
                    if(path.equals("/redirect")||path.equals("/loop")){
                        status="302 Found";extra="Location: "+(path.equals("/loop")?"/loop":"/echo")+"\r\n";result="";
                    }
                    byte[] data=result.getBytes(StandardCharsets.UTF_8);int size=data.length;
                    if(path.equals("/big")){status="200 OK";size=AppHttp.MAX_BYTES+1;data=new byte[0];}
                    java.io.OutputStream out=socket.getOutputStream();
                    out.write(("HTTP/1.1 "+status+"\r\n"+extra+"Content-Length: "+size+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                    out.write(data);out.flush();
                }catch(Exception failure){if(running)throw new AssertionError(failure);}
            },"http-fixture");thread.setDaemon(true);thread.start();
        }
        String url(){return "http://127.0.0.1:"+server.getLocalPort();}
        @Override public void close() throws Exception {running=false;server.close();}
    }
}
