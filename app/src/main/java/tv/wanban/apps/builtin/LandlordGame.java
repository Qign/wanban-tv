package tv.wanban.apps.builtin;

import static tv.wanban.sdk.GamePalette.*;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import tv.wanban.sdk.GamePalette;
import tv.wanban.core.hall.GameCatalog;

/** Offline practice rules: singles, pairs, triples, bombs, rocket and straights. */
public final class LandlordGame {
    private static final int TEXT=TEXT_PRIMARY, ACCENT=PRIMARY;
    private final ArrayList<Card> hand=new ArrayList<>(), bottom=new ArrayList<>();
    private final boolean[] selected=new boolean[20];
    private final ArrayList<Integer> lastRanks=new ArrayList<>();
    private final ArrayList<PlayedHand> trickPlays=new ArrayList<>();
    private final Paint p=new Paint(3);
    private final List<ArrayList<Card>> others=Arrays.asList(new ArrayList<>(),new ArrayList<>());
    private int cursor,turn,passes,leader,phase,landlordSeat,winner=-1;
    private boolean playerBid=true;
    private long nextAiAt;
    private String message="准备发牌";

    public void start(Random random){
        hand.clear();bottom.clear();for(List<Card> cards:others)cards.clear();
        Arrays.fill(selected,false);lastRanks.clear();trickPlays.clear();ArrayList<Card> deck=new ArrayList<>();
        for(int suit=0;suit<4;suit++)for(int rank=3;rank<=15;rank++)deck.add(new Card(rank,suit));
        deck.add(new Card(16,4));deck.add(new Card(17,4));Collections.shuffle(deck,random);
        for(int i=0;i<51;i++)cards(i%3).add(deck.get(i));bottom.addAll(deck.subList(51,54));
        for(int seat=0;seat<3;seat++)Collections.sort(cards(seat),(a,b)->Integer.compare(a.rank,b.rank));
        cursor=turn=passes=leader=landlordSeat=0;phase=1;winner=-1;nextAiAt=0;playerBid=true;
        message="轮到你叫地主：左右选择抢或不抢，确认键提交";
    }
    private ArrayList<Card> cards(int seat){return seat==0?hand:others.get(seat-1);}
    public boolean onKey(int key,long now){
        if(phase==3){if(confirm(key))start(new Random());return true;}
        if(phase==1){
            if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT){playerBid=!playerBid;landlordSeat=playerBid?0:1;return true;}
            if(confirm(key)){begin(now);return true;}return false;
        }
        if(turn!=0)return true;
        if(key==KeyEvent.KEYCODE_DPAD_LEFT){cursor=Math.max(0,cursor-1);return true;}
        if(key==KeyEvent.KEYCODE_DPAD_RIGHT){cursor=Math.min(hand.size()-1,cursor+1);return true;}
        if(confirm(key)){if(cursor<hand.size())selected[cursor]=!selected[cursor];return true;}
        if(key==KeyEvent.KEYCODE_DPAD_UP)return playSelected(now);
        if(key==KeyEvent.KEYCODE_BUTTON_B||key==KeyEvent.KEYCODE_DPAD_DOWN){pass(0,now);return true;}
        return false;
    }
    private void begin(long now){
        landlordSeat=playerBid?0:1;
        cards(landlordSeat).addAll(bottom);Collections.sort(cards(landlordSeat),(a,b)->Integer.compare(a.rank,b.rank));
        phase=2;turn=leader=landlordSeat;passes=0;lastRanks.clear();trickPlays.clear();nextAiAt=now+650;
        message=landlordSeat==0?"你是地主，请先出牌":"电脑 A 是地主，你与电脑 B 合作";
    }
    private boolean playSelected(long now){
        ArrayList<Card> chosen=new ArrayList<>();for(int i=0;i<hand.size();i++)if(selected[i])chosen.add(hand.get(i));
        if(classify(chosen)==null){message="请选择支持的牌型：单张、对子、三张、炸弹、王炸、顺子";return true;}
        if(!beats(chosen,lastRanks)){message="这手牌压不过上一手";return true;}
        play(0,chosen,now);Arrays.fill(selected,false);cursor=Math.min(cursor,Math.max(0,hand.size()-1));return true;
    }
    private void play(int seat,List<Card> chosen,long now){
        lastRanks.clear();for(Card card:chosen)lastRanks.add(card.rank);
        trickPlays.add(new PlayedHand(seat,new ArrayList<>(chosen)));
        cards(seat).removeAll(chosen);leader=seat;passes=0;
        message=seatName(seat)+" 出牌";
        if(cards(seat).isEmpty()){
            winner=seat;phase=3;
            boolean playerWon=landlordSeat==0?seat==0:seat!=landlordSeat;
            message=playerWon?"你所在的一方获胜！":"电脑所在的一方获胜";
        }else {turn=(seat+1)%3;nextAiAt=now+650;}
    }
    private void pass(int seat,long now){
        if(lastRanks.isEmpty()){message="你领出一手，不能过牌";return;}
        message=seatName(seat)+" 过牌";passes++;
        if(passes==2){turn=leader;passes=0;lastRanks.clear();trickPlays.clear();message=seatName(leader)+" 重新领出";}
        else turn=(seat+1)%3;
        nextAiAt=now+650;
    }
    private void update(long now){
        if(phase!=2||turn==0||now<nextAiAt)return;
        ArrayList<Card> choice=chooseAi(cards(turn));
        if(choice==null)pass(turn,now);else play(turn,choice,now);
    }
    private ArrayList<Card> chooseAi(ArrayList<Card> cards){
        ArrayList<ArrayList<Card>> candidates=new ArrayList<>();
        for(int rank=3;rank<=17;rank++){
            ArrayList<Card> same=new ArrayList<>();for(Card c:cards)if(c.rank==rank)same.add(c);
            for(int count=1;count<=Math.min(4,same.size());count++)candidates.add(new ArrayList<>(same.subList(0,count)));
        }
        ArrayList<Card> rocket=new ArrayList<>();for(Card c:cards)if(c.rank>=16)rocket.add(c);
        if(rocket.size()==2)candidates.add(rocket);
        for(int first=3;first<=10;first++){
            ArrayList<Card> straight=new ArrayList<>();
            for(int rank=first;rank<=14;rank++){
                Card found=null;for(Card c:cards)if(c.rank==rank){found=c;break;}
                if(found==null)break;straight.add(found);
                if(straight.size()>=5)candidates.add(new ArrayList<>(straight));
            }
        }
        for(ArrayList<Card> candidate:candidates)if(beats(candidate,lastRanks))return candidate;
        return null;
    }
    private boolean beats(List<Card> cards,List<Integer> previous){
        Combo a=classify(cards);if(a==null)return false;if(previous.isEmpty())return true;
        Combo b=classifyRanks(previous);if(b==null)return false;
        if(a.kind==6)return b.kind!=6;
        if(b.kind==6)return false;
        if(a.kind==4&&b.kind!=4)return true;
        return a.kind==b.kind&&a.size==b.size&&a.rank>b.rank;
    }
    private Combo classify(List<Card> cards){ArrayList<Integer> ranks=new ArrayList<>();for(Card c:cards)ranks.add(c.rank);return classifyRanks(ranks);}
    private Combo classifyRanks(List<Integer> ranks){
        if(ranks.isEmpty())return null;
        ArrayList<Integer> a=new ArrayList<>(ranks);Collections.sort(a);int n=a.size();
        if(n==1)return new Combo(1,1,a.get(0));
        if(n==2&&a.get(0)==16&&a.get(1)==17)return new Combo(6,2,17);
        if(n<=4&&a.get(0).equals(a.get(n-1)))return new Combo(n,n,a.get(0));
        if(n>=5&&n<=12&&a.get(n-1)<15){for(int i=1;i<n;i++)if(a.get(i)!=a.get(i-1)+1)return null;return new Combo(5,n,a.get(n-1));}
        return null;
    }
    public boolean onPointerClick(float x,float y,long now){
        if(phase==1){
            if(GameCatalog.inside(x,y,400,320,200,50)){playerBid=true;landlordSeat=0;return true;}
            if(GameCatalog.inside(x,y,680,320,200,50)){playerBid=false;landlordSeat=1;return true;}
            if(GameCatalog.inside(x,y,530,390,220,44)){begin(now);return true;}return false;
        }
        if(phase==3){if(GameCatalog.inside(x,y,350,260,580,180)){start(new Random());return true;}return false;}
        if(turn!=0)return true;
        if(GameCatalog.inside(x,y,800,558,160,46)){return playSelected(now);}
        if(GameCatalog.inside(x,y,980,558,160,46)){pass(0,now);return true;}
        for(int i=hand.size()-1;i>=0;i--){
            float top=selected[i]?412:436;
            if(GameCatalog.inside(x,y,115+i*48,top,46,86)){cursor=i;selected[i]=!selected[i];return true;}
        }
        return false;
    }
    public void draw(Canvas c,Paint shared,long now,boolean running){
        if(running)update(now);
        p.setColor(SURFACE);c.drawRoundRect(60,38,1220,652,24,24,p);
        p.setColor(SURFACE_ELEVATED);c.drawRoundRect(90,145,1190,630,24,24,p);
        text(c,"斗地主 · 单人练习",95,88,29,ACCENT,true);text(c,message,95,126,17,ACCENT,false);
        text(c,"左右选牌 · OK / Enter 勾选 · 上键出牌 · 下键 / B 过牌",110,625,17,TEXT,false);
        text(c,"你："+(landlordSeat==0?"地主":"农民")+" · "+hand.size()+" 张",110,588,18,TEXT,false);
        text(c,"电脑 A · "+others.get(0).size()+" 张",130,200,20,TEXT,false);
        text(c,"电脑 B · "+others.get(1).size()+" 张",900,200,20,TEXT,false);
        text(c,trickPlays.isEmpty()?"新一轮 · 等待领出":"本轮出牌："+trickPlays.size()+" 手",410,300,20,ACCENT,false);
        text(c,phase==2?"当前："+seatName(turn):"",540,330,17,TEXT,false);
        drawTrick(c);
        for(int i=0;i<hand.size();i++){
            float x=115+i*48,y=selected[i]?412:436;
            p.setColor(selected[i]?PRIMARY:TEXT_SECONDARY);c.drawRoundRect(x,y,x+46,y+86,5,5,p);
            text(c,label(hand.get(i).rank),x+5,y+28,19,SURFACE_ELEVATED,true);
            if(cursor==i){p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(3);p.setColor(ACCENT);c.drawRoundRect(x-2,y-2,x+48,y+88,6,6,p);p.setStyle(Paint.Style.FILL);}
        }
        button(c,"出牌 ↑",800,558,160,46,phase==2&&turn==0);
        button(c,"过牌 ↓ / B",980,558,160,46,phase==2&&turn==0&&!lastRanks.isEmpty());
        if(phase==1){
            p.setColor(SCRIM);c.drawRoundRect(350,250,930,450,20,20,p);
            text(c,"叫地主 · 左右选择",460,295,26,TEXT,true);
            button(c,"抢地主",400,320,200,50,playerBid);button(c,"不抢",680,320,200,50,!playerBid);
            button(c,"OK / 点击开始",530,390,220,44,true);
        }else if(phase==3){
            p.setColor(SCRIM);c.drawRoundRect(350,260,930,440,20,20,p);
            text(c,message,420,335,27,TEXT,true);text(c,"OK / 点击重新开始",510,390,20,ACCENT,false);
        }
    }
    private void drawTrick(Canvas c){
        for(PlayedHand play:trickPlays){
            int count=play.cards.size();float x,y;
            if(play.seat==0){x=640-(count*29+14)/2f;y=352;}
            else if(play.seat==1){x=145;y=238;}
            else{x=835;y=238;}
            text(c,seatName(play.seat)+" 出牌",x,y-9,15,ACCENT,false);
            for(int i=0;i<count;i++){
                float left=x+i*29,top=y+8;
                p.setColor(TEXT_SECONDARY);c.drawRoundRect(left,top,left+40,top+58,5,5,p);
                text(c,label(play.cards.get(i).rank),left+4,top+23,15,SURFACE_ELEVATED,true);
            }
        }
    }
    private String seatName(int seat){return seat==0?"你":seat==1?"电脑 A":"电脑 B";}
    private String label(int rank){return rank>=16?(rank==16?"小王":"大王"):new String[]{"","","","3","4","5","6","7","8","9","10","J","Q","K","A","2"}[rank];}
    private boolean confirm(int key){return key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER;}
    private void button(Canvas c,String label,float x,float y,float width,float height,boolean active){p.setColor(active?FOCUS_SURFACE:SURFACE);c.drawRoundRect(x,y,x+width,y+height,8,8,p);text(c,label,x+18,y+height*.65f,18,active?TEXT:TEXT_MUTED,false);}
    private void text(Canvas c,String s,float x,float y,float size,int color,boolean bold){p.setColor(color);p.setTextSize(size);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));c.drawText(s,x,y,p);}
    private static final class Card{final int rank,suit;Card(int r,int s){rank=r;suit=s;}}
    private static final class PlayedHand{final int seat;final ArrayList<Card> cards;PlayedHand(int seat,ArrayList<Card> cards){this.seat=seat;this.cards=cards;}}
    private static final class Combo{final int kind,size,rank;Combo(int k,int s,int r){kind=k;size=s;rank=r;}}
}
