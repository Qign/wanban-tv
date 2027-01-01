package tv.wanban.service.rom;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import tv.wanban.service.nes.NesHeader;

/**
 * A5.2: where downloaded ROMs live and how they are validated before launch.
 *
 * <p>Everything lands under {@code files/nes/rom/dl}. A partial download never keeps
 * the final name, and {@link #ready} refuses a size that does not match the index,
 * so "下载完成" and "可以启动" are the same fact.
 */
public final class RomStore {
    private RomStore() { }

    static File dir(File filesDir) {
        File rom = new File(new File(filesDir, "nes"), "rom");
        File dl = new File(rom, "dl");
        if (!dl.exists()) dl.mkdirs();
        return dl;
    }

    /** Keeps the Chinese file name but strips anything a filesystem cannot hold. */
    public static String safeName(String fileName) {
        if (fileName == null || fileName.trim().isEmpty()) return "rom.nes";
        String name = fileName.trim();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) name = name.substring(slash + 1);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            boolean bad = ch < 0x20 || ch == ':' || ch == '*' || ch == '?' || ch == '"'
                    || ch == '<' || ch == '>' || ch == '|';
            out.append(bad ? '_' : ch);
        }
        String clean = out.toString().trim();
        if (clean.isEmpty()) clean = "rom.nes";
        if (clean.startsWith(".")) clean = "rom" + clean;
        if (clean.length() > 96) clean = clean.substring(clean.length() - 96);
        return clean;
    }

    static File target(File dir, String fileName) {
        return new File(dir, safeName(fileName));
    }

    static File part(File target) {
        return new File(target.getAbsolutePath() + ".part");
    }

    static boolean ready(File target, long expected) {
        if (target == null || !target.isFile()) return false;
        long length = target.length();
        if (length < 1024L) return false;
        return expected <= 0 || length == expected;
    }

    /** Optional integrity checksum from a trusted v3 source, checked before replacing the file. */
    public static boolean verified(File file, long size, String expectedHash) throws IOException {
        if (!ready(file, size)) return false;
        if (expectedHash == null || expectedHash.isEmpty()) return true;
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            try (InputStream in = new FileInputStream(file)) {
                byte[] buffer = new byte[32768]; int count;
                while ((count = in.read(buffer)) != -1) digest.update(buffer, 0, count);
            }
            StringBuilder actual = new StringBuilder();
            for (byte value : digest.digest()) actual.append(String.format(Locale.US, "%02x", value & 255));
            return expectedHash.equalsIgnoreCase(actual.toString());
        } catch (java.security.NoSuchAlgorithmException unavailable) { throw new IOException(unavailable); }
    }

    static NesHeader probe(File file) {
        if (file == null || !file.isFile()) return NesHeader.NONE;
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            byte[] head = new byte[16];
            int got = 0;
            while (got < head.length) {
                int read = in.read(head, got, head.length - got);
                if (read <= 0) break;
                got += read;
            }
            return NesHeader.parse(head, got, file.length());
        } catch (IOException error) {
            return NesHeader.NONE;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
        }
    }

    static byte[] readAll(File file) throws IOException {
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

    /** Reserved zip entry point: if a library row ever ships a .zip, take the first .nes out of it. */
    static File extractNes(File zipFile, File dir) throws IOException {
        ZipInputStream zip = new ZipInputStream(new FileInputStream(zipFile));
        try {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName() == null ? "" : entry.getName();
                if (entry.isDirectory() || !name.toLowerCase(Locale.US).endsWith(".nes")) continue;
                File out = new File(dir, safeName(name));
                FileOutputStream stream = new FileOutputStream(out);
                try {
                    byte[] buffer = new byte[32768];
                    int got;
                    while ((got = zip.read(buffer)) > 0) stream.write(buffer, 0, got);
                } finally {
                    stream.close();
                }
                return out;
            }
        } finally {
            zip.close();
        }
        return null;
    }
}
