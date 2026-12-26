package tv.wanban.service.update;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * v0.2.6.8（1220 反馈 2）：设置页「检查更新」改成真去 GitHub 查最新 release。
 *
 * <p>反馈原文：0.2.6 已经发到 GitHub 了，可 0.2.5.8 里点检查更新还是说「已是最新」。
 * 原因是老实现里压根没联网，只硬编码了一句提示。这里补上真实请求：
 *
 * <ul>
 *   <li>只查不装：拿到 tag_name 只用来出提示，不跳转、不开浏览器、不下载。</li>
 *   <li>失败绝不冒充最新：网络异常 / 解析不出 tag 一律返回 {@link Result#failed()}，
 *       由调用方显示「网络异常，请稍后重试」，不允许退回「已是最新」。</li>
 *   <li>版本比较是纯函数（{@link #parse} / {@link #compareDigits}），可脱离网络单测。</li>
 *   <li>请求跑在单线程池里，同一时刻只允许一次在途检查，重复按 OK 不叠加线程。</li>
 * </ul>
 */
public final class GitHubUpdater {
    public static final String LATEST_URL = "https://api.github.com/repos/Qign/wanban-tv/releases/latest";
    /**
     * Beta 通道查 releases 列表：GitHub 的 latest 接口会排除 Pre-release，列表接口不会。
     * per_page 保持 30：列表按创建时间排序而非版本号排序，降为 10 会漏掉版本号最大的 prerelease；
     * 响应体积由 {@link UpdateCenter#MAX_BODY}（1MB）兜底，超限显式报错而非静默截断。
     */
    public static final String RELEASES_URL = "https://api.github.com/repos/Qign/wanban-tv/releases?per_page=30";
    static final String TEXT_CHECKING = "正在检查更新…";
    public static final String TEXT_FAILED = "网络异常，请稍后重试";

    /** GitHub 偶尔抽风，6 秒还不回就当失败，别让用户干等。 */
    private static final int TIMEOUT_MS = 6000;
    /** release JSON 一般几 KB，给 64KB 上限，避免异常响应把内存撑爆。 */
    static final int MAX_BODY = 64 * 1024;
    static final String USER_AGENT = "WanbanTV-Android";

    interface Callback {
        /** 结果可能来自后台线程，调用方要自己 post 回 UI。 */
        void onResult(Result result);
    }

    /** 一次检查的结论：失败 / 有新版 / 已是最新。 */
    public static final class Result {
        public final boolean failed;
        public final boolean newer;
        /** 远端版本号，已去掉开头的 v，例如 {@code 0.2.6}；失败时为 null。 */
        public final String version;

        private Result(boolean failed, boolean newer, String version) {
            this.failed = failed;
            this.newer = newer;
            this.version = version;
        }

        public static Result failed() { return new Result(true, false, null); }

        static Result newer(String version) { return new Result(false, true, version); }

        static Result latest(String version) { return new Result(false, false, version); }

        /** 用远端 tag 和本地版本号算出结论；任一侧解析不出来都算失败。 */
        public static Result of(String localVersion, String tag) {
            int[] remote = parse(tag);
            int[] local = parse(localVersion);
            if (remote == null || local == null) return failed();
            String shown = display(tag);
            if (shown == null) return failed();
            return compareDigits(remote, local) > 0 ? newer(shown) : latest(shown);
        }
    }

    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final AtomicBoolean running = new AtomicBoolean(false);

    /**
     * 发起一次检查。
     *
     * @return true = 已经排队发请求；false = 上一次还没回来，本次按键忽略（不叠加线程）
     */
    boolean check(final String localVersion, final Callback callback) {
        if (callback == null) return false;
        if (!running.compareAndSet(false, true)) return false;
        pool.execute(new Runnable() {
            @Override public void run() {
                Result result;
                try {
                    result = fetch(localVersion);
                } catch (Throwable error) {
                    result = Result.failed();
                }
                running.set(false);
                callback.onResult(result);
            }
        });
        return true;
    }

    /** 按通道挑检查地址：正式版只看 latest，Beta 看列表（含 Pre-release）。 */
    public static String checkUrl(UpdateChannel channel) {
        return channel == UpdateChannel.BETA ? RELEASES_URL : LATEST_URL;
    }

    /** 按版本号取对应 Release（含当前已安装版本的更新说明，FR-63）。 */
    public static String tagUrl(String version) {
        String v = version == null ? "" : version.trim();
        if (v.startsWith("v")) v = v.substring(1);
        return "https://api.github.com/repos/Qign/wanban-tv/releases/tags/v" + v;
    }

    /** 是否还有一次检查在途。 */
    boolean isChecking() { return running.get(); }

    /** 提示文案：有新版说新版，失败说网络异常，绝不在失败时说「已是最新」。 */
    public static String statusText(String localVersion, Result result) {
        if (result == null || result.failed) return TEXT_FAILED;
        if (result.newer) return "发现新版本 v" + result.version;
        return "当前版本 v" + localVersion + "（已是最新）";
    }

    private static Result fetch(String localVersion) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(LATEST_URL).openConnection();
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return Result.failed();
            return Result.of(localVersion, tagNameOf(readBody(connection.getInputStream())));
        } catch (Exception error) {
            return Result.failed();
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    static String readBody(InputStream in) throws Exception {
        if (in == null) return null;
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int got;
            while ((got = in.read(buffer)) > 0) {
                out.write(buffer, 0, got);
                if (out.size() >= MAX_BODY) break;
            }
            return out.toString("UTF-8");
        } finally {
            in.close();
        }
    }

    /** 从 release JSON 里抠 {@code "tag_name": "v0.2.6"}，抠不到返回 null（视为解析失败）。 */
    public static String tagNameOf(String json) {
        if (json == null) return null;
        int key = json.indexOf("\"tag_name\"");
        if (key < 0) return null;
        int colon = json.indexOf(':', key);
        if (colon < 0) return null;
        int quote = json.indexOf('"', colon + 1);
        if (quote < 0) return null;
        int end = json.indexOf('"', quote + 1);
        if (end < 0) return null;
        String tag = json.substring(quote + 1, end).trim();
        return tag.isEmpty() ? null : tag;
    }

    /** 把 tag / versionName 里的数字段掰开：{@code "v0.2.6"} → {@code [0,2,6]}。 */
    public static int[] parse(String version) {
        if (version == null) return null;
        int start = 0;
        while (start < version.length() && !Character.isDigit(version.charAt(start))) start++;
        if (start >= version.length()) return null;
        int end = start;
        while (end < version.length()
                && (Character.isDigit(version.charAt(end)) || version.charAt(end) == '.')) end++;
        String[] parts = version.substring(start, end).split("\\.", -1);
        if (parts.length == 0) return null;
        int[] digits = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.isEmpty()) return null;
            try {
                digits[i] = Integer.parseInt(part);
            } catch (NumberFormatException bad) {
                return null;
            }
        }
        return digits;
    }

    /** 逐位比较，缺位补 0：远端 0.2.6 对本地 0.2.6.8 判本地更新。 */
    public static int compareDigits(int[] remote, int[] local) {
        if (remote == null || local == null) return 0;
        int count = Math.max(remote.length, local.length);
        for (int i = 0; i < count; i++) {
            int left = i < remote.length ? remote[i] : 0;
            int right = i < local.length ? local[i] : 0;
            if (left != right) return left > right ? 1 : -1;
        }
        return 0;
    }

    /** 对外显示的版本号：去掉开头的 v，并统一成数字段形式。 */
    public static String display(String tag) {
        int[] digits = parse(tag);
        if (digits == null) return null;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < digits.length; i++) {
            if (i > 0) out.append('.');
            out.append(digits[i]);
        }
        return out.toString();
    }
}
