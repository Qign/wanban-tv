package tv.wanban.arcade;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/**
 * v0.2.5.1: 原生小恐龙下线，改成"网页恐龙"。
 *
 * <p>主路径是内嵌 WebView（{@link WebGameActivity}），遥控器按键由 Activity 侧注入到页面；
 * 备选路径是把同一个链接丢给系统浏览器——系统浏览器没法注入按键，所以那条路只保证
 * "能打开、能打电话给系统"，不承诺手柄可用。
 *
 * <p>v0.2.5.3: 网页游戏从 1 款扩到 4 款。
 * v0.2.5.4: Flappy Bird 打开黑屏下线，现在只剩 小恐龙 / GamesOnTV / Surf 三款。
 * 每款声明自己的确认键序，不再一律注入 Space——GamesOnTV 靠 Enter 确认，Surf 走方向键。
 */
final class WebGameModule {
    /** 小恐龙沿用 v0.2.5.1 的 id；16 与 18 是 v0.2.5.3 新增的两款网页游戏。 */
    static final int DINO_ID = 9;
    static final int GAMES_ON_TV_ID = 16;
    static final int SURF_ID = 18;

    /**
     * v0.2.5.4: 17 号（Flappy Bird）打开黑屏，已下线。
     * 该 id 永久作废、不再分配给任何新游戏——否则老玩家收藏里残留的 17 会复活成别的游戏。
     */
    static final int RETIRED_ID = 17;

    static final String DINO_URL = "https://dinosaur.game/zh/dinosaur-game";
    static final String GAMES_ON_TV_URL = "https://gamesontv.online/zh";
    static final String SURF_URL = "https://apps.fuyeor.com/zh-cn/games/surf/";

    static final String KEY_SPACE = "Space";
    static final String KEY_ENTER = "Enter";
    static final String KEY_UP = "ArrowUp";
    static final String KEY_LEFT = "ArrowLeft";
    static final String KEY_RIGHT = "ArrowRight";
    static final String KEY_DOWN = "ArrowDown";

    private static final int C_SPACE = 32, C_ENTER = 13, C_UP = 38, C_LEFT = 37,
            C_RIGHT = 39, C_DOWN = 40;

    private WebGameModule() { }

    /** 全部网页游戏 id，自检与单测按这个顺序核对注册表。 */
    static int[] ids() { return new int[]{DINO_ID, GAMES_ON_TV_ID, SURF_ID}; }

    static boolean isWeb(int gameId) {
        return gameId == DINO_ID || gameId == GAMES_ON_TV_ID || gameId == SURF_ID;
    }

    /** v0.2.5.4: 作废 id —— 收藏、注册表、自检看到它都应该直接忽略。 */
    static boolean isRetired(int gameId) { return gameId == RETIRED_ID; }

    static String url(int gameId) {
        switch (gameId) {
            case GAMES_ON_TV_ID: return GAMES_ON_TV_URL;
            case SURF_ID: return SURF_URL;
            case DINO_ID:
            default: return DINO_URL;
        }
    }

    static String title(int gameId) {
        switch (gameId) {
            case GAMES_ON_TV_ID: return "GamesOnTV";
            case SURF_ID: return "Surf";
            default: return "小恐龙";
        }
    }

    /** 大厅卡片第二行：写清这款网页游戏吃哪些键，别让玩家自己猜。 */
    static String cardText(int gameId) {
        switch (gameId) {
            case GAMES_ON_TV_ID: return "网页游戏 · 方向键+确认键";
            case SURF_ID: return "网页游戏 · 方向键";
            default: return "网页游戏 · 确认键跳跃";
        }
    }

    /**
     * 确认键按下时要注入的键序。每款网页游戏的操作方式不同，不能共用一套：
     * GamesOnTV 是方向键导航 + Enter 确认；Surf 与 小恐龙 用 Space，小恐龙的行为保持不变。
     */
    static String[] confirmKeys(int gameId) {
        switch (gameId) {
            case GAMES_ON_TV_ID: return new String[]{KEY_ENTER};
            case SURF_ID: return new String[]{KEY_SPACE};
            case DINO_ID:
            default: return new String[]{KEY_SPACE};
        }
    }

    /** KeyboardEvent 里用的数值键码，必须和键名成对，否则页面听不到。 */
    static int keyCode(String key) {
        if (KEY_ENTER.equals(key)) return C_ENTER;
        if (KEY_UP.equals(key)) return C_UP;
        if (KEY_LEFT.equals(key)) return C_LEFT;
        if (KEY_RIGHT.equals(key)) return C_RIGHT;
        if (KEY_DOWN.equals(key)) return C_DOWN;
        return C_SPACE;
    }

    /** 确认键序的可读形式（"Enter" / "Space/ArrowUp"），自检与单测用。 */
    static String confirmHint(int gameId) {
        StringBuilder out = new StringBuilder();
        for (String key : confirmKeys(gameId)) {
            if (out.length() > 0) out.append('/');
            out.append(key);
        }
        return out.toString();
    }

    /** @return true = 已经拉起内嵌 WebView；false = 调用方可以退到系统浏览器。 */
    static boolean openEmbedded(Context context, int gameId) {
        if (context == null) return false;
        Intent intent = new Intent(context, WebGameActivity.class);
        intent.putExtra(WebGameActivity.EXTRA_GAME_ID, gameId);
        intent.putExtra(WebGameActivity.EXTRA_URL, url(gameId));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            return true;
        } catch (Exception error) {
            return false;
        }
    }

    /** 系统浏览器兜底：同样是那个链接，但没有按键注入。 */
    static boolean openExternal(Context context, int gameId) {
        if (context == null) return false;
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url(gameId)));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            return true;
        } catch (Exception error) {
            return false;
        }
    }
}
