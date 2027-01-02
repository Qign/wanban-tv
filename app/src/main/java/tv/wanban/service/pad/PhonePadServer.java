package tv.wanban.service.pad;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.input.GamepadInput;

/**
 * v0.3.0.2: TV 端内置局域网服务（HTTP 托管 H5 手柄页 + 原生 WebSocket 上报通道）。
 *
 * <p>v0.3.0.2 起，所有会阻塞的动作（端口绑定、局域网 IP 探测、持久配对 token 准备）
 * 都只允许在后台线程执行：界面线程只调 {@link #requestStart()} / {@link #requestRefresh()} /
 * {@link #requestStop()}，随后读 {@link #preparing()} / {@link #error()} / {@link #url()} 这些缓存值。
 * 准备超时由 {@link #armPrepareGuard()} 兜底，超时就把可读错误推到浮层。
 *
 * <p>零第三方依赖：HTTP 解析、WebSocket 握手/帧编解码、token 生成全部手写，只用 JDK + Android 基础 API。
 * 服务只在应用前台时监听固定端口 {@link PhonePadLink#PORT}，退出应用立即关闭。
 *
 * <p>输入语义：手机上报 {@code A/B/X/Y/LB/RB/LT/RT/START/SELECT/DPAD_*} 与左摇杆，
 * 服务端翻译成 Android 手柄键码与 leftX/leftY 后交给 {@link Listener}，
 * 由 {@link ArcadeView} 注入既有 {@link GamepadInput}——没有任何旁路映射。
 */
public final class PhonePadServer {

    public interface Listener {
        /** 语义按键已翻译成实体手柄键码。 */
        void onPhonePadKey(int keyCode, boolean down);

        /** 左摇杆归一化值（已夹到 [-1,1] 并去死区）。 */
        void onPhonePadAxis(float x, float y);

        /** 连接状态变化（已连接 / 断开 / 过期），供界面刷新。 */
        void onPhonePadChanged();

        /**
         * v0.3.0.6：手机发来的控制指令（不是手柄按键）。
         *
         * <p>目前只有 {@code pause} / {@code resume} 两个动作，对应 H5 上那颗实体手柄
         * 没有的「暂停」按钮，以及本地暂停卡片上的「继续游戏」。
         */
        void onPhonePadControl(String action);

        /**
         * v0.4.0.x：手机键鼠模式的键盘按键（H5 上的 QWERTY）。
         *
         * <p>与 {@link #onPhonePadKey} 严格分开，不能合并：手柄键要翻译成 Android 手柄键码
         * 并走手柄直通链路，键盘键要按普通键盘语义注入——方向键挪焦点、Enter 确认、
         * 字母按原始键码走文本输入。混在一起会让字母键被 {@code GamepadInput.buttonForKeyCode}
         * 翻成手柄动作。
         *
         * @param keyCode     Android 键码，由前端按同一口径算好（字母 29+，数字 7+）
         * @param down        true 按下 / false 抬起
         * @param repeatCount 长按重复计数，首次按下为 0；前端只有布尔量，重复时给 1
         */
        void onPhonePadKeyboard(int keyCode, boolean down, int repeatCount);

        /**
         * 源配置通道（D-061）：手机 H5 发来的 {@code type:hub} 报文，供设置页扫码弹窗同步回传结果。
         * 默认空实现，旧监听者无需改动。
         */
        default void onPhonePadHub(String json) { }
        default void onPhonePadMouse(String action,String button,float dx,float dy) { }
        default void onPhonePadMode(String mode) { }
    }

    /** 握手限时；已准入连接由五秒心跳 watchdog 关闭，避免读超时切断半帧。 */
    private static final int HANDSHAKE_TIMEOUT_MS = 8000;
    private static final int WS_READ_TIMEOUT_MS = 1000;

    private static final String WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final String PAGE_ASSET = "www/handheld.html";
    /** 手机端竖屏通用入口页（源配置 / 手柄 / 调试），不改旧手柄页。 */
    private static final String HUB_ASSET = "www/hub.html";

    /*
     * v0.3.0.5：两种断开原因。都会先以文本帧推一条 bye，再补 WebSocket close 帧，
     * 手机据此显示具体原因并回到重连页，而不是只看到一句"连接已断开"。
     */
    /** TV 侧把设置页「手机手柄」开关关掉时使用。 */
    public static final String CLOSE_DISABLED = "电视已关闭手机手柄";
    /** 新手机扫码抢占时发给被顶掉的旧手机。 */
    public static final String CLOSE_TAKEOVER = "已被另一台手机接管";

    private final Context context;
    private final Listener listener;
    public final PhonePadLink link = new PhonePadLink();
    private final SecureRandom random = new SecureRandom();

    private volatile ServerSocket serverSocket;
    private volatile Socket clientSocket;
    /* v0.3.0.5：当前这条 WebSocket 的输出流。关服务 / 抢占时要靠它把 close 帧推给对方。 */
    private volatile OutputStream clientOut;
    private volatile boolean running;
    private volatile boolean stopping;
    private volatile boolean resetting;
    private volatile String error = "";
    public volatile String url = "";
    private volatile String gameId = "";
    private volatile String padStyle = "joystick";

    /* v0.3.0.2：准备超时兜底 —— 端口绑定 / IP 探测 / token 发放一旦迟迟不返回，
     * 也要在浮层里给出可读错误，而不是让界面干等。 */
    private static final long PREPARE_TIMEOUT_MS = 2_500L;
    private static final long IP_TIMEOUT_MS = 1_500L;

    /** 后台是否正在准备二维码，UI 线程只读这一个布尔值。 */
    private volatile boolean preparing;
    /** 当前浮层会话是否还开着：关掉后迟到的后台任务结果一律丢弃。 */
    private volatile boolean sessionOpen;
    /** 上一次 IP 探测是否超时（用于区分"没网"和"网卡卡住"）。 */
    private volatile boolean ipTimedOut;
    /** 准备轮次代号：关闭/重开/刷新都会换号，旧超时守卫据此自行失效。 */
    private volatile int prepareGen;

    public PhonePadServer(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    public PhonePadLink link() { return link; }

    public String url() { return url; }

    /** 同一会话的通用入口地址（/hub）：一个二维码覆盖源配置、手机手柄与后续调试模式。 */
    public String hubUrl() {
        String current = url;
        if (current == null || current.isEmpty()) return "";
        return current.replace("/handheld?", "/hub?");
    }

    boolean running() { return running; }

    /** 服务是否已绑定端口（设置页按需拉起扫码弹窗时判断）。 */
    public boolean isRunning() { return running; }

    String error() { return error; }

    public void setGameId(String gameId) { this.gameId = gameId == null ? "" : gameId; }
    public void setPlayerSlot(int player) {
        int next=Math.max(0,Math.min(4,player));if(link.playerSlot()==next)return;
        link.setPlayerSlot(next);
        final OutputStream expected=clientOut;
        if(expected==null)return;
        Thread notify=new Thread(()->{
            synchronized(PhonePadServer.this){
                if(expected!=clientOut)return;
                try { send(expected,welcome()); } catch(IOException ignored) {}
            }
        },"phone-player");notify.setDaemon(true);notify.start();
    }
    private String welcome() {
        return "{\"type\":\"welcome\",\"slot\":"+link.playerSlot()+",\"gameId\":\""+escape(gameId)+"\",\"padStyle\":\""+padStyle+"\"}";
    }

    public void setPadStyle(String padStyle) {
        this.padStyle = "dpad".equals(padStyle) ? "dpad" : "joystick";
    }

    /**
     * 启动服务并发放首张二维码；重复调用是幂等的。
     *
     * <p>v0.3.0.2：本方法含端口绑定与 token 发放，只允许在后台线程调用，
     * 界面线程请走 {@link #requestStart()}。
     */
    void start() {
        synchronized (this) {
            if (running) return;
            stopping = false;
        }
        /* v0.3.0.3：bind 是阻塞系统调用，绝不能在监视器里做，否则读状态的线程要跟着排队。 */
        ServerSocket socket = null;
        try {
            socket = new ServerSocket();
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(PhonePadLink.PORT), 4);
        } catch (IOException e) {
            closeQuietly(socket);
            synchronized (this) {
                running = false;
                serverSocket = null;
                error = "端口 " + PhonePadLink.PORT + " 被占用";
            }
            return;
        }
        /* 绑定期间浮层可能已被返回键关掉：此时必须立刻把端口还回去，不能留下无主服务。 */
        if (!sessionOpen) {
            closeQuietly(socket);
            return;
        }
        synchronized (this) {
            serverSocket = socket;
            running = true;
            error = "";
        }
        final ServerSocket owner=socket;
        Thread accept = new Thread(() -> acceptLoop(owner), "phonepad-accept");
        accept.setDaemon(true);
        accept.start();
        Thread watch = new Thread(() -> watchdog(owner), "phonepad-watch");
        watch.setDaemon(true);
        watch.start();
        refreshToken();
    }

    /**
     * 持久 token 跨服务重启保持；IP 改变只更新地址，显式重置才更换 token。
     *
     * <p>同一会话内不再因为时间流逝调用本方法，二维码保持原样，浮层也不用重建。
     * 含局域网 IP 探测，只允许在后台线程调用；IP 探测单独限时，
     * 超时按"探测超时"报错，避免网卡异常时界面一直停在准备中。
     */
    void refreshToken() {
        if (!sessionOpen) {
            synchronized (this) {
                url = "";
            }
            return;
        }
        /* v0.3.0.3：IP 探测最坏要等满 IP_TIMEOUT_MS，先在锁外做完，只在锁内更新几个短状态。 */
        String ip = localIpBounded();
        boolean timedOut = ipTimedOut;
        synchronized (this) {
            if (!sessionOpen) {
                url = "";
                return;
            }
            if (ip.isEmpty()) {
                error = timedOut ? "局域网地址探测超时，请检查网络后重试"
                        : "未找到局域网 IPv4，请检查网络";
                link.refreshed("", "", android.os.SystemClock.uptimeMillis());
                url = "";
                return;
            }
            String token = pairingToken();
            String address = "http://" + ip + ":" + PhonePadLink.PORT + "/handheld?t=" + token;
            url = address;
            error = "";
            link.refreshed(address, token, android.os.SystemClock.uptimeMillis());
        }
    }

    /**
     * IP 漂移检测：IP 变化只刷新地址，保留持久 token。
     *
     * <p>由看门狗每 10 秒派一个后台线程调用（IP 探测是阻塞活，不占看门狗线程），
     * 地址没变则什么都不做，二维码矩阵与浮层都不会被重建。
     */
    void checkIpDrift() {
        if (!sessionOpen) return;
        String current = url;
        if (current.isEmpty()) return;
        if (!running) return;
        String ip = localIpBounded();
        if (ip.isEmpty()) return;
        String expected = "http://" + ip + ":" + PhonePadLink.PORT + "/handheld?t=";
        if (current.startsWith(expected)) return;
        refreshToken();
        listener.onPhonePadChanged();
    }

    /** v0.3.0.2：给 IP 探测加硬超时，网卡异常也不许把准备流程挂死。 */
    private String localIpBounded() {
        ipTimedOut = false;
        final String[] holder = new String[] {""};
        Thread probe = new Thread(() -> holder[0] = localIp(), "phonepad-ip");
        probe.setDaemon(true);
        probe.start();
        try {
            probe.join(IP_TIMEOUT_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            ipTimedOut = true;
            return "";
        }
        if (probe.isAlive()) {
            ipTimedOut = true;
            return "";
        }
        return holder[0] == null ? "" : holder[0];
    }

    private synchronized String pairingToken() {
        android.content.SharedPreferences prefs=context.getSharedPreferences("wanban_local",Context.MODE_PRIVATE);
        String token=prefs.getString("phone_pairing_token", "");
        if(token==null||token.isEmpty()){token=newToken();if(!prefs.edit().putString("phone_pairing_token",token).commit())throw new IllegalStateException("配对地址保存失败");}
        return token;
    }
    public void resetPairing() {
        if (resetting) return;
        requestStop();
        resetting = true;
        final int generation = prepareGen;
        Thread worker = new Thread(() -> {
            boolean saved = context.getSharedPreferences("wanban_local", Context.MODE_PRIVATE)
                    .edit().remove("phone_pairing_token").commit();
            synchronized (PhonePadServer.this) {
                resetting = false;
                if (generation != prepareGen) return;
                if (saved) requestStart();
                else {
                    error = "配对地址重置失败，请重试";
                    listener.onPhonePadChanged();
                }
            }
        }, "phonepad-reset");
        worker.setDaemon(true);
        worker.start();
    }
    private String newToken() {
        byte[] raw = new byte[12];
        random.nextBytes(raw);
        StringBuilder sb = new StringBuilder();
        for (byte b : raw) sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        return sb.toString();
    }

    /* ---------------- v0.3.0.2：界面线程专用异步入口 ---------------- */

    /**
     * 界面线程唯一入口：端口绑定、局域网 IP 探测、持久配对 token 准备全部丢到后台线程，
     * 主线程立刻返回，浮层先画「正在准备二维码」占位。
     */
    public void requestStart() {
        if (resetting) return;
        sessionOpen = true;
        if (preparing) return;
        if (running) {
            /* 服务已在跑：地址现成，直接让界面把二维码补上；地址没生成过就按刷新走。 */
            if (!url.isEmpty()) {
                listener.onPhonePadChanged();
                return;
            }
            requestRefresh();
            return;
        }
        preparing = true;
        error = "";
        armPrepareGuard();
        Thread worker = new Thread(() -> {
            try {
                start();
            } catch (RuntimeException e) {
                error = "服务启动失败：" + e.getClass().getSimpleName();
            } finally {
                finishPrepare("服务启动失败，请重试");
            }
        }, "phonepad-prepare");
        worker.setDaemon(true);
        worker.start();
    }

    /** 刷新地址：后台重查 IP 并复用持久 token，主线程只等回调。 */
    public void requestRefresh() {
        if (resetting) return;
        sessionOpen = true;
        if (preparing) return;
        preparing = true;
        error = "";
        armPrepareGuard();
        Thread worker = new Thread(() -> {
            try {
                if (running) refreshToken();
                else start();
            } catch (RuntimeException e) {
                error = "二维码刷新失败：" + e.getClass().getSimpleName();
            } finally {
                finishPrepare("二维码刷新失败，请重试");
            }
        }, "phonepad-refresh");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * 彻底收摊：App 退出 / 视图销毁时才允许调用（v0.3.0.4 起返回键关浮层不再走这里）。
     *
     * <p>只翻标志位并就地交出 socket，真正的 close() 交给后台线程，
     * 保证主线程任何时候都不会卡在阻塞 IO 上。
     */
    public void requestStop() {
        sessionOpen = false;
        preparing = false;
        prepareGen++;
        url = "";
        running = false;
        ServerSocket server = serverSocket;
        Socket client = clientSocket;
        OutputStream out = clientOut;
        serverSocket = null;
        clientSocket = null;
        clientOut = null;
        /* 端口必须就地还回去：close() 只是本地系统调用，不会阻塞；客户端 socket 交给后台收尾。 */
        closeQuietly(server);
        link.closed();
        if (client != null) {
            Thread worker = new Thread(() -> {
                /* v0.3.0.5：先告诉手机「电视已关闭手机手柄」，再关 socket，
                 * 手机上因此能看到具体原因并回重连页，而不是只显示一句冷冰冰的断开。 */
                sayBye(out, CLOSE_DISABLED);
                closeQuietly(client);
            }, "phonepad-stop");
            worker.setDaemon(true);
            worker.start();
        }
        listener.onPhonePadChanged();
    }

    /** 是否正在后台准备二维码（主线程只读这个布尔值）。 */
    boolean preparing() { return preparing; }

    /** 取对端 IP；拿不到时返回空串（此时重连会被当成陌生设备，由上层文案兜底）。 */
    private static String clientIp(Socket client) {
        if (client == null) return "";
        try {
            java.net.InetAddress address = client.getInetAddress();
            if (address == null) return "";
            String ip = address.getHostAddress();
            return ip == null ? "" : ip.trim();
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** 后台准备收尾：统一清标志位、兜底错误文案，再通知界面重绘。 */
    private void finishPrepare(String fallback) {
        preparing = false;
        if (error == null) error = "";
        if (error.isEmpty() && url.isEmpty()) error = fallback;
        /* 浮层已经关掉（返回键 / 换入口）时不再回填错误，避免下一次打开看到上一次的失败文案。 */
        if (!sessionOpen) return;
        listener.onPhonePadChanged();
    }

    /** 准备超时兜底：后台迟迟不返回时也把可读错误推到浮层，绝不让界面干等。 */
    private void armPrepareGuard() {
        final int gen = ++prepareGen;
        Thread guard = new Thread(() -> {
            try {
                Thread.sleep(PREPARE_TIMEOUT_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            /* 只对同一轮准备生效：关掉重开或刷新都会换代号，旧守卫自行失效。 */
            if (gen != prepareGen || !preparing) return;
            preparing = false;
            if (url.isEmpty()) error = "准备超时，请检查网络后重试";
            if (!sessionOpen) return;
            listener.onPhonePadChanged();
        }, "phonepad-guard");
        guard.setDaemon(true);
        guard.start();
    }

    /* ---------------- 网络 ---------------- */

    private void acceptLoop(ServerSocket owner) {
        while (running && serverSocket==owner) {
            ServerSocket socket = serverSocket;
            if (socket == null) break;
            try {
                final Socket client = socket.accept();
                if (!running) { closeQuietly(client); break; }
                Thread worker = new Thread(() -> serve(client), "phonepad-client");
                worker.setDaemon(true);
                worker.start();
            } catch (IOException e) {
                if (!running) break;
            }
        }
    }

    /** 心跳看门狗：5 秒没收到任何上行就判定断开，回到等待扫码（游戏不暂停）。 */
    private void watchdog(ServerSocket owner) {
        long ticks = 0L;
        while (running && serverSocket==owner) {
            try {
                Thread.sleep(500L);
            } catch (InterruptedException e) {
                return;
            }
            if(serverSocket!=owner)return;
            long now = android.os.SystemClock.uptimeMillis();
            synchronized(this) {
                if (link.timedOut(now)) {
                    Socket expired=clientSocket;handleDrop(expired);closeQuietly(expired);
                }
            }
            /* v0.3.0.4：每 20 拍（约 10 秒）探一次局域网 IP，只有地址变了才换 token。 */
            if (++ticks % 20L == 0L) spawnIpDriftCheck();
        }
    }

    /** IP 探测是阻塞活，单开一条后台线程，绝不让看门狗（以及心跳判定）等它。 */
    private void spawnIpDriftCheck() {
        Thread worker = new Thread(this::checkIpDrift, "phonepad-ip-drift");
        worker.setDaemon(true);
        worker.start();
    }

    private void serve(Socket client) {
        boolean wasWebSocket = false;
        try {
            client.setTcpNoDelay(true);
            /* v0.3.0.3：握手阶段的读取必须有上限，否则连上不发报文的客户端会把线程钉死在这里。 */
            client.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
            InputStream in = client.getInputStream();
            OutputStream out = client.getOutputStream();
            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            String target = parts.length > 1 ? parts[1] : "/";
            Map<String, String> headers = new HashMap<>();
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int idx = line.indexOf(':');
                if (idx > 0) {
                    headers.put(line.substring(0, idx).trim().toLowerCase(Locale.US),
                            line.substring(idx + 1).trim());
                }
            }
            String path = pathOf(target);
            if ("/handheld/ws".equals(path)) {
                wasWebSocket = true;
                upgrade(client, out, headers);
                pump(client, in, out);
            } else if ("/".equals(path) || "/handheld".equals(path)) {
                servePage(out);
            } else if ("/hub".equals(path)) {
                serveHubPage(out);
            } else {
                writeResponse(out, 404, "text/plain; charset=utf-8", "not found".getBytes("UTF-8"));
            }
        } catch (IOException e) {
            /* 手机退出页面 / 拔网线都会走到这里，由 watchdog 与 finally 收口。 */
        } finally {
            if (wasWebSocket) {
                /*
                 * v0.3.0.3：收尾必须先认领身份再做状态回收。
                 * 旧实现的顺序是「先 dropped() 再判 clientSocket == client」，
                 * 手机重连 / 页面刷新时，上一条 socket 的收尾会把刚建立的新连接状态一起踩掉，
                 * 于是电视浮层从「已连接」被硬拽回「等待扫码」，看起来就是永远卡在二维码。
                 */
                handleDrop(client);
            }
            closeQuietly(client);
        }
    }

    /**
     * 连接收尾：只有当前在用的那条 socket 才有资格回收状态。
     *
     * <p>被替换掉的旧连接、页面请求这类非 WebSocket 连接，收尾时必须彻底无视，
     * 否则会把新连接的已连接状态误判成断开。
     */
    private synchronized void handleDrop(Socket client) {
        if (clientSocket != client) return;
        clientSocket = null;
        clientOut = null;
        long now = android.os.SystemClock.uptimeMillis();
        if (link.dropped(now)) {
            /* v0.3.0.4：token 与二维码保持不变，手机页面可原地重连。 */
            listener.onPhonePadChanged();
        }
    }

    private void servePage(OutputStream out) throws IOException {
        /* v0.5.2：优先下发已安装的在线手柄页插件（files/plugins/pad-h5/<ver>/handheld.html），
         * 没装、文件丢失或校验不过时回退随包内置 assets/www/handheld.html。 */
        byte[] page = null;
        try {
            tv.wanban.service.plugin.PluginCenter pluginCenter =
                    tv.wanban.service.plugin.PluginCenter.get();
            if (pluginCenter != null) page = pluginCenter.activePadPage();
        } catch (RuntimeException ignored) {
            /* 插件读取异常绝不阻断扫码：直接回退内置页 */
        }
        if (page == null) {
            try {
                page = readAsset(PAGE_ASSET);
            } catch (IOException e) {
                writeResponse(out, 500, "text/plain; charset=utf-8", "handheld page missing".getBytes("UTF-8"));
                return;
            }
        }
        writeResponse(out, 200, "text/html; charset=utf-8", PhonePadPage.withPlayerSlot(page));
    }

    private void serveHubPage(OutputStream out) throws IOException {
        try {
            writeResponse(out, 200, "text/html; charset=utf-8", readAsset(HUB_ASSET));
        } catch (IOException e) {
            writeResponse(out, 404, "text/plain; charset=utf-8", "hub page missing".getBytes("UTF-8"));
        }
    }

    private byte[] readAsset(String name) throws IOException {
        InputStream in = null;
        try {
            in = context.getAssets().open(name);
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int read;
            while ((read = in.read(chunk)) > 0) buffer.write(chunk, 0, read);
            return buffer.toByteArray();
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
        }
    }

    private void upgrade(Socket client, OutputStream out, Map<String, String> headers) throws IOException {
        String key = headers.get("sec-websocket-key");
        if (key == null) {
            writeResponse(out, 400, "text/plain; charset=utf-8", "missing key".getBytes("UTF-8"));
            throw new IOException("missing websocket key");
        }
        String accept = base64(sha1((key + WS_GUID).getBytes("UTF-8")));
        String handshake = "HTTP/1.1 101 Switching Protocols\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
        out.write(handshake.getBytes("UTF-8"));
        out.flush();
    }

    private void pump(Socket client, InputStream in, OutputStream out) throws IOException {
        ByteArrayOutputStream pending = new ByteArrayOutputStream();
        /* v0.3.0.4：握手要区分「原设备重连」和「别人捡到码」，这里先把对端 IP 记下来。 */
        String peerIp = clientIp(client);
        /* v0.3.0.3：帧读取统一 1 秒超时。超时只当空闲打点，不再无限阻塞等一个永远不来的字节。 */
        client.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
        while (running && !client.isClosed()) {
            int[] meta = new int[2];
            byte[] payload;
            try {
                payload = readFrame(in, meta);
            } catch (java.net.SocketTimeoutException idle) {
                // A timed-out partial frame cannot be resumed as a new frame.
                handleDrop(client);return;
            }
            if (payload == null) return;
            int opcode = meta[0];
            boolean fin = meta[1] == 1;
            if (opcode == 0x8) {
                return;
            } else if (opcode == 0x9) {
                writeFrame(out, 0xA, payload);
                continue;
            } else if (opcode == 0xA) {
                continue;
            } else if (opcode == 0x1 || opcode == 0x2) {
                pending.reset();
                pending.write(payload, 0, payload.length);
                if (!fin) continue;
                onMessage(client, new String(pending.toByteArray(), "UTF-8"), out, peerIp);
            } else if (opcode == 0x0) {
                pending.write(payload, 0, payload.length);
                if (fin) onMessage(client, new String(pending.toByteArray(), "UTF-8"), out, peerIp);
            }
        }
    }

    private synchronized void onMessage(Socket client, String text, OutputStream out, String peerIp) throws IOException {
        String type = field(text, "type");
        if (type == null) return;
        /* v0.3.0.5：只有当前这台手机的报文算数。被抢占 / 被关掉服务的旧连接即使还有
         * 残余报文在管道里，也不能再影响 TV 状态和游戏输入。 */
        if (!"hello".equals(type) && client != clientSocket) return;
        long now = android.os.SystemClock.uptimeMillis();
        /* v0.4.0.x：报文即心跳。键鼠模式没有 axis 流，鼠标停着、键盘不敲的时候
         * 原本一个报文都不发，5 秒就被 timedOut 判掉线，浮层退回等待扫码。
         * 这里统一续期，后续 mouse/keyboard/mode 落到 default 分支也不会再误判掉线。 */
        if (!"hello".equals(type) && link.connected()) link.touch(now);
        switch (type) {
            case "hello": {
                if (link.accept(field(text, "t"), peerIp, field(text, "deviceName"), now)) {
                    boolean replaced = link.tookOver();
                    /* v0.3.0.5：抢占式配对。新手机握手成功立刻接管：先把 client 换成本条连接，
                     * 后续 key/axis 只认新 socket；再给被顶掉的旧连接补一条 close 帧说明原因。
                     * 旧连接收尾时 socket 身份已不符，handleDrop 会整段忽略，不会踩掉新状态。 */
                    Socket previous;
                    OutputStream previousOut;
                    synchronized (this) {
                        previous = clientSocket;
                        previousOut = clientOut;
                        clientSocket = client;
                        clientOut = out;
                    }
                    client.setSoTimeout(0); // Watchdog closes idle/partial reads.
                    send(out, welcome());
                    /* v0.3.0.3：握手成功的同一拍清掉错误并通知界面，状态切换不再依赖二维码刷新链。 */
                    error = "";
                    if (replaced && previous != null && previous != client) {
                        sayBye(previousOut, CLOSE_TAKEOVER);
                        closeQuietly(previous);
                    }
                    listener.onPhonePadChanged();
                } else {
                    String reason = link.lastReject();
                    send(out, "{\"type\":\"reject\",\"reason\":\"" + escape(reason) + "\"}");
                    /* 拒连也要让电视上有可读反馈，否则浮层看起来就是"卡在二维码、什么都不发生"。 */
                    if (sessionOpen && !link.connected() && reason != null && !reason.isEmpty()) {
                        error = reason;
                        listener.onPhonePadChanged();
                    }
                }
                return;
            }
            case "key": {
                if (!link.connected()) return;
                int code = PhonePadLink.keyCodeOf(field(text, "code"));
                if (code == 0) return;
                boolean down = !"up".equalsIgnoreCase(field(text, "action"));
                link.touch(now);
                listener.onPhonePadKey(code, down);
                return;
            }
            case "axis": {
                if (!link.connected()) return;
                float x = PhonePadLink.axis(number(text, "x"));
                float y = PhonePadLink.axis(number(text, "y"));
                link.touch(now);
                listener.onPhonePadAxis(x, y);
                return;
            }
            case "ping": {
                link.touch(now);
                String stamp = field(text, "t");
                send(out, "{\"type\":\"pong\",\"t\":\"" + escape(stamp == null ? "" : stamp) + "\"}");
                return;
            }
            case "control": {
                /* v0.3.0.6：独立控制通道。中文「暂停」是实体手柄没有的按钮，
                 * 不能借 START 长按那条路，直接在这里交给界面开暂停面板。 */
                if (!link.connected()) return;
                String action = field(text, "action");
                if (action == null || action.isEmpty()) return;
                link.touch(now);
                listener.onPhonePadControl(action);
                return;
            }
            case "bye": {
                if(!link.connected())return;
                listener.onPhonePadControl("disconnect");
                return;
            }
            case "mode": {
                if(link.connected())listener.onPhonePadMode(field(text,"mode"));
                return;
            }
            case "mouse": {
                if(!link.connected())return;
                String action=field(text,"action"),button=field(text,"button");
                if("move".equals(action)||"wheel".equals(action)){
                    double dx=number(text,"dx"),dy=number(text,"dy");
                    if(Double.isNaN(dx)||Double.isInfinite(dx)||Double.isNaN(dy)||Double.isInfinite(dy))return;
                    listener.onPhonePadMouse(action,"",(float)Math.max(-1280,Math.min(1280,dx)),(float)Math.max(-720,Math.min(720,dy)));
                }else if(("down".equals(action)||"up".equals(action))&&"left".equals(button)){
                    listener.onPhonePadMouse(action,button,0,0);
                }
                return;
            }
            case "keyboard": {
                /* v0.4.0.x：键鼠模式的键盘通道。keyCode 由前端按 Android 口径算好，
                 * 个别符号（反斜杠、反引号）前端给 null —— 直接丢，不做猜测翻译。
                 * 这里只做协议解析与合法性过滤，键码语义交给界面层按普通键盘注入。 */
                if (!link.connected()) return;
                String rawCode = field(text, "keyCode");
                if (rawCode == null || rawCode.isEmpty() || "null".equalsIgnoreCase(rawCode)) return;
                int code = (int) number(text, "keyCode");
                if (code <= 0) return;
                boolean down = !"up".equalsIgnoreCase(field(text, "action"));
                listener.onPhonePadKeyboard(code, down, repeatCountOf(field(text, "repeat")));
                return;
            }
            case "hub": {
                /* D-061 源配置通道：手机竖屏页读写自定义市场源 / 直播源，结果同时回传设置页扫码弹窗。 */
                if (!link.connected()) return;
                String reply = tv.wanban.service.market.SourceHub.handle(context, text);
                send(out, reply);
                listener.onPhonePadHub(text);
                return;
            }
            default:
        }
    }

    /** 前端只上报「是不是长按重复」，重复计数据此归一成 0 / 1。 */
    private static int repeatCountOf(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        if ("true".equalsIgnoreCase(raw)) return 1;
        try {
            return Math.max(0, (int) Double.parseDouble(raw.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /* ---------------- 帧 / 报文 ---------------- */

    private static byte[] readFrame(InputStream in, int[] meta) throws IOException {
        int b0 = in.read();
        if (b0 < 0) return null;
        int b1 = in.read();
        if (b1 < 0) return null;
        int opcode = b0 & 0x0F;
        boolean fin = (b0 & 0x80) != 0;
        long length = b1 & 0x7F;
        boolean masked = (b1 & 0x80) != 0;
        if (length == 126L) {
            int hi = in.read(), lo = in.read();
            if (hi < 0 || lo < 0) return null;
            length = ((hi & 0xFF) << 8) | (lo & 0xFF);
        } else if (length == 127L) {
            length = 0;
            for (int i = 0; i < 8; i++) {
                int b = in.read();
                if (b < 0) return null;
                length = (length << 8) | (b & 0xFF);
            }
        }
        if (length < 0 || length > 1_048_576L) return null;
        byte[] mask = new byte[4];
        if (masked && !readFully(in, mask, 4)) return null;
        byte[] payload = new byte[(int) length];
        if (payload.length > 0 && !readFully(in, payload, payload.length)) return null;
        if (masked) {
            for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i & 3];
        }
        meta[0] = opcode;
        meta[1] = fin ? 1 : 0;
        return payload;
    }

    private static boolean readFully(InputStream in, byte[] buffer, int length) throws IOException {
        int offset = 0;
        while (offset < length) {
            int read = in.read(buffer, offset, length - offset);
            if (read <= 0) return false;
            offset += read;
        }
        return true;
    }

    private static void writeFrame(OutputStream out, int opcode, byte[] payload) throws IOException {
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        frame.write(0x80 | opcode);
        int length = payload.length;
        if (length < 126) {
            frame.write(length);
        } else if (length <= 0xFFFF) {
            frame.write(126);
            frame.write((length >>> 8) & 0xFF);
            frame.write(length & 0xFF);
        } else {
            frame.write(127);
            for (int i = 7; i >= 0; i--) frame.write((int) (((long) length >>> (8 * i)) & 0xFF));
        }
        frame.write(payload, 0, payload.length);
        synchronized(out){out.write(frame.toByteArray());out.flush();}
    }

    private static void send(OutputStream out, String json) throws IOException {
        writeFrame(out, 0x1, json.getBytes("UTF-8"));
    }

    /**
     * v0.3.0.5：带着原因跟手机说再见。
     *
     * <p>先推一条 bye 文本帧（老页面也能收到并显示原因），再补一个标准 WebSocket close 帧；
     * 两条都失败就说明对端已经走了，直接忽略。
     */
    private static void sayBye(OutputStream out, String reason) {
        if (out == null) return;
        String json = "{\"type\":\"bye\",\"reason\":\"" + escape(reason) + "\"}";
        try {
            send(out, json);
            writeFrame(out, 0x8, json.getBytes("UTF-8"));
        } catch (IOException ignored) {
            /* 对端已断开，无需处理。 */
        }
    }

    /**
     * v0.3.0.6：电视 → 手机的控制回执。
     *
     * <p>暂停面板在电视侧被关掉（遥控器点继续 / 重开 / 返回大厅）时补一条
     * {@code pause_closed}，让手机上那张本地暂停卡片同步收起，不用等用户再划一次。
     */
    public void sendControl(String action) {
        if (action == null || action.isEmpty()) return;
        String json = "{\"type\":\"control\",\"action\":\"" + escape(action) + "\"}";
        synchronized (this) {
            OutputStream out = clientOut;
            if (out == null) return;
            try {
                send(out, json);
            } catch (IOException ignored) {
                /* 对端已走，交给心跳超时收尾。 */
            }
        }
    }

    /** 极简字段提取：本项目只需要取字符串/数字，不引 JSON 库。 */
    static String field(String json, String name) {
        if (json == null || name == null) return null;
        int at = json.indexOf('"' + name + '"');
        if (at < 0) return null;
        int colon = json.indexOf(':', at + name.length() + 2);
        if (colon < 0) return null;
        int i = colon + 1;
        while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
        if (i >= json.length()) return null;
        char c = json.charAt(i);
        if (c == '"') {
            StringBuilder sb = new StringBuilder();
            for (int j = i + 1; j < json.length(); j++) {
                char ch = json.charAt(j);
                if (ch == '\\' && j + 1 < json.length()) { sb.append(json.charAt(++j)); continue; }
                if (ch == '"') break;
                sb.append(ch);
            }
            return sb.toString();
        }
        int j = i;
        while (j < json.length() && ",}]\r\n\t ".indexOf(json.charAt(j)) < 0) j++;
        return json.substring(i, j);
    }

    static double number(String json, String name) {
        String raw = field(json, name);
        if (raw == null) return 0d;
        try {
            return Double.parseDouble(raw.trim());
        } catch (NumberFormatException e) {
            return 0d;
        }
    }

    private static String escape(String value) {
        if (value == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c < 0x20) sb.append(' ');
            else sb.append(c);
        }
        return sb.toString();
    }

    private static String pathOf(String target) {
        int query = target.indexOf('?');
        String path = query >= 0 ? target.substring(0, query) : target;
        if (path.isEmpty()) return "/";
        return path;
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) >= 0) {
            if (b == '\n') break;
            if (b != '\r') buffer.write(b);
        }
        if (b < 0 && buffer.size() == 0) return null;
        return new String(buffer.toByteArray(), "UTF-8");
    }

    private static void writeResponse(OutputStream out, int code, String type, byte[] body)
            throws IOException {
        String reason = code == 200 ? "OK" : code == 404 ? "Not Found" : "Error";
        String head = "HTTP/1.1 " + code + " " + reason + "\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes("UTF-8"));
        out.write(body);
        out.flush();
    }

    /* ---------------- 工具 ---------------- */

    private static byte[] sha1(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(data);
        } catch (Exception e) {
            return new byte[20];
        }
    }

    private static String base64(byte[] data) {
        final char[] alphabet =
                "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < data.length; i += 3) {
            int b0 = data[i] & 0xFF;
            int b1 = i + 1 < data.length ? data[i + 1] & 0xFF : 0;
            int b2 = i + 2 < data.length ? data[i + 2] & 0xFF : 0;
            sb.append(alphabet[b0 >>> 2]);
            sb.append(alphabet[((b0 & 0x03) << 4) | (b1 >>> 4)]);
            sb.append(i + 1 < data.length ? alphabet[((b1 & 0x0F) << 2) | (b2 >>> 6)] : '=');
            sb.append(i + 2 < data.length ? alphabet[b2 & 0x3F] : '=');
        }
        return sb.toString();
    }

    /**
     * 取默认路由网卡的 IPv4：先看 wlan/eth 这类物理网卡，再退回任意站点内网地址，
     * 避免有线 + 无线双网卡时把二维码写成手机连不上的地址。
     */
    static String localIp() {
        String fallback = "";
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface nic = interfaces.nextElement();
                if (!nic.isUp() || nic.isLoopback()) continue;
                String name = nic.getName() == null ? "" : nic.getName().toLowerCase(Locale.US);
                boolean preferred = name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("eth");
                Enumeration<InetAddress> addresses = nic.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (!(address instanceof Inet4Address) || address.isLoopbackAddress()) continue;
                    String ip = address.getHostAddress();
                    if (ip == null || ip.startsWith("169.254.")) continue;
                    if (preferred) return ip;
                    if (fallback.isEmpty()) fallback = ip;
                }
            }
        } catch (Exception ignored) {
            /* 权限或网卡异常时退回空值，由界面提示手动排查。 */
        }
        return fallback;
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable == null) return;
        try {
            closeable.close();
        } catch (IOException ignored) {
        }
    }
}
