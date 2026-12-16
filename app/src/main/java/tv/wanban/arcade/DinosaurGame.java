package tv.wanban.arcade;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.KeyEvent;
import java.util.Random;

/** Original one-button TV runner, inspired by the simple jump-and-dodge genre. */
final class DinosaurGame {
    private static final int FLOOR=555;
    private final Random random=new Random();
    private boolean jumping,over;
    private float playerY,velocity,speed,obstacleX,obstacleW,obstacleH;
    private long lastFrame,nextObstacle;
    private int score,best;

    void start(long now){jumping=over=false;playerY=FLOOR;velocity=0;speed=4.0f;obstacleX=1390;obstacleW=42;obstacleH=64;score=0;lastFrame=now;nextObstacle=now+1200;}
    boolean onKey(int key,long now){if(key!=KeyEvent.KEYCODE_DPAD_CENTER&&key!=KeyEvent.KEYCODE_ENTER&&key!=KeyEvent.KEYCODE_BUTTON_A)return false;if(over){start(now);return true;}if(!jumping&&playerY>=FLOOR-1){jumping=true;velocity=-13.0f;}return true;}
    void draw(Canvas c,Paint p,long now){
        p.setColor(0xff1b2b22);c.drawRoundRect(60,38,1220,682,24,24,p);
        p.setColor(0xff14211a);c.drawRoundRect(100,140,1180,620,18,18,p);
        text(c,p,"小恐龙 · 一键跳跃",95,88,29,0xff9cb69c,true);
        text(c,p,"OK / A 跳跃    撞到障碍后 OK 重开",95,125,18,0xffafbfaf,false);
        text(c,p,"分数 "+score+"    最高 "+best+"    速度 "+(int)(speed*10),95,175,17,0xffbcb08b,false);
        p.setColor(0xff536653);p.setStrokeWidth(3);c.drawLine(125,FLOOR+2,1155,FLOOR+2,p);
        if(!over)update(p,now);
        drawDino(c,p,220,playerY);
        if(obstacleX>-20){p.setColor(0xff73866c);c.drawRoundRect(obstacleX,FLOOR-obstacleH,obstacleX+obstacleW,FLOOR,8,8,p);p.setColor(0xff85947a);c.drawRoundRect(obstacleX-12,FLOOR-obstacleH+20,obstacleX+obstacleW+12,FLOOR-obstacleH+33,6,6,p);}
        if(over)overlay(c,p,"本局结束","OK 再跑一次");
    }
    private void update(Paint p,long now){float dt=Math.min(.06f,Math.max(.01f,(now-lastFrame)/1000f));lastFrame=now;if(jumping){velocity+=31*dt;playerY+=velocity*dt*40;if(playerY>=FLOOR){playerY=FLOOR;velocity=0;jumping=false;}}speed=Math.min(8.0f,speed+.035f*dt);if(obstacleX>-900){obstacleX-=speed*dt*38;if(obstacleX<-60){score++;best=Math.max(best,score);obstacleX=-1000;obstacleW=35+random.nextInt(25);obstacleH=42+random.nextInt(35);nextObstacle=now+900+random.nextInt(1100);}}if(obstacleX<-900&&now>=nextObstacle)obstacleX=1190;if(obstacleX<270&&obstacleX+obstacleW>208&&playerY>FLOOR-70)over=true;}
    private void drawDino(Canvas c,Paint p,float x,float ground){p.setColor(0xff8fa98a);c.drawRoundRect(x,ground-56,x+45,ground-8,12,12,p);c.drawRoundRect(x+20,ground-77,x+57,ground-43,10,10,p);p.setColor(0xff202c21);c.drawCircle(x+46,ground-64,3,p);c.drawRect(x+8,ground-14,x+17,ground,p);c.drawRect(x+32,ground-14,x+41,ground,p);}
    private void text(Canvas c,Paint p,String s,float x,float y,float size,int color,boolean bold){p.setColor(color);p.setTextSize(size);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));c.drawText(s,x,y,p);}
    private void overlay(Canvas c,Paint p,String title,String hint){p.setColor(0xf0203026);c.drawRoundRect(350,270,930,450,20,20,p);p.setTextSize(33);p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));p.setColor(0xffced8cc);c.drawText(title,(1280-p.measureText(title))/2,340,p);p.setTextSize(20);p.setColor(0xff9cb69c);c.drawText(hint,(1280-p.measureText(hint))/2,400,p);}
}
