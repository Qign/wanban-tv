package tv.wanban.service.market;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** 同目录暂存并同步到磁盘，Android 私有目录的 rename 原子替换目标，失败保留原文件。 */
public final class AtomicText {
    private AtomicText() { }
    public static String read(File file) throws IOException {
        try (java.io.FileInputStream in = new java.io.FileInputStream(file);
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buffer=new byte[8192];int n;
            while((n=in.read(buffer))>0)out.write(buffer,0,n);
            return new String(out.toByteArray(),StandardCharsets.UTF_8);
        }
    }

    static File stage(File target, String text) throws IOException {
        File dir = target.getParentFile();
        if (dir == null || (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory())) {
            throw new IOException("无法创建目录 " + dir);
        }
        File tmp = File.createTempFile(".pending-", ".tmp", dir);
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException failure) {
            tmp.delete();
            throw failure;
        }
        return tmp;
    }

    public static boolean replace(File tmp, File target) throws IOException {
        // Android（包括 API 23）私有目录同盘 POSIX rename 支持原子覆盖。
        if (File.separatorChar == '/') return tmp.renameTo(target);
        return WindowsFiles.replace(tmp, target);
    }

    /** 仅 Windows 本地 JVM 走此分支，避免 Android 6/7 加载 java.nio.file。 */
    private static final class WindowsFiles {
        @android.annotation.SuppressLint("NewApi")
        static boolean replace(File tmp, File target) throws IOException {
            java.nio.file.Files.move(tmp.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return true;
        }
    }

    public static boolean write(File target, String text) {
        try {
            File tmp = stage(target, text);
            try {
                return replace(tmp, target);
            } finally {
                tmp.delete();
            }
        } catch (IOException ignored) { }
        return false;
    }
}
