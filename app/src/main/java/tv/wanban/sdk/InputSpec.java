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
