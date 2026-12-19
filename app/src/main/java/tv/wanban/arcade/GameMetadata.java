package tv.wanban.arcade;

/**
 * Immutable per-game descriptor.
 *
 * <p>The hall reads three things from it: the card (name/icon), the capability
 * badges (devices), and the action set the game needs. The action set decides
 * the in-game layout (centered vs immersive) and the declared {@link Pad} decides
 * exactly which virtual buttons a phone install may show, so no game is
 * configured twice and nobody presses a button the game never reads.
 */
final class GameMetadata {
    // Devices the hall itself supports; the badges are per game.
    static final int DEV_REMOTE = 1, DEV_KEYBOARD = 2, DEV_GAMEPAD = 4, DEV_MOUSE = 8;

    // Layout: centered keeps the panel and the clock, immersive drops to HUD only.
    static final int LAYOUT_CENTERED = 0, LAYOUT_IMMERSIVE = 1;

    // Actions a game consumes. Required actions, not pressed keys.
    static final int NEED_DPAD = 1;            // four-way move / select
    static final int NEED_CONFIRM = 2;         // confirm / fire / jump
    static final int NEED_SIMULTANEOUS = 4;    // direction and action held together
    static final int NEED_EXTRA_ACTION = 8;    // one more action key (hard drop, ...)
    static final int NEED_SECOND_ACTION = 16;  // second action key, X/Y labelled A/B

    // B2: the virtual pad is a capability declaration, never a per-game switch.
    static final int PAD_DPAD = 1;        // cross pad
    static final int PAD_CONFIRM = 2;     // primary action (confirm / fire / A)
    static final int PAD_SECOND = 4;      // second action (hard drop / B)
    static final int PAD_START = 8;       // start / pause key
    static final int PAD_SELECT = 16;     // select key

    // Which physical key family the second action is injected as.
    static final int SECOND_KEY_NONE = 0, SECOND_KEY_SPACE = 1, SECOND_KEY_B = 2;

    /** The declared virtual pad: keys, labels and the second action's key family. */
    static final class Pad {
        final int buttons;
        final String confirm;
        final String second;
        final int secondKey;
        final String start;

        private Pad(int buttons, String confirm, String second, int secondKey, String start) {
            this.buttons = buttons;
            this.confirm = confirm == null ? "" : confirm;
            this.second = second == null ? "" : second;
            this.secondKey = secondKey;
            this.start = start == null ? "" : start;
        }

        boolean has(int bit) { return (buttons & bit) != 0; }

        boolean empty() { return buttons == 0; }
    }

    static Pad pad(int buttons, String confirm) { return pad(buttons, confirm, "", SECOND_KEY_NONE, ""); }

    static Pad pad(int buttons, String confirm, String start) {
        return pad(buttons, confirm, "", SECOND_KEY_NONE, start);
    }

    static Pad pad(int buttons, String confirm, String second, int secondKey, String start) {
        return new Pad(buttons, confirm, second, secondKey, start);
    }

    final int id;
    final String name;
    final String icon;
    final int devices;
    final int layout;
    final int requiredActions;
    /** v0.2.5.9: 精选 ROM 的按键说明（简体中文，条目之间用「·」分隔）；内置游戏为空串。 */
    final String controls;
    /** v0.2.5.9: 人工确认过「方向键 + A 即可」的 ROM 才为 true，卡片上才敢标「遥控器可玩」。 */
    final boolean remotePlayable;
    /** Declared virtual-pad capability; an empty pad means "touch only". */
    final Pad pad;
    /** Module slot for the L2 engine; null while the game still lives in ArcadeView. */
    final Class<? extends GameModule> module;

    /** v0.2.5.9: 内置游戏的调用点保持 8 参，说明留空、不标遥控器可玩。 */
    GameMetadata(int id, String name, String icon, int devices, int layout,
                 int requiredActions, Class<? extends GameModule> module, Pad pad) {
        this(id, name, icon, devices, layout, requiredActions, module, pad, "", false);
    }

    GameMetadata(int id, String name, String icon, int devices, int layout,
                 int requiredActions, Class<? extends GameModule> module, Pad pad,
                 String controls, boolean remotePlayable) {
        this.id = id;
        this.name = name;
        this.icon = icon;
        this.devices = devices;
        this.layout = layout;
        this.requiredActions = requiredActions;
        this.module = module;
        this.pad = pad == null ? GameMetadata.pad(0, "") : pad;
        this.controls = controls == null ? "" : controls.trim();
        this.remotePlayable = remotePlayable;
    }

    boolean supports(int device) { return (devices & device) != 0; }

    boolean mouse() { return supports(DEV_MOUSE); }

    boolean immersive() { return layout == LAYOUT_IMMERSIVE; }

    boolean needs(int action) { return (requiredActions & action) != 0; }

    /** True when the game declares this pad key. */
    boolean declares(int padButton) { return pad.has(padButton); }

    /** A mouse game or a game that declares no keys stays pointer-only (B3). */
    boolean touchOnly() { return mouse() || pad.empty(); }
}
