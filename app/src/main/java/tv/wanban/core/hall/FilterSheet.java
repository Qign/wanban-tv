package tv.wanban.core.hall;

import android.graphics.Canvas;
import tv.wanban.core.input.FocusModel;
import java.util.*;

/** Draft filters are isolated until Apply; each visible option has its own focus and hit box. */
final class FilterSheet implements FocusModel {
    interface Host { void apply(DiscoveryFilter.Selection selection); void dismiss(); void changed(); }
    private final Host host; private final HostPaint paint=new HostPaint();
    private final List<String[]> values=new ArrayList<>(), labels=new ArrayList<>();
    private final int[] chosen=new int[6];
    private boolean visible,tv; private float w,h; private int focus;
    FilterSheet(Host host){this.host=host;}
    boolean visible(){return visible;}
    void close(){visible=false;}
    void layout(float width,float height,boolean television){w=width;h=height;tv=television;}
    void open(DiscoveryFilter.Selection s,List<String> categories,List<String> sources,List<String> names){
        values.clear();labels.clear();
        add(new String[]{"","game","app","favorite"},new String[]{"全部内容","游戏","应用","我的收藏"});
        List<String> origins=new ArrayList<>(Arrays.asList("","DEX","nes","WEB"));
        List<String> originNames=new ArrayList<>(Arrays.asList("全部来源与平台","玩伴小应用","FC 经典","网页应用"));
        for(int i=0;i<sources.size();i++){origins.add("source:"+sources.get(i));originNames.add(names.get(i));}
        add(origins.toArray(new String[0]),originNames.toArray(new String[0]));
        List<String> cats=new ArrayList<>();cats.add("");cats.addAll(categories);
        List<String> catNames=new ArrayList<>();catNames.add("全部分类");catNames.addAll(categories);
        add(cats.toArray(new String[0]),catNames.toArray(new String[0]));
        String[] devices=new String[DiscoveryFilter.LABELS.length];for(int i=0;i<devices.length;i++)devices[i]=""+i;
        add(devices,DiscoveryFilter.LABELS);
        add(new String[]{"0","1","2","3"},new String[]{"全部安装状态","已安装 / 已添加","未安装 / 未添加","可更新"});
        add(new String[]{"0","1"},new String[]{"来源默认顺序","最近新增优先"});
        String[] current={s.type,s.origin,s.category,""+s.device,""+s.installed,""+s.sort};
        for(int i=0;i<6;i++)chosen[i]=Math.max(0,Arrays.asList(values.get(i)).indexOf(current[i]));
        focus=chosen[0];scrollY=0;for(int g=0;g<6;g++)pages[g]=Math.max(0,chosen[g]-shownOptions()+1);visible=true;
    }
    private void add(String[] v,String[] l){values.add(v);labels.add(l);}
    DiscoveryFilter.Selection draft(){
        DiscoveryFilter.Selection s=new DiscoveryFilter.Selection();
        s.type=values.get(0)[chosen[0]];s.origin=values.get(1)[chosen[1]];s.category=values.get(2)[chosen[2]];
        s.device=chosen[3];s.installed=chosen[4];s.sort=chosen[5];return s;
    }
    private int base(int group){int n=0;for(int g=0;g<group;g++)n+=values.get(g).length;return n;}
    private int optionCount(){return values.isEmpty()?0:base(6);}
    private int group(int index){for(int g=0;g<6;g++)if(index<base(g+1))return g;return 6;}
    private float margin(){return tv?138:16;}
    private float top(){return tv?148:74;}
    private float footer(){return h-(tv?116:84);}
    private float step(){return tv?76:64;}
    private float scrollY;
    private final int[] pages=new int[6];
    private int shownOptions(){return tv?5:4;}
    HostLayout.Box box(int index){
        float m=margin(),gap=tv?12:6,bh=tv?48:48;
        if(index>=optionCount()){
            int action=index-optionCount();float bw=tv?156:110;
            return new HostLayout.Box(w-m-(3-action)*(bw+gap)+gap,footer()+18,bw,bh);
        }
        int g=group(index),col=index-base(g)-pages[g];
        float x=m+(tv?188:146),span=w-m-x-24,cw=(span-gap*(shownOptions()-1))/shownOptions();
        return new HostLayout.Box(x+col*(cw+gap),top()+g*step()-scrollY,cw,bh);
    }
    @Override public int count(){return optionCount()+3;}
    @Override public int focus(){return focus;}
    @Override public void focus(int i){if(i<0||i>=count())return;focus=i;
        if(i<optionCount()){
            int g=group(i),col=i-base(g);if(col<pages[g])pages[g]=col;
            if(col>=pages[g]+shownOptions())pages[g]=col-shownOptions()+1;
            float y=g*step();scrollY=Math.max(0,Math.min(Math.max(0,6*step()-(footer()-top())),Math.max(y+48-(footer()-top()),Math.min(scrollY,y))));
        }host.changed();}
    @Override public boolean move(int dx,int dy){
        if(focus>=optionCount()){if(dy<0)focus(base(5)+chosen[5]);else if(dx!=0)focus(Math.max(optionCount(),Math.min(count()-1,focus+dx)));return true;}
        int g=group(focus),col=focus-base(g);
        if(dx!=0)focus(base(g)+Math.max(0,Math.min(values.get(g).length-1,col+dx)));
        else if(dy!=0){int next=g+dy;if(next>=6)focus(optionCount()+2);else if(next>=0)focus(base(next)+Math.min(col,values.get(next).length-1));}
        return true;
    }
    @Override public boolean activate(int i){
        if(i<0||i>=count())return false;
        if(i<optionCount()){focus(i);int g=group(i);chosen[g]=i-base(g);host.changed();}
        else if(i==optionCount())host.dismiss();else if(i==optionCount()+1){Arrays.fill(chosen,0);Arrays.fill(pages,0);host.changed();}else host.apply(draft());return true;
    }
    @Override public boolean back(){host.dismiss();return true;}
    @Override public int hit(float x,float y){if(!visible)return -1;
        for(int i=optionCount();i<count();i++)if(box(i).hit(x,y))return i;
        if(y<top()||y>=footer())return -1;
        for(int g=0;g<6;g++)for(int col=pages[g];col<Math.min(values.get(g).length,pages[g]+shownOptions());col++){int i=base(g)+col;if(box(i).hit(x,y))return i;}return -1;}
    @Override public boolean scroll(float dy){return move(0,dy>0?1:-1);}
    void draw(Canvas c,boolean showFocus){
        if(!visible)return;float m=margin();
        paint.fill(c,0,0,w,h,0,0xb30b1119);
        paint.fill(c,m-16,tv?64:12,w-2*m+32,h-(tv?96:24),tv?28:20,0xff243342);
        paint.text(c,"筛选与排序",m+24,tv?112:48,tv?30:23,HostPaint.WHITE,true,w*.6f);
        String[] titles={"内容类型","来源与平台","主分类","操作设备","安装状态","排序方式"};
        c.save();c.clipRect(m-6,top()-5,w-m+6,footer());
        for(int g=0;g<6;g++){
            float y=top()+g*step()-scrollY;
            paint.text(c,titles[g],m+24,y+31,tv?21:15,HostPaint.MUTED,false,tv?155:120);
            int n=values.get(g).length;
            if(n>shownOptions())paint.text(c,(pages[g]+1)+"–"+Math.min(n,pages[g]+shownOptions())+" / "+n+" ›",m+24,y+52,tv?13:11,HostPaint.MUTED,false,140);
            for(int col=pages[g];col<Math.min(n,pages[g]+shownOptions());col++){
                int i=base(g)+col;HostLayout.Box b=box(i);boolean selected=chosen[g]==col;
                paint.fill(c,b.x,b.y,b.w,b.h,16,selected?0xff3e655d:HostPaint.PANEL);
                paint.text(c,labels.get(g)[col],b.x+10,b.y+31,tv?19:14,HostPaint.WHITE,selected,b.w-20);
                if(selected)paint.fill(c,b.cx()-10,b.y+b.h-5,20,2,1,0xffbcebd6);
                if(showFocus&&focus==i)paint.ring(c,b,tv?3:2,16);
            }
        }c.restore();
        for(int i=optionCount();i<count();i++)paint.button(c,box(i),new String[]{"取消","重置","查看结果"}[i-optionCount()],i==optionCount()+2,showFocus&&focus==i,tv);
    }
}
