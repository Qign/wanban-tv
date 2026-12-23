package tv.wanban.core.input;

import java.util.HashMap;
import java.util.Map;
import tv.wanban.sdk.InputSpec;

/**
 * Canonical actions shared by keyboard, remote, and validated controller keys.
 *
 * <p>v0.4.0.4（交互协议步骤 1）：键位映射与连发策略改由内容声明 {@link InputSpec}
 * 驱动（默认设备表见 {@link DeviceProfile}，覆盖项见 {@code input.keymap}）。
 * 本类保留旧静态签名与按住状态表，作为旧 {@code GameModule} 的兼容适配层，
 * 内部不再按游戏 id 写任何特判。
 */
public final class ArcadeInput {
    public static final int NONE = -1;
    private final Map<Long, Integer> held = new HashMap<>();

    public static int map(String game, int key, boolean controller) {
        InputSpec spec = InputSpec.of(game);
        String token = Keymap.tokenFor(spec, key, controller);
        return Keymap.legacyCode(spec, token);
    }

    public void press(int device, int physicalKey, int action) { held.put(id(device, physicalKey), action); }
    public void release(int device, int physicalKey) { held.remove(id(device, physicalKey)); }
    public boolean isHeld(int action) { return held.containsValue(action); }
    public float x() { return (isHeld(android.view.KeyEvent.KEYCODE_DPAD_RIGHT) ? 1 : 0) - (isHeld(android.view.KeyEvent.KEYCODE_DPAD_LEFT) ? 1 : 0); }
    public float y() { return (isHeld(android.view.KeyEvent.KEYCODE_DPAD_DOWN) ? 1 : 0) - (isHeld(android.view.KeyEvent.KEYCODE_DPAD_UP) ? 1 : 0); }
    public void clear() { held.clear(); }
    private long id(int device, int key) { return ((long) device << 32) | (key & 0xffffffffL); }

    /** 只有声明 {@code input.repeat} 的 move.* 才自动连发；confirm / secondary 恒为 false。 */
    public static boolean repeats(String game, int action) {
        String token = Keymap.legacyToken(action);
        return token != null && InputSpec.of(game).repeats(token);
    }
}
