package tv.wanban.core.hall;

import tv.wanban.sdk.InputSpec;
import tv.wanban.service.market.ContentInfo;
import java.util.*;
import tv.wanban.core.input.DeviceProfile;

/** Builds readable help from declared input only; prose never alters the input contract. */
public final class ContentHelp {
    private ContentHelp() { }
    public static final class Row {
        public final String key, label;
        Row(String key, String label) { this.key = key; this.label = label; }
    }
    public static List<Row> rows(InputSpec input, String device) {
        ArrayList<Row> rows = new ArrayList<>(); if (input == null) return rows;
        for (String action : input.actions()) {
            String key = key(action, device);
            if (DeviceProfile.KEYBOARD.equals(device) && "secondary".equals(action)) key = "space".equals(input.secondaryKey()) ? "Space" : "B";
            List<String> overrides = input.keymap().get(action);
            if (overrides != null) for (String binding : overrides) {
                if (binding.startsWith(device + ":")) { key = binding.substring(device.length() + 1).toUpperCase(Locale.ROOT); break; }
            }
            rows.add(new Row(key, input.label(action, defaultLabel(action))));
        }
        if (input.raw() != null) for (String code : input.raw().codes) {
            boolean exists = false;
            for (Row row : rows) if (row.key.equalsIgnoreCase(code)) { exists = true; break; }
            if (!exists) rows.add(new Row(code, code));
        }
        return Collections.unmodifiableList(rows);
    }
    private static String defaultLabel(String action) {
        switch (action) {
            case "move.up": return "向上"; case "move.down": return "向下";
            case "move.left": return "向左"; case "move.right": return "向右";
            case "confirm": return "确认"; case "secondary": return "辅助操作";
            case "cancel": return "返回"; case "pause": return "暂停"; case "menu": return "菜单";
            default: return action;
        }
    }
    private static String key(String action, String device) {
        if (action.startsWith("button.")) return action.substring(7).toUpperCase(Locale.ROOT);
        if (action.startsWith("move.")) {
            switch (action) { case "move.up": return "↑"; case "move.down": return "↓"; case "move.left": return "←"; default: return "→"; }
        }
        if (DeviceProfile.KEYBOARD.equals(device)) {
            switch (action) { case "confirm": return "Enter"; case "secondary": return "B / Space"; case "pause": return "P"; case "menu": return "M"; case "cancel": return "Esc"; default: return action; }
        }
        if (DeviceProfile.GAMEPAD.equals(device) || DeviceProfile.VIRTUAL_PAD.equals(device) || DeviceProfile.PHONE_PAD.equals(device)) {
            switch (action) { case "confirm": return "A"; case "secondary": return "B"; case "pause": return "START"; case "cancel": return "B / 返回"; default: return defaultLabel(action); }
        }
        return defaultLabel(action);
    }
    public static String text(ContentInfo info, InputSpec input) {
        StringBuilder out = new StringBuilder();
        if (input != null) {
            if (input.raw() != null && !input.raw().codes.isEmpty()) {
                out.append("游戏按键：");
                for (String code : input.raw().codes) {
                    if (out.charAt(out.length() - 1) != '：') out.append(" / ");
                    out.append(code);
                }
                out.append('\n');
            }
            boolean direction = false;
            for (String action : input.actions()) {
                if (action.startsWith("move.")) {
                    if (!input.label(action, "").isEmpty()) out.append(key(action, DeviceProfile.REMOTE)).append("：").append(input.label(action, "")).append('\n');
                    else if (!direction) out.append("方向键：").append(input.label("move", "方向操作")).append('\n');
                    direction = true; continue;
                }
                String key;
                switch (action) {
                    case "confirm": key = "确认"; break;
                    case "secondary": key = "辅助操作"; break;
                    case "cancel": key = "返回"; break;
                    case "pause": key = "暂停"; break;
                    case "menu": key = "菜单"; break;
                    default: key = action;
                }
                out.append(key).append("：").append(input.label(action, key)).append('\n');
            }
        }
        if (!info.instructions.isEmpty()) {
            if (out.length() > 0) out.append('\n');
            out.append(info.instructions);
        }
        return out.toString().trim();
    }
}
