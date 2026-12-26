package tv.wanban.service.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;

/**
 * v0.5.3.2：测试线更新报错修复（Beta 响应截断导致 parseList() 返回 null）纯逻辑回归。
 *
 * <p>覆盖：完整 Beta 响应（约 140KB / 30 条）、128KB 截断响应、超限响应、空列表、
 * 无 APK、Content-Length 预检、checkNow() 失败不写 PREF_LAST_CHECK 且不重复解析同一 body。
 */
public final class UpdateCenterFetchTest {

    private static final String CENTER = "app/src/main/java/tv/wanban/service/update/UpdateCenter.java";
    private static final String UPDATER = "app/src/main/java/tv/wanban/service/update/GitHubUpdater.java";

    private static String read(String path) {
        for (String base : new String[] {"", "../"}) {
            File f = new File(base + path);
            if (f.isFile()) {
                try {
                    return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        throw new IllegalStateException("找不到源文件：" + path);
    }

    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue("源码里找不到方法：" + signature, start >= 0);
        int open = source.indexOf('{', start);
        int depth = 0;
        for (int i = open; i < source.length(); i++) {
            char ch = source.charAt(i);
            if (ch == '{') depth++;
            else if (ch == '}') {
                depth--;
                if (depth == 0) return source.substring(open, i + 1);
            }
        }
        throw new IllegalStateException("方法没有闭合：" + signature);
    }

    /** 构造一条带大 body 的 release JSON（模拟 GitHub 长更新说明）。 */
    private static String release(String tag, boolean prerelease, boolean withApk, int bodyChars) {
        StringBuilder body = new StringBuilder();
        while (body.length() < bodyChars) body.append("- 修复测试线更新报错与直播入口相关说明\n");
        return "{"
                + "\"tag_name\":\"" + tag + "\","
                + "\"prerelease\":" + prerelease + ","
                + "\"draft\":false,"
                + "\"published_at\":\"2026-12-26T10:00:00Z\","
                + "\"body\":\"" + body.toString().replace("\n", "\\n") + "\","
                + "\"assets\":[" + (withApk
                ? "{\"name\":\"WanbanTV-arm64-" + tag + "-release.apk\","
                + "\"browser_download_url\":\"https://example.com/" + tag + ".apk\",\"size\":1280000}"
                : "") + "]"
                + "}";
    }

    /** 约 140KB 的真实量级 Beta 列表（30 条，最高版本排在第 25 条，验证不能只取前 10 条）。 */
    private static String fullBetaResponse() {
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < 30; i++) {
            if (i > 0) out.append(',');
            String tag = i == 25 ? "v0.5.3.2" : "v0.5.2." + (i + 1);
            out.append(release(tag, true, true, 4200));
        }
        return out.append(']').toString();
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    @Test public void maxBodyIsRaisedToEnoughForBetaList() throws Exception {
        String center = read(CENTER);
        assertTrue("MAX_BODY 至少 512KB", center.contains("MAX_BODY = 512 * 1024")
                || center.contains("MAX_BODY = 1024 * 1024"));
        assertEquals(1024 * 1024, UpdateCenter.MAX_BODY);
        String updater = read(UPDATER);
        assertTrue("per_page 保持 30，不靠降到 10 掩盖问题",
                updater.contains("releases?per_page=30"));
    }

    @Test public void fullBetaResponseParsesHighestVersion() {
        String json = fullBetaResponse();
        assertTrue("样本量级接近真实 Beta 响应（>128KB）", bytes(json).length > 128 * 1024);
        UpdateCenter.FetchResult fetched = UpdateCenter.readBody(
                new ByteArrayInputStream(bytes(json)), UpdateCenter.MAX_BODY);
        assertTrue("1MB 上限内完整读取", fetched.ok());
        assertEquals(json, fetched.body);

        UpdateCenter.CheckOutcome outcome = UpdateCenter.CheckOutcome.from(fetched, UpdateChannel.BETA);
        assertTrue("完整 Beta 响应应解析成功", outcome.ok());
        assertEquals("按版本号取最大，不依赖 GitHub 创建时间排序", "0.5.3.2", outcome.info.version);
        assertTrue(outcome.info.hasApk());
    }

    @Test public void truncated128KbResponseIsReportedAsParseFailureNotTooLarge() {
        String truncated = fullBetaResponse().substring(0, 128 * 1024);
        UpdateCenter.FetchResult fetched = UpdateCenter.readBody(
                new ByteArrayInputStream(bytes(truncated)), UpdateCenter.MAX_BODY);
        assertTrue("128KB 未达 1MB 上限，能读完但缺闭合 ]", fetched.ok());
        UpdateCenter.CheckOutcome outcome = UpdateCenter.CheckOutcome.from(fetched, UpdateChannel.BETA);
        assertFalse("截断响应不能被当成有效更新信息", outcome.ok());
        assertEquals("旧 128KB 截断对应的症状是解析失败", UpdateCenter.TEXT_PARSE_FAILED, outcome.error);
        assertFalse("也不能误报成响应过大", outcome.error.contains("过大"));
    }

    @Test public void overLimitResponseReportsTooLargeWithoutParsing() {
        byte[] big = new byte[UpdateCenter.MAX_BODY + 1024];
        java.util.Arrays.fill(big, (byte) 'x');
        UpdateCenter.FetchResult fetched = UpdateCenter.readBody(
                new ByteArrayInputStream(big), UpdateCenter.MAX_BODY);
        assertFalse("超限必须显式失败，不静默 break", fetched.ok());
        assertEquals(UpdateCenter.TEXT_TOO_LARGE, fetched.error);
        assertNull(fetched.body);
        assertEquals(UpdateCenter.TEXT_TOO_LARGE,
                UpdateCenter.CheckOutcome.from(fetched, UpdateChannel.BETA).error);
        assertEquals("Content-Length 预检也能识别超限", UpdateCenter.TEXT_TOO_LARGE,
                UpdateCenter.checkContentLength(UpdateCenter.MAX_BODY + 1L, UpdateCenter.MAX_BODY));
        assertNull("Content-Length 在额度内放行（仍由读取兜底）",
                UpdateCenter.checkContentLength(UpdateCenter.MAX_BODY, UpdateCenter.MAX_BODY));
    }

    @Test public void exactLimitResponseIsAccepted() {
        String base = "[]";
        byte[] padded = new byte[UpdateCenter.MAX_BODY];
        System.arraycopy(bytes(base), 0, padded, 0, base.length());
        java.util.Arrays.fill(padded, base.length(), padded.length, (byte) ' ');
        UpdateCenter.FetchResult fetched = UpdateCenter.readBody(
                new ByteArrayInputStream(padded), UpdateCenter.MAX_BODY);
        assertTrue("刚好读满上限且随后 EOF，不误判超限", fetched.ok());
        assertEquals(UpdateCenter.TEXT_EMPTY_LIST,
                UpdateCenter.CheckOutcome.from(fetched, UpdateChannel.BETA).error);
    }

    @Test public void emptyListIsDistinguishedFromParseFailure() {
        UpdateCenter.CheckOutcome empty = UpdateCenter.CheckOutcome.from(
                UpdateCenter.FetchResult.ok("[]"), UpdateChannel.BETA);
        assertFalse(empty.ok());
        assertEquals(UpdateCenter.TEXT_EMPTY_LIST, empty.error);

        UpdateCenter.CheckOutcome garbage = UpdateCenter.CheckOutcome.from(
                UpdateCenter.FetchResult.ok("{\"message\":\"rate limit\"}"), UpdateChannel.BETA);
        assertEquals(UpdateCenter.TEXT_PARSE_FAILED, garbage.error);

        UpdateCenter.CheckOutcome network = UpdateCenter.CheckOutcome.from(
                UpdateCenter.FetchResult.fail(GitHubUpdater.TEXT_FAILED), UpdateChannel.BETA);
        assertEquals("网络失败与解析失败分开", GitHubUpdater.TEXT_FAILED, network.error);
    }

    @Test public void releaseWithoutApkFailsParsing() {
        String list = "[" + release("v0.5.3.2", true, false, 120) + "]";
        UpdateCenter.CheckOutcome outcome = UpdateCenter.CheckOutcome.from(
                UpdateCenter.FetchResult.ok(list), UpdateChannel.BETA);
        assertFalse("没有 APK 资源不能算可用更新", outcome.ok());
        assertEquals(UpdateCenter.TEXT_PARSE_FAILED, outcome.error);
    }

    @Test public void checkNowOnlyWritesLastCheckAfterSuccess() {
        String center = read(CENTER);
        assertFalse("fetch 不再静默 break 截断响应", center.contains("if (out.size() >= MAX_BODY) break;"));
        assertTrue("超限走显式错误文案", center.contains(UpdateCenter.TEXT_TOO_LARGE));

        String checkNow = methodBody(center, "public boolean checkNow()");
        int failBranch = checkNow.indexOf("if (!outcome.ok())");
        int successWrite = checkNow.indexOf("PREF_LAST_CHECK");
        int failWrite = checkNow.indexOf("PREF_LAST_FAIL");
        assertTrue("先判失败分支", failBranch >= 0);
        assertTrue("成功解析后才写 PREF_LAST_CHECK", successWrite > failBranch);
        assertTrue("失败分支写独立的 PREF_LAST_FAIL", failWrite > failBranch && failWrite < successWrite);
        assertTrue("失败不调用 cacheCurrentVersionBody",
                checkNow.lastIndexOf("cacheCurrentVersionBody(") > successWrite);

        String launch = methodBody(center, "public void checkIfDueOnLaunch()");
        assertTrue("自动检查受失败退避保护", launch.contains("failedRecently()"));
        assertTrue("退避只查 PREF_LAST_FAIL",
                methodBody(center, "boolean failedRecently()").contains("PREF_LAST_FAIL"));

        String cache = methodBody(center, "private void cacheCurrentVersionBody(");
        assertFalse("不再对同一份 body 重复 parseList", cache.contains("parseList("));
        assertTrue("直接复用已解析的 ReleaseInfo", cache.contains("parsedLatest.version"));
    }
}
