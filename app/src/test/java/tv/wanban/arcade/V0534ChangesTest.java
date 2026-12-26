package tv.wanban.arcade;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;

/** v0.5.3.4 测试包：我的 / 市场统一图标卡去掉块与图标的内描边。 */
public final class V0534ChangesTest {

    @Test public void unifiedCardDropsInnerStrokes() throws Exception {
        String view = read("src/main/java/tv/wanban/core/hall/ArcadeView.java");
        assertFalse("背景块 1px overlay/white @12% 内描边已去掉",
                view.contains("alpha(Colors.OVERLAY_WHITE, 12f)"));
        assertFalse("图标 1px overlay/white @20% 内描边已去掉",
                view.contains("alpha(Colors.OVERLAY_WHITE, 20f)"));
        String card = methodBody(view, "private void drawUnifiedCardAt(");
        assertTrue("背景块纯色填充保留", card.contains("c.drawRoundRect(x, y, x + w, y + h, r, r, p)"));
        assertTrue("图标仍走圆角裁切", card.contains("drawBitmapInRoundRect("));
        assertTrue("焦点外描边保留", card.contains("FOCUS_STROKE"));
        assertTrue("焦点色仍是 brand/primary", card.contains("p.setColor(Colors.BRAND_PRIMARY)"));
        assertFalse("网格卡内不再有任何内描边绘制", card.contains("OVERLAY_WHITE"));
    }

    private static String read(String path) throws Exception {
        for (String base : new String[] {"", "app/"}) {
            File f = new File(base + path);
            if (f.isFile()) return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        }
        throw new IllegalStateException("找不到源文件：" + path);
    }

    private static String methodBody(String source, String signature) {
        int from = source.indexOf(signature);
        if (from < 0) throw new IllegalStateException("找不到方法：" + signature);
        int depth = 0;
        for (int i = source.indexOf('{', from); i < source.length(); i++) {
            char ch = source.charAt(i);
            if (ch == '{') depth++;
            else if (ch == '}' && --depth == 0) return source.substring(from, i + 1);
        }
        throw new IllegalStateException("方法未闭合：" + signature);
    }
}
