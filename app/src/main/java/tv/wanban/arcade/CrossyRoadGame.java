package tv.wanban.arcade;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.KeyEvent;

/** One-step, remote-friendly road crossing endless game. */
final class CrossyRoadGame {
    private static final int COLS=12,CELL=54,LEFT=316,GROUND=490;
    private final Paint p=new Paint(3);
    private SharedPreferences prefs;
    private int x,progress,score,best;
    private boolean over;
    private long startAt;

    void setPreferences(SharedPreferences value){prefs=value;best=prefs==null?0:prefs.getInt("crossy_best",0);}
    void start(long now){x=COLS/2;progress=0;score=0;over=false;startAt=now;}
    boolean onKey(int key,long now){if(over){if(confirm(key))start(now);return true;}int nx=x,depth=progress;if(key==KeyEvent.KEYCODE_DPAD_UP)depth++;else if(key==KeyEvent.KEYCODE_DPAD_DOWN)depth=Math.max(0,depth-1);else if(key==KeyEvent.KEYCODE_DPAD_LEFT)nx=Math.max(0,x-1);else if(key==KeyEvent.KEYCODE_DPAD_RIGHT)nx=Math.min(COLS-1,x+1);else return false;x=nx;progress=depth;score=Math.max(score,progress);if(score>best){best=score;if(prefs!=null)prefs.edit().putInt("crossy_best",best).apply();}if(carHit(x,progress,now))over=true;return true;}
    void draw(Canvas c,long now){if(!over&&carHit(x,progress,now))over=true;p.setColor(0xff1b2b22);c.drawRoundRect(60,38,1220,682,24,24,p);p.setColor(0xff283b2c);c.drawRoundRect(100,138,1180,620,18,18,p);text(c,"天天过马路",95,88,29,0xff9cb69c,true);text(c,"方向键一步一步走    最高分 "+best,95,125,18,0xffbcb08b,false);int cam=progress;for(int row=cam-7;row<=cam+3;row++){float sy=GROUND+(cam-row)*CELL;if(sy<145||sy>615)continue;drawLane(c,row,sy,now);}
        float py=GROUND+CELL*.35f;p.setColor(0xffbcb08b);c.drawRoundRect(LEFT+x*CELL+10,py,LEFT+x*CELL+CELL-10,py+34,12,12,p);p.setColor(0xff26372a);c.drawCircle(LEFT+x*CELL+CELL/2f,py+8,4,p);text(c,"分数 "+score+"    最高 "+best,95,650,18,0xffafbfaf,false);if(over)overlay(c,"本局结束","本局 "+score+"    最高 "+best+"    OK 重开");}
    private void drawLane(Canvas c,int row,float y,long now){if(row<=0||Math.floorMod(row,5)==0||Math.floorMod(row,5)==1){p.setColor(0xff344b36);c.drawRect(100,y,1180,y+CELL,p);for(int i=0;i<3;i++){p.setColor(0xff71836b);c.drawCircle(150+i*390,y+20,4,p);}}else{p.setColor(0xff202922);c.drawRect(100,y,1180,y+CELL,p);p.setColor(0xff596354);for(int xx=120;xx<1160;xx+=130)c.drawRect(xx,y+CELL/2-2,xx+48,y+CELL/2+2,p);float[] cars=cars(row,now);for(float cx:cars){p.setColor(row%2==0?0xff9b8b70:0xff8b9d88);c.drawRoundRect(cx-30,y+8,cx+30,y+CELL-8,10,10,p);}}}
    private float[] cars(int row,long now){float speed=(row%2==0?95:-125)*(1+Math.min(0.45f,progress*.003f));int period=420+Math.floorMod(row*97,230);float shift=(now-startAt)*speed/1000f+Math.floorMod(row*151,period);float base=Math.floorMod((int)shift,period);return new float[]{LEFT+base-30,LEFT+base+period-30};}
    private boolean carHit(int playerX,int row,long now){if(row<=0||Math.floorMod(row,5)==0||Math.floorMod(row,5)==1)return false;float y=GROUND+CELL*.35f;float[] a=cars(row,now);float target=LEFT+playerX*CELL+CELL/2f;for(float car:a)if(Math.abs(car-target)<42)return true;return false;}
    private boolean confirm(int k){return k==KeyEvent.KEYCODE_DPAD_CENTER||k==KeyEvent.KEYCODE_ENTER||k==KeyEvent.KEYCODE_BUTTON_A;}
    private void text(Canvas c,String s,float x,float y,float z,int color,boolean bold){p.setColor(color);p.setTextSize(z);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));c.drawText(s,x,y,p);}
    private void overlay(Canvas c,String title,String subtitle){p.setColor(0xf0203026);c.drawRoundRect(340,255,940,460,20,20,p);p.setTextSize(34);p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));p.setColor(0xffced8cc);c.drawText(title,(1280-p.measureText(title))/2,330,p);p.setTextSize(20);p.setColor(0xff9cb69c);c.drawText(subtitle,(1280-p.measureText(subtitle))/2,390,p);}
}
