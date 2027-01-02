package tv.wanban.service.nes;

/** JNI surface of the bundled libretro core. All calls fail soft. */
final class NesCore {
    static final int W = 256;
    static final int H = 240;
    /** File name of the bundled libretro core inside the APK's native lib dir. */
    static final String CORE_SO = "libfceumm_libretro_android.so";

    private static boolean loaded;
    private static boolean unavailable;

    private NesCore() { }

    static synchronized boolean ensureLoaded() {
        if (loaded) return true;
        if (unavailable) return false;
        try {
            System.loadLibrary("wanban_nes");
            loaded = true;
        } catch (Throwable error) {
            unavailable = true;
        }
        return loaded;
    }

    static boolean available() { return loaded; }

    static native boolean create(String corePath, String systemDir, String saveDir);

    static native boolean load(String romPath);

    static native int runFrame(int[] out);

    static native void setButtons(int mask);
    static native void setPlayerButtons(int port, int mask);

    static native int stateSize();

    static native int saveState(byte[] buffer);

    static native boolean loadState(byte[] buffer, int length);

    static native void reset();

    static native void destroy();

    static native int width();

    static native int height();

    static native int fps();

    /** Binds the Java sink that receives interleaved stereo PCM from the core. */
    static native void bindAudio(Object sink);

    /** Sample rate taken from the core av_info; 0 until a ROM is loaded. */
    static native int sampleRate();

    /** Single in-game sound switch, forwarded to the native batch callback. */
    static native void setAudioEnabled(boolean on);

    /** Frames handed to Java since process start (diagnostics only). */
    static native long audioFrames();
}
