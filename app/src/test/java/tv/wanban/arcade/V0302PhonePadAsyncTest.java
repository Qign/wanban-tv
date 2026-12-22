package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.service.pad.PhonePadServer;
import tv.wanban.service.pad.PhonePadLink;
import tv.wanban.service.pad.PhonePadDialog;
import tv.wanban.service.pad.QrCode;

/**
 * v0.3.0.2：手机手柄入口卡死缺陷的回归锁。
 *
 * <p>缺陷现象：设置页与暂停面板两个「手机手柄」入口点下去不弹二维码，界面整体卡死，返回键也退不出来。
 * 根因是打开浮层时在 UI 线程上同步做了端口绑定、局域网 IP 探测、token 发放与二维码编码，
 * 而且浮层根本没有被绘制。
 *
 * <p>本测试把修法钉死：
 * 1) 两个入口只调非阻塞的 requestStart / requestStop / requestRefresh，UI 线程不再碰同步重活；
 * 2) requestStop 不持锁、不 join，保证返回键任何状态下都能立刻关浮层；
 * 3) 二维码编码只发生在后台线程，浮层先画「正在准备二维码」占位；
 * 4) 服务启动 / IP 探测都带超时兜底，失败给出可读错误；
 * 5) 浮层已挂进 onDraw，点开即见；
 * 6) 版本号升到 0.3.0.2、versionCode 顺延为 35。
 *
 * <p>只做纯逻辑、反射与源码语义断言，不依赖 Android 运行时。
 */
public class V0302PhonePadAsyncTest {

    private static final String SRC = "src/main/java/tv/wanban/arcade/";
    private static final String ARCADE_VIEW = "src/main/java/tv/wanban/core/hall/ArcadeView.java";
    private static final String PHONE_PAD_SERVER = "src/main/java/tv/wanban/service/pad/PhonePadServer.java";
    private static final String PHONE_PAD_DIALOG = "src/main/java/tv/wanban/service/pad/PhonePadDialog.java";
    private static final String GRADLE = "build.gradle.kts";

    private static String read(String path) {
        for (String base : new String[] {"", "app/"}) {
            File f = new File(base + path);
            if (f.exists()) {
                try {
                    return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        throw new IllegalStateException("找不到源文件：" + path);
    }

    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue("源码里找不到方法：" + signature, start >= 0);
        int open = source.indexOf('{', start);
        int depth = 0;
        for (int i = open; i < source.length(); i++) {
            char ch = source.charAt(i);
            if (ch == '{') depth++;
            else if (ch == '}') {
                depth--;
                if (depth == 0) return source.substring(open, i + 1);
            }
        }
        throw new IllegalStateException("方法没有闭合：" + signature);
    }

    private static Method method(String name, Class<?>... types) {
        try {
            Method m = PhonePadServer.class.getDeclaredMethod(name, types);
            assertNotNull("缺少方法：" + name, m);
            return m;
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("缺少方法：" + name, e);
        }
    }

    /* ---------------- 一、两个入口都不在 UI 线程做重活 ---------------- */

    @Test public void openEntryIsNonBlocking() {
        String body = methodBody(read(ARCADE_VIEW), "private void openPhonePad()");
        assertTrue("打开浮层必须走异步入口 requestStart()", body.contains("requestStart()"));
        assertTrue("没有缓存二维码时才给占位，避免白屏像卡死", body.contains("setPreparing()"));
        assertFalse("UI 线程不许同步 start()（绑定端口 + 探测 IP + 发 token）",
                body.contains("phonePadServer.start()"));
        assertFalse("UI 线程不许同步编二维码", body.contains("QrCode.encode"));
    }

    /** v0.3.0.5：隐藏浮层不动服务；整体断开只有设置页关开关一条路。 */
    @Test public void closeEntryIsNonBlocking() {
        String hide = methodBody(read(ARCADE_VIEW), "private void hidePhonePad()");
        assertFalse("隐藏浮层不许停服务，否则拿手机继续玩会断", hide.contains("requestStop()"));
        assertFalse("隐藏浮层不许同步 stop()", hide.contains("phonePadServer.stop()"));
        assertTrue("隐藏浮层只关对话框", hide.contains("phonePadDialog.close()"));

        String close = methodBody(read(ARCADE_VIEW), "private void closePhonePad()");
        assertTrue("关开关必须走异步 requestStop()", close.contains("requestStop()"));
        assertFalse("UI 线程不许同步 stop()（关端口 + 发 close 帧都在后台）",
                close.contains("phonePadServer.stop()"));
        assertFalse("0.3.0.4 的浮层「断开手柄」入口必须彻底拆掉",
                read(ARCADE_VIEW).contains("requestDisconnect()"));
        assertFalse("TV 侧不再有单独的断开方法", read(ARCADE_VIEW).contains("disconnectPhonePad()"));
    }

    @Test public void refreshEntryIsNonBlocking() {
        String body = methodBody(read(ARCADE_VIEW), "private void retryPhonePad()");
        assertTrue("重试必须走异步入口 requestRefresh()", body.contains("requestRefresh()"));
        assertFalse("UI 线程不许同步 refreshToken()", body.contains("refreshToken()"));
        assertFalse("UI 线程不许同步编码", body.contains("QrCode.encode"));
    }

    @Test public void viewDestroyAlsoStopsAsynchronously() {
        String body = methodBody(read(ARCADE_VIEW), "protected void onDetachedFromWindow()");
        assertTrue("视图销毁也走非阻塞停止", body.contains("requestStop()"));
        assertFalse("销毁路径不许同步 stop()", body.contains("phonePadServer.stop()"));
    }

    /* ---------------- 二、异步入口本身不许被锁拖住 ---------------- */

    @Test public void asyncEntriesAreNotSynchronized() {
        assertFalse("requestStart 不能 synchronized，否则会等后台 start() 的锁",
                Modifier.isSynchronized(method("requestStart").getModifiers()));
        assertFalse("requestRefresh 不能 synchronized",
                Modifier.isSynchronized(method("requestRefresh").getModifiers()));
        assertFalse("requestStop 不能 synchronized，返回键必须立刻返回",
                Modifier.isSynchronized(method("requestStop").getModifiers()));
        assertTrue("UI 只读的准备状态必须可查询",
                Modifier.isPublic(method("preparing").getModifiers())
                        || !Modifier.isPrivate(method("preparing").getModifiers()));
    }

    @Test public void requestStopReleasesPortWithoutJoining() {
        String body = methodBody(read(PHONE_PAD_SERVER), "void requestStop()");
        assertTrue("先翻 sessionOpen，迟到的后台结果全部丢弃", body.contains("sessionOpen = false"));
        assertFalse("关浮层不许 join 线程", body.contains(".join("));
        assertFalse("关浮层不许 sleep", body.contains("Thread.sleep"));
        assertTrue("服务端 socket 就地释放，端口不留在旧会话里", body.contains("serverSocket = null"));
    }

    /* ---------------- 三、超时兜底与可读错误 ---------------- */

    @Test public void prepareAndIpProbeHaveTimeoutFallback() {
        String server = read(PHONE_PAD_SERVER);
        assertTrue("准备阶段必须有硬超时", server.contains("PREPARE_TIMEOUT_MS"));
        assertTrue("IP 探测必须单独限时", server.contains("IP_TIMEOUT_MS"));
        assertTrue("探测卡住要给出可读错误", server.contains("局域网地址探测超时"));
        assertTrue("准备超时要有兜底文案", server.contains("准备超时"));
        assertTrue("超时守卫要有线程实现", server.contains("phonepad-guard"));
    }

    /* ---------------- 四、浮层可见 + 占位文案 + 后台编码 ---------------- */

    @Test public void dialogIsDrawnOnTopOfEverything() {
        String view = read(ARCADE_VIEW);
        assertTrue("浮层必须真的画出来，否则点开等于没反应",
                view.contains("phonePadDialog.draw("));
    }

    @Test public void dialogShowsPreparingPlaceholder() {
        String dialog = read(PHONE_PAD_DIALOG);
        assertTrue("准备期必须有明确占位文案", dialog.contains("正在准备二维码"));
        assertFalse("浮层里不许同步编码二维码", dialog.contains("QrCode.encode"));
        assertTrue("浮层只接收后台编好的矩阵", dialog.contains("void setCode("));
        assertTrue("打开时先置准备态", dialog.contains("void setPreparing()"));
    }

    @Test public void qrEncodingRunsOffTheUiThread() {
        String view = read(ARCADE_VIEW);
        assertTrue("取地址→编码→回填整条链在后台线程", view.contains("phonepad-qr-encode"));
        assertTrue("回填后必须回 UI 线程赋值", view.contains("deliverPhonePadUrl"));
        assertTrue("编码失败要能降级成 null", view.contains("encodeQrQuietly"));
    }

    /* ---------------- 五、版本号 ---------------- */

    @Test public void versionBumpedTo0302() {
        String gradle = read(GRADLE);
        assertFalse("0.3.0.2 的版本号已被 0.3.0.3 接续", gradle.contains("appVersionName = \"0.3.0.2\""));
        assertFalse("不能残留 0.3.0.2 的 versionCode", gradle.contains("appVersionCode = 35"));
        assertFalse("不能残留旧版本号", gradle.contains("appVersionName = \"0.3.0.1\""));
    }

    @Test public void phonePadPortStays8765() {
        assertEquals("端口必须仍是 8765", 8765, PhonePadLink.PORT);
    }
}
