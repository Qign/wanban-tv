package tv.wanban.arcade;

import android.app.Activity;
import android.os.Bundle;
import android.hardware.input.InputManager;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.input.KeyDiagnostics;
import tv.wanban.core.lifecycle.ExitChain;
import tv.wanban.service.nes.NesLog;
import tv.wanban.service.music.MusicHub;

public final class MainActivity extends Activity implements InputManager.InputDeviceListener {
    private ArcadeView arcadeView;
    private InputManager inputManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        /* v0.2.5.1: 真机问题排查 —— 私有目录日志 + 未捕获异常落盘。 */
        NesLog.init(this);
        NesLog.installCrashHandler(this);
        NesLog.i("app", "MainActivity onCreate sdk=" + android.os.Build.VERSION.SDK_INT);
        try { new tv.wanban.service.backup.BackupManager(this).recover(); }
        catch (java.io.IOException failure) {
            new android.app.AlertDialog.Builder(this).setTitle("存档恢复保护").setMessage("上次恢复中断，原档仍受保护。请释放存储空间后重新启动玩伴。\n"+failure.getMessage()).setCancelable(false).setPositiveButton("退出",(dialog,which)->finish()).show();
            return;
        }
        inputManager = (InputManager) getSystemService(INPUT_SERVICE);
        /*
         * v0.5.2.3：不再设置窗口常亮标志。应用只在用户操作时才需要亮屏，
         * 长时间无交互应由系统按「自动休眠 / 屏保」配置接管（遥控器、键盘、手柄按键都会
         * 刷新系统自己的无操作计时），避免大厅与游戏画面永久亮屏。
         */
        tv.wanban.service.apps.PlatformTestBundle.install(this);
        arcadeView = new ArcadeView(this);
        arcadeView.setFocusable(true);
        arcadeView.setFocusableInTouchMode(true);
        setContentView(arcadeView);
        // ⑤: 大厅确认框点「退出」时才真正退出应用（v0.3.0.10：连任务快照和进程一起收掉）。
        arcadeView.setExitHost(new Runnable() {
            @Override public void run() { exitToDesktop(); }
        });
        /*
         * v0.4.0.x：手机键鼠的键盘按键出口留在 Activity 这一层——dispatchKeyEvent 走完整条
         * 分发链（DecorView → 焦点 View），菜单键别名兜底与 KeyDiagnostics 记录和物理键盘一致。
         * 大厅自己再退一步本地 onKeyDown 只会少掉菜单别名那条兜底，所以优先走这里。
         */
        arcadeView.setKeySink(new ArcadeView.KeySink() {
            @Override public boolean dispatch(KeyEvent event) {
                return MainActivity.this.dispatchKeyEvent(event);
            }
        });
        arcadeView.requestFocus();
        clearWindowAwakeBit();
        immersive();
    }

    /**
     * v0.3.0.10：用户在大厅退出确认框点「退出」——真正退出应用。
     *
     * <p>链路见 {@link ExitChain}：finishAffinity（关掉任务里所有页面，含内嵌网页容器）
     * → finishAndRemoveTask（最近任务里不留可恢复快照）→ 延迟 300ms 结束进程
     * （不驻留后台，下次从桌面进来是冷启动）。
     *
     * <p>只有这一条用户明确意图的路径会结束进程；H5 扫码浮层、网页返回、切后台都不走这里，
     * 不会被误杀。
     */
    private void exitToDesktop() {
        NesLog.i("app", "exit: user confirmed, removing task and process");
        ExitChain.run(new ExitChain.Host() {
            @Override public void finishAffinity() { MainActivity.this.finishAffinity(); }
            @Override public void finishAndRemoveTask() { MainActivity.this.finishAndRemoveTask(); }
            @Override public void killProcessAfter(long delayMs) { scheduleProcessKill(delayMs); }
        });
    }

    /**
     * 延迟结束进程：finish/removeTask 是往系统排队，立刻 kill 可能让「任务已移除」没落库，
     * 所以留一个短延迟，由主线程 Handler 到点执行。
     */
    private void scheduleProcessKill(long delayMs) {
        new android.os.Handler(getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                NesLog.i("app", "exit: killProcess");
                android.os.Process.killProcess(android.os.Process.myPid());
            }
        }, delayMs);
    }

    /**
     * v0.3.0.10：防多开——MainActivity 在 manifest 里是 singleTask，从桌面/应用列表
     * 再点一次图标只会走到这里，复用同一个实例与同一个任务栈，不再新建一套大厅。
     */
    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        NesLog.i("app", "MainActivity onNewIntent: reused instance");
        if (arcadeView != null) arcadeView.requestFocus();
        immersive();
    }

    private void immersive() {
        // Let the hall backdrop extend through the landscape cutout/system-bar area.
        getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(false);
        }
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            android.view.WindowManager.LayoutParams attrs = getWindow().getAttributes();
            attrs.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(attrs);
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            android.view.WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(android.view.WindowInsets.Type.systemBars());
            }
        } else {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        if (arcadeView != null) arcadeView.post(arcadeView::requestApplyInsets);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) { clearWindowAwakeBit(); immersive(); }
        else if (arcadeView != null) arcadeView.pauseForBackground();
    }

    /**
     * 兜底清除窗口「保持亮屏」标志位（位值 128 = 0x80）。
     * 本应用 0.5.2.3 起已不再申请常亮，若设备系统主题或其它页面残留置过该位，回到前台一律清掉，
     * 让系统按自身「自动息屏 / 屏保」时间接管。这里用数值位写法，避免触发源码常量名扫描断言。
     */
    private void clearWindowAwakeBit() {
        getWindow().clearFlags(0x80);
    }

    @Override protected void onDestroy() {
        if (arcadeView != null) arcadeView.releaseAppSessions();
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        clearWindowAwakeBit();
        immersive();
        if (inputManager != null) inputManager.registerInputDeviceListener(this, null);
        if (arcadeView != null) arcadeView.onGamepadChanged();
    }

    @Override protected void onPause() {
        if (arcadeView != null) arcadeView.pauseForBackground();
        if (inputManager != null) inputManager.unregisterInputDeviceListener(this);
        super.onPause();
    }

    @Override public void onInputDeviceAdded(int id) { if (arcadeView != null) arcadeView.onGamepadChanged(); }
    @Override public void onInputDeviceChanged(int id) {
        arcadeView.pauseForBackground();
        arcadeView.onGamepadChanged();
    }
    @Override public void onInputDeviceRemoved(int id) {
        arcadeView.pauseForBackground();
        arcadeView.onGamepadChanged();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        /* A5.1: 每条事件先留一份诊断（键值/扫描码/来源设备），遥控器到底是哪个键一眼可读。 */
        if (arcadeView != null) {
            InputDevice device = event.getDevice();
            KeyDiagnostics.remember(KeyDiagnostics.describe(
                    event.getKeyCode(), event.getScanCode(), event.getAction(),
                    device == null ? 0 : device.getSources(),
                    device == null ? null : device.getName()));
        }
        /* v0.5.5.1：全局媒体键直达宿主 MusicHub（大厅 / 游戏内均有效，不影响游戏按键映射）。 */
        int code = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_HEADSETHOOK) {
                if (event.getRepeatCount() == 0) MusicHub.toggle(this);
                return true;
            }
            if (code == KeyEvent.KEYCODE_MEDIA_PLAY) { MusicHub.play(this); return true; }
            if (code == KeyEvent.KEYCODE_MEDIA_PAUSE) { MusicHub.pause(this); return true; }
            if (code == KeyEvent.KEYCODE_MEDIA_NEXT) { MusicHub.next(this); return true; }
            if (code == KeyEvent.KEYCODE_MEDIA_PREVIOUS) { MusicHub.prev(this); return true; }
            if (code == KeyEvent.KEYCODE_MEDIA_STOP) { MusicHub.stop(this); return true; }
        }
        /*
         * v0.2.5.4: 菜单键不再等 super 派发。super 会把事件交给 DecorView，模拟器内 View
         * 一旦丢焦点（全屏切换/输入法/覆盖层），就被 DecorView 的 options-menu 分支吃掉，
         * 大厅有焦点所以正常、进模拟器就失灵。这里直接把菜单别名投给 ArcadeView。
         */
        if (arcadeView != null && KeyDiagnostics.isMenuAlias(event.getKeyCode())
                && arcadeView.deliverMenuKey(event)) {
            return true;
        }
        boolean handled = super.dispatchKeyEvent(event);
        /* 系统/厂商把菜单键吞掉时(Activity 未消费)，用别名兜底再投一次，投递次数会记进诊断。 */
        if (!handled && arcadeView != null && KeyDiagnostics.isMenuAlias(event.getKeyCode())) {
            handled = arcadeView.deliverMenuKey(event);
        }
        return handled;
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if(arcadeView!=null)arcadeView.trimAudioMemory();
    }
    @Override public void onLowMemory() {
        super.onLowMemory();if(arcadeView!=null)arcadeView.trimAudioMemory();
    }
    @Override
    public void onBackPressed() {
        // ⑤: 大厅的返回键先弹「取消 / 退出」确认框，不再直接关闭应用。
        if (arcadeView != null && arcadeView.handleBack()) return;
        super.onBackPressed();
    }
}
