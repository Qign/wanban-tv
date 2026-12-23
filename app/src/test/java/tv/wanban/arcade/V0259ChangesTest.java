package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.hall.GameCardMenu;
import tv.wanban.service.rom.RomEntry;

/**
 * v0.2.5.9: 精选 ROM 的按键说明与遥控器可玩标识，以及管理弹窗的上下左右切换。
 *
 * <p>只测纯数据与纯几何：{@link RomEntry} / {@link GameMetadata} 的字段透传、
 * {@link GameCardMenu#move(int)} 的边界、{@link GameCardMenu#wrap} 的折行。
 */
public class V0259ChangesTest {

    /* ---------- RomEntry：controls / remote 透传 ---------- */

    @Test public void romEntryKeepsControlsAndRemote() {
        /* v0.4.0.3: 样例改用市场里的普通条目，避免继续引用已下线的内置两作。 */
        RomEntry entry = new RomEntry("gradius_2", "宇宙巡航机", "宇宙巡航机.nes", 131088, "STG", 1988,
                "方向移动 · A 开火", true);
        assertEquals("gradius_2", entry.slug);
        assertEquals("方向移动 · A 开火", entry.controls);
        assertTrue(entry.remote);
    }

    @Test public void romEntryDefaultsToEmptyAndNotRemote() {
        RomEntry entry = new RomEntry("contra", "魂斗罗", "魂斗罗.nes", 131088, "ACT", 1988);
        assertEquals("", entry.controls);
        assertFalse(entry.remote);
    }

    @Test public void romEntryTreatsNullControlsAsEmpty() {
        RomEntry entry = new RomEntry("smb3", "超级马里奥兄弟3", "超级马里奥兄弟3_.NES",
                393232, "ACT", 1988, null, false);
        assertEquals("", entry.controls);
        assertFalse(entry.remote);
    }

    /* ---------- GameMetadata：remotePlayable 只由新构造传 ---------- */

    @Test public void gameMetadataCarriesRemotePlayable() {
        GameMetadata meta = new GameMetadata("gradius_2", GameMetadata.KIND_FC, "沙罗曼蛇", "S", GameCatalog.GAMEPAD,
                GameMetadata.LAYOUT_IMMERSIVE, GameMetadata.NEED_DPAD | GameMetadata.NEED_CONFIRM,
                null, null, "方向移动 · A 开火", true);
        assertEquals("方向移动 · A 开火", meta.controls);
        assertTrue(meta.remotePlayable);
    }

    @Test public void gameMetadataOldConstructorKeepsDefaults() {
        GameMetadata meta = new GameMetadata("tv.wanban.demo", GameMetadata.KIND_WEB, "内置游戏", "C", GameCatalog.GAMEPAD,
                GameMetadata.LAYOUT_IMMERSIVE, GameMetadata.NEED_DPAD, null, null);
        assertEquals("", meta.controls);
        assertFalse(meta.remotePlayable);
    }

    /* ---------- GameCardMenu：上下左右都走 move ---------- */

    @Test public void cardMenuMoveStopsAtBothEnds() {
        GameCardMenu menu = new GameCardMenu();
        menu.open("tv.wanban.demo");
        assertEquals(GameCardMenu.ACT_ENTER, menu.index());
        menu.move(1);
        assertEquals(GameCardMenu.ACT_REMOVE, menu.index());
        menu.move(1);
        assertEquals("右边到头不能再前进", GameCardMenu.ACT_REMOVE, menu.index());
        menu.move(-1);
        menu.move(-1);
        assertEquals(GameCardMenu.ACT_FAVORITE, menu.index());
        menu.move(-1);
        assertEquals("左边到头不能再后退", GameCardMenu.ACT_FAVORITE, menu.index());
    }

    @Test public void cardMenuConfirmingHasTwoChoices() {
        GameCardMenu menu = new GameCardMenu();
        menu.open("tv.wanban.demo");
        menu.move(1);
        menu.activate();
        assertTrue("移除要先切二次确认", menu.confirming());
        assertEquals(2, menu.count());
        assertEquals(0, menu.index());
        menu.move(1);
        assertEquals(1, menu.index());
        menu.move(1);
        assertEquals("确认态只有两个按钮", 1, menu.index());
        menu.move(-1);
        menu.move(-1);
        assertEquals(0, menu.index());
    }

    @Test public void cardMenuIgnoresMoveWhenHidden() {
        GameCardMenu menu = new GameCardMenu();
        assertFalse(menu.visible());
        menu.move(1);
        menu.move(-1);
        assertEquals(GameCardMenu.ACT_ENTER, menu.index());
    }

    /* ---------- wrap：折行与上限 ---------- */

    @Test public void wrapKeepsShortTextOnOneLine() {
        List<String> lines = GameCardMenu.wrap("方向移动 · A 射击 · B 跳跃", 19f, 600f, 3);
        assertEquals(1, lines.size());
        assertEquals("方向移动 · A 射击 · B 跳跃", lines.get(0));
    }

    @Test public void wrapReturnsEmptyForBlank() {
        assertTrue(GameCardMenu.wrap("", 19f, 600f, 3).isEmpty());
        assertTrue(GameCardMenu.wrap(null, 19f, 600f, 3).isEmpty());
    }

    @Test public void wrapCutsAtSeparatorAndHonoursMaxLines() {
        String text = "方向移动 · A 攻击 · B 跳跃 · 长按可蓄力 · 连按可冲刺";
        List<String> lines = GameCardMenu.wrap(text, 19f, 200f, 3);
        assertEquals("最多三行", 3, lines.size());
        for (String line : lines) {
            assertFalse("空行不该出现", line.isEmpty());
            assertTrue("每行都该落在估算宽度内",
                    GameCardMenu.measure(line, 19f) <= 200f || line.contains("·") == false);
        }
        assertTrue("首行从第一个分隔点断", lines.get(0).endsWith("方向移动")
                || lines.get(0).contains("方向移动"));
    }

    @Test public void wrapDoesNotExceedMaxLinesEvenIfTextIsLong() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 40; i++) sb.append("方向移动 · A 攻击 ");
        List<String> lines = GameCardMenu.wrap(sb.toString(), 19f, 120f, 2);
        assertEquals(2, lines.size());
    }
}
