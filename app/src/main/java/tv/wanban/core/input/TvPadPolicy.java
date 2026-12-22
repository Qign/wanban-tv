package tv.wanban.core.input;

/**
 * 0.2.2 版反馈 1：电视虚拟手柄浮层是否出现，取决于是不是真的接管了手柄。
 *
 * <p>三态语义：
 * <ul>
 *   <li>{@link #MODE_AUTO}：自动判定。插着手柄（有 SOURCE_GAMEPAD 且不是虚拟设备的真实输入设备）
 *       时手柄自己就能玩，浮层不出现；只有遥控器时浮层才出现。</li>
 *   <li>{@link #MODE_ON}：强制开。用户在暂停面板手动打开过，之后无论有没有手柄都显示。</li>
 *   <li>{@link #MODE_OFF}：强制关。用户手动关掉后不再自动弹出。</li>
 * </ul>
 * 手动值一经选择就以手动值为准并持久化，{@link #next(int)} 让用户还能循环回自动。
 */
public final class TvPadPolicy {
    public static final int MODE_AUTO = 0, MODE_ON = 1, MODE_OFF = 2;
    /** 读取偏好时的"没有存过"哨兵值；0 是合法的 MODE_AUTO，不能拿它当默认。 */
    public static final int UNKNOWN = -1;

    private TvPadPolicy() { }

    public static int normalize(int mode) {
        return mode == MODE_ON || mode == MODE_OFF ? mode : MODE_AUTO;
    }

    /** 自动 → 强制开 → 强制关 → 自动。 */
    public static int next(int mode) {
        switch (normalize(mode)) {
            case MODE_ON: return MODE_OFF;
            case MODE_OFF: return MODE_AUTO;
            default: return MODE_ON;
        }
    }

    /** 自动模式只在没有手柄时显示浮层；手动模式压过自动判定。 */
    public static boolean shouldShow(int mode, boolean gamepad) {
        switch (normalize(mode)) {
            case MODE_ON: return true;
            case MODE_OFF: return false;
            default: return !gamepad;
        }
    }

    public static String label(int mode) {
        switch (normalize(mode)) {
            case MODE_ON: return "强制开";
            case MODE_OFF: return "强制关";
            default: return "自动";
        }
    }

    /**
     * 0.2.2 存的是布尔 {@code tv_pad_on}。新键存在就以新键为准，否则把旧的布尔值
     * 翻译成手动值，两者都没有才回到自动。
     */
    public static int initialMode(int stored, boolean legacyPresent, boolean legacyValue) {
        int mode = normalize(stored);
        if (stored == MODE_ON || stored == MODE_OFF || stored == MODE_AUTO) return mode;
        if (legacyPresent) return legacyValue ? MODE_ON : MODE_OFF;
        return MODE_AUTO;
    }

    /** 一个输入设备的两项关键属性，抽成纯数据类型好让单测不依赖 Android 框架。 */
    public static final class DeviceInfo {
        final boolean gamepad;
        final boolean virtualDevice;

        public DeviceInfo(boolean gamepad, boolean virtualDevice) {
            this.gamepad = gamepad;
            this.virtualDevice = virtualDevice;
        }
    }

    public interface DeviceLookup {
        DeviceInfo byId(int id);
    }

    /** 有没有可用的真手柄：带 SOURCE_GAMEPAD 且不是虚拟输入设备。 */
    public static boolean hasPhysicalGamepad(int[] ids, DeviceLookup lookup) {
        if (ids == null || lookup == null) return false;
        for (int id : ids) {
            DeviceInfo info = lookup.byId(id);
            if (info != null && info.gamepad && !info.virtualDevice) return true;
        }
        return false;
    }
}
