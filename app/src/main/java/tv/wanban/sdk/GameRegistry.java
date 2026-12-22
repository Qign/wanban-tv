package tv.wanban.sdk;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.service.nes.NesGameModule;
import tv.wanban.service.nes.NesRom;
import tv.wanban.service.web.WebGameModule;
import tv.wanban.apps.builtin.RemoteGameModule;

/**
 * Single source of truth for the 13 built-in games plus the registration port
 * the L2 engine will use. {@link GameCatalog} is kept as a thin facade so the
 * existing call sites stay untouched.
 *
 * <p>B2: every game also declares the virtual-pad keys it really reads, so the
 * phone pad is driven by the declaration and never by a per-game id switch.
 */
public final class GameRegistry {
    /** Module factory; the L2 engine registers through {@link #register(String, Factory)}. */
    public interface Factory { GameModule create(); }

    private static GameRegistry instance;

    private final List<GameMetadata> games = new ArrayList<>();
    private final Map<String, Factory> modules = new LinkedHashMap<>();
    /* 交互协议步骤 1：每款内容的 input 声明值对象；旧 GameMetadata 注册时自动派生。 */
    private final Map<Integer, InputSpec> specs = new LinkedHashMap<>();

    public static GameRegistry get() {
        if (instance == null) {
            GameRegistry registry = new GameRegistry();
            registry.registerBuiltIns();
            instance = registry;
        }
        return instance;
    }

    public GameMetadata register(GameMetadata metadata) {
        return register(metadata, InputSpec.fromMetadata(metadata));
    }

    /** 注册内容及其 {@code input} 声明；声明为空时按旧字段自动派生。 */
    public GameMetadata register(GameMetadata metadata, InputSpec input) {
        games.add(metadata);
        specs.put(metadata.id, input == null ? InputSpec.fromMetadata(metadata) : input);
        return metadata;
    }

    /** 某款内容的输入声明；未注册返回 null。 */
    public InputSpec spec(int id) { return specs.get(id); }

    /** Registration port reserved for the L2 engine; nothing dispatches to it before A3. */
    public void register(String key, Factory factory) { modules.put(key, factory); }

    public GameModule create(String key) {
        Factory factory = modules.get(key);
        return factory == null ? null : factory.create();
    }

    public List<String> moduleKeys() { return new ArrayList<>(modules.keySet()); }

    public GameMetadata find(int id) {
        for (int i = 0; i < games.size(); i++) if (games.get(i).id == id) return games.get(i);
        return null;
    }

    public GameMetadata byName(String name) {
        for (int i = 0; i < games.size(); i++) if (games.get(i).name.equals(name)) return games.get(i);
        return null;
    }

    public List<GameMetadata> all() { return new ArrayList<>(games); }

    public int size() { return games.size(); }

    private void registerBuiltIns() {
        final int RM = GameMetadata.DEV_REMOTE, KB = GameMetadata.DEV_KEYBOARD;
        final int GP = GameMetadata.DEV_GAMEPAD, MS = GameMetadata.DEV_MOUSE;
        final int CENTERED = GameMetadata.LAYOUT_CENTERED, IMMERSIVE = GameMetadata.LAYOUT_IMMERSIVE;
        final int DPAD = GameMetadata.NEED_DPAD, OK = GameMetadata.NEED_CONFIRM;
        final int HOLD = GameMetadata.NEED_SIMULTANEOUS, EXTRA = GameMetadata.NEED_EXTRA_ACTION;
        final int SECOND = GameMetadata.NEED_SECOND_ACTION;
        // B2 pad declarations: only the keys each game actually consumes.
        final int P_DPAD = GameMetadata.PAD_DPAD, P_OK = GameMetadata.PAD_CONFIRM;
        final int P_SECOND = GameMetadata.PAD_SECOND, P_START = GameMetadata.PAD_START;
        final int P_SELECT = GameMetadata.PAD_SELECT;

        // 1 贪吃蛇：局内状态仍在 ArcadeView，模块位留待 A3 抽取
        register(new GameMetadata(1, "贪吃蛇", "S", RM | KB | GP, CENTERED, DPAD | OK, null,
                GameMetadata.pad(P_DPAD | P_OK, "暂停")));
        // 2 坦克大战：遥控器不是基线设备（只认手柄/键盘来源）；键盘 J 是既有开火快捷键
        GameMetadata tanks = new GameMetadata(2, "坦克大战", "T", KB | GP, IMMERSIVE, DPAD | OK | HOLD, null,
                GameMetadata.pad(P_DPAD | P_OK | P_START, "开火", "暂停"));
        register(tanks, InputSpec.fromMetadata(tanks).toBuilder()
                .keymap(InputActions.CONFIRM, "keyboard:j").build());
        // 3 俄罗斯方块：多一个「直落」，声明为第二个动作键；方向键沿用既有连发
        GameMetadata tetris = new GameMetadata(3, "俄罗斯方块", "方", RM | KB | GP, CENTERED, DPAD | OK | EXTRA,
                RemoteGameModule.class,
                GameMetadata.pad(P_DPAD | P_OK | P_SECOND | P_START, "旋转", "直落",
                        GameMetadata.SECOND_KEY_SPACE, "暂停"));
        register(tetris, InputSpec.fromMetadata(tetris).toBuilder()
                .repeat(InputActions.MOVES).build());
        register(new GameMetadata(4, "2048", "2048", RM | KB | GP, CENTERED, DPAD | OK,
                RemoteGameModule.class, GameMetadata.pad(P_DPAD | P_OK, "重开")));
        register(new GameMetadata(5, "打砖块", "球", RM | KB | GP | MS, IMMERSIVE, DPAD | OK | HOLD,
                RemoteGameModule.class, GameMetadata.pad(P_DPAD | P_OK | P_START, "发球", "暂停")));
        // 6 五子棋：方向键沿用既有连发
        GameMetadata gomoku = new GameMetadata(6, "五子棋", "五", RM | KB | GP | MS, CENTERED, DPAD | OK,
                RemoteGameModule.class, GameMetadata.pad(P_DPAD | P_OK, "落子"));
        register(gomoku, InputSpec.fromMetadata(gomoku).toBuilder()
                .repeat(InputActions.MOVES).build());
        register(new GameMetadata(7, "推箱子", "箱", RM | KB | GP, CENTERED, DPAD | OK,
                RemoteGameModule.class, GameMetadata.pad(P_DPAD | P_OK, "撤回")));
        // 8 斗地主 · 练习：B 是「过牌」第二动作（不是取消）；方向键沿用既有连发
        GameMetadata landlord = new GameMetadata(8, "斗地主 · 练习", "牌", RM | KB | GP | MS, CENTERED, DPAD | OK,
                RemoteGameModule.class, GameMetadata.pad(P_DPAD | P_OK, "出牌"));
        register(landlord, InputSpec.fromMetadata(landlord).toBuilder()
                .repeat(InputActions.MOVES)
                .keymap(InputActions.SECONDARY, "keyboard:b", "remote:button_b", "gamepad:button_b")
                .build());
        // 9 小恐龙：遥控器上方向键与键盘 W 都是「跳跃（确认）」
        GameMetadata dino = new GameMetadata(9, "小恐龙", "恐", RM | KB | GP | MS, IMMERSIVE, DPAD | OK | HOLD,
                RemoteGameModule.class, GameMetadata.pad(P_DPAD | P_OK | P_START, "跳跃", "暂停"));
        register(dino, InputSpec.fromMetadata(dino).toBuilder()
                .keymap(InputActions.CONFIRM, "keyboard:w", "remote:dpad_up", "gamepad:dpad_up")
                .build());
        // 10 迷宫追逐：只吃方向键，没有确认键
        register(new GameMetadata(10, "迷宫追逐", "迷", RM | KB | GP, CENTERED, DPAD,
                RemoteGameModule.class, GameMetadata.pad(P_DPAD, "")));
        register(new GameMetadata(11, "天天过马路", "路", RM | KB | GP, IMMERSIVE, DPAD | OK,
                RemoteGameModule.class, GameMetadata.pad(P_DPAD | P_OK, "确认")));
        register(new GameMetadata(12, "飞机大战", "机", RM | KB | GP, IMMERSIVE, DPAD | OK | HOLD,
                RemoteGameModule.class, GameMetadata.pad(P_DPAD | P_OK | P_START, "炸弹", "暂停")));
        // 13 黄金矿工：一只「放钩」就够，不要十字键
        register(new GameMetadata(13, "黄金矿工", "金", RM | KB | GP, CENTERED, OK,
                RemoteGameModule.class, GameMetadata.pad(P_OK, "放钩")));
        // 14-15 NES（FCEUmm 核心）：十字键 + A + B + SELECT + START，没有 X/Y，也不做连发
        for (NesRom rom : NesRom.ALL) {
            register(new GameMetadata(rom.id, rom.name, rom.icon, RM | KB | GP, IMMERSIVE,
                    DPAD | OK | SECOND, NesGameModule.class,
                    GameMetadata.pad(P_DPAD | P_OK | P_SECOND | P_START | P_SELECT,
                            "A", "B", GameMetadata.SECOND_KEY_B, "START")));
        }
        // 16 与 18 网页游戏（v0.2.5.3 起，v0.2.5.4 下架 17 Flappy Bird）：与小恐龙同一套内嵌
        // WebView，确认键各自不同，按键提示写在 pad 上；module 位沿用 RemoteGameModule。
        GameMetadata gamesOnTv = new GameMetadata(WebGameModule.GAMES_ON_TV_ID,
                WebGameModule.title(WebGameModule.GAMES_ON_TV_ID),
                "视", RM | KB | GP | MS, IMMERSIVE, DPAD | OK, RemoteGameModule.class,
                GameMetadata.pad(P_DPAD | P_OK, "确认"));
        registerWeb(gamesOnTv, "dpad", WebGameModule.KEY_ENTER);
        GameMetadata surf = new GameMetadata(WebGameModule.SURF_ID, WebGameModule.title(WebGameModule.SURF_ID),
                "浪", RM | KB | GP | MS, IMMERSIVE, DPAD | OK, RemoteGameModule.class,
                GameMetadata.pad(P_DPAD | P_OK, "确认"));
        registerWeb(surf, "dpad", WebGameModule.KEY_SPACE);
        /* v0.4.0: 19 快手web 与 20 抖音web 两款短视频网页应用整体下线——能打开页面但
           满足不了快速刷短视频的体验。两个 id 就此作废，不再复用给任何新应用。 */
        // v0.4.0.1: 21 快手——这次是快手的 PC 网页版（桌面 UA、横屏全屏），与已作废的 19 无关。
        GameMetadata kuaishou = new GameMetadata(WebGameModule.KUAISHOU_ID, WebGameModule.title(WebGameModule.KUAISHOU_ID),
                "快", RM | KB | GP | MS, IMMERSIVE, DPAD | OK, RemoteGameModule.class,
                GameMetadata.pad(P_DPAD | P_OK, "下一条"));
        registerWeb(kuaishou, "pointer", WebGameModule.KEY_DOWN);
        /* v0.4.0.3: 22 号「节奏接物 · TV」——离线内置 H5，页面随 APK 装在 assets/webgame 里，
           由同一个 WebView 容器加载，断网也能玩。操作只用遥控器方向键 + 确认键。 */
        GameMetadata rhythmTv = new GameMetadata(WebGameModule.RHYTHM_TV_ID, WebGameModule.title(WebGameModule.RHYTHM_TV_ID),
                "节", RM | KB | GP, IMMERSIVE, DPAD | OK, RemoteGameModule.class,
                GameMetadata.pad(P_DPAD | P_OK, "确认"));
        registerWeb(rhythmTv, "dpad", WebGameModule.KEY_ENTER);
        /* 9 小恐龙（网页恐龙）的 web 声明与其余网页应用共用同一条派生路径。 */
        GameMetadata dinoMeta = find(9);
        if (dinoMeta != null) {
            specs.put(dinoMeta.id, specs.get(dinoMeta.id).toBuilder()
                    .web("dpad", WebGameModule.KEY_SPACE).build());
        }
    }

    /** 网页应用注册：旧字段照常派生，再补上 {@code input.web} 声明（profile + confirmKeys）。 */
    private void registerWeb(GameMetadata meta, String profile, String... confirmKeys) {
        register(meta, InputSpec.fromMetadata(meta).toBuilder()
                .web(profile, confirmKeys).build());
    }
}
