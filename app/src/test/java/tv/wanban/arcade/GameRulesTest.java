package tv.wanban.arcade;

import android.view.KeyEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import tv.wanban.core.input.GamepadInput;
import tv.wanban.apps.builtin.RemoteMiniGames;
import tv.wanban.apps.builtin.CrossyRoadGame;
import tv.wanban.apps.builtin.PlaneWarsGame;
import tv.wanban.apps.builtin.SokobanLevels;
import tv.wanban.apps.builtin.SnakeTurnBuffer;

/** JVM rules checks; these do not substitute for real Android input/device tests. */
public class GameRulesTest {
    private Object read(Object o, String name) throws Exception {
        Field f=o.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(o);
    }
    private void set(Object o, String name, Object value) throws Exception {
        Field f=o.getClass().getDeclaredField(name); f.setAccessible(true); f.set(o,value);
    }
    private Object call(Object o, String name, Class<?>[] types, Object... values) throws Exception {
        Method m=o.getClass().getDeclaredMethod(name,types); m.setAccessible(true); return m.invoke(o,values);
    }

    @Test public void snakePreservesTwoCornersAndRejectsReverseAndRepeat() {
        SnakeTurnBuffer b=new SnakeTurnBuffer();
        b.offer(3); assertEquals(1,b.advance()); // opposite of right
        b.offer(0); b.offer(0); b.offer(3);
        assertEquals(0,b.advance()); assertEquals(3,b.advance());
        b.reset(); assertEquals(1,b.advance());
    }

    @Test public void mergeDoesNotMergeSameTileTwice() throws Exception {
        RemoteMiniGames g=new RemoteMiniGames(); g.start(4,0);
        int[][] b=(int[][])read(g,"tiles"); for(int[] row:b) Arrays.fill(row,0);
        b[0]=new int[]{2,2,2,2};
        g.onKeyDown(4,KeyEvent.KEYCODE_DPAD_LEFT,0);
        assertEquals(4,b[0][0]); assertEquals(4,b[0][1]);
        assertEquals(8,read(g,"mergeScore"));
        int sum=0; for(int[] row:b)for(int v:row)sum+=v;
        assertTrue(sum==10||sum==12); // one new tile only
    }

    @Test public void noOpMergeDoesNotSpawnTile() throws Exception {
        RemoteMiniGames g=new RemoteMiniGames(); g.start(4,0);
        int[][] b=(int[][])read(g,"tiles"); for(int[] row:b)Arrays.fill(row,0); b[0][0]=2;
        g.onKeyDown(4,KeyEvent.KEYCODE_DPAD_LEFT,0);
        assertEquals(2,b[0][0]); int n=0;for(int[] row:b)for(int v:row)if(v!=0)n++;
        assertEquals(1,n);
    }

    @Test public void mergeRightAndUpRespectDirection() throws Exception {
        RemoteMiniGames g=new RemoteMiniGames(); g.start(4,0);
        int[][] b=(int[][])read(g,"tiles");for(int[] row:b)Arrays.fill(row,0);b[0]=new int[]{2,2,4,4};
        g.onKeyDown(4,KeyEvent.KEYCODE_DPAD_RIGHT,0);assertEquals(4,b[0][2]);assertEquals(8,b[0][3]);
        for(int[] row:b)Arrays.fill(row,0);b[0][0]=2;b[1][0]=2;b[2][0]=4;b[3][0]=4;
        g.onKeyDown(4,KeyEvent.KEYCODE_DPAD_UP,0);assertEquals(4,b[0][0]);assertEquals(8,b[1][0]);
    }

    @Test public void tetrisClearsLineAndScoresIt() throws Exception {
        RemoteMiniGames g=new RemoteMiniGames();g.start(3,0);
        int[][] well=(int[][])read(g,"well");Arrays.fill(well[17],1);
        set(g,"piece",3);set(g,"pieceX",3);set(g,"pieceY",5);set(g,"rotation",0);
        call(g,"lockPiece",new Class<?>[0]);assertEquals(100,read(g,"tetrisScore"));
        assertArrayEquals(new int[10],well[17]);
    }

    @Test public void gomokuWinRequiresFiveAndAiUsesEmptyCell() throws Exception {
        RemoteMiniGames g=new RemoteMiniGames();g.start(6,0);
        int[][] b=(int[][])read(g,"stones");for(int x=0;x<4;x++)b[2][x]=1;
        Class<?>[] sig={int[][].class,int.class,int.class,int.class};
        assertEquals(false,call(g,"wins",sig,b,3,2,1));b[2][4]=1;
        assertEquals(true,call(g,"wins",sig,b,4,2,1));
        int[] ai=(int[])call(g,"chooseAi",new Class<?>[0]);assertEquals(0,b[ai[1]][ai[0]]);
    }

    @Test public void sokobanUndoRestoresMove() throws Exception {
        RemoteMiniGames g=new RemoteMiniGames();g.start(7,0);
        g.onKeyDown(7,KeyEvent.KEYCODE_DPAD_CENTER,0);
        char[][] b=(char[][])read(g,"map");String before=Arrays.deepToString(b);
        g.onKeyDown(7,KeyEvent.KEYCODE_DPAD_UP,0);g.onKeyDown(7,KeyEvent.KEYCODE_DPAD_CENTER,0);
        assertEquals(before,Arrays.deepToString(b));
    }

    @Test public void sokobanLevelCanActuallyBeSolved() throws Exception {
        for(int levelIndex=0;levelIndex<SokobanLevels.ALL.length;levelIndex++) {
            RemoteMiniGames g=new RemoteMiniGames();set(g,"sokobanLevel",levelIndex);g.start(7,0);
            g.onKeyDown(7,KeyEvent.KEYCODE_DPAD_CENTER,0);
            char[][] b=(char[][])read(g,"map");StringBuilder start=new StringBuilder();for(char[] row:b)start.append(row);
            Set<Integer> goals=new HashSet<>();String[] level=(String[])read(g,"LEVEL");
            for(int r=0;r<8;r++)for(int c=0;c<11;c++)if(level[r].charAt(c)=='x')goals.add(r*11+c);
            ArrayDeque<String[]> queue=new ArrayDeque<>();Set<String> visited=new HashSet<>();
            queue.add(new String[]{start.toString(),""});visited.add(start.toString());String solution=null;
            int[] offsets={-11,11,-1,1};
            while(!queue.isEmpty()) {
                String[] node=queue.remove();boolean won=true;for(int goal:goals)if(node[0].charAt(goal)!='b')won=false;
                if(won){solution=node[1];break;}
                int player=node[0].indexOf('p');
                for(int d=0;d<4;d++) {
                    char[] next=node[0].toCharArray();int n=player+offsets[d];if(next[n]=='#')continue;
                    if(next[n]=='b'){int target=n+offsets[d];if(next[target]=='#'||next[target]=='b')continue;next[target]='b';}
                    next[player]=level[player/11].charAt(player%11)=='x'?'x':'.';next[n]='p';String key=new String(next);
                    if(visited.add(key))queue.add(new String[]{key,node[1]+d});
                }
            }
            assertNotNull("Built-in level "+(levelIndex+1)+" must be solvable",solution);
            int[] keys={KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT};
            for(char d:solution.toCharArray())g.onKeyDown(7,keys[d-'0'],0);
            assertEquals("Built-in level "+(levelIndex+1),true,read(g,"sokobanWon"));
        }
    }

    @Test public void triggerAxisHasPriorityOverDigitalButton() throws Exception {
        GamepadInput input=new GamepadInput();
        @SuppressWarnings("unchecked") EnumSet<GamepadInput.Button> down=(EnumSet<GamepadInput.Button>)read(input,"down");
        down.add(GamepadInput.Button.LT);assertEquals(1f,input.leftTrigger(),0f);
        set(input,"leftTriggerAxisSeen",true);set(input,"leftTrigger",.37f);assertEquals(.37f,input.leftTrigger(),0f);
        set(input,"leftTrigger",0f);assertEquals(0f,input.leftTrigger(),0f);
        input.reset();assertFalse(input.isDown(GamepadInput.Button.LT));
    }

    @Test public void deviceDeadZoneSuppressesDrift() throws Exception {
        Method dead=GamepadInput.class.getDeclaredMethod("applyDeadZone",float.class,float.class);dead.setAccessible(true);
        assertEquals(0f,(Float)dead.invoke(null,.2f,.25f),0f);
        assertEquals(1f,(Float)dead.invoke(null,1f,.25f),.001f);
        assertEquals(-1f,(Float)dead.invoke(null,-1f,.25f),.001f);
    }

    @Test public void planeBombFiresImmediatelyOnConfirmPress() throws Exception {
        PlaneWarsGame g=new PlaneWarsGame();g.start(0);
        g.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER,1);
        assertEquals(2,read(g,"bombs"));
        g.onKeyUp(KeyEvent.KEYCODE_DPAD_CENTER,2);
        assertEquals(2,read(g,"bombs"));
    }

    @Test public void crossyBestRunScoreDoesNotDropWhenWalkingBack() throws Exception {
        CrossyRoadGame g=new CrossyRoadGame();g.start(0);
        g.onKey(KeyEvent.KEYCODE_DPAD_UP,0);
        g.onKey(KeyEvent.KEYCODE_DPAD_UP,0);
        assertEquals(2,read(g,"score"));
        g.onKey(KeyEvent.KEYCODE_DPAD_DOWN,0);
        assertEquals(2,read(g,"score"));
    }
}
