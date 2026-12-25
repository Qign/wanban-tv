package tv.wanban.service.update;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * v0.4.1：一次 GitHub release 的可展示信息 + 可下载的 APK 资源。
 *
 * <p>沿用 {@link GitHubUpdater} 的「不引第三方 JSON 库、手工抠字段」口径：项目到现在
 * 只有 JUnit 一个测试依赖，为了读 4 个字段引 gson 不值当。解析全部是纯函数，能脱离
 * 网络单测（见 {@code V0401UpdateFlowTest}）。
 */
public final class ReleaseInfo {
    /** 原始 tag，例如 {@code v0.4.1}。 */
    final String tag;
    /** 去掉前缀 v 的版本号，例如 {@code 0.4.1}。 */
    public final String version;
    /** 发布日期 {@code 2026-12-18}；拿不到就是空串。 */
    public final String publishedDate;
    /** 更新说明预览，最多 3 条（设计稿新版本卡片正好三行）。 */
    public final List<String> notes;
    /** GitHub Release body 原文（FR-63 完整更新说明来源），无则空串。 */
    public final String body;
    /** 完整说明解析后的分节标题与条目（不截断）；空列表表示无完整说明。 */
    public final List<NoteLine> noteLines;
    /** APK 直链（browser_download_url）。 */
    public final String apkUrl;
    /** APK 字节数；拿不到是 0。 */
    public final long apkSize;
    /** 这条 release 属于哪条通道，只用于卡片上的通道标签。 */
    final UpdateChannel channel;
    /** 是否是 GitHub 上勾了 Pre-release 的测试包。 */
    public final boolean prerelease;

    /** 更新说明最多展示三条，多的截掉，避免卡片被文案撑爆。 */
    public static final int MAX_NOTES = 3;

    private ReleaseInfo(String tag, String version, String publishedDate, List<String> notes,
            String body, List<NoteLine> noteLines, String apkUrl, long apkSize,
            UpdateChannel channel, boolean prerelease) {
        this.tag = tag;
        this.version = version;
        this.publishedDate = publishedDate;
        this.notes = Collections.unmodifiableList(notes);
        this.body = body == null ? "" : body;
        this.noteLines = Collections.unmodifiableList(
                noteLines == null ? new ArrayList<NoteLine>() : noteLines);
        this.apkUrl = apkUrl;
        this.apkSize = apkSize;
        this.channel = channel == null ? UpdateChannel.STABLE : channel;
        this.prerelease = prerelease;
    }

    /** 完整说明里的一行：header=true 为分节标题，false 为条目。 */
    public static final class NoteLine {
        public final boolean header;
        public final String text;

        public NoteLine(boolean header, String text) {
            this.header = header;
            this.text = text == null ? "" : text;
        }
    }

    /** 给单测/预览用的构造入口。 */
    public static ReleaseInfo of(String version, String publishedDate, List<String> notes,
            String apkUrl, long apkSize, UpdateChannel channel) {
        return of(version, publishedDate, notes, "", apkUrl, apkSize, channel);
    }

    /** 带原文 body 的构造入口（含完整分节）。 */
    public static ReleaseInfo of(String version, String publishedDate, List<String> notes,
            String body, String apkUrl, long apkSize, UpdateChannel channel) {
        List<String> safe = notes == null ? new ArrayList<String>() : new ArrayList<String>(notes);
        List<NoteLine> lines = parseBodyLines(body);
        if (lines.isEmpty()) {
            for (String note : safe) {
                if (note != null && !note.trim().isEmpty()) lines.add(new NoteLine(false, note.trim()));
            }
        }
        String rawBody = body == null || body.isEmpty() ? joinNotes(safe) : body;
        return new ReleaseInfo("v" + version, version, publishedDate == null ? "" : publishedDate,
                trimNotes(safe), rawBody, lines, apkUrl == null ? "" : apkUrl,
                Math.max(0L, apkSize), channel, false);
    }

    private static String joinNotes(List<String> notes) {
        StringBuilder out = new StringBuilder();
        for (String note : notes) {
            if (note == null || note.trim().isEmpty()) continue;
            if (out.length() > 0) out.append('\n');
            out.append("- ").append(note.trim());
        }
        return out.toString();
    }

    /**
     * 解析单个 release JSON；只要缺少版本号或 APK 资源就返回 null（调用方按「解析失败」处理，
     * 绝不静默退回「已是最新」——那是 0.2.6 之前的老毛病）。
     */
    public static ReleaseInfo parse(String json, UpdateChannel channel) {
        if (json == null) return null;
        String tag = GitHubUpdater.tagNameOf(json);
        String version = GitHubUpdater.display(tag);
        if (version == null) return null;
        boolean pre = boolValue(json, "prerelease");
        String published = stringValue(json, "published_at");
        String date = published != null && published.length() >= 10 ? published.substring(0, 10) : "";
        Asset asset = apkAsset(json);
        if (asset == null) return null;
        String rawBody = stringValue(json, "body");
        List<NoteLine> lines = parseBodyLines(rawBody);
        List<String> preview = notes(stringValue(json, "body"), lines);
        return new ReleaseInfo(tag, version, date, trimNotes(preview), rawBody, lines,
                asset.url, asset.size, pre ? UpdateChannel.BETA : UpdateChannel.STABLE, pre);
    }

    /** 非空条目总数（不含分节标题），供「共 N 条 · 仅展示前 3 条」。 */
    public int noteItemCount() {
        int n = 0;
        for (NoteLine line : noteLines) if (!line.header && !line.text.isEmpty()) n++;
        return n;
    }

    /** 前 3 条要点（卡片预览用；优先取 noteLines 里的条目，超长以 … 截断）。 */
    public List<String> previewNotes() {
        List<String> out = new ArrayList<String>();
        for (NoteLine line : noteLines) {
            if (line.header || line.text.isEmpty()) continue;
            out.add(clipNote(line.text));
            if (out.size() >= MAX_NOTES) break;
        }
        if (out.isEmpty()) return notes;
        return out;
    }

    private static String clipNote(String text) {
        return text.length() > NOTE_MAX_CHARS ? text.substring(0, NOTE_MAX_CHARS) + "…" : text;
    }

    /**
     * 解析 GitHub releases 列表（{@code /releases} 返回的 JSON 数组）。
     *
     * <p>列表里会同时有正式版、Pre-release 和草稿，挑选口径：
     * <ul>
     *   <li>草稿（{@code draft:true}）任何通道都不要；</li>
     *   <li>正式版通道跳过 {@code prerelease:true}；Beta 通道两者都参与；</li>
     *   <li>按版本号取最大的那条；同号时优先正式版，没有可用的返回 null。</li>
     * </ul>
     * 解析不出数组（例如接口返回了错误对象）也返回 null，由调用方按失败处理。
     */
    public static ReleaseInfo parseList(String json, UpdateChannel channel) {
        if (json == null) return null;
        int open = json.indexOf('[');
        if (open < 0) return null;
        String block = arrayBlock(json, open);
        if (block == null) return null;
        boolean allowPrerelease = channel == UpdateChannel.BETA;
        ReleaseInfo best = null;
        for (String object : objects(block)) {
            if (boolValue(object, "draft")) continue;
            if (!allowPrerelease && boolValue(object, "prerelease")) continue;
            ReleaseInfo info = parse(object, channel);
            if (info == null) continue;
            if (best == null) {
                best = info;
                continue;
            }
            int compare = GitHubUpdater.compareDigits(GitHubUpdater.parse(info.version),
                    GitHubUpdater.parse(best.version));
            if (compare > 0 || (compare == 0 && best.prerelease && !info.prerelease)) {
                best = info;
            }
        }
        return best;
    }

    public boolean hasApk() {
        return apkUrl != null && !apkUrl.isEmpty();
    }

    /** 卡片标题：「v0.4.1  ·  正式版」。 */
    public String versionLabel() {
        return "v" + version + "  ·  " + channel.label();
    }

    public UpdateChannel channel() { return channel; }

    public String channelLabel() { return channel.label(); }

    /* ---------------- 解析辅助（全部纯函数） ---------------- */

    private static final class Asset {
        final String name;
        final String url;
        final long size;

        Asset(String name, String url, long size) {
            this.name = name;
            this.url = url;
            this.size = size;
        }
    }

    /** 在 assets 数组里挑 APK：优先 arm64，其次任意 .apk。 */
    private static Asset apkAsset(String json) {
        int keyAt = json.indexOf("\"assets\"");
        if (keyAt < 0) return null;
        int open = json.indexOf('[', keyAt);
        if (open < 0) return null;
        String block = arrayBlock(json, open);
        if (block == null) return null;
        Asset best = null;
        for (String object : objects(block)) {
            String name = stringValue(object, "name");
            String url = stringValue(object, "browser_download_url");
            if (name == null || url == null || url.isEmpty()) continue;
            String lower = name.toLowerCase(java.util.Locale.US);
            if (!lower.endsWith(".apk")) continue;
            Asset asset = new Asset(name, url, longValue(object, "size"));
            if (lower.contains("arm64")) return asset;
            if (best == null) best = asset;
        }
        return best;
    }

    /** 从 open 处的 '[' 找到配对的 ']'，返回中间内容（跳过字符串里的括号）。 */
    private static String arrayBlock(String json, int open) {
        int depth = 0;
        boolean inString = false;
        for (int i = open; i < json.length(); i++) {
            char ch = json.charAt(i);
            if (inString) {
                if (ch == '\\') i++;
                else if (ch == '"') inString = false;
                continue;
            }
            if (ch == '"') {
                inString = true;
            } else if (ch == '[') {
                depth++;
            } else if (ch == ']') {
                depth--;
                if (depth == 0) return json.substring(open + 1, i);
            }
        }
        return null;
    }

    /** 把数组内容切成一个个 {...} 对象（按花括号深度，忽略字符串内的花括号）。 */
    private static List<String> objects(String block) {
        List<String> out = new ArrayList<String>();
        int depth = 0;
        int start = -1;
        boolean inString = false;
        for (int i = 0; i < block.length(); i++) {
            char ch = block.charAt(i);
            if (inString) {
                if (ch == '\\') i++;
                else if (ch == '"') inString = false;
                continue;
            }
            if (ch == '"') {
                inString = true;
            } else if (ch == '{') {
                if (depth == 0) start = i;
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth == 0 && start >= 0) {
                    out.add(block.substring(start, i + 1));
                    start = -1;
                }
            }
        }
        return out;
    }

    /** 抠 {@code "key": "value"}，处理常见转义；抠不到返回 null。 */
    static String stringValue(String json, String key) {
        if (json == null || key == null) return null;
        String needle = "\"" + key + "\"";
        int keyAt = json.indexOf(needle);
        if (keyAt < 0) return null;
        int colon = json.indexOf(':', keyAt + needle.length());
        if (colon < 0) return null;
        int quote = json.indexOf('"', colon + 1);
        if (quote < 0) return null;
        StringBuilder out = new StringBuilder();
        for (int i = quote + 1; i < json.length(); i++) {
            char ch = json.charAt(i);
            if (ch == '\\') {
                if (i + 1 >= json.length()) break;
                char esc = json.charAt(++i);
                if (esc == 'n') out.append('\n');
                else if (esc == 'r') out.append('\r');
                else if (esc == 't') out.append('\t');
                else if (esc == 'u' && i + 4 < json.length()) {
                    try {
                        out.append((char) Integer.parseInt(json.substring(i + 1, i + 5), 16));
                        i += 4;
                    } catch (NumberFormatException bad) {
                        return null;
                    }
                } else out.append(esc);
                continue;
            }
            if (ch == '"') return out.toString();
            out.append(ch);
        }
        return null;
    }

    /** 抠 {@code "key": true/false}；抠不到返回 false（GitHub 缺省即不是草稿/预发布）。 */
    static boolean boolValue(String json, String key) {
        if (json == null || key == null) return false;
        String needle = "\"" + key + "\"";
        int keyAt = json.indexOf(needle);
        if (keyAt < 0) return false;
        int colon = json.indexOf(':', keyAt + needle.length());
        if (colon < 0) return false;
        int i = colon + 1;
        while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
        return json.startsWith("true", i);
    }

    static long longValue(String json, String key) {
        if (json == null || key == null) return 0L;
        String needle = "\"" + key + "\"";
        int keyAt = json.indexOf(needle);
        if (keyAt < 0) return 0L;
        int colon = json.indexOf(':', keyAt + needle.length());
        if (colon < 0) return 0L;
        int i = colon + 1;
        while (i < json.length() && !Character.isDigit(json.charAt(i))) {
            if (json.charAt(i) == '-' ) return 0L;
            i++;
        }
        int start = i;
        while (i < json.length() && Character.isDigit(json.charAt(i))) i++;
        if (i <= start) return 0L;
        try {
            return Long.parseLong(json.substring(start, i));
        } catch (NumberFormatException bad) {
            return 0L;
        }
    }

    /**
     * release body 里挑前几条有意义的行做更新说明。
     *
     * <p>GitHub 的 body 常是 markdown：去掉列表符号/标题井号，空行跳过，最多三条，
     * 单条超长截到 {@link #NOTE_MAX_CHARS} 字，避免遥控器上出现半屏长句。
     */
    static final int NOTE_MAX_CHARS = 46;

    static List<String> notes(String body) {
        return notes(body, parseBodyLines(body));
    }

    private static List<String> notes(String body, List<NoteLine> parsed) {
        List<String> out = new ArrayList<String>();
        for (NoteLine line : parsed) {
            if (line.header || line.text.isEmpty()) continue;
            out.add(clipNote(line.text));
            if (out.size() >= MAX_NOTES) break;
        }
        if (!out.isEmpty()) return out;
        if (body == null) return out;
        for (String raw : body.replace("\r", "").split("\n")) {
            if (raw == null) continue;
            String line = cleanLine(raw);
            if (line.isEmpty()) continue;
            out.add(clipNote(line));
            if (out.size() >= MAX_NOTES) break;
        }
        return out;
    }

    /** 把 GitHub Release body 拆成「分节标题 + 完整条目」序列（不截断条目）。 */
    public static List<NoteLine> parseBodyLines(String body) {
        List<NoteLine> out = new ArrayList<NoteLine>();
        if (body == null || body.trim().isEmpty()) return out;
        for (String raw : body.replace("\r", "").split("\n")) {
            if (raw == null) continue;
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("![") || line.startsWith("[![")
                    || "---".equals(line)) continue;
            if (line.startsWith("#")) {
                String h = line.replaceFirst("^#+\\s*", "").trim();
                if (!h.isEmpty()) out.add(new NoteLine(true, cleanInline(h)));
                continue;
            }
            if ((line.startsWith("**") && line.endsWith("**") && line.length() > 4)) {
                String h = cleanInline(line);
                if (!h.isEmpty()) out.add(new NoteLine(true, h));
                continue;
            }
            String item = cleanLine(line);
            if (!item.isEmpty()) out.add(new NoteLine(false, item));
        }
        return out;
    }

    private static String cleanInline(String text) {
        return text == null ? "" : text.replace("**", "").replace("`", "").trim();
    }

    private static String cleanLine(String raw) {
        String line = raw.trim();
        while (line.startsWith("-") || line.startsWith("*") || line.startsWith("#")
                || line.startsWith(">") || line.startsWith("+")) {
            line = line.substring(1).trim();
        }
        if (line.isEmpty() || line.startsWith("![") || line.startsWith("[![")) return "";
        return cleanInline(line);
    }

    private static List<String> trimNotes(List<String> notes) {
        List<String> out = new ArrayList<String>();
        if (notes != null) {
            for (String note : notes) {
                if (note == null || note.trim().isEmpty()) continue;
                out.add(note.trim());
                if (out.size() >= MAX_NOTES) break;
            }
        }
        return out;
    }
}
