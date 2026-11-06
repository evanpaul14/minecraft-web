package web.probe;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class BufProbe {
    static void t(String name, ByteBuffer b) {
        System.out.println("== " + name + " class=" + b.getClass().getSimpleName() + " order=" + b.order());
        b.order(ByteOrder.BIG_ENDIAN);
        System.out.println("pos after order=" + b.position());
        b.getLong(0); System.out.println("pos after getLong(0)=" + b.position());
        b.getInt(8); System.out.println("pos after getInt(8)=" + b.position());
        b.getShort(8); System.out.println("pos after getShort(8)=" + b.position());
        b.get(8); System.out.println("pos after get(8)=" + b.position());
        b.getFloat(8); System.out.println("pos after getFloat(8)=" + b.position());
        b.getDouble(8); System.out.println("pos after getDouble(8)=" + b.position());
        b.order(ByteOrder.LITTLE_ENDIAN);
        b.getLong(0); System.out.println("LE pos after getLong(0)=" + b.position());
        b.getInt(8); System.out.println("LE pos after getInt(8)=" + b.position());
    }

    public static void main(String[] a) {
        t("wrap", ByteBuffer.wrap(new byte[64]));
        t("allocate", ByteBuffer.allocate(64));
        t("allocateDirect", ByteBuffer.allocateDirect(64));
        t("native", web.shim.NativeHeap.allocBuffer(64));
        t("slice", ByteBuffer.wrap(new byte[128]).position(16).slice());
    }
}
