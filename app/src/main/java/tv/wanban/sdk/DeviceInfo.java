package tv.wanban.sdk;
/** Resource snapshot, not a performance benchmark. Screen pixels and design coordinates
 * are distinct. Unknown refresh/memory values are zero. No serials exposed. */
public final class DeviceInfo {
    public final int screenWidth, screenHeight, designWidth, designHeight, cpuCores, memoryClassMb;
    public final float density, refreshRateHz;
    public final long totalMemoryBytes, availableMemoryBytes;
    public final boolean lowRam;
    private final AppController[] controllers;
    public DeviceInfo(int w, int h, float density, float hz, int cores, int memoryClassMb,
                      long total, long available, boolean lowRam, AppController[] controllers) {
        screenWidth=w; screenHeight=h; designWidth=1280; designHeight=720;
        this.density=density; refreshRateHz=hz; cpuCores=cores; this.memoryClassMb=memoryClassMb;
        totalMemoryBytes=total; availableMemoryBytes=available; this.lowRam=lowRam;
        this.controllers=controllers == null ? new AppController[0] : controllers.clone();
    }
    public AppController[] controllers() { return controllers.clone(); }
}
