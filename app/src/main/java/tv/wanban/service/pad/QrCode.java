package tv.wanban.service.pad;

import java.nio.charset.Charset;

/**
 * v0.3.0.1: 零依赖二维码编码器（8bit 字节模式 / 纠错等级 L / 版本 1~10 自动选择）。
 *
 * <p>手机手柄方案要求「零第三方依赖」，而扫码浮层又必须给出真实可扫的二维码，
 * 所以这里只实现服务端真正需要的最小子集，输出一张模块矩阵交给 {@link PhonePadDialog} 绘制，
 * 单元测试可以直接断言矩阵尺寸与定位图形。
 */
public final class QrCode {

    /** 版本 1~10 的 L 级参数（下标 0 占位）。 */
    private static final int[] EC_PER_BLOCK = {0, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18};
    private static final int[] BLOCKS = {0, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4};
    private static final int[] TOTAL_CODEWORDS = {0, 26, 44, 70, 100, 134, 172, 196, 242, 292, 346};

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private final int size;
    private final boolean[] modules;
    private final boolean[] function;

    private QrCode(int size) {
        this.size = size;
        this.modules = new boolean[size * size];
        this.function = new boolean[size * size];
    }

    /** 矩阵边长（模块数），供设置页二维码弹窗等外部绘制使用。 */
    public int size() { return size; }

    public boolean get(int x, int y) {
        return x >= 0 && y >= 0 && x < size && y < size && modules[y * size + x];
    }

    /** 该版本 / L / 字节模式下可容纳的最大字节数（版本 10）。 */
    static int maxBytes() {
        return TOTAL_CODEWORDS[10] - EC_PER_BLOCK[10] * BLOCKS[10] - 2;
    }

    public static QrCode encode(String text) {
        byte[] data = text.getBytes(UTF8);
        int version = 0;
        for (int v = 1; v <= 10; v++) {
            if (data.length <= dataCodewords(v) - 2) { version = v; break; }
        }
        if (version == 0) throw new IllegalArgumentException("二维码内容过长：" + data.length + " 字节");
        byte[] codewords = interleave(version, buildData(data, dataCodewords(version)));
        QrCode qr = new QrCode(version * 4 + 17);
        qr.drawFunctionPatterns(version);
        qr.placeCodewords(codewords);
        qr.applyBestMask();
        return qr;
    }

    private static int dataCodewords(int version) {
        return TOTAL_CODEWORDS[version] - EC_PER_BLOCK[version] * BLOCKS[version];
    }

    /* ---------------- 数据码字 ---------------- */

    private static byte[] buildData(byte[] data, int dataCodewords) {
        BitBuffer bits = new BitBuffer(dataCodewords * 8);
        bits.append(0x4, 4);                 /* 字节模式 */
        bits.append(data.length, 8);         /* 8bit 字符计数 */
        for (byte b : data) bits.append(b & 0xFF, 8);
        int capacity = dataCodewords * 8;
        int terminator = Math.min(4, capacity - bits.length());
        if (terminator > 0) bits.append(0, terminator);
        while (bits.length() % 8 != 0) bits.append(0, 1);
        boolean pad = true;
        while (bits.length() < capacity) {
            bits.append(pad ? 0xEC : 0x11, 8);
            pad = !pad;
        }
        return bits.bytes();
    }

    private static byte[] interleave(int version, byte[] data) {
        int blocks = BLOCKS[version];
        int ecLen = EC_PER_BLOCK[version];
        int shortLen = data.length / blocks;
        int longBlocks = data.length % blocks;
        byte[][] payload = new byte[blocks][];
        byte[][] ec = new byte[blocks][];
        int offset = 0;
        for (int i = 0; i < blocks; i++) {
            int len = shortLen + (i >= blocks - longBlocks ? 1 : 0);
            payload[i] = new byte[len];
            System.arraycopy(data, offset, payload[i], 0, len);
            offset += len;
            ec[i] = reedSolomon(payload[i], ecLen);
        }
        byte[] out = new byte[data.length + ecLen * blocks];
        int at = 0;
        int maxLen = shortLen + (longBlocks > 0 ? 1 : 0);
        for (int i = 0; i < maxLen; i++) {
            for (int b = 0; b < blocks; b++) {
                if (i < payload[b].length) out[at++] = payload[b][i];
            }
        }
        for (int i = 0; i < ecLen; i++) {
            for (int b = 0; b < blocks; b++) out[at++] = ec[b][i];
        }
        return out;
    }

    private static byte[] reedSolomon(byte[] data, int ecLen) {
        int[] gen = rsGenerator(ecLen);
        int[] rem = new int[ecLen];
        for (byte value : data) {
            int factor = (value & 0xFF) ^ rem[0];
            System.arraycopy(rem, 1, rem, 0, ecLen - 1);
            rem[ecLen - 1] = 0;
            for (int i = 0; i < ecLen; i++) rem[i] ^= gfMul(gen[i], factor);
        }
        byte[] out = new byte[ecLen];
        for (int i = 0; i < ecLen; i++) out[i] = (byte) rem[i];
        return out;
    }

    private static int[] rsGenerator(int degree) {
        int[] result = new int[degree];
        result[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                result[j] = gfMul(result[j], root);
                if (j + 1 < degree) result[j] ^= result[j + 1];
            }
            root = gfMul(root, 0x02);
        }
        return result;
    }

    private static int gfMul(int a, int b) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = ((z << 1) ^ ((z >>> 7) * 0x11D)) & 0xFF;
            if (((b >>> i) & 1) == 1) z ^= a;
        }
        return z & 0xFF;
    }

    /* ---------------- 矩阵绘制 ---------------- */

    private void set(int x, int y, boolean dark) {
        if (x < 0 || y < 0 || x >= size || y >= size) return;
        modules[y * size + x] = dark;
    }

    private void mark(int x, int y, boolean dark) {
        if (x < 0 || y < 0 || x >= size || y >= size) return;
        modules[y * size + x] = dark;
        function[y * size + x] = true;
    }

    private void drawFunctionPatterns(int version) {
        for (int i = 0; i < size; i++) {
            mark(6, i, i % 2 == 0);
            mark(i, 6, i % 2 == 0);
        }
        finder(3, 3);
        finder(size - 4, 3);
        finder(3, size - 4);
        if (version >= 2) {
            int[] positions = alignmentPositions(version);
            for (int y : positions) {
                for (int x : positions) {
                    boolean nearFinder = (x == 6 && y == 6)
                            || (x == 6 && y == size - 7)
                            || (x == size - 7 && y == 6);
                    if (!nearFinder) alignment(x, y);
                }
            }
        }
        reserveFormat();
        if (version >= 7) drawVersion(version);
    }

    private static int[] alignmentPositions(int version) {
        switch (version) {
            case 2: return new int[]{6, 18};
            case 3: return new int[]{6, 22};
            case 4: return new int[]{6, 26};
            case 5: return new int[]{6, 30};
            case 6: return new int[]{6, 34};
            case 7: return new int[]{6, 22, 38};
            case 8: return new int[]{6, 24, 42};
            case 9: return new int[]{6, 26, 46};
            case 10: return new int[]{6, 28, 50};
            default: return new int[0];
        }
    }

    private void finder(int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                mark(cx + dx, cy + dy, dist != 2 && dist != 4);
            }
        }
    }

    private void alignment(int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                mark(cx + dx, cy + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
            }
        }
    }

    private void reserveFormat() {
        for (int i = 0; i < 9; i++) {
            if (!function[i * size + 8]) mark(8, i, false);
            if (!function[8 * size + i]) mark(i, 8, false);
        }
        for (int i = 0; i < 8; i++) {
            if (!function[8 * size + size - 1 - i]) mark(size - 1 - i, 8, false);
            if (!function[(size - 1 - i) * size + 8]) mark(8, size - 1 - i, false);
        }
        if (!function[(size - 8) * size + 8]) mark(8, size - 8, true);
    }

    private void drawVersion(int version) {
        int remainder = version;
        for (int i = 0; i < 12; i++) {
            remainder = (remainder << 1) ^ (((remainder >>> 11) & 1) * 0x1F25);
        }
        int value = (version << 12) | (remainder & 0xFFF);
        for (int i = 0; i < 18; i++) {
            boolean bit = ((value >>> i) & 1) == 1;
            int a = size - 11 + i % 3;
            int b = i / 3;
            mark(a, b, bit);
            mark(b, a, bit);
        }
    }

    private void placeCodewords(byte[] codewords) {
        int bitIndex = 7;
        int byteIndex = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            boolean upward = ((right + 1) & 2) == 0;
            for (int vert = 0; vert < size; vert++) {
                int y = upward ? size - 1 - vert : vert;
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    if (function[y * size + x]) continue;
                    boolean dark = false;
                    if (byteIndex < codewords.length) {
                        dark = ((codewords[byteIndex] >>> bitIndex) & 1) == 1;
                    }
                    modules[y * size + x] = dark;
                    if (--bitIndex < 0) { bitIndex = 7; byteIndex++; }
                }
            }
        }
    }

    private void applyBestMask() {
        int bestMask = 0;
        int bestPenalty = Integer.MAX_VALUE;
        boolean[] best = null;
        for (int mask = 0; mask < 8; mask++) {
            boolean[] candidate = masked(mask);
            drawFormat(candidate, mask);
            int penalty = penalty(candidate);
            if (penalty < bestPenalty) {
                bestPenalty = penalty;
                bestMask = mask;
                best = candidate;
            }
        }
        System.arraycopy(best, 0, modules, 0, modules.length);
        drawFormat(modules, bestMask);
    }

    private boolean[] masked(int mask) {
        boolean[] copy = new boolean[modules.length];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int at = y * size + x;
                boolean dark = modules[at];
                if (!function[at] && maskBit(mask, x, y)) dark = !dark;
                copy[at] = dark;
            }
        }
        return copy;
    }

    private static boolean maskBit(int mask, int x, int y) {
        switch (mask) {
            case 0: return (x + y) % 2 == 0;
            case 1: return y % 2 == 0;
            case 2: return x % 3 == 0;
            case 3: return (x + y) % 3 == 0;
            case 4: return (x / 3 + y / 2) % 2 == 0;
            case 5: return x * y % 2 + x * y % 3 == 0;
            case 6: return (x * y % 2 + x * y % 3) % 2 == 0;
            default: return ((x + y) % 2 + x * y % 3) % 2 == 0;
        }
    }

    private void drawFormat(boolean[] target, int mask) {
        int typeInfo = (1 << 3) | mask;                /* 纠错等级 L = 01 */
        int remainder = typeInfo;
        for (int i = 0; i < 10; i++) {
            remainder = (remainder << 1) ^ (((remainder >>> 9) & 1) * 0x537);
        }
        int bits = ((typeInfo << 10) | remainder) ^ 0x5412;
        for (int i = 0; i < 15; i++) {
            boolean dark = ((bits >>> i) & 1) == 1;
            if (i < 6) put(target, 8, i, dark);
            else if (i < 8) put(target, 8, i + 1, dark);
            else put(target, 8, size - 15 + i, dark);
            if (i < 8) put(target, size - 1 - i, 8, dark);
            else if (i < 9) put(target, 15 - i, 8, dark);
            else put(target, 15 - i - 1, 8, dark);
        }
        put(target, 8, size - 8, true);
    }

    private void put(boolean[] target, int x, int y, boolean dark) {
        if (x < 0 || y < 0 || x >= size || y >= size) return;
        target[y * size + x] = dark;
    }

    private boolean value(boolean[] from, int x, int y) {
        return x >= 0 && y >= 0 && x < size && y < size && from[y * size + x];
    }

    private int penalty(boolean[] grid) {
        int score = 0;
        for (int i = 0; i < size; i++) {
            int runRow = 1, runCol = 1;
            for (int j = 1; j < size; j++) {
                if (value(grid, j, i) == value(grid, j - 1, i)) runRow++;
                else { if (runRow >= 5) score += runRow - 2; runRow = 1; }
                if (value(grid, i, j) == value(grid, i, j - 1)) runCol++;
                else { if (runCol >= 5) score += runCol - 2; runCol = 1; }
            }
            if (runRow >= 5) score += runRow - 2;
            if (runCol >= 5) score += runCol - 2;
            for (int j = 0; j + 6 < size; j++) {
                if (matchesFinder(grid, j, i, true)) score += 40;
                if (matchesFinder(grid, i, j, false)) score += 40;
            }
        }
        for (int y = 0; y < size - 1; y++) {
            for (int x = 0; x < size - 1; x++) {
                boolean v = value(grid, x, y);
                if (v == value(grid, x + 1, y) && v == value(grid, x, y + 1)
                        && v == value(grid, x + 1, y + 1)) score += 3;
            }
        }
        int dark = 0;
        for (boolean m : grid) if (m) dark++;
        int total = size * size;
        score += Math.abs(dark * 20 - total * 10) / total * 10;
        return score;
    }

    private boolean matchesFinder(boolean[] grid, int x, int y, boolean horizontal) {
        for (int i = 0; i < 7; i++) {
            boolean expected = i != 1 && i != 5;
            boolean actual = horizontal ? value(grid, x + i, y) : value(grid, y, x + i);
            if (actual != expected) return false;
        }
        return true;
    }

    /* ---------------- 位缓冲 ---------------- */

    private static final class BitBuffer {
        private final byte[] buffer;
        private int bitLength;

        BitBuffer(int bits) { buffer = new byte[(bits + 7) / 8]; }

        int length() { return bitLength; }

        void append(int value, int bits) {
            for (int i = bits - 1; i >= 0; i--) {
                int index = bitLength >>> 3;
                int bit = 7 - (bitLength & 7);
                if (((value >>> i) & 1) == 1) buffer[index] |= (byte) (1 << bit);
                bitLength++;
            }
        }

        byte[] bytes() { return buffer; }
    }
}
