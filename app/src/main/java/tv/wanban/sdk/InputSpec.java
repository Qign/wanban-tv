package tv.wanban.sdk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 内容侧 {@code input} 声明块的值对象（交互协议 4.3）。
 *
 * <p>纯数据、无 Android 依赖：可以直接由清单 JSON 解析，也可以由旧
 * {@link GameMetadata} 派生（{@link #fromMetadata(GameMetadata)}）。键位默认表在
 * {@code core.input.DeviceProfile}，键码解析与旧键码兼容在 {@code core.input.Keymap}。
 */
public final class InputSpec {
    public static final String PAD_AUTO = "auto", PAD_NONE = "none";

    public static final String MODE_NONE = "none", MODE_TAP = "tap", MODE_DRAG = "drag", MODE_HOVER = "hover";

    /** 指针声明：{@code mode} 为 none/tap/drag/hover，click/drag 给出对应语义动作。 */
    public static final class Pointer {
        public static final Pointer NONE = new Pointer(MODE_NONE, InputActions.CONFIRM, InputActions.POINTER_MOVE);

        public final String mode, click, drag;

        public Pointer(String mode, String click, String drag) {
            this.mode = normalizeMode(mode);
            this.click = click == null || click.isEmpty() ? InputActions.CONFIRM : click;
            this.drag = drag == null || drag.isEmpty() ? InputActions.POINTER_MOVE : drag;
        }

        public boolean none() { return MODE_NONE.equals(mode); }

        public boolean needsPointer() { return !none(); }

        private static String normalizeMode(String value) {
            if (MODE_TAP.equals(value) || MODE_DRAG.equals(value) || MODE_HOVER.equals(value)) return value;
            return MODE_NONE;
        }

        @Override public String toString() {
            return "Pointer{" + mode + ", click=" + click + ", drag=" + drag + "}";
        }
    }

    /** 仅网页应用：{@code {"profile":"dpad|pointer","confirmKeys":["Space"]}}。 */
    public static final class Web {
        public final String profile;
        public final List<String> confirmKeys;

        public Web(String profile, List<String> confirmKeys) {
            this.profile = profile == null ? "" : profile;
            this.confirmKeys = confirmKeys == null ? Collections.<String>emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(confirmKeys));
        }
    }

    /** 仅模拟器引擎：{@code {"profile":"nes","codes":["A","B","START","SELECT"]}}。 */
    public static final class Raw {
        public final String profile;
        public final List<String> codes;

        public Raw(String profile, List<String> codes) {
            this.profile = profile == null ? "" : profile;
            this.codes = codes == null ? Collections.<String>emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(codes));
        }
    }

    /** 大厅的输入声明 id：空串（不是任何内容）。 */
    public static final String HALL = "";

    private final String gameId;
    private final Set<String> actions;
    private final Map<String, String> labels;
    private final Set<String> repeat;
    private final Pointer pointer;
    private final Map<String, List<String>> keymap;
    private final String pad;
    private final boolean analog;
    private final Web web;
    private final Raw raw;
    private final String secondaryKey;
    /** v0.5.2.2：虚拟手柄显示哪些键（dpad/a/b/x/y/l1/r1/l2/r2/start/select/back）。 */
    private final Set<String> buttons;
    /** 分发声明 input.turbo：默认连发键 / 由核心按帧翻转的连发键（按键名）。 */
    private final Set<String> turboDefault;
    private final Set<String> turboCore;

    private InputSpec(Builder b) {
        this.gameId = b.gameId;
        this.actions = Collections.unmodifiableSet(new LinkedHashSet<>(b.actions));
        this.labels = Collections.unmodifiableMap(new LinkedHashMap<>(b.labels));
        Set<String> repeats = new LinkedHashSet<>();
        for (String token : b.repeat) {
            /* 4.3：只允许 move.* 自动连发；confirm/secondary 即使写进清单也丢弃。 */
            if (InputActions.isMove(token)) repeats.add(token);
        }
        this.repeat = Collections.unmodifiableSet(repeats);
        this.pointer = b.pointer == null ? Pointer.NONE : b.pointer;
        Map<String, List<String>> copy = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : b.keymap.entrySet()) {
            copy.put(e.getKey(), Collections.unmodifiableList(new ArrayList<>(e.getValue())));
        }
        this.keymap = Collections.unmodifiableMap(copy);
        this.pad = PAD_NONE.equals(b.pad) ? PAD_NONE : PAD_AUTO;
        this.analog = b.analog;
        this.web = b.web;
        this.raw = b.raw;
        this.secondaryKey = "space".equals(b.secondaryKey) ? "space" : "b";
        Set<String> resolvedButtons = new LinkedHashSet<>();
        if (b.buttonsDeclared) {
            for (String key : b.buttons) if (InputActions.isPadKey(key)) resolvedButtons.add(key);
        } else {
            resolvedButtons.addAll(deriveButtons(b.actions));
        }
        this.buttons = Collections.unmodifiableSet(resolvedButtons);
        this.turboDefault = GameMetadata.turboNames(b.turboDefault);
        this.turboCore = GameMetadata.turboNames(b.turboCore);
    }

    /** 未显式声明 {@code input.buttons} 时由动作推导：move→dpad、confirm→a、secondary→b、pause→start。 */
    static Set<String> deriveButtons(Set<String> actions) {
        Set<String> out = new LinkedHashSet<>();
        if (actions == null) return out;
        for (String token : actions) {
            if (InputActions.isMove(token)) out.add("dpad");
            else if (InputActions.CONFIRM.equals(token)) out.add("a");
            else if (InputActions.SECONDARY.equals(token)) out.add("b");
            else if (InputActions.PAUSE.equals(token)) out.add("start");
            else if (InputActions.BUTTON_X.equals(token)) out.add("x");
            else if (InputActions.BUTTON_Y.equals(token)) out.add("y");
            else if (InputActions.BUTTON_L1.equals(token)) out.add("l1");
            else if (InputActions.BUTTON_R1.equals(token)) out.add("r1");
            else if (InputActions.BUTTON_L2.equals(token)) out.add("l2");
            else if (InputActions.BUTTON_R2.equals(token)) out.add("r2");
        }
        return out;
    }

    public String gameId() { return gameId; }

    public Set<String> actions() { return actions; }

    public boolean hasAction(String token) { return token != null && actions.contains(token); }

    public Map<String, String> labels() { return labels; }

    /** 标签文案；未声明时退回 fallback（可为空串）。 */
    public String label(String token, String fallback) {
        String value = token == null ? null : labels.get(token);
        return value == null || value.isEmpty() ? (fallback == null ? "" : fallback) : value;
    }

    public Set<String> repeat() { return repeat; }

    public boolean repeats(String token) { return token != null && repeat.contains(token); }

    public Pointer pointer() { return pointer; }

    public Map<String, List<String>> keymap() { return keymap; }

    public String pad() { return pad; }

    public boolean padAuto() { return PAD_AUTO.equals(pad); }

    public boolean analog() { return analog; }

    public Web web() { return web; }

    public Raw raw() { return raw; }

    /** 第二个动作注入的键族：{@code space} / {@code b}；旧 GameModule 适配用，不写进协议。 */
    public String secondaryKey() { return secondaryKey; }

    /** 虚拟手柄要显示的按键名集合（顺序与声明一致）。 */
    public Set<String> buttons() { return buttons; }

    /** 默认开启连发的按键名（input.turbo.default）。 */
    public Set<String> turboDefault() { return turboDefault; }

    /** 由核心按帧翻转连发的按键名（input.turbo.core）。 */
    public Set<String> turboCore() { return turboCore; }

    public boolean hasButton(String name) { return name != null && buttons.contains(name); }

    /** 按键集合 → {@link GameMetadata} 的 PAD_* 位（0 表示不显示虚拟手柄）。 */
    public int padBits() {
        int bits = 0;
        for (String key : buttons) {
            switch (key) {
                case "dpad": bits |= GameMetadata.PAD_DPAD; break;
                case "a": bits |= GameMetadata.PAD_CONFIRM; break;
                case "b": bits |= GameMetadata.PAD_SECOND; break;
                case "x": bits |= GameMetadata.PAD_X; break;
                case "y": bits |= GameMetadata.PAD_Y; break;
                case "l1": bits |= GameMetadata.PAD_L1; break;
                case "r1": bits |= GameMetadata.PAD_R1; break;
                case "l2": bits |= GameMetadata.PAD_L2; break;
                case "r2": bits |= GameMetadata.PAD_R2; break;
                case "start": bits |= GameMetadata.PAD_START; break;
                case "select": bits |= GameMetadata.PAD_SELECT; break;
                case "back": bits |= GameMetadata.PAD_BACK; break;
                default: break;
            }
        }
        return bits;
    }

    /**
     * 「遥控器可玩」自动派生（4.4，{@code D-024} 作废后以此为准）。
     *
     * <p>每个声明动作都能只靠遥控器默认映射触达（方向键、OK、返回、菜单），或由
     * {@code keymap} 显式给出遥控器键位；没有只能靠指针完成的步骤。
     */
    public boolean remotePlayable() {
        if (actions.isEmpty()) return false;
        boolean buttonPath = false;
        boolean declaresOnlyPointer = true;
        for (String action : actions) {
            if (InputActions.isPointer(action)) continue;
            declaresOnlyPointer = false;
            if (!reachableOnRemote(action)) return false;
            if (InputActions.isMove(action) || InputActions.CONFIRM.equals(action)) buttonPath = true;
        }
        if (declaresOnlyPointer) return false;
        if (pointer != null && pointer.needsPointer() && !buttonPath) return false;
        return true;
    }

    private boolean reachableOnRemote(String action) {
        if (InputActions.isMove(action) || InputActions.CONFIRM.equals(action)
                || InputActions.CANCEL.equals(action) || InputActions.PAUSE.equals(action)
                || InputActions.MENU.equals(action)) return true;
        List<String> overrides = keymap.get(action);
        if (overrides == null) return false;
        for (String binding : overrides) {
            if (binding != null && binding.startsWith("remote:")) return true;
        }
        return false;
    }

    public Builder toBuilder() {
        Builder b = new Builder(gameId);
        b.actions.addAll(actions);
        b.labels.putAll(labels);
        b.repeat.addAll(repeat);
        b.pointer = pointer;
        for (Map.Entry<String, List<String>> e : keymap.entrySet()) {
            b.keymap.put(e.getKey(), new ArrayList<>(e.getValue()));
        }
        b.pad = pad;
        b.analog = analog;
        b.web = web;
        b.raw = raw;
        b.secondaryKey = secondaryKey;
        b.buttons.addAll(buttons);
        b.buttonsDeclared = true;
        b.turboDefault.addAll(turboDefault);
        b.turboCore.addAll(turboCore);
        return b;
    }

    public static Builder builder(String gameId) { return new Builder(gameId); }

    /**
     * 从旧 {@link GameMetadata} 派生声明：保持现有 12 款内置玩法 / 网页 / ROM 的
     * 设备、按键与标签不变，特殊键位由 {@link GameRegistry} 显式覆盖。
     */
    public static InputSpec fromMetadata(GameMetadata meta) {
        if (meta == null) return fallback(HALL);
        Builder b = new Builder(meta.id);
        GameMetadata.Pad pad = meta.pad;
        if (meta.needs(GameMetadata.NEED_DPAD) || pad.has(GameMetadata.PAD_DPAD)) {
            for (String move : InputActions.MOVES) b.action(move);
        }
        if (pad.has(GameMetadata.PAD_CONFIRM) || meta.needs(GameMetadata.NEED_CONFIRM)) {
            b.action(InputActions.CONFIRM);
            if (!pad.confirm.isEmpty()) b.label(InputActions.CONFIRM, pad.confirm);
        }
        if (pad.has(GameMetadata.PAD_SECOND) || meta.needs(GameMetadata.NEED_SECOND_ACTION)) {
            b.action(InputActions.SECONDARY);
            if (!pad.second.isEmpty()) b.label(InputActions.SECONDARY, pad.second);
        }
        b.action(InputActions.CANCEL);
        if (pad.has(GameMetadata.PAD_START)) {
            b.action(InputActions.PAUSE);
            if (!pad.start.isEmpty()) b.label(InputActions.PAUSE, pad.start);
        }
        if (pad.has(GameMetadata.PAD_SELECT)) b.action(InputActions.CANCEL);
        if (pad.has(GameMetadata.PAD_SECOND) && pad.secondKey == GameMetadata.SECOND_KEY_SPACE) {
            b.secondaryKey = "space";
            b.keymap(InputActions.SECONDARY, "keyboard:space");
        }
        /* v0.5.2.2：虚拟手柄按键集合以 Pad 位为准；扩展键（X/Y/L1/R1/L2/R2）同时声明动作与
           手柄键位覆盖，标准手柄按这些键才能驱动对应动作（默认表里 button_x 仍是大厅 menu）。 */
        Set<String> buttons = new LinkedHashSet<>();
        if (pad.has(GameMetadata.PAD_DPAD)) buttons.add("dpad");
        if (pad.has(GameMetadata.PAD_CONFIRM)) buttons.add("a");
        if (pad.has(GameMetadata.PAD_SECOND)) buttons.add("b");
        if (pad.has(GameMetadata.PAD_X)) { buttons.add("x"); b.action(InputActions.BUTTON_X); b.keymap(InputActions.BUTTON_X, "gamepad:button_x"); }
        if (pad.has(GameMetadata.PAD_Y)) { buttons.add("y"); b.action(InputActions.BUTTON_Y); b.keymap(InputActions.BUTTON_Y, "gamepad:button_y"); }
        if (pad.has(GameMetadata.PAD_L1)) { buttons.add("l1"); b.action(InputActions.BUTTON_L1); b.keymap(InputActions.BUTTON_L1, "gamepad:button_l1"); }
        if (pad.has(GameMetadata.PAD_R1)) { buttons.add("r1"); b.action(InputActions.BUTTON_R1); b.keymap(InputActions.BUTTON_R1, "gamepad:button_r1"); }
        if (pad.has(GameMetadata.PAD_L2)) { buttons.add("l2"); b.action(InputActions.BUTTON_L2); b.keymap(InputActions.BUTTON_L2, "gamepad:button_l2"); }
        if (pad.has(GameMetadata.PAD_R2)) { buttons.add("r2"); b.action(InputActions.BUTTON_R2); b.keymap(InputActions.BUTTON_R2, "gamepad:button_r2"); }
        if (pad.has(GameMetadata.PAD_START)) buttons.add("start");
        if (pad.has(GameMetadata.PAD_SELECT)) buttons.add("select");
        if (pad.has(GameMetadata.PAD_BACK)) buttons.add("back");
        b.buttons(buttons.toArray(new String[0]));
        b.turboDefault(pad.turboDefault.toArray(new String[0]));
        b.turboCore(pad.turboCore.toArray(new String[0]));
        b.pad(pad.empty() ? PAD_NONE : PAD_AUTO);
        return b.build();
    }

    /** 取某款内容的输入声明：空串 / null 为大厅；未注册 id（测试用 id 等）退回标准兜底。 */
    public static InputSpec of(String gameId) {
        if (gameId == null || gameId.isEmpty()) return hall();
        InputSpec registered = GameRegistry.get().spec(gameId);
        return registered != null ? registered : fallback(gameId);
    }

    /** 未注册 id 的安全兜底：仍给一套标准方向 + 确认 + 取消，不声明连发。 */
    public static InputSpec fallback(String gameId) {
        Builder b = new Builder(gameId);
        for (String move : InputActions.MOVES) b.action(move);
        b.action(InputActions.CONFIRM);
        b.action(InputActions.CANCEL);
        b.pad(PAD_AUTO);
        return b.build();
    }

    /** 大厅（空串 id）的声明：方向连发是大厅既有约定。 */
    public static InputSpec hall() {
        Builder b = new Builder(HALL);
        for (String move : InputActions.MOVES) b.action(move);
        b.action(InputActions.CONFIRM).action(InputActions.CANCEL)
                .action(InputActions.PAUSE).action(InputActions.MENU);
        b.repeat(InputActions.MOVES);
        b.pad(PAD_AUTO);
        return b.build();
    }

    public static final class Builder {
        private final String gameId;
        private final Set<String> actions = new LinkedHashSet<>();
        private final Map<String, String> labels = new LinkedHashMap<>();
        private final Set<String> repeat = new LinkedHashSet<>();
        private Pointer pointer = Pointer.NONE;
        private final Map<String, List<String>> keymap = new LinkedHashMap<>();
        private String pad = PAD_AUTO;
        private boolean analog;
        private Web web;
        private Raw raw;
        private String secondaryKey = "b";
        private final Set<String> buttons = new LinkedHashSet<>();
        private boolean buttonsDeclared;
        private final Set<String> turboDefault = new LinkedHashSet<>();
        private final Set<String> turboCore = new LinkedHashSet<>();

        private Builder(String gameId) { this.gameId = gameId == null ? HALL : gameId; }

        public Builder action(String token) {
            if (token != null && !token.isEmpty()) actions.add(token);
            return this;
        }

        public Builder actions(String... tokens) {
            if (tokens != null) for (String token : tokens) action(token);
            return this;
        }

        public Builder label(String token, String text) {
            if (token != null && text != null && !text.isEmpty()) labels.put(token, text);
            return this;
        }

        public Builder repeat(String... tokens) {
            if (tokens != null) for (String token : tokens) {
                if (InputActions.isMove(token)) repeat.add(token);
            }
            return this;
        }

        public Builder pointer(String mode) {
            this.pointer = new Pointer(mode, InputActions.CONFIRM, InputActions.POINTER_MOVE);
            return this;
        }

        public Builder pointer(String mode, String click, String drag) {
            this.pointer = new Pointer(mode, click, drag);
            return this;
        }

        /** 追加覆盖绑定：{@code keymap("secondary", "keyboard:space")}；同一键后写覆盖先写。 */
        public Builder keymap(String token, String... bindings) {
            if (token == null || bindings == null) return this;
            List<String> list = keymap.get(token);
            if (list == null) {
                list = new ArrayList<>();
                keymap.put(token, list);
            }
            for (String binding : bindings) if (binding != null && !binding.isEmpty()) list.add(binding);
            return this;
        }

        /** v0.5.2.2：显式声明虚拟手柄显示哪些键（dpad/a/b/x/y/l1/r1/l2/r2/start/select/back）。 */
        public Builder buttons(String... keys) {
            buttonsDeclared = true;
            buttons.clear();
            if (keys != null) for (String key : keys) if (InputActions.isPadKey(key)) buttons.add(key);
            return this;
        }

        /** 分发声明 input.turbo.default：默认开启连发的按键名。 */
        public Builder turboDefault(String... keys) {
            turboDefault.clear();
            if (keys != null) for (String key : keys) {
                if (key != null && GameMetadata.isTurboKey(key.trim().toLowerCase(java.util.Locale.US))) {
                    turboDefault.add(key.trim().toLowerCase(java.util.Locale.US));
                }
            }
            return this;
        }

        /** 分发声明 input.turbo.core：由核心按帧翻转连发的按键名。 */
        public Builder turboCore(String... keys) {
            turboCore.clear();
            if (keys != null) for (String key : keys) {
                if (key != null && GameMetadata.isTurboKey(key.trim().toLowerCase(java.util.Locale.US))) {
                    turboCore.add(key.trim().toLowerCase(java.util.Locale.US));
                }
            }
            return this;
        }

        public Builder pad(String value) {
            this.pad = PAD_NONE.equals(value) ? PAD_NONE : PAD_AUTO;
            return this;
        }

        public Builder analog(boolean value) {
            this.analog = value;
            return this;
        }

        public Builder web(String profile, String... confirmKeys) {
            List<String> keys = new ArrayList<>();
            if (confirmKeys != null) for (String key : confirmKeys) if (key != null) keys.add(key);
            this.web = new Web(profile, keys);
            return this;
        }

        public Builder raw(String profile, String... codes) {
            List<String> list = new ArrayList<>();
            if (codes != null) for (String code : codes) if (code != null) list.add(code);
            this.raw = new Raw(profile, list);
            return this;
        }

        /** 旧 GameModule 第二动作的键族（"space" / "b"）。 */
        public Builder secondaryKey(String value) {
            this.secondaryKey = "space".equals(value) ? "space" : "b";
            return this;
        }

        public InputSpec build() { return new InputSpec(this); }
    }
}
