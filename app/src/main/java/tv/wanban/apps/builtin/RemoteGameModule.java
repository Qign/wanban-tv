package tv.wanban.apps.builtin;

import android.graphics.Canvas;
import tv.wanban.sdk.GameModule;

/**
 * 注册表占位模块：内嵌网页应用（小恐龙 / GamesOnTV / Surf / 快手 / 节奏接物）在
 * {@link tv.wanban.sdk.GameRegistry} 里借用这个类作为 module 标识，真正的起停与
 * 按键由 {@link tv.wanban.service.web.WebGameModule} 负责，不会实例化本类。
 *
 * <p>v0.4.2 起内置 Java 小游戏（贪吃蛇、坦克大战、俄罗斯方块、2048、打砖块、五子棋、
 * 推箱子、斗地主·练习、天天过马路、飞机大战、黄金矿工）已整体移出主包，本类不再
 * 代理任何本地玩法，只保留空实现以维持注册表与大厅自检的 class 标识。
 */
public final class RemoteGameModule implements GameModule {

    @Override public void start(long now) { }

    @Override public void draw(Canvas canvas, long now) { }

    @Override public boolean onKeyDown(int action, long now) { return false; }

    @Override public boolean onKeyUp(int action, long now) { return false; }

    @Override public void pause(long now) { }

    @Override public void resume(long now) { }

    @Override public boolean isPaused() { return false; }

    @Override public void releaseInputs() { }

    @Override public void setMovement(float x, float y) { }

    @Override public void stop() { }
}
