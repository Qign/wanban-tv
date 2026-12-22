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

    public static final String[] ALL = {
            INPUT_DPAD, INPUT_SECOND, BESTSCORE, SAVE, PAUSE, AUDIO, OVERLAY_PAD
    };

    private Capabilities() { }

    public static boolean isKnown(String name) {
        if (name == null) return false;
        for (String item : ALL) if (item.equals(name)) return true;
        return false;
    }
}
