package tv.wanban.core.hall;

import tv.wanban.core.input.DeviceProfile;
import tv.wanban.core.input.Keymap;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.InputSpec;

/** Conservative input matching; explicit input declarations take priority over old device badges. */
public final class DiscoveryFilter {
    public static final int ALL = 0, CURRENT = 1, REMOTE = 2, GAMEPAD = 3, KEYBOARD = 4, MOUSE = 5;
    public static final String[] LABELS = {"全部设备", "当前设备可玩", "遥控器可玩", "手柄可玩", "键盘可玩", "鼠标可玩"};
    public static int normalize(int filter) { return filter < 0 || filter >= LABELS.length ? ALL : filter; }
    public static boolean matches(int filter, int available, boolean phone, GameMetadata meta, InputSpec spec) {
        filter = normalize(filter);
        if (filter == ALL) return true;
        int wanted = filter == CURRENT ? available : filter == REMOTE ? GameMetadata.DEV_REMOTE
                : filter == GAMEPAD ? GameMetadata.DEV_GAMEPAD : filter == KEYBOARD ? GameMetadata.DEV_KEYBOARD : GameMetadata.DEV_MOUSE;
        for (int device : new int[]{GameMetadata.DEV_REMOTE, GameMetadata.DEV_GAMEPAD, GameMetadata.DEV_KEYBOARD, GameMetadata.DEV_MOUSE}) {
            if ((wanted & device) != 0 && supports(device, meta, spec)) return true;
        }
        // Phone pad exposes only the buttons declared by the app, and no pointer.
        return filter == CURRENT && phone && (isEmulator(meta)
                ? meta.pad != null && !meta.pad.empty() : spec != null && supports(GameMetadata.DEV_GAMEPAD, meta, spec) && Keymap.supportsPadActions(spec));
    }
    private static boolean isEmulator(GameMetadata meta) {
        return meta != null && (GameMetadata.KIND_FC.equals(meta.kind) || GameMetadata.KIND_NES.equals(meta.kind));
    }
    private static boolean supports(int device, GameMetadata meta, InputSpec spec) {
        // FC root input may contain turbo only. Its actual controls are supplied by the emulator.
        if (isEmulator(meta)) {
            if (device == GameMetadata.DEV_REMOTE) return meta.remotePlayable;
            return (meta.devices & device) != 0;
        }
        if (spec == null) return meta != null && (meta.devices & device) != 0;
        if (device == GameMetadata.DEV_MOUSE) return spec.pointer().needsPointer();
        if (spec.web() != null && "pointer".equals(spec.web().profile)) return false;
        if (spec.analog() && device != GameMetadata.DEV_GAMEPAD) return false;
        String profile = device == GameMetadata.DEV_REMOTE ? DeviceProfile.REMOTE
                : device == GameMetadata.DEV_GAMEPAD ? DeviceProfile.GAMEPAD : DeviceProfile.KEYBOARD;
        return (device != GameMetadata.DEV_REMOTE || spec.remotePlayable()) && Keymap.supportsActions(spec, profile);
    }
    private DiscoveryFilter() { }
}
