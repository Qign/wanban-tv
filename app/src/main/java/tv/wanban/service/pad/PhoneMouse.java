package tv.wanban.service.pad;

/** Relative H5 pointer in a resolution-independent 1280 x 720 board. */
public final class PhoneMouse {
    private float x = 640, y = 360;
    private boolean down, visible;
    public float x(float width) { return x * Math.max(0, width - 1) / 1280; }
    public float y(float height) { return y * Math.max(0, height - 1) / 720; }
    public boolean down() { return down; }
    public boolean visible() { return visible; }
    public void move(float dx, float dy) {
        if (Float.isNaN(dx) || Float.isInfinite(dx) || Float.isNaN(dy) || Float.isInfinite(dy)) return;
        x = Math.max(0, Math.min(1280, x + Math.max(-1280, Math.min(1280, dx))));
        y = Math.max(0, Math.min(720, y + Math.max(-720, Math.min(720, dy))));
        visible = true;
    }
    /** Duplicate edges cannot activate a second click. */
    public boolean press(boolean value) {
        visible = true;
        if (down == value) return false;
        down = value; return true;
    }
    public void reset() { down = false; visible = false; }
}
