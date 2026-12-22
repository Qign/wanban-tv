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
import java.util.Map;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.hall.HallCardText;
import tv.wanban.service.nes.NesGameModule;
import tv.wanban.service.nes.NesHeader;
import tv.wanban.service.nes.NesRom;

/**
 * A5.1 / A5.2: the white-listed FC library and the state machine behind each card.
 *
 * <p>Rows from {@code index.json} are registered into {@link GameRegistry} at ids
 * {@code 100+} so the two built-in ROMs (14 / 15) can never be shadowed. Nothing here
 * invents a capability: a card is either 未下载 / 下载中 / 就绪 / 失败, and 就绪 is only
 * reported when the file on disk matches the byte count the index promised.
 */
public final class RomLibrary {
    private static final String TAG = "WanbanRom";
    private static final String INDEX_ASSET = "roms/index.json";
    private static final String KEY_ACCELERATOR = "rom_accelerator";

    /** ids 100..299 keep the built-ins (14/15) untouched. */
    public static final int BASE_ID = 100;
    public static final int CAPACITY = 200;

    private static RomLibrary instance;

    private final Context context;
    private final SharedPreferences prefs;
    private final File dir;
    private final Map<Integer, RomEntry> entries = new HashMap<Integer, RomEntry>();
    private final Map<Integer, String> errors = new HashMap<Integer, String>();
    private final Map<Integer, NesHeader> builtInHeads = new HashMap<Integer, NesHeader>();
    private final Map<Integer, Long> builtInSizes = new HashMap<Integer, Long>();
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

    public static boolean isOnlineId(int gameId) { return gameId >= BASE_ID && gameId < BASE_ID + CAPACITY; }

    public static RomEntry entry(int gameId) {
        return instance == null ? null : instance.entries.get(gameId);
    }

    public void setTarget(View view) { this.target = view; }

    int count() { return entries.size(); }

    /** v0.2.5.9: 精选 ROM 的按键说明；不是本库条目的返回空串。 */
    public String controls(int gameId) {
        RomEntry item = entries.get(gameId);
        return item == null ? "" : item.controls;
    }

    /** v0.2.5.9: 该条目是否人工确认过「方向键 + A 就能玩」。 */
    boolean remotePlayable(int gameId) {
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
            for (int i = 0; i < total && i < CAPACITY; i++) {
                JSONObject row = items.optJSONObject(i);
                if (row == null) continue;
                /* v0.2.5.9: controls / remote 跟着 index.json 走，遥控器可玩只在人工确认过的条目上标。 */
                boolean remote = row.optBoolean("remote", false);
                RomEntry item = new RomEntry(row.optString("id", "rom" + i),
                        row.optString("name", ""), row.optString("file", ""),
                        row.optLong("size", 0), row.optString("type", ""), row.optInt("year", 0),
                        row.optString("controls", ""), remote);
                int id = BASE_ID + i;
                entries.put(id, item);
                GameRegistry.get().register(new GameMetadata(id, item.name, item.glyph(),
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

    public File file(int gameId) {
        RomEntry item = entries.get(gameId);
        return item == null ? null : RomStore.target(dir, item.file);
    }

    public int state(int gameId) {
        if (!isOnlineId(gameId)) return HallCardText.READY;
        RomEntry item = entries.get(gameId);
        if (item == null) return HallCardText.MISSING;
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

    public int percent(int gameId) { return downloader.percent(gameId); }

    public String error(int gameId) {
        String text = errors.get(gameId);
        return text == null ? "" : text;
    }

    public boolean downloading() { return downloader.busy(); }

    /** Second line of the card, or "" when the id is not a ROM at all. */
    public String cardText(int gameId) {
        RomEntry item = entries.get(gameId);
        if (item != null) return HallCardText.online(item, state(gameId), percent(gameId), error(gameId));
        NesRom rom = NesRom.byId(gameId);
        if (rom == null) return "";
        return HallCardText.builtIn(rom.name, builtInSize(rom), builtInProbe(rom));
    }

    /**
     * true = 可以立即启动；false = 已发起下载（或正在下载 / 失败待重试），界面只刷新卡片。
     */
    public boolean prepare(int gameId) {
        if (!isOnlineId(gameId)) return true;
        RomEntry item = entries.get(gameId);
        if (item == null) return false;
        int state = state(gameId);
        if (state == HallCardText.READY) return true;
        if (downloader.isRunning(gameId)) return false;
        start(gameId, item);
        return false;
    }

    private void start(int gameId, RomEntry item) {
        File out = file(gameId);
        if (out == null) return;
        errors.remove(gameId);
        String primary = item.url(repo, base, proxy, accelerator);
        String fallback = item.url(repo, base, proxy, !accelerator);
        synchronized (item) { item.probed = false; }
        downloader.start(gameId, primary, fallback, out, item.bytes, watch);
        refresh();
    }

    public boolean cancel(int gameId) {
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
    public boolean remove(int gameId) {
        if (!isOnlineId(gameId)) return false;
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
        for (Integer id : new ArrayList<Integer>(entries.keySet())) {
            if (cancel(id)) any = true;
        }
        return any;
    }

    public String toggleAccelerator() {
        accelerator = !accelerator;
        prefs.edit().putBoolean(KEY_ACCELERATOR, accelerator).apply();
        return acceleratorLine();
    }

    public String acceleratorLine() {
        String gate = proxy == null || proxy.isEmpty() ? "gh-proxy.org"
                : proxy.replace("https://", "").replace("http://", "");
        String mode = accelerator ? "加速开（" + gate + "）" : "加速关（raw 直连）";
        return "在线 ROM " + entries.size() + " 款 · " + mode + " · 设置页可切换";
    }

    public String downloadLine() {
        if (!downloader.busy()) return "";
        int active = 0;
        int shown = 0;
        for (Map.Entry<Integer, RomEntry> row : entries.entrySet()) {
            if (!downloader.isRunning(row.getKey())) continue;
            active++;
            shown = Math.max(shown, downloader.percent(row.getKey()));
        }
        if (active == 0) return "";
        return "下载中 " + active + " 项 · " + shown + "% · 返回键取消";
    }

    private final RomDownloader.Watch watch = new RomDownloader.Watch() {
        @Override public void changed() { refresh(); }

        @Override public void failed(int gameId, String error) {
            if (error != null && !error.isEmpty() && !"已取消".equals(error)) errors.put(gameId, error);
            refresh();
        }
    };

    private void refresh() {
        View view = target;
        if (view != null) view.postInvalidate();
    }

    private NesHeader builtInProbe(NesRom rom) {
        NesHeader head = builtInHeads.get(rom.id);
        if (head != null) return head;
        try {
            InputStream in = context.getAssets().open("roms/" + rom.asset);
            byte[] window = new byte[16];
            int got = 0;
            while (got < window.length) {
                int read = in.read(window, got, window.length - got);
                if (read <= 0) break;
                got += read;
            }
            in.close();
            head = NesHeader.parse(window, got, builtInSize(rom));
        } catch (Exception error) {
            Log.e(TAG, "asset header " + rom.asset + ": " + error);
            head = NesHeader.NONE;
        }
        builtInHeads.put(rom.id, head);
        return head;
    }

    private long builtInSize(NesRom rom) {
        Long cached = builtInSizes.get(rom.id);
        if (cached != null) return cached;
        long total = 0;
        try {
            InputStream in = context.getAssets().open("roms/" + rom.asset);
            byte[] buffer = new byte[16384];
            int got;
            while ((got = in.read(buffer)) > 0) total += got;
            in.close();
        } catch (Exception error) {
            Log.e(TAG, "asset size " + rom.asset + ": " + error);
            total = 0;
        }
        builtInSizes.put(rom.id, total);
        return total;
    }
}
