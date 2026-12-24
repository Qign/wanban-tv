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
 * <pre>
 * { "version": 1, "name": "标准布局",
 *   "elements": {
 *     "dpad":   {"anchor": "left-bottom",  "x": 148, "y": 173, "size": 96, "arm": 100},
 *     "a":      {"anchor": "right-bottom", "x": 120, "y": 173, "size": 120},
 *     "m":      {"anchor": "center-top",   "x": 0,   "y": 64,  "size": 36}
 *   } }
 * </pre>
 *
 * <p>坐标单位是短边 720 单位，{@code x / y} 是元素中心相对锚点安全边的距离；
 * 锚点为 {@code left|center|right}-{@code top|middle|bottom}，缺省时按元素给默认锚点。
 * 坏元素只跳过自身并记一条 warning；整份清单不是对象 / 版本不对 / 没有可用元素时返回 null
 * （宿主回退内置布局）。
 */
public final class PadLayoutParser {
    private static final String[] IDS = {
            "dpad", "stick", "a", "b", "x", "y", "l1", "r1", "l2", "r2", "start", "select", "back", "m"
    };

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
        if (version != PadLayout.VERSION) {
            warn(warnings, "layout: version must be " + PadLayout.VERSION + ", got " + version);
            return null;
        }
        Map<String, Object> elements = MiniJson.obj(root, "elements");
        if (elements == null) {
            warn(warnings, "layout: missing elements");
            return null;
        }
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
        if (out.isEmpty()) {
            warn(warnings, "layout: no usable elements");
            return null;
        }
        return new PadLayout(MiniJson.str(root, "name", ""), out);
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
        return new PadLayout.Element(id, h, v, x.floatValue(), y.floatValue(), size, arm, thumb);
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
