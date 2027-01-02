package tv.wanban.core.input;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.InputDevice;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Android inventory adapter for the host/FC settings. DEX AppPlayers remains session-owned. */
public final class PlayerDeviceRegistry {
    public static final int PHONE_ID=-0x0F00;
    private final SharedPreferences prefs;
    public final PlayerDeviceAssignments assignments;
    public PlayerDeviceRegistry(Context context) {
        prefs=context.getSharedPreferences("player_devices_v1",Context.MODE_PRIVATE);
        Map<String,String> saved=new LinkedHashMap<>();
        for(Map.Entry<String,?> e:prefs.getAll().entrySet())if(e.getValue() instanceof String)saved.put(e.getKey(),(String)e.getValue());
        assignments=new PlayerDeviceAssignments(saved);
    }
    private static boolean pad(InputDevice d){int s=d.getSources();return (s&InputDevice.SOURCE_GAMEPAD)==InputDevice.SOURCE_GAMEPAD||(s&InputDevice.SOURCE_JOYSTICK)==InputDevice.SOURCE_JOYSTICK;}
    private static boolean remote(InputDevice d){return !pad(d)&&d.getKeyboardType()!=InputDevice.KEYBOARD_TYPE_ALPHABETIC&&(d.getSources()&InputDevice.SOURCE_DPAD)==InputDevice.SOURCE_DPAD;}
    public void refresh(boolean phone,String phoneName,boolean virtual) {
        ArrayList<InputDevice> physical=new ArrayList<>();HashMap<String,Integer> counts=new HashMap<>();
        for(int id:InputDevice.getDeviceIds()) {
            InputDevice d=InputDevice.getDevice(id);if(d==null||d.isVirtual())continue;
            int s=d.getSources();
            if(!pad(d)&&!remote(d)&&(s&InputDevice.SOURCE_KEYBOARD)!=InputDevice.SOURCE_KEYBOARD&&(s&InputDevice.SOURCE_MOUSE)!=InputDevice.SOURCE_MOUSE)continue;
            physical.add(d);String key=d.getDescriptor();counts.put(key,(counts.containsKey(key)?counts.get(key):0)+1);
        }
        // Gamepads get the first free positions, then phone, then the hall remote.
        ArrayList<PlayerDeviceAssignments.Device> out=new ArrayList<>();
        for(InputDevice d:physical)if(pad(d))out.add(device(d,counts));
        if(phone)out.add(new PlayerDeviceAssignments.Device(PHONE_ID,"host:phone",phoneName==null||phoneName.isEmpty()?"手机手柄":phoneName,"手机手柄",true,true));
        if(virtual)out.add(new PlayerDeviceAssignments.Device(VirtualPadInput.VIRTUAL_DEVICE,"host:virtual","屏幕虚拟手柄","屏幕手柄",true,true));
        for(InputDevice d:physical)if(!pad(d))out.add(device(d,counts));
        assignments.refresh(out);
    }
    private static PlayerDeviceAssignments.Device device(InputDevice d,Map<String,Integer> counts) {
        String descriptor=d.getDescriptor();boolean stable=descriptor!=null&&!descriptor.isEmpty()&&(counts.containsKey(descriptor)?counts.get(descriptor):0)==1;
        String key=stable?"android:"+descriptor:"connection:"+d.getId();
        return new PlayerDeviceAssignments.Device(d.getId(),key,d.getName(),pad(d)?"实体手柄":remote(d)?"遥控器 · 可操作大厅":"键鼠 · 大厅控制",pad(d)||remote(d),stable);
    }
    public void save(){SharedPreferences.Editor edit=prefs.edit().clear();for(Map.Entry<String,String> e:assignments.saved().entrySet())edit.putString(e.getKey(),e.getValue());edit.apply();}
}
