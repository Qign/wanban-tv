package tv.wanban.arcade;

import android.app.Activity;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * v0.2.5.1: 网页恐龙的容器。
 * v0.2.5.3: 同一个容器装 4 款网页游戏，确认键序按 gameId 取自 {@link WebGameModule}。
 *
 * <p>整屏一个 WebView 加载对应站点，加载中显示提示，失败显示"按 OK 重试 / 返回键退出"。
 * 遥控器方向键与确认键不靠页面自己监听，而是由这里合成 KeyboardEvent 注入，
 * 因为遥控器在页面看来不是键盘，不注入就完全没反应。
 */
public class WebGameActivity extends Activity {
    static final String EXTRA_URL = "wanban.web.url";
    static final String EXTRA_GAME_ID = "wanban.web.game";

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
    private int gameId = WebGameModule.DINO_ID;
    private String url = WebGameModule.DINO_URL;
    private boolean failed;

    /** 当前这轮探测的序号：reload/新导航会 +1，旧回调据此自动作废。 */
    private int probeRound;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (getIntent() != null) {
            int extraGame = getIntent().getIntExtra(EXTRA_GAME_ID, WebGameModule.DINO_ID);
            if (WebGameModule.isWeb(extraGame)) gameId = extraGame;
            url = WebGameModule.url(gameId);
            String extra = getIntent().getStringExtra(EXTRA_URL);
            if (extra != null && !extra.isEmpty()) url = extra;
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        /* 通用 UA：默认 UA 带 "; wv" 内嵌标识，部分移动站会把它当成不支持的浏览器，
           直接回一段 JSON 接口数据（状态码 200、无正文），WebView 拿到的是能解析但没有
           可见内容的响应，表现就是一片黑。这里统一伪装成标准 Chrome 移动端。 */
        settings.setUserAgentString(WebGameModule.USER_AGENT);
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
            /* v0.3.0.11：主框架返回 JSON/无正文时的静默失败检测（详见 probePage）。 */
            @Override
            public void onPageFinished(WebView view, String pageUrl) {
                hideStatus();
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
                if (request.isRedirect()) return false;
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
        int extraGame = intent.getIntExtra(EXTRA_GAME_ID, gameId);
        String extra = intent.getStringExtra(EXTRA_URL);
        SingleInstanceGuard.closeWeb(gameId);
        if (WebGameModule.isWeb(extraGame)) gameId = extraGame;
        url = (extra != null && !extra.isEmpty()) ? extra : WebGameModule.url(gameId);
        SingleInstanceGuard.openWeb(gameId);
        reload();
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

    @Override
    public void onBackPressed() {
        finish();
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
