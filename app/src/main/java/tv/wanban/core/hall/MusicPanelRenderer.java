package tv.wanban.core.hall;

import android.graphics.Canvas;
import tv.wanban.core.ui.CompanionLayout.Box;
import tv.wanban.core.ui.CompanionSurface;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.service.music.MusicQueue;

final class MusicPanelRenderer {
    static final int[] PHONE_ORDER={MusicBar.ACTION_PREV,MusicBar.ACTION_FAV,MusicBar.ACTION_TOGGLE,MusicBar.ACTION_NEXT,MusicBar.ACTION_STOP};
    private static final int[] TV_ORDER={MusicBar.ACTION_TOGGLE,MusicBar.ACTION_PREV,MusicBar.ACTION_NEXT,MusicBar.ACTION_FAV,MusicBar.ACTION_STOP};
    private final CompanionSurface ui=new CompanionSurface();
    void draw(Canvas c,MusicPanel panel,MusicPanelLayout l,boolean focus){
        ui.begin("music",l.width,l.height,l.tv,false);ui.draw(c,"音乐","",-1,false);
        float size=l.tv?21:16;
        if(l.tv)ui.text(c,"音乐",l.margin,174,38,0xfff3f7fc,340,true);
        button(c,l,l.source,panel.sourceLabel(),focus&&panel.zone()==MusicPanel.ZONE_SOURCE,true,false);
        button(c,l,l.manage,"源设置",focus&&panel.zone()==MusicPanel.ZONE_MANAGE,true,false);
        ui.fill(c,l.now.x,l.now.y,l.now.w,l.now.h,UiTokens.Colors.BG_SURFACE);
        MusicQueue.MusicSnapshot snap=panel.snapshot();
        ui.text(c,snap.hasQueue?snap.title:"边玩边听",l.now.x+22,l.now.y+(l.tv?64:46),l.tv?27:22,0xfff3f7fc,l.now.w-44,true);
        ui.text(c,snap.playlistTitle,l.now.x+22,l.now.y+(l.tv?103:77),size,UiTokens.Colors.TEXT_SECONDARY,l.now.w-44,false);
        ui.text(c,snap.statusLine(),l.now.x+22,l.now.y+(l.tv?138:106),l.tv?18:13,snap.error()?UiTokens.Colors.STATUS_ERROR:UiTokens.Colors.STATUS_SUCCESS,l.now.w-44,false);
        int[] order=l.tv?TV_ORDER:PHONE_ORDER;
        for(int i=0;i<5;i++){
            int action=order[i];Box b=l.controls[i];boolean enabled=panel.actionEnabled(action),primary=action==MusicBar.ACTION_TOGGLE;
            button(c,l,b,l.tv?panel.controlLabel(action):"",focus&&panel.zone()==MusicPanel.ZONE_BAR&&panel.selected()==action,enabled,primary);
            if(!l.tv)panel.bar().drawIcon(c,action,b.x+b.w/2,b.y+b.h/2,26,enabled?primary?0xff223342:0xffc6d5e2:UiTokens.Colors.TEXT_DISABLED);
        }
        ui.text(c,panel.heading(),l.rightX,l.listTop-(l.tv?30:18),size,0xfff3f7fc,l.rightWidth,true);
        for(int i=0;i<Math.min(l.visibleRows,panel.rowCount()-panel.firstVisibleRow());i++){
            int index=panel.firstVisibleRow()+i;Box b=l.row(i);boolean playing=panel.rowPlaying(index);
            ui.fill(c,b.x,b.y,b.w,b.h,playing?0xff304d50:UiTokens.Colors.BG_SURFACE_ALT);
            ui.text(c,panel.rowTitle(index),b.x+18,b.y+b.h*.64f,size,0xfff3f7fc,b.w-(playing?110:36),playing);
            if(playing)ui.text(c,snap.playing()?"播放中":"已暂停",b.x+b.w-90,b.y+b.h*.64f,l.tv?17:13,0xffa2ddcb,78,false);
            if(focus&&panel.rowFocused(index))ui.ring(c,b);
        }
        if(panel.rowCount()==0)ui.text(c,panel.emptyMessage(),l.rightX+14,l.listTop+45,size,UiTokens.Colors.TEXT_SECONDARY,l.rightWidth-28,false);
    }
    private void button(Canvas c,MusicPanelLayout l,Box b,String title,boolean focus,boolean enabled,boolean primary){
        ui.fill(c,b.x,b.y,b.w,b.h,primary?0xffeaf1f8:UiTokens.Colors.BG_SURFACE_ALT);
        ui.text(c,title,b.x+(l.tv?18:10),b.y+b.h*.65f,l.tv?20:15,enabled?primary?0xff223342:0xfff3f7fc:UiTokens.Colors.TEXT_DISABLED,b.w-(l.tv?36:16),false);
        if(focus)ui.ring(c,b);
    }
}
