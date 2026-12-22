package tv.wanban.apps.builtin;

import static tv.wanban.sdk.GamePalette.*;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.KeyEvent;
import android.os.SystemClock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Random;
import tv.wanban.sdk.GamePalette;

/** Grid-locked, turn-based maze collection game designed for a TV remote. */
public final class MazeChaseGame {
    private static final int W=17,H=11,CELL=44,LEFT=266,TOP=150;
    private final char[][] maze=new char[H][W];
    private final ArrayList<Ghost> ghosts=new ArrayList<>();
    private final Paint p=new Paint(3);
    private int px,py,level=1,lives=3,pellets,powerTurns,score,queuedDir=-1,currentDir=-1;
    private int ghostMoveInterval=3,movesSinceGhost;
    private long lastAutoMove;
    private boolean over,won;

    public void start(){level=1;lives=3;score=0;over=won=false;newLevel();}
    public void nextLevel(){if(level<12)level++;newLevel();}

    private void newLevel(){
        Random rng=new Random(713L+level*379L);
        for(int y=0;y<H;y++)for(int x=0;x<W;x++)maze[y][x]='#';
        ArrayDeque<int[]> stack=new ArrayDeque<>();boolean[][] visited=new boolean[H][W];
        int sx=1,sy=1;stack.push(new int[]{sx,sy});visited[sy][sx]=true;maze[sy][sx]='.';
        int[][]dirs={{1,0},{-1,0},{0,1},{0,-1}};
        while(!stack.isEmpty()){
            int[] at=stack.peek();ArrayList<int[]> options=new ArrayList<>();
            for(int[]d:dirs){int nx=at[0]+d[0]*2,ny=at[1]+d[1]*2;if(nx>0&&nx<W-1&&ny>0&&ny<H-1&&!visited[ny][nx])options.add(d);}
            if(options.isEmpty()){stack.pop();continue;}
            int[]d=options.get(rng.nextInt(options.size()));int nx=at[0]+d[0]*2,ny=at[1]+d[1]*2;
            maze[at[1]+d[1]][at[0]+d[0]]='.';maze[ny][nx]='.';visited[ny][nx]=true;stack.push(new int[]{nx,ny});
        }
        // Open extra wall cells so the player has room to dodge instead of
        // being funneled through a chain of dead ends.
        for(int i=0;i<Math.min(52,18+level*3);i++){
            int x=1+rng.nextInt(W-2),y=1+rng.nextInt(H-2);
            if(maze[y][x]=='#' && ((x&1)==1 || (y&1)==1)) maze[y][x]='.';
        }
        px=1;py=1;maze[py][px]='P';pellets=0;ghosts.clear();
        for(int y=1;y<H-1;y++)for(int x=1;x<W-1;x++)if(maze[y][x]=='.')pellets++;
        int[] powerA=nearestOpen(W-2,1),powerB=nearestOpen(1,H-2);
        maze[powerA[1]][powerA[0]]='o';maze[powerB[1]][powerB[0]]='o';
        int ghostCount=Math.min(4,1+(level-1)/3);
        ghostMoveInterval=level<=3?3:level<=6?2:1;
        int[][]starts={{W-2,H-2},{W-2,1},{1,H-2},{W/2,H-2}};
        for(int i=0;i<ghostCount;i++){int[]pos=nearestOpen(starts[i][0],starts[i][1]);ghosts.add(new Ghost(pos[0],pos[1]));}
        powerTurns=0;movesSinceGhost=0;queuedDir=-1;currentDir=-1;lastAutoMove=SystemClock.uptimeMillis();over=false;won=false;
    }
    private int[] nearestOpen(int x,int y){for(int r=0;r<Math.max(W,H);r++)for(int yy=1;yy<H-1;yy++)for(int xx=1;xx<W-1;xx++)if(Math.abs(xx-x)+Math.abs(yy-y)<=r&&maze[yy][xx]=='.')return new int[]{xx,yy};return new int[]{W-2,H-2};}

    boolean onKey(int key){
        if(over||won){if(confirm(key)){if(won)nextLevel();else start();}return true;}
        int d=direction(key);if(d<0)return false;
        queuedDir=d;
        // Apply the first press immediately, then continue from draw() on a
        // timer so a held direction behaves like Snake rather than one tile
        // per key repeat.
        if(open(px+dx(d),py+dy(d))){currentDir=d;stepPlayer(px+dx(d),py+dy(d));lastAutoMove=SystemClock.uptimeMillis();}
        return true;
    }
    private void updateAuto(long now){
        if(over||won)return;
        if(lastAutoMove<=0)lastAutoMove=now;
        while(now-lastAutoMove>=155){
            int d=queuedDir>=0&&open(px+dx(queuedDir),py+dy(queuedDir))?queuedDir:currentDir;
            if(d<0||!open(px+dx(d),py+dy(d)))break;
            currentDir=d;stepPlayer(px+dx(d),py+dy(d));lastAutoMove+=155;
        }
    }
    private void stepPlayer(int nx,int ny){
        char cell=maze[ny][nx];
        if(cell=='.'){pellets--;score+=10;}
        else if(cell=='o'){pellets--;powerTurns=4;score+=50;}
        maze[py][px]=' ';px=nx;py=ny;maze[py][px]='P';
        if(pellets<=0){pellets=0;won=true;return;}
        boolean ghostMoved=moveGhosts();
        for(int i=ghosts.size()-1;i>=0;i--){
            Ghost ghost=ghosts.get(i);
            if(ghost.x==px&&ghost.y==py){
                if(powerTurns>0){ghosts.remove(i);score+=200;}
                else{lives--;if(lives<=0)over=true;else resetAfterHit();}
                return;
            }
        }
        if(ghostMoved&&powerTurns>0)powerTurns--;
    }
    private void resetAfterHit(){
        maze[py][px]=' ';px=1;py=1;maze[py][px]='P';
        for(Ghost ghost:ghosts){ghost.x=ghost.startX;ghost.y=ghost.startY;}
        powerTurns=0;movesSinceGhost=0;won=false;
    }
    private void newLevelKeepProgress(){resetAfterHit();}
    private boolean moveGhosts(){
        movesSinceGhost++;
        if(movesSinceGhost<ghostMoveInterval)return false;
        movesSinceGhost=0;
        for(Ghost ghost:ghosts){int first=shortestStep(ghost.x,ghost.y,px,py);if(first>=0){ghost.x+=dx(first);ghost.y+=dy(first);}}
        return true;
    }
    private int shortestStep(int sx,int sy,int tx,int ty){int[][]dist=new int[H][W],first=new int[H][W];for(int y=0;y<H;y++)java.util.Arrays.fill(dist[y],-1);ArrayDeque<int[]>q=new ArrayDeque<>();q.add(new int[]{sx,sy});dist[sy][sx]=0;int[][]dirs={{0,-1},{1,0},{0,1},{-1,0}};while(!q.isEmpty()){int[]a=q.remove();if(a[0]==tx&&a[1]==ty)return first[a[1]][a[0]];for(int d=0;d<4;d++){int nx=a[0]+dirs[d][0],ny=a[1]+dirs[d][1];if(open(nx,ny)&&dist[ny][nx]<0){dist[ny][nx]=dist[a[1]][a[0]]+1;first[ny][nx]=dist[a[1]][a[0]]==0?d:first[a[1]][a[0]];q.add(new int[]{nx,ny});}}}return -1;}
    private boolean open(int x,int y){return x>=0&&x<W&&y>=0&&y<H&&maze[y][x]!='#';}
    private int direction(int k){if(k==KeyEvent.KEYCODE_DPAD_UP)return 0;if(k==KeyEvent.KEYCODE_DPAD_RIGHT)return 1;if(k==KeyEvent.KEYCODE_DPAD_DOWN)return 2;if(k==KeyEvent.KEYCODE_DPAD_LEFT)return 3;return -1;}
    private int dx(int d){return d==1?1:d==3?-1:0;}private int dy(int d){return d==2?1:d==0?-1:0;}
    private boolean confirm(int k){return k==KeyEvent.KEYCODE_DPAD_CENTER||k==KeyEvent.KEYCODE_ENTER;}

    void draw(Canvas c,long now){updateAuto(SystemClock.uptimeMillis());p.setColor(SURFACE);c.drawRoundRect(60,38,1220,682,24,24,p);p.setColor(BACKGROUND);c.drawRoundRect(LEFT-14,TOP-14,LEFT+W*CELL+14,TOP+H*CELL+14,16,16,p);text(c,"迷宫追逐",95,88,29,PRIMARY,true);text(c,"第 "+level+" 关    剩余目标 "+pellets+"    生命 "+lives+"    分数 "+score,95,125,18,ACCENT,false);text(c,"方向键 / WASD 持续移动 · 转向后会保持前进 · 能量豆可反制幽灵",95,650,17,TEXT_MUTED,false);
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){float xx=LEFT+x*CELL,yy=TOP+y*CELL;if(maze[y][x]=='#'){p.setColor(OUTLINE);c.drawRoundRect(xx+1,yy+1,xx+CELL-1,yy+CELL-1,5,5,p);}else{p.setColor(SURFACE);c.drawRect(xx,yy,xx+CELL,yy+CELL,p);if(maze[y][x]=='.'){p.setColor(ACCENT);c.drawCircle(xx+CELL/2,yy+CELL/2,3,p);}else if(maze[y][x]=='o'){p.setColor(ACCENT);c.drawCircle(xx+CELL/2,yy+CELL/2,8,p);}}}
        p.setColor(PRIMARY);c.drawCircle(LEFT+px*CELL+CELL/2f,TOP+py*CELL+CELL/2f,13,p);for(int i=0;i<ghosts.size();i++){Ghost g=ghosts.get(i);p.setColor(powerTurns>0?SUCCESS:new int[]{ERROR,ACCENT,PRIMARY,SUCCESS}[i%4]);c.drawCircle(LEFT+g.x*CELL+CELL/2f,TOP+g.y*CELL+CELL/2f,13,p);}
        if(won)overlay(c,"本关完成！","OK 进入下一关");else if(over)overlay(c,"游戏结束","OK 重新开始");
    }
    private void text(Canvas c,String s,float x,float y,float z,int color,boolean bold){p.setColor(color);p.setTextSize(z);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));c.drawText(s,x,y,p);}
    private void overlay(Canvas c,String title,String hint){p.setColor(SCRIM);c.drawRoundRect(350,270,930,450,20,20,p);p.setTextSize(33);p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));p.setColor(TEXT_PRIMARY);c.drawText(title,(1280-p.measureText(title))/2,340,p);p.setTextSize(20);p.setColor(PRIMARY);c.drawText(hint,(1280-p.measureText(hint))/2,400,p);}
    private static final class Ghost{final int startX,startY;int x,y;Ghost(int x,int y){this.x=this.startX=x;this.y=this.startY=y;}}
}
