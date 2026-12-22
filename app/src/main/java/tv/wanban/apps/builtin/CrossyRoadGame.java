package tv.wanban.apps.builtin;

import static tv.wanban.sdk.GamePalette.*;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.KeyEvent;
import tv.wanban.sdk.GamePalette;

/** One-step, remote-friendly road crossing endless game. */
public final class CrossyRoadGame {
    private static final int COLS=12,CELL=80,LEFT=160,GROUND=510;
    private final Paint p=new Paint(3);
    private SharedPreferences prefs;
    private int x,progress,score,best;
    private boolean over;
    private long startAt,endedAt;

    void setPreferences(SharedPreferences value){prefs=value;best=prefs==null?0:prefs.getInt("crossy_best",0);}
    public void start(long now){x=COLS/2;progress=0;score=0;over=false;startAt=now;endedAt=0;}
    public boolean onKey(int key,long now){if(over){if(confirm(key))start(now);return true;}int nx=x,depth=progress;if(key==KeyEvent.KEYCODE_DPAD_UP)depth++;else if(key==KeyEvent.KEYCODE_DPAD_DOWN)depth=Math.max(0,depth-1);else if(key==KeyEvent.KEYCODE_DPAD_LEFT)nx=Math.max(0,x-1);else if(key==KeyEvent.KEYCODE_DPAD_RIGHT)nx=Math.min(COLS-1,x+1);else return false;x=nx;progress=depth;score=Math.max(score,progress);if(score>best){best=score;if(prefs!=null)prefs.edit().putInt("crossy_best",best).apply();}if(carHit(x,progress,now)){over=true;endedAt=now;}return true;}
    void draw(Canvas c,long now,boolean running){
        if(running&&!over&&carHit(x,progress,now)){over=true;endedAt=now;}
        if(over)now=endedAt;
        p.setColor(BACKGROUND);c.drawRect(0,0,1280,720,p);
        c.save();c.clipRect(0,90,1280,654);
        for(int row=progress-2;row<=progress+7;row++)drawLane(c,row,GROUND+(progress-row)*CELL,now);
        float py=GROUND+20;
        p.setColor(ACCENT);c.drawRoundRect(LEFT+x*CELL+12,py,LEFT+x*CELL+CELL-12,py+42,12,12,p);
        p.setColor(BACKGROUND);c.drawCircle(LEFT+x*CELL+CELL/2f,py+10,4,p);
        c.restore();
        text(c,"天天过马路",40,56,28,PRIMARY,true);
        text(c,"分数 "+score+" · 最高 "+best,760,55,21,ACCENT,false);
        text(c,"方向键 / WASD 一步一格 · P / 菜单暂停 · Esc / 返回回大厅",40,690,18,TEXT_MUTED,false);
        if(over)overlay(c,"本局结束","本局 "+score+" · 最高 "+best+" · OK / Enter 重开");
    }
    private boolean safe(int row){return row<=0||Math.floorMod(row,5)==0||Math.floorMod(row,5)==1;}
    private void drawLane(Canvas c,int row,float y,long now){
        if(safe(row)){
            p.setColor(SURFACE_ELEVATED);c.drawRect(0,y,1280,y+CELL,p);
            p.setColor(OUTLINE);for(int i=0;i<5;i++)c.drawCircle(60+i*275,y+24,4,p);
        }else{
            p.setColor(SURFACE);c.drawRect(0,y,1280,y+CELL,p);
            p.setColor(OUTLINE);for(int xx=20;xx<1280;xx+=130)c.drawRect(xx,y+CELL/2-2,xx+48,y+CELL/2+2,p);
            for(float cx:cars(row,now)){p.setColor(row%2==0?ACCENT:OUTLINE);c.drawRoundRect(cx-37,y+14,cx+37,y+CELL-14,10,10,p);}
        }
    }
    private float[] cars(int row,long now){
        float speed=(row%2==0?95:-115)*(1+Math.min(.35f,row*.002f));
        int period=500+Math.floorMod(row*97,230);
        double shift=(now-startAt)*speed/1000d+Math.floorMod(row*151,period);
        float base=(float)(shift-Math.floor(shift/period)*period);
        float[] cars=new float[5];for(int i=0;i<cars.length;i++)cars[i]=base+(i-1)*period;
        return cars;
    }
    private boolean carHit(int playerX,int row,long now){
        if(safe(row))return false;
        float target=LEFT+playerX*CELL+CELL/2f;
        for(float car:cars(row,now))if(Math.abs(car-target)<65)return true;
        return false;
    }
    private boolean confirm(int k){return k==KeyEvent.KEYCODE_DPAD_CENTER||k==KeyEvent.KEYCODE_ENTER||k==KeyEvent.KEYCODE_BUTTON_A;}
    private void text(Canvas c,String s,float x,float y,float z,int color,boolean bold){p.setColor(color);p.setTextSize(z);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));c.drawText(s,x,y,p);}
    private void overlay(Canvas c,String title,String subtitle){p.setColor(SCRIM);c.drawRoundRect(340,255,940,460,20,20,p);p.setTextSize(34);p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));p.setColor(TEXT_PRIMARY);c.drawText(title,(1280-p.measureText(title))/2,330,p);p.setTextSize(20);p.setColor(PRIMARY);c.drawText(subtitle,(1280-p.measureText(subtitle))/2,390,p);}
}
