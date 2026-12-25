package tv.wanban.arcade;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/**
 * v0.5.2.3：长时间无交互时跟随系统自动休眠。
 *
 * <p>根因是宿主两个 Activity 在 {@code onCreate} 里无条件给窗口加常亮标志，
 * 系统自己的自动休眠 / 屏保计时永远不会触发。修复口径是「应用不申请常亮」：
 * 遥控器 / 键盘 / 实体手柄都是系统级输入，会刷新系统无操作计时；长时间没操作时
 * 由系统按用户配置的休眠时间熄屏或进入屏保。
 *
 * <p>这组断言锁死两点：源码里不得再出现任何常亮或 WakeLock 申请；大厅与网页容器
 * 两个 Activity 的窗口标志都不能把屏幕钉住。
 */
public class V0523ScreenSleepTest {

    private static final String MAIN_JAVA = "src/main/java";
    private static final String MAIN_RES = "src/main/res";
    private static final String MANIFEST = "src/main/AndroidManifest.xml";

    /** 任何会让屏幕常亮 / 持锁的 API 关键字。 */
    private static final String[] AWAKE_TOKENS = {
            "KEEP_SCREEN_ON",
            "keepScreenOn",
            "setKeepScreenOn",
            "newWakeLock",
            "PARTIAL_WAKE_LOCK",
            "FULL_WAKE_LOCK",
            "SCREEN_DIM_WAKE_LOCK",
            "SCREEN_BRIGHT_WAKE_LOCK",
            "PROXIMITY_SCREEN_OFF_WAKE_LOCK"
    };

    @Test public void mainActivityNoLongerKeepsScreenOn() {
        String body = read("src/main/java/tv/wanban/arcade/MainActivity.java");
        assertNoAwakeApis("MainActivity", body);
        assertFalse("大厅不得再给窗口加常亮标志", body.contains("addFlags("));
        assertTrue("大厅仍是沉浸全屏入口", body.contains("SYSTEM_UI_FLAG_FULLSCREEN"));
    }

    @Test public void webGameActivityNoLongerKeepsScreenOn() {
        String body = read("src/main/java/tv/wanban/arcade/WebGameActivity.java");
        assertNoAwakeApis("WebGameActivity", body);
        assertFalse("网页容器不得再给窗口加常亮标志", body.contains("addFlags("));
        assertTrue("网页容器仍保留沉浸式/加载入口", body.contains("WebView"));
    }

    @Test public void noMainSourceAppliesWakeLockOrKeepScreenOn() {
        List<String> offenders = new ArrayList<>();
        for (File file : javaFiles(new File("app/" + MAIN_JAVA))) {
            String text = readFile(file);
            for (String token : AWAKE_TOKENS) {
                if (text.contains(token)) {
                    offenders.add(file.getPath() + " -> " + token);
                }
            }
        }
        assertTrue("宿主不得再申请常亮或 WakeLock：" + offenders, offenders.isEmpty());
    }

    @Test public void manifestAndResourcesDoNotForceKeepScreenOn() {
        List<String> offenders = new ArrayList<>();
        checkXml(new File("app/" + MANIFEST), offenders);
        File res = new File("app/" + MAIN_RES);
        if (res.isDirectory()) {
            for (File file : xmlFiles(res)) {
                checkXml(file, offenders);
            }
        }
        assertTrue("清单/资源里不得写 keepScreenOn：" + offenders, offenders.isEmpty());
    }

    private static void checkXml(File file, List<String> offenders) {
        if (!file.isFile()) return;
        String text = readFile(file);
        for (String token : new String[] {"keepScreenOn", "KEEP_SCREEN_ON"}) {
            if (text.contains(token)) offenders.add(file.getPath() + " -> " + token);
        }
    }

    private static void assertNoAwakeApis(String label, String body) {
        for (String token : AWAKE_TOKENS) {
            assertFalse(label + " 不得再出现 " + token, body.contains(token));
        }
    }

    private static List<File> javaFiles(File root) {
        List<File> out = new ArrayList<>();
        collect(root, ".java", out);
        return out;
    }

    private static List<File> xmlFiles(File root) {
        List<File> out = new ArrayList<>();
        collect(root, ".xml", out);
        return out;
    }

    private static void collect(File f, String suffix, List<File> out) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File child : children) collect(child, suffix, out);
            }
        } else if (f.isFile() && f.getName().endsWith(suffix)) {
            out.add(f);
        }
    }

    private static String read(String relative) {
        for (String base : new String[] {"", "app/"}) {
            File f = new File(base + relative);
            if (f.isFile()) return readFile(f);
        }
        throw new IllegalStateException("找不到源文件：" + relative);
    }

    private static String readFile(File f) {
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("读不了 " + f, e);
        }
    }
}
