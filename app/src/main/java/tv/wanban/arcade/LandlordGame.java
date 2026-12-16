package tv.wanban.arcade;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/** Compact three-player landlord practice game; D-pad controls every action. */
final class LandlordGame {
    private static final int GREEN=0xff1b2b22, FELT=0xff26372a, TEXT=0xffced8cc, ACCENT=0xff9cb69c;
    private final ArrayList<Card> hand=new ArrayList<>();
    private final boolean[] selected=new boolean[20];
    private final ArrayList<Integer> lastRanks=new ArrayList<>();
    private final Paint p=new Paint(3);
    private final ArrayList<Card>[] others=new ArrayList[]{new ArrayList<>(),new ArrayList<>()};
    private int cursor,turn,passes,leader,phase,round,landlordSeat,winner=-1;
    private String message="准备发牌";

    void start(Random random){hand.clear();others[0].clear();others[1].clear();Collections.fill(java.util.Arrays.asList(new Boolean[0]),false);for(int i=0;i<selected.length;i++)selected[i]=false;ArrayList<Card> deck=new ArrayList<>();for(int suit=0;suit<4;suit++)for(int rank=3;rank<=15;rank++)deck.add(new Card(rank,suit));deck.add(new Card(16,4));deck.add(new Card(17,4));Collections.shuffle(deck,random);for(int i=0;i<51;i++){if(i%3==0)hand.add(deck.get(i));else others[(i%3)-1].add(deck.get(i));}hand.sort(Comparator.comparingInt(a->a.rank));cursor=0;turn=0;passes=0;leader=0;phase=1;round=0;landlordSeat=0;winner=-1;message="练习局：你是地主候选人";}

    boolean onKey(int key){if(phase==3){if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER){start(new Random());return true;}return true;}if(phase==1){if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT){landlordSeat=1-landlordSeat;return true;}if(confirm(key)){phase=2;turn=0;leader=0;message=landlordSeat==0?"你叫地主：按确认开始出牌":"电脑叫地主，你现在是农民";return true;}return false;}if(turn!=0)return key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_BUTTON_B;
        if(key==KeyEvent.KEYCODE_DPAD_LEFT){cursor=Math.max(0,cursor-1);return true;}if(key==KeyEvent.KEYCODE_DPAD_RIGHT){cursor=Math.min(hand.size()-1,cursor+1);return true;}if(confirm(key)){if(cursor<hand.size())selected[cursor]=!selected[cursor];return true;}if(key==KeyEvent.KEYCODE_DPAD_UP){return playSelected();}if(key==KeyEvent.KEYCODE_BUTTON_B){pass();return true;}return false;}

    private boolean playSelected(){ArrayList<Card> cards=new ArrayList<>();for(int i=0;i<hand.size();i++)if(selected[i])cards.add(hand.get(i));Combo combo=classify(cards);if(combo==null){message="目前支持单张、对子、三张、炸弹和五张顺子";return true;}if(leader!=0&&!beats(cards,lastRanks)){message="这手牌压不过上一手";return true;}lastRanks.clear();for(Card c:cards)lastRanks.add(c.rank);leader=0;passes=0;for(int i=hand.size()-1;i>=0;i--)if(selected[i]){hand.remove(i);selected[i]=false;}cursor=Math.min(cursor,Math.max(0,hand.size()-1));message="出牌成功";if(hand.isEmpty()){winner=0;phase=3;message="你赢了！";}else{turn=1;message="电脑正在考虑";}return true;}
    private void pass(){if(leader==0){message="你领出一手，不能过牌";return;}turn=1;message="你选择过牌";}
    void advanceAi(){if(phase!=2||turn==0)return;if(turn==1){playAi(0);turn=2;}else{playAi(1);turn=0;}if(passes>=2){passes=0;leader=turn;lastRanks.clear();message="新一轮，你先出牌";}}
    private void playAi(int seat){ArrayList<Card> cards=others[seat];if(cards.isEmpty()){winner=seat+1;phase=3;message="电脑赢了";return;}if(leader==0||passes>=1){Card c=cards.remove(0);lastRanks.clear();lastRanks.add(c.rank);leader=seat+1;passes=0;message="电脑出了 "+label(c);return;}int last=lastRanks.isEmpty()?0:lastRanks.get(0);Card found=null;for(Card c:cards)if(c.rank>last){found=c;break;}if(found==null){passes++;message="电脑过牌";}else{cards.remove(found);lastRanks.clear();lastRanks.add(found.rank);leader=seat+1;passes=0;message="电脑出了 "+label(found);if(cards.isEmpty()){winner=seat+1;phase=3;message="电脑赢了";}}}
    private boolean beats(List<Card> cards,List<Integer> previous){if(previous.isEmpty())return true;Combo a=classify(cards),b=classifyRanks(previous);if(a==null||b==null)return false;if(a.kind==4&&b.kind!=4)return true;return a.kind==b.kind&&a.size==b.size&&a.rank>b.rank;}
    private Combo classify(List<Card> cards){ArrayList<Integer> ranks=new ArrayList<>();for(Card c:cards)ranks.add(c.rank);return classifyRanks(ranks);}
    private Combo classifyRanks(List<Integer> ranks){if(ranks.isEmpty())return null;ArrayList<Integer> a=new ArrayList<>(ranks);Collections.sort(a);int n=a.size();if(n==1)return new Combo(1,1,a.get(n-1));if(n==2&&a.get(0).equals(a.get(1)))return new Combo(2,2,a.get(0));if(n==3&&a.get(0).equals(a.get(2)))return new Combo(3,3,a.get(0));if(n==4&&a.get(0).equals(a.get(3)))return new Combo(4,4,a.get(0));if(n>=5&&n<=12&&a.get(n-1)<15){boolean straight=true;for(int i=1;i<n;i++)if(a.get(i)!=a.get(i-1)+1)straight=false;if(straight)return new Combo(5,n,a.get(n-1));}return null;}
    private String label(Card c){return c.rank>=16?(c.rank==16?"小王":"大王"):new String[]{"","","","3","4","5","6","7","8","9","10","J","Q","K","A","2"}[c.rank];}
    private boolean confirm(int key){return key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER;}
    void draw(Canvas c,Paint shared,long now){p.setColor(GREEN);c.drawRoundRect(60,38,1220,682,24,24,p);p.setColor(FELT);c.drawRoundRect(90,140,1190,620,24,24,p);text(c,"斗地主 · 单人练习",95,88,29,ACCENT,true);text(c,message,95,126,18,0xffbcb08b,false);text(c,"左/右选牌  OK 勾选  上键出牌  B 过牌",110,600,18,TEXT,false);text(c,"你手牌："+hand.size()+" 张",110,565,18,TEXT,false);
        for(int i=0;i<hand.size();i++){float x=115+i*48,y=cursor==i?420:443;if(x>1100)break;drawCard(c,hand.get(i),x,y,50,76,selected[i]);}
        text(c,"电脑 A  "+others[0].size()+" 张",130,205,18,TEXT,false);text(c,"电脑 B  "+others[1].size()+" 张",940,205,18,TEXT,false);
        if(phase==1){p.setColor(0xff354b3b);c.drawRoundRect(350,255,930,405,20,20,p);text(c,landlordSeat==0?"地主候选：你":"地主候选：电脑",500,310,28,TEXT,true);text(c,"左右选谁先叫地主，OK 确认",440,355,20,ACCENT,false);}
        else if(phase==3){p.setColor(0xf0203026);c.drawRoundRect(350,260,930,440,20,20,p);text(c,message,530,335,32,TEXT,true);text(c,"OK 再来一局",535,390,20,ACCENT,false);}
        else if(turn!=0 && now%900<34)advanceAi();
    }
    private void drawCard(Canvas c,Card card,float x,float y,float w,float h,boolean mark){p.setColor(mark?0xff637b60:0xffc6c9b9);c.drawRoundRect(x,y,x+w,y+h,6,6,p);p.setColor(card.suit==1||card.suit==2?0xff586454:0xff30382f);text(c,label(card),x+6,y+23,17,p.getColor(),true);if(mark){p.setColor(ACCENT);c.drawRoundRect(x-2,y-3,x+w+2,y+h+3,7,7,p);}}
    private void text(Canvas c,String s,float x,float y,float size,int color,boolean bold){p.setColor(color);p.setTextSize(size);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));c.drawText(s,x,y,p);}
    private static final class Card{final int rank,suit;Card(int r,int s){rank=r;suit=s;}}
    private static final class Combo{final int kind,size,rank;Combo(int k,int s,int r){kind=k;size=s;rank=r;}}
}
