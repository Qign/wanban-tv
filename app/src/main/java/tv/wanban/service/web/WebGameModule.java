package tv.wanban.service.web;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import tv.wanban.arcade.WebGameActivity;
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
    /**
     * C-01：内置网页应用改用字符串 id，归在官方保留命名空间的 {@code tv.wanban.web.*} 子段，
     * 与分发小应用（{@code tv.wanban.<name>}）、FC ROM slug 三段互不重叠、永不复用。
     */
    public static final String DINO_ID = "tv.wanban.web.dino";
    public static final String GAMES_ON_TV_ID = "tv.wanban.web.gamesontv";
    public static final String SURF_ID = "tv.wanban.web.surf";
    /** 快手 PC 网页版（原 21 号，桌面 UA）。 */
    public static final String KUAISHOU_ID = "tv.wanban.web.kuaishou";
    /**
     * 「节奏接物 · TV」——<b>离线</b>内置 H5 游戏，页面本体随 APK 一起装进
     * {@code assets/webgame/rhythm_tv.html}，由 {@code WebViewAssetLoader} 以
     * {@code https://appassets.androidplatform.net/assets/...} 装载，全程不联网。
     */
    public static final String RHYTHM_TV_ID = "tv.wanban.web.rhythm-tv";

    /**
     * v0.4.0.3: 离线页面的装载地址。<b>不是真的网络请求</b>——这个域名由
     * {@code WebViewAssetLoader} 在 {@code shouldInterceptRequest} 里拦下，直接读 APK 内的
     * assets，所以断网也能玩。
     */
    static final String RHYTHM_TV_URL =
            "https://appassets.androidplatform.net/assets/webgame/rhythm_tv.html";
    /** WebViewAssetLoader 的默认虚拟域名，离线页面只允许这一个 host。 */
    static final String ASSET_HOST = "appassets.androidplatform.net";

    /**
     * 在线网页应用的站点声明。配置真源是应用仓库的 {@code webapps.json}
     * （https://github.com/Qign/wanban-apps），宿主不再内置任何在线站点常量；
     * 离线内置的 22 号由 {@link #seedOffline()} 在类加载时放进同一张表。
     */
    public static final class Site {
        public final String id;
        public final String name;
        public final String icon;
        public final String desc;
        public final String url;
        /** 仅内置离线 H5 为 true；在线站点恒 false。 */
        public final boolean offline;
        /** true = 桌面 Chrome UA + 桌面视口策略；false = 移动 TV Chrome UA。 */
        public final boolean desktopUa;
        /** 声明式治理档位名，宿主只认内置实现（如 {@code media-unmute}）。 */
        public final List<String> governance;
        public final List<String> allowHosts;
        public final String profile;
        public final List<String> confirmKeys;
        public final String version;

        public Site(String id, String name, String icon, String desc, String url, boolean offline,
                    boolean desktopUa, List<String> governance, List<String> allowHosts,
                    String profile, List<String> confirmKeys, String version) {
            this.id = id;
            this.name = name;
            this.icon = icon;
            this.desc = desc;
            this.url = url;
            this.offline = offline;
            this.desktopUa = desktopUa;
            this.governance = governance == null
                    ? Collections.<String>emptyList() : Collections.unmodifiableList(governance);
            this.allowHosts = allowHosts == null
                    ? Collections.<String>emptyList() : Collections.unmodifiableList(allowHosts);
            this.profile = profile == null ? "" : profile;
            this.confirmKeys = confirmKeys == null
                    ? Collections.<String>emptyList() : Collections.unmodifiableList(confirmKeys);
            this.version = version == null ? "" : version;
        }
    }

    /** id → 站点声明。内置离线条目在类加载时放入，在线条目由 webapps.json 安装。 */
    private static final Map<String, Site> SITES = new LinkedHashMap<>();

    static {
        seedOffline();
    }

    /** 内置离线 H5（22 号）：页面在 APK assets 里，不走 webapps.json。 */
    private static void seedOffline() {
        SITES.put(RHYTHM_TV_ID, new Site(RHYTHM_TV_ID, "节奏接物", "节",
                "内置网页游戏 · 方向键+确认键 · 离线可玩", RHYTHM_TV_URL, true, false,
                Collections.<String>emptyList(), Collections.singletonList(ASSET_HOST),
                "dpad", Collections.singletonList("Enter"), "0.4.0.3"));
    }

    /** 安装/更新一条由 webapps.json 解析出的在线站点声明。 */
    public static void putSite(Site site) {
        if (site == null || site.id == null || site.id.isEmpty()) return;
        SITES.put(site.id, site);
    }

    /** 清掉所有在线站点，只留内置离线条目；单测/重新拉清单前用。 */
    public static void clearOnlineSites() {
        List<String> remove = new ArrayList<>();
        for (Site site : SITES.values()) if (!site.offline) remove.add(site.id);
        for (String id : remove) SITES.remove(id);
    }

    public static Site site(String gameId) {
        return gameId == null ? null : SITES.get(gameId);
    }

    public static List<Site> sites() {
        return new ArrayList<>(SITES.values());
    }


    public static final String KEY_SPACE = "Space";
    public static final String KEY_ENTER = "Enter";
    static final String KEY_UP = "ArrowUp";
    static final String KEY_LEFT = "ArrowLeft";
    static final String KEY_RIGHT = "ArrowRight";
    public static final String KEY_DOWN = "ArrowDown";

    private static final int C_SPACE = 32, C_ENTER = 13, C_UP = 38, C_LEFT = 37,
            C_RIGHT = 39, C_DOWN = 40;

    private WebGameModule() { }

    /**
     * 全部网页应用 id：在线站点按 webapps.json 声明顺序在前，内置离线条目排最后
     * （保持迁移前 {小恐龙, GamesOnTV, Surf, 快手, 节奏接物} 的顺序）。
     */
    public static String[] ids() {
        List<String> out = new ArrayList<>();
        for (Site site : SITES.values()) if (!site.offline) out.add(site.id);
        for (Site site : SITES.values()) if (site.offline) out.add(site.id);
        return out.toArray(new String[0]);
    }

    public static boolean isWeb(String gameId) {
        return gameId != null && SITES.containsKey(gameId);
    }

    /**
     * v0.4.0.3: 是否为<b>离线</b>内置网页游戏。
     *
     * <p>离线这一档要同时关掉三套"在线站点才需要"的能力：空壳探测（{@code probePage}，
     * 对 canvas 型页面必然误判）、站外域名拦截（页面根本不出网，白名单只剩虚拟域名）、
     * UA 伪装（不需要骗谁，用默认 UA 即可）。返回键的"先暂停后退出"也只对离线游戏生效。
     */
    public static boolean isOffline(String gameId) {
        Site site = site(gameId);
        return site != null && site.offline;
    }

    public static String url(String gameId) {
        Site site = site(gameId);
        return site == null ? null : site.url;
    }

    public static String title(String gameId) {
        Site site = site(gameId);
        return site == null ? "" : site.name;
    }

    /** 大厅卡片第二行：写清这款网页游戏吃哪些键，别让玩家自己猜。 */
    public static String cardText(String gameId) {
        Site site = site(gameId);
        return site == null ? "" : site.desc;
    }

    /**
     * 确认键按下时要注入的键序，来自内容声明 {@code input.web.confirmKeys}；
     * 声明缺失时退回站点自带的 confirmKeys，再缺省 Space。
     */
    public static String[] confirmKeys(String gameId) {
        tv.wanban.sdk.InputSpec spec = tv.wanban.sdk.InputSpec.of(gameId);
        tv.wanban.sdk.InputSpec.Web web = spec == null ? null : spec.web();
        if (web != null && !web.confirmKeys.isEmpty()) return web.confirmKeys.toArray(new String[0]);
        Site site = site(gameId);
        if (site != null && !site.confirmKeys.isEmpty()) return site.confirmKeys.toArray(new String[0]);
        return new String[]{KEY_SPACE};
    }

    /** 网页应用输入档位（{@code dpad} / {@code pointer}），同样来自 {@code input.web.profile} 声明。 */
    public static String webProfile(String gameId) {
        tv.wanban.sdk.InputSpec spec = tv.wanban.sdk.InputSpec.of(gameId);
        tv.wanban.sdk.InputSpec.Web web = spec == null ? null : spec.web();
        if (web != null && web.profile != null && !web.profile.isEmpty()) return web.profile;
        Site site = site(gameId);
        return site == null ? "" : site.profile;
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
    public static String confirmHint(String gameId) {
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

    /** 这款网页应用该用哪条 UA：配置 {@code source.ua=desktop} 走桌面 Chrome，其余移动 TV Chrome。 */
    public static String userAgentOf(String gameId) {
        return isDesktopUa(gameId) ? USER_AGENT_DESKTOP : USER_AGENT;
    }

    /** 是否桌面浏览器标识（决定用桌面 UA，并据此接管音量流）。 */
    public static boolean isDesktopUa(String gameId) {
        Site site = site(gameId);
        return site != null && site.desktopUa;
    }

    /** 是否声明了某个内置治理档位（目前唯一档位 {@code media-unmute}）。 */
    public static boolean hasGovernance(String gameId, String name) {
        Site site = site(gameId);
        return site != null && name != null && site.governance.contains(name);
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

    /** 这个 gameId 允许停留的宿主域（含子域），来自 webapps.json 的 {@code source.allowHosts}。 */
    private static List<String> hostsOf(String gameId) {
        Site site = site(gameId);
        return site == null ? Collections.<String>emptyList() : site.allowHosts;
    }

    /**
     * 落地 URL 的 host 是否属于这款应用的允许域。
     *
     * <p>按"等于或为子域"判断，{@code zh.gamesontv.online} 命中 {@code gamesontv.online}；
     * host 为空（about:blank、data: 等）一律放行，交给失败检测处理。
     */
    public static boolean allowsHost(String gameId, String host) {
        if (host == null || host.isEmpty()) return true;
        String h = host.toLowerCase(Locale.US);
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
    public static String coverAsset(String gameId) {
        return "";
    }

    /** 大厅卡片图标（{@code assets/} 内相对路径，512×512）。空串 = 不画图标。 */
    public static String iconAsset(String gameId) {
        return "";
    }

    /** @return true = 已经拉起内嵌 WebView；false = 调用方可以退到系统浏览器。 */
    public static boolean openEmbedded(Context context, String gameId) {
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
    public static boolean openExternal(Context context, String gameId) {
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
