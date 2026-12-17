package tv.wanban.arcade;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.KeyEvent;
import java.util.Random;

/** Single-screen remote runner: jump ground cactus, duck under low flyers. */
final class DinosaurGame {
    private static final int FLOOR=610;
    private final Random random=new Random();
    private boolean jumping,over,duckHeld;
    private int jumpsUsed;
    private float playerY,velocity,speed,obstacleX,obstacleW,obstacleH;
    private int obstacleType; // 0 ground cactus, 1 low flying hazard
    private long lastFrame,nextObstacle,duckUntil;
    private int score,best;

    void start(long now){
        jumping=over=duckHeld=false;jumpsUsed=0;playerY=FLOOR;velocity=0;speed=4.0f;
        obstacleX=1390;obstacleW=42;obstacleH=64;obstacleType=0;
        score=0;lastFrame=now;nextObstacle=now+1000;duckUntil=0;
    }
    boolean onKey(int key,long now){
        if(over){if(confirm(key))start(now);return true;}
        if(key==KeyEvent.KEYCODE_DPAD_DOWN){duckHeld=true;duckUntil=Math.max(duckUntil,now+520);return true;}
        if(!confirm(key))return false;
        // A second press while airborne performs a double jump. This gives the
        // remote player a reliable way to clear tall or closely spaced hazards.
        if(!jumping&&playerY>=FLOOR-1){jumping=true;jumpsUsed=1;velocity=-16.0f;}
        else if(jumping&&jumpsUsed<2){jumpsUsed=2;velocity=-14.0f;}
        return true;
    }
    boolean onKeyUp(int key,long now){
        if(key!=KeyEvent.KEYCODE_DPAD_DOWN)return false;
        duckHeld=false;duckUntil=Math.max(duckUntil,now+420);return true;
    }
    boolean isDucking(long now){return duckHeld||now<duckUntil;}
    void draw(Canvas c,Paint p,long now,boolean running){
        p.setColor(0xff14211a);c.drawRect(0,0,1280,720,p);
        text(c,p,"小恐龙",40,56,28,0xff9cb69c,true);
        text(c,p,"分数 "+score+" · 最高 "+best,760,55,21,0xffbcb08b,false);
        text(c,p,"上 / W / OK 跳跃（空中再按一次可二段跳） · 下键下蹲躲飞行障碍",40,90,19,0xffafbfaf,false);
        text(c,p,"空格 / Enter 跳跃 · 鼠标左键跳跃 · P 暂停 · Esc / 返回回大厅",40,690,18,0xffafbfaf,false);
        p.setColor(0xff536653);p.setStrokeWidth(3);c.drawLine(0,FLOOR+2,1280,FLOOR+2,p);
        if(running&&!over)update(p,now);else lastFrame=now;
        drawDino(c,p,220,playerY,isDucking(now));
        drawObstacle(c,p);
        if(over)overlay(c,p,"本局结束","OK / Enter 再跑一次");
    }
    private void update(Paint p,long now){
        float dt=Math.min(.06f,Math.max(0,(now-lastFrame)/1000f));lastFrame=now;
        if(jumping){velocity+=27*dt;playerY+=velocity*dt*40;if(playerY>=FLOOR){playerY=FLOOR;velocity=0;jumping=false;jumpsUsed=0;}}
        speed=Math.min(8.0f,speed+.035f*dt);
        if(obstacleX>-900){
            obstacleX-=speed*dt*38;
            if(obstacleX<-60){score++;best=Math.max(best,score);obstacleX=-1000;spawnObstacle();nextObstacle=now+1100+random.nextInt(700);}
        }
        if(obstacleX<-900&&now>=nextObstacle)obstacleX=1290;
        boolean overlap=obstacleX<278&&obstacleX+obstacleW>205;
        if(overlap){
            if(obstacleType==0&&playerY>FLOOR-70)over=true;
            else if(obstacleType==1&&!isDucking(now)&&playerY>FLOOR-42)over=true;
        }
    }
    private void spawnObstacle(){
        obstacleType=random.nextInt(3)==0?1:0;
        if(obstacleType==1){obstacleW=56+random.nextInt(20);obstacleH=70;}
        else {obstacleW=35+random.nextInt(25);obstacleH=42+random.nextInt(35);}
    }
    private void drawObstacle(Canvas c,Paint p){
        if(obstacleX<=-20)return;
        if(obstacleType==1){
            float y=FLOOR-66;
            p.setColor(0xff9b8b70);c.drawRoundRect(obstacleX,y,obstacleX+obstacleW,y+24,12,12,p);
            c.drawRoundRect(obstacleX+12,y-8,obstacleX+obstacleW-10,y+8,7,7,p);
            c.drawCircle(obstacleX+obstacleW-8,y+7,3,p);
        }else{
            p.setColor(0xff73866c);c.drawRoundRect(obstacleX,FLOOR-obstacleH,obstacleX+obstacleW,FLOOR,8,8,p);
            p.setColor(0xff85947a);c.drawRoundRect(obstacleX-12,FLOOR-obstacleH+20,obstacleX+obstacleW+12,FLOOR-obstacleH+33,6,6,p);
        }
    }
    private void drawDino(Canvas c,Paint p,float x,float ground,boolean duck){
        p.setColor(0xff8fa98a);
        if(duck){
            c.drawRoundRect(x,ground-32,x+58,ground-7,10,10,p);
            c.drawRoundRect(x+34,ground-42,x+65,ground-17,8,8,p);
            p.setColor(0xff202c21);c.drawCircle(x+56,ground-34,2.5f,p);
            c.drawRect(x+9,ground-10,x+20,ground,p);c.drawRect(x+42,ground-10,x+53,ground,p);
        }else{
            c.drawRoundRect(x,ground-56,x+45,ground-8,12,12,p);
            c.drawRoundRect(x+20,ground-77,x+57,ground-43,10,10,p);
            p.setColor(0xff202c21);c.drawCircle(x+46,ground-64,3,p);
            c.drawRect(x+8,ground-14,x+17,ground,p);c.drawRect(x+32,ground-14,x+41,ground,p);
        }
    }
    private boolean confirm(int key){return key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_BUTTON_A;}
    private void text(Canvas c,Paint p,String s,float x,float y,float size,int color,boolean bold){p.setColor(color);p.setTextSize(size);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));c.drawText(s,x,y,p);}
    private void overlay(Canvas c,Paint p,String title,String hint){p.setColor(0xf0203026);c.drawRoundRect(350,270,930,450,20,20,p);p.setTextSize(33);p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));p.setColor(0xffced8cc);c.drawText(title,(1280-p.measureText(title))/2,340,p);p.setTextSize(20);p.setColor(0xff9cb69c);c.drawText(hint,(1280-p.measureText(hint))/2,400,p);}
}
