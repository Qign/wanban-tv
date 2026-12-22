package tv.wanban.sdk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 清单（schemaVersion 2）对应的只读元数据（SDK v1，见知识库 C-02 第二章）。
 *
 * <p>由宿主解析清单后构造并持有；小应用通常只在需要自身声明时读取，不要实例化。
 */
public final class AppMeta {
    public static final String TYPE_GAME = "game";
    public static final String TYPE_APP = "app";

    public final String id;
    public final String name;
    public final String desc;
    /** 内容板块：game / app（原 type 字段）。 */
    public final String type;
    public final List<String> tags;
    /** 载体形态：NATIVE / DEX / WEB / EMU / SCRIPT。 */
    public final String kind;
    public final String version;
    public final int apiVersion;
    public final String entry;
    public final String icon;
    public final String publisher;
    public final List<String> capabilities;
    public final InputSpec input;
    public final BackPolicy backPolicy;

    public AppMeta(String id, String name, String desc, String type, List<String> tags,
                   String kind, String version, int apiVersion, String entry, String icon,
                   String publisher, List<String> capabilities, InputSpec input, BackPolicy backPolicy) {
        this.id = id == null ? "" : id;
        this.name = name == null ? "" : name;
        this.desc = desc == null ? "" : desc;
        this.type = type == null ? TYPE_GAME : type;
        this.tags = unmodifiable(tags);
        this.kind = kind == null ? "" : kind;
        this.version = version == null ? "" : version;
        this.apiVersion = apiVersion;
        this.entry = entry == null ? "" : entry;
        this.icon = icon == null ? "" : icon;
        this.publisher = publisher == null ? "" : publisher;
        this.capabilities = unmodifiable(capabilities);
        this.input = input;
        this.backPolicy = backPolicy == null ? BackPolicy.HALL : backPolicy;
    }

    public boolean hasCapability(String capability) {
        return capability != null && capabilities.contains(capability);
    }

    private static List<String> unmodifiable(List<String> source) {
        if (source == null || source.isEmpty()) return Collections.emptyList();
        return Collections.unmodifiableList(new ArrayList<>(source));
    }
}
