package tv.wanban.apps.builtin;

import static tv.wanban.sdk.GamePalette.*;
import static tv.wanban.core.ui.UiTokens.FOCUS_STROKE;
import static tv.wanban.core.ui.UiTokens.RADIUS_CARD;
import static tv.wanban.core.ui.UiTokens.RADIUS_SHEET;
import static tv.wanban.core.ui.UiTokens.SP_BODY;
import static tv.wanban.core.ui.UiTokens.SP_CAPTION;
import static tv.wanban.core.ui.UiTokens.SP_SUBTITLE;
import static tv.wanban.core.ui.UiTokens.SP_TITLE;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.KeyEvent;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Random;
import tv.wanban.sdk.GamePalette;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.service.web.WebGameModule;

/** Small single-player games designed around Android TV D-pad and confirm keys. */
public final class RemoteMiniGames {
    public static final int TETRIS = 3, MERGE_2048 = 4, BRICK_BREAKER = 5, GOMOKU = 6, SOKOBAN = 7,
            LANDLORD = 8, DINO = 9, MAZE_CHASE = 10, CROSSY = 11, PLANE_WARS = 12, GOLD_MINER = 13;
    /* v0.3.0：框体 / 导航 / 弹层色值走 UiTokens（唯一颜色源）；游戏内元素配色保持原样。 */
    private static final int BG = BACKGROUND, PANEL = SURFACE_ELEVATED;
    private static final int WHITE = TEXT_PRIMARY;
    private static final int MINT = TEXT_SECONDARY, GOLD = ACCENT, MUTED = TEXT_MUTED;
    private static final int[][][] SHAPES = {
            {{0,1},{1,1},{2,1},{3,1}}, {{0,0},{0,1},{1,1},{2,1}}, {{2,0},{0,1},{1,1},{2,1}},
            {{1,0},{2,0},{1,1},{2,1}}, {{1,0},{2,0},{0,1},{1,1}}, {{1,0},{0,1},{1,1},{2,1}}, {{0,0},{1,0},{1,1},{2,1}}
    };
    private final Paint p = new Paint(3);
    private final Random random = new Random();
    private boolean paused;
    private long pausedAt, pausedDuration;
    private float moveX, moveY;
    private static final float GOMOKU_X=360, GOMOKU_Y=138, GOMOKU_GAP=36;
    private long gameTime(long now){return (paused?pausedAt:now)-pausedDuration;}
    public boolean isPaused(){return paused;}
    public void setMovement(float x,float y){moveX=x;moveY=y;}
    public void releaseInputs(){moveX=moveY=0;planeWars.releaseInputs();}
    private void setPaused(boolean value,long now){
        if(value==paused)return;
        if(value)pausedAt=now;else pausedDuration+=now-pausedAt;
        paused=value;releaseInputs();
    }
    private final LandlordGame landlord = new LandlordGame();
    private final MazeChaseGame mazeChase = new MazeChaseGame();
    private final CrossyRoadGame crossy = new CrossyRoadGame();
    private final PlaneWarsGame planeWars = new PlaneWarsGame();
    private final GoldMinerGame goldMiner = new GoldMinerGame();
    private String clockText = "";
    private long lastClockRefresh;

    public void setPreferences(android.content.SharedPreferences preferences) {
        crossy.setPreferences(preferences);
        planeWars.setPreferences(preferences);
        goldMiner.setPreferences(preferences);
    }

    // Tetris
    private final int[][] well = new int[18][10];
    private int piece, rotation, pieceX, pieceY, tetrisScore;
    private long lastDrop;
    private boolean tetrisOver, tetrisPaused;

    // 2048
    private final int[][] tiles = new int[4][4];
    private int mergeScore;
    private boolean mergeOver;

    // Breakout
    private final boolean[][] bricks = new boolean[4][10];
    private float paddleX, ballX, ballY, ballVX, ballVY;
    private int brickScore, lives, brickLevel;
    private float brickSpeed;
    private boolean ballLaunched, brickOver, brickWon;
    private long lastBrickFrame;

    // Gomoku
    private final int[][] stones = new int[15][15];
    private int cursorX = 7, cursorY = 7;
    private int gomokuState; // 0 playing, 1 player wins, 2 computer wins, 3 draw
    private int gomokuDifficulty;
    private boolean choosingGomokuDifficulty;
    private long aiDue;

    // Sokoban
    private String[] LEVEL = SokobanLevels.padded(0);
    private int sokobanLevel;
    private boolean choosingSokobanLevel;
    private final char[][] map = new char[8][11];
    private final ArrayList<String> sokobanHistory = new ArrayList<>();
    private int playerCol, playerRow, boxCount;
    private boolean sokobanWon;

    public void start(int game, long now) {
        paused = false;pausedDuration=0;releaseInputs();
        switch (game) {
            case TETRIS: startTetris(now); break;
            case MERGE_2048: start2048(); break;
            case BRICK_BREAKER: startBrick(now); break;
            case GOMOKU: startGomoku(); choosingGomokuDifficulty=true; break;
            case SOKOBAN: choosingSokobanLevel=true; startSokoban(); break;
            case LANDLORD: landlord.start(random); break;
            case DINO: break; /* v0.2.5.1: 恐龙改为网页封装（WebGameModule） */
            case MAZE_CHASE: mazeChase.start(); break;
            case CROSSY: crossy.start(now); break;
            case PLANE_WARS: planeWars.start(now); break;
            case GOLD_MINER: goldMiner.start(now); break;
        }
    }

    public void draw(Canvas c, int game, long now) {
        now=gameTime(now);
        if(!GameCatalog.immersive(game))background(c);
        switch (game) {
            case TETRIS: drawTetris(c, now); break;
            case MERGE_2048: draw2048(c); break;
            case BRICK_BREAKER: drawBrick(c, now); break;
            case GOMOKU:
                if (!paused && aiDue > 0 && now >= aiDue) finishAiTurn();
                drawGomoku(c); break;
            case SOKOBAN: drawSokoban(c); break;
            case LANDLORD: landlord.draw(c,p,now,!paused); break;
            case DINO: break;
            case MAZE_CHASE: mazeChase.draw(c,now); break;
            case CROSSY: crossy.draw(c,now,!paused); break;
            case PLANE_WARS: planeWars.setMovement(moveX,moveY);planeWars.draw(c,now,!paused); break;
            case GOLD_MINER: goldMiner.draw(c,now,!paused); break;
        }
        if(!GameCatalog.immersive(game))drawClock(c,now);
        if (paused) overlay(c, "已暂停", "OK 继续    返回 回大厅");
    }

    public void pause(long now) { setPaused(true,now); }

    public void resume(long now) { setPaused(false,now); }

    public boolean onKeyDown(int game, int key, long now) {
        boolean known=isLeft(key)||isRight(key)||isUp(key)||isDown(key)||isConfirm(key)||isCancel(key)||key==KeyEvent.KEYCODE_MENU||key==KeyEvent.KEYCODE_SPACE;
        if(!known)return false;
        if(key==KeyEvent.KEYCODE_MENU){setPaused(!paused,now);return true;}
        if(paused){if(isConfirm(key))setPaused(false,now);return true;}
        now=gameTime(now);
        switch(game){
            case TETRIS:return tetrisKey(key,now);
            case MERGE_2048:return mergeKey(key);
            case BRICK_BREAKER:return brickKey(key,now);
            case GOMOKU:return gomokuKey(key,now);
            case SOKOBAN:return sokobanKey(key);
            case LANDLORD:return landlord.onKey(key,now);
            case DINO:return false;
            case MAZE_CHASE:return mazeChase.onKey(key);
            case CROSSY:return crossy.onKey(key,now);
            case PLANE_WARS:return planeWars.onKeyDown(key,now);
            case GOLD_MINER:return goldMiner.onKey(key,now);
            default:return false;
        }
    }
    public boolean onKeyUp(int game,int key,long now){
        if(game==PLANE_WARS)return planeWars.onKeyUp(key,gameTime(now));
        return false;
    }
    public boolean onPointerMove(int game,float x,float y){
        if(game!=BRICK_BREAKER||paused||!GameCatalog.inside(x,y,40,88,1200,566))return false;
        paddleX=Math.max(140,Math.min(1140,x));if(!ballLaunched)ballX=paddleX;
        return true;
    }
    public boolean onPointerClick(int game,float x,float y,long now){
        if(paused)return true;
        long time=gameTime(now);
        if(game==BRICK_BREAKER){if(!onPointerMove(game,x,y))return false;return brickKey(KeyEvent.KEYCODE_DPAD_CENTER,time);}
        if(game==LANDLORD)return landlord.onPointerClick(x,y,time);
        if(game!=GOMOKU)return false;
        if(choosingGomokuDifficulty){
            for(int d=0;d<3;d++)if(GameCatalog.inside(x,y,400+d*160,338,144,48)){gomokuDifficulty=d;return true;}
            if(GameCatalog.inside(x,y,530,398,220,40)){choosingGomokuDifficulty=false;startGomoku();return true;}
            return false;
        }
        if(gomokuState!=0){if(GameCatalog.inside(x,y,350,270,580,180))return gomokuKey(KeyEvent.KEYCODE_DPAD_CENTER,time);return false;}
        if(aiDue>0)return true;
        if(x<GOMOKU_X-GOMOKU_GAP/2||x>GOMOKU_X+14.5f*GOMOKU_GAP||y<GOMOKU_Y-GOMOKU_GAP/2||y>GOMOKU_Y+14.5f*GOMOKU_GAP)return false;
        cursorX=Math.max(0,Math.min(14,Math.round((x-GOMOKU_X)/GOMOKU_GAP)));
        cursorY=Math.max(0,Math.min(14,Math.round((y-GOMOKU_Y)/GOMOKU_GAP)));
        return gomokuKey(KeyEvent.KEYCODE_DPAD_CENTER,time);
    }

    private void background(Canvas c) {
        p.setColor(PANEL); c.drawRoundRect(60, 38, 1220, 682, UiTokens.RADIUS_SHEET, UiTokens.RADIUS_SHEET, p);
    }
    private void drawClock(Canvas c,long now) {
        long clockNow=SystemClock.uptimeMillis();
        if(clockNow-lastClockRefresh>=1000 || clockText.isEmpty()) {
            clockText=new java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(new java.util.Date());
            lastClockRefresh=clockNow;
        }
        p.setTextSize(UiTokens.SP_BODY);p.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
        text(c,clockText,1210-p.measureText(clockText),82,UiTokens.SP_BODY,TEXT_MUTED,false);
    }
    private void heading(Canvas c, String title, String controls, String status) {
        text(c, title, 95, 88, UiTokens.SP_SUBTITLE, MINT, true);
        text(c, controls, 430, 88, UiTokens.SP_BODY, MUTED, false);
        if (status != null) text(c, status, 95, 125, UiTokens.SP_BODY, GOLD, false);
    }
    private void board(Canvas c, float x, float y, float w, float h) {
        p.setColor(SURFACE); c.drawRoundRect(x, y, x+w, y+h, UiTokens.RADIUS_CARD, UiTokens.RADIUS_CARD, p);
    }
    private void text(Canvas c, String s, float x, float y, float size, int color, boolean bold) {
        p.setColor(color); p.setTextSize(size);
        p.setTypeface(bold ? Typeface.create("sans-serif", Typeface.BOLD) : Typeface.create("sans-serif", Typeface.NORMAL));
        c.drawText(s, x, y, p);
    }
    private void centered(Canvas c, String s, float y, float size, int color) {
        p.setTextSize(size); p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        text(c, s, (1280-p.measureText(s))/2f, y, size, color, true);
    }
    private void overlay(Canvas c, String title, String hint) {
        p.setColor(SURFACE_ELEVATED); c.drawRoundRect(350, 270, 930, 450, UiTokens.RADIUS_SHEET, UiTokens.RADIUS_SHEET, p);
        centered(c, title, 340, UiTokens.SP_SUBTITLE, WHITE); centered(c, hint, 400, UiTokens.SP_BODY, MINT);
    }
    private boolean isLeft(int k) { return k == KeyEvent.KEYCODE_DPAD_LEFT; }
    private boolean isRight(int k) { return k == KeyEvent.KEYCODE_DPAD_RIGHT; }
    private boolean isUp(int k) { return k == KeyEvent.KEYCODE_DPAD_UP; }
    private boolean isDown(int k) { return k == KeyEvent.KEYCODE_DPAD_DOWN; }
    private boolean isConfirm(int k) { return k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_BUTTON_A; }
    private boolean isCancel(int k) { return k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE || k == KeyEvent.KEYCODE_BUTTON_B; }

    // Tetris: D-pad moves/soft-drops, OK rotates.
    private void startTetris(long now) {
        for (int[] row : well) Arrays.fill(row, 0);
        tetrisScore = 0; tetrisOver = tetrisPaused = false; lastDrop = now; spawnPiece();
    }
    private void spawnPiece() { piece = random.nextInt(SHAPES.length); rotation = 0; pieceX = 3; pieceY = 0; if (collides(pieceX,pieceY,rotation)) tetrisOver = true; }
    private int[] rotatedCell(int[] cell, int r) {
        int x=cell[0], y=cell[1];
        if (piece == 3) return new int[]{x,y};
        int edge = piece == 0 ? 3 : 2;
        for (int i=0;i<(r&3);i++) { int old=x; x=edge-y; y=old; }
        return new int[]{x,y};
    }
    private boolean collides(int x, int y, int rot) {
        for (int[] cell : SHAPES[piece]) { int[] q=rotatedCell(cell,rot); int bx=x+q[0], by=y+q[1];
            if (bx<0 || bx>=10 || by>=18 || (by>=0 && well[by][bx]!=0)) return true; }
        return false;
    }
    private void lockPiece() {
        for (int[] cell : SHAPES[piece]) { int[] q=rotatedCell(cell,rotation); int x=pieceX+q[0], y=pieceY+q[1]; if(y>=0&&y<18&&x>=0&&x<10) well[y][x]=piece+1; }
        int cleared=0;
        for(int y=17;y>=0;y--){ boolean full=true; for(int x=0;x<10;x++) if(well[y][x]==0){full=false;break;}
            if(full){cleared++;for(int yy=y;yy>0;yy--) well[yy]=Arrays.copyOf(well[yy-1],10);well[0]=new int[10];y++;} }
        tetrisScore += cleared==1?100:cleared==2?300:cleared==3?500:cleared==4?800:0; spawnPiece();
    }
    private boolean tetrisKey(int key,long now) {
        if(key==KeyEvent.KEYCODE_MENU){tetrisPaused=!tetrisPaused;return true;}
        if(tetrisOver){if(isConfirm(key))startTetris(now);return true;}
        if(tetrisPaused){if(isConfirm(key))tetrisPaused=false;return true;}
        if(isLeft(key)&&!collides(pieceX-1,pieceY,rotation))pieceX--;
        else if(isRight(key)&&!collides(pieceX+1,pieceY,rotation))pieceX++;
        else if(isDown(key)){if(!collides(pieceX,pieceY+1,rotation))pieceY++;else lockPiece();lastDrop=now;}
        else if(key==KeyEvent.KEYCODE_SPACE){while(!collides(pieceX,pieceY+1,rotation))pieceY++;lockPiece();lastDrop=now;}
        else if(isConfirm(key)||isUp(key)){int nr=(rotation+1)&3;for(int kick:new int[]{0,-1,1,-2,2})if(!collides(pieceX+kick,pieceY,nr)){pieceX+=kick;rotation=nr;break;}}
        else return false;
        return true;
    }
    private void drawTetris(Canvas c,long now) {
        heading(c,"俄罗斯方块","方向键 / WASD · 上 / OK 旋转 · 空格直落 · P 暂停","分数  "+tetrisScore);
        if(!paused&&!tetrisPaused&&!tetrisOver&&now-lastDrop>Math.max(160,620-tetrisScore/8)){if(!collides(pieceX,pieceY+1,rotation))pieceY++;else lockPiece();lastDrop=now;}
        float x=485,y=104,cell=31;board(c,x-8,y-8,cell*10+16,cell*18+16);
        for(int r=0;r<18;r++)for(int col=0;col<10;col++)if(well[r][col]>0)drawCell(c,x+col*cell,y+r*cell,cell,colorFor(well[r][col]-1));
        for(int[] q:SHAPES[piece]){int[] r=rotatedCell(q,rotation);int yy=pieceY+r[1];if(yy>=0)drawCell(c,x+(pieceX+r[0])*cell,y+yy*cell,cell,colorFor(piece));}
        if(tetrisOver)overlay(c,"游戏结束","OK 重新开始    返回 回大厅"); else if(tetrisPaused)overlay(c,"已暂停","OK 继续    返回 回大厅");
    }
    private int colorFor(int n){int[] colors={PRIMARY,SUCCESS,ACCENT,ERROR,TEXT_SECONDARY,TEXT_MUTED,OUTLINE};return colors[n%colors.length];}
    private int tileColor(int v) {
        if (v == 0) return TILE_EMPTY;
        if (v == 2) return TILE_2;
        if (v == 4) return TILE_4;
        if (v == 8) return TILE_8;
        if (v == 16) return TILE_16;
        if (v == 32) return TILE_32;
        if (v == 64) return TILE_64;
        if (v == 128) return TILE_128;
        if (v == 256) return TILE_256;
        if (v == 512) return TILE_512;
        if (v == 1024) return TILE_1024;
        return TILE_2048;
    }
    private int tileTextColor(int v) { return v >= 64 ? TILE_TEXT_DARK : TEXT_PRIMARY; }    private void drawCell(Canvas c,float x,float y,float s,int color){p.setColor(color);c.drawRoundRect(x+2,y+2,x+s-2,y+s-2,5,5,p);}

    // 2048
    private void start2048(){for(int[] r:tiles)Arrays.fill(r,0);mergeScore=0;mergeOver=false;spawnTile();spawnTile();}
    private void spawnTile(){ArrayList<Integer> empty=new ArrayList<>();for(int i=0;i<16;i++)if(tiles[i/4][i%4]==0)empty.add(i);if(!empty.isEmpty()){int i=empty.get(random.nextInt(empty.size()));tiles[i/4][i%4]=random.nextInt(10)==0?4:2;}}
    private boolean mergeKey(int key){if(mergeOver){if(isConfirm(key))start2048();return true;}if(!(isLeft(key)||isRight(key)||isUp(key)||isDown(key)))return isConfirm(key);int[][] before=new int[4][4];for(int i=0;i<4;i++)before[i]=Arrays.copyOf(tiles[i],4);
        for(int line=0;line<4;line++){int[] vals=new int[4];for(int k=0;k<4;k++){int r=(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN)?(key==KeyEvent.KEYCODE_DPAD_UP?k:3-k):line;int col=(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT)?(key==KeyEvent.KEYCODE_DPAD_LEFT?k:3-k):line;vals[k]=tiles[r][col];}
            int[] compact=new int[4];int n=0;for(int v:vals)if(v!=0)compact[n++]=v;int[] merged=new int[4];int m=0;for(int i=0;i<n;i++){if(i+1<n&&compact[i]==compact[i+1]){merged[m++]=compact[i]*2;mergeScore+=compact[i]*2;i++;}else merged[m++]=compact[i];}
            for(int k=0;k<4;k++){int r=(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN)?(key==KeyEvent.KEYCODE_DPAD_UP?k:3-k):line;int col=(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT)?(key==KeyEvent.KEYCODE_DPAD_LEFT?k:3-k):line;tiles[r][col]=merged[k];}}
        if(!Arrays.deepEquals(before,tiles))spawnTile();mergeOver=isBoardFullAndStuck();return true;}
    private boolean isBoardFullAndStuck(){for(int r=0;r<4;r++)for(int c=0;c<4;c++){if(tiles[r][c]==0)return false;if(r<3&&tiles[r][c]==tiles[r+1][c])return false;if(c<3&&tiles[r][c]==tiles[r][c+1])return false;}return true;}
    private void draw2048(Canvas c){heading(c,"2048","方向键合并数字    OK 结束后重开","分数  "+mergeScore);float x=404,y=145,cell=104,gap=8;board(c,x-12,y-12,4*(cell+gap)+8,4*(cell+gap)+8);for(int r=0;r<4;r++)for(int col=0;col<4;col++){int v=tiles[r][col];int color=tileColor(v);p.setColor(color);float xx=x+col*(cell+gap),yy=y+r*(cell+gap);c.drawRoundRect(xx,yy,xx+cell,yy+cell,10,10,p);if(v>0){String s=""+v;p.setTextSize(v<100?34:27);p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));p.setColor(tileTextColor(v));c.drawText(s,xx+(cell-p.measureText(s))/2,yy+cell*.62f,p);}}if(mergeOver)overlay(c,"没有可移动的位置","OK 再来一局    返回 回大厅");}

    // Breakout: shared geometry for drawing, keyboard/remote motion, mouse and collisions.
    private void startBrick(long now){brickLevel=1;brickScore=0;lives=3;startBrickLevel(now);}
    private void startBrickLevel(long now){
        for(int r=0;r<4;r++)for(int col=0;col<10;col++)bricks[r][col]=r<Math.min(4,2+(brickLevel+1)/2)&&(brickLevel<3||(col+r+brickLevel)%4!=0);
        // The previous 1.5/1.9 px-per-frame ball was too slow on a TV. Keep
        // the first level comfortable, then increase speed with each level.
        brickSpeed=1.0f+(brickLevel-1)*.08f;
        paddleX=ballX=640;ballY=602;ballVX=(3.0f+(brickLevel-1)*.20f)*brickSpeed;ballVY=-(3.2f+(brickLevel-1)*.20f)*brickSpeed;
        ballLaunched=brickOver=brickWon=false;lastBrickFrame=now;
    }
    private boolean brickKey(int key,long now){
        if(isLeft(key)||isRight(key))return true;
        if(!isConfirm(key))return false;
        if(brickOver)startBrick(now);
        else if(brickWon){if(brickLevel<8){brickLevel++;startBrickLevel(now);}else startBrick(now);}
        else {ballLaunched=true;lastBrickFrame=now;}
        return true;
    }
    private void drawBrick(Canvas c,long now){
        p.setColor(BACKGROUND);c.drawRect(0,0,1280,720,p);
        text(c,"打砖块",40,55,UiTokens.SP_SUBTITLE,MINT,true);
        text(c,"第 "+brickLevel+" / 8 关 · 分数 "+brickScore+" · 生命 "+lives+" · 速度 x"+String.format(java.util.Locale.US,"%.1f",brickSpeed),240,53,UiTokens.SP_BODY,GOLD,false);
        text(c,"左右 / A D / 鼠标移动 · OK / 空格 / 左键发射",40,692,UiTokens.SP_CAPTION,MUTED,false);
        p.setColor(SURFACE);c.drawRect(40,90,1240,648,p);
        float elapsed=Math.min(.05f,Math.max(0,(now-lastBrickFrame)/1000f));
        if(!paused&&!brickOver&&!brickWon){
            paddleX=Math.max(140,Math.min(1140,paddleX+moveX*440*elapsed));
            if(!ballLaunched)ballX=paddleX;
            if(ballLaunched)updateBrick(now);else lastBrickFrame=now;
        }
        for(int r=0;r<4;r++)for(int col=0;col<10;col++)if(bricks[r][col]){
            p.setColor(colorFor(r+2));float xx=60+col*116,yy=118+r*38;
            c.drawRoundRect(xx,yy,xx+108,yy+28,6,6,p);
        }
        p.setColor(MINT);c.drawRoundRect(paddleX-94,626,paddleX+94,642,8,8,p);
        p.setColor(GOLD);c.drawCircle(ballX,ballY,10,p);
        if(brickOver)overlay(c,"游戏结束","OK / 空格 / 左键重来");
        else if(brickWon)overlay(c,brickLevel<8?"本关完成！":"全部通关！","OK / 左键继续");
        else if(!ballLaunched)centered(c,"OK / 空格 / 左键发射",550,UiTokens.SP_BODY,MUTED);
    }
    private void updateBrick(long now){
        float dt=Math.min(3.2f,Math.max(0,(now-lastBrickFrame)/16f));lastBrickFrame=now;
        ballX+=ballVX*dt;ballY+=ballVY*dt;
        if(ballX<50){ballX=50;ballVX=Math.abs(ballVX);}else if(ballX>1230){ballX=1230;ballVX=-Math.abs(ballVX);}
        if(ballY<100){ballY=100;ballVY=Math.abs(ballVY);}
        if(ballVY>0&&ballY>=616&&ballY<646&&Math.abs(ballX-paddleX)<103){ballVY=-Math.abs(ballVY);ballY=616;ballVX=Math.max(-2.8f,Math.min(2.8f,ballVX+(ballX-paddleX)*.008f));}
        boolean hit=false;
        for(int r=0;r<4&&!hit;r++)for(int col=0;col<10&&!hit;col++)if(bricks[r][col]){
            float xx=60+col*116,yy=118+r*38;
            if(ballX>xx-10&&ballX<xx+118&&ballY>yy-10&&ballY<yy+38){bricks[r][col]=false;ballVY=-ballVY;brickScore+=10;hit=true;}
        }
        if(ballY>658){lives--;ballLaunched=false;ballX=paddleX;ballY=602;if(lives<=0)brickOver=true;}
        boolean any=false;for(boolean[] row:bricks)for(boolean brick:row)any|=brick;if(!any)brickWon=true;
    }

    // Gomoku against a small deterministic heuristic opponent.
    private void startGomoku(){for(int[] r:stones)Arrays.fill(r,0);cursorX=cursorY=7;gomokuState=0;aiDue=0;}
    private boolean gomokuKey(int key,long now){
        if(choosingGomokuDifficulty){if(isLeft(key))gomokuDifficulty=Math.max(0,gomokuDifficulty-1);else if(isRight(key))gomokuDifficulty=Math.min(2,gomokuDifficulty+1);else if(isConfirm(key)){choosingGomokuDifficulty=false;startGomoku();}else return false;return true;}
        if(gomokuState!=0){if(isConfirm(key)){startGomoku();choosingGomokuDifficulty=true;}return true;}
        if(aiDue>0)return true;
        if(isLeft(key))cursorX=Math.max(0,cursorX-1);else if(isRight(key))cursorX=Math.min(14,cursorX+1);else if(isUp(key))cursorY=Math.max(0,cursorY-1);else if(isDown(key))cursorY=Math.min(14,cursorY+1);else if(isConfirm(key)){if(stones[cursorY][cursorX]==0){stones[cursorY][cursorX]=1;if(wins(stones,cursorX,cursorY,1))gomokuState=1;else if(boardFull())gomokuState=3;else aiDue=now+300;}}else return false;return true;
    }
    private void finishAiTurn(){aiDue=0;int[] ai=chooseAi();stones[ai[1]][ai[0]]=2;if(wins(stones,ai[0],ai[1],2))gomokuState=2;else if(boardFull())gomokuState=3;}
    private int[] chooseAi(){int bx=7,by=7,best=-1;ArrayList<int[]>near=new ArrayList<>();for(int y=0;y<15;y++)for(int x=0;x<15;x++)if(stones[y][x]==0){boolean adjacent=false;for(int yy=Math.max(0,y-1);yy<=Math.min(14,y+1);yy++)for(int xx=Math.max(0,x-1);xx<=Math.min(14,x+1);xx++)if(stones[yy][xx]!=0)adjacent=true;if(adjacent)near.add(new int[]{x,y});}if(gomokuDifficulty==0&&!near.isEmpty())return near.get(random.nextInt(near.size()));for(int y=0;y<15;y++)for(int x=0;x<15;x++)if(stones[y][x]==0){if(gomokuDifficulty==2&&immediateWin(x,y,2))return new int[]{x,y};if(gomokuDifficulty==2&&immediateWin(x,y,1))return new int[]{x,y};int own=positionScore(x,y,2),block=positionScore(x,y,1);int blockWeight=gomokuDifficulty==1?1:2;int score=own+block*blockWeight;if(score>best){best=score;bx=x;by=y;}}return new int[]{bx,by};}
    private boolean immediateWin(int x,int y,int side){stones[y][x]=side;boolean result=wins(stones,x,y,side);stones[y][x]=0;return result;}
    private int positionScore(int x,int y,int side){int score=0;int[][] dirs={{1,0},{0,1},{1,1},{1,-1}};for(int[] d:dirs){int n=1;for(int s:new int[]{-1,1}){int xx=x+d[0]*s,yy=y+d[1]*s;while(xx>=0&&xx<15&&yy>=0&&yy<15&&stones[yy][xx]==side){n++;xx+=d[0]*s;yy+=d[1]*s;}if(xx>=0&&xx<15&&yy>=0&&yy<15&&stones[yy][xx]==0)n++;}score+=n*n;}return score;}
    private boolean wins(int[][] b,int x,int y,int side){int[][]dirs={{1,0},{0,1},{1,1},{1,-1}};for(int[]d:dirs){int n=1;for(int s:new int[]{-1,1}){int xx=x+d[0]*s,yy=y+d[1]*s;while(xx>=0&&xx<15&&yy>=0&&yy<15&&b[yy][xx]==side){n++;xx+=d[0]*s;yy+=d[1]*s;}}if(n>=5)return true;}return false;}
    private boolean boardFull(){for(int[]r:stones)for(int v:r)if(v==0)return false;return true;}
    private void drawGomoku(Canvas c){heading(c,"五子棋","方向键移动棋子    OK 落子","难度："+new String[]{"初级","中级","高级"}[gomokuDifficulty]+" · 你执黑");float x=GOMOKU_X,y=GOMOKU_Y,g=GOMOKU_GAP;p.setColor(SURFACE_ELEVATED);c.drawRoundRect(x-20,y-20,x+14*g+20,y+14*g+20,UiTokens.RADIUS_CARD,UiTokens.RADIUS_CARD,p);p.setColor(OUTLINE_SOFT);p.setStrokeWidth(2);for(int i=0;i<15;i++){c.drawLine(x,y+i*g,x+14*g,y+i*g,p);c.drawLine(x+i*g,y,x+i*g,y+14*g,p);}for(int r=0;r<15;r++)for(int col=0;col<15;col++)if(stones[r][col]!=0){p.setColor(stones[r][col]==1?SURFACE_ELEVATED:TEXT_PRIMARY);c.drawCircle(x+col*g,y+r*g,14,p);}p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(UiTokens.FOCUS_STROKE);p.setColor(GOLD);c.drawCircle(x+cursorX*g,y+cursorY*g,17,p);p.setStyle(Paint.Style.FILL);if(choosingGomokuDifficulty){
        p.setColor(SURFACE_ELEVATED);c.drawRoundRect(350,260,930,450,UiTokens.RADIUS_SHEET,UiTokens.RADIUS_SHEET,p);centered(c,"左右选择难度 / 鼠标点击",312,UiTokens.SP_SUBTITLE,WHITE);
        String[] names={"初级","中级","高级"};for(int d=0;d<3;d++){p.setColor(d==gomokuDifficulty?PRIMARY:SURFACE);c.drawRoundRect(400+d*160,338,544+d*160,386,UiTokens.RADIUS_CARD,UiTokens.RADIUS_CARD,p);text(c,names[d],440+d*160,369,UiTokens.SP_TITLE,WHITE,false);}
        p.setColor(PRIMARY);c.drawRoundRect(530,398,750,438,UiTokens.RADIUS_CARD,UiTokens.RADIUS_CARD,p);centered(c,"OK / 点击开始",426,UiTokens.SP_BODY,WHITE);
    }else if(gomokuState!=0)overlay(c,gomokuState==1?"你赢了！":gomokuState==2?"电脑赢了":"平局","OK 再来一盘    返回 回大厅");else if(aiDue>0)overlay(c,"电脑思考中…","请稍等");}

    // Sokoban
    private void startSokoban(){LEVEL=SokobanLevels.padded(sokobanLevel);boxCount=0;sokobanWon=false;sokobanHistory.clear();for(int r=0;r<8;r++)for(int c=0;c<11;c++){char v=LEVEL[r].charAt(c);map[r][c]=v;if(v=='p'){playerCol=c;playerRow=r;}if(v=='b')boxCount++;}}
    private boolean sokobanKey(int key) {
        if (choosingSokobanLevel) { if(isLeft(key))sokobanLevel=Math.max(0,sokobanLevel-1);else if(isRight(key))sokobanLevel=Math.min(SokobanLevels.ALL.length-1,sokobanLevel+1);else if(isConfirm(key))choosingSokobanLevel=false;else return false;startSokoban();return true; }
        if (sokobanWon) { if (isConfirm(key)) { if(sokobanLevel<SokobanLevels.ALL.length-1){sokobanLevel++;startSokoban();}else choosingSokobanLevel=true; } return true; }
        if (isConfirm(key)) { undoSokoban(); return true; }
        int dx=0, dy=0;
        if (isLeft(key)) dx=-1;
        else if (isRight(key)) dx=1;
        else if (isUp(key)) dy=-1;
        else if (isDown(key)) dy=1;
        else return false;
        int nx=playerCol+dx, ny=playerRow+dy;
        if (map[ny][nx]=='#') return true;
        if (map[ny][nx]=='b') {
            int bx=nx+dx, by=ny+dy;
            if (map[by][bx]=='#' || map[by][bx]=='b') return true;
        }
        StringBuilder snapshot = new StringBuilder(88);
        for (char[] row : map) snapshot.append(row);
        if (sokobanHistory.size() == 500) sokobanHistory.remove(0);
        sokobanHistory.add(snapshot.toString());
        if (map[ny][nx]=='b') map[ny+dy][nx+dx]='b';
        map[playerRow][playerCol]=LEVEL[playerRow].charAt(playerCol)=='x'?'x':'.';
        playerCol=nx; playerRow=ny; map[ny][nx]='p';
        sokobanWon=allBoxesOnGoals();
        return true;
    }

    private void undoSokoban() {
        if (sokobanHistory.isEmpty()) return;
        String previous = sokobanHistory.remove(sokobanHistory.size()-1);
        for (int r=0;r<8;r++) for(int col=0;col<11;col++) {
            map[r][col]=previous.charAt(r*11+col);
            if (map[r][col]=='p') { playerRow=r; playerCol=col; }
        }
        sokobanWon=false;
    }
    private boolean allBoxesOnGoals(){int goals=0,boxes=0;for(int r=0;r<8;r++)for(int c=0;c<11;c++){if(LEVEL[r].charAt(c)=='x')goals++;if(map[r][c]=='b')boxes++;}if(goals!=boxes)return false;for(int r=0;r<8;r++)for(int c=0;c<11;c++)if(LEVEL[r].charAt(c)=='x'&&map[r][c]!='b')return false;return true;}
    private void drawSokoban(Canvas c){heading(c,"推箱子","方向键推箱子    OK 撤回一步","第 "+(sokobanLevel+1)+" / "+SokobanLevels.ALL.length+" 关");if(choosingSokobanLevel){overlay(c,"选择关卡 "+(sokobanLevel+1),"左右选择    OK 开始");return;}float x=355,y=157,s=52;board(c,x-10,y-10,11*s+20,8*s+20);for(int r=0;r<8;r++)for(int col=0;col<11;col++){float xx=x+col*s,yy=y+r*s;char v=map[r][col];if(v=='#'){p.setColor(WALL);c.drawRoundRect(xx+2,yy+2,xx+s-2,yy+s-2,6,6,p);}else{p.setColor(FLOOR);c.drawRect(xx,yy,xx+s,yy+s,p);if(LEVEL[r].charAt(col)=='x'){p.setColor(GOLD);c.drawCircle(xx+s/2,yy+s/2,10,p);}if(v=='b'){p.setColor(BOX);c.drawRoundRect(xx+7,yy+7,xx+s-7,yy+s-7,7,7,p);}if(v=='p'){p.setColor(PRIMARY);c.drawCircle(xx+s/2,yy+s/2,16,p);}}}if(sokobanWon)overlay(c,"本关完成！",sokobanLevel+1<SokobanLevels.ALL.length?"OK 进入下一关":"OK 全部通关");}
}
