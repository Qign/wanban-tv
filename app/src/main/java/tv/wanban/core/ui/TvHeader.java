package tv.wanban.core.ui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;

/** UIv2.1 header in 1920 x 1080 design units, shared by hall and settings. */
public final class TvHeader {
    public static final CompanionLayout.Box NAV = new CompanionLayout.Box(730,62,456,72);
    public static CompanionLayout.Box tab(int index) {
        return new CompanionLayout.Box(730+150*index,62,index==2?156:150,72);
    }
    public static CompanionLayout.Box pill(int index) {
        return new CompanionLayout.Box(738+150*index,70,140,56);
    }
    public static CompanionLayout.Box music(boolean expanded) {
        return new CompanionLayout.Box(expanded?1222:1438,66,expanded?280:64,64);
    }
    public static CompanionLayout.Box search() { return new CompanionLayout.Box(1520,66,64,64); }

    private static final int WHITE=0xfff4f8fd, MUTED=0xffb7c0cc;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);

    public void draw(Canvas c,int active,int focus,int selected,float font,boolean expanded,
                     String title,boolean playing,String time) {
        round(c,112,74,44,44,12,0xffeef3f8);
        p.setColor(0xff25303c);p.setStrokeWidth(4);p.setStyle(Paint.Style.STROKE);
        float[] x={121,125,132,139,144},y={88,104,94,104,88};
        for(int i=1;i<x.length;i++)c.drawLine(x[i-1],y[i-1],x[i],y[i],p);
        text(c,"玩伴",174,106,34,WHITE,true,false,font,240);
        round(c,NAV.x,NAV.y,NAV.w,NAV.h,36,0x992a303b);
        outline(c,NAV.x,NAV.y,NAV.w,NAV.h,36,1,0x14ffffff);
        String[] labels={"我的","市场","设置"};
        for(int i=0;i<3;i++) {
            CompanionLayout.Box b=pill(i);
            if(i==active)round(c,b.x,b.y,b.w,b.h,28,selected);
            text(c,labels[i],b.x+b.w/2,108,28,i==active?WHITE:MUTED,i==active,true,font,b.w-12);
            if(focus==i)outline(c,b.x-6,b.y-6,b.w+12,b.h+12,34,4,WHITE);
        }
        CompanionLayout.Box m=music(expanded),s=search();
        round(c,m.x,m.y,m.w,m.h,32,0xff252e39);
        outline(c,m.x,m.y,m.w,m.h,32,1,0x14ffffff);
        float nx=m.x+32,cy=98;
        p.setColor(WHITE);p.setStrokeWidth(2.5f);p.setStyle(Paint.Style.STROKE);
        c.drawLine(nx-5,cy+7,nx-5,cy-8,p);c.drawLine(nx-5,cy-8,nx+8,cy-11,p);
        c.drawLine(nx+8,cy-11,nx+8,cy+4,p);c.drawLine(nx-5,cy-3,nx+8,cy-6,p);
        p.setStyle(Paint.Style.FILL);c.drawCircle(nx-8,cy+8,4,p);c.drawCircle(nx+5,cy+5,4,p);
        if(expanded) {
            text(c,title,m.x+62,106,24,WHITE,false,false,font,m.w-118);
            for(int i=0;i<(playing?3:2);i++) {
                float h=playing&&i==1?25:16;
                round(c,m.x+m.w-36+i*8,cy-h/2,4,h,2,playing?0xff99ddc7:MUTED);
            }
        }
        if(focus==3)outline(c,m.x-4,m.y-4,m.w+8,m.h+8,36,4,WHITE);
        round(c,s.x,s.y,s.w,s.h,32,0xff252e39);
        outline(c,s.x,s.y,s.w,s.h,32,1,0x14ffffff);
        p.setColor(WHITE);p.setStrokeWidth(2.5f);p.setStyle(Paint.Style.STROKE);
        c.drawCircle(1550,96,8.5f,p);c.drawLine(1556,102,1563,109,p);
        if(focus==4)outline(c,s.x-4,s.y-4,s.w+8,s.h+8,36,4,WHITE);
        text(c,time,1856,110,32,0xffe4e9f1,false,false,font,132,true);
        p.setStyle(Paint.Style.FILL);
    }
    private void round(Canvas c,float x,float y,float w,float h,float r,int color) {
        p.setStyle(Paint.Style.FILL);p.setColor(color);c.drawRoundRect(x,y,x+w,y+h,r,r,p);
    }
    private void outline(Canvas c,float x,float y,float w,float h,float r,float stroke,int color) {
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(stroke);p.setColor(color);
        c.drawRoundRect(x,y,x+w,y+h,r,r,p);p.setStyle(Paint.Style.FILL);
    }
    private void text(Canvas c,String value,float x,float y,float size,int color,boolean bold,
                      boolean center,float font,float width) {
        text(c,value,x,y,size,color,bold,center,font,width,false);
    }
    private void text(Canvas c,String value,float x,float y,float size,int color,boolean bold,
                      boolean center,float font,float width,boolean right) {
        String s=value==null?"":value;
        p.setStyle(Paint.Style.FILL);p.setColor(color);p.setTextSize(size*font);
        p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        p.setTextAlign(right?Paint.Align.RIGHT:center?Paint.Align.CENTER:Paint.Align.LEFT);
        if(p.measureText(s)>width) {
            int n=p.breakText(s,true,Math.max(0,width-p.measureText("…")),null);
            if(n>0&&Character.isHighSurrogate(s.charAt(n-1)))n--;
            s=s.substring(0,n)+"…";
        }
        c.drawText(s,x,y,p);
    }
}
