package tv.wanban.core.search;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * v2 搜索页的纯逻辑（规范 §14.10 / DS-07）：关键词缓冲、最近搜索、匹配规则、A–Z 软键盘布局。
 *
 * <p>不碰 Android，单测直接构造。匹配口径（规范 §14.9 待定项的本期落地）：
 * 对条目名称与字符串 id 做不区分大小写的子串匹配；拼音首字母 / 别名 / 模糊容错仍待拍板。
 */
public final class SearchModel {
    /** 最近搜索保留条数（稿面 4 枚）。 */
    public static final int RECENT_MAX = 4;
    /** 首次使用（或最近为空）时的示例 chips（稿面 §14.10 原文）。 */
    public static final String[] DEFAULT_RECENT = {"贪吃蛇", "坦克大战", "音乐播放器", "俄罗斯方块"};

    /** A–Z 26 键软键盘的键序；末行 3 个功能键：删除 / 清空 / 搜索。 */
    public static final int KEY_A = 0;
    public static final int KEY_DELETE = 26;
    public static final int KEY_CLEAR = 27;
    public static final int KEY_SEARCH = 28;
    public static final int KEY_COUNT = 29;
    public static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    /** 软键盘列数。 */
    public static final int KEY_COLS = 10;

    private String query = "";
    private final List<String> recent = new ArrayList<String>();

    public SearchModel() {
        for (String word : DEFAULT_RECENT) recent.add(word);
    }

    /**
     * 从落盘串恢复最近搜索（逗号分隔）；null / 空串 → 退回示例 chips。
     */
    public static SearchModel fromStored(String stored) {
        SearchModel model = new SearchModel();
        if (stored == null || stored.isEmpty()) return model;
        model.recent.clear();
        for (String part : stored.split(",")) {
            String word = part.trim();
            if (!word.isEmpty() && !model.recent.contains(word)) model.recent.add(word);
            if (model.recent.size() >= RECENT_MAX) break;
        }
        if (model.recent.isEmpty()) {
            for (String word : DEFAULT_RECENT) model.recent.add(word);
        }
        return model;
    }

    public String persist() {
        StringBuilder out = new StringBuilder();
        for (String word : recent) {
            if (out.length() > 0) out.append(',');
            out.append(word);
        }
        return out.toString();
    }

    public List<String> recent() { return recent; }

    /** 成功打开某条结果后写入：去重、最近优先、上限 {@link #RECENT_MAX}。 */
    public void addRecent(String keyword) {
        String word = keyword == null ? "" : keyword.trim();
        if (word.isEmpty()) return;
        recent.remove(word);
        recent.add(0, word);
        while (recent.size() > RECENT_MAX) recent.remove(recent.size() - 1);
    }

    public String query() { return query; }

    public void setQuery(String value) {
        query = value == null ? "" : value.trim();
    }

    public void append(char ch) {
        if (ch >= 'a' && ch <= 'z') ch = (char) (ch - 'a' + 'A');
        if (ch >= 'A' && ch <= 'Z') {
            if (query.length() < 24) query = query + ch;
        } else if (ch == ' ' && !query.isEmpty()) {
            query = query + ch;
        }
    }

    public void deleteLast() {
        if (!query.isEmpty()) query = query.substring(0, query.length() - 1);
    }

    public void clear() { query = ""; }

    public boolean hasQuery() { return !query.trim().isEmpty(); }

    /**
     * 匹配规则：条目的名称或 id 不区分大小写包含关键词（空格视为 AND 分片）。
     */
    public static boolean matches(String name, String id, String rawQuery) {
        String q = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return false;
        String haystack = ((name == null ? "" : name) + "\n" + (id == null ? "" : id)).toLowerCase(Locale.ROOT);
        for (String token : q.split("\\s+")) {
            if (!token.isEmpty() && !haystack.contains(token)) return false;
        }
        return true;
    }

    /** 软键盘第 i 个键的文案（A–Z / 删除 / 清空 / 搜索）。 */
    public static String keyLabel(int key) {
        if (key < 0 || key >= KEY_COUNT) return "";
        if (key < 26) return String.valueOf(ALPHABET.charAt(key));
        if (key == KEY_DELETE) return "删除";
        if (key == KEY_CLEAR) return "清空";
        return "搜索";
    }

    /** 键在软键盘里的列（0..9）与行（0..2）。 */
    public static int keyCol(int key) {
        if (key < 10) return key;
        if (key < 20) return key - 10;
        if (key < 26) return key - 20;
        return 6 + (key - 26); // 删除 / 清空 / 搜索 → 第 6、7、8 列
    }

    public static int keyRow(int key) {
        if (key < 10) return 0;
        if (key < 20) return 1;
        return 2;
    }

    /** 同行里第 col 列是否有键；没有返回 -1（末行只有 9 列）。 */
    public static int keyAt(int row, int col) {
        if (col < 0 || col >= KEY_COLS) return -1;
        if (row == 0) return col;
        if (row == 1) return 10 + col;
        if (row == 2) return col <= 5 ? 20 + col : (col <= 8 ? 26 + (col - 6) : -1);
        return -1;
    }

    /**
     * 软键盘方向移动：返回新键号；到边界返回原值。
     * 第 0 行再按上由调用方决定是否回到最近搜索 chips。
     */
    public static int moveKey(int key, int dx, int dy) {
        if (key < 0 || key >= KEY_COUNT) return key;
        int row = keyRow(key), col = keyCol(key);
        int nr = row + dy, nc = col + dx;
        if (dy != 0) {
            if (nr < 0 || nr > 2) return key;
            int target = keyAt(nr, nc);
            if (target < 0 && nr == 2) target = keyAt(2, 8); // 9 列末行 → 落到最后一格
            return target < 0 ? key : target;
        }
        if (dx != 0) {
            int target = keyAt(row, nc);
            if (target < 0 && row == 2 && nc >= 9) target = KEY_SEARCH;
            return target < 0 ? key : target;
        }
        return key;
    }
}
