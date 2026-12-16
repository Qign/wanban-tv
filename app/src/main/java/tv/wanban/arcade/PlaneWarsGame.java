package tv.wanban.arcade;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.Random;

/** Lightweight endless plane shooter: D-pad movement, automatic fire, OK bomb. */
final class PlaneWarsGame {
    private final Paint p=new Paint(3);
    private final Random random=new Random();
    private final ArrayList<Bullet> bullets=new ArrayList<>();
    private final ArrayList<Enemy> enemies=new ArrayList<>();
    private SharedPreferences prefs;
    private float x=180,y=360;
    private int score,lives=3,bombs=3,best;
    private boolean over,up,down,left,right;
    private long lastFrame,nextShot,nextEnemy,invulnerableUntil,startAt;

    void setPreferences(SharedPreferences value){prefs=value;best=prefs==null?0:prefs.getInt("plane_best",0);}
    void start(long now){x=180;y=360;score=0;lives=3;bombs=3;over=false;bullets.clear();enemies.clear();up=down=left=right=false;invulnerableUntil=now+4000;lastFrame=nextShot=nextEnemy=startAt=now;}
    boolean onKeyDown(int key,long now){if(over){if(confirm(key))start(now);return true;}if(key==KeyEvent.KEYCODE_DPAD_UP)up=true;else if(key==KeyEvent.KEYCODE_DPAD_DOWN)down=true;else if(key==KeyEvent.KEYCODE_DPAD_LEFT)left=true;else if(key==KeyEvent.KEYCODE_DPAD_RIGHT)right=true;else if(confirm(key)){useBomb();}else return false;return true;}
    boolean onKeyUp(int key,long now){if(key==KeyEvent.KEYCODE_DPAD_UP)up=false;else if(key==KeyEvent.KEYCODE_DPAD_DOWN)down=false;else if(key==KeyEvent.KEYCODE_DPAD_LEFT)left=false;else if(key==KeyEvent.KEYCODE_DPAD_RIGHT)right=false;else if(confirm(key))return true;else return false;return true;}
    private void useBomb(){if(bombs<=0)return;bombs--;for(Enemy e:enemies)score+=e.maxHp==1?1000:e.maxHp==3?6000:10000;saveBest();enemies.clear();}
    void draw(Canvas c,long now){p.setColor(0xff1b2b22);c.drawRoundRect(60,38,1220,682,24,24,p);p.setColor(0xff17251b);c.drawRoundRect(90,130,1190,620,18,18,p);text(c,"飞机大战 · 无尽生存",95,88,29,0xff9cb69c,true);text(c,"方向键移动    自动发射    按 OK / A 立即使用炸弹",95,125,18,0xffafbfaf,false);if(!over)update(now);drawWorld(c,now);text(c,"分数 "+score+"    最高 "+best,100,165,19,0xffbcb08b,false);text(c,"生命 "+lives+"    炸弹 "+bombs,990,165,19,0xffbcb08b,false);if(over)overlay(c,"游戏结束","本局 "+score+"    最高 "+best+"    OK 重开");}
    private void update(long now){float dt=Math.min(.05f,Math.max(0,(now-lastFrame)/1000f));lastFrame=now;float speed=245*dt;if(up)y-=speed;if(down)y+=speed;x+= (right?speed:0)-(left?speed:0);y=Math.max(190,Math.min(590,y));x=Math.max(105,Math.min(570,x));if(now>=nextShot){bullets.add(new Bullet(x+35,y));nextShot=now+280;}if(now>=nextEnemy){int hp=random.nextInt(5)==0?3:1;enemies.add(new Enemy(1210,205+random.nextInt(365),hp,hp==1?220+random.nextInt(90):135));nextEnemy=now+Math.max(480,1000-score/250);}
        Iterator<Bullet> bi=bullets.iterator();while(bi.hasNext()){Bullet b=bi.next();b.x+=440*dt;if(b.x>1250){bi.remove();continue;}Iterator<Enemy>ei=enemies.iterator();while(ei.hasNext()){Enemy e=ei.next();if(Math.abs(b.x-e.x)<22&&Math.abs(b.y-e.y)<25){e.hp--;bi.remove();if(e.hp<=0){score+=e.maxHp==1?1000:6000;saveBest();ei.remove();}break;}}}
        Iterator<Enemy>ei=enemies.iterator();while(ei.hasNext()){Enemy e=ei.next();e.x-=e.speed*dt;if(e.x<-40){ei.remove();continue;}if(now>invulnerableUntil&&Math.abs(e.x-x)<37&&Math.abs(e.y-y)<28){lives--;invulnerableUntil=now+2200;if(lives<=0)over=true;ei.remove();}}
    }
    private void saveBest(){if(score>best){best=score;if(prefs!=null)prefs.edit().putInt("plane_best",best).apply();}}
    private void drawWorld(Canvas c,long now){p.setColor(0xff344735);for(int i=0;i<24;i++){float xx=(i*83+(now/20)%83)%1080+100, yy=190+(i*47)%390;c.drawCircle(xx,yy,2,p);}for(Bullet b:bullets){p.setColor(0xffbcb08b);c.drawRoundRect(b.x,b.y-3,b.x+18,b.y+3,3,3,p);}for(Enemy e:enemies){p.setColor(e.maxHp==1?0xff9b8b70:0xff9a8778);c.drawRoundRect(e.x-24,e.y-18,e.x+24,e.y+18,8,8,p);if(e.maxHp>1){p.setColor(0xff596354);c.drawRect(e.x-25,e.y-29,e.x+25,e.y-24,p);p.setColor(0xff9cb69c);c.drawRect(e.x-25,e.y-29,e.x-25+50*e.hp/e.maxHp,e.y-24,p);}}if(now>invulnerableUntil||now/160%2==0){p.setColor(0xff9cb69c);float[] path={x+26,y,x-23,y-21,x-13,y,x-23,y+21};p.setStyle(Paint.Style.FILL);for(int i=0;i<3;i++){float cx=i==0?x+24:x-10,cy=i==0?y:y+(i==1?-11:11);c.drawCircle(cx,cy,i==0?13:8,p);}}}
    private boolean confirm(int key){return key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_BUTTON_A;}
    private void text(Canvas c,String s,float x,float y,float z,int color,boolean bold){p.setColor(color);p.setTextSize(z);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));c.drawText(s,x,y,p);}
    private void overlay(Canvas c,String title,String sub){p.setColor(0xf0203026);c.drawRoundRect(340,255,940,460,20,20,p);p.setTextSize(34);p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));p.setColor(0xffced8cc);c.drawText(title,(1280-p.measureText(title))/2,330,p);p.setTextSize(20);p.setColor(0xff9cb69c);c.drawText(sub,(1280-p.measureText(sub))/2,390,p);}
    private static final class Bullet{float x,y;Bullet(float a,float b){x=a;y=b;}}
    private static final class Enemy{float x,y,speed;int hp,maxHp;Enemy(float a,float b,int h,float s){x=a;y=b;hp=maxHp=h;speed=s;}}
}
