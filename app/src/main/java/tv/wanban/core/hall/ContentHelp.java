package tv.wanban.core.hall;

import tv.wanban.sdk.InputSpec;
import tv.wanban.service.market.ContentInfo;

/** Builds readable help from declared input only; prose never alters the input contract. */
public final class ContentHelp {
    private ContentHelp() { }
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
                    if (!direction) out.append("方向键：").append(input.label("move", "方向操作")).append('\n');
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
