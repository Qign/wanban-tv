package tv.wanban.core.hall;

import tv.wanban.core.ui.CompanionLayout.Box;

/** A TV column of controls becomes a five-button strip on a phone. */
public final class MusicPanelLayout {
    public final float width,height,margin,rightX,rightWidth,listTop,rowHeight,rowStep;
    public final boolean tv;
    public final int visibleRows;
    public final Box back,source,manage,now;
    public final Box[] controls=new Box[5];
    public MusicPanelLayout(float w,float h,boolean television) {
        width=w;height=h;tv=television;margin=tv?74:28;
        float leftW=tv?470:Math.min(325,w*.40f),gap=tv?148:30;
        rightX=margin+leftW+gap;rightWidth=w-margin-rightX;
        back=new Box(tv?72:margin,tv?44:8,tv?42.667f:48,tv?42.667f:48);
        float sourceY=tv?121.333f:73,sourceH=tv?44:48,manageW=tv?122:78;
        source=new Box(margin,sourceY,leftW-manageW-10,sourceH);
        manage=new Box(source.x+source.w+10,sourceY,manageW,sourceH);
        float nowY=sourceY+sourceH+(tv?18:16);
        now=new Box(margin,nowY,leftW,(tv?606:Math.min(h-16,333))-nowY);
        listTop=tv?194.667f:100;rowHeight=tv?54:48;rowStep=rowHeight+(tv?9:4);
        visibleRows=Math.max(1,(int)((h-(tv?30:16)-listTop+rowStep-rowHeight)/rowStep));
        if(tv){for(int i=0;i<5;i++)controls[i]=new Box(margin+22,330+i*51,leftW-44,43);}
        else {float unit=(leftW-28)/5;for(int i=0;i<5;i++)controls[i]=new Box(margin+14+i*unit,now.y+now.h-64,unit,48);}
    }
    public Box row(int visibleIndex) {return new Box(rightX,listTop+visibleIndex*rowStep,rightWidth,rowHeight);}
}
