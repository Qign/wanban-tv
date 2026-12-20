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
 * v0.4.0: 抖音 web（20）与快手 web（19）两款短视频网页应用整体下线——能打开页面但
 * 满足不了快速刷短视频的体验。通用内嵌 WebView 容器（{@link WebGameActivity}）与
 * 通用 UA、外链 scheme 拦截能力全部保留，只是不再有站点专项配置。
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
     *
     * <p>v0.4.0：19（快手web）、20（抖音web）两款短视频网页应用下线，这两个 id 同样永久作废，
     * 不再复用给任何新应用。老设备收藏里残留的 19/20 由 {@code HallModel} 的
     * "注册表里没有的 id 直接剔除"逻辑兜底，不会复活成别的应用。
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
    static int[] ids() {
        return new int[]{DINO_ID, GAMES_ON_TV_ID, SURF_ID};
    }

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

    /* ---------------- v0.3.0.11：UA、域名白名单、App 外链 scheme、封面资源 ---------------- */

    /**
     * 统一的 WebView UA。
     *
     * <p>不设时 WebView 用的是自带 UA，带 {@code ; wv} 标记，部分站点会按"可被内嵌"
     * 分支直接回接口态 JSON 或空壳页（黑屏、无正文）。这里显式声明成
     * 标准 Chrome 移动端 UA，各站点都按普通移动浏览器返回完整 HTML。
     */
    static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 12; TV Build/SQ3A.220705.001) "
                    + "AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/113.0.0.0 Mobile Safari/537.36";

    /**
     * App 外链 scheme：页面里点"打开 App / 下载客户端"时会跳这些，WebView 自身处理不了，
     * 放过去就是白屏（这就是"跳转错乱"的来源），所以容器里一律拦掉并拉回入口。
     */
    private static final String[] APP_SCHEMES = {
            "sslocal://", "intent://", "market://", "taobao://",
            "weixin://", "alipays://", "openapp.jdmobile://", "bilibili://",
            "mailto:", "tel:", "sms:",
    };

    private static final String[] DINO_HOSTS = {
            "dinosaur.game", "chromedino.com", "google.com", "gstatic.com", "googleapis.com",
    };
    private static final String[] GAMES_ON_TV_HOSTS = {
            "gamesontv.online", "google.com", "gstatic.com", "googleapis.com",
    };
    private static final String[] SURF_HOSTS = {
            "fuyeor.com", "google.com", "gstatic.com", "googleapis.com",
    };

    /** 这个 gameId 允许停留的宿主域（含子域）。 */
    private static String[] hostsOf(int gameId) {
        switch (gameId) {
            case GAMES_ON_TV_ID: return GAMES_ON_TV_HOSTS;
            case SURF_ID: return SURF_HOSTS;
            default: return DINO_HOSTS;
        }
    }

    /**
     * 落地 URL 的 host 是否属于这款应用的允许域。
     *
     * <p>按"等于或为子域"判断，{@code zh.gamesontv.online} 命中 {@code gamesontv.online}；
     * host 为空（about:blank、data: 等）一律放行，交给失败检测处理。
     */
    static boolean allowsHost(int gameId, String host) {
        if (host == null || host.isEmpty()) return true;
        String h = host.toLowerCase(java.util.Locale.US);
        for (String allowed : hostsOf(gameId)) {
            if (h.equals(allowed) || h.endsWith("." + allowed)) return true;
        }
        return false;
    }

    /** 是否为需要拦掉的 App 外链 scheme（不是网页，WebView 打开只会白屏）。 */
    static boolean isAppScheme(String schemeUrl) {
        if (schemeUrl == null) return false;
        String lower = schemeUrl.toLowerCase(java.util.Locale.US);
        for (String scheme : APP_SCHEMES) if (lower.startsWith(scheme)) return true;
        return false;
    }

    /**
     * 大厅卡片封面（{@code assets/} 内相对路径）。空串 = 该应用没有真封面，走占位底色 + 水印名。
     *
     * <p>v0.4.0：抖音 web 下线，{@code assets/covers/} 下的抖音封面与图标一并删除，现有三款
     * 网页游戏都走占位卡片。绘制通路保留，日后要加真封面只需在这里返回资源路径。
     */
    static String coverAsset(int gameId) {
        return "";
    }

    /** 大厅卡片图标（{@code assets/} 内相对路径，512×512）。空串 = 不画图标。 */
    static String iconAsset(int gameId) {
        return "";
    }

    /** @return true = 已经拉起内嵌 WebView；false = 调用方可以退到系统浏览器。 */
    static boolean openEmbedded(Context context, int gameId) {
        if (context == null) return false;
        /*
         * v0.3.0.10：防多开。同一个网页应用已经开着（容器在栈顶、大厅在它后面）时，
         * 再 startActivity 只会又叠一个容器，所以这里直接认作"已经打开"返回。
         * 不同网页应用则放行——真正的复用交给 manifest 的 singleTask + onNewIntent。
         */
        if (SingleInstanceGuard.webAlreadyOpen(gameId)) return true;
        Intent intent = new Intent(context, WebGameActivity.class);
        intent.putExtra(WebGameActivity.EXTRA_GAME_ID, gameId);
        intent.putExtra(WebGameActivity.EXTRA_URL, url(gameId));
        /* SINGLE_TOP/CLEAR_TOP 与 singleTask 一起，保证永远只有一份容器实例。 */
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            context.startActivity(intent);
            SingleInstanceGuard.openWeb(gameId);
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
