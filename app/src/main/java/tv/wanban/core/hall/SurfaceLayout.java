package tv.wanban.core.hall;

import tv.wanban.core.ui.GameViewport;

/** Safe content coordinates for migrated host surfaces; game coordinates stay independent. */
final class SurfaceLayout {
    final GameViewport space = new GameViewport();
    float width = 1280, height = 720;
    boolean tv = true;
    void resize(int w, int h, float density, int l, int t, int r, int b, boolean television) {
        tv = television;
        float aw = Math.max(1, w - l - r), ah = Math.max(1, h - t - b);
        space.scale = Math.max(.001f, tv ? Math.min(aw / 1280, ah / 720) : density);
        width = tv ? 1280 : aw / space.scale;
        height = tv ? 720 : ah / space.scale;
        space.left = l + (aw - width * space.scale) / 2;
        space.top = t + (ah - height * space.scale) / 2;
    }
    boolean inside(float x, float y) { return x >= 0 && y >= 0 && x < width && y < height; }
}
