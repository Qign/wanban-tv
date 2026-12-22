package tv.wanban.service.apps;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads the class descriptors defined by a dex file, for the two install checks in
 * C-01 / E-07: the package must not bundle {@code tv.wanban.sdk} classes, and the
 * declared entry class must really be defined in its dex.
 *
 * <p>Only the dex header tables needed to map {@code class_defs} → {@code type_ids} →
 * {@code string_ids} are read; this is a gate against mis-packaged apps, not a verifier.
 */
public final class DexInspector {
    private static final int HEADER_SIZE = 0x70;
    private static final int MAX_CLASSES = 4096;

    private DexInspector() { }

    /** Descriptors such as {@code Ltv/wanban/apps/maze/MazeChaseApp;}. */
    public static List<String> definedClasses(byte[] dex) throws IOException {
        if (dex == null || dex.length < HEADER_SIZE || dex[0] != 'd' || dex[1] != 'e' || dex[2] != 'x' || dex[3] != '\n') {
            throw new IOException("not a dex file");
        }
        ByteBuffer buffer = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN);
        int stringIdsSize = buffer.getInt(0x38);
        int stringIdsOff = buffer.getInt(0x3C);
        int typeIdsSize = buffer.getInt(0x40);
        int typeIdsOff = buffer.getInt(0x44);
        int classDefsSize = buffer.getInt(0x60);
        int classDefsOff = buffer.getInt(0x64);
        if (stringIdsSize < 0 || typeIdsSize <= 0 || classDefsSize < 0
                || classDefsSize > MAX_CLASSES
                || stringIdsOff < 0 || stringIdsOff + stringIdsSize * 4L > dex.length
                || typeIdsOff < 0 || typeIdsOff + typeIdsSize * 4L > dex.length
                || classDefsOff < 0 || classDefsOff + classDefsSize * 32L > dex.length) {
            throw new IOException("dex header out of range");
        }
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < classDefsSize; i++) {
            int classIdx = buffer.getInt(classDefsOff + i * 32);
            if (classIdx < 0 || classIdx >= typeIdsSize) throw new IOException("class index out of range");
            int descriptorIdx = buffer.getInt(typeIdsOff + classIdx * 4);
            if (descriptorIdx < 0 || descriptorIdx >= stringIdsSize) throw new IOException("type index out of range");
            int stringDataOff = buffer.getInt(stringIdsOff + descriptorIdx * 4);
            out.add(readString(dex, buffer, stringDataOff));
        }
        return out;
    }

    private static String readString(byte[] dex, ByteBuffer buffer, int offset) throws IOException {
        if (offset < 0 || offset >= dex.length) throw new IOException("string offset out of range");
        int pos = offset;
        while (pos < dex.length && (dex[pos] & 0x80) != 0) pos++; // skip uleb128 size prefix
        if (pos >= dex.length) throw new IOException("bad string data");
        pos++;
        int start = pos;
        while (pos < dex.length && dex[pos] != 0) pos++;
        if (pos >= dex.length) throw new IOException("unterminated string");
        return new String(dex, start, pos - start, StandardCharsets.UTF_8);
    }
}
