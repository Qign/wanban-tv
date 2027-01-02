package tv.wanban.service.pad;

import android.content.Context;
import android.content.ContextWrapper;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.Socket;
import org.junit.Test;
import static org.junit.Assert.*;

public class PhoneMouseProtocolTest {
    private static final class Sink implements PhonePadServer.Listener {
        int calls; String action,mode; float dx,dy;
        public void onPhonePadKey(int k,boolean d){}
        public void onPhonePadAxis(float x,float y){}
        public void onPhonePadChanged(){}
        public void onPhonePadControl(String a){}
        public void onPhonePadKeyboard(int k,boolean d,int r){}
        public void onPhonePadMouse(String a,String b,float x,float y){calls++;action=a;dx=x;dy=y;}
        public void onPhonePadMode(String value){mode=value;}
    }
    private PhonePadServer server(Sink sink){
        return new PhonePadServer(new ContextWrapper(null){
            @Override public Context getApplicationContext(){return this;}
        },sink);
    }
    private void send(PhonePadServer server,Socket socket,String json)throws Exception {
        Method m=PhonePadServer.class.getDeclaredMethod("onMessage",Socket.class,String.class,OutputStream.class,String.class);
        m.setAccessible(true);m.invoke(server,socket,json,new ByteArrayOutputStream(),"192.0.2.1");
    }
    @Test public void mouseRequiresCurrentConnectedSessionAndFiltersUnsupportedButtons()throws Exception {
        Sink sink=new Sink();PhonePadServer server=server(sink);
        String move="{\"type\":\"mouse\",\"action\":\"move\",\"dx\":24,\"dy\":-12}";
        send(server,null,move);assertEquals(0,sink.calls);
        server.link.opened("fixture","token",0);assertTrue(server.link.accept("token","192.0.2.1","phone",0));
        send(server,new Socket(),move);assertEquals(0,sink.calls);
        send(server,null,move);assertEquals(1,sink.calls);assertEquals(24,sink.dx,0);assertEquals(-12,sink.dy,0);
        send(server,null,"{\"type\":\"mouse\",\"action\":\"down\",\"button\":\"right\"}");assertEquals(1,sink.calls);
        send(server,null,"{\"type\":\"mouse\",\"action\":\"up\",\"button\":\"left\"}");assertEquals(2,sink.calls);assertEquals("up",sink.action);
        send(server,null,"{\"type\":\"mode\",\"mode\":\"pad1\"}");assertEquals("pad1",sink.mode);
    }
    @Test public void nonFiniteMotionIsDroppedAndHugeMotionIsBounded()throws Exception {
        Sink sink=new Sink();PhonePadServer server=server(sink);
        server.link.opened("fixture","token",0);server.link.accept("token","192.0.2.1","phone",0);
        send(server,null,"{\"type\":\"mouse\",\"action\":\"move\",\"dx\":NaN,\"dy\":1}");assertEquals(0,sink.calls);
        send(server,null,"{\"type\":\"mouse\",\"action\":\"wheel\",\"dx\":99999,\"dy\":-99999}");
        assertEquals(1,sink.calls);assertEquals(1280,sink.dx,0);assertEquals(-720,sink.dy,0);
    }
}
