package tv.wanban.arcade;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.Random;

/** A compact, dependency-free TV arcade screen and first two games. */
final class ArcadeView extends View {
    private final java.text.SimpleDateFormat clockFormat=new java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault());
    private String clockText="";
    private long clockMinute=-1;
    private static final int MENU = 0, SNAKE = 1, TANKS = 2;
    private static final float W = 1280, H = 720;
    private static final int BG = 0xff111b16, PANEL = 0xff1b2b22, PANEL_HI = 0xff2a4032;
    private static final int MINT = 0xff9cb69c, GOLD = 0xffbcb08b, WHITE = 0xffced8cc;
    private final Paint p = new Paint(3);
    private final SharedPreferences prefs;
    private final Random random = new Random();
    private final GamepadInput gamepadInput = new GamepadInput();
    private final RemoteMiniGames remoteGames = new RemoteMiniGames();
    private int screen = MENU, selected = 0, highScore;
    private final GameViewport viewport = new GameViewport();
    private final ArcadeInput input = new ArcadeInput();
    private long repeatAt;
    private int repeatAction = -1, pointerDownScreen = -1, pointerDownCard = -1;
    private boolean pointerDown;
    private long lastMove;
    private boolean paused, over, tankWon;
    private int tankLevel=1;

    // Snake state
    private final ArrayList<Integer> snake = new ArrayList<>();
    private final SnakeTurnBuffer snakeTurns = new SnakeTurnBuffer();
    private int direction = 1, food, snakeScore;
    private int navigationDirection = -1;

    // Tank state; all coordinates use the 1280x720 design space.
    private float playerX = 250, playerY = 360, playerAngle;
    private long lastTankStep;
    private final ArrayList<Bullet> bullets = new ArrayList<>();
    private final ArrayList<Enemy> enemies = new ArrayList<>();

    ArcadeView(Context context) {
        super(context);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        prefs = context.getSharedPreferences("wanban_local", Context.MODE_PRIVATE);
        highScore = prefs.getInt("snake_best", 0);
        remoteGames.setPreferences(prefs);
        setFocusable(true);
        setClickable(true);
    }

    @Override protected void onDraw(Canvas raw) {
        super.onDraw(raw);
        viewport.resize(getWidth(), getHeight());
        raw.save();
        raw.translate(viewport.left, viewport.top);
        raw.scale(viewport.scale, viewport.scale);
        raw.drawColor(BG);
        long now = SystemClock.uptimeMillis();
        remoteGames.setMovement(stronger(input.x(), gamepadInput.movementX()), stronger(input.y(), gamepadInput.movementY()));
        if (screen == SNAKE) drawSnake(raw, now);
        else if (screen == TANKS) drawTanks(raw, now);
        else if (screen >= RemoteMiniGames.TETRIS) remoteGames.draw(raw, screen, now);
        else drawMenu(raw);
        if (screen != MENU && GameCatalog.mouse(screen)) drawMouseButtons(raw);
        raw.restore();
        postInvalidateDelayed(32);
    }

    private void drawMenu(Canvas c) {
        text(c, "玩伴 TV", 78, 82, 44, MINT, true);
        text(c, "方向键 / WASD 选择 · OK / Enter 进入 · 鼠标点击", 80, 125, 21, 0xffa5b3a6, false);
        String[] titles = GameCatalog.TITLES, icons = GameCatalog.ICONS;
        int[] accents = {MINT, GOLD, 0xff94b0a5, 0xffb3ac8b, 0xffa2b7a0, 0xffb9ac9d, 0xffa8b98d, 0xffb8aa91, 0xff9bac8d, 0xff9aa88d, 0xffb5aa86, 0xff99aa91, 0xffb7a680};
        for (int i = 0; i < titles.length; i++) {
            float x = GameCatalog.cardX(i), y = GameCatalog.cardY(i);
            card(c, x, y, 370, 90, selected == i);
            p.setColor(accents[i]); c.drawRoundRect(x+14,y+25,x+72,y+83,14,14,p);
            p.setColor(BG); p.setTextSize(icons[i].length() > 2 ? 17 : 25); p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));
            c.drawText(icons[i],x+43-p.measureText(icons[i])/2,y+61,p);
            text(c, titles[i], x+88, y+43, 23, WHITE, true);
            drawDevices(c, GameCatalog.devices(i+1), x+90, y+72);
        }
        text(c, "设备图标：遥控器 / 键盘 / 手柄 / 鼠标 · Esc / 返回键回大厅", 80, 665, 16, 0xff899c8d, false);
    }

    private void card(Canvas c, float x, float y, float w, float h, boolean focus) {
        p.setColor(focus ? PANEL_HI : PANEL);
        c.drawRoundRect(x, y, x + w, y + h, 24, 24, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(focus ? 4 : 1);
        p.setColor(focus ? MINT : 0xff3c5040);
        c.drawRoundRect(x + 2, y + 2, x + w - 2, y + h - 2, 24, 24, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void startSnake() {
        screen = SNAKE; paused = false; over = false; snakeScore = 0;
        snake.clear(); snake.add(cell(6, 7)); snake.add(cell(5, 7)); snake.add(cell(4, 7));
        direction = 1; snakeTurns.reset(); placeFood(); lastMove = SystemClock.uptimeMillis();
        invalidate();
    }

    private int cell(int x, int y) { return y * 24 + x; }
    private void placeFood() {
        if (snake.size() == 24 * 14) { food = -1; over = true; return; }
        do { food = random.nextInt(24 * 14); } while (snake.contains(food));
    }

    private void drawSnake(Canvas c, long now) {
        if (!paused && !over && now - lastMove >= 215) { stepSnake(); lastMove = now; }
        panel(c, 70, 48, 1210, 684);
        text(c, "贪吃蛇", 130, 102, 32, MINT, true);
        text(c, "分数  " + snakeScore + "     最高分  " + highScore, 640, 100, 20, WHITE, false);
        drawClock(c, 1110, 100);
        float left = 184, top = 132, cw = 38, ch = 36;
        p.setColor(0xff14211a); c.drawRoundRect(left - 8, top - 8, left + 24*cw + 8, top + 14*ch + 8, 18, 18, p);
        for (int i = 0; i < 24 * 14; i++) {
            float x = left + (i % 24) * cw, y = top + (i / 24) * ch;
            p.setColor(i == food ? GOLD : (snake.contains(i) ? MINT : 0xff293c2f));
            float inset = i == food || snake.contains(i) ? 3 : 13;
            c.drawRoundRect(x + inset, y + inset, x + cw - inset, y + ch - inset, 7, 7, p);
        }
        text(c, "方向键 / WASD 移动    OK / Enter 暂停    Esc / 返回回大厅", 300, 650, 19, 0xffafbfaf, false);
        if (paused || over) {
            overlay(c, paused ? "已暂停" : "游戏结束", over ? "OK 再来一局     返回 回大厅" : "OK 继续     返回 回大厅");
        }
    }

    private void stepSnake() {
        direction = snakeTurns.advance();
        int head = snake.get(0), x = head % 24, y = head / 24;
        if (direction == 0) y--; else if (direction == 1) x++; else if (direction == 2) y++; else x--;
        if (x < 0 || x >= 24 || y < 0 || y >= 14) { endSnake(); return; }
        int next = cell(x, y);
        boolean eating = next == food;
        if (snake.contains(next) && !(next == snake.get(snake.size() - 1) && !eating)) { endSnake(); return; }
        snake.add(0, next);
        if (eating) { snakeScore += 10; if (snakeScore > highScore) { highScore = snakeScore; prefs.edit().putInt("snake_best", highScore).apply(); } placeFood(); }
        else snake.remove(snake.size() - 1);
    }

    private void endSnake() { over = true; }

    private void startTanks() {
        screen = TANKS; paused = false; tankLevel = 1; gamepadInput.reset(); startTankLevel();
    }
    private void startTankLevel() {
        over=false;tankWon=false;playerX=250;playerY=360;playerAngle=0;bullets.clear();enemies.clear();
        int count=Math.min(6,1+tankLevel);
        float[][] spots={{940,250},{1010,490},{820,150},{1120,360},{760,560},{1080,590}};
        for(int i=0;i<count;i++)enemies.add(new Enemy(spots[i][0],spots[i][1]));
        lastTankStep=SystemClock.uptimeMillis();invalidate();
    }

    private void drawTanks(Canvas c, long now) {
        p.setColor(0xff14211a); c.drawRect(0, 0, W, H, p);
        p.setColor(0xff23372a); p.setStrokeWidth(1);
        for (int x=40;x<1240;x+=48) c.drawLine(x,90,x,650,p);
        for (int y=100;y<650;y+=48) c.drawLine(40,y,1240,y,p);
        text(c,"坦克大战",40,58,28,GOLD,true);
        text(c,"第 "+tankLevel+" / 6 关 · 四方向移动 · J / 空格开火 · P / START 暂停",270,56,18,WHITE,false);
        block(c,540,275); block(c,588,275); block(c,540,323); block(c,780,420);
        if(!paused&&!over) updateTanks(now); else lastTankStep=now;
        tank(c,playerX,playerY,playerAngle,0xff8aab8c,true);
        for(Enemy enemy:enemies) tank(c,enemy.x,enemy.y,enemy.angle,0xffb39b87,false);
        for(Bullet bullet:bullets){p.setColor(GOLD);c.drawCircle(bullet.x,bullet.y,7,p);}
        text(c,"目标剩余 "+enemies.size()+" · Esc / 返回回大厅",40,685,18,0xffafbfaf,false);
        if(enemies.isEmpty()){over=true;tankWon=true;}
        if(paused||over) overlay(c,over?(tankWon?(tankLevel<6?"本关完成！":"全部通关！"):"被击中了"):"已暂停",over&&tankWon&&tankLevel<6?"OK / A / Enter 下一关":"OK / A / Enter 继续或重玩 · 返回回大厅");
    }

    private void updateTanks(long now) {
        float step=Math.min(3f, Math.max(0,(now-lastTankStep)/32f));
        lastTankStep=now;
        float moveX=stronger(input.x(),gamepadInput.movementX());
        float moveY=stronger(input.y(),gamepadInput.movementY());
        // Quantize movement to one axis. Diagonal tank motion is difficult to
        // control with a remote and makes wall collisions unpredictable.
        if(Math.abs(moveX)>=Math.abs(moveY)) moveY=0; else moveX=0;
        float aimX = gamepadInput.rightX();
        float aimY = gamepadInput.rightY();
        if (Math.abs(aimX) > .05f || Math.abs(aimY) > .05f) {
            if(Math.abs(aimX)>=Math.abs(aimY))playerAngle=aimX>=0?0:(float)Math.PI;else playerAngle=aimY>=0?(float)Math.PI/2f:(float)-Math.PI/2f;
        } else if (Math.abs(moveX) > .05f || Math.abs(moveY) > .05f) {
            if(Math.abs(moveX)>=Math.abs(moveY))playerAngle=moveX>=0?0:(float)Math.PI;else playerAngle=moveY>=0?(float)Math.PI/2f:(float)-Math.PI/2f;
        }
        if (Math.abs(moveX) > .05f || Math.abs(moveY) > .05f) movePlayer(moveX * 6.7f * step, moveY * 6.7f * step);
        moveBullets(step);
        for (Enemy e : enemies) {
            float a = (float)Math.atan2(playerY - e.y, playerX - e.x);
            e.angle = a;
            float ex = e.x + (float)Math.cos(a) * .74f * step;
            float ey = e.y + (float)Math.sin(a) * .74f * step;
            if (!nearBlock(ex, ey) && dist(ex, ey, playerX, playerY) > 82) { e.x = ex; e.y = ey; }
            e.cooldown -= step;
            if (e.cooldown <= 0) {
                bullets.add(new Bullet(e.x + (float)Math.cos(a)*26, e.y + (float)Math.sin(a)*26, a, false));
                e.cooldown = 84 + random.nextInt(75);
            }
        }
    }

    private void movePlayer(float dx, float dy) {
        float nx = clamp(playerX + dx, 65, 1215), ny = clamp(playerY + dy, 110, 625);
        if (!nearBlock(nx, ny)) { playerX = nx; playerY = ny; }
    }
    private boolean nearBlock(float x, float y) {
        return (x > 515 && x < 650 && y > 250 && y < 370) || (x > 755 && x < 840 && y > 390 && y < 475);
    }
    private void fire() {
        if (screen != TANKS || paused || over) return;
        bullets.add(new Bullet(playerX + (float)Math.cos(playerAngle)*32, playerY + (float)Math.sin(playerAngle)*32, playerAngle, true));
    }
    private void moveBullets(float step) {
        Iterator<Bullet> it = bullets.iterator();
        while (it.hasNext()) {
            Bullet b = it.next(); b.x += Math.cos(b.angle) * 13 * step; b.y += Math.sin(b.angle) * 13 * step;
            if (b.x < 40 || b.x > 1240 || b.y < 90 || b.y > 650 || nearBlock(b.x,b.y)) { it.remove(); continue; }
            if (b.fromPlayer) {
                boolean hit = false;
                Iterator<Enemy> ei = enemies.iterator();
                while (ei.hasNext()) { Enemy e = ei.next(); if (dist(b.x,b.y,e.x,e.y) < 31) { ei.remove(); hit = true; break; } }
                if (hit) it.remove();
            } else if (dist(b.x,b.y,playerX,playerY) < 27) { over = true; it.remove(); }
        }
    }

    private void block(Canvas c, float x, float y) {
        p.setColor(0xff637c68); c.drawRoundRect(x, y, x+42, y+42, 6, 6, p);
        p.setColor(0xff859883); c.drawRect(x+4,y+4,x+38,y+9,p);
    }
    private void tank(Canvas c, float x, float y, float a, int color, boolean player) {
        c.save(); c.rotate((float)Math.toDegrees(a), x, y);
        p.setColor(color); c.drawRoundRect(x-22,y-19,x+22,y+19,8,8,p);
        p.setColor(0xff1f3025); c.drawRoundRect(x-25,y-22,x-14,y+22,4,4,p); c.drawRoundRect(x+14,y-22,x+25,y+22,4,4,p);
        p.setColor(player ? 0xffbbcbb6 : 0xffbfb9a5); c.drawCircle(x,y,10,p);
        p.setColor(GOLD); c.drawRoundRect(x+3,y-4,x+37,y+4,3,3,p);
        c.restore();
    }

    private void panel(Canvas c, float l, float t, float r, float b) { p.setColor(PANEL); c.drawRoundRect(l,t,r,b,24,24,p); }
    private void overlay(Canvas c, String title, String hint) {
        p.setColor(0xf0203026); c.drawRoundRect(390, 260, 890, 460, 22, 22, p);
        text(c, title, 0, 335, 34, WHITE, true, true);
        text(c, hint, 0, 395, 18, MINT, false, true);
    }
    private void text(Canvas c, String s, float x, float y, float size, int color, boolean bold) { text(c,s,x,y,size,color,bold,false); }
    private void text(Canvas c, String s, float x, float y, float size, int color, boolean bold, boolean center) {
        p.setColor(color); p.setTextSize(size); p.setTypeface(bold ? Typeface.create("sans-serif",Typeface.BOLD) : Typeface.create("sans-serif",Typeface.NORMAL));
        if (center) x = (W - p.measureText(s))/2f;
        c.drawText(s,x,y,p);
    }
    private void drawClock(Canvas c, float right, float baseline) {
        long now=System.currentTimeMillis();
        if(now/60000!=clockMinute){clockMinute=now/60000;clockText=clockFormat.format(new java.util.Date(now));}
        p.setTextSize(19);p.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));p.setColor(0xff8f9e8d);
        c.drawText(clockText,right-p.measureText(clockText),baseline,p);
    }
    private float clamp(float v,float lo,float hi) { return Math.max(lo,Math.min(hi,v)); }
    private float dist(float x1,float y1,float x2,float y2) { return (float)Math.hypot(x1-x2,y1-y2); }

    boolean handleBack() {
        if(screen==MENU)return false;
        resetController();screen=MENU;paused=over=false;invalidate();return true;
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        boolean controller=GamepadInput.isControllerKeyEvent(event);
        boolean controllerHandled=controller && gamepadInput.onKeyDown(event);
        int action=ArcadeInput.map(screen,keyCode,controller);
        if(action==ArcadeInput.NONE)return controllerHandled || super.onKeyDown(keyCode,event);
        long now=SystemClock.uptimeMillis();
        if(event.getRepeatCount()>0){
            if(!input.isHeld(action) || !ArcadeInput.repeats(screen,action))return true;
            if(action!=repeatAction || now-repeatAt>=140){repeatAt=now;repeatAction=action;dispatchAction(action,now);}
            return true;
        }
        input.press(event.getDeviceId(),keyCode,action);
        repeatAt=now;repeatAction=action;
        if(action==KeyEvent.KEYCODE_BACK && screen==MENU)return super.onKeyDown(keyCode,event);
        boolean wasPaused=screen>=RemoteMiniGames.TETRIS?remoteGames.isPaused():paused;
        boolean handled=dispatchAction(action,now);
        if(wasPaused || (screen>=RemoteMiniGames.TETRIS?remoteGames.isPaused():paused))resetController();
        return handled || controllerHandled || super.onKeyDown(keyCode,event);
    }

    private boolean dispatchAction(int action,long now) {
        if(action==KeyEvent.KEYCODE_BACK)return handleBack();
        if(screen==MENU){
            if(action==KeyEvent.KEYCODE_DPAD_CENTER){startSelected();return true;}
            if(isDirection(action)){moveMenuSelection(action);return true;}
            return false;
        }
        if(screen==TANKS || screen==SNAKE){
            if(action==KeyEvent.KEYCODE_MENU){
                if(over){if(screen==TANKS){if(tankWon&&tankLevel<6){tankLevel++;startTankLevel();}else startTanks();}else startSnake();}
                else {paused=!paused;lastTankStep=lastMove=now;resetController();}
                return true;
            }
            if(action==KeyEvent.KEYCODE_DPAD_CENTER){
                if(over){if(screen==TANKS){if(tankWon&&tankLevel<6){tankLevel++;startTankLevel();}else startTanks();}else startSnake();}
                else if(paused){paused=false;lastTankStep=lastMove=now;resetController();}
                else if(screen==TANKS)fire();else {paused=true;resetController();}
                return true;
            }
            if(isDirection(action)){
                if(screen==SNAKE&&!paused&&!over)snakeTurns.offer(directionIndex(action));
                return true;
            }
            return false;
        }
        return remoteGames.onKeyDown(screen,action,now);
    }

    private void startSelected() {
        resetController();screen=selected+1;
        if(screen==SNAKE)startSnake();else if(screen==TANKS)startTanks();
        else remoteGames.start(screen,SystemClock.uptimeMillis());
        invalidate();
    }
    private void moveMenuSelection(int key) {
        if(key==KeyEvent.KEYCODE_DPAD_LEFT&&selected%3>0)selected--;
        else if(key==KeyEvent.KEYCODE_DPAD_RIGHT&&selected%3<2)selected++;
        else if(key==KeyEvent.KEYCODE_DPAD_UP&&selected>=3)selected-=3;
        else if(key==KeyEvent.KEYCODE_DPAD_DOWN&&selected<12)selected=Math.min(12,selected+3);
        invalidate();
    }
    @Override public boolean onKeyUp(int key,KeyEvent event) {
        boolean controller=GamepadInput.isControllerKeyEvent(event);
        boolean handled=gamepadInput.onKeyUp(event);
        input.release(event.getDeviceId(),key);
        int action=ArcadeInput.map(screen,key,controller);
        if(screen>=RemoteMiniGames.TETRIS && action!=ArcadeInput.NONE)
            handled=remoteGames.onKeyUp(screen,action,SystemClock.uptimeMillis()) || handled;
        return handled || action!=ArcadeInput.NONE || super.onKeyUp(key,event);
    }
    private boolean isDirection(int key){return key>=KeyEvent.KEYCODE_DPAD_UP&&key<=KeyEvent.KEYCODE_DPAD_RIGHT;}
    private int directionIndex(int key){return key==KeyEvent.KEYCODE_DPAD_UP?0:key==KeyEvent.KEYCODE_DPAD_RIGHT?1:key==KeyEvent.KEYCODE_DPAD_DOWN?2:3;}
    private float stronger(float a,float b){return Math.abs(a)>Math.abs(b)?a:b;}

    @Override public boolean onGenericMotionEvent(MotionEvent event) {
        if(event.isFromSource(InputDevice.SOURCE_MOUSE)){
            if(event.getActionMasked()==MotionEvent.ACTION_HOVER_MOVE || event.getActionMasked()==MotionEvent.ACTION_MOVE)
                return pointerMove(event) || super.onGenericMotionEvent(event);
            return super.onGenericMotionEvent(event);
        }
        if(gamepadInput.onGenericMotionEvent(event)){
            if(screen!=TANKS && screen!=RemoteMiniGames.PLANE_WARS && screen!=RemoteMiniGames.BRICK_BREAKER){
                float x=gamepadInput.movementX(),y=gamepadInput.movementY();
                int next=Math.max(Math.abs(x),Math.abs(y))<.45f?-1:Math.abs(x)>=Math.abs(y)?
                    (x>0?KeyEvent.KEYCODE_DPAD_RIGHT:KeyEvent.KEYCODE_DPAD_LEFT):
                    (y>0?KeyEvent.KEYCODE_DPAD_DOWN:KeyEvent.KEYCODE_DPAD_UP);
                if(next!=navigationDirection&&next!=-1)dispatchAction(ArcadeInput.map(screen,next,true),SystemClock.uptimeMillis());
                navigationDirection=next;
            }
            return true;
        }
        return super.onGenericMotionEvent(event);
    }
    @Override public boolean onHoverEvent(MotionEvent event) {
        if(event.isFromSource(InputDevice.SOURCE_MOUSE))return pointerMove(event) || super.onHoverEvent(event);
        return super.onHoverEvent(event);
    }
    private boolean pointerMove(MotionEvent event) {
        viewport.resize(getWidth(),getHeight());
        float x=viewport.x(event.getX()),y=viewport.y(event.getY());
        if(screen==MENU){int card=GameCatalog.cardAt(x,y);if(card>=0){selected=card;invalidate();}return true;}
        return remoteGames.onPointerMove(screen,x,y);
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        boolean mouse=event.isFromSource(InputDevice.SOURCE_MOUSE);
        boolean touch=event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN);
        if(!mouse&&!touch)return super.onTouchEvent(event);
        viewport.resize(getWidth(),getHeight());
        float x=viewport.x(event.getX()),y=viewport.y(event.getY());
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                if(mouse&&!event.isButtonPressed(MotionEvent.BUTTON_PRIMARY))return false;
                requestFocus();pointerDown=true;pointerDownScreen=screen;pointerDownCard=GameCatalog.cardAt(x,y);
                pointerMove(event);return true;
            case MotionEvent.ACTION_MOVE: return pointerMove(event) || pointerDown;
            case MotionEvent.ACTION_UP:
                if(!pointerDown)return false;
                pointerDown=false;
                if(screen!=pointerDownScreen)return true;
                if(screen==MENU){int card=GameCatalog.cardAt(x,y);if(card>=0&&card==pointerDownCard){performClick();selected=card;startSelected();}return true;}
                if(GameCatalog.mouse(screen)){
                    if(GameCatalog.inside(x,y,990,662,108,40)){performClick();handleBack();return true;}
                    if(GameCatalog.inside(x,y,1112,662,128,40)){performClick();remoteGames.onKeyDown(screen,KeyEvent.KEYCODE_MENU,SystemClock.uptimeMillis());resetController();return true;}
                    return remoteGames.onPointerClick(screen,x,y,SystemClock.uptimeMillis());
                }
                return false;
            case MotionEvent.ACTION_CANCEL: pointerDown=false;return true;
            default:return super.onTouchEvent(event);
        }
    }
    @Override public boolean performClick(){super.performClick();return true;}
    private void drawMouseButtons(Canvas c) {
        card(c,990,662,108,40,false);card(c,1112,662,128,40,false);
        text(c,"回大厅",1010,689,18,MINT,false);
        text(c,remoteGames.isPaused()?"继续":"暂停",1154,689,18,MINT,false);
    }
    private void drawDevices(Canvas c,int mask,float x,float y) {
        for(int kind:new int[]{GameCatalog.REMOTE,GameCatalog.KEYBOARD,GameCatalog.GAMEPAD,GameCatalog.MOUSE}){
            if((mask&kind)==0)continue;
            p.setColor(MINT);p.setStrokeWidth(2);p.setStyle(Paint.Style.STROKE);
            if(kind==GameCatalog.REMOTE){c.drawRoundRect(x+6,y-10,x+18,y+12,4,4,p);c.drawCircle(x+12,y+1,3,p);}
            else if(kind==GameCatalog.KEYBOARD){c.drawRoundRect(x,y-8,x+27,y+10,3,3,p);for(int i=0;i<4;i++)c.drawLine(x+5+i*5,y-3,x+5+i*5,y+5,p);}
            else if(kind==GameCatalog.GAMEPAD){c.drawRoundRect(x,y-7,x+28,y+11,6,6,p);c.drawLine(x+5,y+2,x+13,y+2,p);c.drawLine(x+9,y-2,x+9,y+6,p);c.drawCircle(x+21,y,2,p);}
            else {c.drawRoundRect(x+5,y-10,x+21,y+12,8,8,p);c.drawLine(x+13,y-8,x+13,y-1,p);}
            p.setStyle(Paint.Style.FILL);x+=43;
        }
    }
    void pauseForBackground() {
        long now=SystemClock.uptimeMillis();
        if(screen!=MENU)paused=true;
        remoteGames.pause(now);resetController();invalidate();
    }
    void resetController() {
        gamepadInput.reset();input.clear();navigationDirection=-1;pointerDown=false;
        remoteGames.releaseInputs();
    }

    private static final class Bullet {
        float x,y,angle; boolean fromPlayer;
        Bullet(float x,float y,float angle,boolean fromPlayer) { this.x=x;this.y=y;this.angle=angle;this.fromPlayer=fromPlayer; }
    }
    private static final class Enemy {
        float x,y,angle; float cooldown;
        Enemy(float x,float y) { this.x=x;this.y=y;this.cooldown=20; }
    }
}
