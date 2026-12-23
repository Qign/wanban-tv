package tv.wanban.sdk;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.service.nes.NesGameModule;
import tv.wanban.service.nes.NesRom;
import tv.wanban.service.web.WebGameModule;
import tv.wanban.apps.builtin.RemoteGameModule;

/**
 * Single source of truth for the built-in games plus the registration port
 * the L2 engine will use. {@link GameCatalog} is kept as a thin facade so the
 * existing call sites stay untouched.
 *
 * <p>v0.4.2: 内置 Java 小游戏（id 1-8、11-13）整体移出主包，归档到《待分发》目录，
 * 原 id 永久作废不再复用；注册表只剩内嵌网页应用（9 / 16 / 18 / 21 / 22）与
 * 运行时按需加入的在线 FC 图书馆条目。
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
    private final Map<String, InputSpec> specs = new LinkedHashMap<>();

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
    public InputSpec spec(String id) { return id == null ? null : specs.get(id); }

    /** Registration port reserved for the L2 engine; nothing dispatches to it before A3. */
    public void register(String key, Factory factory) { modules.put(key, factory); }

    public GameModule create(String key) {
        Factory factory = modules.get(key);
        return factory == null ? null : factory.create();
    }

    public List<String> moduleKeys() { return new ArrayList<>(modules.keySet()); }

    public GameMetadata find(String id) {
        if (id == null) return null;
        for (int i = 0; i < games.size(); i++) if (id.equals(games.get(i).id)) return games.get(i);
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
        final int IMMERSIVE = GameMetadata.LAYOUT_IMMERSIVE;
        final int DPAD = GameMetadata.NEED_DPAD, OK = GameMetadata.NEED_CONFIRM;
        final int HOLD = GameMetadata.NEED_SIMULTANEOUS, SECOND = GameMetadata.NEED_SECOND_ACTION;
        final int P_DPAD = GameMetadata.PAD_DPAD, P_OK = GameMetadata.PAD_CONFIRM;
        final int P_SECOND = GameMetadata.PAD_SECOND, P_START = GameMetadata.PAD_START;
        final int P_SELECT = GameMetadata.PAD_SELECT;

        /* 1-8、11-13：内置 Java 小游戏（贪吃蛇、坦克大战、俄罗斯方块、2048、打砖块、五子棋、
           推箱子、斗地主·练习、天天过马路、飞机大战、黄金矿工）已于 v0.4.2 移出主包，
           源码归档在 D:\AI\待分发。这些 id 永久作废，不再注册，也不复用给新内容。
           10 迷宫追逐自 v0.4.0.5 起改为 wanban-apps 渠道 DEX 小应用，同样永久作废。 */

        // 9 小恐龙：网页封装（WebGameModule），遥控器上方向键与键盘 W 都是「跳跃（确认）」
        GameMetadata dino = new GameMetadata(WebGameModule.DINO_ID, GameMetadata.KIND_WEB, "小恐龙", "恐",
                RM | KB | GP | MS, IMMERSIVE, DPAD | OK | HOLD, RemoteGameModule.class,
                GameMetadata.pad(P_DPAD | P_OK | P_START, "跳跃", "暂停"));
        register(dino, InputSpec.fromMetadata(dino).toBuilder()
                .keymap(InputActions.CONFIRM, "keyboard:w", "remote:dpad_up", "gamepad:dpad_up")
                .web("dpad", WebGameModule.KEY_SPACE).build());

        // 14-15 NES（FCEUmm 核心）：内置 FC 已下线，NesRom.ALL 为空；保留循环供后续在线 ROM 注册
        for (NesRom rom : NesRom.ALL) {
            register(new GameMetadata(rom.id, GameMetadata.KIND_NES, rom.name, rom.icon, RM | KB | GP, IMMERSIVE,
                    DPAD | OK | SECOND, NesGameModule.class,
                    GameMetadata.pad(P_DPAD | P_OK | P_SECOND | P_START | P_SELECT,
                            "A", "B", GameMetadata.SECOND_KEY_B, "START")));
        }
        // 16 与 18 网页游戏（v0.2.5.3 起，v0.2.5.4 下架 17 Flappy Bird）：与小恐龙同一套内嵌
        // WebView，确认键各自不同，按键提示写在 pad 上；module 位沿用 RemoteGameModule。
        GameMetadata gamesOnTv = new GameMetadata(WebGameModule.GAMES_ON_TV_ID, GameMetadata.KIND_WEB,
                WebGameModule.title(WebGameModule.GAMES_ON_TV_ID),
                "视", RM | KB | GP | MS, IMMERSIVE, DPAD | OK, RemoteGameModule.class,
                GameMetadata.pad(P_DPAD | P_OK, "确认"));
        registerWeb(gamesOnTv, "dpad", WebGameModule.KEY_ENTER);
        GameMetadata surf = new GameMetadata(WebGameModule.SURF_ID, GameMetadata.KIND_WEB,
                WebGameModule.title(WebGameModule.SURF_ID),
                "浪", RM | KB | GP | MS, IMMERSIVE, DPAD | OK, RemoteGameModule.class,
                GameMetadata.pad(P_DPAD | P_OK, "确认"));
        registerWeb(surf, "dpad", WebGameModule.KEY_SPACE);
        /* v0.4.0: 19 快手web 与 20 抖音web 两款短视频网页应用整体下线——能打开页面但
           满足不了快速刷短视频的体验。两个 id 就此作废，不再复用给任何新应用。 */
        // v0.4.0.1: 21 快手——这次是快手的 PC 网页版（桌面 UA、横屏全屏），与已作废的 19 无关。
        GameMetadata kuaishou = new GameMetadata(WebGameModule.KUAISHOU_ID, GameMetadata.KIND_WEB,
                WebGameModule.title(WebGameModule.KUAISHOU_ID),
                "快", RM | KB | GP | MS, IMMERSIVE, DPAD | OK, RemoteGameModule.class,
                GameMetadata.pad(P_DPAD | P_OK, "下一条"));
        registerWeb(kuaishou, "pointer", WebGameModule.KEY_DOWN);
        /* v0.4.0.3: 22 号「节奏接物 · TV」——离线内置 H5，页面随 APK 装在 assets/webgame 里，
           由同一个 WebView 容器加载，断网也能玩。操作只用遥控器方向键 + 确认键。 */
        GameMetadata rhythmTv = new GameMetadata(WebGameModule.RHYTHM_TV_ID, GameMetadata.KIND_WEB,
                WebGameModule.title(WebGameModule.RHYTHM_TV_ID),
                "节", RM | KB | GP, IMMERSIVE, DPAD | OK, RemoteGameModule.class,
                GameMetadata.pad(P_DPAD | P_OK, "确认"));
        registerWeb(rhythmTv, "dpad", WebGameModule.KEY_ENTER);
    }

    /** 网页应用注册：旧字段照常派生，再补上 {@code input.web} 声明（profile + confirmKeys）。 */
    private void registerWeb(GameMetadata meta, String profile, String... confirmKeys) {
        register(meta, InputSpec.fromMetadata(meta).toBuilder()
                .web(profile, confirmKeys).build());
    }
}
