package tv.wanban.service.web;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.sdk.InputActions;
import tv.wanban.sdk.InputSpec;
import tv.wanban.service.market.MiniJson;
import tv.wanban.service.market.SourceIndex;
import tv.wanban.apps.builtin.RemoteGameModule;

/**
 * C-01 在线网页应用清单 {@code webapps.json} 的解析与安装。
 *
 * <p>配置真源在应用仓库 {@code wanban-apps/webapps.json}；宿主只保留拉取（{@link
 * WebAppLibrary}）与这份纯 Java 解析器。这里不依赖 Android，单测可直接喂 JSON 断言。
 *
 * <p>安全边界：清单只能声明命名档位（{@code source.ua = tv|desktop}、{@code source.governance
 * = ["media-unmute"]}），不能携带任意 JS / UA 字符串；{@code source.allowHosts} 是域名白名单，
 * 只做等于或子域匹配。
 */
public final class WebAppConfig {
    public static final int VERSION = 2;
    public static final int HOST_API_VERSION = 1;

    private static final Pattern ID_PATTERN =
            Pattern.compile("^[a-z][a-z0-9-]*(\\.[a-z0-9][a-z0-9-]*)+$");
    private static final Pattern VERSION_PATTERN = Pattern.compile("^\\d+\\.\\d+\\.\\d+$");
    /** 宿主唯一认识的两个 UA 档位。 */
    public static final String UA_TV = "tv";
    public static final String UA_DESKTOP = "desktop";
    /** 宿主唯一认识的治理档位。 */
    public static final String GOVERNANCE_MEDIA_UNMUTE = "media-unmute";
    private static final Set<String> KNOWN_GOVERNANCE =
            new HashSet<String>(Arrays.asList(GOVERNANCE_MEDIA_UNMUTE));

    private WebAppConfig() { }

    /**
     * 解析并安装一份 webapps.json：好条目注册进 {@link GameRegistry}（KIND_WEB）与
     * {@link WebGameModule} 站点表，坏条目跳过并写入 warnings。返回成功安装的条目数。
     */
    public static int install(String json, List<String> warnings) throws MiniJson.ParseException {
        if (warnings == null) warnings = new ArrayList<String>();
        if (json == null || json.trim().isEmpty()) return 0;
        Map<String, Object> root = MiniJson.parseObject(json);
        int version = MiniJson.integer(root, "version", 0);
        if (version != VERSION) {
            throw new MiniJson.ParseException("webapps version must be " + VERSION + ", got " + version);
        }
        List<Object> rows = MiniJson.list(root, "items");
        if (rows == null) throw new MiniJson.ParseException("webapps items must be an array");
        int installed = 0;
        Set<String> removed=new HashSet<>(Arrays.asList(WebGameModule.ids()));
        for (Object raw : rows) {
            if (!(raw instanceof Map)) { warnings.add("webapp row skipped: not an object"); continue; }
            @SuppressWarnings("unchecked") Map<String, Object> row = (Map<String, Object>) raw;
            try {
                if (installItem(row, warnings)) {installed++;removed.remove(MiniJson.str(row,"id",""));}
            } catch (MiniJson.ParseException bad) {
                warnings.add("webapp skipped: " + bad.getMessage());
            } catch (RuntimeException bad) {
                warnings.add("webapp skipped: " + bad);
            }
        }
        if (!rows.isEmpty() && installed == 0) throw new MiniJson.ParseException("no valid webapps");
        for(String id:removed){GameRegistry.get().remove(id);WebGameModule.removeSite(id);}
        GameCatalog.invalidate();
        return installed;
    }

    private static boolean installItem(Map<String, Object> row, List<String> warnings)
            throws MiniJson.ParseException {
        String id = MiniJson.str(row, "id", "");
        if (!ID_PATTERN.matcher(id).matches()) { warnings.add("bad-id: " + id); return false; }
        if (WebGameModule.RHYTHM_TV_ID.equals(id)) {
            warnings.add("reserved built-in offline id: " + id);
            return false;
        }
        String name = MiniJson.str(row, "name", "");
        if (name.isEmpty()) { warnings.add("missing name: " + id); return false; }
        String kind = MiniJson.str(row, "kind", "");
        if (!"WEB".equals(kind)) { warnings.add("not a WEB item: " + id); return false; }
        String version = MiniJson.str(row, "version", "");
        if (!VERSION_PATTERN.matcher(version).matches()) { warnings.add("bad version: " + id); return false; }
        int apiVersion = MiniJson.integer(row, "apiVersion", 1);
        if (apiVersion < 1) { warnings.add("bad apiVersion: " + id); return false; }
        if (apiVersion > HOST_API_VERSION) { warnings.add("apiVersion too high, skip: " + id); return false; }

        Map<String, Object> source = MiniJson.obj(row, "source");
        if (source == null) { warnings.add("missing source: " + id); return false; }
        String mode = MiniJson.str(source, "mode", "");
        if (!"online".equals(mode)) { warnings.add("source.mode must be online: " + id); return false; }
        String url = MiniJson.str(source, "url", "");
        if (!url.startsWith("https://") || url.length() < 9) { warnings.add("bad url: " + id); return false; }
        String ua = MiniJson.str(source, "ua", UA_TV);
        if (!UA_TV.equals(ua) && !UA_DESKTOP.equals(ua)) {
            warnings.add("unknown source.ua '" + ua + "', fallback tv: " + id);
            ua = UA_TV;
        }
        List<String> allowHosts = lowerHosts(MiniJson.strings(MiniJson.list(source, "allowHosts")));
        if (allowHosts.isEmpty()) { warnings.add("source.allowHosts is empty: " + id); return false; }
        List<String> governance = knownGovernance(MiniJson.strings(MiniJson.list(source, "governance")), id, warnings);

        Map<String, Object> inputRaw = MiniJson.obj(row, "input");
        InputSpec input = SourceIndex.buildInput(inputRaw, warnings, id);
        String profile = "";
        List<String> confirmKeys = new ArrayList<String>();
        Map<String, Object> web = inputRaw == null ? null : MiniJson.obj(inputRaw, "web");
        if (web != null) {
            profile = MiniJson.str(web, "profile", "");
            confirmKeys = MiniJson.strings(MiniJson.list(web, "confirmKeys"));
        }

        String icon = MiniJson.str(row, "icon", "");
        if (icon.isEmpty()) icon = name.length() <= 1 ? name : name.substring(0, 1);
        String desc = MiniJson.str(row, "desc", "");
        if (desc.isEmpty()) warnings.add("missing desc: " + id);

        GameMetadata meta = metadata(id, name, icon, input);
        WebGameModule.Site site = new WebGameModule.Site(id, name, icon, desc, url, false,
                UA_DESKTOP.equals(ua), governance, allowHosts, profile, confirmKeys, version);
        site.type = MiniJson.str(row,"type","game");
        site.content = new tv.wanban.service.market.ContentInfo(row,warnings);
        WebGameModule.putSite(site);
        GameRegistry.get().upsert(meta, input == null ? InputSpec.fromMetadata(meta) : input);
        return true;
    }

    private static GameMetadata metadata(String id, String name, String icon, InputSpec input) {
        int devices = GameMetadata.DEV_REMOTE | GameMetadata.DEV_KEYBOARD
                | GameMetadata.DEV_GAMEPAD | GameMetadata.DEV_MOUSE;
        int required = GameMetadata.NEED_DPAD | GameMetadata.NEED_CONFIRM;
        int padButtons = GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM;
        String confirmLabel = "确认", secondLabel = "", startLabel = "";
        if (input != null) {
            int actions = 0, pads = 0;
            boolean moves = false, confirm = false, secondary = false, pause = false;
            for (String token : input.actions()) {
                if (InputActions.isMove(token)) moves = true;
                else if (InputActions.CONFIRM.equals(token)) confirm = true;
                else if (InputActions.SECONDARY.equals(token)) secondary = true;
                else if (InputActions.PAUSE.equals(token)) pause = true;
            }
            if (moves) { actions |= GameMetadata.NEED_DPAD; pads |= GameMetadata.PAD_DPAD; }
            if (confirm) { actions |= GameMetadata.NEED_CONFIRM; pads |= GameMetadata.PAD_CONFIRM; }
            if (secondary) { actions |= GameMetadata.NEED_SECOND_ACTION; pads |= GameMetadata.PAD_SECOND; }
            if (pause) pads |= GameMetadata.PAD_START;
            /* v0.5.2.2：标准手柄扩展键 / 显式 input.buttons 以声明为准。 */
            int declared = input.padBits();
            if (declared != 0) pads = declared;
            if (actions != 0) required = actions;
            if (pads != 0) padButtons = pads;
            Map<String, String> labels = input.labels();
            if (labels.containsKey(InputActions.CONFIRM)) confirmLabel = labels.get(InputActions.CONFIRM);
            if (labels.containsKey(InputActions.SECONDARY)) secondLabel = labels.get(InputActions.SECONDARY);
            if (labels.containsKey(InputActions.PAUSE)) startLabel = labels.get(InputActions.PAUSE);
        }
        GameMetadata.Pad pad = GameMetadata.pad(padButtons, confirmLabel, secondLabel,
                GameMetadata.SECOND_KEY_NONE, startLabel,
                input == null ? java.util.Collections.<String>emptyList() : input.turboDefault(),
                input == null ? java.util.Collections.<String>emptyList() : input.turboCore());
        return new GameMetadata(id, GameMetadata.KIND_WEB, name, icon, devices,
                GameMetadata.LAYOUT_IMMERSIVE, required, RemoteGameModule.class, pad);
    }

    private static List<String> lowerHosts(List<String> raw) {
        List<String> out = new ArrayList<String>();
        for (String host : raw) {
            if (host == null) continue;
            String h = host.trim().toLowerCase(java.util.Locale.US);
            if (h.isEmpty() || h.indexOf('/') >= 0 || h.indexOf(':') >= 0) continue;
            if (!out.contains(h)) out.add(h);
        }
        return out;
    }

    private static List<String> knownGovernance(List<String> raw, String id, List<String> warnings) {
        List<String> out = new ArrayList<String>();
        for (String name : raw) {
            if (KNOWN_GOVERNANCE.contains(name)) {
                if (!out.contains(name)) out.add(name);
            } else {
                warnings.add("unknown governance '" + name + "', ignored: " + id);
            }
        }
        return out;
    }
}
