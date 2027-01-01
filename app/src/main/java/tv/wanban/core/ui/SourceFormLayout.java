package tv.wanban.core.ui;

/** TV source form follows the UIv2.1 board, expressed in the host's 1280x720 units. */
public final class SourceFormLayout {
    public final CompanionLayout.Box panel,name,url,qr,cancel,confirm;
    public final CompanionLayout.Box[] tabs=new CompanionLayout.Box[3];
    public SourceFormLayout(float width,float height) {
        float w=Math.min(810,width-96),h=Math.min(496,height-96),x=(width-w)/2,y=(height-h)/2;
        panel=new CompanionLayout.Box(x,y,w,h);
        for(int i=0;i<3;i++)tabs[i]=new CompanionLayout.Box(x+32+i*133.333f,y+72,122.667f,40);
        name=new CompanionLayout.Box(x+32,y+166.667f,w-64,50);
        url=new CompanionLayout.Box(x+32,y+273.333f,w-64,50);
        qr=new CompanionLayout.Box(x+32,y+h-82.667f,197.333f,48);
        cancel=new CompanionLayout.Box(x+277.333f,y+h-82.667f,197.333f,48);
        confirm=new CompanionLayout.Box(x+w-229.333f,y+h-82.667f,197.333f,48);
    }
}
