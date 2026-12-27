package tv.wanban.sdk;

import java.util.ArrayList;
import java.util.HashMap;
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
    /* 0.5.2.8：800+ 市场源下线性 find / upsert 会退化成 O(N²)，这里用 id 索引做到 O(1)。 */
    private final Map<String, GameMetadata> byId = new HashMap<>();
    private final Map<String, Integer> indexById = new HashMap<>();
    private final Map<String, Factory> modules = new LinkedHashMap<>();
    /* 交互协议步骤 1：每款内容的 input 声明值对象；旧 GameMetadata 注册时自动派生。 */
    private final Map<String, InputSpec> specs = new LinkedHashMap<>();

    public static synchronized GameRegistry get() {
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

    /** 注册内容及其 {@code input} 声明；声明为空时按旧字段自动派生。同 id 原地替换，不重复追加。 */
    public synchronized GameMetadata register(GameMetadata metadata, InputSpec input) {
        if (metadata == null || metadata.id == null) return null;
        InputSpec spec = input == null ? InputSpec.fromMetadata(metadata) : input;
        Integer at = indexById.get(metadata.id);
        if (at != null) {
            games.set(at, metadata);
        } else {
            indexById.put(metadata.id, games.size());
            games.add(metadata);
        }
        byId.put(metadata.id, metadata);
        specs.put(metadata.id, spec);
        return metadata;
    }

    /**
     * 安装/更新同 id 的内容（webapps.json 在线清单刷新用）：已有条目原地替换元数据与
     * 输入声明，不改变大厅顺序；新 id 则追加。
     */
    public GameMetadata upsert(GameMetadata metadata, InputSpec input) {
        return register(metadata, input);
    }

    /**
     * v0.5.4.2：摘掉一条已注册内容（关闭 FC 市场源后市场与「我的」都不该再出现它的未下载条目）。
     * 只供源启停联动使用；内置条目（离线 H5 等）不要移除。移除后重建后续下标，保持 O(1) 查找。
     */
    public synchronized boolean remove(String id) {
        if (id == null) return false;
        Integer at = indexById.get(id);
        if (at == null) return false;
        games.remove(at.intValue());
        byId.remove(id);
        indexById.remove(id);
        specs.remove(id);
        for (int i = at.intValue(); i < games.size(); i++) {
            GameMetadata meta = games.get(i);
            if (meta != null && meta.id != null) indexById.put(meta.id, i);
        }
        return true;
    }

    /** 某款内容的输入声明；未注册返回 null。 */
    public synchronized InputSpec spec(String id) { return id == null ? null : specs.get(id); }

    /** Registration port reserved for the L2 engine; nothing dispatches to it before A3. */
    public synchronized void register(String key, Factory factory) { modules.put(key, factory); }

    public synchronized GameModule create(String key) {
        Factory factory = modules.get(key);
        return factory == null ? null : factory.create();
    }

    public synchronized List<String> moduleKeys() { return new ArrayList<>(modules.keySet()); }

    public synchronized GameMetadata find(String id) {
        return id == null ? null : byId.get(id);
    }

    public synchronized GameMetadata byName(String name) {
        for (int i = 0; i < games.size(); i++) if (games.get(i).name.equals(name)) return games.get(i);
        return null;
    }

    public synchronized List<GameMetadata> all() { return new ArrayList<>(games); }

    /** 按注册顺序直接取下标处的条目，不复制整表（供大厅槽位映射逐帧使用）。 */
    public synchronized GameMetadata at(int index) {
        return index >= 0 && index < games.size() ? games.get(index) : null;
    }

    public synchronized int size() { return games.size(); }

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

        /* 9 / 16 / 18 / 21 四款在线网页应用已迁出宿主：配置真源是应用仓库的
           webapps.json，由 WebAppLibrary 在线拉到后经 WebAppConfig 注册为 KIND_WEB。
           宿主只内置 22 号离线 H5（页面在 APK assets 里，不走在线清单）。 */

        // 14-15 NES（FCEUmm 核心）：内置 FC 已下线，NesRom.ALL 为空；保留循环供后续在线 ROM 注册
        for (NesRom rom : NesRom.ALL) {
            register(new GameMetadata(rom.id, GameMetadata.KIND_NES, rom.name, rom.icon, RM | KB | GP, IMMERSIVE,
                    DPAD | OK | SECOND, NesGameModule.class,
                    GameMetadata.pad(P_DPAD | P_OK | P_SECOND | P_START | P_SELECT,
                            "A", "B", GameMetadata.SECOND_KEY_B, "START")));
        }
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
