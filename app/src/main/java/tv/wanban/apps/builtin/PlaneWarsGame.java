package tv.wanban.apps.builtin;

import static tv.wanban.sdk.GamePalette.*;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.Random;
import tv.wanban.sdk.GamePalette;

/** Lightweight endless plane shooter: D-pad movement, automatic fire, OK bomb. */
public final class PlaneWarsGame {
    private final Paint p=new Paint(3);
    private final Random random=new Random();
    private final ArrayList<Bullet> bullets=new ArrayList<>();
    private final ArrayList<Enemy> enemies=new ArrayList<>();
    private SharedPreferences prefs;
    private float x=180,y=360;
    private int score,lives=3,bombs=3,best;
    private boolean over;
    private long lastFrame,nextShot,nextEnemy,invulnerableUntil,startAt;
    private float movementX,movementY;
    void setMovement(float mx,float my){movementX=mx;movementY=my;}
    void releaseInputs(){movementX=movementY=0;}

    void setPreferences(SharedPreferences value){prefs=value;best=prefs==null?0:prefs.getInt("plane_best",0);}
    public void start(long now){x=180;y=360;score=0;lives=3;bombs=3;over=false;bullets.clear();enemies.clear();releaseInputs();invulnerableUntil=now+4000;lastFrame=nextShot=nextEnemy=startAt=now;}
    public boolean onKeyDown(int key,long now){if(over){if(confirm(key))start(now);return true;}if(key>=KeyEvent.KEYCODE_DPAD_UP&&key<=KeyEvent.KEYCODE_DPAD_RIGHT)return true;else if(confirm(key)){useBomb();}else return false;return true;}
    public boolean onKeyUp(int key,long now){return key>=KeyEvent.KEYCODE_DPAD_UP&&key<=KeyEvent.KEYCODE_DPAD_RIGHT||confirm(key);}
    private void useBomb(){if(bombs<=0)return;bombs--;for(Enemy e:enemies)score+=e.maxHp==1?1000:e.maxHp==3?6000:10000;saveBest();enemies.clear();}
    void draw(Canvas c,long now,boolean running){
        p.setColor(BACKGROUND);c.drawRect(0,0,1280,720,p);
        text(c,"飞机大战",40,56,28,PRIMARY,true);
        text(c,"分数 "+score+" · 最高 "+best,260,54,20,ACCENT,false);
        text(c,"生命 "+lives+" · 炸弹 "+bombs,980,54,20,ACCENT,false);
        if(running&&!over)update(now);
        c.save();c.clipRect(35,85,1245,650);drawWorld(c,now);c.restore();
        text(c,"方向键 / WASD 移动 · 自动射击 · OK / Enter / 空格炸弹 · P 暂停",40,690,18,TEXT_MUTED,false);
        if(over)overlay(c,"游戏结束","本局 "+score+" · 最高 "+best+" · OK / Enter 重开");
    }
    private void update(long now){float dt=Math.min(.05f,Math.max(0,(now-lastFrame)/1000f));lastFrame=now;float mx=movementX,my=movementY;float length=(float)Math.hypot(mx,my);if(length>1){mx/=length;my/=length;}float speed=245*dt;x+=mx*speed;y+=my*speed;y=Math.max(118,Math.min(622,y));x=Math.max(70,Math.min(1180,x));if(now>=nextShot){bullets.add(new Bullet(x+35,y));nextShot=now+280;}if(now>=nextEnemy){int hp=random.nextInt(5)==0?3:1;enemies.add(new Enemy(1290,125+random.nextInt(490),hp,hp==1?160+random.nextInt(60):125));nextEnemy=now+Math.max(480,1000-score/250);}
        Iterator<Bullet> bi=bullets.iterator();while(bi.hasNext()){Bullet b=bi.next();b.x+=440*dt;if(b.x>1300){bi.remove();continue;}Iterator<Enemy>ei=enemies.iterator();while(ei.hasNext()){Enemy e=ei.next();if(Math.abs(b.x-e.x)<22&&Math.abs(b.y-e.y)<25){e.hp--;bi.remove();if(e.hp<=0){score+=e.maxHp==1?1000:6000;saveBest();ei.remove();}break;}}}
        Iterator<Enemy>ei=enemies.iterator();while(ei.hasNext()){Enemy e=ei.next();e.x-=e.speed*dt;if(e.x<-40){ei.remove();continue;}if(now>invulnerableUntil&&Math.abs(e.x-x)<37&&Math.abs(e.y-y)<28){lives--;invulnerableUntil=now+2200;if(lives<=0)over=true;ei.remove();}}
    }
    private void saveBest(){if(score>best){best=score;if(prefs!=null)prefs.edit().putInt("plane_best",best).apply();}}
    private void drawWorld(Canvas c,long now){p.setColor(OUTLINE);for(int i=0;i<24;i++){float xx=(i*83+(now/30)%83)%1200+40, yy=110+(i*47)%510;c.drawCircle(xx,yy,2,p);}for(Bullet b:bullets){p.setColor(SUCCESS);c.drawRoundRect(b.x,b.y-3,b.x+18,b.y+3,3,3,p);}for(Enemy e:enemies){p.setColor(e.maxHp==1?ERROR:TEXT_SECONDARY);c.drawRoundRect(e.x-24,e.y-18,e.x+24,e.y+18,8,8,p);if(e.maxHp>1){p.setColor(OUTLINE);c.drawRect(e.x-25,e.y-29,e.x+25,e.y-24,p);p.setColor(PRIMARY);c.drawRect(e.x-25,e.y-29,e.x-25+50*e.hp/e.maxHp,e.y-24,p);}}{p.setColor(now<invulnerableUntil?TEXT_MUTED:PRIMARY);p.setStyle(Paint.Style.FILL);for(int i=0;i<3;i++){float cx=i==0?x+24:x-10,cy=i==0?y:y+(i==1?-11:11);c.drawCircle(cx,cy,i==0?13:8,p);}}}
    private boolean confirm(int key){return key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_BUTTON_A;}
    private void text(Canvas c,String s,float x,float y,float z,int color,boolean bold){p.setColor(color);p.setTextSize(z);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));c.drawText(s,x,y,p);}
    private void overlay(Canvas c,String title,String sub){p.setColor(SCRIM);c.drawRoundRect(340,255,940,460,20,20,p);p.setTextSize(34);p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));p.setColor(TEXT_PRIMARY);c.drawText(title,(1280-p.measureText(title))/2,330,p);p.setTextSize(20);p.setColor(PRIMARY);c.drawText(sub,(1280-p.measureText(sub))/2,390,p);}
    private static final class Bullet{float x,y;Bullet(float a,float b){x=a;y=b;}}
    private static final class Enemy{float x,y,speed;int hp,maxHp;Enemy(float a,float b,int h,float s){x=a;y=b;hp=maxHp=h;speed=s;}}
}
