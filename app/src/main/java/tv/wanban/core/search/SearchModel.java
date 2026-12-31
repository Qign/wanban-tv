package tv.wanban.core.search;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 搜索页的纯逻辑：关键词缓冲、最近搜索、拼音首字母匹配、左侧多行软键盘布局与左右穿透映射。
 *
 * <p>键盘布局（0.5.2.5 反馈 6）：左侧输入框 + 字母键区（7 列 × 4 行：A–G / H–N / O–U / V–Z），
 * 「删除 / 清空 / 搜索」单独占第 5 行；「最近搜索」移到右侧竖排。
 * 匹配口径：名称 / id 不区分大小写子串（空格分词 AND）之外，支持中文名称拼音首字母（如 tkdz 命中坦克大战）。
 */
public final class SearchModel {
    public static final int RECENT_MAX = 4;
    public static final String[] DEFAULT_RECENT = {"贪吃蛇", "坦克大战", "音乐播放器", "俄罗斯方块"};

    /** 26 字母键 + 末行 3 个功能键：删除 / 清空 / 搜索。 */
    public static final int KEY_A = 0;
    public static final int KEY_DELETE = 26;
    public static final int KEY_CLEAR = 27;
    public static final int KEY_SEARCH = 28;
    public static final int KEY_COUNT = 29;
    public static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    /** 字母区列数（7 列 × 4 行字母 + 1 行功能键）。 */
    public static final int KEY_COLS = 7;

    /* GB2312 一级字库按拼音排序的声母边界（啊芭擦搭蛾发噶哈击喀垃妈拿哦啪期然撒他挖昔压匝）。 */
    private static final int[] PY_BOUNDARY = {
            1601, 1637, 1833, 2078, 2274, 2302, 2433, 2594, 2787, 3106, 3212, 3472,
            3635, 3722, 3730, 3858, 4027, 4086, 4391, 4558, 4684, 4925, 5249,
    };
    private static final String PY_LETTERS = "ABCDEFGHJKLMNOPQRSTWXYZ";
    private static final Charset GB2312 = Charset.forName("GB2312");

    private String query = "";
    private final List<String> recent = new ArrayList<String>();

    public SearchModel() {
        for (String word : DEFAULT_RECENT) recent.add(word);
    }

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
     * 匹配规则（空格分词 AND）：每个分片命中「名称 / id 子串」或「名称拼音首字母串」任一即可。
     * 例：tkdz、tk 都能命中「坦克大战」，tank 命中名称或 id。
     */
    public static boolean matches(String name, String id, String rawQuery) {
        return score(name, id, rawQuery) >= 0;
    }

    /** Lower scores rank first. Public package namespaces never match a short query. */
    public static int score(String name, String id, String rawQuery) {
        String q = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return -1;
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        String fullId = id == null ? "" : id.toLowerCase(Locale.ROOT);
        String leaf = fullId.substring(fullId.lastIndexOf('.') + 1);
        if (leaf.startsWith("fc_")) leaf = leaf.substring(3);
        String initials = null;
        int rank = 0;
        for (String token : q.split("\\s+")) {
            int match;
            if (n.equals(token)) match = 0;
            else if (n.startsWith(token)) match = 1;
            else if (n.contains(token)) match = 2;
            else {
                if (initials == null) initials = pinyinInitials(n);
                if (initials.equals(token)) match = 1;
                else if (initials.startsWith(token)) match = 2;
                else if (initials.contains(token)) match = 3;
                else if (leaf.contains(token) || (token.indexOf('.') >= 0 && fullId.equals(token))) match = 4;
                else return -1;
            }
            rank += match;
        }
        return n.equals(q) ? 0 : rank + 1;
    }

    /** 中文名称 → 小写拼音首字母串（非一级汉字处插空格分隔，避免跨字误拼）。 */
    public static String pinyinInitials(String name) {
        if (name == null || name.isEmpty()) return "";
        StringBuilder out = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            if (ch >= 'A' && ch <= 'Z') out.append((char) (ch - 'A' + 'a'));
            else if ((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9')) out.append(ch);
            else {
                char initial = pinyinInitialOf(ch);
                out.append(initial > 0 ? Character.toLowerCase(initial) : ' ');
            }
        }
        return out.toString();
    }

    /** 单个汉字的声母大写字母；非 GB2312 一级汉字返回 0。 */
    public static char pinyinInitialOf(char ch) {
        byte[] bytes = String.valueOf(ch).getBytes(GB2312);
        if (bytes == null || bytes.length != 2) return 0;
        int b0 = bytes[0] & 0xFF, b1 = bytes[1] & 0xFF;
        if (b0 < 0xB0 || b0 > 0xD7 || b1 < 0xA1) return 0;
        int code = (b0 - 160) * 100 + (b1 - 160);
        if (code < PY_BOUNDARY[0]) return 0;
        int idx = 0;
        for (int i = 1; i < PY_BOUNDARY.length; i++) {
            if (code < PY_BOUNDARY[i]) break;
            idx = i;
        }
        return PY_LETTERS.charAt(idx);
    }

    public static String keyLabel(int key) {
        if (key < 0 || key >= KEY_COUNT) return "";
        if (key < 26) return String.valueOf(ALPHABET.charAt(key));
        if (key == KEY_DELETE) return "删除";
        if (key == KEY_CLEAR) return "清空";
        return "搜索";
    }

    /** 键所在列：字母行 0..6（第 4 行 V–Z 为 0..4）；功能行 0..2。 */
    public static int keyCol(int key) {
        if (key < 0 || key >= KEY_COUNT) return -1;
        if (key < 26) return key % KEY_COLS;
        return key - KEY_DELETE;
    }

    /** 键所在行：字母 4 行（0..3）+ 功能键第 5 行（4）。 */
    public static int keyRow(int key) {
        if (key < 0) return 0;
        if (key < 7) return 0;
        if (key < 14) return 1;
        if (key < 21) return 2;
        if (key < 26) return 3;
        return 4;
    }

    public static int rowFirstKey(int row) {
        switch (row) {
            case 0: return 0;
            case 1: return 7;
            case 2: return 14;
            case 3: return 21;
            case 4: return KEY_DELETE;
            default: return -1;
        }
    }

    public static int rowLastKey(int row) {
        switch (row) {
            case 0: return 6;
            case 1: return 13;
            case 2: return 20;
            case 3: return 25;
            case 4: return KEY_SEARCH;
            default: return -1;
        }
    }

    public static int keyAt(int row, int col) {
        if (col < 0) return -1;
        if (row >= 0 && row <= 2) return col < KEY_COLS ? row * KEY_COLS + col : -1;
        if (row == 3) return col < 5 ? 21 + col : -1;
        if (row == 4) return col < 3 ? KEY_DELETE + col : -1;
        return -1;
    }

    /**
     * 键盘内部方向移动（边界停住；左右穿透与右侧最近搜索跨区由调用方结合 chips 数处理）。
     */
    public static int moveKey(int key, int dx, int dy) {
        if (key < 0 || key >= KEY_COUNT) return key;
        int row = keyRow(key), col = keyCol(key);
        if (dx != 0) {
            int target = keyAt(row, col + dx);
            return target < 0 ? key : target;
        }
        if (dy != 0) {
            int nr = row + dy;
            if (nr < 0 || nr > 4) return key;
            if (nr == 4) return keyAt(4, col * 3 / 7);
            if (nr == 3) {
                int lc = row == 4 ? (col == 0 ? 0 : (col == 1 ? 2 : 4)) : Math.min(col, 4);
                return keyAt(3, lc);
            }
            int target = keyAt(nr, col);
            return target < 0 ? key : target;
        }
        return key;
    }

    /** 从字母键按右穿透到右侧「最近搜索」的目标下标；无最近项返回 -1。 */
    public static int chipForKey(int key, int chipCount) {
        if (chipCount <= 0) return -1;
        if (key >= KEY_DELETE) return 0;
        return Math.min(keyRow(key), chipCount - 1);
    }

    /** 从右侧「最近搜索」按左穿透回键盘对应字母行末键（与 chipForKey 互逆）。 */
    public static int keyForChip(int chipIndex, int chipCount) {
        if (chipCount <= 0) return KEY_A;
        int row = Math.max(0, Math.min(3, chipIndex));
        return rowLastKey(row);
    }
}
