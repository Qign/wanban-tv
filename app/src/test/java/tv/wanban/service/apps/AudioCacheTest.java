package tv.wanban.service.apps;
import org.junit.Test;import org.junit.Rule;import org.junit.rules.TemporaryFolder;
import java.io.*;import java.nio.file.*;import java.util.*;
import static org.junit.Assert.*;
public class AudioCacheTest {
 @Rule public TemporaryFolder tmp=new TemporaryFolder();
 static class Fake implements AppAudio.Backend {
  AppAudio.Completion done;long now=100,bytes=1000000;int loads,plays,releases;Set<Integer> unloaded=new HashSet<>();
  public void onLoaded(AppAudio.Completion c){done=c;}
  public AppAudio.Info inspect(File f){return new AppAudio.Info(bytes,100);}
  public int load(File f){return ++loads;}public void play(int s){plays++;}
  public void stopAll(){}public void release(){releases++;}
  public void unload(int s){unloaded.add(s);}public long now(){return now;}
 }
 File file(File root,int n)throws Exception{File f=new File(root,n+".wav");Files.write(f.toPath(),new byte[]{1});return f;}
 AppAudio audio(File root,Fake f){AppAudio a=new AppAudio(root,()->f);a.setEnabled(true);a.resume();return a;}
 @Test public void pendingLoadsAndLiveSamplesAreProtectedThenLruReloads()throws Exception{
  File root=tmp.newFolder();Fake f=new Fake();AppAudio a=audio(root,f);
  for(int i=0;i<17;i++){file(root,i);a.play(i+".wav");}
  assertEquals(16,f.loads);assertEquals(16000000,a.decodedBytes());
  f.done.complete(1,true);a.play("16.wav");assertEquals(16,f.loads);assertTrue(f.unloaded.isEmpty());
  f.now+=300;a.play("16.wav");assertEquals(17,f.loads);assertTrue(f.unloaded.contains(1));assertEquals(16000000,a.decodedBytes());
  f.done.complete(17,true);f.now+=300;a.play("0.wav");assertEquals(18,f.loads);
 }
 @Test public void memoryTrimKeepsPendingAndPlayingButReclaimsIdle()throws Exception{
  File root=tmp.newFolder();Fake f=new Fake();AppAudio a=audio(root,f);file(root,0);file(root,1);
  a.play("0.wav");a.play("1.wav");f.done.complete(1,true);a.trimMemory();assertEquals(2,a.cachedSamples());
  f.now+=300;a.trimMemory();assertEquals(1,a.cachedSamples());assertTrue(f.unloaded.contains(1));
  a.pause();f.done.complete(2,true);assertEquals(1,f.plays);a.trimMemory();assertEquals(0,a.cachedSamples());assertEquals(0,a.decodedBytes());
 }
 @Test public void full256BankPlaysAnd257thIsRejectedEvenAfterEviction()throws Exception{
  File root=tmp.newFolder();Fake f=new Fake();f.bytes=1024;AppAudio a=audio(root,f);
  for(int i=0;i<256;i++){file(root,i);a.play(i+".wav");f.done.complete(i+1,true);}
  assertEquals(256,f.plays);f.now+=300;a.trimMemory();assertEquals(0,a.cachedSamples());
  file(root,256);a.play("256.wav");assertEquals(256,f.loads);
  a.play("0.wav");assertEquals(257,f.loads);f.done.complete(257,true);assertEquals(257,f.plays);
 }
 @Test public void failedLoadCanRetryAndCloseInvalidatesCallbacks()throws Exception{
  File root=tmp.newFolder();Fake f=new Fake();AppAudio a=audio(root,f);file(root,0);a.play("0.wav");f.done.complete(1,false);
  assertEquals(0,a.decodedBytes());a.play("0.wav");assertEquals(2,f.loads);a.close();f.done.complete(2,true);assertEquals(0,f.plays);assertEquals(1,f.releases);
 }
 @Test public void decodedSizeCannotBeHiddenByTinyCompressedFile()throws Exception{
  File root=tmp.newFolder();Fake f=new Fake();f.bytes=AppAudio.MAX_SAMPLE_PCM_BYTES+1;AppAudio a=audio(root,f);file(root,0);a.play("0.wav");assertEquals(0,f.loads);
 }
 static File wav(File root,int rate,int channels,int frames)throws Exception{
  File file=new File(root,"pcm.wav");try(DataOutputStream d=new DataOutputStream(new FileOutputStream(file))){
   int n=frames*channels*2;d.writeBytes("RIFF");d.writeInt(Integer.reverseBytes(36+n));d.writeBytes("WAVEfmt ");d.writeInt(Integer.reverseBytes(16));
   d.writeShort(Short.reverseBytes((short)1));d.writeShort(Short.reverseBytes((short)channels));d.writeInt(Integer.reverseBytes(rate));d.writeInt(Integer.reverseBytes(rate*channels*2));
   d.writeShort(Short.reverseBytes((short)(channels*2)));d.writeShort(Short.reverseBytes((short)16));d.writeBytes("data");d.writeInt(Integer.reverseBytes(n));d.write(new byte[n]);
  }return file;
 }
 @Test public void wavMetadataUsesFramesAndRejectsTruncation()throws Exception{
  File f=wav(tmp.newFolder(),22050,1,2205);AppAudio.Info info=AudioMetadata.wav(f);assertEquals(4410,info.bytes);assertEquals(100,info.durationMs);
  try(RandomAccessFile r=new RandomAccessFile(f,"rw")){r.setLength(f.length()-1);}assertNull(AudioMetadata.wav(f));
 }
}
