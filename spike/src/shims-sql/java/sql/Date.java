package java.sql;

public class Date extends java.util.Date {
    public Date(long date) { super(date); }
    public static Date valueOf(String s) {
        java.time.LocalDate d = java.time.LocalDate.parse(s);
        return new Date(d.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli());
    }
}
