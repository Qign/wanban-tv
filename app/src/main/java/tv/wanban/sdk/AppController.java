package tv.wanban.sdk;
/** Immutable connected controller snapshot; player 0 means unbound. */
public final class AppController {
    public static final int PHONE_PAD = -0x0F00, VIRTUAL_PAD = -777;
    public final int deviceId, player;
    public final String name, source;
    public AppController(int deviceId, String name, String source, int player) {
        this.deviceId = deviceId; this.name = name; this.source = source; this.player = player;
    }
}
