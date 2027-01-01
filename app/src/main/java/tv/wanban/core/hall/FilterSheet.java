package tv.wanban.core.hall;

import android.graphics.Canvas;
import tv.wanban.core.input.FocusModel;
import java.util.*;

/** Draft filters are isolated until Apply. Left/right cycle options; a tap advances a row. */
final class FilterSheet implements FocusModel {
    interface Host { void apply(DiscoveryFilter.Selection selection); void dismiss(); void changed(); }
    private final Host host; private final HostPaint paint=new HostPaint();
    private final List<String[]> values=new ArrayList<>(), labels=new ArrayList<>();
    private final int[] chosen=new int[5];
    private boolean visible,tv; private float w,h; private int focus;
    FilterSheet(Host host){this.host=host;}
    boolean visible(){return visible;}
    void close(){visible=false;}
    void layout(float width,float height,boolean television){w=width;h=height;tv=television;}
    void open(DiscoveryFilter.Selection s,List<String> categories,List<String> sources,List<String> names){
        values.clear();labels.clear();
        add(new String[]{"","game","app"},new String[]{"全部内容","游戏","应用"});
        List<String> origins=new ArrayList<>(Arrays.asList("","DEX","nes","WEB"));
        List<String> originNames=new ArrayList<>(Arrays.asList("全部来源与平台","玩伴小应用","FC 经典","网页应用"));
        for(int i=0;i<sources.size();i++){origins.add("source:"+sources.get(i));originNames.add(names.get(i));}
        add(origins.toArray(new String[0]),originNames.toArray(new String[0]));
        List<String> cats=new ArrayList<>();cats.add("");cats.addAll(categories);
        List<String> catNames=new ArrayList<>();catNames.add("全部分类");catNames.addAll(categories);
        add(cats.toArray(new String[0]),catNames.toArray(new String[0]));
        String[] devices=new String[DiscoveryFilter.LABELS.length];for(int i=0;i<devices.length;i++)devices[i]=""+i;
        add(devices,DiscoveryFilter.LABELS);
        add(new String[]{"0","1","2","3"},new String[]{"全部安装状态","已安装","未安装","可更新"});
        String[] current={s.type,s.origin,s.category,""+s.device,""+s.installed};
        for(int i=0;i<5;i++)chosen[i]=Math.max(0,Arrays.asList(values.get(i)).indexOf(current[i]));
        focus=0;visible=true;
    }
    private void add(String[] v,String[] l){values.add(v);labels.add(l);}
    DiscoveryFilter.Selection draft(){
        DiscoveryFilter.Selection s=new DiscoveryFilter.Selection();
        s.type=values.get(0)[chosen[0]];s.origin=values.get(1)[chosen[1]];s.category=values.get(2)[chosen[2]];
        s.device=chosen[3];s.installed=chosen[4];return s;
    }
    HostLayout.Box box(int index){
        float margin=tv?140:24, top=tv?122:50,row=tv?86:48;
        if(index<5)return new HostLayout.Box(margin,top+index*row,w-2*margin,tv?row-4:row);
        float gap=tv?24:12,bw=Math.min(tv?230:148,(w-2*margin-2*gap)/3);
        return new HostLayout.Box(w-margin-3*bw-2*gap+(index-5)*(bw+gap),h-(tv?100:54),bw,tv?60:48);
    }
    @Override public int count(){return 8;}
    @Override public int focus(){return focus;}
    @Override public void focus(int i){if(i>=0&&i<count()){focus=i;host.changed();}}
    @Override public boolean move(int dx,int dy){
        if(dy!=0)focus(Math.max(0,Math.min(7,focus+dy)));
        else if(focus<5&&dx!=0){int n=values.get(focus).length;chosen[focus]=(chosen[focus]+dx+n)%n;host.changed();}
        else if(dx!=0)focus(Math.max(5,Math.min(7,focus+dx)));
        return true;
    }
    @Override public boolean activate(int i){
        if(i<0||i>=count())return false;
        if(i<5){focus=i;return move(1,0);}
        if(i==5)host.dismiss();else if(i==6){Arrays.fill(chosen,0);host.changed();}else host.apply(draft());return true;
    }
    @Override public boolean back(){host.dismiss();return true;}
    @Override public int hit(float x,float y){if(!visible)return -1;for(int i=0;i<count();i++)if(box(i).hit(x,y))return i;return -1;}
    @Override public boolean scroll(float dy){return move(0,dy>0?1:-1);}
    void draw(Canvas c,boolean showFocus){
        if(!visible)return;
        paint.fill(c,0,0,w,h,0,0xff202d3b);
        paint.text(c,"筛选",tv?140:24,tv?80:32,tv?38:22,HostPaint.WHITE,true,w*.6f);
        String[] titles={"内容类型","来源与平台","主分类","操作设备","安装状态"};
        for(int i=0;i<5;i++){
            HostLayout.Box b=box(i);paint.fill(c,b.x,b.y,b.w,b.h,12,HostPaint.PANEL);
            paint.text(c,titles[i],b.x+16,b.cy()+(tv?8:5),tv?24:14,HostPaint.MUTED,false,b.w*.3f);
            paint.text(c,"‹  "+labels.get(i)[chosen[i]]+"  ›",b.x+b.w*.35f,b.cy()+(tv?8:5),tv?25:15,0xffbcebd6,true,b.w*.61f);
            if(showFocus&&focus==i)paint.ring(c,b,tv?3:2);
        }
        for(int i=5;i<8;i++)paint.button(c,box(i),new String[]{"取消","重置","查看结果"}[i-5],i==7,showFocus&&focus==i,tv);
    }
}
