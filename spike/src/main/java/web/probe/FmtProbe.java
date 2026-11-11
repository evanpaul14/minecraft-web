package web.probe;

import java.util.Locale;

/** String.format with %% and %n (TeaVM's Formatter consumed an argument for them; the F3 overlay's memory line crashed). */
public class FmtProbe {
    static void t(String fmt, Object... args) {
        try { System.out.println("[" + String.format(Locale.ROOT, fmt, args) + "]"); }
        catch (Throwable e) { System.out.println("FAIL " + fmt + ": " + e); }
    }

    public static void main(String[] a) {
        t("Mem: %2d%% %03d/%03dMiB", 42L, 512L, 2048L);
        t("Allocated: %2d%% %03dMiB", 7L, 99L);
        t("%d%%%n%s", 5, "x");
        t("%1$s %1$s %2$d", "a", 3);
    }
}
