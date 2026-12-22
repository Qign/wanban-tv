package tv.wanban.core.ui;

/** Drawing and pointer events use the same letterboxed 1280 x 720 coordinates. */
public final class GameViewport {
    public float scale=1, left, top;
    public void resize(int width,int height) {
        scale=Math.max(.001f,Math.min(width/1280f,height/720f));
        left=(width-1280*scale)/2;top=(height-720*scale)/2;
    }
    public float x(float raw) { return (raw-left)/scale; }
    public float y(float raw) { return (raw-top)/scale; }
}
