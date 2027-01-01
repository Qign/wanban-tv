package tv.wanban.core.hall;
import org.junit.Test;
import tv.wanban.sdk.PauseAction;
import tv.wanban.service.music.MusicQueue;
import static org.junit.Assert.*;

public class PlatformPauseTest {
    @Test public void pointerCanChooseAnotherRowAndConfirmAfterFocusChanges(){
        int[] chosen={-1};
        AppDialog dialog=new AppDialog(()->{});
        tv.wanban.core.input.InputRouter router=new tv.wanban.core.input.InputRouter();
        dialog.open("app",2,"选择","",new String[]{"甲","乙","丙"},0,(value,error)->chosen[0]=value);
        assertTrue(router.route(tv.wanban.sdk.InputEvent.pointer("pointer.down",0,"touch",400,260,1),dialog));
        assertEquals(1,dialog.focus());assertTrue(dialog.visible());
        assertTrue(router.route(tv.wanban.sdk.InputEvent.pointer("pointer.up",1,"touch",400,260,2),dialog));
        assertEquals(1,chosen[0]);assertFalse(dialog.visible());
    }
    @Test public void sixtyActionsArePagedAndRemainAddressableWithoutHostSlots(){
        PauseDialog dialog=new PauseDialog();dialog.open();
        PauseAction[] actions=new PauseAction[60];
        for(int i=0;i<actions.length;i++)actions[i]=new PauseAction("id"+i,"操作"+i,i!=20);
        dialog.setActions(actions,4);assertEquals(4,dialog.pages());
        assertEquals(PauseDialog.CELL_CONTINUE,dialog.selected());
        dialog.select(PauseDialog.APP_BASE+59);assertEquals(3,dialog.page());
        assertEquals("id59",dialog.actionId(dialog.activate()));
        dialog.select(PauseDialog.PAGE_PREV);assertEquals(0,dialog.activate());assertEquals(2,dialog.page());
        assertFalse(dialog.cellEnabled(PauseDialog.APP_BASE+20));
        dialog.setActions(new PauseAction[]{actions[59]},2);
        assertEquals(1,dialog.pages());
        dialog.close();dialog.open();assertEquals(PauseDialog.APP_BASE,dialog.count());
    }
    @Test public void emptyAndDisabledMusicStillHaveAnExplicitPlayEntry(){
        PauseDialog dialog=new PauseDialog();dialog.open();
        dialog.setMusic(new MusicQueue.MusicSnapshot(MusicQueue.State.IDLE,"",false,false,false,false,false,""));
        dialog.move(0,1);assertEquals(PauseDialog.CELL_PHONE_PAD,dialog.selected());
        dialog.move(0,1);assertTrue(dialog.musicBarFocused());
        assertEquals(PauseDialog.RESULT_MUSIC_TOGGLE,dialog.activate());
        assertFalse(dialog.musicBar().actionEnabled(MusicBar.ACTION_PREV));
        assertFalse(dialog.musicBar().actionEnabled(MusicBar.ACTION_FAV));
        assertFalse(dialog.musicBar().actionEnabled(MusicBar.ACTION_STOP));
        dialog.setMusic(new MusicQueue.MusicSnapshot(MusicQueue.State.IDLE,"",false,true,false,false,false,"")
                .withLibrary("",-1,0,true));
        assertFalse(dialog.musicBar().actionEnabled(MusicBar.ACTION_TOGGLE));
    }
    @Test public void choicesScrollAndReturnCancelWithoutLeakingThePreviousCallback(){
        AppDialog dialog=new AppDialog(()->{});int[] result={99};
        String[] choices=new String[30];java.util.Arrays.fill(choices,"选项");
        assertTrue(dialog.open("a",2,"标题","",choices,0,(value,error)->result[0]=value));
        assertFalse(dialog.open("b",0,"别的","",null,0,null));
        for(int i=0;i<20;i++)dialog.move(0,1);
        assertEquals(20,dialog.focus());
        assertEquals(20,dialog.hit(400,204+6*42+10));
        dialog.activate(20);assertEquals(20,result[0]);assertFalse(dialog.visible());
        dialog.open("a",2,"标题","",choices,0,(value,error)->result[0]=value);dialog.back();assertEquals(-1,result[0]);
        dialog.open("a",1,"确认","内容",null,0,(value,error)->result[0]=value);dialog.discard("a");
        assertEquals(-1,result[0]);assertFalse(dialog.visible());
    }
}
