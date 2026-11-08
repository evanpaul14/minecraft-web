package web.shim;

import net.minecraft.CrashReport;
import net.minecraft.ReportedException;

/** Diagnostic: TeaVM stack traces are not symbolized, so print the cause chain whenever a crash report is created. */
public final class net_minecraft_CrashReport {
    private net_minecraft_CrashReport() {}

    public static CrashReport override_forThrowable(Throwable t, String title) {
        System.out.println("[crash-report] " + title);
        for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) System.out.println("[crash-report]   " + c.getClass().getName() + ": " + c.getMessage());
        if (t instanceof ReportedException) return ((ReportedException) t).getReport();
        return new CrashReport(title, t);
    }
}
