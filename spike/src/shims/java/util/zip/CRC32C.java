package java.util.zip;

/** Web shim: table-driven CRC-32C (Castagnoli). */
public class CRC32C implements Checksum {
    private static final int[] TABLE = new int[256];
    static {
        for (int n = 0; n < 256; n++) {
            int c = n;
            for (int k = 0; k < 8; k++) c = (c & 1) != 0 ? (c >>> 1) ^ 0x82F63B78 : c >>> 1;
            TABLE[n] = c;
        }
    }

    private int crc = 0xFFFFFFFF;

    public CRC32C() {}

    public void update(int b) { crc = TABLE[(crc ^ b) & 0xFF] ^ (crc >>> 8); }

    public void update(byte[] b, int off, int len) {
        for (int i = off; i < off + len; i++) update(b[i]);
    }

    public long getValue() { return (~crc) & 0xFFFFFFFFL; }
    public void reset() { crc = 0xFFFFFFFF; }
}
