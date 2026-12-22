package tv.wanban.service.nes;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * v0.2.5.1: 应用私有目录日志。
 *
 * <p>真机上「打开 FC 游戏直接闪退」这类问题拿不到 logcat 也没关系，这里把启动步骤、
 * 关闭路径和未捕获异常栈写到 {@code /data/data/tv.wanban.arcade/files/log/} 下，
 * 用户可以直接回传文件。日志实现自身永不抛异常，避免日志把游戏带崩。</p>
 */
public final class NesLog {
    static final String TAG = "WanbanArcade";
    private static final long MAX_BYTES = 256L * 1024L;
    private static File folder;
    private static boolean crashHandlerInstalled;

    private NesLog() { }

    public static void init(Context context) {
        if (context == null || folder != null) return;
        try {
            File base = new File(context.getApplicationContext().getFilesDir(), "log");
            if (!base.exists()) base.mkdirs();
            folder = base;
        } catch (Throwable ignored) { /* 沙箱异常时退化为只写 logcat */ }
    }

    static String dirPath() { return folder == null ? "" : folder.getAbsolutePath(); }

    public static void i(String tag, String msg) { write("I", tag, msg, null); }

    static void w(String tag, String msg) { write("W", tag, msg, null); }

    static void e(String tag, String msg, Throwable error) { write("E", tag, msg, error); }

    /** 未捕获异常落盘后再交回系统默认处理，不改变原有崩溃表现。 */
    public static void installCrashHandler(Context context) {
        if (crashHandlerInstalled) return;
        crashHandlerInstalled = true;
        init(context);
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread thread, Throwable error) {
                String abi = "";
                try { abi = android.os.Build.SUPPORTED_ABIS[0]; } catch (Throwable ignored) { }
                write("E", "crash", "未捕获异常 thread=" + thread.getName()
                        + " device=" + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL
                        + " sdk=" + android.os.Build.VERSION.SDK_INT + " abi=" + abi, error);
                if (previous != null) previous.uncaughtException(thread, error);
                else android.os.Process.killProcess(android.os.Process.myPid());
            }
        });
    }

    private static synchronized void write(String level, String tag, String msg, Throwable error) {
        try {
            int priority = "E".equals(level) ? Log.ERROR : ("W".equals(level) ? Log.WARN : Log.INFO);
            Log.println(priority, TAG, tag + ": " + msg);
            if (error != null) Log.println(Log.ERROR, TAG, Log.getStackTraceString(error));
        } catch (Throwable ignored) { }
        File base = folder;
        if (base == null) return;
        try {
            File file = new File(base, "wanban-" + new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date()) + ".log");
            if (file.length() > MAX_BYTES) {
                file = new File(base, "wanban-" + System.currentTimeMillis() + ".log");
            }
            FileWriter writer = new FileWriter(file, true);
            try {
                writer.write(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date())
                        + " " + level + "/" + tag + " " + msg + "\r\n");
                if (error != null) writer.write(Log.getStackTraceString(error) + "\r\n");
            } finally {
                writer.close();
            }
        } catch (Throwable ignored) { /* 日志失败不影响游戏 */ }
    }
}
