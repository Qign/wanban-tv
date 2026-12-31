package tv.wanban.service.apps;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import tv.wanban.service.market.SourceIndex;

/**
 * E-07 §4.2: validate a downloaded {@code .wba} and install it read-only.
 *
 * <p>Every rejection maps to a stable code from the bad-package matrix (E-07 §五) so the
 * hall text and the log agree with the test table: {@code size-mismatch},
 * {@code sha-mismatch}, {@code bad-zip}, {@code zip-slip}, {@code zip-bomb},
 * {@code bad-content}, {@code bad-manifest}, {@code bad-schema}, {@code bad-id},
 * {@code bad-dex}, {@code sdk-bundled}, {@code bad-entry}.
 *
 * <p>Layout: {@code files/apps/<id>/<version>/{manifest.json,app.dex,assets/…}}.
 * Staging lives next to the final directory and is renamed atomically only after every
 * check passed; a failed install never touches an already installed version.
 */
public final class DexInstaller {
    public static final int MAX_UNCOMPRESSED = 16 * 1024 * 1024;
    public static final int MAX_ENTRIES = 256;

    public static final class InstallException extends Exception {
        public final String code;

        InstallException(String code, String message) {
            super(message);
            this.code = code;
        }
    }

    private DexInstaller() { }

    /** Final read-only directory of one installed version. */
    public static File appDir(File filesDir, String id, String version) {
        return new File(new File(new File(filesDir, "apps"), id), version);
    }

    public static File partFile(File filesDir, String id) {
        return new File(new File(new File(filesDir, "apps"), ".tmp"), id + ".part");
    }

    public static boolean isInstalled(File filesDir, String id, String version) {
        File dir = appDir(filesDir, id, version);
        return new File(dir, "manifest.json").isFile() && new File(dir, "app.dex").isFile();
    }

    /**
     * Verifies {@code part} against the index row, unpacks it, validates manifest + dex and
     * moves it into place. Throws {@link InstallException} with the matrix code on failure.
     */
    public static File install(File part, SourceIndex.Item expected, File filesDir)
            throws InstallException {
        try {
            if (!part.isFile() || part.length() <= 0) throw new InstallException("bad-zip", "包文件不存在");
            if (expected.size > 0 && part.length() != expected.size) {
                throw new InstallException("size-mismatch",
                        "体积不符 " + part.length() + " != " + expected.size);
            }
            String actualSha = sha256(part);
            if (!expected.sha256.isEmpty() && !expected.sha256.equalsIgnoreCase(actualSha)) {
                throw new InstallException("sha-mismatch", "sha256 不符");
            }

            File appRoot = new File(new File(filesDir, "apps"), expected.id);
            if (!appRoot.exists() && !appRoot.mkdirs()) throw new IOException("无法创建目录 " + appRoot);
            File staging = new File(appRoot, ".staging-" + expected.version);
            deleteTree(staging);
            if (!staging.mkdirs()) throw new IOException("无法创建暂存目录");
            try {
                unpack(part, staging, expected);
                File dest = new File(appRoot, expected.version);
                deleteTree(dest);
                if (!staging.renameTo(dest)) throw new IOException("落盘失败 " + dest);
                markReadOnly(dest);
                return dest;
            } catch (InstallException | IOException failure) {
                deleteTree(staging);
                if (failure instanceof InstallException) throw (InstallException) failure;
                throw new InstallException("bad-zip", "解压失败: " + failure.getMessage());
            }
        } catch (IOException error) {
            throw new InstallException("bad-zip", String.valueOf(error.getMessage()));
        }
    }

    /** 运行声明只信任与安装目录匹配的本地包。 */
    static SourceIndex.Item installedItem(File filesDir, String id, String version) {
        if (!SourceIndex.validId(id) || version == null || version.isEmpty()
                || !isInstalled(filesDir, id, version)) return null;
        try {
            File manifest = new File(appDir(filesDir, id, version), "manifest.json");
            SourceIndex.Item item = SourceIndex.parsePackageItem(readText(manifest));
            return id.equals(item.id) && version.equals(item.version) && "DEX".equals(item.kind)
                    && item.apiVersion <= SourceIndex.HOST_SDK_VERSION ? item : null;
        } catch (Exception bad) {
            return null;
        }
    }

    /** Deletes an installed app (all versions). Read-only files are made writable first. */
    public static boolean deleteApp(File filesDir, String id) {
        File root = new File(new File(filesDir, "apps"), id);
        File tmp = partFile(filesDir, id);
        if (tmp.exists()) tmp.delete();
        return deleteTree(root);
    }

    /** 安装事实记录文件：{@code files/apps/<id>/installed.json}。 */
    public static File recordFile(File filesDir, String id) {
        return new File(new File(new File(filesDir, "apps"), id), "installed.json");
    }

    /** Deletes one installed version directory only (keeps installed.json and other versions). */
    public static boolean deleteVersion(File filesDir, String id, String version) {
        if (version == null || version.isEmpty()) return false;
        return deleteTree(appDir(filesDir, id, version));
    }

    /**
     * 更新成功后只保留 {@code keep} 里的版本目录：其余版本号目录、残留 staging 一并清掉；
     * installed.json 以及 {@code files/appdata/<id>/}（若有）不在此目录下，绝不触碰。
     */
    public static void pruneVersions(File filesDir, String id, Set<String> keep) {
        File root = new File(new File(filesDir, "apps"), id);
        File[] children = root.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (!child.isDirectory()) continue;
            String name = child.getName();
            if (name.startsWith(".staging-")) {
                deleteTree(child);
                continue;
            }
            if (!name.matches("\\d+\\.\\d+\\.\\d+")) continue;
            if (keep != null && keep.contains(name)) continue;
            deleteTree(child);
        }
    }

    /* ---------------- unzip with zip-slip / zip-bomb / content gates ---------------- */

    private static void unpack(File part, File staging, SourceIndex.Item expected)
            throws InstallException, IOException {
        ZipFile zip;
        try {
            zip = new ZipFile(part);
        } catch (IOException error) {
            throw new InstallException("bad-zip", "不是有效 zip");
        }
        try {
            Set<String> seen = new HashSet<String>();
            List<ZipEntry> files = new ArrayList<ZipEntry>();
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                String normalized = checkEntryName(name);
                if (entry.isDirectory()) continue;
                if (!seen.add(normalized)) throw new InstallException("bad-content", "重复条目 " + normalized);
                if (!allowedName(normalized)) throw new InstallException("bad-content", "禁止内容 " + normalized);
                files.add(entry);
                if (files.size() > MAX_ENTRIES) throw new InstallException("zip-bomb", "条目数超限");
            }
            boolean hasManifest = false, hasDex = false;
            long total = 0;
            byte[] buffer = new byte[32768];
            for (ZipEntry entry : files) {
                String name = checkEntryName(entry.getName());
                if ("manifest.json".equals(name)) hasManifest = true;
                if ("app.dex".equals(name)) hasDex = true;
                File out = new File(staging, name);
                File parent = out.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IOException("mkdirs failed");
                InputStream in = zip.getInputStream(entry);
                OutputStream stream = new FileOutputStream(out);
                try {
                    int got;
                    while ((got = in.read(buffer)) > 0) {
                        total += got;
                        if (total > MAX_UNCOMPRESSED) throw new InstallException("zip-bomb", "解压体积超限");
                        stream.write(buffer, 0, got);
                    }
                } finally {
                    stream.close();
                    in.close();
                }
            }
            if (!hasManifest) throw new InstallException("bad-manifest", "缺少 manifest.json");
            if (!hasDex) throw new InstallException("bad-content", "缺少 app.dex");
            validate(staging, expected);
        } finally {
            zip.close();
        }
    }

    /** Rejects absolute paths, backslashes, drive letters and {@code ..} segments. */
    private static String checkEntryName(String raw) throws InstallException {
        if (raw == null || raw.isEmpty()) throw new InstallException("zip-slip", "空条目名");
        if (raw.indexOf('\\') >= 0 || raw.indexOf(':') >= 0 || raw.startsWith("/")) {
            throw new InstallException("zip-slip", "非法路径 " + raw);
        }
        String name = raw;
        while (name.endsWith("/")) name = name.substring(0, name.length() - 1);
        if (name.isEmpty()) throw new InstallException("zip-slip", "空条目名");
        for (String part : name.split("/")) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                throw new InstallException("zip-slip", "非法路径 " + raw);
            }
        }
        return name;
    }

    private static boolean allowedName(String name) {
        if ("manifest.json".equals(name) || "app.dex".equals(name)) return true;
        if (!name.startsWith("assets/") || name.length() <= "assets/".length()) return false;
        String lower = name.toLowerCase(Locale.US);
        if (lower.endsWith(".so") || lower.endsWith(".jar") || lower.endsWith(".apk")) return false;
        if (lower.endsWith(".dex")) return false;
        return !name.contains("/.");
    }

    private static void validate(File staging, SourceIndex.Item expected) throws InstallException {
        String manifestText;
        try {
            manifestText = readText(new File(staging, "manifest.json"));
        } catch (IOException error) {
            throw new InstallException("bad-manifest", "manifest 不可读");
        }
        SourceIndex.Item packaged;
        try {
            packaged = SourceIndex.parsePackageItem(manifestText);
        } catch (Exception bad) {
            String message = String.valueOf(bad.getMessage());
            if (message.contains("version")) throw new InstallException("bad-schema", message);
            if (message.contains("bad-id")) throw new InstallException("bad-id", message);
            throw new InstallException("bad-manifest", message);
        }
        if (!"DEX".equals(packaged.kind) || packaged.apiVersion > SourceIndex.HOST_SDK_VERSION
                || !packaged.id.equals(expected.id) || !packaged.version.equals(expected.version)
                || !packaged.entry.equals(expected.entry)) {
            throw new InstallException("bad-manifest", "包内清单与渠道索引不一致");
        }
        byte[] dex;
        try {
            dex = readAll(new File(staging, "app.dex"));
        } catch (IOException error) {
            throw new InstallException("bad-content", "app.dex 不可读");
        }
        List<String> classes;
        try {
            classes = DexInspector.definedClasses(dex);
        } catch (IOException error) {
            throw new InstallException("bad-dex", "dex 损坏: " + error.getMessage());
        }
        for (String descriptor : classes) {
            if (descriptor.startsWith("Ltv/wanban/sdk/")) {
                throw new InstallException("sdk-bundled", "dex 不得打包 SDK 类 " + descriptor);
            }
        }
        String entry = "L" + expected.entry.replace('.', '/') + ";";
        if (!classes.contains(entry)) throw new InstallException("bad-entry", "入口类不存在 " + expected.entry);
    }

    /* ---------------- helpers ---------------- */

    static String sha256(File file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            InputStream in = new FileInputStream(file);
            try {
                byte[] buffer = new byte[32768];
                int got;
                while ((got = in.read(buffer)) > 0) digest.update(buffer, 0, got);
            } finally {
                in.close();
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException missing) {
            throw new IOException("SHA-256 unavailable");
        }
    }

    private static String readText(File file) throws IOException {
        return new String(readAll(file), StandardCharsets.UTF_8);
    }

    private static byte[] readAll(File file) throws IOException {
        InputStream in = new FileInputStream(file);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[32768];
            int got;
            while ((got = in.read(buffer)) > 0) out.write(buffer, 0, got);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static void markReadOnly(File root) {
        makeWritable(root, false);
    }

    /** Best-effort recursive writable(false); ignores failures on filesystems without POSIX modes. */
    private static void makeWritable(File file, boolean writable) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) makeWritable(child, writable);
        //noinspection ResultOfMethodCallIgnored
        file.setWritable(writable, false);
    }

    private static boolean deleteTree(File root) {
        if (root == null || !root.exists()) return true;
        //noinspection ResultOfMethodCallIgnored
        root.setWritable(true, false);
        if (root.isDirectory()) {
            File[] children = root.listFiles();
            if (children != null) for (File child : children) deleteTree(child);
        }
        //noinspection ResultOfMethodCallIgnored
        return root.delete();
    }
}
