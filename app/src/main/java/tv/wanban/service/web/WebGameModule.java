package tv.wanban.service.web;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import tv.wanban.arcade.WebGameActivity;
import tv.wanban.core.hall.HallModel;
import tv.wanban.core.lifecycle.SingleInstanceGuard;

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
 *
 * <p>v0.4.0.1: 新增 21 号「快手」——快手的 <b>PC 网页版</b>（{@code /new-reco} 推荐流）。
 * 与前三款网页游戏不同，这款必须用<b>桌面 Chrome UA</b>：移动 UA 下快手会把
 * {@code /new-reco} 判成移动端入口，直接甩到下载 App 的落地页。UA 因此从"全局唯一"
 * 改成"按 gameId 取"（{@link #userAgentOf(int)}），17 / 19 / 20 继续永久作废，
 * 21 是当前号位上限。
 */
public final class WebGameModule {
    /** 小恐龙沿用 v0.2.5.1 的 id；16 与 18 是 v0.2.5.3 新增的两款网页游戏。 */
    public static final int DINO_ID = 9;
    public static final int GAMES_ON_TV_ID = 16;
    public static final int SURF_ID = 18;
    /**
     * v0.4.0.1: 21 号「快手」——快手 PC 网页版。取 21 而不是复用 19：19 是 v0.4.0 下线的旧
     * 快手 web，永久作废，老设备收藏里残留的 19 只能被剔除、不能复活成新应用。
     */
    public static final int KUAISHOU_ID = 21;
    /**
     * v0.4.0.3: 22 号「节奏接物 · TV」——<b>离线</b>内置 H5 游戏，页面本体随 APK 一起装进
     * {@code assets/webgame/rhythm_tv.html}，由 {@code WebViewAssetLoader} 以
     * {@code https://appassets.androidplatform.net/assets/...} 装载，全程不联网。
     * 取 22 是因为 17 / 19 / 20 已永久作废，21 已被快手占用。
     */
    public static final int RHYTHM_TV_ID = 22;

    /**
     * v0.2.5.4: 17 号（Flappy Bird）打开黑屏，已下线。
     * 该 id 永久作废、不再分配给任何新游戏——否则老玩家收藏里残留的 17 会复活成别的游戏。
     *
     * <p>v0.4.0：19（快手web）、20（抖音web）两款短视频网页应用下线，这两个 id 同样永久作废，
     * 不再复用给任何新应用。老设备收藏里残留的 19/20 由 {@code HallModel} 的
     * "注册表里没有的 id 直接剔除"逻辑兜底，不会复活成别的应用。
     */
    public static final int RETIRED_ID = 17;

    /** 全部永久作废的 id：17 Flappy Bird、19 快手web（旧）、20 抖音web。一个都不许复用。 */
    static final int[] RETIRED_IDS = {17, 19, 20};

    public static final String DINO_URL = "https://dinosaur.game/zh/dinosaur-game";
    static final String GAMES_ON_TV_URL = "https://gamesontv.online/zh";
    static final String SURF_URL = "https://apps.fuyeor.com/zh-cn/games/surf/";
    public static final String KUAISHOU_URL = "https://www.kuaishou.com/new-reco";
    /**
     * v0.4.0.3: 离线页面的装载地址。<b>不是真的网络请求</b>——这个域名由
     * {@code WebViewAssetLoader} 在 {@code shouldInterceptRequest} 里拦下，直接读 APK 内的
     * assets，所以断网也能玩。用 https 虚拟域名而不是 {@code file://} 的原因：{@code file://}
     * 下 {@code localStorage} 与部分 JS API 会被 WebView 按"不安全来源"限制，而这个游戏
     * 的分数、成就、特殊道具记录全在 localStorage 里。
     */
    static final String RHYTHM_TV_URL =
            "https://appassets.androidplatform.net/assets/webgame/rhythm_tv.html";
    /** WebViewAssetLoader 的默认虚拟域名，离线页面只允许这一个 host。 */
    static final String ASSET_HOST = "appassets.androidplatform.net";

    public static final String KEY_SPACE = "Space";
    public static final String KEY_ENTER = "Enter";
    static final String KEY_UP = "ArrowUp";
    static final String KEY_LEFT = "ArrowLeft";
    static final String KEY_RIGHT = "ArrowRight";
    public static final String KEY_DOWN = "ArrowDown";

    private static final int C_SPACE = 32, C_ENTER = 13, C_UP = 38, C_LEFT = 37,
            C_RIGHT = 39, C_DOWN = 40;

    private WebGameModule() { }

    /** 全部网页游戏 id，自检与单测按这个顺序核对注册表。 */
    public static int[] ids() {
        /* v0.4.0.3：22 节奏接物 · TV 是离线内置 H5，同样走网页应用这条路由。 */
        return new int[]{DINO_ID, GAMES_ON_TV_ID, SURF_ID, KUAISHOU_ID, RHYTHM_TV_ID};
    }

    public static boolean isWeb(int gameId) {
        return gameId == DINO_ID || gameId == GAMES_ON_TV_ID || gameId == SURF_ID
                || gameId == KUAISHOU_ID || gameId == RHYTHM_TV_ID;
    }

    /**
     * v0.4.0.3: 是否为<b>离线</b>内置网页游戏。
     *
     * <p>离线这一档要同时关掉三套"在线站点才需要"的能力：空壳探测（{@code probePage}，
     * 对 canvas 型页面必然误判）、站外域名拦截（页面根本不出网，白名单只剩虚拟域名）、
     * UA 伪装（不需要骗谁，用默认 UA 即可）。返回键的"先暂停后退出"也只对离线游戏生效。
     */
    public static boolean isOffline(int gameId) {
        return gameId == RHYTHM_TV_ID;
    }

    /** v0.2.5.4: 作废 id —— 收藏、注册表、自检看到它都应该直接忽略。 */
    public static boolean isRetired(int gameId) {
        for (int retired : RETIRED_IDS) if (gameId == retired) return true;
        return false;
    }

    public static String url(int gameId) {
        switch (gameId) {
            case GAMES_ON_TV_ID: return GAMES_ON_TV_URL;
            case SURF_ID: return SURF_URL;
            case KUAISHOU_ID: return KUAISHOU_URL;
            case RHYTHM_TV_ID: return RHYTHM_TV_URL;
            case DINO_ID:
            default: return DINO_URL;
        }
    }

    public static String title(int gameId) {
        switch (gameId) {
            case GAMES_ON_TV_ID: return "GamesOnTV";
            case SURF_ID: return "Surf";
            case KUAISHOU_ID: return "快手";
            case RHYTHM_TV_ID: return "节奏接物";
            default: return "小恐龙";
        }
    }

    /** 大厅卡片第二行：写清这款网页游戏吃哪些键，别让玩家自己猜。 */
    public static String cardText(int gameId) {
        switch (gameId) {
            case GAMES_ON_TV_ID: return "网页游戏 · 方向键+确认键";
            case SURF_ID: return "网页游戏 · 方向键";
            case KUAISHOU_ID: return "网页应用 · 方向键上下翻";
            /* v0.4.0.3: 内置离线页，明写"离线可玩"，玩家不用怕断网。 */
            case RHYTHM_TV_ID: return "内置网页游戏 · 方向键+确认键 · 离线可玩";
            default: return "网页游戏 · 确认键跳跃";
        }
    }

    /**
     * 确认键按下时要注入的键序。每款网页游戏的操作方式不同，不能共用一套：
     * GamesOnTV 是方向键导航 + Enter 确认；Surf 与 小恐龙 用 Space，小恐龙的行为保持不变。
     *
     * <p>交互协议步骤 3：确认键序改由内容声明 {@code input.web.confirmKeys} 派生，
     * 本方法只做旧签名兼容转发，不再按 gameId 写 switch；新增网页应用只改注册处声明。
     */
    public static String[] confirmKeys(int gameId) {
        tv.wanban.sdk.InputSpec.Web web = tv.wanban.sdk.InputSpec.of(gameId).web();
        if (web == null || web.confirmKeys.isEmpty()) return new String[]{KEY_SPACE};
        return web.confirmKeys.toArray(new String[0]);
    }

    /** 网页应用输入档位（{@code dpad} / {@code pointer}），同样来自 {@code input.web.profile} 声明。 */
    public static String webProfile(int gameId) {
        tv.wanban.sdk.InputSpec.Web web = tv.wanban.sdk.InputSpec.of(gameId).web();
        return web == null ? "" : web.profile;
    }

    /** KeyboardEvent 里用的数值键码，必须和键名成对，否则页面听不到。 */
    public static int keyCode(String key) {
        if (KEY_ENTER.equals(key)) return C_ENTER;
        if (KEY_UP.equals(key)) return C_UP;
        if (KEY_LEFT.equals(key)) return C_LEFT;
        if (KEY_RIGHT.equals(key)) return C_RIGHT;
        if (KEY_DOWN.equals(key)) return C_DOWN;
        return C_SPACE;
    }

    /** 确认键序的可读形式（"Enter" / "Space/ArrowUp"），自检与单测用。 */
    public static String confirmHint(int gameId) {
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
    public static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 12; TV Build/SQ3A.220705.001) "
                    + "AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/113.0.0.0 Mobile Safari/537.36";

    /**
     * v0.4.0.1: 桌面 Chrome UA —— 只给明确要求"电脑浏览器"的网页应用用（目前是 21 快手）。
     *
     * <p>带 {@code Windows NT 10.0 / Win64; x64} 且不带 {@code Mobile} 段，站点会按 PC 版
     * 排版返回，快手因此给的是 {@code /new-reco} 的横屏推荐流，而不是"下载 App"落地页。
     * 版本号沿用容器里能跑通的 Chrome 113，避免站点拿"太新的版本"走别的分支。
     */
    public static final String USER_AGENT_DESKTOP =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                    + "AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/113.0.0.0 Safari/537.36";

    /** 这款网页应用该用哪条 UA：默认移动 TV Chrome，21 快手走桌面 Chrome。 */
    public static String userAgentOf(int gameId) {
        return gameId == KUAISHOU_ID ? USER_AGENT_DESKTOP : USER_AGENT;
    }

    /** 是否桌面浏览器标识（决定用桌面 UA，并据此接管音量流与页面内静音治理）。 */
    public static boolean isDesktopUa(int gameId) {
        return gameId == KUAISHOU_ID;
    }

    /*
     * v0.4.0.2 修正：这里原先还有"锁 width=1920 布局视口"的常量、按 gameId 返回视口宽度的
     * 方法、改写次数上限，以及改写页面视口 meta 的注入脚本。实测在电视上注入后画面只显示
     * 左侧一小块，已全部撤回 —— 布局视口交回站点自己的 viewport meta 决定，容器不再接管。
     */

    /** v0.4.0.2：页面内媒体静音复查的低频兜底间隔（毫秒），只为发现 SPA 换视频时新建的元素。 */
    public static final int MEDIA_SCAN_INTERVAL_MS = 1000;

    /** v0.4.0.2：同一个 video/audio 最多自动 {@code play()} 几次，避免和用户手动暂停打架。 */
    public static final int MEDIA_PLAY_ATTEMPT_LIMIT = 3;

    /**
     * v0.4.0.2：生成注入页面的治理脚本（只解静音，不碰视口与缩放）。
     *
     * <p>放在这里而不是 Activity 里，是因为 Activity 引用 android 类，纯 JVM 单测跑不起来；
     * 脚本内容要能被测试逐句钉住，所以留在这层纯 Java 里，由
     * {@code WebGameActivity#applyMediaGovernance} 取用后注入。
     *
     * <p>v0.4.0.2 修正：本脚本原先还包含"把 {@code meta[name=viewport]} 改写成
     * width=1920"的视口锁定逻辑，实测在电视上画面只显示左侧一小块，已整段删除；
     * 现在只保留解除静音，页面视口完全交回站点自己的 viewport meta。
     *
     * <p>逻辑写成"可重复执行"的幂等代码，并在 window 上留标记，避免每次
     * {@code onPageFinished}（前进/后退、SPA 换路由）重复挂监听器：
     * 页面播放器自己 {@code muted=true} 或 {@code volume<1} 时，遥控器音量键调到最大也没声，
     * 这里把 video/audio 的 muted 置 false、volume 置 1；只在"从头没播起来"
     * （{@code paused && currentTime≈0}）时才 {@code play()}，且每个元素最多试
     * {@link #MEDIA_PLAY_ATTEMPT_LIMIT} 次，不跟用户的手动暂停较劲。
     *
     * <p>观察范围刻意收窄：<b>不在 document 上挂 observer</b>，而是给每个 video/audio 元素
     * 单独挂一个 MutationObserver，只观察它自己的 {@code childList}（换 {@code <source>}）与
     * {@code muted / volume / src} 属性，{@code subtree} 一律不开。脚本自身只写属性、不改 DOM
     * 结构，且写入前先判"值是否已经正确"，通知会在一轮内收敛，不会自触发死循环。SPA 换视频
     * 后新出现的元素由 {@link #MEDIA_SCAN_INTERVAL_MS} 低频扫描发现并补挂 observer。
     */
    public static String mediaGovernanceJs() {
        return "(function(){"
                + "var SCAN_MS=" + MEDIA_SCAN_INTERVAL_MS + ";"
                + "var PLAY_MAX=" + MEDIA_PLAY_ATTEMPT_LIMIT + ";"
                /* ---- 解除静音：值不对才写，天然幂等，不会自激 ---- */
                + "function fixMedia(el){try{"
                + "if(!el||!el.tagName){return;}"
                + "var tag=el.tagName.toLowerCase();"
                + "if(tag!=='video'&&tag!=='audio'){return;}"
                + "if(el.defaultMuted){el.defaultMuted=false;}"
                + "if(el.muted){el.muted=false;}"
                + "if(el.volume<1){el.volume=1;}"
                + "if(el.muted&&el.removeAttribute){el.removeAttribute('muted');}"
                + "if(el.paused&&!el.ended&&el.currentTime<0.05){"
                + "if(!el.__wbPlay){el.__wbPlay=0;}"
                + "if(el.__wbPlay<PLAY_MAX){el.__wbPlay++;"
                + "var p=el.play();if(p&&p.catch){p.catch(function(){});}}}"
                + "}catch(e){}}"
                /* ---- 逐个媒体元素挂 observer：只看自己的 childList 与 muted/volume/src ---- */
                + "function watch(el){try{"
                + "if(!el||!el.tagName||el.__wbWatch){return;}"
                + "var tag=el.tagName.toLowerCase();"
                + "if(tag!=='video'&&tag!=='audio'){return;}"
                + "el.__wbWatch=true;"
                + "if(!window.MutationObserver){return;}"
                + "el.__wbMo=new MutationObserver(function(){fixMedia(el);});"
                + "el.__wbMo.observe(el,{childList:true,attributes:true,"
                + "attributeFilter:['muted','volume','src']});"
                + "}catch(e){}}"
                + "function scan(){try{"
                + "var l=document.querySelectorAll('video,audio');"
                + "for(var i=0;i<l.length;i++){watch(l[i]);fixMedia(l[i]);}"
                + "}catch(e){}}"
                + "function govern(){scan();}"
                + "govern();"
                + "if(window.__wanbanMediaReady){return;}"
                + "window.__wanbanMediaReady=true;"
                /* 站点自己改 muted / volume 时立刻改回来（捕获阶段先于站点逻辑） */
                + "document.addEventListener('volumechange',function(e){"
                + "var t=e&&e.target;if(t&&(t.muted||t.volume<1)){fixMedia(t);}},true);"
                + "document.addEventListener('play',function(e){fixMedia(e&&e.target);},true);"
                + "document.addEventListener('playing',function(e){fixMedia(e&&e.target);},true);"
                /* 低频兜底：SPA 换视频的新元素靠这里发现，不在 document 上挂 observer 空转 */
                + "setInterval(function(){if(document.hidden){return;}govern();},SCAN_MS);"
                + "})()";
    }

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
    /**
     * v0.4.0.1: 快手 PC 版。除主站外还有三类域必须放行，否则页面会卡在半截：
     * 账号域（{@code passport.kuaishou.com} 扫码登录）、静态资源/封面 CDN
     * （{@code *.kwimgs.com} / {@code *.yximgs.com}）、播放与上报域（{@code kuaishouzt.com}）。
     * 子域由 {@link #allowsHost(int, String)} 的"等于或为子域"规则覆盖。
     */
    private static final String[] KUAISHOU_HOSTS = {
            "kuaishou.com", "gifshow.com", "kuaishouzt.com",
            "kwimgs.com", "yximgs.com", "kwaicdn.com",
            "google.com", "gstatic.com", "googleapis.com",
    };
    /**
     * v0.4.0.3: 离线页面的唯一宿主域。这个域名的请求不会出网——容器里的
     * {@code WebViewAssetLoader} 会先拦下来读 APK 内 assets，所以白名单只留它一个。
     */
    private static final String[] OFFLINE_HOSTS = {ASSET_HOST};

    /** 这个 gameId 允许停留的宿主域（含子域）。 */
    private static String[] hostsOf(int gameId) {
        switch (gameId) {
            case GAMES_ON_TV_ID: return GAMES_ON_TV_HOSTS;
            case SURF_ID: return SURF_HOSTS;
            case KUAISHOU_ID: return KUAISHOU_HOSTS;
            /* v0.4.0.3: 离线页只认 WebViewAssetLoader 那个虚拟域名，别的域一律不许进。 */
            case RHYTHM_TV_ID: return OFFLINE_HOSTS;
            default: return DINO_HOSTS;
        }
    }

    /**
     * 落地 URL 的 host 是否属于这款应用的允许域。
     *
     * <p>按"等于或为子域"判断，{@code zh.gamesontv.online} 命中 {@code gamesontv.online}；
     * host 为空（about:blank、data: 等）一律放行，交给失败检测处理。
     */
    public static boolean allowsHost(int gameId, String host) {
        if (host == null || host.isEmpty()) return true;
        String h = host.toLowerCase(java.util.Locale.US);
        for (String allowed : hostsOf(gameId)) {
            if (h.equals(allowed) || h.endsWith("." + allowed)) return true;
        }
        return false;
    }

    /** 是否为需要拦掉的 App 外链 scheme（不是网页，WebView 打开只会白屏）。 */
    public static boolean isAppScheme(String schemeUrl) {
        if (schemeUrl == null) return false;
        String lower = schemeUrl.toLowerCase(java.util.Locale.US);
        for (String scheme : APP_SCHEMES) if (lower.startsWith(scheme)) return true;
        return false;
    }

    /**
     * 大厅卡片封面（{@code assets/} 内相对路径）。空串 = 该应用没有真封面，走占位底色 + 水印名。
     *
     * <p>v0.4.0：抖音 web 下线，{@code assets/covers/} 下的抖音封面与图标一并删除，现有网页
     * 应用都走占位卡片（v0.4.0.1 新增的 21 快手同样没有真封面）。绘制通路保留，日后要加真
     * 封面只需在这里返回资源路径。
     */
    public static String coverAsset(int gameId) {
        return "";
    }

    /** 大厅卡片图标（{@code assets/} 内相对路径，512×512）。空串 = 不画图标。 */
    public static String iconAsset(int gameId) {
        return "";
    }

    /** @return true = 已经拉起内嵌 WebView；false = 调用方可以退到系统浏览器。 */
    public static boolean openEmbedded(Context context, int gameId) {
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
    public static boolean openExternal(Context context, int gameId) {
        if (context == null) return false;
        /*
         * v0.4.0.3：离线游戏没有可外链的地址。
         * appassets.androidplatform.net 是 WebViewAssetLoader 在容器内部拦截的虚拟域名，
         * 交给系统浏览器只会拿到一个打不开的域名。宁可返回 false（大厅留在原地），
         * 也不要弹一个必然失败的外部浏览器。
         */
        if (isOffline(gameId)) return false;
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
