package tv.wanban.sdk;
import tv.wanban.core.hall.ArcadeView;

/**
 * Immutable per-game descriptor.
 *
 * <p>The hall reads three things from it: the card (name/icon), the capability
 * badges (devices), and the action set the game needs. The action set decides
 * the in-game layout (centered vs immersive) and the declared {@link Pad} decides
 * exactly which virtual buttons a phone install may show, so no game is
 * configured twice and nobody presses a button the game never reads.
 */
public final class GameMetadata {
    // Devices the hall itself supports; the badges are per game.
    public static final int DEV_REMOTE = 1, DEV_KEYBOARD = 2, DEV_GAMEPAD = 4, DEV_MOUSE = 8;

    // Layout: centered keeps the panel and the clock, immersive drops to HUD only.
    public static final int LAYOUT_CENTERED = 0, LAYOUT_IMMERSIVE = 1;

    // Actions a game consumes. Required actions, not pressed keys.
    public static final int NEED_DPAD = 1;            // four-way move / select
    public static final int NEED_CONFIRM = 2;         // confirm / fire / jump
    static final int NEED_SIMULTANEOUS = 4;    // direction and action held together
    static final int NEED_EXTRA_ACTION = 8;    // one more action key (hard drop, ...)
    public static final int NEED_SECOND_ACTION = 16;  // second action key, X/Y labelled A/B

    // B2: the virtual pad is a capability declaration, never a per-game switch.
    public static final int PAD_DPAD = 1;        // cross pad
    public static final int PAD_CONFIRM = 2;     // primary action (confirm / fire / A)
    public static final int PAD_SECOND = 4;      // second action (hard drop / B)
    public static final int PAD_START = 8;       // start / pause key
    public static final int PAD_SELECT = 16;     // select key
    /* v0.5.2.2：标准 Android 手柄协议扩展键（input.buttons 或旧 Pad 位声明，声明了才画）。 */
    public static final int PAD_X = 32;          // button X
    public static final int PAD_Y = 64;          // button Y
    public static final int PAD_L1 = 128;        // LB
    public static final int PAD_R1 = 256;        // RB
    public static final int PAD_L2 = 512;        // LT
    public static final int PAD_R2 = 1024;       // RT
    public static final int PAD_BACK = 2048;     // back / cancel

    /** v0.5.2.2：所有 Pad 位（测试与派生用）。 */
    public static final int PAD_ALL = PAD_DPAD | PAD_CONFIRM | PAD_SECOND | PAD_START | PAD_SELECT
            | PAD_X | PAD_Y | PAD_L1 | PAD_R1 | PAD_L2 | PAD_R2 | PAD_BACK;

    // Which physical key family the second action is injected as.
    public static final int SECOND_KEY_NONE = 0, SECOND_KEY_SPACE = 1, SECOND_KEY_B = 2;

    /** The declared virtual pad: keys, labels, the second action's key family and turbo preset. */
    public static final class Pad {
        public final int buttons;
        public final String confirm;
        public final String second;
        public final int secondKey;
        public final String start;
        /** 分发声明 input.turbo.default / input.turbo.core 的按键名（a/b/x/y/l1/r1/l2/r2）。 */
        public final java.util.Set<String> turboDefault;
        public final java.util.Set<String> turboCore;

        private Pad(int buttons, String confirm, String second, int secondKey, String start,
                    java.util.Set<String> turboDefault, java.util.Set<String> turboCore) {
            this.buttons = buttons;
            this.confirm = confirm == null ? "" : confirm;
            this.second = second == null ? "" : second;
            this.secondKey = secondKey;
            this.start = start == null ? "" : start;
            this.turboDefault = turboDefault == null
                    ? java.util.Collections.<String>emptySet() : turboDefault;
            this.turboCore = turboCore == null
                    ? java.util.Collections.<String>emptySet() : turboCore;
        }

        public boolean has(int bit) { return (buttons & bit) != 0; }

        public boolean empty() { return buttons == 0; }
    }

    /** 可声明连发的按键名（与 input.buttons 同名）。 */
    public static boolean isTurboKey(String name) {
        return "a".equals(name) || "b".equals(name) || "x".equals(name) || "y".equals(name)
                || "l1".equals(name) || "r1".equals(name) || "l2".equals(name) || "r2".equals(name);
    }

    static java.util.Set<String> turboNames(java.util.Collection<String> raw) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        if (raw == null) return java.util.Collections.emptySet();
        for (String value : raw) {
            if (value == null) continue;
            for (String part : value.split("[,\\s]+")) {
                String key = part.trim().toLowerCase(java.util.Locale.US);
                if (!key.isEmpty() && isTurboKey(key)) out.add(key);
            }
        }
        return java.util.Collections.unmodifiableSet(out);
    }

    public static Pad pad(int buttons, String confirm) { return pad(buttons, confirm, "", SECOND_KEY_NONE, ""); }

    public static Pad pad(int buttons, String confirm, String start) {
        return pad(buttons, confirm, "", SECOND_KEY_NONE, start);
    }

    public static Pad pad(int buttons, String confirm, String second, int secondKey, String start) {
        return pad(buttons, confirm, second, secondKey, start,
                java.util.Collections.<String>emptyList(), java.util.Collections.<String>emptyList());
    }

    public static Pad pad(int buttons, String confirm, String second, int secondKey, String start,
                          String turboDefault, String turboCore) {
        return pad(buttons, confirm, second, secondKey, start,
                turboDefault == null ? java.util.Collections.<String>emptyList()
                        : java.util.Arrays.asList(turboDefault.split("[,\\s]+")),
                turboCore == null ? java.util.Collections.<String>emptyList()
                        : java.util.Arrays.asList(turboCore.split("[,\\s]+")));
    }

    public static Pad pad(int buttons, String confirm, String second, int secondKey, String start,
                          java.util.Collection<String> turboDefault,
                          java.util.Collection<String> turboCore) {
        return new Pad(buttons, confirm, second, secondKey, start,
                turboNames(turboDefault), turboNames(turboCore));
    }

    /** C-01：全局唯一的字符串 id（内置 Web 应用 tv.wanban.web.*、FC ROM slug、分发小应用 canonical id）。 */
    public final String id;
    /** 来源/类型：web（内置网页应用）/ fc（FC ROM 源）/ nes（资产内 ROM）/ app（分发小应用）。 */
    public final String kind;
    /** 内容类型：内置网页应用。 */
    public static final String KIND_WEB = "web";
    /** 内容类型：FC ROM 源（fc-rom 清单，NES 核心）。 */
    public static final String KIND_FC = "fc";
    /** 内容类型：随包资产内 ROM（NesRom.ALL，当前为空）。 */
    public static final String KIND_NES = "nes";
    /** 内容类型：wanban-apps 渠道分发的小应用（DEX/WEB/SCRIPT）。 */
    public static final String KIND_APP = "app";
    public final String name;
    public final String icon;
    public final int devices;
    final int layout;
    final int requiredActions;
    /** v0.2.5.9: 精选 ROM 的按键说明（简体中文，条目之间用「·」分隔）；内置游戏为空串。 */
    public final String controls;
    /** v0.2.5.9: 人工确认过「方向键 + A 即可」的 ROM 才为 true，卡片上才敢标「遥控器可玩」。 */
    public final boolean remotePlayable;
    /** Declared virtual-pad capability; an empty pad means "touch only". */
    public final Pad pad;
    /** Module slot for the L2 engine; null while the game still lives in ArcadeView. */
    public final Class<? extends GameModule> module;

    /** v0.2.5.9: 内置游戏的调用点保持 9 参，说明留空、不标遥控器可玩。 */
    public GameMetadata(String id, String kind, String name, String icon, int devices, int layout,
                 int requiredActions, Class<? extends GameModule> module, Pad pad) {
        this(id, kind, name, icon, devices, layout, requiredActions, module, pad, "", false);
    }

    public GameMetadata(String id, String kind, String name, String icon, int devices, int layout,
                 int requiredActions, Class<? extends GameModule> module, Pad pad,
                 String controls, boolean remotePlayable) {
        this.id = id == null ? "" : id;
        this.kind = kind == null ? "" : kind;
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

    public boolean mouse() { return supports(DEV_MOUSE); }

    public boolean immersive() { return layout == LAYOUT_IMMERSIVE; }

    boolean needs(int action) { return (requiredActions & action) != 0; }

    /** True when the game declares this pad key. */
    public boolean declares(int padButton) { return pad.has(padButton); }

    /** A mouse game or a game that declares no keys stays pointer-only (B3). */
    public boolean touchOnly() { return mouse() || pad.empty(); }
}
