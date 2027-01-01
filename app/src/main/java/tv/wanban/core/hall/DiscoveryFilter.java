package tv.wanban.core.hall;

import tv.wanban.core.input.DeviceProfile;
import tv.wanban.core.input.Keymap;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.InputSpec;

/** Conservative input matching; explicit input declarations take priority over old device badges. */
public final class DiscoveryFilter {
    public static final int ALL = 0, CURRENT = 1, REMOTE = 2, GAMEPAD = 3, KEYBOARD = 4, MOUSE = 5, TOUCH = 6, VIRTUAL = 7;
    public static final String[] LABELS = {"全部设备", "当前设备可玩", "遥控器可玩", "手柄可玩", "键盘可玩", "鼠标可玩", "直接触摸", "虚拟按键可玩"};
    public static final class Selection {
        public String type="", origin="", category="";
        public int device, installed, sort;
        public Selection copy(){Selection s=new Selection();s.type=type;s.origin=origin;s.category=category;s.device=device;s.installed=installed;s.sort=sort;return s;}
        public boolean empty(){return type.isEmpty()&&origin.isEmpty()&&category.isEmpty()&&device==0&&installed==0&&sort==0;}
        public boolean matches(String contentType,String kind,String platform,String category,String[] sources,boolean local,boolean update){
            if(!type.isEmpty()&&!"favorite".equals(type)&&!type.equals(contentType))return false;
            if(!this.category.isEmpty()&&!this.category.equals(category))return false;
            if(installed==1&&!local||installed==2&&local||installed==3&&!update)return false;
            if(origin.isEmpty())return true;
            if(origin.startsWith("source:")){for(String id:sources)if(origin.substring(7).equals(id))return true;return false;}
            return origin.equals(kind)||origin.equals(platform);
        }
    }
    public static int normalize(int filter) { return filter < 0 || filter >= LABELS.length ? ALL : filter; }
    public static boolean matches(int filter, int available, boolean phone, GameMetadata meta, InputSpec spec) {
        filter = normalize(filter);
        if (filter == ALL) return true;
        if(filter==TOUCH)return spec!=null&&spec.pointer().needsPointer();
        if(filter==VIRTUAL)return phone&&(isEmulator(meta)?meta.pad!=null&&!meta.pad.empty():spec!=null&&supports(GameMetadata.DEV_GAMEPAD,meta,spec)&&Keymap.supportsPadActions(spec));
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
