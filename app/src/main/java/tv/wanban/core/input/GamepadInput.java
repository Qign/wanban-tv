package tv.wanban.core.input;

import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.util.EnumSet;
import tv.wanban.core.hall.ArcadeView;

/**
 * Android-standard controller input. It converts KeyEvent and MotionEvent into
 * Xbox-layout actions without depending on XInput or a controller vendor SDK.
 */
public final class GamepadInput {
    public enum Button {
        A, B, X, Y, LB, RB, LT, RT, L3, R3, START, SELECT,
        DPAD_UP, DPAD_DOWN, DPAD_LEFT, DPAD_RIGHT, DPAD_CENTER
    }

    private static final float DEFAULT_STICK_FLAT = 0.15f;
    private final EnumSet<Button> down = EnumSet.noneOf(Button.class);
    private float leftX, leftY, rightX, rightY, hatX, hatY;
    private float leftTrigger, rightTrigger;
    private boolean leftTriggerAxisSeen, rightTriggerAxisSeen;
    private int deviceId = Integer.MIN_VALUE;

    public boolean onKeyDown(KeyEvent event) {
        if (!isControllerKeyEvent(event)) return false;
        Button button = buttonForKeyCode(event.getKeyCode());
        if (button == null) return false;
        selectDevice(event.getDeviceId());
        // Key repeat events are consumed but never generate another press.
        if (event.getRepeatCount() == 0) down.add(button);
        return true;
    }

    public boolean onKeyUp(KeyEvent event) {
        if (!isControllerKeyEvent(event)) return false;
        if (event.getDeviceId() != deviceId) return false;
        Button button = buttonForKeyCode(event.getKeyCode());
        if (button == null) return false;
        // Releases always clear held state; repeatCount gates press actions.
        down.remove(button);
        return true;
    }

    public boolean onGenericMotionEvent(MotionEvent event) {
        // Touch events can also carry X/Y axes. Never inspect them as a stick.
        if (event.getAction() != MotionEvent.ACTION_MOVE ||
                (!event.isFromSource(InputDevice.SOURCE_JOYSTICK) &&
                 !event.isFromSource(InputDevice.SOURCE_GAMEPAD))) return false;

        InputDevice device = event.getDevice();
        if (device == null) return false;
        selectDevice(event.getDeviceId());
        boolean handled = false;
        InputDevice.MotionRange range;

        range = motionRange(device, MotionEvent.AXIS_X, event.getSource());
        if (range != null) { leftX = applyDeadZone(event.getAxisValue(MotionEvent.AXIS_X), range.getFlat()); handled = true; }
        range = motionRange(device, MotionEvent.AXIS_Y, event.getSource());
        if (range != null) { leftY = applyDeadZone(event.getAxisValue(MotionEvent.AXIS_Y), range.getFlat()); handled = true; }
        range = motionRange(device, MotionEvent.AXIS_Z, event.getSource());
        if (range != null) { rightX = applyDeadZone(event.getAxisValue(MotionEvent.AXIS_Z), range.getFlat()); handled = true; }
        range = motionRange(device, MotionEvent.AXIS_RZ, event.getSource());
        if (range != null) { rightY = applyDeadZone(event.getAxisValue(MotionEvent.AXIS_RZ), range.getFlat()); handled = true; }
        range = motionRange(device, MotionEvent.AXIS_HAT_X, event.getSource());
        if (range != null) { hatX = applyDeadZone(event.getAxisValue(MotionEvent.AXIS_HAT_X), range.getFlat()); handled = true; }
        range = motionRange(device, MotionEvent.AXIS_HAT_Y, event.getSource());
        if (range != null) { hatY = applyDeadZone(event.getAxisValue(MotionEvent.AXIS_HAT_Y), range.getFlat()); handled = true; }

        range = motionRange(device, MotionEvent.AXIS_LTRIGGER, event.getSource());
        if (range != null) {
            leftTrigger = clamp01(event.getAxisValue(MotionEvent.AXIS_LTRIGGER));
            leftTriggerAxisSeen = true;
            handled = true;
        }
        range = motionRange(device, MotionEvent.AXIS_RTRIGGER, event.getSource());
        if (range != null) {
            rightTrigger = clamp01(event.getAxisValue(MotionEvent.AXIS_RTRIGGER));
            rightTriggerAxisSeen = true;
            handled = true;
        }
        return handled;
    }

    public boolean isDown(Button button) {
        if (button == Button.LT) return leftTrigger() > .05f;
        if (button == Button.RT) return rightTrigger() > .05f;
        return down.contains(button);
    }

    float leftX() { return leftX; }
    float leftY() { return leftY; }
    public float rightX() { return rightX; }
    public float rightY() { return rightY; }
    public float leftTrigger() {
        if (leftTriggerAxisSeen) return leftTrigger;
        return down.contains(Button.LT) ? 1f : 0f;
    }
    float rightTrigger() {
        if (rightTriggerAxisSeen) return rightTrigger;
        return down.contains(Button.RT) ? 1f : 0f;
    }

    float dpadX() {
        if (down.contains(Button.DPAD_LEFT)) return -1f;
        if (down.contains(Button.DPAD_RIGHT)) return 1f;
        return hatX;
    }
    float dpadY() {
        if (down.contains(Button.DPAD_UP)) return -1f;
        if (down.contains(Button.DPAD_DOWN)) return 1f;
        return hatY;
    }
    public float movementX() { return stronger(leftX, dpadX()); }
    public float movementY() { return stronger(leftY, dpadY()); }

    public void reset() {
        down.clear();
        leftX = leftY = rightX = rightY = hatX = hatY = 0f;
        leftTrigger = rightTrigger = 0f;
        leftTriggerAxisSeen = rightTriggerAxisSeen = false;
        deviceId = Integer.MIN_VALUE;
    }

    /*
     * v0.3.0.1: 手机 H5 手柄的注入口。
     * 手机手柄不新建输入通道，只往同一套 GamepadInput 状态里写，
     * 于是 isDown()/movementX()/movementY() 以及 ArcadeView 现有的消费逻辑
     * 对"实体手柄"和"手机手柄"完全一视同仁。
     */
    public void setButton(Button button, boolean pressed) {
        if (button == null) return;
        if (pressed) down.add(button);
        else down.remove(button);
    }

    /** 左摇杆注入（-1f ~ 1f），写入的就是实体手柄同一个 leftX/leftY 字段。 */
    public void setLeftAxis(float x, float y) {
        leftX = clampStick(x);
        leftY = clampStick(y);
    }

    private static float clampStick(float value) { return Math.max(-1f, Math.min(1f, value)); }

    private void selectDevice(int id) {
        if (deviceId != id) { reset(); deviceId = id; }
    }

    public static boolean isControllerKeyEvent(KeyEvent event) {
        if (event.isFromSource(InputDevice.SOURCE_GAMEPAD) ||
                event.isFromSource(InputDevice.SOURCE_JOYSTICK)) return true;

        // Some controllers report D-pad buttons from SOURCE_DPAD. Require the
        // originating device to also advertise gamepad/joystick capability so
        // a TV remote's D-pad remains a remote input, not a gamepad event.
        if (!event.isFromSource(InputDevice.SOURCE_DPAD) || !isDpadKey(event.getKeyCode())) return false;
        InputDevice device = event.getDevice();
        return device != null && (device.supportsSource(InputDevice.SOURCE_GAMEPAD) ||
                device.supportsSource(InputDevice.SOURCE_JOYSTICK));
    }

    private static InputDevice.MotionRange motionRange(InputDevice device, int axis, int source) {
        if (device == null) return null;
        InputDevice.MotionRange range = device.getMotionRange(axis, source);
        if (range == null) range = device.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK);
        if (range == null) range = device.getMotionRange(axis, InputDevice.SOURCE_GAMEPAD);
        return range;
    }

    private static float applyDeadZone(float value, float flat) {
        float deadZone = Math.min(.95f, Math.max(flat, DEFAULT_STICK_FLAT));
        float abs = Math.abs(value);
        if (abs <= deadZone) return 0f;
        return Math.signum(value) * Math.min(1f, (abs - deadZone) / (1f - deadZone));
    }

    private static float stronger(float analog, float digital) {
        return Math.abs(digital) >= Math.abs(analog) ? digital : analog;
    }

    private static float clamp01(float value) { return Math.max(0f, Math.min(1f, value)); }

    private static boolean isDpadKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
                keyCode == KeyEvent.KEYCODE_DPAD_CENTER;
    }

    public static Button buttonForKeyCode(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BUTTON_A: return Button.A;
            case KeyEvent.KEYCODE_BUTTON_B: return Button.B;
            case KeyEvent.KEYCODE_BUTTON_X: return Button.X;
            case KeyEvent.KEYCODE_BUTTON_Y: return Button.Y;
            case KeyEvent.KEYCODE_BUTTON_L1: return Button.LB;
            case KeyEvent.KEYCODE_BUTTON_R1: return Button.RB;
            case KeyEvent.KEYCODE_BUTTON_L2: return Button.LT;
            case KeyEvent.KEYCODE_BUTTON_R2: return Button.RT;
            case KeyEvent.KEYCODE_BUTTON_THUMBL: return Button.L3;
            case KeyEvent.KEYCODE_BUTTON_THUMBR: return Button.R3;
            case KeyEvent.KEYCODE_BUTTON_START: return Button.START;
            case KeyEvent.KEYCODE_BUTTON_SELECT: return Button.SELECT;
            case KeyEvent.KEYCODE_DPAD_UP: return Button.DPAD_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return Button.DPAD_DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return Button.DPAD_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return Button.DPAD_RIGHT;
            case KeyEvent.KEYCODE_DPAD_CENTER: return Button.DPAD_CENTER;
            default: return null;
        }
    }
}
