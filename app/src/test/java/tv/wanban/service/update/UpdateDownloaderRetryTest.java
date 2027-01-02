package tv.wanban.service.update;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class UpdateDownloaderRetryTest {
    static class Connection extends HttpURLConnection {
        final int code;final byte[] body;final long length;
        Connection(int code,byte[] body,long length)throws Exception{super(new URL("https://example.invalid/app.apk"));this.code=code;this.body=body;this.length=length;}
        public int getResponseCode(){return code;}public String getContentType(){return "application/vnd.android.package-archive";}
        public int getContentLength(){return (int)length;}public long getContentLengthLong(){return length;}
        public InputStream getInputStream(){return new ByteArrayInputStream(body);}
        public void disconnect(){}public boolean usingProxy(){return false;}public void connect(){}
    }
    private ReleaseInfo info(){return ReleaseInfo.of("0.5.6.8","",null,"https://example.invalid/app.apk",4,UpdateChannel.BETA);}
    private Connection response(int code,int bytes,int length){try{return new Connection(code,new byte[bytes],length);}catch(Exception e){throw new RuntimeException(e);}}
    @Test public void retriesExactlyFiveTimesAndDoesNotInstallTruncatedFile()throws Exception{
        File root=Files.createTempDirectory("wanban-short").toFile();int[] calls={0};List<Integer> retries=new ArrayList<>();
        UpdateDownloader d=new UpdateDownloader(ms->{},url->{calls[0]++;return response(200,2,4);});
        String error=d.download(root,info(),new UpdateDownloader.Progress(){public void onProgress(long a,long b,long c){}public void onRetry(int n,int max,String why){assertEquals(5,max);retries.add(n);}});
        assertNotNull(error);assertEquals(6,calls[0]);assertEquals(Arrays.asList(1,2,3,4,5),retries);assertFalse(d.apkFile(root).exists());assertFalse(new File(d.dir(root),UpdateDownloader.APK_NAME+".part").exists());assertFalse(d.running());
    }
    @Test public void fifthRetryCanSucceedAfterFiveTransientFailures()throws Exception{
        File root=Files.createTempDirectory("wanban-last-retry").toFile();int[] calls={0};long[] waited={0};List<Integer> retries=new ArrayList<>();
        UpdateDownloader d=new UpdateDownloader(ms->{waited[0]+=ms;},url->++calls[0]<=5?response(503,0,0):response(200,4,4));
        assertNull(d.download(root,info(),new UpdateDownloader.Progress(){public void onProgress(long a,long b,long c){}public void onRetry(int n,int max,String why){assertEquals(5,max);retries.add(n);}}));
        assertEquals(6,calls[0]);assertEquals(Arrays.asList(1,2,3,4,5),retries);assertEquals(15000L,waited[0]);assertEquals(4,d.apkFile(root).length());assertFalse(d.running());
    }
    @Test public void transientFailureThenSuccessPublishesOnlyWholeFile()throws Exception{
        File root=Files.createTempDirectory("wanban-retry").toFile();int[] calls={0};
        UpdateDownloader d=new UpdateDownloader(ms->{},url->++calls[0]==1?response(503,0,0):response(200,4,4));
        assertNull(d.download(root,info(),null));assertEquals(2,calls[0]);assertEquals(4,d.apkFile(root).length());
    }
    @Test public void permanentHttpErrorDoesNotRetry()throws Exception{
        int[] calls={0};UpdateDownloader d=new UpdateDownloader(ms->{},url->{calls[0]++;return response(404,0,0);});
        assertTrue(d.download(Files.createTempDirectory("wanban-http").toFile(),info(),null).contains("404"));assertEquals(1,calls[0]);
    }
    @Test public void timeoutIsReportedAndBounded()throws Exception{
        int[] calls={0};UpdateDownloader d=new UpdateDownloader(ms->{},url->{calls[0]++;throw new SocketTimeoutException("timeout");});
        assertTrue(d.download(Files.createTempDirectory("wanban-timeout").toFile(),info(),null).contains("超时"));assertEquals(6,calls[0]);
    }
    @Test public void cancelDuringRetryStopsImmediately()throws Exception{
        File root=Files.createTempDirectory("wanban-cancel").toFile();int[] calls={0};UpdateDownloader d=new UpdateDownloader(ms->{},url->{calls[0]++;return response(503,0,0);});
        assertEquals("下载已取消",d.download(root,info(),new UpdateDownloader.Progress(){public void onProgress(long a,long b,long c){}public void onRetry(int a,int b,String c){d.cancel();}}));assertEquals(1,calls[0]);
    }
    @Test public void retryProgressSurvivesByteUpdates(){UpdateState s=UpdateState.initial().toFound(info(),1).toDownloading().withRetry(5,5,"timeout").withProgress(1,4,200);assertEquals(25,s.percent());assertTrue(s.progressText().contains("5/5"));assertEquals("",s.toDownloading().detail);}
    @Test public void readTimeoutIsThirtySeconds()throws Exception{Connection c=response(200,4,4);UpdateDownloader d=new UpdateDownloader(ms->{},url->c);assertNull(d.download(Files.createTempDirectory("wanban-timeout-setting").toFile(),info(),null));assertEquals(30000,c.getReadTimeout());}
}
