package tv.wanban.core.hall;

import android.graphics.Canvas;
import tv.wanban.core.search.SearchModel;

/** Keyboard and grouped results stay on the same safe-window surface. */
final class SearchSurface {
    final float w,h,margin,keyTop,keyHeight,leftWidth,resultX,resultWidth,resultTop,resultHeight;
    final boolean tv;
    SearchSurface(float w,float h,boolean tv){
        this.w=w;this.h=h;this.tv=tv;margin=tv?64:20;keyTop=tv?210:100;keyHeight=tv?76:48;
        leftWidth=Math.max(7*48+6*4,Math.min(tv?568:386,w*.49f));
        resultX=margin+leftWidth+(tv?48:20);resultWidth=w-margin-resultX;resultTop=tv?164:92;resultHeight=tv?92:66;
    }
    HostLayout.Box close(){return new HostLayout.Box(w-margin-(tv?120:72),tv?28:4,tv?120:72,tv?64:48);}
    HostLayout.Box key(int key){
        int cols=key>=26?3:7,col=SearchModel.keyCol(key),row=SearchModel.keyRow(key);
        float gap=tv?10:4,width=(leftWidth-gap*(cols-1))/cols;
        return new HostLayout.Box(margin+col*(width+gap),keyTop+row*keyHeight,width,keyHeight-(tv?10:0));
    }
    HostLayout.Box result(int index,float scroll){return new HostLayout.Box(resultX,resultTop+index*resultHeight-scroll,resultWidth,resultHeight-6);}
    float limit(int total){return Math.max(0,resultTop+total*resultHeight-(h-12));}
    float reveal(int index,float scroll,int total){float y=resultTop+index*resultHeight;return Math.max(0,Math.min(limit(total),Math.max(y+resultHeight-(h-12),Math.min(scroll,y-resultTop))));}
    int resultAt(float x,float y,int total,float scroll){if(y<resultTop||y>=h-12)return -1;int i=(int)((y-resultTop+scroll)/resultHeight);return i>=0&&i<total&&result(i,scroll).hit(x,y)?i:-1;}
    int keyAt(float x,float y){for(int i=0;i<29;i++)if(key(i).hit(x,y))return i;return -1;}
}
