package tv.wanban.core.input;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
 * {@code start} / {@code select} / {@code back}、{@code m}（连发修饰键）。没写进布局包的元素
 * 一律沿用宿主内置位置与尺寸，所以布局包可以只调一两个键。
 *
 * <p>v2：布局包可以声明多套<b>样式</b>（{@code styles[]}），每套样式带自己的 {@code mode}
 * （{@code dpad} / {@code stick}）与元素表；虚拟手柄顶部会出现一个可点击的切换键（可用
 * 顶层 {@code switch} 调整位置尺寸），单击在样式之间循环。旧的 v1 单布局会自动展开成
 * 「左摇杆 / 方向键」两套样式（共用同一份元素表），默认第一套为左摇杆。
 */
public final class PadLayout {
    public static final int VERSION_1 = 1;
    public static final int VERSION_2 = 2;
    public static final int VERSION = VERSION_2;

    public static final int LEFT = 0, CENTER = 1, RIGHT = 2;
    public static final int TOP = 0, MIDDLE = 1, BOTTOM = 2;

    public static final String MODE_DPAD = "dpad", MODE_STICK = "stick";

    /** 一个元素的位置与尺寸；{@code arm} 仅十字键使用，{@code thumb} 仅摇杆使用。
     *  {@code color}（底色）/ {@code textColor}（字色）为可选 ARGB 值，null 表示走全局或宿主默认。 */
    public static final class Element {
        public final String id;
        public final int horizontal;
        public final int vertical;
        public final float x, y, size, arm, thumb;
        public final Integer color, textColor;

        public Element(String id, int horizontal, int vertical, float x, float y,
                       float size, float arm, float thumb) {
            this(id, horizontal, vertical, x, y, size, arm, thumb, null, null);
        }

        public Element(String id, int horizontal, int vertical, float x, float y,
                       float size, float arm, float thumb, Integer color, Integer textColor) {
            this.id = id;
            this.horizontal = horizontal;
            this.vertical = vertical;
            this.x = x;
            this.y = y;
            this.size = size;
            this.arm = arm;
            this.thumb = thumb;
            this.color = color;
            this.textColor = textColor;
        }
    }

    /** 一套手柄样式：id / 显示名 / 模式（dpad 或 stick）+ 该样式自己的元素表。 */
    public static final class Style {
        public final String id;
        public final String name;
        public final String mode;
        private final Map<String, Element> elements;

        public Style(String id, String name, String mode, Map<String, Element> elements) {
            this.id = id == null ? "" : id;
            this.name = name == null || name.isEmpty() ? this.id : name;
            this.mode = MODE_DPAD.equals(mode) ? MODE_DPAD : MODE_STICK;
            this.elements = elements == null
                    ? Collections.<String, Element>emptyMap()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(elements));
        }

        public Element element(String id) { return elements.get(id); }

        public boolean isStick() { return MODE_STICK.equals(mode); }

        public boolean isEmpty() { return elements.isEmpty(); }

        public int elementCount() { return elements.size(); }
    }

    public final String name;
    private final List<Style> styles;
    /** 顶部切换样式的小按键（null = 用宿主默认位置与尺寸）。 */
    public final Element switchElement;
    /** 全局默认底色 / 字色（ARGB），null = 宿主默认色；元素未单独配色时回退到这里。 */
    public final Integer color, textColor;

    /** v1 兼容构造：单份元素表展开为「左摇杆（默认）/ 方向键」两套样式。 */
    public PadLayout(String name, Map<String, Element> elements) {
        this(name, legacyStyles(elements), null, null, null);
    }

    public PadLayout(String name, Map<String, Element> elements, Integer color, Integer textColor) {
        this(name, legacyStyles(elements), null, color, textColor);
    }

    public PadLayout(String name, List<Style> styles, Element switchElement) {
        this(name, styles, switchElement, null, null);
    }

    public PadLayout(String name, List<Style> styles, Element switchElement,
                     Integer color, Integer textColor) {
        this.name = name == null ? "" : name;
        this.styles = styles == null
                ? Collections.<Style>emptyList()
                : Collections.unmodifiableList(new ArrayList<>(styles));
        this.switchElement = switchElement;
        this.color = color;
        this.textColor = textColor;
    }

    /** 元素有效底色：元素自身 → 全局默认 → null（由调用方用宿主默认）。 */
    public Integer fillColorOf(Element element) {
        if (element != null && element.color != null) return element.color;
        return color;
    }

    /** 元素有效字色：元素自身 → 全局默认 → null。 */
    public Integer textColorOf(Element element) {
        if (element != null && element.textColor != null) return element.textColor;
        return textColor;
    }

    private static List<Style> legacyStyles(Map<String, Element> elements) {
        List<Style> out = new ArrayList<>();
        if (elements == null || elements.isEmpty()) return out;
        out.add(new Style("stick", "左摇杆", MODE_STICK, elements));
        out.add(new Style("dpad", "方向键", MODE_DPAD, elements));
        return out;
    }

    /** 宿主内置兜底布局：两套空元素样式（位置尺寸全部走内置默认），默认左摇杆。 */
    public static PadLayout builtin() {
        List<Style> out = new ArrayList<>();
        out.add(new Style("stick", "左摇杆", MODE_STICK, Collections.<String, Element>emptyMap()));
        out.add(new Style("dpad", "方向键", MODE_DPAD, Collections.<String, Element>emptyMap()));
        return new PadLayout("标准布局", out, null);
    }

    public List<Style> styles() { return styles; }

    public int styleCount() { return styles.size(); }

    public Style style(int index) {
        if (index < 0 || index >= styles.size()) return null;
        return styles.get(index);
    }

    /** 首个样式里的元素（兼容旧调用；多样式请走 {@link #style(int)}）。 */
    public Element element(String id) {
        if (styles.isEmpty()) return null;
        return styles.get(0).element(id);
    }

    public int size() {
        return styles.isEmpty() ? 0 : styles.get(0).elementCount();
    }

    public boolean isEmpty() {
        return styles.isEmpty();
    }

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
