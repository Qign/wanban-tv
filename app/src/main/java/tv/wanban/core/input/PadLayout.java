package tv.wanban.core.input;

/**
 * 虚拟手柄布局参数包（{@code pad-layout} 插件）的纯数据模型（无 Android 依赖）。
 *
 * <p>所有尺寸都用「短边 720 单位」表示（与 {@code VirtualPadInput} 的 {@code unit} 同一口径），
 * 位置用<b>边锚点 + 偏移</b>表示：{@code anchor} 决定从哪条安全边量起，{@code x / y} 是元素
 * 中心到该边的距离（单位 u）。锚点相对<b>系统安全区内侧</b>（挖孔 / 手势条之外）计算，
 * 所以布局包不用关心不同手机的安全区差异。
 *
 * <p>元素 id：{@code dpad}（十字键，同时是摇杆底盘中心）、{@code stick}（摇杆底盘半径 / 杆头，
 * 不给位置时沿用 dpad 的中心）、{@code a} / {@code b} / {@code x} / {@code y}、
 * {@code l1} / {@code r1} / {@code l2} / {@code r2}（LB / RB / LT / RT）、
 * {@code start} / {@code select}、{@code m}（连发修饰键）。没写进布局包的元素一律沿用宿主
 * 内置位置与尺寸，所以布局包可以只调一两个键。
 */
public final class PadLayout {
    public static final int VERSION = 1;

    public static final int LEFT = 0, CENTER = 1, RIGHT = 2;
    public static final int TOP = 0, MIDDLE = 1, BOTTOM = 2;

    /** 一个元素的位置与尺寸；{@code arm} 仅十字键使用，{@code thumb} 仅摇杆使用。 */
    public static final class Element {
        public final String id;
        public final int horizontal;
        public final int vertical;
        public final float x, y, size, arm, thumb;

        public Element(String id, int horizontal, int vertical, float x, float y,
                       float size, float arm, float thumb) {
            this.id = id;
            this.horizontal = horizontal;
            this.vertical = vertical;
            this.x = x;
            this.y = y;
            this.size = size;
            this.arm = arm;
            this.thumb = thumb;
        }
    }

    public final String name;
    private final java.util.Map<String, Element> elements;

    public PadLayout(String name, java.util.Map<String, Element> elements) {
        this.name = name == null ? "" : name;
        this.elements = elements == null
                ? java.util.Collections.<String, Element>emptyMap()
                : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(elements));
    }

    public Element element(String id) { return elements.get(id); }

    public int size() { return elements.size(); }

    public boolean isEmpty() { return elements.isEmpty(); }

    /**
     * 锚点字符串 → {horizontal, vertical}；不认识返回 null。
     * 合法值：{@code left|center|right}-{@code top|middle|bottom}（如 {@code right-bottom}）。
     */
    public static int[] parseAnchor(String anchor) {
        if (anchor == null) return null;
        String[] parts = anchor.trim().toLowerCase(java.util.Locale.US).split("-");
        if (parts.length != 2) return null;
        int h;
        switch (parts[0]) {
            case "left": h = LEFT; break;
            case "center": h = CENTER; break;
            case "right": h = RIGHT; break;
            default: return null;
        }
        int v;
        switch (parts[1]) {
            case "top": v = TOP; break;
            case "middle": v = MIDDLE; break;
            case "bottom": v = BOTTOM; break;
            default: return null;
        }
        return new int[]{h, v};
    }
}
