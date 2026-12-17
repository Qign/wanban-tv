package tv.wanban.arcade;

import android.app.Activity;
import android.os.Bundle;
import android.hardware.input.InputManager;
import android.view.View;
import android.view.WindowManager;

public final class MainActivity extends Activity implements InputManager.InputDeviceListener {
    private ArcadeView arcadeView;
    private InputManager inputManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        inputManager = (InputManager) getSystemService(INPUT_SERVICE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        arcadeView = new ArcadeView(this);
        arcadeView.setFocusable(true);
        arcadeView.setFocusableInTouchMode(true);
        setContentView(arcadeView);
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
    }

    @Override protected void onPause() {
        if (arcadeView != null) arcadeView.pauseForBackground();
        if (inputManager != null) inputManager.unregisterInputDeviceListener(this);
        super.onPause();
    }

    @Override public void onInputDeviceAdded(int id) { }
    @Override public void onInputDeviceChanged(int id) { arcadeView.pauseForBackground(); }
    @Override public void onInputDeviceRemoved(int id) { arcadeView.pauseForBackground(); }

    @Override
    public void onBackPressed() {
        if (arcadeView != null && arcadeView.handleBack()) return;
        super.onBackPressed();
    }
}
