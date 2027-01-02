package tv.wanban.core.input;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Host assignments. Android connection ids are never persisted. UI-thread owned. */
public final class PlayerDeviceAssignments {
    public static final class Device {
        public final int id;
        public final String key, name, kind;
        public final boolean playable, persistent;
        public Device(int id,String key,String name,String kind,boolean playable,boolean persistent) {
            this.id=id;this.key=key;this.name=name;this.kind=kind;this.playable=playable;this.persistent=persistent;
        }
    }
    private final LinkedHashMap<String,Integer> remembered=new LinkedHashMap<>();
    private final LinkedHashMap<String,String> names=new LinkedHashMap<>();
    private final LinkedHashMap<String,Integer> slots=new LinkedHashMap<>();
    private final LinkedHashMap<String,Integer> gameSlots=new LinkedHashMap<>();
    private final ArrayList<Device> online=new ArrayList<>();
    private final java.util.HashSet<String> resetOnReconnect=new java.util.HashSet<>();
    private boolean playing;

    public PlayerDeviceAssignments(Map<String,String> saved) {
        for(Map.Entry<String,String> e:saved.entrySet()) {
            if(e.getKey().startsWith("name:"))names.put(e.getKey().substring(5),e.getValue());
            if(e.getKey().startsWith("slot:"))try {
                int p=Integer.parseInt(e.getValue());
                if(p>=0&&p<=4)remembered.put(e.getKey().substring(5),p);
            } catch(NumberFormatException ignored) {}
        }
        // Corrupt/old duplicate preferences cannot produce two devices on one port.
        for(Map.Entry<String,Integer> e:remembered.entrySet())
            if(e.getValue()>0&&!slots.containsValue(e.getValue()))slots.put(e.getKey(),e.getValue());
    }
    public Map<String,String> saved() {
        LinkedHashMap<String,String> out=new LinkedHashMap<>();
        for(Map.Entry<String,Integer> e:remembered.entrySet()) {
            out.put("slot:"+e.getKey(),String.valueOf(e.getValue()));
            if(names.containsKey(e.getKey()))out.put("name:"+e.getKey(),names.get(e.getKey()));
        }
        return out;
    }
    public void refresh(List<Device> devices) {
        java.util.HashSet<String> arriving=new java.util.HashSet<>();for(Device d:devices)arriving.add(d.key);
        java.util.HashSet<String> previous=new java.util.HashSet<>();for(Device d:online)previous.add(d.key);
        boolean inventoryChanged=!previous.equals(arriving);
        java.util.Iterator<String> reset=resetOnReconnect.iterator();
        while(reset.hasNext()){String key=reset.next();if(!arriving.contains(key)){slots.remove(key);reset.remove();}}
        java.util.Iterator<String> stale=slots.keySet().iterator();
        while(stale.hasNext()){String key=stale.next();if(key.startsWith("connection:")&&!arriving.contains(key))stale.remove();}
        // Inventory is ordered gamepad / phone / remote. Recompute only automatic online
        // positions in the hall; offline reservations and manual positions retain priority.
        if(!playing&&inventoryChanged)for(Device d:devices)if(!remembered.containsKey(d.key)&&!resetOnReconnect.contains(d.key))slots.remove(d.key);
        online.clear();online.addAll(devices);
        // A reconnecting remembered device wins over automatic devices even when
        // it was explicitly disconnected and its active reservation was released.
        for(Device d:online)if(d.playable&&remembered.containsKey(d.key)&&!slots.containsKey(d.key)){
            int p=remembered.get(d.key);if(p>0&&!slots.containsValue(p))slots.put(d.key,p);
        }
        for(Device d:online) {
            names.put(d.key,d.name);
            if(!d.playable||slots.containsKey(d.key))continue;
            if(remembered.containsKey(d.key)) {
                int p=remembered.get(d.key);
                if(p>0&&!slots.containsValue(p))slots.put(d.key,p);
                continue;
            }
            for(int p=1;p<=4;p++)if(!slots.containsValue(p)){slots.put(d.key,p);break;}
        }
        if(playing)for(Device d:online)if(!gameSlots.containsKey(d.key)) {
            int p=basePlayer(d.key);
            if(p>0&&!gameSlots.containsValue(p))gameSlots.put(d.key,p);
        }
    }
    public List<Device> devices(){return Collections.unmodifiableList(new ArrayList<>(online));}
    public Device device(int id){for(Device d:online)if(d.id==id)return d;return null;}
    private Device online(String key){for(Device d:online)if(d.key.equals(key))return d;return null;}
    private int basePlayer(String key){Integer p=slots.get(key);return p==null?0:p;}
    public int playerFor(int id) {
        Device d=device(id);if(d==null||!d.playable)return 0;
        if(playing){Integer p=gameSlots.get(d.key);return p==null?0:p;}
        if(temporaryP1(d))return 1;
        return basePlayer(d.key);
    }
    public boolean temporaryP1(Device d) {
        if(playing)return (gameSlots.containsKey(d.key)?gameSlots.get(d.key):0)==1&&basePlayer(d.key)!=1;
        if(!d.playable||basePlayer(d.key)==0)return false;
        int count=0;for(Device v:online)if(v.playable&&basePlayer(v.key)>0)count++;
        return count==1&&basePlayer(d.key)!=1;
    }
    public String keyAt(int player) {
        for(Device d:online)if(playerFor(d.id)==player)return d.key;
        Map<String,Integer> map=playing?gameSlots:slots;
        for(Map.Entry<String,Integer> e:map.entrySet())if(e.getValue()==player&&online(e.getKey())==null)return e.getKey();
        return null;
    }
    public String name(String key){return key==null?"未分配设备":(names.containsKey(key)?names.get(key):"已记忆设备");}
    public boolean connected(String key){return key!=null&&online(key)!=null;}
    public String slotTitle(int p){return name(keyAt(p));}
    public String slotStatus(int p) {
        String key=keyAt(p);if(key==null)return "空位 · 选择设备";
        Device d=online(key);
        if(d==null)return "已断开 · 保留位置，等待重连";
        return d.kind+(temporaryP1(d)?" · 临时 P1，保留原记忆":" · 已连接")+(p>2?" · FC 暂不使用":"");
    }
    public int assignedPlayer(int id){Device d=device(id);return d==null?0:basePlayer(d.key);}
    private void remember(String key,int p) {
        Device d=online(key);
        if(d==null||d.persistent)remembered.put(key,p);
    }
    /** Caller confirms occupied-slot swaps. Both assignments change atomically. */
    public boolean assign(int player,int id) {
        Device d=device(id);if(playing||player<1||player>4||d==null||!d.playable)return false;
        String old=null;for(Map.Entry<String,Integer> e:slots.entrySet())if(e.getValue()==player)old=e.getKey();
        int from=basePlayer(d.key);
        if(d.key.equals(old))return true;
        if(old!=null){slots.remove(old);if(from>0)slots.put(old,from);remember(old,from);}
        slots.put(d.key,player);remember(d.key,player);return true;
    }
    public void clear(int player) {
        if(playing)return;
        String key=keyAt(player);
        if(key!=null){slots.remove(key);remember(key,0);}
    }
    /** Explicit disconnect releases this connection; remembered manual preference survives. */
    public void disconnect(int id) {
        Device d=device(id);if(d==null)return;
        slots.remove(d.key);gameSlots.remove(d.key);online.remove(d);
    }
    public void restoreAutomatic(int player) {String key=keyAt(player);if(key!=null){remembered.remove(key);if(connected(key))resetOnReconnect.add(key);else slots.remove(key);}}
    public void beginGame(){gameSlots.clear();for(Device d:online)gameSlots.put(d.key,playerFor(d.id));playing=true;}
    public void endGame(){playing=false;gameSlots.clear();}
}
