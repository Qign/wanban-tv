package tv.wanban.service.pad;
import android.content.Context;import android.content.ContextWrapper;
import org.junit.Test;import java.net.*;import java.io.*;import java.lang.reflect.*;
import static org.junit.Assert.*;
public class PhoneConnectionTest {
 static class Events implements PhonePadServer.Listener {
  int changes,keys;
  public void onPhonePadKey(int k,boolean down){keys++;}public void onPhonePadAxis(float x,float y){}
  public void onPhonePadChanged(){changes++;}public void onPhonePadControl(String action){}public void onPhonePadKeyboard(int k,boolean d,int r){}
 }
 PhonePadServer server(Events e){return new PhonePadServer(new ContextWrapper(null){@Override public Context getApplicationContext(){return this;}},e);}
 static void field(Object o,String n,Object v)throws Exception{Field f=o.getClass().getDeclaredField(n);f.setAccessible(true);f.set(o,v);}
 static Object get(Object o,String n)throws Exception{Field f=o.getClass().getDeclaredField(n);f.setAccessible(true);return f.get(o);}
 void message(PhonePadServer s,Socket c,String json,OutputStream out)throws Exception{Method m=PhonePadServer.class.getDeclaredMethod("onMessage",Socket.class,String.class,OutputStream.class,String.class);m.setAccessible(true);m.invoke(s,c,json,out,"192.168.1.8");}
 @Test public void rejectedSocketAndOldFinalizerCannotStealCurrentConnection()throws Exception{
  Events e=new Events();PhonePadServer s=server(e);s.link.opened("http://tv","stable",0);
  try(Socket old=new Socket();Socket next=new Socket()){
   message(s,old,"{\"type\":\"hello\",\"t\":\"stable\"}",new ByteArrayOutputStream());assertTrue(s.link.connected());
   message(s,next,"{\"type\":\"hello\",\"t\":\"wrong\"}",new ByteArrayOutputStream());assertSame(old,get(s,"clientSocket"));
   message(s,next,"{\"type\":\"hello\",\"t\":\"stable\"}",new ByteArrayOutputStream());assertSame(next,get(s,"clientSocket"));assertTrue(old.isClosed());assertEquals(0,next.getSoTimeout());
   Method drop=PhonePadServer.class.getDeclaredMethod("handleDrop",Socket.class);drop.setAccessible(true);drop.invoke(s,old);assertTrue(s.link.connected());
   message(s,old,"{\"type\":\"key\",\"code\":\"A\"}",new ByteArrayOutputStream());assertEquals(0,e.keys);
   message(s,next,"{\"type\":\"key\",\"code\":\"A\"}",new ByteArrayOutputStream());assertEquals(1,e.keys);
  }
 }
 @Test public void partialHandshakeFrameTimeoutDropsOnlyThatSocket()throws Exception{
  Events e=new Events();PhonePadServer s=server(e);s.link.opened("http://tv","stable",0);
  try(Socket current=new Socket()){
   message(s,current,"{\"type\":\"hello\",\"t\":\"stable\"}",new ByteArrayOutputStream());field(s,"running",true);
   InputStream broken=new InputStream(){int n;public int read()throws IOException{if(n++==0)return 0x81;throw new SocketTimeoutException();}};
   Method pump=PhonePadServer.class.getDeclaredMethod("pump",Socket.class,InputStream.class,OutputStream.class);pump.setAccessible(true);pump.invoke(s,current,broken,new ByteArrayOutputStream());
   assertFalse(s.link.connected());assertNull(get(s,"clientSocket"));assertEquals("stable",s.link.token());
  }
 }
 @Test public void reconnectRetainsAssignedPlayerAndStableAddress() {
  PhonePadLink link=new PhonePadLink();link.opened("http://tv:8765/handheld?t=stable","stable",0);link.setPlayerSlot(2);
  assertTrue(link.accept("stable","192.168.1.8","phone",1));assertTrue(link.timedOut(6000));link.dropped(6000);
  assertTrue(link.accept("stable","192.168.1.9","phone",6001));assertEquals(2,link.playerSlot());assertEquals("http://tv:8765/handheld?t=stable",link.url());
 }
}
