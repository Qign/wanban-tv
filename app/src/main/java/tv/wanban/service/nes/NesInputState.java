package tv.wanban.service.nes;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** Two libretro ports, independent levels and short-tap latches for each input device. */
public final class NesInputState {
    private static final int TAP_BITS=(1<<2)|(1<<3), DIRECTIONS=0xf0;
    private static final class Source {
        int player,held,axes;
        final HashMap<Integer,Long> down=new HashMap<>(), releases=new HashMap<>();
    }
    private final HashMap<Integer,Source> sources=new HashMap<>();
    private Source source(int player,int device) {
        if(player<1||player>2)return null;
        Source s=sources.get(device);
        if(s==null||s.player!=player){s=new Source();s.player=player;sources.put(device,s);}
        return s;
    }
    public boolean down(int player,int device,int bit,long now) {
        Source s=source(player,device);if(s==null||bit<=0||bit>0xfff)return false;
        if((bit&TAP_BITS)!=0)s.down.put(bit,now);
        s.releases.remove(bit);s.held|=bit;return true;
    }
    public boolean up(int player,int device,int bit,long now) {
        Source s=sources.get(device);if(s==null||s.player!=player||bit<=0||bit>0xfff)return false;
        if((bit&TAP_BITS)!=0) {
            Long from=s.down.remove(bit);
            if(from!=null&&now<from+120){s.releases.put(bit,from+120);return true;}
            s.releases.remove(bit);
        }
        s.held&=~bit;return true;
    }
    public void axes(int player,int device,int bits){Source s=source(player,device);if(s!=null)s.axes=bits&DIRECTIONS;}
    public void tick(long now) {
        for(Source s:sources.values()) {
            Iterator<Map.Entry<Integer,Long>> it=s.releases.entrySet().iterator();
            while(it.hasNext()){Map.Entry<Integer,Long> e=it.next();if(now>=e.getValue()){s.held&=~e.getKey();it.remove();}}
        }
    }
    public int mask(int player){int mask=0;for(Source s:sources.values())if(s.player==player)mask|=s.held|s.axes;return mask;}
    public void releaseDevice(int device){sources.remove(device);}
    public void clear(){sources.clear();}
}
