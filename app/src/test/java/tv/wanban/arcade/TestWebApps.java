package tv.wanban.arcade;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import tv.wanban.service.web.WebAppConfig;

/**
 * 单测夹具：把应用仓库的 {@code webapps.json} 快照（{@code src/test/resources/webapps.json}）
 * 安装进宿主注册表。在线网页应用已不在宿主内置，需要这四张卡片的用例先在类上调用
 * {@link #install()}（通常写在 {@code @BeforeClass}）。
 */
public final class TestWebApps {
    private static boolean installed;

    private TestWebApps() { }

    public static synchronized void install() {
        if (installed) return;
        try {
            InputStream in = TestWebApps.class.getResourceAsStream("/webapps.json");
            if (in == null) throw new IllegalStateException("missing /webapps.json test resource");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int got;
            while ((got = in.read(buffer)) > 0) out.write(buffer, 0, got);
            in.close();
            String json = new String(out.toByteArray(), StandardCharsets.UTF_8);
            WebAppConfig.install(json, new ArrayList<String>());
            installed = true;
        } catch (Exception error) {
            throw new IllegalStateException("webapps fixture failed: " + error, error);
        }
    }
}
