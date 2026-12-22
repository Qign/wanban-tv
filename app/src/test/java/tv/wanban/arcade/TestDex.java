package tv.wanban.arcade;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/** Builds the smallest dex the host inspector will accept: header + string/type/class tables. */
final class TestDex {
    private TestDex() { }

    static byte[] withClasses(String... descriptors) {
        List<String> strings = new ArrayList<String>();
        for (String d : descriptors) strings.add(d);
        int headerSize = 0x70;
        int stringIdsOff = headerSize;
        int typeIdsOff = stringIdsOff + strings.size() * 4;
        int classDefsOff = typeIdsOff + strings.size() * 4;
        int dataOff = classDefsOff + strings.size() * 32;
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int[] stringDataOffsets = new int[strings.size()];
        for (int i = 0; i < strings.size(); i++) {
            stringDataOffsets[i] = dataOff + data.size();
            byte[] bytes = strings.get(i).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            data.write(bytes.length & 0x7f); // uleb128 for short strings
            data.write(bytes, 0, bytes.length);
            data.write(0);
        }
        byte[] out = new byte[dataOff + data.size()];
        out[0] = 'd'; out[1] = 'e'; out[2] = 'x'; out[3] = '\n';
        putInt(out, 0x38, strings.size());
        putInt(out, 0x3C, stringIdsOff);
        putInt(out, 0x40, strings.size());
        putInt(out, 0x44, typeIdsOff);
        putInt(out, 0x60, strings.size());
        putInt(out, 0x64, classDefsOff);
        for (int i = 0; i < strings.size(); i++) {
            putInt(out, stringIdsOff + i * 4, stringDataOffsets[i]);
            putInt(out, typeIdsOff + i * 4, i);       // type i -> string i
            putInt(out, classDefsOff + i * 32, i);    // class i -> type i
        }
        byte[] tail = data.toByteArray();
        System.arraycopy(tail, 0, out, dataOff, tail.length);
        return out;
    }

    private static void putInt(byte[] out, int offset, int value) {
        out[offset] = (byte) (value & 0xFF);
        out[offset + 1] = (byte) ((value >> 8) & 0xFF);
        out[offset + 2] = (byte) ((value >> 16) & 0xFF);
        out[offset + 3] = (byte) ((value >> 24) & 0xFF);
    }
}
