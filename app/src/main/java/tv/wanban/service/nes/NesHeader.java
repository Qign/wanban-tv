package tv.wanban.service.nes;

/**
 * A5.3: the 16-byte iNES header, read as data instead of as a promise.
 *
 * <p>The hall shows 类型 / 存档 / 规格 / 合卡 / 兼容性 straight out of these bytes, so a
 * card never claims a capability the file does not declare. A file whose header is
 * missing or truncated degrades to "头部未识别" and only the file name is shown.
 */
public final class NesHeader {
    public static final NesHeader NONE = new NesHeader(false, 0, 0, 0, false, false, false, false, false, 0);

    public final boolean valid;
    public final int mapper;
    public final int prgKb;
    public final int chrKb;
    public final boolean battery;
    public final boolean trainer;
    public final boolean nes2;
    public final boolean multicart;
    public final boolean sizeFault;
    final long bytes;

    public NesHeader(boolean valid, int mapper, int prgKb, int chrKb, boolean battery,
                      boolean trainer, boolean nes2, boolean multicart, boolean sizeFault, long bytes) {
        this.valid = valid;
        this.mapper = mapper;
        this.prgKb = prgKb;
        this.chrKb = chrKb;
        this.battery = battery;
        this.trainer = trainer;
        this.nes2 = nes2;
        this.multicart = multicart;
        this.sizeFault = sizeFault;
        this.bytes = bytes;
    }

    /** Parses at most the first 16 bytes. {@code read} is how many were actually available. */
    public static NesHeader parse(byte[] head, int read, long bytes) {
        if (head == null || read < 16) return new NesHeader(false, 0, 0, 0, false, false, false, false, false, bytes);
        if ((head[0] & 0xff) != 'N' || (head[1] & 0xff) != 'E' || (head[2] & 0xff) != 'S' || (head[3] & 0xff) != 0x1a)
            return new NesHeader(false, 0, 0, 0, false, false, false, false, false, bytes);
        int prgBanks = head[4] & 0xff;
        int chrBanks = head[5] & 0xff;
        int flags6 = head[6] & 0xff;
        int flags7 = head[7] & 0xff;
        boolean battery = (flags6 & 0x02) != 0;
        boolean trainer = (flags6 & 0x04) != 0;
        int mapper = (flags6 >> 4) | (flags7 & 0xf0);
        boolean nes2 = (flags7 & 0x0c) == 0x08;
        long expected = 16L + (trainer ? 512L : 0L) + prgBanks * 16384L + chrBanks * 8192L;
        boolean sizeFault = prgBanks == 0
                || (bytes > 0 && bytes < 16L + (trainer ? 512L : 0L) + prgBanks * 16384L);
        boolean multicart = bytes > 0 && expected > 0 && bytes > expected + 65536L;
        return new NesHeader(true, mapper, prgBanks * 16, chrBanks * 8, battery, trainer, nes2, multicart,
                sizeFault, bytes);
    }

    public boolean playable() { return valid && !sizeFault; }

    /** "128K PRG · 128K CHR · M1" — the spec line the card prints. */
    public String spec() {
        if (!valid) return "头部未识别";
        StringBuilder out = new StringBuilder();
        out.append(prgKb).append("K PRG");
        if (chrKb > 0) out.append(" · ").append(chrKb).append("K CHR");
        else out.append(" · CHR RAM");
        out.append(" · M").append(mapper);
        if (nes2) out.append(" · NES2.0");
        return out.toString();
    }

    String sizeText() {
        if (bytes <= 0) return "体积未知";
        if (bytes >= 1048576L) return round(bytes / 1048576.0) + "M";
        return Math.max(1L, Math.round(bytes / 1024.0)) + "K";
    }

    public String saveText() {
        if (!valid) return "存档未知";
        return battery ? "存档" : "无存档";
    }

    /** "", "合卡", "规格异常", "非标准头". */
    public String marker() {
        if (!valid) return "非标准头";
        if (multicart) return "合卡";
        if (sizeFault) return "规格异常";
        return "";
    }

    private static String round(double value) {
        double rounded = Math.round(value * 10) / 10.0;
        return rounded == Math.floor(rounded) ? String.valueOf((long) rounded) : String.valueOf(rounded);
    }
}
