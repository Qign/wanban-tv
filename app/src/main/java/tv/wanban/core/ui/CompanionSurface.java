package tv.wanban.core.ui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import java.util.ArrayList;
import java.util.List;
import tv.wanban.service.pad.QrCode;

/** One geometry for drawing, scrolling and touch; actions keep their existing semantic IDs. */
public final class CompanionSurface {
    public static final int BACK=100000;
    public static final int HEADER=100010;
    public static final class Row {
        public final int id;
        public final String title,detail,value;
        public final boolean enabled,selected;
        public Row(int id,String title,String detail,String value,boolean enabled,boolean selected) {
            this.id=id;this.title=title;this.detail=detail;this.value=value;this.enabled=enabled;this.selected=selected;
        }
        public Row(int id,String title,String value) { this(id,title,"",value,true,false); }
    }
    public final List<Row> nav=new ArrayList<>(),rows=new ArrayList<>();
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TvHeader tvHeader=new TvHeader();
    public CompanionLayout layout;
    private float navScroll,scroll;
    private int previousFocus=-1;
    private String key="";
    private boolean leftPane,showFocus;
    private final List<CompanionLayout.Box> keys=new ArrayList<>();
    private float keyScroll,keyMax,keyTop;
    private int keyFocus=-1;
    private static final class Placed {
        final Row row; final CompanionLayout.Box box;
        Placed(Row row, CompanionLayout.Box box) { this.row=row; this.box=box; }
    }
    private final List<Placed> placed=new ArrayList<>();
    private final List<CompanionLayout.Box> plates=new ArrayList<>();
    public void plate(CompanionLayout.Box b){plates.add(b);}
    public int moved(int focus,int dx,int dy){
        CompanionLayout.Box origin=null;for(Placed item:placed)if(item.row.id==focus)origin=item.box;
        if(origin==null)return focus;float best=Float.MAX_VALUE;int next=focus;
        for(Placed item:placed){if(!item.row.enabled||item.row.id<0||item.row.id==focus)continue;
            float vx=item.box.x+item.box.w/2-origin.x-origin.w/2,vy=item.box.y+item.box.h/2-origin.y-origin.h/2;
            float along=dx!=0?vx*dx:vy*dy,cross=dx!=0?Math.abs(vy):Math.abs(vx);
            if(along<=1)continue;float score=along+cross*3;if(score<best){best=score;next=item.row.id;}}
        return next;
    }
    private boolean sources,document;
    private final java.util.Set<Row> headings=new java.util.HashSet<>();
    private float bodyX,bodyTop,bodyBottom,bodyWidth,bodyRow;
    private String sourceSummary="";
    private CompanionLayout.Box modal;
    public void bodyArea(float x,float y,float w,float bottom,float rowHeight) { bodyX=x;bodyTop=y;bodyWidth=w;bodyBottom=bottom;bodyRow=rowHeight; }
    public void place(int id,String title,String detail,String value,boolean enabled,boolean selected,CompanionLayout.Box box) {
        placed.add(new Placed(new Row(id,title,detail,value,enabled,selected),box));
    }
    public void card(Canvas c,CompanionLayout.Box b) { fill(c,b.x,b.y,b.w,b.h,0xff243240); }
    public void progress(Canvas c,float x,float y,float w,float ratio) {
        fill(c,x,y,w,4,0xff3b4b5c);if(ratio>0)fill(c,x,y,w*Math.min(1,ratio),4,0xffb4ccdf);
    }
    private boolean settingsHome() { return !nav.isEmpty() && key.startsWith("settings-"); }
    public void begin(String next,float w,float h,boolean tv,boolean navigation) {
        if(!key.equals(next)){scroll=0;keyScroll=0;keyFocus=-1;previousFocus=-1;key=next;}
        layout=new CompanionLayout(w,h,tv,navigation);nav.clear();rows.clear();keys.clear();placed.clear();plates.clear();sources=false;modal=null;document=false;headings.clear();
        bodyX=layout.rightX;bodyWidth=layout.rightWidth;bodyTop=layout.top;bodyBottom=layout.bottom;bodyRow=layout.row;
    }
    public void sourcePage(String summary, boolean removable) {
        sources=true;sourceSummary=summary;bodyX=layout.rightX+(layout.tv?37.333f:0);bodyWidth=layout.width-layout.margin-bodyX;
        bodyTop=layout.top+(layout.tv?160:116);bodyRow=layout.tv?74.667f:62;
        bodyBottom=layout.bottom-(removable?(layout.tv?72:56):0);
    }
    public CompanionLayout.Box sourceTab(int index) {
        float gap=layout.tv?12:6,w=Math.min(layout.tv?154.667f:140,(bodyWidth-2*gap)/3);
        return new CompanionLayout.Box(bodyX+index*(w+gap),layout.top-(layout.tv?9.333f:0),w,layout.tv?40:48);
    }
    public CompanionLayout.Box sourceAction(int index) {
        float gap=layout.tv?16:8,w=Math.min(layout.tv?197.333f:160,(bodyWidth-gap)/2);
        return new CompanionLayout.Box(bodyX+index*(w+gap),layout.top+(layout.tv?54.667f:56),w,48);
    }
    public CompanionLayout.Box sourceDelete() {
        float w=Math.min(bodyWidth,layout.tv?197.333f:180);
        return new CompanionLayout.Box(bodyX+bodyWidth-w,layout.bottom-48,w,48);
    }
    public void place(int id,String title,boolean selected,CompanionLayout.Box box) {
        placed.add(new Placed(new Row(id,title,"","",true,selected),box));
    }
    public void modal(CompanionLayout.Box box) { modal=box; }
    /** Continuous reading surface; only placed actions draw a plate. */
    public void document() { document=true; }
    private float bodyGap() { return document?0:layout.gap; }
    private CompanionLayout.Box body(int index) { return new CompanionLayout.Box(bodyX,bodyTop+index*(bodyRow+bodyGap())-scroll,bodyWidth,bodyRow); }
    private float bodyMax() {return Math.max(0,rows.size()*(bodyRow+bodyGap())-bodyGap()-(bodyBottom-bodyTop));}
    private float revealBody(int index) {
        if(index<0)return Math.max(0,Math.min(bodyMax(),scroll));
        float y=index*(bodyRow+bodyGap());
        return Math.max(0,Math.min(bodyMax(),Math.max(y+bodyRow-(bodyBottom-bodyTop),Math.min(y,scroll))));
    }
    public CompanionLayout.Box header(int index) {
        CompanionLayout.Box b=index<3?TvHeader.tab(index):index==3?TvHeader.music(false):TvHeader.search();
        return new CompanionLayout.Box(b.x/1.5f,b.y/1.5f,b.w/1.5f,b.h/1.5f);
    }
    public void row(int id,String title,String detail,String value,boolean enabled,boolean selected) { rows.add(new Row(id,title,detail,value,enabled,selected)); }
    public void row(int id,String title,String value) { rows.add(new Row(id,title,value)); }
    public void pointer(float x,float y) { leftPane=layout!=null && !nav.isEmpty() && x<layout.rightX; }
    public boolean scroll(float dy) {
        if(layout==null)return false;
        if(key.startsWith("keyboard-")){keyScroll=Math.max(0,Math.min(keyMax,keyScroll+dy));return true;}
        if(leftPane){navScroll=Math.max(0,Math.min(layout.maxScroll(nav.size()),navScroll+dy));}
        else scroll=Math.max(0,Math.min(bodyMax(),scroll+dy));
        return true;
    }
    public int hit(float x,float y) {
        if(layout==null || x<0 || y<0 || x>=layout.width || y>=layout.height)return -1;
        pointer(x,y);
        if(settingsHome()&&layout.tv){for(int i=0;i<5;i++)if(header(i).hit(x,y))return HEADER+i;}
        else if(modal==null&&layout.back.hit(x,y))return BACK;
        for(Placed p:placed)if(p.row.enabled&&p.box.hit(x,y))return p.row.id;
        if(y<layout.top || y>=layout.bottom)return -1;
        if(y>=keyTop)for(int i=0;i<keys.size();i++)if(keys.get(i).hit(x,y))return i;
        for(int i=0;i<nav.size();i++)if(layout.nav(i,navScroll).hit(x,y))return nav.get(i).id;
        if(y>=bodyTop&&y<bodyBottom)for(int i=0;i<rows.size();i++)if(body(i).hit(x,y))return rows.get(i).enabled?rows.get(i).id:-1;
        return -1;
    }
    public void draw(Canvas c,String title,String subtitle,int focus,boolean focusVisible) {
        showFocus=focusVisible;
        p.setShader(new LinearGradient(0,0,0,layout.height,0xff202b39,0xff10161e,Shader.TileMode.CLAMP));
        c.drawRect(0,0,layout.width,layout.height,p);p.setShader(null);
        if(focus!=previousFocus){
            for(int i=0;i<nav.size();i++)if(nav.get(i).id==focus){navScroll=layout.reveal(i,navScroll,nav.size());leftPane=true;}
            for(int i=0;i<rows.size();i++)if(rows.get(i).id==focus){scroll=revealBody(i);leftPane=false;}
            previousFocus=focus;
        }
        scroll=revealBody(-1);navScroll=layout.reveal(-1,navScroll,nav.size());
        CompanionLayout.Box b=layout.back;
        if(modal!=null){
            p.setColor(0xb30b1119);c.drawRect(0,0,layout.width,layout.height,p);
            fill(c,modal.x,modal.y,modal.w,modal.h,0xff263341);
            text(c,title,modal.x+32,modal.y+54,28,UiTokens.Colors.TEXT_PRIMARY,modal.w-64,true);
            if(document)text(c,subtitle,modal.x+32,modal.y+94,layout.tv?20:16,UiTokens.Colors.TEXT_SECONDARY,modal.w-64,false);
        }else if(settingsHome()&&layout.tv){
            drawHeader(c,focus);text(c,"设置",layout.margin,170,34,UiTokens.Colors.TEXT_PRIMARY,layout.leftWidth,true);
        }else{
            fill(c,b.x,b.y,b.w,b.h,UiTokens.Colors.BG_SURFACE_ALT);
            text(c,"‹",b.x+b.w*.32f,b.y+b.h*.73f,layout.tv?28:26,UiTokens.Colors.TEXT_PRIMARY,b.w-10,false);
            text(c,title,layout.tv?128:b.x+b.w+16,b.y+b.h*.77f,layout.tv?29.333f:23,UiTokens.Colors.TEXT_PRIMARY,layout.width-b.x-b.w-(layout.tv?200:60),true);
            if(layout.tv)rightText(c,new java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(new java.util.Date()),layout.width-44,73,21.333f,UiTokens.Colors.TEXT_PRIMARY,100);
        }
        if(modal==null)text(c,subtitle,bodyX,layout.top-(layout.tv?36:12),layout.tv?22:14,UiTokens.Colors.TEXT_SECONDARY,bodyWidth,false);
        for(CompanionLayout.Box plate:plates)card(c,plate);
        c.save();c.clipRect(0,layout.top-5,layout.width,layout.bottom+4);
        for(int i=0;i<nav.size();i++)drawRow(c,nav.get(i),layout.nav(i,navScroll),focus);
        c.restore();
        c.save();c.clipRect(bodyX-5,bodyTop-5,layout.width,bodyBottom+4);
        for(int i=0;i<rows.size();i++)drawRow(c,rows.get(i),body(i),focus);
        c.restore();
        for(Placed item:placed)drawRow(c,item.row,item.box,focus);
        if(sources&&layout.tv)text(c,sourceSummary,bodyX,bodyTop-24,16,UiTokens.Colors.TEXT_SECONDARY,bodyWidth,false);
    }
    private void drawHeader(Canvas c,int focus) {
        String time=new java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(new java.util.Date());
        c.save();c.scale(1/1.5f,1/1.5f);
        tvHeader.draw(c,2,showFocus?focus-HEADER:-1,0xff46596d,1,false,"",false,time);
        c.restore();
    }
    private void drawNavIcon(Canvas c,int index,float x,float y,int color) {
        p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.5f);
        if(index==0){for(int i=0;i<3;i++){float a=x+4+i*6;c.drawLine(a,y-8,a,y+8,p);c.drawLine(a-3,y+(i-1)*4,a+3,y+(i-1)*4,p);}}
        else if(index==1){c.drawRoundRect(x,y-6,x+22,y+8,4,4,p);c.drawLine(x+4,y+1,x+10,y+1,p);c.drawLine(x+7,y-2,x+7,y+4,p);c.drawCircle(x+16,y-1,1,p);c.drawCircle(x+18,y+3,1,p);}
        else if(index==2){for(int i=0;i<2;i++){c.drawRect(x+2,y-8+i*10,x+19,y-1+i*10,p);c.drawCircle(x+6,y-4.5f+i*10,1,p);}}
        else if(index==3){c.drawCircle(x+10,y,8,p);c.drawLine(x+16,y-9,x+18,y-2,p);c.drawLine(x+18,y-2,x+11,y-3,p);}
        else{c.drawRect(x+3,y-6,x+18,y+9,p);c.drawRect(x+8,y-10,x+13,y-4,p);}
        p.setStyle(Paint.Style.FILL);
    }
    private boolean placed(Row row) {for(Placed item:placed)if(item.row==row)return true;return false;}
    private void rightText(Canvas c,String value,float right,float baseline,float size,int color,float width) {
        p.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));p.setTextSize(size);
        float shown=Math.min(width,p.measureText(value));text(c,value,right-shown,baseline,size,color,shown,false);
    }
    private void drawRow(Canvas c,Row r,CompanionLayout.Box b,int focus) {
        if(b.y+b.h<=(document&&rows.contains(r)?bodyTop:layout.top)-16 || b.y>=(document&&rows.contains(r)?bodyBottom:layout.bottom))return;
        if(document&&rows.contains(r)) {
            boolean heading=headings.contains(r);
            text(c,r.title,b.x,b.y+b.h*.76f,layout.tv?(heading?22:18):(heading?18:16),
                    heading?UiTokens.Colors.TEXT_PRIMARY:UiTokens.Colors.TEXT_SECONDARY,b.w,heading);
            return;
        }
        boolean navigation=nav.contains(r),focused=showFocus&&r.id==focus&&r.enabled;
        boolean light=focused||r.selected;
        int base=navigation?0xff394657:0xff2e3c4c;
        if(document&&placed(r))base=0xffebf1f8;
        if(!navigation||light)fill(c,b.x,b.y,b.w,b.h,light?UiTokens.tintSurface(base,focused?.14f:.09f):base);
        int color=r.enabled?UiTokens.Colors.TEXT_PRIMARY:UiTokens.Colors.TEXT_SECONDARY;
        if(document&&placed(r))color=0xff263341;
        float size=layout.tv?21:16,pad=layout.tv?24:16;
        boolean detail=r.detail!=null&&!r.detail.isEmpty()&&(!settingsHome()||!layout.tv||sources);
        float valueWidth=r.value==null||r.value.isEmpty()?0:Math.min(b.w*.42f,layout.tv?280:215);
        float navIcon=navigation&&layout.tv?28:0;
        if(navIcon>0)drawNavIcon(c,r.id,b.x+pad,b.y+b.h*.5f,color);
        boolean button=placed(r)&&!detail&&(r.value==null||r.value.isEmpty());
        if(button){
            p.setTypeface(Typeface.create("sans-serif",light?Typeface.BOLD:Typeface.NORMAL));p.setTextSize(size);
            float width=Math.min(b.w-24,p.measureText(r.title));text(c,r.title,b.x+(b.w-width)/2,b.y+b.h*.64f,size,color,width,light);
        }else text(c,r.title,b.x+pad+navIcon,b.y+(detail?b.h*.43f:b.h*.62f),size,color,b.w-2*pad-valueWidth-navIcon,light);
        if(detail)text(c,r.detail,b.x+pad,b.y+b.h*.80f,layout.tv?16:12,UiTokens.Colors.TEXT_SECONDARY,b.w-2*pad,false);
        boolean switchControl=settingsHome()&&layout.tv&&!sources&&!navigation&&("开启".equals(r.value)||"关闭".equals(r.value));
        float right=b.x+b.w-pad;
        if(switchControl){
            boolean on="开启".equals(r.value);float sw=58.667f,sh=26.667f,sy=b.y+(b.h-sh)/2;
            fill(c,right-sw,sy,sw,sh,on?0xff638477:0xff526176);
            p.setColor(on?0xfff1f7f5:0xffb1c1d2);c.drawCircle(right-sw+(on?sw-14:14),sy+sh/2,10.667f,p);right-=sw+20;
        }else if(settingsHome()&&layout.tv&&!sources&&!navigation){
            p.setColor(UiTokens.Colors.TEXT_SECONDARY);p.setStrokeWidth(1.5f);
            c.drawLine(right-6,b.y+b.h/2-6,right,b.y+b.h/2,p);c.drawLine(right,b.y+b.h/2,right-6,b.y+b.h/2+6,p);right-=30;
        }
        if(valueWidth>0)rightText(c,r.value,right,b.y+(detail?b.h*.43f:b.h*.62f),layout.tv?18:14,
                UiTokens.Colors.TEXT_SECONDARY,valueWidth);
        if(showFocus && r.id==focus && r.enabled)ring(c,b);
    }
    public void ring(Canvas c,CompanionLayout.Box b) {
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(layout.tv?3:2);p.setColor(0xfff4f7fb);
        float radius=(layout.tv?18:14)+3;
        c.drawRoundRect(b.x-3,b.y-3,b.x+b.w+3,b.y+b.h+3,radius,radius,p);p.setStyle(Paint.Style.FILL);
    }
    public void fill(Canvas c,float x,float y,float w,float h,int color) {
        p.setStyle(Paint.Style.FILL);p.setColor(color);c.drawRoundRect(x,y,x+w,y+h,layout.tv?18:14,layout.tv?18:14,p);
    }
    public void text(Canvas c,String s,float x,float baseline,float size,int color,float width,boolean bold) {
        p.setStyle(Paint.Style.FILL);p.setColor(color);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        p.setTextSize(size);p.setTextAlign(Paint.Align.LEFT);s=s==null?"":s;
        if(p.measureText(s)>width){int n=p.breakText(s,true,Math.max(0,width-p.measureText("…")),null);
            if(n>0&&Character.isHighSurrogate(s.charAt(n-1)))n--;s=s.substring(0,n)+"…";}
        c.drawText(s,x,baseline,p);
    }
    public void qr(Canvas c,QrCode code,String pending,float x,float y,float size) {
        fill(c,x,y,size,size,0xfff8fafc);
        if(code==null){text(c,pending,x+10,y+size/2,layout.tv?17:13,0xff334155,size-20,false);return;}
        int n=code.size();float cell=size/(n+8);p.setColor(0xff0a0c11);p.setStyle(Paint.Style.FILL);
        for(int r=0;r<n;r++)for(int col=0;col<n;col++)if(code.get(col,r))
            c.drawRect(x+(col+4)*cell,y+(r+4)*cell,x+(col+5)*cell+.2f,y+(r+5)*cell+.2f,p);
    }
    public void documentParagraph(String value,boolean heading) {
        if(value==null||value.isEmpty())return;
        if(heading&&!rows.isEmpty())row(-1,"","","",false,false);
        p.setTextSize(layout.tv?(heading?22:18):(heading?18:16));
        p.setTypeface(Typeface.create("sans-serif",heading?Typeface.BOLD:Typeface.NORMAL));
        for(String line:value.split("\n",-1)){
            String rest=line;
            while(!rest.isEmpty()){
                int n=Math.max(1,p.breakText(rest,true,bodyWidth,null));
                if(n<rest.length()&&Character.isHighSurrogate(rest.charAt(n-1)))n=n>1?n-1:Math.min(2,rest.length());
                Row row=new Row(-1,rest.substring(0,n),"","",false,false);rows.add(row);
                if(heading)headings.add(row);rest=rest.substring(n);
            }
        }
    }
    public void paragraph(String value) {
        if(value==null)return;
        p.setTextSize(layout.tv?21:16);p.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
        for(String line:value.split("\n",-1)){
            String rest=line;
            while(!rest.isEmpty()){
                int n=Math.max(1,p.breakText(rest,true,layout.rightWidth-(layout.tv?48:32),null));
                if(n<rest.length()&&Character.isHighSurrogate(rest.charAt(n-1)))n=Math.max(2,n-1);
                row(-1,rest.substring(0,n),"","",false,false);rest=rest.substring(n);
            }
        }
    }
    public void keyboard(Canvas c,String[][] labels,int focus,boolean focusVisible){keyboard(c,labels,focus,focusVisible,layout.rightWidth);}
    public void keyboard(Canvas c,String[][] labels,int focus,boolean focusVisible,float keyboardWidth){
        float gap=layout.tv?10:4,h=48,step=h+gap,keyboardTop=layout.tv?214:126;
        keyTop=keyboardTop;
        keyMax=Math.max(0,labels.length*step-gap-(layout.bottom-keyboardTop));
        int index=0,selectedRow=0;
        for(int r=0;r<labels.length;r++)for(String ignored:labels[r]){if(index++==focus)selectedRow=r;}
        if(keyFocus!=focus){keyScroll=Math.max(0,Math.min(keyMax,Math.max(selectedRow*step+h-(layout.bottom-keyboardTop),Math.min(selectedRow*step,keyScroll))));keyFocus=focus;}
        c.save();c.clipRect(0,keyboardTop-4,layout.width,layout.bottom+4);index=0;
        for(int r=0;r<labels.length;r++){
            float width=(keyboardWidth-gap*(labels[r].length-1))/labels[r].length;
            for(int col=0;col<labels[r].length;col++){
                CompanionLayout.Box b=new CompanionLayout.Box(layout.rightX+col*(width+gap),keyboardTop+r*step-keyScroll,width,h);
                keys.add(b);fill(c,b.x,b.y,b.w,b.h,UiTokens.Colors.BG_SURFACE_ALT);
                text(c,"⌫".equals(labels[r][col])?"删除":labels[r][col],b.x+10,b.y+h*.65f,layout.tv?22:16,UiTokens.Colors.TEXT_PRIMARY,b.w-16,false);
                if(index==focus&&focusVisible)ring(c,b);index++;
            }
        }
        c.restore();
    }
}
