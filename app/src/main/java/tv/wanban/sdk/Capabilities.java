package tv.wanban.sdk;

/** 清单 {@code capabilities} 里的能力名常量（C-02 第五章）。 */
public final class Capabilities {
    public static final String INPUT_DPAD = "input.dpad";
    public static final String INPUT_SECOND = "input.second";
    public static final String BESTSCORE = "bestscore";
    public static final String SAVE = "save";
    public static final String PAUSE = "pause";
    public static final String AUDIO = "audio";
    public static final String OVERLAY_PAD = "overlay.pad";
    /** SDK v1 兼容新增：小应用短提示转交宿主左下角 WeakToast（未声明时静默）。 */
    public static final String TOAST = "toast";

    public static final String PAUSE_MENU = "pause.menu";
    public static final String NETWORK = "network";
    public static final String FILES = "files";
    public static final String UI = "ui";

    public static final String PLAYERS = "players";
    public static final String DEVICE_INFO = "device.info";
    public static final String TASKS = "tasks";

    public static final String[] ALL = {
            INPUT_DPAD, INPUT_SECOND, BESTSCORE, SAVE, PAUSE, AUDIO, OVERLAY_PAD, TOAST, PAUSE_MENU, NETWORK, FILES, UI, PLAYERS, DEVICE_INFO, TASKS
    };

    private Capabilities() { }

    public static boolean isKnown(String name) {
        if (name == null) return false;
        for (String item : ALL) if (item.equals(name)) return true;
        return false;
    }
}
