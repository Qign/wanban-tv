package tv.wanban.service.nes;

import static tv.wanban.core.ui.UiTokens.*;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.view.KeyEvent;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import tv.wanban.sdk.GameModule;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.input.GamepadInput;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.service.rom.RomLibrary;
import tv.wanban.service.rom.RomEntry;

/**
 * A3–A7: NES games running on the bundled libretro FCEUmm core.
 *
 * <p>This is the L2 engine module: {@link ArcadeView} owns the lifecycle and the
 * key dispatch, everything the core needs (video, audio, input, savestate) is
 * provided by {@link NesCore} plus the native bridge.
 */
public final class NesGameModule implements GameModule {
    /* libretro joypad bit ids, they double as the masks sent to the core */
    public static final int BIT_B = 1;
    static final int BIT_Y = 1 << 1;
    public static final int BIT_SELECT = 1 << 2;
    public static final int BIT_START = 1 << 3;
    public static final int BIT_UP = 1 << 4;
    public static final int BIT_DOWN = 1 << 5;
    public static final int BIT_LEFT = 1 << 6;
    public static final int BIT_RIGHT = 1 << 7;
    public static final int BIT_A = 1 << 8;

    /** A4: CANCEL never reaches the core and is always consumed. */
    public static final int KEY_CANCEL = 1 << 20;
    public static final int KEY_NONE = 0;

    private static final float SAFE = 24f;
    private static final float CANVAS_W = 1280f;
    private static final float CANVAS_H = 720f;

    private final Context context;
    private final NesAudio audio = new NesAudio();
    private SharedPreferences prefs;
    private boolean sound = true;
    private final int[] pixels = new int[NesCore.W * NesCore.H];
    private final Paint paint = new Paint();
    private final Rect destination = new Rect();

    private Bitmap bitmap;
    private NesRom rom;
    /** Non-null when the current card is a downloaded whitelist ROM. */
    private File external;
    private String externalName;
    private File stateFile;

    /** Title shown in-game: built-in ROM name, or the whitelist title. */
    private String displayName() {
        if (rom != null) return rom.name;
        return externalName == null || externalName.isEmpty() ? "FC ROM" : externalName;
    }

    private boolean running;
    private boolean paused;
    private boolean coreReady;
    public String message;

    /**
     * v0.2.5.5: START / SELECT 这类"瞬发键"的最短按住时长。
     * 遥控器一次点按 down→up 常常短于一帧（16.7ms），核心在自己帧边界采样，
     * 于是这次按下被整个丢掉 —— 坦克大战卡在标题选项页就是这么来的。
     */
    public static final long TAP_HOLD_MS = 120;
    /** v0.2.5.7（修法B）：摇杆死区，低于这个值的轴不算方向，避免手柄漂移让角色自己走。 */
    public static final float AXIS_DEAD = 0.15f;
    /** 当前按住的瞬发键按下时刻，用来算还差多少毫秒才允许抬手。 */
    private final java.util.HashMap<Integer, Long> tapDownAt = new java.util.HashMap<>();
    /** 已经抬手但还没满最短保持的键，到点由 latchTapReleases 真正清位。 */
    private final java.util.HashMap<Integer, Long> tapReleaseAt = new java.util.HashMap<>();

    private int held;
    /* v0.2.5.7（修法B）：手柄方向回到 Android 标准的“电平”语义——每帧读一次当前轴值，
       位在就一直走，回中才清；不再有 260ms 续命 / 过期清位这套自定义逻辑。 */
    private int axisHeld;
    private int lastMask = -1;
    private int frameCount;
    private long lastFrameAt;
    private int targetFps = 60;

    public NesGameModule(Context context) {
        this.context = context.getApplicationContext();
        prefs = this.context.getSharedPreferences("wanban_local", Context.MODE_PRIVATE);
        sound = prefs.getBoolean("sound_on", false);
        paint.setFilterBitmap(false);
        paint.setAntiAlias(false);
        paint.setDither(false);
        layout();
    }

    /**
     * A5.2 / C-01：FC 类内容（随包资产 ROM 与 fc-rom 在线清单）统一按注册元数据的 kind 判定，
     * 不再看数字号段。
     */
    public static boolean isNes(String screen) {
        if (screen == null || screen.isEmpty()) return false;
        tv.wanban.sdk.GameMetadata meta = tv.wanban.sdk.GameRegistry.get().find(screen);
        return meta != null && (tv.wanban.sdk.GameMetadata.KIND_FC.equals(meta.kind)
                || tv.wanban.sdk.GameMetadata.KIND_NES.equals(meta.kind));
    }

    /**
     * A4: raw key -> core bit. Returns {@link #KEY_CANCEL} for keys that must be
     * swallowed and {@link #KEY_NONE} for keys this game does not use.
     */
    public static int bit(int keyCode, boolean controller) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP: return BIT_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return BIT_DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return BIT_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return BIT_RIGHT;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_BUTTON_A: return BIT_A;
            case KeyEvent.KEYCODE_BUTTON_B: return BIT_B;
            case KeyEvent.KEYCODE_MENU:
            /* ②: 遥控器/"设置"键在不同电视上的键值不同，统一当成 START 别名的同一路输入，
               START 短按透传、长按弹面板的判定因此对三个键完全一致。 */
            case KeyEvent.KEYCODE_SETTINGS:
            case KeyEvent.KEYCODE_TV_CONTENTS_MENU:
            /* (1): 华为/部分安卓电视遥控器的"三条横线"其实是 ContextMenu 语义，
               对应 257(TV_MEDIA_CONTEXT_MENU) 或 110(BUTTON_MODE)，一并当 START 别名。 */
            case KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU:
            case KeyEvent.KEYCODE_BUTTON_MODE:
            case KeyEvent.KEYCODE_BUTTON_START: return BIT_START;
            case KeyEvent.KEYCODE_BUTTON_SELECT: return BIT_SELECT;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE: return KEY_CANCEL;
        }
        if (controller) return KEY_NONE;
        switch (keyCode) {
            case KeyEvent.KEYCODE_W: return BIT_UP;
            case KeyEvent.KEYCODE_S: return BIT_DOWN;
            case KeyEvent.KEYCODE_A: return BIT_LEFT;
            case KeyEvent.KEYCODE_D: return BIT_RIGHT;
            case KeyEvent.KEYCODE_J:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER: return BIT_A;
            case KeyEvent.KEYCODE_K:
            case KeyEvent.KEYCODE_B:
            case KeyEvent.KEYCODE_SPACE: return BIT_B;
            case KeyEvent.KEYCODE_P: return BIT_START;
        }
        return KEY_NONE;
    }

    /**
     * Binds this module to a hall card. Built-in ids keep using the asset ROM;
     * whitelist ids point at the downloaded file under files/nes/rom/dl.
     */
    private String sessionId;
    private boolean sessionSaved;
    private File sessionRomFile;
    private long sessionRomLength, sessionRomModified;
    public boolean hasSavedSession(String id) {
        return sessionSaved && savedSessionValid(id, sessionId, stateFile, sessionRomFile, sessionRomLength, sessionRomModified);
    }
    public static boolean savedSessionValid(String id, String sessionId, File state, File rom, long length, long modified) {
        return id != null && id.equals(sessionId) && state != null && state.isFile() && state.length() > 0
                && (rom == null || rom.isFile() && rom.length() == length && rom.lastModified() == modified);
    }

    public void setRom(String screen) {
        sessionSaved = false;
        sessionId = screen;
        /* 核心侧连发键来自分发声明 input.turbo.core（按按键名映射到 NES 位），宿主不识别游戏类型。 */
        autofireBits = 0;
        tv.wanban.sdk.GameMetadata meta = tv.wanban.sdk.GameRegistry.get().find(screen);
        if (meta != null) {
            for (String key : meta.pad.turboCore) {
                if ("a".equals(key)) autofireBits |= BIT_A;
                else if ("b".equals(key)) autofireBits |= BIT_B;
            }
        }
        rom = NesRom.byId(screen);
        if (rom != null) {
            external = null;
            externalName = null;
            return;
        }
        RomEntry entry = RomLibrary.entry(screen);
        RomLibrary library = RomLibrary.get();
        external = (entry == null || library == null) ? null : library.file(screen);
        externalName = entry == null ? null : entry.name;
    }

    /* ---------------- GameModule ---------------- */

    /* v0.2.5.1: 启动/运行失败收口。blocked=true 表示本次会话已经废掉，UI 应回大厅。 */
    public boolean blocked;

    public boolean blocked() { return blocked; }

    public String message() { return message; }

    /** 任何一步失败都走这里：标记 blocked、写盘日志、静音并释放音频，绝不把异常抛给 onDraw。 */
    private void fatal(String text, Throwable error) {
        blocked = true;
        running = false;
        coreReady = false;
        message = text;
        NesLog.e("nes", text, error);
        try { NesCore.setAudioEnabled(false); } catch (Throwable ignored) { }
        try { audio.release(); } catch (Throwable ignored) { }
    }

    @Override public void start(long now) {
        releaseInputs();
        paused = false;
        running = false;
        blocked = false;
        message = null;
        frameCount = 0;
        lastFrameAt = 0;
        lastMask = -1;
        stateFile = null;
        if (rom == null && external == null) {
            message = "未找到 ROM";
            return;
        }
        NesLog.init(context);
        NesLog.i("nes", "开始会话 rom=" + (rom == null ? String.valueOf(external) : rom.asset)
                + " sound=" + sound);
        try {
            if (!boot()) {
                blocked = true;
                NesLog.w("nes", "boot 失败: " + message);
                return;
            }
            restoreState();
            audioStart();
            running = true;
            NesLog.i("nes", "会话就绪 fps=" + targetFps + " 采样率=" + NesCore.sampleRate());
        } catch (UnsatisfiedLinkError error) {
            fatal("模拟器核心缺失，无法启动", error);
        } catch (Throwable error) {
            fatal("模拟器启动失败", error);
        }
    }

    /**
     * A2: a real restart. {@link #start(long)} deliberately resumes the snapshot
     * saved when the panel opened, which is what made 重新开始 look broken: the
     * game came back exactly where it was paused. Here the core is torn down,
     * the stored snapshot for this ROM is deleted and the core is booted fresh,
     * so the console restarts from its own title screen.
     */
    public void restart(long now) {
        releaseInputs();
        paused = false;
        running = false;
        message = null;
        frameCount = 0;
        lastFrameAt = 0;
        lastMask = -1;
        if (coreReady) {
            NesCore.reset();
            NesCore.destroy();
            coreReady = false;
        }
        if (rom == null && external == null) {
            message = "未找到 ROM";
            return;
        }
        if (!boot()) return;
        clearState();
        audioStart();
        running = true;
    }

    @Override public void draw(Canvas canvas, long now) {
        canvas.drawColor(0xff000000);
        if (!running) {
            note(canvas, message == null ? "模拟器未就绪" : message);
            return;
        }
        /* v0.2.5.5: 瞬发键的挂起抬手即使暂停也要到点清位，别让 START 卡在按下态。 */
        latchTapReleases(now);
        /* v0.2.5.7（修法B）：方向不再按时间过期，这里只剩推进帧。 */
        if (!paused) pumpFrames(now);
        if (bitmap != null) canvas.drawBitmap(bitmap, null, destination, paint);
        label(canvas, displayName(), destination.left + 12, destination.top + 26, 20, TEXT_PRIMARY, true);
        /* 版权提示只属于 APK 内置的两款 ROM；在线白名单的 ROM 由用户自行下载。 */
        if (rom != null) {
            label(canvas, NesRom.RIGHTS_NOTICE, destination.right - 12, destination.bottom - 12, 15, TEXT_MUTED, false);
        }
        if (paused) label(canvas, "暂停中", destination.left + 12, destination.bottom - 12, 16, TEXT_MUTED, false);
    }

    /** v0.2.5.5: 只有 START / SELECT 需要"最短按住"，方向键与 A/B 保持原样手感。 */
    public static boolean isTapKey(int action) {
        return action == BIT_START || action == BIT_SELECT;
    }

    @Override public boolean onKeyDown(int action, long now) {
        if (action == KEY_NONE || action == KEY_CANCEL) return false;
        /* v0.2.5.2: 记录“实体按键现在按着谁”，固件长按方向键靠它判断该不该清位。 */
        held |= action;
        if (isTapKey(action)) {
            tapReleaseAt.remove(action);
            tapDownAt.put(action, now);
        }
        return true;
    }

    @Override public boolean onKeyUp(int action, long now) {
        if (action == KEY_NONE || action == KEY_CANCEL) return false;
        /*
         * v0.2.5.5: 瞬发键抬手先挂起，够 120ms 才真正清位。
         * 遥控器"短促一点"的菜单键因此至少能送出 7 帧 START，标题画面一定收得到。
         */
        if (isTapKey(action)) {
            Long down = tapDownAt.remove(action);
            long from = down == null ? now : down;
            long due = from + TAP_HOLD_MS;
            if (due > now) {
                tapReleaseAt.put(action, due);
                return true;
            }
            tapReleaseAt.remove(action);
        }
        held &= ~action;
        return true;
    }

    /** v0.2.5.5: 到点的瞬发键在这里清位，由 draw 每帧拉一次。 */
    private void latchTapReleases(long now) {
        if (tapReleaseAt.isEmpty()) return;
        java.util.Iterator<java.util.Map.Entry<Integer, Long>> it = tapReleaseAt.entrySet().iterator();
        while (it.hasNext()) {
            java.util.Map.Entry<Integer, Long> entry = it.next();
            if (now < entry.getValue()) continue;
            held &= ~entry.getKey();
            it.remove();
        }
    }

    @Override public void pause(long now) {
        paused = true;
        /* v0.2.5.7（修法B）：暂停时清掉摇杆电平，避免面板关掉后角色自己往前走。 */
        axisHeld = 0;
        audio.pause();
        saveState();
    }

    @Override public void resume(long now) {
        paused = false;
        lastFrameAt = 0;
        audio.play();
    }

    @Override public boolean isPaused() { return paused; }

    @Override public void releaseInputs() {
        held = 0;
        axisHeld = 0;
        tapDownAt.clear();
        tapReleaseAt.clear();
        lastMask = -1;
        if (running) NesCore.setButtons(0);
    }

    @Override public void setMovement(float x, float y) { /* NES uses the dpad only */ }

    @Override public void stop() {
        saveState();
        audio.release();
        releaseInputs();
        running = false;
        paused = false;
        lastFrameAt = 0;
    }

    /**
     * v0.2.5.1: one switch for the whole game - the pause panel cell and the settings row drive the
     * same value, persisted in wanban_local so it survives reboots and ROM switches.
     */
    public void setSound(boolean on) {
        sound = on;
        try { NesCore.setAudioEnabled(on); } catch (Throwable ignored) { /* 核心未加载时只记状态 */ }
        audio.setEnabled(on);
        if (prefs != null) prefs.edit().putBoolean("sound_on", on).apply();
    }

    boolean sound() { return sound; }

    /** Binds the Java sink, then builds the AudioTrack at the rate the core reported. */
    private void audioStart() {
        try {
            NesCore.bindAudio(audio);
            NesCore.setAudioEnabled(sound);
            audio.setEnabled(sound);
            audio.start(NesCore.sampleRate());
            NesLog.i("nes", "音频就绪 rate=" + audio.rate());
        } catch (Throwable error) {
            /* 音频失败只降级为静音，不能连带把整个游戏带下去。 */
            NesLog.e("nes", "音频初始化失败，静音运行", error);
            try { audio.release(); } catch (Throwable ignored) { }
        }
    }

    /**
     * v0.2.5.7（修法B）：手柄方向走 Android 标准映射 —— 这里只收每帧采样的摇杆电平，
     * 不做续命、不做过期，推住就一直是这个方向，回中立刻松开。
     */
    public void setAxes(int bits) {
        axisHeld = bits & (BIT_UP | BIT_DOWN | BIT_LEFT | BIT_RIGHT);
    }

    /**
     * v0.2.5.7（修法B）：摇杆电平 -> 方向位。死区外的轴各自置位，所以斜向也能同时成立；
     * 死区值取 0.15，和 {@link GamepadInput} 的摇杆死区保持同一口径。
     */
    public static int axesBits(float x, float y) {
        int bits = 0;
        if (x > AXIS_DEAD) bits |= BIT_RIGHT;
        else if (x < -AXIS_DEAD) bits |= BIT_LEFT;
        if (y > AXIS_DEAD) bits |= BIT_DOWN;
        else if (y < -AXIS_DEAD) bits |= BIT_UP;
        return bits;
    }

    /** v0.2.5.7（修法B）：实体按键位与摇杆电平互不覆盖，取并集就是最终按键掩码。 */
    public static int combine(int held, int axisHeld) {
        return held | axisHeld;
    }

    int mask() { return combine(held, axisHeld); }

    /* ---------------- core plumbing ---------------- */

    /**
     * Absolute path of the core when the package extracts its native libraries,
     * or null when the .so stays inside the APK (extractNativeLibs=false). In the
     * latter case {@link NesCore} is asked to map it by soname instead, so the
     * player never sees "missing core" on a phone install.
     */
    private String resolveCorePath() {
        File extracted = new File(context.getApplicationInfo().nativeLibraryDir,
                NesCore.CORE_SO);
        if (extracted.exists()) return extracted.getAbsolutePath();
        try {
            System.loadLibrary("fceumm_libretro_android");
        } catch (Throwable ignored) {
            /* the native side still gets a chance to dlopen the soname */
        }
        return null;
    }

    private boolean boot() {
        try {
            return bootChecked();
        } catch (UnsatisfiedLinkError error) {
            /* v0.4.0.7: 走到这里时 .so 已经加载成功（ensureLoaded 先过了），抛的是
             * "No implementation found" —— so 里的 JNI 符号与 Java 类包名对不上
             * （例如搬包后没重编 so），不是文件缺失，别再误导成「原生库缺失」。 */
            message = "模拟器组件版本不匹配，请更新应用";
            NesLog.e("nes", "boot UnsatisfiedLinkError", error);
            return false;
        } catch (Throwable error) {
            message = "模拟器核心异常";
            NesLog.e("nes", "boot threw", error);
            return false;
        }
    }

    private boolean bootChecked() {
        NesLog.init(context);
        NesLog.i("nes", "boot 开始 core=" + NesCore.CORE_SO);
        if (!NesCore.ensureLoaded()) {
            message = "模拟器核心加载失败";
            NesLog.e("nes", "ensureLoaded 失败", null);
            return false;
        }
        File base = new File(context.getFilesDir(), "nes");
        File system = new File(base, "system");
        File save = new File(base, "save");
        if (!system.exists()) system.mkdirs();
        if (!save.exists()) save.mkdirs();
        String corePath = resolveCorePath();
        NesLog.i("nes", "create corePath=" + corePath + " system=" + system.getAbsolutePath());
        if (!NesCore.create(corePath, system.getAbsolutePath(), save.getAbsolutePath())) {
            message = corePath == null ? "缺少模拟器核心" : "模拟器核心初始化失败";
            coreReady = false;
            return false;
        }
        coreReady = true;

        File romFile;
        try {
            /* 内置 ROM 走 assets 解包；白名单 ROM 直接读下载好的文件。 */
            romFile = rom != null ? unpackRom() : external;
            if (romFile == null || !romFile.exists() || romFile.length() <= 0) {
                message = rom != null ? "缺少 " + rom.asset : "ROM 文件不存在，请在大厅重新下载";
                return false;
            }
            stateFile = new File(new File(base, "state"), romHash(romFile) + ".sav");
        } catch (Throwable error) {
            message = "ROM 准备失败";
            return false;
        }
        NesLog.i("nes", "load rom=" + romFile.getAbsolutePath() + " bytes=" + romFile.length());
        if (!NesCore.load(romFile.getAbsolutePath())) {
            message = "ROM 无法载入";
            return false;
        }
        if (bitmap == null) {
            bitmap = Bitmap.createBitmap(NesCore.W, NesCore.H, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(0xff000000);
        }
        int fps = NesCore.fps();
        targetFps = fps >= 30 && fps <= 70 ? fps : 60;
        return true;
    }

    private File unpackRom() throws IOException {
        File dir = new File(new File(context.getFilesDir(), "nes"), "rom");
        if (!dir.exists()) dir.mkdirs();
        File out = new File(dir, rom.asset);
        long expected = -1;
        try {
            expected = context.getAssets().openFd("roms/" + rom.asset).getLength();
        } catch (IOException ignored) { /* some asset packs hide the descriptor */ }
        if (out.exists() && out.length() > 0 && (expected <= 0 || out.length() == expected)) return out;

        InputStream in = context.getAssets().open("roms/" + rom.asset);
        FileOutputStream stream = new FileOutputStream(out);
        byte[] buffer = new byte[16384];
        int read;
        while ((read = in.read(buffer)) > 0) stream.write(buffer, 0, read);
        stream.close();
        in.close();
        return out;
    }

    private String romHash(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        FileInputStream in = new FileInputStream(file);
        byte[] buffer = new byte[16384];
        int read;
        while ((read = in.read(buffer)) > 0) digest.update(buffer, 0, read);
        in.close();
        StringBuilder hex = new StringBuilder();
        for (byte value : digest.digest()) hex.append(String.format("%02x", value));
        return hex.toString();
    }

    private void restoreState() {
        if (stateFile == null || !stateFile.exists()) return;
        try {
            byte[] data = readAll(stateFile);
            if (data.length > 0) NesCore.loadState(data, data.length);
        } catch (Throwable ignored) { }
    }

    /**
     * v0.2.5.1: 暂停面板「返回大厅·重新」用 —— 先丢弃存档再退出，下次进游戏从标题画面开始。
     */
    public void discardSavedSession(String id) {
        if (id != null && id.equals(sessionId)) discardState();
    }

    public void discardState() {
        sessionSaved = false;
        clearState();
        stateFile = null;
    }

    /** Drops the snapshot of this ROM; used by {@link #restart(long)} only. */
    private void clearState() {
        if (stateFile == null) return;
        try {
            if (stateFile.exists() && !stateFile.delete()) stateFile.deleteOnExit();
        } catch (Throwable ignored) { }
    }

    private void saveState() {
        if (!running || stateFile == null) return;
        try {
            int size = NesCore.stateSize();
            if (size <= 0) return;
            byte[] buffer = new byte[size];
            int written = NesCore.saveState(buffer);
            if (written <= 0) return;
            File parent = stateFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            FileOutputStream out = new FileOutputStream(stateFile);
            out.write(buffer, 0, written);
            out.close();
            sessionSaved = true;
            sessionRomFile = external;
            sessionRomLength = external == null ? 0 : external.length();
            sessionRomModified = external == null ? 0 : external.lastModified();
        } catch (Throwable ignored) { }
    }

    private static byte[] readAll(File file) throws IOException {
        FileInputStream in = new FileInputStream(file);
        byte[] data = new byte[(int) file.length()];
        int offset = 0;
        while (offset < data.length) {
            int read = in.read(data, offset, data.length - offset);
            if (read <= 0) break;
            offset += read;
        }
        in.close();
        if (offset == data.length) return data;
        byte[] trimmed = new byte[offset];
        System.arraycopy(data, 0, trimmed, 0, offset);
        return trimmed;
    }

    private void pumpFrames(long now) {
        if (!coreReady) return;
        if (lastFrameAt == 0) {
            lastFrameAt = now;
            return;
        }
        long elapsed = now - lastFrameAt;
        int frames = (int) (elapsed / (1000.0 / targetFps));
        if (frames <= 0) return;
        if (frames > 3) frames = 3;
        lastFrameAt = now;
        for (int i = 0; i < frames; i++) runFrame();
    }

    /** 4 帧按下 / 4 帧松开，约 7.5 Hz 的脉冲节奏；只翻转 bits 里声明的连发键。 */
    public static final int AUTOFIRE_HOLD_FRAMES = 4, AUTOFIRE_GAP_FRAMES = 4;
    /** 当前游戏声明为核心侧连发的键位（input.turbo.core）。 */
    private int autofireBits;

    public static int autofireMask(int held, int frame, int bits) {
        if (bits == 0 || (held & bits) == 0) return held;
        int phase = frame % (AUTOFIRE_HOLD_FRAMES + AUTOFIRE_GAP_FRAMES);
        return phase < AUTOFIRE_HOLD_FRAMES ? held : (held & ~bits);
    }

    private void runFrame() {
        /* 连发键由分发声明决定（FC 的 input.turbo.core = ["b"]），未声明时原样透传。 */
        int mask = autofireMask(mask(), frameCount, autofireBits);
        if (mask != lastMask) {
            NesCore.setButtons(mask);
            lastMask = mask;
        }
        int status;
        try {
            status = NesCore.runFrame(pixels);
        } catch (Throwable error) {
            fatal("模拟器运行异常", error);
            return;
        }
        /* -4 来自 native 崩溃守护：核心内部触发了 SIGSEGV/SIGBUS。 */
        if (status == -4) {
            fatal("模拟器崩溃，已返回大厅", null);
            return;
        }
        frameCount++;
        if (status >= 0 && bitmap != null) bitmap.setPixels(pixels, 0, NesCore.W, 0, 0, NesCore.W, NesCore.H);
    }


    /** A7: 256 x 240 kept at 4:3, scaled with nearest neighbour, centred in the 16:9 canvas. */
    private void layout() {
        float scale = Math.min((CANVAS_W - SAFE * 2) / NesCore.W, (CANVAS_H - SAFE * 2) / NesCore.H);
        int width = Math.round(NesCore.W * scale);
        int height = Math.round(NesCore.H * scale);
        int left = Math.round((CANVAS_W - width) / 2f);
        int top = Math.round((CANVAS_H - height) / 2f);
        destination.set(left, top, left + width, top + height);
    }

    private void note(Canvas canvas, String text) {
        paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        paint.setTextSize(26);
        paint.setColor(TEXT_PRIMARY);
        canvas.drawText(text, (CANVAS_W - paint.measureText(text)) / 2f, CANVAS_H / 2f, paint);
    }

    private void label(Canvas canvas, String text, float x, float y, float size, int color, boolean bold) {
        paint.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        paint.setTextSize(size);
        paint.setColor(color);
        float drawX = x;
        if (!bold) drawX = x - paint.measureText(text);
        canvas.drawText(text, drawX, y, paint);
    }
}
