package tv.wanban.service.apps;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import tv.wanban.sdk.AppCallback;
import tv.wanban.sdk.AppFiles;
import tv.wanban.sdk.AppTask;

/** Two version-independent namespaces, serialized with uninstall and atomic writes. */
final class AppFileStore implements AppFiles {
    static final Object LOCK = tv.wanban.service.backup.BackupManager.LOCK;
    static final long QUOTA = 16L * 1024 * 1024;
    private final File root;
    private final AppSession session;
    AppFileStore(File root, AppSession session) {
        File canonical;
        try { canonical = root.getCanonicalFile(); }
        catch (IOException unavailable) { canonical = root.getAbsoluteFile(); }
        this.root = canonical; this.session = session;
    }

    private File area(String name) throws IOException {
        if (!DATA.equals(name) && !CACHE.equals(name)) throw new IOException("INVALID_AREA");
        File dir = new File(root, name);
        if (!dir.getCanonicalFile().equals(dir.getAbsoluteFile())) throw new IOException("INVALID_PATH");
        return dir;
    }

    private File resolve(String area, String path) throws IOException {
        if (path == null || path.isEmpty() || path.length() > 240 || path.startsWith("/")
                || path.contains("\\") || path.contains(":") || path.indexOf(0) >= 0)
            throw new IOException("INVALID_PATH");
        for (String part : path.split("/", -1))
            if (part.isEmpty() || part.equals(".") || part.equals("..") || part.endsWith(".pending"))
                throw new IOException("INVALID_PATH");
        File dir = area(area);
        File target = new File(dir, path);
        if (!target.getCanonicalPath().startsWith(dir.getCanonicalPath() + File.separator)
                || !target.getCanonicalFile().equals(target.getAbsoluteFile())) throw new IOException("INVALID_PATH");
        return target;
    }

    private <T> AppTask perform(AppSession.Work<T> work, AppCallback<T> callback) {
        return session.submit(job -> { synchronized (LOCK) { job.check(); return work.run(job); } }, callback);
    }

    @Override public AppTask read(String area, String path, AppCallback<byte[]> callback) {
        return perform(job -> {
            File file = resolve(area, path);
            if (!file.isFile()) throw new IOException("NOT_FOUND");
            try (FileInputStream in = new FileInputStream(file)) { return AppHttp.read(in, job); }
        }, callback);
    }

    @Override public AppTask write(String area, String path, byte[] bytes, AppCallback<Boolean> callback) {
        if (bytes == null || bytes.length > AppHttp.MAX_BYTES)
            return perform(job -> { throw new IOException("FILE_TOO_LARGE"); }, callback);
        final byte[] data = bytes.clone();
        return perform(job -> {
            File file = resolve(area, path);
            if (file.exists() && !file.isFile()) throw new IOException("NOT_A_FILE");
            if (sizeOf(area(area)) - file.length() + data.length > QUOTA) throw new IOException("QUOTA_EXCEEDED");
            File parent = file.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("WRITE_FAILED");
            File temp = new File(parent, file.getName() + ".pending");
            try {
                try (FileOutputStream out = new FileOutputStream(temp)) {
                    out.write(data); out.getFD().sync();
                }
                job.check();
                if (!tv.wanban.service.market.AtomicText.replace(temp, file)) throw new IOException("WRITE_FAILED");
                return true;
            } finally { if (temp.exists() && !temp.delete()) temp.deleteOnExit(); }
        }, callback);
    }

    @Override public AppTask delete(String area, String path, AppCallback<Boolean> callback) {
        return perform(job -> {
            File file = resolve(area, path);
            if (!file.exists()) return false;
            if (!file.isFile() || !file.delete()) throw new IOException("DELETE_FAILED");
            return true;
        }, callback);
    }
    @Override public AppTask size(String area, AppCallback<Long> callback) {
        return perform(job -> sizeOf(area(area)), callback);
    }
    @Override public AppTask clearCache(AppCallback<Boolean> callback) {
        return perform(job -> { erase(area(CACHE)); return true; }, callback);
    }
    private static long sizeOf(File file) throws IOException {
        if (!file.getCanonicalFile().equals(file.getAbsoluteFile())) throw new IOException("INVALID_PATH");
        if (!file.exists()) return 0L;
        if (file.isFile()) return file.length();
        File[] children = file.listFiles();
        if (children == null) throw new IOException("READ_FAILED");
        long size = 0;
        for (File child : children) size += sizeOf(child);
        return size;
    }
    private static void erase(File file) throws IOException {
        if (!file.getCanonicalFile().equals(file.getAbsoluteFile())) throw new IOException("INVALID_PATH");
        if (!file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null) throw new IOException("READ_FAILED");
            for (File child : children) erase(child);
        }
        if (!file.delete()) throw new IOException("DELETE_FAILED");
    }
}
