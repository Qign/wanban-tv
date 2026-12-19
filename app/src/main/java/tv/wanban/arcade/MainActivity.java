package tv.wanban.arcade;

import android.app.Activity;
import android.os.Bundle;
import android.hardware.input.InputManager;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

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
        inputManager = (InputManager) getSystemService(INPUT_SERVICE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        arcadeView = new ArcadeView(this);
        arcadeView.setFocusable(true);
        arcadeView.setFocusableInTouchMode(true);
        setContentView(arcadeView);
        // ⑤: 大厅确认框点「退出」时才真正结束 Activity。
        arcadeView.setExitHost(new Runnable() {
            @Override public void run() { finish(); }
        });
        arcadeView.requestFocus();
        immersive();
    }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) immersive();
        else if (arcadeView != null) arcadeView.pauseForBackground();
    }

    @Override protected void onResume() {
        super.onResume();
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

    @Override
    public void onBackPressed() {
        // ⑤: 大厅的返回键先弹「取消 / 退出」确认框，不再直接关闭应用。
        if (arcadeView != null && arcadeView.handleBack()) return;
        super.onBackPressed();
    }
}
