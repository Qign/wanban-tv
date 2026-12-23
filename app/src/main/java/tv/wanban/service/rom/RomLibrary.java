package tv.wanban.service.rom;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.util.Log;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.hall.HallCardText;
import tv.wanban.service.nes.NesGameModule;
import tv.wanban.service.nes.NesHeader;

/**
 * A5.1 / A5.2: the white-listed FC library and the state machine behind each card.
 *
 * <p>C-01：条目身份直接用清单里的字符串 slug（如 {@code contra}），不再有数字槽位与
 * {@code 100+} 映射表；行顺序即 {@code fc-rom.json} 的 {@code items[]} 顺序。Nothing here
 * invents a capability: a card is either 未下载 / 下载中 / 就绪 / 失败, and 就绪 is only
 * reported when the file on disk matches the byte count the index promised.
 */
public final class RomLibrary {
    private static final String TAG = "WanbanRom";
    private static final String INDEX_ASSET = "market/fc-rom.json";
    private static final String KEY_ACCELERATOR = "rom_accelerator";

    private static RomLibrary instance;

    private final Context context;
    private final SharedPreferences prefs;
    private final File dir;
    private final Map<String, RomEntry> entries = new LinkedHashMap<String, RomEntry>();
    private final Map<String, String> errors = new HashMap<String, String>();
    private final RomDownloader downloader = new RomDownloader();
    private View target;
    private String repo = "";
    private String base = "";
    private String proxy = "";
    private boolean accelerator;

    private RomLibrary(Context context) {
        Context app = context.getApplicationContext();
        this.context = app == null ? context : app;
        this.prefs = this.context.getSharedPreferences("wanban_local", Context.MODE_PRIVATE);
        this.dir = RomStore.dir(this.context.getFilesDir());
        this.accelerator = prefs.getBoolean(KEY_ACCELERATOR, true);
        readIndex();
    }

    public static synchronized RomLibrary load(Context context) {
        if (instance == null) instance = new RomLibrary(context);
        return instance;
    }

    public static RomLibrary get() { return instance; }

    /** C-01：是否 fc-rom 源条目（按 slug 查表，不再看号段）。 */
    public static boolean isFc(String gameId) {
        return instance != null && gameId != null && instance.entries.containsKey(gameId);
    }

    public static RomEntry entry(String gameId) {
        return instance == null || gameId == null ? null : instance.entries.get(gameId);
    }

    /** 全部 FC 条目 id，按清单 {@code items[]} 顺序。 */
    public String[] ids() {
        return entries.keySet().toArray(new String[0]);
    }

    public void setTarget(View view) { this.target = view; }

    int count() { return entries.size(); }

    /** v0.2.5.9: 精选 ROM 的按键说明；不是本库条目的返回空串。 */
    public String controls(String gameId) {
        RomEntry item = entries.get(gameId);
        return item == null ? "" : item.controls;
    }

    /** v0.2.5.9: 该条目是否人工确认过「方向键 + A 就能玩」。 */
    boolean remotePlayable(String gameId) {
        RomEntry item = entries.get(gameId);
        return item != null && item.remote;
    }

    boolean accelerator() { return accelerator; }

    private void readIndex() {
        String text;
        try {
            AssetManager assets = context.getAssets();
            InputStream in = assets.open(INDEX_ASSET);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int got;
            while ((got = in.read(buffer)) > 0) out.write(buffer, 0, got);
            in.close();
            text = new String(out.toByteArray(), "UTF-8");
        } catch (Exception error) {
            Log.e(TAG, "index.json unreadable: " + error);
            return;
        }
        try {
            JSONObject root = new JSONObject(text);
            repo = root.optString("repo", "");
            base = root.optString("base", "");
            proxy = root.optString("proxy", "");
            JSONArray items = root.optJSONArray("items");
            int total = items == null ? 0 : items.length();
            for (int i = 0; i < total; i++) {
                JSONObject row = items.optJSONObject(i);
                if (row == null) continue;
                /* v0.2.5.9: controls / remote 跟着 index.json 走，遥控器可玩只在人工确认过的条目上标。 */
                boolean remote = row.optBoolean("remote", false);
                RomEntry item = new RomEntry(row.optString("id", "rom" + i),
                        row.optString("name", ""), row.optString("file", ""),
                        row.optLong("size", 0), row.optString("type", ""), row.optInt("year", 0),
                        row.optString("controls", ""), remote);
                /* C-01：身份就是清单 slug，重复 slug 只认第一条。 */
                if (entries.containsKey(item.slug)) continue;
                entries.put(item.slug, item);
                GameRegistry.get().register(new GameMetadata(item.slug, GameMetadata.KIND_FC, item.name, item.glyph(),
                        GameMetadata.DEV_KEYBOARD | GameMetadata.DEV_GAMEPAD
                                | (remote ? GameMetadata.DEV_REMOTE : 0),
                        GameMetadata.LAYOUT_IMMERSIVE,
                        /* v0.2.5.9: 遥控器可玩 = 方向键 + A 就能通关，不再要求第二个动作键。 */
                        remote ? GameMetadata.NEED_DPAD | GameMetadata.NEED_CONFIRM
                                : GameMetadata.NEED_DPAD | GameMetadata.NEED_CONFIRM
                                        | GameMetadata.NEED_SECOND_ACTION,
                        NesGameModule.class,
                        GameMetadata.pad(GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM
                                        | GameMetadata.PAD_SECOND | GameMetadata.PAD_START | GameMetadata.PAD_SELECT,
                                "A", "B", GameMetadata.SECOND_KEY_B, "START"),
                        item.controls, remote));
            }
            GameCatalog.invalidate();
        } catch (Exception error) {
            Log.e(TAG, "index.json malformed: " + error);
        }
    }

    public File file(String gameId) {
        RomEntry item = entries.get(gameId);
        return item == null ? null : RomStore.target(dir, item.file);
    }

    public int state(String gameId) {
        RomEntry item = entries.get(gameId);
        if (item == null) return HallCardText.READY;
        if (downloader.isRunning(gameId)) return HallCardText.DOWNLOADING;
        File file = file(gameId);
        if (RomStore.ready(file, item.bytes)) {
            synchronized (item) {
                if (!item.probed) {
                    item.header = RomStore.probe(file);
                    item.probed = true;
                }
            }
            return HallCardText.READY;
        }
        return errors.containsKey(gameId) ? HallCardText.FAILED : HallCardText.MISSING;
    }

    public int percent(String gameId) { return downloader.percent(gameId); }

    public String error(String gameId) {
        String text = errors.get(gameId);
        return text == null ? "" : text;
    }

    public boolean downloading() { return downloader.busy(); }

    /** Second line of the card, or "" when the id is not a ROM at all. */
    public String cardText(String gameId) {
        RomEntry item = entries.get(gameId);
        if (item != null) return HallCardText.online(item, state(gameId), percent(gameId), error(gameId));
        /* v0.4.0.3: 内置 FC 已下线（NesRom.ALL 为空），没有资产内 ROM 可再生成卡片文案。 */
        return "";
    }

    /**
     * true = 可以立即启动；false = 已发起下载（或正在下载 / 失败待重试），界面只刷新卡片。
     */
    public boolean prepare(String gameId) {
        RomEntry item = entries.get(gameId);
        if (item == null) return true;
        int state = state(gameId);
        if (state == HallCardText.READY) return true;
        if (downloader.isRunning(gameId)) return false;
        start(gameId, item);
        return false;
    }

    private void start(String gameId, RomEntry item) {
        File out = file(gameId);
        if (out == null) return;
        errors.remove(gameId);
        String primary = item.url(repo, base, proxy, accelerator);
        String fallback = item.url(repo, base, proxy, !accelerator);
        synchronized (item) { item.probed = false; }
        downloader.start(gameId, primary, fallback, out, item.bytes, watch);
        refresh();
    }

    public boolean cancel(String gameId) {
        if (!downloader.isRunning(gameId)) return false;
        downloader.cancel(gameId);
        errors.remove(gameId);
        refresh();
        return true;
    }

    /**
     * v0.2.5.2: 大厅「移除游戏」。只删本机下载出来的 ROM（含残留 .part）与失败记录，
     * assets 里的预置 ROM 不碰；删完之后 state() 回到 MISSING，市场里那张卡仍是
     * 「未下载」，随时能重新下载，所以不需要额外的隐藏名单。
     */
    public boolean remove(String gameId) {
        RomEntry item = entries.get(gameId);
        if (item == null) return false;
        if (downloader.isRunning(gameId)) downloader.cancel(gameId);
        errors.remove(gameId);
        synchronized (item) { item.probed = false; }
        File out = file(gameId);
        if (out != null) {
            File part = RomStore.part(out);
            if (part.exists()) part.delete();
            if (out.exists()) out.delete();
        }
        refresh();
        return state(gameId) == HallCardText.MISSING;
    }

    /** 返回键在大厅会先走这里：只要有下载在飞，就先取消，而不是弹退出确认。 */
    public boolean cancelAll() {
        boolean any = false;
        for (String id : new ArrayList<String>(entries.keySet())) {
            if (cancel(id)) any = true;
        }
        return any;
    }

    public String toggleAccelerator() {
        accelerator = !accelerator;
        prefs.edit().putBoolean(KEY_ACCELERATOR, accelerator).apply();
        return acceleratorLine();
    }

    private String acceleratorGate() {
        return proxy == null || proxy.isEmpty() ? "gh-proxy.org"
                : proxy.replace("https://", "").replace("http://", "");
    }

    /** 供设置页显示用的简短开关文案：开=加速(gateway)、关=直连 */
    public String acceleratorOptionText() {
        String gate = acceleratorGate();
        return accelerator ? "加速(" + gate + ")" : "直连";
    }

    public String acceleratorLine() {
        String gate = acceleratorGate();
        String mode = accelerator ? "加速开（" + gate + "）" : "加速关（raw 直连）";
        return "在线 ROM " + entries.size() + " 款 · " + mode + " · 设置页可切换";
    }

    public String downloadLine() {
        if (!downloader.busy()) return "";
        int active = 0;
        int shown = 0;
        for (Map.Entry<String, RomEntry> row : entries.entrySet()) {
            if (!downloader.isRunning(row.getKey())) continue;
            active++;
            shown = Math.max(shown, downloader.percent(row.getKey()));
        }
        if (active == 0) return "";
        return "下载中 " + active + " 项 · " + shown + "% · 返回键取消";
    }

    private final RomDownloader.Watch watch = new RomDownloader.Watch() {
        @Override public void changed() { refresh(); }

        @Override public void failed(String gameId, String error) {
            if (error != null && !error.isEmpty() && !"已取消".equals(error)) errors.put(gameId, error);
            refresh();
        }
    };

    private void refresh() {
        View view = target;
        if (view != null) view.postInvalidate();
    }
}
