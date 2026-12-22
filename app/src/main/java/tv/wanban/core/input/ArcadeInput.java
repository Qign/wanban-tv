package tv.wanban.core.input;

import android.view.KeyEvent;
import java.util.HashMap;
import java.util.Map;
import tv.wanban.apps.builtin.RemoteMiniGames;

/** Canonical actions shared by keyboard, remote, and validated controller keys. */
public final class ArcadeInput {
    public static final int NONE = -1;
    private final Map<Long, Integer> held = new HashMap<>();

    public static int map(int game, int key, boolean controller) {
        switch (key) {
            case KeyEvent.KEYCODE_BUTTON_A: return KeyEvent.KEYCODE_DPAD_CENTER;
            case KeyEvent.KEYCODE_BUTTON_B:
                return game == RemoteMiniGames.LANDLORD ? KeyEvent.KEYCODE_BUTTON_B : KeyEvent.KEYCODE_BACK;
            case KeyEvent.KEYCODE_BUTTON_START: return KeyEvent.KEYCODE_MENU;
            case KeyEvent.KEYCODE_BUTTON_SELECT: return KeyEvent.KEYCODE_BACK;
            case KeyEvent.KEYCODE_DPAD_UP:
                return game == RemoteMiniGames.DINO ? KeyEvent.KEYCODE_DPAD_CENTER : key;
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_BACK: return key;
        }
        if (controller) return NONE;
        switch (key) {
            case KeyEvent.KEYCODE_W: return game == RemoteMiniGames.DINO ? KeyEvent.KEYCODE_DPAD_CENTER : KeyEvent.KEYCODE_DPAD_UP;
            case KeyEvent.KEYCODE_S: return KeyEvent.KEYCODE_DPAD_DOWN;
            case KeyEvent.KEYCODE_A: return KeyEvent.KEYCODE_DPAD_LEFT;
            case KeyEvent.KEYCODE_D: return KeyEvent.KEYCODE_DPAD_RIGHT;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER: return KeyEvent.KEYCODE_DPAD_CENTER;
            case KeyEvent.KEYCODE_SPACE: return game == RemoteMiniGames.TETRIS ? KeyEvent.KEYCODE_SPACE : KeyEvent.KEYCODE_DPAD_CENTER;
            case KeyEvent.KEYCODE_ESCAPE: return KeyEvent.KEYCODE_BACK;
            case KeyEvent.KEYCODE_P: return KeyEvent.KEYCODE_MENU;
            case KeyEvent.KEYCODE_J: return game == 2 ? KeyEvent.KEYCODE_DPAD_CENTER : NONE;
            case KeyEvent.KEYCODE_B: return game == RemoteMiniGames.LANDLORD ? KeyEvent.KEYCODE_BUTTON_B : NONE;
            default: return NONE;
        }
    }

    public void press(int device, int physicalKey, int action) { held.put(id(device, physicalKey), action); }
    public void release(int device, int physicalKey) { held.remove(id(device, physicalKey)); }
    public boolean isHeld(int action) { return held.containsValue(action); }
    public float x() { return (isHeld(KeyEvent.KEYCODE_DPAD_RIGHT) ? 1 : 0) - (isHeld(KeyEvent.KEYCODE_DPAD_LEFT) ? 1 : 0); }
    public float y() { return (isHeld(KeyEvent.KEYCODE_DPAD_DOWN) ? 1 : 0) - (isHeld(KeyEvent.KEYCODE_DPAD_UP) ? 1 : 0); }
    public void clear() { held.clear(); }
    private long id(int device, int key) { return ((long) device << 32) | (key & 0xffffffffL); }

    public static boolean repeats(int game, int action) {
        boolean direction = action >= KeyEvent.KEYCODE_DPAD_UP && action <= KeyEvent.KEYCODE_DPAD_RIGHT;
        return direction && (game == 0 || game == RemoteMiniGames.TETRIS || game == RemoteMiniGames.GOMOKU || game == RemoteMiniGames.LANDLORD);
    }
}
