package tv.wanban.core.hall;

import android.graphics.Canvas;
import android.graphics.Bitmap;
import tv.wanban.core.input.FocusModel;
import java.util.*;

/** Shared report/source list and task surface; all actions use these same bounds. */
final class ContentListPanel implements FocusModel {
    static final class Item {
        final String key,title,subtitle; final Runnable action;
        Bitmap icon;int group,percent=-1;String primary="",secondary="";Runnable runPrimary,runSecondary;
        Item(String key,String title,String subtitle,Runnable action){this.key=key;this.title=title;this.subtitle=subtitle;this.action=action;}
    }
    interface Images {void draw(Canvas c,Bitmap image,HostLayout.Box box);}
    private final Runnable changed,dismiss; private final HostPaint paint=new HostPaint();
    private List<Item> all=Collections.emptyList(),items=Collections.emptyList();
    private int selected,filter;private float scroll,w,h;private boolean tv,visible,tasks;
    private String title="",hint="";private Runnable market;private Images images;
    ContentListPanel(Runnable changed,Runnable dismiss){this.changed=changed;this.dismiss=dismiss;}
    void taskActions(Runnable market,Images images){this.market=market;this.images=images;}
    boolean visible(){return visible;} void close(){visible=false;}void resume(){visible=true;}
    void layout(float width,float height,boolean television){w=width;h=height;tv=television;scroll=Math.min(scroll,limit());}
    void open(String title,String hint,List<Item> rows){this.title=title;this.hint=hint;scroll=0;selected=0;filter=0;visible=true;tasks="下载与更新".equals(title);all=new ArrayList<>(rows);refilter();if(tasks&&items.isEmpty())selected=5;}
    private void refilter(){items=new ArrayList<>();for(Item item:all)if(!tasks||filter==0||item.group==filter)items.add(item);}
    void update(List<Item> rows){
        int oldN=items.size(),part=selected<oldN?0:selected>=oldN+5?1+(selected-oldN-5)%2:-1;
        int oldRow=selected<oldN?selected:selected>=oldN+5?(selected-oldN-5)/2:-1;
        String key=oldRow>=0&&oldRow<oldN?items.get(oldRow).key:"";
        int toolbar=selected-oldN;all=new ArrayList<>(rows);refilter();
        int n=items.size();selected=part<0?Math.max(n,Math.min(count()-1,n+toolbar)):Math.min(Math.max(0,oldRow),n);
        for(int i=0;i<n;i++)if(items.get(i).key.equals(key)){selected=part==0?i:n+5+i*2+part-1;break;}
        if(tasks&&n==0&&part>=0)selected=5;
        selected=Math.min(count()-1,selected);scroll=Math.min(scroll,limit());
    }
    private float top(){return tasks?(tv?178:134):(tv?144:84);}private float bottom(){return h-(tv?36:12);}
    private float row(){return tasks?(tv?124:90):(tv?96:68);}private float margin(){return tv?74:24;}
    private float limit(){return Math.max(0,items.size()*row()-(bottom()-top()));}
    HostLayout.Box closeBox(){return new HostLayout.Box(tv?72:margin(),tv?44:8,tv?42.667f:48,tv?42.667f:48);}
    HostLayout.Box box(int i){return new HostLayout.Box(margin(),top()+i*row()-scroll,w-2*margin(),row()-10);}
    private HostLayout.Box filterBox(int i){float gap=tv?16:8,bw=Math.min(tv?162:120,(w-2*margin()-3*gap)/4);return new HostLayout.Box(margin()+i*(bw+gap),tv?114:72,bw,48);}
    private HostLayout.Box actionBox(int row,int part){HostLayout.Box b=box(row);float bw=tv?140:94,gap=tv?16:8;return new HostLayout.Box(b.x+b.w-(2-part)*(bw+gap),b.y+(b.h-48)/2,bw,48);}
    private HostLayout.Box emptyBox(){return new HostLayout.Box((w-180)/2,Math.min(h-66,top()+96),180,48);}
    @Override public int count(){return tasks?Math.max(6,items.size()*3+5):items.size()+1;}
    @Override public int focus(){return selected;}
    private int selectedRow(int i){int n=items.size();return i<n?i:i>=n+5?(i-n-5)/2:-1;}
    @Override public void focus(int i){if(i<0||i>=count())return;selected=i;int row=selectedRow(i);
        if(row>=0&&row<items.size()){float y=row*row();scroll=Math.max(0,Math.min(limit(),Math.max(y+row()-(bottom()-top()),Math.min(scroll,y))));}changed.run();}
    @Override public boolean move(int dx,int dy){
        int n=items.size();if(!tasks){if(selected==n&&dy>0)focus(0);else if(selected<n&&dy<0&&selected==0)focus(n);else if(dy!=0)focus(Math.max(0,Math.min(n,selected+dy)));else if(dx!=0)focus(n);return true;}
        int row=selectedRow(selected);
        if(selected==n){if(dy>0)focus(n+1);return true;}
        if(selected>n&&selected<=n+4){if(dx!=0)focus(Math.max(n+1,Math.min(n+4,selected+dx)));else if(dy<0)focus(n);else if(dy>0)focus(n==0?5:0);return true;}
        if(n==0){if(dy<0)focus(1);return true;}
        if(dy!=0){int next=row+dy;if(next<0)focus(n+filter+1);else if(next<n)focus(selected<n?next:n+5+next*2+(selected-n-5)%2);}
        else if(dx>0)focus(selected<n?n+5+row*2:Math.min(n+5+row*2+1,selected+1));
        else if(dx<0)focus(selected>=n+5&&(selected-n-5)%2==1?selected-1:row);
        return true;
    }
    @Override public boolean activate(int i){if(i<0||i>=count())return false;int n=items.size();
        if(i==n){dismiss.run();return true;}
        if(tasks&&i<=n+4&&i>n){filter=i-n-1;refilter();selected=items.size()+filter+1;scroll=0;changed.run();return true;}
        if(tasks&&n==0){if(market!=null)market.run();return true;}
        if(i<n){if(items.get(i).action!=null)items.get(i).action.run();}
        else if(tasks){int row=(i-n-5)/2;if(row<n){Item item=items.get(row);Runnable action=(i-n-5)%2==0?item.runPrimary:item.runSecondary;if(action!=null)action.run();}}
        return true;
    }
    @Override public boolean back(){dismiss.run();return true;}
    @Override public boolean scroll(float dy){scroll=Math.max(0,Math.min(limit(),scroll+dy));changed.run();return true;}
    @Override public int hit(float x,float y){if(!visible)return -1;int n=items.size();if(closeBox().hit(x,y))return n;
        if(tasks){for(int i=0;i<4;i++)if(filterBox(i).hit(x,y))return n+1+i;if(n==0&&emptyBox().hit(x,y))return 5;}
        if(y<top()||y>=bottom())return -1;
        for(int i=0;i<n;i++)if(box(i).hit(x,y)){if(tasks)for(int part=0;part<2;part++)if(actionBox(i,part).hit(x,y))return n+5+i*2+part;return i;}return -1;}
    void draw(Canvas c,boolean show){if(!visible)return;int n=items.size();
        paint.fill(c,0,0,w,h,0,0xff182331);
        paint.text(c,title,margin()+64,tv?78:40,tv?29.333f:23,HostPaint.WHITE,true,w-2*margin()-180);
        paint.button(c,closeBox(),"‹",false,show&&selected==n,tv);
        if(tv)paint.text(c,new java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(new java.util.Date()),w-124,73,21.333f,HostPaint.WHITE,false,80);
        if(tasks){for(int i=0;i<4;i++)paint.button(c,filterBox(i),new String[]{"全部","下载中","可更新","已完成"}[i],i==filter,show&&selected==n+1+i,tv);}
        else paint.text(c,hint,margin(),tv?120:70,tv?22:12,HostPaint.MUTED,false,w-2*margin());
        c.save();c.clipRect(0,top()-4,w,bottom());
        for(int i=0;i<n;i++){HostLayout.Box b=box(i);if(b.y+b.h<top()||b.y>bottom())continue;Item item=items.get(i);
            paint.fill(c,b.x,b.y,b.w,b.h,16,HostPaint.PANEL);float tx=b.x+18,tw=b.w-36;
            if(tasks){float side=tv?66:50;HostLayout.Box icon=new HostLayout.Box(b.x+16,b.y+16,side,side);
                paint.fill(c,icon.x,icon.y,side,side,12,0xff465d70);
                if(item.icon!=null&&images!=null)images.draw(c,item.icon,icon);else if(!item.title.isEmpty())paint.text(c,item.title.substring(0,item.title.offsetByCodePoints(0,1)),icon.x+side*.25f,icon.y+side*.7f,side*.5f,HostPaint.WHITE,true,side*.7f);
                tx=icon.x+side+16;tw=actionBox(i,0).x-tx-16;
                for(int part=0;part<2;part++)paint.button(c,actionBox(i,part),part==0?item.primary:item.secondary,false,show&&selected==n+5+i*2+part,tv);
                if(item.percent>=0){paint.fill(c,tx,b.y+b.h-16,Math.max(0,tw),4,2,0xff46596d);paint.fill(c,tx,b.y+b.h-16,Math.max(0,tw)*item.percent/100f,4,2,0xffbdd9e7);}
            }
            paint.text(c,item.title,tx,b.y+(tv?36:26),tv?25:17,HostPaint.WHITE,true,tw);
            paint.text(c,item.subtitle,tx,b.y+(tv?69:50),tv?19:12,HostPaint.MUTED,false,tw);
            if(show&&selected==i)paint.ring(c,b,tv?3:2,16);
        }c.restore();
        if(n==0){paint.text(c,tasks?"暂无符合条件的任务":"暂无内容",margin(),top()+40,tv?28:18,HostPaint.WHITE,true,w-2*margin());
            if(tasks){paint.text(c,"去市场选择内容，下载会在后台继续",margin(),top()+74,tv?20:14,HostPaint.MUTED,false,w-2*margin());paint.button(c,emptyBox(),"去市场",true,show&&selected==5,tv);}}
    }
}
