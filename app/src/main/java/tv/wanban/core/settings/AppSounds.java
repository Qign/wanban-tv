package tv.wanban.core.settings;
import android.content.SharedPreferences;
/** Persistent game sound choices; music and live media retain their own controls. */
public final class AppSounds {
    public static final int FC=0, DEX=1, H5=2;
    private static final String[] KEYS={"sound_fc", "sound_dex", "sound_h5"};
    public static final String[] TITLES={"FC 游戏声音", "小应用音效", "H5 应用声音"};
    public static final String[] DESCRIPTIONS={"所有 FC 游戏的音乐与音效", "Java 小应用的短音效与语音", "打包 H5 的音乐与音效"};
    private AppSounds() {}
    public static boolean enabled(SharedPreferences prefs,int category) {
        return prefs.getBoolean(KEYS[category],category==H5||prefs.getBoolean("sound_on",false));
    }
    public static void set(SharedPreferences prefs,int category,boolean enabled) {
        prefs.edit().putBoolean(KEYS[category],enabled).apply();
    }
}
