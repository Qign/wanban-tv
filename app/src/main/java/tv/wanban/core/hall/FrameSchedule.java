package tv.wanban.core.hall;

/** 运行时保留原节奏，静态页面仅在下一个可见的时间变化点请求绘制。 */
final class FrameSchedule {
    static final long STOP = -1L;
    static final long VSYNC = 0L;

    static long delay(boolean foreground, boolean dex, boolean nes, boolean downloading,
                      boolean linkVisible, long nextEvent, long wallTime) {
        if (!foreground) return STOP;
        if (dex) return VSYNC;
        if (nes) return 32L;
        long delay = Math.min(60000L - wallTime % 60000L, nextEvent);
        if (downloading) delay = Math.min(delay, 250L);
        if (linkVisible) delay = Math.min(delay, 1000L);
        return Math.max(1L, delay);
    }

    private FrameSchedule() { }
}
