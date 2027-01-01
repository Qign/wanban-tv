package tv.wanban.core.hall;

import android.graphics.Canvas;
import tv.wanban.core.input.FocusModel;
import java.util.*;

/** Scrollable source/report/task list with stable focus keys and shared drawing/hit geometry. */
final class ContentListPanel implements FocusModel {
    static final class Item {
        final String key,title,subtitle; final Runnable action;
        Item(String key,String title,String subtitle,Runnable action){this.key=key;this.title=title;this.subtitle=subtitle;this.action=action;}
    }
    private final Runnable changed,dismiss; private final HostPaint paint=new HostPaint();
    private List<Item> items=Collections.emptyList(); private int selected; private float scroll,w,h; private boolean tv,visible;
    private String title="",hint="";
    ContentListPanel(Runnable changed,Runnable dismiss){this.changed=changed;this.dismiss=dismiss;}
    boolean visible(){return visible;} void close(){visible=false;}
    void resume(){visible=true;}
    void layout(float width,float height,boolean television){w=width;h=height;tv=television;scroll=Math.min(scroll,limit());}
    void open(String title,String hint,List<Item> rows){this.title=title;this.hint=hint;scroll=0;selected=0;visible=true;items=new ArrayList<>(rows);}
    void update(List<Item> rows){
        boolean closing=selected==items.size();
        String key=selected<items.size()?items.get(selected).key:"";items=new ArrayList<>(rows);
        selected=closing?items.size():Math.min(selected,items.size());
        if(!closing)for(int i=0;i<items.size();i++)if(items.get(i).key.equals(key)){selected=i;break;}
        scroll=Math.min(scroll,limit());
    }
    private float top(){return tv?144:84;} private float bottom(){return h-(tv?36:12);}
    private float row(){return tv?96:68;} private float margin(){return tv?112:24;}
    private float limit(){return Math.max(0,items.size()*row()-(bottom()-top()));}
    HostLayout.Box closeBox(){return new HostLayout.Box(w-margin()-(tv?128:72),tv?28:8,tv?128:72,tv?64:48);}
    HostLayout.Box box(int i){return new HostLayout.Box(margin(),top()+i*row()-scroll,w-2*margin(),row()-8);}
    @Override public int count(){return items.size()+1;}
    @Override public int focus(){return selected;}
    @Override public void focus(int i){if(i<0||i>=count())return;selected=i;
        if(i<items.size()){float y=top()+i*row();scroll=Math.max(0,Math.min(limit(),Math.max(y+row()-bottom(),Math.min(scroll,y-top()))));}changed.run();}
    @Override public boolean move(int dx,int dy){
        if(selected==items.size()&&dy>0)focus(0);
        else if(selected<items.size()&&dy<0&&selected==0)focus(items.size());
        else if(dy!=0)focus(Math.max(0,Math.min(items.size(),selected+dy)));
        else if(dx!=0)focus(items.size());return true;
    }
    @Override public boolean activate(int i){if(i<0||i>=count())return false;if(i==items.size())dismiss.run();else if(items.get(i).action!=null)items.get(i).action.run();return true;}
    @Override public boolean back(){dismiss.run();return true;}
    @Override public boolean scroll(float dy){scroll=Math.max(0,Math.min(limit(),scroll+dy));changed.run();return true;}
    @Override public int hit(float x,float y){if(!visible)return -1;if(closeBox().hit(x,y))return items.size();if(y<top()||y>=bottom())return -1;for(int i=0;i<items.size();i++)if(box(i).hit(x,y))return i;return -1;}
    void draw(Canvas c,boolean show){if(!visible)return;
        paint.fill(c,0,0,w,h,0,0xff182331);
        paint.text(c,title,margin(),tv?78:38,tv?36:23,HostPaint.WHITE,true,w-2*margin()-150);
        paint.text(c,hint,margin(),tv?120:70,tv?22:12,HostPaint.MUTED,false,w-2*margin());
        paint.button(c,closeBox(),"返回",false,show&&selected==items.size(),tv);
        c.save();c.clipRect(0,top()-4,w,bottom());
        for(int i=0;i<items.size();i++){HostLayout.Box b=box(i);if(b.y+b.h<top()||b.y>bottom())continue;Item item=items.get(i);
            paint.fill(c,b.x,b.y,b.w,b.h,12,HostPaint.PANEL);
            paint.text(c,item.title,b.x+18,b.y+(tv?36:26),tv?27:17,HostPaint.WHITE,true,b.w-36);
            paint.text(c,item.subtitle,b.x+18,b.y+(tv?69:50),tv?21:13,HostPaint.MUTED,false,b.w-36);
            if(show&&selected==i)paint.ring(c,b,tv?3:2);
        }c.restore();
        if(items.isEmpty())paint.text(c,"暂无任务，可从市场选择内容获取",margin(),top()+54,tv?28:18,HostPaint.MUTED,false,w-2*margin());
    }
}
