package tv.wanban.arcade;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;

/**
 * v0.4.0.7 守门测试：JNI 桥 so 的导出符号必须与 {@code NesCore} 的 Java 包名一致。
 *
 * <p>背景：{@code libwanban_nes.so} 用静态 JNI 命名（{@code Java_<包>_<类>_<方法>}）。
 * 0.4.0.4 阶段 1 把 NesCore 从 {@code tv.wanban.arcade} 搬到 {@code tv.wanban.service.nes}
 * 时没重编 so，导致 0.4.0.6 测试包装机后所有 FC 模拟器游戏报 UnsatisfiedLinkError。
 * 以后谁再搬包、或改了 nes_bridge.c 忘了重编，这个测试会先红。
 */
public class JniSymbolTest {

    private static final String[] NATIVE_METHODS = {
            "create", "load", "runFrame", "setButtons", "setPlayerButtons", "stateSize", "saveState", "loadState",
            "reset", "destroy", "width", "height", "fps", "bindAudio", "sampleRate",
            "setAudioEnabled", "audioFrames"
    };

    @Test public void soExportsSymbolsForCurrentNesCorePackage() throws Exception {
        String nesCore = text("src/main/java/tv/wanban/service/nes/NesCore.java");
        int pkgEnd = nesCore.indexOf(';');
        assertTrue("NesCore.java 应有 package 声明", pkgEnd > 0);
        String pkg = nesCore.substring("package".length(), pkgEnd).trim();
        String prefix = "Java_" + pkg.replace('.', '_') + "_NesCore_";

        byte[] soBytes = bytes("src/main/jniLibs/arm64-v8a/libwanban_nes.so");
        /* ISO-8859-1 是字节到字符的单射映射，用来在二进制里找 ASCII 符号名。 */
        String so = new String(soBytes, StandardCharsets.ISO_8859_1);

        for (String method : NATIVE_METHODS) {
            assertTrue("libwanban_nes.so 缺少 JNI 符号 " + prefix + method,
                    so.contains(prefix + method));
        }
        assertFalse("不应残留旧包名 tv.wanban.arcade 的 JNI 符号",
                so.contains("Java_tv_wanban_arcade_NesCore_"));
    }

    @Test public void bridgeSourceUsesSamePrefixAsSo() throws Exception {
        String nesCore = text("src/main/java/tv/wanban/service/nes/NesCore.java");
        String pkg = nesCore.substring("package".length(), nesCore.indexOf(';')).trim();
        String prefix = "Java_" + pkg.replace('.', '_') + "_NesCore_";
        String bridge = text("src/main/jni/nes_bridge.c");
        for (String method : NATIVE_METHODS) {
            assertTrue("nes_bridge.c 缺少导出函数 " + prefix + method,
                    bridge.contains(prefix + method));
        }
    }

    /* ---------------- 工具 ---------------- */

    private static File find(String path) {
        for (String base : new String[] {"", "app/"}) {
            File f = new File(base + path);
            if (f.exists()) return f;
        }
        throw new IllegalStateException("找不到文件：" + path);
    }

    private static String text(String path) throws Exception {
        return new String(Files.readAllBytes(find(path).toPath()), StandardCharsets.UTF_8);
    }

    private static byte[] bytes(String path) throws Exception {
        return Files.readAllBytes(find(path).toPath());
    }
}
