package tv.wanban.service.apps;
import android.app.ActivityManager;
import android.content.Context;
import android.util.DisplayMetrics;
import android.view.InputDevice;
import android.view.WindowManager;
import java.util.ArrayList;
import tv.wanban.sdk.AppController;
import tv.wanban.sdk.DeviceInfo;

/** Read-only platform inventory; no host Context escapes into the public SDK. */
final class AppDevices {
    private final Context context;
    boolean phonePad, virtualPad;
    AppDevices(Context context) { this.context=context; }
    static String source(InputDevice device) {
        if(device==null)return "remote";
        int s=device.getSources();
        if((s&InputDevice.SOURCE_GAMEPAD)==InputDevice.SOURCE_GAMEPAD
                ||(s&InputDevice.SOURCE_JOYSTICK)==InputDevice.SOURCE_JOYSTICK)return "gamepad";
        if(device.getKeyboardType()==InputDevice.KEYBOARD_TYPE_ALPHABETIC)return "keyboard";
        return "remote";
    }
    AppController[] controllers() {
        ArrayList<AppController> result=new ArrayList<>();
        for(int id:InputDevice.getDeviceIds()) {
            InputDevice device=InputDevice.getDevice(id);
            if(device==null||device.isVirtual())continue;
            int s=device.getSources();
            if((s&InputDevice.SOURCE_GAMEPAD)!=InputDevice.SOURCE_GAMEPAD
                    &&(s&InputDevice.SOURCE_JOYSTICK)!=InputDevice.SOURCE_JOYSTICK
                    &&(s&InputDevice.SOURCE_DPAD)!=InputDevice.SOURCE_DPAD
                    &&(s&InputDevice.SOURCE_KEYBOARD)!=InputDevice.SOURCE_KEYBOARD)continue;
            result.add(new AppController(id,device.getName(),source(device),0));
        }
        if(phonePad)result.add(new AppController(AppController.PHONE_PAD,"手机手柄","phone-pad",0));
        if(virtualPad)result.add(new AppController(AppController.VIRTUAL_PAD,"屏幕虚拟手柄","virtual-pad",0));
        return result.toArray(new AppController[0]);
    }
    @SuppressWarnings("deprecation")
    DeviceInfo snapshot(AppController[] controllers) {
        DisplayMetrics metrics=context.getResources().getDisplayMetrics();
        int w=metrics.widthPixels,h=metrics.heightPixels; float hz=0;
        WindowManager window=(WindowManager)context.getSystemService(Context.WINDOW_SERVICE);
        if(window!=null) {
            DisplayMetrics real=new DisplayMetrics();
            window.getDefaultDisplay().getRealMetrics(real); w=real.widthPixels; h=real.heightPixels;
            hz=window.getDefaultDisplay().getRefreshRate();
        }
        ActivityManager activity=(ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo memory=new ActivityManager.MemoryInfo();
        if(activity!=null)activity.getMemoryInfo(memory);
        return new DeviceInfo(w,h,metrics.density,hz,Runtime.getRuntime().availableProcessors(),
                activity==null?0:activity.getMemoryClass(),memory.totalMem,memory.availMem,
                activity!=null&&activity.isLowRamDevice(),controllers);
    }
}
