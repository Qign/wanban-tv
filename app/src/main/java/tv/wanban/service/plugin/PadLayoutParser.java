package tv.wanban.service.plugin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tv.wanban.core.input.PadLayout;
import tv.wanban.service.market.MiniJson;

/**
 * {@code pad-layout} 布局包 JSON 的解析与校验（纯 Java，无 Android 类型）。
 *
 * <p>v1（单个布局）：
 * <pre>
 * { "version": 1, "name": "标准布局",
 *   "elements": { "dpad": {...}, "a": {...}, "m": {...} } }
 * </pre>
 * 解析后自动展开成「左摇杆（默认）/ 方向键」两套样式，共用同一份元素表。
 *
 * <p>v2（多套样式 + 顶部切换键）：
 * <pre>
 * { "version": 2, "name": "标准布局",
 *   "styles": [
 *     { "id": "stick", "name": "左摇杆", "mode": "stick", "elements": { ... } },
 *     { "id": "dpad",  "name": "方向键", "mode": "dpad",  "elements": { ... } }
 *   ],
 *   "switch": { "anchor": "center-top", "x": 0, "y": 36, "size": 24 } }
 * </pre>
 *
 * <p>坐标单位是短边 720 单位，{@code x / y} 是元素中心相对锚点安全边的距离；
 * 锚点为 {@code left|center|right}-{@code top|middle|bottom}，缺省时按元素给默认锚点。
 * 坏元素只跳过自身并记一条 warning；整份清单不可用 / 版本不对 / 没有可用样式时返回 null
 * （宿主回退内置布局）。
 */
public final class PadLayoutParser {
    private static final String[] IDS = {
            "dpad", "stick", "a", "b", "x", "y", "l1", "r1", "l2", "r2", "start", "select", "back", "m"
    };

    /** 样式数量上限，防止异常清单撑爆交互。 */
    private static final int MAX_STYLES = 8;

    private PadLayoutParser() { }

    public static PadLayout parse(String json) {
        return parse(json, null);
    }

    /** @param warnings 可为 null；不为 null 时收集坏元素原因。 */
    public static PadLayout parse(String json, List<String> warnings) {
        if (json == null || json.trim().isEmpty()) {
            warn(warnings, "layout: empty");
            return null;
        }
        Map<String, Object> root;
        try {
            root = MiniJson.parseObject(json);
        } catch (Exception bad) {
            warn(warnings, "layout: " + bad.getMessage());
            return null;
        }
        int version = MiniJson.integer(root, "version", 0);
        String name = MiniJson.str(root, "name", "");
        if (version == PadLayout.VERSION_1) {
            Map<String, Object> elements = MiniJson.obj(root, "elements");
            if (elements == null) {
                warn(warnings, "layout: missing elements");
                return null;
            }
            Map<String, PadLayout.Element> parsed = parseElements(elements, warnings);
            if (parsed.isEmpty()) {
                warn(warnings, "layout: no usable elements");
                return null;
            }
            Integer c = colorField(root.get("color"), warnings, "layout");
            Integer tc = colorField(root.get("textColor"), warnings, "layout");
            return new PadLayout(name, parsed, c, tc);
        }
        if (version != PadLayout.VERSION_2) {
            warn(warnings, "layout: unsupported version " + version);
            return null;
        }
        List<Object> rawStyles = MiniJson.list(root, "styles");
        if (rawStyles == null || rawStyles.isEmpty()) {
            warn(warnings, "layout: missing styles");
            return null;
        }
        List<PadLayout.Style> styles = new ArrayList<>();
        for (Object raw : rawStyles) {
            if (styles.size() >= MAX_STYLES) {
                warn(warnings, "layout: too many styles, extra ignored");
                break;
            }
            if (!(raw instanceof Map)) {
                warn(warnings, "layout: style is not an object");
                continue;
            }
            @SuppressWarnings("unchecked") Map<String, Object> row = (Map<String, Object>) raw;
            PadLayout.Style style = parseStyle(row, styles, warnings);
            if (style != null) styles.add(style);
        }
        if (styles.isEmpty()) {
            warn(warnings, "layout: no usable styles");
            return null;
        }
        Integer c = colorField(root.get("color"), warnings, "layout");
        Integer tc = colorField(root.get("textColor"), warnings, "layout");
        return new PadLayout(name, styles, parseSwitch(root, warnings), c, tc);
    }

    private static PadLayout.Style parseStyle(Map<String, Object> row, List<PadLayout.Style> seen,
                                              List<String> warnings) {
        String id = MiniJson.str(row, "id", "").trim();
        if (id.isEmpty()) {
            warn(warnings, "layout: style missing id");
            return null;
        }
        for (PadLayout.Style existing : seen) {
            if (existing.id.equals(id)) {
                warn(warnings, "layout: duplicate style id " + id);
                return null;
            }
        }
        String mode = MiniJson.str(row, "mode", PadLayout.MODE_STICK).trim().toLowerCase(java.util.Locale.US);
        if (!PadLayout.MODE_DPAD.equals(mode) && !PadLayout.MODE_STICK.equals(mode)) {
            warn(warnings, "layout: style " + id + " bad mode " + mode);
            return null;
        }
        Map<String, PadLayout.Element> elements;
        if (row.containsKey("elements") && !(row.get("elements") instanceof Map)) {
            warn(warnings, "layout: style " + id + " elements is not an object");
            return null;
        }
        Map<String, Object> rawElements = MiniJson.obj(row, "elements");
        elements = rawElements == null ? new LinkedHashMap<String, PadLayout.Element>()
                : parseElements(rawElements, warnings);
        String styleName = MiniJson.str(row, "name", id);
        return new PadLayout.Style(id, styleName, mode, elements);
    }

    private static PadLayout.Element parseSwitch(Map<String, Object> root, List<String> warnings) {
        if (!root.containsKey("switch")) return null;
        Map<String, Object> row = MiniJson.obj(root, "switch");
        if (row == null) {
            warn(warnings, "layout: switch is not an object");
            return null;
        }
        String anchorText = MiniJson.str(row, "anchor", "center-top");
        int[] anchor = PadLayout.parseAnchor(anchorText);
        if (anchor == null) {
            warn(warnings, "layout: switch bad anchor " + anchorText);
            return null;
        }
        int h = anchor[0], v = anchor[1];
        float x = optional(row, "x", 0f);
        float y = optional(row, "y", 36f);
        float size = optional(row, "size", 24f);
        if (!inRange(x, h == PadLayout.CENTER ? -360f : 0f, h == PadLayout.CENTER ? 360f : 720f)
                || !inRange(y, v == PadLayout.MIDDLE ? -360f : 0f, v == PadLayout.MIDDLE ? 360f : 720f)
                || !inRange(size, 14f, 80f)) {
            warn(warnings, "layout: switch out of range");
            return null;
        }
        Integer c = colorField(row.get("color"), warnings, "switch");
        Integer tc = colorField(row.get("textColor"), warnings, "switch");
        return new PadLayout.Element("switch", h, v, x, y, size, 0f, 0f, c, tc);
    }

    private static Map<String, PadLayout.Element> parseElements(Map<String, Object> elements,
                                                                 List<String> warnings) {
        Map<String, PadLayout.Element> out = new LinkedHashMap<String, PadLayout.Element>();
        for (String id : IDS) {
            Object raw = elements.get(id);
            if (raw == null) continue;
            if (!(raw instanceof Map)) {
                warn(warnings, "layout: " + id + " is not an object");
                continue;
            }
            @SuppressWarnings("unchecked") Map<String, Object> row = (Map<String, Object>) raw;
            PadLayout.Element element = parseElement(id, row, warnings);
            if (element != null) out.put(id, element);
        }
        for (String key : elements.keySet()) {
            if (!known(key)) warn(warnings, "layout: unknown element " + key);
        }
        return out;
    }

    private static PadLayout.Element parseElement(String id, Map<String, Object> row, List<String> warnings) {
        String anchorText = MiniJson.str(row, "anchor", defaultAnchor(id));
        int[] anchor = PadLayout.parseAnchor(anchorText);
        if (anchor == null) {
            warn(warnings, "layout: " + id + " bad anchor " + anchorText);
            return null;
        }
        int h = anchor[0], v = anchor[1];
        Double x = number(row, "x");
        Double y = number(row, "y");
        if (x == null || y == null) {
            warn(warnings, "layout: " + id + " needs x and y");
            return null;
        }
        float xMin = h == PadLayout.CENTER ? -360f : 0f;
        float xMax = h == PadLayout.CENTER ? 360f : 720f;
        float yMin = v == PadLayout.MIDDLE ? -360f : 0f;
        float yMax = v == PadLayout.MIDDLE ? 360f : 720f;
        if (!inRange(x, xMin, xMax) || !inRange(y, yMin, yMax)) {
            warn(warnings, "layout: " + id + " out of range");
            return null;
        }
        float size = optional(row, "size", defaultSize(id));
        float arm = 0f, thumb = 0f;
        if ("dpad".equals(id)) {
            if (!inRange(size, 32f, 160f)) {
                warn(warnings, "layout: " + id + " bad size " + size);
                return null;
            }
            arm = optional(row, "arm", 100f);
            if (!inRange(arm, 40f, 220f)) {
                warn(warnings, "layout: " + id + " bad arm " + arm);
                return null;
            }
        } else if ("stick".equals(id)) {
            if (!inRange(size, 48f, 260f)) {
                warn(warnings, "layout: " + id + " bad size " + size);
                return null;
            }
            thumb = optional(row, "thumb", 56f);
            if (!inRange(thumb, 12f, 160f) || thumb > size * 0.9f) {
                warn(warnings, "layout: " + id + " bad thumb " + thumb);
                return null;
            }
        } else {
            float max = ("a".equals(id) || "b".equals(id) || "x".equals(id) || "y".equals(id)) ? 220f : 140f;
            if (!inRange(size, 20f, max)) {
                warn(warnings, "layout: " + id + " bad size " + size);
                return null;
            }
        }
        Integer c = colorField(row.get("color"), warnings, id);
        Integer tc = colorField(row.get("textColor"), warnings, id);
        return new PadLayout.Element(id, h, v, x.floatValue(), y.floatValue(), size, arm, thumb, c, tc);
    }

    /**
     * 解析可选颜色字段：支持 {@code #RGB}、{@code #RRGGBB}、{@code #AARRGGBB}（大小写不限）。
     * 字段缺省返回 null；格式非法只记 warning 并返回 null（回退默认色，不影响该键位置尺寸）。
     */
    private static Integer colorField(Object raw, List<String> warnings, String label) {
        if (raw == null) return null;
        if (raw instanceof String) {
            Integer parsed = parseHexColor((String) raw);
            if (parsed != null) return parsed;
        }
        warn(warnings, "layout: " + label + " bad color " + String.valueOf(raw));
        return null;
    }

    static Integer parseHexColor(String text) {
        if (text == null) return null;
        String s = text.trim();
        if (s.startsWith("#")) s = s.substring(1);
        if (s.length() == 3) {
            StringBuilder hex = new StringBuilder(6);
            for (int i = 0; i < 3; i++) {
                char ch = Character.toLowerCase(s.charAt(i));
                if (Character.digit(ch, 16) < 0) return null;
                hex.append(ch).append(ch);
            }
            s = hex.toString();
        }
        if (s.length() != 6 && s.length() != 8) return null;
        long value = 0;
        for (int i = 0; i < s.length(); i++) {
            int d = Character.digit(Character.toLowerCase(s.charAt(i)), 16);
            if (d < 0) return null;
            value = (value << 4) | d;
        }
        if (s.length() == 6) value |= 0xFF000000L;
        return (int) value;
    }

    private static boolean known(String id) {
        for (String candidate : IDS) if (candidate.equals(id)) return true;
        return false;
    }

    private static String defaultAnchor(String id) {
        switch (id) {
            case "dpad":
            case "stick": return "left-bottom";
            case "l1":
            case "l2": return "left-top";
            case "r1":
            case "r2":
            case "start":
            case "select":
            case "back": return "right-top";
            case "m": return "center-top";
            default: return "right-bottom";
        }
    }

    private static float defaultSize(String id) {
        switch (id) {
            case "dpad": return 96f;
            case "stick": return 132f;
            case "a": return 120f;
            case "b": return 108f;
            case "x":
            case "y": return 84f;
            case "l1":
            case "r1": return 54f;
            case "l2":
            case "r2": return 50f;
            case "start": return 50f;
            case "select":
            case "back": return 48f;
            default: return 36f;
        }
    }

    private static Double number(Map<String, Object> row, String key) {
        Object value = row.get(key);
        return value instanceof Number ? Double.valueOf(((Number) value).doubleValue()) : null;
    }

    private static float optional(Map<String, Object> row, String key, float fallback) {
        Double value = number(row, key);
        return value == null ? fallback : value.floatValue();
    }

    private static boolean inRange(double value, double min, double max) {
        return !Double.isNaN(value) && value >= min && value <= max;
    }

    private static void warn(List<String> warnings, String message) {
        if (warnings != null) warnings.add(message);
    }

    /** 测试 / 调试用：解析并返回 warning 列表。 */
    static List<String> warningsOf(String json) {
        List<String> out = new ArrayList<String>();
        parse(json, out);
        return out;
    }
}
