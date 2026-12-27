package tv.wanban.service.market;

import android.content.Context;

import java.util.List;
import java.util.Map;

import tv.wanban.core.settings.SettingsPage;
import tv.wanban.service.apps.AppLibrary;

/**
 * 手机 H5「源配置」通道（D-061）：{@code PhonePadServer} 收到 {@code type:hub} 报文后交给本类处理，
 * 返回一条 JSON 文本回执。只做状态查询 / 校验 / 增删改启停 / 设为默认 / 刷新，全部落到 {@link SourceStore}。
 */
public final class SourceHub {
    private SourceHub() { }

    public static String handle(Context context, String text) {
        try {
            Map<String, Object> msg = MiniJson.parseObject(text);
            String action = MiniJson.str(msg, "action", "");
            SourceStore store = SourceStore.get(context);
            if (store == null) return result("", false, "源存储不可用", null);
            if ("state".equals(action)) return state(store);
            if ("validate".equals(action)) {
                String type = kind(MiniJson.str(msg, "kind", MiniJson.str(msg, "type", SourceRules.TYPE_MARKET)));
                SourceRules.Result r = store.validate(type, MiniJson.str(msg, "name", ""),
                        MiniJson.str(msg, "url", ""));
                return result("validate", r.ok, r.message, null);
            }
            if ("add".equals(action)) {
                String type = kind(MiniJson.str(msg, "kind", MiniJson.str(msg, "type", SourceRules.TYPE_MARKET)));
                SourceStore.Result r = store.add(type, MiniJson.str(msg, "name", ""),
                        MiniJson.str(msg, "url", ""));
                return result("add", r.ok, r.message, r.entry);
            }
            if ("toggle".equals(action) || "remove".equals(action) || "default".equals(action)) {
                String type = kind(MiniJson.str(msg, "kind", MiniJson.str(msg, "type", SourceRules.TYPE_MARKET)));
                String id = MiniJson.str(msg, "id", "");
                SourceStore.Result r;
                if ("toggle".equals(action)) r = store.toggle(type, id);
                else if ("remove".equals(action)) r = store.remove(type, id);
                else r = store.setDefault(type, id);
                return result(action, r.ok, r.message, r.entry);
            }
            if ("refresh".equals(action)) {
                AppLibrary library = AppLibrary.get();
                if (library == null) return result("refresh", false, "小应用更新不可用", null);
                if (library.checking()) return result("refresh", false, "正在检查小应用更新…", null);
                boolean started = library.checkForUpdates();
                return result("refresh", started, started ? "正在刷新全部小应用源…" : "上一次检查还没结束", null);
            }
            return result(action, false, "未知操作", null);
        } catch (Exception error) {
            return result("", false, "指令解析失败", null);
        }
    }

    private static String kind(String raw) {
        return SourceRules.TYPE_LIVE.equals(raw) ? SourceRules.TYPE_LIVE : SourceRules.TYPE_MARKET;
    }

    private static String state(SourceStore store) {
        StringBuilder sb = new StringBuilder("{\"type\":\"hub_state\"");
        sb.append(",\"market\":").append(listJson(store, SourceRules.TYPE_MARKET, false));
        sb.append(",\"live\":").append(listJson(store, SourceRules.TYPE_LIVE, true));
        sb.append('}');
        return sb.toString();
    }

    private static String listJson(SourceStore store, String type, boolean live) {
        List<SourceStore.Entry> list = store.list(type);
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            SourceStore.Entry e = list.get(i);
            if (i > 0) sb.append(',');
            sb.append("{\"id\":\"").append(escape(e.id)).append('"')
                    .append(",\"name\":\"").append(escape(e.name)).append('"')
                    .append(",\"meta\":\"").append(escape(SettingsPage.sourceMeta(type, e.builtin,
                            e.deletable, e.id, live))).append('"')
                    .append(",\"enabled\":").append(e.enabled)
                    .append(",\"builtin\":").append(e.builtin)
                    .append(",\"deletable\":").append(e.deletable)
                    .append(",\"closable\":").append(e.closable)
                    .append(",\"default\":").append(e.isDefault)
                    .append('}');
        }
        return sb.append(']').toString();
    }

    private static String result(String action, boolean ok, String message, SourceStore.Entry entry) {
        StringBuilder sb = new StringBuilder("{\"type\":\"hub_result\"");
        sb.append(",\"action\":\"").append(escape(action == null ? "" : action)).append('"')
                .append(",\"ok\":").append(ok)
                .append(",\"message\":\"").append(escape(message == null ? "" : message)).append('"');
        if (entry != null) {
            sb.append(",\"entry\":{\"id\":\"").append(escape(entry.id)).append('"')
                    .append(",\"name\":\"").append(escape(entry.name)).append('"')
                    .append(",\"url\":\"").append(escape(entry.url)).append("\"}");
        }
        return sb.append('}').toString();
    }

    static String escape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c == '\n') sb.append("\\n");
            else if (c == '\r') sb.append("\\r");
            else sb.append(c);
        }
        return sb.toString();
    }
}
