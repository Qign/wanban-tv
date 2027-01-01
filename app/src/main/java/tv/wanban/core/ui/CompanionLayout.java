package tv.wanban.core.ui;

/** Shared geometry for settings and connection pages, in safe-window host units. */
public final class CompanionLayout {
    public static final class Box {
        public final float x, y, w, h;
        public Box(float x, float y, float w, float h) { this.x=x; this.y=y; this.w=w; this.h=h; }
        public boolean hit(float a,float b) { return a>=x && b>=y && a<x+w && b<y+h; }
    }
    public final float width,height,margin,top,bottom,row,gap,leftWidth,rightX,rightWidth;
    public final boolean tv;
    public final Box back;
    public CompanionLayout(float w,float h,boolean television,boolean navigation) {
        width=w; height=h; tv=television; margin=tv?74.667f:28; top=tv&&navigation?205.333f:tv?144:94; bottom=h-(tv?28:16);
        row=tv?58.667f:52; gap=tv?13.333f:6; leftWidth=navigation?(tv?288:Math.min(225,w*.29f)):0;
        rightX=margin+(navigation?leftWidth+(tv?58.667f:26):0); rightWidth=w-margin-rightX;
        back=new Box(tv?72:margin,tv?44:8,tv?42.667f:48,tv?42.667f:48);
    }
    public Box nav(int index,float scroll) { return new Box(margin,top+index*(row+(tv?18.667f:gap))-scroll,leftWidth,row); }
    public Box row(int index,float scroll) { return new Box(rightX,top+index*(row+gap)-scroll,rightWidth,row); }
    public float maxScroll(int count) { return Math.max(0,count*(row+gap)-gap-(bottom-top)); }
    public float reveal(int index,float scroll,int count) {
        if(index<0)return Math.max(0,Math.min(maxScroll(count),scroll));
        float y=index*(row+gap);
        return Math.max(0,Math.min(maxScroll(count),Math.max(y+row-(bottom-top),Math.min(y,scroll))));
    }
}
