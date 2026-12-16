package tv.wanban.arcade;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.Random;

/** A compact, dependency-free TV arcade screen and first two games. */
final class ArcadeView extends View {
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
    private float scale = 1f, offsetX, offsetY;
    private long lastMove;
    private boolean paused, over, tankWon;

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
    }

    @Override protected void onDraw(Canvas raw) {
        super.onDraw(raw);
        float sx = getWidth() / W, sy = getHeight() / H;
        scale = Math.min(sx, sy);
        offsetX = (getWidth() - W * scale) / 2f;
        offsetY = (getHeight() - H * scale) / 2f;
        raw.save();
        raw.translate(offsetX, offsetY);
        raw.scale(scale, scale);
        raw.drawColor(BG);
        long now = SystemClock.uptimeMillis();
        if (screen == SNAKE) drawSnake(raw, now);
        else if (screen == TANKS) drawTanks(raw, now);
        else if (screen >= RemoteMiniGames.TETRIS) remoteGames.draw(raw, screen, now);
        else drawMenu(raw);
        raw.restore();
        postInvalidateDelayed(32);
    }

    private void drawMenu(Canvas c) {
        text(c, "玩伴 TV", 78, 82, 44, MINT, true);
        text(c, "方向键选游戏     OK 开始     遥控器即可玩", 80, 125, 21, 0xffa5b3a6, false);
        String[] titles = {"贪吃蛇", "坦克大战", "俄罗斯方块", "2048", "打砖块", "五子棋", "推箱子", "斗地主", "小恐龙", "迷宫追逐", "天天过马路", "飞机大战"};
        String[] icons = {"S", "T", "方", "2048", "球", "五", "箱", "牌", "恐", "迷", "路", "机"};
        String[] controls = {"遥控器", "需要手柄", "遥控器", "遥控器", "遥控器", "遥控器", "遥控器", "遥控器", "遥控器", "遥控器", "遥控器", "遥控器"};
        int[] accents = {MINT, GOLD, 0xff94b0a5, 0xffb3ac8b, 0xffa2b7a0, 0xffb9ac9d, 0xffa8b98d, 0xffb8aa91, 0xff9bac8d, 0xff9aa88d, 0xffb5aa86, 0xff99aa91};
        for (int i = 0; i < titles.length; i++) {
            int col = i % 3, row = i / 3;
            float x = 52 + col * 395, y = 148 + row * 128;
            card(c, x, y, 370, 116, selected == i);
            p.setColor(accents[i]); c.drawRoundRect(x+14,y+25,x+72,y+83,14,14,p);
            p.setColor(BG); p.setTextSize(icons[i].length() > 2 ? 17 : 25); p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));
            c.drawText(icons[i],x+43-p.measureText(icons[i])/2,y+61,p);
            text(c, titles[i], x+88, y+51, 24, WHITE, true);
            text(c, controls[i], x+88, y+82, 16, accents[i], false);
            if (i == 0) text(c, "最高分 " + highScore, x+220, y+82, 14, 0xffa5b3a6, false);
        }
        text(c, "单人小游戏 · 坦克大战需手柄，其余支持遥控器 · 返回键回大厅", 80, 665, 16, 0xff899c8d, false);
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

    private void drawSnakeIcon(Canvas c, float x, float y) {
        p.setColor(MINT);
        c.drawRoundRect(x, y, x + 142, y + 32, 16, 16, p);
        c.drawRoundRect(x + 110, y + 25, x + 142, y + 100, 16, 16, p);
        c.drawRoundRect(x + 40, y + 93, x + 126, y + 125, 16, 16, p);
        p.setColor(GOLD); c.drawCircle(x + 180, y + 108, 13, p);
    }

    private void drawTankIcon(Canvas c, float x, float y) {
        p.setColor(0xff4ba77e);
        c.drawRoundRect(x, y + 15, x + 150, y + 115, 18, 18, p);
        p.setColor(0xff173c37);
        c.drawRoundRect(x + 55, y + 40, x + 100, y + 88, 9, 9, p);
        p.setColor(GOLD); c.drawRect(x + 75, y + 8, x + 83, y + 62, p);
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
        panel(c, 90, 48, 1100, 625);
        text(c, "贪吃蛇", 130, 102, 32, MINT, true);
        text(c, "分数  " + snakeScore + "     最高分  " + highScore, 810, 100, 20, WHITE, false);
        drawClock(c, 1110, 100);
        float left = 220, top = 150, cw = 35, ch = 32;
        p.setColor(0xff14211a); c.drawRoundRect(left - 8, top - 8, left + 24*cw + 8, top + 14*ch + 8, 18, 18, p);
        for (int i = 0; i < 24 * 14; i++) {
            float x = left + (i % 24) * cw, y = top + (i / 24) * ch;
            p.setColor(i == food ? GOLD : (snake.contains(i) ? MINT : 0xff293c2f));
            float inset = i == food || snake.contains(i) ? 3 : 13;
            c.drawRoundRect(x + inset, y + inset, x + cw - inset, y + ch - inset, 7, 7, p);
        }
        text(c, "方向键移动    OK 暂停    返回键回大厅", 300, 650, 19, 0xffafbfaf, false);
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
        screen = TANKS; paused = false; over = false; tankWon = false; playerX = 250; playerY = 360; playerAngle = 0;
        bullets.clear(); enemies.clear(); gamepadInput.reset();
        enemies.add(new Enemy(940, 250)); enemies.add(new Enemy(1010, 490));
        lastTankStep = SystemClock.uptimeMillis(); invalidate();
    }

    private void drawTanks(Canvas c, long now) {
        panel(c, 60, 38, 1160, 645);
        text(c, "坦克大战 · 单人练习场", 95, 88, 29, GOLD, true);
        text(c, "左摇杆 / 十字键移动    右摇杆瞄准    A 开火    START 暂停", 410, 88, 17, WHITE, false);
        drawClock(c, 1110, 88);
        p.setColor(0xff14211a); c.drawRoundRect(90, 120, 1190, 620, 16, 16, p);
        p.setColor(0xff23372a); p.setStrokeWidth(1);
        for (int x = 105; x < 1190; x += 48) c.drawLine(x, 120, x, 620, p);
        for (int y = 135; y < 620; y += 48) c.drawLine(90, y, 1190, y, p);
        // Simple indestructible practice obstacles.
        block(c, 540, 275); block(c, 588, 275); block(c, 540, 323); block(c, 780, 420);
        tank(c, playerX, playerY, playerAngle, 0xff8aab8c, true);
        for (Enemy enemy : enemies) tank(c, enemy.x, enemy.y, enemy.angle, 0xffb39b87, false);
        if (!paused && !over) updateTanks(now);
        for (Bullet b : bullets) {
            p.setColor(GOLD); c.drawCircle(b.x, b.y, 7, p);
        }
        text(c, "摧毁全部目标！", 95, 657, 18, 0xffafbfaf, false);
        if (enemies.isEmpty()) { over = true; tankWon = true; }
        if (paused || over) overlay(c, over ? (tankWon ? "练习完成！" : "被击中了") : "已暂停", "A 再玩一次    SELECT 回大厅");
    }

    private void updateTanks(long now) {
        if (now - lastTankStep < 95) { moveBullets(); return; }
        lastTankStep = now;
        float moveX = gamepadInput.movementX();
        float moveY = gamepadInput.movementY();
        float aimX = gamepadInput.rightX();
        float aimY = gamepadInput.rightY();
        if (Math.abs(aimX) > .05f || Math.abs(aimY) > .05f) {
            playerAngle = (float)Math.atan2(aimY, aimX);
        } else if (Math.abs(moveX) > .05f || Math.abs(moveY) > .05f) {
            playerAngle = (float)Math.atan2(moveY, moveX);
        }
        if (Math.abs(moveX) > .05f || Math.abs(moveY) > .05f) movePlayer(moveX * 20, moveY * 20);
        moveBullets();
        for (Enemy e : enemies) {
            float a = (float)Math.atan2(playerY - e.y, playerX - e.x);
            e.angle = a;
            float ex = e.x + (float)Math.cos(a) * 2.2f;
            float ey = e.y + (float)Math.sin(a) * 2.2f;
            if (!nearBlock(ex, ey) && dist(ex, ey, playerX, playerY) > 82) { e.x = ex; e.y = ey; }
            e.cooldown--;
            if (e.cooldown <= 0) {
                bullets.add(new Bullet(e.x + (float)Math.cos(a)*26, e.y + (float)Math.sin(a)*26, a, false));
                e.cooldown = 28 + random.nextInt(25);
            }
        }
    }

    private void movePlayer(float dx, float dy) {
        float nx = clamp(playerX + dx, 120, 1150), ny = clamp(playerY + dy, 150, 590);
        if (!nearBlock(nx, ny)) { playerX = nx; playerY = ny; }
    }
    private boolean nearBlock(float x, float y) {
        return (x > 515 && x < 650 && y > 250 && y < 370) || (x > 755 && x < 840 && y > 390 && y < 475);
    }
    private void fire() {
        if (screen != TANKS || paused || over) return;
        bullets.add(new Bullet(playerX + (float)Math.cos(playerAngle)*32, playerY + (float)Math.sin(playerAngle)*32, playerAngle, true));
    }
    private void moveBullets() {
        Iterator<Bullet> it = bullets.iterator();
        while (it.hasNext()) {
            Bullet b = it.next(); b.x += Math.cos(b.angle) * 13; b.y += Math.sin(b.angle) * 13;
            if (b.x < 90 || b.x > 1190 || b.y < 120 || b.y > 620 || nearBlock(b.x,b.y)) { it.remove(); continue; }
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
        String time = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(new java.util.Date());
        p.setTextSize(19); p.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL)); p.setColor(0xff8f9e8d);
        c.drawText(time, right-p.measureText(time), baseline, p);
    }
    private float clamp(float v,float lo,float hi) { return Math.max(lo,Math.min(hi,v)); }
    private float dist(float x1,float y1,float x2,float y2) { return (float)Math.hypot(x1-x2,y1-y2); }

    boolean handleBack() {
        if (screen == MENU) return false;
        screen = MENU; paused = false; over = false; gamepadInput.reset(); invalidate(); return true;
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (gamepadInput.onKeyDown(event)) {
            if (event.getRepeatCount() == 0) handleGamepadPress(keyCode);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            return handleBack() || super.onKeyDown(keyCode, event);
        }
        if (event.getRepeatCount() > 0 && (isRemoteConfirm(keyCode) || keyCode == KeyEvent.KEYCODE_MENU || screen == SNAKE)) return true;
        return handleRemoteKeyDown(keyCode, event);
    }

    private void handleGamepadPress(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_BUTTON_SELECT) {
            if (screen != MENU) handleBack();
            return;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_START) {
            if (screen == TANKS) { if (over) startTanks(); else { paused = !paused; invalidate(); } }
            else if (screen == SNAKE) { if (over) startSnake(); else { paused = !paused; invalidate(); } }
            else if (screen >= RemoteMiniGames.TETRIS) remoteGames.onKeyDown(screen, KeyEvent.KEYCODE_MENU, SystemClock.uptimeMillis());
            return;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_A || keyCode == KeyEvent.KEYCODE_DPAD_CENTER) {
            if (screen == MENU) startSelected();
            else if (screen == SNAKE) { if (over) startSnake(); else { paused = !paused; invalidate(); } }
            else if (screen == TANKS) { if (over) startTanks(); else if (paused) paused = false; else fire(); }
            else if (screen >= RemoteMiniGames.TETRIS) remoteGames.onKeyDown(screen, KeyEvent.KEYCODE_DPAD_CENTER, SystemClock.uptimeMillis());
            return;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (screen == MENU) moveMenuSelection(keyCode);
            else if (screen == SNAKE && !paused && !over) queueSnake(keyCode == KeyEvent.KEYCODE_DPAD_UP ? 0 : 3);
            else if (screen >= RemoteMiniGames.TETRIS) remoteGames.onKeyDown(screen, keyCode, SystemClock.uptimeMillis());
        } else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (screen == MENU) moveMenuSelection(keyCode);
            else if (screen == SNAKE && !paused && !over) queueSnake(keyCode == KeyEvent.KEYCODE_DPAD_DOWN ? 2 : 1);
            else if (screen >= RemoteMiniGames.TETRIS) remoteGames.onKeyDown(screen, keyCode, SystemClock.uptimeMillis());
        }
    }

    private boolean handleRemoteKeyDown(int keyCode, KeyEvent event) {
        if (screen == MENU) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) { moveMenuSelection(keyCode); return true; }
            if (isRemoteConfirm(keyCode)) { startSelected(); return true; }
        } else if (screen == SNAKE) {
            if (over && isRemoteConfirm(keyCode)) { startSnake(); return true; }
            if (isRemoteConfirm(keyCode)) { paused = !paused; invalidate(); return true; }
            if (!paused) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) queueSnake(0);
                else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) queueSnake(1);
                else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) queueSnake(2);
                else if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) queueSnake(3);
                else return super.onKeyDown(keyCode,event);
                return true;
            }
        } else if (screen >= RemoteMiniGames.TETRIS) {
            return remoteGames.onKeyDown(screen, keyCode, SystemClock.uptimeMillis()) || super.onKeyDown(keyCode, event);
        }
        return super.onKeyDown(keyCode, event);
    }

    private void startSelected() {
        screen = selected + 1;
        if (screen == SNAKE) startSnake();
        else if (screen == TANKS) startTanks();
        else remoteGames.start(screen, SystemClock.uptimeMillis());
        invalidate();
    }

    private void moveMenuSelection(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && selected % 3 > 0) selected--;
        else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && selected % 3 < 2 && selected < 11) selected++;
        else if (keyCode == KeyEvent.KEYCODE_DPAD_UP && selected >= 3) selected -= 3;
        else if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && selected < 9) selected = Math.min(11, selected + 3);
        invalidate();
    }

    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (screen >= RemoteMiniGames.TETRIS && remoteGames.onKeyUp(screen, keyCode, SystemClock.uptimeMillis())) return true;
        if (gamepadInput.onKeyUp(event)) return true;
        if (screen >= RemoteMiniGames.TETRIS && remoteGames.onKeyUp(screen, keyCode, SystemClock.uptimeMillis())) return true;
        return super.onKeyUp(keyCode,event);
    }
    private boolean isRemoteConfirm(int key) { return key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER; }
    private void queueSnake(int next) {
        snakeTurns.offer(next);
    }

    @Override public boolean onGenericMotionEvent(MotionEvent e) {
        if (gamepadInput.onGenericMotionEvent(e)) {
            if (screen != TANKS) {
                float x = gamepadInput.movementX(), y = gamepadInput.movementY();
                int next = Math.max(Math.abs(x), Math.abs(y)) < .45f ? -1 :
                        Math.abs(x) >= Math.abs(y) ? (x > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT) :
                        (y > 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP);
                if (next != navigationDirection) {
                    if (navigationDirection != -1 && screen == RemoteMiniGames.PLANE_WARS)
                        remoteGames.onKeyUp(screen, navigationDirection, SystemClock.uptimeMillis());
                    if (next != -1) handleGamepadPress(next);
                }
                navigationDirection = next;
            }
            return true;
        }
        return super.onGenericMotionEvent(e);
    }

    void pauseForBackground() {
        if (screen != MENU) paused = true;
        remoteGames.pause();
        resetController();
    }

    void resetController() { gamepadInput.reset(); navigationDirection = -1; }

    private static final class Bullet {
        float x,y,angle; boolean fromPlayer;
        Bullet(float x,float y,float angle,boolean fromPlayer) { this.x=x;this.y=y;this.angle=angle;this.fromPlayer=fromPlayer; }
    }
    private static final class Enemy {
        float x,y,angle; int cooldown;
        Enemy(float x,float y) { this.x=x;this.y=y;this.cooldown=20; }
    }
}
