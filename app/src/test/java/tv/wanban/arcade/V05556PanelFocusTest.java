package tv.wanban.arcade;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import tv.wanban.core.hall.MusicBar;
import tv.wanban.core.hall.MusicPanel;
import tv.wanban.core.hall.PauseDialog;
import tv.wanban.core.hall.PauseDialogFocus;
import tv.wanban.service.music.MusicLibrary;
import tv.wanban.service.music.MusicPlaylist;
import tv.wanban.service.music.MusicQueue;
import tv.wanban.service.music.MusicTrack;

import static org.junit.Assert.*;

/**
 * v0.5.5.6：
 * 一、大厅音乐面板操作说明挪到面板最下方独立一行（在控制条下方、面板内），不再与标题行重叠；
 * 二、暂停面板方向键按「有内容就穿透」走：九宫格空格 / 不可用格下方有音乐条时 ↓ 直接进入，
 *     音乐条 ↑ 按列向上穿透空格 / 不可用格回到九宫格，不卡住；
 * 三、顶栏搜索选中按 ↓ 落下方网格首卡（HallFocusFeedbackTest#searchDownDropsIntoGridBelow）。
 */
public class V05556PanelFocusTest {

    @Test public void musicPanelHintSitsBelowBarInsidePanel() {
        MusicQueue q = new MusicQueue();
        MusicTrack a = new MusicTrack("s", "A", "http://a.com/a.mp3", MusicTrack.DIRECT, "");
        q.playQueue(Arrays.asList(a), 0);
        q.onPrepared();

        List<MusicPlaylist> list = new ArrayList<MusicPlaylist>();
        for (int i = 0; i < 3; i++) {
            String url = "http://example.com/feed" + i + ".xml";
            list.add(new MusicPlaylist(MusicPlaylist.idFor("cmu-s", url), "cmu-s", "歌单" + i,
                    "10 个电台", url, MusicPlaylist.KIND_SHELF));
        }
        MusicLibrary lib = new MusicLibrary(list, 1, false, "cmu-s", "书架");
        MusicPanel panel = new MusicPanel();
        panel.open(q.snapshot(), lib);
        assertTrue(panel.visible());

        assertTrue("操作说明区在控制条下方", panel.hintTop() >= panel.barBottom() - 0.01f);
        assertTrue("操作说明区留在面板内", panel.hintBottom() <= panel.panelBottom() + 0.01f);
        assertTrue("面板底部仍留有边距", panel.panelBottom() > panel.hintBottom());
    }

    @Test public void pauseGridFallsThroughEmptyCellsDownIntoMusicBar() {
        PauseDialog dialog = new PauseDialog();
        final int[] activated = {-1};
        PauseDialogFocus focus = new PauseDialogFocus(dialog, new PauseDialogFocus.Host() {
            @Override public void activateItem(int cell) { activated[0] = cell; }
            @Override public void dismiss() { }
            @Override public void changed() { }
        });
        dialog.open();
        dialog.setPad(true, true, true, false); /* 电视布局：cell7 虚拟按键不可用 */
        MusicQueue q = new MusicQueue();
        MusicTrack a = new MusicTrack("s", "A", "http://a.com/a.mp3", MusicTrack.DIRECT, "");
        MusicTrack b = new MusicTrack("s", "B", "http://a.com/b.mp3", MusicTrack.DIRECT, "");
        q.playQueue(Arrays.asList(a, b), 1); /* 第 2 首：上一首 / 收藏 / 暂停播放 / 停止可用 */
        q.onPrepared();
        dialog.setMusic(q.snapshot());
        assertTrue(dialog.musicAvailable());

        /* 「返回大厅」(row1 col2) 正下方 cell8 是占位格：↓ 穿透进入音乐条，不能卡住。 */
        dialog.select(PauseDialog.CELL_PHONE_PAD);
        assertTrue(focus.move(0, 1));
        assertTrue(dialog.musicBarFocused());
        assertEquals(PauseDialog.MUSIC_BASE + MusicBar.ACTION_TOGGLE, focus.focus());

        /* 音乐条最右「停止」↑：正上方 cell8 占位 → 继续向上落到 cell5「返回大厅」。 */
        dialog.select(PauseDialog.MUSIC_BASE + MusicBar.ACTION_STOP);
        assertEquals(PauseDialog.MUSIC_BASE + MusicBar.ACTION_STOP, focus.focus());
        assertTrue(focus.move(0, -1));
        assertFalse(dialog.musicBarFocused());
        assertEquals(PauseDialog.CELL_PHONE_PAD, focus.focus());

        /* 音乐条中间「暂停/播放」↑：电视布局下 cell7 不可用 → 继续向上落到 cell4「继续」。 */
        dialog.select(PauseDialog.MUSIC_BASE + MusicBar.ACTION_TOGGLE);
        assertTrue(focus.move(0, -1));
        assertFalse(dialog.musicBarFocused());
        assertEquals(PauseDialog.CELL_PHONE_PAD, focus.focus());

        /* 音乐条最左「上一首」↑：落到 cell6「手机手柄」。 */
        dialog.select(PauseDialog.MUSIC_BASE + MusicBar.ACTION_PREV);
        assertTrue(focus.move(0, -1));
        assertEquals(PauseDialog.CELL_PHONE_PAD, focus.focus());
    }

    @Test public void pauseMusicBarUpLandsOnBottomRowWhenAvailable() {
        PauseDialog dialog = new PauseDialog();
        PauseDialogFocus focus = new PauseDialogFocus(dialog, new PauseDialogFocus.Host() {
            @Override public void activateItem(int cell) { }
            @Override public void dismiss() { }
            @Override public void changed() { }
        });
        dialog.open(); /* 默认手机布局：cell7 虚拟按键可用 */
        MusicQueue q = new MusicQueue();
        MusicTrack a = new MusicTrack("s", "A", "http://a.com/a.mp3", MusicTrack.DIRECT, "");
        q.playQueue(Arrays.asList(a), 0);
        q.onPrepared();
        dialog.setMusic(q.snapshot());

        dialog.select(PauseDialog.MUSIC_BASE + MusicBar.ACTION_FAV);
        assertTrue(focus.move(0, -1));
        assertEquals("音乐条上移回到游戏手柄", PauseDialog.CELL_PHONE_PAD, focus.focus());

        /* 无音乐条时九宫格底边不循环、也不凭空冒出音乐焦点。 */
        dialog.setMusic(new MusicQueue.MusicSnapshot(MusicQueue.State.IDLE, "", false, true,
                false, false, false, ""));
        dialog.select(PauseDialog.CELL_PHONE_PAD);
        assertTrue("没有队列时仍能下移到播放入口", focus.move(0, 1));
        assertEquals(PauseDialog.MUSIC_BASE + MusicBar.ACTION_TOGGLE, focus.focus());
        assertTrue(dialog.musicBarFocused());
    }
}
