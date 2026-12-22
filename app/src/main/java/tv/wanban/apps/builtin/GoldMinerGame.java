package tv.wanban.apps.builtin;

import static tv.wanban.sdk.GamePalette.*;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.Random;
import tv.wanban.sdk.GamePalette;

/** One-button, five-level Gold Miner tuned for Android TV remotes. */
public final class GoldMinerGame {
    public static final int SELECT=0, RUNNING=1, RESULT=2;
    public static final int SWING=0, OUT=1, RETURN=2;
    public static final int LEVEL_COUNT=5, ROUND_MS=90_000;
    private static final float W=1280,H=720,ANCHOR_X=640,ANCHOR_Y=156;
    private static final float REST_LENGTH=54,HOOK_RADIUS=8,MAX_SWING=70,SWING_SPEED=55;
    private static final float FIELD_LEFT=86,FIELD_RIGHT=1194,FIELD_TOP=230,FIELD_BOTTOM=625;
    private static final int[] TARGETS={250,450,750,1150,1600};
    // small gold, medium gold, large gold, small rock, medium rock, large rock, diamond, bone, TNT.
    private static final int[][] COUNTS={
        {8,2,0,2,0,0,1,0,0},
        {6,4,1,3,2,0,1,1,0},
        {5,3,2,2,2,0,2,1,2},
        {6,4,2,2,3,1,2,2,3},
        {4,3,3,0,3,2,4,2,3}
    };
    private static final ItemKind[] KINDS={ItemKind.SMALL_GOLD,ItemKind.MEDIUM_GOLD,ItemKind.LARGE_GOLD,
        ItemKind.SMALL_ROCK,ItemKind.MEDIUM_ROCK,ItemKind.LARGE_ROCK,ItemKind.DIAMOND,ItemKind.BONE,ItemKind.TNT};
    private final Paint p=new Paint(3);
    private final Random random=new Random();
    private final ArrayList<Item> items=new ArrayList<>();
    private SharedPreferences prefs;
    private int state=SELECT,hookMode=SWING,selectedLevel,currentLevel,unlocked=1;
    private final int[] bestLevelIncome=new int[LEVEL_COUNT];
    private int campaignTotal,bestTotal,levelIncome;
    private boolean levelWon;
    private float angle,swingDirection=1,launchAngle,hookLength=REST_LENGTH;
    private long lastFrame,levelStart,endpointPauseUntil,explosionUntil;
    private float explosionX,explosionY;
    private Item grabbed;

    void setPreferences(SharedPreferences value){
        prefs=value;if(prefs==null)return;
        unlocked=Math.max(1,Math.min(LEVEL_COUNT,prefs.getInt("goldMinerProgress",1)));
        bestTotal=prefs.getInt("goldMinerBestTotal",0);
        for(int i=0;i<LEVEL_COUNT;i++)bestLevelIncome[i]=prefs.getInt("goldMinerBestScore_"+(i+1),0);
    }
    public void start(long now){
        state=SELECT;selectedLevel=Math.max(0,Math.min(LEVEL_COUNT-1,unlocked-1));
        campaignTotal=0;levelIncome=0;items.clear();grabbed=null;lastFrame=now;
    }
    public boolean onKey(int key,long now){
        if(state==SELECT){
            if(key==KeyEvent.KEYCODE_DPAD_LEFT){selectedLevel=Math.max(0,selectedLevel-1);return true;}
            if(key==KeyEvent.KEYCODE_DPAD_RIGHT){selectedLevel=Math.min(unlocked-1,selectedLevel+1);return true;}
            if(confirm(key)){currentLevel=selectedLevel;campaignTotal=0;beginLevel(now);return true;}
            return direction(key);
        }
        if(state==RESULT){
            if(!confirm(key))return direction(key);
            if(levelWon){
                if(currentLevel==LEVEL_COUNT-1){state=SELECT;selectedLevel=LEVEL_COUNT-1;return true;}
                currentLevel++;beginLevel(now);
            }else beginLevel(now);
            return true;
        }
        if(direction(key))return true;
        if(!confirm(key))return false;
        if(hookMode==SWING&&remaining(now)>0){launchAngle=angle;hookMode=OUT;hookLength=REST_LENGTH;}
        return true;
    }
    private void beginLevel(long now){
        state=RUNNING;levelIncome=0;angle=0;swingDirection=1;endpointPauseUntil=0;
        launchAngle=0;hookLength=REST_LENGTH;hookMode=SWING;grabbed=null;
        explosionUntil=0;lastFrame=now;levelStart=now;createItems(currentLevel);
    }
    private void createItems(int level){
        items.clear();int[] counts=COUNTS[level];
        for(int i=0;i<counts.length;i++)for(int n=0;n<counts[i];n++)place(KINDS[i]);
    }
    private void place(ItemKind kind){
        Item candidate=null;
        for(int attempt=0;attempt<4000;attempt++){
            float x=FIELD_LEFT+kind.radius+random.nextFloat()*(FIELD_RIGHT-FIELD_LEFT-2*kind.radius);
            float y=FIELD_TOP+kind.radius+random.nextFloat()*(FIELD_BOTTOM-FIELD_TOP-2*kind.radius);
            candidate=new Item(kind,x,y);
            boolean clear=true;
            for(Item other:items){float gap=kind.radius+other.kind.radius+7;if(distance2(x,y,other.x,other.y)<gap*gap){clear=false;break;}}
            if(clear){items.add(candidate);return;}
        }
        // The field has ample capacity. If random placement is exceptionally unlucky,
        // use a deterministic scan so the level never starts with missing items.
        float spacing=54;
        for(float y=FIELD_TOP+kind.radius;y<FIELD_BOTTOM-kind.radius;y+=spacing)
            for(float x=FIELD_LEFT+kind.radius;x<FIELD_RIGHT-kind.radius;x+=spacing){
                boolean clear=true;for(Item other:items){float gap=kind.radius+other.kind.radius+4;if(distance2(x,y,other.x,other.y)<gap*gap){clear=false;break;}}
                if(clear){items.add(new Item(kind,x,y));return;}
            }
        if(candidate!=null)items.add(candidate);
    }
    private void update(long now){
        if(state!=RUNNING){lastFrame=now;return;}
        float dt=Math.min(.05f,Math.max(0,(now-lastFrame)/1000f));lastFrame=now;
        if(hookMode==SWING){
            if(remaining(now)<=0){finish(false);return;}
            if(now>=endpointPauseUntil){
                angle+=swingDirection*SWING_SPEED*dt;
                if(angle>=MAX_SWING){angle=MAX_SWING;swingDirection=-1;endpointPauseUntil=now+150;}
                else if(angle<=-MAX_SWING){angle=-MAX_SWING;swingDirection=1;endpointPauseUntil=now+150;}
            }
            return;
        }
        if(hookMode==OUT&&remaining(now)<=0)hookMode=RETURN;
        if(hookMode==OUT)extend(dt,now);
        else if(hookMode==RETURN)retract(dt,now);
    }
    private void extend(float dt,long now){
        float oldX=tipX(hookLength,launchAngle),oldY=tipY(hookLength,launchAngle);
        float nextLength=hookLength+700*dt;
        float newX=tipX(nextLength,launchAngle),newY=tipY(nextLength,launchAngle);
        Item first=null;float firstHit=Float.MAX_VALUE;
        for(Item item:items){float hit=segmentCircleHit(oldX,oldY,newX,newY,item.x,item.y,item.kind.radius+HOOK_RADIUS);if(hit>=0&&hit<firstHit){firstHit=hit;first=item;}}
        hookLength=nextLength;
        if(first!=null){
            items.remove(first);
            if(first.kind==ItemKind.TNT){
                explosionX=first.x;explosionY=first.y;explosionUntil=now+260;
                Iterator<Item> iterator=items.iterator();
                while(iterator.hasNext()){Item item=iterator.next();float radius=135+item.kind.radius;if(distance2(item.x,item.y,explosionX,explosionY)<radius*radius)iterator.remove();}
            }else grabbed=first;
            hookMode=RETURN;return;
        }
        if(newX<FIELD_LEFT||newX>FIELD_RIGHT||newY>FIELD_BOTTOM+12||nextLength>1050)hookMode=RETURN;
    }
    private void retract(float dt,long now){
        float speed=grabbed==null?900:900*grabbed.kind.pullMultiplier;
        hookLength-=speed*dt;
        if(hookLength>REST_LENGTH)return;
        hookLength=REST_LENGTH;hookMode=SWING;
        if(grabbed!=null){levelIncome+=grabbed.kind.value;grabbed=null;saveBestLevel();}
        if(levelIncome>=TARGETS[currentLevel])finish(true);
        else if(remaining(now)<=0)finish(false);
    }
    private void finish(boolean won){
        state=RESULT;levelWon=won;hookMode=SWING;grabbed=null;
        bestLevelIncome[currentLevel]=Math.max(bestLevelIncome[currentLevel],levelIncome);
        if(won){campaignTotal+=levelIncome;unlocked=Math.max(unlocked,Math.min(LEVEL_COUNT,currentLevel+2));bestTotal=Math.max(bestTotal,campaignTotal);}
        if(prefs!=null){
            SharedPreferences.Editor e=prefs.edit().putInt("goldMinerProgress",unlocked).putInt("goldMinerBestTotal",bestTotal);
            for(int i=0;i<LEVEL_COUNT;i++)e.putInt("goldMinerBestScore_"+(i+1),bestLevelIncome[i]);
            e.apply();
        }
    }
    private void saveBestLevel(){bestLevelIncome[currentLevel]=Math.max(bestLevelIncome[currentLevel],levelIncome);}
    public int remaining(long now){return (int)Math.max(0,ROUND_MS-(now-levelStart));}
    public static float segmentCircleHit(float ax,float ay,float bx,float by,float cx,float cy,float radius){
        float dx=bx-ax,dy=by-ay,mx=ax-cx,my=ay-cy;
        float a=dx*dx+dy*dy;if(a<.0001f)return mx*mx+my*my<=radius*radius?0:-1;
        float c=mx*mx+my*my-radius*radius;if(c<=0)return 0;
        float b=mx*dx+my*dy;if(b>0)return -1;
        float discriminant=b*b-a*c;if(discriminant<0)return -1;
        float t=(-b-(float)Math.sqrt(discriminant))/a;
        return t>=0&&t<=1?t:-1;
    }
    private static float tipX(float length,float a){return ANCHOR_X+(float)Math.sin(Math.toRadians(a))*length;}
    private static float tipY(float length,float a){return ANCHOR_Y+(float)Math.cos(Math.toRadians(a))*length;}
    private static float distance2(float x1,float y1,float x2,float y2){float dx=x1-x2,dy=y1-y2;return dx*dx+dy*dy;}
    private boolean confirm(int key){return key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_BUTTON_A;}
    private boolean direction(int key){return key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT;}

    void draw(Canvas c,long now,boolean running){
        if(running)update(now);else lastFrame=now;
        text(c,"黄金矿工",95,88,29,PRIMARY,true);
        if(state==SELECT){drawLevelSelect(c);return;}
        if(state==RUNNING){
            text(c,"第 "+(currentLevel+1)+" / 5 关",340,88,19,ACCENT,false);
            text(c,"目标 "+TARGETS[currentLevel]+"   本关 "+levelIncome+"   总分 "+campaignTotal,95,126,18,TEXT_PRIMARY,false);
            int seconds=(remaining(now)+999)/1000;text(c,"剩余 "+seconds+"s",1010,126,18,ACCENT,false);
            drawMine(c,now);
            text(c,"确认键放钩 · 伸出和回收时再次按键无效",95,657,18,TEXT_MUTED,false);
            if(explosionUntil>now)drawExplosion(c,now);
            return;
        }
        drawMine(c,now);
        String title=levelWon?(currentLevel==LEVEL_COUNT-1?"五关通关！":"本关完成！"):"时间到，差 "+Math.max(0,TARGETS[currentLevel]-levelIncome)+" 元";
        overlay(c,title,levelWon?(currentLevel==LEVEL_COUNT-1?"确认键返回关卡选择":"确认键进入下一关"):"确认键重试本关 · 返回键回大厅");
    }
    private void drawLevelSelect(Canvas c){
        text(c,"单键放钩 · 看准摆动时机 · 抓取后自动回收",95,130,19,TEXT_MUTED,false);
        text(c,"已解锁 "+unlocked+" / 5 关     历史总分 "+bestTotal,95,166,18,ACCENT,false);
        float start=145,top=286,width=190,gap=22;
        for(int i=0;i<LEVEL_COUNT;i++){
            float x=start+i*(width+gap);boolean open=i<unlocked,focus=i==selectedLevel;
            p.setColor(focus?FOCUS_SURFACE:SURFACE);c.drawRoundRect(x,top,x+width,top+150,18,18,p);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(focus?4:1);p.setColor(focus?PRIMARY:OUTLINE);c.drawRoundRect(x+2,top+2,x+width-2,top+148,18,18,p);p.setStyle(Paint.Style.FILL);
            text(c,open?("第 "+(i+1)+" 关"):"未解锁",x+35,top+48,22,open?TEXT_PRIMARY:TEXT_MUTED,true);
            text(c,open?("目标 "+TARGETS[i]):"🔒",x+35,top+83,18,ACCENT,false);
            if(open)text(c,"最高 "+bestLevelIncome[i],x+35,top+118,15,PRIMARY,false);
        }
        text(c,"左右选关   确认键开始   每关 90 秒",95,525,20,TEXT_MUTED,false);
    }
    private void drawMine(Canvas c,long now){
        p.setColor(BACKGROUND);c.drawRoundRect(76,145,1204,640,16,16,p);
        p.setColor(SURFACE_ELEVATED);c.drawRect(86,210,1194,630,p);
        p.setColor(OUTLINE);c.drawRect(86,630,1194,640,p);
        for(Item item:items)drawItem(c,item.x,item.y,item.kind,false);
        if(grabbed!=null)drawItem(c,tipX(hookLength,launchAngle),tipY(hookLength,launchAngle),grabbed.kind,true);
        float hookAngle=hookMode==SWING?angle:launchAngle;
        float length=hookMode==SWING?REST_LENGTH:hookLength;
        float hx=tipX(length,hookAngle),hy=tipY(length,hookAngle);
        p.setColor(TEXT_SECONDARY);p.setStrokeWidth(4);c.drawLine(ANCHOR_X,ANCHOR_Y,hx,hy,p);
        p.setStrokeWidth(5);float claw=12;
        c.drawLine(hx,hy,hx+ (float)Math.cos(Math.toRadians(hookAngle+115))*claw,hy+(float)Math.sin(Math.toRadians(hookAngle+115))*claw,p);
        c.drawLine(hx,hy,hx+ (float)Math.cos(Math.toRadians(hookAngle+65))*claw,hy+(float)Math.sin(Math.toRadians(hookAngle+65))*claw,p);
        p.setColor(ACCENT);c.drawCircle(ANCHOR_X,ANCHOR_Y,8,p);
        if(hookMode==SWING){text(c,"摆钩",ANCHOR_X-24,202,15,TEXT_MUTED,false);}
    }
    private void drawItem(Canvas c,float x,float y,ItemKind kind,boolean held){
        p.setColor(held?ACCENT:kind.color);float r=kind.radius;
        if(kind==ItemKind.TNT){c.drawRoundRect(x-r,y-r*.72f,x+r,y+r*.72f,6,6,p);p.setColor(BACKGROUND);text(c,"TNT",x-r+3,y+5,11,TEXT_PRIMARY,true);return;}
        if(kind==ItemKind.DIAMOND){Path path=new Path();path.moveTo(x,y-r);path.lineTo(x+r*.82f,y);path.lineTo(x,y+r);path.lineTo(x-r*.82f,y);path.close();c.drawPath(path,p);}
        else if(kind==ItemKind.BONE){c.drawRoundRect(x-r,y-r*.55f,x+r,y+r*.55f,9,9,p);}
        else c.drawCircle(x,y,r,p);
        String label=kind.label;p.setTextSize(r>21?13:11);p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));p.setColor(BACKGROUND);
        c.drawText(label,x-p.measureText(label)/2,y+5,p);
    }
    private void drawExplosion(Canvas c,long now){
        float t=Math.max(0,Math.min(1,(explosionUntil-now)/260f));p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(3);p.setColor(ERROR_SOFT);
        float r=135*(1-t);c.drawCircle(explosionX,explosionY,r,p);p.setStyle(Paint.Style.FILL);
    }
    private void overlay(Canvas c,String title,String hint){
        p.setColor(SCRIM);c.drawRoundRect(350,270,930,450,20,20,p);
        p.setTextSize(33);p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));p.setColor(TEXT_PRIMARY);c.drawText(title,(W-p.measureText(title))/2,340,p);
        p.setTextSize(19);p.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));p.setColor(PRIMARY);c.drawText(hint,(W-p.measureText(hint))/2,400,p);
        text(c,"本关收入 "+levelIncome+"   累计 "+campaignTotal,430,430,17,ACCENT,false);
    }
    private void text(Canvas c,String s,float x,float y,float size,int color,boolean bold){p.setColor(color);p.setTextSize(size);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));c.drawText(s,x,y,p);}
    public enum ItemKind{
        SMALL_GOLD("小金",60,.9f,17,ACCENT),MEDIUM_GOLD("中金",120,.7f,23,ACCENT),LARGE_GOLD("大金",200,.5f,29,ACCENT),
        SMALL_ROCK("小石",20,.9f,17,TEXT_MUTED),MEDIUM_ROCK("中石",40,.7f,23,TEXT_MUTED),LARGE_ROCK("大石",60,.45f,29,TEXT_MUTED),
        DIAMOND("钻",300,1f,13,PRIMARY),BONE("骨",10,.9f,13,TEXT_SECONDARY),TNT("",0,1f,19,ERROR);
        public final String label;public final int value;public final float pullMultiplier,radius;public final int color;
        ItemKind(String label,int value,float speed,float radius,int color){this.label=label;this.value=value;this.pullMultiplier=speed;this.radius=radius;this.color=color;}
    }
    public static final class Item{public final ItemKind kind;public final float x,y;public Item(ItemKind kind,float x,float y){this.kind=kind;this.x=x;this.y=y;}}
}
