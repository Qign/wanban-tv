package tv.wanban.arcade;

import android.app.Activity;
import android.graphics.Color;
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
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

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

    private WebView web;
    private TextView status;
    private int gameId = WebGameModule.DINO_ID;
    private String url = WebGameModule.DINO_URL;
    private boolean failed;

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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        }
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String pageUrl) {
                hideStatus();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, android.webkit.WebResourceError error) {
                if (request != null && request.isForMainFrame()) showRetry();
            }

            @Override
            @SuppressWarnings("deprecation")
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                showRetry();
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
        web.loadUrl(url);
        web.requestFocus();
    }

    private void hideStatus() {
        failed = false;
        if (status != null) status.setVisibility(View.GONE);
    }

    private void showRetry() {
        failed = true;
        if (status == null) return;
        status.setVisibility(View.VISIBLE);
        status.setText("网页加载失败\n按 OK 重试，返回键回大厅\n" + url);
    }

    private void reload() {
        failed = false;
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
        super.onDestroy();
    }
}
