package tv.wanban.core.settings;

import android.graphics.Canvas;
import java.util.ArrayList;
import java.util.List;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.input.PlayerDeviceAssignments;
import tv.wanban.core.input.PlayerDeviceAssignments.Device;
import tv.wanban.core.input.PlayerDeviceRegistry;
import tv.wanban.core.ui.CompanionSurface;
import tv.wanban.core.ui.CompanionLayout.Box;
import tv.wanban.core.ui.UiTokens;

/** Devices/settings surfaces; connection uses the host's existing real QR service. */
final class PlayerDevicesPanel {
    private static final int CLOSED=0,CHOOSE=1,SWAP=2,LIST=3,PHONE=4,SLOT=5;
    private final ArcadeView view;
    private final Runnable connect;
    private int mode,focus,target=1,selectedId,from;
    private String selectedKey,targetKey;
    private final ArrayList<Device> choices=new ArrayList<>();
    PlayerDevicesPanel(ArcadeView view,Runnable connect){this.view=view;this.connect=connect;}
    private PlayerDeviceAssignments a(){return view.settingsPlayers();}
    boolean open(){return mode!=CLOSED;}
    void close(){mode=CLOSED;focus=0;}
    boolean back(){if(!open())return false;if(mode==SWAP){choose(target);return true;}close();return true;}
    int count(){return mode==SWAP?2:mode==PHONE?3:mode==SLOT?5:choices.size()+(mode==CHOOSE?3:1);}
    int focus(){return focus;}
    boolean focus(int index){if(index<0||index>=count())return false;focus=index;return true;}
    boolean move(int dx,int dy){if(mode==SWAP)return focus(Math.max(0,Math.min(1,focus+(dx!=0?dx:dy))));return focus(Math.max(0,Math.min(count()-1,focus+(dy!=0?dy:dx))));}
    void activateHome(int row){
        view.settingsRefreshPlayers();
        if(row<4){choose(row+1);return;}
        if(row==6){view.settingsResetPhonePairing();close();view.showToast("正在重置，稍后点连接手机手柄查看新地址");return;}
        focus=0;
        if(row==4){if(a().device(PlayerDeviceRegistry.PHONE_ID)!=null)mode=PHONE;else connect.run();}
        else {mode=LIST;choices.clear();choices.addAll(a().devices());}
    }
    private void choose(int player){
        mode=CHOOSE;target=player;focus=0;choices.clear();
        for(Device d:a().devices())if(d.playable)choices.add(d);
        for(int i=0;i<choices.size();i++)if(a().playerFor(choices.get(i).id)==target)focus=i;
    }
    private boolean sameDevice(Device d){Device now=a().device(d.id);return now!=null&&now.key.equals(d.key);}
    private void select(Device d){
        if(!sameDevice(d)){view.showToast("设备连接已变化，请重新选择");choose(target);return;}
        if(a().playerFor(d.id)==target){close();return;}
        selectedId=d.id;selectedKey=d.key;from=a().assignedPlayer(d.id);targetKey=a().keyAt(target);
        if(from>0||targetKey!=null){mode=SWAP;focus=0;return;}
        if(a().assign(target,d.id)){view.settingsPlayersChanged();close();}
    }
    boolean activate(int index){
        if(!focus(index))return false;
        if(mode==SWAP){
            if(index==0){choose(target);return true;}
            Device d=a().device(selectedId);
            if(d==null||!d.key.equals(selectedKey)||a().assignedPlayer(selectedId)!=from||!java.util.Objects.equals(targetKey,a().keyAt(target))){
                view.showToast("设备连接已变化，请重新选择");choose(target);return true;
            }
            if(a().assign(target,selectedId)){view.settingsPlayersChanged();close();}return true;
        }
        if(mode==PHONE){
            if(index==0){selectedId=PlayerDeviceRegistry.PHONE_ID;Device d=a().device(selectedId);if(d!=null){selectedKey=d.key;mode=SLOT;focus=Math.max(0,a().playerFor(selectedId)-1);}else close();}
            else if(index==1){view.settingsDisconnectPhone();close();}else close();return true;
        }
        if(mode==SLOT){
            if(index==4){close();return true;}
            target=index+1;Device d=a().device(selectedId);
            if(d!=null&&d.key.equals(selectedKey))select(d);else {view.showToast("设备已断开");close();}return true;
        }
        if(index<choices.size()){
            Device d=choices.get(index);
            if(mode==CHOOSE)select(d);
            else if(d.playable&&sameDevice(d)){selectedId=d.id;selectedKey=d.key;mode=SLOT;focus=Math.max(0,a().playerFor(d.id)-1);}
            else view.showToast("此设备用于大厅控制");return true;
        }
        int action=index-choices.size();
        if(mode==CHOOSE&&action==0){a().clear(target);view.settingsPlayersChanged();close();}
        else if(mode==CHOOSE&&action==1){a().restoreAutomatic(target);view.settingsPlayersChanged();view.showToast("已恢复自动分配，下次连接生效");close();}
        else close();return true;
    }
    void placeHome(CompanionSurface ui,boolean tv){
        if(!tv){
            for(int i=0;i<4;i++)ui.row(SettingsPage.focusOfRow(i),"P"+(i+1)+"  "+a().slotTitle(i+1),a().slotStatus(i+1),"更改",true,false);
            ui.row(SettingsPage.focusOfRow(4),"连接手机手柄","›");ui.row(SettingsPage.focusOfRow(5),"已连接设备","›");ui.row(SettingsPage.focusOfRow(6),"重置手机配对地址","旧地址将失效");return;
        }
        float x=ui.layout.rightX,w=ui.layout.rightWidth,y=tv?216:ui.layout.top,h=tv?66.667f:62,gap=tv?10.667f:8;
        for(int i=0;i<4;i++)ui.place(SettingsPage.focusOfRow(i),"", "", "更改",true,false,new Box(x,y+i*(h+gap),w,h));
        float by=y+4*(h+gap)+(tv?18.667f:8),bw=(w-(tv?21.333f:12))/2;
        ui.place(SettingsPage.focusOfRow(4),"连接手机手柄",false,new Box(x,by,bw,tv?53.333f:50));
        ui.place(SettingsPage.focusOfRow(5),"已连接设备",false,new Box(x+w-bw,by,bw,tv?53.333f:50));
        ui.place(SettingsPage.focusOfRow(6),"重置手机配对地址",false,new Box(x,by+64,w,48));
    }
    void decorateHome(Canvas c,CompanionSurface ui,boolean tv){
        if(!tv)return;
        float x=ui.layout.rightX,w=ui.layout.rightWidth,y=tv?216:ui.layout.top,h=tv?66.667f:62,gap=tv?10.667f:8;
        for(int i=0;i<4;i++){
            float top=y+i*(h+gap),pad=tv?24:14,offset=tv?78:55;
            ui.text(c,"P"+(i+1),x+pad,top+h*.64f,tv?30:22,UiTokens.Colors.TEXT_PRIMARY,offset-pad,true);
            ui.text(c,a().slotTitle(i+1),x+offset,top+h*.43f,tv?20:16,UiTokens.Colors.TEXT_PRIMARY,w-offset-105,true);
            ui.text(c,a().slotStatus(i+1),x+offset,top+h*.80f,tv?17.333f:12,UiTokens.Colors.TEXT_SECONDARY,w-offset-105,false);
        }
        if(tv)ui.text(c,"FC 直接使用这里的玩家位 · 仅使用 P1、P2",x,ui.layout.bottom-22,17.333f,UiTokens.Colors.TEXT_SECONDARY,w,false);
    }
    void draw(Canvas c,CompanionSurface ui,float width,float height,boolean tv,boolean showFocus){
        float w=Math.min(width-40,tv?980:720),h=Math.min(height-32,tv?604:height-48),x=(width-w)/2,y=(height-h)/2;
        ui.begin("player-popup-"+mode,width,height,tv,false);ui.modal(new Box(x,y,w,h));
        String title=mode==CHOOSE?"为 P"+target+" 选择设备":mode==SWAP?"确认调整玩家位置？":mode==LIST?"已连接设备":mode==PHONE?"手机手柄已连接":"选择玩家位置";
        if(mode==SWAP){
            ui.place(0,"取消",false,new Box(x+28,y+h-80,(w-76)/2,52));
            ui.place(1,"确认调整",false,new Box(x+w/2+10,y+h-80,(w-76)/2,52));
            ui.draw(c,title,"",focus,showFocus);
            ui.text(c,"P"+target+"  →  "+a().name(selectedKey),x+32,y+145,tv?26:20,UiTokens.Colors.TEXT_PRIMARY,w-64,true);
            String result=from>0?"P"+from+"  →  "+a().name(targetKey):a().name(targetKey)+"  →  未分配";
            ui.text(c,result,x+32,y+205,tv?24:18,UiTokens.Colors.TEXT_PRIMARY,w-64,false);
            ui.text(c,"确认后同时保存位置",x+32,y+275,tv?20:15,UiTokens.Colors.TEXT_SECONDARY,w-64,false);return;
        }
        ui.bodyArea(x+28,y+(mode==LIST?116:94),w-56,y+h-28,tv?66:52);
        if(mode==PHONE){
            ui.row(0,"更改玩家位置",a().playerFor(PlayerDeviceRegistry.PHONE_ID)==0?"未分配":"P"+a().playerFor(PlayerDeviceRegistry.PHONE_ID));
            ui.row(1,"主动断开","释放活动位置");ui.row(2,"关闭","保持连接");
        }else if(mode==SLOT){for(int i=0;i<4;i++)ui.row(i,"P"+(i+1),a().slotTitle(i+1));ui.row(4,"取消","");}
        else {
            for(int i=0;i<choices.size();i++){
                Device d=choices.get(i);int p=a().playerFor(d.id);
                ui.row(i,d.name,d.kind,!sameDevice(d)?"已断开":p==0?d.playable?"未分配":"大厅控制":"P"+p,true,p==target&&mode==CHOOSE);
            }
            int n=choices.size();
            if(mode==CHOOSE){ui.row(n++,"置空此玩家位","保留设备连接");ui.row(n++,"恢复自动分配","下次连接生效");}
            ui.row(n,"关闭","");
        }
        ui.draw(c,title,"",focus,showFocus);
        if(mode==LIST)ui.text(c,"蓝牙或 USB 设备请先在电视系统中连接",x+32,y+88,tv?18:13,UiTokens.Colors.TEXT_SECONDARY,w-64,false);
    }
}
