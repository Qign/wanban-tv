package tv.wanban.arcade;

import android.app.Activity;
import android.graphics.Color;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.webkit.WebViewAssetLoader;
import tv.wanban.core.lifecycle.SingleInstanceGuard;
import tv.wanban.service.web.WebGameModule;

/**
 * v0.2.5.1: 网页恐龙的容器。
 * v0.2.5.3: 同一个容器装 4 款网页游戏，确认键序按 gameId 取自 {@link WebGameModule}。
 * v0.4.0.2: 桌面网页（21 快手）额外做两件事——把布局视口锁到 1920 CSS 像素，避免 4K 电视
 *            上整页被放大；把页面播放器自己的 muted/volume 解开并盯住后续新建的视频元素，
 *            否则遥控器音量键调的是系统音量，页面照样没声。
 *
 * <p>整屏一个 WebView 加载对应站点，加载中显示提示，失败显示"按 OK 重试 / 返回键退出"。
 * 遥控器方向键与确认键不靠页面自己监听，而是由这里合成 KeyboardEvent 注入，
 * 因为遥控器在页面看来不是键盘，不注入就完全没反应。
 */
public class WebGameActivity extends Activity {
    public static final String EXTRA_URL = "wanban.web.url";
    public static final String EXTRA_GAME_ID = "wanban.web.game";

    private static final int K_LEFT = 37;
    private static final int K_UP = 38;
    private static final int K_RIGHT = 39;
    private static final int K_DOWN = 40;

    /** 首屏渲染完再等这么久才回读 DOM，给 SPA 的异步首屏留时间。 */
    private static final long PROBE_FIRST_DELAY_MS = 1200L;
    /** 最多探 3 轮（约 1.2s / 2.4s / 3.6s），够慢速盒子把首屏数据拉回来，又不至于让用户一直盯黑屏。 */
    private static final int PROBE_MAX_ROUND = 3;

    private WebView web;
    private TextView status;
    private String gameId = "";
    private String url = "";
    private boolean failed;

    /**
     * v0.4.0.3：离线页面的 assets 装载器。{@code null} 表示当前这款是在线站点，拦都不用拦。
     * 它把 {@code https://appassets.androidplatform.net/assets/…} 直接映射到 APK 内的
     * {@code assets/…}，页面不出网就能加载，且因为来源是 https，localStorage 不会被限制。
     */
    private WebViewAssetLoader assetLoader;

    /** v0.4.0.3：页面回传的暂停态（只有离线游戏会回传）。 */
    private volatile boolean pagePaused;
    /** JS 桥只装一次，避免 onPageFinished 被多次回调时重复 addJavascriptInterface。 */
    private boolean bridgeInstalled;
    /** 返回键正在等页面回读状态：挡住连按，避免"暂停"和"退出"两拍叠在一起。 */
    private boolean backPending;

    /** 当前这轮探测的序号：reload/新导航会 +1，旧回调据此自动作废。 */
    private int probeRound;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        /* v0.5.2.3：不设窗口常亮标志，网页应用与大厅一致，长时间无操作由系统自动休眠。 */
        if (getIntent() != null) {
            String extraGame = getIntent().getStringExtra(EXTRA_GAME_ID);
            if (WebGameModule.isWeb(extraGame)) gameId = extraGame;
            url = WebGameModule.url(gameId);
            String extra = getIntent().getStringExtra(EXTRA_URL);
            if (extra != null && !extra.isEmpty()) url = extra;
        }
        /* v0.4.0.2：必须等 gameId 定下来再设，且只对桌面 UA 的网页应用（当前仅 21 快手）设。 */
        if (!WebGameModule.isWeb(gameId) || url == null || url.isEmpty()) { finish(); return; }
        applyVolumeStream(gameId);
        /* v0.4.0.3：离线游戏的页面本体在 APK 里，装一个 assets 装载器把虚拟域名映射到 assets。
           在线站点不建装载器，shouldInterceptRequest 直接放行，行为与改动前一致。 */
        if (WebGameModule.isOffline(gameId)) {
            assetLoader = new WebViewAssetLoader.Builder()
                    .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                    .build();
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        applyUserAgent(settings, gameId);
        /* 站内"打开 App / 新窗口"一律留在当前 WebView，不允许弹系统浏览器或新窗口。 */
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        }
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture,
                                          android.os.Message resultMsg) {
                /* 目标 _blank 的链接不新开窗口（新窗口会是一个没有容器的白屏）。
                   直接返回 false = 本次开窗请求不处理，留在当前页面。 */
                return false;
            }
        });
        web.setWebViewClient(new WebViewClient() {
            /**
             * v0.4.0.3：离线页的唯一资源入口。虚拟域名的请求交给 {@link WebViewAssetLoader}
             * 从 assets 里读，返回 null 表示"不在我这"，WebView 继续走它自己的流程。
             *
             * <p>在线站点 assetLoader 为 null，本方法等于不存在，拦截逻辑与改动前完全一致。
             * 首屏 loadUrl 与页内导航都会经过这里，所以 assets 路径不需要额外的 file:// 权限。
             */
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (assetLoader == null || request == null) return null;
                Uri target = request.getUrl();
                if (target == null) return null;
                WebResourceResponse local = assetLoader.shouldInterceptRequest(target);
                if (local != null) return injectOfflineSound(local);

                return null;
            }

            /* v0.3.0.11：主框架返回 JSON/无正文时的静默失败检测（详见 probePage）。 */
            @Override
            public void onPageFinished(WebView view, String pageUrl) {
                hideStatus();
                /* v0.4.0.3：页面就绪后确认 JS 桥在位（正常在 loadUrl 前就装好了，这里兜一次）。 */
                installHostBridge(view);
                applyOfflineSound();
                /* v0.4.0.2: 首屏 DOM 就绪后立刻解静音（只有桌面网页会真的注入）。 */
                applyMediaGovernance(view);
                probeRound++;
                final int round = probeRound;
                view.postDelayed(() -> probePage(round), PROBE_FIRST_DELAY_MS);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, android.webkit.WebResourceError error) {
                if (request != null && request.isForMainFrame()) showRetry("网络错误，网页没打开");
            }

            @Override
            @SuppressWarnings("deprecation")
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                showRetry("网络错误，网页没打开");
            }

            /* 4xx/5xx 不会触发 onReceivedError，必须单独接，否则同样是"静默黑屏"。 */
            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
                if (request == null || !request.isForMainFrame() || response == null) return;
                int code = response.getStatusCode();
                if (code >= 400) showRetry("服务器返回 " + code);
            }

            /* v0.3.0.11：跳转治理。站外域名、App scheme 全部拦下并拉回，防止跳飞后卡白屏。 */
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request == null) return false;
                /* 服务器 302 不算用户点击，放行，否则入口重定向会被拦成刷新死循环。 */
                if (android.os.Build.VERSION.SDK_INT >= 24 && request.isRedirect()) return false;
                Uri target = request.getUrl();
                return handleNavigation(target == null ? null : target.toString());
            }

            @Override
            @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView view, String target) {
                return handleNavigation(target);
            }
        });
        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        status.setGravity(Gravity.CENTER);
        status.setText("正在加载" + WebGameModule.title(gameId) + "…");
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusParams.gravity = Gravity.CENTER;
        root.addView(status, statusParams);

        setContentView(root);
        /* v0.3.0.10：登记"这个网页应用已经开着"，大厅重复点同一张卡片时不再叠容器。 */
        SingleInstanceGuard.openWeb(gameId);
        /* v0.4.0.3：桥必须在 loadUrl 之前装好，页面脚本一跑起来就能用它回传暂停态。 */
        installHostBridge(web);
        web.loadUrl(url);
        web.requestFocus();
    }

    /**
     * v0.3.0.10：singleTask 复用入口——从大厅再次进入同一个容器时不会再 onCreate，
     * 只走这里。把 gameId/url 换成新的，复用同一个 WebView 重新加载，不新建窗口。
     */
    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent == null) return;
        String extraGame = intent.getStringExtra(EXTRA_GAME_ID);
        if (extraGame == null || extraGame.isEmpty()) extraGame = gameId;
        String extra = intent.getStringExtra(EXTRA_URL);
        SingleInstanceGuard.closeWeb(gameId);
        if (WebGameModule.isWeb(extraGame)) gameId = extraGame;
        url = (extra != null && !extra.isEmpty()) ? extra : WebGameModule.url(gameId);
        /* v0.4.0.1: 复用容器换了网页应用，UA 与视口策略要跟着换（21 快手走桌面 UA）。 */
        if (web != null) applyUserAgent(web.getSettings(), gameId);
        /* v0.4.0.2: 复用容器换了网页应用，音量流与页面内治理也要按新的 gameId 重算。 */
        if (!WebGameModule.isWeb(gameId) || url == null || url.isEmpty()) { finish(); return; }
        applyVolumeStream(gameId);
        /* v0.4.0.3: 复用时可能从在线站点切到离线游戏（或反之），装载器与 JS 桥跟着重算；
           暂停态一律清零，上一次页面留下的状态不能算到这一款头上。 */
        if (WebGameModule.isOffline(gameId)) {
            if (assetLoader == null) {
                assetLoader = new WebViewAssetLoader.Builder()
                        .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                        .build();
            }
            installHostBridge(web);
        } else {
            assetLoader = null;
        }
        pagePaused = false;
        backPending = false;
        SingleInstanceGuard.openWeb(gameId);
        reload();
    }

    /**
     * v0.4.0.1：UA 与视口策略按 gameId 取，不再全局一套。
     *
     * <p>默认仍伪装成标准 Chrome 移动端：WebView 自带 UA 带 {@code ; wv} 内嵌标识，
     * 部分移动站会把它当成不支持的浏览器，直接回一段 JSON 接口数据（状态码 200、无正文），
     * 页面因此一片黑。
     *
     * <p>21 快手改为桌面 Chrome UA，站点才按 PC 版排版返回 {@code /new-reco} 推荐流。
     * 横屏全屏由 manifest 的 landscape + 全屏主题保证，与 UA 无关。
     *
     * <p>v0.4.0.2 回退：曾试过在桌面 UA 下打开宽视口 + 总览模式，再由注入脚本把布局视口
     * 钉成 {@code width=1920}，实测在电视上画面只显示左侧一小块。现在恢复成改动前的取值：
     * 桌面 UA 下宽视口与总览模式都关掉，容器完全不干预页面缩放，视口完全由站点自己的
     * {@code viewport meta} 决定；其余网页应用维持原来的宽视口 + 总览模式。
     */
    private static void applyUserAgent(WebSettings settings, String gameId) {
        if (settings == null) return;
        settings.setUserAgentString(WebGameModule.userAgentOf(gameId));
        if (WebGameModule.isDesktopUa(gameId)) {
            /* 桌面站自己声明 viewport，容器不再缩放页面，避免又被放大/裁切。 */
            settings.setUseWideViewPort(false);
            settings.setLoadWithOverviewMode(false);
        } else {
            /* 宽视口 = 尊重页面自己的 viewport meta；总览模式 = 页面比屏幕宽时整体缩小到屏幕内。 */
            settings.setUseWideViewPort(true);
            settings.setLoadWithOverviewMode(true);
        }
    }

    /**
     * v0.4.0.2：把遥控器音量键固定到媒体流，<b>只对桌面 UA 的网页应用生效</b>。
     *
     * <p>21 快手除了页面自己 {@code muted} 之外还有一层坑：电视上音量键经常调的是铃声/
     * 通话流，调到最大页面也没声，钉到 {@link AudioManager#STREAM_MUSIC} 才会真的调播放音量。
     * 该设置作用于当前 Activity，这里按 gameId 判定——{@link WebGameModule#isDesktopUa(String)}
     * 为真（目前只有 21 快手）才改，其余网页应用显式恢复系统默认流向，行为与以前一致。
     */
    private void applyVolumeStream(String id) {
        if (WebGameModule.isDesktopUa(id)) {
            setVolumeControlStream(AudioManager.STREAM_MUSIC);
        } else {
            setVolumeControlStream(AudioManager.USE_DEFAULT_STREAM_TYPE);
        }
    }

    /**
     * v0.4.0.2：桌面网页的页面内媒体治理（解静音，不接管视口）。
     *
     * <p>只有 {@link WebGameModule#isDesktopUa(String)} 为真的网页应用才会注入，
     * 其余三款网页应用一行脚本都不加，行为与之前完全一致。
     *
     * <p>脚本自身是收敛的：静音治理只给每个 video/audio 元素挂 observer 看它自己的
     * {@code childList} 与 {@code muted/volume/src} 属性，不在 document 上监听、不改 DOM 结构，
     * 因此不会自触发；也不再改写 {@code meta[name=viewport]}。
     */
    private void applyMediaGovernance(WebView view) {
        if (view == null || !WebGameModule.hasGovernance(gameId, "media-unmute")) return;
        try {
            view.evaluateJavascript(mediaGovernanceJs(), null);
        } catch (Exception ignored) {
            // 页面还没建好 DOM 时注不进去，下次 onPageFinished 会重来
        }
    }

    /**
     * v0.4.0.2：生成注入页面的媒体治理脚本。
     *
     * <p>脚本正文在 {@link WebGameModule#mediaGovernanceJs()}：那一层是纯 Java，单测能直接读生成的脚本文本逐句断言，这里只留转发入口。
     */
    static String mediaGovernanceJs() {
        return WebGameModule.mediaGovernanceJs();
    }

    private void hideStatus() {
        failed = false;
        if (status != null) status.setVisibility(View.GONE);
    }

    private void showRetry() {
        showRetry("网页加载失败");
    }

    private void showRetry(String reason) {
        failed = true;
        if (status == null) return;
        status.setVisibility(View.VISIBLE);
        status.setText(reason + "\n按 OK 重试，返回键回大厅\n" + url);
    }

    /**
     * v0.3.0.11：静默失败检测。
     *
     * <p>部分站点对不认识的 UA 会回 200 + application/json，WebView 既没有 onReceivedError
     * 也没有正文，只剩黑底，用户看不出是"失败"。加载完一屏后回读 DOM：
     * 正文首字符是 '{' / 可见文字太少 / 元素节点不足，都判定为没拿到真页面，走重试界面。
     * 最多探 {@link #PROBE_MAX_ROUND} 轮，给 SPA 异步渲染留时间；reload 后 probeRound 变化，
     * 旧回调自动作废，不会出现"重试后被上一次探测踢回失败页"。
     */
    private void probePage(final int round) {
        if (web == null || failed || round != probeRound) return;
        /* v0.4.0.3：离线游戏不探。它是自家 assets 里的整页 HTML，没有"接口 JSON"这回事；
           而画面几乎全画在 canvas 上，DOM 里只有几个 HUD 节点、可见文字不到 24 个字，
           按下面的阈值必然被判成空壳，反倒把正常页面顶进重试界面。 */
        if (WebGameModule.isOffline(gameId)) return;
        String js = "(function(){try{"
                + "var b=document.body;"
                + "var t=b?(b.innerText||b.textContent||''):'';"
                + "var n=b?b.getElementsByTagName('*').length:0;"
                + "var html=document.documentElement?(document.documentElement.outerHTML||''):'';"
                + "var json=(html.replace(/^\\s+/,'').charAt(0)==='{');"
                + "return t.replace(/[\\s,]/g,'').length+','+n+','+(json?1:0);"
                + "}catch(e){return '0,0,1';}})()";
        try {
            web.evaluateJavascript(js, value -> {
                if (web == null || failed || round != probeRound) return;
                String raw = value == null ? "" : value.replace("\"", "").trim();
                String[] parts = raw.split(",");
                int textLen = parts.length > 0 ? parseInt(parts[0], 0) : 0;
                int nodes = parts.length > 1 ? parseInt(parts[1], 0) : 0;
                boolean json = parts.length > 2 && "1".equals(parts[2]);
                /* 判定阈值放得很低，只为抓"整页空壳"，正常站点的可见文字远大于 24 个字符。 */
                if (json || nodes < 8 || textLen < 24) {
                    if (round < PROBE_MAX_ROUND) {
                        probeRound++;
                        final int next = probeRound;
                        web.postDelayed(() -> probePage(next), PROBE_FIRST_DELAY_MS);
                        return;
                    }
                    showRetry(json ? "站点返回的是接口数据，没有页面内容" : "页面没有加载出内容");
                    return;
                }
                hideStatus();
            });
        } catch (Exception ignored) {
            // 探测失败不打扰用户，交给页面自己呈现
        }
    }

    private static int parseInt(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (Exception bad) {
            return fallback;
        }
    }

    /**
     * v0.3.0.11：跳转治理。
     *
     * @return true = 容器接管了这次导航（已拦下并拉回），WebView 不要继续走。
     */
    private boolean handleNavigation(String target) {
        if (target == null || target.isEmpty()) return false;
        /* intent://、market:// 这类 App scheme，WebView 自己处理会落到"找不到应用"或空白页，必须先拦。 */
        if (WebGameModule.isAppScheme(target)) {
            bounce("要跳转到手机 App，已拦下");
            return true;
        }
        Uri uri = Uri.parse(target);
        String scheme = uri.getScheme();
        if (scheme == null) return false;
        String lower = scheme.toLowerCase(java.util.Locale.US);
        if (!"http".equals(lower) && !"https".equals(lower)) {
            bounce("已拦下外部跳转（" + scheme + "）");
            return true;
        }
        /* 只允许当前网页应用自己的域名集合；站外域名拦下并退回，防止越跳越远后卡死在白页。 */
        if (!WebGameModule.allowsHost(gameId, uri.getHost())) {
            bounce("已拦下站外跳转，回到" + WebGameModule.title(gameId));
            return true;
        }
        return false;
    }

    /** 拦下导航后的统一出口：能后退就退回上一页，退不回去就重新加载本应用入口。 */
    private void bounce(String reason) {
        Toast.makeText(this, reason, Toast.LENGTH_SHORT).show();
        if (web == null) return;
        if (web.canGoBack()) {
            web.goBack();
        } else {
            web.loadUrl(url);
        }
    }

    private void reload() {
        failed = false;
        probeRound++;
        if (status != null) {
            status.setVisibility(View.VISIBLE);
            status.setText("正在加载" + WebGameModule.title(gameId) + "…");
        }
        if (web != null) web.loadUrl(url);
    }

    /** 把遥控器/手柄按键翻译成页面能听懂的 KeyboardEvent。 */
    private void sendKey(String key, int keyCode, boolean down) {
        if (web == null) return;
        String type = down ? "keydown" : "keyup";
        String js = "(function(){var c=" + keyCode + ";var k='" + key + "';"
                + "var e=new KeyboardEvent('" + type + "',{key:k,code:k,keyCode:c,which:c,"
                + "bubbles:true,cancelable:true});"
                + "var t=document.activeElement||document.body;"
                + "if(t){t.dispatchEvent(e);}"
                + "document.dispatchEvent(e);window.dispatchEvent(e);"
                + "})()";
        try {
            web.evaluateJavascript(js, null);
        } catch (Exception ignored) {
            // 页面没就绪时忽略，下一帧按键还会再注入
        }
    }

    /** 确认键：按当前网页游戏的键序注入，按下后 120ms 自动松开，短按短跳长按够用。 */
    private void sendConfirm(boolean down) {
        final String[] keys = WebGameModule.confirmKeys(gameId);
        for (String key : keys) sendKey(key, WebGameModule.keyCode(key), down);
        if (down && web != null) {
            web.postDelayed(() -> {
                for (String key : keys) sendKey(key, WebGameModule.keyCode(key), false);
            }, 120);
        }
    }

    private boolean mapKey(int keyCode, boolean down) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                sendKey("ArrowLeft", K_LEFT, down);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                sendKey("ArrowRight", K_RIGHT, down);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                sendKey("ArrowUp", K_UP, down);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                sendKey("ArrowDown", K_DOWN, down);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_BUTTON_START:
                // 确认键：键序按游戏取自 WebGameModule，按下注入 keydown，120ms 后自动 keyup。
                sendConfirm(down);
                return true;
            case KeyEvent.KEYCODE_BUTTON_B:
                sendKey("ArrowDown", K_DOWN, down);
                return true;
            default:
                return false;
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) return super.onKeyDown(keyCode, event);
        if (failed && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)) {
            reload();
            return true;
        }
        if (mapKey(keyCode, true)) return true;
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) return super.onKeyUp(keyCode, event);
        if (mapKey(keyCode, false)) return true;
        return super.onKeyUp(keyCode, event);
    }

    /**
     * v0.4.0.3：给离线页装 JS 桥。
     *
     * <p>只对离线游戏注入：在线站点是第三方页面，没有任何理由让它们碰到宿主对象，
     * 少一次暴露就少一个攻击面。桥对象里的方法跑在 WebView 的 JS 线程上，
     * 只做"记状态"这一件事，不碰 UI。
     */
    private void installHostBridge(WebView view) {
        if (view == null || bridgeInstalled || !WebGameModule.isOffline(gameId)) return;
        try {
            view.addJavascriptInterface(new HostBridge(), "WanbanHost");
            bridgeInstalled = true;
        } catch (Exception ignored) {
            // 装不上也不致命：返回键会退回"直接退出"的老行为
        }
    }

    private boolean offlineSoundEnabled() {
        return tv.wanban.core.settings.AppSounds.enabled(getSharedPreferences("wanban_local",MODE_PRIVATE),2);
    }
    private void applyOfflineSound() {
        if(web!=null&&WebGameModule.isOffline(gameId))web.evaluateJavascript("window.__wanbanSetGameSound&&window.__wanbanSetGameSound("+offlineSoundEnabled()+")",null);
    }
    private WebResourceResponse injectOfflineSound(WebResourceResponse response) {
        if(!"text/html".equalsIgnoreCase(response.getMimeType()))return response;
        try(java.io.InputStream input=response.getData();java.io.InputStream source=getAssets().open("www/host-game-audio.js")) {
            java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();byte[] block=new byte[8192];int got;
            while((got=input.read(block))!=-1)bytes.write(block,0,got);
            String html=new String(bytes.toByteArray(),java.nio.charset.StandardCharsets.UTF_8);bytes.reset();
            while((got=source.read(block))!=-1)bytes.write(block,0,got);
            String js=new String(bytes.toByteArray(),java.nio.charset.StandardCharsets.UTF_8).replace("__ENABLED__",String.valueOf(offlineSoundEnabled()));
            String script="<script>"+js+"</script>";
            java.util.regex.Matcher head=java.util.regex.Pattern.compile("<head[^>]*>",java.util.regex.Pattern.CASE_INSENSITIVE).matcher(html);
            html=head.find()?html.substring(0,head.end())+script+html.substring(head.end()):script+html;
            response.setData(new java.io.ByteArrayInputStream(html.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            return response;
        }catch(java.io.IOException error){return new WebResourceResponse("text/plain","UTF-8",new java.io.ByteArrayInputStream("H5 audio initialization failed".getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
    }
    /** Offline game bridge. */
    private final class HostBridge {
        @JavascriptInterface public boolean isSoundEnabled(){return offlineSoundEnabled();}
        @JavascriptInterface
        public void onPauseStateChanged(boolean paused) {
            pagePaused = paused;
        }
    }

    /**
     * v0.4.0.3：返回键。
     *
     * <p>三档语义：在线网页应用 / 加载中 / 失败态 —— 维持老行为，直接回大厅；
     * 离线游戏正在玩 —— 第一次返回只暂停，不退出；已暂停、标题页、结算页 —— 返回即回大厅。
     *
     * <p>"是否已暂停"取自 JS 桥缓存 {@link #pagePaused}：页面每次状态变化都会同步推送，
     * 所以这一拍是同步读，没有异步取值问题。
     * 只有"这一局到底在不在玩"才需要问页面——标题页和结算页按返回直接退出更符合直觉，
     * 不能让用户被按进一个没有进程可跑的暂停态；这一问走 {@code evaluateJavascript}，
     * 用 {@link #backPending} 挡连按。
     */
    @Override
    public void onBackPressed() {
        if (!WebGameModule.isOffline(gameId) || web == null || failed) {
            finish();
            return;
        }
        /* 已暂停：再返回就是回大厅。桥没回传时落到下面的状态查询，行为一致。 */
        if (pagePaused) {
            finish();
            return;
        }
        if (backPending) return;
        backPending = true;
        try {
            /* __state：0 READY / 1 PLAYING / 2 PAUSED / 3 GAMEOVER，与页面 STATE 一一对应。 */
            web.evaluateJavascript(
                    "(function(){try{return String(window.__state===undefined?1:window.__state);}"
                            + "catch(e){return '1';}})()",
                    value -> {
                        backPending = false;
                        if (isFinishing() || web == null) return;
                        String raw = value == null ? "" : value.replace("\"", "").trim();
                        int pageState = parseInt(raw, 1);
                        if (pageState == 2) {
                            /* 页面已暂停、桥缓存还没跟上：按"第二次返回"处理。 */
                            finish();
                            return;
                        }
                        if (pageState == 1) {
                            /* 正在玩：走页面自己的受控入口切暂停，不伪造按键事件。 */
                            web.evaluateJavascript("window.__setPaused && window.__setPaused(true)", null);
                            return;
                        }
                        /* 标题页 / 结算页 / 读不到状态：没有可暂停的进程，直接回大厅。 */
                        finish();
                    });
        } catch (Exception error) {
            backPending = false;
            finish();
        }
    }

    @Override
    protected void onPause() {
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
        applyOfflineSound();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            try {
                web.loadUrl("about:blank");
                web.stopLoading();
                web.setWebViewClient(null);
                web.destroy();
            } catch (Exception ignored) {
                // 销毁失败不阻塞退出
            }
            web = null;
        }
        /* v0.3.0.10：容器关掉就注销登记，否则之后再点这张卡片会一直以为"已经开着"。 */
        SingleInstanceGuard.closeWeb(gameId);
        super.onDestroy();
    }
}
