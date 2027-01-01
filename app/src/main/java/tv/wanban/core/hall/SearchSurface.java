package tv.wanban.core.hall;

import android.graphics.Canvas;
import tv.wanban.core.search.SearchModel;

/** Keyboard and grouped results stay on the same safe-window surface. */
final class SearchSurface {
    final float w,h,margin,keyTop,keyHeight,leftWidth,resultX,resultWidth,resultTop,resultHeight;
    final boolean tv;
    int installed=-1;boolean grouped;
    SearchSurface groups(int local){installed=local;grouped=true;return this;}
    SearchSurface(float w,float h,boolean tv){
        this.w=w;this.h=h;this.tv=tv;margin=tv?74:20;keyTop=tv?200:100;keyHeight=tv?58:48;
        leftWidth=Math.max(7*48+6*4,Math.min(tv?410:386,w*.46f));
        resultX=margin+leftWidth+(tv?48:20);resultWidth=w-margin-resultX;resultTop=tv?154:100;resultHeight=tv?92:66;
    }
    HostLayout.Box close(){return new HostLayout.Box(tv?72:margin,tv?44:4,tv?42.667f:48,tv?42.667f:48);}
    HostLayout.Box key(int key){
        int cols=key>=26?3:7,col=SearchModel.keyCol(key),row=SearchModel.keyRow(key);
        float gap=tv?10:4,width=(leftWidth-gap*(cols-1))/cols;
        return new HostLayout.Box(margin+col*(width+gap),keyTop+row*keyHeight,width,keyHeight-(tv?10:0));
    }
    int marketColumns(){return tv?3:2;}
    float marketTop(){return resultTop+(installed==0?0:installed*resultHeight+44);}
    HostLayout.Box result(int index,float scroll){
        if(!grouped||index<installed)return new HostLayout.Box(resultX,resultTop+index*resultHeight-scroll,resultWidth,resultHeight-6);
        int j=index-installed,cols=marketColumns();float gap=12,cw=(resultWidth-gap*(cols-1))/cols,ch=tv?214:142;
        return new HostLayout.Box(resultX+(j%cols)*(cw+gap),marketTop()+(j/cols)*(ch+12)-scroll,cw,ch);
    }
    float limit(int total){if(total==0)return 0;HostLayout.Box last=result(total-1,0);return Math.max(0,last.y+last.h-(h-12));}
    float reveal(int index,float scroll,int total){HostLayout.Box b=result(index,0);return Math.max(0,Math.min(limit(total),Math.max(b.y+b.h-(h-12),Math.min(scroll,b.y-resultTop))));}
    int resultAt(float x,float y,int total,float scroll){if(y<resultTop||y>=h-12)return -1;for(int i=0;i<total;i++)if(result(i,scroll).hit(x,y))return i;return -1;}
    int moved(int current,int dx,int dy,int total){HostLayout.Box a=result(current,0);float best=Float.MAX_VALUE;int next=current;
        for(int i=0;i<total;i++){HostLayout.Box b=result(i,0);float vx=b.cx()-a.cx(),vy=b.cy()-a.cy(),along=dx!=0?vx*dx:vy*dy,cross=dx!=0?Math.abs(vy):Math.abs(vx);
            if(along<=1)continue;float score=along+cross*3;if(score<best){best=score;next=i;}}return next;}
    int keyAt(float x,float y){for(int i=0;i<29;i++)if(key(i).hit(x,y))return i;return -1;}
}
