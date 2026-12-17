package tv.wanban.arcade;

/** Drawing and pointer events use the same letterboxed 1280 x 720 coordinates. */
final class GameViewport {
    float scale=1, left, top;
    void resize(int width,int height) {
        scale=Math.max(.001f,Math.min(width/1280f,height/720f));
        left=(width-1280*scale)/2;top=(height-720*scale)/2;
    }
    float x(float raw) { return (raw-left)/scale; }
    float y(float raw) { return (raw-top)/scale; }
}
