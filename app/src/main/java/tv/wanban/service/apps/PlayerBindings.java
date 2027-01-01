package tv.wanban.service.apps;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;


import tv.wanban.sdk.AppPlayers;
import tv.wanban.sdk.AppController;

/** Main-thread, session-local bindings. No implicit joins or persistent device IDs. */
final class PlayerBindings implements AppPlayers {
    interface Devices { AppController[] get(); }
    interface Enabled { boolean getAsBoolean(); }
    private final Devices devices;
    private final Enabled enabled;
    private final Runnable changed;
    private final Map<Integer,Integer> bindings = new HashMap<>();
    PlayerBindings(Devices devices, Enabled enabled, Runnable changed) {
        this.devices=devices; this.enabled=enabled; this.changed=changed;
    }
    @Override public AppController[] controllers() {
        if (!enabled.getAsBoolean()) { bindings.clear(); return new AppController[0]; }
        AppController[] live=devices.get();
        Set<Integer> ids=new HashSet<>();
        for (AppController device:live) ids.add(device.deviceId);
        boolean removed=bindings.keySet().retainAll(ids);
        AppController[] result=new AppController[live.length];
        for(int i=0;i<live.length;i++) {
            AppController device=live[i];
            result[i]=new AppController(device.deviceId,device.name,device.source,
                    boundPlayer(device.deviceId));
        }
        if(removed) changed.run();
        return result;
    }
    @Override public boolean bind(int player,int deviceId) {
        if(player<1||player>4||!enabled.getAsBoolean())return false;
        boolean found=false;
        for(AppController device:controllers())if(device.deviceId==deviceId)found=true;
        if(!found)return false;
        // An occupied slot cannot silently steal another player's controller.
        for(Map.Entry<Integer,Integer> entry:bindings.entrySet())
            if(entry.getValue()==player&&entry.getKey()!=deviceId)return false;
        if(boundPlayer(deviceId)==player)return true;
        bindings.put(deviceId,player); changed.run(); return true;
    }
    @Override public void unbind(int player) {
        java.util.Iterator<Integer> values=bindings.values().iterator();
        while(values.hasNext())if(values.next()==player){values.remove();changed.run();return;}
    }
    @Override public int playerFor(int deviceId) {
        controllers(); return boundPlayer(deviceId);
    }
    private int boundPlayer(int deviceId) {
        Integer player=bindings.get(deviceId);return player==null?0:player;
    }
    void clear() { bindings.clear(); }
}
