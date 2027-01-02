package tv.wanban.service.backup;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import tv.wanban.service.backup.BackupArchive.Entry;
import tv.wanban.service.market.AtomicText;

public class BackupTransactionsTest {
 @Rule public TemporaryFolder temp=new TemporaryFolder();
 private static class Store implements BackupTransactions.Storage{
  final Map<String,Entry> data=new HashMap<>();String failId="";boolean failed;
  public Entry snapshot(Entry hint){return data.get(hint.id);}
  public void apply(Entry e)throws IOException{data.put(e.id,e);if(e.id.equals(failId)&&!failed){failed=true;throw new IOException("disk full after partial write");}}
 }
 @Test public void wholeEntryReplacementAndUndoSurviveNewCoordinator()throws Exception{
  File root=temp.newFolder();Store store=new Store();Entry before=BackupArchiveTest.app("tv.wanban.one","old"),after=BackupArchiveTest.app(before.id,"new");store.data.put(before.id,before);
  BackupTransactions tx=new BackupTransactions(root,store);tx.restore(Arrays.asList(after),"host");assertSame(after,store.data.get(before.id));assertTrue(tx.hasUndo());
  BackupTransactions restarted=new BackupTransactions(root,store);restarted.restore(restarted.undoPreview().entries,"host");assertArrayEquals(before.files.get("prefs.json"),store.data.get(before.id).files.get("prefs.json"));
 }
 @Test public void laterFailureRollsBackEveryPreviouslyWrittenGame()throws Exception{
  Store s=new Store();Entry a=BackupArchiveTest.app("tv.wanban.one","old1"),b=BackupArchiveTest.app("tv.wanban.two","old2");s.data.put(a.id,a);s.data.put(b.id,b);s.failId=b.id;
  BackupTransactions tx=new BackupTransactions(temp.newFolder(),s);assertThrows(IOException.class,()->tx.restore(Arrays.asList(BackupArchiveTest.app(a.id,"new1"),BackupArchiveTest.app(b.id,"new2")),"host"));
  assertArrayEquals(a.files.get("prefs.json"),s.data.get(a.id).files.get("prefs.json"));assertArrayEquals(b.files.get("prefs.json"),s.data.get(b.id).files.get("prefs.json"));assertFalse(tx.recover());
 }
 @Test public void processDeathReplaysDurableBeforeImageIdempotently()throws Exception{
  File root=temp.newFolder();Store s=new Store();Entry old=BackupArchiveTest.app("tv.wanban.one","old");s.data.put(old.id,BackupArchiveTest.app(old.id,"partial"));
  new BackupArchive(1,"host",Arrays.asList(old)).write(new File(root,"restore-crash.wbsave"));assertTrue(AtomicText.write(new File(root,"active"),"restore-crash"));
  BackupTransactions fresh=new BackupTransactions(root,s);assertTrue(fresh.recover());assertFalse(fresh.recover());assertArrayEquals(old.files.get("prefs.json"),s.data.get(old.id).files.get("prefs.json"));
 }
 @Test public void invalidActiveJournalBlocksRecoveryWithoutApplyingAnything()throws Exception{
  File root=temp.newFolder();Store s=new Store();assertTrue(AtomicText.write(new File(root,"active"),"../../outside"));assertThrows(IOException.class,()->new BackupTransactions(root,s).recover());assertTrue(s.data.isEmpty());
 }
 @Test public void corruptBeforeImageNeverReachesTheAdapter()throws Exception{
  File root=temp.newFolder();Store s=new Store();Files.write(new File(root,"restore-crash.wbsave").toPath(),new byte[]{1,2});assertTrue(AtomicText.write(new File(root,"active"),"restore-crash"));assertThrows(IOException.class,()->new BackupTransactions(root,s).recover());assertTrue(s.data.isEmpty());
 }
 @Test public void unselectedGameIsPreserved()throws Exception{
  Store s=new Store();Entry one=BackupArchiveTest.app("tv.wanban.one","old"),two=BackupArchiveTest.app("tv.wanban.two","keep");s.data.put(one.id,one);s.data.put(two.id,two);
  new BackupTransactions(temp.newFolder(),s).restore(Arrays.asList(BackupArchiveTest.app(one.id,"new")),"host");assertSame(two,s.data.get(two.id));
 }
}

