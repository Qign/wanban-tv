package tv.wanban.core.hall;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * v2 市场页分节布局（规范 §14.1 / §14.10 / §14.12）：纯数据，不碰 Android。
 *
 * <p>三种口径：
 * <ul>
 *   <li><b>全部</b>（默认）：应用在前，游戏按分类混排 FC 与小应用，同类内按源优先级；</li>
 *   <li><b>单一源</b>：条目自带分类（FC 的 type：ACT/STG/…）→ 中文映射分节，只渲染有内容的分类；
 *       未定义分类（wanban-apps 全为 type:game）→ 平铺，节标题用源显示名；</li>
 *   <li><b>自定义源页签</b>：源声明了 tabs 时，选中页签决定内容——
 *       「全部」页签 = 源内全部条目；其它页签 = 给定 games 顺序；配了 split 再分栏、未配则平铺无标题。</li>
 * </ul>
 */
public final class MarketLayout {
    /** 默认源 id：全部。 */
    public static final String ALL = "all";

    /** FC type → 中文分类（§14.10）：顺序固定，分节按此顺序。 */
    public static final String[] CATEGORY_TYPES = {
            "ACT", "STG", "PUZ", "RAC", "RPG", "ARPG", "FTG", "SPT", "TAB",
    };
    public static final String[] CATEGORY_LABELS = {
            "动作", "射击", "解谜", "竞速", "角色扮演", "动作角色扮演", "格斗", "体育", "棋牌",
    };
    /** 未知 type 归入的兜底分类（排最后）。 */
    public static final String OTHER = "未分类";

    public static final String SECTION_APP = "应用";
    public static final String SECTION_GAME = "游戏";

    /** 全部页签的显示名（配置里没有「全部」项时不渲染该页签）。 */
    public static final String TAB_ALL = "全部";
    /** 分栏参数：按 type 分组。 */
    public static final String SPLIT_TYPE = "type";

    /** 市场里的一条：id + 所属源（主源，去重后展示归属）+ 条目类型 + 是否应用。 */
    public static final class Entry {
        public final String id;
        public final String sourceId;
        public final String type;
        public final boolean app;
        /** v0.5.4.2 多源：包含该 id 的全部启用源（FC 精选 + 全量都收录时两个都在），按源筛选按成员判断。 */
        public final String[] sourceIds;

        public boolean isApp() { return app; }

        public Entry(String id, String sourceId, String type, boolean app) {
            this(id, sourceId, type, app, null);
        }

        public Entry(String id, String sourceId, String type, boolean app, String[] sources) {
            this.id = id == null ? "" : id;
            this.sourceId = sourceId == null ? "" : sourceId;
            this.type = type == null ? "" : type;
            this.app = app;
            this.sourceIds = sources == null ? new String[0] : sources.clone();
        }

        /** 该条目是否属于指定源：带成员集合按成员判断，否则回退主源。 */
        public boolean inSource(String id) {
            if (id == null || id.isEmpty()) return false;
            if (sourceIds.length == 0) return sourceId.equals(id);
            for (String s : sourceIds) if (id.equals(s)) return true;
            return false;
        }
    }

    /** 自定义源页签配置（§14.12 稿面口径，字段名待技术方案确认）。 */
    public static final class Tab {
        public final String label;
        /** 分栏参数，空 = 平铺不显示节标题。 */
        public final String split;
        /** 该页签的游戏列表；「全部」页签不配（忽略）。 */
        public final String[] games;

        public Tab(String label, String split, String[] games) {
            this.label = label == null ? "" : label;
            this.split = split == null ? "" : split;
            this.games = games == null ? new String[0] : games;
        }

        public boolean isAll() { return TAB_ALL.equals(label); }

        public boolean splits() { return SPLIT_TYPE.equals(split); }
    }

    /** 分节结果：ids 按展示顺序连续拼接，titles / counts 与节一一对应。 */
    public static final class Plan {
        public final String[] ids;
        public final String[] titles;
        public final int[] counts;

        Plan(List<String> ids, List<String> titles, List<Integer> counts) {
            this.ids = ids.toArray(new String[0]);
            this.titles = titles.toArray(new String[0]);
            this.counts = new int[counts.size()];
            for (int i = 0; i < this.counts.length; i++) this.counts[i] = counts.get(i);
        }

        public int size() { return ids.length; }

        public int sections() { return titles.length; }
    }

    private MarketLayout() { }

    /** FC type → 中文分类名；不是已知分类（app / game / 空 / 未知）返回 null。 */
    public static String categoryLabel(String type) {
        if (type == null) return null;
        String label = tv.wanban.service.market.ContentInfo.categoryLabel("game", type);
        if (!"未分类".equals(label)) return label;
        label = tv.wanban.service.market.ContentInfo.categoryLabel("app", type);
        if (!"未分类".equals(label)) return label;
        String t = type.trim().toUpperCase(java.util.Locale.US);
        for (int i = 0; i < CATEGORY_TYPES.length; i++) {
            if (CATEGORY_TYPES[i].equals(t)) return CATEGORY_LABELS[i];
        }
        return null;
    }

    /** 全部来源：应用在前；游戏按分类混排，各分类保留源清单顺序。 */
    public static Plan buildAll(List<Entry> entries) {
        List<String> appIds = new ArrayList<String>();
        List<Entry> games = new ArrayList<Entry>();
        if (entries != null) {
            for (Entry e : entries) {
                if (e == null || e.id.isEmpty()) continue;
                if (e.isApp()) appIds.add(e.id);
                else games.add(e);
            }
        }
        List<String> ids = new ArrayList<String>();
        List<String> titles = new ArrayList<String>();
        List<Integer> counts = new ArrayList<Integer>();
        if (!appIds.isEmpty()) {
            titles.add(SECTION_APP);
            counts.add(appIds.size());
            ids.addAll(appIds);
        }
        Plan grouped = groupByCategory(games);
        java.util.Collections.addAll(ids, grouped.ids);
        java.util.Collections.addAll(titles, grouped.titles);
        for (int count : grouped.counts) counts.add(count);
        return new Plan(ids, titles, counts);
    }

    /**
     * 单一源 / 页签内容。
     *
     * @param entries    该源的全部条目（按源清单顺序）
     * @param sourceName 源显示名；未定义分类时作为唯一节标题
     * @param tabs       源声明的页签；null / 空 = 不出页签行，走 §14.1 单源口径
     * @param tabIndex   当前选中页签下标
     */
    public static Plan buildSingle(List<Entry> entries, String sourceName, Tab[] tabs, int tabIndex) {
        List<Entry> list = entries == null ? new ArrayList<Entry>() : entries;
        boolean fromTabs = tabs != null && tabs.length > 0;
        List<Entry> chosen = list;
        String split = "";
        String flatTitle = sourceName == null ? "" : sourceName;
        if (fromTabs) {
            Tab tab = tabs[Math.max(0, Math.min(tabs.length - 1, tabIndex))];
            split = tab.split;
            flatTitle = ""; // 页签内容平铺时不显示节标题（§14.12）
            if (!tab.isAll() && tab.games.length > 0) {
                Map<String, Entry> byId = new HashMap<String, Entry>();
                for (Entry e : list) if (e != null) byId.put(e.id, e);
                List<Entry> picked = new ArrayList<Entry>();
                for (String g : tab.games) {
                    Entry e = byId.get(g);
                    if (e != null && !picked.contains(e)) picked.add(e);
                }
                chosen = picked;
            }
        }
        if (SPLIT_TYPE.equals(split) || (!fromTabs && hasCategory(chosen))) {
            return groupByCategory(chosen);
        }
        List<String> ids = new ArrayList<String>();
        for (Entry e : chosen) if (e != null && !e.id.isEmpty()) ids.add(e.id);
        List<String> titles = new ArrayList<String>();
        List<Integer> counts = new ArrayList<Integer>();
        titles.add(ids.isEmpty() ? "" : flatTitle);
        counts.add(ids.size());
        return new Plan(ids, titles, counts);
    }

    private static boolean hasCategory(List<Entry> entries) {
        for (Entry e : entries) {
            if (e != null && categoryLabel(e.type) != null) return true;
        }
        return false;
    }

    /** 按 type 中文映射分组：9 个分类按固定顺序，未知归「其他」排最后，空节不出现。 */
    private static Plan groupByCategory(List<Entry> entries) {
        List<String> ids = new ArrayList<String>();
        List<String> titles = new ArrayList<String>();
        List<Integer> counts = new ArrayList<Integer>();
        List<Entry> others = new ArrayList<Entry>();
        java.util.LinkedHashSet<String> categories = new java.util.LinkedHashSet<>();
        java.util.Collections.addAll(categories, tv.wanban.service.market.ContentInfo.GAME_CATEGORIES);
        java.util.Collections.addAll(categories, tv.wanban.service.market.ContentInfo.APP_CATEGORIES);
        for (String category : categories) {
            List<Entry> bucket = new ArrayList<Entry>();
            for (Entry e : entries) {
                if (e == null || e.id.isEmpty()) continue;
                String legacy = tv.wanban.service.market.ContentInfo.legacyCategory(e.type);
                if (category.equals(legacy.isEmpty() ? e.type : legacy)) bucket.add(e);
            }
            if (bucket.isEmpty()) continue;
            titles.add(categoryLabel(category));
            counts.add(bucket.size());
            for (Entry e : bucket) ids.add(e.id);
        }
        for (Entry e : entries) {
            if (e == null || e.id.isEmpty()) continue;
            if (categoryLabel(e.type) == null) others.add(e);
        }
        if (!others.isEmpty()) {
            titles.add(OTHER);
            counts.add(others.size());
            for (Entry e : others) ids.add(e.id);
        }
        return new Plan(ids, titles, counts);
    }

    /** 长菜单 / 测试用：把分节结果压成 "标题:数量,标题:数量" 便于断言。 */
    public static String describe(Plan plan) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < plan.titles.length; i++) {
            if (i > 0) out.append(',');
            out.append(plan.titles[i]).append(':').append(plan.counts[i]);
        }
        return out.toString();
    }
}
